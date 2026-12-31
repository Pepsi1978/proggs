# Mountainbike-Naturtrails in einer nordischen Waldlandschaft bauen
**Stand:** 28.12.2026 · **Gültig für:** Unreal Engine 5.9.0, Landschaft im 2-m-Raster; die Maße gelten unabhängig von der Engine. · **Kennzeichen:** [M] gemessen oder gerechnet, [E] eigene Erfahrung, Quellenarten wie in den Tabellen. Stand vom 28.12. im Spiel nicht bestätigt; Punkte 8 bis 13 vom 31.12.2026 mit eigenem Vermerk.
Kurzfassung: `naturwelt-mountainbike-naturtrails-kurzcheck.md`

## 1. Vorgehen, das funktioniert hat
1. **Kandidaten aus dem Höhenmodell suchen, nicht von Hand zeichnen.** Von jeder Straßenkuppe eine Kostensuche bergab zu allen tieferen Straßenpunkten: Wunschgefälle kostet nichts, bergauf und zu steil kosten viel. Das liefert in zwei Minuten alle sinnvollen Abfahrten einer 9 x 13 km großen Karte. [M]
2. **Linie glätten, dann zwischen den Stämmen hindurchführen.** Querversatz je 2 m per dynamischer Programmierung, Strafe für Stammnähe und Knick. Dadurch stehen auf 1 km nur wenige Bäume im Weg. Zu viel Schlängeln (Halbmesser 4 bis 5 m) bremst jeden Fahrer auf 12 km/h, mit weicherer Linie sind es rund 20 km/h. [M]
3. **Längsprofil begrenzen, nicht ersetzen:** nur dort abtragen oder auffüllen, wo das Gefälle die Grenze der Schwierigkeit überschreitet. Kehren unter 10 m Halbmesser bekommen eine niedrigere Grenze.
4. **Auf dem 2-m-Raster** gelingen Hügel ab rund 5,5 m Länge und leichte Anlieger. Eine 10 cm tiefe Rinne von 80 cm Breite gelingt nicht: Die gehört in den Bodenstoff.
5. **Schotterzufahrten** mit einer Suche rechnen, deren Zustand die Fahrtrichtung enthält. Sonst entstehen Spitzkehren, die kein Auto fährt.
6. **Prüfstand:** echter Fahrkern, echte Höhen, echte Stämme. Der gedachte Fahrer braucht Vorausschau (rund 1,5 m plus 0,7 s), Bremsen gegen den Hangabtrieb und ein Kurventempo unter der Griffgrenze des Kerns. Die festgetretene Spur muss im Prüfstand nachgebildet sein, sonst rollt das Rad auf Moos.
7. **Gefällte Bäume auch aus den Spieldaten nehmen**, sonst prallt das Rad gegen unsichtbare Stämme.
8. **Rau heißt Form, nicht Textur (31.12.2026).** Glatte Trails mit guter Bodentextur wurden als leblos beanstandet. Netz und Fahrfläche gemeinsam umformen, aus derselben Rechnung (Abweichung unter 0,001 mm), dann sieht und spürt man dasselbe. Zwei Fassungen waren nötig: Fassung 1 mit kantigen, gleichmäßig verteilten Löchern wirkte noch zu zahm. Fassung 2: runde, verzogene Schlaglöcher von 31 bis 89 cm Breite und 3 bis 9 cm Tiefe, einzeln und in Gruppen, dazu Rinnen im Gefälle, schräge Auswaschungen, Steinnasen, Absätze, Bremswellen vor engen Kurven. Streuung in der Spur 2,8 bis 3,6 cm. [M, im Spiel gesehen]
9. **Grenzen des Netzes beachten:** Bei 12 cm Punktabstand sehen Löcher unter rund 35 cm eckig aus. Sprünge, Landungen, Anlieger nur zu einem Viertel aufrauen, an Stegen, Pflanzen und Anfang und Ende auslaufen lassen. Prüfen: Tempo und Sprungweiten vorher und nachher, Stürze über viele Läufe mit verschiedenem Tempo zählen (einzelne Stürze sind Zufall). Der Federweg stieg bei 25 km/h von 7,5 auf 21 mm Streuung, ohne mehr Stürze. [M]
10. **Wurzeln vom wirklichen Baum aus führen:** Stränge von 3 bis 9 cm Dicke, 2 bis 6 cm frei, meist quer zum Weg, nur wo ein Stamm unter 6 m steht; einzelne große Kiefernwurzeln vom Stamm über den Weg. Höhe zur Fahrfläche addieren. [M, im Spiel gesehen]
11. **Sprünge brauchen eine Landung.** Rampe mit abfallender, tiefer liegender Landung bauen und mit dem Fahrkern vorrechnen: 26 Absprünge flogen 1,3 bis 3,7 m (Prüfstand) und setzten im Spiel sauber auf. [M]
12. **Steine und Spuren zur Laufzeit auf die gebaute Trailfläche setzen,** nicht auf die Landschaft darunter, sonst stecken oder schweben sie. Der erste Wurf war zu klein und lag zu weit außen: 2 bis 6 cm am Spurrand.
13. **Rollwiderstand prüfen, bevor an Antrieb oder Gefälle gedreht wird:** `bugs/gaming/unreal-engine.md`, 91.

