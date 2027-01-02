# fps-Datenbank: was in großen 3D-Welten wirklich Bilder bringt

**Stand:** 02.01.2027, 08:05 Uhr · 193 Einträge · von selbst erzeugt aus `fps-datenbank.json` (Werkzeug `Werkzeuge/fps-datenbank/fps_db.py`), nicht von Hand ändern.
**Zweck:** Für jede ausprobierte Maßnahme steht hier, wie viele ECHTE Bilder je Sekunde sie brachte, auch wenn es nur eines war oder gar keines. Gemessen nach dem [Leitfaden für fps-Tests](fps-tests-leitfaden.md), ohne Zwischenbilder. Gilt für jede Engine: Die Spalte „Prinzip“ kommt ohne Engine-Begriffe aus.
**Lesehilfe:** Gewinne gelten für die genannte Ausgangslage und addieren sich nicht. Ein Gewinn von 1 fps bei 30 fps ist mehr Arbeit erspart (1,1 ms) als 1 fps bei 90 (0,1 ms).

## Regeln für Einträge
1. Jede Maßnahme, die ausprobiert wurde, kommt hinein, auch Fehlschläge. Sie ersparen dem nächsten Projekt dieselbe Arbeit.
2. Immer echte fps vorher und nachher am selben Ort, dazu Auflösung und Grafikkarte. „einmal“ gemessen heißt vorläufig.
3. Das Bild wird in voller Größe verglichen: gleich, kaum zu sehen, sichtbar.
4. Bei einer neuen Engine zuerst die Prinzipien mit großem Gewinn und gleichem Bild ausprobieren und das Ergebnis als eigenen Eintrag festhalten. So zeigt sich, was übertragbar ist.

## 1. Eingebaut und bestätigt
| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |
|---:|---|---|---:|---|---|---|---|
| 1 | Spiegel | Rückspiegel nur 12-mal je Sekunde aufnehmen und weich überblenden, unsichtbare Gläser gar nicht (Stand) | **+15,6** | 45,5 → 61,1 | kaum | mehrfach | Zweite Kameraansichten in festem, seltenerem Takt zeichnen |
| 184 | Boden | Waldweg im Stand: Platten ab 2 m mit Scharfprüfung, dazu feste Graslage und größere Baumbündel; schlechtestes 1 % rund 45 fps | **+14,4** | 39,6 → 54,0 | gleich | einmal | Platte nur zeigen, wenn sie so fein ist wie angefordert, sonst voll rechnen; Ruhendes nur einmal rechnen |
| 185 | Boden | Fahrt durch den Wald (rund 30 km/h): Platten ab 2 m mit Scharfprüfung; schlechtestes 1 % rund 38 fps | **+13,2** | 36,9 → 50,1 | gleich | einmal | Eine Platte je Bild füllen, jede nur einmal rechnen |
| 43 | Spiegel | Rückspiegel mit 12 Aufnahmen je Sekunde weich überblendet, unsichtbare Gläser gar nicht (Bergfahrt; +6,59 ± 0,54 ms, Karte 25,8 → 19,6 ms) | **+11,3** | 35,9 → 47,2 | kaum | mehrfach | Zweite Kameraansichten in festem, seltenerem Takt zeichnen |
| 2 | Spiegel | Rückspiegel nur 4-mal je Sekunde, dazwischen die letzte Aufnahme auf die Bewegung umrechnen (Stand) | **+8,8** | 36,4 → 45,2 | gleich | mehrfach | Zwischen zwei Aufnahmen das alte Bild verschieben statt neu zu zeichnen |
| 192 | Boden | Bodenplatten ab 2 m, Endstand mit dichtem Waldboden: Fahrt im Wald | **+8,6** | 39,8 → 48,4 | gleichwertig | einmal | Schweren Bodenstoff in Kacheln vorrechnen (Runtime Virtual Texture) ab 2 m |
| 5 | Boden | Dasselbe in Fahrt | **+5,6** | 27,6 → 33,2 | kaum | mehrfach | Echtes Bodenrelief nur nah, fern nur als Bild |
| 186 | Boden | Umsehen im Wald: Platten ab 2 m mit Scharfprüfung, Boden nach 0,1 s scharf; Tiefstwerte durch das Messwerkzeug verfälscht, werden neu gemessen | **+4,7** | 40,0 → 44,7 | gleich | einmal | Fehlt die feine Platte, den Punkt voll rechnen statt grob zeigen: kostet rund 3 fps gegen „grob zeigen“, das Bild bleibt scharf |
| 3 | Spiegel | Dasselbe in Fahrt mit 60 km/h | **+4,2** | 28,5 → 32,7 | gleich | mehrfach | Zwischen zwei Aufnahmen das alte Bild verschieben statt neu zu zeichnen |
| 4 | Boden | Bodenverschiebung (feine Dreiecke) nur noch nah am Spieler (Stand) | **+4,0** | 35,0 → 39,0 | kaum | mehrfach | Echtes Bodenrelief nur nah, fern nur als Bild |
| 7 | Schatten | Sonnenschatten-Auflösung für Nahes um eine halbe Stufe gröber | **+1,6** |  | gleich | mehrfach | Schattenkarten nur so fein wie nötig |
| 8 | Schatten | Weicher Sonnenschatten nach dem neuen Verfahren der Engine (5.9) | **+1,4** |  | gleich | einmal | Neue Schattenverfahren der Engine nach jedem Versionswechsel vergleichen |
| 9 | Boden | Feinheit der Bodendreiecke 3 statt 2 Bildpunkte | **+1,4** |  | kaum | einmal | Dreiecke nicht feiner als mehrere Bildpunkte |
| 170 | Gras | Böenwind aus wandernder Böenkarte statt altem Grasbewegungs-Code, bei 2, 5 und 9 m/s (zwölf Vergleiche, zwölfmal schneller, im Mittel 0,8 ms; Bewegung im Film noch nicht abgenommen) | **+0,8** | 33,7 → 34,5 | gleich | mehrfach | Eine gemeinsame Böenkarte abtasten statt je Halm mehrere Rauschfunktionen zu rechnen |
| 187 | Licht | Spiegelung, Baumwind, Strahlenszene und Tiefenpyramide auf der Nebenschiene der Grafikkarte rechnen (async compute) | **+0,6** | 53,5 → 54,1 | gleich | einmal | Arbeiten, die nicht aufeinander warten, gleichzeitig statt nacheinander |
| 98 | Pflanzen | Große Pflanzen- und Steinbauteile (1–4 km) in kleine Zellen rund um den Spieler aufgeteilt (Bildspeicher 10,5 → 3–5 GB, Videospeicher 22,9 → 19,3 GB, Bildrate gleich) | **+0,0** |  | gleich | einmal | Riesige Sammelgruppen halten alle Texturen in voller Schärfe fest; kleine Zellen sparen stark Grafikspeicher |
| 193 | Pflanzen | Kahle Bikestrecke im Tal mit Wald, Findlingen und Waldboden gefüllt | **−1,3** | 58,1 → 56,8 | deutlich schöner | einmal | Nach dem Sprung an einen neuen Ort mindestens 60 s warten: direkt danach standen 48 statt 57 fps |
| 190 | Pflanzen | Waldboden auf 1.239 ha bisher leerem Wald ergänzt (sechs Orte: 0 bis 5,6 fps weniger) | **−2,2** | 57,3 → 55,1 | deutlich schöner | einmal | Dichter Waldboden hat einen Preis, der je Ort stark schwankt: vor dem Ausrollen an mehreren Orten messen |

