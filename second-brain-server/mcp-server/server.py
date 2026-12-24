"""
sb-mcp — MCP-Server fuer Franks "zweites Gehirn" (1:1-Speicher).

Macht die brain-api (store/by-title/by-category/search/list/forget) als MCP-Werkzeuge verfuegbar,
damit Claude Code UND OpenCode das Gehirn automatisch nutzen koennen. Der Speicher ist wortwoertlich
1:1 (keine KI im Speicher) — diese Werkzeuge spiegeln genau dieses Schema.

Transport:  Streamable HTTP (Best Practice fuer Remote; NIE SSE), gebunden an die WireGuard-IP.
Sicherheit: kein oeffentlicher Port (Docker published nur an 10.8.0.1). DNS-Rebinding-Schutz SAUBER
            via TransportSecuritySettings(allowed_hosts=[10.8.0.1...]) (Almanach mcp-server.md §3.13);
            defensiver Fallback auf host=0.0.0.0, falls die SDK-API anders ausfaellt (crasht nie).
Observability-First: strukturiertes JSON-Logging auf stderr (docker logs sb-mcp), Fehler-Faenger pro
            Werkzeug (nichts stirbt still), Start-Banner, Logik-Sonde.

Plan/Doku: best-practices/second-brain/UMSETZUNGSPLAN.md
"""
# WICHTIG: KEIN "from __future__ import annotations" — das macht Annotationen zu Strings (PEP 563),
# woran FastMCP beim Tool-Registrieren scheitert (issubclass(str, Context) -> TypeError; Almanach §3.11/#16).
import json
import logging
import os
import sys
import time
import traceback
from urllib.parse import quote
from typing import Any

from datetime import datetime
from zoneinfo import ZoneInfo

import httpx
from mcp.server.fastmcp import FastMCP

VERSION = "1.4.0 (10.07.2026, 19:47 Uhr)"  # 1.4.0: Neues read-only Werkzeug get_entry_categories(doc_id) fuer den gezielten Kategorienabruf ohne Volltext. Alt: 1.3.3.
VERSION = "1.4.1 (10.07.2026, 20:55 Uhr)"  # 1.4.1 HALF-OPEN-KEEP-ALIVE-FIX (Frank-Bug 2026-07-10, intermittierende MCP-Timeouts): uvicorn-Default timeout_keep_alive=5s schloss idle Verbindungen; die FIN-Pakete gingen ueber Docker-NAT+WireGuard teils verloren -> CLI-Clients (undici-Pool in Claude Code/mcp-remote) hielten HALF-OPEN-Sockets (bewiesen: 4x ESTABLISHED am PC vs. 0 am VPS) und liefen beim naechsten Aufruf in 'socket closed unexpectedly' bzw. -32001. Fix: uvicorn direkt mit timeout_keep_alive=MCP_KEEP_ALIVE_S (Default 620s > undici keepAliveMaxTimeout 600s) starten -> der Server schliesst idle Verbindungen NIE vor dem Client (Standard-Regel Server-KA > Client-KA); Fallback auf mcp.run() falls die SDK-App-API sich aendert. Alt: 1.4.0.
VERSION = "1.4.2 (13.07.2026, 13:24 Uhr)"  # 1.4.2: remember blockiert die entfernte Kategorie bugfixes samt Unterpfaden deterministisch. Alt: 1.4.1.
VERSION = "1.4.3 (14.07.2026, 13:08 Uhr)"  # 1.4.3 TRACEBACK-FIX: _log() versenkte exc_info im **ctx (ging nie an log.log) -> der 'trace'-Zweig im JsonFormatter blieb tot, Fehler-Logs (remember/recall/... except mit exc_info=True) hatten NIE einen Stacktrace. Jetzt exc_info=ctx.pop('exc_info', None) und an log.log durchgereicht. Alt: 1.4.2.
VERSION = "1.5.0 (22.12.2026, 17:52 Uhr)"  # 1.5.0: Neues Werkzeug edit_memory(title, old_text, new_text): ändert genau eine Textstelle eines bestehenden Eintrags (über den Librarian, mit Verlauf und Nachlesen). Alt: 1.4.3.
VERSION = "1.6.0 (24.12.2026, 11:01 Uhr)"  # 1.6.0: Zeitstrahl. Alle Treffer nennen Erstellung, Stand und Entwicklung, NEU memory_timeline, forget löscht in den Papierkorb. Alt: 1.5.0.
VERSION = "1.7.0 (24.12.2026, 15:18 Uhr)"  # 1.7.0: remember und edit_memory nehmen die Herkunft an (quelle, chat_titel, chat_kennung), alle Treffer zeigen sie.
VERSION = "1.7.1 (24.12.2026, 15:30 Uhr)"  # 1.7.1 (Review): Quelle begrenzt, eigene App nicht als fremd.
VERSION = "1.8.0 (24.12.2026, 19:44 Uhr)"  # 1.8.0: get_by_title findet Einträge auch ohne den „Stand …“ im Titel und unter einem früheren Titel.
VERSION = "1.8.1 (24.12.2026, 19:51 Uhr)"  # 1.8.1 (Review): get_by_title sagt, wenn der Eintrag anders heißt als angefragt.

