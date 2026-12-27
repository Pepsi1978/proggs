---
name: session-flaschenhals
description: >
  Letzter Schritt jeder Programmiersitzung: wertet deren echten Verlauf aus (Wartezeiten, Fehler, Doppelarbeit) und setzt
  belegte, knappe Beschleunigungen selbst um, auch nach einmaligen Fehlern, ohne Rückfragen.
  Auch auf Zuruf: "Sitzung auswerten", "Flaschenhälse", "warum hat das so lange gedauert".
---

# Session-Flaschenhals

Messender Rückblick auf Basis des JSONL-Verlaufs. Ziel: künftige ähnliche Aufgaben schneller, bei gleicher Qualität. Läuft
**nach** allem anderen (Abschlussmeldung, Review-Frage erledigt), **stellt keine Fragen**, ändert **keinen App-Code**.
Budget: unter 3 min und 15k Tokens. Nichts Neues und keine Sofort-Korrektur (Schritt 2) → nach Schritt 3 mit einer Zeile enden.

## 1. Messen

```
python -X utf8 "<skills>/session-flaschenhals/analyse.py" --diese --letzte=15
```
Mac und Hostinger-Server: `python3`. Zuerst diese Sitzung, darunter der Vergleich der 15 jüngsten Arbeitssitzungen aller drei
Profile (ohne leere Tests und Konsolidierungen) samt Wirkung der Maßnahmen. Liest nur, ~1 s (Verläufe im GB-Bereich bis ~20 s), < 2k Tokens. `--json` liefert die
vollen Befehle hinter Fehlern und Treffern; eine Sitzungs-ID statt `--diese` wertet eine andere Sitzung aus.
- `[bekannt: Mxx]` an einem Fehler: diese Maßnahme verbessern, keine neue.
- „Hook-Sperren“: jede ansehen. Fehlalarm → Hook schärfen, er kostet jedes Mal eine Neuausgabe des Befehls.
- Andere CLIs (Codex, OpenCode): nur `--letzte=15`, die eigene Sitzung aus dem Gedächtnis nach denselben Kriterien einordnen.

## 2. Einordnen

- Zeit kommt in drei Töpfen: **Werkzeug** (Befehle, Builds), **Modell** (Denken/Schreiben), **Frank/Ruhe** (Antwortzeit, Pausen,
  Hintergrund). Frank/Ruhe ist nie ein Befund gegen den Agenten.
- **Grundsatz (Frank, 08.11.2026): Netto-Zeitgewinn entscheidet, nicht die Häufigkeit.** Jeder Fehler, jeder vermeidbar langsame
  Befehl und jede Doppelarbeit, die Agent-Zeit gekostet hat, ist ein Kandidat, **auch einmalig**. Umsetzen, wenn eine knappe
  Maßnahme ihn künftig verhindert und das System dadurch nirgends langsamer wird. Normale Entwicklungsarbeit (roter Build, der
  gefixt wurde) ist kein Befund.
- **Kontext-Kosten sind die Grenze.** Was in jeder Sitzung mitgeladen wird (MEMORY.md, Hook-Ausgaben), kostet jedes Mal; was nur
  bei Bedarf gelesen wird (Skill, Almanach, Best Practice, Skript), fast nichts. Daher: **einmalig** → nur Hebel 1 und 2 aus
  Schritt 4, höchstens ~3 Zeilen je Stelle; **wiederkehrend** (≥ 2 Sitzungen, aktuelle mitgezählt, der Vergleich lässt sie weg) → auch Hebel 3. Nie lange
  Abschnitte, nie neue Pflichtlektüre.
- **Sofort-Korrektur:** Fehlende oder falsche Angabe (Pfad, Datei- oder Parametername, „nicht gefunden“) in einer Bedarfsdatei →
  dort sofort berichtigen, nur die Tatsache, kein `massnahmen.json`-Eintrag, zählt nicht zum Limit aus Schritt 4.
  Commit-Nachricht `session-flaschenhals: <ort> berichtigt`.
