# Naturwelt: Seegrund, Uferprofile, Tiefen und Unterwasserbewuchs

**Stand:** 25.12.2026 15:35 · **Gültig für:** nährstoffarme, braune Waldseen Skandinaviens (Fels, Moräne, Kiefer, Fichte), übertragbar auf andere kalte Seen auf Grundgestein. Technikteil für Unreal Engine 5.9.0 und numpy.
**Herkunft:** amtliche Befischungsberichte, Fachartikel (teils nur Auszüge), eigene Messung an Geodaten.

**Kennzeichen:** [B] belegt, Quelle gelesen · [S] nur Suchauszug · [A] abgeleitet, eigene Messung an Geodaten oder Schätzung.
`x` = Abstand vom Ufer in m, `d` = Tiefe in m.

## Kurzcheck

- **Ein Uferprofil für alle ist falsch.** Drei Uferarten mischen: Fels steil 38 %, Block/Moräne 42 %, Flachbucht 20 %. Uferart aus der Hangneigung des Landes ableiten.
- **Tiefe nach 5 m vom Ufer:** Fels 3,7 m, Block 1,5 m, Flachbucht 0,3 m. Nach 20 m: 7,7 / 3,9 / 0,9 m.
- **Kennwerte echter Vergleichsseen:** Mittel 8 bis 10 m, größte Tiefe 24 bis 40 m, Sicht 2 bis 3,5 m, Sprungschicht bei 7 m, im August 17 °C oben und 4 °C am Grund.
- **Tiefenanteile zur Kontrolle:** flacher als 1,5 m 10 %, als 3 m 18 %, als 6 m 36 %; tiefer als 12 m 20 %, als 20 m 3 %.
- **Untiefen:** 0,5 je ha bei 8 bis 80 m vom Ufer, 0,15 je ha weiter draußen, Kuppe im Median 1,4 m tief.
- **Steine je m² am Blockufer (0 bis 0,5 m):** 0,05 Großblöcke, 2,5 Blöcke, 30 Steine, 150 Kiesel; zusammen rund 80 % Deckung.
- **Schlammgrenze:** ebener Grund ab 3 bis 5 m ist dunkler Schlamm, in stillen Buchten ab 1 m. Hänge über 4 bis 5 % Gefälle bleiben steinig.
- **Bewuchs bis:** Schilf 1,2 m, Lobelie 1 m, Brachsenkraut 2 m, Seerosen 2,5 m, danach fast kahl.
- **Holz:** 100 versunkene Stämme je km Waldufer, in Buchten dreimal so viel; Laub auf 20 bis 50 % der flachen Buchtfläche.
- **Grundfarben dunkel halten** (linear): nasser Fels 0,135/0,125/0,10, Schlamm 0,045/0,033/0,020. Heller Sand nur selten, er macht braunes Wasser orange.
- **Nach dem Bau rechnen:** Mittel- und Höchsttiefe auf der Seemaske gegen amtliche Werte prüfen. Spätere Uferglättungen überschreiben das Profil leicht.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-see-wasser-und-wellen.md`, `naturwelt-unterwasser-schwimmen-boot-fische.md`, `gelaende-geodaten-und-photogrammetrie.md`.

## 1. Kennwerte echter Seen

### 1.1 Belegte Vergleichswerte: drei benachbarte braune Waldseen in Südwestschweden

| Wert | See A | See B | See C |
|---|---|---|---|
| Fläche | 786 ha [B] | 245 ha [B] | 722 ha [B] |
| Größte Tiefe | 31 m [B] | 27 m [B] | 24 m [B] |
| Mittlere Tiefe | 8,6 m [B] | 8,8 m [B] | „geschätzt knapp 10 m“ [S] |
| Volumen | 67 Mio. m³ [B] | nicht gefunden | nicht gefunden |
| Sichttiefe (August) | 3,3 m [B] | 2,2 m [B] | „mittel“ [S] |
| Sprungschicht | 7,5 m [B] | 7,0 m [B] | nicht gefunden |

Quelle für A und B: Länsstyrelsen Västra Götaland, Bericht 2009:62 (Nätprovfiske 2008); Volumen und See C aus Nachschlagewerken. Weitere Spaltentalseen der Gegend sind 26, 39 und rund 100 m tief [S].

- Die Quellen widersprechen sich bei der Fläche von See A: 786 ha gegen 593 und 601 ha. 786 ha passen zu Volumen und Mitteltiefe. Größte Tiefe 31 m gegen 30,5 m.
- Temperatur und Sauerstoff Ende August [B]: rund 17 °C bis 5 m Tiefe, 4,3 °C am Grund, 7,5 mg/l Sauerstoff am Grund.
- Wasserfarbe brauner Waldseen der Region [S]: 48 bis 55 mg Pt/l.
- pH dieser Seen um 7 nur wegen jahrzehntelanger Kalkung [B].

**Quellenregel:** Die schwedischen Berichte „Nätprovfiske“ der Länsstyrelsen sind die beste freie Quelle für kleine Seen: Tiefen, Sichttiefe, Temperaturprofil und Netzkarten mit Tiefenklassen. SMHI führt Tiefenkarten im [Vattenwebb](https://www.smhi.se/data/sjoar-och-vattendrag/vattenwebb/om-tjanster-i-vattenwebb/damm--och-sjoregister).

### 1.2 Geologie, die das Aussehen erklärt

- [B] In Südwestschweden lag die höchste Küstenlinie nach der Eiszeit bei 160 bis 170 m über heutigem Meer. Unterhalb haben Wellen die Hänge freigespült, grobe Steine und Blöcke blieben als „klapper“ liegen ([SGU K 119](https://resource.sgu.se/dokument/publikation/k/k119beskrivning/k119-beskrivning.pdf)).
- [B] Moränenrücken enthalten alles bis zu kubikmetergroßen Blöcken, der Untergrund ist Gneis oder Granit.
- [A] Seen unterhalb dieser Linie waren Meeresbuchten: blanker Fels und Blocklagen an Hängen und Kuppen, Ton unter Schlamm in den Mulden, sehr viele Steine.

## 2. Uferprofile

### 2.1 Belegt

- Feinschlamm bleibt ab etwa **4 bis 5 % Gefälle** nicht liegen, er rutscht ab (Håkanson und Jansson, zitiert in [dieser Übersicht](https://complete.bioone.org/journals/air-soil-and-water-research/volume-4/issue-1/ASWR.S6918/Assessment-of-the-Relationship-between-Coastal-Morphometry-Bottom-Dynamic-Conditions/10.1177/ASWR.S6918.full), Suchauszug).
- Für schwedische Seen erklären Fläche und Uferhang (50-m-Streifen) das Volumen gut, die Tiefe nur zu unter 40 % ([Sobek u. a. 2011](https://research.slu.se/en/publications/predicting-the-volume-and-depth-of-lakes-from-map-derived-paramet/), Suchauszug).
- Keine gemessenen Unterwasserprofile für Felsufer dieser Gegend gefunden.

### 2.2 Gemessen an Geodaten eines südschwedischen Sees mit vielen Inseln [A]

Hangneigung des **Landes** 9 bis 13 m hinter dem Ufer: unter 3° 27 %, 3 bis 8° 26 %, 8 bis 15° 30 %, 15 bis 25° 13 %, über 25° 4 %.
Inseln auf rund 1000 ha Wasser: **90 Inseln, 8,9 je km² Wasser**, davon 29 Schären unter 100 m² und 40 mit Gipfel unter 1 m.
Kuppen im Uferland (4 bis 120 m, über dem 30-m-Umfeld): 1,3 je ha ab 1 m, 0,8 je ha ab 2 m, 0,5 je ha ab 3 m.

### 2.3 Uferanteile und Tiefe (auf einer echten Seemaske kalibriert) [A]

| Uferart | Anteil | Profil am Ufer | 1 m | 2 m | 5 m | 10 m | 20 m | 50 m |
|---|---|---|---|---|---|---|---|---|
| Fels, steil | 38 % | 0,3 + 6·(1−e^(−x/6)) | 1,2 | 2,0 | 3,7 | 5,1 | 7,7 (6,7–10) | 10 (7,5–17) |
| Block/Moräne | 42 % | 0,15 + 4·(1−e^(−x/12)) | 0,5 | 0,8 | 1,5 | 2,4 | 3,9 (3,4–5) | 7,7 (5,5–14) |
| Flachbucht, Schilf | 20 % | 0,05 + 1,6·(1−e^(−x/25)) | 0,1 | 0,2 | 0,3 | 0,6 | 0,9 | 3,5 (2,2–7) |
| zum Vergleich: ein Profil für alle (zu flach am Ufer) | 100 % | 0,25 + 13·(1−e^(−x/75)) | 0,16* | 0,35* | 1,1 | 1,9 | 3,3 | 6,6 |

\* Eine nachgelagerte Uferglättung (Gefälle 0,16) überschrieb die ersten Meter. Klammern: 10 bis 90 % der Stellen, Becken eingerechnet.

**Gesamtformel:**

    d(x) = Ufer(x) + Becken · (1 − e^(−max(x − xb, 0)/45))
    xb      = 6 m (Fels), 15 m (Block), 40 m (Flach)
    Becken  = min(8,4 · e^(0,75·n), 25)      n = Rauschen mit Streuung 1, Wellenlänge rund 150 m

**Uferart wählen:** gg = Landneigung in Grad (8 bis 14 m hinter dem Ufer, über 16 m geglättet) + 4 · Rauschen (40 m). gg > 10 Fels, gg ≤ 2,5 Flach, sonst Block. So bleiben Steilufer dort, wo auch das Land steil ist.

**Ergebnis auf der Maske** (mit 330 Untiefen, Vorfaktor 8,0): Mittel 8,2 m, Median 7,9 m, max 30,9 m; flacher als 0,5 m 2,6 %, als 1,5 m 10 %, als 3 m 18 %, als 6 m 36 %; tiefer als 12 m 20 %, als 20 m 3 %. Ohne Untiefen: Mittel 8,6 m. Mit 8,4 liegt das Mittel nahe am amtlichen Wert.

### 2.4 Untiefen, Landzungen, Buchten [A]

- Dichte: **0,5 je ha** bei 8 bis 80 m vom Ufer, **0,15 je ha** weiter draußen, nur wo der Grund sonst tiefer als 2 m ist (ergibt 0,33 je ha).
- Kuppentiefe: 0,3 + 2,7·u^1,3 (u gleichverteilt 0 bis 1), Median rund 1,4 m.
- Flacher Kopf r0 = 1 bis 6 m, Flanke ms = 0,3 bis 0,8 m je m: d = min(d, Kuppe + ms · max(r − r0, 0)).
- Länglich 1 : 1 bis 1 : 2,5. An der Hauptrichtung der Seearme und Inseln ausrichten (±20°).
- Schären über Wasser stecken schon in amtlichen Höhendaten.
- Landzunge (über 65 % Wasser im 40-m-Umkreis des Uferpunkts): Rücken läuft 15 bis 50 m unter Wasser weiter, Kamm d = 0,2 + x/15, Flanken wie Fels, darauf viele Blöcke.
- Enge Bucht (unter 35 % Wasser): eher Flachprofil, Schlamm, Holz, Laub, Seerosen.

Flache Uferbänke nur im Schilfbereich lassen und höchstens 8 bis 10 m breit, sonst entsteht zum tieferen Grund außen eine Kante.

## 3. Untergrund nach Tiefe und Uferart

### 3.1 Belegt

- Seesaiblings-Laichplätze in der Mauricie (Québec, Kanadischer Schild): unter 2 m Tiefe über 90 % Steine und Blöcke von 40 bis 500 mm ohne Sand; gröberes Material nimmt mit der Tiefe ab, unter 3 bis 5 m meist Feinsand und Schluff (Suchauszug, Einzelartikel nicht gesichert zugeordnet). Das beschreibt ausgesuchte beste Steingründe, nicht das ganze Ufer.
- Versunkene Stämme an unverbauten Waldufern: 42 bis 638 je km (Nordamerika, [Suchauszug](https://link.springer.com/article/10.1007/s10750-015-2502-z)).
- Größte Wuchstiefe von Lobelie (Lobelia dortmanna) in polnischen Weichwasserseen: 0,1 bis 2,2 m, Median 0,8 m ([Studie](https://doaj.org/article/352f3de9ec924753b12b503614bd79bc), Suchauszug). Brachsenkraut (Isoëtes) steht tiefer ([BMC Plant Biology 2023](https://link.springer.com/article/10.1186/s12870-023-04518-y), Suchauszug).
- Untergetauchte Blütenpflanzen insgesamt: Wurzel(Zc) = 1,33·log10(Sichttiefe) + 1,40 ([Chambers und Kalff 1985](https://lakewatch.ifas.ufl.edu/media/lakewatchifasufledu/teaching/graduate-student-thesis/caffrey_a.pdf), Suchauszug). Bei 2,2 m Sicht also bis rund 3,4 m.

### 3.2 Steine je m² (Stücke, in Klammern Deckung von oben) [A]

Größen: Großblock 0,6 bis 1,5 m, Block 25 bis 60 cm, Stein 6 bis 25 cm, Kies 2 bis 6 cm.

| Uferart, Tiefe | Großblock | Block | Stein | Kies | Rest |
|---|---|---|---|---|---|
| Fels 0–0,5 m | 0,03 (2 %) | 0,6 (7 %) | 8 (9 %) | 20 (2 %) | blanker Fels |
| Fels 0,5–2 m | 0,1 (6 %) | 1,2 (14 %) | 10 (11 %) | 10 | Fels, Absätze |
| Fels 2–5 m | 0,1 (6 %) | 1,0 (11 %) | 6 (7 %) | 0 | Fels mit Schlammfilm |
| Fels über 5 m | 0,05 | 0,4 | 2 | 0 | Schuttfuß, dann Schlamm |
| Block 0–0,5 m | 0,05 (3 %) | 2,5 (28 %) | 30 (34 %) | 150 (14 %) | Sand |
| Block 0,5–2 m | 0,1 (6 %) | 3 (34 %) | 25 (28 %) | 60 (6 %) | Sand, brauner Belag |
| Block 2–5 m | 0,06 (4 %) | 1,2 (14 %) | 8 (9 %) | 0 | dy über Sand |
| Block über 5 m | 0,02 | 0,2 | 0,5 | 0 | gyttja |
| Flach 0–0,5 m | 0 | 0,1 | 4 (5 %) | 40 (4 %) | Sand, Torfschlamm |
| Flach 0,5–2 m | 0 | 0,05 | 1 | 5 | dy, Laub, Halme |
| Flach über 2 m | 0 | 0,02 | 0,1 | 0 | dy/gyttja |
| Untiefen, Landspitzen | 0,2 (13 %) | 3 (34 %) | 20 (23 %) | 0 | Fels |

Für die Leistung: Kies und kleine Steine als Bodentextur, Steine ab 12 cm als Instanzen bis 30 m Kameraabstand, Blöcke und Großblöcke überall. Am Wasserstrich zusätzlich eine dichte Blockreihe (Eisschub, Allgemeinwissen). Das 2-m-Höhenraster kann nichts unter 4 m Größe formen, das müssen Meshes sein.

**Holz und Laub:** 0,1 Stämme je Meter Waldufer (100 je km), in Buchten 0,3; Äste 0,2 bis 0,5 je m² in Buchten; Laub und Nadeln in Buchten bis 1,5 m auf 20 bis 50 % der Fläche.

**Schlammgrenze:** Ebener Grund ab 3 bis 5 m ist Schlamm (dy/gyttja), in stillen Buchten schon ab 1 m. Hänge über 5 % bleiben auch tief steinig oder felsig.

Bodenteppich unter Wasser aus eigener Bildauswertung: Risse der Uferplatten laufen unter Wasser weiter, runde Steine von 10 bis 40 cm liegen in Gruppen, zwischen Fels und Schilfring bleibt oft ein 1 bis 2 m breiter Streifen klaren Flachwassers ohne Halme.

### 3.3 Bewuchs nach Tiefe

| Tiefe | Grund | Bewuchs und Dinge [A] |
|---|---|---|
| 0 bis 0,5 m | Kies, Sand, Steine, Fels | Seggen, einzelne Halme, angespülte Stöcke |
| 0,1 bis 1,5 m | sandig-braun, Aufwuchs auf Steinen | Rosetten von Lobelie (bis 1 m) und Brachsenkraut (0,5 bis 2 m), Schilf bis 1,2 m, Teichmuscheln |
| 0,5 bis 2,5 m | brauner Schlick mit Pflanzenresten | Seerosen mit langen Stängeln, Laichkraut in Inseln, versunkene Stämme |
| 1,5 bis 3 m | Schlick | lockere Büschel von Glanzleuchteralgen (Nitella), Moose, Äste; brauner Algenfilm 0,3 bis 2 m |
| ab 3 m | glatter dunkler Schlick | fast nichts |

- [S] Glanzleuchteralgen (Nitella) wachsen eher in neutralem, Armleuchteralgen (Chara) in hartem, kalkreichem Wasser ([Charophytes of the Nordic countries](https://www.researchgate.net/publication/338633102_Charophytes_of_the_Nordic_countries_Oslo_2007)). In weiches Braunwasser gehören keine Chara-Rasen.
- [S] Die Wuchstiefe folgt vor allem der Sichttiefe ([europäische Studie](https://www.bohrium.com/paper-details/maximum-growing-depth-of-submerged-macrophytes-in-european-lakes/813269266336841728-6223)).
- [S] Teichmuscheln: größte Dichte bei etwa 0,5 m, in Südfinnland bis 40 je m² ([Hydrobiologia](https://link.springer.com/article/10.1007/s10750-020-04351-6), Zuordnung unsicher).
- Schwimmblattpflanzen und Stämme ungleichmäßig in Gruppen setzen, lose Teile einzeln auflegen, nichts schwebt.

### 3.4 Farben der Stoffe (lineare Grundfarbe R, G, B) [A]

| Stoff | linear | Eindruck |
|---|---|---|
| nasser Gneis/Granit mit braunem Belag | 0,135 / 0,125 / 0,10 | graubraun |
| Sand und Kies | 0,22 / 0,17 / 0,11 | nur in Buchten, nicht hell gelb |
| dy, gyttja | 0,045 / 0,033 / 0,020 | fast schwarzbraun |
| versunkenes Holz | 0,09 / 0,065 / 0,040 | dunkelbraun, flach auch silbergrau |
| Laub | 0,11 / 0,07 / 0,03 | rotbraun |

## 4. Umsetzung in Unreal

- Das 2-m-Höhenraster kann nichts unter 4 m Größe formen, Blöcke müssen eigene Netze sein.
- Seegrund-Material: unter Wasser ab etwa 0,5 bis 1,7 m (verrauscht) von Fels und Sand auf Schlick mit Aufwuchs blenden, `gewicht = smoothstep(45,170, tiefe_cm + rauschen) * (1 - fels)`.
- Brauchbare kostenlose Quixel-Inhalte (Fab, Stand 25.12.2026):

| Zweck | Titel | Kennung |
|---|---|---|
| Wasserpflanzen am Grund | Lake Weeds | `b01f7c60-b611-4601-b763-b019d034375d` |
| Stängel und Reste | Lake Plant Stems | `7a10990a-32dc-41b6-8e93-bd94b9896a20` |
| Aufwuchs | Riverbed Growth | `1c64729b-1fbe-45a4-b54a-40293b2ea1aa` |
| bemooster Grund | Mossy Riverbed (4 x 4 m) | `ecca0e0f-0ae5-4f4c-8db0-49537d799253` |
| Schlick | Soil Mud / Moist Chunky Mud | `594f71d6-43c3-4b09-ba18-325a92f323ff` / `80b01ee6-81a3-48c8-92eb-979f9aebcdb8` |
| Sand mit Kies | Beach Sand With Pebbles | `813aac7f-008b-4e02-9642-e10ae07a2c4a` |
| lose Steine | Small Stones Pack | `40e4d6ab-ea19-4f41-a981-cd1e7d8c67ec` |
| Treibgut | River Debris | `8fcf4f76-3c01-4c16-91d9-2f90cfd2b4cb` |
| bandförmige Blätter (Meeresart, nur optischer Ersatz) | Common Eelgrass (3D) | `ef41fa6e-99b1-445f-a527-1a5d3f4b2453` |
| Uferpflanze | Megaplants: Common Bulrush | `764be2a2-72e0-4fb8-8108-532a4a3dc046` |

Adresse je Eintrag: `https://www.fab.com/listings/<Kennung>`. „Lake Weeds“ bis „Riverbed Growth“ sind Flächen- und Ausschnitt-Texturen (0,25 bis 0,42 m), keine fertigen 3D-Pflanzen. Muscheln, Laichkraut, Armleuchteralgen: **kein Quixel-Treffer**.

