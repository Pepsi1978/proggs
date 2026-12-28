# Kurzcheck: Naturwelt: Tageszeit, Licht, Himmel, Wolken, Nebel und Regen (Stand 25.12.2026 15:35)
- **Sonne immer 120.000 Lux** außerhalb der Luft, ohne Farbtemperatur. Atmosphäre dämpft und färbt selbst, der Horizont schaltet die Sonne ab. Nie auf 0 Lux setzen, sonst wird die Dämmerung schwarz.
- **Wetter dimmt nie die Sonne**, das tun Wolkenschatten, Himmelslicht und Nebel. Himmelslicht 1,0 mit Echtzeit-Aufnahme.
- **Prüfziel:** `EV100 = log2(E / π)`. Mittag 94.000 lx = EV 15, Sonnenhöhe 4° 3.500 lx = EV 10, Untergang 450 lx = EV 7, Mittsommernacht 0,5 lx = EV −2,6.
- **Bei Wolken am Mittag:** bedeckt 10.000 bis 20.000 lx, Regen 5.000 bis 12.000, Gewitter 1.000 bis 5.000.
- **Belichtung wie das Auge:** Min/Max EV −3 bis 16, hell 3, dunkel 1 Blende je s, Ausgleichskurve bis −2,2 in der Nacht, lokale Belichtung 0,70/0,65.
- **`r.EyeAdaptation.CachedLightingPreExposure 8`**: sicher ist `[Wert − 12, Wert + 8]`.
- **Höhennebel aus der Sichtweite:** `FogDensity = 43,2 / Sichtweite[m]`. 35 km = 0,0012, 2,5 km = 0,017. Bodennebel: Höhenabfall 1,0 bis 1,5.
- **Regenfall:** `v = 9,65 − 10,3·e^(−0,6·D)` m/s. Neigung `atan(0,82·U / v)`: 2-mm-Tropfen bei 6 m/s 37°.
- **Wolkenzug:** Cumulus 1,5- bis 2-mal Bodenwind, Cirrus 20 bis 40 m/s, wirkt fast stehend.
- **Übergänge versetzt:** erst Wind, dann Wolken, dann Nebel, zuletzt Regen; beim Aufklaren umgekehrt. 10 bis 20 Spielminuten je Wechsel.
- **Eine Zustandstabelle und eine Parametersammlung** für alles Wetterabhängige, von Material bis Ton.
- **Regen sichtbar machen (28.12.2026 20:47):** Tropfen sind etwa himmelshell (165°-Linse): vor Wald deutlich, vor Himmel fast unsichtbar. Farbe aus dem Himmelslicht, nie festes Weiß. Strich 10 bis 30 cm.
- **Mengen:** 10 mm/h = 20 Tropfen über 2 mm je m³ (Kasten 12×12×8 m: 23.000), rund 1.300 Aufschläge über 1 mm je m² und s.
- **Regenpartikel nach DLSS:** `Translucency Pass = After Motion Blur`; dort kein Tiefentest, Verdeckung im Material rechnen.
- **Gewitterlicht:** dickste Wolken mittags unter 200 lx; Belichtungsausgleich −1 bis −1,5 EV, sonst wirkt es wie bedeckt.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-wind-und-bewegung.md`, `naturwelt-see-wasser-und-wellen.md`, `naturwelt-geraeusche.md`. Wettersystem mit Klimadaten, Fronten, Gewitterverläufen und Böen: `naturwelt-wettersystem.md`.
Volltext: `naturwelt-wetter-licht-himmel.md`
