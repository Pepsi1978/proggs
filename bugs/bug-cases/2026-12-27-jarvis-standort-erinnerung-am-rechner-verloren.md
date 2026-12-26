# Jarvis: Standort-Erinnerung verliert am Rechner ihren Ort oder wird still allgemein

- **Datum:** 27.12.2026
- **Betroffen:** JarvisMac bis 1.0.137 (behoben in 1.0.138), JarvisWindows bis mindestens 1.0.94 (noch offen: `Sources/Kern/ErinnerungWerkzeuge.cs`, `Allgemein = datum == null`)

## Symptom
1. „Erinnere mich, wenn ich bei Papa bin …“ am Rechner meldet Erfolg, gespeichert ist aber eine allgemeine Erinnerung. Sie löst am Ort nie aus.
2. Wird eine Standort-Erinnerung am Rechner per Sprache geändert (nur der Text), ist der Ort danach auf allen Geräten weg.

## Ursache
- Das Werkzeugschema kommt vom Handy und kennt `ort`, die Ausführung läuft aber lokal am Rechner. Der unbekannte Parameter wurde ohne Meldung übergangen.
- Die Desktop-Fassungen schreiben das gemeinsame Dokument immer ganz, aber nur mit den Feldern, die sie kennen. Das Handy ergänzt einen fehlenden Ort (`ortBehalten`, `ortVereint`), jedoch nur, wenn `allgemein` nicht gesetzt ist. `aendern` leitete `allgemein` aus dem fehlenden Datum ab und hebelte diesen Schutz aus.

## Lösung (Mac)
- `ort` und `ort_ausgeloest` stehen im Modell und gehen unverändert zurück.
- `anlegen` und `aendern` mit `ort` oder `minuten_nach_ankunft` führt das Handy aus (Adressen und Adresssuche liegen dort). Ohne Handy kommt ein Fehler, nie ein Ersatz.
- `allgemein` wird beim Ändern nie aus fehlenden Feldern abgeleitet, sondern vom bisherigen Stand übernommen.

## Vorbeugung
- Bekommt ein Handy-Werkzeug, das ein Rechner lokal ausführt (`AblageAbgleich.eigeneWerkzeuge`), einen neuen Parameter: im selben Auftrag dort einbauen oder den Aufruf ans Handy durchreichen. Unbekannte Parameter nie still übergehen.
- Bekommt ein gemeinsames Dokument ein neues Feld: Alle Fassungen müssen es mindestens unverändert mitführen.
- Prüfung: Dokument des Handys einlesen, wieder ausgeben und auf Gleichheit vergleichen.