## 2. Gemessen und als Einstellung wählbar
| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |
|---:|---|---|---:|---|---|---|---|
| 183 | Boden | Leere Welt, nur Gelände und Boden: Platten ab 2 m, Vorrat 560 MB; Boden samt Gelände noch 3,6 ms Grafikkarte statt 13,7 ms | **+59,2** | 55,0 → 114,2 | gleich | einmal | Ohne Bewuchs zeigt sich der reine Bodenpreis: eine vorberechnete Platte ersetzt die volle Stoffrechnung fast ganz |
| 173 | Boden | Leere Welt, nur Gelände: fertig gemischter Boden aus dem Kachelspeicher ab 4 m (ab 15 m 64,3, ab 8 m 75,8 fps) · MEDIANWERTE mit zu kleinem Plattenvorrat, echter Durchschnitt rund 3 bis 4 fps niedriger | **+37,3** | 55,0 → 92,3 | gleich | einmal | Auf freiem Boden ist die Mischung der größte Posten: einmal je Kachel rechnen statt je Bildpunkt und Bild bringt dort fast zwei Drittel mehr Bilder |
| 62 | Auflösung | Renderauflösung vermutlich 50 % statt 100 % (frühe Einzelmessung einer einzelnen Lage; genaue Stufe unsicher) | **+32,0** | 46,0 → 78,0 | sichtbar | einmal | Weniger Bildpunkte sparen bei füllratenbegrenzten Szenen stark, kosten aber sichtbare Schärfe |
| 105 | Gras | Alte Grasstoffe nach dem Einbruch durch T659 zurückgetauscht (Wald) | **+23,2** | 14,5 → 37,7 | sichtbar | einmal | Bei unerklärtem Einbruch nach einem Bodenumbau zuerst den geteilten Grasstoff isoliert zurücktauschen |
| 68 | Schatten | Sonnenschatten unter dem Horizont (−2°) aus und Mondschatten bei Scheinwerferfahrt ganz aus (nachts, Cockpit) | **+20,0** | 20,0 → 40,0 | kaum | einmal | Unsichtbare oder von stärkeren Lampen überdeckte Schattenquellen abschalten |
| 42 | Auflösung | DLSS „Leistung“ statt voller Auflösung | **+19,4** |  | kaum | einmal | Kleiner rechnen, mit Bildgedächtnis hochrechnen |
| 61 | Auflösung | DLSS „Leistung“ statt voller Auflösung (DLAA; 37 → 55 fps) | **+18,0** | 37,0 → 55,0 | kaum | einmal | Kleiner rechnen, mit Bildgedächtnis hochrechnen |
| 41 | Auflösung | DLSS „Qualität“ statt voller Auflösung | **+13,3** |  | kaum | einmal | Kleiner rechnen, mit Bildgedächtnis hochrechnen |
| 181 | Boden | Straßenrand mit Gras: Platten ab 2 m, Vorrat 560 MB; schlechtestes 1 % von 28 auf 36 fps | **+13,2** | 35,8 → 49,0 | gleich | mehrfach | Mit ausreichendem Vorrat kommt der Gewinn im Durchschnitt voll an |
| 58 | Auflösung | DLSS „Qualität“ statt voller Auflösung (Strecke vom 29.12.2026) | **+13,0** | 26,0 → 39,0 | kaum | einmal | Kleiner rechnen, mit Bildgedächtnis hochrechnen |
| 6 | Auflösung | DLSS „Qualität“ statt voller Auflösung (DLAA) | **+12,0** | 37,0 → 49,0 | kaum | mehrfach | Kleiner rechnen, mit Bildgedächtnis hochrechnen |
| 63 | Ausgabe | Vollbild ohne Rahmen statt exklusivem Vollbild (löste 144-Hz-Taktbindung bei 36,0 fps) | **+11,5** | 36,0 → 47,5 | gleich | einmal | Eine erzwungene Taktbindung bei der Bildausgabe kann echte Bilder je Sekunde ohne Rechenlast deckeln |
| 67 | Schatten | Sonnenschatten unter dem Horizont (−2°) aus und Mondschatten eine Stufe gröber (nachts, Cockpit; Sonne 10 ms + Mond 13–15 ms) | **+11,0** | 20,0 → 31,0 | gleich | einmal | Unsichtbare Schattenquellen unter dem Horizont ganz abschalten und schwaches Nachtlicht gröber beschatten |
| 176 | Boden | Waldweg, doppelt so feine Bodenplatten (1.024 Punkte, Vorrat 256 MB) ab 2 m: BESTWERT. Ab 4 m 41,1, ab 1 m 45,1, ab 0 m 44,6 fps · MEDIANWERTE mit zu kleinem Plattenvorrat, echter Durchschnitt rund 3 bis 4 fps niedriger | **+11,0** | 35,1 → 46,1 | gleich | einmal | Bei Augenhöhe 1,70 m liegt beim Blick nach vorn fast aller sichtbare Boden jenseits von 2 m: näher heranzugehen erfasst keine Fläche mehr und macht das Bild nur weicher |
| 179 | Boden | Vorrat der Bodenplatten von 256 auf rund 560 MB (r.VT.PoolSizeScale 4 auf 9), Platten ab 2 m, Waldweg: Durchschnitt 42,5 auf 45,1 fps, schlechtestes 1 % 21,0 auf 38,7; gegen „ohne Platten“ (34,6) +10,5 fps | **+10,5** | 34,6 → 45,1 | gleich | mehrfach | Ein überbuchter Kachelvorrat füllt auch im Stand ständig nach: kleine Dauerruckler, die der Median verschweigt. Immer Durchschnitt und schlechtestes Prozent ansehen |
| 180 | Boden | Bergland, Gipfel mit weitem Blick: eigener Bodenspeicher, Platten ab 2 m, Füllgrenze 1, Vorrat 560 MB; schlechtestes 1 % rund 49 fps | **+10,5** | 52,5 → 63,0 | gleich | mehrfach | Wo freier Boden das Bild füllt und wenig Bäume stehen, ist der Boden fast die ganze Rechnung: dort bringen Platten mehr als das Doppelte |
| 174 | Boden | Waldweg mit Gras: fertig gemischter Boden aus dem Kachelspeicher schon ab 2 m (ab 3 m 41,9, ab 4 m 39,2 fps; Endkontrolle aus 34,3) · MEDIANWERTE mit zu kleinem Plattenvorrat, echter Durchschnitt rund 3 bis 4 fps niedriger | **+10,3** | 34,6 → 44,9 | gleich | einmal | Der teuerste Boden liegt direkt vor der Kamera und füllt das meiste Bild: je näher die Grenze, desto größer der Gewinn, die Schritte werden nicht kleiner |
| 177 | Boden | Straßenrand mit Gras, feine Bodenplatten ab 2 m (ab 4 m 46,0 fps) · MEDIANWERTE mit zu kleinem Plattenvorrat, echter Durchschnitt rund 3 bis 4 fps niedriger | **+8,3** | 40,2 → 48,5 | gleich | einmal | Auch auf Asphalt zählt die Grenze 2 m; der größte Schritt fällt hier schon bei 4 m an, weil der Vordergrund aus Wiese besteht |
| 71 | Schatten | Lokale Schattenkarten zwei Stufen gröber (Auflösungs-Versatz 2 statt 0/1) bei Lagerfeuer und Scheinwerfern zusammen | **+8,0** | 27,0 → 35,0 | gleich | einmal | Bei mehreren gleichzeitigen Schattenlichtern summiert sich die Ersparnis gröberer Schattenkarten stark |
| 64 | Ausgabe | Latenz-Steuerung im exklusiven Vollbild ausschalten (36,0 → 43,0 bis 46,0 fps) | **+7,0** | 36,0 → 43,0 | gleich | einmal | Ein Eingriff in den Ausgabemodus kann bei Taktbindung Wartezeiten erzeugen statt sie zu senken |
| 169 | Boden | Fertig gemischten Boden aus dem Kachelspeicher ab 4 m, im Stand und beim Umsehen · MEDIANWERTE mit zu kleinem Plattenvorrat, echter Durchschnitt rund 3 bis 4 fps niedriger | **+5,1** | 34,5 → 39,5 | gleich | mehrfach | Je näher die Grenze, desto mehr Bodenpunkte fallen weg; Nahaufnahme prüfen, Kachelauflösung begrenzt die Schärfe vor den Füßen |
| 46 | Spiegel | Rückspiegel auf halben Takt gesenkt (Takt 0,5 statt 1,0; 3 Durchgänge: 43,4/42,0/39,1; schlechteste 5 % unverändert bei 33 fps) | **+4,1** | 37,4 → 41,5 | sichtbar | mehrfach | Selteneres Neuzeichnen zweiter Ansichten spart sofort Rechenzeit, wirkt aber ruckeliger |
| 59 | Auflösung | Sonnenschatten eine halbe Stufe gröber zusätzlich zu DLSS „Qualität“ (gesamt 26 → 42 fps) | **+3,0** | 39,0 → 42,0 | kaum | einmal | Kombination aus kleinerer Rechenauflösung und gröberen Schattenkarten |
| 60 | Auflösung | DLSS „Ausgewogen“ statt DLSS „Qualität“ (gegen volle Auflösung 37 → 52 fps; 1,3 ms Unterschied) | **+3,0** | 49,0 → 52,0 | kaum | einmal | Unterhalb einer gewissen Rechenauflösung bremsen Geometrie und feste Grundlast statt Bildpunkte |
| 69 | Schatten | Lokale Schattenkarten zwei Stufen gröber (Auflösungs-Versatz 2 statt 0/1) am Lagerfeuer | **+2,8** | 48,5 → 51,3 | gleich | einmal | Schattenkarten naher Punktlichter nicht feiner rechnen als sichtbar |
| 70 | Schatten | Lokale Schattenkarten zwei Stufen gröber (Auflösungs-Versatz 2 statt 0/1) bei Nacht am Steuer | **+2,6** | 41,0 → 43,6 | gleich | einmal | Schattenkarten von Fahrzeugscheinwerfern nicht feiner rechnen als sichtbar |
| 72 | Schatten | Neues Weichschatten-Verfahren mit erweitertem Halbschatten (Radius 64, Faktor 600, 32 Proben) statt bisherigem Verfahren | **+2,5** |  | gleich | einmal | Gleich weiche Schatten durch abgestimmte Filtergrenzen günstiger berechnen |
| 128 | Gemischt | Vier Kartenschalter kombiniert: Wolken (−0,31 ms), Strahlen 8×4 (−0,24 ms), Bodenfein (−0,24 ms) u. a. (Bergfahrt 2.200–4.200 m, 50 km/h) | **+1,9** | 52,3 → 54,2 | kaum | einmal | Mehrere kleine Kartenersparnisse addieren sich erst bei grafikkartenbegrenzter Fahrt zu spürbaren Bildern |
| 168 | Boden | Fertig gemischten Boden aus dem Kachelspeicher (Runtime Virtual Texture) ab 8 m statt in jedem Bild neu, im Stand und beim Umsehen | **+1,9** | 34,5 → 36,4 | gleich | mehrfach | Teure Bodenmischung einmal je Kachel rechnen und wiederverwenden; unter dichtem Bewuchs bringt es weniger als auf freiem Boden |
| 114 | Gras | Gras-Verformungsweite 40 m auf altem Gras (Wiese, ein Paar) | **+1,7** | 39,8 → 41,5 | gleich | einmal | Kürzere Reichweiten der Grasbewegung erhöhen den Gewinn, riskieren aber Gras auf nahen Wegen in der Ferne |
| 113 | Gras | Gras-Verformungsweite 60 m auf altem Gras (Wiese, ein Paar) | **+1,4** | 39,5 → 40,9 | gleich | einmal | Bewegung und Bodenanpassung ferner Grashalme sparen |
| 10 | Licht | Indirektes Licht eine Stufe gröber | **+1,2** |  | kaum | einmal | Streulicht in gröberem Raster, Glättung verdeckt es |
| 73 | Schatten | Sonnenschatten-Auflösung für Nahes um halbe Stufe gröber (Versatz 0 statt −0,5; Einzelwert vom 30.12.2026) | **+1,0** |  | kaum | einmal | Schattenkarten nur so fein wie nötig |
| 11 | Nebel | Nebelraster gröber (12/96 statt 8/128) | **+0,6** |  | gleich | einmal | Nebel ist weich, ein grobes Raster genügt |
| 55 | Bäume | Baumbündel zusätzlich zu den vier Kartenschaltern (Bergfahrt 2.200–4.200 m, 50 km/h) | **+0,4** | 54,2 → 54,6 | gleich | einmal | Entlastung des Zeichenfadens bringt erst dann etwas, wenn die Grafikkarte Luft bekommt |
| 111 | Gras | Grasweite auf 100 % eingestellt | **+0,4** |  | nur Messung | einmal | Sichtweitenregler bei Gras beeinflussen die Bildrate je nach Grunddichte leicht |
| 110 | Gras | Grasformel halbiert (T685) gegen Altstoff: Wiese (42,45 → 42,75) | **+0,3** | 42,5 → 42,8 | gleich | einmal | Weniger Rechenbefehle bringen nicht zwingend mehr Bilder je Sekunde, wenn Speicherzugriffe begrenzen |
| 125 | Boden | Nasser Fels Rauheit 0,42–0,66 statt spiegelglatt (bei Regen; realistisch dunkler, Bildrate unverändert) | **+0,0** |  | sichtbar | einmal | Sichtbare Stoffkorrekturen für Regen ohne zusätzliche Texturgriffe bleiben geschwindigkeitsneutral |
| 108 | Gras | Grasformel halbiert (T685) gegen Altstoff: Straße (41,35 → 41,30; bugs 125 nennt abweichend 40,3) | **−0,1** | 41,4 → 41,3 | gleich | einmal | Weniger Rechenbefehle bringen nicht zwingend mehr Bilder je Sekunde, wenn Speicherzugriffe begrenzen |
| 134 | Spiegelung | Hardware-Strahlenverfolgung für Spiegelungen am Waldsee (2 Paare: 50,9 → 50,7 und 47,8 → 47,9 fps; Waldlicht 63 → 60 von 255) | **−0,1** | 49,4 → 49,3 | sichtbar | mehrfach | Tatsächliche Kosten genauerer Spiegelungsverfahren immer messen statt sie vorab als zu teuer zu verwerfen |
| 109 | Gras | Grasformel halbiert (T685) gegen Altstoff: Straße 2 (39,2 → 38,5) | **−0,7** | 39,2 → 38,5 | gleich | einmal | Weniger Rechenbefehle bringen nicht zwingend mehr Bilder je Sekunde, wenn Speicherzugriffe begrenzen |
| 107 | Gras | Grasformel halbiert (T685: 6.536 → 3.146 Befehle, Rasen 35.991 → 16.825) gegen Altstoff: Wald | **−0,9** | 37,5 → 36,6 | gleich | einmal | Weniger Rechenbefehle bringen nicht zwingend mehr Bilder je Sekunde, wenn Speicherzugriffe begrenzen |
| 44 | Spiegel | Außenspiegel im selben 12-Hz-Takt wie den Innenspiegel mitlaufen lassen | **−2,0** |  | kaum | einmal | Jede zusätzliche zweite Kameraansicht kostet eigene Grundlast |
| 65 | Ausgabe | Dreifache Zwischenbilder statt aus im Vollbild (echte Bilder je Sekunde) | **−7,2** | 29,6 → 22,4 | gleich | einmal | Künstliche Zwischenbilder erhöhen die gezeigte Rate, kosten aber echte Grundbilder |

