# Unreal: 3D-Boden mit Nanite-Verschiebung, Bodenstreu und Massenwald

**Stand:** 25.12.2026 15:35 · **Gültig für:** Unreal Engine 5.9.0 (Windows, DX12, SM6), Naturwelten bis rund 100 km².
**Herkunft:** Engine-Quelltext 5.9.0, Epic-Doku, Foren. Die Berichte entstanden vor dem Einbau; inzwischen im Editor Erlebtes steht in `unreal-engine.md` (Abschnitt 8) und im Bug-Almanach.

**Kennzeichen:** [Q] im Engine-Quelltext geprüft · [B] Epic-Doku, Forum oder Fachtext gelesen · [S] nur Suchauszug · [A] abgeleitet, ungetestet.
Abkürzungen: `RT/` = `Engine/Source/Runtime/`, `ED/` = `Engine/Source/Editor/`, `SH/` = `Engine/Shaders/`, `PL/` = `Engine/Plugins/`.

## Kurzcheck

- **Eine durchgehende Bodenfläche** mit Nanite-Displacement statt aneinandergelegter Scans; drei Maßstäbe: Makro (20 bis 500 m, andere Scans), Meso (0,3 bis 5 m, Verschiebung), Mikro (unter 0,3 m, Normalen und echte Streu).
- **Displacement-Stärke durch die Z-Skalierung teilen** (bei 64 also 64-mal kleiner) und mit einer Konstante eichen: 1,0 bei Magnitude 1 hebt um Z-Skalierung in cm.
- **Kollision, Raytracing und Landscape Grass kennen die Verschiebung nicht.** Hub klein halten (unter 10 bis 12 cm), überwiegend nach oben, dieselbe Höhe beim Aufsetzen mitrechnen.
- **Custom-HLSL unter Nanite:** `PIXELSHADER` ist 0, `COMPUTE_SHADED` 1; im Displacement nur `SampleLevel` mit fester Mip; Weltposition ohne Verschiebung nehmen.
- **Bodenstreu weltweit:** Landscape Grass Types statt gespeicherter Instanzen (5·10⁸ Instanzen wären 64 GB).
- **`GrassDensity` zählt je 100 m²:** 1 Teil/m² = 100.
- **Ringe:** Kleinteile 18/m² bis 30 m, Moos und Gras 5/m² bis 70 m, Zwergsträucher 1,5/m² bis 140 m.
- **Schatten sind der teuerste Posten:** Kleinteile nur mit Contact Shadow; `ShadowCacheInvalidationBehavior=Rigid` nur für wirklich starre Objekte ohne WPO/Wind — bewegte Bäume/WPO-Pflanzen brauchen `AUTO` (sonst springende Schatten) oder WPO-Abschaltdistanz (berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 13).
- **Große Landscape-Komponenten:** `grass.MaxInstancesPerComponent=16384`.
- **Massenbäume:** alle `InstancedSkinnedMeshComponent` mit demselben `DynamicWindData` und möglichst wenige Bauteile, sonst läuft der 22-Bit-Skinning-Puffer voll.
- **Gegen Kachelung:** Hex-Mischung, 2 bis 3 Scans je Bodenart, 5 Varianten je Streuteil, Häufung statt Gleichverteilung.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-waldboden-und-vegetation-schweden.md` (Mengen je m²), `unreal-weltbau-leistung-und-stabilitaet.md`, `spielfigur-unreal.md` (Kollisionsteppich).

## 1. Aufbau des Bodens in drei Maßstäben

### 1.1 Belegt

- **Sichtbare Kachelung:** Mikkelsen, „Practical Real-Time Hex-Tiling“ (JCGT 2022): drei Proben je Fläche, varianzerhaltende Mischung, Originaltextur bleibt nutzbar; Kosten sind die drei Proben je Karte [B]. Activision (SIGGRAPH 2023): Zufallsdrehung je Vertex gegen Wiederholung und eine zweite, stark vergrößerte Abtastung („Vista UVs“) für die Ferne, mit Überblendung nach Abstand; mit Virtual Texturing schwierig [B].
- **Nanite-Landscape:** Material-Displacement wirkt nur bei aktuellen Nanite-Daten [B]. Ein Forenbericht meldet, dass Skalieren im Materialgraphen Geisterartefakte macht; Stärke über `magnitude` regeln [S]. Kollision, Raytracing und Landscape Grass kennen die Verschiebung nicht [Q].
- **Bewegte oder verschobene Flächen** (WPO, PDO, Skinning, Tessellierung) machen Schattenseiten je Bild ungültig; Gras besser mit Contact Shadows [B].
- **Laub in Lumen:** `r.Lumen.Reflections.MaxRoughnessToTraceForFoliage 0` spart viel bei wenig sichtbarem Verlust; Gras in Raytracing unsichtbar schalten [B].

### 1.2 Regeln [A]

| Maßstab | Größe | Mittel | Steuerung |
|---|---|---|---|
| Makro | 20 bis 500 m | Wechsel zwischen **verschiedenen Scans** derselben Familie (kein Umfärben) | Geodaten: Baumkarte, Nässe (Höhe über Seespiegel), Neigung, Fels |
| Meso | 0,3 bis 5 m | Nanite-Verschiebung: Moospolster, Wurzelrücken, Felsstufen, Mulden | Höhenkarten der Scans plus Geländerelief |
| Mikro | unter 0,3 m | Normalen desselben Scans plus echte Streuteile | Landscape Grass in Ringen |

- **Höhenüberblendung:** je Schicht `a = Höhe + Gewicht`, Schwelle `max(a) - Breite`, Anteil `max(a - Schwelle, 0)`, normieren. Breite je Paar (Nadeln zu Moos weich, Fels zu Moos schärfer). Gewichte aus Ursachenkarten, die Grenze bricht die Höhenkarte.
- **Fels:** geschliffene und schroffe Formen gemischt brauchen **echte Felsnetze** für Bruchkanten; reine Höhenverschiebung kann keine Überhänge und scharfen Abrisse.
- **Verschiebung:** Hub klein, überwiegend nach oben, mit Ausblendung in der Ferne; dieselbe Höhenformel beim Aufsetzen rechnen.
- **Streudichte in Ringen** (Startwerte, bei beobachteten rund 9 Zapfen je m²): bis 15 m alles (Zapfen, Zweige, Rinde, Nadelbüschel, Blaubeere); bis 40 m ab 10 cm Größe; bis 100 m nur Büsche, Gras, Totholz; dahinter trägt allein die Bodenfarbe. Bei 9 Zapfen je m² sind das im 15-m-Kreis schon rund 6.400 Zapfen; deshalb Zapfen nur unter Kiefern, gehäuft und fleckig statt gleichmäßig.
- **Aufhebbares** (Zapfen, Äste, Steine) nicht als zweite Instanzwelt speichern: Grass-Instanz beim Aufheben durch ein eigenes Objekt ersetzen, oder im engen Spielbereich eigene Instanzlisten führen.
- **Übergang Baum zu Boden:** Wurzelanlauf-Scan, Bodenwölbung im Relief, Nadelkreis nach Kronenradius (unregelmäßig), darunter Gras ausdünnen (dichte Fichte: fast keins), Moos auf der schattigen Seite, ein bis drei Äste am Fuß.
- **Übergang Fels zu Boden:** Fels tief genug versenken und am Saum Moos und Nadeln streuen, nicht mit Pixel Depth Offset blenden (kostet Schatten-Zwischenspeicher).
- **Gegen Wiederholung:** Hex-Mischung, je Bodenart mindestens 2 bis 3 Scans, Streuteile mit mindestens 5 Varianten, zufällige Drehung und Größe, Häufung statt Gleichverteilung. Prüfung: Draufsicht aus 3, 30 und 300 m; im Autokorrelationsbild darf keine Spitze im Kachelabstand stehen.

## 2. Nanite-Landscape mit echter Verschiebung

### 2.1 Was sonst sicher schiefgeht

1. Unter Nanite ist `PIXELSHADER` = 0. Ein `#else` mit festem Gradienten läuft dann in jedem Pixel, der Boden wird matschig (bei 8K etwa Mip 6). [Q] [A]
2. Die Stärke wird mit der Landscape-Skalierung multipliziert. Vorgabe 4,0 ergäbe bei Z-Skalierung 64 flach 256 cm. [Q] [B]
3. `r.Nanite.AllowTessellation` gibt es in 5.9 nicht, obwohl Doku und Foren sie nennen. Die Zeile wirkt nicht. [Q]
4. Kollision und Hardware-Raytracing sehen die Verschiebung nicht. [Q]
5. Ohne neu gebaute Nanite-Daten sieht man nichts. Gebaut wird beim normalen Speichern. [Q] [B]

