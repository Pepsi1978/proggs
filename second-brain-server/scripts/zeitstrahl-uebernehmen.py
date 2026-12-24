#!/usr/bin/env python3
"""Einmalige Übernahme in den Zeitstrahl (brain-api 1.43): der bisherige Verlauf des Librarians und je Eintrag der belegte Zeitpunkt der letzten
inhaltlichen Änderung. Bis dahin setzte jede Kategorie-Änderung updated_at neu; daran sieht man das Alter also nicht. Belege sind der Verlauf und die
Protokolle der brain-api. Ohne Beleg gilt, was der Eintrag selbst sagt: erfunden wird nichts. Beliebig oft wiederholbar.

Auf dem Server: python3 scripts/zeitstrahl-uebernehmen.py [--schreiben] [--brain http://10.8.0.1:8000]      (ohne --schreiben nur zeigen)
"""
import argparse, collections, glob, hashlib, json, os, unicodedata, urllib.request
from datetime import datetime, timedelta, timezone

W = "/opt/second-brain"
a = argparse.ArgumentParser(); a.add_argument("--schreiben", action="store_true"); a.add_argument("--brain", default="http://10.8.0.1:8000"); a.add_argument("--verlauf", default=f"{W}/librarian-data/verlauf.json")
A = a.parse_args()
ENV = dict(z.strip().split("=", 1) for z in open(f"{W}/.env", encoding="utf-8") if "=" in z and not z.startswith("#"))
KEY = os.environ.get("SB_API_KEY") or ENV["SB_API_KEY"].strip("\"'")


