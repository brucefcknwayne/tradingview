package de.ahsniper;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

/** Goldene Markierung eines Slots im echten AH (nach "Im AH öffnen"). */
public final class Highlight {
    private Highlight() { }

    private static int containerId = -1, slot = -1;
    private static String identity;
    private static net.minecraft.world.item.ItemStack lastStack;
    private static boolean lastMatch;

    public static void set(int container, int slotIndex, String id) {
        containerId = container; slot = slotIndex; identity = id; lastStack = null;
    }

    public static void draw(AbstractContainerScreen<?> screen, GuiGraphicsExtractor g, int left, int top) {
        if (containerId < 0) return;
        AbstractContainerMenu menu = screen.getMenu();
        if (menu.containerId != containerId) {
            if (menu.containerId != 0) containerId = -1;   // anderes Fenster/andere Seite -> Markierung weg
            return;
        }
        if (slot < 0 || slot >= menu.slots.size()) return;
        Slot s = menu.getSlot(slot);
        net.minecraft.world.item.ItemStack st = s.getItem();
        if (st != lastStack) {   // nur neu prüfen, wenn sich der Slot-Inhalt geändert hat
            lastStack = st;
            lastMatch = !st.isEmpty() && new Listing(0, slot, st).identity().equals(identity);
        }
        if (!lastMatch) return;
        int x = left + s.x - 1, y = top + s.y - 1;
        double t = (System.currentTimeMillis() % 1000) / 1000.0;
        int alpha = (int) (0x50 + 0x50 * Math.sin(t * Math.PI * 2));
        g.fill(x, y, x + 18, y + 18, (alpha << 24) | 0xFFC94D);
        g.outline(x - 1, y - 1, 20, 20, 0xFFFFC94D);
        g.outline(x - 2, y - 2, 22, 22, 0xAAF0B232);
    }
}
