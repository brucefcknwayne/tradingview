package de.ahsniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;

/** Shift+Klick im AH -> Sniper-Fenster statt Server-Klick. */
public final class ShiftClick {
    private ShiftClick() { }

    /** @return true = Klick NICHT an den Server schicken. */
    public static boolean onContainerInput(int containerId, int slotId, int button, ContainerInput input) {
        Hooks.clickSeen = true;
        if (Scanner.busy()) return false;            // eigene Klicks des Scanners (Seite weiter)
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return false;
        AbstractContainerMenu menu = p.containerMenu;
        if (menu.containerId != containerId || slotId < 0 || slotId >= menu.slots.size()) return false;
        Slot slot = menu.getSlot(slotId);
        Dump.onSlotClicked(slot, slotId, button, input);

        if (!Config.shiftAdd || input != ContainerInput.QUICK_MOVE) return false;
        if (!slot.hasItem() || slot.container instanceof Inventory) return false;
        Screen screen = mc.gui.screen();
        if (!(screen instanceof AbstractContainerScreen<?>)) return false;
        if (!Config.isAhTitle(AhSniper.plain(screen.getTitle()))) return false;
        mc.gui.setScreen(new SnipeScreen(screen, slot.getItem()));
        return true;
    }
}
