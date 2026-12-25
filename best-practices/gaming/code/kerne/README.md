# Rechenkerne für eine Naturwelt (reines C++20, ohne Unreal)

Stand 25.12.2026. Mit MSVC geprüft (`cl /Zs /std:c++20 /EHsc /utf-8 *.cpp`). In einem Unreal-Modul liegen sie unverändert, die Unreal-Klassen sind nur dünne Hüllen.

| Kern | Inhalt | Geprüft gegen |
|---|---|---|
| `SeeKern` | Wellenfeld aus zwölf Längen, Wasserspiegel, Geländehöhe mit Relief | Material-Quelltext, 12.000 Punkte, höchstens 0,26 cm |
| `WetterModell`, `WetterKern` | Hochs, Tiefs, Fronten, Schauer- und Gewitterzellen, Nebel, langsame und schnelle Böen | Python-Vorlage, 2.796 Zeitpunkte ohne Abweichung; Klimadaten |
| `HimmelKern` | Sonne, Mond, Sterndrehung | Python-Vorlage |
| `BlitzKern` | verzweigter Blitzkanal, Mehrfachentladungen, Donnerlaufzeit | Sichtprüfung steht aus |
| `KlangKern` | Klangregie: Lautstärke je Schicht, Ereignisse, Klangfarbe | Python-Vorlage, je 9.000 Takte |
| `UntergrundKern` | Untergrund unter dem Fuß für Schritte | Karten |
| `BootKern`, `BootUmfeld` | Schlauchboot mit sechs Freiheitsgraden, Paddel, Abdrift, Kentern, Wasser im Boot | Tiefgang 7,5 cm bei 95 kg, Rollzeit 1,23 s (IMO-Formel 1,24), 4 km/h |
| `AngelKern` | Rute als Biegelinie, Wurf, Lauftiefe, Bremse, Drill, Schnur | Wurfweiten 33 bis 38 m |
| `FischKern` | neun Arten, Standorte, Beißlaune | Kuparinen 2010, Netzfänge, Wassertemperaturen |
| `FeuerKern` | Lagerfeuer je Scheit: Masse, Feuchte, Glut, Flammenhöhe, Licht, Rauch, Funken, Holz sägen und trocknen | 38 Prüfungen, davon 18 im Bereich der Quelle (Tabelle in `naturwelt-lagerfeuer-und-kochen.md`) |
| `KochKern` | Garen in elf Schichten, Pfanne, Topf, Spirituskocher | Garzeiten und Kocherangaben |

Wichtige Lehren:
- **Mitbewegtes Wasser auf Weltachsen rechnen,** nicht auf gekippten Bootsachsen: sonst wird jede Hebebewegung zu Vortrieb.
- **Munk-Moment nicht vergessen:** Ohne es treibt ein Rumpf mit großer Finne vor dem Wind her statt quer.
- **Kern ohne Engine schreiben:** So lässt er sich in Sekunden gegen Messwerte und gegen die Python-Vorlage prüfen, ohne Editor.
