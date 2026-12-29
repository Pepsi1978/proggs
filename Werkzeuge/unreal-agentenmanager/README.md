# Agentenmanager für Unreal-Projekte

Überwacht in Projekten, in denen mit der Unreal Engine 3D-Welten entstehen, alle Unteragenten von Claude Code, alle Hintergrundläufe und den Rechner. Kein Helfer hängt mehr unbemerkt in einer Warteschleife oder wartet auf einen abgestürzten Lauf. Dazu verteilt die Sammlung Arbeit an zwei Partner-KIs (Astra über `codex`, Neon über `agy`) und sorgt dafür, dass alle Kontingente zum Zurücksetzen genau aufgebraucht sind. Claude leitet. Den Ablauf beschreibt der Skill `unreal-3d-welt`.

Gilt für alle Unreal-Projekte und Engine-Versionen (5.9, 6 und Nachfolger). Engine-Pfad, Version und Prozessname stehen in `einstellungen.json`. Für andere Projekte ist er nicht gedacht. Nur Windows.

## Einrichten

**Schnellweg:** `python -X utf8 einrichten.py MeinProjekt D:/MeinProjekt --engine D:/UnrealEngine/UE_5.9` zeigt, was entstünde, mit `--los` legt er es an: Ordner, Werkzeuge, `einstellungen.json`, `CLAUDE.md`, `FAHRPLAN.md`, `WORTLAUT.md`, `WEITER_HIER.md`, Themenliste. Er überschreibt nichts und startet nichts. Danach Schritte 3 bis 5.

Von Hand:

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
| `kontextwacht.py`, `kontextwacht_start.ps1` | Kontextwächter, Dauerprozess: ab 80 % Füllung schreibt er selbst `NOTSTAND.md` und mahnt bei 80, 90 und 95 % die Übergabe an; lernt die Grenze aus jeder Komprimierung |
| `kontingentwacht.py`, `kontingentwacht_start.ps1` | Kontingentwächter, Dauerprozess: vergleicht alle 5 min Soll und Ist von Claude, Astra und Neon, schreibt `KONTINGENTSTAND.md` und Alarme |
| `partner.sh`, `partner.py` | gibt Astra oder Neon einen Auftrag; je Thema ein Ordner mit fortlaufender Sitzung, mehrere Themen gleichzeitig, immer Denkstufe xhigh |
| `partner_schlange.py`, `partner_schlange_start.ps1` | Partner-Schlange, Dauerprozess: startet wartende Aufträge je nach Kontingentlage, rund um die Uhr |
| `schreibrecht.py` | mehrere KIs ändern dieselben Projektdateien: sperren, sichern, Buch führen, Rückweg |
| `einrichten.py`, `vorlagen/` | neues Projekt anlegen; Vorlagen für Projektregeln, Fahrplan, Wortlaut, Übergabe, Regelprüfung, Partner-Regeln und die Themenliste der Realitätsagenten |
| `mithoeren.py` | zeigt Alarme in der Sitzung (Werkzeug Monitor), startet den Agentenmanager neu |
| `startpruefung.py` | prüft und startet alle Rollen |
| `helferwacht_start.ps1`, `alles_starten.ps1` | starten die Dauerprozesse unabhängig von der Konsole |
| `rechnen.py`, `rechnen_vorpruefung.py` | gemeinsame Bremse für schwere Befehle: Reihenfolge, Speichergrenze, Fehler vor dem Anstellen |
| `karte_leihen.py`, `blender_karte.py` | Cycles-Bilder je Bild auf der Grafikkarte |
| `unreal_lage.py` | läuft das Spiel, hält der Editor eine große Karte, wie viel Grafikspeicher ist frei; rund 10 ms statt 450 ms über PowerShell und nvidia-smi |
| `trockenlauf/trockenlauf.py` | spielt eine bash-Kette samt allen darin aufgerufenen Skripten nach, ohne echte Dateien anzufassen |
| `trockenlauf/pruefe_neues.py` | prüft Kontingentwächter, Partner, Schlange, Schreibrecht und Einrichten mit erfundenen Zählerständen und Schein-KIs, ohne echte KI |
| `skriptregeln.py` | findet vor dem Einbau, was Unreal ablehnt oder abstürzen lässt, doppelte Konsolenbefehle, Karten mit verlorenem Kanal |
| `absturz_lesen.py` | liest ein Speicherabbild (.dmp) ohne Debugger, mit Namen aus den .pdb |
| `starthaken.py`, `unreal_projekte_vorlage.json` | Hook für den Sitzungsstart, meldet sich nur in Unreal-Projekten |
| `autostart_einrichten.ps1` | Start bei der Windows-Anmeldung, mit `weg` wieder entfernen |

Starthaken und Autostart ändern Einstellungen von Claude Code und Windows. Beides trägt nur der Nutzer selbst ein oder stimmt vorher ausdrücklich zu.

## Alarme