Keine Änderung an `DefaultEngine.ini` nötig, wenn DX12 und `PCD3D_SM6` gesetzt sind. Wichtige Variablen:

| Name | Vorgabe | Bedeutung | Beleg |
|---|---|---|---|
| `r.Nanite.ProjectEnabled` | an | Nanite im Projekt | [Q] `RT/RenderCore/Private/RenderUtils.cpp:1469` |
| `r.Nanite.Tessellation` | 1 | Laufzeit-Tessellierung | [Q] `RT/Renderer/Private/Nanite/NaniteCullRaster.cpp:97-105` |
| `r.Nanite.ProgrammableRaster`, `r.Nanite.ComputeRasterization` | 1 | beide Voraussetzung | [Q] `RenderUtils.cpp:1600-1611` |
| `r.Nanite.DicingRate` | 2.0 | Kantenlänge der Mikrodreiecke in Pixeln | [Q] `NaniteCullRaster.cpp:151-155` |
| `r.Nanite.MaxPixelsPerEdge` | 1.0 | Nanite-LOD-Ziel | [Q] `NaniteCullRaster.cpp:137-142` |
| `r.Shadow.Virtual.Nanite.AllowTessellationDirectional` / `...Local` | 1 / 1 | Verschiebung in VSM | [Q] `RT/Renderer/Private/VirtualShadowMaps/VirtualShadowMapArray.cpp:251-273` |
| `landscape.RenderNanite` | 1 | Nanite-Landscape rendern | [Q] `RT/Landscape/Private/Landscape.cpp:277` |
| `landscape.Nanite.LiveRebuildOnModification` | 0 | sofortiger Neubau (nur World Partition), Epic rät ab | [Q] `LandscapeSubsystem.cpp:85-90`, [B] Doku |

### 2.2 Material und Landscape per Python

Namen: `bEnableTessellation` wird `enable_tessellation`, `DisplacementScaling` wird `displacement_scaling`
(Felder `magnitude` Vorgabe 4.0, `center` Vorgabe 0.5), `bEnableDisplacementFade` wird `enable_displacement_fade`,
`DisplacementFadeRange` wird `displacement_fade_range` (`start_size_pixels` 4, `end_size_pixels` 1).
Der Eingang heißt `unreal.MaterialProperty.MP_DISPLACEMENT`.
[Q] `RT/Engine/Public/Materials/Material.h:505-508, 589-593`, `RT/Engine/Classes/Engine/EngineTypes.h:3473-3540`,
`RT/Engine/Public/SceneTypes.h:147-182`, `ED/MaterialEditor/Private/MaterialEditingLibrary.cpp:1170`

Ohne `enable_tessellation` wird der Displacement-Eingang beim Übersetzen verworfen.
[Q] `RT/Engine/Private/Materials/HLSLMaterialTranslator.cpp:1748-1751`.
Der Wert wird auf 0..1 gekappt. [Q] `SH/Private/MaterialTemplate.ush:3846-3851`.
Welt-Verschiebung = `(Wert - Center) * Magnitude * Fade` mal (skalierter) Vertexnormale.
[Q] `SH/Private/Nanite/NaniteRasterizationCommon.ush:647-680`

```python
# im Skript des Bodenmaterials b, vor ml.recompile_material(b)
b.set_editor_property('used_with_nanite', True)
b.set_editor_property('enable_tessellation', True)

ds = unreal.DisplacementScaling()
ds.set_editor_property('magnitude', 0.25)   # flach: 0.25 * 64 = 16 cm Gesamthub
ds.set_editor_property('center', 0.3)       # Bereich flach etwa -4,8 bis +11,2 cm
b.set_editor_property('displacement_scaling', ds)

b.set_editor_property('enable_displacement_fade', True)
fr = unreal.DisplacementFadeRange()
fr.set_editor_property('start_size_pixels', 16.0)   # Ausblenden ab etwa 40 m  [A]
fr.set_editor_property('end_size_pixels', 6.0)      # aus ab etwa 110 m        [A]
b.set_editor_property('displacement_fade_range', fr)

# Höhenkarten liegen als T_<id>_4K_H bzw. _4k_H vor, linear, ohne Virtual Texturing
for k, p in Q.items():                       # p endet auf ..._4k_ bzw. ..._8k_
    h = next(x for x in (unreal.load_asset(p[:-3] + g + 'H') for g in ('4K_', '4k_')) if x)
    h.set_editor_property('srgb', False)
    h.set_editor_property('virtual_texture_streaming', False)
    al.save_loaded_asset(h)
    einbinden(k + 'H', h, ST.SAMPLERTYPE_LINEAR_GRAYSCALE, 3300)  # Typ ggf. an Kompression anpassen

dp = hl(b, CODE_DISP, [('W', wp), ('V', no), ('SI', T['SI']), ('SN', T['SN'])]
        + [(k + 'H', T[k + 'H']) for k in GR], F1, -900, 1500)      # CODE_DISP siehe unten
ml.connect_material_property(dp, '', unreal.MaterialProperty.MP_DISPLACEMENT)
ml.recompile_material(b); al.save_loaded_asset(b)
```

Eigenschaften am `ALandscape` [Q] `RT/Landscape/Classes/LandscapeProxy.h:492-513`:

| Python | C++ | Vorgabe |
|---|---|---|
| `enable_nanite` | `bEnableNanite` | False |
| `nanite_skirt_enabled` | `bNaniteSkirtEnabled` | False |
| `nanite_skirt_depth` | `NaniteSkirtDepth` | 0.1 |
| `nanite_lod_index` | `NaniteLODIndex` | 0 |
| `nanite_position_precision` | `NanitePositionPrecision` | 0 |
| `nanite_max_edge_length_factor` | `NaniteMaxEdgeLengthFactor` | 16.0 |

Am Landscape selbst gibt es **keinen** eigenen Schalter für Tessellierung oder Displacement, das steuert nur das Material. [Q]

Weder `LandscapeEditorSubsystem` noch `LandscapeSubsystem` bietet in Python eine Bau-Funktion
(`BuildNanite` ist kein UFUNCTION). [Q] `ED/LandscapeEditor/Public/LandscapeEditorSubsystem.h`,
`RT/Landscape/Public/LandscapeSubsystem.h:155`.
**Gebaut wird beim normalen Speichern** (nicht beim Autosave): `PreSave` ruft `LandscapeInfo->UpdateNanite` und wartet.
[Q] `RT/Landscape/Private/Landscape.cpp:4324-4329, 6363-6395`

Eigenschaftsänderungen werden nur auf **geladene** Streaming-Proxys übertragen, also erst alles laden.
[Q] `RT/Landscape/Private/LandscapeEdit.cpp:6815-6835` [A]

```python
import unreal
W = unreal.WorldPartitionBlueprintLibrary
d = W.get_actor_descs(); d = d[1] if isinstance(d, tuple) else d
W.load_actors([x.guid for x in d])

ls = unreal.get_editor_subsystem(unreal.LandscapeEditorSubsystem)
land = ls.get_landscapes()[0]
land.set_editor_property('enable_nanite', True)          # markiert Nanite als veraltet [Q] LandscapeEdit.cpp:6210-6220
land.set_editor_property('nanite_skirt_enabled', True)   # gegen Spalten an Proxy-Grenzen [B]
unreal.EditorLoadingAndSavingUtils.save_dirty_packages(True, True)   # baut und speichert

# Kontrolle
ea = unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
ohne = []; n = 0
for a in ea.get_all_level_actors():
    if isinstance(a, unreal.LandscapeProxy):
        c = [x for x in a.get_components_by_class(unreal.StaticMeshComponent)
             if x.get_class().get_name() == 'LandscapeNaniteComponent']
        n += len(c)
        if not c and isinstance(a, unreal.LandscapeStreamingProxy): ohne.append(a.get_actor_label())
str((n, ohne))
```

Das Speichern kann länger dauern als das Zeitlimit des MCP-Clients. Der Editor arbeitet dann weiter, nicht wiederholen. [A]

Alternative bei geschlossenem Editor: `WorldPartitionLandscapeBuilder`, siehe `unreal-weltbau-leistung-und-stabilitaet.md`, 7.6.

