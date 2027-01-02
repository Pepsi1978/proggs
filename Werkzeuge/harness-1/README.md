# Harness 1

**Was das ist:** der erste eigene Multi-Agenten-Harness, entstanden am 02.01.2027 in einem 3D-Spielprojekt (Unreal Engine). Viele KI-Modelle aus Abos und kostenlosen Angeboten arbeiten gleichzeitig an kleinen, nützlichen Aufgaben; die wichtigen Schnittstellen besetzt das stärkste Modell. **Er ist die Vorlage für einen späteren allgemeinen Harness für Aufgaben aller Art.** „Nimm Harness 1 als Vorbild“ meint: Aufbau, Regeln und Lehren von hier übernehmen, nur die Aufgabenfamilien und den Projektadapter neu schreiben.

**Stand:** im Aufbau. Der projektfreie Kern kommt in diesen Ordner, sobald er im Spielprojekt geprüft läuft. Was heute schon fertig und wiederverwendbar ist, steht unter „Fundstellen“.

## Aufbau
| Schnittstelle | Besetzung | Auslöser |
|---|---|---|
| Aufgaben planen | stärkstes Modell, unabhängiger Gegenvorschlag eines zweiten starken Modells | Vorrat wird knapp |
| Aufgaben verteilen | stärkstes Modell legt Regeln fest, ein Programm wendet sie auf jede Aufgabe an | neue Aufgabenfamilie, Quote kippt, Modell neu oder weg |
| Ergebnisse verarbeiten | Programm prüft jede Antwort, starkes Modell prüft Bündel, Einbau gesammelt | Bündel fertig |
| Auslastung regeln | Programm: je Anbieter, dazu ein Gesamtregler | dauernd |
| Können steuern | Programm, Ziel 75 % gute Ergebnisse je Helfer | jedes geprüfte Ergebnis |
| Ganzes prüfen und verbessern | stärkstes Modell mit dem Skill `harness-flaschenhals`: Fehler, Fehlalarme, Engpässe, Logikfehler, Verschwendung; verbessert auch sich selbst | einmal in 24 Stunden |

## Grundregeln
1. **Nie beschäftigen.** Eine Aufgabe entsteht nur, wenn ihr Ergebnis ohnehin gebraucht wird. Fehlt Nützliches, bleiben Plätze leer.
2. **Aufgabenfamilien statt Einzelaufgaben:** Vorlage × echte Daten, jede mit eigener Maschinenprüfung und einem Schritt, der viele Antworten zu einem fertigen Teil zusammensetzt.
3. **Vollständige Unterlagen.** Kein Auftrag geht ohne alles hinaus, was der Helfer braucht. „FEHLT: …“ ist eine erlaubte Antwort und zählt nicht gegen das Modell. Persönliches, Marken und Geheimnisse werden vorher ersetzt oder gesperrt.
4. **Nichts Festes, was man messen kann:** Helferzahl, Auftragsgröße, Pausen und Zuteilung werden gelernt. Jede feste Zahl nennt ihre Herkunft.
5. **Grenzen setzen** Anbieter, Kontingentplan (2 bis 5 Punkte unter dem gleichmäßigen Soll), Rechner, Menge nützlicher Aufgaben und das Kontingent des leitenden Modells. Es gilt immer die engste. Bei Absagen sofort weniger, wachsende Pausen, danach langsam wieder mehr.
6. **Koordination darf die eigentliche Arbeit nicht verdrängen:** mindestens 60 % des Kontingents des leitenden Modells bleiben dafür frei. Starke Rollen werden gerufen, sie laufen nicht dauernd.
7. **Übung ist nicht Arbeit.** Nur geprüfte echte Ergebnisse entscheiden über die Zuteilung.
8. **Neue Modelle** nur über die Aufnahmeprüfung, danach 20 voll geprüfte echte Aufgaben je Fähigkeit.
9. **Ein Teil, eine Zuständigkeit.** Streichen ist ein gutes Ergebnis.
10. **Gelerntes übersteht jeden Neustart.**
11. **Drei Vertrauensstufen:** bezahlte Modelle ohne Sandbox, einzelne mit Stichproben, kostenlose in der Sandbox, aber mit vollständigen Unterlagen. Programmtext aus Antworten läuft immer im Sandkasten (Erlaubnisliste, keine Sperrliste).
12. **Nur neue Lagen unterbrechen die Leitung.** Dieselbe Meldung kommt erst nach einer Ruhezeit wieder, Auskünfte nie. Ein Alarm wird geschärft, nicht versteckt, und muss den echten Fehler danach noch finden.
13. **Mehrere Harnesse nebeneinander:** Jeder Auftrag trägt die Nummer seines Harness. Gemeinsam sind nur das Wissen über die Modelle und die Steuerung der Kontingente.
14. **Wirtschaftlich ist Pflicht, keine Sonderausführung.** Ein Harness, der verschwendet, ist kein guter Harness. Je Aufgabe wählbar sind gründlich, schnell oder sparsam; eigene Harnesse gibt es nur für andere Arten von Arbeit.
15. **Niemand prüft die eigene Arbeit.** Was ein Modell gebaut, erledigt oder beantwortet hat, prüft möglichst ein zweites, anderes Modell: verschieden, unabhängig, und bei Widerspruch entscheidet eine Probe, nicht der Rang. Ausnahme: fertige Code-Review-Werkzeuge des Anbieters, die selbst schon wie ein kleiner Harness mit Gegenprüfung arbeiten; ihr Ergebnis wird nicht noch einmal geprüft.