| Alarm | Bedeutung | Was tun |
|---|---|---|
| KONTEXT | das Gespräch ist fast voll, die Übergabe älter als die Schwelle | sofort vollständige Übergabe schreiben, dann weiterarbeiten |
| KONTINGENT ZU LANGSAM | am Ende bliebe etwas ungenutzt | sofort mehr Aufträge, bei Astra und Neon in die Schlange |
| KONTINGENT ZU SCHNELL | wäre vor dem Zurücksetzen leer | Aufträge strecken, zu der KI mit freiem Kontingent verlagern |
| KONTINGENT ZURÜCKGESETZT | neuer Zeitraum | sofort wieder nach Soll Aufträge geben |
| KONTINGENT GRENZE, UNLESBAR | aufgebraucht; Quelle liefert nichts | nur noch das Wichtigste; Anmeldung und Programm prüfen |
| PARTNER FERTIG | Ergebnis liegt im Themenordner | selbst prüfen, dann einplanen |
| PARTNER OHNE ANTWORT, PAUSE | gescheitert; nach drei Fehlschlägen eine Stunde Pause | `.txt` und `fehler_*` im Themenordner lesen, Auftrag aus `gescheitert/` zurücklegen |
| PARTNER SCHLANGE LEER | Kontingent frei, nichts wartet | neue Aufträge ablegen oder `partner_schlange.py fuellen` |
| VERWAIST | der Lauf ist weg oder der Helfer wurde beim Neustart abgerissen | Ergebnis ansehen, Helfer wecken oder Lauf neu starten |
| WARTET AUF TOTES | eine Schleife wartet auf eine Datei, an der niemand arbeitet | Schleife beenden, fehlende Arbeit nachholen |
| STEHT STILL | keine Rechenzeit, keine Ein- oder Ausgabe | Eingabe, Fenster oder Netz prüfen |
| SCHLANGE STEHT | Läufe warten, keiner rechnet | freien Speicher und `--gb` prüfen |
| STUMM | ein arbeitender Helfer meldet sich nicht mehr | nachfragen, sonst neu vergeben |
| LANGSAM | ein Lauf rechnet, schreibt aber seit 25 Minuten nichts | Skript ansehen, eine Aufgabe einzeln messen (typisch: np.convolve mit langem Kern statt fftconvolve, Suchbaum in der Schleife gebaut); erst nach Vergleich ersetzen |
| WACHT GESTÖRT | der Agentenmanager scheitert selbst | `helferwacht.log` lesen |
| ENGPASS, SPEICHER KNAPP, PLATTE VOLL, KARTE LEER, KARTE HEISS, NEUSTART STEHT AN | Zustand des Rechners | `RECHNERSTAND.md` lesen |

VERWAIST, WARTET AUF TOTES, STEHT STILL und SCHLANGE STEHT kommen binnen fünf Minuten, STUMM nach zwölf. Ausnahmen: Ein Aufruf an einen arbeitenden Unreal-Editor darf 30 Minuten ruhen (`stillstand_unreal_min`), eine Schleife ohne erkennbare Zieldatei zehn. Den Fortschritt misst am genauesten `rechnen.py`, deshalb alles Schwere darüber starten.

Erledigte Fälle: Kennung in `helferwacht_erledigt.txt` eintragen. Das gilt nur für das, was da schon war.

## Kontingente und Partner

- **Quellen:** Claude aus der Datei, in die die Regelprüfung einträgt (`kontingentwacht.py claude <Prozent> "<TT.MM.JJJJ HH:MM>" <Helfer>`, die Antwort enthält auch einen Vorschlag für die Zahl der Helfer), Astra aus den Codex-Protokollen auf der Platte, Neon aus `agy usage`. Nicht vorhandene Partner aus `kontingent.quellen` streichen.
- **Genauigkeit:** Die Zähler springen in ganzen Prozent. Ein deutlicher Ausreißer fällt nach 25 Minuten auf, bei kleinem Soll dauert ein Urteil einige Stunden. Eine Reserve gibt es nicht.
- **Auftrag:** `bash partner.sh neon wasser auftrag.md`, im Hintergrund starten. Ohne `neu` läuft das Gespräch des Themas weiter. Rückgabe 0 heißt: fehlerfrei und mit Antwort. `--trocken` zeigt nur den Befehl.
- **Rechte:** Vorgabe ist der eigene Themenordner im Sandkasten. `partner.ohne_rueckfragen: true` gibt vollen Zugriff ohne Rückfragen, bei `codex` und `agy` mit deren ausdrücklich als gefährlich bezeichneten Schaltern. Das entscheidet nur der Nutzer. Unter Windows lehnte Codex im Sandkasten im Praxisbetrieb auch Lesebefehle ab.
- **Schreiben im Projekt:** über `schreibrecht.py nehmen <wer> <Dateien>` und `frei`. Erlaubte Ordner stehen in `schreibrecht.erlaubt`, dazu `schreibrecht.repo`; Schlüsseldateien, `.env`, Einstellungen, Spielstände und Wortlautdateien sind immer gesperrt, `schreibrecht.nie` ergänzt. Es ist eine Absprache mit Sicherung, keine technische Schranke.
- **Schlange:** `partner_schlange/<neon|astra>/<Rang>_<thema>.md` im Zwischenspeicher. Wie viele zugleich laufen, steht je Lage in `schlange.gleichzeitig`. **Schutz für Unreal:** Unter 35 GB freiem Arbeitsspeicher, über 70 % zugesagtem Speicher oder über 27 GB belegtem Grafikspeicher startet nichts Neues (`schlange.platz`, an den eigenen Rechner anpassen). Anhalten: leere Datei `PARTNER_PAUSE`; laufende Aufträge enden normal.

