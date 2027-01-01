# Harness für große 3D-Projekte: Handbuch
Stand 01.01.2027. Maßgeblich für Aufbau, Start und Erweiterung. Was hier nicht steht, gehört noch nicht zum Harness. Start in einem neuen Projekt über den Skill `unreal-3d-welt`.

## Fünf Ziele, Rangfolge bei Konflikten
1. Optik · 2. echte fps · 3. Kosten je brauchbarem Ergebnis · 4. richtiges Modell · 5. Tempo. Kein Ziel darf ein höheres verschlechtern.

## Bestandteile
| Teil | Aufgabe | Regel |
|---|---|---|
| Leitung | plant, prüft, entscheidet, lässt einbauen | stärkstes Alltagsmodell, hohe Denkstufe, immer genau eine |
| Modellregister | kennt je Modell Aufgabenart, Schwierigkeit, Trefferquote, Kosten, Auftragsform | vor jedem Auftrag `waehle`, nach jeder Abnahme `urteil` |
| Modell-Leiter | günstigstes nachweislich gutes Modell zuerst | feste Zuweisungen des Auftraggebers stehen darüber |
| Aufnahmeprüfung | jedes neue Modell löst Aufgaben in drei Schwierigkeiten | bis dahin „Probezeit“ |
| Aufgabenpool | passende Arbeit für freie Modelle, jede zehnte Aufgabe eine Stufe schwerer | Ergebnisse nie ungeprüft übernehmen |
| Aufgabenleiter | jedes Modell hat je Fähigkeit eine Stufe; Misserfolg heißt zu schwer, also eine Stufe leichter | gesperrt erst unter der leichtesten Stufe; Aufstieg nur an Aufgaben mit bekannter Lösung |
| Prüfkette | Maschine, dann günstiger Widerleger, dann Leitung | Spielcode immer voll prüfen |
| Platzregler | Zahl gleichzeitiger Anfragen je Modell und Anbieter | zählt brauchbare Antworten je Minute, Absage nimmt einen Platz weg |
| Kontingentwächter | Punktlandung bei 100 % zur Zurücksetzung, vergibt Vorräte | nie über das Kontingent, nie ungefragt Kosten |
| Helferwächter | hängende, stumme, verwaiste Helfer | absichtliches Warten ist kein Fehler |
| Rechner-, Kontext-, Sicherungswächter | Speicher, Platten, Gedächtnis der Leitung, Notizen | melden nur, was eine Handlung braucht |
| Lehrenwächter | jede Lehre und jede Erweiterung des Harness steht im projektübergreifenden Wissen | siehe „Erweitern“ |
| Wächterpflege | prüft täglich alle Wächter und Werkzeuge, bereitet Verbesserungen vor | siehe „Ablauf bei Änderungen“ |
| Übersicht | zeigt jeden Agenten, jedes Modell mit echtem Anbieter, Wächter, Kontingente | Angaben aus den laufenden Programmen ablesen, keine zweite Liste von Hand |
| Wissensspeicher | Lehren, fps-Datenbank, Zielhardware, Modellwissen | wandert in jedes neue Projekt mit, Projektdaten nicht |

## Start
1. Startprüfung (startet fehlende Wächter selbst) · 2. Kontingent-, Helfer-, Rechner-, Kontextwächter · 3. Warteschlangen für kostenlose Modelle und Partner · 4. Aufgabenpool · 5. Übersicht · 6. Mithören für Meldungen des Auftraggebers · 7. Regelprüfung alle 20 Minuten, Code-Review alle drei Stunden, Wächterpflege täglich nach der Vollsicherung.

## Ablauf bei Änderungen am System
1. Vorschlag mit Paket, Probe und Ansatz (günstiges Modell). 2. Einstufung einfach oder schwierig; schwierig sind Starten und Beenden von Programmen, Kontingent- und Kostenregeln, Löschen, Sicherung, mehrere Dateien, unsicherer Ansatz. 3. Schwieriges prüft ein leistungsfähigerer Agent: bestätigt, geändert verlangt oder abgelehnt. Er baut nicht selbst ein. 4. Die Leitung lässt genau das geprüfte Paket einbauen (Prüfsumme). 5. Selbsttest sofort, Vergleich nach 24 Stunden, sonst Rückweg.

