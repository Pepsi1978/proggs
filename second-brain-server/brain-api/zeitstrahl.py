"""Zeitstrahl: die dauerhafte Geschichte jedes Eintrags in Cortex.

Franks Vorgabe (24.12.2026): Jeder Eintrag trägt seinen echten Speicherzeitpunkt, und jede Änderung bleibt nachvollziehbar: was wann
dazukam, geändert oder ersetzt wurde und was heute gilt. Das gilt für jede App, auch wenn sie den ganzen Eintrag neu schreibt. Deshalb
sitzt die Aufzeichnung hier, an der einzigen Stelle, durch die alle schreiben, und nicht in den Apps.

- Ein *Lauf* ist die Geschichte EINES Eintrags. Er bleibt gleich beim Umbenennen (neue doc_id), Löschen und Wiederherstellen. Wer nach dem
  Löschen unter demselben Titel neu speichert, beginnt einen neuen Lauf: Das ist eine Neuanlage, keine Ersetzung.
- Die Art einer Änderung bestimmt der Vergleich der Texte, nie die Behauptung des Aufrufers.
- Jedes Ereignis wird VOR der Änderung geschrieben (stand 0) und danach bestätigt (stand 1). Bricht der Dienst dazwischen ab, klärt
  `offene()` beim nächsten Start, was wirklich gilt.
- Jedes Ereignis trägt seine Herkunft: die App oder Oberfläche (quelle), den Chat (gespraech) und dessen Kennung. Die Art „herkunft“ hält eine weitere Herkunft fest,
  ohne dass sich am Eintrag etwas ändert.
- Erfunden wird nichts: Was vor der Aufzeichnung geschah, steht als „nicht aufgezeichnet“ da.
"""
from __future__ import annotations

import json
import os
import re
import sqlite3
import threading
import uuid
from collections import Counter
from datetime import datetime, timezone
from difflib import SequenceMatcher
from typing import Any

# Diese Arten ändern, was der Eintrag sagt. Nur sie zählen für die Aktualität.
INHALT = ("angelegt", "ergaenzt", "geaendert", "ersetzt")
WORT = {"angelegt": "angelegt", "ergaenzt": "ergänzt", "geaendert": "geändert", "ersetzt": "ersetzt", "umbenannt": "umbenannt", "kategorien": "Kategorien geändert",
        "gueltigkeit": "Gültigkeit geändert", "geloescht": "gelöscht", "wiederhergestellt": "wiederhergestellt",
        "herkunft": "Herkunft vermerkt"}
SATZ_HOECHSTENS = 2000                # Franks Satz über eine Herkunft steht nirgends sonst
STELLE_HOECHSTENS = 2000              # so viel vom Unterschied wird je Seite festgehalten; die vollen Texte stehen daneben


def jetzt() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


def _segmente(text: str) -> list[str]:
    return [s for s in (" ".join(t.split()) for t in re.split(r"(?<=[.!?])\s+|\n+", text or "")) if s]


def _worte(text: str) -> Counter:
    return Counter(re.findall(r"\w+", (text or "").casefold()))


def unterschied(alt: str, neu: str) -> tuple[str, str]:
    """Die Sätze, die wegfielen, und die, die dazukamen. Ein geänderter Satz steht auf beiden Seiten."""
    a, b = _segmente(alt), _segmente(neu)
    weg, dazu = [], []
    for op, i1, i2, j1, j2 in SequenceMatcher(None, a, b, autojunk=False).get_opcodes():
        if op in ("delete", "replace"):
            weg += a[i1:i2]
        if op in ("insert", "replace"):
            dazu += b[j1:j2]
    return " ".join(weg), " ".join(dazu)


def textart(alt: str, neu: str) -> str:
    """ergaenzt: alles Bisherige steht noch da und es kam etwas dazu. ersetzt: vom Bisherigen blieb wenig. Sonst geaendert. Leer: derselbe Text."""
    if " ".join((alt or "").split()) == " ".join((neu or "").split()):
        return ""
    a, b = _worte(alt), _worte(neu)
    weg, dazu = sum((a - b).values()), sum((b - a).values())
    anteil = weg / max(1, sum(a.values()))
    if anteil <= 0.01 and dazu > 3 * weg:
        return "ergaenzt"
    return "ersetzt" if anteil >= 0.6 else "geaendert"


