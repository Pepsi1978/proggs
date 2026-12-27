#!/usr/bin/env python3
"""UpdateZentrale-Optimierer: prüft alle 8 Tage die Update-Zentralen selbst auf Fehler, Logikfehler und Flaschenhälse.

Gemeinsame Logik für beide Update-Zentralen (Windows: UpdateZentrale, Mac: UpdaterZentrale-macOS), Karte
„UpdateZentrale-Optimierer“. Läuft auf jedem Rechner (Power-PC, HP-Laptop, Mac), pro Intervall aber nur auf einem:

1. Das Buch `daten/stand.json` auf origin/main sagt, wann und wo zuletzt geprüft wurde. Fällig ist es, wenn das
   mindestens `intervallTage` her ist (oder nie war). Wer den Rechner ein paar Tage nicht an hatte, bekommt es einfach
   beim nächsten Öffnen der Zentrale angeboten.
2. `starten` beansprucht den Lauf atomar per Push ins Buch (abgelehnter Push = ein anderer Rechner war schneller) und
   schreibt den Auftrag aus `auftrag-vorlage.md`. Die Zentrale startet damit genau eine OpenLauncher-Sitzung: neuestes
   Opus aus OpenLauncher/models.json, Profil minimal, Schnellmodus, Effort xhigh (konfig.json).
3. Die Sitzung meldet am Ende `melden --ergebnis erledigt`; erst das schreibt `letztePruefung` und schaltet die
   Karte für `intervallTage` Tage auf „aktuell“. Ein Anspruch ohne Meldung verfällt nach `claimStunden`, nach `maxVersuche`
   Fehlstarts pausiert die Karte `fehlerPauseStunden`.

Befehle: pruefen, status, starten, melden, freigeben. JSON für die Karten in die Datei aus UZOPT_JSON (oder mit
--json auf stdout); die letzte Zeile UZOPT_STATUS=… fasst zusammen. Bewusst eigenständig (kein Import aus
Werkzeuge/ki-modelle), damit Umbauten dort diesen Lauf nicht brechen; das Buch schreibt es wie ki_modelle.py, ohne
Arbeitsbaum oder Index des Benutzers anzufassen. Testschalter: UZOPT_SIM=<ordner> (Buch als Datei dort, kein git),
UZOPT_MODELS=<models.json> (statt origin/main), UZOPT_HOST. Läuft mit Python 3.9 (/usr/bin/python3 am Mac).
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
REPO = Path(os.environ.get("UZOPT_REPO") or HIER.parent.parent).resolve()
DATEN = "Werkzeuge/updatezentrale-optimierer/daten"
SKRIPT = "Werkzeuge/updatezentrale-optimierer/optimierer.py"
MODELS_JSON = "OpenLauncher/models.json"
STAND = "stand.json"
SIM = os.environ.get("UZOPT_SIM") or ""
IST_WINDOWS = os.name == "nt"
OHNE_FENSTER = 0x08000000 if IST_WINDOWS else 0
ERSATZ_MODELL = "claude-opus-5-6[1m]"
K = json.loads((HIER / "konfig.json").read_text(encoding="utf-8"))
WOCHENTAGE = ["Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"]


def jetzt() -> str:
    return dt.datetime.now().astimezone().isoformat(timespec="seconds")


_HOST = ""


def host() -> str:
    """Stabiler Rechnername. macOS ohne gesetzten HostName meldet über gethostname(), was Router oder DHCP vergeben
    („Mac.lan“, in einem anderen Netz „MacBook-Air-von-Frank.local“). Wechselte der Name zwischen `starten` und `melden`,
    hielte `melden` den eigenen Anspruch für fremd und ließe ihn bis zum Verfall als „läuft“ stehen; das sperrte auch die
    anderen Sitzungs-Karten. Am Mac deshalb der feste LocalHostName, wie beim Portierer."""
    global _HOST
    if os.environ.get("UZOPT_HOST"):
        return os.environ["UZOPT_HOST"]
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


def ist_eigener(name) -> bool:
    """Gehört ein Anspruch mit diesem Rechnernamen uns? Auch der Name, den gethostname() jetzt meldet, zählt: Ansprüche
    von vor dem 17.12.2026 stehen am Mac noch damit im Buch („Mac.lan“)."""
    if not name:
        return False
    return name == host() or (not os.environ.get("UZOPT_HOST") and name == socket.gethostname())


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
        p = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "UpdateZentraleOptimierer"
    else:
        p = Path.home() / "Library/Application Support/UpdateZentraleOptimierer"
    p.mkdir(parents=True, exist_ok=True)
    return p


def log(text: str) -> None:
    zeile = f"{jetzt()} [{host()}] {text}"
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


def holen() -> bool:
    if SIM:
        return True
    for runde in range(3):
        try:
            git("fetch", "--quiet", "origin", "main", zeit=HOLEN_SEKUNDEN)
            return True
        except Exception as e:  # offline: mit dem letzten bekannten Stand weiter, die Karte sagt es
            # Parallele Karten (Flaschenhals, KI-Modelle, Jarvis-Verteilung) holen gleichzeitig: eine Ref-Sperre ist
            # kein "offline", nach kurzer Pause erneut versuchen.
            if runde < 2 and ("lock" in str(e).lower() or "sperr" in str(e).lower()):
                time.sleep(2 + 2 * runde)
                continue
            log(f"fetch fehlgeschlagen: {e}")
            return False
    return False


def stand_lesen() -> dict:
    if SIM:
        datei = Path(SIM) / "daten" / STAND
        return json.loads(datei.read_text(encoding="utf-8")) if datei.exists() else {}
    try:
        namen = git("ls-tree", "--name-only", "origin/main", "--", f"{DATEN}/{STAND}").split()
    except Exception as e:
        raise RuntimeError(f"Buch nicht lesbar: {e}")
    if not namen:
        return {}  # noch kein Buch: nie geprüft
    return json.loads(git("show", f"origin/main:{DATEN}/{STAND}"))


# Zeitbudget: Die Karten geben `starten` 10 Minuten und `status` 3 Minuten. Schlimmster Fall hier: erstes Holen 60 s +
# 3 Runden aus Holen 60 s und Push 90 s + Holen danach 60 s, also knapp 10 Minuten; `status` holt einmal (60 s).
HOLEN_SEKUNDEN = 60
PUSH_SEKUNDEN = 90
PUSH_RUNDEN = 3


def stand_schreiben(bauen, nachricht: str) -> tuple[bool, str]:
    """Schreibt das Buch per eigenem Index und commit-tree auf origin/main und pusht, ohne Arbeitsbaum oder Index des
    Benutzers anzufassen. `bauen(aktueller_stand)` liefert in JEDER Runde aus dem frisch geholten Buch den neuen Stand (dict)
    oder einen Grund (str), nicht zu schreiben. So überschreibt nie ein alter Schnappschuss, was ein anderer Rechner
    inzwischen gemeldet hat. Abgelehnter Push = jemand war schneller -> neu holen, neu bauen."""
    if SIM:
        neu = bauen(stand_lesen())
        if isinstance(neu, str):
            return False, neu
        ordner = Path(SIM) / "daten"
        ordner.mkdir(parents=True, exist_ok=True)
        (ordner / STAND).write_text(json.dumps(neu, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        return True, "ok"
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
        fd, index = tempfile.mkstemp(prefix="uzo-index-")
        os.close(fd)
        os.unlink(index)
        try:
            env = {"GIT_INDEX_FILE": index}
            git("read-tree", basis, env=env)
            blob = git("hash-object", "-w", "--stdin", eingabe=roh).strip()
            git("update-index", "--add", "--cacheinfo", f"100644,{blob},{DATEN}/{STAND}", env=env)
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
            continue  # kam er doch an, sieht bauen() in der nächsten Runde den eigenen Stand und gibt ihn unverändert zurück
        if r.returncode == 0:
            holen()  # nur für die Anzeige; scheitert es, steht der Stand trotzdem auf origin/main
            return True, "ok"
        log(f"Push ins Buch abgelehnt (Runde {runde + 1}): {(r.stderr or '').strip()[:200]}")
    return False, f"Push ins Buch {PUSH_RUNDEN}-mal gescheitert"


# ---------------------------------------------------------------- Sitzungsmodell

def sitzungs_modell() -> str:
    """Das neueste sichtbare Opus der Anthropic-Gruppe aus OpenLauncher/models.json (origin/main), so wie der Launcher es
    führt (mit [1m]). Kommt ein höheres Opus dazu (der KI-Modell-Updater trägt es dort ein), nimmt der Lauf es von selbst."""
    try:
        ersatz = os.environ.get("UZOPT_MODELS")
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
            if version[1] > 99:  # Datumsanhang statt Unterversion (claude-opus-4-20250514)
                continue
            if beste is None or version > beste[0]:
                beste = (version, m["Slug"])
    return beste[1] if beste else ERSATZ_MODELL


# ---------------------------------------------------------------- Einordnung

def lage(stand: dict, online: bool = True) -> dict:
    """Zustand der Karte aus dem Buch: aktuell, faellig, laeuft, blockiert, unbekannt (offline und sonst fällig)."""
    letzte = stand.get("letztePruefung") or {}
    letzte_zeit = zeitpunkt(letzte.get("zeit"))
    jetzt_zeit = dt.datetime.now().astimezone()
    naechste = letzte_zeit + dt.timedelta(days=K["intervallTage"]) if letzte_zeit else None
    if letzte_zeit:
        tage = (jetzt_zeit - letzte_zeit).days
        vor = "heute" if tage == 0 else ("gestern" if tage == 1 else f"vor {tage} Tagen")
        letzte_text = f"Letzte Prüfung: {datum_text(letzte_zeit, True)} auf {letzte.get('host') or '?'} ({vor})"
    else:
        letzte_text = "Noch nie geprüft"
    if naechste is None:
        naechste_text = "nächste: sofort"
    elif naechste <= jetzt_zeit:
        ueber = (jetzt_zeit - naechste).days
        naechste_text = f"fällig seit {datum_text(naechste)}" + (f" ({ueber} Tage überfällig)" if ueber >= 1 else "")
    else:
        naechste_text = f"nächste ab {datum_text(naechste)}"

    st = stand.get("status")
    alter = alter_stunden(stand.get("zeit"))
    faellig = naechste is None or naechste <= jetzt_zeit
    zeilen = [f"{letzte_text} · {naechste_text}"]
    if letzte.get("zusammenfassung"):
        zeilen.append("Ergebnis damals: " + str(letzte["zusammenfassung"])[:300])

    if st == "in_arbeit" and alter < K["claimStunden"]:
        zustand = "laeuft"
        zeilen.insert(0, f"Prüfung läuft seit {datum_text(zeitpunkt(stand.get('zeit')), True)} auf {stand.get('host')} "
                         f"(Versuch {stand.get('versuch', 1)}, {stand.get('modell', '?')}, Effort {K['launcher']['effort']})")
    elif st == "fehler" and alter < K["fehlerPauseStunden"]:
        zustand = "blockiert"
        weiter = zeitpunkt(stand.get("zeit"))
        zeilen.insert(0, f"Letzter Versuch gescheitert ({stand.get('grund') or 'ohne Grund'}); neuer Versuch ab "
                         f"{datum_text(weiter + dt.timedelta(hours=K['fehlerPauseStunden']) if weiter else None, True)}")
    elif faellig:
        zustand = "faellig"
        if st == "in_arbeit":
            zeilen.append(f"Hängender Anspruch von {stand.get('host')} (Versuch {stand.get('versuch', 1)}) ist verfallen.")
    else:
        zustand = "aktuell"
    if not online:
        zeilen.append("Stand evtl. veraltet: GitHub nicht erreichbar.")
        if zustand == "faellig":
            zustand = "unbekannt"
    return {
        "zustand": zustand,
        "text": " · ".join(zeilen[:2]) if zustand != "unbekannt" else "Stand unbekannt (GitHub nicht erreichbar) · " + zeilen[0],
        "zeilen": zeilen,
        "eingebaut": datum_text(letzte_zeit) if letzte_zeit else "nie",
        "letzte": letzte,
        "naechste": naechste.isoformat(timespec="minutes") if naechste else None,
        "fingerabdruck": f"{letzte.get('zeit') or 'nie'}|{st or '-'}|{stand.get('zeit') or '-'}",
        "status": st,
    }


# ---------------------------------------------------------------- Auftrag

def aenderungs_befehl(letzte: dict) -> str:
    """git-log-Befehl für alles seit der letzten Prüfung (ab ihrem Repo-Stand, sonst ab ihrem Datum, beim ersten Lauf 30
    Tage), ohne die Buch-Commits unter Werkzeuge/*/daten."""
    pfade = "-- UpdateZentrale UpdaterZentrale-macOS Werkzeuge ':(exclude)Werkzeuge/*/daten'"
    if letzte.get("commit"):
        return f"git log --oneline {letzte['commit']}..origin/main {pfade}"
    z = zeitpunkt(letzte.get("zeit"))
    tage = max(1, (dt.datetime.now().astimezone() - z).days + 1) if z else 30
    return f'git log --oneline --since="{tage} days ago" origin/main {pfade}'


