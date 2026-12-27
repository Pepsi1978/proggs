# UpdateZentrale-Optimierer

Prüft alle 8 Tage die Update-Zentralen selbst (Windows `UpdateZentrale`, Mac `UpdaterZentrale-macOS`): jede Karte, jeden
Provider und die Werkzeuge, die sie aufrufen, besonders die großen Updates (Jarvis, OpenLauncher, Overlays, KI-Modelle,
die Zentrale selbst). Ziel: Fehler, Logikfehler und Flaschenhälse finden und beheben, damit die Zentrale bei gleicher
Qualität zuverlässiger und schneller aktualisiert.

## Ablauf

1. Beide Zentralen zeigen die Karte „UpdateZentrale-Optimierer“ mit letzter und nächster Prüfung.
2. Fällig ist sie, wenn die letzte Prüfung auf irgendeinem Rechner (Power-PC, HP-Laptop, Mac) mindestens 8 Tage her ist.
   Wurde auf dem Mac geprüft, ist sie auf Windows bis zur nächsten Fälligkeit „aktuell“ (gemeinsames Buch auf origin/main).
3. „Aktualisieren“ ruft `optimierer.py starten`: Anspruch per Push ins Buch `daten/stand.json` (nur ein Rechner gewinnt),
   Auftrag aus `auftrag-vorlage.md`, dann eine OpenLauncher-Sitzung mit dem neuesten Opus aus `OpenLauncher/models.json`,
   Profil minimal, Schnellmodus, Effort xhigh.
4. Die Sitzung wertet Läufe aus, belegt Fehler und Flaschenhälse, behebt (Windows und Mac gleich),
   schreibt einen Bericht nach `berichte/`, macht ein Standard-Review (zwei Agenten, höchstens 20 Befunde) (`/code-review high --max-findings 20`)
   und meldet `optimierer.py melden --ergebnis erledigt --zusammenfassung "…"`.

Der versteckte Anmeldestart der Zentrale liest nur, er startet nie eine Sitzung.

## Befehle

| Befehl | Wirkung |
|---|---|
| `status` / `pruefen` | liest das Buch (nur lesen), Zustand `aktuell`, `faellig`, `laeuft`, `blockiert`, `unbekannt` (offline) |
| `starten` | beansprucht den Lauf und schreibt den Auftrag; den Launcher startet die Zentrale |
| `melden --ergebnis erledigt\|fehler` | Abschluss der Sitzung; `erledigt` setzt `letztePruefung` |
| `freigeben` | gibt den Anspruch zurück (Launcher-Start gescheitert), der Versuch zählt nicht |

Windows `python -X utf8 Werkzeuge/updatezentrale-optimierer/optimierer.py <befehl>`, Mac `python3 …`.
Testschalter wie beim Flaschenhals-Konsolidierer, Präfix `UZOPT_` (`UZOPT_SIM`, `UZOPT_MODELS`, `UZOPT_HOST`, `UZOPT_JSON`).

## Auswertung der Protokolle

`auswerten.py [--seit JJJJ-MM-TT] [--pfad N]` liest nur und fasst zusammen, was auf diesem Rechner lief und was nicht klappte: Updates,
Probleme je Ursache (`logs/probleme.jsonl` der Zentrale, für ältere Tage die Diagnose), Fehler aus den `verlauf.log` der Werkzeuge, Dauer
der Prüfläufe und Befehle, kritischer Pfad. Ohne `--seit` ab der letzten Prüfung. Grundlage jedes Prüflaufs.

## Einstellungen (`konfig.json`)

`intervallTage` 8, `claimStunden`, `maxVersuche`, `fehlerPauseStunden`, `launcher` mit Profil, Modus und Effort.
Den Prompt ändert man in `auftrag-vorlage.md`, ohne Neubau der Zentralen.

Die Mechanik ist bewusst eine eigenständige Kopie von `Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py`, damit
Umbauten dort diesen Lauf nicht brechen.