def art_von(alt: "dict | None", neu: "dict | None") -> str:
    """Was zwischen zwei Ständen geschehen ist; leer = nichts, was Frank sehen müsste."""
    if alt is None:
        return "angelegt" if neu else ""
    if neu is None:
        return "geloescht"
    if (t := textart(alt["text"], neu["text"])):
        return t
    if alt["titel"] != neu["titel"]:
        return "umbenannt"
    if sorted(k.casefold() for k in alt["kategorien"]) != sorted(k.casefold() for k in neu["kategorien"]):
        return "kategorien"
    return "gueltigkeit" if (alt.get("gueltig") or "") != (neu.get("gueltig") or "") else ""


class Zeitstrahl:
    """Eine SQLite-Datei neben dem Papierkorb. Alle Aufrufe sind threadsicher."""

    def __init__(self, pfad: str):
        os.makedirs(os.path.dirname(pfad) or ".", exist_ok=True)
        self._lock = threading.RLock()
        self.beschaedigt = ""              # Name der beiseitegelegten Datei, für /health und das Protokoll
        try:
            self._oeffne(pfad)
            if (r := self._db.execute("PRAGMA quick_check").fetchone()[0]) != "ok":
                raise sqlite3.DatabaseError(r)
        except sqlite3.DatabaseError:
            # Ohne Geschichte läuft Cortex weiter, ohne Cortex läuft nichts: beiseitelegen und neu beginnen. Wiederherstellen aus cortex-daten-*.tar.gz.
            try:
                self._db.close()
            except Exception:  # noqa: BLE001
                pass
            self.beschaedigt = f"{pfad}.beschaedigt-{datetime.now(timezone.utc):%Y%m%dT%H%M%S}"
            for endung in ("", "-wal", "-shm"):
                if os.path.exists(pfad + endung):
                    os.replace(pfad + endung, self.beschaedigt + endung)
            self._oeffne(pfad)

    def _oeffne(self, pfad: str) -> None:
        self._db = sqlite3.connect(pfad, check_same_thread=False, isolation_level=None, timeout=20)
        self._db.row_factory = sqlite3.Row
        self._db.execute("PRAGMA journal_mode=WAL")
        self._db.execute("PRAGMA synchronous=FULL")
        self._db.execute("""CREATE TABLE IF NOT EXISTS ereignis(
            id INTEGER PRIMARY KEY AUTOINCREMENT, lauf TEXT NOT NULL, doc_id TEXT NOT NULL, zeit TEXT NOT NULL, art TEXT NOT NULL,
            quelle TEXT NOT NULL DEFAULT '', anlass TEXT NOT NULL DEFAULT '', vorgang TEXT NOT NULL DEFAULT '',
            titel_vorher TEXT NOT NULL DEFAULT '', titel TEXT NOT NULL DEFAULT '', text_vorher TEXT, text TEXT,
            kategorien_vorher TEXT NOT NULL DEFAULT '[]', kategorien TEXT NOT NULL DEFAULT '[]', weg TEXT NOT NULL DEFAULT '', dazu TEXT NOT NULL DEFAULT '',
            angelegt TEXT NOT NULL DEFAULT '', vorher_seit TEXT NOT NULL DEFAULT '', stand INTEGER NOT NULL DEFAULT 1)""")
        for name, felder in (("e_lauf", "lauf, id"), ("e_doc", "doc_id, id"), ("e_zeit", "zeit"), ("e_vorgang", "vorgang")):
            self._db.execute(f"CREATE INDEX IF NOT EXISTS {name} ON ereignis({felder})")
        da = {z["name"] for z in self._db.execute("PRAGMA table_info(ereignis)")}
        for feld in ("gespraech", "kennung"):                  # seit 1.44.0, bei älteren Dateien nachgerüstet
            if feld not in da:
                try:
                    self._db.execute(f"ALTER TABLE ereignis ADD COLUMN {feld} TEXT NOT NULL DEFAULT ''")
                except sqlite3.OperationalError as x:          # Platte voll, gesperrt: Die Datei ist heil und darf nicht als beschädigt beiseitegelegt werden
                    raise RuntimeError(f"Zeitstrahl nicht erweiterbar: {x}") from x
        # Welcher Lauf gehört zur doc_id von heute? Bei Gelöschtem bleibt die Zeile, damit ein Wiederherstellen ihn fortsetzt.
        self._db.execute("CREATE TABLE IF NOT EXISTS zuordnung(doc_id TEXT PRIMARY KEY, lauf TEXT NOT NULL, geloescht TEXT NOT NULL DEFAULT '')")

    # ------------------------------------------------------------------ schreiben

    def beginne(self, alt: "dict | None", neu: "dict | None", *, art: str = "", quelle: str = "", anlass: str = "", vorgang: str = "", lauf: str = "", zeit: str = "",
                gespraech: str = "", kennung: str = "") -> int:
        """Hält eine bevorstehende Änderung fest und liefert ihre Nummer (0 = nichts festzuhalten). Stände: {doc_id, titel, text, kategorien, angelegt,
        inhalt_am, gueltig}; text None = unbekannt. [lauf] setzt eine frühere Geschichte fort (Wiederherstellen, Umbenennen per Löschen und Neuanlegen)."""
        art = art or art_von(alt, neu)
        if not art:
            return 0
        da = neu or alt or {}
        weg, dazu = unterschied(alt["text"], neu["text"]) if alt and neu and alt.get("text") and neu.get("text") and alt["text"] != neu["text"] else ("", "")
        with self._lock:
            if not lauf and alt:
                z = self._db.execute("SELECT lauf FROM zuordnung WHERE doc_id = ? AND geloescht = ''", (alt["doc_id"],)).fetchone()
                lauf = z["lauf"] if z else ""
            lauf = lauf or uuid.uuid4().hex
            return int(self._db.execute(
                """INSERT INTO ereignis(lauf, doc_id, zeit, art, quelle, anlass, vorgang, titel_vorher, titel, text_vorher, text, kategorien_vorher, kategorien, weg, dazu, angelegt, vorher_seit, gespraech, kennung, stand)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)""",
                (lauf, da["doc_id"], zeit or jetzt(), art, quelle[:80], anlass[:SATZ_HOECHSTENS if art == "herkunft" else 300], vorgang[:40], (alt or {}).get("titel") or "", (neu or alt or {}).get("titel") or "",
                 (alt or {}).get("text"), (neu or {}).get("text"), json.dumps((alt or {}).get("kategorien") or [], ensure_ascii=False),
                 json.dumps((neu or alt or {}).get("kategorien") or [], ensure_ascii=False), weg[:STELLE_HOECHSTENS], dazu[:STELLE_HOECHSTENS],
                 da.get("angelegt") or "", (alt or {}).get("inhalt_am") or "", gespraech[:300], kennung[:300])).lastrowid or 0)

    def bestaetige(self, nr: int, alt_doc_id: str = "") -> None:
        """Die Änderung steht. Ab jetzt gehört die neue doc_id zum Lauf."""
        if not nr:
            return
        with self._lock:
            e = self._db.execute("SELECT * FROM ereignis WHERE id = ?", (nr,)).fetchone()
            if e is None:
                return
            self._db.execute("BEGIN IMMEDIATE")
            try:
                self._db.execute("UPDATE ereignis SET stand = 1 WHERE id = ?", (nr,))
                self._db.execute("INSERT INTO zuordnung(doc_id, lauf, geloescht) VALUES (?, ?, ?) ON CONFLICT(doc_id) DO UPDATE SET lauf = excluded.lauf, geloescht = excluded.geloescht",
                                 (e["doc_id"], e["lauf"], e["zeit"] if e["art"] == "geloescht" else ""))
                if alt_doc_id and alt_doc_id != e["doc_id"]:
                    self._db.execute("DELETE FROM zuordnung WHERE doc_id = ? AND lauf = ?", (alt_doc_id, e["lauf"]))
                self._db.execute("COMMIT")
            except Exception:
                self._db.execute("ROLLBACK")
                raise

    def verwerfe(self, nr: int) -> None:
        """Die Änderung kam nicht zustande."""
        if nr:
            with self._lock:
                self._db.execute("DELETE FROM ereignis WHERE id = ? AND stand = 0", (nr,))

    def technisch(self, nr: int) -> None:
        """Nur der halbe Schritt einer Änderung (stand 2): bleibt gespeichert, zählt aber nicht als Ereignis."""
        with self._lock:
            self._db.execute("UPDATE ereignis SET stand = 2 WHERE id = ?", (nr,))

    def belebe(self, nr: int) -> None:
        """Eine bestätigte Löschung ist doch nicht geschehen (Rückabwicklung): Der Eintrag gehört wieder zu seinem Lauf."""
        if nr:
            with self._lock:
                self._db.execute("UPDATE zuordnung SET geloescht = '' WHERE lauf = (SELECT lauf FROM ereignis WHERE id = ?)", (nr,))
                self.technisch(nr)

    def vergiss_herkunft(self, vorgang: str) -> int:
        """Ein Zusammenlegen ist zurückgenommen: Die dabei übernommenen Herkünfte gehören wieder nur zum anderen Eintrag."""
        with self._lock:
            return self._db.execute("UPDATE ereignis SET stand = 2 WHERE vorgang = ? AND vorgang <> '' AND art = 'herkunft' AND stand = 1", (vorgang,)).rowcount

    def lauf(self, nr: int) -> str:
        with self._lock:
            e = self._db.execute("SELECT lauf FROM ereignis WHERE id = ?", (nr,)).fetchone()
        return e["lauf"] if e else ""

    def offene(self) -> list[dict]:
        with self._lock:
            return [dict(e) for e in self._db.execute("SELECT * FROM ereignis WHERE stand = 0 ORDER BY id")]

    def lauf_von(self, doc_id: str, auch_geloescht: bool = True) -> str:
        with self._lock:
            z = self._db.execute("SELECT lauf, geloescht FROM zuordnung WHERE doc_id = ?", (doc_id,)).fetchone()
        return z["lauf"] if z and (auch_geloescht or not z["geloescht"]) else ""

    def zuletzt_geloescht(self, endung: str) -> "dict | None":
        """Der zuletzt gelöschte Eintrag, dessen Titel auf diese Kennung endet: Entropie Reductor benennt um, indem es löscht und neu speichert."""
        with self._lock:
            z = self._db.execute("""SELECT e.* FROM ereignis e JOIN zuordnung z ON z.doc_id = e.doc_id AND z.lauf = e.lauf AND z.geloescht <> ''
                                    WHERE e.art = 'geloescht' AND e.stand = 1 AND substr(e.titel, -length(?)) = ? ORDER BY e.id DESC LIMIT 1""", (endung, endung)).fetchone()
        return dict(z) if z else None

    def ereignis_loeschung(self, doc_id: str, lauf: str = "") -> "dict | None":
        """Die letzte Löschung dieses Eintrags, für das Wiederherstellen."""
        with self._lock:
            z = self._db.execute("SELECT * FROM ereignis WHERE doc_id = ? AND art = 'geloescht' AND stand = 1 AND (? = '' OR lauf = ?) ORDER BY id DESC LIMIT 1", (doc_id, lauf, lauf)).fetchone()
        return dict(z) if z else None

    def loeschung_mit_text(self, doc_id: str, text: str) -> "dict | None":
        """Die jüngste Löschung unter dieser doc_id, bei der genau dieser Text verschwand: Unter einem Titel können nacheinander mehrere Einträge gelegen haben."""
        with self._lock:
            z = self._db.execute("SELECT * FROM ereignis WHERE doc_id = ? AND art = 'geloescht' AND stand = 1 AND text_vorher = ? ORDER BY id DESC LIMIT 1", (doc_id, text)).fetchone()
        return dict(z) if z else None

    def vergiss_texte(self, doc_ids: list[str]) -> int:
        """Papierkorb geleert: Die Texte dieser gelöschten Einträge gehen endgültig, die Tatsache der Löschung mit Titel und Zeit bleibt."""
        n = 0
        with self._lock:
            for d in doc_ids:
                z = self._db.execute("SELECT lauf FROM zuordnung WHERE doc_id = ? AND geloescht <> ''", (d,)).fetchone()
                laeufe = [z["lauf"]] if z else []
                laeufe += [r["lauf"] for r in self._db.execute("SELECT lauf FROM ereignis WHERE doc_id = ? AND art = 'geloescht' AND stand = 1", (d,)) if r["lauf"] not in laeufe]
                for lauf in laeufe:
                    if self._db.execute("SELECT 1 FROM zuordnung WHERE lauf = ? AND geloescht = ''", (lauf,)).fetchone():
                        continue                                  # der Eintrag lebt wieder
                    n += self._db.execute("UPDATE ereignis SET text = NULL, text_vorher = NULL, weg = '', dazu = '', gespraech = '', kennung = '', anlass = CASE art WHEN 'herkunft' THEN '' ELSE anlass END WHERE lauf = ?", (lauf,)).rowcount
        return n

    # ------------------------------------------------------------------ lesen

    @staticmethod
    def _aus(e: sqlite3.Row, voll: bool) -> dict:
        d = {k: e[k] for k in ("id", "zeit", "art", "quelle", "anlass", "vorgang", "titel", "titel_vorher", "weg", "dazu", "angelegt", "vorher_seit", "doc_id", "gespraech", "kennung")}
        d["kategorien"], d["kategorien_vorher"] = json.loads(e["kategorien"]), json.loads(e["kategorien_vorher"])
        if voll:
            d["text"], d["text_vorher"] = e["text"], e["text_vorher"]
        return d

    def verlauf(self, doc_id: str, voll: bool = False) -> list[dict]:
        """Die Geschichte des Eintrags, der heute (oder zuletzt) unter dieser doc_id steht, älteste zuerst."""
        lauf = self.lauf_von(doc_id)
        with self._lock:
            return [self._aus(e, voll) for e in self._db.execute("SELECT * FROM ereignis WHERE lauf = ? AND stand = 1 ORDER BY zeit, id", (lauf,))] if lauf else []

    def titel_je_eintrag(self) -> list[tuple[str, str]]:
        """(doc_id von heute, Titel) für jeden Titel, unter dem ein lebender Eintrag je stand."""
        with self._lock:
            return [(z["doc_id"], z["t"]) for z in self._db.execute("""SELECT z.doc_id, e.titel AS t FROM zuordnung z JOIN ereignis e ON e.lauf = z.lauf AND e.stand = 1 WHERE z.geloescht = '' AND e.titel <> ''
                UNION SELECT z.doc_id, e.titel_vorher FROM zuordnung z JOIN ereignis e ON e.lauf = z.lauf AND e.stand = 1 WHERE z.geloescht = '' AND e.titel_vorher <> ''""")]

    def fruehere(self, doc_id: str) -> list[dict]:
        """Gelöschte Einträge, die einmal genau so hießen: Der heutige ist eine Neuanlage und führt sie nicht fort."""
        lauf = self.lauf_von(doc_id)
        with self._lock:
            return [{"titel": e["titel"], "angelegt": e["angelegt"], "geloescht": e["zeit"]} for e in self._db.execute(
                "SELECT * FROM ereignis WHERE doc_id = ? AND art = 'geloescht' AND stand = 1 AND lauf <> ? ORDER BY id", (doc_id, lauf))]

    def zahlen(self) -> dict[str, int]:
        """doc_id → Zahl der inhaltlichen Änderungen, für Listen."""
        with self._lock:
            return {z["doc_id"]: z["n"] for z in self._db.execute("""SELECT z.doc_id, COUNT(*) AS n FROM zuordnung z JOIN ereignis e ON e.lauf = z.lauf AND e.stand = 1
                                                                    WHERE z.geloescht = '' AND e.art IN ('ergaenzt', 'geaendert', 'ersetzt') GROUP BY z.doc_id""")}

    def ereignis(self, nr: int) -> "dict | None":
        with self._lock:
            e = self._db.execute("SELECT * FROM ereignis WHERE id = ? AND stand = 1", (nr,)).fetchone()
            if e is None:
                return None
            d = self._aus(e, True)
            j = self._db.execute("SELECT doc_id, geloescht FROM zuordnung WHERE lauf = ?", (e["lauf"],)).fetchone()
            d["doc_id_heute"], d["geloescht"] = (j["doc_id"], bool(j["geloescht"])) if j else ("", True)
            return d

    def ereignisse(self, von: str = "", bis: str = "", hoechstens: int = 50, ohne_kategorien: bool = True) -> list[dict]:
        """Was in einem Zeitraum geschah, das Neueste zuerst. Grenzen als UTC-Zeitpunkte."""
        wo, werte = ["stand = 1"], []
        for bedingung, wert in (("zeit >= ?", von), ("zeit <= ?", bis)):
            if wert:
                wo.append(bedingung)
                werte.append(wert)
        if ohne_kategorien:
            wo.append("art <> 'kategorien'")
        with self._lock:
            return [self._aus(e, False) for e in self._db.execute(f"SELECT * FROM ereignis WHERE {' AND '.join(wo)} ORDER BY zeit DESC, id DESC LIMIT ?", (*werte, hoechstens))]

    # ------------------------------------------------------------------ einmalige Übernahme früherer Aufzeichnungen

    def uebernimm(self, e: dict) -> bool:
        """Ein Ereignis aus dem früheren Verlauf des Librarians, mit seinem damaligen Zeitpunkt. Schon Übernommenes wird übergangen."""
        with self._lock:
            z = self._db.execute("SELECT lauf, geloescht FROM zuordnung WHERE doc_id = ?", (e["doc_id"],)).fetchone()
            # Live aufgezeichnet steht derselbe Vorgang mit Millisekunden da, nach einer Umbenennung auch unter der früheren doc_id.
            if self._db.execute("SELECT 1 FROM ereignis WHERE vorgang = ? AND (doc_id = ? OR lauf = ?) AND abs(julianday(zeit) - julianday(?)) * 86400 < 5",
                                (e["vorgang"], e["doc_id"], z["lauf"] if z else "", e["zeit"])).fetchone():
                return False
            # Nach einer Löschung unter demselben Titel neu angelegt: ein neuer Eintrag mit eigener Geschichte.
            fortgesetzt = z is not None and not (e["art"] == "angelegt" and z["geloescht"] and e["zeit"] > z["geloescht"])
            lauf = z["lauf"] if fortgesetzt else uuid.uuid4().hex
            neueste = self._db.execute("SELECT MAX(zeit) FROM ereignis WHERE lauf = ?", (lauf,)).fetchone()[0] or ""
            weg, dazu = unterschied(e["text_vorher"], e["text"]) if e.get("text_vorher") and e.get("text") else ("", "")
            self._db.execute("""INSERT INTO ereignis(lauf, doc_id, zeit, art, quelle, anlass, vorgang, titel_vorher, titel, text_vorher, text, kategorien_vorher, kategorien, weg, dazu, angelegt, vorher_seit, stand)
                                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)""",
                             (lauf, e["doc_id"], e["zeit"], e["art"], e.get("quelle") or "", e.get("anlass") or "", e["vorgang"], e.get("titel_vorher") or "", e.get("titel") or "", e.get("text_vorher"),
                              e.get("text"), json.dumps(e.get("kategorien_vorher") or [], ensure_ascii=False), json.dumps(e.get("kategorien") or [], ensure_ascii=False),
                              weg[:STELLE_HOECHSTENS], dazu[:STELLE_HOECHSTENS], e.get("angelegt") or "", e.get("vorher_seit") or ""))
            if e["zeit"] >= neueste:            # ein nachgetragenes älteres Ereignis sagt nichts über heute
                self._db.execute("INSERT INTO zuordnung(doc_id, lauf, geloescht) VALUES (?, ?, ?) ON CONFLICT(doc_id) DO UPDATE SET lauf = excluded.lauf, geloescht = excluded.geloescht",
                                 (e["doc_id"], lauf, e["zeit"] if e["art"] == "geloescht" else ""))
            return True


