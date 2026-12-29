# Unreal: Auto auf Schotter, Rallye-Fahrgefühl, Staubfahne, Rückspiegel

**Stand:** 25.12.2026 17:52 · **Gültig für:** Unreal Engine 5.9.0; Reifen-, Hybrid- und Staubwerte unabhängig von der Engine. Beispielauto: Kompakt-SUV mit 1,8-Liter-Hybrid, Bauform 2016 bis 2019

## Kurzcheck

- **Fahrwerk selbst rechnen** (reines C++, ohne Editor prüfbar), Bodenhöhe als Funktion statt Strahlen, Chaos nur für Zusammenstöße. Chaos Vehicle und Modular Vehicles sind in 5.9 experimentell.
- **Loser Belag:** Reifenkurve ohne Maximum (`s/sqrt(1+s²)`) plus Pflugterm; Asphalt mit Maximum bei bezogenem Schlupf 1. Längs- und Querschlupf immer kombinieren, Einlauflänge nicht vergessen.
- **Masse direkt setzen:** aus der Dichte gerechnet werden 1 380 kg zu rund 226 kg.
- **Physiktakt fest** (1/120), er gilt projektweit.
- **Schotterstraße hat drei Beläge:** glatte Spuren, loser Grat in der Mitte, loser Rand. Je Rad aus dem Abstand zur Straßenmitte bestimmen.
- **Waschbrett:** Wellenlänge 0,7 m, 1 bis 2,5 cm hoch, vor Kurven und an Steigungen.
- **Staubfahne:** Gauß-Ballen mit gerechneter Trübung, grober Anteil fällt in Sekunden, feiner steht Minuten und treibt mit dem Wind. Im Gegenlicht heller (Vorwärtsstreuung). Bei Nässe null, danach 2 bis 6 Stunden Sonne bis voll.
- **Spiegel:** drei kleine Szenenaufnahmen reihum, höchstens eine je Bild, Lumen aus, Nebel, Partikel und Schatten an, `bAlwaysPersistRenderingState` an. Sonst fehlen Staub und Glättung.
- **Volumetric Fog endet ab Werk bei 60 m,** lokale Nebelvolumen beginnen erst bei 10 m: beides für Staub umstellen.
- **Tempogefühl:** nahe Objekte, Klang und leicht wachsendes Blickfeld. Wackeln, Kopfnicken und Unschärfe immer abschaltbar.
- **Beifahreransagen aus der Straßengeometrie:** Klassen nach Kurvenradius, Kuppen aus dem Höhenprofil, Vorlauf 3 s.
- **Datenblattfalle:** Dasselbe Modelljahr kann zwei Bauformen haben; nach Bauform suchen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-spuren-lose-dinge-stossklang.md`, `spielkarten-koordinaten.md`, `gelaende-geodaten-und-photogrammetrie.md`, `unreal-bildqualitaet.md`.

**Kennzeichen:** [B] belegt im Web, Quelle genannt (Zugriff 25.12.2026) · [Q] belegt im Quelltext von Unreal 5.9.0 (Datei:Zeile) · [P] Erfahrung aus einem laufenden Projekt · [A] abgeleitet, Schätzung oder Vorschlag. Reine Schreibtischarbeit: Im Editor nachgestellt ist davon nichts, wo es nicht dabeisteht.

## 0. Kurzfazit und Empfehlungen
1. **Auto:** 1 550 kg fahrfertig, Radstand 2,64 m, Spur 1,55 m, 90 kW Hybrid, MG2 2 000 Nm am Rad bis 31 km/h; Werte in 1.1 und 1.4. Serienabstimmung als Vorgabe, Schalter „Rallye“ (1.6).
2. **Fahrphysik:** eigenes Fahrwerk in reinem C++, Boden aus den Weltdaten gerechnet, Chaos-Körper nur für Zusammenstöße. Kein Chaos Vehicle, keine Modular Vehicles (3).
3. **Reifen:** auf Schotter Kurve ohne Maximum mit Pflugterm; Tabelle 2.2.
4. **Staub:** Gauß-Ballen mit analytischer Trübung plus Niagara am Heck; Feinanteil steht Minuten (4).
5. **Spiegel:** drei Szenenaufnahmen reihum, Lumen aus, Nebel und Partikel an (5).
6. **Kameras:** Innen, Haube, Stoßstange, Verfolger nah/fern, Straßenrand, Drohne, Wiederholung; Wackeln abschaltbar (6).

**Nicht belegt, vor allem:** Masseverteilung, Schwerpunkt, Federwege und -raten, Bremsweg dieses Modells, Schotter-Reifenkennwerte, Höhe/Länge/Stehzeit der Staubfahne, Kosten von Spiegeln und Staub in 4K. Diese Zahlen stehen als [A] da und gehören am Gerät nachgestellt und gemessen.

## 1. Fahrzeug: Kompakt-SUV mit 1,8-Liter-Hybrid, erste Generation vor der Überarbeitung (2016 bis 2019)

Vorsicht bei Datenblättern: Ab Ende 2019 (überarbeitete Form) gelten andere Werte (Lithium-Akku, Länge 4 385 mm). Erst die Bauform feststellen, dann die Spalte wählen.

### 1.1 Belegte Werte

| Größe | Wert | Beleg |
|---|---|---|
| Länge / Breite / Höhe | 4 360 / 1 795 / 1 555 mm (NL-Blatt: 1 565); mit Spiegeln 2 050 | A1, A2 |
| Radstand | 2 640 mm | A1, A2, A3 |
| Spur vorn / hinten | 1 550 / 1 570 mm (2017, NL); 1 540 / 1 550 mm (Blatt 2021) | A2, A3 |
| Überhang vorn / hinten | 905 / 815 mm | A2 |
| Bodenfreiheit | 148 mm (Hybrid) | A2 |
| Leergewicht | 1 380 kg (EU, mit Fahrer 75 kg: rund 1 420 bis 1 460) | A1, A2, A3 |
| zulässig gesamt | 1 860 kg | A1 |
| cw | 0,32 | A2, A3 |
| Wendekreis | 10,4 m (Reifen), 11,0 m (Karosserie) | A1, A3 |
| Lenkung | Zahnstange, elektrisch; 13,6 : 1; 2,76 Umdrehungen von Anschlag zu Anschlag | A3 |
| Fahrwerk | vorn McPherson, hinten Doppelquerlenker | A3 |
| Bremsen | vorn belüftete, hinten volle Scheiben (298,5 / 281 mm im Blatt 2021) | A3 |
| Reifen | 215/60 R17 oder 225/50 R18 | A1, A3 |
| Verbrenner 2ZR-FXE | 1 798 cm³, 72 kW bei 5 200 /min, 142 Nm bei 3 600 bis 4 000 /min, Verdichtung 13 : 1 | A1, A3 |
| E-Maschine (Antrieb) | 53 kW, 163 Nm | A1, A2, A3 |
| System | 90 kW | A1, A3 |
| Akku | Nickel-Metallhydrid, 201,6 V, 6,5 Ah, 1,3 kWh, 40 kg | A1, A2 |
| Achsantrieb | 3,218 : 1 | A3 |
| 0 bis 100 km/h / Spitze | 11,0 s / 170 km/h; rein elektrisch bis 45 km/h laut ADAC-Datenblatt | A1, A3 |

A1 https://www.adac.de/rund-ums-fahrzeug/autokatalog/marken-modelle/toyota/c-hr/x10/261866 (Modell 10/16 bis 05/18) · A2 https://cdn.uc.assets.prezly.com/612bc70c-963e-4d85-a398-744b8a262291/-/inline/no/Toyota-C-HR_Tech_Specs_2017_NL.pdf · A3 https://media.toyota.co.uk/wp-content/uploads/sites/5/2021/03/1611335068210122MCHRTechSpec.pdf (Stand 01/2021, also überarbeitete Form; nur für gleich gebliebene Teile nutzen)

### 1.2 Planetengetriebe (Leistungsverzweigung)
Zähne: Sonne 30 (Generator MG1), Hohlrad 78 (Abtrieb), Planeten 23 (Planetenzahl im Forum strittig, für die Rechnung ohne Bedeutung); daraus `MG1 = 3,6·n_Motor − 2,6·n_Hohlrad` [B] Forum mit Zählungen: https://priuschat.com/goto/post?id=2340830 (keine Herstellerangabe). Antriebsmaschine MG2 sitzt über Stirnräder an der Abtriebswelle: `n_MG2 = (65/17)·n_Hohlrad = 3,82·n_Hohlrad` [B] ebenda, `n_Hohlrad = 3,218·n_Rad` (A3) [A: 3,218 als Gesamtübersetzung Hohlrad zu Rad gelesen]. Probe [A]: 170 km/h ergibt MG2 = 16 800 /min, passend zur Drehzahlgrenze 17 000 https://gearsmagazine.com/magazine/hybrid-gear-train-interaction-with-ice/ (Suchauszug). MG1 höchstens 10 000 /min [B] priuschat ebenda.

Drehzahlen bei dynamischem Reifenradius 0,331 m (225/50 R18) [A]:

| km/h | Rad /min | Hohlrad | MG2 | MG1 bei Motor aus | 1 500 | 3 000 | 5 200 |
|---|---|---|---|---|---|---|---|
| 10 | 80 | 258 | 986 | -671 | 4 729 | 10 129 | 18 049 (verboten) |
| 30 | 241 | 774 | 2 959 | -2 012 | 3 388 | 8 788 | 16 708 (verboten) |
| 50 | 401 | 1 290 | 4 932 | -3 354 | 2 046 | 7 446 | 15 366 (verboten) |
| 70 | 561 | 1 806 | 6 905 | -4 695 | 705 | 6 105 | 14 025 (verboten) |
| 90 | 722 | 2 322 | 8 878 | -6 037 | -637 | 4 763 | 12 683 (verboten) |
| 110 | 882 | 2 838 | 10 851 | -7 378 | -1 978 | 3 422 | 11 342 (verboten) |

Folge für die Motordrehzahl [A]: `n_Motor,max = (10 000 + 2,6·n_Hohlrad)/3,6`, also im Stand höchstens rund 2 800 /min, bei 50 km/h 3 700, ab etwa 90 km/h 4 500 bis 5 200. Motor aus geht bis `n_Hohlrad = 3 846` (148 km/h).

### 1.3 Antriebsmodell fürs Spiel [A]
- Leistungsgrenze am Rad: `P_Rad = min(90 kW, P_Motor(n) + P_Akku)`, `P_Akku` höchstens 18 kW (Entladen), Rekuperieren bis 20 kW; Wirkungsgrad gesamt 0,9.
- Moment an den Vorderrädern (Summe): MG2 `163 · 3,82 · 3,218 = 2 006 Nm`, Verbrenner `142 · 78/108 · 3,218 = 330 Nm`. MG2 ist bis 3 100 /min (31 km/h) momentbegrenzt, darüber leistungsbegrenzt. Kraft aus dem Stand rund 7 kN: auf Schotter reicht das sicher zum Durchdrehen.
- Kein Schalten. Der Verbrenner geht beim Vollgas sofort auf hohe Drehzahl (Anstieg etwa 3 000 /min je Sekunde) und bleibt dort, während das Auto nachzieht („Gummiband“). Das ist der wichtigste Klangunterschied zu anderen Autos.
- Motor aus im Stand und bei wenig Gas unter 45 km/h (Akkustand > 40 %), Start mit kurzem Ruck.
- Gaspedal wirkt als Leistungswunsch: `P_soll = Pedal^1,4 · P_max(v)`.
- Akku: 1,3 kWh brutto, nutzbar rund 0,4 kWh (Fenster 40 bis 80 %); Anzeige im Spiel.

### 1.4 Maße fürs Fahrmodell (nicht veröffentlicht, abgeleitet) [A]
| Größe | Wert | Herleitung |
|---|---|---|
| Masse fahrfertig mit Gepäck | 1 550 kg | 1 380 leer + Fahrer 80 + Packraft und Ausrüstung 90 |
| Achslast vorn / hinten | 60 / 40 % (leer), 56 / 44 % beladen | Frontantrieb, Akku unter der Rückbank |
| Schwerpunkthöhe | 0,62 m | kompakte SUV: `SSF = Spur/(2h)` etwa 1,2 bis 1,3 (NHTSA-Definition https://crashstats.nhtsa.dot.gov/Api/Public/ViewPublication/812444 ) |
| Schwerpunkt ab Vorderachse | 1,06 m (leer) | aus Achslast |
| Trägheit Hochachse / Querachse / Längsachse | 2 500 / 2 300 / 600 kg·m² | `I_z ≈ m·a·b` |
| Stirnfläche | 2,37 m² | 0,85 × Breite × Höhe |
| Luftwiderstand | 88 N bei 50, 425 N bei 110 km/h | `0,5·1,2·cw·A·v²` |
| größter Radlenkwinkel | innen 42°, außen 31° (Mittel 36°) | aus Wendekreis und Radstand, passt zu 2,76 Umdrehungen bei 13,6 : 1 |
| Federweg vorn / hinten | 170 / 180 mm (davon ein gutes Drittel ein, Rest aus) | Klassenwert |
| Federfrequenz vorn / hinten | 1,35 / 1,50 Hz | Komfortabstimmung |
| Federrate am Rad vorn / hinten | 28 / 27 kN/m | `k = m_Ecke·(2πf)²` mit 395 / 300 kg gefederter Ecke (beladen) |
| Dämpfung (Anteil kritisch) | Druck 0,25, Zug 0,45 | |
| Stabilisatoren vorn / hinten | 20 / 15 kN/m am Rad | |
| ungefederte Masse je Rad | 40 kg | |
| Reifenfedersteife | 220 kN/m bei 2,3 bar | |
| Bremsweg 100 auf 0, Asphalt trocken | 37 bis 39 m | kein Messwert für dieses Modell gefunden; Nachfolger (Plug-in): 37,8 m, ADAC |

### 1.5 ABS, ASR, ESP auf losem Untergrund
- Prüfbahn-Untersuchung: auf losem Schotter waren Bremswege **mit ABS im Mittel 27,2 % länger**, sonst meist kürzer [B] https://www.nhtsa.gov/sites/nhtsa.dot.gov/files/sae1999-01-1287.pdf . Grund: blockierte Räder schieben einen Schotterkeil auf [B] https://journals.sagepub.com/doi/10.3141/1819a-35 .
- TRC und VSC lassen sich beim Vorbild im Stand mit dem Schalter (3 s halten) ausschalten [B] Handbuchkopie https://www.manualslib.com/manual/2033979/Toyota-C-Hr.html?page=291 (Suchauszug); ABS ist nicht abschaltbar.
- Spielmodell [A]: ABS regelt auf Schlupf 0,12 bis 0,15 (auf Schotter kostet das Bremsweg, das ist echt); ASR nimmt Moment weg, wenn Vorderradschlupf > 0,15 (bei „TRC aus“ frei); ESP vergleicht Gierrate mit `ψ_soll = v·δ/(L + K·v²)`, K so, dass leicht untersteuernd, Eingriff ab Abweichung 6 °/s oder Schwimmwinkel 5° durch Einzelradbremse; „VSC aus“ für Rallye.

### 1.6 Rallye-Abstimmung
Was eine echte Rallye-Abstimmung für Schotter ausmacht:
- rund 30 mm höher als auf Asphalt, längere Dämpfer mit mehr Weg [B] https://motorsport.nextgen-auto.com/en/motorsport/How-a-rally-car-is-tweaked-to-fly-on-gravel,44912.html (Suchauszug)
- weicher gefedert und gedämpft, je härter und griffiger der Belag, desto steifer; hohe Reifenflanken mit grobem Profil; Unterfahrschutz; kurze Übersetzung [B] https://dirtfish.com/learn/how-to/how-to-set-up-a-rally-car-for-gravel-and-asphalt/
- Federweg in der höchsten Klasse auf 270 mm begrenzt [B] PMW Magazine, Rückblick WRC 2022, nur Suchauszug: https://www.pmw-magazine.com/features/wrc-2022-a-technical-review.html
- Sperrdifferential ist der größte Unterschied zwischen Schotter und Asphalt [B] nextgen-auto ebenda.

Schalter „Rallye“ im Spiel [A] (das Serienauto bleibt Voreinstellung): +30 mm Höhe, Federweg 230 mm, Federfrequenz 1,8 / 2,0 Hz, Dämpfung 0,45 Druck / 0,65 Zug, progressive Anschlagpuffer in den letzten 50 mm, Schottereifen 205/65 R16 bei 2,0 bar, Lenkung 11 : 1, ASR/ESP aus, mechanische Sperre vorn (Sperrwert 30 %), Handbremse hinten, Unterfahrschutz. Kein Allrad: Der Reiz ist Gewichtsverlagern, Linksbremsen (mit Automatik natürlich) und Handbremse.

## 2. Reifen und Untergrund

### 2.1 Was belegt ist
| Aussage | Beleg |
|---|---|
| Magic Formula `F = D·sin(C·atan(B·x - E·(B·x - atan(B·x))))`; trockener Asphalt B 10, C 1,9, D 1, E 0,97; nass B 12, C 2,3, D 0,82, E 1; Schnee 5 / 2 / 0,3 / 1 | [B] https://www.mathworks.com/help/sdl/ref/tireroadinteractionmagicformula.html (x = Längsschlupf; D als Vielfaches der Radlast). **Werte für Schotter stehen dort nicht.** |
| Fiala/Bürstenmodell: Sättigung bei `α_s = atan(3·μ·Fz / Cα)`, darunter kubisch in tan α | [B] https://help.altair.com/hwdesktop/hwx/topics/motionview/fiala_tire_force_calculation_r.htm , https://arxiv.org/pdf/2407.12989 |
| Frisch geschobener loser Schotter, ohne ABS (blockierte Räder): mittlere Verzögerung 0,59 bis 0,66 g | [B] https://www-nrd.nhtsa.dot.gov/pdf/esv/esv16/98s2w36.pdf (Suchauszug) |
| Form der Seitenkraftkurve hängt stark vom losen Untergrund ab (Tiefe, Bodenart) | [B] https://saemobilus.sae.org/content/2010-01-0374 (Zusammenfassung) |
| Rollwiderstand: Asphalt 0,01 bis 0,015; neu gewalzter Schotter 0,02; loser, gefahrener Kies 0,04 bis 0,08; loser Sand 0,15 bis 0,3 | [B] https://engineeringtoolbox.com/rolling-friction-resistance-d_1303.html , https://www.engineersedge.com/calculators/rolling_resistance_force_14728.htm (Suchauszug) |
| Waschbrett entsteht erst über einer kritischen Geschwindigkeit, auch ohne Federung; Körnung ändert Wellenlänge und Höhe kaum | [B] https://arxiv.org/pdf/0903.4586 , https://arxiv.org/pdf/0711.3872 |
| Waschbrett auf Straßen: Wellenlänge 0,5 bis 1 m, Höhe bis 5 cm | [B] https://ar5iv.labs.arxiv.org/html/cond-mat/0011510 |
| Aufschwimmen (Horne): `V[mph] = 10,35·√(p[psi])`, also `V[km/h] ≈ 6,36·√(p[kPa])`; gilt für Wasser tiefer als das Profil | [B] https://ntrs.nasa.gov/citations/19640000612 (metrische Zahl daraus umgerechnet [A]) |

### 2.2 Empfohlenes Reifenmodell [A]
Ein Modell für alle Beläge, mit kombiniertem Schlupf und Radlasteinfluss:

```
Fz  = Radlast (N),  Fz0 = 4000 N
mu  = mu_belag · (1 - 0,08·(Fz/Fz0 - 1))
sx  = kappa / k_s                     // Längsschlupf, auf den Kennwert bezogen
sy  = tan(alpha) / tan(a_s)           // Schräglauf, ebenso
s   = sqrt(sx² + sy²)
Asphalt (mit Maximum):   f(s) = sin(C · atan(B1·s)),   B1 = tan(pi/(2·C))
Lose Beläge (ohne):      f(s) = s / sqrt(1 + s²)  + pflug · min(s/3, 1)
F   = mu · Fz · f(s)
Fx  = F · sx/s ;  Fy = F · sy/s
```
`B1` legt das Maximum genau auf s = 1. Auf losem Belag hat die Kurve **kein Maximum**: sie steigt bis zum Querstehen gegen `mu·Fz·(1 + pflug)` (Pflugterm = Schotterkeil vor dem Rad).

| Belag | mu | k_s (Schlupf) | a_s (Grad) | Form | pflug | Rollwiderstand | Einlauflänge m |
|---|---|---|---|---|---|---|---|
| Asphalt trocken | 1,00 | 0,11 | 7 | C 1,5 | 0 | 0,011 | 0,35 |
| Asphalt nass | 0,72 | 0,09 | 6 | C 1,6 | 0 | 0,013 | 0,40 |
| Schotterspur, glattgefahren, trocken | 0,70 | 0,25 | 9 | lose | 0,10 | 0,022 | 0,55 |
| loser Splitt (Grat, Rand) | 0,52 | 0,40 | 12 | lose | 0,30 | 0,060 | 0,75 |
| Schotter nass (verdichtet) | 0,62 | 0,22 | 8,5 | lose | 0,10 | 0,026 | 0,55 |
| Waldweg Erde/Kies, trocken | 0,62 | 0,28 | 11 | lose | 0,20 | 0,045 | 0,65 |
| Waldweg nass, Lehm | 0,35 | 0,30 | 13 | lose | 0,20 | 0,080 | 0,80 |
| Gras trocken / nass | 0,50 / 0,28 | 0,15 / 0,12 | 10 / 9 | C 1,3 | 0 | 0,050 | 0,60 |
| Nadelstreu, Waldboden | 0,45 | 0,30 | 11 | lose | 0,15 | 0,070 | 0,70 |

Als Magic Formula geschrieben ist die lose Form `C = 1,0`, `E = 0`, `B = 1/tan(a_s)`: `sin(atan(B·x)) = B·x/sqrt(1+(B·x)²)` hat kein Maximum. Asphalt dagegen C über 1.

Weitere Kennzahlen [A]:
- Schräglaufsteife im kleinen Bereich, aus der Tabelle gerechnet: Asphalt trocken `Cα ≈ 21·Fz` je rad, Schotterspur `≈ 4,6·Fz`, loser Splitt `≈ 2,7·Fz`.
- Probe Schotterspur bei Fz = 4 kN: 7° → 1,8 kN, 14° → 2,5 kN, 30° → 3,0 kN (Kraft wächst weiter).
- Seitenkraft baut sich verzögert auf: `τ = Einlauflänge / v` als Filter erster Ordnung.
- Größter gewollter Schwimmwinkel: Asphalt 8°, Schotter 25 bis 40° (Drift bleibt fangbar, weil die Kurve nicht abfällt).
- Ansprechen: Bei Fahrt unter 3 km/h auf Haftreibungsmodell umschalten, sonst kriecht das Auto am Hang.

Fiala für den Fall, dass nur eine Formel gewünscht ist (nur Querkraft, `t = tan α`, `Cα` in N/rad) [B Form, A Werte]:
`|α| < α_s: Fy = -Cα·t + Cα²/(3μFz)·|t|·t - Cα³/(27μ²Fz²)·t³` ; sonst `Fy = -μ·Fz·sign(α)`. Mit Schotter `Cα = 6·Fz`, `μ = 0,65`: α_s = 18°.

### 2.3 Schotterstraße im Spiel [P] + [A]
Aus Luftbildern gemessen: Fahrbahn 5 m, zwei glatte Spuren je 0,9 m (Mitten 1,76 m auseinander), loser Splittgrat 0,4 m in der Mitte, loser Rand 0,4 bis 0,6 m. Das Auto (Spur 1,55 bis 1,57 m) passt in die glatten Spuren.
- Belag je Rad aus dem seitlichen Abstand zur Straßenmitte (eine Karte mit Abstand, Randabstand und Breite) bestimmen: Spur → Zeile „glattgefahren“, Grat und Rand → „loser Splitt“.
- Kommt ein Rad auf den Grat oder Rand: Griff und Rollwiderstand ändern sich plötzlich, das Lenkrad zupft, Steine prasseln im Radkasten.
- Waschbrett stellenweise vor Kurven und an Steigungen: `h(s) = A·sin(2πs/λ)`, λ 0,7 m, A 1 bis 2,5 cm. Anregung `v/λ`; bei etwa 30 bis 40 km/h trifft sie die Eigenfrequenz des Rads (rund 12 Hz) [A]: Griff bricht ein; schneller drübergehen wird ruhiger.
- Spurrillen und Bankett: als Höhe aus der Straßenkarte und dem Materialfeld; Graben 3,5 bis 4 m neben der Mitte ist eine echte Falle.
- Nässe: aus dem Wettermodell (Nässe 0 bis 1) linear zwischen trockener und nasser Zeile mischen. Pfützen zuerst in den Spuren.
- Aufschwimmen nur in Pfützen/Wasserfilm über 3 mm: ab `v_a = 6,36·√230 ≈ 96 km/h` fällt μ auf 0,1; ab 0,8·v_a beginnt der Abfall [A].

## 3. Fahrzeugsysteme in Unreal 5.9

### 3.0 Empfehlung
**Eigenes Raycast-freies Fahrwerk** als reines C++-Modell (wie `SeeKern`), das die Bodenhöhe **direkt aus den Weltdaten rechnet**, mit einem gewöhnlichen Chaos-Starrkörper nur für Karosserie und Zusammenstöße. Kein Chaos Vehicle, keine Modular Vehicles.

### 3.1 Belege aus dem Quelltext (5.9.0)
Wurzel `Engine/Plugins/Experimental/ChaosVehiclesPlugin/Source/ChaosVehicles/` und `Engine/Source/Runtime/Experimental/ChaosVehicles/ChaosVehiclesCore/`.

**Beide Fertigsysteme sind als experimentell gekennzeichnet:** `ChaosVehiclesPlugin.uplugin` (Version 1.0, `IsExperimentalVersion: true`, liegt in 5.9 unter `Plugins/Experimental`), `ChaosModularVehicle.uplugin` (Version 0.1) [Q].

**Chaos Wheeled Vehicle** [Q]
- Reifen ohne Schlupfkurve in Längsrichtung: Antriebs- oder Bremskraft = Moment/Radius, nur auf `Radlast · Reibwert · FrictionMultiplier` gekappt (Reibkreis); ABS und ASR sind ein Kappen auf 98 % davon (`Private/WheelSystem.cpp:81-127, 175-204`).
- Raddrehzahl wird nicht integriert: `Omega += (GroundOmega - Omega + SlipOmega)` (`WheelSystem.cpp`, Ende von `Simulate`), also kein echtes Durchdrehen.
- Querkraft ohne Kurve: `|Schräglaufwinkel| · CorneringStiffness`; der berechnete Begrenzer `ClippedAngle` wird nicht benutzt (`WheelSystem.cpp:157-159`). Mit `LateralSlipGraph` ist eine eigene Kurve (auch ohne Maximum) möglich (`:163`).
- Beim Überschreiten des Reibkreises werden beide Kräfte zusätzlich mit `SideSlipModifier` malgenommen.
- Kein verzögerter Kraftaufbau (Einlauflänge).
- Reibwert kommt aus dem Physikmaterial des Treffers (`ChaosWheeledVehicleMovementComponent.cpp:518-520`).
- Abtastung: Strahl oder Kugel-Sweep auf Kanal `ECC_WorldDynamic` (`:334, :440-498`).
- Braucht Skelettnetz mit Radknochen und Physics-Asset (`AWheeledVehiclePawn`).

**Chaos Modular Vehicle** [Q]+[B]
- Aufbau aus Geometry Collections unter einer Cluster Union, Teile zur Laufzeit trennbar, für Netzwerkspiele ausgelegt [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/chaos-modular-vehicles-overview . Nutzen hier: keiner (kein Zerlegen, keine Replikation).

**Falle bei eigener Bodenkollision** [P]
- Ist die Landschaft nur für `Pawn`, `Visibility`, `Camera`, `PhysicsBody` abgeschaltet, trifft es das Fahrzeug trotzdem: Ein Chaos-Fahrzeug tastet auf `WorldDynamic` und träfe die unverschobene Landschaft **und** die Kacheln.
- Kollisionskacheln liegen nur rund um die Figur (±12 m) und entstehen im Hintergrund. Bei 110 km/h (31 m/s) wäre alle 0,13 s eine neue Reihe zu 7 Kacheln fällig; das ist ein unnötiges Risiko [A].
- Höhe und Verschiebung als reine Funktion (`code/kerne/SeeKern`) kosten rund 0,5 µs je Punkt (gemessen); die Straßenhöhen gehören mit in diese Funktion.

### 3.2 Vergleich
| | Chaos Wheeled | Chaos Modular | eigenes Fahrwerk |
|---|---|---|---|
| Stand in 5.9 | experimentell | experimentell, früh | eigener Code |
| Schotter-Reifen (ohne Maximum, kombinierter Schlupf, Einlauf) | nur quer per Kurve | ähnlich einfach | frei |
| Raddrehzahl, Durchdrehen, Blockieren | angenähert | angenähert | echt |
| Hybrid mit Planetengetriebe | nachgebaut (Motor/Getriebe passen nicht) | wie links | genau |
| Boden ohne Kacheln, 110 km/h | nein (Strahlen) | nein | ja (Rechnung) |
| Test ohne Editor | nein | nein | ja |
| Aufwand | klein, dann viel Nachbiegen | mittel | mittel (rund 800 bis 1 200 Zeilen) [A] |

### 3.3 Bauplan [A]
1. `Auto/FahrKern` (reines C++): Zustand je Rad (Winkeltempo, Federweg, Reifenkraft), Karosserie (Lage, Tempo), Antrieb (1.3), Reifen (2.2), Hilfen (1.5). Eingänge: Pedale, Lenkung, Funktion `Boden(x, y) → Höhe, Normale, Belag, Nässe`.
2. In Unreal: `APawn` mit simulierendem `UStaticMeshComponent` (oder Box) als Karosserie, Masse/Trägheit/Schwerpunkt selbst gesetzt (nicht `^0,75`, siehe `naturwelt-spuren-lose-dinge-stossklang.md` 8.2). Radkräfte mit `AddForceAtPosition` aus `AsyncPhysicsTickComponent` (`ActorComponent.h:989`, `SetAsyncPhysicsTickEnabled`, `:1439`) über `FBodyInstanceAsyncPhysicsTickHandle` (`PrimitiveComponent.h:2358`) [Q].
3. Takt: `bTickPhysicsAsync`, `AsyncFixedTimeStepSize = 1/120` (gilt für das ganze Projekt, also auch für lose Körper, siehe `naturwelt-spuren-lose-dinge-stossklang.md` 8.4); Radrotation und Reifen darin 4-fach unterteilt (480 Hz), halbimplizit, sonst schwingt der Schlupf bei kleinem Tempo.
4. Boden je Rad: 3 Punkte unter der Aufstandsfläche (vorn, Mitte, hinten) und Mittel nehmen: der Reifen schluckt Kanten unter 2 cm. Kein Strahl nötig. Auf Brücken, Stegen und Modellen (kein Gelände) zusätzlich ein Strahl auf `WorldStatic`.
5. Feder: `F = k·x + c·v + Anschlag`, getrennt Druck/Zug; Stabi aus Differenz links/rechts; Federweg-Ende als steife Zusatzfeder.
6. Zusammenstöße: Karosserie-Hülle ohne Räder, Unterboden mit eigener Reibung 0,5; Bäume aus `BaumStaemme` (folgt heute der Figur, 15 m: auf den Fahrer-Pawn umstellen und bei Tempo nach vorn verschieben); Häuser und Felsen mit eigener Kollision.
7. Aussteigen: Pawn-Wechsel, Auto wird bei Stillstand „geparkt“ (Simulation aus).
8. Kein Netzwerk: keine Replikation, keine Vorhersage.

## 4. Staub auf Schotterstraßen

### 4.0 Empfehlung
**Eigene „Staubwolken aus Gauß-Ballen“**: C++ führt je gefahrenem Meter eine Liste von Ballen (Ort, Alter, Größe, Staubmenge), jeder Ballen ist ein der Kamera zugewandtes Viereck, dessen Material die Trübung **analytisch** durch eine Gauß-Kugel rechnet (kein Raymarching). Dazu nah am Heck ein Niagara-System für Wirbel und Steine. Weder Niagara Fluids noch Heterogeneous Volumes als Hauptweg.

### 4.1 Entstehung (belegt)
- Emissionsformel für öffentliche unbefestigte Straßen (US-Umweltbehörde AP-42, 13.2.2, Fassung 11/06): `E = k·(s/12)^a·(S/30)^d / (M/0,5)^c - C`, E in lb je Fahrzeugmeile (1 lb/VMT = 281,9 g/km), s = Feinanteil (Schluff) %, S = Tempo mph, M = Feuchte %. Konstanten für PM30 / PM10: k 6,0 / 1,8; a 1 / 1; c 0,3 / 0,2; d 0,3 / 0,5. Geprüft für s 1,8 bis 35 %, 16 bis 88 km/h, M 0,03 bis 13 % [B] https://www.epa.gov/sites/default/files/2020-10/documents/13.2.2_unpaved_roads.pdf
- Stärkere Tempoabhängigkeit in anderen Messungen: linear (Messfahrzeug TRAKER) bis Potenz 1 bis 1,5 [B] Suchauszüge https://gaftp.epa.gov/Air/nei/ei_conference/EI11/dust/muleski.pdf ; von 48 auf 24 km/h sinkt die PM10-Menge um 30 bis 80 % [B] Feldführer Alaska, Abschnitt 4.1: https://dec.alaska.gov/media/7467/dust-control-field-guide-dot.pdf
- Wolken hinter Fahrzeugen auf Schotter können fast undurchsichtig sein und die Sicht „für mehrere Sekunden oder länger“ ganz nehmen [B] ebenda. Sichtskala Stufe 1 bis 5 mit PM10 von unter 3 500 bis über 57 500 µg/m³ (kaum / gerade sichtbar / sichtbar / deutlich / Überholen unmöglich) [B] ebenda, Tabelle 3.1 (nach Thompson und Visser 2007).
- Binden mit Salz: In Schweden werden Schotterstraßen mit Calciumchlorid, Magnesiumchlorid oder Ligninsulfonat gebunden [B] https://www.trafikverket.se/resa-och-trafik/underhall/sa-skotervi-vagar/sa-skoter-vi-grusvagar/ . Chloride ziehen Wasser aus der Luft, Regen wäscht sie aus; bei hohem Feinanteil wird es nass glatt [B] Feldführer Alaska, Tabelle 4.1.

### 4.2 Sinken und Stehzeit (gerechnet) [A]
Stokes, Dichte 2 650 kg/m³, ruhende Luft:

| Korn µm | Sinken cm/s | Zeit für 3 m |
|---|---|---|
| 5 | 0,2 | 25 min |
| 10 | 0,8 | 6 min |
| 15 | 1,8 | 3 min |
| 30 | 7 | 40 s |
| 75 | 45 (etwas weniger) | 7 s |

Folge: Der grobe Staub (der das meiste Gewicht hat) fällt nach Sekunden bis einer halben Minute aus; die **minutenlang stehende Fahne ist der Feinanteil unter etwa 20 µm**, der sich durch Luftbewegung mehr verdünnt als absetzt.

### 4.3 Spielwerte der Fahne [A]
Alle Zahlen sind Vorschläge; Messwerte zu Höhe und Länge hinter einem Pkw wurden nicht gefunden.

| Größe | trockener Sommertag, Wind 1 m/s | Bemerkung |
|---|---|---|
| Höhe direkt hinter dem Auto | 2 bis 3 m | rund 1,5 bis 2 Autohöhen |
| Höhe nach 10 s / 60 s | 3 bis 4 m / 4 bis 7 m | |
| Breite nach 10 s / 60 s | 6 m / 10 bis 14 m | |
| Länge sichtbar bei 70 km/h | 600 m bis 1,5 km | 30 bis 80 s Fahrt |
| Stehzeit dicht / als Dunst | 20 bis 40 s / 2 bis 4 min | |
| Abdrift | Wind in 2 m Höhe ≈ 0,6 × Wetterwind; im Wald × 0,3 | |
| Sicht durch die frische Wolke | 3 bis 15 m | Trübung 0,2 bis 1 je m |

**Menge je Strecke** (relativ, 1 = trockene glatte Schotterspur bei 50 km/h):
`Q = f_Belag · (v/50)^1,0 · f_nass · f_salz`, unter 12 km/h null.
f_Belag: glatte Spur 1,0; loser Splitt 1,4; Waldweg trocken 0,8; nasser Lehm 0; Asphalt 0,03; Gras 0,1. f_nass = `clamp(1 - Nässe/0,15, 0, 1)` und nach Regen erst nach 2 bis 6 Stunden Sonne wieder voll. f_salz = 0,25 (frisch gebunden) bis 1 (ausgewaschen, unbehandelt); Voreinstellung für die Uferstraße 1, weil dort laut Erfahrung sehr viel Staub stand.
Der Belag je Straße kommt am besten aus den Geodaten.

**Ballenmodell**
- Alle 3 m ein Ballen je Auto (beide Hinterräder zusammen), Start 1,2 m hinter der Achse, Höhe 1 m, σ0 = 0,9 m.
- Wachstum `σ(t) = sqrt(σ0² + 2·K·t)`, K = 0,15 m²/s bei 1 m/s Wind, bis 1,5 bei starkem Wind (etwa `0,15·max(1, Wind)`); senkrecht nur `0,55·σ`.
- Aufsteigen `z(t) = 1,0 + 1,5·(1 - exp(-t/4))` Meter.
- Zwei Anteile: grob 60 % mit τ = 6 s, fein 40 % mit τ = 90 s. Mitteltrübung eines Ballens `τ_m = τ_0·Q·(0,6·e^(-t/6) + 0,4·e^(-t/90))·(σ0/σ(t))²`, τ_0 = 5.
- Nachgerechnet, Deckung beim Blick quer durch die Fahne (Q = 1, Ballen überlappen): 98 % sofort, 86 % nach 3 s, 56 % nach 10 s, 27 % nach 30 s, 15 % nach 1 min, 6 % nach 2 min. Längs der Straße (von hinten, im Rückspiegel) wirkt sie deutlich dichter.
- Ort: `p(t) = p0 + u·t + (Restschwung des Autos 0,25·v·1,5 s·(1 - e^(-t/1,5)))` (die Wolke wird ein Stück mitgerissen).
- Höchstens 1 500 Ballen; ab σ > 6 m je zwei benachbarte zu einem verschmelzen. Die Liste ist klein und kann gespeichert werden.

### 4.4 Licht und Farbe [A]
- Körpereigene Farbe aus dem Schotter der Straße (hellgrau bis beige, Albedo linear etwa 0,45 / 0,40 / 0,33).
- Streuung nach vorn: Henyey-Greenstein g = 0,65 plus 15 % Rückstreuung g = -0,2. **Gegen die Sonne leuchtet die Fahne hell und warm auf, mit der Sonne im Rücken ist sie matter und flacher.** Das ist der stärkste Realismuseffekt.
- Sonnenlicht im Ballen abschwächen: `exp(-τ_Sonne)` aus den Nachbarballen (in C++, je Ballen ein Wert); Unterseite 30 % dunkler; Himmelslicht als Grundhelligkeit.
- Im Waldschatten bleibt die Fahne grau; wo Sonne durch Lücken fällt, helle Streifen (Ballen fragt die Schattenkarte oder C++ schießt je Ballen 1 Strahl zur Sonne).

### 4.5 Technik in Unreal 5.9 im Vergleich
| Weg | Stand in 5.9 | 1 km, minutenlang | Kosten 4K | Spiegel | Urteil |
|---|---|---|---|---|---|
| **Gauß-Ballen, analytisch** | eigener Code | ja | gering bis mittel (Überzeichnung) | ja (normale Transluzenz) | **nehmen** |
| Niagara-Karten mit 6-Wege-Licht | 6-Wege-Licht nicht eingebaut (kein Fund in Engine/Shader) [Q], eigenes Material | ja | mittel bis hoch (Überzeichnung) | ja | für die ersten 3 s |
| Lokale Nebelvolumen | fertig | nur grob | gering | ja, wenn `Fog` an | höchstens für die ferne Restfahne |
| Volumetric Fog mit Niagara-Volumenmaterial | fertig | nein (Vorgabe nur 60 m, `ExponentialHeightFogComponent.cpp:113`) | mittel | braucht Sichtzustand der Aufnahme | gut für „ich fahre in meine eigene Wolke“ |
| Heterogeneous Volumes | laut Epic experimentell | bedingt | hoch, wächst mit Bildfläche | ungeklärt | nicht als Hauptweg |
| Niagara Fluids (Gittersimulation) | Beta (`NiagaraFluids.uplugin`) [Q] | nein | sehr hoch | ungeklärt | nein |

Fallen:
- Lokale Nebelvolumen erscheinen erst ab **10 m** vor der Kamera: `r.LocalFogVolume.GlobalStartDistance = 1000` (cm), höchstens 32 je Bildkachel (`r.LocalFogVolume.TileMaxInstanceCount`) (`Renderer/Private/LocalFogVolumeRendering.cpp:14-85`) [Q].
- Heterogeneous Volumes: Vorgaben `MaxStepCount` 512, `MaxTraceDistance` 300 m (`HeterogeneousVolumes.cpp`) [Q]; Epic nennt sie experimentell, überlappende Volumen können klotzig werden [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/heterogeneous-volumes-in-unreal-engine

**Ballen-Material** (unbeleuchtet, Transluzenz, vormultipliziertes Alpha; Vorschlag, ungetestet)
```
// d = Abstand des Sehstrahls zur Ballenmitte, t_c = Strahlweg bis zum nächsten Punkt, t_s = Szenentiefe entlang des Strahls
tau = tau_m * exp(-d*d / (2*s*s)) * 0.5 * (erf((t_s - t_c)/(1.414*s)) + erf(t_c/(1.414*s)))
tau *= rauschen3d(Weltpunkt/1.5 m + Ballenzufall) * 1.4 + 0.3     // Struktur
a = 1 - exp(-tau)
Farbe = Albedo * (Sonne * T_sonne * phase(cos) + Himmel) ;  Ausgabe = (Farbe*a, a)
```
Damit verschwindet die übliche harte Kante am Boden und am Auto, und man kann durch die Wolke fahren. Flache Ballen: senkrechte Achse vor der Rechnung um 1/0,55 strecken. Von hinten nach vorn sortieren. `erf` durch `tanh(1.2·x)` annähern.
Kosten im Blick halten: `r.SeparateTranslucencyScreenPercentage 50` (`TranslucentRendering.cpp:91`) [Q] halbiert die Auflösung der getrennten Transluzenz; nahe Ballen (Fläche > 1/3 Bild) zusätzlich ausdünnen. Zielbudget 2 ms [A], nicht gemessen. Grobe Abschätzung [A]: 300 sichtbare Ballen mit im Mittel 3 % Bildfläche sind eine 9-fache Überzeichnung; bei halber Transluzenz-Auflösung (rund 2 Mio. Bildpunkte) also etwa 19 Mio. kurze Pixelrechnungen, auf der 5090 voraussichtlich 0,5 bis 1,5 ms. Beim Durchfahren der eigenen Wolke (Ballen bildfüllend) kann es ein Mehrfaches sein.

### 4.6 Was noch dazugehört
Steine prasseln im Radkasten und fliegen 5 bis 15 m nach hinten (Niagara mit Kollision), Staubfilm auf Heck und Heckscheibe wächst mit der Schotterstrecke, Innenraum bei offenem Fenster diesig. Bei Nässe statt Staub Spritzwasser und Schlammspritzer. Andere Ballen leben weiter, wenn das Auto steht: Beim Anhalten holt die eigene Wolke den Wagen ein, falls Rückenwind (ergibt sich aus `u`).

## 5. Rückspiegel

### 5.0 Empfehlung
**Drei `SceneCaptureComponent2D`** mit gespiegelter Augposition, schiefem Ausschnitt und Schnittebene, abwechselnd aufgenommen, mit abgespeckten Anzeigeschaltern. Keine Lumen- oder Raytracing-Spiegel.

### 5.1 Vergleich
| Weg | Staub sichtbar | richtige Ansicht | Kosten | Bemerkung |
|---|---|---|---|---|
| Szenenaufnahme | ja (Transluzenz und Partikel werden gezeichnet) | ja, mit schiefer Projektion | ein weiteres Bild je Spiegel, aber klein | steuerbar |
| zweite Spielansicht (Splitscreen/ViewFamily) | ja | Projektion schwer zu setzen | wie eine Aufnahme oder teurer | Umweg |
| Planar Reflection | ja | exakt | ganze Szene je Spiegelebene, drei Ebenen nötig | zu teuer [A] |
| Lumen-/Raytracing-Spiegelmaterial | unzuverlässig: Transluzenz, Partikel und Volumen sind in den Strahlen nicht oder nur teils vorhanden [A] | exakt | Strahlen nur auf Spiegelfläche, günstig | Raytracing sieht zudem weder Nanite-Verschiebung noch feines Laub |

Forenkonsens zu Fahrzeugspiegeln: Aufnahme ist teuer, weil sie die Szene neu zeichnet; Auflösung klein halten und Unnötiges ausschließen [B] https://forums.unrealengine.com/t/vehicle-mirrors-performance-issues-scenecapture/480436 . Eine Messung für 5.9 liegt nicht vor.

### 5.2 Geometrie des Spiegels [A]
- Spiegelebene mit Punkt `P`, Normale `n`; Auge `E`. Virtuelle Kamera `E' = E - 2·((E-P)·n)·n`.
- Blickrichtung der Aufnahme senkrecht zur Spiegelfläche (`n`), Projektion **schief** durch die vier Spiegelecken (`bUseCustomProjectionMatrix`, `SceneCaptureComponent2D.h:105`), nahe Schnittebene auf den Spiegel (`bEnableClipPlane`, `:132-140`) [Q].
- Im Material die Textur waagrecht spiegeln.
- Gewölbte Außenspiegel: Ausschnitt um Faktor 1,3 (Fahrerseite 1,15) weiten.
- Ohne Kopfbewegung reicht eine feste Matrix je Sitzposition.