- Vor jeder Maßnahme die Ursache belegen: Kommandos hinter dem Befund ansehen (`--json`) und gegenprüfen, wie oft dasselbe Muster
  **ohne** Fehler lief. Den richtigen Wert belegen (Glob/Grep, Nachstellen), nicht raten. Ohne klare Ursache: keine Maßnahme.

## 3. Bekannte Maßnahmen prüfen (`massnahmen.json`)

Der Vergleich nennt vorher/nachher (Sitzungen mit Treffer, Fehler, Aufrufe) einzeln nur bei Fehlern oder „Kandidat wirkt“.
- ≥ 10 Sitzungen nachher, Fehler 0 → `status: wirkt`.
- Fehler kommen nachher weiter → `wirkungslos`: Ursache neu prüfen oder laut `ruecknahme` zurücknehmen.
- Muster läuft nachher wieder häufig **ohne** Fehler (Ursache upstream behoben) → `überholt`: Kontextzeile laut `ruecknahme`
  entfernen. So wächst die Pflichtlektüre nicht.
- `messbar: false` → nie automatisch bewerten, nur laut `pruefung` von Hand. `DATUM UNLESBAR` / `STATUS FEHLT` → berichtigen.
- Vor jeder Einstufung die Treffer ansehen, nur echte Fehler zählen: `--letzte=15 --json` (~130k Zeichen) in eine Datei im
  Scratchpad leiten und nur die betroffene Maßnahme lesen. Aufbau: Liste je Sitzung (`datei`, `beginn`, …);
  `massnahmen_treffer` = `{"Mxx": [{quelle, werkzeug, befehl, auszug}]}`, `fehler_befehle` = `[{quelle, werkzeug, befehl, fehler}]`.
- `status` gilt je Rechner: Misst nur eine Plattform, `{"windows": "wirkt", "mac": "aktiv", "linux": "aktiv"}` schreiben.

## 4. Umsetzen (höchstens 3 Maßnahmen je Lauf, je ≤ 3 Dateien; Sofort-Korrekturen zählen nicht mit)

Ursache nach Direktive 3 (`claude-code-setup/docs/rules/resilient-bugfixing.md`): 5×Warum, verwandte Stellen, Funktionserhalt.
Hebel in dieser Reihenfolge, der erste passende gewinnt:
1. **Ursache im Werkzeug/Skript beheben** (Skill, Hook, Werkzeuge/…): kostet keinen Kontext.
2. **Vorhandene Stelle ergänzen**, die nur bei Bedarf gelesen wird: passender Skill, Almanach unter `bugs/`, Best Practice.
3. **Eine Zeile** im `MEMORY.md` des aktiven Profils (≤ 200 Zeichen, Detail in eigener Memory-Datei), nur bei wiederkehrenden
   Befunden und nur, wenn Hebel 1 und 2 nicht greifen.

Nie: neue Profilregeln, CLAUDE.md/AGENTS.md ändern, App-Code ändern, neue Pflicht-Lesedateien. Das nur als Vorschlag berichten.

Jede Maßnahme in `massnahmen.json` eintragen: `id`, `titel`, `datum` (Systemzeit per Befehl, `Get-Date -Format yyyy-MM-ddTHH:mm`
bzw. `date +%Y-%m-%dT%H:%M`), `beleg` (Zahlen), `ort` (Liste voller Repo-Pfade), `fehler_regex`/`aufruf_regex` (+ `werkzeug`, bei
Bau/Git `Bash|PowerShell`, `min_zeilen`) für die Wirkungsprüfung, `fehler_am_aufruf: true`, wenn `fehler_regex` eine Hook-Meldung
ist, die auch andere Fälle auslösen, `auch_ohne_fehlerstatus: true` für Zeitlimit-Meldungen (tragen kein `is_error`),
`auch_lesebefehle: true`, wenn der Fehler im Suchbefehl selbst entsteht (M36), `pruefung`, `ruecknahme` (eindeutiger Textanker,
nie „letzter Absatz“ oder „Zeile N“), `kosten`, `status: aktiv`, `plattform` (Liste, nur wo die Ursache auftritt:
`windows`/`mac`/`linux`; weglassen = alle). Jeder Rechner misst nur seine eigenen Verläufe.

