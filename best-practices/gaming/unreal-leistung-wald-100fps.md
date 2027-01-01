# Unreal 5.9: Bildrate im dichten Wald, Weg zu 100 fps (RTX 5090, 4080, 3080)

Stand: 30.12.2026, 21:30 Uhr · Versions-Anker: Unreal Engine 5.9.0, DLSS 4, Windows 11, RTX 5090 (32 GB), 128 GB RAM.
Herkunft: **[M]** im eigenen Projekt gemessen (offene Waldwelt, rund 1,7 Mio. Bäume, laufende Tageszeit, 4K mit DLAA, ungekochtes `-game`, Grundwert 35,9 fps) · **[Q]** Hersteller oder Engine-Quelltext · **[E]** extern (Presse, Forum, Fachblogs) · **[V]** Vermutung. Recherche: Claude Sonnet 5.6, GLM 5.3, Kimi K3.2, Dezember 2026.

## 1. Was wirklich gebracht hat [M]
| Maßnahme | Gewinn in fps | Bild |
|---|---|---|
| Alle Rückspiegel aus (Obergrenze) | +5,8 | nur als Messwert; die eine gemeinsame Rückansicht für alle Spiegel [E] brachte im eigenen Bau nur +0,6 bis +0,9 und wurde verworfen [M]; es hilft weniger Aufnahmen je Sekunde (nächste Zeile) |
| Spiegel mit festem Takt nach Zeit (12 Aufnahmen je Sekunde), weich überblendet, unsichtbare Gläser gar nicht | Bergfahrt 35,9 auf 47,2, Stand 45,5 auf 61,1 | weiches, fließendes Spiegelbild, vom Nutzer so gewünscht; laufen die Außenspiegel im selben Takt mit, kostet das wieder rund 2 fps |
| Maskierte und windbewegte Pflanzen aus dem programmierbaren Nanite-Pfad (Obergrenze) | rund +5 | Maske und WPO ab Entfernung abschalten: „Nanite Pixel Programmable Distance“, „World Position Offset Disable Distance“ [Q] |
| Bodenverschiebung (Nanite-Tessellation) aus (Obergrenze) | +4,0 bis +4,8 | nur nah rechnen: Displacement Fade im Material [Q]; Magnitude so klein wie möglich |
| `r.Nanite.DicingRate` 3 statt 2 | +1,4 | kaum zu sehen |
| Weicher Sonnenschatten nach neuem Verfahren, `r.Shadow.Virtual.ProjectionMethodDirectional 1` (neu in 5.9) | +1,4 | gleichwertig, zeigt einzelne Äste; auch beim Fahren und bei tiefer Sonne ohne Rauschen im Einzelbild |
| `sg.GlobalIlluminationQuality` 2 statt 3 | +1,2 | Streulicht etwas gröber; `TwoSidedFoliageBackfaceDiffuse 1` behalten |
| Sonnen-Bias `ResolutionLodBiasDirectional` und `…Moving` 0 statt -0,5 | +1,0 | Nahschatten etwas weicher |
| Nebelraster 12/96 statt 8/128 | +0,6 | nicht zu sehen |
| Grasweite 100 % | +0,4 | – |

**Nachtrag 30.12.2026, 23:33:** Bodenverschiebung begrenzt (bugs/gaming/unreal-engine.md, 55): Stand 35 auf 39, Fahrt 27,6 auf 33,2 Bilder/s. **Videospeicher:** Pflanzen- und Steinbauteile von 1 bis 4 km Breite halten alle ihre Bilder in voller Größe fest, weil die Kamera immer in ihrer Hülle steht. In kleine Zellen rund um den Spieler umgebaut, genügten 3 bis 5 statt 10,5 GB Bildspeicher bei gleicher Schärfe (22,9 auf 19,3 GB gesamt); die Bildrate änderte der Umbau allein nicht. **DLSS in 4K danach:** DLAA 37, Qualität 49, Ausgewogen 52, Leistung 55 Bilder/s: unter Qualität begrenzt die Geometrie, nicht die Bildpunkte.

## 2. Was NICHTS brachte oder schadete [M]
- Laubmaske der Bäume entfernen (43 Stoffe auf massiv): +0,2. Anders als in fremden Messungen [E: bis -30 % Bildzeit], weil die Bäume schon aus echter Geometrie bestehen. **Erst messen, dann umbauen.**
- Strahlenradius kürzen, `MaxPixelsPerEdge` 1,2, Skelettwald aus der Strahlenszene: 0.
- `r.Shadow.Virtual.ProjectionResolutionScale 0.75`: sichtbares Punktraster, verworfen.
- **Zehn Sparvorschläge einer KI für den Bodenstoff** (doppelte Texturzugriffe, Schleifen, Blöcke mit Gewicht null), alle am Text richtig: einzeln gemessen nützte nur EINER (eine Kreisrechnung einmal statt zwölfmal: 6 % des Bodenstoffs an einem Ort, sonst rund 1 %). Vier machten den Wald 0,25 bis 0,34 ms LANGSAMER. Weniger Rechenzeilen heißt nicht weniger Zeit; jede Änderung allein messen, mit Bildgleichheit, sonst verdeckt der eine Gewinn die Verluste.
- Fernen Wald ruhig stellen, damit der Schattenspeicher greift: +0,8 ±1,2 im Stand, -0,6 in Fahrt, also nichts (die Sonne wandert ohnehin). Gröbere Schattierungsrate: +0,3, der Posten NaniteBasePass blieb gleich, der Regler wirkte dort vermutlich nicht.
- DLSS „Ausgewogen“ statt „Qualität“: nur 1,3 ms. DLSS „Qualität“ statt DLAA dagegen +31 bis +37 %.

