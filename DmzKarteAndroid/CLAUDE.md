# DMZ-Karte Android (DmzKarteAndroid) – Projektregeln

Android-App (Fold 8) zur Windows-App `../DmzKarte`. Kotlin-Rahmen (`MainActivity`: WebView + `WebViewAssetLoader`) um dieselbe Oberfläche: `../DmzKarte/web` wird per `sourceSets.assets` eingebunden, nie kopieren. Änderungen an der Oberfläche passieren in `DmzKarte/web` und betreffen beide Apps (dann beide Versionen anheben: `DmzKarte.csproj` und hier den Versionslog).

- Version nur im Versionslog `app/src/main/assets/versionslog.json` (Profilregel 19).
- Brücke `AndroidHost` ↔ `DmzKarte/web/host-shim.js` bildet `window.chrome.webview` nach: `fullscreen:`, `saveImg:`/`loadImg` (Sicherung in `filesDir`), `saveText:` (Export), `capture:` (auf Android abgelehnt).
- Bau: `.\gradlew.bat assembleDebug` (gemeinsamer Debug-Key, keine signingConfig). Installation: Handy + Tablet über `Werkzeuge/adb-wlan/auf-beide.sh`, danach Skill `apk-update` mit Projekt `DmzKarteAndroid`.
- Kein Spielbild in App oder Repo; die Originalkarte lädt der Nutzer selbst (Bild auswählen).
