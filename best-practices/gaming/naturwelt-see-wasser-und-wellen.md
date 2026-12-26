# Naturwelt: Seewasser, Wellen, Schaum, Spiegelung und Uferlinie

**Stand:** 25.12.2026 15:35 · **Gültig für:** Naturwerte und Wellenformeln für jede Engine, Technikteil für Unreal Engine 5.9.0 mit Single Layer Water (SLW) und Lumen mit Hardware-Raytracing.
**Herkunft:** Webrecherche, Engine-Quelltext, eigene Rechnungen. Die Codebausteine sind Entwürfe, Leistungswerte sind nicht gemessen.

**Kennzeichen:** [B] belegt, Quelle selbst gelesen · [S] nur Suchauszug · [Q] Engine-Quelltext 5.9.0 · [A] abgeleitet oder gerechnet, im Bild prüfen.
`U` = mittleres Windtempo in 10 m Höhe. `Hs` = kennzeichnende Wellenhöhe (Mittel des höchsten Drittels), `Tp` = Periode, `L` = Wellenlänge.

## Abgenommene Wasserfarbe (Stand 26.12.2026 23:03)

Von jemandem, der die Seen aus eigener Anschauung kennt, mehrfach bestätigt: „eins zu eins realistisch“, besonders das Bräunliche im Flachen. Gilt für klare, humusbraune Waldseen in Westschweden, Unreal 5.9.0, Single Layer Water.

| Wert | Rot | Grün | Blau |
|---|---|---|---|
| Absorption (1/cm) | 0,0060 | 0,0078 | 0,0155 |
| Streuung (1/cm) | 0,00011 | 0,00014 | 0,00013 |

Die Farbe entsteht erst im Zusammenspiel:
- **Weg durchs Wasser mit Brechung rechnen.** Unreal nimmt den ungebrochenen Weg, flach gesehen wird das Wasser dadurch zu dunkel. Beide Koeffizienten mit `(1/ct + 1) / (1/z + 1)` malnehmen, mindestens 0,12; `z` = senkrechter Anteil der Blickrichtung (mindestens 0,02), `ct = sqrt(1 - (1 - z²)/1,777)`.
- **Streuung mit der Sonnenhöhe verringern.** Unreal rechnet, als fiele die Sonne immer senkrecht ein; abends glüht der See dann orange. Faktor: Sinus der Sonnenhöhe mal durchgelassener Anteil (Fresnel), plus 0,015.
- **Heller Grund nur im Flachen,** nach unten dunkler. Die Farbe kommt vom Grund durch braunes Wasser, nicht aus gefärbtem Wasser.
- Nach der Abnahme nicht mehr anfassen. Änderungen am Grund gegen dieselbe Ansicht prüfen.

## Kurzcheck

