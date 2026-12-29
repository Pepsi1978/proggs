# Unreal Engine 5.8/5.9: Bugs und Fallen

**Stand:** 26.12.2026 08:56 · **Anker:** Unreal Engine 5.9.0 (10.12.2026), 5.8.4 (20.10.2026), RealityScan 2.2 · Webrecherche, Abschnitt 8 im Editor selbst erlebt, übrige Abschnitte nicht. [ABL] = eigene Ableitung.

Gegenstück: `best-practices/gaming/unreal-engine.md`

## 1. Version und Installation

1. Symptom: 5.8/5.9 installiert nur Core Components. Ursache: Launcher älter als 0.132.0. Versionen: 5.8, 5.9. Fix: "Manage modules and plugins" und Komponenten nachwählen. URL: https://forums.unrealengine.com/t/unreal-engine-5-9-released/2880274
2. Symptom: C++-Build mit neuer VS-2026-Version scheitert bzw. nicht unterstützt. Ursache: MSVC 14.51 wird nicht unterstützt. Versionen: 5.9. Fix: 14.50-LTSC-Toolset installieren. URL: https://dev.epicgames.com/documentation/unreal-engine/setting-up-visual-studio-development-environment-for-cplusplus-projects-in-unreal-engine (das Symptom "scheitert" ist abgeleitet, die Seite sagt nur "nicht unterstützt")
3. Symptom: Gepacktes Projekt stürzt beim Laden von PVE/Nanite-Foliage-Meshes ab (RawIndexBuffer.h Assert). Ursache: ungeklärt. Versionen: 5.8, 5.8.1. Fix: keiner bestätigt; Nanite am Mesh abschalten (Darstellung leidet). URL: https://forums.unrealengine.com/t/procedural-vegetation-nanite-foliage-meshes-crash-packaged-project/2730886
4. Symptom: VRAM wächst je Öffnen des MetaHuman Creator um etwa 1 GiB. Ursache: unbekannt. Versionen: 5.9.0. Fix: keiner. URL: https://forums.unrealengine.com/t/ue-5-9-0-metahuman-creator-retains-about-1-gib-of-additional-dedicated-gpu-memory-per-reopen/2885142
5. Symptom: Web-Export ohne UI auf iOS 26.0.1. Ursache: fehlendes WebGPU-Vertexformat in WebKit. Versionen: 5.9.0. Fix: iOS aktualisieren; 5.9.1 angekündigt. URL: https://forums.unrealengine.com/t/unreal-engine-5-9-released/2880274
6. Symptom: PCG-Paint-Tool aktualisiert nicht live. Ursache: unbekannt. Versionen: 5.8.4 (UE-401568). Fix: beliebige andere Aktion ausführen. URL: https://forums.unrealengine.com/t/5-8-4-hotfix-released/2842775

## 2. MCP-Steuerung und Unreal Canvas

1. **Symptom:** Neue Projekte, Agent hat keine Level-/Actor-/Asset-Werkzeuge. **Ursache:** Toolset-Plugins aus, MCP an (UE-412135). **Versionen:** 5.9 Preview 1. **Fix:** All Toolsets aktivieren, neu starten; QFE schaltet es standardmäßig ein. **URL:** [PREV], [QFE]
2. **Symptom:** Server läuft, nur `AgentSkillToolset` sichtbar. **Ursache:** Toolset-Plugins nicht aktiviert (Ursache im Thread nicht bestätigt). **Versionen:** 5.8. **Fix:** AllToolsets (und EditorToolset) aktivieren, Neustart. **URL:** https://forums.unrealengine.com/t/5-8-stable-mcp-is-not-initializing-exposing-tools-was-no-an-issue-in-5-8-preview/2729455
3. **Symptom:** `CaptureViewport` mit leeren Argumenten: `input param "captureTransform" needs a default value`. **Ursache:** optionale Structs ohne Default. **Versionen:** 5.8.3. **Fix:** `{"captureTransform":null,"annotations":null}`. **URL:** https://github.com/EpicGames/unreal-engine-skills-for-claude-code-plugin/issues/7
4. **Symptom:** `save_assets` meldet Erfolg, nichts gespeichert. **Ursache:** PIE läuft bzw. Paket nicht dirty. **Versionen:** 5.8.x. **Fix:** PIE stoppen, speichern, zurücklesen; in Python `only_if_is_dirty=False`. **URL:** [FB], [SK59]
5. **Symptom:** StringTable-Änderungen verschwinden; `import_file` kann vorhandenes Asset gelöscht zurücklassen. **Ursache:** Paket nicht dirty / Create-Konflikt. **Versionen:** 5.8.x. **Fix:** `string_table.modify()` vor Import; vorher sichern. **URL:** [FB]
6. **Symptom:** `set_properties` auf `UInputMappingContext.Mappings` meldet Erfolg, `get_properties` bestätigt, Asset bleibt leer. **Ursache:** vermutet Reflection-Setter. **Versionen:** 5.8.0. **Fix:** Mappings im Editor anlegen. **URL:** https://forums.unrealengine.com/t/unreal-mcp-modelcontextprotocol-objecttools-set-properties-on-uinputmappingcontext-mappings-silently-fails-to-persist-get-properties-returns-phantom-values/2732377
7. **Symptom:** Fehlschläge kommen als OK mit Fehlertext; `list_toolsets` direkt nach Start unvollständig. **Ursache:** unstrukturierte Fehler, späte Registrierung (Autor-Vermutung). **Versionen:** 5.8. **Fix:** Antworttext prüfen, vollständige Liste abwarten. **URL:** https://forums.unrealengine.com/t/unreal-mcp-codex-issue-analysis-report/2730883
8. **Symptom:** Tool-Antwort besteht aus tausenden Blueprint-Fehlerzeilen, Schreibvorgang lief trotzdem. **Ursache:** vermutet Spawner-Vorschauactors. **Versionen:** UEFN 42.20. **Fix:** keiner; vor Wiederholung Zustand lesen. **URL:** https://forums.unrealengine.com/t/mcp-tool-calls-return-blueprint-runtime-errors-instead-of-the-tools-return-value/2833175
9. **Symptom:** Nach Editorneustart veraltete Sitzung/Werkzeuge weg. **Ursache:** Server lebt im Editorprozess; Agent im eingebauten Terminal stirbt mit. **Versionen:** 5.8. **Fix:** `/mcp` neu verbinden, externes Terminal oder Proxy. **URL:** [FB], [PLUG], https://forums.unrealengine.com/t/critical-issue-with-new-mcp-workflow/2731256
10. **Symptom:** Windows: SessionStart-Hook des Epic-Plugins läuft außerhalb eines UE-Projekts ins 5-s-Timeout. **Ursache:** Git Bash liest `//*.uproject` als UNC-Netzwerkpfad. **Versionen:** Plugin 3.1.1. **Fix (vorgeschlagen, nicht gemergt):** in `find_project_root` `local directory="${1%/}"`. Die lokale Kopie enthält den Fix nicht. **URL:** https://github.com/EpicGames/unreal-engine-skills-for-claude-code-plugin/issues/12
11. **Symptom:** Nach Editorende bleibt Port bis ca. 23 s belegt; neuer Editor bindet nicht und versucht es nicht erneut. **Ursache:** nicht genannt. **Versionen:** 5.9.0 (macOS). **Fix:** warten bzw. `ModelContextProtocol.StartServer`. **URL:** [SK59]

## 3. Fab, Megascans, Lizenzen

Forenberichte von Nutzern, nicht selbst geprüft, nur aus Suchauszügen:
1. UE 5.8: Absturz/GPU-Crash mit Megaplants im paketierten Build bzw. Offline-Render; gemeldeter Workaround: Skeletal Meshes aus der PVE-Datei neu exportieren (hilft nicht allen). https://forums.unrealengine.com/t/ue-5-8-megaplants-error-crash/2730113
2. Hohe Game-Thread-Zeiten bei vielen instanzierten Megaplants (5.7.2, laut Thread auch 5.8.1). https://forums.unrealengine.com/t/severe-game-thread-slowdown-with-megaplants-nanite-foliage-at-scale-ue-5-7-2/2698484
3. Eigene Beobachtung 25.12.2026: Fab Agent API liefert bei is_free=false trotzdem Gratis-Listings (Filter scheint wirkungslos). Zum Zählen is_free=true mit aggregate_on verwenden.

## 4. RealityScan / Photogrammetrie

1. RealityScan, falsche Höhen beim Ortho-Export
   - Symptom: Höhen im World-File falsch (Beispiel 34,12 m statt 29,000 m), in der App korrekt.
   - Ursache: nicht genannt. Von Epic-Mitarbeiter am 18.03.2026 als Bug bestätigt.
   - Versionen: nicht genannt; ob in 2.2 behoben: offen.
   - Fix: kein offizieller; Nutzer korrigiert per Skript anhand der .rsortho-Datei.
   - URL: https://forums.unrealengine.com/t/wrong-hight-after-export-of-an-orthofoto-bug/2706982

2. RealityScan 2.2, Absturz auf AMD (für die RTX 5090 nicht relevant) [Forum]
   - Symptom: Absturz beim Start von Normal Detail oder höher sowie beim Einfärben des Preview-Modells (RX 7800 XT).
   - Ursache: Zugriffsfehler in amdhip64_7.dll (Nutzeranalyse).
   - Versionen: RealityScan 2.2, Treiber 26.8.1.
   - Fix: Rückkehr auf Adrenalin 26.6.4 (Nutzermeldung).
   - URL: https://forums.unrealengine.com/t/realityscan-2-2-crashes-as-soon-as-i-hit-normal-detail-or-higher-mesh-on-amd-gpu-rx7800-xt-16gb-vram-with-26-8-1-drivers-also-crashes-when-colorizing-preview-model/2818690

3. COLMAP, leere Tiefenkarten auf Blackwell-GPUs
   - Symptom: leere PatchMatch-Ergebnisse.
   - Ursache: nicht genannt; betrifft sm_100+. [Ableitung] RTX 5090 ist eine Blackwell-Karte.
   - Versionen: vor 4.1.0.
   - Fix: COLMAP 4.1.0 (26.06.2026) oder neuer.
   - URL: https://colmap.github.io/changelog.html

4. OpenDroneMap, Abbruch bei neuen DJI-SRT
   - Symptom: Videoverarbeitung bricht ab, wenn die SRT nur `rel_alt`/`abs_alt` statt `altitude` enthält.
   - Ursache: Parser setzte den Schlüssel `altitude` voraus.
   - Versionen: nicht genannt.
   - Fix: laut Maintainer Commit 9fd3bf3, Issue am 17.07.2024 geschlossen.
   - URL: https://github.com/OpenDroneMap/ODM/issues/1698

## 5. Höhen- und Geodaten (Schweden)

1. **PNG wird still 8-bittig:** Der GDAL-PNG-Treiber schreibt alles außer UInt16 als 8 Bit. Folge: Treppenstufen. Abhilfe: `-ot UInt16`. [P] https://gdal.org/en/stable/drivers/raster/png.html
2. **Treppenstufen durch Export als Bild** (gerendertes Kartenbild aus QGIS statt Datenexport) oder 8-Bit-Quelle. [S] https://forums.unrealengine.com/t/hiressattalitedata-landscape-stair-steping-effect/157623
3. **Vertauschte Achsen:** EPSG:3006 ist amtlich Nord/Ost; Kachelnamen sind ebenfalls Nord_Ost (`m643_44`). Abhilfe: Achsreihenfolge im Code festlegen, an bekanntem Punkt prüfen.
4. **Flache Seefläche ohne Grund:** kein Datenfehler, sondern Eigenschaft des DTM; Grund selbst erzeugen.
5. **NoData −9999 in die Skalierung geraten:** zerstört zmin und erzeugt Löcher. Vorher füllen. [A]
6. **Falsche Z-Skala:** Faktor 1/512 (0,001953125), nicht 1/128, bezogen auf die Spanne der vollen 16 Bit. [P]
7. **Oberflächen- statt Geländemodell:** GLO-30 enthält Bäume und Gebäude; Uferwald erscheint als Wall. [P/A]
8. **Baumhöhe zehnfach zu groß:** Raster der Skogsstyrelsen ist in Dezimetern. [P]
9. **Veraltete Anleitungen:** „grid 1+“, 2,5-km-Kacheln, FTP-/Link-Downloads und EU-DEM sind abgelöst oder eingestellt.

## 6. Regelbare Welt: PCG, Landscape, Vegetation

1. Symptom: Undo nach Umbenennen/Löschen eines platzierten Blueprint-Actors leert die Graph-Parameter je Instanz seiner PCG-Komponente. Ursache (Vermutung des Melders): Undo setzt ein in der Transaktion erzeugtes Graph-Instanz-Duplikat zurück. Versionen: 5.8.4 (macOS und Windows 11). Fix: laut Antwort in 5.9 Preview behoben; Umgehung: Overrides in Component Instance Data sichern, in OnConstruction wiederherstellen. https://forums.unrealengine.com/t/ue-5-8-4-editor-undoing-an-edit-to-a-placed-blueprint-actor-empties-its-pcg-components-per-instance-graph-parameters/2848715
2. Symptom: Strg+Z nach Löschen eines PCG-Actors: Graph-Parameterbereich fehlt, keine Erzeugung. Ursache: offen (UE-351823). Version: nicht genannt (Okt. 2025). Fix: keiner; Komponente deaktivieren/aktivieren half nur im Repro. https://forums.unrealengine.com/t/pcg-undo-a-pcg-actor-delete-remove-graph/2680386
3. Symptom: GPU-Spawner ignoriert `StaticMeshComponentPropertyOverride`. Ursache: Bug laut Epic-Antwort (UE-364378). Version: nicht genannt (Feb. 2026). Fix: keiner; Umgehung Template Descriptor (nicht je Punkt) oder CPU. https://forums.unrealengine.com/t/pcg-static-mesh-spawner-silently-ignores-static-mesh-component-property-overrides-when-execute-on-the-gpu-is-enabled/2704990
4. Symptom: Python `set_editor_property("Density", ...)` auf PCG-Parameter: "Failed to find property". Ursache: offen. Version: nicht genannt (Okt. 2024). Fix: unbeantwortet; vermutlich Helper-Funktionen [ABL]. https://forums.unrealengine.com/t/how-to-change-pcg-graph-parameters-from-python/2060532
5. Symptom: zur Laufzeit per Blueprint gesetzter Graph-Parameter wirkt trotz Cleanup/Generate nicht. Ursache: offen. Version: nicht genannt (Juli 2026). Fix: keiner. https://forums.unrealengine.com/t/pcg-graph-instance-parameters-set-via-blueprint-at-runtime-dont-affect-generation-only-editing-them-in-the-details-panel-works/2736745
6. Symptom: Nanite Voxel Foliage wird auf manchen Plattformen nicht gerendert. Versionen: vor 5.8.2. Fix: 5.8.2. https://forums.unrealengine.com/t/5-8-2-hotfix-released/2746335
7. Symptom: "Reinitialize Height/Weights" von Landscape Patches wirkt beim ersten Mal nicht. Versionen: vor 5.8.3. Fix: 5.8.3. https://forums.unrealengine.com/t/5-8-3-hotfix-released/2833315
8. Symptom: seltener Landscape-Absturz nach Undo. Versionen: vor 5.8.4. Fix: 5.8.4. https://forums.unrealengine.com/t/5-8-4-hotfix-released/2842775
9. Symptom: PCG Editor Mode Paint Tool aktualisiert nicht live (UE-401568). Version: 5.8.4. Fix: offen; beliebige andere Aktion zeigt die Meshes. https://forums.unrealengine.com/t/5-8-4-hotfix-released/2842775

## 7. Spracheingabe zum Editor

1. **Symptom:** `/voice` unter Windows: Leertaste schreibt Leerzeichen, keine Transkription. **Ursache:** Regression in der Halte-Erkennung. **Versionen:** 2.1.83 (auch 2.1.81 bzw. 2.1.84 gemeldet). **Fix:** laut Anthropic-Mitarbeiter in 2.1.84 behoben; Einzelmeldung: `/voice` zweimal aus/an. **URL:** https://github.com/anthropics/claude-code/issues/38682 , https://github.com/anthropics/claude-code/issues/38968
2. **Symptom:** Halte-Modus: erneutes Halten zum Weiterdiktieren sendet den halben Prompt. **Ursache (laut Meldung):** Tasten-Autowiederholung zählt als Doppeltipp innerhalb 300 ms. **Versionen:** im gelesenen Ausschnitt nicht genannt. **Fix:** keiner (als „not planned“ geschlossen, 15.10.2026); Antipp-Modus als Ausweich ist eine Folgerung. **URL:** https://github.com/anthropics/claude-code/issues/88717
3. **Symptom:** faster-whisper/Windows: „Library cublas64_12.dll is not found or cannot be loaded“. **Ursache:** CUDA-DLLs nicht im Suchpfad. **Versionen:** getestet mit faster-whisper 1.2.1, ctranslate2 4.9.1. **Fix:** `pip install nvidia-cublas-cu12`, `nvidia/cublas/bin` vor dem Modellladen in PATH; alternativ Purfview-Bibliotheken. **URL:** https://github.com/SYSTRAN/faster-whisper/issues/1726 , https://github.com/SYSTRAN/faster-whisper/issues/1276
4. **Symptom:** „Could not locate cudnn_ops64_9.dll“. **Ursache:** cuDNN 9 fehlt bzw. Unterordner nicht im PATH. **Versionen:** u. a. CUDA 12.8, cuDNN 9.7, Python 3.12. **Fix:** cuDNN installieren, `…\CUDNN\v9.x\bin\12.x` in PATH. **URL:** https://github.com/SYSTRAN/faster-whisper/issues/1230
5. **Symptom:** Porcupine-Aktivierungswort startet nicht mehr. **Ursache:** Free-Tier-AccessKeys deaktiviert. **Versionen:** ab 30.06.2026. **Fix:** bezahlter Schlüssel oder andere Engine. **URL:** https://community.home-assistant.io/t/fyi-picovoice-confirmed-free-tier-accesskeys-will-stop-working-after-june-30-2026/1012744
6. **Symptom:** Globale Halte-Taste reagiert plötzlich nicht mehr, ohne Fehler. **Ursache:** Low-Level-Hook überschreitet `LowLevelHooksTimeout` und wird still entfernt. **Versionen:** Windows 7 und neuer. **Fix:** eigener Thread, sofort zurückkehren, oder Raw Input. **URL:** https://learn.microsoft.com/en-us/windows/win32/winmsg/lowlevelkeyboardproc
7. **Symptom:** `claude --bare -p` meldet sich nicht mit dem Abo an / `-p` rechnet unerwartet über API ab. **Ursache:** `--bare` ignoriert Abo-Login; gesetzter `ANTHROPIC_API_KEY` hat in `-p` Vorrang. **Versionen:** aktuelle Doku. **Fix:** ohne `--bare`, Variable entfernen. **URL:** https://code.claude.com/docs/en/headless , https://code.claude.com/docs/en/authentication

## 8. Selbst im Editor erlebt (5.9.0, Projekt Schwedischer See, 25.12.2026)

- **Rechteckige Flächen im Landscape-Material.** Symptom: Böden wechseln an geraden Kanten im 1- bis 2-m-Raster. Ursache: Value Noise im Custom-Knoten mit `frac(p*123.34)…`-Hash; der Compiler rundet `h(i+1)` und `h(i')` verschieden, an Zellgrenzen springt der Wert. Wirkt wie eine Texturnaht, ist aber keine. Fix: ganzzahliger Hash (pcg2d auf `int2(round(i))`).
- **Texturen mit echter Naht oder sichtbarer Kachelung.** Einzelne Megascans-„Surfaces“ sind nicht nahtlos. Vorher messen: Randdifferenz geteilt durch mittlere Nachbardifferenz, um 1,0 ist gut, ab 1,4 sichtbar. Gegen Wiederholung: Hex-Mischung mit drei versetzten Proben und `SampleGrad`; `ddx/ddy` unter `#if PIXELSHADER || COMPUTE_SHADED`: Im Nanite-Base-Pass ist `PIXELSHADER` 0, sonst greift der Ersatzgradient und der Boden wird matschig.
- **Schwebende Objekte.** Ursache: Bodenstrahl traf bereits gesetzte Felsen. Fix: alle eigenen Mesh-Akteure in `actors_to_ignore`, Auflage als Minimum über die ganze Grundfläche, danach automatische Prüfung.
- **Doppelt gesetzte Instanzen.** Ein Python-Lauf, dessen HTTP-Antwort ins Zeitlimit läuft, läuft im Editor trotzdem zu Ende. Wiederholen verdoppelt. Fix: Schritte mehrfach ausführbar machen (eigenen Ordner oder Namen vorher räumen), danach zählen.
- **Fab-Importe liegen nur im Arbeitsspeicher**, bis `save_dirty_packages` lief. Nach jedem Ladeblock speichern.
- **„Not run: … slow task“ minutenlang bei fast unbelasteter CPU:** Editor speichert automatisch und erzeugt Vorschaubilder. Warten, kein Hänger; vorher auf ein offenes Dialogfenster prüfen.
- **World Partition nach Neustart leer:** Regionen sind ungeladen, erst alle Akteure laden, sonst findet auch die Suche nichts.
- **Rote Meldung „Cached lighting … clipped“** bei fester Belichtung über EV 12: `r.EyeAdaptation.CachedLightingPreExposure` anheben (Projekteinstellung).
- **Massenbäume:** Megaplants sind SkeletalMeshes, klassisches Foliage nimmt sie nicht. `InstancedSkinnedMeshComponent.add_instances` je Zelle und Baumart setzt rund 50.000 Bäume in 20 bis 40 s.
- **Uneinheitliche Höhen bei Geodaten aus zwei Ländern:** Der Seespiegel im Modell weicht um einige Dezimeter vom Tabellenwert ab; bei mir lag das Wasser 0,31 m zu hoch, ein Drittel einer kleinen Insel fehlte. Seespiegel immer aus dem Raster selbst messen (häufigster Wert).

