# Naturwelt: Tageszeit, Licht, Himmel, Wolken, Nebel und Regen

**Stand:** 25.12.2026 15:35 · **Gültig für:** Lichtwerte und Wetterzustände für jede Engine (Beispielort Südschweden, 59° N, Ende Juni; Rechenweg gilt für jeden Ort und Tag), Technikteil für Unreal Engine 5.9.0.
**Herkunft:** Engine-Quelltext, Webquellen, eigene Rechnung. Python-Dateien sind syntaktisch geprüft, HLSL-Blöcke mit `fxc` übersetzt, Astronomie und Tabelle getestet. Im Editor wurde nichts gemessen.

**Kennzeichen:** [B] belegt, Quelle oder Quelltext gelesen · [S] nur Suchauszug · [A] abgeleitet, gerechnet oder Startwert, im Bild prüfen.

## Kurzcheck

- **Sonne immer 120.000 Lux** außerhalb der Luft, ohne Farbtemperatur. Atmosphäre dämpft und färbt selbst, der Horizont schaltet die Sonne ab. Nie auf 0 Lux setzen, sonst wird die Dämmerung schwarz.
- **Wetter dimmt nie die Sonne**, das tun Wolkenschatten, Himmelslicht und Nebel. Himmelslicht 1,0 mit Echtzeit-Aufnahme.
- **Prüfziel:** `EV100 = log2(E / π)`. Mittag 94.000 lx = EV 15, Sonnenhöhe 4° 3.500 lx = EV 10, Untergang 450 lx = EV 7, Mittsommernacht 0,5 lx = EV −2,6.
- **Bei Wolken am Mittag:** bedeckt 10.000 bis 20.000 lx, Regen 5.000 bis 12.000, Gewitter 1.000 bis 5.000.
- **Belichtung wie das Auge:** Min/Max EV −3 bis 16, hell 3, dunkel 1 Blende je s, Ausgleichskurve bis −2,2 in der Nacht, lokale Belichtung 0,70/0,65.
- **`r.EyeAdaptation.CachedLightingPreExposure 8`**: sicher ist `[Wert − 12, Wert + 8]`.
- **Höhennebel aus der Sichtweite:** `FogDensity = 43,2 / Sichtweite[m]`. 35 km = 0,0012, 2,5 km = 0,017. Bodennebel: Höhenabfall 1,0 bis 1,5.
- **Regenfall:** `v = 9,65 − 10,3·e^(−0,6·D)` m/s. Neigung `atan(0,82·U / v)`: 2-mm-Tropfen bei 6 m/s 37°.
- **Wolkenzug:** Cumulus 1,5- bis 2-mal Bodenwind, Cirrus 20 bis 40 m/s, wirkt fast stehend.
- **Übergänge versetzt:** erst Wind, dann Wolken, dann Nebel, zuletzt Regen; beim Aufklaren umgekehrt. 10 bis 20 Spielminuten je Wechsel.
- **Eine Zustandstabelle und eine Parametersammlung** für alles Wetterabhängige, von Material bis Ton.
- **Regen sichtbar machen (28.12.2026 20:47):** Tropfen sind etwa himmelshell (165°-Linse): vor Wald deutlich, vor Himmel fast unsichtbar. Farbe aus dem Himmelslicht, nie festes Weiß. Strich 10 bis 30 cm.
- **Mengen:** 10 mm/h = 20 Tropfen über 2 mm je m³ (Kasten 12×12×8 m: 23.000), rund 1.300 Aufschläge über 1 mm je m² und s.
- **Regenpartikel nach DLSS:** `Translucency Pass = After Motion Blur`; dort kein Tiefentest, Verdeckung im Material rechnen.
- **Gewitterlicht:** dickste Wolken mittags unter 200 lx; Belichtungsausgleich −1 bis −1,5 EV, sonst wirkt es wie bedeckt.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-wind-und-bewegung.md`, `naturwelt-see-wasser-und-wellen.md`, `naturwelt-geraeusche.md`. Wettersystem mit Klimadaten, Fronten, Gewitterverläufen und Böen: `naturwelt-wettersystem.md`.

## 1. Licht

### 1.1 Wie die Engine rechnet

- **[B]** Belichtungswert: `EV100 = log2(mittlere Leuchtdichte / 0,18)` bei erweitertem Luminanzbereich (`Engine/Source/Runtime/Renderer/Private/PostProcess/PostProcessEyeAdaptation.cpp:486-488`, `:661-664`; Projekt: `r.DefaultFeature.AutoExposure.ExtendDefaultLuminanceRange=true`).
- **[A]** Für eine Szene mit 18 % Rückstrahlung folgt: `EV100 = log2(E / π)` mit E in Lux. Mittag ≈ 15, Sonnenuntergang ≈ 8, Mittsommernacht ≈ -2,6.
- **[B]** Ist das Directional Light Atmosphärensonne, gilt als Licht auf dem Boden `Beleuchtungsstärke außerhalb × Transmission zur Sonne` (`Engine/Source/Runtime/Engine/Internal/Components/DirectionalLightSceneProxy.h:203-216`). Die Farbe der tiefen Sonne kommt also von selbst; **Farbtemperatur am Licht aus lassen**, sonst doppelt.
- **[B]** Die Transmission wird in 500 m Höhe entlang eines Strahls integriert (`Engine/Source/Runtime/Engine/Public/Rendering/SkyAtmosphereCommonData.cpp:183-270`), Vorgaben der Luft: `SkyAtmosphereComponent.cpp:99-145`.

### 1.2 Zielwerte, wolkenlos (59° N, 24. Juni)

| Lage (24.06.) | Sonnenhöhe | Direkt, senkrecht zur Sonne [A] | Gesamt waagerecht [B Tabelle] | EV100 [A] | Farbtemperatur Sonne [A] | Belichtungsausgleich [A] |
|---|---|---|---|---|---|---|
| Mittag | 54,5° | 99.000 lx | 94.000 lx | 14,9 | 5500 K | 0 |
| 19 Uhr Sommerzeit | 21,9° | 79.000 lx | 30.000 lx | 13,2 | 4600 K | 0 |
| tiefe Abendsonne | 4,0° | 25.000 lx | 3.550 lx | 10,2 | 2500 K | -0,2 |
| Untergang | -0,8° | unter 1.000 lx | 450 lx | 7,2 | unter 2000 K | -0,6 |
| bürgerliche Dämmerung | -6° | 0 | 3,4 lx | 0,1 | Himmel über 10.000 K | -2,2 |
| tiefste Stelle der Mittsommernacht | -7,7° | 0 | 0,5 lx | -2,6 | Himmel über 10.000 K | -2,2 |

- Gesamtwerte: Paul Schlyter, https://stjarnhimlen.se/comp/radfaq.html (klarer Himmel, waagerechte Fläche; Vollmond im Zenit 0,267 lx).
- Direktwerte: mit der Transmissionsformel und den Vorgabewerten der Engine nachgerechnet, 120.000 lx außerhalb. Die Kurven passen bei Mittag und 4° gut zur Tabelle, um 22° liegt die Engine eher etwas hell.
- Farbtemperaturen am Himmel: bedeckt 6500 K, klarer blauer Himmel 15.000 bis 27.000 K (https://en.wikipedia.org/wiki/Color_temperature).
- **[A]** 120.000 lx: Solarkonstante 1361 W/m², Ende Juni fast im sonnenfernsten Punkt (etwa 1317 W/m²). Celestial Vault nimmt denselben Wert (`CelestialVaultDaySequenceActor.h:330`).

Lichtstärke bei klarem Himmel nach Sonnenhöhe als Stützpunkte für jeden Ort: Tabelle `_LUX` in Baustein 7.1 (−18° 0,0006 lx, −6° 3,4 lx, 0° 759 lx, 10° 11.100 lx, 30° 46.300 lx, 60° 103.000 lx).

### 1.3 Zielwerte mit Wolken (Mittag)

Wechselnd bewölkt: 40.000 bis 95.000 lx in den Lücken, 15.000 bis 25.000 lx unter einer Wolke (EV 13 bis 14,9). Bedeckt: 10.000 bis 20.000 lx (EV 11,7 bis 12,7). Regen: 5.000 bis 12.000 lx (EV 10,7 bis 12). Gewitter: 1.000 bis 5.000 lx (EV 8,3 bis 10,7). Alles **[A]** als Prüfziel. Die Sonne wird dafür **nicht** gedimmt: Wolkenschattenkarte und Himmelslicht (Echtzeit-Aufnahme samt Wolken) machen das. Weicht das Bild ab, zuerst `Extinktion` und die Mehrfachstreuung des Wolkenmaterials anpassen.

### 1.4 Automatische Belichtung wie beim Auge

| Einstellung | Wert | Warum |
|---|---|---|
| Methode | Histogram | Vorgabe 10 bis 90 % bleibt |
| Min / Max EV100 | -3 / 16 | deckt Nacht bis Mittag |
| Tempo hell / dunkel | 3 / 1 Blenden je s | Engine-Vorgabe (`Scene.cpp:522-523`), Dunkelanpassung langsamer |
| Ausgleichskurve | `C_Belichtung_Auge` | Eingang ist genau `log2(L/0,18)` (**[B]** `PostProcessEyeAdaptation.cpp:486-488`) |
| Lokale Belichtung Lichter / Schatten | 0,70 / 0,65 | Waldinneres und offener See gleichzeitig lesbar |
| `film_slope`, `film_toe`, `film_shoulder`, Sättigung | Vorgabe | ein Abgleich an ein Video gilt nur für eine Lichtlage |
| Himmelslicht | 1,0, `cloud_ambient_occlusion` an | physikalisch |

**[A]** Kurve: Schlüsselwert `a(Y) = 1,03 - 2 / (2 + log10(Y + 1))` nach Krawczyk, Myszkowski, Seidel 2005, bezogen auf 3000 cd/m², begrenzt auf -2,2 bis 0. Die Formel stammt aus dem Gedächtnis; die Originalseite (https://resources.mpi-inf.mpg.de/hdr/peffects/) ließ sich nicht abrufen. `-2,2` ist der Regler „Nachthelligkeit“.

### 1.5 Lumen und CachedLightingPreExposure

- **[B]** Vorgabe ist 4 (`PostProcessEyeAdaptation.cpp:203-210`). Die Warnung „Cached lighting … is going to be clipped“ erscheint, wenn die aktuelle Belichtung außerhalb `[Wert - 12, Wert + 8]` liegt (`:248-290`).
- **[A]** Bedarf bei Tag und Nacht etwa -3 bis 16, also **8**. In `DefaultEngine.ini` setzen. Ein Wechsel zur Laufzeit lässt die Lumen-Szene neu aufbauen (`LumenScene.cpp:1586-1594`), also nicht je Wetter umschalten.
- **[A]** Bei 30-Minuten-Tagen wandert die Sonne 0,2° je Sekunde. Jede Drehung macht die Virtual Shadow Maps ungültig. Im Spiel die Sonne in Schritten von etwa 0,25° drehen statt jedes Bild und die Kosten messen.

### 1.6 Sonnen- und Mondstand

- Sonnenzeit = Uhrzeit − Zeitzone + Länge/15 + Zeitgleichung. Fertiger Code mit Sommerzeitregel in Baustein 7.1 (Sonne auf etwa eine Minute, Mond auf 0,3° genau).
- Drehung eines Directional Light bei Welt X Ost, Y Süd: `pitch = −Höhe`, `yaw = Azimut + 90`.
- Mondlicht: 0,267 lx bei Vollmond im Zenit, mal beleuchteter Anteil im Quadrat, mal Sinus der Höhe. Halbmond ist viel dunkler als halb.
- Der Sommervollmond steht im Norden kaum über dem Horizont (59° N, Ende Juni höchstens 2 bis 3°). Mond und Sterne also immer aus dem Datum rechnen.
- Nördliche Mittsommernacht: Die Sonne sinkt nur auf rund −8°, es wird nie ganz dunkel. Sichtbare Sterne bis etwa Größe `(−Sonnenhöhe − 4) × 0,9`.

## 2. Wolken

### 2.1 Bilder in Einstellungen übersetzen

- Typischer nordischer Sommerabend: flache, breite Stratocumulus-Bank, graublau mit rosa Unterseiten, darunter ein schmaler pfirsichfarbener Streifen, darüber klares Hellblau, hinter dem Wald ein dünner Glutschlitz.
- Lage aus dem Bild rechnen: Bank zwischen 2,6° und 16° über dem Horizont bei 1,5 km Unterkante heißt 5 bis 33 km Entfernung. Darum Lage-Parameter für Richtung, Nah- und Ferngrenze.
- Bildfarben zum Vergleich: Himmel oben `#A2C2D3`, Horizont warm `#DBC5AF`, Wolken-Unterseite `#567294`, Sonnenglut `#F4C77D`.
- **Rosa Unterseite** entsteht mit `use_per_sample_atmospheric_light_transmittance = True`: Jede Wolkenprobe bekommt das durch die Luft gerötete Licht. Eine 1,5 km hohe Wolke wird bis etwa −1,4° Sonnenhöhe von der Sonne getroffen. Keine eingefärbte Albedo.

### 2.2 Volumenwolken in 5.9

