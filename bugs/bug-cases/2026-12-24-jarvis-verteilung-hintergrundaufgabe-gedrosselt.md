# Jarvis-Verteilung: Laptop bleibt auf alter Version, Karte meldet nur „übergeben“ (24.12.2026)

> Behoben in `Werkzeuge/jarvis-verteilung/jarvis_verteilung.py` und `UpdateZentrale/update-zentrale.ps1` (UpdateZentrale 1.3.177). macOS nicht betroffen (keine Aufgabenplanung, App liegt fest in /Applications).

## Symptom

- HP-Laptop auf Jarvis 1.0.64, freigegeben war 1.0.92. Jeder Lauf der Karte endete mit „an die Hintergrundaufgabe übergeben“, danach geschah nichts. Letztes Ergebnis der Aufgabe `JarvisVerteilung`: 0x1.
- Übergaben an Claude Code scheiterten mit „OpenLauncher nicht gefunden: …\Temp\claude\…\scratchpad\wt\…“.

## Ursachen

1. **Gedrosselte Aufgabe:** Die Aufgabe war ohne `-Priority` registriert. Der Standard 7 heißt „unter normal“ samt niedriger E/A-Priorität, und alle Kindprozesse (git, dotnet) erben das. Im Akkubetrieb kam `git fetch` in vier Minuten nicht voran, im Terminal dauerte derselbe Befehl 0,7 s. Beleg: Priorität des hängenden Laufs von Hand auf Normal gesetzt, nach 14 s lief er weiter und begann die Installation.
2. **Stille Fehler:** `pythonw` hat keine Konsole. Ein Abbruch (Zeitgrenze von git) stand in keinem Protokoll, und die Karte wartete nicht auf das Ergebnis.
3. **App aus einem Neben-Arbeitsbaum:** Eine Sitzung hatte `update-zentrale.ps1` in ihrem Temp-Arbeitsbaum gestartet. Die App leitet ihren Repo-Pfad aus dem Ort der exe ab; nach dem Aufräumen des Ordners fand sie weder OpenLauncher noch das Jarvis-Skript.

## Vorbeugung

- Aufgabe mit `-Priority 4`; die UpdateZentrale registriert sie bei der ersten Prüfung nach jedem Start neu.
- Hintergrundläufe schreiben Ergebnis und Abbrüche nach `%LOCALAPPDATA%\JarvisVerteilung\verlauf.log` und `ergebnis.json`. Die Karte wartet darauf (Prüfen 2 min, Installieren 30 min) und zeigt das echte Ergebnis.
- Im Hintergrundlauf gilt die 60-Sekunden-Grenze für den Start einer Portierungssitzung nicht mehr (15 min).
- `update-zentrale.ps1` leitet aus einem Neben-Arbeitsbaum oder Temp-Klon an den Haupt-Checkout um und baut dort denselben Commit.

## Merksatz

Jede geplante Aufgabe, die git, dotnet oder eine CLI startet, braucht `-Priority 4` (siehe auch `2026-12-05-openlauncher-geplante-aufgabe-akkubetrieb.md`). „Übergeben“ ist kein Ergebnis.