## 3. Vorbereitet, Wirkung noch offen
| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |
|---:|---|---|---:|---|---|---|---|
| 182 | Boden | Umsehen im Wald (Drehung auf der Stelle): Platten ab 2 m, jede Platte nur einmal gerechnet, 1 Platte je Bild; schlechtestes 1 % von 30 auf 37 fps, kein Bild über 33 ms. Nach schneller Drehung kurz unscharf, noch nicht ausgeliefert | offen | 34,9 → 41,3 | gleich | einmal | Beim Drehen müssen neue Platten gefüllt werden: der Durchschnitt steigt stark, einzelne Füll-Bilder bleiben lang |
| 188 | Nebel | Nebelraster gröber (12 Punkte, 96 Schichten statt 8 und 128) | offen | 53,5 → 54,7 | noch nicht verglichen | einmal | Nebel ist weich, sein Raster darf gröber sein als das Bild |
| 29 | Boden | Sammelkarte sagt, wo kein Weg, Stamm oder Wasser ist; Rechenzweige entfallen dort (erwartet rund 1 fps) | offen |  | gleich | einmal | Vorab wissen, wo nichts zu rechnen ist, und es überspringen |
| 84 | Licht | Sparschalter für Lagerfeuer (Reichweite nach Tageshelle, Lichtquelle in Ruhe, Nebelschein am Tag aus, Rauchgrenze, Flimmerweite bis 45 m) | offen |  | gleich | einmal | Lokale Lichter an die Umgebungshelligkeit koppeln und unnötige Neuaufbauten sowie unsichtbaren Nebelschein sparen |
| 100 | Pflanzen | Wiederkehrendes Wind-Böenfeld aus einer kleinen Textur (1020²) statt Formel je Ecke (nur im Trockentest: −31 % Befehle) | offen |  | gleich | einmal | Regelmäßig wiederkehrende Felder aus einer Textur lesen statt je Ecke neu auszurechnen |
| 101 | Pflanzen | Schnittmaske für Bäume nur in Fahrzeugnähe aktiv halten (Weg A) | offen |  | gleich | einmal | Seltene Spezialmasken nur aktivieren, wenn der zugehörige Anlass räumlich nah ist |
| 102 | Pflanzen | Blattkarten als echte Geometrie ausschneiden statt per Lochmaske (Weg B) | offen |  | gleich | einmal | Laub als echte Form statt als Bild mit Löchern spart auf dem langsamen Zeichenweg |
| 126 | Boden | Acht Gruppen toter Rechnungen im Bodenstoff überspringen (tempo35; Trockentest −10 bis −16 % Befehle) | offen |  | gleich | einmal | Zweige überspringen, deren Ergebnis danach mit null multipliziert wird |
| 127 | Boden | Rasenkarte einmal, Inselrelief nur auf der Insel, Kronenkarte einmal (tempo14; Trockentest Texturgriffe 48,1 → 44,2, Befehle −2,7 %, 104.000 Punkte bildgleich) | offen |  | gleich | einmal | Mehrfach gelesene Karten einmal abrufen und ortsfeste Reliefkarten außerhalb ihres Gebiets überspringen |
| 131 | Gemischt | Größere Gruppen beim Verteilen der Zeichenarbeit (32×32 statt 8×8; sol_tempo15) | offen |  | gleich | einmal | Größere Arbeitsgruppen können den Verteilaufwand auf der Grafikkarte leicht senken |
| 137 | Wasser | Bugwelle im Hintergrund in kleine Karte (256²) zeichnen statt Formel je Bildpunkt (Trockentest: 12.091 → 7.840 Befehle) | offen |  | gleich | einmal | Spuren einmal in eine kleine Karte zeichnen statt je Bildpunkt rechnen |
| 159 | Pflanzen | Böenwind: Wind nur bis 6 m, wandernde Böenflecken, stillstehende Büschel überspringen die ganze Windrechnung samt Böenfeld und Windschattenkarte | offen |  | kaum | einmal | Nicht jede Pflanze bewegt sich dauernd. Ein billiger Wert je Pflanze (Entfernung, wandernder Fleck) entscheidet zuerst, ob die teure Bewegung überhaupt gerechnet wird; der bewegte Anteil wächst stetig mit dem Wind. Spart nur den Windteil (hier 42 % der Befehle je Auswertung), nicht das, was je Pflanze fest ist. |
| 160 | Pflanzen | Feste Graslage: alles, was je Pflanze fest ist (Höhe über dem Boden, Größe, verborgen), beim Setzen in die Lage der Pflanze schreiben; im Stoff bleibt nur der Wind; Verschiebung jenseits 6 bis 10 m ganz aus | offen |  | gleich | einmal | Der Übersetzer fasst gleiche Rechnung je Pflanze nicht zusammen: drei Ecken und zwei Bilder kosten genau das Sechsfache. Was je Pflanze fest ist, gehört darum in die Daten der Pflanze, nicht in den Stoff. Erst dann darf eine Entfernungsgrenze die Verschiebung abschalten, ohne dass etwas schwebt. |
| 162 | Boden, Texturen | Normale und AO/Rauheit von zehn Bodenfotos in vier Bildstapel legen (je Auflösung einer): 55 Texturen im Bodenstoff werden 39 | offen |  | gleich | einmal | Ein Shader hat nur eine begrenzte Zahl von Texturplätzen. Gleich große, gleich komprimierte Bilder lassen sich als Stapel unter EINEM Platz führen; der Griff kostet dasselbe, der Videospeicher bleibt gleich, das Bild bitgleich. Das schafft Platz für einen Zwischenspeicher oder Sammelkarten, ohne ein Bild zu streichen. |
| 163 | Boden, Zwischenspeicher | Fertige Bodenoberfläche ab einer einstellbaren Entfernung aus einem Kachelspeicher lesen (Laufzeit-Textur), näher die volle Rechnung; zur Laufzeit umschaltbar | offen |  | kaum | einmal | Ein vielschichtiger Boden wird je Bildpunkt in jedem Bild neu gemischt, obwohl er sich nicht ändert. Rechnet man ihn einmal in Kacheln und liest danach nur noch das Ergebnis, fallen je Bildpunkt fast alle Befehle und Datenkarten-Griffe weg. Veränderliches (Nässe, Spuren) bleibt außerhalb des Speichers. Der Nahbereich entscheidet: In Augenhöhe liegen rund vier Fünftel der Bodenpunkte näher als 15 m. |
| 167 | Boden | Vorzeitige Rücksprünge aus dem Farbknoten nur im Farbdurchgang erlauben (Rasterung 32.705 auf 3.995 Befehle) | offen |  | gleich | einmal | Ein früher Rücksprung in einem gemeinsamen Knoten kann verhindern, dass der Übersetzer unbenutzte Teile in anderen Durchgängen entfernt: jeden Durchgang einzeln zählen, nicht nur die Farbe |

