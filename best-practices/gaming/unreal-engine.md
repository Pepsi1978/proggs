# Unreal Engine 5.9: Best Practices

**Stand:** 25.12.2026 10:22 · **Anker:** Unreal Engine 5.9.0 (10.12.2026), 5.8.4 (20.10.2026), RealityScan 2.2 · Webrecherche, im Editor noch nicht selbst geprüft. [ABL] = eigene Ableitung.

## Kernfakten
- UE 5.9 ist die neueste stabile Version. Installation nur über den Epic Games Launcher (Konto, Anmeldung und EULA macht ein Mensch).
- Royalty: 5 % erst ab 1 Mio. USD Umsatz je Produkt. Lizenzseiten waren nur in Auszügen lesbar, vor einem Verkauf prüfen.
- Unreal MCP ist in 5.9 experimentell, startet mit dem Editor, `http://127.0.0.1:8000/mcp`, ohne Authentifizierung. `AllToolsets` und `ModelContextProtocol` sind in 5.9.0 bereits ab Werk aktiv (`EnabledByDefault: true`; berichtigt 29.12.2026, Quelltext 5.9.0: AllToolsets.uplugin:11, ModelContextProtocol.uplugin:18).
- Kein belegtes Toolset für Landscape, Wasser oder Nebel: `execute_python` bzw. eigene Python-Toolsets nutzen.
- Python 5.9 für Gelände: `LandscapeEditorSubsystem.set_heightmap_data`, `Landscape.create_edit_layer`, `LandscapeEditLayerBase.set_alpha_for_target_type`.
- Megascans und Megaplants sind seit 05.11.2026 wieder komplett gratis (ohne genanntes Enddatum), Rohdateien nie in ein öffentliches Repo.
- Lantmäteriet: Geländemodell 1 m, CC BY 4.0, seit Februar 2025 gratis; Download nur mit Geotorget-Konto.
- Unreal Canvas: generative Arbeitsfläche mit Anbieterkosten, kein Levelbau-Werkzeug.

Gegenstück: `bugs/gaming/unreal-engine.md`

## 1. Version und Installation

- Vor der Engine-Installation den Epic Games Launcher auf mindestens 0.132.0 aktualisieren. https://forums.unrealengine.com/t/unreal-engine-5-9-released/2880274
- Für C++ unter 5.9: VS 2026 mit MSVC-14.50-Toolset und Windows SDK 10.0.26100; nicht 14.51. https://dev.epicgames.com/documentation/unreal-engine/setting-up-visual-studio-development-environment-for-cplusplus-projects-in-unreal-engine
- Nur benötigte Komponenten wählen; alles ist nachrüstbar ohne Neu-Download der Engine. https://dev.epicgames.com/documentation/unreal-engine/install-unreal-engine
- Experimentelle Features (Nanite Foliage) nicht ungeprüft ausliefern; gepackten Build früh testen. https://dev.epicgames.com/documentation/unreal-engine/nanite-foliage
- Neue Hauptversion in neues Verzeichnis, Hotfixes dürfen ins selbe (Aussage der Offline-Installer-Seite). https://dev.epicgames.com/documentation/unreal-engine/offline-installer-of-unreal-engine

## 2. MCP-Steuerung und Unreal Canvas

1. Vor jeder MCP-Sitzung committen/Source Control; vor und nach Massenänderungen speichern [PLUG], [UEFN-PY].
2. `AllToolsets` ist in 5.9.0 ab Werk aktiv (`EnabledByDefault: true`; berichtigt 29.12.2026, Quelltext 5.9.0: AllToolsets.uplugin:11); nach Verbindung zuerst `list_toolsets` und `AgentSkillToolset.ListSkills` [PLUG], [PREV].
3. Aufrufe seriell; große Serien als ein `execute_python`-Skript, Prüfen/Screenshots einzeln [MCP59], [PY].
4. `ScopedEditorTransaction` nur für winzige Einzeländerungen nutzen (Imports ausgenommen) [PYED]; für Massenbau stattdessen `await asyncio.sleep(0)` als erste Anweisung nach den Importen setzen, da synchrone `execute_python`-Skripte sonst automatisch in einer Undo-Transaktion laufen (>90 GB RAM; berichtigt 29.12.2026, Quelltext 5.9.0: python_scripting.py:814-828).
5. Vor Änderungen PIE-Zustand prüfen; nach Speichern zurücklesen [PLUG], [FB], [SK59].
6. Claude Code in externem Terminal starten, wenn der Editor zum Kompilieren neu startet: https://forums.unrealengine.com/t/critical-issue-with-new-mcp-workflow/2731256
7. Projektregeln als "Instructions" in Project Settings (landet in DefaultGame.ini) [MCP59].
8. PCG: Skill lesen lassen, Beispielgraphen referenzieren, inkrementell ausführen [PCG].
9. Screenshots: kleine Ausschnitte, feste Kameraposen (Ergebnis ist sehr groß) [FB].

