# Bug-Almanach: Spielkarten-Koordinaten in eigenen Kartentools (Stand 07.12.2026)

## 1. Marker um ein Feld versetzt
- **Symptom:** Orte landen im Nachbarfeld, oder zwei Quellen nennen für denselben Ort verschiedene Felder.
- **Ursache:** Die Fan-Seiten zählen die Zeilen unterschiedlich (1–9 oder 0–9) und geben Grenzlagen mal so, mal so an. Pixelwerte aus verschiedenen Quellen haben außerdem eigene Ursprünge.
- **Fix:** Nur Koordinaten einer Quelle nehmen und das Raster gegen alle ihre Feldangaben kalibrieren (Scan über Offset und Skala). Rechenwege aus verschiedenen Quellen nie mischen.

## 2. Fan-Seite liefert 403 an Skripte
- **Symptom:** `urllib`/curl auf metaradar.gg → HTTP 403.
- **Fix:** Über den Browser (Claude in Chrome) auslesen und die Ausgabe in Häppchen unter ~1.300 Zeichen aufteilen, weil die Werkzeugausgabe längere Texte stillschweigend abschneidet.

## 3. Marker im Wasser
- **Symptom:** Exfils, Lager oder Tankstellen erscheinen mitten im Fluss, weil die eigene Uferlinie geschätzt ist.
- **Fix:** Das Prüfskript testet jeden Marker gegen die Land-, See- und Flusspolygone (Flussbreite/2) und meldet ihn; dann das Ufer anpassen, nicht den Marker. Ausnahmen sind Brücken, Dämme und Boots-Tankstellen.

## 4. WebView2: Klick auf Marker kommt nicht an
- **Symptom:** Klicks auf SVG-Marker wählen nichts aus, die Auswahl springt zurück.
- **Ursache:** `setPointerCapture` schon bei `pointerdown` lenkt `pointerup` und `click` auf das SVG um.
- **Fix:** Den Pointer erst fangen, wenn die Ziehschwelle (4 px) überschritten ist.

## 6. Lokale Web-Oberfläche im Browser-Werkzeug ansehen
- Claude in Chrome öffnet keine `file://`-Adressen. Stattdessen `Start-Process python -ArgumentList '-m','http.server','<port>','--bind','127.0.0.1','--directory','<web>'` starten und `http://127.0.0.1:<port>/` öffnen.
- Zum Beenden die PID mit dem Muster `[h]ttp\.server` ermitteln und dann `Stop-Process -Id <pid>` ausführen. Ein Muster mit dem Befehlstext würde die eigene Shell treffen, das blockt der Hook.

## 7. Karte schwarz nach dem Ausblenden der Seitenleiste (CSS-Grid)
- **Symptom:** Ist die Seitenleiste per `display: none` ausgeblendet, bleibt die Kartenfläche schwarz (Breite 0).
- **Ursache:** Grid-Elemente ohne feste Spalte rutschen nach, die Karte landet in Spalte 1 mit 0 px.
- **Fix:** Jedem Element seine Spalte fest zuweisen (`grid-column: 1/2/3`).

## 8. Ordner verschieben schlägt fehl, Aufräumen löscht halb (Windows)
- **Symptom:** `git mv <ordner>` meldet „Permission denied“, ein folgendes `Remove-Item -Recurse` löscht einen Teil der Dateien und bricht dann ab.
- **Ursache:** Ein Prozess hält den Ordner offen (Gradle-/Kotlin-Daemon, Shell mit Arbeitsordner darin).
- **Fix:** Nie im selben Befehl nach einem fehlgeschlagenen Verschieben löschen. `gradlew --stop`, Arbeitsordner wechseln, Dateien einzeln per `git mv` verschieben (geht auch bei offenem Ordner); Verlorenes mit `git checkout -- <pfad>` zurückholen.

## 5. `e.currentTarget` ist in einem späteren Callback null
- **Fix:** Das Element vorher in eine Konstante legen (`const el = e.currentTarget`).
