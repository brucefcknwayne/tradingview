package de.ahsniper;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;
import java.util.Map;

/** Befehle /sniper … (Alias /ahs). Werden abgefangen und NICHT an den Server geschickt. */
public final class Commands {
    private Commands() { }

    /** @return true, wenn der Befehl uns gehört. */
    public static boolean handle(String command) {
        String[] p = command.trim().split("\\s+");
        if (p.length == 0) return false;
        String root = p[0].toLowerCase();
        if (!root.equals("sniper") && !root.equals("ahs")) return false;
        String sub = p.length > 1 ? p[1].toLowerCase() : "hilfe";
        switch (sub) {
            case "an", "on" -> toggle(true);
            case "aus", "off" -> toggle(false);
            case "add", "hinzu", "+" -> add(p);
            case "del", "entfernen", "remove", "-" -> del(p);
            case "liste", "list", "l" -> liste();
            case "intervall" -> set("intervall", p.length > 2 ? p[2] : "");
            case "scan", "jetzt" -> scan();
            case "dump", "lernen" -> dump();
            case "set" -> {
                if (p.length < 4) { einstellungen(); break; }
                set(p[2], String.join(" ", Arrays.copyOfRange(p, 3, p.length)));
            }
            case "einstellungen", "config", "status" -> status();
            case "reload" -> { Config.load(); Watchlist.load(); AhSniper.msg("§aConfig und Watchlist neu geladen."); }
            default -> hilfe();
        }
        return true;
    }

    private static void hilfe() {
        AhSniper.chat("§6===== AH-Sniper =====");
        AhSniper.chat("§7Meldet Items, deren §fSofortkaufpreis (SKP)§7 ≤ deinem Zielpreis ist. Kauft nie automatisch.");
        AhSniper.chat("§e/sniper an§7 | §e/sniper aus §7– Hintergrund-Scan ein/aus");
        AhSniper.chat("§e/sniper add <preis> <id oder name> §7– z. B. §f/sniper add 1500 gold_ingot");
        AhSniper.chat("§e/sniper add <preis> hand §7– Item in deiner Hand (Signierung wird übernommen)");
        AhSniper.chat("§7Oder: im AH §fShift+Klick§7 auf ein Item → Preis eintippen. Signierte Items: nur gleicher Signierer.");
        AhSniper.chat("§e/sniper liste §7| §e/sniper del <nr> §7– Watchlist ansehen / löschen");
        AhSniper.chat("§e/sniper intervall <sek> §7– Scan-Abstand (min. " + Config.MIN_INTERVAL + ")");
        AhSniper.chat("§e/sniper scan §7– einmal sofort scannen (Test)");
        AhSniper.chat("§e/sniper dump §7– Lernmodus: AH öffnen, 1x weiterblättern, schließen");
        AhSniper.chat("§e/sniper status §7| §e/sniper set <name> <wert> §7| §e/sniper reload");
    }

    private static void toggle(boolean on) {
        Config.set("aktiv", on ? "an" : "aus", true);
        if (on) {
            AhSniper.msg("§aScan AN §7– alle " + Config.interval + " s, " + Watchlist.entries.size() + " Watchlist-Einträge.");
            if (Watchlist.entries.isEmpty()) AhSniper.msg("§eWatchlist ist leer – §f/sniper add …§e oder Shift+Klick im AH.");
        } else {
            Scanner.abort(null);
            AhSniper.msg("§cScan AUS.");
        }
    }

    private static void add(String[] p) {
        if (p.length < 4) { AhSniper.msg("§eSo: §f/sniper add <preis> <id oder name>§7 oder §f/sniper add <preis> hand"); return; }
        Double price = Price.parseNumber(p[2]);
        if (price == null || price <= 0) { AhSniper.msg("§cUngültiger Preis: " + p[2]); return; }
        String rest = String.join(" ", Arrays.copyOfRange(p, 3, p.length)).trim();
        Watchlist.Entry e;
        if (rest.equalsIgnoreCase("hand")) {
            var player = Minecraft.getInstance().player;
            ItemStack st = player == null ? ItemStack.EMPTY : player.getMainHandItem();
            if (st.isEmpty()) { AhSniper.msg("§cDu hast nichts in der Hand."); return; }
            String sig = Listing.signer(Listing.loreLines(st));
            e = st.getCustomName() != null
                    ? new Watchlist.Entry(false, AhSniper.plain(st.getHoverName()), price, sig)
                    : new Watchlist.Entry(true, AhSniper.itemId(st), price, sig);
        } else if (rest.toLowerCase().startsWith("name:")) {
            e = new Watchlist.Entry(false, rest.substring(5), price);
        } else if (rest.toLowerCase().startsWith("id:")) {
            e = new Watchlist.Entry(true, rest.substring(3), price);
        } else if (!rest.contains(" ") && rest.equals(rest.toLowerCase()) && rest.matches("[a-z0-9_:./-]+")) {
            e = new Watchlist.Entry(true, rest, price);   // sieht aus wie eine Item-ID
        } else {
            e = new Watchlist.Entry(false, rest, price);
        }
        boolean isNew = Watchlist.add(e);
        AhSniper.msg((isNew ? "§aHinzugefügt: " : "§aAktualisiert: ") + e.describe());
    }

    private static void del(String[] p) {
        int n;
        try { n = Integer.parseInt(p.length > 2 ? p[2] : ""); } catch (NumberFormatException ex) {
            AhSniper.msg("§eSo: §f/sniper del <nr>§7 (Nummer aus /sniper liste)"); return;
        }
        Watchlist.Entry e = Watchlist.remove(n - 1);
        AhSniper.msg(e == null ? "§cEintrag " + n + " gibt es nicht." : "§aEntfernt: " + e.describe());
    }

    private static void liste() {
        if (Watchlist.entries.isEmpty()) { AhSniper.msg("§7Watchlist ist leer."); return; }
        AhSniper.chat("§6===== Watchlist (" + Watchlist.entries.size() + ") =====");
        for (int i = 0; i < Watchlist.entries.size(); i++)
            AhSniper.chat("§7" + (i + 1) + ". " + Watchlist.entries.get(i).describe());
    }

    private static void scan() {
        if (Scanner.busy()) { AhSniper.msg("§7Scan läuft bereits."); return; }
        Scanner.requestManual();
    }

    private static void dump() {
        Dump.arm();
        AhSniper.msg("§aLernmodus aktiv. §fÖffne jetzt §e/" + Config.command + "§f ganz normal, klick einmal auf §e'nächste Seite'§f und schließ das AH.");
        AhSniper.msg("§7Dabei wird nichts gekauft – nur mitgeschrieben. Datei landet in .minecraft/ahsniper/");
    }

    private static void set(String key, String value) {
        String err = Config.set(key, value, true);
        if (err != null) AhSniper.msg("§c" + err);
        else AhSniper.msg("§a" + key + " = §f" + Config.values().getOrDefault(key.toLowerCase(), value));
    }

    private static void status() {
        AhSniper.chat("§6===== AH-Sniper Status =====");
        AhSniper.chat("§7Scan: " + (Config.active ? "§aAN" : "§cAUS") + "§7, Watchlist: §f" + Watchlist.entries.size() + "§7 Einträge");
        einstellungen();
    }

    private static void einstellungen() {
        for (Map.Entry<String, String> e : Config.values().entrySet())
            AhSniper.chat("§7" + e.getKey() + " = §f" + e.getValue());
        AhSniper.chat("§7Ändern: §e/sniper set <name> <wert>");
    }
}
