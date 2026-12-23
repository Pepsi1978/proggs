# Foto zu 3D

Macht aus einem oder mehreren Fotos ein geschlossenes 3D-Modell für den Drucker. Alles rechnet auf dem Power-PC, kein Foto verlässt den Rechner.

## So benutzt du es

1. **Starten:** „Foto zu 3D“ auf dem Desktop doppelklicken. Der Browser öffnet sich von selbst.
2. **Fotos einfügen:** Ein Foto in „Vorne“ ziehen oder das Feld anklicken. Für mehrere Blickwinkel auch „Seite“, „Hinten“ und „Andere Seite“ füllen. Liegt ein Foto im falschen Feld, zieh es ins richtige.
3. **„3D-Modell erzeugen“** klicken.
   Klappt es einmal nicht, steht der Grund dort, und „Neuer Versuch“ nimmt dieselben Fotos noch einmal.
4. **Ansehen:** Modell mit der Maus drehen. Gefällt es nicht, erzeugt „Neuer Versuch“ aus denselben Fotos eine andere Fassung.
5. **Größe wählen:** Höhe in Millimetern eintragen, bei wackeligen Pfoten „Mit Sockel“ nehmen, „Übernehmen“ klicken.
6. **„In PrusaSlicer öffnen“** klicken. Dort Filament und Druckprofil wählen, slicen, drucken.

**In PrusaSlicer:** Figuren haben Überhänge (Kinn, Bauch, Schwanz). Stell „Stützen“ auf „Überall“ und bei den Stützen den Stil „Organisch“ ein. Die lassen sich leicht abbrechen.

## Gute Fotos von einer Katze

- Die ganze Katze ist im Bild, mit Ohren, Pfoten und Schwanz. Was fehlt, erfindet das Programm.
- Kamera auf Höhe der Katze, nicht von oben.
- Pfoten sichtbar, also nicht im hohen Gras und nicht halb in einer Decke.
- Helles, gleichmäßiges Licht und ein Hintergrund, von dem sie sich abhebt. Den Hintergrund entfernt das Programm selbst.
- Sitzend gelingt am besten.
- Mehrere Fotos helfen nur, wenn sie überall gleich sitzt. Hat sie sich zwischendurch bewegt, ist ein einzelnes gutes Foto besser.

## Gut zu wissen

- **Genauigkeit:** „Schnell“ zum Ausprobieren, „Fein“ für den endgültigen Druck.
- **Farbe:** Es entsteht nur die Form, keine Bemalung.
- **Ablage:** Alle Modelle liegen unter `3D-Druck\Figuren` im Benutzerordner, jedes in einem eigenen Ordner mit Fotos, STL und 3MF. Was du nicht mehr brauchst, kannst du dort löschen.
- **Beenden:** Einfach den Browser-Tab schließen. Nach 5 Minuten ohne Auftrag wird die Grafikkarte frei, nach einer Stunde beendet sich das Programm.
- **Meldung „Grafikspeicher reicht nicht“:** Spiele oder andere KI-Programme schließen und noch einmal versuchen.
- **Lizenz:** Hunyuan3D gehört Tencent und liegt nicht in diesem Repo. Es gilt Tencents eigene Lizenz, die unter anderem die EU ausschließt. Text: `%LOCALAPPDATA%\Foto3D\modelle\tencent\Hunyuan3D-2.1\LICENSE`.

## Technik

| Teil | Wo |
|---|---|
| Programm | `3D-Druck/Foto3D/app` (dieses Repo), Version in `pyproject.toml` |
| Python, Modelle, Tencent-Code | `%LOCALAPPDATA%\Foto3D` (nicht im Repo) |
| Neu einrichten oder reparieren | `pwsh -File 3D-Druck/Foto3D/einrichten.ps1` |
| Protokoll | `%LOCALAPPDATA%\Foto3D\server.log` |

Ein Foto rechnet Hunyuan3D 2.1, mehrere rechnet Hunyuan3D-2mv, weil 2.1 nur ein einzelnes Bild versteht. Danach entfernt `druckfertig.py` lose Teile und Hohlräume, stellt das Modell gerade hin, skaliert es und prüft mit Manifold und PrusaSlicer, ob es geschlossen ist.

**Anschluss für den Drucker-Skill** (nur auf diesem Rechner, `http://127.0.0.1:8093`):

- `POST /api/auftrag`: Formular mit `vorne`, wahlweise `links`, `hinten`, `rechts` (Dateien), `name`, `hoehe`, `qualitaet` (`schnell`, `standard`, `fein`), `standflaeche` (`flach`, `sockel`, `keine`). Antwort enthält `id`.
- `GET /api/auftrag/{id}`: `stand` ist `laeuft`, `fertig` oder `fehler`, dazu `anteil` und `text`.
- `GET /datei/{id}/modell.stl` oder `modell.3mf`: fertige Datei in Millimetern, Z zeigt nach oben.
