[CmdletBinding()]
param(
    # Ueberspringt die Rueckfrage. NUR auf ausdrueckliche Ansage des Benutzers verwenden.
    [switch]$Force,
    # Baut auch dann neu, wenn der vorhandene Build bereits aktuell ist.
    [switch]$Rebuild,
    # Nach dieser Zeit ohne Klick gilt die Rueckfrage als "Nein" -- nie als "Ja".
    [int]$DialogTimeoutSeconds = 240
)

$ErrorActionPreference = 'Stop'

$projectRoot = $PSScriptRoot
$projectFile = Join-Path $projectRoot 'OpenLauncher.csproj'
$releaseDirectory = Join-Path $projectRoot 'bin\Release\net8.0-windows10.0.19041.0\win-x64'
$launcherExe = Join-Path $releaseDirectory 'OpenLauncher.exe'

if (-not (Test-Path -LiteralPath $projectFile)) {
    throw "Projektdatei nicht gefunden: $projectFile"
}
. (Join-Path $PSScriptRoot '..\Werkzeuge\bau-aus-git\Bau-AusGit.ps1')

<#
.SYNOPSIS
    Beendet das Skript mit einer Statuszeile. Ohne sie las der Aufrufer nur "endete mit Code 1".
#>
function Stop-Update([string]$Status, [string]$Grund) {
    Remove-Item -LiteralPath $abzug, $neu -Recurse -Force -ErrorAction SilentlyContinue
    Write-Output "LAUNCHER_UPDATE_STATUS=$Status ($Grund)"
    exit 1
}

# Gebaut wird der Commit HEAD, nie die Arbeitskopie: dort liegen halbfertige Dateien paralleler Sitzungen. Je Lauf eigene
# Ordner; Reste abgebrochener Laeufe raeumt der naechste nach einer Stunde weg.
$abzug = Join-Path $projectRoot "obj\update-quelle-$PID"
$neu = Join-Path $projectRoot "obj\update-neu-$PID"
Get-ChildItem (Join-Path $projectRoot 'obj') -Directory -Filter 'update-*' -ErrorAction SilentlyContinue |
    Where-Object { $_.LastWriteTime -lt (Get-Date).AddHours(-1) } | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
# Neben der exe: der Commit, aus dem sie gebaut ist.
$commitDatei = Join-Path $releaseDirectory 'quelle-commit.txt'
$repo = git -C $projectRoot rev-parse --show-toplevel 2>$null
$ordner = "$(git -C $projectRoot rev-parse --show-prefix 2>$null)".TrimEnd('/')
if (-not $repo -or -not $ordner) { Stop-Update 'failed' "kein Git-Repo gefunden: $projectRoot -- nichts geaendert" }
# Der Launcher liest models.json und Profile zur Laufzeit aus dem Checkout. Mit Konfliktmarkern darin fiel er auf seine
# eingebaute Modell-Liste zurueck (22.12.2026).
$konflikte = @(git -C $repo diff --name-only --diff-filter=U -- $ordner)
if ($konflikte.Count -gt 0) { Stop-Update 'refused' "ungeloeste Git-Konflikte in $($konflikte -join ', ') -- nichts geaendert" }

# Die Rueckfrage kommt IMMER -- auch wenn ein Agent (Claude Code, Codex, OpenCode) das Skript
# aufruft. Frueher entfiel sie ohne Terminal und es galt still "Ja": das Update lief dann ohne
# Freigabe. Dass der Dialog damals "haengen" blieb, lag nicht am fehlenden Terminal, sondern daran,
# dass die WPF-MessageBox eines Hintergrundprozesses hinter anderen Fenstern landete. Deshalb jetzt:
# systemmodal + oberstes Fenster + Vordergrund, und ein Zeitlimit, nach dem "Nein" gilt.
Add-Type -Namespace OpenLauncherUpdate -Name NativeDialog -MemberDefinition @'
[DllImport("user32.dll", CharSet = CharSet.Unicode)]
public static extern int MessageBoxTimeoutW(IntPtr hWnd, string text, string caption, uint type, ushort language, uint milliseconds);
'@ -ErrorAction SilentlyContinue

