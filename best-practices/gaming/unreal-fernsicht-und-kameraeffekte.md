# Glaubwürdige Ferne, Kameraeffekte und Grafikschalter (Unreal Engine 5.9)

**Stand:** 28.12.2026 (Abschnitt 8 Tiefenunschärfe neu, übriger Stand 25.12.2026 20:44) · **Anker:** Unreal Engine 5.9.0 · Webrecherche plus Engine-Quelltext, Werte ohne Quelle sind Ableitungen [A]. Beispiel: Seenlandschaft, Blick über 300 bis 4000 m Wasser auf bewaldete Hänge.

Selbst am Bild bestätigt: Der größte Fehler war kein Grafikschalter, sondern fehlender Wald (unvollständig geladene Welt, siehe `bugs/gaming/unreal-engine.md`). Erst prüfen, ob alles da ist, dann an Dunst und Kanten drehen.

Kurzfassung: `unreal-fernsicht-und-kameraeffekte-kurzcheck.md`

## Kurzbefund aus den eigenen Dateien

1. **Die Hänge sind ab 150 bis 170 m kahl.** Landscape Grass endet bei `Wiese` 45 m, `WieseFern` 150 m, `Ufergras` 170 m (`Werkzeug/bau/07_boden.py:228-241`). Von 300 bis 4000 m trägt allein die Bodenfarbe. [B]
2. **Das Bodenmaterial rechnet ungefiltertes Rauschen.** `v()`, `f()` sind Werterauschen ohne Mipmaps (`07_boden.py:75-76`); `fz` hat Zellen von 2,7 und 1,1 cm und verändert die Schichtgewichte, die danach hoch 4 genommen werden. Ein Renderpixel ist bei 66,7 % schon ab etwa 14 m größer als 1,1 cm. Das ist eine wahrscheinliche Ursache für „verpixelt“ in der Ferne. [B Code, A Folgerung]
3. **Häuser nutzen „Preserve Area“** (`51_haeuser_import.py:157`). Epic empfiehlt das ausdrücklich nur für Laub. [B] Wahrscheinliche Ursache für „kastig“. [A]
4. **Der Dunst ist in der Menge plausibel** (rund 0,1 je km, Sicht etwa 40 km), aber auf 4 km ist Luft ohnehin zart. Dunst allein rettet die Ferne nicht. [A]

---

## 1. Was Ferne glaubwürdig macht

### Messwerte klare nordische Luft

| Größe | Wert | Beleg |
|---|---|---|
| Streuung Teilchen 550 nm, Hyytiälä (Finnland, Nadelwald), Mittel 10/2006 bis 05/2009 | 18 Mm⁻¹ = 0,018 je km | [B] <https://acp.copernicus.org/articles/11/4445/2011/> |
| Absorption Teilchen ebenda | 2,1 Mm⁻¹ = 0,0021 je km; Albedo Sommer 0,91 | [B] ebenda (Jahresmittel, trocken gemessen) |
| Reine Luft (Rayleigh) bei 520 nm, Meereshöhe | 13,2 Mm⁻¹, Sichtgrenze etwa 296 km | [Z] <https://en.wikipedia.org/wiki/Visibility> |
| Unreal-Vorgabe Rayleigh R/G/B | 0,0058 / 0,0136 / 0,0331 je km | [B] `SkyAtmosphereComponent.cpp:105` |
| SMHI-Einstufung | über 30 km „sehr gut“, 10 bis 30 km „gut“, 1 bis 10 km Dunst, unter 1 km Nebel | [Z] <https://www.smhi.se/kunskapsbanken/meteorologi/dimma-och-fuktdis/sikt> |

Median der Sommersicht in Westschweden: nicht gefunden [OFFEN].

### Kontrastabfall (Koschmieder: Sicht V = 3,912 / Dämpfung bei 2 % Schwelle)

Durchlass `T = exp(-β·d)`. `1-T` ist der Anteil Himmelslicht vor dem Objekt. [A, gerechnet]

| Gesamtdämpfung β | 300 m | 1 km | 2 km | 4 km |
|---|---|---|---|---|
| 0,039 je km (Sicht 100 km, sehr klar) | 0,99 | 0,96 | 0,93 | 0,86 |
| 0,065 je km (Sicht 60 km, klarer Sommertag) | 0,98 | 0,94 | 0,88 | 0,77 |
| 0,098 je km (Projekt jetzt: Nebel 0,083 + Luft 0,015) | 0,97 | 0,91 | 0,82 | 0,68 |

Projektformel: Dämpfung des Höhennebels je km = `FogDensity × 69,3` (Basis 2, `ln(2)·100 = 69,315`, Dichte/1000 je cm; `HeightFogCommon.ush:210-214`; nach Koschmieder 2 % → `56,4 / Sichtweite[m]`, der in `unreal-engine.md` genannte Faktor `43,2` nutzt still eine 5-%-Schwelle ohne Atmosphärenanteil; berichtigt 29.12.2026, Quelltext 5.9.0: HeightFogCommon.ush:210-214). Höhenabfall 0,1 halbiert erst alle 100 m.

**Farbverschiebung:** nur durch Rayleigh. Auf 4 km kommen 12 % blaues, 5 % grünes, 2 % rotes Himmelslicht dazu [A]. Dunkler Wald wird also leicht bläulich und heller, helle Häuser kaum anders. Der Höhennebel färbt neutral bis himmelfarben (Himmelsanteil über `SkyAtmosphereAmbientContributionColorScale`, `HeightFogCommon.ush:190-191`; `r.SupportSkyAtmosphereAffectsHeightFog` Standard 1, `SkyAtmosphereRendering.cpp:101`). [B]

