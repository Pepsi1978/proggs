# Kurzcheck: Ferne und Kameraeffekte in Unreal 5.9 (Stand 25.12.2026 20:44)

- Zuerst Bestand prüfen (alle Weltteile geladen? Baumzahl gegen Plan?), dann Dunst, dann Kanten.
- Luftperspektive: `aerial_pespective_view_distance_scale` 1,8 staffelt die Ferne blau, ohne den Himmel zu ändern; mehr Höhennebel hilft auf 4 km wenig.
- Fernwald: Höhen streuen (0,6 bis 1,3), Altersflecken von 1 bis 4 ha, wenige Überhälter. Gleich hohe Kronen verraten das Spiel.
- Bodenrauschen feiner als ein Bildpunkt nach Pixelgröße ausblenden, sonst krisselt der Hang; große Flecken (40 m, 220 m) dazu.
- Nanite „Preserve Area“ nur für Laub, nie für Häuser (sonst kastig in der Ferne).
- Lumen-Sichtweite steht auf 200 m; 800 m testen und Kosten messen.
- Kamera: Vignette 0,25, Bloom 0,4, Linsenschein höchstens 0,2, Filmkorn und Farbsaum aus, keine Tiefenschärfe in der Landschaft. Jeder Effekt einzeln abschaltbar, am besten über ein eigenes Post-Process-Volume statt Konsolenvariablen.
- DLSS für 5.9 gab es im Dezember 2026 nur als Beta für die Vorschau: TSR nehmen. Reflex liegt der Engine bei.
Volltext: `unreal-fernsicht-und-kameraeffekte.md`
