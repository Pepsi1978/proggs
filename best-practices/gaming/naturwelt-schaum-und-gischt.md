# Naturwelt: Schaum und Gischt auf Seen und an Ufern

**Stand:** 25.12.2026 15:59 · **Gültig für:** Aussehen, Zeitablauf und Zahlen für jede Engine und jede Animation, Technikteil für Unreal Engine 5.9.0 mit Single Layer Water (SLW).
**Herkunft:** Webrecherche, Engine-Quelltext, eigene Rechnung und eine numpy-Nachbildung der Wasserfläche. Schaumtext und Gischt sind in einem Projekt auf 5.9.0 eingebaut und übersetzen dort; Laufzeit und Bildwirkung sind nicht gemessen.

**Kennzeichen:** [B] belegt, Quelle selbst gelesen · [S] nur Suchauszug der Quelle · [Q] Engine-Quelltext 5.9.0 · [A] abgeleitet, gerechnet oder gesetzt · [P] in der numpy-Probe gesehen.
`U` = mittleres Windtempo in 10 m Höhe, `Hs` = kennzeichnende Wellenhöhe, `T` = Periode, `c` = Phasengeschwindigkeit, `J` = Kammstauchung (waagerechte Stauchung der Oberfläche).

## Kurzcheck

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

## 1. Warum Schaum oft aufgemalt wirkt [A]

1. Der Ufersaum hängt nur an der Wassertiefe und zeichnet deshalb eine durchgehende weiße Linie um jeden Fels.
2. Schaum gibt es nur dort, wo **jetzt** ein Kamm ist. Er fährt als dünner Strich mit der Welle mit und hinterlässt nichts.
3. Die Grundfarbe liegt bei 0,7 und mehr, fast deckend: Papierweiß.
4. Das Muster ist gleichmäßiges Rauschen und läuft unabhängig vom Wasser.
5. In der Ferne wird der Schaum einfach auf null gesetzt.

Richtig ist: Schaum entsteht **quer zum Wind auf den Kämmen**, die Front läuft leewärts, dahinter bleibt eine dichte Decke liegen, die löchrig wird und zerfällt.

## 2. Aussehen und Ablauf

### 2.1 Der Brecher auf offenem Wasser (Spilling Breaker)

