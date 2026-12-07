# DMZ-Karte (DmzKarte) – Projektregeln

Windows-App (.NET 10 WPF + WebView2): interaktive Karte der MW4-DMZ-Karte Hajin. Die Oberfläche liegt in `web/` und wird über den virtuellen Host `https://dmz.karte/` geladen.

## Version (Regel 6)
`<Version>` in `DmzKarte.csproj`, Form `1.0.0`, pro Commit die letzte Stelle +1. Den Zeitstempel setzt der Bau. Die App zeigt beides unter „Info“ und unten links.

## Bauen und installieren
`pwsh -File publish.ps1` baut, installiert nach `%LOCALAPPDATA%\Programs\DmzKarte`, legt „DMZ-Karte Hajin“ im Startmenü und auf dem Desktop an und startet die App. Prüfbau: `dotnet build`.

## Daten
- `web/data.js` Grunddaten + Orte + Zonen, `data-terrain.js` schematisches Gelände, `data-markers.js`, `data-keys.js`, `data-routes.js`.
- Weltmaß: 400 je Rasterfeld; Spalte A = X 0…400, Zeile r = Y (r−1)·400 … r·400.
- Exakte Positionen (`w`) stammen aus metaradar.gg / dmzmap.com: X = 39·x%, Y = 680 + 28,5·y% (dmzmap-Prozent); metaradar-Pixel: X = 39·(px−758)/25,13, Y = 680 + 28,5·(py−1471)/18,01. Trifft alle 138 Rasterangaben.
- Sicherheit je Marker: hoch = Fan-Koordinate, mittel = Gebäude/Feld belegt, niedrig = nur Feld.
- Kein Spielbild im Repo. Der Nutzer kann einen eigenen Tac-Map-Screenshot laden (IndexedDB, nur lokal), Ausrichtung per Zitadelle + NuriGO Mall.
- Nach jeder Datenänderung `node tools/pruefen.js` ausführen (Marker auf Land, IDs eindeutig, Verweise gültig); es muss „Probleme 0“ melden.
