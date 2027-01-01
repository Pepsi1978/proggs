# Naturwelt: Wind und Bewegung von Bäumen, Sträuchern, Gras und Schilf

**Stand:** 25.12.2026 15:35 · **Gültig für:** Naturwerte für jede Engine und jede Animation, Technikteil für Unreal Engine 5.9.0 (DynamicWind ist dort experimentell).
**Herkunft:** Webrecherche plus Engine-Quelltext. Die Codebausteine sind Entwürfe und im Editor nicht geprüft.

**Kennzeichen:** [B] belegt, Quelle selbst gelesen · [S] nur Suchauszug der Quelle · [Q] Engine-Quelltext 5.9.0 · [A] abgeleitet, gerechnet oder geschätzt, vor Verlass prüfen.
`U` ist immer das mittlere Windtempo in 10 m Höhe über See oder offenem Land.

## Kurzcheck

- **Frequenz eines Nadelbaums:** `f ≈ 0,095 + 2,66·BHD/H²` für Kiefer (BHD in cm, H in m), mit 3,43 statt 2,66 für andere Nadelbäume. 15-m-Kiefer im Bestand 0,30 Hz, 6 m 0,6 Hz, 2 m 1,6 Hz. Laubbäume mit Laub 0,3 bis 0,6 Hz, kahl etwa 1,5-mal schneller.
- **Ausschlag des Wipfels (15-m-Kiefer im Bestand):** 3 m/s 3 cm, 6 m/s 12 cm, 9 m/s 26 cm, 13 m/s 55 cm, 17 m/s 0,9 m, 22 m/s 1,6 m. Unsicherheit Faktor 2.
- **Bewegungsart:** Der Stamm folgt den Böen, er pendelt nicht in Resonanz. Schwingen um die Mittellage ±0,8-mal Mittel (Bestand), ±0,5-mal (frei). Dämpfung ζ um 0,1, Nachschwingen rund 16 s.
- **Biegelinie:** Im Bestand bleibt die untere Hälfte fast starr (18 % der Auslenkung in halber Höhe), frei stehend biegt der Baum schon weiter unten.
- **Äste und Laub:** Äste 0,6 bis 2 Hz, Nadeln und Blätter 3 bis 10 Hz. Kronen im Bestand stoßen schon bei 4,5 m/s rund 65-mal je Minute aneinander.
- **Böen:** über Wald Böenfaktor 2,0 bis 2,5, alle 5 bis 15 s ein Wirbel, Zugtempo 1,8-mal Kronenwind; über Wasser Faktor 1,3.
- **Gras in Wellen:** Wellenlänge = Zugtempo / Eigenfrequenz, bei 0,5 m Gras und 6 m/s etwa 2 m.
- **DynamicWind:** `Trunk.StiffnessCompensation 0` (sonst biegt der Stamm nur ein Zehntel), `Trunk.MaxSettlingTime 16`, Rauschtextur immer setzen, Amplitude nie 0, Wind bei jedem Spielstart neu setzen.
- **Eine Windquelle für alles:** Bäume, Gras, Wasser, Wolken, Regen und Ton lesen dasselbe Tempo und dieselbe Richtung. Zurückgelegten Weg aufsummieren, nie `Zeit × Tempo` rechnen.
- **Ferne und Kosten:** `animation_min_screen_size` 0,03 bis 0,04, ferne Bäume samt Schatten über `animation_min_screen_size` ruhen lassen (`Rigid` wirkt bei Skelettbäumen in 5.9 NICHT), Gras mit WPO-Abschaltweite 25 bis 50 m. Ziel für den ganzen Wind höchstens 4 ms.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-see-wasser-und-wellen.md` (Wellen nach Wind), `naturwelt-wetter-licht-himmel.md` (Wolkenzug, Regenwinkel), `unreal-boden-streu-und-wald.md` (Massenbäume).

## 1. Windstufen an Land und auf dem Binnensee

| U m/s | Bft | Name | Land ([BGN/ASR A5.1](https://vorschriften.bgn-branchenwissen.de/daten/tr/asr_a5_1/anh1.htm) [B], [SMHI](https://www.smhi.se/kunskapsbanken/meteorologi/vind/skalor-for-vindhastighet) [B]) | See (Binnen) |
|---|---|---|---|---|
| 1 | 1 | leiser Zug | nur Rauch zeigt Richtung | [A] spiegelglatt, einzelne dunkle Kräuselflecken |
| 3 | 2 | leichte Brise | Blätter bewegen sich (bei 3,4 m/s schon dünne Zweige) | [A] Kräuselfelder überall, kein Schaum |
| 6 | 4 | mäßige Brise | Zweige und dünne Äste, loses Papier | [A] klare kurze Wellen, selten ein weißer Kopf weit draußen |
| 9 | 5 | frische Brise | kleine Laubbäume schwanken | [B] „Schaumkronen bilden sich auf Seen“ (BGN), „Wellen mit ausgeprägten Kämmen auf größeren Seen“ (SMHI) |
| 13 | 6 | starker Wind | große Äste bewegen sich, Pfeifen | [S] größere Wellen, Schaum häufiger, etwas Spritzwasser ([NGU](https://static.ngu.no/upload/Hav%20og%20kyst/Havbunn/beaufortskalaen.pdf), Meeresskala); Paddeln gegen den Wind an der Grenze |
| 17 | 7 | steifer Wind | ganze Bäume schwanken | [S] Schaum beginnt in Streifen zu wehen (NGU) |
| 22 | 9 | Sturm | Äste brechen, Dachziegel | [A] dichte Schaumstreifen, Gischt von den Kämmen |

[S] Die Meeresskalen gelten für offene See nach langer Windwirkung ([SNL](https://snl.no/vindens_virkninger_p%C3%A5_sj%C3%B8en)); ein kleiner See sieht bei gleichem Wind ruhiger aus. Paddler: ab Bft 7 gefährlich ([American Canoe Association](https://americancanoe.org/wp-content/uploads/2025/06/Beaufort-Scale-for-Paddlers.pdf) [S]), bei sichtbaren Schaumkronen nicht aufs Wasser ([National Park Service](https://www.nps.gov/whis/planyourvisit/plan-like-a-park-ranger-for-a-safe-day-on-the-water.htm) [S]). Eine eigene Binnensee-Skala mit Wellenhöhen wurde nicht gefunden.

## 2. Bäume

### 2.1 Messwerte

| Befund | Wert | Quelle |
|---|---|---|
| Eigenfrequenz Waldkiefer, drei Einzelbäume Plantage (Hartheim) | 0,29 bis 0,34 Hz | [ISPRS 2016 nach Schindler 2010](https://isprs-annals.copernicus.org/articles/III-8/117/2016/isprs-annals-III-8-117-2016.pdf) [S] |
| Ausreißer: Waldkiefer 16,8 m, BHD 21,5 cm | 0,74 Hz | [Forests 2020, 11, 145](https://www.mdpi.com/1999-4907/11/2/145) [B] |
| Dieselbe Kiefer, Neigung in 12 m Höhe | höchste Lastklasse (u*² ≥ 3 m²/s²) im Mittel 1,7°, höchstes Mittel 2,2°; Böen 15 m/s an der Krone; 580 Bäume/ha | ebenda [B] |
| Anteil der Grundschwingung an der Bewegung | über 20 % bei schwacher, knapp über 10 % bei starker Last | ebenda [B] |
| Kiefern 9,5 und 13,5 m am Bestandsrand, 4 bis 8 m/s | Ausschlag in Kronenmitte unter 2 bzw. 5 cm | [Peltola 1993, zitiert in arXiv 2107.09784](https://arxiv.org/pdf/2107.09784) [S] |
| Stadtbäume 4,7 bis 19,5 m (Baker 1997) | belaubt 0,3 bis 0,6 Hz, kahl 0,5 bis 1,5 Hz | [James et al. 2006](https://bsapubs.onlinelibrary.wiley.com/doi/10.3732/ajb.93.10.1522) [S] |
| Freistehender Baum mit Krone | 0,34 Hz, ζ = 0,106; ohne Äste ζ bis 0,013 | [James 2014](https://auf.isa-arbor.com/content/40/3/125) [S] |
| Zwei freistehende Laubbäume | 0,386 und 0,401 Hz | [Forest Ecol. Manag. 569, 2024](https://doi.org/10.1016/j.foreco.2024.122188) [S] |
| Innere Dämpfung Nadelbaum | meist unter 0,05; außen kommen Nadeln/Blätter und Kronenkontakt dazu | [Moore & Maguire 2004](https://link.springer.com/doi/10.1007/s00468-003-0295-6) [S] |
| Datensynthese 243 Bäume, über 1 Mio. Stunden | Auslenkung ∝ U² je Baum; Nadelbäume im Bestand folgen dem Kragträger (f ∝ BHD/H²), Laubbäume eher dem Pendel (f ∝ 1/H); keine Extra-Dämpfung bei Starkwind | [Jackson 2021](https://bg.copernicus.org/articles/18/4059/2021/) [B/S] |
| Windwiderstand | nicht ∝ U², sondern flacher (Vogel-Exponent −0,1 bis −1, theoretisch −0,66 also U^1,34; Messungen an Nadelbäumen nahe linear) | [Übersicht arXiv 1905.08055](https://arxiv.org/pdf/1905.08055), [ISA](https://auf.isa-arbor.com/content/isa/31/3/101.full-text.print) [S] |

Für **Birke** wurde keine Messung mit Höhe und BHD gefunden.

[S] Ein Baum schwingt im Sturm nicht wie ein Pendel: Der größte Teil der Stammbewegung folgt den Böen unterhalb der Eigenfrequenz, Resonanz wurde bei Waldkiefern nicht gefunden ([Schindler & Mohr, Suchauszug](https://katalog.lib.cas.cz/KNAV/EdsRecord/edsair,edsair.doi...........9f44676b7497191f1b492c81a36b3738), ähnlich [Forests 2020, 11, 145](https://www.mdpi.com/1999-4907/11/2/145)).

### 2.2 Formeln

- **Eigenfrequenz [S]** ([Moore & Maguire 2004](https://link.springer.com/doi/10.1007/s00468-003-0295-6), 602 Nadelbäume): `f = 0,0948 + 3,4317·BHD/H² − 0,7765·I_Kiefer·BHD/H²` mit BHD in cm, H in m, `I_Kiefer` = 1 für Pinus. Die genaue Form des Kiefern-Glieds ist [A] (der Suchauszug zeigt nur die Zahlen). Probe: 15 m, BHD 18 cm ergibt 0,31 Hz und passt zu 0,29 bis 0,34 Hz.
- **Cd, E-Modul, Biegefestigkeit [S]** ([HWIND-Parameter](https://macaulay.webarchive.hutton.ac.uk/storms/private/meta_results/mod_chk/hwind.html)): Kiefer 0,29 / 7,0 GPa / 39,1 MPa; Fichte 0,35 / 6,3 / 30,6; Birke 0,29 (angenommen) / 9,9 / 53,6.
- **Biegung [A]:** eingespannter, verjüngter Kragträger, Durchmesser `D(z) = BHD·((H−z)/(H−1,3))^0,75`, Wurzeldrehung pauschal +20 %. Last im Bestand: `F = ρ·u*²·Standfläche` mit `u* = 0,18·U`, Angriff bei 0,8 H. Frei stehend: `F = ½·ρ·Cd(U)·A·U²`, `Cd ∝ U^−0,6`.
- **Gegenprobe [A]:** Für die 16,8-m-Kiefer rechnet das Modell bei u*² = 3 eine Neigung von 1,8° in 12 m (gemessen 1,7°). Gegen Peltola liegt es etwa doppelt so hoch. Die Bestandswerte unten sind deshalb schon mit 0,75 multipliziert. **Unsicherheit Faktor 2.** Über etwa 15° ist die lineare Rechnung nur noch ein Anschlag.

BHD = Stammdurchmesser in 1,3 m Höhe, `u*` = Schubspannungsgeschwindigkeit, `ρ` = 1,225 kg/m³. Verfahren für jede andere Art: Frequenz aus BHD/H² rechnen, Ausschlag über den Kragträger, dann in der Engine linear eichen (neuer Faktor = alter Faktor × Ziel / gemessen).

### 2.3 Zielwerte je Art, Höhe und Windstufe [A]

Mittlere Auslenkung des Wipfels in m / Neigung der Stammachse am Wipfel in Grad.

**Im Bestand (gleich hohe, dichte Nachbarn)**

| Baum | H m | BHD cm | f Hz | 1 m/s | 3 m/s | 6 m/s | 9 m/s | 13 m/s | 17 m/s | 22 m/s |
|---|---|---|---|---|---|---|---|---|---|---|
| Kiefer | 2 | 2 | 1,56 | <0,01 / 0,1 | 0,01 / 0,5 | 0,04 / 2,2 | 0,09 / 4,9 | 0,18 / 10 | 0,31 / 18 | 0,52 / 29 |
| Kiefer | 6 | 7 | 0,61 | <0,01 / 0,0 | 0,02 / 0,3 | 0,06 / 1,2 | 0,15 / 2,7 | 0,30 / 5,7 | 0,52 / 9,7 | 0,87 / 16 |
| Kiefer | 12 | 14 | 0,34 | <0,01 / 0,0 | 0,03 / 0,3 | 0,11 / 1,0 | 0,25 / 2,3 | 0,51 / 4,8 | 0,88 / 8,3 | 1,47 / 14 |
| Kiefer | 15 | 18 | 0,30 | <0,01 / 0,0 | 0,03 / 0,2 | 0,12 / 0,9 | 0,26 / 2,0 | 0,55 / 4,1 | 0,93 / 7,0 | 1,57 / 12 |
| Kiefer | 18 | 22 | 0,27 | <0,01 / 0,0 | 0,03 / 0,2 | 0,11 / 0,7 | 0,25 / 1,6 | 0,52 / 3,3 | 0,90 / 5,6 | 1,50 / 9,4 |
| Fichte | 2 | 2 | 1,98 | <0,01 / 0,1 | 0,01 / 0,6 | 0,04 / 2,4 | 0,10 / 5,5 | 0,20 / 11 | 0,35 / 20 | 0,58 / 33 |
| Fichte | 6 | 7 | 0,76 | <0,01 / 0,0 | 0,02 / 0,3 | 0,07 / 1,3 | 0,16 / 3,0 | 0,34 / 6,3 | 0,58 / 11 | 0,97 / 18 |
| Fichte | 12 | 14 | 0,42 | <0,01 / 0,0 | 0,03 / 0,3 | 0,12 / 1,1 | 0,27 / 2,6 | 0,57 / 5,4 | 0,98 / 9,2 | 1,64 / 15 |
| Fichte | 15 | 18 | 0,36 | <0,01 / 0,0 | 0,03 / 0,2 | 0,13 / 1,0 | 0,29 / 2,2 | 0,61 / 4,6 | 1,04 / 7,8 | 1,74 / 13 |
| Fichte | 18 | 22 | 0,32 | <0,01 / 0,0 | 0,03 / 0,2 | 0,12 / 0,8 | 0,28 / 1,8 | 0,58 / 3,7 | 1,00 / 6,3 | 1,67 / 10 |
| Birke | 2 | 2 | 1,63 | <0,01 / 0,1 | 0,01 / 0,6 | 0,04 / 2,3 | 0,09 / 5,1 | 0,19 / 11 | 0,32 / 18 | 0,54 / 30 |
| Birke | 6 | 6 | 0,60 | <0,01 / 0,0 | 0,02 / 0,4 | 0,08 / 1,6 | 0,19 / 3,6 | 0,40 / 7,5 | 0,68 / 13 | 1,14 / 21 |
| Birke | 12 | 12 | 0,34 | <0,01 / 0,0 | 0,03 / 0,3 | 0,12 / 1,2 | 0,28 / 2,6 | 0,58 / 5,5 | 1,00 / 9,4 | 1,67 / 16 |
| Birke | 15 | 16 | 0,30 | <0,01 / 0,0 | 0,03 / 0,3 | 0,13 / 1,0 | 0,30 / 2,3 | 0,63 / 4,7 | 1,07 / 8,1 | 1,80 / 14 |
| Birke | 18 | 19 | 0,27 | <0,01 / 0,0 | 0,03 / 0,2 | 0,13 / 0,8 | 0,29 / 1,8 | 0,61 / 3,8 | 1,04 / 6,5 | 1,74 / 11 |

2 und 6 m hohe Bäume **unter** einem Altbestand: etwa mal 0,2 [A].

**Frei stehend** (dickere Stämme, deshalb oft kleinere Stammbiegung; die Krone arbeitet dafür stärker)

| Baum | H m | BHD cm | f Hz | 1 m/s | 3 m/s | 6 m/s | 9 m/s | 13 m/s | 17 m/s | 22 m/s |
|---|---|---|---|---|---|---|---|---|---|---|
| Kiefer | 2 | 4 | 1,93 | <0,01 / 0,0 | <0,01 / 0,0 | <0,01 / 0,1 | 0,01 / 0,2 | 0,01 / 0,4 | 0,01 / 0,6 | 0,02 / 0,8 |
| Kiefer | 6 | 12 | 0,78 | <0,01 / 0,0 | 0,01 / 0,2 | 0,04 / 0,6 | 0,07 / 1,0 | 0,12 / 1,7 | 0,18 / 2,5 | 0,26 / 3,5 |
| Kiefer | 12 | 25 | 0,44 | <0,01 / 0,0 | 0,04 / 0,3 | 0,12 / 0,9 | 0,22 / 1,5 | 0,37 / 2,5 | 0,53 / 3,7 | 0,77 / 5,3 |
| Kiefer | 15 | 31 | 0,37 | 0,01 / 0,0 | 0,06 / 0,3 | 0,18 / 1,0 | 0,32 / 1,8 | 0,54 / 3,0 | 0,78 / 4,4 | 1,12 / 6,2 |
| Kiefer | 18 | 38 | 0,32 | 0,01 / 0,0 | 0,07 / 0,3 | 0,22 / 1,0 | 0,39 / 1,8 | 0,65 / 3,0 | 0,95 / 4,4 | 1,36 / 6,3 |
| Fichte | 2 | 4 | 2,48 | <0,01 / 0,0 | <0,01 / 0,0 | <0,01 / 0,1 | <0,01 / 0,1 | 0,01 / 0,2 | 0,01 / 0,3 | 0,01 / 0,4 |
| Fichte | 6 | 12 | 0,99 | <0,01 / 0,0 | 0,01 / 0,1 | 0,02 / 0,3 | 0,04 / 0,5 | 0,07 / 0,8 | 0,10 / 1,2 | 0,14 / 1,7 |
| Fichte | 12 | 25 | 0,55 | <0,01 / 0,0 | 0,02 / 0,1 | 0,07 / 0,4 | 0,12 / 0,8 | 0,20 / 1,3 | 0,30 / 1,8 | 0,43 / 2,6 |
| Fichte | 15 | 31 | 0,45 | <0,01 / 0,0 | 0,03 / 0,2 | 0,10 / 0,5 | 0,18 / 0,9 | 0,30 / 1,5 | 0,44 / 2,2 | 0,63 / 3,1 |
| Fichte | 18 | 38 | 0,40 | <0,01 / 0,0 | 0,04 / 0,2 | 0,12 / 0,5 | 0,22 / 0,9 | 0,36 / 1,5 | 0,53 / 2,2 | 0,76 / 3,1 |
| Birke | 2 | 3 | 1,92 | <0,01 / 0,0 | <0,01 / 0,1 | <0,01 / 0,2 | 0,01 / 0,4 | 0,01 / 0,6 | 0,02 / 0,9 | 0,03 / 1,3 |
| Birke | 6 | 11 | 0,82 | <0,01 / 0,0 | 0,01 / 0,2 | 0,05 / 0,7 | 0,08 / 1,2 | 0,14 / 2,0 | 0,20 / 2,9 | 0,29 / 4,1 |
| Birke | 12 | 22 | 0,45 | 0,01 / 0,0 | 0,05 / 0,4 | 0,16 / 1,2 | 0,29 / 2,1 | 0,49 / 3,5 | 0,71 / 5,1 | 1,01 / 7,3 |
| Birke | 15 | 28 | 0,38 | 0,01 / 0,0 | 0,07 / 0,4 | 0,22 / 1,3 | 0,38 / 2,2 | 0,64 / 3,7 | 0,93 / 5,4 | 1,34 / 7,7 |
| Birke | 18 | 34 | 0,33 | 0,01 / 0,0 | 0,09 / 0,4 | 0,27 / 1,3 | 0,48 / 2,3 | 0,80 / 3,9 | 1,17 / 5,6 | 1,68 / 8,0 |

### 2.4 Schwingbreite, Dämpfung, Biegelinie, Stamm und Krone [A]

| Größe | Im Bestand | Frei stehend |
|---|---|---|
| Schwingbreite um die Mittellage (typisch) | ± 0,8 × Mittel | ± 0,5 × Mittel |
| Böenspitze | 2 × Mittel | 1,6 × Mittel |
| Dämpfung ζ, Sommer (Kiefer, Fichte) | 0,10 bis 0,15 (mit Kronenkontakt) | 0,10 |
| Dämpfung ζ, Birke belaubt / Jungbaum | 0,12 bis 0,15 | 0,10 bis 0,15 |
| Ausschwingen nach einer Böe (auf 5 %) bei 0,3 Hz, ζ 0,1 | etwa 16 s (`3/(2π·f·ζ)`) | ebenso |

**Biegelinie** (15-m-Kiefer, Anteil der Wipfelauslenkung in 25 / 50 / 75 / 100 % Höhe):

| | 25 % | 50 % | 75 % | 100 % | stärkste Krümmung |
|---|---|---|---|---|---|
| Bestand | 4 % | 18 % | 51 % | 100 % | bei 0,7 H |
| frei | 6 % | 28 % | 64 % | 100 % | bei 0,4 H |

- Im Bestand bleibt der untere Stamm fast starr, gebogen wird im oberen Drittel.
- **Stamm zu Krone:** Krone im Bestand 30 bis 40 % der Höhe, frei 70 bis 85 %. Zusätzlich zum Stamm schwingen die Astenden: bei 3 m/s 2 bis 5 cm, 9 m/s 10 bis 25 cm, 17 m/s 30 bis 70 cm (2 bis 3 m lange Äste, 0,6 bis 2 Hz). Nadeln und Birkenblätter flattern mit 3 bis 10 Hz, Ausschlag wenige cm. Für Astfrequenzen wurde **keine Messung** gefunden.
- **Birke** kahl schwingt etwa 1,5-mal schneller als belaubt (Baker 1997, [S]); im Sommer also die niedrigen Werte nehmen.

### 2.5 Nachbarn, Kronenreiben, Bruch

- [S] 15 m hohe Drehkiefern (Lodgepole), Wind im Mittel 4,5 m/s, höchstens 10 m/s: **jede Krone stößt im Schnitt 65-mal je Minute an Nachbarn**, mittlere Überlappung 24 % ([Rudnicki et al. 2001](https://dx.doi.org/10.1007/s004680000080)). Kronenreiben beginnt also schon bei mäßigem Wind. Schlanke Bestände schwingen weiter und stoßen tiefer ([Forschungsnotiz Alberta](https://era.library.ualberta.ca/files/f7623d38r/Research_Note_10-09.pdf)).
- [A] Phasenversatz: Die Böe zieht mit `Uc ≈ 1,8 · U_Krone` durch ([Finnigan 1979](https://link.springer.com/article/10.1007/BF02350511) [S]). Bei 3 m Abstand und 9 m/s Zugtempo 0,3 s je Baum, bei 0,3 Hz rund 0,6 rad. Nachbarn bewegen sich in der Böe ähnlich und laufen beim Zurückfedern auseinander.
- [A] Zurückfedern: Nach Böenende schwingt der Wipfel über die Ruhelage hinaus (bei ζ 0,1 erster Überschwinger rund 70 % der Ausgangsauslenkung).
- Bruch [B]: ab Bft 8 (17 m/s) brechen Zweige, ab 9 (21 m/s) Äste, ab 10 (25 m/s) Bäume, 11 (29 m/s) Entwurzelung ([BGN](https://vorschriften.bgn-branchenwissen.de/daten/tr/asr_a5_1/anh1.htm); [SMHI](https://www.smhi.se/kunskapsbanken/meteorologi/vind/skalor-for-vindhastighet) nennt Entwurzelung ab 10).
- [S] Stammbruch unabhängig von Größe und Art bei etwa 42 m/s ([Virot 2016](https://link.aps.org/doi/10.1103/PhysRevE.93.023001)), fachlich bestritten ([Erwiderung](https://researchportal.ip-paris.fr/en/publications/comment-on-critical-wind-speed-at-which-trees-break/)). Am Bestandsrand ist die Fichte am anfälligsten ([Peltola 1999/2000](https://doi.org/10.1016/S0378-1127(00)00306-6)).
- [A] Spannungsprobe bei 22 m/s mit Böe: gesunde 12- bis 18-m-Bäume erreichen 20 bis 40 % der Biegefestigkeit. Im Spiel also Zweige und Totholz werfen, höchstens einzelne tote oder kranke Bäume fallen lassen.

## 3. Sträucher, Farn, Gras, Schilf, Seerosen

### 3.1 Messwerte

| Befund | Wert | Quelle |
|---|---|---|
| Luzerne, Eigenfrequenz | 1,05 Hz (frühere Messungen 0,8 bis 1,5) | [Dupont et al. 2010, JFM 652](https://yakari.polytechnique.fr/Django-pub/documents/duponts2010rp-1pp.pdf) [S] |
| Wellen über Weizen und Luzerne (Honami) | laufen nahe der Eigenfrequenz der Halme (Luzerne f/f0 = 1,06) | [Py, de Langre, Moulia 2006](https://hal.archives-ouvertes.fr/hal-00158367) [S] |
| Zugtempo der Wellen | 1,8 × mittlerer Wind an der Halmspitze (Dupont: 1,5 ×) | [Finnigan 1979](https://link.springer.com/article/10.1007/BF02350511) [S] |
| Reisfeld, Periode | etwa 1 s | Inoue 1955 nach [Inoue 1963](https://repository.kulib.kyoto-u.ac.jp/dspace/bitstream/2433/123770/1/b14p4n000p16.pdf) [S] |
| Binse (Tule, lebender Halm, angezupft) | etwa 1 Hz | [Foster-Martinez 2016](https://agupubs.onlinelibrary.wiley.com/doi/10.1002/2016JG003366) [S] |
| Schilfhalm Biegemodul | 4,9 GPa (Binse 0,25 GPa) | [Coops & Van der Velde](https://www.vliz.be/imisdocs/publications/68/342168.pdf) [S] |

Wellenlänge der Grasschauer: `λ = Uc / f` [A]. Beispiel 0,5 m hohes Gras bei U = 6: Wind an der Spitze 2,4 m/s, Zugtempo 4 m/s, f 2 Hz, also λ etwa 2 m. Sichtbar ab etwa 1,5 m/s an der Halmspitze.

### 3.2 Zielwerte [A]

Neigung der Triebspitze gegen die Senkrechte, offen am Ufer. Unter Kronen ist der Wind am Boden nur 10 bis 30 % von oben, dort eine bis zwei Stufen niedriger ansetzen. Messungen für diese Arten wurden nicht gefunden.

| Pflanze (Höhe) | f Hz | 1 | 3 | 6 | 9 | 13 | 17 | 22 m/s |
|---|---|---|---|---|---|---|---|---|
| Schilf (1,5 bis 3 m) | 0,3 bis 0,8 (Halm gerechnet: 1,5 m 0,8, 2 m 0,6, 3 m 0,3) | 1° | 5° | 12° | 20° | 30° | 40° | 50° |
| Seggen (0,5 bis 1 m) | 1 bis 2 | 1° | 6° | 15° | 25° | 35° | 45° | 55° |
| Gras (0,2 bis 0,6 m) | 1,5 bis 3 | 1° | 5° | 12° | 20° | 30° | 40° | 50° |
| Adlerfarn (0,5 bis 1,2 m) | 1 bis 2 | 0° | 3° | 8° | 14° | 22° | 30° | 38° |
| Wacholder, Weide (1 bis 3 m) | 0,8 bis 2 | 0° | 1° | 3° | 6° | 10° | 15° | 20° |
| Heidelbeere, Heide (0,2 bis 0,5 m) | 3 bis 5 | 0° | 1° | 3° | 5° | 8° | 12° | 16° |

- Zittern um die Mittellage: etwa ± 0,5 × Neigung.
- **Seerosen:** Blätter liegen flach und folgen der Welle. Ab etwa 8 m/s klappen Ränder an der Luvseite hoch und zeigen die Unterseite [A]; Wellen und Wind reißen Blätter ab ([Klok & van der Velde 2019](https://peerj.com/articles/7158) [S], ohne Schwellenwert). Keine Messung gefunden.

## 4. Böen und Katzenpfoten

| Größe | Über Wasser | Über Wald |
|---|---|---|
| Böenfaktor (3-s-Spitze zu 10-min-Mittel) [A] | 1,3 | 2,0 bis 2,5 |
| Dauer einer Böe [A] | 10 bis 60 s, darin Spitzen von 3 s | 2 bis 5 s je Wirbeldurchgang, alle 5 bis 15 s |
| Größe [A] | 30 bis 200 m, in Windrichtung gestreckt | Abstand etwa 8 × Scherlänge, bei 15 m Wald 40 bis 60 m |
| Zugtempo [A] | 1,0 bis 1,3 × U | 1,8 × Wind an der Kronenoberkante |

- [S] Wirbelabstand `Λ ≈ 8·L_s` (L_s = Wind an der Krone geteilt durch dessen Gefälle): [Raupach 1996 nach Shaw/Patton](https://www2.mmm.ucar.edu/people/patton/documents/shaw_et_al.CFS.2013.pdf); eine Feldstudie bestreitet den einfachen Zusammenhang.
- [S] Allgemeine Wettervorsage: Böen bis 40 % über dem Mittel ([Bureau of Meteorology](https://www.bom.gov.au/weather-and-climate/specialised-forecasts-and-observations/coasts-and-oceans/marine-weather-safety/water-sports-safety)).
- **Katzenpfoten:** Flecken mit Stößen starker Turbulenz, getrennt durch ruhige Phasen ([Dorman 1971, MIT/WHOI](https://darchive.mblwhoilibrary.org/entities/publication/1e1797f8-3dca-5bfc-9dbf-9594b6a2dec4) [S], ohne Maße). [A]: sichtbar ab 1 bis 2 m/s, 10 bis 100 m groß, dunkler als die Umgebung, ziehen mit dem Wind, verblassen in Sekunden bis 1 Minute.

## 5. DynamicWind in Unreal 5.9

Kürzel: `DW` = `Engine/Plugins/Experimental/DynamicWind`, `Src` = `DW/Source/DynamicWind/Private`, `Pub` = `DW/Source/DynamicWind/Public`, `Sh` = `DW/Shaders`, `ES` = `Engine/Source/Runtime`.

### 5.1 Arbeitsweise [Q]

| Schritt | Was passiert | Beleg |
|---|---|---|
| Subsystem | Welt-Subsystem, nur ab SM6, legt den Rechen-Anbieter an und hört auf das Anmelden instanzierter Skelettnetze | `Src\DynamicWindSubsystem.cpp:50-66, 80-93, 665-686` |
| Komponente | `InstancedSkinnedMeshComponent` mit `DynamicWindData` als Transform-Anbieter. Netz braucht Skelett-Winddaten und Nanite (oder vereinheitlichte Knochenkarte) | `Src\DynamicWindData.cpp:106-150` |
| Parameter | `UpdateWindParameters` schickt Richtung, Tempo, Stärke, Flattern, Rauschtextur an den Grafikfaden | `Src\DynamicWindSubsystem.cpp:224-236` |
| Glättung | Tempo ändert sich höchstens um 10 m/s je Sekunde, Stärke um 0,5 je Sekunde | `Src\DynamicWindProvider.cpp:337-350, 1114-1160` |
| Gemeinsame Posen | Je Netz werden **8 Posen** (Blickrichtung in 45-Grad-Stufen) berechnet. Jede Instanz nimmt die Pose ihrer Drehung | `Sh\Shared\DynamicWindCommon.h:8`, `Src\DynamicWindData.cpp:78-104`, `Sh\DynamicWindEmit.usf:61-135` |
| Eigene Spur | Nur Instanzen in einer Kraft-, Kapsel- oder Volumenzone bekommen eine eigene Simulation (Vorgabe höchstens 256 je Netz) | `Sh\DynamicWindCull.usf:134-315`, `Src\DynamicWindProvider.cpp:796` |
| Physik je Knochen | Zwei Schwinger: langsames Schwanken (Luftwiderstand) und schnelles Flattern (Wirbelablösung) | `Sh\DynamicWindEval.usf:1452-1548` |
| Zeichnen | Nanite verformt nur, wenn die Instanz als „bewegt“ markiert ist, sonst Ruhepose | `ES\..\..\Shaders\Private\Nanite\NaniteAttributeDecode.ush:432` |

Folgen [A]:
- Hunderttausende Bäume kosten in der Simulation fast so viel wie 30: Gerechnet wird je Netz mal 8 Posen, nicht je Baum.
- Bäume mit gleichem Netz und gleicher Drehstufe bewegen sich exakt gleich. 18 Baumnetze ergeben rund 144 Bewegungsmuster, das fällt im Wald kaum auf.
- Die Richtung weicht je Baum um bis zu ±22,5 Grad ab (Rundung auf 45 Grad). Das wirkt natürlich.

So rechnet das Plugin [Q]:
- Stammfrequenz je Knochen: `f = √(k/J)/2π`, `k = 3·E·I/L`, E fest 9 GPa (`DynamicWindMeshBoneDataCompiler.cpp:714, 777`). Grob gerechnet ergibt das für eine 15-m-Kiefer etwa 0,5 Hz [A], echt 0,3.
- Ausschlag ∝ Drehmoment × `CurvatureGain` / Steifigkeit, `CurvatureGain = (f/f_authored)^(2·Compensation)`.
- Kraft ∝ U² ohne Stromlinienverformung (`DynamicWindEval.usf:695`).
- Dämpfung aus `0,02 + 0,10·Laubanteil`, aber die Ausschwingzeit ist auf `Trunk.MaxSettlingTime` = 6 s gedeckelt. Bei 0,3 Hz erzwingt das ζ ≈ 0,27 statt 0,1.
- 8 gemeinsame Posen je Netz.

### 5.2 Einheiten [Q]

| Größe | Einheit | Beleg |
|---|---|---|
| `wind_speed` | m/s (Widerstand mit Luftdichte 1,225) | `Sh\DynamicWindEval.usf:625-700, 1107` |
| `wind_direction` | Weltvektor, **wohin** der Wind weht | ebd. |
| `wind_amplitude` | Faktor auf das Drehmoment, etwa 0 bis 1 | `Sh\DynamicWindEval.usf:1452`, `Src\DynamicWindProvider.cpp:350` |
| Kraft `Strength` | Staudruck in Pascal | `Pub\DynamicWindForceComponent.h:141-143` |
| Push-Kapsel `Strength` | wirkt als Kraft in Newton mit Hebel in Metern (Vorgabe 1000) | `Sh\DynamicWindEval.usf:1245-1270` |
| Lage, Radius | cm | Komponenten |
| Biegewinkel / Frequenz / Abklingzeit | Grad über die ganze Kette / Hz / s | `Src\DynamicWindSkeletalData.cpp:35-153` |

Staudruck q = 0,6125 · v²: 0,5 m/s = 0,15 Pa, 3 = 5,5 Pa, 8 = 39 Pa, 16 = 157 Pa. Von 3 auf 16 m/s wächst die Kraft also auf das 28-Fache. Begrenzt wird nur durch die Biegegrenzen.

### 5.3 Bausteine

| Baustein | Nötig für | Bemerkung |
|---|---|---|
| Subsystem | alles | entsteht von selbst, einen „Wind-Akteur“ gibt es nicht |
| gemeinsames `DynamicWindData` als Transform-Anbieter an jeder `InstancedSkinnedMeshComponent` | Bewegung | ohne Anbieter steht der Baum und der Skinning-Puffer läuft voll |
| eigene Windquelle (Blueprint) | Werte nach dem Laden und im Spiel | der globale Wind wird **nicht gespeichert** und ist nach Kartenladen, Neustart und Spielstart wieder 5 m/s in +X (`Src\DynamicWindSubsystem.cpp:665-686`) |
| `DynamicWindForceComponent` | örtliche, wandernde Böe (Radial, Directional, Swirl, Cone) | Vorgabe-Radius 800 cm |
| `DynamicWindPushCapsuleComponent` | Pflanzen weichen der Figur aus | Radius 50, halbe Höhe 90 |
| externe Geschwindigkeitsvolumen | eigene Windfelder | höchstens 4 |

Eine einzeln gesetzte `SkeletalMeshActor`-Pflanze weht **nicht**, nur instanzierte Komponenten mit Transform-Anbieter. Die Megaplants-Bäume und -Sträucher bringen `DynamicWindSkeletalData` mit [Q]. Ob `is_enabled` gesetzt ist (Vorgabe im Code: falsch, `Pub\DynamicWindSkeletalData.h:674`), mit Baustein 9.1 prüfen. Eigene Netze: `unreal.DynamicWindBlueprintLibrary.import_dynamic_wind_skeletal_data_from_json_file(mesh, pfad)`.

### 5.4 Startwerte je Windstufe [A]

| | Säuseln 0,5 | leichte Brise 3 | frisch 8 | Sturm 16 |
|---|---|---|---|---|
| `wind_speed` an DynamicWind | **1,5** | 3 | 8 | 16 |
| `wind_amplitude` | 1,0 | 1,0 | 0,9 | 0,75 |
| Flattern Stärke Anfang / Ende | 2,0 / 1,0 | 1,5 / 1,0 | 1,0 / 1,0 | 1,0 / 1,5 |
| Flattern Tempo Anfang / Ende | 0,4 / 1,0 | 0,3 / 1,0 | 0,25 / 1,0 | 0,25 / 1,2 |
| Quixel „Wind Strength Plants“ | 0,15 | 0,6 | 1,6 | 3,0 |
| Wasser `Wind_ms` | 0,5 | 3 | 8 | 16 |
| Zusatzböe als Directional-Kraft (+50 %) | keine | 7 Pa | 49 Pa | 196 Pa |

- Bei 0,5 m/s echtem Tempo wäre praktisch nichts zu sehen, darum der Sockel von 1,5 m/s.
- Die Flatter-Rampe läuft von 3 bis 20 m/s (`Pub\DynamicWindParameters.h:50-71`). Darunter gelten die „Anfang“-Werte.

Bei 22 m/s die Amplitude auf 0,65 senken; bei `StiffnessCompensation 0` die ganze Kurve beim Eichen mitprüfen. Das Windtempo nirgends unter dem Höchstwert des Wetters deckeln (Falle aus dem Projekt: Windquelle bei 17 m/s gekappt, Wetter lieferte 24).

### 5.5 Eingebaute Böen [Q]

- Langsame Hülle: Tempo schwankt zwischen 0,5- und 1,5-fach, ein Auf und Ab dauert etwa **100 s**.
- Drei schnellere Wellen (Perioden etwa 25 s, 10 s, 3,3 s).
- Querverwirbelung je Knochen aus der **Rauschtextur** (20 % des Tempos).
- Die Phase hängt nur an Netz und Drehstufe (`:1440`), **nicht am Ort**. Es läuft also keine sichtbare Böenfront über den Wald.

Spitzen erreichen zusammen bis 2,2-mal das Mittel. Für Wald passt das, wegen Kraft ∝ U² sind die Ausschlagspitzen eher zu groß.

Abgeleitet [A]:
- `wind_texture` unbedingt setzen. Passend und schon vorhanden: `/ProceduralVegetationEditor/SampleAssets/Materials/MaterialFunctions/Textures/T_MultiGust_Perlin` (512², gekachelt).
- Häufigere Böen: Die Windquelle ändert `wind_speed` alle 5 bis 15 s um ±20 %.
- Wandernde Böe nur in Figurnähe: Directional-Kraft (Radius 3000 cm), die in Windrichtung durchzieht. Sie wirkt nur auf Instanzen mit eigener Spur.

### 5.6 Trägheit je Stamm und Ast: Vorgaben [Q]

| Konsolenvariable (`DynamicWind.…`) | Stamm | Ast |
|---|---|---|
| `Default.*.BaseFrequency` / `TipFrequency` (Hz) | 4,5 / 6 | 3 / 4 |
| `Default.*.BaseSettlingTime` / `Tip…` (s) | 1,2 / 0,6 | 1,2 / 0,8 |
| `Default.*.BaseMaxBend` / `TipMaxBend` (Grad) | 0 / 90 | 60 / 115 |
| `Default.*.LengthFrequencyVariation` | 1,0 | 0,3 |
| `*.LengthFrequencyMin` / `Max` (Hz) | 0,5 / 6 | 1,5 / 6 |
| `*.MaxSettlingTime` (s) | 6 | 6 |
| `*.DragCoefficient` | 0,9 | 1,2 |
| `*.StiffnessCompensation` | 0,5 | 0,5 |

Dazu: `Modal.UsePhysicalFrequency=1` mit Zielband **0,8 bis 10 Hz** (`Src\DynamicWindProvider.cpp:467-545`), Holzdämpfung 0,04, Laubdämpfung 0,10, `SettlingTimeRampExponent` 1,7.

- Je Gruppe überschreibbar in den Skelettdaten (`Pub\DynamicWindSkeletalData.h`, `FDynamicWindSimulationGroupData`: `BaseFrequencyScale`, `BaseMaxBendAngle`, `WindResponseScale` usw.). Jede Änderung löst eine Neuberechnung aus.

### 5.7 Empfohlene Schalter (`DefaultEngine.ini`, `[ConsoleVariables]`)

Hintergrund [Q]: `Trunk.StiffnessCompensation` (Vorgabe 0,5) multipliziert die Stammbiegung mit `f_physikalisch / f_authored`. Bei 0,3 bis 0,6 Hz gegen 4,5 bis 6 Hz bleibt rund ein Zehntel übrig (`Src\DynamicWindProvider.cpp:2066, 2107`). „Auslenkung wächst mit 1/f²“ gilt nur bei Compensation 0, bei 0,5 wächst sie mit 1/f.

| Schalter | Vorgabe | Vorschlag | Beleg | Begründung |
|---|---|---|---|---|
| `DynamicWind.Trunk.StiffnessCompensation` | 0,5 | **0** | [Q] | hebt die Abschwächung auf rund 1/10 auf |
| `DynamicWind.Default.Trunk.WindResponseScale` | 1,0 | erst 1,0, dann eichen | [Q] linear | Ziel 15-m-Kiefer bei 9 m/s: 0,26 m, 2° |
| `DynamicWind.Trunk.MaxSettlingTime` | 6 | **16** | [Q] | ζ ≈ 0,1 bei 0,3 Hz, natürliches Nachschwingen; 6 s erzwingen ζ ≈ 0,27 |
| `DynamicWind.Modal.CompressTargetMin` / `Max` | 0,8 / 10 | **0,6 / 7** | [Q] wirkt nur auf Äste, Werte [A] | unter 0,3 Hz sehen Äste nach Zeitlupe aus |
| `DynamicWind.Trunk.LengthFrequencyMin` | 0,5 | lassen | [Q] | wirkungslos bei gültigen Modaldaten |
| `DynamicWind.Default.Trunk.BaseMaxBend` / `TipMaxBend` | 0 / 90 | 6 / 62 | [A] | nur Sturmböen werden weich begrenzt |
| `DynamicWind.Default.Branch.BaseMaxBend` / `TipMaxBend` | 60 / 115 | unverändert | [A] | erst nach dem Stamm beurteilen |
| `DynamicWind.Branch.StiffnessCompensation` | 0,5 | 0,5 | [A] | sonst schlagen kurze Äste stark aus |
| `DynamicWind.Modal.FrequencyCalibration` | 1,0 | nach Messung | [Q] | `DynamicWind.LogBoneDerivation 1`, `modal_frequency_hz` des unteren Stammknochens ablesen; über 0,3 auf 0,3 / Wert setzen (wirkt auch auf Äste) |

Gruppen in den Skelettdaten können `StiffnessCompensationScale`, `ModalFrequencyScale` und Biegegrenzen überschreiben.

### 5.8 Weitere Konsolenvariablen und Grenzen [Q]

| Variable | Vorgabe | Zweck |
|---|---|---|
| `DynamicWind.Enable` | 1 (nur beim Start) | alles an/aus |
| `DynamicWind.Mode` | 1 | 1 = Kraftphysik, 0 = einfache Animation ohne Kräfte |
| `DynamicWind.OverrideSpeed` / `OverrideAmplitude` | -1 | zum Ausprobieren |
| `DynamicWind.SpeedRateOfChange` / `AmplitudeRateOfChange` | 10 / 0,5 | für Wetterwechsel `Speed` auf 1 |
| `DynamicWind.MaxActiveInstances` | 256 (Grenze 16384) | eigene Spuren je Netz |
| `DynamicWind.DemoteGracePeriod` / `DemoteFadeDuration` | 3 / 1 s | Rückkehr zur gemeinsamen Pose |
| `DynamicWind.PreferAsyncCompute` | 0 | auf der 5090 mit 1 testen |
| `DynamicWind.LogBoneDerivation` | 0 | 1 schreibt je Netz Frequenzen nach `Saved\DynamicWind\*.json` |
| `DynamicWind.Flutter.DebugIsolate` | 0 | 1 nur Flattern, 2 nur Schwanken |
| `r.Skinning.DefaultAnimationMinScreenSize` | 0,1 | Abschalten in der Ferne |
| `r.Skinning.TransformProviders` | 1 | 0 = Vergleich ohne Bewegung |

Grenzen (belegt): je Instanz höchstens 15 Kräfte und 15 Kapseln (`DynamicWindCommon.h:42-43`), 4 Volumen, 16384 Spuren je Netz (`:62`). Kein Limit für die Zahl der Bäume mit gemeinsamer Pose.

### 5.9 Ferne, Raytracing, Schatten

**Ferne (belegt):** Bewegt wird, wenn `max(P00, P11)² · R² >= S² · Abstand²` (`Shaders\Private\Nanite\NaniteSkinningUpdateViewData.usf:57-60, 200`). S = `AnimationMinScreenSize` der Komponente, 0 = Vorgabe 0,1 (`ES\Renderer\Private\Skinning\SkinningSceneExtension.cpp:114`), negativ = immer.

Bei 90 Grad Blickwinkel und 16:9 (abgeleitet): Abstand ≈ 1,78 · R / S, R = halbe Raumdiagonale.

| S | Kiefer 15 m (R ≈ 8,6 m) | Strauch (R ≈ 1 m) |
|---|---|---|
| 0,1 | 150 m | 18 m |
| 0,04 | 380 m | 45 m |
| 0,03 | 510 m | 60 m |

Jenseits der Grenze springt der Baum in die Ruhepose. Im Sturm ist das sichtbar, wenn die Grenze zu nah liegt.

**Raytracing (belegt):** Instanzierte Skelettnetze nutzen feste Raytracing-Geometrie (`ES\Engine\Private\InstancedSkinnedMeshSceneProxy.cpp:70`, `…\Rendering\NaniteResources.cpp:2908-2990`). Spiegelungen und Lumen sehen also die Ruhepose. Das kostet nichts extra und fällt im welligen Wasser kaum auf. Sichtbarkeit im Raytracing **nicht** abschalten, sonst fehlen die Bäume in Spiegelungen.

**Schatten (belegt):** Verformbare Netze mit Verhalten „Auto“ machen den virtuellen Schattenspeicher jeden Bildschritt ungültig (`ES\Renderer\Private\VirtualShadowMaps\VirtualShadowMapCacheManager.cpp:1290-1295`, `ES\Engine\Private\PrimitiveSceneProxy.cpp:388`).
**BERICHTIGT (gelesen in 5.9.0, 01.01.2027):** Bei Skelettbäumen (Nanite, Megaplants) stellen `Rigid` und `Static` den Schatten NICHT still, sie gelten nur für Stoff-Verschiebung (`PrimitiveSceneProxy.cpp:828`, `VirtualShadowMapPageCacheCommon.ush:19`). Ein einziges Bit je Baum entscheidet zugleich über Bewegung im Bild und Neuzeichnen des Schattens (`NaniteClusterCulling.usf:671`, `NaniteVertexDeformation.ush:108`), gesetzt nur aus `AnimationMinScreenSize`. „Schatten still, Baum bewegt sich“ geht deshalb nur mit einem unsichtbaren Schattenzwilling je Baum oder einer Engine-Änderung; einfacher Weg: ab einer wählbaren Entfernung ruhen Baum und Schatten zusammen. Bäume im Spielbereich auf `Auto`. Nicht global über `r.Shadow.Virtual.Cache.DeformableMeshesInvalidate 0`, sonst friert auch der Schatten der Figur ein. Bei sehr großen Waldzellen stehen dann auch nahe Schatten still.

**Kosten (abgeleitet, nicht gemessen):** Die Simulation ist klein (etwa 30 Netze · 8 Posen · Knochenzahl). Teuer sind das verformte Nanite-Zeichnen, die Schatten und das Material-WPO der Kleinpflanzen.

## 6. Material-Wind bei Quixel-Pflanzen und Landscape Grass

Belegt [Q]:
- Nur `M_MS_Foliage` hat Wind (`QMF_WindAnimation`, `QMF_WindGust`, `SimpleGrassWind`, `T_Default_WindNoise`, Schalter „disable Wind Animation“, „use simplified Wind“). `M_MS_Base` hat keinen.
- `QMPC_GlobalFoliageActor` enthält nur Einzelzahlen. Aus der Datei gelesen (mit Baustein 9.1 bestätigen): Wind Direction 0; Strength Plants 2,0; Speed Plants 1,0; Tiling Plants 1,0; Noise Plants 1,0; Strength Trees 2,0; Speed Trees 0,3; Tiling Trees 0,5; Noise Trees 1,0.
- `BP_GlobalFoliageActor_UE5` (Fab-Plugin) setzt diese Werte und berechnet die Richtung aus `Yaw / 360`. Er muss im Level liegen, sonst gilt nur die Sammlung.
- Die Megaplant-Laubmaterialien hängen an `MA_Foliage_Trees` mit eigenen Schaltern „Simple Wind“ und „Wind Gust“ und eigener `MPC_GlobalFoliageActor` (gleiche Namen).

Abgeleitet [A]:
- „Wind Direction“ ist ein Vollkreis von 0 bis 1: `yaw_grad / 360`. Neigen sich die Pflanzen gegen den Wind, 0,5 addieren.
- **„Wind Speed“ nie im laufenden Betrieb ändern.** Das Material rechnet vermutlich `Zeit · Speed`, jede Änderung lässt alle Halme springen. Nur „Strength“ regeln.
- Sind „Simple Wind“-Schalter bei Megaplant-Laub an, liegt Material-Wind **zusätzlich** auf der Skelettbewegung. Dann ausschalten oder sehr klein halten.
- Verschiebungsgrenze (`max_world_position_offset_displacement`) der Pflanzenmaterialien auf 100 cm, sonst wird im Sturm abgeschnitten.
- WPO-Kosten: Nanite muss solche Netze auf dem teureren Weg zeichnen, und mit Schattenverhalten „Auto“ werden Schattenseiten ungültig. Darum je Grasart eine Abschaltweite (`ES\Landscape\Classes\LandscapeGrassType.h:155`): Halme 30 m, Wiese 40 m, Farn 35 m, Unterholzbusch 50 m, Rest 25 m.

**Zielkonflikt WPO-Weite:** Trägt dasselbe Material per WPO auch das Bodenrelief nach (siehe `unreal-boden-streu-und-wald.md`), sacken die Teile beim Abschalten um den Reliefbetrag ab. Dann entweder die Ausblendweite der Pflanze gleich der WPO-Weite setzen oder die WPO-Abschaltung weglassen.

## 7. Eine gemeinsame Windquelle

```
Windstärke (Regler oder Wetter) + Herkunft in Kompassgrad
        -> Wind_ms, Richtungsvektor, aufsummierter Weg
            -> DynamicWind (Bäume, Sträucher, Schilf mit Skelett)
            -> Parametersammlungen der Material-Pflanzen
            -> Wasser: Wind_ms, Windrichtung, WindWeg
            -> Wolkenzug, Regenneigung
            -> eine eigene Sammlung für Ton und Spiel
