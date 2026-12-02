package de.ahsniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/**
 * Silent Scan: schickt den AH-Befehl, unterdrückt das Öffnen des Fensters (kein Screen),
 * setzt aber das Container-Menü, damit SetContent/SetSlot die Slots füllen. Dann Seiten lesen,
 * "Nächste Seite" klicken, am Ende sauber schließen.
 *
 * Jobs:
 *  SNIPE   – automatisch alle X Sekunden, erste Seiten, gegen die Watchlist prüfen
 *  MARKET  – nur auf Befehl (/sniper markt): alle AH-Seiten für den Richtwert
 *  HISTORY – nur auf Befehl (/sniper historie): Historie-Button klicken, alle Historie-Seiten lesen
 *
 * Schutz gegen "InvProtection – Du hast noch ein Menü geöffnet": Sobald der Spieler etwas mit Items
 * macht (Hotbar scrollen, benutzen, abbauen …), wird das unsichtbare AH VOR diesem Paket geschlossen.
 */
public final class Scanner {
    private Scanner() { }

    public enum Job { SNIPE, MARKET, HISTORY, GOTO, BIDS }
    enum State { IDLE, WAIT_OPEN, WAIT_PAGE, SETTLE, WAIT_CLICK }
    enum Phase { AH, HISTORY, DETAIL, WATCH }

    /** Ruhe nach dem letzten Slot-Paket, bevor eine Seite gelesen wird (2 Ticks = 0,1 s). */
    private static final int SETTLE_TICKS = 3;
    /** Kommt nach einem Klick so lange nichts, wird der Klick wiederholt (Server hat ihn evtl. verschluckt). */
    private static final int CLICK_RETRY = 30;     // 1,5 s
    private static final int MAX_CLICK_RETRIES = 2;
    /** So oft (je SETTLE_TICKS) auf einen noch nicht geladenen Weiter-/Historie-Button warten. */
    private static final int MAX_BUTTON_WAITS = 7;
    private static final int OPEN_TIMEOUT = 100;   // 5 s
    private static final int PAGE_TIMEOUT = 60;    // 3 s
    /** Automatischer Scan erst, wenn der Spieler so lange nichts mit Items gemacht hat. */
    private static final long IDLE_BEFORE_SCAN = 4000;

    static State state = State.IDLE;
    private static Job job;
    private static Phase phase;
    private static Job requested;
    private static boolean manual;
    /** Sniper-Scan über ALLE Seiten (Voll-Scan). */
    private static boolean full;
    private static long nextScanAt = 0, nextFullAt = 0;
    private static volatile long lastActionAt = 0;

    private static int containerId = -1;
    private static int startTick, clickTick, lastUpdateTick, clickAt, pendingSlot;
    private static int updates, updatesAtClick, clickRetries, buttonWaits;
    public static String lastEndReason = "";
    private static int page, totalPages, historyEntries, newSales;
    private static String lastSig;
    private static final Set<String> seenSigs = new HashSet<>();
    private static final List<Listing> found = new ArrayList<>();
    /** Alle Auktionen (auch ohne SKP) des laufenden Scans. */
    private static final List<Listing> allThisScan = new ArrayList<>();
    /** Schnappschuss des letzten KOMPLETTEN Scans – Grundlage für die AH-Ansicht. */
    public static List<Listing> ahListings = new ArrayList<>();
    public static long ahListingsAt;
    public static int ahVersion;
    /** GOTO: gesuchtes Angebot + vermutete Seite. */
    private static String gotoIdentity;
    private static int gotoPage, gotoSlot = -1;
    /** BIDS: 0 = erste Ansicht, 1 = nach Umschalten "beendete anzeigen/ausblenden". */
    private static int watchPass;
    private static int bidEntries;
    private static net.minecraft.network.chat.Component lastTitle = net.minecraft.network.chat.Component.literal("Auktionshaus");
    public static String gotoStatus = "";
    private static String lastTitleWarn;
    private static int swallowOpenUntil = -1;

    private static final Map<String, Long> notified = new HashMap<>();