- **Wellen eines kleinen Sees (3 km freie Strecke):** 3 m/s: Hs 0,08 m, L 1,5 m · 6 m/s: 0,16 m, 2,4 m · 9 m/s: 0,25 m, 3,2 m · 13 m/s: 0,37 m, 4,2 m · 17 m/s: 0,51 m, 5,2 m. Größte Welle etwa 1,8 × Hs. Näherung: `Hs = 0,022·U^1,11`, `L = 0,72·U^0,74`.
- **Freie Strecke entscheidet:** Hs wächst mit der Wurzel der Strecke. Eine Bucht mit 1 km hat gut die halbe Höhe von 3 km.
- **Überhöhung fürs Spiel:** Höhe × 1,4, Länge × 1,3 wirkt lebendig, Steilheit Hs/L unter 0,12 halten.
- **Wellen brauchen Zeit:** Kräuselung folgt dem Wind in Sekunden, die volle Höhe braucht real 50 bis 90 Minuten, Abklingen ähnlich lang. Im Spiel auf ein Zehntel raffen.
- **Schaumkronen auf Seen** ab etwa 8 bis 9 m/s, Schaumstreifen ab 12 bis 17 m/s; Flächenanteil 0,3 % bei 9, 3,5 % bei 17 m/s.
- **Schilf dämpft** 4 bis 5 % der Wellenhöhe je Meter: nach 10 m bleiben 63 %, nach 30 m 25 %.
- **SLW-Koeffizienten sind 1/cm.** Brauner, klarer Waldsee mit 2 bis 3 m Sicht: Absorption 0,0060 / 0,0080 / 0,018 (Kompromiss gegen Orange) bis 0,0060 / 0,0090 / 0,034 (physikalischer), Streuung um 0,0001 bis 0,0003.
- **Zu orange?** Zuerst den Grund abdunkeln und entsättigen (10 bis 14 % Reflexion), dann erst die Absorption ändern.
- **Pflicht bei SLW:** `Opacity` = 0, Brechung `RM_PIXEL_NORMAL_OFFSET` mit 1,333, Wasserfläche nur über dem See, vier Komponentenschalter aus (Schatten, Raytracing, indirektes Licht, Distanzfeld).
- **Uferlinie:** SLW blendet die Spiegelung unter 50 cm Tiefe aus. Nässe-Verdunkelung nur über der Wasserlinie, sonst schwarzer Streifen.
- **Spiegelung ist blickabhängig:** senkrecht 2 %, bei 70° vom Lot 13 %, bei 80° 35 %. Flach gesehen ist Wasser Spiegel, steil gesehen braun.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-seegrund.md`, `naturwelt-unterwasser-schwimmen-boot-fische.md`, `naturwelt-wind-und-bewegung.md`, `naturwelt-wetter-licht-himmel.md` (Regenringe).

## 1. Wellen eines echten Sees

### 1.1 Höhe, Periode, Länge

Formeln [S] ([Coastal Engineering Manual II-2](https://coastalengineeringmanual.tpub.com/Part-II-Chap2/Part-II-Chap20049.htm), Seite [B], Zeichen dort verstümmelt): `u*² = 0,001·(1,1+0,035U)·U²`, `g·Hs/u*² = 0,0413·(gF/u*²)^½`, `g·Tp/u* = 0,651·(gF/u*²)^⅓`, Länge `L = g·Tp²/2π`. Größte Welle `Hmax ≈ 1,8·Hs` [A].

| U | Hs m 1 / 3 / 5 km | Hmax (3 km) | Tp s 1 / 3 / 5 km | L m 1 / 3 / 5 km |
|---|---|---|---|---|
| 1 | 0,01 / 0,02 / 0,03 | 0,04 | 0,5 / 0,7 / 0,8 | 0,3 / 0,7 / 1,0 |
| 3 | 0,04 / 0,08 / 0,10 | 0,14 | 0,7 / 1,0 / 1,1 | 0,7 / 1,5 / 2,0 |
| 6 | 0,09 / 0,16 / 0,20 | 0,28 | 0,9 / 1,2 / 1,5 | 1,1 / 2,4 / 3,3 |
| 9 | 0,14 / 0,25 / 0,32 | 0,44 | 1,0 / 1,4 / 1,7 | 1,5 / 3,2 / 4,5 |
| 13 | 0,21 / 0,37 / 0,48 | 0,67 | 1,1 / 1,6 / 1,9 | 2,0 / 4,2 / 5,9 |
| 17 | 0,29 / 0,51 / 0,65 | 0,91 | 1,3 / 1,8 / 2,2 | 2,5 / 5,2 / 7,3 |
| 22 | 0,40 / 0,69 / 0,89 | 1,24 | 1,4 / 2,0 / 2,4 | 3,1 / 6,3 / 8,9 |

Vergleichsmessungen:
- [S] Bodensee, auflandiger Wind: Windwellen um 2 s Periode, 0,1 bis 0,4 m hoch ([Univ. Konstanz](https://kops.uni-konstanz.de/server/api/core/bitstreams/aefb2fb7-0c4c-4963-85d3-60c1ca926664/content)).
- [S] Anekdote: Bodensee-Vorhersage 7 Bft, aber nur 34 cm Wellenhöhe; ein anderer Segler schätzt 1,5 bis 2 m ([Boote-Forum](https://www.boote-forum.de/showthread.php?t=219790)).

Oberflächenneigung [B, Cox & Munk 1954, Meer]: mittlere quadratische Neigung `mss = 0,003 + 0,00512·U`. Für kleine Seen als Obergrenze verwenden [A]. Phasengeschwindigkeit kurzer Wellen: `c = sqrt(1,5613·L + 0,00046/L)` in m/s, L in m.

### 1.2 Zielwerte mit bewusster Überhöhung [A]

„Überhöht“ = echte Werte (3 km) mit Höhe × 1,4 und Länge × 1,3: lebendiger, ohne unnatürlich steil zu werden.

| U | Hs echt | **Hs überhöht** | Tp s | **L überhöht m** | Schaumfläche See |
|---|---|---|---|---|---|
| 1 | 0,02 | **0,00 bis 0,02** | 0,7 | **0,8** | 0 |
| 3 | 0,08 | **0,10** | 1,1 | **1,9** | 0 |
| 6 | 0,16 | **0,23** | 1,4 | **3,2** | unter 0,1 % |
| 9 | 0,25 | **0,36** | 1,7 | **4,3** | 0,3 % |
| 13 | 0,37 | **0,53** | 1,9 | **5,6** | 1,5 % |
| 17 | 0,51 | **0,72** | 2,1 | **6,8** | 3,5 % |
| 22 | 0,69 | **0,96** | 2,3 | **8,2** | 8 % |

```hlsl
const float L[12]={12,9.6,7.7,6.2,5,4,3.2,2.55,2.0,1.55,1.2,0.9};   // Wellenlängen in m
HS = .031*pow(max(U,0),1.11)*saturate((U-.9)/2.1);   // echt: .022*U^1.11
float lp = .935*pow(max(U,.5),.74);                  // echt: .72*U^.74, Länge der stärksten Welle
```

- Zum Vergleich: Eine zuvor gebaute Fassung mit `HS = 0,05·U` und Längen bis 27 m war ab 13 m/s rund doppelt so hoch und lang wie ein echter See. Das wirkt dramatisch, aber wie Meer.
- Kurze Wellen fallen in der Ferne unter die Pixelgröße. Ihre Neigungsvarianz dann in die Rauheit addieren, sonst wird fernes Wasser zu glatt.
- Schaum: Schwelle `smoothstep(5, 8, U)` passt zum Binnensee, Streifen ab 12 bis 18 m/s. Deckfaktoren auf die Flächenanteile der Tabelle einstellen.
- Böenflecken mit etwa 1,0 × Wind ziehen lassen und den Weg aufsummieren statt `Zeit × Wind`.

### 1.3 Schaum [S]

- [S] Ozean: Beginn bei etwa 3,7 m/s ([Callaghan 2008](https://agupubs.onlinelibrary.wiley.com/doi/full/10.1029/2008GL036165)); Fläche `W = 3,84·10⁻⁶·U^3,41` ([Monahan & O'Muircheartaigh 1980](https://scilit.com/publications/3cd49b23f8ae5ea87d197556e7be23ab)): 0,7 % bei 9 m/s, 6 % bei 17 m/s. Bei kurzer freier Strecke weniger ([Wellenbrechen, 7 km](https://www.researchgate.net/publication/248800660_Probability_of_wave_breaking_and_whitecap_coverage_in_a_fetch-limited_sea)).

### 1.4 Aufbau und Abklingen

Zeit bis zum vollen Seegang [S] (CEM, `t = 77,23·F^0,67/(U^0,34·g^0,33)` s); halbe Höhe bei etwa 40 % der Zeit [A]; Auslaufen als `F / Gruppengeschwindigkeit` [A].

| U | 1 km: voll / halb / Auslaufen (min) | 3 km | 5 km |
|---|---|---|---|
| 3 | 43 / 17 / 32 | 89 / 35 / 66 | 125 / 50 / 93 |
| 6 | 34 / 13 / 25 | 70 / 28 / 52 | 99 / 39 / 73 |
| 9 | 29 / 12 / 22 | 61 / 24 / 45 | 86 / 34 / 63 |
| 13 | 26 / 10 / 19 | 54 / 21 / 39 | 76 / 30 / 55 |
| 17 | 24 / 9 / 17 | 49 / 20 / 35 | 70 / 28 / 49 |

- [S] Kräuselwellen (Kapillarwellen) verschwinden binnen etwa 1 Minute nach Windstille ([LibreTexts](https://geo.libretexts.org/Courses/American_Meteorological_Society/Introduction_to_Ocean_Sciences_(Segar)/09%3A_Waves/9.06%3A_Wave_Dissipation)); längere Wellen halten viel länger.
- [S] Messnah: Nach plötzlicher Winddrehung entsteht auf dem Lake George die neue Windsee binnen etwa 10 Minuten ([Studie zur Winddrehung](https://www.sciencedirect.com/science/article/abs/pii/S146350031500222X)).
- [A] **Für das Spiel:** Kräuselung folgt dem Wind in 2 bis 10 s; Hs mit Zeitkonstante echt rund 25 min auf, 15 min ab; spieltauglich auf ein Zehntel raffen (2 bis 3 min auf, 1,5 min ab). Schaum endet binnen 1 bis 3 min.

### 1.5 Ufer: Fels, Kreuzwellen, Spritzer, Schilf

- [S] Vollständig spiegelnde senkrechte Wand: stehende Welle mit **doppelter** Höhe an der Wand; echte Ufer werfen nur einen Teil zurück ([Clapotis](https://en.wikipedia.org/wiki/Clapotis)). Schräger Anlauf ergibt ein Rautenmuster mit spitzen Buckeln ([Seekajak-Navigation 3.4](https://bookdown.org/rbown250/sea_kayak_navigation/waves-and-topography.html)).
- [A] Glatter, steiler Granit mit tiefem Wasser: Rückwurf 0,8 bis 0,9; Blockufer 0,2 bis 0,5. Kreuzwellen sichtbar bis 1 bis 3 Wellenlängen (5 bis 15 m) vor dem Fels. Umsetzung: je Welle eine an der Uferlinie gespiegelte Kopie zumischen.
- [A] Flaches Ufer: Wellen steilen auf, sobald die Tiefe unter L/2 fällt, und brechen bei H ≈ 0,78 × Tiefe (Lehrbuchregel).

| U | offenes Wasser Hs echt | Höhe am Steilfels (Berg bis Tal) | Spritzer über Ruhewasser [A] |
|---|---|---|---|
| 3 | 0,08 | 0,10 bis 0,15 | keine, leises Schwappen |
| 6 | 0,16 | 0,2 bis 0,3 | vereinzelt 0,3 m |
| 9 | 0,25 | 0,35 bis 0,5 | 0,5 bis 1 m |
| 13 | 0,37 | 0,5 bis 0,7 | 1 bis 1,5 m |
| 17 | 0,51 | 0,7 bis 1,0 | 1 bis 2,5 m |
| 22 | 0,69 | 1,0 bis 1,4 | 2 bis 3,5 m |

Mit überhöhten Wellen (× 1,4) entsprechend höher.

- **Schilfdämpfung [S]:** in einem schwedischen Flachsee im Feld **4 bis 5 % Wellenhöhe je Meter** ([Lövstedt & Larson 2010](https://lup.lub.lu.se/record/1045533), Wellen 1 bis 8 cm); mit Möller 2011 zusammen 2,6 bis 11,8 % je Meter. Bei 4,5 %: 5 m → 79 % Resthöhe, 10 m → 63 %, 20 m → 40 %, 30 m → 25 %. `H(x) = H0·0,955^x`.

Schmale Seen unter 3 km Breite bauen selten gefährliche Wellen auf; Wind vom offenen See kann es trotzdem rasch schwer machen (Tourenberichte, [S]).

### 1.6 Aussehen der Oberfläche aus eigener Bildauswertung (schwedischer Waldsee, schwacher Abendwind)

- Feine, kurze Kräuselwellen von 0,2 bis 0,5 m Länge in schrägen Mustern, daneben glatte Bahnen und Flecken im Windschatten der Ufer, keine Schaumkronen.
- Flach am Ufer klar und bernstein bis teebraun, ab wenigen Metern Tiefe fast schwarz, gegen helle Himmelsteile silbrig bis violettgrau.
- Unter bewaldeten Ufern eine fast schwarze, zerfranste Spiegelung; unter jedem Schilfhalm gezackte Zickzacklinien.

## 2. Braunes Wasser: Optik

### 2.1 Einheiten und Herleitung

**[B]** Die Engine rechnet `Transmission = exp(-(Streuung + Absorption) * Weg)` mit dem Weg in Unreal-Einheiten, also cm (`SingleLayerWaterShading.ush:161` und `:223`). Die Koeffizienten sind damit 1/cm. Umrechnung: `1/cm = (1/m) / 100`.

Absorption = reines Wasser + gelöste Huminstoffe (CDOM) + etwas Partikel. Kanäle ungefähr R 610 nm, G 550 nm, B 465 nm.

- [B] Reines Wasser nach [Pope & Fry 1997](https://omlc.org/spectra/water/data/pope97.txt): 440 nm 0,0064 je m, 465 nm 0,0101, 550 nm 0,0565, 610 nm 0,264, 680 nm 0,465.
- [A] CDOM: `a(λ) = a440 · exp(-S · (λ - 440))` mit S = 0,017 je nm. [S] An schwedischen Buchten gemessen 0,015 bis 0,019 ([Studie](https://doi.org/10.3390/rs16010176)).
- [B] Farbzahl ≈ 500 × Extinktion bei 420 nm in der 5-cm-Küvette ([SLU](https://slu.se/en/departments/aquatic-sciences-assessment/laboratories/vattenlabb2/detaljerade-metodbeskrivningar/colour-of-water-absorbance)). Aus 48 bis 55 mg Pt/l folgt a420 = 4,4 bis 5,1 je m und a440 = 3,1 bis 3,6 je m [A].
- [A] Sichttiefe grob `Z ≈ 8 / (c + Kd)`. a440 = 3,5 bis 4,5 je m passt zu 2 m, um 5 mit wenig Partikeln zu 3 m.

| 1/m | CDOM | Wasser | Partikel | Summe | 1/cm |
|---|---|---|---|---|---|
| R | 0,278 | 0,264 | 0,06 | 0,60 | 0,0060 |
| G | 0,771 | 0,057 | 0,06 | 0,89 | 0,0090 |
| B | 3,27 | 0,010 | 0,08 | 3,36 | 0,034 |

### 2.2 Von der Physik zu RGB

Spektral [A], Modell `a(λ) = Wasser + a440·e^(−0,017·(λ−440)) + 0,3·e^(−0,011·(λ−440))`:

| je Meter | 680 nm | 550 nm | 440 nm |
|---|---|---|---|
| a440 = 3,5 | 0,55 | 0,69 | 3,8 |
| a440 = 4,5 | 0,56 | 0,84 | 4,8 |
| a440 = 6,0 | 0,59 | 1,07 | 6,3 |

Unreal rechnet mit breiten RGB-Kanälen, nicht mit drei Wellenlängen. Auf linear sRGB umgerechnet (Sonne, 1 m Lichtweg, a440 3,5 bis 4,5) in 1/cm:

| Variante | R | G | B |
|---|---|---|---|
| reine Physik | 0,0040–0,0045 | 0,0075–0,0094 | ab 0,035 (Blau ist nach 1 m weg) |
| **Kompromiss gegen Orange** | **0,0060** | **0,0080** | **0,018** |
| heller, 3 m Sicht, gefällig | 0,0034 | 0,0044 | 0,0125 |

Streuung dazu 0,00011 / 0,00014 / 0,00013. Der Kompromiss ist weit weniger gesättigt als die Physik, weil physikalisch richtige Werte flaches Wasser über hellem Grund schnell orange machen.

### 2.3 Werte nach Sichttiefe (erste Herleitung)

| Sichttiefe | Absorption R, G, B (1/cm) | Streuung R, G, B (1/cm) |
|---|---|---|
| ca. 2 m (Moorwasser) | 0,0081 / 0,0139 / 0,054 | 0,00035 / 0,00030 / 0,00025 |
| **ca. 3 m (Start)** | **0,0060 / 0,0090 / 0,034** | **0,00030 / 0,00026 / 0,00022** |
| ca. 4 m (klar) | 0,0047 / 0,0056 / 0,020 | 0,00025 / 0,00022 / 0,00020 |

**[A]** Kontrolle mit sandig-braunem Grund (0,20 / 0,14 / 0,09) von oben: bei 0,5 m kommt etwa (0,11 / 0,056 / 0,003) heraus, also braunorange. Bei 1,5 m etwa (0,03 / 0,009 / 0), also sehr dunkles Rotbraun.

Streuung [Q/A]: Die Engine verwendet für das Himmelslicht eine isotrope Phasenfunktion (`IsotropicPhase()` in `SingleLayerWaterShading.ush`). Der physikalische Streuwert (0,5 bis 1,2 je m, fast nur vorwärts) macht den See milchig-hellbraun. Ein Huminsee wirft nur 0,2 bis 1 % des Lichts zurück; daraus folgt eine fast farbneutrale Streuung um 0,00025 je cm oder darunter.

### 2.4 Wie viel Grund man sieht [A]

Senkrechter Blick, Anteil des Grundlichts, der oben ankommt:

| Tiefe | 3-m-Werte: R / G / B | 4-m-Werte: R / G / B |
|---|---|---|
| 0,5 m | 53 / 40 / 3 % | 61 / 56 / 13 % |
| 1 m | 28 / 16 / 0 % | 37 / 31 / 2 % |
| 2 m | 8 / 2 / 0 % | 14 / 10 / 0 % |
| 3 m | 2 / 0 / 0 % | 5 / 3 / 0 % |

Bei gemessener Sichttiefe um 3 m (helle Scheibe) verschwindet dunkler Schlick bei 1,5 bis 2 m, helle Steine und Fischbäuche sieht man bis etwa 3 m. Soll dunkler Grund bis 3 m sichtbar sein, die 4-m-Zeile nehmen.

### 2.5 Was das Auge sieht [A]

Gerechnet mit a440 = 4,5, Weißabgleich wie eine Kamera, sRGB-Farbwerte, senkrechter Blick auf nassen Stein:

| Tiefe | 10 cm | 30 cm | 60 cm | 100 cm | 200 cm |
|---|---|---|---|---|---|
| Sonne mittags, ohne Spiegelung | #6B5F37 | #634E07 | #573B00 | #482A00 | #2F1800 |
| Sonne mittags, mit Himmel | #706647 | #68572E | #5D4628 | #503929 | #3B2E2C |
| Sonne, heller Sand, mit Himmel | #988550 | #8D702B | #7D5822 | #684526 | #46302B |
| Sonne, Schlamm, mit Himmel | #454036 | #423A2D | #3D332B | #382F2C | #312B2C |
| bewölkt, Stein, mit Himmel | #453E2D | #40351F | #382B1C | #30231D | #231D1E |
| Abendsonne, Stein, mit Himmel | #433728 | #3D3023 | #362923 | #2E2424 | #242125 |

Tiefes Wasser ohne Grund: mittags #2D2B2C, bewölkt #1C1C1F, abends #202125.
Mit dem Kompromiss aus 2.2 (mittags, mit Himmel, dieselben Tiefen): #676356, #5D5743, #514935, #443C2F, #332F2D.

**Warum Huminwasser auf Fotos nicht orange, sondern bernstein bis dunkelbraun ist:**
1. Das Licht geht hinunter und wieder hinauf (rund 2,1 × Tiefe). Auch Rot verliert: bei 1 m Tiefe bleiben etwa 30 % Rot, 15 % Grün, 0 bis 2 % Blau.
2. Braun ist Orange mit wenig Helligkeit. Belichtet wird auf Himmel und Ufer, der dunkle Grund (10 bis 14 %) bleibt weit darunter.
3. Die Himmelsspiegelung legt einen blaugrauen Schleier darüber: senkrecht 2 %, bei 60° vom Lot 6 %, bei 70° 13 %, bei 80° 35 % (Fresnel, gerechnet). Flach gesehen ist das Wasser deshalb Spiegel, steil gesehen braun.
4. Abends und bei Wolken ist alles dunkler; die Farbe geht nach Dunkelbraun und Grau, nicht nach Leuchtorange.
5. Orange leuchtet nur heller Sand in 30 bis 60 cm bei voller Sonne. Deshalb hellen Sand selten und gedämpft einsetzen.

### 2.6 Korrektur für flachen Blick

**[B]** Die Engine nimmt `BehindWaterSceneDepth - WaterSurfaceSceneDepth`, also den ungebrochenen Weg. **[A]** Real wird der Strahl an der Oberfläche zum Lot gebrochen, der Weg ist höchstens rund 1,5-mal die Tiefe. Korrekturfaktor für beide Koeffizienten (berücksichtigt auch den Lichtweg nach unten):

```
z  = |V.z|
ct = sqrt(1 - (1 - z²) / 1,777)
k  = max((1/ct + 1) / (1/z + 1), 0,12)
```

Von oben ist k = 1, bei 5 Grad Blickwinkel etwa 0,2. Die Deckfarbe des tiefen Wassers bleibt gleich, weil die Albedo sich nicht ändert.

Die Engine dämpft den Grund zusätzlich um den senkrechten Lichtweg (`SingleLayerWaterShading.ush:207, 213`). `k · (Blickweg + Tiefe)` ergibt damit den gebrochenen Weg [Q/A].

## 3. Single Layer Water in Unreal 5.9

### 3.1 Was es kann und was nicht

| Wirkung | Kann es? | Grundlage / Ersatz |
|---|---|---|
| Grund, Steine, Halme, undurchsichtige oder maskierte Fische | ja | Abgeleitet: alles aus dem deckenden Durchgang |
| Braunfärbung mit der Tiefe, Lichtweg nach unten | ja | belegt `:207` |
| Schatten von Bäumen und Boot auf dem Grund | ja | normale Schattenkarten; die Fläche selbst wirft keine (`MaterialShared.h:2707`) |
| Brechung | nur mit Brechungsart | Abschnitt 6.2 |
| Kaustik | nein | über `ColorScaleBehindWater` selbst rechnen (Abschnitt 6.2) |
| Schattenbalken und Lichtstrahlen im Wasserkörper, Schwebteilchen als Körner | nein | nur gleichmäßige Trübung |
| Durchscheinende Dinge unter Wasser (Partikel) | falsch | werden vermutlich ohne Dämpfung darüber gezeichnet, vermeiden |
| Decals auf der Fläche | nein | `BasePassPixelShader.usf:1141` |
| Kamera unter Wasser | nein | `naturwelt-unterwasser-schwimmen-boot-fische.md` |

- Schatten auf dem Grund sind zu lang: Die Engine rechnet sie wie in Luft. Real kommt das Licht unter Wasser steiler an (Sonne 24° hoch: 43° vom Lot statt 66°). Ohne Engine-Eingriff nicht zu ändern.
- `Opacity` hat die Vorgabe 1 (deckend), `WaterVisibility = 1 - Opacity` (`BasePassPixelShader.usf:1173`): Konstante 0 anschließen.
- Neue Materialien haben keine Brechung (`RM_None`, `Material.cpp:1240`). „Pixel Normal Offset“ verschiebt nur um die Wellenneigung, „Index of Refraction“ verschiebt auch eine spiegelglatte Fläche je nach Blickneigung (`DistortionCommon.ush:17-30`).
- Unter 50 cm Tiefe wird die Spiegelung ausgeblendet (`SingleLayerWaterComposite.usf:251-252`), unter 30 cm die Brechung (`SingleLayerWaterShading.ush:121`).
- Nanite unterstützt SLW nicht (`NaniteResources.cpp:3288`). Echte Wellengeometrie braucht ein eigenes, feines Netz nahe dem Spieler.

### 3.2 Schwarzer Streifen am Ufer: Ursachen und Lösungen

| Ursache | Status | Lösung |
|---|---|---|
| Reflexion wird bei Tiefenunterschied unter 50 cm ausgeblendet | [B] `SingleLayerWaterComposite.usf:251-252`, keine CVar | Nicht abschaltbar ohne Engine-Shader. Der Grund darunter muss hell genug sein. |
| Grund unter Wasser mit Nässefaktor 0,42 | [B] Bodenmaterial dunkelt auch unter Wasser ab | Nässe nur im Band über Wasser, unter Wasser etwa 0,75 mit Humuston (Abschnitt 3.3). |
| Zu langer Wasserweg bei flachem Blick | [B] Code, [A] Wirkung | Faktor k aus 2.6. |
| Wasserfläche blockiert Lumen-Strahlen | [B] nicht in Lumen-Szene (`StaticMeshSceneProxy.cpp:449`), aber in der RT-Maske (`RayTracingInstanceMask.cpp:199-211`). [A] dass daraus Dunkelheit folgt | `affect_dynamic_indirect_lighting = False`, `visible_in_ray_tracing = False`. |
| Schattenwurf der Wasserfläche | **ausgeschlossen** [B] `MaterialShared.h:2707`: reines SLW wirft keine dynamischen Schatten | Nichts nötig. |
| Distanzfeld der Wasserfläche | **ausgeschlossen** [B] `StaticMeshSceneProxy.cpp:317` | Nichts nötig. |
| Scene Depth „ohne Wasser“, Fallback | [B] Am PC liest SLW eine eigene Tiefenkopie; der Fallback gilt für Mobil | Kein Problem am PC. |
| Refraktion | [B] wird unter 30 cm Tiefe ausgeblendet (`SingleLayerWaterShading.ush:121`) | Nicht die Ursache. |
| Kaustik, Opacity | [B] `ColorScaleBehindWater` wirkt erst ab einigen cm (`:178`), Opacity ist 0 | Nicht die Ursache. |

**Gegenprobe im Editor:** Konsole `r.Water.SingleLayer.Reflection 0`. Dann sieht der ganze See so aus wie der Streifen. Sieht das flache Wasser dabei braun aus, stimmen Grund und Koeffizienten. Danach wieder 1.

### 3.3 Weiche Wasserlinie im Bodenmaterial

```hlsl
// W.z = Höhe über dem Wasserspiegel in cm; rausch1, rausch2 = Rauschen 0..1
float unter = 1 - smoothstep(-8, 1, W.z);
float nass  = (1 - smoothstep(6, 26, W.z + (rausch1-.5)*14 + (rausch2-.5)*7)) * (1 - unter);
farbe   *= lerp(1, .5, nass) * lerp(float3(1,1,1), float3(.85,.72,.55), unter);   // unter Wasser Humuston
rauheit  = lerp(rauheit, .22, nass*.85);                                          // dünner Wasserfilm
```

- Schwappen: die Bandoberkante mit `+3*sin(T*1.8 + a*40)` bewegen [A].
- Die Kante eines groben Geländerasters (2 m) ist eine gerade Facettenlinie. Steine, Platten und Halme an der Wasserlinie brechen sie.
- Ein Ufer-Abstandsfeld ist für die Tiefe nicht nötig, `SceneDepthWithoutWater` liefert sie [Q]. Es lohnt sich erst für Windschatten und Brandungsringe.
- Seefläche als Netz aus der Wassermaske bauen, nie als eine Ebene über die ganze Karte: Eine Ebene flutet jede tiefer liegende Senke (im Projekt rund 390 ha).

### 3.4 Eigene Fläche oder Water-Plugin

- [Q] Das Water-Plugin ist in 5.9 experimentell (`Water.uplugin`), sein `BuoyancyComponent` arbeitet nur mit Water-Body-Komponenten.
- [A] Große Seen mit vielen Inseln als Spline nachzubauen ist viel Handarbeit, die Water Zone kann ins Gelände eingreifen, ihre Info-Textur ist über viele Kilometer grob. Empfehlung: eigene Fläche mit SLW.

Spätere Bausteine [A]:

| Thema | Weg [A] |
|---|---|
| Boot | Eigene Komponente: 6 bis 8 Punkte, Auftrieb je Punkt nach Eintauchtiefe, Dämpfung, Chaos. Blueprint-Graphen lassen sich per Editor-Python schlecht bauen, also C++ einplanen. |
| Schwimmen | `PhysicsVolume` mit `water_volume=True`, Oberkante Z 0. Per Python erzeugte Volumes haben eventuell keine Brush-Geometrie, prüfen. |
| Regentropfen | Im Wassermaterial: Zellraster mit ganzzahligem Hash, Ringwellen als zusätzliche Neigung auf `sl`. **[B]** DBuffer-Decals wirken auf SLW nicht (`BasePassPixelShader.usf:1141`). |
| Wellen um Halme | Aus den Halmpositionen eine Maske backen: im Schilf Wellen dämpfen, nahe dem Spieler Ringe addieren. |
| Kielwellen | Render-Target-Simulation in einem 20-m-Fenster um das Boot, als Neigung addiert. |
| Echte Wellengeometrie | Eigenes, fein unterteiltes Netz nahe dem Spieler. **[B]** Nanite unterstützt SLW nicht (`NaniteResources.cpp:3288`). |

## 4. Spiegelungen mit Lumen

[Q] Mit `r.ReflectionMethod=1` und `r.Lumen.HardwareRayTracing=True` benutzt Wasser Lumen-Reflexionen (`SingleLayerWaterRendering.cpp:368-373`).

| Einstellung | Standard | Empfehlung | Beleg | Kosten [A] |
|---|---|---|---|---|
| `r.Water.SingleLayer.Reflection` | 1 | 1 | `SingleLayerWaterRendering.cpp:70` | Grundkosten |
| `r.Water.SingleLayer.Reflection.DownsampleFactor` | 1 | 1; bei fps-Not 2 | `:75` | 2 = etwa ein Viertel der Strahlen |
| `r.Water.SingleLayer.Reflection.Denoising` | 0 | **1** | `:93`; schaltet auch den Zeitfilter ein (`LumenReflections.cpp:1393`) | gering bis mittel |
| `r.Water.SingleLayer.Reflection.ScreenSpaceReconstruction` | 0 | 0 | `:87` | |
| `r.Lumen.Reflections.SampleSceneColorAtHit` | 1 | 1 | `LumenReflectionTracing.cpp:114` | |
| `r.Lumen.Reflections.MaxRoughnessToTrace` | -1 (PPV) | PPV 0,4 | `LumenReflections.cpp:114` | |
| Hit Lighting für Reflexionen | aus | erst testen | `LumenHardwareRayTracingCommon.cpp:37` (LightingMode 2) | deutlich, im Wald besonders |
| `r.RayTracing.Culling.Radius` | 30000 | 100000 testen | `RayTracingInstanceCulling.cpp:40` | mehr Instanzen |
| `r.RayTracing.Culling.Angle` | 1,0 | 0,5 testen | `:46` | mehr Instanzen |
| `r.Water.SingleLayer.ShadersSupportVSMFiltering` + `.VSMFiltering` | 0 | aus lassen | `:127`, `:132` | wirkt nur auf die winzige Sonnenstreuung |

- Bäume jenseits von `r.RayTracing.Culling.Radius` fehlen in der Raytracing-Szene, bei tiefer Sonne spiegelt sich dort der grelle Horizont (orangeroter Streifen). Radius anheben oder im Wassermaterial eine Höhenkarte der Baumkronen entlang des Spiegelstrahls abtasten und `Specular` absenken.
- Dauerhaft in `DefaultEngine.ini` unter `[SystemSettings]`: `r.Water.SingleLayer.Reflection.Denoising=1`, `r.RayTracing.Culling.Radius=100000`, `r.RayTracing.Culling.Angle=0.5` (Kosten messen).
- Weitere Stellschrauben [S]: `r.Water.SingleLayer.DepthPrepass`, `.DistanceFieldShadow`, `.DownSampleFactor`.

## 5. Eigenschaften des Wellenmaterials (Baustein 6.1)

- Sieben Oktaven prozedurales Gradientenrauschen mit ganzzahligem Hash und analytischer Ableitung. Keine Textur, keine Wiederholung, kein `ddx/ddy`.
- Wellengeschwindigkeit aus der Dispersion `c = sqrt(1,5613·L + 0,00046/L)` m/s.
- Windfelder mit glatten und gekräuselten Flächen. **[B]** Mittlere quadratische Neigung nach Cox & Munk 1954: `0,003 + 0,00512·U` (Meer). **[A]** Für den See als Obergrenze verwendet.
- Fernbereich: Oktaven unter Pixelgröße werden ausgeblendet, ihre Neigungsvarianz geht in die Rauheit.
- Normalen, deren Spiegelstrahl unter den Horizont zeigt, werden angehoben.

Stellschrauben: `Wind_ms`, `RauheitMax` (kleiner = schärfere Fernspiegelung), `PixelWinkel` 0,0007 passt zu 4K mit rund 67 % Renderauflösung und 90° Bildwinkel. Der Baustein bewegt nur Normalen; für sichtbare Wellenhöhe zusätzlich Punktversatz aus den Werten in 1.2 rechnen.

## 6. Codebausteine (Unreal-Python und HLSL, ungeprüfte Entwürfe)

### 6.1 Wassermaterial mit prozeduralen Wellen, ohne Textur und ohne Wiederholung

```python
ml=unreal.MaterialEditingLibrary; at=unreal.AssetToolsHelpers.get_asset_tools(); al=unreal.EditorAssetLibrary
P='/Game/See/Material'
if al.does_asset_exist(f'{P}/M_Wasser'):
    m=unreal.load_asset(f'{P}/M_Wasser'); ml.delete_all_material_expressions(m)
