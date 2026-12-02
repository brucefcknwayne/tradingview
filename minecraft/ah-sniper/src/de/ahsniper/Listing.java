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

    private static final Pattern SIGNED = Pattern.compile("(?i)signiert\\s+von\\s+([A-Za-z0-9_]+)");
    /** Ab dieser Zeile beginnt der AH-Teil (Gebot, Sofortkauf, Restzeit) – davor steht das eigentliche Item. */
    private static final Pattern AH_PART = Pattern.compile("(?i)(gebot|sofort\\s*kauf|verbleibende\\s+zeit|klicke,\\s+um)");

    public Listing(int page, int slot, ItemStack st) {
        this.page = page;
        this.slot = slot;
        this.count = st.getCount();
        this.id = AhSniper.itemId(st);
        this.name = AhSniper.plain(st.getHoverName());
        this.lore = loreLines(st);
        this.price = Price.skp(lore);
        this.signer = signer(lore);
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
