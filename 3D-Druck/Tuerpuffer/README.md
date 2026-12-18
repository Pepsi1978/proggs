# Türpuffer ohne Stößel, mit Dübelstiften

Nachbau des grauen Doppel-Türdämpfers als 3D-Druck:
- vorne **ohne** die zwei Stößel (glatte Front, massiver Block)
- unten **zwei angeformte Dübelstifte** (Achtkant mit Widerhaken-Ringen) statt zwei Schrauben.
  Sie werden in die vorhandenen Schraubenlöcher im Brett gedrückt.

## Dateien
| Datei | Inhalt |
|---|---|
| `tuerpuffer.scad` | Parametrische CAD-Vorlage (OpenSCAD). **Einzige Maßquelle**, Buchstaben A … R oben in der Datei |
| `bauen.py` | Baut aus der `.scad` alles neu: Maßblatt, STL-Dateien, Vorschaubilder |
| `ausgabe/massblatt.png` | Maßblatt mit Buchstaben und Messanleitung |
| `ausgabe/tuerpuffer_drucklage.stl` | **Zum Drucken**: liegt auf der glatten Vorderseite |
| `ausgabe/tuerpuffer.stl` | Gleiches Modell in Einbaulage |

## Ablauf
1. Mit dem Messschieber die Werte A … R laut Maßblatt messen. Lochabstand: J (Außenkante–Außenkante) und Q (Innenkante–Innenkante), Mitte–Mitte rechnet das Programm selbst.
2. Werte zurückmelden („A=…, B=…“). Sie werden in `tuerpuffer.scad` eingetragen.
3. `python3 bauen.py` baut Maßblatt und STL neu.

## Druckhinweise
- Liegend auf der Vorderseite drucken. Dann liegen die Stifte waagerecht und brechen nicht an den Schichtgrenzen ab.
- Die Stifte stehen dabei waagerecht ca. 3 mm über dem Druckbett in der Luft: Stützen „Nur auf dem Druckbett“ einschalten.

## PrusaSlicer
1. `ausgabe/tuerpuffer_drucklage.stl` öffnen (Strg+I). Nicht drehen – die glatte Vorderseite liegt schon unten.
2. Rechts oben den **Expertenmodus** einschalten. Filament: PETG, Schichthöhe 0,20 mm (QUALITY).
3. **Stützmaterial: „Nur auf dem Druckbett“**.
4. Druckeinstellungen → Schichten und Umfänge: **Umfänge 4** (macht die Stifte praktisch massiv). Füllung 30–40 %.
5. Optional Rand (Brim) 3–5 mm, falls PETG schlecht haftet.
6. Slicen, Vorschau prüfen (Stifte massiv, Stützen nur unter den Stiften), G-Code exportieren bzw. an den Drucker senden.
- PETG ist zäher als PLA und klemmt besser im Holz. 100 % Füllung für die Stifte (oder 4–5 Wände).
- Klemmt der Stift zu stark oder zu schwach: `stift_uebermass` ändern (Standard 0,30 mm).
- Sehr dünne Löcher (unter 4 mm) ergeben dünne Stifte. Bohrst du die Löcher auf 5 mm auf, werden sie deutlich stabiler.