else:
    m=at.create_asset('M_Wasser',P,unreal.Material,unreal.MaterialFactoryNew())
E=lambda k,x,y: ml.create_material_expression(m,k,x,y)
MP=unreal.MaterialProperty; OT=unreal.CustomMaterialOutputType
def sk(n,v,y):
    e=E(unreal.MaterialExpressionScalarParameter,-1300,y); e.set_editor_property('parameter_name',n); e.set_editor_property('default_value',v); return e
def ve(n,v,y):
    e=E(unreal.MaterialExpressionVectorParameter,-700,y); e.set_editor_property('parameter_name',n); e.set_editor_property('default_value',unreal.LinearColor(*v)); return e
def hl(code,ein,typ,x,y):
    e=E(unreal.MaterialExpressionCustom,x,y); e.set_editor_property('code',code); e.set_editor_property('output_type',typ)
    l=[]
    for n,_ in ein:
        i=unreal.CustomInput(); i.set_editor_property('input_name',n); l.append(i)
    e.set_editor_property('inputs',l)
    for n,q in ein: ml.connect_material_expressions(q,'',e,n)
    return e
def maske(q,kan,y):
    e=E(unreal.MaterialExpressionComponentMask,-300,y)
    for z in 'rgba': e.set_editor_property(z, z in kan)
    ml.connect_material_expressions(q,'',e,''); return e
