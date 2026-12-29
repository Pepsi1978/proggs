# Unreal: Weltbau-Ablauf, Leistung, Rechnernutzung und Absturzschutz

**Stand:** 25.12.2026 15:35 · **Gültig für:** Unreal Engine 5.9.0 unter Windows 11, große Naturwelten, Bau weitgehend per Editor-Python.
**Herkunft:** Epic-Doku, Vorträge, Engine-Quelltext, eigene Logs und Messungen (RTX 5090, 32 Threads, 128 GB RAM, Welt 9 × 13 km). Tiefer als die Kurzfassung in `unreal-engine.md`, Abschnitte 8 bis 10.

**Kennzeichen:** [B] belegt: Doku, Vortrag, Log, Messung oder eigener Test · [Q] Engine-Quelltext oder Projektdatei · [S] nur Suchauszug oder Zweitquelle · [A] abgeleitet, nicht erprobt.

## Kurzcheck

- **Reihenfolge:** Messen und Sichern → Grobform → Referenzaufbau bei neutralem Licht → Musterstück bis zur Abnahme → Skalieren → Licht und Wetter → Leistung laufend → Inhalt.
- **Teuerste Fehler:** Skalieren vor abgenommenem Musterstück, Gelände oder Uferlinie nach der Bepflanzung ändern, Straßen und Baufelder erst nach dem Wald, Tonwerte zum Kaschieren verstellen.
- **Budget 4K60 / 4K100 (GPU, ms):** Nanite 4,5/2,8 · Schatten 3,0/1,7 · Lumen 3,5/2,0 · Wasser 1,0/0,6 · Himmel und Wetter 1,2/0,7 · Hochskalieren und Nachbearbeitung 1,8/1,3 · Reserve 1,7/0,9.
- **Messen** nur im eigenen Spiel oder gepackt, feste Kamerafahrten, 95 % der Bilder unter 16,7 ms.
- **Raytracing-Szene** klein halten: Ziel unter 100.000 Instanzen, Gras ausschließen.
- **Texturbedarf:** `3840 / (2·d·tan(FOV/2))` Texel je Meter. 4K auf 2 bis 2,5 m Kachel reicht im Stehen, 8K erst unter 1 bis 1,5 m Abstand.
- **Python-Bauskripte** mit `await asyncio.sleep(0)` beginnen, Autosave aus, selbst speichern, `ScopedSlowTask` nur als `with`.
- **Zwischenspeicher auf NVMe,** nie auf SATA-QLC. Nanite-Gelände kalt 452 s, mit Cache 71 s.
- **Shader-Worker** von 16 auf 28 heben (`PercentageUnusedShaderCompilingThreads=12.5`).
- **Nanite-Landscape-Bau:** `landscape.Nanite.MaxSimultaneousMultithreadBuilds` ist in 5.9.0 wirkungslos (`WaitLaunchNaniteBuild()` auskommentiert; berichtigt 29.12.2026, Quelltext 5.9.0: LandscapeNaniteComponent.cpp:286); je Stück bis 30 GB, Editor vorher frisch starten und nichts Großes nebenher rechnen.
- **Lange Schritte mit Editor im Hintergrund** laufen lassen, USER-Objekte überwachen: warnen ab 3000, Neustart ab 6000.
- **Neustart-Regel:** über 40 GB privat immer, vor einem Nanite-Bau schon über 25 GB.
- **Vor jedem Speichern** `Editor.AsyncAssetCompilationFinishAll`.