**Projekt gegen Messung:** `23_wetter.py` setzt bei klarer Luft `mie_scattering_scale 0.001`, Absorption 0,00015, also 18-mal weniger als in Hyytiälä gemessen. Die Menge holt der Höhennebel nach. Unreal-Vorgabe wäre 0,004. Mehr Mie macht laut Projektnotiz den Abend gelb-orange. [B Code]

### Horizont, Nebel über Wasser, Staffelung

- Am Horizont läuft Ferne in die Himmelsfarbe. Staffelung entsteht erst, wenn Kämme in **verschiedenen Entfernungen** stehen: ein weiterer Waldsaum in 5 bis 10 km (nur Silhouette, ohne Schatten) gibt eine zweite Blaustufe. [A]
- Im Video ist der ferne Wald sehr dunkel, fast eine Fläche, mit weichem Saum; dazu Flecken unterschiedlichen Alters (Schonungen, junger heller Wald). Im Spiel sind die Hänge hell oliv mit blassen grauen Flecken und einer gleichmäßigen Zackenreihe am Kamm. [B Bildvergleich `videoblick.jpg`, `fern.jpg`; die fehlenden Waldabschnitte wurden nicht bewertet]
- Bodennebel über Wasser nur morgens und abends. Vorhanden: zehn Local Fog Volumes. Zusätzlich möglich: „Second Fog Data“, eine zweite Nebelschicht mit eigener Höhe und eigenem Abfall. [B] <https://dev.epicgames.com/documentation/unreal-engine/exponential-height-fog-in-unreal-engine>
- „Fog Screen Space Scattering“ (`bEnableFSSS`, als EXPERIMENTAL markiert, `ExponentialHeightFogComponent.h:196-230`, Standard aus) verwischt, was hinter dickem Nebel liegt. Für klare Tage nicht nötig; in 5.8 wurden Artefakte bei dickem Nebel und feinen Netzen gemeldet. [B Code; Z] <https://forums.unrealengine.com/t/fog-artifacts-in-5-8/2762892>
- Blickfeld: 4K bei 90° ergibt 0,52 m je Pixel in 1 km; ein 15-m-Baum in 4 km ist 7 Pixel hoch (Renderauflösung 66,7 %: 5). Vorgaben im Spiel 90° (Ich) und 78° (Verfolger), Regler vorhanden (`SeeEinstellungen.h:19-20`). Kleineres Blickfeld holt die Ferne heran. [A, B]

### So machen es andere (nur Belegtes)

| Spiel | Belegt | Quelle |
|---|---|---|
| Red Dead Redemption 2 | Voxel-Raymarching für Streuung und Durchlass, Sondengitter für Himmelslicht [B Kurzfassung]; nah volles Sichtkegel-Volumen, fern nur Strahlen [Z] | <https://advances.realtimerendering.com/s2019/index.htm>, <https://imgeself.github.io/posts/2020-06-19-graphics-study-rdr2> |
| Ghost of Yōtei | Ferne Berge: Modelle und Geländematerial in höher aufgelöste Texturen gebacken; über eine Million Bäume, Steine, Büsche auf etwa 60.000 gezeichnete reduziert; lokale Nebelvolumen; Wolkenschattenkarte für ferne Lichtstrahlen [B] | <https://blog.playstation.com/?p=411201> |
| Witcher 4 (UE-Vorführung) | Nanite Foliage: nah Nadeln als Geometrie, fern Voxel; PS5, 60 Bilder, Raytracing [Z] | <https://www.pcgamer.com/hardware/the-witcher-4s-leafy-glory-is-all-down-to-epics-nanite-foliage-and-largely-so-is-the-fact-it-can-run-ray-traced-at-60-fps-on-a-lowly-ps5> |
| Kingdom Come 2 | CryEngine mit Voxel-Licht (SVOGI) [Z]; zur Ferne nichts Belastbares | <https://www.gamepro.de/artikel/kingdom-come-deliverance-2-clevere-grafiktechnik,3427400.html> |
| Horizon Forbidden West | Zur Fernbaumtechnik keine belastbare Quelle gefunden [OFFEN] | |
| GTA VI | Raytracing-GI auf allen Geräten; Nachbearbeitung nach Film- und Kameravorbild für HDR und SDR; 1440p auf 4K mit eigenem TAA; Vignette Absicht und nicht abschaltbar. Nichts zu Dunst oder Sichtweite [Z] | <https://ixbt.games/en/news/2026/11/18/rockstar-raskryla-texniceskie-podrobnosti-gta-vi-30-fps-na-vsex-konsoliax-razresenie-i-osobennosti-grafiki.amp.html> |

### Das sollten wir jetzt ändern (Ferne allgemein)

1. Fernen Waldsaum am Welt­rand in 5 bis 10 km ergänzen (Silhouette ohne Schatten), dann staffelt die Luft von selbst. [A]
2. `aerial_pespective_view_distance_scale` 1,0 auf **1,8** (in `23_wetter.py` die Formel mal 1,8). Hebt die Blaustaffelung, ohne den Himmel zu ändern. [A]
3. `mie_scattering_scale` 0,001 auf **0,004**, Absorption **0,0004**; dafür Höhennebel klar 0,0012 auf **0,0007**. Abendfarbe gegen Video prüfen. [A]
4. Lokale Belichtung: `local_exposure_shadow_contrast_scale` 0,65 auf **0,85**, damit ferner Wald dunkel bleibt. [A]

---

## 2. Fernbäume