## Vor einem großen Einbau

1. `python -X utf8 trockenlauf/trockenlauf.py einbau.sh dateien` zeigt, welche Dateien geschrieben würden. Verschachtelte Skripte laufen im selben Schatten mit. Windows selbst verweigert dem Prozessbaum jedes Schreiben außerhalb des Schattenordners, auch auf Umwegen (voller Programmpfad, `eval`, Python ohne `open`). Ausnahme: Ordner, die das eigene Konto namentlich freigeben, etwa das Benutzerprofil. Dort schützt nur die Umleitung.
2. `python -X utf8 skriptregeln.py pruefen <Ordner mit Unreal-Skripten>`, danach `skriptregeln.py konsole` nach jeder Änderung am Spielcode.
3. Karten, die mehrere Schritte teilen: `skriptregeln.py formen <Ordner> merken` vorher, `pruefen` nachher.

Aus Erfahrung:
- Die Fernsteuerung von Unreal 5.9 lehnt Skripte mit `subprocess.run`, `time.sleep`, `urlopen` und ähnlichen Aufrufen ganz ab, auch wenn die Zeile nie erreicht würde. Solche Rechnungen vorher außerhalb ausführen.
- „Gerechnet“ gilt nur, solange jede Eingangsdatei dieselbe Prüfsumme hat. Zeitstempel oder ein Merkzettel genügen nicht.
- Eine Liste bekannter Hinweise gehört an genau eine Stelle, nicht in jedes Paket.
- Zwei Konsolenbefehle mit demselben Namen: Unreal gibt den ersten frei, beim Beenden greift dessen Aufräumer ins Leere. Der Absturz bleibt unbemerkt, weil alles schon gespeichert ist, aber jedes Beenden dauert 60 s länger (Zeitgrenze des Absturzmelders), so lange bleiben Arbeits- und Grafikspeicher belegt. Hinweis im Protokoll: „Console object named … already exists“.
- Python-Rechnungen mit numba: `NUMBA_NUM_THREADS` vor dem ersten `import numba` setzen, sonst starten so viele Fäden, wie der Rechner Kerne hat. `rechnen.py` setzt zusätzlich `OMP_WAIT_POLICY=PASSIVE`. Gemessen auf 12 zugeteilten Kernen: ein kleiner Aufruf 14 statt 0,09 ms.
- `robocopy @m` mit einem einzelnen Text in `$m` zerlegt PowerShell in Buchstaben (Rückgabe 16). Immer ein Feld `@('/E')` oder den Schalter direkt schreiben. Nach dem Nachziehen auf eine neue Platte auch überzählige Dateien suchen, sonst tauchen gelöschte Kartenteile (`__ExternalActors__`) wieder auf.
- Editor und Spiel dürfen verschiedene Texturvorräte haben: `r.Streaming.PoolSize` nach dem Start nur im Editor per Konsolenbefehl setzen, sonst wird der Grafikspeicher mit einer großen Karte zu knapp.

## Bedienung im Alltag

- Schwerer Befehl: `python -X utf8 rechnen.py <name> --gb 4 -- <befehl>`. Am Ende steht `RECHNEN … Ende 0`; alles andere ist nicht gelungen.
- Zahl gleichzeitiger Läufe zur Laufzeit ändern: Zahl in `rechenplaetze.txt`.
- Hält der Editor mehr als `karte.editor_gb` (Vorgabe 25 GB), zeichnen Hintergrundbilder auf dem Prozessor, damit das Editorbild nicht leidet.
- Grafikkarte sperren: leere Datei `KARTE_AUS`, während einer Pause des Nutzers `PAUSE`. Beide liegen im Zwischenspeicher.
- Mehrere Projekte auf einem Rechner: Jedes hat seinen eigenen Namen. `rechnen.sperre` in allen auf denselben Ordner setzen, dann teilen sie sich Prozessor und Karte.
- Sitzungen erkennt der Agentenmanager daran, dass ihr Verlauf den Projektordner nennt.

Der Agentenmanager ändert und beendet nie einen fremden Prozess. `partner.py` beendet nur seinen eigenen Aufruf, wenn die Zeitgrenze erreicht ist.
