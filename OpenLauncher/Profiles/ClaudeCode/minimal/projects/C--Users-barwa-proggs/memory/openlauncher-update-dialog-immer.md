---
name: openlauncher-update-dialog-immer
description: "OpenLauncher nur über update-launcher.ps1/.sh ausliefern (nie von Hand bauen, beenden, starten); das Skript fragt immer per Ja/Nein-Fenster, ohne -Force, ohne Pipe, mit höchstem Zeitlimit; Prüfbau nur in einen TEMP-Ordner"
metadata:
  node_type: memory
  type: feedback
  originSessionId: dc71f848-71d1-4133-9d5b-eb561dc2b840
  modified: 2026-12-12T13:40:47.408Z
---

Zusammengeführt am 12.12.2026 aus openlauncher-deploy-update-skript (12.08.), openlauncher-nur-update-skript (19.08.) und dieser Datei (21.09.): je Thema nur eine Datei, die neueste.

Jede Code-Änderung am OpenLauncher per `pwsh ~/proggs/OpenLauncher/update-launcher.ps1` ausliefern (Mac: `bash ~/proggs/OpenLauncherMac/update-launcher.sh`; Ablauf: Profilregel 13). Das Skript zeigt selbst ein Ja/Nein-Fenster, schließt den laufenden Launcher über `CloseMainWindow()`, baut Release und startet die neue Version. Nie stattdessen von Hand `Stop-Process -Force` + `dotnet build` + `Start-Process`, und Frank auch nicht bitten, den Launcher vorher selbst zu schließen.

Das Fenster kommt immer, auch bei Aufrufen aus Claude Code, Codex oder OpenCode. Nie mit `-Force` bzw. `OPENLAUNCHER_UPDATE_FORCE=1` aufrufen, außer Frank sagt es ausdrücklich. Den Befehl mit dem höchsten erlaubten Zeitlimit starten, damit er nicht abbricht, solange das Fenster auf den Klick wartet. Beim Formulieren der Regel keine Fachbegriffe wie „Tool-Timeout“ verwenden, sondern den Ablauf beschreiben: Frank hat „10 Minuten Tool-Timeout“ als falsch überarbeitet empfunden.

**Why:**
- (von Frank am 12.08.2026 bestätigt) Vor dem Skript wurde wiederholt die ALTE EXE gestartet und als neue gemeldet; Frank sah seine Verbesserungen nicht, Claude behauptete „das ist die neue“ und merkte erst nach langem Suchen, dass es die alte war. Das Skript macht das unmöglich: `$build.ExitCode -ne 0` bricht bei rotem Build ab (statt die alte EXE zu starten), `Test-Path $launcherExe` prüft, dass überhaupt eine neue Datei entstand, `$newLauncher.HasExited` erkennt Sofortabsturz. Ein fehlgeschlagener Deploy ist so als solcher sichtbar. Sekundär: kein hartes Kill (`CloseMainWindow()` + Rückfragedialog), Frank sieht den Neustart. Der Sperr-Hinweis in `SETUP.md` (Schritt 5/6, `MSB3027`/`MSB3021`) ist nur Anlass, nicht Grund: beendet werden muss die App ohnehin.
- Ein früherer Fix (10.09.2026) hat den Dialog bei umgeleiteter Eingabe weggelassen und still „Ja“ angenommen. Updates liefen dadurch ohne Freigabe. Zusätzlich hielten dotnet-Build-Server die Pipe offen, sodass der Agent trotz fertiger Installation ins Zeitlimit lief. Frank war darüber sehr verärgert.

**How to apply:**
- Bei jeder OpenLauncher-Änderung direkt das Skript aufrufen. Läuft eine Instanz, erscheint der Bestätigungsdialog: darauf warten, nicht auf manuelles Schließen ausweichen. Der Hook `openlauncher-deploy-guard` blockt Bauen, Beenden und Starten von Hand.
- Prüfbau ohne Installation (Profilregel 9/22): `dotnet build OpenLauncher.csproj -o "$env:TEMP\claude\ol-check"` (Ausgabe in TEMP, tmp oder Scratchpad); den lässt der Hook seit 12.12.2026 durch, er berührt die Launcher-EXE nicht. Nacktes `dotnet build` ohne solches `-o` nur beim Erstbau oder bei geschlossener App.
- Aufruf nie in eine Pipe leiten (`| Select-Object -Last N` o. ä.). Am 21.09.2026 lief der Aufruf so ins Zeitlimit, obwohl die neue Version schon lief: vermutlich hält der gestartete Launcher bzw. der Build-Server den Ausgabekanal offen. Das Skript deshalb direkt ausführen, ohne Pipe.
- Wenn ein Dialog „hängt“, hol ihn nach vorne (topmost) und begrenze ihn zeitlich (dann gilt „Nein“). Entferne ihn nie. Details stehen im Almanach `bugs/werkzeuge/update-skript-modaler-dialog.md`.
- Nach jedem Deploy die laufende Version gegenprüfen (`Get-Process OpenLauncher | Select-Object @{n='V';e={$_.MainModule.FileVersionInfo.FileVersion}}`) und die Nummer nennen: genau daran scheiterte es damals. Siehe `OpenLauncher/SETUP.md`, Schritt 5 und 6.
- Farben/Statusline sind unabhängig, die repariert der Launcher selbst: [[apps-nie-aus-claude-shell-starten]]. Siehe [[claude-profile-architektur-launcher]].
