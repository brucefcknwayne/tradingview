#!/usr/bin/env python3
"""
Minecraft Name Sniper (eigener Account, nur Python-Standardbibliothek)

Ablauf:
  1. Token pruefen, Namensaenderung erlaubt?, Name verfuegbar?
  2. Uhr gegen den Mojang-Server pruefen, Latenz messen
  3. Kurz vor dem Drop Verbindungen vorwaermen
  4. Zur Drop-Zeit N Anfragen im Abstand von X ms senden, Stopp bei Erfolg

Beispiele:
  python sniper.py --name Kurdo --time "2026-12-05 18:30:00"
  python sniper.py --name Kurdo --time 18:30:00 --requests 3 --spacing 30
  python sniper.py --name Kurdo --time "2026-12-05T17:30:00Z"      (UTC)
  python sniper.py --name Kurdo --time 1796491800                  (Unix-Zeit)
  python sniper.py --name Kurdo --time 18:30:00 --create           (Account ohne Profil/Namen)

  Zeitfenster (Drop-Zeit unbekannt, z.B. irgendwann zwischen 15:00 und 17:30):
  python sniper.py --name Kurdo --from 15:00 --until 17:30
  -> prueft jede Sekunde, ob der Name frei ist, und beantragt ihn sofort.
     Bei Rate-Limit (429) wird automatisch kurz langsamer gemacht.

Token: Umgebungsvariable MC_TOKEN, --token-file datei.txt, oder Eingabe beim Start.
Token holen: auf minecraft.net einloggen -> Entwicklertools (F12) -> Konsole/Netzwerk ->
Bearer-Token einer Anfrage an api.minecraftservices.com kopieren. Gilt ca. 24 h.
"""

import argparse
import datetime as dt
import email.utils
import getpass
import http.client
import json
import os
import re
import ssl
import statistics
import sys
import threading
import time

HOST = "api.minecraftservices.com"
NAME_RE = re.compile(r"^[A-Za-z0-9_]{3,16}$")
CTX = ssl.create_default_context()


# ----------------------------------------------------------------- Hilfen
def log(msg):
    now = dt.datetime.now().strftime("%H:%M:%S.%f")[:-3]
    print(f"[{now}] {msg}", flush=True)


