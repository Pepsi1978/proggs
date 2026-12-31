"""
brain-api — Franks "zweites Gehirn": wortwoertlicher 1:1-Dokument-Speicher (Schicht 1, "stummer Speicher").

Ablauf:  Text 1:1 rein -> Gemini-Embedding (NUR zum Wiederfinden) -> Qdrant (Vektor + voller Text als Payload)
         Text 1:1 raus. KEINE KI-Bearbeitung, kein Faktenextrahieren, kein Vergleichen beim Speichern.
         (Das war mem0 -> es dichtete/halluzinierte -> komplett entfernt 2026-06-23.) Das "Verstehen/
         Zusammenfassen/Vergleichen" kommt SPAETER in einer separaten Agenten-Schicht, die nur liest und
         nie eigenmaechtig schreibt.

Datenmodell:
  Eintrag = Text (1:1, PFLICHT) + Titel (optional, = Schluessel) + Kategorie (optional).
  - Titel ist eindeutig je Nutzer: gleicher Titel -> alter Eintrag wird ERSETZT ("aktualisiere Direktive 1").
  - Ohne Titel -> neuer Eintrag mit eigener ID (nichts wird ueberschrieben).
  - Lange Texte werden fuer die SUCHE in Chunks zerlegt (Gemini-Embedding-Limit), aber der VOLLE Text
    liegt 1:1 im Payload JEDES Chunks -> exakter Abruf liefert immer das ganze Dokument unveraendert.

Drei Abruf-Wege (alle liefern 1:1):
  GET  /by-title?title=...        exakt per Titel -> ganzes Dokument
  GET  /by-category?category=...  alle Eintraege einer Kategorie
  POST /search   {query,limit}    semantische Suche -> Top-N (dedupliziert auf Dokument-Ebene)
  GET  /list                      alle Eintraege auflisten (Titel/Kategorie/Groesse)
  DELETE /by-title?title=...      Eintrag loeschen

Sicherheit: laeuft nur intern (compose bindet an die WireGuard-IP), Bearer-Token-Auth, nicht als root.
Observability-First: strukturiertes JSON-Logging (stdout + rotierende Datei), globaler Fehler-Faenger,
                     Logik-Sonden (probe) + Intent-Checkpoints (checkpoint, beweisen das 1:1-Prinzip live).

Bekannte Fallen beachtet (Almanach): Qdrant api_key erzwingt sonst TLS -> explizite http://-URL
(bugs/server/qdrant.md §4); gemini-embedding-2 (GA, multimodal): output_dimensionality EXPLIZIT 3072;
task_type entfaellt -> Text-Praefixe (title:|text: / 'task: search result | query:'); eine Liste aggregiert
-> pro Text 1 Call (bugs/apis/google-gemini-api.md §J)
(bugs/server/mem0.md §2, best-practices/second-brain/memory-backends.md §0); JSON-Log ensure_ascii=False
+ FileHandler encoding=utf-8 (bugs/claude-tooling/python-windows.md §1.1/§1.5).

Plan/Doku: best-practices/second-brain/UMSETZUNGSPLAN.md
"""
from __future__ import annotations

import hashlib
import hmac
import json
import logging
import os
import re
import threading
import time
import traceback
import unicodedata
import uuid
from array import array
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from concurrent.futures import TimeoutError as FutureTimeout
from contextlib import contextmanager
from contextvars import ContextVar
from datetime import date, datetime, timedelta, timezone
from functools import wraps
from logging.handlers import RotatingFileHandler
from pathlib import Path
from typing import Annotated, Any
from urllib.parse import unquote

from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from zeitstrahl import INHALT, MIT_HERKUNFT, SATZ_HOECHSTENS, Zeitstrahl, als_satz, art_von, geschichte, herkunft, herkunft_satz, wort

VERSION = "1.17.0"  # 1.17.0: NARRENSICHERES SEQUENTIELLES KATEGORIE-EINLESEN (Frank-Wunsch 2026-06-27, fuer GANZ schwache Modelle). NEU: GET /category-item?category=&index=N -> EIN Eintrag per 1-basiertem Index + 'total'. Der Client iteriert index=1..total, OHNE einen Titel raten oder die Liste parsen zu muessen (eine Zahl kann kein Modell vermasseln). Stabile Titel-Sortierung (konsistent ueber Aufrufe), OOM-sicher (Metadaten fuer die Liste, Volltext nur fuer den einen Eintrag). Loest den OpenCode/DeepSeek-Fehler an der Wurzel (Poka-Yoke Stufe 3), ohne eine Namensstruktur/einen Titel zu aendern. Rein additiv. 1.16.0: TOLERANTER TITEL-ABRUF (Frank-Bug 2026-06-27, OpenCode/DeepSeek). /by-title hasht den Titel exakt -> schwache LLMs klebten dem Titel die Listen-Dekoration ' [Kategorie]' (auch ' — N Zeichen' / fuehrende '92.') aus der list_memories-Zeile an -> Eintrag wurde NIE gefunden (reproduziert: 'Versionszaehler... [Programmierung/Rules]' -> Miss). Fix: resolve_title() macht /by-title UND DELETE /by-title tolerant in 3 Stufen (exakter Hash unveraendert -> Dekoration abstreifen+exakt -> Scroll-Fallback nur 'title'-Feld, eindeutiger normalisierter Vergleich). Rein additiv (schneller Hauptpfad unveraendert), funktionserhaltend, Eindeutigkeits-Pflicht (lieber 'nicht gefunden' als falscher Eintrag). 1.15.0: LADEFENSTER-SCHUTZ (Frank-Wunsch 2026-06-26, Direktive #3). Direkt nach Container-Neustart laedt Qdrant die Collection -> points_count/scroll liefern kurz UNVOLLSTAENDIG OHNE Fehler (Vorfall: brain_health zeigte 193 statt 1224, /list 175 statt 264 -> 'nur die Haelfte angezeigt'). Fix: /health + /list geben jetzt 'collection_status' (Qdrant green/yellow/grey/red) + 'ready' (green/yellow = Daten geladen+abfragbar) zurueck. REIN ADDITIV - kein bestehendes Feld, kein 'status', kein Lese-/Schreibpfad veraendert (0 Regressionsrisiko). MCP list_memories warnt bei ready=false ('Gehirn laedt noch') statt eine halbe Liste als vollstaendig auszugeben. qdrant.md §2c (Status green abwarten). 1.14.0: VOLLSTAENDIGER + SICHERER ABRUF, auch SEHR grosser Dokumente (Frank-Wunsch 2026-06-26, Direktive #3 — 'MCP perfekt, Daten vollstaendig abrufen, auch sehr grosse Dateien'). (a) by-title (= get_by_title im MCP) lud ALLE Chunks eines Docs mit je voller full_text-Kopie -> ein 1,4-Mio-Zeichen-Doc stuerzte brain-api beim Abruf per OOM ab (reproduziert). Jetzt limit=1 (1 Chunk genuegt, full_text 1:1 in jedem Chunk) -> grosse Docs abrufbar. (b) _scroll PAGINIERT jetzt (next_page_offset) -> laedt wirklich ALLE Punkte, auch >10.000 (vorher still abgeschnitten). limit=None=alle, limit=N=hoechstens N. (c) text_len ZENTRAL in _upsert_batched: Dokumentgroesse als kleines Feld -> /list (= list_memories 'X Zeichen') zeigt wieder die echte Groesse OHNE full_text zu laden (behebt die '0 Zeichen'-Regression aus 1.13.2). (d) by-category/by-parent laden nur chunk_index=0 je Doc -> kein N-Chunks-OOM bei grossen Docs. Backfill setzt text_len auf den Bestand. search/recall (begrenzte overfetch) folgt separat. 1.13.2: OOM-LOOP-FIX Teil 2 (Frank-Bug 2026-06-26) — der eigentliche PERIODISCHE Trigger war /list: das Dashboard pollt /api/overview ALLE 20s (index.html setInterval), das brain-api /list ruft; /list lud per _scroll(with_payload=True) ALLE Volltexte in den RAM, nur fuer die im Frontend UNGENUTZTE 'chars'-Laenge. Jetzt /list metadaten-only (with_payload=['doc_id','title','category','created_at','updated_at'], chars=0). Zusammen mit dem category-counts-Fix (1.13.1) ist der OOM-Loop an der WURZEL behoben (Direktive #3). by_category/by_parent geben weiter full_text (Drawer-Anzeige) -> on-demand-Absicherung folgt separat. 1.13.1: OOM-LOOP-FIX (Frank-Bug 2026-06-26) — category-counts lud per _scroll(with_payload=True) ALLE Punkte MIT full_text (1:1 in JEDEM Chunk) in den RAM, nur um Kategorien zu ZAEHLEN. Bei 60-70 grossen Almanachen >2 GB -> Container-OOM -> Neustart-Loop alle ~20s (brain-api war staendig kurz nicht erreichbar -> Dashboard zeigte '0 Eintraege'/'Server nicht erreichbar'). Fix: _scroll bekommt with_payload-Parameter; category-counts laedt NUR ['doc_id','categories','category'] (Zaehl-Felder, KEIN full_text) -> Speicher winzig, funktionserhaltend (zaehlt identisch). fastapi §8/§9 (nicht alles gleichzeitig in den RAM). Daten unberuehrt (990 points). 1.13.0: SEHR grosse Dokumente speichern OHNE Qdrant-32MB-Crash (Frank-Bug 2026-06-25, vom Regressionstest gefunden). Root Cause 2: full_text haengt 1:1 in JEDEM Chunk -> ein 600k-Zeichen-Doc (~150 Chunks) ergab ~102 MB in EINEM Upsert -> Qdrant lehnt > 32 MB ab (400). Fix: _upsert_batched() splittet jeden Upsert in Batches unter UPSERT_MAX_BYTES (Default 24 MB) — funktionserhaltend (dieselben Punkte/Payloads, nur mehrere Requests), kein Lesepfad veraendert. Gilt fuer ALLE Schreibwege (store/entry-category/entry-categories/update/trash_restore/reembed-all). 1.12.0: SEHR grosse Dokumente zuverlaessig (Frank-Wunsch 2026-06-25, Direktive-#3-Debugging). Edit-/Papierkorb-Text-Cap 200_000 -> 1_000_000 (deckt Franks 20-30x-Almanache); StoreReq.text bleibt bewusst UNGECAPPT (= der eigentliche Speicherpfad, chunkt selbst). Diese Caps sind reine OOM-Backstops (fastapi §8), nie stille Kuerzung. Hintergrund: der urspruengliche 'halbe Datei'-Bug sass NICHT hier — full_text wird in jedem Chunk 1:1 gespeichert (Z. 528, Sonde Z. 535) und by_title/by_category/by_parent/search geben full_text 1:1 zurueck; die Kuerzung war ein STILLER text[:8000]-Slice im dashboard VOR der Speicherung (#47233). Regressionstest: tests/large_doc_roundtrip.py. 1.11.0: MEHRFACH-KATEGORIEN pro Eintrag (Multi-Category, Frank-Wunsch 2026-06-25, Etappe 1). Payload-Arrays 'categories'/'parents' (Keyword-Index) zusaetzlich zu primaer 'category'/'parent' (abwaertskompatibel). embed_input() nimmt die Kategorie-LISTE -> ALLE Kategorien + Hierarchie-Ebenen ('A/B/C' -> 'A > B > C') praegen den Vektor (Eintrag in allen Kategorien semantisch auffindbar). Filter by-category/by-parent/search matchen das Array ODER das alte Einzelfeld (nested should, keine Uebergangsluecke). category-counts zaehlt pro Kategorie (Eintrag in jeder seiner) + total_distinct (Eintraege gesamt = doc_id-dedupliziert, Frank: Gesamt zaehlt 1x). NEU POST /entry/categories (volle Liste setzen + re-embed). /reembed-all backfillt categories/parents (= Migration + Re-Embed in einem). Schreibwege store/update/entry-category/trash_restore reichen die Liste durch. 1.10.0: TITEL praegt jetzt das EMBEDDING mit (Frank-Wunsch 2026-06-25). embed_input() stellt '[Titel: T | Kategorie: K]' dem Embed-Input voran (full_text/chunk_text bleiben 1:1); identifizierende Titel sind starke Diskriminatoren (rag-retrieval §4). Alle Speicher-Wege (store/update_entry/entry-category/trash_restore) reichen den Titel ins Embedding durch -> jede Aenderung fuehrt zum neuen Vektor MIT Titel. NEU: POST /reembed-all bettet den Bestand mit dem aktuellen Titel+Kategorie-Schema neu ein (Vektor neu, Payload 1:1, idempotent, 100er-Batches). 1.9.0: Unterkategorien-Fundament (Frank-Wunsch 2026-06-25, Phase 1). (a) 2-Ebenen-Kategorie 'Haupt/Unter' -> zusaetzliches Payload-Feld 'parent' (Teil vor '/') + keyword-Index, weil Qdrant KEINEN Praefix-Operator hat (bugs/server/qdrant.md §7); GET /by-parent (alles unter Haupt), POST /backfill-parent (parent auf Altbestand via set_payload, kein Re-Embed). (b) Kategorie praegt jetzt das EMBEDDING mit: embed_input() stellt '[Kategorie: X]' dem Embed-Input voran (full_text/chunk_text bleiben 1:1) -> bessere Treffer (rag-retrieval §4). Folge: Kategorie-Wechsel (POST /entry/category) embeddet jetzt FRISCH statt set_payload. store/update_entry/trash_restore setzen parent + Kategorie-Praefix. /search um parent-Filter erweitert. 1.8.0: Eintrag-Bearbeitung im Drawer (Frank-Wunsch 2026-06-25). (a) PUT /entry kann jetzt auch den TITEL aendern — UpdateReq.title (optional); bei echter Titel-Aenderung wandert der Eintrag auf die neue (titel-basierte) doc_id (alte doc_id wird geloescht, Ziel-Titel-Kollision wird ersetzt wie /store), created_at/category bleiben; Antwort gibt die neue doc_id + title_changed; Sonde stellt sicher dass keine Geist-doc_id zurueckbleibt. (b) POST /entry/category — Kategorie EINES Eintrags per set_payload aendern (Vektor unangetastet, KEIN Re-Embed), fuer das Kategorie-Dropdown im Drawer; mit Intent-Sonde. 1.7.0: POST /purge {user_id} — HARTES Loeschen ALLER Eintraege eines TEST-Nutzers (qc.delete, kein Papierkorb), fuer die Eval-Aufraeumung. Schutz: nur 'eval*'-Nutzer, NIEMALS 'frank' (403). 1.6.0: Kategorie-Verwaltung — POST /rename-category (set_payload auf allen Chunks, Vektor bleibt; bei existierendem Ziel = Merge), POST /detach-category (Kategorie-Etikett entfernen, Eintraege bleiben 1:1 erhalten — loescht NIE einen Eintrag), GET /category-counts (Payload-Kategorien mit Eintragszahl auf doc_id-Ebene). 1.5.0: Eintraege nach Aktualitaet sortiert — /by-category + /list geben das NEUESTE zuerst zurueck (Frank-Wunsch 2026-06-24: Kategorie-Ansicht war unsortiert), via _sort_recent (updated_at, sonst created_at); created_at jetzt in beiden Listen-Antworten. 1.4.0: Papierkorb (Soft-Delete) — DELETE /entry verschiebt jetzt in den Papierkorb (trash.json, persistentes /app/data-Volume) statt endgueltig zu loeschen; GET /trash (neueste zuerst), PUT /trash (Text im Papierkorb editieren, ohne Re-Embed), POST /trash/restore (frisch embedden + unter doc_id zurueck ins Gehirn, created_at erhalten). 1.3.0: DELETE /entry — Eintrag dauerhaft per doc_id loeschen (alle Chunks), fuer den Papierkorb-Button im Dashboard-Drawer (Frank-Wunsch). 1.2.0: PUT /entry — Eintrag per doc_id 1:1 ersetzen (alte Vektoren loeschen, neuen Text frisch embedden, Titel/Kategorie/created_at erhalten); doc_id jetzt in allen Listen-/Abruf-Antworten (Frontend-Editor). 1.1.0: /search um Payload-Filter (Kategorie + Datum/Bereich). 1.0.0: mem0 raus -> direkter 1:1-Speicher.

# Historischer Runtime-Limit-Bump; die aktive sichtbare Version steht weiter unten nach der 1.22.x-Historie.
VERSION = "1.18.0 (06.07.2026, 13:47 Uhr)"  # 1.18.0: Runtime-Limits fuer Cortex-Einstellungen. /limits liefert und speichert Chunking, dense Overfetch und BM25-Kandidaten persistent in brain-data; /search und chunk_text nutzen die Werte sofort. Defaults bleiben Env-kompatibel; bestehende Eintraege bleiben 1:1 erhalten.

# ---------------------------------------------------------------------------
# Konfiguration (alles aus Umgebungsvariablen — Secrets nie im Code)
# ---------------------------------------------------------------------------
GEMINI_API_KEY = os.getenv("GEMINI_API_KEY") or os.getenv("GOOGLE_API_KEY", "")
QDRANT_API_KEY = os.getenv("QDRANT_API_KEY", "")
SB_API_KEY = os.getenv("SB_API_KEY", "")
# Eingeschränkter Schlüssel des öffentlichen Jarvis-Relays: gilt NUR für /kontext*, nie zum Löschen oder Ändern.
SB_JARVIS_KEY = os.getenv("SB_JARVIS_KEY", "")
QDRANT_HOST = os.getenv("QDRANT_HOST", "sb-qdrant")
QDRANT_PORT = int(os.getenv("QDRANT_PORT", "6333"))
# Explizite http-URL: mit gesetztem api_key wuerde qdrant-client sonst https=True annehmen und TLS
# gegen das Klartext-HTTP-Qdrant sprechen -> [SSL: WRONG_VERSION_NUMBER]. (bugs/server/qdrant.md §4)
QDRANT_URL = os.getenv("QDRANT_URL", f"http://{QDRANT_HOST}:{QDRANT_PORT}")
COLLECTION = os.getenv("SB_COLLECTION", "brain")
ENTITY_COLLECTION = os.getenv("SB_ENTITY_COLLECTION", "brain_entities")   # Entity-Register (Nr. 36)
EMBED_MODEL = os.getenv("GEMINI_EMBED_MODEL", "gemini-embedding-2")
EMBED_DIMS = int(os.getenv("SB_EMBED_DIMS", "3072"))
# gemini-embedding-2 (multimodal, GA): task_type entfaellt -> Text-Praefixe; eine Liste an embed_content
# AGGREGIERT zu EINEM Vektor -> pro Text EIN Call, parallel (bugs/apis/google-gemini-api.md §J23/§J24).
# (gemini-embedding-001-Fallback bewusst entfernt 2026-07-08 auf Frank-Wunsch — reproduzierbar ueber
#  docs/superpowers/specs + plans, falls je wieder gewuenscht.)
EMBED_PARALLEL = int(os.getenv("SB_EMBED_PARALLEL", "8"))             # parallele Einzel-Calls
def _env_int(name: str, default: int) -> int:
    try:
        return int(os.getenv(name, str(default)))
    except (TypeError, ValueError):
        return default


# Chunking fuer die SUCHE. gemini-embedding-2: 8192 Token Input-Limit (~12000 Zeichen konservativ).
# Per Env uebersteuerbar (SB_CHUNK_CHARS / SB_CHUNK_OVERLAP).
CHUNK_CHARS = _env_int("SB_CHUNK_CHARS", 12000)
CHUNK_OVERLAP = _env_int("SB_CHUNK_OVERLAP", 600)
SEARCH_OVERFETCH_FACTOR = _env_int("SB_SEARCH_OVERFETCH_FACTOR", 4)
SEARCH_DATE_OVERFETCH_FACTOR = _env_int("SB_SEARCH_DATE_OVERFETCH_FACTOR", 20)
BM25_CANDIDATE_FACTOR = _env_int("SB_BM25_CANDIDATE_FACTOR", 4)
BM25_MIN_CANDIDATES = _env_int("SB_BM25_MIN_CANDIDATES", 20)
# Recall-Verstaerkung (Level-2 #7/#8): max. Ranking-Boost oft abgerufener Eintraege in Promille
# (50 = bis zu +5% auf den Fusions-Score bei >=20 Abrufen). 0 = AUS (Ranking exakt wie ohne Feature).
# Bewusst NUR positiver Boost, KEIN Alters-Malus: Eintraege ohne Abrufe ranken IDENTISCH wie bisher
# (Funktionserhalt, Direktive #3); "sanftes Vergessen" entsteht relativ, nichts wird je gefiltert.
RECALL_BOOST_PROMILLE = _env_int("SB_RECALL_BOOST_PROMILLE", 50)
MAX_EMBED_CALLS_PER_DAY = int(os.getenv("SB_MAX_EMBED_CALLS_PER_DAY", "20000"))  # Defense-in-Depth-Cap
# Qdrant lehnt einen Upsert-Request > ~32 MB mit 400 ab. Da der 1:1-Volltext (full_text) in JEDEM
# Chunk haengt, kann EIN grosses Dokument (viele Chunks) ein einzelnes Upsert ueber 32 MB treiben.
# -> Upserts werden in Batches unter dieser Grenze gesplittet (24 MB lassen Headroom fuer Vektoren).
UPSERT_MAX_BYTES = int(os.getenv("SB_UPSERT_MAX_BYTES", str(24 * 1024 * 1024)))
LOG_PATH = os.getenv("SB_LOG_PATH", "/app/logs/brain-api.jsonl")
LOG_LEVEL = os.getenv("SB_LOG_LEVEL", "INFO").upper()
# Papierkorb (Soft-Delete): geloeschte Eintraege landen als JSON 1:1 hier (persistentes Volume),
# damit sie im Dashboard wiederhergestellt/editiert werden koennen. KEINE Vektoren — reiner Textspeicher.
DATA_DIR = os.getenv("SB_DATA_DIR", "/app/data")
TRASH_PATH = os.getenv("SB_TRASH_PATH", os.path.join(DATA_DIR, "trash.json"))
LIMITS_FILE = Path(os.getenv("SB_LIMITS_FILE", os.path.join(DATA_DIR, "runtime-limits.json")))
DEFAULT_BRAIN_LIMITS = {
    "chunk_chars": CHUNK_CHARS,
    "chunk_overlap": CHUNK_OVERLAP,
    "search_overfetch_factor": SEARCH_OVERFETCH_FACTOR,
    "search_date_overfetch_factor": SEARCH_DATE_OVERFETCH_FACTOR,
    "bm25_candidate_factor": BM25_CANDIDATE_FACTOR,
    "bm25_min_candidates": BM25_MIN_CANDIDATES,
    "recall_boost_promille": RECALL_BOOST_PROMILLE,
}
BRAIN_LIMIT_BOUNDS = {
    "chunk_chars": (500, 20000),
    "chunk_overlap": (0, 5000),
    "search_overfetch_factor": (1, 20),
    "search_date_overfetch_factor": (1, 50),
    "bm25_candidate_factor": (1, 20),
    "bm25_min_candidates": (1, 1000),
    "recall_boost_promille": (0, 500),
}


_CATEGORY_ALIASES: dict[str, str] = {
    "gespräche": "Gespräche",
    "gespraeche": "Gespräche",
}


def category_key(category: str | None) -> str:
    return unicodedata.normalize("NFC", (category or "").strip()).casefold()


def canonical_category(category: str | None) -> str:
    c = unicodedata.normalize("NFC", (category or "").strip())
    return _CATEGORY_ALIASES.get(category_key(c), c)


def category_aliases(category: str | None) -> list[str]:
    c = canonical_category(category)
    if category_key(c) == "gespräche":
        return ["Gespräche", "gespräche", "gespraeche"]
    return [c] if c else []


def _category_match_filter(category: str) -> Filter:
    aliases = category_aliases(category)
    return Filter(should=[cond for alias in aliases for cond in (
        FieldCondition(key="categories", match=MatchValue(value=alias)),
        FieldCondition(key="category", match=MatchValue(value=alias)),
    )])


def _parent_match_filter(parent: str) -> Filter:
    aliases = category_aliases(parent)
    return Filter(should=[cond for alias in aliases for cond in (
        FieldCondition(key="parents", match=MatchValue(value=alias)),
        FieldCondition(key="parent", match=MatchValue(value=alias)),
    )])


def is_overview_total_excluded(category: str | None) -> bool:
    c = category_key(category)
    return c in {"gespräche", "gespraeche"} or c == "bugfixes" or c.startswith("bugfixes/")

# ---------------------------------------------------------------------------
# Strukturiertes JSON-Logging (stdout + rotierende Datei, beide UTF-8)
# ---------------------------------------------------------------------------
class JsonFormatter(logging.Formatter):
    def format(self, record: logging.LogRecord) -> str:
        entry = {
            "ts": time.strftime("%Y-%m-%dT%H:%M:%S", time.gmtime(record.created)),
            "level": record.levelname,
            "module": "brain-api",
            "fn": record.funcName,
            "msg": record.getMessage(),
        }
        if isinstance(getattr(record, "ctx", None), dict):
            entry["ctx"] = record.ctx
        if record.exc_info:
            entry["trace"] = "".join(traceback.format_exception(*record.exc_info))
        return json.dumps(entry, ensure_ascii=False)


log = logging.getLogger("brain-api")
log.setLevel(getattr(logging, LOG_LEVEL, logging.INFO))
_stdout = logging.StreamHandler()
_stdout.setFormatter(JsonFormatter())
log.addHandler(_stdout)
try:
    os.makedirs(os.path.dirname(LOG_PATH), exist_ok=True)
    _file = RotatingFileHandler(LOG_PATH, maxBytes=5_000_000, backupCount=5, encoding="utf-8")
    _file.setFormatter(JsonFormatter())
    log.addHandler(_file)
except OSError as e:  # Datei-Logging optional — stdout bleibt
    log.warning("Datei-Log nicht moeglich, nur stdout", extra={"ctx": {"err": str(e)}})


def _log(level: int, msg: str, **ctx: Any) -> None:
    log.log(level, msg, extra={"ctx": ctx} if ctx else None)


def probe(condition: bool, msg: str, **ctx: Any) -> bool:
    """Logik-Sonde: prueft eine Annahme, loggt WARN bei Verletzung, crasht NIE."""
    if not condition:
        _log(logging.WARNING, f"PROBE verletzt: {msg}", **ctx)
    return condition


def checkpoint(step: str, intent: str, ok: bool, **ctx: Any) -> None:
    """Intent-Checkpoint (erwartet vs. tatsaechlich) — eigener Kanal kind=CHECKPOINT.
    Beweist live, dass die Logik so umgesetzt ist wie gemeint (hier v.a. das 1:1-Prinzip)."""
    log.log(
        logging.INFO if ok else logging.WARNING,
        f"CHECKPOINT {step}",
        extra={"ctx": {"kind": "CHECKPOINT", "step": step, "intent": intent, "ok": ok, **ctx}},
    )


def iso_now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def inhalt_am(pl: dict) -> str:
    """Wann sich zuletzt geändert hat, was der Eintrag sagt. updated_at ist nur die technische Fassung (Kategorien, Umbau) und zählt nie als Aktualität."""
    return pl.get("inhalt_am") or pl.get("updated_at") or pl.get("created_at") or ""


# created_at wird als UTC gespeichert, Frank fragt aber nach LOKALEN Tagen (Europe/Berlin).
# Ohne Umrechnung landete alles zwischen 00:00 und 02:00 Lokalzeit am Vortag (UTC-Tagesgrenze).
try:
    from zoneinfo import ZoneInfo
    _LOCAL_TZ = ZoneInfo(os.getenv("SB_TZ", "Europe/Berlin"))
except Exception:  # noqa: BLE001 — ohne tzdata degradiert sauber auf UTC (altes Verhalten)
    _LOCAL_TZ = timezone.utc



def zeit_text(iso: "str | None") -> str:
    """„24.12.2026, 10:43 Uhr“ in Franks Zeitzone, so wie ein Modell und Frank es lesen."""
    try:
        return datetime.fromisoformat((iso or "").replace("Z", "+00:00")).astimezone(_LOCAL_TZ).strftime("%d.%m.%Y, %H:%M Uhr")
    except ValueError:
        return (iso or "")[:16]


_DAY_RE = re.compile(r"\d{4}-\d{2}-\d{2}")


def _parse_local_day(day: str | None) -> "datetime | None":
    """YYYY-MM-DD -> lokaler Tagesbeginn (SB_TZ) oder None. Faengt kalendarisch ungueltige Daten
    ab (z.B. 2026-02-30, 2026-13-01): das Muster passt zwar dem Regex, strptime wirft aber
    ValueError -> None (kein HTTP 500)."""
    if not day or not _DAY_RE.fullmatch(day):
        return None
    try:
        return datetime.strptime(day, "%Y-%m-%d").replace(tzinfo=_LOCAL_TZ)
    except ValueError:
        return None


def local_day_bounds(day_from: str | None, day_to: str | None) -> tuple[str | None, str | None]:
    """Lokale Tagesgrenzen (SB_TZ, Default Europe/Berlin) -> UTC-Instants im gespeicherten
    created_at-Format. Ungueltige/kalendarisch unmoegliche Datums-Strings -> None."""
    gte = lte = None
    start = _parse_local_day(day_from)
    if start is not None:
        gte = start.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    end_day = _parse_local_day(day_to)
    if end_day is not None:
        end = end_day + timedelta(days=1)
        lte = (end.astimezone(timezone.utc) - timedelta(seconds=1)).strftime("%Y-%m-%dT%H:%M:%SZ")
    return gte, lte


def _created_in_bounds(created: str, gte: str | None, lte: str | None) -> bool:
    """Vergleich im einheitlichen ISO-UTC-Format (lexikalisch = chronologisch)."""
    c = created or ""
    if gte and c < gte:
        return False
    if lte and c > lte:
        return False
    return True


def _coerce_brain_limit(key: str, value: Any) -> int:
    low, high = BRAIN_LIMIT_BOUNDS[key]
    try:
        n = int(value)
    except (TypeError, ValueError):
        n = DEFAULT_BRAIN_LIMITS[key]
    return max(low, min(high, n))


def current_brain_limits() -> dict[str, int]:
    return {
        "chunk_chars": CHUNK_CHARS,
        "chunk_overlap": CHUNK_OVERLAP,
        "search_overfetch_factor": SEARCH_OVERFETCH_FACTOR,
        "search_date_overfetch_factor": SEARCH_DATE_OVERFETCH_FACTOR,
        "bm25_candidate_factor": BM25_CANDIDATE_FACTOR,
        "bm25_min_candidates": BM25_MIN_CANDIDATES,
        "recall_boost_promille": RECALL_BOOST_PROMILLE,
    }


def apply_brain_limits(limits: dict[str, Any]) -> dict[str, int]:
    global CHUNK_CHARS, CHUNK_OVERLAP, SEARCH_OVERFETCH_FACTOR, SEARCH_DATE_OVERFETCH_FACTOR
    global BM25_CANDIDATE_FACTOR, BM25_MIN_CANDIDATES, RECALL_BOOST_PROMILLE
    clean = {k: _coerce_brain_limit(k, limits.get(k, DEFAULT_BRAIN_LIMITS[k])) for k in DEFAULT_BRAIN_LIMITS}
    clean["chunk_overlap"] = min(clean["chunk_overlap"], max(0, clean["chunk_chars"] - 1))
    CHUNK_CHARS = clean["chunk_chars"]
    CHUNK_OVERLAP = clean["chunk_overlap"]
    SEARCH_OVERFETCH_FACTOR = clean["search_overfetch_factor"]
    SEARCH_DATE_OVERFETCH_FACTOR = clean["search_date_overfetch_factor"]
    BM25_CANDIDATE_FACTOR = clean["bm25_candidate_factor"]
    BM25_MIN_CANDIDATES = clean["bm25_min_candidates"]
    RECALL_BOOST_PROMILLE = clean["recall_boost_promille"]
    return clean


def load_brain_limits() -> dict[str, int]:
    merged = dict(DEFAULT_BRAIN_LIMITS)
    try:
        if LIMITS_FILE.exists():
            stored = json.loads(LIMITS_FILE.read_text(encoding="utf-8"))
            if isinstance(stored, dict):
                merged.update({k: stored[k] for k in DEFAULT_BRAIN_LIMITS if k in stored})
    except Exception as e:  # noqa: BLE001
        _log(logging.WARNING, "runtime-limits.json nicht lesbar — nutze Defaults", err=str(e))
    return apply_brain_limits(merged)


def save_brain_limits(update: dict[str, Any]) -> dict[str, int]:
    cur = current_brain_limits()
    for k in DEFAULT_BRAIN_LIMITS:
        if k in update:
            cur[k] = update[k]
    clean = apply_brain_limits(cur)
    LIMITS_FILE.parent.mkdir(parents=True, exist_ok=True)
    tmp = LIMITS_FILE.with_suffix(".tmp")
    tmp.write_text(json.dumps(clean, ensure_ascii=False, indent=2), encoding="utf-8", newline="\n")
    os.replace(tmp, LIMITS_FILE)
    return clean


load_brain_limits()


# ---------------------------------------------------------------------------
# Clients: Qdrant + Gemini-Embedding (Init-Fehler verschlucken wir NICHT)
# ---------------------------------------------------------------------------
qc = None            # Qdrant-Client
gclient = None       # Gemini-Client
init_error: str | None = None

# Startbedingungen pruefen (Sonden) — Verletzungen sind Konfig-Fehler, nicht still
probe(bool(GEMINI_API_KEY), "GEMINI_API_KEY fehlt")
probe(bool(SB_API_KEY) and len(SB_API_KEY) >= 32, "SB_API_KEY fehlt/zu kurz")
probe(bool(QDRANT_API_KEY), "QDRANT_API_KEY fehlt")
probe(EMBED_DIMS in (768, 1536, 3072), "EMBED_DIMS unerwartet (gemini-embedding-2: 768/1536/3072)", dims=EMBED_DIMS)

# Optionaler Datetime-Range-Filter (qdrant-client >= ~1.8). Fehlt er -> Datum-Filter in /search
# degradiert sauber auf einen Python-Nachfilter (Funktionserhalt, Direktive #3).
try:
    from qdrant_client.models import DatetimeRange
    HAS_DATETIME_RANGE = True
except Exception:  # noqa: BLE001
    DatetimeRange = None  # type: ignore
    HAS_DATETIME_RANGE = False

def _init_store() -> None:
    """Gemini-/Qdrant-Clients verbinden + Collection/Indizes sicherstellen. Laeuft beim Start und
    wird von _require_store NACHGEHOLT, wenn der Start am Qdrant-Boot-Race scheiterte (compose
    depends_on wartet nur auf START, nicht 'bereit' — docker.md §3). Vorher blieb der Container
    dann DAUERHAFT degraded/503 bis zum manuellen Neustart (Self-Healing, Direktive #3)."""
    global qc, gclient, init_error
    # Timeout PFLICHT (fastapi.md Kurzcheck #5 / ai-agent §3.3): ohne haengt ein toter Google-Call
    # unbegrenzt und bindet einen anyio-Threadpool-Worker. google-genai erwartet Millisekunden.
    gclient = genai.Client(api_key=GEMINI_API_KEY,
                           http_options=genai_types.HttpOptions(timeout=60_000))
    # url=http://... -> kein TLS (api_key wuerde sonst https=True erzwingen). Almanach qdrant.md §4.
    qc = QdrantClient(url=QDRANT_URL, api_key=QDRANT_API_KEY or None, timeout=30.0)

    # Collection sicherstellen (Cosine: Qdrant normalisiert intern -> keine Eigen-Normalisierung noetig)
    _existing = [c.name for c in qc.get_collections().collections]
    if COLLECTION not in _existing:
        qc.create_collection(
            collection_name=COLLECTION,
            vectors_config=VectorParams(size=EMBED_DIMS, distance=Distance.COSINE),
        )
        _log(logging.INFO, "Collection angelegt", collection=COLLECTION, dims=EMBED_DIMS)
    # Payload-Indizes fuer schnelle/zuverlaessige Filter (idempotent — Fehler ignorieren)
    for _field in ("doc_id", "title", "category", "categories", "parent", "parents", "user_id", "source", "layer"):
        try:
            qc.create_payload_index(collection_name=COLLECTION, field_name=_field, field_schema="keyword")
        except Exception:  # noqa: BLE001 — Index existiert bereits / nicht kritisch
            pass
    # Datetime-Index auf created_at -> native, schnelle Datums-Filter in /search ("letzten Monat").
    # Idempotent; arbeitet auf den bestehenden RFC3339-Werten (kein Backfill noetig).
    if HAS_DATETIME_RANGE:
        try:
            qc.create_payload_index(collection_name=COLLECTION, field_name="created_at", field_schema="datetime")
            qc.create_payload_index(collection_name=COLLECTION, field_name="inhalt_am", field_schema="datetime")
        except Exception:  # noqa: BLE001 — Index existiert bereits / nicht kritisch
            pass
    # Entity-Register (Level-2 Nr. 36, Hub-and-Spoke): zweite, KLEINE Collection — eine Entitaet
    # (Person/Ort/Geraet/Projekt/Praeparat/...) je Punkt, mit verknuepften doc_ids im Payload.
    # Vektor = Embedding des Namens+Typs+Aliases (fuers fuzzy Wiederfinden). KEIN Voll-Graph
    # (belegt Overkill, memory-evolution Kurzcheck #6).
    if ENTITY_COLLECTION not in _existing:
        qc.create_collection(
            collection_name=ENTITY_COLLECTION,
            vectors_config=VectorParams(size=EMBED_DIMS, distance=Distance.COSINE),
        )
        _log(logging.INFO, "Entity-Collection angelegt", collection=ENTITY_COLLECTION, dims=EMBED_DIMS)
    for _field in ("name_key", "type", "user_id"):
        try:
            qc.create_payload_index(collection_name=ENTITY_COLLECTION, field_name=_field, field_schema="keyword")
        except Exception:  # noqa: BLE001 — Index existiert bereits / nicht kritisch
            pass
    init_error = None
    _log(logging.INFO, "Speicher initialisiert", embed_model=EMBED_MODEL, dims=EMBED_DIMS,
         collection=COLLECTION, qdrant_url=QDRANT_URL)


