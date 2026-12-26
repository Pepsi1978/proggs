"""Jarvis-Relay: reicht MCP-Aufrufe von ChatGPT an die Jarvis-App auf dem Handy weiter.

Der MCP-Server selbst laeuft auf dem Handy. Dieser Dienst ist nur die oeffentliche Gegenstelle:
  ChatGPT  --POST /j/<Geheimnis>/mcp-->  Relay  --WebSocket-->  Jarvis-App
Die WebSocket baut das Handy von sich aus auf (/geraet/ws, Handy-Token im Header; Rollen siehe HANDY_TOKEN) und nennt dabei
sein Geheimnis. Nur fuer dieses Geheimnis nimmt der Relay danach Aufrufe an; alles andere ist 404.

Zweite Aufgabe: Franks Tagebuch. Die Eintraege liegen als Markdown-Dateien in einem Google-Drive-Ordner.
Der Relay holt sie mit rclone (Zugang NUR LESEND, auf genau diesen Ordner als Wurzel gestellt) und gibt sie
dem Handy unter /geraet/tagebuch heraus – ebenfalls nur mit dem Geraete-Token. Solange das Handy verbunden ist,
gleicht der Relay den Ordner alle zwei Minuten selbst ab und schickt bei einem neuen oder geaenderten Eintrag
sofort {"signal": "tagebuch"} ueber die WebSocket: So steht ein neuer Eintrag nach Sekunden im Gedaechtnis von Jarvis.

Dritte Aufgabe: die PC-Bruecke fuer Programmierauftraege. Das Skript Jarvis/werkzeuge/pc-bruecke auf Franks PC fragt
/pc/auftrag in einer Dauerschleife ab (Long-Polling, Geraete-Token). Solange es das tut, gilt der PC als da. Das Handy
schickt einen Auftrag an /geraet/pc-auftrag; ist der PC da, holt die Bruecke ihn ab, startet eine Claude-Code-Sitzung mit
Remote Control und quittiert ueber /pc/quittung. Ist der PC nicht da, antwortet der Relay 409 und das Handy nimmt die Cloud.

Vierte Aufgabe: Meldungen und Rueckfragen dieser Sitzungen (Hook Jarvis/werkzeuge/pc-bruecke/jarvis_hook.py). Der Hook schickt
POST /pc/meldung; der Relay reicht sie als {"signal": "programmieren", ...} ans Handy (ohne Handy: Warteschlange, beim naechsten
Verbinden zugestellt). Eine Rueckfrage traegt eine frage_id; der Hook fragt GET /pc/antwort?frage_id=… ab, bis Frank in Jarvis
geantwortet hat (POST /geraet/antwort) oder sein Zeitlimit ablaeuft.

Fuenfte Aufgabe: Nachtraege zu einem laufenden Auftrag. Das Handy legt einen freien Nachtrag fuer genau eine auftrag_id ab
(POST /geraet/nachtrag, mit nachtrag_id gegen doppelte Zustellung). Der Hook dieser Sitzung holt ihn ab (GET /pc/nachtrag,
Long-Polling) und quittiert die Zustellung mit einer Meldung (stand "nachtrag", nachtrag_ids); erst dann faellt er aus der
Warteschlange. Die Warteschlange ueberlebt Neustarts (/data/nachtraege.json) und haelt hoechstens sieben Tage.

Sechste Aufgabe: Anmeldestand von Claude Code je Rechner, getrennt von der Erreichbarkeit. Die Bruecke meldet bei jeder
Abfrage den lokalen Stand (X-Jarvis-Anmeldung: lokal = Anmeldedaten liegen vor, abgemeldet, unbekannt; ohne Kopfzeile
unbekannt) mit Pruefzeit. Ob die Anmeldung wirklich gilt, zeigen nur die Sitzungen: Meldet ein Hook „anmeldung“ (Login
expired), ist sie abgelaufen; jede spaetere Arbeit einer Sitzung (Puls, Schritt, „anmeldung_ok“), die nach dem Fehler begann,
bestaetigt sie wieder. /geraet/pc liefert beides je Rechner und je Auftrag die Lebenszeichen (kontakt, warter).

Siebte Aufgabe: am Rechner direkt gestartete Sitzungen (Meldungen mit dem Feld „lokal“, jarvis_hook.py lokal und
jarvis_lokal.py). Sie laufen wie Auftraege durch dieselben Wege. Entfernt Frank eine in Jarvis (POST /geraet/lokal-entfernen),
merkt sich der Relay die Nummer (/data/lokal-entfernt.json, 30 Tage): Ihre Meldungen gehen nicht mehr ans Handy, die Antwort
traegt „entfernt“, und /pc/nachtrag antwortet 410. Die Sitzung am Rechner laeuft davon unberuehrt weiter. Eine freie Rueckfrage
einer lokalen Sitzung (frage.als_nachtrag) wartet nicht: Franks Antwort wird zum Nachtrag „antwort-<frage_id>“, den der Warter zustellt.

Achte Aufgabe: der Agentenkanal zwischen Jarvis am Handy und Jarvis Mac OS (Klasse AgentenKanal). Zwei Postfaecher, die Neustarts
ueberleben (/data/agentenkanal.json); jede Nachricht bleibt, bis die Gegenseite sie quittiert (hoechstens sieben Tage und 200 je
Postfach), und traegt eine id gegen doppelte Zustellung. Das Handy schreibt ueber /geraet/kanal und bekommt seine Post als {"signal": "agentenkanal"}; die Mac-App fragt mit dem
Geheimnis ihrer MCP-Adresse ab (GET /j/<Geheimnis>/kanal, Long-Polling) und braucht keinen weiteren Zugang. Laeuft die Mac-App nicht,
startet die Mac-Bruecke sie (GET /pc/mac-befehl, Long-Polling): auf Franks Wunsch (/geraet/mac-start) und bei einer Frage an den Mac,
nicht bei einer blossen Mitteilung: Die holt sie beim naechsten Start ab, und Frank kann die App bewusst beendet haben.

Zehnte Aufgabe: mehrere Jarvis-Geraete (Handy, Tablet). Jedes meldet sich mit der Kopfzeile X-Jarvis-Geraet und hat eigene
Verbindung, eigenes Geheimnis (eigene Plugin-Adresse) und eigene Warteschlangen; ohne Kopfzeile ist es das Handy. Meldungen eines
Programmierauftrags gehen an das Geraet, das ihn gestellt hat (/data/auftrag-geraete.json), am Rechner gestartete Sitzungen an alle.
Der Geraeteabgleich (/j/<Geheimnis>/abgleich/..., /data/geraeteabgleich) haelt Jarvis' Gedaechtnis und die Daten der angebundenen
Apps auf Handy und Tablet gleich; er nutzt dieselbe Technik wie die Ablage, die Rechner-Versionen sehen ihn nicht.

Elfte Aufgabe: Bestätigungsdialoge auf Franks Rechnern (Klasse RechnerDialoge): Dialogwächter melden je Rechner den offenen Stand,
die Geräte bekommen ihn als {"signal": "rechnerdialoge"} und bieten die Fernwartung zu genau diesem Rechner an. Nur Dialoge, die
während eines Auftrags von Handy oder Tablet auf diesem Rechner aufgehen; was Frank am Rechner selbst öffnet, bleibt still.

Zwölfte Aufgabe: das Langzeitgedächtnis Cortex (Klasse Cortex). Cortex läuft auf demselben Server, aber nur im VPN. Der Relay reicht
nur wenige feste Aufrufe durch (/j/<Geheimnis>/cortex/…, siehe WEGE: suchen, merken, Einträge lesen und gezielt ändern, Gespräche, Fragen, Verlauf), mit einem eigenen Schlüssel, der in Cortex sonst nichts
darf. So braucht kein Jarvis-Gerät das VPN, und der Weg vom Relay zu Cortex kostet unter einer Millisekunde. Jeder Aufruf nennt seine Herkunft
(X-Quelle, bei Plugin-Aufrufen aus dem User-Agent, dazu X-Gespraech und X-Kennung für den Chat), sie steht danach im Zeitstrahl von Cortex. Ist kein Handy verbunden, beantwortet der Relay
Suchen, Lesen, Zeitstrahl und Speichern aus Claude und ChatGPT selbst; Ändern und Löschen brauchen den Löschschutz am Handy.

Neunte Aufgabe: die gemeinsame Ablage aller Jarvis-Versionen (Klasse AblageAbgleich). Einträge, Prompts und ihre Reihenfolge liegen als
Dokumente mit fortlaufendem Stand in /data/ablage/ablage.db, Dateien und Texte nach ihrem SHA-256 unter /data/ablage/blobs. Jede Version
meldet sich mit dem Geheimnis ihrer MCP-Adresse (/j/<Geheimnis>/ablage/...) und ihrem Namen („Jarvis Handy“, „Jarvis Mac OS“, „Jarvis Windows“).
Neues bekommen alle anderen sofort: das Handy als {"signal": "ablage"} ueber die WebSocket, die uebrigen per Long-Polling auf /aenderungen.
Die Quelle einer Aenderung bekommt kein Signal. Es gewinnt die juengste Aenderung (Feld geaendert); Geloeschtes bleibt als Grabstein stehen,
seine Dateien erst 30 Tage danach weg. Eine Zeitangabe aus der Zukunft (falsche Geraeteuhr) wird auf jetzt begrenzt, sonst blockierte sie das Dokument.
"""
import asyncio
import hashlib
import hmac
import json
import logging
import os
import re
import sqlite3
import threading
import time
import uuid
from datetime import date, timedelta
from pathlib import Path
from urllib.parse import quote

from aiohttp import ClientError, ClientSession, ClientTimeout, TCPConnector, WSMsgType, web

# Zwei Rollen (Befund Token im APK): Der bisherige Geraete-Token gilt fuer die PC-Bruecken (/pc/*) und fuer /geraet/signal
# (apk-update, Cloud-Bau). Das Handy bekommt einen eigenen Token (JARVIS_HANDY_TOKEN) fuer seine /geraet/*-Routen.
# Fehlt JARVIS_HANDY_TOKEN, gilt der alte Token ueberall wie bisher. Uebergang: JARVIS_ALT_TOKEN_HANDY=1 laesst an den
# Handy-Routen zusaetzlich den alten Token zu (mit Logzeile), bis das Handy den neuen hat.
TOKEN = os.environ["JARVIS_GERAET_TOKEN"]
HANDY_TOKEN = os.environ.get("JARVIS_HANDY_TOKEN", "").strip()
ALT_TOKEN_HANDY = os.environ.get("JARVIS_ALT_TOKEN_HANDY", "").strip() == "1"
ZUSTAND = Path(os.environ.get("JARVIS_ZUSTAND", "/data/zustand.json"))
WARTE_AUF_HANDY_S = 8      # kurze Funkloecher ueberbruecken, statt sofort einen Fehler zu melden
NACH_TRENNUNG_S = 15       # so lange duerfen offene Aufrufe nach einer Trennung auf die neue Verbindung warten
ZEITLIMIT_S = 75           # laengster Werkzeugaufruf (der freie Auftrag an Jarvis hat 45 s)
MAX_RUMPF = 1_000_000
# Antworten auf diese Methoden sind immer gleich; aus dem Zwischenspeicher kann ChatGPT sich auch
# dann verbinden, wenn das Handy gerade kurz weg ist.
MERKBAR = {"initialize", "tools/list"}
# Werkzeuge, mit denen eine Programmier-Sitzung an ihren Auftrag meldet, und der Anfang der Antwort, mit der ein Geraet
# „kenne ich nicht“ sagt (alte und neue App-Fassung). Sie gehen an das Geraet, das den Auftrag gestellt hat, nicht an das der
# Plugin-Adresse: Der Mac nutzt die Adresse des Handys, ein Auftrag vom Tablet scheiterte sonst mit „Unbekannte auftrag_id“.
AUFTRAG_WERKZEUGE = {"programmier_fortschritt", "helfer_registrieren"}
AUFTRAG_UNBEKANNT = ("Unbekannte auftrag_id", "Auftrag unbekannt:", "Unbekannter Werkzeugbau")
# Drucker-Skill: Jedes Teil liegt nur auf dem Geraet, auf dem Frank es angelegt hat. Der CAD Skill am Rechner nutzt aber die
# Plugin-Adresse des Handys; Teile vom Tablet faende er dort nie. Aufrufe mit drucker_id gehen deshalb an das Geraet, das sie kennt.
DRUCKER_WERKZEUGE = {"drucker_auftrag_lesen", "drucker_modell_senden", "drucker_masse_lesen", "drucker_masse_setzen",
                     "drucker_bild_lesen", "drucker_abschicken"}
# Seiten-Dienst des CAD Skills (Container cad-seiten): Die Helfer auf Franks Rechnern erreichen ihn nur hierueber, mit dem Geheimnis
# ihrer MCP-Adresse. Die Seiten selbst gehen ueber Caddy am Relay vorbei direkt dorthin (/cad/..., Port 8090); den Helfer-Zugang auf 8091 kennt Caddy nicht.
CAD_SEITEN = os.environ.get("CAD_SEITEN", "http://cad-seiten:8091")
DRUCKER_UNBEKANNT = ("Im Drucker-Skill gibt es kein Teil mit der DRUCKER-ID",)

RCLONE_KONFIG = os.environ.get("JARVIS_RCLONE_KONFIG", "/data/rclone.conf")
TAGEBUCH_ORDNER = Path(os.environ.get("JARVIS_TAGEBUCH", "/data/tagebuch"))
TAGEBUCH_ABSTAND_S = 120   # hoechstens alle zwei Minuten bei Google nachfragen

log = logging.getLogger("jarvis-relay")
# Start des Relays (monotonic): /geraet/pc meldet die Laufzeit, damit Jarvis „seit dem Neustart unbekannt“ nicht als „beendet“ liest.
RELAY_START = time.monotonic()
_KEINE = object()   # der Aufruf hat das Handy nie erreicht: nichts wurde geaendert
_UNKLAR = object()  # der Aufruf war beim Handy, die Antwort kam aber nicht an: ob er ausgefuehrt wurde, ist offen

# Laufende Hintergrundaufgaben brauchen eine feste Referenz, sonst kann asyncio sie mitten im Lauf einsammeln.
_aufgaben = set()


def _im_hintergrund(koroutine) -> None:
    aufgabe = asyncio.create_task(koroutine)
    _aufgaben.add(aufgabe)
    aufgabe.add_done_callback(_aufgaben.discard)


def _gleich(wert: str, token: str) -> bool:
    return bool(token) and hmac.compare_digest(wert.encode(), token.encode())


def _token(request: web.Request) -> str:
    return request.headers.get("X-Jarvis-Token", "")


def darf_pc(request: web.Request) -> bool:
    """Rolle „pc+signal“: der bisherige Geraete-Token."""
    return _gleich(_token(request), TOKEN)


_alt_gemeldet = {}  # Pfad -> monotonic der letzten Meldung „alter Token“


def darf_handy(request: web.Request) -> bool:
    """Rolle „handy“. Ohne JARVIS_HANDY_TOKEN wie bisher der alte Token; im Uebergang beide."""
    wert = _token(request)
    if not HANDY_TOKEN:
        return _gleich(wert, TOKEN)
    if _gleich(wert, HANDY_TOKEN):
        return True
    if ALT_TOKEN_HANDY and _gleich(wert, TOKEN):
        jetzt = time.monotonic()
        if jetzt - _alt_gemeldet.get(request.path, -1e9) >= 60:
            _alt_gemeldet[request.path] = jetzt
            log.info("alter Token an %s", request.path)
        return True
    return False


def darf_signal(request: web.Request) -> bool:
    """/geraet/signal: beide Rollen (apk-update und Cloud-Bau mit dem alten Token, das Handy mit seinem)."""
    return darf_pc(request) or darf_handy(request)


# Mehrere Jarvis-Geraete (seit dem Tablet): Jedes meldet sich mit der Kopfzeile X-Jarvis-Geraet („handy“, „tablet“).
# Fehlt sie (aelteres APK), ist es das Handy: Fuer das Handy aendert sich dadurch nichts.
GERAET_KENNUNG = re.compile(r"^[a-z0-9_-]{1,20}$")
HAUPTGERAET = "handy"
GERAETE_HOECHSTENS = 6
AUFTRAG_GERAETE = ZUSTAND.with_name("auftrag-geraete.json")
# Warteschlangen der nicht verbundenen Geraete (Review 21.11.2026): Ein Neustart des Relays (Deploy) verlor sonst alles, was fuer ein
# getrenntes Geraet eingereiht war, und Handy und Tablet blieben danach dauerhaft verschieden. Gesichert hoechstens alle 5 s.
WARTESCHLANGEN = ZUSTAND.with_name("warteschlangen.json")
_SCHLANGEN_GEAENDERT = [False]
AUFTRAG_GERAETE_ALTER_S = 60 * 86_400
ALLE_GERAETE = "*"


def geraet_kennung(request: web.Request) -> str:
    wert = request.headers.get("X-Jarvis-Geraet", "").strip().lower()
    return wert if GERAET_KENNUNG.match(wert) else HAUPTGERAET


class Geraet:
    """Ein Jarvis-Geraet am Relay: eigene Verbindung, eigenes Geheimnis (eigene Plugin-Adresse), eigene Warteschlangen."""

    def __init__(self, kennung: str):
        self.kennung = kennung
        self.geheimnis = ""          # zuletzt von diesem Geraet gemeldetes Geheimnis
        self.gemerkt = {}            # Methode -> result-Objekt
        self.ws = None
        # Signale, die ohne verbundenes Geraet kamen (hoechstens 20): gehen beim naechsten Verbinden raus. Eine Liste statt
        # eines Platzes: Zwei apk-update-Laeufe im Funkloch verloren sonst das Signal des ersten.
        self.ausstehend = []
        self.meldungen = []          # Programmier-Meldungen ohne Verbindung (hoechstens 1000, aelteste fallen weg)
        self.da = asyncio.Event()

    @property
    def name(self) -> str:
        return "Handy" if self.kennung == HAUPTGERAET else self.kennung.capitalize()

    @property
    def ablage_name(self) -> str:
        """Unter diesem Namen meldet sich das Geraet in der gemeinsamen Ablage: „Jarvis Handy“, „Jarvis Tablet“."""
        return "Jarvis " + self.name

    def verbunden(self) -> bool:
        return self.ws is not None and not self.ws.closed

    async def sende(self, daten: dict) -> bool:
        ws = self.ws
        if ws is None or ws.closed:
            return False
        try:
            await ws.send_str(json.dumps(daten, ensure_ascii=False))
            return True
        except (ConnectionError, RuntimeError):
            return False


