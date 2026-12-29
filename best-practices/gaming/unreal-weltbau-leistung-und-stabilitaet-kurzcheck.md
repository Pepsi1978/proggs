# Kurzcheck: Unreal: Weltbau-Ablauf, Leistung, Rechnernutzung und Absturzschutz (Stand 25.12.2026 15:35)
- **Reihenfolge:** Messen und Sichern → Grobform → Referenzaufbau bei neutralem Licht → Musterstück bis zur Abnahme → Skalieren → Licht und Wetter → Leistung laufend → Inhalt.
- **Teuerste Fehler:** Skalieren vor abgenommenem Musterstück, Gelände oder Uferlinie nach der Bepflanzung ändern, Straßen und Baufelder erst nach dem Wald, Tonwerte zum Kaschieren verstellen.
- **Budget 4K60 / 4K100 (GPU, ms):** Nanite 4,5/2,8 · Schatten 3,0/1,7 · Lumen 3,5/2,0 · Wasser 1,0/0,6 · Himmel und Wetter 1,2/0,7 · Hochskalieren und Nachbearbeitung 1,8/1,3 · Reserve 1,7/0,9.
- **Messen** nur im eigenen Spiel oder gepackt, feste Kamerafahrten, 95 % der Bilder unter 16,7 ms.
- **Raytracing-Szene** klein halten: Ziel unter 100.000 Instanzen, Gras ausschließen.
- **Texturbedarf:** `3840 / (2·d·tan(FOV/2))` Texel je Meter. 4K auf 2 bis 2,5 m Kachel reicht im Stehen, 8K erst unter 1 bis 1,5 m Abstand.
- **Python-Bauskripte** mit `await asyncio.sleep(0)` beginnen, Autosave aus, selbst speichern, `ScopedSlowTask` nur als `with`.
- **Zwischenspeicher auf NVMe,** nie auf SATA-QLC. Nanite-Gelände kalt 452 s, mit Cache 71 s.
- **Shader-Worker** von 16 auf 28 heben (`PercentageUnusedShaderCompilingThreads=12.5`).
- **Nanite-Landscape-Bau:** `landscape.Nanite.MaxSimultaneousMultithreadBuilds` ist in 5.9.0 wirkungslos (`LandscapeNaniteComponent.cpp:286`, berichtigt 29.12.2026); je Stück bis 30 GB, Editor vorher frisch starten und nichts Großes nebenher rechnen.
- **Lange Schritte mit Editor im Hintergrund** laufen lassen, USER-Objekte überwachen: warnen ab 3000, Neustart ab 6000.
- **Neustart-Regel:** über 40 GB privat immer, vor einem Nanite-Bau schon über 25 GB.
- **Vor jedem Speichern** `Editor.AsyncAssetCompilationFinishAll`.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`, Abschnitte 8 und 9.
Volltext: `unreal-weltbau-leistung-und-stabilitaet.md`
