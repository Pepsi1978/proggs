# Unreal: per Skript regelbare Welt (PCG, Landscape Edit Layers, Himmel, Rücknahme)

**Stand:** 25.12.2026 15:35 · **Gültig für:** Unreal Engine 5.8/5.9. Reine Webrecherche, im Editor nicht getestet.

**Kennzeichen:** [B] Primärquelle Epic · [F] Forum · [D] Drittquelle · [A] eigene Ableitung, vor Verlass testen.

## Kurzcheck

- **Eine Parameterdatei ist die Wahrheit** (Dichten, Seeds, Hügelstärke, Nebel, Wind, Wasserstand). Ein wiederholbares Skript wendet nur Geändertes an. Rücknahme = vorherige Datei erneut anwenden.
- **PCG aus Python** nur über `ExecuteGraphInstance`, asynchron abwarten, `Error` und `Value` prüfen. Parameter über `PCGGraphParametersHelpers`.
- **Ein PCG-Volume je Thema** mit eigenem festem Seed.
- **Stabile Dichte:** fest mit Höchstdichte sampeln, je Punkt Zufallswert 0..1 aus der Position, dann `Wert < Dichte` filtern. Geringere Dichten sind so Teilmengen.
- **„Mehr oder weniger Hügel“** = Alpha eines eigenen Landscape Edit Layers, die Basis bleibt unberührt.
- **GPU-PCG** nur für Gras und Kleinzeug zur Laufzeit: keine Kollision, kein Raytracing, nicht speicherbar.
- **Level Snapshots** erfassen kein Landscape. Nicht jede Editor-Aktion ist rückgängig machbar. Vor Umbauten committen.
- **Kleine Karten** (bis etwa 2 × 2 km) ohne Streaming betreiben.
- **MegaLights** nur für viele kleine Lichter: kein Wasser, keine Wolken, Sonne über Virtual Shadow Maps.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`, Abschnitt 6. Kurzfassung der Regeln: `unreal-engine.md`, Abschnitt 6.

## 1. Befunde

### 1. PCG
**Reife**
- PCG-Framework seit 5.7 "Production-Ready" (nur Suchauszug, Seite antwortete mit 403). [B] https://www.unrealengine.com/news/unreal-engine-5-7-is-now-available
- 5.8 bringt nicht-destruktive Handbearbeitung erzeugter Inhalte. [B] https://forums.unrealengine.com/t/unreal-engine-5-8-released/2729274
- GPU-Verarbeitung: "Beta". GPU-Static-Mesh-Spawner: "Experimental". GPU-Instanzen werden nicht gespeichert; keine Kollision, keine Navigation, kein Ray Tracing, kein HLOD; nur wenige Knoten laufen auf der GPU; Hauptzweck Laufzeit-Erzeugung. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/using-pcg-with-gpu-processing-in-unreal-engine

**Parameter und Instanzen**
- Graph-Parameter sind überschreibbare Werte; Graph-Instanzen funktionieren ähnlich wie Materialinstanzen. [B] https://dev.epicgames.com/documentation/unreal-engine/procedural-content-generation-overview-for-unreal-engine
- Python: `PCGGraphParametersHelpers.set_float_parameter(graph_interface, name, value)` und weitere Typen, dazu `get_*_parameter`, `is_overridden` (Seite 5.7). Dass man die Graph-Instanz übergibt, ist nur aus der Vererbung abgeleitet. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/PCGGraphParametersHelpers?application_version=5.7
- PCGToolset (liegt im Plugin-Ordner `Experimental/Toolsets`): `SetGraphInstanceParams(APCGVolume, JSON)`, `ResetGraphInstanceParams`, `SpawnGraphInstance`, `ListGraphInstances`, `ExecuteGraphInstance`, `WaitForGraphInstance`. [B] https://dev.epicgames.com/documentation/unreal-engine/API/Plugins/PCGToolset/UPCGToolset

**Neuerzeugung per Skript**
- Wörtlich: "To generate PCG content from Python, use ExecuteGraphInstance with an execution source. The Generate and GenerateLocal functions on PCGComponent are not available from Python." [B] https://dev.epicgames.com/documentation/unreal-engine/scripting-the-unreal-editor-using-python
- `ExecuteGraphInstance` ist asynchron: Editor muss weiter ticken, danach `Error` und `Value` prüfen; Fehler, wenn die Quelle schon erzeugt. [B] https://dev.epicgames.com/documentation/unreal-engine/API/Plugins/PCGToolset/UPCGToolset/ExecuteGraphInstance

**Stabile Zufallswerte**
- Surface Sampler arbeitet in regelmäßigem Raster; Zellgröße = Point Extents * (1 + Looseness); "Points Per Square Meter: Computes the ratio of kept cells". [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/procedural-content-generation-framework-node-reference-in-unreal-engine
- "Mutate Seed" bildet den Seed je Punkt aus Position, vorherigem Seed, Knoten-Seed und Komponenten-Seed. Transform Points hat "Recompute Seed" (Seed nach neuer Weltposition). [B] gleiche URL
- Der Komponenten-Seed ändert das Zufallsergebnis. [B] https://dev.epicgames.com/documentation/unreal-engine/procedural-content-generation-overview-for-unreal-engine
- Keine Epic-Aussage gefunden, dass bei geringerer Dichte die verbleibenden Punkte exakt gleich bleiben.

**Handplatzierte Ausnahmen**
- Knoten "Difference" und "Get Actor Data" (mit Actor-Filter) sind dokumentiert, damit lassen sich Ausschlusszonen bauen. [B] Node-Referenz (URL oben)
- 5.8-Handbearbeitung: laut Drittquelle als persistentes Delta, das nach Neuerzeugung erneut angewandt wird; Verfahren zur Zuordnung nicht beschrieben, kleiner Parameterwechsel erhält eher als ein Reseed. Die Epic-Seiten dazu waren leer. [D] https://www.strayspark.studio/blog/ue5-8-pcg-manual-artist-edits

### 2. Hügel / Gelände
**Landscape Edit Layers (Python)**
- Edit Layers sind bei neuen Landschaften automatisch aktiv; Spline- und Patch-Layer sind rein prozedural. [B] https://dev.epicgames.com/documentation/unreal-engine/landscape-edit-layers-in-unreal-engine
- 5.9 `unreal.Landscape`: `create_edit_layer(name, edit_layer_class)`, `delete_edit_layer`, `get_edit_layer(name)`, `get_edit_layers()`, `reorder_edit_layer`, `force_layers_full_update()`. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/Landscape?application_version=5.9
- 5.9 `LandscapeEditLayerBase`: `set_visible`, `set_alpha_for_target_type(type, value, modify=True)`, `set_locked`, Eigenschaften `heightmap_alpha`, `weightmap_alpha`, `visible`. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/LandscapeEditLayerBase?application_version=5.9
- 5.9 `LandscapeEditorSubsystem` (Experimental): `create_landscape`, `get_landscapes`, `get_landscape_resolution`, `get_heightmap_data` / `set_heightmap_data(landscape, edit_layer_name, heights)`, `import_heightmap_from_file` / `export_heightmap_to_file`, dasselbe für Weightmaps. Höhen in Welt-cm, Index = Y*ResX + X; leerer Layername = zusammengeführtes Ergebnis (bei get/export). [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/LandscapeEditorSubsystem?application_version=5.9 und Release Notes 5.9
- `LandscapeProxy`: `landscape_import_heightmap_from_render_target(rt, import_height_from_rg_channel, edit_layer_index)`, `editor_apply_spline(...)` (Seite 5.7). [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/LandscapeProxy?application_version=5.7

**Landscape Patches**
- Komponenten auf beliebigen Actors, wirken im Patch-Edit-Layer; Blend-Modi Alpha/Additive/Min/Max, Priorität; nach Änderung `RequestLandscapeUpdate`; direkt nach dem Deaktivieren gelesene Daten können veraltet sein. Die Seite nennt keinen Reifegrad und kein Python. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/landscape-patch-system
- Python 5.7: `LandscapeCircleHeightPatch` Eigenschaften `radius`, `falloff` (per `set_editor_property`); `LandscapeTexturePatch` mit `get_height_render_target`, `set_blend_mode`, `set_falloff`, `priority`, `is_enabled`. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/LandscapeCircleHeightPatch?application_version=5.7 , https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/LandscapeTexturePatch?application_version=5.7

**Mesh Terrain**
- "Experimental" (auch 5.9-Doku), verlangt World-Partition-Level, nicht-destruktive Modifier; für PIE/Cook müssen kompilierte Sektionen erzeugt werden; Umwandlung eines vorhandenen Landscape nicht dokumentiert; Python-API nicht gefunden. [B] https://dev.epicgames.com/documentation/unreal-engine/crafting-mesh-terrain-in-unreal-engine , https://dev.epicgames.com/documentation/unreal-engine/accessing-mesh-terrain-in-unreal-engine

**Geschwindigkeit:** keine belastbaren Messwerte für Skript-Höhenänderungen gefunden.

### 3. Vegetation
- Nanite Foliage: "Experimental", Projekteinstellung aktivieren + Neustart. Dynamic Wind ebenfalls experimentell; Wind nur global gerichtet, keine Spieler-Kollision; Skelett-Winddaten per JSON; ca. 0,1 ms GPU je 100.000 bewegte Knochen; `Animation Min Screen Size` und Abschalten ferner Animation gegen VSM-Kosten. [B] https://dev.epicgames.com/documentation/unreal-engine/nanite-foliage
- 5.9: kraftbasierte Windsimulation je Instanz (`DynamicWind.Mode` 0/1), Plugin experimentell; mehr Blueprint/Python-Import. [B] 5.9 Release Notes
- Procedural Vegetation Editor: "PVE is experimental"; 5.7-Assets nicht mit 5.8 kompatibel; Ausgabe Nanite + Dynamic-Wind-Daten. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/procedural-vegetation-editor-in-unreal-engine
- Leistung: nur 5.7-Test auf RTX 4070, 1080p, 2x2 km, 180.000 Instanzen: 24,3 ms, nach Optimierung 14,2 ms (Cull-Distanzen größter Hebel). Werbliche Quelle, ein Testlauf. [D] https://www.strayspark.studio/blog/nanite-foliage-procedural-placement-performance-guide-ue57
- RTX 5090 / 4K / Lumen / MegaLights / DLSS mit UE-Wald: kein passender Test gefunden.
- MegaLights: seit 5.8 "Production-Ready" [B] https://forums.unrealengine.com/t/unreal-engine-5-8-released/2729274 ; braucht Hardware-Raytracing, Richtungslicht standardmäßig aus (`r.MegaLights.DirectionalLights 1`), Epic empfiehlt für starke Sonne Deferred + VSM; "Water, Clouds, Heterogenous Volumes and Local Volumetrics aren't supported"; Alpha-Masken möglichst vermeiden. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/megalights-in-unreal-engine
- DLSS: Plugin DLSS 4.5 für 5.8 verfügbar, für "5.9 (Preview 2)" als Beta gelistet (Seite evtl. veraltet). https://developer.nvidia.com/rtx/dlss

### 4. See
- Water-Plugin: in 5.9.0 offiziell Version 0.1, `IsExperimentalVersion: true`, `EnabledByDefault: false` (berichtigt 29.12.2026, Quelltext 5.9.0: Water.uplugin:4,13,15); in Drittverzeichnis für 5.8 ebenso als v0.1 „Experimental“ geführt [D] https://unrealdirective.com/resources/engine-plugins/water/ ; die gelesenen Epic-Doku-Seiten nennen keinen Status.
- Braucht Landscape mit Edit Layers (für Geländeverformung) und eine Water Zone. Unterwasser-Postprocess je Water Body, benötigt "Generate Collision". [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/water-system-in-unreal-engine , https://dev.epicgames.com/documentation/unreal-engine/water-body-actors-in-unreal-engine
- Single Layer Water: günstiges Ein-Schicht-Modell (Streuung, Absorption, Brechung, Reflexion), Blend Opaque/Masked; Unterwasser nur eingeschränkt, keine projizierten Kaustiken. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/single-layer-water-shading-model-in-unreal-engine

### 5. Himmel / Nebel / Licht
- Sky Atmosphere: Directional Light mit "Atmosphere Sun Light" (Index 0 Sonne, 1 Mond); Beispielkarte TimeOfDay_Default. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/sky-atmosphere-component-in-unreal-engine
- Volumetric Cloud: für dynamische Tageszeit mit Sky Light Real Time Capture (12 Zustände mit variablem `r.SkyLight.RealTimeReflectionCapture.TimeSlice.SkyCloudCubeFacePerFrame` [1..6], Vorgabe 2; „9 Frames“ ist veraltete Doku-Pauschale; berichtigt 29.12.2026, Quelltext 5.9.0: ReflectionEnvironmentRealTimeCapture.cpp:53-57,1324-1339). [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/volumetric-cloud-component-in-unreal-engine
- Exponential Height Fog: zwei Farben (sonnenzu-/abgewandt), Volumetric Fog ohne Start Distance / Max Opacity / Cutoff. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/exponential-height-fog-in-unreal-engine
- Ultra Dynamic Sky: kostenpflichtig, beim Abruf 46,69 EUR ohne Steuern (Lizenzstufen nicht lesbar); Time of Day als eine Variable, Ultra Dynamic Weather enthalten; 5.8/5.9-Unterstützung nicht belegt. https://www.fab.com/listings/84fda27a-c79f-49c9-8458-82401fb37cfb

### 6. Rücknahme und Sicherung
- `unreal.ScopedEditorTransaction(desc)` mit `cancel()`. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/ScopedEditorTransaction?application_version=5.8
- "not every editor operation is undoable"; nur was auch in der UI rückgängig geht. [B] https://dev.epicgames.com/documentation/unreal-engine/scripting-the-unreal-editor-using-python
- Ob PCG-Erzeugung per `ExecuteGraphInstance` und `set_heightmap_data` sauber im Undo landen: nicht dokumentiert. Fehlerberichte zu PCG-Undo siehe Bug-Almanach, Abschnitt 6.
- Level Snapshots erfassen Actors/Komponenten, aber NICHT Landscape und keine Asset-Inhalte; PCG wird nicht erwähnt. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/level-snapshots-in-unreal-engine
- One File Per Actor: eigene Datei je Actor, Standard bei World Partition; Changelists nur mit Perforce. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/one-file-per-actor-in-unreal-engine
- Lore (Epics Open-Source-Versionsverwaltung), Plugin in 5.9 "Experimental". [B] https://forums.unrealengine.com/t/unreal-engine-5-9-released ; "noch vor 1.0" [D, Wettbewerber] https://www.diversion.dev/blog/urc-vs-diversion
- Git LFS für kleine Teams üblich, Perforce für große; Diversion als Cloud-Option (Herstellerquelle). [D] https://www.anchorpoint.app/blog/git-with-unreal-engine-5 , https://www.diversion.dev/blog/how-to-handle-merge-conflicts-in-unreal-engine-5

### 7. World Partition und Vorlage
- "Adding World Partition to small levels where level streaming is not needed may add additional performance costs." First/Third Person nutzen World Partition mit standardmäßig ausgeschaltetem Streaming; neue Karten sonst standardmäßig ohne WP; Zellgröße 12.800 cm, Ladeweite 25.600 cm; Warnschwelle `wp.Editor.WorldExtentToEnableStreaming` 400.000 cm. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/world-partition-in-unreal-engine

## 2. Empfohlener Aufbau [A, soweit oben nicht belegt]

1. **Engine 5.9** (neueste Hotfix-Stufe), weil nur dafür die Python-Funktionen für Edit Layers belegt sind und der PCG-Undo-Fehler laut Forum dort behoben ist. 5.9.0 ist frisch: vorher DLSS- und ggf. Ultra-Dynamic-Sky-Verfügbarkeit (UDS) prüfen.
2. **Vorlage Third Person** (oder First Person), World Partition belassen; bei 2x2 km Streaming aus. Bei 4x4 km messen und erst bei Bedarf Streaming einschalten (Skripte sehen dann vermutlich nur Geladenes, testen).
3. **Gelände: klassisches Landscape + Edit Layers**, kein Mesh Terrain. Layer: `Basis` (Hand), `Huegel` (nur Skript: `set_heightmap_data`), `Patches` (lokale Kuppen/Uferformen), Wasser. "Mehr/weniger Hügel" = `set_alpha_for_target_type` auf `Huegel` (eine Zahl, Basis bleibt unberührt). Neue Hügelform = Heightmap aus festem Seed neu schreiben. Vorher prüfen, ob die Werte je Layer als Delta oder absolut wirken.
4. **Ein PCG-Volume je Thema** (Bäume, Unterwuchs, Steine), je eigene Graph-Instanz und eigener fester Seed, damit eine Änderung nur ihr Thema neu erzeugt. Reihenfolge bei gemeinsamem Graph: nacheinander ausführen.
5. **Stabile Dichte:** Kandidaten einmal mit fester Maximaldichte sampeln (Extents, Looseness, Seed nie ändern), je Punkt einen Zufallswert 0..1 aus Seed/XY bilden, dann Attribute Filter `Wert < Dichte`. So sind geringere Dichten Teilmengen. Abstandsprüfung (Self Pruning) VOR dem Dichtefilter. Zufallswert VOR der Höhenprojektion bilden, sonst könnte eine Hügeländerung (Z) die Seeds ändern. Beides zwingend testen: Punktliste exportieren und vergleichen.
6. **Ausnahmen:** (a) eigene Actors mit Tag außerhalb von PCG, (b) Ausschlussvolumen/-splines per Get Actor Data + Difference, (c) 5.8-Handbearbeitung nur für Einzelfälle, bis ihre Haltbarkeit selbst getestet ist.
7. **GPU-Erzeugung** höchstens für Gras/Kleinzeug zur Laufzeit; Bäume und Steine auf CPU (speicherbar, Kollision, Ray Tracing).
8. **Vegetation:** Start mit Nanite Static/Skeletal Assets, Nanite Foliage + Dynamic Wind nur als bewusst experimentellen Versuch in einer Testkarte; Asset-Austausch über die Mesh-Liste des Spawners.
9. **See:** Water-Plugin (Lake) für Ufer und Unterwasser; wenn es Probleme macht, Rückfall auf eigene Mesh-Fläche mit Single Layer Water. MegaLights unterstützt Wasser nicht.
10. **Licht:** Sonne mit Lumen + VSM; MegaLights nur für viele kleine Lichter. Himmel mit Engine-Bordmitteln (Sky Atmosphere, Cloud, Height Fog, Sky Light Real Time Capture); Parameter `tageszeit`, `wetter`, `nebel` von Anfang an in der Parameterdatei, UDS später als Option.
11. **Parameterdatei als Wahrheit:** `welt.json` (Dichten, Seeds, Hügel-Alpha, Nebel, Licht, Wind, Wasserstand) in Git; ein idempotentes Python-Skript wendet nur geänderte Schlüssel an, protokolliert den Verlauf, klammert Actor-Eigenschaften in `ScopedEditorTransaction`. Rücknahme = vorherige JSON erneut anwenden (unabhängig vom Editor-Undo). PCG nacheinander, asynchron abwarten, `Error`/`Value` prüfen.
12. **Sicherung:** Git LFS (allein/klein) oder Perforce; vor größeren Umbauten Commit/Tag (schließt Landscape ein, Level Snapshots nicht). Lore vorerst nicht als einzige Sicherung.
13. **Steuerung des offenen Editors:** Python-Konsole/Skriptdatei, Python Remote Execution (Projekteinstellung) oder Unreal MCP (Experimental). https://dev.epicgames.com/documentation/en-us/unreal-engine/python-settings-in-the-unreal-engine-project-settings

**Erfahrung und Widersprüche:**
- **See:** Punkt 9 empfiehlt zuerst das Water-Plugin. Die spätere Quelltextprüfung rät bei großen, inselreichen Seen zur eigenen Fläche mit Single Layer Water (`naturwelt-see-wasser-und-wellen.md`, 3.4).
- **Sonne und Tageslauf:** Zahlen und Bausteine stehen in `naturwelt-wetter-licht-himmel.md`.
- **Transaktionen:** `ScopedEditorTransaction` macht Kleines rückgängig, große Bauten lassen damit den Speicher wachsen (`unreal-weltbau-leistung-und-stabilitaet.md`, 7.4).
- **Dichte:** Dichteregler lassen sich auch ohne PCG lösen, über vorbereitete Instanzstufen mit Sichtbarkeit. Das wirkt sofort und ist exakt zurücknehmbar, versteckte Stufen kosten aber Speicher.

## 3. Offen

- Kein Beleg, dass Dichteänderung am Surface Sampler die übrigen Punkte unverändert lässt; Determinismus von Attribute Noise nicht dokumentiert.
- Ob Seeds nach Höhenänderung der Landschaft stabil bleiben.
- Dauer von `set_heightmap_data`, Import, Layer-Alpha-Wechsel und PCG-Neuerzeugung bei 2x2/4x4 km.
- Ob PCG-Volumes nach Landscape-Änderung per Skript automatisch neu erzeugen.
- Semantik von `set_heightmap_data` auf Nicht-Basis-Layern; Undo-Verhalten davon.
- Ob `create_edit_layer`/`LandscapeEditorSubsystem` auch in 5.8 existieren.
- `unreal.PCGComponent`-Methodenliste (Seite leer); `RequestLandscapeUpdate` in Python nicht gefunden.
- Epic-Doku zu PCG Data Overrides / Manual Editing (Seiten leer), Haltbarkeit der Handbearbeitung.
- Offizieller Status des Water-Plugins in 5.9: geklärt — Version 0.1, `IsExperimentalVersion: true`, `EnabledByDefault: false` (berichtigt 29.12.2026, Quelltext 5.9.0: Water.uplugin:4,13,15).
- Day-Sequence-Plugin (Seite leer).
- UDS: Lizenzstufen, 5.8/5.9-Unterstützung.
- Leistung RTX 5090, 4K, Lumen/MegaLights/DLSS mit Wald; finales DLSS-Plugin für 5.9.
- Epic-Release-Notes 5.8 waren per Abruf nicht lesbar (leere Seite); 5.9-Notes nur per Modellauszug bis ca. Zeichen 200.000 von 218.845.

## Quellen

Links stehen an den Aussagen.
