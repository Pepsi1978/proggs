# Kurzcheck: Zwischenbilder (Frame Generation) für NVIDIA, AMD und Intel in Unreal 5
Stand 01.01.2027, 21:21 Uhr · Volltext: frame-generation-alle-karten.md · Fehler: bugs/gaming/frame-generation-alle-karten.md
- **RTX 20 und 30 können KEINE DLSS-Zwischenbilder,** aber offiziell 2x über Intel XeSS-FG (empfohlen ab RTX 3000) und AMD FSR-FG (ab RTX 20, empfohlen ab RTX 30). 3x und mehr dort nur inoffiziell.
- **Mehr als 2x:** RTX 50 (3x bis 6x, Dynamisch), Intel Arc und Core-Ultra-Arc-Grafik (3x, 4x). AMD bisher überall nur 2x.
- **Pro Spielstart genau EIN Anbieter** an der Bildkette (Swapchain). Wechsel der Technik = Neustart, dem Spieler klar sagen.
- **Menü aus Abfragen füllen,** nie aus dem Kartennamen. Aus bei Menü, Karte, Laden, Pause, Auflösungs- und Fensterwechsel.
- **Basis:** 40 echte fps mindestens, 60 empfohlen. Zwischenbilder kosten selbst Zeit und Speicher (4K rund 725 MB bei DLSS): Ziele MIT eingeschalteten Zwischenbildern nachmessen, echte und gezeigte fps getrennt nennen.
- **Unreal 5.9 (01.01.2027):** XeSS-Plugin 3.2.2 ja · DLSS nur Beta 8.9.1 · FSR-Plugin 4.1.2 nur bis 5.8.
