package de.ahsniper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Einstellungen in .minecraft/ahsniper/config.txt (Format: schluessel=wert, eine Zeile pro Wert).
 * Regex-Werte werden wörtlich gelesen (keine doppelten Backslashes nötig).
 */
public final class Config {
    private Config() { }

    /** Mindestabstand zwischen zwei Scans – schneller geht nicht (Bann-Risiko). */
    public static final int MIN_INTERVAL = 10;

    public static boolean active = false;
    public static int interval = 15;
    /** AH-Befehl ohne "/". */
    public static String command = "ah";
    /** Erkennt das AH-Fenster am Titel. */
    public static String title = "(?i)(auktion|auction)";
    /** Findet den Sofortkaufpreis im Lore. Gruppe 1 = Zahl. Der Auktions-/Gebotspreis wird ignoriert. */
    public static String skp = "(?i)(?:sofort[\\s-]*kauf\\w*|skp|buy[\\s-]*now|bin)\\D{0,30}?(\\d[\\d.,]*(?:\\s*(?:mrd|mio|tsd|k|m)(?![a-z]))?)";
    /** Slot-Nummer des "Nächste Seite"-Buttons, -1 = automatisch über den Namen suchen. */
    public static int nextSlot = -1;
    /** Name des "Nächste Seite"-Buttons (für die automatische Suche). */
    public static String nextName = "(?i)(n(ä|ae)chste|next|weiter|vorw(ä|ae)rts|→|»)";
    /** Maximal so viele Seiten pro Scan. */
    public static int maxPages = 5;
    /** Shift+Klick im AH öffnet das Sniper-Fenster. */
    public static boolean shiftAdd = true;
    /** Dasselbe Angebot frühestens nach so vielen Minuten erneut melden. */
    public static int remindMinutes = 10;

    private static Pattern titleP, skpP, nextNameP;

    public static Pattern titleP() { return titleP; }
    public static Pattern skpP() { return skpP; }
    public static Pattern nextNameP() { return nextNameP; }

    public static boolean isAhTitle(String t) { return t != null && titleP.matcher(t).find(); }

    private static Path file() { return AhSniper.dir.resolve("config.txt"); }

    public static void load() {
        try {
            Path f = file();
            if (Files.exists(f)) {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    int eq = line.indexOf('=');
                    if (eq <= 0) continue;
                    String err = set(line.substring(0, eq).trim(), line.substring(eq + 1).trim(), false);
                    if (err != null) AhSniper.log("config.txt: " + err);
                }
            }
        } catch (Exception e) { AhSniper.log("Config laden fehlgeschlagen", e); }
        compile();
        save();
    }

    /** Setzt einen Wert. @return Fehlermeldung oder null. */
    public static String set(String key, String value, boolean saveNow) {
        try {
            switch (key.toLowerCase()) {
                case "aktiv" -> active = bool(value);
                case "intervall" -> interval = Math.max(MIN_INTERVAL, Integer.parseInt(value));
                case "befehl" -> command = value.startsWith("/") ? value.substring(1) : value;
                case "titel" -> { Pattern.compile(value); title = value; }
                case "skp" -> {
                    Pattern p = Pattern.compile(value);
                    if (p.matcher("").groupCount() < 1) return "skp braucht eine Klammer-Gruppe für die Zahl";
                    skp = value;
                }
                case "weiter" -> nextSlot = value.equalsIgnoreCase("auto") ? -1 : Integer.parseInt(value);
                case "weitername" -> { Pattern.compile(value); nextName = value; }
                case "seiten" -> maxPages = Math.max(1, Math.min(50, Integer.parseInt(value)));
                case "shift" -> shiftAdd = bool(value);
                case "erinnern" -> remindMinutes = Math.max(0, Integer.parseInt(value));
                default -> { return "Unbekannte Einstellung: " + key; }
            }
        } catch (Exception e) {
            return "Ungültiger Wert für " + key + ": " + value + " (" + e.getMessage() + ")";
        }
        compile();
        if (saveNow) save();
        return null;
    }

    private static boolean bool(String v) {
        v = v.toLowerCase();
        return v.equals("true") || v.equals("an") || v.equals("ja") || v.equals("1") || v.equals("on");
    }

    private static void compile() {
        titleP = Pattern.compile(title);
        skpP = Pattern.compile(skp);
        nextNameP = Pattern.compile(nextName);
    }

    public static Map<String, String> values() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("aktiv", active ? "an" : "aus");
        m.put("intervall", String.valueOf(interval));
        m.put("befehl", command);
        m.put("titel", title);
        m.put("skp", skp);
        m.put("weiter", nextSlot < 0 ? "auto" : String.valueOf(nextSlot));
        m.put("weitername", nextName);
        m.put("seiten", String.valueOf(maxPages));
        m.put("shift", shiftAdd ? "an" : "aus");
        m.put("erinnern", String.valueOf(remindMinutes));
        return m;
    }

    public static void save() {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("# AH-Sniper Einstellungen (auch per /sniper set <name> <wert> änderbar)\n");
            sb.append("# aktiv      = Hintergrund-Scan an/aus\n");
            sb.append("# intervall  = Sekunden zwischen zwei Scans (mindestens ").append(MIN_INTERVAL).append(")\n");
            sb.append("# befehl     = AH-Befehl ohne /\n");
            sb.append("# titel      = Regex, an dem das AH-Fenster erkannt wird\n");
            sb.append("# skp        = Regex für den Sofortkaufpreis im Lore, Gruppe 1 = Zahl\n");
            sb.append("# weiter     = Slot des 'Nächste Seite'-Buttons oder auto\n");
            sb.append("# weitername = Regex für den Namen des 'Nächste Seite'-Buttons (bei weiter=auto)\n");
            sb.append("# seiten     = max. Seiten pro Scan\n");
            sb.append("# shift      = Shift+Klick im AH öffnet das Sniper-Fenster\n");
            sb.append("# erinnern   = gleiches Angebot erst nach so vielen Minuten erneut melden\n");
            for (var e : values().entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            Files.writeString(file(), sb, StandardCharsets.UTF_8);
        } catch (Exception e) { AhSniper.log("Config speichern fehlgeschlagen", e); }
    }
}
