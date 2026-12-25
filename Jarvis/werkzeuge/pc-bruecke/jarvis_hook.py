"""Claude-Code-Hook für Programmieraufträge von Jarvis (nur in Sitzungen, die OpenLauncher --jarvis-auftrag gestartet hat).

Der OpenLauncher hängt diesen Hook nur an Jarvis-Sitzungen (über --settings) und setzt JARVIS_AUFTRAG_ID. Ohne die Variable
endet der Hook sofort ohne Ausgabe: In normalen Sitzungen passiert nie etwas.

Aufruf: python jarvis_hook.py <post|frage|stop|puls|warte|fehlschlag> (macOS: python3), die Hook-Eingabe kommt als JSON auf stdin.
  melde  Kein Hook: python jarvis_hook.py melde <laeuft|fertig|fehler> "<Satz>" meldet aus einer Sitzung ohne Hooks (Codex CLI
         mit Sol 6.2, gestartet mit OpenLauncher --cli codex) einen Schritt an Jarvis.
Eine Datei für Windows und macOS; der Mac-Start (OpenLauncherMac --jarvis-auftrag) setzt dieselben Hooks.
OpenCode (Sol 6.2, OpenLauncher --cli opencode) hat keine Claude-Hooks: Das Plugin opencode-setup/plugins/jarvis-auftrag.js ruft
post, puls, frage, stop und warte mit derselben Eingabe auf (Werkzeugnamen wie bei Claude, statt transcript_path die Liste
„texte“ mit den Zwischentexten der KI) und setzt JARVIS_CLI=opencode und JARVIS_ELTERN_PID (der OpenCode-Prozess für den Warter).
  post   PostToolUse (alle Werkzeuge) und PostToolUseFailure (Bash|PowerShell, nur dort stehen fehlgeschlagene Befehle).
         Läuft async. Neue Zwischentexte der KI (aus dem Transkript) gehen sofort als eigene Meldung raus, dazu Advisor,
         Skills und Agenten; geänderte Dateien, Bau, Commit/Push und adb install werden gedrosselt:
         höchstens eine Meldung je DROSSEL_S, Fehler sofort. Lesen und Suchen meldet niemand (anderer Matcher).
  frage  PreToolUse (AskUserQuestion): schickt Fragen und Optionen an Jarvis. Windows-Terminal (Vorgabe vom 07.11.2026): Der
         Hook antwortet sofort mit „ask“ (Dialog am Rechner sofort, Frist im Fragetext), der abgekoppelte frage-warter holt
         Franks Antwort aus Jarvis und tippt sie ein; nach FRAGE_WARTEN_S tippt er „selbst entscheiden“ (auch beim Review).
         Sonst (Server, OpenCode, macOS) wie folgt: wartet bis FRAGE_WARTEN_S auf Franks Antwort und gibt sie an Claude zurück. Tippt Frank in Jarvis „In der Claude-App beantworten“, gibt der Hook frei, und der
         normale Dialog erscheint (auch per Remote Control). Kommt bis zum Ablauf keine Antwort oder ist Jarvis nicht
         erreichbar, antwortet der Hook selbst (ohne_antwort: selbst entscheiden, auch über ein Review), denn ein offener
         Dialog ließe die Sitzung stehen (Franks Vorgabe vom 23.10.2026: nie). Solange der Hook wartet, zeigt die
         Claude-App „Running PreToolUse hooks 1 of 2“ und nimmt keine Antwort an: Claude Code öffnet seinen Dialog erst nach dem Hook.
         Jeder Ausgang geht als stand „frage_status“ an Jarvis (beantwortet, am_pc, erledigt), damit die Frage dort
         überall als erledigt gilt, auch wenn sie am Rechner beantwortet wurde (post erkennt das am AskUserQuestion-Ergebnis).
  puls   PreToolUse (alle Werkzeuge, async): Lebenszeichen für die drehende Anzeige im Jarvis-Chat, höchstens alle PULS_S.
  stop   Stop: meldet den Zwischenstand (letzte Nachricht). Endet sie mit einer Frage, wartet der Hook auf Franks Antwort und
         lässt Claude damit weiterarbeiten (decision block). Liegen Nachträge zu diesem Auftrag bereit, gehen sie danach
         ebenso als decision block in dieselbe Sitzung.
  fehlschlag  StopFailure (Claude Code ab 2.1.x, Feld „error“): Der Zug endete an einem API-Fehler statt mit Stop. Ein
         Anmeldefehler (ANMELDE_FEHLER, etwa „Login expired · Please run /login“) geht als stand „anmeldung“ an Jarvis, jeder
         andere API-Fehler als „stoerung“. Ausgabe und Exit-Code ignoriert Claude Code.
  warte  SessionStart und Stop mit asyncRewake: wartet im Hintergrund am Relay auf Nachträge zu diesem Auftrag (höchstens
         einer je Auftrag, bis WARTER_MAX_S oder bis die Claude-Sitzung endet) und weckt die Sitzung mit Exit 2 und dem
         Nachtrag, auch wenn sie gerade nichts tut. Jeder Nachtrag geht genau einmal hinein (nachtrag_id im Zustand) und
         wird mit stand „nachtrag“ quittiert; erst dann nimmt der Relay ihn aus der Warteschlange.
         Dazu prüft er bei jeder Runde (höchstens alle 25 s, nur eine Datei lesen) das Transkript auf API-Fehler: Steht die
         Sitzung an einem Anmeldefehler, läuft weder ein Werkzeug- noch der Stop-Hook, nur noch er (Vorfall vom 21.10.2026:
         „Login expired“ um 10:41, gemeldet erst nach Franks /login um 11:01).

Lokale Sitzungen (am Rechner direkt gestartet, nicht über Jarvis): Die Claude-Code-Profile des OpenLaunchers rufen in jeder
Sitzung python jarvis_hook.py lokal <art> auf. In Jarvis-Sitzungen (JARVIS_AUFTRAG_ID gesetzt) und ohne interaktive CLI
(claude -p, SDK) endet das sofort. Sonst bekommt die Sitzung eine feste Nummer aus ihrer session_id (lokale_nummer, gleich
auch nach --resume) und meldet wie ein Jarvis-Auftrag, mit dem Feld „lokal“ (Name, Ordner, Rechner, Claude-App-Link).
Abweichungen (Franks Vorgabe vom 24.12.2026, ersetzt die vom 24.10.2026): Rückfragen einer am Rechner gestarteten Sitzung
bleiben am Rechner und gehen nie an Jarvis, weder Auswahlfragen (frage: nur der Dialog dort, mit Frist, wo der Frage-Warter
tippen kann) noch freie Fragen am Zugende (stop: nur der stille Bericht). Rückfragen am Handy gibt es allein für Aufträge, die
Jarvis gestartet hat. Stop läuft async. prompt
(UserPromptSubmit) zeigt in Jarvis, was am Rechner eingegeben wurde. Entfernt Frank die Sitzung in Jarvis, antwortet der
Relay „entfernt“: Die Marke entfernt-<Nummer> lässt danach jeden Hook still enden; die Sitzung selbst läuft weiter.
Sitzungen ohne diese Hooks (vor dem Update gestartet) liest jarvis_lokal.py über das Sitzungsregister nur mit.

Anmeldung: Ein Anmeldefehler sperrt den Auftrag in Jarvis („Anmeldung erforderlich“), bis die Sitzung beweist, dass sie
wieder arbeitet: „Login successful“ von /login im Transkript, ein Werkzeug oder ein Stop, das nach dem Fehler begann. Dann
geht stand „anmeldung_ok“ (bzw. „weiter“ nach einer Störung) an Jarvis. Tokens und Zugangsdaten liest der Hook nie.

Wege: Relay https://<host>/pc/meldung und /pc/antwort mit dem Geräte-Token aus ~/SK/Jarvis/relay.properties, nur IPv4
(auf diesem Netz hängt IPv6 zeitweise, siehe bugs/desktop/dotnet-httpclient-ipv6-haenger.md).
Protokoll: %LOCALAPPDATA%/JarvisPcBruecke/hook.log, macOS ~/Library/Logs/JarvisPcBruecke/hook.log
"""
from __future__ import annotations

import json
import os
import re
import socket
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import hashlib
import uuid
from pathlib import Path

AUFTRAG = os.environ.get("JARVIS_AUFTRAG_ID", "").strip()
# Am Rechner gestartete Sitzung (siehe Kopf): setze_auftrag(lokale_nummer(session_id)), dazu ihre Angaben für Jarvis.
LOKAL = False
LOKAL_INFO: dict = {}
# Gesetzt vom OpenCode-Plugin: Diese Sitzung ist kein Claude Code und beweist nichts über die Claude-Anmeldung des Rechners.
FREMDE_CLI = os.environ.get("JARVIS_CLI", "").strip()
START = time.time()        # Beginn dieses Hooks: Nur was danach begann, beweist eine wieder gültige Anmeldung
# Werte des Felds „error“ (Transkript und StopFailure, Claude Code 2.1.306), die heißen: hier ist niemand gültig angemeldet.
ANMELDE_FEHLER = {"authentication_failed", "oauth_org_not_allowed", "account_on_hold", "verification_required"}
DROSSEL_S = 20
FRAGE_WARTEN_S = 300      # Franks Wahl vom 18.10.2026: höchstens fünf Minuten nur in Jarvis
# Werkzeugbau-Aufträge (Nummer beginnt mit W0, die 0 kommt in normalen Nummern nie vor): Die 150 Sekunden zählt das Handy ab der Anzeige.
# Hier nur das Sicherheitsnetz, falls das Handy aus ist. Alle anderen Aufträge bleiben bei fünf Minuten.
WERKZEUGBAU_WARTEN_S = 900


def frage_warten_s(nummer: str) -> int:
    return WERKZEUGBAU_WARTEN_S if nummer.startswith("W0") else 300


FRAGE_WARTEN_S = frage_warten_s(AUFTRAG)
PULS_S = 10               # Lebenszeichen höchstens so oft
MAX_TEXT = 4000           # so lang darf eine Zwischenmeldung werden (sichtbar gekürzt, siehe kuerze)
MAX_BERICHT = 60000       # der Abschlussbericht am Zugende („info“); früher galt auch hier 4000 und er endete mitten im Wort
GEKUERZT = "… [gekürzt, der vollständige Text steht in der Sitzung]"
if os.environ.get("LOCALAPPDATA"):
    ORDNER = Path(os.environ["LOCALAPPDATA"]) / "JarvisPcBruecke"
elif sys.platform == "darwin":
    ORDNER = Path.home() / "Library" / "Logs" / "JarvisPcBruecke"
else:
    ORDNER = Path.home() / "JarvisPcBruecke"
PROTOKOLL = ORDNER / "hook.log"
ZUSTAND = ORDNER / f"hook-{AUFTRAG or 'ohne'}.json"


def schreib(text: str) -> None:
    try:
        ORDNER.mkdir(parents=True, exist_ok=True)
        # Wie bruecke.log: ab 1 MB eine Generation zurück, sonst wächst das Protokoll mit jeder Meldung ohne Grenze.
        if PROTOKOLL.exists() and PROTOKOLL.stat().st_size > 1024 * 1024:
            os.replace(PROTOKOLL, PROTOKOLL.with_name("hook.log.alt"))
        with PROTOKOLL.open("a", encoding="utf-8") as f:
            f.write(f"{time.strftime('%Y-%m-%d %H:%M:%S')} [{AUFTRAG}] {text}\n")
    except Exception:
        pass


# IPv4 first with a race against block addresses of filtering resolvers (jarvis_netz.py); fallback: IPv4 only as before,
# because getaddrinfo otherwise returns IPv6 first and the connection hangs until the timeout.
_original = socket.getaddrinfo


def _nur_ipv4(host, port, family=0, *args, **kwargs):
    return _original(host, port, socket.AF_INET, *args, **kwargs)


try:
    import jarvis_netz
    jarvis_netz.einrichten()
except Exception:
    socket.getaddrinfo = _nur_ipv4


def zugang() -> tuple[str, str]:
    werte = {}
    for zeile in (Path.home() / "SK" / "Jarvis" / "relay.properties").read_text(encoding="utf-8").splitlines():
        m = re.match(r"^\s*([^#=]+?)\s*=\s*(.*)$", zeile)
        if m:
            werte[m.group(1)] = m.group(2).strip()
    return werte["host"], werte["token"]


def rufe(pfad: str, daten: dict | None = None, zeitlimit: float = 5) -> tuple[int, dict]:
    host, token = zugang()
    anfrage = urllib.request.Request(f"https://{host}{pfad}", method="POST" if daten is not None else "GET",
                                     headers={"X-Jarvis-Token": token, "Content-Type": "application/json; charset=utf-8"},
                                     data=json.dumps(daten, ensure_ascii=False).encode("utf-8") if daten is not None else None)
    try:
        with urllib.request.urlopen(anfrage, timeout=zeitlimit) as antwort:
            roh = antwort.read().decode("utf-8")
            return antwort.status, (json.loads(roh) if roh.strip() else {})
    except urllib.error.HTTPError as fehler:
        return fehler.code, {}


_RECHNER = []


def rechner() -> str:
    """Derselbe Name, mit dem sich die Brücke beim Relay meldet (X-Jarvis-Rechner)."""
    if not _RECHNER:
        _RECHNER.append(_rechnername())
    return _RECHNER[0]


def _rechnername() -> str:
    if os.environ.get("JARVIS_RECHNER"):
        return os.environ["JARVIS_RECHNER"]
    if os.name == "nt":
        return os.environ.get("COMPUTERNAME") or socket.gethostname()
    if sys.platform == "darwin":
        import subprocess
        try:
            return subprocess.run(["scutil", "--get", "ComputerName"], capture_output=True, text=True, timeout=5).stdout.strip() or "Mac"
        except Exception:
            pass
    return socket.gethostname()


def kuerze(text: str, grenze: int) -> str:
    """Höchstens [grenze] Zeichen, nie ein unmarkiertes Satzfragment: am letzten Zeilen-, Satz- oder Wortende, dahinter GEKUERZT.
    Gleiche Regel wie ProgrammierAbschluss.kuerzen in der App."""
    if len(text) <= grenze:
        return text
    platz = max(1, grenze - len(GEKUERZT) - 2)
    kopf = text[:platz]
    mindestens = platz * 6 // 10
    satz = max((m.end() for m in re.finditer(r"[.!?](?=\s)", kopf)), default=-1)
    schnitt = max(kopf.rfind("\n"), satz)
    if schnitt < mindestens:
        schnitt = kopf.rfind(" ")
    if schnitt < mindestens:
        schnitt = platz
    return kopf[:schnitt].rstrip() + "\n" + GEKUERZT


def installweg(befehl: str) -> str:
    """Wie adb installiert: „ (Tunnel)“ über den WireGuard-Tunnel (10.8.0.0/24 oder die Adresse in ~/.adb-wlan-tunnel-ip, wie
    Werkzeuge/adb-wlan), „ (WLAN)“ bei einer anderen privaten Adresse, „ (Kabel)“ bei einer Seriennummer; ohne -s (oder über
    Variablen) oder bei einer unbekannten Adresse bleibt der Weg offen."""
    # Nur das -s des adb-Aufrufs selbst (nicht etwa „gradlew … -s“ davor), bis zum nächsten &&, ; oder |.
    m = re.search(r"\badb(?:\.exe)?[\"']?\s(?:[^&;|]*?\s)?-s\s+[\"']?([^\s\"']+)", befehl)
    if not m or "$" in m.group(1) or "%" in m.group(1):
        return ""
    ziel = m.group(1)
    if "._adb-tls-connect." in ziel:
        return " (WLAN)"   # Drahtloses Debugging per mDNS
    host = ziel.rsplit(":", 1)[0] if ":" in ziel else ""
    if not host:
        return " (Kabel)"
    tunnel = ""
    try:
        tunnel = (Path.home() / ".adb-wlan-tunnel-ip").read_text(encoding="utf-8").strip()
    except OSError:
        pass
    if host.startswith("10.8.0.") or (tunnel and host == tunnel):
        return " (Tunnel)"
    if re.match(r"^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)", host):
        return " (WLAN)"
    return ""


def melde(stand: str, schritt: str, frage: dict | None = None, nachtrag_ids: list[str] | None = None, extra: dict | None = None) -> int:
    # rechner und hook_beginn: Der Relay führt damit den Anmeldestand je Rechner (nur was nach einem Fehler begann, bestätigt ihn).
    daten = {"auftrag_id": AUFTRAG, "stand": stand, "schritt": kuerze(schritt, MAX_BERICHT if stand == "info" else MAX_TEXT),
             "rechner": "" if FREMDE_CLI else rechner(), "hook_beginn": int(START), **(extra or {})}
    if frage:
        daten["frage"] = frage
    if nachtrag_ids:
        daten["nachtrag_ids"] = nachtrag_ids
    if LOKAL:
        daten["lokal"] = LOKAL_INFO
    code, antwort = rufe("/pc/meldung", daten)
    schreib(f"Meldung {stand}: {schritt[:120]} -> {code}")
    # Frank hat die Sitzung in Jarvis entfernt: ab jetzt still (die Sitzung selbst läuft weiter).
    if LOKAL and antwort.get("entfernt"):
        merke_entfernt()
    return code


def melde_still(stand: str, schritt: str) -> None:
    """Melden, wenn die eigentliche Ausgabe schon steht: Ein Netzfehler wird nur protokolliert und bricht nichts ab."""
    try:
        melde(stand, schritt)
    except Exception as fehler:
        schreib(f"Meldung {stand} nicht gesendet: {fehler}")


def melde_sicher(stand: str, schritt: str, frage: dict | None = None, versuche: int = 5) -> bool:
    """Für Rückfragen und ihren Ausgang: mehrmals versuchen (Relay-Neustart, Funkloch). Doppelt schadet nicht, Jarvis und
    der Relay erkennen dieselbe frage_id wieder."""
    for versuch in range(versuche):
        try:
            if melde(stand, schritt, frage) == 200:
                return True
        except Exception as fehler:
            schreib(f"Meldung {stand} Versuch {versuch + 1}: {fehler}")
        time.sleep(min(8, 1 + 2 * versuch))
    schreib(f"Meldung {stand} nach {versuche} Versuchen aufgegeben")
    return False


# Kennung einer Rückfrage, die nur am Rechner steht (lokale Sitzung): Jarvis erfährt weder von ihr noch von ihrem Ausgang.
NUR_RECHNER = "lokal-"


def frage_status(frage_id: str, status: str, antwort: str = "", grund: str = "", versuche: int = 3) -> bool:
    """Ausgang einer Rückfrage an Relay und Jarvis: beantwortet (in Jarvis), am_pc (Dialog am Rechner), erledigt."""
    if frage_id.startswith(NUR_RECHNER):
        return True   # Jarvis kennt diese Rückfrage nicht
    return melde_sicher("frage_status", "", {"frage_id": frage_id, "status": status, "antwort": antwort[:2000], "grund": grund}, versuche=versuche)


