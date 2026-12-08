# UpdateZentrale: Nach `claude update` ist claude.exe nur ein 500-Byte-Platzhalter, weil ~/.npmrc `ignore-scripts=true` setzt (08.12.2026)

> Behoben in UpdateZentrale 1.3.105 (`Providers/NpmGlobal.cs`, `Providers/CliAktualisierer.cs`, `Models/ProgrammEintrag.cs`, Katalog `programs.json`).
> Berichtigt die Deutung von `2026-11-28-updatezentrale-claude-update-exe-kurz-unlesbar.md`.

## Symptom

Sammellauf 08.12.2026, 03:12, Karte „Claude Code CLI“: `claude update` meldet „Successfully updated from 2.1.332 to version 2.1.337“. Danach liefert jede Versionsabfrage „…\claude-code\bin\claude.exe ist mit der ausgeführten Windows-Version nicht kompatibel“, auch nach 90 s Nachfrist. Der OpenLauncher startet Claude Code nicht mehr: `The specified executable is not a valid application for this OS platform`.
Dasselbe Ergebnis („Der Stand ließ sich nach dem Update nicht ermitteln“) gab es schon am 05.11. und 28.11.2026. Jedes Mal hat eine Sitzung danach von Hand `node install.cjs` ausgeführt (am 02.11. belegt).

## Ursache

- `bin\claude.exe` im npm-Paket `@anthropic-ai/claude-code` ist nur ein 500-Byte-Shell-Skript („claude native binary not installed“). Die echte Binärdatei (~380 MB) liegt im Unterpaket `@anthropic-ai/claude-code-win32-x64` und wird erst im `postinstall` (`node install.cjs`) per Hardlink an `bin\claude.exe` gelegt.
- `C:\Users\barwa\.npmrc` enthält seit 15.03.2026 `ignore-scripts=true` (Absicherung gegen Supply-Chain-Angriffe). `claude update` ruft intern `npm install --global @anthropic-ai/claude-code@<neu>` auf. npm lässt den `postinstall` deshalb weg, und der Platzhalter bleibt.
- Die Deutung vom 28.11. („Datei kurz gesperrt oder vom Virenscanner geprüft“) war falsch. Die 90-s-Nachfrist hilft hier nicht.
- Daneben gefunden: Unter npm 12.2 führt `--allow-scripts=<paket>` **allein** bei `ignore-scripts=true` kein Skript aus. Erst `--ignore-scripts=false --allow-scripts=<paket>` lässt genau die genannten Pakete laufen (am 08.12.2026 mit einem Testpaket und mit claude-code 2.1.337 in einem Wegwerf-Präfix nachgestellt). Die Katalogeinträge `npm-firebase` (`protobufjs,re2`) und `kimi-cli` (`@moonshot-ai/kimi-code,node-pty`) haben ihre Skripte deshalb bisher nie ausgeführt.

## Behebung (ganze Fehlerart: ein npm-Werkzeug braucht seine Installationsskripte, die npmrc verbietet sie)

1. Neues Katalogfeld `npmSkripte` (Liste von Paketen). Nach jedem Update eines global per npm installierten Werkzeugs (`NpmGlobal.Betrifft`) holt `NpmGlobal.SkripteNachholenAsync` deren Skripte nach:
   `npm rebuild -g --ignore-scripts=false --allow-scripts=<pakete> <pakete>`. Nur die genannten Pakete führen Skripte aus, die npmrc-Absicherung bleibt für alles andere bestehen.
2. Nachgeholt wird nur, wenn npm das Paket beim Update neu angelegt hat (Schreibzeit seiner `package.json` hat sich geändert). Ohne Änderung, etwa bei „bereits aktuell“, würde `install.cjs` die gerade laufende `claude.exe` ersetzen wollen und an EPERM scheitern.
3. Scheitert das Nachholen, endet das Update als Fehler mit klarer Meldung statt als „nicht überprüfbar“.
4. Die Wiederherstellung nach einem abgebrochenen npm-Lauf (`WiederherstellArgumente`) trägt dieselbe Freigabe.
5. Katalog: `claude-cli` bekommt `"npmSkripte": ["@anthropic-ai/claude-code"]`. `npm-firebase` und `kimi-cli` bekommen zusätzlich `--ignore-scripts=false`.

Sofortreparatur am 08.12.2026, 03:26: `node install.cjs` im Paketordner, danach `claude --version` → 2.1.337. `npm rebuild -g …` wie oben wurde vorher in einem Wegwerf-Präfix geprüft: Platzhalter 500 Byte → 381 035 680 Byte.

