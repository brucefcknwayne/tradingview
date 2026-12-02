package de.ahsniper;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Kleines Fenster (wie ein Amboss): Shift+Klick auf ein Item im AH -> Zielpreis eintippen -> Watchlist.
 * Rein clientseitig. Danach geht es zurück ins offene AH.
 */
public class SnipeScreen extends Screen {
    private static final int W = 230;

    private final Screen parent;
    private final ItemStack stack;
    private final String itemId;
    private final String itemName;
    private final Double currentSkp;
    /** Signierer des angeklickten Items (null = nicht signiert). */
    private final String signer;
    private boolean requireSigner = true;

    private boolean byId;
    private EditBox priceBox;
    private EditBox nameBox;
    private Button modeButton;
    private String error = "";
    private String savedName;
    private String savedPrice;

    public SnipeScreen(Screen parent, ItemStack stack) {
        super(Component.literal("AH-Sniper"));
        this.parent = parent;
        this.stack = stack.copy();
        this.itemId = AhSniper.itemId(stack);
        this.itemName = AhSniper.plain(stack.getHoverName());
        this.currentSkp = Price.skp(Listing.loreLines(stack));
        this.signer = Listing.signer(Listing.loreLines(stack));
        // Hat das Item einen eigenen Namen? Dann standardmäßig nach Name suchen, sonst nach ID.
        this.byId = stack.getCustomName() == null;
    }

    /** Zusätzliche Höhe, wenn eine Signierung da ist (eine Zeile mehr). */
    private int sy() { return signer != null ? 24 : 0; }
    private int h() { return 164 + sy(); }
    private int left() { return (width - W) / 2; }
    private int top() { return (height - h()) / 2; }

    @Override
    protected void init() {
        int x = left() + 10, y = top();

        nameBox = new EditBox(font, x, y + 79, W - 20, 18, Component.literal("Name"));
        nameBox.setMaxLength(100);
        nameBox.setValue(savedName != null ? savedName : itemName);
        nameBox.setResponder(s -> error = "");

        int sy = sy();
        priceBox = new EditBox(font, x, y + 115 + sy, 110, 18, Component.literal("Zielpreis"));
        priceBox.setMaxLength(20);
        priceBox.setHint(Component.literal("§7z. B. 1500 oder 1,5k"));
        priceBox.setValue(savedPrice != null ? savedPrice : (currentSkp != null ? plainNumber(currentSkp) : ""));
        priceBox.setResponder(s -> error = "");

        modeButton = Button.builder(modeLabel(), b -> {
            byId = !byId;
            b.setMessage(modeLabel());
            nameBox.visible = !byId;
            nameBox.active = !byId;
        }).bounds(x, y + 44, W - 20, 18).build();

        addRenderableWidget(modeButton);
        addRenderableWidget(nameBox);
        addRenderableWidget(priceBox);
        nameBox.visible = !byId;
        nameBox.active = !byId;

        addRenderableWidget(Button.builder(Component.literal("§aZur Watchlist"), b -> confirm())
                .bounds(x + 115, y + 115 + sy, 95, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Abbrechen"), b -> onClose())
                .bounds(x + 115, y + 139 + sy, 95, 18).build());
        if (signer != null) {
            addRenderableWidget(Button.builder(signerLabel(), b -> {
                requireSigner = !requireSigner;
                b.setMessage(signerLabel());
            }).bounds(x, y + 104, W - 20, 18).build());
        }

        setInitialFocus(priceBox);
    }

    private Component modeLabel() {
        return Component.literal(byId ? "Suche nach: §bItem-ID §7(" + itemId + ")" : "Suche nach: §dName §7(enthält)");
    }

    private Component signerLabel() {
        return Component.literal(requireSigner ? "Signiert von §a" + signer + " §7– muss gleich sein" : "Signierung: §7egal");
    }

    private static String plainNumber(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    private void confirm() {
        Double price = Price.parseNumber(priceBox.getValue());
        if (price == null || price <= 0) { error = "Bitte einen gültigen Preis eingeben."; return; }
        String value = byId ? itemId : nameBox.getValue().trim();
        if (value.isEmpty()) { error = "Name darf nicht leer sein."; return; }
        Watchlist.Entry e = new Watchlist.Entry(byId, value, price, requireSigner ? signer : null).icon(itemId);
        boolean isNew = Watchlist.add(e);
        AhSniper.msg((isNew ? "§aHinzugefügt: " : "§aAktualisiert: ") + e.describe()
                + (Config.active ? "" : " §7(Scan ist AUS – §e/sniper an§7)"));
        onClose();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int k = event.key();
        if (k == 257 || k == 335) { confirm(); return true; } // Enter / Numpad-Enter
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        savedName = null;
        savedPrice = null;
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void resize(int w, int h) {
        savedName = nameBox != null ? nameBox.getValue() : null;
        savedPrice = priceBox != null ? priceBox.getValue() : null;
        super.resize(w, h);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        int x = left(), y = top(), H = h(), sy = sy();
        g.fill(x - 1, y - 1, x + W + 1, y + H + 1, 0xFF8B8B8B);
        g.fill(x, y, x + W, y + H, 0xF0202020);
        g.fill(x, y, x + W, y + 14, 0xFF3A3A3A);
        g.text(font, "§6AH-Sniper §7– Preis oder günstiger", x + 6, y + 3, 0xFFFFFFFF);

        g.item(stack, x + 10, y + 20);
        g.text(font, trim(itemName, W - 40), x + 32, y + 20, 0xFFFFFFFF);
        g.text(font, "§7SKP jetzt: " + (currentSkp != null ? "§e" + AhSniper.fmt(currentSkp) : "§8nicht erkannt"), x + 32, y + 31, 0xFFFFFFFF);

        if (!byId) g.text(font, "§7Name enthält:", x + 10, y + 68, 0xFFFFFFFF);
        g.text(font, "§7Zielpreis (SKP ≤):", x + 10, y + 104 + sy, 0xFFFFFFFF);
        if (!error.isEmpty()) g.text(font, "§c" + error, x + 10, y + 144 + sy, 0xFFFFFFFF);
        else g.text(font, "§8Enter = speichern", x + 10, y + 144 + sy, 0xFFFFFFFF);

        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private String trim(String s, int px) {
        if (font.width(s) <= px) return s;
        while (s.length() > 1 && font.width(s + "…") > px) s = s.substring(0, s.length() - 1);
        return s + "…";
    }
}