<#
.SYNOPSIS
    Ja/Nein-Fenster, das garantiert sichtbar ganz oben erscheint. Rueckgabe: yes | no | timeout.
#>
function Show-UpdateDialog([bool]$LauncherLaeuft) {
    $text = if ($LauncherLaeuft) {
        "Der OpenLauncher läuft noch. Die neue Version wird zuerst gebaut; erst wenn sie fertig ist, wird er geschlossen und neu gestartet.`n`nNicht gespeicherte Eingaben gehen dabei verloren. Jetzt aktualisieren?"
    } else {
        "Die neue Version des OpenLauncher wird gebaut und danach gestartet.`n`nJetzt aktualisieren?"
    }
    $title = 'OpenLauncher aktualisieren'
    # MB_YESNO | MB_ICONWARNING | MB_DEFBUTTON2 | MB_SYSTEMMODAL | MB_SETFOREGROUND | MB_TOPMOST
    # Nein ist vorausgewaehlt (MB_DEFBUTTON2): das Fenster holt sich den Vordergrund, ein Enter aus
    # Diktat oder Tipparbeit darf das Update nicht freigeben (12.12.2026).
    $flags = 0x4 -bor 0x30 -bor 0x100 -bor 0x1000 -bor 0x10000 -bor 0x40000
    try {
        $result = [OpenLauncherUpdate.NativeDialog]::MessageBoxTimeoutW([IntPtr]::Zero, $text, $title, $flags, 0, [uint32]($DialogTimeoutSeconds * 1000))
        if ($result -eq 32000) { return 'timeout' }
    }
    catch {
        # Fallback, falls die native Funktion nicht verfuegbar ist: dieselben Flags, eigenes Zeitlimit.
        # Write-Host statt Write-Output: sonst landet die Zeile im Rueckgabewert der Funktion.
        Write-Host "LAUNCHER_UPDATE_INFO=nativer Dialog nicht verfuegbar ($($_.Exception.Message)) -- Ersatzdialog."
        $result = (New-Object -ComObject WScript.Shell).Popup($text, $DialogTimeoutSeconds, $title, $flags)
        if ($result -eq -1) { return 'timeout' }
    }
    if ($result -eq 6) { return 'yes' }
    return 'no'
}

<#
.SYNOPSIS
    Version aus der Projektdatei des Commits -- einzige Quelle der Wahrheit fuer den Versionsstand.
#>
function Get-ProjectVersion([string]$Commit) {
    $text = (git -C $repo show "${Commit}:$ordner/OpenLauncher.csproj") -join "`n"
    if ($text -match '<Version>\s*([^<\s]+)\s*</Version>') { return $Matches[1] }
    return $null
}

<#
.SYNOPSIS
    Prueft, ob der vorhandene Release-Build bereits aus dem Quellstand dieses Commits stammt.
.DESCRIPTION
    Zwei Bedingungen: die Exe traegt die Version des Commits, UND zwischen dem gebauten Commit und diesem hat sich keine
    Baudatei geaendert. Zeitstempel zaehlen nicht mehr: jede offene .cs einer anderen Sitzung machte einen aktuellen Build
    "veraltet". Laufzeitdateien wie models.json stehen bewusst nicht in der Liste. Dieselben Dateiarten zaehlt die
    UpdateZentrale (RepoSkriptAktualisierer.BauQuellen), dazu das Symbol.
