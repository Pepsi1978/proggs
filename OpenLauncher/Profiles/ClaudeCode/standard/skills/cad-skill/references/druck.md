# Material und Druckeinstellungen

Gewählt wird nur, was `node scripts/profile.mjs` für die eingebaute Düse ausgibt. Düse und Lager liest das Skript selbst aus Prusa Connect. Profilnamen exakt übernehmen, nie aus dem Gedächtnis schreiben.

## Material nach Einsatzzweck

| Einsatz | Material | Hinweise für den CORE One+ |
|---|---|---|
| Innen, Deko, Halter ohne Wärme, Prototyp | PLA | Tür offen oder Deckel ab, sonst verstopft die Düse durch Wärmestau |
| Innen mit etwas Wärme (bis etwa 70 °C), Funktionsteile, feuchte Räume | PETG | Standard für Funktionsteile, zäh, wenig Geruch |
| Draußen, Sonne, Auto, bis etwa 100 °C | ASA | geschlossen drucken, Filter an, danach lüften; große flache Teile können sich verziehen |
| Weich, rutschfest, dämpfend (Füße, Dichtungen, Hüllen) | TPU 95A (fest), 85A (weich) | vorher trocknen, weiches TPU direkt von der Spule in den Extruder |
| Hohe Last und Wärme | PC Blend, PA | vorher trocknen; Verzug bei großen Teilen, weil die Kammer nur über das Bett heizt |
| Sehr steif | Sorten mit Carbon- oder Glasfaser | nur mit gehärteter Düse: Zeile DRUCKER IN CONNECT sagt „gehärtet“ oder „nicht gehärtet“ |

### Auswahl für Frank (eingelegt zuerst)

Die Bewertung unten bereitet die Frage „Welches Filament?“ vor (SKILL.md, Schritt 3). Das eingelegte Filament (Zeile EINGELEGT) zuerst bewerten: Taugt es, ist es die Empfehlung, damit Frank nicht umspulen muss. Angeboten werden sonst nur Lagerspulen, die für den Zweck gut geeignet sind. Bewertung so:

1. Bestes Material für den Zweck nach der Tabelle bestimmen. Als vorhanden gilt, was eingelegt ist (EINGELEGT) oder im LAGER liegt.
2. Eingelegtes Filament einstufen: **gut** (das beste oder gleich gut), **geht mit Einschränkung** (taugt, aber ein anderes wäre besser, etwa PETG statt PLA für Deko: druckt etwas fädiger) oder **ungeeignet** (falsche Tabellenzeile, etwa PLA für draußen, oder NICHT DRUCKBAR). Gut oder mit Einschränkung: erste Antwort mit „(Empfohlen)“. Ungeeignet: nicht anbieten, in der Frage den Grund nennen. EINGELEGT „nichts“ oder „unbekannt“: nur Lagerspulen.
3. Lagerspulen anbieten, die für den Zweck gut geeignet sind (ohne „NICHT DRUCKBAR“). Die eingelegte NFC-Spule steht im LAGER mit drin: nicht doppelt anbieten, eine weitere Spule desselben Materials nur, wenn es sie gibt. Bei gleichem Material jede Farbe als eigene Antwort mit Gramm, höchstens vier Antworten; sonst die mit mehr Rest. Ob die Spule reicht, prüft erst Schritt 6; vorher nur Spulen unter etwa 50 g weglassen.
4. Ohne eingelegtes, taugliches Filament: die beste Lagerspule bekommt „(Empfohlen)“.
5. Gibt es nichts Gutes (Eingelegtes ungeeignet, LAGER leer, unbekannt oder ohne Passendes): als Antworten das am wenigsten schlechte Vorhandene mit seinem Nachteil und „Erst <bestes Material> nachkaufen“ (dann nichts weiter vorbereiten, nur den Nachkauf nennen). So hat die Frage immer mindestens zwei Antworten.
6. Nachkauf nur empfehlen, wenn das beste Material weder eingelegt ist noch im LAGER liegt; in `begruendung` dann ein Satz: „Besser wäre <Material>, weil …; nachkaufen lohnt sich.“
7. Filamentprofil: bei einer Lagerspule das hinter ihrem Pfeil, beim eingelegten das hinter dem Pfeil in EINGELEGT.