### 2.3 Custom-Knoten unter Nanite

| Auswertung | `PIXELSHADER` | `COMPUTE_SHADED` | `ddx/ddy` |
|---|---|---|---|
| Nanite-Base-Pass (Compute-Shading) | 0 | 1 | funktioniert (2x2-Quads) |
| Nanite-Rasterung mit Displacement (auch VSM) | 0 | 0 | per Makro **0** |
| Ray-Hit-Shader | 0 | 0 | per Makro **0** |
| klassisches Landscape (nicht Nanite) | 1 | 0 | normal |

- `PIXELSHADER` ist nur bei `SF_Pixel` 1. [Q] `RT/Engine/Private/ShaderCompiler/ShaderCompiler.cpp:3556-3567`
- Der Nanite-Base-Pass ist ein Compute Shader mit `COMPUTE_SHADED=1`. [Q] `RT/Renderer/Private/BasePassRendering.h:585-590`
- `ddx/ddy` gehen dort, Helfer-Lanes werden mitgerechnet. [Q] `SH/Private/ComputeShaderOutputCommon.ush:326`,
  `MaterialTemplate.ush:167-177`. Der DXC-Compiler erkennt Ableitungen und schaltet Quad-Binning selbst ein.
  [Q] `...\Engine\Source\Developer\Windows\ShaderFormatD3D\Private\D3DShaderCompilerDXC.cpp:836-870`
- In anderen Compute Shadern sind `ddx/ddy/fwidth` als `0` definiert. `SampleGrad` mit Gradient 0 liest Mip 0 (Rauschen). [Q] [A]
- Analytische Ableitungen: `Parameters.WorldPosition_DDX/DDY` sind in Nanite gefüllt, im klassischen Pixelshader **nicht**.
  [Q] `SH/Private/Nanite/NaniteVertexFactory.ush:886-888`
- Im Displacement-Pfad immer `SampleLevel` mit **fester** Mip-Stufe. Eine vom Kameraabstand abhängige Stufe wäre in den
  Schattenansichten eine andere (Schatten passen nicht, mögliche Risse). [A]
- `DDX()/DDY()` aus `Common.ush` im Displacement-Knoten **nicht** aufrufen: sie sind vor dem `#define` übersetzt und
  umgehen die Ersetzung durch 0. [A]
- Ableitungen für UVs überschreibt die Engine im Displacement selbst (`TexCoords_DDX`), das hilft Custom-Code mit
  Welt-UVs aber nicht. [Q] `NaniteRasterizationCommon.ush:620-635`

**Weltposition: immer die unverschobene nehmen.** Im Base-Pass ist die normale Weltposition die verschobene Fläche, im Displacement-Shader die Grundfläche. Rauschen, UVs und Höhenschwellen würden auseinanderlaufen. Die Knoteneigenschaft `world_position_shader_offset` ist laut Quelltextlesung nicht nach Python exportiert (andere Berichte nutzen `unreal.WorldPositionIncludedOffsets`, vor dem Lauf mit `dir(unreal)` prüfen), im HLSL geht es immer:

```hlsl
#if IS_NANITE_PASS
W = LWCToFloat(GetWorldPosition_NoMaterialOffsets(Parameters));   // Grundfläche, ohne Verschiebung
#endif
float2 dx, dy;
#if IS_NANITE_PASS && COMPUTE_SHADED
    dx = Parameters.WorldPosition_DDX.xy * .01;                   // analytisch
    dy = Parameters.WorldPosition_DDY.xy * .01;
#elif PIXELSHADER || COMPUTE_SHADED
    dx = ddx(W.xy * .01);
    dy = ddy(W.xy * .01);
#else
    dx = float2(.02, 0);                                          // Raytracing u. ä.
    dy = float2(0, .02);
#endif
```

Optional `dx` und `dy` mit `View.MaterialTextureDerivativeMultiply` multiplizieren (Mip-Bias bei TSR/DLSS). Im Editor zeigte sich später: `WorldPosition_DDX/DDY` enthalten die verschobenen Mikroflächen und machen den Boden streifig. Dann die Pixelgröße analytisch aus Kameraabstand und Blickwinkel rechnen.

**Displacement-Knoten** (Höhenmischung mit denselben Hex-Versätzen wie die Farbe) [A]:

```python
HDISP = RA[:-len('}};N n;')] + '''}
float2 z(float2 i){uint2 v=g(i); return float2(v>>8u)/16777216.0;}
float y(Texture2D T,float2 u,float m){float2 s=float2(u.x-.57735*u.y,1.1547*u.y)*1.7; float2 b=floor(s); float3 t=float3(frac(s),0); t.z=1-t.x-t.y; float3 w; float2 a1,a2,a3;
if(t.z>0){w=t.zyx;a1=b;a2=b+float2(0,1);a3=b+float2(1,0);}else{w=float3(-t.z,1-t.y,1-t.x);a1=b+1;a2=b+float2(1,0);a3=b+float2(0,1);}
w=pow(max(w,.0001),5); w/=dot(w,1);
return T.SampleLevel(Material.Wrap_WorldGroupSettings,u+z(a1),m).r*w.x+T.SampleLevel(Material.Wrap_WorldGroupSettings,u+z(a2),m).r*w.y+T.SampleLevel(Material.Wrap_WorldGroupSettings,u+z(a3),m).r*w.z;}
};N n;
#if IS_NANITE_PASS
W = LWCToFloat(GetWorldPosition_NoMaterialOffsets(Parameters));
#endif
'''
AMP = dict(G=8, L=10, H=8, M=5, F=6, D=3)      # Reliefhöhe je Schicht in cm, Startwerte
CODE_DISP = HDISP + VERT + 'float hub=0;\n' + ''.join(   # d ist in VERT schon vergeben
    '[branch] if(w%s>.004) hub+=w%s*(n.y(%sH,p/%s,2)-.5)*%s;\n' % (k, k, k, g, AMP[k]) for k, g in GR.items()
) + '''hub += 2;                                   // Anhebung in cm, Fläche liegt meist über der Kollision
hub *= smoothstep(-5,25,W.z);               // am Wasser auslaufen lassen
float L = length(normalize(V)*float3(200,200,64));   // Landscape-Skalierung (Hangausgleich)
return .3 + hub/(.25*L);                    // .3 = center, .25 = magnitude wie im Material
'''
```

**Warum der Teiler `L`:** Die Engine rechnet `NormalWorld = mul(TangentZ, LocalToWorld)` ohne Normierung (`NaniteVertexFactory.ush:374-378`), die Landscape-Normalen sind vorskaliert (`LandscapeDataAccess.h:342-349`). Flach wirkt der Z-Faktor (64), am Steilhang bis fast der XY-Faktor (200), und die Richtung kippt am Hang stärker zur Seite als die echte Normale. `L` gleicht die Stärke aus, die Richtung nicht. Ganz ohne Verzerrung wäre nur Z-Skalierung = XY-Skalierung (Höhenstufung dann 1,6 statt 0,5 cm). [Q] [A]

**Eichtest vor allem anderen:** Displacement = Konstante 1,0, `center` 0, `magnitude` 1. Flacher Boden muss um die Z-Skalierung in cm steigen (bei 64 verschwindet ein 50-cm-Würfel, ein 100-cm-Würfel schaut 36 cm heraus). H-Karten vorher messen und statt `-.5` den echten Mittelwert einsetzen.

### 2.4 Kollision und Aufsetzen

- Die Nanite-Komponenten haben `NoCollision`. [Q] `RT/Landscape/Private/Landscape.cpp:7340-7362`
- Kollision ist weiter das Höhenfeld ohne Verschiebung. Der Python-Strahl (`line_trace_single`) trifft also die
  **unverschobene** Fläche. Im Landscape-Modul gibt es keine Einstellung, die Displacement in die Kollision nimmt. [Q] [A]
- Forum: Center von Hand anpassen, Tessellierung kennt die Kollision nicht. [B]
  https://forums.unrealengine.com/t/tessellation-breaks-landscape-collision/2297570 (nur Suchauszug).
  Auch PCG setzt auf die unverschobene Fläche. [B]
  https://forums.unrealengine.com/t/spawn-pcg-on-nanite-displaced-landscape/2578272

Lösung [A], passend zum Code oben (Fläche liegt zwischen etwa -3 und +7 cm zur Kollision):