try:
    from google import genai
    from google.genai import types as genai_types
    from qdrant_client import QdrantClient
    from qdrant_client.models import (
        Distance,
        FieldCondition,
        Filter,
        MatchAny,
        MatchExcept, MatchValue,
        PointStruct,
        VectorParams,
    )

    _init_store()
except Exception as e:  # noqa: BLE001 — Init-Fehler vollstaendig festhalten, nicht still
    init_error = f"{type(e).__name__}: {e}"
    qc = None
    gclient = None
    log.error("Speicher-Init fehlgeschlagen (Self-Healing versucht es bei Requests erneut)", exc_info=True)

# Re-Init-Drossel fuer das Self-Healing (max. 1 Versuch alle 5s, thread-sicher — Threadpool-Handler)
_init_retry_lock = threading.Lock()
_init_last_attempt = 0.0

# Sichtbarer Patch-Stand: Detail-/Such-APIs liefern den ursprünglichen Speicherzeitpunkt fuer das Dashboard aus.
# 1.20.0 (Tiefen-Debugging PERFORMANCE 2026-07-02): (a) embed_many — Chunk-Vektoren werden je
# Schreibweg (store/update/entry-category/entry-categories/trash-restore/reembed-all) GEBUENDELT
# in Batches (SB_EMBED_BATCH=16) statt seriell je Chunk embedded: identische Vektoren, aber ein
# 150-Chunk-Dokument macht ~10 statt 150 Gemini-Round-Trips (Speichern grosser Docs: Minuten -> Sekunden);
# (b) category-counts + /list + resolve_title scannen nur noch Chunk 0 je Dokument (Metadaten sind in
# jedem Chunk identisch, Ergebnis doc_id-dedupliziert EXAKT gleich, Scan ~5x kleiner — category-counts
# laeuft bei JEDEM 20s-Dashboard-Poll); (c) Payload-Eingrenzung fuer backfill-parent (nur category/
# parent statt aller full_texts — qdrant-§8-OOM-Klasse), /purge (nur doc_id), _doc_id_exists +
# update-leftover-Probe (with_payload=False), /store-Existenzcheck (nur created_at). Alles
# verhaltensneutral: gleiche Antworten, gleiche Zaehlungen, gleiche Vektoren.
# Alt: 1.19.0 (Tiefen-Debugging 2026-07-02): (a) /by-date OOM-sicher (chunk_index=0 + nativer Datums-Filter
# statt ALLE Chunks ALLER Docs mit full_text zu laden — gleiche Fehlerklasse wie 1.13.x/1.14, qdrant §8);
# (b) rename-category/detach-category pflegen jetzt AUCH das Multi-Category-Array 'categories' +
# 'parent'/'parents' (seit 1.11.0 blieben Eintraege unter dem ALTEN Namen zaehl-/findbar, detach war
# fuer Array-Eintraege wirkungslos — cats_from_payload bevorzugt das Array); (c) Papierkorb speichert
# die Mehrfach-Kategorien mit (Restore verlor sie, nur die primaere blieb); (d) Embedding-Tages-Zaehler
# thread-sicher (Handler laufen im Threadpool); (e) /reembed-all laedt den Bestand seitenweise per
# retrieve statt ALLE Volltexte auf einmal (OOM-Backstop); (f) Self-Healing-Init: scheitert der Start
# am Qdrant-Boot-Race, holt _require_store die Initialisierung throttled nach (vorher blieb der
# Container dauerhaft 'degraded'/503 bis zum manuellen Neustart).
# 1.21.0 (Level-2 Such-Intelligenz, 2026-07-04): (a) HYBRID-SUCHE — /search kombiniert die
# semantische Vektorsuche mit einer BM25-Stichwortsuche ueber ALLE Chunk-Texte (+Titel/Kategorien)
# und fusioniert beide Ranglisten per RRF (Reciprocal Rank Fusion, k=60). Exakte Begriffe
# (Geraetenamen, Praeparate, Projektnamen), die das Embedding "verwaescht", treffen jetzt sicher.
# Bewusst IN-PROZESS statt Qdrant-Sparse-Migration: null Risiko am Produktivbestand, kein
# fastembed/ONNX im Image; Index cached (TTL + Invalidierung bei jedem Schreibweg), laedt NUR
# chunk_text/Metadaten (nie full_text -> kein OOM, qdrant §8). Notaus: SB_HYBRID=0.
# (b) ENTITY-REGISTER (Hub-and-Spoke, leichtes Entity-Linking statt Voll-Graph — memory-evolution
# Kurzcheck #6): zweite Collection 'brain_entities' mit REINEN Speicher-Endpunkten
# /entities/upsert|find|list|docs|delete (KEIN LLM — brain-api bleibt stummer Speicher; die
# Extraktion macht der Agent). Entity = Name+Typ+Aliases+verknuepfte doc_ids, Vektor fuers
# fuzzy Wiederfinden. /entities/docs raeumt tote doc_ids lazy auf (Self-Healing).
# Antwort-Felder /search additiv erweitert: matched_by, dense_score, bm25_rank, retrieval.
# 1.22.0: /entities/list?with_docs=1 liefert zusaetzlich die verknuepften doc_ids je Entitaet —
# der Nachtschicht-Bibliothekar (librarian) braucht sie fuer den Nachzuegler-Lauf (Eintraege OHNE
# Entity-Verknuepfung finden). Rein additiv, Default-Antwort unveraendert.
# Alt: 1.21.1: /purge raeumt jetzt AUCH die Entitaeten des eval-Test-Nutzers auf (der erweiterte
# Eval-Check legt Test-Entitaeten an) + invalidiert den BM25-Cache (purge lief an _delete_doc vorbei).
VERSION = "1.24.0 (06.07.2026, 17:23 Uhr)"  # 1.24.0: Dashboard-Limits vervollstaendigt. Zusaetzlich zu Chunking, dense Overfetch und BM25 ist jetzt auch search_date_overfetch_factor persistent ueber /limits einstellbar; Datumsfragen ohne nativen DatetimeRange-Fallback koennen damit gruendlicher suchen, ohne die uebrigen Suchpfade zu veraendern. Alt: 1.23.0.

VERSION = "1.26.0 (08.07.2026, 18.50 Uhr)"  # 1.26.0: UMSTIEG AUF gemini-embedding-2 (3072 Dim, GA). task_type -> Text-Praefixe (Dokument 'title: … | text: …', Suchanfrage 'task: search result | query: …'); embed_many nutzt bei E2 EINEN Call je Text (eine Liste wuerde AGGREGIEREN, bugs/apis/google-gemini-api.md §J23), parallel ueber ThreadPool (SB_EMBED_PARALLEL); Chunk-Default 12000 Zeichen (8192-Token-Limit statt 2048). Modell-abhaengig: Fallback auf gemini-embedding-001 (1536) bleibt allein per Env moeglich (task_type + Listen-Batch). Blau/Gruen-Migration via migrate_to_embedding2.py. Alt: 1.25.0.
VERSION = "1.27.0 (08.07.2026, 20.06 Uhr)"  # 1.27.0 (Frank-Wunsch 2026-07-08): gemini-embedding-001-Fallback KOMPLETT ausgebaut — nur noch gemini-embedding-2 (3072). IS_EMBED2-Verzweigung + Batch-Pfad (EMBED_BATCH) + '[Titel:…]'-Altpraefix entfernt; embed/embed_many/embed_input/_entity_embed_text sind reine E2-Logik. Verhalten fuer den Nutzer unveraendert (E2 lief bereits live). Wiederherstellung von -001 jederzeit reproduzierbar ueber docs/superpowers/specs + plans. Alt: 1.26.0.
VERSION = "1.27.1 (08.07.2026, 20:14 Uhr)"  # 1.27.1: FIX Kategorie-Doppelung Gespräche. Altbestand 'gespräche' und neue Kategorie 'Gespräche' werden Unicode-normalisiert, case-insensitiv erkannt und kanonisch als 'Gespräche' gezaehlt/abgerufen; neue Schreibwege normalisieren bekannte Varianten. Alt: 1.27.0.
VERSION = "1.27.2 (10.07.2026, 11:34 Uhr)"  # 1.27.2: Tiefen-Debugging-Haertung. Gemini-Embedding-Calls mit 60s-Timeout + Backoff-Retry (nur transiente 429/5xx/Netzfehler); Bearer-Vergleich konstantzeitig (hmac.compare_digest); limit=0-Zaehlpfad dedupliziert ueber chunk_index=0 + serverseitiges qc.count (identisches Ergebnis, ~5x weniger Scan); created_at-None-Guard in /by-date; Embedding-Tages-Cap liest unter Lock. Alt: 1.27.1.
VERSION = "1.28.0 (10.07.2026, 19:26 Uhr)"  # 1.28.0: Neuer read-only GET /entry/categories?doc_id=... liest Kategorien gezielt per doc_id+user_id aus genau einem Chunk und nur kleinen Metadatenfeldern. Alt: 1.27.2.
VERSION = "1.28.1 (10.07.2026, 19:40 Uhr)"  # 1.28.1: GET /entry/categories protokolliert seine gesamte Antwortzeit dauerhaft als checkpoint-Feld ms. Alt: 1.28.0.
VERSION = "1.34.0 (13.07.2026, 13:17 Uhr)"  # 1.34.0: NEU GET /by-id fuer direkte, vollstaendige Eintragsabrufe per doc_id. Das Dashboard nutzt ihn fuer die aufklappbaren Quellen in Bibliothekar-Vorschlaegen: auch Vorschlaege ohne Titel oder Kontextblock zeigen dadurch stets den echten Ziel-Eintrag, ohne Titelraten oder Bestandsscan. Alt: 1.29.0.
VERSION = "1.30.0 (10.07.2026, 21:39 Uhr)"  # 1.30.0 (Level-2 Gruppe A, Punkte 7+8 — Frank-Freigabe 2026-07-10): RECALL-VERSTAERKUNG + SANFTES VERGESSEN. NEU POST /entries/touch {doc_ids}: registriert einen Abruf — access_count+1 und last_accessed_at=jetzt (Vergessens-Uhr zurueckgestellt) per set_payload auf alle Chunks (reine Metadaten, Text/Vektor unberuehrt). /search boostet oft abgerufene Eintraege SANFT multiplikativ (neues Runtime-Limit recall_boost_promille, Default 50 = max +5 Prozent ab 20 Abrufen, 0 = AUS): wirkt auf den dense-Score UND den RRF-Fusions-Score. BEWUSST NUR positiver Bonus, KEIN Alters-Malus — Eintraege ohne Abrufe ranken EXAKT wie bisher (access_count=0 -> Faktor 1.0; Regressionsschutz/Funktionserhalt Direktive #3); das sanfte Vergessen entsteht relativ (Nicht-Abgerufenes faellt zurueck, weil Abgerufenes steigt), GELOESCHT oder GEFILTERT wird NIE — jeder Eintrag bleibt jederzeit auffindbar und holt sich mit einem Abruf seinen Boost zurueck (MemoryBank-Muster). Alt: 1.29.0.
VERSION = "1.31.0 (10.07.2026, 22:00 Uhr)"  # 1.31.0 (Level-2 Gruppe A, Punkt 4 — Frank-Freigabe 2026-07-10): BI-TEMPORALE FAKTEN. Optionale Payload-Felder valid_from/valid_until (YYYY-MM-DD), gesetzt AUSSCHLIESSLICH manuell ueber NEU PUT /entry/validity (Dashboard-Drawer) — NIE automatisch (Franks Vorgabe: kein automatisches Bewerten/Ersetzen). NICHTS wird geloescht oder gefiltert: abgelaufene Eintraege bleiben voll auffindbar, /search + by-title geben die Gueltigkeit nur als Kennzeichnung mit (der Agent sagt dann galt bis X). Alle Rebuild-Wege (Kategorie-Wechsel, PUT /entry, Papierkorb+Restore) ERHALTEN die Felder (Feld-Drift-Schutz qdrant.md Par. 9). Leeres Feld entfernt die Grenze (delete_payload). Wer will, fragt historisch (Wo wohnte ich 2024?) und aktuell (Wo wohne ich?) — beides bleibt beantwortbar. Alt: 1.30.0.
VERSION = "1.32.0 (11.07.2026, 13:25 Uhr)"  # 1.32.0: PUT /entry erzeugt Chunks und Embeddings vollständig VOR jeder Löschung, schreibt und verifiziert den neuen Stand zuerst und entfernt erst danach alte doc_id-/Rest-Chunks. Ein Embedding-, Budget- oder Upsert-Fehler kann den bisherigen Eintrag dadurch nicht mehr vorzeitig löschen. Alt: 1.31.0.
VERSION = "1.32.1 (11.07.2026, 19:51 Uhr)"  # 1.32.1: Atomare additive Kategorie-Zuordnung unter dem globalen Eintrags-Schreib-Lock verhindert verlorene parallele Ergänzungen. Alt: 1.32.0.
VERSION = "1.33.0 (12.07.2026, 17:56 Uhr)"  # 1.33.0 PERFORMANCE: BM25-Index-Rebuild laeuft nach Schreibwegen debounced im HINTERGRUND (statt dass die naechste Suche ihn bezahlt — vorher +~1s auf der ersten Suche nach jedem Chat-Turn, weil der Live-Gespraechs-Mirror den Index jedes Mal verwarf) + Single-Flight-Build (parallele Suchen bauen den Index nicht mehr N-fach gleichzeitig). Konsistenz unveraendert: keine Suche sieht je einen veralteten Index. Alt: 1.32.1.
VERSION = "1.33.1 (13.07.2026, 11:12 Uhr)"  # 1.33.1: Letzte Schutzschicht gegen automatische Programmier-Session-Eintraege. /store lehnt Titel/Text-Muster von Claude-Code- und OpenCode-Session-Protokollen unter Programmierung/Sessions ab. Alt: 1.33.0.
VERSION = "1.34.0 (13.07.2026, 13:17 Uhr)"  # 1.34.0: NEU GET /by-id fuer direkte, vollstaendige Eintragsabrufe per doc_id. Das Dashboard nutzt ihn fuer die aufklappbaren Quellen in Bibliothekar-Vorschlaegen: auch Vorschlaege ohne Titel oder Kontextblock zeigen dadurch stets den echten Ziel-Eintrag, ohne Titelraten oder Bestandsscan. Alt: 1.33.1.
VERSION = "1.34.1 (14.07.2026, 00:57 Uhr)"  # 1.34.1 (Debugging-Laeufe App+Server): Kategorie-max_length in EntryCategoryReq/RenameCategoryReq/DetachCategoryReq 60->120 — Angleich an die Agent-Registry (CategoryReq erlaubt 120): eine dort angelegte 61-120-Zeichen-Kategorie liess sich hier sonst nicht zuordnen/umbenennen (422), obwohl sie existierte. Alt: 1.34.0.
VERSION = "1.34.2 (14.07.2026, 11:26 Uhr)"  # 1.34.2: /store ersetzt Dokumente verifiziert mit Voll-Rollback statt Delete-before-Embed; /by-category liefert readiness aus Vor-/Nachpruefung und nie eine partielle Liste als vollstaendig. Alt: 1.34.1.
VERSION = "1.35.0 (14.07.2026, 11:58 Uhr)"  # 1.35.0 (Cortex-Debugging-Loop 1): (a) DATENVERLUST-Schutz vervollstaendigt — /entry/category, /entry/categories und /trash/restore embedden VOR jeder Loeschung (Delete-before-Embed-Reste aus 1.32.0/1.34.2 beseitigt; ein 429/Gemini-Fehler kann keinen Eintrag mehr loeschen); (b) RAM: Rollback-Snapshots deduplizieren full_text auf EIN geteiltes String-Objekt und die Replace-Verifikation prueft text_len je Chunk + Chunk 0 wortwoertlich statt N full_text-Kopien zu laden (OOM-Klasse 1.13.x auf dem Schreibpfad beseitigt); (c) Embedding laeuft bei /store, PUT /entry, Kategorie-Wechseln und Restore VOR dem Schreib-Guard — parallele Schreibwege (20s-Gespraechs-Mirror) laufen nicht mehr in den 15s-Lock-Timeout (503); (d) ZEITZONEN-Fix: /by-date und alle /search-Datumsfilter rechnen lokale Tage (SB_TZ, Default Europe/Berlin) in UTC-created_at-Grenzen um — Eintraege von 00:00-02:00 Lokalzeit landeten am Vortag; (e) /search parent-Filter kanonisiert + Aliase (dense-Pfad fand 'gespraeche' vs 'Gespräche' nicht) und /search-Items liefern jetzt das categories-Array (Cortex-App verlor sonst beim Kategorie-Hinzufuegen ueber Suchtreffer sekundaere Kategorien); (f) /by-date: getrimmter Parameter, ungueltiges Format -> sofort leer statt Voll-Scan; (g) make_doc_id/_norm_cmp NFC-normalisiert (NFD-Titel erzeugten Duplikate statt zu ersetzen); (h) resolve_title Bracket-Guard — ein echtes '[…]'-Suffix wird nur als LLM-Dekoration abgestreift, wenn es eine Kategorie des Treffers ist (DELETE 'Plan [2026]' loeschte sonst 'Plan'); (i) BM25-Cache mit Generationszaehler (Build-Race konnte einen Vor-Schreib-Index bis 60s cachen); (j) PUT /entry mit leerem Titel behaelt den alten Titel (Eintrag blieb sonst 'titellos' auf der alten Titel-doc_id und wurde von /store ueberschrieben); (k) Entities: upsert/unlink serialisiert (Lost-Update-Race) und /entities/docs laedt Metadaten in EINEM MatchAny-Scroll + Volltexte nur fuer die finalen Top-N (statt N+1 Roundtrips mit allen Volltexten); Self-Healing mit frischem Re-Read unter dem Guard; (l) /by-category und /by-parent nehmen NEU limit=N (rein additiv, 0=alle wie bisher): nur die N aktuellsten Eintraege werden geliefert und NUR deren Volltexte geladen (das Dashboard zog sonst ALLE Volltexte einer Kategorie und warf alles bis auf die Seite weg); Antwortfeld total nennt die Gesamtzahl. Alt: 1.34.2.
VERSION = "1.36.0 (14.07.2026, 13:55 Uhr)"  # 1.36.0 (Cortex-Debugging-Loop 2): (a) /entry/categories/add nutzt optimistische Nebenlaeufigkeit (require_current_keys + Retry, max 4) statt @serialized_entry_write — das (bei grossen Docs minutenlange) Kategorie-Embedding von set_entry_categories lief bisher INNERHALB des globalen Schreib-Locks (reentranter RLock), wodurch ein paralleler /store-Mirror in den 15s-Lock-Timeout (503) lief; jetzt bleibt das Embedding IMMER ausserhalb des Locks, ein frischer category_key-Vergleich unter dem Guard sichert die Read-Modify-Write-Atomarität (kein verlorenes paralleles Hinzufuegen wie 1.32.1); (b) /by-parent bekommt denselben Ladefenster-/ready-Schutz wie /by-category (1.34.2): waehrend Neuaufbau/Reindex nie eine partielle Liste als vollstaendig, ready:False + sofort leer bei not-ready, Antwortfeld ready aus Vor-/Nachpruefung; (c) /entities/docs Self-Healing faengt except Exception statt nur den Guard-Timeout (HTTPException) — ein Qdrant-/Netzfehler bei set_payload kippt den bereits erfolgreichen Lese-Endpoint nicht mehr in 500 (best-effort wie purge); (d) /trash/restore zieht VOR delete+upsert unter dem Guard einen Payload+Vektor-Snapshot und rollt bei Upsert-Fehler exakt zurueck (Muster wie /store) — ein evtl. aktiver Eintrag gleicher doc_id (per /store neu angelegt) geht bei Teilfehler nicht mehr unwiederbringlich verloren; (e) /category-counts zaehlt kategorielose Nutz-Eintraege in total_distinct mit (any([]) war faelschlich False); (f) /entities/upsert: das EINE kurze Entity-Profil-Embedding laeuft bewusst weiter unter dem Lock (RMW auf aliases erschwert das Rausziehen, geringe Lock-Haltezeit) — Kommentar ergaenzt. Alt: 1.35.0.
VERSION = "1.37.0 (14.07.2026, 14:19 Uhr)"  # 1.37.0 (Cortex-Debugging-Loop 3): (a) FIX Regression aus 1.36.0 — require_current_keys war ueber Query(include_in_schema=False) DOCH extern bindbar (POST /entry/categories?require_current_keys=… → _CategoryConflict wird dort nicht gefangen → HTTP 500). Jetzt in eine interne Funktion _set_entry_categories_impl ausgelagert (KEINE FastAPI-Signatur → echt intern, nicht bindbar); der HTTP-Endpoint ist ein duenner Wrapper; add_entry_category ruft die Impl direkt. (b) WIEDERAUFERSTEHUNGS-Schutz: set_entry_categories/set_entry_category/update_entry prueften unter dem Guard nicht neu, ob der Eintrag noch existiert — ein nebenlaeufiger DELETE zwischen dem Lesen und dem Guard liess den Eintrag durch den deterministischen Upsert (Embedding-vor-Guard, 1.35.0) wiederauferstehen (User-Delete still rueckgaengig). Jetzt Existenz-Neupruefung unter dem Guard → 409 (bzw. _CategoryConflict→Retry→404 im add-Pfad) statt Neu-Anlage. (c) _entity_get Alias-Pfad: ungeschuetzter [0]-Zugriff auf einen frischen Scroll → IndexError/500 bei nebenlaeufigem /entities-DELETE zwischen den beiden Scrolls; jetzt if hit-Guard + weitersuchen. Alt: 1.36.0.
VERSION = "1.38.0 (14.07.2026, 15:00 Uhr)"  # 1.38.0 (Cortex-Debugging-Loop 5): (a) LOST-UPDATE-Schutz ueber optimistische Nebenlaeufigkeit (updated_at-Versionstoken + begrenzter Retry, max 4) auf allen drei Schreibwegen, die zu ERHALTENDE Felder AUSSERHALB des Guards lesen+embedden — set_entry_category (POST /entry/category), _set_entry_categories_impl (POST /entry/categories + /entry/categories/add) und update_entry (PUT /entry). Bisher pruefte der Guard nur die Existenz (Loop-3) bzw. im add-Pfad die Kategorie-Schluessel, NICHT ob sich der Dokumentinhalt (full_text/Titel/erhaltene Kategorien) waehrend des minutenlangen Embeddings aenderte: ersetzte ein paralleler /store oder PUT denselben Eintrag (Text V1→V2), schrieb die danach committende Operation den stalen full_text (V1) mit deterministischen Chunk-IDs zurueck → frischer Text V2 still weg. Neue interne _WriteConflict-Exception (analog _CategoryConflict, nie ungefangen — Loop-3-Lehre): unter dem Guard wird updated_at frisch nachgelesen; weicht es vom base_updated_at des ausserhalb gelesenen Standes ab → _WriteConflict → frisch neu lesen+embedden+neu versuchen (Embedding bleibt IMMER ausserhalb des Guards); nach den Retries HTTP 409. Impl bekommt Parameter expected_updated_at (Default None → kein Check → nie ungefangen); beide Wrapper kapseln den Aufruf in die Retry-Schleife; require_current_keys bleibt zusaetzlich (schuetzt gegen verlorene parallele Kategorie-ADDITION, gerade im Sub-Sekunden-Fenster gleicher updated_at). update_entry: Versionscheck VOR dem Upsert (direkt nach source_snapshot-Existenz) → Konflikt ohne Teil-Schreibvorgang zum Retry; Rollback-Logik unveraendert. Normalfall (kein Parallelschreiber) exakt unveraendert: updated_at gleich → genau ein Durchlauf. (b) /search: Datumsfeld GESETZT (date/date_from/date_to nicht-leer), aber _date_bounds leitet KEINE Grenze ab (kalendarisch unmoegliches Datum wie 2026-02-30 → (None,None)) → jetzt konsistent zu /by-date sofort leer (count 0) statt ungefiltert zu suchen und die Treffer faelschlich als datumsgefiltert auszugeben; Teil-Gueltigkeit (eine Seite gueltig) ergibt >=1 Grenze und ist NICHT betroffen. Alt: 1.37.0.
VERSION = "1.38.1 (19.07.2026, 13:06 Uhr)"  # 1.38.1: Kategorie-Listen koennen mit include_text=false nur Metadaten plus kurzen Vorschautext liefern; dadurch entfallen bis zu N serielle Volltext-Nachladeaufrufe fuer das Cortex-Dashboard. Standard bleibt include_text=true und damit abwaertskompatibel. Alt: 1.38.0.
VERSION = "1.38.2 (19.07.2026, 13:17 Uhr)"  # 1.38.2: Der reine Listen-Vorschautext ist auf 320 Zeichen begrenzt; das Dashboard zeigte ohnehin nur 260. Volltextabrufe bleiben unveraendert und vollstaendig. Alt: 1.38.1.
VERSION = "1.39.0 (22.12.2026, 15:47 Uhr)"  # 1.39.0: Langzeitgedächtnis für Jarvis. NEU /kontext, /kontext/merken, /kontext/stand, /kontext/warm (eigener, eingeschränkter Schlüssel SB_JARVIS_KEY). FLASCHENHALS behoben: Der BM25-Index lief nach 60 s ab, und die nächste Suche wartete 5 s auf den Neubau; jetzt antwortet der vorhandene Index sofort und erneuert sich im Hintergrund, unveränderte Chunks werden nicht neu zerlegt. Füllwörter zählen in der Stichwortsuche nicht mehr. Suchvektoren gleicher Fragen kommen aus einem kleinen Zwischenspeicher. Alt: 1.38.2.
VERSION = "1.39.1 (22.12.2026, 16:07 Uhr)"  # 1.39.1 (Review): Index nur aus vollständig geladenem Qdrant und nach JEDER Payload-Änderung verworfen (auch Umbenennen, Lösen, Gültigkeit); /kontext filtert Technik schon in Qdrant, sucht Anschlussfragen erst allein, zählt unbekannte Fragewörter mit, trifft Wortstämme, rechnet Gültigkeit in Ortszeit und wartet nie auf Google-Wiederholungen; /kontext/merken ersetzt auch bei gleichzeitigen Aufrufen nichts. Alt: 1.39.0.
VERSION = "1.39.2 (22.12.2026, 16:19 Uhr)"  # 1.39.2: /kontext liefert auf Wunsch bis zu 30 statt 12 Einträge. Alt: 1.39.1.
VERSION = "1.40.0 (22.12.2026, 17:52 Uhr)"  # 1.40.0: PUT /entry nimmt optional erwartet_stand (updated_at) und lehnt mit 409 ab, wenn der Eintrag inzwischen anders ist. Grundlage für gezielte Textänderungen. Alt: 1.39.2.
VERSION = "1.40.1 (22.12.2026, 18:13 Uhr)"  # 1.40.1 (Review): erwartet_stand vergleicht unter der Schreibsperre auch den Text, zwei Änderungen in derselben Sekunde überschreiben sich nicht. Alt: 1.40.0.
VERSION = "1.40.2 (22.12.2026, 18:26 Uhr)"  # 1.40.2: /kontext/merken liefert die doc_id mit. Alt: 1.40.1.
VERSION = "1.42.1 (23.12.2026, 00:25 Uhr)"  # 1.42.1 (Review): Kategorien überstehen auch das Umbenennen in Entropie Reductor ohne Kennung, /store nennt die gespeicherten. 1.42.0: /store behält beim Ersetzen alle Kategorien, /kontext/merken mit mehreren Kategorien, /kontext/eintraege, /entry/categories mit erwartet. 1.41.0: /kontext/stand zählt exakt in Qdrant und liefert die Anzahl je Kategorie, Technik getrennt. Alt: 1.40.2.
VERSION = "1.43.0 (24.12.2026, 11:01 Uhr)"  # 1.43.0: Zeitstrahl. Jede Änderung wird mit Zeitpunkt, Herkunft und Unterschied dauerhaft festgehalten (zeitstrahl.py), Aktualität zählt nur Inhaltliches (inhalt_am), /by-title löscht in den Papierkorb, Umbenennen überschreibt keinen fremden Eintrag. NEU /kontext/bestand, /kontext/zeitstrahl, /kontext/ereignisse.
VERSION = "1.43.1 (24.12.2026, 12:10 Uhr)"  # 1.43.1 (Review: Zeitstrahl übersteht eine beschädigte Datei und einen späten Qdrant, Wiederherstellen trifft die gemeinte Fassung, Reihenfolge der Kategorien zählt, neuer Text erbt keine abgelaufene Gültigkeit). Alt: 1.43.0.
VERSION = "1.44.0 (24.12.2026, 15:18 Uhr)"  # 1.44.0: Herkunft. Jede Fassung trägt App oder Oberfläche, Zeit, Chat-Titel und Kennung (X-Quelle, X-Gespraech, X-Kennung); /kontext, /search, /by-title, /by-id liefern „herkunft“, NEU /zeitstrahl/herkunft.
VERSION = "1.44.1 (24.12.2026, 15:30 Uhr)"  # 1.44.1 (Review): Zusammenlegen übernimmt jede Herkunft einzeln, Zurücknehmen löst sie wieder, volle Platte legt den Zeitstrahl nicht beiseite, geleerter Papierkorb vergisst auch Chat und Herkunftssatz.
VERSION = "1.45.0 (24.12.2026, 19:44 Uhr)"  # 1.45.0: Lesen findet Einträge auch ohne den „Stand …“ im Titel und unter einem früheren Titel (/by-title mit gemeint, /kontext/zeitstrahl).
VERSION = "1.45.1 (24.12.2026, 19:51 Uhr)"  # 1.45.1 (Review): Aufgelöst wird nur bei genau einem Kandidaten, ein später gelöschter Namensvetter verhindert es, „Konto-Stand“ ist kein Zeitstempel, die Antwort nennt nur_stand.
VERSION = "1.45.2 (31.12.2026, 22:27 Uhr)"  # 1.45.2: Auch ein mehrfach angehängter Stand im Titel gilt als derselbe Eintrag; Standnummern und Orte („Stand 4012“, „Stand Augsburg“) zählen nicht als Datum.

# Startup-Banner (Observability-First: Log-Pfad + Version EINMAL ausgeben)
_log(logging.INFO, "brain-api startet", version=VERSION, log_path=LOG_PATH)

# ---------------------------------------------------------------------------
# Defense-in-Depth-Kostenbremse (harter Cap liegt beim Google-AI-Studio-Budget)
# ---------------------------------------------------------------------------
_embed_calls = {"day": str(date.today()), "count": 0}
_embed_lock = threading.Lock()  # Handler laufen im Threadpool (def) -> Zaehler-Mutation thread-sicher halten


def _guard_embed_budget(n: int = 1) -> None:
    today = str(date.today())
    with _embed_lock:
        if _embed_calls["day"] != today:
            _embed_calls["day"], _embed_calls["count"] = today, 0
        _embed_calls["count"] += n
        current = _embed_calls["count"]   # unter dem Lock lesen (kein Race mit parallelen Handlern)
    if current > MAX_EMBED_CALLS_PER_DAY:
        _log(logging.ERROR, "Embedding-Tages-Cap erreicht", count=current, cap=MAX_EMBED_CALLS_PER_DAY)
        raise HTTPException(status_code=429, detail="Taegliches Embedding-Limit erreicht (Sicherheits-Cap)")


# ---------------------------------------------------------------------------
# Kern-Helfer: Chunking, Embedding, IDs
# ---------------------------------------------------------------------------
def chunk_text(text: str) -> list[str]:
    """Zerlegt langen Text fuer die SUCHE in ueberlappende Stuecke. Beruehrt den
    1:1-Volltext NICHT — der wird separat im Payload gehalten."""
    if len(text) <= CHUNK_CHARS:
        return [text]
    out: list[str] = []
    start = 0
    step = max(1, CHUNK_CHARS - CHUNK_OVERLAP)
    while start < len(text):
        out.append(text[start:start + CHUNK_CHARS])
        start += step
    return out


def _embed_call(content: str):
    """EIN embed_content-Call mit kleinem Retry gegen TRANSIENTE Google-Fehler (429/5xx/Netz/Timeout).
    Permanente Fehler (400/401/403 …) schlagen sofort durch — die soll niemand wegretryen.
    Backoff blockiert nur den eigenen Threadpool-Worker (Handler sind def), nie den Event-Loop.
    (ai-agent-frameworks.md §6.2: Backoff statt Sofort-Retry; fastapi.md §3: Timeouts + begrenzte Retries.)"""
    last: Exception | None = None
    for attempt in range(3):
        try:
            return gclient.models.embed_content(
                model=EMBED_MODEL,
                contents=content,
                config=genai_types.EmbedContentConfig(output_dimensionality=EMBED_DIMS),
            )
        except Exception as e:  # noqa: BLE001 — klassifizieren, gezielt retryen, sonst durchreichen
            code = getattr(e, "code", None) or getattr(getattr(e, "response", None), "status_code", None)
            name = type(e).__name__.lower()
            transient = code in (429, 500, 502, 503, 504) or "timeout" in name or "connect" in name or "transport" in name
            last = e
            if not transient or attempt == 2:
                raise
            wait = 2.0 * (attempt + 1)
            _log(logging.WARNING, "Gemini-Embedding transient fehlgeschlagen — Retry",
                 versuch=attempt + 1, wartezeit_s=wait, fehler=type(e).__name__, code=code)
            time.sleep(wait)
    raise last  # pragma: no cover — logisch unerreichbar (raise oben), Sicherheitsnetz


# Vektoren der letzten Fragen: Dieselbe Frage (Wiederholung, Jarvis und danach recall) kostet keinen zweiten Google-Aufruf.
FRAGE_VEKTOREN_MAX = 256
_frage_vektoren: "OrderedDict[str, array]" = OrderedDict()
_frage_vektoren_lock = threading.Lock()


def embed(text: str, task_type: str) -> list[float]:
    """Text -> Vektor via gemini-embedding-2. task_type ist der interne Modus-Indikator: bei
    'RETRIEVAL_QUERY' wird das offizielle Query-Praefix vorangestellt; Dokumente sind bereits via
    embed_input als 'title: … | text: …' formatiert. task_type wird NICHT an die API gesendet
    (bei gemini-embedding-2 entfernt, bugs/apis/google-gemini-api.md §J24)."""
    frage = task_type == "RETRIEVAL_QUERY"
    if frage and (gemerkt := _frage_vektor_gemerkt(text)) is not None:
        return gemerkt
    resp = _embed_call(f"task: search result | query: {text}" if frage else text)
    vec = list(resp.embeddings[0].values)
    ok = probe(len(vec) == EMBED_DIMS, "Embedding-Dimension weicht ab", got=len(vec), want=EMBED_DIMS)
    if frage and ok:
        _frage_vektor_merken(text, vec)
    return vec


def _frage_vektor_gemerkt(text: str) -> "list[float] | None":
    with _frage_vektoren_lock:
        gemerkt = _frage_vektoren.get(text)
        if gemerkt is None:
            return None
        _frage_vektoren.move_to_end(text)
        return list(gemerkt)


def _frage_vektor_merken(text: str, vec: list[float]) -> None:
    with _frage_vektoren_lock:
        _frage_vektoren[text] = array("f", vec)   # 12 KB statt 100 KB je Frage
        while len(_frage_vektoren) > FRAGE_VEKTOREN_MAX:
            _frage_vektoren.popitem(last=False)


def _frage_vektor_schnell(text: str) -> list[float]:
    """Suchvektor für /kontext: ein Versuch, 10 s Zeitlimit (das Minimum von Google). Die Wiederholungen von _embed_call
    hielten bei einer Google-Störung die Plätze im Pool minutenlang besetzt, und neue Fragen bekamen keinen Vektor mehr."""
    gemerkt = _frage_vektor_gemerkt(text)
    if gemerkt is not None:
        return gemerkt
    resp = gclient.models.embed_content(
        model=EMBED_MODEL, contents=f"task: search result | query: {text}",
        config=genai_types.EmbedContentConfig(output_dimensionality=EMBED_DIMS, http_options=genai_types.HttpOptions(timeout=10_000)))
    vec = list(resp.embeddings[0].values)
    if probe(len(vec) == EMBED_DIMS, "Embedding-Dimension weicht ab", got=len(vec), want=EMBED_DIMS):
        _frage_vektor_merken(text, vec)
    return vec


def embed_many(texts: list[str], task_type: str) -> list[list[float]]:
    """MEHRERE Texte einbetten (gemini-embedding-2): EIN embed_content-Call je Text (eine Liste wuerde
    AGGREGIEREN, bugs/apis/google-gemini-api.md §J23), parallel ueber einen ThreadPool (der Handler
    laeuft selbst als def im anyio-Threadpool -> zulaessig, fastapi §1), Reihenfolge streng an den Index
    gebunden. Vektor-ANZAHL == Eingabe-Anzahl, sonst HART abbrechen (RuntimeError) statt Vektoren still
    falsch zuzuordnen (Direktive #3)."""
    def _one(t: str) -> list[float]:
        content = f"task: search result | query: {t}" if task_type == "RETRIEVAL_QUERY" else t
        r = _embed_call(content)
        v = list(r.embeddings[0].values)
        probe(len(v) == EMBED_DIMS, "Embedding-Dimension weicht ab", got=len(v), want=EMBED_DIMS)
        return v
    with ThreadPoolExecutor(max_workers=max(1, EMBED_PARALLEL)) as ex:
        out = list(ex.map(_one, texts))   # ex.map bewahrt die Eingabe-Reihenfolge
    if len(out) != len(texts):
        raise RuntimeError(f"Einzel-Embedding: {len(out)} Vektoren fuer {len(texts)} Texte")
    return out