## Außenschicht: beste Optik als Standard

Die Antwort auf „Wie fein soll die Außenschicht sein?“ legt die Schichthöhe fest, immer, auch wenn die Schwerpunkt-Tabelle unten etwas anderes nahelegt. Standard ist die feinste Höhe mit Profil („Sehr fein“); gröber nur, wenn Frank das ausdrücklich wählt. Der Schwerpunkt bestimmt nur, welches Profil dieser Höhe du nimmst:

| Antwort | Schichthöhe | Druckprofil (Beispiel CORE One HF0.4) |
|---|---|---|
| Sehr fein (0,10 mm), Vorgabe | 0,10 mm | 0.10mm FAST DETAIL |
| Fein (0,15 mm) | 0,15 mm | 0.15mm BALANCED oder STRUCTURAL |
| Standard (0,20 mm) | 0,20 mm | 0.20mm SPEED, BALANCED oder STRUCTURAL |
| Grob (0,28 mm) | 0,28 mm | 0.28mm DRAFT |

Gibt es für die gewählte Höhe kein Druckprofil der eingebauten Düse, nimm die nächstliegende Höhe aus DRUCKPROFILE und sag Frank das in einem Satz. Profilnamen nie erfinden.

## Feste Druckregel (setzt der Code, geht `auftrag.json` vor)

`einstellungenErzeugen` in `scripts/lib/prusa.mjs` (Funktion `druckregelAnwenden`) setzt bei **jedem** Druck, für PrusaSlicer und Prusa Connect gleichermaßen, unabhängig davon, was in `einstellungen` steht:

- Außenhaut (Wände, Ober- und Unterseiten) in der gewählten feinen Schichthöhe, für eine schöne Optik.
- Füllung innen über mehrere Schichten kombiniert, so dick wie die Düse erlaubt: `automatic_infill_combination = 1`, `infill_every_layers` = Düsendurchmesser (höchstens `max_layer_height` des Druckers) geteilt durch die Schichthöhe, abgerundet, und `automatic_infill_combination_max_layer_height` = genau diese Dicke in mm. Bei 0,10 mm und 0,4-mm-Düse sind das 3 Schichten, 0,30 mm dick (Grenze des CORE One). Mit dem Werkswert „100%“ hätte PrusaSlicer 0,40 mm dicke Füllung gedruckt, über der Druckergrenze und mit schwacher Haftung.
- Füllung 15 bis 100 %: darunter hebt der Code auf 15 %, eine Zahl ohne „%“ liest er wie PrusaSlicer als Anteil (0.3 = 30 %). Im Vasenmodus (`spiral_vase`) bleibt die Füllung unberührt, dort gibt es keine.
- Bei 100 % wird jedes Muster außer `rectilinear`, `alignedrectilinear` und `concentric` zu `rectilinear`: PrusaSlicer lehnt gyroid massiv ab.
- Schwache Muster (`lightning`, `hilbertcurve`, `archimedeanchords`, `octagramspiral`) werden zu `gyroid`; alle anderen bleiben, wie gewählt.
- Bei 0,20 mm und mehr ist schon jede Schicht so dick, wie der CORE One zulässt (0,30 mm Grenze): Dann bleibt die Füllung einfach, die Kombination greift erst bei feineren Schichten.

Anlass: Beim Elefanten-Brillenhalter (0,10 mm, Lightning 8 %) wurde eine Ebene fehlerhaft, weil die innere Struktur zu dünn und schwach war. `pruefen.mjs` zeigt die wirksamen Werte in der Zeile `REGEL:`, mit `--slicen` misst es in `GEMESSEN:` die echte Dicke von Außenwand und Füllung im G-Code und meldet einen FEHLER, wenn die Kombination nicht greift. Fehlt nach einem PrusaSlicer-Update ein Schlüssel der Regel, bricht der Skill mit einem FEHLER ab, statt still falsch zu drucken. Neue 2.9.x-Fassungen empfiehlt ein HINWEIS; PrusaSlicer 3 liefert Profile und Einstellungen anders und darf 2.9.x nicht ersetzen (die Druckdateien des Skills öffnet es richtig).