## 2. Maße mit Quellen
## TEIL A: Spur, Boden, Stege, Markierung
Art: **G** gemessen/amtlich · **R** Richtlinie · **B** Beschreibung · **A** eigene Ableitung · (Az) = nur Suchauszug gelesen. Quellen [n] unten.

### Spur, Lichtraum, Erosion
| Größe | Wert | Art/Quelle |
|---|---|---|
| Stigbreite (Hauptlauffläche), 4 norw. Stige | 75,8 ± 54,2 cm (17–650) | G [1] |
| Trittzone inkl. Randstreifen | 143,2 ± 87,2 cm (34–808) | G [1] |
| Randstreifen je Seite | ca. 34 cm | A [1] |
| Stigtiefe (Mulde) | 9,1 ± 6,8 cm (0–65); steil tiefer | G [1] |
| Änderung in einer Saison (1500–3300 Passagen) | Tiefe +0,84 cm, Breite +8,9 cm; Verbreiterung v. a. in Nässe, mehr mit Radlern | G [1] |
| Mindest-Spurbreite grün/blau/rot/schwarz/extrem | 90/60/30/15/<15 cm | R [2] |
| dito Schweden-Skilt (grün/blau/rot/schwarz) | ca. 60+/40–60/30–50/ab 15 cm | R [3] |
| Lichtraum (Wanderweg) | ≥1 m breit, ≥2 m hoch | R [5] |

### Steigung und Absätze
| Klasse | Ø Steigung auf/ab [2] | Hindernis max./Ø Steigung [4] | Hindernis auf/ab [3] |
|---|---|---|---|
| grün | 3 %/5 % | 5 cm / 5 % | keine |
| blau | 5/7 % | 20 cm / 10 % | 10/20 cm |
| rot | 7/9 % | 40 cm / 15 % | 20/30 cm |
| schwarz | >7/>9 % | 40 cm / 20 % | 50 cm |
Alle R. Nachhaltig: Ø ≤10 %, max. 15 % (Fels darf steiler); Stiggefälle ≤ halbe Hangneigung [2].

### Boden, Wurzeln, Stein
| Größe | Wert | Art/Quelle |
|---|---|---|
| Humus-/Streuauflage Südschweden (ungestörter Wald) | 9,4 cm (1961 ff.) → 10,8 cm nach 40 J.; Mitte 6,9→8,5; Nord 6,45→7,87 | G [9] |
| Fichte: horizontale Wurzeln (S-Finnland) | über die Hälfte ≤5 cm tief | G [11] (Abstract) |
| Kiefer: dito | Mehrheit ≤10 cm tief | G [11] |
| Maximale Wurzeltiefe Fichte/Kiefer | 1,62 / 2,91 m; je 80 % der Grobwurzelmasse in oberen 30 cm | G [10] |
| Folge | Fichtenstig: mehr freiliegende, flache Wurzelteppiche als Kiefer | A |
| Korngrößen (SGU-Skala) | Sten 60–200 mm, Block >200 mm, Grovblock >600 mm (Geotechnik-Skala) | G [12] |
| Fels/Block im NINA-Protokoll | Substrat >25 cm; Stein/Grobkies 2–25 cm | G [1] |
| Bohuslän (Herrestadsfjället) | Nadelwald, einzelne Felskuppen, nasse Heiden | B (Az) Länsstyrelsen [22] |