### 5.3 Größen, Auflösung, Takt [A]
| Spiegel | Glas etwa | Bildwinkel für den Fahrer | Textur | Takt |
|---|---|---|---|---|
| innen | 24 × 7 cm | 22° breit | 768 × 224 | 30 Hz |
| links außen | 17 × 11 cm | 13° | 384 × 256 | 30 Hz (versetzt) |
| rechts außen | 17 × 11 cm | 9° | 320 × 224 | 15 bis 30 Hz |

Bei 4K und 90° Blickfeld sind es rund 33 Bildpunkte je Grad in Bildmitte; die Texturen decken das ab. Je Bild höchstens **eine** Aufnahme (Reihum mit `bCaptureEveryFrame = false` und `CaptureScene`), aber `bAlwaysPersistRenderingState = true`, sonst gibt es weder zeitliche Glättung noch Volumetric Fog in der Aufnahme (`SceneCaptureComponent.h:131-133`, `VolumetricFog.cpp:1752` braucht `View.ViewState`) [Q]. Spiegel, die nicht im Bild sind (Blickwinkel), gar nicht aufnehmen. In Außenkameras alle Aufnahmen aus.

### 5.4 Abspecken, ohne Straße und Staub zu verfälschen
Einstellungen [A] (Schalternamen aus `Engine/Public/ShowFlagsValues.inl` [Q]):

