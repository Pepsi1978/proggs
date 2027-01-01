# Kurzcheck: Naturwelt: Wind und Bewegung von Bäumen, Sträuchern, Gras und Schilf (Stand 25.12.2026 15:35)
- **Frequenz eines Nadelbaums:** `f ≈ 0,095 + 2,66·BHD/H²` für Kiefer (BHD in cm, H in m), mit 3,43 statt 2,66 für andere Nadelbäume. 15-m-Kiefer im Bestand 0,30 Hz, 6 m 0,6 Hz, 2 m 1,6 Hz. Laubbäume mit Laub 0,3 bis 0,6 Hz, kahl etwa 1,5-mal schneller.
- **Ausschlag des Wipfels (15-m-Kiefer im Bestand):** 3 m/s 3 cm, 6 m/s 12 cm, 9 m/s 26 cm, 13 m/s 55 cm, 17 m/s 0,9 m, 22 m/s 1,6 m. Unsicherheit Faktor 2.
- **Bewegungsart:** Der Stamm folgt den Böen, er pendelt nicht in Resonanz. Schwingen um die Mittellage ±0,8-mal Mittel (Bestand), ±0,5-mal (frei). Dämpfung ζ um 0,1, Nachschwingen rund 16 s.
- **Biegelinie:** Im Bestand bleibt die untere Hälfte fast starr (18 % der Auslenkung in halber Höhe), frei stehend biegt der Baum schon weiter unten.
- **Äste und Laub:** Äste 0,6 bis 2 Hz, Nadeln und Blätter 3 bis 10 Hz. Kronen im Bestand stoßen schon bei 4,5 m/s rund 65-mal je Minute aneinander.
- **Böen:** über Wald Böenfaktor 2,0 bis 2,5, alle 5 bis 15 s ein Wirbel, Zugtempo 1,8-mal Kronenwind; über Wasser Faktor 1,3.
- **Gras in Wellen:** Wellenlänge = Zugtempo / Eigenfrequenz, bei 0,5 m Gras und 6 m/s etwa 2 m.
- **DynamicWind:** `Trunk.StiffnessCompensation 0` (sonst biegt der Stamm nur ein Zehntel), `Trunk.MaxSettlingTime 16`, Rauschtextur immer setzen, Amplitude nie 0, Wind bei jedem Spielstart neu setzen.
- **Eine Windquelle für alles:** Bäume, Gras, Wasser, Wolken, Regen und Ton lesen dasselbe Tempo und dieselbe Richtung. Zurückgelegten Weg aufsummieren, nie `Zeit × Tempo` rechnen.
- **Ferne und Kosten:** `animation_min_screen_size` 0,03 bis 0,04, ferne Bäume samt Schatten über `animation_min_screen_size` ruhen lassen (`Rigid` wirkt bei Skelettbäumen in 5.9 NICHT), Gras mit WPO-Abschaltweite 25 bis 50 m. Ziel für den ganzen Wind höchstens 4 ms.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-see-wasser-und-wellen.md` (Wellen nach Wind), `naturwelt-wetter-licht-himmel.md` (Wolkenzug, Regenwinkel), `unreal-boden-streu-und-wald.md` (Massenbäume).
Volltext: `naturwelt-wind-und-bewegung.md`
