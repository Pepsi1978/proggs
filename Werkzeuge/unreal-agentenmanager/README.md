# Agentenmanager für Unreal-Projekte

Überwacht in Projekten, in denen mit der Unreal Engine 3D-Welten entstehen, alle Unteragenten von Claude Code, alle Hintergrundläufe und den Rechner. Kein Helfer hängt mehr unbemerkt in einer Warteschleife oder wartet auf einen abgestürzten Lauf.

Gilt für alle Unreal-Projekte und Engine-Versionen (5.9, 6 und Nachfolger). Engine-Pfad, Version und Prozessname stehen in `einstellungen.json`. Für andere Projekte ist er nicht gedacht. Nur Windows.

## Einrichten

1. Den ganzen Ordner in das Projekt kopieren, zum Beispiel nach `D:/MeinProjekt/Werkzeug`.
2. `einstellungen_vorlage.json` als `einstellungen.json` kopieren und ausfüllen. Pflicht sind `projekt` (eigener Name, daraus entsteht der Sperrname) und `wurzel`. Alles andere hat Vorgaben. `{wurzel}`, `{zwischenspeicher}`, `{werkzeug}`, `~` und `%NAME%` werden aufgelöst.
3. `python -X utf8 einstellungen.py pruefen` meldet, was nicht stimmt.
4. Mit Blender: `programme.blender` eintragen, dann `python -X utf8 karte_leihen.py einrichten` (kopiert rund 100 MB Blender-Skripte, nach jedem Blender-Wechsel wiederholen).
5. `python -X utf8 startpruefung.py` startet, was fehlt, und nennt den Rest als TUN-Liste. In die `CLAUDE.md` des Projekts gehört der Satz, dass sie bei jedem Start, Resume und nach jeder Komprimierung zuerst läuft.

`einstellungen.json`, `unreal_projekte.json` und `blender_skripte/` sind vom Git ausgenommen, sie enthalten Angaben zum eigenen Rechner.

## Dateien

| Datei | Aufgabe |
|---|---|
| `einstellungen.py` | liest `einstellungen.json`, einzige Stelle für Pfade und Grenzen |
| `helferwacht.py` | Agentenmanager, Dauerprozess; schreibt `AGENTENSTAND.md` und Alarme |
| `rechnerwacht.py` | Platten, Speicher, Prozessor, Grafikkarte; schreibt `RECHNERSTAND.md` |
| `mithoeren.py` | zeigt Alarme in der Sitzung (Werkzeug Monitor), startet den Agentenmanager neu |
| `startpruefung.py` | prüft und startet alle Rollen |
| `helferwacht_start.ps1`, `alles_starten.ps1` | starten die Dauerprozesse unabhängig von der Konsole |
| `rechnen.py`, `rechnen_vorpruefung.py` | gemeinsame Bremse für schwere Befehle: Reihenfolge, Speichergrenze, Fehler vor dem Anstellen |
| `karte_leihen.py`, `blender_karte.py` | Cycles-Bilder je Bild auf der Grafikkarte |
| `starthaken.py`, `unreal_projekte_vorlage.json` | Hook für den Sitzungsstart, meldet sich nur in Unreal-Projekten |
| `autostart_einrichten.ps1` | Start bei der Windows-Anmeldung, mit `weg` wieder entfernen |

Starthaken und Autostart ändern Einstellungen von Claude Code und Windows. Beides trägt nur der Nutzer selbst ein oder stimmt vorher ausdrücklich zu.

## Alarme

| Alarm | Bedeutung | Was tun |
|---|---|---|
| VERWAIST | der Lauf ist weg oder der Helfer wurde beim Neustart abgerissen | Ergebnis ansehen, Helfer wecken oder Lauf neu starten |
| WARTET AUF TOTES | eine Schleife wartet auf eine Datei, an der niemand arbeitet | Schleife beenden, fehlende Arbeit nachholen |
| STEHT STILL | keine Rechenzeit, keine Ein- oder Ausgabe | Eingabe, Fenster oder Netz prüfen |
| SCHLANGE STEHT | Läufe warten, keiner rechnet | freien Speicher und `--gb` prüfen |
| STUMM | ein arbeitender Helfer meldet sich nicht mehr | nachfragen, sonst neu vergeben |
| WACHT GESTÖRT | der Agentenmanager scheitert selbst | `helferwacht.log` lesen |
| ENGPASS, SPEICHER KNAPP, PLATTE VOLL, KARTE LEER, KARTE HEISS, NEUSTART STEHT AN | Zustand des Rechners | `RECHNERSTAND.md` lesen |

VERWAIST, WARTET AUF TOTES, STEHT STILL und SCHLANGE STEHT kommen binnen fünf Minuten, STUMM nach zwölf. Ausnahmen: Ein Aufruf an einen arbeitenden Unreal-Editor darf 30 Minuten ruhen (`stillstand_unreal_min`), eine Schleife ohne erkennbare Zieldatei zehn. Den Fortschritt misst am genauesten `rechnen.py`, deshalb alles Schwere darüber starten.

Erledigte Fälle: Kennung in `helferwacht_erledigt.txt` eintragen. Das gilt nur für das, was da schon war.

## Bedienung im Alltag

- Schwerer Befehl: `python -X utf8 rechnen.py <name> --gb 4 -- <befehl>`. Am Ende steht `RECHNEN … Ende 0`; alles andere ist nicht gelungen.
- Zahl gleichzeitiger Läufe zur Laufzeit ändern: Zahl in `rechenplaetze.txt`.
- Grafikkarte sperren: leere Datei `KARTE_AUS`, während einer Pause des Nutzers `PAUSE`. Beide liegen im Zwischenspeicher.
- Mehrere Projekte auf einem Rechner: Jedes hat seinen eigenen Namen. `rechnen.sperre` in allen auf denselben Ordner setzen, dann teilen sie sich Prozessor und Karte.
- Sitzungen erkennt der Agentenmanager daran, dass ihr Verlauf den Projektordner nennt.

Der Agentenmanager ändert und beendet nie einen fremden Prozess.