def ruf(m, weg, daten=None):
    r = urllib.request.Request(A.brain + weg, method=m, data=None if daten is None else json.dumps(daten).encode(), headers={"Authorization": f"Bearer {KEY}", "Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=300))


def zeit(iso): return datetime.fromisoformat(iso.replace("Z", "+00:00"))
def utc(z): return z.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")
def kennung(titel): return "t_" + hashlib.sha1(f"frank::{unicodedata.normalize('NFC', titel.strip()).lower()}".encode()).hexdigest()[:24]


# ---- 1. Der Verlauf des Librarians wird zu Ereignissen
ereignisse, inhalt = [], collections.defaultdict(list)          # doc_id → Zeitpunkte belegter inhaltlicher Änderungen
technisch = collections.defaultdict(list)
for e in json.load(open(A.verlauf, encoding="utf-8")):
    x, d, z = e.get("extra") or {}, e["doc_id"], zeit(e["zeit"])
    kopf = {"zeit": utc(z), "quelle": "Jarvis" if e["anlass"].startswith(("Du hast", "Deine Antwort", "Von dir", "Gelöscht auf", "Gezielt", "Umbenannt", "Kategorien geändert")) else "Selbstpflege", "anlass": e["anlass"], "vorgang": e["id"], "doc_id": d}
    neu = []
    if e["art"] == "neu":
        neu.append({**kopf, "art": "angelegt", "titel": e["titel"], "text": e["nachher"]})
    elif e["art"] in ("ersetzt", "ergaenzt", "zusammengelegt"):
        gleich = " ".join(e["vorher"].split()) == " ".join(e["nachher"].split())
        neu.append({**kopf, "art": "umbenannt" if gleich else "ergaenzt" if e["art"] == "ergaenzt" else "geaendert", "titel": e["titel"], "titel_vorher": e.get("vorher_titel") or e["titel"], "text_vorher": e["vorher"], "text": e["nachher"]})
        neu += [{**kopf, "doc_id": o["doc_id"], "art": "geloescht", "titel": o["titel"], "titel_vorher": o["titel"], "text_vorher": o["text"], "kategorien": o["kategorien"], "kategorien_vorher": o["kategorien"]} for o in x.get("originale") or []]
    elif e["art"] == "entfernt":
        neu += [{**kopf, "doc_id": o["doc_id"], "art": "geloescht", "titel": o["titel"], "titel_vorher": o["titel"], "text_vorher": o["text"], "kategorien": o.get("kategorien") or [], "kategorien_vorher": o.get("kategorien") or []}
                for o in x.get("geloescht") or ([{"doc_id": d, "titel": e["titel"], "text": e["vorher"], "kategorien": x.get("kategorien")}] if d else [])]
    elif x.get("kategorien") is not None:
        neu.append({**kopf, "art": "kategorien", "titel": e["titel"], "titel_vorher": e["titel"], "kategorien_vorher": x["kategorien"], "kategorien": x.get("danach") or [k.strip() for k in e["nachher"].split(",")]})
        technisch[d].append(z)
    if e["zurueck"]:                                            # zurückgenommen: dieselben Schritte rückwärts, zum Zeitpunkt des Zurücknehmens
        zr = zeit(e["zurueck"])
        for n in list(neu):
            um = {"angelegt": "geloescht", "geloescht": "wiederhergestellt"}.get(n["art"], n["art"])
            neu.append({**n, "art": um, "zeit": utc(zr), "anlass": "Zurückgenommen", "titel": n.get("titel_vorher") or n["titel"], "titel_vorher": n["titel"], "text": n.get("text_vorher"), "text_vorher": n.get("text"),
                        "kategorien": n.get("kategorien_vorher") or [], "kategorien_vorher": n.get("kategorien") or []})
    for n in neu:
        if n["art"] in ("angelegt", "ergaenzt", "geaendert") and n["doc_id"]:
            inhalt[n["doc_id"]].append(zeit(n["zeit"]))
    ereignisse += [n for n in neu if n["doc_id"]]

# ---- 2. Die Protokolle der brain-api: wann Text geschrieben wurde und wann nur Kategorien
for datei in sorted(glob.glob(f"{W}/brain-logs/brain-api.jsonl*")):
    for zeile in open(datei, encoding="utf-8", errors="replace"):
        try:
            j = json.loads(zeile); c = j.get("ctx") or {}
        except ValueError:
            continue
        if c.get("kind") != "CHECKPOINT" or not c.get("ok"):
            continue
        z = zeit(j["ts"] + ("" if "+" in j["ts"][10:] or j["ts"].endswith("Z") else "+00:00"))
        if c["step"] == "store" and c.get("title"):
            inhalt[kennung(c["title"])].append(z)
        elif c["step"] == "update_entry":
            inhalt[c["doc_id"]].append(z)
        elif c["step"] in ("set_entry_categories", "set_entry_category", "trash_restore") and c.get("doc_id"):
            technisch[c["doc_id"]].append(z)

# ---- 3. Je Eintrag: Ist updated_at nur eine Kategorie-Änderung, zählt der letzte belegte Text davor, sonst das Anlegen
nah = lambda x, liste: any(abs((x - y).total_seconds()) <= 4 for y in liste)
setzen, art = {}, collections.Counter()
for e in ruf("GET", "/list?limit=100000")["items"]:
    d, angelegt, geaendert = e["doc_id"], zeit(e["created_at"]), zeit(e["updated_at"] or e["created_at"])
    if geaendert <= angelegt + timedelta(seconds=2):
        z, grund = angelegt, "nie geändert"
    elif nah(geaendert, inhalt[d]):
        z, grund = geaendert, "Text belegt geändert"
    elif nah(geaendert, technisch[d]):
        davor = [x for x in inhalt[d] if angelegt < x < geaendert]
        z, grund = (max(davor), "nur Kategorien, Text davor belegt") if davor else (angelegt, "nur Kategorien, seit dem Anlegen kein Text belegt")
    else:
        z, grund = geaendert, "Änderung ohne Beleg, Angabe des Eintrags bleibt"
    setzen[d] = z.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    art[grund] += 1
print("Ereignisse:", collections.Counter(e["art"] for e in ereignisse)); print("Zeitpunkte:", dict(art))
if A.schreiben:
    print(ruf("POST", "/zeitstrahl/uebernehmen", {"ereignisse": ereignisse, "inhalt_am": setzen}))