## Gemessene Lehren
- Der Engpass war nie die Zahl der Helfer, sondern die Zahl nützlicher Aufgaben: 28 % der Platzzeit waren belegt, aus 6.592 Aufträgen wurden fünf endgültig echte Fehler.
- Ein Wächter, der das Tempo statt des Abstands zum Plan maß, meldete „passt“ bei 30 Punkten Rückstand.
- 590 Meldungen unterbrachen die Leitung in 24 Stunden, 243 davon waren Wiederholungen. Ein Filter nach „neue Lage“ halbierte das, ohne eine neue Lage zu verlieren.
- Von 50 Auftragspaketen waren 12 vollständig. Erst danach darf man über die Modelle urteilen.
- Kleine Modelle lösen Ehrliches zuverlässig und folgen trotzdem fast immer einer Falle: Fangaufgaben gehören in jede Prüfung.
- Ein Review mit unabhängiger Gegenprobe fand in der ersten Reparatur einer Lücke die nächste.
- Ein Filter, der sperrt statt ersetzt, und eine feste Zeilengrenze erzeugten halbe Aufträge und damit unfaire Urteile über Modelle.

## Wie man so etwas baut (Lehren aus dem Bau am 02.01.2027)
1. **Erst messen, dann bauen.** Zehn Minuten Bestandsaufnahme zeigten, dass nicht Helfer fehlten, sondern nützliche Aufgaben. Ohne diese Zahl wäre am falschen Ende gebaut worden.
2. **Verträge vor Programmen.** Ein gemeinsamer Bauplan mit festen Feldern und Zuständen macht es möglich, dass mehrere Instanzen gleichzeitig an verschiedenen Teilen arbeiten. Neue Forderungen kommen nur dort hinein, mit Nummer.
3. **Keine Schranke, wo keine nötig ist.** Der Zusammenbau wartete auf alle vier Teile, zwei lagen bis zu 47 Minuten fertig herum. Prüfen und Erweitern kann gleichzeitig mit dem Bauen laufen.
4. **Zusammenbauen muss einer.** Dieser Schritt lässt sich nicht aufteilen, also alles Übrige davor oder daneben erledigen.
5. **Ein anderes Modell prüfen lassen.** Ein zweites starkes Modell fand ohne Kenntnis der ersten Prüfung in elf Minuten 39 Befunde, die Erbauer hatten ihre Teile da schon als geprobt gemeldet.
6. **Jede Reparatur gegenprüfen.** Die erste Reparatur des Sandkastens öffnete einen neuen Ausweg.
7. **Auch die Prüfung prüfen.** Zweimal war nicht das Programm falsch, sondern die Probe.
8. **Den Bau selbst überwachen,** mit einem Programm statt mit dem leitenden Modell.
9. **In Stufen umschalten:** erst eine Aufgabenfamilie, messen, dann mehr; das Alte bleibt als Rückweg, nach einer Woche ehrliche Bilanz.

## Fundstellen
| Baustein | Ort |
|---|---|
| Können der Modelle, Auftragsgröße, Aufnahmeprüfung | `Werkzeuge/ki-koennen` |
| Starten, prüfen und wechseln beim Fortsetzen einer Sitzung | `Werkzeuge/harness-start` |
| Protokoll: was geschah, was klappte, was wo warum scheiterte (je Harness eine eigene Datenbank) | `Werkzeuge/harness-1/protokoll.py` |
| Tägliche Selbstprüfung | Skill `harness-flaschenhals` mit `massnahmen.json` |
| Lehren zum Betrieb | `best-practices/gaming/unreal-agentenmanagement-und-leistung.md`, `best-practices/agents/` |
| Bauplan, Verträge, Kern (Rechner mit dem Spielprojekt) | Projektordner `Zwischenspeicher/harness/`, Bauplan in `BAUPLAN.md`, Übersicht später in `zusammen/UEBERSICHT.md` |