### Spång (Moorsteg)
| Größe | Schweden Västkuststiftelsen (Bohuslän u. a.) [6][7] | Norwegen Miljødirektoratet [8] |
|---|---|---|
| Deck | Längsbohlen 50×125 mm, Fuge 15 mm | 2 Bohlen nebeneinander, z. B. 48×223 mm; Fuge ≤2 cm bei Radverkehr |
| Breite | Joch 630 mm → bis 4 Bohlen = 54,5 cm (A, Anzahl nicht im Text) | ≥40 cm; 2×223 = ca. 46 cm (A) |
| Unterbau | Pfosten Ø80 mm, 1,75 m, ≥60–70 cm im Boden; Joch 45×95 oder 45×120 mm; Abstand ≤160 cm | Schwellen alle 1,5–2,5 m, 60–120 cm lang (auch Stein) |
| Belag | Drahtgitter 25×25 mm, Draht 2,0 mm (2024) bzw. 20×20/1,4 (2022); Querdrähte oben; Krampen alle 20 cm, Ränder + Mitte | – |
| Höhe/Geländer | >50 cm: Geländer 90 cm, Stöße geschlossen; >1 m ggf. beidseitig; Antrittspfosten 85 cm, 15 cm neben dem Steg | so flach wie möglich |
| Länge | – | gerade Stücke ≤10–15 m |
Alle R. Reales Beispiel: Stormossen (Uppland) 300 m, 2 Planken breit, B (Az) [13].

### Nasse Stellen
Zuerst Umlegen, sonst spång (R [5]). Radler sollen Matsch meiden und um empfindlichen Boden herumfahren (R [14]). Nässe verbreitert die Trittzone (G [1]); A: in Senken 2–3 Parallelspuren, gesamt 1,5–3 m (Extrem 8 m).

### Reale Strecken (B; Komoot = Nutzerrouten, nicht reiner Stig)
| Ort | Strecke: km / Hm / Grad [Markierungsfarbe] |
|---|---|
| Kinnekulle [15] | Kinnekulleleden 46/567/mittel [orange]; Salen 5/73/leicht [grün]; Skagen 9,1/196/mittel [blau]; Sprängestan 2,5/52/schwer [rot]; Intervall 0,9/20 [gelb] |
| Isaberg/Småland [4] | XCO 2,7/130; XCO Junior 2,5/100; Blue Berry 14,1; Pink Lady 9,6; 310 Altitude 4,1; Enduro 0,29–0,62 km |
| Änggårdsbergen [16] | grün 3,1; rot 11,3; schwarz 8,7 km (Hm fehlen); Trindemossen 11,3/250/leicht |
| Billingen [23] (Az) | 28 km Netz; Schleifen 0,5–10 km |
| Halden [17] | 28,7/330; 29,8/280/mittel; 30,3/360/schwer; 42,5/630; 72/940 |
| Kongsberg [18] | 20/490/schwer; 22,2/490/schwer; 29,3/500; 38,5/720 |
| Østmarka [24] (Az) | Stipatruljen 19,1/370/schwer |
| Vergleich Trysil Gullia [25] | 30 km Netz, Flowtrails, Holzbrücken |
A: Höhenmeter je km: Kinnekulle 12–21, Halden 9–13, Kongsberg 15–25, XCO-Kurs ca. 48.

