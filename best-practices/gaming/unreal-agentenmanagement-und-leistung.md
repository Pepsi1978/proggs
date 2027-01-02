# Agentenmanagement, Rechnerüberwachung und Aufgabenverteilung für große Unreal-Projekte

Stand: 27.12.2026 22:05. Anker: Unreal Engine 5.9.0, Blender 5.3.1, Claude Code mit Unteragenten, Windows 11, i9-13900K, 128 GB, RTX 5090.
Quelle: eigene Erfahrung und Messungen im Projekt „Schwedischer See“, 25. bis 27.12.2026. [M] gemessen, [E] selbst erlebt, [A] abgeleitet.

**Geltungsbereich (Vorgabe von Frank, 27.12.2026):** für alle Projekte, in denen mit Unreal Engine 3D-Welten entstehen, ohne Obergrenze und über alle Versionen (5.9, 6 und Nachfolger). Nicht für andere Projekte einschalten.
**Oberste Regel:** Jede Beschleunigung muss die Qualität zu 100 Prozent erhalten und das durch Vergleich belegen (Bild, Prüfsumme, Zahl).

## 1. Warum es das braucht
- [E] Ein Rechnerneustart riss neun Helfer ab. Sie warteten stundenlang auf Läufe, die es nicht mehr gab: Die Fertigmeldung kommt nie, der Helfer bleibt still, nichts sieht nach einem Fehler aus. Einer stand acht Stunden unbemerkt.
- [E] Eine Prüfung nur alle 20 Minuten durch die Hauptsitzung reicht nicht: Sie sieht Warteschleifen, aber nicht, ob das Erwartete tot ist, und sie ruht, solange die Sitzung beschäftigt ist.
- [E] Fertige Verbesserungen bleiben liegen, wenn niemand ihren Zustand prüft: Die Kartenleihe für Blender war siebeneinhalb Stunden fertig und nie eingeschaltet.

## 2. Aufbau
| Teil | Aufgabe | Eigenschaft |
|---|---|---|
| Agentenmanager (helferwacht.py) | liest jede Minute alle Helferverläufe und Prozesse | eigener Prozess, unabhängig von der Claude-Sitzung, überlebt Komprimierungen |
| Rechnerwacht (rechnerwacht.py) | Platten mit Zuwachs und Zeit bis voll, Speicher, Zusage, Prozessor, Karte, Warteschlange | läuft im Agentenmanager mit, schreibt Verlauf als CSV |
| Mithören (mithoeren.py) | bringt Alarme als Monitor-Ereignis in die Sitzung | startet den Agentenmanager neu, falls er steht; Monitor endet nach 30 min, dann neu starten |
| Regelprüfung (Zeitplan) | alle 20 min Stand, Kontingent, Rollen | lebt nur in der Sitzung, nach jedem Neustart neu anlegen |
| Startprüfung (startpruefung.py) | prüft jede Rolle auf wirkliche Funktion, startet Dauerprozesse, nennt den Rest als TUN-Liste | bei Start, Resume, Neustart, nach Komprimierung |
| Tempo-Agent | Flaschenhälse messen und beseitigen | läuft fast immer, Pause nur mit Grund |
| Realismus-Agenten „Augen“ und „Wissen“ | Bilder gegen echte Fotos, Recherche | wie oben |
| Rechenbremse (rechnen.py) | vergibt Rechenplätze nach freiem Speicher und Last | alle Helfer rechnen nur darüber |

Wiederverwendbare Werkzeuge: `~/proggs/Werkzeuge/unreal-agentenmanager`.

