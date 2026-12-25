# Kurzcheck: Naturwelt: Schaum und Gischt auf Seen und an Ufern (Stand 25.12.2026 15:59)
- **Schaum braucht eine Vorgeschichte.** Nur die Front läuft mit der Welle (0,8 × c). Der Restschaum bleibt am Ort liegen, reißt zum Netz auf und ist nach 5 bis 8 s weg. Schaum, der nur am jetzigen Kamm hängt, sieht aufgemalt aus.
- **Ohne Render Target:** Sind die Wellen analytisch, rechnet das Material für jeden Bildpunkt `J(x, t − τ)` an 20 früheren Zeitpunkten (−0,15 bis 5,55 s). Ortsfest, deterministisch, für den ganzen See.
- **Muster verankern:** Texturkoordinate = Ruhelage des Wasserteilchens minus langsame Drift (0,25 m/s mit dem Wind). Nie mit der Phasengeschwindigkeit schieben, nie `Zeit × Wind`.
- **Rang-Textur:** Werte gleichverteilt 0 bis 1, dann deckt `wert > 1 − c` genau den Anteil c. Altern heißt nur c senken, die Löcher wachsen von selbst.
- **Fern auf die Deckung selbst überblenden** (Pixelgröße 0,15 bis 0,6 m), sonst kippt die Schwelle durch die Mip-Mittelung auf alles oder nichts.
- **Farbe nie reinweiß:** Albedo 0,55 frisch, 0,33 alt, leicht warm (1 / 0,98 / 0,93). Alter Schaum ist durchscheinend.
- **Lebensdauer (Fläche auf 1/e):** Süßwasser 2,5 s, Salzwasser 3,9 s, humusreicher See 2,6 bis 3,5 s.
- **Flächenanteil auf einem kleinen See:** 7 m/s 0,15 %, 10 m/s 0,7 %, 14 m/s 1,8 %, 18 m/s 3,5 %, 25 m/s 8 %. Schwelle numerisch darauf eichen.
- **Uferschaum = Tiefenzone × Ankunft eines hohen Kamms × Windoffenheit.** Tiefe allein ergibt eine weiße Höhenlinie um jeden Stein.
- **Keine Windstreifen auf kleinen Seen:** kein Beleg gefunden. Wenn gewünscht, erst ab 17 bis 20 m/s und nur als Dichteschwankung des alten Schaums.
- **Gischt am Fels:** ein Netz aus Quadraten je Uferpunkt, Zeitpunkt und Flug rechnet der Vertex-Shader aus demselben Seegang. Kein Niagara nötig.
- **SLW:** `Opacity` ist genau die Schaumdeckung (0 = Wasser). Unter frischem Schaum die Streuung bis 41-fach anheben (helle Blasenfahne).

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-see-wasser-und-wellen.md` (Wellenhöhen, Wassermaterial), `naturwelt-wind-und-bewegung.md`, `naturwelt-klangsynthese.md` (Brandung, Gischt als Ton), `naturwelt-wettersystem.md` (Windverlauf).
Volltext: `naturwelt-schaum-und-gischt.md`
