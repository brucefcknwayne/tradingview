package de.ahsniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.core.component.DataComponents;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Lern-/Debug-Modus: /sniper dump, dann das AH ganz normal öffnen, einmal auf "nächste Seite" klicken, schließen.
 * Jede (neue) Seite wird mit allen Slots, Namen, Lore und Komponenten (NBT) in ahsniper/dump-*.txt geschrieben,
 * zusätzlich jeder Klick mit Slot-Nummer.
 */
public final class Dump {
    private Dump() { }

    public static boolean armed;
    private static Path file;
    private static boolean pending;
    private static int lastUpdate;
    private static int section;
    private static String lastSig;
    /** Tick, seit dem kein Menü mehr offen ist (-1 = Menü offen). Dump endet erst nach 5 s ohne Menü. */
    private static int closedAt = -1;

    public static void arm() {
        armed = true;
        file = null;
        pending = false;
        section = 0;
        lastSig = null;
        closedAt = -1;
    }

    /** Zweites /sniper dump: sofort beenden. */
    public static void stop() {
        if (!armed) return;
        armed = false;
        if (file != null) AhSniper.msg("§aDump fertig: §f" + file.toAbsolutePath());
        else AhSniper.msg("§7Lernmodus beendet (nichts aufgezeichnet).");
    }

    public static void onContainerUpdate(int id) {
        if (!armed || id == 0 || Scanner.busy()) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || p.containerMenu.containerId != id) return;
        pending = true;
        lastUpdate = AhSniper.ticks;
    }

    static void tick() {
        if (armed && file != null && closedAt >= 0 && AhSniper.ticks - closedAt > 100) {
            if (pending) { pending = false; try { writePage(); } catch (Throwable ignored) { } }
            armed = false;
            AhSniper.msg("§aDump fertig: §f" + file.toAbsolutePath());
            AhSniper.msg("§7Schick mir diese Datei – dann stelle ich alles exakt ein.");
            return;
        }
        if (!armed || !pending) return;
        if (AhSniper.ticks - lastUpdate < 10) return; // 0,5 s Ruhe abwarten, dann ist die Seite komplett
        pending = false;
        try { writePage(); } catch (Throwable t) { AhSniper.log("Dump fehlgeschlagen", t); AhSniper.msg("§cDump fehlgeschlagen: " + t); }
    }

    /** Fenster geht zu -> Dump fertig. */
    public static void onScreenChange(Screen old, Screen next) {
        if (!armed || file == null) return;
        // Server schließt bei "Zurück" oft kurz und öffnet neu -> erst nach 5 s ohne Menü beenden
        if (next instanceof AbstractContainerScreen<?>) closedAt = -1;
        else if (old instanceof AbstractContainerScreen<?>) {
            if (pending) { pending = false; try { writePage(); } catch (Throwable ignored) { } }
            closedAt = AhSniper.ticks;
        }
    }

    public static void onSlotClicked(Slot slot, int slotId, int button, ContainerInput input) {
        if (!armed || file == null) return;
        String what = slot != null && slot.hasItem() ? AhSniper.plain(slot.getItem().getHoverName()) + " (" + AhSniper.itemId(slot.getItem()) + ")" : "(leer)";
        append("\n>>> KLICK: slot=" + slotId + " button=" + button + " art=" + input + " item=" + what + "\n");
    }

    private static void writePage() throws Exception {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;
        AbstractContainerMenu menu = p.containerMenu;
        if (menu.containerId == 0) return;
        List<Slot> top = Scanner.topSlots(menu, p);

        StringBuilder sig = new StringBuilder();
        for (Slot s : top) if (s.hasItem()) sig.append(s.index).append(AhSniper.plain(s.getItem().getHoverName())).append(Listing.loreLines(s.getItem())).append(';');
        if (sig.toString().equals(lastSig)) return;
        lastSig = sig.toString();

        if (file == null) {
            file = AhSniper.dir.resolve("dump-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".txt");
            append("AH-Sniper Dump " + LocalDateTime.now() + "\nServer: " + server(mc) + "\n"
                    + "Aktuelle Einstellungen: " + Config.values() + "\n");
        }
        section++;
        String title = mc.gui.screen() != null ? AhSniper.plain(mc.gui.screen().getTitle()) : "?";
        String type;
        try { type = String.valueOf(BuiltInRegistries.MENU.getKey(menu.getType())); } catch (Throwable t) { type = "?"; }

        StringBuilder b = new StringBuilder();
        b.append("\n==================== Abschnitt ").append(section).append(" ====================\n");
        b.append("Titel (plain): ").append(title).append('\n');
        if (mc.gui.screen() != null) b.append("Titel (roh):   ").append(mc.gui.screen().getTitle()).append('\n');
        b.append("Titel passt zu titel-Regex: ").append(Config.isAhTitle(title)).append('\n');
        b.append("Menü-Typ: ").append(type).append("   containerId: ").append(menu.containerId)
         .append("   stateId: ").append(menu.getStateId()).append('\n');
        b.append("Container-Slots (ohne Spielerinventar): ").append(top.size())
         .append("  (= ").append(top.size() / 9).append(" Reihen)\n");
        int next = Scanner.findNextButton(top);
        b.append("Erkannter 'Nächste Seite'-Slot: ").append(next).append('\n');

        Item.TooltipContext ctx = mc.level != null ? Item.TooltipContext.of(mc.level) : Item.TooltipContext.EMPTY;
        for (Slot s : top) {
            ItemStack st = s.getItem();
            if (st.isEmpty()) continue;
            b.append("\n--- Slot ").append(s.index).append(" (Reihe ").append(s.index / 9 + 1).append(", Spalte ").append(s.index % 9 + 1).append(") ---\n");
            b.append("ID: ").append(AhSniper.itemId(st)).append("   Anzahl: ").append(st.getCount()).append('\n');
            b.append("Name: ").append(AhSniper.plain(st.getHoverName())).append('\n');
            b.append("Name roh: ").append(st.getHoverName()).append('\n');
            Component cn = st.getCustomName();
            if (cn != null) b.append("CustomName: ").append(cn.getString()).append('\n');
            ItemLore lore = st.getComponents().get(DataComponents.LORE);
            if (lore != null && !lore.lines().isEmpty()) {
                b.append("Lore:\n");
                for (Component c : lore.lines()) {
                    b.append("   | ").append(AhSniper.plain(c)).append('\n');
                    b.append("   | roh: ").append(c.getString().replace("§", "&")).append('\n');
                }
            }
            Double skp = Price.skp(Listing.loreLines(st));
            b.append("=> erkannter SKP: ").append(skp == null ? "KEINER" : AhSniper.fmt(skp)).append('\n');
            try {
                b.append("Tooltip:\n");
                for (Component c : st.getTooltipLines(ctx, p, TooltipFlag.ADVANCED)) b.append("   ~ ").append(c.getString().replace("§", "&")).append('\n');
            } catch (Throwable t) { b.append("   (Tooltip-Fehler: ").append(t).append(")\n"); }
            b.append("Komponenten/NBT: ").append(st.getComponentsPatch()).append('\n');
        }
        append(b.toString());
        AhSniper.msg("§7Dump: Abschnitt " + section + " gespeichert (" + top.size() + " Slots).");
    }

    private static String server(Minecraft mc) {
        var sd = mc.getCurrentServer();
        return sd == null || sd.ip == null ? "einzelspieler" : sd.ip;
    }

    private static void append(String s) {
        try {
            Files.writeString(file, s, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) { AhSniper.log("Dump schreiben fehlgeschlagen", e); }
    }
}
