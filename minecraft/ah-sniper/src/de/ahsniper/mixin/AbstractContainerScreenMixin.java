package de.ahsniper.mixin;

import de.ahsniper.AhSniper;
import de.ahsniper.Highlight;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Zeichnet die goldene Markierung des gesuchten Angebots ins echte AH. */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin {
    @Shadow protected int leftPos;
    @Shadow protected int topPos;

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("TAIL"))
    private void ahsniper$highlight(GuiGraphicsExtractor g, int mx, int my, float delta, CallbackInfo ci) {
        try {
            Highlight.draw((AbstractContainerScreen<?>) (Object) this, g, leftPos, topPos);
        } catch (Throwable t) {
            AhSniper.log("Fehler bei der Markierung", t);
        }
    }
}