## 3. Fab, Megascans, Lizenzen

1. Gratis-Assets früh zur Fab-Bibliothek hinzufügen (Bedingungen werden beim Erwerb festgeschrieben, EULA 7a) und lokal sichern.
2. Fab-Rohassets nie in ein öffentliches Git-Repo; nur privat mit Mitwirkenden (EULA 5a). Asset-Ordner per .gitignore ausschließen.
3. Als Agent nur Unreal MCP (Fab-Toolset) oder /p/agents-API nutzen, nie die Website scrapen (ToS 1.8). Limits und Retry-After beachten.
4. Vor KI-Nutzung je Asset isAiForbidden prüfen; bei Epic-Inhalten besonders (139/198 NoAI).
5. Megaplants wegen "Experimental" nicht ungeprüft in ein Verkaufsspiel; vorab paketierten Build testen.
6. Preisangaben zu Megascans immer live prüfen (mehrfach geändert; quixel.com/ai-info ist veraltet).
7. Lizenzzustimmung nie durch den Agenten selbst setzen (user_accepted_eula nur nach Ja des Nutzers).

## 4. RealityScan / Photogrammetrie

- Video nicht blind importieren: extern Frames ziehen oder mit kurzem Abstand importieren und unscharfe sowie reine Wasserbilder vor der Ausrichtung entfernen. https://forums.unrealengine.com/t/video-frames-import-2026/2845444
- SRT vor der Verarbeitung sichern und als Flight Log (CSV) nutzen; Projekt-Koordinatensystem vorher setzen. https://rshelp.capturingreality.com/en-US/tools/flightlogimport.htm
- Überlappung mindestens 60 %, besser ca. 70 bis 80 %. https://rshelp.capturingreality.com/en-US/appbasics/alignsettings.htm
- Über Wasser höher fliegen, in jedem Bild Land zeigen (Esri: ca. 25 %). https://www.esri.com/arcgis-blog/products/drone2map/3d-gis/generating-high-quality-outputs-from-drone-imagery
- DTM erst nach Klassifizierung exportieren. https://rshelp.capturingreality.com/en-US/tutorials/aerialimport.htm
- Bei ODM `--video-limit` bewusst setzen (Standard 500). https://docs.opendronemap.org/arguments/video-limit/
- Wenn nur die Form zählt: zuerst offenes DGM1 prüfen. https://sg.geodatenzentrum.de/public/gdz/dokumentation/deu/dgm1.pdf
- Unreal-Z-Scale = Höhenumfang (m) × 100 × 0,001953125. https://dev.epicgames.com/documentation/unreal-engine/importing-and-exporting-landscape-heightmaps-in-unreal-engine

## 5. Höhen- und Geodaten (Schweden)

1. Höhendaten aus `dtm-cog` (CC BY 4.0) nehmen; Kacheln anonym per STAC suchen, erst zum Download anmelden. Laserdata meiden, solange das DTM reicht.
2. Die `_brytgeometri.gpkg` der Kachel als Uferlinie nutzen: passt zur Höhe im DTM und liefert die konstante Seehöhe.
3. Bis zum letzten Schritt in Float32 und SWEREF 99 TM bleiben; erst beim Export nach UInt16.
4. zmin, zmax, Pixelabstand, Z-Scale und Actor-Z neben die PNG schreiben; bei Kacheln überall dieselben zmin/zmax verwenden (sonst Stufen an den Nähten).
5. zmin unter den tiefsten Seegrund legen, nicht unter den Wasserspiegel des DTM.
6. Credits von Anfang an führen: Lantmäteriet (Produktname, ©, bearbeitet, CC BY 4.0), SMHI, ggf. OSM/Copernicus; NMD und Skogsstyrelsen freiwillig.
7. Vor Nutzung von Tiefendaten die Nutzungsbeschränkung des einzelnen Datensatzes lesen.

