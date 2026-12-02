# AH-Sniper (Fabric, Minecraft 26.3 / LabyMod)

Scannt das Auktionshaus im Hintergrund, ohne dass das Menü sichtbar wird, und meldet Items aus der Watchlist,
deren **Sofortkaufpreis (SKP)** bei oder unter dem Zielpreis liegt. Der Auktions-/Gebotspreis wird ignoriert.
**Kauft nie automatisch.** Die Meldung ist eine lokale Chatzeile mit Level-up-Sound, rein clientseitig.

## Installation
`dist/ahsniper-1.2.1-26.3.jar` in den Mods-Ordner legen. Daten liegen in `.minecraft/ahsniper/`
(`config.txt`, `watchlist.txt`, `log.txt`, `dump-*.txt`).

## Bedienung
| Befehl | Wirkung |
|---|---|
| `/sniper an` / `/sniper aus` | Hintergrund-Scan ein/aus (Standard: aus) |
| `/sniper add 1500 gold_ingot` | Item-ID, SKP ≤ 1500 |
| `/sniper add 2k Goldbarren` | Anzeigename enthält „Goldbarren“ |
| `/sniper add 1500 hand` | Item in der Hand |
| **Shift+Klick im AH** | öffnet das Sniper-Fenster: Zielpreis eintippen, Enter. Der Klick geht nicht an den Server. Ist das Item signiert („Signiert von X“), muss das gesnipte Item vom **selben Spieler** signiert sein (Datum/Code egal, im Fenster abschaltbar) |
| `/sniper liste` / `/sniper del <nr>` | Watchlist |
| `/sniper intervall <sek>` | Scan-Abstand, mindestens 10 s, Standard 15 s |
| `/sniper scan` | einmal sofort scannen (Test) |
| `/sniper dump` | Lernmodus: AH öffnen, 1x weiterblättern, schließen → `dump-*.txt` |
| `/sniper status`, `/sniper set <name> <wert>`, `/sniper reload` | Einstellungen |

Einstellungen (`config.txt`): `befehl`, `titel` (Regex für den AH-Fenstertitel), `skp` (Regex für die SKP-Zeile,
Gruppe 1 = Zahl), `weiter` (Slot des „Nächste Seite“-Buttons oder `auto`), `weitername`, `seiten`, `shift`, `erinnern`.

## Signierte Items
Watchlist-Zeile `2000000|name|Blumen-Suffix|AbgegriefftHD` bedeutet: Der Name enthält „Blumen-Suffix“, SKP ≤ 2.000.000
**und** „Signiert von AbgegriefftHD“. Der Name muss exakt gleich sein, also keine Doppelgänger-Buchstaben und kein
anderer Spieler. Datum und Code werden ignoriert. Abgelehnte Angebote stehen in `log.txt`.

## Funktionsweise des Silent Scans
1. Alle *intervall* Sekunden wird `/ah` an den Server geschickt, aber nur, wenn gerade kein Menü/Chat offen ist.
2. `ClientPacketListener.handleOpenScreen` wird direkt vor `MenuScreens.create` abgefangen: Es wird kein Screen gezeigt,
   aber `player.containerMenu` gesetzt, damit SetContent/SetSlot die Slots füllen.
3. Nach kurzer Ruhe werden die Slots gelesen und der SKP aus dem Lore geparst.
4. Der „Nächste Seite“-Button wird geklickt (normaler Container-Klick), bis keine neue Seite mehr kommt oder *seiten* erreicht ist.
5. Danach wird ein Close-Paket gesendet, die Watchlist geprüft und gemeldet (dasselbe Angebot frühestens nach *erinnern* Minuten erneut).
6. Öffnet der Spieler während des Scans ein Menü, wird der Scan sofort sauber abgebrochen.

## Absturzschutz
Alle Mixin-Hooks haben eine exakte Signatur und `require = 0`. Fehlt ein Hook, startet das Spiel trotzdem.
Beim Start steht in `log.txt` (Zeile „Hooks: …“), welche Hooks aktiv sind. Fehlende Funktionen werden nach dem Betreten
einer Welt im Chat gemeldet. Ohne den Hook fürs unsichtbare Öffnen scannt die Mod nicht.

## Bauen
`./build.sh` braucht JDK 25, curl und python3. Es lädt den echten 26.3-Client und die Bibliotheken von Mojang
sowie Fabric Loader und Mixin. Ab 26.x ist Minecraft unverschleiert, daher wird ohne Stubs, Refmap und Remapping
direkt gegen die echten Klassen kompiliert.

Hinweis: Automatisches Abfragen des AH kann serverseitig als Botting gewertet werden. Das Intervall ruhig lassen.