def mal(a,b,y):
    e=E(unreal.MaterialExpressionMultiply,-300,y)
    ml.connect_material_expressions(a,'',e,'A'); ml.connect_material_expressions(b,'',e,'B'); return e

m.set_editor_property('shading_model',unreal.MaterialShadingModel.MSM_SINGLE_LAYER_WATER)
m.set_editor_property('tangent_space_normal',False)
wp=E(unreal.MaterialExpressionWorldPosition,-1300,0)
ti=E(unreal.MaterialExpressionTime,-1300,100)
ka=E(unreal.MaterialExpressionCameraPositionWS,-1300,200)
pd=E(unreal.MaterialExpressionPixelDepth,-1300,300)
sd=E(unreal.MaterialExpressionSceneDepthWithoutWater,-1300,400)
sd.set_editor_property('fallback_depth',1000000.0)
wind=sk('Wind_ms',2.2,520); wr=sk('Windrichtung_rad',0.6,600)
pw=sk('PixelWinkel',0.0007,680); rm=sk('RauheitMax',0.26,760)

WELLEN=r'''
struct Nz{
 uint2 h(int2 c){uint2 v=uint2(c+int2(1048576,1048576)); v=v*1664525u+1013904223u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; return v;}
 float r(int2 c){return float(h(c).x>>8u)/16777216.0;}
 float2 g(int2 c){float s,k; sincos(r(c)*6.2831853,s,k); return float2(k,s);}
 float wert(float2 p){int2 i=int2(floor(p)); float2 f=frac(p); f=f*f*(3-2*f);
  return lerp(lerp(r(i),r(i+int2(1,0)),f.x),lerp(r(i+int2(0,1)),r(i+int2(1,1)),f.x),f.y);}
 float2 abl(float2 p){int2 i=int2(floor(p)); float2 f=frac(p);
  float2 u=f*f*f*(f*(f*6-15)+10), du=30*f*f*(f*(f-2)+1);
  float2 a=g(i), b=g(i+int2(1,0)), c=g(i+int2(0,1)), e=g(i+int2(1,1));
  float va=dot(a,f), vb=dot(b,f-float2(1,0)), vc=dot(c,f-float2(0,1)), vd=dot(e,f-float2(1,1));
  return a+u.x*(b-a)+u.y*(c-a)+u.x*u.y*(a-b-c+e)+du*(u.yx*(va-vb-vc+vd)+float2(vb,vc)-va);}
} n;
float3 zu=K-W; float3 V=normalize(zu); float dist=length(zu)*.01; float2 p=W.xy*.01;
float2 wd=float2(cos(WR),sin(WR)); float2 q=p-wd*T*Wind*.35;
float feld=n.wert(q/140.0)*.65+n.wert(q/41.0+19.7)*.35;
float mss=lerp(.0022,.003+.00512*Wind,smoothstep(.40,.62,feld));
float tief=max(SD-PD,0)/max(PD,1)*max(K.z-W.z,0);
mss*=lerp(.15,1,smoothstep(2,70,tief));
float fp=dist*PW/sqrt(max(abs(V.z),.02));
float L[7]={4.1,2.0,.97,.47,.23,.115,.058};
float G[7]={.6,.8,1,1.1,1.1,.9,.7};
float O[7]={0,.55,-.45,.8,-.7,.35,-.9};
float2 sl=0; float rest=0;
for(int k=0;k<7;k++){
 float l=L[k], A=sqrt(mss*G[k]/(6.2*1.25)), w=saturate((l-2*fp)/max(2*fp,1e-4));
 rest+=A*A*1.25*(1-w*w);
 if(w>0){
  float s,c; sincos(WR+O[k],s,c); float v=sqrt(1.5613*l+.00046/l), z=(k&1)?1.0:-1.0;
  float2 x=float2(c*p.x+s*p.y,-s*p.x+c*p.y); x+=float2(-v*T,z*.22*v*T);
  float2 D=n.abl(float2(x.x,x.y*.5)/(l*.5)+k*17.31)/.625*float2(A,A*.5)*w;
  sl+=float2(c*D.x-s*D.y,s*D.x+c*D.y);}
}
float3 N=normalize(float3(-sl,1));
float3 R=reflect(-V,N);
if(V.z>0 && R.z<.02){R.z=.02; N=normalize(V+normalize(R));}
return float4(N,min(pow(2.6e-6+rest,.25),RM));
'''
wn=hl(WELLEN,[('W',wp),('T',ti),('K',ka),('SD',sd),('PD',pd),('Wind',wind),('WR',wr),('PW',pw),('RM',rm)],OT.CMOT_FLOAT4,-700,0)
ml.connect_material_property(maske(wn,'rgb',0),'',MP.MP_NORMAL)
ml.connect_material_property(maske(wn,'a',120),'',MP.MP_ROUGHNESS)

