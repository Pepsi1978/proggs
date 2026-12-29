# Kurzcheck: Ruhiges, weiches und scharfes Bild in Unreal 5.9 (Stand 25.12.2026)
- **Nur eingeschwungene Bilder beurteilen:** `CaptureEditorViewport` mit Kameravorgabe zeichnet genau ein Bild ohne Verlauf (hart, körnig). Kamera setzen, 1,5 bis 3 s warten, ohne Vorgabe aufnehmen. Im Spiel `-AgentCapture` mit `-AgentCaptureFrames`.
- **4K-Spiel rechnet ohne Vorgabe mit 50 %** (1080p). `r.ScreenPercentage=66.7` ist auf einer RTX 5090 ein guter Mittelweg; danach neu messen.
- **TSR in Episch ist fast ausgereizt.** `ThinGeometryDetection` nicht von Hand setzen, mit Nanite Foliage läuft sie schon. Versuch: `Flickering.Period=3`.
- **Gerechnete Wellennormalen** mit `ddx`/`ddy` längs der Wellenrichtung filtern, entfallene Varianz in Rauheit wandeln, Rauheitsdeckel nicht unter 0,45 bis 0,5. Sonst Zebrastreifen in der Ferne.
- **Material mit bewegtem Muster** nur nach Gegenprobe als „Has Pixel Animation“ markieren: für Wasser verworfen, weil `HistoryRelaxationWeight = 0` Wellenflimmern verstärkt (berichtigt 29.12.2026, Quelltext 5.9.0: TSRDetectThinGeometry.usf:571-572).
- **Dünne Wolkenschicht:** `r.VolumetricCloud.DistanceToSampleMaxCount` 15 auf 4.
- **Dichter Wald:** `r.Shadow.Virtual.MaxPhysicalPages` 4096 auf 12288 (rund 1,5 GiB) oder `ResolutionLodBiasDirectional` anheben.
- **DLSS:** Stand 29.12.2026 weiter kein finales Plugin für 5.9.0 (nur Preview-2-Beta 8.9.1, lässt sich aber aus den mitgelieferten Quellen für 5.9.0 bauen; berichtigt 29.12.2026, Abgleich `unreal-weltbau-leistung-und-stabilitaet.md`).
- **`pause` friert Verläufe ein:** Flimmern so nie messen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Volltext: `unreal-bildqualitaet.md`
