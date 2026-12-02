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
    public static int interval = 60;
    /** AH-Befehl ohne "/". */
    public static String command = "ah";
    /** Erkennt das AH-Fenster am Titel. */
    public static String title = "(?i)(auktion|auction)";
    /** Findet den Sofortkaufpreis im Lore. Gruppe 1 = Zahl. Der Auktions-/Gebotspreis wird ignoriert. */
    public static String skp = "(?i)sofort[\\s-]*kauf\\w*\\s*:?\\D{0,15}?(\\d[\\d.,]*(?:\\s*(?:mrd|mio|tsd|k|m)(?![a-z]))?)";
    /** Slot-Nummer des "Nächste Seite"-Buttons, -1 = automatisch über den Namen suchen. */
    public static int nextSlot = -1;
    /** Name des "Nächste Seite"-Buttons (für die automatische Suche). */
    public static String nextName = "(?i)(n(?:ä|ae)chste\\s+seite|next\\s+page)";
    /** Maximal so viele Seiten pro Scan. */
    public static int maxPages = 0;
    /** Shift+Klick im AH öffnet das Sniper-Fenster. */
    public static boolean shiftAdd = true;
    /** Dasselbe Angebot frühestens nach so vielen Minuten erneut melden. */
    public static int remindMinutes = 10;
    /** Preise (Richtwert / Ø verkauft) im Tooltip anzeigen. */
    public static boolean tooltip = true;
    /** Titel der Auktionshistorie. */
    public static String historyTitle = "(?i)(historie|verlauf)";
    /** Name des Historie-Buttons im AH (unten links). */
    public static String historyName = "(?i)(historie|verlauf)";
    /** Slot des Historie-Buttons, -1 = automatisch über den Namen. */
    public static int historySlot = -1;
    /** Verkaufspreis in der Historie, Gruppe 1 = Zahl (Fallback: skp-Muster). */
    public static String sold = "(?i)verkauft\\s+f(?:ü|ue)r\\s*:?\\D{0,15}?(\\d[\\d.,]*(?:\\s*(?:mrd|mio|tsd|k|m)(?![a-z]))?)";
    /** Max. Seiten für /sniper historie bzw. /sniper markt. */
    public static int historyPages = 500;
    public static int marketPages = 500;
    /** Zusätzliche Pause zwischen zwei Seiten bei Voll-Scan, Historie und Markt (Sekunden, 0 = so schnell wie der Server antwortet). */
    public static double pageDelay = 0.0;
    /** Sniper liest alle X Minuten ALLE Seiten (0 = nie), sonst nur die ersten "seiten". */
    public static int fullScanMinutes = 10;

    private static Pattern titleP, skpP, nextNameP, historyTitleP, historyNameP, soldP;

    public static Pattern titleP() { return titleP; }
    public static Pattern skpP() { return skpP; }
    public static Pattern nextNameP() { return nextNameP; }

    public static boolean isAhTitle(String t) { return t != null && titleP.matcher(t).find(); }
    public static boolean isHistoryTitle(String t) { return t != null && historyTitleP.matcher(t).find(); }
    public static Pattern historyNameP() { return historyNameP; }
    public static Pattern soldP() { return soldP; }

    private static Path file() { return AhSniper.dir.resolve("config.txt"); }

    /** Version der Standardwerte – ältere Config-Dateien bekommen einmalig die neuen Standards. */
    private static final int VERSION = 5;

    public static void load() {
        int fileVersion = 0;
        try {
            Path f = file();
            if (Files.exists(f)) {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    int eq = line.indexOf('=');
                    if (eq <= 0) continue;
                    if (line.substring(0, eq).trim().equals("configversion")) {
                        try { fileVersion = Integer.parseInt(line.substring(eq + 1).trim()); } catch (NumberFormatException ignored) { }
                        continue;
                    }
                    String err = set(line.substring(0, eq).trim(), line.substring(eq + 1).trim(), false);
                    if (err != null) AhSniper.log("config.txt: " + err);
                }
            }
        } catch (Exception e) { AhSniper.log("Config laden fehlgeschlagen", e); }
        if (fileVersion < 3) { pageDelay = 0.0; historyPages = 500; marketPages = 500; fullScanMinutes = 10; }
        // AH ist nach Ablaufzeit sortiert -> neue Angebote können auf jeder Seite stehen: immer alle Seiten, ruhigerer Takt
        if (fileVersion < 4) { maxPages = 0; if (interval < 60) interval = 60; }
        // GrieferGames-Layout aus dem Dump: "Nächste Seite" unten rechts, "Sofortkauf:", Historie "Verkauft für:"
        if (fileVersion < 5) {
            skp = "(?i)sofort[\\s-]*kauf\\w*\\s*:?\\D{0,15}?(\\d[\\d.,]*(?:\\s*(?:mrd|mio|tsd|k|m)(?![a-z]))?)";
            nextName = "(?i)(n(?:ä|ae)chste\\s+seite|next\\s+page)";
            sold = "(?i)verkauft\\s+f(?:ü|ue)r\\s*:?\\D{0,15}?(\\d[\\d.,]*(?:\\s*(?:mrd|mio|tsd|k|m)(?![a-z]))?)";
        }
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
                case "seiten" -> maxPages = value.equalsIgnoreCase("alle") ? 0 : Math.max(0, Math.min(500, Integer.parseInt(value)));
                case "shift" -> shiftAdd = bool(value);
                case "erinnern" -> remindMinutes = Math.max(0, Integer.parseInt(value));
                case "tooltip" -> tooltip = bool(value);
                case "historietitel" -> { Pattern.compile(value); historyTitle = value; }
                case "historiename" -> { Pattern.compile(value); historyName = value; }
                case "historieslot" -> historySlot = value.equalsIgnoreCase("auto") ? -1 : Integer.parseInt(value);
                case "verkauft" -> {
                    Pattern p = Pattern.compile(value);
                    if (p.matcher("").groupCount() < 1) return "verkauft braucht eine Klammer-Gruppe für die Zahl";
                    sold = value;
                }
                case "historieseiten" -> historyPages = Math.max(1, Math.min(500, Integer.parseInt(value)));
                case "marktseiten" -> marketPages = Math.max(1, Math.min(500, Integer.parseInt(value)));
                case "tempo" -> pageDelay = Math.max(0, Math.min(10, Math.round(Double.parseDouble(value.replace(',', '.')) * 10) / 10.0));
                case "vollscan" -> fullScanMinutes = Math.max(0, Math.min(240, Integer.parseInt(value)));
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
        historyTitleP = Pattern.compile(historyTitle);
        historyNameP = Pattern.compile(historyName);
        soldP = Pattern.compile(sold);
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
        m.put("seiten", maxPages <= 0 ? "alle" : String.valueOf(maxPages));
        m.put("shift", shiftAdd ? "an" : "aus");
        m.put("erinnern", String.valueOf(remindMinutes));
        m.put("tooltip", tooltip ? "an" : "aus");
        m.put("historietitel", historyTitle);
        m.put("historiename", historyName);
        m.put("historieslot", historySlot < 0 ? "auto" : String.valueOf(historySlot));
        m.put("verkauft", sold);
        m.put("historieseiten", String.valueOf(historyPages));
        m.put("marktseiten", String.valueOf(marketPages));
        m.put("tempo", String.valueOf(pageDelay));
        m.put("vollscan", String.valueOf(fullScanMinutes));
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
            sb.append("# seiten     = Seiten pro Sniper-Scan (alle = komplettes AH)\n");
            sb.append("# shift      = Shift+Klick im AH öffnet das Sniper-Fenster\n");
            sb.append("# erinnern   = gleiches Angebot erst nach so vielen Minuten erneut melden\n");
            sb.append("# tooltip    = Richtwert / Ø verkauft im Tooltip anzeigen\n");
            sb.append("# historietitel / historiename / historieslot = Erkennung der Auktionshistorie und ihres Buttons\n");
            sb.append("# verkauft   = Regex für den Verkaufspreis in der Historie, Gruppe 1 = Zahl\n");
            sb.append("# historieseiten / marktseiten = max. Seiten für /sniper historie bzw. /sniper markt\n");
            sb.append("# tempo      = extra Pause (s) zwischen zwei Seiten bei Voll-Scan/Historie/Markt, 0 = so schnell wie möglich\n");
            sb.append("# vollscan   = alle X Minuten ALLE AH-Seiten scannen (0 = nie)\n");
            for (var e : values().entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            sb.append("configversion=").append(VERSION).append('\n');
            Files.writeString(file(), sb, StandardCharsets.UTF_8);
        } catch (Exception e) { AhSniper.log("Config speichern fehlgeschlagen", e); }
    }
}
