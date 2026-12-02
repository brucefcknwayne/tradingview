package de.ahsniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Silent Scan: schickt den AH-Befehl, unterdrückt das Öffnen des Fensters (kein Screen),
 * setzt aber das Container-Menü, damit SetContent/SetSlot die Slots füllen. Dann Seiten lesen,
 * "Nächste Seite" klicken, am Ende sauber schließen und gegen die Watchlist prüfen.
 */
public final class Scanner {
    private Scanner() { }

    enum State { IDLE, WAIT_OPEN, WAIT_PAGE, SETTLE }

    /** Ticks Ruhe nach dem letzten Slot-Paket, bevor eine Seite gelesen wird. */
    private static final int SETTLE_TICKS = 6;
    private static final int OPEN_TIMEOUT = 100;   // 5 s
    private static final int PAGE_TIMEOUT = 60;    // 3 s

    static State state = State.IDLE;
    private static long nextScanAt = 0;
    private static boolean manual;
    private static boolean manualRequested;

    private static int containerId = -1;
    private static int startTick, clickTick, lastUpdateTick;
    private static int updates, updatesAtClick;
    private static int page;
    private static String lastSig;
    private static final Set<String> seenSigs = new HashSet<>();
    private static final List<Listing> found = new ArrayList<>();
    private static String lastTitleWarn;
    /** Nach einem Abbruch während WAIT_OPEN: das verspätete AH-Fenster noch still schließen. */
    private static int swallowOpenUntil = -1;

    /** Angebot-Schlüssel -> Zeitpunkt der letzten Meldung. */
    private static final Map<String, Long> notified = new HashMap<>();

    public static boolean busy() { return state != State.IDLE; }

    public static void requestManual() { manualRequested = true; }