```

- Bei der Weltlage X Ost, Y Süd weht Wind **aus** Kompassgrad b nach `(-sin b, cos b)`.
- Ändert sich das Tempo im laufenden Spiel, springt jedes Muster, das mit `Zeit × Tempo` rechnet (nach 10 Minuten etwa 21 m je 0,1 m/s). Abhilfe: einen von der Windquelle aufsummierten Weg als Parameter verwenden.
- Wolken: `m_SimpleVolumetricCloud` hat den Vektor `CloudWind` (Stärke je Achse, Alpha als Gesamtfaktor) [Q].
- Python läuft im Spiel nicht. Nötig ist ein Blueprint oder C++-Akteur, der bei Konstruktion, BeginPlay und Tick `UpdateWindParameters` ruft, die Sammlungen setzt und die Position der Figur für ausweichendes Gras schreibt. Vorlage: `BP_GlobalFoliageActor_UE5` aus `ProceduralVegetationEditor/Content/SampleAssets`; ihn nicht zusätzlich ins Level legen, er überschreibt die Werte.
- Zusammenhang Regler 0 bis 100 zu m/s (Beispiel): 0 = 0,3; 20 = 0,8; 40 = 1,8; 60 = 3; 75 = 6; 85 = 9; 100 = 17.

## 8. Pflanzen weichen der Figur aus, Prüfen, Kosten

- Skelettpflanzen (Heide, Weide, Blaubeere, Schilf, Jungbäume): Push-Kapsel an der Figur, `strength` 40 bis 200 ausprobieren.
- Gras und Material-Pflanzen: Verschiebung um die Figurposition aus einer Parametersammlung (Baustein 9.5).
- [Q] Die Kapselkraft wird mit `wind_amplitude` multipliziert (`Sh\DynamicWindEval.usf:1269, 1452`): Stärke 0 heißt, nichts weicht aus.

**Prüfverfahren mit zwei Bildern im Abstand von 0,5 s** (Editor sichtbar, Echtzeit an: `LevelEditorSubsystem.editor_set_viewport_realtime(True)`):

1. Kamera so wählen, dass Kronen vor dem Himmel stehen, ohne Wasser.
2. Nullprobe: `DynamicWind.OverrideSpeed 0`, Quixel-Stärke 0, **8 s warten** (Ausschwingen), messen. Das ist das Grundrauschen (Wolken, Kantenglättung).
3. `OverrideSpeed` 0.5 / 3 / 8 / 16, je 8 s warten, messen. Bestanden: bewegte Fläche steigt mit der Stärke, bei 3 m/s mindestens das Dreifache der Nullprobe.
4. Im Differenzbild müssen Stamm unten dunkel, Kronen und Nadeln hell sein.
5. Ferne: dieselbe Messung in 150, 300 und 450 m.
6. Danach `DynamicWind.OverrideSpeed -1`.

Die eingebaute Böenhülle (100 s) verfälscht Vergleiche, die weit auseinander liegen. Stufen zügig hintereinander messen oder mehrfach wiederholen.

**Budget für 4K auf einer RTX 5090 (Ziele, nicht gemessen) [A]**

| Posten | Budget | Wenn darüber |
|---|---|---|
| DynamicWind-Rechnung | 0,3 ms | `MaxActiveInstances` 128, `PreferAsyncCompute 1` |
| verformtes Nanite-Zeichnen | 1,5 ms | `animation_min_screen_size` 0,05 bis 0,06 |
| Schatten durch Bewegung | 1,5 ms | mehr Komponenten auf `Rigid` |
| WPO Gras und Pflanzen | 0,7 ms | Abschaltweiten kürzen |
| **Wind gesamt** | **höchstens 4 ms** | |

Messen: `stat unit`, `stat gpu` (Eintrag DynamicWind), `stat DynamicWind`, `ProfileGPU`, `stat virtualshadowmapcache`. Vergleich mit und ohne: `r.Skinning.TransformProviders 0` gegen `1`, in 4K im Spielmodus, nicht im kleinen Editorfenster.

## 9. Codebausteine (Unreal-Python, ungeprüfte Entwürfe)

Pfade und Akteurnamen sind Beispiele. Python-Namen sind aus den Headern abgeleitet, einzelne können abweichen.

### 9.1 Winddaten, Schalter und fehlende Anbieter prüfen

```python
import unreal, json, asyncio
DWSK = unreal.load_class(None, '/Script/DynamicWind.DynamicWindSkeletalData')
ml = unreal.MaterialEditingLibrary
ea = unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
reg = unreal.AssetRegistryHelpers.get_asset_registry()
netze, schalter = [], {}
for a in reg.get_assets_by_path('/Game/Megaplant_Library', True):
    art, pfad = str(a.asset_class_path.asset_name), str(a.package_name)
    if art == 'SkeletalMesh' and '/Instances/' not in pfad:
        m = a.get_asset(); d = m.get_asset_user_data_of_class(DWSK)
        e = {'netz': m.get_name(), 'daten': d is not None}
        b = m.get_bounds().box_extent; e['R_m'] = round((b.x*b.x + b.y*b.y + b.z*b.z)**.5 / 100, 1)
        try: e['nanite'] = m.get_editor_property('nanite_settings').get_editor_property('enabled')
        except Exception as x: e['nanite'] = str(x)[:60]
        if d:
            e['an'] = d.get_editor_property('is_enabled')
            e['gruppen'] = [(g.get_editor_property('is_trunk_group'), round(g.get_editor_property('influence'), 2),
                             g.get_editor_property('wind_response_scale')) for g in d.get_editor_property('simulation_groups')]
        netze.append(e); await asyncio.sleep(0)
    elif art == 'MaterialInstanceConstant' and 'Foliage' in pfad:
        mi = a.get_asset()
        schalter[mi.get_name()] = {str(n): ml.get_material_instance_static_switch_parameter_value(mi, n)
                                   for n in ml.get_static_switch_parameter_names(mi) if 'Wind' in str(n)}