- **Absturz beim Einschalten von Nanite am großen Landscape (9 × 13 km, 2-m-Raster).** Log: „Ran out of memory … Auslagerungsdatei ist zu klein“, andere Programme melden 0xc000012d, sogar `dwm.exe` startet neu. Ursache: Alle Streaming-Proxys bauen gleichzeitig, je Stück (1 Mio. Dreiecke) zeitweise rund 30 GB. Fix: `landscape.Nanite.MaxSimultaneousMultithreadBuilds` begrenzen (Vorgabe -1 = unbegrenzt), hier 3; reservierten Speicher überwachen (Commit), nicht nur belegten RAM. Fertige Stücke bleiben im DDC.
- **Editor belegt nach vielen Python-Läufen über 90 GB**, frisch gestartet 7 GB (vermutlich Undo-Verlauf mit großen Instanzlisten). Fix: speichern und neu starten, bevor speicherhungrige Bauten laufen.
- **Material löschen und neu anlegen dauert in großer Welt über eine Minute** (Verweissuche). Fix: `delete_all_material_expressions` und wiederverwenden.
- **„Object-space skinning buffer reached max capacity“** bei vielen InstancedSkinnedMeshComponents: 22-Bit-Grenze, keine Konsolenvariable. Fix: allen Komponenten dasselbe `DynamicWindData` als Transform Provider geben und größere Zellen. Quelle: `SkinningDefinitions.h:97`, `SkinningSceneExtension.cpp:1582`.
- **Schwarzer Streifen an der Uferlinie bei Single Layer Water:** Engine blendet die Reflexion unter 50 cm Tiefe aus (`SingleLayerWaterComposite.usf:251`), ein auch unter Wasser wirkender Nässefaktor macht den Grund schwarz. Fix: Nässe nur über der Wasserlinie.
- **`GrassDensity` zählt je 100 m²**, nicht je 10 m² wie im Kommentar (`LandscapeGrass.cpp:2085`).
- **Landscape Grass und Kollision kennen Nanite-Displacement nicht:** Teile schweben oder versinken. Fix: Hub klein halten, dieselbe Höhe beim Aufsetzen mitrechnen oder per WPO nachführen.

- **Editor-Speicher wächst mit jedem Python-Lauf (bestätigte Ursache im Quellcode):** Das Werkzeug `execute_python` kapselt synchrone Skripte in eine Undo-Transaktion (`python_scripting.py:823`). Fix: erste Anweisung `await asyncio.sleep(0)`; Nebenwirkung: kein Strg+Z für dieses Skript, eigenes Rückgängig vorsehen.
- **Custom-HLSL: „missing input N (XY)“, obwohl alles verbunden ist:** Zwei Eingänge heißen gleich (hier Schicht S + Normalkarte = „SN“ und die Karte „SN“). Folge: graues Schachbrett statt Material, Python meldet nichts. Fix: Namen auf Eindeutigkeit prüfen, `get_statistics` auswerten.
- **Unscharfer, streifiger Boden bei Nanite-Displacement:** Ableitungen aus `Parameters.WorldPosition_DDX/DDY` enthalten die verschobenen Mikroflächen. Fix: Pixelgröße analytisch aus Kameraabstand und Blickwinkel für `SampleGrad` rechnen.
- **Texturen in eigenem HLSL bleiben unscharf:** Das Streaming kennt die Kachelgröße nicht. Fix: `never_stream` für Bodentexturen (Speicher einplanen) .
- **Seen an der Landesgrenze:** Amtliche Uferpolygone enden an der Grenze mitten im See, der Rest wurde Land (227 ha). Fix: OSM-Fläche mit Höhengleichheit ergänzen, Ergebnis als Karte ansehen.
- **ZenLocal „Operation too slow“** während großer Bauten: Cache auf SATA-QLC-SSD. Fix: NVMe.
- **Nur 16 Shader-Worker auf 32 Threads:** Vorgabe `PercentageUnusedShaderCompilingThreads=50` (`BaseEngine.ini:2194`).
- **Unbestätigt, beobachten:** Game Thread 180 bis 550 ms mit sehr vielen Megaplants-Bauteilen (5.7.2, 5.8.1), https://forums.unrealengine.com/t/severe-game-thread-slowdown-with-megaplants-nanite-foliage-at-scale-ue-5-7-2/2698484.

## 9. Abstürze beim Bauen, Himmel, Wind, Wasser, Figur (25.12.2026 14:38)

Selbst erlebt = im Editor 5.9.0 passiert und behoben. Quelltext = aus der Engine 5.9 gelesen, nicht nachgestellt.

**Abstürze**
- **„Window Creation Failed (Error Code 1158)“, User Objects 10000 (selbst erlebt).** Symptom: Absturz mitten in einem langen Python-Schritt, meist in `ImportAssetTasks`/`FSlowTask::MakeDialog`. Ursache: Der Game-Thread ist blockiert, währenddessen stauen sich Maus-Rohdaten (`WM_INPUT`); jede hält ein USER-Objekt (Eigentest: 165 Nachrichten = 165 Objekte). Eine 1000-Hz-Maus füllt die 10.000 in rund 12 s. Nur wenn der Editor im Vordergrund ist und die Mausansicht aktiv war; nach dem Skript fällt der Wert sofort auf rund 60. Fix: `WindowsApplication.UseWorkerThreadForRawInput=1` unter `[ConsoleVariables]` in `DefaultEngine.ini` (Vorgabe 0, `WindowsApplication.cpp:934`), Editor bei langen Schritten im Hintergrund lassen, USER-Objekte mit `GetGuiResources` überwachen (ab 6000 neu starten). Den Schalter seitdem ohne Rückfall in Betrieb, Langzeitbeweis steht aus.
- **MCP meldet dauerhaft „running a slow task“ (selbst erlebt).** Ursache: `unreal.ScopedSlowTask(...).__enter__()` ohne `__exit__`, hinterlässt sogar einen hängenden Zeiger (`PyCore.cpp:522-542`). Fix: nur als `with`; Editor neu starten. Ein äußerer Rahmen **ohne** `make_dialog()` verhindert innere Fortschrittsfenster nicht (`SlowTask.cpp:257-271`).
- **„Ensure condition failed … still being compiled“ beim Speichern** während des Landscape-Nanite-Baus (`AssetCompilingManager.cpp:710`). Der Ordner in `Saved/Crashes` ist dann kein Absturz (`CrashType Ensure`). Fix: vorher `Editor.AsyncAssetCompilationFinishAll`.
- **Editor-Python aus 5.8.3 kann in der Bereinigung abstürzen**, in 5.9 behoben: https://forums.unrealengine.com/t/ue5-8-pythonscriptplugin-crash-during-gc-fpycfunctionwithclosureobject-layout-omits-weakref-vectorcall-fields/2776052
- **NVIDIA-Treiber 621.47:** Nutzerberichte über schwarze Bilder und UE5-Abstürze auf RTX 4090/5090, unbestätigt: https://www.techpowerup.com/355522/geforce-621-47-users-report-black-screens-and-unreal-engine-5-crashes
- **Unter Windows startet Pythons `subprocess.run(['bash', …])` die WSL-Bash (selbst erlebt)**, auch wenn das Skript aus Git Bash kommt. Fix: vollen Pfad `C:/Program Files/Git/bin/bash.exe` nehmen.

**Wasser (Single Layer Water)**
- **Wasser schwarz oder deckend (selbst erlebt):** `Opacity` hat die Vorgabe 1 = deckende Oberfläche (`BasePassPixelShader.usf:1172`). Fix: Konstante 0 an `MP_OPACITY`.
- **Keine Lichtbrechung:** neue Materialien haben `RM_None`. Fix: `RM_PIXEL_NORMAL_OFFSET`, IOR 1,333 (`Material.cpp:1240`).
- **22 Übersetzungsfehler je Lauf (selbst erlebt):** Shading Model „Water“ gesetzt, bevor der Ausgabeknoten existiert; Unreal übersetzt nach jeder Änderung neu. Fix: Shading Model und Ausgänge ganz am Ende setzen.
- **Orangeroter Streifen im fernen Wasser bei tiefer Sonne (selbst erlebt):** Bäume jenseits von `r.RayTracing.Culling.Radius` (300 m) fehlen in der Raytracing-Szene, es spiegelt sich der grelle Horizont. Lösung im Projekt: Höhenkarte der Baumkronen im Wassermaterial entlang des Spiegelstrahls abtasten und `Specular` absenken.
- **Eine Wasserebene über die ganze Karte flutet jede Senke** (hier 393 ha). Fix: Netz nur aus der Wassermaske.
- **Keine Unterwassersicht:** `CameraIsUnderWater` ist fest `false` (`BasePassPixelShader.usf:1730`).

**Licht und Wetter**
- **Sonne unter dem Horizont auf 0 Lux macht die Dämmerung schwarz.** Die Atmosphäre braucht die Lichtstärke. Fix: konstant 120.000 lx.
- **Wolken ohne Schatten:** `cast_cloud_shadows` ist aus (`DirectionalLightComponent.cpp:347`); für Wasser zusätzlich `r.Water.SingleLayerWater.SupportCloudShadow=1` (nur beim Start).
- **Fransige Wolkenränder (selbst erlebt):** `r.VolumetricRenderTarget.Mode` 0; mit 1 sauber, 3 noch feiner und teurer.
- **`CachedLightingPreExposure`** hat zwei Grenzen: sicher ist `[Wert-12, Wert+8]`. 11 beschneidet die Nacht, 8 deckt -4 bis 16 EV (`PostProcessEyeAdaptation.cpp:248-290`).

**Wind und Figur (Quelltext)**
- DynamicWind ist nach Laden, Neustart und im Spiel wieder auf 5 m/s +X (`DynamicWindSubsystem.cpp:665-686`); ohne Rauschtextur fester Querschub; Bäume ab rund 150 m starr (`animation_min_screen_size` 0,1 auf 0,03 bis 0,04); Stärke 0 schaltet auch das Ausweichen ab.
- Figur läuft durch instanzierte Skelettbäume (Körper nur aus einem PhysicsAsset); Foot Placement kennt Nanite-Verschiebung nicht; `PhysSwimming` braucht ein Wasservolumen.

## 10. Wind, Material, Editor: weitere Fallen (25.12.2026 15:37)

**Selbst erlebt (5.9.0)**
- **Bäume biegen sich im Sturm kaum, nur Äste und Blätter wackeln.** `DynamicWind.Trunk.StiffnessCompensation` steht auf 0,5 und lässt nur rund ein Zehntel der Stammbiegung zu; `MaxBend`, `WindResponseScale` und `Modal.Compress*` ändern daran nichts (`Modal.*` wirkt nur auf Äste). Fix: auf 0 setzen, `DynamicWind.Trunk.MaxSettlingTime` von 6 auf 16. Gemessen: Wipfel einer 12- bis 15-m-Kiefer im 17-m/s-Sturm 6 statt 25 Bildpunkte Schwingbreite (`DynamicWindProvider.cpp:425, 2066-2107`).
- **Bildrate im Editor fällt auf genau 3 Bilder/s**, Aufnahmen sind verwischt, Skripte wirken träge: Editor liegt im Hintergrund („Use Less CPU when in Background“). Fix: `[/Script/UnrealEd.EditorPerformanceSettings] bThrottleCPUWhenNotForeground=False` in `%LOCALAPPDATA%/UnrealEngine/5.9/Saved/Config/WindowsEditor/EditorSettings.ini`. Bildraten nie im Hintergrund messen, dabei hielt ich die Drosselung für ein langsames Material.
- **4K-Ansicht wirkt pixelig:** Der Editor rechnet bei hoher Bildschirmauflösung intern kleiner. Fix: `r.Editor.Viewport.ScreenPercentageMode.RealTime=0`, `r.Editor.Viewport.ScreenPercentage=100`.
- **Graues Schachbrett nach Materialumbau:** ein `//`-Kommentar mitten in einer HLSL-Zeile verschluckte die Startwerte, dxc meldet „Instructions should not read uninitialized value“. Fix: HLSL vorab außerhalb von Unreal prüfen (Bauskript gegen ein nachgebautes `unreal`-Modul laufen lassen, jeden Custom-Block mit `dxc -T ps_6_6` übersetzen): 1 s statt 1 min und kein kaputtes Material in der Welt.
- **Wetterwechsel ruckelt sekundenlang:** `set_editor_property` meldet Lichter und Wolken jedes Mal komplett neu an. Fix: Setzer der Komponente (`set_intensity`, `set_fog_density` …) und nur bei Änderung.
- **See leuchtet bei tiefer Sonne orange:** Single Layer Water rechnet das Streulicht ohne Einfallswinkel. Fix: Streuung mit `sin(Sonnenhöhe) · (1 - Fresnel)` multiplizieren.
- **Neustart-Skript meldet „läuft schon“, danach ist der Editor zu:** alter Prozess war noch nicht ganz beendet. Fix: vor dem Start warten, bis der Prozess weg ist, danach prüfen, ob der neue da ist.

- **Editor und C++-Bau stehen beide still (0 % CPU), Shader-Helfer warten:** Unreal Build Accelerator (UBA) wird gleichzeitig vom laufenden Editor (Shader, Plugin UbaController) und von UnrealBuildTool benutzt und blockiert sich gegenseitig; nebenbei öffnet der UbaServer (Port 1345) ein Firewall-Fenster für „.NET Host“. Fix: C++ bei laufendem Editor mit `-NoUBA` übersetzen (`bAllowUBAExecutor=false`). Nach dem Beenden des UBT-Laufs arbeitet der Editor sofort weiter.

- **Nach dem Neustart ist ein Netzwechsel wieder weg:** `set_static_mesh()` aus Python merkt den Akteur nicht zum Speichern vor. Fix: `actor.modify()` und `set_editor_property('static_mesh', …)`, danach das Paket gezielt speichern.
- **Editor bleibt bei jeder Wetteränderung über 10 s stehen:** `update_material_instance` auf eine Instanz eines sehr großen Materials (6.300 Anweisungen). Fix: laufend geänderte Werte über `create_dynamic_material_instance` oder eine Parameter Collection setzen; vor dem Speichern der Karte die gespeicherte Instanz zurücksetzen.
- **Ferner Schaum oder Streumuster kippt auf alles oder nichts:** Mips mitteln Schwellwert-Texturen zu 0,5. Fix: ab 0,15 bis 0,6 m Pixelgröße auf die mittlere Deckung überblenden.
- **Weiße Linie um jeden Uferstein:** Ufersaum hängt nur an der Wassertiefe. Fix: mit Wellenankunft und Windoffenheit multiplizieren.

- **Volumenwolken körnig wie Sand, vor allem fast senkrecht über der Kamera:** `r.VolumetricCloud.DistanceToSampleMaxCount` steht auf 15 km, eine 700 m dicke Schicht bekommt nur alle rund 80 m eine Probe. Fix: 4 km, dazu `view_sample_count_scale` 2.
- **Tageswolken violett statt weiß:** Phase 0,8 und nur eine Streuordnung. Fix: Phase 0,75 / -0,15 mit 0,35, zwei Ordnungen, Beitrag 0,55, Verdeckung 0,42. Zu viel Beitrag (0,85 bei 0,22) macht sie flach wie Papier.
- **Wolken als Klötze:** gleiche Oberkante für die ganze Schicht. Fix: Oberkante aus dem Überschuss des Deckungsrauschens wölben, Unterseite flach lassen.
- **Löchrige Schatten im Wald, Protokoll „Virtual Shadow Map Page Pool overflow“:** `r.Shadow.Virtual.MaxPhysicalPages` 4096 reicht in 4K nicht. Fix: 8192 bis 12288 (Grafikspeicher beachten).
- **`PhysicalSurface.SURFACE_TYPE1` fehlt in Python:** Die Namen gibt es erst nach `+PhysicalSurfaces=(Type=SurfaceType1,Name="…")` in DefaultEngine.ini und Neustart. `PhysicalMaterialFactoryNew` braucht `physical_material_class`.

- **Zebrastreifen auf fernem Wasser:** gerechnete Wellennormalen mit festem Pixelwinkel und zu niedrigem Rauheitsdeckel. Fix: Fußabdruck mit `ddx`/`ddy` längs der Wellenrichtung, Deckel um 0,48.
- **Editor-Aufnahme nach Kamerasprung hart und körnig,** obwohl das laufende Bild gut ist: ein einzelnes Bild ohne Verlauf (`SceneCaptureToolsetEditor.cpp`). Fix: Kamera setzen, warten, ohne Vorgabe aufnehmen.

- **Editor stürzt beim FBX-Import eigener Modelle ab** (Zugriffsfehler in `FMeshDescription::ComputeBoundingBox`, gerufen aus `AddSimpleCollisions`), davor im Protokoll „Bad MeshDescription“ und „Polygonkanten, denen keine Dreiecke zugeordnet sind“: Interchange scheitert an bestimmten Vielecken und legt ein leeres Netz an. Fix: vor der Ausgabe in Blender alles in Dreiecke wandeln; im Import `get_static_mesh_description(0)` und `get_num_triangles(0)` prüfen, bevor Kollisionen berechnet werden.
- **Jeder Start dauert plötzlich vier Minuten länger** („LandscapeNaniteMesh wird erstellt“ beim Laden): Nach einer Höhenänderung wurde das Nanite-Gelände nicht neu gebaut und gespeichert. Fix: nach jeder Höhenänderung Nanite bauen und die Geländeteile speichern.
- **Vorhandene Assets sind nach einem Neustart „weg“:** `get_assets_by_path` liefert nichts, `create_asset` meldet zugleich „already exists“, danach „Asset is not registered“. Der Zwischenspeicher des Asset-Verzeichnisses kennt Dateien nicht, die ein Skript oder Fab in der letzten Sitzung angelegt hat (beobachtet bei einem Projekt hinter einer Verzeichnisverbindung; 1.525 von 4.935 fehlten). Fix: beim Start `AssetRegistryHelpers.get_asset_registry().scan_paths_synchronous(['/Game'], True)`, dauert rund eine Sekunde.
- **Geänderte Python-Module wirken nicht:** Der Editor behält einmal importierte Module bis zum Neustart. Fix: `importlib.reload` oder Unreal neu starten.
- **Materialinstanzen per Python anlegen dauert 20 s je Stück** (bei offener großer Welt): Schon das Setzen des Elternmaterials, erst recht `MaterialEditingLibrary.update_material_instance`, meldet jedes Mal alle Komponenten der Karte neu an. 348 Instanzen hätten so fast zwei Stunden gedauert. Fix: vor großen Importen sichern und eine leere Karte öffnen (`EditorLoadingAndSavingUtils.new_blank_map(False)`), danach die Welt wieder laden; gemessen rund 1 s statt 20 s je Datei. `update_material_instance` nur bei statischen Schaltern aufrufen.
- **Import eigener Modelle dauert eine Minute je Modell:** Jede neue Materialinstanz mit eigenem Static Switch übersetzt rund 10 s. Fix: wenige Fassungen anlegen, Werte statt Schalter benutzen.

