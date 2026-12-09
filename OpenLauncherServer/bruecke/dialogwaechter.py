"""Dialogwächter des Servers: erkennt CLI-Sitzungen in tmux, die an einer interaktiven Abfrage stehen (Ordner vertrauen, Ja/Nein,
Freigabe, Enter, Kennwort), und meldet den vollständigen Stand an den Jarvis-Relay (POST /pc/dialoge, Rechner 10.8.0.1). Jarvis sagt es
an und öffnet auf Ja die Server-Konsole. Gegenstück zu den Wächtern an Mac und Windows (Jarvis/werkzeuge/…/dialogwaechter.*).

Bestätigt nie etwas und schreibt nie in eine Sitzung. Rückfragen über AskUserQuestion meldet schon der Hook als Rückfrage: ausgenommen.
Gemeldet erst, wenn dieselbe Abfrage seit VERWEIL_S auf dem Bildschirm steht, und erst als geschlossen gezählt, wenn sie KARENZ_DURCHGAENGE
Durchgänge in Folge fehlt (die Statuszeile zeichnet sich minütlich neu). Ja/Nein-, Kennwort- und Enter-Abfragen zählen nur in der letzten
Zeile und am Zeilenende (eine beantwortete Frage im Verlauf zählt nicht); die Abfragen der CLI-Oberflächen (Ordner vertrauen, Freigabe) nur,
solange eine Claude-Sitzung nicht als „wartet“ (Zug zu Ende) gilt. Text nur die Abfragezeile, nie bei Kennwortabfragen.
Läuft als Faden der Server-Brücke (server_bruecke.py) und startet mit ihr bei jeder neuen Fassung neu.
"""
from __future__ import annotations

import json
import re
import time
import urllib.error
import urllib.request

import launcher

ADRESSE = "10.8.0.1"
ABSTAND_S = 5
VERWEIL_S = 10
KARENZ_DURCHGAENGE = 3
PULS_S = 30
HINWEIS_MAX = 160

# (Muster, Beschreibung, Schutz, nur letzte Zeile). Zeilenabfragen der Shell zählen nur in der letzten Zeile und am Zeilenende.
MUSTER = [
    (re.compile(r"(?i)(passwor[dt]|passphrase|kennwort|\bpin\b)[^\n]{0,30}:\s*$"), "eine Kennwortabfrage", "kennwort_app", True),
    (re.compile(r"(\[(y|Y)/(n|N)\]|\((y|Y)/(n|N)\)|\[(j|J)/(n|N)\]|\(yes/no\)|\[yes/no\])\s*[:?]?\s*$"), "eine Ja/Nein-Abfrage", "", True),
    (re.compile(r"(?i)(press (enter|return|any key) to continue|drücke enter|weiter mit enter)\W*$"), "eine Eingabeaufforderung", "", True),
    (re.compile(r"(?i)trust this folder|do you trust|trust the (files|contents|authors)|ordner vertrauen"), "eine Vertrauensabfrage für den Projektordner", "", False),
    (re.compile(r"(?i)do you want to (proceed|continue|make this edit|create|run|allow)|❯\s*1\.\s*yes"), "eine Freigabe-Abfrage", "", False),
]
VERTRAULICH = re.compile(r"(?i)passw|kennwort|\bpin\b|token|geheim|secret|api[- ]?key|zugangsdaten|\btan\b|iban")


def _fnv(s: str) -> str:
    h = 0xcbf29ce484222325
    for b in s.encode("utf-8"):
        h = ((h ^ b) * 0x100000001b3) & 0xFFFFFFFFFFFFFFFF
    return format(h, "x")


def _fragt_hook(name: str) -> bool:
    """Steht die Sitzung an AskUserQuestion, kennt Frank die Frage schon als Rückfrage."""
    try:
        werkzeug = json.loads((launcher.SITZUNGEN / f"{name}.werkzeug").read_text("utf-8"))
        return str(werkzeug.get("tool_name", "")) == "AskUserQuestion"
    except (OSError, ValueError):
        return False


