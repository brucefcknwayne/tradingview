package de.ahsniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Hauptmenü (/sniper): Watchlist, Treffer, Preise, Einstellungen.
 * Alles selbst gezeichnet (eigene Buttons), nur Textfelder sind Minecraft-EditBoxen.
 */
public class SniperScreen extends Screen {

    // ---------- Farben
    private static final int C_SHADOW = 0x90000000, C_BORDER = 0xFF33333F, C_BG_TOP = 0xF2151520, C_BG_BOT = 0xF20E0E15;
    private static final int C_HEAD_TOP = 0xFF262634, C_HEAD_BOT = 0xFF1B1B26, C_ACCENT = 0xFFF0B232, C_ACCENT_DIM = 0xFF8A6A22;
    private static final int C_ROW_A = 0x14FFFFFF, C_ROW_B = 0x08FFFFFF, C_ROW_HOVER = 0x26FFFFFF;
    private static final int C_TEXT = 0xFFF2F2F5, C_GRAY = 0xFFA3A3B3, C_DARK = 0xFF6B6B7B;
    private static final int C_GREEN = 0xFF5BE38A, C_RED = 0xFFFF6B6B, C_GOLD = 0xFFFFCB52, C_BLUE = 0xFF6EC1FF, C_PURPLE = 0xFFD58CFF;
    private static final int B_NORMAL = 0xFF2A2A38, B_HOVER = 0xFF3A3A4E, B_GREEN = 0xFF256B3E, B_GREEN_H = 0xFF2F8A50,
            B_RED = 0xFF6E2A2A, B_RED_H = 0xFF8E3636, B_GOLD = 0xFF7A5A16, B_GOLD_H = 0xFF9A741E;

    private enum Tab { WATCH("Watchlist"), HITS("Treffer"), PRICES("Preise"), SETTINGS("Einstellungen");
        final String label; Tab(String l) { label = l; } }

    private static Tab tab = Tab.WATCH;
    private int scroll;

    // Watchlist-Bearbeitung
    private Watchlist.Entry editing;
    private boolean adding;
    private String addName = "", addPrice = "", editPrice = "", search = "";
    private EditBox addNameBox, addPriceBox, editBox, searchBox;
    private String flash = "";
    private int flashUntil;

