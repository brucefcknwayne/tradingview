package de.ahsniper.mixin;

import de.ahsniper.AhSniper;
import de.ahsniper.Dump;
import de.ahsniper.Scanner;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Jeder Bildschirmwechsel läuft über Gui.setScreen. */
@Mixin(Gui.class)
public abstract class GuiMixin {
    @Inject(method = "setScreen(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"))
    private void ahsniper$onSetScreen(Screen next, CallbackInfo ci) {
        try {
            Screen old = ((Gui) (Object) this).screen();
            if (old == next) return;
            Scanner.onSetScreen(next);
            Dump.onScreenChange(old, next);
        } catch (Throwable t) {
            AhSniper.log("Fehler beim Bildschirmwechsel", t);
        }
    }
}
