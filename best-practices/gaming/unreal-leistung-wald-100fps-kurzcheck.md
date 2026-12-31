# Kurzcheck: Unreal 5.9, Bildrate im dichten Wald (Stand 30.12.2026, 21:30 Uhr)
- Mit den echten Einstellungen des Spielers messen (4K!), nie nur Full HD; zuerst Obergrenzen durch Abschalten ganzer Gruppen.
- Größte Posten hier: Spiegel +5,8 fps, Masken und Wind im Laub rund +5, Bodenverschiebung +4 bis +5 (jeweils ganz aus). Lösung: Spiegel seltener aufnehmen und weich überblenden (gemeinsame Rückansicht gemessen und verworfen), Maske und WPO ab Entfernung aus, Displacement Fade.
- Kleine sichere Gewinne: `ProjectionMethodDirectional 1` +1,4 · `DicingRate 3` +1,4 · GI-Stufe 2 +1,2 · Sonnen-Bias 0 +1,0 · Nebel 12/96 +0,6.
- Sparvorschläge für Stoffe einzeln messen: von zehn richtigen nützte einer, vier machten es langsamer.
- Bringt nichts: Baumlaub massiv statt maskiert (bei echter Geometrie), Strahlenradius, `MaxPixelsPerEdge` 1,2. Schadet: `ProjectionResolutionScale 0.75`.
- 100 fps mit Zwischenbildern = 50 echte Bilder; `t.MaxFPS` zählt gezeigte Bilder. DLAA → DLSS „Qualität“ +31 bis +37 %.
- RTX 20/30: DLSS-Modell K; 3080 ohne DLSS-Zwischenbilder; 4080 rund 0,6, 3080 rund 0,4 der 5090.
- Kein Pixel Depth Offset in Pflanzen; keine Quixel-„SimpleWind“-Netze in großen Bauteilen (bugs 51).
