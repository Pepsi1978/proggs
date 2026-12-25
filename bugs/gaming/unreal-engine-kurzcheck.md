# Kurzcheck: Bugs Unreal Engine 5.8/5.9 (Stand 25.12.2026 10:22)
- Nur Core Components installiert → Launcher zu alt (< 0.132.0), Komponenten nachwählen.
- MCP ohne Werkzeuge → All Toolsets aktivieren, neu starten. HTTP 502 → Editor abgestürzt. Nach Editorneustart neu verbinden, Port kann kurz belegt sein.
- `save_assets` meldet Erfolg, speichert aber nichts → PIE läuft oder Paket nicht dirty; stoppen, speichern, zurücklesen.
- Undo leert PCG-Parameter je Instanz (5.8.4, laut Forum in 5.9 behoben). `set_editor_property` auf PCG-Parameter scheitert → `PCGGraphParametersHelpers`.
- PVE/Megaplants: Absturz im gepackten Build (5.8.x), Stand in 5.9 offen → früh paketieren und testen.
- Heightmap treppig → PNG war 8 Bit (`-ot UInt16`). Seen sind im Geländemodell flach, Grund selbst erzeugen.
- Epic-Plugin 3.1.1: SessionStart-Hook läuft unter Windows außerhalb von UE-Projekten ins Timeout.
- Rechteckige Bodenflächen im Material → frac-Hash im Rauschen, ganzzahligen Hash nehmen (selbst erlebt).
- Objekte schweben → Bodenstrahl trifft eigene Felsen; ignorieren und über die Grundfläche messen.
- Zeitlimit beim MCP-Aufruf bricht den Lauf im Editor nicht ab → nie blind wiederholen, sonst doppelte Instanzen.
- Fab-Importe erst nach `save_dirty_packages` auf der Platte.
- Megaplants in Massen → `InstancedSkinnedMeshComponent.add_instances`, nicht Foliage.
- Nanite am großen Landscape stürzt mit vollem Speicher ab → `landscape.Nanite.MaxSimultaneousMultithreadBuilds` begrenzen, reservierten Speicher überwachen.
- Skinning-Puffer voll bei Massenbäumen → gemeinsamer Transform Provider (`DynamicWindData`).
- `GrassDensity` ist je 100 m²; Grass und Kollision kennen Nanite-Displacement nicht.
- Graues Schachbrett statt Material → Übersetzungsfehler, oft doppelte Eingangsnamen; mit `get_statistics` prüfen.
- Boden streifig bei Displacement → Ableitungen analytisch rechnen, Bodentexturen `never_stream`.
Volltext: `unreal-engine.md`
