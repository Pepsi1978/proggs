#!/usr/bin/env python3
"""UpdateZentrale-Portierer: hält die beiden Update-Zentralen auf Funktionsgleichstand.

Gemeinsame Logik für beide Zentralen. Zwei Richtungen, je ein Buch auf origin/main:
- `mac-nach-windows` (Karte „macOS-UpdateZentrale-Portierer“ in der Windows-UpdateZentrale): Was wurde in
  `UpdaterZentrale-macOS/` neu gebaut, das unter Windows noch fehlt und portierbar ist?
- `windows-nach-mac` (Karte „Windows-UpdateZentrale-Portierer“ in der Mac-UpdaterZentrale): das Gegenstück.
Ohne `--richtung` ergibt sich die Richtung aus der Plattform (Windows: mac-nach-windows, sonst windows-nach-mac).

1. `status` zählt die Kandidaten: Commits seit `bisCommit` (Buch), die Code oder Katalog der Quelle ändern (nicht nur Doku,
   Tests oder die Version), aber NICHT zugleich Code im Ziel (im Gleichschritt gebaut = schon portiert) und keine
   Portierungs-Markierung tragen („Portierung von macOS“, „Portierung von Windows“, „Gleichstand“: sonst pingpongten die
   Port-Commits zwischen den Richtungen). „Gleichstand“ zählt nicht, wenn im Ziel nur Texte mitgingen. Fällig, wenn es
   Kandidaten gibt und der neueste mindestens `ruheMinuten` alt ist (an der Quelle wird nicht mehr gearbeitet). Ohne
   Buch ist es fällig (Erstabgleich der letzten `ersterLaufTage` Tage samt PORTING.md).
2. `starten` beansprucht die Richtung atomar per Push ins Buch, hält dabei den Stand `basis` (origin/main) fest und
   schreibt den Auftrag aus `auftrag-vorlage.md`. Die Zentrale startet damit eine OpenLauncher-Sitzung (neuestes Opus aus
   OpenLauncher/models.json, Profil minimal, Schnellmodus, Effort high laut konfig.json).
3. Die Sitzung meldet `melden --ergebnis erledigt --bis <basis>`: `bisCommit` wird genau dieser beanspruchte Stand, damit
   Quell-Commits, die während der Sitzung landen, beim nächsten Mal geprüft werden.

Befehle: pruefen, status, starten, melden, freigeben. JSON für die Karten in die Datei aus UZPORT_JSON (oder --json auf
stdout); die letzte Zeile UZPORT_STATUS=… fasst zusammen. Mechanik bewusst eigenständig (Kopie aus
Werkzeuge/updatezentrale-optimierer/optimierer.py). Testschalter: UZPORT_SIM=<ordner> (Buch als Datei, Kandidaten aus
UZPORT_KANDIDATEN als JSON-Liste), UZPORT_MODELS, UZPORT_HOST, UZPORT_REPO. Läuft mit Python 3.9 (/usr/bin/python3 am Mac).
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import socket
import subprocess
import sys
import tempfile
import time
from pathlib import Path

HIER = Path(__file__).resolve().parent
REPO = Path(os.environ.get("UZPORT_REPO") or HIER.parent.parent).resolve()
DATEN = "Werkzeuge/updatezentrale-portierer/daten"
SKRIPT = "Werkzeuge/updatezentrale-portierer/portierer.py"
MODELS_JSON = "OpenLauncher/models.json"
SIM = os.environ.get("UZPORT_SIM") or ""
IST_WINDOWS = os.name == "nt"
OHNE_FENSTER = 0x08000000 if IST_WINDOWS else 0
ERSATZ_MODELL = "claude-opus-5-6[1m]"
K = json.loads((HIER / "konfig.json").read_text(encoding="utf-8"))
WOCHENTAGE = ["Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"]
# Port-Commits und frühere Gleichstand-Commits zählen nie als neue Funktion der Quelle.
PORTIERT = re.compile(r"Portierung von (macOS|Windows)", re.IGNORECASE)
MARKIERUNG = re.compile(PORTIERT.pattern + r"|\bGleichstand\b", re.IGNORECASE)

RICHTUNGEN = {
    "mac-nach-windows": {
        "quelle": "UpdaterZentrale-macOS", "ziel": "UpdateZentrale",
        "quellname": "macOS-UpdaterZentrale", "zielname": "Windows-UpdateZentrale",
        "karte": "macOS-UpdateZentrale-Portierer", "markierung": "Portierung von macOS",
        # Die laufende Zentrale (sie hat diese Sitzung gestartet) sperrt bin\Release: Prüfbau nur in einen eigenen Ordner.
        "bauen": "dotnet build UpdateZentrale/UpdateZentrale.csproj -c Release -o <Scratchpad>/uz-build-check (nie nach bin\\Release: "
                 "die laufende Zentrale sperrt ihre EXE; dazu die Tests in UpdateZentrale/Tests)",
        "version": "`<Version>` in `UpdateZentrale/UpdateZentrale.csproj`",
        "installieren": "pwsh -NoProfile -File UpdateZentrale/update-zentrale.ps1",
        "standdatei": "%LOCALAPPDATA%\\UpdateZentrale\\fern\\stand.json",
    },
    "windows-nach-mac": {
        "quelle": "UpdateZentrale", "ziel": "UpdaterZentrale-macOS",
        "quellname": "Windows-UpdateZentrale", "zielname": "macOS-UpdaterZentrale",
        "karte": "Windows-UpdateZentrale-Portierer", "markierung": "Portierung von Windows",
        "bauen": "UpdaterZentrale-macOS/build.sh",
        "version": "`CFBundleVersion`/`CFBundleShortVersionString` in `UpdaterZentrale-macOS/UpdaterZentrale/Info.plist`",
        "installieren": "bash UpdaterZentrale-macOS/update-zentrale.sh",
        "standdatei": "~/Library/Application Support/UpdaterZentrale/fern/stand.json",
    },
}
RICHTUNG = "mac-nach-windows" if IST_WINDOWS else "windows-nach-mac"  # main() kann umstellen
R = RICHTUNGEN[RICHTUNG]


def stand_datei() -> str:
    return f"{RICHTUNG}.json"


def jetzt() -> str:
    return dt.datetime.now().astimezone().isoformat(timespec="seconds")


_HOST = ""


def host() -> str:
    """Stabiler Rechnername. macOS ohne gesetzten HostName meldet über gethostname(), was Router oder DHCP vergeben
    („Mac.lan“, in einem anderen Netz „MacBook-Air-von-Frank.local“). Wechselte der Name zwischen `starten` und `melden`,
    hielte `melden` den eigenen Anspruch für fremd und ließe ihn bis zum Verfall als „läuft“ stehen. Am Mac deshalb der
    feste LocalHostName aus den Systemeinstellungen, sonst der Name ohne DNS-Suffix."""
    global _HOST
    if os.environ.get("UZPORT_HOST"):
        return os.environ["UZPORT_HOST"]
    if _HOST:
        return _HOST
    if sys.platform != "darwin":
        _HOST = socket.gethostname()
        return _HOST
    # Einmal je Mac festgehalten: Scheiterte scutil nur in einem Prozess (Zeitlimit, Sandbox), trüge `melden` sonst
    # einen anderen Namen als `starten`.
    datei = zustand_ordner() / "rechnername.txt"
    try:
        _HOST = datei.read_text(encoding="utf-8").strip()
    except OSError:
        _HOST = ""
    if not _HOST:
        try:
            r = subprocess.run(["/usr/sbin/scutil", "--get", "LocalHostName"], capture_output=True, text=True, timeout=10)
            _HOST = r.stdout.strip() if r.returncode == 0 else ""
        except (OSError, subprocess.SubprocessError):
            _HOST = ""
        _HOST = _HOST or socket.gethostname().split(".")[0] or socket.gethostname()
        try:
            datei.write_text(_HOST + "\n", encoding="utf-8")
        except OSError:
            pass
    return _HOST


def zeitpunkt(iso) -> dt.datetime | None:
    try:
        z = dt.datetime.fromisoformat(str(iso).strip().replace("Z", "+00:00"))
        return z if z.tzinfo else z.astimezone()
    except (TypeError, ValueError):
        return None


def alter_stunden(iso) -> float:
    z = zeitpunkt(iso)
    return 1e9 if z is None else (dt.datetime.now().astimezone() - z).total_seconds() / 3600


def datum_text(z: dt.datetime | None, mit_uhrzeit: bool = False) -> str:
    if z is None:
        return "?"
    z = z.astimezone()
    return f"{WOCHENTAGE[z.weekday()]} {z:%d.%m.%Y}" + (f" {z:%H:%M} Uhr" if mit_uhrzeit else "")


def zustand_ordner() -> Path:
    if SIM:
        p = Path(SIM) / "zustand"
    elif IST_WINDOWS:
        p = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "UpdateZentralePortierer"
    else:
        p = Path.home() / "Library/Application Support/UpdateZentralePortierer"
    p.mkdir(parents=True, exist_ok=True)
    return p


def log(text: str) -> None:
    zeile = f"{jetzt()} [{host()}] [{RICHTUNG}] {text}"
    print(zeile, file=sys.stderr)
    try:
        with open(zustand_ordner() / "verlauf.log", "a", encoding="utf-8") as f:
            f.write(zeile + "\n")
    except OSError:
        pass


# ---------------------------------------------------------------- git und Buch

def git(*args: str, eingabe: str | None = None, env: dict | None = None, pruefen: bool = True, zeit: int = 120) -> str:
    umgebung = {**os.environ, "GIT_TERMINAL_PROMPT": "0", **(env or {})}
    r = subprocess.run(["git", "-C", str(REPO), *args], input=eingabe.encode("utf-8") if eingabe is not None else None,
                       capture_output=True, env=umgebung, timeout=zeit, creationflags=OHNE_FENSTER)
    aus = r.stdout.decode("utf-8", "replace")
    if pruefen and r.returncode != 0:
        raise RuntimeError(f"git {' '.join(args[:3])}: {(r.stderr.decode('utf-8', 'replace') or aus).strip()[:400]}")
    return aus


# Zeitbudget wie beim Optimierer: `starten` knapp 10 Minuten im schlimmsten Fall, `status` holt einmal (60 s).
HOLEN_SEKUNDEN = 60
PUSH_SEKUNDEN = 90
PUSH_RUNDEN = 3


def holen() -> bool:
    if SIM:
        return True
    for runde in range(3):
        try:
            git("fetch", "--quiet", "origin", "main", zeit=HOLEN_SEKUNDEN)
            return True
        except Exception as e:  # offline: mit dem letzten bekannten Stand weiter, die Karte sagt es
            if runde < 2 and ("lock" in str(e).lower() or "sperr" in str(e).lower()):
                time.sleep(2 + 2 * runde)
                continue
            log(f"fetch fehlgeschlagen: {e}")
            return False
    return False


def stand_lesen() -> dict:
    if SIM:
        datei = Path(SIM) / "daten" / stand_datei()
        return json.loads(datei.read_text(encoding="utf-8")) if datei.exists() else {}
    pfad = f"{DATEN}/{stand_datei()}"
    try:
        namen = git("ls-tree", "--name-only", "origin/main", "--", pfad).split()
    except Exception as e:
        raise RuntimeError(f"Buch nicht lesbar: {e}")
    if not namen:
        return {}  # noch kein Buch: nie abgeglichen
    return json.loads(git("show", f"origin/main:{pfad}"))


def stand_schreiben(bauen, nachricht: str) -> tuple[bool, str]:
    """Schreibt das Buch per eigenem Index und commit-tree auf origin/main und pusht, ohne Arbeitsbaum oder Index des
    Benutzers anzufassen. `bauen(aktueller_stand)` liefert in JEDER Runde aus dem frisch geholten Buch den neuen Stand
    (dict) oder einen Grund (str), nicht zu schreiben. Abgelehnter Push = jemand war schneller -> neu holen, neu bauen."""
    if SIM:
        neu = bauen(stand_lesen())
        if isinstance(neu, str):
            return False, neu
        ordner = Path(SIM) / "daten"
        ordner.mkdir(parents=True, exist_ok=True)
        (ordner / stand_datei()).write_text(json.dumps(neu, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        return True, "ok"
    pfad = f"{DATEN}/{stand_datei()}"
    for runde in range(PUSH_RUNDEN):
        if runde:
            time.sleep(1 + runde)
        if not holen() and runde == 0:
            return False, "offline"
        basis = git("rev-parse", "origin/main").strip()
        neu = bauen(stand_lesen())
        if isinstance(neu, str):
            return False, neu
        roh = json.dumps(neu, ensure_ascii=False, indent=1) + "\n"
        fd, index = tempfile.mkstemp(prefix="uzp-index-")
        os.close(fd)
        os.unlink(index)
        try:
            env = {"GIT_INDEX_FILE": index}
            git("read-tree", basis, env=env)
            blob = git("hash-object", "-w", "--stdin", eingabe=roh).strip()
            git("update-index", "--add", "--cacheinfo", f"100644,{blob},{pfad}", env=env)
            baum = git("write-tree", env=env).strip()
        finally:
            try:
                os.unlink(index)
            except OSError:
                pass
        if baum == git("rev-parse", f"{basis}^{{tree}}").strip():
            return True, "unverändert"
        commit = git("commit-tree", baum, "-p", basis, "-m", nachricht).strip()
        try:
            r = subprocess.run(["git", "-C", str(REPO), "push", "--quiet", "origin", f"{commit}:refs/heads/main"],
                               capture_output=True, text=True, encoding="utf-8", errors="replace", creationflags=OHNE_FENSTER,
                               timeout=PUSH_SEKUNDEN, env={**os.environ, "GIT_TERMINAL_PROMPT": "0"})
        except subprocess.TimeoutExpired:
            log(f"Push ins Buch nach {PUSH_SEKUNDEN} s abgebrochen (Runde {runde + 1})")
            continue  # kam er doch an, sieht bauen() in der nächsten Runde den eigenen Stand
        if r.returncode == 0:
            holen()
            return True, "ok"
        log(f"Push ins Buch abgelehnt (Runde {runde + 1}): {(r.stderr or '').strip()[:200]}")
    return False, f"Push ins Buch {PUSH_RUNDEN}-mal gescheitert"


# ---------------------------------------------------------------- Kandidaten

def bereich(bis: str, ende: str = "origin/main") -> list[str]:
    if bis:
        return [f"{bis}..{ende}"]
    return [f"--since={K['ersterLaufTage']} days ago", ende]


# Doku, Tests und die Versionszeile sind keine Funktion, die der anderen Zentrale fehlen könnte.
OHNE_FUNKTION = re.compile(r"\.md$|/Tests/|/tools/test\.sh$|/UpdateZentrale\.csproj$|/UpdaterZentrale/Info\.plist$")


def ist_kandidat(betreff: str, dateien: list[str]) -> bool:
    """Fehlt diese Änderung der Quelle im Ziel? Gleichschritt gilt nur, wenn auch im Ziel Code geändert wurde: Am 22.12.2026
    zog ein Commit („Gleichstand“) am Mac nur README und Katalog mit, der Swift-Teil blieb liegen, und niemand merkte es."""
    if PORTIERT.search(betreff):
        return False

    def arten(ordner: str) -> set[str]:
        return {"katalog" if d.endswith("/programs.json") else "code"
                for d in dateien if d.startswith(ordner + "/") and not OHNE_FUNKTION.search(d)}

    quelle, ziel = arten(R["quelle"]), arten(R["ziel"])
    if not quelle:
        return False
    if not any(d.startswith(R["ziel"] + "/") for d in dateien):
        return not MARKIERUNG.search(betreff)
    return ("code" in quelle and "code" not in ziel) or not ziel


def kandidaten(bis: str, ende: str = "origin/main") -> list[dict]:
    """Commits seit `bis` bis `ende`, deren Änderung an der Quell-Zentrale im Ziel fehlt, neueste zuerst."""
    if SIM:
        return json.loads(os.environ.get("UZPORT_KANDIDATEN") or "[]")

    def liste(b: list[str]) -> list[tuple[list[str], list[str]]]:
        aus = git("-c", "core.quotePath=false", "log", "--no-merges", "--name-only", "--format=%x01%H%x09%ct%x09%s", *b,
                  "--", R["quelle"], R["ziel"])
        bloecke = [[z for z in block.splitlines() if z] for block in aus.split("\x01")]
        return [(b[0].split("\t", 2), b[1:]) for b in bloecke if b and b[0].count("\t") >= 2]

    try:
        commits = liste(bereich(bis, ende))
    except RuntimeError as e:
        if not bis:
            raise
        log(f"bisCommit {bis} nicht lesbar ({e}), nehme die letzten {K['ersterLaufTage']} Tage")
        commits = liste(bereich("", ende))
    return [{"commit": h[:9], "zeit": int(t), "betreff": s,
             "teilweise": any(d.startswith(R["ziel"] + "/") for d in dateien)}
            for (h, t, s), dateien in commits if ist_kandidat(s, dateien)]


def schon_portiert(bis: str, ende: str) -> list[dict]:
    """Port-Commits dieser Richtung im Ziel seit `bis`: die Arbeit früherer Sitzungen, die nie gemeldet haben. Am 12. und
    14.12.2026 portierten zwei Sitzungen mac-nach-windows 13 Commits und endeten ohne `melden`; das Buch blieb ohne
    `bisCommit`, und die nächste Sitzung hätte alles noch einmal eingeordnet."""
    if SIM:
        return json.loads(os.environ.get("UZPORT_SCHON_PORTIERT") or "[]")
    try:
        aus = git("log", "--no-merges", "--format=%H%x09%ct%x09%s", *bereich(bis, ende), "--", R["ziel"])
    except RuntimeError as e:
        log(f"Frühere Port-Commits nicht lesbar: {e}")
        return []
    zeilen = [z.split("\t", 2) for z in aus.splitlines() if z.count("\t") >= 2]
    return [{"commit": h[:9], "zeit": int(t), "betreff": s} for h, t, s in zeilen if R["markierung"].lower() in s.lower()]


def schon_portiert_text(bis: str, ende: str) -> str:
    fertig = schon_portiert(bis, ende)
    if not fertig:
        return ""
    return ("\nSCHON PORTIERT (Commits früherer Sitzungen dieser Richtung, die nicht gemeldet haben; nicht noch einmal portieren, nur gegen "
            "die Kandidaten abhaken und Lücken schließen):\n"
            + "\n".join(f"- {k['commit']} {datum_text(dt.datetime.fromtimestamp(k['zeit']).astimezone(), True)}: {k['betreff']}" for k in fertig) + "\n")


# ---------------------------------------------------------------- Sitzungsmodell

def sitzungs_modell() -> str:
    """Das neueste sichtbare Opus der Anthropic-Gruppe aus OpenLauncher/models.json (origin/main), wie der Launcher es führt."""
    try:
        ersatz = os.environ.get("UZPORT_MODELS")
        gruppen = json.loads(Path(ersatz).read_text(encoding="utf-8")) if ersatz else json.loads(git("show", f"origin/main:{MODELS_JSON}"))
    except Exception as e:
        log(f"models.json nicht lesbar ({e}), nehme {ERSATZ_MODELL}")
        return ERSATZ_MODELL
    beste = None
    for g in gruppen:
        if g.get("ProviderId") != "anthropic":
            continue
        for m in g.get("Models", []):
            treffer = re.fullmatch(r"claude-opus-(\d+)(?:-(\d+))?(?:\[[^\]]*\])?", str(m.get("Slug", "")))
            if m.get("IsHidden") or not treffer:
                continue
            version = (int(treffer.group(1)), int(treffer.group(2) or 0))
            if version[1] > 99:
                continue
            if beste is None or version > beste[0]:
                beste = (version, m["Slug"])
    return beste[1] if beste else ERSATZ_MODELL


# ---------------------------------------------------------------- Einordnung

def lage(stand: dict, kand: list[dict], online: bool = True) -> dict:
    """Zustand der Karte: aktuell, faellig, laeuft, blockiert, unbekannt (offline und sonst fällig)."""
    letzte = stand.get("letzterAbgleich") or {}
    letzte_zeit = zeitpunkt(letzte.get("zeit"))
    bis = stand.get("bisCommit") or ""
    if letzte_zeit:
        letzte_text = f"Letzter Abgleich: {datum_text(letzte_zeit, True)} auf {letzte.get('host') or '?'} (bis {bis[:9] or '?'})"
    else:
        letzte_text = "Noch nie abgeglichen"
    neueste = max((k["zeit"] for k in kand), default=0)
    ruhe_ok = not neueste or (time.time() - neueste) >= K["ruheMinuten"] * 60
    if kand:
        offen_text = f"{len(kand)} neue Änderung(en) der {R['quellname']}: " + "; ".join(k["betreff"][:70] for k in kand[:3]) \
                     + (" …" if len(kand) > 3 else "")
    else:
        offen_text = f"Keine neuen Änderungen der {R['quellname']}" if bis else f"Erstabgleich mit der {R['quellname']} steht aus"

    st = stand.get("status")
    alter = alter_stunden(stand.get("zeit"))
    zeilen = [letzte_text, offen_text]
    if letzte.get("zusammenfassung"):
        zeilen.append("Ergebnis damals: " + str(letzte["zusammenfassung"])[:300])

    if st == "in_arbeit" and alter < K["claimStunden"]:
        zustand = "laeuft"
        zeilen.insert(0, f"Portierung läuft seit {datum_text(zeitpunkt(stand.get('zeit')), True)} auf {stand.get('host')} "
                         f"(Versuch {stand.get('versuch', 1)}, {stand.get('modell', '?')}, Effort {K['launcher']['effort']})")
    elif st == "fehler" and alter < K["fehlerPauseStunden"]:
        zustand = "blockiert"
        weiter = zeitpunkt(stand.get("zeit"))
        zeilen.insert(0, f"Letzter Versuch gescheitert ({stand.get('grund') or 'ohne Grund'}); neuer Versuch ab "
                         f"{datum_text(weiter + dt.timedelta(hours=K['fehlerPauseStunden']) if weiter else None, True)}")
    elif (kand or not bis) and ruhe_ok:
        zustand = "faellig"
        if st == "in_arbeit":
            zeilen.append(f"Hängender Anspruch von {stand.get('host')} (Versuch {stand.get('versuch', 1)}) ist verfallen.")
    else:
        zustand = "aktuell"
        if kand and not ruhe_ok:
            ab = dt.datetime.fromtimestamp(neueste).astimezone() + dt.timedelta(minutes=K["ruheMinuten"])
            zeilen.insert(1, f"An der {R['quellname']} wird noch gearbeitet; portiert wird ab {ab:%H:%M} Uhr")
    if not online:
        zeilen.append("Stand evtl. veraltet: GitHub nicht erreichbar.")
        if zustand == "faellig":
            zustand = "unbekannt"
    return {
        "zustand": zustand,
        "richtung": RICHTUNG,
        "text": " · ".join(zeilen[:2]) if zustand != "unbekannt" else "Stand unbekannt (GitHub nicht erreichbar) · " + zeilen[0],
        "zeilen": zeilen,
        "eingebaut": bis[:9] if bis else "nie",
        "kandidaten": kand,
        "letzte": letzte,
        "fingerabdruck": f"{bis or 'nie'}|{st or '-'}|{stand.get('zeit') or '-'}",
        "status": st,
    }


# ---------------------------------------------------------------- Auftrag

def auftrag_text(modell: str, stand: dict, kand: list[dict], basis: str) -> str:
    skript = "python -X utf8" if IST_WINDOWS else "python3"
    bis = stand.get("bisCommit") or ""
    liste = "\n".join(f"- {k['commit']} {datum_text(dt.datetime.fromtimestamp(k['zeit']).astimezone(), True)}: {k['betreff']}"
                      + (" [im Ziel bisher nur Texte oder Katalog geändert, der Code-Teil fehlt]" if k.get("teilweise") else "")
                      for k in kand) or "- (keine einzelnen Commits gefunden: Erstabgleich, beide Zentralen vollständig vergleichen)"
    if bis:
        log_befehl = f"git log --no-merges -p {bis}..{basis[:9]} -- {R['quelle']}"
    else:
        log_befehl = f'git log --no-merges -p --since="{K["ersterLaufTage"]} days ago" {basis[:9]} -- {R["quelle"]}'
    ersatz = {
        "host": host(),
        "richtung": RICHTUNG,
        "quelle": R["quelle"],
        "ziel": R["ziel"],
        "quellname": R["quellname"],
        "zielname": R["zielname"],
        "karte": R["karte"],
        "markierung": R["markierung"],
        "bauen": R["bauen"],
        "installieren": R["installieren"],
        "standdatei": R["standdatei"],
        "schonportiert": schon_portiert_text(bis, basis),
        "version": R["version"],
        "kandidaten": liste,
        "logbefehl": log_befehl,
        "basis": basis[:9],
        "bis": bis[:9] if bis else "noch nie (Erstabgleich)",
        "melden": f"{skript} {SKRIPT} melden --richtung {RICHTUNG} --bis {basis[:9]}",
        "modell": modell,
        "profil": K["launcher"]["profil"],
        "modus": K["launcher"]["modus"],
        "effort": K["launcher"]["effort"],
        "heute": dt.date.today().isoformat(),
    }
    text = (HIER / "auftrag-vorlage.md").read_text(encoding="utf-8")
    for name, wert in ersatz.items():
        text = text.replace("{{" + name + "}}", wert)
    return text


# ---------------------------------------------------------------- Befehle

def ausgeben(daten: dict, als_json: bool) -> None:
    ziel = os.environ.get("UZPORT_JSON")
    roh = json.dumps(daten, ensure_ascii=False, indent=1)
    if ziel:
        Path(ziel).write_text(roh, encoding="utf-8")
    if als_json:
        print(roh)
    else:
        for z in daten.get("zeilen") or [daten.get("text", "")]:
            print(z)
    print(f"UZPORT_STATUS={daten.get('zustand', 'fehler')}")


def befehl_status(args) -> int:
    """Liest nur (auch beim versteckten Anmeldestart erlaubt)."""
    online = holen() if not args.ohne_holen else True
    stand = stand_lesen()
    ausgeben(lage(stand, kandidaten(stand.get("bisCommit") or ""), online), args.json)
    return 0


def anspruch_verfallen(stand: dict) -> bool:
    return stand.get("status") == "in_arbeit" and alter_stunden(stand.get("zeit")) >= K["claimStunden"]


# Sitzungen, die an denselben Dateien der Zentralen arbeiten: währenddessen nicht starten.
FREMDE_LAEUFE = {
    "UpdateZentrale-Optimierer": ("Werkzeuge/updatezentrale-optimierer/daten/stand.json", "updatezentrale-optimierer"),
    "Flaschenhals-Konsolidierer": ("Werkzeuge/flaschenhals-konsolidierer/daten/stand.json", "flaschenhals-konsolidierer"),
}


def fremder_lauf() -> str:
    """„<Name> auf <Host>“, wenn Optimierer oder Konsolidierer gerade einen gültigen Anspruch haben, sonst ""."""
    if SIM:
        return os.environ.get("UZPORT_FREMDER_LAUF", "")
    for name, (pfad, ordner) in FREMDE_LAEUFE.items():
        try:
            if not git("ls-tree", "--name-only", "origin/main", "--", pfad).split():
                continue
            fremd = json.loads(git("show", f"origin/main:{pfad}"))
            stunden = json.loads((HIER.parent / ordner / "konfig.json").read_text(encoding="utf-8"))["claimStunden"]
        except Exception as e:
            log(f"Stand von {name} nicht lesbar ({e}), starte trotzdem")
            continue
        if fremd.get("status") == "in_arbeit" and alter_stunden(fremd.get("zeit")) < float(stunden):
            return f"{name} auf {fremd.get('host') or '?'}"
    return ""


def befehl_starten(args) -> int:
    """Beansprucht die Portierung und schreibt den Auftrag. Den Launcher startet die Zentrale."""
    online = holen()
    # Basis sofort festhalten und genau gegen sie zählen: parallele Karten holen zwischendurch, origin/main kann wandern.
    basis = git("rev-parse", "origin/main").strip() if not SIM else "0" * 40
    stand = stand_lesen()
    kand = kandidaten(stand.get("bisCommit") or "", basis if not SIM else "origin/main")
    l = lage(stand, kand, online)
    manuell = bool(getattr(args, "manuell", False))
    if manuell and l["zustand"] in ("aktuell", "blockiert") and kand:
        # Franks Knopf „Manuell starten“: Intervall, Ruhezeit und Fehlerpause überspringen. Laufende Sitzungen, die
        # gegenseitige Sperre, offline und der atomare Anspruch gelten weiter.
        l = {**l, "zustand": "faellig"}
    if l["zustand"] == "faellig" and (anderer := fremder_lauf()):
        ausgeben({**l, "gestartet": {"ok": False, "text": f"Nicht gestartet: {anderer} läuft gerade an denselben Dateien; "
                                                          "der Portierer startet nach dessen Ende (nächstes Prüfen)."}}, args.json)
        return 0
    if l["zustand"] != "faellig":
        grund = {"aktuell": "nichts zu portieren", "laeuft": "läuft schon", "blockiert": "pausiert nach Fehlstart",
                 "unbekannt": "GitHub nicht erreichbar"}.get(l["zustand"], l["zustand"])
        ausgeben({**l, "gestartet": {"ok": False, "text": f"Nicht gestartet: {grund}. {l['zeilen'][0]}"}}, args.json)
        return 0
    bis_vorher = stand.get("bisCommit") or ""
    if not manuell and anspruch_verfallen(stand) and int(stand.get("versuch") or 0) >= K["maxVersuche"]:
        def pause(akt: dict):
            if (akt.get("bisCommit") or "") != bis_vorher or not anspruch_verfallen(akt) or akt.get("zeit") != stand.get("zeit"):
                return "Stand hat sich inzwischen geändert"
            return {**akt, "status": "fehler", "zeit": jetzt(), "grund": f"{K['maxVersuche']} Sitzungen ohne Meldung abgebrochen"}

        ok, grund = stand_schreiben(pause, f"{R['karte']}: Pause nach Fehlstarts")
        text = "Pausiert: mehrere Sitzungen ohne Meldung." if ok else f"Nicht übernommen: {grund}"
        ausgeben({**lage(stand_lesen(), kand), "gestartet": {"ok": False, "text": text}}, args.json)
        return 0
    modell = sitzungs_modell()
    gewonnen: dict = {}

    def anspruch(akt: dict):
        if gewonnen.get("zeit") and akt.get("status") == "in_arbeit" and akt.get("host") == host() \
                and akt.get("zeit") == gewonnen["zeit"]:
            return akt  # Push lief in die Zeitüberschreitung, kam aber an: gewonnen
        # In jeder Runde gegen das eben geholte Buch: Der Push gelingt nur, wenn origin/main seither unverändert ist. So
        # beansprucht der Portierer nie neben Optimierer oder Konsolidierer, auch nicht im selben Augenblick.
        if anderer := fremder_lauf():
            return f"{anderer} läuft gerade an denselben Dateien; der Portierer startet nach dessen Ende (nächstes Prüfen)"
        if (akt.get("bisCommit") or "") != bis_vorher:
            return "inzwischen von einem anderen Rechner portiert"
        if akt.get("status") == "in_arbeit" and not anspruch_verfallen(akt):
            return f"schon vergeben an {akt.get('host')}"
        versuch = 1 if manuell else (int(akt.get("versuch") or 0) if akt.get("status") in ("in_arbeit", "frei") else 0) + 1
        if versuch > K["maxVersuche"]:
            return "zu viele Fehlstarts"
        gewonnen["versuch"] = versuch
        gewonnen["zeit"] = jetzt()
        return {**akt, "status": "in_arbeit", "host": host(), "zeit": gewonnen["zeit"], "versuch": versuch,
                "modell": modell, "basis": basis, "grund": ""}

    ok, grund = stand_schreiben(anspruch, f"{R['karte']}: Portierung beansprucht von {host()}")
    if not ok:
        ausgeben({**lage(stand_lesen(), kand), "gestartet": {"ok": False, "text": f"Nicht übernommen: {grund}"}}, args.json)
        return 0
    versuch = gewonnen.get("versuch", 1)
    auftraege = zustand_ordner() / "auftraege"
    auftraege.mkdir(exist_ok=True)
    datei = auftraege / f"uzportierer-{RICHTUNG}-{dt.datetime.now():%Y%m%d-%H%M%S}.md"
    datei.write_text(auftrag_text(modell, stand, kand, basis), encoding="utf-8")
    log(f"Beansprucht (Versuch {versuch}, Basis {basis[:9]}); Auftrag {datei}")
    daten = lage(stand_lesen(), kand)
    daten["zustand"] = "gestartet"
    daten["gestartet"] = {"ok": True, "auftrag": str(datei), "modell": modell, "profil": K["launcher"]["profil"],
                          "modus": K["launcher"]["modus"], "effort": K["launcher"]["effort"],
                          "name": R["karte"], "text": f"Portierung beansprucht (Versuch {versuch}, {len(kand)} Änderung(en))"}
    ausgeben(daten, args.json)
    return 0


def ist_vorfahre(alt: str, neu: str) -> bool:
    if SIM or not alt:
        return True
    try:
        return subprocess.run(["git", "-C", str(REPO), "merge-base", "--is-ancestor", alt, neu], capture_output=True,
                              creationflags=OHNE_FENSTER, timeout=60).returncode == 0
    except Exception:
        return False


def befehl_melden(args) -> int:
    if args.ergebnis == "erledigt" and not args.bis:
        print("UZPORT_STATUS=fehler --bis fehlt (der beanspruchte Stand aus dem Auftrag)")
        return 1
    bis = args.bis
    if bis and not SIM:
        holen()
        try:
            bis = git("rev-parse", "--verify", f"{bis}^{{commit}}").strip()
        except RuntimeError as e:
            print(f"UZPORT_STATUS=fehler --bis unbekannt: {e}")
            return 1

    def meldung(akt: dict):
        fremd = akt.get("status") == "in_arbeit" and akt.get("host") not in (None, "", host()) and not anspruch_verfallen(akt)
        if fremd and args.ergebnis != "erledigt":
            return "Anspruch inzwischen bei " + str(akt.get("host"))
        neu = dict(akt) if fremd else {**akt, "status": args.ergebnis, "zeit": jetzt(), "grund": args.grund, "gemeldetVon": host()}
        if args.ergebnis == "erledigt":
            alt = akt.get("bisCommit") or ""
            if ist_vorfahre(alt, bis):  # nie hinter einen schon weiter gemeldeten Stand zurückfallen
                neu["bisCommit"] = bis
            neu["letzterAbgleich"] = {"zeit": jetzt(), "host": host(), "zusammenfassung": args.zusammenfassung,
                                      "bis": bis[:9]}
            if not fremd:
                neu["versuch"] = 0
        return neu

    ok, grund = stand_schreiben(meldung, f"{R['karte']}: {args.ergebnis} ({host()})")
    print(f"UZPORT_STATUS={'gemeldet' if ok else 'fehler'} {grund}")
    return 0 if ok else 1


def befehl_freigeben(args) -> int:
    """Gibt den eigenen Anspruch zurück (Launcher-Start gescheitert); der Versuch zählt nicht."""
    def freigabe(akt: dict):
        if akt.get("status") != "in_arbeit" or akt.get("host") != host():
            return "nichts eigenes beansprucht"
        return {**akt, "status": "frei", "zeit": jetzt(), "grund": args.grund, "versuch": max(0, int(akt.get("versuch") or 1) - 1)}

    ok, grund = stand_schreiben(freigabe, f"{R['karte']}: Anspruch zurückgegeben ({args.grund or 'Start gescheitert'})")
    print(f"UZPORT_STATUS={'freigegeben' if ok else 'unveraendert'} {grund}")
    return 0 if ok or grund == "nichts eigenes beansprucht" else 1


def main(argv=None) -> int:
    global RICHTUNG, R
    p = argparse.ArgumentParser(description="UpdateZentrale-Portierer der Update-Zentralen")
    p.add_argument("--richtung", choices=sorted(RICHTUNGEN))
    u = p.add_subparsers(dest="befehl", required=True)
    for name in ("pruefen", "status", "starten"):
        s = u.add_parser(name)
        if name == "starten":
            s.add_argument("--manuell", action="store_true", help="Knopf „Manuell starten“: ohne Intervall und Pause")
        s.add_argument("--json", action="store_true")
        s.add_argument("--ohne-holen", action="store_true")
        s.add_argument("--richtung", choices=sorted(RICHTUNGEN), dest="richtung_unter")
    m = u.add_parser("melden")
    m.add_argument("--ergebnis", required=True, choices=["erledigt", "fehler"])
    m.add_argument("--bis", default="")
    m.add_argument("--zusammenfassung", default="")
    m.add_argument("--grund", default="")
    m.add_argument("--richtung", choices=sorted(RICHTUNGEN), dest="richtung_unter")
    f = u.add_parser("freigeben")
    f.add_argument("--grund", default="")
    f.add_argument("--richtung", choices=sorted(RICHTUNGEN), dest="richtung_unter")
    args = p.parse_args(argv)
    richtung = getattr(args, "richtung_unter", None) or args.richtung
    if richtung:
        RICHTUNG, R = richtung, RICHTUNGEN[richtung]
    try:
        return {"pruefen": befehl_status, "status": befehl_status, "starten": befehl_starten, "melden": befehl_melden,
                "freigeben": befehl_freigeben}[args.befehl](args)
    except Exception as e:  # die Karte braucht immer eine Statuszeile
        log(f"Fehler: {e}")
        ausgeben({"zustand": "fehler", "text": f"{R['karte']}: {e}", "zeilen": [f"Fehler: {e}"]}, False)
        return 1


if __name__ == "__main__":
    sys.exit(main())
