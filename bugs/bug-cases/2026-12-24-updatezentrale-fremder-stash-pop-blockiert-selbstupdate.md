# UpdateZentrale: Kollidiertes fremdes `stash pop` blockierte das Selbst-Update vier Tage lang (20.–24.12.2026)

> Behoben in UpdateZentrale 1.3.174/1.3.176 (Windows) und UpdaterZentrale-macOS 1.0.112/1.0.114 (ungebaut, der Mac baut nach).

## Symptom

Selbst-Update der UpdateZentrale (Art `reposkript`, Exit-Code 1):
„Das Repo ließ sich nicht vorspulen (im Arbeitsbaum stehen ungelöste Konflikte einer anderen Sitzung – erst auflösen,
nichts angefasst). Das Update-Skript wurde nicht gestartet.“ Genannt waren `OpenLauncher/models.json`,
`UpdateZentrale/ViewModels/HauptViewModel.cs` und eine Gedächtnisnotiz. Das Repo stand 255 Commits hinter origin/main.
Die Karte bot das Update trotzdem an, und jeder Klick scheiterte gleich.

## Ursache

- **Verursacher:** der alte Pre-Push-Hook (`.git/hooks/pre-push`, Stand vor `3e7854098`). Am 20.12.2026 um 07:16:47 lief dort
  `git stash`, danach `git rebase origin/main` und `git stash pop --quiet 2>/dev/null`. Der Exit-Code des Pops wurde
  verschluckt. Belegt im Reflog: `reset: moving to HEAD` (07:16:47), `rebase (start)` (07:16:48), Push (07:16:53).
  Zurück blieben Konfliktmarker (`Updated upstream` / `Stashed changes`), der Stash `WIP on main` und 13 fremde, gestagte Dateien.
- Die UpdateZentrale verweigerte das Vorspulen zu Recht, weil ungelöste Konflikte offene Arbeit von jemandem sind
  (Schutz seit 12.12.2026). Weil ihr Selbst-Update aber ausschließlich über das Vorspulen des geteilten Arbeitsbaums
  lief, war die ganze Update-Kette blockiert, bis ein Mensch oder eine Sitzung aufräumte.
- Derselbe Fehler kam beim Aufräumen sofort wieder: `git pull --rebase --autostash` (Regel 16) einer parallelen
  Sitzung hinterließ um 16:50:40 neue UU-Konflikte in `massnahmen.json` und `git-parallele-sitzungen.md`.

## Behebung

- **Verursacher abgestellt:** Den Hook hat eine parallele Sitzung behoben (`3e7854098`, `66cc8ea7d`, `35704835b`). Er poppt nur
  den eigenen Stash, rebased nie über Konflikte und nimmt bei einem kollidierenden Pop den Rebase zurück.
- **Fehlerart abgefangen (UpdateZentrale):** Neues Katalogfeld `quellArgument` (Windows `-Quelle`, macOS `--quelle`). Blockiert
  fremde Arbeit das Vorspulen (Konflikte, überlappende Änderungen, abweichender Verlauf), startet die Zentrale das
  Update-Skript trotzdem und übergibt den vollen Hash von `origin/main`. Das Skript baut diesen Commit per `git archive`
  direkt aus Git, der Arbeitsbaum bleibt unberührt. Ohne `quellArgument` bleibt alles wie bisher: Fehler, Skript nicht gestartet.
- **Keine Endlosschleife:** Das Skript legt den gebauten Commit als `quelle-commit.txt` ab. Windows legt die Datei neben
  die exe (der Selbstupdate-Helfer kopiert sie mit). Auf dem Mac kopiert der Helfer sie erst nach dem Einspielen nach
  `~/Library/Application Support/UpdaterZentrale/`. `HinterstandAsync` / `hinterstand` zählen neue Commits ab diesem
  Commit statt ab HEAD, denn HEAD bleibt nach einem solchen Bau zurück. Ab HEAD gezählt hätte die Karte dasselbe Update
  endlos angeboten. Ist der gemerkte Commit unbekannt, wird wieder ab HEAD gezählt.
- Ein ausdrücklich verlangter Commit wird nie still durch die Arbeitskopie ersetzt: Scheitert dessen Abzug, wird nicht gebaut.
- Review-Nachbesserung (1.3.176 / 1.0.114):
  - Der gemerkte Commit zählt nur, wenn er strikt vor HEAD liegt und Vorfahr von `origin/main` ist (`merge-base --is-ancestor`). Ein später von Hand gebautes HEAD oder ein umgeschriebener Push macht ihn sonst ungültig, dann wird ab HEAD gezählt.
  - Der Ausweichbau läuft nur, wenn HEAD Vorfahr von `origin/main` ist. Ungepushte lokale Commits fielen sonst still aus dem Bau.
  - Liegt der gebaute Stand vor dem blockierten HEAD, baut auch ein erneuter Lauf `origin/main` und nie das ältere HEAD.
  - Der Windows-Helfer schreibt `quelle-commit.txt` erst nach erfolgreichem robocopy neben die exe. Nach einem Bau ohne Abzug löscht er die Datei, ebenso der Mac-Helfer.
  - `update-zentrale.ps1` liest die offenen Änderungen vor der Commit-Auflösung, damit der catch-Zweig nie eine fremde Arbeitskopie baut.

## Vorbeugung / Regel

- Ein Update eigener Werkzeuge darf nie davon abhängen, dass der geteilte Arbeitsbaum sauber ist. Wer aus Git bauen
  kann (`git archive <commit>`), baut den Ziel-Commit direkt und lässt fremde Arbeit liegen.
- Nie `stash pop` ohne Prüfung des Exit-Codes in Hooks oder Skripten. Kollidiert der Pop, wird zurückgenommen und
  gemeldet, nie still liegen gelassen.
- Aufräumen fremder Konflikte nur verlustfrei: Der Stash bleibt liegen (`git stash pop` löscht ihn bei Konflikt nicht).
  Vorher prüfen, ob die lokale Fassung schon in `HEAD..origin/main` steckt (Blob-Vergleich je Commit), nie `reset --hard`.
- Nachtrag 27.12.2026: Der Verursacher war auf Rechnern mit `core.hooksPath=.githooks` weiter aktiv, dort lag eine zweite, alte Hook-Kopie
  (siehe `2026-12-27-updatezentrale-drei-stille-fehler.md`). `update-launcher.ps1` und `rebuild-overlay.ps1` bauen seitdem ebenfalls aus Git.