| Schalter | Wert | Grund |
|---|---|---|
| `LumenReflections`, `LumenGlobalIllumination` (mit `bUseRayTracingIfEnabled = false`) | aus, stattdessen Himmelslicht | größter Brocken; Helligkeit vergleichen |
| `MotionBlur`, `Bloom`, `DepthOfField`, `EyeAdaptation` | aus, Belichtung fest wie Hauptbild | |
| `AmbientOcclusion`, `ContactShadows`, `ScreenSpaceReflections` | aus | im kleinen Bild unsichtbar |
| `InstancedGrass`, `Decals` | aus oder kurze Sichtweite | Bodenstreu ist teuer |
| `Fog`, `VolumetricFog`, `Atmosphere`, `Cloud`, `Particles`, `Translucency`, `DynamicShadows` | **an** | sonst passen Himmel, Ferne und Staub nicht zum Hauptbild |

- `LODDistanceFactor = 2,5`, `MaxViewDistanceOverride = 60 000` (600 m) mit `bFiniteFarPlane`, Baumdichte nicht senken (sonst fällt der Unterschied auf) (`SceneCaptureComponent.h:122-165`) [Q].
- `CaptureSource = SCS_SceneColorHDR` und Tonwert im Hauptbild (`SCS_FinalColorHDR` durchläuft die Farbtafel des Tonemappers und liefert ein flaues, bei ~44 gedeckeltes Bild; berichtigt 29.12.2026, Abgleich `bugs/gaming/unreal-engine.md` Abschn. 13); Helligkeit einmal gegen das Hauptbild abgleichen.
- `bRenderInMainRenderer` hilft **nicht**: gilt nur für Tiefe, Normale, Grundfarbe und unbeleuchtete Farbe („disables lighting and shadows“, `SceneCaptureComponent2D.h:141-144`) [Q].
- Vorhanden und zu prüfen: `bMainViewFamily` (`:175-177`) [Q].
- Auto selbst im Spiegel: Karosserie und Innenraum in `ShowOnly`/`Hidden`-Listen sauber trennen, sonst sieht der Außenspiegel den Fahrerkopf von innen.
- Staubballen: in der Aufnahme dieselben, aber nur die 300 nächsten; Sortierung je Ansicht prüfen.
- Aufnahme schreibt Schattenseiten mit: mit `stat GPU` messen, was sie wirklich kostet. Budget: 2,5 ms für alle Spiegel zusammen [A]; wenn mehr: außen auf 15 Hz.