kk=hl('''float3 V=normalize(K-W); float z=max(abs(V.z),.02); float ct=sqrt(1-(1-z*z)/1.777);
return max((1/ct+1)/(1/z+1),.12);''',[('W',wp),('K',ka)],OT.CMOT_FLOAT1,-700,400)
ab=ve('Absorption',(0.0060,0.0090,0.034,0),520); st=ve('Streuung',(0.00030,0.00026,0.00022,0),700)
o=E(unreal.MaterialExpressionSingleLayerWaterMaterialOutput,0,400)
z=[ml.connect_material_expressions(mal(st,kk,700),'',o,'ScatteringCoefficients'),
   ml.connect_material_expressions(mal(ab,kk,520),'',o,'AbsorptionCoefficients')]
for v,p,y in ((0.255,MP.MP_SPECULAR,260),(0.0,MP.MP_METALLIC,320)):
    c=E(unreal.MaterialExpressionConstant,-300,y); c.set_editor_property('r',v); ml.connect_material_property(c,'',p)
s0=E(unreal.MaterialExpressionConstant3Vector,-300,-150); s0.set_editor_property('constant',unreal.LinearColor(0,0,0))
ml.connect_material_property(s0,'',MP.MP_BASE_COLOR)
ml.recompile_material(m); al.save_loaded_asset(m)

