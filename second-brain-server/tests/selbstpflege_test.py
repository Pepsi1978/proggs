"""Selbstpflege (librarian/gedaechtnis.py) gegen ein nachgebautes Gedächtnis: Nichts darf verloren gehen.

Aufruf: python -X utf8 tests/selbstpflege_test.py   (braucht fastapi, pydantic, httpx; kein Netz, kein Modell)
"""
import contextlib, contextvars, hashlib, json, logging, sys, tempfile, types
from datetime import datetime, timedelta, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "librarian"))
import httpx
import gedaechtnis as G

E, KORB, PAPIER = {}, [], {}          # aktive Einträge, Modellantworten (Warteschlange), Papierkorb
did = lambda t: "t_" + hashlib.sha1(t.encode()).hexdigest()[:12]
jetzt = lambda: datetime.now(timezone.utc).isoformat()
FEHLER = {"kategorien": False, "titel": False}
STOER_KAT = []
STOER = []                            # läuft einmal unmittelbar vor dem Schreiben (fremde Änderung)


def lege(titel, text, kats=("Persönlich",), stand=None):
    E[did(titel)] = {"doc_id": did(titel), "title": titel, "text": text, "categories": list(kats), "updated_at": stand or jetzt(), "created_at": stand or jetzt()}
    return did(titel)


def fehler404():
    r = httpx.Response(404, request=httpx.Request("GET", "http://x")); return httpx.HTTPStatusError("404", request=r.request, response=r)


def brain(m, w, daten=None, params=None):
    if w == "/by-id":
        e = E.get(params["doc_id"]); return {"found": bool(e), **(e or {})}
    if w == "/by-title":
        if FEHLER["titel"]: raise RuntimeError("weg")
        e = E.get(did(params["title"])); return {"found": bool(e), **(e or {})}
    if w == "/kontext/merken":
        t = daten["titel"]
        if did(t) in E and E[did(t)]["text"] == daten["text"]: return {"neu": False, "titel": t}
        while did(t) in E: t += " (2)"
        lege(t, daten["text"], daten.get("kategorien") or [daten["kategorie"]]); return {"neu": True, "titel": t, "doc_id": did(t)}
    if w == "/entry/categories":
        if STOER_KAT: STOER_KAT.pop()(daten["doc_id"])
        if {k.casefold() for k in daten["erwartet"]} != {k.casefold() for k in E[daten["doc_id"]]["categories"]}:
            r = httpx.Response(409, request=httpx.Request("POST", "http://x")); raise httpx.HTTPStatusError("409", request=r.request, response=r)
        E[daten["doc_id"]] = {**E[daten["doc_id"]], "categories": list(daten["categories"]), "updated_at": jetzt()}; return {"ok": True}
    if w == "/trash/restore":
        if daten["doc_id"] not in PAPIER: raise fehler404()
        E[daten["doc_id"]] = PAPIER.pop(daten["doc_id"]); return {"ok": True}
    if w == "/kontext/eintraege": return {"eintraege": [{"id": e["doc_id"], "titel": e["title"], "kategorien": list(e["categories"])} for e in E.values()]}
    if w == "/kontext/ereignisse": return {"ereignisse": []}
    raise AssertionError(w)


def update(d, text, titel=None, erwartet_stand=None):
    if STOER: STOER.pop()(d)
    if erwartet_stand is not None and E[d]["updated_at"] != erwartet_stand:
        r = httpx.Response(409, request=httpx.Request("PUT", "http://x")); raise httpx.HTTPStatusError("409", request=r.request, response=r)
    e = E.pop(d); e = {**e, "text": text, "updated_at": jetzt()}
    if titel: e["title"] = titel; e["doc_id"] = did(titel)
    E[e["doc_id"]] = e; return {"doc_id": e["doc_id"], "title": e["title"]}


def loesche(d): PAPIER[d] = E.pop(d); return {"deleted": True}
def kategorien(d, k):
    if FEHLER["kategorien"]: raise RuntimeError("503")
    E[d]["categories"] = list(k)


tmp = Path(tempfile.mkdtemp()); ST = {"finding_keys": {}}; REPS = {}
PHONE = {"tagebuch", "entropie", "mental"}
@contextlib.contextmanager
def herkunft(**k): yield
L = types.SimpleNamespace(
    HERKUNFT=contextvars.ContextVar("h", default={}), herkunft=herkunft, kopf=lambda: {}, wann=lambda iso: (iso or "")[8:10] + "." + (iso or "")[5:7] + "." + (iso or "")[:4],
    inhalt_am=lambda e: e.get("inhalt_am") or e.get("updated_at") or e.get("created_at") or "",
    DATA_DIR=tmp, TZ=timezone(timedelta(hours=1)), USER_ID="frank", httpx=httpx,
    _read_json=lambda p, d: json.loads(p.read_text("utf-8")) if p.exists() else d, _write_json=lambda p, d: p.write_text(json.dumps(d, ensure_ascii=False), "utf-8"),
    load_config=lambda: {"model": "gpt-x", "gespraech_model": "gpt-x"}, _extract_json=lambda s: s, llm=lambda *a, **k: json.dumps(KORB.pop(0)),
    brain_update=update, brain_delete=loesche, brain_set_categories=kategorien, brain_store=lambda t, ti, k, categories=None: lege(ti, t, categories or [k]),
    brain_search=lambda q, limit=5: [{**e, "dense_score": 0.9, "score": 0.9} for e in list(E.values())[:limit]],
    brain_category_counts=lambda: {k: 1 for e in E.values() for k in e["categories"]},
    _is_phone_only_category=lambda k: (k or "").split("/")[0].casefold() in PHONE, _is_worklike=lambda e: not e["category"].startswith(("Gespräche", "bugfixes")),
    _action_targets_phone_only=lambda a, i=None: False, _execute_action=lambda a, i=None: "ok", _log=lambda *a, **k: None, checkpoint=lambda *a, **k: None,
    _all_entries_with_text=lambda: {d: {**e} for d, e in E.items()}, load_state=lambda: json.loads(json.dumps(ST)), save_state=lambda s: ST.update(s),
    _mark_finding=lambda st, k, s: st.setdefault("finding_keys", {}).__setitem__(k, {"status": s}), save_report=lambda r: None,
    _collect_open_items=lambda: (REPS, [{"day": "2026-12-22", "item": i} for r in REPS.values() for i in r["items"] if i["status"] == "offen"]))
G.L, G._brain = L, brain
AB = (datetime.now(timezone.utc) - timedelta(days=1)).isoformat()      # so alt sind die Einträge, Vorschläge sind jünger