def auftrag_text(modell: str, letzte: dict) -> str:
    skript = "python -X utf8" if IST_WINDOWS else "python3"
    letzte_zeit = zeitpunkt(letzte.get("zeit"))
    ersatz = {
        "host": host(),
        "melden": f"{skript} {SKRIPT} melden",
        "modell": modell,
        "profil": K["launcher"]["profil"],
        "modus": K["launcher"]["modus"],
        "effort": K["launcher"]["effort"],
        "intervall": str(K["intervallTage"]),
        "letzte": (f"{datum_text(letzte_zeit, True)} auf {letzte.get('host')}"
                   + (f" (Repo-Stand {letzte['commit']})" if letzte.get("commit") else "")) if letzte_zeit else "noch nie",
        "heute": dt.date.today().isoformat(),
        "aenderungen": aenderungs_befehl(letzte),
    }
    text = (HIER / "auftrag-vorlage.md").read_text(encoding="utf-8")
    for name, wert in ersatz.items():
        text = text.replace("{{" + name + "}}", wert)
    return text


# ---------------------------------------------------------------- Befehle

def ausgeben(daten: dict, als_json: bool) -> None:
    ziel = os.environ.get("UZOPT_JSON")
    roh = json.dumps(daten, ensure_ascii=False, indent=1)
    if ziel:
        Path(ziel).write_text(roh, encoding="utf-8")
    if als_json:
        print(roh)
    else:
        for z in daten.get("zeilen") or [daten.get("text", "")]:
            print(z)
    print(f"UZOPT_STATUS={daten.get('zustand', 'fehler')}")


