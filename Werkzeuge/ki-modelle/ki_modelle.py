#!/usr/bin/env python3
"""KI-Modell-Updater: hält Franks bezahlte KI-Modelle (OpenAI, Google Gemini, Anthropic, Moonshot Kimi) überall aktuell.

Gemeinsame Logik für beide Update-Zentralen (Windows: UpdateZentrale, Mac: UpdaterZentrale-macOS), Karte „KI-Modelle“.

1. Eingebaut ist, was sichtbar in `OpenLauncher/models.json` (Models[]) auf origin/main steht (Gruppen laut
   konfig.json). Das ist für alle Rechner derselbe Stand.
2. Verfügbar ist, was models.dev (gleiche Anbieter-Kennungen wie models.json) und OpenRouter listen. Jeder Slug wird
   einer Familie zugeordnet (Astra, Sol, Opus, Kimi-Pro, Helium …). Eine höhere Version einer eingebauten Familie ersetzt
   nur deren höchste eingebaute Version (den direkten Vorgänger). Ein neu erschienenes Modell mit neuem Namen, auch ohne
   Versionsnummer (gemini-helium), wird zusätzlich eingebaut (nichts entfernt), wenn models.dev es unter dem Anbieter
   frisch führt und models.json die Familie noch nicht kennt; sonst bleibt es ein Hinweis.
3. `starten` beansprucht ALLE offenen neuen Modelle als ein Paket atomar per Push ins Buch `daten/` (abgelehnter Push =
   ein anderer Rechner war schneller; solange irgendwo eine Sitzung läuft, startet keine zweite). Die Zentrale startet
   damit genau eine OpenLauncher-Sitzung (neuestes Opus aus models.json, Profil minimal, Schnellmodus, Effort high).
4. Die Sitzung bestätigt ihren Start (`melden --ergebnis angefangen`; ohne Bestätigung verfällt der Anspruch nach
   45 Minuten) und meldet am Ende `erledigt` – erst nachdem `reste` keine vergessene Fundstelle des alten Modells mehr
   zeigt. Stirbt sie vorher, bekommt der nächste Versuch einen Fortsetzungsauftrag mit genau diesen Resten.

Befehle: pruefen, starten, status, fingerabdruck, reste, melden, freigeben, zuruecksetzen. JSON für die Karten in die
Datei aus KI_MODELLE_JSON (oder mit --json auf stdout); die letzte Zeile KI_MODELLE_STATUS=… fasst zusammen.
Testschalter: KI_MODELLE_SIM=<ordner> (Buch als Dateien dort, kein git), KI_MODELLE_KATALOG=<json> (Katalog statt Netz),
KI_MODELLE_MODELS=<models.json> (statt origin/main), KI_MODELLE_ANDROID=0/1. Läuft mit Python 3.9 (/usr/bin/python3 am Mac).
"""
from __future__ import annotations

import argparse
import datetime as dt
import gzip
import hashlib
import json
import os
import re
import socket
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from pathlib import Path

HIER = Path(__file__).resolve().parent
REPO = Path(os.environ.get("KI_MODELLE_REPO") or HIER.parent.parent).resolve()
DATEN = "Werkzeuge/ki-modelle/daten"
MODELS_JSON = "OpenLauncher/models.json"
LAYOUT_JSON = "OpenLauncher/model-layout.json"
PROFILE = "OpenLauncher/Profiles/"
SIM = os.environ.get("KI_MODELLE_SIM") or ""
IST_WINDOWS = os.name == "nt"
OHNE_FENSTER = 0x08000000 if IST_WINDOWS else 0
QUELLE_MODELS_DEV = "https://models.dev/api.json"
QUELLE_OPENROUTER = "https://openrouter.ai/api/v1/models"
SKRIPT = "Werkzeuge/ki-modelle/ki_modelle.py"
CACHE_MINUTEN = 10
UNBESTAETIGT_MINUTEN = 45
# Die Karte beendet `starten` nach 540 s. Eine Runde im Buch dauert höchstens 180 s (Holen, Push, Nachsehen): Nach 330 s Laufzeit
# beginnt keine mehr, sonst stünde ein angekommener Anspruch ohne Sitzung im Buch.
BEGINN = time.monotonic()
LETZTE_RUNDE_SEKUNDEN = 330
LANGSAM_SEKUNDEN = 5
VERLAUF_HOECHSTENS = 1_000_000

K = json.loads((HIER / "konfig.json").read_text(encoding="utf-8"))


def jetzt() -> str:
    return dt.datetime.now().astimezone().isoformat(timespec="seconds")


def alter_stunden(iso) -> float:
    if not iso:
        return 1e9
    try:
        zeit = dt.datetime.fromisoformat(str(iso).strip().replace("Z", "+00:00"))
        if zeit.tzinfo is None:
            zeit = zeit.astimezone()
        return (dt.datetime.now().astimezone() - zeit).total_seconds() / 3600
    except ValueError:
        return 1e9


_HOST = ""


def host() -> str:
    """Stabiler Rechnername. macOS ohne gesetzten HostName meldet über gethostname(), was Router oder DHCP vergeben
    („Mac.lan“, in einem anderen Netz „MacBook-Air-von-Frank.local“). Wechselte der Name zwischen `starten` und `melden`,
    hielte `melden` den eigenen Anspruch für fremd und ließe ihn bis zum Verfall als „läuft“ stehen; das sperrte auch die
    anderen Sitzungs-Karten. Am Mac deshalb der feste LocalHostName, wie beim Portierer."""
    global _HOST
    if os.environ.get("KI_MODELLE_HOST"):
        return os.environ["KI_MODELLE_HOST"]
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
    return name == host() or (not os.environ.get("KI_MODELLE_HOST") and name == socket.gethostname())


def zustand_ordner() -> Path:
    if SIM:
        p = Path(SIM) / "zustand"
    elif IST_WINDOWS:
        p = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "KiModelle"
    else:
        p = Path.home() / "Library/Application Support/KiModelle"
    p.mkdir(parents=True, exist_ok=True)
    return p


