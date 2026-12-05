# UpdateZentrale: „Versionsabfrage lieferte keine Versionsnummer“, weil die Pipe-Leser über den belegten UI-Thread liefen (05.12.2026)

> Behoben in UpdateZentrale 1.3.102 (`Services/Kommandozeile.cs`, Test `ProzessendeTests.Belegter_UI_Thread_verliert_keine_Ausgabe`).

## Symptom

Sammellauf 05.12.2026, 04:35: Die Karten Claude Code CLI, Codex CLI und Bun melden „Die installierte Version ließ sich nicht ermitteln – Versionsabfrage lieferte keine Versionsnummer“. Das Protokoll enthält nur die Zeile
`[UpdateZentrale] Ausgabe-Pipe wird noch von einem gestarteten Kindprozess gehalten – Lauf nach Prozessende abgeschlossen.`, Exit 0.

Woran man sieht, dass die Diagnose „gehalten“ falsch ist:
- `pipeGehalten:true` steht auch bei `uv --version`, `deno --version`, `kimi --version` und `git`. Keines dieser Programme startet ein Kind, das die Pipe erben könnte.
- Befehle mit unterschiedlicher Startzeit enden in derselben Millisekunde (`befehl.ende` 03:33:39.203–.206 und 03:35:49.298–.301). Das passiert, wenn ein gemeinsamer Engpass frei wird, nicht nach einer Frist pro Befehl.
- Reine `--version`-Aufrufe brauchten 3–5 s statt unter 1 s.

## Ursache

- Die Prüfungen starten vom UI-Thread. Dort legt die App beim Prüfschwung ~40 Karten nacheinander an und ist dadurch einige Sekunden belegt.
- `MitlesenAsync` las stdout und stderr mit `await leser.ReadAsync(...)` **ohne** `ConfigureAwait(false)`. Es wird aufgerufen, bevor `AusfuehrenKernAsync` zum ersten Mal mit `ConfigureAwait(false)` vom UI-Kontext wegspringt. Jede Fortsetzung der Leseschleife landete deshalb in der Warteschlange des WPF-Dispatchers.
- Das Prozessende wartet mit `ConfigureAwait(false)` und läuft deshalb weiter. Danach gibt `AuslaufenLassenAsync` den Lesern 2 s Zeit. Weil die Leser hinter dem belegten Dispatcher hingen, lief die Frist ab: Die App meldete „gehalten“, setzte `lesen.Aus = true` und **verwarf** die Ausgabe, die die Leser danach noch lasen. Ohne Ausgabe gab es keine Versionsnummer.
- Ein Test ohne SynchronizationContext (xUnit, reiner Threadpool, auch künstlich ausgehungert) zeigt den Fehler nicht. Erst ein Einzelthread-Kontext, der wie der Dispatcher 4 s lang nichts abarbeitet, macht ihn reproduzierbar.

## Behebung (für die ganze Fehlerart: Ausgabe eines kurzen Befehls geht unter Last verloren)

- Die Leser laufen auf **eigenen Threads** (`TaskCreationOptions.LongRunning`) mit blockierendem `Read`. Sie hängen weder am UI-Kontext noch am Threadpool. Anonyme Pipes sind unter Windows ohnehin synchron, `ReadAsync` hat also nur einen Pool-Thread je Lesevorgang geparkt.
- `AuslaufenLassenAsync` und das Warten auf `AusfuehrenKernAsync` laufen mit `ConfigureAwait(false)`. Auch das Diagnose-Ende hängt damit nicht mehr am UI-Thread.
- „Ausgabe-Pipe gehalten“ heißt jetzt wieder wirklich: Ein Kindprozess hält die Pipe offen (Update-Skripte, die die neue App starten). Ein echter Halter belegt seinen Leser-Thread bis zu seinem eigenen Ende. Das war schon vorher so, die Zahl der aktiven Leser kehrt danach zum Ausgangswert zurück.
- Das gilt für jeden externen Befehl der App (Versionsabfragen, winget, npm, git, Update-Skripte) und nicht nur für die drei betroffenen Karten.

## Merksatz

In WPF-/WinForms-Apps braucht jede Leseschleife über Prozess-Pipes `ConfigureAwait(false)` oder läuft auf einem eigenen Thread. Sonst hängt sie am Dispatcher, und eine kurze Auslauffrist hält „UI belegt“ für „Pipe gehalten“. Eine solche Frist darf nie Ausgabe verwerfen, die nur zu spät gelesen wurde. Ein Test ohne SynchronizationContext findet diesen Fehler nicht.

## macOS

Nicht betroffen. `UpdaterZentrale-macOS/Services/Kommandozeile.swift` liest über `readabilityHandler` auf GCD-Queues. Die laufen unabhängig vom Main-Thread, und die Daten sammeln sich schon während des Laufs. Die 2-s-Nachlesefrist verwirft dort nichts, sie wartet nur auf EOF. Deshalb wurde nichts portiert.
