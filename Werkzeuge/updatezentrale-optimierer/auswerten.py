#!/usr/bin/env python3
"""Wertet die Protokolle der Update-Zentrale dieses Rechners aus (Windows und Mac), nur lesend, unter 10 s.

Aufruf: python -X utf8 Werkzeuge/updatezentrale-optimierer/auswerten.py [--seit JJJJ-MM-TT] [--pfad N]
Ohne --seit ab der letzten Prüfung laut daten/stand.json (origin/main). Ausgabe:
1. Updates: Zahl je Ergebnis, jeder Lauf ohne Erfolg mit Grund, Dauer je Karte.
2. Sammelläufe ohne Abschlusszeile (App mitten im Lauf beendet).
3. Prüfläufe aller Karten: Median, p90, max; langsamste Karten im Prüflauf; Befehle nach Gesamtzeit (nur Windows).
4. Kritischer Pfad der letzten N Prüfläufe (nur Windows): wann das Repo fertig war, welche Karte zuletzt.
Median und p90 sind der Vorher-Stand für den Bericht.
"""
from __future__ import annotations

import argparse
import collections
import datetime as dt
import glob
import json
import os
import re
import statistics
import subprocess
import sys
from pathlib import Path

HIER = Path(__file__).resolve().parent
WINDOWS = os.name == "nt"
LOGS = (Path(os.environ.get("LOCALAPPDATA", "")) / "UpdateZentrale" / "logs" if WINDOWS
        else Path.home() / "Library/Application Support/UpdaterZentrale/logs")
OHNE_ERFOLG = ("Erfolgreich", "Bereits aktuell")
ALLE_KARTEN = ("startpruefung", "sammelpruefung", "gesamtpruefung")


def zeit(text: str) -> dt.datetime:
    # .NET schreibt sieben Nachkommastellen, Python 3.9 liest höchstens sechs.
    t = re.sub(r"(\.\d{6})\d+", r"\1", str(text)).replace("Z", "+00:00")
    z = dt.datetime.fromisoformat(t)
    return z if z.tzinfo else z.astimezone()


def zeilen(datei: Path):
    try:
        with open(datei, encoding="utf-8-sig", errors="replace") as f:
            for z in f:
                try:
                    yield json.loads(z)
                except ValueError:
                    continue
    except OSError:
        return


def letzte_pruefung() -> dt.datetime:
    try:
        roh = subprocess.run(["git", "-C", str(HIER.parent.parent), "show",
                              "origin/main:Werkzeuge/updatezentrale-optimierer/daten/stand.json"], capture_output=True, timeout=30).stdout
        return zeit(json.loads(roh.decode("utf-8"))["letztePruefung"]["zeit"])
    except Exception:
        return dt.datetime.now().astimezone() - dt.timedelta(days=30)


def kennzahlen(werte: list[float]) -> str:
    w = sorted(werte)
    return f"Median {statistics.median(w):.1f} s, p90 {w[min(len(w) - 1, int(len(w) * .9))]:.1f} s, max {w[-1]:.1f} s (n={len(w)})" if w else "keine"


def ereignis(o: dict) -> dict:
    """Beide Diagnoseformate auf gemeinsame Felder: zeit, art, ende, dauer (s), programm, vorgang, eltern, daten."""
    if "typ" in o:  # Windows
        return {"zeit": zeit(o["zeit"]), "typ": o["typ"], "art": o.get("vorgangsart"), "dauer": (o.get("dauerMs") or 0) / 1000,
                "programm": o.get("programm"), "vorgang": o.get("vorgang"), "eltern": o.get("eltern"), "daten": o.get("daten") or {},
                "text": o.get("meldung") or ""}
    art, _, teil = str(o.get("Art", "")).rpartition(".")
    k = o.get("Kontext") or {}
    return {"zeit": zeit(o["Zeit"]), "typ": "vorgang." + teil if o.get("Bereich") == "vorgang" else str(o.get("Art")), "art": art or None,
            "dauer": (k.get("dauerMs") or 0) / 1000, "programm": k.get("programm"), "vorgang": None, "eltern": None, "daten": k,
            "text": o.get("Text") or ""}


def updates(seit: dt.datetime) -> None:
    laeufe = [o for o in zeilen(LOGS / "verlauf.jsonl") if zeit(o["Zeit"]) >= seit]
    name = lambda o: o.get("ErgebnisText") or str(o.get("Ergebnis"))
    print(f"\n== Updates seit {seit:%d.%m.%Y %H:%M}: {len(laeufe)} Läufe, "
          + ", ".join(f"{n}× {k}" for k, n in collections.Counter(map(name, laeufe)).most_common()))
    for o in laeufe:
        if name(o) not in OHNE_ERFOLG:
            print(f"  {zeit(o['Zeit']).astimezone():%d.%m. %H:%M} {o['ProgrammId']}: {name(o)} – {' / '.join((o.get('Meldung') or '').split(chr(10)))[:220]}")
    dauer = collections.defaultdict(list)
    for o in laeufe:
        dauer[o["ProgrammId"]].append(o.get("DauerSekunden") or 0)
    print("  Dauer je Karte: " + ", ".join(f"{k} {statistics.median(v):.0f} s" + (f" (×{len(v)})" if len(v) > 1 else "")
                                          for k, v in sorted(dauer.items(), key=lambda t: -sum(t[1]))[:15]))
    offen: dict = {}
    for o in zeilen(LOGS / "sammellaeufe.jsonl"):
        if o.get("ereignis") in ("plan", "fortsetzung"):
            offen[o["sammelId"]] = o["zeit"]
        elif o.get("ereignis") in ("abgeschlossen", "abgebrochen"):
            offen.pop(o["sammelId"], None)
    rest = [f"{k} ({zeit(v):%d.%m. %H:%M})" for k, v in offen.items() if zeit(v) >= seit]
    print("  Sammelläufe ohne Abschlusszeile: " + (", ".join(rest) or "keine"))