## 6. Kameras, Tempogefühl, Rallye-Spiele

### 6.1 Belegtes
- Rallye-Spiele bieten Stoßstange, Haube (die meisten Schnellfahrer), mehrere Innenansichten und Verfolger, umschaltbar, mit einstellbarem Blickfeld [B] EA SPORTS WRC Einsteigerhilfe: https://www.ea.com/games/ea-sports-wrc/wrc-24/news/ea-sports-wrc-beginners-guide
- Ein **weiteres Blickfeld erhöht das empfundene Tempo** deutlich, starke Bewegungsunschärfe senkte es in derselben Studie (Verfolgerkamera) [B] Holm, Skovhus, Kraus 2017: https://rd.springer.com/chapter/10.1007/978-3-319-55834-9_14 (Zusammenfassung). Fahrsimulator-Studien sind dazu uneinheitlich.
- Gegen Seekrankheit und Ablenkung: Kamerawackeln, Kopfnicken, Bewegungsunschärfe vermeiden oder abschaltbar machen, Blickfeld und Kameraempfindlichkeit einstellbar [B] Xbox-Richtlinie 117: https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/117

### 6.2 Kameras [A]
Ursprung: Mitte Vorderachse am Boden, x nach vorn, y nach links, z nach oben. Linkslenker.