1. Hub klein halten (unter 10 bis 12 cm).
2. Große Objekte zusätzlich um 3 cm einsenken, dann schwebt nichts: `z -= 3`.
3. Figur: Mesh in der Kapsel um die Anhebung (2 cm) nach oben setzen.
4. Kleinteile (Zapfen, Zweige, unter 7 cm) würden verschwinden: um den Wert `hub` an ihrer Stelle anheben. Dafür die Gewichts- und
   Höhenrechnung in numpy nachbauen (der Ganzzahl-Hash ist exakt nachstellbar), oder pauschal 2 bis 3 cm anheben.
5. Prüfungen auf schwebende Teile messen nur die Kollision; die Toleranz entsprechend deuten.

### 2.5 Dichte, Kosten, Schatten, Lumen

Das 2-m-Raster begrenzt nichts: die Tessellierung richtet sich nach Bildschirmpixeln, große Patches werden mehrfach
geteilt. [Q] `SH/Private/Nanite/NaniteTessellation.ush:63-101` (Faktoren), `NaniteSplit.usf:240-246` (Teilen).
Faktor = Kantenlänge / Tiefe mal `ViewToPixels` / DicingRate. [Q] `RT/Renderer/Private/Nanite/NaniteShared.cpp:205-211`,
`NaniteCullRaster.cpp:7082`

Rechnung [A] (16:9, 90° horizontal, 2160 Zeilen **interne** Auflösung, DicingRate 2):

| Abstand | Mikrodreieck-Kante |
|---|---|
| 2 m | 2 mm |
| 10 m | 1 cm |
| 30 m | 3 cm |
| 100 m | 10 cm |

Bei 1440 internen Zeilen (TSR/DLSS) jeweils das 1,5-Fache. Die Höhenkarte braucht also höchstens Mip 2
(etwa 2 mm je Texel bei 2 bis 3 m Kachel).

Grenzen: `r.Nanite.MaxCandidatePatches` und `r.Nanite.MaxVisiblePatches` je 2 097 152.
[Q] `NaniteShared.cpp:72-87`. 5.9 behebt laut Release Notes Löcher bei extremer Verstärkung. [B]
https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes

**Kosten:** keine belastbare Messung für 4K auf einer RTX 5090 gefunden. Forenwerte: etwa 5 ms, Spitzen 11 bis 15 ms; ein Test +6,7 ms; ein Fall 60 auf 30 fps mit 6 Schichten. [B] https://forums.unrealengine.com/t/performance-hit-nanitevisbuffer-sw-rasterize-patches/2458618, https://forums.unrealengine.com/t/nanite-tessellation-performance/1929223

Hebel: `r.Nanite.DicingRate` 3 bis 4 [B], Displacement Fade, billiger Displacement-Code. Der Knoten läuft je
Mikrovertex in Haupt- und Schattenansicht; das fbm-Rauschen (rund 200 Hashes) ist vermutlich der teuerste
Teil, notfalls in eine Textur backen. Messen: `stat GPU`, A/B mit `r.Nanite.Tessellation 0/1`. [A]

Nebenbei: Der Fade rechnet mit der größten Skalierung (200), überschätzt also flach um etwa das Dreifache; die
Pixelwerte oben sind deshalb höher als die Vorgaben. [Q] `NaniteRasterizationCommon.ush:556-570` [A]

**Schatten:** Die Verschiebung ist im Schatten enthalten (`VirtualShadowMapArray.cpp:251-273`). Ohne WPO bleibt das Relief statisch, die Schattenseiten sind cachebar. [Q] [A]

**Lumen mit Hardware-Raytracing**
**Die Raytracing-Geometrie sieht die Verschiebung nicht.** Die Nanite-Komponente ist fest `bVisibleInRayTracing = false`
[Q] `RT/Landscape/Private/LandscapeNaniteComponent.cpp:111-116`; verfolgt wird das klassische Landscape
[Q] `LandscapeRender.cpp:3045ff`. Screen Traces sehen dagegen den verschobenen Tiefenpuffer. [A]
Ob die Lumen-Surface-Cache-Karten das Relief enthalten, wurde nicht geprüft.

Folge: wo die sichtbare Fläche **unter** der Grundfläche liegt, können Strahlen sich selbst treffen (dunkle Flecken).
Gegenmittel: Anhebung (oben `hub += 2`), sonst diese Werte erhöhen (Vorgabe je 0.1 cm), [Q] in `RT/Renderer/Private/Lumen/`:
`r.Lumen.ScreenProbeGather.HardwareRayTracing.NormalBias`, `r.Lumen.Reflections.HardwareRayTracing.NormalBias`,
`r.LumenScene.Radiosity.HardwareRayTracing.NormalBias`. [A]

## 3. Bodenstreu auf großen Flächen

### 3.1 Empfehlung: Landscape Grass Types mit Nanite-Meshes

Große, begehbare Stücke (Stämme, Stubben, Findlinge) sind keine Streu und bleiben eigene Akteure oder Instanzen.

- Nichts wird je Instanz gespeichert. Auch 50 km² kosten nur Masken und Grass Maps. Erzeugt wird rund um die Kamera. [Q]
- Die Höhe wird exakt auf den Landscape-Dreiecken interpoliert, die Ausrichtung nimmt die Dreiecksnormale: `Source/Runtime/Landscape/Private/LandscapeGrass.cpp:2642ff`. [Q]
- Die Masken (Nadelbaumnähe, Fels, Ufer, Höhe, Neigung) rechnet das Bodenmaterial ohnehin, sie werden nur an einen Grass-Output gehängt. [A]
- Grass hat ab Werk keine Kollision, keine Navigation, kein Raytracing und kein Distance Field. [Q]
- Alles ist per Editor-Python erreichbar. [Q]/[A]

| Kriterium | (a) Grass | (b) PCG Runtime | (c) Vorberechnet je Zelle |
|---|---|---|---|
| Speicher auf der Platte | Masken + Grass Maps, unter 0,5 GB [A] | Graph + Masken | 5×10⁸ Instanzen bei 10/m²; je `FMatrix` 128 B = 64 GB [Q für 128 B, A für Summe] |
| Reife | seit Jahren produktiv | GPU-Spawner und FastGeo "Experimental" [B] | stabil |
| Lumen-RT/DF | aus (Standard) | GPU: nicht unterstützt [B] | möglich, teuer |
| Per Python | Assets + Material | Graphbau aufwendiger; `Generate` am PCGComponent nicht aus Python [B] | einfach |
| Baumpositionen | nur über Masken (2-m-Raster) | direkt | direkt |
| Grenze | 32 Grass-Typen je Material [Q] | 1-ms-Spitzen im Forumsbericht (PS5) [B] | 16,7 Mio. Instanzen in der GPU-Szene [Q] |

Die Instanzgrenze: `Shaders/Shared/SceneDefinitions.h:16` (`INSTANCE_ID_NUM_BITS 24`), `Shaders/Shared/NaniteDefinitions.h:87`. Darin zählen auch die Bäume. [Q]

Schwäche von (a): Streu liegt nur auf dem Landscape, nicht auf Felsen, Wurzeln oder Stämmen. `ALandscapeProxy::AddExclusionBox` (`LandscapeGrass.cpp:2773`) ist nicht an Python/Blueprint freigegeben, Ausschlüsse also über die Maske. [Q]

### 3.2 Namen und Einheiten

`Source/Runtime/Landscape/Classes/LandscapeGrassType.h`
- `ULandscapeGrassType`: `GrassVarieties` (Z. 177), `bEnableDensityScaling` (184)
- `FGrassVariety`: `GrassMesh` (39), `GrassDensity` (46), `bUseGrid` (53), `PlacementJitter` (56), `StartCullDistance` (60), `EndCullDistance` (70), `Scaling` (88), `ScaleX` (92), `RandomRotation` (112), `AlignToSurface` (116), `bAffectDistanceFieldLighting` (139), `bCastDynamicShadow` (143), `bCastContactShadow` (147), `InstanceWorldPositionOffsetDisableDistance` (155), `ShadowCacheInvalidationBehavior` (159)
- `UMaterialExpressionLandscapeGrassOutput::GrassTypes` (`Classes/Materials/MaterialExpressionLandscapeGrassOutput.h:73`), `MaxGrassTypes = 32` (Z. 47)
- Python: `unreal.GrassVariety`, `unreal.GrassInput`, `grass_varieties`, `grass_density`, `use_grid`, `end_cull_distance` usw. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/GrassVariety