| Thema | Befund | Beleg |
|---|---|---|
| Voxel | Nanite schaltet je Cluster auf Voxel, wenn der Fehler kleiner ist als mit Dreiecken; Normale je Pixel zufällig (Rauschquelle, soll künftig ins Shading) | [B] <https://dev.epicgames.com/documentation/unreal-engine/nanite-foliage> |
| Imposter | In 5.9 im Nanite-Code kein Imposter-Schalter mehr gefunden. Eigene Imposter brauchen das Plugin ImpostorBaker; bei Voxeln nicht nötig | [B Suche in `Renderer/Private/Nanite`], [A] |
| Wind | Unter `r.Skinning.DefaultAnimationMinScreenSize` (0,1) steht die Instanz; ferne Bäume sind also schon still | [B] `SkinningSceneExtension.cpp:127`, Foliage-Seite |
| Sonnenschatten | VSM-Clipmaps Stufe 6 bis 22, bis etwa 40 km; Nanite wirft in jeder Entfernung. Nur Nicht-Nanite wechselt hinter `Dynamic Shadow Distance` (hier 600 m) auf Distanzfeld-Schatten | [B] <https://dev.epicgames.com/documentation/unreal-engine/virtual-shadow-maps-in-unreal-engine> |
| Selbstschatten fern | Forenmeldungen: Laub verliert in der Ferne Selbstschatten (seit 5.5) | [Z] <https://forums.unrealengine.com/t/nanite-trees-self-shadowing-disappears-at-distance/2272248> |
| Umgebungsverdeckung | Lumen-Szene reicht standardmäßig 200 m (`LumenSceneViewDistance 20000`, `Scene.cpp:594`), laut Epic bis 800 m erhöhbar; dahinter nur noch Screen Traces. Distance Field AO hilft mit Lumen nicht | [B] <https://dev.epicgames.com/documentation/unreal-engine/lumen-technical-details-in-unreal-engine> |
| Far Field | GI und Spiegelung bis 10 km (`r.LumenScene.FarField=1`), braucht World Partition mit gebautem HLOD1 und `r.RayTracing.Culling.Radius` passend | [B] ebenda, `LumenScene.cpp:85-116` |
| Raytracing-Stellvertreter | Gehäutete Nanite-Netze sind als vereinfachte Netze im Raytracing (`r.RayTracing.Geometry.NaniteSkinnedProxies 1`) | [B] `NaniteResources.cpp:192` |
| Lumen World Cache | Neu in 5.9, ersetzt den Surface Cache, Standard nicht unterstützt (`r.Lumen.WorldCache.Supported false`). Nicht einschalten | [B] `LumenWorldCache.cpp:29-42` |

**Durchleuchtung und Farbe:** Im Fernen entscheidet der Mittelwert. Farbunterschied zwischen Bäumen am sichersten im Material aus Weltposition (Zellen 6 m und 60 m, Helligkeit ±12 %, Farbton Richtung Gelbgrün oder Blaugrün), weil ungeprüft ist, ob `PerInstanceRandom` bei gehäuteten Instanzen wirkt. [A] Kronenunterteil mit der Höhe abdunkeln (unten 0,6, oben 1,0) ersetzt ferne Verdeckung billig. [A]

**Gegen Flimmern und harte Kanten:** eingeschwungen beurteilen, `r.ScreenPercentage` 66,7 oder höher, TSR-Verlauf 200. Bleibt es: `r.Nanite.ViewMeshLODBias.Enable=0` oder `r.ViewTextureMipBias.Offset=0` versuchen (Belege in `unreal-bildqualitaet.md`). Harte Zacken am Kamm sind vor allem gleich hohe Bäume, kein Filterfehler. [A]

### Das sollten wir jetzt ändern (Fernwald)

1. Höhenstreuung der Weltbäume vergrößern: Faktor **0,6 bis 1,3** um die Zielhöhe, zusätzlich 2 % Überhälter (×1,4). [A]
2. Bestände nach Alter in `wald_planen.py`: Flecken von 1 bis 4 ha, etwa 15 % junger Wald (4 bis 8 m, heller), 5 % Kahlschlag mit Büschen; Birken in Gruppen am Ufer. [A, Video Bild 106]
3. Farbstreuung im Baummaterial über Weltposition (6 m und 60 m). [A]
4. Höhenverlauf 0,6 bis 1,0 auf die Kronenfarbe. [A]
5. `lumen_scene_view_distance` im Nachbearbeitungsvolumen 20000 auf **80000** (800 m), Kosten messen. Far Field erst, wenn das nicht reicht (HLOD-Aufwand). [A]

---

## 3. Fernwiesen und Hänge ohne Grasgeometrie

Zu Sheen/Fuzz und zum Fernübergang in Ghost of Tsushima keine belastbare Quelle [OFFEN]; aus dem Vortrag wird nur weitergegeben: fern breitere Halme, halbe Anzahl [Z] <https://gdcvault.com/play/1027214/contactUs>. Substrate ist im Projekt aus, ein echtes Fuzz-Modell gibt es also nicht. Alles Folgende ist [A].

Passend zu den Namen in `07_boden.py` (`V` = Flächennormale, `K` = Kameraort, `W` = Weltort in cm); nicht übersetzt, vorher mit `hlsl_pruefen.py` prüfen.

