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

### Wahl aus dem Lager (ohne Rückfrage)

1. Bestes Material für den Zweck nach der Tabelle bestimmen.
2. Steht es in der Zeile LAGER von `profile.mjs` ohne „NICHT DRUCKBAR“: nehmen. Das Filamentprofil steht hinter dem Pfeil. Nach dem Probeschnitt (Schritt 6) prüfen, ob eine einzelne Spule reicht (bei mehreren Spulen die größte, nicht die Summe), mit etwa 10 % Reserve.
3. Sonst: das zweitbeste Material wählen, das im LAGER liegt und für den Zweck noch taugt, und drucken. In `begruendung` steht dann ein Satz: „Besser wäre <Material>, weil …; nachkaufen lohnt sich. Eingestellt ist <Lager-Material>, weil …“.
4. Taugt nichts im Lager für den Zweck (etwa draußen in der Sonne, aber nur PLA da): trotzdem das am wenigsten schlechte einstellen, den Nachteil klar nennen und das richtige Material zum Nachkauf empfehlen.
5. Bei gleich gutem Material lieber die Spule mit mehr Rest. Farbe nur beachten, wenn Frank sie nennt oder die Optik zählt.

## Druckprofil und Werte nach Schwerpunkt

Frank nennt, worauf es ankommt. Bei mehreren Schwerpunkten gilt der erstgenannte, die anderen so weit wie möglich.

| Schwerpunkt | Druckprofil (aus der Liste) | Eigene Werte in `einstellungen` |
|---|---|---|
| Passgenauigkeit | 0,15 oder 0,20 mm, STRUCTURAL oder BALANCED | `perimeters: 3`; Spiel im Modell, nicht im Slicer |
| Optik, feine Oberfläche | kleinste verfügbare Schichthöhe (0,10 oder 0,15 mm), FAST DETAIL oder BALANCED | `seam_position: "rear"`; bei großer ebener Oberseite `ironing: 1` |
| Stabilität | 0,20 mm STRUCTURAL | `perimeters: 4`, `fill_density: "30%"` bis `"40%"`, `fill_pattern: "gyroid"`, `top_solid_layers` und `bottom_solid_layers: 5` |
| Tempo | größte Schichthöhe, SPEED oder DRAFT | `fill_density: "10%"`, `perimeters: 2` |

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
  "einstellungen": { "perimeters": 3, "fill_density": "20%", "support_material": 0 },
  "begruendung": [
    "PETG, weil das Teil am Fenster Wärme abbekommt.",
    "0,20 mm STRUCTURAL: maßhaltig, Druckzeit etwa 40 Minuten."
  ]
}
```

- `drucker` ist das Druckerprofil, das `profile.mjs` in der Zeile DRUCKERPROFIL nennt.
- `begruendung` steht für Frank auf der Seite: zwei bis vier kurze Sätze, warum Material und Profil so gewählt sind.
- Die Seite sendet erst, wenn `drucker`, `druckprofil` und `material` gültig sind.
- Bei einem Auftrag aus dem Drucker-Skill in Jarvis kommt `"drucker_id": "<Kennung aus dem Auftrag>"` dazu. Damit gleicht der Helfer Modell und Maße mit dem Handy ab.