- **Tempo beim Fahren (28.12.2026):** bewegte Sonne verwirft alle Schattenseiten, also in Schritten drehen; `ResolutionLodBiasDirectional` nicht unter 0 ohne Messung; WPO-Wind mit Disable Distance (Cache-Verhalten `Rigid` nur für starre Netze ohne WPO/Wind, bewegte Bäume brauchen `AUTO`, sonst springende Schatten; berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 13); Bodenrauschen aus Texturen statt Hashes. Einzelheiten unten in „Tempo in offenen Welten“.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`, Abschnitte 8 und 9.

## 1. Phasen, Abnahme, teure Fehler

### 1.1 Belegt aus großen Produktionen

- Matt Oztalay (Epic), Unreal Fest Chicago 2026: Die 60-Bilder-Umgebung steht, **bevor das erste Objekt gesetzt wird**, Skalierungsstufe auf High festhalten, laufend überwachen [S, Konferenzbericht].
- Epic: Früh und oft auf der Zielhardware messen; der Editor ersetzt das nicht [B].
- City Sample: Die Erzeugung läuft in fester Abhängigkeitsfolge (Stadtplan, Straßen, Hochstraße, Grundstücke, dann Gebäude und Boden, zuletzt Möbel, Decals, Ton). Gebäude kommen erst, wenn die Hochstraße steht [B].
- Far Cry 5: Die Welt wird nachts vollständig neu erzeugt, deterministisch und in kleinen Teilstücken; Handkorrekturen überleben die Neuerzeugung [S]. Aufgabe laut GDC-Ankündigung: 100 km² bei täglich wechselndem Gelände [B].
- Horizon Zero Dawn: Platzierung datengetrieben, **deterministisch und lokal stabil**, gesteuert durch 2D-Karten (etwa 4 MB je km²) [B].
- Electric Dreams: Handgebaute Zusammenstellungen setzen den Stil, PCG verteilt sie [S]. Die Beispielwelt misst 4 x 4 km, mit Testkarten je Einzeltechnik (Waldfläche, Felswand, Graben, Spline) [B].
- Witcher-4-Demo: Gelände als Grundschicht, Felsen und Bäume als PCG-Schicht darüber [S]; 60 Bilder je Sekunde auf PS5 mit Hardware-Lumen, Nanite Foliage und Skinning statt Verformung im Material [S].
- Ein Nordwald-Künstler (80.lv): Referenztafel, grober Blockout mit Grundformen um einen Blickpunkt, gleichzeitig grobes Licht [S].

### 1.2 Phasen [A]

„Messen und Sichern“ steht ganz vorn, das neutrale Licht kommt vor dem Musterstück.

| Phase | Inhalt | Abnahme (Startwerte) |
|---|---|---|
| P0 Messgrundlage | Sicherung, feste Kamerafahrten, gepackter Testbau | Wiederherstellung einmal geprobt; 5 Fahrten liefern CSV; gepackter Bau startet und zeigt Wald und Gras |
| P1 Blockout | Echte Form, Wasserspiegel, Trassen, Baufelder, Maßstab | Ufer weicht höchstens 2 m (Raster) von amtlichen Daten ab; Spiegel aus dem Raster gemessen; zu Fuß ohne Durchfallen; Maßstab an bekannten Gegenständen und Figur geprüft |
| P2 Referenzaufbau | Neutrales Licht, Referenzkameras, Vergleichswerkzeug | 12 Kameraposen; Horizont und markante Punkte höchstens 1 bis 2 % der Bildhöhe versetzt; Belichtung fest; Kalibrierkarte vorhanden |
| P3 Musterstück | 30 x 30 m mit Boden, Baumfuß, Ufer, Wasser | Werte aus Abschnitt 2 erfüllt; nichts schwebt; keine Wiederholung in vier Blickrichtungen; Budget aus Abschnitt 4 gehalten; Ja des Auftraggebers |
| P4 Skalierung | Regeln auf die ganze Welt | Zweimal gebaut ergibt gleiche Zahlen; 20 Stichproben-Orte ohne Fehler; reservierter Speicher unter 80 % |
| P5 Licht und Wetter | Tageszeit, Wolken, Nebel, Regen, Wind | 5 Zustände (Mittag, Abend, Morgennebel, Regen, Nacht) je mit Bild und Messung; unter 0,5 % ausgefressene Pixel am Tag |
| P6 Leistung (laufend, am Ende Schlussrunde) | Budget je Pass | alle Fahrten: 95 % der Bilder unter 16,7 ms, offene Ansichten im Mittel nahe 10 ms, keine Hänger über 33 ms, Grafikspeicher unter 28 GB |
| P7 Inhalt | Figur, Schwimmen, Boot, Fahrzeug, Siedlung, Spielaufgaben | je eine Testkarte; kein Budget-Rückschritt in den 5 Fahrten |

### 1.3 Teure Fehler in der Reihenfolge, in der sie entstehen [A]

1. Messen und Sichern erst spät. Dann ist unklar, welcher Schritt das Budget oder die Welt zerstört hat.
2. Geländeform oder Uferlinie **nach** der Bepflanzung ändern.
3. Straßen, Dorf, Lager und Anlegestellen erst nach dem Wald planen: Trasse, Geländeanschluss und Ausschlussmasken müssen alles Spätere steuern.
4. Belichtung und Filmkurve zum Kaschieren von Material- oder Lichtfehlern verstellen.
5. Skalieren, bevor das Musterstück abgenommen und gemessen ist.
6. Handschritte im Editor, die kein Skript wiederholt.
7. Bei jedem Lauf alle Akteure löschen und neu anlegen: mit One File Per Actor entstehen jedes Mal neue Dateien und wachsen den LFS-Speicher.
8. Wind erst am Ende einschalten: Animation macht Schattenseiten je Bild ungültig [B], die Kosten kommen dann als Überraschung.
9. Gepackten Bau erst am Schluss probieren (Nanite Foliage ist experimentell [B]; Berichte über Abstürze mit PVE-Netzen [S] und fehlende Grass-Karten im Paket [S]).

## 2. Referenzabgleich

### 2.1 Belegt

- **Basisfarben** (Epic-Tabelle, lineare Intensität, mit Polfilter gemessen): Holzkohle 0,02; frischer Asphalt 0,02; alter Asphalt 0,08; nackte Erde 0,13; grünes Gras 0,21; Wüstensand 0,36; frischer Beton 0,51; Neuschnee 0,81 [B]. In sRGB umgerechnet etwa 39 (0,02), 101 (0,13), 126 (0,21), 232 (0,81).
- **18-%-Grau:** Epic richtet Licht an einer rauen Kugel mit 0,18 aus und liest sie in „Visualize HDR“; Belichtungswerte sind EV100 [B/S].
- **Kalibrierobjekt:** `Engine/Content/EditorMeshes/ColorCalibrator/SM_ColorCalibrator` liegt in der Engine [Q].
- **Photogrammetrie (DICE, GDC 2016):** Farbtafel bei jeder Aufnahme, Stapel-Kalibrierung automatisiert, Licht aus der Albedo entfernen, 16 Bit [B].
- **FLIP (NVIDIA):** Maß für sichtbare Unterschiede zwischen Bild und Referenz, `pip install flip-evaluator`, Aufruf `flip -r ref.png -t test.png` [B]. Für eine Zahl empfehlen die Autoren den Mittelwert.
- **Unreal Screenshot Comparison:** Functional Screenshot Test mit freigegebenem Sollbild, Toleranzen lokal und global [B].
- **Kameraanpassung:** Unreal hat dafür kein eingebautes Werkzeug; üblich ist fSpy oder ein vorab gelöster Kamerasatz [S]. RealityScan kann Posen samt Brennweite und Verzeichnung als CSV ausgeben, die Achsen-Konvention ist zu prüfen [S].
- **Basisfarbe auslesen:** Szenenaufnahme mit `SCS_BaseColor` [Q].

### 2.2 Verfahren [A]

1. **Referenzsatz:** 12 Ansichten: 4 Überblick aus der Luft, 4 Augenhöhe, 4 Boden aus 0,5 bis 2 m.
2. **Gleiche Kamera:** Luftbilder in RealityScan ausrichten und Pose, Brennweite, Entzerrung in `CineCameraActor` übernehmen; Seitenverhältnis gleich. Für Handyfotos Brennweite aus EXIF, Standort von Hand an 3 bis 4 markanten Punkten.
3. **Belichtung:** Aus EXIF `EV100 = log2(N² / t) - log2(ISO / 100)`. In Unreal manuelle Belichtung mit diesem Wert, Sonne nach Datum und Uhrzeit der Aufnahme. Filmkurve, lokale Belichtung und Sättigung auf **Vorgabe**.
4. **Farbkarte:** Vor Ort Farbtafel und Graukarte mitfotografieren (RAW), je Lichtlage. Bis dahin nur Verhältnisse vergleichen (Fels zu Moos zu Nadeln), nicht absolute Farben.
5. **Vergleich Foto gegen Render:** nicht Pixel gegen Pixel (Nadeln und Blätter liegen anders), sondern je **Maskenfläche** (Fels, Moos, Nadeln, Gras, Krone, Wasser, Himmel): Mittelwert in CIELAB mit ΔE2000, Helligkeits-Perzentile 5/50/95, Detailkontrast (Streuung des Hochpassbilds), Texturfrequenz. Startgrenzen: ΔE2000 höchstens 5 bis 8, Median-L* ±5, Kontrast ±20 %. Endgültig entscheidet das Auge im Überblendbild.
6. **Vergleich Render gegen Render** (nach jedem Bauschritt): FLIP-Mittelwert gegen das freigegebene Sollbild; Alarmschwelle aus zwei unveränderten Läufen bestimmen (Rauschpegel mal 2).
7. **Albedo-Prüfung per Skript:** je Bodenmaterial Basisfarbe in flacher Draufsicht aufnehmen, linear mitteln. Plausibel: Nadeln und feuchte Erde 0,03 bis 0,13; Moos, Gras, Blätter 0,05 bis 0,25; Granit mit Flechten 0,15 bis 0,35; nichts unter 0,02 oder über 0,85. Die Bereiche für Wald, Moos und Granit sind **nicht** durch eine Tabelle belegt. Abweichungen melden, nicht umfärben, sondern einen passenderen Scan wählen.

## 3. Texeldichte: wann 8K lohnt [A]

Benötigte Texel je Meter in Bildmitte, 3840 Pixel breit: `3840 / (2 · Abstand · tan(FOV/2))`. Streifender Blick und anisotrope Filterung ändern daran wenig.

| Abstand | FOV 75° | FOV 90° | Typische Lage |
|---|---|---|---|
| 0,3 m | 8.340 | 6.400 | Zapfen in der Hand, Pfanne, Fisch |
| 0,6 m | 4.170 | 3.200 | hocken, liegen |
| 1,0 m | 2.500 | 1.920 | hocken |
| 1,6 m | 1.560 | 1.200 | Ich-Perspektive, Blick vor die Füße |
| 2,5 m | 1.000 | 770 | Verfolgerkamera |
| 4 m | 630 | 480 | Verfolgerkamera, weiter |
| 8 m | 310 | 240 | Mittelgrund |

Angebot: 4K auf 2 m = 2.050, auf 3 m = 1.370; 8K auf 2 m = 4.100, auf 3 m = 2.730 Texel je Meter.

- **4K auf 2 bis 2,5 m Kachel reicht** für stehende Ich-Perspektive und Verfolgerkamera.
- **8K bringt sichtbar mehr** erst unter etwa 1 bis 1,5 m Kameraabstand (bei 4 m Kachel unter etwa 2 bis 2,5 m), also beim Hocken, Liegen, bei Fels zum Anfassen, Gegenständen in der Hand und Stammrinde direkt vor dem Gesicht.
- Wo 8K gewünscht ist: 8K als Quelle behalten, aber mit **Virtual Textures** (nur sichtbare Stufen im Speicher) statt `never_stream`. Dafür müssen die Abtastungen im Custom-Knoten auf VT-fähige Knoten oder korrekte UV-Angaben umgestellt werden. Das ist ein eigener Prüfschritt. Zur Entscheidung beide Fassungen blind in 0,6 m und 1,6 m vergleichen.

## 4. Leistungsbudget und Messmethode

### 4.1 Belegt

- Lumen ist auf Konsolen auf etwa **4 ms bei 60 und 8 ms bei 30 Bildern** ausgelegt, gerechnet in 1080p und mit TSR auf 4K; High ist die 60er-Stufe [B]. Raytracing-Szene unter 100.000 Instanzen halten; `r.RayTracing.Culling=3`, `Radius`, `Angle`; große, überlappende Netze und Gras aus dem Raytracing nehmen [B].
- **DLSS** auf RTX 5090 bei 4K im Performance-Modus: Preset K 0,87 ms, M 1,05 ms, L 1,37 ms (Laufzeit der Bibliothek ohne Renderer) [B].
- **TSR:** Die Verlaufsstufe läuft in Ausgabeauflösung; Verlauf mit 200 % ist etwa viermal so teuer wie mit 100 %; unter 50 % Renderanteil nur in Ausnahmen [B].
- **Nanite Foliage:** 100.000 bewegte Knochen etwa 0,1 ms; Animation endet bei kleinen Bildschirmgrößen (`r.Skinning.DefaultAnimationMinScreenSize`, Vorgabe 0,1) [B].
- **Messen:** `stat gpu` ist bei CPU-Bindung unzuverlässig; für saubere Passzeiten `r.RDG.AsyncCompute 0` (nur zum Messen); Schatten in Tiefen- und Projektionsanteil trennen; `trace.enable counters,vsm` für Insights [B].
- **Werkzeuge in 5.9:** Plugin `AutomatedPerfTesting` (Sequenz-, Standkamera- und Replay-Tests) [Q]; laut Forum mit fertiger Engine teils ohne Bauskripte [S]. `PerfreportTool.exe` und `CSVCollate.exe` liegen unter `Engine/Binaries/DotNET/CsvTools` [Q]. Neu: MCP-`PerfToolset` und Insights-MCP (experimentell) [B].
- **Wasser:** Stellschrauben `r.Water.SingleLayer.DepthPrepass`, `.DistanceFieldShadow`, `.Reflections`, `.DownSampleFactor` [S].

### 4.2 Budget [A]

Renderauflösung 4K60: DLSS Quality (1440p) oder TSR 67 %. 4K100: DLSS Performance (1080p). Frame Generation zählt **nicht** zum Ziel.

| Posten | 60 Bilder (16,7 ms) | 100 Bilder (10 ms) |
|---|---|---|
| Nanite (Sichtbarkeit und Basisdurchlauf: Gelände, Bäume, Fels, Streu) | 4,5 | 2,8 |
| Virtual Shadow Maps (Tiefen und Projektion) | 3,0 | 1,7 |
| Lumen (Indirekt, Spiegelung, Szene, Raytracing-Struktur) | 3,5 | 2,0 |
| Wasser | 1,0 | 0,6 |
| Himmel, Wolken, Nebel, Regen | 1,2 | 0,7 |
| DLSS oder TSR plus Nachbearbeitung | 1,8 | 1,3 |
| Reserve (Figur, Wetter, Oberfläche) | 1,7 | 0,9 |

- **Streu** ist kein eigener Pass. Deckel: höchstens 2,5 ms (60) bzw. 1,5 ms (100), gemessen als Unterschied mit `grass.Enable 0`.
- **CPU:** Game Thread und Render Thread je unter 12 ms (60) bzw. 8 ms (100).
- **Speicher:** Grafikspeicher unter 28 GB, davon beim Musterstück unter 24 GB.

### 4.3 Messmethode [A]

1. **Ab wann:** jetzt (Nullmessung), danach nach jedem Bauschritt, der Sichtbares ändert.
2. **Wie:** als eigenes Spiel (`-game`) oder gepackt, 3840 x 2160, VSync aus, `t.MaxFPS 0`, fester Upscaler, fester Sonnenstand, Wind **an**.
3. **Fahrten:** Spielbereich zu Fuß, dichter Wald, offener See mit Fernwald, Ufer mit Gegenlicht, Straße mit 70 km/h. Als Sequencer-Fahrten, je 60 s, erster Durchlauf verworfen.
4. **Erfassen:** `csvprofile start/stop` mit `PerfreportTool` (Zeitreihe), Insights bei Ausreißern, `ProfileGPU` an der schlechtesten Stelle.
5. **Ursache finden:** je ein Schalter (Gras, Wald sichtbar, Wind, Wasser, Wolken) und die Differenz notieren.
6. **Verlauf:** eine Zeile je Lauf in `messungen.csv` (Stand, Fahrt, Median, 95 %, je Pass, Speicher).

## 5. Skriptgesteuerter Bau

### 5.1 Belegt

- **One File Per Actor** ist mit World Partition an; Dateinamen sind verschlüsselt, Teil-Commits können tote Verweise erzeugen; im gepackten Spiel wird alles zusammengeführt [B].
- **Data Layers** trennen eine Welt in einzeln schaltbare Teile (City Sample, Valley of the Ancient) [B]. `UDataLayerEditorSubsystem` hat `CreateDataLayerInstance`, `AddActorsToDataLayer`, `SetDataLayerIsLoadedInEditor` [Q]; 5.9 bringt experimentelle MCP-Werkzeuge für World Partition und Data Layers [B].
- **Python in 5.9** kann lange Vorgänge abwarten [B].
- **LFS:** `.uasset` und `.umap` über LFS führen [S]; Sperren (`lockable`) lohnen erst bei mehreren Personen.
- **HLOD:** Laut Forum fehlen Foliage-Instanzen oft in HLODs; laut Doku werden Landscape und Wasser von HLOD-Akteuren nicht erfasst (Forum widerspricht) [S].

### 5.2 Regeln [A]

1. **Eine Baukette:** `bauen.py <stufe> [kachel]` mit den Stufen Gelände, Trassen, Material, Wasser, Fels, Wald, Streu, Licht, Prüfung. Jede Stufe liest aus **einer** Parameterdatei (Seeds, Dichten, Ringe, Lichtwerte) und läuft beliebig oft mit gleichem Ergebnis.
2. **Besitz statt Namensraten:** jeder erzeugte Akteur bekommt Ordner und Tag der Stufe; Handarbeit liegt getrennt und wird nie angefasst.
3. **Aktualisieren statt neu erzeugen:** vorhandenen Zellen-Akteur behalten und nur seine Instanzen ersetzen. Das hält die Dateinamen stabil und den LFS-Speicher klein.
4. **Data Layers:** `Gelaende`, `Fels`, `Wald`, `Unterwuchs`, `Wasser`, `Licht_Wetter`, `Strasse_Dorf`, `Spiel`, `Test`. Data Layers sind zum Ein- und Ausblenden da; das Streaming regelt das Raster.
5. **Karten:** `Kalibrierung` (graue und spiegelnde Kugel, ColorCalibrator, Bodenmuster), `Zoo` (jedes Asset neben Figur und Maßstab), `Musterstueck` (30 x 30 m), `Last` (höchste Dichte), `Spielwelt`.
6. **Versionierung:** committen an Meilensteinen, immer alle Akteur-Dateien einer Stufe zusammen; `messungen.csv` und Sollbilder dazu. Sicherung auf zweite Platte oder privates LFS-Remote (Fab-Inhalte nie öffentlich). Zwischenspeicher, DDC und Sollbild-Fehlversuche nicht versionieren.
7. **Automatische Prüfungen nach jedem Bau:** schwebt nichts, Instanzzahlen je Stufe im Sollbereich, Bauteilzahl, fehlende Materialien, Albedo-Grenzen, 12 Sollbilder (FLIP), eine kurze Messfahrt.
8. **Bildaufnahme für Vergleiche:** immer derselbe Weg (HighResShot oder Movie Render Queue in 3840 x 2160, feste Belichtung, Wind angehalten, nach dem Warmlaufen). Viewport-Aufnahmen taugen zum Ansehen, nicht als Sollbild.
9. **Schutz:** Speicherwache weiter nutzen, Nanite-Bau begrenzt, vor schweren Läufen Editor neu starten.

## 6. Wo beim Bauen wirklich Zeit verloren ging (gemessen an einem Vormittag)

| Posten | Dauer |
|---|---|
| Alle `execute_python`-Aufrufe zusammen | 3480 s bei 144 Aufrufen |
| Material-Neubau, 4 Durchläufe (235, 225, 130, 125 s) | 715 s |
| Erstes Laden der Megaplants (DDC kalt), ein Aufruf | 606 s; einzelne Bäume je 100 bis 110 s |
| Automatische Sicherung | 575 s |
| `CaptureEditorViewport` | 484 s bei 132 Aufrufen (Schnitt 3,7 s) |
| Nanite-Gelände kalt | 452 s |
| dasselbe mit gefülltem Zwischenspeicher | 71 s |
| Akteure einzeln setzen, 3 Läufe | 85 + 84 + 78 s |
| Alles speichern | 204 s |
| Static-Mesh-Bau | 173 s |
| Material löschen (Verweissuche) | 14 s |
| Vorschaubilder | 0,8 bis 47,5 s je Sitzung |
| Prüfung beim Speichern (`AssetCheck`) | höchstens 2,6 s, sonst rund 0 |
| Shader-Jobs in der Warteschlange | 235 s „in flight“, längster Einzeljob 68 s |
| `ZenLocal: ... Operation too slow. Less than 1 bytes/sec` | 14 Meldungen |
| `Client disconnected, cancelling tool` | 12 Meldungen |

Editorstarts dauerten 40 bis 79 s. Vorschaubilder und die Prüfung beim Speichern sind nicht die Bremse. Lange Pausen beim Material-Neubau ohne Logzeile sind wahrscheinlich blockierende Shader-Übersetzung und das Nachziehen der Material-Instanzen aller Landscape-Proxys [A].

## 7. Rechner einstellen

### 7.1 Datenträger, DDC, Zen

- [B] Datenträger wirklich prüfen (`Get-Disk`, `Get-PhysicalDisk`). SATA-QLC schreibt nach vollem SLC-Puffer nur noch rund 80 MB/s ([AnandTech](https://www.anandtech.com/show/13633/the-samsung-860-qvo-ssd-review/2)). Meldung `ZenLocal … Operation too slow` ist das Zeichen dafür.
- `UE-ZenDataPath` überschreibt den Zen-Datenpfad, auch per `-ZenDataPath=` ([Epic, DDC](https://dev.epicgames.com/documentation/unreal-engine/using-derived-data-cache-in-unreal-engine), [Epic, Zen als Cook-Speicher](https://dev.epicgames.com/documentation/unreal-engine/using-zen-storage-server-as-cooked-output-store-for-unreal-engine)).
- Vorwärmen: `UnrealEditor.exe Projekt -run=DerivedDataCache -fill` ([Epic](https://dev.epicgames.com/documentation/unreal-engine/using-derived-data-cache-in-unreal-engine)). Zusätzliche Schalter `-ProjectOnly`, `-MapsOnly`, `-Map=` stehen in `Engine\Source\Editor\UnrealEd\Private\Commandlets\DerivedDataCacheCommandlet.cpp` ab Zeile 481.
- Epic nennt keine empfohlene Cache-Größe.
- [Q] Zen startet mit 14 Tagen Haltedauer, danach verfallen auch teure Nanite- und Pflanzen-Einträge (`BaseEngine.ini:2738`).
- [A] `UE-ZenDataPath` und `UE-LocalDataCachePath` auf NVMe legen und als **Benutzervariablen** setzen, damit Commandlets und Direktstarts denselben Cache nutzen. Editor und `zenserver.exe` vorher beenden, Ordner kopieren. 100 GB einplanen.
- [A] Haltedauer auf 60 Tage, in `DefaultEngine.ini`:

```ini
[Zen.AutoLaunch]
ExtraArgs=--http asio --gc-cache-duration-seconds 5184000 --gc-interval-seconds 21600 --gc-low-diskspace-threshold 2147483648 --cache-bucket-limit-overwrites --quiet --restrict-content-types --allow-external-oidctoken-exe=false
```

- [A] Vorwärmen lohnt nach großen Importen und vor langen Sitzungen.

### 7.2 Shader-Übersetzung

- Formel (`Engine\Source\Runtime\Engine\Private\ShaderCompiler\ShaderCompiler.cpp:1229-1266`): Ab mehr als 12 Threads im normalen Editor werden `Ceil(32 × Prozent)` Threads freigehalten. In Commandlets gilt stattdessen `NumUnusedShaderCompilingThreads=3`, also 29 Worker.
- `r.ForceAllCoresForShaderCompiling 1` erzwingt alle 32, laut Hilfetext mit Speicherrisiko (Zeile 368).
- Priorität: `WorkerProcessPriority=-1` (unter normal), `BaseEngine.ini:2207`.
- Effektive Parallelisierung gemessen 13,8 bis 14,3 bei 16 Workern.
- `r.PathTracing` steht standardmäßig auf 1, ist nur beim Start setzbar und steuert die zusätzlichen Path-Tracer-Permutationen (`Renderer\Private\PathTracing.cpp:9-14`). Im Log: `FPathTracingMaterialCHS_AHS` 6,4 % der Übersetzungszeit.
- `recompile_material` ruft `BuildTextureStreamingData` auf (`MaterialEditingLibrary.cpp:1327`/`1380`). Das macht eine volle Speicherbereinigung und übersetzt zusätzlich einen Debug-Ansichts-Shader (`MaterialEditorUtilities.cpp:930-960`).
- `get_statistics` wartet blockierend auf die Übersetzung (`MaterialEditingLibrary.cpp:2563`).
- Kein XGE: `No distributed shader compiler controller found`. UBA lässt sich mit `-UBA` erzwingen (`Engine\Plugins\UbaController\Source\Private\UbaControllerModule.cpp:93`).

Abgeleitet: 28 Worker, 4 Threads Reserve, Editor neu starten, danach im Log `Using 28 local workers` prüfen. Rund 5 GB mehr RAM, 1,3- bis 1,5-fach schneller bei vielen kleinen Jobs, nichts bei einem einzelnen langen.

```ini
[DevOptions.Shaders]
PercentageUnusedShaderCompilingThreads=12.5
```

**Große Custom-HLSL-Materialien:**
  1. Auf einer Kopie (Testkopie) in einer Testkarte mit einem kleinen Landscape arbeiten, erst das fertige Ergebnis auf die Welt übertragen.
  2. Je Änderung genau ein `recompile_material` am Skriptende.
  3. `get_statistics` nur auf der Testkopie.
  4. Die Grass-Ausgabe (je Streuart ein eigener Custom-Knoten mit demselben Kopf) beim Iterieren weglassen.
  5. `landscape_material` nur zuweisen, wenn es sich wirklich ändert.
  6. Materialien nie löschen.
- `r.PathTracing=False` unter `[/Script/Engine.RendererSettings]` spart einige Prozent, wenn kein Path Tracer gebraucht wird. Einmalig wird viel neu übersetzt.

### 7.3 Nanite, Static Mesh, Texturen

- `landscape.Nanite.MaxSimultaneousMultithreadBuilds` steht in der Engine auf -1 = unbegrenzt (`Landscape\Private\LandscapeSubsystem.cpp:97-101`, Drosselung ab Zeile 1684), ist in 5.9.0 aber **wirkungslos**, weil der Aufruf `WaitLaunchNaniteBuild()` wegen Deadlock-Gefahr auskommentiert ist (berichtigt 29.12.2026, Quelltext 5.9.0: LandscapeNaniteComponent.cpp:286). Gegen Speichermangel hilft stattdessen nur ein frisch gestarteter Editor ohne Nebenlast.
- Weitere Variablen: `landscape.Nanite.MaxAsyncProxyBuildsPerSecond` (6), `landscape.Nanite.MultithreadBuild` (1), `landscape.Nanite.StallDetectionTimeout` (180 s).
- Die Engine schätzt je Landscape-Mesh nur 3967 MB (`geschätzter erforderlicher Speicher`). Beobachtet wurden rund 30 GB.
- `Editor.AsyncAssetCompilationMaxMemoryUsage` (GB, 0 = aus) und `Editor.AsyncAssetCompilationMemoryPerCore` begrenzen nach dieser Schätzung (`Engine\Private\AssetCompilingManager.cpp:61-73`).
- `NaniteLODIndex` ist eine Landscape-Eigenschaft, Vorgabe 0 (`Landscape\Classes\LandscapeProxy.h:501`).
- Texturen: `EditorUsesSpeed=FinalIfAvailable`, `FinalEffortLevel=Normal`, `bFinalUsesRDO=false` (`BaseEngine.ini`, `[/Script/Engine.TextureEncodingProjectSettings]`). Im Log `Encode-Geschwindigkeit: Fast`. Kodiert wird mit Oodle auf der CPU. Ein GPU-Kodierer für Editor-Texturen wurde im Quellcode der Texturmodule nicht gefunden.

- [A] `nanite_lod_index=1` am Landscape ergibt für Formvorschauen etwa ein Viertel der Dreiecke. Vor der Endfassung zurück auf 0 (löst jeweils einen Neubau aus).
- [A] `enable_nanite` aus und an erzwingt den Neubau aller Stücke. Nur bei geänderter Form.
- [A] Die Speichergrenze der Asset-Compiler hilft beim Gelände nicht, ihre Schätzung ist rund achtmal zu niedrig.

### 7.4 Arbeitsspeicher

- Undo-Puffer: 256 MB (`Undo buffer set to 256 MB`, `[Undo] UndoBufferSize`, `EditorServer.cpp:1255-1265`).
- Einen Konsolenbefehl zum Leeren gibt es nicht: `TRANSACTION` kennt nur `UNDO` und `REDO` (`EditorServer.cpp:5592-5604`). Das Laden einer Karte setzt den Puffer zurück (`EditorServer.cpp:2491`).
- `unreal.SystemLibrary.collect_garbage()` wirkt erst im nächsten Tick (`KismetSystemLibrary.cpp:2886`). Konsole: `obj gc`.
- `unreal.EditorLoadingAndSavingUtils` bietet `unload_packages`, `reload_packages`, `load_map` (`UnrealEd\Public\FileHelpers.h:173-297`).
- `DestroyActor` legt selbst eine Transaktion an (`EditorActorSubsystem.cpp:606`).
- Commit-Limit = RAM + alle Auslagerungsdateien. Automatisch verwaltet höchstens 3 × RAM, begrenzt auf ein Achtel des Laufwerks ([Microsoft Learn](https://learn.microsoft.com/en-us/troubleshoot/windows-client/performance/how-to-determine-the-appropriate-page-file-size-for-64-bit-versions-of-windows)).
- Ein 5.8.4-Bericht beschreibt, dass Editor-Speicher nach Python-Bauten trotz GC bis zum Neustart belegt bleibt ([Forum](https://forums.unrealengine.com/t/5-8-4-metahuman-creator-editor-memory-grows-by-5-18-gb-per-scripted-build-and-is-never-released/2848954), nur als Suchauszug gelesen).

Abgeleitet: Der Undo-Puffer ist zwar auf 256 MB begrenzt, hält aber gelöschte Akteure samt Instanzen am Leben. Dazu kommen geladene Netze, Nanite-Baudaten und nicht zurückgegebener Speicher. `memreport -full` zeigt die Aufteilung. Freigeben (ungetestet):

```python
import gc
await asyncio.sleep(0)
unreal.EditorLoadingAndSavingUtils.save_dirty_packages(True, True)
unreal.EditorLoadingAndSavingUtils.load_map('/Game/Welt/Karte')   # leert den Undo-Puffer
gc.collect(); unreal.SystemLibrary.collect_garbage()
await asyncio.sleep(1)
```

- **Neustart-Regel:** über 40 GB privat, und vor jedem Nanite-Bau schon über 25 GB. Vorher speichern; ein Neustart kostet 40 bis 80 s.
- **Auslagerungsdatei** fest auf ein Laufwerk mit Platz legen (64 GB) statt „automatisch“ auf ein volles C:. Braucht Adminrechte und Neustart.

### 7.5 Bremsen im Editor

- **Hintergrunddrosselung:** `bThrottleCPUWhenNotForeground` steht auf True (`EditorPerformanceSettings.cpp:22`) und schaltet im Hintergrund auch das Ansichtsfenster ab (`EditorEngine.cpp:1874`). Während Shader übersetzen oder Assets laden wird nicht gedrosselt (ab `EditorEngine.cpp:5408`). Gemessen: im Hintergrund im Median 0,67 s Wartezeit je Aufruf, sonst 0,05 s.
- **Autosave:** Engine-Vorgabe 10 Minuten (`BaseEditorPerProjectUserSettings.ini:180-186`). Sie pausiert nur bei Eingaben, offenen Menüs, laufender Übersetzung, Import und ähnlichem (`PackageAutoSaver.cpp:1224-1286`), also nicht zwischen zwei Skriptläufen.
- **Ansichtsfenster:** `LevelEditorSubsystem.editor_set_viewport_realtime` ist aus Python erreichbar (`LevelEditorSubsystem.h:92-93`).
- **Prüfung beim Speichern:** `bValidateOnSave` (`DataValidationSettings.h:27`), ohne nennenswerte Kosten.
- **USN-Journal:** Meldet das Log `NTFS Journal has wrapped for volume`, läuft die Asset-Suche ohne Cache. Abhilfe (Admin): `fsutil usn createJournal <Laufwerk>: m=0x40000000`.
- **MCP-Zeitlimit:** Bricht der Client ab, läuft das Skript im Editor weiter. Zeitlimit für schwere Schritte hoch setzen (900 s), nie blind wiederholen.

Sitzungsvorbereitung nach jedem Editorstart (ungetestet; ohne Autosave muss jedes Bauskript selbst speichern, vor Sichtprüfungen Echtzeit wieder an):

```python
await asyncio.sleep(0)
u = unreal
u.load_object(None, '/Script/UnrealEd.Default__EditorLoadingSavingSettings').set_editor_property('bAutoSaveEnable', False)
u.load_object(None, '/Script/UnrealEd.Default__EditorPerformanceSettings').set_editor_property('bThrottleCPUWhenNotForeground', False)
w = u.get_editor_subsystem(u.UnrealEditorSubsystem).get_editor_world()
for c in ('t.MaxFPS 30',):  # landscape.Nanite.MaxSimultaneousMultithreadBuilds ist in 5.9.0 wirkungslos (berichtigt 29.12.2026, Quelltext 5.9.0: LandscapeNaniteComponent.cpp:286)
    u.SystemLibrary.execute_console_command(w, c)
