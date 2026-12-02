package de.ahsniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Hauptmenü (/sniper): Watchlist, Treffer, Preise, Einstellungen.
 * Alle klickbaren Elemente sind echte Widgets (funktioniert auch unter LabyMod), selbst gezeichnet.
 */
public class SniperScreen extends Screen {

    // ---------- Farben
    private static final int C_SHADOW = 0x90000000, C_BORDER = 0xFF33333F, C_BG_TOP = 0xF2151520, C_BG_BOT = 0xF20E0E15;
    private static final int C_HEAD_TOP = 0xFF262634, C_HEAD_BOT = 0xFF1B1B26, C_ACCENT = 0xFFF0B232, C_ACCENT_DIM = 0xFF8A6A22;
    private static final int C_ROW_A = 0x14FFFFFF, C_ROW_B = 0x08FFFFFF, C_ROW_HOVER = 0x26FFFFFF;
    private static final int C_TEXT = 0xFFF2F2F5, C_GRAY = 0xFFA3A3B3, C_DARK = 0xFF6B6B7B;
    private static final int C_GREEN = 0xFF5BE38A, C_GOLD = 0xFFFFCB52, C_BLUE = 0xFF6EC1FF, C_PURPLE = 0xFFD58CFF;
    private static final int B_NORMAL = 0xFF2A2A38, B_HOVER = 0xFF3A3A4E, B_GREEN = 0xFF256B3E, B_GREEN_H = 0xFF2F8A50,
            B_RED = 0xFF6E2A2A, B_RED_H = 0xFF8E3636, B_GOLD = 0xFF7A5A16, B_GOLD_H = 0xFF9A741E;

    // ---------- Widget-Stile
    private static final int S_BTN = 0, S_GREEN = 1, S_GOLD = 2, S_TAB = 3, S_ICON = 4, S_TOGGLE = 5, S_PILL = 6, S_ROW = 7, S_AREA = 8;

    private enum Tab { AH("Auktionshaus"), BIDS("Meine Gebote"), WATCH("Watchlist"), HITS("Treffer"), PRICES("Preise"), SETTINGS("Einstellungen");
        final String label; Tab(String l) { label = l; } }

    private static Tab tab = Tab.WATCH;
    private int scroll;
    private boolean needRebuild;
    private String lastSig = "";

    private Watchlist.Entry editing;
    private boolean adding;
    private String addName = "", addPrice = "", editPrice = "", search = "";
    private EditBox addNameBox, addPriceBox, editBox, searchBox;
    private String flash = "";
    private int flashUntil;
    private static int loggedClicks;

    private static final Map<String, ItemStack> ICONS = new HashMap<>();
    private static final int ROW_H = 24;

    public SniperScreen() {
        super(Component.literal("AH-Sniper"));
    }

    /** @param openAh direkt die AH-Ansicht öffnen */
    public SniperScreen(boolean openAh) {
        this();
        if (openAh) tab = Tab.AH;
    }

    // ================================================================== Widget

    /** Selbst gezeichneter Button als echtes Widget. */
    private final class Flat extends AbstractWidget {
        final Supplier<String> label; final int style; final BooleanSupplier on; final String tip; final Runnable action;

        Flat(int x, int y, int w, int h, Supplier<String> label, int style, BooleanSupplier on, String tip, Runnable action) {
            super(x, y, w, h, Component.empty());
            this.label = label; this.style = style; this.on = on; this.tip = tip; this.action = action;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float d) {
            drawFlat(g, this);
        }

        @Override
        public void onClick(MouseButtonEvent e, boolean doubleClick) {
            if (action == null) return;
            try { action.run(); } catch (Throwable t) { AhSniper.log("Fehler bei Menü-Aktion", t); flash("§cFehler: " + t); }
            needRebuild = true;
        }

        @Override
        public void playDownSound(SoundManager sm) {
            if (style != S_AREA && style != S_ROW) super.playDownSound(sm);
        }

