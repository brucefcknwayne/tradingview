package de.ahsniper;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;

/** Liest den Sofortkaufpreis (SKP) aus den Lore-Zeilen. Der Auktions-/Gebotspreis wird bewusst ignoriert. */
public final class Price {
    private Price() { }

    /** @return SKP oder null, wenn das Item keinen Sofortkaufpreis hat (z. B. reine Auktion, Glasscheibe, Button). */
    public static Double skp(List<String> loreLines) { return find(Config.skpP(), loreLines); }

    /** Verkaufspreis eines Eintrags aus der Auktionshistorie ("Verkauft für: 9.500.000$"), null bei "nicht verkauft". */
    public static Double sold(List<String> loreLines) {
        if (loreLines == null) return null;
        for (String l : loreLines) if (NOT_SOLD.matcher(l).find()) return null;   // "Das Item wurde nicht verkauft."
        return find(Config.soldP(), loreLines);
    }

    private static final java.util.regex.Pattern NOT_SOLD = java.util.regex.Pattern.compile("(?i)nicht\\s+verkauft");

    /** Erste Zahl hinter dem Muster (Gruppe 1). Zeilen werden verbunden, damit auch "Label:" + Zahl in der nächsten Zeile klappt. */
    public static Double find(java.util.regex.Pattern pattern, List<String> loreLines) {
        if (loreLines == null || loreLines.isEmpty()) return null;
        String joined = String.join(" | ", loreLines);
        Matcher m = pattern.matcher(joined);
        while (m.find()) {
            String num = m.group(1);
            Double v = parseNumber(num);
            if (v != null) return v;
        }
        return null;
    }

    /**
     * Zahl im deutschen oder englischen Format: 1.500 | 1.500,50 | 1,500.50 | 1,5k | 2 Mio | 12.000.000$
     * @return Wert oder null
     */
    public static Double parseNumber(String s) {
        if (s == null) return null;
        s = s.toLowerCase(Locale.ROOT).replace(" ", "").replace(" ", "").replace("$", "").replace("€", "").trim();
        double mult = 1;
        if (s.endsWith("mrd")) { mult = 1e9; s = s.substring(0, s.length() - 3); }
        else if (s.endsWith("mio")) { mult = 1e6; s = s.substring(0, s.length() - 3); }
        else if (s.endsWith("tsd")) { mult = 1e3; s = s.substring(0, s.length() - 3); }
        else if (s.endsWith("k")) { mult = 1e3; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("m")) { mult = 1e6; s = s.substring(0, s.length() - 1); }
        s = s.replaceAll("[^0-9.,]", "");
        // abschließende Satzzeichen entfernen ("1.500." / "1.500,")
        while (!s.isEmpty() && (s.endsWith(".") || s.endsWith(","))) s = s.substring(0, s.length() - 1);
        if (s.isEmpty()) return null;
        int dot = s.lastIndexOf('.'), comma = s.lastIndexOf(',');
        if (dot >= 0 && comma >= 0) {
            char dec = dot > comma ? '.' : ',';
            char thou = dec == '.' ? ',' : '.';
            s = s.replace(String.valueOf(thou), "").replace(dec, '.');
        } else if (dot >= 0 || comma >= 0) {
            char c = dot >= 0 ? '.' : ',';
            int count = s.length() - s.replace(String.valueOf(c), "").length();
            int after = s.length() - s.lastIndexOf(c) - 1;
            if (count > 1 || (after == 3 && mult == 1)) s = s.replace(String.valueOf(c), "");
            else s = s.replace(c, '.');
        }
        try { return Double.parseDouble(s) * mult; } catch (NumberFormatException e) { return null; }
    }
}
