# Flackern, Flimmern und Helligkeitspumpen in Unreal Engine 5

Stand: 28.12.2026, 20:55 Uhr. Gilt für UE 5.4 bis 5.9; Quelltextangaben aus 5.9.0, DLSS-Plugin 8.9.1. Webquellen abgerufen am 28.12.2026. Kurzfassung: `unreal-flackern-und-flimmern-kurzcheck.md`. Verwandt: `unreal-bildqualitaet.md` (TSR, Messen), `unreal-wolken.md`, `unreal-fernsicht-und-kameraeffekte.md`, Fehler: `../../bugs/gaming/unreal-engine.md` Abschnitt 38.

**Kennzeichen:** **[O]** Anleitung von Epic oder Nvidia · **[Q]** im Quelltext UE 5.9.0 bzw. DLSS-Plugin 8.9.1 nachgesehen · **[T]** Fehlertracker · **[F]** Forum oder Einzelmeinung, nicht bestätigt · **[A]** eigene Folgerung, nicht ausprobiert. „Kosten n. b.“ = Bildzeit nicht belegt. Konsolenwerte hier sind nirgends am laufenden Spiel gemessen.

## A. Reihenfolge der Fehlersuche [A, aus den Werkzeugen unten]

1. **Monitor oder Renderer?** Bildfolge im Spiel aufzeichnen (`-DumpMovie` oder `DumpGPU`) und zusätzlich mit 240-Hz-Handyvideo den Monitor filmen. Pumpt nur der Monitor: Anzeige (VRR, H8).
2. **Zwischenbilder aus**, dann Hochskalierer wechseln (DLSS, TSR, `r.AntiAliasingMethod 0`).
3. **Belichtung festhalten** (Min = Max) und `show VisualizeHDR`: bewegt sich die Belichtungslinie mit dem Pumpen?
4. **Welt anhalten:** Uhr, Wind, Wolken, Blitz, Verkehr, je einzeln.
5. **Show-Schalter einzeln:** `DynamicShadows`, `ContactShadows`, `SkyLighting`, `LumenGlobalIllumination`, `LumenReflections`, `Cloud`, `VolumetricFog`, `Bloom`, `LocalExposure`.
6. **Messen statt schätzen:** Kamera fest, Standardabweichung je Bildpunkt über 120 Bilder.

| Anzeige | zeigt | Quelle |
|---|---|---|
| `show VisualizeHDR` | Zielbelichtung (blau) gegen aktuelle (violett) | [O] [AE] |
| `r.EyeAdaptation.VisualizeDebugType 1` | Histogramm, Pixel außerhalb des Bereichs | [O] [AE] |
| `show VisualizeLocalExposure` | örtliche Belichtung | [Q] |
| `r.Shadow.Virtual.Visualize cache` / `mip` | neu gezeichnete Seiten (rot) / Auflösungsstufe | [O] [VSM] |
| `r.Shadow.Virtual.Stats 1` | Seitenbedarf gegen Vorrat | [O] [VSM] |
| `show VisualizeReprojection`, `show VisualizeMotionBlur` | falsche Bewegungsvektoren | [Q] |
| `show VisualizeTSR`, `r.TSR.Visualize 7` | wo der Flimmerschutz greift | [Q] |

Show-Flags mit „Visualize“ fehlen in Shipping-Bauten [Q].

## B. Helligkeit pumpt

**H1. Automatische Belichtung folgt dem Bildinhalt**
- Symptom: ganzes Bild wird beim Fahren hell und dunkel (Wald/Himmel, Scheinwerfer, Blitz).
- Ursache: Histogramm-Belichtung zieht dem Mittel des Bildes nach.
- Einstellung: Min/Max EV100 eng setzen (gleich = Automatik aus); `Speed Up`/`Speed Down` senken (Probe 1,0 und 0,5 Blenden/s [A]); Low/High Percent 70-80 / 80-95; Metering Mask zur Bildmitte. Probe: `r.EyeAdaptation.MethodOverride 3` (manuell, Helligkeit kann springen).
- Kosten: keine.
- Nebenwirkung: weniger Anpassung; dunkle Orte bleiben dunkel.
- Version: alle 5.x · [O] [AE], [Q]

