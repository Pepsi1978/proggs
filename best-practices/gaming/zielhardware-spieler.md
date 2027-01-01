# Zielhardware: Welche Grafikkarten und Prozessoren haben Spieler, und worauf wird optimiert?
Stand 01.01.2027. Für jedes große 3D-Spiel vor der Verkaufsversion lesen und danach optimieren. Quellen: Steam-Hardware-Umfrage November 2026 (Kernzahlen selbst nachgeprüft), Fachtests, Handelszahlen; [B] belegt, [R] gerechnet, [S] geschätzt. Einmal im Halbjahr erneuern.

## Kurzcheck
1. **Optimierungsanker: RTX 3070 mit 8 GB** (rund 78 % einer RTX 3080) mit **i5-13600K oder Ryzen 5 7600**. Dort muss das Spiel flüssig laufen: 60 echte fps in 1440p mit Hochrechnung, notfalls 1080p [R].
2. **Der Videospeicher entscheidet vor der Rechenleistung:** 52 bis 62 % der Steam-Spieler haben höchstens 8 GB [R]. Ziel auf 8-GB-Karten: höchstens 7,0 GB belegt.
3. **Spielfaden:** auf einem i9-13900K dauerhaft höchstens 6,5 bis 7,0 ms, Spitzen höchstens 7,4 ms; dann sind auf dem mittleren Käufer-Prozessor 100 und auf älteren Sechskernern 60 echte fps möglich [R].
4. **Nie nur mit DLSS planen:** 19 % haben AMD, 8 % Intel. TSR immer eingebaut, dazu DLSS, FSR und XeSS.
5. **Echte fps sind der Maßstab,** Zwischenbilder nur obendrauf.

## Was Spieler haben (Steam, November 2026)
| Merkmal | Verteilung |
|---|---|
| Hersteller Grafikkarte [B] | NVIDIA 72 %, AMD 19 %, Intel 8 % |
| Häufigste Karten [B] | RTX 5070 3,9 %, RTX 3060 3,7 %, RTX 4060 Laptop 3,6 %, RTX 4060 3,4 %, RTX 3050 3,3 %, RTX 5060 3,2 % |
| Mittlere Karte aller Spieler [R] | RTX 4060 Laptop, 8 GB (rund halb so schnell wie eine RTX 3080) |
| Mittlere Karte bei Käufern großer Spiele [R] | RTX 3070, 8 GB; Flugsimulationen deutlich höher |
| RTX 3080 und besser [R] | rund 21 %; RTX 4080 und besser rund 4 %; RTX 5090 0,4 % |
| Videospeicher [R] | höchstens 8 GB: 52 bis 62 %; die November-Werte gelten als fehlerhaft, Oktober gegenlesen |
| Auflösung [B] | 1080p 50 %, 1440p 22 %, 4K 5 % |
| Prozessor [B] | Intel 53 %, AMD 47 %; 6 bis 8 Kerne 57 %, höchstens 4 Kerne 14 % |
| Mittlerer Prozessor aller Spieler [R] | i5-12400F oder Ryzen 5 5600 |
| Mittlerer Prozessor bei Käufern großer Spiele [R] | i5-13600K oder Ryzen 5 7600 (auch Ryzen 7 5700X3D) |
| Arbeitsspeicher [B] | mindestens 16 GB 88 %, mindestens 32 GB 44 % |
Im Neukauf liegt AMD bei Prozessoren weit vorn. Epic und GOG veröffentlichen keine Zahlen.

## Leistung der wichtigsten Karten (1440p ohne Strahlen, RTX 4070 = 100 %) [R]
RTX 3060 53 · RX 6600 47 · RTX 4060 um 56 · RX 7600 59 · Arc B580 63 · RX 6700 XT 66 · RTX 3070 um 78 · RX 7700 XT 83 · RX 9060 XT (16 GB) 88 · RTX 3080 um 100 bis 105 · RX 7800 XT 100 · RTX 5070 um 116 · RX 9070 XT um 134 bis 152 · RTX 4080 um 140 bis 165. Quellen weichen um mehrere Prozent ab.

## Richtlinien für die Verkaufsversion
1. **Vier Profile:** Mindest (RTX 3060 oder RX 6600 mit i5-12400F oder Ryzen 5 5600, 1080p, 30 bis 60 echte fps) · **Anker (RTX 3070, 8 GB, 60 echte fps)** · Empfohlen (RTX 4070 oder RX 7800 XT, 1440p, 60 echte fps, hohe Stufe) · Spitze (ab RTX 4080, 100 echte fps).
2. **Zeit je Bild auf der Zielkarte:** bei 60 fps höchstens 14,2 ms Grafikkarte, damit 15 % Luft bleiben.
3. **Videospeicher je Stufe:** Mittel höchstens 7,0 GB, Hoch höchstens 10,5 GB, Ultra höchstens 14 GB. Arbeitsspeicher: 16 GB müssen reichen, 32 GB empfohlen. SSD Pflicht.
4. **Zuerst herunterdrehen, in dieser Reihenfolge:** innere Auflösung, Lumen mit Strahlen auf Software, Schattenauflösung, Texturvorrat, Sichtweite und Streudichte, Kleinteil-Physik. Bodenaussehen und Silhouetten zuletzt.
5. **AMD prüfen, nicht hoffen:** Lumen mit Strahlen, virtuelle Schattenkarten und Nanite bremsen ältere Radeon-Karten stärker als NVIDIA. Hochrechnung dort mit FSR (neue Fassung auf RX 6000 und neuer, sonst Rückfall auf FSR 3.1).
6. **Zwischenbilder:** DLSS-Zwischenbilder erst ab RTX 40; auf RTX 30 und AMD nur über FSR. Nie Teil der Mindestangabe.
7. **Ruckler:** Shader-Vorrat mitliefern, Nachladen in Zeitscheiben, Ziel keine Bildpause über 33 ms bei Fahrt und Ortswechsel.
8. **Prozessor:** erst die Grafikkarte senken, dann den Spielfaden; Spitzen zählen mehr als der Mittelwert. Ältere Sechskerner und Arc-Karten (hohe Last auf dem Prozessor) mitprüfen.
9. **Pflichttests vor dem Verkauf** auf echter Hardware: Mindestrechner, Ankerrechner mit 8 GB, Zielrechner mit Radeon, RX 9000, Intel Arc mit älterem Sechskerner, Handgerät. Werte von einer RTX 5090 herunterzurechnen, ersetzt keinen Test.

## Grenzen dieser Zahlen
Steam trennt nicht nach Spielen und verknüpft Karte, Auflösung und Speicher nicht. Die mittlere Karte der Käufer ist aus der Verteilung und den Empfehlungen großer Spiele gerechnet. Alle fps-Angaben für fremde Karten sind hochgerechnet, nicht gemessen.