def leer(): E.clear(); PAPIER.clear(); KORB.clear(); REPS.clear(); ST["finding_keys"] = {}; FEHLER.update(kategorien=False, titel=False); [p.unlink() for p in tmp.glob("*.json")]
def vorschlag(**k): i = {"id": "i%d" % len(REPS.setdefault("r", {"items": []})["items"]), "status": "offen", "titel": "x", "beschreibung": "b", "erstellt": jetzt(), **k}; i.setdefault("key", i["id"]); REPS["r"]["items"].append(i); return i
def verlauf(): return [e for e in G._lies("verlauf.json")]
def abgelehnt(f):
    try: f()
    except G.HTTPException as e: return e.status_code
    raise AssertionError("hätte ablehnen müssen")
def pruefe(name, ok): ok = bool(ok); print(("ok   " if ok else "FEHLER ") + name); ERG.append(ok)
ERG = []

leer(); a = lege("A", "a" * 3000, stand=AB); b = lege("B", "b" * 3000, stand=AB)
i = vorschlag(task="dubletten", aktion={"typ": "merge", "doc_ids": [a, b], "titel": "A", "text": "kurz " * 300, "sicher": True}); G.autopilot()
pruefe("lange Einträge werden nie aus Auszügen zusammengelegt", len(E) == 2 and E[a]["text"] == "a" * 3000)

leer(); a = lege("A", "Frank hat A.", stand=AB); b = lege("B", "Frank hat B.", stand=AB); c = lege("C", "Frank hat C.", stand=AB)
for x, t in ((b, "Frank hat A und B."), (c, "Frank hat A und C.")): vorschlag(task="dubletten", aktion={"typ": "merge", "doc_ids": [a, x], "titel": "A", "text": t, "sicher": True})
G.autopilot(); pruefe("zweite Zusammenlegung im selben Lauf überschreibt die erste nicht", E[a]["text"] == "Frank hat A und B." and c in E)
v = verlauf()[-1]; loesche_papier = PAPIER.clear(); G.zuruecknehmen(v["id"])
pruefe("Zusammenlegen zurücknehmen, auch bei geleertem Papierkorb", E[a]["text"] == "Frank hat A." and E[b]["text"] == "Frank hat B.")

leer(); a = lege("A", "Frank hat A.", stand=AB); b = lege("B", "Frank hat B.", stand=AB); FEHLER["kategorien"] = True
vorschlag(task="dubletten", aktion={"typ": "merge", "doc_ids": [a, b], "titel": "A", "text": "Frank hat A und B.", "sicher": True}); G.autopilot()
pruefe("Folgeschritt scheitert: alter Text steht im Verlauf", any(e["vorher"] == "Frank hat A." for e in verlauf()) and b in E)

leer(); a = lege("Auto", "Frank fährt einen Toyota C-HR.", ["Gespräche"], AB); KORB += [{"fakten": [{"titel": "Auto", "text": "Frank hat einen RAV4 geleast.", "kategorie": "Auto"}]}]
G._bearbeite_gespraech({"zeit": jetzt(), "quelle": "T", "text": "x"}); pruefe("wörtliche Protokolle bleiben unberührt, die Tatsache wird trotzdem gemerkt", E[a]["text"].endswith("C-HR.") and len(E) == 2)

leer(); a = lege("A", "Alpha.", stand=AB); b = lege("B", "Beta alt.", stand=AB)
KORB += [{"urteil": "ersetzen", "eintrag": "Eintrag B", "titel": "B", "text": "Beta neu, Frank."}]; G.uebernimm({"titel": "B", "text": "Beta ist jetzt neu.", "kategorie": "Persönlich"}, "t", "m")
pruefe("„Eintrag B“ trifft B, nicht A", E[a]["text"] == "Alpha." and E[b]["text"] == "Beta neu, Frank.")
KORB += [{"urteil": "ersetzen", "eintrag": "?", "titel": "Z", "text": "Irgendwas anderes."}]; G.uebernimm({"titel": "Z", "text": "Unklare Zuordnung hier.", "kategorie": "Persönlich"}, "t", "m")
pruefe("unklare Zuordnung ändert nichts, legt neu an", E[a]["text"] == "Alpha." and did("Z") in E)
KORB += [{"urteil": "ersetzen", "eintrag": "B", "titel": "B", "text": "Beta uralt, Frank."}]; alt = (datetime.now(timezone.utc) - timedelta(days=2)).isoformat()
r = G.uebernimm({"titel": "B", "text": "Beta von vorgestern.", "kategorie": "Persönlich"}, "t", "m", alt); pruefe("nachgereichtes älteres Gespräch dreht nichts zurück", r[0] == "bekannt" and E[b]["text"] == "Beta neu, Frank.")

leer(); k = lege("Katzen", "Manu hat drei Katzen: Lilly, Paula und Viki. Paula ist die älteste.", stand=AB); M = lambda **x: G.merke_ausdruecklich(G.MerkenReq(**x))
KORB += [{"urteil": "ersetzen", "eintrag": "A", "titel": "Katzen", "text": "Manu hat drei Katzen: Lilly, Paula und Vicky. Paula ist die älteste."}]; r = M(text="Manus Katze heißt Vicky, nicht Viki.", titel="Katzen Name")
pruefe("ausdrückliche Korrektur ändert den bestehenden Eintrag, kein zweiter", len(E) == 1 and "Vicky" in E[k]["text"] and "älteste" in E[k]["text"] and r["titel"] == "Katzen" and r["neu"])
KORB += [{"urteil": "fragen", "eintrag": "A", "frage": "?"}]; r = M(text="Manu hat jetzt auch einen Hund.", titel="Hund"); pruefe("ausdrücklich Gemerktes wird nie zur Rückfrage", r["art"] == "neu" and not G._offene())
r = M(text="Manu wohnt jetzt in einer neuen Stadt.", titel="Umzug"); pruefe("Modell fällt aus: trotzdem gemerkt", r["art"] == "neu" and did("Umzug") in E)

leer(); w = lege("Wohnung", "Adresse, Vermieter. " * 100, stand=AB); KORB += [{"urteil": "fragen", "eintrag": "A", "frage": "Welche Miete stimmt?", "option_neu": "950", "option_alt": "900"}]
G.uebernimm({"titel": "Miete", "text": "Franks Miete beträgt 950 Euro.", "kategorie": "Wohnung"}, "t", "m"); f = G._offene()[0]; KORB += [{"titel": "Wohnung", "text": "Franks Miete beträgt 950 Euro."}]
G.beantworte(f["id"], 0, "", False); pruefe("neue Angabe ersetzt nie den ganzen langen Eintrag", "Vermieter" in E[w]["text"] and "950" in E[w]["text"])