## 6. Regelbare Welt: PCG, Landscape, Vegetation

1. PCG aus Python nur über `ExecuteGraphInstance`, asynchron abwarten, `Error` und `Value` prüfen. https://dev.epicgames.com/documentation/unreal-engine/scripting-the-unreal-editor-using-python
2. PCG-Parameter über `PCGGraphParametersHelpers` bzw. `SetGraphInstanceParams`, nicht über verschachteltes `set_editor_property`. [ABL] https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/PCGGraphParametersHelpers?application_version=5.7
3. Geländeänderungen per Skript in eigene Edit Layers; Stärke über Layer-Alpha. https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/LandscapeEditLayerBase?application_version=5.9
4. Stabile Dichte: fest sampeln, dann nach Positions-Zufallswert filtern. [ABL]
5. Level Snapshots nicht als Landscape-Sicherung verwenden. https://dev.epicgames.com/documentation/en-us/unreal-engine/level-snapshots-in-unreal-engine
6. GPU-PCG nicht für Inhalte mit Kollision, Ray Tracing oder Speicherbedarf. https://dev.epicgames.com/documentation/en-us/unreal-engine/using-pcg-with-gpu-processing-in-unreal-engine
7. Parameterdatei mit Verlauf statt Verlass auf Editor-Undo. [ABL]
8. MegaLights: kein Wasser/keine Wolken, Sonne über VSM. https://dev.epicgames.com/documentation/en-us/unreal-engine/megalights-in-unreal-engine

## 7. Spracheingabe zum Editor

1. Für `/voice` auf Deutsch `language` setzen, sonst wird Englisch erkannt. https://code.claude.com/docs/en/voice-dictation
2. Skriptsteuerung mit Abo: kein `--bare`, `ANTHROPIC_API_KEY` entfernen, mit `/status` prüfen. https://code.claude.com/docs/en/authentication
3. Für schnelle Reaktion eine offene Streaming-Sitzung statt Neustart je Befehl; bei TypeScript `startup()` zum Vorwärmen. https://code.claude.com/docs/en/agent-sdk/typescript
4. In `-p` Berechtigungen ausdrücklich setzen (`--allowedTools`/`--permission-mode`). https://code.claude.com/docs/en/headless
5. Unreal-Schnittstellen (30010, 8000) nur auf 127.0.0.1 belassen; `generateTransaction` für Rückgängig setzen. https://dev.epicgames.com/documentation/unreal-engine/remote-control-quick-start-for-unreal-engine
6. Kurze Befehle deterministisch lokal ausführen, nur Komplexes an das Modell. **[Vorschlag]**
7. Globale Taste mit `RegisterHotKey` + `MOD_NOREPEAT`; Hook nur bei echtem Halten, auf eigenem Thread. https://learn.microsoft.com/en-us/windows/win32/winmsg/lowlevelkeyboardproc

## 8. Fotorealistischer Naturboden, Wald und Seewasser (Projekt Schwedischer See, 25.12.2026 13:13)

Aus eigener Arbeit in 5.9.0 und drei Quellcode-Recherchen. „ungemessen“ heißt: Kosten auf der RTX 5090 noch nicht geprüft.

