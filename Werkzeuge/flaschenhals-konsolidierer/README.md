# Flaschenhals-Konsolidierer

Wöchentliche Prüfung aller Regeln, die der Skill `session-flaschenhals` nach Sitzungen aufstellt
(`OpenLauncher/Profiles/ClaudeCode/standard/skills/session-flaschenhals/massnahmen.json` und jede Stelle in deren `ort`).
Ziel: Die Regeln sollen Programmieraufgaben schneller machen, bei gleicher Qualität. Regeln, die bremsen, veraltet sind,
Fehlalarme auslösen oder sich widersprechen, werden verbessert, zusammengelegt oder zurückgenommen.

## Ablauf

1. Beide Update-Zentralen (Windows `UpdateZentrale`, Mac `UpdaterZentrale-macOS`) zeigen die Karte
   „Session-Flaschenhals-Regel-Konsolidierer“ mit letzter und nächster Prüfung.
2. Fällig ist sie, wenn die letzte Konsolidierung auf irgendeinem Rechner (Power-PC, HP-Laptop, Mac) mindestens
   7 Tage her ist. War ein Rechner ein paar Tage aus, ist sie beim nächsten Öffnen einfach fällig.
3. „Aktualisieren“ (oder der Sammelknopf „nicht CLI-kritisch“) ruft `konsolidierer.py starten`: Anspruch per Push ins
   Buch `daten/stand.json` (nur ein Rechner gewinnt), Auftrag aus `auftrag-vorlage.md`, dann eine OpenLauncher-Sitzung
   mit dem neuesten Opus aus `OpenLauncher/models.json`, Profil minimal, Schnellmodus, Effort high.
4. Die Sitzung misst, konsolidiert, schreibt einen Bericht nach `berichte/`, macht ein
   Standard-Review (zwei Agenten, höchstens 20 Befunde) und meldet `konsolidierer.py melden --ergebnis erledigt --zusammenfassung "…"`.
   Erst dann ist die Karte eine Woche lang aktuell; während die Sitzung läuft, zeigt sie auf allen Rechnern „aktuell“
   mit dem Hinweis, wo und seit wann sie läuft. Pausiert nach zwei Fehlstarts steht sie ebenfalls auf „aktuell“, mit dem Zeitpunkt des nächsten Versuchs.

Der versteckte Anmeldestart der Zentrale liest nur, er startet nie eine Sitzung.

## Befehle

| Befehl | Wirkung |
|---|---|
| `status` / `pruefen` | liest das Buch (nur lesen), Zustand `aktuell`, `faellig`, `laeuft`, `blockiert`, `unbekannt` (offline) |
| `starten` | beansprucht den Wochenlauf und schreibt den Auftrag; den Launcher startet die Zentrale |
| `melden --ergebnis erledigt\|fehler` | Abschluss der Sitzung; `erledigt` setzt `letzteKonsolidierung` |
| `freigeben` | gibt den Anspruch zurück (Launcher-Start gescheitert), der Versuch zählt nicht |

Windows `python -X utf8 Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py <befehl>`, Mac `python3 …`.

## Einstellungen (`konfig.json`)

`intervallTage` 7, `claimStunden` 12 (danach verfällt ein Anspruch ohne Meldung), `maxVersuche` 2 (danach Pause von
`fehlerPauseStunden` 24), `launcher` mit Profil, Modus und Effort der Sitzung. Den Prompt ändert man in
`auftrag-vorlage.md` (Platzhalter `{{name}}`), ohne Neubau der Zentralen.

## Prüfwerkzeuge für die Sitzung

- `pruefen.py` (~15 s, liest nur): fehlende Dateien und Rücknahme-Anker, beim Sitzungsstart geladene Zeichen je Quelle, Wartezeit aller
  PreToolUse-Hooks zusammen, Vorher/Nachher-Zahlen jeder Maßnahme über alle Arbeitssitzungen dieses Rechners.
- `test_deploy_guard.py` (OpenLauncher-Wächter) und `test_bau_guard.py` (Kill-Schutz im Bau-Wächter): was blocken und was frei sein muss.
  Neuer Fehlalarm → Fall dort aufnehmen.

## Tests

`python -X utf8 -m unittest test_konsolidierer test_deploy_guard test_bau_guard` (ohne git und Netz: `FLASCHENHALS_SIM`, `FLASCHENHALS_MODELS`).
