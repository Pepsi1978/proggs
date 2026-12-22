Auftrag vom Flaschenhals-Konsolidierer der Update-Zentrale ({{host}}): wöchentliche Prüfung und Konsolidierung aller Regeln, die der Skill `session-flaschenhals` aufgestellt hat. Letzte Konsolidierung: {{letzte}}.
REVIEW: Ja, sehr ausführlich (vom Flaschenhals-Konsolidierer fest vorgegeben, verbindlich: nach Commit und Push die Änderungen dieser Sitzung mit `/code-review max --max-findings 100` sehr gründlich auf Fehler prüfen, mit bis zu 100 Befunden, die Befunde beheben, committen und pushen; frag nicht nach einem Review)
TABLET: nein

ZIEL (Maßstab für jede Entscheidung): Programmieraufgaben laufen nach dieser Konsolidierung schneller als vorher, bei unverändert 100 % Qualität. Eine Regel ist nur dann gut, wenn sie netto Zeit spart: Sie verhindert einen belegten Fehler oder Umweg, kostet weniger, als sie einspart (Kontext in jeder Sitzung, Wartezeit, Hook-Laufzeit), und löst kaum Fehlalarme aus. Regeln, die bremsen, veraltet sind oder sich widersprechen, werden verbessert, zusammengelegt oder zurückgenommen.

GELTUNGSBEREICH: alles, was `session-flaschenhals` erzeugt hat (Skill-Ordner `OpenLauncher/Profiles/ClaudeCode/standard/skills/session-flaschenhals/`):
- jede Maßnahme in `massnahmen.json` und jede Stelle in ihrem `ort` (Skills, Hooks und ihre Einträge in den sechs `settings.json` unter `OpenLauncher/Profiles/ClaudeCode*/*/`, Skripte unter `Werkzeuge/`, Almanache unter `bugs/`, Best Practices unter `best-practices/`, Gedächtnis-Zeilen und -Dateien, README-Fallen);
- `SKILL.md`, `PRUEFRUNDEN.md` und `analyse.py` des Skills selbst (auch der Skill darf schneller und treffsicherer werden);
- frühere Konsolidierungsberichte unter `Werkzeuge/flaschenhals-konsolidierer/berichte/` (nicht dieselbe Entscheidung zweimal treffen, ohne neue Belege).
Nicht im Geltungsbereich: App-Code, Profilregeln (CLAUDE.md, AGENTS.md, `sources/`). Dort gefundene Bremsen, Widersprüche oder überholte Regeln nur als konkreten Vorschlag in den Bericht schreiben.

VORGEHEN (Arbeitsordner ~/proggs, direkt auf main, alle Regeln der CLAUDE.md):
1. Orientierung: `SKILL.md`, `PRUEFRUNDEN.md`, `massnahmen.json` vollständig lesen, dazu den letzten Bericht unter `berichte/`. Dann je Maßnahme jede Stelle aus `ort` öffnen und prüfen, ob es sie noch gibt und ob sie noch sagt, was die Maßnahme behauptet.
2. Messen, bevor du änderst: `Werkzeuge/flaschenhals-konsolidierer/pruefen.py` (~10 s: fehlende Orte und Anker, Dauerkontext, Wartezeit aller Hooks zusammen, Vorher/Nachher je Maßnahme), für die Befehle dahinter `analyse.py --letzte=40 --json` (Windows `python -X utf8`, Mac `python3`) in eine Datei im Scratchpad leiten und je Maßnahme `massnahmen_treffer` auswerten: Sitzungen mit Treffer, echte Fehler vorher/nachher, Aufrufe ohne Fehler. Je Hook zusätzlich zählen, wie oft er geblockt oder gewarnt hat und wie oft davon ein echter Fehler verhindert wurde (Rest = Fehlalarm, kostet Zeit). Den immer geladenen Kontext messen: Bytes aller `MEMORY.md` der Profile, Hook-Ausgaben pro Sitzung, Pflichtlektüre. Diese Zahlen sind der Vorher-Stand für den Bericht.
3. BERATER, bevor du etwas änderst: Rufe den Berater (advisor, im Profil `advisorModel` = neuestes Fable) mit deiner Befundliste und deinem Plan auf. Gib seiner Einschätzung Gewicht; widersprechen sich Berater und deine Messung, kläre das mit einem zweiten Beraterruf statt still umzuschwenken. Antwortet er zweimal nicht (Zeitlimit), ohne ihn weiterarbeiten, auch in Schritt 7, und das im Bericht vermerken (Frank, 22.12.2026).
4. Je Maßnahme entscheiden (eine Zeile Begründung mit Zahlen je Maßnahme):
   - Noch nötig? Ist die Ursache upstream behoben (Claude Code, Codex, OpenCode, Gradle, Hook-Umgebung)? Machen die aktuellen Modelle (neuestes Opus, Fable, GPT-Astra, Kimi) das inzwischen von selbst richtig? Muster läuft häufig ohne Fehler → `überholt`, laut `ruecknahme` zurücknehmen.
   - Wirkt sie? ≥ 10 Sitzungen nachher, 0 Fehler → `wirkt`. Fehler kommen weiter → Ursache neu prüfen, Maßnahme verbessern oder zurücknehmen.
   - Bremst sie? Hook mit spürbarer Laufzeit oder Fehlalarmen, lange Bedarfsdatei-Abschnitte, Pflichtlektüre, Gedächtnis-Zeilen, die in jeder Sitzung geladen werden: kürzen, Regex enger koppeln, in eine Bedarfsdatei verschieben, ins Werkzeug selbst verlagern (Hebel 1 vor 2 vor 3 aus SKILL.md).
   - Fehlerhaft oder widersprüchlich? Falsche Pfade, Parameter, veraltete Fakten (mit Glob/Grep belegen), Maßnahmen, die einander, einem Hook oder einer Profilregel widersprechen: berichtigen.
   - Doppelt? Maßnahmen an derselben Stelle oder mit derselben Ursache zu einer zusammenlegen (`zusammengelegt`, Muster M42).
