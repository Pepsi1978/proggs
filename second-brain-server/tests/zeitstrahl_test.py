"""Zeitgedächtnis Ende zu Ende: die echte brain-api (Qdrant im Arbeitsspeicher) und darüber der echte Librarian, wie Jarvis, Claude und das Dashboard sie rufen.

Aufruf: uv run -q --with fastapi --with pydantic --with httpx --with qdrant-client --with google-genai --with tzdata python tests/zeitstrahl_test.py
Kein Netz, kein Modell, keine echten Einträge.
"""
import hashlib, json, os, re, sys, tempfile, time, types, warnings
from pathlib import Path

warnings.filterwarnings("ignore")
WURZEL = Path(__file__).resolve().parents[1]
ORDNER = tempfile.mkdtemp()
os.environ.update(SB_API_KEY="k" * 40, SB_JARVIS_KEY="j" * 40, GEMINI_API_KEY="x", QDRANT_API_KEY="x", SB_DATA_DIR=ORDNER + "/brain", SB_LOG_PATH=ORDNER + "/b.jsonl", SB_LOG_LEVEL="CRITICAL",
                  SB_EMBED_DIMS="768", QDRANT_URL="http://127.0.0.1:9", LIB_DATA_DIR=ORDNER + "/lib", LIB_LOG_PATH=ORDNER + "/l.jsonl", LIB_LOG_LEVEL="CRITICAL",
                  BRAIN_URL="http://brain-api:8000", AGENT_URL="http://agent:8002")
os.makedirs(ORDNER + "/lib", exist_ok=True)
from fastapi.testclient import TestClient
from qdrant_client import QdrantClient
from qdrant_client.models import Distance, VectorParams

sys.path.insert(0, str(WURZEL / "brain-api"))
import app as B                                                  # noqa: E402

B.qc, B.gclient, B.init_error = QdrantClient(":memory:"), object(), None
for c in (B.COLLECTION, B.ENTITY_COLLECTION):
    B.qc.create_collection(c, vectors_config=VectorParams(size=768, distance=Distance.COSINE))


def vektor(text):
    v = [0.001] * 768
    for w in re.findall(r"\w+", text.casefold()):
        v[int(hashlib.md5(w.encode()).hexdigest(), 16) % 768] += 1.0
    return v


B.embed_many = lambda texte, art: [vektor(t) for t in texte]
B.embed = lambda t, art: vektor(t)
B._frage_vektor_schnell = vektor
UHR = [0]                                                        # Sekunden, um die die Uhr des Servers vorgeht
echt = B.datetime


class Uhr(echt):
    @classmethod
    def now(cls, tz=None):
        return echt.fromtimestamp(time.time() + UHR[0], tz)


B.datetime = Uhr
import zeitstrahl as Z                                           # noqa: E402
Z.datetime = Uhr
BRAIN = TestClient(B.app, raise_server_exceptions=False)
sys.modules.pop("app")
sys.path.insert(0, str(WURZEL / "librarian"))
import app as L                                                  # noqa: E402
G = L.gedaechtnis
G.datetime = Uhr
L.datetime = Uhr


class Weiche:
    """Statt des Netzes: brain-api im selben Prozess, vom Agenten nur die Kategorienliste."""
    def request(self, m, url, **k):
        k.pop("timeout", None)
        if url.startswith("http://brain-api:8000"):
            r = BRAIN.request(m, url[len("http://brain-api:8000"):], **k)
            return L.httpx.Response(r.status_code, content=r.content, headers={"content-type": "application/json"}, request=L.httpx.Request(m, url))
        return L.httpx.Response(200, json={"categories": []}, request=L.httpx.Request(m, url))
    def __getattr__(self, m):
        return lambda url, **k: self.request(m.upper(), url, **k)


L._HTTP = Weiche()
URTEIL = []
G._frag = lambda system, user, **k: URTEIL.pop(0)
JARVIS = TestClient(L.app, raise_server_exceptions=False)
V, J = {"Authorization": "Bearer " + "k" * 40}, {"Authorization": "Bearer " + "j" * 40}


def b(m, weg, erwartet=200, quelle="", **k):
    r = BRAIN.request(m, weg, headers={**V, **({"X-Quelle": quelle} if quelle else {})}, **k)
    assert r.status_code == erwartet, (weg, r.status_code, r.text[:300])
    return r.json()


def j(weg, daten=None, erwartet=200, quelle="Jarvis%20Handy"):
    ziel, m = (BRAIN if weg.startswith("/kontext") else JARVIS), ("GET" if daten is None else "POST")
    r = ziel.request(m, weg, headers={**J, "X-Quelle": quelle}, **({} if daten is None else {"json": daten}))
    assert r.status_code == erwartet, (weg, r.status_code, r.text[:300])
    return r.json()


def strahl(titel): return j("/kontext/zeitstrahl", {"titel": titel, "voll": True})
def arten(titel): return [e["art"] for e in strahl(titel)["ereignisse"]]
def liste(): return [e["titel"] for e in j("/kontext/bestand", {})["eintraege"]]
def weiter(s=60): UHR[0] += s


OK = 0


def pruef(bedingung, was):
    global OK
    assert bedingung, was
    OK += 1