### Markierung und Recht
| Was | Wert | Art/Quelle |
|---|---|---|
| Wanderleden-Farbe (nationaler Rahmen) | Orange NCS S 0580-Y50R; Höhe 150–180 cm; ≤250 m Abstand, im Wald nächste sichtbar | R [5] |
| MTB-Markierung | einfarbige Symbole grün/blau/rot/schwarz; Schild ca. 10×10 cm; Pfosten 120–150 cm, ≥35 mm dick; 25 m vorher sichtbar; Richtungspfeil schwarz | R [3] |
| Markierungspfosten VKS | ≥75×75 mm oder rund; über Boden 60–65 cm (Weide), sonst 100–110 cm; Plakette 50×50 mm, 15–20 mm unter Oberkante (2022: 60 cm Überstand) | R [6][7] |
| Baum | Farbkreis ≥8 cm; Plastikband ≥180 cm hoch | R [6][7] |
| Pfeilplaketten / Schildoberkante | 60×60 mm / ≤180 cm | R [6] |
| Farben Plaketten | Blau PMS 2728C, Rot 1795C, Gelb 7404C, Grün 341C, Orange 151C | R [6] |
| Allemansrätten | Rad auf Stigen erlaubt, Rücksicht, nasse Wege meiden; E-Bike nicht umfasst; Reservate können verbieten | G [14] |
| Norwegen | Rad auf Weg/Stig in utmark erlaubt, im Hochgebirge frei | G [19] |

- Spielstig nach Messwerten: Lauffläche 0,4–1,0 m, Randsaum ~0,35 m, Mulde 3–16 cm, lokal bis 65 cm; Richtlinienbreiten nur als Untergrenze (A).
- Nässe macht Stige vor allem breiter (Tiefenänderung insgesamt klein, bei Nässe etwas größer, G [1]): Breite an Bodenfeuchte koppeln.
- Schwierigkeit als Parametersatz (Breite, Hindernishöhe, Steigung) aus den Tabellen.
- Fichte: flache Wurzeln häufig; Kiefer: etwas tiefer, eher auf Fels/Sand (A).
- Werkzeug: WebFetch liefert PDFs oft nur binär; gespeicherte Datei mit `pdftotext -enc UTF-8 -layout` lesen.

### OFFEN
- Freiliegende Wurzeln (Dicke, Höhe, Abstand): **kein Messwert gefunden**. Spielvorschlag ohne Beleg: Ø 2–10 cm, 2–10 cm hoch, 0,3–1,5 m Abstand.
- Steinfeld-Länge und typische Blockgröße auf Stigen; Flächenanteil berghäll Bohuslän/Østfold; reine Nadelstreudicke auf der Spur: keine Daten.
- Typische spång-Höhe/-Länge: nur Regeln, keine Statistik.
- Merkehåndboka-MTB-Veileder und blåmerke-Maße nicht selbst gelesen (nur Wiedergabe in [1]); eigenes NOTS-Handbuch, Friluftsfrämjandet, Skogsstyrelsen: nichts Maßliches gefunden.
- Hisingen, Kragerø, Drammen, Dalsland: keine belastbaren Schleifendaten. Trailforks sperrt Abruf (403).

### Quellen
[1] NINA Rapport 1880 (Evju u. a. 2020) https://www.miljodirektoratet.no/globalassets/publikasjoner/m1796/m1796.pdf
[2] Guide MTB-leder 2025 https://cykelframjandet.se/wp-content/uploads/2025/05/guide-for-utveckling-av-mountainbikeleder-och-anlaggningar-2025.pdf
[3] Hållbara leder för terrängcykling https://visitumea.se/sites/cb_umea/files/2021-02/Hallbara%20leder%20f%C3%B6r%20terrangcykling.pdf
[4] https://www.isaberg.com/media/d2lmm1bz/alla-leder-a4-2025-ok.pdf
[5] https://www.naturvardsverket.se/amnesomraden/friluftsliv/leder/nationellt-ramverk-for-vandringsleder/fysisk-led/
[6] https://www.naturvardsverket.se/4a8309/globalassets/amnen/friluftsliv/vandringsleder/verktygsladan/fysisk-led/standard-for-skyltstall-spanger-markeringsstolpar-och-riktningsvisare_2024_v3.pdf
[7] https://corporate.visitskane.com/sites/tourisminskane/files/files/2023-05/V%C3%A4stkuststiftelsen%20Standard%20fo%CC%88r%20skyltsta%CC%88ll%2C%20spa%CC%88nger%2C%20markeringsstolpar%20och%20riktningsvisare_2022.pdf
[8] https://www.miljodirektoratet.no/ansvarsomrader/friluftsliv/naturvennlig-ferdsel/stiskulen/gangbaner/
[9] Berg u. a. 2007 https://silvafennica.fi/pdf/288
[10] Kalliokoski 2011 https://dissertationesforestales.fi/pdf/1907
[11] Kalela 1949 https://silvafennica.fi/article/7398
[12] https://resource.sgu.se/dokument/publikation/ovriginfo/ovriginfo82broschyr/sgusjordartskartor-broschyr.pdf
[13] https://www.naturkartan.se/en/uppsala-lan/spang-stormossen
[14] https://www.naturvardsverket.se/amnesomraden/allemansratten/aktiviteter/cykling/
[15] https://www.vastsverige.com/lackokinnekulle/leder/mtb-leder-pa-kinnekulle/
[16] https://www.komoot.com/guide/161461/mtb-trails-around-aenggardsbergen
[17] https://www.komoot.com/guide/668393/mtb-trails-around-halden
[18] https://www.komoot.com/guide/3661880/mtb-trails-around-kongsberg
[19] https://www.miljodirektoratet.no/ansvarsomrader/friluftsliv/friluftsliv-og-allemannsretten/sykle/
[22] https://www.lansstyrelsen.se/vastra-gotaland/besoksmal/naturreservat/Herrestadsfjallet.html
[23] https://vastsverige.vgregion.se/en/billingen/cycling-on-billingen/mtb-trails/
[24] https://blog.komoot.nl/guide/669328/mtb-trails-around-oslo
[25] https://www.trysil.com/en/trail-biking/Gullia/