    /** Letzte Treffer fürs Menü (neueste zuerst). */
    public static final class Hit {
        public final long time; public final String name, id, signer; public final int count, page; public final double price, target;
        public final Listing listing;
        Hit(Listing l, Watchlist.Entry e) {
            listing = l;
            time = System.currentTimeMillis(); name = l.name; id = l.id; signer = l.signer; count = l.count; page = l.page;
            price = l.price; target = e.maxPrice;
        }
    }
    public static final Deque<Hit> hits = new ArrayDeque<>();
    /** Letzter abgeschlossener Scan (für die Statuszeile im Menü). */
    public static long lastScanAt, lastDurationMs;
    private static long startMs;
    public static String lastScanInfo = "noch kein Scan";

    public static long nextScanAt() { return nextScanAt; }
    public static int progress() { return totalPages; }
    public static boolean isFull() { return full && state != State.IDLE; }
    public static long nextFullAt() { return nextFullAt; }
    public static boolean inHistory() { return phase == Phase.HISTORY && state != State.IDLE; }
    public static Job currentJob() { return state == State.IDLE ? null : job; }
    public static boolean waitingForIdle() {
        return Config.active && state == State.IDLE && System.currentTimeMillis() - lastActionAt <= IDLE_BEFORE_SCAN;
    }

    /** Pakete, die zeigen, dass der Spieler gerade selbst mit Items/Welt interagiert. */
    private static final Set<Class<?>> PLAYER_ACTIONS = Set.of(
            ServerboundSetCarriedItemPacket.class, ServerboundUseItemPacket.class, ServerboundUseItemOnPacket.class,
            ServerboundPlayerActionPacket.class, ServerboundAttackPacket.class, ServerboundInteractPacket.class,
            ServerboundPunchPacket.class, ServerboundPickItemFromBlockPacket.class, ServerboundPickItemFromEntityPacket.class,
            ServerboundSetCreativeModeSlotPacket.class, ServerboundSelectBundleItemPacket.class,
            ServerboundContainerButtonClickPacket.class, ServerboundContainerSlotStateChangedPacket.class,
            ServerboundPlaceRecipePacket.class, ServerboundRenameItemPacket.class, ServerboundEditBookPacket.class,
            ServerboundSignUpdatePacket.class, ServerboundClientCommandPacket.class, ServerboundSpectatorActionPacket.class,
            ServerboundTeleportToEntityPacket.class);

    public static boolean busy() { return state != State.IDLE; }

    public static void request(Job j) { requested = j; }

    /** Blättert im Hintergrund zum Angebot und zeigt dann das echte AH mit markiertem Slot. */
    public static void gotoListing(Listing l) {
        if (busy()) { AhSniper.msg("§7Es läuft gerade ein Scan – gleich nochmal versuchen."); return; }
        gotoIdentity = l.identity();
        gotoPage = l.page;
        gotoStatus = "Suche … (vermutlich Seite " + l.page + ")";
        gotoSlot = -1;
        requested = Job.GOTO;
    }

