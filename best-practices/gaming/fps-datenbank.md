# fps-Datenbank: was in großen 3D-Welten wirklich Bilder bringt

**Stand:** 01.01.2027, 14:49 Uhr · 42 Einträge · von selbst erzeugt aus `fps-datenbank.json` (Werkzeug `Werkzeuge/fps-datenbank/fps_db.py`), nicht von Hand ändern.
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
| 2 | Spiegel | Rückspiegel nur 4-mal je Sekunde, dazwischen die letzte Aufnahme auf die Bewegung umrechnen (Stand) | **+8,8** | 36,4 → 45,2 | gleich | mehrfach | Zwischen zwei Aufnahmen das alte Bild verschieben statt neu zu zeichnen |
| 5 | Boden | Dasselbe in Fahrt | **+5,6** | 27,6 → 33,2 | kaum | mehrfach | Echtes Bodenrelief nur nah, fern nur als Bild |
| 3 | Spiegel | Dasselbe in Fahrt mit 60 km/h | **+4,2** | 28,5 → 32,7 | gleich | mehrfach | Zwischen zwei Aufnahmen das alte Bild verschieben statt neu zu zeichnen |
| 4 | Boden | Bodenverschiebung (feine Dreiecke) nur noch nah am Spieler (Stand) | **+4,0** | 35,0 → 39,0 | kaum | mehrfach | Echtes Bodenrelief nur nah, fern nur als Bild |
| 7 | Schatten | Sonnenschatten-Auflösung für Nahes um eine halbe Stufe gröber | **+1,6** |  | gleich | mehrfach | Schattenkarten nur so fein wie nötig |
| 8 | Schatten | Weicher Sonnenschatten nach dem neuen Verfahren der Engine (5.9) | **+1,4** |  | gleich | einmal | Neue Schattenverfahren der Engine nach jedem Versionswechsel vergleichen |
| 9 | Boden | Feinheit der Bodendreiecke 3 statt 2 Bildpunkte | **+1,4** |  | kaum | einmal | Dreiecke nicht feiner als mehrere Bildpunkte |

## 2. Gemessen und als Einstellung wählbar
| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |
|---:|---|---|---:|---|---|---|---|
| 42 | Auflösung | DLSS „Leistung“ statt voller Auflösung | **+19,4** |  | kaum | einmal | Kleiner rechnen, mit Bildgedächtnis hochrechnen |
| 41 | Auflösung | DLSS „Qualität“ statt voller Auflösung | **+13,3** |  | kaum | einmal | Kleiner rechnen, mit Bildgedächtnis hochrechnen |
| 6 | Auflösung | DLSS „Qualität“ statt voller Auflösung (DLAA) | **+12,0** | 37,0 → 49,0 | kaum | mehrfach | Kleiner rechnen, mit Bildgedächtnis hochrechnen |
| 10 | Licht | Indirektes Licht eine Stufe gröber | **+1,2** |  | kaum | einmal | Streulicht in gröberem Raster, Glättung verdeckt es |
| 11 | Nebel | Nebelraster gröber (12/96 statt 8/128) | **+0,6** |  | gleich | einmal | Nebel ist weich, ein grobes Raster genügt |

## 3. Vorbereitet, Wirkung noch offen
| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |
|---:|---|---|---:|---|---|---|---|
| 29 | Boden | Sammelkarte sagt, wo kein Weg, Stamm oder Wasser ist; Rechenzweige entfallen dort (erwartet rund 1 fps) | offen |  | gleich | einmal | Vorab wissen, wo nichts zu rechnen ist, und es überspringen |

