# Flaschenhals-Konsolidierung 19.12.2026, MacBook-Air-von-Frank (zweite Konsolidierung)

Messung: `analyse.py --letzte=40 --json`, 40 abgeschlossene Mac-Sitzungen (minimal, 12.12.–19.12.2026), Modell claude-opus-5-5,
Berater Fable vor dem Umsetzen und vor der Fertigmeldung. Rechnergrenze: nur Mac-Status geändert, Windows/Server nur Text.

## Vorher → nachher

| Größe | Vorher | Nachher |
|---|---|---|
| Einträge gesamt / für den Mac (aktiv / wirkt) | 79 / 67 (53 / 13) | 76 / 64 (42 / 21); 3 zusammengelegt |
| `MEMORY.md` Mac minimal (immer geladen) | 3719 B | 3719 B (unverändert, siehe Vorschlag 2) |
| Ausgabe `analyse.py --letzte=15` (jeder Flaschenhals-Lauf) | 9649 Zeichen (~2,4k Tokens) | 2862 Zeichen (~0,7k Tokens) |
| Hook-Sperren in 40 Sitzungen | 2 (beide echte Selbsttreffer von `pkill -f`) | unverändert, 0 Fehlalarme |
| Hook-Laufzeit am Mac | Bau-Wächter ~34 ms, Deploy-Wächter 27 ms (ohne „openlauncher“) / ~65 ms | unverändert |
| Neue Pflichtlektüre / Profilregeln | – | keine |

Zeitgewinn geschätzt, nicht gemessen: ~1,7k Tokens weniger je Flaschenhals-Lauf (praktisch jede Programmiersitzung) und
keine Doppel-Maßnahmen mehr, die eine Folgesitzung auseinanderhalten muss (`[bekannt: Mxx]` an jedem Fehler mit passender Maßnahme).

## Geänderte Maßnahmen

| Maßnahme | alt → neu | Begründung (Zahlen) |
|---|---|---|
| M62 → M84 | **zusammengelegt** | Gleiche `fehler_regex`; M62 riet „touch, neu bauen“, danach trotzdem 8 F in 6 Sitzungen (fremder Autostash). Kurzcheck Swift Nr. 23 verweist jetzt auf den Worktree-Weg, `build/*.o`-Fall bleibt. |
| M85 → M31 | **zusammengelegt** | Gleiche Ursache (zsh ohne Wortaufteilung), Regex von M85 in M31 enthalten. Kurzcheck Git Nr. 17: „Mac oder Server“ → „Mac“ (Server-Bash zerlegt), Verweis auf den Almanach. |
| M60 → M7 | **zusammengelegt**, M7 `auch_ohne_fehlerstatus` | Gleiche Ursache (Handeintrag statt `eintrag.py`); M7 zählte den Bauabbruch nicht (0 F), M60 schon (1 F, 18.12.). |
| M7 | Mac aktiv → **wirkt** | Vor der Mac-Gedächtniszeile (18.12. 17:01) 13 Sitzungen mit Handeinträgen, 1 mit `eintrag.py`; danach 0 und 12. |
| M2 | aktiv → Mac **wirkt** | 10/40 Sitzungen, 0× Exit 144; 2 Sperren, beide berechtigt. Übergabeweg am Mac: `zsh -c '… eval …'` trägt den Befehlstext, Kill-Schutz bleibt scharf (M34 ebenso). |
| M30 | aktiv → Mac **wirkt** | 11/40, 0 F; Hook-Zeile per stdin geprüft (killall/open -a blocken, git status frei). Offener Mac-Punkt vom 12.12. erledigt. |
| M37 | aktiv → Mac **wirkt** | 4 F nur in 3cbc2d4b (17.12.): echte adb-Störung durch fremden `kill-server` (Ursprung M80), keine Fehldeutung. Übrige 28 Sitzungen 0 F. `minute.py` unverändert. |
| M39, M41, M77, M79 | Mac aktiv → **wirkt** | 36/40, 25/40, 10 nachher, 14 nachher Sitzungen mit Treffer, je 0 F. |
| M1, M11, M12, M15, M17, M21, M22, M24, M58 | Text | Kurzpfade in `ort` auf volle Repo-Pfade. |

Geprüft ohne Änderung: alle `ort`-Dateien vorhanden, alle Rücknahme-Anker im Text gefunden. M27 (1 Treffer = echte Parallel-Installation
Handy+Tablet, kein verwaistes Schloss), M71 (1 F am 19.12. in einer Normalsitzung: Profilregel 16 lehrt den Pull ohne `origin main`,
siehe Vorschlag 1). Die 24 nur von Hand prüfbaren Maßnahmen (Bedarfsdateien, 0 Dauerkontext) ohne Gegenbeleg belassen.

## Skill selbst

- `analyse.py`: Vergleich zeigt nur Maßnahmen mit Fehlern oder „Kandidat wirkt“ einzeln, Rest als ID-Listen (`--json` unverändert vollständig).
- `analyse.py`: Fehler, die auf die `fehler_regex` einer Maßnahme passen, tragen `[bekannt: Mxx]` (heute entstanden drei Doppelungen).
- `SKILL.md` (2 Zeilen) und `PRUEFRUNDEN.md` (Mac-Abschnitt, offener Punkt nur noch für den Server).

## Offen für andere Rechner

- Windows: M7 zählt jetzt auch Bauabbrüche ohne Fehlerstatus; der Windows-Status „wirkt“ beruht auf der alten Zählung, beim nächsten Lauf gegenprüfen.
- Server: Übergabeweg des Bash-Werkzeugs (`/proc/$$/cmdline` mit Marker); steht der Text nie dort, M2/M34 auf dem Server lockern.

## Vorschläge an Frank (Profilregeln, App-Code, Umgebung)

1. Profilregel 16: `git -C ~/proggs pull --rebase --autostash` → `… pull --rebase --autostash origin main`. Ohne Ziel liest git `FETCH_HEAD`,
   den ein paralleler fetch füllt („Cannot rebase onto multiple branches“, M71: 19.12. Mac, 12.12. zweimal Windows).
2. Mac-`MEMORY.md` (nicht vom Skill angelegt, darum nicht angefasst, ~450 B Ersparnis): [Agenten-Shell hängt] doppelt Regel 24 und die
   Hooks M33/M34/M35; [OpenLauncher immer über den Updater] und [TVO nur über Updater] doppeln Regel 13 und 17; [Commit nur eigene Pfade]
   ließe sich mit [Fremde Dateien nie tauschen] zusammenlegen.
3. `JarvisMac/build.sh` sollte selbst aus einem Schnappschuss (Worktree) bauen: größter gemessener Verlust der Woche (M84: 10 Bauabbrüche
   in 6 Sitzungen à ~2,5 min).
4. Mac-Datenträger zu 94 % voll (28 GiB frei); am 16.12. starteten 2 Befehle nicht (ENOSPC im Temp-Ordner von Claude Code).