## Außenwanddicke (Frank wählt, der Code setzt)

Drei Varianten: sehr dünn, normal, dick (für Teile, die stabiler sein müssen). Die Millimeter rechnet `auslegung.mjs` je Projekt nach Werkstoff und Last (unten), ohne Rechnung gelten die Werkswerte 0,8 / 1,6 / 5 mm. Frank wählt in den Rückfragen und jederzeit auf der Seite (Karte „Außenwand“); dort kann er auch die Millimeter aller drei Varianten ändern, für dieses Projekt.

In `auftrag.json` steht `"wand": { "variante": "normal", "mm": { "sehr_duenn": 0.9, "normal": 1.8, "dick": 3.2 } }` aus der Zeile AUFTRAG von `auslegung.mjs`; die Seite schreibt Franks Änderungen hinein. `wandAnwenden` in `scripts/lib/prusa.mjs` setzt daraus bei jedem Druck:

- `perimeters`: so viele Wände, dass ihre Gesamtbreite der Dicke am nächsten kommt (aus Düse, Extrusionsbreiten und Schichthöhe), mindestens 1;
- `top_solid_min_thickness` und `bottom_solid_min_thickness` = dieselbe Dicke, damit Ober- und Unterseite genauso stark sind; oben mindestens 1,2 mm, unten mindestens 0,8 mm, damit auch innenliegende obere Flächen geschlossen und ohne Löcher drucken.

Die Schichthöhe bleibt davon unberührt: Wände und Oberflächen druckt PrusaSlicer immer in der gewählten feinen Höhe, die Füllung innen nach der festen Druckregel oben. `perimeters` daher nie in `einstellungen` eintragen; die Wanddicke geht vor.

## Wand und Füllung nach Zweck (nie fragen, immer rechnen)

`scripts/auslegung.mjs` rechnet aus Werkstoff, Art und Größe der Last die nötige Wand, die drei Varianten und die Fülldichte. Grundsätze, nach denen es rechnet:

| Zweck | Wand normal | Füllung |
|---|---|---|
| Deko, Figur (muss Sturz vom Tisch und Daumendruck aushalten) | 1,2 mm (zäh) bzw. 1,6 mm (spröde, PLA), auf Wandlinien gerundet | 20 % gyroid, stützt auch innenliegende Deckflächen |
| Leichte Last (unter etwa 1 kg) | 1,6 mm | 25 % |
| Schlaufe, Öse (Zug) | aus dem nötigen Querschnitt je Strang | ab 10 kg 100 % (massiv), sonst 50 % |
| Haken, Arm (Biegung) | aus Biegemoment und Querschnitt | 35 bis 50 %, massiv, wenn die Wand fast den ganzen Querschnitt füllt |
| Füße, Unterlagen (Druck) | 1,6 mm | aus der Flächenpressung, bis 100 % |

Rechnung: Last × 1,5 (ruckartig × 2), Sicherheitsfaktor 2, Festigkeit quer zu den Schichten, wenn die Kraft die Schichten auseinanderziehen kann (Vorgabe). Hält ein Querschnitt selbst massiv nicht, meldet das Skript WARNUNG: dann das Modell dicker konstruieren. Ab etwa 20 kg Zug oder 10 kg Biegung empfiehlt es PC Blend oder PA. Bei Biegung nennt es die Durchbiegung (E-Modul, ruhende Last), mit `--temperatur` prüft es die Wärmefestigkeit am Einsatzort (10 °C Abstand, also strenger als die Spitzenwerte der Materialtabelle oben).

Innenliegende obere Flächen (Absätze, Deckel innen) bekommen immer mindestens 1,2 mm geschlossene Lagen (`top_solid_min_thickness`, setzt der Code) über mindestens 15 %, bei Deko 20 % Füllung, damit sie ohne Löcher schließen.

## Druckprofil und Werte nach Schwerpunkt

Frank nennt, worauf es ankommt. Bei mehreren Schwerpunkten gilt der erstgenannte, die anderen so weit wie möglich.