# 1 Anlegen: echter Zeitpunkt, Herkunft
URTEIL[:] = []
r = j("/jarvis/merken", {"text": "Frank fährt einen roten Toyota RAV4.", "titel": "Auto", "kategorien": ["Auto"]})
pruef(r["art"] == "neu", "neu")
s = strahl("Auto")
pruef([e["art"] for e in s["ereignisse"]] == ["angelegt"] and s["ereignisse"][0]["quelle"] == "Jarvis Handy", s)
angelegt = s["angelegt"]
weiter()
j("/jarvis/merken", {"text": "Frank hat zwei Katzen namens Lilli und Momo in Neuenhagen.", "titel": "Katzen", "kategorien": ["Katzen", "Persönlich"]})
pruef(liste() == ["Katzen", "Auto"], liste())

# 2 Nachtrag über eine andere App, die den GANZEN Eintrag neu schreibt (Claude Code: remember)
weiter()
r = b("POST", "/store", json={"text": "Frank fährt einen roten Toyota RAV4. Er hat ihn im Mai 2026 gekauft.", "title": "Auto", "category": "Auto", "source": "mcp"}, quelle="Claude%20Code")
pruef(r["replaced"] and r["art"] == "ergaenzt" and r["angelegt"] == angelegt, r)
s = strahl("Auto")
pruef([e["art"] for e in s["ereignisse"]] == ["angelegt", "ergaenzt"] and s["ereignisse"][1]["quelle"] == "Claude Code" and s["ereignisse"][1]["dazu"] == "Er hat ihn im Mai 2026 gekauft.", s)
pruef(s["angelegt"] == angelegt and s["geaendert"] > angelegt and liste()[0] == "Auto", "Nachtrag macht aktuell, Erstellung bleibt")

# 3 Bearbeiten von Hand, vollständig ersetzen
weiter()
e = j("/jarvis/eintrag", {"titel": "Auto"})
pruef("ergänzt" in e["verlauf"], e["verlauf"])
n = j("/jarvis/bearbeiten", {"id": e["id"], "stand": e["geaendert"], "titel": "Auto", "text": "Frank fährt einen blauen Toyota RAV4. Er hat ihn im Mai 2026 gekauft."}, quelle="Jarvis%20Mac")
weiter()
b("PUT", "/entry", json={"doc_id": n["id"], "text": "Das Auto ist verkauft, er nutzt jetzt nur noch Fahrrad und Bahn."}, quelle="Cortex-App")
s = strahl("Auto")
pruef([x["art"] for x in s["ereignisse"]] == ["angelegt", "ergaenzt", "geaendert", "ersetzt"], [x["art"] for x in s["ereignisse"]])
pruef("roten" in s["ereignisse"][2]["weg"] and "blauen" in s["ereignisse"][2]["dazu"] and s["ereignisse"][3]["text_vorher"].startswith("Frank fährt einen blauen"), "Unterschied")
pruef(s["angelegt"] == angelegt and s["text"].startswith("Das Auto ist verkauft"), "was heute gilt")

# 4 Technisches verfälscht die Aktualität nicht: Kategorien, Umbenennen einer Kategorie, Abruf, gleicher Text noch einmal, Suche
vor = strahl("Katzen")["geaendert"]
weiter()
j("/jarvis/einordnen", {"titel": "Katzen", "hinzu": ["Manu"]})
b("POST", "/rename-category", json={"old": "Manu", "new": "Familie Manu"})
b("POST", "/entries/touch", json={"doc_ids": [strahl("Katzen")["id"]]})
b("POST", "/search", json={"query": "Katzen"}); j("/kontext", {"frage": "Wie heißen die Katzen?"})
r = b("POST", "/store", json={"text": "Frank hat zwei Katzen namens Lilli und Momo in Neuenhagen.", "title": "Katzen", "category": "Katzen"})
pruef(r.get("unveraendert") is True, r)
pruef(strahl("Katzen")["geaendert"] == vor and liste() == ["Auto", "Katzen"], "Kategorien zählen nicht als Aktualität")
pruef(arten("Katzen") == ["angelegt", "kategorien", "kategorien"], arten("Katzen"))
pruef(BRAIN.get("/by-title", params={"title": "Katzen"}, headers=V).json()["categories"] == ["Katzen", "Persönlich", "Familie Manu"], "Kategorien bleiben")

# 5 Gezielt ändern, Wiederholung, Umbenennen, belegter Titel
weiter()
j("/jarvis/aendern", {"titel": "Katzen", "alt": "Lilli", "neu": "Lilly"})
pruef(j("/jarvis/aendern", {"titel": "Katzen", "alt": "Lilli", "neu": "Lilly"})["schon"], "Wiederholung")
j("/jarvis/einordnen", {"titel": "Katzen", "neuer_titel": "Manus Katzen"})
s = strahl("Manus Katzen")
pruef([x["art"] for x in s["ereignisse"]] == ["angelegt", "kategorien", "kategorien", "geaendert", "umbenannt"], [x["art"] for x in s["ereignisse"]])
b("PUT", "/entry", 409, json={"doc_id": s["id"], "text": "x y z", "title": "Auto"})
pruef("verkauft" in strahl("Auto")["text"] and strahl("Manus Katzen")["text"].startswith("Frank hat zwei"), "Umbenennen überschreibt keinen fremden Eintrag")