def erkennen() -> list:
    ergebnis = []
    for s in launcher.sitzungen():
        if s.get("stand") == "beendet" or _fragt_hook(s["name"]):
            continue
        try:
            zeilen = [z.rstrip() for z in launcher.anzeige(s["name"]).splitlines() if z.strip()][-8:]
        except Exception:
            continue
        # Eine Claude-Sitzung, deren Zug zu Ende ist (Stop-Hook), fragt nichts mehr: Text in ihrer Antwort ist keine Abfrage.
        zug_zu_ende = s.get("cli") == "claude" and s.get("stand") == "wartet"
        for muster, satz, schutz, letzte in MUSTER:
            if not letzte and zug_zu_ende:
                continue
            treffer = next((z for z in (zeilen[-1:] if letzte else reversed(zeilen)) if muster.search(z)), None)
            if treffer is None:
                continue
            cli = str(s.get("cli") or s.get("befehl") or "CLI")
            titel = str(s.get("titel") or s["name"])[:80]
            zeile = re.sub(r"[│╭╮╰╯─┃]+", " ", treffer).strip()
            hinweis = "" if (schutz or VERTRAULICH.search(zeile)) else (zeile if len(zeile) <= HINWEIS_MAX else zeile[: HINWEIS_MAX - 1] + "…")
            ergebnis.append({"id": "t" + _fnv(f"{s['name']}|{zeile}"), "programm": f"{cli} in „{titel}“", "titel": titel, "hinweis": hinweis,
                             "beschreibung": f"{satz} in der Sitzung „{titel}“ ({cli})", "schutz": schutz})
            break
    return ergebnis


def _senden(zugang: dict, rumpf: dict) -> bool:
    anfrage = urllib.request.Request(f"https://{zugang['host']}/pc/dialoge", method="POST", data=json.dumps(rumpf, ensure_ascii=False).encode("utf-8"),
                                     headers={"X-Jarvis-Token": zugang["token"], "Content-Type": "application/json; charset=utf-8"})
    try:
        with urllib.request.urlopen(anfrage, timeout=10) as antwort:
            return antwort.status == 200
    except (urllib.error.URLError, OSError):
        return False


def faden(lies_zugang, schreib) -> None:
    """Dauerschleife für die Server-Brücke: Stand bei Änderung und als Lebenszeichen alle PULS_S senden."""
    zuletzt_stand, zuletzt_zeit = None, 0.0
    bekannt, erste_sicht = {}, {}  # id -> [Dialog, Durchgänge ohne Sicht]; id -> erste Sicht
    gestartet = time.time()
    while True:
        try:
            jetzt = time.time()
            gefunden = erkennen()
            ids = {d["id"] for d in gefunden}
            for d in gefunden:
                bekannt[d["id"]] = [d, 0]
            for i in list(bekannt):
                if i not in ids:
                    bekannt[i][1] += 1
                    if bekannt[i][1] > KARENZ_DURCHGAENGE:
                        del bekannt[i]
            erste_sicht = {i: t for i, t in erste_sicht.items() if i in bekannt}
            for i in bekannt:
                erste_sicht.setdefault(i, jetzt)
            dialoge = sorted((e[0] for e in bekannt.values() if jetzt - erste_sicht[e[0]["id"]] >= VERWEIL_S), key=lambda d: d["id"])
            stand = json.dumps(dialoge, sort_keys=True, ensure_ascii=False)
            # Nach dem Start (neue Fassung) erst senden, wenn offene Abfragen ihre Verweildauer erreicht haben: kein leerer Erststand.
            if jetzt - gestartet < VERWEIL_S + ABSTAND_S * KARENZ_DURCHGAENGE:
                time.sleep(ABSTAND_S)
                continue
            if stand != zuletzt_stand or jetzt - zuletzt_zeit >= PULS_S:
                if stand != zuletzt_stand:
                    schreib(f"Dialoge: {len(dialoge)} offen " + ", ".join(d["beschreibung"] for d in dialoge))
                rumpf = {"adresse": ADRESSE, "name": "Hostinger-Server", "system": "server", "gesperrt": False, "ax": True,
                         "puls_s": PULS_S, "dialoge": dialoge}
                if _senden(lies_zugang(), rumpf):
                    zuletzt_stand, zuletzt_zeit = stand, jetzt
                else:
                    zuletzt_zeit = jetzt - PULS_S + 5
        except Exception as fehler:
            schreib(f"Dialogwächter: {type(fehler).__name__}: {fehler}")
        time.sleep(ABSTAND_S)