def log(text: str) -> None:
    """Eine Zeile je Ereignis (der Optimierer liest verlauf.log zeilenweise); über 1 MB fällt die ältere Hälfte weg."""
    zeile = f"{jetzt()} [{host()}] {' '.join(str(text).split())}"
    print(zeile, file=sys.stderr)
    try:
        datei = zustand_ordner() / "verlauf.log"
        if datei.exists() and datei.stat().st_size > VERLAUF_HOECHSTENS:
            roh = datei.read_bytes()
            datei.write_bytes(roh[roh.find(b"\n", len(roh) // 2) + 1:])
        with open(datei, "a", encoding="utf-8") as f:
            f.write(zeile + "\n")
    except OSError:
        pass


@contextmanager
def schritt(name: str):
    """Hält fest, welcher Schritt eine Prüfung aufhält. „nicht“ steht im Text, weil auswerten.py nach solchen Wörtern sucht."""
    beginn = time.monotonic()
    try:
        yield
    finally:
        dauer = time.monotonic() - beginn
        if dauer > LANGSAM_SEKUNDEN:
            log(f"Langsam (nicht unter {LANGSAM_SEKUNDEN} s): {name} {dauer:.1f} s")


def ursache(e: BaseException) -> str:
    """Art und Text einer Ausnahme, bei HTTP-Fehlern mit Code."""
    return f"HTTP {e.code} {e.reason}" if isinstance(e, urllib.error.HTTPError) else f"{type(e).__name__}: {e}"


# ---------------------------------------------------------------- Slugs, Familien, Versionen

def bereinigen(slug: str) -> str | None:
    """Slug ohne Anbieter-Präfix, Kontext-Zusatz [1m], :batch und Datumsanhang; None für Aliasse (~…)."""
    s = slug.strip().lower()
    if not s or s.startswith("~"):
        return None
    s = s.split(":", 1)[0]
    s = re.sub(r"\[[^\]]*\]$", "", s)
    if "/" in s:
        s = s.split("/", 1)[1]
    s = re.sub(r"-(?:20\d{6}|20\d{2}-\d{2}-\d{2})$", "", s)
    # Googles Snapshot-Anhang (gemini-helium-001) ist dasselbe Modell, keine neue Version.
    s = re.sub(r"-0\d\d$", "", s)
    return s


def vtupel(version: str) -> tuple:
    """Zahlentupel ohne Null-Anhang: 6 und 6.0 sind gleich, 5.10 ist größer als 5.9."""
    t = [int(x) for x in re.split(r"[.-]", version) if x.isdigit()]
    while len(t) > 1 and t[-1] == 0:
        t.pop()
    return tuple(t)


def vtext(t: tuple) -> str:
    return ".".join(str(x) for x in t)


def anbieter(aid: str) -> dict:
    for a in K["anbieter"]:
        if a["id"] == aid:
            return a
    raise KeyError(aid)


def einordnen(a: dict, slug: str):
    """(familie, versionstupel) oder None, wenn der Slug zu keiner beobachteten Familie passt. Das Muster ist voll
    verankert: eine Variante mit Zusatz (-pro, -lite, -healthcare …) ist nie dieselbe Familie."""
    s = bereinigen(slug)
    if s is None:
        return None
    teile = set(re.split(r"[-.]", s))
    if teile & set(K["ausgeschlosseneWoerter"]):
        return None
    for muster in [a["muster"], *a.get("musterWeitere", [])]:
        m = re.match(muster, s)
        if m:
            break
    else:
        return None
    familie = m.group("familie") or ""
    if familie.strip("-") in [x.strip("-") for x in a.get("ausgeschlosseneFamilien", [])] + K["ausgeschlosseneWoerter"]:
        return None
    # Ohne Versionsnummer (Google benennt neue Modelle nur noch mit Namen, z. B. gemini-helium) zählt Version 0:
    # eine spätere Nummer derselben Familie (gemini-helium-2) ist dann eine höhere Version und ersetzt sie wie gewohnt.
    roh = m.groupdict().get("version")
    v = vtupel(roh) if roh else (0,)
    return (familie, v) if v else None


def ist_ohne_nummer(v: tuple) -> bool:
    return tuple(v) == (0,)


def modell_name(a: dict, familie: str, v: tuple) -> str:
    """Anzeigename aus Familie und Version, selbst gebildet (nie Katalogtext); ohne Nummer nur der Name."""
    return familien_name(a, familie) if ist_ohne_nummer(v) else f"{familien_name(a, familie)} {vtext(v)}"


def familien_name(a: dict, familie: str) -> str:
    f = familie.strip("-").replace("-", " ").title() or "Basis"
    praefix = {"anthropic": "Claude", "openai": "GPT", "google": "Gemini", "kimi": "Kimi"}.get(a["id"], a["name"])
    return f"{praefix} {f}"


# ---------------------------------------------------------------- git

def git(*args: str, eingabe: str | None = None, env: dict | None = None, pruefen: bool = True, zeit: int = 120) -> str:
    umgebung = dict(os.environ)
    umgebung["GIT_TERMINAL_PROMPT"] = "0"
    if env:
        umgebung.update(env)
    r = subprocess.run(["git", "-C", str(REPO), *args], input=eingabe.encode("utf-8") if eingabe is not None else None,
                       capture_output=True, env=umgebung, timeout=zeit, creationflags=OHNE_FENSTER)
    aus = r.stdout.decode("utf-8", "replace")
    if pruefen and r.returncode != 0:
        raise RuntimeError(f"git {' '.join(args[:3])}: {(r.stderr.decode('utf-8', 'replace') or aus).strip()[:400]}")
    return aus


def git_inhalte(namen: list[str]) -> dict:
    """{name: Text} für viele „ref:pfad“ in einem einzigen git-Prozess; was es nicht gibt, fehlt im Ergebnis."""
    if not namen:
        return {}
    r = subprocess.run(["git", "-C", str(REPO), "cat-file", "--batch"], input=("\n".join(namen) + "\n").encode("utf-8"),
                       capture_output=True, timeout=120, creationflags=OHNE_FENSTER)
    if r.returncode != 0:
        raise RuntimeError(f"git cat-file: {r.stderr.decode('utf-8', 'replace').strip()[:400]}")
    ergebnis, pos = {}, 0
    for n in namen:
        ende = r.stdout.index(b"\n", pos)
        kopf = r.stdout[pos:ende].decode("utf-8", "replace")
        pos = ende + 1
        m = re.search(r" blob (\d+)$", kopf)
        if m:
            ergebnis[n] = r.stdout[pos:pos + int(m.group(1))].decode("utf-8", "replace")
            pos += int(m.group(1)) + 1
        elif not kopf.endswith((" missing", " ambiguous")):
            raise RuntimeError(f"git cat-file: unerwartete Antwort {kopf[:200]}")
    return ergebnis


def holen() -> bool:
    if SIM:
        return True
    with schritt("git fetch"):
        return _holen()


def _holen() -> bool:
    for runde in range(3):
        beginn = time.monotonic()
        try:
            git("fetch", "--quiet", "origin", "main", zeit=60)
            return True
        except Exception as e:  # offline: mit dem letzten bekannten Stand weiter
            # Parallele Karten holen gleichzeitig: eine Ref-Sperre ist kein „offline“, nach kurzer Pause erneut versuchen.
            if runde < 2 and "lock" in str(e).lower():
                time.sleep(2 + 2 * runde)
                continue
            log(f"fetch fehlgeschlagen nach {time.monotonic() - beginn:.1f} s: {ursache(e)}")
            return False
    return False


# ---------------------------------------------------------------- Eingebaute Modelle (OpenLauncher/models.json)

def models_json_lesen() -> tuple[list, str]:
    """Die Modellgruppen und woher sie stammen. origin/main zuerst: alle Rechner sehen denselben Stand."""
    ersatz = os.environ.get("KI_MODELLE_MODELS")
    if ersatz:
        return json.loads(Path(ersatz).read_text(encoding="utf-8")), ersatz
    try:
        return json.loads(git("show", f"origin/main:{MODELS_JSON}")), f"origin/main:{MODELS_JSON}"
    except Exception as e:
        log(f"models.json von origin/main nicht lesbar ({e}), nehme den Arbeitsbaum")
        return json.loads((REPO / MODELS_JSON).read_text(encoding="utf-8")), str(REPO / MODELS_JSON)


def eingebaut(gruppen: list) -> dict:
    """{(anbieter, familie): {"version", "slugs", "anzeige" (nur die höchste Version = der direkte Vorgänger),
    "aeltere" (sichtbare ältere Versionen derselben Familie: bleiben)}}."""
    roh: dict = {}
    for a in K["anbieter"]:
        for g in gruppen:
            if g.get("ProviderId") != a["gruppe"]:
                continue
            for m in g.get("Models", []):
                if m.get("IsHidden"):
                    continue
                e = einordnen(a, m.get("Slug", ""))
                if e:
                    roh.setdefault((a["id"], e[0]), []).append((e[1], m["Slug"], m.get("DisplayName") or m["Slug"]))
    ergebnis = {}
    for k, liste in roh.items():
        hoechste = max(v for v, _, _ in liste)
        ergebnis[k] = {"version": hoechste,
                       "slugs": [s for v, s, _ in liste if v == hoechste],
                       "anzeige": [n for v, _, n in liste if v == hoechste],
                       "aeltere": [s for v, s, _ in liste if v != hoechste]}
    return ergebnis


def sitzungs_modell(gruppen: list) -> str:
    """Das neueste sichtbare Opus der Anthropic-Gruppe, so wie es im OpenLauncher steht (mit [1m])."""
    a = anbieter("anthropic")
    beste = None
    for g in gruppen:
        if g.get("ProviderId") != a["gruppe"]:
            continue
        for m in g.get("Models", []):
            e = einordnen(a, m.get("Slug", ""))
            if m.get("IsHidden") or not e or e[0] != "opus":
                continue
            if beste is None or e[1] > beste[0]:
                beste = (e[1], m["Slug"])
    return beste[1] if beste else K["launcher"]["ersatzModell"]


# ---------------------------------------------------------------- Verfügbare Modelle (models.dev, OpenRouter)

def abrufen(url: str, etag: str = "") -> tuple:
    """(Daten, ETag) einer Quelle; Daten None = unverändert seit etag (HTTP 304). gzip: models.dev 0,8 statt 7,5 MB."""
    kopf = {"User-Agent": "ki-modelle-updater/1.0", "Accept": "application/json", "Accept-Encoding": "gzip"}
    if etag:
        kopf["If-None-Match"] = etag
    beginn = time.monotonic()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=kopf), timeout=45) as r:
            roh = r.read()
            if (r.headers.get("Content-Encoding") or "").lower() == "gzip":
                roh = gzip.decompress(roh)
            return json.loads(roh.decode("utf-8")), r.headers.get("ETag") or ""
    except Exception as e:
        if etag and isinstance(e, urllib.error.HTTPError) and e.code == 304:
            return None, etag
        grund = f"{ursache(e)} nach {time.monotonic() - beginn:.1f} s"
        # Mac-Systempython mit alter SSL-Kette, IPv6 ohne Route: curl über IPv4 als Rückfall.
        try:
            r = subprocess.run(["curl", "-4", "-fsSL", "--max-time", "45", "-A", kopf["User-Agent"], url], capture_output=True,
                               timeout=60, creationflags=OHNE_FENSTER)
            if r.returncode == 0:
                daten = json.loads(r.stdout.decode("utf-8"))
                log(f"Abruf {url} fehlgeschlagen ({grund}), über curl gelungen")
                return daten, ""
            grund += f"; curl {r.returncode}: {r.stderr.decode('utf-8', 'replace').strip()[:200]}"
        except Exception as e2:
            grund += f"; curl {ursache(e2)}"
        log(f"Abruf fehlgeschlagen {url}: {grund}")
        raise RuntimeError(f"{url}: {ursache(e)}")


def auszug_models_dev(md: dict) -> dict:
    """Nur die beobachteten Anbieter, ungefiltert: Datum und Status prüft katalog() bei jedem Lauf neu, sonst bliebe ein
    für morgen angekündigtes Modell hinter einem 304 verborgen."""
    aus = {s: [[m.get("id") or mid, m.get("name") or mid, str(m.get("release_date") or ""), str(m.get("status") or "").lower()]
               for mid, m in ((md.get(s) or {}).get("models") or {}).items()] for a in K["anbieter"] for s in a["modelsDev"]}
    if not any(aus.values()):
        raise RuntimeError("Antwort ohne die beobachteten Anbieter")
    return aus


def auszug_openrouter(orr: dict) -> list:
    aus = [[str(m.get("id") or ""), str(m.get("name") or m.get("id") or "")] for m in orr.get("data") or []
           if str(m.get("id") or "").startswith(tuple(a["openRouter"] for a in K["anbieter"]))]
    if not aus:
        raise RuntimeError("Antwort ohne die beobachteten Anbieter")
    return aus


def quelle_laden(url: str, auszug, alt: dict) -> tuple:
    """(Cache-Eintrag, Problem). Fragt immer nach; nur wenn die Quelle ausfällt, gilt ein höchstens zehn Minuten alter
    Stand weiter (die Zentrale prüft nach einem Lauf mehrmals nach)."""
    with schritt(f"Abruf {url}"):
        try:
            daten, etag = abrufen(url, alt.get("etag") or "")
            return ({**alt, "zeit": time.time()} if daten is None else {"zeit": time.time(), "etag": etag, "daten": auszug(daten)}), ""
        except Exception as e:
            if not isinstance(e, RuntimeError) or url not in str(e):
                log(f"Antwort von {url} nicht brauchbar, Abruf fehlgeschlagen: {ursache(e)}")
            if alt and 0 <= time.time() - alt.get("zeit", 0) < CACHE_MINUTEN * 60:
                return alt, ""
            return {}, str(e)


def katalog() -> tuple[dict, list[str]]:
    """{anbieter-id: [{"id", "name", "quelle", "datum"}], "_abgekuendigt": ["anbieter:slug"]} und die Probleme je Quelle.
    Beide Quellen gleichzeitig; models.dev antwortet auf den gemerkten ETag mit 304, wenn sich nichts geändert hat."""
    ersatz = os.environ.get("KI_MODELLE_KATALOG")
    if ersatz:
        return json.loads(Path(ersatz).read_text(encoding="utf-8")), []
    cache = zustand_ordner() / "katalog-cache.json"
    stand = hashlib.sha256(json.dumps([2, K["anbieter"]], sort_keys=True).encode("utf-8")).hexdigest()[:16]
    try:
        gemerkt = json.loads(cache.read_text(encoding="utf-8"))
        gemerkt = gemerkt["quellen"] if gemerkt.get("stand") == stand else {}
    except (OSError, ValueError, KeyError, AttributeError):
        gemerkt = {}
    with ThreadPoolExecutor(max_workers=2) as pool:
        f_md = pool.submit(quelle_laden, QUELLE_MODELS_DEV, auszug_models_dev, gemerkt.get(QUELLE_MODELS_DEV) or {})
        f_or = pool.submit(quelle_laden, QUELLE_OPENROUTER, auszug_openrouter, gemerkt.get(QUELLE_OPENROUTER) or {})
        (md, md_problem), (orr, or_problem) = f_md.result(), f_or.result()
    probleme: list[str] = []
    eintraege: dict = {a["id"]: [] for a in K["anbieter"]}
    eintraege["_abgekuendigt"] = []
    heute = dt.date.today().isoformat()
    if md_problem:
        probleme.append(f"models.dev nicht erreichbar: {md_problem}")
    for a in K["anbieter"] if md else []:
        for schluessel in a["modelsDev"]:
            if not md["daten"].get(schluessel) and schluessel == a["gruppe"]:
                probleme.append(f"models.dev führt gerade keine Modelle für {schluessel}")
                log(f"Katalog fehlgeschlagen: {probleme[-1]}")
            for mid, name, datum, status in md["daten"].get(schluessel) or []:
                if status in ("deprecated", "retired"):
                    eintraege["_abgekuendigt"].append(f"{a['id']}:{bereinigen(mid)}")
                    continue
                if status in ("alpha", "beta") or (datum and datum[:10] > heute):
                    continue  # Vorabversion oder angekündigt, noch nicht erschienen
                eintraege[a["id"]].append({"id": mid, "name": name, "quelle": f"models.dev {schluessel}", "datum": datum})
    if or_problem:
        probleme.append(f"OpenRouter nicht erreichbar: {or_problem}")
    for mid, name in orr["daten"] if orr else []:
        for a in K["anbieter"]:
            if mid.startswith(a["openRouter"]):
                eintraege[a["id"]].append({"id": mid, "name": name.split(": ", 1)[-1], "quelle": "OpenRouter", "datum": ""})
    try:
        cache.write_text(json.dumps({"stand": stand, "quellen": {u: q for u, q in ((QUELLE_MODELS_DEV, md), (QUELLE_OPENROUTER, orr)) if q}},
                                    ensure_ascii=False), encoding="utf-8")
    except OSError as e:
        log(f"Katalog-Zwischenspeicher nicht geschrieben: {ursache(e)}")
    return eintraege, probleme


def verfuegbar(kat: dict) -> dict:
    """{(anbieter, familie): {"version": tupel, "kandidaten": [Einträge mit dieser Version]}}; nur die höchste Version."""
    ergebnis: dict = {}
    for a in K["anbieter"]:
        for m in kat.get(a["id"], []):
            e = einordnen(a, m["id"])
            if not e:
                continue
            familie, v = e
            f = ergebnis.get((a["id"], familie))
            if f is None or v > f["version"]:
                ergebnis[(a["id"], familie)] = {"version": v, "kandidaten": [m]}
            elif v == f["version"]:
                f["kandidaten"].append(m)
    return ergebnis


# ---------------------------------------------------------------- Abgleich

def schluessel(aid: str, familie: str, v: tuple) -> str:
    return f"{aid}__{familie.strip('-') or 'basis'}__{vtext(v)}.json"


def nativer_slug(a: dict, kandidaten: list) -> str:
    """Der Slug, wie der Anbieter ihn selbst nennt: models.dev mit der Gruppenkennung zuerst, sonst der erste Treffer."""
    for k in kandidaten:
        if k["quelle"] == f"models.dev {a['gruppe']}":
            return k["id"]
    for k in kandidaten:
        if k["quelle"].startswith("models.dev"):
            return k["id"]
    return bereinigen(kandidaten[0]["id"]) or kandidaten[0]["id"]


def sauber(text: str, laenge: int = 80) -> str:
    """Katalogtext (models.dev ist gemeinschaftsgepflegt) nur als Kennung: sichere Zeichen, kurz. Der Auftrag an die
    unbeaufsichtigte Sitzung enthält nie freien Katalogtext, sonst könnte ein Eintrag Anweisungen einschleusen."""
    return re.sub(r"[^A-Za-z0-9._:/\[\]~ -]", "", str(text))[:laenge].strip()


def versions_text(v: tuple) -> str:
    return "" if ist_ohne_nummer(v) else vtext(v)


def bekannte_familien(gruppen: list) -> set:
    """(anbieter, familie) aller Modelle, die models.json schon kennt: sichtbar, versteckt (Models[] mit IsHidden,
    HiddenModelSlugs) oder früher synchronisiert (KnownSyncedModelSlugs). Eine solche Familie baut der Updater nie von
    selbst als neue Familie ein: Frank hat sie bewusst ausgeblendet oder entfernt."""
    bekannt = set()
    for a in K["anbieter"]:
        for g in gruppen:
            if g.get("ProviderId") != a["gruppe"]:
                continue
            slugs = [m.get("Slug", "") for m in g.get("Models", [])] + list(g.get("HiddenModelSlugs") or []) \
                + list(g.get("KnownSyncedModelSlugs") or [])
            for s in slugs:
                e = einordnen(a, str(s))
                if e:
                    bekannt.add((a["id"], e[0]))
    return bekannt


def tage_alt(datum: str) -> int | None:
    try:
        return (dt.date.today() - dt.date.fromisoformat(str(datum)[:10])).days
    except ValueError:
        return None


def eigene_eintraege(a: dict, kandidaten: list) -> list:
    """Nur was models.dev unter dem Anbieter selbst führt (nicht OpenRouter-Weiterverkauf, nicht Vorschau-Zugänge)."""
    return [k for k in kandidaten if k.get("quelle") in {f"models.dev {x}" for x in a["modelsDev"]}]


def neue_familie_einbauen(a: dict, v: dict, hoechste: tuple) -> bool:
    """Kommt eine noch unbekannte Familie automatisch hinzu? Nur wenn der Anbieter sie selbst bei models.dev führt und
    sie frisch erschienen ist (höchstens neueFamilieTage alt); ohne Datum nur mit einer Hauptversion mindestens wie die
    höchste eingebaute. Ein Name ohne Nummer (gemini-helium) braucht immer ein frisches Datum."""
    eigene = eigene_eintraege(a, v["kandidaten"])
    if not eigene:
        return False
    alter = [x for x in (tage_alt(k.get("datum") or "") for k in eigene) if x is not None]
    if alter:
        return min(alter) <= K.get("neueFamilieTage", 60)
    return not ist_ohne_nummer(v["version"]) and bool(hoechste) and v["version"][:1] >= hoechste[:1]


def models_dev_fehlt(probleme: list[str]) -> bool:
    """Ohne models.dev bleiben neue Namen unerkannt: dann gilt nichts als aktuell."""
    return any(p.startswith("models.dev") for p in probleme)


def abgleich(gruppen: list, kat: dict, probleme: list[str]) -> dict:
    drin = eingebaut(gruppen)
    da = verfuegbar(kat)
    bekannt = bekannte_familien(gruppen)
    ohne_models_dev = models_dev_fehlt(probleme)
    neu, aktuell, unbekannt, hinweise = [], [], [], []
    for (aid, familie), f in sorted(drin.items()):
        a = anbieter(aid)
        eintrag = {"anbieter": aid, "anbieterName": a["name"], "familie": familie, "familienName": familien_name(a, familie),
                   "eingebaut": versions_text(f["version"]), "alteSlugs": f["slugs"], "alteNamen": f["anzeige"], "aeltere": f["aeltere"]}
        v = da.get((aid, familie))
        if v is None:
            # Kein Treffer in den Katalogen: nie als „aktuell“ werten, wenn der Katalog des Anbieters fehlt.
            (unbekannt if not kat.get(aid) else aktuell).append({**eintrag, "verfuegbar": None})
            if kat.get(aid) and not probleme and not any(f"{aid}:{bereinigen(s)}" in kat.get("_abgekuendigt", []) for s in f["slugs"]):
                hinweise.append(f"Eingebautes Modell {f['slugs'][0]} steht in keinem Katalog mehr (nur Hinweis).")
            continue
        if v["version"] > f["version"]:
            # Name und Belege selbst gebildet bzw. bereinigt, nie der freie Anzeigename aus dem Katalog.
            neu.append({**eintrag, "verfuegbar": versions_text(v["version"]), "neuerSlug": sauber(nativer_slug(a, v["kandidaten"])),
                        "neuerName": modell_name(a, familie, v["version"]),
                        "quellen": sorted({f"{sauber(k['quelle'])}: {sauber(k['id'])}" for k in v["kandidaten"]}),
                        "schluessel": schluessel(aid, familie, v["version"])})
        else:
            aktuell.append({**eintrag, "verfuegbar": versions_text(v["version"])})
    for (aid, familie), v in sorted(da.items()):
        if (aid, familie) in drin or (aid, familie) in bekannt:
            continue
        a = anbieter(aid)
        hoechste = max((f["version"] for (x, _), f in drin.items() if x == aid and not ist_ohne_nummer(f["version"])), default=())
        nach_namen = ist_ohne_nummer(v["version"]) or any(
            not re.match(a["muster"], bereinigen(k["id"]) or "") for k in v["kandidaten"])
        if any(x == aid for x, _ in drin) and neue_familie_einbauen(a, v, hoechste):
            # Neu erschienenes Modell mit neuem Namen (auch ohne Nummer): zusätzlich einbauen, nichts ersetzen.
            # Vorbild für die Fundstellen ist ein schon eingebautes Modell desselben Anbieters (aus models.json, kein Katalogtext).
            eigene = eigene_eintraege(a, v["kandidaten"])
            vorbild = next((f["slugs"][0] for (x, _), f in sorted(drin.items(), key=lambda i: i[1]["version"], reverse=True)
                            if x == aid and f["slugs"]), "")
            neu.append({"anbieter": aid, "anbieterName": a["name"], "familie": familie, "familienName": familien_name(a, familie),
                        "eingebaut": "", "alteSlugs": [], "alteNamen": [], "aeltere": [], "hinzufuegen": True, "vorbild": vorbild,
                        "verfuegbar": versions_text(v["version"]), "neuerSlug": sauber(nativer_slug(a, eigene)),
                        "neuerName": modell_name(a, familie, v["version"]),
                        "quellen": sorted({f"{sauber(k['quelle'])}: {sauber(k['id'])}" for k in v["kandidaten"]}),
                        "schluessel": schluessel(aid, familie, v["version"])})
        elif nach_namen or (hoechste and v["version"][:1] >= hoechste[:1]):
            hinweise.append(f"Neue Familie bei {a['name']}: {sauber(v['kandidaten'][0]['name'], 60)} "
                            f"({sauber(v['kandidaten'][0]['id'])}) – nicht eingebaut (nur Hinweis: "
                            + ("models.dev ist gerade nicht lesbar)." if ohne_models_dev else "der Anbieter führt sie bei models.dev nicht frisch)."))
    # Nie wieder still: frisch erschienene Modelle des Anbieters, deren Namensschema kein Muster kennt, stehen als Hinweis da.
    for a in K["anbieter"]:
        unbekannt_schema = sorted({sauber(bereinigen(m["id"]) or m["id"]) for m in eigene_eintraege(a, kat.get(a["id"], []))
                                   if einordnen(a, m["id"]) is None and (lambda x: x is not None and x <= K.get("neueFamilieTage", 60))(tage_alt(m.get("datum") or ""))
                                   and bereinigen(m["id"]) and not set(re.split(r"[-.]", bereinigen(m["id"]))) & set(K["ausgeschlosseneWoerter"])})
        if unbekannt_schema:
            hinweise.append(f"Neu bei {a['name']}, Namensschema unbekannt (nicht eingebaut, nur Hinweis): {', '.join(unbekannt_schema[:5])}.")
    abgekuendigt = set(kat.get("_abgekuendigt", []))
    for (aid, _), f in sorted(drin.items()):
        for s in f["slugs"]:
            if f"{aid}:{bereinigen(s)}" in abgekuendigt:
                hinweise.append(f"Eingebautes Modell {s} ist beim Anbieter abgekündigt – Nachfolger prüfen (nur Hinweis).")
    return {"neu": neu, "aktuell": aktuell, "unbekannt": unbekannt, "hinweise": hinweise, "probleme": probleme}


ABGESCHLOSSEN = ("erledigt", "spaeter", "fehler", "uebersprungen")


def fingerabdruck(gruppen: list, buch: dict | None = None) -> str:
    """Beleg, dass ein Lauf angekommen ist: die eingebauten Slugs plus jeder abgeschlossene Buch-Eintrag. So endet ein
    ausstehender Lauf auch, wenn die Sitzung „später“, „fehler“ oder „übersprungen“ meldet (models.json bleibt dann)."""
    slugs = sorted(s for f in eingebaut(gruppen).values() for s in f["slugs"] + f["aeltere"])
    stand = sorted(f"{k}={e.get('status')}" for k, e in (buch or {}).items() if e.get("status") in ABGESCHLOSSEN)
    return hashlib.sha256("\n".join(slugs + stand).encode("utf-8")).hexdigest()[:16]


# ---------------------------------------------------------------- Reste des alten Modells im Repo

AUSNAHMEN = (
    re.compile(r"(^|/)versionslog\.json$"), re.compile(r"^(bugs|best-practices)/"), re.compile(r"^Werkzeuge/(ki-modelle|jarvis-verteilung)/"),
    re.compile(r"^Werkzeuge/[^/]+/(daten|berichte)/"), re.compile(r"^(Lernen|ModellBenchmarks)/"),  # Verlauf, Lernnotizen, Messwerte
    re.compile(r"(^|/)(docs/audit|\.android-shield)/"),
    re.compile(r"^\.claude/"), re.compile(r"^OpenLauncher/Profiles/.*/(projects|memory)/"), re.compile(r"(^|/)CHANGELOG"), re.compile(r"(^|/)tests?/", re.I),
    re.compile(r"\.(png|jpg|ico|apk|zip|jar)$", re.I),
)


def suchmuster(slugs: list[str], namen: list[str]) -> list[str]:
    """Schreibweisen des alten Modells: Slug, mit Punkt statt Bindestrich (OpenRouter-Form von Claude), Anzeigename."""
    w = set()
    for s in slugs:
        b = bereinigen(s) or s
        w.add(b)
        w.add(re.sub(r"(\d)-(\d)", r"\1.\2", b))
    for n in namen:
        w.add(n)
    return sorted(x for x in w if len(x) >= 3)


FEHLGESCHLAGEN = "(Restsuche fehlgeschlagen)"
NICHT_EINGEBAUT = "(steht noch nicht sichtbar in OpenLauncher/models.json auf origin/main)"


def nachbarn(woerter: list[str]) -> list[str]:
    """Andere Modelle aus models.json, deren Name mit einem alten Wort beginnt (k3.1-pro-highspeed zu k3.1-pro,
    „Kimi K3.1 Pro HighSpeed“ zu „Kimi K3.1 Pro“): eigene Familien, die bleiben und nie als Rest zählen."""
    try:
        gruppen, _ = models_json_lesen()
    except Exception:
        return []
    alle = set()
    for g in gruppen:
        for m in g.get("Models", []):
            alle.update(suchmuster([m.get("Slug", "")], [m.get("DisplayName") or ""]))
    klein = {w.lower() for w in woerter}
    return sorted({a for a in alle if a.lower() not in klein and any(a.lower().startswith(w) for w in klein)}, key=len, reverse=True)


def beobachtete_slugs(pfad: str, inhalt: str) -> str:
    """Aus models.json und model-layout.json nur die sichtbaren Modelle der beobachteten Anbieter: Die übrigen Gruppen
    (OpenRouter …) füllt der Launcher aus deren Katalog, KnownSyncedModelSlugs und Ausgeblendetes behalten alte Slugs absichtlich."""
    gruppen = {a["gruppe"] for a in K["anbieter"]}
    try:
        daten = json.loads(inhalt.lstrip("\ufeff"))
        if pfad == MODELS_JSON:
            liste = [m for g in daten if g.get("ProviderId") in gruppen for m in g.get("Models", [])]
        else:
            ids = {g.get("Id") for g in models_json_lesen()[0] if g.get("ProviderId") in gruppen}
            liste = [m for i in ids for m in daten["Modelle"].get(i, []) if not m.get("Ausgeblendet")]
        return "\n".join(m.get("Slug", "") for m in liste)
    except Exception as e:
        log(f"{pfad} nicht auswertbar, ganze Datei zählt: {ursache(e)}")
        return inhalt


def dateien_mit(woerter: list[str], ref: str) -> dict | None:
    """{pfad: Inhalt} aller Dateien auf ref, die eines der Wörter enthalten (ohne AUSNAHMEN); None, wenn git scheitert."""
    args = ["git", "-C", str(REPO), "-c", "core.quotePath=false", "grep", "-l", "-i", "-F"]
    for w in woerter:
        args += ["-e", w]
    try:
        with schritt("Restsuche"):
            r = subprocess.run(args + [ref, "--", "."], capture_output=True, timeout=120, creationflags=OHNE_FENSTER)
            if r.returncode not in (0, 1):  # 1 = keine Treffer, alles andere ist ein Fehler (falscher ref, kaputtes Repo)
                raise RuntimeError(r.stderr.decode("utf-8", "replace").strip()[:200])
            pfade = [z.split(":", 1)[1] for z in r.stdout.decode("utf-8", "replace").splitlines() if ":" in z]
            pfade = [p for p in pfade if not any(a.search(p) for a in AUSNAHMEN)]
            inhalte = git_inhalte([f"{ref}:{p}" for p in pfade])
        return {p: inhalte.get(f"{ref}:{p}", "") for p in pfade}
    except Exception as e:
        log(f"Restsuche fehlgeschlagen: {ursache(e)}")
        return None


def reste(slugs: list[str], namen: list[str], ref: str = "origin/main", neu: list[str] | None = None) -> list[str]:
    """Dateien auf ref, die das alte Modell noch nennen (ohne Versionslogs, Almanache, Bücher, Berichte, Tests).
    Grenzen: „claude-opus-5“ trifft nicht „claude-opus-5-5“, „gpt-6.3-astra“ nicht „gpt-6.3-astra-pro“, und ein Treffer,
    an dessen Stelle ein längeres anderes Modell aus models.json steht (k3.1-pro-highspeed), zählt nicht.
    Mit neu (Schreibweisen des neuen Modells) fehlen Dateien, die auch dieses nennen: Umzugstabellen alt → neu.
    Scheitert git, steht FEHLGESCHLAGEN in der Liste – nie „sauber“."""
    if SIM:
        return []
    woerter = suchmuster(slugs, namen)
    if not woerter:
        return []
    # Skills und Regeln der Profile nennen Claude-Modelle ohne Firmennamen („Sonnet 5.5“); anderswo träfe das nur Kommentare.
    kurz = [n[len("Claude "):] for n in namen if n.startswith("Claude ")]
    dateien = dateien_mit(woerter + kurz, ref)
    if dateien is None:
        return [FEHLGESCHLAGEN]
    andere = nachbarn(woerter)
    treffer = []
    for pfad, inhalt in dateien.items():
        if pfad in (MODELS_JSON, LAYOUT_JSON):
            inhalt = beobachtete_slugs(pfad, inhalt)
        alte = woerter + kurz if pfad.startswith(PROFILE) else woerter
        if nennt_altes(inhalt, alte, andere) and not (neu and pfad not in (MODELS_JSON, LAYOUT_JSON) and nennt_altes(inhalt, neu, [])):
            treffer.append(pfad)
    return treffer


def nennt_altes(text: str, woerter: list[str], andere: list[str]) -> bool:
    """Nennt text eines der alten Wörter? Slug-Form (ohne Leerzeichen) auch ohne Bindestrich-Zusatz danach (-pro,
    -highspeed); steht an der Trefferstelle ein längeres anderes Modell (andere), zählt der Treffer nicht."""
    rx = re.compile("|".join(r"(?<![\w.])" + re.escape(w) + (r"(?![\w]|[.-]\d)" if " " in w else r"(?![\w]|[.-]\d|-[a-z])")
                             for w in woerter), re.I)
    for m in rx.finditer(text):
        stelle = text[m.start():m.start() + 120].lower()
        if not any(stelle.startswith(a.lower()) for a in andere):
            return True
    return False


# ---------------------------------------------------------------- Android-Apps (eigene Apps aus dem Repo)

ANDROID_MERKMAL = "/app/src/main/assets/versionslog.json"
ANDROID_PRAEFIX = "android__apps__"
# Doku, Audits und Protokolle neben dem Quelltext wählen kein Modell aus: Sie starteten sonst nach jeder neuen Version eine Sitzung.
ANDROID_DOKU = re.compile(r"/(docs|\.android-shield)/|\.(md|html|jsonl?)$", re.I)
# Slug-Kandidaten in Quelltext und Assets; die Einordnung (Familie, Variante) übernimmt einordnen() wie bei models.json.
ANDROID_RX = (r"gpt-[0-9]+(\.[0-9]+)*-[a-z]+(-[a-z0-9]+)*|claude-[a-z]+-[0-9]+([.-][0-9]+)*(-[a-z0-9]+)*"
              r"|gemini-[0-9]+(\.[0-9]+)*-[a-z]+(-[a-z0-9]+)*|kimi-k[0-9]+(\.[0-9]+)*(-[a-z]+)*"
              r"|\"k[0-9]+(\.[0-9]+)*(-[a-z]+)*\"")
# Kimi steht in models.json und den Apps meist nackt ("k3.1-pro"); das Muster in konfig.json erlaubt beide Formen.
ANDROID_ANBIETER = (("gpt-", "openai"), ("claude-", "anthropic"), ("gemini-", "google"), ("kimi-", "kimi"), ("k", "kimi"))


def ist_android(k: str) -> bool:
    return str(k).startswith(ANDROID_PRAEFIX)


def android_fundstellen(ref: str = "origin/main") -> dict:
    """{app: [(pfad, slug)]} für alle Android-Apps des Repos (Ordner mit app/src/main/assets/versionslog.json).
    Testschalter KI_MODELLE_ANDROID_DATEIEN=<json {pfad: text}> ersetzt git."""
    ersatz = os.environ.get("KI_MODELLE_ANDROID_DATEIEN")
    if ersatz:
        dateien = json.loads(Path(ersatz).read_text(encoding="utf-8"))
        apps = sorted({d[:-len(ANDROID_MERKMAL)] for d in dateien if d.endswith(ANDROID_MERKMAL)})
        treffer = [(pfad, m.group(0)) for pfad, text in dateien.items() for m in re.finditer(ANDROID_RX, text)]
    elif SIM:
        return {}
    else:
        apps = sorted({d[:-len(ANDROID_MERKMAL)] for d in git("ls-tree", "-r", "--name-only", ref).splitlines()
                       if d.endswith(ANDROID_MERKMAL)})
        if not apps:
            return {}
        r = subprocess.run(["git", "-C", str(REPO), "grep", "-o", "-E", ANDROID_RX, ref, "--"] + [a + "/" for a in apps],
                           capture_output=True, timeout=120, creationflags=OHNE_FENSTER)
        if r.returncode not in (0, 1):
            raise RuntimeError("Android-Suche: " + r.stderr.decode("utf-8", "replace").strip()[:200])
        treffer = []
        for z in r.stdout.decode("utf-8", "replace").splitlines():
            teile = z.split(":", 2)
            if len(teile) == 3:
                treffer.append((teile[1], teile[2]))
    ergebnis: dict = {a: [] for a in apps}
    for pfad, slug in treffer:
        if any(a.search(pfad) for a in AUSNAHMEN) or ("/src/" not in pfad and ANDROID_DOKU.search(pfad)):
            continue
        app = next((a for a in apps if pfad.startswith(a + "/")), None)
        if app:
            ergebnis[app].append((pfad, slug))
    return ergebnis


def android_abgleich(gruppen: list, ref: str = "origin/main") -> tuple[list, int]:
    """Veraltete Modelle in den Android-Apps, gemessen an models.json (dem Stand, der überall gilt).
    Veraltet ist ein Slug einer eingebauten Familie mit kleinerer Version, der in models.json nicht mehr sichtbar steht
    – aber nur, wenn die App das aktuelle Modell dieser Familie nirgends nennt. So bleiben Umzugstabellen (alt → neu,
    wie in Jarvis) erlaubt und lösen nie erneut aus. Rückgabe: ([{app, anbieter, familie, familienName, alt, neu,
    neuerName, dateien}], Zahl der geprüften Apps)."""
    drin = eingebaut(gruppen)
    sichtbar = set()
    for a in K["anbieter"]:
        for g in gruppen:
            if g.get("ProviderId") == a["gruppe"]:
                sichtbar.update(bereinigen(m.get("Slug", "")) or "" for m in g.get("Models", []) if not m.get("IsHidden"))
    fundstellen = android_fundstellen(ref)
    befunde = []
    for app, liste in sorted(fundstellen.items()):
        alt: dict = {}
        genannt = set()  # (anbieter, familie, version) jedes genannten Modells, gleich in welcher Schreibweise (5.5/5-5)
        eingeordnet = []
        for pfad, roh in liste:
            slug = roh.strip("\"'")
            aid = next((x for p, x in ANDROID_ANBIETER if slug.startswith(p)), None)
            if not aid:
                continue
            e = einordnen(anbieter(aid), slug)
            if e:
                genannt.add((aid, e[0], e[1]))
                eingeordnet.append((pfad, slug, aid, e))
        for pfad, slug, aid, e in eingeordnet:
            b = bereinigen(slug)
            if not b or b in sichtbar:
                continue
            f = drin.get((aid, e[0]))
            if not f or e[1] >= f["version"]:
                continue
            k = (aid, e[0])
            alt.setdefault(k, {"slugs": set(), "dateien": set()})
            alt[k]["slugs"].add(b)
            alt[k]["dateien"].add(pfad)
        for (aid, familie), w in sorted(alt.items()):
            f = drin[(aid, familie)]
            aktuelle = [bereinigen(s) or s for s in f["slugs"]]
            if (aid, familie, f["version"]) in genannt:
                continue
            a = anbieter(aid)
            befunde.append({"app": app, "anbieter": aid, "familie": familie, "familienName": familien_name(a, familie),
                            "alt": sorted(w["slugs"]), "neu": aktuelle[0],
                            "neuerName": modell_name(a, familie, f["version"]), "dateien": sorted(w["dateien"])})
    return befunde, len(fundstellen)


def android_abgeschlossen(befunde: list, buch: dict) -> tuple[list, list]:
    """Trennt Fundstellen ab, die ein Buch-Eintrag schon endgültig abgeschlossen hat: übersprungen, fehler oder
    erledigt mit begründetem Rest. Gemessen an (App, Anbieter, Familie, Ziel): Erst ein neueres Ziel in models.json
    macht sie wieder offen. Sonst entstünde aus der Restmenge ein neuer Hash und sofort die nächste Sitzung."""
    zu = {}
    for k, e in buch.items():
        if not ist_android(k) or e.get("abgeloest"):
            continue
        st = e.get("status")
        if st in ("uebersprungen", "fehler") or (st == "erledigt" and e.get("reste")):
            for b in e.get("android") or []:
                zu[(b.get("app"), b.get("anbieter"), b.get("familie"), b.get("neu"))] = (k, st)
    offen, belassen = [], []
    for b in befunde:
        t = zu.get((b["app"], b["anbieter"], b["familie"], b["neu"]))
        (belassen if t else offen).append({**b, "schluessel": t[0][:-5], "status": t[1]} if t else b)
    return offen, belassen


def android_eintrag(befunde: list, geprueft: int) -> dict | None:
    """Alle veralteten Android-Fundstellen als EIN Eintrag in der Form von abgleich()[\"neu\"] (eigener Schlüsselraum
    android__apps__<hash>): Anspruch, melden, reste und Fortsetzung laufen damit unverändert. Ändert sich die Menge
    (neue App, andere Familie), entsteht ein neuer Schlüssel."""
    if not befunde:
        return None
    paare = sorted({f"{b['app']}|{s}>{b['neu']}" for b in befunde for s in b["alt"]})
    h = hashlib.sha256("\n".join(paare).encode("utf-8")).hexdigest()[:10]
    apps = sorted({b["app"] for b in befunde})
    wechsel = sorted({f"{s} → {b['neu']}" for b in befunde for s in b["alt"]})
    return {"anbieter": "android", "anbieterName": "Android-Apps", "familie": "apps", "familienName": "Android-Apps",
            "eingebaut": f"{len(apps)} von {geprueft} Apps veraltet", "alteSlugs": sorted({s for b in befunde for s in b["alt"]}),
            "alteNamen": [], "aeltere": [], "verfuegbar": h, "neuerSlug": "", "quellen": [],
            "neuerName": f"Android-Apps ({len(apps)} Apps)", "schluessel": f"{ANDROID_PRAEFIX}{h}.json",
            "android": befunde, "wechsel": wechsel}


def android_zeile(n: dict) -> str:
    apps = sorted({b["app"] for b in n.get("android") or []})
    wechsel = n.get("wechsel") or sorted({f"{s} → {b['neu']}" for b in n.get("android") or [] for s in b["alt"]})
    return (f"Android-Apps mit alten Modellen: {len(apps)} ({', '.join(apps[:6])}{' …' if len(apps) > 6 else ''}) – "
            + ", ".join(wechsel[:4]) + (" …" if len(wechsel) > 4 else ""))


def android_reste(befunde: list, ref: str = "origin/main") -> list[str]:
    """Dateien der beanspruchten Apps, die das alte Modell noch ohne das aktuelle nennen (Maßstab wie android_abgleich)."""
    try:
        gruppen, _ = models_json_lesen()
        jetzt_befunde, _ = android_abgleich(gruppen, ref)
    except Exception as e:
        log(f"Android-Restsuche fehlgeschlagen: {ursache(e)}")
        return [FEHLGESCHLAGEN]
    beansprucht = {(b.get("app"), b.get("anbieter"), b.get("familie")) for b in befunde or []}
    return sorted({d for b in jetzt_befunde if (b["app"], b["anbieter"], b["familie"]) in beansprucht for d in b["dateien"]})


def hinzufuegen_reste(e: dict, ref: str = "origin/main") -> list[str]:
    """Was einem hinzugefügten Modell noch fehlt. Steht es nicht sichtbar in models.json auf ref, ist es nicht eingebaut:
    NICHT_EINGEBAUT (nie „erledigt“, auch nicht, wenn es kurz aus dem Katalog fällt). Sonst jede Datei, die das
    Vorbild-Modell desselben Anbieters nennt, das neue aber nicht (dort stehen die Modelle des Anbieters zur Wahl)."""
    if SIM:
        return []
    try:
        a = anbieter(e.get("anbieter", ""))
        ev = einordnen(a, e.get("neu", ""))
        gruppen = json.loads(git("show", f"{ref}:{MODELS_JSON}"))
        f = eingebaut(gruppen).get((a["id"], ev[0])) if ev else None
    except Exception as x:
        log(f"Prüfung des hinzugefügten Modells fehlgeschlagen: {ursache(x)}")
        return [FEHLGESCHLAGEN]
    if not f or f["version"] < ev[1]:
        return [NICHT_EINGEBAUT]
    vorbild = suchmuster([e["vorbild"]], []) if e.get("vorbild") else []
    if not vorbild:
        return []
    neu = [w.lower() for w in suchmuster([e.get("neu", "")], [])]
    dateien = dateien_mit(vorbild, ref)
    if dateien is None:
        return [FEHLGESCHLAGEN]
    return [p for p, inhalt in dateien.items() if not any(w in inhalt.lower() for w in neu)]


def reste_fuer(k: str, e: dict, ref: str = "origin/main", ohne_umzug: bool = False) -> list[str]:
    """Reste eines Buch-Eintrags: Android-Einträge nur in ihren Apps, hinzugefügte Modelle über ihr Vorbild,
    Modellwechsel im ganzen Repo (ohne_umzug: ohne Dateien, die auch das neue Modell nennen)."""
    if ist_android(k):
        return android_reste(e.get("android") or [], ref)
    if e.get("hinzufuegen"):
        return hinzufuegen_reste(e, ref)
    return reste(e.get("alt", []), e.get("alteNamen", []), ref, suchmuster([e.get("neu", "")], [e.get("name", "")]) if ohne_umzug else None)


# ---------------------------------------------------------------- Buch (atomarer Anspruch über alle Rechner)

def buch_lesen(streng: bool = False) -> dict:
    """streng: Ein unlesbares Buch ist ein Fehler. Vor einem Anspruch sähe ein leeres sonst so aus, als liefe keine Sitzung."""
    if SIM:
        ordner = Path(SIM) / "daten"
        return {p.name: json.loads(p.read_text(encoding="utf-8")) for p in ordner.glob("*.json")} if ordner.exists() else {}
    buch = {}
    try:
        with schritt("Buch lesen"):
            namen = [n for n in git("ls-tree", "-r", "--name-only", "origin/main", "--", DATEN + "/").splitlines() if n.endswith(".json")]
            inhalte = git_inhalte([f"origin/main:{n}" for n in namen])
    except Exception as e:
        log(f"Buch nicht lesbar: {ursache(e)}")
        if streng:
            raise
        return {}
    for n in namen:
        try:
            buch[n[len(DATEN) + 1:]] = json.loads(inhalte[f"origin/main:{n}"])
        except (KeyError, ValueError) as e:
            log(f"Buch-Eintrag {n} nicht lesbar: {ursache(e)}")
    return buch


def angekommen(commit: str) -> bool:
    """Steht dieser Buch-Commit auf origin/main (auch wenn der Push in die Zeitüberschreitung lief)?"""
    return subprocess.run(["git", "-C", str(REPO), "merge-base", "--is-ancestor", commit, "origin/main"], capture_output=True,
                          creationflags=OHNE_FENSTER, timeout=60).returncode == 0


def buch_schreiben(aenderungen: dict, nachricht: str, bedingung=None) -> tuple[bool, str]:
    """Schreibt ins Buch, ohne Arbeitsbaum oder Index des Benutzers anzufassen: eigener Index, commit-tree auf
    origin/main, Push. Abgelehnt = jemand war schneller -> neu holen, Bedingung neu prüfen."""
    if SIM:
        if bedingung is not None:
            frei, grund = bedingung(buch_lesen())
            if not frei:
                return False, grund
        ordner = Path(SIM) / "daten"
        ordner.mkdir(parents=True, exist_ok=True)
        for rel, inhalt in aenderungen.items():
            if inhalt is None:
                if (ordner / rel).exists():
                    (ordner / rel).unlink()
            else:
                (ordner / rel).write_text(json.dumps(inhalt, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        return True, "ok"
    verschollen: list[str] = []  # Commits, deren Push in die Zeitüberschreitung lief: vielleicht doch angekommen
    for versuch in range(3):
        if versuch:
            time.sleep(1 + versuch)
        if time.monotonic() - BEGINN > LETZTE_RUNDE_SEKUNDEN:
            return False, "Netz zu langsam, nächster Versuch beim nächsten Prüfen"
        if not holen() and versuch == 0:
            return False, "offline"
        # Vor der Bedingung: Sie hielte den eigenen, doch angekommenen Anspruch sonst für einen fremden.
        if any(angekommen(c) for c in verschollen):
            return True, "ok"
        basis = git("rev-parse", "origin/main").strip()
        if bedingung is not None:
            frei, grund = bedingung(buch_lesen(streng=True))
            if not frei:
                return False, grund
        fd, index = tempfile.mkstemp(prefix="km-index-")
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
        beginn = time.monotonic()
        try:
            r = subprocess.run(["git", "-C", str(REPO), "push", "--quiet", "origin", f"{commit}:refs/heads/main"],
                               capture_output=True, text=True, encoding="utf-8", errors="replace", creationflags=OHNE_FENSTER,
                               timeout=60, env={**os.environ, "GIT_TERMINAL_PROMPT": "0"})
        except subprocess.TimeoutExpired:
            log(f"Push ins Buch nach 60 s abgebrochen (Versuch {versuch + 1})")
            verschollen.append(commit)
            continue
        if r.returncode == 0:
            git("fetch", "--quiet", "origin", "main", pruefen=False, zeit=60)
            return True, "ok"
        log(f"Push ins Buch abgelehnt (Versuch {versuch + 1}, {time.monotonic() - beginn:.1f} s): {(r.stderr or '').strip()[:300]}")
    if verschollen and holen() and any(angekommen(c) for c in verschollen):
        return True, "ok"
    return False, "Push ins Buch dreimal gescheitert"


def frisch(e: dict) -> bool:
    """Läuft dieser Anspruch noch? Unbestätigte Starts verfallen nach 45 Minuten, bestätigte nach claimStunden."""
    if e.get("status") != "in_arbeit":
        return False
    grenze = K["claimStunden"] if e.get("bestaetigt") else UNBESTAETIGT_MINUTEN / 60
    return alter_stunden(e.get("zeit")) < grenze


def spaeter_wartezeit(e: dict) -> float:
    """Stunden bis zum nächsten Versuch eines „später“ gemeldeten Modells: verdoppelt sich mit jeder Meldung bis zu
    spaeterMaxStunden. So kostet ein für Frank nie freigeschaltetes Modell höchstens eine kurze Sitzung je Woche, und ein
    später nutzbares wird trotzdem noch eingebaut."""
    return min(K["spaeterStunden"] * 2 ** (max(1, e.get("spaeterZahl", 1)) - 1), K["spaeterMaxStunden"])


def aus_buch(k: str, e: dict) -> dict:
    """Ein Modell-Eintrag wie aus abgleich(), rekonstruiert aus dem Buch (für Fortsetzungen)."""
    return {"anbieter": e.get("anbieter", ""), "anbieterName": e.get("anbieterName", e.get("anbieter", "")),
            "familie": e.get("familie", ""), "familienName": e.get("familienName", e.get("familie", "")),
            "eingebaut": e.get("eingebaut", ""), "alteSlugs": e.get("alt", []), "alteNamen": e.get("alteNamen", []),
            "aeltere": e.get("aeltere", []), "verfuegbar": e.get("version", ""), "neuerSlug": e.get("neu", ""),
            "neuerName": e.get("name", ""), "quellen": e.get("quellen", []), "schluessel": k,
            **({"hinzufuegen": True, "vorbild": e.get("vorbild", "")} if e.get("hinzufuegen") else {}),
            **({"android": e.get("android") or [], "wechsel": e.get("wechsel") or []} if ist_android(k) else {})}


def buch_felder(n: dict) -> dict:
    """Die Felder, die ein Buch-Eintrag braucht, damit aus_buch() den Eintrag später wieder herstellen kann."""
    return {"anbieter": n["anbieter"], "anbieterName": n["anbieterName"], "familie": n["familie"],
            "familienName": n["familienName"], "eingebaut": n["eingebaut"], "version": n["verfuegbar"],
            "alt": n["alteSlugs"], "alteNamen": n["alteNamen"], "aeltere": n.get("aeltere", []),
            "neu": n["neuerSlug"], "name": n["neuerName"], "quellen": n.get("quellen", []),
            **({"hinzufuegen": True, "vorbild": n.get("vorbild", "")} if n.get("hinzufuegen") else {}),
            **({"android": n.get("android") or [], "wechsel": n.get("wechsel") or []} if ist_android(n["schluessel"]) else {})}


def einordnen_buch(neu: list, buch: dict, restsuche=None, manuell: bool = False) -> tuple[list, list, list, dict]:
    """Teilt auf: offen (startbar, auch Fortsetzungen), laufend (irgendwo im Buch), blockiert, Buchkorrekturen.
    restsuche(eintrag) -> Liste der Reste; nur für abgelaufene Ansprüche, deren Familie models.json schon zeigt.
    manuell: Franks Knopf „Manuell starten“ – ein „später“ wartendes Modell wird sofort neu versucht."""
    offen, laufend, blockiert, korrektur = [], [], [], {}
    neu_k = {n["schluessel"]: n for n in neu}
    android_neu = next((n for n in neu if ist_android(n["schluessel"])), None)
    ersatz: dict = {}  # Buchstand des aktuellen Android-Schlüssels, der in diesem Lauf erst geschrieben wird
    for k, e in sorted(buch.items()):
        if e.get("status") != "in_arbeit":
            continue
        n = neu_k.get(k) or aus_buch(k, e)
        if frisch(e):
            laufend.append({**n, "seit": e.get("zeit"), "host": e.get("host")})
        elif ist_android(k) and k not in neu_k and android_neu is not None:
            # Die Android-Menge hat sich seitdem geändert (z. B. teilweise erledigt): der aktuelle Schlüssel übernimmt.
            # Sein Buch-Eintrag erbt den Versuchszähler, sonst begänne jede Teilerledigung wieder bei Versuch 1.
            nk, versuch = android_neu["schluessel"], e.get("versuch", 1)
            korrektur[k] = {**e, "status": "erledigt", "abgeloest": True, "zeit": jetzt(), "grund": f"abgelöst durch {nk[:-5]}"}
            if nk not in buch and nk not in korrektur:
                if versuch >= K["maxVersuche"]:
                    korrektur[nk] = {**buch_felder(android_neu), "status": "fehler", "versuch": versuch, "zeit": jetzt(),
                                     "grund": f"Sitzung {versuch}× ohne Ergebnis abgebrochen (zuletzt {k[:-5]})"}
                else:
                    korrektur[nk] = {**buch_felder(android_neu), "status": "frei", "versuch": versuch, "zeit": jetzt(),
                                     "grund": f"Fortsetzung von {k[:-5]}"}
                ersatz[nk] = korrektur[nk]
        elif e.get("versuch", 1) >= K["maxVersuche"]:
            korrektur[k] = {**e, "status": "fehler", "zeit": jetzt(), "grund": f"Sitzung {e.get('versuch')}× ohne Ergebnis abgebrochen"}
            blockiert.append({**n, "grund": korrektur[k]["grund"]})
        elif k in neu_k:
            offen.append({**n, "versuch": e.get("versuch", 1)})
        else:
            # models.json zeigt das neue Modell schon, die Sitzung ist aber nicht fertig geworden.
            rest = restsuche(n) if restsuche else []
            if FEHLGESCHLAGEN in rest:
                # Unklar: weder erledigt buchen noch neu starten, beim nächsten Prüfen wieder; die Karte sagt „unbekannt“.
                blockiert.append({**n, "grund": "Abschluss der letzten Sitzung gerade nicht prüfbar (Restsuche gescheitert)", "unklar": True})
            elif NICHT_EINGEBAUT in rest:
                blockiert.append({**n, "grund": "Sitzung ohne Einbau beendet, das Modell steht gerade in keinem Katalog"})
            elif rest:
                offen.append({**n, "versuch": e.get("versuch", 1), "reste": rest})
            else:
                korrektur[k] = {**e, "status": "erledigt", "zeit": jetzt(), "grund": "keine Reste des alten Modells mehr"}
    for n in neu:
        e = buch.get(n["schluessel"]) or ersatz.get(n["schluessel"])
        if e is None:
            offen.append(n)
            continue
        st = e.get("status")
        if st == "in_arbeit":
            continue  # oben behandelt
        if st == "frei":
            offen.append({**n, "versuch": e.get("versuch", 0)})
        elif st == "spaeter":
            # Für Franks Zugang noch nicht freigeschaltet: mit wachsendem Abstand neu versuchen (zählt nicht als Fehlversuch).
            if manuell or alter_stunden(e.get("zeit")) >= spaeter_wartezeit(e):
                offen.append({**n, "versuch": max(0, e.get("versuch", 1) - 1)})
            else:
                blockiert.append({**n, "grund": "noch nicht nutzbar: " + str(e.get("grund") or ""), "wartet": True})
        elif st == "erledigt":
            blockiert.append({**n, "grund": "als erledigt gemeldet, aber die Apps nennen die alten Modelle noch" if ist_android(n["schluessel"])
                              else "als erledigt gemeldet, aber OpenLauncher/models.json auf origin/main zeigt es noch nicht"})
        else:  # fehler, uebersprungen
            blockiert.append({**n, "grund": f"{st}: {e.get('grund') or ''}".strip(": ")})
    if any(ist_android(n["schluessel"]) for n in laufend):
        offen = [n for n in offen if not ist_android(n["schluessel"])]
    return offen, laufend, blockiert, korrektur


_RESTE_CACHE: dict = {}


def restsuche_buch(n: dict) -> list[str]:
    """Einmal je Lauf und Eintrag: buch_nachfuehren und starten fragen dieselben Reste ab."""
    k = n["schluessel"]
    if k not in _RESTE_CACHE:
        # Mit den Dateien, die beide Modelle nennen: Hier hat nie eine Sitzung gemeldet, und eine Modellliste, in der das alte noch
        # neben dem neuen steht, sieht aus wie eine Umzugstabelle. Höchstens eine kurze Fortsetzung klärt das.
        _RESTE_CACHE[k] = reste_fuer(k, buch_felder(n))
    return _RESTE_CACHE[k]


def android_moeglich() -> bool:
    """Kann dieser Rechner Jarvis bauen? Sonst beansprucht er nichts (ein anderer Rechner übernimmt)."""
    schalter = os.environ.get("KI_MODELLE_ANDROID")
    if schalter is not None:
        return schalter == "1"
    kandidaten = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"),
                  str(Path(os.environ.get("LOCALAPPDATA", "")) / "Android" / "Sdk") if IST_WINDOWS else str(Path.home() / "Library/Android/sdk")]
    return any(k and (Path(k) / "platform-tools").exists() for k in kandidaten)


# ---------------------------------------------------------------- Auftrag

def android_abschnitt(n: dict, skript: str, melden: str) -> list[str]:
    """Der Android-Teil eines Auftrags: je App die alten Slugs und das aktuelle Modell (alles aus models.json bzw.
    selbst gebildet, nie freier Katalogtext)."""
    k = n["schluessel"][:-5]
    apps: dict = {}
    for b in n.get("android") or []:
        apps.setdefault(b["app"], []).append(b)
    muster = "|".join(re.sub(r"([.\[\](){}*+?|^$\\])", r"\\\1", x) for x in n.get("alteSlugs") or [])
    z = [
        f"ANDROID-APPS (Schlüssel {k}): Diese eigenen Android-Apps nennen noch alte Modelle. Maßstab ist OpenLauncher/models.json "
        "auf origin/main. Je App NUR die genannte Familie umstellen; andere Modelle und Familien bleiben genau wie sie sind:",
    ]
    for app, liste in sorted(apps.items()):
        z.append(f"- {app}: " + "; ".join(f"{', '.join('`' + s + '`' for s in b['alt'])} → `{b['neu']}` ({b['neuerName']})"
                                          for b in liste)
                 + f". Dateien: {', '.join(sorted({d for b in liste for d in b['dateien']})[:12])}")
    if n.get("reste"):
        z.append(f"  FORTSETZUNG (Versuch {n.get('versuch', 1) + 1}): offen sind noch: {', '.join(n['reste'][:40])}")
    z += [
        "Vorgehen für die Android-Apps (Arbeitsordner ~/proggs, direkt auf main, alle Regeln der CLAUDE.md):",
        f"a) Fundstellen je App: `git grep -n -E \"{muster}\" -- <App>/`. Modelllisten (Enums wie CodexModels.kt, Auswahl, "
        "Vorgaben, Anzeigenamen wie „GPT-6.2 Astra“ → „GPT-6.3 Astra“) auf das aktuelle Modell umstellen, eine gespeicherte alte "
        "Wahl beim Start automatisch auf das neue Modell umziehen (eine Umzugstabelle alt → neu darf das alte Modell nennen). Vorbild "
        "ist Jarvis (Jarvis/app/…/CodexModels.kt, Einstellungen.kt): dort ist der aktuelle Stand schon eingebaut, auch die "
        "Codex-Client-Kennung (CodexAuthManager.kt), die neue Modelle im Codex-Backend erst freischaltet – zieh sie mit.",
        "b) Jede App einzeln: Versionslog-Eintrag (Regel 19), Prüfbau, eigener Commit `<App>: KI-Modelle auf aktuellen Stand`, Push.",
        "c) Ist Jarvis dabei: dieselbe Änderung im selben Commit in JarvisWindows und JarvisMac (je eigener Bump), ohne Trailer "
        "`Jarvis-Portierung:`; Installation nur mit jarvis-install (Handy und Tablet).",
        "d) Nach allen Commits einmal das Standard-Review nach der Profilregel „Abschlussrunde“ (zwei Agenten) über die geänderten Pfade, Befunde beheben "
        "(Bump, Commit, Push). Erst dann je App genau einmal bauen, mit ~/proggs/Werkzeuge/adb-wlan/auf-beide.sh auf Handy und "
        "Tablet installieren und per Skill apk-update bereitstellen. Ein Prüfbau allein reicht nie: Jede geänderte App (Jarvis "
        "eingeschlossen) ist erst fertig, wenn sie gebaut und auf Handy UND Tablet installiert ist. Ist ein Gerät trotz Neuverbindung "
        "nicht erreichbar, nenne die betroffenen Apps beim Melden (`--rest-begruendet`) und in der Abschlussmeldung.",
        f"e) Vor dem Abschluss: `{skript} {SKRIPT} reste --schluessel {k}` listet jede App-Datei, die noch ein altes Modell ohne "
        f"das aktuelle nennt. Dann `{melden} {k} --ergebnis erledigt` (bleibt etwas absichtlich, zusätzlich `--rest-begruendet \"<warum>\"`); "
        "scheitert eine App dauerhaft: `--ergebnis fehler --grund \"<Grund>\"`.",
    ]
    return z


def auftrag_text(paket: list, modell: str, kennung: str = "") -> str:
    skript = "python -X utf8" if IST_WINDOWS else "python3"
    melden = f"{skript} {SKRIPT} melden" + (f" --anspruch {kennung}" if kennung else "") + " --schluessel"
    alle = ",".join(n["schluessel"][:-5] for n in paket)
    android = [n for n in paket if ist_android(n["schluessel"])]
    paket = [n for n in paket if not ist_android(n["schluessel"])]
    if not paket:
        # Nur Android-Apps: kein neues Modell, also keine Nutzbarkeitsprüfung, kein Jarvis-zuerst, kein OpenLauncher.
        z = [
            f"Auftrag vom KI-Modell-Updater der Update-Zentrale ({host()}): veraltete KI-Modelle in Franks Android-Apps auf den "
            "aktuellen Stand von OpenLauncher/models.json bringen.",
            "REVIEW: ja (das Standard-Code-Review ist festgelegt: ohne Rückfrage ausführen, keine Review-Frage stellen)",
            "TABLET: ja",
            "",
            f"ALS ERSTES, bevor du irgendetwas anderes tust: `{melden} {alle} --ergebnis angefangen` (sonst gibt die Zentrale den Auftrag "
            "nach 45 Minuten neu aus). Endet es mit Exit 3 (`abgelehnt`), gehört der Auftrag inzwischen einem anderen Rechner: sofort "
            "aufhören, nichts ändern, nur das berichten. Bei Exit 1 (Buch nicht schreibbar, meist ein abgelehnter Push) einmal wiederholen.",
            "",
        ]
        for n in android:
            z += android_abschnitt(n, skript, melden)
        z += [
            "",
            "Keine fremden geänderten Dateien mitcommitten, nur die eigenen Pfade stagen. Laufende CLI-Sitzungen und Live-Gespräche nicht stören.",
            "",
            f"(Diese Sitzung läuft mit {modell}, Profil {K['launcher']['profil']}, Modus {K['launcher']['modus']}, Effort {K['launcher']['effort']}.)",
        ]
        return "\n".join(z) + "\n"
    ersetzen = [n for n in paket if not n.get("hinzufuegen")]
    dazu = [n for n in paket if n.get("hinzufuegen")]
    muster = "|".join(re.sub(r"([.\[\](){}*+?|^$\\])", r"\\\1", x) for x in suchmuster([s for n in ersetzen for s in n["alteSlugs"]], [x for n in ersetzen for x in n["alteNamen"]]))
    # Landkarte: nur die früheren Einbauten, die zu diesem Paket passen.
    arten = (["openai"] if any(n.get("anbieter") == "openai" for n in paket) else []) + (["ersetzen"] if ersetzen else []) \
        + (["hinzufuegen"] if dazu else [])
    vorbilder = "; ".join(f"{v['text']}: {' '.join(v['commits'])}" for v in (K["vorbildCommits"][x] for x in arten))
    z = [
        f"Auftrag vom KI-Modell-Updater der Update-Zentrale ({host()}): neue KI-Modelle überall einbauen"
        + (", den direkten Vorgänger derselben Familie entfernen" if ersetzen else "")
        + ("; neu erschienene Modelle mit neuem Namen kommen zusätzlich hinzu, ohne etwas zu entfernen" if dazu else "") + ".",
        "REVIEW: ja (das Standard-Code-Review ist festgelegt: ohne Rückfrage ausführen, keine Review-Frage stellen)",
        "TABLET: ja",
        "",
        f"ALS ERSTES, bevor du irgendetwas anderes tust: `{melden} {alle} --ergebnis angefangen` (sonst gibt die Zentrale den Auftrag nach 45 Minuten neu aus). "
        "Endet es mit Exit 3 (`abgelehnt`), gehört der Auftrag inzwischen einem anderen Rechner: sofort aufhören, nichts ändern, nur das berichten. "
        "Bei Exit 1 (Buch nicht schreibbar, meist ein abgelehnter Push) einmal wiederholen.",
        "",
        "Neue Modelle. Je Zeile NUR diese Familie und NUR den genannten Vorgänger ersetzen bzw. NUR das neue Modell hinzufügen; alle anderen Modelle, Familien und ältere Versionen bleiben genau wie sie sind:",
    ]
    for n in dazu:
        z.append(f"- NEUES MODELL {n['neuerName']} ({n['anbieterName']}): `{n['neuerSlug']}` ist neu erschienen und trägt einen neuen Namen "
                 "(es gibt keinen Vorgänger). ZUSÄTZLICH einbauen, überall wo die Modelle dieses Anbieters zur Wahl stehen; NICHTS entfernen "
                 "und keine Vorgabe oder gespeicherte Wahl umstellen. "
                 + (f"Vorbild für die Fundstellen ist das schon eingebaute Modell `{n['vorbild']}` desselben Anbieters. " if n.get("vorbild") else "")
                 + f"Belege: {'; '.join(n['quellen']) or '–'}. Schlüssel: {n['schluessel'][:-5]}.")
        if n.get("reste"):
            z.append(f"  FORTSETZUNG (Versuch {n.get('versuch', 1) + 1}): noch ohne das neue Modell: {', '.join(n['reste'][:40])}")
    for n in ersetzen:
        z.append(f"- {n['familienName']} ({n['anbieterName']}): {', '.join(n['alteNamen'])} (`{'`, `'.join(n['alteSlugs'])}`) "
                 f"wird ersetzt durch {n['neuerName']} (`{n['neuerSlug']}`). Belege: {'; '.join(n['quellen']) or '–'}. "
                 f"Schlüssel: {n['schluessel'][:-5]}."
                 + (f" Bleiben unverändert: {', '.join(n['aeltere'])}." if n.get("aeltere") else ""))
        if n.get("reste"):
            z.append(f"  FORTSETZUNG (Versuch {n.get('versuch', 1) + 1}): OpenLauncher ist schon umgestellt, offen sind noch: {', '.join(n['reste'][:40])}")
    z += [
        "",
        "Vorgehen (Arbeitsordner ~/proggs, direkt auf main, alle Regeln der CLAUDE.md):",
        "1. Nutzbarkeit zuerst (auch im Schnellmodus): Prüfe mit einem echten, kurzen Aufruf über Franks Zugang (ChatGPT-Abo/Codex für "
        "OpenAI, Kimi-Code-Plan, Gemini-Schlüssel, Claude Code), ob das neue Modell dort schon antwortet (Kimi antwortet auf jeden erfundenen Namen mit 200: dort zählt nur GET https://api.kimi.ai/coding/v1/models). Antwortet es noch nicht, NICHTS "
        f"ersetzen und `{melden} <schluessel> --ergebnis spaeter --grund \"<was der Zugang meldet>\"`; die Zentrale versucht es mit wachsendem Abstand erneut (1, 2, 4, dann alle 7 Tage).",
        f"2. Landkarte: Frühere Einbauten dieser Art ({vorbilder}). Lies je Commit "
        "`git show --stat <sha>` und bei Bedarf den Diff: Modelllisten, Vorgaben, Umzug einer gespeicherten alten Wahl auf das neue Modell "
        "(Jarvis Einstellungen.kt, JarvisWindows Kern.cs, JarvisMac Kern.swift, Alias der alten Kennung in OpenLauncher JarvisAuftrag.cs/.swift), "
        "Efforts (effort-stufen.json), model-defaults.json, model-layout.json, Tarife der Kostenleiste (opencode-setup/plugins/token-cost-sidebar "
        "mit Test), Codex-Client-Kennungen. "
        + (f"Vollständige Fundstellen: `git grep -n -i -E \"{muster}\"`. " if muster else "")
        + ("Für jedes NEUE MODELL zeigt `git grep -n -i -F \"<Vorbild-Slug>\"` (ohne [1m]-Zusatz), wo Modelle dieses Anbieters aufgelistet "
           "sind (Modellwahl, models.json, Efforts, Tarife der Kostenleiste, opencode.jsonc …): dort das neue Modell daneben eintragen, mit "
           "eigenem Anzeigenamen. " if dazu else "")
        + "Ausgenommen sind alte Versionslog-Einträge, bugs/, best-practices/, "
        "Werkzeuge/*/daten, Notizen über die Vergangenheit und absichtliche Umzugstabellen alte→neue Kennung. Unter OpenLauncher/Profiles/ gehören dazu: "
        "Skills und Regeln (die Quelle; die Kopien unter Umgebung/Skills und claude-code-setup mitziehen) und die modellbezogenen Einträge der Profil-`settings.json` "
        "(`modelSettings.\"<alter Slug>\"` mit effortLevel, `ANTHROPIC_DEFAULT_*_MODEL`). "
        "Varianten des alten Modells (`-highspeed`, `[1m]`, Punkt- statt Bindestrich-Schreibweise) ziehst du auf dieselbe Variante des neuen Modells um, wenn es sie gibt.",
        "3. ZUERST Jarvis, damit Frank sofort auf dem Fold 8 damit arbeiten kann: neues Modell in die Modellwahl der Jarvis-Einstellungen und in "
        "die OpenLauncher-Modellwahl beim Programmier-Knopf (u. a. OpenLauncherKatalog.kt, OpenLauncherEfforts.kt, ProgrammierFaehigkeit.kt, "
        "Einstellungen.kt, CodexModels.kt, CodexAuthManager.kt, funktionen.md), bei einem Ersatz das alte Modell dort entfernen und eine gespeicherte "
        "alte Wahl automatisch auf das neue Modell umstellen; ein NEUES MODELL nur hinzufügen. Im SELBEN Commit dieselbe Änderung in JarvisWindows und JarvisMac (je eigener Versions-Bump), OHNE "
        "Trailer `Jarvis-Portierung:` – ein Commit, der alle drei Jarvis-Plattformen ändert, braucht keine Portierung, ein Trailer würde die "
        "Installation auf den anderen Rechnern sperren. Versionslog (Werkzeuge/versionslog/eintrag.py, nie von Hand), Prüfbau, Commit, Push, dann das Standard-Review nur über die Pfade "
        "dieses Commits (nach der Profilregel „Abschlussrunde“, zwei Agenten), Befunde beheben (Bump, Commit, Push), erst dann genau einmal bauen und mit jarvis-install aufs Handy "
        "(Fold 8) und aufs Tablet installieren (so bleibt die Reihenfolge der Abschlussrunde: Review vor dem einen Bau). Erst danach weiter.",
        "4. Danach überall sonst, jedes Projekt mit eigenem Versions-Bump und eigenem Commit: OpenLauncher (Windows) und OpenLauncherMac "
        "(ModelRegistry-Umzug, models.json: neuen Slug in Models[] und KnownSyncedModelSlugs, alten Slug in KnownSyncedModelSlugs stehen lassen; "
        "models.json ändert der Launcher laufend selbst – nur den eigenen Hunk stagen, z. B. per `git apply --cached`, nie die ganze Datei; model-layout.json setzt der laufende Launcher jede Minute auf den GitHub-Stand zurück: in einem Befehl eintragen, committen und pushen), "
        "OpenLauncherServer (Hostinger-Konsole, kern/efforts.py; der Server holt main alle fünf Minuten selbst und startet neu, nichts von Hand ausrollen, am Ende nur nachsehen, dass dort die neue VERSION läuft), opencode-setup (opencode.jsonc, "
        "Kostenleiste mit dem offiziellen Tarif samt Test), VoiceAgent, second-brain-server und jede weitere App aus dem git grep. Je Projekt: Bump "
        "(Android: Versionslog mit eintrag.py), Prüfbau, Commit, Push, noch nichts installieren. Nach allen Commits dieses Schritts (auch Schritt 5) EIN Standard-Review über deren "
        "Pfade, Befunde beheben (Bump, Commit, Push). Erst dann je Android-App genau einmal bauen, auf Handy und Tablet installieren (auf-beide.sh) und apk-update. "
        "Cortex (second-brain-server) nutzt nur OpenAI-Modelle, weil sie über die ChatGPT-Anmeldung nichts kosten; Claude, Gemini und Kimi dort nie eintragen. "
        "Bei einem OpenAI-Modell (ein NEUES MODELL nur in die Listen, die Vorgaben bleiben) ziehst du agent/app.py (CODEX_GPT56_MODELS, CODEX_MODELS_FALLBACK, _current_codex_model, _valid_reasoning_for_model), "
        "librarian/app.py (DEFAULT_CONFIG, load_config) und librarian/gedaechtnis.py (_modell) nach und ROLLST ES AUS (second-brain-server/DEPLOY.md: agent, librarian "
        "und dashboard) nach dem Review: Erst wenn `GET /config` des Agenten das neue Modell meldet, ist Cortex fertig.",
        "5. Bei einem Opus-Wechsel zusätzlich die festen Sitzungsmodelle heben: UpdateZentrale/Providers/OpenCodeSitzungAktualisierer.cs, "
        "UpdaterZentrale-macOS/UpdaterZentrale/Providers/OpenCodeSitzungAktualisierer.swift, Werkzeuge/jarvis-verteilung/konfig.json, die "
        "--modell-Vorgabe in OpenLauncher JarvisAuftrag.cs/.swift, launcher.ersatzModell in Werkzeuge/ki-modelle/konfig.json und ERSATZ_MODELL samt Tests in "
        "Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py, updatezentrale-optimierer/optimierer.py und updatezentrale-portierer/portierer.py. "
        "Commits an UpdateZentrale bzw. UpdaterZentrale-macOS tragen dabei wörtlich „(Gleichstand)“ in der Nachricht, sonst startet der "
        "UpdateZentrale-Portierer dafür unnötig eine Portier-Sitzung.",
        "6. Die anderen Rechner (Power-PC, HP-Laptop, Mac) und der Hostinger-Server holen den Stand über die vorhandenen Wege: der OpenLauncher "
        "gleicht das Repo vor jedem CLI-Start ab, die Jarvis-Verteilung installiert JarvisWindows/JarvisMac, ihre Update-Zentralen bauen den "
        "OpenLauncher neu. Auf anderen Rechnern keine Dateien per Fernzugriff ändern. AUF DIESEM RECHNER aber alles Geänderte zum Schluss "
        "auch installieren, nie nur bauen, und erst nach dem Review aus Schritt 4: den OpenLauncher erst in Schritt 8 (genau einmal), die Update-Zentrale über ihr Selbst-Update (Windows `pwsh -NoProfile -File "
        "UpdateZentrale/update-zentrale.ps1`, Mac `bash UpdaterZentrale-macOS/update-zentrale.sh`; zeigt fern/stand.json im Datenordner der Zentrale "
        "`\"laeuft\": true` (außer `\"art\": \"pruefung\"`) oder `\"fortsetzung\": true` mit einer höchstens 60 s alten `zeit`, arbeitet sie noch: vorher auf ihr Ende warten, höchstens zwei Stunden), jeweils mit dem höchsten Zeitlimit; Nein oder keine Antwort im "
        "Ja/Nein-Fenster nicht wiederholen, sondern melden.",
        f"7. Vor dem Abschluss: `{skript} {SKRIPT} reste --schluessel {alle}` listet jede Datei, die das alte Modell noch nennt (Umzugstabellen sind gekennzeichnet). Arbeite sie ab; "
        "was absichtlich bleibt (Umzugstabellen, Verlauf), begründest du beim Melden. Bei einem NEUEN MODELL listet `reste` jede Datei, die "
        "das Vorbild-Modell nennt, das neue aber nicht; steht es noch nicht sichtbar in OpenLauncher/models.json (Models[] der "
        f"Anbietergruppe) auf origin/main, meldet `reste` nur das. Dann je Modell `{melden} <schluessel> --ergebnis erledigt` "
        "(bleiben Reste, zusätzlich `--rest-begruendet \"<warum>\"`). Scheitert etwas dauerhaft: `--ergebnis fehler --grund \"<Grund>\"`; "
        "will Frank die Version nicht: `--ergebnis uebersprungen`.",
        "8. Als allerletzten Schritt den OpenLauncher dieses Rechners mit dem Update-Skript aktualisieren (Regel 13: Windows OpenLauncher/update-launcher.ps1, "
        "Mac OpenLauncherMac/update-launcher.sh; es wartet auf Franks Klick – "
        "bei no-answer nicht erneut starten, nur melden).",
        "9. Keine fremden geänderten Dateien mitcommitten, nur die eigenen Pfade stagen. Laufende CLI-Sitzungen und Live-Gespräche nicht stören.",
        "",
        f"(Diese Sitzung läuft mit {modell}, Profil {K['launcher']['profil']}, Modus {K['launcher']['modus']}, Effort {K['launcher']['effort']}.)",
    ]
    return "\n".join(z) + "\n"


# ---------------------------------------------------------------- Befehle

def lagebild(holen_erlaubt: bool = True, frisch_katalog: bool = False) -> tuple[dict, list, dict]:
    if frisch_katalog:  # manueller Start: nicht den Katalog von vor bis zu zehn Minuten nehmen
        try:
            (zustand_ordner() / "katalog-cache.json").unlink()
        except OSError:
            pass
    # git fetch und die Kataloge gleichzeitig; gelesen wird origin/main erst, wenn das Holen fertig ist.
    with ThreadPoolExecutor(max_workers=1) as pool:
        geholt = pool.submit(holen) if holen_erlaubt else None
        kat, probleme = katalog()
        if geholt:
            geholt.result()
    gruppen, herkunft = models_json_lesen()
    lage = abgleich(gruppen, kat, probleme)
    lage["herkunft"] = herkunft
    # Android-Apps: gemessen an models.json, ohne Netz. Scheitert die Suche, bleibt es ein Problem auf der Karte.
    try:
        with schritt("Android-Suche"):
            befunde, geprueft = android_abgleich(gruppen)
    except Exception as e:
        log(f"Android-Suche fehlgeschlagen: {ursache(e)}")
        befunde, geprueft = [], 0
        lage["hinweise"].append(f"Android-Apps nicht prüfbar: {e}")
    buch = buch_lesen()
    befunde, belassen = android_abgeschlossen(befunde, buch)
    if belassen:
        lage["hinweise"].append(f"Android: {len(belassen)} Fundstelle(n) bewusst belassen oder gescheitert ("
                                + ", ".join(sorted({f"{b['app']} {b['status']}" for b in belassen})[:5])
                                + "); erneut mit `zuruecksetzen --schluessel " + sorted({b['schluessel'] for b in belassen})[0] + "`.")
    lage["androidGeprueft"] = geprueft
    lage["android"] = befunde
    a = android_eintrag(befunde, geprueft)
    if a:
        lage["neu"].append(a)
    return lage, gruppen, buch


def nicht_uebernommen(buch: dict) -> list[dict]:
    """Buch-Einträge, deren Sitzung ohne Einbau endete (fehler, spaeter, uebersprungen), neueste zuerst. Sie bewegen den
    Fingerabdruck ebenso wie ein eingebautes Modell, damit nichts ewig aussteht; ohne diese Liste meldete die Karte einen
    gescheiterten Lauf als „Nachträglich bestätigt … aktiv“. Nur Ansprüche dieses Rechners (das Buch gilt für alle) und nur ganze
    Pakete: Eine Sitzung baut mehrere Modelle ein; solange eines noch in Arbeit ist oder eines eingebaut wurde, ist der Lauf
    nicht ohne Einbau geblieben."""
    pakete: dict = {}
    for k, e in buch.items():
        pakete.setdefault(e.get("anspruch") or k, []).append(e.get("status"))
    liste = [{"zeit": e.get("zeit") or "", "name": e.get("name") or k[:-5], "status": e["status"], "grund": sauberer_grund(e.get("grund"))}
             for k, e in buch.items() if e.get("status") in ("fehler", "spaeter", "uebersprungen") and ist_eigener(e.get("host"))
             and not {"in_arbeit", "erledigt"} & set(pakete[e.get("anspruch") or k])]
    return sorted(liste, key=lambda x: alter_stunden(x["zeit"]))


def sauberer_grund(grund) -> str:
    return " ".join(str(grund or "ohne Grund").split())[:300]


def zusammenfassen(lage: dict, gruppen: list, buch: dict, gestartet: dict | None = None, manuell: bool = False) -> dict:
    # Mit Restsuche wie `starten`: Ohne sie gälte eine nach dem Umstellen von models.json gestorbene Sitzung als fertig.
    offen, laufend, blockiert, _ = einordnen_buch(lage["neu"], buch, restsuche_buch, manuell)
    familien = len([n for n in lage["neu"] if not ist_android(n["schluessel"]) and not n.get("hinzufuegen")]) \
        + len(lage["aktuell"]) + len(lage["unbekannt"])
    laufend_k = {n["schluessel"] for n in laufend}
    android_laeuft = any(ist_android(k) for k in laufend_k)
    zeilen = []
    for n in lage["neu"]:
        if ist_android(n["schluessel"]):
            if not android_laeuft:
                zeilen.append(android_zeile(n))
        elif n["schluessel"] not in laufend_k and n.get("hinzufuegen"):
            zeilen.append(f"Neues Modell: {n['neuerName']} ({n['neuerSlug']}) wird zusätzlich eingebaut")
        elif n["schluessel"] not in laufend_k:
            zeilen.append(f"Neu: {n['familienName']} {n['eingebaut']} → {n['neuerName']} ({n['neuerSlug']})")
    neu_k = {n["schluessel"] for n in lage["neu"]}
    for n in offen:
        if n["schluessel"] not in neu_k:
            zeilen.append(f"Unvollständig: {n['neuerName']} – die Sitzung endete vorzeitig, {len(n.get('reste') or [])} Datei(en) offen: "
                          + ", ".join((n.get("reste") or [])[:3]))
    for n in laufend:
        zeilen.append(f"Sitzung läuft für {n['neuerName']} seit {str(n.get('seit') or '')[11:16]} Uhr auf {n.get('host')}")
    for n in blockiert:
        zeilen.append(f"{'Wartet' if n.get('wartet') else 'Blockiert'}: {n['neuerName']} – {n['grund']}")
    zeilen += lage["hinweise"] + lage["probleme"]
    for u in lage["unbekannt"]:
        zeilen.append(f"Unbekannt: {u['familienName']} (kein Katalog erreichbar)")
    if gestartet:
        zeilen.insert(0, gestartet["text"])

    if sum(p.startswith(("models.dev nicht", "OpenRouter nicht")) for p in lage["probleme"]) >= 2:
        zustand = "fehler"
    elif laufend:
        zustand = "laeuft"  # neue Modelle warten, bis die laufende Sitzung fertig ist
    elif offen:
        zustand = "neu"
    elif lage["unbekannt"] or models_dev_fehlt(lage["probleme"]) or any(n.get("unklar") for n in blockiert):
        zustand = "unbekannt"
    else:
        # Auch wenn Modelle warten („später“) oder endgültig blockiert sind (fehler, übersprungen): nichts zu tun, die
        # Karte steht auf „aktuell“ und nennt sie. Sonst böte sie für immer ein Update an, das nie startet.
        zustand = "aktuell"
    if zustand == "aktuell":
        if blockiert:
            text = "Keine Sitzung nötig. " + " · ".join(
                f"{'Wartet' if n.get('wartet') else 'Blockiert'}: {n['neuerName']} – {n['grund']}" for n in blockiert) + "."
        else:
            text = f"Alle {familien} Modellfamilien aktuell (" + ", ".join(
                f"{a['familienName'].split(' ', 1)[-1]} {a['eingebaut']}".strip() for a in lage["aktuell"]) + ")."
        if lage.get("androidGeprueft") and not any(ist_android(n["schluessel"]) for n in blockiert) \
                and not any(h.startswith("Android:") for h in lage["hinweise"]):
            text += f" Android-Apps: alle {lage['androidGeprueft']} aktuell."
        if lage["hinweise"] or lage["probleme"]:
            text += " " + " ".join(lage["hinweise"] + lage["probleme"])
    elif zustand == "fehler":
        text = "Modellkataloge nicht erreichbar – Stand unbekannt. " + " ".join(lage["probleme"])
    else:
        # Bei „unbekannt“ zuerst der Grund, sonst verdeckten ihn die Hinweise.
        text = " · ".join((lage["probleme"] + [z for z in zeilen if z not in lage["probleme"]] if zustand == "unbekannt" else zeilen)[:6])
    return {
        "zustand": zustand,
        "text": text,
        "zeilen": zeilen,
        "eingebaut": f"{familien} Familien",
        "verfuegbar": ", ".join(n["neuerName"] for n in lage["neu"]),
        "fingerabdruck": fingerabdruck(gruppen, buch),
        "sitzungsModell": sitzungs_modell(gruppen),
        "neu": lage["neu"],
        "offen": [n["schluessel"] for n in offen],
        "laufend": laufend,
        "blockiert": blockiert,
        "nichtUebernommen": nicht_uebernommen(buch),
        "hinweise": lage["hinweise"],
        "probleme": lage["probleme"],
        "android": lage.get("android", []),
        "androidGeprueft": lage.get("androidGeprueft", 0),
        "herkunft": lage.get("herkunft"),
        "gestartet": gestartet,
    }


def ausgeben(daten: dict, als_json: bool) -> None:
    ziel = os.environ.get("KI_MODELLE_JSON")
    roh = json.dumps(daten, ensure_ascii=False, indent=1)
    if ziel:
        Path(ziel).write_text(roh, encoding="utf-8")
    if als_json:
        print(roh)
    else:
        for z in daten.get("zeilen") or [daten.get("text", "")]:
            print(z)
    print(f"KI_MODELLE_STATUS={daten.get('zustand', 'fehler')}")


def buch_nachfuehren(lage: dict, buch: dict) -> dict:
    """Hängende Ansprüche verbuchen (fehler) bzw. fertige abschließen (erledigt). Nie im versteckten Start."""
    _, _, _, korrektur = einordnen_buch(lage["neu"], buch, restsuche_buch)
    if korrektur:
        ok, grund = buch_schreiben(korrektur, "KI-Modelle: Buch nachgeführt")
        for k, e in korrektur.items():
            if e.get("status") == "fehler":
                log(f"{k} fehlgeschlagen: {e.get('grund')}")
        if not ok:
            log(f"Buch nicht nachgeführt: {grund}")
        buch = buch_lesen()
    return buch


def befehl_pruefen(args) -> int:
    lage, gruppen, buch = lagebild(not args.ohne_holen)
    if not args.ohne_holen:
        buch = buch_nachfuehren(lage, buch)
    ausgeben(zusammenfassen(lage, gruppen, buch), args.json)
    return 0


def befehl_starten(args) -> int:
    """Beansprucht alle offenen neuen Modelle als ein Paket und schreibt den Auftrag. Den Launcher startet die Zentrale."""
    manuell = bool(getattr(args, "manuell", False))
    lage, gruppen, buch = lagebild(frisch_katalog=manuell)
    buch = buch_nachfuehren(lage, buch)
    offen, laufend, _, _ = einordnen_buch(lage["neu"], buch, restsuche_buch, manuell)
    if any(not ist_android(n["schluessel"]) for n in offen):
        # Ein Modellwechsel stellt das alte Modell überall um, auch in den Apps. Der Android-Teil misst aber gegen das
        # models.json VOR dem Wechsel und nennte den Vorgänger als Ziel: er wartet bis nach dem Wechsel.
        offen = [n for n in offen if not ist_android(n["schluessel"])]
    gestartet = None
    if manuell and not offen and not laufend:
        z = zusammenfassen(lage, gruppen, buch, None, manuell)
        gestartet = {"ok": False, "text": "Manuell geprüft, keine Sitzung gestartet: " + z["text"]}
    if offen and laufend:
        gestartet = {"ok": False, "text": f"{len(offen)} neue(s) Modell(e) warten: eine Sitzung läuft schon auf {laufend[0].get('host')}."}
    elif offen and not android_moeglich():
        gestartet = {"ok": False, "text": "Dieser Rechner hat kein Android-SDK und kann Jarvis nicht bauen – die Sitzung startet ein anderer Rechner."}
    elif offen:
        modell = sitzungs_modell(gruppen)
        kennung = hashlib.sha256(f"{host()}{time.time()}{os.getpid()}".encode()).hexdigest()[:12]
        anspruch = {n["schluessel"]: {"anspruch": kennung, **buch_felder(n),
                                      "status": "in_arbeit", "bestaetigt": False, "host": host(), "zeit": jetzt(),
                                      "versuch": n.get("versuch", 0) + 1, "modell": modell, "manuell": manuell,
                                      **({"spaeterZahl": z} if (z := (buch.get(n["schluessel"]) or {}).get("spaeterZahl")) else {})}
                    for n in offen}

        def frei(b: dict) -> tuple[bool, str]:
            # Eine Sitzung zur Zeit im ganzen Buch: zwei Sitzungen würden dieselben Dateien bearbeiten.
            for k, e in b.items():
                if frisch(e):
                    return False, f"{k} schon vergeben an {e.get('host')}"
            for k in anspruch:
                e = b.get(k)
                if e and e.get("status") in ("erledigt", "fehler", "uebersprungen"):
                    return False, f"{k} schon {e.get('status')}"
            return True, ""

        # Auftrag zuerst schreiben: steht der Anspruch im Buch, muss alles für den Start schon da sein.
        auftraege = zustand_ordner() / "auftraege"
        auftraege.mkdir(exist_ok=True)
        datei = auftraege / f"ki-modelle-{dt.datetime.now():%Y%m%d-%H%M%S}.md"
        datei.write_text(auftrag_text(offen, modell, kennung), encoding="utf-8")
        ok, grund = buch_schreiben(anspruch, f"KI-Modelle: {', '.join(n['neuerName'] for n in offen)} beansprucht von {host()}", frei)
        if not ok:
            datei.unlink()
            gestartet = {"ok": False, "text": f"Nicht übernommen: {grund}"}
            log(f"Anspruch nicht übernommen ({', '.join(anspruch)}): {grund}")
        else:
            log(f"Beansprucht: {', '.join(anspruch)} (Anspruch {kennung}); Auftrag {datei}")
            gestartet = {"ok": True, "auftrag": str(datei), "modell": modell, "schluessel": [k[:-5] for k in anspruch],
                         "profil": K["launcher"]["profil"], "modus": K["launcher"]["modus"], "effort": K["launcher"]["effort"],
                         "name": "UpdateZentrale: KI-Modelle " + ", ".join(n["neuerName"] for n in offen),
                         "text": f"Beansprucht: {', '.join(n['neuerName'] for n in offen)}"}
        buch = buch_lesen()
    daten = zusammenfassen(lage, gruppen, buch, gestartet, manuell)
    if gestartet and gestartet.get("ok"):
        daten["zustand"] = "gestartet"
    ausgeben(daten, args.json)
    return 0


def befehl_status(args) -> int:
    lage, gruppen, buch = lagebild(not args.ohne_holen)
    ausgeben(zusammenfassen(lage, gruppen, buch), args.json)
    return 0


def befehl_fingerabdruck(args) -> int:
    """Nur models.json, ohne Netz: der Beleg, ob ein Lauf angekommen ist."""
    gruppen, _ = models_json_lesen()
    f = fingerabdruck(gruppen, buch_lesen())
    ausgeben({"zustand": "fingerabdruck", "fingerabdruck": f, "zeilen": [f]}, args.json)
    return 0


def _schluessel_liste(text: str) -> list[str]:
    return [s.strip() if s.strip().endswith(".json") else s.strip() + ".json" for s in text.split(",") if s.strip()]


def befehl_reste(args) -> int:
    holen()
    buch = buch_lesen()
    alle = []
    for k in _schluessel_liste(args.schluessel):
        e = buch.get(k)
        if not e:
            print(f"{k}: nicht im Buch")
            alle.append(k)
            continue
        r = reste_fuer(k, e, args.ref)
        alle += r
        if set(r) & {FEHLGESCHLAGEN, NICHT_EINGEBAUT}:
            print(f"{k}: {r[0]}")
            continue
        ohne = set(reste_fuer(k, e, args.ref, ohne_umzug=True)) if r else set()
        print(f"{k}: {len(r)} Datei(en) nennen " + ("das neue Modell noch nicht" if e.get("hinzufuegen") else "das alte Modell noch")
              + ("" if r else " – sauber"))
        for p in r:
            print(f"  {p}" + ("" if p in ohne else "  (nennt auch das neue Modell: Umzugstabelle?)"))
    print(f"KI_MODELLE_STATUS={'reste' if alle else 'sauber'}")
    return 0


def befehl_melden(args) -> int:
    holen()
    buch = buch_lesen()
    schluessel = _schluessel_liste(args.schluessel)

    def passt(b: dict) -> tuple[bool, str]:
        """Nur Einträge, die es gibt, und nur der eigene Anspruch: ein Tippfehler legt keinen Schein-Anspruch an, der alle
        Rechner sperrt, und eine späte Meldung einer abgelaufenen Sitzung überschreibt keinen neueren Anspruch."""
        for k in schluessel:
            e = b.get(k)
            if e is None:
                return False, f"{k} steht nicht im Buch"
            if args.anspruch and e.get("anspruch") and e.get("anspruch") != args.anspruch:
                return False, f"{k} gehört inzwischen zu Anspruch {e.get('anspruch')} auf {e.get('host')}, nicht zu {args.anspruch}"
            if args.ergebnis == "angefangen" and e.get("status") != "in_arbeit":
                return False, f"{k} ist nicht in Arbeit ({e.get('status')})"
        return True, ""

    frei, grund = passt(buch)
    if not frei:
        print(f"Abgelehnt: {grund}")
        print("KI_MODELLE_STATUS=abgelehnt")
        return 3
    aend = {}
    for k in schluessel:
        alt = buch.get(k) or {}
        if args.ergebnis == "angefangen":
            aend[k] = {**alt, "status": "in_arbeit", "bestaetigt": True, "zeit": jetzt(), "sitzungsHost": host()}
            continue
        if args.ergebnis == "erledigt":
            rest = reste_fuer(k, alt)
            if set(rest) & {FEHLGESCHLAGEN, NICHT_EINGEBAUT}:
                # Beides lässt sich nicht begründen: nichts geprüft bzw. nichts eingebaut.
                print(f"{k}: {rest[0]} – so nicht „erledigt“.")
                print("KI_MODELLE_STATUS=reste")
                return 2
            if rest and not args.rest_begruendet:
                print(f"{k}: noch {len(rest)} Datei(en) mit dem alten Modell: {', '.join(rest[:30])}")
                print("Erst abarbeiten oder mit --rest-begruendet \"<warum>\" melden.")
                print("KI_MODELLE_STATUS=reste")
                return 2
            aend[k] = {**alt, "status": "erledigt", "zeit": jetzt(), "gemeldetVon": host(), "reste": rest,
                       "grund": args.rest_begruendet or args.grund or ""}
            continue
        aend[k] = {**alt, "status": args.ergebnis, "grund": args.grund or alt.get("grund", ""), "zeit": jetzt(), "gemeldetVon": host(),
                   **({"spaeterZahl": alt.get("spaeterZahl", 0) + 1} if args.ergebnis == "spaeter" else {})}
        log(f"{k} nicht eingebaut, Sitzung meldet {args.ergebnis}: {args.grund or 'ohne Grund'}")
    ok, grund = buch_schreiben(aend, f"KI-Modelle: {', '.join(aend)} {args.ergebnis}", passt)
    if not ok:
        log(f"Meldung {args.ergebnis} für {', '.join(aend)} fehlgeschlagen: {grund}")
    print(f"KI_MODELLE_STATUS={'gemeldet' if ok else 'abgelehnt'} {grund}")
    return 0 if ok else 1


def befehl_freigeben(args) -> int:
    """Gibt einen Anspruch zurück (Launcher-Start gescheitert); der Versuchszähler bleibt. Nur ein unbestätigter eigener
    Anspruch: nie einen, dessen Sitzung schon läuft oder fertig gemeldet hat, und nie einen Schlüssel, den es nicht gibt."""
    schluessel = _schluessel_liste(args.schluessel)

    def eigen(b: dict) -> tuple[bool, str]:
        for k in schluessel:
            e = b.get(k) or {}
            if e.get("status") != "in_arbeit" or e.get("bestaetigt") or not ist_eigener(e.get("host")):
                return False, f"{k} ist kein unbestätigter Anspruch dieses Rechners"
        return True, ""

    buch = buch_lesen()
    frei, grund = eigen(buch)
    if not frei:
        print(f"KI_MODELLE_STATUS=unveraendert {grund}")
        return 0
    aend = {k: {**buch[k], "status": "frei", "zeit": jetzt(), "grund": args.grund or "Start gescheitert"} for k in schluessel}
    log(f"Start fehlgeschlagen, Anspruch zurückgegeben ({', '.join(aend)}): {args.grund or 'Start gescheitert'}")
    ok, grund = buch_schreiben(aend, f"KI-Modelle: Anspruch zurückgegeben ({args.grund or 'Start gescheitert'})", eigen)
    print(f"KI_MODELLE_STATUS={'freigegeben' if ok else 'fehler'} {grund}")
    return 0 if ok else 1


def befehl_zuruecksetzen(args) -> int:
    """Löscht Einträge (auch fehler/uebersprungen), damit die Zentrale neu startet."""
    ok, grund = buch_schreiben({k: None for k in _schluessel_liste(args.schluessel)}, "KI-Modelle: Eintrag zurückgesetzt")
    print(f"KI_MODELLE_STATUS={'zurueckgesetzt' if ok else 'fehler'} {grund}")
    return 0 if ok else 1


def main(argv=None) -> int:
    p = argparse.ArgumentParser(description="KI-Modell-Updater der Update-Zentralen")
    u = p.add_subparsers(dest="befehl", required=True)
    for name in ("pruefen", "status", "starten", "fingerabdruck"):
        s = u.add_parser(name)
        s.add_argument("--json", action="store_true")
        s.add_argument("--ohne-holen", action="store_true")
        if name == "starten":
            s.add_argument("--manuell", action="store_true", help="Knopf „Manuell starten“: frischer Katalog, „später“ sofort neu")
    r = u.add_parser("reste", help="Dateien, die das alte Modell noch nennen")
    r.add_argument("--schluessel", required=True)
    r.add_argument("--ref", default="origin/main")
    m = u.add_parser("melden")
    m.add_argument("--schluessel", required=True, help="Buch-Schlüssel, mehrere mit Komma")
    m.add_argument("--ergebnis", required=True, choices=["angefangen", "erledigt", "spaeter", "fehler", "uebersprungen"])
    m.add_argument("--grund", default="")
    m.add_argument("--rest-begruendet", default="")
    m.add_argument("--anspruch", default="", help="Kennung des Anspruchs aus dem Auftrag")
    f = u.add_parser("freigeben")
    f.add_argument("--schluessel", required=True)
    f.add_argument("--grund", default="")
    z = u.add_parser("zuruecksetzen", help="Eintrag löschen, damit die Zentrale neu startet")
    z.add_argument("--schluessel", required=True)
    args = p.parse_args(argv)
    try:
        return {"pruefen": befehl_pruefen, "status": befehl_status, "starten": befehl_starten, "fingerabdruck": befehl_fingerabdruck,
                "reste": befehl_reste, "melden": befehl_melden, "freigeben": befehl_freigeben,
                "zuruecksetzen": befehl_zuruecksetzen}[args.befehl](args)
    except Exception as e:  # die Karte braucht immer eine Statuszeile
        log(f"Fehler bei {args.befehl}: {ursache(e)}")
        ausgeben({"zustand": "fehler", "text": f"KI-Modelle: {e}", "zeilen": [f"Fehler: {e}"]}, False)
        return 1


if __name__ == "__main__":
    sys.exit(main())