def befehl_status(args) -> int:
    """Liest nur (auch beim versteckten Anmeldestart erlaubt)."""
    online = holen() if not args.ohne_holen else True
    ausgeben(lage(stand_lesen(), online), args.json)
    return 0


def anspruch_verfallen(stand: dict) -> bool:
    return stand.get("status") == "in_arbeit" and alter_stunden(stand.get("zeit")) >= K["claimStunden"]


FLASCHENHALS_STAND = "Werkzeuge/flaschenhals-konsolidierer/daten/stand.json"


def konsolidierer_laeuft() -> str:
    """Host, auf dem gerade eine Flaschenhals-Konsolidierung läuft (nicht verfallener Anspruch), sonst "". Beide Sitzungen
    arbeiten an denselben Dateien (Zentrale, Werkzeuge, Versionen), der Optimierer prüft den Konsolidierer sogar selbst."""
    if SIM:
        return os.environ.get("UZOPT_KONSOLIDIERER_HOST", "")
    try:
        if not git("ls-tree", "--name-only", "origin/main", "--", FLASCHENHALS_STAND).split():
            return ""
        fremd = json.loads(git("show", f"origin/main:{FLASCHENHALS_STAND}"))
        stunden = json.loads((HIER.parent / "flaschenhals-konsolidierer" / "konfig.json").read_text(encoding="utf-8"))["claimStunden"]
    except Exception as e:
        log(f"Stand des Flaschenhals-Konsolidierers nicht lesbar ({e}), starte trotzdem")
        return ""
    if fremd.get("status") == "in_arbeit" and alter_stunden(fremd.get("zeit")) < float(stunden):
        return str(fremd.get("host") or "?")
    return ""