def _upsert_batched(points: list, wait: bool = True) -> None:
    """Upsert, der das Qdrant-Request-Limit (~32 MB) NICHT sprengt. Weil der 1:1-Volltext
    (full_text) in JEDEM Chunk haengt, kann ein grosses Dokument (viele Chunks) ein einzelnes
    Upsert ueber 32 MB treiben -> Qdrant lehnt mit 400 ab (Frank-Bug 2026-06-25: 600k-Zeichen-
    Dokument ≈ 102 MB Payload). Wir splitten in Batches unter UPSERT_MAX_BYTES. Funktionserhaltend:
    es werden DIESELBEN Punkte mit DENSELBEN Payloads gespeichert, nur ueber mehrere Requests."""
    batch: list = []
    size = 0
    for p in points:
        pl = p.payload or {}
        # text_len ZENTRAL fuer ALLE Schreibwege: die Dokumentgroesse (= len full_text) als kleines
        # Zahl-Feld mitspeichern, damit Listen/Zaehlungen die Groesse OHNE den vollen Text laden
        # koennen (chars-Anzeige in list_memories; Frank-Bug 2026-06-26 — sonst muesste man full_text
        # in den RAM ziehen = OOM-Gefahr). full_text ist 1:1 in jedem Chunk -> len ist eindeutig.
        pl["text_len"] = len(pl.get("full_text") or "")
        p.payload = pl
        est = len((pl.get("full_text") or "").encode("utf-8")) + len(pl.get("chunk_text") or "") + 8192
        if batch and size + est > UPSERT_MAX_BYTES:
            qc.upsert(collection_name=COLLECTION, points=batch, wait=wait)
            batch, size = [], 0
        batch.append(p)
        size += est
    if batch:
        qc.upsert(collection_name=COLLECTION, points=batch, wait=wait)
    _bm25_invalidate()   # Hybrid-Suche: Stichwort-Index beim naechsten /search frisch bauen


def make_doc_id(user_id: str, title: str | None) -> str:
    """Titel -> deterministische doc_id (gleicher Titel = gleiche ID = ueberschreiben).
    Ohne Titel -> frische UUID (neuer Eintrag)."""
    if title and title.strip():
        # NFC-Normalisierung: 'Café' in NFC und NFD (macOS-Paste) muss DIESELBE doc_id ergeben,
        # sonst entsteht statt Ersetzen ein optisch identisches Duplikat. Bestand ist NFC -> Hashes
        # bestehender Eintraege bleiben unveraendert (lower() bewusst beibehalten, kein casefold —
        # das wuerde ß-Titel-Hashes des Bestands aendern).
        key = unicodedata.normalize("NFC", title.strip()).lower()
        h = hashlib.sha1(f"{user_id}::{key}".encode("utf-8")).hexdigest()[:24]
        return f"t_{h}"
    return f"d_{uuid.uuid4().hex}"


# ---------------------------------------------------------------------------
# Toleranter Titel-Resolver (Frank-Bug 2026-06-27, OpenCode/DeepSeek)
# ---------------------------------------------------------------------------
# make_doc_id hasht den Titel EXAKT (lower+strip) -> jeder Fremdzusatz = Miss. Schwache LLMs
# rekonstruieren den Titel aus der /list- bzw. MCP-list_memories-Zeile "{Titel} [{Kategorie}] —
# {N} Zeichen" und haengen dabei das " [Kategorie]"-Suffix (oder " — N Zeichen" / die fuehrende
# Listennummer "92.") faelschlich AN den Titel -> /by-title fand den Eintrag nie. resolve_title
# macht den Abruf tolerant, OHNE den schnellen exakten Hauptpfad zu aendern (rein additiv,
# funktionserhaltend; Direktive #3). Eindeutigkeits-Pflicht: lieber "nicht gefunden" als der
# falsche Eintrag.
_LIST_NUM_PREFIX = re.compile(r"^\s*\d+\.\s+")                                 # "92. " am Anfang
_SIZE_SUFFIX = re.compile(r"\s*[—–-]\s*\d[\d.,]*\s*Zeichen\s*$", re.IGNORECASE)  # " — 2121 Zeichen" am Ende
_CAT_SUFFIX = re.compile(r"\s*\[[^\[\]]*\]\s*$")                               # " [Programmierung/Rules]" am Ende


def strip_list_decorations(title: str) -> str:
    """Entfernt Listen-Dekorationen, die LLMs faelschlich an den Titel kleben: fuehrende
    Listennummer, abschliessendes ' — N Zeichen' und abschliessendes ' [Kategorie]'. In einer
    Schleife, weil sie kombiniert auftreten ('92. Titel [Kat] — N Zeichen')."""
    prev, out = None, title
    while out != prev:
        prev = out
        out = _SIZE_SUFFIX.sub("", out)
        out = _CAT_SUFFIX.sub("", out)
        out = _LIST_NUM_PREFIX.sub("", out)
        out = out.strip()
    return out


def _norm_cmp(s: str) -> str:
    """Vergleichsnormalform: Dekorationen abstreifen, Whitespace kollabieren, NFC, lowercase."""
    return unicodedata.normalize("NFC", re.sub(r"\s+", " ", strip_list_decorations(s)).strip()).lower()


_BRACKET_INNER = re.compile(r"\[([^\[\]]*)\]\s*$")


def _stripped_bracket(title: str) -> str | None:
    """Inhalt des '[…]'-Suffixes, das strip_list_decorations entfernen wuerde (None = keins)."""
    t = _SIZE_SUFFIX.sub("", title or "").strip()
    m = _BRACKET_INNER.search(t)
    if not m:
        return None
    inner = m.group(1).strip()
    return inner or None


def _entry_has_category(doc_id: str, cat: str) -> bool:
    """Prueft, ob ein Eintrag die Kategorie (oder deren Haupt-Teil) traegt — fuer den
    Bracket-Guard in resolve_title: '[X]' darf nur als LLM-Listen-Dekoration abgestreift
    werden, wenn X wirklich eine Kategorie des gefundenen Eintrags ist."""
    pts = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]),
                  limit=1, with_payload=["category", "categories", "parent", "parents"])
    if not pts:
        return False
    pl = pts[0].payload or {}
    keys = {category_key(x) for x in cats_from_payload(pl)}
    keys |= {category_key(x) for x in (pl.get("parents") or []) if isinstance(x, str)}
    if pl.get("parent"):
        keys.add(category_key(pl.get("parent")))
    return category_key(cat) in keys


def _doc_id_exists(doc_id: str) -> bool:
    # with_payload=False (Performance 2026-07-02): fuer den Existenz-Check braucht es KEINEN Payload —
    # vorher wurde der volle full_text (bei grossen Docs bis 1,4 MB) nur fuer ein bool geladen.
    return bool(_scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]),
                        limit=1, with_payload=False))


def resolve_title(user_id: str, title: str) -> "tuple[str, str] | None":
    """Findet den ECHTEN gespeicherten Titel + doc_id zu einem (evtl. LLM-'verschmutzten') Titel.
    Gibt (echter_titel, doc_id) zurueck oder None. Drei Stufen, schnellster Pfad zuerst:
      1. exakter Hash (unveraenderter Hauptpfad).
      2. Listen-Dekorationen abstreifen -> erneut exakt hashen (deckt '[Kategorie]' / '— N Zeichen' / '92.').
      3. Scroll-Fallback: alle Titel des Nutzers (NUR 'title'-Feld, KEIN full_text -> kein OOM, fastapi §8)
         normalisiert case-insensitiv vergleichen; nur bei EINDEUTIGEM Treffer uebernehmen."""
    did = make_doc_id(user_id, title)
    if _doc_id_exists(did):
        return title, did
    # Bracket-Guard (Eindeutigkeits-Pflicht aus dem Docstring): ein echtes '[…]'-Suffix darf nur
    # dann als LLM-Dekoration gelten, wenn der Bracket-Inhalt eine Kategorie des GEFUNDENEN
    # Eintrags ist. Sonst wuerde z.B. DELETE 'Plan [2026]' kommentarlos 'Plan' loeschen.
    bracket = _stripped_bracket(title)

    def _bracket_ok(candidate_doc_id: str) -> bool:
        return bracket is None or _entry_has_category(candidate_doc_id, bracket)

    stripped = strip_list_decorations(title)
    if stripped and stripped != title:
        did2 = make_doc_id(user_id, stripped)
        if _doc_id_exists(did2) and _bracket_ok(did2):
            return stripped, did2
    needle = _norm_cmp(title)
    if not needle:
        return None
    matches: dict[str, str] = {}   # doc_id -> echter gespeicherter Titel
    # Performance (2026-07-02): nur Chunk 0 je Dokument — der Titel ist in jedem Chunk identisch.
    for p in _scroll(Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=user_id)),
                                  FieldCondition(key="chunk_index", match=MatchValue(value=0))]),
                     with_payload=["doc_id", "title"]):
        t = (p.payload.get("title") or "").strip()
        if t and _norm_cmp(t) == needle:
            matches[p.payload.get("doc_id")] = t
    if len(matches) == 1:
        did3, real = next(iter(matches.items()))
        # Guard greift nur, wenn der Treffer erst durch das ABSTREIFEN des Brackets entstand —
        # traegt der gespeicherte Titel dasselbe '[…]'-Suffix, ist es keine Dekoration.
        if bracket is not None and _stripped_bracket(real) != bracket and not _bracket_ok(did3):
            return None
        return real, did3
    return None


# Titel tragen oft ihren Stand („…, Stand 24.12.2026, 13:17 Uhr“); er wechselt mit jedem Nachtrag, und Modelle lassen ihn beim zweiten Zugriff weg.
# Ein Bindestrich trennt nur nach einem Leerzeichen: „Konto-Stand 2026“ ist ein Wort, kein Zeitstempel.
_MONAT = r"(?:Jan(?:uar)?|Feb(?:ruar)?|Mär(?:z)?|Apr(?:il)?|Mai|Juni?|Juli?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Okt(?:ober)?|Nov(?:ember)?|Dez(?:ember)?)\.?"
_STAND_SUFFIX = re.compile(r"(?:\s*[,;:·|(–—]|\s+-)\s*Stand:?\s+(?:vom\s+)?(?:\d{4}-\d{2}-\d{2}|\d{1,2}\.\s?\d{1,2}\.(?:\s?\d{2,4})?|\d{1,2}/\d{4}|(?:\d{1,2}\.\s?)?" + _MONAT + r"(?:\s+\d{4})?|(?:19|20)\d{2})"
                           r"(?:\s*[,–—-]?\s+(?:um\s+)?\d{1,2}[:.]\d{2}(?::\d{2})?(?:\s*Uhr)?)?\s*\)?\s*$", re.IGNORECASE)


def _ohne_stand(title: str) -> str:
    """Vergleichsnormalform ohne den Stand: Gleich heißt, die Titel nennen denselben Eintrag, höchstens mit anderem Stand.
    Gleiche Schleife wie in librarian/gedaechtnis.py: Auch ein mehrfach angehängter Stand fällt ganz weg."""
    titel = _norm_cmp(title)
    while (m := _STAND_SUFFIX.search(titel)) and (kurz := titel[:m.start()].strip()):
        titel = kurz + (")" if m.group().rstrip().endswith(")") and kurz.count("(") > kurz.count(")") else "")   # „X (Phase 2, Stand Mai)“: die Klammer gehört zu „X“
    return titel


def finde_gemeinten(user_id: str, title: str) -> "tuple[tuple[str, str] | None, list[str]]":
    """Für Titel, die es genau so nicht (mehr) gibt: der eine Eintrag, der gemeint ist, als (Titel, doc_id), sonst None und die Titel, die infrage kommen.
    Infrage kommt, wer ohne oder mit gekürztem Stand so heißt oder früher so hieß; aufgelöst wird nur, wenn das zusammen genau einer ist.
    Ein anderer Stand, den der Eintrag nie trug, genügt nie."""
    gesucht = _norm_cmp(title)
    if not gesucht:
        return None, []
    ohne = _ohne_stand(title)
    da = {p.payload.get("doc_id"): (p.payload.get("title") or "").strip() for p in _scroll(Filter(must=[
        FieldCondition(key="user_id", match=MatchValue(value=user_id)), FieldCondition(key="chunk_index", match=MatchValue(value=0))]), with_payload=["doc_id", "title"])}
    nah = {d: t for d, t in da.items() if t and _norm_cmp(t).startswith(gesucht) and _ohne_stand(t) == ohne}
    frueher = {d: da[d] for d, t in ZS.titel_je_eintrag() if d not in nah and da.get(d) and _norm_cmp(t) == gesucht}
    alle = {**nah, **frueher}
    if len(alle) == 1:
        d, t = next(iter(alle.items()))
        klammer = _stripped_bracket(title)                       # wie in resolve_title: „Plan [2026]“ ist nicht „Plan“
        # Hieß nach ihm noch ein anderer, inzwischen gelöschter Eintrag so, ist eher der gemeint: dann nur vorschlagen.
        spaeter = ZS.lauf_von(make_doc_id(user_id, title)) if d in frueher else ""
        if (klammer is None or _stripped_bracket(t) == klammer or _entry_has_category(d, klammer)) and (not spaeter or spaeter == ZS.lauf_von(d)):
            return (t, d), []
    return None, sorted(alle.values())[:5]


def category_parent(category: str | None) -> str:
    """Hauptkategorie aus einer 2-Ebenen-Kategorie 'Haupt/Unter' -> 'Haupt' (Teil vor dem ersten '/').
    Ohne '/' ist die Kategorie selbst die Hauptkategorie. Leer -> ''. Wird als eigenes Payload-Feld
    'parent' gespeichert, damit 'alles unter Haupt' ein exakter MatchValue-Filter ist (Qdrant hat
    KEINEN Praefix-Operator, bugs/server/qdrant.md §7)."""
    c = canonical_category(category)
    if not c:
        return ""
    return c.split("/", 1)[0].strip()


def _dedup(seq: list[str]) -> list[str]:
    """Reihenfolge erhalten, Unicode/case-insensitiv deduplizieren; bekannte Aliase kanonisieren."""
    seen: set = set(); out: list[str] = []
    for x in seq:
        x = canonical_category(x)
        k = category_key(x)
        if k not in seen:
            seen.add(k); out.append(x)
    return out


def category_parents(categories: list[str]) -> list[str]:
    """Haupt-Teile (vor dem ersten '/') ALLER Kategorien, dedupliziert. Fuer den 'parents'-Filter
    der Uebersicht (alles UNTER einer Hauptkategorie), wenn ein Eintrag mehreren Kategorien angehoert."""
    return _dedup([p for c in categories if (p := category_parent(c))])


def cats_from_payload(pl: dict) -> list[str]:
    """Kategorie-Liste aus einem gespeicherten Payload ableiten — abwaertskompatibel: bevorzugt das
    neue Listen-Feld 'categories', faellt sonst auf das alte Einzel-Feld 'category' zurueck."""
    raw = pl.get("categories")
    if isinstance(raw, list):
        out = _dedup([canonical_category(c) for c in raw if isinstance(c, str) and c.strip()])
        if out:
            return out
    one = canonical_category(pl.get("category"))
    return [one] if one else []


def norm_cats(categories: list[str] | None, category: str | None) -> list[str]:
    """Eingehende Kategorien (Liste ODER einzelner String, beide Request-Formen) -> saubere,
    deduplizierte Liste; Reihenfolge erhalten, erste = primaer."""
    if categories:
        return _dedup([canonical_category(c) for c in categories if isinstance(c, str) and c.strip()])
    if category and category.strip():
        return [canonical_category(category)]
    return []


def embed_input(title: str | None, categories: list[str], text: str) -> str:
    """Eingabe fuer das EMBEDDING (nicht der gespeicherte Text!): Titel UND ALLE Kategorien des Eintrags
    werden dem Text als kurzes Praefix vorangestellt, damit alle das Bedeutungssignal mitpraegen
    (metadata-enriched embeddings, best-practices/server/rag-retrieval.md §4 — identifizierende Felder
    wie Titel/Kategorie sind starke Diskriminatoren). Hierarchische Kategorien 'A/B/C' werden zu
    'A > B > C' expandiert, damit JEDE Ebene mitzaehlt (Frank-Wunsch: Haupt- + Unterkategorie(n) in den
    Vektor). Mehrere Kategorien -> der Eintrag ist semantisch in ALLEN auffindbar. Der 1:1-Volltext
    (full_text) und der angezeigte chunk_text bleiben UNVERAENDERT — nur der Vektor wird angereichert.
    Jede Kategorie-/Titel-Aenderung erzwingt Re-Embed (§4) — 'jede Aenderung fuehrt zum neuen Vektor'."""
    t = (title or "").strip()
    exp = [" > ".join(s.strip() for s in c.split("/") if s.strip()) for c in categories if c and c.strip()]
    # Offizielles gemini-embedding-2-Dokumentpraefix 'title: {…} | text: {…}' (ohne Titel -> 'none').
    # Kategorien fliessen in den title-Teil -> metadata-enriched retrieval bleibt erhalten (§4).
    head = t
    if exp:
        head = f"{t} · {', '.join(exp)}" if t else ", ".join(exp)
    return f"title: {head or 'none'} | text: {text}"


def point_id(doc_id: str, idx: int) -> str:
    """Deterministische Qdrant-Point-ID (UUID) je Chunk."""
    return str(uuid.uuid5(uuid.NAMESPACE_URL, f"sb/{doc_id}/{idx}"))


def _delete_doc(doc_id: str) -> None:
    qc.delete(collection_name=COLLECTION,
              points_selector=Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]),
              wait=True)
    _bm25_invalidate()   # Hybrid-Suche: geloeschte Eintraege sofort aus dem Stichwort-Index


def _restore_doc_snapshot(doc_id: str, snapshot: list) -> None:
    """Rollback eines Dokument-Rebuilds aus Payload+Vektor-Snapshot; leer bedeutet Ziel entfernen."""
    _delete_doc(doc_id)
    if snapshot:
        restored = [PointStruct(id=p.id, vector=p.vector, payload=dict(p.payload or {})) for p in snapshot]
        _upsert_batched(restored, wait=True)
    _bm25_invalidate()


# --- Papierkorb (Soft-Delete): thread-sicher + atomar (Handler laufen im Threadpool, fastapi §1) -----
_trash_lock = threading.Lock()


def _trash_load() -> list[dict]:
    """Liest die Papierkorb-Liste. Fehlt die Datei/ist kaputt -> leere Liste (nie crashen)."""
    try:
        with open(TRASH_PATH, "r", encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, list) else []
    except FileNotFoundError:
        return []
    except Exception as e:  # noqa: BLE001 — kaputter Papierkorb darf das Gehirn nicht lahmlegen
        log.warning("Papierkorb nicht lesbar: %s", e)
        return []


def _trash_save(items: list[dict]) -> None:
    """Atomar schreiben (temp + os.replace) mit UTF-8 — kein abgeschnittener Papierkorb bei Crash."""
    os.makedirs(DATA_DIR, exist_ok=True)
    tmp = f"{TRASH_PATH}.tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(items, f, ensure_ascii=False, indent=2)
    os.replace(tmp, TRASH_PATH)


def _scroll(flt: "Filter | None", limit: "int | None" = None, with_payload=True, page: int = 1000,
            with_vectors: bool = False) -> list:
    # Paginiert ueber ALLE passenden Punkte (Frank 2026-06-26: 'vollstaendig abrufen' — auch >10.000
    # Chunks, die ein EINZELNER scroll-Aufruf still abschneiden wuerde). limit=None -> ALLE (in
    # page-grossen Seiten via next_page_offset). limit=N -> hoechstens N (z.B. by-title limit=1).
    # with_payload: True = ganzer Payload (inkl. full_text, der 1:1 in JEDEM Chunk haengt);
    # Feldliste = nur diese Felder -> OOM-Schutz bei Zaehl-/Listen-Operationen (nicht alle Volltexte
    # gleichzeitig in den RAM; Frank-Bug 2026-06-26, fastapi §8/§9 + qdrant §8).
    out: list = []
    off = None
    while True:
        want = page if limit is None else min(page, limit - len(out))
        if want <= 0:
            break
        pts, off = qc.scroll(collection_name=COLLECTION, scroll_filter=flt, limit=want,
                             offset=off, with_payload=with_payload, with_vectors=with_vectors)
        out.extend(pts)
        if off is None or not pts:
            break
    return out


# ---------------------------------------------------------------------------
# Hybrid-Suche Teil 1: BM25-Stichwort-Index (in-Prozess, gecacht) + RRF-Fusion
# ---------------------------------------------------------------------------
# WARUM in-Prozess statt Qdrant-Sparse-Vektoren: Sparse-Vektoren erfordern eine Collection-
# Migration des Produktivbestands + fastembed/ONNX im Image (bewusst entfernt 2026-06-23).
# Bei Franks Korpusgroesse (hunderte Eintraege, wenige tausend Chunks) laeuft ein Python-BM25
# in Millisekunden — gleiche Funktion (exakte Begriffe treffen), null Migrationsrisiko.
# OOM-SICHER: der Index laedt NUR chunk_text (max ~4 KB je Chunk) + kleine Metadaten,
# NIEMALS full_text (qdrant §8 / fastapi §8). Cache: TTL + Invalidierung bei jedem Schreibweg.
HYBRID_ENABLED = os.getenv("SB_HYBRID", "1").strip() not in ("0", "false", "no")
BM25_TTL_S = float(os.getenv("SB_BM25_TTL_S", "600"))   # danach Auffrischen IM HINTERGRUND (jeder Schreibweg verwirft den Index ohnehin sofort)
BM25_K1 = float(os.getenv("SB_BM25_K1", "1.5"))
BM25_B = float(os.getenv("SB_BM25_B", "0.75"))
RRF_K = int(os.getenv("SB_RRF_K", "60"))                # Standard-Konstante der RRF-Formel

_TOKEN_RE = re.compile(r"[a-z0-9äöüß]+")


def _bm25_tokens(text: str) -> list[str]:
    """Einfache, deutsch-freundliche Tokenisierung (lowercase, Wortzeichen inkl. Umlaute)."""
    return _TOKEN_RE.findall((text or "").lower())


# Füllwörter einer gesprochenen Frage. Ohne diesen Filter gewannen lange Tagebucheinträge jede Stichwortsuche,
# nur weil „ich“, „mein“ und „wie“ oft darin stehen (gemessen 22.12.2026).
_FUELLWOERTER = frozenset("""
ab aber alle allem allen aller alles als also am an andere anderen auch auf aus bei beim bin bis bist bitte da dabei dafür damit danach dann daran darauf
darf darüber das dass dein deine deinen deiner dem den denn der des dessen dich die dies diese diesem diesen dieser dieses dir doch dort du durch eben ein
eine einem einen einer eines einfach einmal er es etwas euch euer für gab ganz geben gegen gerade gern gerne gibt gleich habe haben hab hat hatte hatten
hast hattest hier hin ich ihm ihn ihnen ihr ihre im immer in ins irgendwas irgendwie ist ja jede jeden jeder jedes jetzt kann kannst kein keine keinen
könnte könntest können machen mache macht mach mal man mehr mein meine meinem meinen meiner meines mich mir mit möchte möchtest muss musst müssen nach nicht
nichts noch nochmal nun nur ob oder ohne sag sage sagen schon sehr sein seine seinen seiner seit sich sie sind so soll sollen sollte sollst sowas über um und
uns unser unter vom von vor war waren warst warum was weil weißt welche welchem welchen welcher welches wenn wer werde werden wie wieder wieso will willst wir
wird wirst wo wohl wollen wollte worden wurde wurden würde würdest zeig zeige zu zum zur zwischen
""".split())


def _frage_tokens(frage: str) -> list[str]:
    """Bedeutsame Wörter einer Suchfrage; besteht sie nur aus Füllwörtern, bleiben alle (Titel wie „Was ist das?“)."""
    alle = _bm25_tokens(frage)
    return [t for t in alle if t not in _FUELLWOERTER] or alle


class _Bm25Index:
    """BM25 ueber alle Chunks eines Nutzers. Dokumente = Chunks (Titel+Kategorien+chunk_text),
    Ergebnis wird auf doc_id-Ebene dedupliziert (bestes Chunk gewinnt)."""

    def __init__(self, chunks: list[dict], vorher: "_Bm25Index | None" = None):
        import math
        bekannt = vorher.nach_punkt if vorher is not None else {}
        self.nach_punkt: dict[str, tuple] = {}     # Punkt-ID -> (Fassung, Term-Frequenzen, Länge): spart beim Neubau das Zerlegen
        self.nach_doc: dict[str, list[int]] = {}   # doc_id -> Chunk-Positionen
        self.chunks = chunks                       # je: {doc_id,title,category,categories,parent,parents,created_at,updated_at,text}
        self.tf: list[dict] = []                   # Term-Frequenzen je Chunk
        self.dl: list[int] = []                    # Dokumentlaengen
        df: dict[str, int] = {}                    # Dokument-Frequenz je Term
        for i, c in enumerate(chunks):
            fassung = (c.get("title"), tuple(c.get("categories") or []), c.get("updated_at"), len(c.get("text") or ""))
            alt = bekannt.get(c.get("pid"))
            if alt is not None and alt[0] == fassung:
                freq, laenge = alt[1], alt[2]
            else:
                toks = _bm25_tokens(f"{c.get('title') or ''} {' '.join(c.get('categories') or [])} {c.get('text') or ''}")
                freq = {}
                for t in toks:
                    freq[t] = freq.get(t, 0) + 1
                laenge = len(toks)
            if c.get("pid"):
                self.nach_punkt[c["pid"]] = (fassung, freq, laenge)
            self.nach_doc.setdefault(c.get("doc_id") or "", []).append(i)
            self.tf.append(freq)
            self.dl.append(laenge)
            for t in freq:
                df[t] = df.get(t, 0) + 1
        n = max(1, len(chunks))
        self.avgdl = (sum(self.dl) / n) if chunks else 0.0
        # IDF nach BM25+ (nie negativ — haeufige Woerter zaehlen einfach wenig)
        self.idf = {t: math.log(1.0 + (n - d + 0.5) / (d + 0.5)) for t, d in df.items()}
        self.idf_unbekannt = math.log(1.0 + (n + 0.5) / 0.5)        # Wort, das nirgends steht
        self.idf_selten = math.log(1.0 + (0.99 * n + 0.5) / (0.01 * n + 0.5))   # steht in höchstens 1 % der Chunks

    def search(self, query: str, limit: int, allow) -> list[tuple[dict, float]]:
        """Top-Chunks fuer die Query, doc_id-dedupliziert. 'allow' = Praedikat ueber die
        Chunk-Metadaten (Kategorie-/Parent-/Datums-Scope wie im dense-Pfad)."""
        q = _frage_tokens(query)
        if not q or not self.chunks:
            return []
        best: dict[str, tuple[dict, float]] = {}
        for i, c in enumerate(self.chunks):
            if not allow(c):
                continue
            freq, dl = self.tf[i], self.dl[i]
            score = 0.0
            for t in q:
                f = freq.get(t)
                if not f:
                    continue
                idf = self.idf.get(t, 0.0)
                score += idf * (f * (BM25_K1 + 1)) / (f + BM25_K1 * (1 - BM25_B + BM25_B * dl / max(1.0, self.avgdl)))
            if score <= 0.0:
                continue
            did = c.get("doc_id")
            if did not in best or score > best[did][1]:
                best[did] = (c, score)
        ranked = sorted(best.values(), key=lambda x: x[1], reverse=True)
        return ranked[:limit]

    def abdeckung(self, doc_id: str, begriffe: dict[str, float]) -> float:
        """Welcher Anteil der (nach Seltenheit gewichteten) Fragewörter wörtlich im Dokument steht, 0 bis 1."""
        gesamt = sum(begriffe.values())
        if gesamt <= 0:
            return 0.0
        return max((sum(g for t, g in begriffe.items() if t in self.tf[i]) for i in self.nach_doc.get(doc_id, ())), default=0.0) / gesamt


_bm25_cache: dict[str, tuple[float, "_Bm25Index"]] = {}   # user_id -> (built_at, index)
_bm25_letzter: dict[str, "_Bm25Index"] = {}               # zuletzt gebauter Index, auch nach einem Schreibweg (für /kontext und schnellen Neubau)
_bm25_lock = threading.Lock()
_bm25_builds: dict[str, threading.Event] = {}              # laufender Build je user (Single-Flight)
_bm25_generation = 0                                        # zaehlt Invalidierungen (Build-Race-Schutz)
_bm25_warm_timer: "threading.Timer | None" = None          # debounced Hintergrund-Rebuild nach Schreibwegen
_BM25_WARM_DEBOUNCE_S = 1.0
_BM25_DEFAULT_USER = "frank"


def _bm25_invalidate() -> None:
    """Nach JEDEM Schreibweg (Upsert/Delete) den Index verwerfen — Konsistenz unveraendert: keine
    Suche sieht je einen veralteten Index. NEU (Performance-Tiefendebugging 2026-07-12): der Rebuild
    startet debounced SOFORT im Hintergrund, statt dass die NAECHSTE Suche ihn bezahlt. Vorher
    kostete die erste Suche nach jedem Chat-Turn +~1s, weil der Live-Gespraechs-Mirror nach jedem
    Turn schreibt und damit jedes Mal den Index verwarf (gemessen: 2,1s statt 1,1s)."""
    global _bm25_warm_timer, _bm25_generation
    with _bm25_lock:
        _bm25_generation += 1   # laufende Builds duerfen ihren (Vor-Schreib-)Stand nicht mehr cachen
        users = list(_bm25_cache.keys()) or [_BM25_DEFAULT_USER]
        _bm25_cache.clear()
        if _bm25_warm_timer is not None:
            _bm25_warm_timer.cancel()
        t = threading.Timer(_BM25_WARM_DEBOUNCE_S, _bm25_warm, args=(users,))
        t.daemon = True
        _bm25_warm_timer = t
        t.start()


def _bm25_warm(users: list[str]) -> None:
    """Hintergrund-Rebuild nach Schreibwegen (debounced) — reine Beschleunigung: schlaegt er fehl,
    baut die naechste Suche den Index wie bisher selbst (Single-Flight verhindert Doppelarbeit)."""
    for u in users:
        try:
            _bm25_index(u)
        except Exception as e:  # noqa: BLE001 — Warm-Rebuild darf nie etwas kaputt machen
            log.warning("BM25-Warm-Rebuild fehlgeschlagen (%s): %s", u, e)


def _bm25_index(user_id: str, sofort: bool = False) -> "_Bm25Index":
    """Gecachter BM25-Index (TTL + Schreib-Invalidierung). Baut aus NUR chunk_text + Metadaten.
    Single-Flight: es baut immer nur EIN Thread; parallele Suchen warten auf denselben Build,
    statt N-fach gleichzeitig zu scrollen/tokenisieren (Thundering-Herd-Schutz).
    Ein abgelaufener Index ist inhaltlich aktuell (jeder Schreibweg verwirft ihn): Er antwortet sofort und wird
    im Hintergrund erneuert. sofort=True (/kontext) nimmt auch direkt nach einem Schreibweg den letzten Stand,
    statt auf den Neubau zu warten; den neuen Eintrag findet dann schon die Vektorsuche."""
    while True:
        with _bm25_lock:
            hit = _bm25_cache.get(user_id)
            if hit:
                if time.monotonic() - hit[0] >= BM25_TTL_S and user_id not in _bm25_builds:
                    _bm25_builds[user_id] = threading.Event()
                    threading.Thread(target=_bm25_erneuern, args=(user_id, _bm25_generation, _bm25_builds[user_id]), daemon=True).start()
                return hit[1]
            if sofort and user_id in _bm25_letzter:
                return _bm25_letzter[user_id]
            gen = _bm25_generation   # Stand VOR dem Build merken (Race-Schutz, s.u.)
            ev = _bm25_builds.get(user_id)
            if ev is None:
                ev = threading.Event()
                _bm25_builds[user_id] = ev
                builder = True
            else:
                builder = False
        if not builder:
            # Ein anderer Thread baut gerade: auf dessen Ergebnis warten, dann Cache neu pruefen.
            ev.wait(timeout=60.0)
            continue
        return _bm25_bauen(user_id, gen, ev)


def _bm25_erneuern(user_id: str, gen: int, ev: threading.Event) -> None:
    """Hintergrund-Erneuerung eines abgelaufenen Index; scheitert sie, bleibt der bisherige in Gebrauch."""
    try:
        _bm25_bauen(user_id, gen, ev)
    except Exception as e:  # noqa: BLE001 — reine Auffrischung, darf nie etwas kaputt machen
        log.warning("BM25-Erneuerung fehlgeschlagen (%s): %s", user_id, e)


def _qdrant_bereit() -> bool:
    """Direkt nach einem Neustart liefert Qdrant beim Scroll still nur einen Teil der Punkte (siehe /health, /list)."""
    try:
        return getattr(qc.get_collection(COLLECTION).status, "value", "").lower() in ("green", "yellow")
    except Exception:  # noqa: BLE001 — nicht erreichbar heißt nicht bereit
        return False


_bm25_nachholen: "set[str]" = set()   # Nutzer, für die nach dem Ladefenster ein neuer Bau ansteht


def _bm25_spaeter(user_id: str) -> None:
    with _bm25_lock:
        if user_id in _bm25_nachholen:
            return
        _bm25_nachholen.add(user_id)

    def lauf() -> None:
        with _bm25_lock:
            _bm25_nachholen.discard(user_id)
        _bm25_warm([user_id])
    t = threading.Timer(5.0, lauf)
    t.daemon = True
    t.start()


def _bm25_bauen(user_id: str, gen: int, ev: threading.Event) -> "_Bm25Index":
    """Baut den Index; der Aufrufer hat [ev] unter dem Lock als laufenden Bau eingetragen."""
    try:
        t0 = time.time()
        bereit = _qdrant_bereit()
        # Build AUSSERHALB des Locks (Scroll/Bau nicht serialisieren, fastapi §2-Prinzip)
        pts = _scroll(Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=user_id))]),
                      with_payload=["doc_id", "title", "category", "categories", "parent", "parents",
                                    "created_at", "updated_at", "inhalt_am", "chunk_text", "valid_until"])
        bereit = bereit and _qdrant_bereit()
        chunks = [{
            "pid": str(p.id),
            "doc_id": p.payload.get("doc_id"), "title": p.payload.get("title") or "",
            "category": p.payload.get("category") or "", "categories": cats_from_payload(p.payload),
            "parent": p.payload.get("parent") or "", "parents": p.payload.get("parents") or [],
            "created_at": p.payload.get("created_at") or "", "updated_at": p.payload.get("updated_at"), "inhalt_am": inhalt_am(p.payload),
            "text": p.payload.get("chunk_text") or "", "valid_until": p.payload.get("valid_until"),
        } for p in pts]
        idx = _Bm25Index(chunks, _bm25_letzter.get(user_id))
        if not bereit:
            # Womöglich unvollständig: nur für diese eine Suche verwenden, nicht ablegen, gleich neu bauen.
            _log(logging.WARNING, "BM25-Index aus noch ladendem Qdrant, wird nachgeholt", chunks=len(chunks))
            _bm25_spaeter(user_id)
            return idx
        with _bm25_lock:
            # Nur cachen, wenn seit Build-Beginn KEINE Invalidierung lief — sonst wuerde ein
            # Vor-Schreib-Stand als frisch gelten (Zusicherung von _bm25_invalidate).
            if gen == _bm25_generation:
                _bm25_cache[user_id] = (time.monotonic(), idx)
            _bm25_letzter[user_id] = idx
        probe(len(chunks) < 200_000, "BM25-Index ungewoehnlich gross", chunks=len(chunks))
        _log(logging.INFO, "BM25-Index gebaut", chunks=len(chunks), ms=int((time.time() - t0) * 1000))
        return idx
    finally:
        with _bm25_lock:
            _bm25_builds.pop(user_id, None)
        ev.set()


def _rrf_fuse(ranked_lists: list[list[str]], k: int = None) -> dict[str, float]:
    """Reciprocal Rank Fusion: doc_id -> Summe 1/(k+rank) ueber alle Ranglisten (rang-basiert,
    score-frei — genau darum robust gegen unterschiedliche Score-Skalen von dense vs. BM25)."""
    kk = k if k is not None else RRF_K
    fused: dict[str, float] = {}
    for lst in ranked_lists:
        for rank, did in enumerate(lst, start=1):
            fused[did] = fused.get(did, 0.0) + 1.0 / (kk + rank)
    return fused


# ---------------------------------------------------------------------------
# Auth
# ---------------------------------------------------------------------------
def require_auth(authorization: str = Header(default="")) -> None:
    expected = f"Bearer {SB_API_KEY}"
    # hmac.compare_digest: konstantzeitiger Vergleich (kein Timing-Seitenkanal aufs Token)
    if not SB_API_KEY or not hmac.compare_digest(authorization.encode(), expected.encode()):
        raise HTTPException(status_code=401, detail="Unauthorized")


def require_jarvis(authorization: str = Header(default="")) -> None:
    """Nur /kontext*: der eingeschränkte Jarvis-Schlüssel oder der normale."""
    for schluessel in (SB_JARVIS_KEY, SB_API_KEY):
        if schluessel and hmac.compare_digest(authorization.encode(), f"Bearer {schluessel}".encode()):
            return
    raise HTTPException(status_code=401, detail="Unauthorized")


