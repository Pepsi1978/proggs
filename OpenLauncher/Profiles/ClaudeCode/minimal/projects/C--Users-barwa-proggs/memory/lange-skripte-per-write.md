---
name: lange-skripte-per-write
description: "PowerShell-Fallen (deutsche Anführungszeichen, $var:, Aliase, [IO.File]) und CRLF in Ersetzskripten; lange Heredocs wieder erlaubt"
metadata:
  node_type: memory
  type: feedback
  originSessionId: b7db77d8-d4f1-438f-b516-b06f24346713
  modified: 2026-12-12T13:13:37.820Z
---

**Lange Heredocs (M1, überholt 12.12.2026):** wieder erlaubt; Claude Code reicht Befehle meist per stdin an bash weiter. Scheitert eins mit `unexpected EOF while looking for matching`, dasselbe Skript per Write in den Scratchpad und `python -X utf8 <datei>` (Almanach `bugs/claude-tooling/python-windows.md` §10.1). Verwandt: [[bash-commit-heredoc-syntax]].

**Ersetzskripte:** Kotlin-Dateien im Repo haben oft CRLF. Nach dem Lesen CRLF in LF umwandeln (`chr(13) + chr(10)` → `chr(10)`, nie per sed oder printf einsetzen), beim Schreiben zurückwandeln, sonst scheitert jeder mehrzeilige Treffer (Sitzung 9d83ba1b, ~2 min). Für alle Rechner: `bugs/claude-tooling/python-windows.md` §10.2.

**PowerShell und deutsche Anführungszeichen:** PowerShell behandelt die Zeichen U+201E und U+201C (deutsche Anführungszeichen) wie normale doppelte Anführungszeichen. Steht so ein Zeichen in einem Befehl oder in einem doppelt oder einfach gequoteten String, bricht der Parser ab („Unerwartetes Token“ bzw. „Fehlender Eigenschaftsname nach Verweisoperator“). Code mit deutschen Anführungszeichen deshalb per Edit/Write ändern, in Suchmustern `\u201e` schreiben (Sitzung e52f3b2f, 2 Fehlschläge).

**PowerShell-Fallen (Sitzung 6fc10676, 5 Fehlschläge):** In doppelt gequoteten Strings `"$var:"` als `"${var}:"` schreiben. Hilfsfunktionen nie `R`, `H`, `r` nennen (eingebaute Aliase, `R` = Invoke-History). Text mit `$`-Zeichen oder deutschen Anführungszeichen (Gradle `$projectDir`, Doku-Sätze) immer per Edit/Write, nie im Befehl. Mehrzeilige `.Replace()` scheitern still an CRLF: Treffer prüfen oder Edit nehmen.

**PowerShell [IO.File] und Variablennamen (Sitzung 3320ad98, 2 Fehlschläge, 19k Fehlerausgabe):** `[IO.File]::…` löst relative Pfade gegen das Prozess-Arbeitsverzeichnis auf, nicht gegen `cd`/`Set-Location` → immer absolute Pfade. Variablen sind ohne Groß-/Kleinschreibung: `$B` außen und Parameter `$b` sind dieselbe Variable.

**git commit im PowerShell-Werkzeug (Sitzung 641b52a3, nichts committet):** Nie `git commit -F - @'…'@`: Der Here-String wird Pfadangabe („pathspec … did not match“), stdin bleibt leer. Nachricht per Write in den Scratchpad, dann `git commit -F <datei>`.
