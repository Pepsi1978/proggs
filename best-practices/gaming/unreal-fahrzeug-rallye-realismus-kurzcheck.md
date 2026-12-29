# Kurzcheck: Autos, Rallye, Schotter in Unreal 5.9 (Stand 25.12.2026 20:40)

- Lack ohne Substrate: `r.ClearCoatNormal=1`, Orangenhaut auf Normale, Flitter auf `ClearCoatBottomNormal`.
- Glas und Lack: `r.Lumen.TranslucencyReflections.FrontLayer.EnableForProject=1`, `r.Lumen.HardwareRayTracing.LightingMode=2` (Kosten messen).
- Schotter: höchstens 15 % der Steine über 16 mm. Raster 3,4 / 2,0 / 1,1 cm; Verschiebung zeigt 2-cm-Steine nur bis rund 4 m, danach Normale und Farbe.
- Fahrspuren 3 bis 5 cm tief, glatt und fest; loser Splitt auf Mittelgrat und Rand.
- Tastatur: Gegenlenken 1,8-mal schneller; Gas und Bremse zugleich = Bremse 35 % (nur ohne ESP).
- Loser Belag: größte Seitenkraft erst um 16 Grad Schräglauf, danach kaum Abfall; Schotter zu Asphalt 0,67.
- Klang: Rollgeräusch v^1,5, Wind v^3 (unbelegte Faustregel, vgl. v^2 in `unreal-fahrzeug-rallye-und-staub.md` — am Klang prüfen; berichtigt 29.12.2026), Steintreffer im Radkasten als eigene Schicht (0,5 × m/s × Steine je Sekunde), außen Echo vom Waldrand 40 bis 60 ms bei −20 dB.
Volltext: `unreal-fahrzeug-rallye-realismus.md`
- Motorklang-Quellen: Sonniss GDC (frei, ohne Nennung, nie ins öffentliche Git), Freesound nur CC0/BY; BBC und REV nicht frei kommerziell.
- Vierzylinder: f = U/min ÷ 30; Schalten als eigene Schicht, nicht in den Drehzahlrampen.