**Falle Dichte-Einheit:** Der Kommentar sagt "Instances per 10 square meters", gerechnet wird aber je **10 m × 10 m = 100 m²** (`LandscapeGrass.cpp:2085`, Teiler 1000×1000 cm²). 1 Teil/m² = `GrassDensity 100`. [Q] Die Oberfläche begrenzt auf 1000 (= 10/m²) je Variety; Dichten mehrerer Varieties addieren sich. [Q]/[A]

### 3.3 Konsolenvariablen [Q] (`LandscapeGrass.cpp`)

| Name | Standard | Zeile |
|---|---|---|
| `grass.densityScale` | 1 | 133 |
| `grass.CullDistanceScale` | 1 | 140 |
| `grass.MaxInstancesPerComponent` | 65536 (Minimum 1024) | 121, 2900 |
| `grass.MaxAsyncTasks` | 4 | 127 |
| `grass.MaxCreatePerFrame` | 1 | 184 |
| `grass.GuardBandMultiplier` / `...Discard...` | 1,3 / 1,4 | 91, 97 |
| `grass.CullSubsections` | 1 | 160 |
| `grass.DisableDynamicShadows` | 0 | 172 |
| `r.RayTracing.Geometry.LandscapeGrass` | 0 | 196 |

Weitere: `grass.GrassMap.UseRuntimeGeneration` (0) und `grass.GrassMap.AlwaysBuildRuntimeGenerationResources` (`LandscapeGrassMapsBuilder.cpp:46`, `:78`), `grass.FlushCache` (`LandscapeGrass.cpp:3506`). Scalability `FoliageQuality`: `grass.DensityScale` 0 / 0,4 / 0,8 / 1,0 (`Config/BaseScalability.ini:1014ff`). [Q]

**Zellgröße:** Bei großen Komponenten (2 × 255 Quads zu 2 m = 1020 m) teilt Grass in `n×n` Zellen mit `n = clamp(ceil(SqrtMaxInstances / sqrt(MaxInstancesPerComponent)), 1, 16)` (`LandscapeGrass.cpp:3046`).
- Folge: Eine dünn gesetzte Variety (1/m²) bekommt beim Standard 65536 Zellen von 255 m, obwohl sie nur 30 m weit sichtbar ist.
- Empfehlung: `grass.MaxInstancesPerComponent=16384` (127 m bei 1/m², 64 m ab etwa 4/m²). Kleiner als 64 m geht nicht (Deckel 16). [Q]
- `bUseGrid=True` lassen (Standard). Ohne Raster (Halton) wird für jede Kandidatenposition gerechnet und der Frühausstieg entfällt (`:3035ff`). [Q]

### 3.4 Ringe, Instanzzahlen, Abstände [A]

| Ring | Inhalt | je m² | Start/End Cull | sichtbar | Schatten |
|---|---|---|---|---|---|
| R1 | Zapfen, Zweige, Rinde, Laub | 18 | 22 / 30 m | ca. 51.000 | nur Contact |
| R2 | Moospolster, Grasbüschel | 5 | 55 / 70 m | ca. 77.000 | dynamisch + Contact |
| R3 | Heidel-, Preiselbeere, Heide | 1,5 | 110 / 140 m | ca. 92.000 | dynamisch |
| R4 (optional) | große Büschel | 0,2 | 240 / 300 m | ca. 57.000 | aus |

- Nahdichte etwa 24,5/m². Für 40/m² nur R1 auf 33/m² heben (dann ca. 93.000 sichtbar in R1).
- Sichtbar rund 280.000, in der GPU-Szene wegen der Zellen etwa 1 bis 1,5 Mio. Das ist weit unter 16,7 Mio.
- Nadeln bleiben Textur (vorhandene Quixel-Fläche "Fallen Pine Needles"), keine Geometrie.
- Bei Nanite blendet `StartCullDistance` vermutlich nicht weich aus, es wird hart am End Cull abgeschnitten. Ende so wählen, dass das Teil nur noch wenige Pixel groß ist, sonst im Material nach Kameraabstand auflösen (kostet Masked). [A]
- Bei schneller Fahrt: `grass.MaxCreatePerFrame=2`, `grass.MaxAsyncTasks=8`. [A]

### 3.5 Kosten

**Speicher [A]:** GPU je Instanz grob 50 bis 100 B (Transform 3 bis 4 float4, `InstanceUniformShaderParameters.h:75` [Q], plus Nutzdaten), also 75 bis 150 MB. Grass Maps: je Komponente 511² Punkte × (2 B Höhe + 1 B je Typ), bei 8 Typen ca. 2,6 MB, 117 Komponenten ca. 300 MB. Baumaske 8192² komprimiert ca. 45 MB.

**Virtual Shadow Maps:** Das ist der teuerste Posten. [A]
- R1 ohne dynamischen Schatten: `bCastDynamicShadow=False`, `bCastContactShadow=True` (`CastShadow` ist das ODER beider, `LandscapeGrass.cpp:3209` [Q]). Am DirectionalLight `contact_shadow_length` 0,02 bis 0,04 setzen (`LightComponent.h:132`, 0 = aus, Bildschirmraum) [Q].
- `ShadowCacheInvalidationBehavior=Rigid` (`Engine/Public/SceneTypes.h:223`) [Q] taugt nur für wirklich starre Objekte ohne WPO/Wind; bei bewegten Bäumen/WPO-Pflanzen springen damit die Schatten — dort `AUTO` oder eine WPO-Abschaltdistanz setzen (berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 13).
- Epic-Scalability setzt `r.Shadow.Virtual.ResolutionLodBiasDirectional=-1.5` (`BaseScalability.ini:276`) [Q]. Bei dichter Streu -0,5 bis 0 testen [A]. Seitenpool: `r.Shadow.Virtual.MaxPhysicalPages` (Grundwert 2048) [Q].
- Neu in 5.9: `r.Shadow.Virtual.AsyncProjection`, `r.Shadow.Virtual.ProjectionResolutionScale`. [B] Release Notes
- Epic-Mitarbeiter im Forum (5.7.2): bei großen Laubszenen auf Caching setzen, LOD-Bias der Sonne bei 0. [B] https://forums.unrealengine.com/t/ue-5-7-2-vsm-performance-with-nanite-voxelize-and-r-shadow-nanitelodbias/2706943

**Lumen und Raytracing:** Grass ist standardmäßig nicht in der RT-Szene (`r.RayTracing.Geometry.LandscapeGrass=0`) und `bAffectDistanceFieldLighting` ist aus. So lassen: keine BVH-Kosten, indirektes Licht an Streu kommt über Screen Traces, Kontaktwirkung über AO und Contact Shadows. [Q] für die Schalter, [A] für die Bildwirkung. (Für Weg (c) gälten `r.RayTracing.Geometry.InstancedStaticMeshes.*`, u. a. `LowScaleCullRadius=1000`, `CullClusterRadius=10000`, `InstancedStaticMesh.cpp:139ff` [Q].)

**Rechenzeit RTX 5090 bei 4K:** Keine passende Messung gefunden. Schätzung 1,5 bis 4 ms GPU zusätzlich, wenn R1 ohne VSM-Schatten und überwiegend opak ist. Messen mit `stat gpu`, `stat foliage` und den Nanite-Overdraw-Ansichten. [A]

### 3.6 Nanite, Preserve Area, Nanite Foliage

- Streu als Nanite-Mesh, möglichst opak und als echte Geometrie. Epic: Masked ist teuer, ausmaskierte Pixel kosten fast wie gezeichnete. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/working-with-naniteenabled-content
- Der HISM-Proxy des Grass wird bei Nanite zu `Nanite::FSceneProxy` (`HierarchicalInstancedStaticMesh.cpp:2865`), End Cull wirkt (`NaniteResources.cpp:1193`). [Q]
- **Preserve Area** (`FMeshNaniteSettings::ShapePreservation = ENaniteShapePreservation::PreserveArea`, `EngineTypes.h:3273/3322`) [Q]: an für Grashalme, Blätter, Heide, Zwergsträucher (offene, dünne Teile). Aus für Zapfen, Zweige, Rinde, Steine (geschlossene Körper). [A]; Epic empfiehlt es für alles Laubwerk [B].
- **Voxelize** und **Nanite Foliage** (Experimental) sind für Bodenstreu unnötig; die Teile werden vorher ausgeblendet. [A] https://dev.epicgames.com/documentation/unreal-engine/nanite-foliage
- Kein HLOD und kein Fernersatz nötig: ab 100 bis 300 m trägt das Bodenmaterial das Bild. [A]

### 3.7 Keine schwebenden Teile