# 6 Ausdrücklich merken mit Abgleich durch das Modell: ersetzt und ergänzt denselben Eintrag
weiter()
URTEIL[:] = [{"urteil": "ergaenzen", "eintrag": "A", "titel": "Manus Katzen", "text": "Frank hat zwei Katzen namens Lilly und Momo in Neuenhagen. Lilly ist 2020 geboren."}]
r = j("/jarvis/merken", {"text": "Frank hat zwei Katzen namens Lilly und Momo in Neuenhagen, Lilly ist 2020 geboren.", "titel": "Manus Katzen", "kategorien": ["Katzen"]}, quelle="ChatGPT")
pruef(r["art"] == "ergaenzt" and strahl("Manus Katzen")["ereignisse"][-1]["quelle"] == "ChatGPT", r)

# 7 Suche und automatischer Kontext liefern die Zeit mit
t = j("/kontext", {"frage": "Frank Katzen Lilly Momo Neuenhagen", "strenge": "grosszuegig"})["treffer"][0]
pruef("Uhr" in t["stand"] and "Uhr" in t["angelegt"] and "2020 geboren" in t["verlauf"] and "angelegt" in t["verlauf"], t)
t = b("POST", "/search", json={"query": "Lilly Momo", "limit": 1})["items"][0]
pruef(t["verlauf"] and t["inhalt_am"] > t["created_at"], t)
tag = echt.fromtimestamp(time.time() + UHR[0], B._LOCAL_TZ).strftime("%Y-%m-%d")
pruef(len(b("GET", "/by-date", params={"date": tag})["items"]) >= 1 and j("/kontext/ereignisse", {"von": tag})["ereignisse"], "nach Tag")
pruef(b("POST", "/search", json={"query": "Lilly", "date_from": tag})["count"] >= 1, "Suche im Zeitraum")

# 8 Löschen ist keine Ersetzung: Papierkorb auf jedem Weg, Neuanlage unter demselben Titel beginnt neu
weiter()
b("DELETE", "/by-title", params={"title": "Auto"}, quelle="Claude%20Code")
pruef(any(x["title"] == "Auto" and x["created_at"] == angelegt for x in b("GET", "/trash")["items"]), "auch Claude löscht in den Papierkorb")
pruef(strahl("Auto")["geloescht"] and arten("Auto")[-1] == "geloescht", "Gelöschtes bleibt nachlesbar")
weiter()
URTEIL[:] = []
j("/jarvis/merken", {"text": "Frank möchte 2028 ein Elektroauto kaufen, am liebsten gebraucht.", "titel": "Auto", "neu_erzwingen": True})
s = strahl("Auto")
pruef([x["art"] for x in s["ereignisse"]] == ["angelegt"] and s["angelegt"] > angelegt and s["fruehere"][0]["angelegt"] == angelegt, s)

# 9 Wiederherstellen neben einer Neuanlage: beide bleiben erhalten, die alte Zeit gilt wieder
weiter()
altid = s["id"]
b("POST", "/trash/restore", json={"doc_id": altid})
s = strahl("Auto")
pruef(s["angelegt"] == angelegt and arten("Auto") == ["angelegt", "ergaenzt", "geaendert", "ersetzt", "geloescht", "wiederhergestellt"], arten("Auto"))
pruef(any("Elektroauto" in x["text"] for x in b("GET", "/trash")["items"]), "Verdrängtes liegt im Papierkorb")
pruef(liste()[0] == "Manus Katzen", "Wiederhergestelltes ist so alt wie vorher")

# 10 Verlauf über alle Apps, Zurücknehmen auch fremder Änderungen
v = j("/jarvis/verlauf")["verlauf"]
pruef(v == sorted(v, key=lambda x: G._als_zeit(x["zeit"]), reverse=True) and any(x["quelle"] == "Cortex-App" for x in v) and any(x["quelle"] == "Claude Code" for x in v), "alle Apps")
pruef(len({(x["zeit"][:16], x["titel"], x["art"]) for x in v}) == len(v), "nichts doppelt")
fremd = next(x for x in v if x["quelle"] == "Cortex-App")
pruef(fremd["id"].startswith("z"), fremd)
j("/jarvis/zurueck", {"id": fremd["id"]})
pruef("blauen" in strahl("Auto")["text"] and next(x for x in j("/jarvis/verlauf")["verlauf"] if x["id"] == fremd["id"])["zurueck"], "fremde Änderung zurück")
pruef(j("/jarvis/zurueck", {"id": fremd["id"]})["ergebnis"].startswith("Das ist schon"), "kein zweites Mal")
j("/jarvis/zurueck", {"id": next(x for x in v if x["quelle"] == "Claude Code" and x["art"] == "ergaenzt")["id"]}, 409)

# 11 Löschen nach Kennung aus der Liste, eine Verlaufszeile, ganz zurück
weiter()
k = strahl("Manus Katzen")["id"]
r = j("/jarvis/loeschen", {"ids": [k], "nur_pruefen": True}); pruef(r["eintraege"] == ["Manus Katzen"], r)
r = j("/jarvis/loeschen", {"ids": [k]}); pruef(r["geloescht"] == ["Manus Katzen"] and "Manus Katzen" not in liste(), r)
j("/jarvis/zurueck", {"id": r["verlauf"]})
s = strahl("Manus Katzen")
pruef(s["ereignisse"][-1]["art"] == "wiederhergestellt" and "2020 geboren" in s["text"] and s["ereignisse"][0]["art"] == "angelegt" and "Manus Katzen" in liste(), arten("Manus Katzen"))

