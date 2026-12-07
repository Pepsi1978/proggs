# Kurzcheck Bugs: Spielkarten-Koordinaten (Stand 07.12.2026)
- Marker stehen ein Feld daneben: nur die Koordinaten einer Quelle nehmen und gegen alle ihre Rasterangaben kalibrieren.
- metaradar.gg gibt 403 zurück: über den Browser auslesen, die Ausgabe in Häppchen unter 1.300 Zeichen.
- Marker liegen im Wasser: das Prüfskript gegen Land, See und Fluss laufen lassen und das Ufer anpassen.
- SVG-Klick kommt nicht an: `setPointerCapture` erst ab der Ziehschwelle setzen.
- `e.currentTarget` ist im späteren Callback null: das Element vorher in einer Konstante merken.
Volltext: `spielkarten-koordinaten.md`
