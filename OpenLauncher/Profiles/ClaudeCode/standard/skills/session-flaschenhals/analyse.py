#!/usr/bin/env python3
"""Session-Flaschenhals: misst einen abgeschlossenen Claude-Code-Verlauf (JSONL).

Aufruf:  python analyse.py <--diese | sitzung.jsonl | sitzungs-id | --letzte> [--letzte=N] [--json] [--top N] [--nur-profil]
--diese = die laufende Sitzung (CLAUDE_CODE_SESSION_ID); mit --letzte=N folgt darunter der Vergleich.
Ohne Pfad nimmt --letzte die juengste abgeschlossene Arbeitssitzung (>= 15 min unveraendert, >= 5 Werkzeugaufrufe,
keine Konsolidierung). Eine einzelne Sitzungs-ID wird immer ausgewertet.
Gesucht wird in allen Geschwister-Profilen des aktiven Profils (minimal, standard, strict), denn
massnahmen.json gilt fuer alle drei; --nur-profil beschraenkt auf das aktive Profil.
Subagenten-Verlaeufe (<id>/subagents/*.jsonl): ihre Aufrufe und Fehler zaehlen bei Fehlern und
Massnahmen mit, Dauer und Anzahl stehen im Block Subagenten; Zeittoepfe und Doppelarbeit messen
nur den Hauptverlauf. --json liefert die vollen Befehle hinter Fehlern und Massnahmen-Treffern
(mit --letzte=N als Liste). Liest nur, schreibt nichts.

Zeit wird in drei Toepfe getrennt, damit Franks Antwortzeit nie dem Agenten angelastet wird:
  werkzeug = tool_use -> tool_result      (Laufzeit von Befehlen, Builds, Uploads)
  modell   = tool_result/Prompt -> naechste Assistant-Zeile (Denken + Schreiben)
  mensch   = Wartezeit auf Frank (AskUserQuestion, neuer Prompt, Berechtigungsdialog)
"""
import hashlib
import json
import os
import re
import sys
import time
from collections import Counter, defaultdict
from datetime import datetime

try:  # Stichtage in massnahmen.json sind Berliner Zeit, egal wo das Skript laeuft (Server evtl. UTC)
    from zoneinfo import ZoneInfo
    BERLIN = ZoneInfo("Europe/Berlin")
except Exception:  # ohne tzdata (Windows ohne Paket) oder Python < 3.9: fail-open auf Ortszeit
    BERLIN = None


def _konfig():
    """Aktiver Claude-Code-Profilordner; in Codex/OpenCode fehlt die Variable -> OpenLauncher-Profil."""
    home = os.path.expanduser("~")
    kand = [os.environ.get("CLAUDE_CONFIG_DIR", ""),
            os.path.join(home, ".openlauncher", "claude", "minimal"),  # Hostinger-Server
            os.path.join(home, "proggs", "OpenLauncher", "Profiles", "ClaudeCode", "minimal"),  # Windows
            os.path.join(home, "proggs", "OpenLauncher", "Profiles", "ClaudeCodeMac", "minimal"),  # Mac
            os.path.join(home, ".claude")]

    def hat_verlaeufe(k):
        p = os.path.join(k, "projects")
        try:
            return any(f.endswith(".jsonl") for d in os.listdir(p) if os.path.isdir(os.path.join(p, d))
                       for f in os.listdir(os.path.join(p, d)))
        except OSError:
            return False
    return next((k for k in kand if k and hat_verlaeufe(k)), kand[-1])


PLATTFORM = "windows" if sys.platform.startswith("win") else ("mac" if sys.platform == "darwin" else "linux")


KONFIG = _konfig()
PROJEKTE = os.path.join(KONFIG, "projects")
HIER = os.path.dirname(os.path.abspath(__file__))
SKILL_NAME = "session-flaschenhals"
PROFILE = ("minimal", "standard", "strict")


def _profilordner():
    """Aktives Profil plus Geschwister (minimal/standard/strict desselben Ordners), ausser --nur-profil."""
    k = os.path.normpath(KONFIG)
    if "--nur-profil" in sys.argv or os.path.basename(k) not in PROFILE:
        return [k]
    eltern = os.path.dirname(k)
    return [os.path.join(eltern, p) for p in PROFILE if os.path.isdir(os.path.join(eltern, p, "projects"))] or [k]


PROFILORDNER = _profilordner()


def profil_von(pfad):
    """<profil>/projects/<projekt>/<id>.jsonl -> Profilname."""
    return os.path.basename(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(pfad)))))


def alle_verlaeufe():
    """Hauptverlaeufe aller Projektordner der gelesenen Profile (keine Subagenten)."""
    erg = []
    for k in PROFILORDNER:
        p = os.path.join(k, "projects")
        if not os.path.isdir(p):
            continue
        erg += [os.path.join(p, d, f) for d in os.listdir(p) if os.path.isdir(os.path.join(p, d))
                for f in os.listdir(os.path.join(p, d)) if f.endswith(".jsonl")]
    return erg


_MASSNAHMEN = None


def massnahmen():
    """Einmal je Lauf laden (bei --letzte=40 sonst 41-mal); Einträge ohne id werden übergangen."""
    global _MASSNAHMEN
    if _MASSNAHMEN is None:
        _MASSNAHMEN = [m for m in _massnahmen_laden() if m.get("id")]
    return _MASSNAHMEN


def _massnahmen_laden():
    try:
        with open(os.path.join(HIER, "massnahmen.json"), encoding="utf-8") as f:
            liste = json.load(f).get("massnahmen", [])
        # Massnahmen gelten je Rechner: ohne "plattform" ueberall, sonst nur dort (windows/mac/linux); Text oder Liste
        def plattformen(m):
            p = m.get("plattform", [PLATTFORM])
            return [p] if isinstance(p, str) else p
        return [m for m in liste if PLATTFORM in plattformen(m)]
    except Exception as e:  # kaputte oder fehlende Liste darf die Analyse nicht stoppen
        print(f"(Hinweis: massnahmen.json nicht lesbar: {e})", file=sys.stderr)
        return []


def status_von(mn):
    """status ist Text oder je Plattform ein Objekt {"windows": .., "mac": .., "linux": ..}."""
    s = mn.get("status")
    if isinstance(s, dict):
        s = s.get(PLATTFORM)
    return s or "STATUS FEHLT"