# 12 Entropie Reductor ändert durch Löschen und Neuanlegen: ein Eintrag, eine Geschichte, kein Müll im Papierkorb
b("POST", "/store", json={"text": "Ein Baumhaus bauen.", "title": "Baumhaus · EntropieReductor:ideas · 42", "category": "Ideen", "source": "entropyreductor"})
erst = strahl("Baumhaus · EntropieReductor:ideas · 42")["angelegt"]
weiter(5)
b("DELETE", "/by-title", params={"title": "Baumhaus · EntropieReductor:ideas · 42"})
b("POST", "/store", json={"text": "Ein Baumhaus bauen. Mit Rutsche.", "title": "Großes Baumhaus · EntropieReductor:ideas · 42", "category": "Ideen", "source": "entropyreductor"})
s = strahl("Großes Baumhaus · EntropieReductor:ideas · 42")
pruef([x["art"] for x in s["ereignisse"]] == ["angelegt", "ergaenzt"] and s["angelegt"] == erst and not any("Baumhaus" in x["title"] for x in b("GET", "/trash")["items"]), s)

r = BRAIN.put("/entry", headers={**V, "User-Agent": "okhttp/5.1"}, json={"doc_id": strahl("Auto")["id"], "text": strahl("Auto")["text"] + " Das Auto steht in der Garage."})
pruef(r.status_code == 200 and strahl("Auto")["ereignisse"][-1]["quelle"] == "Cortex-App", "Quelle ohne Kopfzeile")

# 13 Papierkorb leeren nimmt die Texte auch aus dem Zeitstrahl, Lebendes bleibt unberührt
b("DELETE", "/trash/all")
pruef(not B.ZS._db.execute("SELECT 1 FROM ereignis WHERE text LIKE '%Elektroauto%'").fetchone() and strahl("Auto")["ereignisse"][0]["text"], "endgültig weg")

# 14 Abbruch mitten in der Änderung: Der Rücklauf hinterlässt keine Spur, ein offenes Ereignis klärt der nächste Start
vorher = arten("Auto"); echt_upsert, n = B._upsert_batched, [0]


def kaputt(p, wait=True):
    n[0] += 1
    if n[0] == 1: raise RuntimeError("Qdrant weg")
    return echt_upsert(p, wait)


B._upsert_batched = kaputt
b("PUT", "/entry", 503, json={"doc_id": altid, "text": "Kommt nie an, weil Qdrant ausfällt."})
B._upsert_batched = echt_upsert
pruef(arten("Auto") == vorher and not B.ZS.offene(), arten("Auto"))
pl = B._scroll(B.Filter(must=[B.FieldCondition(key="doc_id", match=B.MatchValue(value=altid))]), limit=1)[0].payload
B.ZS.beginne(B._stand_von(pl), {**B._stand_von(pl), "text": "nie geschrieben"}); B._qdrant_bereit = lambda: True
B._zeitstrahl_nachholen(); pruef(not B.ZS.offene() and arten("Auto") == vorher, "offenes Ereignis geklärt")

# 15 Zwischenspeicher: gleiche Marke antwortet leer, jede Änderung macht sie ungültig
m = j("/kontext/bestand", {})["marke"]
pruef(j("/kontext/bestand", {"marke": m})["gleich"], "gleich")
j("/jarvis/einordnen", {"titel": "Auto", "hinzu": ["Fahrzeuge"]})
r = j("/kontext/bestand", {"marke": m}); pruef(not r["gleich"] and len({e["id"] for e in r["eintraege"]}) == len(r["eintraege"]), "neu und ohne Doppelte")
pruef(next(e for e in r["eintraege"] if e["titel"] == "Auto")["kategorien"][-1] == "Fahrzeuge" and j("/kontext/stand")["eintraege"] == len(r["eintraege"]), "Zahl stimmt")

# 16 Viele wechselnde Änderungen aus verschiedenen Apps: nichts geht verloren, die Reihenfolge stimmt
text = "Protokoll."
b("POST", "/store", json={"text": text, "title": "Dauerlauf", "category": "Tests"})
for i in range(12):
    weiter(); text += f" Nachtrag Nummer {i} von heute."
    if i % 3 == 0: b("POST", "/store", json={"text": text, "title": "Dauerlauf", "category": "Tests"}, quelle="Claude%20Code")
    elif i % 3 == 1: e = j("/jarvis/eintrag", {"titel": "Dauerlauf"}); j("/jarvis/bearbeiten", {"id": e["id"], "stand": e["geaendert"], "titel": "Dauerlauf", "text": text})
    else: b("PUT", "/entry", json={"doc_id": strahl("Dauerlauf")["id"], "text": text}, quelle="Cortex-App")
s = strahl("Dauerlauf")
pruef([x["art"] for x in s["ereignisse"]] == ["angelegt"] + ["ergaenzt"] * 12 and all(f"Nummer {i} " in s["ereignisse"][i + 1]["dazu"] for i in range(12)), arten("Dauerlauf"))
pruef([x["zeit"] for x in s["ereignisse"]] == sorted(x["zeit"] for x in s["ereignisse"]) and all(s["ereignisse"][i]["text"] == s["ereignisse"][i + 1]["text_vorher"] for i in range(12)), "lückenlos")