1. Ohne Displacement: Höhe und Neigung stimmen mit dem Landscape überein. Voraussetzung: **Mesh-Pivot an der Unterseite**, denn `FGrassVariety` hat keinen Z-Versatz. Megascans-Teile vorher prüfen (`bounds.origin.z - box_extent.z` ≈ 0 bis -1 cm), sonst Pivot im Mesh verschieben. [Q]/[A]
2. **Nanite-Displacement kennt das Grass nicht.** Der Grass-Map-Shader rechnet nur WPO in Höhenrichtung ein (`Shaders/Private/LandscapeGrassWeight.usf:37-43`), keine Tessellation. [Q] Folge bei Displacement: Teile schweben oder versinken. [A]
3. Abhilfe [A]: Displacement klein halten (`DisplacementScaling` Magnitude höchstens 4 bis 6 cm) und in **jedem Streu-Material** dieselbe Displacement-Funktion am Instanz-Ursprung abfragen:
   `WPO = float3(0, 0, (Disp(InstanzXY) - Center) * Magnitude)`
   - Instanz-Ursprung: `MaterialExpressionTransformPosition` mit Quelle `TRANSFORMPOSSOURCE_Instance`, Ziel Welt, Eingang (0,0,0).
   - `MaxWorldPositionOffsetDisplacement` am Material setzen (`Material.h:1242`).
   - WPO-Abschaltdistanz bei diesen Varieties auf 0 lassen, sonst sacken die Teile ab einem Abstand zurück.
   - Kosten: Nanite wird "programmable raster"; zusammen mit `Rigid` (oben) vertretbar.
   - Alternativ ohne WPO: Displacement in der Streuzone auf 0 maskieren.
4. Die Grass Maps werten bei Vertex-Auflösung (2 m) aus. Rauschen feiner als etwa 4 m in den Gewichten flimmert nur, Fleckigkeit unter 2 m kommt aus Jitter und Varieties. [A]

### 3.8 Masken

- Für die ganze Welt eine Baumaske aus den Baumpositionen backen (8192², 1 bis 1,6 m je Texel): R Nadelbaum, G Laubbaum, B Ausschluss (Fels, Straße, Bauflächen). [A]
- Höhe (= Abstand zum Wasserspiegel, Z 0) und Neigung direkt im Material.
- Maskentextur: `never_stream=True`, kein Virtual Texture, damit die Grass Map nicht aus einer groben Mip entsteht. [A]
- Nach Materialänderung speichern, damit die Grass Maps in die Streaming-Proxys geschrieben werden. [A]

### 3.9 Baustein: Grass-Typen und Ausgang per Python (nicht ausgeführt)

Vor `recompile_material` an das Skript des Bodenmaterials hängen, sonst entstehen doppelte Ausgabeknoten. `ZAPF`, `MOOS`, `GRAS` sind Mesh-Listen. Preserve Area vorab: `ns.set_editor_property('shape_preservation', unreal.NaniteShapePreservation.PRESERVE_AREA)`.

```python
import unreal
al=unreal.EditorAssetLibrary; at=unreal.AssetToolsHelpers.get_asset_tools()
ml=unreal.MaterialEditingLibrary; sms=unreal.get_editor_subsystem(unreal.StaticMeshEditorSubsystem)
P='/Game/See/Streu'

def wert(cls,v):
    x=cls(); x.set_editor_property('default',v); return x
def spanne(a,b):
    x=unreal.FloatInterval(); x.set_editor_property('min',a); x.set_editor_property('max',b); return x

def art(mesh,je_m2,ende_m,schatten):
    ns=sms.get_nanite_settings(mesh)
    if not ns.get_editor_property('enabled'):
        ns.set_editor_property('enabled',True); sms.set_nanite_settings(mesh,ns,True)
    v=unreal.GrassVariety()
    for n,w in (('grass_mesh',mesh),
        ('grass_density',wert(unreal.PerPlatformFloat,je_m2*100.0)),      # je 100 m²
        ('use_grid',True),('placement_jitter',1.0),
        ('start_cull_distance',wert(unreal.PerPlatformInt,int(ende_m*75))),
        ('end_cull_distance',wert(unreal.PerPlatformInt,int(ende_m*100))),  # cm
        ('scale_x',spanne(0.8,1.2)),('random_rotation',True),('align_to_surface',True),
        ('cast_dynamic_shadow',schatten),('cast_contact_shadow',True),
        ('affect_distance_field_lighting',False)):
        v.set_editor_property(n,w)
    return v

def typ(name,meshes,je_m2,ende_m,schatten):
    pfad=f'{P}/{name}'
    gt=unreal.load_asset(pfad) if al.does_asset_exist(pfad) else at.create_asset(name,P,unreal.LandscapeGrassType,None)
    # immer das GANZE Array neu setzen, Elemente nie an Ort und Stelle aendern
    gt.set_editor_property('grass_varieties',[art(m,je_m2/len(meshes),ende_m,schatten) for m in meshes])
    al.save_loaded_asset(gt); return gt

# Gewicht 0..1 je Typ: R Nadelbaum, G Laubbaum, B Ausschluss
KOPF='''float2 uv=(W.xy-KARTE_ECKE_CM)/KARTE_GROESSE_CM;   // an die eigene Karte anpassen
float3 m=Texture2DSampleLevel(M,MSampler,uv,0).rgb;
float neig=1-normalize(V).z; float land=smoothstep(15,45,W.z)*(1-m.b);
'''
STREU=[('Zapfen',ZAPF,6,30,False,'return m.r*land*(1-smoothstep(.2,.4,neig));'),
       ('Moos',  MOOS,1.5,70,True, 'return saturate(.3+m.r)*land*(1-smoothstep(.35,.6,neig));'),
       ('Gras',  GRAS,3.5,70,True, 'return (1-.8*m.r)*land*(1-smoothstep(.2,.35,neig));')]

mat=unreal.load_asset('/Game/See/Material/M_Boden')
E=lambda k,x,y: ml.create_material_expression(mat,k,x,y)
W=E(unreal.MaterialExpressionWorldPosition,-900,2000)
V=E(unreal.MaterialExpressionVertexNormalWS,-900,2150)
M=E(unreal.MaterialExpressionTextureObject,-900,2300)
M.set_editor_property('texture',unreal.load_asset(f'{P}/T_weltmaske'))
M.set_editor_property('sampler_type',unreal.MaterialSamplerType.SAMPLERTYPE_MASKS)
aus=E(unreal.MaterialExpressionLandscapeGrassOutput,0,2000)

eintraege=[]
for name,meshes,je_m2,ende,schatten,_ in STREU:
    gi=unreal.GrassInput(); gi.set_editor_property('name',name)
    gi.set_editor_property('grass_type',typ('GT_'+name,meshes,je_m2,ende,schatten)); eintraege.append(gi)
aus.set_editor_property('grass_types',eintraege)

for i,(name,*_,code) in enumerate(STREU):
    c=E(unreal.MaterialExpressionCustom,-450,2000+i*220)
    c.set_editor_property('code',KOPF+code)
    c.set_editor_property('output_type',unreal.CustomMaterialOutputType.CMOT_FLOAT1)
    ein=[]
    for n in ('W','V','M'):
        ci=unreal.CustomInput(); ci.set_editor_property('input_name',n); ein.append(ci)
    c.set_editor_property('inputs',ein)
    for n,q in (('W',W),('V',V),('M',M)): ml.connect_material_expressions(q,'',c,n)
    ml.connect_material_expressions(c,'',aus,name)

ml.recompile_material(mat); al.save_loaded_asset(mat)
```

Dazu in `DefaultEngine.ini` unter `[SystemSettings]`: `grass.MaxInstancesPerComponent=16384`, `grass.MaxCreatePerFrame=2`, `grass.MaxAsyncTasks=8`. Nach dem ersten Lauf `grass_density` zurücklesen, `grass.FlushCache`, dann `stat foliage`.

## 4. Massenwald mit Megaplants

### 4.1 „Object-space skinning buffer reached max capacity“

Der Versatz in den Objektraum-Knochenpuffer hat **22 Bit**: höchstens 4 194 302 Floats (rund 16 MB).
[Q] `SH/Shared/SkinningDefinitions.h:97-99`, Prüfung `RT/Renderer/Private/Skinning/SkinningSceneExtension.cpp:1582-1605`.
Ebenso 22 Bit für Transform- und Hierarchiepuffer.