# ---------------------------------------------------------------------------
# Konfiguration (alles aus Umgebungsvariablen — Secrets nie im Code)
# ---------------------------------------------------------------------------
BRAIN_URL = os.getenv("BRAIN_URL", "http://brain-api:8000").rstrip("/")  # interner Compose-DNS (Service heisst brain-api)
LIBRARIAN_URL = os.getenv("LIBRARIAN_URL", "http://librarian:8004").rstrip("/")  # gezielte Änderungen mit Verlauf
SB_API_KEY = os.getenv("SB_API_KEY", "")
USER_ID = os.getenv("SB_USER_ID", "frank")
MCP_HOST = os.getenv("MCP_HOST", "0.0.0.0")
MCP_PORT = int(os.getenv("MCP_PORT", "8001"))
# Server-Keep-Alive MUSS laenger sein als jeder Client-Pool-Timeout (undici keepAliveMaxTimeout
# = 600 s in Claude Code/mcp-remote), sonst schliesst der Server idle Verbindungen zuerst und
# die Clients behalten HALF-OPEN-Sockets im Pool (FIN geht ueber Docker-NAT+WireGuard verloren)
# -> 'socket closed unexpectedly' / -32001 beim naechsten Tool-Aufruf (Vorfall 2026-07-10).
MCP_KEEP_ALIVE_S = int(os.getenv("MCP_KEEP_ALIVE_S", "620"))

# ---------------------------------------------------------------------------
# Strukturiertes JSON-Logging auf stderr (Docker captured stderr -> `docker logs sb-mcp`)
# stdout bleibt frei (bei HTTP unkritisch, aber Disziplin; Almanach §1.1).
# ---------------------------------------------------------------------------
class JsonFormatter(logging.Formatter):
    def format(self, record: logging.LogRecord) -> str:
        entry = {
            "ts": time.strftime("%Y-%m-%dT%H:%M:%S", time.gmtime(record.created)),
            "level": record.levelname,
            "module": "sb-mcp",
            "fn": record.funcName,
            "msg": record.getMessage(),
        }
        if isinstance(getattr(record, "ctx", None), dict):
            entry["ctx"] = record.ctx
        if record.exc_info:
            entry["trace"] = "".join(traceback.format_exception(*record.exc_info))
        return json.dumps(entry, ensure_ascii=False)


log = logging.getLogger("sb-mcp")
log.setLevel(logging.INFO)
_h = logging.StreamHandler(sys.stderr)
_h.setFormatter(JsonFormatter())
log.addHandler(_h)


def _log(level: int, msg: str, **ctx: Any) -> None:
    # exc_info NICHT im ctx versenken: an log.log durchreichen, damit der JsonFormatter den
    # Traceback ("trace") ausgibt (Aufrufer nutzen exc_info=True in den except-Zweigen).
    exc_info = ctx.pop("exc_info", None)
    log.log(level, msg, exc_info=exc_info, extra={"ctx": ctx} if ctx else None)


def probe(condition: bool, msg: str, **ctx: Any) -> bool:
    """Logik-Sonde: prueft eine Annahme, loggt WARN bei Verletzung, crasht NIE."""
    if not condition:
        _log(logging.WARNING, f"PROBE verletzt: {msg}", **ctx)
    return condition


probe(bool(SB_API_KEY) and len(SB_API_KEY) >= 32, "SB_API_KEY fehlt/zu kurz")

# X-Quelle: So steht jede Änderung von hier im Zeitstrahl der brain-api und in Jarvis unter „Zuletzt geändert“.
HEADERS = {"Authorization": f"Bearer {SB_API_KEY}", "Content-Type": "application/json", "X-Quelle": "Claude%20Code"}