def warte_auf_antwort(frage_id: str, neu_melden=None, am_pc=None) -> dict | None:
    """Franks Antwort, {"freigeben": True}, {"geschlossen": True} (in Jarvis ohne Antwort geschlossen) oder None (abgelaufen).
    404 heißt nicht „abgelaufen“: Der Relay hat die Frage verloren (Neustart) oder kannte sie noch nicht. Dann meldet
    [neu_melden] sie höchstens alle 30 s erneut, und es wird bis zur Frist weiter gewartet; Frank hat die Frage ja vor sich.
    [am_pc] (lokale Sitzung): Liefert es True, sitzt Frank wieder am Rechner, und es kommt {"freigeben": True, "am_pc": True};
    dann fragt der Hook in kurzen Stücken (der Relay hält eine Abfrage sonst bis zu 25 s)."""
    frist = time.monotonic() + FRAGE_WARTEN_S
    zuletzt_neu = time.monotonic()
    while time.monotonic() < frist:
        # Lokal: Frank sitzt wieder am Rechner, oder er hat die Sitzung in Jarvis entfernt (dann fragt dort niemand mehr).
        if am_pc and (am_pc() or ist_entfernt()):
            return {"freigeben": True, "am_pc": True}
        try:
            code, daten = rufe("/pc/antwort?frage_id=" + urllib.parse.quote(frage_id), zeitlimit=8 if am_pc else 35)
        except Exception as fehler:
            if not (am_pc and isinstance(fehler, (TimeoutError, socket.timeout))):
                schreib(f"Antwort abholen: {fehler}")
                time.sleep(3)
            continue
        if code == 200:
            if daten.get("freigeben"):
                return {"freigeben": True}
            return daten
        if code == 410:
            return {"geschlossen": True}
        if code == 404:
            if neu_melden and time.monotonic() - zuletzt_neu >= 30:
                zuletzt_neu = time.monotonic()
                schreib("Rückfrage beim Relay unbekannt: erneut gemeldet")
                try:
                    neu_melden()
                except Exception as fehler:
                    schreib(f"Erneut melden: {fehler}")
            time.sleep(3)
            continue
        # 204 = noch keine Antwort (der Relay hat schon gewartet); alles andere (etwa 502 beim Neustart des Relays) kommt
        # sofort zurück und darf die Schleife nicht ohne Pause gegen den Server laufen lassen.
        if code != 204:
            time.sleep(3)
    return None


# ---------------------------------------------------------------- Zustand (Drosselung, gesehene Texte)

# Neuer Name (.lock statt .sperre): Die frühere Sperrdatei-Logik noch laufender Warter kommt dieser nie in die Quere.
SPERRE = ORDNER / f"hook-{AUFTRAG or 'ohne'}.lock"
SPERRE_WARTEN_S = 10


class SperreBelegt(Exception):
    pass


