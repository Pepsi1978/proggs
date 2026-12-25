# Kurzcheck: Naturwelt: Wettersystem mit Großwetter, Fronten, Gewitter-Lebensläufen und Böen (Stand 25.12.2026 15:59)
- **Wetter ist keine Zustandsfolge,** sondern Ereignisse mit Ort, Zeit und Lebenslauf. Zufallsketten (Markow) nur für die Großwetterlage (1 bis 8 Tage), darunter Tiefs, Fronten, Schauer- und Gewitterzellen mit eigenen Kurven.
- **Nichts springt herein:** Jedes Ereignis hat Vorzeichen, Höhepunkt und Abklingen. Gewitter kündigen sich 3 bis 8 h vorher an, eine Warmfront rund 20 h.
- **Reine Funktion** aus Startwert, Spielzeit, Echtzeit und Liste der Eingriffe. Speichern, Vorspulen und Zurückspulen brauchen keinen Wetterzustand.
- **Zwei Uhren:** Lebensläufe in Spielzeit, Böen, Blitze und Donner in Echtzeit. Sonst zappelt der Wind bei einem 30-Minuten-Tag 48-mal zu schnell.
- **Wind aus dem Druckfeld:** wandernde Tiefs plus Druckrinne je Front. Winddrehung, Drucksturz und Auffrischen passen dann von selbst zusammen.
- **Gewitter in Minuten gegen die Böenfront:** −60 Amboss und ferner Donner, −20 bis −3 Stille, −3 bis +5 Böenfront (Wind in 1 bis 3 min auf 8 bis 18 m/s, 3 bis 10 K kälter), Starkregen in 4 min auf Höchstwert, +30 Abzug.
- **Böen:** 40 Kosinuswellen mit Kaimal-Spektrum plus einzelne Stöße (1 bis 4 s hinauf, 4 bis 12 s hinab). Böenfaktor 1,5 bis 1,65. Sie wandern: `Wind(x, t) = Wind(0, t − x/U)`.
- **Südwestschweden im Sommer:** Höchstwert 19 bis 22 °C, Tiefstwert 9 bis 12 °C, je Monat 75 bis 85 mm an rund 10 Tagen, 55 bis 60 % Bewölkung, 10 bis 15 Gewittertage im Sommer, Windmittel 2,5 bis 3 m/s. Sturm (24,5 m/s) kommt im Sommer praktisch nicht vor.
- **Erzwungenes Wetter** gleitet: Grundwerte weich mischen, natürliche Ereignisse ganz oder gar nicht, ein eigenes Ereignis mit vollem Lebenslauf. Zeitraffer nur für An- und Abmarsch, der Höhepunkt höchstens 2,5-fach.
- **Erst Klimazahlen prüfen, dann Bilder:** 16 simulierte Sommer gegen Normalwerte, danach Sprünge je Minute, Spektrum und Verlaufsbilder.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-wetter-licht-himmel.md` (Licht, Wolken, Nebel, Regenbild, Zustandstabelle), `naturwelt-wind-und-bewegung.md` (Bäume, DynamicWind), `naturwelt-klangsynthese.md` (Klang je Lage), `naturwelt-schaum-und-gischt.md`.
Volltext: `naturwelt-wettersystem.md`