**Aus dem Quelltext 5.9.0, nicht nachgestellt**
- **Schwere Körper sind viel zu leicht** (Chaos): Unreal potenziert die Masse aus der Dichte mit 0,75 (`RaiseMassToPower`, `BodyUtils.cpp:56-70`); aus 60 kg werden 21,6 kg, aus einem Auto von 1 380 kg rund 226 kg. Fix: `RaiseMassToPower = 1.0` im Physikmaterial oder Masse direkt setzen.
- **Runde Körper rollen endlos:** Chaos hat keine Rollreibung. Fix: Winkeldämpfung bei Bodenkontakt hochsetzen, kantige Hüllen.
- **Physikkörper fallen durch die Welt,** wenn die Kollision nur als Kacheln um die Figur existiert. Fix: vorher zurückwandeln oder einfrieren.
- **Schatten veralten bei Displacement, das per Textur geändert wird** (Fußspuren auf Nanite-Landschaft): Virtuelle Schattenkarten verwerfen Seiten nur bei Bewegung oder WPO (`VirtualShadowMapPageCacheCommon.ush:12-22`).
- **Fußspur wird abgeschnitten:** Das Displacement ist auf den Bereich aus Magnitude und Center begrenzt. Fix: Bereich vergrößern.
- **Instanz-Indizes verrutschen** nach dem Entfernen einer Instanz. Fix: Kennungen (`AddInstanceById`).
- **Chaos Wheeled Vehicle:** Der begrenzte Schräglaufwinkel wird berechnet, aber nicht benutzt (`WheelSystem.cpp:157-159`); ohne eigene Kurve wächst die Querkraft linear bis zum Reibkreis.
- **Chaos-Fahrzeug fährt auf ausgeblendeter Landschaft:** Die Radstrahlen laufen auf `ECC_WorldDynamic`. Fix: auch diesen Kanal abschalten.
- **Staub oder Nebel fehlt nah oder fern:** `r.LocalFogVolume.GlobalStartDistance` steht auf 10 m, `VolumetricFogDistance` auf 60 m.
- **Rückspiegel ohne Licht, Nebel oder Glättung:** `bRenderInMainRenderer` schaltet Licht und Schatten ab; ohne `bAlwaysPersistRenderingState` fehlen Volumetric Fog und zeitliche Glättung in der Szenenaufnahme.
- Netz steht trotz Winddaten still: `is_enabled` der `DynamicWindSkeletalData` ist ab Werk falsch (`DynamicWindSkeletalData.h:674`).
- Muster im Wasser springt bei Windwechsel (`Zeit × Tempo`): feste Drift nehmen oder Weg aufsummieren.
- Displacement viel zu stark: Es wird mit der Landscape-Skalierung multipliziert (`NaniteVertexFactory.ush:374-378`). `r.Nanite.AllowTessellation` gibt es in 5.9 nicht.
- Rauschen im Displacement: `ddx/ddy` sind dort 0, `SampleGrad` liest Mip 0; `SampleLevel` mit fester Mip nehmen (`MaterialTemplate.ush:167-177`).
- Decals fehlen auf Single Layer Water (`BasePassPixelShader.usf:1141`); `SceneTextureLookup` im Custom-Knoten ist vorbelichtet (`MaterialTemplate.ush:3198`).
- Würfelaufnahme hat anderes Licht: Lumen ist dort aus (`SceneCaptureRendering.cpp:822`).
- Landscape liefert kein Physikmaterial ohne `LandscapePhysicalMaterialOutput`.
- Stumme Schleifen belegen trotzdem eine Stimme bei `PlayWhenSilent` (`SoundBase.h:63`); `VirtualizationMode.RESTART` nehmen.
- Doppelte Böen: DynamicWind hat eine eigene Böenhülle; ihm nur den langsamen Wind geben oder die eigenen Böen klein halten.
- Klänge fehlen still: Vorgabe 32 Stimmen, 64 bis 96 setzen (`AudioSettings.h:94`); m4a lässt sich nicht importieren (`SoundFactory.cpp:170`).
- `load_map` bricht mit „World Memory Leaks“ ab, wenn Python noch Weltobjekte hält (`EditorServer.cpp:1951, 2579`).
- Speichern während des Landscape-Nanite-Baus löst eine Prüfung aus (siehe Abschnitt 9).

## 11. Gelöschte Akteure kehren zurück, Gras verschwindet, Schließen wird abgelehnt (selbst erlebt, 5.9.0, 25.12.2026 20:17)

**Gelöschte Akteure sind nach dem Neustart wieder da (World Partition, One File Per Actor).**
Symptom: Nach mehreren Bauläufen per Python stehen Dinge doppelt oder dreifach an derselben Stelle (Topf mit drei Griffen, zwei Reisetaschen), aber erst nach dem nächsten Start. Ursache: `EditorActorSubsystem.destroy_actor` entfernt den Akteur nur aus dem Speicher; `save_dirty_packages` löscht seine Datei unter `Content/__ExternalActors__/…` nicht. Fix: Vor dem Entfernen `actor.get_package().get_name()` merken und die `.uasset` mitlöschen. Solange die Karte offen ist, kann Unreal die Datei festhalten (`PermissionError: [WinError 32]`): dann in eine Liste schreiben und nach dem Schließen des Editors löschen. Nur Dateien unterhalb von `__ExternalActors__` anfassen. Aufräumen im Bestand: Akteure nach Bezeichnung, Netz und Ort gruppieren, alles bis auf die neueste Fassung entfernen (hier 263 alte Fassungen).

**Landscape-Gras verschwindet vollständig, sobald man die Dichte erhöht.**
Symptom: Nach einer kleinen Erhöhung wächst gar kein Gras mehr, keine Fehlermeldung. Ursache: Obergrenze `foliage.MaxTrianglesToRender` (Vorgabe 100.000.000), gerechnet mit den vollen Dreiecken der Nanite-Netze. Fix: `foliage.MaxTrianglesToRender=2000000000` unter `[SystemSettings]`; bei Nanite zählt die wirkliche Bildlast, nicht diese Zahl.

**Editor lässt sich per Befehl nicht schließen.**
Symptom: `quit_editor()` bzw. WM_CLOSE wird angenommen, der Editor bleibt offen und eine wartende Kette hängt. Ursache: Während Shader übersetzt oder Netze gebaut werden, lehnt der Editor das Schließen ab. Fix: Befehl alle paar Sekunden wiederholen, bis der Prozess weg ist; nie den Prozess abschießen, solange gespeichert wird.

**Python-Module bleiben im Editor im Speicher.**
Symptom: Ein geändertes Hilfsmodul wirkt nicht, das Bauskript rechnet mit alten Werten. Fix: `importlib.reload(modul)` am Skriptanfang.

**Bauskripte in voller Welt sind 20-mal langsamer.**
Symptom: `update_material_instance` oder ein Boden-Material-Tausch dauert Minuten. Ursache: Alle Komponenten der geladenen Karte werden neu angemeldet. Fix: Importe und Materialinstanzen in einer leeren Karte ausführen, danach die Welt laden.

## 12. Teile der Welt fehlen nach dem Start, Nanite lässt Bäume weg, Autoglas (5.9.0, 25.12.2026 20:40)

**Nach dem Neustart fehlen ganze Weltteile, obwohl ihre Dateien auf der Platte liegen (selbst erlebt).**
Symptom: Nach Bauläufen mit vielen neuen Akteuren (One File Per Actor) lädt Unreal die Karte unvollständig: hier 57 Waldabschnitte und 150.000 Bäume, dazu alte Fassungen gelöschter Dinge. Im Protokoll nur harmlose Zeilen `LogLinker: Error opening file` für längst gelöschte Dateien. Ursache: Der Editor vertraut seinem gespeicherten Dateiverzeichnis (`Intermediate/CachedAssetRegistryDiscovery.bin`) statt neu nachzusehen; das Projekt lag hinter einer Verzeichnisverbindung auf ein anderes Laufwerk. Fix: mit `-NoAssetRegistryCache` starten (Editor und `-game`). Danach Plan gegen Welt zählen (Abschnittsnamen und Instanzzahl), nicht dem Augenschein trauen.

**Ferne Bäume verschwinden und tauchen wieder auf.**
Symptom: `Nanite visible assembly part buffer overflow detected. New high-water mark is 344130 / 262144`. Ursache: Nanite-Bäume aus Baugruppen (Megaplants) füllen den Zwischenspeicher sichtbarer Teile. Fix: `r.Nanite.MaxVisibleAssemblyParts=2097152` (rund 100 MB) unter `[SystemSettings]`.

**Rote Schrift „RAY TRACING GEOMETRY - ALWAYS RESIDENT MEMORY EXCEEDS“ im Spielbild.**
Fix: `r.RayTracing.ResidentGeometryMemoryPoolSizeInMB` anheben; im Spiel `GAreScreenMessagesEnabled = false`.

**Aus Recherche, nicht selbst bestätigt:** Flitter im Lack macht Spiegelungen grieselig, solange `r.ClearCoatNormal` aus ist (`DeferredShadingRenderer.cpp:244`). Autoscheiben spiegeln matt, weil Front-Layer-Spiegelungen ab Werk aus sind (`FrontLayerTranslucency.cpp:34`). Nanite-Verschiebung auf Landschaft mit ungleicher Z-Skalierung streift an Hängen (UE-367789). Dunkle Linien auf der Landschaft in 5.9 (UE-423064), keine Abhilfe bekannt. CommonUI wechselt in 5.6 bis 5.8 beim Menüöffnen per Gamepad auf Maus.

## 13. Zitternde Fahnen, Boden sticht durch Dinge, Spiegel, Bau (selbst erlebt, 5.9.0, 25.12.2026 22:12)

- **Fahne, Plane oder Pflanze zittert, und zwar immer schneller, je länger Unreal läuft.** Ursache: Im Material steht `sin(Time * f(Wind))`. Schwankt der Wind, ändert sich die Phase um `Time * df`, bei großer Laufzeit also riesig. Lösung: feste Takte, nur die Amplituden hängen vom Wind ab (mehrere Wellen überblenden), oder die Phase im Programm aufsummieren und als Parameter übergeben. Nie Zeit mal veränderlichen Wert.
- **Nadelboden und Moos stechen durch Pfanne, Teller, Zeltboden („Löcher im Metall“).** Ursache: verschobene Nanite-Landschaft (Displacement) ragt über die berechnete Auflage, die Kollision ist geglättet. Lösung in drei Teilen: Relief unter den Standplätzen glätten (feine Unebenheit auf ein Achtel), flache Dinge auf das 98-%-Quantil der dicht abgetasteten Oberfläche setzen, im Spiel den Boden unter liegenden Dingen über die Spurtextur 2 cm eindrücken und beim Aufheben zurückfedern lassen.
- **Importierte Netze grau, obwohl die Materialien da sind.** Der Steckplatz im Netz war leer (Neuimport nach dem Materiallauf). Lösung: Prüfskript über alle Netze, das leere oder `WorldGridMaterial`-Plätze nach Slotnamen neu verbindet; nach jedem Import laufen lassen.
- **Ein Setzskript räumt mehr als seinen Ordner.** Teilstrecken eines Bauablaufs einzeln zu starten kann alle späteren Schritte löschen (hier Totholz, Streu, Schilf). Prüfskripte müssen warnen, wenn sie zu wenige Teile finden, „0 Fehler bei 0 Teilen“ ist kein Erfolg.
- **Spiegelbild über SceneCapture ist flau und endet bei rund 44.** `SCS_FinalColorHDR` läuft durch die Farbtafel des Tonemappers. Für Spiegel `SCS_SceneColorHDR` (ohne Nachbearbeitung) nehmen und im Material selbst belichten.
- **Unity-Build verschmilzt gleichnamige Hilfsfunktionen** (`Pi`, `Klemme`, `Grad` in namenlosen Namensräumen mehrerer .cpp) zu Fehlern. Lösung: `bUseUnity = false` in der Build.cs oder eindeutige Namen.
- **Helle Streifen auf fernem Gelände.** Nicht geladene World-Partition-Kacheln zeigen nur das grobe HLOD-Gelände. Bei Welten, die in den Speicher passen: `is_spatially_loaded = False` für alle Akteure.
- **Nanite-Netze mit weichen großen Flächen zeigen Facetten:** Normalen werden mit 8 Bit gespeichert, im Netz die Normalengenauigkeit erhöhen.
- **Bildschirmaufnahme über den Editor-Viewport verschiebt die Kamera des Menschen am Rechner.** Für Prüfbilder die Aufnahme mit eigener Transformation (`captureTransform`) nutzen.

- **Volumenwolken sehen aus wie Klötze oder flache Fladen.** Sichtschritt 156 m und erster Schattenschritt 150 m bei Vorgabewerten (aus dem 5.9-Quelltext gerechnet), dazu Masken, die senkrecht hochgezogen werden. Lösung und Zahlen: best-practices/gaming/unreal-wolken.md.
- **Wolken nach dem Kartenneuladen zu senkrechten Vorhängen verschmiert.** Die Wetterwerte (Parametersammlung, Schichthöhe) waren nach dem Laden nicht gesetzt. Nach jedem Laden das Wetter neu anwenden.

- **Boden blitzt für ein einzelnes Bild im grauen Karomuster (unter Wasser schwarz), ganze Kacheln.** Ursache: `r.Nanite.MaxVisibleClusters` (16 Mio.) und `r.Nanite.MaxVisiblePatches` (8 Mio.) zusammen zu hoch gesetzt; bei verformtem Nanite-Gelände werden Bildpunkte dem falschen Material zugeordnet. Mit 4 Mio. Clustern und 2 bis 4 Mio. Flicken 0 Ausfälle in 234 Bildern. Obergrenzen nie auf Verdacht erhöhen, nur bei Überlaufmeldung im Protokoll und einzeln.
- **Einzelne Zweigschatten fehlen für ein Bild (bewegter Nanite-Wald, VSM).** Verdacht aus dem 5.9-Quelltext: `r.Shadow.Virtual.UseReceiverMaskDirectional` (ab Werk an) zeichnet nur Teilfelder. 0 setzen, dazu `r.Shadow.Virtual.Clipmap.ZRangeScale 100`; Aussetzer wurden seltener, nicht null.
- **DynamicWind (5.9): gerichtete Kräfte haben keinen Abfall mit der Entfernung,** `FalloffPower` wirkt bei „Directional“ nicht. Ersatz: „Cone“ mit Kegelspitze gegen den Wind.
- **Jeder Materialbau dauert Minuten, obwohl nur eine Eigenschaft gesetzt wird.** Unreal übersetzt nach jeder Einstellung neu und meldet unterwegs harmlose Fehler („No inputs to Single Layer Water“, „Volume materials must use an Additive blend mode“). Eigenschaften vor den Verbindungen setzen, Shading-Modell und Blend-Modus zuletzt.
- **Fernes Wasser flackert, nahes ist ruhig.** Ursachen, meist zusammen: Wellenrichtung wird laufend minimal nachgedreht (Phase = Richtung mal Ort), große Wellen sind bei flachem Blick zu schwach gefiltert, `Has Pixel Animation` schaltet den TSR-Flimmerschutz ab.
- **Wolkendecke oder Fahne zuckt hin und her.** `Wind * Zeit` im Material, während sich der Wind ändert. Zurückgelegten Weg aufsummieren.
- **Frisch gesetzte Akteure verschwinden nach dem Speichern** (World Partition ohne geladene Region) und entstehen beim nächsten Lauf doppelt. Nach dem Speichern per `get_actor_descs` und `load_actors` nachladen, Doppelte suchen.
- **Prüfbilder aus dem Editor bleiben leer, wenn das Fenster in der Taskleiste liegt.** Mit `SW_SHOWNOACTIVATE` im Hintergrund öffnen.
- **`PI` als Variablenname in C++ bricht den Unreal-Bau** (Makro), im reinen Testkern fällt es nicht auf.
- **Alle Schatten springen im festen Takt (etwa jede Sekunde), ferne Uferflecken wechseln zwischen dunkel und hell.** Ursache: Ein Tageszeit-Skript dreht das Sonnenlicht laufend um Tausendstel Grad; jede Drehung verwirft den gesamten VSM-Speicher, und beim Neuzeichnen fehlen einzelne Werfer zufällig. Sonne nur in Schritten drehen (hier 0,25 Grad) und nie „zur Sicherheit“ neu stellen: 13 Sprungbilder in 9 s wurden 0 in 204 Bildern. Erkennen: Helligkeit eines fernen Schattenflecks je Bild auftragen; zwei feste Werte im gleichmäßigen Takt heißen Neuzeichnen, nicht Rauschen. `ZRangeScale`, `UseHZB` und `DynamicRes` änderten nichts.
- **Schatten springen zwischen zwei Lagen.** `shadow_cache_invalidation_behavior = RIGID` bei Bäumen, die sich im Wind bewegen, oder eine zu nahe Animationsgrenze (`animation_min_screen_size`, Vorgabe 0,1). `AUTO` und 0,03 bis 0,04 setzen.
- **Volumenwolken fressen die halbe Bildzeit.** `ViewSampleCountScale 8` kostete 30 von 57 ms in 4K. Erst mit `ProfileGPU` messen, dann an Schatten drehen.
- **Flachwasser blitzt dunkel.** Wellenhöhe muss mit der Wassertiefe abnehmen (Tiefenkarte in der Seemaske), sonst fällt der Grund in jedem Wellental trocken.
- **Sprachsteuerung führt Klagen als Befehl aus** („jetzt fehlen alle Bäume“ stellte den Regler Bäume auf 0). Nur kurze Befehlssätze direkt ausführen.

## 14. Nachtbau: Aufnahmen, Sammlungen, Importe (selbst erlebt, 5.9.0, 26.12.2026)

- **„CollectionParameter has invalid Collection!“ beim Übersetzen:** `load_asset` mit falschem Pfad liefert still `None`, der Knoten wird trotzdem angelegt. Fix: nach jedem `load_asset` für Parametersammlungen auf `None` prüfen und abbrechen.
- **Häuser in der Aufnahme kaputt (Ziegel fehlen, schwarze Streifen), im Editor aber heil:** Aufnahme mit eigener Kamera (`captureTransform`) ohne Wartezeit, Nanite hat die feinen Cluster noch nicht geladen. Fix: echte Ansichtskamera setzen, 2 bis 5 s warten, dann aufnehmen.
- **Importe von FBX dauern bei großen Netzen Minuten („Warten auf statische meshs 0/1“):** kein Hänger, Unreal rechnet Abstandsfelder und Nanite. Zwei Python-Skripte mit `await` laufen dabei abwechselnd weiter; ein vergessener Schritt lässt sich so dazwischenschieben.
- **Eigene Vermerke nie als zusätzliches Feld in eine `.npz` legen,** die ein anderes Skript spaltenweise filtert (`Q[k][wahl]`): abweichende Länge bricht den Lauf ab. Vermerke gehören in eine eigene Datei.

- **Unreal steht minutenlang, obwohl viel Speicher frei ist (89 GB → 1 GB im Arbeitsspeicher, 1 GB/s Auslagerung):** Aus einer Hintergrundaufgabe von Claude Code gestartete Programme erben den niedrigen Speichervorrang (2 statt 5). Wird der Speicher einmal knapp, lagert Windows zuerst Unreal komplett aus und holt es nur tröpfelnd zurück. Prüfen mit `GetProcessInformation(…, ProcessMemoryPriority)`; Fix direkt nach dem Start: `SetProcessInformation` mit Wert 5 und EcoQoS (`ProcessPowerThrottling`) aus. Danach lief derselbe Schritt in Sekunden weiter.
- **Zweites Bauskript füllt weggelassene Bäume wieder auf:** Zwei Skripte, die dieselben Instanzen setzen (hier Wald und Straßen-Freihaltung), brauchen eine gemeinsame Weglass-Liste. Sonst stehen nach dem zweiten Lauf Tausende Bäume wieder in Felsen, Gärten und Sichtachsen.

- **Pillow verkleinert RGBA-Karten mit vormultipliziertem Alpha:** Wo der vierte Kanal 0 ist, werden auch R, G und B gelöscht. In einer Bodenmaske (R Nadeln, A Wiese) fehlten so im ganzen Wald außerhalb des Startgebiets die Nadelflächen samt Zapfen und Zweigen. Fix: Kanäle einzeln verkleinern (`Image.split`, `merge`).
- **Zeichenwerte in Karten schützen:** Bedeutet ein Grauwert etwas Besonderes (hier 254 = „ganz frei“), darf er beim Weichzeichnen oder Vergrößern nie zufällig entstehen, sonst schaltet er Folgeschritte um. Nach jedem Skalieren prüfen und verschieben.
- **`'StaticMesh' object has no attribute 'get_num_uv_channels'`:** In 5.9 liegt der Aufruf im `StaticMeshEditorSubsystem` (`get_num_uv_channels(netz, lod)`).
- **Hilfsmodule mit numpy scheitern im Python von Unreal,** wenn nur das Bauskript den Paketordner einträgt. Den Pfad im Modul selbst nachziehen (`except ModuleNotFoundError`).
- **Unreal öffnet beim Start die zuletzt eingestellte Karte.** Wer eine leere Karte braucht, muss nach dem Start ausdrücklich wechseln und die offene Karte vor jedem schweren Skript abfragen.

## 15. Erster Spielstart, Gras, Lack, Bauzeiten (selbst erlebt, 5.9.0, 26.12.2026, 05:30 bis 06:00)