leer(); a = lege("Ziel: Auto kaufen", "Frank will ein Auto kaufen.", ["Ziele"], AB); G._entferne(G._eintrag(a), "t"); v = verlauf()[-1]; lege("Ziel: Auto kaufen", "Frank will 2027 ein E-Auto.", ["Ziele"])
pruefe("Zurücknehmen überschreibt keinen neueren Eintrag gleichen Titels", abgelehnt(lambda: G.zuruecknehmen(v["id"])) == 409 and "E-Auto" in E[a]["text"])
FEHLER["titel"] = True; b = lege("Neu", "Frank mag Tee sehr.", stand=AB); G._aendere(G._eintrag(b), "Frank mag Kaffee sehr.", "Ziel: Auto kaufen", "ersetzt", "t"); pruefe("unsicherer Titel wird nicht vergeben", "E-Auto" in E[a]["text"] and "Kaffee" in E[b]["text"])

leer(); a = lege("Ziel: Schweden", "Im Sommer 2026 nach Schweden.", ["Ziele 2026"], AB); KORB += [{"entscheidung": "entfernen", "frage": "Willst du noch nach Schweden?", "antworten": []}]
vorschlag(task="veraltet", key="alt:" + a, aktion={"typ": "papierkorb", "doc_id": a}); G.autopilot(); f = G._offene()
pruefe("Ziele entfernt Cortex nie selbst, es fragt", a in E and len(f) == 1 and [o["text"] for o in f[0]["optionen"]] == ["Ja, stimmt noch", "Nein, kann weg"])
pruefe("eine gestellte Frage sperrt den Eintrag nicht für immer", ST["finding_keys"]["alt:" + a]["status"] == "abgelehnt")
KORB += [{"typ": "unklar"}]; pruefe("Unverstandenes lässt die Frage offen", abgelehnt(lambda: G.beantworte(f[0]["id"], None, "hm", False)) == 422 and len(G._offene()) == 1)
KORB += [{"typ": "auswahl", "nummer": 2}]; r = G.beantworte(f[0]["id"], None, "kann weg", False, ohne_entfernen=True); pruefe("Sprache löscht nicht ohne Bestätigung", r["entfernen"] and a in E and len(G._offene()) == 1)
KORB += [{"typ": "auswahl", "nummer": 2}]; G.beantworte(f[0]["id"], None, "kann weg", False); pruefe("freie Antwort trifft die Auswahl", a in PAPIER)

leer(); a = lege("X", "Frank hat X.", stand=AB); G._stelle_frage("k", "?", "", [{"text": "neu", "aktion": {"typ": "aendern", "doc_id": a, "text": "Frank hat X neu."}}, {"text": "alt", "aktion": {"typ": "behalten"}}], [a], "t")
n = G._aendere(G._eintrag(a), "Frank hat X, seit gestern auch in Rot.", "X Rot", "ersetzt", "t"); f = G._offene()[0]; KORB += [{"titel": "X Rot", "text": "Frank hat X neu, seit gestern auch in Rot."}]
G.beantworte(f["id"], 0, "", False); pruefe("umbenannter und geänderter Eintrag: Antwort landet beim richtigen, Ergänztes bleibt", "neu" in E[n]["text"] and "Rot" in E[n]["text"])

leer(); a = lege("A", "Frank hat A.", ["Auto"], AB); vorschlag(task="custom", aktion={"typ": "kategorie", "doc_id": a, "kategorie": "Wünsche"}); lege("W", "Frank wünscht W.", ["Wünsche"], AB)
echt = L._all_entries_with_text; L._all_entries_with_text = lambda: (lambda d: (E[a]["categories"].append("Finanzen"), d)[1])(echt()); G.autopilot(); L._all_entries_with_text = echt
pruefe("nebenher gesetzte Kategorien bleiben", set(E[a]["categories"]) == {"Auto", "Finanzen", "Wünsche"})

leer(); REG = ["Leer", "Voll"]; G._register = lambda: list(REG)
def reg(weg, n): REG.remove(n) if weg.endswith("delete") else n in REG or REG.append(n)
G._register_aendern = reg; W = lambda **k: G.loesche_auf_wunsch(G.LoeschenReq(**k))
a = lege("Eins", "Text eins.", ["Test"], AB); b = lege("Zwei", "Text zwei.", ["Test", "Auto"], AB); c = lege("Drei", "Text drei.", ["Auto"], AB); t = lege("Tag", "Tagebuch.", ["Tagebuch", "Voll"], AB)
r = W(alle_aus=["test"], nur_pruefen=True); pruefe("Löschen prüfen nennt alles und ändert nichts", sorted(r["eintraege"]) == ["Eins", "Zwei"] and len(r["hinweise"]) == 2 and len(E) == 4 and not verlauf())
r = W(alle_aus=["Test"], titel=["Vier"], kategorien=["Leer"]); pruefe("Einträge und leere Kategorie weg, Fehlendes genannt", set(E) == {c, t} and REG == ["Voll"] and r["kategorien_geloescht"] == ["Leer"] and "Vier" in r["nicht"][0] and len(verlauf()) == 1)
G.zuruecknehmen(r["verlauf"]); pruefe("eine Rücknahme holt alles zurück", len(E) == 4 and E[b]["categories"] == ["Test", "Auto"] and "Leer" in REG)
pruefe("volle Kategorie nur ausdrücklich samt Inhalt", abgelehnt(lambda: W(kategorien=["Auto"])) == 404 and len(E) == 4)
r = W(kategorien=["Auto"], mit_eintraegen=True); pruefe("Kategorie samt Inhalt", set(E) == {a, t} and r["kategorien_geloescht"] == ["Auto"] and len(r["geloescht"]) == 2)
E.clear(); REG[:] = ["Bug-Cases"]; a = lege("K1", "Fehler.", ["Bug-Cases/Kotlin"], AB); b = lege("K2", "Lose.", [], AB); t = lege("Tag", "Tagebuch.", ["Tagebuch", "Voll"], AB)
r = W(kategorien=["Bug-Cases"], nur_pruefen=True); pruefe("Unterkategorien, die bleiben, werden genannt", r["eintraege"] == [] and "Bug-Cases/Kotlin" in r["hinweise"][0])
pruefe("samt Inhalt gelten technische Unterkategorien mit", W(kategorien=["Bug-Cases"], mit_eintraegen=True, nur_pruefen=True)["eintraege"] == ["K1"] and W(alle_aus=["Ohne Kategorie"], nur_pruefen=True)["eintraege"] == ["K2"])
G._stelle_frage("kk", "Gilt K1 noch?", "", [{"text": "neu", "aktion": {"typ": "aendern", "doc_id": a, "text": "x"}}, {"text": "alt", "aktion": {"typ": "behalten"}}], [a], "t")
r = W(titel=["K1"]); zu = not G._offene(); G.zuruecknehmen(r["verlauf"]); pruefe("Fragen zu Gelöschtem entfallen und kommen beim Zurücknehmen wieder", zu and len(G._offene()) == 1 and a in E)
echt_l, L.brain_delete = L.brain_delete, lambda d: {"deleted": False}; r = W(titel=["K1"]); L.brain_delete = echt_l
pruefe("nicht Gelöschtes gilt nie als gelöscht", r["geloescht"] == [] and r["nicht"] and not r["verlauf"])
r = W(titel=["K1", "K2"]); lege("K1", "Anderer neuer Text."); e = G.zuruecknehmen(r["verlauf"])
pruefe("teilweise Rücknahme sagt es und bleibt offen", e.startswith(G.TEILWEISE) and b in E and "neuer" in E[a]["text"] and not verlauf()[-1]["zurueck"])
pruefe("Einträge der App bleiben, ihre Kategorie auch", abgelehnt(lambda: W(kategorien=["Voll"], mit_eintraegen=True)) == 404 and t in E)