## Wirtschaftlichkeit, Neues und Löschen
- Jeder Wächter hat Kosten: eigene Rechenzeit, Token seines Modells und die Token, die seine Meldungen bei der Leitung verbrauchen. Alle zusammen höchstens 5 % der Wochenkontingente.
- Reihenfolge: Programm ohne KI, dann kostenlose Modelle, dann das günstigste bezahlte Modell. Eine KI im Dauerlauf nur mit belegtem Nutzen.
- Die Wächterpflege schlägt auch Neues vor, wenn Bedarf belegt ist, vor allem für wiederkehrende Handgriffe der Leitung: höchstens ein Vorschlag je Tag, mit Bedarf, Kosten, Nutzen und Rückweg in Zahlen. Die Leitung prüft jeden Vorschlag, bevor gebaut wird.
- Löschen, Abschalten und Zusammenlegen nie von selbst: nur als Vorschlag an den Auftraggeber, der als offene Frage im Morgenbericht steht, bis er antwortet.

## Programm vor KI
- Zählen, Messen, Vergleichen und Selbsttests übernimmt ein Programm ohne KI, sobald es das zuverlässig kann.
- Nachweis: Selbsttest mit einem erfundenen richtigen und einem falschen Fall, vor dem Einbau und danach täglich; Stichproben am echten Ergebnis.
- Vollständiges Protokoll samt innerer Fehler: nie still verschlucken; je Fehler Zeit, Programm, Stelle, Ursache, Häufigkeit; Dateien drehen sich nach Größe.
- Wiederholte innere Fehler werden zum Auftrag an die Wächterpflege. Die Leitung bekommt nur die Zusammenfassung.
- Anzeigen prüfen sich mit: Jede Startprüfung ruft jeden Bereich der Helferübersicht wirklich ab und meldet „nicht lesbar“ als Fehler. Ein Protokoll, das niemand liest, ersetzt das nicht (01.01.2027: Anzeige fast zwei Stunden defekt, Fehler stand achtmal im Protokoll).
- Wird eine Liste durch ein Nachschlagewerk (Mapping) ersetzt: alle Schleifen darüber suchen. Eine Schleife läuft dann über die Schlüssel statt über die Einträge; `.values()` ergänzen und jede Aufrufstelle einmal wirklich ausführen.
- Lebt ein Dienst? Nie nur das Alter seiner letzten Meldung prüfen, immer auch den Prozess. Nach dem Beenden zeigte die Startprüfung zwei Dienste noch minutenlang als laufend an, weil die Frist bis zu 15 Minuten betrug (01.01.2027).

## Rollen der Wächterpflege
Programm ohne KI zählt und testet · günstiges Modell fasst Auffälliges zusammen · starkes Modell entscheidet und entwirft, höchstens täglich und nur bei Auffälligem · ein anderes starkes Modell prüft den Entwurf · günstiges Modell baut genau das geprüfte Paket ein · Leitung gibt frei. Ein günstiges Modell entwirft nie allein Umbauten an der Überwachung: Ein Versuch hätte echte Warnungen verschluckt.

## Erweitern
Jeder neue Helfer, jedes Modell, jeder Wächter und jedes Werkzeug gilt erst als fertig, wenn: (a) er in der Übersicht steht, (b) Start und Selbsttest geregelt sind, (c) eine Zeile in diesem Handbuch seine Aufgabe und Regel nennt, (d) die projektneutrale Fassung hier im Ordner liegt, (e) die Lehre dazu eingetragen ist. Der Lehrenwächter vergleicht täglich die laufenden Teile mit diesem Handbuch und meldet, was fehlt.
