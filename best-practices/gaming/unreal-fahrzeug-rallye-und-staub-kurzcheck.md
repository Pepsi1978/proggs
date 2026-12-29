# Kurzcheck: Unreal: Auto auf Schotter, Rallye-Fahrgefühl, Staubfahne, Rückspiegel (Stand 25.12.2026 17:52)
- **Fahrwerk selbst rechnen** (reines C++, ohne Editor prüfbar), Bodenhöhe als Funktion statt Strahlen, Chaos nur für Zusammenstöße. Chaos Vehicle und Modular Vehicles sind in 5.9 experimentell.
- **Loser Belag:** Reifenkurve ohne Maximum (`s/sqrt(1+s²)`) plus Pflugterm; Asphalt mit Maximum bei bezogenem Schlupf 1. Längs- und Querschlupf immer kombinieren, Einlauflänge nicht vergessen.
- **Masse direkt setzen:** aus der Dichte gerechnet werden 1 380 kg zu rund 226 kg.
- **Physiktakt fest** (1/120), er gilt projektweit.
- **Schotterstraße hat drei Beläge:** glatte Spuren, loser Grat in der Mitte, loser Rand. Je Rad aus dem Abstand zur Straßenmitte bestimmen.
- **Waschbrett:** Wellenlänge 0,7 m, 1 bis 2,5 cm hoch, vor Kurven und an Steigungen.
- **Staubfahne:** Gauß-Ballen mit gerechneter Trübung, grober Anteil fällt in Sekunden, feiner steht Minuten und treibt mit dem Wind. Im Gegenlicht heller (Vorwärtsstreuung). Bei Nässe null, danach 2 bis 6 Stunden Sonne bis voll.
- **Spiegel:** drei kleine Szenenaufnahmen reihum, höchstens eine je Bild, `SCS_SceneColorHDR` (nicht `SCS_FinalColorHDR`; berichtigt 29.12.2026), Lumen aus, Nebel, Partikel und Schatten an, `bAlwaysPersistRenderingState` an. Sonst fehlen Staub und Glättung.
- **Volumetric Fog endet ab Werk bei 60 m,** lokale Nebelvolumen beginnen erst bei 10 m: beides für Staub umstellen.
- **Tempogefühl:** nahe Objekte, Klang und leicht wachsendes Blickfeld. Wackeln, Kopfnicken und Unschärfe immer abschaltbar.
- **Beifahreransagen aus der Straßengeometrie:** Klassen nach Kurvenradius, Kuppen aus dem Höhenprofil, Vorlauf 3 s.
- **Datenblattfalle:** Dasselbe Modelljahr kann zwei Bauformen haben; nach Bauform suchen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-spuren-lose-dinge-stossklang.md`, `spielkarten-koordinaten.md`, `gelaende-geodaten-und-photogrammetrie.md`, `unreal-bildqualitaet.md`.
Volltext: `unreal-fahrzeug-rallye-und-staub.md`