PORTIERER_DATEN = "Werkzeuge/updatezentrale-portierer/daten"


def portierer_laeuft() -> str:
    """Host, auf dem gerade ein UpdateZentrale-Portierer (eine der beiden Richtungen) läuft, sonst "". Er ändert dieselben
    Zentralen-Dateien und Versionen; der Portierer wartet seinerseits auf den Optimierer."""
    if SIM:
        return os.environ.get("UZOPT_PORTIERER_HOST", "")
    try:
        stunden = float(json.loads((HIER.parent / "updatezentrale-portierer" / "konfig.json").read_text(encoding="utf-8"))["claimStunden"])
    except Exception as e:
        log(f"Konfig des Portierers nicht lesbar ({e}), starte trotzdem")
        return ""
    for richtung in ("mac-nach-windows", "windows-nach-mac"):
        pfad = f"{PORTIERER_DATEN}/{richtung}.json"
        try:
            if not git("ls-tree", "--name-only", "origin/main", "--", pfad).split():
                continue
            fremd = json.loads(git("show", f"origin/main:{pfad}"))
        except Exception as e:
            log(f"Buch des Portierers ({richtung}) nicht lesbar ({e}), starte trotzdem")
            continue
        if fremd.get("status") == "in_arbeit" and alter_stunden(fremd.get("zeit")) < stunden:
            return f"{fremd.get('host') or '?'} ({richtung})"
    return ""


