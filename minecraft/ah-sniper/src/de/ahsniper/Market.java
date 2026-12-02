package de.ahsniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lokale Preisdatenbank (ahsniper/markt.txt).
 *  - Angebote: jedes gesehene AH-Angebot mit SKP  -> Richtwert = Median der aktuellen Angebote
 *  - Verkäufe: Einträge aus der Auktionshistorie  -> Durchschnitt = Ø der Verkäufe der letzten 30 Tage
 * Alle Preise werden pro Stück gespeichert, im Tooltip mal Stackgröße angezeigt.
 */
public final class Market {
    private Market() { }

    static final long HOUR = 3_600_000L, DAY = 24 * HOUR;
    /** Angebote, die so frisch sind, zählen für den Richtwert. */
    static final long OFFER_FRESH = DAY;
    static final long OFFER_KEEP = 7 * DAY;
    static final long SALE_WINDOW = 30 * DAY;
    static final long SALE_KEEP = 90 * DAY;

    static final class Offer {
        final String key, item; final double perPiece; long last;
        Offer(String key, String item, double perPiece, long last) { this.key = key; this.item = item; this.perPiece = perPiece; this.last = last; }
    }
    static final class Sale {
        final String key, item; final double perPiece; final int count; final long time;
        Sale(String key, String item, double perPiece, int count, long time) { this.key = key; this.item = item; this.perPiece = perPiece; this.count = count; this.time = time; }
    }
    public static final class Stats {
        public Double guide; public int offers; public boolean guideOld;
        /** Günstigstes Angebot (pro Stück). cheapestNow = aus dem letzten kompletten Scan, also sicher noch im AH. */
        public Double cheapest; public boolean cheapestNow;
        public Double avg; public int sales; public Double min, max;
        public final List<Sale> recent = new ArrayList<>();
    }

    private static final Map<String, Offer> offers = new HashMap<>();
    private static final Map<String, Sale> sales = new HashMap<>();
    private static final Map<String, Stats> cache = new HashMap<>();
    private static boolean dirty;
    private static int lastSaveTick;

    // ------------------------------------------------------------------ Erfassen

    /** AH-Angebot gesehen (Scan oder manuelles Stöbern). */
    public static void observeOffer(Listing l) {
        if (l.price == null || l.price <= 0 || l.count <= 0) return;
        long now = System.currentTimeMillis();
        Offer o = offers.get(l.key());
        if (o != null) o.last = now;
        else offers.put(l.key(), new Offer(l.key(), l.itemKey, l.price / l.count, now));
        changed();
    }

    /** Eintrag aus der Auktionshistorie gesehen. @return true = neu erfasst */
    public static boolean observeSale(ItemStack st) {
        List<String> lore = Listing.loreLines(st);
        Double price = Price.sold(lore);
        if (price == null || price <= 0) return false;
        String id = AhSniper.itemId(st), name = AhSniper.plain(st.getHoverName());
        String item = Listing.itemKey(id, name, Listing.signer(lore));
        StringBuilder k = new StringBuilder(id).append('|').append(name).append('|').append(st.getCount());
        for (String line : lore) k.append('|').append(line.replaceAll("(?i)\\d+\\s*(sek|min|std|stunde|tag|woche|monat)\\w*", ""));
        String key = k.toString();
        if (sales.containsKey(key)) return false;
        sales.put(key, new Sale(key, item, price / st.getCount(), st.getCount(), saleTime(lore)));
        changed();
        return true;
    }