def pruefungen(seit: dt.datetime, pfade: int) -> None:
    ev = []
    for datei in sorted(glob.glob(str(LOGS / "diagnose-*.jsonl"))):
        if Path(datei).name[9:19] >= f"{seit:%Y-%m-%d}":
            ev += [e for e in map(ereignis, zeilen(Path(datei))) if e["zeit"] >= seit]
    beginn = {e["vorgang"]: e for e in ev if e["typ"] == "vorgang.beginn" and e["vorgang"]}
    ganze = [e for e in ev if e["typ"] == "vorgang.ende" and e["art"] in ALLE_KARTEN and e["dauer"]]
    print("\n== Prüfläufe aller Karten: " + kennzahlen([e["dauer"] for e in ganze]))
    for monat_tag, gruppe in sorted(collections.Counter(f"{e['zeit'].astimezone():%d.%m.}" for e in ganze).items()):
        print(f"  {monat_tag} {gruppe}×: " + kennzahlen([e["dauer"] for e in ganze if f"{e['zeit'].astimezone():%d.%m.}" == monat_tag]))
    ids = {e["vorgang"] for e in ganze if e["vorgang"]}
    karten = collections.defaultdict(list)
    for e in ev:
        if e["typ"] == "vorgang.ende" and e["art"] == "pruefung" and e["programm"]:
            eltern = beginn.get(e["vorgang"], {}).get("eltern") or e["eltern"]
            if not ids or eltern in ids:
                karten[e["programm"]].append(e["dauer"])
    print("  langsamste Karten (Median/max): " + ", ".join(f"{k} {statistics.median(v):.1f}/{max(v):.1f}"
          for k, v in sorted(karten.items(), key=lambda t: -statistics.median(t[1]))[:12]))

    befehl_beginn = {e["daten"].get("befehl"): e for e in ev if e["typ"] == "befehl.beginn"}
    befehle = collections.defaultdict(list)
    lauf = []
    for e in ev:
        b = befehl_beginn.get(e["daten"].get("befehl")) if e["typ"] == "befehl.ende" else None
        if b is None:
            continue
        kurz = re.sub(r"UpdateZentrale - [\w-]+", "UpdateZentrale - <id>", str(b["daten"].get("argumente") or ""))
        kurz = f"{Path(str(b['daten'].get('datei'))).name} {re.sub(r'[A-Za-z]:[^ ]*[/' + chr(92) * 2 + ']', '', kurz)[:70]}"
        befehle[kurz].append(e["dauer"])
        lauf.append((b["zeit"], e["zeit"], kurz, e["programm"] or "-"))
    if befehle:
        print("\n== Befehle nach Gesamtzeit")
        for k, v in sorted(befehle.items(), key=lambda t: -sum(t[1]))[:20]:
            print(f"  {sum(v):6.0f} s  {len(v):5}×  Median {statistics.median(v):5.2f}  max {max(v):5.1f}  {k}")

    for e in [x for x in ganze if x["vorgang"]][-pfade:] if pfade else []:
        a = beginn.get(e["vorgang"])
        if a is None:
            continue
        t0, t1 = a["zeit"], e["zeit"]
        repo = [f"{(x['zeit'] - t0).total_seconds():.1f}" for x in ev if x["typ"] == "repo.abgleich" and t0 <= x["zeit"] <= t1]
        enden = sorted(((x["zeit"] - t0).total_seconds(), x["programm"]) for x in ev if x["typ"] == "vorgang.ende" and x["art"] == "pruefung"
                       and x["programm"] and beginn.get(x["vorgang"], {}).get("eltern") == e["vorgang"])
        print(f"\n== {t0.astimezone():%d.%m. %H:%M:%S} {e['art']} {e['dauer']:.1f} s; Repo fertig bei {', '.join(repo) or '-'} s; zuletzt: "
              + ", ".join(f"{p} {s:.1f}" for s, p in enden[::-1][:6]))
        for b0, b1, kurz, p in sorted((x for x in lauf if t0 <= x[0] and x[1] <= t1), key=lambda x: x[0] - x[1])[:6]:
            print(f"     {(b0 - t0).total_seconds():5.1f}–{(b1 - t0).total_seconds():5.1f} s  {kurz} [{p}]")


def main() -> int:
    p = argparse.ArgumentParser(description="Protokolle der Update-Zentrale auswerten (nur lesend)")
    p.add_argument("--seit", help="JJJJ-MM-TT, sonst seit der letzten Prüfung")
    p.add_argument("--pfad", type=int, default=4, help="kritischer Pfad der letzten N Prüfläufe")
    args = p.parse_args()
    seit = dt.datetime.fromisoformat(args.seit).astimezone() if args.seit else letzte_pruefung()
    if not LOGS.is_dir():
        print(f"Keine Protokolle unter {LOGS}")
        return 1
    updates(seit)
    pruefungen(seit, args.pfad)
    return 0


if __name__ == "__main__":
    sys.exit(main())