### Nachtrag 01.01.2027: jeder Effekt einzeln, drei Orte, je vorher/geändert/zurück [M]
Echte fps in 4K DLAA, Ausgangswert Straße 38, Wald 39, Weg am See 43 (Streulicht ohne Hardware-Strahlen).
| Ganz aus (Obergrenze) | Straße | Wald | Weg |
|---|---|---|---|
| alles Programmierbare (Wind, Maske, Bodenverschiebung) | +11,0 | +9,5 | +10,8 |
| alle Schatten | +3,7 | +4,5 | +4,0 |
| Landschaftsgras | +4,2 | +4,2 | +4,3 |
| Wolken | +1,8 | +1,8 | +1,2 |
| Volumennebel / Höhennebel | +1,2 / +1,1 | +1,1 / +1,2 | +1,2 / +0,8 |
| Spiegelungen (Lumen) | +0,6 | +0,5 | +1,0 |
| Tiefen- und Bewegungsunschärfe, Kontaktschatten, Durchscheinen, Partikel | rund 0 | rund 0 | rund 0 |

- **Geschenkt:** `ResolutionLodBiasDirectional` (und `…Moving`) 0 statt -0,5 bringt +1,3 bis +1,9, in voller Größe kein Unterschied zu sehen.
- **Verformung der Pflanzen zerlegt (Wald):** Bodengräser +3,6, Rasen +1,2, übrige Streu +1,1, alle zusammen +6,5. Werte, die nur vom Fußpunkt abhängen, gehören in die Instanz statt in den Stoff (dort laufen sie je Bildpunkt sechsmal).
- **Ohne Wirkung (unter ±0,3):** Reichweite der Baumbewegung 420, 210 oder 140 m, Dichte des Nachwuchses, Jungbäume, Böenumkreis, Tiere, Wolkenproben 4 auf 3.
- **Hardware-Strahlen nur fürs Wasser:** volle Spiegelung statt Bildraum kostete am Waldsee 0,1 fps, änderte aber das Waldlicht, solange auch das Streulicht umgestellt wird.
- **Lagerfeuer:** zwei schattenwerfende Lichter, die jedes Bild wandern, kosten 5 fps (45 auf 40): Jede Bewegung oder Änderung der Reichweite wirft die zwischengespeicherten Schatten weg.
- **Alle Bäume ausgeblendet (mit Fotobeleg):** nur +2,1 (Waldweg 39,4 auf 41,5) und +4,3 (Lichtung 47,5 auf 51,7). 10 % weniger Bäume bringen also rund 0,2 bis 0,4 fps; Gras, Schatten und Pflanzenverformung sind die besseren Hebel. Gemessen mit wirklich ausgeblendeten Bauteilen, ShowFlags greifen nicht (bugs/gaming/unreal-engine.md, 115).

## 3. Regeln
1. **Immer mit den echten Einstellungen des Spielers messen** (Auflösung, Einzelstufen, Spiegel, Aufnahme). Full HD verdeckte hier tagelang, dass 4K nur halb so schnell war.
2. **Obergrenzen zuerst:** eine Gruppe ganz abschalten, Gewinn messen, dann erst entscheiden, ob sich Arbeit lohnt. `r.Nanite.ProgrammableRaster 0` zeigt in Sekunden, was Masken, WPO und Verschiebung zusammen kosten.
3. **Bei laufender Tageszeit ist der Sonnenschatten nie zwischengespeichert** [Q]: Caching-Tricks bringen nichts, es zählt nur billiges Neuzeichnen.
4. **Zwischenbilder einrechnen:** erlaubte Bildzeit = 2000 / Zielbildrate minus Kosten des Zwischenbilds (4K, zweifach: 5090 1,7 ms, 5080 2,8 ms [Q]). 100 fps heißt also rund 50 echte. Unter 40 echten Bildern werden Fehler sichtbar [E]. `t.MaxFPS` zählt dabei die gezeigten Bilder.
5. **DLSS-Modell je Kartengeneration fest wählen:** RTX 20/30 immer K (auf der 3080 Ti in 4K 2,06 statt 4,35 ms), RTX 40/50 im Modus „Leistung“ M, sonst K [Q].
6. **Zeichenfaden:** wenige Bauteile, wenige verschiedene Netze, Skelettbäume bündeln (hier 4,8 → 2,3 ms [M]); eigene Zweitaufnahmen (Spiegel) kosten auch dort.
7. **Pixel Depth Offset gehört in keinen Pflanzenstoff** [E: 19 → 60 fps nach dem Entfernen aus einem einzigen Stoff].
8. **Quixel-Pakete mit „SimpleWind“ nie in große Bauteile instanzieren**, siehe bugs/gaming/unreal-engine.md, Abschnitt 51.