leer(); a = lege("Blut A", "Franks Blutgruppe ist A.", ["Gesundheit"], AB); b = lege("Blut B", "Franks Blutgruppe ist B.", ["Gesundheit"], AB)
vorschlag(task="widersprueche", aktion={"typ": "hinweis"}, kontext=[{"doc_id": a}, {"doc_id": b}]); G.autopilot(); pruefe("unklarer Widerspruch wird gefragt, nicht geschlossen", len(G._offene()) == 1 and len(E) == 2)

leer(); KORB += [{"fakten": [{"titel": "T1", "text": "Frank mag Tee sehr gern.", "kategorie": "P"}, {"titel": "T2", "text": "Frank mag Käse sehr gern.", "kategorie": "P"}]}]
g = {"zeit": jetzt(), "quelle": "T", "text": "x"}; echt_s = L.brain_search; zaehl = [0]
def bricht(q, limit=5):
    zaehl[0] += 1
    if zaehl[0] == 2: raise RuntimeError("Netz weg")
    return []
L.brain_search = bricht
try: G._bearbeite_gespraech(g)
except RuntimeError: pass
KORB += [{"fakten": [{"titel": "T1", "text": "Frank mag Tee sehr gern.", "kategorie": "P"}, {"titel": "T2", "text": "Frank mag Käse sehr gern.", "kategorie": "P"}]}]; G._bearbeite_gespraech(g); L.brain_search = echt_s
pruefe("Abbruch mitten im Gespräch: zweiter Versuch doppelt nichts", len(E) == 2)

KATZE = "Manu hat zwei Katzen. Lilly (ausdrücklich L-I-L-L-Y geschrieben) ist orange-weiß.\n\nPaula ist grau-weiß. Paula schläft viel."
STELLE = " (ausdrücklich L-I-L-L-Y geschrieben)"
leer(); a = lege("Katzen", KATZE, ["Persönlich", "Familie"], AB); r = G.aendere_stelle("Katzen", STELLE, "", nur_pruefen=True)
pruefe("Vorschau ändert nichts", E[a]["text"] == KATZE and not verlauf() and "Lilly ist orange-weiß" in r["nachher"] and STELLE in r["vorher"])
r = G.aendere_stelle("Katzen", STELLE, "")
pruefe("Stelle entfernt, alles andere bleibt, kein neuer Eintrag", E[a]["text"] == KATZE.replace(STELLE, "") and len(E) == 1 and E[a]["title"] == "Katzen" and E[a]["categories"] == ["Persönlich", "Familie"] and E[a]["created_at"] == AB)
n = len(verlauf()); r = G.aendere_stelle("Katzen", STELLE, ""); pruefe("Wiederholung nach verlorener Antwort meldet Erfolg, ändert nichts", r["schon"] and len(verlauf()) == n)
G.zuruecknehmen(verlauf()[-1]["id"]); pruefe("Zurücknehmen stellt den alten Text her", E[a]["text"] == KATZE)
G.aendere_stelle("Katzen", "Lilly", "Lilly, die Katze"); G.aendere_stelle("Katzen", "Lilly", "Lilly, die Katze")
pruefe("Wiederholung ersetzt nicht doppelt", E[a]["text"].count("die Katze") == 1)
stand = dict(E[a])
pruefe("mehrdeutige, fehlende, leere und gleiche Stellen ändern nichts", [abgelehnt(lambda x=x: G.aendere_stelle("Katzen", *x)) for x in (("Paula", "P"), ("Hund", "x"), ("  ", "x"), ("Paula ist", "Paula ist"))] == [422] * 4 and E[a] == stand)
pruefe("überlappende Fundstellen gelten als mehrdeutig", (lege("Üb", "xaaax und Text", stand=AB), abgelehnt(lambda: G.aendere_stelle("Üb", "aa", "b")))[1] == 422)
try: G.aendere_stelle("Katzen", "paula  ist GRAU-weiß", ""); t = ""
except G.HTTPException as x: t = x.detail
pruefe("andere Schreibweise: die echte Stelle wird genannt", "„Paula ist grau-weiß“" in t)
pruefe("unbekannter Titel legt nichts an", (n := len(E)) and abgelehnt(lambda: G.aendere_stelle("Gibt es nicht", "a", "b")) == 404 and len(E) == n)
b = lege("Kurz", "Nur das.", stand=AB); pruefe("ganzer Eintrag lässt sich so nicht leeren", abgelehnt(lambda: G.aendere_stelle("Kurz", "Nur das.", "")) == 422 and E[b]["text"] == "Nur das.")
t = lege("Tag", "Heute war schön.", ["Tagebuch"], AB); pruefe("Einträge aus Franks App bleiben unberührt", abgelehnt(lambda: G.aendere_stelle("Tag", "schön", "gut")) == 422 and "schön" in E[t]["text"])
n = len(verlauf()); STOER.append(lambda d: E[d].update(text="Nur das. Und mehr.", updated_at=jetzt()))
pruefe("fremde Änderung im selben Moment wird nicht überschrieben, keine Spur im Verlauf", abgelehnt(lambda: G.aendere_stelle("Kurz", "das", "dies")) == 409 and E[b]["text"] == "Nur das. Und mehr." and len(verlauf()) == n)

def status(c): r = httpx.Response(c, request=httpx.Request("PUT", "http://x")); return httpx.HTTPStatusError(str(c), request=r.request, response=r)
def wirft(x):
    def f(d): raise x
    return f
