# Kurzcheck: Unreal: 3D-Boden mit Nanite-Verschiebung, Bodenstreu und Massenwald (Stand 25.12.2026 15:35)
- **Eine durchgehende Bodenfläche** mit Nanite-Displacement statt aneinandergelegter Scans; drei Maßstäbe: Makro (20 bis 500 m, andere Scans), Meso (0,3 bis 5 m, Verschiebung), Mikro (unter 0,3 m, Normalen und echte Streu).
- **Displacement-Stärke durch die Z-Skalierung teilen** (bei 64 also 64-mal kleiner) und mit einer Konstante eichen: 1,0 bei Magnitude 1 hebt um Z-Skalierung in cm.
- **Kollision, Raytracing und Landscape Grass kennen die Verschiebung nicht.** Hub klein halten (unter 10 bis 12 cm), überwiegend nach oben, dieselbe Höhe beim Aufsetzen mitrechnen.
- **Custom-HLSL unter Nanite:** `PIXELSHADER` ist 0, `COMPUTE_SHADED` 1; im Displacement nur `SampleLevel` mit fester Mip; Weltposition ohne Verschiebung nehmen.
- **Bodenstreu weltweit:** Landscape Grass Types statt gespeicherter Instanzen (5·10⁸ Instanzen wären 64 GB).
- **`GrassDensity` zählt je 100 m²:** 1 Teil/m² = 100.
- **Ringe:** Kleinteile 18/m² bis 30 m, Moos und Gras 5/m² bis 70 m, Zwergsträucher 1,5/m² bis 140 m.
- **Schatten sind der teuerste Posten:** Kleinteile nur mit Contact Shadow; `ShadowCacheInvalidationBehavior=Rigid` nur für starre Objekte ohne WPO/Wind — bewegte Bäume brauchen `AUTO` (sonst springende Schatten) oder WPO-Abschaltdistanz (berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 13).
- **Große Landscape-Komponenten:** `grass.MaxInstancesPerComponent=16384`; `grass.GrassMap.UseAsyncFetch=0` belassen (Absturz bei `1`, 5.7–5.9.0, `LandscapeGrassMapsBuilder.cpp:70,443`, nicht im Spiel getestet).
- **Massenbäume:** alle `InstancedSkinnedMeshComponent` mit demselben `DynamicWindData` und möglichst wenige Bauteile, sonst läuft der 22-Bit-Skinning-Puffer voll. Bei AnimBank-Wind wiederholte globale Renderstate-Neuaufbauten meiden (Pufferleck `AnimBankTransformProvider.cpp:219`, 5.8–5.9.0, nicht im Spiel getestet).
- **Gegen Kachelung:** Hex-Mischung, 2 bis 3 Scans je Bodenart, 5 Varianten je Streuteil, Häufung statt Gleichverteilung.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-waldboden-und-vegetation-schweden.md` (Mengen je m²), `unreal-weltbau-leistung-und-stabilitaet.md`, `spielfigur-unreal.md` (Kollisionsteppich).
Volltext: `unreal-boden-streu-und-wald.md`
- Ufersteine in Gruppen mit langen Lücken, nie als Kranz; gleiche Steine auch im Inneren. Kleine Inseln brauchen denselben Unterwuchs wie große.
- Angespültes liegt flach (eigene Modelle, 5 Bodenpunkte). Asche ist flach und flockig, keine Kuppel. Wimpel: Wellen wandern zur Spitze, Blau oben.
