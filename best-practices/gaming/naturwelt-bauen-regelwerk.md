# Natur bauen: Regelwerk aus einem ganzen Projekt (Unreal Engine 5.9)

**Stand:** 26.12.2026 00:37 · **Gültig für:** Unreal Engine 5.9.0 unter Windows 11, fotorealistische Natur- und Seenlandschaft (rund 9 × 13 km, 490.000 Bäume), Bau per Editor-Python.
**Zweck:** Der Einstieg vor jedem neuen Naturbereich. Hier steht, was funktioniert hat, was schiefging und wie man es gleich richtig macht. Einzelthemen stehen in den Vertiefungen (Abschnitt 11).
**Kennzeichen:** [E] erprobt und im Bild bestätigt · [M] gemessen · [V] Vorgabe aus einer Abnahme, Umsetzung noch nicht bestätigt.

## Kurzcheck

- **Leitsatz:** Natur ist nie gleichmäßig. Abwechslung in Nestern, Lücken und Abschnitten planen, nie gleichmäßig streuen, nie im Raster enden.
- **Reihenfolge:** Vorlagen auswerten → Gelände samt Felsformen → Wege und Bauplätze → Uferkante → Bodenmaterial → Wald mit Aussparungen → Unterwuchs → Dinge → Licht und Wetter. Späteres zwingt sonst zum Neusetzen des Früheren.
- **Ein Fund gilt weltweit:** Regel hinter dem Fehler suchen, dann die ganze Karte prüfen und beheben.
- **Nichts schwebt, nichts wächst durch:** Boden = Höhenmodell plus Wölbung des Materials (Moos rund 15 cm). Unterkante und Pflanzen im Umriss für jedes Ding prüfen.
- **Textur nie strecken:** Projektion nur bis rund 35 Grad Schräge, sonst dreiseitig in Weltkoordinaten.
- **Fels:** gegliedert mit Klüften, Stufen, Blockfuß. Keine großen Bäume aus massivem Fels, jeder Stamm steht in Boden.
- **Ufer:** meist erst Stein, dann Grün, Kante nie gerade.
- **Menschliche Logik:** Tür erreichbar, Treppe bis zum Boden, Weg zur Straße, saubere Terrasse, freier Seeblick, benutzte Pfade, gealtertes Holz.
- **Sonne nie laufend um Tausendstel Grad drehen:** Jede Drehung verwirft alle Schatten. In Schritten oder in jedem Bild, nie dazwischen.
- **Nie `Zeit * veränderlicher Wert`** in Wolken, Fahnen, Wellen: springt. Weg aufsummieren.
- **Obergrenzen (`r.Nanite.Max…`) nicht auf Verdacht erhöhen:** blitzende Bodenkacheln.
- **Messen nur bei ruhender Kamera,** mit fester Ansicht und Zahl vorher/nachher; danach selbst im Bild ansehen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`.

## 1. Arbeitsweise

- Erst Vorlagen (Fotos, Videobilder) nach **einem** Thema durchsehen, zum Beispiel nur Fels: Formen, Größen, Häufigkeit je 100 m, Abstände. Dann bauen. [E: Felswand aus Drohnenvideo]
- Bei Bildfehlern zuerst Ursache nachschlagen (Doku, Engine-Quelltext), dann in einem Durchgang einstellen. Durchprobieren kostet mehr Zeit und erzeugt neue Fehler. [E]
- Außerhalb des Editors planen und als Probebild rechnen (Python, Blender), dann in einem Rutsch einbauen. [E: Inseln, Ufer, Felswand, Wegränder]
- Neue Materialien, Importe und Instanzen in einer **leeren** Karte anlegen: 8 s statt über 400 s in der großen Welt. [M]
- Gelöschte Akteure zählen erst nach dem Speichern. Einmal kamen entfernte Platzhalter und doppelte Akteure nach dem Laden zurück. Nach dem nächsten Start nachzählen. [E]
- **World Partition lagert frisch gesetzte Akteure beim Speichern aus**, wenn keine Region geladen ist: Sie sind dann unsichtbar, fehlen in jeder Zählung, und der nächste Lauf setzt sie doppelt. Nach jedem Speichern fehlende Akteure per `get_actor_descs` und `load_actors` nachladen und auf Doppelte prüfen (gleiche Bezeichnung, gleiche Grenzen). [M: 24 Waldabschnitte dreifach]
- Werte, die im laufenden Editor per Konsole gesetzt wurden, notieren und entweder in die ini übernehmen oder zurücknehmen. Vergessene Laufzeitwerte waren zweimal selbst die Fehlerursache. [E]

## 2. Abwechslung

- Nicht mehrere Arten gleichmäßig mischen, sondern **Abschnitte** bilden (8 bis 80 m), deren Art aus Licht, Feuchte, Hang, Fels und Nachbarschaft folgt; Nachbarn nie gleich, Übergänge rund 8 m weich. [E im Probebild]
- Auch „normale“ Wiese fleckig und kurz halten: Ein langer gleicher Abschnitt macht den ganzen Eindruck zunichte. [E im Probebild]
- Dinge in Nestern, Einzelstücken und leeren Strecken setzen (Steine, Büsche, Seerosen, Totholz). [V]
- Setzraster dürfen am Rand nicht sichtbar enden: Umriss aus Wassertiefe oder Rauschen, Dichte nach außen abnehmend, einzelne Vorposten. Ein quadratisches Suchfenster ergab eine rechteckige Schilfinsel. [E: Fehler gesehen]
- Seltene Besonderheiten selten lassen: Ein einzelner weißer Quarzbrocken wurde gelobt, gerade weil er auffällt. [E]
- Vorbild eines guten Ufers auf 30 m: Grün, Stein, etwas Schlamm, etwas Schilf, ein paar Seerosen, Moos, dahinter Fels. [E: gelobt]

## 3. Boden und Dinge

- Das Bodenmaterial verschiebt die Oberfläche: Moos liegt rund 15 cm über dem Höhenmodell. Alles, was auf dem Boden steht, dagegen rechnen. [M]
- Unter flachen Dingen (Teller, Zeltboden, Boote, Terrassen) Wölbung ausschalten und Pflanzen aussparen. [E: Lager]
- Kleinteile **nie** in Hausmodelle einbauen (Regentonne, Holzstapel, Bank): Am Hang schweben sie. Einzeln setzen und auf den Boden stellen. [E: Fehler gesehen]
- Abschlussprüfung für jede Welt: Abstand Unterkante zu Boden, Boden innerhalb des Rauminhalts, Pflanzen im Umriss. [V]
- **Nach jedem Bodenbau die Graskarten neu rechnen und die Karte speichern,** sonst fehlen Gras und Kleinpflanzen still (Ablauf: `bugs/gaming/unreal-engine.md` Nr. 151). [gemessen]
- Graskarten haben rund 2 m Raster. Schmale Streifen (Mahd, Pfade) je Halm im Material über den Abstand lösen. [Rechnung]

## 4. Fels

- Steile Landschaft allein sieht wie Putz aus. Sichtbare Felsen brauchen Form: Klüfte, Stufen, Rinnen, Blöcke am Fuß, Bewuchs in Spalten. [E: Granitküste gelobt]
- Farbe aus einem Video zu projizieren wirkt echt, solange die Fläche zur Kamera zeigt. Schräge und abgewandte Flächen bekommen Streifen: nach Winkel auf dreiseitigen Granit überblenden, auch die feine Struktur. [E: Fehler gesehen]
- **Teile einpassen:** den offenen Netzrand gegen das Gelände prüfen (mindestens 96 % der Randpunkte im Boden), nicht nur die Mitte versenken. [Rechnung]
- **Ein Material dreiseitig in Weltkoordinaten** macht aus sechs Netzen über tausend verschiedene Uferfelsen, weil jedes an jedem Ort anders aussieht. [Rechnung]
- Quarzadern und Risse als Abstand zu leicht verrauschten Ebenen rechnen. „Rauschen nahe 0,5“ ergibt Höhenlinien, Voronoi-Zellen sehen wie getrockneter Schlamm aus. [Fehler gesehen]
- Risse in Granit sind lang, eher gerade und annähernd parallel. Netzförmige Risse lesen sich als getrockneter Schlamm. [V]
- Flechten nicht weiß malen: Landkartenflechte gelbgrün mit dunklen Linien, Krustenflechten hellgrau mit Rand, Rentierflechte graugrün in Mulden. [V]
- Kiefern wachsen nicht aus massivem Stein. Nur klein und krumm aus breiten Spalten, sonst Nadeln, Erde und Wurzeln um den Stammfuß. [V]
- Fertig gesetzte Instanzen lassen sich nach dem Laden nicht einzeln entfernen: Weglass-Listen gehören in den Wald-Bauschritt. [E]

## 5. Ufer und Wasser

- An nordischen Seen beginnt die Kante meist mit Fels, Blöcken oder Kies, das Grün erst dahinter; Breite 0 bis 4 m wechselnd. [V]
- Wellenhöhe mit der Wassertiefe abnehmen lassen, sonst fällt der Grund in Wellentälern trocken und blitzt dunkel. [E]
- **Wellenrichtung nie laufend nachdrehen.** Die Phase ist Richtung mal Ort: 0,0006 rad versetzen eine 2-m-Welle in 500 m Entfernung um fast ein Sechstel ihrer Länge. Zweimal je Sekunde nachgedreht flackert die ganze Ferne, während es vor der Kamera ruhig bleibt. Richtung nur wechseln, wenn die jeweilige Teilwelle gerade Höhe 0 hat. [Rechnung, Ursache im eigenen Code gefunden]
- Gleich lange Wellen aus einer Richtung ergeben ein sichtbares Tapetenmuster, besonders aus der Höhe. Böenfelder über hunderte Quadratmeter und glatte Streifen dazwischen vorsehen. [V]
- Alles Schwimmende (Boje, Boot, Treibholz) bewegt sich mit denselben Wellen, auch in der Editoransicht. [V]
- Boote im Wasser brauchen eine Aussparung der Wasserfläche: Der Innenboden liegt unter der Wasserlinie. [V]
- Schilf ungleich dicht: Kerne, Lücken mit Wasser, Rand locker. [V]
- **Brechung am Gewässergrund folgt der Tiefe.** Seitlicher Versatz am Grund = rund 0,3 x Tiefe x Wellenneigung, im Bild geteilt durch die Entfernung. Unreals Festwert (Refraction 1,333 bei „Pixel Normal Offset“) verschiebt immer um denselben Bildanteil: Bei 20 cm Tiefe rund 25-mal zu viel, der Kies sieht aus wie geschliffener Achat. Im Single-Layer-Wasser geht es mit `SceneDepthWithoutWater` und einem Custom-Knoten: `1+min(.15*Tiefe*ViewToClip[0][0]/Entfernung,.333)`. [Rechnung, Quelltext 5.9]

## 6. Häuser und Spuren der Menschen

- Prüffragen je Gebäude: Steckt es im Boden? Kommt man hin, hinauf und hinein? Geht die Tür ganz auf? Ist die Terrasse frei? Führt ein sichtbarer Weg zur Straße? [V]
- Treppen mit fester Stufenzahl passen am Hang nicht. Baukasten mit 1 bis 10 Stufen, gegen das fertige Gelände gerechnet. [V]
- Gelände unter Haus, Terrasse und Eingang mit eigener Höhenebene ebnen, bevor Pflanzen gesetzt werden. [V]
- Wer am See wohnt, hält den Blick frei: Waldstreifen zwischen Haus und Wasser lichten. [V]
- Benutztes sieht benutzt aus: Pfade, blank gelaufene Dielen, verwittertes Holz, gemähter Rasen am Haus. Frisch gesägte Dielen an einem alten Steg fallen sofort auf. [V]
- Brennholz ist gespalten: runde Rindenseite, faserige Spaltfläche, ungleiche Stücke; keine Prismen. [V]

- Garten am bewohnten Haus: die Moos- und Waldbodenwölbung (hier bis 20 cm) auf ±2 cm abflachen, dann Wiese statt Moos und kurzes Gras. Alle, die Bodenhöhen rechnen (Material, Spielcode, Treppen- und Hofplaner), brauchen dieselbe Karte, sonst schweben danach die Trittsteine. [E]
- Mehrläufige Treppen: Fundamentsteine und Mittelpfosten gehören nur an den untersten Lauf. Über dem Zwischenpodest hängen sie in der Luft. [E]
- Straßenzustand als Karte entlang der Straße (Weg modulo 512 m) speichern: Risse, Flicken und Linien folgen dann der Kurve ohne Dehnung. Bewährt hat sich je ein Drittel guter, mittlerer und schlechter Asphalt; Schlaglöcher bis 8 cm, Kuppen bis 80 cm aus dem echten Höhenmodell. [E, Fahrgefühl noch offen]

### Orte und Verkehr

- Erst freie Karten (Overpass, `building=retail`), dann Seiten des Dorfvereins fragen; allgemeine Suche liefert zu kleinen Orten wenig und Widersprüchliches. [Recherche]
- Verkehrsdichte aus echten Zählungen nehmen: Norwegen bietet Stundenwerte mit Fahrzeuglängen frei an (`trafikkdata-api.atlas.vegvesen.no`). Eine Hauptstraße auf dem Land hat mittags im Juli rund 110 Fahrzeuge je Stunde, davon rund 6 % Gespanne und Wohnmobile, eine Schotterstraße rund 60 am Tag. [Recherche, Behörde]
- Für unter 40 Menschen genügen sparsame Einzelfiguren mit Tagesablauf; Massensysteme lohnen erst darüber. [Recherche]

## 7. Licht und Schatten

- **Sonne:** Jede Drehung verwirft den Schattenspeicher. Zwei winzige Drehungen je Sekunde ließen alle Schatten im Sekundentakt springen (13 Sprungbilder in 9 s). Mit Schritten von 0,25 Grad: 0 in 204 Bildern. [M]
- Nach einer Drehung zeichnet Unreal ein Bild ohne Speicher und schaltet nach einem ruhigen Bild zurück. Deshalb entweder ganz ruhig oder in jedem Bild bewegen. Letzteres ist noch zu messen. [Quelltext]
- Bäume im Wind: `shadow_cache_invalidation_behavior = AUTO`, `animation_min_screen_size` 0,03 bis 0,04. `RIGID` nur für Unbewegtes. [E]
- `r.Shadow.Virtual.UseReceiverMaskDirectional 0` und `r.Shadow.Virtual.Clipmap.ZRangeScale 100` verringerten einzelne Aussetzer. [M]
- Mond bei Tag ohne Schatten: halbiert die Zahl der Schattenansichten. [E]

## 8. Himmel, Wolken, Wetter

- Wolkenort nie als `Wind * Zeit` rechnen, wenn der Wind sich ändert: Die ganze Decke springt. Zurückgelegten Weg aufsummieren. [E: Fehler zweimal gesehen, auch bei Fahnen]
- `ViewSampleCountScale 8` kostete 30 von 57 ms je Bild in 4K. Zielwert für Wolken rund 3 ms. [M]
- Körnige Wolkenränder bei jeder Auflösung: nicht DLSS, sondern `ShadowSampleDistance` im Knoten Conservative Density. Lösung und gültige Werte: `unreal-wolken.md`, erster Abschnitt. [E, abgenommen]
- **Wandernde Muster mit drehbarer Achse:** Den aufsummierten Weg mitdrehen, wenn der Wind dreht. Sonst schiebt jede kleine Drehung das Muster mit Weg mal Winkel über die Karte. [Fehler gesehen]
- Dünne, ruhige Schönwetterwolken wirken besser als schlechte voluminöse. Neue Wolken erst außerhalb des Spiels als Bild abnehmen. [E]
- Wetter auch im Editor vorführbar machen, sonst sieht man bei der Abnahme immer nur eine Lage. [V]

## 9. Leistung und Stabilität

- Editor in 4K mit voller Auflösung ist langsamer als das Spiel: Bildrate immer im Spiel beurteilen. [M]
- `r.Nanite.MaxVisibleClusters` nicht über 4 Mio. und Flicken nur bei Überlaufmeldung erhöhen: sonst blitzen Bodenkacheln im grauen Karomuster. [M]
- Instanzen zu großen Kacheln (rund 1000 m) mit wenigen Netzen bündeln: 7.600 statt 49.565 Bauteile. [Rechnung]
- `animation_min_screen_size` in Metern denken: Entfernung = 1,78 · Hüllradius / Grenze. Werte unter 0,07 lassen Bäume bis über 400 m jedes Bild ihre Schatten neu zeichnen. [Quelltext]
- World-Partition-Nachladen spart bei Nanite Speicher und CPU, kaum GPU. Pool-Größen nie fest in die ini schreiben, wenn es Grafikstufen geben soll. [Quelltext]
- Laut Laborstudie wirken weiche Schatten und raue Oberflächen echter, die bloße Zahl der Dinge nicht. Abwechslung vor Menge. [Recherche]
- Erst mit `ProfileGPU` messen, dann an der teuersten Stelle drehen. [E]
- **Zwei Fassungen führen, sobald jemand spielen will:** Baustelle und eine eingefrorene, geprüfte Kopie (Content, Binaries, Config, Source; 28 GB in 28 s). Die Verknüpfung startet nur die Kopie, Spielstände liegen dort getrennt, Anschlüsse des Editors sind in der Kopie aus. Skripte, die Unreal beenden, müssen die Kopie ausnehmen. (S)
- **Gescannte Pflanzen sind der teuerste Posten der Wiese:** Quixel-Sträucher laufen als gewöhnliche Netze (Blaubeere im Mittel 83.000 Dreiecke). Gemessen in 4K, RTX 5090: 4,3 ms im Wald, 7 ms auf der Wiese, davon die Hälfte im Schatten. Regler für kleine Schatten brachten nichts Messbares, frühere Fernstufen 1,4 bis 1,9 ms. (S)

## 10. Prüfen und Messen

- Flackern mit einer Bildserie belegen: Fenster je Bild auslesen, Helligkeit eines Flecks auftragen. Zwei feste Werte im Takt = Neuzeichnen; einzelne Bilder daneben = Aussetzer; ganze Kachel grau = Materialzuordnung. [E]
- Feine Ferne in voller Auflösung auswerten. Ein grobes Raster meldete „ruhig“, obwohl das ferne Ufer sprang. [E]
- Vor und nach jeder Messung die Kamera auslesen. Bewegte Kamera macht jede Zahl wertlos. [E]
- Eine 0 von einer Konsolenabfrage kann auch heißen, dass es die Einstellung nicht gibt. [E]
- **Nach jedem großen Durchgang eine Kontrollfahrt im echten Spiel** mit rund 40 festen Blicken, darunter jede gemeldete Stelle aus genau dem gemeldeten Blickwinkel. Die Bilder in voller Auflösung ansehen, nicht nur als Übersicht. Fünf Fehler fanden sich nur so; im Editor war keiner davon zu sehen. [E]
- **Haltende Fahrzeuge brauchen eine Platzprüfung.** Wer neben der Fahrbahn hält, steht sonst hinter der Leitplanke oder im Graben. Ab dem dritten Fahrzeug am Fahrbahnrand halten lassen. [E, Abnahme steht aus]
- Checkliste vor „fertig“: selbst im Bild angesehen (Blickwinkel der Meldung, nah, fern, von oben), weltweit gezählt, gespeichert, nach Neustart noch da, Bildrate geprüft.

- Reihenfolge der Planer festschreiben, weil sie voneinander lesen: Straßen und Kuppen → Garten → Hausplätze und Treppen → Hauswege → Garten (Wände, Treppen ausgespart) → Hof → Wegrand → Wald. Fertige Listen (Felsen, Uferpflanzen) neben geänderten Straßen in der Höhe nachziehen, nicht neu würfeln. [E]
- Vergleichsbilder mit eingeschwungener Kamera aufnehmen (2 bis 5 s warten). Sofortbilder zeigen frisch geladene Nanite-Netze ohne feine Teile: fehlende Dachziegel, schwarze Streifen. Das ist kein Fehler der Welt. [E]
- Wellenhöhe gegen Naturformeln prüfen (JONSWAP mit der freien Strecke des Sees): 1 bis 1,5 km und 5 m/s Wind ergeben rund 9 cm Höhe und 2 m Länge. Doppelt so lange Wellen wirken von oben wie Wellblech. [E]

- **Querprüfung ist Pflicht, sobald mehrere Pakete getrennt entstehen** (Straßen, Höfe, Zäune, Felsen, Wald). Jedes Paket für sich war sauber, zusammen ergaben sie 18.772 Treffer: Zäune quer über Wegen, Felsen in Blumentöpfen, Bäume in Zufahrten, Schilf in zu tiefem Wasser. Mit einer zentralen Weglass- und Verschiebeliste, die alle Setzskripte lesen, blieben 220. [E]
- Dieselbe Querprüfung für den Spielcode: Zwei Pakete bewegten dieselbe Ladentür, Menschen waren für Autos unsichtbar, der Verkehr suchte Hindernisse unter einem anderen Kennzeichen. Solche Fehler sieht kein Einzelhelfer. [E]
- Jeden Wunsch des Auftraggebers regelmäßig gegen Code und Daten abgleichen (Tabelle mit Beleg und Stand). Im ersten Abgleich waren von 192 Wünschen 16 offen und einer durch ein späteres Paket wieder zunichtegemacht. [E]
- Schwere Materialien und Importe nur in einer leeren Karte bauen: Bodenmaterial 80 s statt 9 min, Autostoffe Sekunden statt 4 bis 5 min je Stoff. In der großen Karte meldet jede Änderung alle Bauteile neu an. Eine Sperre im Startskript verhindert den Fehler. [E]

### Prüfliste für Logikfehler in Landschaften

Gut per Skript prüfbar (S), sonst im Bild (B). Grenzwerte sind Vorschläge [A].

**Schwerkraft und Boden**
1. Nichts schwebt: Unterkante höchstens 2 cm über dem sichtbaren Boden samt Verschiebung. (S)
2. Nichts steckt unsinnig: Stamm, Stein, Haus nicht mehr als vorgesehen im Boden; Äste nicht durch Dächer und Wände. (S)
3. Große Steine liegen mit breiter Seite, nicht auf der Spitze; lose Blöcke nicht an Hängen über 40°. (S)
4. Blockschutt unter Felswänden, große Blöcke weiter unten. (B)

**Wasser**
5. Seespiegel überall gleich hoch und waagerecht. (S)
6. Bäche laufen nie bergauf und enden im See, in einem Moor oder sichtbar im Boden. (S)
7. Kein Landbaum und kein Gras im offenen Wasser; Schilf nur bis rund 1,5 m Tiefe, Seerosen 0,5 bis 3 m, nicht an windoffenen Steilufern. (S)
8. Nasser Saum am Ufer; Schaum nur, wo Wellen auf Widerstand treffen; im Windschatten glattes Wasser. (B)
9. Spiegelbild passt zum Ufer; kein Wasser in Booten, Kellern, unter Stegen auf Land. (B)

**Wachstum**
10. Bäume stehen lotrecht, auch am Hang (Ausnahme: Kriechhänge, Windformen). (S)
11. Keine Bäume aus massivem Fels, auf Wegen, in Häusern. (S)
12. Art passt zum Standort: Erle und Birke am Ufer, Kiefer auf trockenem Fels, Fichte in Senken. (S)
13. Am Fels und an windigen Kuppen kleiner und krummer. (B)
14. Moos an schattigen, feuchten Seiten, nicht gleichmäßig rundum. (B)
15. Unter dichten Fichten wenig Gras, viel Nadelstreu. (S)
16. Totholz, Stümpfe und liegende Stämme vorhanden; Stumpf und gefällter Stamm passen zusammen. (B)

**Menschen**
17. Jeder Weg führt irgendwohin, keine Sackgasse ohne Grund, Steigung zu Fuß höchstens 30 %, Fahrweg 12 %. (S)
18. Jede Tür erreichbar, Treppe bis zum Boden, Steg beginnt an Land. (S)
19. Boote liegen im Wasser oder auf Stützen; Zaun hat einen Zweck; Feuerstelle mit Abstand zu Zelt und Ästen. (B)
20. Pfade und Abnutzung dort, wo man geht. (B)

**Licht, Wetter, Zeit**
21. Schattenrichtung passt zur sichtbaren Sonne; kein zweiter Sonnenschatten durch den Mond bei Tag. (B)
22. Wind gleich für Rauch, Fahne, Wellen, Gras, Wolken. (B)
23. Regen nicht unter Dächern; danach bleibt es nass und trocknet. (B)
24. Spiegelungen, Fenster und Laternen passen zur Tageszeit. (B)

**Kamera und Technik (was als „unecht“ auffällt)**
25. Kein Aufploppen, kein Schattensprung, kein Flimmern beim Gehen und mit 100 km/h. (B)
26. Keine sichtbaren Kachel-, Zell- oder Kartenränder; Weltrand nie im Blick. (B)
27. Aus Augenhöhe, vom Wasser und von oben prüfen. (B)

### Nachtrag 26.12.2026, 06:00

- **Vor dem Urteil „fehlt“ warten und zählen.** Gras, Nanite-Laub und Schatten laden nach; ein Bild gilt erst nach 20 s am Ort oder wenn die Zahl der gefüllten Bauteile steht. (S)
- **Verteilung je Quadratkilometer auszählen, bevor man sich über Bilder freut.** Der Wald endete unbemerkt in einem Kreis von 4 km um den Startpunkt; Straßen und Häuser reichten 8 km weit. (S)
- **Nähte zwischen altem und neuem Bewuchs über die Dichte prüfen** (Bäume je Hektar beiderseits der Linie), getrennt für Wegnähe und Waldinneres. (S)
- **Die Oberseite gerechneter Körper gehört nach außen:** Rauminhalt mit Vorzeichen in jede Modellprüfung. (S)
- **Erst Rechenprüfung, dann unsichtbarer Spiellauf, dann Bild.** Jede Stufe findet andere Fehler: Zahlenlücken, Abstürze, Hässliches. (S)
- **Rindenmulch-Ringe um jeden Baum wirken wie Stadtpark.** Im Wald nur vereinzelt Rindenstücke, sonst Nadeln, Moos und Wurzeln. (S)
- **Bildrate nur mit fertigem Gras messen:** Nach einem Ortswechsel wächst es erst nach. Ohne diese Wartezeit kamen im Wald 59 statt 49 Bilder je Sekunde heraus. Vor der Messung mehrere Durchgänge am selben Ort stehen, Auflösung fest einstellen, Ausgangslage am Ende wiederholen. (S)
- **Landschaft nach dem Anlegen nachmessen:** Raster aus Strahlen gegen die Höhendatei, Soll 0 cm. Eine um 504 m verschobene Landschaft fiel sonst nur als „komische Hügel“ auf. (S)
- **Ein zweiter, unbeteiligter Blick lohnt:** Ein Helfer, der nur vorhandene Spielbilder kritisiert, fand in zwölf Minuten 25 Mängel, die beim Bauen niemand mehr sah. (S)

### Nachtrag 26.12.2026, 14:47

- **Auflichten nur an EINER Stelle.** Zwei Helfer lichteten dieselbe Wiese unabhängig auf (Gräsermischung und Bewuchskarte); beide Faktoren werden malgenommen, übrig blieb rund ein Fünftel des Grases auf brauner Erde. Vor dem Einbau alle Faktoren einer Art multiplizieren und je Quadratmeter ausrechnen. (S)
- **Eine Sommerwiese ist geschlossen.** Abwechslung entsteht durch Art und Höhe der Gräser und kleine lichte Flecken, nicht durch offene Erde. Rund 20 Büschel je m² in dichten, 5 bis 8 in lichten Stellen. (S)
- **Gräser mischen statt eine Sorte streuen:** sechs Arten mit eigener Höhe, Farbe und Sichtweite, führende Art wechselt in Flecken von rund 5 m, Abschnitte von rund 20 m; am Fahrbahnrand niedrig, dahinter hoch. (S)
- **Wind muss man am Boden sehen:** Biegung wächst mit dem Quadrat der Höhe, Böen laufen als Bahnen durch die Wiese, jeder Halm schwingt für sich. Einzeln gesetzte Pflanzen haben eigene Abschaltgrenzen und stehen sonst still. (S)
- **Moospolster als Netz auf den Stein legen**, nicht als Kugel darauf setzen; Moosteppiche flach halten und mehrere Arten mischen. (S)
- **Nach jedem großen Einbau dieselben festen Blickpunkte fotografieren** und neben das alte Bild legen. Bildwartezeit 30 bis 85 s je Ort, sonst fehlen Gras und feine Schatten. Der Vorher-nachher-Vergleich zeigte die kahle Wiese sofort, das Bauprotokoll meldete lauter Erfolge. (S)

## 11. Aus dem großen Rundflug (26.12.2026, abends)

**Was beim Betrachter, der die Gegend kennt, sofort gut ankam (E):**
- Stille Bucht: heller Grund, der weich ins Dunkle abfällt, lockere Seerosenfelder in Gruppen, einzelne Halme davor, dunkle Steine unter Wasser, in der Mitte ein Fels mit wenigen Bäumen.
- Nasser Granitblock halb im Wasser: oben trocken und hell, unten dunkel, Risse laufen durch beides.
- Abfallendes Ufer mit Wechsel aus Block, Schilf, Farn und Lücke; umgestürzter Baum im Wasser; einzelner Block, der aus dem Hang ragt; schiefrige Platten an einer Wand.
- Unterstand mit Feuerstelle, Bank und Holz am Waldsee. Häufigkeit laut Ortskenntnis: großer See drei bis vier, mittlerer einer, kleiner meist keiner.
- Lichter Wald und kahle Kuppen gelten als echt. Dann muss aber der Boden die Zeichnung liefern.

**Was sofort als falsch auffiel (E):**
- **Scan aus der falschen Umgebung:** ein roter Nadelteppich mit Kiefernästen am Seeufer. Jeder gescannte Bodenausschnitt braucht eine Standortregel (hier: Kiefernstamm bis 4,5 m, Wasser mindestens 5 m entfernt). 2.681 von 3.154 lagen falsch.
- **Drei gleiche Stämme hintereinander.** Bei auffälligen Einzelstücken nie dasselbe Modell unter 60 m, notfalls mehr Modelle besorgen.
- **Zu glatte Fels- und Bodenflächen aus 50 bis 500 m:** Nah stimmt der Scan, in der Ferne bleiben drei Farbtöne. Es fehlt die mittlere Größe von 1 bis 15 m (Rinnspuren, Bänke, Risse, Flechtenfelder, Heideteppiche).
- **Moos auf Kante am Wasser.** Übergang in Stufen: blanker Kies, Flechte, einzelne Polster, geschlossener Teppich.
- **Selbst gebaute Hecke** neben gescannten Rosen: wirkt sofort wie aus dem 3D-Drucker.

**Regeln daraus (S):**
- Bei jedem neuen Plan die alten Listen gegenrechnen: Was stand vorher hier und fehlt jetzt? Ein Seerosengürtel war beim Wechsel des Uferplans still verschwunden (250 auf 112 Pflanzen in der Bucht) und wurde vermisst.
- Liegendes Holz nach dem Setzen auf Auflage prüfen: mindestens ein Berührpunkt links und rechts der Mitte. 4 % von 32.000 Stücken schwebten.
- Wasserwege zwischen Inseln auf Befahrbarkeit prüfen: Engstellen mit weniger als 55 cm Tiefe zwischen zwei tiefen Seeteilen suchen (26 gefunden). Ortskenntnis geht vor Kartenmaterial.
- Lob mit Ort und Bild als unantastbar eintragen und in allen Skripten als Ausnahmeliste führen.

### Nachtrag 26.12.2026, 22:46: weicher Boden, Sonderkarten, abhängige Listen

- **Weicher Boden ist glatt, Fels ist rau.** Unter Moos und Nadelstreu darf die Höhenkarte kein feines Rauschen von Punkt zu Punkt tragen. Gemessen am beanstandeten Boden: mittlere Neigung 27 bis 31 Grad, aus 17 cm Augenhöhe lauter Zacken. Gut sind 4 bis 9 Grad im Mittel und 1,5 bis 3,5 cm Unterschied auf einem halben Meter. Prüfen mit Neigung je Bildpunkt, getrennt nach Bodenart, nicht mit der Höhenspanne allein.
- **Verbogene Nadeln oder Halme in der Bodentextur** kommen von derselben Ursache: Jede Verschiebung des Abtastorts nach der Bodenneigung zieht feine Muster krumm. Auf weichem Boden abschalten, nur an Felsspalten nutzen.
- **Nadeln brauchen echte Länge** (Fichte 1 bis 2,5 cm, Kiefer 3 bis 8 cm). Die Kachelgröße eines Streu-Scans danach wählen, nicht nach dem Kachelmuster.
- **Orte mit eigener Karte bekommen jede Verbesserung extra.** Der Startplatz hatte eine feinere Höhenkarte als die Welt; als die Welt beruhigt wurde, blieb er vergessen. Zu jeder globalen Änderung eine Liste der Sonderkarten führen und abhaken.
- **Nach einer neuen Höhenkarte wandert alles mit.** Jedes Ding um den Unterschied alt/neu an seinem Ort verschieben (kleine genau dort, große im Mittel ihres Umkreises) und eine Marke setzen, damit es nicht zweimal geschieht.
- **„Unter Seehöhe“ heißt nicht „Wasser“.** Täler außerhalb des Sees können tiefer liegen als der Seespiegel. Eine Glättung des Seegrunds nach der Höhe allein verbog 33 Hektar trockenes Land samt Straßen. Immer die Wassermaske nehmen.
- **Aus Listen, auf deren Zeilennummern andere verweisen, nie Zeilen löschen.** Weglassen über eine Auslassliste oder Größe null.
- **Baummodell nach der Höhe wählen.** Ein 8-m-Baum auf ein Fünftel verkleinert hat Miniaturnadeln und einen Bonsai-Stamm. Je Höhe das passende Modell nehmen, Maßstab 0,7 bis 1,35; fehlt ein Jungbaum, Wipfel oder Triebe derselben Art in echter Größe. Gerechnet: Bäume außerhalb dieses Maßstabs 52 auf 7 %. [Rechnung, Abnahme steht aus]
- **Keine aufgemalten Haarrisse** im Fels: Sie laufen über Farbgrenzen und Wasserlinien hinweg und wirken wie Nähte zwischen Platten. Spalten gehören in die Höhenkarte.
- **Wege bleiben frei von großen Teilen.** Umgestürzte Stämme liegen neben dem Pfad, längs dazu. Nach dem Setzen alle Teile über 20 cm Höhe gegen die Weglinie prüfen.
- **Technische Teile mit Richtung** (Mast mit Ausleger, Schild, Leitplanke, Lampe) nach dem Setzen messen: Wo endet der Arm? 226 von 227 Fahrleitungsmasten zeigten vom Gleis weg, und keine Prüfung auf Abstand oder Schweben hatte es gemerkt.

### Nachtrag 27.12.2026, nachts: Bodenhöhe, Ufer, Waldinneres, Reihenfolge

Bestätigt an rund 80 Bildern aus dem echten Spiel in 4K (60 bis 74 Bilder je Sekunde), Abnahme durch den Auftraggeber steht aus.

- **Eine einzige Bodenrechnung für alle Planer, gegen den Stoff bewiesen.** Der Boden wird im Stoff verschoben (Relief, verzogene Kartenränder, zugefüllte Fugen). Rechnet ein Planer nur mit der Höhenkarte, schweben die Dinge. Hier hingen rund 100.000 von 3,2 Millionen Teilen mehr als 2 cm in der Luft, an Waldseeufern jedes dritte. Lösung: die Verschiebung aus dem Bodenstoff in Python nachrechnen, an über 240.000 Punkten mit dem übersetzten Shader vergleichen (größte Abweichung 0,09 cm) und eine Prüfsumme des Rechenwegs mitführen, die bei jeder Änderung am Stoff Alarm schlägt.
- **Fußring statt Mittelpunkt messen.** Zwölf Richtungen um den Fuß, die drittkleinste Luft zählt. Bei Mauern die Auflager prüfen: Von 7.900 scheinbar schwebenden Mauersteinen lagen fast alle auf anderen Steinen. Ohne diese Prüfung wären sie in den Boden gewandert.
- **Gerade Ufer kommen vom Raster.** Eine Uferlinie aus Vielecken im 2-m-Raster hatte 451 schnurgerade Stücke über 20 m. Lösung: Den Boden quer zum Ufer um höchstens 3 m verschoben lesen, mit Buchten von 13 bis 45 m Länge. Steilheit und Uferart bleiben. Danach 22 gerade Stücke. Seegrund mit eigenen, größeren Wellen.
- **Besondere Orte brauchen einen echten Schutzkreis.** Die Glättung hielt Abstand zum Stein eines Erinnerungsorts, erzeugte aber 4 m daneben eine eckige Kante. Schutz heißt: im ganzen sichtbaren Umkreis (hier 100 m) gar nichts ändern, auch nicht unter Wasser.
- **Farbbänder am Wasser nie nur über die Höhe.** Ein braunes Uferband von 2 bis 58 cm Höhe ist an steilem Fels einen halben Meter breit, auf einer flachen Platte 25 m. Breite zusätzlich über das Gefälle begrenzen.
- **Steine unter Wasser wie der Grund behandeln.** Wer sie nur „nass“ abdunkelt, bekommt schwarze Spiegelplatten im goldenen Flachwasser. Unter der Wasserlinie bekommt der Stein denselben hellen Belag wie der Boden, keine Nässe obendrauf.
- **Waldboden wächst um den Betrachter.** 11.000 Hektar lassen sich nicht einzeln besetzen. Ein kleiner Rechenkern setzt Totholz, Stubben, Blöcke, Beeren und Farn nach Regeln je Waldart in Kacheln rund um die Kamera, gleicher Ort ergibt immer dasselbe Bild. Gemessen 0,5 ms je Bild in 4K. Je 95-m-Feld ein Hingucker (Findling, Windwurf, Holzplatz) bricht die Eintönigkeit.
- **Reihenfolge der Bauschritte:** Wege und Plätze, Uferform, Höhen aller Listen nachziehen, Bodenrechnung prüfen und Listen berichtigen, dann erst Büschel und Waldboden planen, dann setzen. Wählt ein Planer nach geänderten Höhen andere Orte, müssen auch dessen Karten (Pfade) neu gestempelt werden.
- **Alte Hilfsschritte stilllegen.** Ein Reparaturschritt vom Vorabend rechnete mit einer inzwischen veralteten Karte und verschob 5.400 richtige Steine. Jede Reparatur prüft zuerst, ob ihre Grundlage noch gilt, sonst bricht sie ab.

- **Scans immer erst als Bogen ansehen, dann einbauen (27.12.2026, 06:23).** Von 43 neu geladenen „Stämmen, Stubben und Ästen“ taugten nur 18: Elf hießen „Tree Trunk“, waren aber hohle, glatt abgeschnittene Rohre (Unterteile zum Zusammensetzen, von oben sieht man hinein), sieben waren ausgeschnittene Bodenplatten mit etwas Holz darauf, sechs Äste standen senkrecht auf der Spitze, ein Stein war beiger Sandstein statt Granit. Maße und Namen verraten das nicht, ein gemeinsames Vorschaubild in einer Minute schon.
- **Auch alte Steine nachprüfen.** Ein Scan namens „Granite Boulder“ war ein kleiner Stein auf einer rostbraunen Nadelplatte und lag schon 10.429-mal in der Welt, am Ufer sogar im Wasser. Im Wald fiel die Platte nicht auf, im hellen Flachwasser sofort. Bogen für ALLE verwendeten Scans anlegen, nicht nur für neue, und ein Tauschskript nach jedem Setzen laufen lassen.
- **Ufer mit Saum statt Kante.** Zwischen Wasser und Moos fehlt im Rohzustand fast immer der Bewuchs, es bleibt ein heller Streifen aus Fels oder Sand. In Schweden wachsen Heide, Gagel, Blaubeere, Segge und Weiden bis an die Wasserlinie und neigen sich darüber, dunkler Torf reicht bis unter Wasser. Im Spiel bestätigt (590.541 Pflanzen an 236 km Ufer, Bildrate unverändert, weil fast alles vorhandene Modelle mit kurzer Sichtweite sind). Stücke von 20 bis 120 m mit verschiedener Stimmung, dazwischen bewusst blanker Fels und Sandbuchten, Zugänge zu Stegen und Rastplätzen frei.

- **Kontrollfahrt an ungesehenen Orten.** Wer immer dieselben Stellen fotografiert, sieht seine Fehler nicht mehr. 60 gerechnete Blicke mit mindestens 400 m Abstand zu allen früheren, Augenhöhe, freie Sicht, Sonne seitlich, dazu acht Blicke nach außen am Kartenrand, brachten in einer Stunde fünf weltweite Fehler: 3 m hohes Gras in Mooren, alle Bäche fast trocken (eine spätere Glättung hatte die Rinnen gefüllt), graue Stümpfe, Moosteppiche ohne Baum, kein Land hinter der Kante. Auswerten lässt man sie von jemandem, der die Welt nicht gebaut hat.
- **Jede neue Pflanzung gegen eine Wassertiefenkarte prüfen,** nicht nur gegen „Boden über null“. 176 von 38.495 neuen Kiefern standen in Waldseen, die eine eigene Spiegelhöhe haben. Eine fertige Karte der Wassertiefe (Hauptsee und Waldgewässer) nimmt allen Planern diese Rechnung ab.
- **Spätere Glättung zerstört frühere Rinnen.** Wird das Gelände nachträglich geglättet, müssen alle Ebenen, die sich darauf beziehen (Bäche, Gräben, Wege), neu gerechnet werden. Prüfzahl: mittlere Wassertiefe je Bach vor und nach jeder Höhenänderung.

### Nachtrag 31.12.2026: Pflanzen richtig beleuchten und Weltkorrekturen halten
- **Zweiseitige Pflanzen nie spiegeln.** Abwechslung über Drehung, Neigung, Größe und Modell. Gespiegelte Blätter bekommen in Unreal 5.9 kein Sonnenlicht und wirken wie verkohlt.
- **Schwarz in der Sonne, richtig in `viewmode unlit`** heißt: Es fehlt Licht, nicht Farbe. Zuerst Normalen und Spiegelung prüfen, dann Schattenregler.
- **Eine leere Prüfkarte genügt nicht,** wenn die Pflanzen erst beim Setzen gedreht oder gespiegelt werden. Immer auch dort ansehen, wo sie wirklich stehen.
- **Bäume an Hängen einzeln per Strahl nach unten messen** (geht für Millionen Stück in Sekunden) und alles über 8 cm Luft absenken; liegende Stämme an mindestens 15 Punkten der Unterkante prüfen. Nach jedem neuen Weg die Bäume im Lichtraum erneut suchen, die alte Räumliste kennt ihn nicht.
- **Jede Weltkorrektur wiederholbar ablegen** (Ort statt Nummer, 3 cm genau, Trockenlauf als Vorgabe), sonst kommt der Fehler beim nächsten Setzen zurück.

### Nachtrag 31.12.2026, abends: was einen zweiten oder dritten Anlauf brauchte
- **Gescannte Wurzelanläufe am Hang kippen.** Waagerecht gesetzt hängen sie talseitig in der Luft (bis 53 cm) und sehen aus wie eine runde Platte unter dem Baum. 22.324 von 56.022 hatten über 3 cm Luft. Nach dem Gelände neigen und bis unter den tiefsten Punkt senken; für schlanke Arten wie Birke schmaler und niedriger. Im Spiel bestätigt. [M]
- **Nach jedem Abtrag die Bäume daneben senken.** Junge Bäume an nachträglich gebauten Wegen standen bis 57 cm über dem Boden und endeten „glatt abgeschnitten“. [M]
- **Äste im Lichtraum: drehen, tauschen, rücken, nicht fällen.** Mit der echten Form jedes Baums gerechnet (Spur plus 0,4 m je Seite, 2,8 m hoch) ragten 716 Bäume in 15 Wege. 240 ließen sich drehen, 162 gegen ein gleich hohes Exemplar tauschen, 311 bis 1,5 m rücken. Der Wald bleibt dicht. [M]
- **Wald braucht alle Altersstufen.** Nur 2,4 % der 1,48 Mio. Bäume waren unter 3 m, bei Fichte, Birke, Espe und Erle keiner: Das wirkt wie eine Plantage. An Wegen sind 20 bis 30 % glaubwürdig. 364.000 Jungbäume kosteten im Mittel 0,14 ms je Bild (Spitze 0,42 am Ufer). [M] Junge Bäume aus Wuchsvorlagen derselben Art, nicht aus verkleinerten alten.
- **Wasser im Graben nie als starren Spiegel in den Bodenstoff malen.** Ganz glatt und ohne Eigenfarbe zeigt es selbst im Wald den hellen Himmel und wirkt wie Eis oder Schnee. Dunkle Eigenfarbe, Durchsicht und feine Kräusel. [E, im Spiel bestätigt]
- **Häuser stehen im Boden.** Putz- oder Holzsockel bis unter das Gelände ziehen. Ein zurückgesetztes Fundament im Schatten liest das Auge als Spalt, das Haus „schwebt“ (4 cm genügten). Lose Sockelsteine gegen die Wand prüfen, sie stachen durch die Bretter. [E]
- **Bordstein, Pflaster und Rasenkante aus einzelnen Steinen und Halmen,** nicht als glattes Band mit Textur: ein ganzer Ortskern (3.362 Bordsteine, 109.924 Pflastersteine, 5.279 Grasorte) lief danach mit 71 bis 72 echten fps zu Fuß. Kübel und Beete mit Scans bepflanzen. [M]
- **Schrift auf Holz ins Netz vertiefen** (3 bis 5 mm, Rand dunkel). Aufgemalt wirkt sie wie ein Aufkleber. Auf hellem Holz bleibt sie auch im Gegenlicht lesbar. [E]
- **Belagwechsel mit dem Gestein der Straße bestreuen:** brauner Kies auf grauem Asphalt sieht aus wie ein Krümelband. Fahrspuren fast frei lassen (245 auf 2 Steine). [M]
- **Bahnnetz vor dem Bau durch ein Prüfskript schicken.** Bahnübergänge lagen mitten in Bahnsteigen, ein Halt auf einer Brücke, einer in der Weiche, Neigungen waren zu steil: 200 Auffälligkeiten, nach der Korrektur 15 ohne echten Fehler. Prüfen mit der Länge des längsten Zugs: Kein Übergang darf unter dem stehenden Zug liegen. Danach fuhren Züge, Schranken und wartender Verkehr im Spiel richtig. [M]
- **Fertige Pakete verschwinden leicht.** Bordsteine, leere Kübel und sechs Geländestücke lagen teils tagelang fertig gerechnet und uneingebaut da und wurden als Bildfehler gemeldet. Jede Lieferung hat eine Zeile „eingebaut am“. [E]

## 12. Vertiefungen

**Schneller Einstieg für ein neues Projekt:** `unreal-3d-welt-lernmomente.md` (erst so, dann so).

Weltbau und Leistung: `unreal-weltbau-leistung-und-stabilitaet.md` · Bildruhe: `unreal-bildqualitaet.md` · Boden und Wald: `unreal-boden-streu-und-wald.md`, `naturwelt-waldboden-und-vegetation-schweden.md` · Wasser: `naturwelt-see-wasser-und-wellen.md`, `naturwelt-seegrund.md`, `naturwelt-schaum-und-gischt.md` · Wolken und Wetter: `unreal-wolken.md`, `naturwelt-wetter-licht-himmel.md`, `naturwelt-wettersystem.md` · Wind: `naturwelt-wind-und-bewegung.md` · Häuser: `gebaeude-westschweden-blender-unreal.md` · Ferne: `unreal-fernsicht-und-kameraeffekte.md`.

## Graskarten: Sicherung, Reihenfolge, Kontrolle (01.01.2027)
Bodenstoff, Geländeteile und Graskarten sind EIN Arbeitsschritt: Sicherung der Karte, bauen, Bilder laden, Graskarten rechnen, speichern, `Werkzeuge/unreal-graskarten/grasnaht.py` (Soll 0 kaputt), Fotos mit und ohne Gras an drei Orten. Sieht ein Wald plötzlich dünner aus als geplant, zuerst die Graskarten prüfen, nicht die Bepflanzung ändern: Falsche Höhen vergraben Pflanzen, ohne dass etwas fehlt. Schnelllösung: bugs/gaming/unreal-engine.md Nr. 151.

## Waldboden wirkt leer, obwohl überall etwas wächst (02.01.2027, Unreal 5.9, gezählt und am Foto geprüft)
- **Symptom:** Am Wegrand ist es dicht, dahinter stehen einzelne Büsche auf leerem Moos. Gezählt: 68 % des Moosbodens im Kiefernwald ohne Pflanze.
- **Ursache:** Nicht fehlende Karten, sondern viele kleine Abzüge hintereinander (Fleckenregel, Licht, Fels, Ausdünnen) und zu kurze Sichtweiten der kleinsten Triebe (rund 11 m).
- **Was half:** ein eigener Zusatz mit eigener Saat in ZUSAMMENHÄNGENDEN Flecken von 2 bis 12 m (Preiselbeere, Blaubeere, Heide auf Kuppen), innen dicht, am Rand ausfransend, dazwischen Moosgassen; Ferne mit weniger, aber größeren Büscheln bis 35 oder 60 m. Gerechnet 68 auf 27 % (normal) und 18 % (ultra), alte Pflanzen bleiben bitgleich stehen.
- **Zielwert vorgeben:** Der erste Anlauf war sauber, senkte den Anteil aber nur um einen Prozentpunkt. Erst der Auftrag mit Zahl („höchstens 40 % offen, mindestens 35 m weit“) brachte sichtbare Wirkung.
- **Preis beachten:** Im Bild sechs Orte mit 4K-Foto vorher und nachher; Zahl der Bauteile kostet zusätzlich Zeit auf dem Rechenfaden, nicht nur auf der Grafikkarte.

## Kahle Gegend auffüllen, ohne neu zu bauen (02.01.2027, Unreal 5.9)
- **Symptom:** Ein später angehängter Kartenteil (Bergland, 31 km Trails) bleibt kahl, weil ein Neubau der Kacheln spätere Durchgänge (Gras, Halme, Tauschlisten) löschen würde.
- **Was half:** neue Bäume in die VORHANDENEN Bauteile derselben Art setzen (keine zusätzlichen bewegten Bauteile, also kein Preis auf dem Rechenfaden), Felsen und Holz in einen eigenen Ordner, dazu die Wuchskarte nur als Datendatei ändern. 9.048 Bäume, 2.914 Blöcke, 758 Stück Holz auf acht Kacheln, gerechnet null Verstöße auf Trails und Sprüngen.
- **Kennung je Kachel nur aus den eigenen Daten bilden.** Steckt eine gemeinsame Liste darin, gelten nach jeder kleinen Änderung alle Kacheln als veraltet.
- **Sicherung immer frisch und mit Prüfsumme:** Eine alte Sicherung nach einem Neubau zurückzuspielen, zerstört den Neubau.

## Hangboden wirkt verwaschen und in Streifen gezogen (02.01.2027, Unreal 5.9; Lösung gerechnet, im Spiel noch zu prüfen)
- **Symptom:** Moos und Steinchen an Böschungen ab rund 20 Grad sehen verschmiert aus, im Flachen ist derselbe Boden scharf. Mit und ohne Bodenplatten gleich.
- **Ursache:** Die großen Lagen werden an Hängen schräg projiziert, die später ergänzten Feinschichten aber weiter von oben (bis 1,5- bis 5-fach gestreckt an kleinen Flanken). Dazu verliert das lineare Mischen mehrerer Projektionen 27 bis 32 % Kontrast, und jenseits von 30 m gilt wieder nur die Sicht von oben.
- **Abhilfe:** schmale Übergangszone (19 bis 26 Grad), dieselbe schräge Projektion auch für die Feinschichten, Kontrast nach dem Mischen wiederherstellen; Bodenplatten nach der wirklichen Dreiecksneigung sperren. Ausnahme: die Normale, die zur Geländeverschiebung gehört, bleibt von oben, sonst steht das Licht 4 bis 7 Grad falsch.
- **Regel:** Jede neue Bodenschicht muss dieselbe Projektion benutzen wie die Lagen darunter.
- **Wuchs- und Maskenkarten veralten still:** Nach jedem größeren Pflanzdurchgang prüfen, ob alle Flächen einen Eintrag haben. Bei uns fehlten 1.239 von 2.764 ha Wald in der Wuchskarte, dort wuchs kein Waldboden.

## Kahle Einzelstellen bekommen eigenen Inhalt (02.01.2027, gezählt und gerechnet, im Spiel noch zu prüfen)
- **Symptom:** Auch eine dicht bepflanzte Karte hat Strecken, an denen nichts den Blick hält.
- **Vorgehen:** Detailatlas je Wegstück rechnen, die 30 ärmsten Stellen mit echter Vorbeikommwahrscheinlichkeit wählen, jeder EINEN eigenen Inhalt geben (Windwurf, Steinmauer, Biberplatz, Blumenwiese, Hexenring …), keiner doppelt. 25.948 Teile, 18 bis 35 Bauteile je Stelle, fast nur ruhende Netze, gerechnet höchstens 0,1 ms; Atlaswert in der Mitte 11 auf 52 %.
- **Nebenfund zählt oft mehr als der Auftrag:** Dieselbe Zählung zeigte, dass der Waldboden auf 1.239 ha ganz fehlte.

## Hausmodelle nachbessern, ohne alte Korrekturen zu verlieren (02.01.2027, gemessen)
- **Symptom:** Nach einem Neubau aus den Bauskripten stimmen die Anbauten, aber Putzschürzen und Millimeterkorrekturen gegen Flimmern sind weg; nah am Haus erscheint trotzdem die alte Wand.
- **Ursache:** Frühere Korrekturen wurden nur am fertigen Modell gemacht, nie im Bauskript. Und das Spiel hat zwei Fassungen je Haus: Außenhülle für die Ferne, begehbare Fassung in der Nähe.
- **Was half:** nur die geänderten Dreiecke in das vorhandene Modell tauschen (18 von 19 Hüllen unter 0,05 Quadratmeter Abweichung); immer beide Fassungen ändern; im Spiel aus der Nähe UND aus der Ferne ansehen.
- **Regel:** Jede Korrektur am Modell gehört auch ins Bauskript, sonst nimmt sie der nächste Neubau zurück.

## Häuser und Wege am Hang: feste Längen und feste Breiten (02.01.2027, gezählt; Korrektur noch im Spiel zu prüfen)
- **Symptom:** Fallrohre, Geländerpfosten und Holzstapel enden in der Luft; Pflanzen wachsen mitten auf breiten Trails.
- **Ursache:** Feste Längen am Hang. Das Modell kennt das Gelände nicht: Rohre endeten 15 bis 35 cm unter dem Haus, an 298 Häusern blieben über 25 cm Luft, höchstens 5,1 m. Der Trailschutz nahm überall 0,6 m halbe Breite an, die Sprungstrecken sind bis 3 m breit: 408 Teile auf der Spur.
- **Was hilft:** Bauteile, die den Boden berühren sollen, tief genug ins Gelände ziehen (wie den Sockel); Schutzflächen aus der echten Breite je Querreihe rechnen, nie aus einer festen Zahl.
- **Spiegelbildliche Teile** (Streben links und rechts) nie mit demselben Kreuzprodukt drehen: eine Seite kippt. Prüfung: beide Seiten müssen auf 2 mm spiegelgleich liegen.
- **Prüfung ohne KI:** Unterkante jedes Bauteils gegen das Gelände an jedem Standort rechnen, Grenze 25 cm; Zahl der Teile auf jeder Trailspur muss 0 sein.

## Liegendes Holz muss aufliegen, Pflanzen rücken statt verschwinden (02.01.2027, gezählt; Bild noch zu prüfen)
- **Symptom:** Stämme und Äste liegen mit Luft darunter, Pflanzen wachsen aus blankem Fels und durch Stämme.
- **Ursache:** Die Prüfung auf Luft unter dem Holz war mit „mal 0“ abgeschaltet, vermutlich wegen gebogener Äste. 66.023 Stämme lagen falsch auf.
- **Regel Holz:** Eigene Biegung erlauben, wenn das Holz an zwei Stellen mit mindestens halber Länge Abstand aufliegt; dicke Stämme höchstens 8 cm Luft, freie Enden höchstens 12 cm. Erst tiefer setzen oder drehen, dann weglassen (808 von 66.000).
- **Regel Pflanzen:** Beim Freihalten um Dinge nie nur löschen. Sperren mit Abstand machten kahle Ringe um jeden Stein. Pflanzen an den nächsten freien Platz rücken, die Zahl je 20-m-Feld muss gleich bleiben.