# Ein modul-globaler httpx.Client (Performance 2026-07-02, BP fastapi §3 Client-Reuse):
# Connection-Pool + Keep-Alive statt neuem TCP-Handshake pro Tool-Aufruf. transport retries=1
# wiederholt NUR den Verbindungsaufbau (nie einen gesendeten Request) — faengt die eine stale
# Keep-Alive-Verbindung nach einem brain-api-Neustart ab. Timeouts bleiben pro Aufruf explizit.
_HTTP = httpx.Client(transport=httpx.HTTPTransport(retries=1))


def _build_mcp() -> FastMCP:
    """DNS-Rebinding-Schutz sauber via allowed_hosts (Almanach mcp-server.md §3.13): statt ihn per
    host=0.0.0.0 abzuschalten, erlauben wir die WireGuard-IP explizit -> Schutz AKTIV + VPN-Zugriff ok.
    Defensiv: faellt die SDK-API anders aus, Fallback auf host=0.0.0.0 (Security-Config crasht nie)."""
    try:
        from mcp.server.transport_security import TransportSecuritySettings
        ts = TransportSecuritySettings(
            enable_dns_rebinding_protection=True,
            allowed_hosts=[f"10.8.0.1:{MCP_PORT}", "10.8.0.1", f"127.0.0.1:{MCP_PORT}", f"localhost:{MCP_PORT}"],
        )
        m = FastMCP("second-brain", host=MCP_HOST, port=MCP_PORT, transport_security=ts,
                    stateless_http=True, json_response=True)
        _log(logging.INFO, "MCP mit TransportSecuritySettings gestartet", allowed_host=f"10.8.0.1:{MCP_PORT}")
        return m
    except Exception as e:  # noqa: BLE001 — Security-Config darf den Container NIE crashen
        _log(logging.WARNING, "TransportSecuritySettings nicht gesetzt -> Fallback host=0.0.0.0",
             err=f"{type(e).__name__}: {e}")
        return FastMCP("second-brain", host=MCP_HOST, port=MCP_PORT,
                       stateless_http=True, json_response=True)


mcp = _build_mcp()


# ---------------------------------------------------------------------------
# HTTP-Helfer gegen die brain-api (Fehler werden geloggt, NICHT verschluckt)
# ---------------------------------------------------------------------------
def _kopf(quelle: str, chat_titel: str, chat_kennung: str) -> dict:
    """Kopfzeilen mit der Herkunft. Ohne Angabe steht dort dieser Zugang (Claude Code); nennt der Aufrufer eine fremde App, bleibt sichtbar, wer das gemeldet hat."""
    q = " ".join(quelle.split())
    q = "Claude Code" if q.casefold() in "claude code" else q[:80] if "claude code" in q.casefold() else f"{q[:45]} (gemeldet von Claude Code)"
    return {**HEADERS, **{f"X-{n}": quote(" ".join(w.split())[:300]) for n, w in (("Quelle", q), ("Gespraech", chat_titel), ("Kennung", chat_kennung)) if w.strip()}}


def _post(path: str, payload: dict, kopf: "dict | None" = None) -> dict:
    r = _HTTP.post(f"{BRAIN_URL}{path}", json=payload, headers=kopf or HEADERS, timeout=120.0)
    r.raise_for_status()
    return r.json()


def _get(path: str, params: dict | None = None) -> dict:
    r = _HTTP.get(f"{BRAIN_URL}{path}", params=params, headers=HEADERS, timeout=30.0)
    r.raise_for_status()
    return r.json()


def _delete(path: str, params: dict | None = None) -> dict:
    r = _HTTP.delete(f"{BRAIN_URL}{path}", params=params, headers=HEADERS, timeout=30.0)
    r.raise_for_status()
    return r.json()


def _wann(iso: "str | None") -> str:
    """Zeitpunkte so, wie Frank sie liest: Berliner Zeit."""
    try:
        return datetime.fromisoformat((iso or "").replace("Z", "+00:00")).astimezone(ZoneInfo("Europe/Berlin")).strftime("%d.%m.%Y, %H:%M Uhr")
    except ValueError:
        return "unbekannt"


def _zeiten(it: dict) -> str:
    """Seit wann es den Eintrag gibt, wie alt sein Inhalt ist und wie er sich entwickelt hat."""
    return f"Angelegt {_wann(it.get('created_at'))}, Inhalt vom {_wann(it.get('inhalt_am') or it.get('created_at'))}." + (f" Verlauf: {it['verlauf']}." if it.get("verlauf") and it.get("inhalt_am") != it.get("created_at") else "") + (f" Herkunft: {it['herkunft']}." if it.get("herkunft") else "")


