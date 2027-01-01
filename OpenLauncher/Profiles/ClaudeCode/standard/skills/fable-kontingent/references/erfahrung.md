# Erfahrung: Fable 5.2 vom 31.12.2026, 21:47 bis 01.01.2027, 23:11 Uhr

## Verlauf
| Zeit | Eigenes Limit | Gesamtes Wochenlimit |
|---|---|---|
| 31.12., 21:47 | 0 % | – |
| 01.01., 22:48 | 97,3 % | 81,5 % |
| 01.01., 23:03 | 99,4 % | 82,6 % |
| 01.01., 23:06 | 100 % | 82,9 % |
| 23:09, nach dem Zurücksetzen | 0 % | **33,0 %** |

- 88 Aufträge, zusammen 50,0 % des Wochenlimits (aus den Verläufen gerechnet, abgelesen ebenfalls 50).
- Je Auftrag 0,57 % und 27 Minuten im Mittel, Spanne 0,11 bis 1,67 %. Im Durchschnitt liefen rund 1,6 zugleich.
- Letzte 2,7 % des eigenen Limits mit drei Aufträgen zugleich: 18 Minuten.
- Fable zählt je Token rund viermal so viel wie Opus.

## Was es gebracht hat (Unreal-Spiel, 4K, gemessen)
- Bodenplatten: Waldweg 34,6 auf 45,1 fps, Gipfel 27,5 auf 63,8, leere Welt 55 auf 114.
- Feste Graslage: 43,3 auf 48,4 fps. Mehrere Ursachen bis in den Engine-Quelltext, an denen andere Modelle gescheitert waren.
- Am stärksten bei Bildrate und Ursachensuche. Realismus-Runden, Prüfskripte und Code-Reviews hätten günstigere Modelle auch geschafft: beim nächsten Mal von Anfang an nur Schweres.

## Fehler, die nicht noch einmal passieren sollen
- „Fable 48 %“ und „97 %“ meinen dasselbe, einmal am Wochenlimit, einmal am eigenen Limit. Immer dazusagen, welches gemeint ist.
- Zeitangaben für 100 % waren geschätzt statt aus dem Tempo gerechnet.
- Gegen Ende fehlten vorbereitete Aufträge. Die Füllerliste muss ab 90 % fertig dastehen.
- Helfer meldeten Gewinne, die nur gerechnet waren. Erst einbauen und messen, dann melden.
- Ein Helfer hielt mitten in der Arbeit am Limit an. Weil Zwischenstände Pflicht waren, ging nichts verloren; nach dem Zurücksetzen war er in knapp zwei Minuten fertig.
- Nachts keine laute Meldung: Der Jarvis-Hinweis wird vorgelesen. Eine stille Benachrichtigung über adb bleibt stehen, bis sie weggewischt wird.

## Schalter im Projekt „Schwedischer See“
Vor einer neuen Aktion, alles unter E:/SchwedischerSee:
1. `Zwischenspeicher/fable_eingeloest.txt` und `Zwischenspeicher/fable_100_gemeldet.txt` umbenennen (nicht löschen). Dann wird Fable im Modellregister wieder wählbar.
2. In `Werkzeug/fable_anteil.py` START und ENDE auf die neue Woche setzen. Kontingentwächter und Plan rechnen damit von selbst weiter und warnen ab 90 %.
3. In `Werkzeug/modelle.json` bei der Art „fps“ das Feld „fest“ von „opus“ auf „fable“ stellen; die Regel in `Protokolle/GESAMTKONZEPT.md` anpassen.
4. Nach dem Zurücksetzen alles wieder umgekehrt.