        @Override
        public boolean mouseScrolled(double mx, double my, double dx, double dy) { return scrollBy(dy); }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) { }
    }

    private Flat flat(int x, int y, int w, int h, Supplier<String> label, int style, BooleanSupplier on, String tip, Runnable action) {
        return addRenderableWidget(new Flat(x, y, w, h, label, style, on, tip, action));
    }

    private Flat btn(int x, int y, String label, int style, Runnable action) {
        return flat(x, y, textW(label), 16, () -> label, style, null, null, action);
    }

    private int textW(String s) { return Math.max(16, font.width(s) + 14); }

    private void drawFlat(GuiGraphicsExtractor g, Flat f) {
        int x = f.getX(), y = f.getY(), w = f.getWidth(), h = f.getHeight();
        boolean hov = f.isHovered();
        boolean on = f.on != null && f.on.getAsBoolean();
        String label = f.label != null ? f.label.get() : "";
        switch (f.style) {
            case S_AREA, S_ROW -> { }
            case S_TAB -> {
                if (on) g.fill(x, y, x + w, y + h, 0x30F0B232);
                else if (hov) g.fill(x, y, x + w, y + h, 0x18FFFFFF);
                if (on) g.fill(x, y + h - 1, x + w, y + h, C_ACCENT);
                g.text(font, label, x + 8, y + 3, on ? C_ACCENT : (hov ? C_TEXT : C_GRAY));
            }
            case S_PILL -> {
                g.fill(x, y, x + w, y + h, on ? (hov ? B_GREEN_H : B_GREEN) : (hov ? B_RED_H : B_RED));
                g.outline(x, y, w, h, on ? 0xFF3FBF6A : 0xFFBF4A4A);
                g.centeredText(font, label, x + w / 2, y + 4, C_TEXT);
            }
            case S_TOGGLE -> {
                g.fill(x, y, x + w, y + h, on ? (hov ? B_GREEN_H : B_GREEN) : (hov ? B_HOVER : B_NORMAL));
                g.outline(x, y, w, h, on ? 0xFF3FBF6A : 0xFF4A4A5A);
                int knob = on ? x + w - 14 : x + 2;
                g.fill(knob, y + 2, knob + 12, y + h - 2, on ? C_TEXT : C_GRAY);
            }
            case S_ICON -> {
                g.fill(x, y, x + w, y + h, hov ? B_HOVER : B_NORMAL);
                g.outline(x, y, w, h, 0x30FFFFFF);
                g.centeredText(font, label, x + w / 2 + 1, y + 4, hov ? C_ACCENT : C_TEXT);
            }
            default -> {
                int col = switch (f.style) { case S_GREEN -> hov ? B_GREEN_H : B_GREEN; case S_GOLD -> hov ? B_GOLD_H : B_GOLD; default -> hov ? B_HOVER : B_NORMAL; };
                if (on && f.style == S_BTN) col = hov ? B_GOLD_H : B_GOLD;
                g.fill(x, y, x + w, y + h, col);
                g.fill(x, y, x + w, y + 1, 0x22FFFFFF);
                g.outline(x, y, w, h, 0x40FFFFFF);
                g.centeredText(font, label, x + w / 2, y + 4, C_TEXT);
            }
        }
        if (hov && f.tip != null) hoverTip = f.tip;
    }

    // ================================================================== Layout

    private int pw() { return Math.min(width - 16, 520); }
    private int ph() { return Math.min(height - 16, 300); }
    private int px() { return (width - pw()) / 2; }
    private int py() { return (height - ph()) / 2; }
    private int contentTop() { return py() + 50; }
    private int contentBottom() { return py() + ph() - 20; }
    private int listTop() {
        return switch (tab) {
            case AH, BIDS -> contentTop() + 24;
            case WATCH -> contentTop() + (adding ? 46 : 24);
            case HITS -> contentTop() + 24;
            case PRICES -> contentTop() + 46;
            case SETTINGS -> contentTop();
        };
    }
    private int visibleRows() { return Math.max(1, (contentBottom() - listTop()) / ROW_H); }

    private List<String> priceItems() {
        List<String> items = new ArrayList<>();
        String q = search.trim().toLowerCase(Locale.ROOT);
        for (String k : Market.allItems()) if (q.isEmpty() || k.toLowerCase(Locale.ROOT).contains(q)) items.add(k);
        return items;
    }

    private int listSize() {
        return switch (tab) {
            case AH -> ahItems().size();
            case BIDS -> bidItems().size();
            case WATCH -> Watchlist.entries.size();
            case HITS -> Scanner.hits.size();
            case PRICES -> priceItems().size();
            case SETTINGS -> 0;
        };
    }

    @Override
    protected void init() {
        String focus = getFocused() == ahSearchBox && ahSearchBox != null ? "ahSearch" : getFocused() == searchBox && searchBox != null ? "search" : getFocused() == addNameBox && addNameBox != null ? "addName"
                : getFocused() == addPriceBox && addPriceBox != null ? "addPrice" : null;
        addNameBox = addPriceBox = editBox = searchBox = ahSearchBox = null;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, listSize() - visibleRows())));
        int x = px(), y = py(), w = pw();

        // Kopf: Scan-Schalter
        int pwid = font.width("● SCAN AUS") + 16;
        flat(x + w - pwid - 8, y + 8, pwid, 15, () -> Config.active ? "● SCAN AN" : "● SCAN AUS", S_PILL, () -> Config.active,
                "Hintergrund-Scan ein/aus", this::toggleScan);

        // Tabs
        int tx = x + 8, ty = y + 34;
        for (Tab t : Tab.values()) {
            Supplier<String> lab = () -> t.label + switch (t) {
                case WATCH -> " (" + Watchlist.entries.size() + ")";
                case HITS -> Scanner.hits.isEmpty() ? "" : " (" + Scanner.hits.size() + ")";
                default -> "";
            };
            int tw = font.width(lab.get()) + 16;
            flat(tx, ty, tw, 14, lab, S_TAB, () -> tab == t, null, () -> switchTab(t));
            tx += tw + 4;
        }

        int cx = x + 10, cw = w - 20, ct = contentTop();
        switch (tab) {
            case AH -> initAh(cx, cw, ct);
            case BIDS -> initBids(cx, cw, ct);
            case WATCH -> initWatch(cx, cw, ct);
            case HITS -> {
                int bx = cx;
                bx += btn(bx, ct, "Alle Seiten scannen", S_GREEN, () -> { Commands.start(Scanner.Job.SNIPE); flash("§7Scan gestartet …"); }).getWidth() + 4;
                if (!Scanner.hits.isEmpty()) btn(bx, ct, "Liste leeren", S_BTN, Scanner.hits::clear);
                List<Scanner.Hit> hl = new ArrayList<>(Scanner.hits);
                for (int i = 0; i < visibleRows() && scroll + i < hl.size(); i++) {
                    Scanner.Hit h = hl.get(scroll + i);
                    flat(cx, listTop() + i * ROW_H, cw, ROW_H - 2, null, S_ROW, null, "Klick: im AH öffnen", () -> Scanner.gotoListing(h.listing));
                }
            }
            case PRICES -> initPrices(cx, cw, ct);
            case SETTINGS -> initSettings();
        }

        // Scroll-Fläche (zuletzt, damit Buttons Vorrang haben)
        if (tab != Tab.SETTINGS) flat(x, listTop(), w, contentBottom() - listTop(), null, S_AREA, null, null, null);

        if ("ahSearch".equals(focus) && ahSearchBox != null) focusBox(ahSearchBox);
        else if ("search".equals(focus) && searchBox != null) focusBox(searchBox);
        else if ("addName".equals(focus) && addNameBox != null) focusBox(addNameBox);
        else if ("addPrice".equals(focus) && addPriceBox != null) focusBox(addPriceBox);
    }

    private void focusBox(EditBox b) { setFocused(b); b.setFocused(true); }

    private void initWatch(int x, int w, int y) {
        int bx = x;
        bx += flat(bx, y, textW("+ Neu"), 16, () -> "+ Neu", S_BTN, () -> adding, null, () -> { adding = !adding; editing = null; }).getWidth() + 4;
        btn(bx, y, "+ Item aus Hand", S_BTN, this::addFromHand);
        if (adding) {
            int ay = y + 22;
            addNameBox = box(x + 2, ay, w - 160, addName, "Name oder Item-ID (z. B. diamond)");
            addNameBox.setResponder(s -> addName = s);
            addPriceBox = box(x + w - 152, ay, 80, addPrice, "Zielpreis");
            addPriceBox.setResponder(s -> addPrice = s);
            btn(x + w - 68, ay + 1, "Hinzufügen", S_GREEN, this::confirmAdd);
            if (getFocused() == null) focusBox(addNameBox);
        }
        List<Watchlist.Entry> list = Watchlist.entries;
        int top = listTop(), rows = visibleRows();
        for (int i = 0; i < rows && scroll + i < list.size(); i++) {
            Watchlist.Entry e = list.get(scroll + i);
            int ry = top + i * ROW_H;
            int ax = x + w - 64;
            if (editing == e) {
                editBox = box(x + w - 196, ry + 2, 100, editPrice, "Zielpreis");
                editBox.setResponder(s -> editPrice = s);
                focusBox(editBox);
                flat(x + w - 92, ry + 3, 18, 16, () -> "✔", S_ICON, null, "Speichern", this::confirmEdit);
            }
            flat(ax, ry + 3, 18, 16, () -> "✎", S_ICON, null, "Zielpreis ändern", () -> startEdit(e));
            flat(ax + 21, ry + 3, 18, 16, () -> e.enabled ? "⏸" : "▶", S_ICON, null, e.enabled ? "Pausieren" : "Fortsetzen", () -> Watchlist.toggle(e));
            flat(ax + 42, ry + 3, 18, 16, () -> "✖", S_ICON, null, "Löschen", () -> {
                Watchlist.remove(e); if (editing == e) editing = null; flash("§aEntfernt: §f" + e.value); });
        }
    }

    private void initPrices(int x, int w, int y) {
        int bx = x;
        bx += btn(bx, y, "Historie lesen", S_GOLD, () -> { Commands.start(Scanner.Job.HISTORY); flash("§7Lese Auktionshistorie …"); }).getWidth() + 4;
        btn(bx, y, "Markt lesen", S_GOLD, () -> { Commands.start(Scanner.Job.MARKET); flash("§7Lese alle AH-Seiten …"); });
        searchBox = box(x + 2, y + 22, w - 4, search, "Item suchen …");
        searchBox.setResponder(s -> { if (!s.equals(search)) { search = s; scroll = 0; needRebuild = true; } });
        List<String> items = priceItems();
        int top = listTop(), rows = visibleRows();
        for (int i = 0; i < rows && scroll + i < items.size(); i++) {
            String k = items.get(scroll + i);
            String[] p = k.split("\\|");
            String name = p.length > 1 ? p[1] : k;
            flat(x, top + i * ROW_H, w, ROW_H - 2, null, S_ROW, null, "Klick: zur Watchlist", () -> {
                Market.Stats st = Market.stats(k);
                adding = true; addName = name; addPrice = st.guide != null ? String.valueOf(Math.round(st.guide)) : "";
                tab = Tab.WATCH; scroll = 0; editing = null;
            });
        }
    }

    // Einstellungen: Positionen werden auch beim Zeichnen gebraucht
    private int sx() { return px() + 14; }
    private int sw() { return pw() - 28; }
    private int sy() { return contentTop() + 2; }
    private int col2() { return sx() + sw() / 2 + 4; }
    private static final int SROW = 22;

    private void initSettings() {
        int x = sx(), y = sy(), c2 = col2();
        int tgx = x + 128;
        flat(tgx, y, 34, 16, null, S_TOGGLE, () -> Config.active, "Hintergrund-Scan", this::toggleScan);
        flat(tgx, y + SROW, 34, 16, null, S_TOGGLE, () -> Config.shiftAdd, "Shift+Klick im AH", () -> set("shift", Config.shiftAdd ? "aus" : "an"));
        flat(tgx, y + SROW * 2, 34, 16, null, S_TOGGLE, () -> Config.tooltip, "Preise im Tooltip", () -> set("tooltip", Config.tooltip ? "aus" : "an"));

        stepper(c2, y, () -> set("intervall", String.valueOf(Config.interval - 5)), () -> set("intervall", String.valueOf(Config.interval + 5)));
        stepper(c2, y + SROW, () -> set("seiten", String.valueOf(Config.maxPages <= 0 ? 20 : Config.maxPages - 1)),
                () -> set("seiten", String.valueOf(Config.maxPages <= 0 ? 0 : Config.maxPages >= 20 ? 0 : Config.maxPages + 1)));
        stepper(c2, y + SROW * 2, () -> set("vollscan", String.valueOf(Math.max(0, Config.fullScanMinutes - 5))), () -> set("vollscan", String.valueOf(Config.fullScanMinutes + 5)));
        stepper(c2, y + SROW * 3, () -> set("erinnern", String.valueOf(Math.max(0, Config.remindMinutes - 5))), () -> set("erinnern", String.valueOf(Config.remindMinutes + 5)));
        stepper(c2, y + SROW * 4, () -> set("tempo", String.valueOf(Config.pageDelay - 0.1)), () -> set("tempo", String.valueOf(Config.pageDelay + 0.1)));

        int by = y + SROW * 5 + 10, bx = x;
        bx += btn(bx, by, "Alle Seiten scannen", S_GREEN, () -> { Commands.start(Scanner.Job.SNIPE); flash("§7Scan gestartet …"); }).getWidth() + 4;
        bx += btn(bx, by, "Lernmodus (Dump)", S_BTN, () -> { onClose(); Commands.handle("sniper dump"); }).getWidth() + 4;
        btn(bx, by, "Neu laden", S_BTN, () -> { Config.load(); Watchlist.load(); Market.load(); flash("§aConfig, Watchlist und Preise neu geladen."); });
    }

    private int stepBase(int c2) { return c2 + 118; }

    private void stepper(int c2, int y, Runnable minus, Runnable plus) {
        int bx = stepBase(c2);
        flat(bx, y, 16, 16, () -> "−", S_ICON, null, null, minus);
        flat(bx + 70, y, 16, 16, () -> "+", S_ICON, null, null, plus);
    }

    private EditBox box(int x, int y, int w, String value, String hint) {
        EditBox b = new EditBox(font, x, y, w, 18, Component.literal(hint));
        b.setMaxLength(100);
        b.setValue(value);
        b.setHint(Component.literal("§8" + hint));
        return addRenderableWidget(b);
    }

    // ================================================================== Zeichnen

    private String hoverTip;

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        hoverTip = null;
        int x = px(), y = py(), w = pw(), h = ph();
        g.fill(x - 3, y - 3, x + w + 3, y + h + 3, C_SHADOW);
        g.fillGradient(x, y, x + w, y + h, C_BG_TOP, C_BG_BOT);
        g.outline(x - 1, y - 1, w + 2, h + 2, C_BORDER);

        g.fillGradient(x, y, x + w, y + 30, C_HEAD_TOP, C_HEAD_BOT);
        g.fill(x, y + 30, x + w, y + 31, C_ACCENT);
        g.item(new ItemStack(Items.SPYGLASS), x + 8, y + 7);
        g.text(font, "§lAH-Sniper", x + 28, y + 6, C_ACCENT);
        g.text(font, trim(statusLine(), w - 150), x + 28, y + 18, C_GRAY);

        switch (tab) {
            case AH -> drawAh(g, mx, my);
            case BIDS -> drawBids(g, mx, my);
            case WATCH -> drawWatch(g, mx, my);
            case HITS -> drawHits(g, mx, my);
            case PRICES -> drawPrices(g, mx, my);
            case SETTINGS -> drawSettings(g);
        }

        g.fill(x, y + h - 18, x + w, y + h - 17, 0x30FFFFFF);
        String foot = "§7Daten: §f" + Market.offerCount() + "§7 Angebote · §f" + Market.saleCount() + "§7 Verkäufe";
        if (tab == Tab.BIDS) foot = Bids.bids.isEmpty() ? "§7Noch nicht gelesen – \"Aktualisieren\" liest \"Meine beobachteten Auktionen\"."
                : "§a" + Bids.count(Bids.Status.LEADING) + "§7 führend · §c" + Bids.count(Bids.Status.OUTBID) + "§7 überboten · §e"
                  + Bids.count(Bids.Status.WON) + "§7 gewonnen · §8" + Bids.count(Bids.Status.LOST) + "§7 verloren · Stand vor §f" + ago(Bids.updatedAt);
        if (tab == Tab.AH) foot = Scanner.ahListings.isEmpty() ? "§7Noch kein kompletter Scan – \"Aktualisieren\" liest alle Seiten."
                : "§f" + ahItems().size() + "§7 von §f" + Scanner.ahListings.size() + "§7 Angeboten · Stand vor §f" + ago(Scanner.ahListingsAt)
                  + (Scanner.gotoStatus.isEmpty() ? "" : " §8· §e" + Scanner.gotoStatus);
        if (AhSniper.ticks < flashUntil && !flash.isEmpty()) foot = flash;
        g.text(font, trim(foot, w - 100), x + 8, y + h - 13, C_GRAY);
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
            case SNIPE -> "§eScannt … §8(Seite " + Math.max(1, Scanner.progress()) + ")";
            case MARKET -> "§eLiest Markt … §8(Seite " + Math.max(1, Scanner.progress()) + ")";
            case HISTORY -> Scanner.inHistory() ? "§eLiest Historie … §8(" + Scanner.progress() + " Seiten)" : "§eÖffnet Historie …";
            case GOTO -> "§eSucht das Angebot … §8(Seite " + Math.max(1, Scanner.progress()) + ")";
            case BIDS -> "§eLiest deine Gebote … §8(Seite " + Math.max(1, Scanner.progress()) + ")";
        };
        if (!Config.active) return "§7Hintergrund-Scan ist aus";
        if (!Hooks.scanOk()) return "§cScan nicht verfügbar (Hook fehlt)";
        if (Scanner.waitingForIdle()) return "§7Wartet, bis du nichts mehr benutzt …";
        long s = Math.max(0, (Scanner.nextScanAt() - System.currentTimeMillis()) / 1000);
        return "§7Nächster Scan in §f" + s + " s §8· " + Scanner.lastScanInfo;
    }

    private void rowBg(GuiGraphicsExtractor g, int mx, int my, int x, int ry, int w, int i, int stripe) {
        boolean hov = mx >= x && mx < x + w && my >= ry && my < ry + ROW_H - 2;
        g.fill(x, ry, x + w, ry + ROW_H - 2, hov ? C_ROW_HOVER : (i % 2 == 0 ? C_ROW_A : C_ROW_B));
        g.fill(x, ry, x + 2, ry + ROW_H - 2, stripe);
    }



    // ================================================================== Meine Gebote

    private static final String[] BID_FILTERS = {"Alle", "Laufend", "Gewonnen", "Verloren"};
    private static int bidFilter = 0;

    private List<Bids.Bid> bidItems() {
        return Bids.list(null, bidFilter == 1, bidFilter == 2, bidFilter == 3);
    }

    private void initBids(int x, int w, int y) {
        int bx = x;
        bx += flat(bx, y, textW("Zeigen: Gewonnen"), 16, () -> "Zeigen: " + BID_FILTERS[bidFilter], S_BTN, null, "Klick: Filter wechseln",
                () -> { bidFilter = (bidFilter + 1) % BID_FILTERS.length; scroll = 0; }).getWidth() + 4;
        btn(bx, y, "Aktualisieren", S_GREEN, () -> { Commands.start(Scanner.Job.BIDS); flash("§7Lese deine Gebote …"); });
    }

    private void drawBids(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + 10, w = pw() - 20, y = contentTop();
        int tipX = x + textW("Zeigen: Gewonnen") + 4 + textW("Aktualisieren") + 10;
        g.text(font, trim("§8Quelle: \"Meine beobachteten Auktionen\" im /ah", x + w - tipX), tipX, y + 5, C_DARK);
        List<Bids.Bid> items = bidItems();
        int top = listTop();
        if (items.isEmpty()) {
            emptyState(g, top, Bids.bids.isEmpty() ? "Noch keine Gebote geladen" : "Keine Gebote in diesem Filter",
                    "\"Aktualisieren\" liest deine Gebote (laufend, gewonnen, verloren).");
            return;
        }
        int rows = visibleRows();
        Bids.Bid hovered = null;
        for (int i = 0; i < rows && scroll + i < items.size(); i++) {
            Bids.Bid b = items.get(scroll + i);
            int ry = top + i * ROW_H;
            rowBg(g, mx, my, x, ry, w, i, b.status.color);
            if (mx >= x && mx < x + w && my >= ry && my < ry + ROW_H - 2) hovered = b;
            g.item(b.stack, x + 5, ry + 3);
            g.itemDecorations(font, b.stack, x + 5, ry + 3, null);
            g.text(font, trim(b.name, w - 330), x + 25, ry + 4, C_TEXT);
            g.text(font, trim("§8von " + (b.creator != null ? b.creator : "?"), w - 330), x + 25, ry + 13, C_GRAY);

            int sx = x + w - 300;
            g.text(font, b.status.label, sx, ry + 4, b.status.color);

            int px = x + w - 190;
            boolean ended = !b.status.running();
            Double shown = ended ? b.sold : b.price;
            g.text(font, ended ? "§7Verkauft für" : "§7Aktuelles Gebot", px, ry + 4, C_GRAY);
            g.text(font, shown != null ? Market.money(shown) : "–", px, ry + 13, C_GOLD);
            int lx = x + w - 100;
            g.text(font, "§7Dein Limit", lx, ry + 4, C_GRAY);
            g.text(font, b.limit != null ? Market.shortMoney(b.limit) : "–", lx, ry + 13, C_TEXT);
            String when = ended ? (b.endDate != null ? "§8" + b.endDate : "") : "§7endet in §f" + duration(b.remainingNow());
            g.text(font, when, sx, ry + 13, C_GRAY);
        }
        scrollbar(g, items.size(), rows);
        if (hovered != null) g.setTooltipForNextFrame(font, hovered.stack, mx, my);
    }

    // ================================================================== Auktionshaus-Ansicht

    private static final String[] SORTS = {"Preis ↑", "Preis ↓", "Preis/Stk ↑", "Endet bald", "Bester Deal", "Name"};
    private static int ahSort = 0;
    private static boolean ahDeals = false;
    private static String ahSearch = "";
    private EditBox ahSearchBox;
    private List<Listing> ahCache = List.of();
    private String ahCacheSig = "";

    /** Gefilterte + sortierte Angebote (gecacht). */
    private List<Listing> ahItems() {
        String sig = Scanner.ahVersion + "|" + ahSearch + "|" + ahSort + "|" + ahDeals + "|" + Market.offerCount() + "|" + Market.saleCount();
        if (sig.equals(ahCacheSig)) return ahCache;
        String q = ahSearch.trim().toLowerCase(Locale.ROOT);
        List<Listing> out = new ArrayList<>();
        for (Listing l : Scanner.ahListings) {
            if (!q.isEmpty()) {
                String hay = (l.name + " " + l.id + " " + (l.signer != null ? l.signer : "")).toLowerCase(Locale.ROOT);
                if (!hay.contains(q)) continue;
            }
            if (ahDeals) { Double d = deal(l); if (d == null || d > -0.10) continue; }
            out.add(l);
        }
        Comparator<Listing> byPrice = Comparator.comparing((Listing l) -> l.price == null ? Double.MAX_VALUE : l.price);
        Comparator<Listing> c = switch (ahSort) {
            case 1 -> Comparator.comparing((Listing l) -> l.price == null ? -1 : l.price).reversed();
            case 2 -> Comparator.comparing((Listing l) -> l.price == null ? Double.MAX_VALUE : l.price / Math.max(1, l.count));
            case 3 -> Comparator.comparing((Listing l) -> l.remainingNow() < 0 ? Long.MAX_VALUE : l.remainingNow());
            case 4 -> Comparator.comparing((Listing l) -> { Double d = deal(l); return d == null ? Double.MAX_VALUE : d; });
            case 5 -> Comparator.comparing((Listing l) -> l.name.toLowerCase(Locale.ROOT));
            default -> byPrice;
        };
        out.sort(c.thenComparing(byPrice));
        ahCache = out;
        ahCacheSig = sig;
        return out;
    }

    /** Abweichung des SKP vom Richtwert (-0,25 = 25 % günstiger), null = unbekannt. */
    private static Double deal(Listing l) {
        if (l.price == null) return null;
        Market.Stats st = Market.stats(l.itemKey);
        if (st.guide == null || st.guide <= 0) return null;
        return (l.price / Math.max(1, l.count)) / st.guide - 1.0;
    }

    private void initAh(int x, int w, int y) {
        ahSearchBox = box(x + 2, y, 150, ahSearch, "Suchen …");
        ahSearchBox.setResponder(v -> { if (!v.equals(ahSearch)) { ahSearch = v; scroll = 0; needRebuild = true; } });
        int bx = x + 158;
        String sortMax = "Sortierung: Preis/Stk ↑";
        bx += flat(bx, y + 1, textW(sortMax), 16, () -> "Sortierung: " + SORTS[ahSort], S_BTN, null, "Klick: Sortierung wechseln",
                () -> { ahSort = (ahSort + 1) % SORTS.length; scroll = 0; }).getWidth() + 4;
        bx += flat(bx, y + 1, textW("Nur Deals"), 16, () -> "Nur Deals", S_BTN, () -> ahDeals, "Nur Angebote ≥10 % unter Richtwert",
                () -> { ahDeals = !ahDeals; scroll = 0; }).getWidth() + 4;
        btn(bx, y + 1, "Aktualisieren", S_GREEN, () -> { Commands.start(Scanner.Job.SNIPE); flash("§7Lese alle Seiten …"); });

        List<Listing> items = ahItems();
        int top = listTop(), rows = visibleRows();
        for (int i = 0; i < rows && scroll + i < items.size(); i++) {
            Listing l = items.get(scroll + i);
            int ry = top + i * ROW_H;
            flat(x, ry, w - 26, ROW_H - 2, null, S_ROW, null, null, () -> Scanner.gotoListing(l));
            flat(x + w - 22, ry + 3, 18, 16, () -> "★", S_ICON, null, "Auf die Watchlist", () -> minecraft.gui.setScreen(new SnipeScreen(this, l.stack)));
        }
    }

    private void drawAh(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + 10, w = pw() - 20;
        List<Listing> items = ahItems();
        int top = listTop();
        if (items.isEmpty()) {
            if (Scanner.ahListings.isEmpty()) emptyState(g, top, "Noch keine Angebote geladen", "\"Aktualisieren\" liest alle AH-Seiten (dauert ein paar Sekunden).");
            else emptyState(g, top, "Nichts gefunden", ahDeals ? "\"Nur Deals\" ist an – zum Ausschalten anklicken." : "Andere Suche probieren.");
            return;
        }
        int rows = visibleRows();
        Listing hovered = null;
        for (int i = 0; i < rows && scroll + i < items.size(); i++) {
            Listing l = items.get(scroll + i);
            int ry = top + i * ROW_H;
            Double d = deal(l);
            int stripe = d == null ? C_DARK : d <= -0.10 ? C_GREEN : d >= 0.20 ? 0xFFFF6B6B : C_ACCENT_DIM;
            rowBg(g, mx, my, x, ry, w, i, stripe);
            if (mx >= x && mx < x + w - 26 && my >= ry && my < ry + ROW_H - 2) hovered = l;

            g.item(l.stack, x + 5, ry + 3);
            g.itemDecorations(font, l.stack, x + 5, ry + 3, null);
            g.text(font, trim(l.name, w - 330), x + 25, ry + 4, C_TEXT);
            g.text(font, trim((l.signer != null ? "§asig. " + l.signer + "  " : "") + "§8Seite " + l.page, w - 330), x + 25, ry + 13, C_GRAY);

            int dx = x + w - 300;
            if (d != null) g.text(font, (d < 0 ? "§a" : d > 0.2 ? "§c" : "§7") + (d < 0 ? "" : "+") + Math.round(d * 100) + " %", dx, ry + 4, C_TEXT);
            if (d != null) g.text(font, "§8vs. Richtw.", dx, ry + 13, C_DARK);

            int px = x + w - 225;
            if (l.price != null) {
                g.text(font, Market.money(l.price), px, ry + 4, C_GOLD);
                g.text(font, l.count > 1 ? "§7" + Market.shortMoney(l.price / l.count) + "/Stk"
                        : (l.bid != null ? "§8Gebot " + Market.shortMoney(l.bid) : "§8Sofortkauf"), px, ry + 13, C_GRAY);
            } else {
                g.text(font, "§7nur Gebot", px, ry + 4, C_GRAY);
                g.text(font, l.bid != null ? "§f" + Market.money(l.bid) : "–", px, ry + 13, C_GRAY);
            }
            g.text(font, "§7endet in", x + w - 110, ry + 4, C_GRAY);
            g.text(font, duration(l.remainingNow()), x + w - 110, ry + 13, C_TEXT);
        }
        scrollbar(g, items.size(), rows);
        if (hovered != null) g.setTooltipForNextFrame(font, hovered.stack, mx, my);
    }

    private static String duration(long ms) {
        if (ms < 0) return "?";
        long min = ms / 60_000, h = min / 60, d = h / 24;
        if (d > 0) return d + " T " + (h % 24) + " h";
        if (h > 0) return h + " h " + (min % 60) + " min";
        return Math.max(1, min) + " min";
    }

    private static String ago(long t) {
        long s = Math.max(0, (System.currentTimeMillis() - t) / 1000);
        return s < 60 ? s + " s" : s / 60 + " min";
    }

    private void drawWatch(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + 10, w = pw() - 20, y = contentTop();
        int tipX = x + textW("+ Neu") + 4 + textW("+ Item aus Hand") + 10;
        g.text(font, trim("§8Tipp: im AH Shift+Klick auf ein Item", x + w - tipX), tipX, y + 5, C_DARK);

        List<Watchlist.Entry> list = Watchlist.entries;
        int top = listTop();
        if (list.isEmpty()) { emptyState(g, top, "Noch nichts auf der Watchlist", "Shift+Klick im AH oder \"+ Neu\" / \"+ Item aus Hand\""); return; }
        int rows = visibleRows();
        for (int i = 0; i < rows && scroll + i < list.size(); i++) {
            Watchlist.Entry e = list.get(scroll + i);
            int ry = top + i * ROW_H;
            rowBg(g, mx, my, x, ry, w, i, e.enabled ? C_ACCENT : C_DARK);
            g.item(icon(e.icon), x + 5, ry + 3);
            String badge = e.byId ? "ID" : "Name";
            int badgeW = font.width(badge) + 6;
            g.fill(x + 25, ry + 3, x + 25 + badgeW, ry + 12, e.byId ? 0x556EC1FF : 0x55D58CFF);
            g.text(font, badge, x + 28, ry + 4, e.byId ? C_BLUE : C_PURPLE);
            String name = e.byId ? e.value.replace("minecraft:", "") : e.value;
            g.text(font, trim(name, w - 290 - badgeW), x + 29 + badgeW, ry + 4, e.enabled ? C_TEXT : C_DARK);
            Market.Stats st = Market.statsFor(e);
            String sub = (e.signer != null ? "§asig. " + e.signer + "  " : "")
                    + "§7Min §a" + (st.cheapest != null ? Market.shortMoney(st.cheapest) : "–")
                    + "  §7Richtw. §f" + (st.guide != null ? Market.shortMoney(st.guide) : "–")
                    + "  §7Ø §f" + (st.avg != null ? Market.shortMoney(st.avg) : "–")
                    + (e.enabled ? "" : "  §8(pausiert)");
            g.text(font, trim(sub, w - 230), x + 25, ry + 13, C_GRAY);
            if (editing != e) {
                int prx = x + w - 196;
                g.text(font, "§7≤ §e" + Market.money(e.maxPrice), prx, ry + 8, e.enabled ? C_GOLD : C_DARK);
            }
        }
        scrollbar(g, list.size(), rows);
    }

    private void drawHits(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + 10, w = pw() - 20;
        List<Scanner.Hit> list = new ArrayList<>(Scanner.hits);
        int top = listTop();
        if (list.isEmpty()) {
            emptyState(g, top, "Noch keine Treffer", Config.active ? "Der Sniper sucht im Hintergrund weiter." : "Scan ist aus – oben rechts einschalten.");
            return;
        }
        int rows = visibleRows();
        DateTimeFormatter tf = DateTimeFormatter.ofPattern("HH:mm");
        for (int i = 0; i < rows && scroll + i < list.size(); i++) {
            Scanner.Hit h = list.get(scroll + i);
            int ry = top + i * ROW_H;
            rowBg(g, mx, my, x, ry, w, i, C_GREEN);
            g.text(font, LocalTime.ofInstant(Instant.ofEpochMilli(h.time), ZoneId.systemDefault()).format(tf), x + 6, ry + 8, C_GRAY);
            g.item(icon(h.id), x + 38, ry + 3);
            g.text(font, trim((h.count > 1 ? h.count + "x " : "") + h.name, w - 250), x + 58, ry + 4, C_TEXT);
            g.text(font, (h.signer != null ? "§asig. " + h.signer + "  " : "") + "§8Seite " + h.page, x + 58, ry + 13, C_GRAY);
            g.text(font, Market.money(h.price), x + w - 180, ry + 4, C_GREEN);
            g.text(font, "§7Ziel ≤ " + Market.shortMoney(h.target), x + w - 180, ry + 13, C_GRAY);
            double save = h.target - h.price;
            if (save > 0) g.text(font, "§a-" + Market.shortMoney(save), x + w - 70, ry + 8, C_GREEN);
        }
        scrollbar(g, list.size(), rows);
    }

    private void drawPrices(GuiGraphicsExtractor g, int mx, int my) {
        int x = px() + 10, w = pw() - 20, y = contentTop();
        int tipX = x + textW("Historie lesen") + 4 + textW("Markt lesen") + 10;
        g.text(font, trim("§8Klick auf ein Item → zur Watchlist", x + w - tipX), tipX, y + 5, C_DARK);
        List<String> items = priceItems();
        int top = listTop();
        if (items.isEmpty()) {
            emptyState(g, top, Market.offerCount() + Market.saleCount() == 0 ? "Noch keine Preisdaten" : "Nichts gefunden",
                    "\"Historie lesen\" und \"Markt lesen\" sammeln die Preise.");
            return;
        }
        int rows = visibleRows();
        for (int i = 0; i < rows && scroll + i < items.size(); i++) {
            String k = items.get(scroll + i);
            String[] p = k.split("\\|");
            Market.Stats st = Market.stats(k);
            int ry = top + i * ROW_H;
            rowBg(g, mx, my, x, ry, w, i, st.avg != null ? C_GREEN : C_ACCENT_DIM);
            g.item(icon(p[0]), x + 5, ry + 3);
            g.text(font, trim(p.length > 1 ? p[1] : k, w - 275), x + 25, ry + 4, C_TEXT);
            g.text(font, p.length > 2 ? "§a" + p[2].replace("sig:", "sig. ") : "§8" + p[0].replace("minecraft:", ""), x + 25, ry + 13, C_GRAY);
            int cx = x + w - 240;
            g.text(font, "§7Günstigst", cx, ry + 4, C_GRAY);
            g.text(font, st.cheapest != null ? Market.shortMoney(st.cheapest) : "–", cx, ry + 13, C_TEXT);
            g.text(font, "§7Richtwert", cx + 80, ry + 4, C_GRAY);
            g.text(font, st.guide != null ? Market.shortMoney(st.guide) + (st.guideOld ? " §8alt" : "") : "–", cx + 80, ry + 13, C_GOLD);
            g.text(font, "§7Ø verkauft", cx + 160, ry + 4, C_GRAY);
            g.text(font, st.avg != null ? Market.shortMoney(st.avg) + " §8" + st.sales + "×" : "–", cx + 160, ry + 13, C_GREEN);
        }
        scrollbar(g, items.size(), rows);
    }

    private void drawSettings(GuiGraphicsExtractor g) {
        int x = sx(), y = sy(), c2 = col2();
        String[] left = {"Hintergrund-Scan", "Shift+Klick im AH", "Preise im Tooltip"};
        boolean[] vals = {Config.active, Config.shiftAdd, Config.tooltip};
        for (int i = 0; i < left.length; i++) {
            g.text(font, left[i], x, y + SROW * i + 4, C_TEXT);
            g.text(font, vals[i] ? "§aan" : "§7aus", x + 128 + 40, y + SROW * i + 4, C_GRAY);
        }
        g.text(font, "§8Gekauft wird nie automatisch.", x, y + SROW * 3 + 4, C_DARK);
        g.text(font, "§8Benutzt du Items, schließt der", x, y + SROW * 3 + 15, C_DARK);
        g.text(font, "§8Scan das AH vorher (kein Spam).", x, y + SROW * 3 + 26, C_DARK);

        String[] right = {"Scan-Intervall", "Seiten pro Scan", Config.maxPages > 0 ? "Voll-Scan alle" : "§8Voll-Scan alle", "Erneut melden nach", "Extra-Pause/Seite"};
        String[] rv = {Config.interval + " s", Config.maxPages <= 0 ? "alle" : String.valueOf(Config.maxPages),
                Config.maxPages <= 0 ? "–" : Config.fullScanMinutes == 0 ? "aus" : Config.fullScanMinutes + " min",
                Config.remindMinutes + " min", Config.pageDelay == 0 ? "keine" : String.format(Locale.GERMANY, "%.1f s", Config.pageDelay)};
        int bx = stepBase(c2);
        for (int i = 0; i < right.length; i++) {
            int ry = y + SROW * i;
            g.text(font, trim(right[i], bx - c2 - 4), c2, ry + 4, C_TEXT);
            g.fill(bx + 18, ry, bx + 68, ry + 16, 0x30000000);
            g.centeredText(font, rv[i], bx + 43, ry + 4, C_GOLD);
        }
        int by = y + SROW * 5 + 10;
        g.fill(x, by - 5, x + sw(), by - 4, 0x22FFFFFF);
        g.text(font, trim("§8Mehr: .minecraft/ahsniper/config.txt · letzter Scan: " + Scanner.lastScanInfo, sw()), x, by + 22, C_DARK);
    }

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
                if (rl == null) return new ItemStack(Items.PAPER);
                ItemStack st = new ItemStack(BuiltInRegistries.ITEM.getValue(rl));
                return st.isEmpty() ? new ItemStack(Items.PAPER) : st;
            } catch (Throwable t) { return new ItemStack(Items.PAPER); }
        });
    }

    private void flash(String s) { flash = s; flashUntil = AhSniper.ticks + 80; }

    // ================================================================== Aktionen

    private void switchTab(Tab t) {
        if (tab == t) return;
        tab = t; scroll = 0; editing = null; adding = false;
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
        minecraft.gui.setScreen(new SnipeScreen(this, st));
    }

    private void confirmAdd() {
        Double price = Price.parseNumber(addPrice);
        String v = addName.trim();
        if (v.isEmpty()) { flash("§cBitte Name oder Item-ID eingeben."); return; }
        if (price == null || price <= 0) { flash("§cBitte einen gültigen Zielpreis eingeben."); return; }
        Identifier rl = Identifier.tryParse(Watchlist.normId(v));
        boolean looksId = !v.contains(" ") && v.equals(v.toLowerCase(Locale.ROOT)) && v.matches("[a-z0-9_:./-]+")
                && rl != null && BuiltInRegistries.ITEM.containsKey(rl);
        Watchlist.Entry e = new Watchlist.Entry(looksId, v, price);
        if (!looksId) {
            for (String k : Market.allItems()) {
                String[] p = k.split("\\|");
                if (p.length > 1 && p[1].toLowerCase(Locale.ROOT).contains(v.toLowerCase(Locale.ROOT))) { e.icon(p[0]); break; }
            }
        }
        boolean isNew = Watchlist.add(e);
        flash((isNew ? "§aHinzugefügt: §f" : "§aAktualisiert: §f") + v + " §7≤ §e" + Market.money(price));
        adding = false; addName = ""; addPrice = "";
        needRebuild = true;
    }

    private void startEdit(Watchlist.Entry e) {
        editing = e; adding = false;
        editPrice = e.maxPrice == Math.rint(e.maxPrice) ? String.valueOf((long) e.maxPrice) : String.valueOf(e.maxPrice);
    }

    private void confirmEdit() {
        if (editing == null) return;
        Double price = Price.parseNumber(editPrice);
        if (price == null || price <= 0) { flash("§cUngültiger Preis."); return; }
        editing.maxPrice = price;
        Watchlist.save();
        flash("§aZielpreis gespeichert: §e" + Market.money(price));
        editing = null;
        needRebuild = true;
    }

    private boolean scrollBy(double dy) {
        if (dy == 0 || tab == Tab.SETTINGS) return false;
        int before = scroll;
        scroll = Math.max(0, Math.min(scroll - (int) Math.signum(dy), Math.max(0, listSize() - visibleRows())));
        if (scroll != before) needRebuild = true;
        return true;
    }

    // ================================================================== Eingaben / Tick

    @Override
    public void tick() {
        super.tick();
        String sig = tab + "|" + Watchlist.entries.size() + "|" + Scanner.hits.size() + "|" + Market.offerCount() + "|" + Market.saleCount() + "|" + Scanner.ahVersion + "|" + Bids.version;
        if (!sig.equals(lastSig)) {
            boolean typing = getFocused() instanceof EditBox;
            if (!typing || lastSig.isEmpty()) needRebuild = true;
            lastSig = sig;
        }
        if (needRebuild) { needRebuild = false; rebuildWidgets(); }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        boolean r = super.mouseClicked(e, doubleClick);
        if (loggedClicks < 15) {
            loggedClicks++;
            AhSniper.log("Menü-Klick x=" + (int) e.x() + " y=" + (int) e.y() + " taste=" + e.button() + " widgets=" + children().size() + " behandelt=" + r);
        }
        return r;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (scrollBy(dy)) return true;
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
            editing = null; adding = false; needRebuild = true;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