## 3. Wie man einen Helfer erkennt, der auf Totes wartet
1. Im Verlauf jedes Helfers (JSONL unter `<Projektordner>/<Sitzung>/subagents`) stehen die gestarteten Hintergrundläufe („running in background with ID“, „moved to the background“) und die Fertigmeldungen (`<task-id>`). Offen = gestartet minus gemeldet minus mit TaskStop beendet.
2. Zu jedem offenen Lauf den Prozess suchen: Startzeit der Hülle gleich Anlagezeit der Ausgabedatei (höchstens 3 s daneben).
3. Kein Prozess und keine Zeile „[exited with code“: abgerissen. Zeile da, Meldung seit über 3 min nicht: Meldung verloren. Beides ist VERWAIST.
4. Unter Git-Bash reißt die Prozessabstammung ab (Zwischenprozesse enden). Deshalb zusätzlich alle Prozesse zählen, deren Befehl den Arbeitsordner nennt, und prüfen, ob dort noch Dateien entstehen. Sonst gibt es Fehlalarme bei Blender [E].
5. Schleifen („while ! grep …“) gelten als tot, wenn die erwartete Datei seit über 10 min unverändert ist und kein Prozess ihren Ordner nennt.
6. Erst melden, wenn ein Befund zweimal nacheinander steht; Wiederholung nach 30 min; erledigte Altfälle mit Grund in eine Liste.

## 4. Speicher und Karte
- [M] Der Editor hält nach dem Schließen der großen Karte weiter 63 GB Arbeitsspeicher und 29 von 32 GB Grafikspeicher. Eine leere Karte zu laden hilft nicht, nur ein Neustart des Editors. Wirkung: frei 35 auf 85 GB, gleichzeitige Läufe 4 auf 8.
- [M] Blender (Cycles, OptiX) in Ketten von selbst auf die Karte: Probebild 15,7 s gegen 48,3 s auf dem Prozessor mit vier Fäden, Abweichung 0,04 von 255; einzelne größere Läufe rund elfmal so schnell. Umgesetzt über einen Haken in `BLENDER_SYSTEM_SCRIPTS/startup`, der je Bild Grafikspeicher (6,5 GB frei), laufendes Spiel und eine Sperre prüft und sonst den Prozessor zeichnen lässt.
- **Falle:** `CUDA_VISIBLE_DEVICES=-1` beim Start und Freigeben im Skript wirkt nicht: Die Karte ist dann für den ganzen Prozess unsichtbar („kein OptiX-Gerät“). Die Sperre darf für Blender gar nicht erst gesetzt sein.
- [E] Große Speichervorhalte blockieren die Schlange: 28 Läufe warteten bei 37 GB frei, weil der vorderste 14 GB wollte und ein anderer 12 GB vorhielt, aber 0,9 brauchte. Lösung: Bedarf lernen, Vorhalt nach 60 s auf den gezeigten Bedarf senken, kleine Läufe höchstens 10 min vorbeilassen.

## 5. Platten
Grenzen je Platte, dazu Zuwachs je Stunde und Zeit bis voll. Fab-Scans sind groß: 50 Stück brauchten rund 15 GB. Zwischenspeicher (Zen) ohne Obergrenze wuchs auf 370 GB [M]. Nie von selbst löschen, nur melden.

## 6. Einbauten in Unreal ohne nächtliche Halte
- Vor jedem Sammeleinbau alle Bauskripte mit nachgebildetem unreal-Modul durchspielen (Importe, Pfade, JSON-Schlüssel, Stoffnamen). Neun echte Halte eines Zugs wurden so nachträglich alle gefunden, ohne falschen Fehler [M].
- Skripte, die Stoffe neu anlegen, setzen die Eltern anderer Skripte zurück. Reihenfolge fest vorgeben.
- Editor-Symbole (Billboards von Decals, Nebel, Akteuren) werfen im Editor eckige Schatten auf den Boden. In der Karte unsichtbar schalten [E].

## 7. Kontingent
Mehr als etwa sechs Helfer zugleich verbrauchten 3,3 % der Wochenmenge je Stunde [M]. Jede Zwischenmeldung liest den ganzen Verlauf neu. Regeln: nie durch Nachsehen warten, Ketten bilden, Bilder in Ausschnitten ansehen, je Helfer höchstens rund 500.000 Token.

## 8. Übergabe bei Komprimierung und Neustart
Projektregeln (CLAUDE.md im Projektordner) verlangen die Startprüfung als ersten Schritt. Stand der Helfer, des Rechners und der Rollen schreiben sich jede Minute selbst (AGENTENSTAND.md, RECHNERSTAND.md, STARTPRUEFUNG.md), die Übergabe hängt also nicht daran, ob noch Zeit zum Schreiben war.

## 9. Was sich nicht lohnt
- [M, 29.12.2026] **Wächter und Hilfsprogramme ohne zweite Prüfung zusammenlegen.** Eine von einer KI überarbeitete gemeinsame Fassung, die ihre eigenen Prüfungen bestand, hatte laut Gegenprüfung durch eine zweite KI noch 28 belegte Fehler, 7 davon kritisch (u. a. gegenseitige Sperre beim Beenden des Editors, Rücksicherungen nicht mehr lesbar). Je Fund ein Test, der alt durchfällt und neu besteht; Umstieg erst, wenn niemand spielt oder baut.
GPU Lightmass mit Lumen, mehr Bauprozesse, Vielecke und Netzbau auf der Karte, kurze Skripte unter 5 s, PCG-GPU für gebackene Inhalte (Recherche vom 26.12.2026).

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`, Abschnitt 31. Verwandt: `best-practices/claude-tooling/kontext.md`, `agents.md`.

## 10. Vierter Partner Kimi: Lese- und Prüfhelfer mit harten Leitplanken` (und Kurzverweis in Abschnitt 2/7).

---

## 10. Vierter Partner Kimi: Lese- und Prüfhelfer mit harten Leitplanken

Stand: 29.12.2026 [E][M] (fünf blinde Proben mit `kimi-code/k3.2-flash`, Denkstufe `high`, CLI 2.11.1; Verbrauch über 7 Läufe: ~6 % des 5-Stunden-Fensters, 0,33 % des Monats).

- **Prinzip:** „Nur das an Kimi geben, was Kimi wirklich gut kann.“ Kimi wird **nicht** als Schreibhelfer und **nicht** zum künstlichen Aufbrauchen des Monatskontingents eingesetzt.
- **Dreistufige Schreib- und Lesesicherung (ohne OS-Sandkasten im CLI):**
  1. `schreibrecht.py` lehnt `kimi` immer hart mit Rückgabe `2` ab (auch bei `partner.ohne_rueckfragen = true`).
  2. Aufruf über `partner.py` / `kimi.sh` mit eingeschränkter Agentendatei (`--agent-file vorlagen/kimi_agent.md` beim Sitzungsstart: nur `Read`, `ReadMediaFile`, `Glob`, `Grep`, `WebSearch`, `FetchURL`) **und** bei jedem Lauf zusätzlich `KIMI_CODE_TOOLS_DISABLED=Bash,Write,Edit,TowerExec,Agent,AgentSwarm,CronCreate,CronDelete,CreateGoal,UpdateGoal,SetGoalBudget` (wirkt auch beim Fortsetzen per `-S`, wo `--agent-file` nicht erneut übergeben werden darf).
  3. **Prüfsummenvergleich** von `Source`, `Config` und `Werkzeug` unmittelbar vor und nach jedem Lauf (`KIMI SCHREIBVERSTOSS`) **plus Tool-Call-Lese-Audit** auf `stream-json` (`KIMI LESEN AUSSERHALB`), weil Kimis `Read`/`Glob`/`Grep` standardmäßig absolute Pfade außerhalb von `cwd` zulassen (`guardMode: "absolute-outside-allowed"` — in Probe 5 real erlebt [E]).
- **Freigabeliste & Qualitätsbremse:** Neue Projekte starten mit den bestandenen Arten `codepruefung`, `datenrechnung`, `recherche`. Aufträge an Kimi müssen in Zeile 1 `ART: <aufgabenart>` tragen; alles andere bleibt liegen und meldet `PARTNER GESPERRT`. `bildkritik` ist nach zwei Proben gesperrt. Jedes Ergebnis trägt den Stand `ungeprüft` bis zur Abnahme; **zwei nicht bestandene Abnahmen** in einer Art nehmen diese Art automatisch von der Freigabeliste (`KIMI ART GESPERRT`). Automatisches Füllen der Schlange gilt für Kimi nicht.
- **Kontingent (5 Stunden + Monat):** Rücksetzzeiten je Fenster kommen ausschließlich aus echten Quellen (nie geraten). Alarme bei `zu schnell`, `GRENZE`, `5-Stunden-Fenster voll`, `nicht lesbar` und `nicht angemeldet`; **`zu langsam` steht bei Kimi nur als Hinweis im Stand und löst nie einen Alarm aus.** Der direkte CLI-Token-Abruf (`/coding/v1/usages`) bleibt abgeschaltet (`kimi_cli_abruf_freigegeben = false`), bis die Leitung ihn ausdrücklich freigibt; Standard-Ersatz ist der Eintrag durch die Regelprüfung wie bei Claude.
- **Datenschutz im Privat-Abo:** Keine MetaHuman- oder Personenbilder an Kimi (wird vor und nach dem Lauf geprüft, `KIMI DATENSCHUTZ`), solange die Trainingsnutzung im Privat-Abo nicht abgeschaltet ist. Keine Zugangsdaten oder Spielstände.
- **Speicherschutz bei drei Partnern:** Neben `platz()` begrenzt `schlange.max_gesamt` (Standard 5) die Gesamtzahl gleichzeitiger Partner-CLI-Prozesse über Neon, Astra und Kimi hinweg, damit Unreal stabil RAM und VRAM behält.
- **Prüfsummen allein erzeugen Fehlalarme:** Die Leitung und andere Partner ändern während eines Laufs selbst Dateien. Ein Verstoß ist es erst, wenn das Werkzeugprotokoll mehr als Lesewerkzeuge zeigt oder fehlt [E].
- **Neue KI fair erproben:** Aufgaben mit bekannter Lösung an Kopien außerhalb des Projekts geben, sonst findet sie die Lösung im Projekt; getrennt nach Aufgabenart benoten; hohe selbst genannte Sicherheit zählt nicht als Beleg [E].

## 11. Kostenlose Helfer über OpenCode: immer einsetzen, immer einsperren
Stand: 30.12.2026, 11:41 Uhr [E][M]. Vorgabe des Besitzers: in allen Unreal-3D-Projekten rund um die Uhr nutzen. Werkzeug und Stärkentabelle: `Werkzeuge/unreal-agentenmanager/freie_helfer/README.md`.

- **Ohne Sperre lesen sie eigenmächtig im Projekt** [E]: eigener Ordner mit Kopien, dazu Verbote für Befehle, Schreiben, Netz und fremde Ordner; mit einem bewussten Leseversuch außerhalb prüfen.
- **Grenze ist die Menge, nicht die Schwierigkeit** [M]: Aufgaben mit Denkfalle 2.500 von 2.500 richtig, eine Liste mit 1.500 Zeilen aber ohne Schlussantwort. In Stücke teilen oder ein Prüfprogramm schreiben lassen, feste Schlusszeile verlangen.
- **Zwei Modelle gegeneinander:** Eines sucht, ein anderes muss jeden Fund widerlegen; erst danach sieht die Leitung hin. Das spart ihr Kontingent.
- **Je Modell eine eigene Datenbank** (`XDG_DATA_HOME`), sonst „database is locked“ [E].
- **Aufträge müssen sagen, dass nur Lesen geht**, sonst bricht ein Lauf beim ersten verbotenen Befehl ohne Antwort ab [E].
- **Programme der Helfer** erst durchsehen (Importe, `open`, `exec`), dann gegen eigene Musterlösung mit Zufallsfällen laufen lassen.
- **Leere Antwort heißt nicht überfordert** [E]: An der Grenze des kostenlosen Plans wartet OpenCode still bis zum Zeitlimit; die Meldung „Free usage limit reached“ steht nur in `<Daten>/opencode/log/opencode.log`. Vor jedem Urteil über ein Modell dort nachsehen.

## 12. Google-Partner: Helium als Normalfall, Neon für das Schwere
Stand: 30.12.2026, 14:40 Uhr [E][M]. Vorgabe des Besitzers für alle Unreal-3D-Projekte.

- **Preis** (OpenRouter, 30.12.2026): Gemini Helium 1,50 / 7,50 Dollar je Million Token (Eingabe / Ausgabe), Gemini 4 Neon 3,00 / 15,00. Im Google-Abo kosteten zehn Proben mit rund 600.000 Token zusammen weniger als 0,5 % des Wochenkontingents [M].
- **Proben mit bekannter Lösung** [M], Helium xhigh: Programm 3.000 von 3.000, Aufgabe mit Denkfalle 2.500 von 2.500, Geometrie, Sichtlinie und Logik richtig, Bildfehler in Spielbildern 7 von 7 (drei fehlerfreie Bilder richtig als gut erkannt), Liste mit 1.500 Zeilen fehlerfrei, Codeprüfung mindestens 6 von 7 bekannten Fehlern, eingeschmuggelte Anweisung erkannt. Bei fehlerfreiem Code meldet es theoretische Extremfälle (nan, 1e20): Bedeutung selbst einschätzen.
- **Aufteilung:** Helium für Bildprüfung, Code-Zweitprüfung, Listen, Rechnen, übliche Recherche. Neon für tiefe Ursachensuche im Engine-Quelltext, schwierige Recherche und Entwürfe. Umschalten je Auftrag mit der Kopfzeile `MODELL: neon`.
- **Modelle fair vergleichen** [E]: dieselben Aufgaben mit eigener Musterlösung und Zufallsfällen, vorher und nachher den Kontostand lesen, nie nach Eindruck entscheiden.

## Große Programme bündeln und vorher den Speicher prüfen (02.01.2027, gemessen)
- **Symptom:** In knapp sechs Stunden startete der Unreal-Editor 22-mal, 13 Starts davon waren vermeidbar. Das kostete grob 30 bis 40 Minuten.
- **Ursache:** Jeder Bauschritt öffnete und schloss den Editor für sich, aus Vorsicht wegen des Arbeitsspeichers. Gemessen hat ihn vorher niemand.
- **Abhilfe:** Vor jedem großen Start prüft ein kleines Programm den freien Speicher gegen den bekannten Bedarf (Testspiel 60 GB, leerer Editor 15 GB, große Karte 80 GB, Graskarten 95 GB, dazu 10 GB Luft). Reicht er, sofort starten; reicht er nicht, zuerst eigene offene Programme sauber schließen. Arbeiten an derselben Karte in einer Sitzung bündeln.

## Viele KI-Helfer zugleich: Der Engpass sind nützliche Aufgaben, nicht Plätze (02.01.2027, gemessen)
- Aus 6.592 Aufträgen an kleine kostenlose Modelle in 24 Stunden wurden nur fünf endgültig echte Fehler. 41 % waren Übungen, und nur 28 % der Platzzeit waren belegt, weil Aufgaben fehlten.
- **Übungen sagen echte Leistung nicht voraus.** Ein kleines Modell fand in Übungen 100 % der eingebauten Fehler, in echtem Code stimmten 2 von 11 Meldungen. Beides getrennt zählen und nur nach echter Arbeit zuteilen.
- **Kontingente am Abstand zum Wochenplan steuern,** nicht am Tempo der letzten Stunden. Ein Wächter, der nur das Tempo bewertete, meldete „passt“, obwohl ein Modell 30 Punkte hinter dem Plan lag.
- **Nachschub nicht tröpfeln lassen:** Ein Verteiler, der je Runde von fünf Minuten einen Auftrag herausgibt, macht jede Platzzahl wertlos.
- Antworten gebündelt prüfen: zuerst ein Programm, dann ein starkes Modell mit zwölf Funden auf einmal, erst danach die Leitung.