# ---------------------------------------------------------------------------
# MCP-Werkzeuge (was Claude Code / OpenCode aufrufen koennen)
# Wenige klare Workflow-Tools, snake_case (Best Practice B6/C1). Speicher ist 1:1 — kein Extrahieren.
# ---------------------------------------------------------------------------
def _is_bugfix_category(category: str) -> bool:
    root = (category or "").strip().replace("\\", "/").split("/", 1)[0].strip().casefold()
    return root == "bugfixes"


@mcp.tool()
def remember(text: str, title: str = "", category: str = "",
             quelle: str = "", chat_titel: str = "", chat_kennung: str = "") -> str:
    """Speichere einen Text WORTWOERTLICH 1:1 im zweiten Gehirn. Der Text wird unveraendert abgelegt,
    keine KI bearbeitet ihn. Optional ein Titel (gleicher Titel ERSETZT den alten Eintrag — so
    aktualisierst du z.B. 'Direktive 1') und eine Kategorie (z.B. 'mentals', 'direktiven'). Datum und Uhrzeit setzt der Server
    selbst; beim Ersetzen bleiben Erstellungszeit und jede fruehere Fassung im Zeitstrahl (memory_timeline). Deshalb kein Datum
    des Speicherns in den Text schreiben. Herkunft (nicht in den Text): quelle = App oder Oberflaeche, in der es gesagt wurde (leer =
    Claude Code), chat_titel = Titel des Gespraechs (unbekannt: 'Thema: …' in wenigen Worten), chat_kennung = Link oder Kennung, nie erfunden."""
    if _is_bugfix_category(category):
        _log(logging.WARNING, "remember blockiert", category=category, reason="bugfixes-Kategorie entfernt")
        return ("Speichern abgelehnt: Bugfixes werden ausschließlich lokal in bug-cases.jsonl, bugs/ "
                "und best-practices/ dokumentiert; die Second-Brain-Kategorie bugfixes ist gesperrt.")
    payload = {"text": text, "user_id": USER_ID, "source": "mcp"}
    if title.strip():
        payload["title"] = title.strip()
    if category.strip():
        payload["category"] = category.strip()
    try:
        data = _post("/store", payload, _kopf(quelle, chat_titel, chat_kennung))
    except Exception as e:  # noqa: BLE001 — dem Aufrufer eine klare Meldung geben
        _log(logging.ERROR, "remember fehlgeschlagen", exc_info=True)
        return f"Fehler beim Speichern: {type(e).__name__}: {e}"
    _log(logging.INFO, "remember ok", title=title or None, category=category or None,
         chars=data.get("chars"), replaced=data.get("replaced"))
    bits = []
    if data.get("title"):
        bits.append(f"Titel '{data['title']}'")
    if data.get("category"):
        bits.append(f"Kategorie '{data['category']}'")
    bits.append(f"{data.get('chars', '?')} Zeichen")
    suffix = " (stand genau so schon da, nichts geändert)" if data.get("unveraendert") else f" (bestehender Eintrag aktualisiert, angelegt {_wann(data.get('angelegt'))})" if data.get("replaced") else ""
    return f"Gespeichert 1:1: {', '.join(bits)}{suffix}."


