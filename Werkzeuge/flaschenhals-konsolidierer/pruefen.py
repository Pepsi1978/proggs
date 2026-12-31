#!/usr/bin/env python3
"""Messwerte für die wöchentliche Konsolidierung in einem Lauf (nur lesen, ~15 s).

Aufruf:  python -X utf8 Werkzeuge/flaschenhals-konsolidierer/pruefen.py   (Mac, Server: python3)
1. Orte: Gibt es jede Datei aus `ort`, stehen die Textanker aus `ruecknahme` noch darin?
2. Dauerkontext: was die jüngste Sitzung dieses Rechners vor der ersten Antwort geladen hat, je Quelle; dazu lokale MEMORY.md.
3. Hook-Wartezeit: alle wartenden PreToolUse-Hooks ZUSAMMEN mit echter Eingabe. Sie laufen parallel, der langsamste bestimmt
   die Wartezeit; einen Hook allein zu messen führte am 12.12.2026 zu einer wirkungslosen Verbesserung (M92). Hooks aktiver Plugins
   fehlen hier (claude-security am 22.12.2026: ~62 ms, verlängert nichts).
4. Maßnahmen: Sitzungen mit Treffer / Fehler / Aufrufe vor und nach dem Stichtag über alle Arbeitssitzungen dieses Rechners.
"""
import glob
import json
import os
import re
import statistics
import subprocess
import sys
import time
from concurrent.futures import ThreadPoolExecutor

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SKILL = os.path.join(REPO, "OpenLauncher", "Profiles", "ClaudeCode", "standard", "skills", "session-flaschenhals")
sys.path.insert(0, SKILL)
import analyse as A  # noqa: E402

DATEI = re.compile(r"(?:~/|\.)?[\w.\-{},*/ ]*?[\w\-]*\.(?:py|ps1|sh|mjs|kts|md|json|swift|zshrc|gitignore)(?=$|[\s:,)(/§#])")


def orte(alle):
    """Fehlende Dateien und Anker; Angaben ohne Repo-Pfad (Profilregeln) werden nur genannt. „Gedächtnis: name.md“ liegt seit dem
    23.12.2026 auf Anthropics Servern: Das kann nur die Sitzung selbst lesen (memory_read), hier steht nur, was zu prüfen ist."""
    gedaechtnis = {}
    for m in alle:
        texte, hinweise = [], []
        for o in m.get("ort", []):
            if o.startswith("Gedächtnis: "):
                gedaechtnis.setdefault(o.split()[1], []).append(m["id"])
                continue
            t = DATEI.match(o)
            if not t:
                hinweise.append(f"von Hand: {o[:90]}")
                continue
            p = t.group(0).strip()
            k = re.search(r"\{([^}]*)\}", p)
            for q in [p[:k.start()] + x.strip() + p[k.end():] for x in k.group(1).split(",")] if k else [p]:
                v = os.path.expanduser(q) if q.startswith("~") else os.path.join(REPO, *q.split("/"))
                if os.path.isfile(v):
                    texte.append(open(v, encoding="utf-8", errors="replace").read())
                elif q.startswith("~") or "*" in q:
                    hinweise.append(f"nicht auf diesem Rechner: {q}")
                else:
                    hinweise.append(f"FEHLT: {q}")
        if m.get("status") not in ("überholt", "zurueckgenommen"):
            im_gedaechtnis = any(o.startswith("Gedächtnis: ") for o in m.get("ort", []))
            for a in re.findall(r"'([^'…]{8,})'|„([^“…]{8,})“", m.get("ruecknahme", "")):
                a = a[0] or a[1]
                if texte and not any(a.rstrip(". ") in t for t in texte):
                    hinweise.append(f"Anker {'nicht im Repo, im Gedächtnis' if im_gedaechtnis else ''} prüfen: {a[:80]}")
        for h in hinweise:
            print(f"- {m['id']} {h}")
    if gedaechtnis:
        print("- Per memory_read prüfen: " + ", ".join(f"{n} ({' '.join(i)})" for n, i in sorted(gedaechtnis.items())))


QUELLEN = {"account_memory_recall": "Gedächtnisliste", "skill_listing": "Skill-Liste", "mcp_instructions_delta": "MCP-Anleitungen",
           "deferred_tools_delta": "Werkzeugnamen", "agent_listing_delta": "Agentenliste", "instructions": "CLAUDE.md"}


def sitzungsstart():
    """Zeichen je Quelle aus dem jüngsten Verlauf, der sie nennt (die laufende Sitzung zählt mit)."""
    for p in sorted(A.alle_verlaeufe(), key=os.path.getmtime, reverse=True)[:10]:
        summe = {}
        with open(p, encoding="utf-8", errors="replace") as f:
            for _, l in zip(range(80), f):
                try:
                    a = json.loads(l).get("attachment") or {}
                except (ValueError, AttributeError):
                    continue
                if a.get("type") in QUELLEN:
                    inhalt = a.get("content") or a.get("addedBlocks") or a.get("addedLines") or [d.get("content", "") for d in a.get("files", [])]
                    summe[QUELLEN[a["type"]]] = summe.get(QUELLEN[a["type"]], 0) + sum(len(str(x)) for x in ([inhalt] if isinstance(inhalt, str) else inhalt))
        if len(summe) >= 3:
            print(f"- {sum(summe.values())} Zeichen beim Start von {os.path.basename(p)[:8]}: "
                  + ", ".join(f"{k} {v}" for k, v in sorted(summe.items(), key=lambda x: -x[1])))
            return