- **Boden als eine durchgehende Fläche statt aneinandergelegter Scans:** Nanite-Landscape mit Displacement (`used_with_nanite`, `enable_tessellation`, `displacement_scaling`, Eingang `MP_DISPLACEMENT`). Die Magnitude wird mit der Landscape-Z-Skalierung multipliziert (hier 64), also teilen. Kollision und Raytracing bleiben auf der Grundfläche, deshalb Hub klein und überwiegend nach oben.
- **Alles exakt aufsetzen:** Reliefformel zusätzlich in numpy nachrechnen (gleicher ganzzahliger Hash), als Raster speichern und beim Python-Aufsetzen zur Strahlmessung addieren. Unreals Python 3.13 nimmt per `pip install --target` numpy auf.
- **Farbe und Relief aus der unverschobenen Weltposition:** `GetWorldPosition_NoMaterialOffsets(Parameters)` unter `#if IS_NANITE_PASS`; Ableitungen **nicht** aus `Parameters.WorldPosition_DDX/DDY` (enthalten verschobene Mikroflächen → Streifenbildung), sondern analytisch aus Kameraabstand und Blickwinkel rechnen (berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 8 & `unreal-boden-streu-und-wald.md` Abschn. 2.3/6); im Displacement nur `SampleLevel`.
- **Streu nach echten Ursachen verteilen:** Karte aus Baumpositionen (Nadeln unter Nadelbäumen, Laub unter Birken), Lageplan-Zonen aus Referenzbildern, Mengen je m² aus Beobachtung.
- **Stammfuß:** Scan eines Stamms mit Wurzelanlauf so skalieren, dass sein Stamm im Baumstamm verschwindet; sichtbar bleiben nur die Wurzeln. Radien per GeometryScript messen. Dazu Bodenwölbung im Relief.
- **Weltweite Bodenstreu:** Landscape Grass Types statt gespeicherter Instanzen, vier Entfernungsringe, Kleinteile nur mit Contact Shadow, `grass.MaxInstancesPerComponent` bei großen Komponenten senken (ungemessen).
- **Megaplants-Wald:** `InstancedSkinnedMeshComponent` je Art und großer Zelle mit gemeinsamem `DynamicWindData`; das Plugin bietet auch Windkräfte und eine Kapsel, die Pflanzen beim Durchgehen wegdrückt.
- **Braunes, klares Seewasser:** eigene Fläche mit Single Layer Water, Koeffizienten in 1/cm (früherer Startwert 3 m Sichttiefe: Absorption 0,0060/0,0090/0,034, Streuung um 0,0003 — später abgeglichen auf 0,0060/0,0078/0,0155; berichtigt 29.12.2026, Abgleich `unreal-3d-welt-lernmomente.md`), Fläche aus Lumen-Strahlen nehmen, `r.Water.SingleLayer.Reflection.Denoising 1`.
- **Referenzvideo systematisch auswerten:** mehrere Agenten je Bildbereich, Ergebnis als Lageplan mit Himmelsrichtungen, Stückzahlen und gemessenen Farben. Das trifft deutlich besser als freies Verteilen.

## 9. Rechner ausreizen und richtige Reihenfolge beim Weltbau (25.12.2026 13:45)

Gemessen auf RTX 5090, i9-13900K, 128 GB RAM, UE 5.9.0; [ABL] = Ableitung, Budgets ungemessen.

**Tempo und Speicher**
- MCP-Python-Skripte mit `await asyncio.sleep(0)` direkt nach den Importen beginnen: Synchrone Skripte laufen sonst als eine Undo-Transaktion, der Editor wächst von 7 auf über 90 GB. Quelle: `python_scripting.py:814-824`.
- Datenträger prüfen (`Get-PhysicalDisk`), DDC und Zen auf NVMe legen, nie auf SATA-QLC. Umgebungsvariablen `UE-ZenDataPath`, `UE-LocalDataCachePath`, auch als Benutzervariablen.
- Autosave aus (`bAutoSaveEnable=False`, `[/Script/UnrealEd.EditorLoadingSavingSettings]`), Skripte speichern gezielt: sparte rund 10 Minuten an einem Vormittag.
- Shader-Worker: `PercentageUnusedShaderCompilingThreads=12.5` unter `[DevOptions.Shaders]` (Vorgabe 50 lässt die Hälfte der Threads ungenutzt).
- `landscape.Nanite.MaxSimultaneousMultithreadBuilds` (früher 2 bis 3 empfohlen) ist in 5.9.0 wirkungslos, weil `WaitLaunchNaniteBuild()` wegen Deadlock-Gefahr auskommentiert ist (berichtigt 29.12.2026, Quelltext 5.9.0: LandscapeNaniteComponent.cpp:286); gegen Speicherspitzen vor dem Bau den Editor frisch starten, nichts Großes nebenher rechnen und reservierten Speicher überwachen. Formen mit `nanite_lod_index=1` [ABL].
- Alles Rechenbare aus dem Editor heraus: Relief, Masken und Baumplanung in numpy/numba. Ein Relief mit 67 Mio. Punkten dauerte mit numba 6 s statt 170 s mit numpy. Offline-Rechnung und Editor-Bau gleichzeitig laufen lassen.
- Massen als Instanzen mit gemeinsamem Transform Provider setzen: 166.000 Bäume in 7 s statt über einer Minute.
- Material nach dem Bau mit `MaterialEditingLibrary.get_statistics` prüfen (0 Anweisungen = nicht übersetzt), sonst bleibt das graue Ersatzmuster unbemerkt.
- Dichteregler über vorbereitete Stufen (`_s0` bis `_s5`) mit Sichtbarkeit statt Neubau: wirkt in Sekundenbruchteilen und lässt sich exakt zurücknehmen.

