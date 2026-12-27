# update-zentrale.ps1 -- Selbst-Update der UpdateZentrale (Windows).
#
# Gegenstueck zu UpdaterZentrale-macOS/update-zentrale.sh. Ablauf:
#   1. Ja/Nein-Fenster (240 s, ohne Klick gilt "Nein") -- ohne Ja passiert nichts,
#   2. in einen Zwischenordner bauen: die laufende UpdateZentrale.exe ist gesperrt, ein Build in
#      bin\Release wuerde am Kopieren scheitern,
#   3. den abgekoppelten Helfer werkzeuge\selbstupdate-helfer.ps1 starten: er wartet, bis keine
#      UpdateZentrale mehr laeuft, kopiert den Zwischenstand nach bin\Release und startet die neue
#      Fassung. Abgekoppelt, weil die App nicht auf ein Skript warten kann, das sie selbst beendet.
#
# -AppPid: die App uebergibt ihre Prozessnummer, wenn sie das Update selbst startet. Sie beendet sich
# dann nach ihrem Protokoll selbst, der Helfer wartet nur darauf. Ohne -AppPid (Start von aussen)
# schliesst der Helfer die App nach einer Sekunde.
#
# Statuszeile fuer die App: UPDATEZENTRALE_UPDATE_STATUS=started|cancelled|no-answer
# -Quelle: der zu bauende Commit (Vorgabe HEAD). Die App gibt origin/main mit, wenn fremde Arbeit im
# geteilten Checkout das Vorspulen blockiert (ungeloeste Konflikte, ueberlappende Aenderungen): gebaut wird
# dann direkt aus Git, der Arbeitsbaum bleibt unberuehrt. Der gebaute Commit steht danach in
# quelle-commit.txt neben der exe. Almanach: bugs/bug-cases/2026-12-24-updatezentrale-fremder-stash-pop-blockiert-selbstupdate.md.
#
# Aufruf:  pwsh -File "$env:USERPROFILE\proggs\UpdateZentrale\update-zentrale.ps1" [-AppPid <pid>] [-Quelle <commit>]
param([int]$AppPid = 0, [string]$Quelle = 'HEAD')

$ErrorActionPreference = 'Stop'

# Nur der Haupt-Checkout darf die sichtbare App stellen: sie leitet ihren Repo-Pfad aus dem Ort der exe ab. Aus einem
# Neben-Arbeitsbaum (git worktree) oder einem Klon im Temp-Ordner gestartet, lief sie dort weiter; nach dem Aufraeumen
# fand sie weder OpenLauncher noch das Jarvis-Skript, und jede Uebergabe an die CLI scheiterte (24.12.2026). Darum
# baut dann der Haupt-Checkout denselben Commit.
$orte = @(git -C $PSScriptRoot rev-parse --path-format=absolute --show-toplevel --git-common-dir 2>$null)
if ($LASTEXITCODE -eq 0 -and $orte.Count -eq 2) {
    $hier  = [IO.Path]::GetFullPath($orte[0])
    $haupt = [IO.Path]::GetFullPath((Split-Path $orte[1]))
    if ($haupt -eq $hier -and $hier.StartsWith([IO.Path]::GetFullPath([IO.Path]::GetTempPath()), [StringComparison]::OrdinalIgnoreCase)) {
        $haupt = Join-Path $env:USERPROFILE 'proggs'
    }
    $hauptSkript = Join-Path $haupt 'UpdateZentrale\update-zentrale.ps1'
    if ($haupt -ne $hier -and (Test-Path $hauptSkript)) {
        $sha = git -C $PSScriptRoot rev-parse --verify --quiet "$Quelle^{commit}"
        if (-not $sha) { Write-Error "Quelle '$Quelle' ist kein Commit."; exit 1 }
        # Beides vor dem Ja/Nein-Fenster: Ein Klon hat eigene Objekte, und ein veraltetes Skript ohne -Quelle
        # wuerde den Parameter still ignorieren und seinen alten HEAD bauen.
        git -C $haupt cat-file -e "$sha^{commit}" 2>$null
        if ($LASTEXITCODE -ne 0) {
            git -C $haupt fetch --quiet $hier $sha
            git -C $haupt cat-file -e "$sha^{commit}" 2>$null
            if ($LASTEXITCODE -ne 0) { Write-Error "Commit $sha fehlt im Haupt-Checkout $haupt -- erst pushen und dort holen."; exit 1 }
        }
        if (-not (Get-Command $hauptSkript).Parameters.ContainsKey('Quelle')) {
            Write-Error "Der Haupt-Checkout $haupt ist veraltet (Skript kennt -Quelle nicht) -- erst dort vorspulen."; exit 1
        }
        Write-Output "Neben-Arbeitsbaum $hier -- gebaut wird $($sha.Substring(0, 9)) im Haupt-Checkout $haupt."
        & $hauptSkript -AppPid $AppPid -Quelle $sha
        exit $LASTEXITCODE
    }
}