- **[B]** Vorgaben der Komponente: Unterkante 5 km, Höhe 10 km, Material `m_SimpleVolumetricCloud_Inst`, `ShadowTracingDistance` 15 km (`VolumetricCloudComponent.cpp:39-74`).
- **[B]** Die Extinktion des Materials gilt je **Meter** (`VolumetricCloud.usf:714`, `:1002`). Ausgang „Extinction“ = `SubsurfaceColor`, „Albedo“ = `BaseColor` (`Material.cpp:4061-4069`).
- **[B]** `CloudSampleAttribute` liefert `Altitude` (cm), `AltitudeInLayer`, `NormAltitudeInLayer` (`MaterialExpressions.cpp:22137-22168`).
- **Schichten:** Es gibt nur eine Wolkenkomponente. **[A]** Eine dünne Schicht je Wetterzustand (Unterkante und Dicke zur Laufzeit geändert) ist billiger als eine hohe Schicht für alles. Zirrus ist weggelassen: Er würde die Schicht auf das Fünffache strecken.
- **Material:** **[A]** Form aus den Volumentexturen der Engine (`/Engine/EngineSky/VolumetricClouds/T_VolumeNoiseShape128` und `…Erosion32`, **[B]** beides VolumeTexture mit TC_Masks), Wetterkarte mit ganzzahligem Hash, „Conservative Density“ überspringt leere Proben.
- **Schatten auf Landschaft:** `cast_cloud_shadows`, `cloud_shadow_extent` 30 km, `cast_shadows_on_clouds` (Sonne). **[B]** Eigenschaften: `DirectionalLightComponent.h:189-242`.
- **Zugrichtung:** **[A]** aus derselben Windrichtung wie Wasser und Bäume, in Wolkenhöhe um 0,35 rad gedreht und `2,5 × Bodenwind + 2 m/s` schnell.
- **Qualität und Kosten:** **[B]** `r.VolumetricRenderTarget.Mode 0` = Viertelauflösung mit Rekonstruktion (`VolumetricRenderTarget.cpp:33-36`); Obergrenzen `r.VolumetricCloud.ViewRaySampleMaxCount` 768, `…Shadow.ViewRaySampleMaxCount` 80, `…ShadowMap.MaxResolution` 2048 (`VolumetricCloudRendering.cpp:69,116,207`). Stellschraube zuerst `view_sample_count_scale` (Start 1,5).
- Doku: https://dev.epicgames.com/documentation/unreal-engine/volumetric-cloud-material-in-unreal-engine und https://dev.epicgames.com/documentation/unreal-engine/volumetric-cloud-component-properties-in-unreal-engine

### 2.3 Zugtempo und Lebensdauer nach Wolkenart

