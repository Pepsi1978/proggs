# Kurzcheck: Naturwelt: Unter Wasser, Schwimmen, Boot und Fische (Stand 25.12.2026 15:35)
- **Unreal kennt keine Kamera unter Wasser** bei Single Layer Water (`CameraIsUnderWater` ist fest `false`). Alles selbst bauen: ein Nachbearbeitungsmaterial plus eine Unterseite.
- **Nachbearbeitung je Bildpunkt an der Nahebene prüfen**, nicht je Kamera: So entsteht die Wasserlinie auf der Linse. Zusätzlich eine Gebietsmaske, sonst gilt jede Senke als „unter Wasser“.
- **Unterseite** als eigenes, einseitiges Unlit-Netz mit Würfelaufnahme. Snellius-Fenster: Grenzwinkel 48,6°, Öffnung 97°, Radius an der Oberfläche 1,13 × Tiefe, außerhalb Totalreflexion.
- **Dieselben Absorptions- und Streuwerte** für Oberseite, Unterseite und Unterwasserbild. Dämpfung `exp(-ext·(Blickweg + Tiefe))`.
- **Schwimmen:** eigener Bewegungsmodus mit Schwellen (waten bis 0,6 m, tief waten bis 1,3 m, darüber schwimmen, zurück unter 1,1 m) oder Wasservolumen mit Brush. Tempo 0,9 bis 1,6 m/s.
- **Auftrieb eines Schlauchboots:** Kreisabschnittsfläche je Punkt, `F = 1000·9,81·A·L`. 3-m-Packraft mit 115 kg taucht 8,5 cm ein.
- **Bootsbewegung:** Heben und Nicken 1,2 bis 1,4 s, Rollen 1,5 bis 2 s. Abdrift 3 % vom Wind, quer ±1 %.
- **Fische als Kulisse** ohne Spielcode: instanzierte Netze, Bahn und Körperwelle im World Position Offset, Verschiebungsgrenze am Material setzen.
- **Sichtweite im Braunwasser** waagerecht nur 2,5 bis 4 m, Instanzen ab 12 bis 15 m ausblenden.
- **Größtes Leistungsrisiko** ist die Würfelaufnahme (einmalig 10 bis 40 ms): selten und klein aufnehmen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-see-wasser-und-wellen.md`, `naturwelt-seegrund.md`, `spielfigur-unreal.md`.
Volltext: `naturwelt-unterwasser-schwimmen-boot-fische.md`