def stichtag_von(datum):
    """datum (ISO, Vorgabe in SKILL.md, oder Profilregel-6-Format) als Berliner Zeit -> Zeitstempel."""
    for form in (None, "%d.%m.%Y %H:%M", "%d.%m.%Y, %H:%M Uhr"):
        try:
            dt = datetime.fromisoformat(datum) if form is None else datetime.strptime(datum, form)
        except ValueError:
            continue
        if dt.tzinfo is None and BERLIN is not None:
            dt = dt.replace(tzinfo=BERLIN)
        return dt.timestamp()
    return None


MENSCH_WERKZEUGE = {"AskUserQuestion", "ExitPlanMode"}
# Lese-/Suchaufrufe zaehlen nie als Fehler oder Aufruf einer Massnahme: ihr Ergebnis ist Quelltext oder Doku,
# in dem die Fehlermeldung woertlich stehen kann (cat jarvis-install.sh, Almanach lesen).
LESE_WERKZEUGE = {"Read", "Grep", "Glob", "NotebookRead", "WebFetch", "WebSearch", "ToolSearch"}
# Nur Befehle, deren Ausgabe Dateiinhalt ist; ls/find bleiben Arbeit (M35 misst ein haengendes ls -t).
# ls zählt als Lesen, nur ls -t (M35, hing am Mac) bleibt Arbeit: Sonst machte ein angehängtes "ls … | head" ein grep im
# Quelltext zum Treffer (Server 19.11.2026, M27: grep in jarvis-install.sh fand den Meldungstext).
# cut, sort, git status u. ä. seit 22.12.2026: "grep … | cut -c1-170" im Quelltext von minute.py zählte sonst als Fehler (M37, M41, M54).
LESE_BEFEHL = re.compile(r"(cat|bat|grep|egrep|rg|head|tail|less|more|wc|nl|awk|cut|sort|uniq|tr|column|jq|diff|stat|file|tree|"
                         r"sed\s+-n|ls(?!\s+-\w*t)|get-content|gc|select-string|sls|type|"
                         r"git\s+(-C\s+\S+\s+)?(grep|log|show|diff|blame|status|ls-files|check-ignore|rev-parse|cat-file))\b", re.I)
# Zählt weder als Lesen noch als Arbeit: Ausgabe, Ordnerwechsel, reine Zuweisungen, Formatierung in PowerShell-Pipes.
NEBENBEFEHL = re.compile(r"(cd|set-location|sl|echo|printf|write-host|write-output|true|export|select-object|where-object|"
                         r"sort-object|measure-object|format-\w+|out-string)\b|[A-Za-z_]\w*=\S*$|\$\w+\s*=\s*\"\"$", re.I)
# Die Maßnahmenliste und die eigene --json-Ausgabe enthalten jede Fehlermeldung wörtlich: Wer sie ausgibt, hat den Fehler nicht.
EIGENE_DATEN = re.compile(r"massnahmen(\.json|_treffer)")
MIN_AUFRUFE = 5      # darunter keine Arbeitssitzung (22.12.2026: 29 der 40 jüngsten waren „Antworte nur mit: ok“)
KONSOLIDIERUNG = '"role":"user","content":"Auftrag vom Flaschenhals-Konsolidierer'
LANG_S = 60          # Werkzeuglauf ab hier = Kandidat fuer Wartezeit
MODELL_LANG_S = 120  # Modellpause ab hier = Kandidat (z. B. langes Denken)


def ts(s):
    try:
        return datetime.fromisoformat(s.replace("Z", "+00:00")).timestamp()
    except Exception:
        return None


def nur_lesen(a):
    """Wie _nur_lesen, je Aufruf nur einmal berechnet: Jede Maßnahme fragt danach."""
    if "_nur_lesen" not in a:
        a["_nur_lesen"] = _nur_lesen(a)
    return a["_nur_lesen"]


def eingabetext(a):
    """Befehl oder ganze Eingabe als Text, je Aufruf nur einmal gebildet."""
    if "_text" not in a:
        a["_text"] = str(a["eingabe"].get("command") or json.dumps(a["eingabe"], ensure_ascii=False))
    return a["_text"]


def eigene_daten(a):
    if "_eigene" not in a:
        a["_eigene"] = bool(EIGENE_DATEN.search(str(a["eingabe"].get("command") or "")))
    return a["_eigene"]


def _nur_lesen(a):
    """Lese-Werkzeug oder Shell-Befehl, dessen Teile alle nur lesen/suchen (cat, grep, git log …)."""
    if a["name"] in LESE_WERKZEUGE:
        return True
    if a["name"] not in ("Bash", "PowerShell"):
        return False
    cmd = str(a["eingabe"].get("command", ""))
    # Text in Anführungszeichen vor dem Zerlegen ausblenden: grep "a\|b" zerfiel sonst an den | im Muster (Server, M27).
    cmd = re.sub(r'"(?:[^"\\]|\\.)*"|\'[^\']*\'', '""', cmd)
    teile = [t.strip(" \t({") for t in re.split(r"&&|\|\||[;|\n]", cmd)]
    teile = [t for t in teile if t and not NEBENBEFEHL.match(t)]
    return bool(teile) and all(LESE_BEFEHL.match(t) for t in teile)


def finde_datei(arg):
    if arg == "--diese":
        arg = os.environ.get("CLAUDE_CODE_SESSION_ID")
        if not arg:
            sys.exit("CLAUDE_CODE_SESSION_ID fehlt (andere CLI?): Sitzungs-ID angeben oder nur --letzte=N nutzen.")
    if arg and os.path.isfile(arg):
        return arg
    if arg and arg != "--letzte":
        treffer = [p for p in alle_verlaeufe() if os.path.basename(p).startswith(arg.replace(".jsonl", ""))]
        if treffer:
            return max(treffer, key=os.path.getmtime)
        sys.exit(f"Verlauf nicht gefunden: {arg} (gesucht unter {', '.join(PROFILORDNER)})")
    return abgeschlossene(1)[0]


def arbeitssitzung(pfad):
    """Mindestens MIN_AUFRUFE Werkzeugaufrufe und keine Konsolidierung: Die liest alle Fehlermeldungen und löst sie zur Probe aus."""
    n = 0
    with open(pfad, encoding="utf-8", errors="replace") as f:
        for l in f:
            if KONSOLIDIERUNG in l:
                return False
            n += l.count('"type":"tool_use"')
            if n >= MIN_AUFRUFE:
                return True
    return False


