# UpdateZentrale: Selbst-Update scheitert am Bau, weil es halbfertige Änderungen einer anderen Sitzung mitkompiliert (08.12.2026)

> Behoben in UpdateZentrale 1.3.103 (`update-zentrale.ps1`) und Updater-Zentrale macOS 1.0.67 (`update-zentrale.sh`).

## Symptom

Sammellauf 08.12.2026, 03:12, Karte „UpdateZentrale“ (Art `reposkript`): `Das Skript endete mit Code 1.` Im Protokoll fünf Compilerfehler, z. B.
`Services/FremdeSperre.cs(113,89): error CS0117: "WingetAktualisierer" enthält keine Definition für "InstallerSperrMarker".`
`Providers/WingetAktualisierer.cs(621,35): error CS0103: Der Name "InstallerSperreAusLog" ist im aktuellen Kontext nicht vorhanden.`
Stand blieb 1.3.99.0, obwohl HEAD 1.3.102 war und fehlerfrei baut.

## Ursache

- `update-zentrale.ps1` rief `dotnet build UpdateZentrale.csproj` direkt im Repo-Ordner auf, also auf der **Arbeitskopie**.
- In der Arbeitskopie lagen seit 06.12.2026, 00:31 nicht committete Änderungen einer parallelen (abgebrochenen) Sitzung an vier Dateien (`ProgrammEintrag.cs`, `WingetAktualisierer.cs`, `FremdeSperre.cs`, `UpdateKette.cs`). Sie nutzen `InstallerSperrMarker`/`InstallerSperreAusLog`, die nirgends definiert sind: Arbeit auf halbem Weg.
- Der Repo-Abgleich der App meldete korrekt „Repo ist auf dem Stand von origin“, prüft aber nicht, ob die Arbeitskopie sauber ist. HEAD selbst baute fehlerfrei.

## Behebung (ganze Fehlerart: Selbst-Update baut fremden, unfertigen Arbeitsstand)

Beide Selbst-Update-Skripte bauen jetzt aus dem **committeten Stand HEAD**:
1. `git archive --format=tar -o <datei> HEAD -- <projektordner>` in einen Zwischenordner (Windows `obj\selbstupdate-quelle`, macOS `mktemp -d`), dann `tar -xf`. In eine Datei, kein Pipe unter pwsh (Binärdaten), kein `git worktree` (würde ganz `proggs` auschecken).
2. Nicht committete Änderungen im Projektordner werden im Protokoll aufgelistet („werden für den Bau ignoriert“).
3. Gebaut wird das csproj bzw. `build.sh` im Abzug; Ausgabe wie bisher nach `obj\selbstupdate` bzw. in die Zwischenkopie. Helfer, Zielordner und `programs.json` (zur Laufzeit aus dem Repo gelesen) bleiben im echten Projektordner.
4. Scheitert der Abzug (kein git, kein Repo), wird wie früher die Arbeitskopie gebaut, mit Hinweis.

Geprüft 08.12.2026, 03:15: Abzug von 0d265a705 baut fehlerfrei (0 Warnungen, 0 Fehler), obwohl die fremden Änderungen noch in der Arbeitskopie liegen; der Zwischenordner wird danach entfernt. macOS nur `bash -n` (hier kein Mac).

## Offen / gleiche Gefahr

`OpenLauncher/update-launcher.ps1`, `rebuild-overlay.ps1` (TVO/CVO) und die macOS-Gegenstücke bauen ebenfalls die Arbeitskopie und können an fremden, halbfertigen Änderungen genauso scheitern. Sie gehören ihren Projekten (UpdaterZentrale-macOS/CLAUDE.md: „Die Skripte anderer Projekte nie anfassen“); bei Bedarf dort dasselbe Muster einbauen.

## Merksatz

Ein automatischer Bau in einem Repo, in dem parallel Sitzungen arbeiten, baut nie die Arbeitskopie, sondern HEAD per `git archive`. Was nicht committet ist, ist nicht fertig.