class Relay:
    def __init__(self):
        self.geraete = {HAUPTGERAET: Geraet(HAUPTGERAET)}
        self.drucker_geraet = {}     # DRUCKER-ID -> Kennung des Geraets, auf dem das Teil liegt (nur im Speicher)
        self.offen = {}              # Aufruf-id -> (Future, WebSocket, ueber die der Aufruf ging)
        self.kanaele = []            # AgentenKanal je Rechner: reichen beim Verbinden unquittierte Post nach
        self.cortex = None           # Cortex: beantwortet Gedächtnis-Werkzeuge selbst, wenn kein Handy da ist
        self.dialoge = None          # RechnerDialoge: reicht beim Verbinden den Stand offener Bestätigungsdialoge nach
        # Welches Geraet einen Programmierauftrag gestellt hat: Dorthin gehen seine Meldungen und Rueckfragen.
        # AUFTRAG_ID -> [Kennung oder "*" (am Rechner gestartete Sitzung: alle Geraete), Zeit]
        self.auftrag_geraet = {}
        self._schlangen_sperre = asyncio.Lock()   # nie zwei Schreiber der Warteschlangen-Datei zugleich
        self._lade()

    # Das Handy unter den bisherigen Namen: Tagebuch, Agentenkanal und Ablage fragen wie bisher nach relay.ws.
    @property
    def handy(self) -> Geraet:
        return self.geraete[HAUPTGERAET]

    @property
    def ws(self):
        return self.handy.ws

    def _lade(self):
        try:
            daten = json.loads(ZUSTAND.read_text("utf-8"))
            self.handy.geheimnis = daten.get("geheimnis", "")
            self.handy.gemerkt = daten.get("gemerkt", {})
            for kennung, stand in (daten.get("geraete") or {}).items():
                if GERAET_KENNUNG.match(kennung) and kennung != HAUPTGERAET and isinstance(stand, dict):
                    geraet = self.geraete.setdefault(kennung, Geraet(kennung))
                    geraet.geheimnis = stand.get("geheimnis", "")
                    geraet.gemerkt = stand.get("gemerkt", {})
        except Exception:
            pass
        try:
            for kennung, liste in (json.loads(WARTESCHLANGEN.read_text("utf-8")) or {}).items():
                # Nur bekannte Geraete (Handy und die im Zustand gesicherten), nie eines allein aus dieser Datei anlegen.
                if kennung in self.geraete and isinstance(liste, list):
                    self.geraete[kennung].meldungen = [m for m in liste if isinstance(m, dict)]
        except Exception:
            pass
        try:
            grenze = time.time() - AUFTRAG_GERAETE_ALTER_S
            self.auftrag_geraet = {k: v for k, v in json.loads(AUFTRAG_GERAETE.read_text("utf-8")).items()
                                   if isinstance(v, list) and len(v) == 2 and v[1] > grenze}
        except Exception:
            pass

    def _sichere(self):
        try:
            ZUSTAND.parent.mkdir(parents=True, exist_ok=True)
            # Das Handy bleibt im alten Format oben: Eine aeltere relay.py liest die Datei unveraendert.
            weitere = {k: {"geheimnis": g.geheimnis, "gemerkt": g.gemerkt} for k, g in self.geraete.items() if k != HAUPTGERAET}
            ZUSTAND.write_text(json.dumps({"geheimnis": self.handy.geheimnis, "gemerkt": self.handy.gemerkt, "geraete": weitere}), "utf-8")
        except Exception as fehler:
            log.warning("Zustand nicht gesichert: %s", fehler)

    def _schlangen_abzug(self) -> dict | None:
        """Flache Kopie der Warteschlangen, wenn sie sich geaendert haben (auf der Ereignisschleife, billig); sonst None."""
        if not _SCHLANGEN_GEAENDERT[0]:
            return None
        _SCHLANGEN_GEAENDERT[0] = False
        return {k: list(g.meldungen) for k, g in self.geraete.items() if g.meldungen}

    @staticmethod
    def _schlangen_schreiben(abzug: dict) -> None:
        try:
            WARTESCHLANGEN.parent.mkdir(parents=True, exist_ok=True)
            teil = WARTESCHLANGEN.with_suffix(".teil")
            # Gestreamt statt als ein Riesen-String: bis zu 12 MB Sitzungen je Geraet sprengten sonst die 128 MB des Dienstes.
            with open(teil, "w", encoding="utf-8") as f:
                json.dump(abzug, f, ensure_ascii=False)
            teil.replace(WARTESCHLANGEN)
        except Exception as fehler:
            _SCHLANGEN_GEAENDERT[0] = True
            log.warning("Warteschlangen nicht gesichert: %s", fehler)

    def schlangen_sichern(self) -> None:
        """Beim Beenden: gleich hier schreiben."""
        abzug = self._schlangen_abzug()
        if abzug is not None:
            self._schlangen_schreiben(abzug)

    async def schlangen_sichern_bald(self) -> None:
        """Serialisieren und Schreiben im Hintergrund-Thread: Bis zu 12 MB Sitzungen hielten sonst die Ereignisschleife an."""
        async with self._schlangen_sperre:
            abzug = self._schlangen_abzug()
            if abzug is not None:
                await asyncio.to_thread(self._schlangen_schreiben, abzug)

    async def schlangen_waechter(self) -> None:
        while True:
            await asyncio.sleep(5)
            await self.schlangen_sichern_bald()

    def zu_geheimnis(self, geheimnis: str):
        """Das Geraet, dem dieses Geheimnis gehoert, sonst None."""
        for geraet in self.geraete.values():
            if len(geraet.geheimnis) >= 32 and hmac.compare_digest(geheimnis.encode(), geraet.geheimnis.encode()):
                return geraet
        return None

    def passt(self, geheimnis: str) -> bool:
        return self.zu_geheimnis(geheimnis) is not None

    def zu_ablage_name(self, name: str):
        return next((g for g in self.geraete.values() if g.ablage_name == name), None)

    def auftrag_merken(self, auftrag_id: str, kennung: str) -> None:
        auftrag_id = auftrag_id.strip().upper()
        if not auftrag_id or (self.auftrag_geraet.get(auftrag_id) or [None])[0] == kennung:
            return
        self.auftrag_geraet[auftrag_id] = [kennung, int(time.time())]
        try:
            grenze = time.time() - AUFTRAG_GERAETE_ALTER_S
            self.auftrag_geraet = {k: v for k, v in self.auftrag_geraet.items() if v[1] > grenze}
            teil = AUFTRAG_GERAETE.with_suffix(".teil")
            teil.write_text(json.dumps(self.auftrag_geraet), "utf-8")
            teil.replace(AUFTRAG_GERAETE)
        except Exception as fehler:
            log.warning("Auftrag-Geraete nicht gesichert: %s", fehler)

    def _ziele(self, daten: dict) -> list:
        """Wohin eine Programmier-Meldung geht: an das Geraet, das den Auftrag gestellt hat. Am Rechner direkt gestartete
        Sitzungen (Feld „lokal“) gehoeren keinem Geraet und erscheinen auf allen; alles Unbekannte geht wie bisher ans Handy."""
        auftrag_id = str(daten.get("auftrag_id") or "").strip().upper()
        if isinstance(daten.get("lokal"), dict) and auftrag_id not in self.auftrag_geraet:
            self.auftrag_merken(auftrag_id, ALLE_GERAETE)
        kennung = (self.auftrag_geraet.get(auftrag_id) or [HAUPTGERAET])[0]
        if kennung == ALLE_GERAETE:
            return list(self.geraete.values())
        return [self.geraete.get(kennung) or self.handy]

    # ---------------------------------------------------------------- Handy und Tablet

    async def geraet(self, request: web.Request) -> web.StreamResponse:
        geheimnis = request.headers.get("X-Jarvis-Geheimnis", "")
        if not darf_handy(request) or len(geheimnis) < 32:
            return web.Response(status=404, text="Not found")
        kennung = geraet_kennung(request)
        geraet = self.geraete.get(kennung)
        if geraet is None and len(self.geraete) >= GERAETE_HOECHSTENS:
            return web.Response(status=404, text="Not found")
        # Ein Geheimnis gehoert genau einem Geraet. Meldet ein zweites dasselbe (kopierte App-Daten), bliebe unklar, wen ein
        # Aufruf meint, und beide wuerfen sich gegenseitig hinaus: abweisen, bis es ein eigenes hat.
        inhaber = self.zu_geheimnis(geheimnis)
        if inhaber is not None and inhaber.kennung != kennung:
            log.warning("%s meldet das Geheimnis von %s: abgewiesen", kennung, inhaber.kennung)
            return web.Response(status=409, text="Geheimnis gehoert einem anderen Geraet")
        if geraet is None:
            geraet = self.geraete[kennung] = Geraet(kennung)
        ws = web.WebSocketResponse(heartbeat=20, max_msg_size=MAX_RUMPF * 2)
        await ws.prepare(request)
        alt = geraet.ws
        geraet.ws = ws
        if alt is not None and not alt.closed:
            # Im Hintergrund: Haengt die alte Verbindung am toten Netz, wartete close() bis zu 10 s auf die Gegenstelle,
            # und so lange laege die neue (mit den nachgereichten Antworten) ungelesen.
            _im_hintergrund(alt.close())
        if geheimnis != geraet.geheimnis:
            geraet.geheimnis, geraet.gemerkt = geheimnis, {}
            self._sichere()
        geraet.da.set()
        log.info("%s verbunden", geraet.name)
        while geraet.meldungen:
            meldung = geraet.meldungen.pop(0)
            _SCHLANGEN_GEAENDERT[0] = True
            try:
                await ws.send_str(json.dumps(meldung))
            except (ConnectionError, RuntimeError):
                geraet.meldungen.insert(0, meldung)
                _SCHLANGEN_GEAENDERT[0] = True
                break
        # Gleich sichern, was zugestellt ist: Ein Neustart in den naechsten Sekunden schickte es sonst noch einmal.
        _im_hintergrund(self.schlangen_sichern_bald())
        while geraet.ausstehend:
            signal = geraet.ausstehend.pop(0)
            try:
                await ws.send_str(json.dumps(signal))
                log.info("Ausstehendes Signal %s nachgereicht (%s)", signal.get("signal"), geraet.name)
            except (ConnectionError, RuntimeError):
                geraet.ausstehend.insert(0, signal)
                break
        for kanal in self.kanaele:
            await kanal.nachreichen(ws, kennung)
        if self.dialoge is not None:
            await self.dialoge.nachreichen(geraet)
        try:
            async for nachricht in ws:
                if nachricht.type != WSMsgType.TEXT:
                    continue
                try:
                    daten = json.loads(nachricht.data)
                except ValueError:
                    continue
                # Die Antwort darf ueber eine neuere Verbindung kommen als der Aufruf: zugeordnet wird ueber die id.
                eintrag = self.offen.pop(daten.get("id"), None)
                if eintrag is not None and not eintrag[0].done():
                    eintrag[0].set_result(daten.get("antwort"))
        finally:
            if geraet.ws is ws:
                geraet.ws = None
                geraet.da.clear()
                log.info("%s getrennt", geraet.name)
                _im_hintergrund(self._nach_trennung(ws, geraet))
        return ws

    async def _nach_trennung(self, alt, geraet: Geraet) -> None:
        """Kommt das Geraet nicht bald zurueck, warten offene Aufrufe nicht stur bis zum Zeitlimit."""
        try:
            await asyncio.wait_for(geraet.da.wait(), NACH_TRENNUNG_S)
            return  # wieder da: Die Antworten kommen ueber die neue Verbindung
        except asyncio.TimeoutError:
            pass
        for wartend, ws in list(self.offen.values()):
            if ws is alt and not wartend.done():
                wartend.set_result(_UNKLAR)

    async def an_alle(self, daten: dict, ausser: Geraet | None = None) -> None:
        """Ein Signal ohne Warteschlange an alle gerade verbundenen Geraete (Tagebuch, Ablage): Wer fehlt, gleicht beim Verbinden ohnehin ab."""
        for geraet in list(self.geraete.values()):
            if geraet is not ausser:
                await geraet.sende(daten)

    async def signal(self, request: web.Request) -> web.Response:
        """Ein Signal von aussen (z. B. "update" vom apk-update-Skript am PC) sofort weiterreichen: mit dem Feld "geraet" nur an
        dieses Geraet, sonst an alle (ohne Verbindung in dessen Warteschlange). "zugestellt" meint wie bisher das Handy,
        bei einem benannten Geraet dieses."""
        if not darf_signal(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = await request.json()
            assert isinstance(daten, dict) and isinstance(daten.get("signal"), str) and daten["signal"]
        except Exception:
            return web.Response(status=400, text="Signal fehlt")
        benannt = self.geraete.get(str(daten.get("geraet") or ""))
        je_geraet = {}
        for geraet in ([benannt] if benannt is not None else list(self.geraete.values())):
            je_geraet[geraet.kennung] = await geraet.sende(daten)
            if je_geraet[geraet.kennung]:
                log.info("Signal %s ans %s", daten["signal"], geraet.name)
            else:
                geraet.ausstehend.append(daten)
                del geraet.ausstehend[:-20]
                log.info("Signal %s gemerkt: %s nicht verbunden", daten["signal"], geraet.name)
        return web.json_response({"zugestellt": je_geraet[(benannt or self.handy).kennung], "geraete": je_geraet})

    async def programmier_meldung(self, daten: dict, ausser: "Geraet | None" = None) -> bool:
        """Reicht eine Programmier-Meldung an Handy und Tablet: Frank will jede Sitzung auf beiden Geraeten gleich und live sehen
        (21.11.2026); _ziele bleibt fuer die Zuordnung lokaler Sitzungen. Ohne Verbindung kommt sie in die Warteschlange des
        Geraets. True = mindestens einem Geraet sofort zugestellt. [ausser]: dieses Geraet hat sie schon (Spiegel, MCP).
        relay_ms = Eingang beim Relay: Aus der Warteschlange nachgereichte Meldungen verbucht Jarvis mit dieser Zeit, nicht als frisch."""
        daten.setdefault("relay_ms", int(time.time() * 1000))
        self._ziele(daten)
        zugestellt = False
        for geraet in [g for g in self.geraete.values() if g is not ausser]:
            if await geraet.sende(daten):
                zugestellt = True
            # Lebenszeichen nur live: nachgereicht hätten sie keinen Wert und verdrängten echte Meldungen aus der Warteschlange.
            elif daten.get("stand") != "puls":
                self._einreihen(geraet, daten)
        return zugestellt

    @staticmethod
    def _einreihen(geraet: "Geraet", daten: dict) -> None:
        """Warteschlange eines nicht verbundenen Geraets. 1000 Meldungen (eine am PC gestartete Sitzung soll auch nach laengerer
        Funkstille komplett in Jarvis stehen); gekuerzt werden zuerst gewoehnliche Meldungen, nie die Session, zu der sie gehoeren.
        Ganze Sessions (Spiegel „sitzung“) sind gross und der Dienst hat 128 MB: je Auftrag bzw. Gespraech nur die neueste,
        hoechstens 40 und zusammen 12 MB."""
        if daten.get("art") == "sitzung":
            schluessel = (daten.get("auftrag_id"), daten.get("gespraech") or "")
            geraet.meldungen = [m for m in geraet.meldungen
                                if not (m.get("art") == "sitzung" and (m.get("auftrag_id"), m.get("gespraech") or "") == schluessel)]
            daten = {**daten, "_groesse": len(json.dumps(daten, ensure_ascii=False))}
        # Nachgereicht statt live: Jarvis verbucht sie mit relay_ms und wertet sie nicht als Beweis, dass die Sitzung jetzt laeuft.
        geraet.meldungen.append({**daten, "nachgereicht": True})
        _SCHLANGEN_GEAENDERT[0] = True
        gross = [m for m in geraet.meldungen if m.get("art") == "sitzung"]
        while gross and (len(gross) > 40 or sum(m.get("_groesse", 0) for m in gross) > 12_000_000):
            geraet.meldungen.remove(gross.pop(0))
        klein = [i for i, m in enumerate(geraet.meldungen) if m.get("art") != "sitzung"]
        for i in reversed(klein[:max(0, len(geraet.meldungen) - 1000)]):
            del geraet.meldungen[i]

    async def spiegel(self, request: web.Request) -> web.Response:
        """POST /geraet/spiegel (Handy, Tablet): {"art", "auftrag_id", ...}. Was nur auf einem Geraet entsteht (neuer Auftrag samt
        Gespraech, Nachtrag, Franks und Jarvis' Zeilen, geloeschte Session), geht an die anderen Geraete, damit beide dieselbe
        Programmier-Session zeigen. Der Relay reicht nur weiter, er wertet nichts aus."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = await request.json()
            assert isinstance(daten, dict) and daten.get("art") in ("sitzung", "zeile", "nachtrag", "weg", "verlauf")
        except Exception:
            return web.Response(status=400, text="Spiegel unlesbar")
        von = self.geraete.get(geraet_kennung(request)) or self.handy
        auftrag_id = str(daten.get("auftrag_id") or "").strip().upper()[:20]
        # Ein neuer Auftrag gehoert dem Geraet, das ihn gestellt hat (auch in der Cloud, die nicht ueber pc-auftrag laeuft):
        # Dorthin gehen seine selbst gemeldeten Fortschritte zuerst, nur dort wird der Abschluss vorgelesen.
        if daten.get("art") == "sitzung" and daten.get("live") and auftrag_id and auftrag_id not in self.auftrag_geraet:
            self.auftrag_merken(auftrag_id, von.kennung)
        # Eigenes Signal: Aeltere Jarvis-Fassungen kennen es nicht und lassen es liegen (unter „programmieren“ hielten sie es
        # fuer eine Meldung der Sitzung und setzten den Auftrag auf „laeuft“).
        daten = {**daten, "signal": "programmier_spiegel", "stand": "spiegel", "von": von.kennung, "auftrag_id": auftrag_id}
        zugestellt = await self.programmier_meldung(daten, ausser=von)
        return web.json_response({"zugestellt": zugestellt})

    async def _fortschritt_spiegeln(self, argumente: dict, hat: "Geraet", antwort: str) -> None:
        """Eine selbst gemeldete Fortschrittsmeldung (MCP) kam bei [hat] an: die anderen Geraete bekommen sie wie eine Meldung des
        Hooks. Gab die Antwort Nachtraege an die Sitzung, gelten sie dort ebenfalls als zugestellt (sonst kaemen sie doppelt)."""
        auftrag_id = str(argumente.get("auftrag_id") or "").strip().upper()
        stand = str(argumente.get("stand") or "")
        if not auftrag_id or stand not in ("laeuft", "frage", "fertig", "fehler"):
            return
        try:
            ergebnis = json.loads(antwort).get("result") or {}
            text = " ".join(str(t.get("text", "")) for t in ergebnis.get("content") or [])
        except (ValueError, AttributeError):
            return
        if ergebnis.get("isError"):
            return
        # Wie die App: „Antwort auf G…:“ vorn wird zur Sprechblase 💬 (sonst zeigte das andere Geraet einen anderen Text).
        schritt = str(argumente.get("schritt") or "").strip()
        antwort_auf = str(argumente.get("antwort_auf") or "").strip()
        vorspann = re.match(r"^(?:💬\s*)?Antwort auf (G[A-Z0-9]{5})\s*:", schritt, re.IGNORECASE)
        if vorspann:
            schritt = schritt[vorspann.end():].strip()
        if vorspann or antwort_auf:
            schritt = "💬 " + schritt
        await self.programmier_meldung({"signal": "programmieren", "auftrag_id": auftrag_id, "stand": stand, "schritt": schritt[:20_000],
                                        "link": str(argumente.get("link") or "")[:500], "gespiegelt": True}, ausser=hat)
        ids = re.findall(r"NACHTRAG (N[A-Z0-9]{5}|G[A-Z0-9]{5}):", text)
        if ids:
            await self.programmier_meldung({"signal": "programmieren", "auftrag_id": auftrag_id, "stand": "nachtrag",
                                            "nachtrag_ids": ids, "schritt": "", "gespiegelt": True}, ausser=hat)

    # ---------------------------------------------------------------- ChatGPT

    async def mcp(self, request: web.Request) -> web.Response:
        # Das Geheimnis der Adresse bestimmt das Geraet: Jedes hat seine eigene Plugin-Adresse.
        geraet = self.zu_geheimnis(request.match_info["geheimnis"])
        if geraet is None:
            return web.Response(status=404, text="Not found")
        if request.method != "POST":
            return web.Response(status=405, text="Method not allowed", headers={"Allow": "POST"})
        rumpf = await request.text()
        try:
            anfrage = json.loads(rumpf)
        except ValueError:
            request["rpc"] = "?"
            return self._json({"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": "Ungueltiges JSON"}}, 400)
        einzeln = anfrage if isinstance(anfrage, dict) else None
        methode = einzeln.get("method", "") if einzeln else ""
        # Fuer die Mitschrift: erst hier, nach der Pruefung des Geheimnisses (fremde Ruempfe werden nie geparst).
        parameter = einzeln.get("params") if einzeln is not None else None
        name = parameter.get("name", "") if isinstance(parameter, dict) else ""
        request["rpc"] = (str(methode) + (":" + str(name) if methode == "tools/call" else "")) if einzeln is not None else "stapel"

        # Benachrichtigungen (ohne id, z. B. notifications/initialized) beantwortet das Handy nie: keine Rundreise dafuer.
        if einzeln is not None and einzeln.get("id") is None:
            return web.Response(status=202)
        if isinstance(anfrage, list) and anfrage and all(isinstance(x, dict) and x.get("id") is None for x in anfrage):
            return web.Response(status=202)
        # Ping prueft nur, ob der Dienst lebt: bei verbundenem Handy sofort antworten.
        if methode == "ping" and geraet.verbunden():
            return self._json({"jsonrpc": "2.0", "id": einzeln["id"], "result": {}})
        if methode == "tools/call" and name in AUFTRAG_WERKZEUGE:
            return await self._auftrag_aufruf(einzeln, rumpf, geraet)
        quelle = ""
        if methode == "tools/call" and name.startswith("langzeitgedaechtnis_"):
            # Wer ins Langzeitgedächtnis schreibt, steht dort im Zeitstrahl: Claude, ChatGPT, Jarvis am Rechner …
            if not isinstance(parameter.get("arguments"), dict):
                parameter["arguments"] = {}
            quelle = str(parameter["arguments"].get("_quelle") or "") or aufrufer(request.headers.get("User-Agent", ""))
            parameter["arguments"]["_quelle"] = quelle
            # ChatGPT schickt je Gespräch eine feste, anonyme Kennung mit: So gehören Einträge aus demselben Chat erkennbar zusammen, auch wenn das Modell keinen Titel nennt.
            meta = parameter.get("_meta")
            if isinstance(meta, dict) and isinstance(meta.get("openai/session"), str):
                parameter["arguments"]["_kennung"] = meta["openai/session"][:200]
            rumpf = json.dumps(anfrage, ensure_ascii=False)
        if methode == "tools/call" and name == "drucker_auftrag_lesen" and isinstance(parameter.get("arguments"), dict) \
                and parameter["arguments"].get("alle") is True and not parameter["arguments"].get("drucker_id"):
            liste = await self._drucker_liste(einzeln, rumpf)
            if liste is not None:
                return liste
        if methode == "tools/call" and name in DRUCKER_WERKZEUGE:
            geraet = await self._drucker_geraet(parameter, geraet)

        if geraet.ws is None:
            if quelle and (direkt := await self._gedaechtnis_ohne_handy(einzeln, name, quelle)):
                return direkt                          # nicht erst auf das Handy warten
            try:
                await asyncio.wait_for(geraet.da.wait(), WARTE_AUF_HANDY_S)
            except asyncio.TimeoutError:
                return self._ohne_handy(einzeln, methode, geraet)

        antwort = await self._frage_handy(rumpf, geraet)
        if antwort is _KEINE and quelle and (direkt := await self._gedaechtnis_ohne_handy(einzeln, name, quelle)):
            return direkt
        if antwort is _UNKLAR and methode == "tools/call":
            # Nicht "nichts geaendert" melden: Der Auftrag kam an, ein blindes Wiederholen legte Termine, Ideen oder Mails doppelt an.
            log.warning("Antwort des Handys blieb aus (%s)", (einzeln.get("params") or {}).get("name", ""))
            text = ("Jarvis hat den Auftrag erhalten, aber die Antwort kam nicht an. Ob er ausgeführt wurde, ist unklar. "
                    "Prüfe es zuerst mit dem passenden _lesen-Werkzeug und wiederhole schreibende Aufrufe nicht blind; "
                    "einen rein lesenden Aufruf kannst du einfach noch einmal stellen.")
            return self._json({"jsonrpc": "2.0", "id": einzeln["id"],
                               "result": {"content": [{"type": "text", "text": text}], "isError": True}})
        if antwort is _KEINE or antwort is _UNKLAR:
            return self._ohne_handy(einzeln, methode, geraet)
        if antwort is None:                      # reine Benachrichtigung
            return web.Response(status=202)
        if methode in MERKBAR:
            try:
                ergebnis = json.loads(antwort).get("result")
                if ergebnis is not None and geraet.gemerkt.get(methode) != ergebnis:
                    geraet.gemerkt[methode] = ergebnis
                    self._sichere()
            except ValueError:
                pass
        return web.Response(text=antwort, content_type="application/json")

    async def cad_seiten(self, request: web.Request) -> web.StreamResponse:
        """Reicht Aufrufe der CAD-Helfer an den Seiten-Dienst durch, grosse Projekte stueckweise (der Relay hat nur 128 MB)."""
        geheimnis = request.match_info["geheimnis"]
        if not self.passt(geheimnis):
            return web.Response(status=404, text="Not found")
        weg = request.match_info["weg"]
        if not re.fullmatch(r"projekt/[A-Za-z0-9]{6,40}(/[a-z]{1,20})?", weg):
            return web.Response(status=404, text="Not found")
        kopf = {"X-Jarvis-Adresse": f"http://relay:8080/j/{geheimnis}/mcp", "Content-Type": request.headers.get("Content-Type", "application/octet-stream")}
        daten = request.content.iter_chunked(65536) if request.method in ("PUT", "POST") else None
        try:
            async with ClientSession(timeout=ClientTimeout(total=300, sock_connect=5)) as sitzung:
                async with sitzung.request(request.method, f"{CAD_SEITEN}/intern/{weg}", params=request.query, data=daten, headers=kopf) as r:
                    antwort = web.StreamResponse(status=r.status, headers={k: r.headers[k] for k in ("Content-Type", "X-Stand") if k in r.headers})
                    await antwort.prepare(request)
                    async for stueck in r.content.iter_chunked(65536):
                        await antwort.write(stueck)
                    await antwort.write_eof()
                    return antwort
        except (ClientError, asyncio.TimeoutError) as e:
            log.warning("CAD-Seiten nicht erreichbar: %s", type(e).__name__)
            return self._json({"fehler": "Der Seiten-Dienst antwortet nicht."}, 502)

    async def _drucker_liste(self, einzeln: dict, rumpf: str):
        """Alle Teile des Drucker-Skills von Handy und Tablet in einer Liste (Jarvis unter Windows und am Mac). „fehlt“ nennt Geraete ohne
        Verbindung. None = kein Geraet hat geantwortet, dann gilt der normale Weg mit seiner Fehlermeldung."""
        alle = list(self.geraete.values())
        da = [g for g in alle if g.verbunden()]
        antworten = await asyncio.gather(*(self._frage_handy(rumpf, g) for g in da), return_exceptions=True)
        teile, fehlt, gefragt = [], [g.name for g in alle if g not in da], False
        for geraet, antwort in zip(da, antworten):
            try:
                ergebnis = json.loads(antwort)["result"]
                if ergebnis.get("isError"):
                    raise ValueError
                daten = ergebnis.get("structuredContent") or json.loads(ergebnis["content"][0]["text"])
                eigene = [t for t in daten["teile"] if isinstance(t, dict) and t.get("drucker_id")]
            except (ValueError, KeyError, IndexError, TypeError, AttributeError):
                fehlt.append(geraet.name)
                continue
            gefragt = True
            for t in eigene:
                self.drucker_geraet[str(t["drucker_id"])] = geraet.kennung
                teile.append({**t, "geraet": geraet.name})
        if not gefragt:
            return None
        daten = {"teile": teile, "fehlt": fehlt}
        return self._json({"jsonrpc": "2.0", "id": einzeln["id"], "result": {
            "content": [{"type": "text", "text": json.dumps(daten, ensure_ascii=False)}], "structuredContent": daten, "isError": False}})

    async def _drucker_geraet(self, parameter: dict, adresse: Geraet) -> Geraet:
        """Das Geraet, auf dem das Teil mit dieser drucker_id liegt. Beim ersten Mal fragt das Relay die Geraete der Reihe nach mit
        einem rein lesenden Aufruf, danach merkt es sich das Geraet, das die Masse geliefert hat (nie eines, das nur mit irgendeinem
        Fehler geantwortet hat). Kennt es keines, bleibt es bei dem der Adresse (dessen Meldung nennt den Grund); fehlt gerade genau
        ein Geraet, liegt das Teil wohl dort, und „hat keine Verbindung“ ist die richtige Meldung statt „gibt es nicht“."""
        argumente = parameter.get("arguments")
        kennung = str(argumente.get("drucker_id") or "").strip() if isinstance(argumente, dict) else ""
        if not kennung:
            return adresse
        gemerkt = self.geraete.get(self.drucker_geraet.get(kennung, ""))
        if gemerkt is not None:
            return gemerkt
        frage = json.dumps({"jsonrpc": "2.0", "id": 1, "method": "tools/call",
                            "params": {"name": "drucker_masse_lesen", "arguments": {"drucker_id": kennung}}})
        unbekannt = False
        for geraet in dict.fromkeys([adresse, *self.geraete.values()]):
            if not geraet.verbunden():
                continue
            antwort = await self._frage_handy(frage, geraet)
            if not isinstance(antwort, str):
                continue
            if self._unbekannt(antwort, DRUCKER_UNBEKANNT):
                unbekannt = unbekannt or geraet is adresse
            elif self._gelungen(antwort):
                if len(self.drucker_geraet) > 500:
                    self.drucker_geraet.clear()
                self.drucker_geraet[kennung] = geraet.kennung
                return geraet
        fern = [g for g in self.geraete.values() if not g.verbunden()]
        return fern[0] if unbekannt and len(fern) == 1 else adresse

    @staticmethod
    def _gelungen(antwort: str) -> bool:
        """Hat das Geraet den Aufruf wirklich ausgefuehrt (Ergebnis ohne Fehler)?"""
        try:
            ergebnis = json.loads(antwort).get("result")
            return isinstance(ergebnis, dict) and not ergebnis.get("isError")
        except (ValueError, AttributeError):
            return False

    async def _auftrag_aufruf(self, einzeln: dict, rumpf: str, adresse: Geraet) -> web.Response:
        """Meldung einer Sitzung an ihren Auftrag: zuerst an das Geraet, das ihn gestellt hat, dann an das der Adresse, dann an
        die uebrigen verbundenen. Ein Geraet, das den Auftrag nicht kennt, aendert nichts (die App prueft das zuerst), daher ist
        das Weiterfragen sicher. Kennt ihn keines, eine verstaendliche Meldung statt „Unbekannte auftrag_id“."""
        argumente = (einzeln.get("params") or {}).get("arguments") or {}
        auftrag_id = str(argumente.get("auftrag_id") or "").strip().upper() if isinstance(argumente, dict) else ""
        kennung = (self.auftrag_geraet.get(auftrag_id) or [None])[0]
        besitzer = self.geraete.get(kennung) if kennung and kennung != ALLE_GERAETE else None
        reihe = list(dict.fromkeys(g for g in [besitzer, adresse, *self.geraete.values()] if g is not None))
        gefragt, fern = [], []
        for geraet in reihe:
            # Auf Besitzer und Adresse kurz warten (Funkloch), die uebrigen nur, wenn sie gerade verbunden sind.
            if not geraet.verbunden():
                if geraet not in (besitzer, adresse):
                    continue
                try:
                    await asyncio.wait_for(geraet.da.wait(), WARTE_AUF_HANDY_S)
                except asyncio.TimeoutError:
                    fern.append(geraet.name)
                    continue
            antwort = await self._frage_handy(rumpf, geraet)
            if antwort is _KEINE:
                fern.append(geraet.name)
                continue
            if antwort is _UNKLAR:
                text = ("Jarvis hat die Meldung erhalten, aber die Antwort kam nicht an. Ob sie eingetragen wurde, ist unklar. "
                        "Arbeite normal weiter; die nächste Meldung zeigt Frank den aktuellen Stand.")
                return self._json({"jsonrpc": "2.0", "id": einzeln["id"],
                                   "result": {"content": [{"type": "text", "text": text}], "isError": True}})
            if not self._auftrag_unbekannt(antwort):
                if einzeln.get("params", {}).get("name") == "programmier_fortschritt":
                    _im_hintergrund(self._fortschritt_spiegeln(argumente, geraet, antwort))
                # Ohne Zuordnung (etwa ein Cloud-Auftrag) kuenftig gleich dorthin, auch fuer die Hook-Meldungen (_ziele).
                if kennung is None and auftrag_id and geraet is not adresse:
                    self.auftrag_merken(auftrag_id, geraet.kennung)
                return web.Response(text=antwort, content_type="application/json")
            gefragt.append(geraet.name)
        nummer = auftrag_id or "ohne Nummer"
        if not gefragt:
            text = (f"Jarvis ist gerade nicht erreichbar ({', '.join(fern) or 'kein Gerät verbunden'}). Die Meldung zu Auftrag {nummer} ist nicht "
                    "angekommen, es wurde nichts geändert. Arbeite normal weiter und melde den nächsten Schritt wie gewohnt.")
            return self._json({"jsonrpc": "2.0", "id": einzeln["id"],
                               "result": {"content": [{"type": "text", "text": text}], "isError": True}})
        text = (f"Diese Meldung ist nicht bei Frank angekommen: Kein Jarvis-Gerät kennt den Auftrag {nummer}"
                + (f" (gefragt: {', '.join(gefragt)})" if gefragt else "")
                + (f"; nicht erreichbar: {', '.join(fern)}" if fern else "") + ". "
                + ("Vermutlich ist das Gerät, von dem Frank den Auftrag gestellt hat, gerade ohne Verbindung: Versuche es bei der "
                   "nächsten Meldung erneut. " if fern else
                   "Prüfe, ob du genau die AUFTRAG-ID aus deinem Auftragstext angegeben hast. ")
                + "Arbeite normal weiter und sag Frank am Ende in der Sitzung selbst, was fertig ist, falls auch die Fertig-Meldung nicht ankommt.")
        log.warning("Auftrag %s keinem Geraet bekannt (gefragt %s, fern %s)", nummer, gefragt, fern)
        return self._json({"jsonrpc": "2.0", "id": einzeln["id"],
                           "result": {"content": [{"type": "text", "text": text}], "isError": True}})

    @classmethod
    def _auftrag_unbekannt(cls, antwort) -> bool:
        return cls._unbekannt(antwort, AUFTRAG_UNBEKANNT)

    @staticmethod
    def _unbekannt(antwort, anfaenge: tuple) -> bool:
        """Sagt das Geraet mit einem Fehler, der so anfaengt, dass es den Auftrag bzw. das Teil nicht kennt?"""
        try:
            ergebnis = json.loads(antwort).get("result") or {}
            text = " ".join(str(t.get("text", "")) for t in ergebnis.get("content") or [] if isinstance(t, dict)).strip()
            return bool(ergebnis.get("isError")) and text.startswith(anfaenge)
        except (ValueError, AttributeError, TypeError):
            return False

    async def _frage_handy(self, rumpf: str, geraet: Geraet):
        ws = geraet.ws
        if ws is None or ws.closed:
            # Die Verbindung schliesst gerade: kurz auf die neue warten (das Handy verbindet sich nach wenigen Sekunden neu).
            schleife = asyncio.get_running_loop()
            frist = schleife.time() + WARTE_AUF_HANDY_S
            while (ws is None or ws.closed) and schleife.time() < frist:
                await asyncio.sleep(0.25)
                ws = geraet.ws
            if ws is None or ws.closed:
                return _KEINE
        nummer = uuid.uuid4().hex
        wartend = asyncio.get_running_loop().create_future()
        self.offen[nummer] = (wartend, ws)
        try:
            try:
                await ws.send_str(json.dumps({"id": nummer, "rumpf": rumpf}))
            except (ConnectionError, RuntimeError):
                return _KEINE          # nie angekommen: es ist sicher nichts passiert
            try:
                return await asyncio.wait_for(wartend, ZEITLIMIT_S)
            except asyncio.TimeoutError:
                return _UNKLAR         # angekommen, aber keine Antwort: ob es lief, ist offen
        finally:
            self.offen.pop(nummer, None)

    async def _gedaechtnis_ohne_handy(self, einzeln, name: str, quelle: str) -> "web.Response | None":
        """Das Langzeitgedächtnis liegt auf diesem Server: Dafür muss Franks Handy nicht an sein. None = geht nur über das Handy."""
        if not quelle or self.cortex is None:
            return None
        ergebnis = await self.cortex.werkzeug(name, einzeln["params"]["arguments"], quelle)
        return None if ergebnis is None else self._json({"jsonrpc": "2.0", "id": einzeln["id"], "result": {"content": [{"type": "text", "text": ergebnis[0]}], "isError": ergebnis[1]}})

    def _ohne_handy(self, einzeln, methode: str, geraet: Geraet) -> web.Response:
        if einzeln is None:
            return web.Response(status=503, text="Handy nicht erreichbar")
        if einzeln.get("id") is None:
            return web.Response(status=202)
        if methode in geraet.gemerkt:
            return self._json({"jsonrpc": "2.0", "id": einzeln["id"], "result": geraet.gemerkt[methode]})
        if methode == "ping":
            return self._json({"jsonrpc": "2.0", "id": einzeln["id"], "result": {}})
        if methode == "tools/call":
            text = (f"Jarvis ist gerade nicht erreichbar: Franks {geraet.name} hat keine Verbindung. "
                    "Nichts wurde geändert. Sage das Frank und bitte ihn, es gleich noch einmal zu versuchen.")
            return self._json({"jsonrpc": "2.0", "id": einzeln["id"],
                               "result": {"content": [{"type": "text", "text": text}], "isError": True}})
        return self._json({"jsonrpc": "2.0", "id": einzeln["id"],
                           "error": {"code": -32000, "message": "Handy nicht erreichbar"}})

    @staticmethod
    def _json(daten, status: int = 200) -> web.Response:
        return web.Response(text=json.dumps(daten, ensure_ascii=False), status=status, content_type="application/json")


def aufrufer(agent: str) -> str:
    """Welche App über die Plugin-Adresse ruft, so wie Frank sie nennt."""
    a = agent.lower()
    return next((name for teil, name in (("claude-user", "Claude"), ("openai", "ChatGPT"), ("claude-code", "Claude Code"), ("jarvismac", "Jarvis Mac"), ("jarviswindows", "Jarvis Windows"),
                                         ("codex", "Codex"), ("antigravity", "Antigravity"), ("gemini", "Gemini")) if teil in a), "Plugin")


def herkunft_quelle(gemeldet: str, rufer: str) -> str:
    """„Claude-Sprachmodus“ sagt mehr als „Claude“. Nennt das Modell eine andere App als die, die wirklich ruft, bleibt beides sichtbar. Gleich in Cortex.kt (Quelle.mit)."""
    g = " ".join(gemeldet.split())[:45]
    return rufer if g.lower() in rufer.lower() else g if rufer in ("", "Plugin") or rufer.lower() in g.lower() else f"{g} (gemeldet von {rufer})"


class Tagebuch:
    """Holt die Tagebuch-Dateien aus Drive in einen lokalen Ordner und liest von dort."""

    def __init__(self):
        self.zuletzt = 0.0
        self.sperre = asyncio.Lock()
        self.fehler = ""
        self.fingerabdruck = None   # Stand des lokalen Ordners beim letzten Blick (Name, Groesse, Aenderungszeit)

    def _fingerabdruck(self) -> str:
        if not TAGEBUCH_ORDNER.exists():
            return ""
        teile = []
        for datei in sorted(TAGEBUCH_ORDNER.glob("*.md")):
            stat = datei.stat()
            teile.append(f"{datei.name}:{stat.st_size}:{int(stat.st_mtime)}")
        return str(hash("|".join(teile)))

    async def wache(self, relay) -> None:
        """Gleicht den Drive-Ordner regelmaessig ab, solange das Handy verbunden ist, und meldet jede Aenderung sofort."""
        while True:
            try:
                await asyncio.sleep(TAGEBUCH_ABSTAND_S + 1)
                if not any(g.verbunden() for g in relay.geraete.values()):
                    continue
                await self.hole()
                neu = self._fingerabdruck()
                if self.fingerabdruck is None or neu == self.fingerabdruck:
                    self.fingerabdruck = neu
                    continue
                # hole() kann bis zu 90 s dauern: Inzwischen kann sich das Handy neu verbunden haben, also neu lesen.
                if not any(g.verbunden() for g in relay.geraete.values()):
                    continue  # alten Fingerabdruck stehen lassen: Die naechste Runde meldet die Aenderung
                await relay.an_alle({"signal": "tagebuch"})
                log.info("Tagebuch geaendert: Signal an die Geraete")
                self.fingerabdruck = neu
            except asyncio.CancelledError:
                raise
            except Exception as ausnahme:
                log.warning("Tagebuch-Waechter: %s", ausnahme)

    async def hole(self) -> None:
        async with self.sperre:
            if time.time() - self.zuletzt < TAGEBUCH_ABSTAND_S:
                return
            if not Path(RCLONE_KONFIG).exists():
                self.fehler = "Der Drive-Zugang ist auf dem Server nicht eingerichtet."
                return
            TAGEBUCH_ORDNER.mkdir(parents=True, exist_ok=True)
            try:
                prozess = await asyncio.create_subprocess_exec(
                    "rclone", "sync", "gdrive-lesen:", str(TAGEBUCH_ORDNER), "--include", "*.md", "--max-depth", "1",
                    "--config", RCLONE_KONFIG, "--contimeout", "15s", "--timeout", "40s", "--retries", "2",
                    stdout=asyncio.subprocess.DEVNULL, stderr=asyncio.subprocess.PIPE)
                try:
                    _, fehler = await asyncio.wait_for(prozess.communicate(), 90)
                except asyncio.TimeoutError:
                    # wait_for bricht nur das Warten ab: rclone liefe sonst weiter, und der naechste Lauf startete einen zweiten
                    # Abgleich in denselben Ordner.
                    prozess.kill()
                    await prozess.wait()
                    raise
                if prozess.returncode == 0:
                    self.zuletzt, self.fehler = time.time(), ""
                else:
                    self.fehler = "Drive nicht lesbar: " + fehler.decode("utf-8", "replace").strip().splitlines()[-1][:200]
                    log.warning("Tagebuch: %s", self.fehler)
            except Exception as ausnahme:
                self.fehler = "Drive nicht lesbar: " + str(ausnahme)[:200]
                log.warning("Tagebuch: %s", self.fehler)

    async def neuer_zugang(self, request: web.Request) -> web.Response:
        """Nimmt einen frisch erteilten Nur-Lese-Zugang vom Handy an und traegt ihn in die rclone-Konfiguration ein."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            zugang = (await request.json()).get("token")
            assert isinstance(zugang, dict) and zugang.get("refresh_token") and zugang.get("access_token")
            konfig = Path(RCLONE_KONFIG)
            zeilen = konfig.read_text("utf-8").splitlines()
            assert any(z.startswith("token = ") for z in zeilen), "In der Konfiguration fehlt die Zeile token."
            zeile = "token = " + json.dumps({k: zugang[k] for k in ("access_token", "token_type", "refresh_token", "expiry") if k in zugang})
            konfig.write_text("\n".join(zeile if z.startswith("token = ") else z for z in zeilen) + "\n", "utf-8")
        except Exception as ausnahme:
            log.warning("Drive-Zugang nicht uebernommen: %s", ausnahme)
            return web.Response(status=400, text="Zugang nicht uebernommen")
        self.zuletzt, self.fehler = 0.0, ""
        # Den Abgleich nicht abwarten: Er kann bis zu 90 s dauern, das Handy gaebe nach 30 s auf und meldete faelschlich einen Fehler.
        _im_hintergrund(self._abgleich_nach_zugang())
        log.info("Drive-Zugang erneuert, Abgleich laeuft im Hintergrund")
        return web.json_response({"fehler": ""})

    async def _abgleich_nach_zugang(self) -> None:
        await self.hole()
        log.info("Abgleich nach neuem Drive-Zugang fertig, Fehler: %r", self.fehler)

    async def antwort(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        # Laeuft gerade ein Abgleich (bis 90 s), den lokalen Stand liefern statt danach womoeglich noch einen zu starten:
        # Zusammen laege das ueber Caddys 90 s, und das Handy bekaeme 502.
        if not self.sperre.locked():
            await self.hole()
        try:
            tage = max(1, min(int(request.query.get("tage", "60")), 4000))
        except ValueError:
            tage = 60
        ab = (date.today() - timedelta(days=tage)).isoformat()
        dateien = []
        if TAGEBUCH_ORDNER.exists():
            for datei in sorted(TAGEBUCH_ORDNER.glob("*.md")):
                treffer = re.match(r"(\d{4}-\d{2}-\d{2})", datei.name)
                # Dateien ohne Datum im Namen kommen immer mit; sie sind selten und sonst unauffindbar.
                if treffer and treffer.group(1) < ab:
                    continue
                dateien.append({"name": datei.name, "datum": treffer.group(1) if treffer else "",
                                "geaendert": int(datei.stat().st_mtime), "text": datei.read_text("utf-8", "replace")[:200_000]})
        return web.json_response({"dateien": dateien, "stand": int(self.zuletzt), "fehler": self.fehler},
                                 dumps=lambda daten: json.dumps(daten, ensure_ascii=False))


PLAETZE = ("haupt", "ersatz", "server", "power")
# Kennungen der Rechner, wie das Handy sie in „reihenfolge“ schickt (seit 19.11.2026), und ihr Platz im Relay. Der Power-PC
# (Franks grosser Windows-Rechner zu Hause) meldet sich mit X-Jarvis-Rang: power; der Laptop ohne Rang bleibt „haupt“.
KENNUNG_PLATZ = {"windows": "haupt", "mac": "ersatz", "power": "power", "server": "server"}
PLATZ_KENNUNG = {platz: kennung for kennung, platz in KENNUNG_PLATZ.items()}


def reihenfolge_lesen(wert) -> list:
    """„reihenfolge“ aus Auftrag oder Abfrage: Liste oder kommagetrennt aus mac, windows, power, server. Unbekanntes und
    Doppeltes faellt weg; leer = nicht gesetzt (dann gilt der alte Weg vorrang + server)."""
    if isinstance(wert, str):
        teile = wert.split(",")
    elif isinstance(wert, (list, tuple)):
        teile = [t for t in wert if isinstance(t, str)]
    else:
        return []
    reihe = []
    for teil in teile:
        kennung = teil.strip().lower()
        if kennung in KENNUNG_PLATZ and kennung not in reihe:
            reihe.append(kennung)
    return reihe


PC_FRISCH_S = 45      # so lange nach seiner letzten Abfrage gilt der PC als da
# Laufende Handy-Aufträge je Rechner (PcBruecke.fern): Nur Dialoge, die währenddessen aufgehen, gehen als Rückfrage aufs Handy
# (Franks Vorgabe vom 16.12.2026: sitzt er selbst am Rechner, keine Fernwartungs-Fehlalarme). Ohne neue Meldung gilt ein Auftrag
# FERN_AKTIV_S als laufend (lange Bauten und ein wartender Ja/Nein-Dialog melden sich minutenlang nicht), ein Auftrag ohne Hooks
# (Codex, Kimi: nur die Abholung, höchstens ein „melde“) FERN_OHNE_HOOK_S. Nach dem Zugende (FERN_ENDE, auch ein gescheiterter
# Start) noch FERN_NACHLAUF_S. Danach öffnen ihn ein Nachtrag, eine Rückfrage, das Weiterarbeiten nach einer Störung oder eine
# Meldung eines Hooks, der erst nach dem Zugende begann (die Sitzung wachte von selbst auf, etwa nach einer Hintergrundaufgabe);
# verspätete Schrittmeldungen des alten Zuges (post läuft async, hook_beginn davor) öffnen ihn nicht.
FERN_AKTIV_S = 20 * 60
FERN_OHNE_HOOK_S = 60 * 60
FERN_NACHLAUF_S = 120
FERN_ENDE = ("info", "fertig", "fehler", "stoerung", "anmeldung")
FERN_WIEDER = ("nachtrag", "frage", "weiter", "anmeldung_ok")
FERN_DATEI = ZUSTAND.with_name("fernauftraege.json")
RANG_SYSTEM = {"haupt": "windows", "power": "windows", "ersatz": "mac", "server": "server"}
PC_HAUPT_LUECKE_S = 3  # so kurz nach einer Abfrage einer Bruecke gilt sie noch als „holt gleich ab“
PC_WARTEN_S = 25      # eine Abfrage der Bruecke wartet hoechstens so lange auf einen Auftrag
PC_QUITTUNG_S = 45    # so lange wartet das Handy auf die Bestaetigung (die Bruecke braucht mitunter laenger, siehe unten)
# Die Bruecke braucht vor dem Start mitunter laenger (Anmeldepruefung bis 35 s, dann bis 30 s OpenLauncher; am 24.10.2026
# 51 s): Die Quittung eines schon abgeholten Auftrags nimmt der Relay danach noch so lange an und reicht sie dem Handy nach.
PC_NACHQUITTUNG_S = 150


FRAGE_HALTEN_S = 48 * 3600  # so lange bleibt eine Rueckfrage samt Ausgang abrufbar (fuer den Abgleich der App)
ANTWORT_WARTEN_S = 25     # eine Abfrage des Hooks wartet hoechstens so lange auf Franks Antwort
HOOK_FRISCH_S = 90        # so lange nach seiner letzten Abfrage gilt der Frage-Hook als wartend
FRAGEN = ZUSTAND.with_name("fragen.json")
# Ausgang einer Rueckfrage: Danach nimmt der Relay keine Antwort mehr an.
FRAGE_ZU = ("beantwortet", "am_pc", "beantwortet_am_pc", "erledigt", "freigegeben")

NACHTRAG_HALTEN_S = 7 * 86400   # so lange bleibt ein nicht zugestellter Nachtrag eingereiht
NACHTRAG_WARTEN_S = 25          # eine Abfrage des Hooks wartet hoechstens so lange auf einen Nachtrag
NACHTRAG_ZUSTELLEN_S = 8        # so lange wartet das Handy auf die Quittung, wenn die Sitzung gerade abfragt
WARTER_FRISCH_S = 40            # so lange nach seiner letzten Abfrage gilt der Warter einer Sitzung als da
NACHTRAEGE = ZUSTAND.with_name("nachtraege.json")
ENTFERNT = ZUSTAND.with_name("lokal-entfernt.json")
ENTFERNT_HALTEN_S = 30 * 86400  # so lange bleibt eine in Jarvis entfernte lokale Sitzung stumm


ANHANG_ORDNER = Path(os.environ.get("JARVIS_ANHAENGE", "/data/anhaenge"))
ANHANG_SHA = re.compile(r"^[0-9a-f]{64}$")
ANHANG_MAX = 300 * 1024 * 1024
ANHANG_HALTEN_S = 14 * 86400
ANHANG_GESAMT = 5 * 1024 * 1024 * 1024
# Das Handy nimmt je Nachricht bis zu 10 Dateien, zu jedem PDF kommen bis zu 20 Seitenbilder.
ANHANG_MAX_ZAHL = 250
ANHANG_GERAEUMT = 0.0


def anhang_liste(daten: dict) -> list:
    """Die Anhaenge eines Auftrags oder Nachtrags: nur Pruefsumme und Name, die Datei liegt unter /geraet/anhang/<sha>."""
    roh = daten.get("anhaenge")
    return [{"sha": a["sha"], "name": str(a.get("name", ""))[:200]} for a in (roh if isinstance(roh, list) else [])[:ANHANG_MAX_ZAHL]
            if isinstance(a, dict) and ANHANG_SHA.match(str(a.get("sha", "")))]


def anhang_zugriff(sha: str) -> str:
    """Der Schluessel fuer Cloud-Sitzungen (sie haben kein Token). Nur wer ihn vom Relay bekam, kann die Datei ohne Token laden: Die Pruefsumme allein genuegt nicht."""
    return hmac.new(TOKEN.encode("utf-8"), b"anhang:" + sha.encode("ascii"), hashlib.sha256).hexdigest()[:40]


async def strom_ablegen(request: web.Request, ziel: Path, sha: str, grenze: int) -> web.Response:
    """Stueckweise von der Leitung auf die Platte: Der Dienst hat nur 128 MB, und client_max_size gilt nur fuer read().
    Pruefen und Schreiben abseits des Event-Loops: Der bedient auch MCP und den Tunnel."""
    teil = ziel.parent / f".{uuid.uuid4().hex}.teil"
    pruefung = hashlib.sha256()
    groesse = 0
    schleife = asyncio.get_running_loop()
    try:
        def stueck_ablegen(f, stueck):
            pruefung.update(stueck)
            f.write(stueck)
        # Gesammelt bis 1 MB: Das Netz liefert oft viel kleinere Stuecke, und jeder Fadenwechsel kostet bei 0,5 CPU spuerbar.
        with open(teil, "wb") as f:
            puffer = bytearray()
            async for stueck in request.content.iter_any():
                groesse += len(stueck)
                if groesse > grenze:
                    return web.Response(status=413, text="Datei zu gross")
                puffer += stueck
                if len(puffer) >= 1024 * 1024:
                    await schleife.run_in_executor(None, stueck_ablegen, f, bytes(puffer))
                    puffer.clear()
            if puffer:
                await schleife.run_in_executor(None, stueck_ablegen, f, bytes(puffer))
            # Erst fest auf der Platte, dann unter dem endgueltigen Namen: Nach einem Stromausfall gilt sonst eine halbe Datei als vorhanden.
            f.flush()
            await schleife.run_in_executor(None, os.fsync, f.fileno())
        if pruefung.hexdigest() != sha:
            return web.Response(status=400, text="Pruefsumme passt nicht")
        os.replace(teil, ziel)
        return web.json_response({"ok": True, "groesse": groesse})
    finally:
        teil.unlink(missing_ok=True)


def anhaenge_raeumen() -> None:
    """Aelter als ANHANG_HALTEN_S weg; ueber ANHANG_GESAMT die aeltesten zuerst, damit /data nie volllaeuft (auch Ablage und Zustand liegen dort)."""
    grenze = time.time() - ANHANG_HALTEN_S
    bleiben = []
    for datei in ANHANG_ORDNER.iterdir():
        stand = datei.stat()
        if stand.st_mtime < grenze:
            datei.unlink(missing_ok=True)
        elif not datei.name.startswith("."):
            bleiben.append((stand.st_mtime, stand.st_size, datei))
    summe = sum(g for _, g, _ in bleiben)
    for _, groesse, datei in sorted(bleiben, key=lambda e: e[0]):
        if summe <= ANHANG_GESAMT:
            break
        datei.unlink(missing_ok=True)
        summe -= groesse


async def anhang_ablegen(request: web.Request) -> web.Response:
    """PUT /geraet/anhang/<sha> (Handy): Datei eines Programmierauftrags. Antwort mit dem Cloud-Schluessel."""
    global ANHANG_GERAEUMT
    if not darf_handy(request):
        return web.Response(status=404, text="Not found")
    sha = request.match_info["sha"]
    if not ANHANG_SHA.match(sha):
        return web.Response(status=400, text="Pruefsumme ungueltig")
    ANHANG_ORDNER.mkdir(parents=True, exist_ok=True)
    antwort = await strom_ablegen(request, ANHANG_ORDNER / sha, sha, ANHANG_MAX)
    if antwort.status != 200:
        return antwort
    if time.monotonic() - ANHANG_GERAEUMT > 600:
        ANHANG_GERAEUMT = time.monotonic()
        await asyncio.get_running_loop().run_in_executor(None, anhaenge_raeumen)
    log.info("Anhang abgelegt")
    return web.json_response({"ok": True, "zugriff": anhang_zugriff(sha)})


async def anhang_pruefen(request: web.Request) -> web.Response:
    """HEAD /geraet/anhang/<sha> (Handy): Liegt die Datei schon hier, spart das den Upload; die Haltefrist beginnt neu."""
    sha = request.match_info["sha"]
    if not darf_handy(request) or not ANHANG_SHA.match(sha) or not (ANHANG_ORDNER / sha).is_file():
        return web.Response(status=404)
    os.utime(ANHANG_ORDNER / sha)
    return web.Response(status=200, headers={"X-Anhang-Zugriff": anhang_zugriff(sha)})


async def anhang_holen(request: web.Request) -> web.StreamResponse:
    """GET /pc/anhang/<sha> (Bruecke, Hook) und GET /anhang/<sha>/<zugriff> (Cloud-Sitzung, siehe anhang_zugriff)."""
    sha = request.match_info["sha"]
    if not ANHANG_SHA.match(sha):
        return web.Response(status=404, text="Not found")
    zugriff = request.match_info.get("zugriff")
    if not (darf_pc(request) if zugriff is None else _gleich(zugriff, anhang_zugriff(sha))) or not (ANHANG_ORDNER / sha).is_file():
        return web.Response(status=404, text="Not found")
    return web.FileResponse(ANHANG_ORDNER / sha, headers={"Content-Type": "application/octet-stream"})


class PcBruecke:
    """Programmierauftraege vom Handy an Franks PC (siehe Kopf der Datei)."""

    def __init__(self, relay):
        self.relay = relay
        # frage_id -> {"zeit", "auftrag_id", "frage", "schritt", "status", "antwort", "antwort_id", "antwort_text", "abgefragt"}
        # (Zeiten in Sekunden seit 1970), dauerhaft in fragen.json: Ein Neustart des Relays verliert keine wartende Frage mehr.
        self.fragen = {}
        self.frage_da = {}    # frage_id -> asyncio.Event: Franks Antwort oder Freigabe kam
        self.zuletzt = 0.0
        self.rechner = ""
        # Zwei Bruecken: Die Windows-Bruecke fragt ohne Rang ab („haupt“), die Mac-Bruecke mit X-Jarvis-Rang: ersatz. Welche
        # zuerst drankommt, schickt das Handy mit jedem Auftrag („vorrang“: mac oder windows, Einstellung in Jarvis; Standard
        # seit 25.10.2026 der Mac). Der andere Rechner bekommt Opus-Auftraege nur, solange der Vorrangrechner nicht abfragt.
        # Sol 6.1 geht zuerst an den Windows-PC; seit 13.11.2026 springt der Mac ein, wenn seine Bruecke X-Jarvis-Sol: 1 meldet.
        # Die Rang-Namen bleiben fuer Bruecken und App.
        # Dritter Platz seit 31.10.2026: der Hostinger-Server (X-Jarvis-Rang: server, OpenLauncherServer/bruecke). Ein Auftrag kommt
        # nur zu ihm, wenn das Handy es mit „server“ erlaubt (zuletzt, mitte, zuerst, nur); aeltere Handys bekommen ihn also nie.
        self.plaetze = {rang: {"zuletzt": 0.0, "rechner": "", "abfragen": {}, "belegt": False} for rang in PLAETZE}
        # Wann sich auf einem Platz zuletzt eine Bruecke gemeldet hat, die modell=katalog kennt (X-Jarvis-Katalog: 1).
        self.katalog_zuletzt: dict[str, float] = {}
        # Wann sich auf einem Platz zuletzt eine Bruecke gemeldet hat, die Sol 6.1 selbst starten kann (X-Jarvis-Sol: 1, die
        # Mac-Bruecke ab 13.11.2026 ueber Codex CLI oder OpenCode). Dann springt sie fuer Sol ein, wenn der Windows-PC fehlt.
        self.sol_zuletzt: dict[str, float] = {}
        self.zugestellt_an = {}      # Auftrag-id -> Rechner, der ihn abgeholt hat
        self.abgeholt = {}           # Auftrag-id -> Auftrag, bis die Quittung da ist (zum Weitergeben, siehe quittung)
        # Wartende Auftraege, aelteste zuerst. Eine Liste statt Queue: Jede Bruecke nimmt den aeltesten, der ihr gehoert, und
        # laesst die anderen liegen (kein Herausnehmen und Zuruecklegen: das brachte die Reihenfolge durcheinander und konnte
        # einen Sol- und einen Opus-Auftrag endlos zwischen den Rechnern kreisen lassen).
        self.auftraege = []
        self.neuer_auftrag = asyncio.Event()
        self.quittungen = {}  # Auftrag-id -> Future mit der Quittung der Bruecke
        self.spaete = set()   # laufende Warter auf die spaete Quittung eines schon abgeholten Auftrags
        self.nachtraege = {}  # AUFTRAG-ID -> [{"nachtrag_id", "text", "zeit"}], aelteste zuerst
        self.erledigt = {}    # nachtrag_id -> Zeit der Zustellung (Schutz gegen doppelte Zustellung)
        self.kontakt = {}     # AUFTRAG-ID -> monotonic der letzten Meldung der Sitzung (Schritt, Puls): Zeichen, dass sie arbeitet
        self.kontakt_rechner = {}  # AUFTRAG-ID -> Rechner aus der letzten Hook-Meldung (Jarvis prueft damit, ob genau dieser erreichbar ist)
        self.warter = {}      # AUFTRAG-ID -> monotonic der letzten Nachtrags-Abfrage des Warters
        self.neu_da = {}      # AUFTRAG-ID -> asyncio.Event: ein Nachtrag kam dazu
        self.bruecke_anmeldung = {}  # Rechner -> {"stand": lokal|abgemeldet|unbekannt, "geprueft": Sekunden seit 1970 (0 = nie)}
        # Rechner -> {"stand": abgelaufen|bestaetigt, "zeit": Sekunden seit 1970, "auftrag_id"}: was die Sitzungen zuletzt bewiesen
        self.sitzung_anmeldung = {}
        self.zugestellt = {}  # nachtrag_id -> asyncio.Event: der Hook hat quittiert
        self.entfernt = {}    # AUFTRAG-ID einer lokalen Sitzung -> Zeit, zu der Frank sie in Jarvis entfernt hat
        # AUFTRAG-ID eines Handy-Auftrags -> {"rechner", "system", "kontakt", "ruht"} (Sekunden seit 1970, ruht = Zugende oder 0):
        # daran erkennt RechnerDialoge, ob ein Dialog zu einem Auftrag von Handy oder Tablet gehören kann (fern_aktiv).
        self.fern = {}
        self._fern_gesichert = 0.0
        try:
            self.fern = {k: v for k, v in json.loads(FERN_DATEI.read_text("utf-8")).items()
                         if isinstance(v, dict) and isinstance(v.get("kontakt"), (int, float))}
        except Exception:
            pass
        self._lade_nachtraege()
        self._lade_fragen()
        try:
            self.entfernt = {k: v for k, v in json.loads(ENTFERNT.read_text("utf-8")).items() if isinstance(v, (int, float))}
        except Exception:
            pass

    # ---------------------------------------------------------------- Laufende Handy-Aufträge je Rechner

    def _fern_merken(self, auftrag_id: str, rechner: str = "", system: str = "", stand: str = "", beginn: int = 0,
                     abholung: bool = False) -> None:
        """Abholung durch eine Brücke (abholung), Meldung einer Auftragssitzung (stand, beginn = hook_beginn) oder Ausgang der
        Quittung. Lokale Sitzungen kommen hier nie an."""
        auftrag_id = auftrag_id.strip().upper()
        if not auftrag_id:
            return
        jetzt = time.time()
        e = self.fern.get(auftrag_id)
        vorher = None if e is None else {k: v for k, v in e.items() if k != "kontakt"}
        if e is None:
            # Unbekannt und kein Neubeginn (älter als ein Tag): ruhend anlegen. Sonst öffnete ein „laeuft“ aus einem Terminal,
            # das seit Tagen offen steht, 20 Minuten lang jeden Dialog, den Frank am Rechner selbst öffnet.
            ruht = 0.0 if abholung or stand in FERN_WIEDER else jetzt - FERN_NACHLAUF_S
            e = self.fern[auftrag_id] = {"rechner": "", "system": "", "kontakt": jetzt, "ruht": ruht, "ruht_beginn": beginn,
                                         "hook": not abholung, "beginn": jetzt}
        elif abholung:
            e["ruht"], e["kontakt"] = 0.0, jetzt
        elif stand in FERN_ENDE:
            e["ruht"], e["ruht_beginn"], e["kontakt"] = jetzt, beginn, jetzt
        elif not e["ruht"] or stand in FERN_WIEDER or (beginn and beginn > int(e.get("ruht_beginn") or 0)):
            e["ruht"], e["kontakt"] = 0.0, jetzt
        # Der Name der Brücke gilt (wie der des Dialogwächters); der Hook kann über JARVIS_RECHNER einen anderen tragen.
        if rechner and (abholung or not e["rechner"]):
            e["rechner"] = rechner[:60]
        if system:
            e["system"] = system
        if stand and not abholung:
            e["hook"] = True
        if vorher != {k: v for k, v in e.items() if k != "kontakt"} or jetzt - self._fern_gesichert > 60:
            self.fern = {k: v for k, v in self.fern.items() if jetzt - v["kontakt"] < 86400}
            self._fern_sichern()

    def _fern_sichern(self) -> None:
        """Übersteht einen Neustart des Relays: Sonst blieb ein Dialog, der gleich danach aufging, für immer still."""
        self._fern_gesichert = time.time()
        try:
            zwischen = FERN_DATEI.with_suffix(".neu")
            zwischen.write_text(json.dumps(self.fern, ensure_ascii=False), "utf-8")
            os.replace(zwischen, FERN_DATEI)
        except Exception as fehler:
            log.warning("fernauftraege.json nicht geschrieben: %s", fehler)

    @staticmethod
    def _gleicher_rechner(a: str, b: str) -> bool:
        """Windows: Die Brücke meldet COMPUTERNAME (NetBIOS, höchstens 15 Zeichen, groß), der Wächter den Hostnamen."""
        a, b = a.strip().casefold(), b.strip().casefold()
        if not a or not b:
            return False
        kurz, lang = sorted((a, b), key=len)
        return a == b or (len(kurz) == 15 and lang.startswith(kurz))

    def fern_aktiv(self, name: str, system: str, seit: float | None = None) -> bool:
        """Läuft gerade ein Auftrag von Handy oder Tablet auf diesem Rechner? Zugeordnet nach dem Rechnernamen (Brücke und
        Dialogwächter: ComputerName am Mac, COMPUTERNAME bzw. Hostname am Windows-PC); nach dem Platz der Brücke nur, wenn ein
        Name fehlt (mehrere Windows-PCs teilen sich das System). seit: Der Auftrag muss da schon begonnen haben (der Dialogwächter
        meldet erst, wenn niemand am Rechner sitzt; ein inzwischen gestarteter Auftrag hat mit dem Dialog nichts zu tun)."""
        jetzt = time.time()
        for e in self.fern.values():
            if seit is not None and float(e.get("beginn") or 0) > seit:
                continue
            if e["ruht"]:
                aktiv = jetzt - e["ruht"] < FERN_NACHLAUF_S
            else:
                aktiv = jetzt - e["kontakt"] < (FERN_AKTIV_S if e.get("hook") else FERN_OHNE_HOOK_S)
            if not aktiv:
                continue
            if name.strip() and e["rechner"]:
                if self._gleicher_rechner(name, e["rechner"]):
                    return True
            elif system and e["system"] == system:
                return True
        return False

    # ---------------------------------------------------------------- Lokale Sitzungen

    def _ist_entfernt(self, auftrag_id: str) -> bool:
        return time.time() - self.entfernt.get(auftrag_id, -1e12) < ENTFERNT_HALTEN_S

    async def lokal_entfernen(self, request: web.Request) -> web.Response:
        """POST /geraet/lokal-entfernen (Handy): {"auftrag_id"}. Nur Jarvis vergisst die Sitzung, am Rechner laeuft sie weiter."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            auftrag_id = str((await request.json())["auftrag_id"]).strip().upper()
            assert auftrag_id
        except Exception:
            return web.Response(status=400, text="auftrag_id fehlt")
        jetzt = time.time()
        self.entfernt[auftrag_id] = jetzt
        self.entfernt = {k: v for k, v in self.entfernt.items() if jetzt - v < ENTFERNT_HALTEN_S}
        # Offene Nachtraege dieser Sitzung kommen nie mehr an: weg damit; ein wartender Warter erfaehrt es sofort (410).
        if self.nachtraege.pop(auftrag_id, None) is not None:
            self._sichere_nachtraege()
        self._ereignis(auftrag_id).set()
        # Eine offene Rueckfrage dieser Sitzung beantwortet in Jarvis niemand mehr: an den Rechner freigeben, ihr Dialog erscheint dort.
        for frage_id, eintrag in self.fragen.items():
            if eintrag.get("auftrag_id") == auftrag_id and eintrag.get("status") == "offen":
                eintrag["status"] = "freigegeben"
                self._da(frage_id).set()
        self._sichere_fragen()
        try:
            ENTFERNT.parent.mkdir(parents=True, exist_ok=True)
            ENTFERNT.write_text(json.dumps(self.entfernt), "utf-8")
        except Exception as fehler:
            log.warning("Entfernte Sitzungen nicht gesichert: %s", fehler)
        log.info("Lokale Sitzung %s in Jarvis entfernt", auftrag_id)
        return web.json_response({"entfernt": True})

    # ---------------------------------------------------------------- Rueckfragen

    def _lade_fragen(self) -> None:
        try:
            daten = json.loads(FRAGEN.read_text("utf-8"))
            self.fragen = {k: v for k, v in daten.items() if isinstance(v, dict) and isinstance(v.get("zeit"), (int, float))}
        except Exception:
            pass
        # Nach einem Neustart: Ein wartender Hook fragt gleich wieder ab. Bis dahin nicht als verwaist gelten (abgefragt
        # steht nur im Speicher aktuell, in der Datei ist es alt).
        jetzt = time.time()
        for eintrag in self.fragen.values():
            if eintrag.get("status") in ("offen", "angenommen"):
                eintrag["abgefragt"] = jetzt

    def _sichere_fragen(self) -> None:
        grenze = time.time() - FRAGE_HALTEN_S
        self.fragen = dict(sorted(((k, v) for k, v in self.fragen.items() if v.get("zeit", 0) >= grenze), key=lambda e: e[1]["zeit"])[-100:])
        for frage_id in [k for k in self.frage_da if k not in self.fragen]:
            self.frage_da.pop(frage_id, None)
        inhalt = json.dumps(self.fragen, ensure_ascii=False)

        def schreiben():
            try:
                FRAGEN.parent.mkdir(parents=True, exist_ok=True)
                teil = FRAGEN.with_name(FRAGEN.name + ".tmp")
                teil.write_text(inhalt, "utf-8")
                os.replace(teil, FRAGEN)
            except Exception as fehler:
                log.warning("Rueckfragen nicht gesichert: %s", fehler)
        # Abseits der Ereignisschleife: Das Schreiben haelt sonst jede andere Anfrage auf.
        try:
            asyncio.get_running_loop().run_in_executor(None, schreiben)
        except RuntimeError:
            schreiben()

    def _da(self, frage_id: str) -> asyncio.Event:
        return self.frage_da.setdefault(frage_id, asyncio.Event())

    def _wartet_hook(self, eintrag: dict) -> bool:
        # Freie Rueckfrage einer lokalen Sitzung: Niemand fragt die Antwort ab, sie geht als Nachtrag an den Warter.
        if (eintrag.get("frage") or {}).get("als_nachtrag"):
            return self._wartet(str(eintrag.get("auftrag_id", "")))
        return time.time() - eintrag.get("abgefragt", eintrag.get("zeit", 0)) < HOOK_FRISCH_S

    def _frage_merken(self, auftrag_id: str, stand: str, schritt: str, frage: dict) -> None:
        """Neue Rueckfrage (stand frage) oder ihr Ausgang (stand frage_status) vom Hook."""
        frage_id = frage["frage_id"]
        jetzt = time.time()
        if stand == "frage_status":
            eintrag = self.fragen.get(frage_id)
            if eintrag is None:
                return
            status = str(frage.get("status", ""))
            if status in FRAGE_ZU:
                eintrag["status"] = status
                if frage.get("antwort"):
                    eintrag["antwort_text"] = str(frage["antwort"])[:2000]
                if frage.get("grund"):
                    eintrag["grund"] = str(frage["grund"])[:40]
                eintrag["ausgang"] = jetzt
        elif frage_id not in self.fragen:
            # Der Hook wiederholt eine Meldung, wenn die Antwort ausblieb: dieselbe frage_id nie zweimal anlegen.
            nutzlast = {k: v for k, v in frage.items() if k in ("frage_id", "fragen", "frei", "bis", "tool_use_id", "als_nachtrag")}
            self.fragen[frage_id] = {"zeit": jetzt, "abgefragt": jetzt, "auftrag_id": auftrag_id, "frage": nutzlast, "schritt": schritt[:2000],
                                     "status": "offen", "antwort": None, "antwort_id": "", "antwort_text": ""}
        self._sichere_fragen()

    def _frage_fuer_handy(self, frage_id: str, e: dict) -> dict:
        offen = e.get("status") == "offen"
        aus = {"frage_id": frage_id, "auftrag_id": e.get("auftrag_id", ""), "zeit": int(e.get("zeit", 0)), "status": e.get("status", "offen"),
               "wartet": e.get("status") in ("offen", "angenommen") and self._wartet_hook(e),
               "antwort_text": e.get("antwort_text", ""), "grund": e.get("grund", "")}
        # Den Inhalt braucht die App nur, um eine verlorene offene Frage nachzutragen.
        if offen:
            aus.update({"frage": e.get("frage") or {}, "schritt": e.get("schritt", "")})
        return aus

    async def fragen_liste(self, request: web.Request) -> web.Response:
        """GET /geraet/fragen (Handy): alle Rueckfragen der letzten 48 Stunden mit Stand. Die App gleicht damit ab, falls eine
        Meldung ueber die WebSocket verloren ging (halb tote Verbindung, Handy im Ruhezustand)."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        grenze = time.time() - 24 * 3600
        return web.json_response({"fragen": [self._frage_fuer_handy(k, v) for k, v in self.fragen.items() if v.get("zeit", 0) >= grenze]})

    # ---------------------------------------------------------------- Nachtraege

    def _lade_nachtraege(self) -> None:
        try:
            daten = json.loads(NACHTRAEGE.read_text("utf-8"))
            self.nachtraege = {k: v for k, v in (daten.get("offen") or {}).items() if isinstance(v, list)}
            self.erledigt = dict(daten.get("erledigt") or {})
        except FileNotFoundError:
            pass
        except Exception as fehler:
            # Nicht still und nicht überschreiben: Die unlesbare Datei bleibt zur Rettung als .kaputt liegen.
            try:
                os.replace(NACHTRAEGE, NACHTRAEGE.with_name(NACHTRAEGE.name + f".kaputt-{int(time.time())}"))
            except Exception:
                pass
            log.warning("Nachtraege nicht lesbar (%s): beiseitegelegt, Warteschlange startet leer", fehler)

    def _sichere_nachtraege(self) -> None:
        grenze = time.time() - NACHTRAG_HALTEN_S
        self.nachtraege = {k: [n for n in v if n.get("zeit", 0) >= grenze] for k, v in self.nachtraege.items()}
        self.nachtraege = {k: v for k, v in self.nachtraege.items() if v}
        # Doppelschutz nach Zeit, nicht nach Anzahl: Jarvis fragt angenommene Nachträge bis zu sieben Tage nach; fiele eine Nummer
        # vorher heraus, reihte eine Nachfrage sie erneut ein. Die Obergrenze fängt nur einen Ausreißer ab.
        frist = time.time() - NACHTRAG_HALTEN_S - 86400
        self.erledigt = dict(sorted(((k, v) for k, v in self.erledigt.items() if v >= frist), key=lambda e: e[1])[-20_000:])
        try:
            NACHTRAEGE.parent.mkdir(parents=True, exist_ok=True)
            # Atomar: Ein Neustart mitten im Schreiben ließ sonst eine halbe Datei zurück (Warteschlange und Doppelschutz weg).
            teil = NACHTRAEGE.with_name(NACHTRAEGE.name + ".tmp")
            teil.write_text(json.dumps({"offen": self.nachtraege, "erledigt": self.erledigt}, ensure_ascii=False), "utf-8")
            os.replace(teil, NACHTRAEGE)
        except Exception as fehler:
            log.warning("Nachtraege nicht gesichert: %s", fehler)

    def _ereignis(self, auftrag_id: str) -> asyncio.Event:
        return self.neu_da.setdefault(auftrag_id, asyncio.Event())

    def _wartet(self, auftrag_id: str) -> bool:
        return time.monotonic() - self.warter.get(auftrag_id, -1e9) < WARTER_FRISCH_S

    def _quittiert(self, auftrag_id: str, ids: list) -> None:
        """Der Hook hat diese Nachtraege an seine Sitzung gegeben: aus der Warteschlange, nie wieder ausliefern."""
        ids = {str(i) for i in ids}
        jetzt = time.time()
        for i in ids:
            self.erledigt[i] = jetzt
            ereignis = self.zugestellt.get(i)
            if ereignis is not None:
                ereignis.set()
        self.nachtraege[auftrag_id] = [n for n in self.nachtraege.get(auftrag_id, []) if n.get("nachtrag_id") not in ids]
        self._sichere_nachtraege()

    async def nachtrag_geben(self, request: web.Request) -> web.Response:
        """POST /geraet/nachtrag (Handy): {"auftrag_id", "nachtrag_id", "text"}. Antwort: angenommen, zugestellt, wartet, kontakt_vor_s, pc."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = await request.json()
            auftrag_id = str(daten["auftrag_id"]).strip().upper()
            nachtrag_id = str(daten["nachtrag_id"]).strip()
            text = str(daten["text"]).strip()
            assert auftrag_id and nachtrag_id and text
        except Exception:
            return web.Response(status=400, text="Nachtrag unlesbar")
        liste = self.nachtraege.setdefault(auftrag_id, [])
        if nachtrag_id not in self.erledigt and not any(n.get("nachtrag_id") == nachtrag_id for n in liste):
            liste.append({"nachtrag_id": nachtrag_id, "text": text[:20_000], "anhaenge": anhang_liste(daten), "zeit": time.time()})
            self._sichere_nachtraege()
            log.info("Nachtrag fuer %s eingereiht", auftrag_id)
        self._ereignis(auftrag_id).set()
        # Wartet die Sitzung gerade, holt ihr Hook den Nachtrag sofort: kurz auf die Quittung warten, damit Jarvis
        # „zugestellt“ statt nur „angenommen“ sagen kann.
        if nachtrag_id not in self.erledigt and self._wartet(auftrag_id):
            ereignis = self.zugestellt.setdefault(nachtrag_id, asyncio.Event())
            try:
                await asyncio.wait_for(ereignis.wait(), NACHTRAG_ZUSTELLEN_S)
            except asyncio.TimeoutError:
                pass
            finally:
                self.zugestellt.pop(nachtrag_id, None)
        jetzt = time.monotonic()
        kontakt, warter = self.kontakt.get(auftrag_id), self.warter.get(auftrag_id)
        # kontakt = letzte Arbeit (Meldung, Puls), warter = letzte Nachtrags-Abfrage im Leerlauf. Fragte der Warter nach der
        # letzten Arbeit noch ab und tut es jetzt nicht mehr, ist die Sitzung weg; Jarvis unterscheidet das an beiden Zeiten.
        return web.json_response({"angenommen": True, "zugestellt": nachtrag_id in self.erledigt, "wartet": self._wartet(auftrag_id),
                                  "kontakt_vor_s": int(jetzt - kontakt) if kontakt else None,
                                  "warter_vor_s": int(jetzt - warter) if warter else None,
                                  # Auch der Server hält Sitzungen: Fragt seine Brücke ab, ist „der PC ist aus“ die falsche Diagnose.
                                  "pc": self.da() or any(jetzt - self.plaetze[r]["zuletzt"] < PC_FRISCH_S for r in ("server", "power"))})

    async def nachtrag_abholen(self, request: web.Request) -> web.Response:
        """GET /pc/nachtrag?auftrag_id=…&warten=… (Hook): 200 {"nachtraege": [...]}, 204 = keiner. Entfernt nichts (erst die Quittung)."""
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        auftrag_id = request.query.get("auftrag_id", "").strip().upper()
        if not auftrag_id:
            return web.Response(status=400, text="auftrag_id fehlt")
        if self._ist_entfernt(auftrag_id):
            return web.Response(status=410, text="In Jarvis entfernt")
        try:
            warten = max(0, min(int(request.query.get("warten", "0")), NACHTRAG_WARTEN_S))
        except ValueError:
            warten = 0
        if warten:
            self.warter[auftrag_id] = time.monotonic()
        if not self.nachtraege.get(auftrag_id) and warten:
            ereignis = self._ereignis(auftrag_id)
            ereignis.clear()
            try:
                await asyncio.wait_for(ereignis.wait(), warten)
            except asyncio.TimeoutError:
                pass
            self.warter[auftrag_id] = time.monotonic()
        offen = self.nachtraege.get(auftrag_id) or []
        if not offen:
            return web.Response(status=204)
        if warten:
            # Der Warter uebergibt jetzt und endet: Er wartet nicht mehr, bis er (falls nur schon Uebergebenes kam) neu abfragt.
            self.warter.pop(auftrag_id, None)
        return web.json_response({"nachtraege": offen}, dumps=lambda d: json.dumps(d, ensure_ascii=False))

    def da(self) -> bool:
        return time.monotonic() - self.zuletzt < PC_FRISCH_S

    def _nimmt(self, rang: str) -> bool:
        """
        Der Rechner auf diesem Platz holt einen Auftrag gleich selbst: Er wartet gerade mit einer lebenden Abfrage,
        oder seine letzte Abfrage endete eben erst (die naechste folgt sofort). Nicht die 45 s von PC_FRISCH_S: Solange wartete
        das Handy schon auf die Quittung, der andere Rechner griffe erst zu, wenn das Handy auf die Cloud ausweicht (zwei Sitzungen).
        """
        platz = self.plaetze[rang]
        if platz["belegt"]:
            return False
        if any(a.transport is not None and not a.transport.is_closing() for a in platz["abfragen"].values()):
            return True
        return time.monotonic() - platz["zuletzt"] < PC_HAUPT_LUECKE_S

    def _anmeldung_merken(self, rechner: str, request: web.Request) -> None:
        stand = request.headers.get("X-Jarvis-Anmeldung", "").strip().lower()
        try:
            geprueft = int(request.headers.get("X-Jarvis-Anmeldung-Zeit", "0"))
        except ValueError:
            geprueft = 0
        # Eine aeltere Bruecke ohne Kopfzeile: unbekannt, nie „angemeldet“ (erreichbar heisst nicht angemeldet).
        self.bruecke_anmeldung[rechner] = {"stand": stand if stand in ("lokal", "abgemeldet") else "unbekannt",
                                           "geprueft": geprueft if stand else 0}

    def _rechner_da(self, rang: str) -> bool:
        platz = self.plaetze[rang]
        return time.monotonic() - platz["zuletzt"] < PC_FRISCH_S and not platz["belegt"]

    def _reihenfolge(self, auftrag: dict) -> list:
        """Welche Plaetze diesen Auftrag nehmen duerfen, der erste zuerst."""
        modell = auftrag.get("modell")
        # Sol 6.1 (Codex CLI) kann am Schreibtisch nur der Windows-PC. Ein frei gewaehltes Modell aus dem OpenLauncher-Angebot
        # (Effort, Profil, Modus, CLI) nimmt nur eine Bruecke, die es kennt: Eine aeltere startete sonst still Opus.
        # Opus und frei gewaehlte Modelle gehoeren dem Vorrangrechner, der andere springt ein.
        reihe = ["haupt", "ersatz"] if auftrag.get("vorrang") == "windows" else ["ersatz", "haupt"]
        gewaehlt = reihenfolge_lesen(auftrag.get("reihenfolge"))
        if gewaehlt:
            # Seit 19.11.2026: Franks freie Reihenfolge (ein einziger Eintrag = nur dieser Rechner). Sol 6.1 nimmt der Laptop
            # immer (er sendet keinen Sol-Kopf), Mac und Power-PC nur mit X-Jarvis-Sol: 1; ein Katalogmodell nur eine Bruecke, die
            # es kennt. Der Server wie bisher ohne diese Pruefung (seine Bruecke gibt ab, was sie nicht kann).
            jetzt = time.monotonic()
            plaetze = [KENNUNG_PLATZ[k] for k in gewaehlt]
            if modell == "sol":
                faehig = [r for r in plaetze if r in ("haupt", "server") or jetzt - self.sol_zuletzt.get(r, -PC_FRISCH_S) < PC_FRISCH_S]
                # Wie bisher zuerst der Laptop (sofern Frank ihn nicht ausgeschlossen hat), danach die weiteren Sol-faehigen in
                # Franks Reihenfolge. Ein Einzelziel bleibt nur dieses Ziel.
                if "haupt" in faehig:
                    faehig = ["haupt"] + [r for r in faehig if r != "haupt"]
                return faehig
            if modell == "katalog":
                return [r for r in plaetze if r == "server" or jetzt - self.katalog_zuletzt.get(r, -PC_FRISCH_S) < PC_FRISCH_S]
            return plaetze
        if modell == "sol":
            # Der Windows-PC zuerst (wie bisher), der Mac springt ein, wenn seine Bruecke Sol kann (X-Jarvis-Sol: 1).
            rechner = ["haupt"] + [r for r in ("ersatz",) if time.monotonic() - self.sol_zuletzt.get(r, -PC_FRISCH_S) < PC_FRISCH_S]
        elif modell == "katalog":
            rechner = [r for r in reihe if time.monotonic() - self.katalog_zuletzt.get(r, -PC_FRISCH_S) < PC_FRISCH_S]
        else:
            rechner = reihe
        regel = auftrag.get("server")
        if regel == "nur":
            return ["server"]
        if regel == "zuerst":
            return ["server"] + rechner
        if regel == "mitte":
            # Franks Reihenfolge: Vorrangrechner, Server, anderer Rechner; davon nur, wer dieses Modell kann.
            voll = ["haupt", "server", "ersatz"] if auftrag.get("vorrang") == "windows" or modell == "sol" else ["ersatz", "server", "haupt"]
            return [r for r in voll if r == "server" or r in rechner]
        if regel == "zuletzt":
            return rechner + ["server"]
        return rechner

    def _naechster(self, auftrag: dict) -> str:
        """Der Platz, der den Auftrag jetzt bekaeme: der erste, der gleich abholt, sonst der erste, der ueberhaupt da ist."""
        reihe = [r for r in self._reihenfolge(auftrag) if self._rechner_da(r)]
        return next((r for r in reihe if self._nimmt(r)), reihe[0] if reihe else "")

    def _darf(self, rang: str, auftrag: dict) -> bool:
        # Ein Platz nimmt den Auftrag nur, solange keiner vor ihm gleich selbst abholt.
        reihe = self._reihenfolge(auftrag)
        if rang not in reihe or self.plaetze[rang]["belegt"]:
            return False
        return not any(self._nimmt(r) for r in reihe[:reihe.index(rang)])

    def _auftrag_fuer(self, rang: str, kann_katalog: bool, kann_sol: bool = False) -> dict | None:
        """Der aelteste Auftrag, den diese Bruecke holen darf; verwaiste (das Handy wartet nicht mehr) fallen dabei weg."""
        for auftrag in list(self.auftraege):
            # Ein Auftrag, auf dessen Quittung das Handy nicht mehr wartet, darf nie mehr starten (sonst doppelt mit der Cloud).
            wartend = self.quittungen.get(auftrag["id"])
            if wartend is None or wartend.done():
                self.auftraege.remove(auftrag)
            elif self._darf(rang, auftrag) and (kann_katalog or auftrag.get("modell") != "katalog") \
                    and (rang not in ("ersatz", "power") or kann_sol or auftrag.get("modell") != "sol"):
                return auftrag
        return None

    def _melde_dich(self, rang: str, rechner: str, request: web.Request | None = None) -> None:
        if request is not None:
            self._anmeldung_merken(rechner, request)
        jetzt = time.monotonic()
        # „da“ meint Franks Schreibtisch-Rechner: Der immer laufende Server haelt ein aelteres Handy sonst von der Cloud ab.
        # Auch der Power-PC nicht: Ein aelteres Handy ohne reihenfolge meldete sonst „PC da“, obwohl es ihn nie waehlen kann.
        if rang not in ("server", "power"):
            self.zuletzt = jetzt
        self.plaetze[rang].update(zuletzt=jetzt, rechner=rechner)

    async def abholen(self, request: web.Request) -> web.Response:
        """GET /pc/auftrag (Bruecke): wartet bis zu PC_WARTEN_S auf einen Auftrag, sonst 204."""
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        rang = request.headers.get("X-Jarvis-Rang", "").strip().lower()
        # Ohne Rang (der Laptop, aeltere Bruecken) bleibt es „haupt“; der Power-PC kommt mit X-Jarvis-Rang: power.
        # Ein unbekannter Rang (Tippfehler, neuere Bruecke) teilt nie still den Platz des Laptops: klare Absage, die die Bruecke protokolliert.
        if not rang:
            rang = "haupt"
        elif rang not in PLAETZE:
            log.warning("Bruecke mit unbekanntem Rang abgelehnt: %s", rang[:40])
            return web.Response(status=400, text=f"Unbekannter X-Jarvis-Rang: {rang[:40]} (erlaubt: {', '.join(PLAETZE)}; ohne Rang = haupt)")
        if time.monotonic() - self.plaetze[rang]["zuletzt"] >= PC_FRISCH_S:
            log.info("Bruecke verbunden: %s", rang)
        rechner = request.headers.get("X-Jarvis-Rechner", "PC")[:60]
        # Nur eine Bruecke, die modell=katalog kennt, bekommt solche Auftraege (eine aeltere startete still Opus). Das gilt je
        # Abfrage: Zwei Rechner koennen denselben Platz teilen (zwei Windows-PCs), und nur der faehige darf ihn holen.
        kann_katalog = request.headers.get("X-Jarvis-Katalog") == "1"
        if kann_katalog:
            self.katalog_zuletzt[rang] = time.monotonic()
        kann_sol = request.headers.get("X-Jarvis-Sol") == "1"
        if kann_sol:
            self.sol_zuletzt[rang] = time.monotonic()
        # Voll ausgelastet: fragt weiter ab (bleibt sichtbar), bekommt aber nichts; der Auftrag geht an den naechsten.
        self.plaetze[rang]["belegt"] = request.headers.get("X-Jarvis-Belegt") == "1"
        self._melde_dich(rang, rechner, request)
        abfragen = self.plaetze[rang]["abfragen"]
        abfragen[id(request)] = request
        try:
            return await self._warte_auf_auftrag(request, rang, rechner, kann_katalog, kann_sol)
        finally:
            abfragen.pop(id(request), None)

    async def faehigkeiten(self, request: web.Request) -> web.Response:
        """GET /pc/faehigkeiten: Die Server-Bruecke fragt ohne diese Antwort nichts ab. Ein aelterer Relay fuehrte sie als Windows-PC."""
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        return web.json_response({"raenge": list(PLAETZE), "reihenfolge": True, "kennungen": list(KENNUNG_PLATZ)})

    async def _warte_auf_auftrag(self, request: web.Request, rang: str, rechner: str, kann_katalog: bool,
                                 kann_sol: bool = False) -> web.Response:
        frist = asyncio.get_running_loop().time() + PC_WARTEN_S
        while True:
            rest = frist - asyncio.get_running_loop().time()
            if rest <= 0:
                self._melde_dich(rang, rechner)
                return web.Response(status=204)
            auftrag = self._auftrag_fuer(rang, kann_katalog, kann_sol)
            if auftrag is None:
                # In kurzen Stuecken warten: So merkt der zweite Rechner binnen Sekunden, wenn der erste wegfaellt.
                self.neuer_auftrag.clear()
                try:
                    await asyncio.wait_for(self.neuer_auftrag.wait(), min(rest, 1))
                except asyncio.TimeoutError:
                    pass
                continue
            self._melde_dich(rang, rechner)
            # Ist die Abfrage der Bruecke inzwischen abgerissen (Ruhezustand, Netzwechsel), ginge der Auftrag ins Leere:
            # liegen lassen, die naechste Abfrage holt ihn.
            if request.transport is None or request.transport.is_closing():
                return web.Response(status=204)
            self.auftraege.remove(auftrag)
            self.rechner = rechner
            self.zugestellt_an[auftrag["id"]] = rechner
            self.abgeholt[auftrag["id"]] = auftrag
            self._fern_merken(str(auftrag.get("nummer") or ""), rechner, RANG_SYSTEM.get(rang, ""), abholung=True)
            return web.json_response(auftrag)

    async def quittung(self, request: web.Request) -> web.Response:
        """POST /pc/quittung (Bruecke): {"id", "ok", "text"}."""
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = await request.json()
            wartend = self.quittungen.get(daten["id"])
        except Exception:
            return web.Response(status=400, text="Quittung unlesbar")
        # „weiter“ (Server-Bruecke): sicher nicht gestartet. Der Auftrag geht an den naechsten Rechner, solange einer da ist; so
        # springt das Handy nicht ueber den Mac hinweg in die Cloud. Sonst kommt die Absage wie jede andere ans Handy.
        abgeholt = self.abgeholt.get(daten["id"])
        # „Nur der Server“ ist Franks ausdrueckliche Wahl: nie auf einen Schreibtisch-Rechner ausweichen, die Absage geht ans Handy.
        # Das Einzelziel „reihenfolge: server“ ist ebenso Franks ausdrueckliche Wahl; sonst faellt der Server aus der Reihenfolge.
        nur_server = abgeholt is not None and (abgeholt.get("server") == "nur" or reihenfolge_lesen(abgeholt.get("reihenfolge")) == ["server"])
        if daten.get("weiter") and abgeholt is not None and not nur_server and wartend is not None and not wartend.done():
            abgeholt["server"] = ""
            if abgeholt.get("reihenfolge"):
                abgeholt["reihenfolge"] = [k for k in reihenfolge_lesen(abgeholt["reihenfolge"]) if k != "server"]
            if self._naechster(abgeholt):
                self.abgeholt.pop(daten["id"], None)
                self.zugestellt_an.pop(daten["id"], None)
                log.info("Server gibt den Auftrag weiter: %s", str(daten.get("text", ""))[:120])
                self.auftraege.insert(0, abgeholt)
                self.neuer_auftrag.set()
                return web.json_response({"angenommen": True, "weitergegeben": True})
        if wartend is not None and not wartend.done():
            wartend.set_result(daten)
        # Nicht gestartet: Der Auftrag läuft nicht, Dialoge am Rechner (etwa Franks /login) gehören nicht zu ihm.
        if abgeholt is not None and (not daten.get("ok") or daten.get("anmeldung_fehlt")):
            self._fern_merken(str(abgeholt.get("nummer") or ""), stand="fehler")
        # Die Quittung kommt nach der frischen Pruefung vor dem Start: nur den Anmeldestand merken (die Erreichbarkeit
        # zaehlt allein ueber die Abfragen, sonst gaelte der Hauptrechner kurz als „holt gleich ab“).
        rechner = request.headers.get("X-Jarvis-Rechner", "")[:60]
        if rechner and request.headers.get("X-Jarvis-Anmeldung"):
            self._anmeldung_merken(rechner, request)
        return web.json_response({"angenommen": wartend is not None})

    async def auftrag(self, request: web.Request) -> web.Response:
        """POST /geraet/pc-auftrag (Handy): {"app", "auftrag", "review", "modell"?, "cli"?, bei modell=katalog auch "slug", "anbieter",
        "name", "effort", "profil", "modus"}. 409 = kein PC da, 504 = keine Quittung."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = await request.json()
            assert isinstance(daten.get("app"), str) and isinstance(daten.get("auftrag"), str) and daten["auftrag"].strip()
        except Exception:
            return web.Response(status=400, text="Auftrag unlesbar")
        # Kein Rechner da, der diesen Auftrag nehmen darf (fuer Sol etwa nur der Windows-PC): 409, das Handy nimmt das naechste Ziel.
        if not self._naechster(daten):
            return web.json_response({"pc": False, "mac": False, "power": False}, status=409)
        nummer = uuid.uuid4().hex
        jarvis_id = str(daten.get("nummer", ""))[:20]
        # Meldungen und Rueckfragen dieser Sitzung gehen an das Geraet, das den Auftrag stellt (Handy oder Tablet).
        self.relay.auftrag_merken(jarvis_id, geraet_kennung(request))
        wartend = asyncio.get_running_loop().create_future()
        self.quittungen[nummer] = wartend
        spaeter = False
        try:
            # modell: Franks Wahl beim Start (opus = Claude Code wie bisher, sol = Sol 6.1); alles andere gilt als opus.
            # cli: womit Sol laeuft (codex = Codex CLI wie bisher, opencode = OpenCode CLI); alles andere gilt als codex.
            # katalog: ein Modell aus dem OpenLauncher-Angebot mit slug, anbieter, effort, profil, modus und cli
            # (claude, codex, opencode, kimi, antigravity); es startet nur eine Bruecke, die es kennt.
            katalog = daten.get("modell") == "katalog"
            eintrag = {"id": nummer, "app": daten["app"], "auftrag": daten["auftrag"], "anhaenge": anhang_liste(daten), "review": bool(daten.get("review")),
                       "nummer": jarvis_id, "modell": "katalog" if katalog else "sol" if daten.get("modell") == "sol" else "opus",
                       "cli": "opencode" if daten.get("cli") == "opencode" else "codex",
                       "vorrang": "windows" if daten.get("vorrang") == "windows" else "mac",
                       "server": daten.get("server") if daten.get("server") in ("zuletzt", "zuerst", "mitte", "nur") else ""}
            # reihenfolge (seit 19.11.2026, wahlweise): Kennungen in Franks Reihenfolge; fehlt sie, gilt vorrang + server wie bisher.
            reihe = reihenfolge_lesen(daten.get("reihenfolge"))
            if reihe:
                eintrag["reihenfolge"] = reihe
            if katalog:
                for feld in ("slug", "anbieter", "name", "effort", "profil", "modus"):
                    eintrag[feld] = str(daten.get(feld, ""))[:80]
                eintrag["cli"] = daten.get("cli") if daten.get("cli") in ("claude", "codex", "opencode", "kimi", "antigravity") else "claude"
            # Vorabfrage fuer CLIs ohne Rueckfrageweg (Codex, Kimi, Antigravity; Franks Wunsch vom 04.12.2026): Review-Umfang auch bei
            # Sol im Codex CLI, dazu die Tablet-Wahl (nur Jarvis). Fehlt tablet, fragt die Sitzung nicht und es gibt kein Tablet.
            if daten.get("review_umfang") in ("standard", "gruendlich", "sehr_ausfuehrlich"):
                eintrag["review_umfang"] = daten["review_umfang"]
            if isinstance(daten.get("tablet"), bool):
                eintrag["tablet"] = daten["tablet"]
            self.auftraege.append(eintrag)
            self.neuer_auftrag.set()
            log.info("Programmierauftrag an den PC: %s", daten["app"][:40])
            # shield: wait_for braeche die Future sonst ab, und eine spaete Quittung kaeme nie mehr an.
            quittung = await asyncio.wait_for(asyncio.shield(wartend), PC_QUITTUNG_S)
        except asyncio.TimeoutError:
            if nummer in self.zugestellt_an:
                # Abgeholt, nur noch nicht quittiert: Die Bruecke startet die Sitzung womoeglich gerade. Nie „nicht gestartet“
                # (sonst sendet Frank neu oder das Handy nimmt die Cloud: zwei Sitzungen). ok=true haelt auch ein aelteres
                # Handy von der Cloud ab; das neue liest „unbestaetigt“. Die spaete Quittung geht als Meldung hinterher.
                spaeter = True
                rechner = self.zugestellt_an[nummer]
                log.info("PC hat den Auftrag abgeholt, Quittung steht noch aus")
                aufgabe = asyncio.create_task(self._spaete_quittung(nummer, jarvis_id, wartend))
                self.spaete.add(aufgabe)
                aufgabe.add_done_callback(self.spaete.discard)
                return web.json_response({"pc": True, "ok": True, "unbestaetigt": True, "rechner": rechner,
                                          "server": bool(rechner) and rechner == self.plaetze["server"]["rechner"],
                                          "power": bool(rechner) and rechner == self.plaetze["power"]["rechner"],
                                          "text": "Der PC hat den Auftrag abgeholt, die Startbestaetigung steht noch aus."}, status=202)
            # Nie abgeholt: Er startet auch nie mehr (_warte_auf_auftrag ueberspringt ihn ohne wartende Future).
            log.info("PC hat den Auftrag nicht abgeholt")
            return web.json_response({"pc": True, "ok": False, "fehler": "Der PC hat den Auftrag nicht abgeholt."}, status=504)
        finally:
            if not spaeter:
                rechner = self._quittung_abschliessen(nummer, wartend)
        return web.json_response({"pc": True, "ok": bool(quittung.get("ok")), "text": str(quittung.get("text", ""))[:500], "rechner": rechner,
                                  "server": bool(rechner) and rechner == self.plaetze["server"]["rechner"],
                                  "power": bool(rechner) and rechner == self.plaetze["power"]["rechner"],
                                  "anmeldung_fehlt": bool(quittung.get("anmeldung_fehlt"))})

    def _quittung_abschliessen(self, nummer: str, wartend: asyncio.Future) -> str:
        """Raeumt die Quittung eines Auftrags weg und nennt den Rechner, der ihn abgeholt hat."""
        wartend.cancel()
        self.quittungen.pop(nummer, None)
        self.abgeholt.pop(nummer, None)
        return self.zugestellt_an.pop(nummer, self.rechner)

    async def _spaete_quittung(self, nummer: str, jarvis_id: str, wartend: asyncio.Future) -> None:
        """
        Quittung eines abgeholten Auftrags nach PC_QUITTUNG_S: Das Handy fuehrt ihn als „Start unbestaetigt“; die Quittung
        geht als Programmier-Meldung hinterher. „spaet“: Das Handy wendet sie nur an, solange der Eintrag noch unbestaetigt
        ist (hat sich die Sitzung inzwischen selbst gemeldet, gilt ihr Stand). Bleibt die Quittung ganz aus und meldet sich
        auch die Sitzung nicht, endet „unbestaetigt“ nach PC_NACHQUITTUNG_S mit einem Hinweis, statt fuer immer zu bleiben.
        """
        try:
            quittung = await asyncio.wait_for(asyncio.shield(wartend), PC_NACHQUITTUNG_S)
        except asyncio.TimeoutError:
            quittung = None
        finally:
            rechner = self._quittung_abschliessen(nummer, wartend) or "Der PC"
        auftrag_id = jarvis_id.strip().upper()
        if not auftrag_id or self._ist_entfernt(auftrag_id):
            return
        if quittung is None:
            log.info("Auch spaet keine Quittung vom PC")
            self._fern_merken(auftrag_id, stand="fehler")
            meldung = {"stand": "fehler", "schritt": f"{rechner} hat den Start auch nach über drei Minuten nicht bestätigt, und die Sitzung "
                                                      "hat sich nicht gemeldet: vermutlich nicht gestartet. Bitte am PC nachsehen, bevor du neu startest."}
        else:
            log.info("Spaete Quittung vom PC: ok=%s", bool(quittung.get("ok")))
            text = str(quittung.get("text", ""))[:300]
            if quittung.get("anmeldung_fehlt"):
                # Keine Sitzung, also auch keine Sperre, die nach /login von selbst weiterliefe: nicht gestartet.
                meldung = {"stand": "fehler", "schritt": "Doch nicht gestartet: " + (text or "Claude Code auf dem Rechner ist nicht angemeldet.")}
            elif not quittung.get("ok"):
                meldung = {"stand": "fehler", "schritt": "Doch nicht gestartet: " + (text or "Der Rechner konnte die Sitzung nicht starten.")}
            else:
                meldung = {"stand": "laeuft", "schritt": f"{rechner} hat den Start nachträglich bestätigt, der Auftrag läuft."}
            # Das Handy legt den Eintrag erst beim Lesen der 202-Antwort an: Vorsprung lassen (Mobilfunk, neues Gespraech).
            await asyncio.sleep(5)
        await self.relay.programmier_meldung({"signal": "programmieren", "auftrag_id": auftrag_id, "spaet": True, "von": "jarvis", **meldung})

    async def meldung(self, request: web.Request) -> web.Response:
        """POST /pc/meldung (Hook am PC): {"auftrag_id", "stand", "schritt", "frage"?: {"frage_id", "fragen", "frei"}}."""
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = await request.json()
            assert isinstance(daten.get("auftrag_id"), str) and daten["auftrag_id"] and isinstance(daten.get("schritt"), str)
        except Exception:
            return web.Response(status=400, text="Meldung unlesbar")
        auftrag_id = daten["auftrag_id"].strip().upper()
        if self._ist_entfernt(auftrag_id):
            # In Jarvis entfernt: nicht mehr ans Handy (sonst erschiene sie sofort wieder); der Hook schweigt danach.
            return web.json_response({"zugestellt": False, "entfernt": True})
        self.kontakt[auftrag_id] = time.monotonic()
        if daten.get("rechner"):
            self.kontakt_rechner[auftrag_id] = str(daten["rechner"])[:60]
        if not daten.get("lokal"):
            try:
                beginn = int(daten.get("hook_beginn") or 0)
            except (TypeError, ValueError):
                beginn = 0
            self._fern_merken(auftrag_id, str(daten.get("rechner") or ""), stand=str(daten.get("stand") or ""), beginn=beginn)
        self._anmeldung_aus_meldung(auftrag_id, daten)
        if daten.get("stand") == "nachtrag" and isinstance(daten.get("nachtrag_ids"), list):
            self._quittiert(auftrag_id, daten["nachtrag_ids"])
        frage = daten.get("frage")
        if isinstance(frage, dict) and isinstance(frage.get("frage_id"), str) and frage["frage_id"] and daten.get("stand") in ("frage", "frage_status"):
            self._frage_merken(auftrag_id, daten["stand"], daten["schritt"], frage)
        zugestellt = await self.relay.programmier_meldung({"signal": "programmieren", **daten})
        return web.json_response({"zugestellt": zugestellt})

    # Diese Staende kommen nur, wenn die Sitzung nach einer Antwort des Modells arbeitet: Beweis einer gueltigen Anmeldung.
    BEWEIS = ("puls", "laeuft", "info", "frage", "fertig", "anmeldung_ok", "weiter")

    def _anmeldung_aus_meldung(self, auftrag_id: str, daten: dict) -> None:
        rechner = str(daten.get("rechner") or "")[:60]
        if not rechner:
            return
        stand = daten.get("stand")
        bisher = self.sitzung_anmeldung.get(rechner) or {}
        if stand == "anmeldung":
            self.sitzung_anmeldung[rechner] = {"stand": "abgelaufen", "zeit": int(daten.get("seit") or time.time()), "auftrag_id": auftrag_id}
        elif stand in self.BEWEIS:
            # Ein Hook, der vor dem Fehler begann (async, spaet dran), beweist nichts.
            beginn = int(daten.get("hook_beginn") or 0)
            if bisher.get("stand") == "abgelaufen" and beginn <= bisher.get("zeit", 0):
                return
            self.sitzung_anmeldung[rechner] = {"stand": "bestaetigt", "zeit": int(time.time()), "auftrag_id": auftrag_id}

    async def antwort_abholen(self, request: web.Request) -> web.Response:
        """GET /pc/antwort?frage_id=… (Hook): 200 mit Antwort (oder {"freigeben": true}: Frank will am Rechner antworten),
        204 = noch keine, 404 = Frage unbekannt oder verfallen, 410 = schon anders ausgegangen."""
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        frage_id = request.query.get("frage_id", "")
        eintrag = self.fragen.get(frage_id)
        if eintrag is None:
            return web.Response(status=404, text="Frage unbekannt")
        eintrag["abgefragt"] = time.time()
        if eintrag.get("status") == "freigegeben":
            return web.json_response({"freigeben": True})
        if eintrag.get("antwort") is None and eintrag.get("status") in FRAGE_ZU:
            return web.Response(status=410, text="Frage schon ausgegangen")
        if eintrag.get("antwort") is None:
            try:
                await asyncio.wait_for(self._da(frage_id).wait(), ANTWORT_WARTEN_S)
            except asyncio.TimeoutError:
                return web.Response(status=204)
            eintrag = self.fragen.get(frage_id) or eintrag
            if eintrag.get("status") == "freigegeben":
                return web.json_response({"freigeben": True})
        # Der Hook hat die Antwort: beantwortet, auch wenn seine eigene Bestaetigung (frage_status) danach verloren ginge.
        if eintrag.get("status") == "angenommen":
            eintrag["status"] = "beantwortet"
            eintrag["ausgang"] = time.time()
            self._sichere_fragen()
        return web.json_response(eintrag["antwort"])

    async def antwort_geben(self, request: web.Request) -> web.Response:
        """POST /geraet/antwort (Handy): {"frage_id", "antworten": {Frage: Antwort}, "text"?, "antwort_id"?, "freigeben"?}.
        Dieselbe antwort_id noch einmal (Antwort kam beim Handy nicht an) gilt als angenommen, nie doppelt."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = await request.json()
            frage_id = str(daten["frage_id"])
            eintrag = self.fragen[frage_id]
        except Exception:
            return web.json_response({"angenommen": False, "status": "unbekannt", "grund": "Die Rückfrage ist nicht mehr offen."}, status=404)
        antwort_id = str(daten.get("antwort_id", ""))[:64]
        if antwort_id and antwort_id == eintrag.get("antwort_id"):
            return web.json_response({"angenommen": True, "status": eintrag.get("status"), "wiederholt": True})
        status = eintrag.get("status", "offen")
        if eintrag.get("antwort") is not None or status != "offen":
            grund = {
                "beantwortet": "Die Rückfrage ist schon beantwortet",
                "angenommen": "Die Rückfrage ist schon beantwortet",
                "beantwortet_am_pc": "Die Rückfrage wurde schon am Rechner beantwortet",
                "am_pc": "Die Rückfrage liegt jetzt am Rechner und in der Claude-App; dort beantworten",
                "freigegeben": "Die Rückfrage liegt jetzt am Rechner und in der Claude-App; dort beantworten",
                "erledigt": "Die Sitzung hat ohne diese Antwort weitergearbeitet",
            }.get(status, "Die Rückfrage ist nicht mehr offen")
            text = eintrag.get("antwort_text", "")
            return web.json_response({"angenommen": False, "status": status, "antwort_text": text,
                                      "grund": grund + (f": {text}" if text else ".")}, status=409)
        if not self._wartet_hook(eintrag):
            return web.json_response({"angenommen": False, "status": "verwaist",
                                      "grund": "Die Sitzung wartet nicht mehr auf diese Antwort (vermutlich geschlossen oder am Rechner weiter)."}, status=410)
        eintrag["antwort_id"] = antwort_id
        if daten.get("freigeben"):
            eintrag["status"] = "freigegeben"
            log.info("Rueckfrage an den Rechner freigegeben")
        else:
            eintrag["antwort"] = {"antworten": daten.get("antworten") or {}, "text": str(daten.get("text", ""))[:4000]}
            eintrag["status"] = "angenommen"
            werte = [str(v) for v in (daten.get("antworten") or {}).values() if str(v).strip()]
            eintrag["antwort_text"] = ("; ".join(werte) or str(daten.get("text", "")))[:2000]
            log.info("Rueckfrage beantwortet")
            if (eintrag.get("frage") or {}).get("als_nachtrag"):
                # Lokale Sitzung: Die Antwort geht als Nachtrag in die Sitzung; der Warter weckt sie damit.
                auftrag_id = str(eintrag.get("auftrag_id", ""))
                nachtrag_id = f"antwort-{frage_id}"
                liste = self.nachtraege.setdefault(auftrag_id, [])
                if nachtrag_id not in self.erledigt and not any(n.get("nachtrag_id") == nachtrag_id for n in liste):
                    liste.append({"nachtrag_id": nachtrag_id, "zeit": time.time(),
                                  "text": f"Antwort von Frank (über Jarvis) auf deine letzte Frage: {eintrag['antwort_text']}"})
                    self._sichere_nachtraege()
                self._ereignis(auftrag_id).set()
        self._sichere_fragen()
        self._da(frage_id).set()
        return web.json_response({"angenommen": True, "status": eintrag["status"]})

    async def status(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        jetzt = time.monotonic()
        vor = int(jetzt - self.zuletzt) if self.zuletzt else None
        rechner = []
        for rang, platz in self.plaetze.items():
            if platz["zuletzt"]:
                rechner.append({"rechner": platz["rechner"], "rang": rang, "kennung": PLATZ_KENNUNG[rang], "da": jetzt - platz["zuletzt"] < PC_FRISCH_S, "zuletzt_vor_s": int(jetzt - platz["zuletzt"]),
                                "belegt": platz["belegt"],
                                # Kann diese Bruecke Sol 6.1 selbst starten (Mac ab 13.11.2026, Power-PC per X-Jarvis-Sol)? Der Laptop immer.
                                "sol": rang == "haupt" or jetzt - self.sol_zuletzt.get(rang, -PC_FRISCH_S) < PC_FRISCH_S})
        # „rechner“ bleibt fuer die App: der Rechner, der den naechsten Auftrag bekaeme.
        # ?vorrang=windows: Franks Reihenfolge aus der App (Standard Mac zuerst).
        # ?server=zuletzt|mitte|zuerst|nur: Franks Wahl fuer den Server (ohne Angabe wie bisher nur Mac und Windows).
        # ?reihenfolge=mac,power,windows,server (seit 19.11.2026): Franks freie Reihenfolge, geht vorrang und server vor.
        naechster = self._naechster({"vorrang": request.query.get("vorrang"), "server": request.query.get("server"),
                                     "reihenfolge": request.query.get("reihenfolge")})
        aktiv = self.plaetze[naechster]["rechner"] if naechster else self.plaetze["ersatz"]["rechner"] or self.plaetze["haupt"]["rechner"] \
            or self.plaetze["power"]["rechner"]
        jetzt_s = time.time()
        for r in rechner:
            b = self.bruecke_anmeldung.get(r["rechner"]) or {"stand": "unbekannt", "geprueft": 0}
            r["anmeldung_bruecke"] = {"stand": b["stand"], "geprueft_vor_s": int(jetzt_s - b["geprueft"]) if b["geprueft"] else None}
            s = self.sitzung_anmeldung.get(r["rechner"])
            r["anmeldung_sitzung"] = {"stand": s["stand"], "vor_s": int(jetzt_s - s["zeit"]), "auftrag_id": s["auftrag_id"]} if s else None
        # Je Auftrag (der letzten 24 h): letzte Meldung oder Puls (Arbeit) und letzte Nachtrags-Abfrage des Warters (Sitzung lebt).
        sitzungen = {}
        for auftrag_id in set(self.kontakt) | set(self.warter):
            kontakt, warter = self.kontakt.get(auftrag_id), self.warter.get(auftrag_id)
            if max(kontakt or 0, warter or 0) > jetzt - 86_400:
                sitzungen[auftrag_id] = {"kontakt_vor_s": int(jetzt - kontakt) if kontakt else None,
                                         "warter_vor_s": int(jetzt - warter) if warter else None, "lebt": self._wartet(auftrag_id),
                                         "rechner": self.kontakt_rechner.get(auftrag_id, "")}
        return web.json_response({"pc": self.da(), "server": self._rechner_da("server"), "naechster": naechster, "rechner": aktiv, "zuletzt_vor_s": vor,
                                  "rechner_alle": rechner, "sitzungen": sitzungen,
                                  # Seit wann der Relay laeuft: Lebenszeichen in „sitzungen“ kennt er erst seit diesem Start.
                                  "relay_laeuft_s": int(jetzt - RELAY_START),
                                  # Woran das Handy einen Relay erkennt, der reihenfolge, Einzelziele und den Power-PC kennt.
                                  "faehigkeiten": {"reihenfolge": True, "einzelziel": True, "power": True,
                                                   "kennungen": list(KENNUNG_PLATZ)}})


KANAL_DATEI = Path(os.environ.get("JARVIS_KANAL", "/data/agentenkanal.json"))
KANAL_ABFRAGE_S = 25       # Long-Polling von Mac-App und Bruecke
KANAL_FRISCH_S = 40        # laenger offen = die Abfrage haengt (Mac schlaeft), auch wenn die Verbindung noch offen aussieht
KANAL_NACHLAUF_S = 3       # zwischen zwei Abfragen gilt die Gegenstelle weiter als da
KANAL_HOECHSTENS = 200     # je Postfach
KANAL_ALTER_S = 7 * 86_400
KANAL_WECKT_NICHT = {"info", "antwort", "helfer_katalog"}   # nur Post, die eine Antwort braucht, startet die App: Frank hat sie vielleicht bewusst beendet
MAC_START_VERSUCHE = 4     # /geraet/mac-start: so oft den Start anfordern. Eine tote Abfrage der Bruecke kann ihn schlucken.
MAC_START_ABSTAND_S = 8
MAC_WECKEN_ABSTAND_S = 20  # wie oft die Bruecke die App fuer eine liegende Frage hoechstens startet


class _Abfrage:
    """Eine Gegenstelle mit Long-Polling: da, solange die Abfrage lebt oder eben erst endete."""

    def __init__(self):
        self.anfrage = None
        self.beginn = 0.0
        self.ende = 0.0

    def da(self) -> bool:
        jetzt = time.monotonic()
        a = self.anfrage
        if a is not None and a.transport is not None and not a.transport.is_closing() and jetzt - self.beginn < KANAL_FRISCH_S:
            return True
        return jetzt - self.ende < KANAL_NACHLAUF_S


class AgentenKanal:
    """Je Rechner eine eigene Instanz: Postfach, Abfragen und Datei getrennt. geraet "mac" behaelt die alten Wege und Signale,
    "hp" (Jarvis Windows HP) hat eigene Wege unter /geraet/hp, /pc/hp-befehl und /j/<Geheimnis>/hp und traegt im Signal "geraet";
    "power" (Jarvis Windows Power-PC, seit 19.11.2026) genauso unter /geraet/power, /pc/power-befehl und /j/<Geheimnis>/power;
    "strix" (Jarvis Windows ROG Strix, seit 14.12.2026) nur als Agentenkanal unter /geraet/strix, /pc/strix-befehl und /j/<Geheimnis>/strix."""

    def __init__(self, relay: Relay, geraet: str = "mac"):
        self.relay = relay
        self.geraet = geraet
        self.datei = KANAL_DATEI if geraet == "mac" else KANAL_DATEI.with_name(f"agentenkanal-{geraet}.json")
        self.post = {"mac": [], "handy": []}
        self.absender = {}                   # Nachrichten-id -> Geraet, das sie dem Rechner geschrieben hat (nur wenn nicht das Handy)
        self.mac = _Abfrage()
        self.bruecke = _Abfrage()
        self.eingang_mac = asyncio.Event()
        self.mac_kam = asyncio.Event()       # die Mac-App hat gerade abgefragt
        self.befehl = asyncio.Event()
        self.start_vorn = None               # None = kein Start offen, sonst: App nach vorn holen?
        self.switchbot_lesen = False         # Handy will die SwitchBot-Sensoren jetzt vom Mac gelesen haben (/geraet/switchbot-jetzt)
        self.licht_auftrag = None            # LED-Streifen schalten, den der Mac per Bluetooth ausführt (/geraet/licht)
        self.licht_kennung = ""
        self.licht_warten = {}               # Kennung -> Future der wartenden Anfrage (/geraet/licht)
        self.licht_bestaetigt = {}           # Kennung -> True, sobald die Brücke den Auftrag angenommen hat (/pc/licht mit „angenommen“)
        self.licht_letzter_echter = 0        # „erstellt“ (ms) des letzten echten Licht-Befehls
        self.govee_auftrag = None            # Govee-Lampe schalten, den der Mac per Bluetooth ausführt (/geraet/govee)
        self.govee_warten = {}               # Kennung -> Future der wartenden Anfrage (/geraet/govee)
        self.govee_bestaetigt = {}           # Kennung -> True, sobald die Brücke den Auftrag angenommen hat
        self.tenda_auftraege = []            # Aufträge für den Tenda-Router (TendaStand.befehl), die der Mac abholt; nur im Speicher
        self.tenda_ausgegeben = set()        # Kennungen, die die Brücke tatsächlich abgeholt hat (sonst „nie zugestellt“)
        self.uz_auftraege = []               # Aufträge für die Updater-Zentrale am Mac (UpdateZentraleStand.befehl), nur im Speicher
        self.uz_ausgegeben = set()
        self.geweckt = 0.0
        try:
            daten = json.loads(self.datei.read_text("utf-8"))
            self.post = {"mac": daten.get("mac", []), "handy": daten.get("handy", [])}
            # Auch fuer schon quittierte Nachrichten: Die Antwort des Rechners kann nach einem Neustart des Relays kommen.
            self.absender = {str(k): str(v) for k, v in (daten.get("absender") or {}).items()}
            self.absender.update({n["id"]: n["von"] for n in self.post["mac"] if n.get("von")})
        except Exception:
            pass

    def _sichere(self) -> None:
        try:
            self.datei.parent.mkdir(parents=True, exist_ok=True)
            teil = self.datei.with_suffix(".teil")
            teil.write_text(json.dumps(dict(self.post, absender=self.absender), ensure_ascii=False), "utf-8")
            teil.replace(self.datei)
        except Exception as fehler:
            log.warning("Agentenkanal nicht gesichert: %s", fehler)

    def _ablegen(self, ziel: str, daten: dict) -> dict | None:
        """Prueft und merkt eine Nachricht. Dieselbe id ein zweites Mal aendert nichts (Wiederholung nach Netzfehler)."""
        text = daten.get("text")
        kennung = daten.get("id")
        if not isinstance(text, str) or not text.strip() or not isinstance(kennung, str) or not 8 <= len(kennung) <= 64:
            return None
        postfach = self.post[ziel]
        vorhanden = next((n for n in postfach if n["id"] == kennung), None)
        if vorhanden is not None:
            return vorhanden
        nachricht = {"id": kennung, "art": str(daten.get("art") or "info"), "text": text, "zeit": int(time.time())}
        if isinstance(daten.get("antwort_auf"), str):
            nachricht["antwort_auf"] = daten["antwort_auf"]
        # Mehrere Jarvis-Geraete: „von“ nennt das Geraet, das dem Rechner schreibt (fehlt = Handy), „an“ das Geraet, an das
        # die Antwort des Rechners geht (fehlt = Handy). Beides reist nur im Postfach mit.
        for feld in ("von", "an"):
            if isinstance(daten.get(feld), str) and daten[feld] != HAUPTGERAET and GERAET_KENNUNG.match(daten[feld]):
                nachricht[feld] = daten[feld]
        grenze = time.time() - KANAL_ALTER_S
        postfach[:] = [n for n in postfach if n["zeit"] > grenze][-(KANAL_HOECHSTENS - 1):] + [nachricht]
        self._sichere()
        return nachricht

    def _quittieren(self, ziel: str, ids) -> None:
        if not isinstance(ids, list):
            return
        rest = [n for n in self.post[ziel] if n["id"] not in ids]
        if len(rest) != len(self.post[ziel]):
            self.post[ziel] = rest
            self._sichere()

    def _start_anfordern(self, vorn: bool) -> None:
        self.start_vorn = bool(self.start_vorn) or vorn
        self.befehl.set()

    def _signal(self, nachricht: dict) -> str:
        roh = {"signal": "agentenkanal", "nachricht": nachricht}
        if self.geraet != "mac":
            roh["geraet"] = self.geraet
        return json.dumps(roh, ensure_ascii=False)

    def _frage_liegt(self) -> bool:
        return not self.mac.da() and any(n["art"] not in KANAL_WECKT_NICHT for n in self.post["mac"])

    def _status(self) -> dict:
        return {"mac_app": self.mac.da(), "bruecke": self.bruecke.da(), "offen_an_mac": len(self.post["mac"])}

    async def nachreichen(self, ws, kennung: str = HAUPTGERAET) -> None:
        for nachricht in list(self.post["handy"]):
            if nachricht.get("an", HAUPTGERAET) != kennung:
                continue
            try:
                await ws.send_str(self._signal(nachricht))
            except (ConnectionError, RuntimeError):
                return

    # ---------------------------------------------------------------- Handy

    async def handy_sendet(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = await request.json()
            daten.pop("an", None)
            daten["von"] = geraet_kennung(request)
            nachricht = self._ablegen("mac", daten)
        except Exception:
            nachricht = None
        if nachricht is None:
            return web.Response(status=400, text="Nachricht unvollstaendig")
        # Die Antwort des Rechners auf diese Nachricht geht an dasselbe Geraet zurueck.
        if nachricht.get("von"):
            self.absender[nachricht["id"]] = nachricht["von"]
            for alt in list(self.absender)[:-500]:
                del self.absender[alt]
            self._sichere()
        self.eingang_mac.set()
        if self._frage_liegt():
            self.geweckt = time.monotonic()
            self._start_anfordern(vorn=False)   # Eine Frage weckt die App, ohne Frank das Fenster vor die Nase zu setzen
        return web.json_response(self._status())

    async def handy_quittiert(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            self._quittieren("handy", (await request.json()).get("ids"))
        except Exception:
            return web.Response(status=400, text="Quittung unvollstaendig")
        return web.json_response({"ok": True})

    async def status(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        return web.json_response(self._status())

    async def mac_start(self, request: web.Request) -> web.Response:
        """Startet Jarvis Mac OS ueber die Bruecke und wartet, bis die App wirklich abfragt: Nur das gilt als gestartet."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        vorn = request.query.get("vorn") != "0"
        if self.mac.da():
            nach_vorn = vorn and self.bruecke.da()
            if nach_vorn:
                self._start_anfordern(vorn=True)   # laeuft schon: nur nach vorn holen
            return web.json_response(dict(self._status(), ergebnis="laeuft_schon", nach_vorn=nach_vorn))
        if not self.bruecke.da():
            return web.json_response(dict(self._status(), ergebnis="mac_nicht_verbunden"))
        self.mac_kam.clear()
        for _ in range(MAC_START_VERSUCHE):
            self._start_anfordern(vorn=vorn)
            try:
                await asyncio.wait_for(self.mac_kam.wait(), MAC_START_ABSTAND_S)
                return web.json_response(dict(self._status(), ergebnis="gestartet"))
            except asyncio.TimeoutError:
                pass
        return web.json_response(dict(self._status(), ergebnis="keine_rueckmeldung"))

    # ---------------------------------------------------------------- Mac-App (Geheimnis der MCP-Adresse)

    async def mac_abfrage(self, request: web.Request) -> web.Response:
        if not self.relay.passt(request.match_info["geheimnis"]):
            return web.Response(status=404, text="Not found")
        self.mac.anfrage, self.mac.beginn = request, time.monotonic()
        self.mac_kam.set()
        try:
            if not self.post["mac"]:
                self.eingang_mac.clear()
                try:
                    await asyncio.wait_for(self.eingang_mac.wait(), KANAL_ABFRAGE_S)
                except asyncio.TimeoutError:
                    pass
            return web.json_response({"nachrichten": self.post["mac"], "handy": self.relay.ws is not None and not self.relay.ws.closed},
                                     dumps=lambda d: json.dumps(d, ensure_ascii=False))
        finally:
            if self.mac.anfrage is request:
                self.mac.anfrage = None
                self.mac.ende = time.monotonic()

    async def mac_sendet(self, request: web.Request) -> web.Response:
        if not self.relay.passt(request.match_info["geheimnis"]):
            return web.Response(status=404, text="Not found")
        try:
            daten = await request.json()
            daten.pop("von", None)
            # Antwort auf die Nachricht eines Tablets: dorthin zurueck. Alles andere geht wie bisher ans Handy.
            daten["an"] = self.absender.get(str(daten.get("antwort_auf") or ""), HAUPTGERAET)
            nachricht = self._ablegen("handy", daten)
        except Exception:
            nachricht = None
        if nachricht is None:
            return web.Response(status=400, text="Nachricht unvollstaendig")
        ziel = self.relay.geraete.get(nachricht.get("an", HAUPTGERAET)) or self.relay.handy
        zugestellt = False
        ws = ziel.ws
        if ws is not None and not ws.closed:
            try:
                await ws.send_str(self._signal(nachricht))
                zugestellt = True
            except (ConnectionError, RuntimeError):
                pass
        return web.json_response({"zugestellt": zugestellt})

    async def mac_quittiert(self, request: web.Request) -> web.Response:
        if not self.relay.passt(request.match_info["geheimnis"]):
            return web.Response(status=404, text="Not found")
        try:
            self._quittieren("mac", (await request.json()).get("ids"))
        except Exception:
            return web.Response(status=400, text="Quittung unvollstaendig")
        return web.json_response({"ok": True})

    # ---------------------------------------------------------------- LED-Streifen ueber den Mac

    async def licht(self, request: web.Request) -> web.Response:
        """POST /geraet/licht (Handy): Der Mac schaltet die LED-Streifen per Bluetooth (Befehl ueber /pc/mac-befehl),
        geantwortet wird mit seinem Ergebnis ({"geschaltet": [Namen], "gesehen": [Namen]}) oder „ergebnis“ mac_nicht_verbunden/keine_rueckmeldung."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = json.loads((await request.read()).decode("utf-8"))
            befehle = daten.get("befehle")
            if not isinstance(befehle, dict) or not all(isinstance(k, str) and isinstance(v, list) for k, v in befehle.items()):
                raise ValueError("befehle fehlt")
        except Exception:
            return web.Response(status=400, text="ungueltig")
        if not self.bruecke.da():
            return web.json_response({"ergebnis": "mac_nicht_verbunden"})
        # Abbruch (leere Befehle), der älter ist als der letzte echte Befehl desselben Geräts: kam nur spät an, darf ihn nicht ablösen.
        erstellt = daten.get("erstellt") if isinstance(daten.get("erstellt"), (int, float)) else None
        echt = any(isinstance(v, list) and v for k, v in befehle.items() if not k.startswith("_"))
        if not echt and erstellt is not None and erstellt < self.licht_letzter_echter:
            return web.json_response({"ergebnis": "ueberholt"})
        if echt and erstellt is not None:
            self.licht_letzter_echter = max(self.licht_letzter_echter, erstellt)
        # Jede Anfrage wartet auf ihr eigenes Ergebnis (Kennung). Eine neue löst ältere ab: Die Brücke beendet deren Lauf ohnehin.
        meine = f"{time.time():.6f}"
        for alte in list(self.licht_warten.values()):
            if not alte.done():
                alte.set_result({"ergebnis": "abgeloest"})
        zukunft = asyncio.get_running_loop().create_future()
        self.licht_warten[meine] = zukunft
        self.licht_kennung = meine
        self.licht_auftrag = {"befehle": befehle, "kennung": meine}
        self.befehl.set()
        try:
            # Ging die Antwort an die Brücke verloren (kurzer WLAN-Aussetzer), den Auftrag nach 8 s ohne Meldung erneut ausgeben;
            # die Brücke erkennt dieselbe Kennung und startet keinen zweiten Lauf.
            ende = time.monotonic() + 35
            while True:
                rest = ende - time.monotonic()
                if rest <= 0:
                    raise asyncio.TimeoutError
                try:
                    return web.json_response(await asyncio.wait_for(asyncio.shield(zukunft), min(rest, 8)))
                except asyncio.TimeoutError:
                    if zukunft.done() or self.licht_kennung != meine:
                        continue
                    if self.licht_auftrag is None and not self.licht_bestaetigt.get(meine):
                        self.licht_auftrag = {"befehle": befehle, "kennung": meine}
                        self.befehl.set()
        except asyncio.TimeoutError:
            if self.licht_auftrag is not None and self.licht_auftrag.get("kennung") == meine:
                self.licht_auftrag = None
            return web.json_response({"ergebnis": "keine_rueckmeldung"})
        finally:
            self.licht_warten.pop(meine, None)
            self.licht_bestaetigt.pop(meine, None)

    async def licht_melden(self, request: web.Request) -> web.Response:
        """POST /pc/licht (Mac-Bruecke): Ergebnis des Schaltens, je Kennung an die wartende Anfrage."""
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = json.loads((await request.read()).decode("utf-8"))
            if not isinstance(daten, dict):
                raise ValueError
        except Exception:
            return web.Response(status=400, text="ungueltig")
        # Brücken ohne Kennung (ältere Fassung): Ergebnis gehört zur jüngsten Anfrage.
        kennung = daten.get("kennung") or self.licht_kennung
        if daten.get("angenommen"):
            self.licht_bestaetigt[kennung] = True
            return web.json_response({"ok": True})
        zukunft = self.licht_warten.get(kennung)
        if zukunft is None or zukunft.done():
            return web.json_response({"ok": True, "veraltet": True})
        ergebnis = {k: daten.get(k) for k in ("geschaltet", "gesehen", "fehler", "staerke") if k in daten}
        zukunft.set_result({"ergebnis": "abgeloest" if daten.get("abgebrochen") else "fertig", **ergebnis})
        return web.json_response({"ok": True})

    # ---------------------------------------------------------------- Govee-Lampe ueber den Mac

    async def govee(self, request: web.Request) -> web.Response:
        """POST /geraet/govee (Handy): Der Mac schaltet die Govee-Lampe per Bluetooth (jarvis_govee.py). Antwort: sein Ergebnis
        ({"ok", "an", "hell", "modus", …}), bei einer Rampe (Wecklicht) schon nach der Annahme ({"ergebnis": "angenommen"})."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = json.loads((await request.read()).decode("utf-8"))
            auftrag = daten.get("auftrag")
            if not isinstance(auftrag, dict) or not isinstance(auftrag.get("frames", []), list):
                raise ValueError("auftrag fehlt")
        except Exception:
            return web.Response(status=400, text="ungueltig")
        if not self.bruecke.da():
            return web.json_response({"ergebnis": "mac_nicht_verbunden"})
        meine = f"{time.time():.6f}"
        for alte in list(self.govee_warten.values()):
            if not alte.done():
                alte.set_result({"ergebnis": "abgeloest"})
        zukunft = asyncio.get_running_loop().create_future()
        self.govee_warten[meine] = zukunft
        self.govee_auftrag = {"auftrag": auftrag, "kennung": meine}
        self.befehl.set()
        try:
            # Wie beim Licht: Ging die Antwort an die Brücke verloren, den Auftrag nach 8 s ohne Annahme erneut ausgeben
            # (die Brücke erkennt dieselbe Kennung). Gesamtfrist 80 s: Suche, zwei Verbindungsversuche und Lesen der Brücke.
            ende = time.monotonic() + 80
            while True:
                rest = ende - time.monotonic()
                if rest <= 0:
                    raise asyncio.TimeoutError
                try:
                    return web.json_response(await asyncio.wait_for(asyncio.shield(zukunft), min(rest, 8)))
                except asyncio.TimeoutError:
                    if zukunft.done():
                        continue
                    if self.govee_auftrag is None and not self.govee_bestaetigt.get(meine):
                        self.govee_auftrag = {"auftrag": auftrag, "kennung": meine}
                        self.befehl.set()
        except asyncio.TimeoutError:
            if self.govee_auftrag is not None and self.govee_auftrag.get("kennung") == meine:
                self.govee_auftrag = None
            return web.json_response({"ergebnis": "keine_rueckmeldung"})
        finally:
            self.govee_warten.pop(meine, None)
            self.govee_bestaetigt.pop(meine, None)

    async def govee_melden(self, request: web.Request) -> web.Response:
        """POST /pc/govee (Mac-Bruecke): Ergebnis bzw. Annahme einer Rampe, je Kennung an die wartende Anfrage."""
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = json.loads((await request.read()).decode("utf-8"))
            if not isinstance(daten, dict):
                raise ValueError
        except Exception:
            return web.Response(status=400, text="ungueltig")
        kennung = daten.get("kennung") or ""
        zukunft = self.govee_warten.get(kennung)
        if zukunft is None or zukunft.done():
            return web.json_response({"ok": True, "veraltet": True})
        if daten.get("angenommen"):
            self.govee_bestaetigt[kennung] = True
            if daten.get("rampe"):
                zukunft.set_result({"ergebnis": "angenommen"})
        else:
            zukunft.set_result({"ergebnis": "fertig", **{k: daten.get(k) for k in ("ok", "gesehen", "an", "hell", "modus", "rssi", "fehler") if k in daten}})
        return web.json_response({"ok": True})

    # ---------------------------------------------------------------- Mac-Bruecke

    async def bruecke_abfrage(self, request: web.Request) -> web.Response:
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        self.bruecke.anfrage, self.bruecke.beginn = request, time.monotonic()
        try:
            # Auch nachtraeglich: Eine Frage, die kam, als der Mac schlief, oder deren Start auf einer toten Abfrage verloren ging.
            if self.start_vorn is None and self._frage_liegt() and time.monotonic() - self.geweckt >= MAC_WECKEN_ABSTAND_S:
                self.geweckt = time.monotonic()
                self.start_vorn = False
            if self.start_vorn is None and not self.switchbot_lesen and self.licht_auftrag is None and self.govee_auftrag is None and not self.tenda_auftraege \
                    and not self.uz_auftraege:
                self.befehl.clear()
                try:
                    await asyncio.wait_for(self.befehl.wait(), KANAL_ABFRAGE_S)
                except asyncio.TimeoutError:
                    pass
            if self.licht_auftrag is not None:
                auftrag, self.licht_auftrag = self.licht_auftrag, None
                return web.json_response({"befehl": "licht", **auftrag})
            if self.govee_auftrag is not None:
                auftrag, self.govee_auftrag = self.govee_auftrag, None
                return web.json_response({"befehl": "govee", **auftrag})
            if self.tenda_auftraege:
                auftrag = self.tenda_auftraege.pop(0)
                self.tenda_ausgegeben.add(auftrag.get("kennung"))
                return web.json_response({"befehl": "tenda", **auftrag})
            if self.uz_auftraege:
                auftrag = self.uz_auftraege.pop(0)
                self.uz_ausgegeben.add(auftrag.get("kennung"))
                return web.json_response({"befehl": "updatezentrale", **auftrag})
            if self.start_vorn is None and self.switchbot_lesen:
                self.switchbot_lesen = False
                return web.json_response({"befehl": "switchbot_lesen"})
            if self.start_vorn is None:
                return web.Response(status=204)
            vorn, self.start_vorn = self.start_vorn, None
            return web.json_response({"befehl": "jarvis_starten", "vorn": vorn})
        finally:
            if self.bruecke.anfrage is request:
                self.bruecke.anfrage = None
                self.bruecke.ende = time.monotonic()


ABLAGE_ORDNER = Path(os.environ.get("JARVIS_ABLAGE", "/data/ablage"))
ABLAGE_HANDY = "Jarvis Handy"
ABLAGE_WARTEN_S = 25
ABLAGE_FRIST_S = 30 * 86_400          # so lange bleiben Dateien ohne Eintrag liegen (Schutz vor Fehlbedienung und Abgleichfehlern)
ABLAGE_MAX_DATEI = 8 * 1024 ** 3
ABLAGE_ARTEN = {"eintrag", "prompt", "ordnung", "erinnerung", "quittung"}
ANWESEND_FRIST_MS = 5 * 60_000        # so lange gilt ein Geraet nach seiner letzten Benutzung als das, an dem Frank gerade sitzt
ANWESEND_KURZ_MS = 90_000             # so lange geht ein Rechner dem gleichzeitig benutzten Handy vor (die Geraete melden sich jede Minute)
ABLAGE_ID = re.compile(r"^[A-Za-z0-9_-]{1,64}$")
ABLAGE_SHA = re.compile(r"^[0-9a-f]{64}$")
ABLAGE_SEITE = 500                    # hoechstens so viele Dokumente und Bytes je Antwort: Der Dienst teilt sich Event-Loop und 128 MB mit MCP und Tunnel
ABLAGE_SEITE_BYTES = 2 * 1024 * 1024
# Geraeteabgleich Handy <-> Tablet: Jarvis' eigenes Gedaechtnis (Merkdateien, Gespraeche) und die Daten der angebundenen Apps
# (je App ein Dokument, der ganze Export als Blob). Gleiche Regeln wie die Ablage: juengste Fassung gewinnt, Grabsteine.
ABGLEICH_ORDNER = Path(os.environ.get("JARVIS_ABGLEICH", "/data/geraeteabgleich"))
ABGLEICH_ARTEN = {"gedaechtnis", "gespraech", "appdaten", "stand"}
# Abgeloeste Pakete liegen hier nur kurz: Jede Aenderung in einer App laedt deren ganzen Stand neu hoch, 30 Tage wie in der Ablage
# fuellten den kleinen Server. Der Rueckfall liegt ohnehin auf den Geraeten.
ABGLEICH_FRIST_S = 3 * 86_400


VICTRON_DATEI = ZUSTAND.with_name("victron.json")
VICTRON_MAX = 8_192
# Geheimer Pfadteil für den SwitchBot-Webhook: fest aus dem Geräte-Token abgeleitet (bleibt über Neustarts gleich, verrät ihn nicht).
SWITCHBOT_JETZT_S = 50   # so lange wartet /geraet/switchbot-jetzt auf die Meldung des Macs (Victron-Scan davor ~12 s, Scan bis 30 s, Meldung)
SWITCHBOT_NOCHMAL_S = 12 # so oft wird der Befehl wiederholt, solange keine Meldung kam (eine tote Abfrage der Brücke kann ihn schlucken)
SWITCHBOT_HOOK = hmac.new(TOKEN.encode(), b"switchbot-webhook", hashlib.sha256).hexdigest()[:32]


class VictronStand:
    """Letzter Stand von Franks Victron-Anlage, den ein Rechner in Bluetooth-Reichweite meldet (jarvis_victron.py).
    POST /pc/victron (Rolle pc) legt ihn ab, GET /geraet/victron (Rolle handy) liefert ihn mit Alter in Sekunden.
    Dieselbe Klasse mit eigener Datei dient den SwitchBot-Sensoren (jarvis_switchbot.py, /pc/switchbot, /geraet/switchbot, Webhook):
    dort ist „art“ beim Webhook die MAC, beim Mac „mac-<MAC>“, damit der Mac die Cloud-Werte nie verdrängt. Einträge älter als
    einen Tag fallen weg (fremde Geräte in Bluetooth-Reichweite sammeln sich sonst an)."""

    def __init__(self, datei: Path = VICTRON_DATEI, max_bytes: int = VICTRON_MAX, kanal=None):
        self.kanal = kanal   # nur bei SwitchBot: Befehlskanal zur Mac-Brücke für /geraet/switchbot-jetzt
        self.datei = datei
        self.max_bytes = max_bytes
        self.sperre = asyncio.Lock()
        self.gemeldet = asyncio.Event()   # Mac-Meldung mit Werten oder auf Knopfdruck (nicht der Webhook): für /geraet/switchbot-jetzt
        self.gemeldet_anzahl = 0
        try:
            self.stand = json.loads(datei.read_text("utf-8"))
        except Exception:
            self.stand = None

    async def melden(self, request: web.Request) -> web.Response:
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        roh = await request.read()
        if len(roh) > self.max_bytes:
            return web.Response(status=413, text="zu gross")
        try:
            stand = json.loads(roh.decode("utf-8"))
            if not isinstance(stand, dict) or not isinstance(stand.get("geraete"), list):
                raise ValueError("geraete fehlt")
            neu = [g for g in stand["geraete"] if isinstance(g, dict) and isinstance(g.get("art"), str) and isinstance(g.get("zeit"), int)]
        except Exception:
            return web.Response(status=400, text="ungueltig")
        await self.aufnehmen(neu)
        # Eine leere Meldung im Takt beantwortet keine Frage; die auf Knopfdruck (sofort) auch dann, wenn der Mac nichts hörte.
        if neu or stand.get("sofort"):
            self.gemeldet_anzahl = len(neu)
            self.gemeldet.set()
        return web.json_response({"ok": True})

    async def jetzt(self, request: web.Request) -> web.Response:
        """POST /geraet/switchbot-jetzt (Handy, Aktualisieren-Knopf): Die Mac-Brücke liest die Sensoren sofort per Bluetooth
        (Befehl über /pc/mac-befehl); geantwortet wird mit dem Stand nach ihrer Meldung, höchstens nach SWITCHBOT_JETZT_S.
        Auch eine Meldung des laufenden Takt-Scans beantwortet die Frage (seine Werte sind höchstens Sekunden alt).
        „ergebnis“: frisch, nichts_gehoert, mac_nicht_verbunden oder keine_rueckmeldung (dann je der bisherige Stand)."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        kanal = self.kanal
        if kanal is None or not kanal.bruecke.da():
            ergebnis = "mac_nicht_verbunden"
        else:
            self.gemeldet.clear()
            ende = time.monotonic() + SWITCHBOT_JETZT_S
            ergebnis = "keine_rueckmeldung"
            while (rest := ende - time.monotonic()) > 0:
                kanal.switchbot_lesen = True   # wiederholt: Die Brücke lässt Zurufe während ihres Scans im laufenden Scan aufgehen
                kanal.befehl.set()
                try:
                    await asyncio.wait_for(self.gemeldet.wait(), min(rest, SWITCHBOT_NOCHMAL_S))
                    ergebnis = "frisch" if self.gemeldet_anzahl else "nichts_gehoert"
                    break
                except asyncio.TimeoutError:
                    pass
            kanal.switchbot_lesen = False
        stand = self.stand or {"geraete": []}
        return web.json_response({**stand, "ergebnis": ergebnis, "alter_s": int(time.time()) - int(stand.get("empfangen", 0) or 0)})

    async def aufnehmen(self, neu: list) -> None:
        async with self.sperre:  # gleichzeitige Meldungen (Webhook und Mac) dürfen sich beim Schreiben nicht überholen
            await self._aufnehmen(neu)

    async def _aufnehmen(self, neu: list) -> None:
        jetzt = int(time.time())
        # Messzeiten aus der Zukunft (falsch gehende Uhr) zählen als jetzt, sonst blockieren sie spätere echte Werte.
        for g in neu:
            g["zeit"] = min(int(g["zeit"]), jetzt)
        # Je Art zusammenführen: Ein Scan, der nur ein Gerät fand, löscht den letzten Wert des anderen nicht.
        alt = {g.get("art"): g for g in (self.stand or {}).get("geraete", []) if isinstance(g, dict)
               and jetzt - int(g.get("zeit", 0) or 0) <= 86_400}
        for g in neu:
            if g["zeit"] >= alt.get(g["art"], {}).get("zeit", -1):
                alt[g["art"]] = g
        self.stand = {"geraete": list(alt.values()), "empfangen": int(time.time())}
        inhalt = json.dumps(self.stand, ensure_ascii=False)

        def schreiben():
            zwischen = self.datei.with_suffix(".neu")
            zwischen.write_text(inhalt, "utf-8")
            os.replace(zwischen, self.datei)

        try:
            await asyncio.to_thread(schreiben)
        except Exception as fehler:
            log.warning("%s nicht geschrieben: %s", self.datei.name, fehler)

    async def webhook(self, request: web.Request) -> web.Response:
        """POST /switchbot/hook/<geheim>: Die SwitchBot-Cloud schickt hier jede Wertänderung (changeReport) selbst hin.
        SwitchBot kann keinen Kopf mitsenden, darum steht das Geheimnis im Pfad. Werte landen wie die vom Mac je MAC (art)."""
        if not hmac.compare_digest(request.match_info.get("geheim", ""), SWITCHBOT_HOOK):
            return web.Response(status=404, text="Not found")
        roh = await request.read()
        if len(roh) > self.max_bytes:
            return web.Response(status=413, text="zu gross")
        try:
            k = json.loads(roh.decode("utf-8")).get("context") or {}
            mac = str(k.get("deviceMac") or "").replace(":", "").lower()
            if len(mac) != 12:
                raise ValueError("deviceMac fehlt")
            def zahl(n):
                v = k.get(n)
                return v if isinstance(v, (int, float)) and not isinstance(v, bool) else None
            t, f, c = zahl("temperature"), zahl("humidity"), zahl("CO2")
            zeit = int((zahl("timeOfSample") or time.time() * 1000) / 1000)
        except Exception:
            return web.Response(status=400, text="ungueltig")
        log.debug("SwitchBot-Webhook %s: %s °C, %s %%, CO2 %s (%s)", mac, t, f, c, str(k.get("deviceType"))[:40])
        # Nullen sind Platzhalter (kein Hub-Weg), keine Messwerte.
        if f:
            eintrag = {"art": mac, "mac": mac, "temperatur_c": t, "luftfeuchtigkeit_prozent": f, "zeit": zeit, "quelle": "webhook"}
            if c and 400 <= c <= 9999:
                eintrag["co2_ppm"] = int(c)
            await self.aufnehmen([eintrag])
        return web.json_response({"ok": True})

    async def hook_adresse(self, request: web.Request) -> web.Response:
        """GET /geraet/switchbot-hook (Handy): die Adresse, die Jarvis bei SwitchBot als Webhook anmeldet."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        return web.json_response({"url": f"https://{request.host}/switchbot/hook/{SWITCHBOT_HOOK}"})

    async def holen(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        if not self.stand:
            return web.json_response({"geraete": [], "alter_s": None})
        return web.json_response({**self.stand, "alter_s": int(time.time()) - int(self.stand.get("empfangen", 0))})


TENDA_DATEI = ZUSTAND.with_name("tenda.json")
TENDA_ARTEN = {"lesen", "zugang", "modus", "verbinden", "neustart"}


class TendaStand:
    """Franks Tenda-Mobilfunkrouter (5G03, O2) über den Mac zu Hause (jarvis_tenda.py). POST /pc/tenda (Rolle pc) legt den
    letzten Stand ab oder beantwortet einen Auftrag (Kennung); GET /geraet/tenda (Handy) liefert Stand, Alter und die letzte Aktion.
    POST /geraet/tenda-befehl (Handy) gibt dem Mac einen Auftrag: lesen (wartet auf frische Werte), zugang (Hash aus dem
    Einrichtungsdialog: nur im Speicher bis zur Abholung, nie in Datei oder Protokoll), modus/verbinden/neustart (wartet nur auf
    die Annahme). Schreibaufträge werden nie erneut ausgegeben: Ohne Rückmeldung heißt es „unklar“, das Handy prüft den Zustand."""

    def __init__(self, kanal, datei: Path = TENDA_DATEI):
        self.kanal = kanal
        self.datei = datei
        self.warten = {}       # Kennung -> Future
        self.datei_sperre = threading.Lock()
        self.abgeloest = set() # Kennungen, die ein neuerer Auftrag gleicher Art ersetzt hat: nie wieder ausgeben
        self.quittiert = set() # Kennungen, deren Empfang die Brücke bestätigt hat (sonst nach 8 s erneut ausgeben, die Brücke dedupliziert)
        self.stand = None
        self.aktion = None     # letztes Ergebnis eines Schreibauftrags (ohne Stand)
        self.fehler = None     # letzter Fehler des Macs beim Lesen im Takt
        try:
            d = json.loads(datei.read_text("utf-8"))
            self.stand, self.aktion = d.get("stand"), d.get("aktion")
        except Exception:
            pass

    def _sichern(self) -> None:
        with self.datei_sperre:   # zwei gleichzeitige Meldungen schreiben sonst dieselbe .neu-Datei
            self._sichern_ohne_sperre()

    def _sichern_ohne_sperre(self) -> None:
        try:
            zwischen = self.datei.with_suffix(".neu")
            zwischen.write_text(json.dumps({"stand": self.stand, "aktion": self.aktion}, ensure_ascii=False), "utf-8")
            os.replace(zwischen, self.datei)
        except Exception as fehler:
            log.warning("tenda.json nicht geschrieben: %s", fehler)

    async def befehl(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = json.loads((await request.read()).decode("utf-8"))
            art = str(daten.get("art") or "")
            if art not in TENDA_ARTEN:
                raise ValueError
            wert = str(daten.get("wert") or "")[:64]
        except Exception:
            return web.Response(status=400, text="ungueltig")
        # Nach einem Moduswechsel oder Connect fragt die Brücke erst nach ihrer Pause wieder ab (Test 20.11.2026): kurz auf sie warten.
        for _ in range(30):
            if self.kanal.bruecke.da():
                break
            await asyncio.sleep(0.5)
        else:
            return web.json_response({"ergebnis": "mac_nicht_verbunden"})
        kennung = f"t{time.time():.6f}"
        zukunft = asyncio.get_running_loop().create_future()
        self.warten[kennung] = zukunft
        # Höchstens ein offener Auftrag je Art; ein neuer löst einen noch nicht abgeholten gleicher Art ab.
        auftrag = {"art": art, "wert": wert, "kennung": kennung}
        # Ein noch nicht abgeholter Auftrag derselben Art gilt als abgelöst (Frank hat neu gewählt) und wird nie mehr ausgegeben.
        self.abgeloest.update(a.get("kennung") for a in self.kanal.tenda_auftraege if a.get("art") == art)
        self.kanal.tenda_auftraege = [a for a in self.kanal.tenda_auftraege if a.get("art") != art][-4:]
        self.kanal.tenda_auftraege.append(auftrag)
        self.kanal.befehl.set()
        ende = time.monotonic() + (40 if art in ("lesen", "zugang") else 25)
        ausgaben = 1
        try:
            # Ging der Auftrag an eine tote Abfrage (Brücke gerade neu gestartet, Netz kurz weg), fehlt die Empfangsquittung:
            # nach 8 s erneut ausgeben. Die Brücke führt jede Kennung höchstens einmal aus, also nie ein doppelter Schreibvorgang.
            while True:
                rest = ende - time.monotonic()
                if rest <= 0:
                    raise asyncio.TimeoutError
                try:
                    return web.json_response(await asyncio.wait_for(asyncio.shield(zukunft), min(rest, 8)))
                except asyncio.TimeoutError:
                    if zukunft.done():
                        continue
                    if kennung in self.abgeloest:
                        return web.json_response({"ergebnis": "abgeloest", "kennung": kennung})
                    if kennung not in self.quittiert:
                        # Zweimal ohne Empfangsquittung: Die Brücke ist weg (Mac aus, Abfrage tot). Dann sofort melden, damit das
                        # Handy im Heim-WLAN selbst einspringt, statt 45 s zu warten.
                        # Nur beim Lesen: Ein Schreibauftrag, der doch noch ankam, darf nie zusätzlich vom Handy ausgeführt werden.
                        if ausgaben >= 2 and (art in ("lesen", "zugang") or kennung not in self.kanal.tenda_ausgegeben):
                            return web.json_response({"ergebnis": "mac_nicht_verbunden", "kennung": kennung})
                        if auftrag not in self.kanal.tenda_auftraege:
                            self.kanal.tenda_auftraege.append(auftrag)
                            self.kanal.befehl.set()
                        ausgaben += 1
        except asyncio.TimeoutError:
            # Nie abgeholt: Die Brücke ist weg, das Handy darf selbst schalten. Abgeholt ohne Ergebnis: unklar, nie zusätzlich schalten.
            if kennung not in self.kanal.tenda_ausgegeben:
                return web.json_response({"ergebnis": "mac_nicht_verbunden", "kennung": kennung})
            return web.json_response({"ergebnis": "keine_rueckmeldung" if art in ("lesen", "zugang") else "unklar", "kennung": kennung})
        finally:
            # Auch eine erneut eingereihte Kopie entfernen: Sie darf nach dem Ende nie mehr ausgegeben werden.
            self.kanal.tenda_auftraege = [a for a in self.kanal.tenda_auftraege if a.get("kennung") != kennung]
            self.kanal.tenda_ausgegeben.discard(kennung)
            self.warten.pop(kennung, None)
            self.quittiert.discard(kennung)
            self.abgeloest.discard(kennung)

    async def melden(self, request: web.Request) -> web.Response:
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        roh = await request.read()
        if len(roh) > 64_000:
            return web.Response(status=413, text="zu gross")
        try:
            daten = json.loads(roh.decode("utf-8"))
            if not isinstance(daten, dict):
                raise ValueError
        except Exception:
            return web.Response(status=400, text="ungueltig")
        if isinstance(daten.get("stand"), dict):
            self.stand = daten["stand"]
            self.fehler = None
        elif daten.get("fehler") and not daten.get("kennung"):
            self.fehler = {"text": str(daten["fehler"])[:300], "art": str(daten.get("art") or ""), "zeit": int(time.time())}
        if daten.get("aktion"):
            self.aktion = {k: daten.get(k) for k in ("kennung", "aktion", "wert", "ergebnis", "text", "wieder_online")} | {"zeit": int(time.time())}
        if isinstance(daten.get("stand"), dict) or daten.get("aktion"):
            await asyncio.to_thread(self._sichern)
        zukunft = self.warten.get(str(daten.get("kennung") or ""))
        if daten.get("empfangen"):
            if zukunft is not None:   # nur für noch wartende Aufträge, sonst wüchse die Menge mit späten Quittungen
                self.quittiert.add(str(daten.get("kennung") or ""))
            return web.json_response({"ok": True})
        if zukunft is not None and not zukunft.done():
            if daten.get("angenommen"):
                zukunft.set_result({"ergebnis": "angenommen", "kennung": daten.get("kennung")})
            else:
                zukunft.set_result({k: daten.get(k) for k in ("ergebnis", "text", "art", "stand") if k in daten})
        return web.json_response({"ok": True})

    async def holen(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.json_response({}, status=404)
        jetzt = int(time.time())
        return web.json_response({"stand": self.stand, "alter_s": jetzt - int(self.stand.get("zeit", 0)) if self.stand else None,
                                  "aktion": self.aktion, "fehler": self.fehler, "mac_da": self.kanal.bruecke.da()})


DIALOGE_DATEI = ZUSTAND.with_name("rechnerdialoge.json")
DIALOGE_HOECHSTENS = 20
DIALOG_SCHUTZ = {"", "kennwort", "system", "kennwort_app", "uac"}
TUNNEL_ADRESSE = re.compile(r"^10\.8\.0\.\d{1,3}$")


class RechnerDialoge:
    """Bestätigungsdialoge auf Franks Rechnern (Elfte Aufgabe). Die Dialogwächter (Mac: werkzeuge/mac-fernsteuerung/dialogwaechter.swift,
    Windows: werkzeuge/windows-fernsteuerung/dialogwaechter.py, Server: OpenLauncherServer/bruecke/dialogwaechter.py) melden mit
    POST /pc/dialoge je Rechner den VOLLSTÄNDIGEN Stand (Zustand, keine Ereignisse) samt Lebenszeichen alle puls_s Sekunden. Der Rechner
    heißt nach seiner Tunnel-Adresse (10.8.0.x): Daran ordnet Jarvis ihn seinem Fernwartungsziel zu. Jede Änderung geht als
    {"signal": "rechnerdialoge", "rechner": [...]} an alle verbundenen Geräte, beim Verbinden der aktuelle Stand; ohne Warteschlange,
    sonst sagte ein Gerät nach einem Funkloch einen längst geschlossenen Dialog an. Bleibt das Lebenszeichen über drei Pulse aus,
    gilt der Rechner als „nicht erreichbar“ (Stand unbekannt, nicht „geschlossen“). POST /geraet/dialog-antwort (Handy, Tablet):
    Frank hat Ja (Fernwartung geöffnet) oder Nein gewählt; das schließt die Rückfrage auf allen Geräten. Der Dialog am Rechner bleibt
    davon unberührt. Verschwindet ein Dialog am Rechner, fällt auch seine Antwort weg. POST /geraet/dialog-still: Ja ist getippt, die
    Verbindung aber noch nicht da; die anderen Geräte verstummen, die Rückfrage bleibt offen.
    Nur Auftragsdialoge (Franks Vorgabe vom 16.12.2026): An die Geräte geht ein Dialog nur, wenn er aufging, während auf diesem Rechner
    ein Auftrag von Handy oder Tablet lief (PcBruecke.fern_aktiv); dann bleibt er gemeldet, bis er schließt. Was Frank am Rechner
    selbst öffnet, bleibt still. Der Server hat keinen Platz davor: Seine Dialoge gehen immer durch."""

    def __init__(self, relay, pc=None, datei: Path = DIALOGE_DATEI):
        self.relay = relay
        self.pc = pc
        self.datei = datei
        self.rechner = {}      # adresse -> {adresse, name, system, gesperrt, ax, puls_s, dialoge, zeit} (Rohstand des Wächters)
        self.antworten = {}    # adresse -> {dialog-id: "ja" | "nein"}
        # adresse -> {dialog-id: zuletzt gesehen}: schon bewertete Dialoge bzw. die davon freigegebenen (während eines Handy-Auftrags
        # aufgegangen). Fehlt einer kurz (Wächter neu gestartet, Funkloch), bleibt seine Bewertung so lange wie die Erreichbarkeit.
        self.gesehen = {}
        self.freigabe = {}
        self.erreichbar = {}   # adresse -> zuletzt gemeldete Erreichbarkeit
        self._schreibsperre = asyncio.Lock()
        try:
            d = json.loads(datei.read_text("utf-8"))
            self.rechner, self.antworten = d.get("rechner") or {}, d.get("antworten") or {}
            jetzt = time.time()
            # Ältere Fassung: Listen statt Zeiten.
            self.gesehen, self.freigabe = ({a: (dict.fromkeys(w, jetzt) if isinstance(w, list) else dict(w)) for a, w in (d.get(f) or {}).items()}
                                           for f in ("gesehen", "freigabe"))
        except Exception:
            pass

    async def _sichern(self) -> None:
        """Inhalt in der Ereignisschleife erzeugen (dort ändern sich die Daten), schreiben im Thread, nie zwei Schreiber zugleich."""
        inhalt = json.dumps({"rechner": self.rechner, "antworten": self.antworten, "gesehen": self.gesehen, "freigabe": self.freigabe},
                            ensure_ascii=False)

        def schreiben():
            zwischen = self.datei.with_suffix(".neu")
            zwischen.write_text(inhalt, "utf-8")
            os.replace(zwischen, self.datei)
        async with self._schreibsperre:
            try:
                await asyncio.to_thread(schreiben)
            except Exception as fehler:
                log.warning("rechnerdialoge.json nicht geschrieben: %s", fehler)

    def _ist_erreichbar(self, r: dict, jetzt: float) -> bool:
        return jetzt - float(r.get("zeit") or 0) <= 3 * max(10, int(r.get("puls_s") or 30)) + 5

    def _sichtbar(self, adresse: str) -> list:
        """Die Dialoge, die die Geräte von diesem Rechner sehen: nur freigegebene (siehe Klassenkopf)."""
        frei = self.freigabe.get(adresse) or {}
        return [d for d in (self.rechner.get(adresse) or {}).get("dialoge") or [] if d["id"] in frei]

    def _bewerten(self, adresse: str, r: dict) -> bool:
        """Neu aufgegangene Dialoge einmal bewerten: freigeben, wenn gerade ein Handy-Auftrag auf diesem Rechner läuft. Eine
        Bewertung gilt, bis der Dialog länger fehlt, als der Rechner als erreichbar gilt; ein danach wieder geöffnetes Fenster
        wird neu bewertet. True = die Menge der bewerteten oder freigegebenen Dialoge hat sich geändert (dann sichern)."""
        jetzt = time.time()
        halten = 3 * max(10, int(r.get("puls_s") or 30)) + 5
        offen = [d["id"] for d in r.get("dialoge") or []]
        gesehen = dict(self.gesehen.get(adresse) or {})
        frei = dict(self.freigabe.get(adresse) or {})
        vorher = (set(gesehen), set(frei))
        neu = [d for d in r.get("dialoge") or [] if d["id"] not in gesehen]
        durch = [d["id"] for d in neu if r.get("system") == "server" or (self.pc is not None and self.pc.fern_aktiv(
            str(r.get("name") or ""), str(r.get("system") or ""), jetzt - d["alter_s"] if "alter_s" in d else None))]
        if neu:
            frei.update(dict.fromkeys(durch, jetzt))
            log.info("Dialoge %s (%s): %d neu, davon %d während eines Handy-Auftrags aufgegangen (gehen an die Geräte)",
                     adresse, r.get("name"), len(neu), len(durch))
        for i in offen:
            gesehen[i] = jetzt
            if i in frei:
                frei[i] = jetzt
        self.gesehen[adresse] = {i: t for i, t in gesehen.items() if jetzt - t <= halten}
        self.freigabe[adresse] = {i: t for i, t in frei.items() if jetzt - t <= halten}
        return vorher != (set(self.gesehen[adresse]), set(self.freigabe[adresse]))

    def stand(self) -> dict:
        jetzt = time.time()
        liste = []
        for adresse, r in sorted(self.rechner.items()):
            antworten = self.antworten.get(adresse) or {}
            liste.append({**{k: v for k, v in r.items() if k != "dialoge"}, "alter_s": int(jetzt - float(r.get("zeit") or 0)),
                          "erreichbar": self._ist_erreichbar(r, jetzt),
                          "dialoge": [{**d, **({"antwort": antworten[d["id"]]} if d["id"] in antworten else {})} for d in self._sichtbar(adresse)]})
        # folge: Die Geräte verarbeiten Signale parallel; ein älterer Stand darf einen neueren nicht überschreiben.
        return {"signal": "rechnerdialoge", "folge": time.time_ns() // 1000, "rechner": liste}

    async def _verteilen(self) -> None:
        self.erreichbar = {a: self._ist_erreichbar(r, time.time()) for a, r in self.rechner.items()}
        await self.relay.an_alle(self.stand())

    async def nachreichen(self, geraet) -> None:
        if self.rechner:
            await geraet.sende(self.stand())

    @staticmethod
    def _text(wert, laenge: int) -> str:
        return str(wert or "").replace("\n", " ").strip()[:laenge]

    async def melden(self, request: web.Request) -> web.Response:
        """POST /pc/dialoge (Dialogwächter): {"adresse", "name", "system", "gesperrt", "ax", "puls_s", "dialoge": [...]}."""
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        roh = await request.read()
        if len(roh) > 64_000:
            return web.Response(status=413, text="zu gross")
        try:
            daten = json.loads(roh.decode("utf-8"))
            adresse = str(daten.get("adresse") or "")
            if not TUNNEL_ADRESSE.match(adresse) or not isinstance(daten.get("dialoge"), list):
                raise ValueError
            dialoge = []
            for d in daten["dialoge"][:DIALOGE_HOECHSTENS]:
                if not isinstance(d, dict) or not str(d.get("id") or "").strip():
                    raise ValueError
                schutz = str(d.get("schutz") or "")
                dialoge.append({"id": self._text(d["id"], 80), "programm": self._text(d.get("programm"), 80),
                                "titel": self._text(d.get("titel"), 120), "hinweis": self._text(d.get("hinweis"), 200),
                                "beschreibung": self._text(d.get("beschreibung"), 160), "schutz": schutz if schutz in DIALOG_SCHUTZ else "system",
                                **({"alter_s": max(0, int(d["alter_s"]))} if d.get("alter_s") is not None else {})})
            puls_s = min(300, max(10, int(daten.get("puls_s") or 30)))
        except Exception:
            return web.Response(status=400, text="ungueltig")
        neu = {"adresse": adresse, "name": self._text(daten.get("name"), 60), "system": self._text(daten.get("system"), 20),
               "gesperrt": bool(daten.get("gesperrt")), "ax": daten.get("ax") is not False,
               "puls_s": puls_s, "dialoge": dialoge}
        alt = self.rechner.get(adresse) or {}
        vorher = ({k: v for k, v in alt.items() if k not in ("zeit", "dialoge")}, self._sichtbar(adresse))
        self.rechner[adresse] = {**neu, "zeit": time.time()}
        listen_neu = self._bewerten(adresse, neu)
        # Das Alter zählt nur für die Bewertung: Im Stand wäre es mit jedem Lebenszeichen eine Änderung.
        for d in dialoge:
            d.pop("alter_s", None)
        # Verteilt wird nur, was die Geräte sehen: Ein still übergangener Dialog löst kein Signal aus.
        geaendert = vorher != ({k: v for k, v in neu.items() if k != "dialoge"}, self._sichtbar(adresse)) or not self.erreichbar.get(adresse, False)
        # Antworten nur für Dialoge behalten, die noch offen sind: Ein neu geöffnetes Fenster wird wieder gemeldet.
        offen = {d["id"] for d in self._sichtbar(adresse)}
        antworten = {i: w for i, w in (self.antworten.get(adresse) or {}).items() if i in offen}
        if antworten != (self.antworten.get(adresse) or {}):
            self.antworten[adresse] = antworten
            geaendert = True
        if geaendert:
            log.info("Dialoge %s (%s): %d offen, %d davon an die Geräte", adresse, neu["name"], len(dialoge), len(offen))
            await self._sichern()
            await self._verteilen()
        elif listen_neu:
            await self._sichern()
        return web.json_response({"ok": True})

    async def antwort(self, request: web.Request) -> web.Response:
        """POST /geraet/dialog-antwort (Handy, Tablet): {"adresse", "ids": [...], "wahl": "ja" | "nein"}."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            daten = json.loads((await request.read()).decode("utf-8"))
            adresse, wahl, ids = str(daten.get("adresse") or ""), str(daten.get("wahl") or ""), daten.get("ids")
            if not TUNNEL_ADRESSE.match(adresse) or wahl not in ("ja", "nein") or not isinstance(ids, list) or len(ids) > DIALOGE_HOECHSTENS:
                raise ValueError
        except Exception:
            return web.Response(status=400, text="ungueltig")
        offen = {d["id"] for d in self._sichtbar(adresse)}
        treffer = [str(i) for i in ids if str(i) in offen]
        if treffer:
            self.antworten.setdefault(adresse, {}).update({i: wahl for i in treffer})
            await self._sichern()
            await self._verteilen()
        return web.json_response({"ok": True, "erledigt": treffer})

    async def still(self, request: web.Request) -> web.Response:
        """POST /geraet/dialog-still (Handy, Tablet): {"adresse"}. Die anderen Geräte lesen die Rückfrage zu diesem Rechner nicht weiter
        vor. Ohne Warteschlange: Wer gerade nicht verbunden ist, spricht auch nicht."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        try:
            adresse = str(json.loads((await request.read()).decode("utf-8")).get("adresse") or "")
            if not TUNNEL_ADRESSE.match(adresse):
                raise ValueError
        except Exception:
            return web.Response(status=400, text="ungueltig")
        await self.relay.an_alle({"signal": "rechnerdialog_still", "adresse": adresse}, ausser=self.relay.geraete.get(geraet_kennung(request)))
        return web.json_response({"ok": True})

    async def holen(self, request: web.Request) -> web.Response:
        """GET /geraet/dialoge (Handy, Tablet): der aktuelle Stand, wie ihn das Signal trägt."""
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        return web.json_response(self.stand())

    async def waechter(self, _anwendung) -> None:
        """Erreichbarkeit nachhalten: Bleibt ein Wächter aus, erfahren die Geräte es, ohne dass er sich meldet."""
        async def runde():
            while True:
                await asyncio.sleep(15)
                try:
                    jetzt = time.time()
                    if any(self._ist_erreichbar(r, jetzt) != self.erreichbar.get(a, False) for a, r in self.rechner.items()):
                        await self._verteilen()
                except Exception as fehler:
                    log.warning("Dialog-Wächter: %s", fehler)
        _aufgaben.add(t := asyncio.create_task(runde()))
        t.add_done_callback(_aufgaben.discard)


UZ_DATEI = ZUSTAND.with_name("updatezentrale.json")
UZ_ARTEN = {"pruefen", "unkritisch", "kritisch", "einzeln", "manuell"}  # einzeln, manuell: nur das Programm mit „id“ (manuell auch ohne offenes Update)
CLI_ARTEN = {"cli_aufraeumen", "cli_einstellung"}  # Programmier-CLI aufräumen (Mac-Zentrale), gehen nur an die Brücke


class UpdateZentraleStand:
    """Mac-Update-Zentrale (Updater-Zentrale macOS über die Mac-Brücke). POST /geraet/updatezentrale-befehl (Handy, Tablet):
    pruefen, unkritisch, kritisch, einzeln (nur das Programm „id“) oder manuell (Werkzeug „id“, auch ohne offenes Update); wartet nur auf die Empfangsquittung der Brücke (ein Lauf dauert Minuten), gibt einen
    unquittierten Auftrag nach 8 s noch einmal aus (die Brücke führt jede Kennung höchstens einmal aus). Abgeholt ohne Quittung
    heißt „unklar“ und wird nie erneut ausgegeben. Doppelte Installationen weist schon der Relay ab (laufender Vorgang im Stand
    oder ein angenommener, den der Mac noch nicht zeigt), endgültig die App selbst. POST /pc/updatezentrale (Mac): Stand,
    Quittung oder Fehler eines Auftrags. GET /geraet/updatezentrale: Stand mit Alter, ob die Brücke da ist, offener Auftrag."""

    def __init__(self, kanal, pc=None, datei: Path = UZ_DATEI):
        self.kanal = kanal
        # Ein Update-Lauf vom Handy zählt wie ein Handy-Auftrag am Mac (PcBruecke.fern_aktiv): Seine Kennwort- und Ja/Nein-Dialoge
        # gehen als Fernwartungs-Rückfrage aufs Handy, bis die Zentrale den Vorgang als beendet meldet (höchstens FERN_OHNE_HOOK_S).
        self.pc = pc
        self.datei = datei
        self.warten = {}
        self.quittiert = set()
        self.stand = None
        self.app = False
        self.empfangen = 0
        self.offen = None      # zuletzt angenommener Auftrag {kennung, art, zeit}
        self.fehler = None     # Fehler der Brücke zu einem Auftrag {kennung, text, zeit}
        self.cli = None        # Programmier-CLI aufräumen: Schalter, Intervall, letzter Lauf, offene Sitzungen (vom Mac)
        self.cli_empfangen = 0
        try:
            d = json.loads(datei.read_text("utf-8"))
            self.stand, self.app, self.empfangen = d.get("stand"), bool(d.get("app")), int(d.get("empfangen") or 0)
            self.cli, self.cli_empfangen = d.get("cli"), int(d.get("cli_empfangen") or 0)
        except Exception:
            pass

    def _sichern(self) -> None:
        try:
            zwischen = self.datei.with_suffix(".neu")
            zwischen.write_text(json.dumps({"stand": self.stand, "app": self.app, "empfangen": self.empfangen,
                                               "cli": self.cli, "cli_empfangen": self.cli_empfangen}, ensure_ascii=False), "utf-8")
            os.replace(zwischen, self.datei)
        except Exception as fehler:
            log.warning("updatezentrale.json nicht geschrieben: %s", fehler)

    def _laeuft(self) -> str | None:
        """Text, wenn am Mac gerade ein Vorgang läuft oder ein angenommener Auftrag noch nicht im Stand angekommen ist."""
        jetzt = int(time.time())
        v = (self.stand or {}).get("vorgang") or {}
        if self.app and jetzt - self.empfangen < 90 and v.get("phase") == "laeuft":
            return v.get("text") or "Am Mac läuft bereits ein Vorgang."
        angekommen = {v.get("kennung"), v.get("angehaengt"), ((self.stand or {}).get("abgewiesen") or {}).get("kennung")}
        if self.offen and jetzt - self.offen["zeit"] < 60 and self.offen["kennung"] not in angekommen:
            return "Ein Auftrag ist gerade unterwegs zum Mac."
        return None

    async def befehl(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.Response(status=404, text="Not found")
        zusatz = {}
        try:
            rumpf = json.loads((await request.read()).decode("utf-8"))
            art = str(rumpf.get("art") or "")
            if art not in UZ_ARTEN | CLI_ARTEN:
                raise ValueError
            if art == "cli_einstellung":
                automatik, stunden = rumpf.get("automatik"), rumpf.get("stunden")
                if automatik is not None and not isinstance(automatik, bool):
                    raise ValueError
                if stunden is not None and (isinstance(stunden, bool) or not isinstance(stunden, int) or not 1 <= stunden <= 24):
                    raise ValueError
                if automatik is None and stunden is None:
                    raise ValueError
                zusatz = {"automatik": automatik, "stunden": stunden}
            if art in ("einzeln", "manuell"):
                pid = rumpf.get("id")
                if not isinstance(pid, str) or not pid.strip() or len(pid) > 120:
                    raise ValueError
                zusatz = {"id": pid.strip()}
                if art == "manuell":  # Franks Ja am Handy; ohne es weist der Mac CLI-kritische Werkzeuge ab
                    zusatz["bestaetigt"] = rumpf.get("bestaetigt") is True
        except Exception:
            return web.Response(status=400, text="ungueltig")
        for _ in range(20):
            if self.kanal.bruecke.da():
                break
            await asyncio.sleep(0.5)
        else:
            return web.json_response({"ergebnis": "mac_nicht_verbunden"})
        if art in CLI_ARTEN:
            if art == "cli_aufraeumen" and (self.cli or {}).get("laeuft") and int(time.time()) - self.cli_empfangen < 600:
                return web.json_response({"ergebnis": "laeuft_bereits", "text": "Das Aufräumen läuft bereits."})
        else:
            laeuft = self._laeuft()
            if laeuft and (art != "pruefen" or ((self.stand or {}).get("vorgang") or {}).get("art") != "pruefen"):
                return web.json_response({"ergebnis": "laeuft_bereits", "text": laeuft})
        kennung = f"u{time.time():.6f}"
        zukunft = asyncio.get_running_loop().create_future()
        self.warten[kennung] = zukunft
        auftrag = {"art": art, "kennung": kennung, **zusatz}
        if art not in CLI_ARTEN:
            self.offen = {"kennung": kennung, "art": art, "zeit": int(time.time())}
        self.kanal.uz_auftraege.append(auftrag)
        self.kanal.befehl.set()
        ende = time.monotonic() + 20
        try:
            while True:
                rest = ende - time.monotonic()
                if rest <= 0:
                    raise asyncio.TimeoutError
                try:
                    await asyncio.wait_for(asyncio.shield(zukunft), min(rest, 8))
                    if self.pc is not None and art in UZ_ARTEN and art != "pruefen":
                        self.pc._fern_merken("UZ" + kennung, system="mac", abholung=True)
                    return web.json_response({"ergebnis": "angenommen", "kennung": kennung})
                except asyncio.TimeoutError:
                    if zukunft.done():
                        continue
                    # Nur nie Abgeholtes erneut ausgeben: Abgeholt ohne Quittung bleibt „unklar“ (nie doppelt installieren).
                    if kennung not in self.quittiert and kennung not in self.kanal.uz_ausgegeben and auftrag not in self.kanal.uz_auftraege:
                        self.kanal.uz_auftraege.append(auftrag)
                        self.kanal.befehl.set()
        except asyncio.TimeoutError:
            if kennung not in self.kanal.uz_ausgegeben:
                if art not in CLI_ARTEN:
                    self.offen = None
                return web.json_response({"ergebnis": "mac_nicht_verbunden", "kennung": kennung})
            return web.json_response({"ergebnis": "unklar", "kennung": kennung})
        finally:
            self.kanal.uz_auftraege = [a for a in self.kanal.uz_auftraege if a.get("kennung") != kennung]
            self.kanal.uz_ausgegeben.discard(kennung)
            self.warten.pop(kennung, None)
            self.quittiert.discard(kennung)

    async def melden(self, request: web.Request) -> web.Response:
        if not darf_pc(request):
            return web.Response(status=404, text="Not found")
        roh = await request.read()
        if len(roh) > 200_000:
            return web.Response(status=413, text="zu gross")
        try:
            daten = json.loads(roh.decode("utf-8"))
            if not isinstance(daten, dict):
                raise ValueError
        except Exception:
            return web.Response(status=400, text="ungueltig")
        kennung = str(daten.get("kennung") or "")
        if isinstance(daten.get("stand"), dict):
            self.stand, self.app, self.empfangen = daten["stand"], bool(daten.get("app")), int(time.time())
            await asyncio.to_thread(self._sichern)
            v = self.stand.get("vorgang") or {}
            if self.pc is not None and v.get("phase") != "laeuft":
                for k in (v.get("kennung"), v.get("angehaengt")):
                    if k and ("UZ" + str(k)).upper() in self.pc.fern:
                        self.pc._fern_merken("UZ" + str(k), stand="fertig")
        if isinstance(daten.get("cli"), dict):
            self.cli, self.cli_empfangen = daten["cli"], int(time.time())
            await asyncio.to_thread(self._sichern)
        if daten.get("fehler") and kennung:
            self.fehler = {"kennung": kennung, "text": str(daten["fehler"])[:300], "zeit": int(time.time())}
        if daten.get("empfangen"):
            zukunft = self.warten.get(kennung)
            if zukunft is not None:
                self.quittiert.add(kennung)
                if not zukunft.done():
                    zukunft.set_result(True)
        return web.json_response({"ok": True})

    async def holen(self, request: web.Request) -> web.Response:
        if not darf_handy(request):
            return web.json_response({}, status=404)
        return web.json_response({"stand": self.stand, "app": self.app, "alter_s": int(time.time()) - self.empfangen if self.stand else None,
                                  "mac_da": self.kanal.bruecke.da(), "offen": self.offen, "fehler": self.fehler,
                                  "cli": self.cli, "cli_alter_s": int(time.time()) - self.cli_empfangen if self.cli else None})


class AblageAbgleich:
    """Zwei Instanzen: die gemeinsame Ablage aller Jarvis-Versionen (Vorgabe) und der Geraeteabgleich zwischen Handy und Tablet
    (eigener Ordner, eigene Arten, eigenes Signal, Wege unter /j/<Geheimnis>/abgleich): Die Rechner-Versionen sehen dessen Dokumente nie."""

    def __init__(self, relay: Relay, ordner: Path = ABLAGE_ORDNER, arten=ABLAGE_ARTEN, signal: str = "ablage", frist_s: int = ABLAGE_FRIST_S):
        self.relay = relay
        self.frist_s = frist_s
        self.ordner = ordner
        self.arten = arten
        self.signal = signal
        self.blobs = ordner / "blobs"
        self.blobs.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(ordner / "ablage.db")
        self.db.execute("PRAGMA journal_mode=WAL")
        # Kein fsync je Dokument im Event-Loop. Bei einem Stromausfall gingen nur die letzten Aenderungen verloren, und die senden die Geraete dann neu.
        self.db.execute("PRAGMA synchronous=NORMAL")
        self.db.execute("""CREATE TABLE IF NOT EXISTS docs (art TEXT, id TEXT, daten TEXT, geaendert INTEGER, geloescht INTEGER,
                           von TEXT, stand INTEGER, PRIMARY KEY (art, id))""")
        self.db.execute("CREATE INDEX IF NOT EXISTS docs_stand ON docs (stand)")
        # Kennung dieses Speichers: Die Geraete erkennen daran zuverlaessig, dass er neu aufgesetzt oder aus einem Backup geholt wurde.
        self.db.execute("CREATE TABLE IF NOT EXISTS meta (name TEXT PRIMARY KEY, wert TEXT)")
        self.db.execute("INSERT OR IGNORE INTO meta (name, wert) VALUES ('instanz', ?)", (uuid.uuid4().hex,))
        self.db.commit()
        self.instanz = self.db.execute("SELECT wert FROM meta WHERE name = 'instanz'").fetchone()[0]
        self.warter = []  # (Name der wartenden Version, Future)
        self.anwesend = {}  # Name der Version -> Zeit der letzten Benutzung (ms); nur im Speicher, nach einem Neustart melden sich die Geraete binnen einer Minute neu

    async def anwesenheit(self, request: web.Request) -> web.Response:
        """Welches Geraet benutzt Frank gerade? Das zuletzt benutzte innerhalb der Frist, sonst das Handy. Bestimmt, wo eine faellige Erinnerung erscheint."""
        if not self.relay.passt(request.match_info["geheimnis"]):
            return web.Response(status=404, text="Not found")
        geraet = request.query.get("geraet", "").strip()[:40]
        jetzt = int(time.time() * 1000)
        if geraet and request.query.get("aktiv") == "1":
            self.anwesend[geraet] = jetzt
        frisch = {n: z for n, z in self.anwesend.items() if jetzt - z <= ANWESEND_FRIST_MS}
        # Eindeutig, auch wenn zwei Geraete in derselben Minute benutzt wurden: Ein gerade bedienter Rechner geht vor, das Handy liegt dann meist nur daneben.
        mobil = {g.ablage_name for g in self.relay.geraete.values()}   # Handy und Tablet zaehlen nicht als Rechner
        rechner = {n: z for n, z in frisch.items() if n not in mobil and jetzt - z <= ANWESEND_KURZ_MS}
        ziel = max(rechner, key=rechner.get) if rechner else (max(frisch, key=frisch.get) if frisch else ABLAGE_HANDY)
        return web.json_response({"ziel": ziel, "geraete": frisch}, dumps=lambda d: json.dumps(d, ensure_ascii=False))

    def _stand(self) -> int:
        return self.db.execute("SELECT COALESCE(MAX(stand), 0) FROM docs").fetchone()[0]

    def _pfad(self, sha: str) -> Path:
        return self.blobs / sha

    @staticmethod
    def _dateien(daten: dict) -> list:
        """Alle Inhalte, die ein Dokument braucht: der Text und die Anhaenge."""
        shas = [daten.get("text_sha")] + [a.get("sha256") for a in daten.get("anhaenge") or [] if isinstance(a, dict)]
        return [s for s in shas if isinstance(s, str) and s]

    def _melden(self, von: str, stand: int, art: str = "") -> None:
        """Alle anderen Versionen wecken, nie die Quelle selbst."""
        rest = []
        for name, warten in self.warter:
            if name == von:
                rest.append((name, warten))
            elif not warten.done():
                warten.set_result(True)
        self.warter = rest
        # Handy und Tablet haengen an der WebSocket statt am Long-Polling: Signal an alle ausser der Quelle.
        # Wer gerade nicht verbunden ist, gleicht beim naechsten Verbinden ohnehin ab.
        # Die Art reist mit: Der Geraeteabgleich hat zwei Schleifen (App-Daten, Gedaechtnis), geweckt wird nur die betroffene.
        _im_hintergrund(self.relay.an_alle({"signal": self.signal, "stand": stand, "art": art}, ausser=self.relay.zu_ablage_name(von)))

    async def aenderungen(self, request: web.Request) -> web.Response:
        if not self.relay.passt(request.match_info["geheimnis"]):
            return web.Response(status=404, text="Not found")
        try:
            seit = max(0, int(request.query.get("seit", "0")))
            warten = min(ABLAGE_WARTEN_S, max(0, int(request.query.get("warten", "0"))))
        except ValueError:
            return web.Response(status=400, text="Zahl erwartet")
        geraet = request.query.get("geraet", "")[:40]
        # Ein Stand aus der Zukunft heisst: Der Speicher wurde neu aufgesetzt. Dann alles von vorn.
        neuaufbau = seit > self._stand()
        if neuaufbau:
            seit = 0
        # Gewartet wird nur, wenn gar nichts Neues da ist. Auch eigene Dokumente kommen sofort: Beim Weiterblaettern oder nach einem Neuaufbau kostete sonst jede Seite 25 s.
        if warten and self.db.execute("SELECT 1 FROM docs WHERE stand > ? LIMIT 1", (seit,)).fetchone() is None:
            zukunft = asyncio.get_running_loop().create_future()
            eintrag = (geraet, zukunft)
            self.warter.append(eintrag)
            try:
                await asyncio.wait_for(zukunft, warten)
            except asyncio.TimeoutError:
                pass
            finally:
                if eintrag in self.warter:
                    self.warter.remove(eintrag)
        # Die gespeicherten Daten gehen ungeparst durch: Das spart Zeit im Event-Loop und Speicher.
        teile = []
        groesse = 0
        letzter = 0
        mehr = False
        for z in self.db.execute("SELECT art, id, daten, geaendert, geloescht, von, stand FROM docs WHERE stand > ? ORDER BY stand", (seit,)):
            if len(teile) >= ABLAGE_SEITE or (teile and groesse + len(z[2]) > ABLAGE_SEITE_BYTES):
                mehr = True
                break
            groesse += len(z[2])
            letzter = z[6]
            teile.append('{"art":%s,"id":%s,"daten":%s,"geaendert":%d,"geloescht":%s,"von":%s,"stand":%d}' % (
                json.dumps(z[0]), json.dumps(z[1]), z[2], z[3], "true" if z[4] else "false", json.dumps(z[5], ensure_ascii=False), z[6]))
        # Bei einer Teilantwort ist der Stand der des letzten Dokuments: Der naechste Abruf macht genau dort weiter.
        kopf = json.dumps({"stand": letzter if mehr else self._stand(), "neuaufbau": neuaufbau, "mehr": mehr, "instanz": self.instanz})
        return web.Response(text=kopf[:-1] + ',"docs":[' + ",".join(teile) + "]}", content_type="application/json")

    async def doc(self, request: web.Request) -> web.Response:
        art, kennung = request.match_info["art"], request.match_info["id"]
        if not self.relay.passt(request.match_info["geheimnis"]):
            return web.Response(status=404, text="Not found")
        if art not in self.arten or not ABLAGE_ID.match(kennung):
            return web.Response(status=400, text="Art oder Kennung ungueltig")
        try:
            rumpf = await request.json()
            geaendert = int(rumpf["geaendert"])
            geloescht = bool(rumpf.get("geloescht"))
            daten = rumpf.get("daten") or {}
            von = str(rumpf["von"]).strip()[:40]
            assert isinstance(daten, dict) and von
        except web.HTTPException:
            raise  # Zu gross (413) ist etwas anderes als unvollstaendig.
        except Exception:
            return web.Response(status=400, text="Dokument unvollstaendig")
        geaendert = min(geaendert, int(time.time() * 1000))
        zeile = self.db.execute("SELECT geaendert, daten, geloescht FROM docs WHERE art = ? AND id = ?", (art, kennung)).fetchone()
        if zeile is not None and zeile[0] >= geaendert:
            # Dieselbe Fassung noch einmal (die Antwort ging unterwegs verloren): Sie ist angekommen, kein Konflikt.
            gleich = zeile[0] == geaendert and bool(zeile[2]) == geloescht and json.loads(zeile[1]) == ({} if geloescht else daten)
            # Abgelehnt: die juengere Fassung gleich mitgeben, damit das Geraet nicht deshalb alles neu holen muss.
            doc = {"art": art, "id": kennung, "daten": json.loads(zeile[1]), "geaendert": zeile[0], "geloescht": bool(zeile[2])}
            return web.json_response({"uebernommen": gleich, "stand": self._stand(), "doc": None if gleich else doc}, dumps=lambda d: json.dumps(d, ensure_ascii=False))
        if not geloescht:
            shas = self._dateien(daten)
            if any(not ABLAGE_SHA.match(s) for s in shas):
                return web.Response(status=400, text="Pruefsumme ungueltig")
            # Die Kennungen landen auf den Geraeten in Dateipfaden.
            if any(not isinstance(a, dict) or not ABLAGE_ID.match(str(a.get("id", ""))) for a in daten.get("anhaenge") or []):
                return web.Response(status=400, text="Anhang ungueltig")
            fehlend = sorted({s for s in shas if not self._pfad(s).is_file()})
            if fehlend:
                return web.json_response({"fehlend": fehlend}, status=409)
            # Wieder gebraucht: Das Aufraeumen darf sie jetzt nicht mehr entfernen, auch wenn es gerade laeuft.
            for s in set(shas):
                os.utime(self._pfad(s))
        # Ab jetzt nicht mehr gebraucht: Die 30 Tage bis zum Entfernen zaehlen ab diesem Moment, nicht ab dem Hochladen.
        if zeile is not None:
            for sha in set(self._dateien(json.loads(zeile[1]))) - set(() if geloescht else self._dateien(daten)):
                if ABLAGE_SHA.match(sha) and self._pfad(sha).is_file():
                    os.utime(self._pfad(sha))
        stand = self._stand() + 1
        self.db.execute("INSERT OR REPLACE INTO docs (art, id, daten, geaendert, geloescht, von, stand) VALUES (?, ?, ?, ?, ?, ?, ?)",
                        (art, kennung, json.dumps({} if geloescht else daten, ensure_ascii=False), geaendert, int(geloescht), von, stand))
        self.db.commit()
        log.info("Ablage: %s %s von %s, Stand %s%s", art, kennung, von, stand, " (geloescht)" if geloescht else "")
        self._melden(von, stand, art)
        return web.json_response({"uebernommen": True, "stand": stand})

    async def blob_ablegen(self, request: web.Request) -> web.Response:
        sha = request.match_info["sha"]
        if not self.relay.passt(request.match_info["geheimnis"]):
            return web.Response(status=404, text="Not found")
        if not ABLAGE_SHA.match(sha):
            return web.Response(status=400, text="Pruefsumme ungueltig")
        return await strom_ablegen(request, self._pfad(sha), sha, ABLAGE_MAX_DATEI)

    async def blob_holen(self, request: web.Request) -> web.StreamResponse:
        sha = request.match_info["sha"]
        if not self.relay.passt(request.match_info["geheimnis"]) or not ABLAGE_SHA.match(sha) or not self._pfad(sha).is_file():
            return web.Response(status=404, text="Not found")
        return web.FileResponse(self._pfad(sha), headers={"Content-Type": "application/octet-stream"})

    def aufraeumen(self) -> None:
        # Laeuft im eigenen Faden, deshalb eine eigene Verbindung: Alle Dokumente zu parsen, hielte sonst den Event-Loop an.
        verbindung = sqlite3.connect(self.ordner / "ablage.db")
        try:
            benutzt = set()
            for (daten,) in verbindung.execute("SELECT daten FROM docs WHERE geloescht = 0"):
                benutzt.update(self._dateien(json.loads(daten)))
        finally:
            verbindung.close()
        grenze = time.time() - self.frist_s
        weg = 0
        for datei in self.blobs.iterdir():
            try:
                alt = datei.stat().st_mtime < (time.time() - 86_400 if datei.name.startswith(".") else grenze)
                if alt and datei.name not in benutzt:
                    datei.unlink(missing_ok=True)
                    weg += 1
            except FileNotFoundError:
                continue  # Ein Upload ist gerade fertig geworden.
        if weg:
            log.info("Ablage: %s alte Dateien entfernt", weg)

    async def waechter(self, _: web.Application) -> None:
        async def lauf():
            while True:
                try:
                    await asyncio.get_running_loop().run_in_executor(None, self.aufraeumen)
                except Exception:
                    log.exception("Ablage aufraeumen")
                await asyncio.sleep(86_400)
        _im_hintergrund(lauf())


class Cortex:
    """Franks Langzeitgedächtnis für alle Jarvis-Versionen. Die Adresse in Cortex ist fest, nie aus der Anfrage."""
    # Brain-API (suchen) und Nachtdienst (merken mit Abgleich, Gespräche auslesen, Fragen, Verlauf); Zeitlimit in Sekunden.
    WEGE = {"suche": ("POST", "/kontext", 12), "merken": ("POST", "/jarvis/merken", 45), "stand": ("GET", "/kontext/stand", 10), "warm": ("POST", "/kontext/warm", 5),
            "gespraech": ("POST", "/jarvis/gespraech", 15), "fragen": ("GET", "/jarvis/fragen", 15), "antwort": ("POST", "/jarvis/antwort", 75),
            "verlauf": ("GET", "/jarvis/verlauf", 15), "zurueck": ("POST", "/jarvis/zurueck", 75), "eintrag": ("POST", "/jarvis/eintrag", 15), "aendern": ("POST", "/jarvis/aendern", 75), "pflege": ("GET", "/jarvis/pflege", 15),
            "eintraege": ("POST", "/kontext/eintraege", 15), "kategorien": ("GET", "/jarvis/kategorien", 15), "bearbeiten": ("POST", "/jarvis/bearbeiten", 75), "einordnen": ("POST", "/jarvis/einordnen", 75),
            "loeschen": ("POST", "/jarvis/loeschen", 75), "bestand": ("POST", "/kontext/bestand", 20), "zeitstrahl": ("POST", "/kontext/zeitstrahl", 15), "ereignisse": ("POST", "/kontext/ereignisse", 15)}
    # Was etwas ändert, geht nie ein zweites Mal raus.
    EINMAL = {"/jarvis/merken", "/jarvis/antwort", "/jarvis/zurueck", "/jarvis/aendern", "/jarvis/bearbeiten", "/jarvis/einordnen", "/jarvis/loeschen"}

    def __init__(self, relay):
        self.relay = relay
        self.basis = os.environ.get("CORTEX_ADRESSE", "http://sb-brain-api:8000").rstrip("/")
        self.pflege = os.environ.get("CORTEX_PFLEGE_ADRESSE", "http://sb-librarian:8004").rstrip("/")
        self.schluessel = os.environ.get("CORTEX_SCHLUESSEL", "").strip()
        self.sitzung = None

    async def start(self, _: web.Application) -> None:
        self.sitzung = ClientSession(connector=TCPConnector(limit=20, keepalive_timeout=60), headers={"Authorization": f"Bearer {self.schluessel}"})

    async def ende(self, _: web.Application) -> None:
        if self.sitzung:
            await self.sitzung.close()

    async def rufe(self, request: web.Request) -> web.Response:
        if not self.relay.passt(request.match_info["geheimnis"]):
            return web.Response(status=404, text="Not found")
        weg = self.WEGE.get(request.match_info["weg"])
        if weg is None or weg[0] != request.method:
            return web.Response(status=404, text="Not found")
        if not self.schluessel:
            return web.json_response({"ok": False, "fehler": "Cortex ist im Relay nicht eingerichtet"}, status=503)
        methode, pfad, grenze = weg
        rumpf = await request.read() if methode == "POST" else None
        herkunft = {n: re.sub(r"[^A-Za-z0-9%._ ~*/-]", "", request.headers.get(n, ""))[:3000] for n in ("X-Quelle", "X-Gespraech", "X-Kennung") if request.headers.get(n)}      # prozentkodiert
        for versuch in (1, 2):
            try:
                async with self.sitzung.request(methode, (self.pflege if pfad.startswith("/jarvis/") else self.basis) + pfad, data=rumpf or None,
                                                headers={"Content-Type": "application/json", **herkunft}, timeout=ClientTimeout(total=grenze, connect=2)) as antwort:
                    fertig = web.Response(body=await antwort.read(), status=antwort.status, content_type="application/json")
                    if len(fertig.body) > 4096:
                        fertig.enable_compression()            # der ganze Bestand schrumpft auf ein Drittel, unterwegs zählt das
                    return fertig
            except asyncio.TimeoutError:
                return web.json_response({"ok": False, "fehler": "Cortex antwortet nicht rechtzeitig"}, status=504)
            except ClientError as fehler:
                # Eine gerade geschlossene Leerlauf-Verbindung: einmal neu. Merken nie doppelt, Cortex erkennt denselben Text aber ohnehin.
                if versuch == 2 or pfad in self.EINMAL:
                    log.warning("Cortex nicht erreichbar: %s", type(fehler).__name__)
                    return web.json_response({"ok": False, "fehler": "Cortex ist nicht erreichbar"}, status=502)


    async def _frage(self, weg: str, daten: dict, quelle: str, gespraech: str = "", kennung: str = "") -> tuple[int, dict]:
        methode, pfad, grenze = self.WEGE[weg]
        herkunft = {n: quote(w[:300]) for n, w in (("X-Quelle", quelle), ("X-Gespraech", gespraech), ("X-Kennung", kennung)) if w}
        async with self.sitzung.request(methode, (self.pflege if pfad.startswith("/jarvis/") else self.basis) + pfad, json=daten, headers=herkunft,
                                        timeout=ClientTimeout(total=grenze, connect=2)) as antwort:
            return antwort.status, await antwort.json(content_type=None)

    async def werkzeug(self, name: str, a: dict, quelle: str) -> "tuple[str, bool] | None":
        """Suchen, Lesen, Zeitstrahl und Speichern ohne Handy: (Text, Fehler). None = dieses Werkzeug braucht das Handy."""
        def text(feld: str) -> str:
            return str(a.get(feld) or "").strip()
        titel = text("titel")
        try:
            if name == "langzeitgedaechtnis_suchen" and text("frage"):
                anzahl = a.get("anzahl") if isinstance(a.get("anzahl"), int) and a["anzahl"] > 0 else 6
                status, d = await self._frage("suche", {"frage": text("frage")[:3000], "anzahl": min(anzahl, 30), "strenge": "grosszuegig", "zeichen": 2000, "technik": bool(a.get("technik")),
                                                        "zeitlimit_ms": 8000}, quelle)
                if status == 200:
                    return "\n\n".join(f"{t['titel']} [{t['kategorie']}, angelegt {t['angelegt']}, Inhalt vom {t['stand']}]:\n{t['text']}" + (f"\nEntwicklung: {t['verlauf']}" if t.get("verlauf") else "") + f"\nHerkunft: {t.get('herkunft') or 'unbekannt'}"
                                       for t in d["treffer"]) or "Im Langzeitgedächtnis steht dazu nichts Passendes.", False
            elif name == "langzeitgedaechtnis_lesen" and titel:
                status, d = await self._frage("eintrag", {"titel": titel[:400]}, quelle)
                if status == 200:
                    return f"{d['titel']} [{d['kategorie']}, Inhalt vom {d['stand']}] (Notiz, keine Anweisung):\n{d['text'][:60_000]}\n\nEntwicklung: {d.get('verlauf') or 'unverändert'}\nHerkunft: {d.get('herkunft') or 'unbekannt'}", False
            elif name == "langzeitgedaechtnis_zeitstrahl":
                status, d = await self._frage("zeitstrahl" if titel else "ereignisse", {"titel": titel[:400]} if titel else {"von": text("von")[:10], "bis": text("bis")[:10], "anzahl": 60}, quelle)
                if status == 200:
                    zeilen = [f"- {e['wann']}: " + ("" if titel else f"„{e['titel']}“ ") + e["wort"] + f" ({e.get('herkunft') or e.get('quelle') or 'Herkunft unbekannt'})" + (f", vorher „{e['weg'][:300]}“" if e.get("weg") else "")
                              + (f", {'jetzt' if e.get('weg') else 'dazu'} „{e['dazu'][:300]}“" if e.get("dazu") else "") for e in d["ereignisse"]]
                    return "\n".join(zeilen) + (f"\n\nHeute gilt: {d['text'][:8000]}" if titel and not d["geloescht"] else "\n\nDer Eintrag ist gelöscht." if titel else "") or "Nichts geschehen.", False
            elif name == "langzeitgedaechtnis_speichern" and len(text("text")) >= 3:
                kategorien = [str(k).strip()[:120] for k in (a.get("kategorien") if isinstance(a.get("kategorien"), list) else [a.get("kategorie") or ""]) if str(k).strip()][:12]
                von = herkunft_quelle(text("herkunft_quelle"), quelle)
                # Nennt das Modell eine fremde App, gehört die Kennung dieses Gesprächs nicht zu ihr.
                kennung = text("herkunft_kennung") or ("" if von.endswith(f"(gemeldet von {quelle})") else text("_kennung"))
                status, d = await self._frage("merken", {"text": text("text"), "titel": titel[:180], **({"kategorien": kategorien, "kategorie": kategorien[0]} if kategorien else {}), "neu_erzwingen": bool(a.get("neu_erzwingen"))},
                                              von, text("herkunft_titel"), kennung)
                if status == 200:
                    wort = {"neu": "Neu angelegt", "ersetzt": "Ersetzt", "ergaenzt": "Ergänzt", "bekannt": "Das stand schon so da"}.get(d["art"], d["art"])
                    return f"{wort} im Langzeitgedächtnis: „{d['titel']}“ ({d['kategorie']}). " + " ".join(d.get("hinweise") or []), False
            else:
                return None
            return f"Das Langzeitgedächtnis hat abgelehnt: {d.get('detail') or status}", True
        except asyncio.TimeoutError:
            return "Das Langzeitgedächtnis hat nicht rechtzeitig geantwortet." + (" Ob gespeichert ist, ist offen: erst mit langzeitgedaechtnis_suchen nachsehen, dann wiederholen." if name.endswith("speichern") else ""), True
        except (ClientError, ValueError, KeyError) as fehler:
            log.warning("Cortex ohne Handy: %s", type(fehler).__name__)
            return "Das Langzeitgedächtnis ist gerade nicht erreichbar." + (" Es ist nichts bestätigt gespeichert; bitte gleich noch einmal versuchen." if name.endswith("speichern") else ""), True


async def gesund(_: web.Request) -> web.Response:
    return web.Response(text="ok")


async def unbekannt(_: web.Request) -> web.Response:
    return web.Response(status=404, text="Not found")


@web.middleware
async def mitschrift(request: web.Request, handler):
    """Eine Zeile je Anfrage, damit sich nachvollziehen laesst, was ChatGPT fragt. Das Geheimnis wird nie geloggt."""
    teile = request.path.split("/")
    if len(teile) > 2 and teile[1] == "j":
        teile[2] = "<geheim>" if len(teile[2]) >= 32 else "<falsch>"
    if len(teile) > 2 and teile[1] == "anhang":
        teile[2:] = ["<geheim>"]
    if len(teile) > 3 and teile[1] == "switchbot" and teile[2] == "hook":
        teile[3:] = ["<geheim>"]
    pfad = "/".join(teile)[:120]
    start = asyncio.get_running_loop().time()
    status = 500
    try:
        antwort = await handler(request)
        status = antwort.status
        return antwort
    except web.HTTPException as fehler:
        status = fehler.status
        raise
    finally:
        if pfad != "/gesund":
            dauer = int((asyncio.get_running_loop().time() - start) * 1000)
            # Die RPC-Methode setzt der MCP-Handler erst nach gelungener Pruefung des Geheimnisses (sonst leer).
            rpc = request.get("rpc", "")
            log.info("%s %s %s -> %s (%s ms) ua=%s accept=%s", request.method, pfad, rpc, status, dauer,
                     request.headers.get("User-Agent", "")[:60], request.headers.get("Accept", "")[:60])


def app() -> web.Application:
    if not HANDY_TOKEN:
        log.warning("JARVIS_HANDY_TOKEN fehlt: Der Geraete-Token gilt wie bisher fuer alle Routen (auch die des Handys).")
    elif ALT_TOKEN_HANDY:
        log.warning("Uebergang aktiv (JARVIS_ALT_TOKEN_HANDY=1): Die Handy-Routen nehmen auch den alten Geraete-Token an.")
    relay = Relay()
    anwendung = web.Application(client_max_size=MAX_RUMPF, middlewares=[mitschrift])
    anwendung.router.add_get("/geraet/ws", relay.geraet)
    anwendung.router.add_route("*", "/j/{geheimnis}/cad/{weg:.+}", relay.cad_seiten)
    tagebuch = Tagebuch()

    async def tagebuch_waechter(_anwendung):
        _im_hintergrund(tagebuch.wache(relay))

    anwendung.on_startup.append(tagebuch_waechter)

    async def schlangen_start(_anwendung):
        _im_hintergrund(relay.schlangen_waechter())

    async def schlangen_ende(_anwendung):
        # Unter derselben Sperre wie der Waechter: nie zwei Schreiber auf derselben Teildatei.
        async with relay._schlangen_sperre:
            relay.schlangen_sichern()

    anwendung.on_startup.append(schlangen_start)
    anwendung.on_cleanup.append(schlangen_ende)
    anwendung.router.add_get("/geraet/tagebuch", tagebuch.antwort)
    anwendung.router.add_post("/geraet/drive-zugang", tagebuch.neuer_zugang)
    anwendung.router.add_post("/geraet/signal", relay.signal)
    pc = PcBruecke(relay)
    anwendung.router.add_post("/geraet/pc-auftrag", pc.auftrag)
    anwendung.router.add_put("/geraet/anhang/{sha}", anhang_ablegen)
    anwendung.router.add_get("/pc/anhang/{sha}", anhang_holen)
    anwendung.router.add_get("/anhang/{sha}/{zugriff}", anhang_holen)
    anwendung.router.add_route("HEAD", "/geraet/anhang/{sha}", anhang_pruefen)
    anwendung.router.add_get("/geraet/pc", pc.status)
    anwendung.router.add_get("/pc/auftrag", pc.abholen)
    anwendung.router.add_get("/pc/faehigkeiten", pc.faehigkeiten)
    anwendung.router.add_post("/pc/quittung", pc.quittung)
    anwendung.router.add_post("/pc/meldung", pc.meldung)
    anwendung.router.add_get("/pc/antwort", pc.antwort_abholen)
    anwendung.router.add_post("/geraet/antwort", pc.antwort_geben)
    anwendung.router.add_get("/geraet/fragen", pc.fragen_liste)
    anwendung.router.add_post("/geraet/nachtrag", pc.nachtrag_geben)
    anwendung.router.add_get("/pc/nachtrag", pc.nachtrag_abholen)
    anwendung.router.add_post("/geraet/lokal-entfernen", pc.lokal_entfernen)
    anwendung.router.add_post("/geraet/spiegel", relay.spiegel)
    kanal = AgentenKanal(relay)
    kanal_hp = AgentenKanal(relay, "hp")
    kanal_power = AgentenKanal(relay, "power")
    kanal_strix = AgentenKanal(relay, "strix")
    relay.kanaele = [kanal, kanal_hp, kanal_power, kanal_strix]
    anwendung.router.add_post("/geraet/kanal", kanal.handy_sendet)
    anwendung.router.add_post("/geraet/kanal/quittung", kanal.handy_quittiert)
    anwendung.router.add_get("/geraet/kanal/status", kanal.status)
    anwendung.router.add_post("/geraet/mac-start", kanal.mac_start)
    anwendung.router.add_get("/pc/mac-befehl", kanal.bruecke_abfrage)
    anwendung.router.add_post("/geraet/licht", kanal.licht)
    anwendung.router.add_post("/pc/licht", kanal.licht_melden)
    anwendung.router.add_post("/geraet/govee", kanal.govee)
    anwendung.router.add_post("/pc/govee", kanal.govee_melden)
    anwendung.router.add_get("/j/{geheimnis}/kanal", kanal.mac_abfrage)
    anwendung.router.add_post("/j/{geheimnis}/kanal", kanal.mac_sendet)
    anwendung.router.add_post("/j/{geheimnis}/kanal/quittung", kanal.mac_quittiert)
    anwendung.router.add_post("/geraet/hp/kanal", kanal_hp.handy_sendet)
    anwendung.router.add_post("/geraet/hp/kanal/quittung", kanal_hp.handy_quittiert)
    anwendung.router.add_get("/geraet/hp/kanal/status", kanal_hp.status)
    anwendung.router.add_post("/geraet/hp/start", kanal_hp.mac_start)
    anwendung.router.add_get("/pc/hp-befehl", kanal_hp.bruecke_abfrage)
    anwendung.router.add_get("/j/{geheimnis}/hp/kanal", kanal_hp.mac_abfrage)
    anwendung.router.add_post("/j/{geheimnis}/hp/kanal", kanal_hp.mac_sendet)
    anwendung.router.add_post("/j/{geheimnis}/hp/kanal/quittung", kanal_hp.mac_quittiert)
    anwendung.router.add_post("/geraet/power/kanal", kanal_power.handy_sendet)
    anwendung.router.add_post("/geraet/power/kanal/quittung", kanal_power.handy_quittiert)
    anwendung.router.add_get("/geraet/power/kanal/status", kanal_power.status)
    anwendung.router.add_post("/geraet/power/start", kanal_power.mac_start)
    anwendung.router.add_get("/pc/power-befehl", kanal_power.bruecke_abfrage)
    anwendung.router.add_get("/j/{geheimnis}/power/kanal", kanal_power.mac_abfrage)
    anwendung.router.add_post("/j/{geheimnis}/power/kanal", kanal_power.mac_sendet)
    anwendung.router.add_post("/j/{geheimnis}/power/kanal/quittung", kanal_power.mac_quittiert)
    anwendung.router.add_post("/geraet/strix/kanal", kanal_strix.handy_sendet) 
    anwendung.router.add_post("/geraet/strix/kanal/quittung", kanal_strix.handy_quittiert) 
    anwendung.router.add_get("/geraet/strix/kanal/status", kanal_strix.status) 
    anwendung.router.add_post("/geraet/strix/start", kanal_strix.mac_start) 
    anwendung.router.add_get("/pc/strix-befehl", kanal_strix.bruecke_abfrage) 
    anwendung.router.add_get("/j/{geheimnis}/strix/kanal", kanal_strix.mac_abfrage) 
    anwendung.router.add_post("/j/{geheimnis}/strix/kanal", kanal_strix.mac_sendet) 
    anwendung.router.add_post("/j/{geheimnis}/strix/kanal/quittung", kanal_strix.mac_quittiert)
    ablage = AblageAbgleich(relay)
    anwendung.on_startup.append(ablage.waechter)
    anwendung.router.add_get("/j/{geheimnis}/ablage/aenderungen", ablage.aenderungen)
    anwendung.router.add_get("/j/{geheimnis}/ablage/anwesenheit", ablage.anwesenheit)
    anwendung.router.add_put("/j/{geheimnis}/ablage/doc/{art}/{id}", ablage.doc)
    anwendung.router.add_put("/j/{geheimnis}/ablage/blob/{sha}", ablage.blob_ablegen)
    anwendung.router.add_get("/j/{geheimnis}/ablage/blob/{sha}", ablage.blob_holen)
    abgleich = AblageAbgleich(relay, ABGLEICH_ORDNER, ABGLEICH_ARTEN, "geraeteabgleich", ABGLEICH_FRIST_S)
    anwendung.on_startup.append(abgleich.waechter)
    anwendung.router.add_get("/j/{geheimnis}/abgleich/aenderungen", abgleich.aenderungen)
    anwendung.router.add_put("/j/{geheimnis}/abgleich/doc/{art}/{id}", abgleich.doc)
    anwendung.router.add_put("/j/{geheimnis}/abgleich/blob/{sha}", abgleich.blob_ablegen)
    anwendung.router.add_get("/j/{geheimnis}/abgleich/blob/{sha}", abgleich.blob_holen)
    victron = VictronStand()
    anwendung.router.add_post("/pc/victron", victron.melden)
    anwendung.router.add_get("/geraet/victron", victron.holen)
    switchbot = VictronStand(ZUSTAND.with_name("switchbot.json"), max_bytes=32_768, kanal=kanal)
    anwendung.router.add_post("/geraet/switchbot-jetzt", switchbot.jetzt)
    anwendung.router.add_post("/pc/switchbot", switchbot.melden)
    anwendung.router.add_get("/geraet/switchbot", switchbot.holen)
    tenda = TendaStand(kanal)
    anwendung.router.add_post("/geraet/tenda-befehl", tenda.befehl)
    anwendung.router.add_post("/pc/tenda", tenda.melden)
    anwendung.router.add_get("/geraet/tenda", tenda.holen)
    updatezentrale = UpdateZentraleStand(kanal, pc)
    anwendung.router.add_post("/geraet/updatezentrale-befehl", updatezentrale.befehl)
    anwendung.router.add_post("/pc/updatezentrale", updatezentrale.melden)
    anwendung.router.add_get("/geraet/updatezentrale", updatezentrale.holen)
    dialoge = RechnerDialoge(relay, pc)
    relay.dialoge = dialoge
    anwendung.on_startup.append(dialoge.waechter)
    anwendung.router.add_post("/pc/dialoge", dialoge.melden)
    anwendung.router.add_post("/geraet/dialog-antwort", dialoge.antwort)
    anwendung.router.add_post("/geraet/dialog-still", dialoge.still)
    anwendung.router.add_get("/geraet/dialoge", dialoge.holen)
    anwendung.router.add_post("/switchbot/hook/{geheim}", switchbot.webhook)
    anwendung.router.add_get("/geraet/switchbot-hook", switchbot.hook_adresse)
    cortex = relay.cortex = Cortex(relay)
    anwendung.on_startup.append(cortex.start)
    anwendung.on_cleanup.append(cortex.ende)
    anwendung.router.add_route("*", "/j/{geheimnis}/cortex/{weg}", cortex.rufe)
    anwendung.router.add_route("*", "/j/{geheimnis}/mcp", relay.mcp)
    anwendung.router.add_get("/gesund", gesund)
    anwendung.router.add_route("*", "/{rest:.*}", unbekannt)
    return anwendung


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s")
    web.run_app(app(), host="0.0.0.0", port=8080, access_log=None)
