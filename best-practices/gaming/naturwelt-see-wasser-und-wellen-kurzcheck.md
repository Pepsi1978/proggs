# Kurzcheck: Naturwelt: Seewasser, Wellen, Schaum, Spiegelung und Uferlinie (Stand 25.12.2026 15:35)
- **Abgenommene Farbe brauner Waldseen:** Absorption 0,0060 / 0,0078 / 0,0155 je cm, Streuung 0,00011 / 0,00014 / 0,00013, Weg mit Brechung und Streuung nach Sonnenhöhe korrigiert (Volltext, erster Abschnitt).
- **Wellen eines kleinen Sees (3 km freie Strecke):** 3 m/s: Hs 0,08 m, L 1,5 m · 6 m/s: 0,16 m, 2,4 m · 9 m/s: 0,25 m, 3,2 m · 13 m/s: 0,37 m, 4,2 m · 17 m/s: 0,51 m, 5,2 m. Größte Welle etwa 1,8 × Hs. Näherung: `Hs = 0,022·U^1,11`, `L = 0,72·U^0,74`.
- **Freie Strecke entscheidet:** Hs wächst mit der Wurzel der Strecke. Eine Bucht mit 1 km hat gut die halbe Höhe von 3 km.
- **Überhöhung fürs Spiel:** Höhe × 1,4, Länge × 1,3 wirkt lebendig, Steilheit Hs/L unter 0,12 halten.
- **Wellen brauchen Zeit:** Kräuselung folgt dem Wind in Sekunden, die volle Höhe braucht real 50 bis 90 Minuten, Abklingen ähnlich lang. Im Spiel auf ein Zehntel raffen.
- **Schaumkronen auf Seen** ab etwa 8 bis 9 m/s, Schaumstreifen ab 12 bis 17 m/s; Flächenanteil 0,3 % bei 9, 3,5 % bei 17 m/s.
- **Schilf dämpft** 4 bis 5 % der Wellenhöhe je Meter: nach 10 m bleiben 63 %, nach 30 m 25 %.
- **SLW-Koeffizienten sind 1/cm.** Brauner, klarer Waldsee mit 2 bis 3 m Sicht: Absorption 0,0060 / 0,0080 / 0,018 (Kompromiss gegen Orange) bis 0,0060 / 0,0090 / 0,034 (physikalischer), Streuung um 0,0001 bis 0,0003.
- **Zu orange?** Zuerst den Grund abdunkeln und entsättigen (10 bis 14 % Reflexion), dann erst die Absorption ändern.
- **Pflicht bei SLW:** `Opacity` = 0, Brechung `RM_PIXEL_NORMAL_OFFSET` mit 1,333, Wasserfläche nur über dem See, vier Komponentenschalter aus (Schatten, Raytracing, indirektes Licht, Distanzfeld).
- **Uferlinie:** SLW blendet die Spiegelung unter 50 cm Tiefe aus. Nässe-Verdunkelung nur über der Wasserlinie, sonst schwarzer Streifen.
- **Spiegelung ist blickabhängig:** senkrecht 2 %, bei 70° vom Lot 13 %, bei 80° 35 %. Flach gesehen ist Wasser Spiegel, steil gesehen braun.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-seegrund.md`, `naturwelt-unterwasser-schwimmen-boot-fische.md`, `naturwelt-wind-und-bewegung.md`, `naturwelt-wetter-licht-himmel.md` (Regenringe).
Volltext: `naturwelt-see-wasser-und-wellen.md`
- Wellen gleichförmig → mehr Wellen, Streuung mit der Kürze wachsend, Kämme durch Phasenrauschen krümmen, raue und glatte Flecken; Bootsrechnung identisch halten.