UEBERSPRUNGEN = 0


def abgeschlossene(n, leer_erlaubt=False):
    """Die n juengsten abgeschlossenen Arbeitssitzungen (>= 15 min unveraendert, > 20 kB)."""
    global UEBERSPRUNGEN
    jetzt = time.time()
    kand = [p for p in alle_verlaeufe() if jetzt - os.path.getmtime(p) > 900 and os.path.getsize(p) > 20000]
    erg = []
    for p in sorted(kand, key=os.path.getmtime, reverse=True):
        if len(erg) == n:
            break
        if arbeitssitzung(p):
            erg.append(p)
        else:
            UEBERSPRUNGEN += 1
    if not erg and not leer_erlaubt:
        sys.exit("Keine abgeschlossene Arbeitssitzung gefunden (alle < 15 min alt, leer oder Konsolidierung).")
    return erg


def befehlsklasse(name, eingabe):
    """Grobe Klasse eines Aufrufs fuer den Sitzungsvergleich: Werkzeug + erstes Programm."""
    cmd = str((eingabe or {}).get("command", "")).strip()
    if not cmd:
        return name
    cmd = re.sub(r"^((cd|set-location|sl)\s+\S+\s*(;|&&)\s*|\$\w+\s*=\s*('[^']*'|\"[^\"]*\"|\S+)\s*;\s*)+", "", cmd, flags=re.I)
    teile = [os.path.basename(x.strip("\"'&()")).lower() for x in re.split(r"[\s;|]+", cmd)[:4]]
    teile = [x for x in teile if x and not x.startswith("-")]
    if not teile:
        return name
    erstes = teile[0]
    if erstes in ("powershell", "pwsh", "python", "python3", "bash", "sh", "node", "&") and len(teile) > 1:
        erstes += " " + teile[1]
    return f"{name}:{erstes}"


def fehlerklasse(txt):
    zeile = next((z for z in txt.splitlines() if z.strip() and not z.startswith("Exit code")), txt)
    return re.sub(r"[0-9a-f]{6,}|\d+|[A-Z]:\\\S+|/\S+/\S+", "#", zeile.strip())[:70]


def text_von(inhalt):
    if isinstance(inhalt, str):
        return inhalt
    if isinstance(inhalt, list):
        return " ".join(b.get("text", "") for b in inhalt if isinstance(b, dict))
    return ""


def schluessel(name, eingabe):
    """Normierte Eingabe fuer Doppelarbeits-Erkennung (Beschreibungen ignorieren)."""
    e = {k: v for k, v in (eingabe or {}).items()
         if k not in ("description", "timeout", "run_in_background")}
    roh = name + json.dumps(e, sort_keys=True, ensure_ascii=False)
    return hashlib.sha1(roh.encode("utf-8")).hexdigest()[:12]


def kurz(name, eingabe, n=90):
    e = eingabe or {}
    for k in ("command", "file_path", "pattern", "skill", "query", "prompt", "url"):
        if k in e:
            return f"{name}: {str(e[k]).strip().splitlines()[0][:n]}" if str(e[k]).strip() else name
    return name


# Eingebettete Bilder (base64) wertet niemand aus. Eine Sitzung mit vielen Bildschirmfotos war 1,1 GB groß, davon 86 % Bilder:
# Der Lauf belegte 4,7 GB und war nach 60 s nicht fertig (27.12.2026).
BILDDATEN = re.compile(rb'"[A-Za-z0-9+/=]{2000,}"')


STUECK = 32 << 20      # Bytes je Teilauftrag
PARALLEL_AB = 80 << 20  # darunter lohnt der Start der Prozesse (~0,5 s) nicht
TEXTRAND = 5000        # so viel Anfang und Ende eines Ergebnisses braucht ergebnis_eintragen
_LAUFEND = {}          # Pfad -> Liste laufender Teilaufträge


def schlank(d):
    """Nur die Felder, die analysiere auswertet: Der Rest (toolUseResult, Denktext) verdoppelt Speicher und Übergabe zwischen Prozessen."""
    inhalt = (d.get("message") or {}).get("content")
    if isinstance(inhalt, list):
        neu = []
        for b in inhalt:
            if isinstance(b, dict) and b.get("type") == "tool_result":
                txt = text_von(b.get("content"))
                b = {"type": "tool_result", "tool_use_id": b.get("tool_use_id"), "is_error": b.get("is_error"), "laenge": len(txt),
                     "content": txt if len(txt) <= 2 * TEXTRAND else txt[:TEXTRAND] + txt[-TEXTRAND:]}
            elif isinstance(b, dict) and d["type"] == "assistant" and b.get("type") != "tool_use":
                b = {"type": b.get("type")}
            neu.append(b)
        inhalt = neu
    elif d["type"] == "assistant":
        inhalt = None
    return {"type": d["type"], "timestamp": d["timestamp"], "isMeta": d.get("isMeta"), "message": {"content": inhalt}}


def lies_stueck(pfad, start, ende):
    """Zeilen, die in [start, ende) beginnen: ([schlanke Zeilen], {tool_use_id: Meldung gescheiterter Hintergrundläufe})."""
    zeilen, gescheitert = [], {}
    # Binär lesen: erst die Bilder weg, dann dekodieren. "replace": die letzte Zeile einer laufenden Sitzung kann mitten in
    # einem Mehrbyte-Zeichen enden.
    with open(pfad, "rb") as f:
        pos = start
        if start:
            f.seek(start - 1)
            pos += len(f.readline()) - 1
        while pos < ende:
            l = f.readline()
            if not l:
                break
            pos += len(l)
            if len(l) > 20000:
                l = BILDDATEN.sub(b'""', l)
            if b"<task-notification>" in l and b"<status>failed" in l:
                for k, t in re.findall(r"<tool-use-id>(\w+)</tool-use-id>.*?<status>failed</status>.*?<summary>(.*?)</summary>", l.decode("utf-8", "replace")):
                    gescheitert[k] = t.replace('\\"', '"')
            try:
                d = json.loads(l.decode("utf-8", "replace"))
            except Exception:
                continue
            if d.get("type") in ("user", "assistant") and d.get("timestamp"):
                zeilen.append(schlank(d))
    return zeilen, gescheitert


