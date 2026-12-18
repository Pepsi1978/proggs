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
- Liegend auf der Vorderseite drucken, ohne Stützen. Dann liegen die Stifte waagerecht und brechen nicht an den Schichtgrenzen ab.
- PETG ist zäher als PLA und klemmt besser im Holz. 100 % Füllung für die Stifte (oder 4–5 Wände).
- Klemmt der Stift zu stark oder zu schwach: `stift_uebermass` ändern (Standard 0,30 mm).
- Sehr dünne Löcher (unter 4 mm) ergeben dünne Stifte. Bohrst du die Löcher auf 5 mm auf, werden sie deutlich stabiler.
