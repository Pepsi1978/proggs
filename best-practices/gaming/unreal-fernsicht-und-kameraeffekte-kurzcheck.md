# Kurzcheck: Ferne und Kameraeffekte in Unreal 5.9 (Stand 28.12.2026)

- Zuerst Bestand prüfen (alle Weltteile geladen? Baumzahl gegen Plan?), dann Dunst, dann Kanten.
- Luftperspektive: `aerial_pespective_view_distance_scale` 1,8 staffelt die Ferne blau, ohne den Himmel zu ändern; mehr Höhennebel hilft auf 4 km wenig.
- Fernwald: Höhen streuen (0,6 bis 1,3), Altersflecken von 1 bis 4 ha, wenige Überhälter. Gleich hohe Kronen verraten das Spiel.
- Bodenrauschen feiner als ein Bildpunkt nach Pixelgröße ausblenden, sonst krisselt der Hang; große Flecken (40 m, 220 m) dazu.
- Nanite „Preserve Area“ nur für Laub, nie für Häuser (sonst kastig in der Ferne).
- Lumen-Sichtweite steht auf 200 m; 800 m testen und Kosten messen.
- Kamera: Vignette 0,25, Bloom 0,4, Linsenschein höchstens 0,2, Filmkorn und Farbsaum aus, keine Tiefenschärfe in der Landschaft. Jeder Effekt einzeln abschaltbar, am besten über ein eigenes Post-Process-Volume statt Konsolenvariablen.
- DLSS für 5.9: Stand 29.12.2026 weiter nur Preview-2-Beta 8.9.1 (kein finales 5.9.0-Plugin, lässt sich aber aus den mitgelieferten Quellen bauen, s. `unreal-weltbau-leistung-und-stabilitaet.md`; berichtigt 29.12.2026), sonst TSR nehmen. Reflex liegt der Engine bei.
- Tiefenunschärfe (Abschnitt 8): in Dioptrien rechnen und glätten, `r.DOF.Recombine.Quality` nie 0, `r.DepthOfFieldQuality` ist nur ein Schalter, `r.Translucency.AutoBeforeDOF -1` bei wechselndem Fokus. Beim Fahren Straße, Instrumente und Spiegel scharf; zu Fuß und Fahren getrennt einstellbar, echtes „Aus“.
Volltext: `unreal-fernsicht-und-kameraeffekte.md`