# Wasserflaeche: aus Lumen-Strahlen nehmen
for a in unreal.get_editor_subsystem(unreal.EditorActorSubsystem).get_all_level_actors():
    if a.get_actor_label()=='Wasser':
        c=a.static_mesh_component; c.set_material(0,m)
        for k in ('cast_shadow','affect_dynamic_indirect_lighting','affect_distance_field_lighting','visible_in_ray_tracing'):
            c.set_editor_property(k,False)
str(z)
```

`0,625` ist die mit 200.000 Stichproben gemessene RMS-Ableitung dieses Rauschtyps je Achse. Eingang `Opacity` = 0 ergänzen (3.1). In Python-Zeichenketten mit HLSL nie Anweisungen hinter einen `//`-Kommentar in dieselbe Zeile setzen.

### 6.2 Brechung und Kaustik ergänzen (vor `recompile_material`)

`HLSL_U` und die Helfer stehen in `naturwelt-unterwasser-schwimmen-boot-fische.md`, Abschnitt 7.1.

```python
# Brechung (Vorgabe ist aus); Pixel Normal Offset verschiebt nur durch die Wellen
m.set_editor_property('refraction_method',unreal.RefractionMode.RM_PIXEL_NORMAL_OFFSET)
bx=E(unreal.MaterialExpressionConstant,-300,-380); bx.set_editor_property('r',1.333)
z.append(ml.connect_material_property(bx,'',MP.MP_REFRACTION))
# Kaustik von oben
G_={'unreal':unreal}; exec(open('uw_gemeinsam.py',encoding='utf-8').read(),G_)
kau=hl(G_['HLSL_U']+'''float3 P=K+(W-K)*(SD/max(PD,1)); float zp=max(-P.z,0); float3 s=u.sonne();
float weich=smoothstep(3,25,zp)*exp(-zp/150)*(1-smoothstep(1500,4000,PD))*saturate(ResolvedView.DirectionalLightDirection.z*4);
float f=max(1+Staerke*3*weich*u.kau(P.xy+s.xy/s.z*zp,Zeit),.25); return float3(f,f,f);''',
 [('W',wp),('K',ka),('SD',sd),('PD',pd),('Zeit',ti),('Staerke',sk('Kaustik',.35,840))],OT.CMOT_FLOAT3,-700,840)
z.append(ml.connect_material_expressions(kau,'',o,'ColorScaleBehindWater'))
```