def anderer_lauf() -> str:
    """„Der <Name> auf <Host>“, solange eine Sitzung läuft, die an denselben Dateien arbeitet, sonst ""."""
    if h := konsolidierer_laeuft():
        return f"Der Flaschenhals-Konsolidierer auf {h}"
    if h := portierer_laeuft():
        return f"Der UpdateZentrale-Portierer auf {h}"
    return ""


def origin_stand() -> str:
    try:
        return git("rev-parse", "--short=9", "origin/main").strip() if not SIM else os.environ.get("UZOPT_COMMIT", "")
    except Exception:
        return ""


def befehl_starten(args) -> int:
    """Beansprucht den Prüflauf und schreibt den Auftrag. Den Launcher startet die Zentrale."""
    online = holen()
    stand = stand_lesen()
    l = lage(stand, online)
    manuell = bool(getattr(args, "manuell", False))
    if manuell and l["zustand"] in ("aktuell", "blockiert"):
        # Franks Knopf „Manuell starten“: Intervall, Ruhezeit und Fehlerpause überspringen. Laufende Sitzungen, die
        # gegenseitige Sperre, offline und der atomare Anspruch gelten weiter.
        l = {**l, "zustand": "faellig"}
    if l["zustand"] == "faellig" and (anderer := anderer_lauf()):
        ausgeben({**l, "gestartet": {"ok": False, "text": f"Nicht gestartet: {anderer} läuft gerade; "
                                                          "der Optimierer startet nach dessen Ende (nächstes Prüfen)."}}, args.json)
        return 0
    if l["zustand"] != "faellig":
        grund = {"aktuell": "nicht fällig", "laeuft": "läuft schon", "blockiert": "pausiert nach Fehlstart",
                 "unbekannt": "GitHub nicht erreichbar"}.get(l["zustand"], l["zustand"])
        ausgeben({**l, "gestartet": {"ok": False, "text": f"Nicht gestartet: {grund}. {l['zeilen'][0]}"}}, args.json)
        return 0
    letzte_vorher = stand.get("letztePruefung")
    if not manuell and anspruch_verfallen(stand) and int(stand.get("versuch") or 0) >= K["maxVersuche"]:
        def pause(akt: dict):
            # Nur pausieren, wenn es noch derselbe verfallene Anspruch ist (keine Meldung dazwischen).
            if akt.get("letztePruefung") != letzte_vorher or not anspruch_verfallen(akt) \
                    or akt.get("zeit") != stand.get("zeit"):
                return "Stand hat sich inzwischen geändert"
            return {**akt, "status": "fehler", "zeit": jetzt(), "grund": f"{K['maxVersuche']} Sitzungen ohne Meldung abgebrochen"}

        ok, grund = stand_schreiben(pause, "UpdateZentrale-Optimierer: Pause nach Fehlstarts")
        text = "Pausiert: mehrere Sitzungen ohne Meldung." if ok else f"Nicht übernommen: {grund}"
        ausgeben({**lage(stand_lesen()), "gestartet": {"ok": False, "text": text}}, args.json)
        return 0
    modell = sitzungs_modell()
    gewonnen: dict = {}

    def anspruch(akt: dict):
        # Ein Push, der in die Zeitüberschreitung lief, aber doch ankam: Die nächste Runde sieht den eigenen Anspruch.
        # Unverändert zurückgeben (= gewonnen), sonst hielte er sich selbst für "schon vergeben" und blockierte 12 Stunden.
        if gewonnen.get("zeit") and akt.get("status") == "in_arbeit" and akt.get("host") == host() \
                and akt.get("zeit") == gewonnen["zeit"]:
            return akt
        # In jeder Runde gegen das eben geholte Buch: Der Push gelingt nur, wenn origin/main seither unverändert ist. So
        # können zwei Karten desselben Sammellaufs oder zwei Rechner nicht gleichzeitig beanspruchen.
        if anderer := anderer_lauf():
            return f"{anderer} läuft gerade"
        if akt.get("letztePruefung") != letzte_vorher:
            return "inzwischen von einem anderen Rechner geprüft"
        if akt.get("status") == "in_arbeit" and not anspruch_verfallen(akt):
            return f"schon vergeben an {akt.get('host')}"
        versuch = 1 if manuell else (int(akt.get("versuch") or 0) if akt.get("status") in ("in_arbeit", "frei") else 0) + 1
        if versuch > K["maxVersuche"]:
            return "zu viele Fehlstarts"
        gewonnen["versuch"] = versuch
        gewonnen["zeit"] = jetzt()
        return {**akt, "status": "in_arbeit", "host": host(), "zeit": gewonnen["zeit"], "versuch": versuch, "modell": modell, "grund": "",
                "basis": origin_stand()}

    ok, grund = stand_schreiben(anspruch, f"UpdateZentrale-Optimierer: Prüflauf beansprucht von {host()}")
    if not ok:
        ausgeben({**lage(stand_lesen()), "gestartet": {"ok": False, "text": f"Nicht übernommen: {grund}"}}, args.json)
        return 0
    versuch = gewonnen.get("versuch", 1)
    auftraege = zustand_ordner() / "auftraege"
    auftraege.mkdir(exist_ok=True)
    datei = auftraege / f"uzoptimierer-{dt.datetime.now():%Y%m%d-%H%M%S}.md"
    datei.write_text(auftrag_text(modell, letzte_vorher or {}), encoding="utf-8")
    log(f"Beansprucht (Versuch {versuch}); Auftrag {datei}")
    daten = lage(stand_lesen())
    daten["zustand"] = "gestartet"
    daten["gestartet"] = {"ok": True, "auftrag": str(datei), "modell": modell, "profil": K["launcher"]["profil"],
                          "modus": K["launcher"]["modus"], "effort": K["launcher"]["effort"],
                          "name": "UpdateZentrale-Optimierer", "text": f"Prüflauf beansprucht (Versuch {versuch})"}
    ausgeben(daten, args.json)
    return 0