u.get_editor_subsystem(u.LevelEditorSubsystem).editor_set_viewport_realtime(False)
```

### 7.6 Außerhalb des Editors und gleichzeitig

- `UWorldPartitionLandscapeBuilder` baut Nanite, Grass-Maps und physikalische Materialien und speichert (`WorldPartitionLandscapeBuilder.h` mit Beispielaufruf, `.cpp` `RunInternal`). Er lädt die ganze Welt und braucht Rendering.
- Weitere Builder: `HLODs`, `Foliage`, `RuntimeVirtualTexture`, `MiniMap`, `ResaveActors`, `NavigationData`.

```
"<ENGINE>\Binaries\Win64\UnrealEditor-Cmd.exe" "<PROJEKT>\Projekt.uproject" /Game/Welt/Karte -run=WorldPartitionBuilderCommandlet -Builder=WorldPartitionLandscapeBuilder -AllowCommandletRendering -SCCProvider=None -unattended
```

- [A] Bodenhöhe aus der Höhenkarte mit numpy statt per Strahl, Kleinteile als Instanzen statt einzelner Akteure: aus rund 80 s je Lauf werden wenige Sekunden.
- [A] **Gleichzeitig sinnvoll:** numpy-Vorberechnung, Downloads, Bildauswertung neben dem Editor.
- [A] **Nie gleichzeitig:** zwei Unreal-Prozesse mit Bauarbeit, Commandlet bei offenem Projekt, Nanite-Bau und große Shader-Übersetzung, mehrere MCP-Aufrufe.

### 7.7 Maßnahmen nach Nutzen

| Nr. | Maßnahme | Erwarteter Gewinn | Risiko | Rückgängig |
|---|---|---|---|---|
| 1 | `bAutoSaveEnable=False`, Skripte speichern selbst | bis 10 min je Bautag (575 s gemessen) | Verlust bei Absturz ohne Speichern | True setzen |
| 2 | `await asyncio.sleep(0)` in jedem Bauskript | weniger Speicherwachstum und Undo-Aufwand, nicht bezifferbar | kein Strg+Z | Zeile löschen |
| 3 | Testkarte und Materialkopie, ein Recompile je Änderung | 1,5 bis 3 min je Materialrunde | Übertrag vergessen | alte Arbeitsweise |
| 4 | Zen/DDC auf NVMe | schnellere Kalt-Bauten, Zen-Zeitüberschreitungen sollten entfallen | Platz | Variablen zurück |
| 5 | Auslagerungsdatei fest auf freies Laufwerk | verhindert Absturz samt Neubau | Admin, Neustart | automatisch verwalten |
| 6 | Neustart-Regel 40 GB / 25 GB vor Nanite | verhindert Auslagern und Abstürze | 1 min je Neustart | entfällt |
| 7 | 28 Shader-Worker | 1,3- bis 1,5-fach beim Übersetzen | mehr RAM | Ini-Block löschen |
| 8 | Höhen aus numpy, Instanzen | rund 4 min je Aufbau-Tag | Abweichung zur Kollision | alte Skripte aus Git |
| 9 | `nanite_lod_index=1` beim Formen | grob 3- bis 4-fach je Vorschau-Bau | auf 0 zurücksetzen vergessen | 0 |
| 10 | Nanite über Builder-Commandlet | weniger Speicherdruck | ungetestet, Editor zu | Git |
| 11 | Drosselung aus, Echtzeit aus, `t.MaxFPS 30` | bis 0,6 s je Aufruf, mehr CPU für Bauten | Viewport steht | Werte zurück |
| 12 | Client-Zeitlimit 900 s | keine Doppelläufe | hängender Client | alter Wert |
| 13 | Zen-Haltedauer 60 Tage | kein erneuter Kaltbau | mehr Platz | Block löschen |
| 14 | `r.PathTracing=False` | rund 6 % Material-Übersetzung | kein Path Tracer, einmal Neubau | True |
| 15 | USN-Journal 1 GB | schnellere Asset-Suche beim Start | Admin | Journalgröße zurück |
| 16 | Defender-Ausnahmen | nicht gemessen | Sicherheit | entfernen |

## 8. Abstürze verstehen und verhindern

### 8.1 „Window Creation Failed (1158)“ bei 10.000 USER-Objekten

- **Was sich staut:** nicht abgeholte Maus-Rohdaten (`WM_INPUT`). Jede wartende Nachricht hält ein USER-Objekt, solange der Game-Thread in einem langen Skript nicht pumpt [B im eigenen Test; Zuordnung im Editor A]. Das Fortschrittsfenster ist nur das Opfer.
- **Messung am Editor [B]:** im Vordergrund 61 → 1.897 → 6.538 Objekte in 53 s, nach Skriptende sofort 64. Im Hintergrund konstant rund 60. Mittel 270 je s, schubweise 800; die Grenze von 10.000 ist dann nach 12 bis 37 s voll.

Eigener Test ohne Unreal [B], 200 Mausereignisse:

| Zeitpunkt | USER des Testprozesses | HidData in der Sitzung |
|---|---|---|
| vorher | 3 | 2 |
| nicht abgeholt | 168 | 167 |
| nach dem Abholen (165 `WM_INPUT`) | 8 | 7 |

Also: eine wartende `WM_INPUT` = ein USER-Objekt (Typ `0x12` HIDDATA, [Geoff Chappell](https://www.geoffchappell.com/studies/windows/win32/user32/structs/handleentry.htm)), frei erst nach der Verarbeitung ([WM_INPUT](https://learn.microsoft.com/en-us/windows/win32/inputdev/wm-input)). Der Test wurde zweimal mit gleichem Ergebnis ausgeführt.

**Warum erst der normale Takt freigibt [Q]**

1. `FPlatformMisc::PumpMessagesForSlowTask()` ist unter Windows **leer** (`Engine\Source\Runtime\Core\Public\GenericPlatform\GenericPlatformMisc.h:1985`, kein Überschreiben; Aufruf in `SlowTask.cpp:235`). Der Name täuscht.
2. Slate pumpt Nachrichten in `TickPlatform` nur, wenn ein modales Fenster offen ist (`SlateApplication.cpp:1803-1814`).
3. Ein Fortschrittsfenster tickt nur, wenn Fortschritt gemeldet wird, höchstens alle 0,2 s (`FeedbackContext.cpp:185-198`, `FeedbackContextEditor.cpp:617-634`).
4. Sonst pumpt nur die Hauptschleife, also erst nach dem Skript oder bei einem `await`.

**Die Annahme „Slate-Fenster werden erst beim nächsten Takt zerstört“ trifft nicht zu:** `RequestDestroyWindow` ruft sofort `DestroyWindowsImmediately` (`SlateApplication.cpp:2564-2597`), `FWindowsWindow::Destroy` ruft sofort `::DestroyWindow` (`WindowsWindow.cpp:674-690`). Vorschaubilder und Benachrichtigungen waren in den Messungen nicht beteiligt (Fensterzahl und GDI blieben gleich).

**Wer die Maus anmeldet:** Unreal selbst nur beim Ziehen im Ansichtsfenster, mit `WindowsApplication.UseWorkerThreadForRawInput=1` auf eigenem Thread. Daneben ruft das NVIDIA-Overlay (`nvspcap64.dll` im Editorprozess) `RegisterRawInputDevices` auf; Hauptverdacht, nicht bewiesen [A].

**Was hilft, was nicht**

| Mittel | Wirkung | Nebenwirkung |
|---|---|---|
| Unreal minimiert oder hinter anderem Fenster | [B] verhindert den Anstieg | Aufnahmen des Ansichtsfensters erst nach dem Wiederherstellen |
| `await asyncio.sleep(0)` in kurzen Abständen | [A] die Hauptschleife pumpt, Objekte werden frei. Wirkt nur, wenn kein einzelner Block länger als wenige Sekunden ist | andere MCP-Aufrufe können dazwischenkommen, kein Undo |
| Rohdaten im Skript abholen (8.2) | [A] gezielt, ohne Takt. Im eigenen Prozess getestet [B], im Editor nicht | Mausbewegung während des Skripts geht für den Editor verloren (gewollt) |
| Äußere `with ScopedSlowTask` **mit** `make_dialog()` und `enter_progress_frame()` | [B] nur ein Fenster, innere Dialoge entfallen (`SlowTask.cpp:257-271`), jede Fortschrittsmeldung pumpt | MCP lehnt währenddessen alles ab; Autosave und Speicherfrage warten (`PackageAutoSaver.cpp:1246`, `UnrealEdSrv.cpp:1390`) |
| Äußere `ScopedSlowTask` **ohne** Dialog | [B] **wirkungslos** auf innere Dialoge, denn `GIsSlowTask` setzt erst `StartSlowTask` (`FeedbackContext.h:79-85`) | [B] MCP lehnt trotzdem ab (`ModelContextProtocolServer.cpp:45-50, 479-482, 1463`) |
| `__enter__()` ohne `__exit__()` | **gefährlich** | [B] `delete` ohne `Destroy` (`PyCore.cpp:522-542`, `ScopedSlowTask.h:48-50`): hängender Zeiger im Aufgabenstapel, MCP dauerhaft „running a slow task“, möglicher Folgeabsturz |
| `-silent` | [B] keine Fortschrittsfenster (`LaunchEngineLoop.cpp:7023-7025`, `SlowTask.cpp:260`) | [A] Entfernt nur die Knallstelle. Ohne Dialoge pumpt nichts, das Kontingent läuft voller. Nicht darauf verlassen |
| `-unattended` | [B] unterdrückt Fortschrittsfenster **nicht** | [B] überspringt die Wiederherstellungsfrage nach Absturz (`PackageAutoSaver.cpp:702, 709`), nützlich für Neustarts |
| `-RunningUnattendedScript` / `GIsRunningUnattendedScript` | [B] sperrt nur andere modale Fenster, nicht Fortschrittsfenster (`SlateApplication.cpp:2261`) | keine Hilfe |
| `Slate.bAllowNotifications 0` | [A] ohne Bedeutung für diesen Fehler | Meldungen fehlen |
| `Slate.*`-, Stift- oder StylusInput-Schalter | kein passender Schalter gefunden | |
| `USERProcessHandleQuota=18000` | [A] verschiebt nur (bei 800/s rund 22 s) | Registry, Neustart; zurück auf 10000 |
| Commandlet (`-run=pythonscript`) | [B] keine Fortschrittsfenster (`SlowTask.cpp:260`); [A] ohne Vordergrundfenster auch keine Eingaben | kein Ansichtsfenster, Editor muss zu sein |

`EnableWindow(FALSE)` hilft wahrscheinlich nicht: Rohdaten hängen an Anmeldung und Vordergrund, nicht am Sperrzustand. Lieber minimieren.

### 8.2 Code: Objekte zählen, Rohdaten abholen, Anmeldungen zeigen

Im eigenen Python-Prozess getestet, im Editor noch nicht.

```python
import ctypes, ctypes.wintypes as w
_u = ctypes.WinDLL('user32'); _k = ctypes.WinDLL('kernel32')
_k.GetCurrentProcess.restype = w.HANDLE
_u.GetGuiResources.argtypes = [w.HANDLE, w.DWORD]
_u.PeekMessageW.argtypes = [ctypes.POINTER(w.MSG), w.HWND, w.UINT, w.UINT, w.UINT]
_u.DefWindowProcW.argtypes = [w.HWND, w.UINT, w.WPARAM, w.LPARAM]
_u.DefWindowProcW.restype = ctypes.c_ssize_t