---
## TEIL B: Fahrtechnik, Gefälle, Bau, Zufahrten
Art: **N** Norm/Richtlinie · **M** gemessen · **B** Beschreibung · **E** eigene Ableitung. `*` = nur Suchauszug, sonst Quelle gelesen.

### 1 Einstufung
**Singletrail-Skala [STS] (B, wörtlich nah).** Keine cm-Stufenhöhen, keine Kehrenradien.

| S | Boden / Hindernisse | Gefälle | Kurven |
|---|---|---|---|
|0|flüssige Wald-/Wiesenwege, griffiger Naturboden oder fester Schotter; keine Stufen, Felsen, Wurzeln|leicht bis mäßig|weitläufig|
|1|flache Wurzeln, kleine Steine, sehr häufig Wasserrinnen/Erosion, teils lose; überrollbar, im Stehen|max. 40 % / 22°|eng, keine Spitzkehren|
|2|größere Wurzeln/Steine, Boden häufig unverfestigt, Stufen, flache Treppen|passagenweise bis 70 % / 35°|eng, leichte Spitzkehren|
|3|verblockt, große Felsen/Wurzeln, hohe Absätze, rutschig, Geröll, Schrägfahrten|>70 % keine Seltenheit|enge Spitzkehren|

**IMBA [IMBA] (N, Tabelle 2004)**

|Grad|Breite min.|Gefälle Ø / max.|unvermeidbare Hindernisse|
|---|---|---|---|
|weiß|183 cm|<5 / 10 %|keine|
|grün|91 cm|≤5 / 15 %|≤5 cm|
|blau|61 cm|≤10 / ≥15 %|≤20 cm|
|schwarz|30 cm|≤15 / ≥15 %|≤38 cm|
|doppelschwarz|15 cm|≤20 / ≥15 %|≤38 cm|

**Nordisch (N)**

|Farbe|Schweden, Projekt Skåne [SKA]: Breite; Gefälle Ø bergab / bergauf|Norwegen [DNT]¹: max. Steigung; Höhenmeter|
|---|---|---|
|grün|60–90 cm; 5 / 3 %|10 %; <100 m|
|blau|40–60 cm; 7 / 5 %|20 %; <300 m|
|rot|≥30 cm; 9 / 7 %; Hindernisse nicht rollbar|30 %; <500 m|
|schwarz|≥15 cm; 12 / 9 %|ohne Grenze|

¹ gelesen; Farbnamen nur grafisch, Zuordnung = Reihenfolge. Eine nationale schwedische MTB-Norm fand ich nicht.

### 2 Bau
**Neuseeland je Grad [NZ] (N, Winkel in Grad)**; G2 leicht … G5 Experte