# 17 Befunde des Reviews vom 24.12.2026
b("POST", "/store", json={"text": "Heute war ein guter Tag.", "title": "24.12. · EntropieReductor:tagebuch · 7", "category": "Tagebucheinträge", "source": "entropyreductor"}, quelle="Entropie%20Reductor")
z = next(x for x in j("/jarvis/verlauf")["verlauf"] if "tagebuch" in x["titel"])
r = j("/jarvis/zurueck", {"id": z["id"]}, 409)
pruef("Entropie Reductor" in r["detail"] and strahl("24.12. · EntropieReductor:tagebuch · 7")["geloescht"] is False, "App-Eintrag bleibt")
b("POST", "/store", json={"text": "Stromtarif: 30 Cent.", "title": "Stromtarif", "category": "Finanzen"})
b("PUT", "/entry/validity", json={"doc_id": strahl("Stromtarif")["id"], "valid_until": "2026-11-30"}); weiter()
b("POST", "/store", json={"text": "Stromtarif: 27 Cent, neuer Anbieter Probestrom.", "title": "Stromtarif", "category": "Finanzen"})
pruef(any(t["titel"] == "Stromtarif" for t in j("/kontext", {"frage": "Stromtarif neuer Anbieter Probestrom Cent", "strenge": "grosszuegig"})["treffer"]), "neuer Text ist nicht abgelaufen")
b("POST", "/store", json={"text": "Alt und nie geändert.", "title": "Altbestand", "category": "Tests"}); weiter(9000)
d = strahl("Altbestand")["id"]; B.ZS._db.execute("DELETE FROM ereignis WHERE doc_id = ?", (d,)); B.ZS._db.execute("DELETE FROM zuordnung WHERE doc_id = ?", (d,))      # wie vor 1.43
b("DELETE", "/entry", params={"doc_id": d})
pruef(arten("Altbestand") == ["angelegt", "geloescht"], strahl("Altbestand")["ereignisse"])
b("POST", "/store", json={"text": "Eine Notiz zum Garten.", "title": "Garten", "category": "Wohnung"}); weiter()
b("POST", "/store", json={"text": "Eine Notiz zum Garten. Mit Teich.", "title": "Garten", "categories": ["Wohnung", "Hobbys"]}, quelle="Claude%20Code")
j("/jarvis/zurueck", {"id": next(x for x in j("/jarvis/verlauf")["verlauf"] if x["titel"] == "Garten" and x["art"] == "ergaenzt")["id"]})
e = b("GET", "/by-title", params={"title": "Garten"}); pruef(e["categories"] == ["Wohnung"] and e["text"] == "Eine Notiz zum Garten.", e["categories"])
b("PUT", "/entry", json={"doc_id": e["doc_id"], "text": e["text"], "title": "Mein Garten"}); weiter()
b("POST", "/store", json={"text": "Ganz anderer Garten.", "title": "Garten", "category": "Wohnung"})
r = j("/jarvis/zurueck", {"id": next(x for x in j("/jarvis/verlauf")["verlauf"] if x["art"] == "umbenannt" and x["titel"] == "Mein Garten")["id"]}, 409)
pruef("anderer Eintrag" in r["detail"], r)
b("POST", "/store", json={"text": "Fahrrad A, das alte.", "title": "Fahrrad", "category": "Geräte"}); alt_an = strahl("Fahrrad")["angelegt"]; weiter()
b("DELETE", "/by-title", params={"title": "Fahrrad"}, quelle="Claude%20Code"); weiter()
b("POST", "/store", json={"text": "Rad B, ein ganz neues Lastenrad.", "title": "Fahrrad", "category": "Geräte"}); weiter()
b("DELETE", "/by-title", params={"title": "Fahrrad"}, quelle="Claude%20Code"); weiter()
aelteste = [x for x in j("/jarvis/verlauf")["verlauf"] if x["titel"] == "Fahrrad" and x["art"] == "entfernt"][-1]
j("/jarvis/zurueck", {"id": aelteste["id"]})
pruef(strahl("Fahrrad")["text"] == "Fahrrad A, das alte." and strahl("Fahrrad")["angelegt"] == alt_an and any("Lastenrad" in x["text"] for x in b("GET", "/trash")["items"]), strahl("Fahrrad"))
e = b("GET", "/by-title", params={"title": "Auto"}); um = list(reversed(e["categories"]))
b("PUT", "/entry", json={"doc_id": e["doc_id"], "text": e["text"], "categories": um}); pruef(b("GET", "/by-title", params={"title": "Auto"})["categories"] == um, "Hauptkategorie gewechselt")
vorher = [(x["id"], x["art"]) for x in strahl("Manus Katzen")["ereignisse"]]
uebernahme = [{"zeit": x["zeit"][:19] + ".000Z", "art": x["art"], "doc_id": strahl("Manus Katzen")["id"], "vorgang": x["vorgang"], "titel": x["titel"], "text": x["text"], "text_vorher": x["text_vorher"]} for x in strahl("Manus Katzen")["ereignisse"] if x["vorgang"]]
r = b("POST", "/zeitstrahl/uebernehmen", json={"ereignisse": uebernahme + [{"zeit": "2026-01-01T10:00:00.000Z", "art": "geloescht", "doc_id": strahl("Manus Katzen")["id"], "vorgang": "alt1", "titel": "Manus Katzen", "text_vorher": "x"}]})
pruef(r["ereignisse"] == 1 and not strahl("Manus Katzen")["geloescht"] and B.ZS.lauf_von(strahl("Manus Katzen")["id"], auch_geloescht=False), "zweite Übernahme verdoppelt nichts, Lebendes bleibt lebend")
kaputt_pfad = ORDNER + "/kaputt.db"; open(kaputt_pfad, "wb").write(b"SQLite format 3\0" + b"x" * 5000)
k = B.Zeitstrahl(kaputt_pfad); pruef(k.beschaedigt and os.path.exists(k.beschaedigt) and k.beginne(None, {"doc_id": "t_1", "titel": "a", "text": "b", "kategorien": []}) == 1, "beschädigte Datei legt nichts lahm")
# ---- Herkunft: App, Zeit, Chat und Kennung zu jeder Fassung
from urllib.parse import quote as q                              # noqa: E402
def aus_chat(weg, daten, app, chat="", kennung=""):
    r = JARVIS.request("POST", weg, headers={**J, "X-Quelle": q(app), **({"X-Gespraech": q(chat)} if chat else {}), **({"X-Kennung": q(kennung)} if kennung else {})}, json=daten)
    assert r.status_code == 200, r.text[:300]
    return r.json()