@mcp.tool()
def edit_memory(title: str, old_text: str, new_text: str = "",
                quelle: str = "", chat_titel: str = "", chat_kennung: str = "") -> str:
    """Aendere gezielt EINE Textstelle eines bestehenden Eintrags, statt ihn mit remember neu zu schreiben: old_text wird durch
    new_text ersetzt (new_text leer = Stelle entfernen). Nur Stellen, die der Nutzer ausdruecklich genannt oder bestaetigt hat.
    Vorher mit get_by_title lesen und old_text Zeichen fuer Zeichen uebernehmen; es muss genau einmal vorkommen (beim Entfernen ein
    angrenzendes Leerzeichen mitnehmen). Titel, Kategorien und uebriger Text bleiben, es entsteht kein neuer Eintrag. Der Server
    liest danach nach; der alte Stand bleibt im Verlauf und laesst sich in Jarvis zuruecknehmen. quelle, chat_titel, chat_kennung: Herkunft wie bei remember."""
    try:
        r = _HTTP.post(f"{LIBRARIAN_URL}/jarvis/aendern", json={"titel": title, "alt": old_text, "neu": new_text}, headers=_kopf(quelle, chat_titel, chat_kennung), timeout=200.0)
        data = r.json() if "json" in r.headers.get("content-type", "") else {}
        if r.status_code >= 400:
            _log(logging.WARNING, "edit_memory abgelehnt", title=title, status=r.status_code)
            grund = data.get("detail") or f"HTTP {r.status_code}"
            return f"{'Nicht geändert' if r.status_code < 500 else 'Fehler, Ausgang mit get_by_title prüfen'}: {grund}"
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "edit_memory fehlgeschlagen", exc_info=True)
        return f"Fehler, Ausgang mit get_by_title prüfen: {type(e).__name__}: {e}"
    _log(logging.INFO, "edit_memory ok", title=data.get("titel"), schon=data.get("schon"))
    kopf = "War schon geändert" if data.get("schon") else "Geändert und nachgelesen"
    return f"{kopf}: „{data.get('titel')}“ [{data.get('kategorie')}].\nVorher: {data.get('vorher')}\nJetzt: {data.get('nachher')}"


@mcp.tool()
def recall(query: str, limit: int = 5, category: str = "", date: str = "",
           date_from: str = "", date_to: str = "") -> str:
    """Finde per Themensuche relevante Eintraege im zweiten Gehirn. Zeigt die passendsten Treffer
    mit Titel, Relevanz, Zeitangaben (angelegt, Stand des Inhalts, letzte Aenderungen) und dem Treffer-Abschnitt.
    Das GANZE Dokument holst du mit get_by_title. Optional erst eingrenzen, dann suchen: category (nur diese
    Kategorie), date (nur dieser Tag, YYYY-MM-DD) ODER date_from/date_to (Zeitraum, YYYY-MM-DD). Ein Zeitraum
    trifft, was darin angelegt oder zuletzt inhaltlich geaendert wurde."""
    limit = max(1, min(limit, 50))
    payload: dict[str, Any] = {"query": query, "user_id": USER_ID, "limit": limit}
    if category.strip():
        payload["category"] = category.strip()
    if date.strip():
        payload["date"] = date.strip()
    if date_from.strip():
        payload["date_from"] = date_from.strip()
    if date_to.strip():
        payload["date_to"] = date_to.strip()
    try:
        data = _post("/search", payload)
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "recall fehlgeschlagen", exc_info=True)
        return f"Fehler beim Suchen: {type(e).__name__}: {e}"
    items = data.get("items", [])
    _log(logging.INFO, "recall ok", query_len=len(query), hits=len(items))
    if not items:
        return "Keine passenden Eintraege gefunden."
    lines = []
    for i, it in enumerate(items, 1):
        title = it.get("title") or "(ohne Titel)"
        score = it.get("score")
        rel = f"  (Relevanz {score:.2f})" if isinstance(score, (int, float)) else ""
        cat = f" [{it['category']}]" if it.get("category") else ""
        snippet = (it.get("match") or it.get("text") or "").strip()
        lines.append(f"{i}. {title}{cat}{rel}\n   {_zeiten(it)}\n   {snippet}")
    return "\n".join(lines) + "\n\n(Das ganze Dokument: get_by_title mit dem Titel. Widerspricht sich etwas, gilt der neuere Inhalt; die ganze Entwicklung: memory_timeline.)"


@mcp.tool()
def get_by_title(title: str) -> str:
    """Hole einen Eintrag per Titel — liefert das GANZE Dokument 1:1 (unveraendert) zurueck. Der Titel in der Antwort ist der gueltige; ihn beim Aendern oder Speichern verwenden."""
    t0 = time.monotonic()
    try:
        data = _get("/by-title", {"title": title, "user_id": USER_ID, "gemeint": True})
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "get_by_title fehlgeschlagen", exc_info=True)
        return f"Fehler beim Abrufen: {type(e).__name__}: {e}"
    if not data.get("found"):
        _log(logging.INFO, "get_by_title ok", title=title, found=False,
             ms=int((time.monotonic() - t0) * 1000))
        nah = ", ".join(f"'{t}'" for t in data.get("aehnlich") or [])
        return f"Kein Eintrag mit Titel '{title}'." + (f" Infrage kommen: {nah}." if nah else "")
    # Den ECHTEN (vom Server aufgeloesten) Titel anzeigen, nicht den evtl. verschmutzten Roh-Parameter
    # — sonst erscheint bei toleranter Aufloesung das angehaengte ' [Kategorie]' doppelt (1.16.0-Resolver).
    shown = data.get("title") or title
    cat = f" [{data['category']}]" if data.get("category") else ""
    text = data.get("text", "")
    _log(logging.INFO, "get_by_title ok", title=shown, found=True, chars=len(text),
         ms=int((time.monotonic() - t0) * 1000))
    anders = "" if shown.strip().lower() == title.strip().lower() else "(Der Eintrag heißt so, nicht wie angefragt. Zum Ändern oder Speichern diesen Titel nehmen.)\n"
    return f"{shown}{cat}\n{anders}({_zeiten(data)})\n\n{text}"


