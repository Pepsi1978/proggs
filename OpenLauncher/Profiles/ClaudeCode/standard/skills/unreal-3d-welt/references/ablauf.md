# Aufträge, Pakete, Bauzüge, Prüffahrten

## Auftrag (Datei `<nachricht>.md`, für Partner und Helfer gleich)
```
# <Thema>, <Datum Uhrzeit>
Ziel: ein Satz, woran man im Spiel sieht, dass es gelungen ist.
Wortlaut des Besitzers: „…“ (Fahrplan Nr. …)
Stand: was schon versucht wurde, mit Dateien und Messwerten. Keine Vermutung als Tatsache ausgeben.
Fundstellen: Dateien mit Pfad und Zeile, Bilder, Filme (vorher auf Kennzeichen und Gesichter geprüft)
Grenzen: was bleibt, wie es ist; Kosten an Bildzeit; welche Dateien anderen gehören
Abgabe: Paket (uebernehmen.py, EINBAU.md) oder Bericht; höchstens … Zeilen Antwort
Prüfwerte: womit du belegst, dass es stimmt
```
Einbauauftrag statt Paket: ausdrücklich dazuschreiben, welche Dateien geändert werden dürfen und dass `schreibrecht.py` benutzt wird.

## Paket
- `uebernehmen.py` ohne `--los`: nur Trockenlauf, zeigt jede Datei und Stelle. Mit `--los`: Prüfsumme des erwarteten Standes, Sicherung, Änderung, Kontrolle.
- Hat sich eine Zieldatei inzwischen geändert: zusammenführen; bei Widerspruch anhalten, nie überschreiben.
- Der Rückweg stellt den Stand davor her und ist einmal ausprobiert.
- Bauskripte trennen: leere Karte (Importe, Stoffe) und große Karte (Setzen).

## Bauzug als wartende Kette
Ein Skript je Zug, der Reihe nach:
1. warten, bis der vorige Zug „FERTIG“ meldet und Unreal zu ist
2. alle Pakete trocken prüfen, dann mit `--los` übernehmen
3. einmal bauen, Bauprotokoll auf Fehler lesen
4. Skripte in Unreal ausführen, sichern, Unreal schließen
5. Prüffahrten starten, „FERTIG“ melden

- Jedes Warten hat eine Zeitgrenze und endet sonst mit „HALT: Grund“. Nach einem HALT läuft der nächste Zug nicht los.
- Vor dem Start den ganzen Zug mit `trockenlauf/trockenlauf.py` und die Unreal-Skripte mit `skriptregeln.py pruefen` durchspielen.
- Nie zwei Bauten zugleich, nie bauen oder setzen, während der Besitzer spielt oder im Editor ist.
- Den nächsten Zug vorbereiten, während der jetzige läuft. So steht der Bau nie, auch nachts.
- Erfolg am Inhalt prüfen, nicht nur am Rückgabewert: neue Zeitstempel, erwartete Anzahl, keine Fehlerzeile.
- Quelltext nur ändern, wenn kein Bau läuft (`schreibrecht.py` meldet sonst WARTEN).

## Prüffahrt
- Feste Strecken und Blickpunkte mit Zeitliste, damit vorher und nachher vergleichbar sind; Auflösung und Einstellungen wie beim Besitzer.
- Je Punkt mindestens ein Bild; bei Bewegung, Licht und Flackern ein Film. Tag, Dämmerung, Nacht und Regen, wo es zählt.
- Bild in Ausschnitten selbst ansehen: Schwebt etwas? Steckt etwas ineinander? Kacheln, gestreckte Texturen, Wiederholung? Passt der Maßstab?
- Leistung mitmessen: Bildzeit im Mittel und in den Spitzen, Ruckler, Grafikspeicher.
- Was die Prüffahrt nicht zeigen kann (Ton, Gefühl der Tasten), im Fahrplan als „Urteil des Besitzers offen“ führen.

## Ergebnis eines Partners prüfen
1. Antwort und Dateien lesen. Behauptungen an Stichproben nachmessen, Quellen auf Datum und Fassung ansehen.
2. Vergleich vorher und nachher verlangen, wenn Leistung oder Aussehen betroffen ist.
3. Buch in `Zwischenspeicher/schreibrecht/buch.jsonl` lesen: Was wurde wirklich geändert? Sicherung vorhanden?
4. Brauchbar: Fahrplan und nächster Zug. Unbrauchbar: gezielte Rückfrage im selben Thema, nicht von vorn beginnen.
