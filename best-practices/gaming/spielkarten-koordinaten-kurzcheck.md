# Kurzcheck: Spielkarten-Koordinaten (Stand 07.12.2026, MW4 DMZ Hajin)
- Zuerst die offizielle Schreibweise klären („Hajin“). Textquellen liefern nur Rasterfelder mit ±1 Feld Abweichung.
- Genaue Positionen holst du aus den Fan-Karten: dmzmap.com (`"map":{x,y}` in %, curl geht) und metaradar.gg (`__next_f` mit x/y/grid; curl liefert 403, deshalb über den Browser).
- Das Raster per Scan kalibrieren, bis alle Rasterangaben stimmen. Hajin: X = 39·x%, Y = 680 + 28,5·y% (400 je Feld) → 138/138.
- Das Spielbild nie einbauen; stattdessen kann der Nutzer einen eigenen Screenshot laden und mit 2 Punkten ausrichten.
- Vor dem Commit läuft das Prüfskript: Marker auf Land, eindeutige IDs, gültige Verweise.
- Offizielle Activision-Kartendaten (4096er-Pixel = metaradar-Raum) haben nur Punkte; Gefahrenzonen gibt es nirgends als Polygon – Reaktorzone aus den offiziellen Kacheln messen, Grid/Chang-san nur aus der Tac-Map.
Volltext: `spielkarten-koordinaten.md`