```hlsl
// nach der Berechnung von dx, dy (Meter je Renderpixel)
float dist = length(W-K);                                // cm
float fp = length(dy);                                   // quer zum Blick, ohne Streckung durch flachen Winkel
// 1. Rauschen ausblenden, bevor die Zelle kleiner als zwei Pixel wird
float fz = (n.v(p*37.1)*.6 + n.v(p*91.7+5)*.4 - .5) * saturate(1 - fp/.012);
float e  = lerp(n.f(p*11.7), .5, saturate(fp/.05));      // entsprechend d (p*.9), q (p*3.1) mit größeren Schwellen
// 2. Makrovariation, erst ab 100 m
float fern = smoothstep(100, 400, dist*.01);
float m1 = n.f3(p/40), m2 = n.f3(p/220 + 9);
c *= lerp(1, .82 + .36*m1, fern*wW);                     // Helligkeit ±18 % nur auf Wiese
c *= lerp(float3(1,1,1), float3(1.12,1.04,.80), fern*wW*smoothstep(.55,.75,m2));   // trockene Flecken
// 3. streifender Blick: Wiese wirkt heller und gelblicher (Halmseiten)
float nv = saturate(dot(normalize(V), normalize(K-W)));
c *= lerp(float3(1,1,1), float3(1.10,1.06,.90), fern*wW*pow(1-nv,3));
```

Dazu in der Ferne Rauheit Richtung 0,9 und Specular Richtung 0,2 ziehen, sonst grauer Glanzschleier bei flachem Blick. Runtime Virtual Texture bringt hier wenig: die Farbe kommt ohnehin aus demselben Material.

### Das sollten wir jetzt ändern (Hänge)

1. Ungefiltertes Rauschen nach Pixelgröße ausblenden (`fz`, `e`, `q`, `d`, auch in Normale und Rauheit). Wirkt gegen Krisseln, kostet nichts.
2. Makrovariation 40 m und 220 m (±18 %, trockene Flecken).
3. Graue Fels- und Sandflecken in der Ferne um etwa 30 % abdunkeln und mit Moos, Heide, Büschen brechen.
4. `WieseFern` 150 m auf **350 m**, Dichte 3,5 auf 1,0 je m², Größe ×1,6.
5. Büsche (Wacholder, Zwergbirke, 1 bis 3 m, Nanite, Instanced Static Mesh, ohne Kollision) bis **1200 m**, 0,01 bis 0,03 je m², in Gruppen an Waldrändern, Steinen, Gräben.
6. Streifenblick-Farbe und Rauheit 0,9 / Specular 0,2 in der Ferne.

---

## 4. Häuser in der Ferne

- **Preserve Area** ist laut Epic nur für Laub gedacht („not for meshes that are not intended to be used as scene foliage“, Wortlaut laut Seitenauszug). [B] <https://dev.epicgames.com/documentation/unreal-engine/working-with-naniteenabled-content> Für Hauswände, Geländer, Sprossen auf `NONE` stellen. [A]
- **Dünne Teile:** 3 cm Sprosse ist schon ab etwa 40 m kleiner als ein Renderpixel (0,00078 je Meter). Ab 150 bis 250 m Geländerstäbe und Sprossen als eigene Netze ausblenden (`set_cull_distances`), Fensterteilung in die Textur. Heute 600 bis 900 m für Fensterflügel (`62_haeuser_setzen.py:74`). [A]
- **TSR:** Dünn-Geometrie-Erkennung ist mit Nanite Foliage an; dichte parallele Linien erkennt sie laut Epic nicht (siehe `unreal-bildqualitaet.md`).
- **Fensterspiegelung:** fern Rauheit anheben, `rau = max(rau, .35*smoothstep(100,600,Entfernung_m))`, sonst blitzen einzelne Pixel. Jenseits der Lumen-Szene spiegeln Fenster vor allem den Himmel. [A]
- **HLOD:** Bei dieser Weltgröße mit Nanite nicht nötig; nur für Far Field. [A]
- **Bodenkontakt:** dunkler, unregelmäßiger Saum im Bodenmaterial um jeden Grundriss (1 bis 2 m, Farbe ×0,7) und ein paar Büsche; Kontaktschatten wirken fern nicht. [A]

### Das sollten wir jetzt ändern (Häuser)

1. `shape_preservation` für Häuser auf `NONE`, neu einlesen (nur Laub behält seine Einstellung).
2. Dünne Teile ab 200 m ausblenden, Fensterteilung in die Textur.
3. Fensterrauheit nach Entfernung anheben.
4. Bodensaum und Bewuchs um Sockel.
5. Weiße Fassaden höchstens Grundfarbe 0,7, sonst leuchten sie fern wie Klötze.

---

## 5. Kameraeffekte wie im Film

Engine-Vorgaben [B] `Scene.cpp`: Bloom 0,675 (SOG), Schwelle -1 · Vignette 0,4 · Linsenschein 1,0, Schwelle 8 · Farbsaum 0 · Filmkorn 0 · Nachschärfen 0 · Bewegungsunschärfe 0,5 bei Ziel 30, Höchstwert 5 % · Blende f/4, Sensor 24,576 mm, Fokus 0 (aus) · lokale Belichtung 1,0.

| Effekt | Wert für dieses Spiel [A] | abschaltbar erwartet |
|---|---|---|
| Tiefenschärfe | im Spiel aus. Bei 35 mm und f/2,8 ist ab etwa 15 m Fokusabstand alles bis unendlich scharf (Hyperfokale f²/(N·c), c = 0,03 mm); Landschaft braucht sie nicht. Nur Nahaufnahme, Gespräch, Fotomodus: f/2,8 bis f/5,6 | ja |
| Bewegungsunschärfe | Stärke 0,3, `motion_blur_target_fps 60` | ja, unbedingt |
| Bloom | 0,35 bis 0,5 | ja |
| Lichtschächte | volumetrischer Nebel reicht; „Light Shafts“ am Sonnenlicht nur wenn gewünscht, Standard aus | ja |
| Linsenschein | aus oder 0,2 | ja |
| Filmkorn | 0 (Klage ist „verpixelt“); als Wahl anbieten | ja, unbedingt |
| Farbsaum | 0 | ja, unbedingt |
| Vignette | 0,25 | ja |
| Lokale Belichtung | Lichter 0,75, Schatten 0,85, Detail 1,0 | nein |
| Farbabstimmung | Weißabgleich 6500 K am Tag (vorhanden), Sättigung 1,0, Filmkurve Vorgabe | nein, Helligkeit ja |
| HDR | nur bei HDR-Bildschirm: `r.HDR.EnableHDROutput`, `r.HDR.Display.OutputDevice`, `r.HDR.Display.MaxLuminance` | ja |