def user_objekte():
    return _u.GetGuiResources(_k.GetCurrentProcess(), 1)

def roheingaben_leeren():
    m = w.MSG(); n = 0
    while _u.PeekMessageW(ctypes.byref(m), None, 0x00FF, 0x00FF, 1):   # nur WM_INPUT, entfernen
        _u.DefWindowProcW(m.hWnd, m.message, m.wParam, m.lParam); n += 1
    return n

class _RID(ctypes.Structure):
    _fields_ = [('seite', w.USHORT), ('nutzung', w.USHORT), ('flags', w.DWORD), ('fenster', w.HWND)]

def anmeldungen():
    n = w.UINT(0); _u.GetRegisteredRawInputDevices(None, ctypes.byref(n), ctypes.sizeof(_RID))
    a = (_RID * n.value)(); _u.GetRegisteredRawInputDevices(a, ctypes.byref(n), ctypes.sizeof(_RID))
    aus = []
    for r in a:
        b = ctypes.create_unicode_buffer(128)
        if r.fenster: _u.GetClassNameW(w.HWND(r.fenster), b, 128)
        aus.append((r.seite, r.nutzung, hex(r.flags), b.value,
                    _u.GetWindowThreadProcessId(w.HWND(r.fenster), None) if r.fenster else 0))
    return aus, 'eigener Thread %d' % _k.GetCurrentThreadId()
