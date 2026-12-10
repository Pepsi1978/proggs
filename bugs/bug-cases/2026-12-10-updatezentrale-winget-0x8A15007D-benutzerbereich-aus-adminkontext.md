# UpdateZentrale: winget-Update eines Benutzer-Pakets aus der erhöhten Zentrale endet mit 0x8A15007D (10.12.2026)

> Behoben in UpdateZentrale 1.3.112. macOS ist nicht betroffen: die Updater-Zentrale macOS startet brew immer als angemeldeter Benutzer, sudo kommt nur innerhalb von brew über den Askpass-Helfer vor; es gibt dort keinen „erhöhten“ Prozess, aus dem ein Benutzer-Paket abgelehnt werden könnte.

## Symptom

Sammellauf `sammel-20261210-144521`: Karten **bat** (`sharkdp.bat`) und **shellcheck** (`koalaman.shellcheck`) schlugen fehl, Stand vorher = nachher (0.26.1), Meldung „winget endete mit Code 0x8A15007D.“ Im Protokoll: „Der angeforderte Vorgang ist aus einem Administratorkontext für Pakete nicht zulässig, die im Benutzerbereich installiert sind.“ Rechte: Administrator.

## Ursache

- Die UpdateZentrale steht auf „Immer als Administrator“ (AppCompat `~ RUNASADMIN`), jedes Kind erbt das erhöhte Token.
- Portable winget-Pakete (bat, fd, ripgrep, fzf, jq, delta, lazygit, shellcheck, shfmt, trivy, ffmpeg, rclone, scrcpy …) liegen im **Benutzerbereich** unter `%LOCALAPPDATA%\Microsoft\WinGet\Packages\<Id>_<Quelle>`.
- winget lehnt jede Änderung an Benutzer-Paketen aus einem Administratorkontext ab: `0x8A15007D`. `winget list` funktioniert dagegen erhöht, deshalb meldete die Vorprüfung korrekt „Update verfügbar“.
- Es gibt keinen winget-Schalter dagegen; `--scope user` hilft erhöht nicht, `RunAsInvoker` (`alsAufrufer`) senkt keine Rechte, es unterdrückt nur Elevation-Anforderungen.

## Behebung

- Neuer Startweg `Kommandozeile.AusfuehrenAsync(..., ohneErhoehung: true)` (`Services/Kommandozeile.OhneErhoehung.cs`): Läuft die Zentrale erhöht, holt er das Token der Windows-Shell (Explorer, `GetShellWindow`), prüft gleiches Benutzerkonto und „nicht erhöht“ (`TokenElevation`), startet das Werkzeug über `CreateProcessWithTokenW` angehalten und unsichtbar, hängt ein `Process`-Objekt an und setzt es fort. Ausgabe per `cmd /d /s /c "… > datei 2>&1"` (Exit-Code 0x8A15xxxx kommt unverkürzt durch, gemessen), Zeitlimit, Ruhezeit-Lebenszeichen, Baum-Kill und Diagnose wie beim normalen Weg.
- `WingetAktualisierer.AktualisierenAsync`: Liegt das Paket im Benutzerbereich (Ordner `%LOCALAPPDATA%\Microsoft\WinGet\Packages\<WingetId>_*` vorhanden), startet `winget upgrade` gleich ohne Erhöhung. Für alle übrigen Benutzer-Pakete (MSI/EXE im Benutzerbereich) gilt: endet der erhöhte Lauf mit 0x8A15007D bzw. dem Text (DE/EN), wird derselbe Aufruf genau einmal ohne Erhöhung wiederholt und für den Rest des App-Laufs gemerkt. Scheitert auch das, nennt die Karte die Ursache im Klartext statt nur den Code.
- Gegenrichtung (Review, 1.3.113): Lief ein Paket wegen eines liegengebliebenen Packages-Ordners vorab ohne Erhöhung und scheitert am Start (keine Shell, Sekundäre Anmeldung aus, cmd-Sonderzeichen) oder an fehlenden Rechten, folgt genau ein erhöhter Lauf. Ein gescheiterter Start ohne Erhöhung bekommt eine eigene Meldung, nie mehr den irreführenden Rat „Als Administrator neu starten“.

## Nachweis

Erhöhte Probe (10.12.2026, `Start-Process -Verb RunAs`, Debug-Bau 1.3.113): `Kommandozeile.AusfuehrenAsync(..., ohneErhoehung: true)` startete `whoami /groups` mit mittlerer Integritätsstufe (`S-1-16-8192`, nicht `S-1-16-12288`). `winget list --id sharkdp.bat` lieferte Exit 0 und 0.27.0, eine unbekannte Id Exit `0x8A150014` unverkürzt, deutsche Umlaute lesbar.

## Erkennen

winget-Update mit `0x8A15007D`, Protokoll „Rechte: Administrator“, Text „Administratorkontext … Benutzerbereich“: Das Paket liegt im Benutzerprofil. Manuell hilft derselbe `winget upgrade` aus einem nicht erhöhten Terminal.