**Reihenfolge:** Messen und Sichern → Grobform → Referenzabgleich bei neutralem Licht → Musterstück bis zur Abnahme → Skalieren → Licht und Wetter → Leistung laufend → Inhalt. Teure Fehler: Massenbepflanzung vor abgenommenem Musterstück, Licht vor Materialabgleich, Straßen erst nach dem Wald.

**Startwerte [ABL]:** 95 % der Bilder unter 16,7 ms; GPU je Bild für 60/100 fps: Nanite 4,5/2,8, Schatten 3,0/1,7, Lumen 3,5/2,0, Wasser 1,0/0,6 ms. Raytracing-Szene klein halten, Gras ausschließen. Foto gegen Render je Fläche ΔE2000 höchstens 5 bis 8. 8K bringt gegenüber 4K (Kachel 2 bis 2,5 m) erst unter etwa 1,5 m Abstand sichtbar mehr: `3840 / (2 d tan(FOV/2))` Pixel je Meter.

Quellen: https://dev.epicgames.com/documentation/en-us/unreal-engine/lumen-performance-guide-for-unreal-engine, https://dev.epicgames.com/documentation/unreal-engine/nanite-foliage, https://www.guerrilla-games.com/media/News/Files/GDC2017_VanMuijden_GPUBasedProceduralPlacementInHorizonZeroDawn.pdf, https://jcgt.org/published/0011/03/05/paper.pdf, Engine-Quellcode 5.9.0.

## 10. Absturzsicher bauen, Himmel, Wind, Wasser (25.12.2026 14:38)

