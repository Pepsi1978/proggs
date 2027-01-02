# fps-Tests: Leitfaden zum Finden und Beheben von Leistungsfressern

**Stand:** 01.01.2027, 17:45 Uhr · **Gültig für:** jedes Spiel und jede 3D-Anwendung; Beispiele aus Unreal Engine 5.9 unter Windows 11 (RTX 5090, 4K).
**Herkunft:** Vorgaben des Besitzers vom 01.01.2027 und eigene Messreihen in einer großen Naturwelt. **[M]** gemessen · **[R]** gerechnet · **[V]** Vorgabe oder Vermutung, noch nicht im Ergebnis bestätigt.
**Kurzfassung zum Abhaken:** [fps-tests-leitfaden-kurzcheck.md](fps-tests-leitfaden-kurzcheck.md)

## Kurzcheck (vor jedem fps-Test)

1. **Nur echte Bilder messen.** Zwischenbilder (Frame Generation), Bildratenbegrenzung und vertikale Synchronisierung aus. Zwischenbilder bekommen einen eigenen Test.
2. **Zuerst klären, wer bremst:** Grafikkarte oder Prozessor. Zeit beider je Bild mitschreiben, dazu einmal mit weniger Bildpunkten messen.
3. **Immer derselbe Aufbau:** gleiche Orte, gleicher Blick, gleiche Uhrzeit, gleiches Wetter, gleiche Auflösung, gleiche Startparameter wie im echten Spiel.
4. **Abwechselnd messen:** normal, geändert, normal, geändert, normal. Nie gegen eine Zahl von gestern.
5. **Zwei Richtungen:** jede Ebene einzeln ausblenden UND die Welt Ebene für Ebene aufbauen, in zwei Reihenfolgen.
6. **Jede Ebene zählt:** Objektarten, Bodenschichten, Texturarten, Licht, Schatten, Spiegelung, Nebel, Wind, Anzeigen, Spielrechnung und jede Wetterstufe.
7. **Menge, Zeit, Bewegung:** ein Viertel, Hälfte, drei Viertel, alles · morgens, mittags, nachmittags, abends, nachts · im Stand und in Bewegung.
8. **Ohne Nachweis keine Zahl:** ein Foto je Zustand zeigt, dass die Ebene wirklich weg war.
9. **Erst wiederholt ist belegt.** Zwei Durchgänge, gleiche Richtung, Unterschied größer als das Doppelte der Streuung.
10. **Oben anfangen:** die zwei, drei größten Posten billiger darstellen, Aussehen danach am Bild vergleichen, erneut messen.
11. **Vor dem Umbau bei Studios nachsehen:** Wie lösen große Studios genau diesen Punkt (Vorträge, Entwicklerblogs, Engine-Dokumentation, Patchnotizen mit Zahlen)? Die zwei bis drei besten Ansätze bei uns mitmessen und je Ansatz festhalten: Gewinn, übernommen oder verworfen, Grund. Fremde Zahlen sind Anregung, nie Ersatz für die eigene Messung.
12. **Ein Gewinn zählt erst nach dem Blick auf das Bild.** Messprogramme vergleichen das Foto jeder Stufe mit dem Ausgangsbild und halten an, wenn Flächen schwarz oder leer sind.

## 1. Was eine gute Messung ausmacht

- **Bildzeit statt fps rechnen, fps berichten.** Millisekunden lassen sich addieren, fps nicht: Von 30 auf 40 fps sind es 8,3 ms, von 90 auf 100 nur 1,1 ms. Im Bericht stehen beide, fps zuerst, weil sie anschaulicher sind.
- **Median und schlechtestes 1 Prozent.** Der Median zeigt die Dauerlast, das schlechteste Prozent die Ruckler. Der Durchschnitt vermischt beides.
- **Aufwärmen.** Nach jedem Umschalten warten, bis Schattenspeicher, indirektes Licht, zeitliche Glättung und Nachladen zur Ruhe gekommen sind (bei uns 5 s), dann mindestens 100 Bilder aufnehmen (4 s).
- **Streuung kennen.** Zuerst den unveränderten Zustand mehrfach messen. Liegen zwei gleiche Messungen 2,8 ms auseinander, ist ein „Gewinn“ von 1 ms keiner [M]. Im besten Fall lagen 25 Grundwerte zwischen 27,7 und 28,5 ms [M].
- **Ein Ausreißer ist kein Fund.** Ein einzelner Lauf zeigte 48,5 statt 39 fps und löste einen ganzen Umbauauftrag aus; der zweite Lauf zeigte nichts [M]. Erst wiederholen, dann bauen.

