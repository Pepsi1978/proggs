# UpdateZentrale: „Nicht verifiziert“ nach `claude update`, weil die neue claude.exe einige Sekunden lang nicht startbar war (28.11.2026)

> Behoben in UpdateZentrale 1.3.98 (`Services/UpdateKette.cs`) und UpdaterZentrale macOS 1.0.62 (`Services/UpdateKette.swift`).
>
> **Berichtigung 08.12.2026:** Die Ursache bei Claude Code war nicht eine kurz gesperrte Datei, sondern `ignore-scripts=true` in `~/.npmrc`. Der `postinstall` lief nie, und `bin\claude.exe` blieb ein 500-Byte-Platzhalter. Siehe `2026-12-08-updatezentrale-npm-ignore-scripts-claude-platzhalter.md`. Die Nachfrist bleibt für echte kurze Sperren sinnvoll.

## Symptom

Karte „Claude Code CLI“ (claude-cli, Art cli) im Sammellauf 28.11.2026, 11:34: `claude update` meldet „Successfully updated from 2.1.318 to version 2.1.332“, Exit 0. Danach scheitern alle vier Nachprüfungen (`claude.cmd --version`, je 3 s Abstand, ~9 s) mit Exit 1:
`Die Version von …\npm\node_modules\@anthropic-ai\claude-code\bin\claude.exe ist mit der ausgeführten Windows-Version nicht kompatibel.`
Ergebnis: „Nicht verifiziert – Der Stand ließ sich nach dem Update nicht ermitteln“. Um 11:55 las die Prüfung ohne Zutun 2.1.332. Das Update war also angekommen.

## Ursache

- Das npm-Paket `@anthropic-ai/claude-code` legt die native `bin\claude.exe` erst in seinem `postinstall` (`node install.cjs`) ab. Direkt nach dem Update ist die Datei für kurze Zeit unvollständig oder noch nicht freigegeben, etwa weil sie noch geschrieben oder vom Virenscanner geprüft wird. Windows meldet für so eine Datei ERROR_BAD_EXE_FORMAT („nicht kompatibel“).
- Die Nachprüfung der Update-Kette gab nach `MaxNachpruefungen` × `Pause` (4 × 3 s) auf. Diese Frist reicht, solange der Stand lesbar ist, aber nicht, solange die neue Programmdatei noch gar nicht startet.

## Behebung (für die ganze Fehlerart: Stand direkt nach dem Update vorübergehend unlesbar)

Sind alle regulären Nachprüfungen unlesbar, obwohl der Stand vor dem Lauf lesbar war, liest die Kette weiter: alle 10 s, höchstens 90 s lang (`UnlesbarNachfrist`, `UnlesbarPause`). Begrenzt wird die Nachfrist doppelt, über die Zahl der Runden und über die Uhr, damit ein langsamer Dry-Run die Wartezeit nicht vervielfacht. Im Protokoll steht „Der Stand ist gleich nach dem Update nicht lesbar … Warte bis zu 90 s“ und danach „Stand nach N s lesbar“ oder „blieb N s lang unlesbar“. Bleibt er unlesbar, ist das Urteil wie bisher „Nicht verifiziert“. Ein unlesbarer Stand wird also nie als Erfolg gewertet.

Die Nachfrist gilt für alle Arten (cli, npm, winget, reposkript …), nicht nur für Claude Code. Sie greift bei jeder Lesung, die die Nachprüfung beenden würde: bei der letzten regulären und, nach einem Lauf mit „bereits aktuell“, schon bei der ersten. Jede Lesung ist auf `AbschlussLesegrenze` (20 s) begrenzt, die letzte Pause wird auf die Restzeit gekürzt. Bricht der Nutzer auf dem Mac während der Nachfrist ab, endet die Kette als „Abgebrochen“. Unter Windows bricht der Abbruch-Token sie sowieso ab.

Kosten: Hatte ein Programm schon vor dem Lauf keinen lesbaren Stand, kostet die Nachfrist keine Zeit. Bleibt der Stand nach dem Update dauerhaft unlesbar, etwa weil `exePfad` nach einem Upgrade in einen neuen Versionsordner ins Leere zeigt, kostet das einmal bis zu ~90 s je Lauf. Das Urteil ist dann trotzdem „Nicht verifiziert“, der Katalogeintrag muss ohnehin repariert werden.

## Merksatz

Nach einem Selbst-Update kann die neue Programmdatei einige Sekunden lang unbrauchbar sein, wenn ein postinstall sie noch ablegt oder ein Virenscanner sie prüft. Ein Fehler beim Lesen der Version direkt danach heißt nicht „Update kaputt“. Es braucht eine eigene, längere Nachfrist, bevor das Urteil fällt.

## macOS

Dieselbe Nachprüfschleife (4 × 3 s) gibt es in `UpdaterZentrale-macOS`. Ein npm-postinstall, das die native Datei ablegt, oder eine Gatekeeper-Prüfung kann dort genauso kurz blockieren. Die Nachfrist wurde deshalb mitgezogen.
