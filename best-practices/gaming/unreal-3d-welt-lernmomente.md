# Eine 3D-Welt in Unreal 5.9 bauen: gleich beim ersten Mal richtig

**Stand:** 31.12.2026 22:36 · **Herkunft:** alles selbst erlebt beim Bau einer fotorealistischen Seenlandschaft (Unreal 5.9.0, Windows 11, RTX 5090). · **Zweck:** Einstieg vor jedem neuen 3D-Projekt. Links das, was zuerst schiefging, rechts das, was am Ende gefiel. Einzelheiten in `naturwelt-bauen-regelwerk.md`, Fehlerbilder mit Ursache in `bugs/gaming/unreal-engine.md`.

## Die zehn wichtigsten Lehren

1. **Fab und Quixel zuerst.** Gescannte Pflanzen, Steine und Böden wurden gelobt, selbst gebaute fielen sofort auf („wie aus dem 3D-Drucker“). Selbst bauen nur Technisches und die Verteilung.
2. **Ein Bereich als Maßstab.** Einen kleinen Ort bis zur Abnahme fertig bauen, dann mit Zahlen auf die ganze Karte übertragen. Zu jeder weltweiten Änderung prüfen, ob dieser Ort eigene Karten hat und vergessen wurde.
3. **Ursache suchen, nicht drehen.** Bei Bildfehlern zuerst eingrenzen (Auflösung, Entfernung, Kamera ruhig oder bewegt), dann Quelltext lesen, dann einmal richtig ändern.
4. **Gelobtes einfrieren.** Ort, Bild und Wortlaut festhalten und in jedem Skript als Ausnahme führen. Der Schutz gilt dem Aussehen, nicht den Fehlern: Eine harte Sperre ließ 483 schwebende Teile genau an den gelobten Orten stehen. Schwebendes und Durchstoßendes auch dort beheben.
5. **Schweres in der leeren Karte.** Stoffe und Importe dort, nur das Setzen in der großen Karte.
6. **Alles Gesetzte messen:** schwebt es, steckt es ineinander, zeigt es in die richtige Richtung, liegt es auf einem Weg?
7. **Jede Meldung gilt weltweit.** Die Regel hinter dem Fund suchen und überall prüfen.
8. **Ergebnisse am Inhalt prüfen, nicht am „fertig“.** Ein Schritt meldete nach einer Sekunde Erfolg und hatte nichts getan, weil seine Fassungskennung gleich geblieben war. Kennungen aus einer Prüfsumme der Rechenquelle bilden.
9. **Nicht bauen, während jemand spielt oder umherfliegt.** Es ruckelt, und der Fehler wird an der falschen Stelle gesucht.
10. **Spielbare Fassung und Baustelle trennen.**

## Erst so, dann so