$projektDir = $PSScriptRoot
$zielDir    = Join-Path $projektDir 'bin\Release\net8.0-windows10.0.19041.0\win-x64'
# Je Lauf ein eigener Ordner: ein zweites Selbst-Update raeumte sonst weg, was der Helfer des ersten gerade kopiert.
$zwischen   = Join-Path $projektDir "obj\selbstupdate-$PID"
$exe        = Join-Path $zielDir 'UpdateZentrale.exe'
$helferSkript = Join-Path $projektDir 'werkzeuge\selbstupdate-helfer.ps1'
$helferLog  = Join-Path $env:LOCALAPPDATA 'UpdateZentrale\logs\selbstupdate.log'

$antwort = (New-Object -ComObject WScript.Shell).Popup(
    "Die UpdateZentrale wird jetzt neu gebaut, geschlossen und in der neuen Fassung gestartet. Ein dort gerade laufendes Update wird dabei abgebrochen, also erst bestätigen, wenn dort nichts mehr läuft.`n`nJetzt aktualisieren?",
    240, 'UpdateZentrale aktualisieren', 4 + 32 + 256 + 4096)   # 256 = Nein vorausgewaehlt (Enter gibt nichts frei)
if ($antwort -eq -1) { Write-Output 'UPDATEZENTRALE_UPDATE_STATUS=no-answer'; exit 0 }
if ($antwort -ne 6)  { Write-Output 'UPDATEZENTRALE_UPDATE_STATUS=cancelled'; exit 0 }

# Reste abgebrochener Laeufe (aelter als eine Stunde, da arbeitet kein Helfer mehr damit).
Get-ChildItem (Join-Path $projektDir 'obj') -Directory -Filter 'selbstupdate*' -ErrorAction SilentlyContinue |
    Where-Object { $_.LastWriteTime -lt (Get-Date).AddHours(-1) } | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
if (Test-Path $zwischen) { Remove-Item $zwischen -Recurse -Force }

# Die laufende Fassung kann vor HEAD liegen: Blockierte fremde Arbeit das Vorspulen, wurde origin/main direkt gebaut. Ein
# Aufruf ohne -Quelle (eine Sitzung, die App ohne Netz) baute dann das aeltere HEAD und installierte einen Rueckschritt.
$gemerkt = Join-Path $zielDir 'quelle-commit.txt'
if ($Quelle -eq 'HEAD' -and (Test-Path $gemerkt)) {
    $gebaut = (Get-Content $gemerkt -Raw).Trim()
    $kopf = git -C $projektDir rev-parse HEAD 2>$null
    if ($gebaut -match '^[0-9a-f]{40}$' -and $gebaut -ne $kopf) {
        git -C $projektDir merge-base --is-ancestor HEAD $gebaut 2>$null
        if ($LASTEXITCODE -eq 0) {
            Write-Output "Die laufende Fassung ($($gebaut.Substring(0, 9))) liegt vor HEAD -- gebaut wird sie statt des aelteren HEAD."
            $Quelle = $gebaut
        }
    }
}