# ---------------------------------------------------------------------- Darstellung für Modelle

def geschichte(angelegt: str, inhalt_am: str, ereignisse: list[dict]) -> list[dict]:
    """Der vollständige Zeitstrahl eines Eintrags, älteste zuerst. Fehlt am Anfang etwas, weil es vor der Aufzeichnung geschah, steht genau das da."""
    aus = [dict(e) for e in ereignisse]
    if not any(e["art"] == "angelegt" for e in aus):
        erste = next((e for e in aus if e["art"] in ("ergaenzt", "geaendert", "ersetzt")), None)
        davor = (erste["vorher_seit"] if erste else inhalt_am) or ""
        kopf = [{"id": 0, "zeit": angelegt, "art": "angelegt", "quelle": "", "titel": "", "weg": "", "dazu": "", "hinweis": ""}]
        if davor[:19] > (angelegt or "")[:19]:
            kopf[0]["hinweis"] = "ursprünglicher Text nicht aufgezeichnet"
            kopf.append({"id": 0, "zeit": davor, "art": "geaendert", "quelle": "", "titel": "", "weg": "", "dazu": "", "hinweis": "Inhalt dieser Änderung nicht aufgezeichnet"})
        aus = kopf + aus
    return aus


def wort(e: dict) -> str:
    return "zurückgenommen" if e.get("anlass") == "Zurückgenommen" and e["art"] in INHALT else WORT.get(e["art"], e["art"])