def _require_store() -> None:
    global _init_last_attempt, init_error
    if qc is not None and gclient is not None:
        return
    # Self-Healing (Direktive #3): der Start scheiterte (typisch: Qdrant beim Boot noch nicht bereit,
    # depends_on wartet nur auf START) -> throttled neu initialisieren statt dauerhaft 503 zu bleiben.
    with _init_retry_lock:
        if (qc is None or gclient is None) and time.monotonic() - _init_last_attempt >= 5.0:
            _init_last_attempt = time.monotonic()
            try:
                _init_store()
                _log(logging.INFO, "Speicher-Init nachgeholt (Self-Healing)")
                t = threading.Timer(1.0, _zeitstrahl_nachholen)      # sonst bliebe liegen, was ein Absturz offen ließ
                t.daemon = True
                t.start()
            except Exception as e:  # noqa: BLE001 — naechster Request versucht es erneut (gedrosselt)
                init_error = f"{type(e).__name__}: {e}"
                log.error("Speicher-Re-Init fehlgeschlagen", exc_info=True)
    if qc is None or gclient is None:
        raise HTTPException(status_code=503, detail=f"Speicher nicht initialisiert: {init_error}")


# ---------------------------------------------------------------------------
# Gedaechtnis-Ebene (layer) + Vertrauens-Level (trust) — Level-2 Gruppe A, #1 + #10
# ---------------------------------------------------------------------------
# layer: Bis 1.42 gab es Kurzzeit und Langzeit mit naechtlicher Befoerderung. Suche und Antworten fragten nie danach, befoerdert wurde
# monatelang nichts. Seit 1.43 gilt alles als Langzeitgedaechtnis; ein altes Feld bleibt lesbar.
LAYERS = ("kurzzeit", "langzeit")

# trust wird NICHT gespeichert, sondern deterministisch aus der Herkunft (source)
# abgeleitet — eine Quelle der Wahrheit, kein Feld-Drift (qdrant.md §9).
# 'hoch' = von Frank direkt eingegeben; 'mittel' = automatisch erzeugt/importiert.
_TRUST_HIGH_SOURCES = {"manual", "chat", "app", "dashboard"}


def norm_layer(value) -> str:
    v = (str(value or "").strip().lower())
    return v if v in LAYERS else "langzeit"


def payload_layer(pl: dict) -> str:
    """Ebene eines bestehenden Payloads — fehlendes Feld = Altbestand = 'langzeit'."""
    v = (str((pl or {}).get("layer") or "").strip().lower())
    return v if v in LAYERS else "langzeit"


def source_trust(source) -> str:
    s = (str(source or "manual").strip().lower()) or "manual"
    return "hoch" if s in _TRUST_HIGH_SOURCES else "mittel"


# ---------------------------------------------------------------------------
# Request-Modelle
# ---------------------------------------------------------------------------
class StoreReq(BaseModel):
    text: str = Field(..., min_length=1, description="Der Text, der WORTWOERTLICH 1:1 gespeichert wird")
    title: str | None = Field(default=None, description="Optionaler Titel = Schluessel (gleicher Titel ersetzt)")
    category: str | None = Field(default=None, description="Optionale Kategorie (Abwaertskompat: einzelne Kategorie)")
    categories: list[str] | None = Field(default=None, max_length=12, description="Optional MEHRERE Kategorien (Multi-Category); hat Vorrang vor 'category'. Erste = primaer.")
    source: str | None = Field(default="manual", max_length=40, description="Herkunft des Schreibers, z.B. manual, entropyreductor oder librarian")
    layer: str | None = Field(default=None, max_length=16, description="Veraltet; alles ist Langzeitgedaechtnis")
    user_id: str = Field(default="frank", description="Besitzer (aktuell immer 'frank')")


def _is_automatic_programming_session(req: StoreReq) -> bool:
    """Blockiert nur die abgeschafften CLI-Session-Protokolle, nicht historische oder manuelle Daten."""
    categories = norm_cats(req.categories, req.category)
    in_sessions = any(cat.casefold() == "programmierung/sessions" for cat in categories)
    if not in_sessions:
        return False
    title = (req.title or "").strip()
    text = (req.text or "").lstrip()
    return bool(re.match(r"^Session\s+(Claude Code|OpenCode)\b", title, re.IGNORECASE)) or text.startswith(
        ("Automatisches Session-Protokoll — Claude Code", "Automatisches Session-Protokoll — OpenCode")
    )


class SearchReq(BaseModel):
    query: str = Field(..., min_length=1)
    user_id: str = Field(default="frank")
    limit: int = Field(default=5, ge=0, description="0 = alle Treffer im gefilterten Suchraum; sonst Top-N")
    # Optionale Payload-Filter: erst eingrenzen, DANN semantisch suchen (Franks "war letzten Monat angeln").
    category: str | None = Field(default=None, description="Nur in dieser exakten (Unter-)Kategorie suchen ('Haupt/Unter')")
    parent: str | None = Field(default=None, description="Nur unter dieser Hauptkategorie suchen (= alles in 'Haupt/...'), via parent-Feld")
    date: str | None = Field(default=None, description="Nur Eintraege dieses Tages (YYYY-MM-DD)")
    date_from: str | None = Field(default=None, description="Ab diesem Tag (YYYY-MM-DD, inklusive)")
    date_to: str | None = Field(default=None, description="Bis zu diesem Tag (YYYY-MM-DD, inklusive)")


class LimitsReq(BaseModel):
    limits: dict[str, int] = Field(default_factory=dict, description="Runtime-Limits fuer Suche und Chunking")


class UpdateReq(BaseModel):
    doc_id: str = Field(..., min_length=1, description="ID des zu ersetzenden Eintrags (aus /list, /by-category, /search)")
    text: str = Field(..., min_length=1, max_length=1_000_000, description="Neuer 1:1-Text — ersetzt den alten Vektor komplett. Sehr grosse Dokumente OK (brain-api chunkt selbst); max_length ist NUR ein OOM-Backstop (fastapi §8), KEINE stille Kuerzung — ueber der Grenze lehnt Pydantic laut via 422 ab.")
    title: str | None = Field(default=None, max_length=200, description="Optionaler NEUER Titel. None -> alter Titel bleibt. Aendert sich der Titel, wandert der Eintrag auf die neue (titel-basierte) doc_id (Frank-Wunsch: Titel im Drawer bearbeiten).")
    categories: list[str] | None = Field(default=None, max_length=12, description="Optional NEUE Kategorie-Liste (Multi-Category). None -> bisherige Kategorien bleiben.")
    erwartet_stand: str | None = Field(default=None, max_length=60, description="Optional: updated_at, auf dem der neue Text beruht. Hat der Eintrag inzwischen einen anderen Stand -> 409, nichts wird geschrieben.")
    user_id: str = Field(default="frank")


class EntryCategoriesReq(BaseModel):
    doc_id: str = Field(..., min_length=1, description="ID des Eintrags, dessen Kategorie-Liste gesetzt wird")
    categories: list[str] = Field(..., min_length=1, max_length=12, description="Vollstaendige neue Kategorie-Liste (Multi-Category, 1:1 deutsche Rechtschreibung). Re-Embed, da die Kategorien den Vektor mitpraegen.")
    erwartet: list[str] | None = Field(default=None, max_length=50, description="Stand, auf dem die neue Liste beruht; weicht der Bestand ab: 409, nichts geschrieben")
    user_id: str = Field(default="frank")


class AddEntryCategoryReq(BaseModel):
    doc_id: str = Field(..., min_length=1, description="ID des Eintrags, der eine weitere Kategorie erhaelt")
    category: str = Field(..., min_length=1, max_length=120, description="Zusaetzliche Kategorie; vorhandene Kategorien bleiben erhalten")
    user_id: str = Field(default="frank")


class TrashEditReq(BaseModel):
    doc_id: str = Field(..., min_length=1, description="ID des Papierkorb-Eintrags")
    text: str = Field(..., min_length=1, max_length=1_000_000, description="Neuer Text IM Papierkorb (kein Re-Embed; gilt erst bei Wiederherstellung). Sehr grosse Dokumente OK; max_length nur OOM-Backstop (fastapi §8), keine stille Kuerzung.")
    user_id: str = Field(default="frank")


class RestoreReq(BaseModel):
    doc_id: str = Field(..., min_length=1, description="ID des wiederherzustellenden Papierkorb-Eintrags")
    user_id: str = Field(default="frank")
    text: str | None = Field(default=None, description="Nur die Fassung mit genau diesem Text; liegt im Papierkorb eine andere, kommt sie aus dem Zeitstrahl")


# max_length 120 (statt 60): Der Agent (POST /categories, CategoryReq) erlaubt Kategorienamen
# bis 120 Zeichen — eine dort angelegte 61-120-Zeichen-Kategorie liess sich hier sonst nicht
# zuordnen/umbenennen (422), obwohl sie in der Registry existierte. Agent-Registry = Quelle
# der Wahrheit fuer Namen, brain-api zieht gleich.
class RenameCategoryReq(BaseModel):
    old: str = Field(..., min_length=1, max_length=120, description="Bisheriger Kategorie-Name (exakter Payload-Wert)")
    new: str = Field(..., min_length=1, max_length=120, description="Neuer Kategorie-Name (1:1, deutsche Rechtschreibung)")
    user_id: str = Field(default="frank")


class DetachCategoryReq(BaseModel):
    name: str = Field(..., min_length=1, max_length=120, description="Kategorie, deren Etikett von allen Eintraegen entfernt wird (Eintraege bleiben)")
    user_id: str = Field(default="frank")


class EntryCategoryReq(BaseModel):
    doc_id: str = Field(..., min_length=1, description="ID des Eintrags, dessen Kategorie geaendert wird")
    category: str = Field(default="", max_length=120, description="Neue Kategorie (1:1, deutsche Rechtschreibung). Leer = Etikett entfernen.")
    user_id: str = Field(default="frank")


class PurgeReq(BaseModel):
    user_id: str = Field(..., min_length=1, max_length=40, description="TEST-Nutzer (MUSS mit 'eval' beginnen) — ALLE seine Eintraege werden HART geloescht (kein Papierkorb)")


# ---------------------------------------------------------------------------
# App
# ---------------------------------------------------------------------------
app = FastAPI(title="Second Brain — brain-api (1:1-Speicher)", version=VERSION)

# Ein gemeinsamer reentranter Lock schützt Snapshot/Rebuild/Rollback vor parallelen Schreibwegen.
# RLock ist nötig, weil Restore-/Hilfswege intern weitere geschützte Funktionen aufrufen können.
_ENTRY_WRITE_LOCK = threading.RLock()
ENTRY_WRITE_LOCK_TIMEOUT_S = 15.0


@contextmanager
def _entry_write_guard():
    """Serialisiert die MUTATIONS-Phase eines Schreibwegs. WICHTIG: das (potenziell minutenlange)
    Embedding grosser Dokumente laeuft bewusst VOR dem Guard — sonst laufen alle parallelen
    Schreibwege (z.B. der 20s-Live-Gespraechs-Mirror) nach 15s in 503 (fastapi §2)."""
    acquired = _ENTRY_WRITE_LOCK.acquire(timeout=ENTRY_WRITE_LOCK_TIMEOUT_S)
    if not acquired:
        raise HTTPException(status_code=503, detail="Ein anderer Speichervorgang läuft noch; bitte gleich erneut versuchen")
    try:
        yield
    finally:
        _ENTRY_WRITE_LOCK.release()


def serialized_entry_write(func):
    @wraps(func)
    def wrapped(*args, **kwargs):
        with _entry_write_guard():
            return func(*args, **kwargs)
    return wrapped


# Wer gerade schreibt und warum: Jeder Dienst schickt es als Kopfzeile mit, der Zeitstrahl hält es fest.
_HERKUNFT: ContextVar[dict] = ContextVar("herkunft", default={})
ZS = Zeitstrahl(os.getenv("SB_ZEITSTRAHL", os.path.join(DATA_DIR, "zeitstrahl.db")))
_QUELLEN = {"chat": "Cortex-Gespräch", "librarian": "Selbstpflege", "jarvis": "Jarvis", "entropyreductor": "Entropie Reductor", "mcp": "Claude Code"}


@app.middleware("http")
async def _herkunft_merken(request: Request, call_next):
    k = request.headers
    if any(n in k for n in ("x-quelle", "x-anlass", "x-vorgang", "x-gespraech", "x-kennung")):
        _HERKUNFT.set({n: unquote(k.get(f"x-{n}", "")) for n in ("quelle", "anlass", "vorgang", "gespraech", "kennung")})
    elif k.get("user-agent", "").startswith("okhttp"):
        # Zwei Apps rufen direkt vom Handy: Entropie Reductor legt an und löscht über den Titel, alles andere ist die Cortex-App.
        _HERKUNFT.set({"quelle": "Entropie Reductor" if request.url.path in ("/store", "/by-title") else "Cortex-App"})
    return await call_next(request)


def _erhalten(pl: dict) -> dict:
    """Was jeder Neuaufbau eines Eintrags mitnimmt, ohne es zu kennen: Gültigkeit und Abrufzähler."""
    return {k: pl[k] for k in ("valid_from", "valid_until", "access_count", "last_accessed_at") if pl.get(k)}


def _stand_von(pl: dict, **neu: Any) -> dict:
    """Ein Stand für den Zeitstrahl, aus dem gespeicherten Payload oder mit den Werten, die gleich gelten."""
    return {"doc_id": pl.get("doc_id") or "", "titel": (pl.get("title") or "").strip(), "text": pl.get("full_text"), "kategorien": cats_from_payload(pl),
            "angelegt": pl.get("created_at") or "", "inhalt_am": inhalt_am(pl), "gueltig": f"{pl.get('valid_from') or ''}|{pl.get('valid_until') or ''}".strip("|"), **neu}


def _klaere(e: dict) -> None:
    """Ein nicht bestätigtes Ereignis: Es gilt, wenn der Eintrag jetzt wirklich so dasteht, sonst fällt es weg."""
    da = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=e["doc_id"]))]), limit=1)
    if e["art"] == "geloescht":
        gilt = not da
    elif not da:
        gilt = False
    elif e["art"] == "kategorien":
        gilt = {category_key(k) for k in cats_from_payload(da[0].payload)} == {category_key(k) for k in json.loads(e["kategorien"])}
    else:
        gilt = da[0].payload.get("full_text") == e["text"] and (da[0].payload.get("title") or "").strip() == e["titel"]
    if gilt:
        ZS.bestaetige(e["id"])
    else:
        ZS.verwerfe(e["id"])


@contextmanager
def _aufzeichnen(alt: "dict | None", neu: "dict | None", user_id: str, *, art: str = "", lauf: str = "", source: str = "", anlass: str = ""):
    """Hält die Änderung im Zeitstrahl fest, bevor sie geschieht, und bestätigt sie danach. Testnutzer („eval…“) haben keinen Zeitstrahl."""
    h = _HERKUNFT.get()
    nr = 0 if (user_id or "").startswith("eval") else ZS.beginne(alt, neu, art=art, lauf=lauf, quelle=h.get("quelle") or _QUELLEN.get(source, "Cortex"),
                                                                 anlass=anlass or h.get("anlass") or "", vorgang=h.get("vorgang") or "",
                                                                 gespraech=h.get("gespraech") or "", kennung=h.get("kennung") or "")
    try:
        yield nr
    except BaseException:
        if nr:
            try:
                for e in ZS.offene():
                    if e["id"] == nr:
                        _klaere(e)
            except Exception:  # noqa: BLE001 — bleibt offen, der nächste Start klärt es
                _log(logging.WARNING, "Zeitstrahl: Ereignis bleibt offen", nr=nr)
        raise
    ZS.bestaetige(nr, (alt or {}).get("doc_id") or "")


def _zeitstrahl_nachholen() -> None:
    """Beim Start: Was ein Abbruch mitten in einer Änderung offen ließ, am wirklichen Bestand klären. Lädt Qdrant noch, später."""
    try:
        if not ZS.offene():
            return
        if not _qdrant_bereit():
            t = threading.Timer(10.0, _zeitstrahl_nachholen)
            t.daemon = True
            t.start()
            return
        with _entry_write_guard():
            for e in ZS.offene():
                _klaere(e)
    except Exception:  # noqa: BLE001
        _log(logging.ERROR, "Zeitstrahl: offene Ereignisse nicht geklärt", exc_info=True)


def _vermerke_herkunft(pl: dict, satz: str = "") -> bool:
    """Eine weitere Herkunft für einen Eintrag, an dem sich sonst nichts ändert: Frank hat dasselbe noch einmal erzählt oder nachträglich gesagt, woher es stammt ([satz]).
    False = genau diese Herkunft steht schon da."""
    h = {k: (_HERKUNFT.get().get(k) or "")[:n] for k, n in (("quelle", 80), ("gespraech", 300), ("kennung", 300))}      # so lang, wie der Zeitstrahl sie speichert
    alt, satz = _stand_von(pl), satz[:SATZ_HOECHSTENS]
    da = [e for e in ZS.verlauf(alt["doc_id"]) if e["art"] in MIT_HERKUNFT]
    # Dieselbe Kennung ist derselbe Chat, auch wenn ihn das Handy einmal „Jarvis“ und der Nachtdienst „Gespräch mit Jarvis“ nennt.
    if any(e["anlass"] == satz and all(e[k] == h[k] for k in h) if satz else (h["kennung"] and e["kennung"] == h["kennung"]) or all(e[k] == h[k] for k in h) for e in da):
        return False
    with _aufzeichnen(alt, alt, pl.get("user_id") or "frank", art="herkunft", anlass=satz or "noch einmal erwähnt"):
        return True


def _uebernimm_herkunft(pl: dict, von: dict) -> int:
    """Zwei Einträge werden einer: Jede bekannte Herkunft des anderen kommt einzeln und ungekürzt mit."""
    n, marke = 0, _HERKUNFT.set(_HERKUNFT.get())
    try:
        for e in _geschichte_von(von):
            if e["art"] in MIT_HERKUNFT and e.get("quelle"):
                _HERKUNFT.set({**_HERKUNFT.get(), **{k: e.get(k) or "" for k in ("quelle", "gespraech", "kennung")}})
                n += _vermerke_herkunft(pl, f"aus „{von.get('title') or ''}“, {wort(e)} {zeit_text(e['zeit'])}" + (f": {e['anlass']}" if e["art"] == "herkunft" and e.get("anlass") else ""))
    finally:
        _HERKUNFT.reset(marke)
    return n


def _geschichte_von(pl: dict) -> list[dict]:
    return geschichte(pl.get("created_at") or "", inhalt_am(pl), ZS.verlauf(pl.get("doc_id") or ""))


def _zeitfelder(pl: dict) -> dict:
    """Entwicklung und Herkunft eines Eintrags für jeden Abruf."""
    g = _geschichte_von(pl)
    return {"verlauf": _verlauf_satz(pl, g=g), "herkunft": herkunft_satz(g, zeit_text), "herkunft_zuletzt": herkunft([e for e in g if e["art"] in MIT_HERKUNFT][-1])}


def _verlauf_satz(pl: dict, aenderungen: int = 3, zeichen: int = 160, g: "list[dict] | None" = None) -> str:
    """Die Entwicklung eines Eintrags in einer Zeile: angelegt, dann die letzten inhaltlichen Änderungen mit dem, was sich änderte."""
    g = [e for e in (_geschichte_von(pl) if g is None else g) if e["art"] not in ("kategorien", "gueltigkeit", "herkunft")]
    kopf, rest = g[:1], g[1:]
    gezeigt = rest[-aenderungen:] if aenderungen else []
    return "; ".join([als_satz(e, zeit_text, zeichen) for e in kopf] + ([f"{len(rest) - len(gezeigt)} weitere {'Änderung' if len(rest) - len(gezeigt) == 1 else 'Änderungen'} dazwischen"] if len(rest) > len(gezeigt) else []) + [als_satz(e, zeit_text, zeichen) for e in gezeigt])


def _dedup_snapshot_full_text(snapshot: list) -> list:
    """RAM-Schutz fuer Rollback-Snapshots: full_text haengt 1:1 in JEDEM Chunk — nach dem Scroll
    liegen N unabhaengige String-Kopien im Speicher (bei 1,4-Mio-Zeichen-Docs ~170 MB). Identische
    Kopien je doc_id werden auf EIN geteiltes String-Objekt zusammengefuehrt (inhaltsgleich,
    verhaltensneutral fuer den Restore)."""
    canon: dict[str, str] = {}
    for p in snapshot:
        pl = p.payload or {}
        ft = pl.get("full_text")
        if isinstance(ft, str) and ft:
            key = pl.get("doc_id") or ""
            c = canon.setdefault(key, ft)
            if ft == c and ft is not c:
                pl["full_text"] = c
    return snapshot


@app.exception_handler(Exception)
async def unhandled(request: Request, exc: Exception) -> JSONResponse:
    """Globaler Fehler-Faenger: nichts stirbt still — voller Kontext ins Log."""
    log.error("Unbehandelte Ausnahme", exc_info=True, extra={"ctx": {"path": str(request.url.path)}})
    return JSONResponse(status_code=500, content={"error": type(exc).__name__, "detail": str(exc)})


@app.get("/health")
def health() -> dict:
    qdrant_ok, count, detail = False, None, None
    col_status, ready = None, False
    try:
        if qc is not None:
            info = qc.get_collection(COLLECTION)
            qdrant_ok = True
            count = info.points_count
            # Qdrant-Collection-Status (green/yellow/grey/red): green/yellow = Daten geladen + abfragbar;
            # grey/red = laedt noch (direkt nach Container-Neustart) bzw. Fehler. WICHTIG (Frank-Bug
            # 2026-06-26): waehrend des Ladefensters liefert points_count/scroll UNVOLLSTAENDIGE Werte
            # (zeigte 193 statt 1224). 'ready' macht das Ladefenster fuer Clients erkennbar, statt eine
            # halbe Zahl als Wahrheit zu nehmen (qdrant.md §2c: Status green abwarten). points ist erst
            # bei ready verlaesslich. Rein additiv -> bestehende Felder/'status' unveraendert.
            col_status = getattr(info.status, "value", str(info.status)).lower()
            ready = col_status in ("green", "yellow")
    except Exception as e:  # noqa: BLE001
        detail = f"{type(e).__name__}: {e}"
    status = "ok" if (qc is not None and gclient is not None and qdrant_ok) else "degraded"
    return {
        "status": status,
        "version": VERSION,
        "init_error": init_error,
        "qdrant": "reachable" if qdrant_ok else "unreachable",
        "qdrant_detail": detail,
        "collection": COLLECTION,
        "collection_status": col_status,   # NEU: Qdrant-Ladezustand (green/yellow=bereit)
        "ready": ready,                    # NEU: True = Daten vollstaendig geladen -> Zahlen verlaesslich
        "points": count,
        "embed_model": EMBED_MODEL,
        "embed_dims": EMBED_DIMS,
        "embed_calls_today": _embed_calls["count"],
        "zeitstrahl": f"beschädigt, neu begonnen; alte Datei: {ZS.beschaedigt}" if ZS.beschaedigt else "ok",
    }


@app.get("/limits", dependencies=[Depends(require_auth)])
def get_limits() -> dict:
    return {"ok": True, "limits": current_brain_limits(), "defaults": DEFAULT_BRAIN_LIMITS}


@app.put("/limits", dependencies=[Depends(require_auth)])
def put_limits(req: LimitsReq) -> dict:
    limits = save_brain_limits(req.limits or {})
    _log(logging.INFO, "Brain-API-Limits gespeichert", **limits)
    return {"ok": True, "limits": limits, "defaults": DEFAULT_BRAIN_LIMITS}


@app.post("/store", dependencies=[Depends(require_auth)])
def store(req: StoreReq) -> dict:
    """Speichert Text WORTWOERTLICH 1:1. Mit Titel: ersetzt einen vorhandenen Eintrag gleichen Titels."""
    return _speichere(req)


class TitelVergeben(Exception):
    """Unter diesem Titel gibt es schon einen Eintrag, und der Aufrufer will nichts ersetzen."""


_APP_SPIEGEL_RE = re.compile(r"\s*·\s*(?:EntropieReductor:\w+|Lernen)\s*·\s*\S+\s*$")
SPIEGEL_BEREICHE = {"ideen", "lernen", "gewohnheiten", "mental", "entropie", "thesen", "tagebuch", "tagebucheinträge"}   # gleicht Entropie Reductor ab
SPIEGEL_KATEGORIEN_PATH = os.path.join(DATA_DIR, "spiegel_kategorien.json")
SPIEGEL_TITEL_S = 86_400          # so lange findet ein Eintrag ohne Kennung über seinen Titel zurück
SPIEGEL_TECHNISCH_S = 600         # Löschen und Neuanlegen mit derselben Kennung innerhalb dieser Zeit ist eine Änderung, keine Löschung
SPIEGEL_EBEN_S = 120              # so kurz nach dem Löschen gilt der nächste Eintrag desselben Bereichs als der umbenannte
_spiegel_lock = threading.Lock()


def _spiegel_marke(titel: "str | None") -> str:
    """Kennung eines aus Entropie Reductor gespiegelten Eintrags: Sie bleibt gleich, auch wenn die App den Titel davor ändert."""
    m = _APP_SPIEGEL_RE.search(titel or "")
    return " ".join(m.group(0).split()).lstrip("· ").replace("Lernen ·", "EntropieReductor:learning ·") if m else ""   # „· Lernen ·“ schrieben ältere Fassungen der App


def _spiegel_titel(titel: "str | None") -> str:
    return "titel:" + category_key(_APP_SPIEGEL_RE.sub("", titel or ""))


def _spiegel_lies() -> dict:
    try:
        with open(SPIEGEL_KATEGORIEN_PATH, encoding="utf-8") as f:
            d = json.load(f)
        return d if isinstance(d, dict) else {}
    except (OSError, ValueError):
        return {}


def _spiegel_schreib(stand: dict) -> None:
    """Beiwerk: Scheitert es, darf weder Speichern noch Löschen daran hängen."""
    try:
        tmp = SPIEGEL_KATEGORIEN_PATH + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(stand, f, ensure_ascii=False)
        os.replace(tmp, SPIEGEL_KATEGORIEN_PATH)
    except OSError:
        _log(logging.WARNING, "Kategorien eines App-Eintrags nicht gemerkt")


def _spiegel_merke(titel: str, kategorien: list[str]) -> None:
    """Entropie Reductor benennt um, indem es löscht und neu speichert, und kennt dabei nur seine eine Kategorie. Dazwischen liegen
    die übrigen hier: unter der Kennung, bei Einträgen ohne Kennung (aus Cortex in die App gekommen) unter dem Titel."""
    marke = _spiegel_marke(titel)
    if len(kategorien) < 2 or not (marke or any(category_key(k) in SPIEGEL_BEREICHE for k in kategorien)):
        return
    with _spiegel_lock:
        stand = {k: v for k, v in _spiegel_lies().items() if not k.startswith("titel:") or time.time() - v.get("zeit", 0) < SPIEGEL_TITEL_S}
        stand[marke or _spiegel_titel(titel)] = {"kategorien": kategorien, "zeit": time.time()}
        _spiegel_schreib(stand)


def _spiegel_hole(titel: "str | None", kategorien: list[str]) -> tuple[str, list[str]]:
    """Zu einem neu gespeicherten App-Eintrag: (Schlüssel, gemerkte Kategorien). Nur für Titel mit Kennung, ein anderer Schreiber bekommt nichts."""
    marke = _spiegel_marke(titel)
    if not marke:
        return "", []
    with _spiegel_lock:
        stand = _spiegel_lies()
    gesucht = {category_key(k) for k in kategorien}
    # Der Bereich muss passen: Eine Idee übernimmt nichts von einem gleichnamigen Lerneintrag.
    offen = {k: v for k, v in stand.items() if k.startswith("titel:") and time.time() - v.get("zeit", 0) < SPIEGEL_TITEL_S
             and gesucht & {category_key(x) for x in v.get("kategorien") or []}}
    eben = [k for k, v in offen.items() if time.time() - v.get("zeit", 0) < SPIEGEL_EBEN_S]
    schluessel = marke if marke in stand else _spiegel_titel(titel) if _spiegel_titel(titel) in offen else eben[0] if len(eben) == 1 else ""
    return schluessel, list((stand.get(schluessel) or {}).get("kategorien") or []) if schluessel else []


def _spiegel_weg(schluessel: str) -> None:
    if schluessel:
        with _spiegel_lock:
            stand = _spiegel_lies()
            if stand.pop(schluessel, None) is not None:
                _spiegel_schreib(stand)


def _speichere(req: StoreReq, nur_neu: bool = False) -> dict:
    """/store mit Wiederholung, falls sich die Kategorien des ersetzten Eintrags während des Einbettens ändern."""
    for _ in range(4):
        try:
            return _speichere_einmal(req, nur_neu)
        except _CategoryConflict:
            continue
    raise HTTPException(status_code=409, detail="Eintrag wurde parallel geaendert; bitte erneut versuchen")


def _speichere_einmal(req: StoreReq, nur_neu: bool = False) -> dict:
    """Kern von /store. nur_neu=True prüft UNTER der Schreibsperre, dass der Titel frei ist (sonst TitelVergeben).
    Ersetzt der Text einen Eintrag, bleiben dessen Kategorien erhalten und die mitgeschickten kommen dazu (Franks Vorgabe
    23.12.2026): Viele Schreiber kennen nur eine Kategorie. Entfernen geht nur ausdrücklich, über /entry/categories oder PUT /entry."""
    if _is_automatic_programming_session(req):
        _log(logging.WARNING, "Automatisches Programmier-Session-Protokoll abgelehnt",
             title=(req.title or "")[:200], category=req.category)
        raise HTTPException(status_code=403, detail="Automatische Programmier-Session-Protokolle sind deaktiviert")
    _require_store()
    doc_id = make_doc_id(req.user_id, req.title)

    cats = norm_cats(req.categories, req.category)
    gelesen: "set[str] | None" = None     # Kategorien des ersetzten Eintrags beim Lesen; None = gab es nicht
    spiegel = ""
    if req.title and req.title.strip() and not nur_neu:
        da = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1)
        if da:
            bisher = cats_from_payload(da[0].payload or {})
            gelesen = {category_key(c) for c in bisher}
            # Genau dieser Stand steht schon da: nichts schreiben, nichts neu einbetten und vor allem keine Aktualität vortäuschen.
            if (da[0].payload.get("full_text") == req.text and (da[0].payload.get("title") or "") == req.title.strip() and _dedup(cats + bisher)[:12] == bisher
                    and len(_scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), with_payload=False)) == int(da[0].payload.get("chunk_count") or 0)):
                if _HERKUNFT.get().get("gespraech") or _HERKUNFT.get().get("kennung"):      # aus welchem Chat es noch einmal kam, geht trotzdem nicht verloren
                    try:
                        with _entry_write_guard():             # neu lesen: Vor der Sperre kann der Eintrag gelöscht worden sein
                            if frisch := _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1):
                                _vermerke_herkunft(frisch[0].payload)
                    except Exception:  # noqa: BLE001 — der Text steht ja da, das Speichern ist gelungen
                        _log(logging.WARNING, "Herkunft nicht vermerkt", doc_id=doc_id, exc_info=True)
                checkpoint("store", "Unverändert, nichts geschrieben", ok=True, title=req.title, chars=len(req.text), source=req.source)
                return {"ok": True, "doc_id": doc_id, "title": req.title, "category": req.category or None, "chunks": int(da[0].payload.get("chunk_count") or 0),
                        "chars": len(req.text), "source": req.source, "replaced": True, "unveraendert": True, "categories": bisher}
        else:
            spiegel, bisher = _spiegel_hole(req.title, cats)
        cats = _dedup(cats + bisher)[:12]
    category = cats[0] if cats else ""        # primaere Kategorie (Abwaertskompat)
    parents = category_parents(cats)
    parent = parents[0] if parents else ""    # primaerer Haupt-Teil (Abwaertskompat)
    source = (req.source or "manual").strip().lower() or "manual"
    layer = norm_layer(req.layer)
    chunks = chunk_text(req.text)
    _guard_embed_budget(len(chunks))
    t0 = time.time()
    # Batch-Embedding VOR dem Schreib-Guard: das (bei grossen Docs minutenlange) Embedding darf
    # parallele Schreibwege nicht in den 15s-Lock-Timeout (503) treiben — und ein Embedding-Fehler
    # kann so den Bestand gar nicht erst beruehren.
    vecs = embed_many([embed_input(req.title, cats, ch) for ch in chunks], "RETRIEVAL_DOCUMENT")

    with _entry_write_guard():
        now = iso_now()
        created_at = now
        replaced = False
        alt: "dict | None" = None          # der Stand davor, für den Zeitstrahl
        erhalten: dict = {}
        lauf, technisch = "", 0
        if req.title and req.title.strip():
            existing = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1)
            replaced = bool(existing)
            if replaced and nur_neu:
                raise TitelVergeben(req.title)
            if not nur_neu and ({category_key(c) for c in cats_from_payload(existing[0].payload or {})} if existing else None) != gelesen:
                raise _CategoryConflict()     # während des Einbettens kam eine Kategorie dazu oder fiel weg: neu ableiten
            if replaced:
                pl = existing[0].payload
                created_at = pl.get("created_at", now)  # Erstellungsdatum erhalten, nur updated_at neu
                alt, erhalten, layer = _stand_von(pl), _erhalten(pl), payload_layer(pl) if req.layer is None else layer
                if pl.get("full_text") != req.text and (pl.get("valid_until") or "9999")[:10] < datetime.now(_LOCAL_TZ).strftime("%Y-%m-%d"):
                    # Der alte Text galt bis zu einem Tag, der vorbei ist. Der neue ist kein abgelaufener: Sonst fände Jarvis ihn nie.
                    erhalten = {k: v for k, v in erhalten.items() if k not in ("valid_from", "valid_until")}
            elif not nur_neu and (marke := _APP_SPIEGEL_RE.search(req.title.strip())) and (g := ZS.zuletzt_geloescht(marke.group(0))):
                # Entropie Reductor ändert und benennt um, indem es löscht und neu speichert: derselbe Eintrag, seine Geschichte geht weiter.
                lauf, created_at = g["lauf"], g["angelegt"] or now
                alt = {"doc_id": g["doc_id"], "titel": g["titel"], "text": g["text_vorher"] or "", "kategorien": json.loads(g["kategorien"]), "angelegt": created_at,
                       "inhalt_am": g["vorher_seit"] or created_at}
                technisch = g["id"] if time.time() - datetime.fromisoformat(g["zeit"].replace("Z", "+00:00")).timestamp() < SPIEGEL_TECHNISCH_S else 0
        neu = {"doc_id": doc_id, "titel": (req.title or "").strip(), "text": req.text, "kategorien": cats, "angelegt": created_at, "inhalt_am": now,
               "gueltig": f"{erhalten.get('valid_from') or ''}|{erhalten.get('valid_until') or ''}".strip("|")}
        art = art_von(alt, neu) or ("wiederhergestellt" if lauf else "")
        aktuell_seit = now if art in INHALT else (alt or {}).get("inhalt_am") or now
        points = []
        for i, (ch, vec) in enumerate(zip(chunks, vecs)):
            points.append(PointStruct(id=point_id(doc_id, i), vector=vec, payload={
                "doc_id": doc_id,
                "user_id": req.user_id,
                "title": (req.title or "").strip(),
                "category": category,
                "categories": cats,
                "parent": parent,
                "parents": parents,
                "chunk_index": i,
                "chunk_count": len(chunks),
                "chunk_text": ch,
                "full_text": req.text,   # 1:1 — exakt die Eingabe, in jedem Chunk gehalten
                "created_at": created_at,
                "updated_at": now,
                "inhalt_am": aktuell_seit,
                "source": source,
                "layer": layer,
                **erhalten,
            }))
        # Replace ohne Datenverlust: Embeddings und Points existieren bereits vollständig, bevor der
        # aktive Stand berührt wird. Deterministische IDs überschreiben gemeinsame Chunks; alte
        # Rest-Chunks werden erst nach vollständiger Verifikation entfernt. Jeder Teilfehler rollt den
        # exakten Payload+Vektor-Snapshot zurück (gleiches Schutzmuster wie PUT /entry).
        doc_filter = Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))])
        snapshot = _dedup_snapshot_full_text(_scroll(doc_filter, with_vectors=True)) if replaced else []
        expected_ids = {p.id for p in points}
        with _aufzeichnen(alt, neu, req.user_id, art=art, lauf=lauf, source=source):
            try:
                _upsert_batched(points, wait=True)
                # Verifikation OHNE N full_text-Kopien im RAM (OOM-Klasse 1.13.x/1.14): text_len je
                # Chunk pruefen (wird von _upsert_batched zentral gesetzt) + Chunk 0 wortwoertlich.
                current = _scroll(doc_filter, with_payload=["chunk_index", "chunk_count", "text_len"])
                current_by_id = {p.id: p for p in current}
                expected_ok = expected_ids.issubset(current_by_id) and all(
                    (current_by_id[p.id].payload or {}).get("chunk_index") == i
                    and (current_by_id[p.id].payload or {}).get("chunk_count") == len(chunks)
                    and (current_by_id[p.id].payload or {}).get("text_len") == len(req.text)
                    for i, p in enumerate(points)
                )
                if expected_ok:
                    head = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id)),
                                                FieldCondition(key="chunk_index", match=MatchValue(value=0))]),
                                   limit=1, with_payload=["full_text"])
                    expected_ok = bool(head) and (head[0].payload or {}).get("full_text") == req.text
                if not expected_ok:
                    raise RuntimeError("nicht alle neuen Chunks wurden verifiziert")
                stale_ids = [p.id for p in current if p.id not in expected_ids]
                if stale_ids:
                    qc.delete(collection_name=COLLECTION, points_selector=stale_ids, wait=True)
                final_points = _scroll(doc_filter, with_payload=["chunk_index", "chunk_count", "text_len"])
                if ({p.id for p in final_points} != expected_ids or len(final_points) != len(chunks)
                        or any((p.payload or {}).get("text_len") != len(req.text) for p in final_points)):
                    raise RuntimeError("finale Chunk-Menge stimmt nicht")
                _bm25_invalidate()
            except Exception as store_exc:  # noqa: BLE001 — jeder Teilfehler stellt den alten Stand wieder her
                try:
                    _restore_doc_snapshot(doc_id, snapshot)
                except Exception as rollback_exc:  # noqa: BLE001
                    raise RuntimeError(
                        f"Store fehlgeschlagen ({type(store_exc).__name__}); Rollback fehlgeschlagen "
                        f"({type(rollback_exc).__name__})"
                    ) from store_exc
                raise
        if technisch:
            # Das Löschen eben war nur der halbe Schritt einer Änderung: aus dem Zeitstrahl und aus dem Papierkorb nehmen, dort läge sonst jede alte Fassung.
            ZS.technisch(technisch)
            with _trash_lock:
                _trash_save([t for t in _trash_load() if t.get("doc_id") != alt["doc_id"]])

    # Intent-Checkpoint: beweist, dass der gespeicherte Volltext EXAKT die Eingabe ist (1:1)
    stored_ok = bool(points) and points[0].payload["full_text"] == req.text
    _spiegel_weg(spiegel)
    checkpoint("store", "Text wird WORTWOERTLICH 1:1 gespeichert (keine KI-Bearbeitung)", ok=stored_ok,
               title=req.title or None, category=req.category or None, chunks=len(chunks),
               chars=len(req.text), replaced=replaced, source=source, ms=int((time.time() - t0) * 1000))
    return {"ok": True, "doc_id": doc_id, "title": req.title or None,
            "category": req.category or None, "chunks": len(chunks), "chars": len(req.text),
            "source": source, "replaced": replaced, "categories": cats, "angelegt": created_at, "art": art}