**Präzision vor Vollständigkeit (Frank, 19.11.2026):** `fehler_regex` eng an den echten Fehlertext und den Aufruf koppeln;
Lese-/Suchaufrufe zählen nie. Trifft die Regex auch normale Arbeit → `messbar: false`. Ohne prüfbare Regex und ohne Prüfweg von
Hand keine Maßnahme. Gleiche Stelle oder gleiche Ursache wie eine vorhandene → dort einlegen (`zusammengelegt`, Beispiel M42).

**Gegenprüfung vor dem Eintragen:** Maßnahmen an derselben Stelle und die Profilregeln lesen; eine Ausnahme darf die Grundregel
nicht aushebeln, ein Ablauf keinem Hook widersprechen. Bei Hooks außerdem:
- Sperren, die auf dem Befehlstext in der Befehlszeile der eigenen Shell beruhen, erst nach Prüfung des Übergabewegs
  (PRUEFRUNDEN.md; Windows meist stdin bzw. Umgebungsvariable).
- `py_compile`, je eine Eingabe, die weiter blocken muss, und eine, die frei sein muss (fail-open: ein Fehler schaltet ihn stumm).
- Laufzeit nur für alle Hooks zusammen messen: Sie laufen parallel, der langsamste zählt (M92).

## 5. Funktionserhalt und Abschluss

- Geänderte Skripte einmal ausführen (mindestens Syntaxprüfung), Diff lesen: nichts entfernt, nichts geschluckt.
- Nur eigene Dateien vormerken (parallele Sitzungen!). Hat eine Datei fremde Änderungen (oft `MEMORY.md`), nur den eigenen Teil
  vormerken (`git hash-object -w` + `git update-index --cacheinfo`) und dann **`git commit` ohne Pfadangabe**: Mit Pfaden nimmt
  git die ganze Arbeitskopie der Datei mit. Vorher `git diff --cached --name-only` prüfen. Nachricht:
  `session-flaschenhals: <maßnahme>`, kein Versions-Bump. Danach
  `git fetch -q origin && git rebase --autostash origin/main && git push`; nie `git pull`, es scheitert neben einem parallelen
  fetch, auch mit `origin main` (M71). Nur Versioniertes committen: Das Windows-Gedächtnis liegt im Repo, Mac- und
  Server-Gedächtnis nur lokal.
- **Überall wirksam:** Jede Maßnahme muss auf Windows, macOS und dem Hostinger-Server in allen OpenLauncher-Profilen (minimal,
  standard, strict) und für jedes Modell greifen, außer die Ursache gibt es nur auf einer Plattform (`plattform`). Dafür:
  - einen Hook in alle sechs `settings.json` (`ClaudeCode/*`, `ClaudeCodeMac/*`; der Server erzeugt seine aus `ClaudeCodeMac`);
  - Skriptvarianten (`.py`, `.sh`, `.ps1`) gleich ziehen, besser eine Logik mit Hüllen;
  - Gedächtnis-Zeilen in eine Bedarfsdatei im Repo legen statt nur ins Windows-`MEMORY.md`. Am Mac und auf dem Server nie nur ins
    lokale Gedächtnis schreiben: Das wird nicht abgeglichen, die anderen Rechner würden den Fehler wiederholen;
  - liegt die Ursache in einem Launcher (`OpenLauncher`, `OpenLauncherMac`, `OpenLauncherServer`), alle drei angleichen.

  Was im Repo liegt, holen sich alle Rechner von selbst: vor jedem CLI-Start, der Server zusätzlich alle 5 Minuten. Codex und
  OpenCode kennen keine Claude-Hooks: Dort gilt nur, was in Skills und Skripten steht. Das gehört in den Bericht.

## 6. Bericht (höchstens 8 Zeilen)

Zeittöpfe dieser Sitzung · wiederkehrende Befunde · einmalige Befunde (kurz) · neue/geprüfte Maßnahmen mit Ort · Eigenaufwand
(Skriptlaufzeit, Gesamtdauer des Laufs) · Zeitgewinn: **„geschätzt, nicht gemessen“**, bis `massnahmen.json` Nachher-Daten hat.
Commit/Push ja/nein.
