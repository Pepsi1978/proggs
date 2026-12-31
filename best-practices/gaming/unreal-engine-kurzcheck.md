# Kurzcheck: Unreal Engine 5.9 (Stand 25.12.2026 14:38)
- Vor der Installation Launcher ≥ 0.132.0, sonst fehlen Komponenten. C++: VS 2026 mit MSVC 14.50, nicht 14.51.
- MCP: `AllToolsets` und `ModelContextProtocol` sind in 5.9.0 ab Werk an (`AllToolsets.uplugin:11`, berichtigt 29.12.2026); Editor zuerst, dann Claude Code; Aufrufe nacheinander; kein PIE beim Ändern und Speichern; nur 127.0.0.1.
- PCG aus Python nur über `ExecuteGraphInstance`, asynchron abwarten, `Error`/`Value` prüfen. Je Thema ein PCG-Volume.
- Stabile Dichte [ABL]: fest sampeln, dann nach Positions-Zufallswert filtern.
- Hügel in eigenen Edit Layer, Stärke über Layer-Alpha. Heightmap UInt16, Z-Scale = Spanne (m) × 100 / 512.
- Rücknahme über Parameterdatei mit Verlauf, nicht allein über Editor-Undo. Level Snapshots erfassen kein Landscape.
- Fab nur über Unreal MCP oder Agent API, NoAI-Kennzeichen prüfen, Rohdateien nie in ein öffentliches Repo.
- Python über MCP: für Massenbau erste Anweisung `await asyncio.sleep(0)` (sonst Undo-Speicher über 90 GB; `ScopedEditorTransaction` nur für winzige Einzeländerungen, `python_scripting.py:814-828`, berichtigt 29.12.2026); Autosave aus; DDC/Zen auf NVMe; Shader-Worker auf 28 (Volltext Abschnitt 9).
- Erst Musterstück abnehmen, dann skalieren; schwere Rechnung mit numba außerhalb des Editors.
Volltext: `unreal-engine.md`
- Naturboden: eine durchgehende Fläche mit Nanite-Displacement statt aneinandergelegter Scans; Relief beim Aufsetzen mitrechnen (Volltext Abschnitt 8).
- Megaplants in Massen: gemeinsames `DynamicWindData`, große Zellen. Weltweite Streu: Landscape Grass Types.
- Absturzsicher bauen: Wächter für USER-Objekte und Speicher, Ausgänge und Shading Model im Material zuletzt, unveränderte Karten nicht neu einlesen (Volltext Abschnitt 10).
- Himmel: Sonne konstant 120.000 lx, Wetter nur über Wolken und Nebel; eine Windquelle für alles.
- Lizenzen: Engine und eigener Code dürfen seit 30.10.2026 fürs KI-Training genutzt werden, Fab-Rohdateien, NoAI-Inhalte und Sonniss-Klänge nicht (Volltext, letzter Abschnitt).
