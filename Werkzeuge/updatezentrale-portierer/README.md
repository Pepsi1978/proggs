# UpdateZentrale-Portierer

Hält die beiden Update-Zentralen auf Funktionsgleichstand. Zwei Richtungen, beide mit demselben Skript `portierer.py`:

| Richtung | Karte | Zentrale | Quelle → Ziel |
|---|---|---|---|
| `mac-nach-windows` | macOS-UpdateZentrale-Portierer | Windows `UpdateZentrale` | `UpdaterZentrale-macOS/` → `UpdateZentrale/` |
| `windows-nach-mac` | Windows-UpdateZentrale-Portierer | Mac `UpdaterZentrale-macOS` | `UpdateZentrale/` → `UpdaterZentrale-macOS/` |

Ohne `--richtung` gilt die Richtung der Plattform (Windows: mac-nach-windows, Mac: windows-nach-mac).

## Ablauf

1. `status` liest das Buch `daten/<richtung>.json` auf origin/main und zählt die Kandidaten: Commits seit `bisCommit`, die
   Code oder Katalog der Quelle ändern (nicht nur Doku, Tests oder die Version), aber nicht zugleich Code im Ziel
   (Gleichschritt = schon portiert) und keine Markierung „Portierung von macOS“/„Portierung von Windows“/„Gleichstand“ tragen
   (sonst Ping-Pong zwischen den Richtungen). Gingen im Ziel nur README oder Katalog mit, bleibt der Commit Kandidat.
2. Fällig, wenn es Kandidaten gibt und der neueste mindestens `ruheMinuten` alt ist; ohne Buch fällig (Erstabgleich).
3. „Aktualisieren“ ruft `portierer.py starten`: Anspruch per Push (nur ein Rechner je Richtung gewinnt), der Stand
   `basis` (origin/main) wird festgehalten, Auftrag aus `auftrag-vorlage.md`, dann eine OpenLauncher-Sitzung mit dem
   neuesten Opus aus `OpenLauncher/models.json`, Profil minimal, Schnellmodus, Effort high. Startet nicht, solange
   UpdateZentrale-Optimierer oder Flaschenhals-Konsolidierer laufen (gleiche Dateien).
4. Die Sitzung ordnet jede neue Funktion ein (portieren / schon da / nicht portierbar), portiert, baut,
   committet mit der Markierung, macht ein Standard-Review (zwei Agenten, höchstens 20 Befunde)
   (`/code-review high --max-findings 20`) und meldet `portierer.py melden --richtung … --bis <basis> --ergebnis erledigt`.
   `bisCommit` wird genau `basis`: Was während der Sitzung an der Quelle dazukam, prüft der nächste Lauf.

Der versteckte Anmeldestart der Zentrale liest nur, er startet nie eine Sitzung.

## Befehle

| Befehl | Wirkung |
|---|---|
| `status` / `pruefen` | liest Buch und Kandidaten, Zustand `aktuell`, `faellig`, `laeuft`, `blockiert`, `unbekannt` (offline) |
| `starten` | beansprucht die Richtung und schreibt den Auftrag; den Launcher startet die Zentrale |
| `melden --ergebnis erledigt\|fehler --bis <commit>` | Abschluss der Sitzung; `erledigt` setzt `bisCommit` |
| `freigeben` | gibt den Anspruch zurück (Launcher-Start gescheitert), der Versuch zählt nicht |

Windows `python -X utf8 Werkzeuge/updatezentrale-portierer/portierer.py <befehl> --richtung mac-nach-windows`, Mac
`python3 … --richtung windows-nach-mac`. Testschalter mit Präfix `UZPORT_` (`UZPORT_SIM`, `UZPORT_KANDIDATEN`,
`UZPORT_MODELS`, `UZPORT_HOST`, `UZPORT_JSON`, `UZPORT_FREMDER_LAUF`).

## Einstellungen (`konfig.json`)

`ruheMinuten` 60, `ersterLaufTage` 30, `claimStunden`, `maxVersuche`, `fehlerPauseStunden`, `launcher` mit Profil, Modus
und Effort. Den Prompt ändert man in `auftrag-vorlage.md`, ohne Neubau der Zentralen.
