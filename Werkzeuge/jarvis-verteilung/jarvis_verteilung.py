#!/usr/bin/env python3
"""Jarvis-Verteilung: hält Jarvis auf HP-Laptop, Power-PC, ROG Strix und Mac zentral und automatisch aktuell.

Gemeinsame Logik für beide Update-Zentralen (Windows: UpdateZentrale, Mac: UpdaterZentrale-macOS). Drehscheibe ist
origin/main des Monorepos: Jeder Rechner holt dort den neuen Stand, darum holt ein Rechner, der offline war, alles beim
nächsten Lauf nach.

Run (`auto`/`pruefen`) only when the card is checked in the opened update center -- no timer, no logon trigger.
Portierungssitzungen starten automatisch höchstens alle `rhythmusTage` (7) Tage je Plattform und prüfen dann alle seitdem
angefallenen Commits gesammelt in einer Sitzung (Franks Vorgabe vom 19.12.2026: vier Sitzungen in einer Stunde waren zu
viel). Neue Commits oder Updates lösen keine Sitzung mehr aus. Sofort läuft sie nur bei einem bewussten Start
(`pruefen --manuell`, `auto --jetzt --manuell`, Karte „Manuell starten“); auch der setzt die 7 Tage neu. Nur Reparaturen
(abgelaufener Anspruch einer abgebrochenen Sitzung, Port ohne Freigabe) warten nicht auf den Rhythmus, sonst sperrten sie
die Installation bis zu 7 Tage; sie setzen ihn auch nicht neu. `auto --jetzt` allein (etwa am Ende einer Portierungssitzung)
folgt dem Rhythmus.
1. Repo holen und (nur vorspulend) angleichen.
2. Portierungsbedarf für die Plattform dieses Rechners bestimmen: jeder Commit seit `basis`, der eine andere
   Jarvis-Plattform ändert (Handy/Tablet `Jarvis/app`, Windows `JarvisWindows`, Mac `JarvisMac`), aber nicht diese.
   Commits mit dem Trailer `Jarvis-Portierung:` sind Portierungsergebnisse und nie Quelle (keine Schleifen).
   Besteht ein Commit nur aus Dateien, die nie portiert werden (konfig.json `nichtPortieren`), wird er ohne CLI mit
   Grund übersprungen.
3. Den Rest beansprucht der Rechner atomar über einen Push ins Verteil-Buch (`daten/`, eine Datei je Quelle und
   Plattform): Wird der Push abgelehnt, hat ein anderer Rechner gewonnen. Danach startet genau eine Claude-Code-Sitzung
   (OpenLauncher; Profil, Modus, Modell und Effort stehen in konfig.json unter `launcher`) mit Prüfung, Portierung, Funktionsgleichstand, Tests,
   Brückenprüfung (CLI, Handy, Hostinger, andere Rechner, Handy-Jarvis zu seinen Apps samt Logikfehlern), kurzer Optimierungsphase und dem Standard-Review (zwei Agenten).
   Die Sitzung meldet ihr Ergebnis mit `melden` zurück: freigegeben (nur mit Review ok und Tests ok), übersprungen
   (mit Grund) oder blockiert.
4. Installieren, wenn der Quellstand neuer ist als der installierte und nichts sperrt (laufende oder blockierte
   Portierung, aktiver Live-Sprachmodus, abweichender lokaler Stand). Vorher Sicherung, danach Versions- und
   Startprüfung, bei Fehlschlag Wiederherstellung der letzten funktionierenden Fassung.

Befehle: auto, pruefen (wie auto ohne Installation), installieren, status, melden, zuruecksetzen, einrichten.
Ausgabe mit --json maschinenlesbar für die Karten; die letzte Zeile JARVIS_VERTEILUNG_STATUS=… fasst zusammen.
Protokoll: verlauf.log im Zustandsordner (höchstens 1 MB) nennt jeden Fehlschlag mit Exit-Code und Ursache und jeden
Schritt über 5 Sekunden; der Update-Zentrale-Optimierer wertet es aus.
"""
from __future__ import annotations

import argparse
import datetime as dt
import fnmatch
import html
import json
import os
import platform
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import uuid
from pathlib import Path

HIER = Path(__file__).resolve().parent
REPO = Path(os.environ.get("JARVIS_VERTEILUNG_REPO") or HIER.parent.parent).resolve()
DATEN = "Werkzeuge/jarvis-verteilung/daten"
SIM = os.environ.get("JARVIS_VERTEILUNG_SIM") or ""
IST_WINDOWS = os.name == "nt"
OHNE_FENSTER = 0x08000000 if IST_WINDOWS else 0
TRAILER = "Jarvis-Portierung:"
# Ein Anspruch braucht noch eine Buch-Runde (höchstens 180 s) und den Launcher (120 s); die Karte beendet `pruefen` nach 600 s,
# Windows-Zentralen vor 1.3.161 schon nach 360 s. Nach 60 s Laufzeit beginnt deshalb keiner mehr (sonst stünde er ohne Sitzung im
# Buch); ein normaler Lauf ist nach wenigen Sekunden so weit. Gezählt je Lauf (`auto_lauf`), nicht ab dem Warten auf die Laufsperre.
BEGINN = time.monotonic()
ANSPRUCH_SPAETESTENS = 60
BUCH_SEKUNDEN = 60
LANGSAM_SEKUNDEN = 5  # Schritte darüber stehen mit ihrer Dauer im Protokoll
VERLAUF_BYTES = 1_000_000


def konfig() -> dict:
    k = json.loads((HIER / "konfig.json").read_text(encoding="utf-8"))
    if os.environ.get("JARVIS_VERTEILUNG_BASIS"):
        k["basis"] = os.environ["JARVIS_VERTEILUNG_BASIS"]
    return k


K = konfig()


def jetzt() -> str:
    return dt.datetime.now().astimezone().isoformat(timespec="seconds")


def alter_stunden(iso: str | None) -> float:
    if not iso:
        return 1e9
    try:
        # Python 3.9 (/usr/bin/python3 am Mac) liest kein „Z“: als +00:00 lesen.
        zeit = dt.datetime.fromisoformat(iso.strip().replace("Z", "+00:00"))
        if zeit.tzinfo is None:
            zeit = zeit.astimezone()
        return (dt.datetime.now().astimezone() - zeit).total_seconds() / 3600
    except ValueError:
        return 1e9


def host() -> str:
    return os.environ.get("JARVIS_VERTEILUNG_HOST") or socket.gethostname()


def zustand_ordner() -> Path:
    if SIM:
        p = Path(SIM) / "zustand" / eigenes_ziel()
    elif IST_WINDOWS:
        p = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "JarvisVerteilung"
    else:
        p = Path.home() / "Library/Application Support/JarvisVerteilung"
    p.mkdir(parents=True, exist_ok=True)
    return p


def log(text: str) -> None:
    # Eine Zeile je Meldung: Der Optimierer liest das Protokoll zeilenweise.
    zeile = f"{jetzt()} [{eigenes_ziel()}] " + " | ".join(z.strip() for z in text.splitlines() if z.strip())
    print(zeile, file=sys.stderr)
    try:
        datei = zustand_ordner() / "verlauf.log"
        with open(datei, "a", encoding="utf-8") as f:
            f.write(zeile + "\n")
        if datei.stat().st_size > VERLAUF_BYTES:  # ältere Hälfte weg, ab einer ganzen Zeile
            rest = datei.read_bytes()[-VERLAUF_BYTES // 2:]
            neu = datei.with_suffix(".neu")
            neu.write_bytes(rest[rest.find(b"\n") + 1:])
            os.replace(neu, datei)
    except OSError:
        pass


def ursache(r: subprocess.CompletedProcess) -> str:
    """Exit-Code und Fehlerausgabe eines gescheiterten Befehls (Text oder Bytes), höchstens 1000 Zeichen."""
    aus = [a.decode("utf-8", "replace") if isinstance(a, bytes) else a or "" for a in (r.stderr, r.stdout)]
    return f"Exit {r.returncode}: {(aus[0].strip() or aus[1].strip())[:1000]}"


def lauf(befehl: list[str], name: str, **optionen) -> subprocess.CompletedProcess:
    """subprocess.run ohne Fenster; Schritte über 5 s und Zeitüberschreitungen stehen mit ihrer Dauer im Protokoll."""
    beginn = time.monotonic()
    try:
        r = subprocess.run(befehl, creationflags=OHNE_FENSTER, **optionen)
    except subprocess.TimeoutExpired:
        log(f"{name}: Zeitlimit, nach {time.monotonic() - beginn:.0f} s abgebrochen")
        raise
    if (dauer := time.monotonic() - beginn) > LANGSAM_SEKUNDEN:
        log(f"{name}: dauerte {dauer:.0f} s (Exit {r.returncode})")
    return r


#: Je Windows-Ziel: Programmordner unter %LOCALAPPDATA%\Programs und Aufgabe des Weckers (wie JarvisWindows/publish.ps1 -Geraet).
WIN_ZIELE = {"hp": ("JarvisWindowsHP", "JarvisWindowsWecker"), "power": ("JarvisWindowsPower", "JarvisWindowsWeckerPower"),
             "strix": ("JarvisWindowsStrix", "JarvisWindowsWeckerStrix")}


def win_modell() -> str:
    """Modellname aus dem BIOS (etwa „ROG Strix G834JZ_G834JZ“); leer, wenn er sich nicht lesen lässt."""
    try:
        import winreg
        with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, r"HARDWARE\DESCRIPTION\System\BIOS") as k:
            return str(winreg.QueryValueEx(k, "SystemProductName")[0])
    except Exception:
        return ""


def eigenes_ziel() -> str:
    z = os.environ.get("JARVIS_VERTEILUNG_ZIEL")
    if z:
        return z
    if sys.platform == "darwin":
        return "mac"
    if IST_WINDOWS:
        lokal = Path(os.environ.get("LOCALAPPDATA", ""))
        if (lokal / "Programs/JarvisWindowsPower").exists() or "POWER" in os.environ.get("COMPUTERNAME", "").upper():
            return "power"
        if (lokal / "Programs/JarvisWindowsStrix").exists() or "STRIX" in win_modell().upper():
            return "strix"
        return "hp"
    return "unbekannt"


def plattform_von(ziel: str) -> str:
    return K["ziele"][ziel]["plattform"]


# ---------------------------------------------------------------- git

def git(*args: str, eingabe: str | None = None, env: dict | None = None, pruefen: bool = True, zeit: int = 120) -> str:
    umgebung = dict(os.environ)
    umgebung["GIT_TERMINAL_PROMPT"] = "0"
    if env:
        umgebung.update(env)
    # Bytes statt Text: unter Windows würde der Textmodus \n in \r\n wandeln und dasselbe Buch je Rechner anders speichern.
    name = f"git {' '.join(args[:3])}"
    r = lauf(["git", "-C", str(REPO), *args], name, input=eingabe.encode("utf-8") if eingabe is not None else None,
             capture_output=True, env=umgebung, timeout=zeit)
    if r.returncode != 0:
        if pruefen:
            raise RuntimeError(f"{name}: {ursache(r)}")
        log(f"{name} fehlgeschlagen: {ursache(r)}")
    return r.stdout.decode("utf-8", "replace")


def github_erreichbar() -> bool:
    """Ohne Netz gibt curl erst nach 21 s auf. Steht das Repo bei GitHub und ist kein Proxy gesetzt, genügt ein Verbindungsversuch."""
    try:
        werte = git("config", "--get-regexp", r"^(remote\.origin\.url|https?\..*proxy)$", zeit=10).lower()
        if "https://github.com/" not in werte or "proxy" in werte or any(os.environ.get(n) for n in ("https_proxy", "HTTPS_PROXY", "all_proxy", "ALL_PROXY")):
            return True
    except Exception:
        return True
    try:
        socket.create_connection(("github.com", 443), 5).close()
        return True
    except OSError as e:
        log(f"fetch fehlgeschlagen: github.com ist nicht erreichbar ({e})")
        return False


def holen(zeit: int = 180, schnell: bool = False) -> bool:
    """`schnell`: offline nach höchstens 5 s aufgeben (Prüfen und Status), statt auf das Zeitlimit von curl zu warten."""
    if schnell and not github_erreichbar():
        return False
    for runde in range(3):
        try:
            git("fetch", "--quiet", "origin", "main", zeit=zeit)
            return True
        except Exception as e:  # offline: mit dem letzten bekannten Stand weiterarbeiten
            # Parallele Karten holen gleichzeitig: eine Ref-Sperre ist kein „offline“, nach kurzer Pause erneut versuchen.
            if runde < 2 and "lock" in str(e).lower():
                time.sleep(2 + 2 * runde)
                continue
            log(f"fetch fehlgeschlagen: {e}")
            return False
    return False


def vorspulen() -> str:
    """Nur vorspulen, nie mergen. Klappt es nicht (lokale Änderungen im Weg), bleibt der Arbeitsbaum unberührt."""
    r = lauf(["git", "-C", str(REPO), "merge", "--ff-only", "--quiet", "origin/main"], "git merge --ff-only", capture_output=True,
             text=True, encoding="utf-8", errors="replace", timeout=180)
    if r.returncode == 0:
        return ""
    log(f"Vorspulen fehlgeschlagen: {ursache(r)}")
    return (r.stderr or r.stdout).strip()[:300]