def dauerkontext():
    sitzungsstart()
    for k in A.PROFILORDNER:
        for p in glob.glob(os.path.join(k, "projects", "*", "memory", "MEMORY.md")):
            print(f"- {os.path.getsize(p)} B  {os.path.relpath(p, os.path.dirname(k))}")
    kopf = open(os.path.join(SKILL, "SKILL.md"), encoding="utf-8").read().split("---")[1]
    beschreibung = " ".join(kopf.split("description: >")[1].split())
    print(f"- Skill-Beschreibung {len(beschreibung)} Zeichen, "
          f"SKILL.md {os.path.getsize(os.path.join(SKILL, 'SKILL.md'))} B, massnahmen.json {os.path.getsize(os.path.join(SKILL, 'massnahmen.json'))} B")


def hookzeit(laeufe=5):
    windows = os.name == "nt"
    shell = r"C:\Program Files\Git\bin\bash.exe" if windows else "/bin/sh"
    umgebung = dict(os.environ, CLAUDE_PROJECT_DIR=REPO)
    for werkzeug, befehl in (("Bash", "git status --short | head -5"), ("PowerShell", "Get-Date"))[:2 if windows else 1]:
        hooks = []
        for pfad in (os.path.join(A.KONFIG, "settings.json"), os.path.join(REPO, ".claude", "settings.json")):
            for m in json.load(open(pfad, encoding="utf-8")).get("hooks", {}).get("PreToolUse", []):
                muster = m.get("matcher") or "*"
                if muster == "*" or re.fullmatch(muster, werkzeug):
                    hooks += [h["command"] for h in m["hooks"] if h.get("command") and not h.get("async") and not h.get("asyncRewake")]
        eingabe = json.dumps({"session_id": "messung", "transcript_path": os.path.join(A.KONFIG, "projects", "x", "y.jsonl"), "cwd": REPO,
                              "permission_mode": "bypassPermissions", "hook_event_name": "PreToolUse", "tool_name": werkzeug,
                              "tool_input": {"command": befehl}}).encode()

        def lauf(h):
            t = time.perf_counter()
            subprocess.run([shell, "-c", h], input=eingabe, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, env=umgebung)
            return (time.perf_counter() - t) * 1000

        def zusammen():
            t = time.perf_counter()
            with ThreadPoolExecutor(len(hooks)) as ex:
                einzeln = list(ex.map(lauf, hooks))
            return (time.perf_counter() - t) * 1000, einzeln
        if not hooks:
            continue
        werte = [zusammen() for _ in range(laeufe)]
        je = [statistics.median(w[1][i] for w in werte) for i in range(len(hooks))]
        i = je.index(max(je))
        name = re.findall(r"[\w\-]+\.(?:py|ps1|sh)", hooks[i])
        print(f"- {werkzeug}: {statistics.median(w[0] for w in werte):.0f} ms für {len(hooks)} Hooks, langsamster {name[-1] if name else hooks[i][:60]} {je[i]:.0f} ms")


def massnahmen(liste):
    pfade = A.abgeschlossene(10 ** 6)
    A.vorladen(pfade)
    ber = [A.analysiere(p) for p in pfade]
    print(f"{len(ber)} Arbeitssitzungen, übersprungen {A.UEBERSPRUNGEN}")

    def summe(teil, k):
        t = [r["massnahmen"].get(k, (0, 0)) for r in teil]
        return f"{sum(1 for x in t if any(x))}/{len(teil)} S {sum(x[0] for x in t)} F {sum(x[1] for x in t)} A"
    for m in liste:
        tag = A.stichtag_von(str(m.get("datum", "")).strip())
        if tag is None:
            print(f"- {m['id']} DATUM UNLESBAR")
            continue
        vor, nach = [r for r in ber if r["beginn"] < tag], [r for r in ber if r["beginn"] >= tag]
        print(f"- {m['id']:4} {A.status_von(m):12} vorher {summe(vor, m['id']):20} nachher {summe(nach, m['id']):20} "
              f"{'(von Hand) ' if m.get('messbar') is False else ''}{m['titel'][:60]}")


if __name__ == "__main__":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except AttributeError:
        pass
    alle = json.load(open(os.path.join(SKILL, "massnahmen.json"), encoding="utf-8"))["massnahmen"]
    print(f"# {len(alle)} Einträge, für {A.PLATTFORM}: {len(A.massnahmen())}\n\n## Orte und Anker")
    orte(alle)
    print("\n## Dauerkontext")
    dauerkontext()
    print("\n## Hook-Wartezeit je Shell-Aufruf (alle aus Profil und Projekt parallel, ohne Plugins)")
    hookzeit()
    print("\n## Maßnahmen (S = Sitzungen mit Treffer, F = Fehler, A = Aufrufe)")
    massnahmen(A.massnahmen())
