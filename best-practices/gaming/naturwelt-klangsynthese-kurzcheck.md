# Kurzcheck: Naturwelt: Naturklänge rechnen statt aufnehmen (Stand 25.12.2026 15:59)
- **Naturklang = sehr viele kleine Ereignisse,** nicht ein Rauschen mit Filter. Zwei Bausteine reichen fast überall: gedämpfter Schwinger (Blase, Ast, Holz) und kurzer Rauschstoß durch einen Bandpass (Blatt, Korn, Tropfen).
- **Stärken nach Potenzgesetz ziehen** (viele leise, wenige laute). Gleich laute Ereignisse klingen sofort künstlich.
- **Wasser ist Blase:** `f = 3,26 / r` (r in m, f in Hz). 1 mm = 3,3 kHz, 8 mm = 410 Hz, 18 mm = 180 Hz.
- **Wind in Nadeln:** `f ≈ 0,2 · örtlicher Wind / Nadeldicke`, Leistung mit U⁶. Bei 5 m/s liegt die Mitte um 0,7 kHz, bei 17 m/s um 1,6 bis 2,3 kHz. Laub bleibt dagegen bei 2 bis 5 kHz stehen.
- **Regen:** Tropfenzahl aus Marshall-Palmer, Klang fällt mit 1/Abstand. Die stärksten Tropfen einzeln rechnen, den Rest als Rauschen mit demselben Spektrum.
- **Donner:** gewundener Blitzkanal, jedes Stück sendet eine kurze N-Welle. Krachen und Rollen entstehen allein aus den Ankunftszeiten.
- **Schleifen im Kreis rechnen:** jede Hüllkurve und jeder Filter läuft über das Ende in den Anfang. Dann gibt es keine Naht. Längen krumm und verschieden wählen (43 bis 84 s).
- **Keine langsamen Böen in die Schleife.** Alles unter 0,1 Hz kommt im Spiel aus dem Wettermodell, sonst laufen Ton und Bild auseinander.
- **Eine Schleife je Windstufe** (0,9 / 2,2 / 5 / 9,5 / 17 / 28 m/s), nach dem Logarithmus des Winds mit gleicher Leistung überblenden: nie mehr als zwei gleichzeitig.
- **Prüfen ohne Ohr:** Median des Spektrums gegen den physikalisch erwarteten Bereich, Naht, Störton, Spitze unter −0,9 dBTP. Das findet grobe Fehler; ob es echt klingt, entscheidet nur das Anhören.
- **Unreal:** `VirtualizationMode.RESTART` für Schleifen, `PLAY_WHEN_SILENT` behält auch stumm eine Stimme. Max Channels auf 64.
- **Nicht glaubwürdig zu rechnen:** Tierrufe. Am ehesten künstlich: naher Donner, Stammknarren, Schritte auf Holz, großer Astbruch.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-geraeusche.md` (freie Aufnahmen, Lizenzen, Untergrund unter dem Fuß), `naturwelt-wettersystem.md` (Böen, Blitze), `naturwelt-schaum-und-gischt.md` (Brecher im Bild).
Volltext: `naturwelt-klangsynthese.md`