    /** Selbst gezeichnete Buttons des letzten Frames (für Klicks). */
    private final List<Btn> btns = new ArrayList<>();
    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private record Btn(int x, int y, int w, int h, Runnable action) {
        boolean hit(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    public SniperScreen() {
        super(Component.literal("AH-Sniper"));
    }

    // ------------------------------------------------------------------ Layout

    private int pw() { return Math.min(width - 16, 440); }
    private int ph() { return Math.min(height - 16, 270); }
    private int px() { return (width - pw()) / 2; }
    private int py() { return (height - ph()) / 2; }
    private int contentTop() { return py() + 50; }
    private int contentBottom() { return py() + ph() - 20; }
    private static final int ROW_H = 24;

    @Override
    protected void init() {
        addNameBox = addPriceBox = editBox = searchBox = null;
        int x = px() + 10, w = pw() - 20;
        if (tab == Tab.WATCH && adding) {
            int y = contentTop() + 26;
            addNameBox = box(x + 2, y, w - 210, addName, "Name oder Item-ID (z. B. diamond)");
            addNameBox.setResponder(s -> addName = s);
            addPriceBox = box(x + w - 202, y, 90, addPrice, "Zielpreis");
            addPriceBox.setResponder(s -> addPrice = s);
            setInitialFocus(addNameBox);
        }
        if (tab == Tab.WATCH && editing != null) {
            int idx = Watchlist.entries.indexOf(editing);
            int rowY = listTop() + (idx - scroll) * ROW_H;
            if (idx >= 0 && rowY >= listTop() && rowY + ROW_H <= contentBottom()) {
                editBox = box(x + w - 196, rowY + 3, 90, editPrice, "Zielpreis");
                editBox.setResponder(s -> editPrice = s);
                setInitialFocus(editBox);
            } else editing = null;
        }
        if (tab == Tab.PRICES) {
            searchBox = box(x + 2, contentTop() + 26, w - 4, search, "Item suchen …");
            searchBox.setResponder(s -> { search = s; scroll = 0; });
        }
    }

    private EditBox box(int x, int y, int w, String value, String hint) {
        EditBox b = new EditBox(font, x, y, w, 18, Component.literal(hint));
        b.setMaxLength(100);
        b.setValue(value);
        b.setHint(Component.literal("§8" + hint));
        addRenderableWidget(b);
        return b;
    }

    private int listTop() {
        return switch (tab) {
            case WATCH -> contentTop() + (adding ? 50 : 26);
            case HITS -> contentTop() + 26;
            case PRICES -> contentTop() + 50;
            case SETTINGS -> contentTop();
        };
    }

    private int visibleRows() { return Math.max(1, (contentBottom() - listTop()) / ROW_H); }

    // ------------------------------------------------------------------ Zeichnen

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        btns.clear();
        hoverTip = null;
        int x = px(), y = py(), w = pw(), h = ph();

        // Rahmen + Hintergrund
        g.fill(x - 3, y - 3, x + w + 3, y + h + 3, C_SHADOW);
        g.fillGradient(x, y, x + w, y + h, C_BG_TOP, C_BG_BOT);
        g.outline(x - 1, y - 1, w + 2, h + 2, C_BORDER);

        // Kopf
        g.fillGradient(x, y, x + w, y + 30, C_HEAD_TOP, C_HEAD_BOT);
        g.fill(x, y + 30, x + w, y + 31, C_ACCENT);
        g.item(new ItemStack(net.minecraft.world.item.Items.SPYGLASS), x + 8, y + 7);
        g.text(font, "§lAH-Sniper", x + 28, y + 6, C_ACCENT);
        g.text(font, statusLine(), x + 28, y + 18, C_GRAY);
        // Status-Pille (klickbar: Scan an/aus)
        String pill = Config.active ? "● SCAN AN" : "● SCAN AUS";
        int pwid = font.width(pill) + 14, pxx = x + w - pwid - 8, pyy = y + 8;
        boolean ph = in(mx, my, pxx, pyy, pwid, 15);
        g.fill(pxx, pyy, pxx + pwid, pyy + 15, Config.active ? (ph ? B_GREEN_H : B_GREEN) : (ph ? B_RED_H : B_RED));
        g.outline(pxx, pyy, pwid, 15, Config.active ? 0xFF3FBF6A : 0xFFBF4A4A);
        g.text(font, pill, pxx + 7, pyy + 4, C_TEXT);
        btns.add(new Btn(pxx, pyy, pwid, 15, this::toggleScan));

        // Tabs
        int tx = x + 8, ty = y + 34;
        for (Tab t : Tab.values()) {
            String label = t.label + switch (t) {
                case WATCH -> " (" + Watchlist.entries.size() + ")";
                case HITS -> Scanner.hits.isEmpty() ? "" : " (" + Scanner.hits.size() + ")";
                default -> "";
            };
            int tw = font.width(label) + 16;
            boolean hov = in(mx, my, tx, ty, tw, 14), act = t == tab;
            if (act) g.fill(tx, ty, tx + tw, ty + 14, 0x30F0B232);
            else if (hov) g.fill(tx, ty, tx + tw, ty + 14, 0x18FFFFFF);
            if (act) g.fill(tx, ty + 13, tx + tw, ty + 14, C_ACCENT);
            g.text(font, label, tx + 8, ty + 3, act ? C_ACCENT : (hov ? C_TEXT : C_GRAY));
            btns.add(new Btn(tx, ty, tw, 14, () -> switchTab(t)));
            tx += tw + 4;
        }

        switch (tab) {
            case WATCH -> drawWatch(g, mx, my);
            case HITS -> drawHits(g, mx, my);
            case PRICES -> drawPrices(g, mx, my);
            case SETTINGS -> drawSettings(g, mx, my);
        }

        // Fuß
        g.fill(x, y + h - 18, x + w, y + h - 17, 0x30FFFFFF);
        String foot = "§7Daten: §f" + Market.offerCount() + "§7 Angebote · §f" + Market.saleCount() + "§7 Verkäufe";
        if (AhSniper.ticks < flashUntil && !flash.isEmpty()) foot = flash;
        g.text(font, foot, x + 8, y + h - 13, C_GRAY);
        String esc = "§8ESC schließen";
        g.text(font, esc, x + w - font.width(esc) - 8, y + h - 13, C_DARK);

        super.extractRenderState(g, mx, my, delta);

        if (hoverTip != null) {
            int tipW = font.width(hoverTip) + 8, tipX = Math.min(mx + 10, width - tipW - 2), tipY = my - 16;
            g.fill(tipX, tipY, tipX + tipW, tipY + 13, 0xF0101018);
            g.outline(tipX, tipY, tipW, 13, C_ACCENT_DIM);
            g.text(font, hoverTip, tipX + 4, tipY + 3, C_TEXT);
        }
    }

    private String statusLine() {
        Scanner.Job j = Scanner.currentJob();
        if (j != null) return switch (j) {
            case SNIPE -> "§eScannt gerade … §8(Seite " + Math.max(1, Scanner.progress()) + ")";
            case MARKET -> "§eLiest Markt … §8(Seite " + Math.max(1, Scanner.progress()) + ")";
            case HISTORY -> Scanner.inHistory() ? "§eLiest Historie … §8(" + Scanner.progress() + " Seiten)" : "§eÖffnet Historie …";
        };
        if (!Config.active) return "§7Hintergrund-Scan ist aus";
        if (!Hooks.scanOk()) return "§cScan nicht verfügbar (Hook fehlt)";
        if (Scanner.waitingForIdle()) return "§7Wartet, bis du nichts mehr benutzt …";
        long s = Math.max(0, (Scanner.nextScanAt() - System.currentTimeMillis()) / 1000);
        return "§7Nächster Scan in §f" + s + " s §8· zuletzt: " + Scanner.lastScanInfo;
    }

    // ---------- Watchlist

    private void drawWatch(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + 10, w = pw() - 20, y = contentTop();
        int bx = x;
        bx += button(g, mx, my, bx, y, "+ Neu", adding ? B_GOLD : B_NORMAL, adding ? B_GOLD_H : B_HOVER, () -> {
            adding = !adding; editing = null; rebuildWidgets(); }) + 4;
        bx += button(g, mx, my, bx, y, "+ Item aus Hand", B_NORMAL, B_HOVER, this::addFromHand) + 4;
        g.text(font, "§8Tipp: im AH Shift+Klick auf ein Item", bx + 6, y + 5, C_DARK);

        if (adding) {
            int ay = y + 26;
            button(g, mx, my, x + w - 106, ay, "Hinzufügen", B_GREEN, B_GREEN_H, this::confirmAdd);
        }

        List<Watchlist.Entry> list = Watchlist.entries;
        int top = listTop();
        if (list.isEmpty()) {
            emptyState(g, top, "Noch nichts auf der Watchlist", "Shift+Klick im AH oder \"+ Neu\" / \"+ Item aus Hand\"");
            return;
        }
        clampScroll(list.size());
        int rows = visibleRows();
        for (int i = 0; i < rows && scroll + i < list.size(); i++) {
            Watchlist.Entry e = list.get(scroll + i);
            int ry = top + i * ROW_H;
            boolean hov = in(mx, my, x, ry, w, ROW_H - 2);
            g.fill(x, ry, x + w, ry + ROW_H - 2, hov ? C_ROW_HOVER : (i % 2 == 0 ? C_ROW_A : C_ROW_B));
            if (!e.enabled) g.fill(x, ry, x + 2, ry + ROW_H - 2, C_DARK); else g.fill(x, ry, x + 2, ry + ROW_H - 2, C_ACCENT);

            g.item(icon(e.icon), x + 5, ry + 3);
            int nameColor = e.enabled ? C_TEXT : C_DARK;
            String badge = e.byId ? "ID" : "Name";
            int badgeW = font.width(badge) + 6;
            g.fill(x + 25, ry + 3, x + 25 + badgeW, ry + 12, e.byId ? 0x556EC1FF : 0x55D58CFF);
            g.text(font, badge, x + 28, ry + 4, e.byId ? C_BLUE : C_PURPLE);
            String name = e.byId ? e.value.replace("minecraft:", "") : e.value;
            g.text(font, trim(name, w - 300), x + 29 + badgeW, ry + 4, nameColor);
            Market.Stats st = Market.statsFor(e);
            String sub = (e.signer != null ? "§asig. " + e.signer + "  " : "")
                    + "§7Richtw. §f" + (st.guide != null ? Market.shortMoney(st.guide) : "–")
                    + "  §7Ø §f" + (st.avg != null ? Market.shortMoney(st.avg) : "–")
                    + (e.enabled ? "" : "  §8(pausiert)");
            g.text(font, trim(sub, w - 230), x + 25, ry + 13, C_GRAY);

            // Zielpreis bzw. Bearbeiten
            int px = x + w - 196;
            if (editing == e) {
                button(g, mx, my, px + 94, ry + 3, "✔", B_GREEN, B_GREEN_H, this::confirmEdit);
            } else {
                g.text(font, "§7≤ ", px, ry + 8, C_GRAY);
                g.text(font, Market.money(e.maxPrice), px + font.width("≤ "), ry + 8, e.enabled ? C_GOLD : C_DARK);
            }
            // Aktionen
            int ax = x + w - 70;
            final Watchlist.Entry fe = e;
            ax += iconButton(g, mx, my, ax, ry + 3, "✎", "Preis ändern", () -> startEdit(fe)) + 3;
            ax += iconButton(g, mx, my, ax, ry + 3, e.enabled ? "⏸" : "▶", e.enabled ? "Pausieren" : "Fortsetzen", () -> Watchlist.toggle(fe)) + 3;
            iconButton(g, mx, my, ax, ry + 3, "✖", "Löschen", () -> { Watchlist.remove(fe); if (editing == fe) editing = null; rebuildWidgets(); flash("§aEntfernt: §f" + fe.value); });
        }
        scrollbar(g, list.size(), rows);
    }

    // ---------- Treffer

    private void drawHits(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + 10, w = pw() - 20, y = contentTop();
        int bx = x;
        bx += button(g, mx, my, bx, y, "Jetzt scannen", B_GREEN, B_GREEN_H, () -> { Commands.start(Scanner.Job.SNIPE); flash("§7Scan gestartet …"); }) + 4;
        if (!Scanner.hits.isEmpty()) button(g, mx, my, bx, y, "Liste leeren", B_NORMAL, B_HOVER, Scanner.hits::clear);

        List<Scanner.Hit> list = new ArrayList<>(Scanner.hits);
        int top = listTop();
        if (list.isEmpty()) {
            emptyState(g, top, "Noch keine Treffer", Config.active ? "Der Sniper sucht im Hintergrund weiter." : "Scan ist aus – oben rechts einschalten.");
            return;
        }
        clampScroll(list.size());
        int rows = visibleRows();
        DateTimeFormatter tf = DateTimeFormatter.ofPattern("HH:mm");
        for (int i = 0; i < rows && scroll + i < list.size(); i++) {
            Scanner.Hit h = list.get(scroll + i);
            int ry = top + i * ROW_H;
            boolean hov = in(mx, my, x, ry, w, ROW_H - 2);
            g.fill(x, ry, x + w, ry + ROW_H - 2, hov ? C_ROW_HOVER : (i % 2 == 0 ? C_ROW_A : C_ROW_B));
            g.fill(x, ry, x + 2, ry + ROW_H - 2, C_GREEN);
            g.text(font, LocalTime.ofInstant(Instant.ofEpochMilli(h.time), ZoneId.systemDefault()).format(tf), x + 6, ry + 8, C_GRAY);
            g.item(icon(h.id), x + 38, ry + 3);
            g.text(font, trim((h.count > 1 ? h.count + "x " : "") + h.name, w - 250), x + 58, ry + 4, C_TEXT);
            g.text(font, (h.signer != null ? "§asig. " + h.signer + "  " : "") + "§8Seite " + h.page, x + 58, ry + 13, C_GRAY);
            String price = Market.money(h.price);
            g.text(font, price, x + w - 180, ry + 4, C_GREEN);
            g.text(font, "§7Ziel ≤ " + Market.shortMoney(h.target), x + w - 180, ry + 13, C_GRAY);
            double save = h.target - h.price;
            if (save > 0) g.text(font, "§a-" + Market.shortMoney(save), x + w - 70, ry + 8, C_GREEN);
        }
        scrollbar(g, list.size(), rows);
    }

    // ---------- Preise

    private void drawPrices(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + 10, w = pw() - 20, y = contentTop();
        int bx = x;
        bx += button(g, mx, my, bx, y, "Historie lesen", B_GOLD, B_GOLD_H, () -> { Commands.start(Scanner.Job.HISTORY); flash("§7Lese Auktionshistorie …"); }) + 4;
        bx += button(g, mx, my, bx, y, "Markt lesen", B_GOLD, B_GOLD_H, () -> { Commands.start(Scanner.Job.MARKET); flash("§7Lese alle AH-Seiten …"); }) + 4;
        g.text(font, "§8Klick auf ein Item → zur Watchlist", bx + 6, y + 5, C_DARK);

        List<String> items = new ArrayList<>();
        String q = search.trim().toLowerCase(Locale.ROOT);
        for (String k : Market.allItems()) if (q.isEmpty() || k.toLowerCase(Locale.ROOT).contains(q)) items.add(k);
        int top = listTop();
        if (items.isEmpty()) {
            emptyState(g, top, Market.offerCount() + Market.saleCount() == 0 ? "Noch keine Preisdaten" : "Nichts gefunden",
                    "\"Historie lesen\" und \"Markt lesen\" sammeln die Preise.");
            return;
        }
        clampScroll(items.size());
        int rows = visibleRows();
        for (int i = 0; i < rows && scroll + i < items.size(); i++) {
            String k = items.get(scroll + i);
            String[] p = k.split("\\|");
            Market.Stats st = Market.stats(k);
            int ry = top + i * ROW_H;
            boolean hov = in(mx, my, x, ry, w, ROW_H - 2);
            g.fill(x, ry, x + w, ry + ROW_H - 2, hov ? C_ROW_HOVER : (i % 2 == 0 ? C_ROW_A : C_ROW_B));
            g.item(icon(p[0]), x + 5, ry + 3);
            g.text(font, trim(p.length > 1 ? p[1] : k, w - 250), x + 25, ry + 4, C_TEXT);
            g.text(font, p.length > 2 ? "§a" + p[2].replace("sig:", "sig. ") : "§8" + p[0].replace("minecraft:", ""), x + 25, ry + 13, C_GRAY);
            int cx = x + w - 210;
            g.text(font, "§7Richtwert", cx, ry + 4, C_GRAY);
            g.text(font, st.guide != null ? Market.shortMoney(st.guide) + (st.guideOld ? " §8alt" : "") : "–", cx, ry + 13, C_GOLD);
            g.text(font, "§7Ø verkauft", cx + 105, ry + 4, C_GRAY);
            g.text(font, st.avg != null ? Market.shortMoney(st.avg) + " §8" + st.sales + "×" : "–", cx + 105, ry + 13, C_GREEN);
            if (hov) {
                final String name = p.length > 1 ? p[1] : k;
                btns.add(new Btn(x, ry, w - 215, ROW_H - 2, () -> { adding = true; addName = name; addPrice = st.guide != null ? String.valueOf(Math.round(st.guide)) : ""; tab = Tab.WATCH; scroll = 0; rebuildWidgets(); }));
            }
        }
        scrollbar(g, items.size(), rows);
    }

    // ---------- Einstellungen

    private void drawSettings(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + 14, w = pw() - 28, y = contentTop() + 4;
        int col2 = x + w / 2 + 6;
        int rowH = 24;

        toggleRow(g, mx, my, x, y, "Hintergrund-Scan", Config.active, this::toggleScan);
        toggleRow(g, mx, my, x, y + rowH, "Shift+Klick im AH", Config.shiftAdd, () -> set("shift", !Config.shiftAdd ? "an" : "aus"));
        toggleRow(g, mx, my, x, y + rowH * 2, "Preise im Tooltip", Config.tooltip, () -> set("tooltip", !Config.tooltip ? "an" : "aus"));
        g.text(font, "§8Treffer werden nur gemeldet,", x, y + rowH * 3 + 4, C_DARK);
        g.text(font, "§8gekauft wird nie automatisch.", x, y + rowH * 3 + 14, C_DARK);

        stepRow(g, mx, my, col2, y, "Scan-Intervall", Config.interval + " s",
                () -> set("intervall", String.valueOf(Config.interval - 5)), () -> set("intervall", String.valueOf(Config.interval + 5)));
        stepRow(g, mx, my, col2, y + rowH, "Seiten pro Scan", String.valueOf(Config.maxPages),
                () -> set("seiten", String.valueOf(Config.maxPages - 1)), () -> set("seiten", String.valueOf(Config.maxPages + 1)));
        stepRow(g, mx, my, col2, y + rowH * 2, "Erneut melden nach", Config.remindMinutes + " min",
                () -> set("erinnern", String.valueOf(Math.max(0, Config.remindMinutes - 5))), () -> set("erinnern", String.valueOf(Config.remindMinutes + 5)));
        stepRow(g, mx, my, col2, y + rowH * 3, "Tempo Historie/Markt", String.format(Locale.GERMANY, "%.1f s", Config.pageDelay),
                () -> set("tempo", String.valueOf(Config.pageDelay - 0.5)), () -> set("tempo", String.valueOf(Config.pageDelay + 0.5)));

        int by = y + rowH * 4 + 12;
        g.fill(x, by - 6, x + w, by - 5, 0x22FFFFFF);
        int bx = x;
        bx += button(g, mx, my, bx, by, "Jetzt scannen", B_GREEN, B_GREEN_H, () -> { Commands.start(Scanner.Job.SNIPE); flash("§7Scan gestartet …"); }) + 4;
        bx += button(g, mx, my, bx, by, "Lernmodus (Dump)", B_NORMAL, B_HOVER, () -> { onClose(); Commands.handle("sniper dump"); }) + 4;
        bx += button(g, mx, my, bx, by, "Neu laden", B_NORMAL, B_HOVER, () -> { Config.load(); Watchlist.load(); Market.load(); flash("§aConfig, Watchlist und Preise neu geladen."); }) + 4;
        g.text(font, "§8Weitere Einstellungen: .minecraft/ahsniper/config.txt", x, by + 24, C_DARK);
    }

    private void toggleRow(GuiGraphicsExtractor g, int mx, int my, int x, int y, String label, boolean on, Runnable action) {
        g.text(font, label, x, y + 5, C_TEXT);
        int sw = 34, sx = x + 140;
        boolean hov = in(mx, my, sx, y, sw, 16);
        g.fill(sx, y, sx + sw, y + 16, on ? (hov ? B_GREEN_H : B_GREEN) : (hov ? B_HOVER : B_NORMAL));
        g.outline(sx, y, sw, 16, on ? 0xFF3FBF6A : 0xFF4A4A5A);
        int knob = on ? sx + sw - 14 : sx + 2;
        g.fill(knob, y + 2, knob + 12, y + 14, on ? C_TEXT : C_GRAY);
        g.text(font, on ? "§aan" : "§7aus", sx + sw + 6, y + 5, C_GRAY);
        btns.add(new Btn(sx, y, sw, 16, action));
    }

    private void stepRow(GuiGraphicsExtractor g, int mx, int my, int x, int y, String label, String value, Runnable minus, Runnable plus) {
        g.text(font, label, x, y + 5, C_TEXT);
        int bx = x + 112;
        button(g, mx, my, bx, y, "−", B_NORMAL, B_HOVER, minus);
        int vw = 52;
        g.fill(bx + 18, y, bx + 18 + vw, y + 16, 0x30000000);
        g.centeredText(font, value, bx + 18 + vw / 2, y + 5, C_GOLD);
        button(g, mx, my, bx + 20 + vw, y, "+", B_NORMAL, B_HOVER, plus);
    }

    // ------------------------------------------------------------------ Bausteine

    /** Zeichnet einen eigenen Button. @return Breite */
    private int button(GuiGraphicsExtractor g, int mx, int my, int x, int y, String label, int col, int colHover, Runnable action) {
        int w = Math.max(16, font.width(label) + 14), h = 16;
        boolean hov = in(mx, my, x, y, w, h);
        g.fill(x, y, x + w, y + h, hov ? colHover : col);
        g.fill(x, y, x + w, y + 1, 0x22FFFFFF);
        g.outline(x, y, w, h, 0x40FFFFFF);
        g.centeredText(font, label, x + w / 2, y + 4, C_TEXT);
        btns.add(new Btn(x, y, w, h, action));
        return w;
    }

    private int iconButton(GuiGraphicsExtractor g, int mx, int my, int x, int y, String icon, String tip, Runnable action) {
        int w = 18, h = 16;
        boolean hov = in(mx, my, x, y, w, h);
        g.fill(x, y, x + w, y + h, hov ? B_HOVER : B_NORMAL);
        g.outline(x, y, w, h, 0x30FFFFFF);
        g.centeredText(font, icon, x + w / 2 + 1, y + 4, hov ? C_ACCENT : C_TEXT);
        if (hov) setTooltipForNextFrame(tip);
        btns.add(new Btn(x, y, w, h, action));
        return w;
    }

    private String hoverTip;
    private void setTooltipForNextFrame(String tip) { hoverTip = tip; }

    private void emptyState(GuiGraphicsExtractor g, int top, String title, String hint) {
        int cx = px() + pw() / 2, cy = top + (contentBottom() - top) / 2 - 10;
        g.centeredText(font, title, cx, cy, C_GRAY);
        g.centeredText(font, "§8" + hint, cx, cy + 13, C_DARK);
    }

    private void scrollbar(GuiGraphicsExtractor g, int total, int rows) {
        if (total <= rows) return;
        int x = px() + pw() - 6, top = listTop(), h = contentBottom() - top - 2;
        g.fill(x, top, x + 3, top + h, 0x20FFFFFF);
        int bh = Math.max(12, h * rows / total);
        int by = top + (h - bh) * scroll / Math.max(1, total - rows);
        g.fill(x, by, x + 3, by + bh, C_ACCENT_DIM);
    }

    private void clampScroll(int total) {
        scroll = Math.max(0, Math.min(scroll, Math.max(0, total - visibleRows())));
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private String trim(String s, int px) {
        if (px < 20) px = 20;
        if (font.width(s) <= px) return s;
        while (s.length() > 1 && font.width(s + "…") > px) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    private static ItemStack icon(String id) {
        if (id == null || id.isBlank()) id = "minecraft:paper";
        return ICONS.computeIfAbsent(id, i -> {
            try {
                Identifier rl = Identifier.tryParse(i);
                if (rl == null) return new ItemStack(net.minecraft.world.item.Items.PAPER);
                ItemStack st = new ItemStack(BuiltInRegistries.ITEM.getValue(rl));
                return st.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.PAPER) : st;
            } catch (Throwable t) { return new ItemStack(net.minecraft.world.item.Items.PAPER); }
        });
    }

    private void flash(String s) { flash = s; flashUntil = AhSniper.ticks + 80; }

    // ------------------------------------------------------------------ Aktionen

    private void switchTab(Tab t) {
        if (tab == t) return;
        tab = t; scroll = 0; editing = null; adding = false;
        rebuildWidgets();
    }

    private void toggleScan() {
        Config.set("aktiv", Config.active ? "aus" : "an", true);
        if (!Config.active) Scanner.abort(null);
        flash(Config.active ? "§aScan eingeschaltet – alle " + Config.interval + " s." : "§cScan ausgeschaltet.");
    }

    private void set(String key, String value) {
        String err = Config.set(key, value, true);
        if (err != null) flash("§c" + err);
    }

    private void addFromHand() {
        var p = Minecraft.getInstance().player;
        ItemStack st = p == null ? ItemStack.EMPTY : p.getMainHandItem();
        if (st.isEmpty()) { flash("§cDu hast nichts in der Hand."); return; }
        AhSniper.openLater = null;
        minecraft.gui.setScreen(new SnipeScreen(this, st));
    }

    private void confirmAdd() {
        Double price = Price.parseNumber(addPrice);
        String v = addName.trim();
        if (v.isEmpty()) { flash("§cBitte Name oder Item-ID eingeben."); return; }
        if (price == null || price <= 0) { flash("§cBitte einen gültigen Zielpreis eingeben."); return; }
        boolean looksId = !v.contains(" ") && v.equals(v.toLowerCase(Locale.ROOT)) && v.matches("[a-z0-9_:./-]+")
                && Identifier.tryParse(Watchlist.normId(v)) != null
                && BuiltInRegistries.ITEM.containsKey(Identifier.tryParse(Watchlist.normId(v)));
        Watchlist.Entry e = new Watchlist.Entry(looksId, v, price);
        if (!looksId) {
            // Icon aus der Preisdatenbank übernehmen, wenn das Item dort schon bekannt ist
            for (String k : Market.allItems()) {
                String[] p = k.split("\\|");
                if (p.length > 1 && p[1].toLowerCase(Locale.ROOT).contains(v.toLowerCase(Locale.ROOT))) { e.icon(p[0]); break; }
            }
        }
        boolean isNew = Watchlist.add(e);
        flash((isNew ? "§aHinzugefügt: §f" : "§aAktualisiert: §f") + v + " §7≤ §e" + Market.money(price));
        adding = false; addName = ""; addPrice = "";
        rebuildWidgets();
    }

    private void startEdit(Watchlist.Entry e) {
        editing = e; adding = false;
        editPrice = e.maxPrice == Math.rint(e.maxPrice) ? String.valueOf((long) e.maxPrice) : String.valueOf(e.maxPrice);
        rebuildWidgets();
    }

    private void confirmEdit() {
        if (editing == null) return;
        Double price = Price.parseNumber(editPrice);
        if (price == null || price <= 0) { flash("§cUngültiger Preis."); return; }
        editing.maxPrice = price;
        Watchlist.save();
        flash("§aZielpreis gespeichert: §e" + Market.money(price));
        editing = null;
        rebuildWidgets();
    }

    // ------------------------------------------------------------------ Eingaben

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() == 0) {
            for (Btn b : new ArrayList<>(btns)) {
                if (b.hit(e.x(), e.y())) {
                    Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    b.action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(e, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (dy != 0 && tab != Tab.SETTINGS) {
            int before = scroll;
            scroll -= (int) Math.signum(dy);
            if (scroll < 0) scroll = 0;
            if (scroll != before && editing != null) rebuildWidgets();
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int k = event.key();
        if (k == 257 || k == 335) {
            if (editing != null) { confirmEdit(); return true; }
            if (adding) { confirmAdd(); return true; }
        }
        if (k == 256 && (editing != null || adding)) {
            editing = null; adding = false; rebuildWidgets();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
