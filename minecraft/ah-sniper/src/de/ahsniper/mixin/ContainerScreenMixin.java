package de.ahsniper.mixin;

import de.ahsniper.AhSniper;
import de.ahsniper.Config;
import de.ahsniper.Dump;
import de.ahsniper.SnipeScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Shift+Klick auf ein Item im AH: Klick wird NICHT an den Server geschickt,
 * stattdessen öffnet sich das Sniper-Fenster zum Eintragen des Zielpreises.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class ContainerScreenMixin {
    @Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true)
    private void ahsniper$onSlotClicked(Slot slot, int slotId, int button, ContainerInput input, CallbackInfo ci) {
        try {
            Dump.onSlotClicked(slot, slotId, button, input);
            if (!Config.shiftAdd || input != ContainerInput.QUICK_MOVE) return;
            if (slot == null || !slot.hasItem() || slot.container instanceof Inventory) return;
            Screen self = (Screen) (Object) this;
            if (!Config.isAhTitle(AhSniper.plain(self.getTitle()))) return;
            ci.cancel();
            Minecraft.getInstance().gui.setScreen(new SnipeScreen(self, slot.getItem()));
        } catch (Throwable t) {
            AhSniper.log("Fehler bei Shift+Klick", t);
        }
    }
}
