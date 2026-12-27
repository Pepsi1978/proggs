# Best Practices: Rechner beim Entwickeln mit Unreal 5.9 auslasten

**Stand:** 26.12.2026 · **Anker:** Unreal Engine 5.9.0, Windows 11, RTX 5090, i9-13900K · Volltext mit allen Quellen: `E:/SchwedischerSee/Recherche/rechner-auslasten-unreal.md`

## Kurzcheck
1. **Fast alles beim Bauen ist Prozessorarbeit** und bleibt es: Shader übersetzen, C++, Nanite-Aufbau, Abstandsfelder, Texturkompression (Oodle). Einen Weg auf die Grafikkarte gibt es dafür in 5.9 nicht. Eine ruhige Karte beim Bauen ist also kein Fehler. (Quelltext der Engine, offiziell)
2. **Auf der Karte laufen** Zeichnen, Graskarten, Lumen, Path Tracer, Movie Render Graph, PCG auf der GPU (nur Laufzeitstreu, nicht gebacken).
3. **GPU Lightmass bringt mit Lumen nichts** (vorberechnetes Licht ist dann abgeschaltet). https://dev.epicgames.com/documentation/unreal-engine/gpu-lightmass-global-illumination-in-unreal-engine
4. **Offener Editor zieht volle Leistung:** Mit einer großen Welt zeichnet er ununterbrochen. Gemessen 300 W; mit `t.MaxFPS 5` im Leerlauf 69 bis 73 W. Umschalten per Slate-Rückruf in Python: volle Fahrt, wenn das Editorfenster vorn ist oder ein Skript arbeitet, sonst sparen. Skripte mit `await asyncio.sleep(0)` laufen im Sparbetrieb sehr langsam, deshalb vorher hochschalten. (selbst gemessen)
5. **Bild- und Leistungstests** nacheinander bei geschlossenem Editor, viele Kameras in einem Lauf.
6. **Derived Data Cache auf die schnellste Platte.** Nanite-Gelände kalt 452 s, warm 71 s. (selbst gemessen)
7. **Ein C++-Bau zugleich**; Vorgabe ist die Zahl der physischen Kerne, mehr bringt laut Quelltext wenig. `bUseBackgroundCompiling` gibt es in 5.9 nicht mehr.
8. **PCIe:** 5.0 x4 kostet in Unreal rund 1 %, 4.0 x4 rund 7 %, 3.0 x4 rund 10 % (Puget Systems, extern). Zum Streaming großer Welten fehlt eine Messung.

## Offen
- **Vor jedem Umzugsrat die Verknüpfung prüfen:** Ein Ordner auf einem langsamen Laufwerk kann ein Verweis (Junction) auf ein schnelles sein. Der Laufwerksbuchstabe sagt nichts; `(Get-Item <Ordner>).LinkType` und ein ungepuffertes Lesemaß schon (selbst erlebt, 26.12.2026: 4489 MB/s auf einer vermeintlichen SATA-Platte).
- UBA für Shader auf einem einzelnen Rechner: Nutzen nicht belegt.

## Nachtrag 27.12.2026 13:28: Warteschlange für viele Helfer [selbst erlebt]
- **Erst messen, was bremst.** Prozessor nur 20 % bei 70 wartenden Läufen: Schuld war eine volle SATA-Platte (Warteschlange 14, 42 MB/s). Mehr Rechenplätze machten es langsamer. Zwischenergebnisse auf eine NVMe-Platte legen.
- **Absoluter Vorrang für viele hungert den Rest aus:** Nach zwei Stunden standen zwölf Namen auf der Liste, alle übrigen verfielen. Besser: nur der laufende Einbau geht immer vor, andere bekommen einen festen Vorsprung (40 Minuten).
- **Nie innerhalb eines Rechenplatzes auf andere Läufe warten.** Ein Skript belegte so 15 Minuten einen Platz bei einer Sekunde Rechenzeit. Abhängige Schritte in eine Kette.
- **Wartezeit an die Schlange anpassen:** 50 Minuten waren zu kurz, verfallene Läufe stellten sich hinten neu an.