- **Eingänge eines Custom-Knotens, die sich nur in Groß/Klein unterscheiden (`C` und `c`), sind für Unreal derselbe Name.** Symptom: „Custom missing input 5 (c)“, das Material fällt auf das graue Karomuster zurück, im Bild sind alle Autos grau. Abhilfe: Namen, die sich auch kleingeschrieben unterscheiden. Beim Bauen gibt es keinen Fehler, deshalb danach `get_statistics` abfragen: Das übersetzt wirklich und wirft bei Fehlern.
- **Versionsmarke per Suchmuster erhöht, falsche getroffen:** `FASSUNG='(\d+)'` passt auch auf `NETZFASSUNG='4'`. Das Material galt weiter als aktuell und wurde nie neu gebaut. Abhilfe: Wortgrenze davor und die Änderung ausgeben lassen.
- **Gras „fehlt überall“ ist oft nur nicht fertig.** Der Aufbau läuft in Hintergrundaufgaben, rund 1 s Rechenzeit je Feld. Bei 1.000 Feldern vergeht über eine Minute, und Bilder nach 4 s zeigen kahlen Boden. `grass.MaxAsyncTasks` und `grass.MaxCreatePerFrame` änderten daran nichts (Rechenzeit ist die Grenze). `get_instance_count()` liefert bei Gras immer 0; stattdessen die Ausdehnung prüfen: `SystemLibrary.get_component_bounds(c)[2] > 1`.
- **Graskarten verwerfen ohne den Boden neu zu übersetzen:** `grass.GrassMap.EvictAll 1`, 4 s warten, `0`, `grass.FlushCache`. Vorher alle Texturen des Bodens voll laden.
- **Absturz beim ersten Spielstart (Zugriff auf Adresse 0xffffffffffffffff):** Personen aus Ort B schlugen ihre Hausnummer in der Hausliste von Ort A nach. Die Prüfung außerhalb der Engine lief trotzdem 80 von 83 gut durch, weil der Zugriff dort zufällig lesbar war. Abhilfe: Listennummern immer zusammen mit dem Ort auflösen und Rechenkerne zusätzlich mit `/fsanitize=address` prüfen.
- **Bildrate im Editor-Spiel (PIE) täuscht:** Hauptfaden 31 ms, davon 11 ms Editor-Oberfläche und 4 ms Landschaftswerkzeuge, Grafik nur 22 ms. Für Aussagen zur Bildrate das Spiel mit `-game` ohne Editor messen, am besten mit einer eingebauten Messfahrt, die sich selbst beendet.
- **`ProfileGPU` öffnet im Editor ein eigenes Fenster**, das danach selbst rund 1 ms kostet. Vor weiteren Messungen schließen.
- **`Build.bat` lässt je Anmeldung nur einen Bau zugleich zu** (Sperrdatei im Temp-Ordner), auch bei verschiedenen Projekten. Eigener `TMP`/`TEMP`-Ordner und `-NoMutex` statt `-WaitMutex`: 23 s statt über 4 Minuten Warten. Nur für verschiedene Projektordner, nie zweimal dasselbe Projekt.
- **Feldsteine sahen hohl aus:** Alle Flächen der gerechneten Mauern zeigten nach innen. Prüfung: Rauminhalt je geschlossenem Körper über Vorzeichen (negativ = gestülpt), danach `bmesh.ops.reverse_faces`. Vor jedem Export laufen lassen.
- **`SubsystemBlueprintLibrary` gibt es in Python nicht mehr.** Welt-Subsysteme findet man mit `[q for q in unreal.ObjectIterator(unreal.MeinSubsystem) if q.get_world() == welt][0]`.
- **Speicher:** Beim Speichern packt Unreal die Rohnetze der Landschaft aus und behält sie (gemessen 19 GB in 5 s). Höhen nur einspielen, wenn sich die Karte geändert hat; nach echten Geländeänderungen einmal neu starten.
- **Wolken:** Ein Mond als zweites Himmelslicht rechnet auch am Tag einen vollen zweiten Schattenweg durch die Wolken, fast die Hälfte der Wolkenzeit ohne Wirkung aufs Bild. Am Tag für die Wolken abschalten.

- **Skripte, die Material und Akteure mischen, trennen.** Unterwasser- und Gischtmaterial brauchten in der leeren Karte je 7 s, in der großen (rund 1 Mio. Bäume) nach über 5 min noch kein Ergebnis, weil jede Eigenschaft am Material alle Bauteile neu anmeldet. Bestehende Akteure zeigen auf dieselben Dateien, sie müssen gar nicht neu gesetzt werden.
- **Ein zweites Unreal auf demselben Inhaltsordner (auch über eine Verknüpfung) sperrt Dateien.** Der Editor meldet beim Speichern „MoveFile was unable to move … Error Code 32“, versucht es hundertfach erneut und lässt die Änderung am Ende weg. Für Testläufe Karte, `__ExternalActors__` und `__ExternalObjects__` echt kopieren. Nach dem Sichern im Protokoll nach „Error saving“ suchen, der Rückgabewert allein sagt nichts.
- **Unreal und das Spiel mit `-game` hängen beim Start, solange irgendwo ein Bau läuft:** Sie rufen selbst `Build.bat -Mode=ValidatePlatforms` auf und warten auf dieselbe Sperrdatei. Mit eigenem `TMP`/`TEMP` für den Start entfällt das (Start samt Karte 80 s statt über 4 min).
- **Unsichtbarer Spiellauf (`-game -nullrhi`) braucht viel Speicher:** 50 GB, davon 11 GB allein für 282.567 Grasbauteile. Für Tests Gras und Landschafts-Nanite abschalten.

## 16. Echtes Spiel, zweites Unreal, FBX und Schatten (selbst erlebt, 5.9.0, 26.12.2026, 06:45 bis 07:40)

- **Das Spiel lief auf einem 4K-Bildschirm nur in 1920x1080.** Ohne `[/Script/Engine.UserInterfaceSettings] bAllowHighDPIInGameMode=True` meldet Windows bei 200 % Vergrößerung die halbe Auflösung und zieht das Bild hoch; `-ResX/-ResY` ändern daran nichts. Zusätzlich gespeicherte Auflösung beim Start auf `GetDesktopResolution()` setzen. Prüfen: Größe eines `FScreenshotRequest`-Bilds.
- **Virtuelle Schatten sind der größte Posten im Wald:** 14,7 von 32 ms bei `r.Shadow.Virtual.ResolutionLodBiasDirectional=-1.5`. Mit -0,5 sind es 6,7 ms, im Bildvergleich ohne sichtbaren Unterschied. 5 ms davon kostete die Bodenverschiebung im Schatten (SW Rasterize Patches); eine gröbere `r.Nanite.DicingRate` (4 bis 6 statt 2) drückt sie auf 1,3 bis 1,9 ms.
- **Vergleichsreihen im selben Lauf driften:** Das Gras baut sich noch auf, die Bildzeit stieg bei gleichen Einstellungen von 25,0 auf 30,5 ms. Immer am Ende die Ausgangseinstellung wiederholen und nur mit den Nachbarwerten vergleichen.
- **Zweites Unreal belegt den MCP-Port 8000.** Das Plugin ModelContextProtocol startet auch mit `-game`; danach gehen Editorbefehle an den falschen Prozess („Toolset … not found“). In Testkopien das Plugin abschalten oder `-ModelContextProtocolPort=` setzen.
- **`StaticMeshDescription` in Python hat nur einen UV-Kanal.** `set_vertex_instance_uv(…, uv_index=1)` beendet den Editor hart („Array index out of bounds: 1 into an array of size 1“). Mehrere UV-Lagen über FBX einlesen; dabei y spiegeln und v als 1-v schreiben. **Besserer Weg (27.12.2026, bewährt):** GeometryScript. `GeometryScriptSimpleMeshBuffers` mit `vertices`, `triangles`, `uv0` bis `uv7` in einem Zug füllen, `GeometryScript_MeshEdits.append_buffers_to_mesh(DynamicMesh, buffers)`, dann `GeometryScript_AssetUtils.copy_mesh_to_static_mesh(dyn, asset, GeometryScriptCopyMeshToAssetOptions, GeometryScriptMeshWriteLOD())`. Drei Kanäle geprüft, und statt Minuten je Netz nur Sekunden, weil nicht jeder Punkt ein eigener Aufruf ist.
- **`combine_static_meshes` ist in 5.9 veraltet und wirft in Skripten einen Fehler:** `combine_static_meshes_behavior = InterchangeCombineStaticMeshesBehavior.DO_NOT_COMBINE`. Damit lassen sich 307 Netze aus einer FBX in einem Zug einlesen (rund 60 s).
- **Selbst geschriebene FBX-Dateien liest Blender, das FBX SDK von Unreal aber nicht** („Importtyp nicht erkannt. Kein Mesh oder kein Animationstrack gefunden“). Blender als Prüfung genügt nicht; mit Blenders eigenem Exporter ausgeben.
- **Nach jeder Geländeänderung rechnet der nächste Start alle 35 Geländestücke neu** (3 bis 4 min, einmal für den Editor, einmal für `-game`). Vor einer Vorführung das Spiel deshalb einmal vorstarten.
- **Verwaiste `python -`-Läufe:** Bricht ein Zeitlimit die Shell ab, läuft das Skript weiter und belegt stundenlang einen Kern. Gelegentlich die Prozesse nach verbrauchter Prozessorzeit ansehen.

## 17. Zweiter Zwischenspeicher-Dienst, Landschaftsmitte, Raytracing-Material, Stoffplätze (selbst erlebt, 5.9.0, 26.12.2026, 08:00 bis 08:56)

1. **Symptom:** Im laufenden Spiel fehlt plötzlich das Gelände, Protokoll voller `Nanite DDC request failed … Giving up and marking resource invalid`. **Ursache:** Ein zweiter Unreal-Prozess (auch `-run=pythonscript`, auch in einer Projektkopie) startete ohne `UE-ZenDataPath` und `UE-LocalDataCachePath`. Er hält den laufenden `zenserver` auf Port 8558 für falsch eingestellt, beendet ihn und startet einen eigenen mit leerem Standardordner. **Fix:** Beide Umgebungsvariablen in JEDEM Startskript setzen, auch in denen der Helfer; danach steht im Protokoll „Found existing instance … matching our settings“. Zum Reparieren alle Unreal-Prozesse und den falschen `zenserver` beenden, dann neu starten. Welcher Dienst läuft, zeigt `--data-dir` in seiner Befehlszeile.
2. **Symptom:** Eigene Landschaft liegt um die halbe Kantenlänge daneben (hier 504 m): Hügel in Straßen, Wasserlöcher neben Häusern. **Ursache:** `LandscapeEditorSubsystem.create_landscape` nimmt als Ort die MITTE, nicht die Ecke. `get_actor_location()` der fertigen Landschaft nennt dagegen die Ecke. **Fix:** Mitte übergeben, danach per Strahlen ein Raster messen und gegen die Höhendatei halten (Soll 0 cm). `get_actor_bounds` liefert bei geteilten Karten 0 und taugt nicht als Prüfung.
3. **Symptom:** Nach `load_level` einer geteilten Karte (World Partition) treffen Strahlen nichts, nur wenige Akteure sind da. **Ursache:** Die Kartenteile sind nicht geladen. **Fix:** `WorldPartitionBlueprintLibrary.get_actor_descs()` und `load_actors(guids)`.
4. **Symptom:** Material wird durch graues Karo ersetzt, Protokoll: `Opcode Sample not valid in shader model lib_6_6(closesthit)`. **Ursache:** Custom-Knoten mit `Tex.Sample(TexSampler, uv)`; im Raytracing-Durchgang gibt es keine Bildableitungen. **Fix:** `Texture2DSample(Tex, TexSampler, uv)` benutzen, das wählt je Durchgang die richtige Funktion.
5. **Symptom:** Figuren tragen nur im Spiel graues Karo, im Editor-Skript sah alles gut aus. **Ursache:** Stoffplätze eines SkeletalMesh nach dem Einlesen leer; geänderte Einträge aus `get_editor_property('materials')` sind Kopien. **Fix:** Liste aus neuen `unreal.SkeletalMaterial()` aufbauen, setzen, speichern und zurücklesen. In der Prüfung alle Netze zählen, nicht eines ansehen.
6. **Symptom:** FBX aus Blender 5.x wird abgelehnt oder unvollständig gelesen. **Ursache:** Wahrheitswerte stehen als Typ `B`, das Unreal-SDK erwartet `C`. **Fix:** Im Schreiber den Typ ersetzen.
7. **Symptom:** `LoadPackage can't find package C:/Program Files/Git/Game/…`, das Spiel steht schwarz in `Untitled`. **Ursache:** Git Bash verwandelt `/Game/…` in einen Windows-Pfad. **Fix:** Im aufrufenden Programm den Teil ab `/Game` herausschneiden oder `MSYS_NO_PATHCONV=1` setzen.
8. **Symptom:** Kopf der Spielfigur fehlt im Startbild. **Ursache:** Für die Ich-Sicht ausgeblendete Knochen bleiben auch bei fremder Kamera weg. **Fix:** Nur ausblenden, wenn das Blickziel des Spielers die eigene Figur ist.
10. **Symptom:** Flacher Wassergrund sieht aus wie Achat oder Marmor. **Ursache:** Refraction als Festwert bei „Pixel Normal Offset“ (`DistortionCommon.ush`: Versatz = Neigung x 0,333 im Bild, unabhängig von Tiefe und Entfernung; `SingleLayerWaterShading.ush` blendet nur unter 30 cm Weglänge aus). **Fix:** Formel nach Tiefe, siehe `best-practices/gaming/naturwelt-bauen-regelwerk.md`, Abschnitt 5.
11. **Symptom:** Bash-Kette bricht mit `syntax error near unexpected token` ab, obwohl die Datei fehlerfrei ist. **Ursache:** Das Skript wurde geändert, während es lief; Bash liest es stückweise nach. **Fix:** Laufende Skripte nie überschreiben, Änderungen in eine neue Datei schreiben und umbenennen.
12. **Symptom:** SkeletalMesh-Import mit `replace_existing=True` meldet Erfolg, aber Formtasten (Morph Targets) fehlen und Stoffplätze bleiben leer. **Ursache:** Ist das Netz schon da, läuft ein „atomic reimport“ mit den alten Einlese-Werten; die neuen Optionen werden still ignoriert. In einem leeren Probeprojekt tritt der Fehler nicht auf. **Fix:** Vorgänger mit `EditorAssetLibrary.delete_asset` entfernen, dann einlesen; danach Zahl der Formtasten und alle Stoffplätze zurücklesen.
13. **Symptom:** Beim Spielstart „precision loss while converting matrix“ und „non-invertible matrix“ in `DistanceFieldObjectManagement.cpp`, bis 8 s Verzögerung. **Ursache:** Eine einzige Instanz mit ungültiger Lage (NaN, hier aus einer Normale NaN in den Platzierungsdaten). Größen unter 0,0001 überspringt Unreal, NaN rutscht durch. **Fix:** Alle Instanzen der Karte auf `isfinite` prüfen und die Fundstelle löschen, im Setzskript Normalen absichern.
14. **Symptom:** Auf Nanite umgestellte Quixel-Pflanzen fallen im Spiel auf gewöhnliche Netze oder graues Karo zurück. **Ursache:** Grundstoffe `M_MS_Foliage` und `M_MS_Billboard` haben `used_with_nanite` nicht gesetzt; der Editor setzt es still selbst, `-game` nicht. **Fix:** Haken setzen, neu übersetzen, speichern.
15. **Symptom:** Speichern scheitert mit Fehlercode 32 („MoveFile was unable to move“). **Ursache:** Ein zweites Unreal (Probelauf) benutzt über eine Ordnerverknüpfung dieselben Dateien. **Fix:** Probeläufe nur mit vollständiger eigener Kopie des Inhalts.
16. **Symptom:** Nach dem Start im Modus `-game` bleibt der Bildschirm bis zu einer Minute schwarz, Nutzer klicken doppelt. **Fix:** Eigenes Startfenster (WPF), das `Saved/Logs/<Projekt>.log` mitliest (Freigabe ReadWrite,Delete) und erst beim eigenen „geladen“-Eintrag schließt; die Zeile „Log file open“ gegen den Startzeitpunkt prüfen, sonst zählt das alte Protokoll.
17. **Symptom:** Netz wird ohne Fehlermeldung im Skript eingelesen, ist aber leer; im Protokoll „Bad MeshDescription“ und „Polygonkanten, denen keine Dreiecke zugeordnet sind“. **Ursache:** Entartete Kanten in der FBX-Datei, Interchange bricht für dieses Netz ab und legt eine leere Hülle an. **Fix:** In Blender triangulieren, `dissolve_degenerate` und doppelte Flächen entfernen, neu ausgeben. Nach jedem Import Dreieckszahl aller Netze gegen 0 prüfen; schnelle Vorprüfung: Verhältnis uasset zu fbx unter 2 % ist verdächtig.
18. **Symptom:** Bodenstoff bekommt eine Grasausgabe, in der Karte wächst nichts („0 von 0“ Büscheln). **Ursache:** Jedes Landschaftsteil speichert seine Grasarten selbst (`ULandscapeComponent::UpdateGrassTypes`), aktualisiert werden sie nur beim Zuweisen des Stoffs, nicht wenn der Stoff in einer anderen Karte geändert wird. **Fix:** In der betroffenen Karte `landscape_material` auf None und wieder auf den Stoff setzen (Landschaft und alle Proxies), `grass.FlushCache`, speichern.
19. **Symptom:** Absturz „No object initializer found during construction“. **Ursache:** `CreateDefaultSubobject` außerhalb des Konstruktors (Hilfsfunktion, die auch zur Laufzeit benutzt wird). **Fix:** Zur Laufzeit `NewObject`, `SetupAttachment`, `RegisterComponent`.
9. **Tempo:** Neben rechnenden Helfern läuft der Editor mit Prozessorvorrang „Hoch“ rund dreimal so schnell. Für Importe direkt in `/Engine/Maps/Entry` starten (40 s statt mehrerer Minuten).

## 18. Bildgrenze im Stoff, Verzeichnis, Fernsteuerung, Speicher (selbst erlebt, 5.9.0, 26.12.2026, 14:47)

- **„Shader is using too many SRVs: 65 (only 64 supported)“:** Ein Landschaftsstoff darf höchstens 64 Bilder je Shader binden, geteilte Sampler ändern daran nichts. Der Stoff fällt still auf den Ersatzstoff zurück, das Bauskript meldet trotzdem Erfolg. *Fix:* Karten mit gleichem Raster in die freien Kanäle eines gemeinsamen Bildes legen (hier Bewuchsdichte R, G und Waldwasser B). Nach jedem Bau das Protokoll nach „too many“ und „Failed to compile Material“ durchsuchen.
- **`load_asset` findet Fab-Inhalte nach frischem Start nicht** (mit `-NoAssetRegistryCache`): Das Verzeichnis wird noch gelesen. *Fix:* zuerst `get_asset_registry().wait_for_completion()` und `scan_paths_synchronous(['/Game'], True)`.
- **`CollectionParameter has invalid parameter`:** Der Name muss buchstabengenau in der Sammlung stehen („Pfuetzen“, nicht „Pfuetze“). Der ganze Stoff schlägt fehl, nicht nur der eine Wert.
- **`AutomationLibrary.take_high_res_screenshot` blockierte den Editor rund 2,5 Minuten**, wenn es über die Fernsteuerung kam. *Fix:* Konsolenbefehl `HighResShot 1920x1080` und auf die Datei warten.
- **`import` in einem Block oder einer Funktion lehnt die Fernsteuerung ab** („imports must be at the top level“). Alle Importe an den Skriptanfang; `scipy` gibt es in Unreals Python nicht.
- **Instanzen von Landschaftsgras lassen sich in Python nicht zählen:** `get_instance_count()` meldet am `GrassInstancedStaticMeshComponent` immer 0, obwohl Gras zu sehen ist. Nur die Zahl der Bauteile und deren Größe sind brauchbar.
- **Skript hält das laufende Spiel für den Editor:** Beide heißen `UnrealEditor.exe`. Vor dem Beenden die Befehlszeile auf `-game` prüfen, sonst schließt der Neustart das Spiel des Nutzers.
- **Ein Rechenlauf belegte 130 GB, vier andere starben an Speichermangel.** *Fix:* jeden Lauf in ein Windows-Job-Objekt mit fester Speichergrenze legen und eine Warteschlange davor.
- **`bash` aus einem Python-Prozess startet unter Windows WSL statt Git Bash.** Immer den vollen Pfad `C:/Program Files/Git/bin/bash.exe` angeben.
- **`os.replace` scheitert an der eigenen, noch offenen `np.load`-Datei** (Zugriff verweigert): vorher mit `with np.load(...)` schließen.

## 19. Erster Spieltest mit Zuruf: DLSS, Wolken, Spiegelkästen, Wetter (selbst erlebt, 5.9.0, 26.12.2026, 18:54 bis 20:15)

