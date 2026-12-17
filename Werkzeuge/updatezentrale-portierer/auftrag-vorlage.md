Auftrag vom {{karte}} der Update-Zentrale ({{host}}): Neue Funktionen der {{quellname}} (`{{quelle}}/`) in die {{zielname}} (`{{ziel}}/`) portieren, soweit portierbar. Zuletzt abgeglichen bis Repo-Stand {{bis}}; dieser Lauf gilt bis {{basis}}.
REVIEW: Ja, sehr ausführlich (vom {{karte}} fest vorgegeben, verbindlich: nach Commit und Push alle Portierungen dieser Sitzung mit `/code-review max --max-findings 100` sehr gründlich auf Fehler prüfen, mit bis zu 100 Befunden, die Befunde beheben, committen und pushen; frag nicht nach einem Review)
TABLET: nein

ZIEL: Beide Update-Zentralen können dasselbe. Was Frank in der {{quellname}} neu gebaut oder verbessert hat (neue Karten, neue Provider, neue Knöpfe, neue Prüf- und Update-Logik, Fehlerbehebungen, bessere Texte) und auf der Zielplattform sinnvoll laufen kann, läuft danach auch in der {{zielname}}, funktionsgleich, mit den Mitteln der Zielplattform (C#/WPF unter Windows, Swift/AppKit am Mac, winget ⇄ brew, Aufgabenplanung ⇄ LaunchAgent, `.ps1` ⇄ `.sh`). Bestehende Funktionen der {{zielname}} bleiben unverändert erhalten.

KANDIDATEN (Commits, die nur `{{quelle}}/` geändert haben und keine Portierung sind; neueste zuerst):
{{kandidaten}}
{{schonportiert}}
Alle Änderungen im Detail: `{{logbefehl}}`. Bereits im Gleichschritt gebaute Commits (beide Ordner zugleich) sind hier schon herausgefiltert.

VORGEHEN (Arbeitsordner ~/proggs, direkt auf main, alle Regeln der CLAUDE.md):
1. Verstehen: Jeden Kandidaten lesen (`git show <commit>`) und in Funktionen zerlegen (was kann der Nutzer danach, was ist nur interne Verbesserung). Dazu `UpdaterZentrale-macOS/PORTING.md` (Gleichstandstabelle) und beide README. Beim Erstabgleich ohne Kandidaten die Zentralen Karte für Karte und Provider für Provider vergleichen.
2. Einordnen je Funktion: (a) fehlt im Ziel und ist portierbar → portieren; (b) im Ziel schon vorhanden oder gleichwertig gelöst → nichts tun; (c) nicht portierbar (plattformgebunden, etwa nur unter macOS vorhandene Werkzeuge ohne Gegenstück) → begründet als „nicht portierbar“ festhalten. Gemeinsame Teile (`Werkzeuge/…`, Python-Skripte, `programs.json`-Felder) zuerst prüfen: Oft braucht das Ziel nur die Karte.
3. BERATER, bevor du etwas änderst: Rufe den Berater (advisor) mit deiner Einordnungsliste und deinem Portierplan auf. Gib seiner Einschätzung Gewicht; widersprechen sich Berater und deine Belege, kläre das mit einem zweiten Beraterruf.
4. Portieren: idiomatisch für die Zielplattform, gleiche Zustände, Texte und Abläufe wie in der Quelle (deutsche Oberfläche), Kartenkatalog `{{ziel}}/programs.json` mitziehen, `PORTING.md` und README des Ziels nachführen. Harte Grenzen:
   - Nur `{{ziel}}/` und gemeinsam genutzte Werkzeuge ändern. Die {{quellname}} nicht umbauen (außer einem offensichtlichen Fehler, den du beim Lesen findest: dann eigener Commit mit Begründung).
   - Nie ungebauten Code auf main: bauen mit `{{bauen}}`. Was sich hier nicht bauen lässt, nicht committen, sondern als offenen Punkt melden.
   - Keine laufenden Updates, CLI-Sitzungen oder Live-Gespräche stören: während der Arbeit nur prüfbauen, installiert wird genau einmal ganz am Ende (Schritt 7).
   - Versionsregel: je Commit mit App-Änderung {{version}} genau einmal bumpen, Zeit per Befehl. Kurz vor dem Bump neu holen (parallele Sitzungen vergeben sonst dieselbe Version).
   - Nur eigene Dateien stagen (parallele Sitzungen!); kleine Commits je Funktion.
   - PFLICHT-MARKIERUNG: Jede Commit-Nachricht dieser Sitzung enthält wörtlich „({{markierung}})“, z. B. `{{ziel}} (<version>): <was> ({{markierung}})`. Ohne sie hält der Portierer der Gegenrichtung deine Portierung für eine neue Funktion und portiert sie zurück.
5. BERATER, bevor du fertig meldest: Ergebnisse durable machen (Commit + Push), dann den Berater über das Ganze schauen lassen und seine Punkte umsetzen.
6. Review laut REVIEW-Zeile oben (`/code-review max --max-findings 100`) über alle Portierungen dieser Sitzung, Befunde beheben, Version bumpen, committen, pushen (Markierung nicht vergessen).
7. PFLICHT-INSTALLATION (nie weglassen, eine nur gebaute Fassung nützt Frank nichts): die {{zielname}} mit dem Endstand installieren, über ihr Selbst-Update-Skript `{{installieren}}`, mit dem höchsten erlaubten Zeitlimit (es zeigt Frank ein Ja/Nein-Fenster und startet danach die neue Fassung). Beschäftigt ist die Zentrale nur, solange `{{standdatei}}` `"laeuft": true` (außer bei `"art": "pruefung"`) oder `"fortsetzung": true` zeigt (Rest eines Sammellaufs nach dem Selbst-Update) und die `zeit` darin (Unix-Sekunden) höchstens 60 s alt ist: dann vorher auf ihr Ende warten, höchstens zwei Stunden. Eine letzte Zeile „plan“ in `sammellaeufe.jsonl` beweist das nicht, nach einem Absturz oder Beenden der App bleibt sie für immer stehen. `UPDATEZENTRALE_UPDATE_STATUS=started` = installiert; `cancelled`/`no-answer` = nicht erneut starten, in der Abschlussmeldung nennen.
8. Immer melden, auch bei `cancelled`, `no-answer` oder offenen Punkten: Eine Sitzung ohne Meldung sperrt die Richtung 24 Stunden, und die nächste beginnt von vorn. Erst nach Schritt 7, sonst bleibt die Portierung für alle Rechner offen: `{{melden}} --ergebnis erledigt --zusammenfassung "<ein Satz: wie viele Funktionen geprüft, portiert, nicht portierbar>"`. Scheitert etwas dauerhaft: `{{melden}} --ergebnis fehler --grund "<Grund>"` (die Zentrale versucht es nach einer Pause erneut). Das `--bis` im Befehl nicht ändern: Was nach {{basis}} an der Quelle dazukam, prüft der nächste Lauf.
9. Abschlussmeldung an Frank: kurz, was portiert wurde, was nicht portierbar war und warum, was offen bleibt, und ob installiert wurde (Status aus Schritt 7). Danach wie immer `session-flaschenhals`.

Keine Rückfragen an Frank: entscheide selbst nach dem ZIEL oben, im Zweifel mit dem Berater.

(Diese Sitzung läuft mit {{modell}}, Profil {{profil}}, Modus {{modus}}, Effort {{effort}}; Richtung {{richtung}}, Stand {{heute}}.)