[B/S] Wolken ziehen näherungsweise mit dem Wind in ihrer Höhe ([WMO Cloud Atlas](https://cloudatlas.wmo.int/en/direction-and-speed-of-movement.html)). Zahlen je Art sind nicht belegt.

| Wolke [A] | Höhe | Zugtempo Schönwetter | stürmisch | Verformung |
|---|---|---|---|---|
| Cumulus (Haufen) | 1 bis 2 km | 5 bis 10 m/s (1,5 bis 2 × U) | 15 bis 25 | Quellköpfe 1 bis 5 min, Einzelwolke 10 bis 30 min |
| Stratus, Stratocumulus, Regenfetzen | 0,3 bis 2 km | 3 bis 10 | 15 bis 30 | 10 bis 60 min, Fetzen 1 bis 5 min |
| Altocumulus, Altostratus | 2 bis 6 km | 10 bis 20 | 20 bis 35 | 20 min bis Stunden |
| Cirrus | 7 bis 11 km | 20 bis 40 | bis 60 | Stunden; wirkt fast stehend |
| Cumulonimbus (Gewitter) | 1 bis 10 km | 5 bis 15 | bis 25 | sichtbares Quellen in Minuten |

[S] Die Lebenszeit eines Cumulus-Thermikpakets liegt bei etwa 5 min ([Romps 2018](https://www.romps.berkeley.edu/papers/pubdata/2018/bams/18bams.pdf)).

## 3. Wetterzustände

Zehn Zustände als eine Tabelle (Quelltext in Baustein 7.2). Alle Zahlen sind Startwerte [A].

**Licht und Belichtung (Ziel zum Nachmessen, Mittag Ende Juni)**

| Größe | klar | heiter | wechselnd | abendstimmung | bedeckt | niesel | schauer | gewitter | nach_regen | morgennebel |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Lichtanteil gegen klar | 1,00 | 0,85 | 0,60 | 0,70 | 0,18 | 0,10 | 0,12 | 0,04 | 0,75 | 0,55 |
| Lux waagerecht | 94.000 | 79.900 | 56.400 | 65.800 | 16.900 | 9.400 | 11.300 | 3.800 | 70.500 | 51.700 |
| EV100 (Unreal) | 14,9 | 14,6 | 14,1 | 14,4 | 12,4 | 11,5 | 11,8 | 10,2 | 14,5 | 14,0 |
| Sonne (Lux, außerhalb der Luft) | 120.000 | 120.000 | 120.000 | 120.000 | 120.000 | 120.000 | 120.000 | 120.000 | 120.000 | 120.000 |

**Wolken**

| Größe | klar | heiter | wechselnd | abendstimmung | bedeckt | niesel | schauer | gewitter | nach_regen | morgennebel |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Deckung | 0,05 | 0,30 | 0,55 | 0,40 | 0,97 | 1,00 | 0,85 | 0,95 | 0,35 | 0,15 |
| Schichtbank | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 |
| Türme | 0,20 | 0,70 | 0,50 | 0,05 | 0,10 | 0,00 | 0,90 | 1,00 | 0,60 | 0,20 |
| Unterkante km | 1,80 | 1,40 | 1,30 | 1,50 | 0,90 | 0,35 | 0,90 | 0,90 | 1,30 | 1,60 |
| Dicke km | 0,50 | 1,00 | 1,10 | 0,45 | 0,70 | 0,90 | 2,50 | 6,00 | 0,90 | 0,50 |
| Extinktion 1/m | 0,030 | 0,045 | 0,050 | 0,040 | 0,055 | 0,045 | 0,080 | 0,100 | 0,045 | 0,030 |

**Nebel**

| Größe | klar | heiter | wechselnd | abendstimmung | bedeckt | niesel | schauer | gewitter | nach_regen | morgennebel |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Sichtweite km | 35,0 | 30,0 | 25,0 | 30,0 | 15,0 | 3,5 | 5,0 | 2,5 | 2,5 | 1,5 |
| FogDensity | 0,0012 | 0,0014 | 0,0017 | 0,0014 | 0,0029 | 0,0123 | 0,0086 | 0,0173 | 0,0173 | 0,0288 |
| Höhenabfall | 0,10 | 0,10 | 0,10 | 0,10 | 0,12 | 0,15 | 0,12 | 0,12 | 1,00 | 1,50 |
| Volumetrisch: Streurichtung g | 0,20 | 0,20 | 0,20 | 0,30 | 0,20 | 0,30 | 0,30 | 0,30 | 0,75 | 0,65 |
| Volumetrisch: Reichweite m | 60 | 60 | 60 | 60 | 60 | 60 | 60 | 60 | 150 | 150 |
| Seenebel (Local Fog) | 0,0 | 0,0 | 0,0 | 0,0 | 0,0 | 0,1 | 0,0 | 0,0 | 0,7 | 1,0 |

**Regen und Nässe**

| Größe | klar | heiter | wechselnd | abendstimmung | bedeckt | niesel | schauer | gewitter | nach_regen | morgennebel |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Regen mm/h | 0,0 | 0,0 | 0,0 | 0,0 | 0,0 | 0,5 | 8,0 | 25,0 | 0,0 | 0,0 |
| Tropfen mm | - | - | - | - | - | 0,35 | 2,00 | 2,80 | - | - |
| Materialmenge 0..1 | 0,00 | 0,00 | 0,00 | 0,00 | 0,00 | 0,26 | 0,69 | 1,00 | 0,00 | 0,00 |
| Fall m/s | - | - | - | - | - | 1,3 | 6,5 | 7,7 | - | - |
| Streifen cm | - | - | - | - | - | 2 | 11 | 13 | - | - |
| Nässe / Pfützen (Vorschau) | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 1 / 0,05 | 1 / 0,80 | 1 / 1,00 | 0,7 / 0,5 | 0 / 0 |

**Wind, Wellen, Blitz**

| Größe | klar | heiter | wechselnd | abendstimmung | bedeckt | niesel | schauer | gewitter | nach_regen | morgennebel |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Wind m/s (auch Wasser Wind_ms) | 2,0 | 3,0 | 4,0 | 2,2 | 3,5 | 2,5 | 6,0 | 8,0 | 0,8 | 0,4 |
| Böen m/s | 4 | 6 | 8 | 4 | 6 | 4 | 11 | 17 | 2 | 1 |
| Wolkenzug m/s | 7 | 10 | 12 | 8 | 11 | 8 | 17 | 22 | 4 | 3 |
| Wellenneigung mss | 0,013 | 0,018 | 0,023 | 0,014 | 0,021 | 0,016 | 0,034 | 0,044 | 0,007 | 0,005 |
| Blitze je Spielminute | 0,0 | 0,0 | 0,0 | 0,0 | 0,0 | 0,0 | 0,0 | 2,5 | 0,0 | 0,0 |

**Ton (Lautstärke 0..1)**

| Größe | klar | heiter | wechselnd | abendstimmung | bedeckt | niesel | schauer | gewitter | nach_regen | morgennebel |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| ton_wind | 0,25 | 0,35 | 0,45 | 0,20 | 0,40 | 0,30 | 0,70 | 0,90 | 0,10 | 0,05 |
| ton_wellen | 0,25 | 0,35 | 0,45 | 0,25 | 0,40 | 0,30 | 0,70 | 0,90 | 0,10 | 0,05 |
| ton_regen | 0,00 | 0,00 | 0,00 | 0,00 | 0,00 | 0,25 | 0,75 | 1,00 | 0,00 | 0,00 |
| ton_voegel | 1,00 | 0,90 | 0,80 | 0,70 | 0,60 | 0,30 | 0,10 | 0,00 | 1,00 | 0,90 |
| ton_muecken | 0,40 | 0,30 | 0,20 | 0,60 | 0,20 | 0,10 | 0,00 | 0,00 | 0,80 | 0,50 |

Zusammenhänge:

- **[B]** Höhennebel: `Dichte / 1000` je cm, Transmission zur Basis 2 (`SceneCore.cpp:405-408`, `HeightFogCommon.ush`). **[A]** Daraus `FogDensity = 43,2 / Sichtweite in m` (meteorologische Sicht, 5 % Kontrast). Der Wert 0,006 entspricht nur 7 km.
- Höhenabfall 1,0 halbiert die Dichte alle 10 m, 1,5 alle 7 m: Der Nebel liegt auf dem See, die Kronen bleiben frei.
- **[B]** Höhen- und volumetrischer Nebel werden nach dem Wasser zusammengesetzt (`DeferredShadingRenderer.cpp`, `bComposeWithWater`), wirken also auf den See.
- **Bodennebel mit Sonnenstrahlen:** volumetrischer Nebel mit g = 0,75 und 150 m Reichweite; die Strahlen entstehen durch die Schatten der Stämme. Tiefe Sonne nötig, also nach Abendschauern oder morgens.
- **Seenebel:** zehn Local Fog Volumes. **[B]** Grundradius 500 cm (`LocalFogVolumeComponent.h:75-78`), Höhenabfall intern × 0,01 (`LocalFogVolumeRendering.cpp:436-437`).
- **Wellen:** mittlere quadratische Neigung `mss = 0,003 + 0,00512 · Wind_ms` (Cox und Munk), echte Höhen in `naturwelt-see-wasser-und-wellen.md`.

**Weiche Übergänge** (`mische`): Verschlechterung in der Reihenfolge Wind (5 bis 55 %), Wolken (0 bis 70 %), Nebel (40 bis 100 %), Regen (55 bis 100 %). Aufklaren umgekehrt: Regen hört zuerst auf. Sichtweite, Extinktion und Licht werden logarithmisch gemischt. Im Spiel 10 bis 20 Spielminuten je Wechsel.

**Nässe über die Zeit** (`naesse_schritt`): nach etwa 1 mm Regen alles nass; Pfützen erst ab mehr als 1,5 mm/h; Kronen tropfen noch rund 25 Spielminuten nach; Trocknen schneller bei Sonne und Wind (nach einem kräftigen Schauer sind nach 3 h noch gut 40 % Nässe da).

**Wetterablauf** (`plan`): Blöcke von 2 h, Übergänge per ganzzahligem Hash (gleiche Saat, gleicher Ablauf), Morgennebel 04 bis 06 Uhr nach ruhigen Zuständen, Abendstimmung um 20 Uhr, Gewitter nur 12 bis 19 Uhr. Die Häufigkeiten sind Annahmen, keine Klimastatistik.

**Gewitter:** `blitze()` liefert je Spielminute Zeitpunkt, Entfernung, Richtung und Donnerverzug (`Entfernung / 343 m/s`). Die Blitzdarstellung selbst (2 bis 4 Lichtstöße zu 60 ms) braucht Laufzeitlogik und ist noch offen.

Für echte Sturmlagen die Windspalte erweitern: Die Tabelle endet bei 8 m/s Mittel und 17 m/s Böen (Sommergewitter), die Windtabellen reichen bis 22 m/s.

## 4. Regen und Nässe

### 4.1 Fallgeschwindigkeit und Neigung

**Regen:** Fallgeschwindigkeit `v = 9,65 − 10,3·e^(−0,6·D)` m/s, D in mm (Atlas 1973, Anpassung an Gunn & Kinzer, [disdrodb](https://disdrodb.readthedocs.io/en/v1.0.0/_modules/disdrodb/fall_velocity/rain.html) [S]); in Turbulenz bis 30 % langsamer. Fallwinkel gegen die Senkrechte in Kopfhöhe `atan(0,82·U / v)` [A]:

| Tropfen (v) | 1 | 3 | 6 | 9 | 13 | 17 | 22 m/s |
|---|---|---|---|---|---|---|---|
| Niesel 0,5 mm (2,0 m/s) | 22° | 51° | 68° | 75° | 79° | 82° | 84° |
| leicht 1 mm (4,0) | 12° | 32° | 51° | 62° | 69° | 74° | 78° |
| mäßig 2 mm (6,6) | 7° | 21° | 37° | 48° | 58° | 65° | 70° |
| Schauer 4 mm (8,7) | 5° | 16° | 29° | 40° | 51° | 58° | 64° |

Unter Kronen ist der Wind kleiner, der Regen fällt steiler. Mit Böen schwankt der Winkel um ± 10° [A].

### 4.2 Regenvorhang

- **[B]** Niagara ist per Werkzeug steuerbar: Das Plugin `NiagaraToolsets` (experimentell, in `AllToolsets` enthalten, im Projekt aktiv) bietet `CreateNiagaraSystem`, `AddEmitter`, `AddModule`, `SetStackInputData` (`Engine/Plugins/Experimental/Toolsets/NiagaraToolsets/Source/NiagaraToolsets/Private/NiagaraToolset_System.h`). Mit reinem `unreal`-Python allein lassen sich keine Module bauen.
- **[A] Gewählt: ein Netz mit 30.000 kleinen Quadraten**, die das Material per World Position Offset fallen lässt. Kein Niagara nötig, voll per Python, deterministisch, fragt die Kronenkarte direkt ab. Niagara lohnt später für Spritzer auf Zelt, Boot und Figur.
- Fallgeschwindigkeit `v = 9,65 - 10,3 · e^(-0,6 D)` (D in mm, Atlas 1973, https://par.nsf.gov/servlets/purl/10413442). Tropfengrößen nach Marshall-Palmer (https://en.wikipedia.org/wiki/Raindrop_size_distribution).
- **[A]** Helligkeit aus dem Himmelslicht (`SkyLightEnvMapSample`), passt sich so von Mittag bis Nacht an.

### 4.3 Wasser, Boden, Pflanzen

- **Ringe auf dem Wasser:** zwei Zellraster (22 und 31 cm) mit ganzzahligem Hash als zusätzliche Neigung; ab etwa 1,2 cm Pixelgröße ausgeblendet und als Rauheit weitergeführt. **[B]** DBuffer-Decals wirken auf Single Layer Water nicht, also gehört es ins Material.
- **Boden:** Das Bodenmaterial rechnet Nässe selbst (dunkler, glatter), Pfützen nur auf fast waagerechten Stellen über 8 cm, mit denselben Ringen. Eingangsnamen lang wählen, kurze kollidieren leicht mit erzeugten Texturnamen.
- **Pflanzen, Felsnetze, Zelt, Boot:** **[A]** ein DBuffer-Decal über die ganze Welt mit schwarzer Farbe und Rauheit 0,08. Überblendung mit Deckkraft a heißt: Farbe × (1 - a), Rauheit Richtung 0,08. So bleiben Fab-Materialien unberührt. Der Boden bekommt `Decal Response = None`, sonst doppelt. `r.DBuffer` muss 1 sein.
- **Tropfen von Ästen:** dasselbe Netz und Material mit `Tropfen = 1`: nur unter Kronen (Deckung über 0,45), Menge = `KronenNaesse`, läuft nach dem Regen weiter.

### 4.4 Kein Regen unter Kronen und im Unterstand

- Aus den Baumpositionen eine Karte rechnen (Baustein 7.4): R = Deckung, G = Kronenoberkante. Regen, Nässe, Tropfen und Ton lesen dieselbe Karte. Dichter Bestand kommt auf rund 80 % Deckung.
- Zelt oder Dach als Kasten in der Parametersammlung (Lage und Drehung); innen zusätzlich auf den Ton „Regen auf Zelt“ umschalten.
- Grenze ist das Kartenraster (hier 2,24 m). Für scharfe Kanten später eine Tiefenaufnahme von oben rund um die Kamera.

## 5. Tageslauf: eigene Rechnung oder Celestial Vault

| | Eigene Rechnung (`himmel.py`, Regler) | Celestial Vault (Spiel) |
|---|---|---|
| Sonne | eigene Formel, getestet | **[B]** VSOP87 |
| Mond und Phase | Näherung, etwa 0,3° | **[B]** ja |
| Sterne | prozedural, dreht richtig, keine echten Sternbilder | **[B]** HYG-Katalog |
| Tageslänge im laufenden Spiel | eigene Laufzeitlogik nötig | **[B]** `TimePerCycle` (30 min bis 24 h), `DayLength` 24 h |
| Reifegrad | unsere Skripte | **[B]** Beta, baut auf dem experimentellen `DaySequence` auf |

- **[B]** Celestial Vault bringt eigene Sonne, Mond, Atmosphäre, Himmelslicht, Nebel, Wolken und Nachbearbeitung mit (`AutoExposureMinBrightness -2`, Tempo 100, `CelestialVaultDaySequenceActor.cpp:58-100`). Eigene Akteure dann entfernen und das eigene Post-Process-Volume mit höherer Priorität behalten.
- **[B]** `DaySequenceActor.h:583-591`: `DayLength`, `TimePerCycle`, `InitialTimeOfDay`; die Setter sind keine Blueprint-Funktionen, das Zeit-Struct hat keine freigegebenen Felder, deshalb `import_text` (**[A]** ungeprüft).
- **Empfehlung [A]:** im Editor eigene Rechnung (Baustein 7.1); fürs Spiel Celestial Vault zuerst in einer **Kopie** der Karte prüfen (Achsen: Mittags muss die Sonne in +Y stehen). Python läuft im fertigen Spiel nicht: Zustandsmischung, Nässe und Blitze brauchen dann C++ oder Blueprint; `python wetter_tabelle.py` gibt die Tabelle als JSON aus.

## 6. Prüfung und Leistung

| Schritt | Tun | Prüfpunkt |
|---|---|---|
| 0 | Sichern, `stat gpu` an festen Blicken notieren | Nullmessung vorhanden |
| 1 | `DefaultEngine.ini`: PreExposure 8, Editor neu starten | keine rote Lumen-Meldung |
| 2 | 7.1 und 7.2 ablegen, 7.3 ausführen | Wolkenmaterial meldet mehr als 0 Anweisungen, sonst Ausgabeprotokoll |
| 3 | Wetter anwenden (7.7) | Mittag: Sonne pitch −Höhe, yaw 270. Abend: tief und orange. Mitternacht: blauer Dämmerungshimmel, nicht schwarz |
| 5 | Belichtung: Show > Visualize > HDR (Eye Adaptation) | EV nahe den Zielen aus 1.2 und 3; unter 0,5 % ausgefressen; Wald und See beide lesbar |
| 6 | Alle zehn Zustände je ein Bild (Mittag und Abend) | Licht sinkt in der Reihenfolge der Tabelle |
| 7 | Kronenkarte, Regen, Nässe im Boden- und Wassermaterial bauen | keine Tropfen im Zeltkasten, weniger unter Fichten, Ringe auf Wasser und Pfützen, keine Pfützen am Hang, Boden nicht doppelt dunkel |
| 8 | Sternkuppel | um Mitternacht wenige Sterne, keine durch die Wolken; Mondscheibe mit richtiger Seite zur Sonne |
| 9 | Optional Celestial Vault (7.9) in Kartenkopie | Sonne mittags im Süden, 30-Minuten-Tag läuft |

Leistung in 4K auf einer RTX 5090, Schätzungen, nichts gemessen [A]:

| Posten | Schätzung ms | Zuerst drehen an |
|---|---|---|
| Atmosphäre und Himmelslicht-Aufnahme (verteilt) | 0,3 bis 0,6 | Zeitscheiben der Aufnahme an lassen |
| Volumenwolken und Wolkenschatten | 0,8 bis 1,8 | `view_sample_count_scale` 1,5 auf 1,0; Schattenausdehnung |
| Volumetrischer Nebel und Seenebel | 0,5 bis 1,2 | `r.VolumetricFog.GridPixelSize 16`, `GridSizeZ 64` |
| Regenvorhang und Tropfen | 0,1 bis 0,5 | Anzahl 30.000 auf 18.000 |
| Nässe-Decal | 0,1 bis 0,3 | nur bei Nässe sichtbar schalten |
| Ringe im Wasser | 0,1 bis 0,3 | nur ein Raster |
| Sternkuppel | unter 0,05 | - |

Messen mit `ProfileGPU` je Zustand; der teuerste Fall ist Schauer beziehungsweise Gewitter am offenen Wasser.

## 7. Codebausteine

Python für Unreal 5.9 und HLSL. Editor-Teile sind ungeprüfte Entwürfe. `<PROJEKT>` und Akteurnamen anpassen.

### 7.1 `himmel.py`: Sonne, Mond, Helligkeit, Belichtung (reines Python, getestet)

```python
# Sonnen- und Mondstand, Mondphase, Helligkeit und Belichtung für einen Ort. Reines Python (kein unreal, keine Zusatzpakete).
import math, datetime as dt
BREITE, LAENGE = 59.0, 12.0        # Beispiel Südschweden, eigenen Ort eintragen

def sommerzeit(t):
    """EU-Regel: letzter Sonntag im März 02:00 bis letzter Sonntag im Oktober 03:00 (Ortszeit)."""
    def letzter_so(monat, stunde):
        d = dt.datetime(t.year, monat, 31, stunde)
        return d - dt.timedelta(days=(d.weekday() + 1) % 7)
    return letzter_so(3, 2) <= t < letzter_so(10, 3)

def utc(ortszeit):
    return ortszeit - dt.timedelta(hours=2 if sommerzeit(ortszeit) else 1)

def julianisch(t_utc):
    return t_utc.toordinal() + 1721424.5 + (t_utc.hour + t_utc.minute / 60 + t_utc.second / 3600) / 24

def _sin(g): return math.sin(math.radians(g))
def _cos(g): return math.cos(math.radians(g))

def _horizont(lam, beta, jd):
    """Ekliptik (Grad) -> (Höhe, Azimut von Nord über Ost) in Grad."""
    T = (jd - 2451545.0) / 36525
    eps = 23.439291 - 0.0130042 * T
    x = _cos(beta) * _cos(lam)
    y = _cos(eps) * _cos(beta) * _sin(lam) - _sin(eps) * _sin(beta)
    z = _sin(eps) * _cos(beta) * _sin(lam) + _cos(eps) * _sin(beta)
    ra, dek = math.degrees(math.atan2(y, x)), math.degrees(math.asin(z))
    h_w = math.radians((280.46061837 + 360.98564736629 * (jd - 2451545.0) + LAENGE - ra) % 360)
    b, d = math.radians(BREITE), math.radians(dek)
    hoehe = math.asin(math.sin(b) * math.sin(d) + math.cos(b) * math.cos(d) * math.cos(h_w))
    azi = math.atan2(-math.sin(h_w) * math.cos(d), math.sin(d) * math.cos(b) - math.cos(d) * math.cos(h_w) * math.sin(b))
    return math.degrees(hoehe), math.degrees(azi) % 360

def _sonne_lambda(T):
    m = 357.5291092 + 35999.05034 * T
    return (280.460 + 36000.771 * T + 1.914666471 * _sin(m) + 0.019994643 * _sin(2 * m)) % 360

def sonne(ortszeit):
    jd = julianisch(utc(ortszeit)); T = (jd - 2451545.0) / 36525
    return _horizont(_sonne_lambda(T), 0.0, jd)

def mond(ortszeit):
    """(Höhe topozentrisch, Azimut, beleuchteter Anteil 0..1, zunehmend). Genauigkeit etwa 0,3 Grad."""
    jd = julianisch(utc(ortszeit)); T = (jd - 2451545.0) / 36525
    lam = (218.32 + 481267.881 * T + 6.29 * _sin(135.0 + 477198.87 * T) - 1.27 * _sin(259.3 - 413335.36 * T)
           + 0.66 * _sin(235.7 + 890534.22 * T) + 0.21 * _sin(269.9 + 954397.74 * T)
           - 0.19 * _sin(357.5 + 35999.05 * T) - 0.11 * _sin(186.5 + 966404.03 * T)) % 360
    beta = (5.13 * _sin(93.3 + 483202.02 * T) + 0.28 * _sin(228.2 + 960400.89 * T)
            - 0.28 * _sin(318.3 + 6003.15 * T) - 0.17 * _sin(217.6 - 407332.21 * T))
    h, a = _horizont(lam, beta, jd)
    h -= 0.95 * _cos(h)                                   # Parallaxe
    d = (lam - _sonne_lambda(T)) % 360
    anteil = (1 - _cos(beta) * _cos(d)) / 2
    return h, a, anteil, d < 180

def ue_drehung(hoehe, azimut):
    """Rotator für ein Directional Light. Welt: X Ost, Y Süd. Licht strahlt vom Gestirn weg."""
    return dict(roll=0.0, pitch=-hoehe, yaw=(azimut + 90.0) % 360.0)

def richtung(hoehe, azimut):
    """Einheitsvektor vom Boden ZUM Gestirn (X Ost, Y Süd, Z oben)."""
    return (_cos(hoehe) * _sin(azimut), -_cos(hoehe) * _cos(azimut), _sin(hoehe))

# Klarer Himmel, waagerechte Fläche, Lux (Paul Schlyter, stjarnhimlen.se/comp/radfaq.html)
_LUX = ((-18, .000645), (-12, .00806), (-10, .0421), (-8, .348), (-7, 1.09), (-6, 3.41), (-5, 10.4), (-4, 29.9),
        (-3, 79.1), (-2, 189), (-1, 405), (0, 759), (1, 1270), (2, 1920), (3, 2690), (4, 3550), (5, 4540),
        (6, 5620), (8, 8170), (10, 11100), (15, 19200), (20, 27400), (30, 46300), (40, 67500), (50, 87400),
        (60, 103000), (90, 129000))

def lux_klar(sonnenhoehe):
    if sonnenhoehe <= _LUX[0][0]: return _LUX[0][1]
    for (a, x), (b, y) in zip(_LUX, _LUX[1:]):
        if sonnenhoehe <= b:
            return math.exp(math.log(x) + (math.log(y) - math.log(x)) * (sonnenhoehe - a) / (b - a))
    return _LUX[-1][1]

def lux(ortszeit, licht_faktor=1.0):
    hs, _ = sonne(ortszeit); hm, _, anteil, _ = mond(ortszeit)
    mondlux = 0.267 * anteil ** 2 * max(0.0, _sin(hm))     # Anteil hoch 2: Halbmond ist viel dunkler als halb
    return (lux_klar(hs) + mondlux + 0.0007) * licht_faktor

def ev100_ue(e_lux):
    """EV100, wie Unreal ihn bei einer 18-%-Szene misst: 2^EV = L / 0,18 und L = 0,18 * E / pi."""
    return math.log2(max(e_lux, 1e-4) / math.pi)

def augen_korrektur(ev, staerke=1.0, unten=-2.2):
    """Belichtungsausgleich wie das Auge (Schlüsselwert nach Krawczyk 2005), 0 am Tag, negativ in der Dämmerung."""
    def schluessel(y): return 1.03 - 2.0 / (2.0 + math.log10(y + 1.0))
    y = 0.18 * 2.0 ** ev
    return max(unten, min(0.0, staerke * math.log2(schluessel(y) / schluessel(3000.0))))

def sternachsen(ortszeit):
    """Drei Zeilen EX, EY, EZ: dot(Blickrichtung_UE, Zeile) = Richtung im Sternkoordinatensystem (Äquator)."""
    jd = julianisch(utc(ortszeit))
    lst = (280.46061837 + 360.98564736629 * (jd - 2451545.0) + LAENGE) % 360
    s, c, sb, cb = _sin(lst), _cos(lst), _sin(BREITE), _cos(BREITE)
    return ((-s, c * sb, c * cb), (c, s * sb, s * cb), (0.0, -cb, sb))
```

### 7.2 `wetter_tabelle.py`: Zustände, Übergänge, Nässe, Wetterfolge, Blitze (reines Python, getestet)

```python
# Alle Wetterzustände als EINE Tabelle. Reines Python (kein unreal), von Regler und Spiel nutzbar.
import math, json

FELDER = ('deckung', 'bank', 'tuerme', 'unterkante_km', 'dicke_km', 'extinktion', 'licht', 'sicht_m', 'nebel_abfall',
          'nebel_g', 'seenebel', 'regen', 'tropfen_mm', 'wind', 'boe', 'blitz_min',
          'ton_wind', 'ton_wellen', 'ton_regen', 'ton_voegel', 'ton_muecken')
#                deck bank turm  unter dicke ext   licht sicht  abfall g    see  regen tropf wind boe blitz  Ton: wind well regen voeg mueck
ZUSTAENDE = {
    'klar':        (.05, 0, .2,  1.8,  .5,  .030, 1.00, 35000, .10, .20, 0,    0,  1.0,  2.0,  4, 0,    .25, .25, 0,   1.0, .4),
    'heiter':      (.30, 0, .7,  1.4,  1.0, .045, .85,  30000, .10, .20, 0,    0,  1.0,  3.0,  6, 0,    .35, .35, 0,   .9,  .3),
    'wechselnd':   (.55, 0, .5,  1.3,  1.1, .050, .60,  25000, .10, .20, 0,    0,  1.0,  4.0,  8, 0,    .45, .45, 0,   .8,  .2),
    'abendstimmung': (.40, 1, .05, 1.5,  .45, .040, .70,  30000, .10, .30, 0,    0,  1.0,  2.2,  4, 0,    .20, .25, 0,   .7,  .6),
    'bedeckt':     (.97, 0, .1,  .9,   .7,  .055, .18,  15000, .12, .20, 0,    0,  1.0,  3.5,  6, 0,    .40, .40, 0,   .6,  .2),
    'niesel':      (1.0, 0, 0,   .35,  .9,  .045, .10,  3500,  .15, .30, .1,   .5, .35,  2.5,  4, 0,    .30, .30, .25, .3,  .1),
    'schauer':     (.85, 0, .9,  .9,   2.5, .080, .12,  5000,  .12, .30, 0,    8,  2.0,  6.0, 11, 0,    .70, .70, .75, .1,  0),
    'gewitter':    (.95, 0, 1.0, .9,   6.0, .100, .04,  2500,  .12, .30, 0,    25, 2.8,  8.0, 17, 2.5,  .90, .90, 1.0, 0,   0),
    'nach_regen':  (.35, 0, .6,  1.3,  .9,  .045, .75,  2500,  1.0, .75, .7,   0,  1.0,  .8,   2, 0,    .10, .10, 0,   1.0, .8),
    'morgennebel': (.15, 0, .2,  1.6,  .5,  .030, .55,  1500,  1.5, .65, 1.0,  0,  1.0,  .4,   1, 0,    .05, .05, 0,   .9,  .5),
}
LOGARITHMISCH = {'extinktion', 'licht', 'sicht_m'}
# Wann sich eine Größe innerhalb eines Übergangs (0..1) ändert
VERSCHLECHTERUNG = dict(wind=(.05, .55), boe=(.05, .55), deckung=(0, .6), bank=(0, .5), tuerme=(0, .7),
    unterkante_km=(0, .7), dicke_km=(0, .7), extinktion=(.1, .7), licht=(.1, .7), sicht_m=(.4, 1), nebel_abfall=(.4, 1),
    nebel_g=(.4, 1), seenebel=(.4, 1), regen=(.55, 1), tropfen_mm=(.5, .6), blitz_min=(.7, 1), ton_regen=(.55, 1),
    ton_voegel=(.1, .6), ton_muecken=(.1, .6))
BESSERUNG = dict(regen=(0, .35), tropfen_mm=(.3, .4), blitz_min=(0, .2), ton_regen=(0, .35), wind=(.1, .6),
    boe=(0, .5), sicht_m=(.2, .8), deckung=(.25, 1), dicke_km=(.2, 1), extinktion=(.2, .9), licht=(.25, 1),
    tuerme=(.2, 1), ton_voegel=(.4, 1), ton_muecken=(.5, 1))

def _weich(u, a, b):
    t = min(1.0, max(0.0, (u - a) / max(b - a, 1e-6)))
    return t * t * (3 - 2 * t)

def roh(name):
    return dict(zip(FELDER, ZUSTAENDE[name]))

def mische(a, b, u):
    """a, b = Wertesätze (roh), u = 0..1. Erst Wind und Wolken, dann Regen; beim Aufklaren umgekehrt."""
    zeiten = VERSCHLECHTERUNG if (b['regen'], b['deckung']) > (a['regen'], a['deckung']) else BESSERUNG
    aus = {}
    for k in FELDER:
        t = _weich(u, *zeiten.get(k, (0, 1)))
        if k in LOGARITHMISCH: aus[k] = math.exp(math.log(a[k]) * (1 - t) + math.log(b[k]) * t)
        else: aus[k] = a[k] + (b[k] - a[k]) * t
    return aus

def mit_reglern(w, regler):
    """Regler 'bewoelkung' (50 = wie im Zustand), 'wind' (60 = wie im Zustand), 'nebel' (100 = wie im Zustand)."""
    w = dict(w)
    w['deckung'] = min(1.0, max(0.0, w['deckung'] + (regler.get('bewoelkung', 50) - 50) / 100))
    f = regler.get('wind', 60) / 60
    w['wind'] *= f; w['boe'] *= f
    w['wind_wolken'] = 2.5 * w['wind'] + 2.0
    n = regler.get('nebel', 100) / 100
    # FogDensity aus Sichtweite: Extinktion je Meter = FogDensity * 0,0693; meteorologische Sicht = 3 / Extinktion
    w['nebel_dichte'] = min(1.0, 43.2 / w['sicht_m'] * (n ** 1.6 if n <= 1 else n ** 2.4))
    w['seenebel'] = min(1.0, w['seenebel'] * n)
    return w

def werte(name, regler=None):
    return mit_reglern(roh(name), regler or {})

def regen_bild(w):
    """Größen für Regenmaterial: Menge 0..1, Fallgeschwindigkeit cm/s (Atlas 1973), Streifen und Breite cm."""
    d = max(w['tropfen_mm'], .2)
    v = max(.8, 9.65 - 10.3 * math.exp(-.6 * d))
    menge = 0.0 if w['regen'] < .02 else min(1.0, (w['regen'] / 25.0) ** .5 + .12)
    return dict(menge=menge, vfall=v * 100, streifen=max(1.5, v * 100 / 60), breite=.12 + .10 * d)

def naesse_schritt(s, w, sonnenhoehe, minuten):
    """s = {'nass','pfuetze','kronen'} 0..1, minuten = SPIELminuten."""
    mm = w['regen'] * minuten / 60
    sonne = max(0.0, math.sin(math.radians(sonnenhoehe))) * w['licht']
    nass = 1 - (1 - s['nass']) * math.exp(-mm / .4)
    pf = min(1.0, s['pfuetze'] + max(0.0, w['regen'] - 1.5) * minuten / 60 / 6)
    kr = min(1.0, s['kronen'] + mm / 1.2)
    if w['regen'] < .05:
        nass *= math.exp(-minuten * (.4 + 1.2 * sonne + .15 * w['wind']) / 240)
        pf *= math.exp(-minuten * (1 + sonne) / 240)
        kr *= math.exp(-minuten / 25)
    return dict(nass=nass, pfuetze=pf, kronen=kr)

def hash32(*zahlen):
    """Ganzzahliger Hash: gleiche Eingaben geben auf jedem Rechner dasselbe."""
    x = 0x9E3779B9
    for z in zahlen:
        x = ((x ^ (z & 0xFFFFFFFF)) * 0x85EBCA6B) & 0xFFFFFFFF
        x ^= x >> 13
        x = (x * 0xC2B2AE35) & 0xFFFFFFFF
        x ^= x >> 16
    return x

def zufall(*zahlen):
    return hash32(*zahlen) / 4294967296.0

FOLGE = {
    'klar':        (('klar', .55), ('heiter', .30), ('wechselnd', .15)),
    'heiter':      (('klar', .20), ('heiter', .45), ('wechselnd', .30), ('schauer', .05)),
    'wechselnd':   (('heiter', .30), ('wechselnd', .30), ('bedeckt', .25), ('schauer', .15)),
    'abendstimmung': (('klar', .30), ('heiter', .30), ('wechselnd', .30), ('bedeckt', .10)),
    'bedeckt':     (('wechselnd', .30), ('bedeckt', .45), ('niesel', .15), ('schauer', .10)),
    'niesel':      (('bedeckt', .45), ('niesel', .35), ('nach_regen', .20)),
    'schauer':     (('wechselnd', .25), ('nach_regen', .50), ('schauer', .15), ('gewitter', .10)),
    'gewitter':    (('schauer', .30), ('nach_regen', .55), ('bedeckt', .15)),
    'nach_regen':  (('heiter', .50), ('wechselnd', .30), ('klar', .20)),
    'morgennebel': (('klar', .50), ('heiter', .50)),
}

def plan(saat, bloecke):
    """Wetterfolge in 2-Stunden-Blöcken ab Tag 0, 00:00 Uhr. Gibt die Liste der Zustandsnamen zurück."""
    aus, z = [], 'heiter'
    for i in range(bloecke):
        stunde = (i % 12) * 2
        r, sum_ = zufall(saat, i, 1), 0.0
        for name, p in FOLGE[z]:
            sum_ += p
            z_neu = name
            if r < sum_: break
        if z_neu == 'gewitter' and not 12 <= stunde <= 18: z_neu = 'schauer'
        if stunde in (2, 4) and z in ('klar', 'heiter', 'nach_regen') and zufall(saat, i, 2) < .35: z_neu = 'morgennebel'
        if stunde == 20 and z in ('heiter', 'wechselnd') and zufall(saat, i, 3) < .4: z_neu = 'abendstimmung'
        z = z_neu; aus.append(z)
    return aus

def blitze(saat, minute, je_minute):
    """Blitze einer Spielminute: (Sekunde, Entfernung m, Richtung Grad, Donner nach Sekunden)."""
    n = int(je_minute) + (1 if zufall(saat, minute, 9) < je_minute % 1 else 0)
    aus = []
    for i in range(n):
        d = 800 + zufall(saat, minute, i, 11) * 7000
        aus.append((zufall(saat, minute, i, 10) * 60, d, zufall(saat, minute, i, 12) * 360, d / 343))
    return sorted(aus)

if __name__ == '__main__':                        # Tabelle für das Spiel (C++/Blueprint, DataTable) ausgeben
    print(json.dumps([dict(Name=n, **roh(n)) for n in ZUSTAENDE], indent=1))
```

### 7.3 Himmel einrichten: Parametersammlung, Wolkenmaterial, Sonne, Mond, Nebel, Belichtung

```python
# Einmalige Einrichtung: MPC_Wetter, Wolkenmaterial, Sonne, Mond, Himmelslicht, Nebel, Belichtung. Mehrfach ausführbar.
import sys, importlib
sys.path.append('<PROJEKT>/Werkzeug')
import unreal, himmel
importlib.reload(himmel)
ml = unreal.MaterialEditingLibrary; at = unreal.AssetToolsHelpers.get_asset_tools(); al = unreal.EditorAssetLibrary
ea = unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
welt = unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem).get_editor_world()
P = '/Game/See/Material'; V, R = unreal.Vector, unreal.Rotator
def cmd(s): unreal.SystemLibrary.execute_console_command(welt, s)
def akteur(label, klasse=None, ort=None):
    for a in ea.get_all_level_actors():
        if a.get_actor_label() == label: return a
    a = ea.spawn_actor_from_class(klasse, ort or V(0, 0, 0)); a.set_actor_label(label); a.set_folder_path('Licht'); return a

# 1) Eine Parametersammlung für alles Wetterabhängige (Name -> Vorgabe)
MPC_WERTE = dict(Deckung=.4, Bank=1.0, BankX=-.707, BankY=.707, BankNah=5.0, BankFern=30.0, Tuerme=.05, Extinktion=.04,
    WolkenDicke_km=.45, WolkenWindX=6.0, WolkenWindY=5.0, WindX=180.0, WindY=130.0, Regen01=0.0, Naesse=0.0,
    Pfuetzen=0.0, KronenNaesse=0.0, ZeltX=1.0e7, ZeltY=1.0e7, ZeltZ=0.0, ZeltGier=0.0, SternGrenze=-2.0, MondRadius=.0090,
    SX=0.0, SY=0.0, SZ=1.0, MX=0.0, MY=1.0, MZ=-1.0, EXx=1.0, EXy=0.0, EXz=0.0, EYx=0.0, EYy=1.0, EYz=0.0, EZx=0.0, EZy=0.0, EZz=1.0)
z = f'{P}/MPC_Wetter'
mpc = al.load_asset(z) if al.does_asset_exist(z) else at.create_asset('MPC_Wetter', P, unreal.MaterialParameterCollection, unreal.MaterialParameterCollectionFactoryNew())
liste = list(mpc.get_editor_property('scalar_parameters')); da = {str(q.get_editor_property('parameter_name')) for q in liste}
for n, v in MPC_WERTE.items():
    if n not in da:
        q = unreal.CollectionScalarParameter(); q.set_editor_property('parameter_name', n); q.set_editor_property('default_value', v); liste.append(q)
mpc.set_editor_property('scalar_parameters', liste); al.save_loaded_asset(mpc)

# 2) Wolkenmaterial (Volume, Additive)
z = f'{P}/M_Wolken'
if al.does_asset_exist(z): m = al.load_asset(z); ml.delete_all_material_expressions(m)
else: m = at.create_asset('M_Wolken', P, unreal.Material, unreal.MaterialFactoryNew())
m.set_editor_property('material_domain', unreal.MaterialDomain.MD_VOLUME)
m.set_editor_property('blend_mode', unreal.BlendMode.BLEND_ADDITIVE)
ml.set_base_material_usage(m, unreal.MaterialUsage.MATUSAGE_VOLUMETRIC_CLOUD, True)
def E(k, x, y): return ml.create_material_expression(m, k, x, y)
def cp(n, y):
    e = E(unreal.MaterialExpressionCollectionParameter, -1200, y); e.set_editor_property('collection', mpc); e.set_editor_property('parameter_name', n); return e
def hl(code, ein, typ, x, y):
    e = E(unreal.MaterialExpressionCustom, x, y); e.set_editor_property('code', code); e.set_editor_property('output_type', typ)
    l = []
    for n, _ in ein:
        i = unreal.CustomInput(); i.set_editor_property('input_name', n); l.append(i)
    e.set_editor_property('inputs', l)
    for n, q in ein:
        aus = ''
        if isinstance(q, tuple): q, aus = q
        if not ml.connect_material_expressions(q, aus, e, n): raise Exception('Eingang ' + n)
    return e
wp = E(unreal.MaterialExpressionWorldPosition, -1200, 0)
ca = E(unreal.MaterialExpressionCloudSampleAttribute, -1200, 100)
ti = E(unreal.MaterialExpressionTime, -1200, 200)
def rauschtex(n, y):
    t = al.load_asset(f'/Engine/EngineSky/VolumetricClouds/{n}'); e = E(unreal.MaterialExpressionTextureObjectParameter, -1200, y)
    e.set_editor_property('parameter_name', n); e.set_editor_property('texture', t); e.set_editor_property('sampler_type', unreal.MaterialSamplerType.SAMPLERTYPE_MASKS); return e
nf = rauschtex('T_VolumeNoiseShape128', 300); ne = rauschtex('T_VolumeNoiseErosion32', 420)
ein = [('WP', wp), ('HN', (ca, 'NormAltitudeInLayer')), ('T', ti)] + [(n, cp(k, 540 + 70 * i)) for i, (n, k) in enumerate((
    ('DK', 'Deckung'), ('BA', 'Bank'), ('BX', 'BankX'), ('BY', 'BankY'), ('BN', 'BankNah'), ('BF', 'BankFern'),
    ('TU', 'Tuerme'), ('WX', 'WolkenWindX'), ('WY', 'WolkenWindY')))]
DECKE = r'''
struct WK{
 uint2 h(int2 c){uint2 v=uint2(c+int2(1048576,1048576)); v=v*1664525u+1013904223u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; return v;}
 float r(int2 c){return float(h(c).x>>8u)/16777216.0;}
 float n(float2 p){int2 i=int2(floor(p)); float2 f=frac(p); f=f*f*(3-2*f); return lerp(lerp(r(i),r(i+int2(1,0)),f.x),lerp(r(i+int2(0,1)),r(i+int2(1,1)),f.x),f.y);}
 float f4(float2 p){float a=.5,s=0; for(int k=0;k<4;k++){s+=a*n(p); p=p*2.03+17.1; a*=.5;} return s+.03;}
} w;
float2 pk=WP.xy*.00001; float2 q=pk-float2(WX,WY)*T*.001;            // Kilometer
float a=w.f4(q/7.0)+(w.f4(q/1.9+31.7)-.5)*.35;
float t=lerp(.78,.22,saturate(DK));
float cg=smoothstep(t-.07,t+.07,a);
float s=dot(pk,float2(BX,BY))+(w.f4(q/5.0+11.3)-.5)*6.0;
float band=smoothstep(BN-1.5,BN+1.5,s)*(1-smoothstep(BF-3.0,BF+3.0,s));
float cov=lerp(cg,max(band*smoothstep(.30,.50,a),cg*.55),saturate(BA));
float oben=lerp(1.0,lerp(.35,1.0,saturate(a*2.2-.6)),saturate(TU));
float prof=smoothstep(0.0,.10,HN)*(1-smoothstep(oben*.6,oben,HN));
'''
kons = hl(DECKE + 'return float3(cov*prof,0,0);', ein, unreal.CustomMaterialOutputType.CMOT_FLOAT3, -600, 0)
dicht = hl(DECKE + r'''
float c=cov*prof;
if(c<=.001) return float3(0,0,0);
float3 u=float3(q/3.2, HN*DI/3.2);
float s1=NF.SampleLevel(Material.Wrap_WorldGroupSettings,u,0).r;
float d=saturate((s1-(1-c))/max(c,.05));
float er=NE.SampleLevel(Material.Wrap_WorldGroupSettings,u*7.3,0).r;
d=saturate(d-(1-er)*.35*(1-d))*prof;
return (EX*d).xxx;
''', ein + [('NF', nf), ('NE', ne), ('EX', cp('Extinktion', 1200)), ('DI', cp('WolkenDicke_km', 1270))], unreal.CustomMaterialOutputType.CMOT_FLOAT3, -600, 400)
adv = E(unreal.MaterialExpressionVolumetricAdvancedMaterialOutput, 0, 600)
for k, v in (('const_phase_g', .8), ('const_phase_g2', -.2), ('const_phase_blend', .25), ('per_sample_phase_evaluation', False),
             ('multi_scattering_approximation_octave_count', 1), ('const_multi_scattering_contribution', .6),
             ('const_multi_scattering_occlusion', .4), ('const_multi_scattering_eccentricity', .5),
             ('ground_contribution', True), ('ray_march_volume_shadow', True)):
    adv.set_editor_property(k, v)
if not ml.connect_material_expressions(kons, '', adv, 'ConservativeDensity'): raise Exception('ConservativeDensity')
weiss = E(unreal.MaterialExpressionConstant3Vector, -300, 250); weiss.set_editor_property('constant', unreal.LinearColor(.98, .98, .98, 1))
ml.connect_material_property(weiss, '', unreal.MaterialProperty.MP_BASE_COLOR)
ml.connect_material_property(dicht, '', unreal.MaterialProperty.MP_SUBSURFACE_COLOR)       # Extinktion je Meter
ml.recompile_material(m); al.save_loaded_asset(m)

# 3) Akteure
akteur('Atmosphaere', unreal.SkyAtmosphere)
sonne = akteur('Sonne', unreal.DirectionalLight, V(0, 0, 5000)); mond = akteur('Mond', unreal.DirectionalLight, V(0, 0, 5200))
for a, idx, lux, prio in ((sonne, 0, 120000.0, 1), (mond, 1, .267, 0)):
    c = a.get_component_by_class(unreal.DirectionalLightComponent); c.set_mobility(unreal.ComponentMobility.MOVABLE)
    for k, v in (('intensity', lux), ('use_temperature', idx == 1), ('temperature', 4100.0 if idx else 6500.0), ('atmosphere_sun_light', True),
                 ('atmosphere_sun_light_index', idx), ('forward_shading_priority', prio), ('cast_cloud_shadows', True),
                 ('cloud_shadow_extent', 30.0), ('cast_shadows_on_atmosphere', True), ('cast_shadows_on_clouds', idx == 0),
                 ('dynamic_shadow_distance_movable_light', 60000.0)):
        c.set_editor_property(k, v)
h = akteur('Himmelslicht', unreal.SkyLight, V(0, 0, 3000)).get_component_by_class(unreal.SkyLightComponent)
for k, v in (('real_time_capture', True), ('intensity', 1.0), ('cloud_ambient_occlusion', True), ('cloud_ambient_occlusion_strength', .8)):
    h.set_editor_property(k, v)
wc = akteur('Wolken', unreal.VolumetricCloud).get_component_by_class(unreal.VolumetricCloudComponent)
for k, v in (('material', m), ('layer_bottom_altitude', 1.5), ('layer_height', .45), ('tracing_max_distance', 60.0),
             ('use_per_sample_atmospheric_light_transmittance', True), ('sky_light_cloud_bottom_occlusion', .6),
             ('view_sample_count_scale', 1.5), ('shadow_view_sample_count_scale', 1.0), ('shadow_tracing_distance', 6.0)):
    wc.set_editor_property(k, v)
fc = akteur('Nebel', unreal.ExponentialHeightFog).get_component_by_class(unreal.ExponentialHeightFogComponent)
for k, v in (('enable_volumetric_fog', True), ('volumetric_fog_distance', 6000.0), ('fog_height_falloff', .1),
             ('fog_inscattering_luminance', unreal.LinearColor(0, 0, 0, 1)), ('directional_inscattering_luminance', unreal.LinearColor(0, 0, 0, 1))):
    fc.set_editor_property(k, v)
# Nebelschwaden über dem See (nur bei seenebel > 0 sichtbar); Radius = 5 m * Maßstab
import math
for i in range(10):
    w, r = i * 2.39996, 70 + 25 * i
    a = akteur(f'Seenebel_{i}', unreal.LocalFogVolume, V(math.cos(w) * r * 100, math.sin(w) * r * 100, 100))
    a.set_actor_scale3d(V(16, 16, 16))
    c = a.get_component_by_class(unreal.LocalFogVolumeComponent)
    for k, v in (('radial_fog_extinction', 0.0), ('height_fog_extinction', 0.0), ('height_fog_falloff', 3000.0), ('fog_phase_g', .65)):
        c.set_editor_property(k, v)

# 4) Belichtung wie das Auge: weite Grenzen, Kurve dunkelt Dämmerung und Nacht ab, lokale Belichtung für Wald gegen See
pfad = '<PROJEKT>/Material/Geodaten/belichtung_auge.csv'
open(pfad, 'w').write(''.join(f'{e},{himmel.augen_korrektur(e):.3f}\n' for e in range(-8, 19)))
cs = unreal.CSVImportSettings(); cs.set_editor_property('import_type', unreal.CSVImportType.ECSV_CURVE_FLOAT)
fk = unreal.CSVImportFactory(); fk.set_editor_property('automated_import_settings', cs)
auf = unreal.AssetImportTask()
for k, v in (('filename', pfad), ('destination_path', P), ('destination_name', 'C_Belichtung_Auge'), ('automated', True), ('replace_existing', True), ('save', True), ('factory', fk)):
    auf.set_editor_property(k, v)
at.import_asset_tasks([auf]); kurve = al.load_asset(f'{P}/C_Belichtung_Auge')
pp = akteur('Bildstimmung', unreal.PostProcessVolume); pp.set_editor_property('unbound', True); pp.set_editor_property('priority', 10.0)
st = pp.get_editor_property('settings')
for k in ('film_slope', 'film_toe', 'film_shoulder', 'color_saturation'):      # Video-Abgleich zurück auf Vorgabe
    st.set_editor_property('override_' + k, False)
for k, v in (('auto_exposure_method', unreal.AutoExposureMethod.AEM_HISTOGRAM), ('auto_exposure_min_brightness', -3.0),
             ('auto_exposure_max_brightness', 16.0), ('auto_exposure_bias', 0.0), ('auto_exposure_bias_curve', kurve),
             ('auto_exposure_speed_up', 3.0), ('auto_exposure_speed_down', 1.0), ('histogram_log_min', -8.0), ('histogram_log_max', 18.0),
             ('local_exposure_highlight_contrast_scale', .7), ('local_exposure_shadow_contrast_scale', .65), ('local_exposure_detail_strength', 1.0)):
    st.set_editor_property('override_' + k, True); st.set_editor_property(k, v)
pp.set_editor_property('settings', st)
cmd('r.EyeAdaptation.CachedLightingPreExposure 8')
f'MPC {len(liste)} Werte, Wolkenmaterial {ml.get_statistics(m).get_editor_property("num_pixel_shader_instructions")} Anweisungen'
```

### 7.4 Kronendach-Karte aus Baumpositionen (numpy, getestet)

```python
# Kronendach-Karte für Regen, Nässe, Tropfen und Ton: python kronendach.py  (läuft AUSSERHALB von Unreal)
# R = Deckung 0..1, G = Höhe der Kronenoberkante über Seespiegel / 200 m. Gleiche Ausdehnung wie weltmaske.png.
import json, sys
import numpy as np
from PIL import Image
G = '<PROJEKT>/Material/Geodaten/'
ZIEL = sys.argv[1] if len(sys.argv) > 1 else G
X0, Y0, BX, BY, W, H = -4000, -4000, 8000, 8000, 4096, 4096     # Kartenecke und Größe in m, Bildgröße
HOEHE = np.array([17, 16, 13, 11, 1.7]); RADIUS = np.array([2.6, 2.2, 2.5, .8, .6]); DICHT = np.array([.55, .85, .65, .05, .3])
a = np.fromfile(G + 'wald.bin', np.float32).reshape(-1, 6)
rang = np.fromfile(G + 'wald_rang.bin', np.float32)
a = a[rang < 1.0]                                              # nur sichtbare Stufen 0 bis 3
x, y, z = a[:, 0] / 100, a[:, 1] / 100, a[:, 2] / 100
art, s = a[:, 3].astype(int), a[:, 4]
x, y, r, k = x, y, RADIUS[art] * s, DICHT[art]
top = z + HOEHE[art] * s
insel = json.load(open(G + 'einzelbaeume.json'))                # [x, y, halbe Breite, Höhe, Name, rs]
if insel:
    nadel = lambda n: .85 if 'Spruce' in n else .05 if 'Dead' in n else .55 if 'Pine' in n else .65
    x = np.r_[x, [t[0] for t in insel]]; y = np.r_[y, [t[1] for t in insel]]
    r = np.r_[r, [t[2] for t in insel]]; k = np.r_[k, [nadel(t[4]) for t in insel]]
    top = np.r_[top, [2.0 + t[3] for t in insel]]
ix = np.floor((x - X0) / BX * W).astype(np.int64); iy = np.floor((y - Y0) / BY * H).astype(np.int64)
log = np.zeros(W * H, np.float32); oben = np.zeros(W * H, np.float32)
for dj in range(-2, 3):
    for di in range(-2, 3):
        i, j = ix + di, iy + dj
        d = np.hypot((i + .5) * BX / W + X0 - x, (j + .5) * BY / H + Y0 - y)
        g = np.clip((r + 1.1 - d) / 2.2, 0, 1)
        ok = (g > 0) & (i >= 0) & (i < W) & (j >= 0) & (j < H)
        p = j[ok] * W + i[ok]
        np.add.at(log, p, np.log1p(-k[ok] * g[ok]).astype(np.float32))
        kern = g[ok] > .4
        np.maximum.at(oben, p[kern], top[ok][kern].astype(np.float32))
bild = np.zeros((H, W, 3), np.uint8)
bild[..., 0] = ((1 - np.exp(log)) * 255).reshape(H, W).astype(np.uint8)
bild[..., 1] = (np.clip(oben / 200, 0, 1) * 255).reshape(H, W).astype(np.uint8)
Image.fromarray(bild).save(ZIEL.rstrip('/') + '/kronendach_welt.png')
print('Bäume', len(x), 'mittlere Deckung', round(float(bild[..., 0].mean() / 255), 3), 'oben max m', round(float(oben.max()), 1))
```

### 7.5 Regenvorhang, Kronentropfen und Nässe-Decal ohne Niagara

`KARTE_ECKE` und `KARTE_GROESSE` = Werte aus 7.4 in m.

```python
# Regen-Vorhang und Tropfen (ein Netz, ein Material, ohne Niagara) und Nässe-Decal für Pflanzen und Felsnetze. Mehrfach ausführbar.
import sys, importlib
sys.path.append('<PROJEKT>/Werkzeug')
import unreal, wetter_tabelle
importlib.reload(wetter_tabelle)
ml = unreal.MaterialEditingLibrary; at = unreal.AssetToolsHelpers.get_asset_tools(); al = unreal.EditorAssetLibrary
ea = unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
P = '/Game/See/Material'; V = unreal.Vector; F1 = unreal.CustomMaterialOutputType.CMOT_FLOAT1; F3 = unreal.CustomMaterialOutputType.CMOT_FLOAT3
MP = unreal.MaterialProperty; mpc = al.load_asset(P + '/MPC_Wetter')
ANZAHL, KASTEN = 30000, (2400, 2400, 1400)                       # Tropfen je Vorhang, Kasten in cm

# Kronendach-Karte (vorher: python kronendach.py)
auf = unreal.AssetImportTask()
for k, v in (('filename', '<PROJEKT>/Material/Geodaten/kronendach_welt.png'), ('destination_path', P), ('destination_name', 'T_kronendach_welt'), ('automated', True), ('replace_existing', True), ('save', False)):
    auf.set_editor_property(k, v)
at.import_asset_tasks([auf]); krone = al.load_asset(P + '/T_kronendach_welt')
for k, v in (('srgb', False), ('compression_settings', unreal.TextureCompressionSettings.TC_BC7), ('address_x', unreal.TextureAddress.TA_CLAMP), ('address_y', unreal.TextureAddress.TA_CLAMP)):
    krone.set_editor_property(k, v)
al.save_loaded_asset(krone)

# Netz: je Tropfen ein 1-cm-Quadrat, die Position ist der Ankerpunkt im Kasten (ganzzahliger Hash)
z = P + '/SM_Regenvorhang'
sm = al.load_asset(z) if al.does_asset_exist(z) else at.create_asset('SM_Regenvorhang', P, unreal.StaticMesh, None)
d = unreal.StaticMesh.create_static_mesh_description(); g = d.create_polygon_group(); d.set_polygon_group_material_slot_name(g, 'Regen')
for i in range(ANZAHL):
    a = [wetter_tabelle.hash32(i, k, 17) % KASTEN[k] for k in range(3)]; ecken = []
    for u, v in ((0, 0), (1, 0), (1, 1), (0, 1)):
        p = d.create_vertex(); d.set_vertex_position(p, V(a[0] + u - .5, a[1] + v - .5, a[2]))
        q = d.create_vertex_instance(p); d.set_vertex_instance_uv(q, unreal.Vector2D(u, v), 0); ecken.append(q)
    d.create_triangle(g, [ecken[0], ecken[1], ecken[2]]); d.create_triangle(g, [ecken[0], ecken[2], ecken[3]])
    if i % 3000 == 0: await asyncio.sleep(0)
sm.build_from_static_mesh_descriptions([d], False, False); al.save_loaded_asset(sm)      # voller Bau, kein "fast build"

def neu(name):
    z = P + '/' + name
    if al.does_asset_exist(z): m = al.load_asset(z); ml.delete_all_material_expressions(m); return m
    return at.create_asset(name, P, unreal.Material, unreal.MaterialFactoryNew())
def E(m, k, x, y): return ml.create_material_expression(m, k, x, y)
def cp(m, n, y):
    e = E(m, unreal.MaterialExpressionCollectionParameter, -1200, y); e.set_editor_property('collection', mpc); e.set_editor_property('parameter_name', n); return e
def sk(m, n, v, y):
    e = E(m, unreal.MaterialExpressionScalarParameter, -900, y); e.set_editor_property('parameter_name', n); e.set_editor_property('default_value', v); return e
def tex(m, y):
    e = E(m, unreal.MaterialExpressionTextureObjectParameter, -1200, y); e.set_editor_property('parameter_name', 'Krone'); e.set_editor_property('texture', krone)
    e.set_editor_property('sampler_type', unreal.MaterialSamplerType.SAMPLERTYPE_LINEAR_COLOR); return e
def hl(m, code, ein, typ, x, y):
    e = E(m, unreal.MaterialExpressionCustom, x, y); e.set_editor_property('code', code); e.set_editor_property('output_type', typ); l = []
    for n, _ in ein:
        i = unreal.CustomInput(); i.set_editor_property('input_name', n); l.append(i)
    e.set_editor_property('inputs', l)
    for n, q in ein:
        if not ml.connect_material_expressions(q, '', e, n): raise Exception('Eingang ' + n)
    return e

m = neu('M_Regen')
for k, v in (('blend_mode', unreal.BlendMode.BLEND_TRANSLUCENT), ('shading_model', unreal.MaterialShadingModel.MSM_UNLIT), ('two_sided', True), ('has_pixel_animation', True)):
    m.set_editor_property(k, v)
lp = E(m, unreal.MaterialExpressionWorldPosition, -1200, 0); lp.set_editor_property('world_position_shader_offset', unreal.WorldPositionIncludedOffsets.WPT_EXCLUDE_ALL_SHADER_OFFSETS)
uv = E(m, unreal.MaterialExpressionTextureCoordinate, -1200, 100); cam = E(m, unreal.MaterialExpressionCameraPositionWS, -1200, 200)
ti = E(m, unreal.MaterialExpressionTime, -1200, 300); ti.set_editor_property('override_period', True); ti.set_editor_property('period', 600.0)
ein = [('LP', lp), ('UV', uv), ('Kam', cam), ('T', ti), ('Krone', tex(m, 400))]
ein += [(n, cp(m, k, 500 + 70 * i)) for i, (n, k) in enumerate((('Menge', 'Regen01'), ('NassK', 'KronenNaesse'), ('WX', 'WindX'), ('WY', 'WindY'), ('ZX', 'ZeltX'), ('ZY', 'ZeltY'), ('ZZ', 'ZeltZ'), ('ZG', 'ZeltGier')))]
ein += [(n, sk(m, k, v, 1100 + 90 * i)) for i, (n, k, v) in enumerate((('Vfall', 'Vfall', 650.0), ('Lang', 'Streifen', 11.0), ('Breit', 'Breite', .32), ('Trop', 'Tropfen', 0.0), ('PW', 'PixelWinkel', .0007)))]
wpo = hl(m, r'''
float2 eck=UV-.5;
float3 anker=floor(LP-float3(eck,0)+.5);
uint3 qa=uint3(anker+10.0);
uint h=qa.x*1664525u+qa.y*1013904223u+qa.z*22695477u; h^=h>>16u; h*=2246822519u; h^=h>>13u;
float r1=float(h&65535u)/65535.0, r2=float(h>>16u)/65535.0;
float3 box=float3(2400,2400,1400);
float tr=step(.5,Trop);
float menge=lerp(Menge,NassK,tr);
float3 v=float3(WX,WY,0)*(1-tr)+float3(0,0,-Vfall*(.85+.3*r2));
float3 unten=Kam-box*float3(.5,.5,.35);
float3 p=frac((anker+v*T-unten)/box)*box+unten;
float4 kd=Krone.SampleLevel(Material.Clamp_WorldGroupSettings,(p.xy*.01-KARTE_ECKE)/KARTE_GROESSE,0);
float kh=kd.g*20000.0;
bool weg=r1>menge;
if(tr<.5) weg=weg||(p.z<kh && r2<kd.r);
else weg=weg||kd.r<.45||p.z>kh-400.0;
float3 dz=p-float3(ZX,ZY,ZZ); float s,c; sincos(-ZG,s,c); float2 lok=float2(c*dz.x-s*dz.y,s*dz.x+c*dz.y);
if(abs(lok.x)<150 && abs(lok.y)<130 && dz.z<200) weg=true;
if(weg) return float3(0,0,-1000000.0)-LP;
float3 ax=normalize(v);
float3 zu=p-Kam; float d=max(length(zu),1);
float3 se=normalize(cross(ax,zu)+float3(1e-4,0,0));
float b=max(Breit,d*PW*1.2);
return p+se*eck.x*b+ax*eck.y*Lang-LP;
''', ein, F3, -400, 0)
ml.connect_material_property(wpo, '', MP.MP_WORLD_POSITION_OFFSET)
pd = E(m, unreal.MaterialExpressionPixelDepth, -900, 1700)
al_ = hl(m, 'float2 e=abs(UV*2-1); return (1-e.x*e.x)*(1-e.y*e.y)*saturate((PD-30)/150)*Deck;',
         [('UV', uv), ('PD', pd), ('Deck', sk(m, 'Deckkraft', .22, 1800))], F1, -400, 500)
ml.connect_material_property(al_, '', MP.MP_OPACITY)
cv = E(m, unreal.MaterialExpressionCameraVectorWS, -1200, 1900)
ri = hl(m, 'return normalize(float3(-V.xy,abs(V.z)*.3+.4));', [('V', cv)], F3, -900, 1900)
sky = E(m, unreal.MaterialExpressionSkyLightEnvMapSample, -600, 1900)
if not ml.connect_material_expressions(ri, '', sky, 'Direction'): raise Exception('Himmelsrichtung')
mal = E(m, unreal.MaterialExpressionMultiply, -300, 1900); ml.connect_material_expressions(sky, '', mal, 'A'); ml.connect_material_expressions(sk(m, 'Helligkeit', 1.3, 2000), '', mal, 'B')
ml.connect_material_property(mal, '', MP.MP_EMISSIVE_COLOR)
ml.recompile_material(m); al.save_loaded_asset(m)

for name, label, werte in (('MI_Regen', 'Regen', dict(Tropfen=0.0)), ('MI_Tropfen', 'Tropfen', dict(Tropfen=1.0, Vfall=500.0, Streifen=5.0, Breite=.5, Deckkraft=.35))):
    z = P + '/' + name
    mi = al.load_asset(z) if al.does_asset_exist(z) else at.create_asset(name, P, unreal.MaterialInstanceConstant, unreal.MaterialInstanceConstantFactoryNew())
    ml.set_material_instance_parent(mi, m)
    for k, v in werte.items(): ml.set_material_instance_scalar_parameter_value(mi, k, v)
    ml.update_material_instance(mi); al.save_loaded_asset(mi)
    for a in ea.get_all_level_actors():
        if a.get_actor_label() == label: ea.destroy_actor(a)
    a = ea.spawn_actor_from_class(unreal.StaticMeshActor, V(0, 0, 0)); a.set_actor_label(label); a.set_folder_path('Licht')
    c = a.static_mesh_component; c.set_static_mesh(sm); c.set_material(0, mi); c.set_collision_enabled(unreal.CollisionEnabled.NO_COLLISION)
    for k, v in (('bounds_scale', 10000.0), ('cast_shadow', False), ('visible_in_ray_tracing', False), ('affect_dynamic_indirect_lighting', False), ('affect_distance_field_lighting', False)):
        c.set_editor_property(k, v)

# Nässe auf Pflanzen und Felsnetzen: DBuffer-Decal (Farbe und Rauheit mal (1 - Deckkraft)). Boden und Wasser nehmen es nicht an.
n = neu('M_Naesse_Decal')
n.set_editor_property('material_domain', unreal.MaterialDomain.MD_DEFERRED_DECAL); n.set_editor_property('blend_mode', unreal.BlendMode.BLEND_TRANSLUCENT)
wp = E(n, unreal.MaterialExpressionWorldPosition, -1200, 0)
deck = hl(n, r'''
float kr=Krone.SampleLevel(Material.Clamp_WorldGroupSettings,(W.xy*.01-KARTE_ECKE)/KARTE_GROESSE,0).r;
float3 d=W-float3(ZX,ZY,ZZ);
float zelt=(abs(d.x)<150 && abs(d.y)<150 && d.z<200)?1.0:0.0;
return saturate(N*(1-.8*kr))*.38*step(3.0,W.z)*(1-zelt);
''', [('W', wp), ('Krone', tex(n, 100)), ('N', cp(n, 'Naesse', 200)), ('ZX', cp(n, 'ZeltX', 270)), ('ZY', cp(n, 'ZeltY', 340)), ('ZZ', cp(n, 'ZeltZ', 410))], F1, -600, 0)
ml.connect_material_property(deck, '', MP.MP_OPACITY)
schwarz = E(n, unreal.MaterialExpressionConstant3Vector, -300, 200); schwarz.set_editor_property('constant', unreal.LinearColor(0, 0, 0, 1)); ml.connect_material_property(schwarz, '', MP.MP_BASE_COLOR)
rau = E(n, unreal.MaterialExpressionConstant, -300, 300); rau.set_editor_property('r', .08); ml.connect_material_property(rau, '', MP.MP_ROUGHNESS)
ml.recompile_material(n); al.save_loaded_asset(n)
for a in ea.get_all_level_actors():
    if a.get_actor_label() == 'NaesseDecal': ea.destroy_actor(a)
a = ea.spawn_actor_from_class(unreal.DecalActor, V(0, 0, 0), unreal.Rotator(roll=0, pitch=-90, yaw=0)); a.set_actor_label('NaesseDecal'); a.set_folder_path('Licht')
c = a.get_component_by_class(unreal.DecalComponent); c.set_decal_material(n)
c.set_editor_property('decal_size', V(20000, 665000, 460000)); c.set_editor_property('fade_screen_size', 0.0)
'Regen, Tropfen und Nässe-Decal angelegt'
```

### 7.6 Regenringe für Wasser und Pfützen (HLSL, zwei Zellraster)

```hlsl
struct NR{
 uint2 h2(int2 c){uint2 v=uint2(c+int2(1048576,1048576)); v=v*1664525u+1013904223u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; return v;}
 float r1(int2 c){return float(h2(c).x>>8u)/16777216.0;}
 float2 ringe(float2 p,float t,float st){ float2 s=0;
  for(int eb=0;eb<2;eb++){ float zl=.22+.09*eb; float2 g=p/zl+eb*17.37; int2 zi=int2(floor(g));
   for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++){
    int2 c=zi+int2(i,j); float takt=t*1.6+r1(c*7+int2(eb*131,0)); int zy=int(floor(takt)); int2 cc=c+int2(zy*911,zy*353+eb*57);
    if(r1(cc+int2(5,9))<=st){
     float a=frac(takt); float2 d=(g-(float2(c)+float2(r1(cc+int2(1,2)),r1(cc+int2(3,7)))))*zl; float l=max(length(d),1e-4); float x=l-a*zl*.9;
     s+=d/l*sin(x*260.0)*exp(-x*x/(.016*.016))*(1-a)*(1-a)*.45; } } }
  return s; }
}; NR nr;
// Wasser: Neigung sl ergänzen, fern als Rauheit weiterführen (fp = Pixelgröße in m, RG = Regenmenge 0..1)
[branch] if(RG>.001){ float nah=saturate(1-fp/.012); [branch] if(nah>0) sl+=nr.ringe(p,T,RG)*nah; rest+=RG*.006*(1-.5*nah); }
// Boden: Pfützen nur auf fast waagerechten Stellen oberhalb der Uferlinie, unter Kronen weniger
float pf=smoothstep(0,.07,Pfuetze*.42-(rauschen-.22))*smoothstep(.990,.998,normale.z)*smoothstep(8,20,hoehe_cm)*offen;
```

### 7.7 Zustand anwenden

```python
# Wetter, Tageszeit und Belichtung anwenden. Z = gewünschter Zustand, alle = Akteure, welt = Editorwelt.
import sys, math, datetime, importlib
sys.path.append('<PROJEKT>/Werkzeug')
import unreal, himmel, wetter_tabelle
importlib.reload(himmel); importlib.reload(wetter_tabelle)

def wetter_zeit(z):
    t = datetime.datetime.fromisoformat(z.get('datum', '2027-06-21'))
    return t + datetime.timedelta(hours=z.get('uhrzeit', 19.0))

def wetter_setzen(w, t, alle, welt, nass=None):
    P = '/Game/See/Material'
    mpc = unreal.load_asset(P + '/MPC_Wetter')
    def mp(n, v): unreal.MaterialLibrary.set_scalar_parameter_value(welt, mpc, n, float(v))
    def comp(a, k): return a.get_component_by_class(k)
    def setze(o, **kw):
        for k, v in kw.items(): o.set_editor_property(k, v)
    hs, azs = himmel.sonne(t); hm, azm, anteil, _ = himmel.mond(t)
    r = wetter_tabelle.regen_bild(w)
    if nass is None:                                            # Vorschau ohne Zeitverlauf
        nass = dict(nass=1.0 if r['menge'] > 0 else 0.0, pfuetze=min(1.0, w['regen'] / 10), kronen=1.0 if r['menge'] > 0 else 0.0)
        if Z.get('wetter') == 'nach_regen': nass = dict(nass=.7, pfuetze=.5, kronen=.8)
    mr = 0.7                                                    # wohin der Wind weht (wie Windrichtung_rad in M_Wasser)
    cr, sr = math.cos(mr), math.sin(mr)
    for n, v in (('Deckung', w['deckung']), ('Bank', w['bank']), ('Tuerme', w['tuerme']), ('Extinktion', w['extinktion']),
                 ('WolkenDicke_km', w['dicke_km']), ('WolkenWindX', math.cos(mr + .35) * w['wind_wolken']), ('WolkenWindY', math.sin(mr + .35) * w['wind_wolken']),
                 ('WindX', cr * w['wind'] * 100), ('WindY', sr * w['wind'] * 100), ('Regen01', r['menge']), ('Naesse', nass['nass']),
                 ('Pfuetzen', nass['pfuetze']), ('KronenNaesse', nass['kronen']),
                 ('SternGrenze', max(-2.0, min(6.0, (-hs - 4) * .9)) - 4 * w['deckung']),
                 ('MondRadius', .0045 * 2)):
        mp(n, v)
    for n, v in zip(('SX', 'SY', 'SZ'), himmel.richtung(hs, azs)): mp(n, v)
    for n, v in zip(('MX', 'MY', 'MZ'), himmel.richtung(hm, azm)): mp(n, v)
    for p, zeile in zip(('EX', 'EY', 'EZ'), himmel.sternachsen(t)):
        for k, v in zip('xyz', zeile): mp(p + k, v)
    for a in alle:
        n = a.get_actor_label()
        if n == 'Sonne' or n == 'Mond':
            hoehe, azi = (hs, azs) if n == 'Sonne' else (hm, azm)
            a.set_actor_rotation(unreal.Rotator(**himmel.ue_drehung(hoehe, azi)), False)
            # Sonne NIE auf 0: die Atmosphäre braucht sie für den Dämmerungshimmel; der Horizont dimmt selbst
            setze(comp(a, unreal.DirectionalLightComponent), intensity=120000.0 if n == 'Sonne' else .267 * anteil ** 2)
        elif n == 'Wolken':
            setze(comp(a, unreal.VolumetricCloudComponent), layer_bottom_altitude=w['unterkante_km'], layer_height=w['dicke_km'])
        elif n == 'Nebel':
            setze(comp(a, unreal.ExponentialHeightFogComponent), fog_density=w['nebel_dichte'], fog_height_falloff=w['nebel_abfall'],
                  volumetric_fog_scattering_distribution=w['nebel_g'], volumetric_fog_distance=15000.0 if w['seenebel'] > .3 else 6000.0)
        elif n.startswith('Seenebel_'):
            c = comp(a, unreal.LocalFogVolumeComponent); s = w['seenebel']
            setze(c, height_fog_extinction=.6 * s, radial_fog_extinction=.1 * s); c.set_visibility(s > .02)
        elif n in ('Regen', 'Tropfen'):
            a.set_is_temporarily_hidden_in_editor((r['menge'] if n == 'Regen' else nass['kronen']) <= .01)
        elif n == 'Wasser':
            wp = P + '/MI_Wasser'; ml = unreal.MaterialEditingLibrary
            if unreal.EditorAssetLibrary.does_asset_exist(wp): mi = unreal.load_asset(wp)
            else:
                mi = unreal.AssetToolsHelpers.get_asset_tools().create_asset('MI_Wasser', P, unreal.MaterialInstanceConstant, unreal.MaterialInstanceConstantFactoryNew())
                ml.set_material_instance_parent(mi, unreal.load_asset(P + '/M_Wasser'))
            ml.set_material_instance_scalar_parameter_value(mi, 'Wind_ms', max(.3, w['wind']))
            ml.set_material_instance_scalar_parameter_value(mi, 'Windrichtung_rad', mr)
            ml.update_material_instance(mi); a.static_mesh_component.set_material(0, mi)
    if unreal.EditorAssetLibrary.does_asset_exist(P + '/MI_Regen'):       # Fall und Streifen nach Tropfengröße
        mi = unreal.load_asset(P + '/MI_Regen'); ml = unreal.MaterialEditingLibrary
        for k, v in (('Vfall', r['vfall']), ('Streifen', r['streifen']), ('Breite', r['breite'])):
            ml.set_material_instance_scalar_parameter_value(mi, k, v)
        ml.update_material_instance(mi)
    return f"{t:%d.%m. %H:%M}, Sonne {hs:.1f} Grad, Mond {hm:.0f} Grad ({anteil*100:.0f} %), {Z.get('wetter', 'abendstimmung')}"
```

Weich überblenden: `for i in range(1, 25): wetter_setzen(mische(start, ziel, i/24), …); await asyncio.sleep(.2)`.

### 7.8 Sternkuppel mit Mondphase

```python
# Sterne und Mond mit richtiger Phase auf einer Himmelskuppel (ohne Zusatz-Plugin). Mehrfach ausführbar.
import unreal
ml = unreal.MaterialEditingLibrary; at = unreal.AssetToolsHelpers.get_asset_tools(); al = unreal.EditorAssetLibrary
ea = unreal.get_editor_subsystem(unreal.EditorActorSubsystem); P = '/Game/See/Material'; V = unreal.Vector
mpc = al.load_asset(P + '/MPC_Wetter'); z = P + '/M_Himmelskuppel'
if al.does_asset_exist(z): m = al.load_asset(z); ml.delete_all_material_expressions(m)
else: m = at.create_asset('M_Himmelskuppel', P, unreal.Material, unreal.MaterialFactoryNew())
for k, v in (('shading_model', unreal.MaterialShadingModel.MSM_UNLIT), ('is_sky', True), ('two_sided', True)):
    m.set_editor_property(k, v)
def E(k, x, y): return ml.create_material_expression(m, k, x, y)
def cp(n, y):
    e = E(unreal.MaterialExpressionCollectionParameter, -1200, y); e.set_editor_property('collection', mpc); e.set_editor_property('parameter_name', n); return e
cv = E(unreal.MaterialExpressionCameraVectorWS, -1200, 0)
namen = ('EXx', 'EXy', 'EXz', 'EYx', 'EYy', 'EYz', 'EZx', 'EZy', 'EZz', 'SX', 'SY', 'SZ', 'MX', 'MY', 'MZ', 'MondRadius', 'SternGrenze')
ein = [('Vw', cv)] + [(n, cp(n, 100 + 70 * i)) for i, n in enumerate(namen)]
c = E(unreal.MaterialExpressionCustom, -600, 0); c.set_editor_property('output_type', unreal.CustomMaterialOutputType.CMOT_FLOAT3)
c.set_editor_property('code', r'''
struct ST{
 uint3 h(uint3 v){v=v*1664525u+1013904223u; v.x+=v.y*v.z; v.y+=v.z*v.x; v.z+=v.x*v.y; v^=v>>16u; v.x+=v.y*v.z; v.y+=v.z*v.x; v.z+=v.x*v.y; return v;}
} st;
float3 d=normalize(-Vw);
float3 q=float3(dot(d,float3(EXx,EXy,EXz)), dot(d,float3(EYx,EYy,EYz)), dot(d,float3(EZx,EZy,EZz)));
float3 a=abs(q); int f; float2 uv;
if(a.x>=a.y && a.x>=a.z){f=q.x>0?0:1; uv=q.yz/a.x;} else if(a.y>=a.z){f=q.y>0?2:3; uv=q.xz/a.y;} else {f=q.z>0?4:5; uv=q.xy/a.z;}
int2 cell=int2(floor((uv*.5+.5)*32.0));
uint3 h=st.h(uint3(uint2(cell)+7u,uint(f)+3u));
float2 pos=float2(h.xy>>8u)/16777216.0*.7+.15;
float u=max(float(h.z>>8u)/16777216.0,1e-4);
float mag=(log10(u*6000.0)-.74)/.51;
float2 su=(float2(cell)+pos)/32.0*2.0-1.0;
float s=(f&1)?-1.0:1.0;
float3 sr=normalize(f<2?float3(s,su.x,su.y):(f<4?float3(su.x,s,su.y):float3(su.x,su.y,s)));
float ang=length(sr-normalize(q));
float punkt=saturate(1-ang/.0011);
float sicht=saturate((SternGrenze-mag)+.5)*smoothstep(.02,.18,d.z);
float3 ton=lerp(float3(.8,.88,1.0),float3(1.0,.85,.65),float(h.x&255u)/255.0);
float3 col=ton*punkt*pow(10.0,-.4*mag)*2.0*sicht;
float3 M=normalize(float3(MX,MY,MZ)), S=normalize(float3(SX,SY,SZ));
float3 re=normalize(cross(float3(0,0,1),M)), ho=cross(M,re);
float2 um=float2(dot(d,re),dot(d,ho))/MondRadius; float r2=dot(um,um);
if(dot(d,M)>0 && r2<1){
 float3 nn=re*um.x+ho*um.y-M*sqrt(1-r2);
 int2 mc=int2(floor(um*6.0))+64; float fleck=float(st.h(uint3(uint2(mc),9u)).x>>8u)/16777216.0;
 float hell=saturate(dot(nn,S)*1.6)*(.78+.22*fleck);
 float3 farbe=lerp(float3(1.0,.55,.30),float3(1.0,.97,.92),saturate(M.z*5.0));
 col=farbe*(hell*400.0+.02)*smoothstep(0.0,.015,d.z);
}
return col;
''')
l = []
for n, _ in ein:
    i = unreal.CustomInput(); i.set_editor_property('input_name', n); l.append(i)
c.set_editor_property('inputs', l)
for n, q in ein:
    if not ml.connect_material_expressions(q, '', c, n): raise Exception('Eingang ' + n)
luft = E(unreal.MaterialExpressionSkyAtmosphereViewLuminance, -600, 500)
sonne = E(unreal.MaterialExpressionSkyAtmosphereLightDiskLuminance, -600, 650)
a1 = E(unreal.MaterialExpressionAdd, -300, 500); ml.connect_material_expressions(luft, '', a1, 'A'); ml.connect_material_expressions(sonne, '', a1, 'B')
a2 = E(unreal.MaterialExpressionAdd, -100, 300); ml.connect_material_expressions(a1, '', a2, 'A'); ml.connect_material_expressions(c, '', a2, 'B')
ml.connect_material_property(a2, '', unreal.MaterialProperty.MP_EMISSIVE_COLOR)
ml.recompile_material(m); al.save_loaded_asset(m)
for a in ea.get_all_level_actors():
    if a.get_actor_label() == 'Himmelskuppel': ea.destroy_actor(a)
    if a.get_actor_label() == 'Mond':                      # die Mondscheibe zeichnet jetzt die Kuppel
        a.get_component_by_class(unreal.DirectionalLightComponent).set_editor_property('atmosphere_sun_disk_color_scale', unreal.LinearColor(0, 0, 0, 1))
a = ea.spawn_actor_from_class(unreal.StaticMeshActor, V(0, 0, 0)); a.set_actor_label('Himmelskuppel'); a.set_folder_path('Licht')
k = a.static_mesh_component; k.set_static_mesh(al.load_asset('/Engine/EngineSky/SM_SkySphere')); k.set_material(0, m)
a.set_actor_scale3d(V(400, 400, 400)); k.set_editor_property('cast_shadow', False); k.set_collision_enabled(unreal.CollisionEnabled.NO_COLLISION)
'Himmelskuppel angelegt'
```

### 7.9 Celestial Vault setzen (Versuch in einer Kartenkopie)

```python
# Laufzeit-Weg: Celestial Vault (Sonne, Mond mit Phase, Sternkatalog, Tageslänge). Vorher Plugin im .uproject aktivieren.
import unreal
klasse = getattr(unreal, 'CelestialVaultDaySequenceActor', None)
if klasse is None: raise Exception('Plugin CelestialVault fehlt: {"Name":"CelestialVault","Enabled":true} ins .uproject, Editor neu starten')
ea = unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
for a in ea.get_all_level_actors():
    if a.get_actor_label() == 'CelestialVault': ea.destroy_actor(a)
a = ea.spawn_actor_from_class(klasse, unreal.Vector(0, 0, 0)); a.set_actor_label('CelestialVault'); a.set_folder_path('Licht')
def zeit(h, m=0):
    t = unreal.DaySequenceTime(); t.import_text(f'(Hours={h},Minutes={m},Seconds=0)'); return t
def regel(monat):
    r = unreal.DaylightSavingsRule()
    r.set_editor_property('rule', unreal.DaylightSavingRuleKind.LAST_DAY); r.set_editor_property('week_day', unreal.WeekDay.SUNDAY); r.set_editor_property('month', monat); return r
TAGESLAENGE_MINUTEN = 30          # 30 bis 1440 (= Echtzeit)
for k, v in (('latitude', 59.0), ('longitude', 12.0), ('gmt_time_zone', 1.0), ('year', 2027), ('month', unreal.Month.JUNE), ('day', 21),
             ('daylight_savings_start', regel(unreal.Month.MARCH)), ('daylight_savings_end', regel(unreal.Month.OCTOBER)),
             ('sun_light_intensity', 120000.0), ('moon_light_intensity', .267), ('max_visible_magnitude', 5.0),
             ('day_length', zeit(24)), ('time_per_cycle', zeit(TAGESLAENGE_MINUTEN // 60, TAGESLAENGE_MINUTEN % 60)), ('initial_time_of_day', zeit(19)), ('run_day_cycle', True)):
    a.set_editor_property(k, v)
'Celestial Vault gesetzt; jetzt die eigenen Akteure Sonne, Mond, Atmosphaere, Himmelslicht, Nebel, Wolken in einer KOPIE der Karte entfernen'
```

## 8. Widersprüche und offene Punkte

- **Wolkenauflösung:** Der Bericht nennt `r.VolumetricRenderTarget.Mode 0` als Vorgabe; im Editor zeigten sich damit fransige Ränder, Mode 1 war sauber (siehe Bug-Almanach).
- **Windwerte:** Ein Bericht deckelt den Wind fürs Wasser bei 9 m/s, ein anderer bei 10, die Windquelle bei 17. Nirgends deckeln, sondern alle Abnehmer bis zum Höchstwert prüfen.
- **Pre-Exposure:** Ältere Einstellung 11 beseitigt die Warnung am Tag, beschneidet aber die Nacht. Richtig ist 8 bei −3 bis 16 EV.
- **Höhennebel:** `volumetric_fog_distance` 6000 = 60 m, bei Bodennebel 15000 = 150 m.
- Python-Namen nur aus dem Quellcode abgeleitet, vor dem Lauf mit `get_symbol` prüfen: `CSVImportSettings`/`CSVImportType`, `StaticMeshDescription`, `MaterialUsage`, `DaySequenceTime.import_text`, `DaylightSavingsRule`, `WorldPositionIncludedOffsets`.
- Wertebereich der Engine-Wolkentextur ist unbekannt: Wirken die Wolken zu dicht oder zu löchrig, die Umrechnung von `s1` im Wolkenmaterial nachstellen.
- Regen-Durchsichtigkeit kann mit TSR schmieren. Dann `translucency_pass` auf „After Motion Blur“ testen.
- Sehr lange Sitzungen: Die Regenzeit läuft alle 600 s neu an (ein kaum sichtbarer Sprung).
- Laufzeit-Wettersteuerung, Blitzbild, Regen auf Zelt und Figur (Spritzer), Zirrus und andere Jahreszeiten fehlen.

## Quellen

- Engine-Quelltext 5.9.0, Dateien und Zeilen an den Werten.
- https://stjarnhimlen.se/comp/radfaq.html
- https://en.wikipedia.org/wiki/Color_temperature
- https://en.wikipedia.org/wiki/Raindrop_size_distribution
- https://par.nsf.gov/servlets/purl/10413442
- https://dev.epicgames.com/documentation/unreal-engine/volumetric-cloud-material-in-unreal-engine
- https://dev.epicgames.com/documentation/unreal-engine/volumetric-cloud-component-properties-in-unreal-engine
- https://dev.epicgames.com/documentation/unreal-engine/celestial-vault-plugin-for-unreal-engine
- Atlas 1973 nach disdrodb: https://disdrodb.readthedocs.io/en/v1.0.0/_modules/disdrodb/fall_velocity/rain.html
- WMO Cloud Atlas: https://cloudatlas.wmo.int/en/direction-and-speed-of-movement.html

## 9. Nachtrag 28.12.2026 20:47: Regen sichtbar machen, Aufschläge, Gewitterlicht (Unreal 5.9.0, nicht erprobt)

Kennzeichnung: [B] gelesen, [S] Zweitquelle, [Q] Engine-Quelltext 5.9.0, [A] gerechnet oder abgeleitet, (S) geschätzt. Wolkenseite: `unreal-wolken.md`, Teil C. Bei den Lux-Zielen für Gewitter (1.3) reicht die Spanne jetzt bis 500 lx.

### 9.1 Dichte und Strichlänge [A, Marshall-Palmer und Atlas]

| Regen | > 1 mm je m³ | > 2 mm je m³ | Aufschläge > 1 mm je m²·s | > 2 mm |
|---|---|---|---|---|
| 1 mm/h | 32 | 1 | – | – |
| 10 mm/h | 253 | 20 | 1.280 | 144 |
| 50 mm/h | 731 | 121 | 3.950 | 880 |

Strich bei 1/60 s: 1 mm 7 cm, 2 mm 11 cm, 4 mm 15 cm; bei 1/30 s doppelt.

### 9.2 Sichtbarkeit

- [B] Ein Tropfen sieht rund 165° der Umgebung, seine Helligkeit hängt kaum vom Hintergrund ab und liegt meist darüber ([Garg und Nayar](https://www.cs.columbia.edu/CAVE/publications/pdfs/Garg_TR04.pdf)).
- [A] Deckkraft in echt `d/(v·T)` ≈ 0,02 (2 mm, 1/60 s). Spiel: nah 0,12 bis 0,3, mittel 0,05 bis 0,12 (S). Breite mindestens 1,2 Renderpixel.
- (S) Gegenlicht und Lampen: 3- bis 8-fach heller.

### 9.3 Aufbau [A]

- Nah 0,4 bis 6 m: GPU-Partikel in Weltkoordinaten mit Umlauf, an der Relativgeschwindigkeit ausgerichtet; nur Tropfen über 2 mm zeichnen.
- Mittel 6 bis 40 m: 2 bis 4 Texturlagen; [B] 4 Lagen kosteten auf PS3 1,7 ms, unabhängig von der Stärke ([Lagarde](https://www.fxguide.com/?p=42356)).
- Schwaden: ein Rauschfeld (15 bis 60 m, mit Wind verschoben) für Partikelzahl, Deckkraft, Nebel, Spritzer, Wellen; 0,4- bis 1,6-fach (S).
- Fern: Höhennebel plus Vorhangnetze; Schächte 1 bis 5 km breit unter Niederschlagszellen.
- Spritzer: 8 m Umkreis, Kranz 2 bis 5 cm, 0,08 bis 0,15 s (verlängert, S), dahinter Normalen-Flipbook, ab 25 m Spritzdunst.
- Auto: Scheibentropfen mit Wischer und Fahrtwind, Gischtfahne ab etwa 40 km/h (S).

### 9.4 Zeitstabilität

- [Q] `After Motion Blur` wird nach dem Hochrechner zusammengesetzt (`PostProcessing.cpp`), ohne Jitter und ohne Tiefentest (`TranslucentRendering.cpp`, `bDepthTest`).
- [A] Zwischenbilder kennen diese Partikel nicht: Strich mindestens so lang wie der Weg je Grundbild, geringe Deckkraft.

### 9.5 Licht

- [B] Typisch bedeckt mittags 1.000 bis 2.000 lx, dickste Gewitterwolken unter 200 lx ([Wikipedia](https://en.wikipedia.org/wiki/Daylight); andere Tabelle 10.000 bis 25.000 lx für bedeckt).
- Bedeckter Himmel nach CIE: Zenit 3-mal heller als Horizont; unter Gewitter heller Horizontstreifen [A].
- Ausgleich −0,5 EV Regen, −1 bis −1,5 EV Gewitterkern (S).
