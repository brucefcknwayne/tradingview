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

        public Entry(boolean byId, String value, double maxPrice) {
            this.byId = byId;
            this.value = byId ? normId(value) : value.trim();
            this.maxPrice = maxPrice;
        }

        public boolean matchesItem(Listing l) {
            if (byId) return l.id.equalsIgnoreCase(value);
            return l.name.toLowerCase(Locale.ROOT).contains(value.toLowerCase(Locale.ROOT));
        }

        public String describe() {
            return (byId ? "§bID §f" : "§dName §f") + value + " §7≤ §e" + AhSniper.fmt(maxPrice);
        }

        boolean sameTarget(Entry o) { return byId == o.byId && value.equalsIgnoreCase(o.value); }
    }

    public static final List<Entry> entries = new ArrayList<>();

    public static String normId(String id) {
        id = id.trim().toLowerCase(Locale.ROOT);
        return id.contains(":") ? id : "minecraft:" + id;
    }

    /** Fügt hinzu oder aktualisiert den Preis eines vorhandenen Eintrags. @return true = neu, false = aktualisiert */
    public static boolean add(Entry e) {
        for (Entry o : entries) {
            if (o.sameTarget(e)) { o.maxPrice = e.maxPrice; save(); return false; }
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
        for (Entry e : entries) if (e.matchesItem(l) && l.price <= e.maxPrice) return e;
        return null;
    }

    private static Path file() { return AhSniper.dir.resolve("watchlist.txt"); }

    public static void load() {
        entries.clear();
        try {
            Path f = file();
            if (!Files.exists(f)) { save(); return; }
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] p = line.split("\\|", 3);
                if (p.length < 3) continue;
                try {
                    Double price = Price.parseNumber(p[0]);
                    if (price == null) continue;
                    entries.add(new Entry(p[1].trim().equalsIgnoreCase("id"), p[2], price));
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
            sb.append("# Treffer = Item passt UND Sofortkaufpreis <= zielpreis\n");
            for (Entry e : entries) {
                sb.append(e.maxPrice == Math.rint(e.maxPrice) ? String.valueOf((long) e.maxPrice) : String.valueOf(e.maxPrice))
                  .append('|').append(e.byId ? "id" : "name").append('|').append(e.value).append('\n');
            }
            Files.writeString(file(), sb, StandardCharsets.UTF_8);
        } catch (Exception e) { AhSniper.log("Watchlist speichern fehlgeschlagen", e); }
    }
}