- [S] Aktives Brechen dauert etwa eine Wellenperiode ([Übersicht zum Wellenbrechen](https://web.njit.edu/~wychoi/pub/PCT_ARFM_13.pdf)).
- [S] Die Front läuft mit etwa 0,8 der Phasengeschwindigkeit (Labor 0,7 bis 0,95), das hintere Ende des Weißwassers steht fast ([Kleiss & Melville 2011](https://airsea.ucsd.edu/wp-content/uploads/sites/10/2019/06/2011_Kleiss_Melville-Journal_of_Atmospheric_and_Oceanic_Technology_vol_28.pdf), [Melville & Matusov 2002](https://airsea.ucsd.edu/wp-content/uploads/sites/10/2019/06/2002_Melville_Matusov-Nature_vol_417.pdf)).
- [S] Die Forschung zählt aktiven Schaum (bricht gerade) und Restschaum getrennt. Die Blasenfahne unter Wasser überlebt den sichtbaren Schaum.
- [S] Zerfallszeit (Fläche fällt auf 1/e): Labor Süßwasser 2,54 s, Salzwasser 3,85 s ([Monahan & Zietlow 1969](https://agupubs.onlinelibrary.wiley.com/doi/abs/10.1029/JC074i028p06961)). Auf dem Meer im Mittel 1,4 bis 4,8 s, einzelne Ereignisse 0,2 bis 10,4 s ([Callaghan 2012](https://data-ww3.ifremer.fr/BIB/Callaghan_etal_JGR2012.pdf)).
- [A] Bild: Der Kamm wird spitz, an der Spitze blitzt es weiß auf, ein ausgefranstes Band rutscht die Leeseite hinab. Dahinter liegt eine dichte Decke mit kleinen Löchern. Die Löcher wachsen, die Decke wird zum Netz, dann zu Fäden und Krümeln. Darunter schimmert braunes Wasser heller, gelblich-ocker.

### 2.2 Bewegung des Schaums gegen den Kamm

- Der Kamm läuft mit c weiter (kleiner See 2,6 bis 4,5 m/s), der Schaum bleibt zurück [S/A].
- [S] Schwimmendes driftet mit 2 bis 4 % des Windtempos ([Treibgut](https://arxiv.org/pdf/2201.12688), nicht speziell für Schaum gemessen).
- [A] Zusätzlich wippt er mit der Kreisbewegung der folgenden Wellen, bis etwa die halbe Wellenhöhe vor und zurück, wandert aber nicht mit.
- [A] Für **eine** Welle: `θ = k·(d·x) − ω·t + φ`, Alter hinter dem Kamm `τ = frac((π/2 − θ)/2π)·T`.
- [A] Bei vielen Wellen liegt der sichtbare Kamm auf keinem Einzelkamm. Allgemein die Stauchung am selben Ort zu früheren Zeiten auswerten: `J(x, t − τ)`. Weil `sin(θ + ωτ) = s·cos ωτ + c·sin ωτ`, kostet jeder Zeitpunkt nur eine Drehung, keinen neuen Sinus je Welle.

### 2.3 Windstreifen und abgewehte Gischt

- [S] Beaufort-Tabelle für offenes Meer: Schaumstreifen ab 7 Bft (13,9 bis 17,1 m/s), ausgeprägt ab 8 Bft (17,2 bis 20,7); ab 8 Bft wehen Kämme als Gischt ab ([NWS](https://www.weather.gov/pqr/Beaufort)).
- Langmuir-Streifen gibt es auf Seen: Lake George 5 bis 25 m Abstand, allgemein 2 bis 300 m ([Thorpe 2004](https://data-ww3.ifremer.fr/BIB/Thorpe_ARFM2004.pdf) [S]). Saubere Schaumlinien erscheinen aber nur bei stetigem, nicht zu starkem Wind ([Seenkunde-Blog Wisconsin](https://blog.limnology.wisc.edu/2021/10/14/langmuir-circulation-explaining-lines-of-bubbles-on-the-surface-of-a-lake/) [B]).
- **Kein Beleg** für Schaumstreifen bei Sturm auf Seen mit rund 3 km freier Strecke. Voreinstellung deshalb: aus.
- [A] Abgewehte Gischt ab etwa 17 m/s: feine Fahnen nur an brechenden Kämmen, 0,1 bis 0,5 m hoch, 0,3 bis 1 s, mit dem Wind.

### 2.4 Farbe

- [S] Frischer, dichter Schaum wirft etwa 0,55 zurück, über die Lebensdauer gemittelt wirksam 0,22 ([NASA Ocean Color](https://oceancolor.gsfc.nasa.gov/data/reprocessing/r2009/whitecap)). Ein Echtzeitmodell rechnet mit 0,4 Lambert ([Dupuy & Bruneton](https://liris.cnrs.fr/Documents/Liris-5812.pdf) [B]).
- [A] Vorgabe: Albedo 0,55 (frisch) bis 0,33 (alt), Farbton 1 / 0,98 / 0,93, Deckung 0,93 bis 0,54.
- [A] Die Helligkeit kommt vom Himmel: bei Sturmbewölkung grauweiß, bei tiefer Sonne warm. Nie selbst leuchten lassen.

### 2.5 Süßwasser gegen Salzwasser [S]

| | Süßwasser | Salzwasser |
|---|---|---|
| Zerfallszeit im Labor | 2,54 s | 3,85 s |
| Blasen | wenige sehr kleine, eher größer (Quellen bei der Größe nicht ganz einig, [Wu 2000](https://journals.ametsoc.org/view/journals/phoc/30/7/1520-0485_2000_030_1809_bpbbwi_2.0.co_2.xml)) | viel mehr Blasen unter 0,5 mm Radius |
| Fläche bei gleichem Wind | deutlich geringer (Große Seen, [Monahan 1969](https://scilit.com/publications/af1d491159f8ddda700d9ca231670bb1)) | höher |
| Ursache | | Salz bremst das Verschmelzen der Blasen ([APS](https://physics.aps.org/articles/v16/155)) |

Grenzflächenaktive Stoffe verlängern vor allem das Abklingen [S]. Für humusreiche Waldseen deshalb 2,6 bis 3,5 s [A].

### 2.6 Gelblicher Huminschaum am Ufer

- [S] Stoffe aus Zersetzung und Moorzufluss senken die Oberflächenspannung, Wind und Wellen schlagen Luft ein. Im Schaum ist der gelöste Kohlenstoff 10- bis 20-fach angereichert ([USGS](https://pubs.usgs.gov/publication/70017744)).
- [S] Frisch weißlich, dann gelbbraun bis braun, sammelt sich an Ufern, zu denen der Wind weht, in Buchten und an Treibholz ([Maine DEP](https://www.maine.gov/dep/water/lakes/foam.html)).
- [A] Albedo etwa 0,40 / 0,30 / 0,15. Zähe Klumpen aus feinen Blasen, Minuten bis Stunden haltbar, 5 bis 30 cm breit, wippt nur leicht.

## 3. Ablauf in Zahlen

Wellen mit spielüberhöhten Werten (rund 1,5- bis 1,8-mal höher als an einem echten See mit 3 km freier Strecke, echte Werte in `naturwelt-see-wasser-und-wellen.md`, 1.1). Dauer, Weg und Breite [A] aus den Regeln in 2.1.

| Wind | Länge / Periode / c | aktiv | Weg der Front (0,8·c·Dauer) | Breite quer zum Wind (0,2 bis 0,5·L) | Aussehen |
|---|---|---|---|---|---|
| 7 m/s | 4,4 m / 1,7 s / 2,6 m/s | 1,0 s | 2 m | 0,9 bis 2,2 m | vereinzelte kleine Kappen |
| 10 | 5,6 / 1,9 / 3,0 | 1,2 s | 3 m | 1,1 bis 2,8 m | regelmäßig Kappen |
| 14 | 7,0 / 2,1 / 3,3 | 1,5 s | 4 m | 1,4 bis 3,5 m | viele Brecher mit Netzschleppe |
| 18 | 8,3 / 2,3 / 3,6 | 1,7 s | 5 m | 1,7 bis 4 m | breite Brecher, etwas Gischt |
| 25 | 12,7 / 2,9 / 4,5 | 2,0 s | 7 m | 2,5 bis 6 m | häufig, Gischt, viel Restschaum |

Verlauf an einem festen Ort [A/P]:

| Alter | Deckung im Fleck | Muster | Dicke / Albedo | Unter Wasser |
|---|---|---|---|---|
| −0,15 bis 0,3 s | bis 93 % | dichte Blasen, ausgefranste Front, Löcher cm-groß | 0,93 / 0,55 | Fahne entsteht |
| 1 s | etwa 65 % | Löcher 2 bis 30 cm | 0,85 / 0,50 | helle Ockerfahne |
| 2,6 s | etwa 34 % | Netz, Löcher 0,2 bis 1 m, Fäden 3 bis 15 cm | 0,68 / 0,42 | Fahne deutlich |
| 5 s | etwa 12 % | zerrissene Fäden, Klumpen | 0,55 / 0,33 | Fahne verblasst |
| 7,5 s | unter 5 % | Krümel (Baustein blendet ab 5,6 s aus) | | Rest bis etwa 8 s |

### 3.1 Flächenanteil

| Wind | Callaghan 2008 (Meer) [S] | Monahan & O'Muircheartaigh `3,84e-6·U^3,41` | Zielwert kleiner See [A] | Schwelle g [P] |
|---|---|---|---|---|
| 7 m/s | 0,11 % | 0,29 % | 0,15 % | 3,35 |
| 10 | 0,80 % | 0,99 % | 0,7 % | 2,97 |
| 14 | 2,0 % | 3,1 % | 1,8 % | 2,66 |
| 18 | 3,8 % | 7,3 % | 3,5 % | 2,40 |
| 25 | 9,5 % (außerhalb der Gültigkeit) | 22 % | 8 % | 2,01 |

- [S] [Callaghan 2008](https://data-ww3.ifremer.fr/BIB/Callaghan_etal_GRL2008.pdf): `W% = 3,18e-3·(U − 3,7)³` von 3,7 bis 11,25 m/s, `W% = 4,82e-4·(U + 1,98)³` von 9,25 bis 23 m/s.
- [S] Auf Süßwasserseen springt der Anteil bei 7 bis 8 m/s an und bleibt unter den Meereswerten, besonders bei viel Wind. Ein Gesetz speziell für kleine Seen wurde nicht gefunden.
- [A/P] `g` ist die Schwelle auf die normierte Stauchung J/σ der langen Wellen: `g = 3,35 − 1,04·ln(U/7)`. In der Probe auf die Zielwerte geeicht. Weil J auf σ normiert ist, bleibt die Deckung bei anderer Wellenhöhe gleich, bei anderer Wellenlänge nur ungefähr.

## 4. Am Felsufer

- [S] Wellenauflauf an glatter Schräge (EurOtop): `R2% = 1,65·ξ·Hm0`, höchstens `(4 − 1,5/√ξ)·Hm0`, `ξ = tan(Neigung)/√(H/L)`. Nur 2 % der Wellen laufen höher. Rauer Fels mindert den Wert ([Wellenauflauf](https://mfardelli.github.io/test_margherita/main/chapters/chapter5/5.3.html)).
- [S] Ablaufen dauert länger als Auflaufen; der Rücklauf erreicht ein Drittel bis die Hälfte des Auflaufs.
- [S] An steilen Wänden mit eingeschlossener Luft fliegt Wasser mehrfach wellenhoch ([Dissertation Edinburgh](https://era.ed.ac.uk/bitstreams/feba88c2-e70d-4c8c-a794-8b75d9447dd5/download)).

Gerechnet [A] mit den überhöhten Spielwellen:

| Wind | Hs Spiel / echt | Periode | R2% bei 15° (Saumbreite) | bei 30° (Breite) | bei 60° (Breite) |
|---|---|---|---|---|---|
| 7 m/s | 0,29 / 0,20 m | 1,7 s | 0,50 m (1,9 m) | 0,9 m (1,5 m) | 1,0 m (0,6 m) |
| 10 | 0,42 / 0,28 | 1,9 | 0,7 (2,5) | 1,3 (2,2) | 1,4 (0,8) |
| 14 | 0,59 / 0,39 | 2,1 | 0,9 (3,3) | 1,7 (3,0) | 2,0 (1,1) |
| 18 | 0,76 / 0,50 | 2,3 | 1,1 (4,1) | 2,2 (3,8) | 2,6 (1,5) |
| 25 | 1,26 / 0,70 | 2,9 | 1,8 (6,6) | 3,7 (6,3) | 4,2 (2,4) |

Das sind Obergrenzen für glatten Fels. [A] Sichtbarer Normalfall: Auflauf 0,7 bis 1 × Hs, weißer Saum etwa ein Drittel der Tabellenbreite.

Zeitablauf je Welle [A]:

| Zeit | Geschehen |
|---|---|
| 0 | Kamm trifft, weiße Krone, Spritzer nur an steilen, angeströmten Stellen (Flugzeit 0,4 bis 1 s) |
| 0 bis 0,4 T | Wasser läuft als dünne, blasige Zunge auf |
| 0,4 bis 1 T | Rücklauf, Schaum bleibt fleckig liegen und wird seewärts in Fäden gezogen |
| 1 bis 4 s | Rinnsale aus Rissen und über Kanten, 1 bis 3 cm breit |
| 2 bis 6 s | Schaumreste an der höchsten Linie platzen |
| dauernd | Fels bis etwa R2% dunkel und glänzend; bei Wind trocknet er nicht, danach in Minuten |

Nasser Rand im Bodenmaterial [A]: Höhe nicht fest, sondern `max(0,12 m, 1,2·Hs)` mit unregelmäßiger Oberkante, Spritzflecken bis `2·Hs`.

## 5. Technik im Vergleich

| Verfahren | Vorteil | Nachteil | Wofür |
|---|---|---|---|
| Stauchung (Jacobi) nur vom jetzigen Zeitpunkt | billig | keine Spur, fährt mit der Welle | gar nicht allein |
| Jacobi + Render Target mit Abklingen ([Crest](https://crest.readthedocs.io/en/4.11/user/ocean-simulation.html); [Sea of Thieves](https://history.siggraph.org/wp-content/uploads/2022/09/2018-Talks-Ang_The-Technical-Art-of-Sea-of-Thieves.pdf) zeichnet den Puffer mit Rückkopplung weich) [S] | Kielwellen und Gegenstände möglich | Simulation je Bild um die Kamera, begrenzter Bereich, verschmiert das Netz | Boote, Schwimmer |
| Phase hinter dem Kamm je Einzelwelle | billig, ortsfest | passt nicht zum Summenkamm | eine einzige Welle |
| **Analytische Geschichte `J(x, t − τ)`** | ortsfest, quer zum Wind, deterministisch, seeweit, nur Material | 20 Stützstellen, kennt keine Gegenstände | **Wellenschaum** |
| Mittelwert in der Ferne, `W = ½ + ½·erf((ε − μ)/(σ·√2))` ([Dupuy & Bruneton](https://liris.cnrs.fr/Documents/Liris-5812.pdf)) [B] | kein Flimmern | | als Tabelle je Wind |

Regeln für jede Engine:

- **Mip-Falle [A/P]:** Rangwerte mitteln sich in der Ferne zu 0,5, eine harte Schwelle kippt dann auf 0 oder 1. Die Kante mit dem Pixelfußabdruck aufweiten und ab 0,15 bis 0,6 m Pixelgröße direkt die Deckung nehmen.
- **Beleuchtung:** Rauheit zur Schaumstelle auf 0,65, Mikronormalen aus der Blasenhöhe, Kräuselwellen unter Schaum um 40 % dämpfen. Blasenfahne: Streukoeffizient × `1 + 40·Fahne` [A, Startwert].
- **Ufersaum:** Brechtiefe etwa H/0,78 **mal** Ankunft hoher Kämme aus derselben Geschichte, dazu Windoffenheit aus einer Seemaske (liegt windaufwärts Wasser?).
- **Seemaske:** eine Textur mit dem Abstand zum Ufer (0 = Land, 1 = 100 m) genügt für Windoffenheit, Lee und Buchten.
- [Q] SLW multipliziert die Diffusfarbe mit `Opacity` und das Wasser darunter mit `1 − Opacity` (`BasePassPixelShader.usf:1172-1173, 1415-1416`). `Opacity` ist also genau die Deckung.
- **Kosten [A, nicht gemessen]:** rund 2000 Rechenschritte und 5 bis 7 Texturabrufe mehr je Wasserpixel, grob 0,2 bis 0,5 ms auf einer Karte der Spitzenklasse. Unter 4 m/s und jenseits 3 m Pixelgröße wird die Rechnung übersprungen.
- **Grenzen:** Wellen steilen am Ufer nicht auf und brechen dort nicht um. Auflaufen am Fels braucht eigene Geometrie.
- **Fertige Schaumtexturen:** Unter den kostenlosen Quixel-Inhalten auf Fab wurde keine gefunden, nur fremde Bezahlpakete (ungeprüft). Das Rezept in Abschnitt 6 ersetzt sie.

## 6. Texturrezept (vollständiges Python)

1. **Lochfeld:** gewichtetes, periodisches Voronoi mit log-normalen Zellgewichten: `dw_i = |x − c_i|/w_i`, `wand = F1/F2` (0 = Lochmitte, 1 = Zellwand). Koordinaten vorher mit periodischem Rauschen verzerren.
2. **Mehrere Lochgrößen multiplizieren:** `ρ = wand1^a · wand2^b · wand3^c · exp(Klumpenrauschen)`. Ein Loch auf irgendeiner Skala bleibt ein Loch.
3. **Blasen:** Halbkugeln `h = √(r² − d²)` in Haufen, Radien 3 / 5 / 9 / 16 mm, heller Rand `exp(−((d/r − 0,82)/0,2)²)`.
4. **Rang:** `rang = Platz in der Sortierung / N²`.
5. **Kacheln:** fein 1,6 m (1,6 mm je Pixel), Netz 6 m, Schlieren 24 m. Alles periodisch (FFT-Rauschen, `cKDTree(boxsize=1)`).
6. **Packen:** R fein, G Netz, B Schlieren, A Blasenhöhe in `schaum_rgba.png`.

Verworfen [P]: reines Rauschen (sah nach Rauschen aus) und gezeichnete Streifenlinien (sahen aufgemalt aus). Aufruf: `python schaum_texturen.py [Zielordner]`, braucht numpy, scipy, Pillow, rund 8 s. Der Lauf aus dieser Datei ergibt bitgleich dieselbe Textur wie im Projekt.

```python
"""Kachelbare Schaumtexturen (numpy/scipy/Pillow), ausserhalb der Engine.  python schaum_texturen.py [Zielordner]
R = Blasennetz fein (Kachel 1,6 m), G = Netz grob (6 m), B = Schlieren (24 m), A = Blasenhoehe (fein).
R, G, B sind RANG-Texturen (gleichverteilt 0..1): 'wert > 1-c' bedeckt genau den Flaechenanteil c."""
import os, sys
import numpy as np
from scipy.spatial import cKDTree
from PIL import Image
AUS = (sys.argv[1] if len(sys.argv) > 1 else '.').rstrip('/') + '/'
os.makedirs(AUS, exist_ok=True)
N = 1024

def fbm(seed, beta=2.0, kmin=1, kmax=256, ax=1.0, ay=1.0):
    """periodisches Rauschen aus gefiltertem weissem Rauschen (FFT -> nahtlos), Mittel 0, Streuung 1"""
    g = np.random.default_rng(seed)
    f = np.fft.fft2(g.standard_normal((N, N)))
    k = np.fft.fftfreq(N) * N
    kx, ky = np.meshgrid(k * ax, k * ay)
    kr = np.sqrt(kx * kx + ky * ky)
    amp = np.where((kr >= kmin) & (kr <= kmax), np.maximum(kr, 1) ** (-beta / 2 - 0.5), 0)
    a = np.fft.ifft2(f * amp).real
    return (a - a.mean()) / a.std()

def rang(a):
    r = np.empty(a.size)
    r[np.argsort(a, axis=None)] = (np.arange(a.size) + 0.5) / a.size
    return r.reshape(a.shape)

# Pixelmitten in [0,1)^2
_u = (np.arange(N) + 0.5) / N
U, V = np.meshgrid(_u, _u)

def zellen(seed, n, wu, wv, sigma_w=0.45, k=10):
    """gewichtetes, periodisches Voronoi: ungleich grosse, runde Loecher (Apollonius-Boegen).
    Rueckgabe: F1, F2 in Einheiten der mittleren Zellweite; wu, wv = verzerrte Koordinaten"""
    g = np.random.default_rng(seed)
    p = g.random((n, 2))
    w = np.exp(g.normal(0, sigma_w, n))
    t = cKDTree(p, boxsize=1.0)
    q = np.stack([wu.ravel() % 1.0, wv.ravel() % 1.0], 1)
    q[q >= 1.0] = 0.0
    d, i = t.query(q, k=k, workers=-1)
    dw = d / w[i]
    dw.partition(1, axis=1)
    s = np.sqrt(n)
    return (dw[:, 0] * s).reshape(N, N), (dw[:, 1] * s).reshape(N, N)

def wand(seed, n, wu, wv, sigma_w=0.45):
    """0 im Lochmittelpunkt, 1 auf der Zellwand: Schwellwert darauf = Loecher wachsen mit dem Alter"""
    f1, f2 = zellen(seed, n, wu, wv, sigma_w)
    return np.clip(f1 / (f2 + 1e-6), 0, 1)

def verzerrt(seed, amp_grob, amp_fein):
    wu = U + amp_grob * fbm(seed, 2.6, 2, 24) + amp_fein * fbm(seed + 1, 1.6, 16, 160)
    wv = V + amp_grob * fbm(seed + 2, 2.6, 2, 24) + amp_fein * fbm(seed + 3, 1.6, 16, 160)
    return wu, wv

def blasen(seed, meter, klassen, haufen):
    """Halbkugel-Blasen, Radien in m, periodisch. klassen = [(radius_m, bedeckung)]"""
    g = np.random.default_rng(seed)
    h = np.zeros((N, N)); rand = np.zeros((N, N))
    q = np.stack([U.ravel(), V.ravel()], 1)
    ph = rang(haufen)
    for j, (r, bed) in enumerate(klassen):
        rn = r / meter
        n = int(bed / (np.pi * rn * rn))
        p = g.random((int(n * 2.2), 2))
        keep = ph[(p[:, 1] * N).astype(int), (p[:, 0] * N).astype(int)] > g.random(len(p))   # in Haufen
        p = p[keep][:n]
        rr = rn * np.exp(g.normal(0, 0.22, len(p)))
        d, i = cKDTree(p, boxsize=1.0).query(q, k=1, workers=-1)
        x = (d / rr[i]).reshape(N, N)
        kuppe = np.sqrt(np.clip(1 - x * x, 0, 1))
        ring = np.exp(-((x - 0.82) / 0.2) ** 2) * (x < 1.1)          # heller Rand der Blase
        h = np.maximum(h, kuppe * r)
        rand = np.maximum(rand, ring * (0.55 + 0.45 * min(1, r / 0.006)))
    return h, rand

# ---------- FEIN (1,6 m): Blasen 2..16 mm, Loecher 2..20 cm ----------
wu, wv = verzerrt(11, 0.018, 0.0035)
s1 = wand(21, 110, wu, wv, 0.55)          # Loecher rund 15 cm
s2 = wand(22, 800, wu, wv, 0.60)          # rund 6 cm
s3 = wand(23, 5200, wu, wv, 0.60)         # rund 2 cm
haufen = fbm(31, 2.2, 3, 90)
h, ring = blasen(41, 1.6, [(0.016, 0.07), (0.009, 0.16), (0.005, 0.30), (0.0030, 0.45)], haufen + 2.5 * s1)
rho_f = (s1 ** 1.1 * s2 ** 0.75 * s3 ** 0.40 * np.exp(0.16 * fbm(32, 2.6, 2, 30))
         + 0.10 * ring + 0.035 * fbm(33, 1.0, 60, 400))
fein = rang(rho_f)
hoehe = h / h.max()

# ---------- NETZ (6 m): Loecher 0,1..1,2 m, Faeden 2..15 cm, Klumpen und leere Flecken ----------
wu, wv = verzerrt(51, 0.030, 0.0065)
g1 = wand(61, 60, wu, wv, 0.55)           # Loecher rund 80 cm
g2 = wand(62, 380, wu, wv, 0.60)          # rund 30 cm
g3 = wand(63, 2600, wu, wv, 0.60)         # rund 12 cm
g4 = wand(64, 14000, wu, wv, 0.55)        # rund 5 cm, koernt die Faeden
dichte = fbm(71, 3.0, 2, 14)
rho_n = (g1 ** 2.2 * g2 ** 1.1 * g3 ** 0.55 * g4 ** 0.22 * np.exp(0.33 * dichte + 0.10 * fbm(72, 1.8, 10, 90))
         + 0.022 * fbm(73, 0.6, 90, 450))
netz = rang(rho_n)

# ---------- SCHLIEREN (24 m, x = Windrichtung): nur eine schwache Dichteschwankung DES NETZES, keine Striche ----------
wv3 = V + 0.035 * fbm(81, 2.8, 1, 10) + 0.008 * fbm(82, 2, 8, 60)
g = np.random.default_rng(83)
band = np.zeros((N, N))
for j, y0 in enumerate((np.arange(5) + g.random(5) * 0.7) / 5):
    d = np.abs((wv3 - y0 + 0.5) % 1.0 - 0.5)
    br = 0.022 * np.exp(0.35 * fbm(90 + j, 2.2, 1, 12, ax=1, ay=4))
    band = np.maximum(band, np.exp(-(d / br) ** 2) * np.clip(0.6 + 0.7 * fbm(100 + j, 2.6, 1, 16, ax=1, ay=6), 0, 1.4))
# Netz 4x gekachelt (= 6 m je Kachel), leicht in Windrichtung gezogen
iy = ((V + 0.012 * fbm(84, 2.2, 3, 40)) * 4 % 1.0 * N).astype(int) % N
ix = ((U + 0.012 * fbm(85, 2.2, 3, 40)) * 2 % 1.0 * N).astype(int) % N
rho_s = netz[iy, ix] + 0.30 * np.clip(band, 0, 1) + 0.05 * fbm(86, 2.0, 2, 12, ax=1, ay=4)   # Netz, nur dichter in den Baendern
streif = rang(rho_s)

Image.fromarray((np.dstack([fein, netz, streif, hoehe]) * 255 + 0.5).astype(np.uint8), 'RGBA').save(AUS + 'schaum_rgba.png')

# Vorschau: je Textur drei Bedeckungen (80, 45, 18 %)
def deck(r, c, weich=0.04):
    return np.clip((r - (1 - c)) / weich + 0.5, 0, 1)
wasser = np.array([38, 33, 24.]) ; schaum = np.array([205, 204, 196.])
blatt = Image.new('RGB', (1820, 1820), (255, 255, 255))
for y, (r, art) in enumerate(((fein, 0), (netz, 1), (streif, 2))):
    for x, c in enumerate((0.80, 0.45, 0.18)):
        a = deck(r, c, 0.05)
        if art == 0:
            a = a * (0.70 + 0.30 * np.clip(ring * 0.8 + hoehe + 0.25, 0, 1))
        else:
            a = a * (0.62 + 0.38 * np.tile(np.asarray(Image.fromarray((deck(fein, 0.8, 0.2) * 255).astype(np.uint8)).resize((256, 256), Image.LANCZOS)) / 255.0, (4, 4)))
        im = wasser + (schaum - wasser) * a[..., None]
        blatt.paste(Image.fromarray(im.astype(np.uint8)).resize((600, 600), Image.LANCZOS), (x * 610, y * 610))
blatt.save(AUS + 'schaum_vorschau.png')
print('fertig:', AUS + 'schaum_rgba.png')
```

Import: sRGB aus, Kachelung an (`TA_WRAP`), Kompression BC7, Mips an. In der Kontrolle auf nahtlose Kanten und auf den Mittelwert achten: Jeder Rangkanal muss im Mittel 0,5 haben.

## 7. HLSL für das Wassermaterial

Fassung aus der Recherche, verallgemeinert: Die Lage der Seemaske steht in zwei Konstanten. Kommentare ohne Umlaute, weil HLSL-Texte damit seltener Ärger machen. Alle Blöcke dieses Abschnitts sind mit `dxc -T ps_6_6` außerhalb von Unreal übersetzt.

### 7.1 Was das Material schon mitbringen muss

| Name | Bedeutung |
|---|---|
| `p` | Weltlage in m (`WorldPosition.xy·0,01`), bei verschobenem Wassernetz die verschobene Lage |
| `T`, `Wind`, `WR` | Zeit s, Windmittel m/s, Windrichtung im Bogenmaß (wohin) |
| `fp` | Pixelgröße auf dem Wasser in m, `Abstand·Pixelwinkel/√|V.z|` |
| `tief` | senkrechte Wassertiefe in cm |
| `wd` | `float2(cos(WR), sin(WR))` |
| `sl`, `rest`, `RM` | Höhensteigung, verlorene Neigungsvarianz, größte Rauheit (wie in `naturwelt-see-wasser-und-wellen.md`, 6.1) |
| `ST` / `SM` | Schaumtextur (Abschnitt 6) / Seemaske, Kanal G = Abstand zum Ufer (0 = Land, 1 = 100 m) |
| `GD`, `GS`, `GJ`, `HS`, `SJ` | Ergebnis von `see10`: Verschiebung, Steigung, Stauchung, Wellenhöhe, Streuung |

Zwölf feste Wellenlängen, damit bei Windwechsel nichts springt. Diese Funktionen gehören in `struct Nz` (mit `h`, `r`, `wert` aus dem genannten Baustein), direkt vor `} n;`:

```hlsl
 // Hoehe (x) und Hauptwellenlaenge (y) nach Wind bei rund 3 km freier Strecke, spielueberhoeht
 float2 seegang(float U){ float st=smoothstep(17,30,U); return float2(.042*U*saturate((U-.9)/3.2)*(1+.30*st), 1.2*pow(max(U,.5),.667)*(1+.35*st)); }

 // zelle = Pixel- oder Netzweite in m: Wellen, die darunter fallen, werden ausgeblendet
 void see10(float2 p,float t,float U,float wr,float zelle,out float3 D,out float2 S,out float J,out float HS,out float SJ){
  const float L[12]={27,20.5,15.5,11.8,9,6.9,5.3,4.05,3.1,2.35,1.8,1.35}; const float O[12]={.05,-.16,.12,-.28,.20,-.10,.34,-.24,.06,.42,-.46,.28};
  float2 sg=seegang(U); SJ=1e-4; HS=sg.x; float lp=sg.y, sum=1e-5, w[12]; D=0; S=0; J=0;
  [unroll] for(int k=0;k<12;k++){ float x=L[k]/lp; w[k]=x*x*exp(-1.25*x*x); sum+=w[k]; }
  [unroll] for(int k=0;k<12;k++){
   float2 d; sincos(wr+O[k],d.y,d.x); float kx=6.2831853/L[k], om=sqrt(9.81*kx);
   float a=HS*.25*sqrt(2*w[k]/sum)*saturate(L[k]/(3*max(zelle,.001))-1)*(.35+1.3*wert(p/(L[k]*2.4)-d*t*om/kx*.5/(L[k]*2.4)+k*7.31));
   float s,c; sincos(kx*dot(d,p)-om*t+k*2.4,s,c); D+=float3(d*a*c*.85,a*s); S+=d*a*kx*c; J+=a*kx*s; SJ+=a*a*kx*kx*.5; }
  SJ=sqrt(SJ); S/=max(1-.85*J,.35); }
```

### 7.2 Brech-Geschichte (ebenfalls in `struct Nz`)

```hlsl
 // Stauchung (Jv) und Hoehe (Hv) der langen Wellen an diesem Ort vor tau = -0.15 + 0.3*i s, i = 0..19
 void verlauf(float2 p,float t,float U,float wr,out float4 Jv[5],out float4 Hv[5]){
  const float L[12]={27,20.5,15.5,11.8,9,6.9,5.3,4.05,3.1,2.35,1.8,1.35}; const float O[12]={.05,-.16,.12,-.28,.20,-.10,.34,-.24,.06,.42,-.46,.28};
  float2 sg=seegang(U); float HS=sg.x, lp=sg.y, sum=1e-5, w[12], SJ=1e-12, SH=1e-12;
  [unroll] for(int b=0;b<5;b++){ Jv[b]=0; Hv[b]=0; }
  [unroll] for(int k=0;k<12;k++){ float x=L[k]/lp; w[k]=x*x*exp(-1.25*x*x); sum+=w[k]; }
  [unroll] for(int k=0;k<12;k++){
   float m=smoothstep(.35,.65,L[k]/lp);                        // nur Wellen ab etwa halber Hauptlaenge brechen
   [branch] if(m>0){
    float2 d; sincos(wr+O[k],d.y,d.x); float kx=6.2831853/L[k], om=sqrt(9.81*kx), am=HS*.25*sqrt(2*w[k]/sum);
    float a=am*(.35+1.3*wert(p/(L[k]*2.4)-d*t*om/kx*.5/(L[k]*2.4)+k*7.31));
    float s,c; sincos(kx*dot(d,p)-om*t+k*2.4,s,c);
    float ome=om-kx*.25*cos(O[k]);                             // Schaum treibt 0,25 m/s mit dem Wind
    float4 sv,cv; sincos(ome*(float4(0,.3,.6,.9)-.15),sv,cv);
    float4 S4=s*cv+c*sv, C4=c*cv-s*sv;
    float sd,cd; sincos(ome*1.2,sd,cd);
    [unroll] for(int b=0;b<5;b++){ Jv[b]+=m*kx*a*S4; Hv[b]+=m*a*S4; float4 nx=S4*cd+C4*sd; C4=C4*cd-S4*sd; S4=nx; }
    SJ+=.52*m*m*am*am*kx*kx; SH+=.52*m*m*am*am;
   }
  }
  [unroll] for(int b=0;b<5;b++){ Jv[b]/=sqrt(SJ); Hv[b]/=sqrt(SH); }
 }
```

### 7.3 Pixelteil

Vor die Zeile `float3 N=normalize(float3(-sl,1));` setzen, er ändert `sl`. Zusätzliche Ausgänge des Custom-Knotens: `Schaum` (float), `SchaumFarbe` (float3), `Fahne` (float).

```hlsl
#define SEE_U float2(-2048,-2048)      // Ursprung der Seemaske in m (eigener Wert)
#define SEE_G float2(4096,4096)        // Groesse der Seemaske in m (eigener Wert)
#define SEE(q) SM.SampleLevel(Material.Clamp_WorldGroupSettings,((q)-SEE_U)/SEE_G,0).g
// ---- Schaum: Brech-Geschichte + Rangtexturen + Ufersaum + Huminschaum ----
float uf0=SEE(p);                                                  // Abstand zum Ufer: 0 = Land, 1 = 100 m
float2 wq=float2(-wd.y,wd.x), qs=p-GD.xy-wd*.25*T;                 // Ruhelage des Wasserteilchens: wippt mit, laeuft nicht mit
float2 ql=float2(dot(qs,wd),dot(qs,wq)), ww=float2(n.wert(qs/1.9),n.wert(qs/1.9+float2(31,7)))-.5;
#if PIXELSHADER && !RAYHITGROUPSHADER
float2 dqx=ddx(ql), dqy=ddy(ql), dpx=ddx(p), dpy=ddy(p);           // Ableitungen ausserhalb der Verzweigungen
#else
float2 dqx=float2(fp,0), dqy=float2(0,fp), dpx=dqx, dpy=dqy;       // Raytracing-Treffer kennen kein ddx/ddy
#endif
float2 uF=ql/1.6+.12*ww;
float4 tF=ST.SampleGrad(STSampler,uF,dqx/1.6,dqy/1.6);             // R fein, A Blasenhoehe
float g1=ST.SampleGrad(STSampler,ql*float2(.83,1)/6+.05*ww,dqx/6,dqy/6).g;
float g2=ST.SampleGrad(STSampler,float2(dot(ql,float2(.8,.6)),dot(ql,float2(-.6,.8)))/9.7+float2(.37,.11),dqx/9.7,dqy/9.7).g;
float netzT=saturate(.5+.7071*(g1+g2-1)), fein=tF.r, weich=clamp(.10+fp/.12,.10,1);   // zwei Lagen gegen sichtbare Kachel

float tm=tief*.01, db=.78*HS+.05;                                  // Wassertiefe in m, Brechzone
float expo=0, lee=0;                                               // windoffen? Anstroemufer?
[branch] if(Wind>3 && tm<db+.4 && uf0<.12){
 expo=smoothstep(.01,.05,SEE(p-wd*25))*(.35+.65*smoothstep(.01,.05,SEE(p-wd*90)));
 lee=1-smoothstep(.005,.03,SEE(p+wd*7));
}

float deck=0, alter=0, fahne=0, ufer=0, ualt=0, urest=0;
[branch] if(Wind>4 && fp<3){
 float4 Jv[5],Hv[5]; n.verlauf(p,T,Wind,WR,Jv,Hv);
 float grenze=3.35-1.04*log(max(Wind,7)/7);                        // auf den Flaechenanteil geeicht
 float2 rd=float2(p.x*.83+p.y*.56,-p.x*.56+p.y*.83);               // gedrehtes Rauschen, sonst eckige Flecken
 float zk=(n.wert(rd/float2(3.1,2.1)+float2(5.1,0))-.5)*1.5+(n.wert(rd.yx/float2(1.05,1.3)+float2(3.7,9.3))-.5)*.95+(n.wert(rd/.41+float2(0,2.9))-.5)*.5;
 float zk2=(n.wert(qs/float2(1.3,.9))-.5)*1.5+(n.wert(qs/.37+float2(4,0))-.5)*.8;
 float best=0, gew=0;
 [unroll] for(int b=0;b<5;b++){
  float4 al=max(float4(0,.3,.6,.9)+b*1.2-.15,0), ende=1-smoothstep(4.2,5.6,al);
  float4 v=smoothstep(grenze-.2,grenze+.55,Jv[b]+zk), v1=v*exp(-al/2.6)*ende, p6=v1*v1; p6*=p6*p6;
  best=max(best,max(max(v1.x,v1.y),max(v1.z,v1.w))); alter+=dot(p6,al); gew+=dot(p6,1);
  float4 f=v*exp(-al/4)*ende; fahne=max(fahne,max(max(f.x,f.y),max(f.z,f.w)));
  float4 hit=smoothstep(.9,2.3,Hv[b]+zk2)*exp(-al/1.6), r4=smoothstep(.3,1.8,Hv[b]+zk2)*exp(-al/4);
  [unroll] for(int j=0;j<4;j++){ if(hit[j]>ufer){ ufer=hit[j]; ualt=al[j]; } }
  urest=max(urest,max(max(r4.x,r4.y),max(r4.z,r4.w)));
 }
 alter/=max(gew,1e-9);
 deck=min(best*1.05,.93)*smoothstep(5.5,8,Wind);
}

// Kaemme und Restschaum
float jung=saturate((fein-(1-deck))/weich+.5);
float alt=saturate((netzT-(1-deck))/weich+.5)*(1-.45*(1-saturate((fein-.25)/.5))*(1-saturate(fp/.05)));
float wa=smoothstep(.25,1.5,alter);
float cov=lerp(jung,alt,wa)*saturate(deck*25);
cov=lerp(cov,deck*(1-.22*wa),smoothstep(.15,.6,fp));               // fern: die Deckung selbst
cov*=1-.42*smoothstep(0,4.5,alter);                                // duenner werden
cov=lerp(cov,.75*9.2e-6*pow(Wind,2.85)*smoothstep(5.5,8,Wind),smoothstep(.8,3,fp));   // ganz fern: Mittelwert, kein Flimmern

// Ufersaum: nur wo gerade oder eben ein hoher Kamm ankam, nur windoffen
float amt=min(max(ufer*(1-smoothstep(.3*db,db,tm)),urest*(1-smoothstep(.05,.12+.12*HS,tm))*.7),.9)
         *smoothstep(4,9,Wind)*expo*(1-smoothstep(.06,.12,uf0));
float2 uq=ql+float2(.35*HS*saturate(ualt/1.5),0);                  // Ruecklauf zieht das Muster seewaerts
float uf=ST.SampleGrad(STSampler,uq/1.6+.12*ww,dqx/1.6,dqy/1.6).r, un=ST.SampleGrad(STSampler,uq/3.6+float2(0,.3),dqx/3.6,dqy/3.6).g;
float ucov=lerp(saturate((uf-(1-amt))/weich+.5),saturate((un-(1-amt))/weich+.5),smoothstep(.2,1.2,ualt))*saturate(amt*25)*(1-.35*smoothstep(0,4,ualt));

// Huminschaum: gelbbraun, zaeh, nur am Anstroemufer und in Buchten
float hum=0, hf=0;
[branch] if(expo*lee>0 && tm<.35){
 float seit=2-smoothstep(.005,.03,SEE(p+wq*9))-smoothstep(.005,.03,SEE(p-wq*9));
 float bucht=saturate(.5+.5*seit);
 float menge=smoothstep(0,1,(n.wert((p-wd*T*.03+.03*sin(T*1.3))/float2(.9,1.7))-.45)*3+bucht*1.2-.5)
            *(1-smoothstep(.03,.16+.14*bucht,tm))*smoothstep(3,8,Wind)*expo*lee;
 hf=ST.SampleGrad(STSampler,p/.9+.2*n.wert(p/float2(.23,.31)+7),dpx/.9,dpy/.9).r;
 hum=saturate((hf-(1-.93*menge))/.15+.5)*saturate(menge*25);
}

// Zusammensetzen
float korn=.78+.22*saturate(tF.a*1.6+(fein-.5)*.8)*(1-saturate(fp/.05))+.11*saturate(fp/.05);
float3 cK=float3(1,.98,.93)*(.55-.22*smoothstep(0,4.5,alter))*korn;
float3 cU=float3(1,.98,.93)*(.55-.20*smoothstep(0,3,ualt))*(.8+.3*uf);
float3 cH=float3(.40,.30,.15)*(.65+.6*hf);
Schaum=max(cov,max(ucov,hum*.95));
SchaumFarbe=(cK*cov+cU*ucov+cH*hum)/max(cov+ucov+hum,1e-4);
Fahne=fahne*smoothstep(5.5,8,Wind)*(1-Schaum)*(1-smoothstep(.8,3,fp));
// Kraeuselwellen unter Schaum daempfen, Blasenrelief aufsetzen
sl*=1-.4*Schaum;
[branch] if(cov>.01 && fp<.02){
 float hx=ST.SampleGrad(STSampler,uF+float2(.0025,0),dqx/1.6,dqy/1.6).a, hy=ST.SampleGrad(STSampler,uF+float2(0,.0025),dqx/1.6,dqy/1.6).a;
 float2 gh=float2(hx-tF.a,hy-tF.a)*(.02/.004);
 sl+=(wd*gh.x+wq*gh.y)*cov*(1-fp/.02);                 // sl ist die Hoehensteigung, N = (-sl,1)
}
```

Schlusszeile des Knotens (Rauheit zur Schaumstelle auf 0,65):

```hlsl
return float4(N,lerp(min(pow(2.6e-6+rest,.25),RM),.65,Schaum));
```

### 7.4 Anschluss in Unreal-Python

Helfer `E`, `hl`, `mal` wie in `naturwelt-see-wasser-und-wellen.md`, 6.1; `hl` bekommt zusätzlich das Argument `mehr` für weitere Ausgänge.

```python
# in hl(): zusätzliche Ausgänge, auch float3
zu=[]
for q in mehr:
    name,typ_ = q if isinstance(q,tuple) else (q,OT.CMOT_FLOAT1)
    x_=unreal.CustomOutput(); x_.set_editor_property('output_name',name); x_.set_editor_property('output_type',typ_); zu.append(x_)
if zu: e.set_editor_property('additional_outputs',zu)

# Texturen: srgb False, TC_BC7, never_stream True; Schaum TA_WRAP, Seemaske TA_CLAMP
stx=E(unreal.MaterialExpressionTextureObjectParameter,-1300,1000); stx.set_editor_property('parameter_name','Schaumtextur')
stx.set_editor_property('texture',T_schaum); stx.set_editor_property('sampler_type',unreal.MaterialSamplerType.SAMPLERTYPE_LINEAR_COLOR)

wn=hl(WELLEN,[..., ('SM',smk),('ST',stx)],OT.CMOT_FLOAT4,-700,0,['Schaum',('SchaumFarbe',OT.CMOT_FLOAT3),'Fahne'])
ml.connect_material_property(wn,'Schaum',MP.MP_OPACITY)              # 0 = Wasser, 1 = deckender Schaum
ml.connect_material_property(wn,'SchaumFarbe',MP.MP_BASE_COLOR)
# Blasenfahne: helleres Wasser unter frischem Schaum, geht an ScatteringCoefficients
tr=hl('return S*(1+40*F);',[('S',streuung),('F',wn)],OT.CMOT_FLOAT3,-100,700)
ml.connect_material_expressions(wn,'Fahne',tr,'F')                   # hl() verbindet nur den ersten Ausgang, F danach umhängen
```

### 7.5 Stellschrauben

| Wert | Wirkung |
|---|---|
| `3.35` in `grenze` | höher = seltener Schaum |
| `exp(-al/2.6)` | Lebensdauer in s |
| Rauschgewichte in `zk` | Ausfransung der Flecken |
| `.55` in `cK` | Helligkeit |
| `40` in `tr` | Stärke der Blasenfahne |

Die Schwelle gilt für die Listen `L` und `O` und das Spektrum in `see10`. Wer sie ändert, zieht `verlauf` mit und eicht neu (Abschnitt 9).

### 7.6 Eingebaute Fassung: Unterschiede zum Entwurf

Im Projekt laufen `seegang`, `verlauf` und der Pixelteil unverändert. Nötig waren nur diese Anpassungen:

- **Ableitungen nur unter `#if PIXELSHADER && !RAYHITGROUPSHADER`,** sonst Ersatz aus der Pixelgröße `fp`. Der Entwurf rief `ddx/ddy` ohne Schutz auf; Raytracing-Treffer desselben Materials kennen sie nicht (vorsorglich geschützt, ein Fehler trat nicht auf). Oben schon übernommen.
- **Shading Model „Single Layer Water“ und alle Ausgänge erst ganz am Ende setzen,** sonst übersetzt Unreal nach jedem Knoten neu und meldet Fehler. Werden die Ausgänge vor dem Shading Model verbunden, erscheint je Verbindung einmal „Can only read scene depth below water …“ (`SceneDepthWithoutWater`, je rund 1,2 s). Diese Zwischenmeldungen sind harmlos; es zählt nur `get_statistics` nach dem letzten `recompile_material` (0 Befehle = nicht übersetzt). Vermutlich sparsamer [A]: erst die Eingänge des Wasser-Ausgabeknotens, dann das Shading Model, dann die Ausgänge.
- **Wellennetz und Pixel nutzen dieselbe Struktur:** Der Text von `struct Nz` wird per Python auch in den Knoten für World Position Offset und in die Gischt kopiert. So bleiben Kamm, Schaum und Spritzer im Takt.
- **Drift der Windfelder fest** (`p − wd·T·1,1`) statt `T·Wind`.
- Texturen mit `never_stream` und BC7, Seemaske geklemmt, Schaum gekachelt.

## 8. Gischt am Fels ohne Niagara

Idee: ein statisches Netz aus vielen kleinen Quadraten entlang der Uferlinie. Jedes Quadrat kennt nur seinen Ankerpunkt. Der Vertex-Shader fragt die Brech-Geschichte, wann zuletzt ein hoher Kamm ankam, und rechnet daraus Startzeit, Steighöhe und Flug. Alles bleibt deterministisch und passt zum sichtbaren Seegang.

- **Menge im Projekt:** 44 Quadrate je Uferpunkt, Punkte alle 0,8 m, 170 m Ufer: rund 9.700 Quadrate je Art. Zwei Materialinstanzen auf demselben Netz: Tropfen (`Nebel` = 0) und Sprühnebel (`Nebel` = 1).
- **Auslöser:** Hv über `1,15 + 0,5·Rauschen` und einen Schritt früher noch darunter. Kraft aus dem Überschuss, Höhe `HS·(0,35 + 1,9·r²)·Anströmung·Kraft`, Startgeschwindigkeit `√(2·g·h)`.
- **Anströmung:** Uferrichtung aus dem Gefälle der Seemaske, `saturate(1,2·cos + 0,05)`. Lee-Ufer bleiben trocken.
- **Sichtbarkeit:** Quadrat mindestens 0,06 % der Entfernung breit, sonst flimmert es; Streifenlänge aus der Geschwindigkeit; Lebensdauer höchstens 2,6 s, unter 4 m/s Wind aus.
- **Licht:** unbeleuchtet, durchscheinend, Farbe aus `SkyLightEnvMapSample` × 0,95. So passt die Helligkeit zu Tag und Wetter.
- **Anker im Netz:** Die vier Ecken liegen nur ± 0,5 cm um den ganzzahligen Ankerpunkt, `floor(LP − Ecke + 0,5)` holt ihn exakt zurück. z = laufende Nummer, sie speist den Hash.

```hlsl
// Eingaenge: LP = WorldPosition ohne Versatz, UV, K = Kamera, T, SM, Wind, WR, Nebel (0 Tropfen, 1 Nebel). Davor: struct Nz mit seegang und verlauf
#define SEE_U float2(-2048,-2048)
#define SEE_G float2(4096,4096)
#define SEE(q) SM.SampleLevel(Material.Clamp_WorldGroupSettings,((q)-SEE_U)/SEE_G,0).g
float2 eck=UV-.5; float3 an=floor(LP-float3(eck,0)+.5); float2 p0=an.xy*.01;
uint h=uint(int(an.x)+1048576)*1664525u+uint(int(an.y)+1048576)*1013904223u+uint(int(an.z))*22695477u; h^=h>>16u; h*=2246822519u; h^=h>>13u; h*=3266489917u; h^=h>>16u;
float r1=float(h&1023u)/1023.0, r2=float((h>>10u)&1023u)/1023.0, r3=float((h>>20u)&1023u)/1023.0;
float3 weg=float3(0,0,-1000000.0)-LP;                              // unsichtbar: weit unter die Welt
if(Wind<4) return weg;
float2 gr=float2(SEE(p0+float2(7,0))-SEE(p0-float2(7,0)),SEE(p0+float2(0,7))-SEE(p0-float2(0,7))); float2 nr=gr/max(length(gr),1e-5);      // zeigt auf den See
float2 wd=float2(cos(WR),sin(WR)); float an_=saturate(dot(wd,-nr)*1.2+.05);        // wie frontal die Wellen auflaufen
float2 pw=p0+nr*1.2; float4 Jv[5],Hv[5]; n.verlauf(pw,T,Wind,WR,Jv,Hv); float HS=n.seegang(Wind).x;
// letzter Moment, in dem ein hoher Kamm ankam (Stuetzstellen alle 0,3 s in die Vergangenheit)
float schw=1.15+.5*n.wert(p0/1.7), ank=-1, kraft=0;
[unroll] for(int i=0;i<6;i++){ float a=Hv[i/4][i%4], b=Hv[(i+1)/4][(i+1)%4]; if(ank<0 && a>=schw && b<schw){ ank=i*.3-.15+.3*(a-schw)/max(a-b,.01); kraft=saturate((a-schw)*.9+.35); } }
if(ank<0) return weg;
float age=ank-r1*.16; if(age<0) return weg;
float hoch=HS*(.35+1.9*r2*r2)*an_*kraft*(1-.45*Nebel); if(hoch<.05) return weg;
float vz=sqrt(19.62*hoch); float2 sei=float2(-nr.y,nr.x);
float luft=lerp(1.0,2.6,Nebel), fl=min(age,4)/luft;                // Nebel faellt langsamer
float2 xy=p0+nr*(.15+.5*r3*age)+sei*(r3-.5)*1.7*age+wd*Wind*(.05+.16*Nebel)*age*age; float zz=.1*HS+vz*fl-4.905*fl*fl;
if(zz<-.05 || age>2.6) return weg;
float3 pos=float3(xy,zz)*100, vel=float3(nr*.5*r3+sei*(r3-.5)*1.7+wd*Wind*.1*age,vz-9.81*fl);
float3 zu=pos-K; float dist=max(length(zu),1);
float br=lerp(.35+1.1*r1*r3,14+34*age*(.5+r2),Nebel), la=lerp(br+length(vel)*1.05,br,Nebel); br=max(br,dist*.0006);
float3 ax=lerp(normalize(vel+1e-4),float3(0,0,1),Nebel), se=normalize(cross(ax,zu)+float3(1e-4,0,0)); float3 hochv=lerp(ax,normalize(cross(zu,se)),Nebel);
return pos+se*eck.x*br+hochv*eck.y*la-LP;                          // an World Position Offset
```

```hlsl
// Deckkraft: Tropfen als Streifen, Nebel als weicher Ball (Eingang Deck = 1)
float2 e=UV*2-1; float r=dot(e,e); float t=(1-e.x*e.x)*(1-e.y*e.y);
return lerp(t*.55,exp(-r*3.2)*saturate(1-r)*.10,Nebel)*Deck;
```

Netz und Einstellungen in Unreal-Python (so im Projekt gebaut; `ufer` = Liste der Uferpunkte in m, X Ost, Y Süd):

```python
d=unreal.StaticMesh.create_static_mesh_description(); g=d.create_polygon_group(); d.set_polygon_group_material_slot_name(g,'Gischt')
for x,y in ufer:
    for j in range(44):
        ax,ay=round(x*100)+(j*37)%61-30, round(y*100)+(j*53)%61-30; e=[]
        for u,v in((0,0),(1,0),(1,1),(0,1)):
            p=d.create_vertex(); d.set_vertex_position(p,unreal.Vector(ax+u-.5,ay+v-.5,j))
            i=d.create_vertex_instance(p); d.set_vertex_instance_uv(i,unreal.Vector2D(u,v),0); e.append(i)
        d.create_triangle(g,[e[0],e[1],e[2]]); d.create_triangle(g,[e[0],e[2],e[3]])
sm.build_from_static_mesh_descriptions([d],False,False)
for k in('positive_bounds_extension','negative_bounds_extension'): sm.set_editor_property(k,unreal.Vector(600,600,900))   # sonst wird das Netz weggeschnitten
# Material: BLEND_TRANSLUCENT, MSM_UNLIT, two_sided, has_pixel_animation
# Komponente: keine Kollision, cast_shadow, visible_in_ray_tracing, affect_dynamic_indirect_lighting, affect_distance_field_lighting alle False
```

Grenzen [A]: Die Uferlinie ist eben gedacht (Wasserspiegel z = 0). Tropfen prallen nicht am Fels ab. Für Boot, Paddel und Schwimmer bleibt Niagara der richtige Weg.

## 9. Prüfen

1. **Draufsicht 30 × 30 m bei 14 m/s, vier Bilder im Abstand von 1 s:** Die Front muss laufen, das Netz liegen bleiben.
2. **Flächenanteil messen:** Mittel von `cov` über mindestens 200 × 200 m und 60 s, gegen Tabelle 3.1. Weicht er ab, nur `3.35` nachstellen.
3. **Ferne:** langsam wegfahren. Wird die Fläche an einer Entfernung plötzlich weiß oder leer, fehlt die Überblendung auf die Deckung.
4. **Ufer:** Lee-Ufer bei Wind ohne Saum, Luv-Ufer im Takt der Wellen. Eine durchgehende Linie heißt, dass die Ankunft nicht wirkt.
5. **Windwechsel:** Wind in 10 s von 6 auf 14 m/s ziehen, nichts darf springen.
6. **HLSL vorab übersetzen** (`dxc`), einmal mit und einmal ohne `RAYHITGROUPSHADER`.

## 10. Widersprüche und offene Punkte

- **Windstreifen:** `naturwelt-see-wasser-und-wellen.md` nennt Schaumstreifen ab 12 bis 17 m/s. Das stammt aus Meeresskalen; für kleine Seen fand sich kein Beleg. Hier deshalb Vorgabe „aus“.
- **`Opacity` = 0 als Pflicht** in `naturwelt-see-wasser-und-wellen.md` gilt für Wasser ohne Schaum. Mit Schaum ist `Opacity` die Deckung.
- **Wellenhöhe:** Die Schwellen hier gehören zu `seegang` (0,042·U, bei 18 m/s 0,76 m). Die Zielwerte der Wellendatei (0,031·U^1,11, bei 17 m/s 0,72 m) liegen dicht daneben, die Wellen dort sind bei Sturm etwas kürzer.
- **Beginn:** Hier setzt Schaum zwischen 5,5 und 8 m/s ein, die Beaufort-Beschreibungen für Seen nennen 8 bis 11 m/s. Bei 7 m/s sind es nur 0,15 % der Fläche.
- Nicht belegt: Breite, Weg und Musterzahlen in Abschnitt 3, Kosten, Blasenfahne-Faktor. Volltexte wurden bis auf zwei Quellen nicht gelesen.
- Kein Schaum an Gegenständen (Boot, Pfahl, Schwimmer), kein Aufsteilen und Umbrechen am Ufer.

## Quellen

Links stehen an den Werten. Weitere, nicht einzeln zitiert:

- Horizon Forbidden West, Wasser (nur Suchauszug, nicht verwendet): https://advances.realtimerendering.com/s2022/SIGGRAPH2022-Advances-Water-Malan.pdf
- Engine-Quelltext 5.9.0: `BasePassPixelShader.usf`, `SingleLayerWaterShading.ush`.