    // ------------------------------------------------------------------ Tick

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.getConnection() == null || mc.gameMode == null) {
            if (state != State.IDLE) reset();
            return;
        }
        int t = AhSniper.ticks;
        switch (state) {
            case IDLE -> {
                boolean due = Config.active && System.currentTimeMillis() >= nextScanAt;
                if ((due || manualRequested) && !Hooks.scanOk()) {
                    if (manualRequested) AhSniper.msg("§cScan nicht möglich: Hook fürs unsichtbare Öffnen fehlt (siehe ahsniper/log.txt).");
                    manualRequested = false;
                    nextScanAt = System.currentTimeMillis() + 60_000L;
                    return;
                }
                if ((due || manualRequested) && mc.gui.screen() == null && p.containerMenu == p.inventoryMenu
                        && !Dump.armed) {
                    start(mc, manualRequested);
                }
            }
            case WAIT_OPEN -> {
                if (t - startTick > OPEN_TIMEOUT) abort("AH hat sich nicht geöffnet (Timeout). Stimmt der Befehl /" + Config.command + "?");
            }
            case WAIT_PAGE -> {
                if (p.containerMenu.containerId != containerId) { finish(); return; }
                if (updates > updatesAtClick) state = State.SETTLE;
                else if (t - clickTick > PAGE_TIMEOUT) finish();
            }
            case SETTLE -> {
                if (p.containerMenu.containerId != containerId) { finish(); return; }
                if (t - lastUpdateTick >= SETTLE_TICKS) readPage(mc, p);
            }
        }
    }

    private static void start(Minecraft mc, boolean isManual) {
        manual = isManual;
        manualRequested = false;
        nextScanAt = System.currentTimeMillis() + Math.max(Config.MIN_INTERVAL, Config.interval) * 1000L;
        state = State.WAIT_OPEN;
        startTick = AhSniper.ticks;
        containerId = -1;
        page = 0;
        lastSig = null;
        seenSigs.clear();
        found.clear();
        updates = 0;
        if (manual) AhSniper.msg("§7Scanne Auktionshaus …");
        mc.getConnection().sendCommand(Config.command);
    }

    // ------------------------------------------------------------------ Pakete (Main-Thread)

    /** @return true = Fenster NICHT anzeigen (eigener Scan läuft). */
    public static boolean onOpenScreen(ClientboundOpenScreenPacket pkt) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return false;
        String title = AhSniper.plain(pkt.getTitle());
        if (state == State.IDLE) {
            if (swallowOpenUntil >= AhSniper.ticks && Config.isAhTitle(title)) {
                swallowOpenUntil = -1;
                p.connection.send(new ServerboundContainerClosePacket(pkt.getContainerId()));
                return true;
            }
            return false;
        }
        if (!Config.isAhTitle(title)) {
            // Server hat etwas anderes geöffnet -> nicht zeigen, sauber schließen, Scan abbrechen
            p.connection.send(new ServerboundContainerClosePacket(pkt.getContainerId()));
            containerId = -1;
            if (!title.equals(lastTitleWarn) || manual) {
                lastTitleWarn = title;
                AhSniper.msg("§eFenster \"" + title + "\" passt nicht zum AH-Titel – Scan abgebrochen. §7(/sniper set titel …)");
            }
            AhSniper.log("Scan: falscher Fenstertitel '" + title + "'");
            reset();
            return true;
        }
        try {
            AbstractContainerMenu menu = pkt.getType().create(pkt.getContainerId(), p.getInventory());
            p.containerMenu = menu;
        } catch (Throwable t) {
            AhSniper.log("Menü konnte nicht erstellt werden", t);
            p.connection.send(new ServerboundContainerClosePacket(pkt.getContainerId()));
            reset();
            return true;
        }
        containerId = pkt.getContainerId();
        state = State.WAIT_PAGE;
        clickTick = AhSniper.ticks;
        updatesAtClick = updates;
        return true;
    }

    /** SetContent / SetSlot für einen Container angekommen. */
    public static void onContainerUpdate(int id) {
        if (state != State.IDLE && id == containerId && id != 0) {
            updates++;
            lastUpdateTick = AhSniper.ticks;
        }
    }

    /** Ein Bildschirm soll geöffnet werden, während wir scannen -> Scan abbrechen, Spieler hat Vorrang. */
    public static void onSetScreen(Object next) {
        if (state != State.IDLE && next != null) abort(null);
    }

    // ------------------------------------------------------------------ Seite lesen

    private static void readPage(Minecraft mc, LocalPlayer p) {
        AbstractContainerMenu menu = p.containerMenu;
        List<Slot> top = topSlots(menu, p);
        StringBuilder sig = new StringBuilder();
        for (Slot s : top) {
            ItemStack st = s.getItem();
            if (!st.isEmpty()) sig.append(s.index).append(':').append(AhSniper.itemId(st)).append(':')
                    .append(st.getCount()).append(':').append(AhSniper.plain(st.getHoverName())).append(';');
        }
        String sg = sig.toString();
        if (sg.equals(lastSig) && AhSniper.ticks - clickTick < PAGE_TIMEOUT) {
            // Nur ein Resync nach dem Klick, neue Seite noch nicht da -> weiter warten
            state = State.WAIT_PAGE;
            updatesAtClick = updates;
            return;
        }
        if (!seenSigs.add(sg)) { finish(); return; }
        lastSig = sg;
        page++;

        int priced = 0;
        for (Slot s : top) {
            ItemStack st = s.getItem();
            if (st.isEmpty()) continue;
            Listing l = new Listing(page, s.index, st);
            if (l.price != null) { found.add(l); priced++; }
        }
        AhSniper.log("Scan Seite " + page + ": " + priced + " Angebote mit SKP");

        if (page >= Config.maxPages) { finish(); return; }
        int next = findNextButton(top);
        if (next < 0) { finish(); return; }
        mc.gameMode.handleContainerInput(containerId, next, 0, ContainerInput.PICKUP, p);
        state = State.WAIT_PAGE;
        clickTick = AhSniper.ticks;
        updatesAtClick = updates;
    }

    /** Slots des Containers ohne das Spielerinventar. */
    public static List<Slot> topSlots(AbstractContainerMenu menu, LocalPlayer p) {
        List<Slot> out = new ArrayList<>();
        for (Slot s : menu.slots) if (!(s.container instanceof Inventory)) out.add(s);
        return out;
    }

    /** @return Slot-Index des "Nächste Seite"-Buttons oder -1. */
    public static int findNextButton(List<Slot> top) {
        if (Config.nextSlot >= 0) {
            for (Slot s : top) if (s.index == Config.nextSlot && s.hasItem()) return s.index;
            return -1;
        }
        for (Slot s : top) {
            if (!s.hasItem()) continue;
            ItemStack st = s.getItem();
            String name = AhSniper.plain(st.getHoverName());
            if (Config.nextNameP().matcher(name).find() && Price.skp(Listing.loreLines(st)) == null) return s.index;
        }
        return -1;
    }

    // ------------------------------------------------------------------ Ende

    private static void finish() {
        closeContainer();
        List<Listing> items = new ArrayList<>(found);
        boolean wasManual = manual;
        int pages = page;
        reset();
        evaluate(items, pages, wasManual);
    }

    /** Scan abbrechen (z. B. weil der Spieler ein Menü öffnet). reason == null -> still. */
    public static void abort(String reason) {
        if (state == State.IDLE) return;
        if (state == State.WAIT_OPEN) swallowOpenUntil = AhSniper.ticks + OPEN_TIMEOUT;
        closeContainer();
        if (reason != null) {
            AhSniper.msg("§c" + reason);
            AhSniper.log("Scan abgebrochen: " + reason);
        }
        // nicht sofort neu versuchen, sondern im normalen Takt
        reset();
    }

    private static void closeContainer() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || containerId <= 0) return;
        p.connection.send(new ServerboundContainerClosePacket(containerId));
        if (p.containerMenu.containerId == containerId) p.containerMenu = p.inventoryMenu;
        containerId = -1;
    }

    private static void reset() {
        state = State.IDLE;
        containerId = -1;
        manual = false;
    }

    private static void evaluate(List<Listing> items, int pages, boolean wasManual) {
        long now = System.currentTimeMillis();
        long remind = Config.remindMinutes * 60_000L;
        notified.values().removeIf(ts -> now - ts > Math.max(remind, 60_000L) * 3);
        int hits = 0, fresh = 0;
        for (Listing l : items) {
            Watchlist.Entry e = Watchlist.hit(l);
            if (e == null) {
                if (Watchlist.priceOkWrongSigner(l)) AhSniper.log("Kein Treffer (andere/keine Signierung: " + l.signer + "): " + l.name + " SKP " + l.price);
                continue;
            }
            hits++;
            Long last = notified.get(l.key());
            if (last != null && now - last < remind && !wasManual) continue;
            notified.put(l.key(), now);
            fresh++;
            AhSniper.msg("§a§lTREFFER §f" + (l.count > 1 ? l.count + "x " : "") + l.name + (l.signer != null ? " §7(sig. " + l.signer + ")" : "") + " §7für §e" + AhSniper.fmt(l.price)
                    + " §7(Ziel ≤ " + AhSniper.fmt(e.maxPrice) + ") §8Seite " + l.page);
            AhSniper.log("TREFFER " + l.name + " (" + l.id + ") SKP " + l.price + " Ziel " + e.maxPrice + " Seite " + l.page + " Slot " + l.slot);
        }
        if (fresh > 0) AhSniper.ding();
        AhSniper.log("Scan fertig: " + pages + " Seite(n), " + items.size() + " Angebote, " + hits + " Treffer");
        if (wasManual) AhSniper.msg("§7Scan fertig: §f" + pages + "§7 Seite(n), §f" + items.size() + "§7 Angebote mit SKP, §f" + hits + "§7 Treffer.");
    }
}