| Kamera | Lage (m) | Blickfeld waagrecht | Folgeverhalten |
|---|---|---|---|
| Innenraum (Fahrer) | x -1,45, y +0,37, z 1,27 | 78° (60 bis 100 einstellbar) | fest am Aufbau, Maus zum Umschauen ±150°/±45°, Rückkehr nur auf Taste |
| Innen mit Armaturen | x -1,75, y 0, z 1,32 | 70° | fest |
| Haube | x -0,55, y 0, z 1,20 | 80° | fest, Horizont halb stabilisiert |
| Stoßstange | x +0,90, y 0, z 0,55 | 85° | fest |
| Verfolger nah | 5,5 m hinter, 2,2 m hoch, Blick auf 1 m Höhe 3 m vor dem Auto | 70° | Nachlauf 0,15 s, kritisch gedämpft, Richtung zwischen Fahrzeugachse und Fahrtrichtung (60 : 40) |
| Verfolger fern | 9 m, 3,2 m | 65° | wie oben, 0,25 s |
| Straßenrand | feste Punkte alle 80 bis 150 m, 1,6 m hoch, 4 bis 8 m neben der Straße | 35 bis 60° mit Zoom | schwenkt mit, schneidet bei 60 m Abstand |
| Wiederholung | Straßenrand, Drohne (25 m hoch), Radnähe, Innen | – | Schnitt alle 3 bis 6 s, Zeitlupe 25 % bei Sprüngen |