## 4. Obergrenzen: so viel kostet ein ganzer Bereich
Ganz abgeschaltet, nur als Messung. Zeigt, wo sich Arbeit lohnt, nicht, was man bekommt.
| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |
|---:|---|---|---:|---|---|---|---|
| 161 | Boden, Messung | Sockel des Bodens messen: alle 21 Schichten des Bodenstoffs zur Laufzeit abgeschaltet, leere Welt ohne Schatten und ohne indirektes Licht | **+68,4** | 56,7 → 125,1 | nur Messung | mehrfach | Bevor man einen teuren Oberflächen-Shader umbaut, misst man, was die Fläche auch dann kostet, wenn sie fast nichts rechnet: Rastern, Feinteilung, direkte Beleuchtung. Nur der Abstand zwischen vollem Shader und diesem Sockel ist durch Vereinfachen oder Vorrechnen zu holen. |
| 81 | Licht | Lagerfeuer in der Nacht ganz ausgeschaltet (Insellager, Obergrenze, 4,2 ms) | **+16,8** | 55,0 → 71,8 | nur Messung | einmal | Lokale Lichter mit Schatten vervielfachen den Aufwand in dunklen Szenen |
| 138 | Boden | Bodenschicht „Nackter Boden (fester Sockel)“ auf leerer Welt: 3,76 ms | **+15,3** |  | nur Messung | mehrfach | Jeder Bodenstoff hat einen festen Sockel; ihn getrennt messen, bevor man Schichten streicht |
| 13 | Pflanzen | Alles Programmierbare aus: Wind, Blattmasken, Bodenverschiebung (Wald) | **+14,3** | 37,7 → 52,0 | nur Messung | mehrfach | Verformung und Löcher in Stoffen halten die Grafikkarte auf dem langsamen Weg |
| 45 | Spiegel | Alle drei Rückspiegel ganz ausgeschaltet (Obergrenze in Innenansicht, je 3 Durchgänge: 37,8/37,7/36,8 gegen 50,2/49,8/49,4) | **+12,4** | 37,4 → 49,8 | nur Messung | mehrfach | Zweite Kameraansichten verursachen hohe Grundlast und bestimmen die Bildrate stark mit |
| 48 | Spiegel | Drei Cockpit-Spiegel in Fahrt ganz angehalten (Obergrenze) | **+11,0** | 30,0 → 41,0 | nur Messung | einmal | Zweite Kameraansichten kosten auch in Bewegung einen großen Anteil der Bildzeit |
| 85 | Pflanzen | Alles Programmierbare im Stoff aus: Wind, Blattmasken, Bodenverschiebung (Straße) | **+11,0** | 38,0 → 49,0 | nur Messung | einmal | Verformung und Löcher in Stoffen halten die Grafikkarte auf dem langsamen Weg |
| 87 | Pflanzen | Alles Programmierbare im Stoff aus: Wind, Blattmasken, Bodenverschiebung (Weg am See) | **+10,8** | 43,0 → 53,8 | nur Messung | einmal | Verformung und Löcher in Stoffen halten die Grafikkarte auf dem langsamen Weg |
| 139 | Boden | Bodenschicht „Grundboden: die Bodenfotos“ auf leerer Welt: 2,83 ms | **+10,8** |  | nur Messung | mehrfach | Große Bodenfotos sind je Griff am teuersten: wenige Lagen mischen oder das fertige Bild vorrechnen |
| 86 | Pflanzen | Alles Programmierbare im Stoff aus: Wind, Blattmasken, Bodenverschiebung (Wald, Nachtrag 01.01.2027) | **+9,5** | 39,0 → 48,5 | nur Messung | einmal | Verformung und Löcher in Stoffen halten die Grafikkarte auf dem langsamen Weg |
| 88 | Pflanzen | Pflanzenverformung und Blattmasken kombiniert aus (Wald) | **+9,0** | 37,7 → 46,7 | nur Messung | einmal | Erst das Entfernen aller programmierbaren Anteile zugleich schaltet auf den schnellen Zeichenweg um |
| 124 | Boden | Blick senkrecht nach unten, nur Boden ohne Gras und Streu: Straße 2 (11,58 ms) gegen Straße (7,85 ms; Wald 47,1 / Wiese 47,4 fps) | **+8,0** | 43,1 → 51,1 | nur Messung | einmal | Verschiedene Bodenarten brauchen stark unterschiedliche Rechenzeit je Bildpunkt |
| 31 | Boden | Bodenoberfläche nicht färben | **+6,9** |  | nur Messung | mehrfach | Der Bodenstoff füllt am meisten Bildfläche: jeden Rechenschritt darin dreimal prüfen |
| 30 | Gras | Bewegung des Grases aus (Wind und Anpassen an den Boden), Halme bleiben sichtbar | **+6,8** |  | nur Messung | mehrfach | Bewegung naher Pflanzen ist teurer als die Pflanzen selbst; Bewegung je Pflanze statt je Bildpunkt rechnen |
| 80 | Licht | Lagerfeuer am Tag ganz ausgeschaltet (Insellager, Obergrenze, 3,1 ms) | **+6,8** | 43,5 → 50,3 | nur Messung | einmal | Lokale Lichter mit Schatten verursachen auch bei Tageslicht erhebliche Kosten, obwohl sie kaum sichtbar sind |
| 89 | Pflanzen | Ganze Verformung der Pflanzen aus: Bodengräser, Rasen und Streu zusammen (Wald, Nachtrag 01.01.2027) | **+6,5** |  | nur Messung | einmal | Was sich nie ändert, einmal beim Setzen rechnen statt in jedem Bild |
| 153 | Pflanzen | Verschiebung des Bodengrases ganz aus (Obergrenze, Halme bleiben sichtbar) | **+6,5** | 35,6 → 42,1 | nur Messung | mehrfach | Was je Eckpunkt im Stoff verschoben wird, rechnet eine Dreiecks-Engine beim Färben je Bildpunkt für drei Ecken und zwei Bilder, also sechsmal, und zusätzlich beim Formen. Abschalten zeigt die Obergrenze dessen, was ein billigerer Weg holen kann. |
| 120 | Gras | Landschaftsgras ganz ausgeblendet: Straße 2 (T685; Altstoff 39,2 → 44,0) | **+6,0** | 38,5 → 44,5 | nur Messung | einmal | Gras ist teuer: Dichte und Sichtweite zuerst prüfen |
| 49 | Spiegel | Alle Rückspiegel ausgeschaltet (frühere Obergrenzen-Messung vor Kamera-1-Auswertung) | **+5,8** |  | nur Messung | einmal | Zweite Kameraansichten verursachen hohe Grundlast |
| 115 | Gras | Grasverschiebung ganz aus, Halme bleiben (T13, Wald; −3,80 ms, vorher 36,2, zurück 36,4) | **+5,8** | 36,3 → 42,1 | nur Messung | einmal | Bewegung naher Pflanzen kostet mehr als vermutet und sollte je Pflanze statt je Bildpunkt gerechnet werden |
| 32 | Gras | Gras ganz ausgeblendet | **+5,4** |  | nur Messung | mehrfach | Ruhendes Gras ist billiger als der Boden, den es verdeckt |
| 119 | Gras | Landschaftsgras ganz ausgeblendet: Straße (T685; Altstoff 41,4 → 46,9) | **+5,4** | 41,3 → 46,7 | nur Messung | einmal | Gras ist teuer: Dichte und Sichtweite zuerst prüfen |
| 141 | Boden | Bodenschicht „Bodenverschiebung (echte Höhe)“ auf leerer Welt: 1,48 ms | **+5,2** |  | nur Messung | mehrfach | Höhe einmal vorrechnen statt je Eckpunkt aus Formeln |
| 12 | Licht | Lagerfeuer: zwei wandernde Schattenlichter kosten 5 fps; Lichter festhalten | **+5,0** | 40,0 → 45,0 | nur Messung | einmal | Bewegte Lichter mit Schatten vermeiden, jede Bewegung wirft gespeicherte Schatten weg |
| 140 | Boden | Bodenschicht „Wege, Asphalt, Wegrand“ auf leerer Welt: 1,35 ms | **+4,7** |  | nur Messung | mehrfach | Wegkarten nur dort lesen, wo ein Weg liegt; das Nachsehen kostet auch mitten im Wald |
| 118 | Gras | Landschaftsgras ganz ausgeblendet: Wald (T685; Altstoff 37,5 → 41,2) | **+4,6** | 36,6 → 41,2 | nur Messung | einmal | Gras ist teuer: Dichte und Sichtweite zuerst prüfen |
| 14 | Pflanzen | Ganze Verformung der Pflanzen aus (Wind und Bodenanschmiegen) | **+4,5** | 37,7 → 42,2 | nur Messung | mehrfach | Was sich nie ändert, einmal beim Setzen rechnen, nicht in jedem Bild |
| 17 | Gras | Landschaftsgras ganz aus (drei Orte) | **+4,2** |  | nur Messung | mehrfach | Gras ist teuer: Dichte und Sichtweite zuerst prüfen |
| 56 | Bäume | Alle Bäume ausgeblendet (Lichtung; Quelle schreibt gerundet +4,3 statt rechnerisch +4,2) | **+4,2** | 47,5 → 51,7 | nur Messung | einmal | Bäume aus echter Geometrie mit feinen Stufen kosten weniger als vermutet |
| 18 | Schatten | Alle Schatten aus (drei Orte) | **+4,1** |  | nur Messung | mehrfach | Schatten nur dort werfen, wo man sie sieht |
| 116 | Gras | Grasverschiebung ganz aus, Halme bleiben (T14, Wald; Stoffe −1,43 ms, Formen −0,94 ms, Grafikzeit −2,30 ms; hoher Grunddrift) | **+3,7** | 38,9 → 42,6 | nur Messung | einmal | Einzelmessung der Verformungskosten unter starker Grunddrift als groben Anhalt prüfen |
| 90 | Pflanzen | Verformung nur der Bodengräser aus (Wald) | **+3,6** |  | nur Messung | einmal | Bewegungs- und Anpassungsformeln dichter Bodendecker machen den Großteil der Pflanzenkosten aus |
| 123 | Boden | Bodenoberfläche nicht färben (T14, Wald; Stoffe −5,74 ms, Grafikzeit −2,11 ms; hoher Grunddrift) | **+3,3** | 38,9 → 42,2 | nur Messung | einmal | Der Bodenstoff füllt am meisten Bildfläche: jeden Rechenschritt darin dreimal prüfen |
| 33 | Licht | Sonne samt Schatten aus | **+3,2** |  | nur Messung | mehrfach | Direktes Licht und sein Schatten zusammen betrachten |
| 35 | Boden | Feines Bodenrelief aus | **+2,6** |  | nur Messung | mehrfach | Echtes Bodenrelief nur nah, fern nur als Bild |
| 36 | Bäume | Alle Bäume ausgeblendet | **+2,6** |  | nur Messung | mehrfach | Bäume aus echter Geometrie mit feinen Stufen sind billiger als vermutet; ausdünnen lohnt kaum |
| 154 | Pflanzen | Grasverschiebung nur näher als 6 m (harte Grenze der Engine je Pflanze) | **+2,6** |  | sichtbar | einmal | Die Kosten der Verschiebung sitzen beim Färben fast ganz im Nahfeld (große Pflanzen im Bild), beim Formen verteilt bis in die Ferne. Eine Entfernungsgrenze holt darum vor allem das Formen. Ohne fest gesetzte Lage schweben oder versinken die Pflanzen jenseits der Grenze. |
| 117 | Gras | Landschaftsgras ganz ausgeblendet (T14, Wald; Formen −1,89 ms, Stoffe +0,69 ms, Grafikzeit −1,56 ms; hoher Grunddrift) | **+2,4** | 38,9 → 41,3 | nur Messung | einmal | Ohne Gras wird mehr dahinterliegender Boden sichtbar und wieder gefärbt |
| 142 | Boden | Bodenschicht „Säume zwischen den Bewuchsarten“ auf leerer Welt: 0,70 ms | **+2,4** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 166 | Menge | Nur die Hälfte aller Gegenstände sichtbar | **+2,4** | 31,5 → 33,9 | nur Messung | mehrfach | Die Zahl der Gegenstände ist bei Nanite selten der Hauptpreis: erst Oberflächen und Bewegung prüfen, dann ausdünnen |
| 34 | Schatten | Nur die Sonnenschatten aus | **+2,3** |  | nur Messung | mehrfach | Schatten nur dort werfen, wo man sie sieht |
| 94 | Pflanzen | Gras und gestreute Pflanzen zusammen ausgeblendet (Formen −1,90 ms, Stoffe +0,86 ms, Grafikzeit −1,41 ms; hoher Grunddrift) | **+2,2** | 38,9 → 41,1 | nur Messung | einmal | Einzelpreise überlappen stark, weil darunterliegender Boden sichtbar wird |
| 121 | Gras | Landschaftsgras ganz ausgeblendet: Wiese (T685; Altstoff 42,5 → 44,7) | **+2,2** | 42,8 → 45,0 | nur Messung | einmal | Gras ist teuer: Dichte und Sichtweite zuerst prüfen |
| 22 | Bäume | Alle Bäume ausgeblendet (Waldweg) | **+2,1** | 39,4 → 41,5 | nur Messung | einmal | Bäume aus echter Geometrie mit feinen Stufen sind billiger als vermutet; ausdünnen lohnt kaum |
| 143 | Boden | Bodenschicht „Buckel und Stufen (Relief)“ auf leerer Welt: 0,59 ms | **+2,0** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 15 | Boden | Bodenverschiebung ganz aus | **+1,9** | 37,7 → 39,6 | nur Messung | mehrfach | Echtes Bodenrelief nur nah, fern nur als Bild |
| 155 | Pflanzen | Grasverschiebung nur näher als 10 m | **+1,7** |  | sichtbar | einmal | wie bei 6 m; zwischen 6 und 10 m liegen noch 0,64 ms |
| 19 | Himmel | Wolken aus (drei Orte) | **+1,6** |  | nur Messung | mehrfach | Wolken mit weniger Bildpunkten oder seltener rechnen |
| 144 | Boden | Bodenschicht „Ausgefranste Übergänge“ auf leerer Welt: 0,50 ms | **+1,6** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 165 | Licht und Schatten | Nur 75 % statt 100 % der Gegenstände sichtbar: Schattenkosten fallen von 1,9 auf 0,7 ms | **+1,5** | 31,5 → 33,0 | nur Messung | mehrfach | Schattenkosten wachsen nicht gleichmäßig mit der Menge: das letzte Viertel der Gegenstände kostet am meisten. Schattenwurf gezielt dort abschalten, wo man ihn nicht sieht |
| 156 | Pflanzen | Grasverschiebung nur näher als 15 m | **+1,4** |  | sichtbar | einmal | wie bei 6 m |
| 16 | Pflanzen | Alle Blattmasken aus | **+1,3** | 37,7 → 39,0 | nur Messung | mehrfach | Laub als echte Form statt als Bild mit Löchern |
| 145 | Boden | Bodenschicht „Fels“ auf leerer Welt: 0,41 ms | **+1,3** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 146 | Boden | Bodenschicht „Nadelstreu“ auf leerer Welt: 0,40 ms | **+1,3** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 37 | Himmel | Himmel und Atmosphäre aus | **+1,2** |  | nur Messung | mehrfach | Himmel seltener oder kleiner rechnen |
| 91 | Pflanzen | Verformung nur des Rasens aus (Wald) | **+1,2** |  | nur Messung | einmal | Höhen- und Windrechnung je Punkt in nahen Grasflächen gezielt zerlegen |
| 20 | Nebel | Nebel im Raum und Höhennebel aus (je einzeln) | **+1,1** |  | nur Messung | mehrfach | Nebel ist weich, ein grobes Raster genügt |
| 38 | Nebel | Höhennebel aus | **+1,1** |  | nur Messung | mehrfach | Nebel ist weich, ein grobes Raster genügt |
| 92 | Pflanzen | Verformung nur der übrigen Streu aus (Wald) | **+1,1** |  | nur Messung | einmal | Jede Pflanzengruppe einzeln auf den Anteil an der Verformungslast prüfen |
| 147 | Boden | Bodenschicht „Felskanten, Torf, Moor“ auf leerer Welt: 0,29 ms | **+1,0** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 157 | Pflanzen | Grasverschiebung nur näher als 22 m | **+1,0** |  | sichtbar | einmal | wie bei 6 m |
| 39 | Himmel | Wolken aus | **+0,9** |  | nur Messung | mehrfach | Wolken mit weniger Bildpunkten oder seltener rechnen |
| 97 | Pflanzen | Obergrenze: alle Bäume auf festem Zeichenweg (zwei Messungen: +1,1 und +0,6 fps, −0,75 ms Grafikzeit) | **+0,9** |  | nur Messung | mehrfach | Ohne Schnittmasken und Verformung sparen große Baumgruppen nur begrenzt Zeit |
| 148 | Boden | Bodenschicht „Moosfarbe“ auf leerer Welt: 0,28 ms | **+0,9** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 149 | Boden | Bodenschicht „Zeichnung am Stammfuß“ auf leerer Welt: 0,28 ms | **+0,9** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 150 | Boden | Bodenschicht „Erde um die Stämme“ auf leerer Welt: 0,27 ms | **+0,9** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 158 | Pflanzen | Grasverschiebung nur näher als 40 m | **+0,8** |  | sichtbar | einmal | Selbst jenseits von 40 m kostet eine verschobene Pflanze beim Formen noch messbar: Der langsame Rasterweg gilt für jede Pflanze mit Verschiebung, egal wie klein sie im Bild ist. |
| 21 | Spiegelung | Spiegelungen aus (drei Orte) | **+0,7** |  | nur Messung | mehrfach | Spiegelung nur auf Wasser und Glas in voller Güte |
| 151 | Boden | Bodenschicht „Spuren, Pfade, Startinsel, Lager“ auf leerer Welt: 0,23 ms | **+0,7** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 152 | Boden | Bodenschicht „Nässe, Wasserfilm, Gräben, Muster“ auf leerer Welt: 0,03 ms | **+0,1** |  | nur Messung | mehrfach | Bodenschichten einzeln messen, Mittel aus zwei Reihenfolgen; die Zeit der Grafikkarte nehmen |
| 40 | Pflanzen | Sträucher, Steine, Streu, Häuser, Fahrzeuge und Tiere ausgeblendet (je einzeln) | **+0,0** |  | nur Messung | mehrfach | Viele kleine feste Dinge kosten in einer modernen Pipeline fast nichts |
| 133 | Effekte | Tiefen- und Bewegungsunschärfe, Kontaktschatten, Durchscheinen und Partikel einzeln ausgeschaltet (drei Orte, rund 0 fps) | **+0,0** |  | nur Messung | mehrfach | Kleine Nachbearbeitungs- und Partikeleffekte sind in dichten Naturwelten selten der Flaschenhals |
| 93 | Pflanzen | Gestreute Pflanzen ganz ausgeblendet (Stoffe +1,40 ms, Formen +0,94 ms, Grafikzeit +2,11 ms; hoher Grunddrift) | **−2,9** | 38,9 → 36,0 | nur Messung | einmal | Verdeckt eine Schicht teureren Boden, kann ihr Weglassen das Bild sogar verlangsamen |