#>
function Test-BuildIstAktuell([string]$Commit) {
    if (-not (Test-Path -LiteralPath $launcherExe) -or -not (Test-Path -LiteralPath $commitDatei)) { return $false }

    $projectVersion = Get-ProjectVersion $Commit
    # ProductVersion kann ein Suffix wie "+commit" tragen -- nur der Versionsteil zaehlt.
    $builtVersion = ("$([System.Diagnostics.FileVersionInfo]::GetVersionInfo($launcherExe).ProductVersion)" -split '\+')[0].Trim()
    if (-not $projectVersion -or $builtVersion -ne $projectVersion) { return $false }

    $gebaut = "$(Get-Content -LiteralPath $commitDatei -Raw)".Trim()
    if ($gebaut -notmatch '^[0-9a-f]{40}$') { return $false }
    $quellen = @('*.cs', '*.xaml', '*.csproj', '*.props', '*.targets', '*.resx', '*.manifest', '*.ico' | ForEach-Object { ":(glob)$ordner/**/$_" })
    git -C $repo diff --quiet $gebaut $Commit -- @quellen ":(exclude)$ordner/Profiles" ":(exclude)$ordner/tests" 2>$null
    return $LASTEXITCODE -eq 0   # 1 = geaendert, 128 = unbekannter Commit: beides baut neu
}

$commit = git -C $repo rev-parse --verify --quiet 'HEAD^{commit}'
if (-not $commit) { Stop-Update 'failed' 'HEAD laesst sich nicht aufloesen -- nichts geaendert' }
$buildAktuell = -not $Rebuild -and (Test-BuildIstAktuell $commit)
$runningLaunchers = @(Get-Process -Name 'OpenLauncher' -ErrorAction SilentlyContinue)

# Nichts zu tun: der Build entspricht dem Quellstand und laeuft bereits. Sofort zurueck, statt den
# Benutzer zu fragen und anschliessend denselben Stand noch einmal zu bauen.
if ($buildAktuell -and $runningLaunchers.Count -gt 0) {
    Write-Output "LAUNCHER_UPDATE_STATUS=already-current VERSION=$(Get-ProjectVersion $commit) PID=$($runningLaunchers[0].Id)"
    exit 0
}

# Ohne Freigabe per Klick passiert nichts: kein Schliessen, kein Build, kein Start.
if ($Force) {
    Write-Output 'LAUNCHER_UPDATE_INFO=-Force gesetzt: Update ohne Rueckfrage.'
}
else {
    switch (Show-UpdateDialog ($runningLaunchers.Count -gt 0)) {
        'yes' { Write-Output 'LAUNCHER_UPDATE_INFO=Update per Klick freigegeben.' }
        'timeout' {
            Write-Output "LAUNCHER_UPDATE_STATUS=no-answer (kein Klick innerhalb von $DialogTimeoutSeconds Sekunden -- nichts geaendert)"
            exit 0
        }
        default {
            Write-Output 'LAUNCHER_UPDATE_STATUS=cancelled'
            exit 0
        }
    }
}

if ($buildAktuell) {
    Write-Output "LAUNCHER_UPDATE_INFO=Build ist bereits aktuell ($(Get-ProjectVersion $commit)) -- es wird nur gestartet."
}
else {
    $sperre = Enter-Einspielsperre 'Local\OpenLauncher.Deployment'
    if (-not $sperre) { Stop-Update 'failed' 'ein anderes Launcher-Update laeuft noch -- nichts geaendert' }
    # Das Fenster kann Minuten offen gewesen sein: den Stand von jetzt bauen.
    $commit = git -C $repo rev-parse --verify 'HEAD^{commit}'
    $offen = @(git -C $repo status --porcelain -- $ordner ":(exclude)$ordner/Profiles" | Where-Object { $_ -match '\.(cs|xaml|csproj|props|targets|resx|manifest|ico)"?$' })
    if ($offen.Count -gt 0) {
        Write-Output "LAUNCHER_UPDATE_INFO=Nicht committete Aenderungen werden nicht mitgebaut (gebaut wird $($commit.Substring(0, 9))):"
        $offen | ForEach-Object { Write-Output "  $_" }
    }
    # Der laufende Launcher bleibt offen, bis der neue Bau fertig ist: frueher war er bei rotem Bau schon beendet.
    try { Expand-GitCommit -Repo $repo -Commit $commit -Pfade $ordner, ":(exclude)$ordner/Profiles" -Ziel $abzug }
    catch { Stop-Update 'failed' "Abzug aus Git gescheitert: $($_.Exception.Message) Der Launcher ist unveraendert" }

    # Keine Build-Server: MSBuild-Knoten, MSBuild-Server und der Compiler-Server (VBCSCompiler)
    # bleiben sonst nach dem Build minutenlang am Leben und halten die geerbte Ausgabe-Pipe des
    # Aufrufers offen. Das Skript ist dann laengst fertig, der Agent wartet aber bis in sein
    # Timeout. Doppelt abgesichert: Umgebungsvariablen UND Kommandozeilen-Schalter.
    $env:MSBUILDDISABLENODEREUSE = '1'
    $env:DOTNET_CLI_USE_MSBUILD_SERVER = '0'
    $env:UseSharedCompilation = 'false'
    $projekt = Join-Path $abzug "$ordner\OpenLauncher.csproj"
    $build = Start-Process -FilePath 'dotnet' -ArgumentList @(
        'build', "`"$projekt`"", '-c', 'Release', '-o', "`"$neu`"",
        '-nodeReuse:false', '-p:UseSharedCompilation=false', '-p:UseRazorBuildServer=false'
    ) -WorkingDirectory $abzug -Wait -PassThru -NoNewWindow
    if ($build.ExitCode -ne 0 -or -not (Test-Path -LiteralPath (Join-Path $neu 'OpenLauncher.exe'))) {
        Stop-Update 'failed' "Release-Build von $($commit.Substring(0, 9)) gescheitert, Exit-Code $($build.ExitCode) -- der Launcher ist unveraendert"
    }
}

