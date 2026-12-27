#!/usr/bin/env python3
"""Wertet die Protokolle der Update-Zentrale dieses Rechners aus (Windows und Mac), nur lesend, unter 10 s.

Aufruf: python -X utf8 Werkzeuge/updatezentrale-optimierer/auswerten.py [--seit JJJJ-MM-TT] [--pfad N]
Ohne --seit ab der letzten Prüfung laut daten/stand.json (origin/main). Ausgabe:
1. Updates: Zahl je Ergebnis, jeder Lauf ohne Erfolg mit Grund, Dauer je Karte.
2. Sammelläufe ohne Abschlusszeile (App mitten im Lauf beendet).
3. Probleme: alles, was nicht klappte, je Ursache einmal mit Zahl, erstem und letztem Mal, Befehl, Exit-Code und Ausgabe-Ende. Quelle ist
   logs/probleme.jsonl (Zentrale seit 1.3.183, bleibt über die 30 Tage der Tagesprotokolle hinaus), für die Zeit davor die Diagnose.
   Dazu Fehlerzeilen aus den verlauf.log der Sitzungs-Werkzeuge (KI-Modelle, Jarvis-Verteilung, Konsolidierer, Portierer, Optimierer).
4. Prüfläufe aller Karten: Median, p90, max, sichtbarer und versteckter Start getrennt (logs/prueflaeufe.jsonl); langsamste Karten im
   Prüflauf; Befehle nach Gesamtzeit (nur Windows).
5. Kritischer Pfad der letzten N Prüfläufe (nur Windows): wann das Repo fertig war, welche Karte zuletzt.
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
WERKZEUGE = ("KiModelle", "JarvisVerteilung", "FlaschenhalsKonsolidierer", "UpdateZentralePortierer", "UpdateZentraleOptimierer")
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
                "schwere": o.get("schwere"), "programm": o.get("programm"), "vorgang": o.get("vorgang"), "eltern": o.get("eltern"), "daten": o.get("daten") or {},
                "text": o.get("meldung") or ""}
    art, _, teil = str(o.get("Art", "")).rpartition(".")
    k = o.get("Kontext") or {}
    return {"zeit": zeit(o["Zeit"]), "typ": "vorgang." + teil if o.get("Bereich") == "vorgang" else str(o.get("Art")), "art": art or None,
            "schwere": str(o.get("Schwere", "")).lower(), "dauer": (k.get("dauerMs") or 0) / 1000, "programm": k.get("programm"), "vorgang": None, "eltern": None, "daten": k,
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


def ist_problem(e: dict) -> bool:
    """Wie Problemprotokoll.IstProblem in der Zentrale, für Tage vor probleme.jsonl."""
    if e["typ"] in ("provider.pruefen.ende", "provider.aktualisieren.ende", "kette.urteil"):
        return False
    if e["typ"] == "befehl.ende":
        return e["schwere"] == "fehler"
    return e["schwere"] in ("warnung", "fehler")


def probleme(seit: dt.datetime, ev: list[dict]) -> None:
    gruppen: dict = {}

    def dazu(schluessel, z, text, zusatz=""):
        g = gruppen.setdefault(schluessel, {"n": 0, "erst": z, "text": "", "zusatz": ""})
        g["n"] += 1
        g["erst"], g["letzt"] = min(g["erst"], z), max(g.get("letzt", z), z)
        g["text"], g["zusatz"] = g["text"] or text, g["zusatz"] or zusatz

    anfang = None
    for o in zeilen(LOGS / "probleme.jsonl"):
        z = zeit(o["zeit"])
        anfang = anfang or z
        if z >= seit:
            kopf = f"{o.get('programm') or o.get('bereich') or ''} {o.get('typ') or ''}: {o.get('meldung')}" if o.get("meldung") else ""
            zusatz = f"{o.get('befehl')} → {o.get('exitCode')}: {(o.get('auszug') or '')[-300:]}" if o.get("befehl") else ""
            dazu(o["schluessel"], z, kopf, zusatz)
    for e in ev:
        if ist_problem(e) and (anfang is None or e["zeit"] < anfang):
            kern = re.sub(r"\d+", "#", re.sub(r"\b[0-9a-f]{7,40}\b", "#", e["text"].lower()))[:200]
            dazu((e["typ"], e["programm"], kern), e["zeit"], f"{e['programm'] or ''} {e['typ']}: {e['text']}")
    print(f"\n== Probleme: {len(gruppen)} verschiedene, {sum(g['n'] for g in gruppen.values())} Vorkommen")
    for g in sorted(gruppen.values(), key=lambda g: (-g["n"], g["erst"]))[:40]:
        print(f"  {g['n']:3}×  {g['erst'].astimezone():%d.%m. %H:%M}–{g['letzt'].astimezone():%d.%m. %H:%M}  " + " / ".join(g["text"].split("\n"))[:260])
        if g["zusatz"]:
            print("        " + " / ".join(g["zusatz"].split("\n"))[:420])

    basis = Path(os.environ.get("LOCALAPPDATA", "")) if WINDOWS else Path.home() / "Library/Application Support"
    for name in WERKZEUGE:
        try:
            text = (basis / name / "verlauf.log").read_text(encoding="utf-8", errors="replace")
        except OSError:
            continue
        for zeile in text.splitlines():
            try:
                z = zeit(zeile.split(" ", 1)[0])
            except ValueError:
                continue
            if z >= seit and re.search(r"(?i)fehl|gescheit|abgelehnt|abgebrochen|nicht |error|exception|zeitlimit", zeile):
                print(f"  {name}: {zeile[:240]}")


def ereignisse(seit: dt.datetime) -> list[dict]:
    ev = []
    for datei in sorted(glob.glob(str(LOGS / "diagnose-*.jsonl"))):
        if Path(datei).name[9:19] >= f"{seit:%Y-%m-%d}":
            ev += [e for e in map(ereignis, zeilen(Path(datei))) if e["zeit"] >= seit]
    return ev


def pruefungen(seit: dt.datetime, pfade: int, ev: list[dict]) -> None:
    laeufe = [o for o in zeilen(LOGS / "prueflaeufe.jsonl") if zeit(o["zeit"]) >= seit]
    for art, wahl in (("sichtbar", False), ("versteckt nach der Anmeldung", True)):
        if werte := [o["dauerMs"] / 1000 for o in laeufe if bool(o.get("hintergrund")) is wahl]:
            print(f"\n== Prüfläufe {art} (prueflaeufe.jsonl): " + kennzahlen(werte))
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
    ev = ereignisse(seit)
    updates(seit)
    probleme(seit, ev)
    pruefungen(seit, args.pfad, ev)
    return 0


if __name__ == "__main__":
    sys.exit(main())
