package de.ahsniper.mixin;

import de.ahsniper.AhSniper;
import de.ahsniper.Commands;
import de.ahsniper.Dump;
import de.ahsniper.Scanner;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    /** Eigene Befehle /sniper … abfangen, bevor sie an den Server gehen. */
    @Inject(method = "sendCommand", at = @At("HEAD"), cancellable = true)
    private void ahsniper$onCommand(String command, CallbackInfo ci) {
        try {
            if (Commands.handle(command)) ci.cancel();
        } catch (Throwable t) {
            ci.cancel();
            AhSniper.log("Fehler im Befehl /" + command, t);
            AhSniper.msg("§cFehler: " + t);
        }
    }

    /**
     * OpenScreen: direkt vor MenuScreens.create (also schon auf dem Main-Thread).
     * Läuft ein eigener Scan, wird KEIN Screen geöffnet – Scanner setzt nur das containerMenu.
     */
    @Inject(method = "handleOpenScreen", cancellable = true,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/MenuScreens;create(Lnet/minecraft/world/inventory/MenuType;Lnet/minecraft/client/Minecraft;ILnet/minecraft/network/chat/Component;)V"))
    private void ahsniper$onOpenScreen(ClientboundOpenScreenPacket packet, CallbackInfo ci) {
        try {
            if (Scanner.onOpenScreen(packet)) ci.cancel();
        } catch (Throwable t) {
            AhSniper.log("Fehler in handleOpenScreen", t);
        }
    }

    /** RETURN wird nur auf dem Main-Thread erreicht (auf dem Netzwerk-Thread wirft ensureRunningOnSameThread). */
    @Inject(method = "handleContainerContent", at = @At("RETURN"))
    private void ahsniper$onContent(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        try {
            Scanner.onContainerUpdate(packet.containerId());
            Dump.onContainerUpdate(packet.containerId());
        } catch (Throwable t) {
            AhSniper.log("Fehler in handleContainerContent", t);
        }
    }

    @Inject(method = "handleContainerSetSlot", at = @At("RETURN"))
    private void ahsniper$onSetSlot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        try {
            Scanner.onContainerUpdate(packet.getContainerId());
            Dump.onContainerUpdate(packet.getContainerId());
        } catch (Throwable t) {
            AhSniper.log("Fehler in handleContainerSetSlot", t);
        }
    }
}