Kaustik: weich ab etwa 1,5 m Tiefe, nur bei Sonne. Ein Baustein für oben und unten.

## 7. Widersprüche und offene Punkte

- **Absorption:** Die erste Herleitung empfiehlt 0,0060 / 0,0090 / 0,034, die spätere spektrale Rechnung 0,0060 / 0,0080 / 0,018, weil Blau sonst so schnell verschwindet, dass flaches Wasser orange wird. Streuung 0,0003 gegen 0,00012. Im Bild entscheiden, zuerst den Grund richtig dunkel machen.
- **Wellenhöhe:** Der erste Bericht ging von „wenigen Zentimetern“ aus und hielt eine ebene Fläche für Auftrieb für ausreichend. Das gilt nur bis etwa 3 m/s. Darüber die Tabelle in 1.1 verwenden.
- **Schaumbeginn:** Ozeanwerte nennen 3,7 m/s, auf kleinen Seen beschreiben SMHI und BGN Schaumkronen erst bei 8 bis 11 m/s.
- `SceneDepthWithoutWater` und die Koeffizientenkorrektur sind im Editor nicht nachgemessen. Leistung mit `stat gpu` prüfen; Hit Lighting gegen Surface Cache vergleichen.
- Schaum und Gischt im Einzelnen (Zeitablauf, Textur, HLSL): `naturwelt-schaum-und-gischt.md`.

