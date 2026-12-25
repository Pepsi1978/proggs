# Naturwelt: Naturklänge rechnen statt aufnehmen

**Stand:** 25.12.2026 15:59 · **Gültig für:** Verfahren, Formeln und Zahlen für jede Engine und jede Animation, Einbauteil für Unreal Engine 5.9.0.
**Herkunft:** Eigene Programme (`code/klaenge/`), 260 Klänge gerechnet und gemessen, noch **nicht angehört**. Die Einbauskripte für Unreal liefen nur gegen eine Attrappe, nie im Editor.

**Kennzeichen:** [L] Lehrbuchformel aus Vorwissen, Name zum Nachschlagen genannt, hier nicht neu recherchiert · [A] eigene Setzung oder Ableitung · [M] am fertigen Klang gemessen · [Q] Engine-Quelltext 5.9.0 gelesen.
`U` = Windtempo m/s, `r` = Blasenradius, `R` = Regen mm/h, `D` = Durchmesser, LUFS = Lautheit nach ITU-R BS.1770-4.

## Kurzcheck

- **Naturklang = sehr viele kleine Ereignisse,** nicht ein Rauschen mit Filter. Zwei Bausteine reichen fast überall: gedämpfter Schwinger (Blase, Ast, Holz) und kurzer Rauschstoß durch einen Bandpass (Blatt, Korn, Tropfen).
- **Stärken nach Potenzgesetz ziehen** (viele leise, wenige laute). Gleich laute Ereignisse klingen sofort künstlich.
- **Wasser ist Blase:** `f = 3,26 / r` (r in m, f in Hz). 1 mm = 3,3 kHz, 8 mm = 410 Hz, 18 mm = 180 Hz.
- **Wind in Nadeln:** `f ≈ 0,2 · örtlicher Wind / Nadeldicke`, Leistung mit U⁶. Bei 5 m/s liegt die Mitte um 0,7 kHz, bei 17 m/s um 1,6 bis 2,3 kHz. Laub bleibt dagegen bei 2 bis 5 kHz stehen.
- **Regen:** Tropfenzahl aus Marshall-Palmer, Klang fällt mit 1/Abstand. Die stärksten Tropfen einzeln rechnen, den Rest als Rauschen mit demselben Spektrum.
- **Donner:** gewundener Blitzkanal, jedes Stück sendet eine kurze N-Welle. Krachen und Rollen entstehen allein aus den Ankunftszeiten.
- **Schleifen im Kreis rechnen:** jede Hüllkurve und jeder Filter läuft über das Ende in den Anfang. Dann gibt es keine Naht. Längen krumm und verschieden wählen (43 bis 84 s).
- **Keine langsamen Böen in die Schleife.** Alles unter 0,1 Hz kommt im Spiel aus dem Wettermodell, sonst laufen Ton und Bild auseinander.
- **Eine Schleife je Windstufe** (0,9 / 2,2 / 5 / 9,5 / 17 / 28 m/s), nach dem Logarithmus des Winds mit gleicher Leistung überblenden: nie mehr als zwei gleichzeitig.
- **Prüfen ohne Ohr:** Median des Spektrums gegen den physikalisch erwarteten Bereich, Naht, Störton, Spitze unter −0,9 dBTP. Das findet grobe Fehler; ob es echt klingt, entscheidet nur das Anhören.
- **Unreal:** `VirtualizationMode.RESTART` für Schleifen, `PLAY_WHEN_SILENT` behält auch stumm eine Stimme. Max Channels auf 64.
- **Nicht glaubwürdig zu rechnen:** Tierrufe. Am ehesten künstlich: naher Donner, Stammknarren, Schritte auf Holz, großer Astbruch.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-geraeusche.md` (freie Aufnahmen, Lizenzen, Untergrund unter dem Fuß), `naturwelt-wettersystem.md` (Böen, Blitze), `naturwelt-schaum-und-gischt.md` (Brecher im Bild).

## 1. Wann rechnen, wann aufnehmen

| | Rechnen | Aufnahme |
|---|---|---|
| Wind, Regen, Brandung, Feuer, Schritte auf losem Grund | gut: beliebig viele Stufen, gleiche Länge und Lautheit, keine fremden Geräusche, keine Lizenz | oft mit Vögeln, Verkehr oder Wind am Mikrofon |
| Stufen passend zu Wind und Regen des Spiels | jede Stufe auf den Wert genau | selten vorhanden |
| Einzelschläge mit komplexem Körper (Donner nah, Holz, Knarren) | mittel bis künstlich | besser |
| Tiere, Motoren, Stimmen | nicht versuchen | nötig |

Aufwand [M]: 260 Dateien (rund 460 MB, 48 kHz, 16 Bit) in 3,5 Minuten mit 8 Kernen.

## 2. Werkzeugkasten

| Baustein | Formel oder Verfahren | Wofür |
|---|---|---|
| **Gedämpfter Schwinger** | `a · (1 − e^(−t/an)) · e^(−d·t) · sin(2π·∫f(1+σt))` | Blasen, Holz, Zelthaut, Steine |
| **Rauschstoß** | weißes Rauschen × `(1 − e^(−t/an)) · e^(−t/τ)` durch Bandpass (f, Güte Q) | Blatt, Korn, Tropfen, Faser |
| **Potenzverteilung** | `x = (lo^−α − u·(lo^−α − hi^−α))^(−1/α)`, α 1,15 bis 2,2 | Stärke von Knacksern, Blättern, Körnern |
| **Log-Normal-Streuung** | `Median · e^(N(0, σ))`, σ 0,2 bis 0,6 | Größen, Frequenzen, Abstände |
| **Wanderndes Spektrum** | Rauschen in 4096er-Fenstern, je 1024 Werte weiter, jedes Fenster mit eigener Amplitudenkurve | Wind, dessen Farbe dem Tempo folgt |
| **Turbulenzsignal** | Rauschen mit Abfall f^(−5/3) ab einer Eckfrequenz | Windtempo, Flackern, Atmen des Regens |
| **Luftweg** | dB je km bei 15 °C, 70 % Feuchte (ISO 9613-1): 125 Hz 0,4 · 500 Hz 2,4 · 1 kHz 4,7 · 2 kHz 9,9 · 4 kHz 30 · 8 kHz 105 [L] | Ferne |
| **Waldweg** | dB je m dichter Wald (ISO 9613-2): 63 Hz 0,02 · 500 Hz 0,05 · 2 kHz 0,08 · 8 kHz 0,12, höchstens 200 m [L] | Ferne im Wald |
| **Richtung** | gleiche Leistung je Ohr plus Laufzeitunterschied bis 0,6 ms | Stereo-Betten |

**Im Kreis rechnen:** Alle Ereignisse werden modulo Länge addiert, alle Filter laufen über die Fouriertransformation der ganzen Schleife, langsame Signale sind periodisch, Phasen enden auf ganzen Umläufen. Es gibt keine Stelle, die man überblenden müsste.

**Fester Zufallsstart je Klang** (Prüfsumme des Namens): ein neuer Lauf ergibt dieselbe Datei. Eine Änderung an einem Klang ändert keinen anderen.

## 3. Rezepte

Alle Zahlen sind [A], wenn nichts anderes dabeisteht. Vollständig im Programm `code/klaenge/klaenge_rechnen.py`.

### 3.1 Wind

**Nadelwald.** 60.000 zufällige Nadeln und Zweige, jede mit eigener Anströmung [L: Strouhal, Roshko]:

```
örtlicher Wind  u = U · e^(−1,6·(1 − Höhe)) · √(1 − cos²Winkel) · e^(N(0; 0,3))     Höhe 0..1 in der Krone
Wirbelton       f = 0,212 · (1 − 21,2/Re) · u/d,   Re = u·d / 1,5e-5,   erst ab Re 47
Leistung        ~ u⁶                                                                 Nadeln d = 1,25 mm (82 %), Zweige 2 bis 45 mm
dazu            breites Rauschen 180 bis 900 Hz, wächst bei Sturm überproportional: (1 + (U/13)²)
```

Daraus entsteht eine Tafel „Spektrum je Windtempo“ (0,5 bis 34 m/s). Der Klang folgt dem wechselnden Wind, indem je Zeitfenster zwischen den Tafelzeilen gemischt wird. Ein Bett besteht aus drei Ringen in 7, 38 und 150 m mit je sechs Richtungen, ein einzelner Baum aus zwei Ringen in 5 und 12 m.

**Wind in der Krone:** Turbulenz mit rund 60 m Wirbelgröße (Ecke U/60 Hz), geglättet ab U/9 Hz, dazu das Schwanken des Baums um 0,9 Hz. Ein gemeinsamer Böenzug erreicht jeden Ring um `Abstand·cos(Richtung)/U` später: Das Rauschen wandert hörbar durch den Wald. Alles unter etwa 0,1 Hz ist herausgefiltert.

**Laub (Birke).** Elf Blattgruppen flattern mit `2,6 + 0,45·U` Hz. Jeder Anschlag ist ein Stoß von 0,2 bis 5 ms (Median 0,9 ms) um 3 kHz, Rate `150·(U − 1,1)^1,3` je Sekunde und Gruppe. Unter 1,1 m/s schweigt das Laub. Dahinter leise das Sausen der Zweige.

**Schilf.** Wie Laub, aber längere Reibung: 2 bis 60 ms (Median 11 ms, 6 ms Anschwellen) um 2,7 kHz, dazu jedes 28. Ereignis ein Klacken der Halme bei 760 und 1900 Hz. Ab 0,7 m/s.

**Wind am Ohr.** Druckschwankung ~ U², fällt oberhalb `0,35·U/0,17 m` ab (5 m/s: 10 Hz, 17 m/s: 35 Hz), fast alles unter 300 Hz. Beide Ohren sind nur in den großen Wirbeln gleich. Wind von vorn faucht am stärksten, von hinten 6 dB leiser: Faktor `0,75 − 0,25·cos(Kopf − Wind)`.

**Zelt.** Tuchwellen laufen mit 0,35·U über 0,35 bis 1,1 m freie Bahn, am Umschlagpunkt schlägt der Stoff an: Grundton 95/√L Hz, dazu Stöße um 260/√L und 1500 Hz, nur wenn der Wind über 72 % des Mittels liegt.

**Stammknarren.** Haften und Gleiten: Pulsfolge 62 Hz (dünner Stamm) oder 32 Hz (dicker), Tempo und Tonhöhe folgen der halben Sinuswelle der Rückschwingung (1,0 und 1,9 s). Neun Eigentöne ab 780 oder 360 Hz im Verhältnis 1,22 bis 1,62. Jedes zweite Knarren bekommt eine kurze Haftpause.

### 3.2 Wasser

**Luftblase** [L: Minnaert, van den Doel 2005]:

```
f = 3,26 / r            Dämpfung d = 0,13/r + 0,0072·r^(−1,5)  (1/s, r in m)
Tonhöhe steigt mit 0,1·d je Sekunde: das typische „Blupp“ nach oben
```

| Klang | Blasen | Aufbau |
|---|---|---|
| Tropfen | 1,5 bis 3 mm | feines Ticken bei 5 kHz, 12 bis 35 ms später in 70 % der Fälle eine Blase |
| Plätschern am Fels | Hohlräume 13 oder 19 mm (Glucksen 24 mm), dazu 1 bis 1,7 mm | jede Stelle hat drei feste Spaltengrößen: Glucksen beim Füllen, Rieseln beim Ablaufen |
| Kleine Wellen, flaches Ufer | 1,2 mm, vereinzelt 7 mm | Schwall wird beim Auflaufen heller (260 bis 1900 Hz), dann zischt er aus (900 bis 6500 Hz) |
| Brandung | 2,2 mm und einzelne 22 mm | vier Bänder mit eigener Abklingzeit: 60–420 Hz 0,16 s, 180–1300 Hz 0,34 s, 500–3600 Hz 0,75 s, 1,8–8 kHz 1,25 s. Erst dumpf, dann hell, dann langes Zischen |
| Gischt | | Stoß bei 95, 210, 480 Hz, Fauchen um 2,6 kHz, Prasseln nach der Flugzeit `2·√(2h/g)` (1 m hoch: 0,9 s) |
| Eintauchen, Sprung | 13 bis 50 mm, danach Schwarm 3 bis 6 mm | Hohlraum schnürt sich nach `0,9·√(Größe/g)` ab und tönt tief |
| Atemblasen | 6 bis 18 mm | reißen 10- bis 17-mal je Sekunde ab |
| Unter Wasser | 5,5 und 1,4 mm | Grollen unter 55 Hz, Gluckern, Ticken; insgesamt nichts über 2 kHz |

**Takt der Wellen** aus derselben Formel wie im Bild: `L = 1,264·U^0,667`, `T = √(2πL/g)`. Bei 17 m/s kommt alle 2,3 s eine Welle. Abstände streuen log-normal um 22 %, hohe Wellen kommen in Gruppen (Rayleigh-Verteilung × langsames Signal).

**Ferne Brandung:** neun Uferstücke in 150 bis 900 m, gefiltert mit Luft- und Waldweg: ein tiefes, atmendes Rauschen zwischen 70 und 750 Hz.

### 3.3 Regen

```
Tropfen je m² und s   N(D) = 8000 · e^(−4,1·R^(−0,21)·D) · v(D) · dD        [L: Marshall-Palmer 1948]
Fallgeschwindigkeit   v = 9,65 − 10,3·e^(−0,6·D)                            [L: Atlas 1973]
Anstoßdauer ~ D/v     Mittenfrequenz 1100·v/D Hz (900 bis 9000): große Tropfen klingen dunkler
Stärke                ~ D^2,4 · v,  Schalldruck ~ 1/Abstand
```

- Jeder Entfernungsring trägt etwa gleich viel Leistung bei. Deshalb klingt Regen von überall und hat trotzdem einzelne nahe Tropfen.
- Die stärksten 1,6 Millionen Tropfen je Schleife einzeln, den Rest als Rauschen mit dem Leistungsspektrum derselben Aufprallklänge. Je Größe und Untergrund 14 bis 30 Varianten.
- Der Regen selbst schwankt leicht (rund 16 %, Ecke 0,25 Hz).

| Untergrund | Aufprall |
|---|---|
| Wasser | Aufschlag plus Blase: Tropfen um 1 mm schließen Blasen um 14 kHz ein (das Zischen), Tropfen über 1,9 mm Blasen von 0,9 bis 1,8 mm |
| Laub | gedämpfte Blattmembran um `1500/D^0,35` Hz, dazu große Sammeltropfen aus den Kronen (rund 6 je Sekunde) |
| Fels | harter Stoß, 3 bis 9 Spritzer bei 6,8 kHz |
| Zelt | Hautschwingung `430/D^0,25` Hz mit Obertönen 1,59 / 2,14 / 2,65 |

**Nach dem Regen:** 3 bis 5 mm große Tropfen aus den Kronen, die Hälfte dumpf auf Moos (260 bis 700 Hz), ein Drittel hell auf Blätter (1300 Hz), der Rest klingend in Pfützen. Windstöße schütteln kleine Schauer herunter.

### 3.4 Donner [L: Few 1969, Ribner und Roy]

1. Kanal als gewundene Linie, 3,5 bis 5,5 km hoch, oben ein bis zwei waagerechte Wolkenäste von 1,5 bis 4,5 km, dazu 3 bis 6 kurze Seitenäste.
2. In 0,2-m-Stücke teilen. Jedes sendet eine N-Welle von rund 5 ms, die mit dem Weg länger wird (`~ Abstand^0,15`). Fünf Energiestufen verhindern, dass sich feste Töne auslöschen.
3. Ankunft `Abstand/343`, Stärke `1/Abstand`. Stücke quer zum Hörer kommen gleichzeitig an und krachen, längs liegende rollen.
4. Luft- und Waldweg je Entfernungsschale, dann Nachhall: 7,5 s bei 25–90 Hz, 5,5 s bis 250 Hz, 3,2 s bis 700 Hz, 1,5 s darüber.
5. Ein oder zwei Folgeblitze 45 bis 170 ms später, 32 bis 55 % so stark.

Drei Klassen genügen: nah 330 bis 1100 m, mittel 1,9 bis 3,3 km, fern 4,3 bis 7,8 km. Hauptenergie 50 bis 200 Hz.

### 3.5 Feuer, Holz, Insekten

- **Feuer:** Brausen unter 420 Hz, Flackertakt `1,5/√D` Hz (0,6 m Feuer: 1,9 Hz) [L: Cetegen]. Knackser in Nestern von im Mittel drei, 45 ms auseinander, Stärke mit α = 1,15 (sehr viele leise, seltene laute). An zwei echten Lagerfeueraufnahmen geeicht [M]: 9 bis 16 hörbare Knackser je Sekunde, 4 bis 7 ms lang, fast nur oberhalb von 3 kHz. Glut: gut halb so viele Knackser, halbes Brausen.
- **Zweig und Ast:** Fasern reißen in dichter werdender Folge, dann der Bruch unter 1 ms. Tonhöhe `3200/Dicke[cm]^0,62` Hz, Nachklang im Verhältnis 1 : 2,76 : 5,4 (freier Stab). Ein großer Ast braucht vorher 0,3 bis 0,8 s Splittern, danach 0,8 bis 1,4 s Rauschen durchs Geäst und den Aufschlag.
- **Stechmücke:** Flügelschlag 385 bis 520 Hz, 16 Obertöne, Bahn um den Kopf bestimmt Lautstärke (1/Abstand) und Doppler. Abendschwarm: 45 Tiere, Männchen 560 bis 700 Hz, keines hält den Ton genau.
- **Hummel, Fliege:** 155 und 205 Schläge je Sekunde, 25 Obertöne mit Schwerpunkt um den 2. bis 3.

### 3.6 Schritte

Der Fuß drückt dreimal: Ferse (0 s), Ballen (0,13 s, 45 bis 75 % so stark), Abstoß (0,46 s). Körner werden dort ausgelöst, wo sich die Kraft ändert. Jeder Schritt ist neu gewürfelt, Lautheit ± 1 dB.

| Untergrund | dumpfer Tritt Hz | Sohle Hz | Körner | Reiben Hz | Besonderes |
|---|---|---|---|---|---|
| Granit | 88 / 172 / 260 | 1250, 430, 3600 | 34 bei 5200 | leise | harter, kurzer Klick |
| nasser Fels | 85 / 165 | 950, 2600 | 12 bei 4800 | 900–5200 | 20 bis 40 Bläschen von 1 mm, Schmatzen beim Abheben |
| Moos | 58 / 104 | 260, weich (30 ms) | 75 bei 1900, sehr leise | 500–2300 | kaum Höhen |
| Nadeln | 62 / 118 | 330 | 240 bei 3400, je 0,7 ms | 1100–5600 | jeder dritte Schritt knackt ein Zweiglein |
| Waldboden | 66 / 122 / 205 | 420 | 95 bei 1250, 26 bei 4000 | 300–1700 | krümelig |
| Gras | 60 / 110 | 300 | 130 bei 3600 | 1500–5200, stark | Streifen überwiegt |
| Schotter | 72 / 140 / 240 | | 190 Steine, Radius 7,5 mm | 700–4200 | Steinton `0,62·c/(2π·Radius)` ≈ 4,5 kHz, Hohlräume um 1350 |
| Holz | Eigentöne 96, 188, 305, 470, 690, 980 | 2100, 620, 4200 | 14 bei 4200 | leise | jeder vierte Schritt knarrt |
| flaches Wasser | 82 | | 40 Blasen von 4,5 mm | | zwei Platscher, Schwall, Tropfen |

## 4. Fertigstellen

1. Hochpass 22 Hz, Tiefpass 20,5 kHz.
2. Einzelklänge: Stille vorn abschneiden (−50 dB unter Höchstwert), 1,5 ms Einblende, 40 ms Ausklang.
3. **Lautheit setzen:** Schleifen über die ganze Länge, Einzelklänge nach dem lautesten 0,4-s-Abschnitt. Richtwerte: Betten −30 (still) bis −17 LUFS (Orkan), Schritte −30 (Moos) bis −21 (Kies), Donner −14 / −19 / −24.
4. Spitzen unter −1 dBTP: höchstens 6 dB wegbegrenzen (4 ms Vorschau), sonst lieber leiser.
5. Dither und 16 Bit. `verzeichnis.json` hält Lautheit, Länge und Schleife je Datei fest: Daraus rechnet das Spiel später den Verstärkungsfaktor.

## 5. Prüfen ohne Ohr

`klaenge_pruefen.py` misst jede Datei und vergleicht den **Median des Spektrums** (Hälfte der Energie darunter) mit dem Bereich, den die Physik erwarten lässt:

| Klang | gemessener Median Hz [M] | erwartet Hz | Grund |
|---|---|---|---|
| Nadelwald 0,9 / 2,2 / 5 / 9,5 / 17 / 28 m/s (Bett) | 199 / 340 / 697 / 1090 / 1559 / 1676 | 120–500 bis 1250–6111 | Wirbelton wandert mit dem Wind |
| Birke, Schilf | 2725 bis 3146 | 2000–5000 | Blattstöße, kaum windabhängig |
| Wind am Ohr | 64 bis 123 | 30–300 | Turbulenz |
| Plätschern, Glucksen, kleine Wellen | 891 bis 1254 | 400–2500 | Blasen 1,3 bis 8 mm |
| Brandung / ferne Brandung | 844 bis 1096 / 422 | 400–2000 / 150–800 | brechende Welle / Luftweg |
| Regen auf Wasser / Laub / Fels / Zelt | 3129–4119 / 1723–2215 / 4424–5895 / 387–445 | 2000–7000 / 1000–4000 / 3000–8000 / 200–900 | Aufprall je Untergrund |
| Donner | 59 bis 129 | 30–220 | N-Wellen, Luftweg |
| Feuer | 123 bis 188 | 60–3000 | Brausen, Knackser darüber |
| Schritte Granit / Moos / Nadeln / Gras / Kies / Holz | 650–1359 / 475–984 / 1002–2924 / 3410–4447 / 2789–3293 / 170–211 | siehe Programm | |

Weitere Schwellen: Spitze unter −0,9 dBTP (vierfach überabgetastet), kein Gleichanteil, **Störton** (schmale Linie höchstens 6 dB über der geglätteten Umgebung), **Naht** (Sprung und Pegelwechsel am Schleifenende gegen 400 zufällige Stellen derselben Datei; sie darf nicht die auffälligste sein). Ergebnis: 259 von 260 ohne Befund; „Glucksen“ meldet 604 Hz, das ist ein einzelner lauter Blasenton.

Zusätzlich das Spektrogramm ansehen (`tafel`): senkrechte Striche = Einzelereignisse, waagerechte Linien = verdächtige Dauertöne, ein gleichmäßiger Teppich ohne Körnung = zu glatt.

**Einschätzung nach Bauweise, nicht nach Gehör [A]:**

- Trägt gut: Wind, Regen, Brandung, Unterwasser, Feuer, Schritte auf Kies, Nadeln, Gras, Erde.
- Mittel: Plätschern, Glucksen, Paddel, Schwimmzüge, Gischt, Zelt, Schritte auf Fels, Moos und im Wasser, ferner Donner. Einzelne Blasentöne können heraushörbar sein.
- Am ehesten künstlich: naher Donner (dem Krachen fehlt Schärfe), Stammknarren (kann an eine Tür erinnern), Schritte auf Holz, großer Astbruch, Eintauchen, Hummel, Fliege, einzelne Mücke. Hier zuerst echte Aufnahmen einsetzen, Fundstellen in `naturwelt-geraeusche.md`, Abschnitt 1.

## 6. Klangprofile je Wetterlage

Grundsatz: Die Lautstärken folgen dem **augenblicklichen** Wind, dem trägen Seegang und dem Regen in mm/h. Das Profil gibt jeder Lage nur ihren Charakter (Anhebungen in dB, Tiefpass der Ferne, Ereignisse je Minute).

### 6.1 Formeln für die Zielpegel [A]

`k(U)` ist die Lautstärkekurve nach Wind: 0,4 m/s 0,05 · 2 m/s 0,25 · 5 m/s 0,56 · 9 m/s 0,82 · 17 m/s 1,0 · 28 m/s 1,17.

| Schicht | Lautheit am Ohr (LUFS) |
|---|---|
| Wald | `−50 + 29·k(U)` + Profil; Bett −2, einzelner Baum −4, Laub −3, Schilf −5 |
| Wind am Ohr | `−59 + 29·log10(U)`; im Zelt 30 dB leiser |
| Ufer | `−48 + 27·k(Seegangswind)`; Brandung ab 5 m/s, voll ab 9; Plätschern geht dabei weg |
| Ferne Brandung | −41 bis −24, erst ab 5 m/s Seegangswind |
| Regen | `−45 + 15,5·log10(R/0,5)`, aufgeteilt nach Wald, Fels, Wasser um den Hörer |
| Zelt | `−60 + 30·log10(U)`, ab 4 m/s |
| Mücken | nur unter 4 m/s |

- **Deckel:** Über −22 LUFS Summe wird gestaucht: alles um `0,55·(S + 22)` dB leiser. Sturm wirkt laut, übersteuert nicht und lässt Donner durch.
- **Träge Größen:** Wind am Klang 0,25 s geglättet, Regen 1,5 s, Profilwechsel mit 5 s Zeitkonstante, Seegang 12 Spielminuten auf und 25 ab.
- **Donner:** Klasse nach Entfernung (unter 1,5 km nah, unter 3,9 km mittel), Verzug `d/343`, Lautstärke `1,3·(Bezug/d)^0,9` mit Bezug 600 / 2500 / 5000 m; Wolkenblitze 0,7-fach und dumpfer.

### 6.2 Tabelle

| Lage | Wind / Böe m/s | Regen mm/h | Pegel Mittel / Böe LUFS | Lauteste Schichten | Charakter |
|---|---|---|---|---|---|
| klar | 2 / 4 | 0 | −37 / −33 | Fels, Birke, Glucksen | feines Laubrascheln vor leisem Kiefernsäuseln, Hummeln |
| heiter | 3 / 6 | 0 | −33 / −27 | Fels, Birke, Glucksen | Laub und Schilf wechseln sich ab |
| leicht bewölkt | 3 / 6 | 0 | −34 / −28 | Fels, Birke, Glucksen | wie heiter, ruhiger |
| wechselnd | 4 / 8 | 0 | −30 / −24 | Fels, kleine Wellen | das Rauschen wandert durch den Wald |
| stark bewölkt | 5 / 9 | 0 | −28 / −23 | kleine Wellen, Fels, Kiefern | dunkleres Waldrauschen |
| bedeckt | 3,5 / 6 | 0 | −32 / −27 | Fels, kleine Wellen | gedämpft, gleichmäßig |
| tiefe Wolken | 3 / 6 | 0 | −34 / −29 | Fels, Glucksen | Nahes klar, Fernes dumpf |
| Abendstimmung | 1,8 / 4 | 0 | −36 / −34 | Fels, Glucksen | jedes Plätschern hörbar, Rufe tragen weit |
| glühender Abend, dunstig | 1,5 / 3 | 0 | −37 bis −39 | Fels, Glucksen | Mückenschwarm, schwüle Ruhe |
| windig | 9 / 14 | 0 | −21 / −20 | Brandung, Birke, Kiefern | Stämme knarren, Zelt schlägt |
| stürmisch | 13 / 20 | 0 | −19 / −18 | Brandung, Zelt, Schilf | Knarren bei jeder Böe, Gischt |
| Sturm | 17 / 26 | 2 | −18 / −17 | Brandung, Zelt, Kiefern | tiefes Brausen, Äste brechen |
| Orkan | 29 / 42 | 6 | −17 / −15 | Zelt, Ohrwind, Brandung | Wind reißt an den Ohren |
| Niesel | 2,5 / 4 | 0,5 | −36 / −34 | Fels, Glucksen | feines Zischeln, einzelne Tropfen |
| Landregen | 4 / 7 | 4 | −27 / −25 | Regen auf Laub, Fels | gleichmäßig, dicke Tropfen aus den Kronen |
| Schauer | 6 / 11 | 8 | −22 / −20 | Regen auf Laub, Wellen | Böe voraus, prasselt los, reißt ab |
| Starkregen | 7 / 12 | 35 | −19 / −19 | Regen auf Laub, Wasser, Fels | deckt Wald und Ufer fast zu |
| Gewitter | 8 / 17 | 25 | −19 / −17 | Regen, Brandung | Fallwind, Donner aus wechselnder Entfernung |
| Gewittersturm | 19 / 30 | 32 | −17 / −16 | Zelt, Regen, Ohrwind | alles zugleich |
| nach dem Regen | 0,8 / 2 | 0 | −36 / −36 | Nachtropfen, Glucksen | bei jedem Hauch ein kleiner Schauer |
| dichter Nebel | 0,6 / 1 | 0 | −40 / −40 | Fels, Nachtropfen | alles Ferne wie in Watte |
| Morgennebel | 0,4 / 1 | 0 | −40 / −40 | Glucksen, Fels | Rufe tragen kilometerweit |
| Windstille | 0,4 / 0,6 | 0 | −41 / −41 | Glucksen, Fels | Insekten, das eigene Gehen |

### 6.3 Ereignisse statt Schleifen

- **Knarren:** fünf Stämme als gedämpfte Schwinger (0,22 bis 0,42 Hz, Dämpfung 5 bis 9 %), Kraft ~ U². Geknarrt wird am Umkehrpunkt, wenn die Schwingweite über der Schwelle der Lage liegt (6,5 bis 12 m/s Böe). Pause 5 bis 28 s je Stamm. Das Knarren kommt dadurch **nach** der Böe, wie in echt.
- **Astbruch:** Rate der Lage × `min(4, (Böe/17)³)`. Sturm 0,6 kleine und 0,1 große je Minute.
- **Gischt:** `60/T · min(0,22; (H − 0,28)/2)` je Minute × Lagenfaktor.
- **Tropfen nach dem Regen:** 24 je Minute × Nässe der Kronen.
- **Insekten:** nur 9 bis 20 Uhr, trocken, unter 6 m/s; Mücken unter 3,5 m/s.

## 7. Einbau in Unreal 5.9 (Entwurf, nie im Editor gelaufen)

| Punkt | Wert |
|---|---|
| Import | in Gruppen zu 8, `looping` aus dem Verzeichnis, `compression_quality` 80 |
| Schleifen | `VirtualizationMode.RESTART`: stumme geben ihre Stimme frei. [Q] `PlayWhenSilent` spielt stumm weiter und **belegt eine Stimme** (`SoundBase.h:63`); `SeekRestart` täte beides, ist aber als experimentell markiert |
| Stimmen | Projekteinstellungen, Audio, Max Channels 64; zur Probe `au.SetAudioChannelCount 64`. 32 reichen im Sturm nicht |
| Klangklassen | Welt mit Wind, Wasser, Regen, Donner, Tiere, Schritte, Lager, Unterwasser: für das Einstellungsmenü. Das Wetter regelt je Quelle, nicht je Klasse |
| Submix | alles außer Unterwasser über einen eigenen, beim Tauchen Tiefpass 650 Hz darüber |
| Betten | Stereo, `allow_spatialization` aus, `is_spatially_loaded` aus (World Partition) |
| Gleiche Schleifen an mehreren Orten | Tonhöhe je Quelle fest ± 5 %, sonst verschmelzen sie zu einer Quelle |
| Einzelklänge | Sound Cue je Ordner mit Zufallsauswahl (`initial_sound_waves`, höchstens 32), Tonhöhe ± 5 % beim Abspielen |
| Takt | 10-mal je Sekunde Lautstärken setzen; Quellenliste jede Sekunde neu holen, weil World Partition nachlädt |

Entfernungsdämpfung (volle Lautstärke bis / Auslauf / Tiefpass am Rand): Schritt 1,5 m / 25 m / 6 kHz · Ufer 3,5 / 55 / 4,5 kHz · Baum 6 / 55 / 3,5 kHz · Schilf 2 / 26 / 5 kHz · Feuer 1,5 / 30 / 5 kHz · Ereignis (Ast, Gischt) 5 / 180 / 2,5 kHz · Vogel 20 / 400 / 2,5 kHz · nah (Insekten) 0,4 / 15 / 9 kHz.

Begrenzung gleichzeitiger Klänge: Schritte 4, Ufer 10, Bäume 14, Rufe 4, Ereignisse 8, Donner 3, Betten 14.

Beispielaufbau für eine kleine Insel mit rund 170 m Ufer: 112 Quellen, davon 6 Kiefernbetten, 4 Ohrwind, 9 Regenbetten, je Baum- und Uferpunkt eine Quelle je Windstufe. Hörbar sind immer höchstens zwei Stufen, die übrigen stehen auf null.

**Python läuft nur im Editor.** Im verpackten Spiel muss die Regie (`Klangregie.tick`) als Blueprint oder C++ nachgebaut werden; sie braucht nur Grundrechenarten.

## 8. Programme

Ordner `best-practices/gaming/code/klaenge/`, Pfade nur als Argumente. Braucht numpy, scipy, numba und Pillow; `klangprofile.py` kommt mit der Standardbibliothek aus.

| Datei | Zweck |
|---|---|
| `klaenge_rechnen.py` | alle Klänge: `python klaenge_rechnen.py --ziel ORDNER [alle \| liste \| Teil des Namens]` |
| `klaenge_pruefen.py` | `--ordner ORDNER messen \| bild \| tafel \| uebersicht` |
| `klangprofile.py` | Profile, Zielpegel, `Klangregie(saat).tick(l, dt)`, `donner_aus(blitz)`; `l` kommt aus `../wettermodell.py` |
| `hoerprobe.py` | mischt 130 s mit derselben Regie, ohne Engine: schnellster Weg zum Anhören |

```python
import klangprofile as kp, wettermodell as wm
kp.klaenge_ordner('klaenge'); regie = kp.Klangregie(saat=1)
l = wm.wetter(startwert, spielzeit, echtzeit)
laut, ereignisse, profil = regie.tick(l, dt=0.1)          # {Schicht: Faktor}, [(Kategorie, Stärke, Entfernung m)], Tiefpass der Ferne
for b in l['blitze']: d = kp.donner_aus(b)                # None = zu weit, sonst Kategorie, Verzug, Lautstärke, Tiefpass
```

Geprüft: Die verallgemeinerte Fassung ergibt alle 260 Dateien und die Hörprobe bitgleich zur Projektfassung.

Neuer Klang: Funktion schreiben, mit `neu(Kategorie, Name, LUFS, Schleife?, Funktion, …)` eintragen, Bereich in `SOLL` ergänzen, nur diesen Namen rechnen, Bild ansehen.

## 9. Widersprüche und offene Punkte

- **Virtualisierung:** `naturwelt-geraeusche.md` (3.6 und 7.3) empfiehlt „Play when Silent“. Für wenige Quellen ist das unschädlich; mit über hundert Schichten ist das Stimmenlimit sofort erreicht. Hier gilt `RESTART`.
- **Windaufbau:** Dort drei Schleifen in einem MetaSound (leise, mittel, Sturm), hier sechs Stufen als einzelne Quellen. Beides geht. Sechs Stufen folgen der Klangfarbe besser, MetaSound spart Akteure.
- **Wellenformel:** Die Klänge rechnen mit `0,05·U` Höhe, das Wassermaterial in `naturwelt-schaum-und-gischt.md` mit `0,042·U` und eigener Sturmverlängerung. Der Takt weicht um wenige Prozent ab. Bei neuen Projekten eine Formel für beides nehmen.
- **Unterwasser-Tiefpass:** hier 650 Hz, dort 700 Hz. Kein hörbarer Unterschied zu erwarten.
- Physik nicht neu recherchiert; nur das Feuer ist mit echten Aufnahmen verglichen. Niemand hat die Klänge angehört.
- `SpawnSound2D` heißt in Python `spawn_sound2d` oder `spawn_sound_2d`, im Editor nicht geprüft; beide Schreibweisen abfangen.
- Es fehlen Tierrufe, Reißverschluss, Kochen, Motoren und wandernde Uferquellen für große Seen (dafür `naturwelt-geraeusche.md`, 3.4 und 7.7).

## Quellen

Formeln aus Vorwissen, zum Nachschlagen: Strouhal und Roshko (Wirbelablösung), Minnaert 1933 und van den Doel 2005 (Blasen), Marshall-Palmer 1948, Atlas 1973, ISO 9613-1 und -2 (Schallweg), Few 1969, Ribner und Roy (Donner), Cetegen (Flackern), Cook (Körnerklänge), ITU-R BS.1770-4 (Lautheit).

- Tropfenverteilung: https://en.wikipedia.org/wiki/Raindrop_size_distribution
- Fallgeschwindigkeit nach Atlas: https://disdrodb.readthedocs.io/en/v1.0.0/_modules/disdrodb/fall_velocity/rain.html
- Freie Aufnahmen (CC0) als Ersatz für schwache Rechenklänge: https://bigsoundbank.com/s2718.html und https://bigsoundbank.com/s3115.html (Donner), https://bigsoundbank.com/s1519.html (großer Platscher), https://bigsoundbank.com/s3202.html (Kies), https://bigsoundbank.com/s1514.html (Rudern)
- Engine-Quelltext 5.9.0: `Source/Runtime/Engine/Classes/Sound/SoundBase.h:54-80` (Virtualisierung).
