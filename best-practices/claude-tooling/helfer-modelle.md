# Helfermodelle: Wer taugt wofür? (eigene Erfahrungen, wird laufend ergänzt)
Stand: 30.12.2026, 15:46 Uhr. [M] selbst gemessen mit bekannter Lösung · [E] Erfahrung aus echter Arbeit · [Q] Quelle nachgelesen.
**Vorgabe des Besitzers (30.12.2026): Jede neue Erkenntnis über ein Helfermodell sofort hier eintragen**, egal aus welchem Projekt: Stärke, Grenze, Preis, Verbrauch, Fehlalarm, Fehler im Aufruf. Unten im Protokoll mit Datum anhängen und die Tabelle anpassen. Keine Angaben zu Personen, keine Schlüssel.

## Kurzcheck
1. **Erst Probe, dann Arbeit:** Jede Aufgabenart mit eigener Musterlösung und Zufallsfällen prüfen, nie nach Eindruck. Auch fehlerfreie Beispiele beilegen: Erfindet das Modell Fehler?
2. **Jedes Ergebnis gilt als ungeprüft**, bis die Leitung es am Original nachvollzogen hat. Zwei Modelle, die sich bestätigen, sind kein Beweis (30.12.2026: 8 von 8 so bestätigten Funden waren falsch).
3. **Fachwissen zählt mehr als Logik:** Ein Modell kann alle Rechenproben bestehen und bei Unreal-C++ trotzdem nur Fehlalarme liefern.
4. **Menge begrenzen:** Kleine kostenlose Modelle scheitern an der Länge, nicht an der Schwierigkeit.
5. **Im Bericht an den Besitzer** immer genaues Modell und „Abo“ oder „kostenlos“ nennen.

## Übersicht
| Modell (Zugang) | Stark | Schwach, nicht einsetzen für | Preis, Verbrauch |
|---|---|---|---|
| **Claude Opus 5.6** (Abo) | Leitung, schwieriger Einbau, große zusammenhängende Pakete [E] | – | eine Kopie braucht 300.000 bis 450.000 Token; Leitung mit ein bis drei Kopien rund 0,6 % der Woche je Stunde [M] |
| **GPT-6.3 Astra**, xhigh (ChatGPT-Abo, `codex`) | Ursachen aus Film und Quelltext, Physik, C++, Shader, Blender, ganze Filme mit Ton ansehen [E] | Aussehen ohne Bild aus dem Spiel; Leistungsrunden mit wenig Gewinn [E] | Wochenlimit |
| **Gemini 4 Neon**, xhigh (Google-Abo, `agy`) | tiefe Ursachensuche im Engine-Quelltext, Bildkritik gegen die Wirklichkeit, Recherche, Oberflächen, Entwürfe prüfen [E] | YouTube-Videos in der Befehlszeile nicht ansehbar [E] | 3,00 / 15,00 Dollar je Mio Token (Ein-/Ausgabe) [Q] |
| **Gemini Helium**, xhigh (Google-Abo, `agy --model gemini-helium`) | **Normalfall für Google-Aufträge:** Bildfehler 7 von 7, Liste mit 1.500 Zeilen fehlerfrei, Programme, Rechnen, Logik, Codeprüfung mindestens 6 von 7 [M] | meldet bei fehlerfreiem Code theoretische Extremfälle [M] | halb so teuer wie Neon; zehn Proben unter 0,5 % der Woche [M] |
| **Kimi K3.2 Flash**, high (Kimi-Abo, `kimi`) | Codeprüfung in Kotlin, Python und Unreal-C++, Datenrechnung, Recherche mit Quellen [M][E] | Bildkritik (gesperrt: 90 bis 95 % sicher und falsch) [M]; Vorschläge zur Korrektur nicht blind übernehmen | eine Codeprüfung rund 0,2 % des Monats [M] |
| **Nemotron 3 Ultra** (kostenlos, NVIDIA über OpenRouter) | Programme gegen Testfälle, Rechnen, Logik, 5 bis 40 s, bisher ohne Wartezeit [M] | Unreal-C++ (0 von 8 Funden echt) [E], lange Listen, deutsche Texte, Zeilennummern | 0; trainiert mit den Eingaben [Q] |
| **Hy4.1 Flash** (kostenlos, OpenCode) | große Codeprüfung 7 von 7 [M], Programme, kurze deutsche Texte | Dauerbetrieb: Grenze nach rund 45 min [E] | 0 |
| **Muse Ember 1.1** (kostenlos, OpenCode) | am schnellsten, Programme, Listen bis 300 Zeilen, kurze Texte [M] | große Dateien; bestätigt fremde Funde zu leicht [E] | 0 |
| **DeepSeek V4.1 Flash** (kostenlos, OpenCode) | Programme, Rechnen, kleine Codestücke [M] | große Dateien; bestätigt fremde Funde zu leicht [E] | 0 |
| **MiMo-V2.6 Flash** (kostenlos, OpenCode) | richtig, aber langsam [M]: Aufgaben ohne Eile, zum Beispiel ein Prüfprogramm unabhängig ein zweites Mal schreiben | große Dateien | 0 |
| **Nemotron 3.5 Super VL** (kostenlos, NVIDIA) | Programme und Logik richtig, langsam [M] | Codeprüfung: erfindet Syntaxfehler [M]; Bilder noch ungeprüft (Dienst ausgefallen) | 0 |
| **GLM 5.3** (kostenlos, Decart über OpenRouter, Aufruf über OpenCode) | **beste kostenlose Internet-Recherche bisher:** Wald-Materialien in Unreal 5.9 in 7,5 min mit Messzahlen, Kartenangaben, Widersprüchen und 34 Webadressen, 33 davon abrufbar (die letzte sperrt nur automatische Abrufe) [E]; Programm 3.000 von 3.000 Fällen, Geometrie, Logik mit unlösbarer Teilaufgabe, Sichtlinien, fehlerfreier Code ohne Scheinfund, eingeschleuste Anweisung erkannt [E] | alle paar Aufträge „überlastet“ (rund 5 min warten); zwei lange Codeaufträge endeten ohne Antwort; direkte Anfragen an OpenRouter schlechter als über OpenCode | 0 |