```

Vor einem langen Skript von außen minimieren (ungetestet):

```python
u = ctypes.windll.user32
h = u.GetForegroundWindow(); b = ctypes.create_unicode_buffer(64); u.GetClassNameW(h, b, 64)
if b.value == 'UnrealWindow':
    u.ShowWindowAsync(h, 6)   # SW_MINIMIZE, wartet nicht auf den Editor
```

### 8.3 Auslöser kleiner machen

- [B] Jedes `set_editor_property` auf einem Material-Knoten übersetzt das ganze Material neu (`MaterialExpressions.cpp:1614-1627`).
- [B] `set_editor_property(name, wert, notify_mode=unreal.PropertyAccessChangeNotifyMode.NEVER)` unterdrückt das (`PyWrapperObject.cpp:1098, 1317`, `PropertyAccessUtil.cpp:757-809`).
- [A] Am Ende genau ein `recompile_material`. Kürzere Skripte, weniger Blockzeit. Zuerst an einer Materialkopie prüfen, ob alle Eingänge richtig ankommen.

### 8.4 Weitere Absturzursachen

**Reservierter Speicher**
- **Zeichen [B]:** `Ran out of memory … Die Auslagerungsdatei ist zu klein`.
- **Vorbeugung [A]:** Wächter bei 80 % des Limits, C: freiräumen oder feste Datei auf einem anderen Laufwerk.
- **Sofort [A]:** Editor neu starten, fertige Nanite-Stücke kommen aus dem Cache.

**Grafiktreiber, TDR, „D3D device removed“**
- **Zeichen:** [B] beim Start `TDR settings OK - Level: Recover, Delay: 2, DdiDelay: 5`. Im Fehlerfall `GPU Crash dump Triggered`, `DXGI_ERROR_DEVICE_REMOVED` oder `HUNG`; im Windows-Systemlog `nvlddmkm` 153 oder `Display` 4101.
- **Vorbeugung [B]:** `TdrDelay=60`, `TdrDdiDelay=60` (DWORD unter `HKLM\SYSTEM\CurrentControlSet\Control\GraphicsDrivers`, Neustart; [Epic](https://dev.epicgames.com/documentation/unreal-engine/dealing-with-a-gpu-crash-when-using-unreal-engine)). Zurück: Werte löschen.
- **Treiber 621.47:** [B] Es gibt Nutzerberichte über schwarze Bilder und UE5-Abstürze auf RTX 4090/5090 ([TechPowerUp](https://www.techpowerup.com/355522/geforce-621-47-users-report-black-screens-and-unreal-engine-5-crashes), nur als Suchauszug gelesen; [Zweitquelle](https://www.dtgre.com/2026/12/nvidia-621-ue5-shader-compilation-crash-rollback-fix.html)). Eine Bestätigung von NVIDIA oder Epic wurde nicht gefunden. Rückweg bei Problemen: 617.42.
- **Sofort [B]:** zur Diagnose mit `-gpucrashdebugging` starten (oder `-dred`). Aftermath läuft bereits.

**Grafikspeicher**
- **Zeichen [B]:** fatal `Out of video memory trying to allocate a rendering resource` bzw. `a texture` (`D3D12Util.cpp:789-824`).
- **Vorbeugung [A]:** `r.Streaming.PoolSize` bei 32-GB-Karte im Spiel 20000 (MB), zum Bauen 10000. 8K-Bodentexturen mit `never_stream` belegen zusätzlich festen Speicher.
- **Sofort [A]:** `r.Lumen.HardwareRayTracing 0`, Editor neu starten.

**Sehr große Materialien und PSO**
- **Zeichen [B]:** `Waited for PSO creation`, `PSO creation hitches … 0 of them were precached` (hier 200 bis 250, das sind Ruckler, kein Absturz). `Failed to compile Material … Default Material will be used` (70-mal in einem Lauf, weil nach jedem Knoten übersetzt wird).
- **Vorbeugung [A]:** an einer Kopie arbeiten, einmal übersetzen (8.3), Anweisungszahl prüfen. Schwere Custom-HLSL-Schleifen können eine TDR auslösen.
- **Sofort [A]:** Material aus Git zurückholen.

**Nanite-Displacement**
- **Zeichen [B]:** `Nanite node / candidate cluster / visible cluster buffer overflow detected` (`NaniteFeedback.cpp:44-62`). Das gibt zunächst Bildfehler, keinen Absturz.
- **Vorbeugung [A]:** Displacement-Hub klein halten. `r.Nanite.MaxNodes`, `MaxCandidateClusters`, `MaxVisibleClusters` nur bei dieser Meldung anheben, kostet Grafikspeicher.
- **Sofort [A]:** Ansicht ändern oder Displacement vorübergehend senken.

**Raytracing**
- **Zeichen [B]:** `Nanite Ray Tracing … buffer overflow detected` (`NaniteRayTracing.cpp:1254-1278`), sonst wie bei Treiber und Grafikspeicher.
- **Vorbeugung [A]:** während des Bauens `r.Lumen.HardwareRayTracing 0`, danach 1. Bei 500.000 Bäumen kosten die Raytracing-Strukturen viel Grafikspeicher.

**Speicherbereinigung, große Instanzlisten, Kartenwechsel**
- **Zeichen [B]:** fatal `World Memory Leaks: N leaks objects and packages` beim Laden einer Karte (`EditorServer.cpp:1951, 2579`), wenn noch etwas auf die alte Welt zeigt.
- **Vorbeugung [A]:** vor `load_map` Python-Variablen auf Weltobjekte löschen, `gc.collect()`, speichern. Jedes Skript mit `await` (kein Undo-Stapel). Instanzen in Zellen aufteilen.
- **Sofort [A]:** Neustart statt Kartenwechsel.

**Python-Objekte**
- [B] UE 5.8.3 kann in der Python-Bereinigung abstürzen (`FPythonScriptPlugin::OnPreGarbageCollect`, [Forum](https://forums.unrealengine.com/t/ue5-8-pythonscriptplugin-crash-during-gc-fpycfunctionwithclosureobject-layout-omits-weakref-vectorcall-fields/2776052)). Laut Epic dort in Main behoben. Im 5.9-Quelltext sind die fehlenden Felder vorhanden (`PyMethodWithClosure.cpp:15-18, 536`).
- [B] Falle in 5.9: `__enter__` ohne `__exit__` (8.1).
- **Sofort [A]:** Editor neu starten.

**Speichern während eines asynchronen Baus**
- **Zeichen [B]:** `Ensure condition failed … A finish compilation has been requested on … LandscapeNaniteMesh_0 but it is still being compiled` (`AssetCompilingManager.cpp:710`), ausgelöst durch `SaveDirtyPackages` → `ULandscapeInfo::UpdateNanite`. Der Ordner in `Saved/Crashes` ist dann **kein Absturz**, sondern diese abgefangene Prüfung (`CrashType Ensure`); der Editor lief weiter.
- **Verwandt [B]:** fatal `Illegal call to StaticFindObjectFast() while serializing object data` (`UObjectGlobals.cpp:541-542`).
- **Vorbeugung [A]:** vor jedem Speichern `Editor.AsyncAssetCompilationFinishAll` (`AsyncCompilationHelpers.cpp:388`), nie während eines Nanite-Baus speichern.
- **Sofort [A]:** warten, erneut speichern, danach zurücklesen.

**World Partition, Import, Zen**
- **Zeichen:** [B] nach Neustart sind Regionen ungeladen (selbst erlebt, Bug-Almanach). [A] Alles laden treibt den Speicher stark.
- **Vorbeugung [A]:** nur benötigte Regionen laden, große Bauten über `WorldPartitionBuilderCommandlet`.
- **Zeichen:** [B] laut [Unreal-MCP PR 351](https://github.com/IvanMurzak/Unreal-MCP/pull/351) Absturz durch den `RecursionGuard` des Aufgabensystems, wenn der Import in einer Game-Thread-Aufgabe läuft. Hier nicht gesehen: die Importe liefen aus dem Takt (`FTSTicker`) und gelangen.
- **Vorbeugung [A]:** Import als eigener Schritt, nicht im Spielmodus, danach speichern. Nur geänderte Dateien neu einlesen.
- **Zeichen [B]:** `ZenLocal: Error response … Operation too slow. Less than 1 bytes/sec` (14-mal, Cache damals auf SATA-QLC).

**Instabile CPU (13./14. Intel-Generation), Übertaktung, Overlays**
- **Zeichen [A]:** Zugriffsfehler an wechselnden Stellen, abstürzende `ShaderCompileWorker`, Fehler beim Oodle-Entpacken.
- **Vorbeugung:** BIOS-Profil „Intel Default Settings“ ([Intel](https://community.intel.com/t5/Processors/Intel-Core-13th-and-14th-Gen-Vmin-Shift-Instabilty-Update-New/m-p/1686948)). Mikrocode 0x12F oder neuer.
- [A] Für unbeaufsichtigte Läufe Grafikkarte und Speicher auf Werkszustand, Overlays aus. Bei zufälligen Abstürzen Speichertest.
- [A] Virenscanner-Ausnahmen für Projekt, Cache und Engine sind möglich, der Gewinn ist nicht gemessen und die Ordner werden dann nicht mehr geprüft.

### 8.5 Ablauf für unbeaufsichtigtes Bauen [A]

**Vor dem Start**
1. Git-Stand und Zweitkopie.
2. C: mindestens 40 GB frei, reserviert unter 60 % des Limits, Overlay aus, Grafikkarte auf Werkszustand.
3. Editor mit `-unattended` starten (nach Absturz keine blockierende Frage). Kein `-silent`.

**Während des Baus**
- Ein Schritt = ein Skript, beliebig wiederholbar (eigene Ordner vorher räumen, danach zählen).
- Unreal minimiert. Kein Block über 5 s ohne `await asyncio.sleep(0)` oder `roheingaben_leeren()`.
- Nach jedem Schritt: Bauten abschließen, speichern, Prüfpunkt schreiben (Schritt, Zahl der Objekte, Zeit).

**Grenzwerte**

| Größe | Warnen | Handeln |
|---|---|---|
| USER-Objekte | 3000 | ab 6000 sichern und neu starten, ab 8000 Schleife abbrechen |
| GDI-Objekte | 3000 | ab 6000 neu starten |
| Reservierter Speicher | 70 % | ab 80 % Editor beenden |
| Editor privat | 25 GB vor Nanite-Bau | ab 40 GB neu starten |
| Grafikspeicher | 26 GB | ab 29 GB Schritt anhalten |
| C: frei | 25 GB | ab 15 GB nicht weiterbauen |

**Neustart und Wiederaufnahme**
- Auslöser: Prozess weg, `=== Critical error` im Log oder neuer Ordner in `Saved\Crashes` mit `CrashType` ungleich `Ensure`.
- Dann `CrashReportClientEditor` beenden, `PackageRestoreData.json` wegbewegen, starten, am letzten Prüfpunkt weiter.
- Höchstens 3 Versuche je Schritt, dann anhalten und melden.
- Nie auf Undo verlassen; Datenstand ist, was gespeichert und zurückgelesen wurde.

**Commandlets:** `-run=WorldPartitionBuilderCommandlet -Builder=WorldPartitionLandscapeBuilder -AllowCommandletRendering` für Nanite-Gelände, `-run=pythonscript` für Import und reine Datenarbeit. Keine Fortschrittsfenster, frischer Speicher. Nur bei geschlossenem Editor.

**Nie gleichzeitig:** zwei Unreal-Prozesse am Projekt; Speichern und Nanite- oder Asset-Bau; Nanite-Bau und große Shader-Übersetzung; Import und Spielmodus; mehrere MCP-Aufrufe; Kartenwechsel mit gehaltenen Python-Verweisen; Mausarbeit im Editor während eines Skripts.

### 8.6 Maßnahmen nach Nutzen [A]

| Nr. | Maßnahme und Wert | Risiko | Rückweg |
|---|---|---|---|
| 1 | Unreal vor langen Skripten minimieren (`ShowWindowAsync(h, 6)`) | Aufnahmen brauchen das Fenster | Fenster wiederherstellen |
| 2 | Nach jedem schweren Teilschritt `roheingaben_leeren()`, kein Block über 5 s; Abbruch ab `user_objekte() > 8000` | im Editor ungetestet | Aufrufe entfernen |
| 3 | `notify_mode=NEVER` je Knoten, ein `recompile_material` am Ende | Eingang könnte fehlen | Argument weglassen |
| 4 | Nie `__enter__` von Hand. Äußerer Rahmen nur als `with unreal.ScopedSlowTask(n, "…") as r: r.make_dialog(False)` plus `r.enter_progress_frame(1)` je Schritt | MCP solange gesperrt | Rahmen entfernen |
| 5 | NVIDIA-Overlay aus (NVIDIA App, Einstellungen), Editor neu, `anmeldungen()` vergleichen | keine Overlay-Aufnahme | wieder einschalten |
| 6 | Vor jedem Speichern `Editor.AsyncAssetCompilationFinishAll` | wartet länger | Zeile entfernen |
| 7 | Grafikkarte auf Werkszustand während Bauläufen | mehr Verbrauch, falls Untervolt | eigenes Profil wieder laden |
| 8 | C: freiräumen oder feste Auslagerungsdatei 64 GB auf freiem Laufwerk plus 16 GB auf C: | Adminrechte, Neustart | „automatisch verwalten“ |
| 9 | `TdrDelay=60`, `TdrDdiDelay=60` | ein echter GPU-Hänger friert bis 60 s ein | Werte löschen |
| 10 | Neustartregeln aus 8.5, Wächter dauerhaft | rund 1 min je Neustart | Wächter beenden |
| 11 | Beim Bauen `r.Streaming.PoolSize 10000`, `r.Lumen.HardwareRayTracing 0` | unschärfere Vorschau | 20000 bzw. 1 |
| 12 | `-unattended` für Nachtläufe | Dialoge werden selbst beantwortet | Schalter weglassen |
| 13 | Bei schwarzem Bild oder TDR Treiber 617.42 | älterer Treiber | 621.47 neu installieren |
| 14 | Letzter Ausweg `USERProcessHandleQuota=18000` | verschiebt nur | 10000 |

## 9. Widersprüche und offene Punkte

- **Gleichzeitige Nanite-Bauten:** Frühere Empfehlungen (2 oder 3 über `landscape.Nanite.MaxSimultaneousMultithreadBuilds`) wirken in 5.9.0 nicht, weil `WaitLaunchNaniteBuild()` auskommentiert ist (berichtigt 29.12.2026, Quelltext 5.9.0: LandscapeNaniteComponent.cpp:286); gegen Speicherspitzen hilft nur ein frischer Editor ohne Nebenlast.
- **Texturen:** `never_stream` macht Bodentexturen in eigenem HLSL scharf, belegt aber festen Grafikspeicher. Sauberer sind Virtual Textures, dafür müssen die Abtastungen im Custom-Knoten umgebaut werden.
- **Verbraucher der USER-Objekte:** zuerst wurden zu viele Fenster vermutet, der Test zeigt Maus-Rohdaten. Welche Komponente die Maus anmeldet, ist offen.
- **Rückwärtsgang:** `await` in Bauskripten nimmt Strg+Z. Rückweg ist Git oder eine Parameterdatei mit Verlauf.
- Keine veröffentlichte Aufteilung des Bildbudgets je Renderpass für die Witcher-4-Demo und keine Messung eines vergleichbaren Waldes auf RTX 5090 in 4K gefunden. Die Budgets sind Startwerte.
- Kein Vorschlag aus Abschnitt 7 wurde einzeln vermessen.

## Quellen

Epic-Dokumentation:
- Lumen Performance Guide: https://dev.epicgames.com/documentation/en-us/unreal-engine/lumen-performance-guide-for-unreal-engine
- Virtual Shadow Maps: https://dev.epicgames.com/documentation/unreal-engine/virtual-shadow-maps-in-unreal-engine
- Nanite Foliage: https://dev.epicgames.com/documentation/unreal-engine/nanite-foliage
- Nanite mit Landscape: https://dev.epicgames.com/documentation/unreal-engine/using-nanite-with-landscapes-in-unreal-engine
- TSR: https://dev.epicgames.com/documentation/unreal-engine/temporal-super-resolution-in-unreal-engine
- Profiling-Einführung: https://dev.epicgames.com/documentation/unreal-engine/introduction-to-performance-profiling-and-configuration-in-unreal-engine
- Physically Based Materials: https://dev.epicgames.com/documentation/unreal-engine/physically-based-materials-in-unreal-engine
- Screenshot Comparison: https://dev.epicgames.com/documentation/unreal-engine/screenshot-comparison-tool-in-unreal-engine
- One File Per Actor: https://dev.epicgames.com/documentation/unreal-engine/one-file-per-actor-in-unreal-engine
- Release Notes 5.9: https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes
- Electric Dreams: https://dev.epicgames.com/documentation/unreal-engine/electric-dreams-environment-in-unreal-engine
- City Sample: https://dev.epicgames.com/documentation/unreal-engine/city-sample-project-unreal-engine-demonstration
- Valley of the Ancient: https://dev.epicgames.com/documentation/unreal-engine/valley-of-the-ancient-sample-game-for-unreal-engine
- Lichtgrundlagen (Vorlagen): https://www.unrealengine.com/blog/updated-lighting-in-templates

Vorträge und Fachtexte:
- Activision, Large Scale Terrain Rendering (SIGGRAPH 2023): https://advances.realtimerendering.com/s2023/Etienne%28ATVI%29-Large%20Scale%20Terrain%20Rendering%20with%20notes%20%28Advances%202023%29.pdf
- Guerrilla, Procedural Placement (GDC 2017): https://www.guerrilla-games.com/media/News/Files/GDC2017_VanMuijden_GPUBasedProceduralPlacementInHorizonZeroDawn.pdf
- Ubisoft, Far Cry 5 (GDC 2018): https://www.gdcvault.com/play/1025215/Procedural-World-Generation-of-Far
- DICE, Photogrammetrie in Battlefront: https://es.slideshare.net/DICEStudio/photogrammetry-and-star-wars-battlefront
- Mikkelsen, Hex-Tiling: https://jcgt.org/published/0011/03/05/paper.pdf
- NVIDIA FLIP: https://research.nvidia.com/publication/flip und https://pypi.org/project/flip-evaluator/
- NVIDIA DLSS Programming Guide (31.03.2026): https://raw.githubusercontent.com/NVIDIA/DLSS/main/doc/DLSS_Programming_Guide_Release.pdf
- CD Projekt, Foliage-Vortrag (nur Zusammenfassung): https://daily.dev/posts/large-scale-animated-foliage-in-the-witcher-4-unreal-engine-5-tech-demo-unreal-fest-stockholm-2025-tnchqa4vo

Zweitquellen und Foren:
- Oztalay-Vortrag, Bericht: https://www.invenglobal.com/articles/22926/maintaining-60-fps-the-developers-holy-grail-starts-at-day-zero
- Far-Cry-5-Notizen: https://tools.engineer/gdc2018-procedural-world-generation-of-far-cry-5
- Electric Dreams, Art Blast: https://magazine.artstation.com/2023/06/epic-games-unreal-engine-electric-dreams-art-blast/
- Nordwald-Blockout (80.lv): https://cdn.80.lv/articles/a-nordic-biome-made-using-photogrammetry-unreal-engine/
- Megaplants Game Thread: https://forums.unrealengine.com/t/severe-game-thread-slowdown-with-megaplants-nanite-foliage-at-scale-ue-5-7-2/2698484
- Displacement in 5.8: https://forums.unrealengine.com/t/nanite-displacement-bugged-in-exact-same-landscape-in-ue-5-8-but-not-in-ue-5-7/2739815
- Far Far West, GPU-Leitfaden (Tom Looman): https://tomlooman.com/unreal-engine-optimization-farfarwest/
- HLOD-Doku: https://dev.epicgames.com/documentation/en-us/unreal-engine/world-partition-hierarchical-level-of-detail-in-unreal-engine
- Kameraanpassung: https://forums.unrealengine.com/t/does-unreal-engine-like-blender-have-a-plugin-or-tool-for-perspective-matching-camera-calibration/1289733
- Microsoft, USER-Objekte: https://learn.microsoft.com/en-us/windows/win32/sysinfo/user-objects · WM_INPUT: https://learn.microsoft.com/en-us/windows/win32/inputdev/wm-input
- Microsoft, Auslagerungsdatei: https://learn.microsoft.com/en-us/troubleshoot/windows-client/performance/how-to-determine-the-appropriate-page-file-size-for-64-bit-versions-of-windows
- Epic, DDC: https://dev.epicgames.com/documentation/unreal-engine/using-derived-data-cache-in-unreal-engine
- Handle-Typen: https://www.geoffchappell.com/studies/windows/win32/user32/structs/handleentry.htm

## Gemessen am 26.12.2026 (5.9.0, 4K, RTX mit 32 GB, voller Grasbewuchs)

- **Scan-Gräser auf Nanite umstellen:** 53 Netze, Bild gleich, Grafikzeit des Grases auf einer dichten Wiese 7,2 → 3,6 ms (Grundbild und Bewegungsvektoren fallen fast weg, Schatten bleiben der größte Posten). Vorher und nachher messen, bei dünnem Gras bringt es kaum etwas. (S)
- **DLSS 8.9.1 (Zusatzprogramm von Nvidia) in 5.9.0:** Die fertigen Dateien passen nicht zur Verkaufsfassung der Engine, aus den mitgelieferten Quellen im Projektordner `Plugins` neu bauen (3,5 Minuten). Gleiche Rechengröße wie TSR: 0,3 ms schneller. Mit 50 statt 66,7 %: 2,5 bis 3,8 ms schneller, Halme sichtbar schärfer als mit TSR. Start mit `-ngxdisableota`, damit nichts nachgeladen wird. (S)
- **`r.VolumetricRenderTarget.PreferAsyncCompute 1`:** Wolken nebenher während der Schatten, rund 1 ms, gleiches Bild. (S)
- **Mit laufenden Hintergrundrechnungen messen verfälscht den Prozessoranteil**, der Grafikanteil bleibt brauchbar. Immer abwechselnd an/aus/an messen. (S)

## Tempo in offenen Welten (28.12.2026 20:58, 5.9.0)

[B] Doku/Messung · [Q] Quelltext · [S] Suchauszug · [A] abgeleitet

| Hebel | Was es bringt | Beleg |
|---|---|---|
| Rechengröße senken (DLSS 50 statt 66,7 % in 4K) | 2,5 bis 3,8 ms | [B] eigene Messung 26.12. |
| Sonne in Schritten statt jedes Bild: eine bewegte Richtungssonne verwirft **alle** zwischengespeicherten Schattenseiten | hoch. Fortnite musste die Sonnenschatten-Auflösung für 60 fps etwa halbieren (bewegte Sonne, verformte Bäume) | [B] VSM-Doku, Epic-Blog (Suchauszug) |
| `r.Shadow.Virtual.ResolutionLodBiasDirectional` (und `…Moving`) bei 0 lassen; je -1 doppelte Auflösung je Achse | hoch | [B] VSM-Doku |
| SMRT: Kosten hängen an Strahlen mal Proben; Epic 8×4, 16×8 ist das Vierfache. Erst den Quellwinkel senken | mittel | [B] VSM-Doku |
| WPO, PDO, Skelett-Bewegung verwerfen Schattenseiten jedes Bild: WPO Disable Distance; Shadow Cache Invalidation `Rigid`/`Static` nur für wirklich starre Netze ohne WPO/Wind, bewegte Bäume brauchen `AUTO` (sonst springende Schatten; berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 13); `r.Shadow.Virtual.Visualize cache` | je nach Bewuchs | [B] |
| Nicht-Nanite in VSM ist viel teurer; Nanite oder volle LOD-Kette | hoch | [B] |
| Maskierte Materialien: weggeschnittene Punkte kosten fast wie gezeichnete; viele Materialien mit WPO/Maske erzeugen viele Raster-Körbe | mittel | [B] Epic Nanite-Doku |
| 5.9: `r.Shadow.Virtual.AsyncProjection 1` (Vorgabe 0), `r.Shadow.Virtual.ProjectionResolutionScale` 0,1 bis 1, Stochastic PCSS (Vorgabe nur Schatten 0/1), schnellere Nanite-Auswahl ohne Zutun, VRS 5 bis 20 % auf den VRS-Ausgaben | ohne ms-Angaben | [B] Release Notes 5.9 |
| Nanite-Verschiebung: `r.Nanite.DicingRate 4` als Kompromiss; Magnitude klein halten (begrenzt die Auswahl und VSM) | mittel | [B] Epic im Forum |
| Rauschen im Material aus Texturen statt Hash-fbm | Pixelkosten, ungemessen | [A] |
| PSO-Ruckler: Vorabübersetzung im Ladebildschirm abwarten (`NumPrecompilesRemaining`), `r.PSOPrecache.Validation`, `r.PSOPrecache.ProxyCreationDelayStrategy` | gegen Hänger, nicht gegen fps | [B]/[Q] |
| Schnelles Fahren: Nachladeweite nach Geschwindigkeit; FastGeo (seit 5.6) verteilt das Laden statischer Instanzen, hat aber gemeldete Fehler; sehr volle Instanzkomponenten aufteilen | gegen Hänger | [B]/[S] |

Zwischenbilder (Frame Generation) senken die Grundbildzeit nicht.
Quellen: https://dev.epicgames.com/documentation/unreal-engine/virtual-shadow-maps-in-unreal-engine · https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes · https://www.unrealengine.com/tech-blog/virtual-shadow-maps-in-fortnite-battle-royale-chapter-4 · https://dev.epicgames.com/documentation/unreal-engine/pso-precaching-for-unreal-engine · https://forums.unrealengine.com/t/knowledge-base-fast-geometry-streaming-guide/2727894