## 5. Ohne Wirkung oder verworfen
| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |
|---:|---|---|---:|---|---|---|---|
| 106 | Gras | Vorab berechnete Fußwerte je Graspflanze (T653) auf der überteuerten T659-Grasfassung (im heutigen Stand ausgeschaltet) | **+12,0** | 14,3 → 26,3 | gleich | einmal | Feste Ausgangswerte je Instanz lohnen sich vor allem dann, wenn die Formel je Bildpunkt sonst sehr teuer ist |
| 189 | Bäume | Ferne Bäume jenseits der Bewegungsgrenze ohne Skelettmarke führen (gleiches Netz): Gipfel plus 2,1 fps, Tal, Wald und Fahrt ohne Gewinn, kurze Einbrüche eher stärker | **+2,1** | 58,7 → 60,8 | gleich | einmal | Entlastet nur den Rechenfaden; bringt nichts, solange die Grafikkarte bremst |
| 54 | Bäume | Baumbündel zur Entlastung des Zeichenfadens, Stand (Grafikkarte bremst) | **+1,6** | 60,7 → 62,3 | gleich | einmal | Prozessorarbeit zu bündeln steigert die Bildrate nicht, solange die Grafikkarte bremst |
| 24 | Spiegel | Eine gemeinsame Rückansicht für alle Spiegel | **+0,8** |  | sichtbar | einmal | Zweite Kameraansichten kosten vor allem Grundlast, nicht Bildpunkte |
| 47 | Spiegel | Eine gemeinsame Rückansicht für alle drei Spiegel (3 Durchgänge: 39,5/38,9/35,7; schlechteste 5 % von 33 auf 28 fps gefallen) | **+0,6** | 37,4 → 38,0 | sichtbar | mehrfach | Zweite Kameraansichten kosten vor allem Grundlast, nicht Bildpunkte |
| 52 | Bäume | Baumbündel zur Entlastung des Zeichenfadens, Bergfahrt (Skelettteil 4,9 → 2,4 ms, aber Grafikkarte bremst) | **+0,5** | 46,4 → 46,9 | gleich | einmal | Prozessorarbeit zu bündeln steigert die Bildrate nicht, solange die Grafikkarte bremst |
| 57 | Bäume | Anzeigeschalter zum Ausblenden der Bäume genutzt (Messfehler: Bäume blieben sichtbar, 0,4 bis 0,6 fps) | **+0,4** |  | nur Messung | einmal | Ohne Fotobeleg kann eine Messung das falsche Objekt abschalten und wertlos sein |
| 112 | Gras | Gras-Verformungsweite 60 m an vier Orten (T13, neues Gras T685, 2 Läufe: +0,28 und +0,29 fps; 1/4 bzw. 0/4 Orte bestätigt) | **+0,3** |  | gleich | mehrfach | Abschaltweiten erst nach der Vereinfachung des Stoffs erneut messen, weil der Gewinn schrumpfen kann |
| 23 | Pflanzen | Laubmaske der Bäume entfernen (43 Stoffe) | **+0,2** |  | gleich | einmal | Erst messen, dann umbauen |
| 82 | Licht | Sondenraster für indirektes Licht auf 24 statt 32 gestellt (fälschlich als Vergröberung 16 → 24 geplant; gegen Rückkehrwert +0,3/0,0/0,0/0,0; gestörte Scheinwerte +5,44 und +5,85 fps) | **+0,1** |  | gleich | mehrfach | Ausgangswert vor jedem Vergleich zurücklesen und bei Vor-Störungen im Lauf nicht gegen den gestörten Vorwert rechnen |
| 25 | Boden | Neun von zehn Sparvorschlägen für den Bodenstoff (weniger Rechenzeilen) | **+0,0** |  | gleich | mehrfach | Weniger Rechenzeilen heißt nicht weniger Zeit: jede Änderung allein messen |
| 26 | Schatten | Fernen Wald ruhig stellen, damit gespeicherte Schatten halten | **+0,0** |  | gleich | mehrfach | Bei wandernder Sonne helfen gespeicherte Schatten nicht |
| 27 | Pflanzen | Reichweite der Baumbewegung 420, 210 oder 140 m | **+0,0** |  | gleich | mehrfach | Reichweiten zuerst grob testen, oft wirkt nur ganz aus |
| 50 | Spiegel | Spiegel-Qualitätsstufe und Spiegelrand gesenkt (je 3 Paare aus/an; kein belegter Gewinn) | **+0,0** |  | gleich | mehrfach | Kleine Abstriche an einer zweiten Ansicht sparen kaum Grundlast |
| 51 | Spiegel | Kleinere Spiegelauflösung und kürzere Sichtweite im Spiegel | **+0,0** |  | gleich | einmal | Auflösung und Sichtweite ändern die feste Grundlast zusätzlicher Ansichten kaum |
| 74 | Schatten | Sonne anhalten, damit zwischengespeicherte Schatten halten (Stand: 41,2/40,9 gegen 41,1/41,1) | **+0,0** | 41,1 → 41,1 | gleich | mehrfach | Das Festhalten einer einzelnen Störquelle reicht nicht, solange Wind oder Nachschub den Speicher weiter leeren |
| 79 | Schatten | Strahlenradius kürzen, Kanten-Schwelle 1,2 und Skelettwald aus der Strahlenszene (je einzeln) | **+0,0** |  | gleich | einmal | Nicht jeder entfernte oder feine Strahleneintrag trägt messbar zur Bildzeit bei |
| 83 | Licht | Laub-, Indirektes-Licht- und Texturspeicher-Schalter (unter 0,5 ms) | **+0,0** |  | gleich | einmal | Erst Obergrenzen messen, bevor kleine Einzelschalter durchgetestet werden |
| 95 | Pflanzen | Maskenweite 30 m für Bäume (19.190 Bauteile; 3 Paare: 38,5/38,1, 38,3/38,4, 38,2/38,3) | **+0,0** | 38,3 → 38,3 | gleich | mehrfach | Ein zweiter programmierbarer Anteil wie Wind hält den Stoff trotz abgeschalteter Maske auf dem langsamen Weg |
| 99 | Pflanzen | Dichte des Nachwuchses, Jungbäume und Böenumkreis verändert (je einzeln, unter ±0,3 fps) | **+0,0** |  | gleich | einmal | Kleine Mengenanpassungen bei kaum ins Gewicht fallenden Gruppen verpuffen |
| 122 | Gras | Kürzeres Gras (4K, Strecke vom 29.12.2026) | **+0,0** |  | gleich | einmal | Kleinere Halme allein senken die Grundlast des dichten Grasbewuchses nicht merklich |
| 129 | Gemischt | Wolken-, Strahlen- und Bodenfein-Schalter im Stand am Berg (Grafikzeit −0,93 ± 0,06 ms, aber Zeichenfaden bremst mit 14,7 gegen 13,2 ms) | **+0,0** |  | gleich | einmal | Ersparnisse auf der Grafikkarte bringen keine Bilder je Sekunde, solange der Zeichenfaden bremst |
| 130 | Gemischt | Vier weitere Schalter einzeln (Maske, Winzling, Laubspiegel, WolkenSpiegel) im Stand am Berg (rund 0 ms) | **+0,0** |  | gleich | einmal | Kleinschalter ohne spürbare Auswirkung früh aussortieren |
| 132 | Himmel | Zahl der Wolkenproben von 4 auf 3 gesenkt (unter ±0,3 fps) | **+0,0** |  | gleich | einmal | Wenigere Abtastschritte bei schon sparsam eingestellten Wolken lohnen kaum |
| 135 | Spiellogik | Tiermenge auf 0,7 statt 1,0 gesenkt (unter ±0,3 fps) | **+0,0** |  | gleich | einmal | Spielfiguren zu reduzieren hilft nicht, solange die Grafikkarte die Bildzeit begrenzt |
| 164 | Boden, Überlagerung | Grenze auf die drei oder vier stärksten Bodenfotos je Stelle (geprüft, nicht gebaut) | **+0,0** |  | nur Messung | einmal | Wenn viele Schichten sich an einer Stelle überlagern, liegt es nahe, nur die stärksten zu rechnen. Zählt man vorher je Bildpunkt, zeigt sich, ob das lohnt: Hier sind im Mittel nur 2,6 Fotos aktiv; teuer ist das Nachsehen in 12 bis 13 Datenkarten, nicht die Zahl der Fotos. |
| 171 | Schatten | Acht Feinregler der virtuellen Schatten (Projektion nebenher, Projektion 75 Prozent, ohne Verschiebung, ohne Grobseiten, 8 Strahlen, Empfängermaske, HZB vorab, gröbere Schattenform) | **+0,0** | 34,5 → 34,5 | gleich | mehrfach | Ist die Schattenzeit an die Zahl der schattenwerfenden Bäume gebunden, bringen Schärfe- und Strahlenregler nichts; Projektion nebenher war sogar 0,4 ms langsamer |
| 172 | Licht | Laub ohne Spiegelstrahlen, Strahlenwelt 150 statt 300 m, Rückmeldung der Strahlen, Spiegelung nebenher | **+0,0** | 34,6 → 34,7 | gleich | mehrfach | Im dichten Wald sind Spiegelungen ein kleiner Posten; erst Posten messen, dann Regler suchen |
| 175 | Schatten | Waldweg: ferne Baumgruppen werfen ab 500, 250, 120 oder 60 m keinen Schatten (nur ganze Zellen von rund 2 km abschaltbar, deshalb untere Grenze) | **+0,0** | 34,6 → 34,5 | nur Messung | einmal | Schattenweite je Bauteil greift nicht, wenn Bäume in riesigen Zellen zusammengefasst sind; erst nachzählen, wie viele Bauteile die Grenze wirklich trifft |
| 178 | Bäume | Bäume samt Schatten jenseits von 60 oder 90 m stillstellen (Menüzeile „Bäume bewegen sich bis“): Straße 51,8 gegen 52,4 und 53,5, Seeufer 53,8 gegen 54,2 und 54,0 fps | **+0,0** | 51,8 → 52,4 | gleich | mehrfach | Erst nachzählen, was sich überhaupt noch bewegt: Jenseits von 60 m waren es nur 3.167 von 1,64 Mio. Bäumen, die übrigen ruhten längst über die Bildgröße |
| 75 | Schatten | Sonne anhalten, damit zwischengespeicherte Schatten halten (Fahrt 60 km/h, je 3: 33,2/32,8/33,2 gegen 34,9/30,8/33,2) | **−0,1** | 33,1 → 33,0 | gleich | mehrfach | Das Festhalten einer einzelnen Störquelle reicht nicht, solange Wind oder Bewegung den Speicher weiter leeren |
| 76 | Schatten | Windbewegung im Sonnenschatten abschalten — Fehlkonfiguration als vermeintlicher Abstand (Schalter 0 gegen 100/2000/5000, Stand: 40,6/40,6 gegen 40,4/40,8 · 40,7/40,9 · 40,9/39,2) | **−0,1** | 40,6 → 40,5 | gleich | mehrfach | Vor einer Messreihe die Bedeutung jedes Schalters im Quelltext und seine Wirkung am Zielposten prüfen |
| 191 | Boden | Bodenplatten ab 2 m in einer Kleinstadt mit leichtem Bodenstoff (9.554 statt 92.025 Shaderbefehle), der Zeichenfaden bremst | **−0,2** | 75,8 → 75,6 | am Steilhang schlechter | einmal | Bodenplatten lohnen nur bei einem schweren Bodenstoff und wenn die Grafikkarte bremst; die Normale muss in Weltrichtung in die Platte |
| 96 | Pflanzen | Maskenweite 30 m für Bäume an vier Orten (2 Läufe: −0,51 und −0,05 fps; 0/4 Orte bestätigt, extreme Unruhe 9,5–13,0 fps danach) | **−0,3** |  | gleich | mehrfach | Einzelumstellungen im laufenden Betrieb können starke Nachwirkungen erzeugen und unbestätigte Werte liefern |
| 53 | Bäume | Baumbündel zur Entlastung des Zeichenfadens, Insel (Grafikkarte bremst) | **−0,4** | 52,1 → 51,7 | gleich | einmal | Prozessorarbeit zu bündeln steigert die Bildrate nicht, solange die Grafikkarte bremst |
| 77 | Schatten | Windbewegung im Sonnenschatten abschalten — Fehlkonfiguration (Schalter 0 gegen 2000, Fahrt 60 km/h, je 3: 34,2/31,1/32,4 gegen 32,3/32,1/30,8) | **−0,9** | 32,6 → 31,7 | gleich | mehrfach | Vor einer Messreihe die Bedeutung jedes Schalters im Quelltext und seine Wirkung am Zielposten prüfen |
| 136 | Wasser | Bugwelle als Formel je Bildpunkt im Wasser bei 1 m/s | **−2,7** |  | kaum | einmal | Spuren einmal in eine kleine Karte zeichnen statt je Bildpunkt rechnen |
| 104 | Gras | Weichere Bodenübergänge mit überteuerter Bodenformel in jedem Grashalm (Wiese, Regression T659) | **−3,4** | 42,9 → 39,5 | sichtbar | einmal | Teure geteilte Formeln fallen besonders in dichten Verdeckungsgebieten drastisch auf |
| 28 | Wasser | Bugwelle als Formel je Bildpunkt im Wasser (bei 2 m/s) | **−8,5** |  | kaum | einmal | Spuren einmal in eine kleine Karte zeichnen statt je Bildpunkt rechnen |
| 66 | Ausgabe | Strahlenverfolgung im laufenden Spiel aus- und wieder einschalten (Fehler bis Neustart) | **−17,0** | 35,0 → 18,0 | gleich | einmal | Bestimmte Grafikpfade im laufenden Betrieb umzuschalten kann die Bildrate bis zum Neustart halbieren |
| 103 | Gras | Weichere Bodenübergänge mit überteuerter Bodenformel in jedem Grashalm (Wald, Regression T659; 6.536 → 12.465 Befehle) | **−23,0** | 37,5 → 14,5 | sichtbar | einmal | Eine geteilte Bodenformel schlägt in jedem Grashalm mehrfach durch und kann die Bildrate halbieren |
| 78 | Schatten | Schatten-Verformungsschalter je Spiegelaufnahme umstellen (löst vollständigen Neuaufbau der ganzen Welt aus; 0,3 bis 1 fps) | **−44,5** | 45,0 → 0,5 | nur Messung | einmal | Globale Schalter mit teurem Neuaufbau nie pro Bild oder pro Zweitansicht umschalten |

