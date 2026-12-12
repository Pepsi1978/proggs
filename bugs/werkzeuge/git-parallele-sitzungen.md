# Git im gemeinsamen Repo: parallele Sitzungen, Vormerken, Worktree-Bau

Stand: 12.12.2026 (git 2.4x, Windows/macOS/Hostinger-Server; gilt für alle Rechner und CLIs)

Im Repo `~/proggs` laufen oft mehrere Sitzungen gleichzeitig. Die Fallen hier kosten jeweils einen
Zusatz-Commit oder einen Fehlbau. Herkunft: Windows-Gedächtnis (`commit-nur-mit-pfaden`,
`parallele-sitzung-nimmt-dateien-mit`), hier für Mac und Server abgelegt, die dieses Gedächtnis nicht laden.

## ⚡ Kurzcheck

| # | Situation | Sofort-Regel |
|---|-----------|--------------|
| 1 | Datei hat fremde Änderungen (oft `MEMORY.md`) | Nur den eigenen Stand vormerken (`git hash-object -w` + `git update-index --cacheinfo`), `git diff --cached --name-only` prüfen, dann `git commit` **ohne** Pfade. `git commit -- <pfad>` nimmt die ganze Arbeitskopie mit. |
| 2 | Vormerken | Nie einen Ordner (`git add <ordner>`), nur einzelne Dateien: Er nimmt halbfertige Dateien paralleler Sitzungen mit (M17). |
| 3 | `git add` nach `git rm` | Gelöschte Pfade nicht erneut nennen: `git add` bricht sonst komplett ab („pathspec … did not match“), und ein mit `;` verketteter Commit enthält nur die Löschung. `add && commit` verketten (M28). |
| 4 | Pfad liegt in einem `.gitignore`-Ordner, ist aber versioniert | `git add -u -- <pfade>`: ein normales `git add` bricht komplett ab („paths are ignored by one of your .gitignore files“) (M39). |
| 5 | Vor dem Bau: `git status --short <App>` zeigt fremde Änderungen (`??` neues Paket, `M build.gradle.kts`) | Gleich im Worktree bauen: `git worktree add --detach <scratchpad>/wt HEAD`, `git diff -- <eigene Pfade> \| git -C <wt> apply`, dort `eintrag.py`, dann bauen; danach `git worktree remove --force` (M9). |
| 6 | Worktree-Bau neben paralleler Sitzung | Direkt vor dem letzten Bau `git fetch && git rebase origin/main`, dann `eintrag.py`, bauen, committen, sofort pushen; nie nach dem Bau bumpen. Scheitert der Push: Rebase, im Versionslog den fremden Stand nehmen, `eintrag.py` neu, neu bauen. Nach jedem Konflikt vor dem Commit `grep -rln '^<<<<<<<' <App>/app/src` (M21). |
| 7 | Ersetzungsskript für Index-Fassung und Arbeitskopie | Erst beide Fassungen fertig berechnen und prüfen, dann schreiben: `open(p,'w').write(f(x))` leert die Datei schon vor `f`. Zeilenenden der Quelle übernehmen. |
| 8 | Versionslog-Eintrag von Hand geschrieben, parallele Sitzung bumpt zeitgleich | `git pull --rebase` fügt beide unten angehängten Einträge konfliktfrei zusammen: zweimal derselbe versionCode, der Bau bricht mit „muss größer sein als der vorletzte“ ab (Jarvis 09.12.2026, zweimal). Eintrag nur mit `eintrag.py` (gleicht vorher ab) und vor dem Push `tail -3 <App>/app/src/main/assets/versionslog.json` prüfen. |
| 9 | `git stash`, `checkout` oder `rebase` im Worktree, danach eigene Datei per Write ersetzen | Git schreibt die Dateien neu: Write scheitert mit „modified since read“, und der ganze Inhalt muss erneut gesendet werden. Vorher `Read` (limit 3 genügt) oder gleich `Edit` (M61). |
| 10 | `pull --rebase --autostash` bricht mit „Entry '<fremde Datei>' not uptodate … Cannot autostash“ ab (parallele Sitzung schreibt gerade) | Nicht wiederholen, nichts an der fremden Datei ändern: `git worktree add -q --detach <scratchpad>/wt origin/main`, `git -C <wt> cherry-pick <eigener Commit>`, `git -C <wt> push origin HEAD:main`, `git worktree remove --force <wt>`. Den lokalen `main` zieht die nächste Sitzung per Rebase nach (UpdateZentrale 10.12.2026). |
| 11 | Gemeinsame Datei (etwa `AppViewModel.kt`) war beim Prüfen sauber, die parallele Sitzung ändert sie bis zum `git add` | Nie die Arbeitskopie vormerken: den im Worktree geprüften Diff per `git -C <wt> diff -- <datei> > p.patch; git apply --cached p.patch` vormerken, dann `git diff --cached \| diff - <(git -C <wt> diff)` muss leer sein (11.12.2026: Commit nahm fremde A2UI-Hunks mit und baute allein nicht). |
| 12 | Neue Arbeit baut auf einer Vorlage auf (Muster-Provider, gemeinsames Skript), deren Dateien `??`/`M` zeigen | Eine parallele Sitzung baut sie gerade: nie ändern, eigenständig bauen, erst nach ihrem Commit committen (12.12.2026: `ki_modelle.py` überschrieben, ~4 min Umbau) (M69). |
| 13 | Version (csproj, Info.plist, package.json) gebumpt, parallele Sitzung bumpt zeitgleich auf dieselbe Nummer | `pull --rebase` meldet keinen Konflikt, der eigene Commit landet ohne Versionssprung. Nach dem Rebase `git show --stat HEAD` prüfen, sonst neu bumpen (12.12.2026: 1.3.119 doppelt) (M69). |
| 14 | `git pull --rebase` meldet „fatal: Cannot rebase onto multiple branches“ | Ein paralleler `git fetch` schreibt gerade `FETCH_HEAD`; ein Pull ohne Ziel liest ihn. Immer `git pull --rebase --autostash origin main`, dann pushen (12.12.2026 zweimal, mit `origin main` sofort durch) (M71). |
| 15 | Eigenes `git stash` → `pull --rebase` → `stash pop` im gemeinsamen Checkout | Nie selbst stashen: Während des Rebase ist HEAD losgelöst, parallele Werkzeuge (UpdateZentrale) scheitern mit „HEAD does not point to a branch“, und ein kollidiertes `pop` hinterlässt Konfliktmarker in fremden Dateien. Abgleich nur mit einem einzigen `git pull --rebase --autostash` (kurz, eine Sperre); Werkzeuge warten seit UZ 1.3.140 auf so einen Vorgang; vor jedem automatischen merge/stash prüfen: kein `rebase-merge`/`MERGE_HEAD`, HEAD auf Branch, keine `--diff-filter=U`-Dateien (bug-cases/2026-12-12-updatezentrale-vorspulen-gegen-fremden-rebase.md). |

Wirkungsprüfung: Maßnahmen M9, M17, M21, M28, M39, M60, M61, M69 in `skills/session-flaschenhals/massnahmen.json`.
