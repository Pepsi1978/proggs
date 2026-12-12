Auftrag vom UpdateZentrale-Optimierer der Update-Zentrale ({{host}}): Prüfung und Verbesserung der Update-Zentralen selbst, alle {{intervall}} Tage. Letzte Prüfung: {{letzte}}.
REVIEW: Ja, sehr ausführlich (vom UpdateZentrale-Optimierer fest vorgegeben, verbindlich: nach Commit und Push die Änderungen dieser Sitzung mit `/code-review max --max-findings 100` sehr gründlich auf Fehler prüfen, mit bis zu 100 Befunden, die Befunde beheben, committen und pushen; frag nicht nach einem Review)
TABLET: nein

ZIEL (Maßstab für jede Entscheidung): Die Update-Zentrale ist der zentrale Ort, an dem alles auf Franks Rechnern und Geräten aktuell gehalten wird. Nach dieser Sitzung arbeitet sie fehlerfreier, robuster und schneller als vorher, bei unverändert 100 % Qualität: Jedes Update kommt sicher und vollständig an, wird korrekt erkannt und korrekt bestätigt, nichts wird übersprungen, zerstört oder doppelt gemacht. Schneller nur dort, wo die Qualität gleich bleibt.

GELTUNGSBEREICH:
- Windows: `UpdateZentrale/` (WPF, C#): Providers, Services (UpdateKette, Installation, Kommandozeile …), ViewModels, `programs.json`, Tests.
- Mac: `UpdaterZentrale-macOS/` (Swift/AppKit): dieselben Teile, `programs.json`, `build.sh`.
- Die Werkzeuge, die Karten aufrufen: `Werkzeuge/jarvis-verteilung/`, `Werkzeuge/ki-modelle/`, `Werkzeuge/flaschenhals-konsolidierer/`, `Werkzeuge/updatezentrale-optimierer/`, die Skripte aus den `reposkript`-Karten (u. a. `OpenLauncher/update-launcher.ps1`/`.sh`, `rebuild-overlay.ps1`), soweit es um ihr Zusammenspiel mit der Zentrale geht.
- Besonders die großen Updates: Jarvis (Verteilung auf Handy, Tablet, PCs), OpenLauncher, TVO/CVO, OpenCode-Sitzung, KI-Modelle und die Zentrale selbst (Selbst-Update).
- Frühere Berichte unter `Werkzeuge/updatezentrale-optimierer/berichte/` (nicht dieselbe Entscheidung zweimal treffen, ohne neue Belege; offene Punkte von dort zuerst).
Nicht im Geltungsbereich: der App-Code von Jarvis, OpenLauncher, Overlays usw. selbst und die Profilregeln (CLAUDE.md, AGENTS.md, `sources/`). Dort Gefundenes nur als konkreten Vorschlag in den Bericht.

VORGEHEN (Arbeitsordner ~/proggs, direkt auf main, alle Regeln der CLAUDE.md):
1. Orientierung: beide README (`UpdateZentrale/README.md`, `UpdaterZentrale-macOS/README.md`), den letzten Bericht unter `berichte/`, `git log --since="{{intervall}} days ago" -- UpdateZentrale UpdaterZentrale-macOS Werkzeuge` (was hat sich seit der letzten Prüfung geändert? Neue Karten und Änderungen zuerst prüfen). Dazu die echten Läufe: Verlaufs- und Protokolldateien der Zentrale (`%LOCALAPPDATA%\UpdateZentrale`, am Mac `~/Library/Application Support/UpdaterZentrale`) sowie die Bücher unter `Werkzeuge/*/daten/`: welche Karten sind zuletzt gescheitert, hängen geblieben, wurden „nicht verifiziert“, haben lange gedauert?
2. Fehlerjagd je Karte und je Provider, Windows und Mac nebeneinander: Logikfehler (falsche Zustandsübergänge, Versionsvergleich, Fingerabdruck/Verifikation, Abbruch, Zeitlimits, Wettläufe zwischen Rechnern, parallele Läufe), Fehlerbehandlung (verschluckte Fehler, „aktuell“ trotz Fehler, fehlende Rückgabe eines Anspruchs), Datenverlust-Risiken (Deinstallation, Überschreiben, Signatur-Konflikte), Prozess-Handling (beenden/neu starten, geerbte Handles, versteckter Anmeldestart darf nur lesen), Abweichungen zwischen Windows- und Mac-Fassung, `programs.json` gegen die Wirklichkeit (Pfade, IDs, Prozesse, Versionsquellen). Jeden Befund mit Datei:Zeile und einem konkreten Ablauf belegen, der den Fehler auslöst.
3. Flaschenhälse messen, bevor du änderst: Dauer je Karte aus den Protokollen, unnötig serielle Schritte, doppelte `git fetch`/Netzabrufe, zu lange Zeitlimits oder Wartezeiten, Karten, die bei „aktuell“ trotzdem teure Arbeit machen. Diese Zahlen sind der Vorher-Stand für den Bericht.
4. BERATER, bevor du etwas änderst: Rufe den Berater (advisor; im Profil `advisorModel` = Alias `fable`, also immer das neueste Fable) mit deiner Befundliste und deinem Plan auf. Gib seiner Einschätzung Gewicht; widersprechen sich Berater und deine Belege, kläre das mit einem zweiten Beraterruf statt still umzuschwenken.
5. Umsetzen, nach Schwere sortiert (Datenverlust und falsches „aktuell“ zuerst, dann Logikfehler, dann Geschwindigkeit, dann Verbesserungen). Harte Grenzen:
   - Cross-Platform: jede Änderung an einer Zentrale in der anderen gleichziehen (C# ⇄ Swift, `.ps1` ⇄ `.sh`), außer sie betrifft nur eine Plattform.
   - Zu jedem behobenen Fehler ein Test (Windows `UpdateZentrale/Tests`, Python-Werkzeuge `unittest`), der ohne den Fix scheitert.
   - Keine laufenden Updates, CLI-Sitzungen oder Live-Gespräche stören; die Zentrale in dieser Sitzung nicht installieren, nur prüfbauen (`dotnet build`; der Mac-Bau läuft auf dem Mac).
   - Versionsregeln: Je Commit mit App-Änderung `<Version>` in `UpdateZentrale/UpdateZentrale.csproj` bzw. `CFBundleVersion`/`CFBundleShortVersionString` in `UpdaterZentrale-macOS/UpdaterZentrale/Info.plist` genau einmal bumpen, Zeit per Befehl.
   - Nur eigene Dateien stagen (parallele Sitzungen!); kleine Commits je Thema, Nachricht `UpdateZentrale (<version>): <was>` bzw. `updatezentrale-optimierer: <was>`.
6. Bericht als Datei `Werkzeuge/updatezentrale-optimierer/berichte/{{heute}}-<rechner>.md` (höchstens 80 Zeilen): geprüfte Karten, Befunde mit Schwere (behoben / offen), Vorher/Nachher-Zahlen zu Dauer und Fehlerquote, Zeitgewinn als „geschätzt, nicht gemessen“, solange Nachher-Daten fehlen, offene Punkte für den anderen Rechner (Mac-Bau und Mac-Läufe prüft nur der Mac), Vorschläge außerhalb des Geltungsbereichs. Committen und pushen.
7. BERATER, bevor du fertig meldest: Ergebnisse durable machen (Commit + Push), dann den Berater noch einmal über das Ganze schauen lassen und seine Punkte umsetzen.
8. Review laut REVIEW-Zeile oben (`/code-review max --max-findings 100`, Effort max), Befunde beheben, Version bumpen, committen, pushen.
9. Erst ganz am Ende melden, sonst bleibt der Lauf für alle Rechner offen: `{{melden}} --ergebnis erledigt --zusammenfassung "<ein Satz: wie viele Karten geprüft, Fehler gefunden/behoben, was schneller wurde>"`. Scheitert etwas dauerhaft: `{{melden}} --ergebnis fehler --grund "<Grund>"` (die Zentrale versucht es nach einer Pause erneut).
10. Abschlussmeldung an Frank: kurz, was gefunden und verbessert wurde und was offen bleibt. Danach wie immer `session-flaschenhals`.

Keine Rückfragen an Frank: entscheide selbst nach dem ZIEL oben, im Zweifel mit dem Berater. Der Lauf wiederholt sich alle {{intervall}} Tage auf einem der Rechner (Power-PC, HP-Laptop, Mac); wurde er auf einem Rechner gemacht, ist er auf den anderen bis zur nächsten Fälligkeit erledigt.

(Diese Sitzung läuft mit {{modell}}, Profil {{profil}}, Modus {{modus}}, Effort {{effort}}.)
