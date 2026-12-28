# Fahrgeräusche für Auto und Fahrrad in Spielen

Stand: 28.12.2026, 12:22. Anker: Unreal Engine 5.9.0. Herkunft: zwei Web-Recherchen und eigene Erfahrung in einem Naturwelt-Projekt. **[B]** Quelle geöffnet, **[S]** nur Suchauszug, **[A]** abgeleitet oder Arbeitswert. Kurzfassung: [fahrgeraeusche-kurzcheck.md](fahrgeraeusche-kurzcheck.md).

## 1. Maßstab für den Innenraum
| Lage | dB(A) | Bemerkung |
|---|---|---|
| 50 km/h glatter Asphalt | 57 bis 59 [B] | Reifen führen |
| 100 km/h | 65 bis 67 [B] | Rollen und Wind fast gleich |
| 130 km/h | 70 bis 71 [B] | Wind vorn |
| Vollgas, Hybrid mit Planetengetriebe | 72 bis 76 [A] | Motor führt, Ton steht fast |

Teilpegel für Antrieb, Rollen und Wind energetisch addieren und gegen den Gesamtpegel rechnen. Nur Werte derselben Messmethode mischen: Listen aus Übersee liegen rund 8 dB unter europäischen Tests [B].

## 2. Beläge innen, Abstand zu glattem Asphalt bei gleichem Tempo
| Belag | dB(A) | Schwerpunkt | Merkmal |
|---|---|---|---|
| Rauer Asphalt | +3 bis +4 [S] | 150 bis 230 Hz | Grollen, Reifenhohlraumton 200 bis 250 Hz |
| Nass | +2 bis +5 [A] | 300 bis 600 Hz | Zischen 1 bis 8 kHz |
| Feiner, fester Schotter | +5 [A] | 250 bis 450 Hz | dichtes, dumpfes Knirschen |
| Grober, loser Schotter | +9 [A], grober Steinbelag +9 bis +12 [B] | 300 bis 600 Hz | Knirschen und Prasseln, Fahrwerk poltert |
| Waldweg | +1 bis +4 [A] | 100 bis 200 Hz | weich, Stöße durch Wurzeln |
| Bohlenbrücke | +5 bis +8 [A] | 80 bis 250 Hz | Takt = Tempo durch Bohlenbreite |

Keine veröffentlichte Messung gefunden für: Steinschläge je Sekunde, loser Schotter innen, Waldweg, Gras, Holzbrücke, Fahrradreifen. Dort gelten Aufnahme und Ohr.

## 3. Aufbau der Schichten
1. Teppich je Belag, mindestens 6 bis 10 s lange Schleifen, je Tempo langsam und schnell, zufälliger Startpunkt, Überblendung mit gleicher Leistung (Sinus und Kosinus).
2. Einzelereignisse aus Weg und Radkontakt, nie aus festem Takt; dumpf durch die Radhausschale (Tiefpass 1,2 bis 2 kHz [A]).
3. Antrieb aus Leistung und Drehzahl. Zündfrequenz beim Vierzylinder = Drehzahl durch 30. Elektrische Töne aus Zähnezahlen und Polen mit leichtem Frequenzzittern, nie als reiner Sinus.
4. Wind ab etwa 80 km/h hörbar, um 130 km/h vorn. Zu hohe Potenz deckt alles zu.
5. Innenraum als Filter: unter etwa 400 Hz kommt Körperschall fast ungedämpft an, darüber fällt der Pegel [S].

## 4. Prüfmaße vor der Hörprobe
Pegelabstand je Belag, A-Schwerpunkt, Unruhe (Streuung des A-Pegels in 125-ms-Fenstern), Autokorrelation der Hüllkurve gegen festen Takt, Treffer je Sekunde. Dieselbe Rechnung an echten Aufnahmen liefert das Soll. Reine Lautstärkemessung genügt nicht: Damit blieb ein völlig unglaubwürdiger Klang unbemerkt.

## 5. Quellen (Auswahl)
- Innenpegel je Belag: https://iopscience.iop.org/article/10.1088/1742-6596/2675/1/012014/pdf
- Schottergeräusch: https://saemobilus.sae.org/papers/investigation-gravel-noise-mechanisms-impact-noise-transfer-2007-01-2274
- Schotter gegen Asphalt außen: https://bjrbe-journals.rtu.lv/bjrbe/article/download/bjrbe.2010.18/155/243
- Windanteil innen: https://saemobilus.sae.org/articles/investigations-influence-lower-frequency-aerodynamic-noise-interior-cruise-exterior-pass-sound-levels-2012-01-1554
- Innenpegel Kompaktwagen: https://www.autobild.de/artikel/_audi-a3-sportback-35-tfsi-mercedes-a-200-vw-golf-1.5-etsi-test-27572805.html
- Motorklang in Spielen: https://www.boomlibrary.com/blog/the-car-engine-sound-primer-mike-caviezel/
- Pegel von E-Bike-Motoren: https://www.bike-x.de/e-bike/parts/e-bike-motoren-wie-laut-duerfen-die-antriebe-sein/