leer(); a = lege("Auto", "Frank fährt einen Toyota.", ["Auto"], AB); n = len(verlauf()); STOER.append(wirft(status(503)))
pruefe("Serverfehler ohne Schreiben: klare Absage, keine falsche Spur", abgelehnt(lambda: G.aendere_stelle("Auto", "Toyota", "Lexus")) == 409 and len(verlauf()) == n)
KORB += [{"urteil": "ersetzen", "eintrag": "A", "titel": "Auto", "text": "Frank fährt einen Lexus UX."}] * 2; STOER.append(wirft(status(500))); F = {"titel": "Auto", "text": "Frank fährt einen Lexus UX.", "kategorie": "Auto"}; z = jetzt()
try: G.uebernimm(F, "t", "m", z)
except httpx.HTTPStatusError: pass
pruefe("Gespräch nach Serverfehler: zweiter Versuch übernimmt die Angabe", G.uebernimm(F, "t", "m", z)[0] == "ersetzt" and "Lexus" in E[a]["text"])

leer(); a = lege("Katzen", KATZE, stand=AB); KORB += [{"urteil": "ersetzen", "eintrag": "A", "titel": "Katzen", "text": KATZE.replace("zwei Katzen", "drei Katzen")}, {"urteil": "ersetzen", "eintrag": "A", "titel": "Katzen", "text": KATZE.replace("zwei Katzen", "drei Katzen").replace("viel", "gern")}]
STOER.append(lambda d: E[d].update(text=E[d]["text"].replace("viel", "gern"), updated_at=jetzt() + "x")); r = M(text="Manu hat jetzt drei Katzen.", titel="Katzen")
pruefe("Merken trifft auf gleichzeitige Änderung: beide bleiben, kein zweiter Eintrag", len(E) == 1 and "drei Katzen" in E[a]["text"] and "gern" in E[a]["text"] and r["art"] == "ersetzt")

leer(); lang = "Vorspann. " * 100; a = lege("Lang", lang + "Lilli ist lieb.", stand=AB); alt = (datetime.now(timezone.utc) - timedelta(hours=2)).isoformat(); G.aendere_stelle("Lang", "Lilli", "Lilly")
class App:
    def __init__(s): s.w = {}
    def _m(s, p, **k): return lambda f: s.w.setdefault(p, f)
    get = post = _m
L.app, faden = App(), G.threading.Thread; G.threading.Thread = lambda *a, **k: types.SimpleNamespace(start=lambda: None); G.einrichten(L); G.threading.Thread = faden
v = L.app.w["/jarvis/verlauf"]()["verlauf"][0]; pruefe("Verlauf zeigt die geänderte Stelle, nicht den Anfang", "Lilli ist" in v["vorher"] and "Lilly ist" in v["nachher"])
KORB += [{"urteil": "ersetzen", "eintrag": "A", "titel": "Lang", "text": lang + "Lilly ist frech."}]; r = G.uebernimm({"titel": "Lang", "text": "Lilly ist inzwischen frech.", "kategorie": "Persönlich"}, "t", "m", alt)
pruefe("Schreibkorrektur verdrängt keine ältere Angabe: Frank wird gefragt", r[0] == "gefragt" and len(G._offene()) == 1 and "lieb" in E[a]["text"])

leer(); a = lege("PS und Ashwagandha", "Frank ist damit entspannter, auch in einer Borreliose-Nacht.", ["Gesundheit"], AB)
KORB += [{"urteil": "ergaenzen", "eintrag": "A", "titel": "Entspannter mit PS", "text": "Frank ist damit entspannter. Borreliose: Symptome beim Einschlafen."}]; r = M(text="Borreliose-Restsymptome beim Einschlafen.", titel="Borreliose: Verlauf", kategorie="Gesundheit")
pruefe("ohne Schalter wie bisher, der alte Titel des ergänzten Eintrags wird genannt", len(E) == 1 and r["art"] == "ergaenzt" and r["titel"] == "Entspannter mit PS" and r["titel_vorher"] == "PS und Ashwagandha")
a = did("Entspannter mit PS"); vor = E[a]["text"]; r = M(text="Borreliose-Restsymptome beim Einschlafen.", titel="Borreliose: Verlauf", kategorie="Gesundheit", neu_erzwingen=True); b = did("Borreliose: Verlauf")
pruefe("neu_erzwingen legt ohne Modell einen eigenen Eintrag an", not KORB and r["art"] == "neu" and r["titel"] == "Borreliose: Verlauf" and b in E and E[a]["text"] == vor)
r = M(text="Borreliose-Restsymptome beim Einschlafen.", titel="Borreliose: Verlauf", neu_erzwingen=True); pruefe("derselbe erzwungene Eintrag entsteht nicht doppelt", r["art"] == "bekannt" and len(E) == 2)
r = M(text="Ganz anderer Verlauf im Winter.", titel="Borreliose: Verlauf", neu_erzwingen=True); pruefe("vergebener Titel: eigener Eintrag mit Zusatz, der alte bleibt", r["art"] == "neu" and r["titel"] != "Borreliose: Verlauf" and len(E) == 3 and "Restsymptome" in E[b]["text"])
vorschlag(task="dubletten", aktion={"typ": "merge", "doc_ids": [a, b], "titel": "A", "text": E[a]["text"] + E[b]["text"], "sicher": True}); G.autopilot()
pruefe("die Selbstpflege legt einen erzwungenen Eintrag nicht wieder zusammen", a in E and b in E)
c = did("Umbenannt"); E[c] = {**E.pop(b), "doc_id": c, "title": "Umbenannt"}; pruefe("der Schutz übersteht Umbenennen im Dashboard", G._eigenstaendig([c]) and not G._eigenstaendig([a])); E[b] = {**E.pop(c), "doc_id": b, "title": "Borreliose: Verlauf"}
G.zuruecknehmen(next(v["id"] for v in verlauf() if v["doc_id"] == b)); pruefe("ein erzwungener Eintrag lässt sich zurücknehmen", b not in E and b in PAPIER and not G._eigenstaendig([b]))

leer(); a = lege("Drohne", "Die Drohne ist rot.", ["Geräte"], AB); b = lege("Drohne 2", "Die Drohne ist blau.", ["Geräte"], AB); r = M(text="Die Drohne ist blau.", titel="Drohne 2", kategorie="Geräte", neu_erzwingen=True)
i = vorschlag(task="widersprueche", aktion={"typ": "papierkorb", "doc_id": b, "sicher": True}, kontext=[{"doc_id": a}, {"doc_id": b}]); G.autopilot(); pruefe("auch ein schon vorhandener wird geschützt, bei Widerspruch wird gefragt statt entfernt", r["art"] == "bekannt" and b in E and len(G._offene()) == 1)
KORB += [{"urteil": "bekannt", "eintrag": "?"}]; r = M(text="Franks Auto ist inzwischen grün.", titel="Autofarbe"); pruefe("„bekannt“ ohne Eintrag geht nicht verloren", r["art"] == "neu" and did("Autofarbe") in E)
KORB += [{"urteil": "neu"}]; r = M(text="Franks Auto ist inzwischen grün.", titel="Autofarbe"); pruefe("nichts angelegt heißt nicht neu", r["art"] == "bekannt" and not r["neu"])
FEHLER["titel"] = True; r = M(text="Frank mag Himbeeren am liebsten.", titel="Obst", neu_erzwingen=True); pruefe("Nachlesen fällt aus: gespeichert ist gespeichert", r["art"] == "neu" and G._eigenstaendig([did("Obst")]) and verlauf()[-1]["titel"] == "Obst"); FEHLER["titel"] = False

