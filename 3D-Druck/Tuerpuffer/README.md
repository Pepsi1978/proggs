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
| `ausgabe/vorschau_schnitt.png` | Aufgeschnittene Ansicht mit Hohlraum |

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
4. Druckeinstellungen → Füllung: **100 %**. Das Modell ist innen schon hohl (Hohlraum mit 45°-Dach), gespart wird dadurch. Stifte, Laschen und die 4 mm dicke Vorderseite bleiben massiv.
5. Optional Rand (Brim) 3–5 mm, falls PETG schlecht haftet.
6. Slicen, Vorschau prüfen (Stifte massiv, Stützen nur unter den Stiften), G-Code exportieren bzw. an den Drucker senden.
- PETG ist zäher als PLA und klemmt besser im Holz. Füllung 100 %: Der Block ist im Modell schon hohl (ca. 12,5 g statt 18,9 g PETG).
- Wandstärken des Hohlraums stehen in `tuerpuffer.scad` unter „Hohlraum“ (`hohl = false` macht den Block wieder massiv).
- Klemmt der Stift zu stark oder zu schwach: `stift_uebermass` ändern (Standard 0,30 mm).
- Sehr dünne Löcher (unter 4 mm) ergeben dünne Stifte. Bohrst du die Löcher auf 5 mm auf, werden sie deutlich stabiler.