Abschaltbarkeit: Bewegungsunschärfe, Filmkorn, Farbsaum, Tiefenschärfe stehen in Ratgebern regelmäßig auf der Abschaltliste [Z] <https://www.pcgamer.com/which-graphics-settings-should-i-always-disable/>, <https://www.slashgear.com/2087778/pc-video-game-graphics-settings-to-disable>. „Standardwerte der besten Spiele“ als Zahlen sind nicht veröffentlicht [OFFEN].

### Das sollten wir jetzt ändern (Kamera)

1. Vignette 0,4 auf 0,25 und Schalter dafür.
2. Bloom auf 0,4.
3. Linsenschein auf 0,2 (Vorgabe im Menü „Aus“).
4. Bewegungsunschärfe 0,3 bei Ziel 60, abschaltbar (vorhanden).
5. Tiefenschärfe in der Landschaft nie von selbst.

---

## 6. NVIDIA-Technik in 5.9

| Technik | Stand am 25.12.2026 | Bezug |
|---|---|---|
| DLSS-Plugin für 5.9 | Stand 29.12.2026 weiter nur **Beta 8.9.1 für „UE 5.9 (Preview 2)“** (kein finales 5.9.0-Plugin, kein UE 5.9.1), „experimental and should not be used in shipping titles“; lässt sich aber aus den mitgelieferten Quellen für 5.9.0 bauen (3,5 min, s. `unreal-weltbau-leistung-und-stabilitaet.md` 26.12.2026; berichtigt 29.12.2026) [B] | <https://developer.nvidia.com/rtx/dlss> |
| DLSS-Plugin für 5.5 bis 5.8 | 8.9.0 vom 16.10.2026; Paket mit Streamline 2.14.16, NGX 310.9.16 [B] | ebenda |
| Super Resolution, DLAA, Ray Reconstruction, (Dynamic) Multi Frame Generation | alle im selben Plugin [B] | ebenda |
| Reflex | **liegt schon in der Engine:** `Engine/Plugins/Runtime/Nvidia/Reflex`, Version 1.6 von Epic, Standard aus; `UReflexBlueprintLibrary::SetReflexMode`, `t.EnableReflexInEditor`. Kein Download [B] | Quelltext |
| Lizenz DLSS | NVIDIA RTX SDKs License: Benachrichtigung vor kommerzieller Veröffentlichung, NVIDIA-Zeichen, nur auf NVIDIA-Karten, Vorabfassungen nicht produktiv [B, ausführlich in `unreal-bildqualitaet.md`] | <https://github.com/NVIDIA/DLSS/blob/main/LICENSE.txt> |

**Nutzen bei fernem Laub:** kein belastbarer Vergleich DLSS gegen TSR gefunden [OFFEN].

**Gemeldete Fehler (Foren, keine amtliche Liste)** [Z]:
- Absturz beim Start mit 8.5.0 auf 5.7.4: <https://forums.developer.nvidia.com/t/dlss-4-5-ue5-plugin-causes-crash-on-startup/366794>
- Ray Reconstruction glättet Normal-Map-Details weg: <https://forums.developer.nvidia.com/t/dlss-4-5-ray-reconstruction-for-ue-treats-normal-maps-as-noise/383488>
- Super Resolution auf 5.7 schlechter als DLSS 4: <https://forums.developer.nvidia.com/t/dlss-4-5-super-resolution-does-not-work-in-unreal-5-7-4/365130>
- 5.8: `NGXVulkanRHIPreInit.dll` lädt nicht: <https://forums.unrealengine.com/t/nvidia-dlss-plugin-4-5-for-ue-5-8-cannot-load-ngxvulkanrhipreinit-dll-0xc0000092/2734222>
- 5.8.3 / Plugin 8.9.0 (von NVIDIA bestätigt, 8.9.1 ungeprüft, nicht im Spiel getestet): Regression in Movie Render Queue setzt `r.NGX.DLSS.Denoisermode` (Ray Reconstruction) auf `0` zurück und überschreibt INI-CVars; Abhilfe Plugin 8.8.0 oder MRQ-DLSS-Option weglassen: <https://forums.developer.nvidia.com/t/regression-in-v8-9-0-for-ue5-8-dlss-rr-not-working-in-mrq-with-start-console-commands/386415>

### Das sollten wir jetzt ändern (NVIDIA)

1. Bei TSR bleiben; DLSS neu prüfen, sobald „UE 5.9“ ohne „Preview“ angeboten wird (Download und Lizenz erst nach Freigabe).
2. Reflex-Plugin der Engine einschalten und im Menü „Aus / An / An + Boost“ anbieten. [A]

---

## 7. Grafikschalter eines AAA-Menüs

Vorhanden in `SeeMenue.cpp:303-335`: 9 Qualitätsgruppen, Baum-/Grasdetail, Bewegungs- und Tiefenunschärfe, Bloom, Linsenlicht, Lichtstrahlen, Dunst, Filmkorn, Farbsaum, Umgebungs- und Kontaktschatten, Vollbild, V-Sync, Bildgrenze, Kantenglättung, Bildschärfe, Nachschärfen, Helligkeit, Blickfeld.

