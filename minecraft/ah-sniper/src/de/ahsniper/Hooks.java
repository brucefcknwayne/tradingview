package de.ahsniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Prüft beim Start, welche Mixin-Hooks wirklich eingebaut wurden (LabyMod verändert manche Methoden).
 * Fehlt ein Hook, stürzt das Spiel NICHT ab – die betroffene Funktion wird abgeschaltet und gemeldet.
 */
public final class Hooks {
    private Hooks() { }

    public static boolean command, openScreen, content, setSlot, setScreen, tick, click, send, tooltip;
    /** Wird gesetzt, sobald ein Hook tatsächlich aufgerufen wurde (falls die Reflexions-Prüfung danebenliegt). */
    public static volatile boolean commandSeen, openSeen, contentSeen, clickSeen, tooltipSeen;
    private static boolean warned;

    public static void check() {
        command = has(ClientPacketListener.class, "ahsniper$onCommand");
        openScreen = has(ClientPacketListener.class, "ahsniper$onOpenScreen");
        content = has(ClientPacketListener.class, "ahsniper$onContent");
        setSlot = has(ClientPacketListener.class, "ahsniper$onSetSlot");
        setScreen = has(Gui.class, "ahsniper$onSetScreen");
        tick = has(Minecraft.class, "ahsniper$onTick");
        click = has(MultiPlayerGameMode.class, "ahsniper$onContainerInput");
        send = has(net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl.class, "ahsniper$beforeSend");
        tooltip = has(net.minecraft.world.item.ItemStack.class, "ahsniper$onTooltip");
        AhSniper.log("Hooks: befehl=" + command + " oeffnen=" + openScreen + " inhalt=" + content + " slot=" + setSlot
                + " screen=" + setScreen + " tick=" + tick + " klick=" + click + " senden=" + send + " tooltip=" + tooltip);
    }

    private static boolean has(Class<?> c, String handler) {
        try {
            for (Method m : c.getDeclaredMethods()) if (m.getName().contains(handler)) return true;
        } catch (Throwable t) { AhSniper.log("Hook-Prüfung fehlgeschlagen: " + c.getName(), t); }
        return false;
    }

    /** Silent Scan nur, wenn das Fenster sicher unsichtbar geöffnet werden kann und Inhalte ankommen. */
    public static boolean scanOk() {
        return (openScreen || openSeen) && (content || setSlot || contentSeen) && setScreen;
    }

    public static boolean commandsOk() { return command || commandSeen; }
    public static boolean clickOk() { return click || clickSeen; }

    /** Einmal nach dem Betreten einer Welt: fehlende Hooks im Chat melden. */
    public static void warnOnce() {
        if (warned) return;
        warned = true;
        List<String> w = new ArrayList<>();
        if (!scanOk()) w.add("Hintergrund-Scan ist deaktiviert (Hook fürs unsichtbare Öffnen fehlt)");
        if (!clickOk()) w.add("Shift+Klick im AH funktioniert nicht – nutze /sniper add");
        if (!commandsOk()) w.add("/sniper-Befehle werden evtl. nicht erkannt");
        if (!send) w.add("Schutz gegen 'Du hast noch ein Menü geöffnet' fehlt");
        if (!(tooltip || tooltipSeen)) w.add("Preise im Tooltip werden nicht angezeigt");
        for (String s : w) AhSniper.msg("§e⚠ " + s + " §7(Details: ahsniper/log.txt)");
    }
}