    /** Ziel gefunden: Scan beenden OHNE zu schließen und das AH-Fenster sichtbar machen. */
    private static void reveal(Minecraft mc, LocalPlayer p, int slot) {
        int id = containerId;
        gotoStatus = "";
        if (slot >= 0) Highlight.set(id, slot, gotoIdentity);
        reset();                                   // Zustand IDLE, Container bleibt offen
        AbstractContainerMenu menu = p.containerMenu;
        if (menu instanceof net.minecraft.world.inventory.ChestMenu cm && menu.containerId == id) {
            mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.ContainerScreen(cm, p.getInventory(), lastTitle));
            AhSniper.msg(slot >= 0 ? "§aGefunden auf Seite " + page + " §7– golden markiert. Kaufen wie gewohnt per Klick."
                    : "§aAuktion geöffnet §7– kaufen/bieten wie gewohnt per Klick.");
        } else {
            AhSniper.msg("§eDieses Fenster kann ich nicht anzeigen – öffne das AH bitte selbst (Seite " + page + ").");
            p.connection.send(new ServerboundContainerClosePacket(id));
            if (p.containerMenu.containerId == id) p.containerMenu = p.inventoryMenu;
        }
    }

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
                long now = System.currentTimeMillis();
                Job want = requested;
                if (want == null && Config.active && now >= nextScanAt && now - lastActionAt > IDLE_BEFORE_SCAN) want = Job.SNIPE;
                if (want == null) return;
                if (!Hooks.scanOk()) {
                    if (requested != null) AhSniper.msg("§cNicht möglich: Hook fürs unsichtbare Öffnen fehlt (siehe ahsniper/log.txt).");
                    requested = null;
                    nextScanAt = now + 60_000L;
                    return;
                }
                boolean free = mc.gui.screen() == null || mc.gui.screen() instanceof SniperScreen;
                if (free && p.containerMenu == p.inventoryMenu && !Dump.armed) start(mc, want);
            }
            case WAIT_OPEN -> {
                if (t - startTick > OPEN_TIMEOUT) abort("AH hat sich nicht geöffnet (Timeout). Stimmt der Befehl /" + Config.command + "?");
            }
            case WAIT_PAGE -> {
                if (p.containerMenu.containerId != containerId) { finish("Server hat das Menü geschlossen"); return; }
                if (updates > updatesAtClick) state = State.SETTLE;
                else if (pendingSlot >= 0 && clickRetries < MAX_CLICK_RETRIES && t - clickTick > CLICK_RETRY) {
                    clickRetries++;
                    AhSniper.log("Scan: keine Antwort auf Klick (Slot " + pendingSlot + "), wiederhole " + clickRetries + "/" + MAX_CLICK_RETRIES);
                    mc.gameMode.handleContainerInput(containerId, pendingSlot, 0, ContainerInput.PICKUP, p);
                    clickTick = t;
                    updatesAtClick = updates;
                }
                else if (t - clickTick > PAGE_TIMEOUT) {
                    if (phase == Phase.DETAIL) reveal(mc, p, gotoSlot);    // Detail ging nicht auf -> AH-Seite markiert zeigen
                    else finish("keine neue Seite (Timeout)");
                }
            }
            case SETTLE -> {
                if (p.containerMenu.containerId != containerId) { finish("Server hat das Menü geschlossen"); return; }
                if (t - lastUpdateTick >= SETTLE_TICKS) readPage(mc, p);
            }
            case WAIT_CLICK -> {
                if (p.containerMenu.containerId != containerId) { finish("Server hat das Menü geschlossen"); return; }
                if (t >= clickAt) {
                    mc.gameMode.handleContainerInput(containerId, pendingSlot, 0, ContainerInput.PICKUP, p);
                    state = State.WAIT_PAGE;
                    clickTick = t;
                    updatesAtClick = updates;
                }
            }
        }
    }

    private static void start(Minecraft mc, Job j) {
        manual = requested != null;
        long nowMs = System.currentTimeMillis();
        full = j == Job.SNIPE && (manual || Config.maxPages <= 0 || (Config.fullScanMinutes > 0 && nowMs >= nextFullAt));
        if (full) nextFullAt = nowMs + Math.max(1, Config.fullScanMinutes) * 60_000L;
        requested = null;
        job = j;
        phase = Phase.AH;
        nextScanAt = System.currentTimeMillis() + Math.max(Config.MIN_INTERVAL, Config.interval) * 1000L;
        state = State.WAIT_OPEN;
        startTick = AhSniper.ticks;
        startMs = System.currentTimeMillis();
        containerId = -1;
        page = 0; totalPages = 0; historyEntries = 0; newSales = 0; watchPass = 0; bidEntries = 0;
        lastSig = null;
        seenSigs.clear();
        found.clear();
        allThisScan.clear();
        updates = 0;
        pendingSlot = -1; clickRetries = 0; buttonWaits = 0;
        if (manual) AhSniper.msg(switch (j) {
            case SNIPE -> "§7Scanne alle AH-Seiten …";
            case MARKET -> "§7Lese alle AH-Seiten für den Richtwert … §8(nichts anklicken, bis es fertig ist)";
            case HISTORY -> "§7Lese die Auktionshistorie … §8(nichts anklicken, bis es fertig ist)";
            case GOTO -> "§7Suche das Angebot im AH …";
            case BIDS -> "§7Lese deine Gebote … §8(nichts anklicken, bis es fertig ist)";
        });
        mc.getConnection().sendCommand(Config.command);
    }

    // ------------------------------------------------------------------ Pakete

    /** Vor jedem ausgehenden Paket (Main-Thread). Spieler-Aktion während Scan -> AH vorher schließen. */
    public static void beforeSend(Packet<?> pkt) {
        if (!PLAYER_ACTIONS.contains(pkt.getClass())) return;
        lastActionAt = System.currentTimeMillis();
        if (state != State.IDLE) abortForPlayer();
    }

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
        boolean ourHistoryClick = (job == Job.HISTORY && phase == Phase.HISTORY) || (job == Job.GOTO && phase == Phase.DETAIL)
                || (job == Job.BIDS && phase == Phase.WATCH);
        if (ourHistoryClick && !Config.isHistoryTitle(title)) AhSniper.log("Historie-Fenster heißt: '" + title + "'");
        if (!ourHistoryClick && !Config.isAhTitle(title) && !Config.isHistoryTitle(title)) {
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
        lastTitle = pkt.getTitle();
        state = State.WAIT_PAGE;
        clickTick = AhSniper.ticks;
        updatesAtClick = updates;
        pendingSlot = -1;                 // neues Fenster: den alten Klick NICHT wiederholen
        return true;
    }

    public static void onContainerUpdate(int id) {
        if (state != State.IDLE && id == containerId && id != 0) {
            updates++;
            lastUpdateTick = AhSniper.ticks;
        }
    }

    /** Ein Bildschirm soll geöffnet werden, während wir scannen -> Scan abbrechen, Spieler hat Vorrang. */
    public static void onSetScreen(Object next) {
        if (state != State.IDLE && next != null && !(next instanceof SniperScreen)) abortForPlayer();
    }

    // ------------------------------------------------------------------ Seite lesen

    private static void readPage(Minecraft mc, LocalPlayer p) {
        List<Slot> top = topSlots(p.containerMenu, p);
        StringBuilder sig = new StringBuilder();
        for (Slot s : top) {
            ItemStack st = s.getItem();
            if (!st.isEmpty()) sig.append(s.index).append(':').append(AhSniper.itemId(st)).append(':')
                    .append(st.getCount()).append(':').append(AhSniper.plain(st.getHoverName()))
                    .append(Listing.loreLines(st).hashCode()).append(';');
        }
        String sg = sig.toString();
        if (sg.equals(lastSig) && AhSniper.ticks - clickTick < PAGE_TIMEOUT) {
            state = State.WAIT_PAGE;           // nur ein Resync nach dem Klick -> weiter warten
            updatesAtClick = updates;
            return;
        }
        if (phase == Phase.DETAIL) { reveal(mc, p, -1); return; }      // Auktions-Detailseite ist da
        if (seenSigs.contains(sg)) { finish("Seite wiederholt sich (Ende)"); return; }
        // Button für den nächsten Schritt evtl. noch nicht geladen -> kurz warten statt aufzuhören
        boolean needHistoryBtn = phase == Phase.AH && job == Job.HISTORY;
        boolean needWatchBtn = phase == Phase.AH && job == Job.BIDS;
        int nextBtn = needHistoryBtn ? findHistoryButton(top) : needWatchBtn ? findButton(top, WATCH_BTN) : findNextButton(top);
        if (nextBtn < 0 && buttonWaits < MAX_BUTTON_WAITS) {
            buttonWaits++;
            lastUpdateTick = AhSniper.ticks;
            state = State.SETTLE;
            return;
        }
        seenSigs.add(sg);
        lastSig = sg;
        page++;
        totalPages++;

        if (phase == Phase.AH) {
            int priced = 0;
            for (Slot s : top) {
                ItemStack st = s.getItem();
                if (st.isEmpty()) continue;
                Listing l = new Listing(page, s.index, st);
                if (l.isAuction()) allThisScan.add(l);
                if (l.price != null) { found.add(l); Market.observeOffer(l); priced++; }
                if (job == Job.GOTO && l.identity().equals(gotoIdentity)) {
                    // Gefunden: Auktion anklicken ("Klicke, um die Auktion zu öffnen") – kaufen tut der Spieler selbst
                    AhSniper.log("GOTO: gefunden auf Seite " + page + ", Slot " + s.index + " – öffne Auktion");
                    gotoSlot = s.index;
                    phase = Phase.DETAIL;
                    scheduleClick(s.index);
                    return;
                }
            }
            AhSniper.log("Scan (" + job + ") Seite " + page + ": " + priced + " Angebote mit SKP");

            if (job == Job.BIDS) {
                if (nextBtn < 0) { AhSniper.msg("§cButton \"Meine beobachteten Auktionen\" nicht gefunden."); finish("Beobachtet-Button fehlt"); return; }
                phase = Phase.WATCH;
                page = 0;
                seenSigs.clear();
                scheduleClick(nextBtn);
                return;
            }
            if (job == Job.HISTORY) {
                int h = nextBtn;
                if (h < 0) {
                    AhSniper.msg("§cHistorie-Button im AH nicht gefunden. §7(/sniper set historieslot <nr> oder historiename …, Tipp: /sniper dump)");
                    finish("Historie-Button nicht gefunden");
                    return;
                }
                AhSniper.log("Historie-Button: Slot " + h + " '" + AhSniper.plain(p.containerMenu.getSlot(h).getItem().getHoverName()) + "'");
                phase = Phase.HISTORY;
                page = 0;
                seenSigs.clear();            // lastSig bleibt: alte AH-Seite nicht als Historie lesen
                scheduleClick(h);
                return;
            }
            if (job == Job.GOTO) gotoStatus = "Suche … Seite " + page;
            int cap = job == Job.SNIPE && !full && Config.maxPages > 0 ? Config.maxPages : Config.marketPages;
            if (page >= cap) { finish("Seitenlimit " + cap); return; }
        } else if (phase == Phase.WATCH) {
            for (Slot s : top) {
                if (!s.hasItem() || lastRow(top).contains(s)) continue;
                int before = Bids.version;
                Bids.observe(s.getItem());
                if (Bids.version != before) bidEntries++;
            }
            AhSniper.log("Gebote: Ansicht " + (watchPass + 1) + " Seite " + page + " gelesen");
            if (nextBtn < 0 || page >= Config.historyPages) {
                // Ende dieser Ansicht -> einmal "Beendete Auktionen anzeigen/ausblenden" umschalten, dann die andere Ansicht lesen
                int toggle = findButton(top, TOGGLE_BTN);
                if (toggle >= 0) {
                    if (watchPass == 0) {
                        watchPass = 1; page = 0; seenSigs.clear();
                        scheduleClick(toggle);
                    } else {
                        // Schalter zurückstellen, damit dein /ah so bleibt wie vorher
                        mc.gameMode.handleContainerInput(containerId, toggle, 0, ContainerInput.PICKUP, p);
                        finish("Gebote gelesen");
                    }
                    return;
                }
                finish("Gebote gelesen");
                return;
            }
            scheduleClick(nextBtn);
            return;
        } else {
            for (Slot s : top) {
                ItemStack st = s.getItem();
                if (st.isEmpty() || Price.sold(Listing.loreLines(st)) == null) continue;
                historyEntries++;
                if (Market.observeSale(st)) newSales++;
            }
            AhSniper.log("Historie Seite " + page + " gelesen");
            if (page >= Config.historyPages) { finish("Seitenlimit " + Config.historyPages); return; }
        }
        if (nextBtn < 0) { finish("letzte Seite (kein Weiter-Button)"); return; }
        scheduleClick(nextBtn);
    }

    private static void scheduleClick(int slot) {
        pendingSlot = slot;
        clickRetries = 0;
        buttonWaits = 0;
        clickAt = AhSniper.ticks + (job == Job.SNIPE && !full ? 0 : (int) Math.round(Config.pageDelay * 20));
        state = State.WAIT_CLICK;
    }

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
        // Nur in der untersten Reihe (Navigationsleiste) suchen – nie ein Auktions-Item anklicken
        for (Slot s : lastRow(top)) {
            if (!s.hasItem()) continue;
            ItemStack st = s.getItem();
            String name = AhSniper.plain(st.getHoverName());
            if (Config.nextNameP().matcher(name).find() && Price.skp(Listing.loreLines(st)) == null) return s.index;
        }
        return -1;
    }

    /** Unterste Reihe des Containers (Buttons). */
    public static List<Slot> lastRow(List<Slot> top) {
        if (top.size() < 9) return top;
        return top.subList(top.size() - 9, top.size());
    }

    private static final java.util.regex.Pattern WATCH_BTN = java.util.regex.Pattern.compile("(?i)beobachtet");
    private static final java.util.regex.Pattern TOGGLE_BTN = java.util.regex.Pattern.compile("(?i)beendete\\s+auktionen");

    /** Button in der untersten Reihe nach Namen. */
    public static int findButton(List<Slot> top, java.util.regex.Pattern name) {
        for (Slot s : lastRow(top)) {
            if (s.hasItem() && name.matcher(AhSniper.plain(s.getItem().getHoverName())).find()) return s.index;
        }
        return -1;
    }

    /** @return Slot-Index des Historie-Buttons oder -1. */
    public static int findHistoryButton(List<Slot> top) {
        if (Config.historySlot >= 0) {
            for (Slot s : top) if (s.index == Config.historySlot && s.hasItem()) return s.index;
            return -1;
        }
        for (Slot s : lastRow(top)) {
            if (!s.hasItem()) continue;
            ItemStack st = s.getItem();
            if (Config.historyNameP().matcher(AhSniper.plain(st.getHoverName())).find() && Price.skp(Listing.loreLines(st)) == null)
                return s.index;
        }
        // Rückfall: unten links, zweiter Slot der letzten Reihe
        if (top.size() >= 18) {
            Slot s = top.get(top.size() - 9 + 1);
            if (s.hasItem() && Price.skp(Listing.loreLines(s.getItem())) == null) return s.index;
        }
        return -1;
    }

    // ------------------------------------------------------------------ Ende

    private static void finish() { finish("fertig"); }

    private static void finish(String reason) {
        lastEndReason = reason;
        boolean completeAh = phase == Phase.AH && job != Job.HISTORY && (job == Job.MARKET || full)
                && (reason.startsWith("letzte Seite") || reason.startsWith("Seite wiederholt"));
        if (completeAh) {
            Market.completeScan(startMs);
            ahListings = new ArrayList<>(allThisScan);
            ahListingsAt = System.currentTimeMillis();
            ahVersion++;
        }
        if (job == Job.GOTO) {
            gotoStatus = "";
            if (reason.startsWith("letzte Seite") || reason.startsWith("Seite wiederholt")) {
                AhSniper.msg("§eDas Angebot ist nicht mehr im AH §7(verkauft oder abgelaufen).");
                final String gone = gotoIdentity;
                ahListings.removeIf(x -> x.identity().equals(gone));
                ahVersion++;
            } else AhSniper.msg("§eAngebot konnte nicht geöffnet werden §7(" + reason + ") – nochmal versuchen.");
        }
        AhSniper.log("Scan (" + job + ") beendet nach " + totalPages + " Seite(n): " + reason);
        lastDurationMs = System.currentTimeMillis() - startMs;
        closeContainer();
        List<Listing> items = new ArrayList<>(found);
        boolean wasManual = manual;
        Job j = job;
        Phase ph = phase;
        int pages = totalPages, entries = historyEntries, fresh = newSales;
        reset();
        Market.save();
        if (j != Job.GOTO) evaluate(items, pages, wasManual && j == Job.SNIPE);
        if (j == Job.MARKET && wasManual)
            AhSniper.msg("§aMarkt gelesen: §f" + pages + "§7 Seite(n), §f" + items.size() + "§7 Angebote mit SKP. §8(" + Market.offerCount() + " Angebote gespeichert)");
        if (j == Job.BIDS) AhSniper.msg("§aGebote aktualisiert: §f" + Bids.count(Bids.Status.LEADING) + "§7 führend, §f"
                + Bids.count(Bids.Status.OUTBID) + "§7 überboten, §f" + Bids.count(Bids.Status.WON) + "§7 gewonnen, §f" + Bids.count(Bids.Status.LOST) + "§7 verloren.");
        if (j == Job.HISTORY) {
            if (ph == Phase.HISTORY) AhSniper.msg("§aHistorie gelesen: §f" + entries + "§7 Einträge, davon §f" + fresh + "§7 neu. §8(" + Market.saleCount() + " Verkäufe gespeichert)");
            if (ph == Phase.HISTORY && entries == 0) AhSniper.msg("§eKeine Verkaufspreise erkannt – bitte /sniper dump in der Historie machen und mir schicken.");
        }
    }

    /** Spieler macht etwas -> sofort schließen, still (bei manuellen Jobs mit Hinweis). */
    private static void abortForPlayer() {
        if (state == State.IDLE) return;
        boolean wasManual = manual;
        Job j = job;
        abort(null);
        if (wasManual && j != Job.SNIPE) AhSniper.msg("§eAbgebrochen, weil du etwas geöffnet/benutzt hast. Einfach nochmal starten.");
    }

    public static void abort(String reason) {
        if (state == State.IDLE) return;
        if (state == State.WAIT_OPEN) swallowOpenUntil = AhSniper.ticks + OPEN_TIMEOUT;
        State was = state;
        state = State.IDLE;           // zuerst: das Schließen-Paket soll nicht erneut hier landen
        if (was != State.WAIT_OPEN) closeContainer();
        if (reason != null) {
            AhSniper.msg("§c" + reason);
            AhSniper.log("Scan abgebrochen: " + reason);
        }
        reset();
        Market.save();
    }

    private static void closeContainer() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || containerId <= 0) return;
        int id = containerId;
        containerId = -1;
        p.connection.send(new ServerboundContainerClosePacket(id));
        if (p.containerMenu.containerId == id) p.containerMenu = p.inventoryMenu;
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
        int hitCount = 0, fresh = 0;
        for (Listing l : items) {
            Watchlist.Entry e = Watchlist.hit(l);
            if (e == null) {
                if (Watchlist.priceOkWrongSigner(l)) AhSniper.log("Kein Treffer (andere/keine Signierung: " + l.signer + "): " + l.name + " SKP " + l.price);
                continue;
            }
            hitCount++;
            Long last = notified.get(l.key());
            if (last != null && now - last < remind && !wasManual) continue;
            notified.put(l.key(), now);
            fresh++;
            hits.addFirst(new Hit(l, e));
            while (hits.size() > 50) hits.removeLast();
            AhSniper.msg("§a§lTREFFER §f" + (l.count > 1 ? l.count + "x " : "") + l.name + (l.signer != null ? " §7(sig. " + l.signer + ")" : "") + " §7für §e" + AhSniper.fmt(l.price)
                    + " §7(Ziel ≤ " + AhSniper.fmt(e.maxPrice) + ") §8Seite " + l.page);
            AhSniper.log("TREFFER " + l.name + " (" + l.id + ") SKP " + l.price + " Ziel " + e.maxPrice + " Seite " + l.page + " Slot " + l.slot);
        }
        if (fresh > 0) AhSniper.ding();
        AhSniper.log("Scan fertig: " + pages + " Seite(n), " + items.size() + " Angebote, " + hitCount + " Treffer");
        lastScanAt = now;
        lastScanInfo = pages + " Seite(n) in " + String.format(java.util.Locale.GERMANY, "%.1f", lastDurationMs / 1000.0) + " s, " + hitCount + " Treffer" + (lastEndReason.startsWith("letzte Seite") || lastEndReason.startsWith("Seite wiederholt") ? "" : " (Ende: " + lastEndReason + ")");
        if (wasManual) AhSniper.msg("§7Scan fertig: §f" + pages + "§7 Seite(n), §f" + items.size() + "§7 Angebote mit SKP, §f" + hitCount + "§7 Treffer.");
    }
}