## 2. Testplan in sieben Stufen

| Stufe | Frage | Vorgehen |
|---|---|---|
| 1 Grenze | Bremst Grafikkarte oder Prozessor? | Zeiten beider je Bild; Auflösung senken. Wird es kaum schneller, bremst der Prozessor oder die Geometrie |
| 2 Ausblenden | Was ließe sich höchstens sparen? | Jede Ebene einzeln aus und wieder an, im Wechsel mit dem Normalzustand |
| 3 Aufbauen | Was fügt jede Ebene hinzu? | Leere Welt, dann Ebene für Ebene dazu; als Treppe auftragen. Zweite Reihenfolge, weil sich Ebenen verdecken |
| 4 Menge | Wächst der Preis gleichmäßig oder bricht er ein? | 25, 50, 75, 100 Prozent aller Elemente, gleichmäßig verteilt. Bei einem Knick feiner messen und nach vollen Speichern oder festen Obergrenzen suchen |
| 5 Licht mal Menge | Was kosten Sonne, Schatten, indirektes Licht? | Bei jeder Menge: alles an, ohne Schatten, ohne indirektes Licht, ohne Sonne, ohne alles |
| 6 Zeit und Wetter | Wann ist es am langsamsten? | Fünf Tageszeiten; jede Wetterstufe als eigene Ebene. Nachts künstliche Lichter einzeln |
| 7 Bewegung | Ruckelt es beim Gehen und Fahren? | Immer dieselbe Strecke mit gleichem Tempo; Nachladen, neue Schatten, frisch erzeugte Pflanzen |

**Aufwand begrenzen:** Nicht alles mit allem kreuzen. Erst an einem Ort bei Standardwetter alle Ebenen sieben. Nur die teuersten zehn kommen in Bewegung, an anderen Orten, zu anderen Zeiten und bei anderem Wetter dran. Läufe auf höchstens fünf Minuten schneiden, damit jeder einzeln wiederholbar ist.

## 3. Zahlen richtig deuten

- **Immer die Zeit der Grafikkarte nehmen, nicht die Bildzeit** (bestätigt 01.01.2027): Eine leere Testwelt hängt an der Bildbegrenzung des Bildschirms, und Nebenlast auf dem Prozessor verlängert einzelne Bilder. Nur mit der Grafikkartenzeit stimmen zwei Läufe überein (0,02 ms) und teilen die Stufen den Gesamtpreis richtig auf. fps daraus: 1000 / (Grafikkartenzeit + fester Abstand, hier 0,37 ms).
- **Nachsehen kostet oft mehr als Zeichnen** (gezählt 01.01.2027): In einem Boden mit 21 Schichten waren je Bildpunkt nur 2,6 Fotos aktiv, aber 12 bis 13 Datenkarten wurden gelesen (71 bis 79 % der Zugriffe). Die Zahl sichtbarer Schichten zu begrenzen, sparte höchstens 2,8 %; das Nachsehen vorzurechnen, ist der Hebel.
- **Einzelpreise addieren sich nicht.** Ohne Bäume sieht man mehr Boden, und der kostet wieder. Darum je Ebene vier Zahlen nebeneinander: allein, früh aufgebaut, spät aufgebaut, ausgeblendet. Was sich wirklich sparen lässt, sagt das Ausblenden aus der vollen Welt.
- **„Ganz aus“ ist die Obergrenze,** nie das Ziel. Sie sagt nur, wo sich Nachdenken lohnt.
- **Kleine Posten liegen lassen,** solange ein großer offen ist. Beispiel Wald [M, zwei Durchgänge, 4K, Grundwert 35,6 fps]: ohne Bodenstoff +6,9; Bewegung des Grases aus +6,8; ohne Sonne +3,2; Bodenrelief aus +2,6; ohne Bäume +2,6; Himmel, Nebel, Wolken je rund +1; Sträucher, Steine, Häuser, Fahrzeuge und Tiere ohne messbaren Unterschied.
- **Der Verdacht trügt oft.** Bäume galten als größter Posten, Boden und Grasbewegung kosteten je mehr als das Doppelte.
- **Mehr kann schneller sein.** Aufbautest [M]: leere Welt 140 fps, Gelände als Form 139, mit fertiger Oberfläche 57, mit Bäumen und Streu 54, mit ruhendem Gras dazu **60**, mit Schatten 48, am Ende mit Wind 35,5. Ruhendes Gras verdeckt teuren Boden: Gerechnet wird nur, was man sieht. Billige Dinge vor teuren Flächen sparen Zeit.
- **fps-Treppen täuschen oben.** Dieselbe Rechenarbeit kostet bei 139 fps viel mehr Bilder als bei 60. Darum je Stufe auch Millisekunden oder den Anteil in Prozent angeben und in zwei Reihenfolgen aufbauen.
- **Schalter an lebenden Objekten:** Das Spiel baut nachgeladene Flächen während der Messung neu. Nach Namen merken, gelöschte überspringen, neue nachziehen, Wechsel mitzählen [M: drei Abbrüche].

