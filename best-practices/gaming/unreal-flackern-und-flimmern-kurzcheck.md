# Kurzcheck: Flackern und Helligkeitspumpen in Unreal 5.4 bis 5.9 (Stand 28.12.2026)

- Erst trennen: Aufzeichnung gegen Monitor (VRR auf OLED/VA), Zwischenbilder aus, Belichtung fest, Welt anhalten, Show-Schalter einzeln.
- Pumpen: Belichtungsgrenzen eng oder Zielwert im Code bremsen (Min = Max hat keine Trägheit). `show VisualizeHDR`.
- Gewitter: Blitze selten (höchstens 3 je Sekunde), ohne Schatten und indirektes Licht, Option zum Abschwächen. Himmelslicht-Echtzeitaufnahme läuft über viele Bilder (`FreezeAfterCycles 2` als Probe). Wolkenschattenkarte hat ab Werk keine zeitliche Glättung; blitzt die Sonne im ganzen Bild, eigenen Zufallsversatz im Wolkenstoff bei `SHADER_SHADOW_PS` abschalten (bugs 82, bewiesen).
- Schatten: Seitenvorrat (`r.Shadow.Virtual.Stats 1`), Sonne ab 5.7 `UseReceiverMaskDirectional 0`, `Clipmap.ZRangeScale 100`, Contact Shadows prüfen, Sonne stetig oder selten drehen (`ResolutionLodBiasDirectionalMoving` existiert regulär, `VirtualShadowMapClipmap.cpp:50-56`). Bei Streiflicht-Leck in Innenräume `r.Shadow.Virtual.ScreenRayLength 0` prüfen (Quelltext 5.9.0, nicht im Spiel getestet).
- Lumen: bei buntem Neon-Flackern unter GPU-Volllast `r.LumenScene.Lighting.AsyncCompute 0` (`LumenSceneLighting.cpp:66-71`), bei Außenlicht-Leck durch massive Wände `r.Lumen.RadianceCache.SpatialFilterProbes 0` (`LumenRadianceCache.cpp:47-52`; beides 5.9.0-Quelltext, nicht im Spiel getestet).
- Lampen (Spot/Punkt) über WPO-Bäumen verwerfen den ganzen Schattenspeicher (UE-349990): Scheinwerfer ohne Schatten.
- Kanten: `show VisualizeReprojection`; verschobene Instanzen brauchen Vorbild-Transformationen. In 5.9.0 schreiben WPO-Netze nach Kartenladen teils keine Velocity (`PrimitiveSceneProxy.cpp:568-627`, nicht im Spiel getestet) → `r.Velocity.ForceOutput 1` oder Renderstate neu bauen. „Has Pixel Animation“ am Wasser wegen fehlender History-Relaxation meiden (`TSRDetectThinGeometry.usf:571-572`, berichtigt 29.12.2026).
- DLSS-G mit HDR: nur HDR10 (`r.HDR.Display.OutputDevice` 3 oder 4), scRGB wird nicht unterstützt.
- Effekt-Materialien, die Tiefe lesen, vor die zeitliche Glättung legen.

Volltext: `unreal-flackern-und-flimmern.md`