# Neu abfragen: waehrend Rueckfrage und Bau kann einer dazugekommen oder zugegangen sein.
$runningLaunchers = @(Get-Process -Name 'OpenLauncher' -ErrorAction SilentlyContinue)
$runningLaunchers | ForEach-Object { $null = $_.CloseMainWindow() }
$deadline = (Get-Date).AddSeconds(10)
while (($runningLaunchers = @($runningLaunchers | Where-Object { -not $_.HasExited })).Count -gt 0 -and (Get-Date) -lt $deadline) {
    Start-Sleep -Milliseconds 200
}
if ($runningLaunchers.Count -gt 0) {
    Stop-Update 'failed' 'der laufende Launcher liess sich nicht innerhalb von 10 Sekunden schliessen -- nichts eingespielt. Bitte von Hand schliessen und erneut starten'
}

$einspielFehler = $null
if (-not $buildAktuell) {
    $tausch = Copy-MitRueckbau -Neu $neu -Ziel $releaseDirectory
    if ($tausch.Ok) { [IO.File]::WriteAllText($commitDatei, $commit) }
    else {
        $einspielFehler = "$($tausch.Detail), bisherige Fassung $(if ($tausch.Zurueck) { 'vollstaendig zurueck' } else { 'NICHT vollstaendig zurueck' })"
        # Unbekannter Mischstand: ohne den gemerkten Commit baut der naechste Lauf auf jeden Fall neu.
        if (-not $tausch.Zurueck) { Remove-Item -LiteralPath $commitDatei -Force -ErrorAction SilentlyContinue }
    }
    Remove-Item -LiteralPath $abzug, $neu -Recurse -Force -ErrorAction SilentlyContinue
}

<#
.SYNOPSIS
    Startet die exe im Release-Ordner. Rueckgabe: der Prozess, $null, wenn keiner entstand. Meldungen per Write-Host, sonst
    landeten sie im Rueckgabewert.