def api(method, path, token=None, body=None, timeout=10):
    conn = http.client.HTTPSConnection(HOST, timeout=timeout, context=CTX)
    headers = {"Accept": "application/json", "User-Agent": "name-sniper/1.0"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = None
    if body is not None:
        data = json.dumps(body)
        headers["Content-Type"] = "application/json"
    try:
        conn.request(method, path, body=data, headers=headers)
        r = conn.getresponse()
        raw = r.read()
        try:
            js = json.loads(raw) if raw else {}
        except ValueError:
            js = {"raw": raw[:200].decode(errors="replace")}
        return r.status, js, r.getheader("Date")
    finally:
        conn.close()


def parse_time(s, force_utc=False, rollover=True):
    s = s.strip()
    if re.fullmatch(r"\d{9,11}(\.\d+)?", s):
        return float(s)
    tz = dt.timezone.utc if force_utc else None
    if re.fullmatch(r"\d{1,2}:\d{2}(:\d{2}(\.\d+)?)?", s):
        parts = s.split(":")
        h, m = int(parts[0]), int(parts[1])
        sec = float(parts[2]) if len(parts) > 2 else 0.0
        now = dt.datetime.now(tz)
        t = now.replace(hour=h, minute=m, second=int(sec),
                        microsecond=int(round((sec % 1) * 1e6)))
        if rollover and t <= now:
            t += dt.timedelta(days=1)
        return t.timestamp()
    s2 = s.replace("Z", "+00:00")
    try:
        t = dt.datetime.fromisoformat(s2)
    except ValueError:
        sys.exit(f"Zeitformat nicht erkannt: {s!r}  (z.B. \"2026-12-05 18:30:00\" oder 18:30:00)")
    if t.tzinfo is None and force_utc:
        t = t.replace(tzinfo=dt.timezone.utc)
    return t.timestamp()


def load_token(args):
    if args.token_file:
        with open(args.token_file, encoding="utf-8") as f:
            tok = f.read().strip()
    else:
        tok = os.environ.get("MC_TOKEN", "").strip()
    if not tok:
        tok = getpass.getpass("Bearer-Token (wird nicht angezeigt): ").strip()
    if tok.lower().startswith("bearer "):
        tok = tok[7:].strip()
    if not tok:
        sys.exit("Kein Token angegeben.")
    return tok


# ----------------------------------------------------------- Vorpruefung
def precheck(token, name, create):
    st, js, _ = api("GET", "/minecraft/profile", token)
    if st == 401:
        sys.exit("Token ungueltig oder abgelaufen (401). Neuen Token holen.")
    if st == 200:
        log(f"Eingeloggt als: {js.get('name')}  (UUID {js.get('id')})")
        if create:
            log("Hinweis: Account hat schon ein Profil -> --create wird ignoriert, nutze Namensaenderung.")
            create = False
    elif st == 404:
        log("Account hat noch kein Minecraft-Profil.")
        if not create:
            log("-> schalte automatisch auf Profil-Erstellung (--create) um.")
            create = True
    else:
        log(f"Profilabfrage: HTTP {st} {js}")

    if not create:
        st, js, _ = api("GET", "/minecraft/profile/namechange", token)
        if st == 200:
            allowed = js.get("nameChangeAllowed")
            log(f"Namensaenderung erlaubt: {allowed}  (letzte Aenderung: {js.get('changedAt', '-')})")
            if allowed is False:
                log("ACHTUNG: Cooldown aktiv (30 Tage). Der Snipe wird so nicht klappen.")
        else:
            log(f"Namechange-Abfrage: HTTP {st} {js}")

    st, js, _ = api("GET", f"/minecraft/profile/name/{name}/available", token)
    if st == 200:
        log(f"Status von '{name}' jetzt: {js.get('status')}")
    else:
        log(f"Verfuegbarkeits-Abfrage: HTTP {st} {js}")
    return create


def clock_and_latency(token, samples=5):
    rtts, offsets = [], []
    for _ in range(samples):
        t0 = time.time()
        _, _, date_hdr = api("GET", "/minecraft/profile", token)
        t1 = time.time()
        rtts.append((t1 - t0) * 1000)
        if date_hdr:
            srv = email.utils.parsedate_to_datetime(date_hdr).timestamp()
            offsets.append(srv - (t0 + t1) / 2)
        time.sleep(0.3)
    rtt = statistics.median(rtts)
    log(f"Latenz (komplette Anfrage inkl. TLS): Median {rtt:.0f} ms")
    if offsets:
        off = statistics.median(offsets)
        # Date-Header hat nur Sekunden-Genauigkeit -> Abweichung < 1 s ist normal
        if abs(off) > 1.5:
            log(f"ACHTUNG: Deine Uhr weicht ca. {off:+.1f} s vom Server ab! Windows-Zeit synchronisieren.")
        else:
            log("Uhr passt (Abweichung < ~1 s, genauer geht ueber den Date-Header nicht).")
    return rtt


def warm_rtt():
    """Reine Request-Zeit auf bereits offener Verbindung (ohne TLS-Handshake)."""
    conn = http.client.HTTPSConnection(HOST, timeout=10, context=CTX)
    conn.connect()
    vals = []
    for _ in range(4):
        t0 = time.time()
        conn.request("GET", "/minecraft/profile/name/Notch/available",
                     headers={"User-Agent": "name-sniper/1.0"})
        conn.getresponse().read()
        vals.append((time.time() - t0) * 1000)
        time.sleep(0.2)
    conn.close()
    v = statistics.median(vals)
    log(f"Latenz auf warmer Verbindung: Median {v:.0f} ms -> Einweg ca. {v/2:.0f} ms")
    return v


# ---------------------------------------------------------------- Snipe
class Result:
    def __init__(self):
        self.lock = threading.Lock()
        self.success = threading.Event()
        self.rows = []


def wait_until(ts):
    while True:
        d = ts - time.time()
        if d <= 0:
            return
        if d > 0.05:
            time.sleep(d - 0.04)
        # letzte ~40 ms aktiv warten fuer Genauigkeit


def shooter(idx, send_at, conn, token, name, create, res):
    if create:
        method, path = "POST", "/minecraft/profile"
        body = json.dumps({"profileName": name})
    else:
        method, path = "PUT", f"/minecraft/profile/name/{name}"
        body = None
    headers = {
        "Authorization": f"Bearer {token}",
        "Accept": "application/json",
        "User-Agent": "name-sniper/1.0",
    }
    if body:
        headers["Content-Type"] = "application/json"
    wait_until(send_at)
    if res.success.is_set():
        with res.lock:
            res.rows.append((idx, None, None, "uebersprungen (schon Erfolg)", 0))
        return
    t0 = time.time()
    try:
        conn.request(method, path, body=body, headers=headers)
        r = conn.getresponse()
        raw = r.read()
        status = r.status
        txt = raw[:200].decode(errors="replace")
    except Exception as e:  # noqa: BLE001
        status, txt = None, f"Fehler: {e}"
    finally:
        conn.close()
    with res.lock:
        res.rows.append((idx, t0, status, txt, (time.time() - t0) * 1000))
    if status == 200:
        res.success.set()


def explain(status, create):
    return {
        200: "ERFOLG - Name gehoert dir!",
        400: "ungueltiger Name / Anfrage" + (" (evtl. DUPLICATE)" if create else ""),
        401: "Token abgelaufen",
        403: "vergeben, noch nicht frei oder Cooldown",
        404: "Profil nicht gefunden",
        429: "Rate-Limit (zu viele Anfragen)",
        None: "keine Antwort",
    }.get(status, "")


# --------------------------------------------------------- Fenster-Modus
class Conn:
    """Eine offen gehaltene Verbindung (Keep-Alive), baut sich bei Fehlern neu auf."""

    def __init__(self):
        self.c = None

    def req(self, method, path, headers, body=None):
        for attempt in range(2):
            try:
                if self.c is None:
                    self.c = http.client.HTTPSConnection(HOST, timeout=8, context=CTX)
                    self.c.connect()
                self.c.request(method, path, body=body, headers=headers)
                r = self.c.getresponse()
                raw = r.read()
                if (r.getheader("Connection") or "").lower() == "close":
                    self.c.close()
                    self.c = None
                return r.status, raw, r.getheader("Retry-After")
            except Exception:  # noqa: BLE001
                try:
                    self.c.close()
                except Exception:  # noqa: BLE001
                    pass
                self.c = None
                if attempt == 1:
                    raise
        return None, b"", None


def window_mode(token, name, create, t_from, t_until, interval, burst, direct):
    hdr = {"Authorization": f"Bearer {token}", "Accept": "application/json",
           "User-Agent": "name-sniper/1.0"}
    if create:
        claim = ("POST", "/minecraft/profile", json.dumps({"profileName": name}))
        claim_hdr = dict(hdr, **{"Content-Type": "application/json"})
    else:
        claim = ("PUT", f"/minecraft/profile/name/{name}", None)
        claim_hdr = hdr
    check_path = f"/minecraft/profile/name/{name}/available"

    # bis zum Fensterstart warten
    while time.time() < t_from - 5:
        rest = t_from - time.time()
        log(f"Fenster startet in {int(rest // 3600)}h {int(rest % 3600 // 60)}m {int(rest % 60)}s ...")
        time.sleep(min(max(rest - 5, 0.5), 300 if rest > 600 else 30))

    poll = Conn()
    shots = [Conn() for _ in range(burst)]
    for c in shots + [poll]:          # vorwaermen
        c.c = http.client.HTTPSConnection(HOST, timeout=8, context=CTX)
        c.c.connect()
    while time.time() < t_from:
        time.sleep(0.05)

    log(f"Fenster offen. {'Direkt-Versuche' if direct else 'Pruefe Verfuegbarkeit'} alle {interval:.2f} s "
        f"bis {dt.datetime.fromtimestamp(t_until).strftime('%H:%M:%S')}.")

    def fire():
        """Mehrere Claim-Anfragen gleichzeitig ueber vorgewaermte Verbindungen."""
        out = []

        def one(c):
            try:
                st, raw, _ = c.req(claim[0], claim[1], claim_hdr, claim[2])
                out.append((st, raw[:150].decode(errors="replace")))
            except Exception as e:  # noqa: BLE001
                out.append((None, str(e)))
        ths = [threading.Thread(target=one, args=(c,)) for c in shots]
        for t in ths:
            t.start()
        for t in ths:
            t.join()
        return out

    cur = interval
    n_checks, last_status, last_info = 0, None, time.time()
    while time.time() < t_until:
        t0 = time.time()
        try:
            if direct:
                results = fire()
                st_list = [r[0] for r in results]
                n_checks += 1
                if 200 in st_list:
                    log(f"*** GESCHAFFT: '{name}' gehoert jetzt dir! *** ({results})")
                    return True
                if 401 in st_list:
                    log("Token abgelaufen (401). Neuen Token holen und neu starten.")
                    return False
                status = "429" if 429 in st_list else ",".join(str(x) for x in st_list)
                retry = None
            else:
                st, raw, retry = poll.req("GET", check_path, hdr)
                n_checks += 1
                if st == 200:
                    status = json.loads(raw or b"{}").get("status", "?")
                elif st == 401:
                    log("Token abgelaufen (401). Neuen Token holen und neu starten.")
                    return False
                else:
                    status = str(st)
                if status == "AVAILABLE":
                    log(f"'{name}' ist FREI -> schnappen!")
                    results = fire()
                    for r in results:
                        log(f"  Claim: HTTP {r[0]} {explain(r[0], create)} | {r[1]}")
                    if any(r[0] == 200 for r in results):
                        log(f"*** GESCHAFFT: '{name}' gehoert jetzt dir! ***")
                        return True
                    if any(r[0] == 401 for r in results):
                        log("Token abgelaufen (401).")
                        return False
        except Exception as e:  # noqa: BLE001
            status, retry = f"Fehler: {e}", None

        # Rate-Limit: langsamer werden, danach wieder schneller
        if status == "429":
            wait = float(retry) if retry and retry.isdigit() else cur * 2
            cur = min(max(cur * 2, wait), 30)
            log(f"Rate-Limit (429) -> warte, neues Intervall {cur:.1f} s")
            time.sleep(wait if retry else 0)
        else:
            cur = max(interval, cur * 0.9)

        if status != last_status or time.time() - last_info > 30:
            log(f"Status: {status}  | Versuche bisher: {n_checks}  | Intervall {cur:.2f} s")
            last_status, last_info = status, time.time()

        time.sleep(max(0, cur - (time.time() - t0)))

    log(f"Fenster vorbei, Name nicht bekommen ({n_checks} Versuche).")
    return False


def main():
    ap = argparse.ArgumentParser(description="Minecraft Name Sniper (eigener Account)")
    ap.add_argument("--name", required=True, help="Wunschname (3-16 Zeichen, A-Z 0-9 _)")
    ap.add_argument("--time",
                    help='Drop-Zeit: "YYYY-MM-DD HH:MM:SS[.mmm]", "HH:MM:SS", ISO mit Z/+01:00 oder Unix-Zeit')
    ap.add_argument("--from", dest="t_from",
                    help="Fenster-Modus: Start, z.B. 15:00 (ohne Angabe = sofort)")
    ap.add_argument("--until", help="Fenster-Modus: Ende, z.B. 17:30")
    ap.add_argument("--interval", type=float, default=1.0,
                    help="Fenster-Modus: Sekunden zwischen Versuchen (Standard 1.0, min 0.3)")
    ap.add_argument("--burst", type=int, default=2,
                    help="Fenster-Modus: gleichzeitige Claim-Anfragen wenn frei (Standard 2, max 4)")
    ap.add_argument("--direct", action="store_true",
                    help="Fenster-Modus: statt Pruefen direkt jedes Mal den Namen beantragen")
    ap.add_argument("--utc", action="store_true", help="Zeit ohne Zeitzone als UTC statt Ortszeit lesen")
    ap.add_argument("--requests", type=int, default=3, help="Anzahl Anfragen (Standard 3, max 6)")
    ap.add_argument("--spacing", type=float, default=30, help="Abstand zwischen Anfragen in ms (Standard 30)")
    ap.add_argument("--delay", type=float, default=0,
                    help="Verschiebung in ms: negativ = frueher, positiv = spaeter (Standard 0)")
    ap.add_argument("--create", action="store_true", help="Account ohne Profil: Profil mit diesem Namen erstellen")
    ap.add_argument("--token-file", help="Datei mit dem Bearer-Token")
    ap.add_argument("--dry-run", action="store_true", help="nur pruefen + Zeitplan zeigen, nichts senden")
    args = ap.parse_args()

    name = args.name.strip()
    if not NAME_RE.match(name):
        sys.exit("Ungueltiger Name: nur 3-16 Zeichen, Buchstaben, Ziffern und _.")
    if args.until:
        t_until = parse_time(args.until, args.utc, rollover=False)
        t_from = parse_time(args.t_from, args.utc, rollover=False) if args.t_from else time.time()
        if t_until <= t_from:
            t_until += 86400
        if t_until <= time.time():
            t_from += 86400
            t_until += 86400
        fmt = lambda t: dt.datetime.fromtimestamp(t).strftime("%Y-%m-%d %H:%M:%S")
        token = load_token(args)
        log(f"Ziel: '{name}'  Fenster: {fmt(max(t_from, time.time()))} bis {fmt(t_until)} (Ortszeit)")
        create = precheck(token, name, args.create)
        if args.dry_run:
            log("Dry-Run - es wird nichts gesendet.")
            return
        window_mode(token, name, create, t_from, t_until, max(args.interval, 0.3),
                    max(1, min(args.burst, 4)), args.direct)
        return
    if not args.time:
        sys.exit("Entweder --time (genaue Drop-Zeit) oder --from/--until (Zeitfenster) angeben.")

    n = max(1, min(args.requests, 6))
    drop = parse_time(args.time, args.utc)
    if drop - time.time() < 20:
        sys.exit("Drop-Zeit muss mindestens 20 Sekunden in der Zukunft liegen.")

    token = load_token(args)
    log(f"Ziel: '{name}'  Drop: {dt.datetime.fromtimestamp(drop).strftime('%Y-%m-%d %H:%M:%S.%f')[:-3]} (Ortszeit)")
    create = precheck(token, name, args.create)
    clock_and_latency(token)
    one_way = warm_rtt() / 2

    # erste Anfrage soll ca. zur Drop-Zeit + delay beim Server ankommen
    first = drop - one_way / 1000 + args.delay / 1000
    plan = [first + i * args.spacing / 1000 for i in range(n)]
    log(f"Modus: {'Profil erstellen (POST)' if create else 'Namensaenderung (PUT)'}, {n} Anfragen, Abstand {args.spacing:.0f} ms")
    for i, t in enumerate(plan, 1):
        log(f"  Anfrage {i}: senden um {dt.datetime.fromtimestamp(t).strftime('%H:%M:%S.%f')[:-3]}"
            f"  (Ankunft ~{(t + one_way/1000 - drop)*1000:+.0f} ms zum Drop)")
    if args.dry_run:
        log("Dry-Run - es wird nichts gesendet.")
        return

    # warten bis kurz vor Drop, Token-Ablauf beachten
    warm_at = first - 4.0
    while time.time() < warm_at:
        rest = drop - time.time()
        if rest > 60:
            log(f"Noch {int(rest // 3600)}h {int(rest % 3600 // 60)}m {int(rest % 60)}s ...")
            time.sleep(min(rest - 60, 300 if rest > 600 else 30))
        else:
            time.sleep(max(0, warm_at - time.time()))

    log("Verbindungen vorwaermen ...")
    conns = []
    for _ in range(n):
        c = http.client.HTTPSConnection(HOST, timeout=10, context=CTX)
        c.connect()
        conns.append(c)

    res = Result()
    threads = [threading.Thread(target=shooter, args=(i + 1, plan[i], conns[i], token, name, create, res))
               for i in range(n)]
    for t in threads:
        t.start()
    log("Bereit. Feuer zur Drop-Zeit ...")
    for t in threads:
        t.join()

    print()
    for idx, t0, status, txt, ms in sorted(res.rows):
        when = f"{(t0 - drop)*1000:+.0f} ms" if t0 else "-"
        log(f"Anfrage {idx}: gesendet {when} zum Drop | HTTP {status} {explain(status, create)} | {ms:.0f} ms | {txt}")
    print()
    if res.success.is_set():
        log(f"*** GESCHAFFT: '{name}' gehoert jetzt dir! ***")
    else:
        log(f"Nicht bekommen. Tipp: --delay anpassen (z.B. +50 oder -50) oder Drop-Zeit pruefen.")


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\nAbgebrochen.")