## 6. Messumgebungen
- **Unreal 5.9 Nanite:** Wald, 4K DLAA, RTX 5090
- **Unreal Engine 5.9:** Wald, 4K DLAA, RTX 5090, leere Welt (nur Gelände), Messung der Leitung boden699 treppe_r1
- **Unreal Engine 5.9:** ohne Spiel: 2.300 Weltpunkte am echten Shader-Zwischencode gezählt (Wald, Wiese, zwei Straßen, Westkarte zufällig)
- **Unreal Engine 5.9:** ohne Spiel: echter Shader-Zwischencode auf dem Prozessor, 840 Weltpunkte x 12 Ausgabewerte bitgleich, jede Lage mit eigener Prüffarbe; Wirkung im Spiel offen
- **Unreal Engine 5.9:** ohne Spiel: echter Shader-Zwischencode auf dem Prozessor; im Spiel ungeprüft
- **Unreal Engine 5.9.0:** 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder, echter Durchschnitt
- **Unreal Engine 5.9.0:** 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder, echter Durchschnitt über je 7 s im Stand
- **Unreal Engine 5.9.0:** 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder, echter Durchschnitt, Blender nebenher
- **Unreal Engine 5.9.0:** leere Geländewelt ohne Bewuchs, 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder, echter Durchschnitt
- **Unreal Engine 5.9.0:** leere Welt, nur Gelände, 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder
- **Unreal Engine 5.9.0:** nur das Gelände sichtbar, Wald, 4K mit DLAA, RTX 5090, ungepackte Fassung, Grundwert 56,6 fps
- **Unreal Engine 5.9.0:** offene Waldwelt mit vollem Gras, 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder
- **Unreal Engine 5.9.0:** offene Waldwelt mit vollem Gras, 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder, Bodenplatten ab 2 m
- **Unreal Engine 5.9.0:** offene Waldwelt mit vollem Gras, 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder, Durchschnitt
- **Unreal Engine 5.9.0:** offene Waldwelt mit vollem Gras, 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder, echter Durchschnitt
- **Unreal Engine 5.9.0:** offene Waldwelt, 144-Hz-Bildschirm, 4K, RTX 5090, ungepackte Fassung (30.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, 1920 × 1080, mit Fernansicht, RTX 5090, ungepackte Fassung (30.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, 4K mit DLAA, RTX 5090, ungepackte Fassung (fps_vor_sol / fps_sol)
- **Unreal Engine 5.9.0:** offene Waldwelt, 4K mit DLAA, RTX 5090, ungepackte Fassung, 15:30 Uhr
- **Unreal Engine 5.9.0:** offene Waldwelt, 4K mit DLAA, RTX 5090, ungepackte Fassung, starke Grunddrift 27,29 → 23,02 ms (T14)
- **Unreal Engine 5.9.0:** offene Waldwelt, 4K mit DLAA, RTX 5090, ungepackte Fassung, vier feste Orte (T13)
- **Unreal Engine 5.9.0:** offene Waldwelt, 4K ohne Zwischenbilder, Fahrt, RTX 5090, ungepackte Fassung (29.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, 4K ohne Zwischenbilder, RTX 5090, ungepackte Fassung (29.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, 4K, RTX 5090, ungepackte Fassung (frühe Einzelmessung)
- **Unreal Engine 5.9.0:** offene Waldwelt, 4K, Vollbild, RTX 5090, ungepackte Fassung (30.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Bergfahrt 50 km/h, RTX 5090, ungepackte Fassung (tempo13, 30.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Bergfahrt, RTX 5090, ungepackte Fassung (Auflösung in Quellen widersprüchlich: 1920 × 1080 bzw. 4K mit DLAA)
- **Unreal Engine 5.9.0:** offene Waldwelt, Bergfahrt, RTX 5090, ungepackte Fassung (tempo12, 30.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Fahrzeug-Innenansicht (Kamera 1), Stand, 4K, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, Insellager am Lagerfeuer, 4K, RTX 5090, ungepackte Fassung (T668)
- **Unreal Engine 5.9.0:** offene Waldwelt, Inselstrecke, RTX 5090, ungepackte Fassung (tempo12, 30.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Messort, 4K ohne Zwischenbilder, RTX 5090, ungepackte Fassung (31.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Messort, Fahrt 60 km/h, 4K ohne Zwischenbilder, RTX 5090, ungepackte Fassung (31.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Nacht am Steuer, 4K, RTX 5090, ungepackte Fassung (31.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Nacht mit Lagerfeuer und Scheinwerfern, 4K, RTX 5090, ungepackte Fassung (31.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Nacht mit Scheinwerfern, Cockpit, 4K ohne Zwischenbilder, RTX 5090, ungepackte Fassung (29.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Nacht, Cockpit, 4K ohne Zwischenbilder, RTX 5090, ungepackte Fassung (29.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Stand am Berg, 68 fps, RTX 5090, ungepackte Fassung (tempo13, 30.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Stand, RTX 5090, ungepackte Fassung (tempo12, 30.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, Straße, 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, Wald, 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, Waldsee, 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, Weg am See, 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, Wiese am Seeufer, altes Gras, 4K mit DLAA, RTX 5090
- **Unreal Engine 5.9.0:** offene Waldwelt, Wiese, 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, am Lagerfeuer, 4K, RTX 5090, ungepackte Fassung (31.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, drei Orte (Straße 38, Wald 39, Weg am See 43 fps), 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, rund 1,7 Mio. Bäume, 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, rund 1,7 Mio. Bäume, 4K mit DLAA, RTX 5090, ungepackte Fassung (30.12.2026)
- **Unreal Engine 5.9.0:** offene Waldwelt, rund 1,7 Mio. Bäume, Nachmittag 15:30 Uhr, heiter, 4K mit DLAA, RTX 5090, ungepackte Fassung, Grundwert 35,6 fps; abwechselnd gemessen (T699)
- **Unreal Engine 5.9.0:** offene Waldwelt, rund 1,7 Mio. Bäume, laufende Tageszeit, 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offene Waldwelt, überteuerte Grasfassung T659, 4K mit DLAA, RTX 5090, ungepackte Fassung
- **Unreal Engine 5.9.0:** offenes Bergland, 4K mit DLAA, RTX 5090, ungepackte Fassung, ohne Zwischenbilder, echter Durchschnitt
