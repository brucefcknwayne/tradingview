package de.ahsniper.mixin;

import de.ahsniper.AhSniper;
import de.ahsniper.Scanner;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vor jedem ausgehenden Paket: Macht der Spieler gerade etwas mit Items (Hotbar, benutzen, abbauen …),
 * wird ein laufender unsichtbarer AH-Scan ZUERST geschlossen – so meldet die InvProtection kein offenes Menü.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerImplMixin {
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"))
    private void ahsniper$beforeSend(Packet<?> packet, CallbackInfo ci) {
        try {
            Scanner.beforeSend(packet);
        } catch (Throwable t) {
            AhSniper.log("Fehler vor dem Senden", t);
        }
    }
}