class Sperre:
    """
    Async-Hooks laufen gleichzeitig: Zustand und Transkript-Stelle nur einer nach dem anderen. Eine echte Dateisperre des
    Betriebssystems: Endet ein Hook, auch hart an seinem Zeitlimit, gibt das System sie frei, und nie löscht ein Hook die
    Sperre eines anderen. Darin nur Zustand und Transkript lesen und schreiben, nie Netz; gesendet wird danach. Ist sie
    nach SPERRE_WARTEN_S noch belegt, kommt SperreBelegt: lieber diesen Hook auslassen (der nächste holt die Texte nach)
    als ohne Sperre doppelt melden oder einen Nachtrag zweimal übergeben.
    """

    def __enter__(self):
        ORDNER.mkdir(parents=True, exist_ok=True)
        self.fd = os.open(SPERRE, os.O_RDWR | os.O_CREAT)
        frist = time.monotonic() + SPERRE_WARTEN_S
        while True:
            try:
                if os.name == "nt":
                    import msvcrt
                    os.lseek(self.fd, 0, os.SEEK_SET)
                    msvcrt.locking(self.fd, msvcrt.LK_NBLCK, 1)
                else:
                    import fcntl
                    fcntl.flock(self.fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
                # Frisch halten: Das Aufräumen der Brücken löscht nur Sperrdateien, die 14 Tage niemand benutzt hat.
                try:
                    os.utime(SPERRE)
                except OSError:
                    pass
                return self
            except OSError:
                if time.monotonic() >= frist:
                    os.close(self.fd)
                    raise SperreBelegt(f"Sperre nach {SPERRE_WARTEN_S} s noch belegt")
                time.sleep(0.05)

    def __exit__(self, *_):
        try:
            if os.name == "nt":
                import msvcrt
                os.lseek(self.fd, 0, os.SEEK_SET)
                msvcrt.locking(self.fd, msvcrt.LK_UNLCK, 1)
            else:
                import fcntl
                fcntl.flock(self.fd, fcntl.LOCK_UN)
        except OSError:
            pass
        finally:
            os.close(self.fd)


def lies_zustand() -> dict:
    try:
        z = json.loads(ZUSTAND.read_text(encoding="utf-8"))
    except Exception:
        z = {}
    for k, v in (("zuletzt", 0), ("dateien", []), ("offen", []), ("gesehen", []), ("stelle", 0), ("beginn", time.time()), ("nachtraege", [])):
        z.setdefault(k, v)
    return z


def dauer_text(sekunden: float) -> str:
    s = int(max(0, sekunden))
    if s < 60:
        return f"{s} s"
    if s < 3600:
        return f"{s // 60} min {s % 60} s"
    return f"{s // 3600} h {s % 3600 // 60} min"


def schreib_zustand(z: dict) -> None:
    try:
        ORDNER.mkdir(parents=True, exist_ok=True)
        # Atomar: Ein gleichzeitig lesender Hook darf nie eine halb geschriebene Datei sehen (sonst gälte alles als ungesehen
        # und die ganze Sitzung ginge noch einmal an Jarvis).
        teil = ZUSTAND.with_name(ZUSTAND.name + f".{os.getpid()}.tmp")
        teil.write_text(json.dumps(z, ensure_ascii=False), encoding="utf-8")
        os.replace(teil, ZUSTAND)
    except Exception:
        pass


def sammel(z: dict, neu: str | None, sofort: bool = False, stand: str = "laeuft") -> list[tuple[str, str]]:
    """
    Hängt [neu] an die offenen Punkte; fällig wird eine Meldung, wenn DROSSEL_S um sind oder [sofort]. Liefert die zu
    sendenden Meldungen und vermerkt sie im Zustand schon als gesendet: Gesendet wird erst nach der Sperre (sende).
    """
    if neu:
        z["offen"].append(neu)
    jetzt = time.time()
    if not (sofort or jetzt - z.get("zuletzt", 0) >= DROSSEL_S):
        return []
    teile = []
    if z["dateien"]:
        namen = list(dict.fromkeys(z["dateien"]))
        teile.append("✏️ Geändert: " + ", ".join(namen[:6]) + (f" und {len(namen) - 6} weitere" if len(namen) > 6 else ""))
    teile += z["offen"]
    if not teile:
        return []
    z.update({"zuletzt": jetzt, "dateien": [], "offen": []})
    return [(stand, " · ".join(teile))]


def sende(meldungen: list[tuple[str, str]]) -> None:
    """Sendet außerhalb der Sperre. Höchstens einmal: Ist der Relay weg, fällt der Rest dieses Hooks aus, statt dass
    später alles doppelt kommt."""
    for stand, text in meldungen:
        try:
            melde(stand, text)
        except Exception as fehler:
            schreib(f"Meldung {stand} nicht gesendet, Rest ausgelassen: {fehler}")
            return


def lesbar(text: str) -> str:
    """Code-Zeichen weg, Zeilen bleiben. **Fett** bleibt: Jarvis zeigt es im Chat fett an."""
    return text.replace("`", "").strip()


def schon_gesehen(z: dict, text: str) -> bool:
    """Merkt sich die letzten 200 gemeldeten Texte, damit Zwischentext und Schlussmeldung nicht doppelt kommen."""
    schluessel = hashlib.sha1(text.strip().encode("utf-8")).hexdigest()[:16]
    if schluessel in z["gesehen"]:
        return True
    z["gesehen"] = (z["gesehen"] + [schluessel])[-200:]
    return False


def neue_texte(eingabe: dict, z: dict) -> list[str]:
    """Zwischentexte der KI, die seit dem letzten Lesen im Transkript dazugekommen sind (nur vollständige Zeilen)."""
    pfad = eingabe.get("transcript_path")
    if not pfad:
        # OpenCode: Das Plugin liefert die fertigen Texte seit dem letzten Aufruf selbst mit.
        texte = []
        for text in eingabe.get("texte") or []:
            text = ohne_zitat(lesbar(str(text)))
            if text and not schon_gesehen(z, text):
                texte.append(text)
        return texte
    texte = []
    try:
        with open(pfad, "rb") as f:
            groesse = os.fstat(f.fileno()).st_size
            stelle = z["stelle"] if 0 <= z["stelle"] <= groesse else 0
            f.seek(stelle)
            roh = f.read()
    except Exception:
        return []
    ende = roh.rfind(b"\n")
    if ende < 0:
        return []
    z["stelle"] = stelle + ende + 1
    for zeile in roh[:ende].decode("utf-8", "replace").splitlines():
        try:
            eintrag = json.loads(zeile)
        except Exception:
            continue
        nachricht = eintrag.get("message") or {}
        # API-Fehler („Login expired · Please run /login“) sind kein Text der KI: Die meldet pruefe_transkript als Sperre.
        if eintrag.get("type") != "assistant" or nachricht.get("role") != "assistant" or eintrag.get("isApiErrorMessage"):
            continue
        inhalt = nachricht.get("content")
        bloecke = [inhalt] if isinstance(inhalt, str) else [b.get("text", "") for b in inhalt or [] if isinstance(b, dict) and b.get("type") == "text"]
        for text in bloecke:
            text = lesbar(text)
            # Das sichtbare Zitat eines Nachtrags (ZITAT_ANWEISUNG) steht in Jarvis schon: nur den Rest weitergeben.
            text = ohne_zitat(text)
            if text and not schon_gesehen(z, text):
                texte.append(text)
    return texte


# ---------------------------------------------------------------- Anmeldung und API-Fehler

def _zeit(stempel) -> float:
    """Zeitstempel des Transkripts („2026-10-21T08:41:46.210Z“, UTC) in Sekunden seit 1970; ohne lesbaren jetzt."""
    from datetime import datetime, timezone
    try:
        return datetime.strptime(str(stempel)[:19], "%Y-%m-%dT%H:%M:%S").replace(tzinfo=timezone.utc).timestamp()
    except Exception:
        return time.time()


def sperre_melden(z: dict, fehler: str, text: str, seit: float) -> list[tuple[str, str, dict]]:
    """
    Ein API-Fehler hat den Zug beendet: Anmeldefehler als „anmeldung“, alle anderen als „stoerung“. Nur einmal je Sperre
    (Claude Code wiederholt, und Transkript und StopFailure sehen denselben Fehler).
    """
    art = "anmeldung" if fehler in ANMELDE_FEHLER else "stoerung"
    if (z.get("sperre") or {}).get("art") == art:
        return []
    z["sperre"] = {"art": art, "seit": seit, "fehler": fehler}
    uhr = time.strftime("%H:%M", time.localtime(seit))
    name = rechner()
    extra = {"seit": int(seit), "fehler": fehler}
    if art == "anmeldung":
        return [("anmeldung", f"🔐 Anmeldung erforderlich: Claude Code auf {name} ist seit {uhr} Uhr nicht angemeldet "
                              f"(„{text.strip()[:120] or fehler}“). Die Sitzung arbeitet nicht weiter. Claude Code auf dem Rechner öffnen und "
                              f"/login ausführen; danach setzt sie den Auftrag erfahrungsgemäß von selbst fort (sonst dort „weiter“ schreiben).", extra)]
    return [("stoerung", f"⚠️ Angehalten: Der Zug endete um {uhr} Uhr an einem API-Fehler ({fehler}): {text.strip()[:300]}", extra)]


def sperre_aufheben(z: dict, beweis: str, zeit: float = START) -> list[tuple[str, str, dict]]:
    """Die Sitzung arbeitet nachweislich wieder ([beweis] um [zeit], nach dem Fehler): Sperre aufheben und melden."""
    sperre = z.get("sperre") or {}
    if not sperre:
        return []
    z.pop("sperre", None)
    # hook_beginn = Zeitpunkt des Beweises: Der Warter, der /login sieht, lief schon vor dem Fehler.
    extra = {"seit": int(time.time()), "hook_beginn": int(zeit)}
    if sperre.get("art") == "anmeldung":
        return [("anmeldung_ok", f"🔓 Wieder angemeldet ({beweis}).", extra)]
    return [("weiter", f"▶️ Die Sitzung arbeitet wieder ({beweis}).", extra)]


def pruefe_transkript(eingabe: dict, z: dict) -> list[tuple[str, str, dict]]:
    """
    API-Fehler (isApiErrorMessage) und eine gelungene Anmeldung (/login → „Login successful“) seit der eigenen Stelle im
    Transkript. Eigene Stelle („pruef_stelle“), nie die von neue_texte: Sonst fehlten dort Zwischentexte. Nur Zeilen mit
    passendem Merkmal werden als JSON gelesen; das Transkript trägt große Anfrage-Blöcke.
    """
    pfad = eingabe.get("transcript_path")
    if not pfad:
        return []
    try:
        with open(pfad, "rb") as f:
            groesse = os.fstat(f.fileno()).st_size
            # Sitzungen, die ein älterer Hook schon gelesen hat: ab dessen Stelle, alte Fehler gelten als gemeldet.
            stelle = z.get("pruef_stelle", z.get("stelle", 0))
            if not 0 <= stelle <= groesse:
                stelle = 0
            # Erster Lauf in einer langen Sitzung (älterer Hook vorher): nur das Ende, nie das ganze Transkript.
            if stelle == 0 and groesse > 2_000_000:
                stelle = groesse - 2_000_000
            f.seek(stelle)
            roh = f.read()
    except Exception:
        return []
    # Was beim letzten Mal nicht beim Relay ankam, zuerst (sonst bliebe eine Sperre für Jarvis unsichtbar).
    raus = [tuple(m) for m in z.pop("sperr_offen", []) if isinstance(m, list) and len(m) == 3]
    ende = roh.rfind(b"\n")
    if ende < 0:
        return raus
    z["pruef_stelle"] = stelle + ende + 1
    for zeile in roh[:ende].split(b"\n"):
        if b"isApiErrorMessage" not in zeile and b"Login successful" not in zeile:
            continue
        try:
            eintrag = json.loads(zeile)
        except Exception:
            continue
        if eintrag.get("type") == "assistant" and eintrag.get("isApiErrorMessage") is True:
            inhalt = (eintrag.get("message") or {}).get("content")
            text = inhalt if isinstance(inhalt, str) else " ".join(b.get("text", "") for b in inhalt or [] if isinstance(b, dict))
            raus += sperre_melden(z, str(eintrag.get("error") or "unknown"), text, _zeit(eintrag.get("timestamp")))
        elif eintrag.get("type") == "system" and eintrag.get("subtype") == "local_command" and \
                "<local-command-stdout>Login successful" in str(eintrag.get("content", "")):
            angemeldet = _zeit(eintrag.get("timestamp"))
            if (z.get("sperre") or {}).get("art") == "anmeldung" and angemeldet >= z["sperre"].get("seit", 0):
                raus += sperre_aufheben(z, "/login am Rechner", angemeldet)
    return raus


def nach_fehler_begonnen(z: dict) -> bool:
    """Begann dieser Hook nach dem Fehler, der die Sitzung gesperrt hat? Ein Werkzeug- oder Stop-Hook von vorher (async,
    spät dran) beweist nichts."""
    sperre = z.get("sperre") or {}
    return bool(sperre) and START > float(sperre.get("seit", 0)) + 1


def sende_sperre(meldungen: list[tuple[str, str, dict]]) -> None:
    """Sendet Sperr-Meldungen (zwei Versuche). Was nicht ankommt, merkt sich der Zustand; die nächste Prüfung (spätestens der
    Warter nach 25 s) schickt es erneut."""
    offen = []
    for stand, text, extra in meldungen:
        for versuch in range(2):
            try:
                if melde(stand, text, extra=extra) == 200:
                    break
            except Exception as fehler:
                schreib(f"Meldung {stand} Versuch {versuch + 1}: {fehler}")
            time.sleep(1)
        else:
            offen.append([stand, text, extra])
    if offen:
        try:
            with Sperre():
                z = lies_zustand()
                z["sperr_offen"] = (z.get("sperr_offen") or []) + offen
                schreib_zustand(z)
        except SperreBelegt as fehler:
            schreib(f"Sperr-Meldung verloren: {fehler}")


def fehlschlag(eingabe: dict) -> None:
    """StopFailure: Der Zug endete an einem API-Fehler (Feld „error“). Nur melden, Ausgabe wird ignoriert."""
    fehler = str(eingabe.get("error") or "unknown")
    text = str(eingabe.get("last_assistant_message") or eingabe.get("error_details") or "")
    with Sperre():
        z = lies_zustand()
        raus = pruefe_transkript(eingabe, z)
        if not raus:
            raus = sperre_melden(z, fehler, text, time.time())
        schreib_zustand(z)
    sende_sperre(raus)


# ---------------------------------------------------------------- Freie Rückfragen am Zugende

# Ein Aufzählungspunkt mit eindeutigem Trenner: „A)“, „A.“, „A:“, „(A)“, „**A**“, „**A)**“ oder „A — “; nie „Antworte …“.
_OPTION = re.compile(r"^\s*(?:[-*•]\s*)?(?:(?:\*\*|__)\(?(?P<a>[A-H]|[1-9])[).:]?(?:\*\*|__)|\(?(?P<b>[A-H]|[1-9])[).:]|(?P<c>[A-H]|[1-9])\s+[—–-])\s*(?:[—–:-]\s*)?(?P<text>\S.*?)\s*$")


def optionen_im_text(text: str) -> tuple[list[dict], bool]:
    """
    Die Auswahl, die im letzten Absatz einer freien Rückfrage wörtlich aufgezählt ist (A) …, **B** …, 1. …), nur wenn sie
    lückenlos bei A bzw. 1 beginnt und mindestens zwei Einträge hat; nichts wird erfunden. Liefert die Optionen und, ob
    nach der Aufzählung nur noch eine kurze Schlusszeile steht (dann ist die Nachricht eine Auswahlfrage, auch ohne „?“ am Ende).
    """
    zeilen = text.rstrip().splitlines()
    ende = len(zeilen)
    # Höchstens eine kurze Schlusszeile („Antworte mit A, B oder C.“) und Leerzeilen hinter der Aufzählung.
    while ende and not zeilen[ende - 1].strip():
        ende -= 1
    schluss = ende
    if ende and not _OPTION.match(zeilen[ende - 1]) and len(zeilen[ende - 1]) <= 200:
        schluss = ende - 1
        while schluss and not zeilen[schluss - 1].strip():
            schluss -= 1
    gefunden = []
    i = schluss
    while i and _OPTION.match(zeilen[i - 1]):
        m = _OPTION.match(zeilen[i - 1])
        gefunden.insert(0, (m.group("a") or m.group("b") or m.group("c"), m.group("text")))
        i -= 1
    if len(gefunden) < 2:
        return [], False
    start = "A" if gefunden[0][0].isalpha() else "1"
    if any(kennung != chr(ord(start) + nr) for nr, (kennung, _) in enumerate(gefunden)):
        return [], False
    # Die Frage steht unmittelbar davor (letzte nicht leere Zeile vor der Aufzählung endet mit „?“ oder „?:“) oder in der
    # kurzen Schlusszeile danach. Eine Liste in einem Bericht („Verbesserungsvorschläge:“) ist keine Auswahlfrage.
    vorher = next((z.strip() for z in reversed(zeilen[:i]) if z.strip()), "")
    nachher = "\n".join(zeilen[schluss:ende]).strip()
    if not re.search(r"\?\**\s*:?\s*$", vorher) and not nachher.endswith("?"):
        return [], False
    optionen = [{"label": text.replace("**", "").strip(), "kennung": kennung} for kennung, text in gefunden]
    return optionen, True


# ---------------------------------------------------------------- Nachträge

# So lange wartet ein Warter höchstens: zehn Minuten unter dem Hook-Zeitlimit (OpenLauncher und Notwege: 43200 s), damit er
# selbst endet und seine pid-Datei aufräumt, statt am Zeitlimit hart beendet zu werden.
WARTER_MAX_S = 12 * 3600 - 600
WARTER = ORDNER / f"warter-{AUFTRAG or 'ohne'}.pid"


def hole_nachtraege(warten: int) -> list[dict]:
    """Nachträge zu diesem Auftrag vom Relay; mit [warten] Long-Polling. Leer = keiner (oder Relay nicht erreichbar)."""
    code, daten = rufe(f"/pc/nachtrag?auftrag_id={urllib.parse.quote(AUFTRAG)}&warten={warten}", zeitlimit=warten + 10)
    if code == 410 and LOKAL:
        # In Jarvis entfernt: Es kommt nie wieder ein Nachtrag.
        merke_entfernt()
        return []
    if code != 200:
        # Beim Long-Polling nie ohne Pause neu fragen: 404 (Relay ohne Endpunkt, falsches Token) käme sofort zurück und liefe
        # sonst bis zu zwölf Stunden im Kreis gegen den Server.
        if warten and code != 204:
            time.sleep(3)
        return []
    return [n for n in daten.get("nachtraege") or [] if isinstance(n, dict) and n.get("nachtrag_id") and n.get("text")]


def beanspruche(liste: list[dict]) -> list[dict]:
    """
    Nimmt nur Nachträge, die noch kein anderer Hook dieser Sitzung übergeben hat (Stop und Warter laufen gleichzeitig).
    Schon übergebene, die der Relay noch anbietet (Quittung kam nicht an), werden still nachquittiert.
    """
    try:
        anhaenge_holen([n for n in liste if n["nachtrag_id"] not in lies_zustand()["nachtraege"]])
    except Exception as fehler:
        schreib(f"Nachtrag-Anhänge vorab: {type(fehler).__name__}: {fehler}")
    with Sperre():
        z = lies_zustand()
        neu = [n for n in liste if n["nachtrag_id"] not in z["nachtraege"]]
        alt = [n["nachtrag_id"] for n in liste if n["nachtrag_id"] in z["nachtraege"]]
        z["nachtraege"] = (z["nachtraege"] + [n["nachtrag_id"] for n in neu])[-200:]
        # Bis der Stop-Hook sie im Transkript findet: Kam ein Weckruf nicht in der Sitzung an, geht der Text dort noch einmal hinein.
        # Nur Claude-Code-Aufträge prüfen den Beleg (Stop und Warter); lokal und OpenCode bliebe die Liste sonst ewig stehen.
        offen = z.setdefault("unbelegt", {})
        for n in ([] if LOKAL or FREMDE_CLI else neu):
            if not n["nachtrag_id"].startswith("G"):
                offen[n["nachtrag_id"]] = {"zeit": time.time(), "text": n["text"][:20_000]}
        schreib_zustand(z)
    # Die Quittung darf die Übergabe nie verhindern: Die neuen sind schon als übergeben vermerkt und kämen sonst nie an.
    # Scheitert sie, bietet der Relay sie wieder an, und die nächste Abfrage quittiert sie still nach.
    if alt:
        try:
            melde("nachtrag", "", nachtrag_ids=alt)
        except Exception as fehler:
            schreib(f"Nachquittung: {fehler}")
    return neu


NACHTRAG_BILDER: list[Path] = []


def anhaenge_holen(neu: list[dict]) -> None:
    """Lädt die Anhänge schon vor dem Beanspruchen: Ein Abbruch beim langen Download darf einen als übergeben vermerkten Nachtrag nicht verlieren."""
    mit = [n for n in neu if n.get("anhaenge")]
    if not mit:
        return
    import jarvis_anhaenge
    host, token = zugang()
    for n in mit:
        jarvis_anhaenge.hole(host, token, AUFTRAG, n["anhaenge"], n["nachtrag_id"])


def anhaenge_uebernehmen(neu: list[dict]) -> tuple[list[Path], list[str]]:
    """Ergänzt den Text der Nachträge um ihre Anhänge (bereits geladene zählen, fehlende stehen im Text). Liefert Pfade und fehlende Namen."""
    import jarvis_anhaenge
    alle: list[Path] = []
    alle_fehlend: list[str] = []
    for n in neu:
        if not n.get("anhaenge"):
            continue
        try:
            host, token = zugang()
            pfade, fehlend = jarvis_anhaenge.hole(host, token, AUFTRAG, n["anhaenge"], n["nachtrag_id"])
        except Exception as fehler:
            schreib(f"Nachtrag-Anhänge: {type(fehler).__name__}: {fehler}")
            pfade, fehlend = [], [str(a.get("name", "")) for a in n["anhaenge"] if isinstance(a, dict)]
        n["text"] = f"{n['text']}\n\n{jarvis_anhaenge.textblock(pfade, fehlend, any(jarvis_anhaenge.ist_bild(p) for p in pfade) and not FREMDE_CLI)}"
        alle += pfade
        alle_fehlend += fehlend
    return alle, alle_fehlend


def claude_pid() -> int:
    return int(os.environ.get("JARVIS_ELTERN_PID") or 0) or int(os.environ.get("CLAUDE_PID") or 0) or claude_prozess() or 0


def frage_offen() -> bool:
    """Steht die Sitzung an einer Rückfrage? Dann ist die Eingabe ein Auswahldialog, und ein Enter wählte dort eine Option."""
    try:
        return any(v.get("status") in ("am_pc", "jarvis", "warter", "tippt") for v in (lies_zustand().get("fragen") or {}).values())
    except Exception:
        return True


def bilder_einfuegen_jetzt(pfade: list[Path], vorspann: str) -> str:
    """Fügt ein, wenn die Eingabe frei ist. Sonst leer: Der Pfad steht im Text, die Sitzung öffnet die Bilder dann selbst."""
    import jarvis_anhaenge
    if frage_offen():
        return ""
    return jarvis_anhaenge.einfuegen(pfade, vorspann, claude_pid())


# Frank will im CLI (Terminal, Claude-App, Remote Control) lesen, WAS angekommen ist, nicht nur dass etwas kam (Nachtrag NY57RM
# vom 21.11.2026): Der Weckruf selbst zeigt dort nur „Nachtrag von Frank über Jarvis“. Die Sitzung zitiert ihn deshalb zuerst
# sichtbar; neue_texte gibt diesen Absatz nicht noch einmal an Jarvis weiter (dort steht der Nachtrag schon).
ZITAT_MARKE = "📨 Nachtrag "
# Tolerant: Markdown davor („**“, „> “, Leerraum). Entfernt wird nur die Zitatzeile: Die Anweisung verlangt das Zitat in einer Zeile,
# und eine Antwort direkt darunter ohne Leerzeile ging sonst mit verloren (Review 21.11.2026).
# Als Markdown-Zitat („> “ je Zeile) gehören die direkt folgenden „>“-Zeilen noch dazu.
ZITAT_MUSTER = re.compile(r"^[\s>*_]*📨\s*Nachtrag\b[^\n]*(?:\n[ \t]*>[^\n]*)*", re.UNICODE)


def ohne_zitat(text: str) -> str:
    """Der Text ohne das vorangestellte Zitat eines Nachtrags (ZITAT_ANWEISUNG): Das steht in Jarvis schon."""
    if "📨" not in text[:40]:
        return text
    return ZITAT_MUSTER.sub("", text, count=1).strip()
ZITAT_ANWEISUNG = ("Schreib als Erstes für Frank sichtbar einen Absatz, der mit „📨 Nachtrag <Nummer> angekommen:“ beginnt und den Nachtrag "
                   "danach wörtlich und vollständig zitiert (in diesem einen Absatz, Zeilenumbrüche als Leerzeichen), erst danach setzt du ihn um.")


def uebergib(neu: list[dict], bilder_einfuegen: bool = True) -> str:
    """Quittiert die Übergabe (Relay und Jarvis) und liefert den Text, mit dem die Sitzung weiterarbeitet. Bilder kommen als eigene
    Eingabe hinterher ([bilder_einfuegen]); der Warter schickt Text und Bilder lieber zusammen ab und nimmt dann NACHTRAG_BILDER."""
    NACHTRAG_BILDER.clear()
    fehlend: list[str] = []
    if any(n.get("anhaenge") for n in neu):
        try:
            pfade, fehlend = anhaenge_uebernehmen(neu)
            if pfade and not FREMDE_CLI:
                NACHTRAG_BILDER.extend(pfade)
                if bilder_einfuegen:
                    weg = bilder_einfuegen_jetzt(pfade, f"Anhänge von Frank zum Nachtrag (Auftrag {AUFTRAG}): ")
                    schreib(f"Nachtrag-Anhänge: {len(pfade)}, eingefügt über „{weg}“")
        except Exception as fehler:
            schreib(f"Nachtrag-Anhänge: {type(fehler).__name__}: {fehler}")
    # Nachrichten aus dem Gespräch mit Jarvis (programmierer_sprechen, Nummer „G…“) tragen ihre Anleitung selbst: Frage beantworten
    # bzw. Wunsch bestätigen und umsetzen, danach weiterarbeiten. Sie sind kein Nachtrag mit Abschlusspflicht.
    gespraech = all(n["nachtrag_id"].startswith("G") for n in neu)
    # Nur die Nummern: Den vollständigen Wortlaut zeigt Jarvis selbst („📨 Nachtrag … an den Programmierer:“). Früher stand hier der
    # Text auf 300 Zeichen gekappt, mitten im Wort, und Jarvis zeigte genau das (Franks Nachtrag NTHHG5).
    kurz = ", ".join(n["nachtrag_id"] for n in neu) + "."
    if fehlend:
        kurz += " ⚠️ Nicht übertragen: " + ", ".join(fehlend)
    try:
        melde("nachtrag", "✓ Beim Programmierer angekommen." if gespraech else "📨 Nachtrag in der Sitzung angekommen: " + kurz,
              nachtrag_ids=[n["nachtrag_id"] for n in neu])
    except Exception as fehler:
        schreib(f"Quittung der Übergabe: {fehler}")
    if gespraech:
        teile = "\n\n".join(n["text"] for n in neu)
        return (f"Jarvis, Franks Sprachassistent, spricht über das Handy mit dir (Frank hört mit). Reagiere genau wie in der Nachricht "
                f"beschrieben und arbeite danach an deiner bisherigen Aufgabe weiter. AUFTRAG-ID {AUFTRAG}.\n\n{teile}")
    teile = "\n\n".join(f"NACHTRAG {n['nachtrag_id']}:\n{n['text']}" for n in neu)
    # Die freigegebenen Texte für ein späteres erneutes Übergeben (samt Anhangsblock, den anhaenge_uebernehmen anhängt).
    belege_text(neu)
    if LOKAL:
        # Antworten auf eine freie Rückfrage kommen als Nachtrag „antwort-<frage_id>“: in Jarvis überall beantwortet.
        for n in neu:
            if n["nachtrag_id"].startswith("antwort-"):
                frage_status(n["nachtrag_id"].removeprefix("antwort-"), "beantwortet", antwort=n["text"], versuche=2)
        # Antworten auf eine Rückfrage sind keine Nachträge: kein Zitat-Absatz dafür.
        zitat = "" if all(n["nachtrag_id"].startswith("antwort-") for n in neu) else " " + ZITAT_ANWEISUNG
        return (f"Frank hat dir über Jarvis (Handy) {'eine Nachricht' if len(neu) == 1 else str(len(neu)) + ' Nachrichten'} zu dieser Sitzung "
                f"geschickt. Behandle sie wie eine Eingabe von ihm am Rechner und arbeite damit hier weiter.{zitat}\n\n{teile}")
    return auftrag_rahmen(len(neu), teile)


def auftrag_rahmen(anzahl: int, teile: str, vorspann: str = "") -> str:
    """Der Rahmen, mit dem Nachträge in eine Auftrags-Sitzung gehen (Zugehörigkeit, Abschlusspflicht, Meldung, Zitat)."""
    return (f"{vorspann}Frank hat über Jarvis {'einen Nachtrag' if anzahl == 1 else str(anzahl) + ' Nachträge'} zu diesem Programmierauftrag "
            f"(AUFTRAG-ID {AUFTRAG}) geschickt. Er gehört zu genau diesem Auftrag und dieser Sitzung: Setze ihn hier um, als Teil des "
            f"Auftrags, und schließe danach wieder nach den Profilregeln ab (Version, Commit, Push; dann die Abschlussrunde vor Bau und "
            f"Installation, war sie in dieser Sitzung schon, ohne erneute Review- oder Tablet-Frage, die Tablet-Wahl gilt weiter; erst danach einmal "
            f"bauen und installieren) und melde "
            f"{melde_weg()}. "
            f"{'Ist er unklar, entscheide selbst sinnvoll und nenne das in der Meldung (Rückfragen gehen in dieser Sitzung nicht). ' if FREMDE_CLI in ('antigravity', 'codex') else 'Ist er unklar, frag mit ' + ('dem Werkzeug question' if FREMDE_CLI else 'AskUserQuestion') + '. '}"
            f"{ZITAT_ANWEISUNG}\n\n{teile}")


def melde_weg() -> str:
    """Wie die Sitzung ihre Fertig-Meldung schickt: Antigravity (agy), Codex (jarvis_codex_warter.py) und der Server kennen programmier_fortschritt nicht."""
    if FREMDE_CLI in ("antigravity", "codex"):
        return f'mit {"python" if os.name == "nt" else "python3"} "{Path(__file__).resolve()}" melde fertig "<Sätze>"'
    return "mit jarvis_hook.py melde fertig" if os.environ.get("JARVIS_SERVER") else "stand=fertig mit programmier_fortschritt"


def belege_text(neu: list[dict]) -> None:
    """Hinterlegt den endgültigen Text (mit Anhangsblock) der noch unbelegten Nachträge: Geht einer erneut hinein, dann vollständig."""
    try:
        with Sperre():
            z = lies_zustand()
            offen = z.get("unbelegt") or {}
            geaendert = False
            for n in neu:
                if n["nachtrag_id"] in offen:
                    offen[n["nachtrag_id"]]["text"] = n["text"][:20_000]
                    geaendert = True
            if geaendert:
                schreib_zustand(z)
    except SperreBelegt:
        pass


def nochmal_text(nochmal: list[dict]) -> str:
    """Erneutes Übergeben verlorener Nachträge: derselbe Rahmen wie beim ersten Mal, ohne zweite Quittung."""
    teile = "\n\n".join(f"NACHTRAG {n['nachtrag_id']}:\n{n['text']}" for n in nochmal)
    return auftrag_rahmen(len(nochmal), teile, "Diese Nachträge hat dir Jarvis schon übergeben, sie sind aber nicht bei dir angekommen. ")


def _windows_prozesse() -> dict[int, tuple[int, str]]:
    """pid -> (Eltern-pid, Programmname) aller Prozesse (nur Windows)."""
    import ctypes
    from ctypes import wintypes

    class Eintrag(ctypes.Structure):
        _fields_ = [("dwSize", wintypes.DWORD), ("cntUsage", wintypes.DWORD), ("th32ProcessID", wintypes.DWORD),
                    ("th32DefaultHeapID", ctypes.c_size_t), ("th32ModuleID", wintypes.DWORD), ("cntThreads", wintypes.DWORD),
                    ("th32ParentProcessID", wintypes.DWORD), ("pcPriClassBase", ctypes.c_long), ("dwFlags", wintypes.DWORD),
                    ("szExeFile", ctypes.c_wchar * 260)]

    k = ctypes.windll.kernel32
    k.CreateToolhelp32Snapshot.restype = wintypes.HANDLE
    schnappschuss = k.CreateToolhelp32Snapshot(2, 0)
    e = Eintrag()
    e.dwSize = ctypes.sizeof(Eintrag)
    alle = {}
    weiter = k.Process32FirstW(schnappschuss, ctypes.byref(e))
    while weiter:
        alle[e.th32ProcessID] = (e.th32ParentProcessID, e.szExeFile.lower())
        weiter = k.Process32NextW(schnappschuss, ctypes.byref(e))
    k.CloseHandle(schnappschuss)
    return alle


def _posix_eltern(pid: int) -> tuple[int, str]:
    """(Eltern-pid, Programmname) eines Prozesses über ps (macOS, Linux); (0, "") wenn er fehlt."""
    import subprocess
    try:
        aus = subprocess.run(["ps", "-o", "ppid=,comm=", "-p", str(pid)], capture_output=True, text=True, timeout=5).stdout.strip()
        eltern, _, name = aus.partition(" ")
        return int(eltern), os.path.basename(name.strip()).lower()
    except Exception:
        return 0, ""


def claude_prozess() -> int | None:
    """Der Claude-Code-Prozess, der diesen Hook gestartet hat (nächster Vorfahr claude*), oder None."""
    if os.name != "nt":
        # Ohne diesen Zweig merkte der Warter das Ende der Sitzung nicht und wartete bis zu zwölf Stunden weiter.
        pid = os.getpid()
        for _ in range(12):
            eltern, _ = _posix_eltern(pid)
            if eltern <= 1:
                return None
            if _posix_eltern(eltern)[1].startswith("claude"):
                return eltern
            pid = eltern
        return None
    try:
        alle = _windows_prozesse()
        pid = os.getpid()
        for _ in range(12):
            eltern = alle.get(pid, (0, ""))[0]
            if not eltern or eltern not in alle:
                return None
            if alle[eltern][1].startswith("claude"):
                return eltern
            pid = eltern
    except Exception as fehler:
        schreib(f"Claude-Prozess nicht gefunden: {fehler}")
    return None


def startzeit(pid: int) -> str | None:
    """Startzeit eines laufenden Prozesses als Text; None, wenn er nicht (mehr) läuft, "" wenn sie sich nicht ermitteln
    lässt. Zusammen mit der PID kennzeichnet sie den Prozess eindeutig, denn beide Systeme vergeben PIDs neu."""
    if os.name != "nt":
        import subprocess
        try:
            aus = subprocess.run(["ps", "-o", "lstart=", "-p", str(pid)], capture_output=True, text=True, timeout=5).stdout.strip()
        except Exception:
            return ""
        return aus or None
    import ctypes
    from ctypes import wintypes
    k = ctypes.windll.kernel32
    k.OpenProcess.restype = wintypes.HANDLE
    griff = k.OpenProcess(0x1000, False, pid)  # PROCESS_QUERY_LIMITED_INFORMATION
    if not griff:
        return None
    try:
        code = wintypes.DWORD()
        if not k.GetExitCodeProcess(wintypes.HANDLE(griff), ctypes.byref(code)) or code.value != 259:  # STILL_ACTIVE
            return None
        zeiten = [wintypes.FILETIME() for _ in range(4)]
        if not k.GetProcessTimes(wintypes.HANDLE(griff), *[ctypes.byref(z) for z in zeiten]):
            return ""
        return str((zeiten[0].dwHighDateTime << 32) | zeiten[0].dwLowDateTime)
    finally:
        k.CloseHandle(wintypes.HANDLE(griff))


def lebt(pid: int, start: str = "") -> bool:
    """Läuft der Prozess noch, und ist es noch derselbe ([start] wie von startzeit)? Ohne diesen Abgleich gälte ein
    fremder Prozess mit wiederverwendeter PID als alter Warter, und kein neuer Warter stellte Nachträge mehr zu."""
    jetzt = startzeit(pid)
    if jetzt is None:
        return False
    return not start or not jetzt or jetzt == start


# So lange nach der Übergabe darf ein Nachtrag noch nicht im Transkript stehen: Kam der Weckruf, während das Modell seine
# letzte Antwort schrieb, nimmt Claude Code ihn erst nach dem Stop als neuen Zug. Im Stop daher großzügig, im Warter (Sitzung
# steht still, ein Weckruf wäre längst verarbeitet) knapp. Älter als BELEG_ENDE_S: nicht mehr prüfbar, nie blind ein zweites Mal.
BELEG_STOP_S = 300
BELEG_STILL_S = 60
BELEG_ENDE_S = 3 * 3600


def nicht_angekommen(eingabe: dict, frist: float = BELEG_STOP_S) -> list[dict]:
    """Übergebene Nachträge, die nicht im Transkript stehen (Weckruf verloren): einmal zurück, als belegt vermerkt.
    Belegte fallen aus der Liste. Genau einmal: Was im Transkript steht, kommt nie wieder."""
    pfad = str(eingabe.get("transcript_path") or "")
    if not pfad:
        return []
    try:
        with Sperre():
            z = lies_zustand()
            offen = z.get("unbelegt") or {}
            if not offen:
                return []
            try:
                with open(pfad, "rb") as f:
                    groesse = os.fstat(f.fileno()).st_size
                    f.seek(max(0, groesse - 8_000_000))
                    inhalt = f.read()
            except OSError:
                return []
            jetzt = time.time()
            zurueck = []
            for nid, e in list(offen.items()):
                alter = jetzt - float(e.get("zeit", 0))
                if f"NACHTRAG {nid}".encode() in inhalt:
                    offen.pop(nid)
                elif alter > BELEG_ENDE_S:
                    offen.pop(nid)
                    schreib(f"Nachtrag {nid}: kein Beleg im Transkript, zu alt zum erneuten Übergeben")
                elif alter > frist:
                    offen.pop(nid)
                    zurueck.append({"nachtrag_id": nid, "text": str(e.get("text", ""))})
            z["unbelegt"] = offen
            schreib_zustand(z)
    except SperreBelegt:
        return []
    if zurueck:
        schreib(f"Nachträge ohne Beleg im Transkript, gehen erneut hinein: {', '.join(n['nachtrag_id'] for n in zurueck)}")
    return zurueck


def nachtraege_im_stop(eingabe: dict | None = None) -> bool:
    """Stop: Liegen Nachträge bereit, gehen sie als decision block in die Sitzung, ebenso übergebene ohne Beleg. True = übergeben."""
    nochmal = nicht_angekommen(eingabe or {})
    try:
        neu = beanspruche(hole_nachtraege(0))
    except Exception as fehler:
        schreib(f"Nachträge im Stop: {fehler}")
        neu = []
    if not neu and not nochmal:
        return False
    teile = [uebergib(neu)] if neu else []
    if nochmal:
        teile.append(nochmal_text(nochmal))
    sys.stdout.write(json.dumps({"decision": "block", "reason": "\n\n".join(teile)}, ensure_ascii=False))
    return True


def _warter_lesen() -> tuple[str, int, str]:
    """Inhalt der pid-Datei, PID und Startzeit. Die pid-Datei trägt PID und Startzeit („1234 Sa. 21 Nov. 15:30:20 2026“);
    nur am ersten Leerzeichen trennen: Mit split() verglich lebt() nur „Sa.“, ein lebender Warter galt als tot, und jeder
    Hook startete einen weiteren (Vorfall 21.11.2026). Ältere Fassungen schrieben nur die PID."""
    try:
        roh = WARTER.read_text(encoding="utf-8").strip()
        teile = roh.split(maxsplit=1)
        return roh, int(teile[0]), teile[1] if len(teile) > 1 else ""
    except Exception:
        return "", 0, ""


def warter_beanspruchen(ereignis: str) -> bool:
    """
    True = dieser Prozess ist jetzt der eine Warter des Auftrags. Seit der Warter vor jedem Werkzeug angeboten wird (nachwarter),
    starten oft mehrere gleichzeitig. Prüfen (ps, bis zu Sekunden) läuft außerhalb der Sperre; unter ihr nur Lesen, Vergleichen,
    Schreiben: Hat ein anderer die Datei inzwischen übernommen, gehört sie ihm. Ein Stop- oder SessionStart-Warter ist der einzige
    einer ruhenden Sitzung: Er gibt bei belegter Sperre nicht auf, sondern versucht es weiter und schreibt zuletzt ohne Sperre.
    """
    eigen = f"{os.getpid()} {startzeit(os.getpid()) or ''}".strip()
    beharrlich = ereignis in ("Stop", "SessionStart")
    for versuch in range(4 if beharrlich else 1):
        roh, alter, alter_start = _warter_lesen()
        if alter and alter != os.getpid() and lebt(alter, alter_start):
            return False
        try:
            with Sperre():
                if _warter_lesen()[0] != roh:
                    continue
                WARTER.write_text(eigen, encoding="utf-8")
                return True
        except SperreBelegt:
            if not beharrlich:
                return False
    if beharrlich:
        roh, alter, alter_start = _warter_lesen()
        if alter and alter != os.getpid() and lebt(alter, alter_start):
            return False
        WARTER.write_text(eigen, encoding="utf-8")
        return True
    return False


def warte(eingabe: dict) -> int:
    """asyncRewake: wartet auf Nachträge; Exit 2 mit dem Nachtrag weckt die Sitzung. Nur ein Warter je Auftrag."""
    ORDNER.mkdir(parents=True, exist_ok=True)
    # Werkzeuge eines Subagenten (Explore, Review …) starten keinen Warter: Sein Weckruf landete womöglich beim Subagenten statt in der Sitzung.
    if eingabe.get("agent_id") or eingabe.get("agent_type"):
        return 0
    if not warter_beanspruchen(str(eingabe.get("hook_event_name") or "")):
        return 0
    # OpenCode: Das Plugin nennt seinen Prozess, einen claude*-Vorfahren gibt es dort nicht. Claude Code nennt sich selbst
    # (CLAUDE_PID, ab 2.1.x); der Vorfahr bleibt der Ersatz für ältere Fassungen.
    claude = int(os.environ.get("JARVIS_ELTERN_PID") or 0) or int(os.environ.get("CLAUDE_PID") or 0) or claude_prozess()
    claude_start = (startzeit(claude) or "") if claude else ""
    schreib(f"Warter gestartet ({eingabe.get('hook_event_name', '')}, Claude-Prozess {claude})")
    # Neuer Auftrag mit Bildern: Die Brücke hat sie abgelegt. Sobald die Sitzung ihr Transkript schreibt, steht die Eingabe: dann als echte [Image #n] hinterher.
    if not FREMDE_CLI and (Path.home() / ".jarvis-anhaenge" / AUFTRAG / "einfuegen.json").is_file():
        import jarvis_anhaenge
        bilder = jarvis_anhaenge.nimm_einfuegen(AUFTRAG)
        if bilder:
            transkript = str(eingabe.get("transcript_path") or "")
            bis = time.monotonic() + 20
            while time.monotonic() < bis and not (transkript and os.path.isfile(transkript)):
                time.sleep(0.3)
            time.sleep(2)
            weg = bilder_einfuegen_jetzt(bilder, f"Anhänge von Frank zu diesem Auftrag {AUFTRAG}: ")
            schreib(f"Auftrags-Anhänge: {len(bilder)}, eingefügt über „{weg}“")
    try:
        ende = time.monotonic() + WARTER_MAX_S
        while time.monotonic() < ende:
            if claude and not lebt(claude, claude_start):
                schreib("Warter: Claude-Sitzung beendet")
                return 0
            if LOKAL:
                if ist_entfernt():
                    schreib("Warter: in Jarvis entfernt")
                    return 0
                hook_marke()
                # Am Rechner mit Esc abgebrochen: Claude Code ruft dann keinen Stop-Hook, Jarvis zeigte sonst weiter „arbeitet“.
                pfad = str(eingabe.get("transcript_path") or "")
                if pfad and zugstand(pfad) == "abbruch":
                    try:
                        groesse = os.path.getsize(pfad)
                        with Sperre():
                            z = lies_zustand()
                            neu = z.get("abbruch_stelle") != groesse
                            z["abbruch_stelle"] = groesse
                            schreib_zustand(z)
                        if neu:
                            melde_still_leer("⏸️ Am PC abgebrochen, die Sitzung wartet auf die nächste Eingabe.")
                    except (OSError, SperreBelegt):
                        pass
            # Steht die Sitzung an einem Anmeldefehler, ist der Warter der einzige Hook, der noch läuft.
            try:
                with Sperre():
                    z = lies_zustand()
                    sperr = pruefe_transkript(eingabe, z)
                    schreib_zustand(z)
                sende_sperre(sperr)
            except SperreBelegt:
                pass
            transkript = str(eingabe.get("transcript_path") or "")
            if not LOKAL and transkript and zugstand(transkript) == "ende":
                nochmal = nicht_angekommen(eingabe, BELEG_STILL_S)
                if nochmal:
                    sys.stderr.write(nochmal_text(nochmal))
                    schreib(f"Warter: {len(nochmal)} Nachtrag/Nachträge ohne Beleg erneut übergeben")
                    return 2
            try:
                liste = hole_nachtraege(25)
            except Exception as fehler:
                schreib(f"Warter: {fehler}")
                time.sleep(5)
                continue
            if not liste:
                continue
            try:
                neu = beanspruche(liste)
            except SperreBelegt as fehler:
                # Nicht übernommen: Der Relay bietet sie gleich wieder an.
                schreib(f"Warter: {fehler}")
                time.sleep(3)
                continue
            if not neu:
                # Schon übergeben (Stop war schneller), Quittung noch unterwegs: nicht im Kreis fragen.
                time.sleep(3)
                continue
            transkript = str(eingabe.get("transcript_path") or "")
            # Wartet die Sitzung, gehen Text und [Image #n] in einer einzigen Eingabe hinein: ein Zug. Arbeitet sie, ist das nicht prüfbar
            # (eine eingereihte Eingabe steht erst später im Transkript, ein zweites Zustellen liefe doppelt): Dann weckt der Text, die Bilder reihen sich ein.
            wartet = zugstand(transkript) in ("ende", "abbruch") if transkript else False
            text = uebergib(neu, bilder_einfuegen=not wartet)
            if wartet and NACHTRAG_BILDER:
                import jarvis_anhaenge
                if any(jarvis_anhaenge.ist_bild(p) for p in NACHTRAG_BILDER):
                    try:
                        stelle = os.path.getsize(transkript)
                    except OSError:
                        stelle = 0
                    weg = bilder_einfuegen_jetzt(NACHTRAG_BILDER, text)
                    marke = next((n["nachtrag_id"] for n in neu if n.get("anhaenge")), neu[0]["nachtrag_id"])
                    if weg and not weg.startswith("fehler") and jarvis_anhaenge.angekommen(transkript, stelle, f"NACHTRAG {marke}"):
                        schreib(f"Warter: {len(neu)} Nachtrag/Nachträge samt Bildern eingefügt über „{weg}“")
                        return 0
                    schreib(f"Warter: Einfügen nicht bestätigt („{weg}“), Nachtrag geht als Text")
            sys.stderr.write(text)
            schreib(f"Warter: {len(neu)} Nachtrag/Nachträge übergeben, Sitzung wird geweckt")
            return 2
        return 0
    finally:
        try:
            if WARTER.read_text(encoding="utf-8").split()[:1] == [str(os.getpid())]:
                WARTER.unlink()
        except Exception:
            pass


# ---------------------------------------------------------------- Lokale Sitzungen (siehe Kopf)

ZEICHEN = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"   # wie Auftragsbuch.neueNummer in der App


def setze_auftrag(nummer: str) -> None:
    """Nummer der Sitzung und die Dateien, die daran hängen (Zustand, Sperre, Warter)."""
    global AUFTRAG, ZUSTAND, SPERRE, WARTER, FRAGE_WARTEN_S
    AUFTRAG = nummer
    FRAGE_WARTEN_S = frage_warten_s(nummer)
    ZUSTAND = ORDNER / f"hook-{nummer}.json"
    SPERRE = ORDNER / f"hook-{nummer}.lock"
    WARTER = ORDNER / f"warter-{nummer}.pid"


def lokale_nummer(sitzung: str) -> str:
    """Feste Nummer einer am Rechner gestarteten Sitzung aus ihrer session_id: Hook und jarvis_lokal.py kommen immer auf
    dieselbe, auch nach --resume. So entsteht in Jarvis nie ein zweiter Eintrag für dieselbe Sitzung."""
    zahl = int(hashlib.sha1(sitzung.encode("utf-8")).hexdigest(), 16)
    return "".join(ZEICHEN[(zahl >> (5 * i)) & 31] for i in range(5))


def _beruehre(datei: Path) -> None:
    try:
        ORDNER.mkdir(parents=True, exist_ok=True)
        datei.touch()
    except OSError:
        pass


def ist_entfernt() -> bool:
    return (ORDNER / f"entfernt-{AUFTRAG}").exists()


def merke_entfernt() -> None:
    if not ist_entfernt():
        schreib("In Jarvis entfernt: keine Meldungen mehr")
    _beruehre(ORDNER / f"entfernt-{AUFTRAG}")


def hook_marke() -> None:
    """Diese Sitzung hat die Hooks: jarvis_lokal.py liest sie dann nicht zusätzlich mit (sonst käme alles doppelt)."""
    _beruehre(ORDNER / f"lokal-{AUFTRAG}.hook")


def zugstand(pfad: str) -> str:
    """Wie der letzte Zug im Transkript endete: „ende“ (fertige Antwort), „abbruch“ (am Rechner mit Esc abgebrochen oder
    an einem API-Fehler stehen geblieben; dann kommt kein Stop-Hook) oder „“ (arbeitet noch bzw. unbekannt)."""
    try:
        with open(pfad, "rb") as f:
            groesse = os.fstat(f.fileno()).st_size
            f.seek(max(0, groesse - 400_000))
            zeilen = f.read().split(b"\n")
    except OSError:
        return ""
    for zeile in reversed(zeilen):
        if b'"type":"user"' not in zeile and b'"type":"assistant"' not in zeile:
            continue
        try:
            eintrag = json.loads(zeile)
        except Exception:
            continue
        if eintrag.get("isSidechain") or eintrag.get("type") not in ("user", "assistant"):
            continue
        nachricht = eintrag.get("message") or {}
        if eintrag.get("type") == "assistant":
            if eintrag.get("isApiErrorMessage"):
                return "abbruch"
            return "ende" if nachricht.get("stop_reason") == "end_turn" else ""
        return "abbruch" if "[Request interrupted" in json.dumps(nachricht.get("content"), ensure_ascii=False) else ""
    return ""


def lokal_angaben(sitzung: str, ordner: str, mit_hook: bool, name: str = "", link: str = "") -> dict:
    """Was Jarvis zum Anlegen und Anzeigen des Eintrags braucht. Name und Claude-App-Link stehen im Sitzungsregister von
    Claude Code (<Profil>/sessions/<pid>.json); ohne Register gelten Ordnername und kein Link."""
    if not name or not link:
        try:
            pid = os.environ.get("CLAUDE_PID", "")
            basis = Path(os.environ.get("CLAUDE_CONFIG_DIR") or Path.home() / ".claude")
            eintrag = json.loads((basis / "sessions" / f"{pid}.json").read_text(encoding="utf-8")) if pid else {}
            name = name or str(eintrag.get("name") or "")
            link = link or str(eintrag.get("bridgeSessionId") or "")
        except Exception:
            pass
        link = link or os.environ.get("CLAUDE_CODE_BRIDGE_SESSION_ID", "")
    return {"sitzung": sitzung, "name": (name or Path(ordner or ".").name or "Sitzung")[:60], "ordner": ordner[:200],
            "rechner": rechner(), "link": f"https://claude.ai/code/{link}" if link.startswith("session_") else "", "hook": mit_hook}


def registriere(transkript: str) -> bool:
    """Erste Meldung dieser Sitzung an Jarvis? Dann ab dem jetzigen Ende des Transkripts lesen: Eine lange (fortgesetzte)
    Sitzung schickt ihren ganzen Verlauf sonst noch einmal. True = neu, die Anmeldung ist zu senden."""
    with Sperre():
        z = lies_zustand()
        if z.get("lokal_seit"):
            return False
        try:
            groesse = os.path.getsize(transkript) if transkript else 0
        except OSError:
            groesse = 0
        z.update({"lokal_seit": time.time(), "beginn": time.time(), "stelle": groesse, "pruef_stelle": groesse})
        schreib_zustand(z)
        return True


def prompt(eingabe: dict) -> None:
    """UserPromptSubmit (lokal, async): Was Frank am Rechner eingibt, steht auch in Jarvis."""
    text = lesbar(str(eingabe.get("prompt") or ""))
    if not text or text.startswith(WARTER_PRAEFIXE) or text.startswith("<task-notification"):
        # Meldung eines Hintergrundlaufs: keine Eingabe von Frank.
        # Vom Frage-Warter getippt: Das meldet er selbst, und es ist keine Antwort auf andere offene Rückfragen.
        return
    with Sperre():
        z = lies_zustand()
        z.pop("frei_offen", None)   # Franks Eingabe beantwortet die freie Rückfrage
        offene_am_pc(z)             # und nach Esc am Dialog (dann kommt kein Stop) ist auch der zu
        erster = not z.get("auftrag_gemeldet")
        z["auftrag_gemeldet"] = True
        schreib_zustand(z)
    # Die erste Eingabe ist der Auftrag der Sitzung (Jarvis zeigt ihn über Rückfragen, wie bei eigenen Aufträgen).
    if erster:
        LOKAL_INFO["auftrag"] = text[:1500]
    melde_still("laeuft", "👤 Frank am PC: " + kuerze(text, 1500))


def ende(_: dict) -> None:
    """SessionEnd (lokal): Die Sitzung wurde am Rechner geschlossen. Sie bleibt dort fortsetzbar (claude --resume)."""
    melde_still_leer("⏹️ Am PC beendet. Fortsetzen geht dort mit claude --resume; Jarvis begleitet sie dann wieder.")


def melde_still_leer(schritt: str) -> None:
    """Eine Meldung, nach der die Sitzung nicht arbeitet (Anmeldung, Ende): Jarvis zeigt dann keine drehende Anzeige."""
    try:
        melde("laeuft", schritt, extra={"leerlauf": True})
    except Exception as fehler:
        schreib(f"Meldung nicht gesendet: {fehler}")


def lokal(art: str) -> int:
    """Einstieg der Profil-Hooks (siehe Kopf): nur in interaktiven, nicht von Jarvis gestarteten Claude-Code-Sitzungen."""
    global LOKAL
    try:
        eingabe = json.loads(sys.stdin.buffer.read().decode("utf-8") or "{}")
    except Exception:
        eingabe = {}
    sitzung = str(eingabe.get("session_id") or "")
    if AUFTRAG:
        # Jarvis-Sitzung: Ihre eigenen Hooks melden schon. Nur vermerken, damit jarvis_lokal.py sie nie als lokal zeigt.
        if sitzung and art == "warte":
            _beruehre(ORDNER / f"jarvis-{sitzung}.sitzung")
        return 0
    if FREMDE_CLI or not sitzung or os.environ.get("CLAUDE_CODE_ENTRYPOINT", "cli") != "cli":
        return 0
    if not (Path.home() / "SK" / "Jarvis" / "relay.properties").exists():
        return 0
    setze_auftrag(lokale_nummer(sitzung))
    LOKAL = True
    if ist_entfernt():
        return 0
    hook_marke()
    LOKAL_INFO.update(lokal_angaben(sitzung, str(eingabe.get("cwd") or os.getcwd()), True))
    try:
        if registriere(str(eingabe.get("transcript_path") or "")):
            melde_still_leer(f"💻 Gestartet auf dem PC ({rechner()}): Jarvis begleitet diese Sitzung. Rückfragen stellt sie nur am PC, "
                             "Nachträge gehen direkt in die Sitzung. Löschen entfernt sie nur aus Jarvis, am PC läuft sie weiter.")
        return {"post": post, "frage": frage, "stop": stop, "puls": puls, "warte": warte, "fehlschlag": fehlschlag,
                "prompt": prompt, "ende": ende}.get(art, lambda _: None)(eingabe) or 0
    except Exception as fehler:
        schreib(f"lokal {art}: {type(fehler).__name__}: {fehler}")
        return 0


# ---------------------------------------------------------------- Befehle auswerten (Bau, Git, Installation, APK-Update)
#
# Gemeldet wird nur, was ein Befehl wirklich getan hat (01.12.2026). Früher reichte „jarvis-install“ irgendwo im Befehl und
# „…STATUS=fehler“ irgendwo im Text: Jedes Lesen eines Installationsskripts meldete „🔴 Installation fehlgeschlagen“, jeder
# Hintergrundstart sofort „📲 Auf dem Handy installiert“. Jetzt:
#   - Die Befehlszeile wird wie von der Shell zerlegt (Anführungszeichen, Heredocs, Zeilenfortsetzungen); gezählt wird nur ein
#     Programm an Befehlsposition, auch hinter bash, timeout, nohup, env, ssh …, su -c, pwsh -File oder & "…bash.exe".
#   - Ergebnisse nur aus Statuszeilen am Zeilenanfang der echten Ausgabe (oder der Datei, in die der Schritt schreibt).
#   - Jeder Schritt wird für sich bewertet; der Exit-Status der ganzen Zeile zählt nur für ihren letzten Schritt.
#   - Läuft ein Schritt im Hintergrund, kommt „⏳ … läuft im Hintergrund“ und das Ergebnis, sobald es in seiner Ausgabe steht
#     (beim nächsten Werkzeug oder spätestens am Zugende).
# Die Präfixe „📲 Auf dem Handy installiert (WLAN)“, „🔴 Installation fehlgeschlagen“, „📦 Committet“ … liest
# ProgrammierAbschluss.kt; Tablet-Meldungen haben bewusst einen eigenen Anfang, sie gelten dort nicht als Handy-Ergebnis.

_HEREDOC = re.compile(r"<<-?\s*(['\"]?)(\w+)\1[^\n]*\n.*?\n[ \t]*\2[ \t]*(?=\n|$)", re.S)
_STATUS = re.compile(r"(?m)^(JARVIS_INSTALL_STATUS|APK_INSTALL_STATUS|AUF_BEIDE_STATUS)=(\w+)(?: \((.*)\))?[ \t]*$")
_WRAPPER = {"time", "nohup", "env", "exec", "command", "builtin", "caffeinate", "sudo"}
_SHELLS = {"bash", "sh", "zsh", "bash.exe", "sh.exe"}
_PWSH = {"pwsh", "pwsh.exe", "powershell", "powershell.exe"}


def befehlsteile(befehl: str) -> list[tuple[str, bool]]:
    """Zerlegt eine Befehlszeile an ;, &&, ||, |, & und Zeilenumbrüchen, aber nie innerhalb von Anführungszeichen.
    Liefert (Teil, im_hintergrund); im_hintergrund = der Teil endet mit einem einzelnen &."""
    text = _HEREDOC.sub("<<TEXT", befehl).replace("\\\n", " ")
    teile: list[tuple[str, bool]] = []
    aktuell, quote, i = [], "", 0
    while i < len(text):
        c = text[i]
        if quote:
            aktuell.append(c)
            if c == "\\" and quote == '"' and i + 1 < len(text):
                aktuell.append(text[i + 1]); i += 2; continue
            if c == quote:
                quote = ""
            i += 1; continue
        if c in "'\"":
            quote = c; aktuell.append(c); i += 1; continue
        zwei = text[i:i + 2]
        if zwei in ("&&", "||"):
            teile.append(("".join(aktuell), False)); aktuell = []; i += 2; continue
        if c == "&" and (i == 0 or text[i - 1] not in "<>") and not text[i + 1:i + 2] in (">",):
            teile.append(("".join(aktuell), True)); aktuell = []; i += 1; continue
        if c in ";\n" or (c == "|" and text[i - 1:i] != ">"):
            teile.append(("".join(aktuell), False)); aktuell = []; i += 1; continue
        aktuell.append(c); i += 1
    teile.append(("".join(aktuell), False))
    return [(t.strip(), bg) for t, bg in teile if t.strip()]


def _woerter(teil: str) -> list[str]:
    """Wörter eines Teils mit Anführungszeichen entfernt, Backslashes bleiben (Windows-Pfade)."""
    try:
        import shlex
        roh = shlex.split(teil, posix=False)
    except ValueError:
        roh = teil.split()
    return [w[1:-1] if len(w) >= 2 and w[0] == w[-1] and w[0] in "'\"" else w for w in roh]


def _name(pfad: str) -> str:
    return re.split(r"[\\/]", pfad)[-1].lower()


def aufrufe(befehl: str, tiefe: int = 0) -> list[dict]:
    """Die tatsächlich ausgeführten Programme einer Befehlszeile: je {prog, args, teil, letzter, bg}. Verschachtelte Aufrufe
    (bash -c, ssh host '…', su … -c '…') werden aufgelöst."""
    teile = befehlsteile(befehl)
    raus: list[dict] = []
    for n, (teil, bg) in enumerate(teile):
        w = _woerter(teil)
        while w and (w[0] in ("(", "{", "!") or re.match(r"^(?:export\s+)?\w+=", w[0]) or w[0] == "export"):
            w = w[1:]
        innen = None
        while w:
            k = _name(w[0])
            if k in _WRAPPER:
                w = w[1:]
                while w and (w[0].startswith("-") or re.match(r"^\w+=", w[0])):
                    w = w[1:]
            elif k in ("timeout", "gtimeout"):
                w = w[1:]
                while w and w[0].startswith("-"):
                    w = w[1:]
                w = w[1:]  # die Dauer
            elif k == "&":
                w = w[1:]
            elif k in _SHELLS:
                if len(w) > 2 and w[1] == "-c":
                    innen = w[2]; break
                if len(w) > 1 and w[1].startswith("-"):
                    w = []; break   # bash -n, bash -x … : Prüfung, kein Lauf
                w = w[1:]
            elif k in _PWSH:
                datei = [i for i, x in enumerate(w) if x.lower() in ("-file", "-f")]
                befehl_arg = [i for i, x in enumerate(w) if x.lower() in ("-command", "-c")]
                if datei and datei[0] + 1 < len(w):
                    w = w[datei[0] + 1:]
                elif befehl_arg and befehl_arg[0] + 1 < len(w):
                    innen = " ".join(w[befehl_arg[0] + 1:]); break
                else:
                    w = []
                break
            elif k == "su":
                c = [i for i, x in enumerate(w) if x == "-c"]
                innen = w[c[0] + 1] if c and c[0] + 1 < len(w) else None
                break
            elif k == "ssh":
                # ssh [Optionen] host Befehl …: Optionen mit Wert überspringen, dann der Host, dann der Befehl bis zur Umleitung.
                i = 1
                while i < len(w) and w[i].startswith("-"):
                    i += 2 if w[i] in ("-i", "-p", "-o", "-l", "-F", "-J", "-b", "-c", "-E", "-L", "-R", "-D", "-W") else 1
                befehl_teile = []
                for x in w[i + 1:]:
                    if re.match(r"^\d?>", x):
                        break
                    befehl_teile.append(x)
                innen = " ".join(befehl_teile) or None
                break
            else:
                break
        if innen and tiefe < 3:
            for a in aufrufe(innen, tiefe + 1):
                raus.append(dict(a, teil=teil, letzter=a["letzter"] and n == len(teile) - 1, bg=a["bg"] or bg))
            continue
        if w:
            raus.append({"prog": _name(w[0]), "args": w[1:], "teil": teil, "letzter": n == len(teile) - 1, "bg": bg})
    return raus


def roh_ausgabe(aus, eingabe: dict) -> str:
    """Die echte Ausgabe mit Zeilenumbrüchen (nicht das JSON darum, sonst greift kein Zeilenanfang)."""
    if isinstance(aus, dict):
        text = "\n".join(str(aus.get(k) or "") for k in ("stdout", "stderr", "output"))
    elif isinstance(aus, list):
        text = "\n".join(str(t.get("text", "")) if isinstance(t, dict) else str(t) for t in aus)
    else:
        text = str(aus or "")
    if eingabe.get("error"):
        text += "\n" + str(eingabe.get("error"))
    # Eigene Zeitstempel („12:47:28 JARVIS_…“) wie die echte Ausgabe lesen.
    return re.sub(r"(?m)^\d{2}:\d{2}:\d{2} ", "", text.replace("\r", ""))


def _kurz(text: str, n: int = 160) -> str:
    text = " ".join(str(text).split())
    return text if len(text) <= n else text[: n - 1].rstrip() + "…"


def _projekt(pfad: str) -> str:
    """…/<Projekt>/app/build/… → Projekt, sonst der Dateiname."""
    p = pfad.replace("\\", "/").strip("'\"")
    if "/app/build/" in p:
        return p.split("/app/build/")[0].rstrip("/").split("/")[-1]
    return p.split("/")[-1]


def _apks(args: list[str]) -> str:
    return ", ".join(_projekt(a) for a in args if a.lower().endswith(".apk")) or "App"


def _ziel(args: list[str]) -> str:
    for i, a in enumerate(args[:-1]):
        if a.lower() in ("--ziel", "-ziel") and args[i + 1].lower() == "tablet":
            return "Tablet"
    return "Handy"


def _geraet_von_adresse(adresse: str) -> str:
    """Handy oder Tablet zu einer adb-Adresse: Tunnel-IP oder Seriennummer aus Werkzeuge/adb-wlan/geraete.json."""
    try:
        geraete = json.loads((Path(__file__).resolve().parents[3] / "Werkzeuge" / "adb-wlan" / "geraete.json").read_text(encoding="utf-8"))
        host = adresse.rsplit(":", 1)[0]
        for name, g in geraete.items():
            if host in (g.get("tunnelIp"), g.get("serial")) or adresse == g.get("serial"):
                return "Tablet" if name == "tablet" else "Handy"
    except Exception:
        pass
    return "Handy"


def _fehl_meldung(geraet: str, rest: str) -> str:
    """Handy: der Anfang, den ProgrammierAbschluss als Handy-Ergebnis liest; Tablet: eigener Anfang."""
    return ("🔴 Installation fehlgeschlagen" if geraet == "Handy" else "🔴 Installation auf dem Tablet fehlgeschlagen") + rest


def _ausgabe_je_lauf(text: str) -> list[str]:
    """Teilt die Ausgabe nach Statuszeilen: je beendetem Installationslauf ein Abschnitt (mehrere Läufe in einer Zeile)."""
    abschnitte, start = [], 0
    for m in _STATUS.finditer(text):
        abschnitte.append(text[start:m.end()])
        start = m.end()
    return abschnitte


def install_ergebnis(text: str, prog: str, args: list[str]) -> list[str] | None:
    """Meldungen zu einem beendeten Lauf von jarvis-install, apk-install oder auf-beide; None, solange keine Statuszeile da ist."""
    status = _STATUS.findall(text)
    if not status:
        return None
    if prog == "auf-beide.sh":
        gut: dict[str, list[str]] = {}
        weg_je: dict[str, str] = {}
        schlecht: dict[str, list[str]] = {}
        for g, adresse, app, erg in re.findall(r"(?m)^(handy|tablet) \(([^)]+)\): (.+?) → (.*)$", text):
            name = g.capitalize()
            if erg.startswith("installiert") or erg.startswith("JARVIS_INSTALL_STATUS=installiert"):
                gut.setdefault(name, []).append(app)
                weg_je[name] = installweg(f"adb -s {adresse}")
            else:
                grund = re.sub(r"^(?:\w+_STATUS=)?fehler \((.*)\)$", r"\1", erg)
                schlecht.setdefault(name, []).append(f"{app} ({_kurz(grund, 120)})")
        for g in re.findall(r"(?m)^(handy|tablet): nicht erreichbar$", text):
            schlecht.setdefault(g.capitalize(), []).append("Gerät nicht erreichbar")
        raus = [f"📲 Auf dem {g} installiert{weg_je.get(g, '')}: {', '.join(apps)}" for g, apps in gut.items()]
        raus += [_fehl_meldung(g, f" auf dem {g}: " + "; ".join(f)) for g, f in schlecht.items()]
        return raus or [_fehl_meldung("Handy", ": " + _kurz(status[-1][2] or "kein Ergebnis", 160))]
    geraet = _ziel(args)
    art, wert, rest = status[-1]
    weg = installweg(f"adb -s {rest}") if wert == "installiert" and rest else ""
    # Sammelinstallation: je App eine Zeile „Ergebnis: <Name> installiert | nicht installiert (<Grund>)“.
    ok = re.findall(r"(?m)^Ergebnis: (.+?) installiert$", text)
    nein = re.findall(r"(?m)^Ergebnis: (.+?) nicht installiert \((.*)\)$", text)
    if ok or nein:
        if not weg:
            m = re.search(r"über (\S+:\d+) \.\.\.", text)
            weg = installweg(f"adb -s {m.group(1)}") if m else ""
        raus = [f"📲 Auf dem {geraet} installiert{weg}: {', '.join(ok)}"] if ok else []
        if nein:
            raus.append(_fehl_meldung(geraet, f" auf dem {geraet}: " + "; ".join(f"{n} ({_kurz(g, 100)})" for n, g in nein)))
        return raus
    apps = re.findall(r"(?m)^App: (.+?) \([^()]*\), (Update|Erstinstallation)$", text)
    was = f"{apps[-1][0]} ({apps[-1][1]})" if apps else _apks(args)
    if wert == "installiert":
        return [f"📲 Auf dem {geraet} installiert{weg}: {was}"]
    return [_fehl_meldung(geraet, f": {was} auf dem {geraet}: {_kurz(rest or 'ohne Grund', 160)}")]


def _art(a: dict) -> str:
    """Welche Art Schritt: install, apk-update, bau, commit, push, adb-install oder leer."""
    prog, args = a["prog"], a["args"]
    if prog in ("jarvis-install.sh", "jarvis-install.ps1", "auf-beide.sh", "apk-install.sh"):
        return "install"
    if prog == "apk-update.ps1":
        return "apk-update"
    if prog in ("gradlew", "gradlew.bat") and _bau_tasks(args):
        return "bau"
    if prog in ("git", "git.exe"):
        rest = list(args)
        while rest and rest[0] in ("-C", "-c"):
            rest = rest[2:]
        if rest and rest[0] == "commit" and not {"--dry-run"} & set(rest):
            return "commit"
        if rest and rest[0] == "push" and not {"-n", "--dry-run"} & set(rest):
            return "push"
        return ""
    if prog in ("adb", "adb.exe") and any(x in ("install", "install-multiple") for x in args):
        return "adb-install"
    return ""


def _bau_tasks(args: list[str]) -> list[str]:
    return [x for x in args if not x.startswith("-") and re.match(r"^(?::?[\w-]+:)*(assemble\w*|install\w*|bundle\w*|build)$", x)]


def _umleitung(teil: str) -> str:
    """Die Datei, in die dieser Teil seine Ausgabe schreibt (> datei), sonst leer."""
    for _, ziel in reversed(re.findall(r"(?:^|\s)\d?>>?\s*(['\"]?)([^\s'\";|&]+)\1", teil)):
        if ziel not in ("/dev/null",) and not ziel.startswith("&"):
            return os.path.expanduser(ziel)
    return ""


def _claude_ausgabe(aus) -> str:
    """Die Ausgabedatei, in die Claude Code einen in den Hintergrund geschobenen Befehl schreibt."""
    kennung = aus.get("backgroundTaskId") if isinstance(aus, dict) else ""
    if not kennung:
        return ""
    import glob
    import tempfile
    for basis in {tempfile.gettempdir(), "/tmp", "/private/tmp"}:
        treffer = glob.glob(os.path.join(basis, "claude*", "*", "*", "tasks", f"{kennung}.output"))
        if treffer:
            return treffer[0]
    return ""


def _lies(datei: str) -> str:
    try:
        return roh_ausgabe(Path(datei).read_text(encoding="utf-8", errors="replace"), {})
    except OSError:
        return ""


def schritt_ergebnis(art: str, a: dict, text: str, gescheitert: bool) -> list[str] | None:
    """Meldungen zu einem beendeten Schritt; None = (noch) kein Ergebnis erkennbar. [gescheitert] = Exit-Status ungleich 0,
    nur für den letzten Schritt einer Zeile bekannt."""
    args = a["args"]
    if art == "install":
        return install_ergebnis(text, a["prog"], args)
    if art == "apk-update":
        m = re.search(r"(?m)^APK_UPDATE_STATUS=(\w[\w-]*)", text)
        projekt = next((args[i + 1] for i, x in enumerate(args[:-1]) if x.lower() == "-projekt"), "")
        name = f" ({projekt})" if projekt else ""
        if not m:
            return [f"🔴 APK-Update fehlgeschlagen{name}: abgebrochen ohne Ergebnis"] if gescheitert else None
        s = m.group(1)
        if s == "fehler":
            grund = re.search(r"(?m)^APK_UPDATE_FEHLER=(.*)$", text)
            return [f"🔴 APK-Update fehlgeschlagen{name}" + (f": {_kurz(grund.group(1), 140)}" if grund else "")]
        return [{"gestartet": f"☁️ APK-Update gestartet{name}, Upload läuft im Hintergrund",
                 "laeuft": f"☁️ APK-Update gestartet{name}, Upload läuft im Hintergrund",
                 "ok": f"☁️ APK-Update für UpdateStation bereit{name}",
                 "already-current": f"☁️ APK-Update für UpdateStation bereit{name}",
                 "ausgesetzt": f"⏸️ APK-Update ausgesetzt, kein Upload{name}",
                 "vorbereitet": f"📝 APK-Update vorbereitet{name}: Versionslog ergänzt, noch nichts hochgeladen"}.get(s, f"APK-Update{name}: {s}")]
    if art == "bau":
        tasks = ", ".join(_bau_tasks(args))
        if re.search(r"(?m)^BUILD FAILED", text) or gescheitert:
            return [f"🔴 Bau fehlgeschlagen ({tasks})"]
        if re.search(r"(?m)^BUILD SUCCESSFUL", text) or not a["bg"]:
            return [f"🔨 Bau erfolgreich ({tasks})"]
        return None
    if art == "push":
        if re.search(r"! \[(?:rejected|remote rejected)\]|error: failed to push|fatal: ", text) or gescheitert:
            return ["🔴 Push fehlgeschlagen"]
        if re.search(r"->|Everything up-to-date", text) or not a["bg"]:
            return ["⬆️ Gepusht"]
        return None
    if art == "commit":
        if re.search(r"nothing to commit|no changes added to commit|nichts zu committen", text) or gescheitert:
            return ["🔴 Commit fehlgeschlagen"]
        return ["📦 Committet"]
    if art == "adb-install":
        s = next((args[i + 1] for i, x in enumerate(args[:-1]) if x == "-s"), "")
        geraet = _geraet_von_adresse(s) if s else "Handy"
        weg = installweg(f"adb -s {s}") if s else ""
        if re.search(r"(?m)^Success", text) and not gescheitert:
            return [f"📲 Auf dem {geraet} installiert{weg}: {_apks(args)}"]
        fehler = re.search(r"(?m)^(?:Failure|adb: failed).*$|INSTALL_FAILED_\w+", text)
        if fehler or gescheitert:
            return [_fehl_meldung(geraet, f": {_apks(args)}" + (f": {_kurz(fehler.group(0), 140)}" if fehler else ""))]
        return None
    return None


_LAEUFT = {"install": "Installation", "apk-update": "APK-Update", "bau": "Bau", "push": "Push", "commit": "Commit", "adb-install": "Installation"}


def befehl_meldungen(befehl: str, aus, eingabe: dict, z: dict) -> list[str]:
    """Was dieser Befehl tatsächlich getan hat, als lesbare Meldungen für Jarvis (leer = nichts Meldenswertes)."""
    text = roh_ausgabe(aus, eingabe)
    gescheitert = eingabe.get("hook_event_name") == "PostToolUseFailure" or (isinstance(aus, dict) and bool(aus.get("interrupted")))
    claude_hg = isinstance(aus, dict) and bool(aus.get("backgroundTaskId"))
    schritte = [(a, _art(a)) for a in aufrufe(befehl)]
    schritte = [(a, art) for a, art in schritte if art]
    installs = [a for a, art in schritte if art == "install"]
    abschnitte = _ausgabe_je_lauf(text)
    raus: list[str] = []
    # Leitet die Zeile die Ausgabe am Ende um („… | while …; done > lauf.log“), gilt diese Datei für Installationen ohne eigene.
    zeilen_datei = _umleitung(befehlsteile(befehl)[-1][0]) if befehlsteile(befehl) else ""
    for a, art in schritte:
        hintergrund = a["bg"] or claude_hg
        a = dict(a, bg=hintergrund)
        datei = _umleitung(a["teil"]) or (zeilen_datei if art == "install" else "")
        # Was dieser Schritt geschrieben hat: seine Umleitungsdatei, sonst die gemeinsame Ausgabe (je Lauf ein Abschnitt).
        if datei and not hintergrund:
            eigen = _lies(datei)
        elif art == "install" and len(installs) > 1 and installs.index(a) < len(abschnitte):
            eigen = abschnitte[installs.index(a)]
        else:
            eigen = text
        ergebnis = schritt_ergebnis(art, a, eigen, gescheitert and a["letzter"] and not hintergrund)
        if ergebnis is not None:
            raus += ergebnis
            continue
        if hintergrund:
            quelle = datei or _claude_ausgabe(aus)
            ziel = ("Handy und Tablet" if a["prog"] == "auf-beide.sh" else _ziel(a["args"])) if art == "install" else ""
            was = f": {_apks(a['args'])} → {ziel}" if art == "install" else ""
            raus.append(f"⏳ {_LAEUFT[art]} läuft im Hintergrund{was}")
            if quelle:
                z.setdefault("installationen", []).append({"datei": quelle, "art": art, "aufruf": a, "seit": time.time()})
    return raus


def hintergrund_ergebnisse(z: dict) -> list[str]:
    """Meldungen zu Schritten, die im Hintergrund liefen und jetzt ein Ergebnis in ihrer Ausgabe haben. Nach 3 Stunden ohne
    Ergebnis eine ehrliche Meldung statt stillem Verwerfen."""
    raus, bleibt = [], []
    for lauf in z.get("installationen", []):
        a = lauf.get("aufruf")
        if not isinstance(a, dict):   # Eintrag aus einer älteren Fassung
            continue
        a = dict(a, bg=True)
        ergebnis = schritt_ergebnis(lauf.get("art", "install"), a, _lies(lauf["datei"]), False)
        if ergebnis is not None:
            raus += ergebnis
        elif time.time() - lauf.get("seit", 0) < 3 * 3600:
            bleibt.append(lauf)
        else:
            raus.append(f"⚠️ {_LAEUFT.get(lauf.get('art', 'install'), 'Lauf')} im Hintergrund ohne Ergebnis nach 3 Stunden: {_apks(a.get('args', []))}")
    z["installationen"] = bleibt
    return raus


# ---------------------------------------------------------------- Ereignisse

def post(eingabe: dict) -> None:
    werkzeug = eingabe.get("tool_name", "")
    ein = eingabe.get("tool_input") or {}
    aus = eingabe.get("tool_response")
    erledigt = []
    with Sperre():
        z = lies_zustand()
        sperr = pruefe_transkript(eingabe, z)
        if nach_fehler_begonnen(z):
            sperr += sperre_aufheben(z, f"Werkzeug {werkzeug} lief")
        # Zuerst, was die KI seit dem letzten Werkzeug geschrieben hat: sofort, jeder Text als eigene Meldung.
        raus = [("laeuft", "💬 " + text) for text in neue_texte(eingabe, z)]
        # Eine Rückfrage, die am Rechner (Terminal, Claude-App) beantwortet wurde: AskUserQuestion ist gelaufen. Läuft danach
        # ein anderes Werkzeug, ist jede noch am Rechner offene Frage ebenfalls erledigt (abgebrochen oder anders beantwortet).
        if werkzeug == "AskUserQuestion":
            erledigt = [(v["frage_id"], "beantwortet_am_pc", antwort_text(aus)) for _, v in offene_am_pc(z, str(eingabe.get("tool_use_id") or ""))]
        else:
            erledigt = [(v["frage_id"], v.get("ausgang") or "erledigt", v.get("text", "")) for _, v in offene_am_pc(z, nur_rechner=False)]
        # Im Hintergrund gestartete Installationen, deren Ergebnis inzwischen in ihrer Ausgabedatei steht: sofort melden.
        nachgereicht = hintergrund_ergebnisse(z)
        z["offen"] += nachgereicht
        if werkzeug in ("Edit", "Write", "MultiEdit", "NotebookEdit"):
            pfad = ein.get("file_path") or ein.get("notebook_path") or ""
            if pfad:
                z["dateien"].append(Path(pfad).name)
            raus += sammel(z, None)
        elif werkzeug in ("Bash", "PowerShell"):
            befehl = str(ein.get("command", ""))
            for meldung in befehl_meldungen(befehl, aus, eingabe, z):
                raus += sammel(z, meldung)
            raus += sammel(z, None, sofort=bool(z["offen"]))
        else:
            raus += sammel(z, None)
        if nachgereicht and z["offen"]:
            raus += sammel(z, None, sofort=True)
        schreib_zustand(z)
    sende_sperre(sperr)
    sende(raus)
    # post läuft async mit 15 s Zeitlimit: höchstens zwei Versuche (je bis 5 s). Ging der Ausgang nicht durch, bleibt die Frage
    # vorgemerkt, und das nächste Werkzeug oder der Stop meldet ihn erneut.
    for frage_id, status, text in erledigt:
        if not frage_status(frage_id, status, antwort=text, versuche=2):
            merke_frage(f"nachmelden-{frage_id}", frage_id, "am_pc", ausgang=status, text=text)


def antwort_text(antwort) -> str:
    """Die Antworten aus dem Ergebnis von AskUserQuestion als lesbarer Text (Format laut Doku: Frage -> label, mehrere mit Komma)."""
    if isinstance(antwort, dict):
        werte = antwort.get("answers") if isinstance(antwort.get("answers"), dict) else None
        if werte:
            return "; ".join(f"{v}" for v in werte.values() if str(v).strip())
        return "; ".join(str(v) for k, v in antwort.items() if isinstance(v, str) and v.strip() and k not in ("questions",))[:2000]
    if isinstance(antwort, list):
        return " ".join(antwort_text(t) if not isinstance(t, dict) or t.get("type") != "text" else str(t.get("text", "")) for t in antwort)[:2000]
    return str(antwort or "")[:2000]


def merke_frage(tool_use_id: str, frage_id: str, status: str, ausgang: str = "", text: str = "") -> bool:
    """Welche frage_id zu welchem AskUserQuestion-Aufruf gehört und wo sie steht (jarvis, am_pc, warter = Dialog offen und
    Frage-Warter wartet, tippt = er tippt gerade): post meldet dann den Ausgang. False, wenn die Sperre belegt war."""
    try:
        with Sperre():
            z = lies_zustand()
            fragen = z.setdefault("fragen", {})
            fragen[tool_use_id or frage_id] = {"frage_id": frage_id, "status": status, "ausgang": ausgang, "text": text}
            z["fragen"] = dict(list(fragen.items())[-20:])
            schreib_zustand(z)
            return True
    except SperreBelegt as fehler:
        schreib(f"merke_frage: {fehler}")
        return False


def offene_am_pc(z: dict, tool_use_id: str | None = None, nur_rechner: bool = True) -> list[tuple[str, dict]]:
    """Fragen, die am Rechner offen sind; mit [tool_use_id] nur diese (auch eine, die noch in Jarvis wartete). Nimmt sie aus
    dem Zustand (einmal melden). Ohne [tool_use_id] nie eine, auf die der Frage-Hook oder der Frage-Warter gerade noch wartet.
    [nur_rechner] False lässt lokale Rückfragen stehen: Ihr Dialog ist noch offen, während ein Hintergrundagent weiterarbeitet."""
    fragen = z.get("fragen") or {}
    erlaubt = ("am_pc", "jarvis", "warter") if tool_use_id else ("am_pc",)
    treffer = [(k, v) for k, v in fragen.items() if v.get("status") in erlaubt and (tool_use_id is None or k == tool_use_id)
               and (nur_rechner or not str(v.get("frage_id", "")).startswith(NUR_RECHNER))]
    for k, _ in treffer:
        fragen.pop(k, None)
    return treffer


def ist_tablet_frage(text: str) -> bool:
    """Die Frage, ob eine App zusätzlich aufs Tablet installiert werden soll (nicht: Fragen zum Tablet-Layout)."""
    import jarvis_review_max
    text = jarvis_review_max.ohne_empfehlung(text)
    return bool(re.search(r"(?i)tablet", text)) and bool(re.search(r"(?i)install|aufs\s+tablet|auch\s+auf\s+(?:das|dem)\s+tablet", text))


def tablet_fragen(fragen: list) -> set[str]:
    """Die Texte der Tablet-Fragen einer Runde; das Review-Angebot („Ja, Standard“) zählt nie dazu."""
    import jarvis_review_max
    return {str(f.get("question", "")) for f in fragen if isinstance(f, dict) and ist_tablet_frage(str(f.get("question", "")))
            and not jarvis_review_max.bietet_standard(f)}


def ist_review_frage(f: dict) -> bool:
    """Die Code-Review-Frage am Ende (Text oder Überschrift), nicht eine Frage nach Befunden oder Fixes."""
    import jarvis_review_max
    frage_text = jarvis_review_max.ohne_empfehlung(f.get("question", ""))
    text = frage_text + " " + str(f.get("header", ""))
    # Das Angebot mit „Ja, Standard“ ist immer die Review-Frage, gleich was im Grund der Empfehlung steht.
    if jarvis_review_max.bietet_standard(f) and re.search(r"(?i)review", text):
        return True
    return bool(re.search(r"(?i)review", text)) and not re.search(r"(?i)befund\w*\s+(?:beheb|fix)|beheben|fixen", frage_text)


def empfehlung_verlangen(fragen: list) -> bool:
    """Fehlt im Review-Angebot die Zeile „Empfehlung: Code-Review JA/NEIN“, geht die Runde einmal an die Sitzung zurück (Franks Vorgabe
    vom 25.12.2026). Nur einmal je Runde: Kommt sie wieder ohne, erscheint die Frage trotzdem, statt dass die Sitzung daran hängt."""
    import jarvis_review_max
    angebote = [f for f in fragen if ist_review_frage(f) and jarvis_review_max.bietet_standard(f)]
    if not angebote:
        return False
    fehlt = not all(jarvis_review_max.empfehlung(f.get("question", "")) for f in angebote)
    try:
        with Sperre():
            z = lies_zustand()
            verlangen = fehlt and not z.get("empfehlung_verlangt")
            z["empfehlung_verlangt"] = verlangen
            schreib_zustand(z)
    except SperreBelegt as fehler:
        schreib(f"Empfehlung nicht geprüft: {fehler}")
        return False
    return verlangen


def tablet_antwort(antwort: str) -> str:
    """Franks Vorgabe vom 21.11.2026: aufs Tablet nur nach ausdrücklichem Ja von Frank. Alles andere wird zum Nein."""
    a = str(antwort or "").strip()
    if re.match(r"(?i)^(?:ja|yes)\b", a) and not re.search(r"(?i)standard|ausführlich|maximal|gründlich|review|befund|\(von jarvis", a):
        return a
    return (f"Nein (kein ausdrückliches Ja zur Tablet-Frage: „{a[:120]}“). Die App NICHT aufs Tablet installieren, "
            "keinen Verbindungs- oder Installationsversuch am Tablet.")


def ohne_antwort(ein: dict, fragen: list, grund: str) -> dict:
    """
    Antwort an Franks Stelle, wenn keine kam: Die Sitzung darf nie an einem offenen Dialog stehen bleiben (Vorgabe vom
    23.10.2026). Jede Frage bekommt die Anweisung, selbst zu entscheiden und weiterzuarbeiten, die Review-Frage seit 07.11.2026 auch.
    Als updatedInput, damit es auch das OpenCode-Plugin übernimmt (das wertet nur answers aus).
    """
    import jarvis_review_max
    antworten = {}
    for f in fragen:
        frage_text = str(f.get("question", ""))
        kern = jarvis_review_max.ohne_empfehlung(frage_text)
        labels = [str(o.get("label", "")) for o in f.get("options") or [] if isinstance(o, dict)]
        # Werkzeugbau: Eine Freigabe (Kosten, Zugriff, Konto, Löschen, Installation) wird nie durch Schweigen erteilt.
        if AUFTRAG.startswith("W0") and (str(f.get("header", "")).lower().startswith("freigabe") or frage_text.upper().startswith("FREIGABE")):
            antworten[frage_text] = (f"Keine Freigabe von Frank ({grund}). Führe den betroffenen Schritt NICHT aus. Melde ihn als blockiert, "
                                     "nenne den kleinsten nötigen nächsten Schritt und erledige die übrigen sicheren Teile.")
            continue
        # Franks Vorgabe vom 21.11.2026: Aufs Tablet nur nach ausdrücklichem Ja; Schweigen heißt Nein, ohne Verbindungsversuch.
        if frage_text in tablet_fragen([f]):
            antworten[frage_text] = (f"Nein (keine Antwort von Frank, {grund}). Die App NICHT aufs Tablet installieren, keinen "
                                     "Verbindungs- oder Installationsversuch am Tablet.")
            continue
        # Franks Vorgabe vom 07.11.2026: Auch beim Angebot eines Code-Reviews entscheidet die Sitzung nach Ablauf selbst (früher Nein).
        if re.search(r"(?i)code[- ]?review", kern) and not re.search(r"(?i)befund|beheb|fix", kern):
            antworten[frage_text] = (f"Keine Antwort von Frank ({grund}). Nicht erneut fragen und nicht warten: Entscheide selbst, ob ein "
                                     "Code-Review hier sinnvoll ist (bei kleinen, risikoarmen Änderungen Nein, bei größeren oder heiklen "
                                     "„Ja, Standard“), führe es gegebenenfalls aus und nenne die Entscheidung in der Abschlussmeldung.")
        else:
            empfohlen = next((l for l in labels if re.search(r"(?i)recommended|empfohlen", l)), "")
            antworten[frage_text] = (f"Keine Antwort von Frank ({grund}). Halte fest, dass er nicht geantwortet hat. Nicht erneut fragen "
                                     "und nicht warten: Überlege selbst die bestmögliche Lösung"
                                     + (f" (empfohlen war „{empfohlen}“)" if empfohlen else "")
                                     + ", baue sie ein, arbeite weiter und nenne die Entscheidung in der Abschlussmeldung.")
    return {"hookSpecificOutput": {
        "hookEventName": "PreToolUse",
        "permissionDecision": "allow",
        "permissionDecisionReason": grund + ".",
        "updatedInput": {**ein, "answers": antworten},
    }}


def weiter_ohne_antwort(grund: str) -> str:
    """Anweisung an die Sitzung, wenn eine freie Rückfrage am Zugende ohne Antwort blieb (Stop-Hook, decision block)."""
    return (f"{grund}: Frank hat auf deine Frage nicht geantwortet. Halte das fest und frag nicht erneut. Geht es um das Angebot "
            "eines Code-Reviews, entscheide selbst, ob es sinnvoll ist (klein und risikoarm: nein). Eine Frage nach der Installation aufs Tablet heißt Nein, ohne Tablet-Versuch. Ist es nur ein Angebot oder Vorschlag für Zusatzarbeit, setze nichts davon um und beende "
            "den Zug mit einem Satz. Sonst überlege selbst die bestmögliche Lösung, baue sie ein, arbeite weiter und nenne die "
            "Entscheidung in der Abschlussmeldung.")


def frage_ziel() -> dict:
    """Wohin der Frage-Warter tippen kann: {"art": "konsole", "pid"} (Windows, Claude Code im Terminal) oder {"art": "tmux",
    "bereich", "pid"} (macOS/Linux in tmux), sonst {}. Ohne Ziel (Server, OpenCode, Terminal.app ohne tmux: „do script“ kann
    kein einzelnes ESC senden) wartet der Hook selbst."""
    # Nur die Terminal-CLI liest Tastenereignisse (nicht IDE, Desktop-App, SDK).
    # Server: Jarvis-Aufträge warten im Hook; eine dort von Hand gestartete Sitzung läuft in tmux und bekommt so ihre Frist.
    if FREMDE_CLI or (os.environ.get("JARVIS_SERVER") and not LOKAL) or os.environ.get("CLAUDE_CODE_ENTRYPOINT", "cli") != "cli":
        return {}
    pid = claude_pid()
    if not pid:
        return {}
    try:
        import jarvis_anhaenge
        if os.name == "nt":
            return {"art": "konsole", "pid": pid} if jarvis_anhaenge.konsole_tippen(pid, []) else {}
        bereich = jarvis_anhaenge.tmux_bereich()
        return {"art": "tmux", "bereich": bereich, "pid": pid} if bereich else {}
    except Exception as fehler:
        schreib(f"Ziel für die Rückfrage: {type(fehler).__name__}: {fehler}")
        return {}


def tippe_ins_ziel(ziel: dict, schritte: list[tuple[str, float]]) -> bool:
    import jarvis_anhaenge
    if ziel.get("art") == "tmux":
        return jarvis_anhaenge.tmux_tippen(str(ziel.get("bereich", "")), schritte)
    return jarvis_anhaenge.konsole_tippen(int(ziel.get("pid") or 0), schritte)


def starte_frage_warter(daten: dict) -> bool:
    """Startet den Frage-Warter abgekoppelt: ohne geerbte Griffe, sonst wartete Claude Code auf ihn wie auf den Hook."""
    import subprocess
    try:
        ORDNER.mkdir(parents=True, exist_ok=True)
        datei = ORDNER / f"frage-{daten['frage_id']}.json"
        datei.write_text(json.dumps(daten, ensure_ascii=False), encoding="utf-8")
    except OSError as fehler:
        schreib(f"Frage-Warter: {fehler}")
        return False
    befehl = [sys.executable, str(Path(__file__).resolve()), "frage-warter", str(datei)]
    if os.name != "nt":
        try:
            subprocess.Popen(befehl, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                             close_fds=True, start_new_session=True, cwd=str(ORDNER))
            return True
        except OSError as fehler:
            schreib(f"Frage-Warter starten: {fehler}")
            datei.unlink(missing_ok=True)
            return False
    flags = 0x00000008 | 0x00000200   # DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP
    for f in (flags | 0x01000000, flags):   # zuerst mit CREATE_BREAKAWAY_FROM_JOB, falls der Job das erlaubt
        try:
            subprocess.Popen(befehl, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                             close_fds=True, creationflags=f, cwd=str(ORDNER))
            return True
        except OSError as fehler:
            schreib(f"Frage-Warter starten ({f:#x}): {fehler}")
    datei.unlink(missing_ok=True)
    return False


class DialogBlick:
    """Steht der Dialog noch? Nein, sobald post ihn erledigt hat, das Transkript ein Ergebnis zu ihm hat (am Rechner beantwortet
    oder mit ESC abgelehnt) oder Claude beendet ist. Liest vom Transkript nur, was seit dem Stellen der Frage dazukam."""

    def __init__(self, schluessel: str, tool_use_id: str, transkript: str, pid: int, start: str):
        self.schluessel, self.tool_use_id, self.transkript, self.pid, self.start = schluessel, tool_use_id, transkript, pid, start
        self.marke = f'"tool_use_id":"{tool_use_id}"'.encode()
        self.am_rechner = False   # True: Das Transkript hat ein Ergebnis zum Dialog (am Rechner beantwortet oder abgelehnt)
        try:
            # Großzügig zurück: Ein schnell am Rechner gegebenes, langes Ergebnis kann schon vor dem Start des Warters dastehen.
            self.ab = max(0, os.path.getsize(transkript) - 200_000) if transkript else 0
        except OSError:
            self.ab = 0

    def offen(self, erlaubt: tuple = ("warter",)) -> bool:
        try:
            eintrag = (lies_zustand().get("fragen") or {}).get(self.schluessel)
        except Exception:
            eintrag = {"status": erlaubt[0]}
        if not eintrag or eintrag.get("status") not in erlaubt:
            return False
        if self.tool_use_id and self.transkript:
            try:
                with open(self.transkript, "rb") as f:
                    f.seek(self.ab)
                    neu = f.read()
                if self.marke in neu:
                    self.am_rechner = True
                    return False
                self.ab += max(0, len(neu) - len(self.marke))
            except OSError:
                pass
        try:
            return lebt(self.pid, self.start)
        except Exception:
            return True


def antwort_aus_jarvis(antwort: dict, fragen: list) -> dict:
    """Franks Antworten aus Jarvis je Frage; nur Freitext (Sprache) gilt für jede Frage."""
    antworten = {str(k): str(v) for k, v in (antwort.get("antworten") or {}).items() if str(v).strip()}
    zusatz = str(antwort.get("text", "")).strip()
    if zusatz and not antworten:
        antworten = {str(f.get("question", "")): zusatz for f in fragen if isinstance(f, dict)}
        # Franks Vorgabe vom 21.11.2026: Ein Freitext gilt für alle Fragen der Runde; ein „Ja, Standard“ zum Review darf dabei
        # nicht als Ja zum Tablet zählen.
        if len(antworten) > 1:
            for frage_text in antworten:
                if frage_text in tablet_fragen(fragen):
                    antworten[frage_text] = (f"Frank sagte per Sprache für die ganze Runde: „{zusatz}“. Nur wenn er darin das Tablet "
                                             "ausdrücklich bejaht, gilt Ja; sonst Nein, ohne Tablet-Versuch.")
        return review_max(antworten, fragen)
    # Auch eine Auswahl gilt fürs Tablet nur als ausdrückliches Ja (etwa falsch zugeordnet: „Ja, Standard“ war fürs Review).
    bekannt = {str(f.get("question", "")) for f in fragen if isinstance(f, dict)}
    for frage_text in list(antworten):
        if frage_text in tablet_fragen(fragen) or (frage_text not in bekannt and ist_tablet_frage(frage_text)):
            antworten[frage_text] = tablet_antwort(antworten[frage_text])
    return review_max(antworten, fragen)


def nur_antworten(antworten: dict) -> str:
    """Für die Anzeige in Jarvis nur Franks Wahl; die angehängte Review-Anweisung geht allein an die Sitzung."""
    import jarvis_review_max
    return "; ".join(jarvis_review_max.nur_antwort(v) for v in antworten.values())


def review_max(antworten: dict, fragen: list) -> dict:
    """Franks Vorgabe vom 01.12.2026 (SAX7L, N7F895): Nur Franks eigene Wahl „Ja, maximales Review“ (früher „sehr ausführlich“) in Jarvis (Handy wie Tablet,
    beide über /pc/antwort) bekommt die Zusatzvorgaben für /code-review max (jarvis_review_max.py). „Ja, Standard“ bekommt seit
    22.12.2026 die Vorgaben für zwei Agenten (high, 20 Befunde, Gegenprüfung); Nein bleibt unverändert."""
    import jarvis_review_max
    # Nur das Angebot selbst (Option „Ja, Standard“), nie eine andere Frage, in der „Review“ vorkommt („… 35 Befunde, beheben?“).
    angebote = {str(f.get("question", "")) for f in fragen if isinstance(f, dict) and ist_review_frage(f) and jarvis_review_max.bietet_standard(f)}
    for frage_text, antwort in list(antworten.items()):
        if frage_text in angebote and jarvis_review_max.ist_sehr_ausfuehrlich(antwort):
            antworten[frage_text] = jarvis_review_max.review_max_antwort(antwort, FREMDE_CLI)
        elif frage_text in angebote and jarvis_review_max.ist_gruendlich(antwort):
            antworten[frage_text] = jarvis_review_max.review_gruendlich_antwort(antwort, FREMDE_CLI)
        elif frage_text in angebote and jarvis_review_max.ist_standard(antwort):
            antworten[frage_text] = jarvis_review_max.review_standard_antwort(antwort, FREMDE_CLI)
    return antworten


# So beginnt, was der Frage-Warter in die Sitzung tippt; prompt meldet es nicht als Eingabe von Frank am Rechner.
WARTER_PRAEFIXE = ("Antwort von Frank über Jarvis (Handy) auf deine Rückfrage:", "Entscheidung von Jarvis (automatisch",
                   "Rückfrage ohne Antwort:")


def ist_zeitlimit(fehler: Exception) -> bool:
    return isinstance(fehler, (TimeoutError, socket.timeout)) or isinstance(getattr(fehler, "reason", None), (TimeoutError, socket.timeout))


def frage_warter(pfad: str) -> int:
    """Abgekoppelt neben dem offenen Dialog: holt Franks Antwort aus Jarvis bis zur Frist und tippt sie in die Sitzung (ESC schließt
    den Dialog, danach die Antwort als eingefügter Text und Enter). Nach Ablauf tippt er die Anweisung, selbst zu entscheiden."""
    global LOKAL
    try:
        d = json.loads(Path(pfad).read_text(encoding="utf-8"))
        Path(pfad).unlink(missing_ok=True)
    except Exception as fehler:
        schreib(f"Frage-Warter: {type(fehler).__name__}: {fehler}")
        return 0
    setze_auftrag(str(d.get("auftrag") or ""))
    LOKAL = bool(d.get("lokal"))
    LOKAL_INFO.update(d.get("lokal_info") or {})
    frage_id, tool_use_id, pid = str(d["frage_id"]), str(d.get("tool_use_id") or ""), int(d["claude_pid"])
    schluessel = tool_use_id or frage_id
    ein, fragen = d.get("ein") or {}, d.get("fragen") or []
    ziel = d.get("ziel") or {"art": "konsole", "pid": pid}
    blick = DialogBlick(schluessel, tool_use_id, str(d.get("transkript") or ""), pid, str(d.get("claude_start") or ""))

    def ende_ohne_tippen(warum: str) -> int:
        # Am Rechner beantwortet oder abgelehnt (ESC: dann kommt kein post), oder die Sitzung ist zu: Steht die Frage im Zustand noch
        # auf „warter“, hat niemand Jarvis Bescheid gesagt. Sonst bliebe sie dort offen und frage_offen() dauerhaft wahr.
        schreib(f"Frage-Warter {frage_id}: {warum}, nichts getippt")
        try:
            eintrag = (lies_zustand().get("fragen") or {}).get(schluessel) or {}
        except Exception:
            eintrag = {}
        if eintrag.get("status") in ("warter", "tippt"):
            merke_frage(schluessel, frage_id, "beantwortet")
            frage_status(frage_id, "beantwortet_am_pc" if blick.am_rechner else "erledigt", grund=warum, versuche=2)
        return 0

    # Die Frist zählt nach der lokalen Uhr: Auch ohne Relay schließt der Dialog nach fünf Minuten.
    ende = time.monotonic() + max(0.0, float(d["frist"]) - time.time())
    zuletzt_neu = time.monotonic()
    nur_rechner = frage_id.startswith(NUR_RECHNER)
    jarvis_zu = nur_rechner   # nie in Jarvis: nur die Frist am Rechner überwachen
    antwort = None
    leer = False
    while time.monotonic() < ende:
        if not blick.offen():
            return ende_ohne_tippen("am Rechner beantwortet oder Sitzung beendet")
        if jarvis_zu:
            time.sleep(2)
            continue
        try:
            code, daten = rufe("/pc/antwort?frage_id=" + urllib.parse.quote(frage_id), zeitlimit=8)
        except Exception as fehler:
            if not ist_zeitlimit(fehler):
                schreib(f"Frage-Warter: Antwort abholen: {fehler}")
                time.sleep(3)
            continue
        if code == 200 and daten.get("freigeben"):
            # „In der Claude-App beantworten“: Frank will am Rechner antworten, der Dialog bleibt ohne Frist (wie bisher).
            schreib(f"Frage-Warter {frage_id}: in Jarvis an den Rechner übergeben")
            merke_frage(schluessel, frage_id, "am_pc")
            frage_status(frage_id, "am_pc", grund="freigegeben")
            return 0
        if code == 200:
            # Der Relay gibt eine Antwort nur einmal heraus: Eine leere zählt als „ohne Auswahl beantwortet“, nicht weiter warten.
            antwort, leer = (daten, False) if antwort_aus_jarvis(daten, fragen) else (None, True)
            break
        if code == 410:
            # In Jarvis ohne Antwort geschlossen: Der Dialog am Rechner bleibt bis zur Frist.
            jarvis_zu = True
            continue
        if code == 404 and time.monotonic() - zuletzt_neu >= 30:
            zuletzt_neu = time.monotonic()
            schreib("Frage-Warter: Rückfrage beim Relay unbekannt, erneut gemeldet")
            try:
                melde("frage", "❓ " + str(d.get("kurz", "")), d.get("melde_daten"))
            except Exception as fehler:
                schreib(f"Frage-Warter: erneut melden: {fehler}")
        if code != 204:
            time.sleep(3)
    minuten = max(1, round(FRAGE_WARTEN_S / 60))
    if antwort:
        antworten = antwort_aus_jarvis(antwort, fragen)
        text = nur_antworten(antworten)
        jarvis_selbst = bool(re.search(r"\((automatisch von Jarvis|von Jarvis entschieden)", text))
        eingabe = ((WARTER_PRAEFIXE[1] + ", nicht von Frank) zu deiner Rückfrage: " if jarvis_selbst else WARTER_PRAEFIXE[0] + " ")
                   + " | ".join(f"„{k}“ → {v}" for k, v in antworten.items()) + ". Arbeite damit weiter, ohne erneut zu fragen.")
    else:
        jarvis_selbst = False
        grund = ("Frank hat in Jarvis ohne Auswahl geantwortet" if leer
                 else f"Frank hat in {minuten} Minuten " + ("am Rechner nicht geantwortet" if nur_rechner else "weder am Rechner noch in Jarvis geantwortet"))
        antworten = ohne_antwort(ein, fragen, grund)["hookSpecificOutput"]["updatedInput"]["answers"]
        text = "; ".join(antworten.values())
        eingabe = WARTER_PRAEFIXE[2] + " " + " | ".join(f"„{k}“ → {v}" for k, v in antworten.items())
    import jarvis_anhaenge
    # Einzeilig und als Bracketed Paste: kein vorzeitiges Enter, „@“ oder „/“ öffnen keine Vorschläge. Die Pause nach ESC trennt
    # es von den folgenden Zeichen, die vor dem Enter lässt Claude Code das Einfügen fertig verarbeiten.
    eingabe = jarvis_anhaenge.sauber(" ".join(eingabe.split()))
    # Zuerst „tippt“ vermerken (frage_offen: kein Bild-Einfügen dazwischen), DANACH prüfen: So liegt zwischen der letzten Prüfung
    # und dem ESC kein Warten auf die Sperre. Ein ESC ohne Dialog bräche die laufende Arbeit ab.
    if not merke_frage(schluessel, frage_id, "tippt") or not blick.offen(("tippt",)):
        return ende_ohne_tippen("Dialog nicht mehr offen oder Zustand gesperrt")
    try:
        esc = tippe_ins_ziel(ziel, [("\x1b", 1.5)])
    except Exception as fehler:
        schreib(f"Frage-Warter: ESC: {type(fehler).__name__}: {fehler}")
        esc = False
    if not esc:
        # Der Dialog steht weiter: In Jarvis als „am Rechner beantworten“ zeigen, nie als beantwortet.
        merke_frage(schluessel, frage_id, "am_pc")
        frage_status(frage_id, "am_pc", grund="tippen_fehlgeschlagen")
        if nur_rechner:
            melde_still_leer("⏸️ Wartet am PC weiter auf eine Eingabe.")
        else:
            melde_still("laeuft", "⚠️ Die Antwort ließ sich nicht in die Sitzung tippen: Die Rückfrage wartet am Rechner.")
        return 0
    # Der Dialog ist jetzt zu: Die Eingabe muss ankommen, sonst stünde die Sitzung. Darum ein zweiter Versuch.
    ok = False
    for versuch in range(2):
        try:
            ok = tippe_ins_ziel(ziel, [(f"\x1b[200~{eingabe}\x1b[201~", max(1.2, len(eingabe) / 400)), ("\r", 0)])
        except Exception as fehler:
            schreib(f"Frage-Warter: Tippen Versuch {versuch + 1}: {type(fehler).__name__}: {fehler}")
        if ok:
            break
        time.sleep(2)
    schreib(f"Frage-Warter {frage_id}: {'Antwort aus Jarvis' if antwort else 'ohne Antwort'}, in die Sitzung getippt: {ok}")
    merke_frage(schluessel, frage_id, "beantwortet")
    if not ok:
        frage_status(frage_id, "erledigt", antwort=text, grund="tippen_fehlgeschlagen")
        warnung = ("⚠️ Der Rückfrage-Dialog ist geschlossen, aber die Antwort kam nicht in der Sitzung an: Sie wartet am Rechner "
                   "auf eine Eingabe. " + text[:300])
        # Bei einer Rückfrage nur am Rechner still, eine Störung käme als Benachrichtigung aufs Handy.
        if nur_rechner:
            melde_still_leer(warnung)
        else:
            melde("stoerung", warnung)
        return 0
    if antwort:
        frage_status(frage_id, "beantwortet", antwort=text)
        melde_still("laeuft", ("🤖 Entscheidung von Jarvis: " if jarvis_selbst else "💬 Antwort von Frank: ") + text)
    else:
        frage_status(frage_id, "erledigt", antwort=text, grund="leer" if leer else "abgelaufen")
        melde_still("laeuft", f"⏱️ Keine Antwort in {minuten} Minuten, die Sitzung entscheidet selbst und arbeitet weiter.")
    return 0


def frage(eingabe: dict) -> None:
    ein = eingabe.get("tool_input") or {}
    fragen = ein.get("questions") or []
    if not fragen:
        return
    # Franks Vorgabe vom 21.11.2026: Die Tablet-Frage kommt nur im selben Block wie die Code-Review-Frage, nie allein.
    gueltig = [f for f in fragen if isinstance(f, dict)]
    if tablet_fragen(gueltig) and not any(ist_review_frage(f) for f in gueltig):
        warum = ("Die Tablet-Frage nie allein stellen: nur im selben Fragenblock wie die Code-Review-Frage (zuerst Tablet, dann "
                 "Review), genau dann, wenn die Review-Frage dran ist. Entfällt die Review-Frage, entfallen Tablet-Frage und "
                 "Tablet-Installation.")
        if FREMDE_CLI:
            # Das OpenCode-Plugin wertet nur answers aus; ein deny ließe den Dialog dort ohne Ende offen.
            antworten = {str(f.get("question", "")): ("Nein. " + warum if str(f.get("question", "")) in tablet_fragen(gueltig)
                         else "Nicht beantwortet: Diese Runde enthielt die Tablet-Frage ohne Review-Frage. Stelle diese Frage ohne sie erneut.")
                         for f in gueltig}
            sys.stdout.write(json.dumps({"hookSpecificOutput": {"hookEventName": "PreToolUse", "permissionDecision": "allow",
                                                                "permissionDecisionReason": warum, "updatedInput": {**ein, "answers": antworten}}},
                                        ensure_ascii=False))
        else:
            sys.stdout.write(json.dumps({"hookSpecificOutput": {"hookEventName": "PreToolUse", "permissionDecision": "deny",
                                                                "permissionDecisionReason": warum}}, ensure_ascii=False))
        return
    if empfehlung_verlangen(gueltig):
        import jarvis_review_max
        warum = jarvis_review_max.EMPFEHLUNG_FEHLT
        schreib("Review-Frage ohne Empfehlung: geht an die Sitzung zurück")
        ergebnis = {"hookEventName": "PreToolUse", "permissionDecision": "deny", "permissionDecisionReason": warum}
        if FREMDE_CLI:
            # Wie oben: Das OpenCode-Plugin wertet nur answers aus.
            ergebnis = {"hookEventName": "PreToolUse", "permissionDecision": "allow", "permissionDecisionReason": warum,
                        "updatedInput": {**ein, "answers": {str(f.get("question", "")): "Nicht beantwortet, Frank hat die Frage noch nicht gesehen. " + warum
                                                            for f in gueltig}}}
        sys.stdout.write(json.dumps({"hookSpecificOutput": ergebnis}, ensure_ascii=False))
        return
    raus = []
    sperr = []
    try:
        with Sperre():
            z = lies_zustand()
            sperr = pruefe_transkript(eingabe, z)
            if nach_fehler_begonnen(z):
                sperr += sperre_aufheben(z, "Rückfrage gestellt")
            raus = [("laeuft", "💬 " + text) for text in neue_texte(eingabe, z)]
            raus += sammel(z, None, sofort=True)
            schreib_zustand(z)
    except SperreBelegt as fehler:
        # Die Frage selbst ist wichtiger als die Zwischentexte: Die holt der nächste Hook nach.
        schreib(f"frage: {fehler}")
    sende_sperre(sperr)
    sende(raus)
    tool_use_id = str(eingabe.get("tool_use_id") or "")
    frage_id = (NUR_RECHNER if LOKAL else "") + uuid.uuid4().hex[:12]
    kurz = " / ".join(str(f.get("question", "")) for f in fragen)
    # Mit Frist (Sekunden seit 1970): Jarvis zeigt, wie lange die Frage dort noch beantwortbar ist.
    daten = {"frage_id": frage_id, "fragen": fragen, "bis": int(time.time() + FRAGE_WARTEN_S), "tool_use_id": tool_use_id}
    # Franks Vorgabe vom 24.12.2026 (ersetzt 24.10.2026): Eine am Rechner gestartete Sitzung fragt nur dort, nie am Handy.
    # Jarvis erfährt nur still, dass sie nicht arbeitet, ohne die Frage.
    if LOKAL:
        melde_still_leer("⏸️ Wartet am PC auf eine Eingabe.")
    if not LOKAL and not melde_sicher("frage", "❓ " + kurz, daten):
        # Ohne Jarvis wartete der Dialog am Rechner ohne Ende, und die Sitzung stünde (Franks Vorgabe vom 23.10.2026: nie).
        schreib("Rückfrage nicht an Jarvis zugestellt: Sitzung entscheidet selbst")
        sys.stdout.write(json.dumps(ohne_antwort(ein, fragen, "Jarvis war nicht erreichbar")))
        return
    # Franks Vorgabe vom 07.11.2026: Der Dialog am Rechner erscheint sofort, die Frage steht zugleich in Jarvis, beide fünf Minuten
    # lang. Darum wartet der Hook nicht mehr (Claude Code öffnet den Dialog erst nach ihm), sondern ein abgekoppelter Frage-Warter:
    # Kommt die Antwort in Jarvis, tippt er sie in die Sitzung; nach Ablauf tippt er die Anweisung, selbst zu entscheiden.
    # Antwortet Frank am Rechner, meldet post das an Jarvis, und die Frage verschwindet dort.
    ziel = frage_ziel()
    pid = int(ziel.get("pid") or 0)
    if pid and merke_frage(tool_use_id, frage_id, "warter"):
        if starte_frage_warter({"frage_id": frage_id, "tool_use_id": tool_use_id, "frist": daten["bis"], "claude_pid": pid,
                                "claude_start": startzeit(pid) or "", "ziel": ziel,
                                "fragen": fragen, "ein": ein, "kurz": kurz, "melde_daten": daten, "auftrag": AUFTRAG, "lokal": LOKAL,
                                "lokal_info": LOKAL_INFO, "transkript": str(eingabe.get("transcript_path") or "")}):
            schreib(f"Rückfrage {'nur am Rechner' if LOKAL else 'am Rechner und in Jarvis'} offen bis {time.strftime('%H:%M:%S', time.localtime(daten['bis']))}, Frage-Warter läuft")
            bis = time.strftime("%H:%M", time.localtime(daten["bis"]))
            neu = [{**f, "question": f"{f.get('question', '')} (⏱️ Antwort hier{'' if LOKAL else ' oder in Jarvis'} bis {bis} Uhr, danach entscheidet die Sitzung selbst)"}
                   if isinstance(f, dict) else f for f in fragen]
            # ask + updatedInput: Der normale Dialog erscheint, nur mit der Frist im Fragetext.
            sys.stdout.write(json.dumps({"hookSpecificOutput": {"hookEventName": "PreToolUse", "permissionDecision": "ask",
                                                                "permissionDecisionReason": "Rückfrage an Frank" if LOKAL else "Rückfrage an Frank (auch in Jarvis)",
                                                                "updatedInput": {**ein, "questions": neu}}}))
            return
    if LOKAL:
        # Ohne Ziel zum Tippen (Terminal.app ohne tmux): der normale Dialog, er wartet ohne Frist auf Frank.
        merke_frage(tool_use_id, frage_id, "am_pc")
        schreib("Rückfrage nur am Rechner (Dialog ohne Frist)")
        return
    merke_frage(tool_use_id, frage_id, "jarvis")
    # Ohne Ziel zum Tippen wartet der Hook selbst; nach Ablauf entscheidet die Sitzung selbst.
    antwort = warte_auf_antwort(frage_id, lambda: melde("frage", "❓ " + kurz, daten))
    geschlossen = bool(antwort and antwort.get("geschlossen"))
    if geschlossen:
        antwort = None
        grund = "Die Rückfrage wurde in Jarvis ohne Antwort geschlossen"
    else:
        grund = f"Frank hat in {FRAGE_WARTEN_S // 60} Minuten nicht geantwortet"
    if antwort and antwort.get("freigeben"):
        # Frank hat in Jarvis „In der Claude-App beantworten“ getippt (oder sitzt wieder am Rechner): der normale Dialog erscheint.
        warum = "am_rechner" if antwort.get("am_pc") else "abgelaufen" if antwort.get("abgelaufen") else "freigegeben"
        schreib(f"Keine Antwort über Jarvis ({warum}): normaler Dialog")
        merke_frage(tool_use_id, frage_id, "am_pc")
        frage_status(frage_id, "am_pc", grund=warum)
        return
    if not antwort:
        # Abgelaufen: Früher öffnete jetzt der Dialog am Rechner und die Sitzung stand, bis jemand dort antwortete
        # (Vorfälle 22./23.10.2026). Jetzt gilt: selbst entscheiden (auch über ein Review) und weiterarbeiten.
        schreib("Keine Antwort über Jarvis (abgelaufen): Sitzung entscheidet selbst und arbeitet weiter")
        ausgabe = ohne_antwort(ein, fragen, grund)
        text = "; ".join(ausgabe["hookSpecificOutput"]["updatedInput"]["answers"].values())
        # Zuerst die Antwort: Ist der Relay weg (ein Grund für das Ausbleiben), darf keine Meldung sie verhindern.
        sys.stdout.write(json.dumps(ausgabe))
        sys.stdout.flush()
        merke_frage(tool_use_id, frage_id, "beantwortet")
        frage_status(frage_id, "erledigt", antwort=text, grund="abgelaufen")
        melde_still("laeuft", f"⏱️ Keine Antwort in {FRAGE_WARTEN_S // 60} Minuten, die Sitzung arbeitet weiter: " + text)
        return
    # Nur Freitext (Sprache): jede Frage bekommt ihn als „Sonstiges“, Claude ordnet ihn selbst ein.
    antworten = antwort_aus_jarvis(antwort, fragen)
    if not antworten:
        # Ohne Auswahl beantwortet: nie leere Antworten an Claude, sondern selbst entscheiden lassen.
        sys.stdout.write(json.dumps(ohne_antwort(ein, fragen, "Frank hat in Jarvis ohne Auswahl geantwortet")))
        sys.stdout.flush()
        merke_frage(tool_use_id, frage_id, "beantwortet")
        frage_status(frage_id, "erledigt", grund="leer")
        return
    text = nur_antworten(antworten)
    # Angekommen: Jarvis zeigt die Frage überall als beantwortet (auch auf einem zweiten Weg, etwa per ChatGPT).
    ausgabe = {"hookSpecificOutput": {
        "hookEventName": "PreToolUse",
        "permissionDecision": "allow",
        "permissionDecisionReason": "Frank hat über Jarvis geantwortet.",
        "updatedInput": {**ein, "answers": antworten},
    }}
    # Zuerst die Antwort: Ein Netzfehler beim Melden ließ sie sonst verloren gehen, und der Dialog stünde offen.
    sys.stdout.write(json.dumps(ausgabe))
    sys.stdout.flush()
    merke_frage(tool_use_id, frage_id, "beantwortet")
    frage_status(frage_id, "beantwortet", antwort=text)
    melde_still("laeuft", ("🤖 Entscheidung von Jarvis: " if re.search(r"\((automatisch von Jarvis|von Jarvis entschieden)", text) else "💬 Antwort von Frank: ") + text)


def stop(eingabe: dict) -> None:
    # Ohne das Zitat eines Nachtrags, genau wie neue_texte: sonst ginge der Rest einmal als 💬 und einmal im 🏁-Bericht an Jarvis.
    letzte = ohne_zitat(lesbar(str(eingabe.get("last_assistant_message") or "")))
    # Die Empfehlungszeile steht hinter der Review-Frage: Ohne sie endet der Text wieder auf „?“ und gilt als Rückfrage.
    import jarvis_review_max
    ende = jarvis_review_max.ohne_empfehlung(letzte).rstrip().rstrip("*_ )\"“”").strip()
    optionen, auswahl = optionen_im_text(jarvis_review_max.ohne_empfehlung(letzte, nur_zeile=True))
    raus = []
    erledigt = []
    sperr = []
    try:
        with Sperre():
            z = lies_zustand()
            if LOKAL:
                # Nur am Rechner vermerkt: Das CLI-Aufräumen schließt die Sitzung nicht, solange ihre freie Frage offen ist.
                z["frei_offen"] = [NUR_RECHNER + "frei"] if ende.endswith("?") or auswahl else []
            # Stop kommt nur nach einem gelungenen Zug (sonst StopFailure): Beweis, dass die Anmeldung wieder gilt.
            sperr = pruefe_transkript(eingabe, z)
            if nach_fehler_begonnen(z):
                sperr += sperre_aufheben(z, "Zug beendet")
            erledigt = [(v["frage_id"], v.get("ausgang") or "erledigt", v.get("text", "")) for _, v in offene_am_pc(z)]
            # Zwischentexte dieses Zuges, die noch kein Werkzeug-Hook gemeldet hat. Die letzte Nachricht steht oft schon im
            # Transkript und wird dabei als gesehen markiert: Sie kommt trotzdem gleich gesondert (Fehler vom 15.10.2026).
            texte = neue_texte(eingabe, z)
            raus = [("laeuft", "💬 " + text) for text in texte if text != letzte]
            # Im Hintergrund fertig gewordene Installationen, Bauten, Pushes: am Zugende nicht verlieren.
            z["offen"] += hintergrund_ergebnisse(z)
            raus += sammel(z, None, sofort=True)
            neu = bool(letzte) and (letzte in texte or not schon_gesehen(z, letzte))
            dauer = dauer_text(time.time() - z["beginn"])
            schreib_zustand(z)
    except SperreBelegt as fehler:
        # Der Abschluss darf nie ausfallen: nur lesen, nichts vermerken (die Zwischentexte holt der nächste Hook nach).
        schreib(f"stop: {fehler}")
        z = lies_zustand()
        neu = bool(letzte) and not schon_gesehen(dict(z, gesehen=list(z["gesehen"])), letzte)
        dauer = dauer_text(time.time() - z["beginn"])
    sende_sperre(sperr)
    sende(raus)
    for frage_id, ausgang, text in erledigt:
        frage_status(frage_id, ausgang, antwort=text)
    if not neu:
        # Lokal läuft Stop async: Eine Ausgabe nähme niemand an, Nachträge stellt dort nur der Warter zu.
        if not LOKAL:
            nachtraege_im_stop(eingabe)
        return
    # Eine echte Rückfrage steht am Ende der Nachricht (Fragezeichen oder eine wörtlich aufgezählte Auswahl A/B/C … bzw.
    # 1/2/3 nach einer Frage, etwa Frage 1 des Research-Skills ohne AskUserQuestion); nur dann wartet der Hook (nie zweimal).
    # Am Rechner gestartet: Die Frage steht dort im Terminal und geht nie als Rückfrage an Jarvis (Franks Vorgabe vom 24.12.2026);
    # sie steht nur am Ende des stillen Berichts unten (und als frei_offen im Zustand, siehe oben).
    if (ende.endswith("?") or auswahl) and not eingabe.get("stop_hook_active") and not LOKAL:
        frage_id = uuid.uuid4().hex[:12]
        daten = {"frage_id": frage_id, "frei": True, "bis": int(time.time() + FRAGE_WARTEN_S),
                 "fragen": [{"question": letzte[-3000:], "options": optionen}]}
        # Bei sehr langer Nachricht zählt das Ende (dort steht die Frage); vorn sichtbar markiert statt still abgeschnitten.
        # Platz für Zeichen und Hinweis lassen, sonst kürzte melde() hinten, wo die Frage steht.
        schritt = "❓ " + (letzte if len(letzte) <= MAX_TEXT - 2 else "[… Anfang gekürzt] " + letzte[-(MAX_TEXT - 40):])
        if not melde_sicher("frage", schritt, daten):
            # Ohne Jarvis bliebe die Sitzung stehen, bis jemand am Rechner antwortet (Franks Vorgabe vom 23.10.2026: nie).
            schreib("Freie Rückfrage nicht an Jarvis zugestellt: Sitzung arbeitet weiter")
            sys.stdout.write(json.dumps({"decision": "block", "reason": weiter_ohne_antwort("Jarvis war nicht erreichbar")}, ensure_ascii=False))
            sys.stdout.flush()
            return
        antwort = warte_auf_antwort(frage_id, lambda: melde("frage", schritt, daten))
        if antwort and not antwort.get("freigeben") and not antwort.get("geschlossen"):
            inhalt = str(antwort.get("text", "")).strip() or "; ".join(str(v) for v in (antwort.get("antworten") or {}).values())
            if ist_tablet_frage(letzte[-3000:]):
                inhalt += (" (Tablet: nur wenn Frank darin das Tablet ausdrücklich bejaht, sonst Nein, ohne Tablet-Versuch; "
                           "ein Ja zum Review ist kein Ja zum Tablet.)")
            # Zuerst die Antwort: Ein Netzfehler beim Melden ließ sie sonst verloren gehen.
            sys.stdout.write(json.dumps({"decision": "block", "reason": f"Frank hat über Jarvis geantwortet: {inhalt}"}, ensure_ascii=False))
            sys.stdout.flush()
            frage_status(frage_id, "beantwortet", antwort=inhalt)
            melde_still("laeuft", "💬 Antwort von Frank: " + inhalt)
            return
        if antwort and antwort.get("freigeben"):
            # Freigegeben: Frank antwortet am Rechner oder in der Claude-App wie auf jede Nachricht.
            frage_status(frage_id, "am_pc", grund="freigegeben")
            schreib("Freie Rückfrage ohne Antwort über Jarvis (freigegeben)")
            nachtraege_im_stop(eingabe)
            return
        # Abgelaufen oder in Jarvis ohne Antwort geschlossen: nie stehen bleiben. Einmal weiterarbeiten lassen;
        # stop_hook_active verhindert beim nächsten Stop eine zweite Runde.
        grund = "Die Rückfrage wurde in Jarvis ohne Antwort geschlossen" if antwort else f"Frank hat in {FRAGE_WARTEN_S // 60} Minuten nicht geantwortet"
        schreib(f"Freie Rückfrage ohne Antwort über Jarvis ({grund}): Sitzung arbeitet weiter")
        sys.stdout.write(json.dumps({"decision": "block", "reason": weiter_ohne_antwort(grund)}, ensure_ascii=False))
        sys.stdout.flush()
        frage_status(frage_id, "erledigt", antwort="keine Antwort, Sitzung entscheidet selbst", grund="abgelaufen")
        melde_still("laeuft", "⏱️ Keine Antwort, die Sitzung entscheidet selbst und arbeitet weiter.")
        return
    # Zugende: die ganze letzte Nachricht, so wie sie im Terminal steht (am Schluss die Zusammenfassung), dazu die Dauer
    # seit dem Start des Auftrags (wie „Cooked for …“ im Terminal). Der Stand „info“ ist das Merkmal des ausführlichen
    # Abschlussberichts: Jarvis zeigt ihn mit voller Aktionsleiste, alle anderen Stände als kurze Statusmeldung.
    melde("info", "🏁 " + letzte + ("" if LOKAL else f"\n\n⏱️ Dauer seit Start: {dauer}"))
    # Danach (nicht davor: „info“ markiert in Jarvis die zuvor übergebenen Nachträge als bearbeitet) die neuen Nachträge.
    if not LOKAL:
        nachtraege_im_stop(eingabe)


def puls(eingabe: dict) -> None:
    """
    PreToolUse (alle Werkzeuge, async), also VOR dem Werkzeug: neue Zwischentexte der KI sofort melden (nicht erst, wenn das
    Werkzeug fertig ist), Advisor, Skills und Agenten beim Start ankündigen, und ein Lebenszeichen für die drehende Anzeige
    in Jarvis (höchstens alle PULS_S).
    """
    werkzeug = str(eingabe.get("tool_name", ""))
    ein = eingabe.get("tool_input") or {}
    if LOKAL and werkzeug == "AskUserQuestion":
        return   # frage meldet Zwischentexte und Leerlauf selbst; ein Puls danach zeigte die Sitzung wieder als arbeitend
    with Sperre():
        z = lies_zustand()
        sperr = pruefe_transkript(eingabe, z)
        if nach_fehler_begonnen(z):
            sperr += sperre_aufheben(z, f"Werkzeug {werkzeug} gestartet")
        raus = [("laeuft", "💬 " + text) for text in neue_texte(eingabe, z)]
        schreib_zustand(z)
    sende_sperre(sperr)
    if werkzeug == "advisor":
        raus.append(("laeuft", "🧠 Advisor wird befragt …"))
    elif werkzeug == "Skill":
        raus.append(("laeuft", f"🧩 Skill {ein.get('skill', '')} geladen".replace("  ", " ")))
    elif werkzeug in ("Agent", "Task"):
        raus.append(("laeuft", "🤖 Agent: " + str(ein.get("description") or ein.get("subagent_type") or "gestartet")))
    sende(raus)
    datei = ORDNER / f"puls-{AUFTRAG}.txt"
    try:
        if time.time() - datei.stat().st_mtime < PULS_S:
            return
    except FileNotFoundError:
        pass
    ORDNER.mkdir(parents=True, exist_ok=True)
    datei.write_text(str(time.time()), encoding="utf-8")
    melde("puls", str(eingabe.get("tool_name", "")))


def main() -> int:
    art = sys.argv[1] if len(sys.argv) > 1 else ""
    if art == "lokal":
        return lokal(sys.argv[2] if len(sys.argv) > 2 else "")
    if art == "frage-warter":
        return frage_warter(sys.argv[2] if len(sys.argv) > 2 else "")
    if art == "nachwarter":
        # Profil-Hook vor jedem Werkzeug (asyncRewake, ohne Wächter auf JARVIS_AUFTRAG_ID): Ein Warter endet mit jeder
        # Übergabe, und bis zum nächsten Stop wartete sonst keiner. Nachträge lagen dann, solange die Sitzung arbeitete
        # (Bau, Installation, Review-Frage), nur in der Warteschlange (Vorfall 21.11.2026, TYDQZ). Läuft schon einer, endet er sofort.
        if not AUFTRAG:
            return lokal("warte")
        art = "warte"
    if not AUFTRAG:
        return 0
    if art == "melde":
        # Von Hand aus einer Sitzung ohne Hooks (Codex CLI, Sol 6.2): python jarvis_hook.py melde <laeuft|fertig|fehler> "<Satz>".
        # Ohne stdin: Die Sitzung ruft das als normalen Befehl auf.
        stand = sys.argv[2] if len(sys.argv) > 2 else ""
        schritt = " ".join(sys.argv[3:]).strip()
        if stand not in ("laeuft", "fertig", "fehler") or not schritt:
            print('Aufruf: python jarvis_hook.py melde <laeuft|fertig|fehler> "<Satz>"')
            return 1
        # Ohne rechner: Eine Codex-Sitzung beweist nichts über die Claude-Anmeldung des Rechners (der Relay wertet sie dann nicht aus).
        ok = False
        for versuch in range(3):
            try:
                if melde(stand, schritt, extra={"rechner": ""}) == 200:
                    ok = True
                    break
            except Exception as fehler:
                schreib(f"melde {stand} Versuch {versuch + 1}: {fehler}")
            time.sleep(1 + 2 * versuch)
        print("Gemeldet." if ok else "Meldung an Jarvis fehlgeschlagen (siehe hook.log).")
        return 0 if ok else 1
    try:
        eingabe = json.loads(sys.stdin.buffer.read().decode("utf-8") or "{}")
    except Exception:
        eingabe = {}
    try:
        # Nur warte liefert einen Exit-Code (2 = Sitzung wecken); alle anderen enden mit 0.
        return {"post": post, "frage": frage, "stop": stop, "puls": puls, "warte": warte, "fehlschlag": fehlschlag}.get(art, lambda _: None)(eingabe) or 0
    except Exception as fehler:
        schreib(f"{art}: {type(fehler).__name__}: {fehler}")
        return 0


if __name__ == "__main__":
    sys.exit(main())
