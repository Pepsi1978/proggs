# Volumenwolken in Unreal Engine 5.9: realistisch für jedes Wetter

> Stand 25.12.2026 22:55. Teil A: Technik in Unreal (Quelltext der installierten 5.9 plus Webquellen). Teil B: wie echte Wolken aussehen (Maße, Form, Licht). Kennzeichnung im Text: [B] belegt mit URL, [A] abgeleitet, (S) geschätzt.

# So sehen Wolken am Ende gut aus (erprobt und abgenommen, Stand 26.12.2026 22:58)

Dieser Abschnitt geht allem darunter vor. Weiter unten stehen Startwerte von vor der ersten Erprobung, manche davon haben sich als falsch herausgestellt.

**Der Lernweg in Kürze**
1. Erste Fassung: zu wenige Sichtproben (Standard-Schritt 156 m). Ergebnis klotzig und glatt.
2. Danach `ViewSampleCountScale 8`: feiner, aber 30 von 57 ms je Bild in 4K.
3. Neue Dichte und sparsamere Abtastung: Form stimmte, an den Rändern blieben „krisselige Punkte“. Auflösung, DLSS und Probenzahl wurden verdächtigt, alle drei waren unschuldig.
4. Die wahre Ursache lag in der Reihenfolge in der Engine. Danach waren die Ränder glatt, und die Rechnung wurde sogar billiger.

**Ursache der Körnung.** Unreal wertet den Knoten *Conservative Density* aus, BEVOR `ShadowSampleDistance` für die neue Probe gesetzt ist (`UpdateMaterialCloudParam` in `VolumetricCloudMaterialPixelCommon.ush`). Der Knoten sieht den Sonnenabstand der vorigen Probe. Wer dort einen Zufallsversatz „nur für Schattenproben“ einbaut, verschiebt damit auch Sehproben, hier bis zu 110 m.

**Regeln**
- In Conservative Density nie `ShadowSampleDistance` benutzen. Ob eine Probe Sehprobe oder Schattenprobe ist, aus der Lage bestimmen: Liegt der Punkt auf dem Sehstrahl?
- Zufallsversatz auf dem Weg zur Sonne klein halten (ein Viertel des Probenabstands) und jede Sonnenprobe über ihren Abschnitt mitteln. Das ist ruhiger als mehr Proben: 10 statt 16 Sonnenproben genügten.
- **Eingrenzen, bevor man dreht:** dasselbe Bild bei 50 und 100 % Auflösung vergleichen. Wird das Korn nur kleiner, aber nicht schwächer, liegt es nicht an der Auflösung und nicht am Hochrechner.
- Wolken außerhalb des Spiels nachrechnen und Korn in Zahlen messen (Streuung am Rand), dann erst einbauen.
- Form, Farbe und Verteilung nach der Abnahme einfrieren. Danach nur noch am Rauschen arbeiten und die Fläche und Helligkeit gegen das alte Bild prüfen (hier meist höchstens 1 % Abweichung).

**Gemessen:** Deckungskorn am Rand 0,126 auf 0,007, Lichtkorn 29,6 auf 1,7 %. Gleich ruhig bei DLSS 33 bis 100 %.

**Gültige Werte (Unreal 5.9.0, RTX 5090, 4K, Spielprofil hoch bis extrem)**

| Einstellung | Wert | Hinweis |
|---|---|---|
| `r.VolumetricRenderTarget.Mode` | 0 | rechnet ein Viertel der Bildpunkte von 1; nach der Heilung ohne sichtbaren Nachteil |
| `r.VolumetricRenderTarget.PreferAsyncCompute` | 1 | gemessen 1,1 ms weniger in 4K, gleiches Bild; verlangt unter Lumen zwingend `r.VolumetricCloud.ApplyFogLate=1` (Vorgabe 1; `ApplyFogLate 0` aus Teil A nicht damit kombinieren; berichtigt 29.12.2026, Quelltext 5.9.0: VolumetricCloudRendering.cpp:103-106) |
| `r.VolumetricCloud.DistanceToSampleMaxCount` | 6 (sparsam 8) | größer ist billiger |
| `r.VolumetricCloud.ViewRaySampleMaxCount` | 768 (sparsam 256 bis 512) | |
| `r.VolumetricCloud.SampleMinCount` | 16 (sparsam 8 bis 12) | |
| `r.VolumetricCloud.StepSizeOnZeroConservativeDensity` | 3 | Saum der Hülle breiter machen als dieser Sprung (hier 120 m) |
| Sichtproben-Faktor der Wolke | 4 (sparsam 2 bis 2,5) | 8 nur für Standbilder |
| `sg.EffectsQuality` | nie 0 oder 1 | dort fehlen Wolken, oder alle Oberflächen werden neu übersetzt |

**Noch offen:** Bei 6 km dicken Gewitterwolken bleibt an der Unterseite Restkorn, weil sich die Proben auf den langen Weg verteilen.

# Teil A: Technik in Unreal

## Fotorealistische Volumenwolken in Unreal Engine 5.9

Stand: 25.12.2026. Zielbild: Kamera 0–30 m über einem schwedischen See, Tag und Abend, alle Wetterlagen, RTX mit 32 GB.

### Kennzeichnung

- **[B]** belegt aus Primärquelle (Epic-Doku, Originalfolien, installierte 5.9-Engine)
- **[B2]** belegt nur aus Sekundärquelle (fremde Zusammenfassung oder Nachbau), vor Verlass gegenprüfen
- **[A]** abgeleitet oder eigener Startwert, noch nicht in der Szene erprobt

Lokale Belege stammen aus `<Unreal-Ordner>/UE_5.9/Engine/` (Build.version: 5.9.0). Abkürzungen:

- `[SH]` = `Shaders/Private/VolumetricCloud.usf`
- `[REN]` = `Source/Runtime/Renderer/Private/VolumetricCloudRendering.cpp`
- `[RT]` = `Source/Runtime/Renderer/Private/VolumetricRenderTarget.cpp`
- `[COMP]` = `Source/Runtime/Engine/.../VolumetricCloudComponent.h/.cpp`
- `[ADV]` = `Source/Runtime/Engine/Public/Materials/MaterialExpressionVolumetricAdvancedMaterialOutput.h`

### 0. Die wahrscheinliche Ursache der „viereckigen Klötze“

1. **Zu große Schrittweite (Hauptverdacht).**
   - [B] Die Engine rechnet mit höchstens `min(96 × ViewSampleCountScale, 768)` Schritten je Sehstrahl. ([COMP], [REN])
   - [B] Die volle Zahl gilt erst ab `r.VolumetricCloud.DistanceToSampleMaxCount` = 15 km Strahllänge in der Schicht, darunter anteilig weniger (mindestens `SampleMinCount` = 2). ([REN], [SH])
   - [A] Daraus folgt für die Schrittweite bis 15 km: `15000 m / (96 × Scale)`. Bei Scale 1 sind das **156 m**. Eine 1 km dicke Quellwolke wird senkrecht nur etwa 6-mal abgetastet.

   | ViewSampleCountScale | D = 15 km (Standard) | D = 6 km | D = 4 km |
   |---|---|---|---|
   | 1 | 156 m | 62 m | 42 m |
   | 4 | 39 m | 16 m | 10 m |
   | 8 (Deckel 768) | 20 m | 7,8 m | 5,2 m |

   Ist der Strahl länger als D (Horizont), bleibt die Schrittzahl stehen und der Schritt wächst.

2. **Zu grobe Eigenschatten.**
   - [B] Schattenschritte: `min(10 × ShadowViewSampleCountScale, 80)`, Reichweite `ShadowTracingDistance` = 15 km, Verteilung quadratisch `(i/N)²`. ([COMP], [REN], [SH]; der lineare Zweig ist mit `#if 0` abgeschaltet)
   - [A] Mit den Vorgaben ist schon der erste Schattenabschnitt **150 m** lang, der zweite reicht bis 600 m. Beulen kleiner als das werfen keinen Schatten, die Wolke wirkt glatt und flach.