| |G2|G3|G4|G5|
|---|---|---|---|---|
|Gefälle bergab, Anteil|0–5°, >80 %|0–7°, >70 %|0–10°, >60 %|0–15°, >50 %|
|steiler bis 100 / 10 / 5 m (G4, G5: bis 50 / 15 / 5 m)|7 / 10 / 12°|9 / 12 / 15°|15 / 20 / 25°|20 / 25 / 35°|
|Breite min. (Einbahn)|1,0 m|0,8 m|0,6 m|0,4 m|
|Kehre, Außenradius min.|3 m|2,5 m|2 m|1,5 m|
|Anlieger max. Neigung|20°|30°|40°|50°|
|Hindernis max.|5 cm|10 cm|20 cm|50 cm|
|Drop bergab max.|10 cm|30 cm|40 cm|100 cm|
|Querneigung gebaut / natürlich|3° / –|3° / 9°|4° / 12°|5° / 15°|

- Anliegerhöhe typisch 0,4–1,0 m; in Anliegern Querneigung nach innen [NZ].
- **Halbregel:** Weggefälle ≤ ½ Hangneigung quer [NZ]; Beispiel 16 % Hang → ≤8 % [USFS*].
- **Wellen (grade reversals):** alle 6–15 m, Gegensteigung 3–5 m lang; Außenneigung ca. 5 % [USFS*]. Tiefe Senke→Kuppe 10–40 cm [NZ].
- Wellenabstand Ton-Sand [NZ]: 1°: 27 m · 3,5°: 11 m · 6°: 4 m; Kiesiger Ton: 40 / 21 / 10 m; organisch: 20 / 7 / 2 m.
- **Sicht:** ≥10 m, bei >20 km/h 20 m (Begegnungsverkehr) [NZ22]; Haltesicht ≥15 m [NZCT].
- **Auslauf/Reset** um Steilstufen und Sprünge: ≥5 m davor, ≥10 m danach, flach [NZ].
- **Freiraum:** 0,15–0,3 m neben der Spur, 2,0–2,4 m hoch; in Kurven bis +0,8 m wegen Schräglage [NZ].

**Anlieger/Kehren-Physik (E)**, g = 9,81:

|Radius|Neigung ohne Reifen-Seitenkraft, 15 / 20 / 30 km/h|vmax flach / 30°-Anlieger (µ = 0,6 angenommen)|
|---|---|---|
|2,5 m|35 / 52 / 71°|14 / 24 km/h|
|4 m|24 / 38 / 61°|18 / 30|
|6 m|16 / 28 / 50°|21 / 37|
|10 m|10 / 17 / 35°|28 / 48|

### 3 Sprünge, Kuppen, Absätze (mittlere Fahrer ≈ G3/G4) [NZ] N

| |G3|G4|
|---|---|---|
|Tabletop Lippe–Lippe|1–4,5 m (80 % nur 1–3 m)|1–7 m|
|Rampenwinkel|10–25°|10–30°|
|Absprunghöhe max.|1,5 m|2 m|
|Drop/Wurzelabsatz (rollbar)|≤30 cm|≤40 cm|
|Anfahrtstempo der Beispiel-Tables|25–30 km/h|30–35 km/h|

- **Ungefährliche Roller:** Höhe G2 <30 cm, G3 <50 cm; Abstand = 10 × Höhe (z. B. 40 cm / 4 m). Doppelwelle rollbar, wenn Senke <20 cm. Zwischen Drops >3 m. Keine Gap-Jumps bis G4.
- Weite L = v²·sin(2α)/g (entspricht der NZ-Tabelle; 30 km/h, 20° → 4,6 m).
- (E) Aufprallhöhe = v²·sin²(Flugwinkel − Hangwinkel)/2g. Landung bei gleicher Höhe ≈ Absprungwinkel bis 5° flacher.
- (E) Starrkörper ohne Abheben über Sinuskuppe: Wellenlänge ≥ 1,42·v·√H (v m/s, H m); 25 km/h, 30 cm → 5,4 m. Spielfahrrad braucht also Federung/Entlasten, sonst hebt es bei 10×H ab.
- Anlauf: kein Maß gefunden; (E) 10–20 m gerade, Landung sichtbar.

