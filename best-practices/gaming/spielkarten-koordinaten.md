# Spielkarten-Koordinaten für eigene Kartentools (Stand 07.12.2026, MW4 DMZ Hajin, Season 1)

## Kernaussagen
1. **Offizielle Schreibweise zuerst klären.** Aus „heyjin“ wurde „Hajin“ (Hajin Exclusion Zone). Erst danach sucht man gezielt.
2. **Textquellen geben nur Rasterfelder an**, und die weichen zwischen den Seiten um ±1 Feld ab (Zeilen 1–9 gegenüber 0–9, Imjin D7 gegenüber D8, Compounds E7/G7 gegenüber E8/G8). Für genaue Marker reichen sie nicht.
3. **Echte Koordinaten stecken in den interaktiven Fan-Karten.**
   - dmzmap.com (Next.js): `self.__next_f` bzw. die Chunk-Dateien unter `/_next/static/chunks/` enthalten `"map":{"x":…,"y":…}` in Prozent des Tac-Map-Bilds (1600×1147).
   - metaradar.gg (Leaflet): `__next_f` enthält `{"id","kind","name","x","y","grid"}` in Pixeln.
   - Beide nutzen dieselben Positionen. Die Compounds passen nach einer linearen Umrechnung auf ±1 Einheit übereinander.
4. **Raster kalibrieren und nicht raten.** Gesucht werden die Parameter, bei denen alle Rasterangaben einer Quelle stimmen; ein Gitter-Scan über Offset und Skala dauert Sekunden. Ergebnis für Hajin (400 Einheiten je Feld, Spalte A = 0, Zeile r = (r−1)·400):
   - aus dmzmap-Prozent: X = 39·x%, Y = 680 + 28,5·y%
   - aus metaradar-Pixeln: X = 39·(px−758)/25,13, Y = 680 + 28,5·(py−1471)/18,01
   - Treffer: 138 von 138 Rasterangaben.
5. **Abrufweg.** metaradar.gg antwortet auf curl/urllib mit 403, dmzmap.com lässt curl zu. Für metaradar den Browser (Claude in Chrome, `javascript_tool`) nehmen und die Ergebnisse in Häppchen unter ~1.300 Zeichen ausgeben, weil die Werkzeugausgabe sonst abgeschnitten wird.
6. **Spielkarten-Bild nicht übernehmen.** Die Tac-Map ist urheberrechtlich geschützt. Die eigene App zeichnet schematisch selbst und bietet „eigenen Screenshot laden“ mit 2-Punkt-Ausrichtung (zwei Festungssymbole).
7. **Prüfskript vor dem Commit:** Jeder Marker muss auf Land liegen und nicht in einem Fluss- oder Seepolygon, IDs müssen eindeutig sein und alle Verweise (Routen, Missionen, Boss→Schlüssel) müssen aufgelöst werden. Damit fallen falsch gezeichnete Ufer sofort auf.
8. **Sicherheitsstufe je Marker:** hoch = Fan-Koordinate, mittel = Gebäude oder Feld belegt und Stelle geschätzt, niedrig = nur Feld bekannt. Schlüsseltüren nennen die Fan-Karten nur mit Feld, nie mit Koordinate.

## Offizielle Activision-Karte und Gefahrenzonen (Recherche 07.12.2026, Engine C)
- Offizielle Kartendaten: `map-vnext-server.infra-ext.activision.com/mapdata/all?mapPath=/content/atvi/callofduty/guides/web/en/modernwarfare4/dmz-maps/hajin` (Origin/Referer callofduty.com) → GeoJSON, 138 Punkte, **4096er-Pixel** = derselbe Raum wie metaradar → Welt: X = 1,5519·px − 1176,4; Y = 1,5825·py − 1647,8. Kacheln: `callofduty.com/cdn/blog/guides/maps/mw4/dmz/hajin/baselayer/v1/tiles/{z}/{x}/{y}.png` (bis z4).
- Zonen als Polygone führt **keine** Quelle. In den offiziellen Kacheln ist nur die Reaktor-Strahlungszone gezeichnet (rot innen = Schutzanzug, gelb außen = Gasmaske); Umriss per Farbsegmentierung auf ±3–10 px messbar.
- Rot schraffierte Flächen bei Chang-san (B5/B6) und The Grid (G6/G7, ~1 Zelle) zeigt nur die Tac-Map auf dmzmap.com; keine Quelle belegt eine größere Grid-Zone, kein Patch (S1 06.11., Reloaded 02.12.) änderte Zonen.
- dmzcodex „Radiation Zones“ (11 Punkte) sind unbestätigte Platzhalter („approximate reported area“) – nicht als Zonen zeichnen.

## Datenlücken (Stand 07.12.2026)
- SAM-Stellungen (8), Safes, Banken, Schlüsseltüren, Nachschub und abgestürzte Drohnen: nur Feld oder Gebäude bekannt, keine Koordinaten.
- Silo-Bunker: Felder je nach Quelle B2/D3/C4/A5/A7/A8 oder B2/D4/C4/A5/A7/B7.
