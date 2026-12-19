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

## Außenhaut fein, innen dick (immer)

Die Antwort auf „Wie fein soll die Außenhaut werden?“ legt die Schichthöhe fest, immer, auch wenn die Schwerpunkt-Tabelle unten etwas anderes nahelegt. Der Schwerpunkt bestimmt nur, welches Profil dieser Höhe du nimmst, und die eigenen Werte:

| Antwort | Schichthöhe | Druckprofil (Beispiel CORE One HF0.4) |
|---|---|---|
| Standard (0,20 mm), Vorgabe | 0,20 mm | 0.20mm SPEED, BALANCED oder STRUCTURAL |
| Fein (0,15 mm) | 0,15 mm | 0.15mm BALANCED oder STRUCTURAL |
| Ganz fein (0,10 mm) | 0,10 mm | 0.10mm FAST DETAIL |
| Grob und schnell (0,28 mm) | 0,28 mm | 0.28mm DRAFT |

Gibt es für die gewählte Höhe kein Druckprofil der eingebauten Düse, nimm die nächstliegende Höhe aus DRUCKPROFILE und sag Frank das in einem Satz. Profilnamen nie erfinden.

## Feste Druckregel (setzt der Code, geht `auftrag.json` vor)

`einstellungenErzeugen` in `scripts/lib/prusa.mjs` (Funktion `druckregelAnwenden`) setzt bei **jedem** Druck, für PrusaSlicer und Prusa Connect gleichermaßen, unabhängig davon, was in `einstellungen` steht:

- Außenhaut (Wände, Ober- und Unterseiten) in der gewählten feinen Schichthöhe, für eine schöne Optik.
- Füllung innen über mehrere Schichten kombiniert, so dick wie die Düse erlaubt: `automatic_infill_combination = 1`, `infill_every_layers` = Düsendurchmesser (höchstens `max_layer_height` des Druckers) geteilt durch die Schichthöhe, abgerundet, und `automatic_infill_combination_max_layer_height` = genau diese Dicke in mm. Bei 0,10 mm und 0,4-mm-Düse sind das 3 Schichten, 0,30 mm dick (Grenze des CORE One). Mit dem Werkswert „100%“ hätte PrusaSlicer 0,40 mm dicke Füllung gedruckt, über der Druckergrenze und mit schwacher Haftung.
- Füllung nie unter 15 %. Unter 15 % hebt der Code auf 15 %.
- Nur stabile Muster: gyroid, cubic, adaptivecubic, grid, triangles, stars, honeycomb, 3dhoneycomb. Alles andere (vor allem `lightning`) wird zu `gyroid`.

Anlass: Beim Elefanten-Brillenhalter (0,10 mm, Lightning 8 %) wurde eine Ebene fehlerhaft, weil die innere Struktur zu dünn und schwach war. `pruefen.mjs` zeigt die wirksamen Werte in der Zeile `REGEL:`, mit `--slicen` misst es in `GEMESSEN:` die echte Dicke von Außenwand und Füllung im G-Code und meldet einen FEHLER, wenn die Kombination nicht greift. Fehlt nach einem PrusaSlicer-Update ein Schlüssel der Regel, bricht der Skill mit einem FEHLER ab, statt still falsch zu drucken; die Zeile `PRUSASLICER:` nennt die installierte und die neueste Fassung.

## Außenwanddicke (Frank wählt, der Code setzt)

Drei Varianten: sehr dünn, normal, dick (für Teile, die stabiler sein müssen). Die Millimeter je Variante stehen in `~/.cad-skill/wanddicke.json` (Werkswerte 0,8 / 1,6 / 5 mm), `profile.mjs` nennt sie in der Zeile WANDDICKE. Frank wählt in den Rückfragen und jederzeit auf der Seite (Karte „Außenwand“), dort kann er auch die Millimeter aller drei Varianten ändern; geänderte Werte gelten dann für alle Projekte.

In `auftrag.json` steht `"wand": { "variante": "normal" }`, die Seite ergänzt `mm`. `wandAnwenden` in `scripts/lib/prusa.mjs` setzt daraus bei jedem Druck:

- `perimeters`: so viele Wände, dass ihre Gesamtbreite der Dicke am nächsten kommt (aus Düse, Extrusionsbreiten und Schichthöhe), mindestens 1;
- `top_solid_min_thickness` und `bottom_solid_min_thickness` = dieselbe Dicke, damit Ober- und Unterseite genauso stark sind.

Die Schichthöhe bleibt davon unberührt: Wände und Oberflächen druckt PrusaSlicer immer in der gewählten feinen Höhe, die Füllung innen nach der festen Druckregel oben. `perimeters` daher nie in `einstellungen` eintragen; die Wanddicke geht vor.

## Infill nach Zweck (nie fragen)

| Zweck | `fill_pattern` | `fill_density` |
|---|---|---|
| Deko, Figur, Halter ohne nennenswerte Last (Brillenhalter, Vase, Schild) | `gyroid` | `"15%"` |
| Leichte Last (Haken für Schlüssel, Kabelhalter) | `gyroid` | `"20%"` |
| Mittlere bis hohe Last | `gyroid` | `"25%"` bis `"40%"`, dazu Außenwand „dick“ |

Nie unter 15 % und nie `lightning`: Der Code würde es ohnehin überschreiben, also gleich richtig eintragen, damit `begruendung` stimmt.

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

- Keine nötig (Normalfall bei guter Drucklage): `support_material: 0`.
- Überall automatisch: `support_material: 1`, `support_material_auto: 1`.
- Nur vom Bett aus: zusätzlich `support_material_buildplate_only: 1`.

Rand gegen Ablösen (kleine Standfläche, ASA, PC): `brim_width: 5`.

Jeder Schlüssel muss in PrusaSlicer existieren. Nachsehen und Ausgangswerte lesen:

```
node scripts/profile.mjs --werte "<Druckprofil>" "<Filament>"
node scripts/profile.mjs --werte "<Druckprofil>" "<Filament>" --suche support
```

Nur Werte eintragen, die vom Profil abweichen sollen. Was das Profil schon richtig macht, bleibt weg.

## `auftrag.json`

```json
{
  "prioritaet": "Passgenauigkeit",
  "drucker": "Prusa CORE One HF0.4 nozzle",
  "druckprofil": "0.20mm STRUCTURAL @COREONE 0.4",
  "material": "Prusament PETG @COREONE HF0.4",
  "wand": { "variante": "normal" },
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