def _sort_recent(items) -> list[dict]:
    """Eintraege nach Aktualitaet sortieren — das NEUESTE zuerst (Frank-Wunsch 2026-06-24).
    Es zaehlt, wann sich der INHALT zuletzt aenderte (inhalt_am); Kategorien, Umbau und Abrufe zaehlen nicht."""
    return sorted(items, key=inhalt_am, reverse=True)


@app.get("/by-title", dependencies=[Depends(require_auth)])
def by_title(title: str, user_id: str = "frank", gemeint: bool = False) -> dict:
    """Exakter Abruf per Titel -> liefert das GANZE Dokument 1:1. [gemeint]: auch ohne den Stand im Titel und unter einem früheren Titel, wenn das eindeutig ist
    (finde_gemeinten). Wer prüft, ob ein Titel frei ist, lässt es weg. „nur_stand“ in der Antwort: Der Eintrag heißt bis auf den Stand wie angefragt; nur dann darf
    darüber auch geändert werden."""
    _require_store()
    doc_id = make_doc_id(user_id, title)
    real_title = title
    # NUR 1 Chunk laden: full_text ist 1:1 in JEDEM Chunk -> ein Chunk genuegt fuer das GANZE Dokument.
    # limit=1000 lud bei einem sehr grossen Doc (z.B. 1,4 Mio Zeichen, viele Chunks) ALLE Chunks mit je
    # einer vollen full_text-Kopie -> hunderte MB gleichzeitig im RAM -> OOM BEIM ABRUF (Frank-Bug
    # 2026-06-26: 1,4M-Doc liess sich nicht abrufen, brain-api stuerzte ab). limit=1 = sicher + vollstaendig.
    points = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1)
    if not points:
        # Toleranter Fallback: LLM hat dem Titel Listen-Dekorationen angeklebt ('[Kategorie]',
        # '— N Zeichen', '92.'). resolve_title liefert den ECHTEN Titel + doc_id (Frank-Bug 2026-06-27).
        resolved = resolve_title(user_id, title)
        if resolved:
            real_title, doc_id = resolved
            points = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1)
            checkpoint("by_title", "Toleranter Fallback hat verschmutzten Titel aufgeloest", ok=True,
                       angefragt=title, aufgeloest=real_title)
    aehnlich: list[str] = []
    nur_stand = True
    if not points and gemeint:
        treffer, aehnlich = finde_gemeinten(user_id, title)
        if treffer:
            real_title, doc_id = treffer
            nur_stand = _ohne_stand(real_title) == _ohne_stand(title)
            points = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1)
            checkpoint("by_title", "Titel ohne Stand oder früherer Titel aufgelöst", ok=True, angefragt=title, aufgeloest=real_title)
    if not points:
        checkpoint("by_title", "Abruf per Titel", ok=False, found=False, title=title)
        return {"ok": True, "found": False, "title": title, "text": None, "aehnlich": aehnlich}
    full = points[0].payload.get("full_text", "")
    checkpoint("by_title", "Abruf per Titel gibt das GANZE Dokument 1:1 zurueck", ok=bool(full),
               title=real_title, chars=len(full))
    return {"ok": True, "found": True, "title": real_title, "doc_id": doc_id, "nur_stand": nur_stand,
            "category": points[0].payload.get("category") or None,
            "categories": cats_from_payload(points[0].payload),
            "source": points[0].payload.get("source") or None,
            "layer": payload_layer(points[0].payload),
            "trust": source_trust(points[0].payload.get("source")),
            "valid_from": points[0].payload.get("valid_from") or None,
            "valid_until": points[0].payload.get("valid_until") or None,
            "created_at": points[0].payload.get("created_at"), "inhalt_am": inhalt_am(points[0].payload), **_zeitfelder(points[0].payload),
            "updated_at": points[0].payload.get("updated_at"), "text": full}


@app.get("/by-id", dependencies=[Depends(require_auth)])
def by_id(doc_id: str, user_id: str = "frank") -> dict:
    """Direkter Volltextabruf eines bekannten Eintrags ohne Titelauflösung oder Bestandsscan."""
    _require_store()
    doc_id = (doc_id or "").strip()
    if not doc_id:
        raise HTTPException(status_code=400, detail="doc_id erforderlich")
    points = _scroll(Filter(must=[
        FieldCondition(key="user_id", match=MatchValue(value=user_id)),
        FieldCondition(key="doc_id", match=MatchValue(value=doc_id)),
    ]), limit=1)
    if not points:
        checkpoint("by_id", "Abruf per doc_id", ok=False, found=False, doc_id=doc_id)
        return {"ok": True, "found": False, "doc_id": doc_id, "text": None}
    payload = points[0].payload
    full = payload.get("full_text", "")
    checkpoint("by_id", "Abruf per doc_id gibt das GANZE Dokument 1:1 zurueck", ok=bool(full),
               doc_id=doc_id, chars=len(full))
    return {"ok": True, "found": True, "doc_id": doc_id,
            "title": payload.get("title") or None,
            "category": payload.get("category") or None,
            "categories": cats_from_payload(payload),
            "source": payload.get("source") or None,
            "layer": payload_layer(payload),
            "trust": source_trust(payload.get("source")),
            "valid_from": payload.get("valid_from") or None,
            "valid_until": payload.get("valid_until") or None,
            "created_at": payload.get("created_at"), "inhalt_am": inhalt_am(payload), **_zeitfelder(payload),
            "updated_at": payload.get("updated_at"), "text": full}


def _load_full_texts(items: list[dict]) -> list[dict]:
    """Volltexte fuer eine (bereits gedeckelte) Item-Liste nachladen — 1 Chunk je doc_id
    (full_text liegt 1:1 in jedem Chunk). Haelt so nur die tatsaechlich gelieferten Texte im RAM."""
    for it in items:
        pts = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=it["doc_id"]))]),
                      limit=1, with_payload=["full_text"])
        it["text"] = (pts[0].payload or {}).get("full_text", "") if pts else ""
    return items


@app.get("/by-category", dependencies=[Depends(require_auth)])
def by_category(category: str, user_id: str = "frank", limit: int = 0,
                include_text: bool = True) -> dict:
    """Alle Eintraege einer Kategorie (auf Dokument-Ebene dedupliziert), jeweils 1:1.
    limit>0 liefert nur die N AKTUELLSTEN Eintraege. include_text=false liefert fuer schnelle
    Listenansichten nur Metadaten plus Vorschautext und spart das serielle Volltext-Nachladen;
    Default true behaelt das bisherige 1:1-Verhalten. 'total' nennt immer die Gesamtzahl."""
    _require_store()
    cat = canonical_category(category)
    ready_before = True
    try:
        ready_before = getattr(qc.get_collection(COLLECTION).status, "value", "").lower() in ("green", "yellow")
    except Exception:  # noqa: BLE001 — Status-Hickup darf den vorhandenen Lesepfad nicht blockieren
        pass
    if not ready_before:
        return {"ok": True, "ready": False, "category": cat, "count": 0, "total": 0, "items": []}
    flt = Filter(must=[
        FieldCondition(key="user_id", match=MatchValue(value=user_id)),
        # NUR Chunk 0 je Dokument: full_text ist 1:1 in JEDEM Chunk -> 1 Chunk genuegt; verhindert,
        # dass ALLE Chunks (jeder mit voller full_text-Kopie) grosser Docs in den RAM kommen (OOM-Schutz,
        # Frank-Bug 2026-06-26 — ein 1,4M-Doc je Kategorie haette sonst N Kopien geladen).
        FieldCondition(key="chunk_index", match=MatchValue(value=0)),
        # Multi-Category: matcht das neue Array 'categories' ODER (Abwaertskompat) das alte 'category'
        _category_match_filter(cat),
    ])
    # Bei limit>0: erst NUR Metadaten laden (kein full_text), sortieren, deckeln — Volltexte danach
    # gezielt fuer die Top-N. Bei limit=0 wie bisher alles inkl. Volltext in einem Scroll.
    meta_only = limit > 0 or not include_text
    payload_fields = ["doc_id", "title", "category", "categories", "source", "layer",
                      "created_at", "updated_at", "inhalt_am"] + (["chunk_text"] if not include_text else []) if meta_only else True
    points = _scroll(flt, with_payload=payload_fields)
    seen: dict[str, dict] = {}
    for p in points:
        did = p.payload.get("doc_id")
        if did not in seen:
            seen[did] = {"doc_id": did, "title": p.payload.get("title") or None,
                          "text": "" if meta_only else p.payload.get("full_text", ""),
                          "match": (p.payload.get("chunk_text") or "")[:320] if not include_text else None,
                          "category": canonical_category(p.payload.get("category")) or None,
                          "categories": cats_from_payload(p.payload),
                          "source": p.payload.get("source") or None,
                          "layer": payload_layer(p.payload),
                          "trust": source_trust(p.payload.get("source")),
                          "created_at": p.payload.get("created_at"), "inhalt_am": inhalt_am(p.payload),
                          "updated_at": p.payload.get("updated_at")}
    items = _sort_recent(seen.values())   # Neueste zuerst (nach Aktualitaet)
    total = len(items)
    if limit > 0:
        items = items[:limit]
    if include_text and meta_only:
        items = _load_full_texts(items)
    ready_after = True
    try:
        ready_after = getattr(qc.get_collection(COLLECTION).status, "value", "").lower() in ("green", "yellow")
    except Exception:  # noqa: BLE001
        pass
    return {"ok": True, "ready": ready_before and ready_after,
            "category": cat, "count": len(items), "total": total, "items": items}


@app.get("/category-item", dependencies=[Depends(require_auth)])
def category_item(category: str, index: int = 1, user_id: str = "frank") -> dict:
    """EINEN Eintrag einer Kategorie per 1-basiertem Index -> der GANZE Text 1:1, plus 'total'.
    Zweck (Frank-Wunsch 2026-06-27): narrensicheres, sequentielles Einlesen einer ganzen Kategorie
    (z.B. der Arbeitsregeln) fuer JEDES Modell — auch ganz schwache. Der Client iteriert index=1..total,
    OHNE einen Titel raten oder eine Liste parsen zu muessen (eine simple Zahl kann kein Modell vermasseln).
    STABILE Reihenfolge (nach Titel sortiert), damit die Iteration ueber mehrere Aufrufe konsistent bleibt
    (unabhaengig von updated_at). OOM-sicher: fuer die Liste NUR Metadaten, den Volltext NUR fuer den
    EINEN gewuenschten Eintrag (fastapi §8, wie /by-title)."""
    _require_store()
    cat = canonical_category(category)
    # 1) NUR Metadaten aller Eintraege der Kategorie (KEIN full_text -> kein OOM auch bei grossen Kategorien)
    points = _scroll(Filter(must=[
        FieldCondition(key="user_id", match=MatchValue(value=user_id)),
        FieldCondition(key="chunk_index", match=MatchValue(value=0)),   # 1 Chunk je Doc -> 1 Zeile je Eintrag
        _category_match_filter(cat),
    ]), with_payload=["doc_id", "title"])
    seen: dict[str, str] = {}   # doc_id -> Titel (dedupliziert)
    for p in points:
        did = p.payload.get("doc_id")
        if did and did not in seen:
            seen[did] = (p.payload.get("title") or "").strip()
    # Stabile, deterministische Reihenfolge ueber alle Aufrufe (nach Titel, dann doc_id)
    ordered = sorted(seen.items(), key=lambda kv: (kv[1].lower(), kv[0]))
    total = len(ordered)
    if total == 0:
        return {"ok": True, "found": False, "category": cat, "index": index, "total": 0, "text": None}
    if index < 1 or index > total:
        return {"ok": True, "found": False, "category": cat, "index": index, "total": total,
                "text": None, "error": f"index {index} ausserhalb 1..{total}"}
    doc_id, title = ordered[index - 1]
    # 2) Volltext NUR fuer diesen einen Eintrag (limit=1; full_text liegt 1:1 in jedem Chunk)
    pts = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1)
    full = pts[0].payload.get("full_text", "") if pts else ""
    checkpoint("category_item", "Sequentieller Kategorie-Abruf per Index (1:1)", ok=bool(full),
               category=cat, index=index, total=total, title=title, chars=len(full))
    return {"ok": True, "found": True, "category": cat, "index": index, "total": total,
            "title": title, "doc_id": doc_id,
            "categories": cats_from_payload(pts[0].payload) if pts else [],
            "source": (pts[0].payload.get("source") or None) if pts else None,
            "layer": payload_layer(pts[0].payload) if pts else None,
            "trust": source_trust(pts[0].payload.get("source")) if pts else None,
            "created_at": pts[0].payload.get("created_at") if pts else None, "inhalt_am": inhalt_am(pts[0].payload) if pts else None,
            **(_zeitfelder(pts[0].payload) if pts else {"verlauf": "", "herkunft": "", "herkunft_zuletzt": ""}), "text": full}


@app.get("/by-parent", dependencies=[Depends(require_auth)])
def by_parent(parent: str, user_id: str = "frank", limit: int = 0,
              include_text: bool = True) -> dict:
    """Alle Eintraege UNTER einer Hauptkategorie (= 'Haupt' und alle 'Haupt/Unter'), via parent-Feld
    (exakter MatchValue — Qdrant hat keinen Praefix-Operator). Auf Dokument-Ebene dedupliziert, 1:1.
    limit>0 liefert nur die N aktuellsten Eintraege. include_text=false liefert Metadaten plus
    Vorschautext ohne N serielle Volltextabrufe (s. by_category)."""
    _require_store()
    par = canonical_category(parent)
    # Ladefenster-/ready-Schutz wie by_category (1.34.2): waehrend eines Neuaufbaus/Reindex nie eine
    # partielle Liste als vollstaendig ausgeben — sofort leer + ready:False melden.
    ready_before = True
    try:
        ready_before = getattr(qc.get_collection(COLLECTION).status, "value", "").lower() in ("green", "yellow")
    except Exception:  # noqa: BLE001 — Status-Hickup darf den vorhandenen Lesepfad nicht blockieren
        pass
    if not ready_before:
        return {"ok": True, "ready": False, "parent": par, "count": 0, "total": 0, "items": []}
    meta_only = limit > 0 or not include_text
    payload_fields = ["doc_id", "title", "category", "categories", "parent", "source", "layer",
                      "created_at", "updated_at", "inhalt_am"] + (["chunk_text"] if not include_text else []) if meta_only else True
    points = _scroll(Filter(must=[
        FieldCondition(key="user_id", match=MatchValue(value=user_id)),
        # NUR Chunk 0 je Dokument (full_text 1:1 in jedem Chunk) -> OOM-Schutz bei grossen Docs (s. by_category).
        FieldCondition(key="chunk_index", match=MatchValue(value=0)),
        # Multi-Category: matcht das neue Array 'parents' ODER (Abwaertskompat) das alte 'parent'
        _parent_match_filter(par),
    ]), with_payload=payload_fields)
    seen: dict[str, dict] = {}
    for p in points:
        did = p.payload.get("doc_id")
        if did not in seen:
            seen[did] = {"doc_id": did, "title": p.payload.get("title") or None,
                          "text": "" if meta_only else p.payload.get("full_text", ""),
                          "match": (p.payload.get("chunk_text") or "")[:320] if not include_text else None,
                          "category": canonical_category(p.payload.get("category")) or None,
                          "categories": cats_from_payload(p.payload),
                          "parent": canonical_category(p.payload.get("parent")) or None,
                          "source": p.payload.get("source") or None,
                          "layer": payload_layer(p.payload),
                          "trust": source_trust(p.payload.get("source")),
                          "created_at": p.payload.get("created_at"), "inhalt_am": inhalt_am(p.payload), "updated_at": p.payload.get("updated_at")}
    items = _sort_recent(seen.values())
    total = len(items)
    if limit > 0:
        items = items[:limit]
    if include_text and meta_only:
        items = _load_full_texts(items)
    ready_after = True
    try:
        ready_after = getattr(qc.get_collection(COLLECTION).status, "value", "").lower() in ("green", "yellow")
    except Exception:  # noqa: BLE001
        pass
    return {"ok": True, "ready": ready_before and ready_after,
            "parent": par, "count": len(items), "total": total, "items": items}


@app.post("/backfill-parent", dependencies=[Depends(require_auth)])
@serialized_entry_write
def backfill_parent(user_id: str = "frank") -> dict:
    """Einmal-Migration: setzt das 'parent'-Feld (Hauptkategorie vor dem '/') auf ALLEN bestehenden
    Eintraegen per set_payload (KEIN Re-Embed — billig). Macht 'alles unter Haupt' auch fuer den
    Altbestand filterbar. Idempotent: kann gefahrlos mehrfach laufen. Sync def -> Threadpool (fastapi §1)."""
    _require_store()
    # OOM-Schutz (2026-07-02, gleiche Klasse wie qdrant §8): NUR die Kategorie-Felder laden —
    # der Default (voller Payload) zog hier ALLE full_texts ALLER Chunks in den RAM (bei grossen
    # Almanachen hunderte MB). KEIN chunk_index-Filter: das parent-Feld muss auf JEDEN Chunk.
    points = _scroll(Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=user_id))]),
                     with_payload=["category", "parent"])
    # je Hauptkategorie die zugehoerigen Point-IDs sammeln, dann gebuendelt set_payload
    by_par: dict[str, list] = {}
    for p in points:
        par = category_parent(p.payload.get("category"))
        if (p.payload.get("parent") or "") == par:
            continue  # schon korrekt -> ueberspringen
        by_par.setdefault(par, []).append(p.id)
    updated = 0
    for par, ids in by_par.items():
        qc.set_payload(collection_name=COLLECTION, payload={"parent": par}, points=ids, wait=True)
        updated += len(ids)
    _bm25_invalidate()
    checkpoint("backfill_parent", "parent-Feld auf Altbestand gesetzt (set_payload, kein Re-Embed)",
               ok=True, chunks_updated=updated, groups=len(by_par))
    return {"ok": True, "chunks_updated": updated, "groups": len(by_par)}


class ValidityReq(BaseModel):
    doc_id: str = Field(..., min_length=1)
    valid_from: str | None = Field(default=None, max_length=10, description="Gueltig ab (YYYY-MM-DD) — leer/None = kein Beginn gesetzt")
    valid_until: str | None = Field(default=None, max_length=10, description="Gueltig bis (YYYY-MM-DD) — leer/None = unbegrenzt gueltig")
    user_id: str = Field(default="frank")


_VALIDITY_DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


@app.put("/entry/validity", dependencies=[Depends(require_auth)])
@serialized_entry_write
def entry_validity(req: ValidityReq) -> dict:
    """Bi-temporale Fakten (Level-2 #4): setzt gueltig-ab/gueltig-bis EINES Eintrags.

    Wird NUR manuell aufgerufen (Dashboard-Drawer) — NIE automatisch (Franks Vorgabe).
    Nichts wird geloescht: ein abgelaufener Eintrag bleibt voll auffindbar und wird in
    Suche/Agent nur als 'galt bis X' gekennzeichnet. set_payload auf alle Chunks
    (Feld-Drift-Schutz qdrant.md §9); leeres Feld entfernt die jeweilige Grenze."""
    _require_store()
    vf = (req.valid_from or "").strip()
    vu = (req.valid_until or "").strip()
    for label, v in (("valid_from", vf), ("valid_until", vu)):
        if v and not _VALIDITY_DATE_RE.match(v):
            raise HTTPException(status_code=422, detail=f"{label} muss YYYY-MM-DD sein (oder leer).")
    if vf and vu and vu < vf:
        raise HTTPException(status_code=422, detail="valid_until liegt vor valid_from.")
    pts = _scroll(Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=req.user_id)),
                               FieldCondition(key="doc_id", match=MatchValue(value=req.doc_id))]))
    if not pts:
        raise HTTPException(status_code=404, detail="Eintrag nicht gefunden.")
    ids = [p.id for p in pts]
    to_set = {k: v for k, v in (("valid_from", vf), ("valid_until", vu)) if v}
    to_clear = [k for k, v in (("valid_from", vf), ("valid_until", vu)) if not v]
    alt = _stand_von(pts[0].payload)
    with _aufzeichnen(alt, {**alt, "gueltig": f"{vf}|{vu}".strip("|")}, req.user_id, anlass=f"gültig {'ab ' + vf if vf else ''}{' bis ' + vu if vu else ''}".strip() if vf or vu else "gilt wieder unbegrenzt"):
        if to_set:
            qc.set_payload(collection_name=COLLECTION, payload=to_set, points=ids, wait=True)
        if to_clear:
            try:
                qc.delete_payload(collection_name=COLLECTION, keys=to_clear, points=ids, wait=True)
            except Exception:  # noqa: BLE001 — Felder existierten evtl. nie; Loeschen ist dann ein No-Op
                pass
    _bm25_invalidate()
    checkpoint("entry_validity", "Gueltigkeit (bi-temporal) manuell gesetzt — Eintrag bleibt voll erhalten",
               ok=True, doc_id=req.doc_id, valid_from=vf or None, valid_until=vu or None)
    return {"ok": True, "doc_id": req.doc_id, "valid_from": vf or None, "valid_until": vu or None}


class TouchReq(BaseModel):
    doc_ids: list[str] = Field(..., min_length=1, max_length=50, description="doc_ids der bei einer Antwort tatsaechlich benutzten Eintraege")
    user_id: str = Field(default="frank")


@app.post("/entries/touch", dependencies=[Depends(require_auth)])
@serialized_entry_write
def entries_touch(req: TouchReq) -> dict:
    """Recall-Verstaerkung (Level-2 #7): registriert einen Abruf — erhoeht access_count und
    setzt last_accessed_at (die 'Vergessens-Uhr' wird zurueckgestellt). Reine Metadaten
    (set_payload auf alle Chunks) — Text/Vektor/Ranking-Basis bleiben unberuehrt. Idempotent
    unkritisch (ein Doppel-Touch zaehlt schlicht +1)."""
    _require_store()
    now = iso_now()
    touched = 0
    for did in dict.fromkeys(d.strip() for d in req.doc_ids if d and d.strip()):
        pts = _scroll(Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=req.user_id)),
                                   FieldCondition(key="doc_id", match=MatchValue(value=did))]),
                      with_payload=["access_count"])
        if not pts:
            continue
        ac = int(pts[0].payload.get("access_count") or 0) + 1
        qc.set_payload(collection_name=COLLECTION,
                       payload={"access_count": ac, "last_accessed_at": now},
                       points=[p.id for p in pts], wait=False)
        touched += 1
    checkpoint("entries_touch", "Abruf registriert (Recall-Verstaerkung: access_count+1, Vergessens-Uhr zurueckgesetzt)",
               ok=True, requested=len(req.doc_ids), touched=touched)
    return {"ok": True, "touched": touched}


@app.get("/category-counts", dependencies=[Depends(require_auth)])
def category_counts(user_id: str = "frank") -> dict:
    """Alle BEFUELLTEN Kategorien mit Anzahl EINTRAEGE (auf doc_id dedupliziert, nicht Chunks).
    Quelle der Payload-Kategorien; leere (eintragslose) Kategorien kennt nur die Agent-Registry."""
    _require_store()
    # OOM-Schutz: NUR die Zaehl-Felder laden (doc_id + Kategorien), NICHT full_text — sonst zieht
    # ein einzelner category-counts-Abruf ALLE Volltexte gleichzeitig in den RAM (Frank-Bug
    # 2026-06-26: 60-70 grosse Almanache -> >2 GB -> OOM-Loop). fastapi §8/§9 (nicht alles in den RAM).
    # Performance (2026-07-02): NUR Chunk 0 je Dokument scannen — Kategorien/doc_id sind in JEDEM
    # Chunk identisch, das Ergebnis (doc_id-dedupliziert) bleibt EXAKT gleich, aber der Scan laeuft
    # ueber ~5x weniger Punkte. Wichtig: dieser Endpoint laeuft bei JEDEM 20s-Dashboard-Poll.
    points = _scroll(Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=user_id)),
                                  FieldCondition(key="chunk_index", match=MatchValue(value=0))]),
                     with_payload=["doc_id", "categories", "category"])
    seen: dict[str, set] = {}
    countable_docs: set = set()
    for p in points:
        did = p.payload.get("doc_id")
        cats = cats_from_payload(p.payload)
        if not cats or any(not is_overview_total_excluded(c) for c in cats):   # kategorieloser Nutz-Eintrag zaehlt mit (any([]) waere sonst False)
            countable_docs.add(did)
        for c in cats:   # Multi-Category: Eintrag zaehlt in JEDER seiner Kategorien
            seen.setdefault(c, set()).add(did)
    counts = {c: len(dids) for c, dids in seen.items()}
    # total_distinct = Anzahl sichtbarer Nutz-Eintraege (jeder doc_id 1x). Gespraeche und bugfixes/*
    # bleiben als Kategorien sichtbar, zaehlen aber nicht in 'Eintraege gesamt'.
    checkpoint("category_counts", "Kategorien mit Eintragszahl (Multi-Category, doc_id-dedupliziert) + total_distinct",
               ok=True, categories=len(counts), total=len(countable_docs))
    return {"ok": True, "counts": counts, "total_distinct": len(countable_docs)}


def _halte_kategorien_fest(docs: "set[str]", vorher: dict[str, dict], kategorien: list[str], user_id: str, anlass: str) -> None:
    """Umbenennen und Lösen einer Kategorie trifft viele Einträge auf einmal: je Eintrag ein Ereignis, ohne Text (er blieb gleich)."""
    for d in docs:
        alt = {**vorher[d], "text": None}
        with _aufzeichnen(alt, {**alt, "kategorien": kategorien}, user_id, art="kategorien", anlass=anlass):
            pass


@app.post("/rename-category", dependencies=[Depends(require_auth)])
@serialized_entry_write
def rename_category(req: RenameCategoryReq) -> dict:
    """Benennt eine Kategorie in ALLEN Payloads um (set_payload — der Vektor bleibt unangetastet,
    KEIN Re-Embedding). Existiert 'new' bereits, ist das Ergebnis ein Merge (alle 'old'-Eintraege
    wandern nach 'new'). Loescht NIE einen Eintrag."""
    _require_store()
    old_raw = (req.old or "").strip()
    old, new = canonical_category(old_raw), canonical_category(req.new)
    if not old or not new:
        raise HTTPException(status_code=400, detail="old/new duerfen nicht leer sein")
    flt = Filter(must=[
        FieldCondition(key="user_id", match=MatchValue(value=req.user_id)),
        # Multi-Category (seit 1.11.0): auch Eintraege matchen, die 'old' NUR im Array 'categories'
        # tragen (z.B. sekundaere Kategorie) — vorher blieben die komplett unangetastet.
        _category_match_filter(old),
    ])
    # OOM-sicher: NUR die Kategorie-Felder laden, KEIN full_text (qdrant §8 / Frank-Bug 2026-06-26)
    pts = _scroll(flt, with_payload=["doc_id", "title", "category", "categories", "created_at", "updated_at", "inhalt_am"])
    docs = {p.payload.get("doc_id") for p in pts}
    vorher = {p.payload.get("doc_id"): _stand_von(p.payload) for p in pts}
    if (old_raw != new or old != new) and pts:
        # KERN-FIX (Tiefen-Debugging 2026-07-02): das komplette Kategorie-Feld-Set je Punkt neu
        # ableiten — primaeres 'category', das Array 'categories' UND 'parent'/'parents'. Vorher
        # wurde NUR 'category' umgeschrieben; cats_from_payload bevorzugt aber das Array, daher
        # blieb der Eintrag unter dem ALTEN Namen zaehl-/findbar (category-counts, by-category,
        # by-parent). Gebuendelt je identischem Ziel-Payload (wenige set_payload-Requests).
        groups: dict[str, tuple[dict, list]] = {}
        for p in pts:
            pl = p.payload or {}
            cats = cats_from_payload(pl)
            new_cats = _dedup([new if category_key(c) == category_key(old) else c for c in cats]) or [new]
            old_primary = canonical_category(pl.get("category"))
            cat_primary = new if category_key(old_primary) == category_key(old) else old_primary
            parents = category_parents(new_cats)
            payload = {"category": cat_primary, "categories": new_cats,
                       "parent": category_parent(cat_primary) or (parents[0] if parents else ""),
                       "parents": parents}
            key = json.dumps(payload, sort_keys=True, ensure_ascii=False)
            groups.setdefault(key, (payload, []))[1].append(p.id)
        von = {p.id: p.payload.get("doc_id") for p in pts}
        for payload, ids in groups.values():
            # wait=True: Operation abgeschlossen bevor das Dashboard neu laedt (sonst alte Werte sichtbar)
            qc.set_payload(collection_name=COLLECTION, payload=payload, points=ids, wait=True)
            _halte_kategorien_fest({von[i] for i in ids}, vorher, payload["categories"], req.user_id, f"Kategorie „{old}“ heißt jetzt „{new}“")
    _bm25_invalidate()
    checkpoint("rename_category", "Kategorie in allen Payloads umbenannt (inkl. categories-Array + parent/parents; Vektor unangetastet, kein Re-Embed)",
               ok=True, old=old, new=new, points=len(pts), entries=len(docs))
    return {"ok": True, "old": old, "new": new, "points": len(pts), "entries": len(docs)}


@app.post("/detach-category", dependencies=[Depends(require_auth)])
@serialized_entry_write
def detach_category(req: DetachCategoryReq) -> dict:
    """Loescht die KATEGORIE, nicht die Eintraege: setzt category auf '' bei allen Eintraegen
    dieser Kategorie. Die Eintraege (Vektoren + Volltext) bleiben vollstaendig erhalten — nur das
    Kategorie-Etikett faellt weg. NIEMALS ein Eintrag geloescht."""
    _require_store()
    name = canonical_category(req.name)
    if not name:
        raise HTTPException(status_code=400, detail="name darf nicht leer sein")
    flt = Filter(must=[
        FieldCondition(key="user_id", match=MatchValue(value=req.user_id)),
        # Multi-Category (seit 1.11.0): auch Eintraege matchen, die das Etikett NUR im Array tragen
        _category_match_filter(name),
    ])
    # OOM-sicher: NUR die Kategorie-Felder laden, KEIN full_text (qdrant §8)
    pts = _scroll(flt, with_payload=["doc_id", "title", "category", "categories", "created_at", "updated_at", "inhalt_am"])
    docs = {p.payload.get("doc_id") for p in pts}
    vorher = {p.payload.get("doc_id"): _stand_von(p.payload) for p in pts}
    if pts:
        # KERN-FIX (Tiefen-Debugging 2026-07-02): das Etikett auch aus dem Array 'categories'
        # entfernen + 'parent'/'parents' neu ableiten. Vorher wurde nur 'category' geleert;
        # cats_from_payload bevorzugt das Array -> der Eintrag blieb in category-counts/by-category
        # unter dem Namen sichtbar, detach war fuer Array-Eintraege faktisch WIRKUNGSLOS.
        # Traegt ein Eintrag mehrere Kategorien, wird die erste verbleibende zur primaeren.
        groups: dict[str, tuple[dict, list]] = {}
        for p in pts:
            pl = p.payload or {}
            new_cats = [c for c in cats_from_payload(pl) if category_key(c) != category_key(name)]
            cat_primary = canonical_category(pl.get("category"))
            if category_key(cat_primary) == category_key(name):
                cat_primary = new_cats[0] if new_cats else ""
            parents = category_parents(new_cats)
            payload = {"category": cat_primary, "categories": new_cats,
                       "parent": category_parent(cat_primary) or (parents[0] if parents else ""),
                       "parents": parents}
            key = json.dumps(payload, sort_keys=True, ensure_ascii=False)
            groups.setdefault(key, (payload, []))[1].append(p.id)
        von = {p.id: p.payload.get("doc_id") for p in pts}
        for payload, ids in groups.values():
            qc.set_payload(collection_name=COLLECTION, payload=payload, points=ids, wait=True)
            _halte_kategorien_fest({von[i] for i in ids}, vorher, payload["categories"], req.user_id, f"Kategorie „{name}“ gelöst")
    _bm25_invalidate()
    checkpoint("detach_category", "Kategorie-Etikett entfernt (auch aus dem categories-Array) — Eintraege bleiben 1:1 erhalten",
               ok=True, name=name, points=len(pts), entries=len(docs))
    return {"ok": True, "name": name, "points": len(pts), "entries": len(docs)}


@app.post("/entry/category", dependencies=[Depends(require_auth)])
def set_entry_category(req: EntryCategoryReq) -> dict:
    """Aendert die Kategorie EINES Eintrags (per doc_id). Da die Kategorie das EMBEDDING mitpraegt
    (metadata-enriched, best-practices/server/rag-retrieval.md §4), reicht set_payload NICHT mehr —
    der Eintrag wird mit dem neuen Kategorie-Praefix FRISCH eingebettet (full_text/Titel/created_at
    bleiben 1:1). Setzt zugleich das abgeleitete 'parent'-Feld. Sync def -> Threadpool (fastapi §1).
    KEIN Delete-before-Embed: Embedding laeuft VOR jeder Loeschung — ein Embedding-/Budget-Fehler
    (429/Gemini) kann den Eintrag nicht mehr unwiederbringlich loeschen (gleiche Klasse wie 1.32.0).
    Optimistische Nebenlaeufigkeit (1.38.0): der ERHALTENE full_text/Titel wird ausserhalb des Guards
    gelesen+embedded; ein updated_at-Versionscheck unter dem Guard verwirft einen stalen Ueberschreiber."""
    _require_store()
    doc_filter = Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=req.doc_id))])
    for _attempt in range(4):   # begrenzter Retry: ein paralleler Voll-Ersatz (V1->V2) waehrend des Embeddings
        pts = _scroll(Filter(must=[
            FieldCondition(key="doc_id", match=MatchValue(value=req.doc_id)),
            FieldCondition(key="user_id", match=MatchValue(value=req.user_id)),
        ]), limit=1)   # nur 1 Chunk: full_text/Metadaten sind 1:1 in jedem Chunk -> OOM-Schutz bei grossen Docs (Frank 2026-06-26)
        if not pts:
            raise HTTPException(status_code=404, detail="Eintrag nicht gefunden")
        pl = pts[0].payload
        base_updated_at = pl.get("updated_at")   # Versionstoken der ERHALTENEN Felder (full_text/Titel/created_at)
        old_cat = (pl.get("category") or "").strip()
        new_cat = (req.category or "").strip()
        new_cats = [new_cat] if new_cat else []   # /entry/category setzt GENAU eine Kategorie (Einzel-Wechsel); Multi -> /entry/categories
        new_parents = category_parents(new_cats)
        new_parent = new_parents[0] if new_parents else ""
        title = (pl.get("title") or "").strip()
        full_text = pl.get("full_text", "")
        created_at = pl.get("created_at", iso_now())
        source = (pl.get("source") or "manual").strip().lower() or "manual"
        layer = payload_layer(pl)   # Ebene beim Rebuild erhalten (Feld-Drift-Schutz, qdrant.md §9)
        validity = {**_erhalten(pl), "inhalt_am": inhalt_am(pl)}   # eine andere Kategorie macht den Inhalt nicht neuer
        now = iso_now()

        chunks = chunk_text(full_text)
        _guard_embed_budget(len(chunks))
        t0 = time.time()
        # Embedding VOR Guard und VOR jeder Loeschung (Datenverlust-Schutz + fastapi §2)
        vecs = embed_many([embed_input(title, new_cats, ch) for ch in chunks], "RETRIEVAL_DOCUMENT")  # gebuendelt statt seriell
        points = []
        for i, (ch, vec) in enumerate(zip(chunks, vecs)):
            points.append(PointStruct(id=point_id(req.doc_id, i), vector=vec, payload={
                "doc_id": req.doc_id, "user_id": req.user_id, "title": title,
                "category": new_cat, "categories": new_cats, "parent": new_parent, "parents": new_parents, "chunk_index": i, "chunk_count": len(chunks),
                "chunk_text": ch, "full_text": full_text, "created_at": created_at, "updated_at": now, "source": source, "layer": layer, **validity,
            }))
        expected_ids = {p.id for p in points}
        try:
            with _entry_write_guard():
                # updated_at frisch unter dem Guard nachlesen: hat ein paralleler /store oder PUT /entry den
                # Eintrag seit dem Lesen oben ersetzt (updated_at neu), ist der oben eingebettete full_text
                # STALE -> nicht ueberschreiben (Lost-Update), sondern _WriteConflict -> neu lesen+embedden.
                fresh = _scroll(doc_filter, limit=1, with_payload=["updated_at"])
                if not fresh:
                    # Existenz-Neupruefung unter dem Guard (Loop-3-Fix): der Eintrag wurde zwischen dem Lesen
                    # oben und hier nebenlaeufig geloescht -> NICHT per deterministischem Upsert wiederauferstehen
                    # lassen (sonst wird ein User-Delete still rueckgaengig gemacht).
                    raise HTTPException(status_code=409, detail="Eintrag wurde nebenlaeufig geloescht")
                if (fresh[0].payload or {}).get("updated_at") != base_updated_at:
                    raise _WriteConflict()
                alt = _stand_von(pl)
                with _aufzeichnen(alt, {**alt, "kategorien": new_cats}, req.user_id):
                    old_ids = [p.id for p in _scroll(doc_filter, with_payload=False)]
                    _upsert_batched(points, wait=True)   # deterministische IDs ueberschreiben gemeinsame Chunks
                    stale_ids = [i for i in old_ids if i not in expected_ids]
                    if stale_ids:   # Rest-Chunks eines frueher laengeren Textes erst NACH dem Upsert entfernen
                        qc.delete(collection_name=COLLECTION, points_selector=stale_ids, wait=True)
                        _bm25_invalidate()   # Rest-Chunk-Loeschung ist der letzte Schreibvorgang -> Index frisch
        except _WriteConflict:
            continue   # Eintrag wurde parallel ersetzt -> frisch neu lesen + neu embedden + neu versuchen
        break
    else:
        raise HTTPException(status_code=409, detail="Eintrag wurde parallel geaendert; bitte erneut versuchen")
    after = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=req.doc_id))]), limit=1)
    applied = bool(after) and (after[0].payload.get("category") or "").strip() == new_cat
    probe(applied, "Kategorie-Verschiebung nicht angekommen", doc_id=req.doc_id, want=new_cat)
    checkpoint("set_entry_category", "Kategorie EINES Eintrags geaendert (frisch eingebettet mit neuem Kategorie-Praefix + parent)",
               ok=applied, doc_id=req.doc_id, old=old_cat or None, new=new_cat or None,
               parent=new_parent or None, chunks=len(chunks), ms=int((time.time() - t0) * 1000))
    return {"ok": True, "doc_id": req.doc_id, "old": old_cat or None, "new": new_cat or None}