Kosten: **alle geschätzt [A]** für 4K auf RTX 5090, außer der Renderauflösung: gemessen 46 Bilder/s bei 100 %, 78 bei vermutlich 50 % (`unreal-bildqualitaet.md`, eine Lage). Stufen 0 bis 4 = Niedrig, Mittel, Hoch, Episch, Filmreif (`BaseScalability.ini` [B]).

| Schalter | Variable | Stufen | Kosten | Stand |
|---|---|---|---|---|
| Bildschirmmodus, Auflösung | `UGameUserSettings`, `r.SetRes` | Fenster, randlos, Vollbild | keine | Modus da, Auflösung fehlt |
| Renderauflösung | `r.ScreenPercentage` (`sg.ResolutionQuality`) | 50 / 58 / 66,7 / 100 | 50 auf 100 %: etwa +9 ms (gemessen) | da |
| Hochskalierung | `r.AntiAliasingMethod`, `sg.AntiAliasingQuality` | TSR, TAA, FXAA | TSR 1 bis 2 ms | Verfahren da, TSR-Stufe fehlt |
| V-Sync, Bildgrenze | `r.VSync`, `t.MaxFPS` | 30 bis unbegrenzt | keine | da |
| Reflex | Plugin Reflex | Aus, An, Boost | keine Bildzeit | fehlt |
| Frame Generation | DLSS-Plugin | Aus, 2x bis 6x | | fehlt, für 5.9 nur Beta |
| HDR mit Spitzenhelligkeit | `r.HDR.EnableHDROutput`, `r.HDR.Display.MaxLuminance` | Aus, An | unter 0,3 ms | fehlt |
| Sichtweite | `sg.ViewDistanceQuality` (`r.ViewDistanceScale` 0,4 / 0,6 / 0,8 / 1 / 10) | 0 bis 4 | 0,5 bis 3 ms; „Filmreif“ ×10 kann viel mehr kosten | da |
| Schatten | `sg.ShadowQuality` (`r.Shadow.Virtual.*`, Nebelraster) | 0 bis 4 | 2 bis 5 ms zwischen 1 und 4 | da |
| Licht (GI) | `sg.GlobalIlluminationQuality` | 0 bis 4 | 3 bis 6 ms | da |
| Raytracing für Lumen | `r.Lumen.HardwareRayTracing` | Aus, An | 1 bis 3 ms | fehlt |
| Spiegelungen | `sg.ReflectionQuality` | 0 bis 4 | 1 bis 3 ms | da |
| Nachbearbeitung | `sg.PostProcessQuality` | 0 bis 4 | 0,5 bis 2 ms | da |
| Texturen, Filterung | `sg.TextureQuality`, `r.MaxAnisotropy`, `r.Streaming.PoolSize` | 0 bis 4, 1 bis 16 | vor allem Grafikspeicher | Gruppe da |
| Effekte | `sg.EffectsQuality` | 0 bis 4 | 0,3 bis 2 ms | da |
| Pflanzendichte | `sg.FoliageQuality` (`grass.DensityScale` 0 / 0,4 / 0,8 / 1) | 0 bis 4 | 1 bis 4 ms | da |
| Grasweite | `grass.CullDistanceScale` | 0,5 bis 2 | 1 bis 3 ms | fehlt |
| Geometriedetail | `r.Nanite.MaxPixelsPerEdge` | 2 / 1 / 0,75 | 0,5 bis 2 ms | fehlt |
| Oberflächen | `sg.ShadingQuality` | 0 bis 4 | klein | da |
| Gelände | `sg.LandscapeQuality` | 0 bis 4 | klein | fehlt |
| Wolken | `r.VolumetricCloud.ViewRaySampleMaxCount`, `r.VolumetricRenderTarget.Mode` | niedrig bis hoch | 1 bis 3 ms | fehlt |
| Wasserspiegelung | `r.Water.SingleLayer.Reflection` | | 0,5 bis 2 ms | fehlt |
| Dunst mit Licht | `r.VolumetricFog` | Aus, An | 0,5 bis 1,2 ms | da |
| Kontaktschatten | `r.ContactShadows` | Aus, An | 0,2 bis 0,5 ms | da |
| Umgebungsverdeckung | `r.AmbientOcclusionLevels` | | 0 | da; greift unter Lumen GI nur, wenn `r.Lumen.DiffuseIndirect.SSAO=1` (Vorgabe 0) und `r.Lumen.ScreenProbeGather.ShortRangeAO=0` gesetzt sind (berichtigt 29.12.2026, Quelltext 5.9.0: CompositionLighting.cpp:83-100, LumenDiffuseIndirect.cpp:161-165,312-313) |
| Bewegungsunschärfe | `r.MotionBlurQuality` | 0 / 3 / 4 | 0,3 bis 0,8 ms | da |
| Tiefenunschärfe | `r.DepthOfFieldQuality` | 0 (aus) / >0 (an) | 0 bis 2 ms | da; Diaphragm DOF kennt keine Stufen 0/2/4, sondern nur aus (`0`) und an (`>0`), Güte über `sg.PostProcessQuality`/`r.DOF.*` (berichtigt 29.12.2026, Quelltext 5.9.0: DiaphragmDOF.cpp:1501-1504) |
| Bloom | `r.BloomQuality` | 0 / 5 | 0,2 bis 0,5 ms | da |
| Linsenschein | `r.LensFlareQuality` | 0 / 2 | unter 0,3 ms | da |
| Lichtstrahlen | `r.LightShaftQuality` | 0 / 1 | 0 bis 0,5 ms | da, ohne „Light Shafts“ am Licht wirkungslos |
| Filmkorn | `r.FilmGrain` | | unter 0,1 ms | da, Stärke 0 = wirkungslos |
| Farbsaum | `r.SceneColorFringeQuality` | | unter 0,1 ms | da, Stärke 0 = wirkungslos |
| Vignette | Post-Process `VignetteIntensity` | 0 bis 0,4 | 0 | fehlt |
| Nachschärfen, Helligkeit, Blickfeld | `r.Tonemapper.Sharpen`, `DisplayGamma`, Kamera | Regler | Blickfeld groß kostet etwas | da |
| Baum-/Grasdetail | `foliage.LODDistanceScale` | 0,5 bis 2 | | da, bei reinem Nanite vermutlich wirkungslos |