## 4. Zwischenbilder (Frame Generation) getrennt betrachten

- Sie erhöhen die gezeigte, nicht die gerechnete Bildrate. Alle anderen Tests laufen ohne sie.
- **Sie begrenzen die echten Bilder.** Mit Begrenzung knapp unter dem Takt des Bildschirms gilt: höchstens echte fps = gezeigte Grenze geteilt durch den Faktor. Bei 144 Hz und Grenze 138 sind das 69 bei zweifach, 46 bei dreifach, 23 bei sechsfach [R].
- Darum den Faktor nach der echten Bildrate wählen: hoher Faktor nur, wenn die echte Rate deutlich unter dieser Grenze liegt; steigt sie, Faktor senken.
- Sie kosten selbst Rechenzeit. Aus, zweifach und dreifach im Wechsel messen und die ECHTEN Bilder vergleichen.

## 5. Vom Leistungsfresser zur Lösung

1. Woran genau hängt der Preis: Bildpunkte, Dreiecke, Zahl der Objekte, Texturzugriffe, Schatten, Nachladen?
2. Der Reihe nach fragen: Kann es ganz entfallen, wo man es nicht sieht? Einmal statt in jedem Bild gerechnet werden? In der Ferne einfacher? Aus einer vorberechneten Karte kommen? Gröber, ohne dass man es sieht?
3. Jede Lösung mit Rückweg einbauen, einzeln, nie mehrere zugleich messen.
4. Aussehen am Bild in voller Größe vergleichen, an mindestens sechs Orten. Die Bildqualität bleibt gleich oder kommt auf dasselbe Niveau zurück.
5. Nachmessen wie vorher. Kein belegter Gewinn: zurückbauen, Ergebnis trotzdem aufschreiben.
6. **Jedes Ergebnis in die [fps-Datenbank](fps-datenbank.md) eintragen,** auch +1 fps und auch Fehlschläge, mit dem Prinzip in Worten, die für jede Engine gelten (`Werkzeuge/fps-datenbank/fps_db.py neu …`). In einer neuen Engine zuerst dort nachsehen und die großen Gewinne mit gleichem Bild nachprüfen.

## 6. Typische Fehler

- **Der Gewinn kommt vom fehlenden Bild.** Ein Zwischenspeicher für den Boden brachte scheinbar 55 auf 97 fps; auf dem Foto war der Boden jenseits von 4 m schwarz, weil der Speicher nie gefüllt wurde (in Unreal fehlte dem Material der Ausgang „Runtime Virtual Texture Output“) [M, 01.01.2027].
- **Schalter wirkt nicht.** Drei Anzeigeschalter ließen die Bäume stehen, die Zahl war wertlos [M]. Darum Foto je Zustand und Wert zurücklesen.
- **Auswertung wirft Daten weg.** Unreal schreibt bei `csvprofile` den vollständigen Spaltenkopf ans Ende der Datei, wenn unterwegs Spalten dazukommen. Wer nur die erste Zeile liest, wertet 8 statt 140 Bilder aus [M]. Zahl der ausgewerteten Bilder immer mit ausgeben.
- **Testlauf und echtes Spiel mit verschiedenen Startparametern,** zum Beispiel exklusives Vollbild gegen Fenster ohne Rand: Man vergleicht zwei verschiedene Programme.
- **Nebenlast.** Während der Messung keine großen Berechnungen, Bauten oder Kopien starten.
- **Auflösung oder Raytracing mitten im Lauf umschalten** kann abstürzen oder die Bildrate bis zum Neustart halbieren.
- **Alte Zahlen.** Nach jedem größeren Einbau gilt die Rangliste nicht mehr.