| Symptom | Ursache | Abhilfe |
|---|---|---|
| Nach einem Geländeeinbau liegen Seegrundsteine auf Straßen und Wiesen, Gras fehlt; im Editor sieht nach dem Neurechnen alles richtig aus, im Spiel bleibt es falsch | Das Spiel liest die GESPEICHERTEN Graskarten der Landschaft. `grass.GrassMap.EvictAll` und `grass.FlushCache` rechnen sie nur im Arbeitsspeicher des Editors neu und merken die Geländeteile nicht zum Speichern vor | `ULandscapeSubsystem::BuildGrassMaps(EBuildFlags::WriteFinalLog)` aufrufen (Kopfdateien `LandscapeSubsystem.h`, `LandscapeEditTypes.h`; per Python nicht erreichbar, also eigener Konsolenbefehl) und jeden `ALandscapeProxy` mit `MarkPackageDirty()` vormerken, dann sichern. Beleg ist die Zahl gespeicherter Geländeteile. Immer im echten Spiel gegenprüfen, nie nur im Editor |
| Eigene Wasserwellen verschwimmen in halber Entfernung, vor allem mit DLSS oder TSR | Eigene HLSL-Knoten filtern mit `ddx/ddy` nach GERECHNETEN Bildpunkten; bei 50 % sind die doppelt so breit. Unreals eigener Ausgleich gilt nur für TextureSample-Knoten | Ableitungen mit `View.MaterialTextureDerivativeMultiply` malnehmen (bei 50 % rund 0,41). Betrifft jede eigene Filterung über `ddx`, `ddy` |
| Wolken körnig am Rand und über die ganze Gewitterdecke, bei jeder Auflösung | Reihenfolge in `VolumetricCloudMaterialPixelCommon.ush` (`UpdateMaterialCloudParam`): Der Knoten Conservative Density wird ausgewertet, BEVOR `ShadowSampleDistance` für die neue Probe gesetzt ist. Er sieht den Sonnenabstand der vorigen Probe. Wer dort „Schattenprobe ja/nein“ abfragt und dann zufällig versetzt, verschiebt auch Sehproben | In Conservative Density nie `ShadowSampleDistance` auswerten. Körnung bei halber und voller Auflösung vergleichen: Ändert sich nur die Korngröße, nicht die Stärke, liegt es nicht an der Auflösung |
| Ohne Raytracing spiegeln sich braune, kastige Klötze unter Schilfbüscheln im Wasser, mit Raytracing nicht | Lumen spiegelt ohne Raytracing die groben Verdeckungskästen (Mesh Distance Fields) der Halme. Die erste Abhilfe wirkte nicht, weil die Suche Bauteile nur am Netznamen erkannte und eine gekaufte Art (Name nur im Ordnerpfad) ausließ | `affect_distance_field_lighting` an ALLEN Halm-Bauteilen ausschalten, Art über den ganzen Paketpfad erkennen, danach nachzählen. Im Spiel geprüft: ohne und mit Raytracing gleich. Nach jedem neuen Pflanzensetzen wiederholen |
| Welt in Abschnitten gesetzt (je Zeitfenster ein Skriptlauf), am Ende steht nur der letzte Abschnitt | Das Setzskript räumte ohne ausdrücklichen Schalter immer den GANZEN Ordner; jeder Abschnitt löschte den vorigen | Vorgabe umdrehen: Sobald ein Bereich angegeben ist, nur den eigenen Abschnitt räumen (`NEU=globals().get('NEU','BEREICH' not in globals())`), am Ende die Gesamtzahl nachzählen |
| Ablaufskript beendet, trotzdem setzt später jemand Dinge in die falsche Karte | `taskkill` ohne `/T` lässt die Kindprozesse leben; sie warten auf den Editor und laufen nach dem Neustart weiter | Immer `taskkill /PID n /T /F`, danach die Prozessliste nach Resten durchsehen, bevor der Editor neu startet |
| Dünne Regentropfen sind mit DLSS unsichtbar | Durchscheinende Dünnlinien werden vor dem Hochrechnen gezeichnet und gehen verloren | Stoff auf „After Motion Blur“ stellen, dann entstehen sie in voller Auflösung |
| F5 oder F1 im Spiel zeigt Falschfarben oder Drahtgitter | `DebugExecBindings` aus `BaseInput.ini` gelten auch mit `-game` | `[/Script/Engine.PlayerInput]` mit `!DebugExecBindings=ClearArray` in `DefaultInput.ini`; zurück mit F3 |
| Cockpit richtig, Welt draußen überstrahlt | Die Belichtungsmessung trifft vor allem das dunkle Cockpit | Belichtung nur nach dem Scheibenanteil führen, Anzeigen passend aufhellen |
| Haut leuchtet in der Sonne rot wie Wachs | Hautprofil (Subsurface Profile) mit Klassenvorgaben: Streuweite 3,3-fach zu groß, durchscheinendes Licht 100 % | Gemessene Werte setzen: freie Weglänge 3,7/1,4/0,7 mm, Durchlicht rund 6/2,5/1,5 % |
| Geladene Spiel-DLL ist gesperrt, solange das Spiel läuft | Windows erlaubt trotzdem das Umbenennen | Alte DLL umbenennen, neu bauen; bei Fehlschlag zurückbenennen (Umbenennen und Zurückholen geprüft, der Bau wurde vor dem Binden abgebrochen). Nur, wenn gerade niemand spielt oder es ausdrücklich gewünscht ist: Der Bau nimmt Rechenzeit |

**Wetter fürs Spielen:** Ein naturgetreues Gewitter ist zum Zusehen zu kurz und zu still. Drei von vier Blitzen bleiben in der Wolke, die übrigen fallen rundum; am Tag hellen sie das Bild um rund 1 % auf; die „Stille vor der Böenfront“ dauert im gerafften Tag die halbe Spielzeit des Gewitters. Gewählte Lagen brauchen eine Haltephase auf dem Höhepunkt, Blitze einen Anteil in Blickrichtung und ein Mindestmaß an Aufhellung.

**Fehlersuche am laufenden Spiel ohne Eingriff:** Bilderserie vom Bildschirm aufnehmen und den Versatz je Bildbereich über Phasenkorrelation messen. Springt Nahes stärker als Fernes, wackelt die Kamera, nicht das Bild.

## 20. Rundflug durch die fertige Welt: Nähte, Löcher, Schweben (selbst erlebt, 5.9.0, 26.12.2026, 21:20 bis 21:58)

| Symptom | Ursache | Abhilfe |
|---|---|---|
| Schnurgerader schwarzer Streifen quer über einen Hang, dort scheint der Boden „zu hoch“ | Nanite-Landschaft mit Saum: Unreal verlängert jedes Geländestück um ein Feld unter den Nachbarn, mit dem Gefälle der eigenen Randkante minus `NaniteSkirtDepth` (`LandscapeEdit.cpp`, `GetVertex`). Wird der Hang jenseits der Naht steiler, liegt der Saum bis zu einem halben Meter ÜBER dem Nachbarn und wirft Schatten | `nanite_skirt_depth` von 0,1 auf etwa 2,0 (Höheneinheiten der Landschaft), danach alle Nanite-Netze der Landschaft neu bauen. Im Quelltext belegt; Bild nach dem Umbau noch zu prüfen |
| Große Fläche zwischen gescannten Felsen einfarbig grau | Setzskript legte die Teile neu an, das zweite Skript mit der Stoffzuordnung lief danach nicht: Netz zeigt `WorldGridMaterial` | Stoff zusätzlich fest am Netz setzen, Zuordnung in denselben Ablauf; nach jedem Durchgang alle Bauteile auf `WorldGridMaterial`/`DefaultMaterial` prüfen (7.500 Akteure in 0,9 s) |
| Eckiger, dunkler Graben im flachen Wasser vor einer Felswand | Eigene Höhenebene senkte den Boden mit wachsendem Abstand weiter ab und endete hart bei 14 m; im 2-m-Raster zackig | Absenkung nur unter dem Felsnetz, davor weich in den natürlichen Grund auslaufen. Knicke (zweite Ableitung) im sichtbaren Wasser weltweit suchen |
| Gerade Striche und rechte Winkel im Boden | Kanten einer Bodenkarte mit 1,6-m-Feldern | Abtastort im Stoff mit Rauschen um mehr als eine Feldbreite verziehen, für Farbe, Verschiebung und Gras gleich |
| Gras wächst durch Bretterböden und Feuerstellen | Landschaftsgras kennt gesetzte Dinge nicht | `ALandscapeProxy::AddExclusionBox`; je Besitzer nur EIN Kasten, also ein kleines UObject je Aussparung (Bau noch ungeprüft) |
| Zaunfelder mit Versatz an jedem Stoß | Modelle nur in 8-Prozent-Neigungsstufen, jedes Feld einzeln auf den Boden gesetzt | Jedem Stoß EINE Höhe geben, Feld genau dazwischen legen, Restneigung als kleine Drehung |
| Editor ruckelt beim Umsehen, Grafikkarte kaum ausgelastet | Ein Skript setzt nebenher Tausende Bauteile: alles im Spielfaden, die Karte wartet | Nicht setzen, während jemand fliegt; Prüfskripte mit `await asyncio.sleep(0)` alle 12 ms unterbrechen, dann merkt man nichts (32.000 Hölzer in 13 s) |
| Editor zeigt nur 5 Bilder/s, sobald man in einem anderen Fenster tippt | Eigener Sparbetrieb fragte nur nach dem aktiven Fenster | Prüfen, ob das Fenster zu SEHEN ist (`WindowFromPoint` auf einem Raster) und ob jemand am Rechner sitzt |

## 21. Raster, gestreckte Teile, gespiegelte Achse (selbst erlebt, 5.9.0, 26.12.2026, 22:20 bis 22:46)

- **Feine, gerade Striche im Boden, genau auf ganzen Metern, teils farbig:** kein Fehler der Welt, sondern das Hilfsraster des Editors. Es scheint durch, wenn die Kamera nah am Boden ist. Aus mit `ShowFlag.Grid 0` (nach jedem Kartenwechsel neu setzen); im Spiel gibt es das Raster nicht. Zum Unterscheiden die Bildpunkte auf den Boden zurückrechnen: Liegen sie auf runden Koordinaten, ist es das Raster.
- **Hängedrähte so dick wie Pfosten:** Ein 1-m-Stück Fahrdraht wurde auf 50 m gestreckt; damit wachsen auch alle senkrechten Drähte quer auf das Fünfzigfache. Lange Teile in mehreren echten Längen bauen und höchstens um 15 % dehnen.
- **Ausleger zeigt in die falsche Richtung:** Beim FBX-Import dreht Unreal die Y-Achse um. Ein in Blender nach +Y gebauter Arm liegt in Unreal bei -Y. Winkelformeln deshalb gegen die Maße des Netzes in Unreal (`get_bounding_box`) prüfen, nicht gegen das Blender-Modell.
- **`InstancedSkinnedMeshComponent` hat andere Aufrufe als die statische Fassung:** `get_instance_transform` und `set_instance_transform` erwarten eine Kennung aus `get_instance_id(index)`, nicht den Index. Mit dem Index gibt es eine Ausnahme, die man in einem `try` leicht übersieht.
- **Bildtafel mit vorgetäuschter Tiefe als Schaufenster:** verzerrt schon bei mäßig schrägem Blick zu Schlieren. Nur für Fenster nutzen, an die niemand herankommt; sonst echte Auslage hinter Glas.

## 22. Kontrollfahrt im echten Spiel: Splitter, Randlinien, Abdrücke (selbst erlebt, 5.9.0, 26.12.2026, 23:44 bis 23:54)

- **Tiere oder Menschen erscheinen als schwarze, zackige Splitter,** im Editor ist an der Stelle nichts. Im Protokoll steht `Transform skinning buffer reached max capacity`. Ursache: Unreal verwaltet höchstens 4.194.302 Knochenplätze (22 Bit, `SkinningDefinitions.h`). Jedes Baummodell mit Dynamic Wind belegt (8 geteilte + eigene Bewegungen) x Knochen x 2, und die Vorgabe `DynamicWind.MaxActiveInstances` erlaubt 256 eigene Bewegungen je Modell. Eine Birke mit 8.678 Knochen sprengt die Grenze allein; 131 Modelle bräuchten 42 Millionen. Wer danach geladen wird, bekommt keine Haltung.
  - **Abhilfe:** je Modell einen Anteil festlegen, so dass die Summe rund 600.000 Plätze freilässt. Die Werte `bOverrideMaxActiveInstances` und `MaxActiveInstances` liegen in den `asset_user_data` des Skelettnetzes (`DynamicWindSkeletalData`). Die Klasse ist in Python nicht freigegeben, ihre Eigenschaften sind über `get_editor_property` und `set_editor_property` mit dem C++-Namen trotzdem erreichbar. [gerechnet; Bestätigung im Spiel steht aus]
  - **Falle dabei:** Direkt nach dem Start des Editors kennt die Dateiliste (Asset Registry) erst einen Bruchteil der Inhalte. Das Skript fand 0 von 131 Modellen und meldete trotzdem Erfolg. Vor jeder Suche `scan_paths_synchronous([...])` und `wait_for_completion()` aufrufen und unter einer erwarteten Mindestzahl mit Fehler abbrechen. Ergebnis hier: 131 Modelle, höchstens 3,59 statt 42 Millionen Plätze. [Werte gesetzt am 27.12.2026, 00:25]
- **Dünne, schnurgerade Linie mit runden Ecken im Boden, genau auf dem Kartenraster:** Eine Karte speichert „kein Wert“ als Zahl am Ende des Bereichs (hier 250 für „kein Wasser“). Zwischen einem Feld mit 250 und einem mit 24 liefert die Filterung alle Zwischenwerte, und ein schmaler Streifen bekommt eine völlig falsche Höhe. **Abhilfe:** die vier Nachbarfelder mit `Gather` einzeln lesen, „kein Wert“ durch den echten Wert ersetzen, erst dann mischen. Nie einen Sonderwert und echte Werte im selben Kanal bilinear filtern.
- **Finden statt raten:** Bildpunkt auf den Boden zurückrechnen, Koordinaten gegen die Raster aller Karten halten (hier 2,00 m gegen 2,24 und 4,48 m), dann jede Karte links und rechts der Linie auslesen. Nur eine springt.
- **Eckige Rille neben einem runden Gegenstand:** Der Abdruck im Boden wurde aus dem umschließenden Kasten gerechnet. Weiche, runde Dinge liegen nur auf rund zwei Dritteln davon auf. Fiel erst auf, als der Boden darunter glatt war.
- **Stoff trotz geänderter Rechnung unverändert, Schritt meldet nach einer Sekunde „fertig“:** Die Fassungskennung stand fest im Skript. Kennung aus der Prüfsumme der Rechenquellen bilden.
- **Scan ohne Oberfläche:** Megascans liegen je nach Güte unter `High/<id>_tier_1` oder `Raw/<id>_tier_0`. Beide Orte prüfen und fehlende Bilder als Fehler melden, nicht als Hinweis.

## 23. Flackernde Kästchen auf fernem Wasser (selbst erlebt und gemessen, 5.9.0, 27.12.2026)

> **STAND 27.12.2026 13:28: deutlich gemildert, nicht beseitigt.** Zusätzlich zur Tiefentoleranz 0.015: `r.Water.SingleLayer.Reflection.ScreenSpaceReconstruction 1` (für Wasser ab Werk aus), `r.Lumen.Reflections.Temporal.NeighborhoodClampScale 2`, `r.Lumen.Reflections.Temporal.MaxFramesAccumulated 24`, und ein eigener Rückfall im Stoff, der Specular Richtung Wald dämpft, von 80 auf 40 % zurückgenommen (er verdunkelt auch echte Treffer und macht daraus schwarze Punkte). Springende Bildpunkte im Editor bei 4 m/s Wind: 21,8 auf 7,8 % und 31,7 auf 10,4 %. Spiegelbild und Farbe bleiben. Mit DLSS im Spiel noch ungeprüft.
> **Gescheitert:** die Waldspiegelung im Stoff selbst rechnen (Waldkante aus einer Karte). Bäume und Wolken im Wasser verschwanden hinter einer einfarbigen Fläche, an deren Rand neue Kästchen entstanden. Im Nachbau hatte das fast null Sprünge: Eine Zahl ohne Bild ist kein Beleg.
> **Messen nur paarweise:** Alt und Neu im Wechsel am selben Blick. Nacheinander gemessen schwankte derselbe Stoff je nach Böe zwischen 10 und 55 % und zeigte gar keinen Unterschied. Aus mindestens fünf Augenhöhen und an mehreren Seen prüfen.

- **Symptom:** Auf flach gesehenem Wasser bauen sich ständig kleine viereckige Flecken auf. Direkt über dem Wasser am stärksten, von oben gar nicht. Betroffen ist nur die Spiegelung des fernen Waldes; Himmel und Wolken spiegeln sauber.
- **Ursache:** Lumen sucht das Spiegelbild im sichtbaren Bild. Die Tiefentoleranz `r.Lumen.Reflections.HierarchicalScreenTraces.RelativeDepthThickness` steht auf 0.005. Bei wenigen Grad Blickwinkel verfehlt der Strahl den fernen Wald blockweise und springt auf die Ersatzszene, die dort Himmel zeigt.
- **Abhilfe:** Wert auf **0.015**. Gemessen am Testblick: ab 0.010 geschlossene Spiegelung, Bildsprünge 0,33 auf 0,13 %; bei 0.05 entstehen neue Blöcke. Blick von oben unverändert.
- **Zu früh bestätigt:** Die Kontrollfahrt vom 27.12.2026, 03:10 Uhr zeigte keine Kästchen, prüfte aber nur Einzelbilder und nicht die mittlere Augenhöhe.
- **Falsche Wege:** `DistantScreenTraces 0` und `ScreenTraces 0` (statt Wald spiegelt sich Himmel), `r.Water.SingleLayer.TiledComposite 0` (Wasser wird weiß).
- **So findet man es:** feste Kamera, Bildserie nur vom betroffenen Streifen, Schalter einzeln umlegen, die Streifen untereinander ansehen. Die Zahl allein reicht nicht, der falsche Weg kann ruhiger messen als der richtige.

## 24. Absturz beim Speichern eines geänderten Nanite-Geländes, Speicher voll (selbst erlebt, 5.9.0, 27.12.2026, 00:34)

- **Symptom:** `Ran out of memory allocating …`, „Die Auslagerungsdatei ist zu klein“, während `LandscapeNaniteMesh_…` gebaut wird. 128 GB Arbeitsspeicher und 232 GB Zusage reichten nicht.
- **Ursache:** Schon das Speichern eines einzigen Geländestücks baut alle geänderten Stücke zugleich (`ALandscapeProxy::PreSave` ruft `ULandscapeInfo::UpdateNanite` für alle). Je Netz sind das bis 4 GB, bei 35 Stücken rund 60 GB zusätzlich. `landscape.Nanite.MaxSimultaneousMultithreadBuilds` ist in 5.9 wirkungslos: Der Aufruf `WaitLaunchNaniteBuild()` steht in `LandscapeNaniteComponent.cpp` auskommentiert, mit dem Hinweis auf mögliche Verklemmung. Der Editor war hier nach vielen Importen schon mit über 50 GB belegt. [am Quelltext geprüft]
- **Abhilfe:** Editor vor dem Geländebau neu starten, nichts Großes daneben rechnen. Im frischen Editor lief derselbe Bau mit höchstens 119 GB durch. In Gruppen zu speichern hilft nicht, weil das erste Speichern trotzdem alle Stücke baut.
- **Folgefehler im eigenen Ablauf:** Nach dem Absturz brach die Verbindung zum Editor nicht ab, das Steuerskript wartete bis zu seinem Zeitlimit von 30 Minuten. **Abhilfe:** alle 10 Sekunden nachsehen, ob `UnrealEditor.exe` noch läuft. Nicht auf `CrashReportClientEditor.exe` prüfen: Der läuft als Wächter immer mit und führt zu Fehlalarm.

## 25. Editor startet nicht oder Skripte finden kurz nach dem Start nichts (selbst erlebt, 5.9.0, 27.12.2026)

- **Start bleibt bei rund 1 GB stehen.** Letzte Zeilen im Protokoll: `Zen utility process has been running for 8.0 seconds without completing, aborting`. Unter hoher Last (mehrere große Rechnungen auf derselben Platte) antwortet das Hilfsprogramm `zen.exe service status` nicht rechtzeitig, danach geht es nicht weiter. Von Hand aufgerufen antwortete es kurz darauf in 0,2 s. **Abhilfe:** Prozess beenden und neu starten, im Startskript automatisch: nach gut zwei Minuten ohne Antwort und unter 3 GB Speicher gilt der Start als gescheitert.
- **Skript meldet „Inhalt fehlt“ oder findet 0 Treffer, obwohl alles da ist.** Die Dateiliste wird nach dem Start im Hintergrund eingelesen. **Abhilfe:** ein eigener Schritt am Ende des Starts mit `scan_paths_synchronous(['/Game'])`, `wait_for_completion()` und einer Mindestzahl (hier 1.723 Fab-Inhalte in 23 s).
- **Fab-Import meldet „handed-to-editor“, aber nichts kommt an.** Die Meldung heißt nur „angestoßen“. Fertig ist ein Inhalt erst mit `LogFab: Fab workflow completed for asset <Nummer>`. Die Warteschlange arbeitet nacheinander: Zwei Pflanzenpakete mit mehreren Gigabyte blockierten bei 2,5 MB/s 57 kleine Modelle. **Abhilfe:** auf die Fertigmeldung warten, große Pakete zuletzt laden, Bildratenbremse (`t.MaxFPS 5`) während des Imports aufheben.
- **Der Zwischenspeicher wächst still.** Nach einem Tag mit vielen Gelände- und Netzbauten lag Zen bei 331 GB. Freien Platz des Laufwerks beim Planen mitprüfen.