**Es gibt keine Konsolenvariable und keine Einstellung, die das erhöht.** Die Grenze steckt im Bitfeld von
`FSkinningHeader`; ändern hieße Engine-Quellcode umbauen. Die `r.Skinning.Buffers.*`-Variablen setzen nur
Mindestgrößen, asynchrones Update und Defragmentierung. [Q] `SkinningSceneExtension.cpp:47-105` [A]

**Was den Platz frisst**
Je **Komponente** (nicht je Instanz): Knochenzahl mal 7 Floats, mit Skalierung mal 10.
[Q] `SkinningSceneExtension.cpp:1490`, `RT/Engine/Public/SkinningSceneExtensionProxy.h:124-127`.
Geteilt wird nur bei einem Transform Provider mit Skeleton-Batching, Schlüssel (Mesh, Provider). Ohne Provider fällt
die Komponente auf Ref-Pose **ohne** Teilen zurück.
[Q] `RT/Engine/Private/SkinningSceneExtensionProxy.cpp:211-245`,
`PL/Experimental/DynamicWind/Source/DynamicWind/Private/DynamicWindData.cpp:73-76`

Bei 588 Knochen ist nach etwa 1.000 Bauteilen (mit Skalierung 700) Schluss. Hunderttausende Instanzen sind nicht das Problem, die Zahl der Bauteile ist es. [Q] [A]

1. **Allen Komponenten denselben DynamicWind-Provider geben.** Dann wird je Mesh nur einmal belegt (bei etwa 20 Meshes
   rund 0,1 Mio. Floats). Voraussetzung: das Mesh hat DynamicWind-Skeletaldaten (Megaplants: ja laut Log) und
   DynamicWind ist aktiv. [Q] `DynamicWindData.cpp:106-121`, `InstancedSkinnedMeshComponent.h:336-340`
2. Zusätzlich weniger Komponenten: eine je Mesh für die ganze Welt oder größere Zellen. Die Akteure sind ohnehin nicht
   räumlich gestreamt. [A]

```python
import unreal
at = unreal.AssetToolsHelpers.get_asset_tools()
dw = unreal.load_asset('/Game/See/Wind/DW_Baeume') or at.create_asset(
    'DW_Baeume', '/Game/See/Wind', unreal.DynamicWindData, unreal.DynamicWindDataFactory())
unreal.EditorAssetLibrary.save_loaded_asset(dw)

ea = unreal.get_editor_subsystem(unreal.EditorActorSubsystem); n = 0
for a in ea.get_all_level_actors():
    for c in a.get_components_by_class(unreal.InstancedSkinnedMeshComponent):
        a.modify(); c.modify(); c.set_transform_provider(dw); n += 1
unreal.EditorLoadingAndSavingUtils.save_dirty_packages(True, True)
n
```

### 4.2 Weitere Regeln