Eine Drohnenansicht passt gut zum Spiel (Figur ist Drohnenpilot) und zeigt die Staubfahne.

### 6.3 Tempogefühl [A]
Wirksamste Mittel zuerst:
1. Nahes im Blickrand: Gras, Steine, Stämme dicht an der Straße, Bodenkörnung bis 2 m vor dem Auto scharf.
2. Klang: Abrollen (Amplitude v^1,5) und Prasseln wachsen mit v, Wind mit v² (im Abgleich zu `unreal-fahrzeug-rallye-realismus.md` 2.4 mit unbelegtem v³: Exponent gegen echte Aufnahmen prüfen; berichtigt 29.12.2026), Steinschläge zufällig.
3. Tiefe Kamera und Blickfeld: `+ 8° · clamp((v - 30)/80, 0, 1)`, über 1 s geglättet.
4. Kopfbewegung aus Beschleunigung: Verschiebung -4 mm je m/s² (höchstens 4 cm), Nicken beim Bremsen bis 1°, Rollen bis 1°; Feder-Dämpfer mit 2 Hz, Dämpfung 0,7.
5. Blick in die Kurve: Gieren der Kamera `0,4 · Schwimmwinkel + 0,25 · Lenkwinkel/36° · 10°`, höchstens 12°.
6. Fahrbahnzittern: 0,1 bis 0,3° bei 10 bis 20 Hz aus der echten Federbewegung, nicht aus Zufall.
7. Bewegungsunschärfe höchstens schwach (abschaltbar: `r.MotionBlurQuality=0`).