def herkunft(e: dict) -> str:
    """Woher diese Angabe kam: „Claude-Sprachmodus, Chat „Ideen für die App“, Kennung 68f…“."""
    teile = [e.get("quelle") or "Herkunft unbekannt"]
    if e.get("gespraech"):
        teile.append(f"Chat „{e['gespraech']}“")
    if e.get("kennung"):
        teile.append(f"Kennung {e['kennung']}")
    return ", ".join(teile)


# Zu diesen Ereignissen gehört eine Herkunft, die Frank sieht.
MIT_HERKUNFT = (*INHALT, "wiederhergestellt", "herkunft")


def herkunft_satz(g: list[dict], zeit_text: Any, hoechstens: int = 6) -> str:
    """Zu jeder Fassung, woher sie kam, älteste zuerst: die Anlage immer, dazu die letzten Ergänzungen."""
    zeilen = [f"{wort(e)} {zeit_text(e['zeit'])}: {herkunft(e)}" + (f" („{e['anlass']}“)" if e["art"] == "herkunft" and e.get("anlass") else "")
              for e in g if e["art"] in MIT_HERKUNFT]
    mitte = len(zeilen) - hoechstens
    return "; ".join(zeilen if mitte <= 0 else [zeilen[0], f"{mitte} weitere dazwischen", *zeilen[mitte + 1:]])


def als_satz(e: dict, zeit_text: Any, zeichen: int) -> str:
    """„ergänzt 23.12.2026, 11:40 Uhr (dazu: „…“)“."""
    def kurz(t: str) -> str:
        t = " ".join((t or "").split())
        return t if len(t) <= zeichen else t[:zeichen - 1].rstrip() + "…"
    teile = []
    if e["art"] == "umbenannt":
        teile.append(f"vorher „{kurz(e.get('titel_vorher') or '')}“")
    if e.get("weg"):
        teile.append(f"vorher: „{kurz(e['weg'])}“")
    if e.get("dazu"):
        teile.append(f"{'dann' if e.get('weg') else 'dazu'}: „{kurz(e['dazu'])}“")
    if e.get("hinweis"):
        teile.append(e["hinweis"])
    return f"{wort(e)} {zeit_text(e['zeit'])}" + (f" ({', '.join(teile)})" if teile else "")
