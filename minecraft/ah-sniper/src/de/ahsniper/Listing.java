package de.ahsniper;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/** Ein Item aus dem AH, wie es der Client sieht. */
public final class Listing {
    public final int page, slot, count;
    public final String id, name;
    public final List<String> lore;
    /** Sofortkaufpreis oder null. */
    public final Double price;

    public Listing(int page, int slot, ItemStack st) {
        this.page = page;
        this.slot = slot;
        this.count = st.getCount();
        this.id = AhSniper.itemId(st);
        this.name = AhSniper.plain(st.getHoverName());
        this.lore = loreLines(st);
        this.price = Price.skp(lore);
    }

    public static List<String> loreLines(ItemStack st) {
        List<String> out = new ArrayList<>();
        ItemLore lore = st.getComponents().get(DataComponents.LORE);
        if (lore != null) for (Component c : lore.lines()) out.add(AhSniper.plain(c));
        return out;
    }

    /** Schlüssel zum Wiedererkennen desselben Angebots (gegen Doppel-Meldungen). */
    public String key() {
        return id + "|" + name + "|" + count + "|" + price + "|" + String.join("/", lore).replaceAll("(?i)\\d+\\s*(sek|min|std|tag|s\\b|m\\b|h\\b|d\\b)\\w*", "");
    }
}