## Regeln für den Einsatz
- **Aufteilung bei Code:** Kimi oder Helium prüfen, die Leitung entscheidet. Kostenlose Modelle nur als Hinweisgeber und mit Faktenliste zur Fachumgebung (für Unreal zum Beispiel: `FBox::IsValid` ist eine Variable, `TSharedRef` ist nie leer, der Zerstörer von `TFuture` wartet nicht).
- **Ursache statt Vermutung:** Bei Leistungsfragen das Modell den Quelltext der Engine mit Zeilen lesen lassen und „belegt, gerechnet, vermutet“ trennen. So fand Neon in 21 Minuten, warum der Zeichenfaden bremst.
- **Rechnung gegen Bild:** Auch gute Rechnungen können am Spiel vorbeigehen (30.12.2026: 79 errechnete Bäume auf einer Straße, im Bild keiner). Vor jeder Folgerung nachsehen.
- **Datenschutz:** Kostenlose Modelle und Privat-Abos dürfen mit Eingaben trainieren. Privates, Schlüssel und fremde lizenzierte Dateien bleiben draußen. Modelle ohne Dateizugriff (nur Text hinein und heraus) sind die einfachste Sandbox.
- **Aufruffallen:** OpenCode wartet an der Gratisgrenze still, die Meldung steht nur im Protokoll. OpenRouter zählt auch Fehlversuche. Kimi und `agy` bleiben nicht von selbst in ihrem Ordner: ins Auftragsblatt schreiben, was gelesen werden darf.
- **Fair vergleichen:** gleiche Aufgaben, gleiche Dateien; notieren, ob das Modell Skripte ausführen darf (Helium über `agy` darf, die Gratismodelle nicht).

- **Langsam heißt nicht schlecht (Vorgabe des Besitzers, 30.12.2026):** Langsame, aber richtige Modelle bekommen Aufgaben, bei denen Tempo egal ist. Alles nutzen, was hilft, jedes dort, wo es passt.
- **Zwei unabhängige Programme gegeneinander laufen lassen:** gleiche Aufgabe an zwei Modelle, beide mit Zufallsfällen vergleichen, dann erst auf echte Daten anwenden. Abweichungen zeigen Fehler, die eines allein nie verrät.

