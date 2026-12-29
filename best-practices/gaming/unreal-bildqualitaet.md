# Bildqualität: ruhig, weich und scharf zugleich (Unreal Engine 5.9.0, 4K, RTX 5090)

Stand: 25.12.2026, 16:37 Uhr. Engine 5.9.0, Changelist 61469031 (`Engine\Build\Build.version`). Webquellen abgerufen am 25.12.2026.

**Kennzeichen:**
- **[B]** belegt durch Quelltextzeile oder URL
- **[M]** im Projekt gemessen oder beobachtet
- **[A]** abgeleitet: eigene Folgerung, nicht ausprobiert
- **[OFFEN]** noch zu klären

In dieser Recherche wurde nichts im Editor ausprobiert. `Engine\` meint `<Engine-Ordner>\`. „ini“ meint `Config\DefaultEngine.ini`.

## Kurzbefund: warum es „pixelig“ wirkt

1. **Die Prüfbilder sind nicht eingeschwungen.** Ein übliches Aufnahmeskript ruft `CaptureEditorViewport` mit `captureTransform` auf. Das Werkzeug versetzt die Kamera, zeichnet **genau ein** Bild, liest es aus und stellt die Kamera zurück. TSR, Lumen und Schatten haben für diesen Blick noch keinen Verlauf. [B] `Engine\Plugins\Experimental\Toolsets\SceneCaptureToolset\...\SceneCaptureToolsetEditor.cpp`, Zeilen 338 bis 394. Dass die Bilder deshalb härter und körniger sind als das laufende Bild: [A], aber naheliegend.
2. **Das Spiel rechnet vermutlich nur in 1080p.** Ohne eigene Vorgabe wählt die Engine bei 4K-Ausgabe 50 %. [B] `Engine\Config\BaseEngine.ini:2253-2259`, `LegacyScreenPercentageDriver.cpp:18-21`. Dass die „Vorgabe“ mit 78 Bildern/s genau das ist: [A].
3. **Wasser in der Ferne ist falsch gefiltert.** In den Prüfbildern sieht man vergrößert ein Zebramuster aus hellen und dunklen Streifen. [M] Ursache im eigenen Material, siehe Abschnitt 5.
4. **Himmelskorn:** zu wenige Strahlschritte in der dünnen Wolkenschicht. Mit `r.VolumetricCloud.DistanceToSampleMaxCount=4` verschwunden. [M]
5. **Fernes Laub:** Nanite-Voxel schreiben ihre Normalen pro Bild zufällig. Epic nennt das selbst als Rauschquelle. [B] Abschnitt 3.

TSR steht dagegen schon fast auf Anschlag (Verlauf 200 %, Dünn-Geometrie-Erkennung automatisch an). Von weiteren TSR-Schaltern ist wenig zu erwarten.

---

## Die 10 wichtigsten Maßnahmen (Wirkung zu Kosten)

| Nr. | Maßnahme | wirkt gegen | Kosten | Stand |
|---|---|---|---|---|
| 1 | Erst einschwingen lassen, dann aufnehmen | falsches Urteil über das Bild | keine | offen |
| 2 | Wasser richtungsabhängig filtern, Rauheitsdeckel anheben | Wellen-Krissel | praktisch keine [A] | offen |
| 3 | Spiel mit 66,7 % statt 50 % rechnen | harte Kanten, Flirren überall | etwa 78 auf 66 Bilder/s [A] | offen |
| 4 | Wolken: `DistanceToSampleMaxCount=4` | Himmelskorn, Streifen | Wolkendurchgang teurer [A] | **gesetzt, wirkt** [M] |
| 5 | Speicher der virtuellen Schattenkarten auf 12288 Seiten | fehlende, wechselnde Schatten | rund 1 GiB mehr Grafikspeicher [A] | **gesetzt** [M] |
| 6 | TSR-Flimmerschutz etwas stärker | Nadeln, Halme | keine, etwas Nachziehen möglich | Versuch |
| 7 | Wasser als „Has Pixel Animation“ markieren (nach Nr. 2) | Schmieren der Wellen (Zielkonflikt mit Wellenflimmern, s. u.) | keine | für Wasser verworfen (berichtigt 29.12.2026) |
| 8 | Ferne Bäume nicht mehr animieren | Flirren am Waldrand | spart Zeit | Versuch |
| 9 | Sanft nachschärfen, kein Korn, keine Farbsäume | Weichheit nach Nr. 1 bis 3 | unter 0,1 ms [A] | Versuch |
| 10 | Lumen länger mitteln | Körnung im Waldschatten | keine, Licht reagiert träger | Versuch |

### 1. Erst einschwingen lassen, dann aufnehmen

Im Editor: alte Kamera merken, neue setzen, **außerhalb von Unreal** 3 Sekunden warten, dann ohne `captureTransform` aufnehmen, Kamera zurücksetzen. Ein `time.sleep` im Editor-Python hält das Zeichnen an und bringt nichts [A].

```python
s = unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem)
s.set_level_viewport_camera_info(unreal.Vector(x, y, h), unreal.Rotator(roll=0, pitch=p, yaw=w))
```

Die Editor-Einstellung „Use Less CPU when in Background“ (`bThrottleCPUWhenNotForeground`) sollte dabei aus sein, sonst entstehen im Hintergrund kaum Bilder [A].

Im Spiel gibt es dafür seit 5.9 einen eingebauten Weg: Zeit anhalten, N Bilder abwarten, speichern nach `Saved\Agent\`. [B] `Engine\Source\Runtime\Engine\Private\AgentCapture.cpp`, Kopfkommentar.

```
UnrealEditor.exe <Projekt>.uproject <Karte> -game -ResX=3840 -ResY=2160 -AgentCapture=vergleich -AgentCaptureFrames=120 -AgentCaptureExit
```

### 2. Wasser (Änderung in dem eigenen Wassermaterial)

Kein ini-Eintrag, sondern Material. Begründung in Abschnitt 5. [A], vor dem Bau mit `hlsl_pruefen.py` prüfen.

```hlsl
// vor der Rippel-Schleife
#if PIXELSHADER && !RAYHITGROUPSHADER
float2 gx=ddx(p), gy=ddy(p);                       // Meter je Renderpixel: kennt Auflösung, Bildwinkel, Blickschräge
#else
float2 gx=float2(dist*PW,0), gy=float2(0,dist*PW);
#endif
// in der Schleife: sincos vor die Berechnung von w ziehen
float s,c; sincos(WR+O[k],s,c);
float fk=abs(dot(gx,float2(c,s)))+abs(dot(gy,float2(c,s)));   // Fußabdruck längs der Wellenrichtung
float w=saturate((l-2*fk)/max(2*fk,1e-4));
rest+=A*A*1.25*(1-w*w);
```

```python
rm=sk('RauheitMax',0.50,760)      # bisher 0.26; 0.40 und 0.55 vergleichen
```

### 3. Mehr Renderpixel im Spiel

```
[ConsoleVariables]
r.ScreenPercentage=66.7
```

Rechnung aus den zwei Messwerten (46 Bilder/s bei 100 %, 78 bei vermutlich 50 %), linear nach Pixelzahl [A]: 66,7 % ergibt etwa 66 Bilder/s, 75 % etwa 60. Die Messung stammt aus einer einzigen Lage, und Nr. 4 und 5 kosten zusätzlich: danach neu messen, Untergrenze sind 60.

### 4. und 5. Wolken und Schatten (bereits gesetzt, behalten)

```
[ConsoleVariables]
r.VolumetricCloud.DistanceToSampleMaxCount=4
r.Shadow.Virtual.MaxPhysicalPages=12288
```

### 6. TSR-Flimmerschutz

```
[ConsoleVariables]
r.TSR.History.ScreenPercentage=200
r.TSR.ShadingRejection.Flickering=1
r.TSR.ShadingRejection.Flickering.Period=3
r.TSR.Resurrection=1
r.TSR.ReprojectionField=1
```

Nur `Period=3` ist wirklich neu. Die übrigen Werte gelten in den Stufen Episch und Filmreif ohnehin; die Zeilen schreiben sie fest. [B] `Engine\Config\BaseScalability.ini`, `[AntiAliasingQuality@3]` und `@Cine`.
**Nicht** setzen: `r.TSR.ThinGeometryDetection=1`, weil mit `r.Nanite.Foliage=True` schon aktiv. [B] `TemporalSuperResolution.cpp:503-522`.
Wahlweise, wenn 60 Bilder genügen: `t.MaxFPS=60` mit `r.TSR.ShadingRejection.Flickering.FrameRateCap=60`. Epic empfiehlt, beide auf die Zielrate zu setzen. [B] TSR-Dokumentation.

### 7. Wasser als Pixelanimation

```python
m.set_editor_property('has_pixel_animation', True)   # in 13_wasser.py; in 16_regen.py und 18_gischt.py schon so
```

Epic: undurchsichtige Materialien mit bewegtem Bildinhalt so markieren, sonst Nachziehen. [B] TSR-Dokumentation, `Material.h:581-585`. Erst **nach** Nr. 2, weil dann die TSR-Glättung für das Wasser schwächer wird und unbehobenes Kräuseln stärker sichtbar wäre [A]. **Berichtigung für Wasser:** Im Quelltext leitet `bHasPixelAnimation` Pixel wie Transluzenz in den schärfer verwerfenden `BlurInput`-Pfad und setzt `HistoryRelaxationWeight = 0` (`TSRShadingAnalysis.ush:119-123`, `TSRDetectThinGeometry.usf:571-572`); in der Praxis verstärkte das Wellenflimmern (`bugs/gaming/unreal-engine.md` Abschn. 13), daher für Wasser verworfen (berichtigt 29.12.2026, Quelltext 5.9.0: TSRShadingAnalysis.ush:119-123, TSRDetectThinGeometry.usf:571-572).

### 8. Ferne Bäume ruhig stellen

```
[ConsoleVariables]
r.Skinning.DefaultAnimationMinScreenSize=0.15
```

Standard 0,1: Instanzen, die kleiner auf dem Bildschirm sind, werden nicht mehr animiert. [B] `SkinningSceneExtension.cpp:114,127`, Epic-Seite Nanite Foliage. Wirkt nur, wo die Komponente selbst 0 eingetragen hat. Ob man den Stillstand am Waldrand sieht: [OFFEN], am bewegten Bild prüfen. **Zielkonflikt:** `bugs/gaming/unreal-engine.md` (Abschn. 9 & 13) senkt den Wert gegen Einfrieren ab ~150 m und Schattensprünge auf `0.03–0.04` — einheitliche Projekt-Entscheidung zwischen Fernruhe (0,15) und flüssigem Übergang (0,03–0,04) nötig (berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 9 & 13).

### 9. Nachschärfen

```
[ConsoleVariables]
r.Tonemapper.Sharpen=0.4
```

Erst nach Nr. 1 bis 3, denn Schärfen verstärkt vorhandenes Flirren [A].

### 10. Lumen länger mitteln

```
[ConsoleVariables]
r.Lumen.ScreenProbeGather.Temporal.MaxFramesAccumulated=20
r.Lumen.Reflections.Temporal.MaxFramesAccumulated=20
```

Standard 10 und 12. Kleinere Werte reagieren schneller, rauschen aber mehr (Hilfetext der Schalter). [B] Bei Sturm und wehenden Ästen auf Nachziehen achten.

---

## 1. TSR in 5.9

Alle Zeilen: `Engine\Source\Runtime\Renderer\Private\PostProcess\TemporalSuperResolution.cpp`, Zeilen 27 bis 413 [B]. Gruppenwerte: `BaseScalability.ini` [B]. „Versuch“ ist [A].

**Vorrang:** `[SystemSettings]` und `[ConsoleVariables]` der ini schlagen die Qualitätsstufen (`sg.*`). [B] `ConsoleManager.cpp:591-608`, `IConsoleManager.h:160-176`.

| Schalter (`r.TSR.` voranstellen) | Code | Episch | Filmreif | Empfehlung |
|---|---|---|---|---|
| `History.ScreenPercentage` | 100 | 200 | 200 | 200 |
| `History.UpdateQuality` | 3 | 3 | 3 | lassen |
| `History.R11G11B10` | 1 | 1 | 0 | Versuch 0 (mehr Farbtiefe, mehr Bandbreite) |
| `History.SampleCount` (8 bis 32) | 16 | | | 16; höher ist im Stand ruhiger, zieht mehr nach |
| `ShadingRejection.Mode` | 1 | | | 1 |
| `ShadingRejection.SampleCount` | 2 | | | Versuch 4 (stabiler, nach Verwerfen weniger klar) |
| `ShadingRejection.Flickering` | 1 | 1 | 1 | 1 |
| `...Flickering.Period` | 2 (Doku-Tabelle: 3) | | | Versuch 3 |
| `...Flickering.FrameRateCap` | 60 | | | Zielbildrate |
| `...Flickering.AdjustToFrameRate` | 1 | | | 1; Epic rät vom Abschalten ab |
| `...Flickering.MaxParallaxVelocity` | 10 | | | lassen |
| `Resurrection` | 0 | 1 | 1 | 1 |
| `Resurrection.PersistentFrameCount` / `Interval` | 2 / 31 | | | lassen |
| `ReprojectionField` | 0 | 1 | 1 | 1 |
| `ReprojectionField.AntiAliasPixelSpeed` | 0,125 | | | lassen |
| `RejectionAntiAliasingQuality` | 3 | 2 | 2 | lassen (intern auf 2 begrenzt) |
| `Velocity.WeightClampingSampleCount` | 4 | | | Versuch 6 bei wehendem Laub (ruhiger, weicher) |
| `Velocity.WeightClampingPixelSpeed` | 1 | | | lassen |
| `ThinGeometryDetection` | 0, mit Nanite Foliage an | | | nicht setzen |
| `...Coverage.ShadingRange` | 3 | | | 3 |
| `...Coverage.MaxRelaxationWeight` | 0,037 | | | Versuch 0,06 bei Halmflirren (Schlierengefahr) |
| `...Coverage.MinKeepLineContrast` | 0,3 | | | lassen |
| `...ErrorMultiplier` | 200 | | | Versuch 120 (empfindlicher bei Hochskalierung) |
| `...HighContrastLineFadeRate` / `InsideRegion` / `LineWeight` | 0,1 / 0,03 / 0,6 | | | lassen |
| `...RejectTranslucency`, `WeightRelaxation`, `AntiFlickering` | 0,6 / 1 / 1 | | | lassen |
| `AsyncCompute` | 2 | | | lassen |

**Kosten:** Verlauf mit 200 % macht den Verlaufsschritt bis zu viermal so teuer. Epics Beispiel nennt rund 0,79 ms bei 100 % und 0,43 ms bei 50 % Renderanteil (Hardware dort nicht vergleichbar). [B] <https://dev.epicgames.com/documentation/unreal-engine/temporal-super-resolution-in-unreal-engine> (Fassung 5.9). Für die 5090 in 4K nicht gemessen [OFFEN].

**Grenzen der Dünn-Geometrie-Erkennung laut Epic** [B] <https://dev.epicgames.com/documentation/unreal-engine/thin-geometry-detection-with-temporal-super-resolution> (5.9): Moiré aus Normalen auf flachen Flächen wird nicht erkannt (betrifft das Wasser); dichte, gleichmäßige parallele Linien (dichtes Schilf) auch nicht. Flimmerschutz `ShadingRejection.Flickering` nennt Epic dort nur als letztes Mittel.

Rückprojektion: Der Flimmerschutz hält Undurchsichtiges mit **falschen Bewegungsvektoren** fälschlich für Flimmern und zieht es nach. [B] Hilfetext `...Flickering`.

## 2. DLSS für 5.9

**Verfügbarkeit** [B]:
- <https://developer.nvidia.com/rtx/dlss>: für 5.9 nur „UE 5.9 (Preview 2)“, Fassung 8.9.1, **Beta**, „compatible only with UE 5.9 (Preview 2)“, nicht für ausgelieferte Titel. Für 5.5 bis 5.8: 8.9.0. Seitenstand „October 2026“, Dateiname des 5.9-Pakets vom 24.11.2026.
- Archiv <https://forums.developer.nvidia.com/t/nvidia-dlss-unreal-engine-plugin-archive/377564>: neuester Eintrag 8.7.2 (21.07.2026), ohne 5.9.

**Für genau 5.9.0 (endgültige Fassung) gibt es Stand 29.12.2026 weiter kein finales offizielles Plugin (und kein UE 5.9.1).** Das Preview-Paket 8.9.1 ließ sich aber aus den mitgelieferten Quellen für 5.9.0 bauen (3,5 min, s. `unreal-weltbau-leistung-und-stabilitaet.md`, Nachtrag 26.12.2026; berichtigt 29.12.2026, Abgleich `unreal-weltbau-leistung-und-stabilitaet.md`). Hinweis zu Plugin 8.9.0 (von NVIDIA bestätigt, 8.9.1 ungeprüft, nicht im Spiel getestet): In der Movie Render Queue setzt die MRQ-DLSS-Option `r.NGX.DLSS.Denoisermode` (Ray Reconstruction) auf `0` zurück und überschreibt INI-CVars (<https://forums.developer.nvidia.com/t/regression-in-v8-9-0-for-ue5-8-dlss-rr-not-working-in-mrq-with-start-console-commands/386415>).
Für **DLSS 5** wurde kein offizielles Unreal-Plugin gefunden (Websuche, keine abschließende Prüfung).

**Lizenz, die angenommen werden müsste:** NVIDIA RTX SDKs License, v. 14.03.2024, <https://github.com/NVIDIA/DLSS/blob/main/LICENSE.txt> [B]. Wesentlich:
- Vor einer kommerziellen Veröffentlichung NVIDIA über ein Formular benachrichtigen.
- NVIDIA-Zeichen auf Startbild, „Über“-Seite und im Abspann, mit Freigabe der Muster.
- Weitergabe nur als Teil der Anwendung, kein Zurückentwickeln, DLSS nur auf NVIDIA-Karten.
- Vorabfassungen (also die 5.9-Beta) ausdrücklich nicht für den Produktivbetrieb.
- Haftung auf 10 US-Dollar begrenzt, Freistellungspflicht, US-Recht und Exportregeln.

Maßgeblich ist die dem Paket beiliegende Lizenz. Ob vor dem Herunterladen zusätzlich ein Konto oder Häkchen verlangt wird: [OFFEN] (die abgerufenen Seiten zeigten keins).

**Ray Reconstruction mit Lumen:** Das Plugin enthält sie. Eine **inoffizielle Spiegelung** der Versionshinweise 8.2.0 sagt, sie unterstütze das Standard-Unreal nur „to a certain degree“ und vertrage sich nicht mit Substrate. [B, schwach] <https://www.scribd.com/document/972938468/ReleaseNotes-DLSS-Streamline-UE-Plugins>. Im Projekt ist Substrate nicht eingeschaltet (`r.Substrate` Standard 0, `RenderUtils.cpp:2238`). Die in Foren genannte Einstellung `r.NGX.DLSS.denoisermode 1` mit abgeschalteten Lumen-Entrauschern ist nicht geprüft.

**Vergleich mit TSR bei Laub:** Kein belastbarer Vergleich gefunden. Tests berichten, DLSS 4.5 flimmere weniger als DLSS 4; das sagt nichts über TSR. [B, schwach] <https://www.xda-developers.com/nvidia-dlss-45-is-a-huge-visual-leap-but-there-are-downsides/>

**Empfehlung [A]:** bei TSR bleiben. DLSS neu prüfen, sobald NVIDIA „UE 5.9“ ohne „Preview“ führt, dann nach Abschnitt 8 nebeneinander messen.

## 3. Nanite-Laub

**Bestand** [B, aus den Namenstabellen der Dateien]: Die Megaplants nutzen Nanite Assemblies und `ShapePreservation = Voxelize`; `r.Nanite.Foliage=True`.

| Ursache für Flirren oder Korn | Beleg | Abhilfe |
|---|---|---|
| Voxel: Normalen werden je Pixel zufällig gezogen. Epic will das künftig direkt im Shading nutzen, um Rauschen zu senken. | [B] <https://dev.epicgames.com/documentation/unreal-engine/nanite-foliage> (5.9) | TSR mit hohem Verlauf, mehr Renderpixel (Nr. 3) [A] |
| Geometrie-Detail folgt unter TSR der Ausgabe- statt der Renderauflösung, also mehr Teilpixel-Dreiecke | [B] `DeferredShadingRenderer.cpp:390-403` (`r.Nanite.ViewMeshLODBias`), Folgerung [A] | Versuch `r.Nanite.ViewMeshLODBias.Enable=0`, falls Ferne flirrt (weniger Detail) |
| Texturen werden bei Hochskalierung schärfer abgetastet: Versatz = log2(Renderanteil) - 0,3 | [B] `SceneVisibility.cpp:182-192` und um 5398; bei 66,7 % rund -0,9, bei 50 % -1,3 [A] | Versuch `r.ViewTextureMipBias.Offset=0` (ruhiger, etwas weicher) |
| Ausgeschnittene (Masked) Blätter | [B] Epic: teuer, echte Geometrie vorziehen: <https://dev.epicgames.com/documentation/unreal-engine/working-with-naniteenabled-content> | siehe unten |
| Falsche Bewegungsvektoren bei Wind | [B] TSR-Hilfetext | mit `show VisualizeReprojection` prüfen |

**Masked oder modelliert [OFFEN]:** Das Muttermaterial `MA_Foliage_Trees` enthält `BLEND_Masked`, die Instanzen überschreiben die Mischart; der Wert ist aus der Datei nicht lesbar. Im Editor nachsehen. Falls Masked: in den `_CA`-Texturen „Scale Mips For Alpha Coverage“ einschalten (`Texture.h:1370-1376`), Schwelle im Alphakanal gleich dem Clip-Wert. In den Dateien ist der Haken nicht gespeichert, also vermutlich aus [A].

**Preserve Area:** Epic empfiehlt es für Laub [B], hier ist stattdessen Voxelize gewählt (ersetzt es laut Foliage-Seite). So lassen.
**Pixel Programmable Distance** (je Komponente, `StaticMeshComponent.h`, `SkinnedMeshComponent.h`): schaltet Masked jenseits einer Entfernung ab. Nur bei Masked sinnvoll; Kronen wirken dann dichter [A].
**`r.Nanite.MaxPixelsPerEdge`** (Standard 1, `NaniteCullRaster.cpp:137-143` [B]): kleiner bringt feinere Geometrie und kostet Zeit; gegen Flirren kein Mittel [A].
**Wind:** Dynamic Wind bewegt über Skelette, nicht über WPO; Skinning ist laut Epic günstiger und behält nach den 5.9-Versionshinweisen die Bewegungsvektoren. [B] <https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes>. Nanite Foliage ist laut Epic noch experimentell.

## 4. Virtuelle Schattenkarten, MegaLights, Lumen

### Seitenspeicher (neue Messung)

- [M] Im Wald lief der Speicher bei 4096 Seiten über; jetzt 12288.
- [B] Überlauf heißt laut Engine „missing shadow“: `VirtualShadowMapCacheManager.cpp:736` und `:1085`. Dass welche Seiten fehlen von Bild zu Bild wechselt und als Flackern erscheint: [A].
- [B] Stufen: Code 2048, Episch 4096, Filmreif 8192. Der ini-Wert hat Vorrang.
- Speicher [A aus B]: Seite 128 x 128 Texel zu 4 Byte, Pool mit 2 Lagen (fest und bewegt), also 128 KiB je Seite: 4096 = 0,5 GiB, 8192 = 1 GiB, 12288 = 1,5 GiB, dazu kleinere Hilfspuffer. Belege: `VirtualShadowMapDefinitions.h:14`, `VirtualShadowMapArray.cpp:2585-2589`, `...CacheManager.cpp:1118-1126`.
- Kommt die Meldung wieder: Bedarf senken statt Speicher weiter erhöhen. Episch setzt `r.Shadow.Virtual.ResolutionLodBiasDirectional=-1.5`; jede +1 halbiert die Auflösung, braucht also grob ein Viertel der Seiten. [B] `VirtualShadowMapClipmap.cpp:44-47`, `BaseScalability.ini`. Versuch -1.0 (etwa halbe Seitenzahl) [A].
- Kontrolle: Bildschirmmeldung „Page Pool overflow“ und `r.Shadow.Virtual.Stats.Visible 1` (`ShowStats` ist seit 5.7 veraltet, `VirtualShadowMapArray.cpp:418` [B]).

### Schattenrauschen

Weiche Sonnenschatten entstehen aus Zufallsstrahlen: Code 7 Strahlen zu 8 Proben, Episch 8 zu 4, Filmreif 16 zu 8. [B] `VirtualShadowMapArray.cpp:780-791`, `BaseScalability.ini`.

```
r.Shadow.Virtual.SMRT.RayCountDirectional=16
r.Shadow.Virtual.SMRT.SamplesPerRayDirectional=8
```

Nur setzen, wenn bei Sonne Korn in Halbschatten sichtbar ist; bei bedecktem Himmel bringt es kaum etwas, kostet aber [A]. Das neue „Stochastic PCSS“ aus 5.9 ist schneller, aber schlechter: nicht verwenden. [B] Versionshinweise 5.9.

### MegaLights

Nicht eingeschaltet (`r.MegaLights.EnableForProject` 0) und ohne Unterstützung für die Sonne im Standard. [B] `MegaLights.cpp:29-34`, `:210-214`. Für diese Außenwelt nicht einschalten [A].

### Lumen

- Episch: Sondenraster 16 Pixel, 8 x 8 Richtungen. Filmreif: 8 Pixel, 16 x 16. [B] `BaseScalability.ini`. Filmreif ist ruhiger und deutlich teurer; in 4K nicht gemessen [OFFEN].
- Günstiger zuerst: Nr. 10.
- Helle Einzelpunkte: `r.Lumen.ScreenProbeGather.MaxRayIntensity` (Standard 10) senken; nimmt auch echtes Streulicht [B Hilfetext].

## 5. Wasser und Spiegelungen

Beispiel eines eigenen Single-Layer-Water-Materials. Die Idee „Rauheit aus der nicht mehr darstellbaren Wellenvarianz“ ist schon eingebaut und richtig. Sie wird an drei Stellen ausgehebelt:

1. **Deckel zu niedrig** (Zeile 46 und 234): `min(pow(2.6e-6+rest,.25), RM)` mit `RM=0.26`. Das entspricht einer Neigungsvarianz von 0,0046. Bei 17 m/s steht die Gesamtvarianz nach eigener Formel (Zeile 121) bei etwa 0,08; sind alle Rippel weggefiltert, landen davon rund 0,05 in `rest`, also Rauheit um 0,48. Bei Wind ist die Ferne daher viel zu spiegelglatt und wechselt hart zwischen Himmel und Waldsaum. [B Code, A Folgerung]
2. **Flacher Blick** (Zeile 125): `fp=dist*PW/sqrt(|V.z|)`. In Blickrichtung ist der Fußabdruck eines Pixels `dist*PW/|V.z|`. Bei `V.z=0,02` wird rund siebenfach zu wenig gefiltert: waagerechte Streifen. [A]
3. **Fester Pixelwinkel** `PW=0.0007`: passt bei 90 Grad Bildwinkel zu etwa 2860 Pixeln Breite. Bei 2560 wären es 0,00078, bei 1920 0,0010. [A]

Dazu: Die zehn Geometriewellen werden weggefiltert (Zeile 91), ihre Neigung wandert aber nicht in `rest`. Ergänzen: `rest += 0.5*(am*kx)^2*(1-Filter^2)` [A]. Und die Klemme `R.z >= 0.02` lenkt flache Spiegelstrahlen in den dunklen Waldsaum; mit mehr Rauheit mittelt sich das aus [A].

**Spiegelungen:**
- `r.Water.SingleLayer.Reflection.Denoising=1` ist in der ini gesetzt, `DownsampleFactor` 1: richtig. [B] `SingleLayerWaterRendering.cpp:70-96`.
- Eigene Lumen-Strahlen nur bis Rauheit 0,4 (Vorgabe der Nachbearbeitung), darüber aus dem Zwischenspeicher, also weicher. [B] `Scene.cpp:660`, `LumenReflections.cpp:439-446`. Deshalb `RauheitMax` 0,40, 0,50, 0,55 vergleichen.
- Wasser schreibt Bewegungsvektoren für die Fläche (`SingleLayerWaterRendering.cpp:165-171`), aber nicht für die Rippel im Normalenfeld: Nr. 7. [B/A]

Die Rippel sind gerechnetes Rauschen ohne Mipmaps, die Filterung muss also im Code passieren [A]. Ein Forenfall zu Streifen auf fernem „Single Layer Water“ nennt ebenfalls Normalen-Aliasing: <https://forums.unrealengine.com/t/singlewater-layer-shader-rendering-at-distance/1351302> (29.10.2023).

## 6. Volumetrische Wolken und Nebel

### Wolkenkorn (neue Messung, mit Erklärung)

[M] Mit `r.VolumetricCloud.DistanceToSampleMaxCount=4` ist das Korn weg.

[B] Schrittzahl je Strahl = `max(SampleMin, SampleMax * saturate(Weg / Distanz))` (`VolumetricCloud.usf:711`). `SampleMax = min(96 * view_sample_count_scale, 768)` (`VolumetricCloudRendering.cpp:1779-1782`, `VolumetricCloudComponent.h:236`), hier 192. `SampleMin` 2, Distanz Standard 15 km.

Beispiel für die Grundeinstellung mit 450 m dicker Schicht (`15_himmel.py:128`), Weg ungefähr 0,45 km / sin(Höhenwinkel) [A]. Das Wettersystem ändert die Dicke je nach Wolkenart (300 m bis mehrere km, `23_wetter.py:61`, `SeeHimmel.cpp:133`); dickere Schichten bekommen entsprechend mehr Schritte und kosten mehr:

| Blickhöhe | Weg | Schritte bei 15 km | Schritte bei 4 km |
|---|---|---|---|
| senkrecht | 0,45 km | 6 (75 m je Schritt) | 22 (21 m) |
| 15 Grad | 1,7 km | 22 | 83 |
| 5 Grad | 5,2 km | 66 | 192 |

Kosten [A]: bis knapp viermal so viele Schritte im Wolkendurchgang; mit `ProfileGPU` messen. Zu teuer? Dann `view_sample_count_scale` 1,5 oder statt der Distanz `r.VolumetricCloud.SampleMinCount=12` versuchen. Die Stufen setzen die Distanz selbst auf 15 oder 25; der ini-Wert gewinnt. [B]

### Rendermodus

`r.VolumetricRenderTarget.Mode=1` (ini und `92_foto.py`): halbe Auflösung, in 5.9 **ohne** eigene Mittelung über die Zeit (`VolumetricRenderTarget.cpp:138-150, 326-330, 821-826`), der Strahlbeginn wird je Bild zufällig versetzt (`VolumetricCloud.usf:797-806`). Restkorn glättet nur TSR. [B] Epic nennt Modus 1 für den Blick vom Boden: teurer, sieht besser aus. <https://dev.epicgames.com/documentation/unreal-engine/volumetric-cloud-component-in-unreal-engine>. Später im Spiel erprobt (`unreal-wolken.md`, Kopfabschnitt 26.12.2026): Nach Behebung der Conservative-Density-Körnung liefert Modus 0 + `r.VolumetricRenderTarget.PreferAsyncCompute=1` bei einem Viertel der Bildpunkte dasselbe Bild; unter Lumen verlangt `PreferAsyncCompute=1` zwingend `r.VolumetricCloud.ApplyFogLate=1` (Vorgabe 1; berichtigt 29.12.2026, Quelltext 5.9.0: VolumetricCloudRendering.cpp:103-106).

### Nebel

- Episch: Zellen 8 Pixel, 128 Tiefenscheiben; Filmreif: 4 Pixel. Zeitliche Mittelung 0,9. [B] `BaseScalability.ini`, `VolumetricFog*.cpp`.
- Bei Streifen: `r.VolumetricFog.GridSizeZ=160`. Bei Korn: `r.VolumetricFog.HistoryWeight=0.95` (reagiert träger) oder `GridPixelSize=4` (teurer). [A]
- Die Nebelschwaden (Local Fog Volumes) werden gerechnet statt abgetastet und rauschen nicht [A].

## 7. Bildstimmung wie durch eine Kamera

Engine-Vorgaben [B] `Scene.cpp:447-660`: Schärfen 0, Filmkorn 0, Farbsaum 0, Randabdunklung 0,4, Überstrahlen 0,675, Bewegungsunschärfe 0,5 (Ziel 30), Filmkurve Slope 0,88 / Toe 0,55 / Shoulder 0,26. Tonwertverfahren: Filmic (Projektvorgabe), seit 5.9 wahlweise „Standard ACES“ (ACES 2.0), bei dem Slope, Toe und Shoulder nicht wirken (`Scene.h:70-83`).

| Mittel | Empfehlung [A] | wirkt natürlich oder billig |
|---|---|---|
| Schärfen | 0,3 bis 0,5 | darüber helle Säume und flimmernde Nadeln. Der Filter schont sehr helle Kanten [B] `PostProcessTonemap.usf:440-490` |
| Filmkorn | 0 | genau das wird als Körnung bemängelt |
| Farbsäume | 0 | wirkt sofort billig |
| Randabdunklung | 0,2 bis 0,3 | 0,4 fällt bei hellem Himmel auf |
| Überstrahlen | schwach | starkes Glühen macht alles milchig |
| Bewegungsunschärfe | Versuch 0,2 bis 0,3 bei Ziel 60 | glättet Wellen und Halme; derzeit ganz aus (`r.MotionBlurQuality=0`) |
| Tiefenunschärfe | im Spiel aus | nur Fotomodus |
| Tonwertkurve | Filmic lassen | ACES 2.0 nur im direkten Vergleich |
| Lokale Detailstärke | 1,0 (so in `15_himmel.py`) | über 1 verstärkt Krissel |

Versuch Bewegungsunschärfe: ini `r.MotionBlurQuality=3`, im Nachbearbeitungsvolumen `motion_blur_amount=0.25`, `motion_blur_target_fps=60`. Die ini-Zeile `=0` muss dann raus.

„Weich und scharf zugleich“ entsteht so [A]: genug Renderpixel und Verlauf (weich, ohne Treppen), danach wenig Schärfen (klar), keine Zusatzeffekte.

## 8. Objektiv messen

**Prinzip [A]:** Kamera fest, Welt fast angehalten. Was sich dann noch von Bild zu Bild ändert, ist Flimmern oder Rauschen. Dazu ein zweiter Lauf mit Wind, um Nachziehen zu sehen.

**Nicht** `pause` oder `r.Test.FreezeTemporalHistories` verwenden: beides friert die Verläufe ein. [B] `SceneViewState.h:305-312`, `SceneVisibility.cpp:453-466`.

Aufnahme (jedes Bild nach `Saved\Screenshots`; `-DumpMovie` siehe `LaunchEngineLoop.cpp:4458`, `-fps`/`-benchmarkseconds` ab `:4862` [B]):

```
UnrealEditor.exe <Projekt>.uproject <Karte> -game -windowed -ResX=3840 -ResY=2160 -benchmark -fps=60 -benchmarkseconds=6 -DumpMovie -ExecCmds="slomo 0.0001"
```

Ob `slomo` im Spielstart greift, ist [OFFEN] (sonst Zeitdehnung im Spielcode setzen). Die Bilder brauchen mehrere GB.

Auswertung mit dem vorhandenen Python-Umfeld (numpy, PIL):

```python
import sys, glob, numpy as np
from PIL import Image
f = sorted(glob.glob(sys.argv[1] + '/*.png'))[-120:]
s = s2 = 0
for x in f:
    a = np.asarray(Image.open(x).convert('L'), dtype=np.float64)
    s, s2 = s + a, s2 + a * a
