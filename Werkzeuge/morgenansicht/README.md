# Morgenansicht und Bildschau

Für Projekte, die über Nacht weiterlaufen: eine lokale Seite, die jeden Morgen gleich aufgebaut ist, und eine Vollbildschau für Vergleichsbilder und Vergleichsvideos. Nichts geht ins Netz.

Gebraucht werden Python 3.12 oder neuer mit Pillow, ffmpeg, Node 22 oder neuer und Chrome. Daten liegen im Ordner `daten` neben den Programmen; ein anderer Ort geht über die Umgebungsvariable `MORGEN_WURZEL`.

## In fünf Schritten
1. `python -X utf8 dienst.py` starten (nur dieser Rechner, http://127.0.0.1:8795).
2. `python -X utf8 ansicht.py muster daten/ausgabe.json`, dann ausfüllen. Ohne Angaben zeigt `ansicht.py` alle Felder.
3. Jedes Bild ansehen, danach `ansicht.py gesehen daten/ausgabe.json`.
4. `ansicht.py pruefe daten/ausgabe.json`, bis „KEINE LÜCKEN“ dasteht.
5. `ansicht.py bau daten/ausgabe.json`. Die alte Seite wandert ins Archiv, danach prüft ein unsichtbares Chrome Regler, große Ansicht, Videos und das schmale Fenster.

## Fester Aufbau
Kopf mit Datum, Uhrzeit und drei Sätzen, über Nacht verbessert, Vergleiche mit Schieberegler, Videos, fps, bitte bestätigen, offene Aufgaben, Leistung der KI-Helfer, Code-Prüfungen, Start. Fehlt etwas, steht dort ein ehrlicher Satz.

## Regel: Beschriftet wird nur, was zu sehen ist
Zwei Beschriftungen verwirren, sobald nur ein Bild zu sehen ist. Unter jedem Vergleich steht darum am Rand genau ein Zustand („Du siehst: NACHHER, … Anders ist: …“), dazwischen beide mit ihrer Seite. Jedes Schild hängt an seinem Bildteil und verschwindet mit ihm, vorher orange, nachher blau, immer mit Wort. Pflicht je Bildpaar: `name_vorher`, `name_nachher` und `anders` (ein Satz). Die Prüfung verweigert sonst, die Probe zählt die sichtbaren Schilder ganz links, in der Mitte und ganz rechts.

## Bildschau
`python -X utf8 bildschau.py <name> <plan.json> --auf` zeigt jede Einstellung einzeln im Vollbild. „Löschen“ fragt nach und entfernt nur diesen Ordner, „Behalten“ nimmt ihn vom Aufräumen aus. Alles andere löscht der Dienst nach 24 Stunden. `schau_aufraeumen.py` ohne Angaben ist ein Trockenlauf.

## Schutz beim Löschen
Nur Namen aus Buchstaben ohne Umlaute, Ziffern, `_` und `-`. Nur POST vom eigenen Rechner, mit geprüfter Herkunft und einem Zeichen, das nur die ausgelieferte Seite kennt. Verknüpfungen werden nie verfolgt. Eigene Ordner, die nie angefasst werden dürfen, gehören in `TABU`.

## Lehren
- Seiten als `file://` dürfen nichts an den Dienst schicken. Darum öffnet die Bildschau sich über den Dienst.
- Ohne Teilabrufe (Range) kann man in Videos nicht springen, der einfache Python-Server kann das nicht von selbst.
- Vor dem Löschen muss die Seite ihre Videos loslassen, sonst hält Windows die Dateien fest.
- Unsichtbares Chrome erlaubt kein echtes Vollbild. Die Probe prüft deshalb, ob die Ansicht das Fenster füllt und Vollbild mit gültigem Klick anfordert.
- Startskripte von Dauerdiensten nie mit eingesammelter Ausgabe aufrufen (`capture_output`): Der Dienst erbt die Leitung, und der Aufrufer wartet auch nach Ablauf der Zeitgrenze weiter.
- Vorschläge aus Protokollen sind Rohtext. Die Prüfung lässt die Seite erst durch, wenn jeder in einen Satz gefasst ist.
