package de.ahsniper;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Einstiegspunkt + kleine Helfer (Chat, Sound, Log). Alles rein clientseitig. */
public class AhSniper implements ClientModInitializer {
    public static final String PREFIX = "§6[Sniper] §r";
    public static Path dir;
    /** Läuft mit jedem Client-Tick hoch (20 pro Sekunde). */
    public static int ticks;
    /** Screen, der geöffnet wird, sobald der Chat zu ist (Befehle laufen noch im offenen Chat). */
    public static net.minecraft.client.gui.screens.Screen openLater;

    @Override
    public void onInitializeClient() {
        dir = Minecraft.getInstance().gameDirectory.toPath().resolve("ahsniper");
        try { Files.createDirectories(dir); } catch (Exception ignored) { }
        Config.load();
        Watchlist.load();
        Market.load();
        Hooks.check();
        log("AH-Sniper gestartet, " + Watchlist.entries.size() + " Watchlist-Einträge, Scan " + (Config.active ? "AN" : "AUS"));
    }

    /** Aufgerufen am Ende jedes Minecraft.tick(). */
    public static void tick() {
        ticks++;
        try {
            if (Minecraft.getInstance().player != null && ticks % 20 == 0) Hooks.warnOnce();
            Scanner.tick();
            Dump.tick();
            Market.tick();
            if (openLater != null && Minecraft.getInstance().gui.screen() == null) {
                var s = openLater;
                openLater = null;
                Minecraft.getInstance().gui.setScreen(s);
            }
        } catch (Throwable t) {
            log("Fehler im Tick", t);
            Scanner.abort("interner Fehler: " + t);
        }
    }

    // ---------------- Ausgabe ----------------

    /** Lokale Chat-Zeile, wird NICHT an den Server geschickt. */
    public static void chat(String text) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.hud.getChat().addClientSystemMessage(Component.literal(text));
    }

    public static void msg(String text) { chat(PREFIX + text); }

    /** Lokaler Sound (nur für dich hörbar). */
    public static void ding() {
        try {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.0F, 1.0F));
        } catch (Throwable t) { log("Sound fehlgeschlagen", t); }
    }

    // ---------------- Item-Helfer ----------------

    public static String plain(Component c) {
        if (c == null) return "";
        String s = ChatFormatting.stripFormatting(c.getString());
        return s == null ? "" : s;
    }

    public static String itemId(ItemStack st) {
        return BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
    }

    public static String fmt(double v) {
        if (v == Math.rint(v)) return String.format(Locale.GERMANY, "%,.0f", v);
        return String.format(Locale.GERMANY, "%,.2f", v);
    }

    // ---------------- Log ----------------

    public static void log(String msg) { log(msg, null); }

    public static void log(String msg, Throwable t) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM. HH:mm:ss"))).append("  ").append(msg).append('\n');
            if (t != null) { StringWriter sw = new StringWriter(); t.printStackTrace(new PrintWriter(sw)); sb.append(sw); }
            if (dir != null) Files.writeString(dir.resolve("log.txt"), sb, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) { }
    }
}
