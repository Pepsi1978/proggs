---
name: harness-flaschenhals
description: >
  Nächtliche Prüfung des ganzen Multi-Agenten-Harness (Harness 1): zählt Fehler, Fehlalarme und Engpässe der letzten 24 Stunden,
  sucht Logikfehler und Verschwendung im Code, behebt Bestätigtes selbst, prüft, ob frühere Verbesserungen gewirkt haben, und
  verbessert auch sich selbst. Läuft einmal in 24 Stunden mit Opus 5.6 xhigh. Auch auf Zuruf: „Harness prüfen“,
  „Harness-Flaschenhals“, „warum so viele Fehlalarme“, „was bremst den Harness“.
---

# Harness-Flaschenhals

Ein Durchlauf in 24 Stunden, der einzige, der den ganzen Harness prüft. Ziel: Der Harness lernt aus seinen Fehlern, löst immer weniger Fehlalarme aus und verbraucht für dieselbe Arbeit immer weniger Kontingent. Keine Arbeit am eigentlichen Projekt in diesem Lauf, keine Fragen an den Besitzer außer bei Kosten, Löschen fremder Dateien oder Sicherheit.
Werkzeug im Projekt von Harness 1: `python -X utf8 E:/SchwedischerSee/Werkzeug/harnesswacht.py` (unten `hw`). Ein anderer Harness braucht dieselben vier Ausgaben: Meldungen, Fehler, Messwerte, Dateiliste.

## 1. Messen (nur Programme, keine KI)
1. `hw stand`; läuft ein anderes Review, dessen Ende abwarten. Dann `hw bereite`: spiegelt den Code, schreibt `bilanz.txt` (Meldungen und Fehlalarme), `grenzen.txt` (feste Zahlen ohne Herkunft) und druckt den Auftrag.
2. `messen.py` (größter Engpass mit Zahl) und `fehlerwacht.py stand` (Fehlerarten mit verlorenen Minuten).
3. Protokoll des Harness: `python -X utf8 ~/proggs/Werkzeuge/harness-1/protokoll.py <Harness-Ordner>/protokoll.sqlite` (höchstens 25 Zeilen). Zuerst **zurückgekehrte** Fehler: Die frühere Reparatur traf die Ursache nicht. Dann schwere, dann häufige. Fehlt eine Ursache, hier klären und eintragen. Nach jeder Reparatur `behoben(nr, was, massnahme)`, nach jeder Umstellung `aenderung(…)` mit Zahl vorher.
4. Aus `massnahmen.json` daneben: jede offene Maßnahme gegen ihre Messzahl halten. Gewirkt → `wirkt`. Nach drei Nächten ohne Wirkung → zurücknehmen und Ursache neu suchen.

## 2. Betrieb: Was ging schief, was war Fehlalarm?
Für jede Alarmart mit Wiederholungen oder Fehlalarm-Urteil, die teuersten zuerst:
- Was geschah danach wirklich? Niemand handelte, weil nichts zu tun war → Fehlalarm. Jemand hätte handeln müssen → der Alarm war richtig, die Zuständigkeit fehlt.
- Ursache beheben, nicht die Meldung verstecken: Bedingung schärfen, gewollte Zustände erkennen (Pause, Umbau, Neustart), dieselbe Lage nur einmal melden. `meldefilter.py` ist das letzte Mittel.
- Gegenprobe ist Pflicht: Der echte Fehler, für den es den Alarm gibt, muss danach noch anschlagen. Ein stummer Wächter ist schlimmer als ein lauter.
- Urteil festhalten: `hw fehlalarm "<ART>" <Grund>` oder `hw echt "<ART>" <Grund>`.
Dasselbe für Fehlerarten: die drei mit den meisten verlorenen Minuten so beheben, dass sie nicht mehr möglich sind, statt nur vor ihnen zu warnen.

## 3. Code: Logikfehler, Engpässe, Wirtschaftlichkeit
Den gedruckten Auftrag ausführen: Skill `code-review xhigh --max-findings 35`, genau vier Unteragenten (zwei suchen, einer widerlegt, einer sucht Lücken). Jede Zeile der Suchliste am heutigen Code durchgehen. Bestätigtes sofort beheben: Kopie vorher, Probe mit absichtlichem Fehler, Dienst neu laden. Mögliches selbst prüfen, Widerlegtes weglassen.

## 4. Verbessern
- Höchstens drei Maßnahmen je Nacht, die mit dem größten gemessenen Gewinn. Je Maßnahme in `massnahmen.json`: Ursache, Änderung, Messzahl vorher, erwartete Zahl, Rückweg.
- Streichen zählt als Verbesserung. Kein neues Teil, wenn ein vorhandenes es mitmachen kann.
- Jede neue Fehlerart als eine Zeile in die Suchliste.

## 5. Sich selbst verbessern
- Was hat dieser Lauf gekostet (Token, Minuten), und was hat er gebracht? Schritte, die in drei Nächten nichts fanden, kürzen oder streichen.
- Hat der Besitzer oder die Leitung tagsüber einen Fehler gefunden, den dieser Lauf hätte finden müssen? Dann fehlt hier eine Frage: ergänzen.
- Diese Datei bleibt unter 80 Zeilen. Änderungen mit einem Satz Begründung im Commit.

## 6. Abschließen
`hw fertig gefunden=N echt=N behoben=N widerlegt=N token=N engpass="<größter Engpass mit Zahl>" <schwerster Fund in einem Satz>`, danach die Morgenansicht neu bauen. Im Bericht stehen: Fehler, Fehlalarme gegen gestern, größter Engpass, was verbessert wurde, was offen ist. Geänderte Erfahrungen (`Werkzeuge/ki-koennen`, dieser Ordner) committen und pushen, nur diese Pfade.
