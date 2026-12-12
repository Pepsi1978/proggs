#!/usr/bin/env python3
"""Flaschenhals-Konsolidierer: prüft einmal pro Woche alle Regeln, die der Skill `session-flaschenhals` aufgestellt hat.

Gemeinsame Logik für beide Update-Zentralen (Windows: UpdateZentrale, Mac: UpdaterZentrale-macOS), Karte
„Session-Flaschenhals-Regel-Konsolidierer“. Läuft auf jedem Rechner (Power-PC, HP-Laptop, Mac), pro Woche aber nur auf einem:

1. Das Buch `daten/stand.json` auf origin/main sagt, wann und wo zuletzt konsolidiert wurde. Fällig ist es, wenn das
   mindestens `intervallTage` her ist (oder nie war). Wer den Rechner ein paar Tage nicht an hatte, bekommt es einfach
   beim nächsten Öffnen der Zentrale angeboten.
2. `starten` beansprucht den Lauf atomar per Push ins Buch (abgelehnter Push = ein anderer Rechner war schneller) und
   schreibt den Auftrag aus `auftrag-vorlage.md`. Die Zentrale startet damit genau eine OpenLauncher-Sitzung: neuestes
   Opus aus OpenLauncher/models.json, Profil minimal, Schnellmodus, Effort max (konfig.json).
3. Die Sitzung meldet am Ende `melden --ergebnis erledigt`; erst das schreibt `letzteKonsolidierung` und schaltet die
   Karte für eine Woche auf „aktuell“. Ein Anspruch ohne Meldung verfällt nach `claimStunden`, nach `maxVersuche`
   Fehlstarts pausiert die Karte `fehlerPauseStunden`.

Befehle: pruefen, status, starten, melden, freigeben. JSON für die Karten in die Datei aus FLASCHENHALS_JSON (oder mit
--json auf stdout); die letzte Zeile FLASCHENHALS_STATUS=… fasst zusammen. Bewusst eigenständig (kein Import aus
Werkzeuge/ki-modelle), damit Umbauten dort diesen Lauf nicht brechen; das Buch schreibt es wie ki_modelle.py, ohne
Arbeitsbaum oder Index des Benutzers anzufassen. Testschalter: FLASCHENHALS_SIM=<ordner> (Buch als Datei dort, kein git),
FLASCHENHALS_MODELS=<models.json> (statt origin/main), FLASCHENHALS_HOST. Läuft mit Python 3.9 (/usr/bin/python3 am Mac).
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
REPO = Path(os.environ.get("FLASCHENHALS_REPO") or HIER.parent.parent).resolve()
DATEN = "Werkzeuge/flaschenhals-konsolidierer/daten"
SKRIPT = "Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py"
MODELS_JSON = "OpenLauncher/models.json"
STAND = "stand.json"
SIM = os.environ.get("FLASCHENHALS_SIM") or ""
IST_WINDOWS = os.name == "nt"
OHNE_FENSTER = 0x08000000 if IST_WINDOWS else 0
ERSATZ_MODELL = "claude-opus-5-5[1m]"
K = json.loads((HIER / "konfig.json").read_text(encoding="utf-8"))
WOCHENTAGE = ["Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"]


def jetzt() -> str:
    return dt.datetime.now().astimezone().isoformat(timespec="seconds")


def host() -> str:
    return os.environ.get("FLASCHENHALS_HOST") or socket.gethostname()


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
        p = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "FlaschenhalsKonsolidierer"
    else:
        p = Path.home() / "Library/Application Support/FlaschenhalsKonsolidierer"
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
    try:
        git("fetch", "--quiet", "origin", "main", zeit=180)
        return True
    except Exception as e:  # offline: mit dem letzten bekannten Stand weiter, die Karte sagt es
        log(f"fetch fehlgeschlagen: {e}")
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
        return {}  # noch kein Buch: nie konsolidiert
    return json.loads(git("show", f"origin/main:{DATEN}/{STAND}"))


def stand_schreiben(neu: dict, nachricht: str, bedingung=None) -> tuple[bool, str]:
    """Schreibt das Buch per eigenem Index und commit-tree auf origin/main und pusht. Abgelehnt = ein anderer Rechner war
    schneller -> neu holen, Bedingung neu prüfen. Arbeitsbaum und Index des Benutzers bleiben unberührt."""
    roh = json.dumps(neu, ensure_ascii=False, indent=1) + "\n"
    if SIM:
        if bedingung is not None:
            frei, grund = bedingung(stand_lesen())
            if not frei:
                return False, grund
        ordner = Path(SIM) / "daten"
        ordner.mkdir(parents=True, exist_ok=True)
        (ordner / STAND).write_text(roh, encoding="utf-8")
        return True, "ok"
    for versuch in range(5):
        if versuch:
            time.sleep(1 + versuch)
        if not holen() and versuch == 0:
            return False, "offline"
        basis = git("rev-parse", "origin/main").strip()
        if bedingung is not None:
            frei, grund = bedingung(stand_lesen())
            if not frei:
                return False, grund
        fd, index = tempfile.mkstemp(prefix="fk-index-")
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
        r = subprocess.run(["git", "-C", str(REPO), "push", "--quiet", "origin", f"{commit}:refs/heads/main"],
                           capture_output=True, text=True, encoding="utf-8", errors="replace", creationflags=OHNE_FENSTER,
                           timeout=180, env={**os.environ, "GIT_TERMINAL_PROMPT": "0"})
        if r.returncode == 0:
            git("fetch", "--quiet", "origin", "main", pruefen=False)
            return True, "ok"
        log(f"Push ins Buch abgelehnt (Versuch {versuch + 1}): {(r.stderr or '').strip()[:200]}")
    return False, "Push ins Buch fünfmal abgelehnt"


# ---------------------------------------------------------------- Sitzungsmodell

def sitzungs_modell() -> str:
    """Das neueste sichtbare Opus der Anthropic-Gruppe aus OpenLauncher/models.json (origin/main), so wie der Launcher es
    führt (mit [1m]). Kommt ein höheres Opus dazu (der KI-Modell-Updater trägt es dort ein), nimmt der Lauf es von selbst."""
    try:
        ersatz = os.environ.get("FLASCHENHALS_MODELS")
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
    letzte = stand.get("letzteKonsolidierung") or {}
    letzte_zeit = zeitpunkt(letzte.get("zeit"))
    jetzt_zeit = dt.datetime.now().astimezone()
    naechste = letzte_zeit + dt.timedelta(days=K["intervallTage"]) if letzte_zeit else None
    if letzte_zeit:
        tage = (jetzt_zeit - letzte_zeit).days
        vor = "heute" if tage == 0 else ("gestern" if tage == 1 else f"vor {tage} Tagen")
        letzte_text = f"Letzte Konsolidierung: {datum_text(letzte_zeit, True)} auf {letzte.get('host') or '?'} ({vor})"
    else:
        letzte_text = "Noch nie konsolidiert"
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
        zeilen.insert(0, f"Konsolidierung läuft seit {datum_text(zeitpunkt(stand.get('zeit')), True)} auf {stand.get('host')} "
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
        "fingerabdruck": str(letzte.get("zeit") or "nie"),
        "status": st,
    }


# ---------------------------------------------------------------- Auftrag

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
    }
    text = (HIER / "auftrag-vorlage.md").read_text(encoding="utf-8")
    for name, wert in ersatz.items():
        text = text.replace("{{" + name + "}}", wert)
    return text


# ---------------------------------------------------------------- Befehle

def ausgeben(daten: dict, als_json: bool) -> None:
    ziel = os.environ.get("FLASCHENHALS_JSON")
    roh = json.dumps(daten, ensure_ascii=False, indent=1)
    if ziel:
        Path(ziel).write_text(roh, encoding="utf-8")
    if als_json:
        print(roh)
    else:
        for z in daten.get("zeilen") or [daten.get("text", "")]:
            print(z)
    print(f"FLASCHENHALS_STATUS={daten.get('zustand', 'fehler')}")


def befehl_status(args) -> int:
    """Liest nur (auch beim versteckten Anmeldestart erlaubt)."""
    online = holen() if not args.ohne_holen else True
    ausgeben(lage(stand_lesen(), online), args.json)
    return 0


def befehl_starten(args) -> int:
    """Beansprucht den Wochenlauf und schreibt den Auftrag. Den Launcher startet die Zentrale."""
    online = holen()
    stand = stand_lesen()
    l = lage(stand, online)
    if l["zustand"] != "faellig":
        grund = {"aktuell": "nicht fällig", "laeuft": "läuft schon", "blockiert": "pausiert nach Fehlstart",
                 "unbekannt": "GitHub nicht erreichbar"}.get(l["zustand"], l["zustand"])
        ausgeben({**l, "gestartet": {"ok": False, "text": f"Nicht gestartet: {grund}. {l['zeilen'][0]}"}}, args.json)
        return 0
    versuch = (int(stand.get("versuch") or 0) if stand.get("status") == "in_arbeit" else 0) + 1
    if versuch > K["maxVersuche"]:
        stand_schreiben({**stand, "status": "fehler", "zeit": jetzt(), "grund": f"{K['maxVersuche']} Sitzungen ohne Meldung abgebrochen"},
                        "Flaschenhals-Konsolidierer: Pause nach Fehlstarts")
        ausgeben({**lage(stand_lesen()), "gestartet": {"ok": False, "text": "Pausiert: mehrere Sitzungen ohne Meldung."}}, args.json)
        return 0
    modell = sitzungs_modell()
    anspruch = {**stand, "status": "in_arbeit", "host": host(), "zeit": jetzt(), "versuch": versuch, "modell": modell, "grund": ""}
    letzte_vorher = stand.get("letzteKonsolidierung")

    def frei(aktuell: dict) -> tuple[bool, str]:
        if aktuell.get("letzteKonsolidierung") != letzte_vorher:
            return False, "inzwischen von einem anderen Rechner konsolidiert"
        if aktuell.get("status") == "in_arbeit" and alter_stunden(aktuell.get("zeit")) < K["claimStunden"]:
            return False, f"schon vergeben an {aktuell.get('host')}"
        return True, ""

    ok, grund = stand_schreiben(anspruch, f"Flaschenhals-Konsolidierer: Wochenlauf beansprucht von {host()}", frei)
    if not ok:
        ausgeben({**lage(stand_lesen()), "gestartet": {"ok": False, "text": f"Nicht übernommen: {grund}"}}, args.json)
        return 0
    auftraege = zustand_ordner() / "auftraege"
    auftraege.mkdir(exist_ok=True)
    datei = auftraege / f"flaschenhals-{dt.datetime.now():%Y%m%d-%H%M%S}.md"
    datei.write_text(auftrag_text(modell, letzte_vorher or {}), encoding="utf-8")
    log(f"Beansprucht (Versuch {versuch}); Auftrag {datei}")
    daten = lage(stand_lesen())
    daten["zustand"] = "gestartet"
    daten["gestartet"] = {"ok": True, "auftrag": str(datei), "modell": modell, "profil": K["launcher"]["profil"],
                          "modus": K["launcher"]["modus"], "effort": K["launcher"]["effort"],
                          "name": "UpdateZentrale: Flaschenhals-Konsolidierer", "text": f"Wochenlauf beansprucht (Versuch {versuch})"}
    ausgeben(daten, args.json)
    return 0


def befehl_melden(args) -> int:
    holen()
    stand = stand_lesen()
    neu = {**stand, "status": args.ergebnis, "zeit": jetzt(), "grund": args.grund, "gemeldetVon": host()}
    if args.ergebnis == "erledigt":
        try:
            commit = git("rev-parse", "--short=9", "origin/main").strip() if not SIM else ""
        except Exception:
            commit = ""
        neu["letzteKonsolidierung"] = {"zeit": jetzt(), "host": host(), "zusammenfassung": args.zusammenfassung, "commit": commit}
        neu["versuch"] = 0
    ok, grund = stand_schreiben(neu, f"Flaschenhals-Konsolidierer: {args.ergebnis} ({host()})")
    print(f"FLASCHENHALS_STATUS={'gemeldet' if ok else 'fehler'} {grund}")
    return 0 if ok else 1


def befehl_freigeben(args) -> int:
    """Gibt den Anspruch zurück (Launcher-Start gescheitert): der Lauf ist sofort wieder fällig, der Versuch zählt nicht."""
    holen()
    stand = stand_lesen()
    if stand.get("status") != "in_arbeit":
        print("FLASCHENHALS_STATUS=freigegeben nichts beansprucht")
        return 0
    neu = {**stand, "status": "frei", "zeit": jetzt(), "grund": args.grund, "versuch": max(0, int(stand.get("versuch") or 1) - 1)}
    ok, grund = stand_schreiben(neu, f"Flaschenhals-Konsolidierer: Anspruch zurückgegeben ({args.grund or 'Start gescheitert'})")
    print(f"FLASCHENHALS_STATUS={'freigegeben' if ok else 'fehler'} {grund}")
    return 0 if ok else 1


def main(argv=None) -> int:
    p = argparse.ArgumentParser(description="Flaschenhals-Konsolidierer der Update-Zentralen")
    u = p.add_subparsers(dest="befehl", required=True)
    for name in ("pruefen", "status", "starten"):
        s = u.add_parser(name)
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
        ausgeben({"zustand": "fehler", "text": f"Flaschenhals-Konsolidierer: {e}", "zeilen": [f"Fehler: {e}"]}, False)
        return 1


if __name__ == "__main__":
    sys.exit(main())
