# Agenten-Shells: Aliase und Warte-Schleifen, die ewig hängen

Stand: 15.11.2026 (macOS, zsh, Claude Code mit Shell-Schnappschuss, eza 0.2x)

## Bug 1: `ls`-Alias auf eza hängt in Agenten-Shells
- **Symptom:** Ein fertiger Gradle-Bau (APK nach wenigen Minuten da) lief 10 Minuten bis in den Timeout des Bash-Werkzeugs, danach 20 Minuten im Hintergrund weiter.
- **Root Cause:** `~/.zshrc` setzte `alias ls='eza …'`. Claude Code übernimmt Aliase in den Shell-Schnappschuss jeder Sitzung. `ls -t <datei> | head -1` wird zu `eza -t <datei>`; bei eza ist `-t` „--time FELD“, der Pfad wird als Feld verschluckt, eza hat keinen Pfad mehr und liest Dateinamen von der Standardeingabe. Die ist beim Agenten eine offene Pipe: eza wartet ewig, ohne Fehlermeldung.
- **Fix (Stufe 3, Eliminierung):** Die Komfort-Aliase (`ls`, `ll`, `cat`→bat, `tree`) stehen in `~/.zshrc` nur noch, wenn die Shell interaktiv ist, stdin und stdout ein Terminal sind und keine Agenten-Variable gesetzt ist (`CLAUDECODE`, `CODEX_SANDBOX`, `OPENCODE`, `JARVIS_AUFTRAG_ID`). Gilt für neue Sitzungen; eine laufende Sitzung behält ihren alten Schnappschuss.
- **Muster-Erkennung:** Ein Befehl hängt ohne Ausgabe, obwohl die eigentliche Arbeit (Bau, Datei) fertig ist → `ps -o pid,etime,command` auf die Kindprozesse; ein Werkzeug mit 0 % CPU wartet auf stdin. Im Zweifel `command ls` bzw. `\ls` oder `</dev/null` verwenden.

## Bug 2: Warte-Schleife mit `pgrep -f` findet sich selbst
- **Symptom:** `until … ! pgrep -f "gradlew -q assembleDebug"; do sleep 5; done` endete nie.
- **Root Cause:** `pgrep -f` durchsucht die ganze Befehlszeile. Die Schleife selbst (und die wartende Eltern-Shell) enthalten genau diesen Text, also gilt der Bau immer als „läuft noch“.
- **Fix:** Keine eigenen Warte-Schleifen um einen Bau. Den Bau direkt im Vordergrund starten (`bash gradlew assembleDebug -q`, ohne Pipe in `head`), ist er länger, schiebt ihn das Werkzeug in den Hintergrund und meldet sich beim Ende selbst. Muss doch gewartet werden: auf das Ergebnis prüfen (APK-Zeitstempel neuer als der Start, `output-metadata.json`), nie auf Prozessnamen.

## Bug 3: `wc -l` auf macOS rückt die Zahl ein, Warte-Schleife läuft blind bis zum Ende
- **Symptom:** `S=$(wc -l < log); … tail -n +$S log | grep -q "Meldung fertig"` wartete 60 min, obwohl die Meldung nach 14 min im Log stand (24.11.2026).
- **Ursache/Fix:** BSD-`wc` liefert `    4313`; `tail -n +    4313` scheitert bei jedem Durchlauf („illegal offset“) auf stderr, `grep -q` sieht nichts. Zahl normieren: `S=$(( $(wc -l < log) ))`, und eine Warte-Schleife beim ersten Fehler abbrechen lassen (`|| exit 1`), statt sie still weiterlaufen zu lassen.

## Bug 4: PowerShell-Skript mit `git` aus Git Bash gestartet: Fenster „App auswählen“, Befehl hängt (Windows, 22.12.2026)
`pwsh -File x.ps1` aus dem Bash-Werkzeug erbt dessen PATH und nimmt für `git` eine Shell-Hülle ohne Endung (`~/.local/bin/git`, `~/bin/git`).
Skripte mit git-Aufrufen im PowerShell-Werkzeug starten oder darin `git.exe` schreiben; prüfen mit `(Get-Command git).Source` (M94).
**Behoben am Power-PC (23.12.2026):** Die Hüllen (Codex-Git-Sperre vom 15.05.2026, `~/bin/git`, `~/bin/git.cmd`, `~/.local/bin/git`) waren tot, ihre Helfer unter `~/.codex/hooks` gab es nicht mehr. Sie liegen jetzt außerhalb des PATH in `~/.local/share/git-huelle-alt-2026-12-23`.
Kommt das Fenster auf einem anderen Windows-Rechner: `(Get-Command git -All).Source` aus Git Bash heraus prüfen; jeder Treffer ohne `.exe` ist die Ursache. Nie ein Skript ohne Endung mit dem Namen eines Windows-Programms in einen PATH-Ordner legen.

## Verwandte Fallen (geprüft)
- `cat`→`bat`: im Nicht-Terminal unkritisch, aber ebenfalls nur noch im echten Terminal aktiv.
- `Jarvis/gradlew` ohne Ausführungsrecht: immer `bash gradlew`; eine Pipe auf grep verschluckt den Fehler, deshalb die APK mit aapt2 prüfen (siehe Gedächtnis „OpenLauncher Server“).

## Absicherung gegen lange Wartezeiten (alle Plattformen, 15.11.2026)
- **Zeitlimit 60 s im Minutentakt:** Bash über `BASH_DEFAULT_TIMEOUT_MS`/`BASH_MAX_TIMEOUT_MS` = 60000 in allen Profil-`settings.json`, PowerShell über `build-ablauf-guard.py`. Claude Code schiebt den Befehl dann in den Hintergrund (Ausnahme: Befehle, die mit `sleep` beginnen, werden abgebrochen). Jede weitere Minute sichtbar: `Werkzeuge/lauf-waechter/minute.py` (FERTIG über `[exited with code N]`, CPU-Zeit-Delta statt Durchschnitt, WARTET bei Dialog/Overlay/sleep). Codex, OpenCode und Co. brechen beim Zeitlimit ab: dort lange Befehle selbst mit `&` und Log starten. Hinweise an das Modell nur per `additionalContext`, `permissionDecisionReason` sieht bei allow nur der Nutzer.
- **Warteschleifen:** Der Wächter blockt `until/while … pgrep -f "<text im eigenen Befehl>"` (auch mehrzeilig); Klammer-Trick, `^`/`$`-Anker und Variablen bleiben erlaubt.
- **Alte Schnappschüsse:** Die befristete Umschreibung `unalias …; eval '<befehl>'` im Bau-Wächter ist seit 19.11.2026 entfernt: Kein Mac-Schnappschuss enthält die Aliase noch. Taucht wieder einer auf, gilt: Ein `unalias` im selben Befehl wirkt nicht (Aliase werden beim Einlesen ersetzt), erst ein inneres `eval` danach.
- **Messwerte Mac:** Jarvis-Bau ohne Änderung 0,5 s, mit Änderung unter 1 Minute (warmer Daemon, Vorwärmen aktiv). Deutlich länger = Fehler, sofort nachsehen.