Muschel als CC0-Scan: [Cristaria tenuis](https://sketchfab.com/3d-models/cc0-freshwater-mussel-cristaria-tenuis-34f9db0aaac5481f9251481e42ce8eac) (japanische Art, 468.000 Flächen, stark verringern).

### Baustein: Seegrund mit Uferarten, Becken und Untiefen (numpy/scipy)

Eingänge: `wasser` (Maske), `h` (Landhöhe in m), `tief` (Abstand vom Ufer im Wasser in m), `land` (Abstand vom Ufer an Land in m), `rau` (Kleinrauschen), `M` = Rasterweite in m, `WASSER` = Seespiegel. Kalibriert mit gleichwertigem Code, so wie gezeigt nicht gelaufen.

```python
rg = np.random.default_rng(11)
def rausch(sig):
    f = max(1, int(sig // 4)); n = nd.gaussian_filter(rg.standard_normal((NY // f + 3, NX // f + 3)).astype('float32'), sig / f)
    n = nd.zoom(n, f, order=1)[:NY, :NX]; return (n - n.mean()) / n.std()
x = np.maximum(tief - M / 2, 0)
band = (land >= 10) & (land <= 16)
g = np.where(band, np.degrees(np.arctan(np.clip(h - WASSER, 0, None) / np.maximum(land - 2, 1))), 0).astype('float32')
ij = nd.distance_transform_edt(~band, return_distances=False, return_indices=True)
gg = nd.gaussian_filter(g[ij[0], ij[1]], 8) + 4 * rausch(20)
fels, bucht = gg > 10, gg <= 2.5
ufern = np.where(fels, .3 + 6 * (1 - np.exp(-x / 6)), np.where(bucht, .05 + 1.6 * (1 - np.exp(-x / 25)), .15 + 4 * (1 - np.exp(-x / 12))))
xb = nd.gaussian_filter(np.where(fels, 6., np.where(bucht, 40., 15.)).astype('float32'), 6)
d = ufern + np.minimum(8.4 * np.exp(.75 * rausch(75)), 25) * (1 - np.exp(-np.maximum(x - xb, 0) / 45))
for j, i in zip(*np.nonzero(rg.random((NY, NX)) < np.where(wasser & (x >= 8), np.where(x < 80, .5, .15), 0) * M * M / 1e4)):
    if d[j, i] < 2: continue
    k, r0, ms, q, a = .3 + 2.7 * rg.random() ** 1.3, rg.uniform(1, 6), rg.uniform(.3, .8), rg.uniform(1, 2.5), np.radians(rg.uniform(-20, 20))
    F = np.s_[max(j - 30, 0):min(j + 31, NY), max(i - 30, 0):min(i + 31, NX)]; yy, xx = np.ogrid[F]
    u = (yy - j) * np.cos(a) + (xx - i) * np.sin(a); v = -(yy - j) * np.sin(a) + (xx - i) * np.cos(a)
    d[F] = np.minimum(d[F], k + ms * np.maximum(np.hypot(u / q, v) * M - r0, 0))
grund = WASSER - d + rau * np.clip(x / 8, 0, 1) * .35
# Uferglättung: Gefälle je Uferart statt .16
unter = np.where(fels, .9, np.where(bucht, .07, .3))
# prof = WASSER + steil * np.where(sd > 0, sd * (.13 + .22 * fw), sd * (unter + .12 * fw))
```

## 5. Widersprüche und offene Punkte

- **Profil:** Der erste Entwurf `0,25 + 13·(1 − e^(−x/75))` ergab nur 1,1 m Tiefe nach 5 m und 6,6 m Mittel. Gemessene Seen sind am Fels viel steiler. Es gilt die Dreiteilung aus 2.3.
- **Lobelie:** Ein Bericht setzt sie bis 1,5 m an, die Studie nennt einen Median von 0,8 m und höchstens 2,2 m. Für Braunwasser bei etwa 1 m aufhören.
- Die Håkanson-Formel für die Schlammgrenze (45,7·√A/(21,4+√A), A in km²) stammt aus dem Gedächtnis und ist nicht belegt.
- Gemessene Unterwasserprofile für Felsufer und Tiefenangaben für Bewuchs in schwedischen Braunwasserseen wurden nicht gefunden.
- Einen flachen Seespiegel ohne Grund liefern alle amtlichen Höhenmodelle, das ist kein Datenfehler.

## Quellen

Links stehen an den Werten. Zusätzlich: Sobek u. a. 2011 (Volumen aus Kartenwerten), Chambers und Kalff 1985 (Wuchstiefe und Sicht), Studie zu Lobelia dortmanna in polnischen Weichwasserseen, BMC Plant Biology 2023 (Isoëtes), Hydrobiologia (Totholz an Seeufern).