@app.get("/entry/categories", dependencies=[Depends(require_auth)])
def get_entry_categories(doc_id: str, user_id: str = "frank") -> dict:
    """Liest die Kategorie-Liste eines Eintrags gezielt per doc_id, ohne Volltext oder Bestandsscan."""
    t0 = time.perf_counter()
    _require_store()
    doc_id = (doc_id or "").strip()
    if not doc_id:
        raise HTTPException(status_code=400, detail="doc_id erforderlich")
    pts = _scroll(Filter(must=[
        FieldCondition(key="doc_id", match=MatchValue(value=doc_id)),
        FieldCondition(key="user_id", match=MatchValue(value=user_id)),
    ]), limit=1, with_payload=["doc_id", "category", "categories", "parent", "parents"])
    if not pts:
        raise HTTPException(status_code=404, detail="Eintrag nicht gefunden")
    cats = cats_from_payload(pts[0].payload or {})
    parents = category_parents(cats)
    checkpoint("get_entry_categories", "Kategorie-Liste gezielt per doc_id gelesen (ohne Volltext/Bestandsscan)",
               ok=True, doc_id=doc_id, categories=len(cats), ms=int((time.perf_counter() - t0) * 1000))
    return {"ok": True, "doc_id": doc_id, "category": cats[0] if cats else None,
            "categories": cats, "parent": parents[0] if parents else None, "parents": parents}


class _CategoryConflict(Exception):
    """Interner Optimistic-Concurrency-Marker: der frisch unter dem Guard nachgelesene Kategorie-Stand
    weicht vom erwarteten ab (paralleler Schreiber). Loest in add_entry_category einen Neuversuch aus."""


class _WriteConflict(Exception):
    """Interner Optimistic-Concurrency-Marker (analog _CategoryConflict): das frisch unter dem Guard
    nachgelesene updated_at weicht vom base_updated_at ab, das beim Lesen des Eintrags (AUSSERHALB des
    Guards, Basis fuer den ausserhalb eingebetteten Inhalt) galt — ein paralleler /store oder PUT /entry
    hat den Eintrag zwischenzeitlich VOLLSTAENDIG ersetzt. Der ausserhalb gelesene/embeddete Stand (z.B.
    erhaltener full_text/Titel/erhaltene Kategorien) ist damit STALE -> statt zu ueberschreiben wird
    frisch neu gelesen + neu embedded + neu versucht (Lost-Update-Schutz ohne den Guard fuer das
    minutenlange Embedding zu halten). Wie _CategoryConflict NUR intern und immer vom Aufrufer gefangen
    (Retry-Schleife) -> nie ein ungefangener 500 (Loop-3-Lehre)."""


def _set_entry_categories_impl(doc_id: str, user_id: str, categories: list[str],
                               require_current_keys: "set[str] | None" = None,
                               expected_updated_at: "str | None" = None) -> dict:
    """Interne Implementierung des Kategorie-Listen-Setzens. WICHTIG: KEINE FastAPI-Signatur —
    require_current_keys ist damit ECHT intern und NICHT als (versteckter) Query-Parameter extern
    bindbar (Loop-3-Fix: sonst konnte ein externer Aufrufer ?require_current_keys=… senden und
    _CategoryConflict -> HTTP 500 ausloesen). Embedding laeuft VOR dem Guard (Datenverlust-/Lock-Schutz).
    require_current_keys (nur add_entry_category): optimistischer Nebenlaeufigkeits-Check unter dem Guard.
    expected_updated_at (1.38.0, beide Wrapper): updated_at-Versionstoken des Aufrufer-Reads; weicht das
    frisch unter dem Guard nachgelesene updated_at ab -> _WriteConflict (der ausserhalb erhaltene full_text/
    Titel ist stale). Default None -> KEIN Check -> _WriteConflict wird nie ungefangen (Loop-3-Lehre)."""
    _require_store()
    pts = _scroll(Filter(must=[
        FieldCondition(key="doc_id", match=MatchValue(value=doc_id)),
        FieldCondition(key="user_id", match=MatchValue(value=user_id)),
    ]), limit=1)   # nur 1 Chunk: full_text/Metadaten sind 1:1 in jedem Chunk -> OOM-Schutz bei grossen Docs (Frank 2026-06-26)
    if not pts:
        raise HTTPException(status_code=404, detail="Eintrag nicht gefunden")
    cats = norm_cats(categories, None)
    if not cats:
        raise HTTPException(status_code=400, detail="Mindestens eine gueltige Kategorie noetig")
    parents = category_parents(cats)
    pl = pts[0].payload
    title = (pl.get("title") or "").strip()
    full_text = pl.get("full_text", "")
    created_at = pl.get("created_at", iso_now())
    source = (pl.get("source") or "manual").strip().lower() or "manual"
    layer = payload_layer(pl)   # Ebene beim Rebuild erhalten (Feld-Drift-Schutz, qdrant.md §9)
    validity = {**_erhalten(pl), "inhalt_am": inhalt_am(pl)}   # andere Kategorien machen den Inhalt nicht neuer
    now = iso_now()

    chunks = chunk_text(full_text)
    _guard_embed_budget(len(chunks))
    t0 = time.time()
    # Embedding VOR Guard und VOR jeder Loeschung (Datenverlust-Schutz + fastapi §2)
    vecs = embed_many([embed_input(title, cats, ch) for ch in chunks], "RETRIEVAL_DOCUMENT")  # gebuendelt statt seriell
    points = []
    for i, (ch, vec) in enumerate(zip(chunks, vecs)):
        points.append(PointStruct(id=point_id(doc_id, i), vector=vec, payload={
            "doc_id": doc_id, "user_id": user_id, "title": title,
            "category": cats[0], "categories": cats,
            "parent": (parents[0] if parents else ""), "parents": parents,
            "chunk_index": i, "chunk_count": len(chunks), "chunk_text": ch,
            "full_text": full_text, "created_at": created_at, "updated_at": now, "source": source, "layer": layer, **validity,
        }))
    doc_filter = Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))])
    expected_ids = {p.id for p in points}
    with _entry_write_guard():
        # Existenz-Neupruefung unter dem Guard (Loop-3-Fix): ein nebenlaeufiger DELETE zwischen dem
        # obigen Lesen und hier darf den Eintrag NICHT wiederauferstehen lassen (der Upsert mit
        # deterministischen IDs wuerde ihn sonst neu anlegen -> User-Delete still rueckgaengig).
        fresh = _scroll(doc_filter, limit=1, with_payload=["doc_id", "category", "categories", "updated_at"])
        if not fresh:
            if require_current_keys is not None:
                raise _CategoryConflict()   # Retry laeuft -> naechster Read findet nichts -> 404
            raise HTTPException(status_code=409, detail="Eintrag wurde nebenlaeufig geloescht")
        if expected_updated_at is not None and (fresh[0].payload or {}).get("updated_at") != expected_updated_at:
            # Optimistische Nebenlaeufigkeit (1.38.0): der Eintrag wurde seit dem Aufrufer-Read (Basis fuer den
            # ausserhalb eingebetteten full_text/Titel) parallel VOLLSTAENDIG ersetzt -> stale -> _WriteConflict.
            # Der Wrapper (set_entry_categories/add_entry_category) liest frisch neu + embedded neu + versucht neu.
            raise _WriteConflict()
        if require_current_keys is not None:
            # Optimistische Nebenlaeufigkeit (add_entry_category ruft OHNE globalen Lock auf, damit das
            # Embedding oben IMMER ausserhalb des Locks bleibt): den AKTUELLEN Kategorie-Stand frisch unter
            # dem Guard nachlesen; hat ein paralleler Schreiber ihn geaendert, hier abbrechen statt zu
            # ueberschreiben — so bleibt Read-Modify-Write atomar (kein verlorenes Hinzufuegen wie 1.32.1).
            fresh_keys = {category_key(c) for c in cats_from_payload(fresh[0].payload or {})}
            if fresh_keys != require_current_keys:
                raise _CategoryConflict()
        alt = _stand_von(pl)
        with _aufzeichnen(alt, {**alt, "kategorien": cats}, user_id):
            old_ids = [p.id for p in _scroll(doc_filter, with_payload=False)]
            _upsert_batched(points, wait=True)   # deterministische IDs ueberschreiben gemeinsame Chunks
            stale_ids = [i for i in old_ids if i not in expected_ids]
            if stale_ids:   # Rest-Chunks eines frueher laengeren Textes erst NACH dem Upsert entfernen
                qc.delete(collection_name=COLLECTION, points_selector=stale_ids, wait=True)
                _bm25_invalidate()   # Rest-Chunk-Loeschung ist der letzte Schreibvorgang -> Index frisch
    after = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1)
    applied = bool(after) and set(cats_from_payload(after[0].payload)) == set(cats)
    probe(applied, "Kategorie-Liste nicht angekommen", doc_id=doc_id, want=cats)
    checkpoint("set_entry_categories", "Kategorie-LISTE eines Eintrags gesetzt (Multi-Category, frisch eingebettet)",
               ok=applied, doc_id=doc_id, categories=cats, parents=parents, chunks=len(chunks),
               ms=int((time.time() - t0) * 1000))
    return {"ok": True, "doc_id": doc_id, "categories": cats, "parents": parents}


@app.post("/entry/categories", dependencies=[Depends(require_auth)])
def set_entry_categories(req: EntryCategoriesReq) -> dict:
    """Setzt die VOLLSTAENDIGE Kategorie-Liste EINES Eintrags (Multi-Category, hinter dem Drawer-Plus).
    Da die Kategorien das EMBEDDING mitpraegen, wird FRISCH neu eingebettet (full_text/Titel/created_at
    bleiben 1:1). Sync def -> Threadpool (fastapi §1). KEIN Delete-before-Embed: Embedding laeuft VOR
    jeder Loeschung. Duenner HTTP-Wrapper um _set_entry_categories_impl (require_current_keys ist echt intern).
    Optimistische Nebenlaeufigkeit (1.38.0): base_updated_at je Versuch frisch lesen; ersetzt ein paralleler
    /store/PUT den erhaltenen full_text waehrend des Embeddings -> _WriteConflict -> begrenzter Retry."""
    _require_store()
    doc_filter = Filter(must=[
        FieldCondition(key="doc_id", match=MatchValue(value=req.doc_id)),
        FieldCondition(key="user_id", match=MatchValue(value=req.user_id)),
    ])
    for _attempt in range(4):
        base = _scroll(doc_filter, limit=1, with_payload=["updated_at"])
        if not base:
            raise HTTPException(status_code=404, detail="Eintrag nicht gefunden")
        try:
            return _set_entry_categories_impl(req.doc_id, req.user_id, req.categories,
                                              require_current_keys=None if req.erwartet is None else {category_key(c) for c in _dedup(req.erwartet)},
                                              expected_updated_at=(base[0].payload or {}).get("updated_at"))
        except _CategoryConflict:
            raise HTTPException(status_code=409, detail="Die Kategorien wurden inzwischen geaendert") from None
        except _WriteConflict:
            continue   # Inhalt wurde parallel ersetzt -> frisch neu lesen + neu embedden + neu versuchen
    raise HTTPException(status_code=409, detail="Eintrag wurde parallel geaendert; bitte erneut versuchen")


@app.post("/entry/categories/add", dependencies=[Depends(require_auth)])
def add_entry_category(req: AddEntryCategoryReq) -> dict:
    """Ergaenzt genau eine Kategorie; parallele Additionen koennen sich nicht ueberschreiben.
    KEIN globaler @serialized_entry_write mehr (1.36.0): sonst liefe das (bei grossen Docs minutenlange)
    Embedding von set_entry_categories INNERHALB des globalen Schreib-Locks — ein paralleler /store-Mirror
    lief dadurch nach 15s in 503. Stattdessen optimistische Nebenlaeufigkeit: das Embedding bleibt IMMER
    ausserhalb des Locks, die Read-Modify-Write-Atomarität sichern require_current_keys + Retry-Schleife
    + updated_at-Versionscheck (1.38.0: schuetzt zusaetzlich den erhaltenen full_text/Titel vor stalem
    Ueberschreiben durch einen parallelen /store/PUT waehrend des Embeddings)."""
    _require_store()
    proposed = canonical_category(req.category)
    if not proposed:
        raise HTTPException(status_code=400, detail="Kategorie erforderlich")
    for _ in range(4):   # Retry: ein paralleler Schreiber kann den Stand zwischen Lesen und Upsert aendern
        pts = _scroll(Filter(must=[
            FieldCondition(key="doc_id", match=MatchValue(value=req.doc_id)),
            FieldCondition(key="user_id", match=MatchValue(value=req.user_id)),
        ]), limit=1, with_payload=["doc_id", "category", "categories", "updated_at"])
        if not pts:
            raise HTTPException(status_code=404, detail="Eintrag nicht gefunden")
        base_updated_at = (pts[0].payload or {}).get("updated_at")   # Versionstoken des erhaltenen full_text/Titel
        current = cats_from_payload(pts[0].payload or {})
        if any(category_key(proposed) == category_key(value) for value in current):
            return {"ok": True, "doc_id": req.doc_id, "categories": current, "added": False}
        if len(current) >= 12:
            raise HTTPException(status_code=400, detail="Ein Eintrag kann hoechstens 12 Kategorien haben")
        try:
            result = _set_entry_categories_impl(
                req.doc_id, req.user_id, current + [proposed],
                require_current_keys={category_key(c) for c in current},
                expected_updated_at=base_updated_at,
            )
        except (_CategoryConflict, _WriteConflict):
            continue   # Kategorie-Stand ODER erhaltener Inhalt hat sich parallel geaendert -> frisch neu versuchen
        result["added"] = True
        return result
    raise HTTPException(status_code=503, detail="Kategorie konnte wegen paralleler Aenderungen nicht hinzugefuegt werden; bitte erneut versuchen")


@app.post("/purge", dependencies=[Depends(require_auth)])
@serialized_entry_write
def purge_user(req: PurgeReq) -> dict:
    """HARTES Loeschen ALLER Eintraege eines TEST-Nutzers (qc.delete, KEIN Papierkorb) — fuer die
    Eval-Aufraeumung. SCHUTZ: nur user_ids die mit 'eval' beginnen; 'frank' und alles andere ist
    gesperrt (verhindert versehentliches Loeschen des echten Gehirns)."""
    _require_store()
    uid = req.user_id.strip()
    if not uid.startswith("eval") or uid == "frank":
        raise HTTPException(status_code=403, detail="purge ist NUR fuer eval-Test-Nutzer erlaubt (Schutz des echten Gehirns)")
    flt = Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=uid))])
    # Nur doc_id laden (Performance 2026-07-02): die Volltexte wurden hier nur fuer die Zaehlung geladen.
    pts = _scroll(flt, with_payload=["doc_id"])
    docs = {p.payload.get("doc_id") for p in pts}
    if pts:
        qc.delete(collection_name=COLLECTION, points_selector=flt, wait=True)
        _bm25_invalidate()   # Hybrid-Index frisch (purge laeuft an _delete_doc vorbei)
    # Level-2 (1.21.1): auch die ENTITAETEN des Test-Nutzers loeschen — der Eval legt jetzt
    # Test-Entitaeten an; ohne diese Zeile blieben sie nach jedem Lauf im Register liegen.
    ents = 0
    try:
        ent_pts = _scroll_col(ENTITY_COLLECTION, flt, with_payload=False)
        ents = len(ent_pts)
        if ent_pts:
            qc.delete(collection_name=ENTITY_COLLECTION, points_selector=flt, wait=True)
    except Exception:  # noqa: BLE001 — Entity-Aufraeumung darf den purge nie kippen
        _log(logging.WARNING, "purge: Entity-Aufraeumung fehlgeschlagen", exc_info=True)
    checkpoint("purge", "Test-Nutzer HART geloescht (kein Papierkorb, inkl. Entitaeten)", ok=True,
               user_id=uid, points=len(pts), entries=len(docs), entities=ents)
    _log(logging.INFO, "Eval-Test-Nutzer gepurged", user_id=uid, points=len(pts), entries=len(docs), entities=ents)
    return {"ok": True, "user_id": uid, "points": len(pts), "entries": len(docs), "entities": ents}


@app.get("/by-date", dependencies=[Depends(require_auth)])
def by_date(date: str, user_id: str = "frank") -> dict:
    """Alle Eintraege, die an einem bestimmten LOKALEN Tag (SB_TZ, Default Europe/Berlin)
    angelegt (neu=true) oder zuletzt inhaltlich geaendert wurden (Datum YYYY-MM-DD). Auf Dokument-Ebene dedupliziert. created_at ist UTC —
    die Tagesgrenzen werden umgerechnet, sonst landet alles zwischen 00:00 und 02:00 Lokalzeit
    am Vortag."""
    _require_store()
    date = (date or "").strip()
    gte, lte = local_day_bounds(date, date)
    if gte is None or lte is None:
        # Ungueltiges Format ODER kalendarisch unmoegliches Datum (z.B. 2026-02-30): sofort leer,
        # statt frueher einen Voll-Scan ALLER Chunk-0-Punkte mit full_text in den RAM zu ziehen
        # (bzw. bei None-Grenzen faelschlich ALLE Eintraege zurueckzugeben).
        checkpoint("by_date", "Abruf nach Speicherdatum (ungueltiges Datum)", ok=True, date=date, hits=0)
        return {"ok": True, "date": date, "count": 0, "items": []}
    # OOM-Schutz (gleiche Fehlerklasse wie 1.13.x/1.14, qdrant §8): NUR Chunk 0 je Dokument laden
    # (full_text ist 1:1 in JEDEM Chunk) und — wenn der Client DatetimeRange kann — den Tag schon
    # SERVERSEITIG eingrenzen, statt ALLE Chunks ALLER Dokumente mit Volltext in den RAM zu ziehen.
    # Der Python-Bereichs-Check unten bleibt als Fallback/zweite Sicherung (identisches Ergebnis).
    must = [FieldCondition(key="user_id", match=MatchValue(value=user_id)),
            FieldCondition(key="chunk_index", match=MatchValue(value=0))]
    if HAS_DATETIME_RANGE:
        must.append(Filter(should=[FieldCondition(key=k, range=DatetimeRange(gte=gte, lte=lte)) for k in ("created_at", "inhalt_am")]))
    points = _scroll(Filter(must=must))
    seen: dict[str, dict] = {}
    for p in points:
        created = p.payload.get("created_at", "") or ""   # or "": Key koennte explizit None sein
        if not any(_created_in_bounds(z, gte, lte) for z in (created, inhalt_am(p.payload))):
            continue
        did = p.payload.get("doc_id")
        if did not in seen:
            seen[did] = {"doc_id": did, "title": p.payload.get("title") or None,
                         "category": canonical_category(p.payload.get("category")) or None,
                         "created_at": created, "updated_at": p.payload.get("updated_at"), "inhalt_am": inhalt_am(p.payload),
                         "neu": _created_in_bounds(created, gte, lte), "text": p.payload.get("full_text", "")}
    items = list(seen.values())
    checkpoint("by_date", "Abruf nach Speicherdatum", ok=True, date=date, hits=len(items))
    return {"ok": True, "date": date, "count": len(items), "items": items}


def _date_bounds(req: SearchReq) -> tuple[str | None, str | None]:
    """Leitet (gte, lte) als UTC-Instants der LOKALEN Tagesgrenzen (SB_TZ) aus date / date_from /
    date_to ab (oder None, None). 'date' (einzelner Tag) hat Vorrang; sonst date_from..date_to."""
    if req.date and req.date.strip():
        d = req.date.strip()
        return local_day_bounds(d, d)
    day_from = req.date_from.strip() if req.date_from and req.date_from.strip() else None
    day_to = req.date_to.strip() if req.date_to and req.date_to.strip() else None
    return local_day_bounds(day_from, day_to)


@app.post("/search", dependencies=[Depends(require_auth)])
def search(req: SearchReq) -> dict:
    """Semantische Suche -> Top-N (auf Dokument-Ebene dedupliziert), je voller 1:1-Text + Treffer-Abschnitt.
    Optional erst per Payload-Filter eingrenzen (Kategorie / Speicherdatum), DANN semantisch darin suchen
    (Franks "war ich letzten Monat angeln"): der Filter schraenkt den Suchraum ein, BEVOR der Vektor-
    Vergleich laeuft — nicht hinterher. Ohne Filter exakt wie bisher."""
    _require_store()
    _guard_embed_budget(1)
    t0 = time.time()
    qvec = embed(req.query, "RETRIEVAL_QUERY")

    # Payload-Filter aufbauen (immer user_id; optional Kategorie + Datum)
    must = [FieldCondition(key="user_id", match=MatchValue(value=req.user_id))]
    if req.category and req.category.strip():
        _c = canonical_category(req.category)   # Multi-Category: neues Array 'categories' ODER altes 'category'
        must.append(_category_match_filter(_c))
    elif req.parent and req.parent.strip():   # 'alles unter Haupt' (nur wenn keine exakte Kategorie gesetzt)
        # Kanonisierung + Aliase wie /by-parent und der BM25-Pfad derselben Suche — vorher matchte
        # der dense-Pfad den ROHEN String und fand z.B. parent='gespraeche' vs. 'Gespräche' nicht.
        must.append(_parent_match_filter(canonical_category(req.parent)))
    gte, lte = _date_bounds(req)
    # Datumsfeld GESETZT, aber _date_bounds konnte KEINE Grenze ableiten (ungueltiges/kalendarisch
    # unmoegliches Datum wie 2026-02-30): NICHT ungefiltert suchen und das Ergebnis dann faelschlich als
    # datumsgefiltert ausgeben (der Agent praesentierte sonst Treffer beliebiger Tage als 'von diesem Tag').
    # Konsistent zu /by-date sofort leer zurueckgeben. Teil-Gueltigkeit (z.B. date_from gueltig + date_to
    # ungueltig) ergibt weiterhin >=1 Grenze (local_day_bounds setzt jede Seite unabhaengig) -> NICHT betroffen.
    if gte is None and lte is None and any((getattr(req, _f) or "").strip() for _f in ("date", "date_from", "date_to")):
        applied = {"category": req.category or None, "parent": req.parent or None, "date": req.date or None,
                   "date_from": req.date_from or None, "date_to": req.date_to or None}
        checkpoint("search", "Datumsfilter gesetzt, aber ungueltiges/kalendarisch unmoegliches Datum -> leer (wie /by-date)",
                   ok=True, query_len=len(req.query), hits=0, filters=applied, ms=int((time.time() - t0) * 1000))
        return {"ok": True, "count": 0, "items": [], "filters": applied, "retrieval": "none"}
    py_date_filter = False  # Fallback, falls DatetimeRange in der Client-Version fehlt (Funktionserhalt)
    if gte or lte:
        if HAS_DATETIME_RANGE:
            # „Was war im Dezember?“ meint auch, was im Dezember dazukam: angelegt ODER zuletzt inhaltlich geändert.
            must.append(Filter(should=[FieldCondition(key=k, range=DatetimeRange(gte=gte, lte=lte)) for k in ("created_at", "inhalt_am")]))
        else:
            py_date_filter = True

    effective_limit = req.limit
    search_point_limit = 0
    if effective_limit <= 0:
        if py_date_filter:
            # Fallback-Pfad (alte qdrant-client-Version ohne DatetimeRange): Datums-Nachfilter muss in
            # Python laufen -> hier weiterhin alle Punkte scannen (identisches Ergebnis wie bisher).
            count_pts = _scroll(Filter(must=must), with_payload=["doc_id", "created_at"])
            count_pts = [p for p in count_pts
                         if _created_in_bounds(p.payload.get("created_at") or "", gte, lte)]
            effective_limit = max(1, len({p.payload.get("doc_id") for p in count_pts if p.payload.get("doc_id")}))
            search_point_limit = max(1, len(count_pts))
        else:
            # qdrant.md §10: distinkte doc_ids NUR ueber chunk_index=0 zaehlen (identisches Ergebnis,
            # ~5x weniger Scan); die Gesamt-PUNKT-Zahl liefert qc.count serverseitig ohne Payload-Transfer.
            first_chunks = _scroll(Filter(must=must + [FieldCondition(key="chunk_index", match=MatchValue(value=0))]),
                                   with_payload=["doc_id"])
            effective_limit = max(1, len({p.payload.get("doc_id") for p in first_chunks if p.payload.get("doc_id")}))
            search_point_limit = max(1, int(qc.count(collection_name=COLLECTION, count_filter=Filter(must=must), exact=True).count))

    # Bei Python-Datums-Nachfilter mehr Kandidaten holen, damit datumspassende Treffer nicht durchrutschen.
    overfetch = search_point_limit or (effective_limit * (SEARCH_DATE_OVERFETCH_FACTOR if py_date_filter else SEARCH_OVERFETCH_FACTOR))
    raw = qc.query_points(
        collection_name=COLLECTION, query=qvec,
        query_filter=Filter(must=must),
        limit=overfetch,
        with_payload=["doc_id", "title", "category", "categories", "created_at", "updated_at", "inhalt_am", "chunk_text",
                      "access_count", "valid_from", "valid_until"],
    ).points

    best: dict[str, dict] = {}
    for h in raw:
        if py_date_filter:
            # Voller ISO-Vergleich (lexikalisch = chronologisch): die Grenzen sind UTC-Instants
            # der lokalen Tagesgrenzen, ein reiner [:10]-Datumsvergleich waere wieder UTC-tagesscharf.
            if not _created_in_bounds(h.payload.get("created_at") or "", gte, lte):
                continue
        did = h.payload.get("doc_id")
        if did not in best or h.score > best[did]["score"]:
            best[did] = {"doc_id": did, "title": h.payload.get("title") or None,
                         "category": h.payload.get("category") or None,
                         "categories": cats_from_payload(h.payload),
                         "score": float(h.score), "match": h.payload.get("chunk_text", ""),
                         "created_at": h.payload.get("created_at"),
                         "updated_at": h.payload.get("updated_at"), "inhalt_am": inhalt_am(h.payload),
                         "text": "",
                         "access_count": int(h.payload.get("access_count") or 0),
                         "valid_from": h.payload.get("valid_from") or None,
                         "valid_until": h.payload.get("valid_until") or None,
                         "dense_score": float(h.score), "matched_by": ["dense"], "bm25_rank": None}

    # Recall-Verstaerkung (Level-2 #7): sanfter multiplikativer Boost fuer oft abgerufene Eintraege.
    # NUR positiv (max +RECALL_BOOST_PROMILLE/1000 bei >=20 Abrufen, log-frei gedeckelt), KEIN
    # Alters-Malus: access_count=0 -> Faktor exakt 1.0 -> Ranking identisch wie ohne Feature
    # (Funktionserhalt/Regressionsschutz). 0 Promille = komplett aus. NIE wird gefiltert.
    def _recall_boost_factor(item: "dict | None") -> float:
        if not RECALL_BOOST_PROMILLE or not item:
            return 1.0
        ac = int(item.get("access_count") or 0)
        if ac <= 0:
            return 1.0
        return 1.0 + (RECALL_BOOST_PROMILLE / 1000.0) * min(ac, 20) / 20.0

    for it in best.values():
        it["score"] = it["score"] * _recall_boost_factor(it)
    dense_ranked = sorted(best.values(), key=lambda x: x["score"], reverse=True)

    # --- HYBRID (Level-2 Nr. 34): BM25-Stichwortsuche + RRF-Fusion mit der Vektorsuche ---------
    # Die Vektorsuche findet BEDEUTUNG, BM25 findet EXAKTE WOERTER (Geraetenamen, Praeparate,
    # Projektnamen, Zahlen). RRF fusioniert beide Ranglisten rein rang-basiert. Der BM25-Pfad
    # respektiert DENSELBEN Scope (Kategorie/Parent/Datum) via Praedikat ueber die Chunk-Metadaten.
    bm25_used = False
    if HYBRID_ENABLED:
        try:
            _cat = canonical_category(req.category) if req.category and req.category.strip() else ""
            _par = canonical_category(req.parent) if req.parent and req.parent.strip() else ""
            _cat_keys = {category_key(a) for a in category_aliases(_cat)} if _cat else set()
            _par_keys = {category_key(a) for a in category_aliases(_par)} if _par else set()

            def _allow(c: dict) -> bool:
                c_cat_keys = {category_key(x) for x in (c.get("categories") or [])}
                if c.get("category"):
                    c_cat_keys.add(category_key(c.get("category")))
                if _cat and not (_cat_keys & c_cat_keys):
                    return False
                c_par_keys = {category_key(x) for x in (c.get("parents") or [])}
                if c.get("parent"):
                    c_par_keys.add(category_key(c.get("parent")))
                if not _cat and _par and not (_par_keys & c_par_keys):
                    return False
                if (gte or lte) and not any(_created_in_bounds(z or "", gte, lte) for z in (c.get("created_at"), c.get("inhalt_am"))):
                    return False
                return True

            bm_hits = _bm25_index(req.user_id).search(req.query, limit=max(effective_limit * BM25_CANDIDATE_FACTOR, BM25_MIN_CANDIDATES), allow=_allow)
            bm25_used = True
            bm_ranked_ids = [c.get("doc_id") for c, _s in bm_hits]
            fused = _rrf_fuse([[d["doc_id"] for d in dense_ranked], bm_ranked_ids])
            # Recall-Verstaerkung auch auf den fusionierten Score (BM25-only-Kandidaten ohne
            # geladenen access_count behalten Faktor 1.0 — kein Malus, nur Bonus).
            if RECALL_BOOST_PROMILLE:
                for _did in list(fused.keys()):
                    fused[_did] *= _recall_boost_factor(best.get(_did))
            # BM25-only-Treffer brauchen ein Item-Geruest; full_text wird NUR fuer die finalen
            # Top-N nachgeladen (limit=1 je doc — full_text 1:1 in jedem Chunk, OOM-sicher).
            bm_meta = {c.get("doc_id"): (c, rank) for rank, (c, _s) in enumerate(bm_hits, start=1)}
            order = sorted(fused.items(), key=lambda kv: kv[1], reverse=True)[:effective_limit]
            items = []
            for did, _f in order:
                it = best.get(did)
                if it is None:
                    c, rank = bm_meta[did]
                    pts = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=did))]), limit=1)
                    full = pts[0].payload.get("full_text", "") if pts else ""
                    it = {"doc_id": did, "title": c.get("title") or None,
                          "category": c.get("category") or None,
                          "categories": [x for x in (c.get("categories") or []) if isinstance(x, str)],
                          "score": 0.0, "dense_score": None, "match": c.get("text") or "",
                          "created_at": c.get("created_at") or None, "updated_at": c.get("updated_at"), "inhalt_am": c.get("inhalt_am"),
                          "text": full, "matched_by": ["bm25"], "bm25_rank": rank}
                elif did in bm_meta:
                    it["matched_by"] = ["dense", "bm25"]
                    it["bm25_rank"] = bm_meta[did][1]
                items.append(it)
        except Exception:  # noqa: BLE001 — Hybrid darf die Suche NIE brechen: sauber auf dense zurueckfallen
            _log(logging.ERROR, "Hybrid/BM25-Pfad fehlgeschlagen — Fallback auf reine Vektorsuche", exc_info=True)
            items = dense_ranked[:effective_limit]
    else:
        items = dense_ranked[:effective_limit]

    for it in items:
        if not it.get("text") and it.get("doc_id"):
            pts = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=it["doc_id"]))]), limit=1)
            if pts:
                it["text"] = pts[0].payload.get("full_text", "")

    for it in items:
        it.update(_zeitfelder({**it, "doc_id": it["doc_id"]}))

    applied = {"category": req.category or None, "parent": req.parent or None, "date": req.date or None,
               "date_from": req.date_from or None, "date_to": req.date_to or None}
    has_filter = any(applied.values())
    checkpoint("search", "Hybrid: Payload-Scope -> Vektorsuche + BM25 -> RRF-Fusion",
               ok=isinstance(items, list), query_len=len(req.query), hits=len(items),
               filters=applied if has_filter else None, hybrid=bm25_used,
               requested_limit=req.limit, effective_limit=effective_limit, search_point_limit=search_point_limit or overfetch,
               dense_factor=SEARCH_OVERFETCH_FACTOR, bm25_factor=BM25_CANDIDATE_FACTOR,
               native_date=bool((gte or lte) and not py_date_filter), ms=int((time.time() - t0) * 1000))
    return {"ok": True, "count": len(items), "items": items, "filters": applied if has_filter else None,
            "retrieval": "hybrid" if bm25_used else "dense"}


@app.get("/list", dependencies=[Depends(require_auth)])
def list_docs(user_id: str = "frank", limit: int = 500) -> dict:
    """Listet die gespeicherten Eintraege (Titel/Kategorie) — ohne die Volltexte (kompakt)."""
    _require_store()
    # OOM-SCHUTZ (Frank-Bug 2026-06-26): NUR Metadaten laden, KEIN full_text. /list wird von
    # /api/overview ALLE 20s gepollt; full_text haengt 1:1 in JEDEM Chunk -> with_payload=True zog
    # bei 60-70 grossen Almanachen ALLE Volltexte gleichzeitig in den RAM (>2 GB) -> Container-OOM
    # -> Neustart-Loop. 'chars' (Volltext-Laenge) war im Frontend ungenutzt -> entfaellt (0).
    # fastapi §8/§9 (nicht alles gleichzeitig in den RAM laden).
    # Performance (2026-07-02): NUR Chunk 0 je Dokument — Metadaten sind in jedem Chunk identisch,
    # Ergebnis (doc_id-dedupliziert) exakt gleich, Scan ~5x kleiner.
    points = _scroll(Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=user_id)),
                                  FieldCondition(key="chunk_index", match=MatchValue(value=0))]),
                     with_payload=["doc_id", "title", "category", "created_at", "updated_at", "inhalt_am", "text_len"])
    seen: dict[str, dict] = {}
    for p in points:
        did = p.payload.get("doc_id")
        if did not in seen:
            seen[did] = {"doc_id": did, "title": p.payload.get("title") or None,
                         "category": p.payload.get("category") or None,
                         "chars": int(p.payload.get("text_len") or 0),   # Dokumentgroesse aus kleinem Feld (KEIN full_text-Laden -> kein OOM)
                         "created_at": p.payload.get("created_at"), "inhalt_am": inhalt_am(p.payload),
                         "updated_at": p.payload.get("updated_at")}
    items = _sort_recent(seen.values())[:limit]   # Neueste zuerst (nach Aktualitaet)
    # Ladefenster-Schutz (Frank-Bug 2026-06-26): nach Container-Neustart laedt Qdrant die Collection ->
    # _scroll liefert dann UNVOLLSTAENDIG (zeigte 175 statt 264) OHNE Exception. 'ready' (Status
    # green/yellow) sagt Clients/MCP, ob die Liste vollstaendig ist (qdrant.md §2c). Default True:
    # wenn _scroll oben durchlief, sind Daten abfragbar -> ein Status-Abfrage-Hickup loest keinen
    # Fehlalarm aus. Rein additiv -> bestehende Felder unveraendert.
    ready = True
    try:
        ready = getattr(qc.get_collection(COLLECTION).status, "value", "").lower() in ("green", "yellow")
    except Exception:  # noqa: BLE001 — Status-Abfrage darf /list nie crashen
        pass
    return {"ok": True, "ready": ready, "count": len(seen), "items": items}