def buch_lesen() -> dict[str, dict]:
    """Das Verteil-Buch so, wie es auf origin/main steht (für alle Rechner derselbe Stand)."""
    namen = [n for n in git("ls-tree", "-r", "--name-only", "origin/main", "--", DATEN + "/").splitlines()
             if n.endswith(".json")]
    if not namen:
        return {}
    # Eingabe über eine Datei statt einer Pipe: Bei vielen Einträgen staut sonst das gleichzeitige Schreiben und Lesen (Hänger).
    with tempfile.TemporaryFile() as eingabe:
        eingabe.write("".join(f"origin/main:{n}\n" for n in namen).encode())
        eingabe.seek(0)
        roh = subprocess.run(["git", "-C", str(REPO), "cat-file", "--batch"], stdin=eingabe, capture_output=True,
                             creationflags=OHNE_FENSTER, timeout=120).stdout
    buch, pos = {}, 0
    for n in namen:
        kopf_ende = roh.index(b"\n", pos)
        teile = roh[pos:kopf_ende].split()
        pos = kopf_ende + 1
        if len(teile) < 3 or teile[1] != b"blob":
            continue
        laenge = int(teile[2])
        try:
            buch[n[len(DATEN) + 1:]] = json.loads(roh[pos:pos + laenge].decode("utf-8"))
        except ValueError:
            pass
        pos += laenge + 1
    return buch


def angekommen(commit: str) -> bool:
    """Steht dieser Buch-Commit auf origin/main (auch wenn der Push in die Zeitüberschreitung lief)?"""
    return subprocess.run(["git", "-C", str(REPO), "merge-base", "--is-ancestor", commit, "origin/main"], capture_output=True,
                          creationflags=OHNE_FENSTER, timeout=60).returncode == 0


def buch_schreiben(aenderungen: dict[str, dict | None], nachricht: str, bedingung=None, spaetestens: float | None = None) -> tuple[bool, str]:
    """Schreibt Einträge ins Verteil-Buch, ohne Arbeitsbaum oder Index des Benutzers anzufassen: eigener Index,
    commit-tree auf origin/main, Push. Abgelehnt = jemand war schneller -> neu holen, Bedingung neu prüfen.
    `spaetestens`: Sekunden seit Beginn des Laufs, nach denen keine Runde mehr beginnt (Ansprüche im Zeitlimit der Karte)."""
    verschollen: list[str] = []  # Commits, deren Push in die Zeitüberschreitung lief: vielleicht doch angekommen
    for versuch in range(5):
        if versuch:
            time.sleep(1 + versuch)
        if spaetestens is not None and time.monotonic() - BEGINN > spaetestens:
            return False, "Lauf dauerte zu lange (langsames Netz oder großer Rückstand), nächster Versuch beim nächsten Prüfen"
        if not holen(BUCH_SEKUNDEN) and versuch == 0:
            return False, "offline"
        # Vor der Bedingung: Sie hielte den eigenen, doch angekommenen Anspruch sonst für einen fremden.
        if any(angekommen(c) for c in verschollen):
            return True, "ok"
        basis = git("rev-parse", "origin/main").strip()
        if bedingung is not None:
            frei, grund = bedingung(buch_lesen())
            if not frei:
                return False, grund
        fd, index = tempfile.mkstemp(prefix="jv-index-")
        os.close(fd)
        os.unlink(index)
        env = {"GIT_INDEX_FILE": index}
        try:
            git("read-tree", basis, env=env)
            for rel, inhalt in aenderungen.items():
                pfad = f"{DATEN}/{rel}"
                if inhalt is None:
                    git("update-index", "--force-remove", "--", pfad, env=env)
                    continue
                blob = git("hash-object", "-w", "--stdin", eingabe=json.dumps(inhalt, ensure_ascii=False, indent=1) + "\n").strip()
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
            r = lauf(["git", "-C", str(REPO), "push", "--quiet", "origin", f"{commit}:refs/heads/main"], "Push ins Verteil-Buch",
                     capture_output=True, text=True, encoding="utf-8", errors="replace",
                     timeout=BUCH_SEKUNDEN, env={**os.environ, "GIT_TERMINAL_PROMPT": "0"})
        except subprocess.TimeoutExpired:
            verschollen.append(commit)
            continue
        if r.returncode == 0:
            git("fetch", "--quiet", "origin", "main", pruefen=False)
            return True, "ok"
        # Ausgabe des pre-push-Hooks mitnehmen: stderr allein nennt nur „failed to push some refs“.
        log(f"Push ins Verteil-Buch abgelehnt (Versuch {versuch + 1}), Exit {r.returncode}: {((r.stderr or '') + (r.stdout or '')).strip()[:1000]}")
    if verschollen and holen(BUCH_SEKUNDEN) and any(angekommen(c) for c in verschollen):
        return True, "ok"
    return False, "Push ins Verteil-Buch fünfmal gescheitert"


# ---------------------------------------------------------------- Commits und Portierungsbedarf

def trailer_quellen(text: str) -> list[str]:
    """Quell-Kennungen eines Trailers. Zusätze wie „14d37d4d (Handy 1.8.1206)“ stören nicht; reiner Text bleibt stehen, damit
    `installations_sperre` ihn meldet."""
    quellen = []
    for s in re.sub(r"\([^)]*\)", " ", text).replace(";", ",").split(","):
        kennung = re.match(r"\s*([0-9a-fA-F]{7,40})\b", s)
        if kennung:
            quellen.append(kennung.group(1))
        elif len(s.strip()) >= 7:
            quellen.append(s.strip())
    return quellen


def commits() -> list[dict]:
    """Alle Commits seit basis auf origin/main, älteste zuerst, mit Zeit, Dateien und Portierungs-Trailer.
    Trailer-SHAs werden über ihr Präfix (ab 7 Zeichen) auf volle Quell-SHAs aufgelöst; gespeichert als sha[:12]."""
    bereich = f"{K['basis']}..origin/main"
    roh = git("log", "--reverse", "--no-merges", "--format=%H%x1f%cI%x1f%s%x1f%B%x1e", bereich)
    liste, nach_sha = [], {}
    for block in roh.split("\x1e"):
        block = block.strip("\n")
        if not block:
            continue
        sha, zeit, titel, text = (block.split("\x1f") + ["", "", ""])[:4]
        roh_trailer = []
        for zeile in text.splitlines():
            if zeile.strip().startswith(TRAILER):
                roh_trailer += trailer_quellen(zeile.split(":", 1)[1])
        # Falsch geschriebene Trailer (Text statt Kennungen) stehen fest in der Historie und ließen sich nie freigeben: Die richtigen Quellen stehen in der konfig.json.
        roh_trailer = K.get("trailerKorrektur", {}).get(sha.strip()[:12], roh_trailer)
        eintrag = {"sha": sha.strip(), "zeit": zeit.strip(), "titel": titel.strip(), "portiert": [], "trailer": roh_trailer, "dateien": []}
        liste.append(eintrag)
        nach_sha[eintrag["sha"]] = eintrag
    for c in liste:
        for t in c.pop("trailer"):
            treffer = [x["sha"] for x in liste if x["sha"].startswith(t.lower())]
            c["portiert"].append(treffer[0][:12] if len(treffer) == 1 else t[:12].lower())
    aktuell = None
    for zeile in git("log", "--reverse", "--no-merges", "--name-only", "--format=@@@%H", bereich).splitlines():
        if zeile.startswith("@@@"):
            aktuell = nach_sha.get(zeile[3:].strip())
        elif zeile.strip() and aktuell is not None:
            aktuell["dateien"].append(zeile.strip())
    return liste


def sha_aufloesen(kurz: str, alle: list[dict]) -> dict | None:
    """Commit seit der Basis zu einer (auch kurzen, ab 7 Zeichen) SHA."""
    kurz = kurz.strip().lower()
    treffer = [c for c in alle if len(kurz) >= 7 and c["sha"].startswith(kurz)]
    return treffer[0] if len(treffer) == 1 else None


def quellplattformen(dateien: list[str]) -> dict[str, list[str]]:
    treffer: dict[str, list[str]] = {}
    for q, ordner in K["quellen"].items():
        d = [f for f in dateien if any(f.startswith(o) for o in ordner)]
        if d:
            treffer[q] = d
    return treffer


def nie_portieren(datei: str) -> str | None:
    for regel in K["nichtPortieren"]:
        if fnmatch.fnmatchcase(datei, regel["muster"]):
            return regel["grund"]
    return None


def kandidaten(plattform: str, alle: list[dict]) -> list[dict]:
    """Commits, die für diese Plattform geprüft werden müssen, mit Vorentscheidung ohne CLI, wo sie eindeutig ist."""
    ziel_ordner = K["plattformen"][plattform]["ordner"]
    portierte: dict[str, list[dict]] = {}  # je Quelle ALLE Port-Commits, älteste zuerst (Port, dann Review-Korrekturen)
    for c in alle:
        if any(f.startswith(ziel_ordner) for f in c["dateien"]):
            for s in c["portiert"]:
                portierte.setdefault(s, []).append(c)
    erg = []
    for c in alle:
        if c["portiert"]:
            continue  # Portierungsergebnis: nie wieder Quelle
        q = quellplattformen(c["dateien"])
        if plattform in q or not q:
            continue  # hier schon mitgeändert oder kein Jarvis-Commit
        dateien = [f for qp, fs in q.items() for f in fs]
        gruende = [nie_portieren(f) for f in dateien]
        vor = None
        if all(gruende):
            vor = "; ".join(sorted(set(gruende)))
        erg.append({**c, "quellen": sorted(q), "relevant": dateien, "vorentscheid": vor,
                    "schonPortiert": c["sha"][:12] in portierte, "portCommits": portierte.get(c["sha"][:12], [])})
    return erg


def ohne_meldung(e: dict | None, sofort: bool = False) -> bool:
    """Anspruch, dessen Sitzung nie meldete: abgelaufen, oder nach `maxVersuche` von selbst blockiert. Letzteres versucht nur ein
    bewusster Start (`sofort`) erneut; was eine Sitzung selbst als blockiert gemeldet hat, bleibt blockiert."""
    if not e:
        return False
    if e.get("status") == "in_arbeit":
        return alter_stunden(e.get("zeit")) >= K["claimStunden"]
    return sofort and e.get("status") == "blockiert" and bool(e.get("automatisch"))


def freigabe_haengt(c: dict, e: dict | None, sofort: bool = False) -> bool:
    """Der Port liegt auf main, aber niemand gibt ihn mehr frei: Die Sitzung starb zwischen Push und `melden` (Anspruch
    verfallen) oder der Port kam ohne Anspruch dazu. Ohne neue Sitzung sperrte `installations_sperre` diese Plattform für immer."""
    if not c["schonPortiert"]:
        return False
    if e is None:
        return min((alter_stunden(p.get("zeit")) for p in c.get("portCommits") or []), default=0) >= K["claimStunden"]
    return ohne_meldung(e, sofort)


def schluessel(plattform: str, sha: str) -> str:
    return f"{plattform}/{sha[:12]}.json"


# ---------------------------------------------------------------- Live-Modus, Versionen, Installation

def pid_lebt(pid: int) -> bool:
    if pid <= 0:
        return False
    if IST_WINDOWS:
        # tasklist answers in the OEM code page ("ü" = 0x81): under -X utf8 a plain text=True read fails, stdout is None
        # and the TypeError left lauf.lock of a killed run blocking every later run for good (12.12.2026).
        r = subprocess.run(["tasklist", "/FI", f"PID eq {pid}", "/NH", "/FO", "CSV"], capture_output=True, text=True,
                           encoding="oem", errors="replace", creationflags=OHNE_FENSTER)
        return f'"{pid}"' in (r.stdout or "")
    try:
        os.kill(pid, 0)
        return True
    except ProcessLookupError:
        return False
    except PermissionError:
        return True


def live_aktiv() -> str | None:
    """Läuft gerade ein Live-Sprachgespräch? Die Jarvis-Apps schreiben live.json bei jedem Zustandswechsel.
    Eine unlesbare, frische Datei (gerade im Schreiben) zählt vorsichtshalber als live."""
    if SIM:
        datei = Path(SIM) / f"{eigenes_ziel()}-live.json"
    elif IST_WINDOWS:
        datei = Path(os.environ.get("APPDATA", "")) / "JarvisWindows" / "live.json"
    else:
        datei = Path.home() / "Library/Application Support/JarvisMac/live.json"
    if not datei.exists():
        return None
    d = None
    for _ in range(3):
        try:
            d = json.loads(datei.read_text(encoding="utf-8"))
            break
        except (OSError, ValueError):
            time.sleep(0.4)
    if d is None:
        try:
            frisch = time.time() - datei.stat().st_mtime < 3 * 3600
        except OSError:
            frisch = False
        return "Live-Zustand gerade unlesbar, vorsichtshalber warten" if frisch else None
    if d.get("zustand", "aus") == "aus" or alter_stunden(d.get("zeit")) > 3:
        return None
    if not SIM and not pid_lebt(int(d.get("pid", 0))):
        return None
    return f"Live-Sprachmodus aktiv ({d.get('zustand')})"


def vtupel(v: str) -> tuple:
    try:
        return tuple(int(x) for x in v.strip().split("+")[0].split("."))
    except ValueError:
        return ()


def quellversion(plattform: str, ref: str | None = None) -> str:
    """Version im Repo; mit ref aus git (origin/main), sonst aus dem Arbeitsbaum."""
    if plattform == "windows":
        pfad = "JarvisWindows/JarvisWindows.csproj"
        text = git("show", f"{ref}:{pfad}", pruefen=False) if ref else (REPO / pfad).read_text(encoding="utf-8")
        m = re.search(r"<Version>([^<]+)</Version>", text)
        return m.group(1).strip() if m else ""
    pfad = "JarvisMac/Info.plist"
    text = git("show", f"{ref}:{pfad}", pruefen=False) if ref else (REPO / pfad).read_text(encoding="utf-8")
    m = re.search(r"<key>CFBundleShortVersionString</key>\s*<string>([^<]+)</string>", text)
    return m.group(1).strip() if m else ""