## Protokoll (neueste unten)
- 28. bis 30.12.2026, Unreal-Projekt: Grundstock der Tabelle aus rund 70 Aufträgen an Astra, den Aufträgen an Neon und Kimi und den Proben mit den kostenlosen Modellen.
- 30.12.2026, 14:33: Gemini Helium besteht alle zehn Proben, wird Normalfall für Google-Aufträge.
- 30.12.2026, 15:12: Kimi K3.2 Flash, Codeprüfung Baumbündel (Unreal, 580 Zeilen, 6 min): fünf Funde, einer sinnvoll, drei nur Prüfschalter, einer widerlegt. Autospiegel: zwei von sieben umgesetzt. Bergseen: vier von vier echt.
- 30.12.2026, 15:23: Nemotron 3 Ultra als Finder, Muse Ember und DeepSeek als Bestätiger in Unreal-C++: 0 von 8 echt. Faktenliste ergänzt, Wirkung beobachten.
- 30.12.2026, 15:43: Neons Ursache für die Prozessorbremse stimmte auf den Messpunkt genau (halbiert), der vorhergesagte Gewinn von 6 fps blieb aber aus, weil danach die Grafikkarte bremst. Lehre: Bei Leistungsaufträgen immer beide Seiten (Prozessor und Karte) nennen lassen und Gewinne nur als Obergrenze lesen.
- 30.12.2026, 15:43: Claude-Kopie errechnete 20.889 doppelte Bäume, im Spiel waren es 758. Zahlen aus Daten immer am laufenden Spiel gegenzählen.
- 30.12.2026, 15:46: Nemotron 3 Ultra schreibt ein Programm für Überschneidungen von 24 Fahrradstrecken (310 Zeilen, 220 von 220 Zufallsfällen richtig, 63.050 Punkte in 1 s). Bestätigt unabhängig, dass eine Claude-Kopie alle ungewollten Kreuzungen beseitigt hat. Beleg für den besten Einsatz: Prüfprogramme gegen eigene Musterlösung.
- 30.12.2026, 15:46: Fehlerquelle Leitung: Prüfung lief auf einer halb geschriebenen Datei und meldete 0 Funde. Vor jedem Prüflauf Zeilen und Vollständigkeit der Eingabe zählen; ein leeres Ergebnis nie ohne Gegenprobe glauben.
- 30.12.2026, 16:18: **Gemini Helium findet in 84 Spielbildern schwere Fehler, die die Leitung übersehen hat** (schwebende Steine, Himmelsschlitze im Gelände), weil sie nur verkleinerte Tafeln ansah. Drei Stichproben in voller Größe: alle echt. Regel: Bildabnahme immer in voller Größe und immer zusätzlich durch Helium.
- 30.12.2026, 16:18: GLM 5.3 (kostenlos) antwortet über OpenCode vereinzelt, sonst „überlastet“. Lehre: Klappt ein Weg nicht, erst den anderen testen, dann urteilen.
- 30.12.2026, 16:49: Neon klärt in 29 min drei Bildfehler mit Datei, Zeile und Lücke in cm und widerlegt dabei die Vermutung der Leitung (Reifenkies). Ein vermeintlicher Fehler war ein gewollter Insektenklecks auf der Scheibe. Bestätigt: Neon für schwierige Ursachen, Helium zum Finden.
- 30.12.2026, 17:20: Kimi K3.2 Flash prüft zwei bisher ungeprüfte C++-Bausteine (3.100 Zeilen) in 11 min: 6 von 9 Funden echt, darunter ein Datenrennen mit Absturzgefahr und zwei Spielstandfehler. Falsch war eine Behauptung über das Fremdwerk selbst (Unreal zähle Wochentage ab Sonntag, 90 % sicher angegeben), und zwei vorgeschlagene Korrekturen waren zu grob. Regel: Aussagen über Bibliotheken immer im Original nachsehen, Korrekturen selbst schreiben.
- 30.12.2026, 17:20: Neons Leistungsvorhersage für neun Grafikschalter: 52 bis 60 fps, gemessen 54. Richtung stimmt, Höhe rund doppelt zu optimistisch. Messfehler der Leitung hat Neon dabei richtig aufgedeckt.
- 30.12.2026, 18:08: Kimi K3.2 Flash bekam „vorher“, „neu“ und eine Unterschiedsliste statt ganzer Bausteine: 4 von 4 Funden echt in 6 min (Zustandsfehler in einer Navigationskette), fehlende Dateien ehrlich benannt. Bester Zuschnitt für Codeprüfung: nur die Änderung, dazu der Hinweis auf bekannte Irrtümer.
- 30.12.2026, 18:41: Gemini Helium im Blindtest (15 Bildpaare, Namen verdeckt, ein sichtbares Kontrollpaar, zwei Paare ohne Änderung): Kontrollpaar erkannt, 11 von 11 unveränderten Eindrücken richtig als gleich, ein Fehlalarm beim Leerpaar in Rauschgröße, ein echter feiner Güteverlust gefunden, den die Pixelmessung der Leitung als Rauschen eingestuft hatte. Blindtests immer mit Kontroll- und Leerpaaren bauen; Dauer 40 min.
- 30.12.2026, 19:31: **GLM 5.3 mit Websuche** (OpenCode, `websearch` und `webfetch` offen, Befehle, Schreiben und fremde Ordner gesperrt, nur eine neutrale Beschreibung im Ordner): sehr brauchbar. Lehre: Kostenlose Modelle nicht nur mit eigenem Wissen arbeiten lassen; für Recherchen die Suche öffnen, aber nie zusammen mit Quelltext oder persönlichen Angaben. Quellenadressen danach mit einem kleinen Abruf auf Existenz prüfen.
- 30.12.2026, 19:31: **GPT-6.3 Astra, Videoauswertung ist der größte Kontingentfresser:** je 90 Sekunden Film rund 22 Mio. Eingabe-Token (meist aus dem Zwischenspeicher) und 40 min, weil jede Sekunde zwei- bis fünfmal in Zeitlupe abgerufen wurde. Auftragstext muss sagen: ein lückenloser Überblick, Zeitlupe je Stelle genau einmal, kein Kontrolldurchgang. Wirkung noch zu messen.
- 30.12.2026, 19:31: **Kontingent beurteilen:** nie nur das Tempo der letzten Minuten, sondern verbrauchter Anteil gegen vergangenen Anteil des Zeitraums. Ein Wächter mit Nachsicht meldete „passt“ bei 27 % nach 10 % der Woche.