def suche(frage): return next(t for t in j("/kontext", {"frage": frage, "strenge": "grosszuegig", "zeichen": 2000})["treffer"] if t["titel"] == "Schlaflabor Idee")
aus_chat("/jarvis/merken", {"text": "Frank möchte ein Schlaflabor im Keller bauen.", "titel": "Schlaflabor Idee", "neu_erzwingen": True}, "Claude-Sprachmodus", "Bessere Nächte „Teil 2“", "chat-1"); weiter()
h = j("/jarvis/eintrag", {"titel": "Schlaflabor Idee"})["herkunft"]
pruef(h.startswith("angelegt ") and "Uhr: Claude-Sprachmodus, Chat „Bessere Nächte „Teil 2““, Kennung chat-1" in h, h)
pruef(suche("Frank möchte ein Schlaflabor im Keller bauen")["herkunft"] == h, "Suche zeigt dieselbe Herkunft")
G._aehnliche = lambda text, hoechstens=5: [G._eintrag(strahl("Schlaflabor Idee")["id"])]      # der gemeinte Eintrag, unabhängig von den Ersatzvektoren
URTEIL.append({"urteil": "ergaenzen", "eintrag": "A", "titel": "Schlaflabor Idee", "text": "Frank möchte ein Schlaflabor im Keller bauen. Es soll 18 Grad haben."})
pruef(aus_chat("/jarvis/merken", {"text": "Das Schlaflabor im Keller soll 18 Grad haben.", "titel": "Schlaflabor Idee"}, "ChatGPT", "Raumklima")["art"] == "ergaenzt", "ergänzt"); weiter()
e = strahl("Schlaflabor Idee")["ereignisse"]
pruef([(x["quelle"], x["gespraech"]) for x in e if x["art"] in ("angelegt", "ergaenzt")] == [("Claude-Sprachmodus", "Bessere Nächte „Teil 2“"), ("ChatGPT", "Raumklima")], e)
stand = j("/jarvis/eintrag", {"titel": "Schlaflabor Idee"})
URTEIL.append({"urteil": "herkunft", "eintrag": "A", "text": "", "herkunft": {"quelle": "Claude-Chat", "gespraech": "Kellerausbau", "kennung": ""}})
r = aus_chat("/jarvis/merken", {"text": "Die Idee zum Schlaflabor stammt aus dem Claude-Chat „Kellerausbau“ vom 3. Mai.", "titel": "Schlaflabor Idee"}, "ChatGPT", "Anderes Thema"); weiter()
n = j("/jarvis/eintrag", {"titel": "Schlaflabor Idee"})
pruef(r["art"] == "bekannt" and r["herkunft"] is True and not r["neu"] and "Claude-Chat, Chat „Kellerausbau“ („Die Idee zum Schlaflabor" in n["herkunft"] and "Anderes Thema" not in n["herkunft"], (r, n["herkunft"]))
pruef((n["text"], n["inhalt_am"], n["kategorien"]) == (stand["text"], stand["inhalt_am"], stand["kategorien"]), "reine Herkunft lässt Text und Aktualität in Ruhe")
for zahl in (1, 1):                                              # dieselbe Angabe zweimal aus demselben Chat: einmal vermerkt
    URTEIL.append({"urteil": "bekannt", "eintrag": "A"})
    aus_chat("/jarvis/merken", {"text": "Frank möchte ein Schlaflabor im Keller bauen.", "titel": "Schlaflabor Idee"}, "ChatGPT", "Neujahr")
    pruef(sum(x["gespraech"] == "Neujahr" for x in strahl("Schlaflabor Idee")["ereignisse"]) == zahl, "bekannt vermerkt den Chat genau einmal")