**H2. Spielcode setzt die Belichtungsgrenzen je Bild neu**
- Symptom: Pumpen, obwohl „Automatik begrenzt“ ist.
- Ursache: Bei Min etwa gleich Max gibt es keine träge Anpassung mehr; jeder Sprung im berechneten Zielwert steht sofort im Bild [A aus O].
- Einstellung: Zielwert im Code auf höchstens 0,5 bis 1 EV je Sekunde begrenzen, Blitze nicht mitrechnen [A].
- Kosten: keine. Nebenwirkung: Anpassung träger. Version: alle · [AE]

**H3. Blitze**
- Symptom: Aufblitzen, danach lange zu dunkel oder ständiges Flackern; unangenehm bis schmerzhaft.
- Ursache: kurze Lichtstöße treiben die Automatik; Lumen zieht nach.
- Einstellung: Belichtung während des Gewitters eng begrenzen; Blitzlicht ohne Schattenwurf und mit `Indirect Lighting Intensity 0` [A]; höchstens drei Blitze je Sekunde, besser seltener, dazu eine Option „Blitze abschwächen“.
- Kosten: keine bis Ersparnis. Nebenwirkung: Blitz wirkt flacher.
- Version: alle · [F] [F-Flash] (dort ungelöst), [O] [WCAG] [XAG]

**H4. Himmelslicht „Real Time Capture“ über viele Bilder verteilt**
- Symptom: Umgebungslicht springt in Stufen, besonders bei Blitz und dichten ziehenden Wolken.
- Ursache: Die Aufnahme läuft in 12 Zuständen über mehrere Bilder; ein Blitz oder Wolkenstand kann so bis zum nächsten Durchlauf stehen bleiben [Q Verteilung; Wirkung A]. Kein Überblenden alt/neu gefunden (nur überflogen).
- Einstellung: Probe `r.SkyLight.RealTimeReflectionCapture.FreezeAfterCycles 2` (friert ein; hört das Pumpen auf, ist es das Himmelslicht). Dauerhaft: `...TimeSlice.SkyCloudCubeFacePerFrame 6` (Standard 2; kürzerer Durchlauf), `...TimeSlice 0` nur als Probe. Blitz-Leuchten im Wolkenmaterial mit „Reflection Capture Pass Switch“ aus der Aufnahme nehmen [A, ungeprüft].
- Kosten: mehr je Bild, n. b. Nebenwirkung: eingefroren folgt das Licht dem Wetter nicht.
- Version: 5.9.0 gelesen · [Q] ReflectionEnvironmentRealTimeCapture.cpp:41-57, 1324; [O] [SKY]

**H5. Wolkenschatten flimmern**
- Symptom: Sonnenlicht am Boden schwankt, stärker bei dichten, ziehenden Wolken.
- **Selbst bewiesen (29.12.2026, 5.9.0): Zuerst den eigenen Wolkenstoff prüfen.** Ein Zufallsversatz gegen Streifen würfelt mit jeder Sonnendrehung auch die Schattenkarte neu: 77 Lichtsprünge in 24 s, mit Versatz 0 bei `SHADER_SHADOW_PS` keiner mehr. Zeitliche Glättung half nicht (`bugs/gaming/unreal-engine.md`, 82).
- Ursache: Die Wolkenschattenkarte hat ab Werk keine zeitliche Glättung (`TemporalFiltering.NewFrameWeight=1`, „experimentell, braucht Arbeit“).
- Einstellung: Probe `r.VolumetricCloud.ShadowMap 0`. Abhilfe: `...SpatialFiltering 2` bis 4; an der Sonne „Cloud Shadow Ray Sample Count Scale“ erhöhen; Versuch `...NewFrameWeight 0.5`. `SnapLength` (20 km) und `SnapToPixelGrid` (1) halten die Karte beim Fahren schon still.
- Kosten: mehr Proben deutlich teurer [F]. Nebenwirkung: Wolkenschatten weicher.
- Version: 5.x, Werte 5.9.0 · [Q]

