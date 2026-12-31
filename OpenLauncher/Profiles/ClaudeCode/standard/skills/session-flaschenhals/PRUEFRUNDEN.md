# Prüfrunden je Rechner (Bedarfsdatei: nur bei einer Konsolidierung oder Hook-Änderung lesen)

Gekürzt am 22.12.2026, ergänzt am 31.12.2026. Die ausführlichen Protokolle vom 19.11., 12.12. und 19.12.2026 stehen im Git-Verlauf dieser Datei.

## Umgebung und Übergabeweg

| Rechner | Shell des Bash-Werkzeugs | Befehlstext in der Befehlszeile der Shell? | Python | Besonderes |
|---|---|---|---|---|
| Windows (Claude Code 2.1.346 bis 2.1.355) | Git Bash | meist nein (stdin; selten `bash -c "… eval '…'"`, 2 von 13). PowerShell-Werkzeug: nie (Umgebungsvariable) | `python` | kein pkill/pgrep. `python3` ist nur eine Hülle des Power-PC in `~/bin`: Hooks rufen `python` |
| macOS 27.2.1 | zsh: `zsh -c 'source …snapshot… && eval …'` | ja (`ps -o args= -p $$`, 19.12.2026) | `python3` 3.15.2, daneben 3.9.6 | `/bin/bash` 3.2. App `OpenLauncher.app`, Prozess `OpenLauncher`, Bundle `de.frank.OpenLauncher` |
| Hostinger (Ubuntu 24.04) | bash: `/bin/bash -c 'source …snapshot… && eval …'` | nicht nachgemessen (siehe Offen) | `python3` 3.12.3 | TZ Europe/Berlin, lsof und fuser da, procps zeigt CPU nur in ganzen Sekunden (deshalb `/proc`). Handy und Tablet gleichzeitig im Tunnel. Kein OpenLauncher |

Folge: Sperren gegen Selbsttreffer (M2 Kill-Schutz, M34 Warteschleife) sind nur sinnvoll, wo der Text in der Befehlszeile steht.
Unter Windows trägt ihn immer die verschachtelte `powershell -Command "…"`, die eigene Bash nur selten.

## Gesichert (nicht erneut prüfen)

- Ein Vordergrundbefehl wird nach 60 s in den Hintergrund verschoben, nicht abgebrochen (Server 19.11., echter Gradle-Bau).
- Bau-Wächter: Heredocs an python/node/cat, Commit-Texte und Suchmuster sind Daten (nur die Bump-Prüfung liest Python-Heredocs weiter, sie
  können den Versionslog schreiben, M5); Heredocs an bash/pwsh werden geprüft; Schalter
  mit Wert (`pkill -u jarvis -f X`) werden übersprungen; adb-Pfad in Anführungszeichen wird erkannt. Windows 22.12.: 13 von 13
  Eingaben richtig (pwsh-Heredoc mit Stop-Process blockt, Python-Heredoc mit Kill- oder adb-Text frei).
- Kill-Schutz: `Werkzeuge/flaschenhals-konsolidierer/test_bau_guard.py`. Frei sind nur drei wörtliche Formen
  (Name auf andere Programme begrenzt, feste `ProcessId=123`); Replay 31.12.: 62 von 98 Sperren frei. Meldungstexte laufen durch `.format`:
  Klammern verdoppeln, sonst ist der Hook stumm (fail-open). Hook-Änderungen immer über `main()` testen.
- Lauf-Wächter: CPU als Zuwachs je Prozess, zsh-Hülle zählt nicht, adb-Schritte = ÜBERTRÄGT, flock-Warten (Server) und
  Overlay-Wartezeile (höchstens 10 min) = WARTET. Windows 22.12.: 31 echte Prüfungen ohne falsches HÄNGER?, Overlay-Zeile auch im
  Hintergrundlauf des PowerShell-Werkzeugs WARTET. Ein stiller 400-MB-Push am Mac heißt LÄUFT, das ist richtig.
- Deploy-Wächter: `Werkzeuge/flaschenhals-konsolidierer/test_deploy_guard.py` (Tabelle Windows und Mac). Am Server endet er sofort:
  `dotnet build -p:EnableWindowsTargeting=true` ist dort die erlaubte WPF-Prüfung.
- auf-beide.sh erkennt Jarvis am App-Ordner oder Dateinamen, auch mit Windows-Pfaden (`C:\…\Jarvis\app\…`), nie am Benutzer `jarvis`.
- Alle PreToolUse-Hooks laufen parallel, der langsamste bestimmt die Wartezeit: immer alle zusammen messen (`pruefen.py`, M92).

## Bewusst so gelassen

- eintrag.py schreibt nicht atomar: Das Fenster ist winzig, und `os.replace` scheitert unter Windows an einer offenen Datei.
- `update-launcher.sh; open -a OpenLauncher` bleibt frei: Ein echter Skriptaufruf gibt den ganzen Befehl frei, unter Windows genauso.
- Stichtag eines Sammeleintrags = jüngste gemessene Teilmaßnahme (M42: 23.11.2026). Später unterschätzt er die Wirkung höchstens.
- `sleep` in einer Warteschleife heißt WARTET (Regel 24); endlose Prozess-Warteschleifen deckt M34 ab.
- Regel 24 nennt noch „auf dem Server Gradle mit run_in_background“: spart 60 s Warten, ist aber keine Pflicht mehr.

## Offen

- **Server:** Marker im Befehl, dann `tr '\0' ' ' </proc/$$/cmdline`. Steht der Text nie dort, M2 und M34 dort lockern.
- **Mac:** Die Hook-Zeile des Deploy-Wächters ruft seit 22.12. `python3 -X utf8 …/openlauncher-deploy-guard.py` direkt. Einmal in
  einer echten Sitzung prüfen: `killall OpenLauncher` blockt, `git status` ist frei. Danach können die Hüllen `.sh` und `.ps1` weg.
- **Mac:** apk-install.sh (Wahl per Seriennummer) einmal mit Handy und Tablet gleichzeitig verbunden ausführen.
- **Server, Profil strict:** verweist auf 43 Hooks unter `~/.claude/hooks`, den Ordner gibt es dort nicht. Bewusst nicht umgebogen (39 nie
  unter Linux gelaufene Hooks würden scharf). Frank entscheidet, ob strict auf dem Server gebraucht wird.