- [S] Mit der Zahl der Bauteile wächst auch die Game-Thread-Last (Forum 5.7.2, 5.8.1: 180 bis 550 ms, ohne Antwort von Epic). Bauteile zusammenfassen, versteckte Dichtestufen nicht mitladen, mit `stat unit` außerhalb des Editors messen.
- [Q] Lumen sieht Skinned-Instanzen unbewegt (`InstancedSkinnedMeshSceneProxy.cpp:70`).
- [B] Leistungsbeispiel: 180.000 Instanzen auf 2 × 2 km, RTX 4070, 1080p (UE 5.7): 24,3 ms, nach Optimierung 14,2 ms, größter Hebel Ausblendweiten (werbliche Drittquelle, ein Testlauf). https://www.strayspark.studio/blog/nanite-foliage-procedural-placement-performance-guide-ue57
- 166.000 Bäume lassen sich mit gemeinsamem Transform Provider in Sekunden setzen (eigene Messung).
- Laub in Lumen: `r.Lumen.Reflections.MaxRoughnessToTraceForFoliage 0` spart viel. [B]
- [Q] **AnimBank-Wind-Pufferleck (5.8 bis 5.9.0, nicht im Spiel getestet):** Bei jedem globalen Renderstate-Neuaufbau (Skalierungs-/GI-Wechsel, `r.AnimBank.GPU 0/1`) verdoppelt sich `AnimBank.SequenceTransformBuffer` bis zum GPU-Hänger/Absturz, weil `UnregisterAnimBank` fehlerhaft `Mapping->BufferAllocation.Count` statt `Sequence->BufferAllocation.Count` freigibt (`AnimBankTransformProvider.cpp:199-224`, Z. 219; https://forums.unrealengine.com/t/ue-5-8-5-9-animbank-wind-buffer-leak-and-crash-on-render-state-rebuild/2885751).
- [Q] **WPO-Laub ohne Velocity nach Kartenladen (5.9.0, nicht im Spiel getestet):** `FPrimitiveSceneProxy` prüft `IsUsingWorldPositionOffset_Concurrent` einmalig im Konstruktor (`PrimitiveSceneProxy.cpp:568-627`); ist die Shader-Map noch nicht bereit, bleiben TSR-Bewegungsvektoren aus → `r.Velocity.ForceOutput=1` oder einmaliger Renderstate-Neuaufbau (https://forums.unrealengine.com/t/ue-5-9-wpo-meshes-write-no-velocity-after-map-load-causing-tsr-ghosting/2885669).

## 5. Bekannte Fehler nach Version

### 5.1 Nanite-Landscape und Verschiebung

| Thema | Versionen | Abhilfe | Quelle |
|---|---|---|---|
| Keine rissfreie Verschiebung; UV-Nähte, harte Normalen, unstetige Attribute reißen | alle | alles stetig halten, Werte nur aus Weltposition | [B] Epic-Doku „working-with-naniteenabled-content“ |
| Winzige Löcher an Proxy-Grenzen in der Ferne | alle | Nanite Skirt, Skirt Depth | [B] https://dev.epicgames.com/documentation/unreal-engine/using-nanite-with-landscapes-in-unreal-engine |
| Displacement unsichtbar, wenn Nanite-Daten veraltet | alle | Build Data oder speichern | [B] ebenda |
| Landscape-Auto-Material: Verschiebung kaputt („wie Sand“), schwarzes Flackern | 5.8.0, 5.8.1; in 5.7.4 gut | keine bestätigt, keine Epic-Antwort; 5.9 ungeprüft | [B] https://forums.unrealengine.com/t/nanite-displacement-bugged-in-exact-same-landscape-in-ue-5-8-but-not-in-ue-5-7/2739815 |
| `LandscapeLayerBlend` liefert falsche Werte, Nanite-Landscape im Paket weiß/grau | 5.8 bis 5.9 gemeldet | ohne Material Attributes | [B] https://forums.unrealengine.com/t/ue5-8-material-landscape-layer-blend-broken/2731518 |
| Löcher bei extremer Tessellierung; Fehlverhalten bei Wave Size über 32 | bis 5.8 | in 5.9 behoben | [B] 5.9 Release Notes |
| Skirts blähten Streaming-Grenzen auf | bis 5.8 | in 5.9 behoben | [B] 5.9 Release Notes |
| Verschiebung erst nach Ändern der Magnitude aktiv; im Paket anders als im Editor | 5.3 (alt) | Magnitude minimal ändern, neu bauen | [B] https://forums.unrealengine.com/t/bug-landscape-nanite-tesslation-displacement-problem/1293344 |
| Landscape mit Nanite unsichtbar | 5.6 (Einzelmeldungen) | keine bestätigt | [B] https://forums.unrealengine.com/t/nanite-landscape-and-material-problems-in-5-6/2545768 (Suchauszug) |
| Treppenstufen bei ungleicher Z-Skalierung (Quantisierung) | unklar | `nanite_position_precision` erhöhen | [B] https://forums.unrealengine.com/t/nanite-landscape-quality-issues/1288513 (Suchauszug) |
| PDO wird bei Tessellierung ignoriert; Masken nur in Dreiecksauflösung; nur skalare Verschiebung; Normalen ändern sich nicht (Normalmap nötig) | alle | so einplanen | [B] Epic-Doku |

### 5.2 Landscape Grass und PCG

| Fehler | Version | Stand |
|---|---|---|
| Kahle, blickwinkelabhängige Flecken bei Nanite-Grass | 5.7.1 | nur Ausgangsbeitrag, ungelöst |
| Deadlock Game-Thread / `FLandscapeGrassWeightExporter_RenderThread` mit Runtime-Grass + FastGeo | 5.7.3 | laut Epic CL 46665659 |
| PCG-Runtime-Grass mit Grass Maps fehlt im gepackten Build | 5.6, 5.7 | Umgehung "Grid Streaming Dependency Mode = No Grids" |
| PCG `GenerateLandscapeTextures` liefert in PIE/Build nichts | 5.8.2 | Umgehung im Forum, kein offizieller Fix gelesen |
| PCG Grid-Linkage-Race (Absturz) | vor 5.8.2 | in 5.8.2 behoben |
| Grass flackert/verschwindet beim Umschalten der Mobile-Vorschau in PIE; `RegenerateGrass`-Regression | vor 5.9 | in 5.9 behoben |
| Nanite-Displacement am Landscape in 5.8 anders als in 5.7.4 | 5.8, 5.8.1 | Forumsbericht, ungeklärt |
| Absturz bei `grass.GrassMap.UseAsyncFetch=1` (Game-Thread-Check in `UMaterialInstanceConstant::ComputeAllStateCRC` → `GetMaterial()`, nicht im Spiel getestet) | 5.7 bis 5.9.0 | von Epic reproduziert/Ticket; Aufruf lokal in 5.9.0 bestätigt (`LandscapeGrassMapsBuilder.cpp:70,443`, `MaterialInstanceConstant.cpp:293-297`) → auf `0` lassen (https://forums.unrealengine.com/t/5-7-crash-when-ggrassmapuseasyncfetch-grass-grassmap-useasyncfetch-is-enabled/2719353) |

Quellen dazu: https://forums.polycount.com/discussion/239439/ue5-landscape-grass-has-large-view-dependent-bald-patches, https://forums.unrealengine.com/t/deadlock-between-gamethread-and-flandscapegrassweightexporter-renderthread/2720996, https://forums.unrealengine.com/t/pcg-runtime-gpu-hsls-grassmaps-grass-not-appearing-in-packaged-build/2658386, https://forums.unrealengine.com/t/regression-in-generatelandscapetextures-node-in-5-8-pcg-only-working-in-editor/2837052, https://forums.unrealengine.com/t/5-8-2-hotfix-released/2746335

## Gelegte Dinge wirklich aufliegen lassen (erprobt 25.12.2026)

Fertiges Programm: `code/steinring_physik.py` (Steinring einer Feuerstelle, übertragbar auf Mauern, Haufen, Holzstapel).

- **Einfach fallen lassen reicht nicht:** Obere Steine rutschen fast immer ab (0 bis 2 von 9 blieben liegen).
- **Untere Lage geometrisch anlegen:** Ruhelage je Stein aus einem kurzen Falltest auf ebenem Boden, an die Bodenneigung angepasst, 0,8 bis 1,8 cm eingesunken. Winkel per Halbierung, bis sich die echten Netze gerade berühren; Größe des Schlusssteins ebenso.
- **Obere Lage einzeln mit Starrkörperphysik:** bis zu acht Versuche je Stein, behalten nur bei Restbewegung unter 3 mm, Abstand zum Boden und mindestens zwei Berührungen. Aktive Körper als konvexe Hülle (rund 100 Stützpunkte, 1 % kleiner), liegende als echtes Netz.
- **Mehrere Würfe, dann bewerten:** Lücke in Grad, schwebende Steine, Nachbarn, getragene obere Steine, Höhe. Zwölf Würfe in unter zwei Minuten.
- **Boden mit Verschiebung:** Höhen samt 3D-Relief auf einem 4-cm-Raster ausgeben, nicht nur die Landschaftskollision.
- **Abziehbilder:** Landschaftsmaterial mit Decal-Antwort „None“ nimmt sie nicht an; für Asche ein flaches Netz, das dem Boden folgt und am Rand darin verschwindet.

## Inseln, Ufer, Fahnen und Feuerstellen glaubwürdig (erprobt und beobachtet, 5.9, 25.12.2026 22:12)

- **Ufersteine nie als geschlossenen Kranz streuen.** Das liest jeder sofort als „von Hand gelegt“. Natürlich: wenige Gruppen aus großen Blöcken mit kleinen drumherum, lange freie Strecken (Fels, Kies, Seggen, Gagel bis ans Wasser), Größen nach Potenzgesetz, einzelne Steine im flachen Wasser, und dieselben Gesteine bemoost und eingewachsen im Inneren.
- **Kleine Inseln brauchen Unterwuchs wie die große:** Heide, Beerenkraut, Farn, Gagel, Wacholder, Totholz. Bäume auf blankem Boden wirken wie eine Modellplatte. Einzelne Grasbüschel gleichmäßig verteilt sind das zweite Warnzeichen.
- **Angespültes Schilf liegt.** Gebogene Pflanzenblätter umzukippen lässt sie in der Luft hängen. Eigene flache Halme und Blattstücke (höchstens 1 cm hoch), Lage aus fünf Bodenpunkten, Stellen mit mehr als 0,9 cm Unebenheit verwerfen.
- **Feuerstelle:** keine Kuppel. Asche ist flach bis leicht hohl, flockig hell in der Mitte, dunkle Krümel und Kohlestücke (1 bis 5 cm) zum Rand, ein rissig verkohltes Scheit mit weißen Kanten, ein Ast schräg über dem Ring.
- **Fahnen und Wimpel** [extern]: Wellen laufen vom Mast zur Spitze und wachsen dabei. Zusammenhang Phasentempo/Wind = (Wellenlänge/Länge) x (Frequenz x Länge/Wind), https://arxiv.org/html/2602.06237v1 ; längenbezogene Strouhalzahlen von 0,40 und 0,59 dort nach Eloy 2008. Für einen Wimpel von 3,6 m ergeben sich [A] rund 0,3 bis 0,5 Schläge je Sekunde bei 4 m/s und 1 bis 2 bei 10 m/s. Schwedischer Wimpel: Länge rund ein Drittel der Mastlänge, Blau oben, Handelsmaße 300 bis 500 x 50 cm, https://www.hornbach.se/p/vimpel-sverige-flagmore-500x50cm-polyester/5127621/ .
- **Säulenwacholder ohne eigenes Modell:** aus Zweigen eines Wacholder-Pakets zusammensetzen (goldener Winkel, Zweige steil nach oben, Radius rund 11 % der Höhe, rund 1000 Zweige je Pflanze als Instanzen).
- **Steilufer aus 2-m-Höhendaten werden zu Hängen.** Wände mit gescannten Klippen auf die echte Kante setzen, Fuß mindestens 1 m unter Wasser.

## 6. Widersprüche und offene Punkte

- **WPO-Abschaltweite:** Trägt das Streumaterial das Relief per WPO nach, darf die Weite nicht greifen, bevor das Teil ausgeblendet ist (sonst sackt es ab). Der Windbericht empfiehlt aus Kostengründen 25 bis 50 m. Lösung: WPO-Weite gleich oder größer als End Cull.
- **Ableitungen im Nanite-Base-Pass:** Der Bericht empfahl `WorldPosition_DDX/DDY`, im Editor entstand damit ein streifiger Boden. Besser analytisch aus Kameraabstand und Blickwinkel.
- **Texturen:** `never_stream` (scharf, fester Speicher) gegen Virtual Textures (sparsam, Umbau nötig), siehe Weltbau-Datei.
- **Hub:** empfohlen sind unter 10 bis 12 cm; das Projekt nutzte bis +28 und −12 cm. Das geht nur mit Höhennachrechnung beim Aufsetzen und Kollisionsteppich für die Figur.
- Ob Lumen-Surface-Cache-Karten das Relief enthalten und ob `StartCullDistance` bei Nanite weich ausblendet, ist ungeprüft.

## Quellen

- Epic, Nanite-Inhalte: https://dev.epicgames.com/documentation/en-us/unreal-engine/working-with-naniteenabled-content
- Epic, Nanite mit Landscape: https://dev.epicgames.com/documentation/unreal-engine/using-nanite-with-landscapes-in-unreal-engine
- Epic, GrassVariety: https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/GrassVariety
- Epic, Release Notes 5.9: https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes
- Hex-Tiling: https://jcgt.org/published/0011/03/05/paper.pdf
- Forum, VSM bei Laubszenen: https://forums.unrealengine.com/t/ue-5-7-2-vsm-performance-with-nanite-voxelize-and-r-shadow-nanitelodbias/2706943
- Forum, `grass_varieties` als ganzes Array setzen: https://forums.unrealengine.com/t/can-i-edit-landscapegrasstype-varieties-as-a-batch/155150