import unicodedata
leer(); a = lege("Mac", unicodedata.normalize("NFD", "Grüße aus Köln") + "\u00a0und Bonn.", stand=AB); G.aendere_stelle("Mac", " aus Köln und", " aus Bern und")
pruefe("unsichtbare Unterschiede verhindern die Änderung nicht", E[a]["text"] == unicodedata.normalize("NFD", "Grüße") + " aus Bern und Bonn.")

# ---------- mehrere Kategorien je Eintrag
ein = lambda **k: G.ordne_ein(G.EinordnenReq(**k))
leer(); a = lege("Manus Katzen", "Manu hat zwei Katzen.", ["Manu"]); lege("Mieze", "Eine Katze.", ["Katzen"])
r = ein(titel="Manus Katzen", hinzu=["Katze"])
pruefe("zweite Kategorie: ein Eintrag, unter beiden, vorhandene Schreibweise", E[a]["categories"] == ["Manu", "Katzen"] and len(E) == 2 and "Katzen" in r["hinweise"][0] and E[a]["text"] == "Manu hat zwei Katzen.")
r = ein(titel="Manus Katzen", hinzu=["katzen"]); pruefe("schon zugeordnet: nichts geändert", not r["geaendert_wurde"] and E[a]["categories"] == ["Manu", "Katzen"])
r = ein(titel="Manus Katzen", hinzu=["Haustiere"], weg=["Manu"]); pruefe("neue Kategorie anlegen und eine wegnehmen", E[a]["categories"] == ["Katzen", "Haustiere"] and r["vorher"] == ["Manu", "Katzen"])
G.zuruecknehmen(verlauf()[-1]["id"]); pruefe("Kategorien zurücknehmen", E[a]["categories"] == ["Manu", "Katzen"])
pruefe("letzte Kategorie bleibt", abgelehnt(lambda: ein(titel="Manus Katzen", weg=["Manu", "Katzen"])) == 422 and E[a]["categories"] == ["Manu", "Katzen"])
r = ein(id=a, setzen=["Katze", "Persönlich"], aehnlich=False); pruefe("von Hand gilt die genaue Schreibweise", E[a]["categories"] == ["Katze", "Persönlich"])
STOER_KAT.append(lambda d: E[d].update(categories=["Katze", "Persönlich", "Fremd"])); ein(id=a, hinzu=["Manu"]); pruefe("gleichzeitige Änderung geht nicht verloren", E[a]["categories"] == ["Katze", "Persönlich", "Fremd", "Manu"])

leer(); a = lege("Tag · EntropieReductor:journal · 1", "Tagebuch.", ["Tagebuch"]); b = lege("Idee", "Eine Idee.", ["Ideen", "Auto"]); lege("X", "X x.", ["Auto"])
r = ein(id=a, hinzu=["Auto"], weg=["Tagebuch"]); pruefe("App-Kategorie bleibt, eigene kommt dazu", E[a]["categories"] == ["Tagebuch", "Auto"] and len(r["hinweise"]) == 1)
ein(id=b, setzen=["Auto"]); pruefe("„Ideen“ fällt beim Setzen nicht weg", E[b]["categories"] == ["Auto", "Ideen"])
pruefe("Einträge der App behalten ihren Titel", abgelehnt(lambda: ein(id=b, neuer_titel="Anders")) == 422 and abgelehnt(lambda: G.bearbeite(a, "", "Anders", "Neu.")) == 422 and b in E and a in E)
r = ein(titel="X", hinzu=["Mental"]); pruefe("von hier kommt nichts in Bereiche der App", E[did("X")]["categories"] == ["Auto"] and r["hinweise"])

leer(); a = lege("A", "Alter Text.", ["Auto", "Ziel"]); lege("B", "Anderes.")
G.bearbeite(a, E[a]["updated_at"], "A", "Neuer Text."); pruefe("von Hand bearbeitet, Kategorien bleiben", E[a]["text"] == "Neuer Text." and E[a]["categories"] == ["Auto", "Ziel"])
pruefe("veralteter Stand und vergebener Titel überschreiben nichts", abgelehnt(lambda: G.bearbeite(a, AB, "A", "Falsch.")) == 409 and abgelehnt(lambda: G.bearbeite(a, "", "B", "Falsch.")) == 409 and E[a]["text"] == "Neuer Text." and E[did("B")]["text"] == "Anderes.")
G.zuruecknehmen(verlauf()[-1]["id"]); pruefe("Bearbeiten lässt sich zurücknehmen", E[a]["text"] == "Alter Text.")

