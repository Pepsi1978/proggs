# Kurzcheck: Unreal: Kameradrohne und Videoaufnahme aus dem Spiel (Stand 27.12.2026 11:39)
- **Volles Bild:** die Hauptkamera an die Drohne hängen, keine kleinere Zwischenbildfläche.
- **Ausweichen:** nur das Tempo zum Hindernis hin begrenzen (`sqrt(2*a*(d-d_min))`), Quertempo behalten, Ausweichseite 1 s halten.
- **Glätten** mit kritisch gedämpfter Feder, nie mit festem `Lerp` je Bild.
- **Zoom** über die Brennweite, waagrechter Winkel `2*atan(18/f)`; Hersteller nennen den diagonalen.
- **Rotor** ab niedriger Drehzahl auf durchsichtige Scheibe überblenden.
- **Freiheit:** hohe Grenze, ganze Karte, weicher Weltrand.
- **Video:** Scene View Extension → D3D11 → NV12 → Sink Writer mit Hardware-Schalter → fragmentiertes MP4 → umpacken. Auf den Spielviewport filtern.
- **Kein eigener Global Shader** im normalen Spielmodul.

Volltext: `unreal-drohne-und-spielaufnahme.md`. Fallen: `bugs/gaming/unreal-engine.md`, Abschnitt 28.