#>
function Start-Launcher {
    # Nur die Umgebung des neuen Launchers bereinigen, nicht die aufrufende Sitzung
    # oder persistente Windows-Einstellungen. Sonst erbt jeder neue Terminalprozess
    # die Farbabschaltung aus einem Agenten, selbst bei korrekt ausgeführtem Updater.
    $launcherStart = [System.Diagnostics.ProcessStartInfo]::new()
    $launcherStart.FileName = $launcherExe
    $launcherStart.WorkingDirectory = $projectRoot
    $launcherStart.UseShellExecute = $false
    foreach ($colorOverride in @('NO_COLOR', 'FORCE_COLOR', 'CLICOLOR', 'CLICOLOR_FORCE')) {
        $launcherStart.EnvironmentVariables.Remove($colorOverride)
    }
    if ($launcherStart.EnvironmentVariables['TERM'] -eq 'dumb') {
        $launcherStart.EnvironmentVariables.Remove('TERM')
    }
    if ([string]::IsNullOrWhiteSpace($launcherStart.EnvironmentVariables['COLORTERM'])) {
        $launcherStart.EnvironmentVariables.Remove('COLORTERM')
    }
    # Steht OpenLauncher.exe in Windows auf "Als Administrator ausfuehren" (AppCompat-Flag
    # RUNASADMIN, z.B. ueber die UpdateZentrale gesetzt), scheitert dieser Start mit Win32-Fehler
    # 740: ohne Shell kann Windows keinen UAC-Dialog zeigen. Die Umgebungsbereinigung oben braucht
    # aber UseShellExecute=$false. Also die Rechteanforderung fuer genau dieses Kind aushebeln --
    # der Launcher lief hier noch nie erhoeht. Laeuft dieses Skript erhoeht, erbt er dessen Rechte.
    $launcherStart.EnvironmentVariables['__COMPAT_LAYER'] = 'RunAsInvoker'

    $layerKey = 'HKCU:\Software\Microsoft\Windows NT\CurrentVersion\AppCompatFlags\Layers'
    $layerValue = (Get-ItemProperty -Path $layerKey -Name $launcherExe -ErrorAction SilentlyContinue).$launcherExe
    if ($layerValue -and $layerValue -match 'RUNASADMIN') {
        Write-Host "Hinweis: OpenLauncher.exe steht auf 'Als Administrator ausfuehren'. Dieses Skript startet sie bewusst ohne erhoehte Rechte, sonst bricht der Start mit Fehler 740 ab."
    }

    # Process.Start mit UseShellExecute=$false vererbt alle vererbbaren Handles -- auch die
    # Ausgabe-Pipe des Aufrufers. Der Launcher laeuft danach weiter und haelt sie offen: das Skript
    # ist fertig, der aufrufende Agent wartet aber bis in sein Timeout. Der gemeinsame Starthelfer
    # schaltet die Vererbung vorher ab (Almanach: bugs/werkzeuge/update-skript-modaler-dialog.md).
    $startHelfer = Join-Path $PSScriptRoot '..\Werkzeuge\start-ohne-pipe\Start-OhnePipe.ps1'
    # Laeuft dieses Skript erhoeht (z.B. aus der UpdateZentrale oder einer Admin-Sitzung), erbte der
    # Launcher frueher dessen Admin-Rechte -- und mit ihm jedes Terminal und jede CLI. Die Sprach-
    # Overlays (TVO/CVO) laufen ohne Admin-Rechte; Windows verwirft dann ihr Strg+V still (UIPI),
    # obwohl ihr Log "ok" meldet. Deshalb erhoeht immer ueber eine einmalige geplante Aufgabe mit
    # normalen Rechten starten: saubere Benutzer-Umgebung, keine vererbte Pipe.
    $istErhoeht = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
    if ($istErhoeht) {
        $taskName = 'OpenLauncher-Start-OhneAdmin'
        $vorher = @(Get-Process -Name 'OpenLauncher' -ErrorAction SilentlyContinue | ForEach-Object Id)
        # Ueber cmd mit __COMPAT_LAYER=RunAsInvoker: steht die Exe auf RUNASADMIN, scheiterte der
        # direkte Start aus der Aufgabe sonst mit 740 -- genau wie beim Startweg ohne Admin-Rechte unten.
        $action = New-ScheduledTaskAction -Execute (Join-Path $env:WINDIR 'System32\cmd.exe') `
            -Argument "/d /c `"set __COMPAT_LAYER=RunAsInvoker&& start `"`" `"$launcherExe`"`"" -WorkingDirectory $projectRoot
        $principal = New-ScheduledTaskPrincipal -UserId "$env:USERDOMAIN\$env:USERNAME" -LogonType Interactive -RunLevel Limited
        # Ohne eigene Einstellungen gelten die Windows-Standards: "Nur starten, wenn an Netzstrom" (im
        # Akkubetrieb verweigert der Aufgabenplaner den Start still -- 05.12.2026, Laptop nach dem
        # Aufklappen noch ohne Netzteil) und Prioritaet 7 (unter normal, erbt jede CLI des Launchers).
        # Almanach: bugs/bug-cases/2026-12-05-openlauncher-geplante-aufgabe-akkubetrieb.md
        $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries `
            -ExecutionTimeLimit ([TimeSpan]::Zero) -Priority 4
        Register-ScheduledTask -TaskName $taskName -Action $action -Principal $principal -Settings $settings -Force | Out-Null
        $taskErgebnis = $null
        try {
            Start-ScheduledTask -TaskName $taskName
            # Bis zu 20 s: direkt nach dem Aufwachen aus dem Standby startet der Aufgabenplaner traege.
            $newLauncher = $null
            for ($i = 0; $i -lt 80 -and -not $newLauncher; $i++) {
                Start-Sleep -Milliseconds 250
                $newLauncher = Get-Process -Name 'OpenLauncher' -ErrorAction SilentlyContinue |
                    Where-Object { $vorher -notcontains $_.Id -and -not $_.HasExited } | Select-Object -First 1
            }
            if (-not $newLauncher) {
                $info = Get-ScheduledTaskInfo -TaskName $taskName -ErrorAction SilentlyContinue
                if ($info) { $taskErgebnis = '0x{0:X8}' -f [uint32]$info.LastTaskResult }
            }
        } finally {
            Unregister-ScheduledTask -TaskName $taskName -Confirm:$false -ErrorAction SilentlyContinue
        }
        if (-not $newLauncher) {
            Write-Host "LAUNCHER_UPDATE_INFO=Start ueber die geplante Aufgabe (ohne Admin-Rechte) gescheitert, LastTaskResult=$taskErgebnis."
            return $null
        }
        Write-Host 'Hinweis: Skript lief mit Admin-Rechten -- Launcher bewusst ohne Admin-Rechte gestartet (sonst tippen TVO/CVO nicht in die CLI).'
    } elseif (Test-Path -LiteralPath $startHelfer) {
        . $startHelfer
        $newLauncher = Start-ProzessOhnePipe -StartInfo $launcherStart
    } else {
        Write-Host "LAUNCHER_UPDATE_INFO=Starthelfer fehlt ($startHelfer) -- Start ohne Pipe-Schutz, der Aufruf kann erst mit dem Launcher enden."
        $newLauncher = [System.Diagnostics.Process]::Start($launcherStart)
    }
    Start-Sleep -Seconds 1
    if ($newLauncher.HasExited) { return $null }
    return $newLauncher
}

$newLauncher = Start-Launcher
if ($einspielFehler) {
    Stop-Update 'failed' "$einspielFehler; $(if ($newLauncher) { 'sie laeuft wieder' } else { 'sie startet nicht' })"
}
if (-not $newLauncher) {
    # Die gesicherte Fassung zurueckholen (samt ihrem gemerkten Commit): sonst gaelte der kaputte Stand beim naechsten Lauf als aktuell.
    $zurueck = -not $buildAktuell -and -not (Get-Process -Name 'OpenLauncher' -ErrorAction SilentlyContinue) -and (Restore-Fassung -Ziel $releaseDirectory)
    $wieder = $zurueck -and (Start-Launcher)
    Stop-Update 'failed' "der Launcher startete nicht oder beendete sich sofort wieder$(if ($zurueck) { '; die bisherige Fassung ist zurueck' + $(if ($wieder) { ' und laeuft wieder' }) })"
}
Remove-Item -LiteralPath "$releaseDirectory.alt" -Recurse -Force -ErrorAction SilentlyContinue

Write-Output "LAUNCHER_UPDATE_STATUS=started VERSION=$(Get-ProjectVersion $commit) PID=$($newLauncher.Id)"
exit 0