def befehl_melden(args) -> int:
    def meldung(akt: dict):
        # Geprüft ist der Stand beim Anspruch, nicht der beim Melden: Was andere Sitzungen während des Laufs pushen, fehlte
        # sonst im git-log-Befehl des nächsten Auftrags und bliebe für immer ungeprüft.
        commit = akt.get("basis") or origin_stand()
        fremd = akt.get("status") == "in_arbeit" and akt.get("host") and not ist_eigener(akt["host"]) and not anspruch_verfallen(akt)
        if fremd:
            # Unser Anspruch ist verfallen, ein anderer Rechner hat neu beansprucht: dessen laufenden Anspruch nicht
            # überschreiben. Ein erledigter Lauf zählt trotzdem (der andere meldet seinen später selbst).
            if args.ergebnis != "erledigt":
                return "Anspruch inzwischen bei " + str(akt.get("host"))
            return {**akt, "letztePruefung": {"zeit": jetzt(), "host": host(), "zusammenfassung": args.zusammenfassung, "commit": commit}}
        neu = {**akt, "status": args.ergebnis, "zeit": jetzt(), "grund": args.grund, "gemeldetVon": host()}
        if args.ergebnis == "erledigt":
            neu["letztePruefung"] = {"zeit": jetzt(), "host": host(), "zusammenfassung": args.zusammenfassung, "commit": commit}
            neu["versuch"] = 0
        return neu

    ok, grund = stand_schreiben(meldung, f"UpdateZentrale-Optimierer: {args.ergebnis} ({host()})")
    print(f"UZOPT_STATUS={'gemeldet' if ok else 'fehler'} {grund}")
    return 0 if ok else 1


