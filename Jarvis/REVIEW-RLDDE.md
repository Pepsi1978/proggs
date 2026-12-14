# Sehr ausführliches Review RLDDE: CAD Skill 3D-Ansicht, Passproben, Freiform

## Umfang

`/code-review max --max-findings 100` (Claude Code, eigenständiger Review-Agent) über die Commits `6d55ebeeb` (Android 1.8.1070), `e9fdbcc55` (Android 1.8.1071), `d774ab597` (Windows 1.0.50) und `a639ccd4c` (Mac 1.0.94): Geometrie und Einheiten, Plattformgleichheit, Bedienung und Vollbild, Rendering-Last, Regressionen. Ergebnis: 9 Befunde, alle „important“; keine Füllbefunde.

Nicht vom Review erfasst (danach entstanden, aus Geräte- und Sichttests): Beschriftungsversatz der Maße (1.8.1075 / 1.0.52 / 1.0.96), Mac-Fenstergröße und Ladeanzeige (1.0.97), glatte Normalen und weiches Minimum der Freiform (1.8.1076 / 1.0.53 / 1.0.97), Hinweis- und Astra-Texte (1.8.1077 / 1.0.54 / 1.0.98). Abgesichert durch die Kerntests (Android 23, Mac-Selbsttest 56) und PrusaSlicer `--info`.

## Befunde und Korrekturen

| Nr. | Fundstelle | Fehlerpfad | Korrektur (Android 1.8.1072/1.8.1074, Windows 1.0.51, Mac 1.0.95) |
|---|---|---|---|
| 1 | Mac `CadAnsicht.swift` | Zwei Teile mit gleichem Namen und gleicher Version öffneten dasselbe Fenster (Erkennung am Titel). | Fenster je Ablage-Eintrag und Version. |
| 2 | `Raum3D` alle | 1:1 stimmte nur in der Mittelebene; Ober- und Unterseite wichen bis etwa 18 % ab. | 1:1 mit engem Öffnungswinkel 3° (unter 2 % bei 30 mm Höhe), Nah-/Fernebene passend. |
| 3 | `Vorschau3D` alle | Zoomen im 1:1 sprang, weil der Abstand auf 1,2…8 geklemmt wurde. | `zoomen` dehnt die Grenzen auf den bisherigen Abstand; Übergang auf gleich große Darstellung. |
| 4 | Android/Mac Kamera | Sehr kleine Teile verschwanden im 1:1 hinter der festen Fernebene 50. | Fernebene wandert mit (`fern(abstand)`). |
| 5 | `treffer` alle | Tipp knapp neben ein kleines Loch traf die Deckfläche (ohne Merkmal) und wählte nichts. | Dreieck ohne Merkmal beendet die Suche nicht; danach Öffnungsscheiben bzw. Ankernähe. |
| 6 | Kalibrierdialog alle | 85,6-mm-Linie passte nicht auf das Außendisplay des Fold. | Bezug 53,98 mm (Karte hochkant), wenn die Breite nicht reicht. |
| 7 | Android Vollbild | Bedienknöpfe lagen unter Status- und Navigationsleiste. | Vollbild-Dialog mit Systemleisten-Abstand. |
| 8 | Android `CadBildschirm` | Vollbild ging nach einem Widerspruch später ungefragt wieder auf. | Vollbild schließt, sobald kein Modell baubar ist. |
| 9 | `Passprobe.drehProbe` alle | Kante knapp innerhalb des Bands ließ einen nicht druckbaren Splitter (< 2 mm). | Schnittebene wandert auf die Kante. Regressionstest `keinSplitterAmBandrand`. |

## Tests nach den Korrekturen

Android `PassprobeTest`, `FreiformTest`, `ReviewFixTest`, `CadKernTest`: 23/23 grün. Mac-Selbsttest 56/56. Windows: Bau am Mac grün (kein Testprojekt, nicht ausgeführt).