def win_ordner(ziel: str) -> Path:
    return Path(os.environ.get("LOCALAPPDATA", "")) / "Programs" / WIN_ZIELE.get(ziel, WIN_ZIELE["hp"])[0]


def pwsh(skript: str, zeit: int = 120) -> subprocess.CompletedProcess:
    exe = shutil.which("pwsh") or shutil.which("powershell") or "powershell"
    r = lauf([exe, "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", skript], "PowerShell", capture_output=True,
             text=True, encoding="utf-8", errors="replace", timeout=zeit)
    if r.returncode != 0:
        log(f"PowerShell fehlgeschlagen ({skript[:80]} …): {ursache(r)}")
    return r


def installierte_version(ziel: str) -> str:
    if SIM:
        f = Path(SIM) / f"{ziel}-installiert.txt"
        return f.read_text().strip() if f.exists() else ""
    if ziel == "mac":
        plist = "/Applications/Jarvis.app/Contents/Info.plist"
        if not os.path.exists(plist):
            return ""
        r = subprocess.run(["plutil", "-extract", "CFBundleShortVersionString", "raw", plist], capture_output=True, text=True)
        return r.stdout.strip()
    exe = win_ordner(ziel) / "JarvisWindows.exe"
    if not exe.exists():
        return ""
    r = pwsh(f"(Get-Item -LiteralPath '{exe}').VersionInfo.ProductVersion")
    return r.stdout.strip().split("+")[0]


def laeuft(ziel: str) -> bool:
    if SIM:
        return not (Path(SIM) / f"{ziel}-startfehler").exists()
    if ziel == "mac":
        return subprocess.run(["pgrep", "-x", "Jarvis"], capture_output=True).returncode == 0
    exe = win_ordner(ziel) / "JarvisWindows.exe"
    r = pwsh(f"@(Get-Process JarvisWindows -EA 0 | Where-Object {{ $_.Path -ieq '{exe}' }}).Count")
    return r.stdout.strip() not in ("", "0")


def sichern(ziel: str) -> Path | None:
    s = zustand_ordner() / f"sicherung-{ziel}"
    if s.exists():
        shutil.rmtree(s, ignore_errors=True)
    if SIM:
        quelle = Path(SIM) / f"{ziel}-installiert.txt"
        if not quelle.exists():
            return None
        s.mkdir(parents=True)
        shutil.copy2(quelle, s / "installiert.txt")
        return s
    if ziel == "mac":
        if not os.path.exists("/Applications/Jarvis.app"):
            return None
        s.mkdir(parents=True)
        subprocess.run(["ditto", "/Applications/Jarvis.app", str(s / "Jarvis.app")], check=True)
        return s
    ordner = win_ordner(ziel)
    if not ordner.exists():
        return None
    shutil.copytree(ordner, s / ordner.name)
    return s


def wiederherstellen(ziel: str, s: Path) -> str:
    if SIM:
        shutil.copy2(s / "installiert.txt", Path(SIM) / f"{ziel}-installiert.txt")
        return "wiederhergestellt"
    if ziel == "mac":
        subprocess.run(["pkill", "-x", "Jarvis"], capture_output=True)
        time.sleep(2)
        shutil.rmtree("/Applications/Jarvis.app", ignore_errors=True)
        subprocess.run(["ditto", str(s / "Jarvis.app"), "/Applications/Jarvis.app"], check=True)
        subprocess.run(["open", "/Applications/Jarvis.app"])
        return "wiederhergestellt"
    ordner = win_ordner(ziel)
    exe = ordner / "JarvisWindows.exe"
    r = pwsh(
        f"$exe='{exe}'; if (Test-Path $exe) {{ $b = Start-Process -FilePath $exe -ArgumentList '--beenden' -PassThru; $null = $b.WaitForExit(5000) }};"
        f"Get-Process JarvisWindows -EA 0 | Where-Object {{ $_.Path -ieq $exe }} | Stop-Process -Force;"
        f"robocopy '{s / ordner.name}' '{ordner}' /MIR /R:2 /W:1 /NFL /NDL /NJH /NJS /NP | Out-Null; $rc = $LASTEXITCODE;"
        f"if ($rc -ge 8) {{ exit $rc }}; Start-Process -FilePath $exe -ArgumentList '--hintergrund'; exit 0", zeit=300)
    return "wiederhergestellt" if r.returncode == 0 else f"NICHT vollständig wiederhergestellt (robocopy {r.returncode}), Sicherung liegt unter {s}"


def ausfuehren(befehl: list[str], ziel: str, art: str) -> tuple[bool, str]:
    try:
        r = lauf(befehl, f"{art} {ziel}", capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=1800, cwd=str(REPO))
    except subprocess.TimeoutExpired:
        return False, f"{art} nach 30 Minuten abgebrochen"
    with open(zustand_ordner() / f"bau-{ziel}.log", "a", encoding="utf-8") as f:
        f.write(f"\n===== {jetzt()} {' '.join(befehl)}\n{r.stdout or ''}\n{r.stderr or ''}")
    if r.returncode != 0:
        log(f"{art} {ziel} fehlgeschlagen, Exit {r.returncode}: {((r.stderr or '').strip() or (r.stdout or '').strip())[-1000:]}")
        letzte = [z for z in (r.stderr or r.stdout or "").splitlines() if z.strip()][-3:]
        return False, f"{art} fehlgeschlagen: " + " | ".join(letzte)[:300]
    return True, art + " ok"


