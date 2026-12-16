# UpdateZentrale: Git-Update bricht mit 0x8A150006 ab, weil 41 `git fsmonitor--daemon` Git-Dateien halten (12.12.2026)

> Behoben in UpdateZentrale 1.3.128, Review-Befunde in 1.3.129. macOS ist nicht betroffen: brew ersetzt Dateien auch, wenn Prozesse sie offen halten (Unix-Semantik), und es gibt keinen Installer, der laufende Prozesse prüft. Die Updater-Zentrale macOS wurde deshalb nicht geändert.

## Symptom

Sammellauf `sammel-cli-20261212-145416`, Karte **git** (`Git.Git` 2.56.1 → 2.56.1.2): „winget endete mit Code 0x8A150006“, Exit 1 nach 0:22 min, Stand unverändert. Die CLI-Frage („Terminals schließen“) war mit Ja beantwortet. Im Installer-Protokoll (`…\DiagOutputDir\Git.Git.*.log`) steht eine Liste von 41 Einträgen „Git for Windows (PID n)“ und „Please terminate those processes and retry. … Failed to proceed to next wizard page; aborting.“

## Ursache

- In `~/.gitconfig` steht `core.fsmonitor=true`. Damit startet **jedes Repo**, in dem einmal ein git-Befehl lief, einen dauerhaften `git fsmonitor--daemon run --detach` aus `C:\Program Files\Git`. Er endet nie von allein, auch nicht beim Schließen aller Terminals.
- 40 der 41 Daemons gehörten zu Wegwerf-Repos des Tests `Werkzeuge/jarvis-verteilung/test_jarvis_verteilung.py` (`%TEMP%\jv-test-*\{saat,power,hp,mac}`, zehn Testläufe). Der Daemon hält das Verzeichnis offen, deshalb scheiterte auch das `shutil.rmtree(..., ignore_errors=True)` des Tests still.
- Der Git-Installer (Inno Setup) prüft vor dem Kopieren, ob Prozesse Dateien aus dem Git-Ordner nutzen. Im stillen Modus (`/VERYSILENT /SUPPRESSMSGBOXES`) bricht er dann ab, winget meldet nur 0x8A150006. Die Namen der Blocker stehen nur im Installer-Protokoll.

## Vorbeugung

- **Katalog:** `programs.json` → Git bekommt `"fsmonitorStoppen": true`. `UpdateKette` stoppt damit direkt vor **jedem** Update-Aufruf alle Daemons: `Services/InstallerSperre.cs` (`GitFsmonitor`) findet sie über die Named Pipes `…\fsmonitor--daemon.ipc` und schickt jedem den IPC-Befehl „quit“ (pkt-line `0008quit0000`, Antwort `0000`), genau wie `git fsmonitor--daemon stop`. Das braucht kein intaktes Repo (Review 1.3.129: `git -C` scheiterte an halb gelöschten Temp-Repos ohne `HEAD`, an Submodulen und relativen Worktree-Pfaden). Nie pauschal `git.exe`/`bash.exe` beenden: das träfe laufende Commits paralleler Sitzungen.
- **Ganze Fehlerart (jedes winget-Paket):** Scheitert ein Installer, liest `InstallerSperre.Meldung` das von winget genannte Installer-Protokoll („Das Installationsprotokoll ist verfügbar unter: …“ / „Installer log is available at: …“). Listet es blockierende Prozesse („(PID n)“), nennt die Karte sie mit Namen und Anzahl („Dateien in Benutzung: … 41× git.exe …“) statt des Hex-Codes.
- **Wettlauf:** Zwischen Stopp und Installer-Prüfung liegt der Download (~20 s); ein git-Befehl dazwischen startet einen Daemon neu. Bei `fsmonitorStoppen` wiederholt die Kette einen „Dateien in Benutzung“-Fehler daher genau einmal, aber nur wenn nach erneutem Stopp alle im Installer-Protokoll genannten Blocker beendet sind (offene Git Bash → keine Wiederholung, die würde nur erneut scheitern).
- **Keine Reparatursitzung bei offenen Programmen (1.3.130):** Eine Meldung „Dateien in Benutzung: …“ startet keine automatische Claude-Sitzung mehr (`ClaudeUebergabe.AutomatischRelevant`). Die Reparatursitzung blockiert den Git-Installer nämlich selbst: Claude Code führt Hooks, Statuszeile und Befehle über `C:\Program Files\Git\…\bash.exe` aus. Das Git-Update dieser Sitzung lief deshalb erst nach ihrem Ende, abgekoppelt als einmalige geplante Aufgabe.
- **Quelle:** Der Jarvis-Verteilungstest setzt `GIT_CONFIG_COUNT/KEY_0/VALUE_0` auf `core.fsmonitor=false`; seine Temp-Repos starten keine Daemons mehr. Regel für alle Tests mit Wegwerf-Repos: fsmonitor per Umgebung abschalten.