@mcp.tool()
def get_by_category(category: str) -> str:
    """Liste alle Eintraege einer Kategorie (z.B. 'mentals') — jeweils der volle Text 1:1."""
    try:
        data = _get("/by-category", {"category": category, "user_id": USER_ID})
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "get_by_category fehlgeschlagen", exc_info=True)
        return f"Fehler beim Abrufen: {type(e).__name__}: {e}"
    items = data.get("items", [])
    if not items:
        return f"Keine Eintraege in Kategorie '{category}'."
    blocks = []
    for it in items:
        title = it.get("title") or "(ohne Titel)"
        blocks.append(f"### {title}\n({_zeiten(it)})\n{it.get('text', '')}")
    return f"{len(items)} Eintrag(e) in '{category}':\n\n" + "\n\n".join(blocks)


@mcp.tool()
def get_entry_categories(doc_id: str) -> str:
    """Hole die Kategorien eines Eintrags gezielt per doc_id — ohne Volltext oder Bestandsscan.
    Liefert Primaerkategorie, alle Kategorien und die abgeleiteten Elternpfade."""
    t0 = time.monotonic()
    try:
        data = _get("/entry/categories", {"doc_id": doc_id, "user_id": USER_ID})
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "get_entry_categories fehlgeschlagen", doc_id=doc_id, exc_info=True)
        return f"Fehler beim Kategorienabruf: {type(e).__name__}: {e}"
    categories = data.get("categories") or []
    parents = data.get("parents") or []
    _log(logging.INFO, "get_entry_categories ok", doc_id=doc_id, categories=len(categories),
         ms=int((time.monotonic() - t0) * 1000))
    if not categories:
        return f"Eintrag '{doc_id}' hat keine Kategorie."
    lines = [f"Eintrag '{doc_id}' ist in {len(categories)} Kategorie(n):"]
    lines.extend(f"- {category}" for category in categories)
    lines.append(f"Primaer: {data.get('category') or categories[0]}")
    if parents:
        lines.append("Elternpfade: " + ", ".join(parents))
    return "\n".join(lines)


@mcp.tool()
def get_category_item(category: str, index: int = 1) -> str:
    """Hole EINEN Eintrag einer Kategorie per Nummer (1, 2, 3, ...) — der GANZE Text 1:1, plus die
    Gesamtzahl. So liest du eine ganze Kategorie SICHER Stueck fuer Stueck ein, OHNE einen Titel
    tippen zu muessen: rufe index=1 auf, lies in der Antwort 'X von TOTAL', dann index=2, 3, ... bis
    TOTAL. Jeder Aufruf liefert genau EINEN Eintrag (klein, nie abgeschnitten). Das ist der sichere
    Weg, eine ganze Kategorie einzulesen — z.B. die Arbeitsregeln:
    get_category_item('Programmierung/Rules', 1), dann 2, 3, ... bis total. Funktioniert fuer jedes
    Modell (eine Zahl kann man nicht falsch raten); KEIN get_by_category (das wird abgeschnitten)."""
    try:
        data = _get("/category-item", {"category": category, "index": index, "user_id": USER_ID})
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "get_category_item fehlgeschlagen", exc_info=True)
        return f"Fehler beim Abrufen: {type(e).__name__}: {e}"
    total = data.get("total", 0)
    if total == 0:
        return f"Kategorie '{category}' ist leer (keine Eintraege)."
    if not data.get("found"):
        return (f"Index {index} ausserhalb des Bereichs: '{category}' hat {total} Eintraege "
                f"(gueltig: 1 bis {total}).")
    idx = data.get("index", index)
    title = data.get("title") or "(ohne Titel)"
    text = data.get("text", "")
    if idx < total:
        nxt = (f"\n\n→ NAECHSTER Eintrag: get_category_item('{category}', {idx + 1})  "
               f"(noch {total - idx} von {total} offen).")
    else:
        nxt = f"\n\n✓ LETZTER Eintrag ({total} von {total}) — Kategorie '{category}' vollstaendig eingelesen."
    _log(logging.INFO, "get_category_item ok", category=category, index=idx, total=total)
    return f"Eintrag {idx} von {total} — '{title}' [{category}] ({_zeiten(data)}):\n\n{text}{nxt}"