leer(); lege("Alt", "Ganz anderes Thema.", ["Katzen"])
KORB += [{"urteil": "neu"}]; r = G.merke_ausdruecklich(G.MerkenReq(text="Manus Katzen heißen Lilly und Leo.", titel="Manus Katzen", kategorien=["Manu", "Katze", "Haustiere"]))
pruefe("Speichern mit mehreren und neuen Kategorien, ein Eintrag", r["art"] == "neu" and E[did("Manus Katzen")]["categories"] == ["Manu", "Katzen", "Haustiere"] and len(E) == 2)
KORB += [{"urteil": "ersetzen", "eintrag": "B", "titel": "Manus Katzen", "text": "Manus Katzen heißen Lilly und Leon."}]
r = G.merke_ausdruecklich(G.MerkenReq(text="Manus Katzen heißen Lilly und Leon.", titel="Manus Katzen", kategorien=["Familie"]))
pruefe("Aktualisieren behält alle Kategorien und ergänzt die genannte", E[did("Manus Katzen")]["categories"] == ["Manu", "Katzen", "Haustiere", "Familie"] and r["kategorien_dazu"] == ["Familie"])
KORB += [{"urteil": "ersetzen", "eintrag": "B", "titel": "Manus Katzen", "text": "Manus Katzen heißen Lilly und Leonie."}]
G.merke_ausdruecklich(G.MerkenReq(text="Manus Katzen heißen Lilly und Leonie.", titel="Manus Katzen", kategorie="Auto"))
pruefe("ältere Aufrufer mit einer Kategorie ändern die Zuordnung nicht", E[did("Manus Katzen")]["categories"] == ["Manu", "Katzen", "Haustiere", "Familie"])
leer(); KORB += [{"fakten": [{"titel": "Leo", "text": "Franks Freundin Manu hat den Kater Leo.", "kategorien": ["Manu", "Katzen"]}]}]
G._bearbeite_gespraech({"zeit": jetzt(), "quelle": "T", "text": "x"}); pruefe("aus Gesprächen kommen mehrere Kategorien", E[did("Leo")]["categories"] == ["Manu", "Katzen"])
# ---------- Befunde aus dem Review
leer(); a = lege("K", "Text K.", ["Persönlich", "Gesundheit"]); lege("L", "Text L.", ["Auto"])
pruefe("Verschieben auf Verbotenes lässt alles, wie es ist", abgelehnt(lambda: ein(id=a, hinzu=["Mental"], weg=["Persönlich"])) == 422 and E[a]["categories"] == ["Persönlich", "Gesundheit"])
pruefe("Tausch gegen schon Vorhandenes ist nur ein Wegnehmen", abgelehnt(lambda: ein(id=a, hinzu=["Gesundheit"], weg=["Persönlich"], nur_tausch=True)) == 422 and len(E[a]["categories"]) == 2)
ein(id=a, hinzu=["Auto"]); v = verlauf()[-1]; ein(id=a, hinzu=["Sport"]); G.zuruecknehmen(v["id"])
pruefe("Franks Kategorieänderung steht im Verlauf, Späteres bleibt beim Zurücknehmen", v["art"] == "eingeordnet" and E[a]["categories"] == ["Persönlich", "Gesundheit", "Sport"])
leer(); lang = "Titel  " + "lang " * 50; a = lege(lang, "Alt genug.", ["Auto"]); G.bearbeite(a, "", lang, "Neu genug."); pruefe("langer Titel bleibt beim Bearbeiten unverändert", E[a]["title"] == lang and E[a]["text"] == "Neu genug.")
leer(); a = lege("Alt", "Text eins.", ["Auto"]); st = E[a]["updated_at"]; G.bearbeite(a, st, "Neu", "Text zwei."); r = G.bearbeite(a, st, "Neu", "Text zwei.")
pruefe("zweiter Versuch nach verlorener Antwort ist ein Erfolg", r["titel"] == "Neu" and len(E) == 1)
leer(); lege("Alt", "Manus Katzen.", ["Manu"]); lege("Z", "Zz.", ["Familie"]); KORB += [{"urteil": "ersetzen", "eintrag": "A", "titel": "Alt", "text": "Manus Katzen und mehr."}]
r = G.merke_ausdruecklich(G.MerkenReq(text="Manus Katzen und noch mehr.", titel="Alt", kategorien=["Familie", "Ideen"]))
pruefe("nicht Ergänztes wird genannt", E[did("Alt")]["categories"] == ["Manu", "Familie"] and any("Ideen" in h for h in r["hinweise"]))
G.zuruecknehmen(next(v for v in reversed(verlauf()) if v["art"] == "ersetzt")["id"]); pruefe("Merken zurücknehmen nimmt auch die ergänzten Kategorien zurück", E[did("Alt")] ["categories"] == ["Manu"] and E[did("Alt")]["text"] == "Manus Katzen.")
leer(); lege("Alt", "Anderes.", ["Auto"]); KORB += [{"urteil": "neu"}]; G.merke_ausdruecklich(G.MerkenReq(text="Frank will Kotlin lernen.", titel="Kotlin", kategorien=["Ziele", "Programmierung"]))
pruefe("technische Zweitkategorie bleibt beim ausdrücklichen Merken", E[did("Kotlin")]["categories"] == ["Ziele", "Programmierung"])
pruefe("Stämme: gleich und verschieden", G._kat_stamm("Filme") == G._kat_stamm("Film") and G._kat_stamm("Idee") == G._kat_stamm("Ideen") and G._kat_stamm("Ziele 2026") != G._kat_stamm("Ziele 2027") and G._kat_stamm("KI") != G._kat_stamm("KI/KI-Arbeitsweise"))

# Höchstens ein Stand im Titel (31.12.2026: „…, Stand 31.12.2026, 15:56 Uhr, Stand 31.12.2026, 15:56 Uhr“ nach zwei Ergänzungen)
WURZEL = Path(__file__).resolve().parents[1]; G_KERN = Path(G.__file__).read_text("utf-8").split("    while (m := _STAND_SUFFIX")[1].split("    return titel")[0]
UHR = ["31.12.2026, 15:56 Uhr"]; wann_alt, L.wann = L.wann, lambda iso: UHR[0]
Z = "Ziel: Jarvis vollständig per Sprache bedienen"; S = lambda: next(iter(E.values()))["title"]
def ergaenze(titel_vom_modell, zeit): UHR[0] = zeit; KORB.append({"urteil": "ergaenzen", "eintrag": "A", "titel": titel_vom_modell, "text": S() and next(iter(E.values()))["text"] + " Und mehr."}); return M(text="Frank möchte noch mehr.", titel="Mehr")
leer(); lege(Z, "Frank bedient Jarvis per Sprache.", stand=AB)
for t in ("31.12.2026, 15:56 Uhr", "31.12.2026, 15:59 Uhr", "01.01.2027, 08:00 Uhr"): r = ergaenze(f"{S()}, Stand {t}", t)
pruefe("mehrfaches Ergänzen hängt keinen Stand an einen Titel ohne Stand", len(E) == 1 and S() == Z == r["titel"] and next(iter(E.values()))["text"].count("Und mehr.") == 3)
leer(); lege(f"{Z}, Stand 31.12.2026, 15:56 Uhr, Stand 31.12.2026, 15:56 Uhr", "Frank bedient Jarvis per Sprache.", stand=AB)
for i, t in enumerate(("31.12.2026, 16:10 Uhr", "31.12.2026, 16:20 Uhr", "31.12.2026, 16:30 Uhr")):
    vor = S(); r = ergaenze([S() + ", Stand " + t, Z, ""][i], t); pruefe(f"vorhandener Stand wird ersetzt, Runde {i + 1}", len(E) == 1 and S() == r["titel"] == f"{Z}, Stand {t}" and r["titel_vorher"] == vor)