## 4. Obergrenzen: so viel kostet ein ganzer Bereich
Ganz abgeschaltet, nur als Messung. Zeigt, wo sich Arbeit lohnt, nicht, was man bekommt.
| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |
|---:|---|---|---:|---|---|---|---|
| 13 | Pflanzen | Alles Programmierbare aus: Wind, Blattmasken, Bodenverschiebung (Wald) | **+14,3** | 37,7 → 52,0 | nur Messung | mehrfach | Verformung und Löcher in Stoffen halten die Grafikkarte auf dem langsamen Weg |
| 31 | Boden | Bodenoberfläche nicht färben | **+6,9** |  | nur Messung | mehrfach | Der Bodenstoff füllt am meisten Bildfläche: jeden Rechenschritt darin dreimal prüfen |
| 30 | Gras | Bewegung des Grases aus (Wind und Anpassen an den Boden), Halme bleiben sichtbar | **+6,8** |  | nur Messung | mehrfach | Bewegung naher Pflanzen ist teurer als die Pflanzen selbst; Bewegung je Pflanze statt je Bildpunkt rechnen |
| 32 | Gras | Gras ganz ausgeblendet | **+5,4** |  | nur Messung | mehrfach | Ruhendes Gras ist billiger als der Boden, den es verdeckt |
| 12 | Licht | Lagerfeuer: zwei wandernde Schattenlichter kosten 5 fps; Lichter festhalten | **+5,0** | 40,0 → 45,0 | nur Messung | einmal | Bewegte Lichter mit Schatten vermeiden, jede Bewegung wirft gespeicherte Schatten weg |
| 14 | Pflanzen | Ganze Verformung der Pflanzen aus (Wind und Bodenanschmiegen) | **+4,5** | 37,7 → 42,2 | nur Messung | mehrfach | Was sich nie ändert, einmal beim Setzen rechnen, nicht in jedem Bild |
| 17 | Gras | Landschaftsgras ganz aus (drei Orte) | **+4,2** |  | nur Messung | mehrfach | Gras ist teuer: Dichte und Sichtweite zuerst prüfen |
| 18 | Schatten | Alle Schatten aus (drei Orte) | **+4,1** |  | nur Messung | mehrfach | Schatten nur dort werfen, wo man sie sieht |
| 33 | Licht | Sonne samt Schatten aus | **+3,2** |  | nur Messung | mehrfach | Direktes Licht und sein Schatten zusammen betrachten |
| 35 | Boden | Feines Bodenrelief aus | **+2,6** |  | nur Messung | mehrfach | Echtes Bodenrelief nur nah, fern nur als Bild |
| 36 | Bäume | Alle Bäume ausgeblendet | **+2,6** |  | nur Messung | mehrfach | Bäume aus echter Geometrie mit feinen Stufen sind billiger als vermutet; ausdünnen lohnt kaum |
| 34 | Schatten | Nur die Sonnenschatten aus | **+2,3** |  | nur Messung | mehrfach | Schatten nur dort werfen, wo man sie sieht |
| 22 | Bäume | Alle Bäume ausgeblendet (Waldweg) | **+2,1** | 39,4 → 41,5 | nur Messung | einmal | Bäume aus echter Geometrie mit feinen Stufen sind billiger als vermutet; ausdünnen lohnt kaum |
| 15 | Boden | Bodenverschiebung ganz aus | **+1,9** | 37,7 → 39,6 | nur Messung | mehrfach | Echtes Bodenrelief nur nah, fern nur als Bild |
| 19 | Himmel | Wolken aus (drei Orte) | **+1,6** |  | nur Messung | mehrfach | Wolken mit weniger Bildpunkten oder seltener rechnen |
| 16 | Pflanzen | Alle Blattmasken aus | **+1,3** | 37,7 → 39,0 | nur Messung | mehrfach | Laub als echte Form statt als Bild mit Löchern |
| 37 | Himmel | Himmel und Atmosphäre aus | **+1,2** |  | nur Messung | mehrfach | Himmel seltener oder kleiner rechnen |
| 20 | Nebel | Nebel im Raum und Höhennebel aus (je einzeln) | **+1,1** |  | nur Messung | mehrfach | Nebel ist weich, ein grobes Raster genügt |
| 38 | Nebel | Höhennebel aus | **+1,1** |  | nur Messung | mehrfach | Nebel ist weich, ein grobes Raster genügt |
| 39 | Himmel | Wolken aus | **+0,9** |  | nur Messung | mehrfach | Wolken mit weniger Bildpunkten oder seltener rechnen |
| 21 | Spiegelung | Spiegelungen aus (drei Orte) | **+0,7** |  | nur Messung | mehrfach | Spiegelung nur auf Wasser und Glas in voller Güte |
| 40 | Pflanzen | Sträucher, Steine, Streu, Häuser, Fahrzeuge und Tiere ausgeblendet (je einzeln) | **+0,0** |  | nur Messung | mehrfach | Viele kleine feste Dinge kosten in einer modernen Pipeline fast nichts |

## 5. Ohne Wirkung oder verworfen
| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |
|---:|---|---|---:|---|---|---|---|
| 24 | Spiegel | Eine gemeinsame Rückansicht für alle Spiegel | **+0,8** |  | sichtbar | einmal | Zweite Kameraansichten kosten vor allem Grundlast, nicht Bildpunkte |
| 23 | Pflanzen | Laubmaske der Bäume entfernen (43 Stoffe) | **+0,2** |  | gleich | einmal | Erst messen, dann umbauen |
| 25 | Boden | Neun von zehn Sparvorschlägen für den Bodenstoff (weniger Rechenzeilen) | **+0,0** |  | gleich | mehrfach | Weniger Rechenzeilen heißt nicht weniger Zeit: jede Änderung allein messen |
| 26 | Schatten | Fernen Wald ruhig stellen, damit gespeicherte Schatten halten | **+0,0** |  | gleich | mehrfach | Bei wandernder Sonne helfen gespeicherte Schatten nicht |
| 27 | Pflanzen | Reichweite der Baumbewegung 420, 210 oder 140 m | **+0,0** |  | gleich | mehrfach | Reichweiten zuerst grob testen, oft wirkt nur ganz aus |
| 28 | Wasser | Bugwelle als Formel je Bildpunkt im Wasser (bei 2 m/s) | **−8,5** |  | kaum | einmal | Spuren einmal in eine kleine Karte zeichnen statt je Bildpunkt rechnen |

## 6. Messumgebungen
- **Unreal Engine 5.9.0:** offene Waldwelt, rund 1,7 Mio. Bäume, Nachmittag 15:30 Uhr, heiter, 4K mit DLAA, RTX 5090, ungepackte Fassung, Grundwert 35,6 fps; abwechselnd gemessen (T699)
- **Unreal Engine 5.9.0:** offene Waldwelt, rund 1,7 Mio. Bäume, laufende Tageszeit, 4K mit DLAA, RTX 5090, ungepackte Fassung