@mcp.tool()
def get_by_date(date: str) -> str:
    """Liste alle Eintraege, die an einem bestimmten Tag angelegt oder zuletzt inhaltlich geaendert wurden. Datum als JJJJ-MM-TT
    (z.B. 2026-06-23). Was an dem Tag sonst geschah (auch Loeschungen und Zwischenstaende): memory_timeline mit date_from/date_to."""
    try:
        data = _get("/by-date", {"date": date, "user_id": USER_ID})
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "get_by_date fehlgeschlagen", exc_info=True)
        return f"Fehler beim Abrufen: {type(e).__name__}: {e}"
    items = data.get("items", [])
    if not items:
        return f"Keine Eintraege am {date} angelegt oder geaendert."
    lines = []
    for i, it in enumerate(items, 1):
        title = it.get("title") or "(ohne Titel)"
        cat = f" [{it['category']}]" if it.get("category") else ""
        lines.append(f"{i}. {title}{cat} — {'neu angelegt ' + _wann(it.get('created_at')) if it.get('neu') else 'geändert ' + _wann(it.get('inhalt_am'))}")
    return f"{len(items)} Eintrag(e) am {date}:\n" + "\n".join(lines)


@mcp.tool()
def memory_timeline(title: str = "", date_from: str = "", date_to: str = "") -> str:
    """Zeitstrahl des Gedaechtnisses. Mit title: die ganze Entwicklung EINES Eintrags (wann angelegt, was wann dazukam, geaendert oder
    ersetzt wurde, durch welche App) und was heute gilt, auch fuer geloeschte. Ohne title: alles, was im Zeitraum date_from bis date_to
    (JJJJ-MM-TT) geschah; ohne Zeitraum das Neueste. Nur lesend."""
    try:
        if title.strip():
            d = _post("/kontext/zeitstrahl", {"titel": title.strip()})
            zeilen = [f"- {e['wann']}: {e['wort']}" + f" ({e['herkunft']})" + (f", vorher: „{e['weg']}“" if e.get("weg") else "")
                      + (f", {'jetzt' if e.get('weg') else 'dazu'}: „{e['dazu']}“" if e.get("dazu") else "") + (f", hieß vorher „{e['titel_vorher']}“" if e["art"] == "umbenannt" else "")
                      + (f" [{e['hinweis']}]" if e.get("hinweis") else "") for e in d["ereignisse"]]
            frueher = "".join(f"\nFrüher gab es unter diesem Titel einen anderen Eintrag: angelegt {_wann(f['angelegt'])}, gelöscht {_wann(f['geloescht'])}." for f in d.get("fruehere") or [])
            heute = "Der Eintrag ist gelöscht." if d["geloescht"] else f"Heute gilt (Stand {_wann(d['geaendert'])}):\n{d['text']}"
            return f"Zeitstrahl „{d['titel']}“:\n" + "\n".join(zeilen) + frueher + "\n\n" + heute
        d = _post("/kontext/ereignisse", {"von": date_from.strip(), "bis": date_to.strip(), "anzahl": 80})
    except httpx.HTTPStatusError as e:
        return str((e.response.json() if "json" in e.response.headers.get("content-type", "") else {}).get("detail") or f"HTTP {e.response.status_code}")
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "memory_timeline fehlgeschlagen", exc_info=True)
        return f"Fehler beim Abrufen: {type(e).__name__}: {e}"
    return "\n".join(f"- {e['wann']}: „{e['titel']}“ {e['wort']} ({e['herkunft']})" + (f": {(e['dazu'] or e['weg'])[:200]}" if e["dazu"] or e["weg"] else "") for e in d["ereignisse"]) or "In diesem Zeitraum hat sich nichts geändert."