### 4 Tempo bergab

|Wert|km/h Ø (Spitze)|Art / Quelle|
|---|---|---|
|Elite-Downhill, Naturstrecke 1,36 km, 29 % Gefälle|24,9 (52,7)|M [HUR]|
|Elite, gebaute Strecke, 23 %|29,6 (49,1)|M [HUR]|
|Enduro, technischer Abschnitt|16,8 (28,5)|M [NAP*]|
|flache Freizeit-Trails, bergab, n=339|24|M [BOU]|
|E-Bike ebenda, n=2 (nicht belastbar)|22|M [BOU]|
|E-MTB ganze Runde|+6,6 ggü. MTB|M [BYU]|

- E-MTB: Vorsprung vor allem bergauf, technisch/enge Kurven ähnlich [KIT, ohne Zahlen].
- (E) mittlere Fahrer Ø: S0 18–30, S1 15–25, S2 10–18, S3 5–12 km/h.

### 5 Linie und Haltung
- Hart bremsen **vor** der Kurve; Bremsen in der Kurve stellt das Rad auf. Stehend bremsen: Kurbeln waagerecht, Fersen tief. Flache Kurve: Außenpedal unten [BR] B.
- Außen–innen–außen [BR2] B; im Anlieger: weit anfahren, Pedale waagerecht, Brust tief, nicht schleifbremsen [BR3] B.
- Wurzeln: glatteste Linie, Vorderrad über die ersten heben, Gewicht hinten, nicht bremsen; schräger Hang: höhere, weniger befahrene Linie ist griffiger [MBR] B. Möglichst rechtwinklig queren [MBUK*].
- Grundhaltung: stehend, Pedale waagerecht, Knie/Ellbogen leicht gebeugt, Blick voraus; steil/ruppig tiefer, Fersen tief, Ellbogen raus [CAN*].
- **Bremswellen** entstehen in der Anfahrt enger Kurven nach schnellen Stücken [NZ] B.
- **Ausweichspuren:** ist die Spur ausgefahren oder rutschig, fährt man daneben; an steilen Stücken entstanden mehrere parallele Rinnen [NZ] B.
- (E, Schätzung ohne Quelle) Bremszone 5–10 m vor dem Scheitel (30→18 km/h bei 3 m/s² = 7 m); Wellen 0,5–1 m lang, 3–10 cm tief; Kurvenspur 1,5–2 × Geradenbreite mit blanker Innenlinie und losem Material außen.

### 6 Zufahrt und Parken
**Schweden skogsbilväg [SKS] (N, 2011, 24-m-Fahrzeug)**

| |Klasse 3|Klasse 4|
|---|---|---|
|Fahrbahn gerade min.|4,0 m|4,0 m|
|Kurvenradius min.|50 m|25 m|
|Längsneigung|empf. ≤7 %, max. 12 %|wie 3|
|Quergefälle|5 % (Kurve R<200 m einseitig)|–|
|Kuppe / Wanne min.|300 / 150 m|Profilradius 50 m|
|hindernisfrei neben Fahrbahn|2,0 m|1,0 m|

- Ausweiche alle ca. 500 m (schlechte Sicht 200 m). Pkw-Ausweiche 10+10+10 m, +2 m; Lkw 20+25+20 m, +2,5 m.
- Wendeschleife Radius 13 m, Hals 5 m; Wendetasche 5 m breit, 2×10 m tief; max. 3 % Neigung.

**Norwegen [LDIR] (N, gültig ab 01.01.2026)**

| |Klasse 3 (ganzjährig)|Klasse 4 (schneefrei)|
|---|---|---|
|Breite (Fahrbahn)|4,0 (3,5) m|4,0 (3,5) m|
|Radius min.|10 m|10 m|
|max. Steigung leer / mit Last|12 / 10 %|18 / 12 %|

- Ausweichen ≤500 m; Wendeschleife Außenradius ≥13 m (ausnahmsweise 11), Neigung ≤5 %; Pkw-Ausweiche 3+5+3 m, +2 m.
- Parkbucht Pkw 2,5 × 5,0 m [VIB*] B. (E) Fahrgasse dahinter 6 m.

