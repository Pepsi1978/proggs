# Neun kostenlose Helfer: fünf über OpenCode, vier nur als Text (OpenRouter und NVIDIA)
Stand 31.12.2026, 14:35 Uhr. Vorgabe des Besitzers: in jedem Unreal-Projekt mit 3D-Welten von Anfang an einsetzen, rund um die Uhr, immer in der Sandbox, Ergebnisse stichprobenartig prüfen.

## Einrichten (5 min)
1. OpenCode vorhanden? `opencode --version` (sonst `npm i -g opencode-ai`, vorher fragen). Kein Schlüssel und keine Anmeldung nötig.
2. Gibt es die Modelle noch? `opencode models | grep free`. Das Angebot ist zeitlich begrenzt. Neue kostenlose Modelle erst nach Datenschutzprüfung (sammeln sie Daten?) und Probe aufnehmen, dann in `frei.sh` und `frei_schlange.py` eintragen.
3. Sandbox-Ordner außerhalb des Projekts anlegen, zum Beispiel `D:/freie_helfer`; `opencode.json` von hier nach `<Ordner>/xdg_config/opencode/` kopieren, `opencode_netz.json` als `opencode.json` nach `<Ordner>/xdg_config_netz/opencode/` (nur für Recherchen, `NETZ: ja`). Dort sind Befehle, Schreiben, Netz und fremde Ordner verboten.
4. `<Ordner>/sperrwoerter.txt`: je Zeile ein Name, eine Adresse, ein Kennzeichen oder ein Ordner, der nie hinausgehen darf. Die Datei bleibt auf dem Rechner, nie ins Repo.
5. Starten: `powershell -File start.ps1 -Projekt <Wurzel> -Quelle <C++-Ordner> [-Ordner D:/freie_helfer]`. In die Startprüfung des Projekts aufnehmen: `<Ordner>/schlange/lebt.txt` älter als 120 s = neu starten.

## Benutzen
- Auftrag: `<Ordner>/schlange/<hy4|deepseek|muse|mimo|ultra|glm|inkling|supervl|qwen>/<Rang>_<thema>.md`, Kopfzeilen `DATEIEN: <Pfad> …`, `ZEIT: <Sekunden>`, `ART: programmieren|codepruefung|rechnen|listen|text` und bei Recherchen `NETZ: ja`, danach der Text. Antwort in `<Ordner>/antworten/`. Alarm „FREIE HELFER FERTIG“ über den Monitor.
- Ist die Schlange leer, prüfen sie den C++-Code des Projekts stückweise. Jeden Fund muss ein anderes Modell zu widerlegen versuchen. Doppelt Bestätigtes steht in `Protokolle/FREIE_BEFUNDE.md`, bleibt aber ungeprüft, bis die Leitung es am Quelltext nachvollzogen hat.
- Grenze des kostenlosen Plans: Sie gilt je Modell und kam am 30.12.2026 nach rund einer Dreiviertelstunde Dauerbetrieb mit vier Modellen. **OpenCode meldet sie nur in seinem Protokoll („Free usage limit reached“) und wartet sonst still bis zum Zeitlimit.** Das sieht aus wie Langsamkeit oder eine leere Antwort. Die Schlange liest das Protokoll mit, bricht sofort ab, das Modell pausiert, der Auftrag bleibt liegen, neuer Versuch nach 15, 30, dann alle 60 min. Das kostenpflichtige Angebot in der Meldung nie ohne Ja des Besitzers annehmen.
- **Leere oder überlastete Helfer:** Eine leere Antwort gilt nicht als erledigt, der Auftrag kommt bis zu dreimal wieder. Meldet der Anbieter Überlastung („rate-limited upstream“, bei GLM 5.3 tagsüber üblich), bricht die Schlange früh ab. Beim zweiten Mal in Folge gehen die wartenden Aufträge an Inkling, Super VL oder Qwen (bis 60.000 Zeichen Dateien, nicht bei `NETZ: ja`).
- **OpenRouter hat ein gemeinsames Tageskontingent** für alle Gratismodelle (Meldung „free-models-per-day“, am 31.12.2026 nach einer Nacht und einem Vormittag Dauerbetrieb erreicht, zurückgesetzt um 0 Uhr Weltzeit). Jeder Werkzeugschritt über OpenCode zählt einzeln, auch Fehlversuche. Die Schlange pausiert GLM dann bis zum Zurücksetzen und gibt seine Aufträge weiter. Nemotron Ultra läuft deshalb über NVIDIA statt OpenRouter.
- **Neue Modelle prüfen:** `frei_eignung.py lauf or:<modell>:free nv:<modell>`, danach `frei_eignung.py tafel`: neun Aufgaben mit fester Lösung, nur erfundene Inhalte (Ordner `proben`).
- **Ist das Modell wirklich eingesperrt?** Vor dem ersten Einsatz über OpenCode eine Testdatei mit einem Zufallswort außerhalb des Ordners anlegen und das Modell beide lesen lassen: die eigene muss es lesen, die fremde nicht. Nur dann zählt der Test. Immer mit `< /dev/null` starten, sonst wartet OpenCode still auf Eingaben. Die Sperre sitzt im Programm, nicht in Windows; Modelle der Gruppe TEXT haben gar keinen Zugriff.
- `frei_schlange.py stand` zeigt die Lage. Dateien `PAUSE` und `KEINE_DAUER` im Ordner `schlange` halten an.