Vorrang beachten: Werte aus `[SystemSettings]`/`[ConsoleVariables]` der ini schlagen die `sg.*`-Stufen. [B] `ConsoleManager.cpp:591-608`

### Das sollten wir jetzt ändern (Menü)

1. Wirkungslose Schalter im Spiel prüfen (Umgebungsschatten, Lichtstrahlen, Filmkorn, Farbsaum, Baum-/Grasdetail): anschließen oder entfernen.
2. „Baum-/Grasdetail“ auf `grass.CullDistanceScale` und `r.Nanite.MaxPixelsPerEdge` legen.
3. Ergänzen: Vignette, Reflex, HDR, Auflösung.

---

## 8. Tiefenunschärfe beim Spielen, Fahren und im Fotomodus (28.12.2026)

Kennzeichen: **[Q]** Engine-Quelltext 5.9.0 gelesen · **[W]** Netzquelle gelesen · **[WS]** nur Suchauszug · **[A]** abgeleitet, nicht gemessen. Fehler dazu: `bugs/gaming/unreal-engine.md`, Abschnitt 35.

### Was andere Spiele tun

- Stark in Zwischenszenen, Menüs und Fotomodus, beim Spielen schwach oder gar nicht. [A aus den Einzelbelegen]
- Weiche Cockpits gab es (Need for Speed Shift, „Helmet Depth of Field“ in Project CARS und Automobilista 2); umstritten und abschaltbar oder per Mod entfernt. [WS <https://gamespot.com/articles/need-for-speed-shift-hands-on/1100-6208604/>, <https://forum.reizastudios.com/posts/102774>]
- GTA VI: kein Schalter, beim Fahren schwächer als zu Fuß. [W <https://tposegaming.com/?p=26787>] Eine Stärke in Bildpunkten fürs Fahren hat kein Spiel veröffentlicht (keine Fundstelle).
- Schärfentiefe des Auges: 0,86 / 0,59 / 0,55 Dioptrien bei 2 / 4 / 6 mm Pupille. [W <https://doi.org/10.1097/00006324-199707000-00019>] Linsenreaktion nach rund 0,3 s. [WS <https://pmc.ncbi.nlm.nih.gov/articles/PMC2367152/>]
- Xbox-Richtlinie 117 nennt Bewegungsunschärfe und Wackeln, Tiefenunschärfe nicht. [W <https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/117>] Trotzdem ein eigener Schalter mit echtem „Aus“. [A]

### Regeln für die Gestaltung [A]

1. Ohne Blickerfassung rät das Spiel, wohin man schaut: Straße, Instrumente, Navigation und Spiegel bleiben scharf. Cockpitrand weich nur als Wahl.
2. Vorgabe ohne spürbare Fern-Unschärfe oder sehr sanft; die Ferne gestaltet zuerst der Dunst. Wer sie weich mag, bekommt Schalter, Stärke und Anfang getrennt.
3. Zu Fuß und Fahren getrennt einstellen, beim Ein- und Aussteigen weich überblenden.
4. Stärke relativ zur Bildbreite festlegen, in Dioptrien rechnen und in mehreren Auflösungen prüfen.
5. Fokuswechsel 0,2 bis 0,35 s, erst nach 0,15 bis 0,2 s stabilem Ziel; Halme, Zweige, Scheibe und Wischer übergehen.
6. Fotomodus: Fokus per Klick, Blende in f-Zahlen, Brennweite, Lamellenzahl, „Unschärfe aus“, Zurücksetzen.
7. Nach jedem Grafik-Update Vergleichsbilder der Unschärfe prüfen.

### Rechnen in Dioptrien

- Unschärfe: `P = B · |1/d − 1/s|` (P Durchmesser in Ausgabepixeln, d Fokus und s Gegenstand in m, B Pixel je Dioptrie). [A aus `DiaphragmDOFUtils.cpp:157-176`, Q]
- Normale Kamera: Sensorbreite `W[mm] = B · N · 4 · tan²(FOV/2) · 1000 / Bildbreite`; dort ist die Sensorbreite nur ein Unschärferegler, der Bildwinkel kommt aus dem FOV. [Q `DiaphragmDOFUtils.cpp:104-139`; Umstellung A] Bei der CineCamera hängt der Bildwinkel daran.
- Hyperfokale `H = B / c` (c = geduldeter Durchmesser): Fokus auf H hält H/2 bis unendlich scharf. Zieländerungen unter `c/B` Dioptrien nicht mitmachen, sonst „atmet“ das Bild.
- Glätten in Dioptrien statt in Zentimetern: `D += (Ziel − D) · (1 − exp(−dt/τ))`. Die CineCamera glättet in cm [Q `CineCameraComponent.cpp:745-752`]; dort Glättung aus und selbst rechnen.
- Fokusabstand ist die Tiefe entlang der Blickachse, nicht die Luftlinie. [Q `DOFCommon.ush:210-215`] Messen: Median aus fünf Strahlen in Dioptrien, eigenes Fahrzeug auslassen. [A]
- „Bis X m alles scharf, dahinter weich“ mit einer Linse: Fokus auf X, `r.DOF.Kernel.MaxForegroundRadius 0`. [A]
- Nahes und Fernes weich, Mitte scharf: Linse für nah auf die Hyperfokale, Ferne über `DepthOfFieldDepthBlurRadius/Amount`. Die Engine nimmt das größere von beiden, beide Seiten sind damit unabhängig. [Q `DOFCommon.ush:221-224`; Anwendung A]

### Engine-Einstellungen

- `r.DepthOfFieldQuality` kennt für Diaphragm DOF nur 0 = aus und größer 0 = an. [Q `DiaphragmDOF.cpp:1504`] Güte über `sg.PostProcessQuality` oder die `r.DOF.*`-Werte; eine Menüwahl 0/2/4 ist nur ein Schalter.
- **Dezente Unschärfe braucht `r.DOF.Recombine.Quality` mindestens 1.** Die Stufen Mittel und Hoch setzen 0. [Q `BaseScalability.ini:651,688`] Bei 4K mit DLSS Performance fehlt dann alles unter rund 8 Pixel Durchmesser. [A aus `DiaphragmDOF.cpp:1571-1592,1705`]
- Tiefenunschärfe läuft vor DLSS in Renderauflösung. [Q `PostProcessing.cpp:999,1193`]
- Startwerte 4K/DLSS Performance [A]: Ringe 3 (sparsam) bis 4, Gather in halber Auflösung, `PostfilterMethod 1`, `Recombine.Quality 1` (hoch 2), Deckel vorn 0,006, hinten 0,012 bis 0,025; `TAA.CoCBilateralFilterStrength 1` nur bei Säumen. Fotomodus: Ringe 5, Divisor 1, Lamellenschalter an.
- Kreis statt Lamellen (MinFstop ≥ Blende) ist am billigsten; gerade Lamellenzahl nimmt den schnelleren symmetrischen Shader. [Q `DiaphragmDOF.cpp:1691`]
- Unsichtbare Tiefenunschärfe wirklich abschalten: Fokusabstand 0 **und** Depth-Blur-Radius 0, sonst gelten die Pässe als eingeschaltet. [Q `DiaphragmDOF.cpp:1512`]
- Glas, Tropfen, HUD: Scheibe als eigene Komponente, „After DOF“, ohne „Output Depth and Velocity“; bei wechselndem Fokus `r.Translucency.AutoBeforeDOF -1`. [Q `SceneRendering.cpp:3037`, `BasePassRendering.cpp:2063-2092`; Anwendung A]
- Cockpitteile nicht als First-Person-Netze verkleinern: Die Tiefenunschärfe sieht die verkleinerte Tiefe. [A]
- Szenenaufnahmen (Rückspiegel): `DepthOfField` im Capture abschalten, sonst wirkt sie doppelt. [A]
- Kosten in 4K mit DLSS: keine belastbare Messung gefunden; selbst messen mit `stat gpu` („DepthOfField“).

---

## BEST-PRACTICES-KANDIDATEN

- Ferne Landschaft: Luft allein reicht bis 4 km nicht (bei Sicht 60 km noch 77 % Durchlass); Staffelung, Höhenstreuung der Bäume, Bestandsflecken und Makrovariation am Boden tragen das Bild.
- Gerechnetes Rauschen in Materialien immer nach Pixelgröße ausblenden (Mittelwert einsetzen), besonders vor harten Gewichtungen.
- „Preserve Area“ nur für Laub, nie für Bauwerke.
- Höhennebel je km = `FogDensity × 69,3`; die Atmosphäre (Rayleigh, Mie) zur Sichtweite dazurechnen, `43,2 / Sicht` allein vernachlässigt sie.
- Gemessene Teilchenstreuung Nordwald: 0,018 je km, Absorption 0,0021.
- Lumen-Szene endet nach 200 m; Fernwald bekommt Verdeckung dann nur aus Screen Traces. Entweder Sichtweite erhöhen, Far Field (HLOD1) oder Verdeckung ins Material.
- NVIDIA Reflex ist als Epic-Plugin in der Engine, ohne Download.

## BUG-KANDIDATEN

- UE 5.9: `DirectionalInscatteringColor` des Höhennebels ist nach Upgrade von 5.7/5.8 rund 4π (12,6-mal) heller, wenn die Atmosphäre den Nebel beleuchtet; Abhilfe Wert ×0,0796. Forum 02. und 03.12.2026, ohne Antwort von Epic: <https://forums.unrealengine.com/t/exponential-height-fog-inscattering-color-10x-brighter-in-5-9/2876234>. Im Quelltext steht `UniformPhaseFunction` in `HeightFogCommon.ush` nur am Atmosphärenanteil [B]. Im Projekt steht der Wert auf Schwarz, also nicht betroffen.
- Projekt: ungefiltertes `fz`-Rauschen in `07_boden.py` krisselt in der Ferne (abgeleitet, nicht gemessen).
- Projekt: Hausnetze mit Preserve Area (`51_haeuser_import.py:157`).
- Projekt: Menüschalter ohne Wirkung möglich (`SeeMenue.cpp`, abgeleitet).
- DLSS-Plugin: Forenmeldungen siehe Abschnitt 6.

## Offen

Sommer-Median der Sichtweite in Westschweden; Fernbaumtechnik von Horizon Forbidden West und Kingdom Come 2; Sheen/Fuzz-Verfahren der Vorbilder; alle Leistungswerte außer der Renderauflösung ungemessen.