m = s / len(f); std = np.sqrt(np.maximum(s2 / len(f) - m * m, 0))
lap = 4*m[1:-1,1:-1] - m[:-2,1:-1] - m[2:,1:-1] - m[1:-1,:-2] - m[1:-1,2:]
print(f'Flimmern Mittel {std.mean():.2f}  95% {np.percentile(std,95):.2f}  Anteil>4 {(std>4).mean()*100:.1f}%  Schärfe {lap.var():.1f}')
Image.fromarray(np.clip(std*20, 0, 255).astype(np.uint8)).save(sys.argv[1].rstrip('/\\') + '_flimmern.png')
```

Je Änderung denselben Blick, getrennt nach Ausschnitten (Nadeln, Schilf, Himmel, ferne Wellen). Ziel: Flimmern runter, Schärfe nicht runter. Für „wie nah an sauber“: Referenzbild mit `r.ScreenPercentage=200`, eingeschwungen, und NVIDIA FLIP (<https://github.com/NVlabs/flip>, BSD-3, v1.7; nicht installiert).

**Konsole:**

| Befehl | zeigt |
|---|---|
| `stat unit`, `stat gpu`, `ProfileGPU` | Bildzeit, Kosten je Durchgang |
| `stat tsr` | wie viele Pixel TSR wirklich bekommt |
| `show VisualizeTSR` mit `r.TSR.Visualize 0` | angesammelte Proben |
| `r.TSR.Visualize 2` / `3` | Verlauf verworfen / begrenzt |
| `r.TSR.Visualize 7` | wo der Flimmerschutz greift |
| `r.TSR.Visualize 15` | erkannte dünne Geometrie |
| `show VisualizeReprojection`, `show VisualizeMotionBlur` | falsche Bewegungsvektoren |
| `r.Test.FreezeTemporalSequences 1` | Jitter anhalten: trennt Kantenflimmern von anderem Rauschen [A] |

Werte zu `r.TSR.Visualize`: `TemporalSuperResolution.cpp:415-440` [B].

---

## 9. Feinschliff-Prüflauf und Ausgabe mit DLSS/HDR (28.12.2026 20:55)

Webrecherche, nicht nachgestellt. Eine gemeinsame amtliche oder Studio-Prüfliste für den Grafik-Feinschliff wurde nicht gefunden; die Liste ist zusammengestellt [A].

**Regeln für Zwischenbilder und HDR** [B] NVIDIA Streamline `ProgrammingGuideDLSS_G.md`: UI getrennt halten (HUDless + UI-Alpha in Backbuffer-Größe); DLSS-G vor Menü, Laden, Pause und jedem Größen- oder Moduswechsel abschalten; HDR nur als HDR10/RGB10; Bewegungsunschärfe halbieren; feste Bildraten über Reflex begrenzen. Fehler zuerst gegen TSR ohne Zwischenbilder halten [A].

**Prüflauf** [A]:
- Feste Route im echten Spiel, nicht nur im Editor, in Zielauflösung mit Vergleichsbildern.
- Tageszeiten und Wetterlagen; innen, außen, am und unter Wasser, im Fahrzeug, Fernblick, Kartenrand.
- Schnell bewegen und teleportieren (Aufploppen, Streaming).
- Jede Grafikstufe, DLSS-Stufe, Zwischenbilder, HDR im laufenden Spiel hin und zurück.
- Fenster, Vollbild, Alt+Tab, Minimieren, Pause, Ladebild.
- Dauerlauf von einer Stunde, danach Protokoll nach `Warning|Error|missing usage flag|overflow|exceeded|Failed to compile|DEVICE_REMOVED|PSO PRECACHING MISS` durchsuchen.