## 6b. Stolpersteine beim Durchführen: warum große Testreihen abbrechen (Erfahrungen vom 01.01.2027)

**Vorflug, zwei Minuten vor jeder langen Reihe.** Er hätte an einem Tag schätzungsweise eine Stunde gespart:

1. **Jeden neuen Befehl einmal auf einer leeren Karte ausführen,** bevor die große Welt lädt oder ein halbstündiger Bau läuft. Dreimal an einem Tag gab es einen Python-Befehl der Engine nicht, oder er lieferte einen falschen Wert (`blueprint_get_size_x` meldete 32 statt 8192 Bildpunkte, solange die Textur noch nicht geladen war).
2. **Ausgangslage herstellen, nicht voraussetzen:** Figur, Fahrzeug, Uhrzeit, Wetter, Blick. Eine Reihe hielt an, weil die Figur noch auf dem Fahrrad saß.
3. **Rücklesen prüfen, bevor man sich darauf verlässt.** Manche Werte kann man nur setzen, nicht lesen; dann zählt die Antwort des Setzens. Sonst wartet das Programm endlos auf einen Zustand, der längst da ist.
4. **Zahlen mit Spielraum vergleichen.** Die Konsole rundet auf sechs Stellen; ein Vergleich auf Gleichheit ließ alle Schichten aus.
5. **Ein Zustand zur Probe, mit Foto.** Ist etwas schwarz, leer oder unverändert, hier anhalten, nicht nach 30 Messungen.
6. **Nach dem Start des Editors auf die Dateiliste warten** (Asset Registry, `wait_for_completion`), bevor ein Skript Dateien sucht: Direkt nach dem Start fehlte sonst ein Foto, das es längst gibt.
7. **Rückfallwege mitprüfen.** Scheitert ein Teil, muss der Ersatzweg allein lauffähig sein; ein nie geprüfter Ersatzweg ließ den ganzen Bau platzen.

8. **Ist die Welt vollständig?** Erstes Foto mit einem älteren Bild desselben Ortes vergleichen. Nach einem Bodenbau fehlten Gras und Kleinpflanzen still; eine Stunde Messungen war dafür ungültig (Graskarten neu rechnen, Nr. 151 in `bugs/gaming/unreal-engine.md`).

**Ablauf so bauen, dass nichts verloren geht:**

- Jeder Schritt ist einzeln wiederholbar (Schrittnummer als Angabe) und schreibt sein Ergebnis sofort. Nach einem Halt geht es dort weiter, nicht von vorn.
- Kurze Blöcke von fünf bis zehn Minuten statt einer Stunde am Stück. Das Wichtigste zuerst: große Posten, stärkster Zustand, dann Wiederholungen.
- Jeder Halt nennt Ursache und letzten guten Schritt. Ein Zustand, der nicht erreicht wird, gilt nach 20 Sekunden als ausgelassen, nicht erst nach Minuten.
- Ungültige Zahlen werden sofort als ungültig markiert und kommen nie in die Datenbank oder in eine Meldung.
- Nur ein Großverbraucher zugleich: Editor mit großer Karte (bis 80 GB, beim Bau bis 130 GB) und Testspiel (rund 60 GB) nie gemeinsam.
- Laufende Skripte nie ändern; eine korrigierte Kopie anlegen und den nächsten Block darauf zeigen lassen.
- Alle Regler vorher lesen und am Ende zurückstellen, auch nach Abbruch. Bleibt das Spiel nach einem Abbruch offen, neu starten statt weiterzumessen.

**Was am meisten Zeit gekostet hat** (ausgewertete Protokolle 28.12.2026 bis 01.01.2027, Zeiten aus den Zeitstempeln):