## 26. Frisch geladene Fab-Modelle nur im Speicher, schwarze Löcher im Bodenstoff, unsichtbares Original (selbst erlebt, 5.9.0, 27.12.2026, 06:23)

1. **Symptom:** Fab meldet „workflow completed“, der Ordner fehlt trotzdem auf der Platte, ein Werkzeug von außen findet die Modelle nicht. **Ursache:** Der Import legt die Inhalte nur in den Speicher des Editors, gespeichert wird nichts. Beim nächsten Neustart oder Absturz sind sie weg. **Fix:** nach jedem Ladelauf gezielt sichern: `get_dirty_content_packages()`, auf `/Game/Fab/` filtern, einzeln mit `save_packages([p], True)` (289 Pakete in 46 s, die Karte bleibt unberührt).
2. **Symptom:** Tiefschwarze, spiegelnde Flecken im Gelände, oft mit schnurgerader Kante, in denen trotzdem Gras steht. **Ursache:** Der gemischte Bodenstoff nimmt neben Wegen eine Schicht weg, ohne dass eine andere nachrückt. Summe aller Gewichte 0, damit Farbe 0 und Rauheit 0. Die gerade Kante ist die Zellgrenze zwischen „nächster Weg ist ein Pfad“ und „nächster Weg ist eine Straße“. **Fix:** Lückenfüller: fällt die Summe unter 0,3, kommen Gras und Erde dazu. **Prüfen:** Stoff außerhalb des Editors für Millionen Zufallspunkte rechnen und Punkte mit Summe unter 0,3 zählen (hier rund 330 Stellen, danach 0). Pfützen, Regen und Gegenstände vorher auszuschließen kostete unnötig Zeit: zuerst die Schichtsumme ansehen.
3. **Symptom:** Ein Skript versetzt eine Pflanze und meldet Erfolg, im Bild steht sie unverändert. **Ursache:** Das Original war nur ausgeblendet; sichtbar ist die Ersatzpflanze in einem anderen Bauteiltyp (InstancedSkinnedMeshComponent statt InstancedStaticMeshComponent). **Fix:** beide Typen durchsuchen und nur sichtbare Teile gelten lassen, danach im Bild prüfen.
4. **Symptom:** Python findet in `InstancedSkinnedMeshComponent` keine einzige Pflanze, obwohl `get_instance_count()` stimmt; Skripte melden „0 versetzt“ oder „ohne Lage“ (hier 1.117.119 Stück) und tun still nichts. Direkt nach dem Setzen, in derselben Editorsitzung, ging es noch. **Ursache:** Nach dem Laden einer Karte liefert `get_instance_transform(get_instance_id(i), True)` immer `None`. **Betroffen:** 5.9.0, gemessen 27.12.2026, 07:03. **Fix:** Lage aus `get_editor_property('instance_data')` lesen (`export_text()` jedes Eintrags enthält Drehung, Ort relativ zum Bauteil und Größe), mit der Lage des Bauteils verrechnen, ändern, dann `clear_instances()` und `add_instances(liste, nummern, False, True)`. 58.361 Pflanzen in 1 s gelesen, 860 versetzt; Windanbindung und Sichtweiten bleiben, sie gehören zum Bauteil. **Vorbeugen:** jedes Skript zählt „gefunden“ und „ohne Lage“ und hält an, wenn nichts gefunden wurde.

## 27. Nur im Spiel sichtbar: graue Stoffe, zu viele Grasarten, Weltrand (selbst erlebt, 5.9.0, 27.12.2026, 08:05)

1. **Symptom:** Stümpfe, Stämme und Brennholz sind im Spiel grau, im Editor einwandfrei. Im Protokoll: `missing usage flag … Default Material will be used in game`. **Ursache:** Den Grundstoffen `M_MS_Base` und `M_MS_Base_Fuzz` aus Fab fehlen die Haken „Used with Nanite“ und „Used with Instanced Static Meshes“. Der Editor setzt sie stillschweigend nach, `-game` nicht. **Fix:** Haken an den Grundstoffen setzen, neu übersetzen, speichern. **Vorbeugen:** nach jeder Fahrt das Spielprotokoll nach `missing usage flag` durchsuchen, nicht nur die Bilder ansehen.
2. **Symptom:** `The material can only contain up to 32 output Landscape Grass nodes (current number: 33)`, der Bodenstoff bleibt halb gebaut im Speicher und wird vom nächsten „Alles sichern“ kaputt gespeichert. **Ursache:** Höchstzahl der Grasausgänge je Stoff. **Fix:** Arten mit gleicher Verteilung in einen Grastyp mit mehreren Varianten legen (eigene Dichte, Größe und Sichtweite je Variante gehen weiter). **Vorbeugen:** vor dem Löschen der alten Knoten zählen und anhalten.
3. **Symptom:** Eine Skriptkette läuft nach einem Fehler weiter. **Ursache:** Manche Unreal-Fehler kommen ohne „Traceback“ und ohne „Exception“ zurück, nur mit `File "<script>", line …`. **Fix:** auch darauf prüfen.
4. **Symptom:** Von Kuppen am Kartenrand sieht man ein blaues Meer oder eine senkrechte Wasserwand. **Ursache:** Die Wasserfläche läuft bis zum Horizont, das Gelände nicht. Fällt aus dem Wald und am Hauptsee nie auf. **Prüfen:** je Himmelsrichtung ein Blick nach außen, aus Augenhöhe und aus 60 m Höhe.

## 28. Videoaufnahme, Kameradrohne, Spiegelungen: bekannte Fallen (Recherche und Engine-Quelltext, 5.9.0, 27.12.2026 11:39)

| Fehlerbild | Ursache | Abhilfe |
|---|---|---|
| Video enthält Anzeigen und Rand | Abgriff am Backbuffer, also nach Slate | Scene View Extension, `PostRenderViewFamily_RenderThread`; auf den Spielviewport filtern, sie läuft auch bei Scene Captures |
| Beispielcode mit `OnBackBufferReadyToPresent` baut nicht | 5.9 liefert `ISlateViewportProvider&` | `GetBackBufferResource()` |
| „Shader type was loaded too late“ beim Start | Global Shader in Modul mit LoadingPhase `Default` | eigenes Modul mit `PostConfigInit` oder ohne Shader auskommen |
| Spiel bricht bei der Aufnahme ein | Sink Writer nutzt ab Werk keine Hardware | `MF_READWRITE_ENABLE_HARDWARE_TRANSFORMS` |
| Bild läuft dem Ton davon | Dauer am Fragmentende nur nominell | ein Bild zurückhalten, echte Dauer setzen, B-Bilder aus |
| Kein Spulen in Windows-Programmen | MP4 noch fragmentiert | nach dem Stopp umpacken |
| AAC-Encoder teilt durch null | Tonprobe mit Dauer 0 | immer echte Dauer |
| Farben verschoben | RGB an den Encoder oder fehlende Kennzeichnung | selbst nach BT.709, 16 bis 235, und kennzeichnen |
| H.264 scheitert auf sehr breiten Schirmen | Grenze 4096 Bildpunkte | verkleinern |
| Drohnenbild zu weit | Hersteller nennen den diagonalen Winkel | waagrecht `2*atan(18/f)` |
| Rotor scheint zu kriechen | 6000 U/min bei 60 Bildern/s | durchsichtige Drehscheibe |
| Hindernisschutz zittert | Ausweichseite je Bild neu gewählt | Seite 1 s halten |
| Eigene Arme im Bild | Kamera an der Aufhängung, Blick nach oben | eigenes Netz für diese Sicht ausblenden |
| Wolken spiegeln sich als weiche Kleckse, Wasser wirkt gering aufgelöst (gemessen) | `cubemap_resolution` des SkyLight steht auf 128 je Würfelseite | erhöhen, Kosten und Umgebungslicht vorher messen |
| Konsolenwert liest sich als 0 und wirkt „aus“ | Variable gibt es nicht (zum Beispiel `r.Lumen.Reflections.HardwareRayTracing` in 5.9) | Vorhandensein prüfen, nicht nur den Wert |
| Schalter `r.Lumen.Reflections.*` wirken nicht am Wasser | Single Layer Water hat eigene unter `r.Water.SingleLayer.Reflection.*` | diese setzen |
| Modell ist unsichtbar, nur Innenseiten zu sehen (selbst erlebt) | Flächen verkehrt herum | nach jedem Export Umlaufsinn prüfen, vorher und nach dem Import ein Bild von außen |
| Umgedrehte Boote schweben (selbst erlebt) | Höhe vom Ursprung statt von der echten Unterseite gerechnet | nach dem Drehen die tiefsten Punkte messen; große Dinge in die Schwebeprüfung aufnehmen |

Quellen: Engine 5.9.0 (`SlateRHIRenderer.cpp`, `SlateRenderer.h`, `Shader.cpp`, `SceneViewExtension.h`), https://learn.microsoft.com/en-us/windows/win32/medfound/aac-encoder , https://github.com/getopenscreen/openscreen/issues/1164 , https://learn.microsoft.com/en-us/windows/win32/medfound/h-264-video-decoder . Wege: `best-practices/gaming/unreal-drohne-und-spielaufnahme.md`.

## 29. Eigener HLSL-Code mit OpaqueBasePass übersetzt im Hauptdurchlauf, aber nicht für die Lumen-Karten (selbst erlebt, 5.9.0, 27.12.2026)

- **Symptom:** Wasserstoff mit Custom-Knoten, der `OpaqueBasePass.…` liest, übersetzt in der eigenen dxc-Prüfung, in Unreal kommt „undeclared identifier OpaqueBasePass“. Der Stoff wird trotzdem gespeichert und fällt auf den Ersatzstoff zurück.
- **Ursache:** Unreal übersetzt denselben Stoff auch für die Lumen-Kartenaufnahme und andere Durchläufe; dort gibt es den Puffer nicht.
- **Abhilfe:** `#if MATERIAL_SHADINGMODEL_SINGLELAYERWATER && defined(PreIntegratedGF) && defined(IS_BASE_PASS) && IS_MOBILE_BASE_PASS==0`, sonst ein neutraler Wert.
- **Vorbeugen:** eigene Prüfung in drei Fällen laufen lassen (Hauptdurchlauf, Kartenaufnahme, mobil); Bauskripte erst nach fehlerfreiem Übersetzen speichern lassen.

## 30. Stapelbau über die Fernsteuerung: falsche Aufnahmen, falsche Erfolge (selbst erlebt, 5.9.0, 27.12.2026, Stand 19:02)
1. **Symptom:** Kontrollbild zeigt harte, gerade Schattenkanten, fehlende Schatten oder grobe Flächen, live ist alles gut. **Ursache:** Aufnahme zu kurz nach dem Kamerasprung, Schattenkarten und Lumen sind noch nicht nachgezogen. **Fix:** nach jedem Sprung 8 s warten, Rundblicke entsprechend länger. Vor jeder Fehlersuche am selben Ort ein zweites, spätes Bild machen.
2. **Symptom:** Skript läuft in der Python-Konsole, über die Fernsteuerung aber `NameError` oder „nicht erlaubt“. **Ursache:** `import` innerhalb einer Funktion. **Fix:** alle `import` auf oberster Ebene, vorab mit einem kleinen AST-Prüfer suchen.
3. **Symptom:** Der Stapel meldet „erledigt“, im Spiel ist die Fläche grau kariert. **Ursache:** Das Skript endet ohne Fehler, der Stoff übersetzt aber nicht; „failed to compile“ steht nur mitten in der Ausgabe. **Fix:** immer die GANZE Ausgabe prüfen, nicht nur Rückgabe und letzte Zeile.
4. **Symptom:** Werte scheinen geschrieben, sind aber unverändert. **Ursache:** Ein Vermittler zwischen Skript und Daten verwarf unbekannte Schreibzugriffe still. **Fix:** laut warnen und nach dem Schreiben zurücklesen.
5. **Symptom:** Der Bau hält mit „gehört in die leere Karte“ oder stürzt an der Speichergrenze ab. **Ursache:** Schritte, die viele Stoffe neu übersetzen, liefen in der großen Karte. **Fix:** solche Skripte kennzeichnen und gesammelt in einer leeren Karte ausführen; Kennzeichen und Bauliste vorab gegeneinander prüfen.
6. **Symptom:** `PermissionError [WinError 5]` beim Tausch einer Datendatei, ein zweiter Versuch gelingt. **Ursache:** Ein anderes Programm hatte die Datei kurz offen (vermutet, der Halter wurde nicht ermittelt). **Fix:** `os.replace` mit wenigen kurzen Wiederholungen; erst danach als Fehler melden.
7. **Symptom:** Eine lange Bash-Kette stirbt mit einem Syntaxfehler, obwohl die Datei in Ordnung ist. **Ursache:** Die Datei wurde während des Laufs geändert, bash liest zeilenweise nach. **Fix:** Kette vor dem Start ganz einlesen oder als Kopie starten, nie eine laufende ändern.

## 31. Betrieb mit vielen Helfern: verwaiste Läufe, volle Karte, Schatten der Editor-Symbole (selbst erlebt, 5.9.0, 27.12.2026 22:05)
- **Editor behält Speicher:** Nach dem Wechsel in eine leere Karte belegt UnrealEditor weiter 63 GB Arbeitsspeicher und 29 von 32 GB Grafikspeicher. Fix: Karte sichern, Editor neu starten.
- **Eckige schwarze Schatten auf Wiesen, weißes Blatt im Bild:** Symbolbilder (BillboardComponent, ArrowComponent) von Decals, lokalen Nebeln und leeren Akteuren sind in Viewport-Aufnahmen sichtbar und werfen Schatten. Fix: `visible=False` an diesen Bauteilen (6.018 Stück in der großen Karte), nach jedem Setzlauf wiederholen. Im Spiel gibt es sie nicht.
- **Stoffe fallen auf den einfarbigen Grundstoff zurück:** Ein Importskript, das Stoffinstanzen neu anlegt, setzt deren Eltern zurück; ein früher gelaufenes Verfeinerungsskript ist damit wirkungslos. Fix: Verfeinerung immer nach jedem Import, Reihenfolge fest in der Schrittliste.
- **„kein OptiX-Gerät“ in Blender:** `CUDA_VISIBLE_DEVICES=-1` war beim Start gesetzt; Entfernen im Skript kommt zu spät. Fix: Variable für Blender nie setzen.
- **Helfer warten endlos nach einem Rechnerneustart:** Fertigmeldungen abgerissener Läufe kommen nie. Fix: Wächter, der offene Läufe gegen lebende Prozesse hält.
- **Wiederkehrende Funktion der Fernsteuerung:** Ausgaben eines Python-Laufs werden auf die letzte Zeile und etwa 800 Zeichen gekürzt. Fix: lange Listen aus Unreal direkt in eine Datei schreiben.
Best Practice: `best-practices/gaming/unreal-agentenmanagement-und-leistung.md`.

## 32. Großer Sammeleinbau: vier Fallen, die erst beim Einbau auffielen (selbst erlebt, 5.9.0, 28.12.2026, 00:41)
- **Python über die Fernsteuerung darf keine Programme starten.** `subprocess.run(...)` bricht sofort ab: „blocks until the process exits, use await asyncio.create_subprocess_exec“. Fix: das Hilfsprogramm VOR dem Unreal-Schritt außerhalb laufen lassen und nur seine Ergebnisdatei lesen, dabei das Alter der Datei prüfen. Bauskripte vor dem Einbau nach `subprocess` und `os.system` durchsuchen.
- **Blender rechnet auf der Grafikkarte, während die große Karte offen ist:** 31,3 von 32,6 GB belegt, „Video-Speicher erschöpft“. Folge sind keine Abstürze, sondern falsche Kontrollbilder: eckige, dunkle Schattenflächen und fehlende Pflanzen. Fix: Fremde Rechnungen auf der Karte sperren, solange der Editor über 25 GB Arbeitsspeicher belegt oder das Spiel läuft. Zweifelhafte Bilder erst mit rund 28 s Wartezeit wiederholen, bevor man in den Daten sucht.
- **Trockenlauf mit Schattenordner hat ein Schlupfloch:** Er leitet nur die Befehle des obersten Shell-Skripts um. Ruft das Skript weitere Skripte auf (`bash paket/einbau.sh dateien`), schreiben diese ECHT. Fix: `bash` und `sh` im Schattenlauf durch eine Funktion ersetzen, die verschachtelte Skripte nur meldet oder ebenfalls umleitet.
- **Ein Skript schreibt ein Bild neu und verliert einen fremden Kanal:** Eine RGB-Karte trug im Alphakanal die Daten eines anderen Pakets; jeder neue Lauf des ersten Skripts warf ihn weg. Fix: Wer eine geteilte Karte neu schreibt, liest vorher alle Kanäle und behält die fremden. Danach prüfen: Kanalzahl gleich, fremde Kanäle bitgleich.
- **Dinge, die der Nutzer gelobt hat, nie dem Zufall überlassen:** Ein gelobter Stein stammte aus einer zufällig gestreuten Grasart und war nach dem nächsten Bau verschwunden. Fix: Gelobtes sofort als festen Gegenstand mit Ort, Größe und Drehung ablegen und bei jedem Bau gegen eine Liste gelobter Orte prüfen.

## 33. Schwarzer Boden in Gräben bei bedecktem Himmel, Absturz beim Beenden, voller Grafikspeicher im Editor (selbst erlebt, 5.9.0, 28.12.2026, 02:07)
- **Pechschwarze Flecken in Straßengräben und Mulden, nur bei Wolken, Regen oder tiefer Sonne:** Der Boden ist per Displacement im Material abgesenkt, das Hardware-Raytracing von Lumen rechnet aber mit der glatten Geländefläche darüber. Strahlen starten „unter der Erde“, treffen sofort eine Rückseite und bringen kein Himmelslicht. Fix: `r.Lumen.HardwareRayTracing.SkipBackFaceHitDistance=60` (Vorgabe 5; Wert größer als die tiefste Mulde). Geprüft: 228 auf 3 schwarze Bildpunkte, Innenraum mit geschlossenen Wänden gleich hell, Bildzeit gleich. Bei Häusern aus einseitigen Wänden zuerst auf Lichtlecks prüfen. Suche nicht in der Nässe- oder Pfützenrechnung des Materials, die war unschuldig.
- **Einstellung wirkt im Editor, aber nicht im Spiel:** `[SystemSettingsEditor]` gilt nur im Editor, `[SystemSettings]` überall. Nach jedem Eintrag den Wert im laufenden Spiel über die Konsole abfragen.
- **0xc0000005 beim Beenden, Protokoll schon geschlossen, Modul „unknown“:** Zwei `FAutoConsoleCommand` im Projektcode hatten denselben Namen. Beim Entladen der DLL meldet sich der zweite ab, obwohl der Eintrag schon weg ist; nebenbei gewinnt einer der beiden Befehle und der andere tut nichts. Jedes Beenden dauerte 60 s länger. Fix: Namen eindeutig machen, doppelte Namen vor dem Bau suchen. Fundweg ohne Debugger: Speicherabbild aus `%LOCALAPPDATA%\CrashDumps` mit `dbghelp.dll` und den PDB lesen (`Werkzeuge/unreal-agentenmanager/absturz_lesen.py`).
- **Buffer-Ansichten im Spiel (`-game`) stürzen ab:** `ShowFlag.VisualizeBuffer 1` findet dort seine Materialien nicht. Einzelne Bildebenen nur im Editor ansehen.
- **Editor über dem Grafikspeicher-Budget, Spiel nicht:** Mit großem `r.Streaming.PoolSize` (20000 bei 32 GB) erscheinen im Editor eckige Schatten und glatte Oberflächen. Fix: nur im Editor eine kleinere Grenze (12000) setzen; Kontrollbilder zusätzlich im echten Spiel aufnehmen.

## 34. Geländebau mit Nanite belegt fast den ganzen Arbeitsspeicher, Prüfungen auf feste Texturnamen veralten (selbst erlebt, 5.9.0, 28.12.2026, 07:21)
- **Symptom:** Beim Nanite-Bau eines großen Geländes stieg der Editor auf 95 bis 107 GB (von 128 GB), frei blieben 7 GB. Claude Code beendete dabei von selbst seine Hintergrundläufe, auch den Einbau; Unreal rechnete unbeirrt weiter. **Abhilfe:** vorher alle Nebenläufe bremsen, den Geländeschritt mit frischem Editor und leerer Karte fahren, danach sichern und neu starten. Bricht nur der Begleitlauf ab: nicht neu beginnen, sondern den Unreal-Schritt zu Ende laufen lassen, seine Ausgabe prüfen, sichern, an derselben Stelle fortsetzen.
- **Symptom:** Ein Einbauschritt hält an, obwohl alles richtig aussieht. **Ursache:** Die Nachprüfung verlangte einen festen Texturnamen, ein späterer Schritt hatte längst eine bessere Textur eingesetzt. **Abhilfe:** auf die Eigenschaft prüfen (gescannte Textur gesetzt, richtiger Kanal), nicht auf einen Namen.
- **Symptom:** Der Lauf mit der Option „Editor ist offen“ wartet minutenlang. **Ursache:** Es lief gar kein Editor. **Abhilfe:** vor jedem solchen Lauf Prozess und Anschluss prüfen und sofort ablehnen.