# Aus dem committeten Stand (HEAD) bauen, nie aus der Arbeitskopie: parallele Sitzungen lassen dort
# halbfertige, nicht committete Aenderungen liegen, die nicht kompilieren (08.12.2026: CS0117/CS0103
# auf InstallerSperrMarker). git archive in eine Datei, kein Pipe (pwsh-Pipes verfaelschen Binaerdaten),
# kein worktree (wuerde ganz proggs auschecken). Almanach: bugs/bug-cases/2026-12-08-updatezentrale-selbstupdate-baut-fremde-arbeitskopie.md.
# Das tar von Windows (bsdtar) fest: aus Git Bash gestartet fuehrt der PATH sonst zu GNU tar, das
# "C:\..." als entfernten Rechner "C:" liest (Exit 128).
$snapshot = Join-Path $projektDir "obj\selbstupdate-quelle-$PID"
$csproj   = Join-Path $projektDir 'UpdateZentrale.csproj'
$offen    = @()
$abzugOk  = $false
$quellSha = ''
try {
    $repoDir = git -C $projektDir rev-parse --show-toplevel 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $repoDir) { throw 'kein Git-Repo gefunden' }
    $relativ = (git -C $projektDir rev-parse --show-prefix).TrimEnd('/')
    # Erst die offenen Aenderungen, dann den Commit: scheitert die Aufloesung, darf der catch-Zweig nie eine
    # Arbeitskopie mit fremden Aenderungen fuer sauber halten.
    $offen = @(git -C $repoDir status --porcelain -- $relativ)
    if ($LASTEXITCODE -ne 0) { $offen = @('?? git status fehlgeschlagen') }
    $quellSha = git -C $repoDir rev-parse --verify --quiet "$Quelle^{commit}" 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $quellSha) { $quellSha = ''; throw "Quelle '$Quelle' ist kein Commit" }
    if ($offen.Count -gt 0) {
        Write-Output "Nicht committete Aenderungen in $relativ werden fuer den Bau ignoriert (gebaut wird $Quelle):"
        $offen | ForEach-Object { Write-Output "  $_" }
    }
    if (Test-Path $snapshot) { Remove-Item $snapshot -Recurse -Force }
    New-Item -ItemType Directory -Path $snapshot -Force | Out-Null
    $archiv = Join-Path $snapshot 'quelle.tar'
    git -C $repoDir archive --format=tar -o $archiv $quellSha -- $relativ
    if ($LASTEXITCODE -ne 0) { throw "git archive Exit $LASTEXITCODE" }
    $tar = Join-Path $env:SystemRoot 'System32\tar.exe'
    if (-not (Test-Path $tar)) { throw 'System32\tar.exe fehlt' }
    & $tar -xf $archiv -C $snapshot
    if ($LASTEXITCODE -ne 0) { throw "tar Exit $LASTEXITCODE" }
    $snapCsproj = Join-Path $snapshot (Join-Path $relativ 'UpdateZentrale.csproj')
    if (-not (Test-Path $snapCsproj)) { throw 'csproj fehlt im Abzug' }
    $csproj = $snapCsproj
    $abzugOk = $true
    Write-Output "Baue den committeten Stand $($quellSha.Substring(0, 9)) ($Quelle)."
} catch {
    # Ohne offene Aenderungen ist die Arbeitskopie gleich HEAD: dann darf sie gebaut werden. Mit
    # offenen Aenderungen waere das genau der Fehler, den der Abzug verhindern soll.
    # Ein ausdruecklich verlangter Commit darf nie still durch die Arbeitskopie ersetzt werden.
    if ($offen.Count -gt 0 -or $Quelle -ne 'HEAD') {
        Write-Error "Abzug von $Quelle fehlgeschlagen ($_), und die Arbeitskopie ist nicht dieser Stand -- kein Bau."
        exit 1
    }
    Write-Output "Abzug von HEAD fehlgeschlagen ($_) -- die Arbeitskopie ist sauber und wird gebaut."
}
dotnet build $csproj -c Release -o $zwischen
$buildExit = $LASTEXITCODE
if (Test-Path $snapshot) { Remove-Item $snapshot -Recurse -Force -ErrorAction SilentlyContinue }
if ($buildExit -ne 0) { Write-Error "Build fehlgeschlagen (Exit $buildExit)."; exit 1 }

New-Item -ItemType Directory -Path (Split-Path $helferLog) -Force | Out-Null
# Als Datei mit -File statt als langer -Command-Text: ein erhoehter Start (RunAs) reicht so nur kurze,
# sicher zitierte Argumente durch.
$argumente = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$helferSkript`"",
               '-Zwischen', "`"$zwischen`"", '-Ziel', "`"$zielDir`"", '-Exe', "`"$exe`"", '-Log', "`"$helferLog`"",
               '-AppPid', "$AppPid")
# Der Helfer legt den gebauten Commit erst nach erfolgreichem Kopieren neben die exe (quelle-commit.txt): die App
# zaehlt neue Commits ab dem gebauten Stand, nicht ab HEAD. Ohne Abzug loescht er die Datei, sie waere veraltet.
if ($abzugOk) { $argumente += @('-QuellCommit', $quellSha) }
$shell = (Get-Process -Id $PID).Path
$helferArgs = @{ FilePath = $shell; WindowStyle = 'Hidden'; ArgumentList = $argumente }

# Laeuft die UpdateZentrale als Administrator, kann ein Helfer ohne Adminrechte ihr Fenster weder
# schliessen (UIPI) noch den Prozess beenden -- die gesperrte exe bliebe stehen und das Update
# verpuffte still. Der Pfad eines erhoehten Prozesses ist von hier aus nicht lesbar: daran erkannt.
$istAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole(
    [Security.Principal.WindowsBuiltInRole]::Administrator)
$laeuftErhoeht = @(Get-Process UpdateZentrale -ErrorAction SilentlyContinue | Where-Object { -not $_.Path }).Count -gt 0
if ($laeuftErhoeht -and -not $istAdmin) { $helferArgs.Verb = 'RunAs' }

Start-Process @helferArgs

Write-Output ('Die UpdateZentrale schliesst sich gleich und startet in der neuen Fassung neu (Protokoll: ' + $helferLog + ').')
Write-Output 'UPDATEZENTRALE_UPDATE_STATUS=started'