@mcp.tool()
def list_memories(limit: int = 200) -> str:
    """Liste die gespeicherten Eintraege (Titel, Kategorie, Groesse) — ohne die Volltexte (kompakt)."""
    limit = max(1, min(limit, 1000))
    try:
        data = _get("/list", {"user_id": USER_ID, "limit": limit})
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "list_memories fehlgeschlagen", exc_info=True)
        return f"Fehler beim Auflisten: {type(e).__name__}: {e}"
    items = data.get("items", [])
    if not items:
        return "Das zweite Gehirn ist noch leer."
    total = data.get("count", len(items))
    # Ladefenster-Hinweis (Frank 2026-06-26): direkt nach einem brain-api/Qdrant-Neustart kann die
    # Liste UNVOLLSTAENDIG sein, ohne dass ein Fehler auftritt. brain-api meldet das via 'ready'.
    # NUR bei explizitem False warnen (aeltere brain-api ohne Feld -> None -> keine Warnung; abwaertskompat).
    warn = ""
    if data.get("ready") is False:
        warn = ("⚠️ Das zweite Gehirn laedt gerade noch (Qdrant-Status nicht 'green') — diese Liste ist "
                "moeglicherweise UNVOLLSTAENDIG. Bitte in ein paar Sekunden erneut abrufen.\n\n")
        _log(logging.WARNING, "list_memories bei nicht-bereitem Gehirn", count=total)
    lines = []
    for i, it in enumerate(items, 1):
        title = it.get("title") or "(ohne Titel)"
        cat = f" [{it['category']}]" if it.get("category") else ""
        lines.append(f"{i}. {title}{cat} — {it.get('chars', '?')} Zeichen, Inhalt vom {_wann(it.get('inhalt_am') or it.get('created_at'))}")
    head = f"{total} Eintrag(e)" + (f" (zeige {len(items)})" if total > len(items) else "") + ":"
    return warn + head + "\n" + "\n".join(lines)


@mcp.tool()
def forget(title: str) -> str:
    """Loesche den Eintrag mit diesem Titel aus dem zweiten Gehirn, nur nach ausdruecklichem Ja des Nutzers. Er liegt danach im Papierkorb
    und laesst sich in Jarvis unter „Zuletzt geändert“ zurueckholen."""
    try:
        data = _delete("/by-title", {"title": title, "user_id": USER_ID})
    except Exception as e:  # noqa: BLE001
        _log(logging.ERROR, "forget fehlgeschlagen", exc_info=True)
        return f"Fehler beim Loeschen: {type(e).__name__}: {e}"
    if data.get("deleted"):
        return f"Geloescht: '{data.get('title') or title}' (liegt im Papierkorb, in Jarvis wiederherstellbar)."
    return f"Kein Eintrag mit Titel '{title}' (nichts geloescht)."


@mcp.tool()
def brain_health() -> str:
    """Pruefe den Zustand des zweiten Gehirns (Verbindung, Anzahl Eintraege, Embedding-Modell)."""
    try:
        data = _get("/health")
    except Exception as e:  # noqa: BLE001
        return f"Gehirn nicht erreichbar: {type(e).__name__}: {e}"
    return json.dumps(data, ensure_ascii=False, indent=2)


# ---------------------------------------------------------------------------
# Start
# ---------------------------------------------------------------------------
if __name__ == "__main__":
    _log(logging.INFO, "sb-mcp startet", version=VERSION, brain_url=BRAIN_URL,
         host=MCP_HOST, port=MCP_PORT, user=USER_ID, keep_alive_s=MCP_KEEP_ALIVE_S)
    try:
        # uvicorn direkt statt mcp.run(): identische App (streamable_http_app inkl. Lifespan/
        # Session-Manager), aber mit kontrolliertem timeout_keep_alive (Default 5 s war die
        # Ursache der Half-Open-Sockets, siehe MCP_KEEP_ALIVE_S oben).
        import uvicorn
        uvicorn.run(mcp.streamable_http_app(), host=MCP_HOST, port=MCP_PORT,
                    timeout_keep_alive=MCP_KEEP_ALIVE_S)
    except (ImportError, AttributeError) as e:
        # Fallback: sollte die SDK-/uvicorn-API sich aendern, bleibt der Server FUNKTIONSFAEHIG
        # (nur wieder mit kurzem Keep-Alive) statt gar nicht zu starten.
        _log(logging.ERROR, "uvicorn-Direktstart fehlgeschlagen -> Fallback mcp.run()",
             err=f"{type(e).__name__}: {e}")
        mcp.run(transport="streamable-http")