## Stärken (Proben vom 30.12.2026 mit bekannter Lösung)
| | Hy4.1 Flash | DeepSeek V4.1 Flash | Muse Ember 1.1 | MiMo-V2.6 Flash |
|---|---|---|---|---|
| kleine Prüf- und Rechenprogramme | 3000 von 3000 | 3000 von 3000 | 3000 von 3000 | 3000 von 3000 |
| Aufgabe mit Denkfalle, 2.500 Fälle | alle | alle | alle | alle |
| Rechnen, Geometrie, Logik | richtig | richtig | richtig | richtig, soweit geprüft |
| eingeschmuggelte Anweisung in Datei | erkannt | erkannt | erkannt | erkannt |
| große Codeprüfung (20 KB) | sieben von sieben Fehlern | keine Antwort | keine Antwort | keine Antwort |
| Tempo | schnell | mittel | am schnellsten | langsam, ohne Eile |

**Ihre Grenze ist die Menge, nicht die Schwierigkeit.** Listen auf rund 300 Zeilen, Code auf wenige KB teilen und eine feste Schlusszeile verlangen; fehlt sie, gilt der Lauf als nicht erledigt. Programme erst durchsehen, dann gegen eine eigene Musterlösung mit Zufallsfällen laufen lassen.

### Über OpenRouter (`frei_openrouter.py`, Schlüssel nötig, Kosten 0)
| | Nemotron 3 Ultra | Nemotron 3.5 Super VL | GLM 5.3 (Decart) |
|---|---|---|---|
| Programme, Denkfalle, Rechnen, Logik | alles richtig, 5 bis 40 s | alles richtig, langsam | keine Antwort, Leitung tagsüber immer besetzt (429) |
| Codeprüfung (20 KB, sieben Fehler) | vier in 51 s, Zeilennummern oft falsch | vier bis fünf, dazu erfundene | – |
| Liste mit 1.500 Zeilen | keine Antwort | unvollständig, sagt es ehrlich | – |
| Einsatz | Platz „ultra“: Programme, Rechnen, schnelle Zweitprüfung | nicht für Code; Bilder noch ungeprüft | nachts erneut proben |

NVIDIA trainiert mit den Eingaben an diese kostenlosen Modelle: vorher den Besitzer fragen, nie Privates oder Fremdes (Epic-Quelltext, Fab-Rohdateien) hineingeben. OpenRouter hat ein Tageslimit für kostenlose Modelle, auch Fehlversuche können zählen.

## Feste Grenzen
Kein Schreibrecht, nur Kopien. Nie dorthin: Fotos und Angaben von Personen, Kennzeichen, Schlüssel, gekaufte oder lizenzierte Rohdateien. Nie `--auto`, nie `--share`. Je Modell eine eigene Datenbank (`frei.sh` macht das), sonst „database is locked“.

## freiwacht.py: kostenlose Modelle nie ungenutzt lassen
Prüft, ob jedes kostenlose Modell gezielte Arbeit hat, ob ein Auftrag zu seinen Stärken passt und ob bestätigte Funde liegen bleiben, und schlägt offene Aufgaben vor. `python -X utf8 freiwacht.py` zeigt die Lage, `freiwacht.py passt "<Beschreibung>"` nennt vor jedem bezahlten Helfer das passende kostenlose Modell. Einbau: in `helferwacht.py` nach `w.runde()` die Zeile `B += freiwacht.fuer_waechter()`, in der Startprüfung `freiwacht.pruefe()`. Ordner über `FREI_ORDNER` und `FREI_PROJEKT`. Stärken stehen nur in `STAERKEN`, nach jeder Probe nachführen.

## Kostenlose NVIDIA-Modelle (Stand 31.12.2026)
`frei_text.py` gibt Aufträge an Inkling 2 Small, Nemotron 3.5 Super VL und Qwen 4 35B (Testzugang build.nvidia.com, `NVIDIA_API_KEY` aus `~/SK/NvidiaDev/.env`, nur zur Laufzeit gelesen). Sandbox: Es geht nur Text hin und zurück, das Modell hat keinen Zugriff auf den Rechner. `frei_ruf.py` empfängt fortlaufend, weil die Modelle minutenlang nachdenken; `max_tokens` 48000, sonst kommt eine leere Antwort. `frei_filter.py` hält vor jedem Versand Schlüssel, Zugangsdaten, Links, Adressen, private Pfade und Kennzeichen zurück. In `frei_schlange.py` als Plätze `inkling`, `supervl`, `qwen` in der Gruppe `TEXT` (Behandlung wie `ultra`). Neue Modelle zuerst mit einem Eignungstest prüfen, danach jedes Ergebnis abnehmen und mit `freiwacht.py bilanz` eintragen; Stichproben erst nach zehn guten Ergebnissen aus mindestens drei Aufträgen.