**Absturzsicher (gemessen, wenn nicht anders markiert)**
- Dauerwächter für USER-/GDI-Objekte und reservierten Speicher mitlaufen lassen; Warnung ab 3000 bzw. 70 %, Neustart ab 6000 bzw. 80 %. Bei jedem Anstieg die letzte Protokollzeile und „Editor vorn/hinten“ mitschreiben: So war die Ursache in Minuten gefunden.
- `WindowsApplication.UseWorkerThreadForRawInput=1` (Projekteinstellung) gegen gestaute Mausdaten; lange Schritte bei Editor im Hintergrund.
- Materialien per Python: erst alle Knoten, dann Ausgänge und Shading Model, einmal `recompile_material`. Knoten mit `notify_mode=unreal.PropertyAccessChangeNotifyMode.NEVER` setzen (Quelltext, `MaterialExpressions.cpp:1614`).
- Große Karten nur neu einlesen, wenn die Quelldatei neuer ist als das Asset: 8K-BC7 kostet je Bild 30 bis 90 s.
- Ein Schritt = ein wiederholbares Skript; nach jedem Schritt speichern und zählen; `Ensure` ist kein Absturz.
- Nie gleichzeitig: Speichern und Nanite-Bau, Nanite-Bau und große Shader-Übersetzung, zwei Editoren an einem Projekt.
- Unbeaufsichtigt [ABL]: `-unattended`, `TdrDelay`/`TdrDdiDelay` 60 (https://dev.epicgames.com/documentation/unreal-engine/dealing-with-a-gpu-crash-when-using-unreal-engine), Grafikkarte ohne Übertaktung, Overlays aus, C: mindestens 40 GB frei.
- Vor Leistungsmessungen `nvidia-smi --query-gpu=pcie.link.width.current` prüfen: Eine RTX 5090 lief hier unbemerkt mit x4 statt x16.

**Regler mit exaktem Zurücknehmen:** Nach jedem Neubau die sichtbaren Dichtestufen einmal zwangsweise an die Reglerwerte angleichen, sonst weicht „rückgängig“ um einige Teile ab. Prüfen durch Zählen aller sichtbaren Instanzen vorher und nachher.

**Himmel und Wetter:** Sonne konstant 120.000 lx, Stand aus Datum, Uhrzeit und Ort rechnen; Wetter dämpft nur über Wolken und Nebel. Prüfziel `EV100 = log2(E/π)`. Belichtung -3 bis 16 EV mit Ausgleichskurve „Auge“. Höhennebel: Dämpfung je km ist `69,3 × FogDensity` (`ln(2)·100 = 69,315`, also nach Koschmieder 2 % `FogDensity ≈ 56,4 / Sichtweite[m]` ohne Atmosphärenanteil; die frühere Formel `43,2 / Sichtweite[m]` nutzte still eine 5-%-Schwelle ohne Atmosphärenanteil; berichtigt 29.12.2026, Quelltext 5.9.0: HeightFogCommon.ush:210-214). Eine Zustandstabelle und eine `MaterialParameterCollection` für alles Wetterabhängige.

**Wind:** Eine einzige Windquelle schreibt Bäume (`DynamicWindSubsystem.update_wind_parameters`), Quixel-Pflanzen, Wasser und Wolken; Schattenverhalten `Rigid` nur für wirklich starre Objekte ohne WPO/Wind — bewegte Bäume brauchen `AUTO` (sonst springende Schatten) oder WPO-Abschaltdistanz (berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 13); Amplitude nie 0; immer eine Rauschtextur setzen.

**Wasser:** Opacity 0, `RM_PIXEL_NORMAL_OFFSET` mit tiefenabhängiger Brechung statt festem IOR 1,333 (Festwert erzeugt Achat-/Marmormuster im Flachwasser; berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 17 Nr. 10), Netz aus der Wassermaske, dieselben Absorptionswerte (neuerer Stand 0,0060/0,0078/0,0155) für Oberseite, Unterseite und Unterwasserbild.

**Figur [ABL]:** Zuerst mit dem Vorlagen-Mannequin lauffähig machen, dann Animationen und MetaHuman. Bei sichtbarer Nanite-Verschiebung einen mitwandernden Kollisionsteppich aus derselben Höhenrechnung erzeugen.

## 11. Weiterführende Themendateien

Naturwelt: `naturwelt-wind-und-bewegung`, `-see-wasser-und-wellen`, `-seegrund`, `-unterwasser-schwimmen-boot-fische`, `-waldboden-und-vegetation-schweden`, `-wetter-licht-himmel`, `-geraeusche`. Unreal: `spielfigur-unreal`, `unreal-boden-streu-und-wald`, `unreal-weltbau-leistung-und-stabilitaet`, `unreal-regelbare-welt`, `unreal-fernsteuerung-mcp-python-sprache`. Dazu `gelaende-geodaten-und-photogrammetrie`, `fab-megascans-und-freie-inhalte`. Je Thema gibt es eine `-kurzcheck.md`.

## Quellenschlüssel zu Abschnitt 2

Epic, direkt gelesen:
- [MCP59] https://dev.epicgames.com/documentation/unreal-engine/unreal-mcp-in-unreal-editor?lang=en-US
- [MCP58] https://dev.epicgames.com/documentation/unreal-engine/unreal-mcp-in-unreal-editor?application_version=5.8
- [RN59] https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes?lang=en-US
- [PY] https://dev.epicgames.com/documentation/unreal-engine/using-python-with-ai-agents-in-unreal-engine?lang=en-US
- [PYED] https://dev.epicgames.com/documentation/unreal-engine/scripting-the-unreal-editor-using-python?lang=en-US
- [PCG] https://dev.epicgames.com/documentation/unreal-engine/working-with-pcg-and-llms-using-unreal-mcp-in-unreal-engine
- [ACP] https://dev.epicgames.com/documentation/unreal-engine/run-external-ai-agents-in-the-unreal-assistant-panel-in-unreal-engine?lang=en-US
- [CAN-O] https://dev.epicgames.com/documentation/unreal-engine/unreal-canvas-overview-in-unreal-engine
- [CAN-S] https://dev.epicgames.com/documentation/unreal-engine/getting-started-with-unreal-canvas-in-unreal-engine
- [UEFN-PY] https://dev.epicgames.com/documentation/fortnite/python-scripting-with-uefn-mcp (UEFN, nicht Standard-UE)
- [UEFN44] https://dev.epicgames.com/documentation/fortnite/44-00-fortnite-ecosystem-updates-and-release-notes (UEFN)

Epic, über Zusammenfassungsdienst gelesen:
- [F59] https://forums.unrealengine.com/t/unreal-engine-5-9-released/2880274
- [PREV] https://forums.unrealengine.com/t/unreal-engine-5-9-megajam-preview/2852840
- [QFE] https://forums.unrealengine.com/t/current-available-quick-fix-solutions/2829
- [FAB] https://www.fab.com/o/news/fab-meets-your-ai-agent-search-and-install-assets-through-unreal-mcp
- [PYSET] https://dev.epicgames.com/documentation/unreal-engine/python-settings-in-the-unreal-engine-project-settings?lang=en-US
- [RC] https://dev.epicgames.com/documentation/en-us/unreal-engine/remote-control-quick-start-for-unreal-engine
- [RCWS] https://dev.epicgames.com/documentation/unreal-engine/remote-control-api-websocket-reference-for-unreal-engine?lang=en-US (nur Suchausschnitt)
- [EUW] https://dev.epicgames.com/documentation/unreal-engine/editor-utility-widgets-in-unreal-engine?lang=en-US

Epics Claude-Code-Plugin (lokale Kopie, Version 3.1.1, gelesen; Repo https://github.com/EpicGames/unreal-engine-skills-for-claude-code-plugin):
- [PLUG] README.md, skills/unreal-mcp/SKILL.md, references/setup.md, references/operations.md

Community (nicht von Epic bestätigt):
- [CAT] https://tc-imba.github.io/ue-official-mcp/references/toolsets/ (Toolset-Katalog, 5.8.0)
- [FB] https://forums.unrealengine.com/t/feedback-after-using-modelcontextprotocol-toolsets-agentically/2731505
- [SK59] https://github.com/chongdashu/unreal-5.9-skill/blob/main/.claude/skills/unreal-5-9/SKILL.md (5.9.0, unter macOS erprobt)

- **Doppelt genutzte Bildkanäle brauchen einen Wächter** (selbst erlebt, 30.12.2026, 10:00 Uhr): Trägt ein Kanal je nach Ort zweierlei (hier Walddichte abseits der Straßen, Grabenwasser an Straßen), wird jede später gebaute Straße falsch gelesen: spiegelnde Wasserflächen mit geraden Kanten an 21 Orten. Nach jeder Änderung am Straßennetz den Kanal dort bereinigen und prüfen, dass null falsche Zellen bleiben. Fallen beim Bauen per Python: `bugs/gaming/unreal-engine.md`, Abschnitt 50.

## Lizenzen und KI-Training (Webrecherche, 31.12.2026 12:51, keine Rechtsberatung)
- **Engine:** Epic hat mit EULA-Update 22 (30.10.2026) das Verbot gestrichen, Engine und Quelltext als Trainingsmaterial für generative KI zu nutzen. UE 5.9 läuft unter der EULA vom 10.12.2026. https://www.unrealengine.com/eula-change-log/unreal
- **Eigener C++-Code** gehört einem selbst, auch wenn er die Engine aufruft; aus Epic-Vorlagen abgeleiteter Code nicht.
- **Fab und Megascans:** Rohdateien nie einzeln weitergeben, mit „NoAI“ markierte Inhalte nie in Trainingsdaten. Gerenderte Bilder und Videos dürfen gezeigt werden. https://www.fab.com/eula
- **Sonniss-Klänge (Lizenz 2.0 ab 27.08.2026):** jede Nutzung für KI-Training untersagt. https://sonniss.com/gdc-bundle-license/
