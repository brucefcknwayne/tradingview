package de.ahsniper.mixin;

import de.ahsniper.AhSniper;
import de.ahsniper.ShiftClick;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Jeder Container-Klick zum Server läuft hier durch – unabhängig davon, wie LabyMod die Screens umbaut.
 * Shift+Klick auf ein AH-Item wird hier abgefangen (geht NICHT an den Server) und öffnet das Sniper-Fenster.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Inject(method = "handleContainerInput(IIILnet/minecraft/world/inventory/ContainerInput;Lnet/minecraft/world/entity/player/Player;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void ahsniper$onContainerInput(int containerId, int slotId, int button, ContainerInput input, Player player, CallbackInfo ci) {
        try {
            if (ShiftClick.onContainerInput(containerId, slotId, button, input)) ci.cancel();
        } catch (Throwable t) {
            AhSniper.log("Fehler bei Container-Klick", t);
        }
    }
}