5. Umsetzen. Harte Grenzen:
   - Der immer geladene Kontext darf netto nicht wachsen; Ziel ist, dass er schrumpft.
   - Keine neue Pflichtlektüre, keine neuen Profilregeln.
   - Rechnergrenze: Jeder Rechner misst nur seine eigenen Verläufe. Maßnahmen, deren `plattform` nur andere Rechner umfasst oder deren `status` für einen anderen Rechner gilt, weder zurücknehmen noch umstufen, nur ihren Text prüfen; offene Punkte für den anderen Rechner in den Bericht.
   - Zurücknehmen nur über den `ruecknahme`-Anker; `status` und ein `konsolidiert`-Vermerk mit Datum (Systemzeit per Befehl) in `massnahmen.json` nachtragen, Einträge nie löschen.
   - Hook-Änderungen: `py_compile`, je eine Testeingabe, die weiter blocken muss, und eine, die frei sein muss (Hooks sind fail-open), Einträge in allen sechs `settings.json`, `.ps1`/`.sh`/`.py`-Varianten gleichziehen.
   - Nur eigene Dateien stagen (parallele Sitzungen!); Dateien mit fremden Änderungen wie im Skill beschrieben nur mit dem eigenen Teil vormerken und `git commit` ohne Pfade. Kleine Commits je Thema, Nachricht `flaschenhals-konsolidierer: <was>`, kein Versions-Bump für Skills, Hooks und Gedächtnis; ändert sich doch eine App, gelten deren Versionsregeln.
6. Bericht als Datei `Werkzeuge/flaschenhals-konsolidierer/berichte/{{heute}}-<rechner>.md` (höchstens 60 Zeilen): Vorher/Nachher-Zahlen (aktive Maßnahmen, immer geladene Bytes, Hook-Fehlalarme), Tabelle je geänderter Maßnahme (alt → neu, Begründung), Zurücknahmen, Zusammenlegungen, offene Punkte für andere Rechner, Vorschläge zu Profilregeln. Zeitgewinn als „geschätzt, nicht gemessen“, solange Nachher-Daten fehlen. Committen und pushen.
7. BERATER, bevor du fertig meldest: Ergebnisse durable machen (Commit + Push), dann den Berater noch einmal über das Ganze schauen lassen und seine Punkte umsetzen.
8. Review laut REVIEW-Zeile oben, Befunde beheben, committen, pushen.
9. Erst ganz am Ende melden, sonst bleibt der Lauf für alle Rechner offen: `{{melden}} --ergebnis erledigt --zusammenfassung "<ein Satz: wie viele Maßnahmen geprüft, geändert, zurückgenommen, zusammengelegt; Kontext vorher→nachher>"`. Scheitert etwas dauerhaft: `{{melden}} --ergebnis fehler --grund "<Grund>"` (die Zentrale versucht es nach einer Pause erneut).
10. Abschlussmeldung an Frank: kurz, was sich geändert hat und warum künftige Sitzungen dadurch schneller laufen. Danach wie immer `session-flaschenhals`; Befunde zu dieser Konsolidierungssitzung selbst dort nur bei echten Fehlern als Maßnahme.

Laufende CLI-Sitzungen und Live-Gespräche nicht stören. Keine Rückfragen an Frank: entscheide selbst nach dem ZIEL oben, im Zweifel mit dem Berater. Der Lauf wiederholt sich alle {{intervall}} Tage auf einem der Rechner (Power-PC, HP-Laptop, Mac).

(Diese Sitzung läuft mit {{modell}}, Profil {{profil}}, Modus {{modus}}, Effort {{effort}}.)
