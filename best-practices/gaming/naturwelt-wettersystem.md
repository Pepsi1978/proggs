# Naturwelt: Wettersystem mit Großwetter, Fronten, Gewitter-Lebensläufen und Böen

**Stand:** 25.12.2026 15:59 · **Gültig für:** jede Engine und jede Animation. Klimawerte für das Binnenland in Südwestschweden (Westwindklima, Sommer), Aufbau für jeden Ort übertragbar.
**Herkunft:** Webrecherche und eigenes Rechenmodell (`code/wettermodell.py`, reines Python). Statistik, Böen, Spektrum und Stetigkeit sind gemessen, die Verlaufsbilder angesehen. In Unreal lief davon noch nichts.

**Kennzeichen:** [S] aus einer genannten Quelle, meist nur Suchauszug gelesen · [L] Lehrbuchwissen aus dem Gedächtnis, nicht nachgeprüft · [A] gerechnet, geschlossen oder gesetzt · [M] am Modell gemessen.
Windrichtung = woher der Wind kommt. `U` = 10-Minuten-Mittel in 10 m Höhe.

## Kurzcheck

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

## 1. Klima als Maßstab (Juni bis August)

| Größe | Wert | Quelle |
|---|---|---|
| Binnenstation der Region, Normalwerte 1961–1990, Juni / Juli / Aug.: mittlerer Höchstwert | rund 19 / 20 / 19 °C | nationaler Wetterdienst, gerundet; Station bewusst nicht genannt [S] |
| ebenda: mittlerer Tiefstwert | rund 9 / 11 / 10 °C | ebenda |
| ebenda: Niederschlag | 75 bis 85 mm je Monat an rund 10 Tagen (ab 1 mm) | ebenda |
| Juli-Mittel 1991–2020 im westschwedischen Binnenland | 16 bis 17 °C | SMHI, Landschaftsklima [S] |
| Jahresniederschlag ebenda | 700 bis über 1000 mm | ebenda |
| Höchste Windwerte ebenda (nicht im Sommer) | Mittel knapp 20 m/s, Bö gut 28 m/s | ebenda |
| Gewittertage im westlichen Götaland | örtlich gut 20 im Jahr, Höchstwert in Schweden | [SMHI, Blitzschäden](https://www.smhi.se/kunskapsbanken/meteorologi/aska/blixtens-skadeverkan) [S] |
| Sonnenschein Göteborg, Juli normal | 246 h | [SVT](https://www.svt.se/vader/juli2026) [S] |
| Bewölkung Schweden, Juli | 59 % | [Extreme Weather Watch](https://www.extremeweatherwatch.com/countries/sweden/month-july) [S] |
| Luftdruck auf Meereshöhe, Jahresnormal | 1011,5 bis 1014 hPa | [SMHI, Luftdruck](https://www.smhi.se/kunskapsbanken/meteorologi/lufttryck) [S] |
| Tiefster Juli-Druck je gemessen | 977,1 hPa | [SMHI, Rekorde](https://www.smhi.se/kunskapsbanken/meteorologi/svenska-lufttrycksrekord) [S] |
| Sturmgrenze (Mittelwind) | 24,5 m/s; im Sommer selbst an der Küste „sehr ungewöhnlich“, im Binnenland selten sogar im Winter | [SMHI, Sommerunwetter 2008](https://www.smhi.se/kunskapsbanken/meteorologi/stormar-i-sverige/sommarovadret-2008), [SMHI-Blogg 2024](https://www.smhi.se/blogg/blogg/2024-08-28-nagra-mycket-blasiga-juli--och-augustidygn) [S] |
| Sturmserien in Nordeuropa | Winter 5 bis 6 je Monat, Sommer praktisch keine | [Arbeit am FMI](https://core.ac.uk/download/512010806.pdf) [S] |

[A] 1991–2020 liegt rund 1 K über 1961–1990. Eine Windklimatologie für das waldige Binnenland fand sich nicht; angesetzt sind 2,5 bis 3 m/s im Sommermittel (freie Stelle zwischen Wasser und Wald). Gewittertage im Sommer 10 bis 15.

## 2. Lebensläufe

### 2.1 Wärmegewitter

[S] Eine Einzelzelle lebt 30 bis 60 min ([NWS](https://www.weather.gov/spotterguide/life)) in drei Stadien: Aufbau, Reife, Zerfall ([NOAA](https://www.noaa.gov/jetstream/thunderstorms/life-cycle-of-thunderstorm)). Türmchenwolken am Vormittag (Altocumulus castellanus) sind ein Vorzeichen ([Met Office](https://www.metoffice.gov.uk/learning/clouds/other-clouds/altocumulus-castellanus), [WMO](https://cloudatlas.wmo.int/en/altocumulus-castellanus.html)). Vor Einzelzellen kann es windstill werden, weil der Aufwind Luft ansaugt; bei Gewitterhaufen oft nicht ([EarthSky](https://earthsky.org/earth/why-is-there-a-calm-before-a-storm/)). An der Böenfront Winddrehung, Temperatursturz, Drucksprung ([LibreTexts](https://geo.libretexts.org/Bookshelves/Meteorology_and_Climate_Science/Atmospheric_Processes_and_Phenomena/14%3A_Thunderstorm_Hazards/14.03%3A_Gust_Fronts)); der Wind frischt wenige Minuten vor dem Temperatursturz auf ([EMS 2025](https://meetingorganizer.copernicus.org/EMS2025/EMS2025-641.html)). Der erste Wolkenblitz kommt 3 bis 31 min vor dem ersten Erdblitz ([NWS-Vortrag](https://www.weather.gov/media/bro/research/pdf/Schroeder_etal_SeaBreezeLTG_TxWx-2020.pdf)).

Verlauf im Modell [A], Minuten gegen die Böenfront:

| Zeit | Himmel | Wind | Regen, Blitz | Temperatur, Druck |
|---|---|---|---|---|
| −8 bis −3 h | schwül, Türmchenwolken, Dunst | schwach | – | Taupunkt 14 bis 18 °C |
| −330 bis −60 | Quelltürme wachsen, ab −180 Amboss | schwach | – | Höchstwert |
| −60 bis −20 | Amboss deckt zu, Licht sinkt | schwach | erster Blitz −55 (fast nur Wolke-Wolke), Donner ab etwa −40 | Druck −1 hPa |
| −20 bis −3 | fast dunkel | **Stille** (bis −78 %) | erste dicke Tropfen ab −12, 1 bis 3 Blitze je min | |
| −3 bis +5 | Böenfront | Bö in 1 bis 3 min auf 8 bis 18 m/s, Wind aus der Zugrichtung | Starkregen in 4 min auf Höchstwert | −3 bis −10 K in 12 min, +1 bis +3 hPa |
| +5 bis +30 | Gewitterwolke über dem Ort | lässt nach | 10 bis 60 mm/h, rasch abnehmend; 1 bis 8 Blitze je min, selten Hagel | |
| +30 bis +75 | heller, Amboss zieht ab | flau | Nieselrest, Blitze selten und fern | bleibt kühl |
| +75 bis +270 | Dunst über nassem Wald, Aufklaren, oft Regenbogen im Osten | wie vorher | – | erholt sich |

Zieht die Zelle in über 5 km Abstand vorbei, bleiben Regen und Böen schwach. Amboss, Wetterleuchten, Donner und Regenvorhang gehören trotzdem ins Bild.

### 2.2 Frontgewitter (Kaltfront)

[S] Die Kaltfront ist schärfer und schneller als die Warmfront. Davor fallender Druck und auffrischende Böen, dahinter trockener und klarer ([Penn State](https://courses.ems.psu.edu/meteo3/node/1970), [UCAR](https://scied.ucar.edu/learning-zone/how-weather-works/weather-fronts)). Gewitterlinien: Drucksprung an der Spitze, dahinter Kaltluftpolster, am Ende Unterdruck ([Fujita 1955](https://www.atmos.albany.edu/daes/atmclasses/atm401/pdf/Fujita(1955)_SquallLines_Tellus.pdf)).

[A] Vorlauf 7 h (schwülwarm, Druck fällt), Amboss ab −5 h, erster Donner −60 min, Böenwalze −6 bis 0, Höhepunkt +2 bis +35 (11 bis 55 mm/h, bis 12 Blitze je min), Nachregen bis +130. Danach **keine** Erholung: kühl, Wind dreht, klare Sicht bis 50 km, Druck steigt.

### 2.3 Schauer [A]

−90 min Quellwolke wächst, −28 dunkle Unterseite, −4 Bö (+1 bis +7 m/s), Regen −3 bis +26 (1 bis 17 mm/h, Höchstwert nach 5 min), 1 bis 3 K kühler, ab +30 Sonne und Regenbogen. Ohne Blitz.

### 2.4 Dauerregen (Warmfront, Okklusion)

[S] Reihenfolge Cirrus, Cirrostratus (Halo), Altostratus, Nimbostratus, Stratus: Die Wolken sinken und verdichten sich ([Penn State](https://courses.ems.psu.edu/meteo3/node/2015), [UCAR](https://scied.ucar.edu/cloud-form-weather-fronts)). Regen meist innerhalb von etwa 6 h nach dem Altostratus ([SkyBrary](https://skybrary.aero/articles/warm-front)), Cirrus weit davor ([tpub](https://tpub.com/weather2/4-38.htm)). Wind dreht von SO auf S bis SW, die Temperatur steigt, der Übergang ist allmählich.

[A] Stunden gegen die Bodenfront:

| Größe | Verlauf |
|---|---|
| Cirrus / Cirrostratus / Altostratus / Nimbostratus | Beginn −22 / −15 / −10 / −6,5 h |
| Regen | −7 bis +1,5 h, 1 bis 5 mm/h in Schüben mit Pausen |
| Warmsektor | bedeckt, mild, stellenweise Niesel |
| Kaltfront | 7 bis 18 h nach der Warmfront: Schauerband, Wind auf W bis NW, −4 K, Druck steigt |
| Rückseite | Schauer 3 bis 28 h danach |

[M] Die Kaltfront dreht den Wind in einer Stunde im Mittel um 73° (10 bis 90 %: 49 bis 102°), die Warmfront in 6 h um 40°. Etwa 70 % der Sommerfronten bringen nennenswerten Regen.

### 2.5 Sturmtief im Sommer

[A] Sehr selten. Tief von 20 bis 28 hPa, Radius 430 bis 750 km. Der Druck fällt rund 20 hPa in 20 h, der Mittelwind baut sich in 8 bis 12 h auf 11 bis 14 m/s auf, Böen 18 bis 24 m/s; 6 bis 18 h Starkwind, dann 12 h Abklingen. „Sturm“ ist im Sommer also steifer Wind, kein Orkan. Ein Spielzustand mit 17 m/s Mittel wirkt im Sommerbild wie ein Orkan und sollte die absolute Ausnahme sein.

[S] Die stärksten Böen wandern vom Warmsektor hinter die Kaltfront (Zuordnung unter den Suchtreffern unsicher).

### 2.6 Nebel über dem See

[S] Strahlungsnebel entsteht in klaren, windstillen, feuchten Nächten und ist um Sonnenaufgang am mächtigsten ([UCAR/COMET](https://courses.comet.ucar.edu/pluginfile.php/1477/mod_resource/content/0/Week_2/Fog.pdf), [SMHI](https://www.smhi.se/kunskapsbanken/meteorologi/dimma-och-fuktdis/olika-sorters-dimma)). Er löst sich wenige Stunden nach Sonnenaufgang ([ACP 2017](https://acp.copernicus.org/articles/17/10811/2017/acp-17-10811-2017.pdf)). Dampfnebel über warmem Wasser gibt es vor allem im Herbst und Winter ([SMHI](https://www.smhi.se/kunskapsbanken/meteorologi/dimma-och-fuktdis/sjorok)), Tau bei klarem Himmel ([SMHI](https://www.smhi.se/kunskapsbanken/meteorologi/dimma-och-fuktdis/dagg)).

[A] Beginn 6,5 h vor Sonnenaufgang, dicht von −0,5 bis +0,7 h (Sicht 150 bis 400 m), weg nach +3 h, hebt sich als flacher Stratus. Auch nach nassem Vortag. Wind über 3 m/s verhindert ihn.

### 2.7 Schönwetter

[S] Quellwolken über Land haben einen Tagesgang: größte Bedeckung am frühen Nachmittag, die Unterseite steigt ([Freedman 2001](https://harvardforest1.fas.harvard.edu/publications/pdfs/Freedman_JrnlClimate_2001.pdf), [PNNL](https://www.pnnl.gov/publications/temporal-variability-fair-weather-cumulus-statistics-acrf-sgp-site)).

[A] Nacht still, Morgenwind ab 6 Uhr, erste Cumuli 8 bis 9 Uhr, Höchstbedeckung 13 Uhr, Auflösung 19 bis 21 Uhr, Abendberuhigung. An 30 % der Hochdrucktage ganz wolkenfrei.

## 3. Tagesgang

- [S] Tagsüber mischt die Sonne die untere Luft, der Bodenwind ist stärker als nachts; in klaren Nächten halten Inversionen ihn schwach ([SMHI](https://www.smhi.se/kunskapsbanken/meteorologi/vind/vindhastighet-under-aret-och-dygnet)).
- [S] Seewind dringt nachmittags einige Zehner Kilometer ins Land (Litauen: 60 km um 17 Uhr, [Studie](https://gs.elaba.lt/object/elaba:149231373/149231373.pdf); allgemein [EUMeTrain](https://resources.eumetrain.org/satmanu/CMs/SB/print.htm)). Gegenwind bremst oder verhindert ihn.

Im Modell [A]:

| Größe | Regel |
|---|---|
| Temperatur | Tief kurz nach Sonnenaufgang, Hoch 15:36 Uhr; halbe Spanne 6,2 K im Hoch, 4,4 K bei Westwetter, weniger bei dichter Bewölkung |
| Unterkante der Quellwolken | `125 m · (T − Taupunkt)`, 350 bis 2600 m |
| Bodenwind aus dem Druckwind | × 0,41 am Tag, × 0,31 in bedeckter, × 0,22 in klarer Nacht |
| Ablenkung zum Tief | 22° am Tag, 38° nachts |
| Seewind | aus der Küstenrichtung, bis 2,6 m/s; nur über 15 bis 20 °C, bei wenig Wolken und Druckwind unter 7 bis 12 m/s. Ankunft 13 Uhr, Höhepunkt 15, Ende 21 Uhr |
| Seenebelschwaden | wenn die Luft über 5 K kälter ist als der See und es still ist |

Land- und Seewind eines kleinen Sees selbst (1 bis 2 km) ist vernachlässigt: kaum über 0,5 m/s zu erwarten.

## 4. Wind im Kleinen

**Belegt [S]**

- Das Kaimal-Spektrum (Kansas 1968) ist das gebräuchlichste für die bodennahe Schicht ([Kaimal 1972](https://apps.dtic.mil/sti/pdfs/AD0748543.pdf)).
- IEC 61400-1: Schwankung quer 0,8 und senkrecht 0,5 mal längs; Längenmaß `Λ = 0,7·z` bis 60 m ([WES 2018](https://wes.copernicus.org/articles/3/533/2018/wes-3-533-2018.pdf)).
- ECMWF-Böe: `U10 + 7,71·u*·f(z/L) + Konvektionsanteil`, Böe = 3-s-Höchstwert ([ECMWF](https://confluence.ecmwf.int/display/FUG/Section+9.3+Surface+Wind)).
- Eine Böe kommt mit scharfer Vorderkante und klingt langsamer ab ([Hayashi 1992](https://link.springer.com/article/10.1007/BF00120750)).
- Bei schwachem Wind pendelt die Richtung stark, unter 1,5 m/s in stabiler Nacht bis 90° ([HARMO](https://www.harmo.org/Conferences/Proceedings/_Paris/publishedSections/H13-067-abst.pdf), [Mortarini 2016](https://link.springer.com/article/10.1007/s10546-016-0165-6)).
- Rauigkeit: See 0,0002 m, Mischung aus Wald und offenem Land 0,5 m ([Davenport-Klassen](https://www.wikipedia.org/wiki/Roughness_length)).
- Windschutz reicht leeseitig 10 bis 30 Hindernishöhen ([USDA](https://www.fs.usda.gov/nac/documents/shelterbelts/complete.pdf)).

**Formeln im Modell [A]**

```
Profil      u(z) = u10 · ln((z-d)/z0) / ln((10-d)/z0)          See z0=0,0002; Wald z0=1, d=0,7·h
u*          = 0,4 · U / ln(10/0,05)                            Mischrauigkeit zwischen Wasser und Wald
sigma       = sqrt((2,4·u*·stabil)² + konv²) + 0,1·Zellenbö    konv = 0,55·sqrt(Sonnenstärke)
Bö (10 min) = U + 2,7·sigma + 0,22·Zellenbö + 0,35·Frontbö
Spektrum    S(f) = 4·(L/U) / (1 + 6·f·L/U)^(5/3)               L = 60 m längs, 20 m quer
schnell     40 Kosinuswellen 1/600 bis 1 Hz, feste Phasen aus dem Startwert
zusammen    u' = sigma·(0,80·schnell + 0,55·Stöße)   v' = 0,78·sigma·schnell_quer
Böenstöße   je 23 s mit 55 %: Anstieg 1 bis 4 s, Abklingen 4 bis 12 s, 0,5 bis 1,6 sigma
langsam     14 Wellen 2,5 bis 60 min, Amplitude 0,12·U + 0,1 + 0,25·sigma
Richtung    atan(v'/U) + Pendeln mit (5 + 18/(U+0,4))°, 6 bis 45°
wandern     Wind(x, t) = Wind(0, t − x_längs/U), quer Phasenversatz
Lee         Faktor = 1 − 0,6 · exp(−(x/(8·h))^1,3)             18 m Wald: 30 m → 0,47, 300 m → 0,96
```

Eine Summe fester Kosinuswellen lässt sich für jeden Zeitpunkt direkt ausrechnen. Ein Zufallsprozess (Ornstein-Uhlenbeck) müsste Schritt für Schritt laufen und könnte nicht springen.

## 5. Bild und Ton

- [S] Grün-gelber Gewitterhimmel: sehr hohe Wolke schluckt Rot, tiefe Sonne verstärkt es; Ursache nicht ganz geklärt ([Wisconsin](https://wxguys.ssec.wisc.edu/?p=4851), [EarthSky](https://earthsky.org/?p=2585)).
- [S] Regenbogen: Sonne im Rücken, Radius 42°, Nebenbogen 51°, dunkles Band dazwischen; bei Sonnenhöhe über 42° kein Hauptbogen ([WMO](https://cloudatlas.wmo.int/en/primary-rainbow.html), [COMET](https://meted.ucar.edu/ams/wim_2014/14a.html)). Mitte genau gegenüber der Sonne, Scheitelhöhe `42° − Sonnenhöhe`.
- [S] Wolkenblitze sind weltweit rund 75 % ([Rakov und Uman, Auszug](https://assets.cambridge.org/97811070/72237/excerpt/9781107072237_excerpt.pdf)). Ein Erdblitz dauert insgesamt 0,5 bis 1 s, seine Teilentladungen folgen im Abstand einiger zehn ms ([Preprint 2025](https://egusphere.copernicus.org/preprints/2025/egusphere-2025-4052/egusphere-2025-4052.pdf)).
- [S] Donner: Hohe Töne gehen mit der Entfernung verloren, fern bleibt Grollen ([Environment Canada](https://www.canada.ca/en/environment-climate-change/services/lightning/science/how-thunder-sounds.html), [NAP](https://books.nap.edu/read/898/chapter/34)). Hörweite 16 km ([NWS](https://www.weather.gov/source/zhu/ZHU_Training_Page/lightning_stuff/lightning2/thunder.html)) bis 25 km, Quellen uneinig. Knall bei quer liegendem Kanal, Rollen bei längs liegendem ([Wikibooks](https://en.wikibooks.org/wiki/Engineering_Acoustics/Thunder_acoustics)).
- [S] Gefahr für eine Spielfigur: 30-30-Regel ([University of Georgia](https://fieldreport.caes.uga.edu/news/use-30-30-rule-for-thunderstorm-safety/)). Nicht unter einzelne Bäume, nicht baden, in der Not in eine Senke hocken ([SMHI](https://www.smhi.se/kunskapsbanken/meteorologi/aska/skydd-mot-blixten)), nicht mit dem Boot hinaus ([TV4](https://www.tv4.se/artikel/tt-250714-askskydd1-0b9a6977/experter-gamla-radet-om-askan-en-skrona)).

Zahlen im Modell [A]:

| Größe | Regel |
|---|---|
| Wolkenzug | tief 0,85 × Druckwind, mittelhoch um 18° gedreht und 1,35-fach + 4 m/s, hoch aus rund 260° mit 15 bis 33 m/s |
| Unterkanten | Stratus 120 m, Cumulus 350–2600, Stratocumulus 400–1800, Nimbostratus 400–900 (3 km dick), Altocumulus 3400, Altostratus 2200–4200, Cirrostratus 7200, Cirrus 8500; Gewitterwolke 500–1500, 4 bis 10 km dick |
| Tropfendurchmesser | `0,9·R^0,21` mm (Marshall-Palmer), erste Gewittertropfen 3,5 mm, Niesel 0,35 mm |
| Sicht | `3/Sicht = 3/V_klar + 0,00033·R^0,65 + Niesel + Nebel + Dunst` je m; klar 40 km, hinter Kaltfronten 50 km, dunstig 8 km |
| Blitze | Anteil Wolke-Wolke 96 % im Aufzug, 75 % im Kern, 68 % beim Abzug; Erdblitz im Mittel 3 bis 4 Teilentladungen, 60 ms auseinander |
| Blitzhelligkeit | `1/(1 + (d/4 km)²)`, Wolkenblitz 0,55-fach |
| Donner | Verzug `d/343`, Dauer 3 bis 12 s + 0,9 s je km, Tiefpass `4000/(1 + d_km)^1,2` Hz (80 bis 4000), Knall unter 1,8 km, hörbar bis 14 bis 22 km |

[M] Ein Gewitter im Modell (Projektlauf): Aufzug Median 15 km Entfernung, 4 % Erdblitze; Böenfront 3 km, 27 %; Höhepunkt 8 km, 31 %, 3 Blitze je Minute; Abzug 21 km, nur 39 % noch hörbar.

Regen wäscht die Luft klar. Dunst „nach dem Regen“ entsteht nur bei Windstille über nassem Boden.

## 6. Das Modell

### 6.1 Schichten

```
Startwert ─ Lagenkette (hoch/flach/west/trog, je 1 bis 8 Tage, Übergang über ±7 h)
             ├─ Grundwerte: Druck, Grundwind, Temperatur- und Taupunktabweichung, Wolken, Dunst
             └─ Ereignisse: Tiefs, Fronten, Zellen, Nebelnächte
Druckfeld   p = p_Lage − Σ D·exp(−r²/2R²) − Σ A·exp(−(sqrt(q²+w²)−w)/160 km) + Rauschen + Tagestide + Böenfront
Wind        V_g = (1/(ρ·f)) k × ∇p   (ρ = 1,2; f = 2·Ω·sin(Breite))  + Grundwind  → Bodenfaktor, Ablenkung, Seewind, Zellen
Stunden     Frontkurven (Wolkenarten, Regen, Bö), Zellkurven (Turm, Amboss, Regen, Bö, Stille, Kälte, Druck, Blitz)
Tagesgang   Sonne, Temperatur, Quellwolken, Seewind, Nachtruhe, Nebel
Sekunden    Böen, Richtung, Blitze (Echtzeit)
```

Fronten: `q = −v·(t − t_Front)·3600`. A = 2,2 / 3,8 / 2,6 hPa und w = 70 / 8 / 35 km (warm / kalt / Okklusion). Der Druckgradient wechselt an der Rinne das Vorzeichen, deshalb dreht der Wind ohne Zusatzregel.

### 6.2 Startwerte der Großwetterlagen (Südwestschweden, Sommer) [A]

| Lage | Dauer h | Druck hPa | Druckwind m/s, aus | ΔT / ΔTaupunkt K | Cu / Sc / Ci / Ac | Folgt danach |
|---|---|---|---|---|---|---|
| hoch | 48–190 | 1020 | 2–6, W/SW/O/N | +1,0 (altert bis +2,6) / −1,3 | .36/.24/.28/.14 | flach .35, west .55, trog .10 |
| flach (schwülwarm) | 30–96 | 1011 | 1,5–4,5, SSO/SSW/O | +2,2 / +2,8 | .48/.24/.34/.26 | west .50, hoch .30, trog .20 |
| west | 48–170 | 1014 | 3,8–8, WSW/SW/WNW | −0,4 / +0,3 | .58/.76/.36/.48 | hoch .42, trog .30, west .15, flach .13 |
| trog (Rückseite) | 24–72 | 1008 | 4,2–8,2, WNW/NNW | −1,9 / −2,0 | .74/.34/.14/.18 | hoch .50, west .40, flach .10 |

- Jahresgang: `6,2 + 10,6·cos(2π(Tag − 200)/365)` °C, Taupunkt 5 K darunter plus Lagenwert.
- Tiefs im Westwetter alle 46 bis 100 h, Tiefe 9,5 ± 3,5 hPa, 8 bis 13 m/s schnell, 12 % ziehen südlich vorbei (breiter Regen, Wind dreht rückwärts), 1,8 % Sturmtief.
- Gewitter: bei schwülwarmer Lage an 78 % der Tage (1 bis 2 Zellen, 12:48 bis 19 Uhr), 42 % der Kaltfronten, 14 % der Rückseitenzellen, altes Hoch 8 % je Tag. Abstand zum Ort normalverteilt mit 7 bis 9 km Streuung: Die meisten Gewitter ziehen vorbei.
- Herbst, Winter und Frühling: nur Faktoren, **ungeprüfte Startwerte**.

[S] Vorbild für die Teilung in Zufallskette und abhängige Größen: Wettergeneratoren nach Richardson ([WGEN, USDA](https://ageconsearch.umn.edu/record/337558/files/ARS-114.pdf)).

### 6.3 Erzwungenes Wetter

`erzwinge(name, ab, dauer, zeitraffer)` legt einen Eingriff an, der mitgespeichert wird. Ablauf:

1. Grundwerte gleiten weich zum Ziel (Gewicht 0 auf 1 in 75 % der Aufbauzeit), der Luftdruck nur zu 45 %.
2. Natürliche Ereignisse werden mit demselben Gewicht verdrängt. Was während des Eingriffs erst begonnen hätte, erscheint gar nicht: Gewicht bei `max(jetzt, Ereignisbeginn)`. So taucht nichts mitten in seinem Ablauf auf.
3. Regen- und Gewitterlagen bekommen ein eigenes Ereignis mit vollem Lebenslauf. Der Zeitraffer rafft An- und Abmarsch, die Minuten um den Höhepunkt (−12 bis +30) höchstens 2,5-fach.
4. Danach in 2 bis 7 h (durch den Zeitraffer geteilt) zurück ins natürliche Wetter.

Beispiel „mach ein Gewitter“ mit Zeitraffer 8: Vorboten nach 3 min, Amboss und Donner nach 15, Stille nach 20, Böenfront nach 25, Abzug nach 38, vorbei nach 45 Spielminuten.

| Lage | Aufbau / Halten / Abklingen h | Höchstwerte in fünf Läufen ab 8. Juli, 13 Uhr [M]: Mittel / Bö m/s, Regen mm/h |
|---|---|---|
| sonnig, klar, heiter, leicht bewölkt | 2–2,5 / 6–8 / 4 | ruhig |
| wechselnd, stark bewölkt, bedeckt, tiefe Wolken | 2–2,5 / 5–6 / 4 | mäßiger Wind |
| Abendstimmung, glühender Abend | 2 / 3 / 3 | schwachwindig |
| dunstig, dichter Nebel, Morgennebel | 3 / 2–6 / 3–4 | still |
| windig | 3 / 6 / 4 | 7,9–8,7 / 12–13 |
| Niesel | 3 / 4 / 3 | rund 0,5 mm/h |
| Landregen | 5 / 5 / 4 | 8–11 / 13–17, 9–10 mm/h |
| Starkregen | 3,5 / 2 / 3 | 7–8 / 12–16, 31–34 mm/h |
| Schauer, nach dem Regen | 0,8–1,2 / 2 / 2–3 | |
| Gewitter | 3 / 1,8 / 2,5 | 5–6 / 13–15, 39 mm/h |
| Gewittersturm | 5 / 2,5 / 3 | 12–16 / 26–31, 56–62 mm/h |
| Sturm | 9 / 6 / 7 | 13–15 / 20–23, 9–15 mm/h |
| Orkan (natürlich nie) | 12 / 4 / 10 | 25–27 / 37–41, 14–21 mm/h |

## 7. Programm

`best-practices/gaming/code/wettermodell.py`: reine Standardbibliothek, ein Aufruf rund 0,3 bis 0,5 ms in Python. Der Ort ist Parameter, voreingestellt ein grob gerundeter Beispielpunkt.

```
python -X utf8 wettermodell.py --uhrzeit 14.9                                                   # jetzt
python -X utf8 wettermodell.py --startwert 7 --tag 2025-07-20 --uhrzeit 0 --stunden 48 --schritt 2   # Verlauf
python -X utf8 wettermodell.py --tag 2025-07-08 --uhrzeit 13 --erzwinge gewitter --zeitraffer 8 --stunden 1 --schritt 0.1
python -X utf8 wettermodell.py --breite 54.0 --laenge 10.0 --start 2025-05-01 --json              # anderer Ort, alle Größen
python -X utf8 wettermodell_pruefung.py statistik | boeen | stetig | bilder | alles --ziel ORDNER
```

```python
import wettermodell as W
W.ort_setzen(breite=54.0, laenge=10.0, start='2025-05-01')   # einmal vor dem ersten Aufruf
e = [W.erzwinge('gewitter', spielzeit, zeitraffer=8)]        # Liste gehört in den Spielstand
l = W.wetter(startwert, spielzeit, echtzeit, e)              # alle Größen
t = l['tabelle']                                             # Felder der Zustandstabelle + wind_wolken, windrichtung_rad, zustand
W.boen(startwert, echtzeit, l, x_ost, y_nord)                # Wind an einem anderen Ort (die Böe läuft durch)
W.blitze(startwert, t0, t0 + 4, l['blitz_je_min'], l['zellen'])
W.gefahr(l, auf_wasser=True)
```

`wetter()` liefert: Druck und 3-h-Tendenz, Temperatur, Taupunkt, Feuchte, Windmittel, Richtung, Wind jetzt, Bö, Wolkenschichten (Gattung, Deckung, Unterkante, Dicke, Zug), Regen, Art, Tropfengröße, Sicht, Nebel, Licht, Blitze, Zellen und Regenvorhänge (Entfernung, Richtung), Regenbogen, Nässe, Pfützen, Kronennässe, Lage in Worten, Vorzeichen, Gefahr.

Geprüft: Mit denselben Ortswerten stimmen 400 zufällige Aufrufe über alle Lagen, Zeitraffer und Jahreszeiten bitgleich mit der Projektfassung überein.

**Anderer Ort, Reihenfolge:** `ort_setzen()` (Breite, Länge, Zeitzone, Seetemperatur, `klima_t`, Küstenrichtung) → Normalwerte der nächsten Station besorgen → `wettermodell_pruefung.py statistik` → Temperatur über `klima_t` und `t` der Lagen, Regenmenge über `regen_max` und Tiefabstand, Gewitter über `gewitter`, Wind über `vg` und `Z0_ORT` nachstellen. Südhalbkugel und Tropen passen nicht zu diesem Aufbau.

## 8. Umsetzung in Spielen

- [S] *Ghost of Tsushima*: Wind aus globaler Richtung plus örtlichen Wirbeln, bewusst vereinfacht ([GDC 2021](https://gdcvault.com/play/1027350/Blowing-from-the-West-Simulating), [Bericht](https://gamedeveloper.com/design/using-vorticles-to-simulate-wind-in-i-ghost-of-tsushima-i-)). *Horizon*: Wolken aus Wetterkarte und Rauschen, unter 2 ms auf der PS4 ([Nubis](https://www.guerrilla-games.com/read/nubis-evolved)). *Red Dead Redemption 2*: Himmel, Wolken, Gewitter in einem Verfahren (nur [zweitrangig belegt](https://app.cinevva.com/blog/2026-05-04-volumetric-clouds-and-weather)).
- **Nach C++:** nur `hash32`, Grundrechenarten, `exp`, `log`, `cos`. Kurven als CurveTable, Wörterbücher als Strukturen. Die Zwischenspeicher werden Felder, die Nässe ein Ringpuffer über 14 h.
- **Takte:** langsame Größen 1- bis 2-mal je Sekunde, Böen 10-mal, Blitze im **4-s-Raster** abholen. Ein anderes Fenster zählt Blitze an den Grenzen doppelt oder gar nicht.
- **Wer welchen Wind bekommt:** Wellen, Schaumschwelle und Wolken den langsamen Wind, Bäume, Gras, Flammen und Klang die Sekundenböe.
- **DynamicWind** bringt eigene Böen mit (0,5- bis 1,5-fach). Ihm nur den langsamen Wind geben und die wandernde Böe aus `boen()` über eine Directional-Kraft, sonst doppelte Böen.
- **Muster, die mit `Zeit × Wind` laufen,** springen bei veränderlichem Wind. Weg aufsummieren oder feste Drift.
- **Eine Wolkenkomponente in Unreal:** `unterkante_km`, `dicke_km`, `extinktion` sind gewichtete Mittel aller Schichten. Cirrus, Amboss und Regenvorhänge brauchen eine eigene Darstellung.
- **Sonnenstand** aus dem Himmelssystem nehmen; die Näherung im Modell reicht nur fürs Wetter.

Zusätzliche Zeilen für die Zustandstabelle in `naturwelt-wetter-licht-himmel.md`, 7.2 (gleiche Spalten, Startwerte [A]). `auf_tabelle()` vergibt diese Namen:

```python
#                    deck bank turm  unter dicke ext   licht sicht  abfall g    see  regen tropf wind boe blitz  Ton: wind well regen voeg mueck
    'leicht_bewoelkt': (.38, 0, .45, 1.6,  .7,  .040, .85, 32000, .10, .20, 0,   0,  1.0,  3.0,  6, 0,   .30, .30, 0,   .9, .3),
    'stark_bewoelkt':  (.78, 0, .4,  1.1,  1.4, .060, .35, 20000, .11, .20, 0,   0,  1.0,  5.0,  9, 0,   .50, .50, 0,   .6, .2),
    'tiefe_wolken':    (.92, 0, .15, .25,  .6,  .060, .15, 6000,  .14, .30, .05, 0,  1.0,  3.0,  6, 0,   .35, .35, 0,   .4, .1),
    'windig':          (.48, 0, .4,  1.3,  .9,  .048, .75, 35000, .10, .20, 0,   0,  1.0,  9.0, 14, 0,   .80, .80, 0,   .4, 0),
    'landregen':       (1.0, 0, .1,  .5,   2.0, .070, .10, 4500,  .13, .30, .05, 4,  1.6,  4.0,  7, 0,   .45, .50, .55, .1, 0),
    'starkregen':      (1.0, 0, .5,  .45,  3.5, .090, .06, 1800,  .13, .35, .05, 35, 3.0,  7.0, 12, 0,   .70, .75, 1.0, 0,  0),
    'sturm':           (.90, 0, .6,  .6,   2.2, .080, .14, 9000,  .11, .25, 0,   2,  1.5, 17.0, 26, 0,   1.0, 1.0, .35, 0,  0),
    'orkan':           (1.0, 0, .7,  .45,  2.8, .090, .10, 4500,  .12, .28, 0,   6,  1.8, 29.0, 42, 0,   1.0, 1.0, .5,  0,  0),
    'gewittersturm':   (1.0, 0, 1.0, .55,  7.0, .110, .03, 1800,  .12, .30, 0,   32, 3.2, 19.0, 30, 4.0, 1.0, 1.0, 1.0, 0,  0),
    'dichter_nebel':   (.30, 0, .1,  1.2,  .5,  .030, .45, 120,   .35, .70, 1.0, 0,  1.0,  .6,   1, 0,   .05, .05, 0,   .5, .2),
    'dunstig':         (.25, 0, .2,  1.6,  .6,  .035, .80, 7000,  .08, .45, .1,  0,  1.0,  1.5,  3, 0,   .15, .20, 0,   .9, .6),
    'gluehender_abend':(.42, 0, .2,  2.6,  .5,  .026, .75, 11000, .10, .35, 0,   0,  1.0,  1.5,  3, 0,   .15, .20, 0,   .7, .6),
```

## 9. Prüfverfahren und Ergebnisse

**Reihenfolge:** 1. Klimastatistik über 16 Sommer, 2. Böen und Spektrum, 3. größter Sprung je Minute (natürlich und erzwungen), 4. Wiederholbarkeit nach weitem Vorspulen, 5. erst dann Verlaufsbilder ansehen.

### 9.1 Klima [M] (je 16 Sommer = 1472 Tage, Schritt 20 min)

| Größe | Beispielort der Datei: Juni / Juli / Aug. | Projektlauf: Juni / Juli / Aug. | Vergleich | Urteil |
|---|---|---|---|---|
| mittlerer Höchstwert °C | 20,4 / 21,4 / 20,0 | 20,1 / 21,6 / 19,6 | 19 / 20 / 19 (+1 K heute) | passt |
| mittlerer Tiefstwert °C | 10,1 / 11,7 / 11,2 | 9,8 / 11,9 / 11,0 | 9 / 11 / 10 (+1 K) | passt |
| Mittel °C | 15,3 / 16,6 / 15,6 | 15,0 / 16,8 / 15,3 | Juli 16 bis 17 | passt |
| Niederschlag mm | 68 / 103 / 71 | 83 / 78 / 92 | 75 bis 85 | passt im Sommermittel |
| Regentage ab 1 mm | 9,1 / 10,4 / 9,2 | 10,1 / 10,4 / 10,6 | rund 10 | passt |
| Sonnenstunden | 250 / 235 / 213 | 247 / 242 / 202 | Göteborg Juli 246 | passt |
| Gewittertage im Sommer | 10,4 | 10,5 | Ziel 10 bis 15 | unteres Ende |
| Bewölkung | 55 % | 57 % | 59 % | passt |
| Regenstunden | 8,2 % | 8,9 % | keine Quelle (erwartet 5 bis 10 %) | plausibel |
| Druck hPa | 1012,7 ± 7,1 (985–1029) | 1012,2 ± 7,2 (985–1030) | 1011,5–1014, Juli nie unter 977 | passt |
| 3-h-Tendenz hPa | Median 0,54, 99 % unter 4,1, höchstens 7,3 | 0,55 / 4,1 / 7,5 | keine Quelle | plausibel |

Die beiden Läufe unterscheiden sich nur im Startdatum und in wenigen Ortswerten. Der Monatsniederschlag schwankt trotzdem um 20 bis 30 %: **16 Sommer reichen für Temperatur und Druck, nicht für Regen je Monat.** Dafür den ganzen Sommer vergleichen oder mehr Sommer rechnen (`--sommer 60`).

Tage (Projektlauf): 24 % sonnig, 48 % wechselnd, 28 % trüb, 8 % wolkenlos; 7,6 % mit 25 °C oder mehr; Nebel an 14 % der Morgen.

### 9.2 Wind [M]

- Mittel 2,7 bis 2,8 m/s (nachmittags 3,3 bis 3,4, nachts 1,9 bis 2,0); 95 % unter 6,1; 99 % unter 8,0; höchstes Mittel 14,7 bis 15,6, höchste Bö 23 bis 26.
- Tage mit Mittel ab 10,8 m/s: 1,0 bis 1,3 je Sommer; ab 13,9 m/s: 0,2 bis 0,25; Böen ab 25 m/s: höchstens alle 16 Sommer einmal.
- Richtung: SW 35 %, W 25 %, S 17 %, NW 8 %, übrige je 3 bis 5 %. **Ohne Messvergleich**, Ost und Nord wirken eher niedrig.
- Böenfaktor (3 s zu 10 min) 1,55 bis 1,61, nachts 1,47, nachmittags 1,61 bis 1,66; Turbulenzgrad 0,24; Richtungsstreuung 12 bis 13°.
- Spektrum: Steigung −1,81 über 0,15 Hz (Kaimal −1,67), Leistung 1,26-fach über Kaimal zwischen 0,02 und 0,5 Hz, darunter absichtlich mehr (Minutenböen). Einzelne Zacken stammen von der festen Zahl Wellen.

### 9.3 Stetigkeit [M]

- Größter Sprung je Minute über 30 natürliche Tage: Bedeckung 0,015, Licht 0,014 bis 0,03, Temperatur 0,8 K, Druck 0,36 hPa, Wind 1,7 m/s, Regen 11 mm/h (Einsatz eines Gewitters).
- Erzwungen ebenso ohne Schnitt. Bei Zeitraffer 8 ist der Einsatz der Böenfront steil: bis 9 m/s (Bö 10) und 18 mm/h je Spielminute.
- Derselbe Aufruf nach weitem Vorspulen ist identisch.

### 9.4 Verlaufsbilder

`wettermodell_pruefung.py bilder` zeichnet je Lebenslauf sieben Felder untereinander (Wolken je Gattung, Regen und Blitze, Wind mit Böenband, Richtung, Temperatur und Taupunkt, Druck, Sicht und Licht) und sucht passende Beispiele selbst aus dem Modell heraus. Worauf achten:

| Bild | Muss zu sehen sein |
|---|---|
| Wärmegewitter | Türme → Amboss → Stille → Böe → Starkregen → Abzug, Drucknase an der Front |
| Frontgewitter | Drucksturz, Sprung, Abkühlung ohne Erholung, Winddrehung |
| Dauerregen | Ci → Cs → As → Ns, Warmsektor, V-förmiger Druckverlauf |
| Nebel | Aufbau nach Mitternacht, dicht um Sonnenaufgang, weg am Vormittag |
| Schönwetter | Nachtruhe, Quellwolken, Winddrehung durch den Seewind |
| Erzwungen | voller Aufbau, weiche Rückkehr |

## 10. Fallen beim Bau eines Wettermodells

- **Wolkendeckung an die schubweise Regenstärke gekoppelt:** Die Wolke flackert. Sie muss der glatten Regenkurve folgen, nicht den Schüben. Dasselbe gilt für Temperatur und Taupunkt.
- **Zufall je Kalendertag mit gleitendem Fenster:** auch Vortag und Folgetag auswerten, sonst springt der Wert um Mitternacht.
- **Linearer Zeitraffer** staucht auch die Böenfront auf Sekunden (−7 K je Spielminute). Den Höhepunkt gesondert begrenzen.
- **Eingriff verdrängt Ereignisse nur nach dem jetzigen Gewicht:** Danach taucht eine Front mitten in ihrem Ablauf auf. Das Gewicht bei `max(jetzt, Beginn des Ereignisses)` nehmen.
- **Zwischenspeicher ohne alle Schlüssel:** Startwert, Eingriffe (mit Nummer) und Ort gehören in den Schlüssel oder leeren den Speicher.
- **Sekundenböe an die Wellen gegeben:** Der See pumpt. Wellen brauchen Minuten.

## Erprobt im Editor (25.12.2026, Unreal 5.9.0)

- **„Sofort“ heißt Höhepunkt:** Eine Lage mit Zeitraffer 90 in die Vergangenheit zu legen, zeigt einen Sturm, der schon durchgezogen ist. Für den Sofort-Einstieg Zeitraffer 1 nehmen und den Zeitpunkt mit stärkstem Wind, Regen oder Nebel suchen (43 Stützstellen, 0,5 s).
- **Laufende Werte nie über `update_material_instance`:** am großen Wassermaterial über 10 s je Aufruf. Mit Laufzeitkopien (MID) 1 s statt 45 s je Wetterbefehl. Vor dem Speichern der Karte die gespeicherten Instanzen zurücksetzen.
- **Grauer Dunst unter geschlossener Decke:** Unreal färbt fernen Dunst auch bei Sturm blau. `AerialPespectiveViewDistanceScale` bis 0,25 senken und die Umgebungsfarbe des Höhennebels auf rund (1,5 / 1,03 / 0,68) ziehen, beides mit smoothstep(0,6 bis 0,95) der Bewölkung.
- **Wellenrichtung träge nachdrehen** (rund 0,2 rad je Minute), sonst springen die Phasen.
- **Zurückgelegten Weg statt Wind mal Zeit** für Wolkenzug und Windfelder.
- **Nasser Uferfels** bis zur Auflaufhöhe: Nassgrenze = 5 cm + 0,6 x Wellenhöhe, weich bis 22 cm + 1,25 x Wellenhöhe, mit Rauschen.
- **Kräuselwellen im Sturm überall:** Glatte Flecken zwischen Böenfeldern gibt es nur unter etwa 5 m/s.

## 11. Widersprüche und offene Punkte

- **Zustandsfolge:** `plan()`, `FOLGE` und `blitze()` in `naturwelt-wetter-licht-himmel.md` (7.2) würfeln Zustände in 2-Stunden-Blöcken. Dieses Modell ersetzt sie. Die Zustandstabelle selbst bleibt als Anzeige- und Abbildungsschicht gültig.
- **Übergänge:** Dort 10 bis 20 Spielminuten je Wechsel, hier folgt jede Größe ihrem Lebenslauf (Minuten bis viele Stunden). Für schnelle Vorschau genügt das Mischen.
- **Wolkenzug:** Dort 1,5- bis 2-mal Bodenwind, hier 0,85 × Druckwind. Am Tag ist das rund 2-mal Bodenwind, in klarer Nacht fast 4-mal: Oben zieht es weiter, unten ist es still.
- **Sturm:** Tabellenwert 17 m/s Mittel gegen 13 bis 15 m/s im Modell. Für den Sommer gilt der kleinere Wert.
- **Böenfaktor:** `naturwelt-wind-und-bewegung.md` nennt 1,3 über Wasser und 2,0 bis 2,5 über Wald. 1,6 liegt für eine Stelle zwischen beiden dazwischen.
- Kein Strömungsmodell: Werte gelten nur für den Ort, dazu laufende Böen.
- Windklima, Richtungsrose und Regenstunden ohne Messvergleich. Beste nächste Quelle: Stundenwerte der nächsten amtlichen Station.
- Herbst, Winter, Frühling nur Startwerte; Schneedecke, Eis und Reif fehlen.
- Der Lebenslauf ist je Zellenart eine feste Kurve; Stärke, Bahn und Tempo wechseln, die Form nicht. Mehrzellengewitter entstehen nur durch zwei Zellen nacheinander.
- Zwischen Schauern und bei Westlage bleibt das Licht eher trüb (viel Stratocumulus), im Bild prüfen.
- Bei Eingriffen ändert sich der Luftdruck schneller als in echt.

## Quellen

Links stehen an den Werten. Aus dem Gedächtnis und nicht nachgeprüft: Stull (Grenzschicht), Rakov und Uman (Teilentladungen). Für die Klimanormalwerte in Abschnitt 1 wurde der Name der Station und der Landschaft bewusst weggelassen; für den eigenen Ort die nächste Station des Wetterdienstes nehmen.

## Nachtrag 26.12.2026: Ortswind, Umweltreaktion, Sonnenlauf (Unreal 5.9)

Kennzeichen: [B] belegt, [Q] Engine-Quelltext, [S] Suchauszug, [A] abgeleitet.

- **Ortswind = langsamer Wind × Windschatten × Böenfeld**, eine Funktion für Wasser, Pflanzen, Boot, Rauch, Fahne und Klang, im Spielcode und im Material gleich. Große Spiele: grobe Strömungssimulation (God of War, AC Shadows) oder globaler Wind plus Rauschen (Ghost of Tsushima, [Game Developer](https://gamedeveloper.com/design/using-vorticles-to-simulate-wind-in-i-ghost-of-tsushima-i-) [B]). Für ein vorhersagbares Lagenmodell reicht der zweite Weg.
- **DynamicWind (5.9) kennt nur einen globalen Wind.** Örtlich wirken höchstens 15 Kräfte je Baum und vier 3D-Texturen (ab 3 m/s), beides nur auf 256 hochgestufte Instanzen je Netz. [Q]
- **Wandernde Sonne mit virtuellen Schattenkarten:** Eine Stufe kostet zwei volle Neuzeichnungen und ist sichtbar (0,25° = 17 cm bei 40 m Abstand). Dreht das Licht in jedem Bild, nimmt die Engine von selbst den Weg ohne Speicher. [Q] Winkel je Sekunde = 5,5 / Tageslänge in Minuten.
- **Nässe als getrennte Wassermengen** führen: Film 0,5 mm, Boden 4 mm, Pfütze 8 mm, Kronen; gemeinsame Verdunstung `0,06 + 0,40·Sonne + 0,03·Wind` mm/h. Pfützen müssen länger halten als der nasse Film. [A]
- **Nebel nach Regen:** Regen am Tag, abends klar, schwacher Wind ergibt sehr wahrscheinlich Nebel; Wind löst ihn auf [S]. Mit Ortswind bleibt er von selbst in windstillen Buchten liegen. [A]
- **Zufälliger Spielbeginn:** Startwert, Tag und Stunde in den Spielstand, nicht in die Einstellungen; nie mit Blitz oder Gefahr beginnen. [A]
