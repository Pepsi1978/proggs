# UpdateZentrale: Vorspulen kollidiert mit fremdem stash → pull --rebase → pop („HEAD does not point to a branch“, 12.12.2026)

> Behoben in UpdateZentrale (Windows) 1.3.140 (`Services/RepoAbgleich.cs`, Tests in `Tests/RepoVorspulenTests.cs`) und
> Updater-Zentrale macOS 1.0.84 (`Services/RepoAbgleich.swift`, ungebaut, kein Mac verfügbar); Review-Befunde in 1.3.141 / 1.0.85.

## Symptom

Selbst-Update der UpdateZentrale, 12.12.2026 21:44: „Das Repo ließ sich nicht vorspulen (lokale Änderungen oder abweichender
Verlauf). Das Update-Skript wurde nicht gestartet.“ Im Diagnose-Log alle drei git-Aufrufe (`merge --ff-only`,
`merge-base --is-ancestor`, `merge --ff-only --autostash`) mit Exit 128 `fatal: HEAD does not point to a branch`.
Danach stand `~/proggs` mit `UU UpdateZentrale/Services/UpdateKette.cs`, acht vorgemerkten fremden Dateien und einem
Stash-Eintrag „WIP on main“ da.

## Ursache (zwei Schichten)

1. **Dauerblocker seit 06./08.12.:** Halbfertige, nie committete Änderungen einer abgebrochenen Sitzung in vier
   UpdateZentrale-Dateien (`ProgrammEintrag.cs`, `WingetAktualisierer.cs`, `FremdeSperre.cs`, `UpdateKette.cs`) kollidierten
   mit 29 neuen Commits. `merge --ff-only` verweigerte jedes Mal; die laufende 1.3.110 kam so nie an die eigenen Reparaturen
   (1.3.125 ff.) heran. Upstream hatte dasselbe Thema längst anders gelöst (1.3.128/1.3.129).
2. **Auslöser des Fehlertexts:** Ein anderer Prozess führte genau während des Updates `git stash` (21:44:48) →
   `pull --rebase` (21:44:56) → `stash pop` aus. Die Zentrale wartete ~9 s auf dessen `index.lock`, lief dann in den
   losgelösten HEAD des Rebase. Das `stash pop` danach kollidierte in `UpdateKette.cs` (Konfliktmarker, Stash blieb liegen).
   Den Akteur ließ sich nicht festnageln (OpenLauncher-Sitzungsstart spult nur `--ff-only`, `RepoSync.CommitAndPushFileAsync`
   nutzt `--autostash` mit Stash-Text „autostash“, nicht „WIP on main“) – vermutlich eine CLI-Sitzung nach Regel 16.
3. **Falscher Grund:** `VorspulGrund` kannte weder den losgelösten HEAD noch offene Konflikte und meldete pauschal
   „lokale Änderungen oder abweichender Verlauf“.

## Behebung (ganze Fehlerart: Vorspulen läuft in einen halb fertigen fremden Git-Vorgang)

- `LaufenderGitVorgang(gitDir)`: liest ohne git-Aufruf `rebase-merge`/`rebase-apply`, `MERGE_HEAD`, `CHERRY_PICK_HEAD`,
  `REVERT_HEAD` und ob `HEAD` mit `ref:` beginnt.
- Vor dem Vorspulen wird gewartet, bis kein solcher Vorgang mehr läuft (Update 3 min, unbeaufsichtigte Prüfung 20 s), danach
  noch einmal auf `index.lock`. Endet er nicht: Verweigerung „Ein anderer Git-Vorgang läuft noch im Repo …“, nichts
  vorgespult, nichts gestasht.
- Ungelöste Konflikte (`git diff --name-only --diff-filter=U`) sind offene Arbeit einer anderen Sitzung: Verweigerung vor
  jedem `merge` und vor jedem Autostash.
- Meldet `merge` trotzdem „does not point to a branch“ (Wettlauf nach der Prüfung): abwarten, einmal neu; nie in Reparatur
  oder Autostash weiterfallen.
- `VorspulGrund` nennt beide Ursachen im Klartext.
- Tests mit echtem git: fremder Rebase endet während des Wartens → vorgespult; endet nicht → unangetastet; kollidiertes
  fremdes `stash pop` → nie überrollt, Stash bleibt.

## Review-Befunde (1.3.141 / macOS 1.0.85)

- `.git/HEAD` wird mit `FileShare.ReadWrite | FileShare.Delete` gelesen: Ein Handle ohne Delete-Freigabe lässt unter Windows
  genau das Umbenennen von `HEAD.lock` über `HEAD` scheitern, also den Schritt des fremden Rebase, auf den gewartet wird.
- Ein losgelöster HEAD ohne Vorgangsmarke (Tag-Checkout, bisect) gilt nur als laufend, solange sich HEAD ändert oder
  `index.lock` besteht; nach 8 s Ruhe sofortige Verweigerung „ein Branch muss ausgecheckt sein“ statt 3 min Warten.
- Vor dem zweiten `merge` immer auf `index.lock` warten (das letzte `stash pop` hält sie noch kurz).
- macOS: `try? Task.sleep` schluckte den Abbruch, die Warteschleife lief dann heiß; jetzt Abbruch = Verweigerung.
- Wartezeiten unter einer Minute in Sekunden; Test-Seam `gitLaeuft` durchgereicht.
- **Offen (bewusst):** Lücken *zwischen* einzelnen fremden Befehlen (`git stash` … `pull --rebase` … `stash pop`) sind von
  außen nicht sichtbar: HEAD hängt, kein Rebase-Ordner, Baum sauber. Dagegen hilft nur, solche Mehrbefehl-Abläufe
  nicht zu schreiben (Almanach `werkzeuge/git-parallele-sitzungen.md`, Punkt 15).

## Reparatur am 12.12.2026

Stash per `git update-ref refs/backup/uz-wip-stash-20261212 stash@{0}` gesichert, die vier überholten UZ-Dateien auf HEAD
zurückgesetzt (Konflikt damit aufgelöst), Rest aus dem Index genommen (bleibt als Arbeitsbaum-Änderung), dann
`merge --ff-only`. Die halbfertige Arbeit liegt weiter in `stash@{0}` und im Backup-Ref.

## Merksatz

In einem Checkout, den mehrere Sitzungen teilen, vor jedem automatischen `merge`/`stash` nachsehen, ob ein anderer Vorgang
halb fertig ist (losgelöster HEAD, Rebase-Ordner, Konfliktdateien), und dann warten statt hineinzulaufen. Ein Exit 128
ist kein Beleg für „lokale Änderungen“.