## 4. Kleinere Karten
Leistung gegenüber der 5090 in 4K: 4080 rund 0,6, 3080 rund 0,4 [E, Presse]. Die 3080 hat keine DLSS-Zwischenbilder. Weg:
- **4080 (16 GB):** 1440p oder 4K mit DLSS „Qualität“ oder „Ausgewogen“, Zwischenbilder zweifach, Licht 2, Schatten eine Stufe tiefer, Verschiebung nur nah.
- **3080 (10 GB):** eigene Stufe, 1440p mit DLSS „Leistung“ und Modell K, Raytracing aus, Bodenverschiebung aus, Spiegel nur innen, Texturvorrat klein. 100 fps bleiben dort das schwierigste Ziel und müssen auf der echten Karte gemessen werden.
- Weitergehende Umbauten (klassische Schattenkaskaden mit Distance-Field-Fernschatten statt VSM) sind laut Epic mit Nanite nicht ohne Ersatznetze möglich [Q]; nur als letzter Schritt.

## 5. Quellen
Epic: Virtual Shadow Maps, Nanite Foliage, Lumen Performance Guide, Distance Field Shadows (dev.epicgames.com, Fassung 5.9) · Epic-Techblog zu Fortnite Kapitel 4 · NVIDIA DLSS Programming Guide und DLSS-G Programming Guide · ComputerBase und PC Games Hardware (Gothic Remake, Kingdom Come 2, Stalker 2) · forums.unrealengine.com/t/2072806 (PDO), /t/2836494 (Landschaftsbauteile) · vitchalany.com (Laub maskiert gegen massiv) · tomlooman.com (Neuerungen 5.7).

## Rückspiegel, die fast nichts kosten: seltener aufnehmen, dazwischen umrechnen (gemessen, 5.9.0, RTX 5090, 4K, 31.12.2026)
- **Lage:** Drei Spiegel mit je 12 Aufnahmen je Sekunde kosteten in der Innenansicht 13 von 49 echten fps. Eine Aufnahme kostet 8,5 bis 9,4 ms, rund 85 % davon Grundlast. Kleinere Auflösung oder eine gemeinsame Rückansicht (+0,6 bis +0,9 fps, nachts schwarz) helfen deshalb kaum, nur WENIGER Aufnahmen.
- **Lösung:** 4 Aufnahmen je Sekunde mit Farbe, Tiefe und 12 % Rand; ein Stoff rechnet in jedem Bild die zwei jüngsten Aufnahmen auf Wagen- und Kopfbewegung um. Teile des eigenen Wagens fahren mit (sonst verschmieren sie), die zwei nächsten fremden Fahrzeuge werden mit ihrer eigenen Fahrt weitergeführt, Lücken zum Fluchtpunkt hin gefüllt. Höchstens eine Aufnahme je Bild, ein freies Bild dazwischen.
- **Ergebnis:** Stand 36,4 auf 45,2, Fahrt mit 60 km/h 28,5 auf 32,7 echte fps, Bilder bei Tag, Dämmerung, Nacht mit Gegenlicht und in Fahrt gleich gut, das Glas etwas dunkler. Die schlechtesten 5 % steigen nur wenig, die Bildzeiten werden ungleicher.
- **Übertragbar:** jede zweite Kameraansicht im Spiel (Überwachungsbild, Drohne, Zielfernrohr, Kartenbild).

## Obergrenzen einzeln messen, dann kombiniert (Wald, 5.9.0, RTX 5090, 4K DLAA, 01.01.2027)
| Weggelassen | echte fps |
|---|---|
| nichts | 37,7 |
| alle Pflanzenmasken | 39,0 |
| Bodenverschiebung (Nanite) | 39,6 |
| ganze Verschiebung der Pflanzen (Wind und Bodenanschmiegen) | 42,2 |
| Verschiebung und Masken | 46,7 |
| alles Programmierbare (r.Nanite.ProgrammableRaster 0) | 52,0 |
- Einzeln bringen die Hebel wenig, zusammen viel: Schon EIN programmierbarer Anteil hält den Stoff auf dem langsamen Rasterweg.
- „Wind aus“ (WorldPositionOffsetDisableDistance 1) schaltet ALLES in der Verschiebung ab, auch Bodenanschmiegen und Mahd. Der reine Wind ist nach Befehlen höchstens die Hälfte (geschätzt).
- Nanite rechnet die Verschiebung beim Färben je Bildpunkt sechsmal (drei Ecken, laufendes und voriges Bild). Was sich nie ändert, etwa die Anpassung an den Boden, gehört in die Lage der Instanz, nicht in den Stoff.