**Gegen Seekrankheit** (Schalter in den Einstellungen): Horizont stabil (Rollen und Nicken der Kamera 0 bis 100 %, Vorgabe 50 %), Kopfbewegung aus, Wackeln aus, Blickfeld, fester Punkt in Bildmitte; nie die Kamera langsam pendeln lassen (0,1 bis 0,5 Hz); keine schnellen Blickfeldsprünge; Innenraum bietet einen ruhigen Bezug.

### 6.4 Was Rallye-Spiele an Spielmechanik bieten
| Mechanik | Beleg |
|---|---|
| Beifahreransagen: Stufe 1 (eng) bis 6 (fast gerade), links/rechts, Zusätze „macht zu“, „macht auf“, Kuppe, Bodenwelle, Sprung, Entfernung in Metern, „in“ für Kurvenfolgen; Sonderformen 90°, Haarnadel; Zeitpunkt früher/später; vereinfachte Fassung | [B] EA-Einsteigerhilfe (oben) |
| Keine einheitliche Norm; Aufschrieb entsteht beim Abfahren der Strecke; „nicht schneiden“ als Warnung | [B] https://en.wikipedia.org/wiki/Pacenotes |
| Wertungsprüfungen auf Asphalt, Schotter, Schnee; Zeit entscheidet; Gleichmäßigkeitsprüfungen mit Sollschnitt; Fahrschule mit Zielzeiten; Hilfen abschaltbar | [B] EA-Einsteigerhilfe |
| Strecke verändert sich mit der Startreihenfolge (loser Belag wird freigefahren, Spuren entstehen); Servicepark mit begrenzter Reparaturzeit und Schäden | [B] DiRT Rally 2.0, Entwicklerinterviews, Suchauszüge: https://gamingbolt.com/?p=387890 , https://Www.Wikipedia.org/wiki/Dirt_Rally_2.0 |
| Sehr anspruchsvolle Fahrphysik, eigene Rallyeschule, 36 Strecken | [B] Richard Burns Rally: https://en.wikipedia.org/wiki/Richard_Burns_Rally |

