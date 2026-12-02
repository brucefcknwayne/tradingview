package de.ahsniper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Watchlist in .minecraft/ahsniper/watchlist.txt
 * Zeilenformat: zielpreis|id|minecraft:gold_ingot   oder   zielpreis|name|Goldbarren
 * Treffer = Item passt UND SKP <= Zielpreis.
 */
public final class Watchlist {
    private Watchlist() { }

    public static final class Entry {
        public final boolean byId;
        public final String value;
        public double maxPrice;
        /** Muss "Signiert von <signer>" haben (Datum/Code egal). null = Signierung egal. */
        public String signer;
        /** Item-ID fürs Icon im Menü (bei Name-Einträgen vom Shift+Klick übernommen), null = unbekannt. */
        public String icon;
        /** Im Menü pausierbar. */
        public boolean enabled = true;

        public Entry(boolean byId, String value, double maxPrice) { this(byId, value, maxPrice, null); }

        public Entry(boolean byId, String value, double maxPrice, String signer) {
            this.byId = byId;
            this.value = byId ? normId(value) : value.trim();
            this.maxPrice = maxPrice;
            this.signer = signer == null || signer.isBlank() ? null : signer.trim();
            if (byId) this.icon = this.value;
        }

        public Entry icon(String id) { if (id != null && !id.isBlank()) this.icon = id.trim(); return this; }

        public boolean matchesItem(Listing l) {
            boolean item = byId ? l.id.equalsIgnoreCase(value)
                    : l.name.toLowerCase(Locale.ROOT).contains(value.toLowerCase(Locale.ROOT));
            if (!item) return false;
            // Signierer muss exakt gleich sein (Groß/Klein inklusive) – Datum und Code werden ignoriert
            return signer == null || signer.equals(l.signer);
        }

        public String describe() {
            return (byId ? "§bID §f" : "§dName §f") + value + " §7≤ §e" + AhSniper.fmt(maxPrice)
                    + (signer != null ? " §7signiert von §a" + signer : "");
        }

        boolean sameTarget(Entry o) {
            return byId == o.byId && value.equalsIgnoreCase(o.value) && java.util.Objects.equals(signer, o.signer);
        }
    }

    public static final List<Entry> entries = new ArrayList<>();

    public static String normId(String id) {
        id = id.trim().toLowerCase(Locale.ROOT);
        return id.contains(":") ? id : "minecraft:" + id;
    }

    /** Fügt hinzu oder aktualisiert den Preis eines vorhandenen Eintrags. @return true = neu, false = aktualisiert */
    public static boolean add(Entry e) {
        for (Entry o : entries) {
            if (o.sameTarget(e)) { o.maxPrice = e.maxPrice; o.enabled = true; if (e.icon != null) o.icon = e.icon; save(); return false; }
        }
        entries.add(e);
        save();
        return true;
    }

    public static Entry remove(int index) {
        if (index < 0 || index >= entries.size()) return null;
        Entry e = entries.remove(index);
        save();
        return e;
    }

    /** Erster passender Eintrag, bei dem der Preis stimmt (SKP <= Ziel), sonst null. */
    public static Entry hit(Listing l) {
        if (l.price == null) return null;
        for (Entry e : entries) if (e.enabled && e.matchesItem(l) && l.price <= e.maxPrice) return e;
        return null;
    }

    /** Für das Log: Item und Preis passen, aber die Signierung nicht. */
    public static boolean priceOkWrongSigner(Listing l) {
        if (l.price == null) return false;
        for (Entry e : entries) {
            if (!e.enabled || e.signer == null || l.price > e.maxPrice) continue;
            boolean item = e.byId ? l.id.equalsIgnoreCase(e.value)
                    : l.name.toLowerCase(Locale.ROOT).contains(e.value.toLowerCase(Locale.ROOT));
            if (item && !e.signer.equals(l.signer)) return true;
        }
        return false;
    }

    public static void toggle(Entry e) { e.enabled = !e.enabled; save(); }

    public static void remove(Entry e) { entries.remove(e); save(); }

    private static Path file() { return AhSniper.dir.resolve("watchlist.txt"); }

    public static void load() {
        entries.clear();
        try {
            Path f = file();
            if (!Files.exists(f)) { save(); return; }
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] p = line.split("\\|", -1);
                if (p.length < 3) continue;
                try {
                    Double price = Price.parseNumber(p[0]);
                    if (price == null) continue;
                    Entry e = new Entry(p[1].trim().equalsIgnoreCase("id"), p[2], price, p.length > 3 ? p[3] : null);
                    if (p.length > 4) e.icon(p[4]);
                    if (p.length > 5 && p[5].trim().equalsIgnoreCase("aus")) e.enabled = false;
                    entries.add(e);
                } catch (Exception ex) { AhSniper.log("watchlist.txt: Zeile ignoriert: " + line); }
            }
        } catch (Exception e) { AhSniper.log("Watchlist laden fehlgeschlagen", e); }
    }

    public static void save() {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("# AH-Sniper Watchlist – eine Zeile pro Eintrag:\n");
            sb.append("#   zielpreis|id|minecraft:gold_ingot      (genau diese Item-ID)\n");
            sb.append("#   zielpreis|name|Goldbarren              (Anzeigename enthält den Text, Groß/klein egal)\n");
            sb.append("#   zielpreis|name|Blumen-Suffix|AbgegriefftHD   (zusätzlich: muss von diesem Spieler signiert sein)\n");
            sb.append("#   optional danach: |signierer|icon-id|an/aus\n");
            sb.append("# Treffer = Item passt UND Sofortkaufpreis <= zielpreis\n");
            for (Entry e : entries) {
                sb.append(e.maxPrice == Math.rint(e.maxPrice) ? String.valueOf((long) e.maxPrice) : String.valueOf(e.maxPrice))
                  .append('|').append(e.byId ? "id" : "name").append('|').append(e.value)
                  .append('|').append(e.signer != null ? e.signer : "")
                  .append('|').append(e.icon != null ? e.icon : "")
                  .append('|').append(e.enabled ? "an" : "aus").append('\n');
            }
            Files.writeString(file(), sb, StandardCharsets.UTF_8);
        } catch (Exception e) { AhSniper.log("Watchlist speichern fehlgeschlagen", e); }
    }
}
