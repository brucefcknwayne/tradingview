# AH-Sniper 3.2 (Fabric, Minecraft 26.3 / LabyMod)

Clientseitige Mod für das GrieferGames-Auktionshaus. **Kauft nie automatisch.**

- **Sniper:** scannt das AH im Hintergrund, ohne dass ein Menü sichtbar wird, und meldet Items von der Watchlist,
  deren **Sofortkaufpreis (SKP)** bei oder unter dem Zielpreis liegt. Die Meldung ist eine lokale Chatzeile mit Sound.
- **Preise:** liest auf Befehl die **Auktionshistorie** (echte Verkaufspreise) und alle AH-Seiten (aktuelle Angebote).
  Unter jedem Item-Tooltip (Inventar, Truhen, AH) stehen dann **AH-Richtwert** und **Ø verkauft**.
- **Better AH:** `/bah` (oder `/sniper ah`) zeigt alle Angebote des letzten kompletten Scans in einer Liste: scrollen,
  suchen, sortieren (Preis, Preis/Stk, endet bald, bester Deal, Name), „Nur Deals“ (≥ 10 % unter Richtwert), Restzeit,
  echter Item-Tooltip. **Klick auf ein Angebot:** Die Mod blättert im Hintergrund zur richtigen Seite und öffnet dort das
  echte AH und klickt das Item an, sodass die Auktion direkt offen ist (geht das nicht, ist das Item im AH golden markiert). Kaufen/Bieten tust du selbst. ★ setzt das Item auf die Watchlist.
- **Meine Gebote:** Tab im Menü. „Aktualisieren“ liest „Meine beobachteten Auktionen“ (beide Ansichten, der Schalter
  „Beendete anzeigen/ausblenden“ wird danach zurückgestellt). Status: läuft (führend/überboten), gewonnen, verloren,
  dazu Limit, aktuelles Gebot bzw. Verkaufspreis und Restzeit/Datum. Wirst du bei einem laufenden Gebot überboten
  oder gewinnst du, kommen Chatzeile und Sound. Wird auch mitgelesen, wenn du das Menü selbst öffnest.
- **Menü:** `/sniper` öffnet ein Menü mit den Tabs Watchlist, Treffer, Preise und Einstellungen.
- **Scan-Takt:** Das AH ist nach Ablaufzeit sortiert, neue Angebote können also auf jeder Seite stehen. Deshalb liest
  **jeder Scan alle Seiten**, standardmäßig alle 60 s (`intervall`). Tempo: ohne Extra-Pause, die nächste Seite wird
  geklickt, sobald die vorige da ist (etwa 0,2–0,4 s pro Seite, je nach Ping). `tempo` fügt bei Bedarf eine Pause hinzu.
  Optional: `seiten` = N liest nur die ersten N Seiten, dazu alle `vollscan` Minuten alles.

## Installation
`dist/ahsniper-3.2.0-26.3.jar` in den Mods-Ordner legen. Daten liegen in `.minecraft/ahsniper/`
(`config.txt`, `watchlist.txt`, `markt.txt`, `log.txt`, `dump-*.txt`).

## Bedienung
| Was | Wie |
|---|---|
| Menü | `/sniper` |
| Item auf die Watchlist | im AH **Shift+Klick** aufs Item → Zielpreis → Enter (der Klick geht nicht an den Server) |
| Scan an/aus | Menü oben rechts oder `/sniper an` / `/sniper aus` |
| Historie lesen (Ø verkauft) | Menü → Preise → „Historie lesen“ oder `/sniper historie` (z. B. 1× am Tag) |
| Markt lesen (Richtwert) | Menü → Preise → „Markt lesen“ oder `/sniper markt` |
| Preis eines Items | Maus drüber (Tooltip) oder `/sniper preis [name]` |
| Weitere Befehle | `/sniper add <preis> <id/name/hand>`, `/sniper liste`, `/sniper del <nr>`, `/sniper scan`, `/sniper dump`, `/sniper set <name> <wert>`, `/sniper hilfe` |

**Günstigstes Angebot** = billigster Sofortkaufpreis aus dem letzten Scan aller Seiten (also wirklich gerade im AH).
**Richtwert** = Median der Sofortkauf-Angebote der letzten 24 h (pro Stück, im Tooltip × Stackgröße).
**Ø verkauft** = Durchschnitt der Verkäufe aus der Auktionshistorie der letzten 30 Tage.

## Signierte Items
Wird ein signiertes Item („Signiert von X“) per Shift+Klick hinzugefügt, muss das gesnipte Item vom **selben Spieler**
signiert sein. Datum und Code werden nicht verglichen. Auch die Preise werden pro Signierer getrennt geführt.

## Schutz vor „InvProtection – Du hast noch ein Menü geöffnet“
Während eines unsichtbaren Scans ist das AH auf dem Server offen. Sobald du etwas mit Items machst (Hotbar scrollen,
benutzen, abbauen, schlagen, droppen …), schließt die Mod das unsichtbare AH **vor** deiner Aktion. Ein automatischer
Scan startet erst, wenn du ein paar Sekunden nichts benutzt hast.

## Funktionsweise des Silent Scans
1. Der AH-Befehl wird gesendet.
2. `handleOpenScreen` wird abgefangen: Es wird kein Screen geöffnet, aber `player.containerMenu` gesetzt.
3. Nach SetContent/SetSlot werden die Slots gelesen, der SKP aus dem Lore geparst und „Nächste Seite“ geklickt.
4. Bei `historie` wird zusätzlich der Historie-Button (unten links, per Name erkannt) geklickt und die Historie durchgeblättert.
5. Am Ende wird ein Close-Paket gesendet.

## Absturzschutz
Alle Mixin-Hooks haben eine exakte Signatur und `require = 0`. In `log.txt` steht beim Start eine Zeile „Hooks: …“.
Fehlende Funktionen werden im Chat gemeldet. Ohne den Hook fürs unsichtbare Öffnen scannt die Mod nicht.

## Bauen
`./build.sh` braucht JDK 25, curl und python3. Es kompiliert direkt gegen den echten 26.3-Client
(ab 26.x unverschleiert: keine Stubs, kein Refmap).

Hinweis: Automatisches Abfragen des AH kann serverseitig als Botting gewertet werden. Das Intervall ruhig lassen.