Die Schichthöhe steht schon fest (Außenhaut). Gibt es das genannte Profil in dieser Höhe nicht, nimm das nächstpassende derselben Höhe (Reihenfolge in der Spalte).

| Schwerpunkt | Profil in der gewählten Höhe | Eigene Werte in `einstellungen` |
|---|---|---|
| Passgenauigkeit | STRUCTURAL, sonst BALANCED, sonst FAST DETAIL | Spiel im Modell, nicht im Slicer |
| Optik, feine Oberfläche | FAST DETAIL, sonst BALANCED | `seam_position: "rear"`; bei großer ebener Oberseite `ironing: 1` |
| Stabilität | STRUCTURAL, sonst BALANCED, sonst FAST DETAIL | Außenwand „dick“ empfehlen, `fill_density: "30%"` bis `"40%"`, `fill_pattern: "gyroid"` |
| Tempo | SPEED, sonst DRAFT, sonst BALANCED, sonst FAST DETAIL | Infill nach Zweck |

Stützen:

- Keine nötig (Zeile ÜBERHÄNGE in `pruefen.mjs`, Normalfall bei guter Drucklage): `support_material: 0`. Das Feinprofil 0.10mm FAST DETAIL schaltet sie sonst halb ein (nur von Hand gemalte).
- Überall automatisch: `support_material: 1`, `support_material_auto: 1`.
- Nur vom Bett aus: zusätzlich `support_material_buildplate_only: 1`.

Rand gegen Ablösen (kleine Standfläche, ASA, PC): `brim_width: 5`.

Jeder Schlüssel muss in PrusaSlicer existieren. Nachsehen und Ausgangswerte lesen:

```
node scripts/profile.mjs --werte "<Druckprofil>" "<Filament>"
node scripts/profile.mjs --werte "<Druckprofil>" "<Filament>" --suche support
```

Im Projekt selbst ist `einstellungen.mjs` der kürzere Weg. Es kennt Beschreibung und erlaubte Werte jeder Einstellung der installierten Fassung und lehnt Unbekanntes und falsche Werte ab (PrusaSlicer ersetzte sie sonst still durch seine Vorgabe):

```
node scripts/einstellungen.mjs <Ordner>                                  Abweichungen vom Profil und wer sie gesetzt hat
node scripts/einstellungen.mjs <Ordner> --setze brim_width=5 ironing=1
node scripts/einstellungen.mjs <Ordner> --zurueck brim_width
node scripts/einstellungen.mjs --suche elephant                          englisch suchen, --erklaere <schluessel> zeigt alles
```

Nur Werte eintragen, die vom Profil abweichen sollen. Was das Profil schon richtig macht, bleibt weg.

## `auftrag.json`

```json
{
  "prioritaet": "Passgenauigkeit",
  "drucker": "Prusa CORE One HF0.4 nozzle",
  "druckprofil": "0.20mm STRUCTURAL @COREONE 0.4",
  "material": "Prusament PETG @COREONE HF0.4",
  "wand": { "variante": "normal", "mm": { "sehr_duenn": 0.9, "normal": 1.8, "dick": 3.2 } },
  "einstellungen": { "fill_pattern": "gyroid", "fill_density": "20%", "support_material": 0 },
  "begruendung": [
    "PETG, weil das Teil am Fenster Wärme abbekommt.",
    "0,20 mm STRUCTURAL: maßhaltig, Druckzeit etwa 40 Minuten."
  ]
}
```

- `drucker` ist das Druckerprofil, das `profile.mjs` in der Zeile DRUCKERPROFIL nennt.
- `begruendung` steht für Frank auf der Seite: zwei bis vier kurze Sätze, warum Material und Profil so gewählt sind.
- Die Seite sendet erst, wenn `drucker`, `druckprofil` und `material` gültig sind.
- `"drucker_id"`: bei einem Auftrag aus Jarvis die Kennung aus dem Auftrag, sonst trägt `seite.mjs` sie selbst ein. Eine vorhandene `drucker_id` beim Neuschreiben von `auftrag.json` immer übernehmen. Damit gleicht der Helfer Modell und Maße mit dem Handy ab.