## Erkennen

winget-Update von Git endet mit 0x8A150006 / „Installation fehlgeschlagen mit Exitcode: 1“, obwohl die Terminals zu sind. Prüfen:

```powershell
Get-CimInstance Win32_Process -Filter "Name='git.exe'" | Group-Object CommandLine | Select Count,Name
[IO.Directory]::GetFiles('\\.\pipe\') | ? { $_ -match 'fsmonitor' }
```

Viele `git fsmonitor--daemon run --detach` = diese Ursache. Bleiben danach `bash.exe` mit Elternprozess `claude.exe`, sind es offene CLI-Sitzungen: schließen, nicht beenden.

## Nachtrag 16.12.2026: Git-Bash der Jarvis-Warte-Hooks (UpdateZentrale 1.3.154)

- **Fall:** Sammellauf 06:12, Git 2.56.1 → 2.56.1.2 brach sofort ab („2× bash.exe“). Die Blocker waren keine offenen Terminals, sondern die Jarvis-Warte-Hooks (`jarvis_hook.py lokal warte`, SessionStart/Stop mit asyncRewake) einer Claude-Code-Sitzung, die die UpdateZentrale sieben Minuten vorher selbst für einen anderen Fehler gestartet hatte. Jede interaktive Claude-Code-Sitzung hält so für ihre ganze Laufzeit eine Kette `bash.exe` aus `C:\Program Files\Git` offen.
- **Fehlerart:** Der Installer wurde gestartet, obwohl vorher feststand, dass er an laufender Git Bash scheitert. Der fsmonitor-Stopp hilft dagegen nicht, und Git Bash darf nicht beendet werden (laufende CLI-Sitzungen).
- **Vorbeugung:** `programs.json` → Git bekommt `"warteAufProzesse": ["bash", "sh", "mintty"]` und `"warteMinuten": 3`. Die Update-Kette (`FremdeSperre`) wartet vor jedem Installer-Aufruf höchstens 3 min, bis keine Git Bash mehr läuft. Läuft sie danach noch, startet kein Installer, und die Karte meldet „Noch gesperrt: bash … später erneut aktualisieren“. Dieses Präfix startet wie „Dateien in Benutzung“ keine Reparatursitzung, die selbst wieder eine Git Bash mitbrächte. Gezählt werden nur Prozesse aus `"warteOrdner": "%ProgramFiles%/Git"` (neues Katalogfeld, 1.3.155, Review-Befund): WSL-`bash.exe` (System32), MSYS2/Cygwin-`sh.exe` und fremde mintty blockierten sonst jedes Git-Update dauerhaft. Ein Prozess mit unlesbarem Pfad zählt mit.
- **Zu Ende bringen:** Git lässt sich nur aktualisieren, wenn keine CLI-Sitzung (Claude Code, OpenCode) und kein Git-Bash-Fenster mehr offen ist. Abgekoppelter Weg: `%LOCALAPPDATA%\UpdateZentrale\git-update-manuell.ps1` (wartet bis zu 120 min auf freie Git-Dateien, dann der zwischengespeicherte Installer mit Rechteabfrage), Protokoll `logs\git-update-manuell.log`.
- **macOS:** nicht betroffen (Homebrew-Git hat keinen Installer, der laufende Shells prüft).

## Nachtrag 16.12.2026, 06:21: Katalogfix griff erst nach App-Neustart (UpdateZentrale 1.3.156, macOS 1.0.89)

- **Fall:** Der Wartefix aus 1.3.154 war um 06:19 in `programs.json` committet. Der Lauf um 06:21 scheiterte trotzdem genauso („5× bash.exe“): Die laufende UpdateZentrale (Start 06:10) hatte den Katalog nur beim Start geladen, und jede Karte behielt ihren alten `ProgrammEintrag` bis zum Neustart oder bis „Katalog neu laden“.
- **Fehlerart:** Reparatursitzungen ändern `programs.json` bei laufender App. Die Folgeläufe nutzen den alten Eintrag und scheitern erneut, obwohl die Reparatur schon im Repo liegt.
- **Vorbeugung:** Vor jedem Update-Lauf liest die Karte ihren Eintrag frisch aus `programs.json` (`Katalogdienst.FrischerEintrag`, Windows in place über `ProgrammEintrag.Uebernehmen`; macOS `Katalogdienst.frischerEintrag`). Id und Art bleiben, ein unlesbarer oder halb gespeicherter Katalog lässt den alten Eintrag stehen.
