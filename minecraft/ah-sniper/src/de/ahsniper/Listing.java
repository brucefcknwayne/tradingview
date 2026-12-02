package de.ahsniper;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ein Item aus dem AH, wie es der Client sieht. */
public final class Listing {
    public final int page, slot, count;
    public final String id, name;
    public final List<String> lore;
    /** Sofortkaufpreis oder null. */
    public final Double price;
    /** Spielername aus "Signiert von <Name> am …" oder null. */
    public final String signer;
    /** Schlüssel für die Preisdatenbank: Item-ID + Name (+ Signierer). */
    public final String itemKey;
    /** Restlaufzeit laut Lore in ms, -1 = unbekannt. */
    public final long remainingMs;
    /** Aktuelles Gebot (nur Anzeige) oder null. */
    public final Double bid;
    /** Kopie des Items (Icon + Tooltip in der AH-Ansicht). */
    public final ItemStack stack;
    /** Wann gesehen (für die Restzeit). */
    public final long seenAt;

    private static final Pattern BID = Pattern.compile("(?i)aktuelles\\s+gebot\\s*:?\\D{0,15}?(\\d[\\d.,]*(?:\\s*(?:mrd|mio|tsd|k|m)(?![a-z]))?)");
    private static final Pattern IS_AUCTION = Pattern.compile("(?i)(aktuelles\\s+gebot|sofort\\s*kauf|verbleibende\\s+zeit)");

    private static final Pattern TIME_PART = Pattern.compile("(?i)(\\d+)\\s*(tag|tage|std|stunde|stunden|min|minute|minuten|sek|sekunde|sekunden)\\b");
    private static final Pattern TIME_LABEL = Pattern.compile("(?i)(verbleib|restzeit|endet|l(ä|ae)uft ab)");

    private static final Pattern SIGNED = Pattern.compile("(?i)signiert\\s+von\\s+([A-Za-z0-9_]+)");
    /** Ab dieser Zeile beginnt der AH-Teil (Gebot, Sofortkauf, Restzeit) – davor steht das eigentliche Item. */
    private static final Pattern AH_PART = Pattern.compile("(?i)(gebot|sofort\\s*kauf|verbleibende\\s+zeit|klicke,\\s+um)");

    public Listing(int page, int slot, ItemStack st) {
        this.page = page;
        this.slot = slot;
        this.count = st.getCount();
        this.id = AhSniper.itemId(st);
        this.name = AhSniper.plain(st.getHoverName()).trim();
        this.lore = loreLines(st);
        this.price = Price.skp(lore);
        this.signer = signer(lore);
        this.itemKey = itemKey(id, name, signer);
        this.remainingMs = remaining(lore);
        this.bid = Price.find(BID, lore);
        this.stack = st.copy();
        this.seenAt = System.currentTimeMillis();
    }

    /** Ist das ein Auktions-Angebot (und kein Button / Glas)? */
    public boolean isAuction() {
        for (String l : lore) if (IS_AUCTION.matcher(l).find()) return true;
        return false;
    }

    /** Eindeutige Kennung eines Angebots über Seiten hinweg: Item + eigener Lore (inkl. Signatur-Code) + SKP. */
    public String identity() {
        StringBuilder sb = new StringBuilder(id).append('|').append(name).append('|').append(count).append('|').append(price);
        for (String line : lore) {
            if (AH_PART.matcher(line).find()) break;
            sb.append('|').append(line);
        }
        return sb.toString();
    }

    /** Restzeit jetzt (ms), -1 = unbekannt. */
    public long remainingNow() {
        return remainingMs < 0 ? -1 : Math.max(0, remainingMs - (System.currentTimeMillis() - seenAt));
    }

    public static String itemKey(String id, String name, String signer) {
        // "|" im Item-Namen (z. B. "| ALU-SICHERUNG") würde die Trennung im Schlüssel stören
        return id + "|" + name.replace('|', '¦').trim() + (signer != null ? "|sig:" + signer : "");
    }

    public static String itemKey(ItemStack st) {
        return itemKey(AhSniper.itemId(st), AhSniper.plain(st.getHoverName()), signer(loreLines(st)));
    }

    /** "Verbleibende Zeit: 3 Stunden, 4 Minuten" -> ms. Sucht nur ab der Zeit-Überschrift. */
    public static long remaining(List<String> lore) {
        int start = -1;
        for (int i = 0; i < lore.size(); i++) if (TIME_LABEL.matcher(lore.get(i)).find()) { start = i; break; }
        if (start < 0) return -1;
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < Math.min(lore.size(), start + 3); i++) sb.append(lore.get(i)).append(' ');
        Matcher m = TIME_PART.matcher(sb);
        long ms = 0; boolean any = false;
        while (m.find()) {
            long n = Long.parseLong(m.group(1));
            String u = m.group(2).toLowerCase();
            if (u.startsWith("tag")) ms += n * 86_400_000L;
            else if (u.startsWith("st")) ms += n * 3_600_000L;
            else if (u.startsWith("min")) ms += n * 60_000L;
            else ms += n * 1000L;
            any = true;
        }
        return any ? ms : -1;
    }

    /** Signierer aus den Lore-Zeilen (nur der Name, ohne Datum/Code), sonst null. */
    public static String signer(List<String> lore) {
        for (String line : lore) {
            Matcher m = SIGNED.matcher(line);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    public static List<String> loreLines(ItemStack st) {
        List<String> out = new ArrayList<>();
        ItemLore lore = st.getComponents().get(DataComponents.LORE);
        if (lore != null) for (Component c : lore.lines()) out.add(AhSniper.plain(c));
        return out;
    }

    /** Schlüssel zum Wiedererkennen desselben Angebots (gegen Doppel-Meldungen): nur das Item selbst,
     *  ohne den AH-Teil – Gebot und Restzeit ändern sich ständig. Der Signatur-Code macht ein Item eindeutig. */
    public String key() {
        StringBuilder sb = new StringBuilder(id).append('|').append(name).append('|').append(count).append('|').append(price);
        for (String line : lore) {
            if (AH_PART.matcher(line).find()) break;
            sb.append('|').append(line);
        }
        return sb.toString();
    }
}