def befehl_freigeben(args) -> int:
    """Gibt den eigenen Anspruch zurück (Launcher-Start gescheitert): der Lauf ist sofort wieder fällig, der Versuch zählt
    nicht. Einen Anspruch eines anderen Rechners oder einen inzwischen gemeldeten Lauf fasst es nie an."""
    def freigabe(akt: dict):
        if akt.get("status") != "in_arbeit" or not ist_eigener(akt.get("host")):
            return "nichts eigenes beansprucht"
        return {**akt, "status": "frei", "zeit": jetzt(), "grund": args.grund, "versuch": max(0, int(akt.get("versuch") or 1) - 1)}

    ok, grund = stand_schreiben(freigabe, f"UpdateZentrale-Optimierer: Anspruch zurückgegeben ({args.grund or 'Start gescheitert'})")
    print(f"UZOPT_STATUS={'freigegeben' if ok else 'unveraendert'} {grund}")
    return 0 if ok or grund == "nichts eigenes beansprucht" else 1


def main(argv=None) -> int:
    p = argparse.ArgumentParser(description="UpdateZentrale-Optimierer der Update-Zentralen")
    u = p.add_subparsers(dest="befehl", required=True)
    for name in ("pruefen", "status", "starten"):
        s = u.add_parser(name)
        if name == "starten":
            s.add_argument("--manuell", action="store_true", help="Knopf „Manuell starten“: ohne Intervall und Pause")
        s.add_argument("--json", action="store_true")
        s.add_argument("--ohne-holen", action="store_true")
    m = u.add_parser("melden")
    m.add_argument("--ergebnis", required=True, choices=["erledigt", "fehler"])
    m.add_argument("--zusammenfassung", default="")
    m.add_argument("--grund", default="")
    f = u.add_parser("freigeben")
    f.add_argument("--grund", default="")
    args = p.parse_args(argv)
    try:
        return {"pruefen": befehl_status, "status": befehl_status, "starten": befehl_starten, "melden": befehl_melden,
                "freigeben": befehl_freigeben}[args.befehl](args)
    except Exception as e:  # die Karte braucht immer eine Statuszeile
        log(f"Fehler: {e}")
        ausgeben({"zustand": "fehler", "text": f"UpdateZentrale-Optimierer: {e}", "zeilen": [f"Fehler: {e}"]}, False)
        return 1


if __name__ == "__main__":
    sys.exit(main())