ohne = {}
for akt in ea.get_all_level_actors():
    for c in akt.get_components_by_class(unreal.InstancedSkinnedMeshComponent):
        if not c.get_transform_provider():
            ohne[akt.get_actor_label()] = ohne.get(akt.get_actor_label(), 0) + 1
einzeln = sum(isinstance(a, unreal.SkeletalMeshActor) for a in ea.get_all_level_actors())
mpc = unreal.load_asset('/Game/Fab/MaterialParameterCollection/QMPC_GlobalFoliageActor')
werte = {str(p.get_editor_property('parameter_name')): p.get_editor_property('default_value')
         for p in mpc.get_editor_property('scalar_parameters')}
json.dumps(dict(netze=netze, wind_schalter=schalter, ohne_anbieter=ohne, einzelne_skelettakteure=einzeln, quixel=werte))
```

Danach einmal `DynamicWind.LogBoneDerivation 1`, Karte neu laden, in `Saved/DynamicWind/*.json` Knochenzahl und `ModalFrequencyHz` ansehen.

### 9.2 Ferne, Schatten und WPO-Weiten setzen (nach jedem Neubau erneut)

```python
import unreal, asyncio
ea = unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
al = unreal.EditorAssetLibrary; ml = unreal.MaterialEditingLibrary
SB = unreal.ShadowCacheInvalidationBehavior
z = dict(wald=0, nah=0, wpo=0, gras=0)
for a in ea.get_all_level_actors():
    fern = str(a.get_folder_path()).startswith('Weltwald')
    for c in a.get_components_by_class(unreal.InstancedSkinnedMeshComponent):
        c.set_editor_property('animation_min_screen_size', 0.04 if fern else 0.03)
        c.set_editor_property('shadow_cache_invalidation_behavior', SB.RIGID if fern else SB.AUTO)
        z['wald' if fern else 'nah'] += 1
    for c in a.get_components_by_class(unreal.InstancedStaticMeshComponent):
        m = c.get_material(0)
        if m and m.get_base_material().get_name().startswith('M_MS_Foliage'):
            c.set_editor_property('world_position_offset_disable_distance', 6000); z['wpo'] += 1
    await asyncio.sleep(0)
WEITE = dict(Halme=3000, Wiese=4000, Farn=3500, Unterholzbusch=5000)
for p in al.list_assets('/Game/See/Streu'):
    g = unreal.load_asset(p.split('.')[0])
    if isinstance(g, unreal.LandscapeGrassType):
        vs = list(g.get_editor_property('grass_varieties'))
        for v in vs: v.set_editor_property('instance_world_position_offset_disable_distance', WEITE.get(g.get_name()[3:], 2500))
        g.set_editor_property('grass_varieties', vs); al.save_loaded_asset(g); z['gras'] += 1
m = unreal.load_asset('/Game/See/Streu/M_MS_Foliage_Streu')
m.set_editor_property('max_world_position_offset_displacement', 100.0); ml.recompile_material(m); al.save_loaded_asset(m)
str(z)
```

### 9.3 Eine Windquelle setzt alles

```python
# EINE Windquelle. Aufruf mit vorgesetzten REGLER (0..100) und VON (Kompassgrad, woher der Wind kommt)
import unreal, math, json
REGLER = globals().get('REGLER', 60); VON = globals().get('VON', 270)
def kurve(x, p):
    if x <= p[0][0]: return p[0][1]
    for (a, fa), (b, fb) in zip(p, p[1:]):
        if x <= b: return fa + (fb - fa) * (x - a) / (b - a)
    return p[-1][1]
ms = kurve(REGLER, [(0,0.3),(20,0.8),(40,1.8),(60,3),(75,6),(85,9),(100,17)])
r = math.radians(VON); x, y = -math.sin(r), math.cos(r)

al = unreal.EditorAssetLibrary; ml = unreal.MaterialEditingLibrary; at = unreal.AssetToolsHelpers.get_asset_tools()
ea = unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
welt = unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem).get_editor_world()
alle = ea.get_all_level_actors()
W = '/Game/See/Wetter'

# 1) DynamicWind
rausch = '/Game/See/Wind/T_Windrauschen'
if not al.does_asset_exist(rausch):
    al.duplicate_asset('/ProceduralVegetationEditor/SampleAssets/Materials/MaterialFunctions/Textures/T_MultiGust_Perlin', rausch)
    al.save_asset(rausch)
p = unreal.DynamicWindParameters()
for k, v in dict(
        wind_direction = unreal.Vector(x, y, 0),
        wind_speed = kurve(ms, [(0,0),(0.5,1.5),(3,3),(16,16),(17,17)]),
        wind_amplitude = kurve(ms, [(0.5,1.0),(3,1.0),(8,0.9),(16,0.75)]),
        flutter_amplitude_scale_start = kurve(ms, [(0.5,2.0),(3,1.5),(8,1.0)]),
        flutter_amplitude_scale_end = kurve(ms, [(8,1.0),(16,1.5)]),
        flutter_frequency_scale_start = kurve(ms, [(0.5,0.4),(3,0.3),(8,0.25)]),
        flutter_frequency_scale_end = kurve(ms, [(8,1.0),(16,1.2)]),
        wind_texture = unreal.load_asset(rausch)).items():
    p.set_editor_property(k, v)
sub = unreal.get_world_subsystem(welt, unreal.DynamicWindSubsystem)
sub.update_wind_parameters(p)

# 2) Quixel (gespeichert) und Megaplant-Material (nur zur Laufzeit, Engine-Datei bleibt unverändert)
staerke = kurve(ms, [(0,0),(0.5,0.15),(3,0.6),(8,1.6),(16,3.0)])
werte = {'Wind Strength Plants': staerke, 'Wind Strength Trees': staerke,
         'Wind Direction': (math.atan2(y, x) / (2 * math.pi)) % 1.0}
q = unreal.load_asset('/Game/Fab/MaterialParameterCollection/QMPC_GlobalFoliageActor')
l = list(q.get_editor_property('scalar_parameters'))
for e in l:
    n = str(e.get_editor_property('parameter_name'))
    if n in werte: e.set_editor_property('default_value', werte[n])
q.set_editor_property('scalar_parameters', l); al.save_loaded_asset(q)
pve = unreal.load_asset('/ProceduralVegetationEditor/SampleAssets/Materials/MaterialFunctions/MPC_GlobalFoliageActor')
for c in (q, pve):
    for n, v in werte.items(): unreal.MaterialLibrary.set_scalar_parameter_value(welt, c, n, v)

# 3) Wasser
def instanz(name, ordner, eltern):
    pfad = f'{ordner}/{name}'
    if al.does_asset_exist(pfad): return unreal.load_asset(pfad)
    mi = at.create_asset(name, ordner, unreal.MaterialInstanceConstant, unreal.MaterialInstanceConstantFactoryNew())
    ml.set_material_instance_parent(mi, eltern); return mi
wm = instanz('MI_Wasser', '/Game/See/Material', unreal.load_asset('/Game/See/Material/M_Wasser'))
ml.set_material_instance_scalar_parameter_value(wm, 'Wind_ms', ms)
ml.set_material_instance_scalar_parameter_value(wm, 'Windrichtung_rad', math.atan2(y, x))
ml.update_material_instance(wm); al.save_loaded_asset(wm)
for a in alle:
    if a.get_actor_label() == 'Wasser': a.static_mesh_component.set_material(0, wm)

# 4) Wolken
for a in alle:
    if isinstance(a, unreal.VolumetricCloud):
        c = a.get_component_by_class(unreal.VolumetricCloudComponent); alt = c.get_editor_property('material')
        if alt:
            eltern = alt if alt.get_name() != 'MI_Wolken' else alt.get_editor_property('parent')
            mi = instanz('MI_Wolken', W, eltern)
            d = ml.get_material_default_vector_parameter_value(eltern.get_base_material(), 'CloudWind')
            g = math.hypot(d.r, d.g) or 1.0
            ml.set_material_instance_vector_parameter_value(mi, 'CloudWind', unreal.LinearColor(x*g, y*g, d.b, d.a * ms / 5))
            ml.update_material_instance(mi); al.save_loaded_asset(mi); c.set_editor_property('material', mi)

# 5) MPC_Wetter für Ton und Spiel
pfad = W + '/MPC_Wetter'
mpc = unreal.load_asset(pfad) if al.does_asset_exist(pfad) else at.create_asset('MPC_Wetter', W,
      unreal.MaterialParameterCollection, unreal.MaterialParameterCollectionFactoryNew())
neu = dict(Wind_ms=ms, WindX=x, WindY=y)
l = list(mpc.get_editor_property('scalar_parameters'))
for e in l:
    n = str(e.get_editor_property('parameter_name'))
    if n in neu: e.set_editor_property('default_value', neu.pop(n))
for n, v in neu.items():
    e = unreal.CollectionScalarParameter(); e.set_editor_property('parameter_name', n); e.set_editor_property('default_value', v); l.append(e)
mpc.set_editor_property('scalar_parameters', l); al.save_loaded_asset(mpc)
MELDUNG = f'Wind {REGLER}: {ms:.1f} m/s aus {VON} Grad'
json.dumps(dict(meldung=MELDUNG, ms=ms, richtung=[x, y]))
```

### 9.4 Push-Kapsel an die Figur

```python
import unreal
al = unreal.EditorAssetLibrary
bp = unreal.load_asset('/Game/ThirdPerson/Blueprints/BP_ThirdPersonCharacter')
sub = unreal.get_engine_subsystem(unreal.SubobjectDataSubsystem); F = unreal.SubobjectDataBlueprintFunctionLibrary
hs = sub.k2_gather_subobject_data_for_blueprint(bp)
namen = [F.get_object_for_blueprint(F.get_data(h), bp).get_name() for h in hs]
meld = 'schon vorhanden'
if not any('Windschub' in n for n in namen):
    nh, grund = sub.add_new_subobject(unreal.AddNewSubobjectParams(parent_handle=hs[0],
        new_class=unreal.DynamicWindPushCapsuleComponent, blueprint_context=bp))
    sub.rename_subobject(nh, unreal.Text('Windschub'))
    c = F.get_object_for_blueprint(F.get_data(nh), bp)
    c.set_editor_property('capsule_half_height', 90.0); c.set_editor_property('capsule_radius', 70.0)
    c.set_editor_property('strength', 60.0); c.set_editor_property('penetration_falloff', 1.5)
    unreal.BlueprintEditorLibrary.compile_blueprint(bp); al.save_loaded_asset(bp); meld = f'angelegt {grund}'
meld
```

### 9.5 Gras weicht aus

```python
import unreal
al = unreal.EditorAssetLibrary; ml = unreal.MaterialEditingLibrary; at = unreal.AssetToolsHelpers.get_asset_tools()
W = '/Game/See/Wetter'; pfad = W + '/MPC_Wetter'
mpc = unreal.load_asset(pfad) if al.does_asset_exist(pfad) else at.create_asset('MPC_Wetter', W,
      unreal.MaterialParameterCollection, unreal.MaterialParameterCollectionFactoryNew())
if 'FigurPos' not in [str(v.get_editor_property('parameter_name')) for v in mpc.get_editor_property('vector_parameters')]:
    v = unreal.CollectionVectorParameter(); v.set_editor_property('parameter_name', 'FigurPos')
    v.set_editor_property('default_value', unreal.LinearColor(0, 0, -10000000, 80))
    l = list(mpc.get_editor_property('vector_parameters')); l.append(v)
    mpc.set_editor_property('vector_parameters', l); al.save_loaded_asset(mpc)
m = unreal.load_asset('/Game/See/Streu/M_MS_Foliage_Streu'); MP = unreal.MaterialProperty.MP_WORLD_POSITION_OFFSET
alt = ml.get_material_property_input_node(m, MP); meld = 'schon drin'
if not (alt and alt.get_editor_property('desc') == 'Ausweichen'):
    an = ml.get_material_property_input_node_output_name(m, MP) if alt else ''
    E = lambda k, x, y: ml.create_material_expression(m, k, x, y)
    T = unreal.MaterialPositionTransformSource
    wp = E(unreal.MaterialExpressionWorldPosition, -2300, 3400)
    wp.set_editor_property('world_position_shader_offset', unreal.WorldPositionIncludedOffsets.WPT_EXCLUDE_ALL_SHADER_OFFSETS)
    tp = E(unreal.MaterialExpressionTransformPosition, -2000, 3550)
    tp.set_editor_property('transform_source_type', T.TRANSFORMPOSSOURCE_WORLD)
    tp.set_editor_property('transform_type', T.TRANSFORMPOSSOURCE_INSTANCE)
    ml.connect_material_expressions(wp, '', tp, '')
    fp = E(unreal.MaterialExpressionCollectionParameter, -2000, 3700)
    fp.set_editor_property('collection', mpc); fp.set_editor_property('parameter_name', 'FigurPos')
    c = E(unreal.MaterialExpressionCustom, -1700, 3450)
    c.set_editor_property('output_type', unreal.CustomMaterialOutputType.CMOT_FLOAT3)
    ein = []
    for n in 'PHF':
        i = unreal.CustomInput(); i.set_editor_property('input_name', n); ein.append(i)
    c.set_editor_property('inputs', ein)
    c.set_editor_property('code', 'float3 d=P-F.xyz; float r=length(d.xy); float k=saturate(1-r/max(F.w,1))*saturate(1-abs(d.z-60)/150); k*=k; float h=saturate(H.z/40); float2 a=r>1?d.xy/r:float2(1,0); return float3(a*35*k*h,-20*k*h);')
    for q, n in ((wp, 'P'), (tp, 'H'), (fp, 'F')): ml.connect_material_expressions(q, '', c, n)
    s = c
    if alt:
        s = E(unreal.MaterialExpressionAdd, -1400, 3300)
        ml.connect_material_expressions(alt, an, s, 'A'); ml.connect_material_expressions(c, '', s, 'B')
    s.set_editor_property('desc', 'Ausweichen')
    ml.connect_material_property(s, '', MP); ml.recompile_material(m); al.save_loaded_asset(m); meld = 'ergänzt'
meld
```

### 9.6 Bewegung mit zwei Bildern messen

Nutzt einen eigenen kleinen MCP-Client `UE`; an den eigenen Zugang anpassen.

```python
import sys, io, base64, time
sys.path.insert(0, '<PROJEKT>/Werkzeug')
from ue import UE
from PIL import Image, ImageChops
ziel, *k = sys.argv[1:]; x, y, z, pitch, yaw = map(float, k)
ue = UE(55); T = 'SceneCaptureToolset.SceneCaptureToolset'
K = {'translation': {'x': x, 'y': y, 'z': z}, 'rotation': {'pitch': pitch, 'yaw': yaw, 'roll': 0},
     'scale3D': {'x': 1, 'y': 1, 'z': 1}}
v = ue.tool(T + '.ListEditorViewports')[0]['viewportId']
def bild():
    r = ue.sende('tools/call', {'name': 'call_tool', 'arguments': {'toolset_name': T,
        'tool_name': 'CaptureEditorViewport', 'arguments': {'viewportId': v, 'captureTransform': K}}})
    for c in r['content']:
        if c['type'] == 'image': return Image.open(io.BytesIO(base64.b64decode(c['data']))).convert('L')
    raise RuntimeError(str(r)[:300])
bild(); bild()
t0 = time.time(); a = bild(); time.sleep(0.5); t1 = time.time(); b = bild()
d = ImageChops.difference(a, b); h = d.histogram(); n = sum(h)
print(f'bewegt {sum(h[12:]) / n * 100:.2f} %, Mittel {sum(i * c for i, c in enumerate(h)) / n:.2f}, Abstand {t1 - t0:.2f} s')
w, hh = a.size; aus = Image.new('L', (w * 3, hh))
for i, bi in enumerate((a, b, d.point(lambda q: min(255, q * 6)))): aus.paste(bi, (i * w, 0))
aus.save(ziel, quality=88)
```

## 10. Widersprüche und offene Punkte

- **Stammfrequenz einstellen:** Ein erster Bericht empfahl `Modal.CompressTargetMin 0.3` und `Trunk.LengthFrequencyMin 0.3`. Die spätere Quelltextprüfung zeigt, dass beide am Stamm nicht wirken (`Src\DynamicWindProvider.cpp:2074`). Es gilt Abschnitt 5.7.
- **Böenhülle:** Der erste Bericht nennt 0,5- bis 1,5-faches Tempo, der zweite mit Turbulenz Spitzen bis 2,2-fach. Beides stimmt, der zweite Wert schließt die schnellen Wellen ein.
- **Schilfhöhe:** Tabelle 3.2 rechnet mit 1,5 bis 3 m Gesamthalm. Über Wasser sichtbar sind im Frühsommer meist 0,4 bis 2 m, siehe `naturwelt-waldboden-und-vegetation-schweden.md`.
- Keine Messung gefunden: Auslenkung in Metern für Fichte und Birke, Astfrequenzen, Farn, Heidelbeere, Seerosen, Zugtempo der Katzenpfoten.
- Volltexte von Moore & Maguire, Mayer 1987, Py 2006 und Peltola 1999 nicht gelesen.
- Raytracing und Lumen sehen Bäume in Ruhepose (`bDynamicRayTracingGeometry = false`, `InstancedSkinnedMeshSceneProxy.cpp:70`) [Q]; im welligen Wasser fällt das kaum auf.

## Quellen

Links stehen an den Werten. Dazu Engine-Quelltext 5.9.0: `DynamicWindProvider.cpp`, `DynamicWindSubsystem.cpp`, `DynamicWindEval.usf`, `DynamicWindSkeletalData.h`, `NaniteSkinningUpdateViewData.usf`, `VirtualShadowMapCacheManager.cpp`, `LandscapeGrassType.h`. Epic zu Nanite Foliage und Dynamic Wind: https://dev.epicgames.com/documentation/unreal-engine/nanite-foliage