3. **Dichte als hochgezogenes Höhenfeld.**
   - [A] `Dichte = Maske(x,y) und h < Höhe(x,y)` erzeugt zwangsläufig senkrechte Wände. Rauschen, das nur die Höhe stört, ändert daran nichts.
   - [B] Die Spiele bauen umgekehrt: 3D-Rauschen, mit Höhenprofil und Bedeckung umgerechnet, dann **an den Rändern** mit feinerem 3D-Rauschen abgetragen. ([HZD 2015](https://advances.realtimerendering.com/s2015/The%20Real-time%20Volumetric%20Cloudscapes%20of%20Horizon%20-%20Zero%20Dawn%20-%20ARTR.pdf), Folien 34–37)

4. **Weitere Beiträge** [A]: niedrig aufgelöste 2D-Karte (bilineare Facetten), harte Schwelle plus hohe Extinktion (massive glatte Körper), Conservative Density zu eng an der echten Dichte (abgeschnittene Kanten), 3D-Rauschkachel zu groß für die gewünschten Ballen.

**Schnelltest** [A]: `ViewSampleCountScale` 8, `r.VolumetricCloud.DistanceToSampleMaxCount 4`, `r.VolumetricRenderTarget.Mode 3`. Bleiben die Wände senkrecht, liegt es an der Dichtefunktion, nicht am Rendering.

### 1. Was Epic mitliefert

### /Engine/EngineSky/VolumetricClouds (in 5.9 vorhanden) [B]

`m_SimpleVolumetricCloud`, `m_SimpleVolumetricCloud_Inst` (Standardmaterial der Komponente, [COMP]), `CloudGradientTexture`, `CloudWeatherTexture`, `T_CloudMask`, `T_CloudPattern`.

[B] Parameter des Materials (aus der Asset-Datei gelesen): `Cloud_GlobalCoverage`, `Cloud_GlobalDensity`, `Cloud_AlbedoColor`, `Layout_CloudGlobalScale` (in km), `Layout_CloudGlobalPattern`, `Layout_CloudHeightProfile` (je Kanal ein Wolkentyp), `Layout_CloudType`, `Layout_CloudTypeMask`, `Layout_CloudPerTypeScale`, `Layout_GlobalCloudMask`, `Layout_GlobalTexturePlacement`, `Layout_WindControls`, `Noise_Texture3D`, `Noise_Bias`, `Noise_Strength`, `Phase_Controls`, `Multiscatter_Controls`, `Storm_*` (Blitze, Albedo).

- [B] Epic empfiehlt, nur Instanzen im eigenen Projekt anzulegen. ([Materialdoku](https://dev.epicgames.com/documentation/en-us/unreal-engine/volumetric-cloud-material-in-unreal-engine))
- [B] Seit 5.5 ist das Material vereinfacht und neu aufgebaut; ältere Tutorials passen nicht mehr. ([5.5 Release Notes](https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-5-release-notes))

### Plugin „Volumetrics“ (`Engine/Plugins/Experimental/Volumetrics`) [B]

Alle Pfade unter `/Volumetrics/`:

- `Content/Sky/Materials/`: `M_VolumetricCloud_01_FalloffFunction`, `M_VolumetricCloud_02_Profiles_PaintClouds` (plus `_Morning`, `_Small`, Instanzen), `M_VolumetricCloud_02_Profiles_Soft`, `M_VolumetricCloud_03_MultipleProfiles` (plus `_CF_ApproachingStorm`, `_CF_Midday`, `_ED_Storm`, `_Campfire_Master`), `M_VolumetricCloud_03_Profiles_Billowy`, `M_VolumetricCloud_03_SingleProfileExample`, `M_Cloud_LightFunction`
- `Content/Sky/Functions/`: `SampleCloudScatteredLight`, `SampleCloudSunLight`
- `Content/Sky/Blueprints/`: `BP_Volumetric_Cloud_Layer`, `BP_Flat_Cloud_Layer`
- `Tools/CloudCompositing/Maps/`: `Composite_Cloud_Objects`, `Paint_Clouds`
- `Tools/CloudCompositing/Blueprints/`: `BP_PaintClouds`, `BP_CloudMask_Object`, `BP_CloudMaskGenerator`
- `Tools/CloudCompositing/Curves/`: `T_CloudProfileCurves_01` bis `_06` (Höhenprofile)
- `Tools/CloudCompositing/Textures/`: fertige Masken, u. a. `RT_CloudMask_01_StormA/B/C_Tall`

[B2] In 5.2 liefen laut Forum mehrere Beispielmaterialien nicht (leeres Rendertarget `RT_Profiles`); in 5.9 ungeprüft. ([Forum](https://forums.unrealengine.com/t/volumetric-cloud-example-materials-are-possibly-broken-or-lack-documentation/556451))

### Neu in 5.8 / 5.9

- [B] **5.9: keine neuen Wolkenfunktionen.** Die vollständige Seite enthält zu Wolken nur eine Fehlerbehebung (Splitscreen bzw. SceneCaptureCube). ([5.9 Release Notes](https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes))
- [B2] 5.8: TSR-Velocity-Pass läuft jetzt nach der Wolkenrekonstruktion (Leistung, keine Optik). ([Tom Looman](https://tomlooman.com/unreal-engine-5-8-performance-highlights/))
- [B2] Sparse Volume Textures können Heterogeneous Volumes, Volumetric Fog und Volumetric Clouds speisen. ([SVT-Doku](https://dev.epicgames.com/documentation/unreal-engine/sparse-volume-textures-in-unreal-engine))
- [B] Heterogeneous Volumes sind weiter experimentell. ([Doku](https://dev.epicgames.com/documentation/unreal-engine/heterogeneous-volumes-in-unreal-engine))
- [A] Für einen ganzen Himmel bleibt `VolumetricCloud` der richtige Weg; VDB/Heterogeneous Volumes höchstens für einzelne Effektwolken.

### 2. Verfahren der Spiele

### Grundfunktion

`R(v, a, b, c, d) = c + (v − a) · (d − c) / (b − a)` — meist mit `saturate` danach. [B2] ([Tollenaar](https://www.jacktollenaar.top/articles/clouds.html))

[B] Remap statt Multiplikation, weil der Wolkenkern so seine Dichte behält. ([Nubis 2017](https://advances.realtimerendering.com/s2017/Nubis%20-%20Authoring%20Realtime%20Volumetric%20Cloudscapes%20with%20the%20Decima%20Engine%20-%20Final%20.pdf))

### HZD (Schneider 2015)

[B] aus den [Originalfolien](https://advances.realtimerendering.com/s2015/The%20Real-time%20Volumetric%20Cloudscapes%20of%20Horizon%20-%20Zero%20Dawn%20-%20ARTR.pdf):

- Rauschen: 128³ RGBA (R = Perlin-Worley, GBA = Worley steigender Frequenz), 32³ RGB (Worley), 128² Curl
- Wetterkarte: R = Bedeckung, G = Niederschlag, B = Wolkentyp
- Ablauf: 3D-Grundform × Höhensignal → Bedeckung anwenden, unten ausdünnen → Ränder mit dem 32³-Rauschen abtragen, per Curl verzerrt; an der Unterseite invertiert = faserig
- Höhen: Volumenwolken 1500–4000 m, darüber 2D-Schichten; Radius 35 km, ab 15 km Übergang zu Cumulus mit rund 50 % Bedeckung
- 64–128 Sichtschritte; billige Probe mit großem Schritt, bei Treffer einen zurück und fein; 6 Lichtproben im Kegel, die letzte weit entfernt
- Licht: Beer × Henyey-Greenstein × „Powder“ (dunkle Ränder), Powder nur bei Blick in Sonnenrichtung; Umgebungslicht nimmt nach oben zu; Regenwolken absorbieren mehr

[B2] Übliche Ausformung (GPU Pro 7, [Nachbau](https://github.com/erickTornero/realtime-volumetric-cloudscapes/blob/master/shaders/RayMarchingFragment.glsl)), in eigenen Formeln:

```
tief  = 0.625·G + 0.25·B + 0.125·A
basis = R(PerlinWorley, tief − 1, 1, 0, 1) · Höhenprofil(h, Typ)
wolke = saturate(R(basis, 1 − Bedeckung, 1, 0, 1)) · Bedeckung
hoch  = 0.625·r + 0.25·g + 0.125·b          (32³-Textur)
mod   = lerp(hoch, 1 − hoch, saturate(h·10))
dichte = saturate(R(wolke, mod·0.2, 1, 0, 1))
```
Die Konstante 0.2 ist ein Stellwert, keine Norm.

### Nubis Evolved (2022) und Nubis³ (2023, Burning Shores)

Alles [B2] aus der foliengenauen Mitschrift im Projekt [pmndrs/clouds](https://github.com/pmndrs/clouds/tree/main/docs/research) (`hzd-nubis-evolved.md`, `sources/n3.md`); die Originale sind [Evolved](https://advances.realtimerendering.com/s2022/SIGGRAPH2022-Advances-NubisEvolved-NoVideos.pdf) und [Cubed](https://advances.realtimerendering.com/s2023/Nubis%20Cubed%20(Advances%202023).pdf) (zu groß zum Abruf).

```
vertikalprofil = ProfilOben(Typ_oben, h) · ProfilUnten(Typ_unten, h)
P (Formprofil) = vertikalprofil · Bedeckung
2,5D:     dichte = saturate(Rauschen − (1 − P))
Hüllform: dichte = höhenanteil · saturate(Rauschen − (1 − P))^0.27

Voxel (Nubis³):
wispy   = lerp(n.r, n.g, P)
billowy = lerp(0.3·n.b, 0.3·n.a, P^0.25)
n       = lerp(wispy, billowy, Detailtyp)
d       = saturate((P − n) / (1 − n))           (Wert-Erosion)
S'      = saturate(Dichteskala)^4
dichte  = (d · S')^lerp(0.3, 0.6, max(eps, S'))
```

- 2D-Profile als Nachschlagetabellen (min/max Höhe, Bedeckung, Typ unten, Typ oben)
- Voxel: 512×512×64 bei 8 m (4 km × 4 km × 512 m); Detailrauschen kachelt alle **100 m** (`uvw = p_m · 0.01`), in der Nähe zusätzlich „gefaltet“ für 4-fache Frequenz
- Schritt: innen `max(1, 0.08·√t)` m, außen per Distanzfeld; 2.5D: `3 + 60 · d/16384` m
- Umgebungslicht `√(1 − P)`, zusätzlich mit `exp(−Dichte nach oben)` gedämpft
- Cirrus/Altostratus als 2D: je nach Typ streifige, faserige oder runde Rauschtextur mischen, dann `pow(d, 1 − Remap(Bedeckung, 0,1, −0.9, 0.9))`

### Frostbite (Hillaire 2016)

- [B2] Extinktion bei 550 nm: **Stratus 0,04–0,06 /m, Cumulus 0,05–0,12 /m**, Streualbedo ≈ 1 ([Mitschrift](https://github.com/pmndrs/clouds/blob/main/docs/research/frostbite-yusov-hogfeldt.md))
- [B2] Mehrfachstreuung als Oktaven: `L = Σ Streuung(σs·aⁿ, σt·bⁿ, Phase(cⁿ))`, Bedingung `a ≤ b`; ausgeliefert N = 2 (ebd.)
- [B2] Zwei-Keulen-Phase `lerp(HG(g0), HG(g1), w)`; analytische Integration je Schritt, 21 Proben nahe an 512 (ebd.)
- **Widerspruch:** g0 = 0,8, g1 = −0,5, w = 0,5 nennt ein [Projekt](https://github.com/matiaszanolli/ByroRedux/blob/main/docs/engine/skyal.md) unter Hillaire-Verweis; die andere Mitschrift sagt, die Kursunterlagen nennen keine Zahlen. Also nur Startwerte.

Henyey-Greenstein: `p(θ) = (1 − g²) / (4π · (1 + g² − 2g·cosθ)^1,5)`.

### RDR2 und Flight Simulator

- [B2] RDR2 (Bauer, SIGGRAPH 2019): weltweite, zur Laufzeit erzeugte 2-Kanal-Wolkenkarte für zwei Schichten, Froxel plus Raymarching, auch für Spiegelungen und Umgebungslicht-Sonden; keine verlässlichen Zahlen gefunden. ([Kursseite](https://advances.realtimerendering.com/s2019/index.htm))
- **Microsoft Flight Simulator: nicht recherchiert.**

### Kachelgrößen und Schichten für unseren Fall [A]

| Textur | Auflösung | Kachel | je Texel |
|---|---|---|---|
| Wetterkarte (Bedeckung, Typ, Nässe) | 1024² | 40–60 km | 40–60 m |
| Grundform Perlin-Worley | 128³ | 4–6 km | 30–50 m |
| Detail Worley | 32³–64³ | 500–800 m | 10–25 m |
| Feindetail (nah, optional) | 32³ | 100–150 m | 3–5 m |
| Curl 2D | 128² | 1–2 km, Versatz 50–150 m | — |

Kachelgrößen mit krummem Verhältnis wählen, damit keine Wiederholung sichtbar wird.

### 3. Unreal-Einstellungen

### Komponente (Vorgaben [B] aus [COMP] → Startwert [A])

| Eigenschaft | Vorgabe | Startwert |
|---|---|---|
| LayerBottomAltitude (km) | 5 | 1,0–1,2 |
| LayerHeight (km) | 10 | 2,5 (Gewitter 9) |
| ViewSampleCountScale | 1 | 4–8 |
| ShadowViewSampleCountScale | 1 | 3–4 |
| ShadowTracingDistance (km) | 15 | 2–3 |
| ReflectionViewSampleCountScale | 1 | 1–2 |
| StopTracingTransmittanceThreshold | 0,005 | 0,005 |
| TracingStartMaxDistance (km) | 350 | 350 |
| TracingMaxDistance (km) | 50 | 50 |
| SkyLightCloudBottomOcclusion | 0,5 | 0,5–0,8 |

- Die Schicht eng um die Wolken legen, sonst verpuffen Schritte in Leerraum.
- Schatten mit Scale 3 und 3 km: erster Abschnitt 3000/30² ≈ 3 m statt 150 m.

### Konsolenvariablen

| Variable | Vorgabe [B] | Empfehlung [A] |
|---|---|---|
| r.VolumetricRenderTarget.Mode | 0 | 2 im Spiel, 3 für Standbilder/Film (überholt durch Kopfabschnitt 26.12.2026: Mode 0 + `PreferAsyncCompute 1` mit Pflicht `ApplyFogLate 1` unter Lumen; berichtigt 29.12.2026, Quelltext 5.9.0: VolumetricCloudRendering.cpp:103-106) |
| r.VolumetricRenderTarget.UpsamplingMode | 4 | 4 |
| r.VolumetricCloud.DistanceToSampleMaxCount | 15 | 4–6 |
| r.VolumetricCloud.ViewRaySampleMaxCount | 768 | 768 |
| r.VolumetricCloud.SampleMinCount | 2 | 16 |
| r.VolumetricCloud.ReflectionRaySampleMaxCount | 80 | 128 |
| r.VolumetricCloud.Shadow.ViewRaySampleMaxCount | 80 | 80 |
| r.VolumetricCloud.StepSizeOnZeroConservativeDensity | 1 | 1 |
| r.VolumetricCloud.HighQualityAerialPerspective | 0 | 1 (Abend) |
| r.VolumetricCloud.ShadowMap.MaxResolution | 2048 | 2048–4096 |
| r.VolumetricCloud.ShadowMap.SpatialFiltering | 1 | 2 bei Flimmern |
| r.VolumetricCloud.EmptySpaceSkipping | 0 | erst testen |

[B] Vorgaben aus [REN] und [RT].

Modi: [B] 0 = Viertel-Tracing, Halb-Rekonstruktion; 1 = halb; 2 = volle Ausgabe, **keine Überschneidung mit opaken Meshes**; 3 = Film, volles Tracing ([RT]). Epic nennt 2 als hochwertigen Modus für Bodenansicht. ([Komponentendoku](https://dev.epicgames.com/documentation/en-us/unreal-engine/volumetric-cloud-component-in-unreal-engine))

### Volumetric Advanced Output

[B] aus [ADV]: Vorgaben PhaseG/G2/Blend = 0, MS-Oktaven 0 (höchstens 2), Contribution/Occlusion/Eccentricity 0,5, `bGroundContribution` aus, `bGrayScaleMaterial` aus, `bRayMarchVolumeShadow` an, `PerSamplePhaseEvaluation` aus. ConservativeDensity ist ein Vektor; X ≤ 0 überspringt die teure Materialauswertung.

[B] Mischung: `Phase = HG(G) + Blend · (HG(G2) − HG(G))`; je Oktave werden Streuung mit Contribution, Extinktion mit Occlusion skaliert und die Phase mit Eccentricity Richtung isotrop gemischt. ([SH])

[A] Startwerte: G = 0,8 · G2 = −0,3 · Blend 0,3 · Oktaven 2 · Contribution 0,5 · Occlusion 0,5 (Contribution ≤ Occlusion) · Eccentricity 0,5 · Ground Contribution an · Gray Scale an · Ray March Volume Shadow an.

**Achtung Vorzeichen:** Der Tooltip in [ADV] ist widersprüchlich formuliert, die Materialdoku sagt „positiv = vorwärts“. Test: Gegen die Sonne müssen die Ränder leuchten.

[B] Die Extinktion des Volume-Materials wirkt je **Meter** (`exp(−σ · dt_Meter)` in [SH]). Werte aus Frostbite also direkt verwenden.

### Bekannte Fehler und Lösungen

| Fehlerbild | Ursache / Lösung |
|---|---|
| Klötze, Treppen, glatte Wände | Abschnitt 0 [A] |
| Körnigkeit, Wimmeln | [B] Blaurauschen-Jitter wechselt über 8 Frames ([SH]); [A] mehr Schritte, TSR, Mode 2/3, Extinktion nicht zu hoch, keine Frequenzen unter 2 Schrittweiten |
| Schlieren / Nachbilder | [B2] `r.VolumetricRenderTarget.Mode 0` ([Forum](https://forums.unrealengine.com/t/having-a-volumetric-cloud-after-image-problem/635131)); [A] Wind langsam, Modus 2/3 |
| Flimmern von Laub/Masken vor Wolken | [B2] Mode 2 half ([Forum](https://forums.unrealengine.com/t/material-with-opacity-mask-flickers-when-viewed-in-front-of-volumetric-clouds/755018)) |
| Gezackte Wolkenränder an Objekten (5.8.0) | [B2] `r.VolumetricCloud.ApplyFogLate 0` probieren, UE-388294 ([Forum](https://forums.unrealengine.com/t/ue5-8-volumetric-cloud-opaque/2746561)); in 5.9 ungeprüft — Achtung: unter Lumen + `r.VolumetricRenderTarget.PreferAsyncCompute=1` verlangt 5.9.0 zwingend `ApplyFogLate=1` (berichtigt 29.12.2026, Quelltext 5.9.0: VolumetricCloudRendering.cpp:103-106) |
| Streifen | [B2] 8-Bit-Rauschen mit schmalem Remap-Bereich ([PR](https://github.com/quat3d/quat-3d/pull/316)); [A] unkomprimiert bzw. 16 Bit, Jitter anlassen |
| Flimmernde Wolkenschatten | [B2] SpatialFiltering bzw. Shadow Ray Sample Count Scale erhöhen |

### 4. Kostenlose, frei nutzbare Wolken

| Quelle | Lizenz | Eignung Bodenansicht |
|---|---|---|
| Engine-Inhalte und Volumetrics-Plugin (Abschnitt 1) | Unreal Engine EULA, in UE-Projekten nutzbar | Sehr gut als Vorlage |
| [JangaFX Free VDB, Cloud Pack (10 Stück)](https://jangafx.com/software/embergen/download/free-vdb-animations) | [B2] CC0 | Einzelwolken über Heterogeneous Volumes; kein ganzer Himmel |
| [Walt Disney Cloud Data Set](https://media.disneyanimation.com/uploads/production/data_set_asset/6/asset/License_Cloud.pdf) | [B] CC BY-SA 3.0 (Namensnennung, Weitergabe gleich) | Eine Cumulus-VDB (ca. 2,9 GB, auch verkleinert); Share-Alike beachten |
| [OpenClouds](https://github.com/OpenLevelKit/OpenClouds) | [B] MIT (Beispielprojekt „CloudLab“ mit eigenen Bedingungen) | Nutzt VolumetricCloud, nur 5.9, zehn Gattungen; experimentell, ohne volumetrische Schattenkarte |
| [CorvaeOboro/clouds_unreal](https://github.com/CorvaeOboro/clouds_unreal) | [B2] CC0-1.0 | Raymarching-Material für VDB-Texturen; Nischennutzen |

Nicht empfohlen bzw. ungeklärt:

- **Fab:** Kostenlose Wolken mit geprüfter Lizenz wurden nicht gefunden. Angebote mit „Allows usage with AI: No“ bzw. NoAI-Kennzeichen ausschließen. NoAI gibt es nur unter der Fab Standard License. ([Fab-Lizenzen](https://dev.epicgames.com/documentation/en-us/fab/licenses-and-pricing-in-fab))
- [mxcop/vapor](https://github.com/mxcop/vapor), KamilKRB-Gumroad-Paket, Nubis Voxel Cloud Pack: Lizenz nicht verifiziert.

Nichts wurde heruntergeladen, keine Lizenz angenommen.

### 5. Wind, Werden und Vergehen, Schatten, See, Gottesstrahlen

**Wind** [A]
- Alle Proben in Metern verschieben: `p_probe = p − Windrichtung · Versatz`. [B2] Nubis macht genau das.
- Versatz als Parameter aus Blueprint/C++ aufaddieren (Material Parameter Collection), nicht `Time × Geschwindigkeit`, sonst Sprünge bei Windwechsel.
- Scherung: Versatz × (1 + 0,3 · Höhenanteil). Detailrauschen 1,5- bis 3-mal so schnell wie die Grundform, leicht aufwärts („Quellen“). Grundwerte 3–8 m/s, Sturm 15–25 m/s.

**Entstehen und Vergehen** [A]
- Bedeckung der Wetterkarte mit einer zweiten, langsam anders treibenden Rauschkarte modulieren; Zellen mit Phase 0→1 wachsen (Bedeckung und Oberkante steigen), dann Extinktion senken und Erosion erhöhen.
- Wetterwechsel: alle Parameter über 30–120 s zwischen zwei Sätzen blenden.

**Wolkenschatten am Boden**
- [B] Directional Light: „Cast Cloud Shadows“, „Cloud Shadow Extent“, „Cloud Shadow Map Resolution Scale“, „Cast Shadows on Atmosphere / on Clouds“. ([Doku](https://dev.epicgames.com/documentation/en-us/unreal-engine/volumetric-cloud-component-in-unreal-engine))
- [A] Extent auf 10–20 km verkleinern (schärfer), Shadow Strength 0,8–1.

**Spiegelung im See**
- [B] Wolken werden nicht geraytraced; in Raytracing-Spiegelungen erscheinen nur Wolken aus dem Sky Light. (ebd.)
- [B] Sky Light mit Real Time Capture verteilt die Aufnahme nicht starr über 9 Frames, sondern über 12 Zustände mit variablem `r.SkyLight.RealTimeReflectionCapture.TimeSlice.SkyCloudCubeFacePerFrame` [1..6] (Vorgabe 2; „9 Frames“ ist veraltete Doku-Pauschale; berichtigt 29.12.2026, Quelltext 5.9.0: ReflectionEnvironmentRealTimeCapture.cpp:53-57,1324-1339). (ebd.)
- [A] Real Time Capture an, Cubemap 512 statt 128; reicht das bei glattem Wasser nicht, Planar Reflection oder SceneCapture testen (teuer). ReflectionViewSampleCountScale 1–2.

**Gottesstrahlen** [A]
- „Cast Shadows on Atmosphere“ plus Wolkenschattenkarte, dazu leichter Exponential Height Fog mit Volumetric Fog (Dunst über dem See).
- „Light Shaft Occlusion/Bloom“ am Directional Light sparsam als Zusatz.
- Ob der Volumetric Fog die Wolkenschatten in 5.9 sichtbar übernimmt, ist nicht belegt und muss getestet werden.

### Offen / unsicher

- Microsoft Flight Simulator nicht recherchiert; RDR2 ohne Zahlen.
- Nubis Evolved/Cubed nur aus zweiter Hand.
- Alle mit [A] markierten Startwerte sind ungetestet; Leistungskosten bei Scale 8 und Mode 3 nicht gemessen.

### BEST-PRACTICES-KANDIDATEN

1. UE 5.9: Wolken-Schrittweite = `DistanceToSampleMaxCount / (96 × ViewSampleCountScale)`; für Bodenansicht beide Werte gemeinsam setzen. Quelle: [REN], [COMP], [SH].
2. ShadowTracingDistance auf 2–3 km senken (quadratische Verteilung, sonst 150-m-Erstschritt). Quelle: [SH], [COMP].
3. Dichte nach Remap/Erosion aus 3D-Rauschen aufbauen, nie als extrudiertes Höhenfeld. Quelle: HZD 2015.
4. Extinktion direkt in 1/m: Stratus 0,04–0,06, Cumulus 0,05–0,12. Quelle: Hillaire (sekundär).
5. MS in UE: Contribution ≤ Occlusion. Quelle: Hillaire (sekundär), [SH].
6. Engine-Quelltext der installierten Version ist die schnellste verlässliche Quelle für CVars und Vorgaben.

### BUG-KANDIDATEN

1. **Klotzige/glatte Wolken mit Standardwerten** — 156 m Schritt bei Scale 1; Fix: Scale 4–8, DistanceToSampleMaxCount 4–6. UE 5.9. Quelle: [REN], [COMP] (Ableitung).
2. **Flache Eigenschatten** — ShadowTracingDistance 15 km, 10 Proben; Fix: 2–3 km, Scale 3–4. UE 5.9.
3. **Gezackte Wolkenränder, ApplyFogLate** — UE 5.8.0, UE-388294; Fix: CVar 0 nur ohne Lumen + `PreferAsyncCompute=1` testen, sonst verlangt 5.9.0 zwingend `ApplyFogLate=1` (berichtigt 29.12.2026, Quelltext 5.9.0: VolumetricCloudRendering.cpp:103-106). [Forum](https://forums.unrealengine.com/t/ue5-8-volumetric-cloud-opaque/2746561)
4. **Maskiertes Laub flimmert vor Wolken** — UE 5.0/5.1; Mode 2. [Forum](https://forums.unrealengine.com/t/material-with-opacity-mask-flickers-when-viewed-in-front-of-volumetric-clouds/755018)
5. **Beispielmaterialien des Volumetrics-Plugins leer** — UE 5.2. [Forum](https://forums.unrealengine.com/t/volumetric-cloud-example-materials-are-possibly-broken-or-lack-documentation/556451)
6. **Wolken fehlen in Raytracing-Spiegelungen** — dokumentierte Grenze; Sky Light Capture nutzen.

### Das sollten wir jetzt konkret tun

**1. Rendering reparieren (Minuten, größte Wirkung)**
ViewSampleCountScale 8 · DistanceToSampleMaxCount 5 (≈ 6,5 m) · ShadowViewSampleCountScale 4 · ShadowTracingDistance 2,5 · Mode 2 · SampleMinCount 16. Danach auf 6/4 zurückdrehen, wenn das Bild gleich bleibt. Wirkung am Schnelltest aus Abschnitt 0 prüfen.

**2. Referenz danebenstellen**
`m_SimpleVolumetricCloud_Inst` und `M_VolumetricCloud_03_Profiles_Billowy` mit denselben Komponentenwerten ansehen. Sehen die gut aus, liegt der Rest am eigenen HLSL.

**3. Dichtefunktion im Custom-Knoten neu**

```
h      = NormAltitudeInLayer (0..1)
w      = Wetterkarte(p.xy − Wind)            R Bedeckung, G Typ, B Nässe
oben   = lerp(0.2, 1.0, w.G)
profil = saturate(R(h, 0, 0.07, 0, 1)) · saturate(R(h, 0.4·oben, oben, 1, 0))
P      = w.R · profil                         -> Kuppel statt Wand
q      = p + CurlVersatz · (1 − h) · 100 m
n1     = Basis3D(q / 5000 m)
grund  = R(n1.r, dot(n1.gba, (0.625,0.25,0.125)) − 1, 1, 0, 1)
g      = saturate(R(grund, 1 − P, 1, 0, 1))
n2     = Detail3D((q − WindDetail) / 600 m)
d      = dot(n2.rgb, (0.625,0.25,0.125))
d      = lerp(d, 1 − d, saturate(h·5))        unten faserig, oben ballig
dichte = saturate(R(g, d·0.35, 1, 0, 1))
sigma  = dichte · sigmaMax · lerp(0.4, 1.0, saturate(h·3))
```
Alles [A]. Vorzeichen des Worley-Rauschens an der eigenen Textur prüfen (Ballen = invertiertes Worley). Volumentexturen mit festem Mip (`SampleLevel`) lesen, Mip mit der Entfernung anheben. ConservativeDensity = `w.R > 0` bzw. P vor der Erosion, immer großzügiger als die echte Dichte.

**4. Licht**
Albedo 0,99 · G 0,8 / G2 −0,3 / Blend 0,3 · Oktaven 2 · 0,5/0,5/0,5 · Ground Contribution an · Sky Atmosphere plus Sky Light Real Time Capture · Per Sample Atmospheric Light Transmittance für Abendrot testen.

**5. Wetter-Voreinstellungen** (Startwerte [A])

| Wetter | Basis m | Oberkante m | Bedeckung | σ max /m |
|---|---|---|---|---|
| Heiter (Quellwolken) | 1200 | 2200 | 0,25–0,40 | 0,08 |
| Wechselnd | 1100 | 3000 | 0,50–0,65 | 0,08 |
| Bedeckt (Sc/St) | 700 | 1400 | 0,90–1,0 | 0,05 |
| Regen (Ns) | 600 | 3200 | 1,0 | 0,07, unten Albedo 0,9 |
| Gewitter (Cb) | 900 | 9500 | 0,6–0,9, Amboss | 0,12 |
| Schleier (Ci/Cs) | 7000 | 7500 | 0,3–0,8 | 0,002 |

Schleierwolken als eigene 2D-Schicht (streifige Textur) auf einer Himmelskuppel statt in derselben Volumenschicht; sonst muss die Schicht 7 km dick werden. Gewitter als eigenes Preset mit eigenem Höhenprofil.

**6. See, Schatten, Strahlen** nach Abschnitt 5, erst wenn Form und Licht stimmen.

**7. Abnahme** von 0, 2 und 30 m: Mittag, Abend (Sonne 3–8°), Gegenlicht; Wände, Rauschen, Nachbilder, Kachelwiederholung prüfen und GPU-Zeit der Wolken messen (`stat gpu`).

# Teil B: Echte Wolken

## Echte Wolken vom Boden aus: Maße, Form, Licht (Südwestschweden, Sommer)

Stand: 25.12.2026. Zweck: fotorealistischer Nachbau in Unreal 5.9.

### 0. So sind die Zahlen zu lesen

- **[1]–[31]** = Quelle (Liste in Abschnitt 15). Vieles stammt aus den Zusammenfassungen der Websuche; selbst geöffnet wurden [1], [2], [3], die Fotos und der Engine-Shader.
- **(S)** = Schätzung bzw. Lehrbuchwissen, in dieser Recherche NICHT an einer Quelle geprüft.
- **(R)** = eigene Rechnung.
- Zuggeschwindigkeiten und die meisten Lebensdauern und Knollengrößen sind (S). Dafür wurde keine belastbare Quelle gefunden.

### 1. Die fünf wichtigsten Regeln gegen "weiße Klötzer"

1. Cumulus über Land ist meist **flacher als breit** (Höhe/Breite unter 1, "Pfannkuchen") [8]. Ausnahme: congestus und Cb.
2. Größen folgen einem Potenzgesetz: viele kleine, wenige große. n(D) ~ D^-1,7 für kleine Wolken, D^-3,1 für große [9].
3. Unterseite flach, grau, für alle Wolken eines Feldes auf **gleicher Höhe**; Oberseite knollig [1][4].
4. Umriss fraktal: Flächen-Umfang-Dimension etwa 1,35 [13] (auf großen Skalen gemessen, für 100 m extrapoliert).
5. Wolken sind nie überall gleich hart: wachsende Kuppen scharf, Leeseite, Basisränder und alternde Teile ausgefranst (S, auf den Fotos so gesehen).

### 2. Gemeinsame Grundlagen

### 2.1 Höhenstockwerke (gemäßigte Breiten)

| Stockwerk | Gattungen | Höhe |
|---|---|---|
| tief | St, Sc, Cu, Cb | 0–2 km [3] |
| mittel | Ac, As, Ns | 2–7 km; As reicht oft höher, Ns in die anderen Stockwerke [3] |
| hoch | Ci, Cc, Cs | 5–13 km [3] |

SMHI: tiefe Wolken haben die Basis zwischen Boden und 2 km [4].

### 2.2 Basishöhe aus dem Wetter

- Basis in Metern etwa 125 × (Temperatur minus Taupunkt in K) (S). Beispiel: 20 °C, Taupunkt 10 °C ergibt 1250 m.
- Die Grenzschicht unter flachem Cumulus ist etwa so hoch wie dieses Kondensationsniveau [10].

### 2.3 Extinktion (Unreal rechnet in 1/m)

- Im Engine-Shader `<Unreal-Ordner>/UE_5.9/Engine/Shaders/Private/VolumetricCloud.usf` wird die Extinktion mit **Metern** verrechnet (Zeilen 1022 und 1389: `ShadowDtMeter`, `dtMeters`). Die Materialwerte sind also 1/m.
- Formel: Extinktion [1/m] ≈ 1,5 × Flüssigwassergehalt [g/m³] / effektiver Tropfenradius [µm] (R). Sie hängt kaum von der Farbe ab [14].
- Flüssigwasser [g/m³]: St/Sc 0,1–0,5; Ac/As/Ns 0,2–0,5; junger Cu 0,2–0,5; reifer Cu 0,5–1; congestus/Cb 0,5–3; Cirrus etwa 0,03 [15][16].
- Wasserwolken liegen nach Mie-Rechnung bei etwa 0,048–0,15 1/m, Stratus etwa 0,048, Strahlungsnebel etwa 0,009 [17].

### 2.4 Wie dunkel ist die Basis? (R)

Zweistromnäherung mit Asymmetrie g = 0,85, Sonne hoch, Boden dunkel:

| optische Dicke | Durchlass nach unten | Rückstreuung (helle Seite) |
|---|---|---|
| 1 | 93 % | 7 % |
| 5 | 73 % | 27 % |
| 10 | 57 % | 43 % |
| 30 | 31 % | 69 % |
| 60 | 18 % | 82 % |
| 100 | 12 % | 88 % |

Daraus als Bildziel (S, linear vor dem Tonemapping):
- Cu humilis: Basis 45–70 % der sonnigen Seite
- Cu mediocris: 30–50 %
- congestus: 15–30 %
- Cb: 5–15 %

WMO: Die Cu-Basis ist bei jeder Beleuchtung grundsätzlich grau [1].

### 2.5 Perspektive und Horizont (R)

| Basishöhe | letzte sichtbare Wolke (geometrisch) | Entfernung bei 5° Höhenwinkel | bei 2° |
|---|---|---|---|
| 1 km | 113 km | 11 km | 27 km |
| 4 km | 226 km | 44 km | 95 km |
| 9 km | 339 km | 95 km | 183 km |

(5° und 2° mit Erdkrümmung gerundet.)

- Zum Horizont hin werden Wolken kleiner, liegen dichter, überdecken sich; die Lücken verschwinden. Man sieht Seiten statt Unterseiten (S).
- Im Dunst sinkt der Kontrast, ferne Wolken werden gelblich bis blaugrau und gehen ohne Kante in den Himmel über (S).
- Schichten werden am Horizont zu dünnen waagerechten Streifen (eigene Bilder 00771, 01503).

### 3. Schönwetter: Cumulus humilis

| Merkmal | Wert |
|---|---|
| Unterkante | 500–2000 m, im Sommer um 1000 m [5]; Tagesgang: steigt bis Nachmittag (S) |
| Dicke | einige zehn bis einige hundert Meter [2] |
| Breite | meist unter 1 km [11]; Feld 50 m bis 1 km (S) |
| Höhe/Breite | 0,2–0,6 (S); immer unter 1 [8] |
| Größenverteilung | n(D) ~ D^-1,7 [9] |
| Abstand | etwa 2,7–3,1 × Basishöhe [12]; Wolkenstraßen 2–3 × Grenzschichthöhe [11] |
| Anordnung | Grüppchen; bei Wind Reihen parallel zum Wind [11] |
| Bedeckung | 1/8 bis 3/8 (S) |
| Zug | 3–10 m/s mit dem Wind in Wolkenhöhe (S) |
| Lebensdauer | 5–20 min je Wolke, Feld vormittags bis abends (S) |
| Werden/Vergehen | erst Fetzen, dann flache Basis und kleine Kuppen; Zerfall von den Rändern, Löcher, graue Fetzen, keine Schrumpfung als Ganzes (S) |
| Extinktion | 0,03–0,08 1/m (R aus [15]) |
| optische Dicke | 3–20 (R/S) |
| Knollen | 50–200 m, Unterknollen 15–50 m (S) |

### 4. Heiter: Cumulus mediocris und congestus

| Merkmal | mediocris | congestus |
|---|---|---|
| Unterkante | 800–1800 m (S, Rahmen [5]) | wie links |
| Dicke | einige hundert m bis etwa 2 km [2] | teils über 5 km [2] |
| Breite | 0,5–2 km (S) | 1–5 km (S) |
| Höhe/Breite | 0,6–1,0 (S) | 1–3 (S) |
| Bedeckung | 2/8 bis 5/8 (S) | 3/8 bis 6/8 (S) |
| Anordnung | gemeinsame Basishöhe [4], Gruppen | einzelne Türme zwischen kleinen Cu, Flankenlinien (S) |
| Zug | 5–12 m/s (S) | 5–12 m/s (S) |
| Lebensdauer | 10–40 min (S); ab über 15 min ist eine Reifephase erkennbar [18] | 20–60 min (S) |
| Wachstum | Blasen steigen nacheinander 2–5 m/s (S) | neue Türme an der Luvseite, alte zerfransen (S) |
| Extinktion | 0,05–0,1 1/m (R) | 0,08–0,2 1/m (R) |
| optische Dicke | 10–40 (S) | 40–100 (S) |
| Knollen (3 Stufen) | 200–400 / 60–120 / 15–40 m (S) | 300–1000 / 100–300 / 20–80 m (S) |

Die Art hängt vom Abstand zwischen Basis und Sperrschicht ab: klein ergibt humilis, mittel mediocris, groß congestus [2]. An einer Sperrschicht breiten sich die Kuppen zu Sc/Ac aus [2]. Bei frischem Wind sind die Basen unregelmäßig und zerrissen [2].

### 5. Wechselnd: Stratocumulus mit Lücken

| Merkmal | Wert |
|---|---|
| Unterkante | 500–2000 m [3][4] |
| Dicke | 200–600 m (S) |
| Elementgröße | scheinbare Breite über 5° [6], bei 1,5 km Höhe also über 130 m (R); typisch 0,3–2 km (S) |
| Höhe/Breite | 0,1–0,4 (S) |
| Anordnung | Ballen, Walzen, Bänder; großräumig offene oder geschlossene Zellen von 10–40 km [19] (über Meer gemessen), Spanne 10–100 km [20] |
| Bedeckung | 4/8 bis 7/8 (S) |
| Zug | 5–12 m/s (S) |
| Lebensdauer | Schicht Stunden, einzelnes Element 15–60 min (S) |
| Extinktion | 0,03–0,08 1/m (R aus [15][16]) |
| optische Dicke | 5–30 (S) |
| Unterseite | wellig, Relief 50–200 m, dunkle Bäuche und helle dünne Nähte (S) |

### 6. Bedeckt: Stratus, Stratocumulus, Altostratus

| Merkmal | Stratus | Sc (geschlossen) | Altostratus |
|---|---|---|---|
| Unterkante | 0–600 m (S), Rahmen 0–2 km [3] | 500–2000 m [3] | 2–7 km [3] |
| Dicke | 100–500 m (S) | 300–800 m (S) | 1–3 km (S) |
| Bedeckung | 8/8 (S) | 7/8–8/8 (S) | 8/8 (S) |
| Zug | 3–10 m/s (S) | 5–12 m/s (S) | 10–20 m/s (S) |
| Lebensdauer | Stunden (S) | Stunden (S) | Stunden (S) |
| Extinktion | 0,03–0,09 1/m (R, [17]: 0,048) | 0,03–0,08 1/m (R) | 0,003–0,02 1/m (S) |
| optische Dicke | 5–40 (S) | 10–40 (S) | 3–20 (S) |
| Aussehen | gleichförmig grau, schwache großflächige Flecken | Wülste, hell-dunkel im Raster von 0,3–2 km | Schleier, Sonne wie hinter Mattglas [21], kein Schatten am Boden |

Kein Halo bei Altostratus (S).

### 7. Dauerregen: Nimbostratus mit Stratus fractus

| Merkmal | Nimbostratus | Stratus fractus (Fetzen) |
|---|---|---|
| Unterkante | um 1000 m [22], im Regen diffus, teils tiefer (S) | 100–600 m (S), unter Regenwolken [23] |
| Oberkante/Dicke | viele km [22], Dicke 2–5 km (S) | 50–200 m (S) |
| Größe | Hunderte km (Frontensystem) (S) | 50–500 m (S) |
| Höhe/Breite | unter 0,02 (S) | 0,2–0,5 (S) |
| Bedeckung | 8/8 | 1/8–6/8 (S) |
| Zug | 8–15 m/s (S) | 5–15 m/s, sichtbar schneller als die Decke (R/S, weil näher) |
| Lebensdauer | 6–24 h (S) | 1–10 min, ständig neu (S) |
| Extinktion | 0,01–0,04 1/m (S) | 0,01–0,05 1/m (S) |
| optische Dicke | 30–100+ (S) | 1–5 (S) |
| Sichtweite im Regen | 2–10 km (S), Extinktion der Luft = 3,9 / Sichtweite (S) | |

Keine erkennbare Unterkante: nasses, strukturarmes Grau, davor dunklere weiche Fetzen (Foto Ns1.jpg [28]).

### 8. Schauer

| Merkmal | Wert |
|---|---|
| Wolke | congestus oder kleiner Cb; Basis 500–1500 m [7] |
| Oberkante | 3–8 km (S) |
| Breite | 2–10 km, Regenschacht 1–5 km (S) |
| Höhe/Breite | 0,5–2 (S) |
| Anordnung | Einzelzellen mit blauem Himmel dazwischen, Abstand 10–50 km (S) |
| Bedeckung | 3/8–6/8 (S) |
| Zug | 5–15 m/s (S) |
| Lebensdauer | Zelle 30–60 min [24] |
| Regenschacht | graue, schräge Streifen; oben dicht, unten ausdünnend; Virga verdunstet vor dem Boden (S) |
| Extinktion | Wolke 0,05–0,2 1/m (R); Schacht 0,0003–0,002 1/m (S) |

### 9. Gewitter: Cumulonimbus, Amboss, Böenlinie

| Merkmal | Wert |
|---|---|
| Basis | 500–1500 m [7] |
| Oberkante | mindestens 5–10 km [7]; Tropopause 10–13 km, Überschießen 1–2 km [25] |
| Turmbreite | 5–15 km (S) |
| Amboss | 20–100+ km breit, in Windrichtung der Höhe verlängert, faserig weich (S) |
| Höhe/Breite (Turm) | 0,8–2 (S) |
| Mammatus | Beutel 250 m bis 8 km, meist 1–3 km breit; 0,3–1,1 km, meist etwa 0,5 km tief [26] |
| Böenlinie | lückenlose Zellenkette [27], Länge 50 bis über 500 km (S) |
| Shelf Cloud (Arcus) | keilförmig, km-lang vor der Linie [27]; Unterkante 300–1000 m (S), geschichtete Lippen, darunter zerfetzt und turbulent (S) |
| Zug | 8–20 m/s (S) |
| Lebensdauer | Einzelzelle 30–60 min, Mehrzeller Stunden [24] |
| Extinktion | Turm 0,1–0,3 1/m (R aus [15]); Amboss (Eis) 0,001–0,01 1/m (S) |
| optische Dicke | 100–300 (S) |
| Licht | Basis schiefergrau bis blaugrau, 5–15 % der sonnigen Flanke (S); oben gleißend weiß; heller Streifen am Horizont unter der Basis (S) |
| Blitz | Aufleuchten von innen, 0,1–0,5 s, mehrfach flackernd (S) |

### 10. Schleierwolken: Cirrus, Cirrostratus, Halo

| Merkmal | Cirrus | Cirrostratus |
|---|---|---|
| Höhe | 5–13 km [3], Sommer in Schweden meist 7–11 km (S) | wie links |
| Dicke | 0,3–2 km (S); unsichtbar dünne nie über 2 km [29] | 1–3 km (S); bei optischer Dicke um 1 mindestens 0,5 km [29] |
| Größe | Fäden und Haken, 1–30 km lang, 0,1–1 km breit (S) | ganzer Himmel, Hunderte km |
| Bedeckung | 1/8–5/8 (S) | 6/8–8/8 (S) |
| Zug | 20–50 m/s, wirkt wegen der Höhe langsam (S) | wie links |
| Lebensdauer | Stunden (S) | Stunden (S) |
| Extinktion | 0,0001–0,002 1/m (S) | 0,0001–0,001 1/m (S) |
| optische Dicke | 0,03–3; unter 0,03 praktisch unsichtbar [30], unter 0,1 "subvisuell" [29] | 0,1–3 (S) |

Halo: Ring mit 22° Radius durch zufällig ausgerichtete sechseckige Eiskristalle [31]; nur ein Teil der Cirren zeigt ihn (rund 25 % in einer Studie, 9–22 % der Cs-Himmel in einer anderen) [31]. Innen scharf und leicht rötlich, außen weich bläulich-weiß, Himmel innerhalb des Rings etwas dunkler; Nebensonnen links und rechts bei tiefer Sonne (S).

### 11. Schäfchenwolken: Altocumulus (und Cirrocumulus)

| Merkmal | Wert |
|---|---|
| Höhe | 2–7 km [3] |
| Dicke | 100–500 m (S) |
| Elementgröße | scheinbar 1–5° [6]; bei 4 km Höhe 70–350 m (R). Cirrocumulus unter 1° [6] |
| Höhe/Breite | 0,3–0,8 (S) |
| Anordnung | Felder, Bänder, Wellen (Wellenlänge 0,5–2 km, S), regelmäßig aber nie exakt |
| Bedeckung | 3/8–7/8 (S) |
| Zug | 10–20 m/s (S) |
| Lebensdauer | Element 10–30 min, Feld Stunden (S) |
| Extinktion | 0,01–0,05 1/m (S) |
| optische Dicke | 1–15 (S) |
| Licht | dünne Elemente durchscheinend weiß, dicke mit grauer Seite; Ränder weich (S) |

### 12. Abendhimmel mit beleuchteten Unterseiten

| Merkmal | Wert |
|---|---|
| Ursache | langer Lichtweg streut Blau weg, Rot bis Orange trifft die Wolke [32] |
| Reihenfolge | tiefe Wolken färben sich kurz vor Untergang, Cirrus danach tiefrot [32] |
| Intensität | kräftiges Scharlach/Orange vor allem an Ci und Ac, selten an St/Sc [33] |
| Wann Unterseiten glühen | Sonne etwa +3° bis −6° und freie Lücke am Westhorizont (S) |
| Wie lange beleuchtet (R) | Erdschatten bei 1 km Höhe bis etwa −1,0°, bei 5 km bis −2,3°, bei 9 km bis −3,0° (geometrisch); mit Brechung und Dämmerlicht etwas länger (S) |
| Südwestschweden Ende Juni | Sonne sinkt sehr flach, Dämmerung dauert lange, die Nacht wird nicht richtig dunkel (S) |
| Farbfolge | Gold, Orange, Rosa, Violettgrau; im Schatten blaugrau (S) |


### 13. Nach dem Regen

| Merkmal | Wert |
|---|---|
| Tiefe Fetzen | Stratus fractus 50–300 m über Wald und Hängen, steigen auf und lösen sich in 1–10 min (S) |
| Seenebel | flache Schwaden 1–20 m über dem Wasser, wenn die Luft kälter als das Wasser ist (S) |
| Obere Reste | aufreißende Sc/Ac, darüber Cirrus (S) |
| Neue Cu | bei Sonne nach 30–90 min, niedrige Basis (S) |
| Luft | sehr klar, Sichtweite 30–60 km, satte Farben (S) |
| Regenbogen | 42° um den Sonnengegenpunkt, Nebenbogen 51°, nur bei Sonne unter 42° (S) |
| Bedeckung | von 7/8 auf 3/8 in 1–2 h (S) |

### 14. Form und Licht (für alle Lagen)

### Form
- **Unterseite Cu:** flach, aber nicht glatt: leicht wellig (10–50 m), dünne Fransen am Rand, Dunkelheit fleckig (S). Scharf aus der Ferne, aus der Nähe diffus über 20–50 m (S).
- **Oberseite:** Blumenkohl in mindestens 3 Stufen, jede Stufe etwa 3–4 mal kleiner; feinste sichtbare Stufe 10–20 m (S).
- **Hart:** aktiv wachsende Kuppen. **Weich:** Leeseite, zerfallende Teile, Eis (Amboss, Cirrus), Regen (S; Foto [34]).
- **Scherung:** Türme neigen sich mit dem Höhenwind (S).

### Licht
- Sonne im Rücken: Kuppen mit deutlichen Helligkeitsunterschieden, Relief sichtbar [1].
- Seitenlicht: starke Schattierung [1].
- Gegenlicht: Wolke relativ dunkel mit extrem hellem Saum ("Silberrand") [1].
- Cu wirkt etwas weniger weiß als Cirrus; Ränder können vor Cirrus grau wirken [1].
- Ursache Silberrand: stark vorwärts gerichtete Streuung, Asymmetrie etwa 0,85 (S). In Unreal: Phase A etwa +0,8, Phase B etwa −0,3, Blend 0,3–0,5 als Startwert (S); Parameternamen [35].
- Albedo der Tropfen fast 1 (S): Grau entsteht durch Selbstschatten, nicht durch graue Farbe. Mehrfachstreuung einschalten [35].
- Dünne Ränder (optische Dicke unter 1, bei 0,05 1/m also unter 20 m) lassen den Himmel durchscheinen (R).

### Gesehene Fotos (Wikimedia Commons)
- **Cumulus humilis [34]:** über ein Dutzend Wolken in sehr verschiedenen Größen, breiter als hoch, flache blaugraue Unterseiten, unregelmäßige ausgefranste Umrisse, kleine Fetzen dazwischen, unten im Bild dichter gestaffelt; Himmel oben tiefer blau, unten blass.
- **Cumulus congestus [36]:** zwei Türme mit scharfem, cremeweißem Blumenkohl im Licht, Knollen in drei Größen; der untere Teil verschwimmt weich hinter grauweißem Gewölk.
- **Cumulonimbus mit Amboss [37]:** dichte, hart modellierte Quellmasse, breiter Schirm mit faserig-weichem Rand, dunkle flache Basis mit Niederschlag, davor kleine Cu; das Weiß ist stark schattiert, nicht flächig.
- **Altocumulus floccus [38]:** tausende Flöckchen ungleicher Größe in Bändern mit unregelmäßigen Lücken, zum Horizont kleiner und zu Streifen verschmolzen, dort orange von unten beleuchtet, oben blaugrau.
- **Nimbostratus [28]:** nahezu strukturloses Grauweiß, ein heller Fleck Richtung Sonne, dunklere weiche Fetzen davor, ferne Hügel im Dunst.

### Prüfliste "Daran erkennt man eine echte Wolke"

- [ ] Keine zwei gleich groß; viele kleine, wenige große [9].
- [ ] Abstände ungleich, Gruppen und Löcher, höchstens lockere Reihen.
- [ ] Alle Cu-Basen auf einer Höhe, flach und grau [1][4].
- [ ] Cu humilis breiter als hoch [8].
- [ ] Keine senkrechten glatten Wände, keine Kugeln, keine Würfelkanten.
- [ ] Am Rand immer noch kleinere Struktur, auch beim Zoomen.
- [ ] Scharfe und weiche Ränder an derselben Wolke.
- [ ] Dünne Ränder lassen Blau durch.
- [ ] Helle Seite gegen dunkle Bäuche; gegen die Sonne heller Saum [1].
- [ ] Nicht reinweiß: Schatten blaugrau, abends violett und rosa.
- [ ] Zum Horizont kleiner, dichter, blasser; kein sichtbares Ende der Wolkenschicht, keine Kachelwiederholung.
- [ ] Wolken verändern beim Ziehen ihre Form; sie gleiten nicht als starre Körper.
- [ ] Höhere Schichten ziehen scheinbar langsamer und in anderer Richtung als tiefe.
- [ ] Wolkenschatten auf See und Wald passen zu Lage, Größe und Zug.

**Sofort als falsch erkannt** (S, gestützt auf die Fotos): gleich große Wolken, glatte Oberflächen, weiße Klötze ohne dunkle Basis, gleichmäßiges Raster, matschige oder körnige Ränder, Wolken bis zum Boden ohne Regen, Regen ohne Wolke darüber, überall dieselbe Randhärte.

### Startrezept für Unreal (Vorschlag, ungetestet)

1. Wolkenmaske im Maßstab 20–60 km (Gruppen), darin Zellen nach Potenzgesetz D = 50 m bis 3 km.
2. Rauschen in Stufen 1000 / 300 / 90 / 25 m; die feinen Stufen nur vom Rand abziehen (Erosion).
3. Höhenprofil je Art: Basis abrupt (Übergang 20–50 m), oben rund; humilis Dicke = 0,2–0,6 × Breite.
4. Extinktion aus den Tabellen direkt in 1/m, nicht auf "undurchsichtig" hochdrehen.
5. Mindestens zwei Schichten (tief/mittel plus hoher Schleier); Unreal hat eine Volumenwolken-Komponente, die Höhen also in eine gemeinsame Schicht packen (S).
6. Luftperspektive und Höhendunst, Wolkenschatten an, `ViewSampleCountScale` hochsetzen [39].

### 15. Quellen

1. https://cloudatlas.wmo.int/en/explanatory-remarks-and-special-clouds-cumulus.html
2. https://cloudatlas.wmo.int/en/cl-2.html (zusammen mit [1])
3. https://cloudatlas.wmo.int/en/some-useful-concepts-levels.html
4. https://www.smhi.se/kunskapsbanken/meteorologi/moln/moln-pa-olika-hojder
5. https://www.smhi.se/kunskapsbanken/meteorologi/molnklassificering/cumulus---stackmoln
6. https://www.noaa.gov/jetstream/clouds/ten-basic-clouds
7. https://www.smhi.se/kunskapsbanken/meteorologi/molnklassificering/cumulonimbus---bymoln
8. https://agupubs.onlinelibrary.wiley.com/doi/10.1002/2015GL064534
9. https://agupubs.onlinelibrary.wiley.com/doi/10.1029/2019JD030768 (Passatwolken über Meer)
10. https://romps.org/papers/pubs-2020-climatology.html
11. https://www.patarnott.com/atms360/pdf_atms360/AtmsBoundaryLayerCH9.pdf (Zuordnung aus Suchzusammenfassung)
12. https://asr.science.energy.gov/publications/highlights/1055 (Zuordnung aus Suchzusammenfassung)
13. https://egusphere.copernicus.org/preprints/2025/egusphere-2025-3486/egusphere-2025-3486.pdf (Lovejoy 1982 und Kritik)
14. https://patarnott.com/satsens/pdf/opticalPropertiesCloudsReview.pdf
15. https://www.atmos.millersville.edu/~adecaria/ESCI340/esci340-Lesson01-Cloud%20Types.pdf
16. https://help.agi.com/stk/Content/comm/ITU840-7.htm
17. https://www.researchgate.net/publication/241408105_Analysis_of_cloud_effects_on_light_propagation
18. https://ntrs.nasa.gov/citations/20220018335
19. https://atmos.washington.edu/~robwood/papers/MCAO_MCC_Paper_Final_Submission.pdf
20. https://par.nsf.gov/servlets/purl/10286039
21. https://en.wikipedia.org/wiki/Stratus_cloud und https://www.smhi.se/kunskapsbanken/meteorologi/molnklassificering/altostratus---skiktmoln
22. https://www.smhi.se/kunskapsbanken/meteorologi/molnklassificering/nimbostratus---regnmoln
23. https://en.wikipedia.org/wiki/Fractus_cloud
24. https://www.weather.gov/spotterguide/life
25. https://www.clouds-online.com/glossary/understanding-clouds/cumulus-and-storms
26. https://www.researchgate.net/publication/228842837_The_Mysteries_of_Mammatus_Clouds_Observations_and_Formation_Mechanisms
27. https://en.wikipedia.org/wiki/Squall_line
28. https://commons.wikimedia.org/wiki/File:Ns1.jpg
29. https://arxiv.org/pdf/0705.2517
30. https://ntrs.nasa.gov/citations/19910001151
31. https://amt.copernicus.org/articles/12/4241/2019/amt-12-4241-2019.pdf und https://edoc.ub.uni-muenchen.de/21811/1/Forster_Linda.pdf
32. https://www.hko.gov.hk/en/education/earth-science/optical-phenomena/00349-colours-of-clouds.html
33. https://www.spc.noaa.gov/publications/corfidi/sunset
34. https://commons.wikimedia.org/wiki/File:Cumulus_humilis.jpg
35. https://dev.epicgames.com/documentation/en-us/unreal-engine/volumetric-cloud-material-in-unreal-engine
36. https://commons.wikimedia.org/wiki/File:Cumulus_congestus_cloud.jpg
37. https://commons.wikimedia.org/wiki/File:Anvil_shaped_cumulus_panorama_edit_crop.jpg
38. https://commons.wikimedia.org/wiki/Category:Altocumulus_clouds (Titelbild "Alto-cumulus flocus - Havré (1).JPG")
39. https://dev.epicgames.com/documentation/en-us/unreal-engine/volumetric-cloud-component-properties-in-unreal-engine

### BEST-PRACTICES-KANDIDATEN

- UE 5.9 Volumenwolken: Extinktion ist 1/m; realistische Werte Wasserwolke 0,03–0,2, Eis 0,0001–0,01 (Beleg: `VolumetricCloud.usf` Zeilen 1022/1389; [17]).
- Wolkengrößen per Potenzgesetz D^-1,7 / D^-3,1 verteilen statt gleichverteilt oder reines Kachelrauschen [9].
- Cu-Felder: eine gemeinsame flache Basishöhe, Höhe/Breite unter 1, Abstand etwa 3 × Basishöhe [1][8][12].
- Wolken nach Referenzfotos am Horizont prüfen, nicht nur im Zenit: Überdeckung, Dunst, Streifenbildung.
- Höhen je Wetterlage an den Stockwerksgrenzen von WMO und SMHI ausrichten [3][4][5][7].

### BUG-KANDIDATEN

- **Symptom:** "weiße Klötze". **Vermutete Ursachen:** nur grobe Rauschstufe ohne Randerosion, gleiche Größen, Extinktion zu hoch (harte feste Körper), senkrechtes Höhenprofil, keine Selbstschattierung. **Fix:** Startrezept Punkte 1–4. Nicht am Projekt geprüft.
- **Symptom:** Extinktionswerte um Faktor 1000 daneben. **Ursache:** Literatur nennt 1/km, der Wolken-Shader rechnet in 1/m. **Fix:** km^-1 durch 1000 teilen. UE 5.9.
- **Symptom:** Ränder körnig oder matschig, feine Stufen verschwinden. **Ursache (S):** zu wenige Strahlschritte für die Rauschfrequenz. **Fix:** `ViewSampleCountScale` und `r.VolumetricCloud.ViewRaySampleMaxCount` (zuvor Tippfehler `...ViewRaySampleCountMax`; berichtigt 29.12.2026, Quelltext 5.9.0: VolumetricCloudRendering.cpp:68-71) erhöhen [39].
- **Werkzeug-Falle:** `WebFetch` auf gescannte PDFs liefert keine Tabellen; bei sehr großen PDFs Abbruch wegen 10-MB-Grenze.

### Offen

- Nicht belegt: Zuggeschwindigkeiten, Lebensdauer einzelner Cumuli, Knollengrößen, Extinktion für As/Ns/Ac/Ci je Gattung (OPAC-Tabelle war nicht abrufbar), Arcus-Höhe, Ambossbreite.
- Für Schauer, Cirrus, Stratocumulus und Regenhimmel nach dem Regen lohnt vor der Abnahme ein direkter Fotovergleich.

# Teil C: Schlechtwetter (Stand 28.12.2026 20:47, Unreal 5.9.0, nicht erprobt)

Kennzeichnung: [B] gelesen, [S] Zweitquelle, [Q] Engine-Quelltext 5.9.0, [A] abgeleitet, (S) geschätzt. Regen und Licht: `naturwelt-wetter-licht-himmel.md`, Abschnitt 9.

## C.1 Warum Wolken stillzustehen scheinen [A]

Winkeltempo über Kopf `ω = v / h`; 10° über dem Horizont bleiben 3 bis 17 %.

| Höhe, Tempo | °/s | px/s (4K, 90°) |
|---|---|---|
| 150 m, 12 m/s | 4,6 | 154 |
| 300 m, 15 m/s | 2,9 | 96 |
| 1000 m, 12 m/s | 0,7 | 23 |
| 3000 m, 20 m/s | 0,4 | 13 |

„Man sieht die Luft“ entsteht durch Parallaxe (tiefe Fetzen vor höherer Decke), Formwechsel in 30 bis 120 s (Wirbelzeit ≈ Größe / Turbulenz) und übers Gelände laufende Schwaden und Böenfelder.

## C.2 Bauweg [A]

- **Fetzenschicht** getrennt von der Volumenwolke (sonst verteilen sich die Proben auf den ganzen Weg bis 200 m): durchscheinende Halbkugel, Sehstrahl mit Ebenen bei etwa 200 und 450 m schneiden, 3 bis 4 Proben Dicke, Perlin-Worley 150 bis 500 m, Rand Worley 20 bis 60 m, bewegter Curl, 11 bis 15 m/s, 10 bis 20° verdreht, Weg aufsummieren.
- **Geschlossene Decke:** Schicht auf 2 bis 3 km verkürzen; hohe Türme und Amboss nur bei fernem Gewitter, über 60 bis 120 s blenden.
- **Unterseite:** Verdunklung je Säule aus Niederschlag plus Rauschen (0,5 bis 3 km), Kontrast 2:1 bis 4:1; Basishöhe ±100 bis 300 m verrauschen.
- **Böenwalze:** Band 300 bis 800 m tief, Basis von 900 auf 300 bis 450 m, 2 bis 4 waagerechte Lippen, hinten zerfetzt, 10 bis 18 m/s.
- **Heller Streifen:** Deckung nach außen enden lassen, nie den Himmel rundum schließen.

## C.3 Verfahren aus Spielen

- [B] HZD: Niederschlag (Wetterkarte G) zwingt Richtung Cumulonimbus, Regenwolken absorbieren mehr.
- [S] Forbidden West, Superzelle ([Mitschrift](https://github.com/pmndrs/clouds/blob/main/docs/research/hzd-nubis-evolved.md), [GDC 2022](https://gdcvault.com/play/1027688/The-Real-Time-Volumetric-Superstorms)): Rauschen dreht in Ringen mit je eigenem Tempo, Amboss aus eigener 2D-Karte, Blitz = Ort wählen, Wolkenblitz, wahlweise Erdblitz, ortsfeste Maske; PS5 1080p 10 Licht- und 96 bis 180 Sichtproben, höchstens 2 bis 3 ms.
- [B] Ghost of Tsushima: Wolken in 768²-Paraboloid über 60 Bilder ([Patry](https://advances.realtimerendering.com/s2021/jpatry_advances2021/index.html)); billig, für jagende Wolken ungeeignet.
- [B] Far Cry 6 begrenzt die Deckung auch im Sturm, sonst wirkt der Himmel flach ([Ubisoft](https://www.ubisoft.com/en-us/company/how-we-make-games/technology/articles/simulating-tropical-weather-in-far-cry-6)).

## C.4 Blitze [A, außer markiert]

- Emissive im Wolkenmaterial aus Parametersammlung (Ort, Radius 0,3 bis 2 km, Stärke), `saturate(1 − d/R)^4` × Dichte × Maske. [B] Epics Material bringt `Storm_Clouds` und `Storm_Lightning*` mit ([Doku](https://dev.epicgames.com/documentation/en-us/unreal-engine/volumetric-cloud-material-in-unreal-engine)).
- [Q] Echtzeit-Himmelsaufnahme setzt `RenderingReflectionCaptureMask = 1`: mit *Reflection Capture Pass Switch* das Blitzleuchten dort auf 0 (im Editor prüfen).
- Belichtung während des Blitzes festhalten (Min = Max = aktueller EV), Histogramm `High Percent` 80 bis 90.
- [Q] Lokale Lichter in Wolken: `r.VolumetricCloud.EnableLocalLightsSampling` (Vorgabe 0, experimentell, teuer). Nachleuchten: `r.VolumetricRenderTarget.ReprojectionBoxConstraint 1` testen (Vorgabe 0).

## C.5 Zeitstabilität [Q]

- `VolumetricRenderTarget.usf` rückprojiziert nur mit `View.ClipToPrevClip`; Wind fehlt, keine Bewegungsvektoren. Scharfes, schnelles Detail zieht Schlieren; weiche Formen bei höchstens rund 1 px je Bild sind unkritisch.
- [B] 5.6: neue Zeitartefakte bei Verdeckung, Korrekturen CL 44160343 und 44161482 ([Forum](https://forums.unrealengine.com/t/volumetric-cloud-temporal-artifacts-from-volumetric-render-target-reconstruction/2649937)).
