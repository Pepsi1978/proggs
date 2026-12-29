"""Antigravity-Limits: führt `agy usage --json` aus (Ersatz: `agy -p /usage`) und liefert die Werte. Die Server-Konsole gibt sie über /api/antigravity-limits ans Handy.

Das Handy kann agy nicht selbst ausführen und die Seite gemini.google.com/usage zeigt ein anderes Kontingent. Jeder Aufruf ist ein kurzer
eigener Prozess, der nach der Ausgabe endet und keine Sitzung anlegt (geprüft am 31.10.2026 und 29.12.2026 an den Ordnern conversations und brain).
"""
from __future__ import annotations

import json
import math
import os
import re
import shutil
import subprocess
import time
from datetime import datetime
from pathlib import Path

import launcher

FENSTER = {"Woche": 7 * 86400, "Fuenf": 5 * 3600}
GRUPPEN = {"Gemini Models": "Gemini-Modelle", "Claude and GPT models": "Claude und GPT"}
ANSI = re.compile(r"\x1b\[[0-9;?]*[A-Za-z]")


def agy_pfad() -> str:
    pfade = [str(Path.home() / p) for p in launcher.PFADE] + [os.environ.get("PATH", "")]
    return shutil.which("agy", path=os.pathsep.join(pfade)) or "agy"


def _reset_sek(wert: object) -> int | None:
    """Sekunden seit 1970; 0 = Fenster noch nicht begonnen, None = unlesbar."""
    if wert is not None and not isinstance(wert, str):
        return None
    text = (wert or "").strip()
    if not text:
        return 0
    try:
        return max(0, int(datetime.fromisoformat(text.replace("Z", "+00:00")).timestamp()))
    except (ValueError, OverflowError, OSError):
        return None


def auswerten_json(ausgabe: str) -> list[dict]:
    """Wertet `agy usage --json` (oder `-p /usage --output-format json`) über `remaining_fraction` ohne Vorab-Rundung aus. Leer = nicht vollständig lesbar, dann gilt der Text."""
    try:
        daten = json.loads(ausgabe)
    except ValueError:
        return []
    if not isinstance(daten, dict) or daten.get("status") not in (None, "SUCCESS"):
        return []
    befehl = daten.get("command")
    inhalt = befehl.get("data") if isinstance(befehl, dict) else None
    gruppen = inhalt.get("groups") if isinstance(inhalt, dict) else None
    if not isinstance(gruppen, list):
        return []
    limits: list[dict] = []
    gesehen: set[str] = set()
    for gruppe in gruppen:
        if not isinstance(gruppe, dict):
            continue
        gname = str(gruppe.get("name") or "").strip()
        buckets = gruppe.get("buckets")
        if not gname or not isinstance(buckets, list):
            continue
        for bucket in buckets:
            if not isinstance(bucket, dict):
                continue
            fenster_feld = str(bucket.get("window") or "").lower()
            art = str(bucket.get("name") or "").lower()
            fuenf = fenster_feld == "5h" or re.search(r"(five|5)[ -]?hour", art) is not None
            woche = fenster_feld == "weekly" or "week" in art
            # Eine unbekannte Art nicht als Woche ausgeben: Name und Fenster wären falsch.
            if not fuenf and not woche:
                continue
            rf = bucket.get("remaining_fraction")
            reset = _reset_sek(bucket.get("reset_time"))
            # Ein bekanntes Limit ohne lesbaren Rest darf nicht still fehlen: Dann gilt die ganze Textausgabe.
            if type(rf) not in (int, float) or not math.isfinite(rf) or not 0.0 <= rf <= 1.0 or reset is None:
                return []
            bid = str(bucket.get("id") or "")
            if "argon" in bid.lower():
                basis = "Gemini 4 Argon"
            else:
                basis = GRUPPEN.get(gname, gname)
            name = f"{basis}: {'5-Stunden-Limit' if fuenf else 'Wochenlimit'}"
            if name in gesehen and bid:
                name = f"{name} ({bid})"
            gesehen.add(name)
            genutzt = round((1.0 - float(rf)) * 100.0, 6)
            limits.append({
                "name": name,
                "genutzt": genutzt,
                "remaining_fraction": float(rf),
                "genau": True,
                "fenster": FENSTER["Fuenf" if fuenf else "Woche"],
                "reset": reset,
            })
    return limits


def auswerten(ausgabe: str) -> list[dict]:
    """Eine Zeile je Limit, mit Tabulatoren: Gruppe, Art, Rest in Prozent, Zurücksetzen (UTC)."""
    limits = []
    for zeile in ANSI.sub("", ausgabe).splitlines():
        teile = [t.strip() for t in zeile.split("\t")]
        if len(teile) != 4 or not teile[2].endswith("%"):
            continue
        try:
            rest = float(teile[2].rstrip("%").replace(",", "."))
        except ValueError:
            continue
        if not math.isfinite(rest) or not 0.0 <= rest <= 100.0:
            continue
        reset = _reset_sek(teile[3])
        if reset is None:
            continue
        art = teile[1].lower()
        fuenf = re.search(r"(five|5)[ -]?hour", art) is not None
        # Eine unbekannte Art nicht als Woche ausgeben: Name und Fenster wären falsch.
        if not fuenf and "week" not in art:
            continue
        name = f"{GRUPPEN.get(teile[0], teile[0])}: {'5-Stunden-Limit' if fuenf else 'Wochenlimit'}"
        genutzt = round(100.0 - rest, 6)
        limits.append({
            "name": name,
            "genutzt": genutzt,
            "genau": rest % 1.0 != 0.0,
            "fenster": FENSTER["Fuenf" if fuenf else "Woche"],
            "reset": reset,
        })
    return limits


def lesen() -> list[dict]:
    # Ohne API-Schlüssel, wie beim Start der CLI: Es zählt das Abo.
    umgebung = {k: v for k, v in os.environ.items() if k != "GEMINI_API_KEY"}
    pfad = agy_pfad()
    # Beide Wege zusammen 28 s, das Handy wartet 30. Hängt der erste, bleiben dem Text 20 s; scheitert er sofort, fast alles.
    beginn = time.monotonic()
    try:
        r_json = subprocess.run([pfad, "usage", "--json"], stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=8, env=umgebung)
        limits = auswerten_json(r_json.stdout) if r_json.returncode == 0 else []
    except (subprocess.TimeoutExpired, UnicodeDecodeError):
        limits = []
    if limits:
        return limits
    r = subprocess.run([pfad, "-p", "/usage"], stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=max(1.0, 28.0 - (time.monotonic() - beginn)), env=umgebung)
    limits = auswerten(r.stdout)
    if not limits:
        raise RuntimeError(f"agy nennt keine Limits (Code {r.returncode}): {(r.stdout + r.stderr).strip()[:200]}")
    return limits