@app.delete("/by-title", dependencies=[Depends(require_auth)])
@serialized_entry_write
def forget(title: str, user_id: str = "frank") -> dict:
    """Verschiebt den Eintrag mit diesem Titel in den Papierkorb."""
    _require_store()
    # Toleranter Resolver: gleicher '[Kategorie]'/'— N Zeichen'/'92.'-Schutz wie bei /by-title, damit
    # 'forget' nicht still ins Leere laeuft, wenn das LLM den Titel aus der Liste verschmutzt hat.
    resolved = resolve_title(user_id, title)
    if not resolved:
        return {"ok": True, "deleted": False, "title": title}
    real_title, doc_id = resolved
    da = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1, with_payload=["category", "categories"])
    if da:
        _spiegel_merke(real_title, cats_from_payload(da[0].payload or {}))
    # Bis 1.42 löschte dieser Weg (Claude Code, Entropie Reductor) hart, am Papierkorb vorbei. Testnutzer räumen weiter ohne Spuren auf.
    if user_id.startswith("eval"):
        _delete_doc(doc_id)
    else:
        _in_den_papierkorb(doc_id, user_id)
    checkpoint("forget", "Eintrag per Titel in den Papierkorb", ok=True, title=real_title, angefragt=title)
    return {"ok": True, "deleted": True, "title": real_title}


@app.delete("/entry", dependencies=[Depends(require_auth)])
@serialized_entry_write
def delete_entry(doc_id: str, user_id: str = "frank") -> dict:
    """Soft-Delete: verschiebt den Eintrag in den Papierkorb (trash.json — 1:1-Text + Metadaten +
    deleted_at) und entfernt ihn aus dem aktiven Gehirn (Qdrant). So bleibt er im Dashboard
    wiederherstellbar/editierbar. Sync def -> Threadpool (fastapi §1). Idempotent: nicht vorhanden
    -> deleted:false (kein 404, damit der Button nie ins Leere laeuft)."""
    _require_store()
    entry = _in_den_papierkorb(doc_id, user_id)
    if entry is None:
        return {"ok": True, "deleted": False, "doc_id": doc_id}
    checkpoint("delete_entry", "Eintrag in den Papierkorb verschoben (Soft-Delete) + aus Qdrant entfernt",
               ok=True, doc_id=doc_id, title=entry["title"] or None)
    return {"ok": True, "deleted": True, "doc_id": doc_id, "title": entry["title"] or None,
            "category": entry["category"] or None}


def _papierkorb_eintrag(pl: dict, user_id: str, lauf: str) -> dict:
    """Alles, was ein Wiederherstellen braucht: Text, alle Kategorien, Ebene, Gültigkeit und die echten Zeiten; [lauf] verbindet ihn mit seinem Zeitstrahl."""
    return {
        "doc_id": pl.get("doc_id") or "",
        "user_id": pl.get("user_id") or user_id,
        "title": (pl.get("title") or "").strip(),
        "category": (pl.get("category") or "").strip(),
        "categories": cats_from_payload(pl),
        "source": (pl.get("source") or "manual").strip().lower() or "manual",
        "layer": payload_layer(pl),
        **_erhalten(pl),
        "text": pl.get("full_text", ""),
        "created_at": pl.get("created_at") or iso_now(),
        "inhalt_am": inhalt_am(pl),
        "deleted_at": iso_now(),
        "lauf": lauf,
    }


def _in_den_papierkorb(doc_id: str, user_id: str) -> "dict | None":
    """Kern von DELETE /entry und DELETE /by-title. Der Aufrufer hält die Schreibsperre. None = gab es nicht."""
    da = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id))]), limit=1)
    if not da:
        return None
    pl = da[0].payload
    with _aufzeichnen(_stand_von(pl), None, user_id) as nr, _trash_lock:
        entry = _papierkorb_eintrag(pl, user_id, ZS.lauf(nr))
        _trash_save([t for t in _trash_load() if t.get("doc_id") != doc_id] + [entry])        # ERST sichern ...
        _delete_doc(doc_id)       # ... DANN aus dem aktiven Gehirn entfernen (kein Datenverlust)
    return entry


@app.put("/entry", dependencies=[Depends(require_auth)])
def update_entry(req: UpdateReq) -> dict:
    """Ersetzt einen bestehenden Eintrag (per doc_id) 1:1 durch neuen Text: die alten Vektoren/Chunks
    werden GELOESCHT, der neue Text frisch embedded und unter DERSELBEN doc_id gespeichert. Titel,
    Kategorie und Erstellungsdatum bleiben erhalten (nur updated_at neu). Genau Franks 'alten Vektor
    durch den neuen ersetzen — wortwoertlich der Text aus dem Feld'. Sync def -> Threadpool (fastapi §1).
    Optimistische Nebenlaeufigkeit (1.38.0): req.text ist bewusst neu; der Versionscheck schuetzt die
    ERHALTENEN Felder (Kategorien/Titel bei req.*=None, created_at) vor einem stalen Ueberschreiben durch
    einen parallelen /store/Kategorie-Wechsel waehrend des Embeddings -> bei Konflikt neu ableiten+embedden."""
    _require_store()
    # Datenintegrität: Vollständige Payload+Vektor-Snapshots erlauben Rollback auch dann, wenn ein
    # Mehrbatch-Upsert oder das Restchunk-Cleanup mittendrin scheitert. Erst wenn ALLE erwarteten
    # Chunk-IDs mit dem neuen Volltext vorhanden und alle fremden IDs entfernt sind, wird bei einer
    # Titelmigration die alte doc_id gelöscht.
    source_filter = Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=req.doc_id))])
    for _attempt in range(4):   # begrenzter Retry: paralleler Ersatz der ERHALTENEN Felder -> neu ableiten
        old = _scroll(source_filter, limit=1)
        if not old:
            raise HTTPException(status_code=404, detail="Eintrag nicht gefunden")
        pl = old[0].payload
        base_updated_at = pl.get("updated_at")   # Versionstoken der ERHALTENEN Felder (Kategorien/Titel/created_at)
        # Ein aus dem alten Text abgeleiteter Text überschreibt nie eine fremde Änderung (unter dem Guard unten noch einmal geprüft).
        if req.erwartet_stand is not None and (base_updated_at or "") != req.erwartet_stand:
            raise HTTPException(status_code=409, detail="Der Eintrag wurde inzwischen geändert")
        old_title = (pl.get("title") or "").strip()
        cats = norm_cats(req.categories, None) or cats_from_payload(pl)   # req.categories ueberschreibt; sonst bisherige Kategorien behalten
        category = cats[0] if cats else ""
        created_at = pl.get("created_at", iso_now())
        source = (pl.get("source") or "manual").strip().lower() or "manual"
        layer = payload_layer(pl)   # Ebene beim Rebuild erhalten (Feld-Drift-Schutz, qdrant.md §9)
        now = iso_now()

        # Titel-Aenderung (Frank-Wunsch): req.title=None -> alter Titel bleibt. Sonst neuer Titel.
        # Die doc_id eines betitelten Eintrags HAENGT vom Titel ab (make_doc_id) -> bei echter Titel-
        # aenderung MUSS der Eintrag auf die neue doc_id wandern (sonst findet /by-title ihn nicht mehr).
        # LEERER neuer Titel zaehlt als 'Titel behalten': sonst bliebe ein 'titelloser' Eintrag auf der
        # alten Titel-doc_id liegen und ein spaeterer /store mit dem alten Titel wuerde ihn ERSETZEN.
        title = old_title if (req.title is None or not req.title.strip()) else req.title.strip()
        title_changed = title != old_title
        target_doc_id = req.doc_id
        if title_changed and title:
            target_doc_id = make_doc_id(req.user_id, title)

        alt = _stand_von(pl)
        neu = {**alt, "doc_id": target_doc_id, "titel": title, "text": req.text, "kategorien": cats}
        art = art_von(alt, neu)
        if not art and req.text == pl.get("full_text") and cats == cats_from_payload(pl):      # Reihenfolge und Schreibweise zählen: die erste ist die Hauptkategorie
            return {"ok": True, "doc_id": req.doc_id, "title": title or None, "category": category or None, "updated_at": base_updated_at, "title_changed": False,
                    "chunks": int(pl.get("chunk_count") or 0), "chars": len(req.text), "replaced": True, "unveraendert": True}
        validity = {**_erhalten(pl), "inhalt_am": now if art in INHALT else inhalt_am(pl)}

        parents = category_parents(cats)
        parent = parents[0] if parents else ""
        chunks = chunk_text(req.text)
        _guard_embed_budget(len(chunks))
        t0 = time.time()
        # Embedding VOR dem Schreib-Guard (langsam; blockiert sonst alle parallelen Schreibwege)
        vecs = embed_many([embed_input(title, cats, ch) for ch in chunks], "RETRIEVAL_DOCUMENT")  # gebuendelt statt seriell
        points = []
        for i, (ch, vec) in enumerate(zip(chunks, vecs)):
            points.append(PointStruct(id=point_id(target_doc_id, i), vector=vec, payload={
                "doc_id": target_doc_id, "user_id": req.user_id, "title": title, "category": category, "categories": cats, "parent": parent, "parents": parents,
                "chunk_index": i, "chunk_count": len(chunks), "chunk_text": ch,
                "full_text": req.text, "created_at": created_at, "updated_at": now, "source": source, "layer": layer, **validity,
            }))
        target_filter = Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=target_doc_id))])
        try:
            with _entry_write_guard():
                source_snapshot = _dedup_snapshot_full_text(_scroll(source_filter, with_vectors=True))
                if not source_snapshot:
                    # Existenz-Neupruefung unter dem Guard (Loop-3-Fix): der Eintrag wurde zwischen dem Lesen
                    # oben und hier nebenlaeufig geloescht -> NICHT per deterministischem Upsert wiederauferstehen
                    # lassen (Folge des "Embedding vor dem Guard"; sonst macht ein PUT einen User-Delete rueckgaengig).
                    raise HTTPException(status_code=409, detail="Eintrag wurde nebenlaeufig geloescht")
                # Optimistische Nebenlaeufigkeit (1.38.0), VOR jedem Upsert: hat ein paralleler Schreiber den
                # QUELL-Eintrag seit dem Lesen oben ersetzt (updated_at neu), sind die daraus abgeleiteten
                # ERHALTENEN Felder (Kategorien/Titel/created_at) stale -> ohne Teil-Schreibvorgang neu ableiten.
                # Auch der Text zählt: updated_at hat nur ganze Sekunden.
                if (source_snapshot[0].payload or {}).get("updated_at") != base_updated_at or (source_snapshot[0].payload or {}).get("full_text") != pl.get("full_text"):
                    if req.erwartet_stand is not None:
                        raise HTTPException(status_code=409, detail="Der Eintrag wurde inzwischen geändert")
                    raise _WriteConflict()
                target_snapshot = source_snapshot if target_doc_id == req.doc_id \
                    else _dedup_snapshot_full_text(_scroll(target_filter, with_vectors=True))
                if target_doc_id != req.doc_id and target_snapshot:
                    # Bis 1.42 überschrieb ein Umbenennen den fremden Eintrag dieses Titels spurlos.
                    raise HTTPException(status_code=409, detail=f"Den Titel „{title}“ gibt es schon")
                expected_ids = {p.id for p in points}
                with _aufzeichnen(alt, neu, req.user_id, art=art):
                    try:
                        _upsert_batched(points, wait=True)
                        # Verifikation OHNE N full_text-Kopien im RAM: text_len je Chunk + Chunk 0 wortwoertlich.
                        current = _scroll(target_filter, with_payload=["chunk_index", "chunk_count", "text_len"])
                        current_by_id = {p.id: p for p in current}
                        expected_ok = expected_ids.issubset(current_by_id) and all(
                            (current_by_id[p.id].payload or {}).get("chunk_index") == i
                            and (current_by_id[p.id].payload or {}).get("chunk_count") == len(chunks)
                            and (current_by_id[p.id].payload or {}).get("text_len") == len(req.text)
                            for i, p in enumerate(points)
                        )
                        if expected_ok:
                            head = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=target_doc_id)),
                                                        FieldCondition(key="chunk_index", match=MatchValue(value=0))]),
                                           limit=1, with_payload=["full_text"])
                            expected_ok = bool(head) and (head[0].payload or {}).get("full_text") == req.text
                        if not expected_ok:
                            raise RuntimeError("nicht alle neuen Chunks wurden verifiziert")

                        stale_ids = [p.id for p in current if p.id not in expected_ids]
                        if stale_ids:
                            qc.delete(collection_name=COLLECTION, points_selector=stale_ids, wait=True)
                        final_points = _scroll(target_filter, with_payload=["chunk_index", "chunk_count", "text_len"])
                        replaced_ok = ({p.id for p in final_points} == expected_ids and len(final_points) == len(chunks)
                                       and all((p.payload or {}).get("text_len") == len(req.text) for p in final_points))
                        if not replaced_ok:
                            raise RuntimeError("finale Chunk-Menge stimmt nicht")

                        if target_doc_id != req.doc_id:
                            _delete_doc(req.doc_id)
                            if _scroll(source_filter, limit=1, with_payload=False):
                                raise RuntimeError("alte doc_id nach Titelmigration noch vorhanden")
                        _bm25_invalidate()
                    except Exception as update_exc:  # noqa: BLE001 — jeder Teilfehler stellt beide Dokumente wieder her
                        rollback_errors = []
                        try:
                            _restore_doc_snapshot(target_doc_id, target_snapshot)
                        except Exception as rollback_exc:  # noqa: BLE001
                            rollback_errors.append(f"Ziel: {type(rollback_exc).__name__}")
                        if target_doc_id != req.doc_id:
                            try:
                                _restore_doc_snapshot(req.doc_id, source_snapshot)
                            except Exception as rollback_exc:  # noqa: BLE001
                                rollback_errors.append(f"Quelle: {type(rollback_exc).__name__}")
                        _log(logging.ERROR, "PUT /entry fehlgeschlagen; Rollback ausgeführt",
                             error=type(update_exc).__name__, rollback_errors=rollback_errors, exc_info=True)
                        if rollback_errors:
                            raise HTTPException(status_code=500, detail="Aktualisierung und Rollback fehlgeschlagen; Serverprotokoll prüfen") from update_exc
                        raise HTTPException(status_code=503, detail="Aktualisierung nicht verifiziert; bisheriger Eintrag wurde wiederhergestellt") from update_exc
        except _WriteConflict:
            continue   # Quell-Eintrag wurde parallel ersetzt -> frisch neu ableiten + neu embedden + neu versuchen
        break
    else:
        raise HTTPException(status_code=409, detail="Eintrag wurde parallel geaendert; bitte erneut versuchen")
    checkpoint("update_entry", "Alten Vektor loeschen + neuen Text 1:1 speichern (Titel-Aenderung -> neue doc_id)",
               ok=replaced_ok, doc_id=target_doc_id, old_doc_id=req.doc_id if title_changed else None,
               title=title or None, title_changed=title_changed, chunks=len(chunks),
               chars=len(req.text), ms=int((time.time() - t0) * 1000))
    return {"ok": True, "doc_id": target_doc_id, "title": title or None, "category": category or None,
            "updated_at": now, "title_changed": title_changed, "chunks": len(chunks),
            "chars": len(req.text), "replaced": True, "art": art}


@app.get("/trash", dependencies=[Depends(require_auth)])
def trash_list(user_id: str = "frank") -> dict:
    """Papierkorb-Liste fuer das Dashboard — neueste Loeschung zuerst. Reiner 1:1-Text (keine Vektoren)."""
    with _trash_lock:
        items = _trash_load()
    items = [t for t in items if (t.get("user_id") or "frank") == user_id]
    items.sort(key=lambda t: t.get("deleted_at") or "", reverse=True)
    return {"ok": True, "items": items, "count": len(items)}


@app.put("/trash", dependencies=[Depends(require_auth)])
@serialized_entry_write
def trash_edit(req: TrashEditReq) -> dict:
    """Aendert den Text eines Eintrags IM Papierkorb (vor der Wiederherstellung). Kein Embedding —
    der Papierkorb ist nicht durchsuchbar; das Re-Embed passiert erst beim Wiederherstellen."""
    found = False
    with _trash_lock:
        items = _trash_load()
        for t in items:
            if t.get("doc_id") == req.doc_id:
                t["text"] = req.text
                t["edited_at"] = iso_now()
                found = True
                break
        if found:
            _trash_save(items)
    if not found:
        raise HTTPException(status_code=404, detail="Eintrag nicht im Papierkorb")
    checkpoint("trash_edit", "Text eines Papierkorb-Eintrags geaendert (ohne Re-Embed)",
               ok=True, doc_id=req.doc_id, chars=len(req.text))
    return {"ok": True, "doc_id": req.doc_id, "chars": len(req.text)}


@app.delete("/trash/all", dependencies=[Depends(require_auth)])
@serialized_entry_write
def trash_empty(user_id: str = "frank") -> dict:
    """Leert den Papierkorb dieses Nutzers KOMPLETT und UNWIDERRUFLICH (Frank-Wunsch: 'Papierkorb leeren').
    Reiner Textspeicher — es gibt keine Vektoren mehr zu loeschen (die wurden beim Soft-Delete entfernt).
    Atomar + thread-sicher. Sync def -> Threadpool (fastapi §1)."""
    with _trash_lock:
        items = _trash_load()
        before = len(items)
        remaining = [t for t in items if (t.get("user_id") or "frank") != user_id]
        _trash_save(remaining)
    removed = before - len(remaining)
    ZS.vergiss_texte([t["doc_id"] for t in items if t not in remaining and t.get("doc_id")])   # unwiderruflich heißt auch: nicht mehr im Zeitstrahl nachlesbar
    checkpoint("trash_empty", "Papierkorb komplett geleert (unwiderruflich)", ok=True, removed=removed)
    return {"ok": True, "removed": removed}


@app.post("/trash/restore", dependencies=[Depends(require_auth)])
def trash_restore(req: RestoreReq) -> dict:
    """Stellt einen Papierkorb-Eintrag wieder her: der (ggf. editierte) Text wird frisch embedded und
    unter der URSPRUENGLICHEN doc_id ins Gehirn gespeichert (created_at erhalten), dann aus dem
    Papierkorb entfernt. Embed/Upsert laufen AUSSERHALB des Locks (langsame Calls nicht serialisieren,
    fastapi §2); der Trash-Eintrag wird erst NACH erfolgreichem Upsert entfernt (kein Datenverlust)."""
    _require_store()
    with _trash_lock:
        entry = next((t for t in _trash_load() if t.get("doc_id") == req.doc_id), None)
    aus_papierkorb = True
    if req.text is not None and (entry is None or entry.get("text") != req.text):
        # Unter diesem Titel lagen nacheinander mehrere Einträge, der Papierkorb kennt nur den letzten: Der gemeinte steht im Zeitstrahl.
        aus_papierkorb = False
        e = ZS.loeschung_mit_text(req.doc_id, req.text)
        entry = {"doc_id": e["doc_id"], "user_id": req.user_id, "title": e["titel_vorher"], "categories": json.loads(e["kategorien_vorher"]), "text": e["text_vorher"],
                 "created_at": e["angelegt"], "inhalt_am": e["vorher_seit"] or e["angelegt"], "lauf": e["lauf"]} if e else None
    if entry is None:
        raise HTTPException(status_code=404, detail="Eintrag nicht im Papierkorb")
    text = entry.get("text") or ""
    title = (entry.get("title") or "").strip()
    cats = cats_from_payload(entry)   # Trash-Eintrag kann 'categories' ODER altes 'category' haben
    category = cats[0] if cats else ""
    created_at = entry.get("created_at") or iso_now()
    source = (entry.get("source") or "manual").strip().lower() or "manual"
    layer = payload_layer(entry)   # Ebene ueberlebt den Papierkorb-Roundtrip
    # Zurückgeholtes ist so alt wie vor dem Löschen. Nur wer den Text im Papierkorb geändert hat, hat etwas Neues gesagt.
    validity = {**_erhalten(entry), "inhalt_am": entry.get("edited_at") or inhalt_am(entry)}
    if not text.strip():
        raise HTTPException(status_code=400, detail="Eintrag hat keinen Text")

    parents = category_parents(cats)
    parent = parents[0] if parents else ""
    chunks = chunk_text(text)
    _guard_embed_budget(len(chunks))
    now = iso_now()
    # Embedding VOR jeder Loeschung: schlaegt es fehl (429/Gemini), bleiben sowohl der Papierkorb-
    # Eintrag als auch ein eventuell AKTIVER Eintrag gleicher doc_id (per /store neu angelegt)
    # vollstaendig erhalten — vorher loeschte der fruehe _delete_doc den aktiven Eintrag ersatzlos.
    vecs = embed_many([embed_input(title, cats, ch) for ch in chunks], "RETRIEVAL_DOCUMENT")  # gebuendelt statt seriell
    points = []
    for i, (ch, vec) in enumerate(zip(chunks, vecs)):
        points.append(PointStruct(id=point_id(req.doc_id, i), vector=vec, payload={
            "doc_id": req.doc_id, "user_id": entry.get("user_id") or req.user_id,
            "title": title, "category": category, "categories": cats, "parent": parent, "parents": parents, "chunk_index": i, "chunk_count": len(chunks),
            "chunk_text": ch, "full_text": text, "created_at": created_at, "updated_at": now, "source": source, "layer": layer, **validity,
        }))
    doc_filter = Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=req.doc_id))])
    with _entry_write_guard():   # Mutation serialisieren; Embedding lief bereits (fastapi §2)
        # Datenverlust-Schutz (1.36.0): einen evtl. AKTIVEN Eintrag gleicher doc_id (per /store neu
        # angelegt) VOR dem Delete sichern; schlaegt der Upsert danach fehl, wird der exakte
        # Payload+Vektor-Snapshot zurueckgerollt (Muster wie /store) — sonst waere er unwiederbringlich weg.
        snapshot = _dedup_snapshot_full_text(_scroll(doc_filter, with_vectors=True))
        verdraengt, verdraengt_nr = None, 0
        if snapshot:
            # Unter diesem Titel gibt es inzwischen einen neuen Eintrag: Er tauscht den Platz mit dem Wiederhergestellten, statt spurlos zu verschwinden.
            with _aufzeichnen(_stand_von(snapshot[0].payload), None, req.user_id, anlass="Verdrängt: Eine frühere Fassung wurde wiederhergestellt") as nr:
                verdraengt, verdraengt_nr = _papierkorb_eintrag(snapshot[0].payload, req.user_id, ZS.lauf(nr)), nr
                _delete_doc(req.doc_id)
        neu = {"doc_id": req.doc_id, "titel": title, "text": text, "kategorien": cats, "angelegt": created_at, "inhalt_am": validity["inhalt_am"]}
        z = ZS.ereignis_loeschung(req.doc_id, entry.get("lauf") or "")
        alt = {**neu, "text": z["text_vorher"] if z and z["text_vorher"] else text, "inhalt_am": inhalt_am(entry)}
        with _aufzeichnen(alt, neu, req.user_id, art="wiederhergestellt", lauf=entry.get("lauf") or (z["lauf"] if z else "")):
            try:
                _delete_doc(req.doc_id)  # eventuelle Reste gleicher doc_id raus, dann frisch
                _upsert_batched(points, wait=True)
            except Exception as mutate_exc:  # noqa: BLE001 — jeder Teilfehler stellt den alten Stand wieder her
                try:
                    _restore_doc_snapshot(req.doc_id, snapshot)
                    ZS.belebe(verdraengt_nr)
                except Exception as rollback_exc:  # noqa: BLE001
                    raise RuntimeError(
                        f"Restore fehlgeschlagen ({type(mutate_exc).__name__}); Rollback fehlgeschlagen "
                        f"({type(rollback_exc).__name__})"
                    ) from mutate_exc
                raise

    with _trash_lock:  # erst NACH erfolgreichem Upsert aus dem Papierkorb nehmen
        items = [t for t in _trash_load() if t.get("doc_id") != req.doc_id or not aus_papierkorb]
        if verdraengt:
            items = [t for t in items if t.get("doc_id") != req.doc_id] + [verdraengt]
        _trash_save(items)

    restored_ok = bool(points) and points[0].payload["full_text"] == text
    checkpoint("trash_restore", "Papierkorb-Eintrag wiederhergestellt (frisch embedded, doc_id/created_at erhalten)",
               ok=restored_ok, doc_id=req.doc_id, title=title or None, chunks=len(chunks))
    return {"ok": True, "doc_id": req.doc_id, "title": title or None, "category": category or None,
            "chunks": len(chunks), "chars": len(text), "text": text}


class ReembedReq(BaseModel):
    user_id: str = Field(default="frank", description="Nur Punkte dieses Besitzers neu einbetten (leer = alle)")
    limit: int = Field(default=100000, ge=1, le=1000000, description="Sicherheitsdeckel fuer die Anzahl Punkte")


@app.post("/reembed-all", dependencies=[Depends(require_auth)])
@serialized_entry_write
def reembed_all(req: ReembedReq) -> dict:
    """Einmaliger Wartungslauf: bettet ALLE bestehenden Punkte mit dem AKTUELLEN embed_input-Schema
    (Titel + Kategorie im Praefix) NEU ein. full_text, Titel, Kategorie, parent, doc_id, created_at und
    der angezeigte chunk_text bleiben 1:1 — NUR der Vektor wird neu berechnet (gleiche Point-ID -> Upsert
    ueberschreibt). Idempotent (nochmal laufen = gleiches Ergebnis). Sync def -> Threadpool (fastapi §1).
    Auth-Pflicht. 100er-Batches -> beherrschbarer Speicher + Teil-Fortschritt bei vielen Punkten."""
    _require_store()
    flt = (Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=req.user_id))])
           if req.user_id.strip() else None)
    # OOM-Schutz (Tiefen-Debugging 2026-07-02, gleiche Klasse wie 1.13.x/qdrant §8): erst NUR die
    # Punkt-IDs einsammeln (kein full_text), dann je 100er-Batch die vollen Payloads per retrieve
    # nachladen — statt ALLE Volltexte ALLER Punkte gleichzeitig in den RAM zu ziehen.
    id_pts = _scroll(flt, limit=req.limit, with_payload=["doc_id"])
    if not id_pts:
        return {"ok": True, "reembedded": 0, "total": 0, "note": "keine Punkte"}
    all_ids = [p.id for p in id_pts]
    _guard_embed_budget(len(all_ids))
    t0 = time.time()
    done = 0
    for start in range(0, len(all_ids), 100):
        batch = qc.retrieve(collection_name=COLLECTION, ids=all_ids[start:start + 100],
                            with_payload=True, with_vectors=False)
        prepared = []   # (point_id, payload, embed_input) je Punkt — Vektoren danach GEBUENDELT
        for p in batch:
            pl = dict(p.payload or {})
            title = (pl.get("title") or "").strip()
            cats = cats_from_payload(pl)                 # Migration mit: aus 'categories' ODER altem 'category'
            pl["categories"] = cats                      # Multi-Category-Felder im Payload sicherstellen (Backfill)
            pl["parents"] = category_parents(cats)
            if cats and not (pl.get("category") or "").strip():
                pl["category"] = cats[0]
            if pl["parents"] and not (pl.get("parent") or "").strip():
                pl["parent"] = pl["parents"][0]
            ch = pl.get("chunk_text", pl.get("full_text", ""))
            prepared.append((p.id, pl, embed_input(title, cats, ch)))
        vecs = embed_many([inp for _, _, inp in prepared], "RETRIEVAL_DOCUMENT")  # gebuendelt statt seriell je Punkt
        points = [PointStruct(id=pid, vector=vec, payload=pl)
                  for (pid, pl, _), vec in zip(prepared, vecs)]   # Payload inkl. categories/parents
        _upsert_batched(points, wait=True)
        done += len(points)
    checkpoint("reembed_all", "Bestand mit aktuellem Titel+Kategorie-Schema neu eingebettet (Vektor neu, Payload 1:1)",
               ok=(done == len(all_ids)), reembedded=done, total=len(all_ids), ms=int((time.time() - t0) * 1000))
    return {"ok": True, "reembedded": done, "total": len(all_ids)}


# ---------------------------------------------------------------------------
# Entity-Register (Level-2 Nr. 36): leichtes Entity-Linking, Hub-and-Spoke
# ---------------------------------------------------------------------------
# REINE Speicher-Endpunkte (kein LLM — brain-api bleibt "stummer Speicher"; die Extraktion
# uebernimmt der Agent). Eine Entitaet = ein Punkt: Name + Typ + Aliases + verknuepfte doc_ids.
# Der Vektor (Embedding von Name/Typ/Aliases) dient NUR dem fuzzy Wiederfinden ("Whoop-Band"
# findet "Whoop"). "Alles ueber X"-Fragen werden damit VOLLSTAENDIG (alle verknuepften Eintraege)
# statt "die 5 aehnlichsten".
def _entity_key(name: str) -> str:
    return re.sub(r"\s+", " ", (name or "").strip()).casefold()


def _entity_point_id(user_id: str, name: str) -> str:
    return str(uuid.uuid5(uuid.NAMESPACE_URL, f"sb-entity/{user_id}/{_entity_key(name)}"))


def _entity_embed_text(name: str, etype: str, aliases: list[str]) -> str:
    parts = [f"Entität: {name}"]
    if etype:
        parts.append(f"Typ: {etype}")
    if aliases:
        parts.append("Auch bekannt als: " + ", ".join(aliases))
    body = " | ".join(parts)
    # gemini-embedding-2-Dokumentpraefix 'title: {Name} | text: {…}' (task_type entfaellt, §J24).
    return f"title: {name} | text: {body}"


def _entity_get(user_id: str, name: str):
    """Exakter Lookup per name_key ODER Alias. Gibt den Qdrant-Punkt oder None."""
    key = _entity_key(name)
    if not key:
        return None
    pts = _scroll_col(ENTITY_COLLECTION, Filter(must=[
        FieldCondition(key="user_id", match=MatchValue(value=user_id)),
        FieldCondition(key="name_key", match=MatchValue(value=key))]), limit=1)
    if pts:
        return pts[0]
    # Alias-Suche: Aliases liegen normalisiert in 'alias_keys' (Keyword-Array waere moeglich,
    # aber der Bestand ist klein -> Metadaten-Scan reicht und bleibt schema-einfach)
    for p in _scroll_col(ENTITY_COLLECTION, Filter(must=[
            FieldCondition(key="user_id", match=MatchValue(value=user_id))]),
            with_payload=["name", "name_key", "alias_keys"]):
        if key in (p.payload.get("alias_keys") or []):
            hit = _scroll_col(ENTITY_COLLECTION, Filter(must=[
                FieldCondition(key="user_id", match=MatchValue(value=user_id)),
                FieldCondition(key="name_key", match=MatchValue(value=p.payload.get("name_key")))]), limit=1)
            if hit:
                return hit[0]
            # Loop-3-Fix: zwischen den beiden Scrolls nebenlaeufig geloescht -> KEIN [0]-IndexError,
            # sondern weitersuchen (findet nichts weiter -> None).
    return None


def _scroll_col(collection: str, flt: "Filter | None", limit: "int | None" = None,
                with_payload=True, page: int = 1000) -> list:
    """Wie _scroll, aber fuer eine waehlbare Collection (Entity-Register)."""
    out: list = []
    off = None
    while True:
        want = page if limit is None else min(page, limit - len(out))
        if want <= 0:
            break
        pts, off = qc.scroll(collection_name=collection, scroll_filter=flt, limit=want,
                             offset=off, with_payload=with_payload)
        out.extend(pts)
        if off is None or not pts:
            break
    return out


class EntityUpsertReq(BaseModel):
    name: str = Field(..., min_length=1, max_length=120, description="Anzeigename der Entitaet (z.B. 'Whoop', 'EntropieReductor')")
    type: str = Field(default="", max_length=40, description="Typ: Person/Ort/Geraet/Projekt/Praeparat/Organisation/Sonstiges")
    aliases: list[str] = Field(default_factory=list, max_length=20, description="Alternative Namen/Schreibweisen")
    doc_ids: list[str] = Field(default_factory=list, max_length=500, description="Zu verknuepfende Eintrags-IDs (werden mit dem Bestand VEREINIGT)")
    user_id: str = Field(default="frank")


class EntityUnlinkReq(BaseModel):
    name: str = Field(..., min_length=1, max_length=120)
    doc_id: str = Field(..., min_length=1)
    user_id: str = Field(default="frank")


@app.post("/entities/upsert", dependencies=[Depends(require_auth)])
@serialized_entry_write
def entities_upsert(req: EntityUpsertReq) -> dict:
    """Legt eine Entitaet an ODER erweitert sie (merge): doc_ids/aliases werden VEREINIGT, nie
    ueberschrieben. Re-Embed nur, wenn sich das Profil (Name/Typ/Aliases) aendert — reine
    doc_id-Verknuepfungen sind ein billiges set_payload. Serialisiert (Read-Modify-Write auf
    doc_ids): parallele Upserts (Agent + Nachtschicht) koennen sich sonst gegenseitig
    ueberschreiben — Verknuepfungen gingen still verloren."""
    _require_store()
    name = req.name.strip()
    existing = _entity_get(req.user_id, name)
    now = iso_now()
    new_aliases = _dedup([a.strip() for a in req.aliases if a and a.strip()])
    if existing is not None:
        pl = existing.payload or {}
        aliases = _dedup((pl.get("aliases") or []) + new_aliases)
        doc_ids = _dedup([d for d in (pl.get("doc_ids") or []) if d] + [d.strip() for d in req.doc_ids if d and d.strip()])
        etype = (req.type or "").strip() or (pl.get("type") or "")
        profile_changed = (set(aliases) != set(pl.get("aliases") or [])) or (etype != (pl.get("type") or ""))
        payload = {"user_id": req.user_id, "name": pl.get("name") or name, "name_key": pl.get("name_key") or _entity_key(name),
                   "type": etype, "aliases": aliases, "alias_keys": [_entity_key(a) for a in aliases],
                   "doc_ids": doc_ids, "doc_count": len(doc_ids),
                   "created_at": pl.get("created_at") or now, "updated_at": now}
        # Bewusste Ausnahme (1.36.0-Pruefung, anders als add_entry_category): dieses EINE Entity-Embedding
        # laeuft unter dem globalen Schreib-Lock. Es ist ein EINZELNER kurzer Profil-Embed (Name/Typ/Aliase),
        # kein minutenlanges embed_many eines grossen Dokuments — die Lock-Haltezeit ist gering. Ein sauberer
        # optimistischer Fix wie in #1 liesse sich hier nur ueber ein Re-Merge des aliases-Read-Modify-Write
        # auf ZWEI Pfaden (Update + Create) nachbauen; Aufwand/Risiko stehen nicht zum kurzen Lock-Halten.
        if profile_changed:
            _guard_embed_budget(1)
            vec = embed(_entity_embed_text(payload["name"], etype, aliases), "RETRIEVAL_DOCUMENT")
            qc.upsert(collection_name=ENTITY_COLLECTION,
                      points=[PointStruct(id=existing.id, vector=vec, payload=payload)], wait=True)
        else:
            qc.set_payload(collection_name=ENTITY_COLLECTION, payload=payload, points=[existing.id], wait=True)
        checkpoint("entity_upsert", "Entitaet erweitert (merge doc_ids/aliases)", ok=True,
                   name=payload["name"], docs=len(doc_ids), reembedded=profile_changed)
        return {"ok": True, "created": False, "name": payload["name"], "type": etype,
                "aliases": aliases, "doc_ids": doc_ids}
    doc_ids = _dedup([d.strip() for d in req.doc_ids if d and d.strip()])
    etype = (req.type or "").strip()
    _guard_embed_budget(1)
    vec = embed(_entity_embed_text(name, etype, new_aliases), "RETRIEVAL_DOCUMENT")
    payload = {"user_id": req.user_id, "name": name, "name_key": _entity_key(name), "type": etype,
               "aliases": new_aliases, "alias_keys": [_entity_key(a) for a in new_aliases],
               "doc_ids": doc_ids, "doc_count": len(doc_ids), "created_at": now, "updated_at": now}
    qc.upsert(collection_name=ENTITY_COLLECTION,
              points=[PointStruct(id=_entity_point_id(req.user_id, name), vector=vec, payload=payload)], wait=True)
    checkpoint("entity_upsert", "Neue Entitaet angelegt", ok=True, name=name, type=etype or None, docs=len(doc_ids))
    return {"ok": True, "created": True, "name": name, "type": etype, "aliases": new_aliases, "doc_ids": doc_ids}


@app.get("/entities/list", dependencies=[Depends(require_auth)])
def entities_list(user_id: str = "frank", with_docs: bool = False) -> dict:
    """Alle Entitaeten (Metadaten, ohne Vektoren) — fuers Dashboard/den Agenten.
    with_docs=1 (Nachtschicht-Bibliothekar): liefert zusaetzlich die verknuepften doc_ids je
    Entitaet, damit der Nachzuegler-Lauf Eintraege OHNE Verknuepfung finden kann (rein additiv)."""
    _require_store()
    pts = _scroll_col(ENTITY_COLLECTION,
                      Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=user_id))]),
                      with_payload=["name", "type", "aliases", "doc_ids", "doc_count", "created_at", "updated_at"])
    items = [{"name": p.payload.get("name"), "type": p.payload.get("type") or None,
              "aliases": p.payload.get("aliases") or [], "doc_count": int(p.payload.get("doc_count") or 0),
              "created_at": p.payload.get("created_at"), "updated_at": p.payload.get("updated_at"),
              **({"doc_ids": p.payload.get("doc_ids") or []} if with_docs else {})}
             for p in pts]
    items.sort(key=lambda x: (-(x["doc_count"]), (x["name"] or "").lower()))
    return {"ok": True, "count": len(items), "items": items}


