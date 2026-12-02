package de.ahsniper;

import net.minecraft.world.item.ItemStack;

import java.util.*;
import java.util.regex.Pattern;

/**
 * "Meine Gebote" – gelesen aus "Meine beobachteten Auktionen" (inkl. beendeter Auktionen).
 * GrieferGames zeigt dort: "Dein Gebotslimit", "Verkauft für" / "Aktuelles Gebot",
 * "✓ Du hast die Auktion gewonnen!" / "Du wurdest überboten!", "Die Auktion wurde am … beendet.", Ersteller.
 */
public final class Bids {
    private Bids() { }

    public enum Status {
        LEADING("Läuft – du führst", 0xFF5BE38A), OUTBID("Läuft – überboten!", 0xFFFF6B6B),
        WON("Gewonnen", 0xFFFFCB52), LOST("Verloren", 0xFF8A8A9A), ENDED("Beendet", 0xFF8A8A9A), WATCHED("Beobachtet", 0xFF6EC1FF);
        public final String label; public final int color;
        Status(String l, int c) { label = l; color = c; }
        public boolean running() { return this == LEADING || this == OUTBID || this == WATCHED; }
    }

    public static final class Bid {
        public final String key, name, id, creator;
        public final ItemStack stack;
        public final int count;
        public Status status;
        public Double limit, price, sold;
        public String endDate;
        public long remainingMs, seenAt;

        Bid(String key, ItemStack st, String id, String name, int count, String creator) {
            this.key = key; this.stack = st == null ? ItemStack.EMPTY : st.copy(); this.count = count;
            this.name = name; this.id = id; this.creator = creator;
        }

        public long remainingNow() { return remainingMs < 0 ? -1 : Math.max(0, remainingMs - (System.currentTimeMillis() - seenAt)); }
    }

    private static final Pattern LIMIT = Pattern.compile("(?i)gebotslimit\\s*:?\\D{0,15}?(\\d[\\d.,]*(?:\\s*(?:mrd|mio|tsd|k|m)(?![a-z]))?)");
    private static final Pattern CURRENT = Pattern.compile("(?i)aktuelles\\s+gebot\\s*:?\\D{0,15}?(\\d[\\d.,]*(?:\\s*(?:mrd|mio|tsd|k|m)(?![a-z]))?)");
    private static final Pattern ENDED = Pattern.compile("(?i)wurde\\s+am\\s+(\\d{1,2}\\.\\d{1,2}\\.\\d{4})\\s+beendet");
    private static final Pattern SEPARATOR = Pattern.compile("░{5,}");

    /** Neueste zuerst (laufende vor beendeten). */
    public static final Map<String, Bid> bids = new LinkedHashMap<>();
    public static long updatedAt;
    public static int version;

    /** Ein Eintrag aus "Meine beobachteten Auktionen". */
    public static void observe(ItemStack st) {
        if (st.isEmpty()) return;
        observe(st, AhSniper.itemId(st), AhSniper.plain(st.getHoverName()).trim(), st.getCount(), Listing.loreLines(st));
    }

    /** Auswertung nur anhand der Lore-Zeilen (st darf null sein, z. B. im Test). */
    public static void observe(ItemStack st, String id, String name, int count, List<String> lore) {
        String creator = null;
        boolean isAuction = false;
        for (int i = 0; i < lore.size(); i++) {
            String l = lore.get(i);
            if (l.toLowerCase(Locale.ROOT).contains("ersteller der auktion")) {
                isAuction = true;
                for (int j = i + 1; j < lore.size(); j++) if (!lore.get(j).isBlank()) { creator = lore.get(j).trim(); break; }
            }
            if (l.toLowerCase(Locale.ROOT).contains("gebotslimit") || l.toLowerCase(Locale.ROOT).contains("verbleibende zeit")) isAuction = true;
        }
        if (!isAuction) return;

        // Schlüssel: Item + eigener Lore (bis zur Trennlinie) + Ersteller – bleibt gleich, wenn sich der Status ändert
        StringBuilder k = new StringBuilder(id).append('|').append(name).append('|').append(count);
        for (String l : lore) { if (SEPARATOR.matcher(l).find()) break; k.append('|').append(l); }
        k.append('|').append(creator);
        String key = k.toString();

        Bid b = bids.get(key);
        Status before = b == null ? null : b.status;
        if (b == null) b = new Bid(key, st, id, name, count, creator);

        String all = String.join(" | ", lore).toLowerCase(Locale.ROOT);
        var m = ENDED.matcher(String.join(" ", lore));
        boolean ended = m.find();
        b.endDate = ended ? m.group(1) : null;
        b.limit = Price.find(LIMIT, lore);
        b.sold = Price.find(Config.soldP(), lore);
        b.price = Price.find(CURRENT, lore);
        if (b.price == null) b.price = Price.skp(lore);
        b.remainingMs = Listing.remaining(lore);
        b.seenAt = System.currentTimeMillis();

        boolean won = all.contains("gewonnen"), outbid = all.contains("überboten") || all.contains("ueberboten");
        if (ended) b.status = won ? Status.WON : outbid ? Status.LOST : b.limit != null ? Status.LOST : Status.ENDED;
        else if (b.limit == null) b.status = Status.WATCHED;
        else b.status = outbid ? Status.OUTBID : Status.LEADING;

        bids.put(key, b);
        updatedAt = System.currentTimeMillis();
        version++;

        // Benachrichtigen, wenn sich bei einem laufenden Gebot etwas ändert
        if (before != null && before != b.status) {
            if (b.status == Status.OUTBID) {
                AhSniper.msg("§c§lÜBERBOTEN §f" + b.name + " §7– aktuelles Gebot §e" + (b.price != null ? Market.money(b.price) : "?")
                        + (b.limit != null ? " §7(dein Limit " + Market.money(b.limit) + ")" : ""));
                AhSniper.ding();
            } else if (b.status == Status.WON) {
                AhSniper.msg("§a§lGEWONNEN §f" + b.name + (b.sold != null ? " §7für §e" + Market.money(b.sold) : ""));
                AhSniper.ding();
            } else if (b.status == Status.LOST && before.running()) {
                AhSniper.msg("§7Auktion verloren: §f" + b.name + (b.sold != null ? " §7(ging für " + Market.money(b.sold) + " weg)" : ""));
            }
        }
    }

    public static List<Bid> list(Status filter, boolean runningOnly, boolean wonOnly, boolean lostOnly) {
        List<Bid> out = new ArrayList<>();
        for (Bid b : bids.values()) {
            if (runningOnly && !b.status.running()) continue;
            if (wonOnly && b.status != Status.WON) continue;
            if (lostOnly && b.status != Status.LOST) continue;
            out.add(b);
        }
        out.sort(Comparator.comparing((Bid b) -> b.status.running() ? 0 : 1)
                .thenComparing(b -> b.status.running() ? (b.remainingNow() < 0 ? Long.MAX_VALUE : b.remainingNow()) : 0L)
                .thenComparing(b -> b.endDate == null ? "" : reverseDate(b.endDate), Comparator.reverseOrder()));
        return out;
    }

    /** "03.11.2026" -> "2026-11-03" zum Sortieren. */
    private static String reverseDate(String d) {
        String[] p = d.split("\\.");
        return p.length == 3 ? p[2] + "-" + (p[1].length() == 1 ? "0" + p[1] : p[1]) + "-" + (p[0].length() == 1 ? "0" + p[0] : p[0]) : d;
    }

    public static int count(Status s) {
        int n = 0;
        for (Bid b : bids.values()) if (b.status == s) n++;
        return n;
    }
}