leer(); lege("Bericht (Stand Mai 2026)", "x" * 7000, stand=AB); UHR[0] = "31.12.2026, 17:00 Uhr"; KORB += [{"urteil": "ergaenzen", "eintrag": "A", "titel": "Bericht", "text": "kurz"}]; r = M(text="Noch ein Befund dazu.", titel="Befund")
pruefe("angehängte Angabe an langen Eintrag ersetzt den Stand und meldet den neuen Titel", len(E) == 1 and S() == r["titel"] == "Bericht, Stand 31.12.2026, 17:00 Uhr" and r["art"] == "ergaenzt")
leer(); lege("L" * 170 + ", Stand Mai 2026", "Frank hat das.", stand=AB); ergaenze("", UHR[0]); pruefe("langer Titel: der Stand bleibt ganz", len(S()) == 180 and S().endswith(", Stand 31.12.2026, 17:00 Uhr"))
leer(); a = lege("Rad, Stand Mai 2026", "Frank hat ein Rad.", stand=AB); G.bearbeite(a, "", "Rad, Stand Mai 2026", "Frank hat zwei Räder."); pruefe("von Hand bearbeitet bleibt der Titel", S() == "Rad, Stand Mai 2026")
pruefe("neuer Eintrag: von mehreren bleibt der letzte Stand", G._ein_stand("X, Stand 1.1.2026, Stand 2.1.2026, 9:05 Uhr") == "X, Stand 2.1.2026, 9:05 Uhr" and G._ein_stand("X – Stand Mai 2026") == "X – Stand Mai 2026" and G._ein_stand("Konto-Stand 2026") == "Konto-Stand 2026" == G._ohne_stand("Konto-Stand 2026"))
pruefe("Stand-Erkennung ist in beiden Diensten gleich", all(z in (Path(__file__).resolve().parents[1] / "brain-api/app.py").read_text("utf-8") for z in Path(G.__file__).read_text("utf-8").splitlines() if z.startswith(("_MONAT = ", "_STAND_SUFFIX = "))))
pruefe("gleiche Schleife in beiden Diensten", G_KERN in (WURZEL / "brain-api/app.py").read_text("utf-8") and G_KERN in Path(G.__file__).read_text("utf-8"))
for t, soll in (("Projekt X (Phase 2, Stand Mai 2026)", "Projekt X (Phase 2)"), ("Projekt X (Stand Mai 2026)", "Projekt X"), ("Messe Köln, Stand 4012", None), ("Laden, Stand Augsburg", None), ("Laden, Stand Mainz", None),
                ("Messe, Stand Maier 2026", None), ("X, Stand Sept. 2026", "X"), ("X, Stand 24. Dezember 2026", "X"), ("X, Stand 2026", "X")):
    pruefe(f"Stand-Erkennung: {t}", G._ohne_stand(t) == (soll or t))
leer(); a = lege("Idee X, Stand Mai 2026", "Frank hat eine Idee.", ["Ideen"], AB); ergaenze("Idee X, Stand 31.12.2026", UHR[0]); pruefe("Ideen behalten ihren Titel, Entropie Reductor gleicht darüber ab", list(E) == [a] and E[a]["text"].endswith("Und mehr."))
leer(); lege("Bericht, Stand Mai 2026", "x" * 7000, stand=AB); eintrag = G._eintrag; ZAHL = []
def kaputt(d):
    if S().endswith("17:00 Uhr"): raise httpx.HTTPStatusError("503", request=httpx.Request("GET", "http://x"), response=httpx.Response(503, request=httpx.Request("GET", "http://x")))
    return eintrag(d)
G._eintrag = kaputt; KORB += [{"urteil": "ergaenzen", "eintrag": "A", "titel": "Bericht", "text": "kurz"}]; r = M(text="Noch ein Befund dazu.", titel="Befund"); G._eintrag = eintrag
pruefe("Lesefehler nach dem Schreiben legt nichts doppelt an", len(E) == 1 and r["art"] == "ergaenzt" and r["titel"] == S())
leer(); a = lege("Rad, Stand Mai 2026", "Frank hat ein Rad.", stand=AB); b = lege("Tour", "Frank fährt Touren.", stand=AB); ST["finding_keys"] = {"paar:" + "|".join(sorted([a, b])): {"status": "abgelehnt", "date": jetzt()}, "alt:" + b: {"status": "offen"}}
G._schreib("fragen.json", [{"id": "f", "key": "alt:" + a, "art": "veraltet", "frage": "?", "hintergrund": "", "optionen": [], "doc_ids": [a], "basis": {}, "erstellt": jetzt(), "stand": "beantwortet", "beantwortet": jetzt()}])
n = G._haenge_an(G._eintrag(a), "Es ist blau.", "t"); pruefe("Entscheidungen wandern mit der neuen Kennung", n != a and "paar:" + "|".join(sorted([n, b])) in ST["finding_keys"] and "alt:" + b in ST["finding_keys"] and not any(a in k for k in ST["finding_keys"]) and not G._frage_moeglich("alt:" + n))
leer(); a = lege("Rad, Stand Mai 2026", "Frank hat ein Rad.", stand=AB); upd = L.brain_update
def spaet(*x, **k): upd(*x, **k); raise httpx.ReadTimeout("zu spät")
L.brain_update = spaet; n = G._haenge_an(G._eintrag(a), "Es ist blau.", "t"); L.brain_update = upd
pruefe("Zeitlimit nach gelungener Umbenennung: gilt als gelungen und ist zurücknehmbar", list(E) == [n] and verlauf()[-1]["doc_id"] == n and G.zuruecknehmen(verlauf()[-1]["id"]) and S() == "Rad, Stand Mai 2026")
leer(); a = lege("Rad, Stand Mai 2026", "Frank hat ein Rad.", ["Auto"], AB); KORB += [{"urteil": "ergaenzen", "eintrag": "A", "titel": "Rad", "text": "Frank hat ein Rad. Es ist blau."}]
vorschlag(task="sonst", aktion={"typ": "neu", "titel": "Rad", "text": "Franks Rad ist blau.", "kategorie": "Auto"}); vorschlag(task="sonst", aktion={"typ": "update", "doc_id": a, "text": "Frank hat ein altes Rad."}); z = G.autopilot()
pruefe("Vorschlag zur alten Kennung wird keine Frage ins Leere", not G._offene() and len(E) == 1 and z["fehler"] == 0 and REPS["r"]["items"][1]["ergebnis"].startswith("Überholt"))
leer(); a = lege("Fahrrad", "Frank hat ein Fahrrad.", stand=AB); b = lege("Rad", "Frank hat ein blaues Rad.", stand=AB); m = G._lege_zusammen({"doc_ids": [a, b], "titel": "Rad, Stand 1.1.2026", "text": "Frank hat ein blaues Fahrrad."}, "t")
pruefe("Zusammenlegen nennt den wirklichen Titel und erfindet keinen Stand", len(E) == 1 and S() in m and S() == "Rad, Stand 1.1.2026")
L.wann = wann_alt

print(f"{sum(ERG)} von {len(ERG)} bestanden"); sys.exit(0 if all(ERG) else 1)