| Ursache | wie oft | verlorene Zeit |
|---|---|---|
| falsche Fortbewegungsart vor oder während des Laufs (Rad, Auto, Sturz) | 12 | 13,5 min |
| Rundung beim Zurücklesen, Zustände übersprungen | 26 | 12,5 min |
| Ort oder Kamera nicht erreicht | 6 | 10,7 min |
| stummer Abbruch, Protokoll überschrieben | 4 | 10,3 min |
| Nebenlast (Blender, zweite Sitzung) | 2 | 9,4 min |
| Schalter ohne Wirkung | 2 | 8,1 min |
| Zustand nie erreicht, zu lange gewartet | 2 | 5,6 min |
| Bild schwarz, Reihe ungültig | 1 | 5,2 min |

Nicht enthalten sind Ladezeiten und abgebrochene Bauten. **Ein Programm vor jedem Start** (im Projekt `Werkzeug/vorflug.py`) zeigt diese Lehren an, prüft sie ohne KI und gibt den Test erst dann frei: Wissen, das nur aufgeschrieben ist, verhindert keinen Fehler.

**Richtig rechnen:** die Zeit der Grafikkarte nehmen, nicht die Bildzeit (auf leerer Welt greift die Bildbegrenzung, Nebenlast verfälscht den Prozessor). Unterschiede in Millisekunden rechnen und erst am Ende in fps umrechnen.

## 7. Für neue Spiele von Anfang an

- **Bildzeit-Budget festlegen,** bevor die Welt wächst: Bei 100 fps sind es 10 ms für alles. Auf Boden, Pflanzen, Licht, Schatten und Nachbearbeitung verteilen und jeden Einbau daran messen.
- **Schalter gleich mitbauen:** Jede Objektart, jede Bodenschicht und jedes Licht bekommt einen Messschalter und einen Dichteregler. Nachträglich ist das teuer.
- **Feste Messorte und eine feste Fahrstrecke** schon in der ersten Spielfassung; nach jedem großen Bau automatisch messen und mit der letzten Fassung vergleichen.
- **Die schwächste unterstützte Karte mitdenken:** Speichergrenze und Einstellungsstufen früh prüfen, nicht erst vor dem Verkauf.
- **Ergebnisse als Tabelle aufheben:** Datum, Fassung, Ort, Uhrzeit, Wetter, Auflösung, echte fps, schlechtestes 1 Prozent.

## 8. Vorlage für den Bericht

Ort · Uhrzeit · Wetter · Auflösung · Zwischenbilder aus · Fassung. Dann: wer bremst; Rangliste mit fps vorher und ohne die Ebene; was belegt und was vorläufig ist; die drei größten Posten mit Vorschlag; was nicht gemessen wurde.

Siehe auch: [100 fps im Wald](unreal-leistung-wald-100fps.md) · [Weltbau, Leistung und Stabilität](unreal-weltbau-leistung-und-stabilitaet.md) · Fehler dazu in `bugs/gaming/unreal-engine.md`.