URTEIL.append({"urteil": "bekannt", "eintrag": "A"})
aus_chat("/jarvis/merken", {"text": "Frank möchte ein Schlaflabor im Keller bauen.", "titel": "Schlaflabor Idee", "kategorien": ["Persönlich", "Kellerbau"]}, "ChatGPT", "Mit Kategorie")
pruef("Chat „Mit Kategorie“" in j("/jarvis/eintrag", {"titel": "Schlaflabor Idee"})["herkunft"], "neue Kategorie im selben Aufruf verdeckt den Chat nicht")
aehnlich_vorher, G._aehnliche = G._aehnliche, lambda text, hoechstens=5: []
vorher = liste(); lang = "Die Idee kam aus dem Claude-Chat über Schlaf. " + "Sehr genau erzählt. " * 20 + "Am 3. Mai."
URTEIL.append({"urteil": "herkunft", "eintrag": "", "herkunft": {"quelle": "Claude-Chat"}})
r = aus_chat("/jarvis/merken", {"text": lang, "titel": "Schlaflabor Idee", "kategorien": ["Falsch"]}, "ChatGPT", "Y")
e = j("/jarvis/eintrag", {"titel": "Schlaflabor Idee"})
pruef(r["herkunft"] is True and "Am 3. Mai." in e["herkunft"] and "Falsch" not in e["kategorien"] and liste() == vorher, "unähnlicher Satz findet den Eintrag über den Titel, ungekürzt, ohne Kategorie und ohne neuen Eintrag")
G._aehnliche = aehnlich_vorher; echt_vermerke = G._vermerke
def kaputt(*a, **k): raise L.httpx.HTTPStatusError("503", request=L.httpx.Request("POST", "http://x"), response=L.httpx.Response(503))
G._vermerke = kaputt; URTEIL.append({"urteil": "herkunft", "eintrag": "A", "herkunft": {}})
j("/jarvis/merken", {"text": "Die Idee kam aus einem ganz anderen Chat.", "titel": "Schlaflabor Idee"}, 409)
pruef(liste() == vorher, "scheitert der Vermerk, entsteht kein eigener Eintrag"); G._vermerke = echt_vermerke
for t, app, chat in (("Tee A", "Claude", "Tee eins"), ("Tee B", "ChatGPT", "Tee zwei")):
    aus_chat("/jarvis/merken", {"text": f"Frank trinkt morgens gern grünen Tee, Sorte {t}.", "titel": t, "neu_erzwingen": True}, app, chat, "k-" + t); weiter()
ids = [strahl(t)["id"] for t in ("Tee A", "Tee B")]
G._lege_zusammen({"doc_ids": ids, "titel": "Tee A", "text": "Frank trinkt morgens gern grünen Tee, Sorte Tee A und Sorte Tee B."}, "Test")
h = j("/jarvis/eintrag", {"titel": "Tee A"})["herkunft"]
pruef("Chat „Tee eins“, Kennung k-Tee A" in h and "Chat „Tee zwei“, Kennung k-Tee B" in h and "Tee B" not in liste(), h); weiter()
j("/jarvis/zurueck", {"id": next(x for x in j("/jarvis/verlauf")["verlauf"] if x["art"] == "zusammengelegt")["id"]})
pruef("Tee zwei" not in j("/jarvis/eintrag", {"titel": "Tee A"})["herkunft"] and "Tee zwei" in j("/jarvis/eintrag", {"titel": "Tee B"})["herkunft"], "zurückgenommen: jede Herkunft wieder an ihrem Eintrag")
b("POST", "/store", json={"text": "Ohne jede Angabe.", "title": "Nackt", "category": "Tests"})
pruef(b("GET", "/by-title", params={"title": "Nackt"})["herkunft"].endswith("Uhr: Cortex"), "ohne Angabe trägt Cortex selbst etwas ein")
d = strahl("Nackt")["id"]; B.ZS._db.execute("DELETE FROM ereignis WHERE doc_id = ?", (d,)); B.ZS._db.execute("DELETE FROM zuordnung WHERE doc_id = ?", (d,))
pruef(b("GET", "/by-title", params={"title": "Nackt"})["herkunft"].endswith("Uhr: Herkunft unbekannt"), "Altbestand: unbekannt mit bekanntem Zeitpunkt")
import sqlite3                                                   # noqa: E402
alt_db = sqlite3.connect(ORDNER + "/alt.db"); alt_db.execute("""CREATE TABLE ereignis(id INTEGER PRIMARY KEY AUTOINCREMENT, lauf TEXT NOT NULL, doc_id TEXT NOT NULL, zeit TEXT NOT NULL, art TEXT NOT NULL, quelle TEXT NOT NULL DEFAULT '',
    anlass TEXT NOT NULL DEFAULT '', vorgang TEXT NOT NULL DEFAULT '', titel_vorher TEXT NOT NULL DEFAULT '', titel TEXT NOT NULL DEFAULT '', text_vorher TEXT, text TEXT, kategorien_vorher TEXT NOT NULL DEFAULT '[]',
    kategorien TEXT NOT NULL DEFAULT '[]', weg TEXT NOT NULL DEFAULT '', dazu TEXT NOT NULL DEFAULT '', angelegt TEXT NOT NULL DEFAULT '', vorher_seit TEXT NOT NULL DEFAULT '', stand INTEGER NOT NULL DEFAULT 1)""")
alt_db.execute("INSERT INTO ereignis(lauf, doc_id, zeit, art, quelle) VALUES ('l', 'd', '2026-12-24T10:00:00.000Z', 'angelegt', 'Claude')"); alt_db.commit(); alt_db.close()
z = B.Zeitstrahl(ORDNER + "/alt.db"); pruef(not z.beschaedigt and z.ereignisse()[0]["quelle"] == "Claude" and z.ereignisse()[0]["gespraech"] == "", "Datei von vor 1.44 wird ohne Verlust erweitert")

# Titel mit wechselndem Stand (24.12.2026: ChatGPT las denselben Eintrag beim zweiten Mal ohne „, Stand …“ und scheiterte)
LIVE = "ChatGPT Live soll Cortex genauso füllen wie Claude, Stand 24.12.2026, 13:17 Uhr"
b("POST", "/store", json={"text": "Wunsch zu Cortex.", "title": LIVE, "category": "Wünsche"})
def lies(t, erwartet=200): return j("/jarvis/eintrag", {"titel": t}, erwartet)
for t in (LIVE, LIVE.split(", Stand")[0], "chatgpt live soll Cortex genauso füllen wie Claude", LIVE.split(", 13")[0], LIVE + " [Wünsche]"):
    pruef(lies(t)["titel"] == LIVE, t)
