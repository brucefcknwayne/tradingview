package de.ahsniper.mixin;

import de.ahsniper.AhSniper;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Client-Tick (20x pro Sekunde) – treibt Scanner und Dump an. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "tick()V", at = @At("TAIL"))
    private void ahsniper$onTick(CallbackInfo ci) {
        AhSniper.tick();
    }
}