## Wellen wirken gleichförmig: was hilft (selbst gebaut, Unreal 5.9.0, 25.12.2026 20:17)

Eine Summe weniger Sinuswellen mit enger Richtungsstreuung (hier 12 Wellen, höchstens ±26°) sieht nach kurzer Zeit wie ein wanderndes Muster aus. Vier Änderungen, alle auch in der Schwimm- und Bootsrechnung nötig, damit das Boot auf der sichtbaren Welle liegt [A]:
1. Mehr Wellen (18), Längen ungleichmäßig gestuft, Streuung mit der Kürze wachsend: lange ±22°, kurze bis ±70°.
2. Phase je Welle mit langsamem Rauschen verbiegen (Zelle = 6 Wellenlängen, Ausschlag ±1,5 rad): Kämme krümmen sich und enden, statt schnurgerade über den See zu laufen.
3. Höhe je Welle in Gruppen (Rauschzelle 2,4 Wellenlängen, zieht mit halber Phasengeschwindigkeit).
4. Kurze Wellen (unter 5,5 m) zusätzlich in großen Flecken von rund 58 m mal kräftig, mal fast glatt: das Bild von Böen und glatten Bahnen.
Prüfung: dieselben 4000 Zufallspunkte in Material- und C++-Fassung rechnen, Abweichung hier höchstens 0,13 cm.

## Quellen

- Coastal Engineering Manual II-2: https://coastalengineeringmanual.tpub.com/Part-II-Chap2/Part-II-Chap20049.htm
- Lövstedt & Larson 2010, Schilfdämpfung: https://lup.lub.lu.se/record/1045533
- Pope & Fry 1997, Tabelle: https://omlc.org/spectra/water/data/pope97.txt
- Cox & Munk 1954: https://data-ww3.ifremer.fr/BIB/Cox_Munk_JOSA1954.pdf (Formeln über Suchtreffer bestätigt, siehe auch https://data-ww3.ifremer.fr/BIB/Hwang_Wang_JPO2001.pdf)
- CDOM und Sichttiefe (USA): https://experts.umn.edu/en/publications/color-chlorophyll-a-and-suspended-solids-effects-on-secchi-depth-/ [S]
- Epic, Single Layer Water: https://dev.epicgames.com/documentation/unreal-engine/single-layer-water-shading-model-in-unreal-engine [S]
- Forum, weiche Uferlinie: https://forums.unrealengine.com/t/how-do-i-soften-single-layer-water-shoreline/2507619 (Hinweis: Nebel unter der Wasserfläche kann sich doppelt auftragen)
- Engine-Quelltext 5.9.0: `SingleLayerWaterShading.ush`, `SingleLayerWaterComposite.usf`, `SingleLayerWaterRendering.cpp`, `BasePassPixelShader.usf`, `StaticMeshSceneProxy.cpp:449`, `RayTracingInstanceMask.cpp:199-211`.

## Nachtrag 26.12.2026: Flackern, Wiederholung, Windschatten (Unreal 5.9)

Kennzeichen: [B] belegt, [Q] Engine-Quelltext, [S] Suchauszug, [A] abgeleitet.

- **Große Wellen je Wellenrichtung filtern**, nicht nur nach Entfernung: `f = saturate(L / (2·(|ddx(p)·d| + |ddy(p)·d|)) − 1)`. Die Neigungsvarianz der weggefilterten Wellen (`0,5·a²·k²·(1 − f²)`) gehört in die Rauheit: `Rauheit = (α0⁴ + Varianz)^0,25`. Sonst flimmert die Ferne. [A, LEADR-Prinzip]
- **`Has Pixel Animation` am Wasser schaltet den Flimmerschutz von TSR ab.** `Normal Curvature to Roughness` hilft nicht gegen Normalen aus dem Material. [Q]
- **Wellenrichtung nie laufend drehen.** Phase = Richtung mal Ort. Lösung: Richtung je Teilwelle in Stufen (0,22 rad), jede Teilwelle versetzt, mit Hüllkurve, die beim Stufenwechsel 0 ist. Kommt ohne Zeit und ohne zusätzliche Parameter aus, Material und Spielcode rechnen gleich. [erprobt gegen Nachrechnung: 0,01 cm im Mittel]
- **Windschatten auf Waldseen ist riesig:** hinter Wald rund 3 Baumhöhen fast glatt, volle Kräuselung erst nach 50 bis 80 Baumhöhen ([Markfort](https://ams.confex.com/ams/20BLT18AirSea/webprogram/Manuscript/Paper209465/Wakes_extended_abstract_070912_CMarkfort.pdf)) [B]. Als Atlas vorrechnen: 16 Richtungen, 512² Punkte zu 8 m, 4 MB; quer zum Wind über Nachbarrichtungen mitteln.
- **Böenfeld:** Rauschflecken 170/48/15 m, 1,7-fach längs gestreckt, um den aufsummierten Windweg verschoben, Faktor 0,45 bis 1,5. Unter rund 1 bis 1,5 m/s Ortswind ist Wasser spiegelglatt [S]; bei schwachem Wind glatte Streifen längs zum Wind.
- **Wenige Teilwellen mit Energie ergeben Tapetenmuster.** Bei 2 m/s trugen nur 6 von 18 Wellen. Wellenlängen dichter um die Hauptwelle legen, Spektrum etwas breiter. [A]
- **Zu teuer:** Wellen je Pixel rechnen. Nächster Schritt: vorberechnete, nahtlos schleifende FFT-Lagen (37 / 11,3 / 3,7 m Kachel) mit Mipmaps und Varianz. [A, nicht erprobt]
- Das Water-Plugin ist auch in 5.9 experimentell. [Q]
