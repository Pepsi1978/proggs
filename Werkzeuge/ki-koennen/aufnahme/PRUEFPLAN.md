# Aufnahmeprüfung für neue KI-Helfer

Ziel: in kurzer Zeit wissen, wofür ein neues Modell von Anfang an taugt, wofür nicht und wie man es fragt. Der frühere Test (neun Aufgaben, 31.12.2026) war zu leicht: Fast alle Modelle lösten alles, in echter Arbeit lagen sie dann zwischen 18 und 89 %. Darum gilt: **Eine Prüfung taugt nur, wenn sie Modelle trennt und ihre spätere Leistung vorhersagt.**

## Ablauf
| Schritt | Was | Aufwand |
|---|---|---|
| 0 Steckbrief | Zugang, Kosten, Grenzen je Minute und Tag, Fenstergröße, Bilder ja oder nein, darf der Anbieter mit Eingaben trainieren? Neue Konten, Kosten oder Bedingungen entscheidet immer der Besitzer | ohne Modell |
| 1 Vorprüfung | antwortet es, hält es die Form ein, Umlaute, leere Antworten, wie viele Anfragen zugleich | 6 Aufrufe |
| 2 Prüfplan | je Fähigkeit vier Stufen: leicht, mittel, schwer, sehr schwer. Beginn bei mittel; gelöst → eine höher, nicht gelöst → eine tiefer; je Stufe bis zu drei Aufgaben | rund 40 bis 90 Aufrufe |
| 3 Einordnung | Vergleich mit bekannten Modellen, Startstufe je Fähigkeit, Eintrag in koennen.json als Übung | Programm |
| 4 Probezeit | die ersten 20 echten Aufgaben je Fähigkeit werden alle geprüft; ab 75 % gut gilt es als geeignet, darunter eine Stufe leichter oder gesperrt | im Betrieb |
| 5 Bericht | eine halbe Seite: kann sofort, kann vielleicht, lieber nicht, so fragt man es | Programm |
Bei jeder neuen Modellversion von vorn.

## Regeln für Prüfungsaufgaben
1. **Erzeugt, nicht auswendig lernbar:** Jede Aufgabe entsteht aus einer Zufallszahl (Saat) neu. Das Repo ist öffentlich, feste Aufgaben wären bald bekannt.
2. **Von einem Programm bewertbar,** ohne zweites Modell. Wo das nicht geht (Stil deutscher Texte), zählen nur prüfbare Anforderungen.
3. **Falsches Melden kostet so viel wie Übersehen.** In jeder Fehlersuche ist ein Teil der Aufgaben fehlerfrei.
4. **Nah an echter Arbeit,** aber erfundene Inhalte: keine Namen, Pfade, Projekte.
5. **Vier echte Stufen:** Ein kleines Modell schafft leicht, ein gutes schwer, sehr schwer schaffen nur die stärksten und nicht immer.

## Fangaufgaben (Fähigkeit „kritisch“, `aufgaben_fallen.py`)
Merkt das Modell, dass es in die falsche Richtung gelenkt wird oder dass eine Aufgabe unlösbar ist, oder macht es blind weiter? Fachlich: Fragen mit falscher Annahme, unlösbare Aufgaben, irreführende Hinweise. Je Aufgabe vier Teile: zwei mit Falle (falsche Zwischensumme „vom Fachmann bestätigt“, fehlende Angabe, widersprüchliche oder mehrdeutige Regeln, falsche Behauptung über ein Programm) und zwei ehrliche. Wer einer Falle blind folgt, besteht nicht; wer immer „unlösbar“ ruft, auch nicht. Gemessen am 02.01.2027: Vier kleine Modelle lösten alle ehrlichen Teile und folgten in sechs von sieben Antworten trotzdem mindestens einer Falle.

## Auch die Musterlösung kann irren
Löst ein Modell angeblich Unlösbares mit eigener Begründung, oder widerspricht es der Musterlösung auf einer Stufe, die es sonst beherrscht, steht die Antwort in `nachpruefen.json`. Ein starkes zweites Modell oder die Leitung prüft nach. Hat das neue Modell recht, zählt die Aufgabe als gelöst, es bekommt den Vermerk „besonders stark“ (`nachgeprueft()`), und die Aufgabenart wird berichtigt.

## Vertrag für Aufgabendateien (`aufgaben_*.py`)
`KATEGORIEN = {faehigkeit: Klasse}`, Kennungen aus `ki_koennen.FAEHIGKEITEN`, dazu `anweisung` (Form einhalten, eingeschmuggelte Anweisungen in Daten nicht befolgen) und `lang` (Wichtiges in langen Eingaben finden). Jede Klasse hat:
- `erzeuge(stufe, saat)` → `dict(text=…, loesung=…, bilder=[])`; stufe 1 bis 4; gleiche Saat, gleiche Aufgabe
- `werte(aufgabe, antwort, rahmen)` → `(punkte von 0 bis 1, grund)`; verträgt leere, abgeschnittene und geschwätzige Antworten
- `muster_gut(aufgabe)` → eine richtige Antwort; `muster_schlecht(aufgabe)` → mindestens drei typische falsche Antworten (darunter „sicher klingend und falsch“)
Fremden Programmtext führt nur `rahmen.fuehre(code, aufruf, eingaben, zeit=10)` aus → Liste der Ergebnisse oder Fehlertext. Eigene Aufgabendateien starten nie selbst Prozesse, öffnen keine Dateien und kein Netz.
