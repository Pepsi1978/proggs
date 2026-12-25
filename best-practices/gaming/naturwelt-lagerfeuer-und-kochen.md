# Naturwelt: Lagerfeuer, Holz und Kochen

**Stand:** 25.12.2026 17:52 · **Gültig für:** Rechenmodell unabhängig von der Engine (C++20), Bildteil für Unreal Engine 5.9.0. Feuer im Spiel gelaufen, Kochen nur gerechnet

## Kurzcheck

- **Flammenhöhe:** `L = 0,235·Q^0,4 − 1,02·D` (Q in kW, D in m). Fünf Scheite bringen 10 bis 30 kW und 0,3 bis 0,7 m.
- **Flackern:** `1,5/√D` Hz, bei kleinen Feuern rund 2,7 Hz, Helligkeit schwankt nur um 11 bis 15 %.
- **Licht:** kleines Feuer in 1 m: Kiefer 20 lx, Fichte 23 lx, Birke 46 bis 60 lx.
- **Glut:** 800 bis 930 °C, 1 kg glüht stundenlang; Glut und Funken wachsen mit dem Wind.
- **Brenndauer** wächst mit der Dicke hoch 1,3 bis 1,5. Ein einzelnes Scheit ohne Glut geht aus, drei halten sich.
- **Nasses Holz** ab 29 % Feuchte brennt nicht allein und raucht vielfach stärker.
- **Flamme als Raumkasten im Shader** statt Karten oder Niagara: räumlich, auch von oben, von Scheiten verdeckt.
- **Nie Zeit mal Wind im Material:** Weg aufsummieren, sonst springt der Rauch bei jeder Böe.
- **Steinring:** Steine unten anlegen und oben einzeln mit Physik fallen lassen, Kontakte messen (`code/steinring_physik.py`).
- **Garzeiten:** Barschfilet 4 bis 6 min, Barsch ganz 15 bis 20 min, 1 l Wasser auf dem Spirituskocher 9 bis 14 min.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-klangsynthese.md`, `naturwelt-wind-und-bewegung.md`, `naturwelt-spuren-lose-dinge-stossklang.md`, `code/kerne/README.md`.

**Kennzeichen:** Die Tabelle in Abschnitt 2 sagt je Zeile, ob eine Quelle dahintersteht und ob Zahlen daran nachgestellt wurden („eingestellt“ = kein unabhängiger Beleg).

## 1. Aufbau, der sich bewährt hat

- **Rechenkern ohne Engine** (`code/kerne/FeuerKern`, `KochKern`): je Scheit Masse, Dicke, Feuchte, Holzart, Temperatur und Kohle, dazu Glutbett, Asche, Flamme, Rauch, Funken und Licht. In Sekunden gegen Messwerte prüfbar.
- **Flamme als ein Kasten:** Der Pixel-Shader geht in 52 Schritten durch leuchtenden Ruß. Dadurch räumlich von jeder Seite und von oben, und die Scheite verdecken sie richtig. Die Helligkeit ist die gerechnete Kerzenstärke, nicht geschätzt. Kein Niagara nötig.
- **Rauch und Funken** sind Karten, deren Ort das Spiel mit dem wirklichen Wind samt Böen rechnet. **Nie Zeit mal Wind ins Material schreiben:** Ändert sich der Wind, springt sonst alles. Stattdessen den zurückgelegten Weg aufsummieren und übergeben.
- **Glut nur in Spalten** und unter den Scheiten; die Asche liegt oben. Mittags ist eine Flamme fast unsichtbar, das ist richtig.
- **Holz ist ein Gegenstand:** suchen, sägen, spalten, tragen, stapeln, trocknen. Nasses Holz (29 %) brennt ohne Hilfe nicht.
- **Kochen:** Wärme in elf Schichten durch das Gargut, Bräunung je Seite, Pfanne und Topf stehen auf den wirklichen Steinen (Randhöhe mit Strahlen messen).
- **Tragen über zwei schmale Schnittstellen** (Ding, Träger): So lassen sich Holz, Steine und Boot später mit demselben Bauteil tragen.

## 2. Prüfwerte

| Prüfung | gerechnet | Quelle sagt | meine Toleranz | Einheit | Quelle | eingestellt | Ergebnis |
|---|---|---|---|---|---|---|---|
| Heskestad, größte Abweichung | 4,06e-06 | 0 | 0 bis 0,0001 | m | Heskestad |  | im Bereich |
| Flackertakt, größte Abweichung | 2,03e-05 | 0 | 0 bis 0,001 | Hz | Cetegen |  | im Bereich |
| Leuchtdichte glühender Körper gegen Planck, 1000 bis 2000 K | 0,0905 | Faktor 1 | 0 bis 0,18 | ln | Planck, CIE 1931 |  | im Bereich |
| Neigung ab 1,5 m/s gegen AGA | 4,43e-05 | 0 | 0 bis 0,2 | Grad | AGA in FERC-Bericht |  | im Bereich |
| Neigung bei 0,1 m/s | 4,15 | klein | 0 bis 10 | Grad |  |  | erwartet |
| Feuer aus 5 Kieferscheiten, Leistung nach 6 bis 40 min | 14,4 | 10 bis 30 | 8 bis 30 | kW | Holzstapel 23 kW aufwärts (NIST) |  | im Bereich |
| 2 kg Laubholz auf Glut, bis alles ausgegast ist | 36 | 46 bis 57 (ganz verbrannt) | 33 bis 60 | min | BSRIA 101501 | ja | nur Toleranz |
| mittlere Leistung derselben Auflage (Gas und Kohle) | 13,2 | 8,9 bis 10,8 | 7 bis 15 | kW | BSRIA 101501 | ja | nur Toleranz |
| nasses Holz (29 % Wasser) gegen trockenes, Flamme über 40 min | 0 | 0,14 („brennt ohne Hilfe nicht“) | 0 bis 0,35 |  | BSRIA 101501 | ja | nur Toleranz |
| Zeit bis 80 % Abbrand wächst mit Dicke hoch | 1,32 | 1,3 bis 1,5 | 1 bis 1,65 |  | Steward 1981 |  | im Bereich |
| Massenrückgang 5-cm-Holz im Stapel | 5,71 | 3,7 bis 7,3 | 3,5 bis 7,5 | g/m²s | Edinburgh 2020, NBS |  | im Bereich |
| Abbrandtiefe 5-cm-Holz | 0,797 | 0,65 (Bauholz) bis 1,0 | 0,55 bis 1,1 | mm/min | Eurocode 5, Slowakei 2021 |  | im Bereich |
| Einzelnes Scheit ohne Glut geht aus nach | 1 | wenige | 0 bis 8 | min | Erfahrung | ja | erwartet |
| Drei Scheite halten sich, Leistung nach 15 min | 7,15 | > 3 | 3 bis 25 | kW | Erfahrung | ja | erwartet |
| 900 g Äste nach und nach: Flammenhöhe | 0,352 | 0,40 bis 0,45 | 0,25 bis 0,55 | m | Medina-Alcaide 2021 |  | nur Toleranz |
| Flammenhöhe 5 Scheite, 6 bis 40 min, über dem Holz | 0,353 | 0,3 bis 0,7 | 0,28 bis 0,8 | m | eigenes Video, 463 Bilder |  | im Bereich |
| Flackertakt dabei | 2,64 | 1,0 bis 4,5, Schwerpunkt 2,7 | 2 bis 3,5 | Hz | eigenes Video, 463 Bilder |  | im Bereich |
| Licht kleines Feuer, Kiefer | 21 | 20,3 | 12 bis 30 | lx in 1 m | Hoare 2020, EXARC | ja | im Bereich |
| Licht kleines Feuer, Fichte | 20,6 | 22,8 | 13 bis 33 | lx in 1 m | Hoare 2020, EXARC | ja | im Bereich |
| Licht kleines Feuer, Birke | 55,9 | 45,6 bis 60 | 30 bis 70 | lx in 1 m | Hoare 2020, EXARC | ja | im Bereich |
| Glut am Feuer, größte Temperatur | 942 | 800 bis 930 | 750 bis 990 | °C | EXARC (Hoare) | ja | nur Toleranz |
| 1 kg Glut glüht sichtbar (über 750 K) | 205 | Stunden | 90 bis 360 | min | Erfahrung | ja | erwartet |
| Schwebstaub trockenes Holz | 2,45 | 2,0 bis 2,2 (gut), 11,8 (üblich) | 1,5 bis 12 | g/kg | EPA, USFS | ja | im Bereich |
| Schwebstaub bei 50 % Feuchte | 43,7 | deutlich mehr | 4,4 bis 80 | g/kg |  |  | erwartet |
| Landregen 10 mm/h: Leistung nach 15 min gegen trocken | 0,955 | etwas weniger | 0,7 bis 1,01 |  | Verdampfungsleistung |  | erwartet |
| Wolkenbruch 40 mm/h: dasselbe | 0,722 | deutlich weniger | 0,2 bis 0,92 |  | Verdampfungsleistung |  | erwartet |
| Glut 60 min nach Beginn des Wolkenbruchs | 288 | aus | 280 bis 400 | K |  |  | erwartet |
| Funken bei 15 m/s gegen 2 m/s | 23,5 | viel mehr | 4 bis 40 | -fach | Vorgabe |  | erwartet |
| Barschfilet 10 mm, Pfanne 180 °C | 3,1 | 4 bis 6 (2 bis 3 je Seite) | 3 bis 6,5 | min | Fulton Fish Market | ja | nur Toleranz |
| Hechtfilet 15 mm, 175 °C | 5,7 | 6 bis 10 (3 bis 5 je Seite) | 5,5 bis 10,5 | min | Tasting Table | ja | nur Toleranz |
| Barsch ganz, 160 °C | 17,4 | 15 bis 20 | 12 bis 22 | min | Missouri Dept. of Conservation | ja | im Bereich |
| Hechtstück 30 mm, 160 °C | 17,3 | 10 bis 14 (8 bis 10 je Zoll) | 9 bis 18 | min | Grillregel |  | nur Toleranz |
| Barsch am Stock über Glut | 13,4 | 10 bis 20 | 9 bis 21 | min | Tasting Table, Reflections |  | im Bereich |
| Bockwurst am Stock über Glut | 9,2 | 5 bis 10 | 3,5 bis 11 | min | Erfahrung |  | erwartet |
| 1 l Wasser, Spirituskocher | 13,1 | 9 bis 14,5 | 8,5 bis 15 | min | Trangia, Outdoor Life | ja | im Bereich |
| 1 l Wasser, Lagerfeuer mittel | 5,67 | 6 bis 15 | 4 bis 16 | min | Wirkungsgrad 14 bis 15 % (Jetter) | ja | erwartet |
| 100 ml Spiritus brennen | 25,9 | 25 | 23 bis 28 | min | Trangia | ja | im Bereich |
| 1 l Wasser, Zweige im Kocher (Hobo) | 13,1 | 8 bis 20 | 6 bis 22 | min | geschätzt | ja | erwartet |

Abweichungen des Modells: 2 kg Laubholz gasen in 36 statt 46 bis 57 Minuten aus; Glut wird bis 942 °C heiß, gemessen wurden höchstens 930.

## 3. Quellen

Durch Suche belegt: Flammenhöhe L = 0,235 Q^0,4 − 1,02 D ([arXiv 2008.12209](https://arxiv.org/pdf/2008.12209)); Flackern 1,5/√D ([arXiv 1803.10400](https://arxiv.org/pdf/1803.10400)); Neigung nach American Gas Association ([FERC](https://ferc.gov/sites/default/files/2020-04/RecommendedParametersforSolidFlameModelsforLandBasedLNGSpills.pdf)); offenes Feuer mit 2 kg Holz, trocken und nass ([BSRIA 101501](https://assets.publishing.service.gov.uk/government/uploads/system/uploads/attachment_data/file/933099/burning-wood-consult-bsria-report1.pdf), Brenndauer daraus abgeleitet: Leistung durch Wirkungsgrad und Heizwert); Brenndauer mit Dicke hoch 1,3 bis 1,5 ([Steward 1981](https://www.frames.gov/catalog/38407)); Ausgehen bei 3,7 bis 3,9 g/m²s ([Fire Technology 2020](https://rd.springer.com/content/pdf/10.1007/s10694-020-01002-z.pdf)); Heizwert der Gase 12,5 MJ/kg ([Luke](https://jukuri.luke.fi/bitstreams/00ce02a9-2756-483f-97ac-1698ecec6f32/download)); Abbrandtiefe 0,65 mm/min ([Eurocode 5](https://orbi.uliege.be/bitstream/2268/15085/1/2008%20Assessment%20of%20Eurocode%205%20charring%20rate%20calculation%20methodls%20-%20SiF.pdf)); Lux je Holzart und Temperaturen ([EXARC](https://exarc.net/ark:/88735/10799)); Flammenhöhe eines kleinen Feuers ([PLOS ONE 2021](https://journals.plos.org/plosone/article?id=10.1371/journal.pone.0250497)); Glut und Funken mit der Wurzel des Windes ([IAFSS 2017](https://www.pure.ed.ac.uk/ws/files/34409881/IAFSS17_Paper_202_revised_manuscript.pdf)); Schwebstaub ([EPA](https://www.epa.gov/system/files/documents/2023-11/iec_28sept2023_urbanski_508.pdf), [USFS](https://research.fs.usda.gov/firelab/articles/measuring-smoke-smokeless-recreational-fire-pits)); Bräunung von Fisch, 51 kJ/mol ([J-STAGE](https://www.jstage.jst.go.jp/article/fstr/20/1/20_85/_html/-char/en)); Garzeiten ([Tasting Table](https://www.tastingtable.com/1611778/how-long-roast-whole-fish-fire), [Missouri](https://mdc.mo.gov/blogs/discover-nature-notes/campfire-recipes)); Spirituskocher ([Trangia](https://trangia.se/en/support/guides/all-about-our-burners/guide-spirit-burner/)).

Eigene Messung an einem Video (463 Bilder): Die Helligkeit eines kleinen Feuers schwankt um 11 bis 15 %, Schwerpunkte 1,0 / 1,7 / 2,7 / 4,5 Hz.

**Aus dem Gedächtnis, im Netz nicht bestätigt:** Rückgang 2,2·10⁻⁶ · D^−0,6 (nur der Exponent 0,6 ist belegt), Anbrennzeit nach Babrauskas, Auftriebsfahne nach McCaffrey, Rauchschwächung 4,5 m²/g, Strahlungsanteil 30 % (nur ein Forumsbeitrag). **Eigene Annahmen:** Windschutz 0,3, Tempo der Säge, Zahl der Axthiebe, Funkenmenge je Holzart, Trocknen im Stapel, Kerzen je kW (an EXARC eingestellt, dort fehlt die Holzmenge).