## Lehren der Nacht 01./02.01.2027 (eigene Messungen)
- **Erst das Foto, dann die Zahl.** Zahlen mit falschem Bodeninhalt sehen völlig normal aus: 45 fps mit überall grauem Boden. Vor jeder Meldung die Fotos des Laufs selbst ansehen, dazu eine Prüfung auf fehlende Struktur und fremde Farbe, nicht nur auf Schwarz.
- **Der Vergleichswert „aus“ muss wirklich aus sein.** Ein abgeschalteter Kachelspeicher wurde im Hintergrund weiter gefüllt und drückte den Vergleich von 52 auf 27 fps; der Gewinn schien doppelt so groß. Prüfen, ob im Zustand „aus“ noch Arbeit der neuen Technik läuft.
- **Auch direkt nach einer schnellen Drehung fotografieren** (0,1 bis 1,5 s). Im Stand scharfer Boden war dann noch sichtbar grob.
- **Nach jedem Stoffbau** übersetzt ein nicht gekochtes Testspiel Füll- und Sondershader erst beim ersten Besuch, rund 50 s lang, und füllt so lange das graue Ersatzmuster ein. Ort aufsuchen, warten, Kachelspeicher leeren, dann fotografieren.
- **fps aus dem Mittel der Bildzeiten**, dazu das schlechteste Prozent; der Median verdeckt Füllbilder.
- **Bewegtes nur im Film abnehmen**, und Filme nie aus einzelnen hochaufgelösten Fotos zusammensetzen: Jedes Foto entsteht ohne die Glättung über mehrere Bilder, der Film flimmert.
- **Das Messwerkzeug selbst kann ruckeln** (02.01.2027, gemessen): Ein Python-Befehlskanal im Spiel suchte bei jedem Befehl über alle Objekte nach der Welt und hielt das Spiel 24 bis 33 ms an. Beim Umsehen kamen dadurch ALLE Bilder über 33 ms und das schlechte 1 % (24 bis 29 statt gerechnet 36 bis 39 fps) vom Messen. Erkennung: Die Einbrüche stehen auch im Zustand „aus“ und liegen im Spielfaden (UI), nicht auf der Grafikkarte. Abhilfe: nur den Pfad der Welt merken und mit `find_object` holen, nie das Objekt selbst halten (sonst bleibt die Karte beim Wechsel im Speicher).
- **Messreihen von Unreal (csvprofile) bekommen unterwegs neue Spalten.** Kürzere Zeilen auffüllen statt verwerfen, sonst fehlen still 75 bis 98 % der Bilder. Folgen Füllvorgänge direkt aufeinander, je Vorgang nur ein Bild zählen, sonst wird der Preis dreifach gerechnet (5,4 statt 1,9 ms).
- **Bewegte Schatten** (Liftsessel, Wolken) täuschen einer Schwarzprobe fehlenden Boden vor: Grenze über den größten bewegten Schatten legen und zusätzlich auf fehlende Struktur prüfen.
- **Ungebündelte bewegte Bäume bremsen den Rechenfaden** (02.01.2027, gemessen): Unreal 5.9 fasst je Bild jedes Bauteil mit Skelett an, auch wenn es ruht, rund 0,4 Mikrosekunden je Bauteil; 13.000 Bauteile am Gipfel kosteten 6,2 ms. Bündeln je Art (Gipfel plus 2,3 fps, Bild gleich), ferne Bäume jenseits der Bewegungsgrenze ganz ohne Skelettmarke führen (gleiches Netz, kein zusätzlicher Grafikspeicher).

## Abgeleitete Daten nach jedem Kartenbau neu rechnen (02.01.2027, gelesen im Spielprotokoll und behoben)
- **Symptom:** Der Kartensprung in ein Gebiet endet an der Gebietsgrenze, Messungen laufen am falschen Ort; Navi, Karte und Verkehr fehlen dort. Nichts stürzt ab.
- **Ursache:** Ein Umbau änderte das Verzeichnis der Kartenstücke. Das daraus abgeleitete Wegenetz trägt dessen Prüfsumme und schaltete sich still ab. Der Hinweis stand nur als Warnung im Spielprotokoll.
- **Was half:** Netz neu rechnen (20 s). Vor jeder neuen Spielfassung vergleicht ein Programm jetzt die Prüfsummen und hält sonst an.
- **Regel:** Nach jedem Bau das Spielprotokoll nach eigenen Warnungen durchsuchen, und jeder Messblock prüft nach dem Sprung den wirklichen Ort und verwirft falsche Orte.

## RenderThreadTime zählt Warten mit (02.01.2027, gemessen und im Engine-Quelltext gelesen)
- **Symptom:** In den Messwerten liegt der Zeichenfaden über der Grafikkarte, man hält den Prozessor für die Bremse.
- **Ursache:** `RenderThreadTime` enthält das Warten auf die Verdeckungsabfragen der Grafikkarte (`Exclusive/RenderThread/EventWait/Visibility`), bei uns 4,7 bis 7,1 ms von 13,9 bis 16,6 ms.
- **Regel:** Vor dem Urteil „Prozessor bremst“ immer die Spalten `EventWait` und `EventWait/Visibility` abziehen. Echte Arbeit war hier nur 9,3 bis 9,9 ms, die Grafikkarte 12 bis 16 ms.
- **Ansatz (noch zu messen):** `r.NumBufferedOcclusionQueries 2` nimmt das Warten auf das Vorbild heraus.