    private static final Pattern DATE = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})(?:\\D{1,4}(\\d{1,2}):(\\d{2}))?");

    /** Datum des Verkaufs aus dem Lore (nicht aus der Signier-Zeile), sonst jetzt. */
    private static long saleTime(List<String> lore) {
        long best = -1;
        for (String line : lore) {
            if (line.toLowerCase(Locale.ROOT).contains("signiert")) continue;
            Matcher m = DATE.matcher(line);
            while (m.find()) {
                try {
                    LocalDateTime t = LocalDateTime.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)),
                            m.group(4) != null ? Integer.parseInt(m.group(4)) : 12, m.group(5) != null ? Integer.parseInt(m.group(5)) : 0);
                    best = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                } catch (Exception ignored) { }
            }
        }
        long now = System.currentTimeMillis();
        return best > 0 && best <= now + DAY ? best : now;
    }

    /** Start des letzten Scans, der ALLE AH-Seiten gelesen hat – was dort gesehen wurde, ist aktuell im AH. */
    private static long lastCompleteScanStart;

    public static void completeScan(long startMs) { lastCompleteScanStart = startMs; cache.clear(); }

    private static void changed() { cache.clear(); allItemsCache = null; dirty = true; }

    // ------------------------------------------------------------------ Manuelles Stöbern

    private static boolean pending;
    private static int lastUpdate;

    /** Container-Update: wenn gerade AH oder Historie (sichtbar) offen ist, nach kurzer Ruhe mitschreiben. */
    public static void onContainerUpdate(int id) {
        if (id == 0 || Scanner.busy()) return;
        pending = true;
        lastUpdate = AhSniper.ticks;
    }

    static void tick() {
        if (pending && AhSniper.ticks - lastUpdate >= 10) {
            pending = false;
            try { readOpenScreen(); } catch (Throwable t) { AhSniper.log("Markt: Lesen fehlgeschlagen", t); }
        }
        if (dirty && AhSniper.ticks - lastSaveTick > 600) save(); // höchstens alle 30 s speichern
    }

    private static void readOpenScreen() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        Screen s = mc.gui.screen();
        if (p == null || !(s instanceof AbstractContainerScreen<?>)) return;
        String title = AhSniper.plain(s.getTitle());
        if (title.toLowerCase(Locale.ROOT).contains("beobachtet")) {      // "Meine beobachteten Auktionen" -> Gebote
            for (Slot slot : Scanner.topSlots(p.containerMenu, p)) if (slot.hasItem()) Bids.observe(slot.getItem());
            return;
        }
        boolean history = Config.isHistoryTitle(title);
        if (!history && !Config.isAhTitle(title)) return;
        for (Slot slot : Scanner.topSlots(p.containerMenu, p)) {
            if (!slot.hasItem()) continue;
            if (history) observeSale(slot.getItem());
            else observeOffer(new Listing(0, slot.index, slot.getItem()));
        }
    }

    // ------------------------------------------------------------------ Auswerten

    public static Stats stats(String item) {
        Stats c = cache.get(item);
        if (c != null) return c;
        Stats st = compute(k -> k.equals(item));
        cache.put(item, st);
        return st;
    }

    /** Preise passend zu einem Watchlist-Eintrag (ID- oder Namens-Suche, ggf. Signierer). */
    public static Stats statsFor(Watchlist.Entry e) {
        String ck = "E|" + e.byId + "|" + e.value + "|" + e.signer;
        Stats c = cache.get(ck);
        if (c != null) return c;
        String v = e.value.toLowerCase(Locale.ROOT);
        Stats st = compute(k -> {
            String[] p = k.split("\\|");
            if (e.byId ? !p[0].equalsIgnoreCase(e.value) : (p.length < 2 || !p[1].toLowerCase(Locale.ROOT).contains(v))) return false;
            return e.signer == null || k.endsWith("|sig:" + e.signer);
        });
        cache.put(ck, st);
        return st;
    }

    private static List<String> allItemsCache;

    /** Alle bekannten Items, die mit den meisten Daten zuerst. */
    public static List<String> allItems() {
        if (allItemsCache != null) return allItemsCache;
        Map<String, Integer> score = new HashMap<>();
        for (Offer o : offers.values()) score.merge(o.item, 1, Integer::sum);
        for (Sale s : sales.values()) score.merge(s.item, 3, Integer::sum);
        List<String> l = new ArrayList<>(score.keySet());
        l.sort(Comparator.comparing((String k) -> -score.get(k)).thenComparing(k -> k));
        allItemsCache = l;
        return l;
    }

    private static Stats compute(java.util.function.Predicate<String> match) {
        Stats st = new Stats();
        long now = System.currentTimeMillis();
        List<Double> fresh = new ArrayList<>(), old = new ArrayList<>(), current = new ArrayList<>();
        boolean haveComplete = lastCompleteScanStart > 0 && now - lastCompleteScanStart < 2 * HOUR;
        for (Offer o : offers.values()) {
            if (!match.test(o.item)) continue;
            if (now - o.last <= OFFER_FRESH) fresh.add(o.perPiece); else old.add(o.perPiece);
            if (haveComplete && o.last >= lastCompleteScanStart) current.add(o.perPiece);
        }
        if (!current.isEmpty()) { st.cheapest = Collections.min(current); st.cheapestNow = true; }
        else if (!haveComplete && !fresh.isEmpty()) st.cheapest = Collections.min(fresh);
        if (!fresh.isEmpty()) { st.guide = median(fresh); st.offers = fresh.size(); }
        else if (!old.isEmpty()) { st.guide = median(old); st.offers = old.size(); st.guideOld = true; }

        List<Sale> ss = new ArrayList<>();
        for (Sale s : sales.values()) if (match.test(s.item) && now - s.time <= SALE_WINDOW) ss.add(s);
        if (ss.size() >= 3) {
            // Ausreißer (z. B. für 1$ "verkauft") raus: nur Verkäufe zwischen 1/10 und 10x des Medians zählen
            List<Double> pp = new ArrayList<>();
            for (Sale x : ss) pp.add(x.perPiece);
            double med = median(pp);
            ss.removeIf(x -> x.perPiece < med / 10 || x.perPiece > med * 10);
        }
        if (!ss.isEmpty()) {
            double sum = 0, mn = Double.MAX_VALUE, mx = 0;
            for (Sale s : ss) { sum += s.perPiece; mn = Math.min(mn, s.perPiece); mx = Math.max(mx, s.perPiece); }
            st.avg = sum / ss.size(); st.sales = ss.size(); st.min = mn; st.max = mx;
            ss.sort(Comparator.comparingLong((Sale s) -> s.time).reversed());
            st.recent.addAll(ss.subList(0, Math.min(5, ss.size())));
        }
        return st;
    }

    private static double median(List<Double> l) {
        Collections.sort(l);
        int n = l.size();
        return n % 2 == 1 ? l.get(n / 2) : (l.get(n / 2 - 1) + l.get(n / 2)) / 2.0;
    }

    /** Item-Schlüssel, deren Name den Text enthält (für /sniper preis <name>). */
    public static List<String> findItems(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        Set<String> out = new TreeSet<>();
        for (Offer o : offers.values()) if (o.item.toLowerCase(Locale.ROOT).contains(t)) out.add(o.item);
        for (Sale s : sales.values()) if (s.item.toLowerCase(Locale.ROOT).contains(t)) out.add(s.item);
        return new ArrayList<>(out);
    }

    public static int offerCount() { return offers.size(); }
    public static int saleCount() { return sales.size(); }

    // ------------------------------------------------------------------ Datei

    private static Path file() { return AhSniper.dir.resolve("markt.txt"); }

    private static String clean(String s) { return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '); }

    public static void load() {
        offers.clear(); sales.clear(); cache.clear(); allItemsCache = null;
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            long now = System.currentTimeMillis();
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                String[] p = line.split("\t");
                try {
                    if (p[0].equals("O") && p.length >= 5) {
                        long last = Long.parseLong(p[4]);
                        if (now - last <= OFFER_KEEP) offers.put(p[1], new Offer(p[1], p[2], Double.parseDouble(p[3]), last));
                    } else if (p[0].equals("S") && p.length >= 6) {
                        if (p[1].toLowerCase(Locale.ROOT).contains("nicht verkauft")) continue;   // alter Fehler: Datum als Preis
                        long time = Long.parseLong(p[5]);
                        if (now - time <= SALE_KEEP) sales.put(p[1], new Sale(p[1], p[2], Double.parseDouble(p[3]), Integer.parseInt(p[4]), time));
                    }
                } catch (Exception ignored) { }
            }
        } catch (Exception e) { AhSniper.log("Markt laden fehlgeschlagen", e); }
        AhSniper.log("Markt geladen: " + offers.size() + " Angebote, " + sales.size() + " Verkäufe");
    }

    public static void save() {
        dirty = false;
        lastSaveTick = AhSniper.ticks;
        try {
            StringBuilder sb = new StringBuilder("# AH-Sniper Preisdatenbank. O=Angebot (key, item, preis/stk, zuletzt gesehen), S=Verkauf (key, item, preis/stk, anzahl, zeit)\n");
            for (Offer o : offers.values()) sb.append("O\t").append(clean(o.key)).append('\t').append(clean(o.item)).append('\t').append(o.perPiece).append('\t').append(o.last).append('\n');
            for (Sale s : sales.values()) sb.append("S\t").append(clean(s.key)).append('\t').append(clean(s.item)).append('\t').append(s.perPiece).append('\t').append(s.count).append('\t').append(s.time).append('\n');
            Files.writeString(file(), sb, StandardCharsets.UTF_8);
        } catch (Exception e) { AhSniper.log("Markt speichern fehlgeschlagen", e); }
    }

    // ------------------------------------------------------------------ Tooltip

    /** Zusatzzeilen für den Tooltip (leer = keine Daten). */
    public static List<String> tooltip(ItemStack st) {
        List<String> out = new ArrayList<>();
        if (!Config.tooltip || st.isEmpty()) return out;
        Stats s = stats(Listing.itemKey(st));
        int n = st.getCount();
        if (s.cheapest != null) out.add("§6Günstigstes Angebot: §e" + money(s.cheapest * n) + (n > 1 ? " §7(" + money(s.cheapest) + "/Stk)" : "")
                + (s.cheapestNow ? "" : " §8(letzte 24 h)"));
        if (s.guide != null) out.add("§6AH-Richtwert: §e" + money(s.guide * n) + (n > 1 ? " §7(" + money(s.guide) + "/Stk)" : "")
                + " §8" + s.offers + " Angebot" + (s.offers == 1 ? "" : "e") + (s.guideOld ? ", älter" : ""));
        if (s.avg != null) out.add("§6Ø verkauft: §e" + money(s.avg * n) + (n > 1 ? " §7(" + money(s.avg) + "/Stk)" : "")
                + " §8" + s.sales + "× in 30 Tagen");
        return out;
    }

    public static String money(double v) {
        if (v >= 100) v = Math.rint(v);
        return AhSniper.fmt(v) + "$";
    }

    /** Kurzform fürs Menü: 1,25 Mio / 850k / 12.500 */
    public static String shortMoney(double v) {
        if (v >= 1e9) return String.format(Locale.GERMANY, "%.2f Mrd", v / 1e9);
        if (v >= 1e6) return String.format(Locale.GERMANY, "%.2f Mio", v / 1e6);
        if (v >= 1e5) return String.format(Locale.GERMANY, "%.0fk", v / 1e3);
        return money(v).replace("$", "");
    }

    public static String date(long t) {
        return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(t), ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM. HH:mm"));
    }
}