### 6.5 Vorschlag für das Spiel [A]
- **Prüfungen auf echten Wegen** aus dem Straßennetz: eine Schotterprüfung von rund 4 km, eine Waldprüfung von 2 bis 4 km, eine lange von 10 bis 25 km. Jede in beide Richtungen.
- Start mit 5-Sekunden-Ampel, Zwischenzeiten je 1 km, Ziel „fliegend“ mit Ausrollzone; Bestzeit und Geisterwagen (Lage 20-mal je Sekunde speichern); Strafen: Zurücksetzen +10 s, Frühstart +10 s.
- Freies Fahren bleibt der Normalfall: kein Zeitdruck, keine Schäden ohne Wunsch (Schalter).
- **Ansagen aus der Geometrie:** Mittellinie auf 5 m glätten, Radius R je Punkt aus drei Punkten; Klasse: unter 12 m „Haarnadel“, 12 bis 20 „eins“, 20 bis 30 „zwei“, 30 bis 45 „drei“, 45 bis 70 „vier“, 70 bis 120 „fünf“, 120 bis 250 „sechs“, darüber gerade. „macht zu“, wenn der Radius am Ende < 0,75 × Anfang; „lang“ bei mehr als 90° Richtungsänderung. Kuppe, wenn die Steigung auf 20 m um mehr als 6 Prozentpunkte abnimmt; „Sprung“, wenn `v²·Krümmung > g` beim Solltempo. Entfernungen auf 10 m runden, „in“ bei weniger als 30 m.
- Vorlauf: Ansage bei `Abstand = v · 3 s + 10 m` (einstellbar 2 bis 5 s). Beispiel: „links drei, macht zu, in rechts vier über Kuppe, hundert“.
- Sprache: kurze Einzelaufnahmen (Zahlen, Richtungen, Zusätze) aneinanderreihen.
