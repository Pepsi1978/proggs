# Kurzcheck: Unreal: per Skript regelbare Welt (PCG, Landscape Edit Layers, Himmel, Rücknahme) (Stand 25.12.2026 15:35)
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
Volltext: `unreal-regelbare-welt.md`
