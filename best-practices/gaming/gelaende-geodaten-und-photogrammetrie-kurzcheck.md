# Kurzcheck: Gelände aus Geodaten und Luftbildern für Unreal (Stand 25.12.2026 15:35)
- **Zählt nur die Form, zuerst amtliche Höhendaten.** Schweden: Lantmäteriet 1-m-Geländemodell, CC BY 4.0, auch kommerziell. Suche ohne Konto, Download mit Geotorget-Konto. Deutschland: DGM1 der Länder.
- **Photogrammetrie lohnt** nur für Details unter 1 m, den heutigen Zustand oder Bäume und Bauten als Volumen.
- **Z-Skalierung** = Höhenspanne in m × 100 / 512. Pixelwert `round((h − zmin)/(zmax − zmin)·65535)`, Actor-Z = Mitte der Spanne in cm.
- **PNG immer 16 Bit** (`-ot UInt16`), sonst Treppenstufen. Bis zum letzten Schritt in Float32 rechnen.
- **Seen haben im Geländemodell keinen Grund.** Selbst schneiden, siehe `naturwelt-seegrund.md`. zmin unter den tiefsten Grund legen.
- **Seespiegel messen:** häufigster Rasterwert der Wasserfläche, nicht aus Karten übernehmen.
- **NoData −9999 vor dem Skalieren füllen.** EPSG:3006 ist Nord/Ost, Achsreihenfolge festlegen.
- **Bruchlinien-Paket** (`_brytgeometri.gpkg`) liefert die passende Uferlinie mit konstanter Seehöhe.
- **Luftvideo:** 70 bis 80 % Überlappung, in jedem Bild mindestens 25 % Land, unscharfe Bilder vorher aussortieren, GPS aus der SRT als Flight Log.
- **Credits von Anfang an führen,** je Datensatz die Bedingungen lesen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`, Abschnitte 4 und 5. Verwandt: `unreal-regelbare-welt.md` (Edit Layers).
Volltext: `gelaende-geodaten-und-photogrammetrie.md`