def dateien_von(pfad):
    """Hauptverlauf und Subagenten-Verläufe einer Sitzung."""
    sub_dir = os.path.join(pfad[:-6], "subagents")
    subs = [os.path.join(sub_dir, f) for f in sorted(os.listdir(sub_dir)) if f.endswith(".jsonl")] if os.path.isdir(sub_dir) else []
    return [pfad] + subs


def _mit_eltern_enden():
    """Arbeiter beenden sich, wenn die Auswertung hart abgebrochen wird: Unter Windows blieben sonst alle 8 stehen (31.12.2026)."""
    import multiprocessing
    import threading
    eltern = multiprocessing.parent_process()

    def warte():
        eltern.join()
        os._exit(1)
    if eltern:
        threading.Thread(target=warte, daemon=True).start()


def vorladen(pfade):
    """Große Verläufe in mehreren Prozessen lesen (31.12.2026: 9 GB in 67 s, eine Sitzung mit 1112 Subagenten; parallel ~10 s).
    Höchstens 8 Prozesse und die Hälfte der Kerne: Daneben laufen Bauten und andere Sitzungen. Scheitert der Start, liest lies() selbst."""
    dateien = [(d, os.path.getsize(d)) for p in pfade for d in dateien_von(p) if d not in _LAUFEND]
    if sum(g for _, g in dateien) < PARALLEL_AB:
        return
    try:
        from concurrent.futures import ProcessPoolExecutor
        pool = ProcessPoolExecutor(max(1, min(8, (os.cpu_count() or 2) // 2)), initializer=_mit_eltern_enden)
        for d, g in sorted(dateien, key=lambda x: -x[1]):
            _LAUFEND[d] = [pool.submit(lies_stueck, d, s, s + STUECK) for s in range(0, max(g, 1), STUECK)]
        pool.shutdown(wait=False)
    except Exception:
        _LAUFEND.clear()


def lies(pfad):
    """(Zeilen, gescheiterte Hintergrundläufe) eines Verlaufs, aus vorladen() oder direkt."""
    try:
        teile = [t.result() for t in _LAUFEND.pop(pfad, [])]
    except Exception:
        teile = []
    if not teile:
        return lies_stueck(pfad, 0, float("inf"))
    return [z for t in teile for z in t[0]], {k: v for t in teile for k, v in t[1].items()}


def ergebnis_eintragen(a, b, t):
    """tool_result b in den Aufruf a uebernehmen."""
    a["ende"] = t
    txt = text_von(b.get("content"))
    a["fehler"] = bool(b.get("is_error"))  # vom Harness gesetzt: Exit-Code != 0, Edit-Fehlschlag, Ablehnung
    a["ausgabe"] = b.get("laenge", len(txt))
    a["fehlertext"] = re.sub(r"\s+", " ", txt)[:120] if a["fehler"] else ""
    a["fehlertext_lang"] = re.sub(r"\s+", " ", txt)[:600] if a["fehler"] else ""
    a["fehlerklasse"] = fehlerklasse(txt[:600]) if a["fehler"] else ""
    # Anfang und Ende: Gradle & Co. melden den eigentlichen Fehler oft weit hinten (M7, M9, M19).
    a["roh"] = txt if len(txt) <= 4000 else txt[:1000] + "\n…\n" + txt[-3000:]
    a["fehlerroh"] = a["roh"] if a["fehler"] else ""


HINTERGRUND = re.compile(r"ID: (\w+)\b[^\n]*?Output is being written to")
ENDE_FEHLER = re.compile(r"\[exited with code [1-9]\d*\]")


def hintergrund_fehler(start, txt):
    flach = re.sub(r"\s+", " ", txt)
    start.update(fehler=True, fehlertext=flach[-120:], fehlertext_lang=flach[-600:], fehlerklasse="Hintergrundlauf: " + fehlerklasse(txt[-600:]),
                 fehlerroh=start.get("roh") or txt, nur_status=bool(re.search(r"^Minute \d+ · |^Background command", txt.strip())))


def hintergrund_zuordnen(alle):
    """Jeder Lauf über 60 s geht in den Hintergrund; seinen Fehler zeigt erst ein späteres tail/Read der Ausgabedatei. Dieser Text
    gehört zum ursprünglichen Befehl (22.12.2026: roter Gradle-Bau wegen doppelter versionCode fehlte so bei M7)."""
    laeufe = {}
    for a in alle:
        eingabe = json.dumps(a["eingabe"], ensure_ascii=False)
        # Nachschlagen statt je Aufruf alle Läufe zu durchsuchen. Auch ohne erstes Zeichen: In JSON hängt das „n“ von \\n davor.
        kennungen = {w for k in re.findall(r"(\w+)\.output", eingabe) for w in (k, k[1:])} & laeufe.keys() if ".output" in eingabe else ()
        genannt = [laeufe[k] for k in kennungen]
        for start in genannt:
            txt = a.get("roh") or ""
            start["roh"] = (start.get("roh") or "")[:20000] + "\n" + txt
            # Zwei Ausgabedateien in einem Befehl: Welcher Lauf scheiterte, ist offen, also keinen Fehler setzen.
            if ENDE_FEHLER.search(txt) and not start["fehler"] and len(genannt) == 1:
                hintergrund_fehler(start, txt)
            elif start.get("nur_status") and txt.strip() and "minute.py" not in eingabe:
                hintergrund_fehler(start, txt)  # die Statuszeile von minute.py durch die echte Ausgabe ersetzen
            if start["fehler"]:
                start["fehlerroh"] = start["roh"]
        m = HINTERGRUND.search(a.get("roh") or "")
        if m:
            laeufe[m.group(1)] = a


def neuer_aufruf(b, t, quelle):
    return {"name": b.get("name"), "eingabe": b.get("input") or {}, "start": t, "ende": None,
            "fehler": False, "ausgabe": 0, "quelle": quelle}


def ist_reminder(txt):
    # Auch Meldungen fertiger Hintergrundläufe (<task-notification>) sind kein Prompt von Frank.
    return txt.startswith("<") and ("system-reminder" in txt[:40] or txt.startswith("<task-notification>"))


def analysiere(pfad):
    vorladen([pfad])
    haupt, gescheitert = lies(pfad)
    subs = [(os.path.basename(f), lies(f)[0]) for f in dateien_von(pfad)[1:]]

    aufrufe = {}   # id -> dict
    reihenfolge = []
    erste_prompt = ""
    mensch_s = modell_s = 0.0
    lange_modell = []
    nutzer_prompts = 0
    prompt_zeiten = []
    unterbrechungen = 0
    letzte_zeit = None
    letzte_art = None  # 'mensch' wenn das letzte Ereignis auf Frank wartete

    for d in haupt:
        t = ts(d["timestamp"])
        m = d.get("message", {}) or {}
        inhalt = m.get("content")
        if d["type"] == "user":
            ist_ergebnis = isinstance(inhalt, list) and any(
                isinstance(b, dict) and b.get("type") == "tool_result" for b in inhalt)
            if not ist_ergebnis:
                txt = text_von(inhalt)
                if ist_reminder(txt):
                    # Kein Prompt, aber die Ruhe davor verbucht die Schleife unten als Frank/Ruhe:
                    # ab hier zaehlt erst das Modell (sonst doppelt gezaehlt).
                    letzte_zeit, letzte_art = t, "prompt"
                    continue
                if "[Request interrupted" in txt:
                    unterbrechungen += 1
                nutzer_prompts += 1
                if t is not None and not d.get("isMeta"):  # isMeta: eingespeister Skill-Text, kein Prompt von Frank
                    prompt_zeiten.append(t)
                if not erste_prompt:
                    erste_prompt = re.sub(r"\s+", " ", txt)[:160]
                letzte_zeit, letzte_art = t, "prompt"
                continue
            for b in inhalt:
                if not isinstance(b, dict) or b.get("type") != "tool_result":
                    continue
                a = aufrufe.get(b.get("tool_use_id"))
                if not a:
                    continue
                ergebnis_eintragen(a, b, t)
                if a["name"] in MENSCH_WERKZEUGE:
                    mensch_s += max(0.0, t - a["start"])
                letzte_zeit, letzte_art = t, "ergebnis"
        else:
            if letzte_zeit is not None and t is not None:
                pause = t - letzte_zeit
                if pause > 0:
                    modell_s += pause
                    if pause >= MODELL_LANG_S:
                        lange_modell.append((pause, d["timestamp"]))
            for b in inhalt if isinstance(inhalt, list) else []:
                if isinstance(b, dict) and b.get("type") == "tool_use":
                    aufrufe[b["id"]] = neuer_aufruf(b, t, "haupt")
                    reihenfolge.append(b["id"])
            letzte_zeit, letzte_art = t, "assistant"

    # Pausen zwischen Assistant-Ende und naechstem Prompt = mensch (Frank tippt / Sitzung ruht)
    prompt_pausen = 0.0
    vorher = None
    for d in haupt:
        t = ts(d["timestamp"])
        inhalt = (d.get("message") or {}).get("content")
        ist_prompt = d["type"] == "user" and not (isinstance(inhalt, list) and any(
            isinstance(b, dict) and b.get("type") == "tool_result" for b in inhalt))
        if ist_prompt and vorher is not None and t:
            prompt_pausen += max(0.0, t - vorher)
        vorher = t
    mensch_s += prompt_pausen  # Ruhe vor einem neuen Prompt: Frank tippt, Sitzung ruht oder Hintergrundmeldung

    # Subagenten: Aufrufe und Ergebnisse fuer Fehler und Massnahmen (nicht fuer Zeittoepfe/Doppelarbeit)
    sub_reihe = []
    for name, zeilen in subs:
        for d in zeilen:
            t = ts(d["timestamp"])
            inhalt = (d.get("message") or {}).get("content")
            if not isinstance(inhalt, list):
                continue
            for b in inhalt:
                if not isinstance(b, dict):
                    continue
                if d["type"] == "assistant" and b.get("type") == "tool_use" and b.get("id") not in aufrufe:
                    aufrufe[b["id"]] = neuer_aufruf(b, t, name)
                    sub_reihe.append(b["id"])
                elif d["type"] == "user" and b.get("type") == "tool_result":
                    a = aufrufe.get(b.get("tool_use_id"))
                    if a and a["quelle"] == name:
                        ergebnis_eintragen(a, b, t)
    alle = [aufrufe[i] for i in reihenfolge + sub_reihe]
    hintergrund_zuordnen(alle)
    for k, t in gescheitert.items():
        if k in aufrufe and not aufrufe[k]["fehler"]:
            hintergrund_fehler(aufrufe[k], t)

    lang = []
    namen = Counter()
    spannen = []
    for i in reihenfolge:
        a = aufrufe[i]
        namen[a["name"]] += 1
        if a["ende"] and a["start"] and a["name"] not in MENSCH_WERKZEUGE:
            dauer = a["ende"] - a["start"]
            spannen.append((a["start"], a["ende"]))
            if dauer >= LANG_S:
                lang.append((dauer, kurz(a["name"], a["eingabe"])))
    # parallele Aufrufe nicht doppelt zaehlen: Vereinigung der Zeitspannen
    werkzeug_s, ende = 0.0, None
    for s, e in sorted(spannen):
        if ende is None or s > ende:
            werkzeug_s += e - s
            ende = e
        elif e > ende:
            werkzeug_s += e - ende
            ende = e

    # Doppelarbeit
    gruppen = defaultdict(list)
    for i in reihenfolge:
        a = aufrufe[i]
        if a["name"] in ("TodoWrite", "ToolSearch"):
            continue
        gruppen[schluessel(a["name"], a["eingabe"])].append(a)
    doppelt = [(len(v), kurz(v[0]["name"], v[0]["eingabe"]), sum(1 for x in v if x["fehler"]))
               for v in gruppen.values() if len(v) >= 2]
    gelesen = Counter(a["eingabe"].get("file_path") for i in reihenfolge
                      if (a := aufrufe[i])["name"] == "Read")
    mehrfach_gelesen = [(n, p) for p, n in gelesen.items() if p and n >= 3]

    fehler = [a for a in alle if a["fehler"]]
    fehlerklassen = Counter(f"{a['name']}: {a['fehlerklasse']}" for a in fehler)
    langsam = Counter()
    for i in reihenfolge:
        a = aufrufe[i]
        if a["ende"] and a["start"] and a["name"] not in MENSCH_WERKZEUGE and a["ende"] - a["start"] >= LANG_S:
            langsam[befehlsklasse(a["name"], a["eingabe"])] += a["ende"] - a["start"]

    # Subagenten
    sub_info = []
    for name, zeilen in subs:
        tz = [ts(z["timestamp"]) for z in zeilen if ts(z["timestamp"])]
        n_tools = sum(1 for z in zeilen if z["type"] == "assistant" for b in
                      ((z.get("message") or {}).get("content") or []) if isinstance(b, dict) and b.get("type") == "tool_use")
        sub_info.append((name, (max(tz) - min(tz)) if tz else 0, n_tools))

    zeiten = [ts(d["timestamp"]) for d in haupt if ts(d["timestamp"])]
    gesamt = (max(zeiten) - min(zeiten)) if zeiten else 0

    # Eigenaufwand: vom ersten Aufruf dieses Skills bis zur letzten Zeile vor dem nächsten echten Prompt (sonst Sitzungsende).
    # Ohne die Kappung zählten spätere Nachträge und Franks Pausen mit (Mac 19.11.2026: Mittel 40 min, max 172 min).
    eigen = next((a["start"] for i in reihenfolge if (a := aufrufe[i])["name"] == "Skill"
                  and str(a["eingabe"].get("skill", "")).endswith(SKILL_NAME)), None)
    eigen_s = 0
    if eigen and zeiten:
        naechster = min((p for p in prompt_zeiten if p > eigen), default=None)
        ende = max((z for z in zeiten if naechster is None or z < naechster), default=eigen)
        eigen_s = max(0.0, ende - eigen)

    # Treffer je Massnahme (fuer die Wirkungspruefung vorher/nachher). Grundsatz (Frank, 19.11.2026):
    # Praezision vor Vollstaendigkeit, im Zweifel nicht zaehlen; Fehlalarme loesen falsche Ruecknahmen aus.
    m_treffer, m_details = {}, {}
    # Fehler mit Treffer einer Massnahme (werkzeug/fehler_am_aufruf beachtet) im Bericht als [bekannt: Mxx] markieren:
    # dann diese verbessern statt eine neue anlegen (19.12.2026: M85 doppelte M31, M84 M62, M60 M7).
    bekannt, auswahl = {}, {}
    for mn in massnahmen():
        try:
            fr = re.compile(mn["fehler_regex"]) if mn.get("fehler_regex") else None
            ar = re.compile(mn["aufruf_regex"]) if mn.get("aufruf_regex") else None
        except re.error:
            continue
        wz = mn.get("werkzeug")
        wz = set(wz) if isinstance(wz, list) else set(wz.split("|")) if wz else None  # "Bash|PowerShell" = beide

        # An einen bestimmten Aufruf gebundene Massnahmen (M71: git pull) bleiben auch neben einem Zugriff auf die Liste messbar.
        eng = bool(ar and ar.pattern != "." and (mn.get("fehler_am_aufruf") or mn.get("auch_ohne_fehlerstatus")))

        # werkzeug-Filter gilt immer; Lese-/Suchaufrufe zaehlen nie (Treffer im Quelltext), ausser die Massnahme
        # betrifft den Suchbefehl selbst (auch_lesebefehle, z. B. M36: grep --include=*.kt in zsh). Viele Massnahmen teilen
        # sich denselben Filter: einmal je Sitzung bilden (31.12.2026: 70 Massnahmen x 60.000 Aufrufe = 28 s).
        filter_ = (frozenset(wz or ()), eng, bool(mn.get("auch_lesebefehle")))
        if filter_ not in auswahl:
            auswahl[filter_] = [a for a in alle if (not wz or a["name"] in wz) and (eng or not eigene_daten(a))
                                and (mn.get("auch_lesebefehle") or not nur_lesen(a))]
        im_werkzeug = auswahl[filter_]
        passend = [a for a in im_werkzeug if ar.search(eingabetext(a))
                   and eingabetext(a).count("\n") + 1 >= mn.get("min_zeilen", 0)] if ar else []
        # fehler_am_aufruf: nur Fehler genau der Aufrufe zählen, die auf aufruf_regex passen. Sonst zählt z. B. jede
        # berechtigte Bump-Sperre des Hooks als Fehler gegen jede Ausnahme mit demselben Text.
        # Ohne aufruf_regex gibt es nichts zu koppeln (sonst stünde still 0 F da).
        gekoppelt = bool(mn.get("fehler_am_aufruf") and ar)
        if mn.get("auch_ohne_fehlerstatus"):
            # Zeitlimit-Meldungen tragen is_error=False: alle Ergebnisse durchsuchen, aber nur der passenden Aufrufe
            quelle = passend if ar else im_werkzeug
            feld = "roh"
        else:
            quelle = [a for a in (passend if gekoppelt else im_werkzeug) if a["fehler"]]
            feld = "fehlerroh"
        treffer = []
        for a in quelle:
            mt = fr.search(a.get(feld) or "") if fr else None
            if mt:
                bekannt.setdefault(id(a), []).append(mn["id"])
                txt = a.get(feld) or ""
                treffer.append({"quelle": a["quelle"], "werkzeug": a["name"],
                                "befehl": a["eingabe"].get("command") or a["eingabe"],
                                "auszug": re.sub(r"\s+", " ", txt[max(0, mt.start() - 120):mt.end() + 120])})
        m_treffer[mn["id"]] = (len(treffer), len(passend))
        if treffer:
            m_details[mn["id"]] = treffer

    def fkurz(a, n=60):
        return ("" if a["quelle"] == "haupt" else "[sub] ") + kurz(a["name"], a["eingabe"], n)
    return {
        "datei": pfad, "profil": profil_von(pfad), "auftrag": erste_prompt, "gesamt_s": gesamt,
        "beginn": min(zeiten) if zeiten else 0,
        "eigen_s": eigen_s, "massnahmen": m_treffer, "massnahmen_treffer": m_details,
        "werkzeug_s": werkzeug_s, "modell_s": modell_s, "mensch_s": mensch_s,
        "aufrufe": len(reihenfolge), "sub_aufrufe": len(sub_reihe), "werkzeuge": namen.most_common(8),
        "nutzer_prompts": nutzer_prompts, "unterbrechungen": unterbrechungen,
        "lange_werkzeuge": sorted(lang, reverse=True), "lange_modell": sorted(lange_modell, reverse=True),
        "doppelt": sorted(doppelt, reverse=True), "mehrfach_gelesen": sorted(mehrfach_gelesen, reverse=True),
        "fehler": [(fkurz(a), a["fehlertext"] + (f"  [bekannt: {', '.join(bekannt[id(a)])}]" if id(a) in bekannt else ""))
                   for a in fehler],
        "fehler_befehle": [{"quelle": a["quelle"], "werkzeug": a["name"],
                            "befehl": a["eingabe"].get("command") or a["eingabe"],
                            "fehler": a["fehlertext_lang"]} for a in fehler],
        "fehlerklassen": fehlerklassen.most_common(), "langsam_klassen": dict(langsam),
        "doppelt_klassen": [kurz(v[0]["name"], v[0]["eingabe"], 60) for v in gruppen.values() if len(v) >= 2],
        "grosse_ausgaben": sorted(((a["ausgabe"], kurz(a["name"], a["eingabe"], 60)) for i in reihenfolge
                                  if (a := aufrufe[i])["ausgabe"] > 15000), reverse=True),
        "subagenten": sub_info,
    }


def m(s):
    return f"{s/60:.1f} min" if s >= 90 else f"{s:.0f} s"


def bericht(r, top):
    z = [f"# Sitzung {os.path.basename(r['datei'])[:-6][:8]}  ({m(r['gesamt_s'])} gesamt, Profil {r['profil']})",
         f"Auftrag: {r['auftrag']}",
         f"Zeit: Werkzeug {m(r['werkzeug_s'])} · Modell {m(r['modell_s'])} · Frank/Ruhe {m(r['mensch_s'])}",
         f"Aufrufe: {r['aufrufe']} ({', '.join(f'{n} {c}' for n, c in r['werkzeuge'])})"
         + (f" + {r['sub_aufrufe']} in Subagenten" if r["sub_aufrufe"] else "")
         + f"; Prompts {r['nutzer_prompts']}, Unterbrechungen {r['unterbrechungen']}"]
    def block(titel, eintraege, fmt):
        if eintraege:
            z.append(f"\n## {titel}")
            z.extend(fmt(e) for e in eintraege[:top])
            if len(eintraege) > top:
                z.append(f"  … {len(eintraege) - top} weitere")
    block("Lange Werkzeugläufe (≥60 s)", r["lange_werkzeuge"], lambda e: f"- {m(e[0])}  {e[1]}")
    block("Lange Modellpausen (≥120 s)", r["lange_modell"], lambda e: f"- {m(e[0])}  vor {e[1][11:19]}")
    block("Fehler", r["fehler"], lambda e: f"- {e[0]}  →  {e[1]}")
    block("Wiederholte identische Aufrufe", r["doppelt"],
          lambda e: f"- {e[0]}×  {e[1]}" + (f"  ({e[2]}× Fehler)" if e[2] else ""))
    block("Dateien ≥3× gelesen", r["mehrfach_gelesen"], lambda e: f"- {e[0]}×  {e[1]}")
    block("Große Ausgaben (>15k Zeichen, Kontextlast)", r["grosse_ausgaben"], lambda e: f"- {e[0]//1000}k  {e[1]}")
    block("Subagenten", r["subagenten"], lambda e: f"- {e[0][:28]}  {m(e[1])}, {e[2]} Aufrufe")
    block("Treffer bekannter Maßnahmen (Fehler / Aufrufe)", [(k, v) for k, v in r["massnahmen"].items() if any(v)],
          lambda e: f"- {e[0]}: {e[1][0]} Fehler, {e[1][1]} Aufrufe")
    if r["eigen_s"]:
        z.append(f"\nFrüherer Lauf dieses Skills in der Sitzung: {m(r['eigen_s'])} bis Sitzungsende")
    return "\n".join(z)


def vergleich(berichte, top):
    """Mehrere Sitzungen: was kommt in >= 2 Sitzungen vor (wiederkehrend) und was nur einmal."""
    n = len(berichte)
    profile = Counter(r["profil"] for r in berichte)
    z = [f"# Vergleich der {n} jüngsten abgeschlossenen Sitzungen "
         f"(Profile: {', '.join(f'{p} {k}' for p, k in profile.most_common())}; gelesen: "
         f"{', '.join(os.path.basename(p) for p in PROFILORDNER)}"
         + (f"; {UEBERSPRUNGEN} ohne Arbeit oder Konsolidierung übersprungen" if UEBERSPRUNGEN else "") + ")"]
    for r in berichte[:5]:
        z.append(f"- {os.path.basename(r['datei'])[:8]}  {m(r['gesamt_s'])}  W {m(r['werkzeug_s'])} · "
                 f"M {m(r['modell_s'])} · F {m(r['mensch_s'])}  {r['aufrufe']} Aufr., "
                 f"{len(r['fehler'])} Fehler  | {r['auftrag'][:60]}")
    if n > 5:
        z.append(f"  … {n - 5} ältere Sitzungen nur in der Auswertung unten")
    def wiederkehrend(schl):
        sitz, summe = Counter(), Counter()
        for r in berichte:
            werte = r[schl]
            paare = werte.items() if isinstance(werte, dict) else (
                (k, 1) for k in werte) if werte and not isinstance(werte[0], (list, tuple)) else werte
            gesehen = set()
            for k, v in paare:
                summe[k] += v
                if k not in gesehen:
                    sitz[k] += 1
                    gesehen.add(k)
        return sorted(((sitz[k], summe[k], k) for k in sitz if sitz[k] >= 2), reverse=True)
    for titel, schl, fmt in (
            ("Fehlerklassen in ≥2 Sitzungen", "fehlerklassen", lambda s, v, k: f"- {s} Sitz., {v}×  {k}"),
            ("Langsame Befehlsklassen in ≥2 Sitzungen", "langsam_klassen", lambda s, v, k: f"- {s} Sitz., {m(v)}  {k}"),
            ("Doppelaufrufe in ≥2 Sitzungen", "doppelt_klassen", lambda s, v, k: f"- {s} Sitz.  {k}")):
        w = wiederkehrend(schl)
        z.append(f"\n## {titel}")
        z.extend(fmt(*e) for e in w[:top]) if w else z.append("- keine")
    # Sperren unserer Hooks: 17 von 21 (12.12.2026) und 5 von 5 (22.12.2026) waren Fehlalarme, jeder kostet eine Neuausgabe.
    sperren = Counter()
    mit_sperre = 0
    for r in berichte:
        grund = [re.sub(r"^\w+:\w+ hook error:\s*", "", f["fehler"])[:60] for f in r["fehler_befehle"] if "hook error" in f["fehler"][:60]]
        sperren.update(grund)
        mit_sperre += bool(grund)
    if sperren:
        z.append(f"\n## Hook-Sperren: {sum(sperren.values())} in {mit_sperre} Sitzungen (Befehle in --json; Fehlalarm → Hook schärfen)")
        z.extend(f"- {k}×  {g}" for g, k in sperren.most_common(top))
    z.append("\n## Wirkung der Maßnahmen (Sitzungen mit Treffer / Fehler / Aufrufe)")
    if BERLIN is None and PLATTFORM != "windows":  # Windows-PC laeuft ohnehin in Berliner Zeit
        z.append("- (Hinweis: zoneinfo/tzdata fehlt, Stichtage als Ortszeit gelesen)")
    liste = massnahmen()
    still, unmessbar = [], []
    for mn in liste:
        titel = str(mn.get("titel", ""))[:50]
        status = status_von(mn)
        if mn.get("messbar") is False:
            unmessbar.append(mn.get("id", "?"))
            continue
        datum = str(mn.get("datum", "")).strip()
        stichtag = stichtag_von(datum)
        if stichtag is None:
            z.append(f"- {mn.get('id', '?')} DATUM UNLESBAR ({datum!r}): nicht gemessen, in massnahmen.json berichtigen")
            continue
        def summe(teil):
            t = [r["massnahmen"].get(mn["id"], (0, 0)) for r in teil]
            return f"{sum(1 for x in t if any(x))}/{len(teil)} Sitz., {sum(x[0] for x in t)} F, {sum(x[1] for x in t)} A"
        vor = [r for r in berichte if r["beginn"] < stichtag]
        nach = [r for r in berichte if r["beginn"] >= stichtag]
        hinweis = "  ← status in massnahmen.json nachtragen" if status == "STATUS FEHLT" else ""
        tn = [r["massnahmen"].get(mn["id"], (0, 0)) for r in nach]
        f_alle = sum(x[0] for x in tn) + sum(r["massnahmen"].get(mn["id"], (0, 0))[0] for r in vor)
        if not hinweis and status == "aktiv" and not sum(x[0] for x in tn) and sum(1 for x in tn if any(x)) >= 10:
            hinweis = "  ← Kandidat wirkt"
        if not (hinweis or f_alle):  # ohne Fehler und ohne Handlungsbedarf: nur gezaehlt
            still.append(mn.get("id", "?"))
            continue
        z.append(f"- {mn.get('id', '?')} [{status}] vorher {summe(vor)} · nachher {summe(nach)}  | {titel}{hinweis}")
    if still:
        z.append(f"- ohne Fehler, kein Handlungsbedarf ({len(still)}): {' '.join(still)}")
    if unmessbar:
        z.append(f"- nur von Hand prüfbar ({len(unmessbar)}): {' '.join(unmessbar)}  (Zahlen je Maßnahme: --json)")
    if not liste:
        z.append("- keine Maßnahmen eingetragen")
    eigen = [r["eigen_s"] for r in berichte if r["eigen_s"]]
    if eigen:
        z.append(f"\nEigenaufwand frühere Läufe: {len(eigen)}×, Mittel {m(sum(eigen)/len(eigen))}, max {m(max(eigen))}")
    gesamt = sum(r["gesamt_s"] for r in berichte) or 1
    z.append(f"\nAnteile gesamt: Werkzeug {100*sum(r['werkzeug_s'] for r in berichte)/gesamt:.0f} % · "
             f"Modell {100*sum(r['modell_s'] for r in berichte)/gesamt:.0f} % · "
             f"Frank/Ruhe {100*sum(r['mensch_s'] for r in berichte)/gesamt:.0f} %")
    return "\n".join(z)


if __name__ == "__main__":
    t0 = time.time()
    top = 8
    mehrere = 0
    args = []
    argv = sys.argv[1:]
    i = 0
    while i < len(argv):
        a = argv[i]
        if a.startswith("--top="):
            top = int(a.split("=", 1)[1])
        elif a == "--top" and i + 1 < len(argv) and argv[i + 1].isdigit():
            top = int(argv[i + 1])
            i += 1
        elif a.startswith("--letzte="):
            mehrere = int(a.split("=", 1)[1])
        elif a == "--letzte" and i + 1 < len(argv) and argv[i + 1].isdigit():
            mehrere = int(argv[i + 1])
            i += 1
        elif a not in ("--alle-profile", "--nur-profil"):  # --alle-profile ist Standard
            args.append(a)
        i += 1
    als_json = "--json" in args
    if mehrere:
        # Die gewünschte Sitzung (--diese oder ID) zuerst, auch bei --json. Fehlt die ID in der Umgebung (Codex, OpenCode) oder gibt es
        # keine andere Arbeitssitzung, bleibt der jeweils andere Teil trotzdem nutzbar.
        ziel = next((a for a in args if a not in ("--json", "--letzte")), None)
        ohne_id = ziel == "--diese" and not os.environ.get("CLAUDE_CODE_SESSION_ID")
        eigene = finde_datei(ziel) if ziel and not ohne_id else None
        andere = [p for p in abgeschlossene(mehrere, leer_erlaubt=bool(eigene)) if p != eigene]
        vorladen(([eigene] if eigene else []) + andere)
        eigene = analysiere(eigene) if eigene else None
        berichte = [analysiere(p) for p in andere]
        if als_json:
            print(json.dumps(([eigene] if eigene else []) + berichte, ensure_ascii=False, indent=1, default=str))
            sys.exit(0)
        kopf = bericht(eigene, top) + "\n\n" if eigene else "(Keine Sitzungs-ID in der Umgebung: nur Vergleich)\n\n" if ohne_id else ""
        txt = kopf + (vergleich(berichte, top) if berichte else "Kein Vergleich möglich: keine andere abgeschlossene Arbeitssitzung.")
    else:
        ziel = next((a for a in args if a != "--json"), "--letzte")
        r = analysiere(finde_datei(ziel))
        if als_json:
            print(json.dumps(r, ensure_ascii=False, indent=1, default=str))
            sys.exit(0)
        txt = bericht(r, top)
    print(txt)
    print(f"\n(Eigenaufwand: {time.time() - t0:.1f} s Laufzeit, {len(txt)} Zeichen ≈ {len(txt)//4} Tokens)")