| Thema | Erster Versuch | Was am Ende gut war | Wo nachlesen |
|---|---|---|---|
| Volumenwolken | klotzig, dann körnige Ränder; Auflösung und DLSS verdächtigt | Reihenfolge in der Engine beachtet, Zufall verkleinert: glatt und billiger | `unreal-wolken.md`, erster Abschnitt |
| Schatten flackern | Sonne laufend um Tausendstel Grad gedreht | in Schritten von 0,25 Grad oder in jedem Bild, nie dazwischen | Regelwerk 7 |
| Moos und Nadelboden | Höhen aus Scans voll übernommen: Zacken, verbogene Nadeln | weicher Boden 4 bis 9 Grad geneigt, nur Fels ist rau | Regelwerk 11, Nachtrag |
| Fels | glatte steile Landschaft, aufgemalte Haarrisse | Spalten in der Höhenkarte, breit und geschwungen; keine gemalten Linien | Regelwerk 4 und 11 |
| Moos am Ufer | Kante wie mit dem Lineal | Kies, Flechte, Polster, Teppich in Stufen; Kartenrand im Stoff mit Rauschen verzogen | Regelwerk 11, Bugs 20 |
| Seegrund | im 2-m-Raster kantig, dann beim Glätten Täler verbogen | nur innerhalb der Wassermaske glätten | Regelwerk 11, Nachtrag |
| Wasserfarbe brauner Waldseen | abends orange, flach gesehen zu dunkel | Absorption 0,0060 / 0,0078 / 0,0155, Weg mit Brechung, Streuung nach Sonnenhöhe: „eins zu eins realistisch“ | `naturwelt-see-wasser-und-wellen.md`, erster Abschnitt |
| Spiegelung auf fernem Wasser | flackernde Kästchen im flachen Blick | Tiefentoleranz der Bildspiegelung 0.015 statt 0.005 | Bugs 23 |
| Wellen | gleichmäßiges Tapetenmuster, springende Phasen | mehrere Richtungen, Weg aufsummieren, Richtung nie laufend nachdrehen | Regelwerk 5 |
| Bäume | ein großes Modell auf 0,2 verkleinert | für jede Höhe das passende Modell, Maßstab 0,7 bis 1,35 (gerechnet, Abnahme steht aus) | Regelwerk 11, Nachtrag |
| Nadelteppich, Totholz | Scan an jedem beliebigen Ort, dreimal derselbe Stamm | Standortregel je Scan, gleiche Stücke mindestens 60 m auseinander | Regelwerk 11 |
| Gras durch Bretter | Landschaftsgras kennt keine Dinge | Aussparungskästen je Ding | Bugs 20 |
| Zäune und Schienen | jedes Stück einzeln auf den Boden gesetzt | gemeinsame Höhe an jedem Stoß, Schienen als durchgehende gebogene Netze | Bugs 20 |
| Leitungen und Masten | 1-m-Stück auf 50 m gestreckt, Arm in falscher Richtung | echte Längen, Endpunkt des Arms nachmessen | Bugs 21 |
| Uferlinie | Vieleck im 2-m-Raster, 451 schnurgerade Stücke | Boden quer zum Ufer bis 3 m verschoben lesen, Buchten 13 bis 45 m | Regelwerk 11, Nachtrag 27.12. |
| Dinge auf dem Boden | nur Höhenkarte, 100.000 Teile schwebten | Verschiebung des Stoffs nachrechnen und gegen den Shader beweisen | Regelwerk 11, Nachtrag 27.12. |
| Waldinneres | leer und glatt | Rechenkern setzt Unterholz nach Waldart rund um den Betrachter, 0,5 ms | Regelwerk 11, Nachtrag 27.12. |
| Schaufenster | Bild mit vorgetäuschter Tiefe | echte Auslage hinter Glas, Bild nur für weit entfernte Fenster | Bugs 21 |
| Schwarzer Strich am Hang | Boden für zu hoch gehalten | Saum an der Naht zweier Geländestücke | Bugs 20 |
| Striche auf ganzen Metern | Fehler im Boden gesucht | Hilfsraster des Editors, `ShowFlag.Grid 0` | Bugs 21 |
| Nächstes Tempo-Problem | an Einstellungen gedreht | erst `ProfileGPU`, dann an der teuersten Stelle | Regelwerk 9 |
| Pflanzen abwechslungsreich setzen | Hälfte der Pflanzen gespiegelt (negativer Maßstab): bei zweiseitigen Blättern in der Sonne schwarz | nur drehen, neigen und in der Größe ändern, nie spiegeln; Gras mit eigener Weltnormale im Stoff zum Betrachter drehen | `bugs/gaming/unreal-engine.md` 76, 77 |
| Kollision von Bäumen | Stammliste aus Setzlisten, Korrekturen als lose Nachträge: unsichtbare Hindernisse | Nachträge fest im Erzeuger, danach jeden Stoßkörper gegen die wirkliche Karte prüfen | ebenda 79 |
| Rückspiegel | je Spiegel eigene Aufnahme, 9-mal je Sekunde: 12 fps | Zahl der Aufnahmen senken, dazwischen umrechnen (in Arbeit); kleinere Auflösung hilft nicht | ebenda 81 |
| Zufall gegen Streifen in Wolken | wirkte auch in der Schattenkarte: Sonnenlicht blitzte im ganzen Bild | Zufall nur für den sichtbaren Himmel | ebenda 82 |
| Rand der Welt | Boden endet, Höhenabfrage klemmt auf den Randwert, Auto fährt unter die Welt | drei Schichten: Sperre, Grenze, Sicherheitsnetz; von Anfang an einplanen | ebenda 83 |
| Körper in der Ich-Ansicht | Teile ausgeblendet, Schatten ohne Kopf | unsichtbarer Doppelgänger mit gleicher Haltung wirft den Schatten | ebenda 84 |
| Anbau eines neuen Gebiets | Schlitze an den Nähten, Streu der alten Karte schwebt darüber | Saum auf beide Kanten, Schürze, alle Höhenabfragen durchsuchen | ebenda 83, 85 |
| Fahrgefühl am Rad | einzelne Regler verstellt | Prüfstand mit echtem Fahrkern, Bremsanteile in Prozent des Gewichts, größten zuerst | ebenda 91 |
| Weiches Gras am Bildrand | Gras, Wind und Reifen untersucht | Schärfe je Bild messen: Es sind die Zwischenbilder, mehr echte fps helfen | ebenda 86 |
| Eigene Netze | „38 Lücken“ stand im Bauprotokoll, niemand las es | Erzeuger bricht bei offenen Kanten und verkehrten Flächen ab | ebenda 98 |
| Reisen und Springen | nur zu Fuß geprüft | Tabelle Zustand mal Ziel, jede Zelle einmal proben | ebenda 92 |

## Reihenfolge, die sich bewährt hat

Vorlagen und Fotos → Gelände → Wege und Bauplätze → Ufer → Bodenstoff → Wald → Unterwuchs → Dinge → Licht bei gutem Wetter → übriges Wetter → Grafikprofile für schwächere Rechner → Fahren und andere Simulation → Menschen und Spielfigur → Spielziele.