@app.get("/entities/find", dependencies=[Depends(require_auth)])
def entities_find(name: str, user_id: str = "frank", semantic: bool = True) -> dict:
    """Entitaet finden: exakt (Name/Alias, case-insensitiv), sonst optional per Vektorsuche (fuzzy).
    Fuzzy gibt max. 3 Kandidaten mit Score — der AGENT entscheidet, ob ein Kandidat passt."""
    _require_store()
    hit = _entity_get(user_id, name)
    if hit is not None:
        pl = hit.payload or {}
        return {"ok": True, "found": True, "exact": True,
                "entity": {"name": pl.get("name"), "type": pl.get("type") or None,
                           "aliases": pl.get("aliases") or [], "doc_ids": pl.get("doc_ids") or []}}
    if not semantic:
        return {"ok": True, "found": False, "exact": False, "candidates": []}
    _guard_embed_budget(1)
    qvec = embed(_entity_embed_text(name.strip(), "", []), "RETRIEVAL_QUERY")
    raw = qc.query_points(collection_name=ENTITY_COLLECTION, query=qvec,
                          query_filter=Filter(must=[FieldCondition(key="user_id", match=MatchValue(value=user_id))]),
                          limit=3, with_payload=True).points
    cands = [{"name": h.payload.get("name"), "type": h.payload.get("type") or None,
              "score": float(h.score), "aliases": h.payload.get("aliases") or [],
              "doc_ids": h.payload.get("doc_ids") or []} for h in raw]
    return {"ok": True, "found": False, "exact": False, "candidates": cands}


@app.get("/entities/docs", dependencies=[Depends(require_auth)])
def entities_docs(name: str, user_id: str = "frank", limit: int = 10) -> dict:
    """Die mit einer Entitaet verknuepften EINTRAEGE (je Volltext 1:1, neueste zuerst, gedeckelt).
    Self-Healing: doc_ids, deren Eintrag nicht mehr existiert (geloescht), werden lazy aus der
    Entitaet entfernt — das Register heilt sich beim Lesen selbst."""
    _require_store()
    hit = _entity_get(user_id, name)
    if hit is None:
        return {"ok": True, "found": False, "name": name, "items": []}
    pl = hit.payload or {}
    doc_ids = [d for d in (pl.get("doc_ids") or []) if d]
    items, alive_set = [], set()
    if doc_ids:
        # EIN Batch-Scroll (MatchAny, nur Chunk 0, KEIN full_text) statt N+1 Einzel-Scrolls mit
        # Volltext: bei 500 verknuepften doc_ids waren das 500 Roundtrips + alle Volltexte im RAM
        # fuer eine Top-10-Antwort.
        for p in _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchAny(any=doc_ids)),
                                      FieldCondition(key="chunk_index", match=MatchValue(value=0))]),
                         with_payload=["doc_id", "title", "category", "categories", "created_at", "updated_at", "inhalt_am"]):
            ppl = p.payload or {}
            did = ppl.get("doc_id")
            if not did or did in alive_set:
                continue
            alive_set.add(did)
            items.append({"doc_id": did, "title": ppl.get("title") or None,
                          "category": ppl.get("category") or None, "categories": cats_from_payload(ppl),
                          "created_at": ppl.get("created_at"), "updated_at": ppl.get("updated_at"), "inhalt_am": inhalt_am(ppl),
                          "text": ""})
    dead = [d for d in doc_ids if d not in alive_set]
    if dead:   # Self-Healing: tote doc_ids austragen — unter dem Schreib-Guard mit FRISCHEM Re-Read,
        try:   # damit kein parallel hinzugefuegter Link weggewischt wird (Lost-Update-Schutz)
            with _entry_write_guard():
                fresh = _entity_get(user_id, name)
                if fresh is not None:
                    fpl = fresh.payload or {}
                    dead_set = set(dead)
                    fresh_ids = [d for d in (fpl.get("doc_ids") or []) if d and d not in dead_set]
                    qc.set_payload(collection_name=ENTITY_COLLECTION,
                                   payload={"doc_ids": fresh_ids, "doc_count": len(fresh_ids),
                                            "updated_at": iso_now()},
                                   points=[fresh.id], wait=True)
            _log(logging.INFO, "Entity-Register: tote doc_ids entfernt", name=pl.get("name"),
                 entfernt=len(dead))
        except Exception:   # noqa: BLE001 — best-effort-Self-Healing darf den bereits fertigen Lesepfad NIE
            # kippen: Guard-Timeout (HTTPException) ODER Qdrant-/Netzfehler bei set_payload; das Healing holt
            # der naechste Abruf nach (wie purge mit except Exception). Vorher propagierte ein Nicht-Guard-
            # Fehler aus dem erfolgreichen Lese-Endpoint als 500.
            _log(logging.WARNING, "Entity-Register: Self-Healing tote doc_ids fehlgeschlagen", name=pl.get("name"))
    items = _sort_recent(items)
    if limit > 0:
        items = items[:limit]
    # Volltexte NUR fuer die finalen Top-N nachladen (1 Chunk je doc; full_text 1:1 in jedem Chunk)
    for it in items:
        pts = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=it["doc_id"]))]),
                      limit=1, with_payload=["full_text"])
        it["text"] = (pts[0].payload or {}).get("full_text", "") if pts else ""
    checkpoint("entity_docs", "Alles-ueber-X: verknuepfte Eintraege einer Entitaet (vollstaendig statt Top-5)",
               ok=True, name=pl.get("name"), docs=len(items))
    return {"ok": True, "found": True, "name": pl.get("name"), "type": pl.get("type") or None,
            "aliases": pl.get("aliases") or [], "count": len(items), "items": items}


@app.post("/entities/unlink", dependencies=[Depends(require_auth)])
@serialized_entry_write
def entities_unlink(req: EntityUnlinkReq) -> dict:
    """Traegt EINE doc_id aus einer Entitaet aus (der Eintrag selbst bleibt unberuehrt).
    Serialisiert wie /entities/upsert (Read-Modify-Write auf doc_ids)."""
    _require_store()
    hit = _entity_get(req.user_id, req.name)
    if hit is None:
        return {"ok": True, "found": False, "name": req.name}
    pl = hit.payload or {}
    doc_ids = [d for d in (pl.get("doc_ids") or []) if d and d != req.doc_id]
    qc.set_payload(collection_name=ENTITY_COLLECTION,
                   payload={"doc_ids": doc_ids, "doc_count": len(doc_ids), "updated_at": iso_now()},
                   points=[hit.id], wait=True)
    return {"ok": True, "found": True, "name": pl.get("name"), "doc_ids": doc_ids}


@app.delete("/entities", dependencies=[Depends(require_auth)])
def entities_delete(name: str, user_id: str = "frank") -> dict:
    """Loescht eine Entitaet aus dem Register (NUR den Registereintrag — nie einen Gehirn-Eintrag)."""
    _require_store()
    hit = _entity_get(user_id, name)
    if hit is None:
        return {"ok": True, "deleted": False, "name": name}
    qc.delete(collection_name=ENTITY_COLLECTION, points_selector=[hit.id], wait=True)
    checkpoint("entity_delete", "Entitaet aus dem Register geloescht (Eintraege bleiben 1:1)", ok=True, name=name)
    return {"ok": True, "deleted": True, "name": (hit.payload or {}).get("name") or name}


# ---------------------------------------------------------------------------
# Langzeitgedächtnis für Jarvis: bei jeder Frage in Sekundenbruchteilen das Passende, sonst nichts
# ---------------------------------------------------------------------------
# Unterschied zu /search: kein Volltext-Nachladen, eine echte Relevanzschwelle (lieber nichts als Unpassendes, sonst
# färbt jede Frage nach dem Wetter auf Tagebucheinträge ab), kurze Auszüge und ein hartes Zeitlimit für Google.
KONTEXT_TECHNIK = frozenset({"programmierung", "bug-cases", "cortex", "project-preferences"})   # Hauptteile der Kategorien
KONTEXT_STRENGE = {"streng": 0.71, "normal": 0.67, "grosszuegig": 0.63}
KONTEXT_ABSTAND = 0.12          # so weit darf ein Treffer höchstens hinter dem besten liegen
KONTEXT_WORTBONUS = 0.04        # volle wörtliche Abdeckung der Frage hebt einen Treffer um so viel
_KONTEXT_POOL = ThreadPoolExecutor(max_workers=6, thread_name_prefix="kontext")
_SPIEGEL_RE = re.compile(r"\s*·\s*EntropieReductor:\w+\s*·\s*\S+\s*$")
_ANREDE_RE = re.compile(r"^\s*(?:hey|hallo|hi|okay|ok)?[\s,]*jarvis\b[\s,.:!]*", re.IGNORECASE)
# Klare Anschlussfrage: beginnt mit „und …“ oder endet auf ein Fürwort („Wie alt ist der?“). „es“ fehlt bewusst („Wie spät ist es?“).
_ANSCHLUSS_RE = re.compile(r"^\s*(?:und|aber|oder)\b|\b(?:der|die|das|er|sie|ihn|ihm|ihr|ihnen|denen|davon|dazu|damit|dafür|darüber|dort)\s*[?.!]*\s*$", re.IGNORECASE)
_letzter_warm = [0.0]


class KontextReq(BaseModel):
    frage: str = Field(..., min_length=1, max_length=4000)
    vorher: str = Field(default="", max_length=4000, description="Vorige Nachricht: ergänzt sehr kurze Anschlussfragen")
    anzahl: int = Field(default=5, ge=1, le=30)
    strenge: str = Field(default="normal", max_length=20)
    zeichen: int = Field(default=600, ge=100, le=4000, description="Höchstlänge je Treffer")
    technik: bool = Field(default=False, description="true = auch Programmier-Almanache und Cortex-Interna")
    zeitlimit_ms: int = Field(default=1500, ge=200, le=10000)


class KontextMerkenReq(BaseModel):
    text: str = Field(..., min_length=3, max_length=20_000)
    titel: str = Field(default="", max_length=180)
    kategorie: str = Field(default="Persönlich", max_length=120)
    kategorien: list[str] | None = Field(default=None, max_length=12, description="Mehrere Kategorien; geht vor kategorie, die erste ist die Hauptkategorie")


class KontextEintraegeReq(BaseModel):
    suche: str = Field(default="", max_length=200, description="Nur Einträge, in deren Titel, Kategorien oder Volltext alle Wörter vorkommen")
    von: str = Field(default="", max_length=10, description="Ab diesem Tag angelegt oder geändert (JJJJ-MM-TT, Berliner Zeit)")
    bis: str = Field(default="", max_length=10)


def _ist_technik(kategorien: list[str]) -> bool:
    """Nur wenn ALLE Kategorien technisch sind: Ein Eintrag in „Ziele“ und „Programmierung“ bleibt persönlich."""
    return bool(kategorien) and all((k or "").split("/")[0].strip().lower() in KONTEXT_TECHNIK for k in kategorien)


def _auszug(text: str, begriffe: dict[str, float], zeichen: int) -> str:
    """Kurze Texte ganz, aus langen die Stelle mit den meisten (seltenen) Fragewörtern, an Satzgrenzen. Wortstämme zählen
    abgeschwächt mit („leasen“ findet „geleast“). Trifft gar nichts, kommt der Anfang, dafür doppelt so lang."""
    text = (text or "").strip()
    if len(text) <= zeichen:
        return text
    staemme = {b: b[:max(4, len(b) - 2)] for b in begriffe if len(b) >= 4}
    wert_von: dict[str, dict[str, float]] = {}

    def werte(satz: str) -> dict[str, float]:
        aus: dict[str, float] = {}
        for w in set(_bm25_tokens(satz)):
            if w not in wert_von:
                wert_von[w] = {b: (g if b == w else 0.6 * g) for b, g in begriffe.items() if b == w or (b in staemme and staemme[b] in w)}
            for b, g in wert_von[w].items():
                aus[b] = max(aus.get(b, 0.0), g)
        return aus

    teile = [t for t in re.split(r"(?<=[.!?])\s+|\n+", text) if t.strip()]
    je_teil = [werte(t) for t in teile]
    bester, wert = 0, 0.0
    for i in range(len(teile)):
        laenge, gesehen = 0, {}
        for k in range(i, len(teile)):
            laenge += len(teile[k]) + 1
            if laenge > zeichen and k > i:
                break
            for b, g in je_teil[k].items():
                gesehen[b] = max(gesehen.get(b, 0.0), g)
        w = sum(gesehen.values())
        if w > wert + 1e-9:
            bester, wert = i, w
    if wert <= 0:
        zeichen *= 2
        if len(text) <= zeichen:
            return text
    aus = ""
    for t in teile[bester:]:
        if aus and len(aus) + len(t) + 1 > zeichen:
            break
        aus = (aus + " " + t).strip()
    return ("… " if bester > 0 else "") + aus[:zeichen].rstrip() + " …"


def _verlauf_kurz(pl: dict, zeichen: int) -> str:
    """Für Suchtreffer: leer, wenn sich seit dem Anlegen nichts geändert hat. Bei der automatischen Suche knapp, bei gezielter ausführlicher."""
    if inhalt_am(pl)[:19] <= (pl.get("created_at") or "")[:19]:
        return ""
    return _verlauf_satz(pl, 2, 110) if zeichen <= 600 else _verlauf_satz(pl, 6, 300)


@app.post("/kontext", dependencies=[Depends(require_jarvis)])
def kontext(req: KontextReq) -> dict:
    """Was Franks Langzeitgedächtnis zu dieser Frage weiß. Leere Trefferliste = nichts Passendes (der Normalfall)."""
    _require_store()
    t0 = time.time()
    frage = " ".join(_ANREDE_RE.sub("", req.frage).split())[:1500] or req.frage.strip()[:1500]
    idx = _bm25_index("frank", sofort=True)

    def gewichte(text: str) -> dict[str, float]:
        # Unbekannte Wörter zählen voll mit: Sonst ergäbe ein einziges bekanntes Allerweltswort 100 % Abdeckung.
        return {t: idx.idf.get(t, idx.idf_unbekannt) for t in set(_frage_tokens(text))}

    # „Und wie alt ist der?“ meint die Person von eben, nicht das Ziel „110 Jahre alt werden“: Bei einer klaren Anschlussfrage
    # zählt zuerst die Fassung mit der vorigen Nachricht, dann die Frage allein. Alles andere wird nur für sich gesucht, damit
    # ein Themenwechsel nicht am alten Thema klebt. Beide Vektoren entstehen gleichzeitig, das kostet keine Zeit.
    fassungen = [frage]
    if req.vorher.strip() and (_ANSCHLUSS_RE.search(frage) or not [t for t in _bm25_tokens(frage) if t not in _FUELLWOERTER]):
        fassungen.insert(0, " ".join(req.vorher.split())[:600] + "\n" + frage)
    _guard_embed_budget(len(fassungen))
    vektoren = [_KONTEXT_POOL.submit(_frage_vektor_schnell, f) for f in fassungen]
    schwelle = KONTEXT_STRENGE.get(req.strenge, KONTEXT_STRENGE["normal"])
    heute = datetime.now(_LOCAL_TZ).strftime("%Y-%m-%d")

    def gueltig(pl: dict) -> bool:
        return not ((pl.get("valid_until") or "9999")[:10] < heute)   # der letzte Tag gilt noch ganz

    def vektor(i: int) -> "list[float] | None":
        try:
            return vektoren[i].result(timeout=max(0.05, req.zeitlimit_ms / 1000 - (time.time() - t0)))
        except FutureTimeout:
            vektoren[i].cancel()   # noch in der Warteschlange: gar nicht erst anfangen. Läuft er schon, liegt er fürs nächste Mal bereit.
        except Exception as e:  # noqa: BLE001 — Google gestört: Stichworte müssen reichen
            _log(logging.WARNING, "Kontext: Suchvektor fehlt", fehler=type(e).__name__)
        return None

    filt = [FieldCondition(key="user_id", match=MatchValue(value="frank"))]
    if not req.technik:
        # Gut zwei Drittel des Bestands sind Technik. In Qdrant ausschließen, sonst verdrängen sie bei „Android-Handy“ alles Persönliche.
        # „except“ auf einem Feld mit mehreren Werten: mindestens eine Hauptkategorie ist nicht technisch, genau wie _ist_technik.
        namen = sorted({(k or "").split("/")[0].strip() for c in idx.chunks for k in (c.get("categories") or []) if _ist_technik([k])})
        if namen:
            filt.append(FieldCondition(key="parents", match=MatchExcept(**{"except": namen})))

    def suche(qvec: list[float], begriffe: dict[str, float]) -> list[dict]:
        aus: dict[str, dict] = {}
        for p in qc.query_points(collection_name=COLLECTION, query=qvec, query_filter=Filter(must=filt), limit=max(40, req.anzahl * 8),
                                 with_payload=["doc_id", "title", "category", "categories", "created_at", "updated_at", "inhalt_am", "chunk_text", "valid_until"]).points:
            d = p.payload.get("doc_id")
            if d and gueltig(p.payload) and (d not in aus or p.score > aus[d]["roh"]):
                aus[d] = {"roh": float(p.score), "pl": p.payload}
        for d, k in aus.items():
            k["wert"] = k["roh"] + KONTEXT_WORTBONUS * idx.abdeckung(d, begriffe)
        return sorted(aus.values(), key=lambda k: k["wert"], reverse=True)

    begriffe, reihe, bester, qvec = gewichte(frage), [], None, None
    for i, fassung in enumerate(fassungen):
        qvec = vektor(i)
        if qvec is None:
            break
        b = gewichte(fassung)
        kandidaten = suche(qvec, b)
        bester = max(bester or 0.0, kandidaten[0]["wert"]) if kandidaten else bester
        reihe = [k for k in kandidaten if k["wert"] >= schwelle]
        if reihe:
            begriffe = b
            break
    t2 = time.time()
    if qvec is None and not reihe:
        # Ohne Suchvektor nur, was die Frage überwiegend wörtlich trifft: zwei bedeutsame Wörter oder ein wirklich seltenes.
        for c, _w in idx.search(frage, limit=20, allow=lambda c: (req.technik or not _ist_technik(c.get("categories") or [])) and gueltig(c)):
            anteil = idx.abdeckung(c["doc_id"], begriffe)
            da = [t for t in begriffe if idx.abdeckung(c["doc_id"], {t: 1.0}) > 0]
            if anteil >= 0.6 and (len(da) >= 2 or (da and begriffe[da[0]] >= idx.idf_selten)):
                reihe.append({"wert": schwelle + KONTEXT_WORTBONUS * anteil, "pl": {**c, "chunk_text": c.get("text")}})
        reihe.sort(key=lambda k: k["wert"], reverse=True)
    treffer, gesehen = [], set()
    for k in reihe:
        if len(treffer) >= req.anzahl or k["wert"] < reihe[0]["wert"] - KONTEXT_ABSTAND:
            break
        pl = k["pl"]
        text = _auszug(pl.get("chunk_text") or "", begriffe, req.zeichen)
        if text[:200] in gesehen:   # derselbe Text unter zwei Titeln (App-Spiegel)
            continue
        gesehen.add(text[:200])
        kats = cats_from_payload(pl)
        treffer.append({"titel": _SPIEGEL_RE.sub("", pl.get("title") or ""), "kategorie": ", ".join(kats[:3]),
                        "stand": zeit_text(inhalt_am(pl)), "angelegt": zeit_text(pl.get("created_at")), "text": text, "wert": round(k["wert"], 3),
                        "id": pl.get("doc_id"), "verlauf": _verlauf_kurz(pl, req.zeichen),
                        # Nur bei der gezielten Suche: Die automatische bei jeder Frage bleibt so knapp und schnell wie bisher.
                        "herkunft": herkunft_satz(_geschichte_von(pl), zeit_text) if req.zeichen > 600 else ""})
    ms = {"gesamt": int((time.time() - t0) * 1000), "vektor_und_suche": int((t2 - t0) * 1000)}
    checkpoint("kontext", "Jarvis fragt das Langzeitgedächtnis", ok=True, query_len=len(frage), hits=len(treffer),
               bester=round(bester, 3) if bester else None, nur_stichworte=qvec is None, fassungen=len(fassungen), **ms)
    return {"ok": True, "treffer": treffer, "nur_stichworte": qvec is None, "ms": ms}


@app.post("/kontext/merken", dependencies=[Depends(require_jarvis)])
def kontext_merken(req: KontextMerkenReq) -> dict:
    """Neuer Eintrag aus Jarvis. Überschreibt nie: Gibt es den Titel schon mit anderem Text, bekommt der neue das Datum dazu."""
    _require_store()
    text = req.text.strip()
    kategorien = norm_cats(req.kategorien, req.kategorie) or ["Persönlich"]
    kategorie = kategorien[0]
    titel = " ".join(req.titel.split()) or " ".join(text.split())[:60].rstrip()
    basis = titel
    for versuch in range(1, 20):
        da = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=make_doc_id("frank", titel)))]), limit=1, with_payload=["full_text"])
        if da and (da[0].payload.get("full_text") or "").strip() == text:
            return {"ok": True, "neu": False, "titel": titel, "kategorie": kategorie, "doc_id": make_doc_id("frank", titel)}
        if not da:
            try:
                _speichere(StoreReq(text=text, title=titel, category=kategorie, categories=kategorien, source="jarvis", layer="langzeit"), nur_neu=True)
                break
            except TitelVergeben:
                continue   # ein anderes Gerät war im selben Moment schneller: denselben Titel noch einmal ansehen
        titel = f"{basis} ({date.today().strftime('%d.%m.%Y')}" + (f", {versuch})" if versuch > 1 else ")")
    else:
        raise HTTPException(status_code=409, detail="Zu viele Einträge mit diesem Titel")
    return {"ok": True, "neu": True, "titel": titel, "kategorie": kategorie, "doc_id": make_doc_id("frank", titel)}


_bestand_lock = threading.Lock()
_bestand_stand: dict[str, Any] = {"marke": "", "docs": {}}
_STARTMARKE = uuid.uuid4().hex[:8]


def _bestand() -> tuple[str, dict[str, dict]]:
    """Alle Einträge, jeder einmal, samt einer Marke, die sich mit jeder Änderung ändert. Bis dahin kommt alles aus dem Speicher (bei Franks Bestand
    unter einem halben Megabyte Text). Lädt Qdrant nach einem Neustart noch, käme still nur ein Teil: dann lieber ein Fehler als falsche Zahlen."""
    _require_store()
    with _bestand_lock:
        with _bm25_lock:
            marke = f"{_STARTMARKE}-{_bm25_generation}"
        if _bestand_stand["marke"] == marke:
            return marke, _bestand_stand["docs"]
        if not _qdrant_bereit():
            raise HTTPException(status_code=503, detail="Cortex startet gerade, gleich ist alles wieder da")
        docs: dict[str, dict] = {}
        for p in _scroll(Filter(must=[FieldCondition(key="user_id", match=MatchValue(value="frank")), FieldCondition(key="chunk_index", match=MatchValue(value=0))]),
                         with_payload=["doc_id", "title", "category", "categories", "created_at", "updated_at", "inhalt_am", "source", "full_text"]):
            kats = cats_from_payload(p.payload)
            if kats and all(is_overview_total_excluded(k) for k in kats):
                continue          # Gesprächsprotokolle und Fehlerakten zählt auch die Cortex-Übersicht nicht als Einträge
            docs.setdefault(p.payload.get("doc_id"), p.payload)
        _bestand_stand.update(marke=marke, docs=docs)
        return marke, docs


@app.post("/kontext/eintraege", dependencies=[Depends(require_jarvis)])
def kontext_eintraege(req: KontextEintraegeReq) -> dict:
    """Alle Einträge, die neuesten zuerst: Titel, Kategorien, Zeiten und Anfang des Textes. Mit [suche] nur die, in denen alle Wörter vorkommen,
    mit [von]/[bis] nur die, die in diesen Tagen angelegt oder zuletzt geändert wurden. Nur lesend."""
    worte = unicodedata.normalize("NFC", req.suche).casefold().split()
    gte, lte = local_day_bounds(req.von.strip() or None, req.bis.strip() or None)
    if (req.von.strip() and gte is None) or (req.bis.strip() and lte is None):
        raise HTTPException(status_code=422, detail="Der Tag muss als JJJJ-MM-TT kommen und es muss ihn geben.")
    aus = []
    for did, pl in _bestand()[1].items():
        kats, titel = cats_from_payload(pl), pl.get("title") or ""
        if worte:
            heu = unicodedata.normalize("NFC", " ".join([titel, *kats, pl.get("full_text") or ""])).casefold()
            if not all(w in heu for w in worte):
                continue
        if (gte or lte) and not any(_created_in_bounds(z, gte, lte) for z in (pl.get("created_at") or "", inhalt_am(pl))):
            continue
        aus.append({"id": did, "titel": titel, "kategorien": kats, "technik": _ist_technik(kats), "stand": inhalt_am(pl), "angelegt": pl.get("created_at") or "",
                    "auszug": " ".join((pl.get("full_text") or "")[:400].split())[:160]})
    aus.sort(key=lambda e: e["stand"], reverse=True)
    return {"ok": True, "eintraege": aus}


class KontextBestandReq(BaseModel):
    marke: str = Field(default="", max_length=60, description="Marke des letzten Abrufs; ist sie noch aktuell, kommt nur gleich=true")


@app.post("/kontext/bestand", dependencies=[Depends(require_jarvis)])
def kontext_bestand(req: KontextBestandReq) -> dict:
    """Der ganze Bestand samt Text für den Zwischenspeicher der Jarvis-Apps, die neuesten zuerst. Ohne Änderung seit [marke] antwortet er in Millisekunden."""
    marke, docs = _bestand()
    if req.marke == marke:
        return {"ok": True, "marke": marke, "gleich": True}
    zahl = ZS.zahlen()
    aus = [{"id": did, "titel": pl.get("title") or "", "kategorien": cats_from_payload(pl), "technik": _ist_technik(cats_from_payload(pl)), "angelegt": pl.get("created_at") or "",
            "geaendert": inhalt_am(pl), "fassung": pl.get("updated_at") or "", "aenderungen": zahl.get(did, 0), "text": pl.get("full_text") or ""} for did, pl in docs.items()]
    aus.sort(key=lambda e: e["geaendert"], reverse=True)
    return {"ok": True, "marke": marke, "gleich": False, "eintraege": aus}


class KontextZeitstrahlReq(BaseModel):
    id: str = Field(default="", max_length=80)
    titel: str = Field(default="", max_length=400)
    voll: bool = Field(default=False, description="true = zu jedem Ereignis auch die vollen Texte davor und danach")


@app.post("/kontext/zeitstrahl", dependencies=[Depends(require_jarvis)])
def kontext_zeitstrahl(req: KontextZeitstrahlReq) -> dict:
    """Die ganze Geschichte eines Eintrags: angelegt, was wann dazukam, sich änderte oder ersetzt wurde, und was heute gilt. Auch für Gelöschtes."""
    _require_store()
    doc_id = req.id.strip()
    if not doc_id:
        if not req.titel.strip():
            raise HTTPException(status_code=422, detail="Welcher Eintrag? Der Titel fehlt.")
        gefunden = resolve_title("frank", req.titel.strip())
        doc_id = gefunden[1] if gefunden else make_doc_id("frank", req.titel)
        if not gefunden and not ZS.verlauf(doc_id):
            treffer, nah = finde_gemeinten("frank", req.titel)
            if treffer:
                doc_id = treffer[1]
            elif nah:
                raise HTTPException(status_code=404, detail=f"Zu „{req.titel}“ gibt es keinen Eintrag. Infrage kommen: {', '.join(f'„{t}“' for t in nah)}.")
    da = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id)), FieldCondition(key="user_id", match=MatchValue(value="frank"))]), limit=1)
    ereignisse = ZS.verlauf(doc_id, req.voll)
    if not da and not ereignisse:
        raise HTTPException(status_code=404, detail=f"Zu „{req.titel or req.id}“ gibt es keinen Eintrag und keinen Zeitstrahl.")
    pl = da[0].payload if da else {}
    angelegt = pl.get("created_at") or next((e["angelegt"] for e in ereignisse if e["angelegt"]), "")
    zuletzt = inhalt_am(pl) or next((e["vorher_seit"] for e in reversed(ereignisse) if e["art"] == "geloescht"), "") or angelegt
    alle = geschichte(angelegt, zuletzt, ereignisse)
    for e in alle:
        e["wann"], e["wort"], e["herkunft"] = zeit_text(e["zeit"]), wort(e), herkunft(e)
    return {"ok": True, "id": doc_id, "titel": pl.get("title") or ereignisse[-1]["titel"], "geloescht": not da, "angelegt": angelegt, "geaendert": inhalt_am(pl), "text": pl.get("full_text") or "",
            "ereignisse": alle, "fruehere": ZS.fruehere(doc_id)}


class KontextEreignisseReq(BaseModel):
    von: str = Field(default="", max_length=10, description="Ab diesem Tag (JJJJ-MM-TT, Berliner Zeit)")
    bis: str = Field(default="", max_length=10)
    anzahl: int = Field(default=50, ge=1, le=300)
    mit_kategorien: bool = False


@app.post("/kontext/ereignisse", dependencies=[Depends(require_jarvis)])
def kontext_ereignisse(req: KontextEreignisseReq) -> dict:
    """Was in Cortex in einem Zeitraum geschah, über alle Apps hinweg, das Neueste zuerst."""
    gte, lte = local_day_bounds(req.von.strip() or None, req.bis.strip() or None)
    if (req.von.strip() and gte is None) or (req.bis.strip() and lte is None):
        raise HTTPException(status_code=422, detail="Der Tag muss als JJJJ-MM-TT kommen und es muss ihn geben.")
    aus = ZS.ereignisse(gte or "", (lte or "").replace("Z", ".999Z"), req.anzahl, not req.mit_kategorien)
    for e in aus:
        e["wann"], e["wort"], e["herkunft"] = zeit_text(e["zeit"]), wort(e), herkunft(e)
    return {"ok": True, "ereignisse": aus}


@app.get("/zeitstrahl/ereignis", dependencies=[Depends(require_auth)])
def zeitstrahl_ereignis(nr: int) -> dict:
    """Ein Ereignis mit den vollen Texten, damit der Librarian es zurücknehmen kann."""
    e = ZS.ereignis(nr)
    if e is None:
        raise HTTPException(status_code=404, detail="Diese Änderung gibt es nicht.")
    return {"ok": True, "ereignis": e}


class HerkunftReq(BaseModel):
    doc_id: str = Field(..., min_length=1, max_length=80)
    satz: str = Field(default="", max_length=2000, description="Was Frank über die Herkunft gesagt hat; leer = er hat dasselbe noch einmal erzählt")
    von: str = Field(default="", max_length=80, description="doc_id eines Eintrags, der in diesem aufgeht: Seine Herkünfte kommen mit")


@app.post("/zeitstrahl/herkunft", dependencies=[Depends(require_auth)])
@serialized_entry_write
def zeitstrahl_herkunft(req: HerkunftReq) -> dict:
    """Vermerkt eine weitere Herkunft (Kopfzeilen X-Quelle, X-Gespraech, X-Kennung) an einem Eintrag. Text, Kategorien und Aktualität bleiben."""
    _require_store()
    def lies(doc_id: str) -> dict:
        da = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=doc_id)), FieldCondition(key="user_id", match=MatchValue(value="frank"))]), limit=1)
        if not da:
            raise HTTPException(status_code=404, detail="Diesen Eintrag gibt es nicht mehr.")
        return da[0].payload
    if req.von:
        return {"ok": True, "vermerkt": bool(_uebernimm_herkunft(lies(req.doc_id), lies(req.von)))}
    return {"ok": True, "vermerkt": _vermerke_herkunft(lies(req.doc_id), " ".join(req.satz.split()))}


class HerkunftWegReq(BaseModel):
    vorgang: str = Field(..., min_length=1, max_length=40)


@app.post("/zeitstrahl/herkunft/weg", dependencies=[Depends(require_auth)])
@serialized_entry_write
def zeitstrahl_herkunft_weg(req: HerkunftWegReq) -> dict:
    """Beim Zurücknehmen eines Zusammenlegens: die dabei übernommenen Herkünfte zählen nicht mehr."""
    return {"ok": True, "weg": ZS.vergiss_herkunft(req.vorgang)}


class ZeitstrahlUebernahmeReq(BaseModel):
    ereignisse: list[dict] = Field(default_factory=list, max_length=5000, description="Frühere Aufzeichnungen des Librarians")
    inhalt_am: dict[str, str] = Field(default_factory=dict, description="doc_id → belegter Zeitpunkt der letzten inhaltlichen Änderung")


@app.post("/zeitstrahl/uebernehmen", dependencies=[Depends(require_auth)])
@serialized_entry_write
def zeitstrahl_uebernehmen(req: ZeitstrahlUebernahmeReq) -> dict:
    """Einmalige Übernahme (scripts/zeitstrahl-uebernehmen.py): der bisherige Verlauf und die belegten Zeitpunkte. Beliebig oft wiederholbar; ändert
    weder Text noch Kategorien und überschreibt nie einen schon gesetzten Zeitpunkt."""
    _require_store()
    neu = sum(ZS.uebernimm(e) for e in sorted(req.ereignisse, key=lambda e: e["zeit"]))
    gesetzt = 0
    for did, zeit in req.inhalt_am.items():
        pts = _scroll(Filter(must=[FieldCondition(key="doc_id", match=MatchValue(value=did))]), with_payload=["inhalt_am"])
        if pts and not pts[0].payload.get("inhalt_am"):
            qc.set_payload(collection_name=COLLECTION, payload={"inhalt_am": zeit}, points=[p.id for p in pts], wait=True)
            gesetzt += 1
    _bm25_invalidate()
    checkpoint("zeitstrahl_uebernehmen", "Früherer Verlauf und belegte Zeitpunkte übernommen", ok=True, ereignisse=neu, zeitpunkte=gesetzt)
    return {"ok": True, "ereignisse": neu, "zeitpunkte": gesetzt}


@app.get("/kontext/stand", dependencies=[Depends(require_jarvis)])
def kontext_stand() -> dict:
    """Bestand für Jarvis: Gesamtzahl, Anzahl je Kategorie und neuester Eintrag. Zählt in Qdrant statt im Suchindex, der direkt nach
    einem Schreibweg noch den alten Stand zeigen kann. Nur Teil 0 je Eintrag und nur Zählfelder (wie /category-counts), rein lesend."""
    docs = _bestand()[1]
    persoenlich, je_kategorie, je_technik = 0, {}, {}
    for pl in docs.values():
        kats = cats_from_payload(pl)
        persoenlich += not _ist_technik(kats)
        # Jeder Eintrag zählt unter jeder seiner Kategorien einmal. Technische stehen in der eigenen Liste, und zwar nach Hauptteil:
        # Die Almanache haben Dutzende Unterkategorien, teils in zwei Schreibweisen.
        for ziel, namen in ((je_kategorie, {category_key(k): k for k in kats if not _ist_technik([k])} if kats else {"": "Ohne Kategorie"}),
                            (je_technik, {category_key(k.split("/")[0]): k.split("/")[0].strip() for k in kats if _ist_technik([k])})):
            for schluessel, name in namen.items():
                ziel.setdefault(schluessel, [name, 0])[1] += 1

    def liste(zahlen: dict) -> list[dict]:
        return [{"name": n, "anzahl": z} for n, z in sorted(zahlen.values(), key=lambda e: (-e[1], e[0].lower()))]

    neuester = max(docs.values(), key=lambda c: c.get("created_at") or "", default=None)
    return {"ok": True, "eintraege": len(docs), "persoenlich": persoenlich, "version": VERSION,
            "kategorien": liste(je_kategorie), "technik_kategorien": liste(je_technik),
            "neuester": {"titel": _SPIEGEL_RE.sub("", neuester.get("title") or ""), "stand": (neuester.get("created_at") or "")[:10]} if neuester else None}


@app.post("/kontext/warm", dependencies=[Depends(require_jarvis)])
def kontext_warm() -> dict:
    """Frank beginnt zu sprechen: Verbindung zu Google und Index bereitlegen, bevor die Frage kommt. Höchstens alle 45 s."""
    if time.monotonic() - _letzter_warm[0] > 45:
        _letzter_warm[0] = time.monotonic()

        def lauf() -> None:
            try:
                _guard_embed_budget(1)
                gclient.models.embed_content(model=EMBED_MODEL, contents="warm", config=genai_types.EmbedContentConfig(
                    output_dimensionality=EMBED_DIMS, http_options=genai_types.HttpOptions(timeout=10_000)))
                _bm25_index("frank", sofort=True)
            except Exception as e:  # noqa: BLE001 — nur Beschleunigung
                _log(logging.WARNING, "Kontext: Vorwärmen gescheitert", fehler=type(e).__name__)
        _KONTEXT_POOL.submit(lauf)
    return {"ok": True}


@app.get("/")
def root() -> dict:
    return {"service": "Second Brain — brain-api (1:1-Speicher)", "version": VERSION,
            "endpoints": ["/health", "/store", "/by-title", "/by-category", "/by-parent", "/by-date", "/search", "/list", "/entry", "/entry/categories", "/entry/categories/add", "/reembed-all", "/forget",
                          "/entities/upsert", "/entities/find", "/entities/list", "/entities/docs", "/entities/unlink"]}


# Nach dem Start den Stichwort-Index gleich bauen: Sonst zahlte die erste Frage nach einem Neustart den vollen Aufbau.
if init_error is None:
    threading.Timer(1.0, _bm25_warm, args=([_BM25_DEFAULT_USER],)).start()
    threading.Timer(2.0, _zeitstrahl_nachholen).start()