**H6. Lumen rechnet nach**
- Symptom: indirektes Licht hängt nach Blitz oder Wetterwechsel hinterher, „atmet“ oder rauscht.
- Ursache: Oberflächen-Zwischenspeicher und Sonden werden über Bilder verteilt.
- Einstellung: im Post-Process-Volume „Lumen Scene Lighting Update Speed“ und „Final Gather Lighting Update Speed“ 2 bis 4; gegen helle Einzelpunkte `r.Lumen.ScreenProbeGather.MaxRayIntensity` (10) und `r.Lumen.Reflections.MaxRayIntensity` (40) senken; `r.Lumen.ScreenProbeGather.Temporal.DistanceThreshold` (0,01): höher flackert weniger, zieht mehr nach. Bei buntem Neon-Flackern unter ~95–100 % GPU-Last `r.LumenScene.Lighting.AsyncCompute=0` setzen (Vorgabe `1` im Quelltext 5.9.0, `LumenSceneLighting.cpp:66-71`; nicht im Spiel getestet, https://forums.unrealengine.com/t/lumen-bounce-unstable/2861034). Bei Außenlicht-Lecks durch massive Wände `r.Lumen.RadianceCache.SpatialFilterProbes=0` prüfen (Vorgabe `true`, `LumenRadianceCache.cpp:47-52`; nicht im Spiel getestet, https://forums.unrealengine.com/t/ue-5-8-4-lumen-radiance-cache-spatial-filtering-transfers-lighting-between-probes-separated-by-a-solid-wall/2883780).
- Kosten: GPU mehr, n. b. Nebenwirkung: mehr Rauschen bzw. weniger Glanzlicht.
- Version: 5.x · [O] [LT], [Q]

**H7. Volumetrischer Nebel wackelt**
- Symptom: Schwaden und Lichtstreu flackern bei schnellem Lichtwechsel.
- Einstellung: `r.VolumetricFog.HistoryWeight 0.95` (ab Werk 0,9), Probe `show VolumetricFog`.
- Kosten: keine. Nebenwirkung: träger, Nachziehen. Version: 5.x · [Q]. Himmelslicht-Echtzeitaufnahme und volumetrischer Nebel vertragen sich laut Epic nur eingeschränkt [O] [SKY].

**H8. VRR-Flimmern des Bildschirms (kein Renderfehler)**
- Symptom: Helligkeit pumpt, am stärksten in dunklen Bildern; nicht in der Aufzeichnung.
- Ursache: OLED- und VA-Schirme ändern mit der Bildwiederholrate die Gammakurve; schwankende Bildzeiten (auch mit Zwischenbildern [A]) machen das sichtbar.
- Einstellung: Probe G-Sync aus; dauerhaft Bildrate fest begrenzen (Reflex-Grenze oder `t.MaxFPS`), Anti-Flicker-Modus des Monitors.
- Kosten: keine. Nebenwirkung: ohne Sync Zerreißen.
- Version: jede · [F, Messseiten] [VRR]

**H9. DLSS-Belichtung**
- Einstellung: `r.NGX.DLSS.AutoExposure` steht auf 1 (DLSS schätzt selbst); 0 = Engine-Wert, „kann Artefakte verringern“.
- Kosten: keine. Ob es globales Pumpen erzeugt: nicht belegt. Version: Plugin 8.9.1 · [Q]

**H10. Örtliche Belichtung**
- Symptom: Schattenflächen werden je nach Blick heller oder dunkler.
- Einstellung: Probe `show LocalExposure`; Kontraste näher an 1 (üblich 0,6 bis 1). Kosten: kaum. Nebenwirkung: weniger Zeichnung in Schatten. Version: 5.x · [O] [AE], Ursache [A]

## C. Schatten flackern

**S1. Seitenvorrat der virtuellen Schattenkarten läuft über**
- Symptom: Schattenstücke fehlen, von Bild zu Bild andere.
- Einstellung: `r.Shadow.Virtual.MaxPhysicalPages` (Episch 4096, Filmreif 8192; 12288 etwa 1,5 GiB); Bedarf senken mit `r.Shadow.Virtual.ResolutionLodBiasDirectional` um +0,5 bis +1.
- Kosten: Grafikspeicher bzw. gröbere Schatten. Version: 5.x · [O] [VSM], [Q]

**S2. Empfängermaske der Sonne (ab 5.7 Standard an)**
- Symptom: Teile von Laubschatten fehlen für ein Bild; bewegte Seiten werden jedes Bild neu gezeichnet.
- Einstellung: `r.Shadow.Virtual.UseReceiverMaskDirectional 0`.
- Kosten: Saldo offen, `stat gpu` messen. Nebenwirkung: keine bekannt.
- Version: 5.7 bis 5.9 · [O, Epic-Mitarbeiter: gewollt] [F-Recv], [Q]

**S3. Tiefenbereich der Clipmap zu groß**
- Symptom: flimmernde Schatten an feiner Geometrie, auch ohne Bewegung.
- Ursache: Die Hilfe des Schalters warnt selbst vor „depth imprecisions and shadow flickering“.
- Einstellung: `r.Shadow.Virtual.Clipmap.ZRangeScale 100` (ab Werk 1000). Kosten: praktisch keine [A]. Version: 5.9.0 · [Q] VirtualShadowMapClipmap.cpp:85-90

**S4. Wandernde Sonne**
- Symptom: Schatten springen oder wechseln die Schärfe im Takt.
- Ursache: Jede Drehung des Lichts verwirft alle Seiten; bewegte Lichter bekommen eine eigene Auflösungsstufe und kehren im Stand langsam zurück.
- Einstellung: Sonne entweder stetig oder nur selten drehen; Probe: Uhr anhalten. `r.Shadow.Virtual.Cache.ForceInvalidateDirectional 1` (Fortnite-Weg bei ständig wandernder Sonne, spart Verwaltung). Die Variable `r.Shadow.Virtual.ResolutionLodBiasDirectionalMoving` existiert in 5.9.0 regulär (Vorgabe 0,0; aktiv in `BaseScalability.ini:148,189,233,277,321` mit `-1.5` auf Episch/Filmreif; berichtigt 29.12.2026, Quelltext 5.9.0: VirtualShadowMapClipmap.cpp:50-56).
- Kosten: n. b. Version: 5.x · [O] [VSM], [FN], [Q]

**S5. Wind (WPO, Skelett) und der Schattenspeicher**
- Symptom: Kronenschatten rauschen, Übergänge beim Heranfahren.
- Ursache: bewegte Geometrie verwirft ihre Seiten; jenseits einer Clipmap-Stufe wird die Schattenanimation abgeschaltet.
- Einstellung: je Netz „Shadow Cache Invalidation Behavior“ Rigid oder Static; „World Position Offset Disable Distance“; Probe `r.Shadow.Virtual.Clipmap.WPODisableDistance 0`, sonst `...LodBias` 3 auf 4 (üblich 2 bis 4).
- Kosten: 0 bzw. höherer Bias teurer. Nebenwirkung: Static lässt Schatten stehen; bei Skelettlaub laut Berichten wirkungslos [F].
- Version: 5.4+ · [O] [VSM], [Q], [F-Forest]

**S6. Punkt- und Scheinwerferlicht über wehenden Bäumen**
- Symptom: mit fremden Scheinwerfern oder Lampen ruckeln und flackern Schatten, Seitenbedarf steigt.
- Ursache: WPO-Netze unter einem Spot- oder Punktlicht verwerfen dessen ganzen Zwischenspeicher.
- Einstellung: Fahrzeug- und Fernlichter ohne Schatten oder nur in Nähe (`Max Draw Distance`, `Cast Shadows`).
- Kosten: spart. Nebenwirkung: Licht fällt durch Stämme.
- Version: 5.5 bis 5.8, Zielversion keine · [T] UE-349990 (nur Suchauszug)

**S7. Contact Shadows**
- Symptom: feines Flimmern dunkler Punkte in Laub und Gras [A].
- Einstellung: Probe `show ContactShadows`; sonst „Contact Shadow Length“ 0 an der Sonne und nur für Gras nutzen.
- Kosten: spart. Nebenwirkung: Halme ohne Aufsitz. Version: alle · [O] [VSM]

**S8. Rauschen weicher Schatten (SMRT)**
- Einstellung: `r.Shadow.Virtual.SMRT.RayCountDirectional 16`, `...SamplesPerRayDirectional 8` (Stufe Episch: 8 Strahlen zu 4 Proben); `...AdaptiveRayCount 0`. Größerer „Source Angle“ (2-3 Grad) verwischt Lichtflecken [F].
- Kosten: GPU mehr, n. b. Nebenwirkung: weichere Schatten. Version: 5.x · [O] [VSM], [F-Forest]

**S9. Nanite-Laub mit Skelettwind**
- Befund [F, 5.8.4]: rund 70 Prozent weniger Flackern ohne dynamische Schatten; Lumen kaum beteiligt; mit und ohne Voxel gleich. Ausweg dort: unbewegte, unsichtbare Kopie wirft den Schatten (`Cast Hidden Shadow`), bewegter Baum keinen.
- Kosten: angeblich keine. Nebenwirkung: Bodenschatten steht. Keine Antwort von Epic. · [F-Forest]

**S10. Sonstiges**
- Ferne Nicht-Nanite-Geometrie bekommt jenseits der Dynamic Shadow Distance Distanzfeld-Schatten [O] [VSM]; die Grenze kann sichtbar wandern [A].
- Schattenflackern auf durchsichtigen Flächen durch WPO-Objekte: behoben in 5.6 (UE-239614) [T].
- 5.7-Einzelbericht: besser mit `r.Lumen.ScreenProbeGather.ScreenTraces 0`, `r.Lumen.Reflections.ScreenTraces 0`, `r.Shadow.Virtual.ResolutionLodBiasDirectional 0`; danach Stammschatten gestört [F] [F-57].
- MegaLights (nur wenn an): Rauschen durch zu viele Lichter je Bildpunkt; Lichtradien eng halten [O]; die Sonne läuft ab Werk nicht darüber [Q].
- Richtungslicht-Leck an flachen Winkeln in geschlossene Räume (5.8.4; Vorgabe `0.015f` auch in 5.9.0): `r.Shadow.Virtual.ScreenRayLength 0` prüfen (ggf. zusätzlich `r.Shadow.Virtual.SMRT.TexelDitherScaleDirectional 0`; nicht im Spiel getestet; [Q] `VirtualShadowMapArray.cpp:710-715`, https://forums.unrealengine.com/t/ue-5-8-4-vsm-directional-light-leaks-into-a-sealed-room-at-grazing-angles-even-with-smrt-texel-dithering-disabled/2883777).

## D. Kanten, Fahrzeuge, ganzes Bild flimmert

**K1. Fehlende oder falsche Bewegungsvektoren**
- Symptom: Bewegtes zieht nach, flimmert oder zerfällt, mit Zwischenbildern besonders.
- Ursache: WPO ohne Vorbild-Position; verschobene Instanzen ohne „PerInstancePrevTransform“; versetzte statt bewegte Objekte.
- Einstellung: `show VisualizeReprojection`; `r.Velocity.EnableVertexDeformation` (2 = Auto), Knoten „Previous Frame Switch“; Probe `r.Velocity.ForceOutput 1`; Instanzen mit `SetHasPerInstancePrevTransforms` und `BatchUpdateInstancesTransforms`.
- Kosten: gering, n. b. Version: 5.x, Instanzweg 5.5.4 · [Q], [F] [F-ISM]
- Dazu: Instanzen flackern, wenn eine Figur dahinter steht (nicht auf AMD): 5.6/5.7, Ziel 5.8 (UE-360482) [T].
- UE 5.9.0 (nicht im Spiel getestet): WPO-Netze und Laub schreiben nach Kartenladen dauerhaft keine Bewegungsvektoren (TSR-Geisterbilder), wenn die Shader-Map im `FPrimitiveSceneProxy`-Konstruktor noch nicht bereit war; Abhilfe `r.Velocity.ForceOutput=1` oder einmaliger Renderstate-Neuaufbau (`r.Velocity.EnableVertexDeformation 2`) [Q] `PrimitiveSceneProxy.cpp:568-627`, https://forums.unrealengine.com/t/ue-5-9-wpo-meshes-write-no-velocity-after-map-load-causing-tsr-ghosting/2885669.

**K2. Nanite-Voxel-Laub mit WPO**
- Symptom: fernes wehendes Laub schmiert, Lumen-Licht „schwimmt“.
- Ursache laut Meldung: Voxel schreiben falsche Geschwindigkeit. Ausweg: WPO aus dem Material bzw. Wind über Skelett.
- Version: 5.8, unbestätigt · [F] [F-Vox]

**K3. Zwischenbilder (DLSS-G) falsch versorgt**
- Symptom: Flimmern an bewegten Objekten, Schrift, hellen Stellen.
- Ursache/Regeln: Bewegungsvektoren müssen Kamera und Objekte enthalten; HDR nur 10 Bit HDR10, **scRGB wird nicht unterstützt**; Bild ohne Oberfläche im selben Farbraum; UI-Alpha exakt 0, wo keine Oberfläche ist; Kameraschnitt zurücksetzen; Bewegungsunschärfe halbieren.
- Einstellung: `r.HDR.Display.OutputDevice` muss 3 oder 4 sein (PQ), nicht 5 oder 6 (scRGB); Probe `r.Streamline.DLSSG.Enable 0`, dann 2x (`r.Streamline.DLSSG.FramesToGenerate 1`).
- Kosten: aus = weniger Bilder. Version: alle mit DLSS-G · [O] [SL], [Q] GenericPlatformMisc.h:476-483

**K4. DLSS-Modell**
- Symptom: feines Laub rauscht oder flimmert.
- Einstellung: `r.NGX.DLSS.Preset` 11 = K, 12 = L, 13 = M [Q]. Tests: M meist ruhiger in feinem Laub, K behält Detail mit etwas Rauschen, L am weichsten; vereinzelt Moiré mit M.
- Kosten: M/L deutlich teurer als K [F]. Version: DLSS 4.5 · [F] [DP]
- `r.NGX.DLSS.EnableAlphaUpscaling` kann Farbflimmern erzeugen [F]; aus lassen.
- Bericht zu 5.8 mit Plugin 8.7.0: Geisterbilder und Flimmern im Dunkeln und in volumetrischem Nebel; Vergleich mit DLAA/TSR und Preset K [F] https://forums.developer.nvidia.com/t/dlss-for-5-8-has-lots-of-ghosting/375449

**K5. TSR**
- `r.TSR.History.ScreenPercentage 200`, `r.TSR.ShadingRejection.Flickering 1` und `.Period 3`, mehr Renderpixel. Undurchsichtiges mit bewegtem Bild nur nach Abwägung als „Has Pixel Animation“ markieren: es mindert Ghosting über den `BlurInput`-Pfad, setzt aber `HistoryRelaxationWeight = 0` und verstärkt bei feinen Wasserwellen das Flimmern (für Wasser verworfen; berichtigt 29.12.2026, Quelltext 5.9.0: TSRShadingAnalysis.ush:119-123, TSRDetectThinGeometry.usf:571-572). Einzelheiten: `unreal-bildqualitaet.md`. Version: 5.4+ · [O], [Q]

**K6. Post-Process-Material nach dem Hochskalierer**
- Symptom: Ränder zittern (Tropfen, Umrisse, Effekte mit Tiefe).
- Ursache: liest gezitterte Tiefe hinter der zeitlichen Glättung.
- Einstellung: „Blendable Location“ vor das Tonemapping bzw. vor TSR.
- Kosten: rechnet dann in Renderauflösung. Version: 5.x · [F] [F-PPM]

**K7. Glanzflimmern (nasse Straße, Lack)**
- Ursache: feine Normalen bei glatter Fläche, in der Ferne nicht mehr auflösbar.
- Einstellung: Textur „Composite Texture“ (Normalstreuung in die Rauheit), Rauheit mit Untergrenze (nass nicht unter etwa 0,08 [A]); Materialoption „Normal Curvature to Roughness“ über `r.NormalCurvatureToRoughnessBias` (0,0), `r.NormalCurvatureToRoughnessExponent` (0,333) und `r.NormalCurvatureToRoughnessScale` (1,0) — die Variable `r.NormalCurvatureToRoughness` existiert nicht (berichtigt 29.12.2026, Quelltext 5.9.0: SceneRendering.cpp:478-494); `r.ViewTextureMipBias.Offset` bei 0 statt negativ.
- Kosten: keine bis gering. Nebenwirkung: mattere, weichere Spiegelung. Version: alle · [Q], [F], [A]

**K8. Kleine sehr helle Lichter (Scheinwerfer, Laternen)**
- Symptom: Funkeln, Bloom-Flackern, Belichtungssprung beim Vorbeifahren.
- Einstellung: Probe `show Bloom`; Emissive-Stärke senken, Lampen mit Lumen-Option „Emissive Light Source“ (sonst nur aus dem Bildschirm beleuchtet) [O] [LT]; MaxRayIntensity (H6); Belichtungsmaske (H1).
- Kosten: keine. Nebenwirkung: schwächerer Schein. Version: 5.x · Rest [A]

**K9. Stufenwechsel**
- Nanite braucht keine Stufen; bei Nicht-Nanite „Dithered LOD Transition“ nur mit zeitlicher Glättung. Flirrt die Nanite-Ferne: Probe `r.Nanite.ViewMeshLODBias.Enable 0`. Laub „Preserve Area“ oder Voxelize. · [A], [O]

## E. Was die Studios berichten

- **Epic, Fortnite Kapitel 4 (5.1):** Wind und ständig wandernde Sonne heben den Schattenspeicher weitgehend auf; Gegenmittel: möglichst alles Nanite, Sonnenschatten-Auflösung etwa halbiert, Richtungslicht als nie gespeichert behandeln. Seite ließ sich nicht abrufen (403), Stand aus Suchauszügen. [FN]
- **Witcher-4-Demo (5.6, PS5, 60 Bilder):** Nanite Foliage mit Voxeln und Skelettwind; Presse sah aufploppende Schatten. Kein veröffentlichtes Flacker-Rezept gefunden. [W4]
- **STALKER 2:** Patchnotes nennen Flackerfixes an Texturen und (2.0.5) weichere Lichtübergänge innen/außen; keine Einstellungen. Nur Suchauszüge.
- **Senua’s Saga, Black Myth: Wukong:** nichts Belegbares zu Flackern gefunden.
- **Nvidia:** Integrationsregeln für Zwischenbilder (K3); Werbeaussagen „weniger Flimmern“ für DLSS 4.5 nicht unabhängig geprüft.

## F. Nicht belegt

- Bildzeitkosten fast aller Schalter oben. Keine Messung.
- Fehlerberichte zu DLSS 6x oder dynamischen Zwischenbildern mit Flackern in HDR: keine gefunden.
- Dass Blitze gezielt das Himmelslicht oder die DLSS-Belichtung pumpen lassen: Folgerung, kein Bericht.
- Epic-Vortrag, der Flackersuche systematisch beschreibt: keiner gefunden.

## Quellen

- [VSM] https://dev.epicgames.com/documentation/en-us/unreal-engine/virtual-shadow-maps-in-unreal-engine
- [AE] https://dev.epicgames.com/documentation/en-us/unreal-engine/auto-exposure-in-unreal-engine
- [LT] https://dev.epicgames.com/documentation/en-us/unreal-engine/lumen-technical-details-in-unreal-engine
- [SKY] https://dev.epicgames.com/documentation/en-us/unreal-engine/sky-lights-in-unreal-engine
- [SL] https://raw.githubusercontent.com/NVIDIAGameWorks/Streamline/main/docs/ProgrammingGuideDLSS_G.md
- [FN] https://www.unrealengine.com/tech-blog/virtual-shadow-maps-in-fortnite-battle-royale-chapter-4
- [W4] https://www.pcgamer.com/hardware/the-witcher-4s-leafy-glory-is-all-down-to-epics-nanite-foliage-and-largely-so-is-the-fact-it-can-run-ray-traced-at-60-fps-on-a-lowly-ps5
- [F-Recv] https://forums.unrealengine.com/t/constant-invalidation-of-vsm-dynamic-shadows-in-5-7-0/2686534
- [F-Forest] https://forums.unrealengine.com/t/how-should-shadows-work-in-a-dense-forest-of-skinned-nanite-foliage-ue-5-8-vsm-dynamic-wind/2886636
- [F-Flash] https://forums.unrealengine.com/t/trying-to-make-lightning-directional-light-intensity-cuts-to-0-but-scene-exposure-still-fades-out-slowly/2684986
- [F-57] https://forums.unrealengine.com/t/foliage-shadow-flicker-in-render-with-ue-5-7/2700658
- [F-Vox] https://forums.unrealengine.com/t/nanite-voxel-clusters-write-incorrect-velocity-for-world-position-offset-materials-causing-tsr-ghosting-and-lumen-swimming/2882090
- [F-ISM] https://forums.unrealengine.com/t/fixed-per-instance-motion-vectors-on-uinstancedstaticmeshcomponent-taa-tsr-ghosting/2766884
- [F-PPM] https://forums.unrealengine.com/t/how-to-fix-flickering-outlines/2721231
- [T] https://issues.unrealengine.com/issue/UE-349990 · /UE-360482 · /UE-239614
- [VRR] https://www.rtings.com/monitor/learn/research/vrr-flicker · https://tftcentral.co.uk/articles/exploring-and-testing-oled-vrr-flicker
- [WCAG] https://www.w3.org/WAI/WCAG21/Understanding/three-flashes-or-below-threshold
- [XAG] https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/118
- [DP] https://www.techspot.com/article/3080-nvidia-dlss-45-vs-40/