def bauen_und_installieren(ziel: str) -> tuple[bool, str]:
    """Erst nur bauen (die laufende App bleibt unberührt), dann den Live-Zustand erneut prüfen und erst danach tauschen:
    Ein Gespräch, das während des Baus begann, wird so nicht beendet."""
    if SIM:
        if (Path(SIM) / f"{ziel}-installfehler").exists():
            (Path(SIM) / f"{ziel}-installiert.txt").write_text("kaputt")
            return False, "simulierter Baufehler"
        if (live := live_aktiv()):
            return False, "abgebrochen vor dem Tausch: " + live
        (Path(SIM) / f"{ziel}-installiert.txt").write_text(quellversion(plattform_von(ziel)))
        return True, "simuliert gebaut"
    if ziel == "mac":
        ok, info = ausfuehren(["bash", str(REPO / "JarvisMac/build.sh")], ziel, "Bau")
        if not ok:
            return False, info
        if (live := live_aktiv()):
            return False, "abgebrochen vor dem Tausch: " + live
        subprocess.run(["pkill", "-x", "Jarvis"], capture_output=True)
        time.sleep(1)
        shutil.rmtree("/Applications/Jarvis.app", ignore_errors=True)
        r = subprocess.run(["ditto", str(REPO / "JarvisMac/build/Jarvis.app"), "/Applications/Jarvis.app"], capture_output=True, text=True)
        if r.returncode != 0:
            log(f"Kopieren nach /Applications fehlgeschlagen: {ursache(r)}")
            return False, "Kopieren nach /Applications fehlgeschlagen: " + (r.stderr or "").strip()[:200]
        subprocess.run(["open", "/Applications/Jarvis.app"])
        return True, "gebaut und installiert"
    exe = shutil.which("pwsh") or "powershell"
    basis = [exe, "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(REPO / "JarvisWindows/publish.ps1")]
    geraet = ["-Geraet", ziel] if ziel in ("power", "strix") else []
    ok, info = ausfuehren(basis + ["-NurBauen"] + geraet, ziel, "Bau")
    if not ok:
        return False, info
    if (live := live_aktiv()):
        return False, "abgebrochen vor dem Tausch: " + live
    # publish.ps1 baut dann nur noch inkrementell (Sekunden) und tauscht die App.
    # Ohne Fenster starten: Aus der Hintergrundaufgabe darf Jarvis nicht nach vorn und meldete das sonst als Fehler.
    ok, info = ausfuehren(basis + geraet + ["-ImHintergrund"], ziel, "Installation")
    return ok, ("gebaut und installiert" if ok else info)


# ---------------------------------------------------------------- Sperren

def lauf_sperre() -> Path | None:
    """Ein Lauf je Rechner. Die Sperre trägt die PID: Lebt der Prozess nicht mehr (abgeschossen), ist sie sofort frei."""
    s = zustand_ordner() / "lauf.lock"
    for _ in range(2):
        try:
            fd = os.open(str(s), os.O_CREAT | os.O_EXCL | os.O_WRONLY)
            os.write(fd, str(os.getpid()).encode())
            os.close(fd)
            return s
        except FileExistsError:
            try:
                pid = int(s.read_text().strip() or 0)
                alt = time.time() - s.stat().st_mtime
            except (OSError, ValueError):
                pid, alt = 0, 0
            if (pid and not pid_lebt(pid)) or alt > 3 * 3600:
                s.unlink(missing_ok=True)
                continue
            return None
    return None


def lauf_sperre_abwarten(sekunden: float) -> Path | None:
    """The run lock, waiting while another run holds it (a build takes up to 35 minutes)."""
    ende = time.time() + (0 if SIM else sekunden)
    while True:
        if (s := lauf_sperre()) is not None:
            return s
        if time.time() >= ende:
            return None
        time.sleep(5)


UEBERGABE_FRIST = 600


def uebergabe_lesen(datei: Path, frist: float) -> dict | None:
    """The pending hand-over of an elevated update center, if it is younger than `frist` seconds."""
    try:
        if time.time() - datei.stat().st_mtime >= frist:
            return None
        d = json.loads(datei.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    return d if isinstance(d, dict) else None


def uebergabe_schreiben(datei: Path, ohne_installation: bool, ohne_sitzung: bool, manuell: bool = False) -> str:
    """Returns the ID of this hand-over. A second hand-over within seconds (the update chain's pre-check, then its install) must not shrink the first one:
    whatever either of them asked for runs."""
    kennung = uuid.uuid4().hex
    kennungen = [kennung]
    if (alt := uebergabe_lesen(datei, UEBERGABE_FRIST)) is not None:
        kennungen = list(alt.get("kennungen") or []) + kennungen
        ohne_installation = ohne_installation and bool(alt.get("ohne_installation"))
        ohne_sitzung = ohne_sitzung and bool(alt.get("ohne_sitzung"))
        manuell = manuell or bool(alt.get("manuell"))
    datei.write_text(json.dumps({"zeit": jetzt(), "ohne_installation": ohne_installation, "ohne_sitzung": ohne_sitzung, "manuell": manuell,
                                 "kennungen": kennungen}), encoding="utf-8")
    return kennung


def uebergabe_nehmen(datei: Path, frist: float) -> dict | None:
    """Takes the hand-over away before reading it: one written between reading and deleting would be lost otherwise."""
    genommen = datei.with_suffix(".lauf")
    for versuch in range(20):
        try:
            os.replace(datei, genommen)
            break
        except FileNotFoundError:
            return None
        except OSError as e:  # Windows: the update center is just writing it
            if versuch == 19:
                log(f"Übergabe nicht lesbar, fehlgeschlagen: {e}")
                return None
            time.sleep(0.1)
    modus = uebergabe_lesen(genommen, frist)
    genommen.unlink(missing_ok=True)
    return modus


def ergebnis_schreiben(kennungen: list[str], kurz: str, meldungen: list[str], online: bool = True) -> None:
    """Outcome of a handed-over run under the ID of every hand-over it served, for the waiting callers (ergebnis_abwarten)."""
    ziel = zustand_ordner() / "ergebnis.json"
    try:
        alle = json.loads(ziel.read_text(encoding="utf-8"))
        alle = alle if isinstance(alle, dict) and all(isinstance(e, dict) for e in alle.values()) else {}
    except (OSError, ValueError):
        alle = {}
    for k in kennungen:
        alle.pop(k, None)
        alle[k] = {"kurz": kurz, "meldungen": meldungen, "online": online, "zeit": jetzt()}
    neu = ziel.with_suffix(".neu")
    for versuch in range(30):
        try:
            neu.write_text(json.dumps(dict(list(alle.items())[-20:]), ensure_ascii=False), encoding="utf-8")
            os.replace(neu, ziel)
            return
        except OSError as e:  # Windows refuses the replace while a waiting caller has the file open
            if versuch == 29:
                log(f"Ergebnis nicht gespeichert: {e}")
            time.sleep(0.1)


def ergebnis_abwarten(kennung: str, sekunden: float, ohne_lauf: float = 120) -> dict | None:
    """The outcome of the run that served this hand-over; None if it is not there in time or no living run has held the
    lock for `ohne_lauf` seconds (the task never started, or its process died)."""
    ordner = zustand_ordner()
    ende, gelebt, naechste = time.time() + sekunden, time.time(), 0.0
    while time.time() < ende:
        try:
            if (d := json.loads((ordner / "ergebnis.json").read_text(encoding="utf-8")).get(kennung)) is not None:
                return d
        except (OSError, ValueError, AttributeError):
            pass
        if time.time() >= naechste:  # pid_lebt starts tasklist: not every second
            naechste = time.time() + 10
            try:
                if pid_lebt(int((ordner / "lauf.lock").read_text().strip() or 0)):
                    gelebt = time.time()
            except (OSError, ValueError):
                pass
            if time.time() - gelebt > ohne_lauf:
                return None
        time.sleep(0.25)
    return None


def ist_erhoeht() -> bool:
    if not IST_WINDOWS or SIM:
        return False
    try:
        import ctypes
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except Exception:
        return False


def installations_sperre(plattform: str, buch: dict, alle: list[dict]) -> str | None:
    """Warum dieser Rechner jetzt nicht installieren darf (None = frei). Nur geprüfte, freigegebene Stände gehen raus.
    Eine laufende Prüfsitzung sperrt gewöhnliche Updates nicht; gesperrt ist nur, was ungeprüft auf main liegen könnte."""
    ordner = K["plattformen"][plattform]["ordner"]
    portierte = {s: c for c in alle if any(f.startswith(ordner) for f in c["dateien"]) for s in c["portiert"]}
    for k, e in buch.items():
        if k.startswith(plattform + "/") and e.get("status") == "blockiert" and e.get("quelle", "")[:12] in portierte:
            c = portierte[e["quelle"][:12]]
            return f"blockiert: Portierung {c['sha'][:8]} ist ohne Freigabe auf main ({e.get('grund', '')})"
    for c in alle:
        if not c["portiert"] or not any(f.startswith(ordner) for f in c["dateien"]):
            continue
        offen = [s for s in c["portiert"] if (buch.get(schluessel(plattform, s)) or {}).get("status") != "freigegeben"]
        if any(set(s) - set("0123456789abcdef") for s in offen):  # Text statt Kennungen: So ein Trailer ließe sich nie freigeben
            return f"Portierung {c['sha'][:8]}: Trailer nennt keine Commit-Kennungen – Quellen in konfig.json unter trailerKorrektur nachtragen, dann melden"
        if offen:
            return f"Portierung {c['sha'][:8]} ist noch nicht freigegeben (Review und Tests fehlen)"
    # Läuft eine Prüfsitzung und kam seit ihrem Start ein Commit in diesen Ordner, der kein freigegebenes Ergebnis ist
    # (etwa ein Port mit vertipptem Trailer), wird nichts installiert, bis die Sitzung gemeldet hat.
    laufend = [e for k, e in buch.items() if k.startswith(plattform + "/") and e.get("status") == "in_arbeit"
               and alter_stunden(e.get("zeit")) < K["claimStunden"]]
    if laufend:
        seit = min(alter_stunden(e.get("zeit")) for e in laufend)
        for c in alle:
            if (any(f.startswith(ordner) for f in c["dateien"]) and alter_stunden(c.get("zeit")) < seit
                    and not c["portiert"]):
                return (f"Portierungssitzung auf {laufend[0].get('host')} läuft und {c['sha'][:8]} kam währenddessen "
                        f"ohne Freigabe-Trailer, Verteilung wartet auf ihre Meldung")
    return None


# ---------------------------------------------------------------- Portierungsaufträge

#: Review jedes Jarvis-Updates (Franks Vorgabe vom 22.12.2026): das Standard-Review mit genau zwei Agenten, nie das maximale (dauerte zu lange).
REVIEW_BEFEHL = "/code-review high --max-findings 20"
REVIEW_TEXT = ("Alle Fehlerarten prüfen und zusätzlich ausdrücklich Logikfehler. Prüfbereich: alle Änderungen dieser Aufgabe (bei NUR FREIGABE die genannten Port-Commits) und ihre Auswirkungen auf bestehenden Code.")
REVIEW_GEGENPRUEFUNG = ("danach EIN frischer Agent (Effort high, startet keine weiteren), der jeden Befund am Code zu widerlegen versucht "
                        "(bestätigt, möglich, widerlegt) und anschließend nur nach Übersehenem sucht; bestätigte Befunde beheben, mögliche vorher selbst prüfen, widerlegte weglassen")
#: Jarvis-Werkzeuge (MCP „Jarvis“), über die das CLI jeden Rechner-Jarvis erreicht; Brückenprüfung jedes Updates (Franks Vorgabe vom 12.12.2026).
BRUECKEN_WERKZEUG = {"hp": "jarvis_windows_hp", "power": "jarvis_windows_power", "strix": "jarvis_windows_strix", "mac": "jarvis_mac"}
#: Brücken-Bausteine außerhalb der App-Ordner, die eine Portierungssitzung reparieren und optimieren darf: nur die eigene Plattformseite,
#: die sie hier selbst testen und neu starten kann. Gemeinsame Helfer (pc-bruecke/jarvis_*.py außer der Mac-Brücke) und die andere Seite
#: fasst sie nicht an, sonst bräche ein ungetesteter Push die Brücke auf dem anderen Rechner und zwei Sitzungen kämen sich in die Quere.
BRUECKEN_DATEIEN = {
    "windows": ["Jarvis/werkzeuge/pc-bruecke/jarvis-pc-bruecke.ps1", "Jarvis/werkzeuge/pc-bruecke/einrichten.ps1", "Jarvis/werkzeuge/windows-fernsteuerung"],
    "mac": ["Jarvis/werkzeuge/pc-bruecke/jarvis_pc_bruecke.py", "Jarvis/werkzeuge/pc-bruecke/einrichten.sh", "Jarvis/werkzeuge/mac-fernsteuerung"],
}


def vermutete_gegenstuecke(c: dict, ordner: str, alle: list[dict]) -> list[dict]:
    """Höchstens zwei Commits im Zielordner, die dieselbe Änderung sein könnten: höchstens 12 Stunden entfernt, ähnlicher Titel."""
    def worte(titel: str) -> set[str]:
        return set(re.findall(r"[^\W\d_]{5,}", titel.lower())) - {"jarvis", "jarviswindows", "jarvismac", "review", "befunde", "behoben", "behebe", "beheben"}
    eigene, treffer = worte(c["titel"]), []
    for a in alle:
        if a["sha"] == c["sha"] or not any(f.startswith(ordner) for f in a["dateien"]):
            continue
        if abs(alter_stunden(a.get("zeit")) - alter_stunden(c.get("zeit"))) > 12:
            continue
        gemeinsam, kleiner = len(eigene & worte(a["titel"])), min(len(eigene), len(worte(a["titel"])))
        if gemeinsam >= 3 and gemeinsam >= 0.4 * kleiner:
            treffer.append((gemeinsam, a))
    return [a for _, a in sorted(treffer, key=lambda x: -x[0])[:2]]


def auftrag_text(plattform: str, faelle: list[dict], ziel: str, alle: list[dict] | None = None) -> str:
    pn = K["plattformen"][plattform]["name"]
    ordner = K["plattformen"][plattform]["ordner"].rstrip("/")
    skript = "python" if IST_WINDOWS else "python3"
    melden = f"{skript} Werkzeuge/jarvis-verteilung/jarvis_verteilung.py melden --plattform {plattform}"
    tests = ("`dotnet build JarvisWindows/JarvisWindows.csproj -c Release` und `pwsh -File JarvisWindows/publish.ps1 -NurBauen` "
             "(keine zweite App starten: die laufende hält die Einzelinstanz; den Start- und Versionstest mit Rückfall macht die Verteilung beim Installieren)"
             if plattform == "windows" else
             "`bash JarvisMac/build.sh check` und `bash JarvisMac/build.sh` (Bau; keine zweite App starten, den Start- und Versionstest mit Rückfall macht die Verteilung beim Installieren; beide dauern je 1–5 Minuten: gleich im Hintergrund starten und minütlich mit minute.py prüfen, nicht mit timeout im Vordergrund)")
    if plattform == "windows":
        kennung = ziel if ziel in WIN_ZIELE else "hp"
        kanal = f"`<relay>/j/<geheimnis>/{kennung}/kanal`"
        log_bruecke = r"%LOCALAPPDATA%\JarvisPcBruecke\bruecke.log"
        wecker = (f"der Wecker (Aufgabe `{WIN_ZIELE[kennung][1]}`, Relay `/pc/{kennung}-befehl`) "
                  "und die Fernsteuerung (`Jarvis/werkzeuge/windows-fernsteuerung`)")
    else:
        kanal = "`<relay>/j/<geheimnis>/kanal`"
        log_bruecke = "~/Library/Logs/JarvisPcBruecke/bruecke.log"
        wecker = "die Fernsteuerung (`Jarvis/werkzeuge/mac-fernsteuerung`)"
    freigaben = any(c.get("nurFreigabe") for c in faelle)
    zeilen = [
        f"Auftrag von der Jarvis-Verteilung der Update-Zentrale ({K['ziele'][ziel]['name']}): Portierungsprüfung für Jarvis {pn} ({ordner}).",
        f"REVIEW: Ja, Standard (von Frank für jedes Jarvis-Update festgelegt, verbindlich: am Ende `{REVIEW_BEFEHL}` (alle Argumente in Schritt 6) und EIN Gegenprüfer über alle Änderungen "
        "dieser Sitzung, ohne Rückfrage, nie eine höhere Review-Stufe; keine Review- oder Tablet-Frage stellen. Ohne Codeänderung entfällt das Review"
        + (", außer bei NUR FREIGABE: Dort gilt es immer, über die genannten Port-Commits" if freigaben else "") + ").",
        "",
        "Diese Commits haben Jarvis auf einer anderen Plattform geändert. Prüfe jeden einzeln:",
    ]
    for c in faelle:
        zeilen.append(f"- {c['sha'][:12]} ({', '.join(c['quellen'])}): {c['titel'][:300]}")
        dateien = [f for f in c["relevant"] if not nie_portieren(f)] or c["relevant"]
        zeilen.append(f"  Dateien: {', '.join(dateien[:25])}{' …' if len(dateien) > 25 else ''}")
        gegen = [] if c.get("nurFreigabe") else vermutete_gegenstuecke(c, ordner + "/", alle or [])
        if gegen:
            zeilen.append("  Vermutlich schon vorhanden, zuerst prüfen: " + "; ".join(f"{a['sha'][:12]} {a['titel'][:100]}" for a in gegen))
        if c.get("nurFreigabe"):
            zeilen.append(f"  NUR FREIGABE: Der Port liegt schon auf main (alle Commits mit diesem Trailer: {c['nurFreigabe']}), die frühere Sitzung endete ohne Meldung; bis zur Freigabe "
                          f"ist jede Installation von Jarvis {pn} gesperrt. Nicht neu portieren: jeden dieser Port-Commits auf Vollständigkeit prüfen, Schritt 3 (Tests) und "
                          f"Schritt 6 (Review) über die Dateien aller dieser Commits in {ordner} ausführen, auch ohne eigene Änderung. Erledige das vor den Schritten 4 und 5 und melde sofort, damit die Sperre fällt. Ist alles grün, `{melden} --quelle {c['sha'][:12]} "
                          "--ergebnis freigegeben --review ok --tests ok`. Befunde behebst du mit einem neuen Commit nach Schritt 7 (gleicher Trailer); gelingt das nicht, "
                          "melde `blockiert` mit dem Grund.")
    zeilen += [
        "",
        "Gehe so vor (Arbeitsordner ~/proggs, direkt auf main, Regeln der CLAUDE.md und " + ordner + "/CLAUDE.md, Port-Regeln in JarvisWindows/PORT-VERTRAG.md):",
        f"1. Lies je Commit den Diff (`git show <sha>`). Entscheide: Hat die Funktion auf {pn} einen Nutzen und ist sie dort umsetzbar? "
        f"Fehlt sie in {ordner} schon oder ist rein mobil/plattformfremd (Sensoren, Android-Oberfläche, Widgets, Health Connect, Handy-Tunnel …), "
        f"dann nicht portieren und melden: `{melden} --quelle <sha>[,<sha>] --ergebnis uebersprungen --grund \"<kurzer Grund>\"` "
        "(Commits mit demselben Grund in einer Meldung: Jede Meldung kostet mehrere Sekunden).",
        f"2. Sonst portiere die Funktion nach {ordner} (gleiche Namen und Texte wie im Ursprung). Hat die andere Desktop-Fassung den Commit schon portiert "
        "(`git log origin/main --oneline --grep \"Jarvis-Portierung:.*<sha12>\" -- JarvisMac JarvisWindows`), nimm deren Port samt Review-Nachzügen als Vorlage. Live-Sprachmodus und bestehende Abläufe dürfen nicht gestört werden. "
        "Funktionsgleichstand: Was eine Jarvis-Fassung kann, müssen alle können (Handy, Mac, Windows HP, Power-PC und ROG Strix). Vergleiche für die betroffenen Bereiche "
        "`Jarvis/app/src/main/assets/funktionen.md`, `JarvisMac/funktionen.md` und `JarvisWindows/funktionen.md`; Lücken in "
        f"{ordner} schließt du gleich mit, Lücken anderer Fassungen nennst du im Abschlussbericht.",
        f"3. Plattformtests: {tests}.",
        f"4. Brückenprüfung (bei jedem Update, auch wenn du nichts portierst); das Prüfen ist nur lesend, Beheben nur wie am Ende dieses Schritts beschrieben: Jarvis auf {K['ziele'][ziel]['name']} muss mit allen Brücken voll funktionieren, "
        "von außen ansteuerbar sein und selbst in alle Richtungen ansteuern können, wie ein Netzwerk. Zentrale ist das CLI: Von dieser CLI-Sitzung aus muss jede "
        "Jarvis-Fassung erreichbar sein. Prüfe jede Brücke mit kurzen Zeitlimits und miss die Antwortzeit. Schicke dabei keine Nachrichten an andere Rechner "
        "oder ans Handy (kein `…_sprechen`, kein `…_starten`): Das landete in Franks Gesprächen, könnte einen Live-Sprachmodus stören und weckte ausgeschaltete Rechner.",
        "   a) CLI ⇄ Jarvis über die Jarvis-Werkzeuge dieser Sitzung (MCP „Jarvis“, bei Bedarf per Werkzeugsuche laden): `jarvis_status` und `pc_status` (Handy, "
        f"Relay auf Hostinger, verbundene Rechner), dann je Rechner das Lesewerkzeug ({', '.join(f'`{p}_lesen`' for p in BRUECKEN_WERKZEUG.values())}). "
        "Ein ausgeschalteter Laptop ist kein Brückenfehler; der Mac läuft immer und muss als verbunden erscheinen.",
        f"   b) Handy ⇄ dieser Rechner über das Relay: App-Kanal ({kanal}) und Agentenkanal anhand des Logbuchs der laufenden App (Verbindung, Quittungen, "
        "frische Fehler) und die MCP-Werkzeuge des Handys in der App.",
        f"   c) PC-Brücke für Programmieraufträge vom Handy: läuft sie, und ist `{log_bruecke}` ohne frische Fehler? Dazu {wecker}.",
        "   d) Hostinger-Server: Relay erreichbar (Host steht als `host=` in `~/SK/Jarvis/relay.properties`; `curl -s -o /dev/null -w '%{http_code} %{time_total}' https://<host>/`, 404 = erreichbar, Geheimnis nie ausgeben) und `ssh " + ("-i ~/SK/second-brain/id_ed25519 " if plattform == "mac" else "") + "-o BatchMode=yes -o ConnectTimeout=10 root@168.231.83.205 cat /home/jarvis/.openlauncher/repo-status.json` (fragt ssh nach Passwort oder Hostschlüssel, ist das ein Befund für den Bericht, kein Grund zu warten) zeigt `\"ok\": true`.",
        "   e) Handy-Jarvis ⇄ seine Apps (Franks Vorgabe vom 12.12.2026: Das Handy ist die Zentrale, von dort müssen alle Brücken in alle Richtungen "
        "einwandfrei laufen; das Tablet trägt dieselbe App): `jarvis_status` muss jede angebundene App als „bereit“ melden. Dann `logbuch_lesen` mit "
        "art=fehler, art=netz und art=dauer (tage=2) auswerten: wiederkehrende Fehler je App oder Werkzeug, abgelehnte Aufrufe (etwa eine Kennung oder ein "
        "Parameter, den eine Desktop-Fassung schickt und das Handy nicht kennt), Zeitüberschreitungen, auffällig langsame Abläufe und Logikfehler (falsch "
        "eingeordnete Fehlerursachen, doppelte Einträge, Meldungen, die nicht zur Ursache passen, Fehler, die still als Erfolg gelten). Je Befund Ursache "
        "und Fundstelle im Code belegen (`Jarvis/app/src/main/java/…` bzw. die Desktop-Fassungen). Liegt die Ursache in "
        f"{ordner}, behebe sie dort wie in Schritt 2; Ursachen in der Handy-App nennst du mit Datei, Zeile und konkretem Vorschlag im Abschlussbericht "
        "(kein Android-Bau in dieser Sitzung). Nur lesend über die Jarvis-Werkzeuge, keine Eingriffe am Handy oder Tablet. Einmalige Störungen fremder "
        "Dienste (etwa ein 503 des Wetterdienstes) sind kein Brückenfehler; ein abgelaufener Schlüssel ist einer, den nur Frank beheben kann: nennen.",
        f"   Ist eine Brücke dieses Rechners gestört: Ursache belegen und dauerhaft beheben, entweder im App-Kanal in {ordner} oder in der eigenen Brückenseite "
        f"dieser Plattform ({', '.join(f'`{b}`' for b in BRUECKEN_DATEIEN[plattform])}); die Seite der anderen Plattform und die gemeinsamen Helfer in "
        "`Jarvis/werkzeuge/pc-bruecke` fasst du nicht an, dort nennst du den nötigen Gleichzug im Abschlussbericht. Eine geänderte Brückenseite testest du hier: "
        "die vorhandenen `test_*.py` in `Jarvis/werkzeuge/pc-bruecke`, Neustart nur über ihr Einrichtungsskript (nie nur über die Aufgabenplanung) und danach "
        "ihr Protokoll. Ursache und Vorbeugung hältst du im passenden Bug-Almanach unter `bugs/` fest. Defekte an der Handy-App, am Relay oder auf einem anderen "
        "Rechner: dort nicht eingreifen, Ursache und Fundstelle im Abschlussbericht nennen; sie blockieren die Freigabe der Portierung nicht. Nichts auf anderen "
        "Rechnern installieren oder neu starten, den Live-Sprachmodus und laufende CLI-Sitzungen nicht stören.",
        "5. Kurze Optimierungsphase der Brücken: Aus den gemessenen Zeiten und den Protokollen den klarsten Flaschenhals finden (Wartezeiten, Zeitlimits, "
        "Wiederholungen, Abfragetakt, doppelte Anfragen) und höchstens zwei klar belegte Verbesserungen in denselben erlaubten Pfaden umsetzen. "
        "An der Brückenseite misst du vorher und nachher selbst (nach dem Neustart über das Einrichtungsskript); eine Änderung am App-Kanal kannst du erst nach der "
        "Installation messen: Nenne dann den Vorher-Wert und die erwartete Wirkung, die nächste Brückenprüfung misst nach. Nichts darf langsamer werden, keine "
        "Funktion darf verloren gehen; ohne klaren Flaschenhals nichts ändern.",
        f"6. Danach, nur wenn du in Schritt 2, 4 oder 5 Code geändert hast{' (bei NUR FREIGABE immer)' if freigaben else ''}, das Standard-Code-Review mit genau zwei Agenten: zuerst `{REVIEW_BEFEHL} <deine geänderten Pfade> {REVIEW_TEXT}`, {REVIEW_GEGENPRUEFUNG} "
        f"(nur die Pfade, die du in dieser Sitzung geändert hast{f', bei NUR FREIGABE dazu die Dateien der genannten Port-Commits in {ordner}' if freigaben else ''}, nie der ganze Arbeitsbaum mit Änderungen anderer Sitzungen; Effort des Reviews high, am Ende höchstens "
        "20 Befunde, nur konkrete, nachvollziehbare). Behebe die Befunde in deinen Pfaden, Befunde in fremdem Code nennst du nur. Dann Tests erneut.",
        f"7. Nur wenn Review und Tests grün sind: Jede Änderung in {ordner} (Portierung oder Korrektur am App-Kanal) braucht den Versionssprung (echte Systemzeit), "
        "sonst installiert die Verteilung sie nie; funktionen.md der Zielplattform knapp nachziehen, committen mit der "
        f"Commit-Nachricht `{ordner}: <was portiert wurde>` und dem Trailer `{TRAILER} <sha12>[, <sha12>]` (12 Zeichen) als eigene letzte Zeile vor Co-Authored-By, "
        f"rebasen, pushen. Dann `{melden} --quelle <sha>[,<sha>] --ergebnis freigegeben --review ok --tests ok`. Korrekturen an der Brückenseite und der Almanach-Eintrag "
        "kommen in einen eigenen Commit ohne Trailer, sobald ihre eigenen Tests grün sind, unabhängig vom Ausgang der Portierung.",
        f"8. Bleibt das Review oder ein Test der Portierung rot, NICHT pushen und die Änderung in {ordner} vollständig verwerfen: eigene ungepushte Commits mit `git reset --keep HEAD~<Anzahl deiner ungepushten Commits>` zurücknehmen, dann nur die Dateien, die du selbst geändert hast, mit `git restore --source=HEAD --staged --worktree -- <deine Dateien>` zurücksetzen und mit `git status --short -- {ordner}` prüfen, dass von dir nichts übrig ist (ein abweichender Arbeitsbaum blockiert jede spätere Installation). NIE `git reset --hard` oder `git restore` auf den ganzen Ordner (löscht fremde, nicht committete Arbeit) und NIE `git reset --soft origin/main` (ist origin/main inzwischen vorgerückt, bleiben Rücknahmen fremder Commits vorgemerkt); dann melden: `{melden} --quelle <sha> --ergebnis blockiert --review <ok|fehler> --tests <ok|fehler> --grund \"<Grund>\"`. "
        "Die Verteilung blockiert dann diese Änderung, die letzte funktionierende Version bleibt installiert. Grün getestete Brückenkorrekturen aus Schritt 7 bleiben bestehen.",
        "9. Jeder aufgeführte Commit gehört in genau eine Meldung. Installiert wird nicht von dir, sondern von der Verteilung "
        f"(`{skript} Werkzeuge/jarvis-verteilung/jarvis_verteilung.py auto --jetzt` darfst du am Ende einmal starten).",
        "10. Keine fremden geänderten Dateien mitcommitten, nur die eigenen Pfade stagen. Kein Android-Bau, kein APK-Update: diese Sitzung ändert nur "
        + ordner + ", die eigene Brückenseite oben und den Almanach unter `bugs/`. Neustart-Hinweise und Freigaben für CLI-kritische Updates nicht anfassen.",
        "11. Abschlussbericht: Portierung je Commit, Brückentabelle (Brücke, Richtung, ok oder Fehler, Antwortzeit), Befunde der Handy-App-Brücken "
        "aus 4e (Ursache, Fundstelle, Vorschlag), Optimierung mit vorher und nachher, offene Lücken im Funktionsgleichstand und Defekte außerhalb dieses Rechners.",
    ]
    return "\n".join(zeilen) + "\n"


def launcher_fehler() -> str:
    """Grund aus dem Protokoll des OpenLaunchers (er endet nur mit einem Code, ohne Ausgabe); leer, wenn keiner dort steht."""
    basis = Path(os.environ.get("APPDATA", "")) if IST_WINDOWS else Path.home() / "Library/Application Support"
    try:
        zeilen = (basis / "OpenLauncher" / "logs" / f"launcher_{dt.date.today():%Y%m%d}.jsonl").read_bytes()[-50000:].decode("utf-8", "replace").splitlines()
        treffer = [z for z in zeilen if '"JarvisAuftrag"' in z and '"ERROR"' in z]
        return ": " + str(json.loads(treffer[-1]).get("msg", ""))[:300] if treffer else ""
    except (OSError, ValueError):
        return ""


def launcher_starten(datei: Path, name: str) -> tuple[bool, str]:
    l = K["launcher"]
    args = ["--jarvis-auftrag", str(datei), "--name", name, "--profil", l["profil"], "--modus", l["modus"],
            "--modell", l["modell"], "--effort", l["effort"], "--ordner", str(REPO)]
    if SIM:
        ziel = Path(SIM) / "gestartet"
        ziel.mkdir(exist_ok=True)
        shutil.copy2(datei, ziel / f"{eigenes_ziel()}-{len(list(ziel.iterdir())) + 1}.md")
        return True, "simuliert gestartet"
    if IST_WINDOWS:
        exe = REPO / "OpenLauncher/bin/Release/net8.0-windows10.0.19041.0/win-x64/OpenLauncher.exe"
    else:
        exe = Path("/Applications/OpenLauncher.app/Contents/MacOS/OpenLauncher")
    if not exe.exists():
        return False, f"OpenLauncher nicht gefunden: {exe}"
    try:
        p = subprocess.Popen([str(exe), *args], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                             stderr=subprocess.DEVNULL, cwd=str(exe.parent), creationflags=OHNE_FENSTER)
        code = p.wait(timeout=120)
    except subprocess.TimeoutExpired:
        return True, "OpenLauncher antwortete nicht in zwei Minuten, die Sitzung läuft vermutlich"
    except OSError as e:
        return False, f"OpenLauncher ließ sich nicht starten: {e}"
    return (code == 0), ("Sitzung gestartet" if code == 0 else f"OpenLauncher-Code {code}{launcher_fehler()}")


#: Windows erlaubt je Befehlszeile 32767 Zeichen, und der Auftrag geht als Argument an das CLI. Darüber startet die Sitzung nie, der
#: OpenLauncher meldet trotzdem Erfolg (er öffnet nur das Terminal): 90 Commits ergaben am 27.12.2026 59.024 Zeichen.
AUFTRAG_ZEICHEN = 28000


def startdatei(datei: Path, text: str) -> Path:
    """Die Datei, die der OpenLauncher als erste Nachricht übergibt: der Auftrag selbst oder, wenn er zu lang ist, sein Kopf mit Verweis."""
    if len(text) + text.count('"') <= AUFTRAG_ZEICHEN:  # Anführungszeichen zählen dort doppelt
        return datei
    kurz = datei.with_name(datei.stem + "-start.md")
    kurz.write_text(text.split("\n\n", 1)[0] + f"\n\nDein vollständiger Auftrag mit allen Commits und Schritten steht in der Datei {datei}. "
                    "Lies sie zuerst ganz (sie ist lang, notfalls in Teilen) und führe ihn genau so aus.\n", encoding="utf-8")
    return kurz


#: Tage zwischen zwei automatischen Portierungssitzungen je Plattform (0 = nach jedem Prüfen, nur für Tests).
RHYTHMUS_TAGE = float(os.environ.get("JARVIS_VERTEILUNG_RHYTHMUS_TAGE") or K.get("rhythmusTage", 7))


def rhythmus_schluessel(plattform: str) -> str:
    """Merker der letzten Portierungssitzung je Plattform im Verteil-Buch (für alle Rechner einer Plattform derselbe Takt);
    außerhalb von `<plattform>/`, damit er in Status und Sperren nicht als Portierung zählt."""
    return f"rhythmus/{plattform}.json"


def letzte_sitzung(plattform: str, buch: dict) -> str | None:
    """Startzeit der letzten Portierungssitzung dieser Plattform. Ohne Merker (erster Lauf nach der Umstellung) zählt der
    jüngste Anspruch im Buch-Verlauf, sonst begänne sofort eine weitere Sitzung."""
    eintrag = buch.get(rhythmus_schluessel(plattform))
    if eintrag is not None:
        return eintrag.get("zeit") or None  # leer = der letzte Start scheiterte, nichts lief: fällig
    roh = git("log", "-1", "--format=%cI", "--fixed-strings", f"--grep=Portierungsprüfung {plattform} beansprucht",
              "origin/main", "--", DATEN, pruefen=False).strip()
    return roh or None


def naechste_automatische(plattform: str, buch: dict) -> dt.datetime | None:
    """Ab wann die nächste automatische Portierungssitzung starten darf; None = jetzt fällig."""
    if RHYTHMUS_TAGE <= 0:
        return None
    alter = max(0.0, alter_stunden(letzte_sitzung(plattform, buch)))  # Uhr eines anderen Rechners geht vor: nie über 7 Tage
    if alter >= RHYTHMUS_TAGE * 24:
        return None
    return dt.datetime.now().astimezone() + dt.timedelta(hours=RHYTHMUS_TAGE * 24 - alter)


def bedarf(plattform: str, buch: dict, alle: list[dict], sofort: bool = False) -> dict:
    """Rein lesend: was ein Lauf für diese Plattform verbuchen, blockieren oder starten müsste, samt Meldungen für die Karte."""
    b = {"verbuchen": {}, "blockieren": {}, "starten": [], "reparatur": False, "meldungen": []}
    kand = kandidaten(plattform, alle)
    for c in kand:
        k = schluessel(plattform, c["sha"])
        # schonPortiert: Ergebnis-Commit liegt schon vor; die Freigabe kommt von der Sitzung
        if k not in buch and not c["schonPortiert"] and c["vorentscheid"]:
            b["verbuchen"][k] = {"quelle": c["sha"], "plattform": plattform, "titel": c["titel"], "quellen": c["quellen"],
                                 "status": "uebersprungen", "grund": c["vorentscheid"], "automatisch": True,
                                 "host": host(), "zeit": jetzt()}
    # abgelaufene Ansprüche: neuer Versuch oder nach maxVersuche blockiert
    for k, e in buch.items():
        if k.startswith(plattform + "/") and e.get("status") == "in_arbeit" and ohne_meldung(e) and e.get("versuch", 1) >= K["maxVersuche"]:
            b["blockieren"][k] = {**e, "status": "blockiert", "automatisch": True,
                                  "grund": f"Portierung {e.get('versuch')}× ohne Ergebnis abgebrochen", "zeit": jetzt()}
    buch = {**buch, **b["verbuchen"], **b["blockieren"]}

    offen = []
    for c in kand:
        e = buch.get(schluessel(plattform, c["sha"]))
        if freigabe_haengt(c, e, sofort):
            offen.append({**c, "nurFreigabe": ", ".join(p["sha"][:12] for p in c["portCommits"])})
        elif not c["schonPortiert"] and not c["vorentscheid"] and (e is None or ohne_meldung(e, sofort)):
            offen.append(c)
    if not offen:
        return b
    laufend = [e for k, e in buch.items() if k.startswith(plattform + "/") and e.get("status") == "in_arbeit" and not ohne_meldung(e)]
    if laufend:
        b["meldungen"].append(f"{len(offen)} Änderung(en) warten, Portierungssitzung läuft bereits auf {laufend[0].get('host')}")
        return b
    faellig = None if sofort else naechste_automatische(plattform, buch)
    if faellig is not None:
        # Reparaturen warten nicht: ein Port ohne Freigabe (freigabe_haengt) oder ein abgelaufener Anspruch einer abgebrochenen
        # Sitzung sperrte sonst die Installation bzw. ließe den zweiten Versuch bis zu 7 Tage liegen.
        dringend = [c for c in offen if c.get("nurFreigabe") or schluessel(plattform, c["sha"]) in buch]
        gesammelt = len(offen) - len(dringend)
        if gesammelt:
            b["meldungen"].append(f"{gesammelt} Änderung(en) gesammelt für die wöchentliche Portierungsprüfung ab {faellig:%d.%m.%Y %H:%M} Uhr "
                                  "(sofort: Karte „Manuell starten“)")
        offen, b["reparatur"] = dringend, bool(dringend)
    b["starten"] = offen
    return b


def portierung(plattform: str, ziel: str, buch: dict, alle: list[dict], darf_starten: bool, sofort: bool = False) -> list[str]:
    b = bedarf(plattform, buch, alle, sofort)
    paket, reparatur = b["starten"], b["reparatur"]  # alle offenen Änderungen gesammelt in einer Sitzung (wöchentlicher Durchlauf)
    neben = {**b["verbuchen"], **b["blockieren"]}
    warten = []
    if paket and not darf_starten:
        warten.append(f"{len(paket)} Änderung(en) brauchen eine Portierungsprüfung (Start beim nächsten Prüfen in der geöffneten Update-Zentrale)")
        paket = []
    elif paket and (live := live_aktiv()):
        warten.append(f"{len(paket)} Änderung(en) brauchen eine Portierungsprüfung, Start wartet: {live}")
        paket = []

    def neben_schreiben() -> list[str]:
        teile = [text for text in (f"{len(b['verbuchen'])} Änderung(en) für {plattform} ohne Portierung verbucht" if b["verbuchen"] else "",
                                   f"{len(b['blockieren'])} hängende Portierung(en) für {plattform} blockiert" if b["blockieren"] else "") if text]
        if not teile:
            return []
        ok, grund = buch_schreiben(neben, "Jarvis-Verteilung: " + ", ".join(teile))
        if not ok:
            log(f"Verbuchen fehlgeschlagen: {grund}")
        return [f"{len(b['verbuchen'])} Änderung(en) ohne Portierungsbedarf verbucht" + ("" if ok else f" (nicht gespeichert: {grund})")] if b["verbuchen"] else []

    if not paket:
        return neben_schreiben() + b["meldungen"] + warten

    anspruch = {}
    for c in paket:
        k = schluessel(plattform, c["sha"])
        alt = buch.get(k) or {}
        versuch = alt.get("versuch", 0) + 1 if alt.get("status") == "in_arbeit" and k not in b["blockieren"] else 1
        anspruch[k] = {"quelle": c["sha"], "plattform": plattform, "titel": c["titel"], "quellen": c["quellen"],
                       "status": "in_arbeit", "host": host(), "ziel": ziel, "zeit": jetzt(), "versuch": versuch}

    def frei(stand: dict) -> tuple[bool, str]:
        for k in anspruch:
            e = stand.get(k)
            if e and not ohne_meldung(e, sofort):
                return False, f"schon vergeben an {e.get('host')} ({e.get('status')})"
        # Ein anderer Rechner derselben Plattform hat die Wochenprüfung inzwischen gestartet.
        if not sofort and not reparatur and naechste_automatische(plattform, stand) is not None:
            return False, "die wöchentliche Prüfung hat inzwischen ein anderer Rechner gestartet"
        return True, ""

    rk = rhythmus_schluessel(plattform)
    rhythmus_alt = buch.get(rk)
    if not reparatur:
        takt = {rk: {"plattform": plattform, "zeit": jetzt(), "host": host(), "manuell": sofort, "commits": len(paket)}}
    elif rhythmus_alt is None and (seit := letzte_sitzung(plattform, buch)):
        # Eine Reparatur setzt den Wochentakt nicht neu. Ohne Merker fände letzte_sitzung danach aber genau diesen Anspruch im
        # Verlauf (27.12.2026: Wochenprüfung vom 29.12. auf den 03.01. verschoben), darum den bisherigen Stand jetzt festhalten.
        takt = {rk: {"plattform": plattform, "zeit": seit, "host": host(), "nachgetragen": True}}
    else:
        takt = {}
    # Verbuchtes im selben Push: ein zweiter kostete rund 10 Sekunden.
    ok, grund = buch_schreiben({**neben, **anspruch, **takt}, f"Jarvis-Verteilung: Portierungsprüfung {plattform} beansprucht von {host()}",
                               frei, ANSPRUCH_SPAETESTENS)
    if not ok:
        log(f"Portierungsprüfung {plattform} nicht übernommen: {grund}")
        return neben_schreiben() + b["meldungen"] + [f"Portierungsprüfung nicht übernommen: {grund}"]
    meldungen = ([f"{len(b['verbuchen'])} Änderung(en) ohne Portierungsbedarf verbucht"] if b["verbuchen"] else []) + b["meldungen"]
    auftraege = zustand_ordner() / "auftraege"
    auftraege.mkdir(exist_ok=True)
    datei = auftraege / f"portierung-{plattform}-{dt.datetime.now():%Y%m%d-%H%M%S}.md"
    text = auftrag_text(plattform, paket, ziel, alle)
    datei.write_text(text, encoding="utf-8")
    gestartet, info = launcher_starten(startdatei(datei, text), f"Jarvis-Verteilung: Portierung {plattform}")
    log(f"Portierungssitzung {plattform}{'' if gestartet else ' nicht gestartet, fehlgeschlagen'}: {info} ({len(paket)} Commits, {datei})")
    if not gestartet:
        rueckgabe = {k: {**buch, **neben}.get(k) for k in anspruch}
        if not reparatur:
            # Ohne früheren Merker nicht löschen: Der Verlauf fände sonst den eben gepushten Anspruch und zählte den
            # gescheiterten Start 7 Tage lang als Sitzung. Leere Zeit = fällig.
            rueckgabe[rk] = rhythmus_alt or {"plattform": plattform, "zeit": "", "host": host(), "fehlgeschlagen": info}
        ok, grund = buch_schreiben(rueckgabe, f"Jarvis-Verteilung: Anspruch {plattform} zurückgegeben ({info})")
        if not ok:
            log(f"Anspruch {plattform} nicht zurückgegeben, fehlgeschlagen: {grund}")
        meldungen.append(f"Portierungssitzung nicht gestartet: {info}")
    else:
        meldungen.append(f"Portierungssitzung gestartet für {len(paket)} Änderung(en)")
    return meldungen


# ---------------------------------------------------------------- Installation

ANZEIGE = {"uebersprungen": "übersprungen", "nicht_installiert": "nicht installiert", "in_arbeit": "in Arbeit"}


def installieren(ziel: str, buch: dict, alle: list[dict], vorspul: str = "") -> dict:
    plattform = plattform_von(ziel)
    ordner = K["plattformen"][plattform]["ordner"]
    vorher = installierte_version(ziel)
    soll = quellversion(plattform)
    # Vor 14.12.2026 galt der ROG Strix als HP: Läuft dort noch die HP-Fassung, zieht publish.ps1 -Geraet strix sie um (entfernt HP),
    # auch ohne neue Version, statt sie als „nicht installiert“ liegen zu lassen, wo sie dem echten HP-Laptop die Post wegnähme.
    umzug = False
    if not vorher and ziel == "strix" and not SIM and (win_ordner("hp") / "JarvisWindows.exe").exists():
        vorher = installierte_version("hp")
        umzug = bool(vorher)
    ergebnis = {"ziel": ziel, "vorher": vorher, "soll": soll}
    if not vorher:
        return {**ergebnis, "ergebnis": "nicht_installiert", "grund": "Jarvis ist auf diesem Rechner nicht installiert"}
    if not umzug and vtupel(quellversion(plattform, "origin/main") or soll) <= vtupel(vorher):
        return {**ergebnis, "ergebnis": "aktuell", "grund": f"installiert {vorher} ist aktuell"}
    if (abw := git("diff", "--name-only", "origin/main", "--", ordner, pruefen=False).strip()):
        if vorspul:
            return {**ergebnis, "ergebnis": "wartet", "grund": f"Repo ließ sich nicht vorspulen ({vorspul[:160]}), neuer Stand liegt noch nicht im Arbeitsbaum"}
        return {**ergebnis, "ergebnis": "wartet", "grund": f"lokaler Stand von {ordner} weicht von origin/main ab ({abw.splitlines()[0]} …)"}
    if not umzug and vtupel(soll) <= vtupel(vorher):
        return {**ergebnis, "ergebnis": "aktuell", "grund": f"installiert {vorher} ist aktuell"}
    letzte = buch.get(f"installiert/{ziel}.json") or {}
    if letzte.get("ergebnis") == "fehlgeschlagen" and letzte.get("versucht") == soll and alter_stunden(letzte.get("zeit")) < 6:
        return {**ergebnis, "ergebnis": "wartet", "grund": f"{soll} scheiterte zuletzt ({letzte.get('grund', '')[:160]}); nächster Versuch nach 6 Stunden oder mit neuer Version"}
    if (sperre := installations_sperre(plattform, buch, alle)):
        return {**ergebnis, "ergebnis": "blockiert" if sperre.startswith("blockiert") else "wartet", "grund": sperre}
    if (live := live_aktiv()):
        return {**ergebnis, "ergebnis": "wartet", "grund": live}
    log(f"Installiere Jarvis {soll} (bisher {vorher})")
    sicherung = sichern(ziel)
    ok, info = bauen_und_installieren(ziel)
    nachher = installierte_version(ziel)
    if ok:
        for _ in range(20 if not SIM else 1):
            if laeuft(ziel):
                break
            time.sleep(1.5)
        ok = nachher == soll and laeuft(ziel)
        if not ok:
            info = f"Prüfung nach der Installation fehlgeschlagen (Version {nachher or '?'} statt {soll}, läuft: {'ja' if laeuft(ziel) else 'nein'})"
    abgebrochen_vor_tausch = info.startswith("abgebrochen vor dem Tausch")
    if ok:
        e = {**ergebnis, "ergebnis": "installiert", "nachher": nachher, "grund": info}
    elif abgebrochen_vor_tausch:
        e = {**ergebnis, "ergebnis": "wartet", "nachher": nachher, "grund": info + "; installierte Version unberührt"}
    elif nachher == vorher and laeuft(ziel):
        # Bau scheiterte, bevor die installierte App angefasst wurde: nichts wiederherstellen, Jarvis nicht neu starten.
        e = {**ergebnis, "ergebnis": "fehlgeschlagen", "nachher": nachher, "grund": f"{info}; installierte Version {vorher} unberührt"}
    else:
        rueck = wiederherstellen(ziel, sicherung) if sicherung else "keine Sicherung vorhanden"
        e = {**ergebnis, "ergebnis": "fehlgeschlagen", "nachher": installierte_version(ziel), "grund": f"{info}; letzte Version {rueck}"}
    log(f"Installation: {e['ergebnis']} – {e['grund']}")
    if e["ergebnis"] != "wartet":
        eintrag = {"ziel": ziel, "version": e.get("nachher") or vorher, "versucht": soll, "ergebnis": e["ergebnis"],
                   "grund": e["grund"], "host": host(), "zeit": jetzt()}
        buch_schreiben({f"installiert/{ziel}.json": eintrag}, f"Jarvis-Verteilung: {ziel} {ANZEIGE.get(e['ergebnis'], e['ergebnis'])} {soll}")
    return e


def stand_abweichung(ziel: str, buch: dict) -> dict | None:
    """Eintrag für das Buch, wenn hier eine andere Version läuft, als es den übrigen Rechnern zeigt (eine Sitzung hat direkt
    installiert, oder der Push nach der Installation scheiterte). None = stimmt."""
    version = installierte_version(ziel)
    e = buch.get(f"installiert/{ziel}.json") or {}
    if not version or e.get("version") == version:
        return None
    return {"ziel": ziel, "version": version, "versucht": version, "ergebnis": "installiert",
            "grund": "Stand abgeglichen (nicht über die Verteilung installiert)", "host": host(), "zeit": jetzt()}


# ---------------------------------------------------------------- Status

def status(buch: dict, alle: list[dict], lokal: dict | None = None, online: bool | None = None) -> dict:
    """`online`: ob der Stand eben von GitHub geholt wurde (None = nicht versucht); offline ist „aktuell“ nicht belegt."""
    ziele = []
    for ziel, zk in K["ziele"].items():
        pl = zk["plattform"]
        eintraege = [e for k, e in buch.items() if k.startswith(pl + "/")]
        def liste(st):
            return [{"sha": e.get("quelle", "")[:12], "titel": e.get("titel", ""), "grund": e.get("grund", ""), "host": e.get("host", "")}
                    for e in sorted(eintraege, key=lambda x: x.get("zeit", ""), reverse=True) if e.get("status") == st]
        inst = buch.get(f"installiert/{ziel}.json") or {}
        installiert = installierte_version(ziel) if ziel == eigenes_ziel() else inst.get("version", "")
        bereit = quellversion(pl, "origin/main")
        sperre = installations_sperre(pl, buch, alle)
        offen = [c for c in kandidaten(pl, alle) if schluessel(pl, c["sha"]) not in buch and not c["schonPortiert"]]
        if sperre and sperre.startswith("blockiert"):
            zustand = "blockiert"
        elif not installiert:
            zustand = "unbekannt" if ziel != eigenes_ziel() else "nicht_installiert"
        elif vtupel(bereit) > vtupel(installiert):
            zustand = "wartet" if sperre else "bereitgestellt"
        else:
            zustand = "aktuell"
        ziele.append({
            "ziel": ziel, "name": zk["name"], "plattform": pl, "lokal": ziel == eigenes_ziel(),
            "installiert": installiert, "bereitgestellt": bereit, "zustand": zustand, "sperre": sperre,
            "letzteInstallation": inst or None,
            "portierung": {"geprueft": len(eintraege), "offen": len(offen), "in_arbeit": liste("in_arbeit"),
                           "freigegeben": liste("freigegeben")[:5], "uebersprungen": liste("uebersprungen")[:5],
                           "blockiert": liste("blockiert")},
        })
    return {"zeit": jetzt(), "host": host(), "ziel": eigenes_ziel(), "online": online, "ziele": ziele, "lokal": lokal or {}}


def text_zeilen(ziele: list[dict]) -> list[str]:
    """Der eigene Rechner zuerst (im gekürzten Verlauf der Zentrale sah man sonst nur den HP-Laptop); Portierung einmal je Plattform."""
    gezeigt, zeilen = set(), []
    for z in sorted(ziele, key=lambda z: not z["lokal"]):
        zeilen.append(text_zeile(z, z["plattform"] not in gezeigt))
        gezeigt.add(z["plattform"])
    return zeilen


def text_zeile(z: dict, mit_portierung: bool) -> str:
    p = z["portierung"]
    teile = [f"{z['name']}{' (dieser Rechner)' if z['lokal'] else ''}: installiert {z['installiert'] or '–'}, bereitgestellt {z['bereitgestellt'] or '–'} ({z['zustand']})"]
    if mit_portierung:
        teile.append(f"Portierung {z['plattform']}: {p['geprueft']} geprüft, {len(p['freigegeben'])} freigegeben, "
                     f"{len(p['uebersprungen'])} übersprungen, {len(p['in_arbeit'])} in Arbeit, {len(p['blockiert'])} blockiert, {p['offen']} offen")
        for u in p["uebersprungen"][:2]:
            teile.append(f"  übersprungen {u['sha'][:8]}: {u['grund']}")
        for b in p["blockiert"][:2]:
            teile.append(f"  blockiert {b['sha'][:8]}: {b['grund']}")
    if z["sperre"]:
        teile.append(f"  Sperre: {z['sperre']}")
    li = z.get("letzteInstallation")
    if li:
        teile.append(f"  zuletzt {li.get('ergebnis')} {li.get('versucht', '')} am {li.get('zeit', '')[:16].replace('T', ' ')}: {li.get('grund', '')}")
    return "\n".join(teile)


def ausgeben(daten: dict, als_json: bool, kurz: str) -> None:
    if daten.get("ziele"):
        daten["text"] = "\n".join(text_zeilen(daten["ziele"]) + ["• " + m for m in daten.get("lokal", {}).get("meldungen", [])])
        daten["kurz"] = kurz
    if os.environ.get("JARVIS_VERTEILUNG_JSON"):
        Path(os.environ["JARVIS_VERTEILUNG_JSON"]).write_text(json.dumps(daten, ensure_ascii=False, indent=1), encoding="utf-8")
    if als_json:
        print(json.dumps(daten, ensure_ascii=False, indent=1))
    else:
        for zeile in text_zeilen(daten.get("ziele", [])):
            print(zeile)
        for m in daten.get("lokal", {}).get("meldungen", []):
            print("• " + m)
    print("JARVIS_VERTEILUNG_STATUS=" + kurz)


# ---------------------------------------------------------------- Befehle

def befehl_auto(args) -> int:
    global ANSPRUCH_SPAETESTENS
    ziel = eigenes_ziel()
    if ziel not in K["ziele"]:
        print("JARVIS_VERTEILUNG_STATUS=fehler Unbekannter Rechner")
        return 2
    uebergabe = zustand_ordner() / "uebergabe"
    if args.befehl == "auto" and not args.jetzt:
        # Plain `auto` comes from the task "JarvisVerteilung" (or an old 30-minute/logon trigger that could not be removed
        # without admin rights). It may only run right after the update center handed its run over; otherwise do nothing.
        # The hand-over carries the requested mode, so a Prüfen hand-over never installs and an Installieren one never
        # starts sessions. A hand-over is consumed only under the run lock, and one that arrives while this run works
        # (the update chain's install, seconds after its pre-check) is done right after it: on 10.12. and 12.12.2026 that
        # second hand-over was dropped (task busy, IgnoreNew) and the Jarvis update silently never ran.
        if uebergabe_lesen(uebergabe, UEBERGABE_FRIST) is None:
            print("JARVIS_VERTEILUNG_STATUS=ruht nur mit geöffneter Update-Zentrale")
            return 0
        ergebnis = 0
        for _ in range(3):
            sperre = lauf_sperre_abwarten(45 * 60)
            if sperre is None:
                print("JARVIS_VERTEILUNG_STATUS=laeuft_schon Übergabe bleibt liegen, ein anderer Lauf hält die Sperre")
                return 0
            # Waiting for the lock may outlast the freshness limit; the hand-over was fresh when this run started.
            modus = uebergabe_nehmen(uebergabe, 3 * 3600)
            if modus is None:
                sperre.unlink(missing_ok=True)
                break
            args.ohne_installation = bool(modus.get("ohne_installation"))
            args.ohne_sitzung = bool(modus.get("ohne_sitzung"))
            args.manuell = bool(modus.get("manuell"))
            kennungen = list(modus.get("kennungen") or [])
            beginn = time.time()
            # No card waits with a time limit here, so a slow start must not give up the porting session.
            ANSPRUCH_SPAETESTENS = 900
            try:
                ergebnis = auto_lauf(args, ziel, sperre, kennungen)
            except Exception as e:
                ergebnis_schreiben(kennungen, "fehlgeschlagen", [f"Hintergrundlauf abgebrochen: {e}"[:400]])
                raise
            # A hand-over written while this run worked counts however long the run took (a build: up to 35 minutes).
            if uebergabe_lesen(uebergabe, time.time() - beginn + UEBERGABE_FRIST) is None:
                break
        return ergebnis
    if ist_erhoeht():
        # Erhöht gestartet (Update-Zentrale als Administrator): Sitzungen und Jarvis sollen nicht erhöht laufen.
        if args.ohne_installation and nichts_zu_tun(args, ziel):
            return 0
        kennung = ""
        try:
            kennung = uebergabe_schreiben(uebergabe, args.ohne_installation, args.ohne_sitzung, getattr(args, "manuell", False))
            r = subprocess.run(["schtasks", "/Run", "/TN", "JarvisVerteilung"], capture_output=True, text=True,
                               encoding="oem", errors="replace", creationflags=OHNE_FENSTER)
        except OSError as e:
            r = subprocess.CompletedProcess([], 1, "", str(e))
        if r.returncode != 0:
            log(f"Hintergrundaufgabe nicht gestartet, fehlgeschlagen: {ursache(r)}")
            try:
                uebergabe.unlink(missing_ok=True)
            except OSError:
                pass
        # Wait for the real outcome: "handed over" alone hid for days that the background run never got anywhere. The card
        # allows 10 minutes for a check and 35 for an installation.
        fertig = ergebnis_abwarten(kennung, 120 if args.ohne_installation else 30 * 60) if r.returncode == 0 else None
        if fertig:  # the background run has just fetched into this same repo
            lokal, kurz, online = {"meldungen": fertig.get("meldungen", [])}, fertig.get("kurz", "uebergeben"), fertig.get("online", True)
        elif r.returncode == 0:
            lokal, kurz = {"meldungen": [f"an die Hintergrundaufgabe übergeben, noch kein Ergebnis (Protokoll: {zustand_ordner() / 'verlauf.log'})"]}, "uebergeben"
        else:
            lokal, kurz = {"meldungen": ["Hintergrundaufgabe fehlt, bitte einrichten"]}, "uebergeben"
        if not fertig:
            log(f"Übergabe an die Hintergrundaufgabe ohne Ergebnis: {lokal['meldungen'][0]}")
            online = holen(schnell=True)
        alle, buch = commits(), buch_lesen()
        ausgeben(status(buch, alle, lokal, online), args.json, kurz)
        return 0 if kurz != "fehlgeschlagen" else 1
    sperre = lauf_sperre()
    if sperre is None:
        # Ein anderer Lauf (meist der Hintergrund) arbeitet gerade: den Stand trotzdem zeigen, statt die Karte rot zu färben.
        online = holen(schnell=True)
        ausgeben(status(buch_lesen(), commits(), {"meldungen": ["ein anderer Lauf der Verteilung arbeitet gerade (etwa ein Bau), Ergebnis folgt"]}, online),
                 args.json, "laeuft_schon")
        return 0
    return auto_lauf(args, ziel, sperre)


OFFLINE = "offline: letzter bekannter Stand, wird nachgeholt"


def nichts_zu_tun(args, ziel: str) -> bool:
    """Read-only look before an elevated check hands over: with nothing to book, start or correct it shows the state right away (saves
    the task run and the wait for it). In doubt (any error) it hands over as before."""
    try:
        online = holen(schnell=True)
        alle, buch = commits(), buch_lesen()
        meldungen = [OFFLINE]
        if online:
            b = bedarf(plattform_von(ziel), buch, alle, getattr(args, "manuell", False))
            if b["verbuchen"] or b["blockieren"] or b["starten"] or stand_abweichung(ziel, buch):
                return False
            meldungen = b["meldungen"]
        daten = status(buch, alle, {"meldungen": meldungen}, online)
    except Exception as e:  # noqa: BLE001 – the hand-over still does the work
        log(f"Bedarfsprüfung fehlgeschlagen, übergebe an die Hintergrundaufgabe: {type(e).__name__}: {e}")
        return False
    ausgeben(daten, args.json, "geprueft")
    return True


def auto_lauf(args, ziel: str, sperre: Path, kennungen: list[str] | None = None) -> int:
    """One run under the held run lock; releases it. `kennungen`: the hand-overs a background run serves; its outcome
    goes to the log and to the waiting caller (it has no console)."""
    global BEGINN
    BEGINN = time.monotonic()
    try:
        online = holen(schnell=True)
        vorspul = vorspulen()
        alle, buch = commits(), buch_lesen()
        lokal = {"meldungen": [] if online else [OFFLINE]}
        if vorspul:
            lokal["meldungen"].append(f"Repo nicht vorgespult: {vorspul}")
        if online:
            lokal["meldungen"] += portierung(plattform_von(ziel), ziel, buch, alle, darf_starten=not args.ohne_sitzung,
                                             sofort=getattr(args, "manuell", False))
            buch = buch_lesen()
        kurz = "geprueft"
        if not args.ohne_installation:
            inst = installieren(ziel, buch, alle, vorspul) if online or SIM else {"ergebnis": "wartet", "grund": "offline"}
            lokal["installation"] = inst
            lokal["meldungen"].append(f"Installation hier: {inst['ergebnis']} – {inst['grund']}")
            kurz = inst["ergebnis"]
            buch = buch_lesen()
        if online and (eintrag := stand_abweichung(ziel, buch)):
            ok, grund = buch_schreiben({f"installiert/{ziel}.json": eintrag}, f"Jarvis-Verteilung: {ziel} Stand {eintrag['version']} abgeglichen")
            if ok:
                buch = buch_lesen()
            else:
                log(f"Stand abgleichen fehlgeschlagen: {grund}")
        if kennungen is not None:
            log(f"Hintergrundlauf {kurz}: " + " | ".join(lokal["meldungen"]))
            ergebnis_schreiben(kennungen, kurz, lokal["meldungen"], online)
        ausgeben(status(buch, alle, lokal, online), args.json, kurz)
        return 0 if kurz != "fehlgeschlagen" else 1
    finally:
        sperre.unlink(missing_ok=True)


def befehl_status(args) -> int:
    online = None if args.ohne_holen else holen(schnell=True)
    ausgeben(status(buch_lesen(), commits(), {"meldungen": [OFFLINE]} if online is False else None, online), args.json, "status")
    return 0


def befehl_melden(args) -> int:
    holen()
    plattform = args.plattform
    alle = commits()
    shas = [s.strip() for s in args.quelle.replace(";", ",").split(",") if s.strip()]
    ergebnis = args.ergebnis
    grund = args.grund or ""
    if ergebnis == "freigegeben":
        if args.review != "ok" or args.tests != "ok":
            ergebnis = "blockiert"
            grund = (grund + "; " if grund else "") + f"Freigabe verweigert: Review {args.review or 'fehlt'}, Tests {args.tests or 'fehlen'}"
        else:
            portiert = {s for c in alle for s in c["portiert"]
                        if any(f.startswith(K["plattformen"][plattform]["ordner"]) for f in c["dateien"])}
            fehlt = [s for s in shas if (c := sha_aufloesen(s, alle)) is None or c["sha"][:12] not in portiert]
            if fehlt:
                print(f"Kein Portierungs-Commit mit '{TRAILER} {fehlt[0][:12]}' für {plattform} auf origin/main. Erst committen und pushen.")
                print("JARVIS_VERTEILUNG_STATUS=fehler")
                return 2
    aend = {}
    for s in shas:
        c = sha_aufloesen(s, alle)
        if c is None:
            print(f"Commit {s} ist nicht seit der Basis auf origin/main.")
            print("JARVIS_VERTEILUNG_STATUS=fehler")
            return 2
        aend[schluessel(plattform, c["sha"])] = {"quelle": c["sha"], "plattform": plattform, "titel": c["titel"],
                                                 "quellen": sorted(quellplattformen(c["dateien"])), "status": ergebnis,
                                                 "grund": grund, "review": args.review or "", "tests": args.tests or "",
                                                 "host": host(), "zeit": jetzt()}

    def darf(stand: dict) -> tuple[bool, str]:
        for k in [] if args.trotzdem else aend:
            e = stand.get(k) or {}
            if e.get("status") == "in_arbeit" and not ohne_meldung(e) and e.get("ziel", eigenes_ziel()) != eigenes_ziel():
                return False, f"abgelehnt: {e.get('quelle', '')[:12]} prüft gerade eine Sitzung auf {e.get('host')} (bewusst überschreiben: --trotzdem)"
            if e.get("status") == "freigegeben" and ergebnis != "freigegeben":
                return False, f"abgelehnt: {e.get('quelle', '')[:12]} ist schon freigegeben von {e.get('host')} (bewusst zurücknehmen: --trotzdem)"
        return True, ""

    ok, info = buch_schreiben(aend, f"Jarvis-Verteilung: {plattform} {ANZEIGE.get(ergebnis, ergebnis)} ({', '.join(s[:8] for s in shas)})", darf)
    if not ok:
        log(f"Meldung {plattform} {ergebnis} fehlgeschlagen: {info}")
    print(f"{ergebnis if ok else 'nicht gespeichert'}: {', '.join(s[:12] for s in shas)} – {info}")
    print("JARVIS_VERTEILUNG_STATUS=" + (ergebnis if ok else "fehler"))
    return 0 if ok else 1


def befehl_zuruecksetzen(args) -> int:
    holen()
    buch = buch_lesen()
    shas = [s.strip() for s in args.quelle.split(",") if s.strip()]
    aend = {k: None for k in buch if k.startswith(args.plattform + "/") and any(k.endswith(f"/{s[:12]}.json") for s in shas)}
    ok, info = buch_schreiben(aend, f"Jarvis-Verteilung: {args.plattform} zurückgesetzt") if aend else (False, "nichts gefunden")
    print(info)
    print("JARVIS_VERTEILUNG_STATUS=" + ("zurueckgesetzt" if ok else "fehler"))
    return 0 if ok else 1


def aufgabe_passt(exe: str, skript: str) -> bool:
    """Is the task already exactly as `einrichten` would register it, and the old logon trigger gone? Costs 20 ms instead of two PowerShell starts."""
    def abfrage(name: str) -> subprocess.CompletedProcess:
        return subprocess.run(["schtasks", "/Query", "/TN", name, "/XML"], capture_output=True, text=True, encoding="oem", errors="replace",
                              creationflags=OHNE_FENSTER, timeout=20)
    try:
        r = abfrage("JarvisVerteilung")
        if r.returncode != 0 or abfrage("JarvisVerteilung-Anmeldung").returncode == 0:
            return False
    except (OSError, subprocess.TimeoutExpired):
        return False
    xml = html.unescape(r.stdout).lower()
    soll = (f"<command>{exe}</command>", f'<arguments>"{skript}" auto</arguments>', "<priority>4</priority>", "<multipleinstancespolicy>queue<",
            "<executiontimelimit>pt3h<", "<disallowstartifonbatteries>false<", "<stopifgoingonbatteries>false<", "<logontype>interactivetoken<")
    return (all(s.lower() in xml for s in soll) and re.search(r"<triggers\s*/>|<triggers>\s*</triggers>", xml) is not None
            and "highestavailable" not in xml and "<enabled>false<" not in xml)


def befehl_einrichten(args) -> int:
    """Frank's rule: the distribution runs only when the update center is opened, never on its own at logon or on a timer.
    Windows keeps one task WITHOUT a trigger (an elevated update center hands its run over to it, so sessions and Jarvis do
    not run elevated) and removes the old 30-minute and logon triggers; the Mac removes its LaunchAgent."""
    skript = str(Path(__file__).resolve())
    if IST_WINDOWS:
        py = Path(sys.executable)
        pyw = py.with_name("pythonw.exe")
        exe = str(pyw if pyw.exists() else py)
        if aufgabe_passt(exe, skript):
            print("Aufgabe JarvisVerteilung: unverändert\nJARVIS_VERTEILUNG_STATUS=eingerichtet")
            return 0
        q = lambda s: "'" + s.replace("'", "''") + "'"
        utf8 = "[Console]::OutputEncoding=[Text.Encoding]::UTF8;"
        try:
            r = pwsh(
                utf8 + f"$a=New-ScheduledTaskAction -Execute {q(exe)} -Argument {q(chr(34) + skript + chr(34) + ' auto')};"
                # Priority 4 (normal): the default 7 runs below normal with low I/O priority; on battery git then stood still for
                # minutes, ran into its time limits and Jarvis was neither installed nor a porting session started (24.12.2026).
                # Queue: a hand-over while the task still runs starts it again afterwards (IgnoreNew dropped it).
                "$s=New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit (New-TimeSpan -Hours 3) -MultipleInstances Queue -Priority 4;"
                "$p=New-ScheduledTaskPrincipal -UserId \"$env:USERDOMAIN\\$env:USERNAME\" -LogonType Interactive -RunLevel Limited;"
                "Register-ScheduledTask -TaskName JarvisVerteilung -Action $a -Settings $s -Principal $p -Force -ErrorAction Stop | Out-Null", zeit=120)
            print("Aufgabe JarvisVerteilung: ohne Auslöser (nur Übergabe aus der Update-Zentrale)" if r.returncode == 0
                  else "Aufgabe JarvisVerteilung nicht geändert: " + (r.stderr or r.stdout).strip()[:300])
            a = pwsh(utf8 + "$t=Get-ScheduledTask -TaskName JarvisVerteilung-Anmeldung -ErrorAction SilentlyContinue;"
                     "if(-not $t){'keiner'}else{Unregister-ScheduledTask -TaskName JarvisVerteilung-Anmeldung -Confirm:$false -ErrorAction Stop;'entfernt'}",
                     zeit=120)
            print("Anmelde-Auslöser: " + ((a.stdout or "").strip() if a.returncode == 0
                                          else "nicht entfernt: " + (a.stderr or a.stdout).strip()[:300]))
        except subprocess.TimeoutExpired:
            log("Einrichten fehlgeschlagen: Aufgabenplanung antwortet nicht")
            print("JARVIS_VERTEILUNG_STATUS=fehler Aufgabenplanung antwortet nicht")
            return 1
        ok = r.returncode == 0 and a.returncode == 0
        print("JARVIS_VERTEILUNG_STATUS=" + ("eingerichtet" if ok else "fehler"))
        return 0 if ok else 1
    if sys.platform == "darwin":
        name = "de.frank.jarvis-verteilung"
        plist = Path.home() / f"Library/LaunchAgents/{name}.plist"
        if plist.exists():
            subprocess.run(["launchctl", "bootout", f"gui/{os.getuid()}", str(plist)], capture_output=True)
            plist.unlink(missing_ok=True)
            print("Hintergrundlauf (LaunchAgent) entfernt: Verteilung läuft nur noch mit der Update-Zentrale")
        print("JARVIS_VERTEILUNG_STATUS=eingerichtet")
        return 0
    print("JARVIS_VERTEILUNG_STATUS=fehler Plattform")
    return 2


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    sub = ap.add_subparsers(dest="befehl", required=True)
    a = sub.add_parser("auto")
    a.add_argument("--json", action="store_true")
    a.add_argument("--ohne-installation", action="store_true")
    a.add_argument("--ohne-sitzung", action="store_true")
    a.add_argument("--jetzt", action="store_true", help="bewusster Start (Hand); sonst nur nach Übergabe der Update-Zentrale")
    a.add_argument("--manuell", action="store_true", help="Portierungssitzung sofort statt im 7-Tage-Rhythmus")
    p = sub.add_parser("pruefen")
    p.add_argument("--json", action="store_true")
    p.add_argument("--manuell", action="store_true", help="bewusster Start: Portierungssitzung sofort statt im 7-Tage-Rhythmus")
    i = sub.add_parser("installieren")
    i.add_argument("--json", action="store_true")
    s = sub.add_parser("status")
    s.add_argument("--json", action="store_true")
    s.add_argument("--ohne-holen", action="store_true")
    m = sub.add_parser("melden")
    m.add_argument("--plattform", required=True, choices=sorted(K["plattformen"]))
    m.add_argument("--quelle", required=True)
    m.add_argument("--ergebnis", required=True, choices=["freigegeben", "uebersprungen", "blockiert"])
    m.add_argument("--grund", default="")
    m.add_argument("--review", choices=["ok", "fehler"])
    m.add_argument("--tests", choices=["ok", "fehler"])
    m.add_argument("--trotzdem", action="store_true", help="auch über die laufende Sitzung eines anderen Rechners oder eine Freigabe hinweg")
    z = sub.add_parser("zuruecksetzen")
    z.add_argument("--plattform", required=True, choices=sorted(K["plattformen"]))
    z.add_argument("--quelle", required=True)
    sub.add_parser("einrichten")
    args = ap.parse_args()
    if args.befehl == "pruefen":
        args.ohne_installation, args.ohne_sitzung = True, False
        return befehl_auto(args)
    if args.befehl == "installieren":
        args.ohne_installation, args.ohne_sitzung = False, True
        return befehl_auto(args)
    return {"auto": befehl_auto, "status": befehl_status, "melden": befehl_melden,
            "zuruecksetzen": befehl_zuruecksetzen, "einrichten": befehl_einrichten}[args.befehl](args)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as fehler:  # noqa: BLE001 – die Karte braucht immer eine Statuszeile
        log(f"Abbruch ({' '.join(sys.argv[1:])}): {type(fehler).__name__}: {fehler}")  # the background task has no console
        print(f"Fehler: {fehler}")
        print("JARVIS_VERTEILUNG_STATUS=fehler")
        sys.exit(1)