## 35. Tiefenunschärfe (Diaphragm DOF): bekannte Fallen (Recherche und Engine-Quelltext, 5.9.0, 28.12.2026)
Kennzeichen: [Q] Quelltext 5.9.0 gelesen, [W] Netzquelle gelesen, [WS] nur Suchauszug, [A] abgeleitet und nicht im Bild geprüft. Gestaltung und Startwerte: `best-practices/gaming/unreal-fernsicht-und-kameraeffekte.md`, Abschnitt 8.
- **Sanfte Unschärfe verschwindet auf mittlerer und hoher Güte, Löcher hinter weichem Vordergrund bleiben leer:** `PostProcessQuality` 1 und 2 setzen `r.DOF.Recombine.Quality=0` [Q `BaseScalability.ini:651,688`]. Dann rechnet die Engine erst ab 1 Gather-Pixel Halbmesser, bei 4K mit DLSS Performance rund 8 Pixel Durchmesser [A aus `DiaphragmDOF.cpp:1571-1592`]. Fix: auf jeder Stufe mindestens 1 setzen, auch nach einem Wechsel der Gruppe.
- **Glas, Tropfen oder Partikel springen beim Umfokussieren zwischen scharf und weich:** `r.Translucency.AutoBeforeDOF` (Vorgabe 0,5) schiebt „After DOF“-Transparenz jenseits des doppelten Fokusabstands vor die Unschärfe, entschieden nach dem Mittelpunkt der Objekthülle [Q `SceneRendering.cpp:3037-3039`, `BasePassRendering.cpp:2063-2092`]. Fix: `-1` schaltet die Automatik ab [A]. Der im Forum vorgeschlagene Wert 1 schiebt die Grenze nur auf das Hundertfache [Q; W <https://forums.unrealengine.com/t/afterdof-for-translucency-does-not-render-after-depth-of-field/2697161>].
- **Tiefenweichheit (`DepthOfFieldDepthBlurRadius`) tut nichts:** Ohne Fokusabstand ist das Vorzeichen im Shader 0 und löscht den Anteil, die Pässe gelten trotzdem als eingeschaltet [Q `DOFCommon.ush:221-226`, `DiaphragmDOF.cpp:1512`; Folge A]. Fix: immer einen Fokusabstand setzen.
- **Ganze Außenwelt weich beim Blick durch eine Scheibe:** „Output Depth and Velocity“ am Scheibenstoff schreibt Tiefe [Q `Material.h:1118-1119`], die Welt bekommt den Scheibenabstand [A]. Fix: aus.
- **Rückspiegel, Bildschirme und Spiegelbilder im Wasser weich:** Es zählt die Tiefe der Fläche, nicht die gezeigte Entfernung. Single Layer Water liefert die Wassertiefe [Q `DeferredShadingRenderer.cpp:3599-3600`; Folge A], im Forum ohne Lösung [W <https://forums.unrealengine.com/t/wrong-depth-of-field-in-reflections-looking-for-solutions/1898896>]. Fix: Unschärfe erst weit hinter dem Spiegel beginnen lassen, Vordergrund auf 0 deckeln.
- **Lenkrad oder Arme viel zu weich:** First-Person-Netze werden zur Kamera hin verkleinert, die Unschärfe rechnet mit dieser Tiefe [A]. Fix: Skalierung 1 oder keine First-Person-Markierung.
- **Ein nahes Blatt oder der Wischer macht das ganze Bild weich:** Autofokus mit einem Strahl. Fix: Median mehrerer Strahlen in Dioptrien, kurze Wartezeit, untere Grenze für den Fokus [A]. Belegtes Gegenbeispiel aus einem Zugsimulator: [WS <https://steamcommunity.com/app/24010/discussions/3/3829791550545654474>].
- **Mosaik oder Flackern mit NVIDIA-Treibern ab 577/581 (5.5, 5.6):** laut Fehlerliste in 5.7.1 behoben (UE-348441); sonst `r.DOF.Gather.MaxMipMapCount 0` [W <https://forums.developer.nvidia.com/t/pixelated-dof-on-ue-5-5-5-6-with-latest-nvidia-drivers/354500>].
- **Pixelige Flecken bei niedriger Renderauflösung (5.7.4):** laut Epic mit CL 55318850 behoben [W <https://forums.unrealengine.com/t/dof-coc-radius-unit-mismatch-produces-pixelated-bloom-like-artifacts-at-low-screen-percentage/2763903>].
- **Höfe um bewegte Figuren mit TSR oder TAA (5.6.1):** `r.DOF.TAA.CoCBilateralFilterStrength 1` und `r.DOF.Gather.PostfilterMethod 1` halfen [W <https://forums.unrealengine.com/t/avoiding-halo-artifact-around-characters-when-using-tsr-or-taa-along-with-depth-of-field-on-cinecamera/2682277>].
- **Haare vor Hintergrund verschwommen, zusammen mit Single Layer Water (5.8; 5.9.0 offen):** Epic-Korrektur CL 58502473; Ausweg `r.HairStrands.ComposeAfterTranslucency=2` [W <https://forums.unrealengine.com/t/hair-groom-dof-regression-in-5-8/2848012>].
- **Laub flimmert mit Tiefenunschärfe:** Gegenprobe ohne Tiefenunschärfe, dann Halbmesser klein halten und die beiden Werte gegen Höfe setzen [WS <https://forums.unrealengine.com/t/ue5-dof-flickering/1366598>; Abhilfe A].
- **Unscharfes Cockpit trotz ausgeschalteter Tiefenunschärfe:** oft Kantenglättung oder Hochskalierer. Beide getrennt prüfen [WS <https://forums.flightsimulator.com/t/blurry-glass-panel-dispays-under-dlss-in-cockpit-wide-view/529001>].

## 36. Fahrgeräusche: Überblendung, Schleifen, Drehzahl (Engine-Quelltext 5.9.0 und Recherche, 28.12.2026)
| Symptom | Ursache | Abhilfe |
|---|---|---|
| Zwischen zwei Belag- oder Drehzahlschleifen wird es kurz leiser | MetaSound-Überblendknoten blendet linear, bei unabhängigen Klängen 3 dB Loch in der Mitte | Lautstärken selbst als Sinus und Kosinus rechnen |
| Belag klingt bei jedem Wiedereinstieg gleich | stumme Schleifen werden angehalten und beginnen von vorn (Virtualisierung „Restart“ ist Vorgabe) | „Play When Silent“ oder zufälliger Startpunkt |
| Schotter klingt wie Getrappel | Einzelsteine im festen oder gleichmäßigen Takt, 4 bis 20 je Sekunde | dichter Teppich, darüber wenige Treffer mit Zufallsabständen und Varianten |
| Schleife wird mit dem Tempo nur lauter | Ereignistakt steckt in der Aufnahme | getrennte Aufnahmen für langsam und schnell, Ereignisse aus dem Weg |
| Innen Matsch oder zu helle Steine | Innenaufnahme doppelt gefiltert oder Außenaufnahme ungefiltert | Filter nur für Außenaufnahmen |
| Hybridmotor bleibt bei 80 bis 100 km/h auf Leerlaufdrehzahl | Batterieanteil wird dauerhaft vom Leistungswunsch abgezogen | Batterie darf nur kurzzeitig stützen, Drehzahl aus Leistung |

Aufbau und Maßstab: `best-practices/gaming/fahrgeraeusche.md`.

## 38. Flackern und Flimmern: bekannte Engine-Fehler mit Ausweg (Recherche 28.12.2026 20:55, UE 5.5 bis 5.9)

Nicht selbst nachgestellt. Alle Ursachen und Einstellungen: `best-practices/gaming/unreal-flackern-und-flimmern.md`. Blitz und Himmelsaufnahme stehen in Abschnitt 13, DLSS-G mit HDR und Instanz-Schlieren in Abschnitt 37.

| Symptom | Ursache | Version | Ausweg | Quelle |
|---|---|---|---|---|
| Laubschatten für ein Bild weg; bewegte Schattenseiten jedes Bild neu | Empfängermaske der Sonne ab Werk an (laut Epic gewollt) | 5.7 bis 5.9 | `r.Shadow.Virtual.UseReceiverMaskDirectional 0`, Schattenkosten nachmessen | [Epic-Mitarbeiter] https://forums.unrealengine.com/t/constant-invalidation-of-vsm-dynamic-shadows-in-5-7-0/2686534 |
| Schatten feiner Geometrie flimmern, auch im Stand | Clipmap-Tiefenbereich zu groß; der Hilfetext von `ZRangeScale` warnt selbst davor | 5.9.0 gelesen | `r.Shadow.Virtual.Clipmap.ZRangeScale 100` (ab Werk 1000) | [Quelltext] `VirtualShadowMapClipmap.cpp:85-90` |
| Scheinwerfer oder Lampen über wehenden Bäumen: Schatten ruckeln, Seitenbedarf steigt | WPO-Netze verwerfen den ganzen Schattenspeicher eines Spot-/Punktlichts | 5.5 bis 5.8, keine Zielversion | Schattenwurf der Lampen aus oder nur in der Nähe | [Tracker, nur Suchauszug] https://issues.unrealengine.com/issue/UE-349990 |
| Instanzen flackern, sobald eine Figur dahinter sichtbar ist (nicht auf AMD) | nicht erklärt | 5.6, 5.7 | Zielversion 5.8; dort gegenprüfen | [Tracker, nur Suchauszug] https://issues.unrealengine.com/issue/UE-360482 |
| Fernes wehendes Nanite-Voxel-Laub schmiert, Lumen „schwimmt“ | Voxel schreiben mit WPO falsche Geschwindigkeit (unbestätigt) | 5.8 | WPO aus dem Material, Wind über Skelett | [Forum] https://forums.unrealengine.com/t/nanite-voxel-clusters-write-incorrect-velocity-for-world-position-offset-materials-causing-tsr-ghosting-and-lumen-swimming/2882090 |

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

## 13. Schlechtwetter: Wolken, Regen, Blitze (28.12.2026 20:47, 5.9.0, aus dem Quelltext gelesen, nicht im Spiel erlebt)

| Symptom | Ursache | Fix |
|---|---|---|
| Schnell ziehende Wolken schlieren oder schmieren | `VolumetricRenderTarget.usf` rückprojiziert nur die Kamera, nicht den Wind | Schnelle Bewegung in weiche Formen legen, Drift höchstens rund 1 px je Bild; `ReprojectionBoxConstraint 1` testen |
| Regenpartikel ziehen Schweife mit DLSS/TSR | dünne durchscheinende Partikel ohne Bewegungsvektoren | Material `Translucency Pass = After Motion Blur` |
| Danach Regen durch Wände und Dächer sichtbar | dieser Durchgang hat keinen Tiefentest (`TranslucentRendering.cpp`, `bDepthTest`) | im Material gegen `SceneDepth` ausblenden |
| Blitz leuchtet im Umgebungslicht nach | Echtzeit-Himmelsaufnahme (9 Bilder) nimmt das Emissive mit | *Reflection Capture Pass Switch* im Wolkenmaterial (ungeprüft) |
| Ganzes Bild pumpt bei Blitzen | Belichtungsautomatik reagiert auf den Blitz | EV für die Blitzdauer festhalten, `High Percent` 80 bis 90 |

## 37. Grafik, DLSS/HDR, Einstellungen, Paketbau: Webrecherche zu 5.9/UE5 (28.12.2026 20:55)

Nur recherchiert, nichts nachgestellt. [Epic]/[NV] amtlich, [F] Forenbericht (unbestätigt), [ABL] eigene Folgerung. Ein 5.9.1 wurde nicht gefunden; Einträge zu 5.9.0 sind damit offen. Zu 5.9 nennt Epic im Release-Thread nur UE-419831 (iOS-Web) und fehlende Launcher-Komponenten; eine Grafikfehlerliste wurde nicht gefunden.

**Kurzcheck**

| Symptom | Ursache | Versionen | Abhilfe | Quelle |
|---|---|---|---|---|
| Netz neu eingelesen, „fertig“ gemeldet, im Spiel nichts anders | Import bleibt nach `delete_asset` still aus, alter Stand wird neu gestempelt | 5.9.0 | MD5 der Quell-FBX in der gespeicherten `.uasset` suchen, sonst HALT | selbst erlebt, Abschnitt 44 |
| Ladebildschirm wartet ewig auf Stoffe | `IsComplete()` wird ungekocht nie wahr | 5.9.0 | zusätzlich `GShaderCompilingManager->IsCompiling()` prüfen | selbst erlebt, Abschnitt 44 |
| Beliebige DLSS-Artefakte, Plugin unsicher | Für 5.9 nur DLSS 8.9.1 **Beta für 5.9 Preview 2**, nicht für Auslieferung | 5.9 | Gegenprobe mit TSR; auf Endfassung warten | [NV] https://developer.nvidia.com/rtx/dlss/get-started |
| HUD verzerrt mit Zwischenbildern | HUDless-Puffer bzw. UI-Alpha fehlt oder passt nicht zur Backbuffer-Größe | alle | `r.Streamline.TagSceneColorWithoutHUD 1`, UI nur über Slate/UMG | [NV] https://github.com/NVIDIA-RTX/Streamline/blob/main/docs/ProgrammingGuideDLSS_G.md |
| Schlieren im Menü, Hänger bei Auflösungs-/Moduswechsel | DLSS-G bleibt an | alle | vorher `r.Streamline.DLSSG.Enable 0` (Menü, Laden, Größenwechsel) | [NV] wie oben |
| Zwischenbilder fallen mit HDR aus oder färben falsch | DLSS-G kann nur HDR10/RGB10, kein scRGB/FP16 | alle | `r.HDR.Display.OutputDevice` 3 oder 4 statt 5/6 [ABL] | [NV] wie oben, [Epic] HDR-Doku |
| HDR-UI ausgewaschen oder zu hell | UI-Komposition | UE4/5 | `r.HDR.UI.CompositeMode 1`, `r.HDR.UI.Level` einstellbar (0,5 bis 2) | [Epic] https://dev.epicgames.com/documentation/unreal-engine/high-dynamic-range-display-output-in-unreal-engine |
| DLSS-Geisterbilder, Flimmern im Dunkeln und in Volumennebel | ungeklärt, von NVIDIA teils nachgestellt | 5.8 mit 8.7.0 | keine amtliche; Vergleich DLAA/TSR, Preset K | [F] https://forums.developer.nvidia.com/t/dlss-for-5-8-has-lots-of-ghosting/375449 |
| Bewegte ISM-Instanzen ziehen Schlieren | `PerInstancePrevTransform` leer, `AddInstances()` füllt es nicht | 5.5.4 belegt | `SetHasPerInstancePrevTransforms(true)` nach dem Setzen, `BatchUpdateInstancesTransforms` | [F] https://forums.unrealengine.com/t/fixed-per-instance-motion-vectors-on-uinstancedstaticmeshcomponent-taa-tsr-ghosting/2766884 |
| Schatten auf Niedrig/Mittel anders als vorher | Sonne nutzt dort jetzt Stochastic PCSS | neu 5.9 | eigene `DefaultScalability.ini` | [Epic] https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes |
| Schalter wirkt nach Umstieg nicht | umbenannt/entfernt: `r.MegaLights.MinSampleWeight` und `.LightAttenuationFalloff` → `r.LightCulling.*`, `r.LumenScene.GPUDrivenUpdate` weg, nur noch `r.Lumen.HardwareRayTracing` | 5.9 | INI/Code durchsuchen | [Epic] Versionshinweise 5.9 |
| RT-Schatten/-Transluzenz plötzlich weg | alte RT-Funktionen hinter `r.RayTracing.….Supported` (ab Werk aus) | 5.9 | passenden `.Supported`-Schalter setzen | [Epic] Versionshinweise 5.9 |
| Materialien mit Global Distance Field in Lumen anders | GDF bei Card-Aufnahme abgeschaltet | 5.9 | Stoffe mit `DistanceFieldApproxAO` u. ä. vergleichen | [Epic] Versionshinweise 5.9 |
| Kontrast von Kamera/Volume weicht ab | neue Volumes und Kameras nutzen „Project Default“-Tonkurve, alte Filmic | 5.9 | Tone-Curve-Feld angleichen | [Epic] Versionshinweise 5.9 |
| Spiegel-Aufnahme flach, ohne indirektes Licht | SceneCapture ohne Lumen/Verlauf | UE5 | GI/Reflexion auf Lumen, `bAlwaysPersistRenderingState` | [F] https://forums.unrealengine.com/t/lumen-and-scenecapture2d-ue5/2711389 |
| Ferner Inhalt fehlt in Spiegelungen | SWRT 200 m; HWRT endet am Culling-Radius | UE5 | `r.LumenScene.FarField 1` + HLOD1, `r.RayTracing.Culling.Radius` = Max Trace Distance | [Epic] https://dev.epicgames.com/documentation/unreal-engine/lumen-technical-details-in-unreal-engine |
| Löcher im Wassernetz | Tiefen-Vorpass für VSM | 5.6/5.7 | `r.Water.SingleLayer.DepthPrepass 0` | [F] https://forums.unrealengine.com/t/vulkan-and-dx12-parity-singlelayerwater-issues/2720975 |
| Durchsichtiges unter Wasser unsichtbar | bekannte Grenze von Single Layer Water | UE5 | maskiert/opak bauen | [F] https://forums.unrealengine.com/t/single-layer-water-issue-translucent-objects-rendered-underwater-do-not-appear/2690239 |
| Sonnenglanz auf Wasser im Schatten | Richtungslicht wird nicht verdeckt | bis 5.7 gemeldet | VSM statt RT-Sonnenschatten | [F] https://forums.unrealengine.com/t/directional-light-not-occluded-in-single-layer-water-material/2232436 |
| Ferne Nanite-Netze ohne Schatten | keine Distanzfeld-Schatten für Nanite hinter VSM | 5.7, UE-365847, Ziel 6.0 | keine amtliche | https://issues.unrealengine.com/issue/UE-365847 |
| Geisterbilder durch Glas hindurch (TSR) | Bewegung hinter Transluzenz | 5.1, UE-176256, Ziel 6.0 | „Output Depth and Velocity“ (stört Tiefenunschärfe) oder „After Motion Blur“ (Aliasing) | https://issues.unrealengine.com/issue/UE-176256 |
| Erstes Auftreten ruckelt, Ding unsichtbar/Standardstoff | PSO-Precaching nicht fertig | UE 5.3+ | `r.PSOPrecache.Validation 2`, `stat PSOPrecache`, Ladebild bis `NumPrecompilesRemaining()==0` | [Epic] https://dev.epicgames.com/documentation/unreal-engine/pso-precaching-for-unreal-engine |
| Im Paket fehlt, was nur per Pfad geladen wird | Cook kennt den Verweis nicht | UE4/5 | „Primary Asset Types to Scan“ / zusätzliche Cook-Ordner | [F] https://forums.unrealengine.com/t/tsoftobjectptr-referenced-assets-not-packaged/445576 |
| Gras/Netz mit WPO hat Löcher oder verschwindet teils | Cluster-Culling mit zu engen Grenzen | UE5 | „Max World Position Offset Displacement“ setzen | [Epic] https://dev.epicgames.com/documentation/unreal-engine/virtual-shadow-maps-in-unreal-engine |
| Dinge fehlen in riesigen Welten | feste Grenze 16 Mio. Instanzen (auch ohne Nanite) | UE5 | Instanzen zählen | [Epic] https://dev.epicgames.com/documentation/unreal-engine/nanite-virtualized-geometry-in-unreal-engine |
| Belichtung pumpt, Editor ≠ Spiel | Adaptionstempo, Randobjekte, EV100-Vorgabe im Viewport | UE5 | Speed senken, Metering Mask, Low 70–80 / High 80–95 % | [Epic] https://dev.epicgames.com/documentation/unreal-engine/auto-exposure-in-unreal-engine |

## 40. Figuren: MetaHuman, Ich-Ansicht, instanzierte Netze (Recherche 28.12.2026 20:53, 5.9.0, nicht selbst erlebt)

1. **Symptom:** Kopf in der Ich-Ansicht ausgeblendet, Kopf- und Haarschatten sowie Spiegelbild fehlen; Haare bleiben nach dem Zurückschalten unsichtbar. **Ursache:** Sichtbarkeit statt Besitzer-Ausblendung geschaltet. **Fix:** zweites Netz als `World Space Representation` bzw. verdeckter Schattenzwilling; nur für den Besitzer ausblenden. **URL:** https://forums.unrealengine.com/t/first-person-inside-head-hide/1965165
2. **Symptom:** Strähnenhaare verhalten sich im First-Person-Rendering falsch. **Ursache:** Grooms werden nicht unterstützt. **Fix:** Haare nur am Körper für Welt und Schatten. **URL:** https://dev.epicgames.com/documentation/unreal-engine/first-person-rendering
3. **Symptom:** MetaHuman-Hals verzerrt bei „Set Leader Pose Component“. **Versionen:** nicht genannt. **Fix:** siehe Thread. **URL:** https://forums.unrealengine.com/t/fix-metahuman-neck-distortion-when-using-set-leader-pose-component/2333883
4. **Symptom:** Absturz bei `InstancedSkinnedMeshComponent` mit Physics Asset. **Versionen:** 5.9. **Fix (laut Meldung):** Bounds Quality auf „Conservative“. **URL:** https://forums.unrealengine.com/t/5-9-instanced-skinned-mesh-astpd-crashes-with-mesh-physics-asset-unless-bounds-quality-is-conservative/2856855
5. **Symptom:** MetaHuman nach Umstieg auf 5.9 um rund 2 cm versetzt oder in älterer Version nicht ladbar. **Ursache:** 5.9 entfernt den +2-cm-Versatz im Basisskelett. **Fix:** neu zusammenbauen, eigene Fuß- und Schuhmaße prüfen. **URL:** https://dev.epicgames.com/documentation/metahuman/metahuman-5-9-upgrade-scenarios-in-unreal-engine
6. **Falle (Lizenz):** GASP und Epics MetaHuman-Kleidung tragen „NoAI“, obwohl sie kostenlos und von Epic sind. **Fix:** je Asset `isAiForbidden` in der Fab Agent API prüfen. **URL:** https://www.fab.com/llms.txt

## 39. Straße: Detailkante fährt vor dem Auto her, Schotter milchig (28.12.2026 20:58, 5.9.0, aus Quelltext und Rechnung, nicht am Bild bestätigt)

- **Symptom:** Ein Streifen mit mehr Einzelheiten baut sich knapp vor der Kamera auf; Kies wirkt als eintönige Fläche, auch auf höchster Stufe.
- **Ursachen:** (a) eigenes Ausblenden nach `max(length(dx),length(dy))` (lange Achse): endet bei `√(s·h/pw)`, oft nach 4 bis 10 m. (b) `r.MaxAnisotropy` auf „Episch“ nur 8. (c) `SampleGrad` im Custom-Knoten ohne Mip-Versatz. (d) Displacement Fade: Schattenlinie an VSM-Clipmap-Grenzen (UE-363206). (e) Werte unter `[SystemSettingsEditor]` fehlen im Spiel.
- **Fix:** Muster als Textur mit `SampleGrad`, sonst `max(kurz, lang/4…8)` mit breitem Band; `r.MaxAnisotropy 16`; Gradienten mit `View.MaterialTextureDerivativeMultiply`; Fade prüfen; Spielwerte unter `[SystemSettings]` oder im Spiel setzen.
- **Quelle:** `best-practices/gaming/unreal-strassen-und-schotter.md` (Engine-Quelltext 5.9.0 und Forenlinks dort).

## 41. Im eigenen Projekt bewiesen: Streifen hinter dem Auto, Starthänger durch Gras (Zucken auf Schotter noch offen) (28.12.2026 22:30, 5.9.0, RTX 5090)

1. **Dunkles, verschliertes Band hinter einem schnellen Wagen.** **Symptom:** Umrisse von Stoßfänger und Träger ziehen als Balken über die Fahrbahn, die Mittellinie bleibt scharf. **Ursache (bewiesen durch Einzelvergleich in 4K, 110 km/h, 20 Bilder/s, ohne Zwischenbilder):** zeitlicher Verlauf im Lumen Screen Probe Gather. Weg mit `r.Lumen.ScreenProbeGather.Temporal 0` oder `...Temporal.ClearHistoryEveryFrame 1`; weiter da mit `...MaxFramesAccumulated 8` und `4`, ohne `ExtraAmbientOcclusion`, ohne `ShortRangeAO.Temporal`, ohne Decals und bei 45 Bildern/s. **Nicht schuld:** DLSS-Zwischenbilder. **Fix (geprüft, 4K):** `r.Lumen.ScreenProbeGather.Temporal.MaxFastUpdateModeAmount 1`, `...FractionOfLightingMovingForFastUpdateMode 0.02`, `...FastUpdateModeUseNeighborhoodClamp 1`; die Glättung von 16 Bildern bleibt, ruhende Szenen rauschen nicht mehr als vorher.
2. **Heller Schleier zuckt im festen Takt auf Schotter (Ich-Sicht im Auto). OFFEN, erste „Bestätigung“ widerrufen (28.12.2026, 23:07).** Verdacht: Staubwolken alle 3 m (4,63 Hz bei 50 km/h). Der erste An/Aus-Vergleich lag auf verschiedenen Streckenabschnitten; mit nur noch 22 % Staub blieben die Messwerte je Abschnitt gleich, der Unterschied kam also von der Strecke. Sauber wiederholt auf demselben Stück: mit und ohne Staub gleich (0,002 bis 0,007 Blenden), Staub ist es NICHT, sondern Licht und Schatten zwischen den Bäumen. **Lehre:** An/Aus-Proben beim Fahren immer auf exakt demselben Streckenstück mit gleicher Uhrzeit fahren.
3. **Spiel hängt beim Start minutenlang bei fast stillstehendem Bild.** **Ursache (bewiesen durch Trennversuche):** `grass.CullDistanceScale` ungleich 1 beim Start, dadurch baut Unreal das Gras der ganzen Karte auf einmal. **Fix:** beim Start 1 lassen, die gewünschte Weite erst nach dem Laden stufenweise setzen.
4. **Bild pumpt alle 0,5 s hell und dunkel, nur in der Spielfassung.** **Wahrscheinlich:** eigene Umschaltung von `r.DepthOfFieldQuality`/`r.MotionBlurQuality` im Halbsekundentakt; nach dem Ausbau weg, Gegenprobe steht aus.
5. **Weltkarte „verschwimmt“ beim Öffnen.** **Ursache (im Quelltext und am Film gefunden):** Zwischenbilder (Frame Generation) liefen bei offener Vollbildkarte weiter, weil nur eine von zwei Karten geprüft wurde. **Fix:** Frame Generation ruhen lassen, solange irgendeine Vollbildoberfläche offen ist.

## 42. Nacht der Einbauten: sechs Fallen mit Ausweg (selbst erlebt, 5.9.0, RTX 5090, Stand 29.12.2026, 02:16 Uhr)
1. **Eigene Werte in `DefaultGame.ini` wirken plötzlich nicht mehr, Arme und Hände am Fahrrad fehlen.** Beim Einfügen eines neuen Abschnitts `[/Script/…]` rutschten die Zeilen darunter in diesen neuen Abschnitt; die Klasse nahm still ihre Vorgaben (falsche Animationsklasse, Augenhöhe, Kopfknochen), kein Fehler im Log. **Ausweg:** neue Abschnitte nur ans Dateiende oder vor eine Abschnittszeile setzen und nach jedem Einbau alle Einträge abschnittsweise mit dem Stand davor vergleichen.
2. **Landschaftsstoff übersetzt nicht mehr: 65 von 64 Texturplätzen (SRV).** Auch gemeinsam genutzte Sampler helfen nicht, die Grenze zählt Texturen. **Ausweg:** neue Maske in einen freien Kanal einer vorhandenen Textur legen oder aus Weltdaten rechnen; vor dem Einbau die Zahl der Texturen im Stoff zählen.
3. **Absturz `MaterialShader.cpp` 2654 („FDepthOnlyPS“ fehlt) beim Umbau vieler Grundstoffe in einem Python-Lauf.** Danach meldet eine Prüfung im selben Takt „Shader-Map nicht vollständig“, obwohl Unreal noch übersetzt. **Ausweg:** je Grundstoff einzeln übersetzen, über mehrere Editor-Takte warten (Frist je Stoff), prüfen, sichern, Fortschritt in eine Datei schreiben und nach einem Abbruch dort weitermachen.
4. **`remove_instances` und Sonderdaten je Instanz (PerInstanceCustomData):** Die Engine führt sie beim Entfernen richtig mit (Quelltext 5.9). Wer den Rückweg selbst baut, muss sie aber mitsichern, sonst fehlen nach dem Wiederherstellen Farbe und Wind.
5. **Große Karte mit Geländeumbau braucht rund 100 GB Arbeitsspeicher.** Andere Hintergrundläufe werden dann beendet. **Ausweg:** Umbau in Stufen mit Sicherung nach jeder Stufe, die Kette an der letzten fertigen Stufe fortsetzen.
6. **Bash-Skript während des Laufs geändert:** Bash liest die Datei stückweise nach und bricht mit „syntax error“ mitten im Ablauf ab. **Ausweg:** laufende Skripte nie ändern, neue Fassung unter neuem Namen.

7. **Schwarzes, zuckendes Gebilde aus riesigen Dreiecken, bleibt in einem festen Kasten.** Es war ein Mückenschwarm: viele winzige Dreiecke in einem Netz, deren Ecken im Netz absichtlich weit verstreut liegen, damit die Ausdehnung (Bounds) stimmt. Der Stoff rechnete ihre Ziellage in World Position Offset aus, zog aber die **Ausgangslage der Ecke nie ab**. **Ausweg:** `Offset = Ziel - PreSkinnedPosition`, auch für gerade ausgeblendete Teile (Ziel 0). (Eine erste Erklärung hier, `floor()` statt `round()` bei UV-Nummern, war falsch und ist gestrichen.) Im Spiel geprüft: Gebilde weg (29.12.2026). **So findet man den Täter sicher:** im Spiel Gruppen abschalten (Tiere, Leute, Verkehr), dann per Python alle Instanzen auf den Bildschirm abbilden, genau die im Fenster ausblenden und zwei Bilder vergleichen.
8. **Verkehr flimmert:** `SetActorLocation(..., ETeleportType::TeleportPhysics)` bei jeder normalen Bewegung setzt die vorige Lage auf die neue, die Bewegungsvektoren sind null, und DLSS/TSR ziehen nach. Teleport nur bei echten Sprüngen melden; bei bewegten Instanzen zusätzlich die vorige Lage übergeben (`SetHasPerInstancePrevTransforms`).
9. **Nachts halb so schnell wie am Tag:** Die Sonne warf auch unter dem Horizont Schatten (nichts zu sehen, in 4K 10 ms), dazu der Mond mit voller Auflösung (13 bis 15 ms). Sonne unter etwa -2 Grad: Schatten aus; Mond: eine Stufe gröber, bei Fahrt mit Scheinwerfern ganz aus. Cockpit nachts 20 auf 31 bis 40 echte Bilder je Sekunde.

**Tempo in 4K, gemessen auf derselben Strecke (echte Bilder je Sekunde, ohne Zwischenbilder):** DLAA 26, DLSS „Qualität“ 39, dazu Sonnenschatten eine halbe Stufe gröber 42 (kaum sichtbar). Drei Spiegel im Cockpit kosten rund 9 ms, auch wenn je Bild nur einer neu gezeichnet wird; ganz angehalten steigt die Fahrt von 30 auf 41 (nur Vergleichswert, keine Lösung). Schatten in den Spiegeln weglassen spart knapp 5 ms, ist auf der Fahrbahn aber sichtbar. Kleinere Spiegelauflösung und kürzere Sicht im Spiegel brachten fast nichts, kürzeres Gras auch nicht. Wirkungslos waren Laub-, Lumen- und Speichervorrat-Schalter (unter 0,5 ms). Bildpaare an 19 Stellen verglichen.

## 43. MetaHuman-Kopf an eigener Figur, Strähnenhaar, Regentropfen, Messfallen (selbst erlebt, 5.9.0, RTX 5090, 29.12.2026, 09:13 Uhr)
1. **Haut kreideweiß, ohne Poren, keine Meldung.** `MI_skin_unified_MH_preset` liest Farbe, Normale und Vertiefung aus den Eingängen „… VT“ (virtuelle Texturen); normale Bilder an „Basecolor“, „Normal“, „Cavity“ bleiben wirkungslos. **Ausweg:** statischer Schalter `Use Virtual Texture` = False (dazu `Use Baked Material` und `Use Animated Maps` = False), oder VT-Bilder an die VT-Eingänge.
2. **Gesichtshaut verschwindet ab Detailstufe 1** (nur Zähne und Haare schweben). `ShowMaterialSection(Stoffplatz, 0, …, Stufe)`: Eine gültige Flächennummer lenkt ab Stufe 1 über `LODMaterialMap` auf den Stoff DIESER Fläche um und blendet damit den falschen aus. **Ausweg:** als Flächennummer immer `INDEX_NONE` übergeben. Jede Figur in ALLEN Stufen ansehen (`r.SkeletalMeshLODBias 1`, `2`).
3. **Feine Haare schweben neben Hals und Kragen.** Der Flaum (`Peachfuzz_M_Thin`) reicht bis auf die Schultern; endet das eigene Kopfnetz am Kragen, hängen diese Strähnen am nächsten Randdreieck in der Luft. **Ausweg:** weglassen oder nur Haarteile binden, deren Wurzeln ganz auf dem eigenen Netz liegen.
4. **Striche am Hals = Wimpern.** `Eyelashes_S_Fine` landete nach der Bindung an einen eigenen Kopf am Hals. **Ausweg:** nach jeder Bindung prüfen, ob die Wurzeln am erwarteten Ort liegen; Wimpernplatten des Netzes benutzen.
5. **`Eyebrows_M_Natural` zeichnet nichts**, auch ohne Bindung und mit dickeren Haaren. `Eyebrows_M_Full`, `_Dense`, `_Messy`, `_FlatThick` funktionieren.
6. **Erste Aufnahme zeigt Haarkarten statt Strähnen**, weil Strähnen und Bilder noch laden: vor dem ersten Bild einige Sekunden warten.
7. **Fallender Regen wie schwarze Striche vor hellem Himmel.** Fest dunkle Farbe als „Silhouette“. **Ausweg:** Tropfen als Anteil des Hintergrunds rechnen (vor Hellem rund 0,7 mal Hintergrund, vor Dunklem Hintergrund plus 0,3), dann stimmen Himmel, nasse Straße und Wald zugleich.
8. **Laufzeittextur bleibt leer:** Ein Klassenfeld `Breite` überdeckte die gleichnamige Konstante im Namensraum, die Textur wurde 0 Punkte breit. Konstanten beim Anlegen mit Namensraum schreiben.
9. **Messfalle Bildschirmfoto:** `HighResShot` und Fotos per Python erzeugen selbst einen Hänger von 330 bis 365 ms. Hänger nie im selben Durchlauf messen, in dem fotografiert wird.
10. **Typname doppelt:** Zwei `struct` gleichen Namens in verschiedenen Kopfdateien fallen erst auf, wenn neue Dateien die Unity-Pakete neu mischen. Neue Namen vorher im ganzen Projekt suchen; der Header-Tool-Lauf (UHT) hält außerdem `FName` und `UName` für denselben Typ.

## 44. Netze neu einlesen, Bereitschaft von Stoffen, Bauskripte, Haarfarbe, Editorlicht (selbst erlebt, 5.9.0, RTX 5090, 29.12.2026, 11:39 Uhr)
1. **Import meldet Erfolg, im Paket steckt der alte Stand.** Symptom: `delete_asset` + `AssetImportTask` für ein Netz, das über eine ini schon benutzt wird, läuft ohne Fehler durch, das Skript stempelt die neue Kennung, im Spiel ist nichts anders. Ursache (belegt am Paket, Mechanik vermutet): Der alte Stand wird von der Platte nachgeladen, das Einlesen bleibt still aus. **Ausweg:** nach dem Speichern die MD5 der Quell-FBX in der `.uasset` suchen (Unreal legt sie in den Importdaten ab) und sonst mit HALT abbrechen; `replace_existing=True`; notfalls Editor zu, Paket an einen Sicherungsort verschieben, Editor neu, leere Karte. Nie nur auf „fertig“ oder die eigene Kennung vertrauen.
2. **`UMaterialInterface::IsComplete()` wird ungekocht nie wahr.** Ein Ladebildschirm, der darauf wartet, läuft in die Zeitgrenze (Unreal übersetzt nur die gerade gebrauchten Varianten). **Ausweg:** `!IsCompiling() && (IsComplete() || !GShaderCompilingManager || !GShaderCompilingManager->IsCompiling())`.
3. **`imports must be at the top level of the script`:** Der Skriptläufer des Editor-MCP lehnt auch ein `import re` mitten in einer Funktion ab, und zwar erst beim Lauf. Vor dem Start mit `ast` alle Importe mit Einrückung suchen.
4. **`got multiple values for argument 'g'`:** Hilfsfunktionen für Custom-Knoten der Art `rechne(code, g, **eingaenge)` scheitern, sobald ein Eingang wie der Parameter heißt. **Ausweg:** `def rechne(code, stellen_, /, **eingaenge)`.
5. **`StaticMaterial.imported_material_slot_name` ist in Python schreibgeschützt.** Keinen neuen Platz anlegen, sondern den gelesenen (Kopie) ändern: `material_interface` und `material_slot_name` setzen, Liste zurückschreiben.
6. **Haarfarbe im Sonnenlicht viel zu hell und zu rot** (Groom, `hairMelanin`/`hairRedness`): Kastanie wird Kupfer, Blond weiß, Brauen glänzen weiß. **Ausweg:** über die Farbstoffdichte umrechnen, d = -ln(1-M), d' = 2,4 d / (1 + 0,35 d), M' = 1 - e^-d', Rot hoch 1,6; Brauen 1,7-fache Dichte und 1,7-fache Rauheit.
7. **Lampen einer Figurenbühne wirken im Freien nicht:** drei Flächenlampen mit zusammen rund 2.500 Lux gehen gegen 60.000 bis 100.000 Lux Sonne unter; „Bewölkt“ und „Abend“ sahen aus wie „Mittag“. **Ausweg:** Uhr und Wetter der Welt umstellen, warten, bis Himmel und Belichtung stehen, danach beides genau zurücksetzen.
8. **Vorschau in Blender ohne echte Spielhaltung führt in die Irre.** Knochenlagen im laufenden Spiel auslesen (`get_socket_transform(…, RTS_COMPONENT)` über alle Knochen) und damit nachstellen, bevor ein Netz als behoben gilt.

## 45. Netze ohne Stoff, Bauskripte in Endlosschleife, Prüfung an der falschen Datei, Partner-KI und private Fotos (selbst erlebt, 5.9.0, RTX 5090, 29.12.2026, 15:47 Uhr)
1. **Eingelesene Netze bleiben grau, obwohl das Skript „alle Stoffplätze geprüft“ meldet.** Symptom: Stoffe sind angelegt, im Paket des Netzes steht trotzdem nur `WorldGridMaterial`. Ursache: Die über `static_materials` geänderte und zurückgeschriebene Liste blieb in diesem Import wirkungslos (Mechanik nicht geklärt; Abschnitt 44, Punkt 5 half hier nicht). **Ausweg:** je Platz `mesh.set_material(i, mi)`, speichern, mit `get_material(i)` zurücklesen und den Stoffnamen zusätzlich in der `.uasset`-Datei suchen.
2. **Prüfe die Datei, nicht den Verweis.** Ein Stoff kann nur ein Verweis auf einen anderen sein; eine Prüfung am Verweis meldet „alt“ oder „neu“ falsch. **Ausweg:** Eltern und Abhängigkeiten lesen, dann am tatsächlich benutzten Paket prüfen.
3. **Bauskript läuft dutzende Male.** `runpy.run_path(…)` als letzter Ausdruck liefert seine Variablen als Ausgabe zurück; steht darin ein Wort wie `TimeoutError`, hält der Aufrufer den Lauf für gescheitert und wiederholt ihn. Folge: Auch die Sicherung des Vorher-Stands wird überschrieben. **Ausweg:** Rückgabewert immer einer Variablen zuweisen, Erfolg an einer eigenen Endmarke erkennen, Sicherungen nie überschreiben.
4. **Im Paket fehlen Teile, die über Pfade in ini- oder Datendateien geladen werden.** **Ausweg:** Pfade aus ini, Datendateien und `TEXT("/Game/…")` sammeln und gegen `+DirectoriesToAlwaysCook` abgleichen, bevor die Spielfassung gebaut wird.
5. **Datenzeile gelöscht, Kamera unter der Erde.** Eine Zeile, die nur wie Zierde aussah (Haltelinie), trug auch den Haltepunkt des Verkehrs. **Ausweg:** vor dem Löschen von Daten im Code nachsehen, wer sie liest; nur die Darstellung abschalten.
6. **Neue Stoffe auf Netzen ohne Eckfarben werden dunkelgrau.** Liest ein Grundstoff Schmutz aus Eckfarben und zweiter UV, steht ohne Maske alles auf „voll“. **Ausweg:** Maske mitliefern oder einen Grundstoff ohne Maske nehmen.
7. **Partner-KI öffnet private Fotos.** Ein Ordner mit Aufnahmen des Besitzers lag unter den Vergleichsbildern und war nirgends gesperrt. **Ausweg:** Sperre in jede `AGENTS.md` (Vorlagen in `Werkzeuge/unreal-agentenmanager/vorlagen`), private Bilder gar nicht erst im Projekt ablegen.