pruef(strahl(LIVE.split(", Stand")[0])["titel"] == LIVE, "Zeitstrahl ohne Stand")
kurz = LIVE.split(", Stand")[0]
pruef(not b("GET", "/by-title", params={"title": kurz})["found"] and G._titel_frei(kurz), "ohne gemeint bleibt der Abruf genau, der kurze Titel ist frei")
BRAIN.delete("/by-title", params={"title": kurz}, headers=V)
pruef(lies(LIVE)["titel"] == LIVE, "Löschen trifft nie über den kurzen Titel")
lies(LIVE.replace("13:17", "09:00"), 404); lies(LIVE.replace("24.12.2026, 13:17 Uhr", "2025"), 404); lies("ChatGPT Live soll Cortex", 404); lies(kurz + " [2026]", 404)
e = lies(LIVE); NEU = LIVE.replace("13:17", "19:13")
j("/jarvis/bearbeiten", {"id": e["id"], "stand": e["geaendert"], "titel": NEU, "text": "Wunsch zu Cortex, ergänzt."})
pruef(lies(LIVE)["titel"] == NEU and lies(kurz)["titel"] == NEU, "nach dem Umbenennen führen alter und kurzer Titel zum selben Eintrag")
r = j("/jarvis/aendern", {"titel": LIVE, "alt": "ergänzt", "neu": "erweitert"}); pruef(r["titel"] == NEU and lies(NEU)["text"].endswith("erweitert."), "gezieltes Ändern trifft ihn auch")
b("POST", "/store", json={"text": "Zweiter Stand.", "title": kurz + " (Stand Mai 2026)", "category": "Wünsche"})
r = JARVIS.post("/jarvis/eintrag", headers=J, json={"titel": kurz}); pruef(r.status_code == 404 and NEU in r.json()["detail"] and "Mai 2026" in r.json()["detail"], r.text)
for t in ("Konto-Stand 24.12.2026", "Ist-Stand 2026", "Evidenzstandard 2026", "Bericht, Stand der Technik", "Stand 2026"):
    pruef(B._ohne_stand(t) == t.lower(), t)
for t in ("Desktop-PC, Stand 2026-12-23", "Desktop-PC – Stand Dezember 2026", "Desktop-PC (Stand: 3.1.2026)", "Desktop-PC · Stand 24. Dezember 2026, 9:05 Uhr", "Desktop-PC - Stand Dez. 2026", "Desktop-PC, Stand 12/2026",
          "Desktop-PC, Stand 24.12.2026 - 13:17:05 Uhr"):
    pruef(B._ohne_stand(t) == "desktop-pc", t)
# Befunde aus dem Review: nie still zwischen mehreren wählen, nie einen anders heißenden Eintrag ändern
def neu(t): return b("POST", "/store", json={"text": f"Text zu {t}.", "title": t, "category": "Tests"})
def tauf(alt, n): e = lies(alt); j("/jarvis/bearbeiten", {"id": e["id"], "stand": e["geaendert"], "titel": n, "text": e["text"]})
def nein(t, *nennt): r = JARVIS.post("/jarvis/eintrag", headers=J, json={"titel": t}); pruef(r.status_code == 404 and all(n in r.json()["detail"] for n in nennt), (t, r.text))
neu("Rad"); tauf("Rad", "Altes Rad verkauft"); neu("Rad, Stand Mai 2026"); neu("Rad, Stand Juni 2026"); nein("Rad", "Altes Rad verkauft", "Mai", "Juni")
neu("Boot"); tauf("Boot", "Schlauchboot"); neu("Boot, Stand Mai 2026"); nein("Boot", "Schlauchboot", "Boot, Stand Mai 2026")
neu("Zelt"); tauf("Zelt", "Zelt von Papa"); pruef(lies("Zelt")["titel"] == "Zelt von Papa", "früherer Titel führt beim Lesen hin")
for weg, d in (("/jarvis/einordnen", {"titel": "Zelt", "neuer_titel": "Zeltplatz"}), ("/jarvis/aendern", {"titel": "Zelt", "alt": "Text", "neu": "Wort"})):
    r = JARVIS.post(weg, headers=J, json=d); pruef(r.status_code == 404 and "Zelt von Papa" in r.json()["detail"] and lies("Zelt von Papa")["text"] == "Text zu Zelt.", r.text)
neu("Zelt"); b("DELETE", "/by-title", params={"title": "Zelt"}); nein("Zelt", "Zelt von Papa")
neu("Konto-Stand 24.12.2026"); nein("Konto", "Erst suchen")
neu("Dach, Stand Mai 2026"); pruef(j("/jarvis/einordnen", {"titel": "Dach", "hinzu": ["Haus"]})["titel"] == "Dach, Stand Mai 2026", "ohne Stand darf eingeordnet werden")
neu("Dach, Stand Juni 2026"); r = JARVIS.post("/jarvis/loeschen", headers=J, json={"titel": ["Dach"], "nur_pruefen": True}); pruef(r.status_code == 404 and "Mai" in r.text and "Juni" in r.text, r.text)
r = BRAIN.post("/kontext/zeitstrahl", headers=J, json={"titel": "Dach"}); pruef(r.status_code == 404 and "Mai" in r.text and "Juni" in r.text, r.text)
print(f"zeitstrahl_test: {OK} Prüfungen bestanden", flush=True)
os._exit(0)