## Merksatz

Meldet eine npm-Programmdatei nach einem Update „nicht kompatibel“ / „not a valid application“, zuerst ihre Größe ansehen. Ein paar hundert Byte heißt: der `postinstall` lief nicht. Hier liegt das an `ignore-scripts=true` in `~/.npmrc`. Unter npm 12 braucht eine gezielte Ausnahme **beide** Schalter: `--ignore-scripts=false --allow-scripts=<paket>`.

## macOS

Die Mac-Zentrale aktualisiert Claude Code über den nativen Installer (`~/.local/bin/claude`, `claude update` ohne npm). Die Ursache tritt dort nur auf, wenn Claude Code per npm installiert ist **und** `~/.npmrc` `ignore-scripts=true` setzt. Das ist von hier aus nicht prüfbar. Die Mac-Zentrale kennt `npmSkripte` noch nicht, unbekannte Felder im gemeinsamen Katalogschema ignoriert sie. Falls nötig: dort denselben Nachholschritt einbauen.

## Ergänzung: Die Prüfung repariert den Platzhalter selbst (UpdateZentrale 1.3.109)

Derselbe Platzhalter ließ auch die **Prüfung** scheitern („Die installierte Version ließ sich nicht ermitteln – Versionsabfrage endete mit Code 1“, Startprüfung 08.12.2026, 03:23). Der Nachholschritt aus 1.3.105 griff nur nach einem sauberen Update über die Zentrale. Claudes eigenes Hintergrund-Update, `npm i -g` von Hand oder ein abgebrochener Update-Lauf hinterlassen denselben Platzhalter, und die Karte blieb dann auf „Fehler“, bis jemand `node install.cjs` von Hand ausführte.

Umbau: Der Nachholschritt hängt jetzt am erkannten Zustand, nicht mehr am Update-Weg.

- `NpmGlobal.Platzhalter`: liest das `bin`-Feld der `package.json` jedes `npmSkripte`-Pakets, nur Ziele innerhalb des Paketordners, und meldet jede `.exe`, die kein vollständiges PE-Programm ist. Geprüft werden „MZ“, die „PE“-Signatur und ob ein Abschnitt über das Dateiende hinausreicht (abgebrochene Kopie). Die Prüfung ist strukturell und hängt nicht am lokalisierten Fehlertext, der als Mojibake ankommt.
- `NpmGlobal.PlatzhalterReparierenAsync` ersetzt den Vergleich über `PaketStand`. `npm rebuild -g --ignore-scripts=false --allow-scripts=…` läuft
  - abbruchfest mit `CancellationToken.None`, denn ein halber Lauf hinterließe eine abgeschnittene exe,
  - nur nacheinander (Semaphore),
  - erst wenn im Paketordner 20 s lang keine Datei mehr geschrieben wurde, weil npm sonst vielleicht noch entpackt,
  - mit einer Wirkungsprüfung danach („Nachholen ohne Wirkung“).
  Ein Fehlschlag wird für denselben Paketstand nicht wiederholt. `BeendenProblem` gilt als Fehler, und die npm-Ausgabe kommt ins Protokoll der Karte.
- Die Reparatur greift an vier Stellen:
  - in `CliAktualisierer.PruefenAsync` vor der Versionsabfrage,
  - in `FingerabdruckAsync`, denn Vorprüfung und Nachprüfschleife lesen den Fingerabdruck vor der Prüfung,
  - **vor** dem Update, sonst startet `claude.cmd update` nur den Platzhalter,
  - **nach jedem** Update-Lauf, auch nach Fehlschlag oder Abbruch.
  Das ist kein Update, die installierte Version bleibt gleich.
- `WiederherstellArgumente` trägt keine Skript-Freigabe mehr. Ein älteres npm ohne `--allow-scripts` würde sonst die Skripte aller Abhängigkeiten ausführen. Die Platzhalter-Reparatur danach holt nur die genannten Pakete nach.
- Nachgeprüft am 08.12.2026, 03:40: Live-Prüfung `claude-cli` ergibt `Aktuell, 2.1.337`. Unit-Test: Platzhalter-Skript, echtes Programm (`whoami.exe`), halbierte Kopie, nur „MZ“, bin-Ziel außerhalb des Pakets.

Merksatz: Eine Reparatur, die nur im Update-Weg sitzt, deckt Änderungen von außen nicht ab. Sie gehört an den erkannten Zustand und muss auch in Prüfung und Fingerabdruck greifen, und das abbruchfest.