1. Flüssiger Naturtrail: Gefälle 6–12 % (≤7°), kurze Rampen bis 15°, alle 10–20 m eine Welle (E aus [NZ]/[USFS*]).
2. Linienführung quer zum Hang, Halbregel; Fall-Linie nur auf Fels/Wurzeln.
3. Schwierigkeit über Hindernishöhe, Breite und Radius staffeln, nicht nur über Gefälle.
4. Anliegerneigung aus v und r berechnen; Ein- und Ausgang mit Welle.
5. Abnutzung prozedural: Bremswellen vor Kurven nach Tempospitzen, Parallelspuren an Steil-/Nassstellen.
6. Nur Tabletops/Roller, keine Gaps; vor und nach Features flache Reset-Strecke.

### OFFEN
- Kein Messwert zu Tempo je S-Grad bei Freizeitfahrern; keine Messung zu Bremswellen-Maßen und Spurverbreiterung.
- STS ohne Stufen-cm/Radien; Landeneigung und Anlauflänge ohne belastbare Richtlinie.
- USFS-Seite, REI: 403; Parkmaße für MTB-Waldparkplätze und NOTS-Tabelle nicht gefunden.

### Quellen
- STS https://www.singletrail-skala.de/s0 (… /s1 /s2 /s3)
- IMBA https://venturacountytrails.org/TrailMaps/TrailSymbols.htm
- SKA http://www.skanskmtbutveckling.se/wp-content/uploads/2020/11/Bilagor-till-beslut15079714.pdf
- DNT https://www.dnt.no/contentassets/304d1d8bfe504d0e9a08cea16a99d4e7/gradering---terrengsykling-sykling-utenfor-vedlikeholdt-vei--herunder-stisykling.pdf
- NZ https://sportnz.org.nz/media/3j3pmk0y/new-zealand-mountain-bike-trail-design-guidelines.pdf
- NZ22 https://www.nzrecreation.org.nz/sites/default/files/content-files/New%20Zealand%20Mountain%20Bike%20Trail%20Design%20and%20Construction%20Guidelines.pdf
- NZCT https://viastrada.nz/sites/default/files/Cycle-Trail-Design-Guide-2011-MED.pdf
- USFS https://www.fs.usda.gov/t-d/pubs/htmlpubs/htm07232806/page04.htm
- HUR https://unleash.catapult.com/wp-content/uploads/research/Downhill%20Mountain%20Biking/Hurst%20et%20al,%202013,%20GPS-Based%20Evaluation%20of%20Activity%20Profiles%20in%20Elite%20Downhill%20Mountain%20Biking%20and%20the%20Influence%20of%20Course%20Type.pdf
- NAP https://napier.ac.uk/-/media/worktribe/output-1024466/physiological-characteristics-and-performance-in-elite-vs-non-elite-enduro-mountain.ashx
- BOU https://assets.bouldercounty.gov/wp-content/uploads/2024/07/e-bike-pilot-study.pdf
- BYU https://pmc.ncbi.nlm.nih.gov/articles/PMC6711045
- KIT https://www.kittelson.com/ideas/when-research-hits-the-trail/
- BR https://www.bikeradar.com/advice/fitness-and-training/technique-speed-control-freak
- BR2 https://www.bikeradar.com/advice/fitness-and-training/technique-how-to-freeride-part-3-corners
- BR3 https://www.bikeradar.com/features/how-to-rail-and-carve-berms
- MBR https://www.mbr.co.uk/news/ride-dont-slide-322739
- MBUK https://www.pressreader.com/australia/mountain-biking-uk/20211222/283923116127408
- CAN https://www.canyon.com/en-us/blog-content/mountain-bike-news/mtb-riding-position/b08012025.html
- SKS https://www.skogsstyrelsen.se/globalassets/bruka-skog/vagar/projektera-och-bygga-skogsbilvag.pdf
- LDIR https://www.landbruksdirektoratet.no/nb/nyhetsrom/nyhetsarkiv/nye-normaler-for-landbruksveier
- VIB https://www.vibilagare.se/nyheter/bilarna-allt-storre-men-inte-parkeringsrutorna
