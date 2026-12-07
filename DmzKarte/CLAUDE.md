# DMZ-Karte (DmzKarte) – Projektregeln

Windows-App (.NET 10 WPF + WebView2): interaktive Karte der MW4-DMZ-Karte Hajin. Die Oberfläche liegt in `web/` und wird über den virtuellen Host `https://dmz.karte/` geladen.

## Version (Regel 6)
`<Version>` in `DmzKarte.csproj`, Form `1.0.0`, pro Commit die letzte Stelle +1. Den Zeitstempel setzt der Bau. Die App zeigt beides unter „Info“ und unten links.

## Android (Fold 8) – `android/`
- Kotlin-Rahmen (`MainActivity`, WebView + `WebViewAssetLoader`) um dieselbe Oberfläche: `DmzKarte/web` wird per `sourceSets.assets` eingebunden, nichts kopieren.
- Version nur im Versionslog `android/app/src/main/assets/versionslog.json` (Regel 19). Ändert ein Commit `web/`, bekommen beide Apps ihren Bump (csproj + Versionslog).
- Brücke `AndroidHost` ↔ `web/host-shim.js` bildet `window.chrome.webview` nach: `fullscreen:`, `saveImg:`/`loadImg` (Sicherung in `filesDir`), `saveText:` (Export), `capture:` (auf Android abgelehnt).
- Bau: `cd android; .\gradlew.bat assembleDebug` (gemeinsamer Debug-Key, keine signingConfig). Installation auf Handy + Tablet: `Werkzeuge/adb-wlan/auf-beide.sh`, danach Skill `apk-update`.

## Bauen und installieren
`pwsh -File publish.ps1` baut, installiert nach `%LOCALAPPDATA%\Programs\DmzKarte`, legt „DMZ-Karte Hajin“ im Startmenü und auf dem Desktop an und startet die App. Prüfbau: `dotnet build`.

## Hintergrund: nur die Originalkarte (Wunsch Frank, 07.12.2026)
- Hauptweg: Knopf „Aus dem Spiel aufnehmen“ – die App minimiert sich 6 s und fotografiert per BitBlt den Monitor unter dem Mauszeiger (nur Bildschirmfoto, kein Zugriff auf Spielprozess oder -dateien); gespeichert wird erst nach der 2-Klick-Ausrichtung. Daneben Datei, Drag & Drop oder Strg+V. Gespeichert in IndexedDB, nur lokal. Bekannte Kartenbilder (Seitenverhältnis + Pixelbreite, `meta.imgFrames`) sitzen sofort, der Knopf „Standardrahmen“ stellt deren Rahmen wieder her; alle anderen Bilder (Aufnahmen, Screenshots) werden immer per 2 Klicks (Zitadelle, NuriGO Mall) ausgerichtet und erst danach gespeichert.
- Nie ein Spielbild ins Repo oder in die App legen (Urheberrecht, Repo ist auf GitHub).
- Sicherung nur lokal: `%LOCALAPPDATA%\DmzKarte\Originalkarte\originalkarte.json` (+ Bilddatei). Ist IndexedDB leer, lädt die App von dort (Nachrichten `saveImg:`/`loadImg`/`openImgDir`).
- Volle Auflösung: Link auf `meta.fullMapUrl` (dmzcodex 4096×4096); der Nutzer kopiert das Bild selbst (Strg+V). Bekannte Bildformate werden am Seitenverhältnis erkannt (`meta.imgFrames`) und sitzen ohne Ausrichten.
- Es gibt keine eigene Geländezeichnung mehr (`data-terrain.js` gelöscht); `buildTerrain` erzeugt nur noch Gefahrenzonen und Raster.
- Spielinterne Dateien nie auslesen oder entpacken (Anti-Cheat, Nutzungsbedingungen); das Original kommt nur über Bildschirmaufnahme bzw. Screenshot.

## Daten
- `web/data.js` Grunddaten + Orte + Zonen, `data-markers.js`, `data-keys.js`, `data-routes.js`.
- Weltmaß: 400 je Rasterfeld; Spalte A = X 0…400, Zeile r = Y (r−1)·400 … r·400.
- Exakte Positionen (`w`) stammen aus den Fan-Karten (alle drei teilen dieselben Positionen):
  - dmzmap.com-Prozent: X = 39·x%, Y = 680 + 28,5·y%
  - metaradar.gg-Pixel: X = 39·(px−758)/25,13, Y = 680 + 28,5·(py−1471)/18,01 (trifft 138/138 Rasterangaben)
  - dmzcodex.com/map-Prozent (`left/top` der `.mk`-Knöpfe): X = 63,5602·x − 1176,03, Y = 64,8043·y − 1647,04 (Compounds Restfehler 0)
- Sicherheit je Marker: hoch = Fan-Koordinate, mittel = Gebäude/Feld belegt, niedrig = nur Feld.
- Nach jeder Datenänderung `node tools/pruefen.js` ausführen (im Raster, IDs eindeutig, Verweise gültig); es muss „Probleme 0“ melden.
