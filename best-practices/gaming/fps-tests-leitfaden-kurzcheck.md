# fps-Tests: Kurzcheck

**Stand:** 01.01.2027, 17:08 Uhr · gilt für jedes Spiel · ausführlich: [fps-tests-leitfaden.md](fps-tests-leitfaden.md)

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
13. **Vorflug vor jeder langen Reihe:** jeden neuen Befehl auf leerer Karte ausführen, Ausgangslage herstellen, einen Zustand mit Foto proben, Rückfallwege prüfen. Blöcke kurz halten, jeder Schritt einzeln wiederholbar. Ausführlich: Abschnitt 6b.

- **Gras vor jeder Messung beweisen:** zwei Fotos je Ort, mit und ohne `ShowFlag.InstancedGrass 0`, an mindestens drei Orten; unter 5 % Unterschied gilt keine Messung. Fehlt Gras: Schnelllösung in bugs/gaming/unreal-engine.md Nr. 151 (Werkzeuge/unreal-graskarten). Erlebt am 01.01.2027: rund zwei Stunden Messungen ohne Gras verworfen.
- **Bildverlust in echter Größe beurteilen:** jede Einstellung einzeln im Vollbild an derselben Stelle, mit Weiter-Knopf umschalten; keine Kachelbilder mit vielen kleinen Fotos (dort sieht man nichts) und keine Lupe als Grund, etwas abzulehnen (dort sieht man zu viel).
- **Vergleichsfilme in Echtzeit über die Grafikkarte aufnehmen, ohne Zwischenbilder, variable Bildrate:** Spiel in einem Fenster neben dem sichtbaren Schreibtisch starten (`-windowed -WinX=3850 -WinY=0 -ResX=3840 -ResY=2160`), dann `ffmpeg -filter_complex "gfxcapture=window_exe=(?i)UnrealEditor:capture_cursor=0:max_framerate=143" -t 8 -fps_mode passthrough -c:v h264_nvenc -preset p5 -cq 19 -b:v 0 film.mp4`. Gespeichert werden nur echte Bilder; Zahl der Bilder geteilt durch die Dauer = echte fps. 8 s in 4K rund 45 MB. Mit `-RenderOffscreen` gibt es kein Fenster und keine Aufnahme.
- **Filme nie aus einzelnen Hochauflösungsfotos (`HighResShot`) zusammensetzen:** Ihnen fehlt die Glättung über mehrere Bilder, selbst leerer Asphalt flimmert dann (gemessen 7,2 Helligkeitsstufen von Bild zu Bild). Den laufenden Bildschirm in voller Auflösung aufnehmen und als Videoseite zeigen: jede Einstellung einzeln im Vollbild, alle gleich weit gelaufen, umschaltbar.
- **Bewegtes nie mit Einzelfotos abnehmen:** Wind, wandernde Schatten, Flimmern, Nachladen und Übergänge zeigt nur ein Film oder eine dichte Bildfolge, vorher und nachher nebeneinander. In Unreal: Zeitlupe (set_global_time_dilation 0,08), dichte Aufnahmen, daraus ein Film in normalem Tempo. Fotos nur für Ruhendes (Schärfe, Farbe, fehlende Dinge).
