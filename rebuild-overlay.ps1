#Requires -Version 7
# Version 1.10.0 - 27.12.2026, 17:12 Uhr
<#
.SYNOPSIS
    Baut ein Voice-Overlay (CVO/TVO) sauber neu und startet es neu — in EINEM Schritt.

.DESCRIPTION
    Loest die "Respawn-Falle": ClaudeVoiceOverlay (CVO) und TerminalVoiceOverlay (TVO)
    laufen je als self-contained publish/.exe mit Watchdog — ein wscript.exe das
    watcher.vbs ausfuehrt PLUS ein interner Selbst-Watchdog (zwei sich gegenseitig
    ueberwachende .exe-Prozesse). Wird nur EIN Prozess gekillt, startet der Watchdog
    ihn sofort neu und lockt die publish/.exe -> publish.ps1 scheitert mit
    UnauthorizedAccessException.

    Dieses Skript killt darum IMMER zuerst ALLE Waechter UND .exe-Prozesse des Ziels
    in einem Rutsch (per NAMENS-Filter, damit die ausfuehrende pwsh nie getroffen wird),
    tauscht dann die publish/.exe und startet das Overlay sauber wieder ueber watcher.vbs.

    Gebaut wird VORHER, waehrend das Overlay weiterlaeuft, und zwar der Commit HEAD aus Git statt
    der Arbeitskopie (dort liegen halbfertige Dateien paralleler Sitzungen). Ein roter Build laesst
    das laufende Overlay unberuehrt; scheitert das Einspielen, kommt die alte Fassung ganz zurueck.

    Filtert die Prozesse strikt per Win32_Process-Name (NIE nur per CommandLine —
    ein CommandLine-Filter wuerde die eigene pwsh-Shell matchen und sie killen, Exit 255).

.PARAMETER Target
    TVO baut das TerminalVoiceOverlay neu; Both ist seit 11.12.2026 dasselbe wie TVO.
    CVO baut nichts mehr, sondern legt das stillgelegte ClaudeVoiceOverlay still
    (Prozesse beenden, Autostart entfernen) und meldet OVERLAY_UPDATE_STATUS=removed.

.PARAMETER NoStart
    Nur killen + bauen, NICHT neu starten (z.B. wenn man danach manuell etwas pruefen will).

.EXAMPLE
    pwsh -File rebuild-overlay.ps1 CVO
.EXAMPLE
    pwsh -File rebuild-overlay.ps1 TVO
.EXAMPLE
    pwsh -File rebuild-overlay.ps1 Both

.NOTES
    Vor jedem Update erscheint ein Ja/Nein-Fenster (wie bei update-launcher.ps1). Ohne Klick
    auf "Ja" wird nichts beendet und nichts gebaut — so wird keine laufende Spracheingabe
    abgeschossen. Rueckmeldung als Zeile OVERLAY_UPDATE_STATUS=cancelled | no-answer.
    Nach DialogTimeoutSeconds ohne Klick gilt "Nein", nie "Ja".
    Vorher prueft das Skript die Versionsangaben im Projekt. Beanstandet es alle Ziele, erscheint
    kein Fenster: OVERLAY_UPDATE_STATUS=refused, Exit 1, nichts beendet, nichts gebaut. Die Pruefung
    laeuft nach dem Klick erneut; ein dabei oder bei "Both" beanstandetes Ziel endet mit "failed".
    Es gibt BEWUSST keinen Schalter, der die Rueckfrage ueberspringt: das Update ist immer an
    den Klick auf "Ja" gebunden (Vorgabe des Benutzers, 21.09.2026).
#>
param(
    [Parameter(Mandatory, Position = 0)]
    [ValidateSet('CVO', 'TVO', 'Both')]
    [string]$Target,

    [switch]$NoStart,

    [int]$DialogTimeoutSeconds = 240
)

$ErrorActionPreference = 'Stop'
$repoRoot = $PSScriptRoot
. (Join-Path $repoRoot 'voice-overlay-deploy-guard.ps1')
. (Join-Path $repoRoot 'Werkzeuge\bau-aus-git\Bau-AusGit.ps1')

# --- Overlay-Konfiguration (eine Quelle der Wahrheit) ---
$Overlays = @{
    CVO = @{
        Label  = 'Claude Desktop'
        Name   = 'ClaudeVoiceOverlay'
        Folder = Join-Path $repoRoot 'ClaudeVoiceOverlay-Windows'
        Exe    = 'ClaudeVoiceOverlay.exe'
        Port   = 5724
        Task   = 'Spracheingabe - Claude Desktop'
    }
    TVO = @{
        Label  = 'Windows Terminal'
        Name   = 'TerminalVoiceOverlay'
        Folder = Join-Path $repoRoot 'TerminalVoiceOverlay-Windows'
        Exe    = 'TerminalVoiceOverlay.exe'
        Port   = 5723
        Task   = 'Spracheingabe - Terminal'
        # Was der Bau ausserhalb seines Ordners braucht (Content-Verweis der csproj).
        Zusatz = @('Jarvis/app/src/main/assets/parakeet/bpe.vocab')
    }
}

function Write-Step { param([string]$m) Write-Host "  -> $m" -ForegroundColor Gray }
function Write-Head { param([string]$m) Write-Host "`n=== $m ===" -ForegroundColor Cyan }
function Write-Ok   { param([string]$m) Write-Host "  OK: $m" -ForegroundColor Green }
function Write-Warn { param([string]$m) Write-Host "  ! $m" -ForegroundColor Yellow }
function Write-Err  { param([string]$m) Write-Host "  ! $m" -ForegroundColor Red }

# Beendet ALLE Prozesse eines Overlays. Da sich interner Watchdog und Overlay
# gegenseitig neu starten, wird bis zum stabilen Stillstand wiederholt beendet.
function Stop-Overlay {
    param([hashtable]$O)

    $leaf = Split-Path $O.Folder -Leaf   # z.B. "ClaudeVoiceOverlay-Windows" — eindeutig pro Overlay
    $announced = $false

    # Die Autostart-Aufgaben laufen mit RunLevel=Highest. Aus einem normalen
    # Prozess sind CommandLine/ExecutablePath ihrer wscript.exe daher leer und
    # ein reiner WMI-Pfadfilter kann sie nicht erkennen. Die konkrete Aufgabe
    # zuerst kontrolliert stoppen; danach verbleibende interne Prozesse fangen.
    $scheduledTask = Get-ScheduledTask -TaskName $O.Task -ErrorAction SilentlyContinue
    if ($scheduledTask -and $scheduledTask.State -eq 'Running') {
        Write-Step "Stoppe geplante Aufgabe '$($O.Task)'..."
        Stop-ScheduledTask -TaskName $O.Task -ErrorAction Stop
        $taskDeadline = (Get-Date).AddSeconds(10)
        do {
            Start-Sleep -Milliseconds 200
            $scheduledTask = Get-ScheduledTask -TaskName $O.Task -ErrorAction SilentlyContinue
        } while ($scheduledTask -and $scheduledTask.State -eq 'Running' -and (Get-Date) -lt $taskDeadline)
        if ($scheduledTask -and $scheduledTask.State -eq 'Running') {
            throw "Geplante Aufgabe '$($O.Task)' liess sich nicht stoppen; Build sicher abgebrochen."
        }
    }

    for ($attempt = 1; $attempt -le 20; $attempt++) {
        # Ausschliesslich per Prozessname/WScript-Pfad suchen, damit die
        # ausfuehrende PowerShell niemals als Treffer beendet wird.
        $exeProcs = @(Get-CimInstance Win32_Process -Filter "name='$($O.Exe)'" -ErrorAction SilentlyContinue)
        $watcherProcs = @(
            Get-CimInstance Win32_Process -Filter "name='wscript.exe' OR name='cscript.exe'" -ErrorAction SilentlyContinue |
                Where-Object { $_.CommandLine -and ($_.CommandLine -like "*$leaf\watcher.vbs*") }
        )

        if ($exeProcs.Count -eq 0 -and $watcherProcs.Count -eq 0) {
            if (-not $announced) {
                Write-Step 'Keine laufenden Prozesse gefunden (nichts zu beenden).'
            }
            return
        }

        if (-not $announced) {
            Write-Step "Beende Prozesse bis zum stabilen Stillstand: watcher=$($watcherProcs.Count), exe=$($exeProcs.Count)"
            $announced = $true
        }

        # EXEs zuerst: der externe VBS-Watcher prueft nur alle drei Sekunden.
        # Danach alle VBS-Watcher beenden und frisch erzeugte Prozesse im
        # naechsten Durchlauf mitnehmen.
        if ($exeProcs.Count -gt 0) {
            Stop-Process -Id @($exeProcs.ProcessId) -Force -ErrorAction SilentlyContinue
        }
        if ($watcherProcs.Count -gt 0) {
            Stop-Process -Id @($watcherProcs.ProcessId) -Force -ErrorAction SilentlyContinue
        }
        Start-Sleep -Milliseconds 250
    }

    $remainingExe = @(Get-CimInstance Win32_Process -Filter "name='$($O.Exe)'" -ErrorAction SilentlyContinue)
    $remainingWatcher = @(
        Get-CimInstance Win32_Process -Filter "name='wscript.exe' OR name='cscript.exe'" -ErrorAction SilentlyContinue |
            Where-Object { $_.CommandLine -and ($_.CommandLine -like "*$leaf\watcher.vbs*") }
    )
    if ($remainingExe.Count -eq 0 -and $remainingWatcher.Count -eq 0) {
        return
    }
    throw "Prozesse von $($O.Name) starten sich trotz wiederholtem Quiesce weiter neu; Build sicher abgebrochen."
}

# Datenverlust-Schutz: Reserviert das Overlay atomar VOR dem Kill. Die laufende App
# antwortet erst im echten Idle-Zustand mit ready=true und blockiert danach neue
# Aufnahmen. Unlesbarer Status bei laufendem Prozess bleibt fail-closed. Nur fuer die
# einmalige Migration alter Binaries wird /recording/status stabil bestaetigt und vor
# dem Kill ein zweites Mal geprueft.
function Wait-OverlayIdle {
    param([hashtable]$O, [int]$TimeoutSeconds = 180)
    return Enter-VoiceOverlayDeploymentWindow -ProcessName $O.Name -Port $O.Port -TimeoutSeconds $TimeoutSeconds
}

# Legt den Commit HEAD in $O.Abzug bereit; $O.Quelle ist danach der Projektordner darin.
function New-Abzug {
    param([hashtable]$O)
    $leaf = Split-Path $O.Folder -Leaf
    $O.Commit = git -C $repoRoot rev-parse --verify --quiet 'HEAD^{commit}'
    if (-not $O.Commit) { throw 'HEAD laesst sich nicht aufloesen.' }
    $O.Abzug = Join-Path $O.Folder "obj\update-quelle-$PID"
    $O.Neu = Join-Path $O.Folder "obj\update-neu-$PID"
    $O.Quelle = Join-Path $O.Abzug $leaf
    Expand-GitCommit -Repo $repoRoot -Commit $O.Commit -Pfade (@($leaf) + $O.Zusatz) -Ziel $O.Abzug
}

# Baut den Abzug in $O.Neu, das laufende Overlay bleibt unberuehrt. Nicht ueber publish.ps1: das reserviert das Overlay und
# sperrte die Spracheingabe waehrend des ganzen Baus. Die Schalter muessen zu publish.ps1 passen.
function Invoke-Publish {
    param([hashtable]$O)
    # Ohne Out-Host wuerde die gesamte Kindprozess-Ausgabe Teil des
    # Funktionsrueckgabewerts. Ein Array aus Textzeilen plus abschliessendem
    # $false ist in PowerShell truthy und maskierte bisher Publish-Fehler.
    dotnet publish (Join-Path $O.Quelle "$($O.Name).csproj") -c Release -r win-x64 --self-contained true `
        -p:PublishSingleFile=true `
        -p:IncludeNativeLibrariesForSelfExtract=true `
        -p:EnableCompressionInSingleFile=true `
        -nodeReuse:false -p:UseSharedCompilation=false `
        -o $O.Neu | Out-Host
    $publishExitCode = $LASTEXITCODE
    return ($publishExitCode -eq 0)
}

# The product version may carry a suffix: "1.2.3", "1.2.3 (stamp)" or "1.2.3+hash".
function Test-VersionMatches {
    param([string]$Actual, [string]$Expected)
    return $Actual -eq $Expected -or
        $Actual.StartsWith("$Expected ", [StringComparison]::OrdinalIgnoreCase) -or
        $Actual.StartsWith("$Expected+", [StringComparison]::OrdinalIgnoreCase)
}

# Asks MSBuild for the evaluated properties; the csproj text only holds "$(Version)".
# State: ok | broken (MSBuild rejects the project, the build would fail too) | unknown (no answer).
function Get-ProjectVersions {
    param([hashtable]$O, [int]$TimeoutSeconds = 60)

    $projectPath = Join-Path $O.Quelle "$($O.Name).csproj"
    if (-not (Test-Path -LiteralPath $projectPath -PathType Leaf)) {
        return @{ State = 'unknown'; Detail = "Projektdatei fehlt: $projectPath" }
    }
    $startInfo = [System.Diagnostics.ProcessStartInfo]::new('dotnet')
    foreach ($argument in @('msbuild', $projectPath, '-nologo', '-getProperty:Version', '-getProperty:InformationalVersion')) {
        $startInfo.ArgumentList.Add($argument)
    }
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    try {
        $process = [System.Diagnostics.Process]::Start($startInfo)
        $outputTask = $process.StandardOutput.ReadToEndAsync()
        $errorTask = $process.StandardError.ReadToEndAsync()
        if (-not $process.WaitForExit($TimeoutSeconds * 1000)) {
            $process.Kill($true)
            return @{ State = 'unknown'; Detail = "MSBuild antwortet nicht innerhalb von $TimeoutSeconds s" }
        }
        if (-not $outputTask.Wait(5000) -or -not $errorTask.Wait(5000)) {
            return @{ State = 'unknown'; Detail = 'MSBuild-Ausgabe nicht lesbar' }
        }
        if ($process.ExitCode -ne 0) {
            $reason = @(("$($errorTask.Result)`n$($outputTask.Result)") -split "`r?`n" | Where-Object { $_ -match 'error' } | Select-Object -First 1)
            return @{ State = 'broken'; Detail = "MSBuild Exit $($process.ExitCode): $reason" }
        }
        $properties = ($outputTask.Result | ConvertFrom-Json).Properties
    }
    catch {
        return @{ State = 'unknown'; Detail = $_.Exception.Message }
    }
    if (-not $properties.Version -or -not $properties.InformationalVersion) {
        return @{ State = 'unknown'; Detail = 'MSBuild lieferte keine Versionsangaben' }
    }
    return @{ State = 'ok'; Version = [string]$properties.Version; Informational = [string]$properties.InformationalVersion }
}

# Runs before the overlay is stopped, so a project that cannot pass leaves the overlay running.
# Only an unreadable answer lets the update go on, visibly: Test-BuiltArtifact still decides then.
function Test-OverlayPreflight {
    param([string]$T)

    try { New-Abzug -O $Overlays[$T] }
    catch {
        Write-Err "${T}: Der Commit HEAD liess sich nicht aus Git holen. $($_.Exception.Message)"
        return $false
    }
    $versions = Get-ProjectVersions -O $Overlays[$T]
    switch ($versions.State) {
        'broken' {
            Write-Err "${T}: Projekt nicht auswertbar, der Build wuerde scheitern. $($versions.Detail)"
            return $false
        }
        'unknown' {
            Write-Warn "${T}: Vorpruefung nicht moeglich, das Update laeuft trotzdem weiter. $($versions.Detail)"
            return $true
        }
    }
    if (-not (Test-VersionMatches -Actual $versions.Informational -Expected $versions.Version)) {
        Write-Err "${T}: Version $($versions.Version) passt nicht zu InformationalVersion '$($versions.Informational)'. InformationalVersion in der csproj aus `$(Version) ableiten."
        return $false
    }
    return $true
}

function Test-BuiltArtifact {
    param([hashtable]$O)

    $projectPath = Join-Path $O.Quelle "$($O.Name).csproj"
    $exePath = Join-Path $O.Neu $O.Exe
    if (-not (Test-Path -LiteralPath $projectPath -PathType Leaf) -or
        -not (Test-Path -LiteralPath $exePath -PathType Leaf)) {
        return @{ Ok = $false; Expected = '<fehlt>'; Actual = '<fehlt>' }
    }

    $versions = Get-ProjectVersions -O $O
    if ($versions.State -eq 'ok') {
        $expected = $versions.Version
    }
    else {
        [xml]$project = Get-Content -LiteralPath $projectPath -Raw
        $expected = [string]$project.Project.PropertyGroup.Version
    }
    $actual = (Get-Item -LiteralPath $exePath).VersionInfo.ProductVersion
    return @{ Ok = (Test-VersionMatches -Actual $actual -Expected $expected); Expected = $expected; Actual = $actual }
}

# Startet das Overlay wie beim Boot: ueber watcher.vbs (wscript.exe).
# Faellt auf direkten exe-Start zurueck, falls kein watcher.vbs vorhanden ist.
function Start-Overlay {
    param([hashtable]$O)
    $scheduledTask = Get-ScheduledTask -TaskName $O.Task -ErrorAction SilentlyContinue
    if ($scheduledTask) {
        Start-ScheduledTask -TaskName $O.Task -ErrorAction Stop
        Write-Step "Gestartet ueber geplante Aufgabe '$($O.Task)'."
        return
    }

    $watcherPath = Join-Path $O.Folder 'watcher.vbs'
    if (Test-Path $watcherPath) {
        Start-Process wscript.exe -ArgumentList "`"$watcherPath`""
        Write-Step "Gestartet ueber watcher.vbs (wscript.exe)."
    }
    else {
        $exePath = Join-Path $O.Folder "publish\$($O.Exe)"
        Start-Process $exePath
        Write-Step "watcher.vbs fehlt -> exe direkt gestartet."
    }
}

# Liefert die laufenden exe-Prozesse des Overlays als Process-Objekte (mit StartTime).
function Get-OverlayProcs {
    param([hashtable]$O)
    $procName = [IO.Path]::GetFileNameWithoutExtension($O.Exe)
    return @(Get-Process -Name $procName -ErrorAction SilentlyContinue)
}

# Verifiziert NACH dem Neustart, dass die LAUFENDE Version die FRISCH GEBAUTE ist.
# Kernsignal (faelschungssicher): ein Prozess, der VOR dem neuen Build gestartet wurde,
# kann unmoeglich den neuen Code ausfuehren. MainModule.FileVersionInfo liest die DATEI
# auf der Platte und wuerde einen alten, ueberlebenden Prozess faelschlich als "neu"
# melden — deshalb StartTime gegen die Build-Zeit, NICHT die Datei-Version.
# $true, wenn >=1 Prozess laeuft UND KEINER aelter ist als der Build.
function Test-FreshVersion {
    param([hashtable]$O, [datetime]$BuildTime)
    $procs = Get-OverlayProcs -O $O
    if ($procs.Count -lt 1) {
        return @{ Ok = $false; Count = 0; Stale = 0; Version = '<keiner>'; Endpoint = $false; PortOpen = $false }
    }
    $threshold = $BuildTime.AddSeconds(-2)
    $stale = @($procs | Where-Object { $_.StartTime -lt $threshold })
    $exePath = Join-Path $O.Folder "publish\$($O.Exe)"
    $ver = try { (Get-Item -LiteralPath $exePath).VersionInfo.ProductVersion } catch { '<unlesbar>' }
    $endpoint = $false
    try {
        $status = Invoke-RestMethod -Method Get -Uri "http://127.0.0.1:$($O.Port)/recording/status" -TimeoutSec 2
        $endpoint = $null -ne $status.busy
    } catch { }
    # Lauscht ueberhaupt jemand? Trennt "Status-Server faehrt noch hoch" von
    # "dieses Overlay bietet gar keinen Status-Server an" — der Status-Server
    # faellt bewusst still aus, wenn der Port belegt ist oder der HttpListener
    # nicht binden darf (siehe AutoEnterStatusServer: die App startet dann
    # trotzdem). Ohne diese Unterscheidung wartet die Verifikation auf etwas,
    # das nie kommt.
    $portOpen = $false
    try {
        $client = [System.Net.Sockets.TcpClient]::new()
        $connect = $client.ConnectAsync('127.0.0.1', $O.Port)
        $portOpen = $connect.Wait(500) -and $client.Connected
        $client.Close()
    } catch { }
    return @{ Ok = ($stale.Count -eq 0 -and $endpoint); Count = $procs.Count; Stale = $stale.Count;
              Version = $ver; Endpoint = $endpoint; PortOpen = $portOpen }
}

# Ja/Nein-Fenster, garantiert sichtbar ganz oben (systemmodal + topmost + Vordergrund) —
# gleiche Technik wie update-launcher.ps1. Rueckgabe: yes | no | timeout.
Add-Type -Namespace OverlayUpdate -Name NativeDialog -MemberDefinition @'
[DllImport("user32.dll", CharSet = CharSet.Unicode)]
public static extern int MessageBoxTimeoutW(IntPtr hWnd, string text, string caption, uint type, ushort language, uint milliseconds);
'@ -ErrorAction SilentlyContinue

function Show-UpdateDialog {
    param([string[]]$Names)
    $liste = ($Names | ForEach-Object { "• $_" }) -join "`n"
    $text = "Update für:`n$liste`n`nDie neue Version wird zuerst gebaut, das Overlay läuft solange weiter. Danach startet es kurz neu; für diese Sekunden ist keine Spracheingabe möglich.`n`nBitte erst bestätigen, wenn du gerade nicht sprichst. Jetzt aktualisieren?"
    $title = 'Spracheingabe aktualisieren'
    # MB_YESNO | MB_ICONWARNING | MB_DEFBUTTON2 | MB_SYSTEMMODAL | MB_SETFOREGROUND | MB_TOPMOST
    # Nein ist vorausgewaehlt: das Fenster holt sich den Vordergrund, ein Enter aus Diktat oder
    # Tipparbeit darf das Update nicht freigeben (12.12.2026).
    $flags = 0x4 -bor 0x30 -bor 0x100 -bor 0x1000 -bor 0x10000 -bor 0x40000
    try {
        $result = [OverlayUpdate.NativeDialog]::MessageBoxTimeoutW([IntPtr]::Zero, $text, $title, $flags, 0, [uint32]($DialogTimeoutSeconds * 1000))
        if ($result -eq 32000) { return 'timeout' }
    }
    catch {
        Write-Host "OVERLAY_UPDATE_INFO=nativer Dialog nicht verfuegbar ($($_.Exception.Message)) -- Ersatzdialog."
        $result = (New-Object -ComObject WScript.Shell).Popup($text, $DialogTimeoutSeconds, $title, $flags)
        if ($result -eq -1) { return 'timeout' }
    }
    if ($result -eq 6) { return 'yes' }
    return 'no'
}

# --- Hauptablauf ---
# CVO was retired on 11.12.2026 (Frank only uses TVO via the CLI): never build or start it again.
# "CVO" is a one-shot, idempotent decommission: stop it, drop every autostart path, build nothing.
if ($Target -eq 'CVO') {
    Write-Head 'CVO stilllegen (entfernt am 11.12.2026, nur noch TVO im Einsatz)'
    $cvoProblems = @()
    try { Stop-Overlay -O $Overlays.CVO } catch { $cvoProblems += "Beenden: $($_.Exception.Message)" }
    # Own logon task plus the elevated variant the UpdateZentrale may have created for id "cvo".
    foreach ($taskName in @($Overlays.CVO.Task, 'UpdateZentrale - cvo')) {
        if (Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue) {
            try { Unregister-ScheduledTask -TaskName $taskName -Confirm:$false -ErrorAction Stop; Write-Ok "Geplante Aufgabe entfernt: $taskName" }
            catch { $cvoProblems += "Aufgabe '$taskName': $($_.Exception.Message) (ggf. als Administrator erneut ausfuehren)" }
        }
    }
    $runKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
    if ($null -ne (Get-ItemProperty -Path $runKey -Name $Overlays.CVO.Task -ErrorAction SilentlyContinue)) {
        try { Remove-ItemProperty -Path $runKey -Name $Overlays.CVO.Task -ErrorAction Stop; Write-Ok "Autostart-Eintrag entfernt: $($Overlays.CVO.Task)" }
        catch { $cvoProblems += "Run-Eintrag: $($_.Exception.Message)" }
    }
    foreach ($link in @('ClaudeVoiceOverlay.lnk', 'Spracheingabe - Claude Desktop.lnk')) {
        $linkPath = Join-Path ([Environment]::GetFolderPath('Startup')) $link
        if (Test-Path -LiteralPath $linkPath) { Remove-Item -LiteralPath $linkPath -Force; Write-Ok "Verknuepfung entfernt: $link" }
    }
    if ($cvoProblems.Count -gt 0) {
        $cvoProblems | ForEach-Object { Write-Err $_ }
        Write-Host 'OVERLAY_UPDATE_STATUS=failed (CVO nicht vollstaendig stillgelegt)'
        exit 1
    }
    Write-Host 'OVERLAY_UPDATE_STATUS=removed (CVO stillgelegt, nichts gebaut)'
    exit 0
}
$targets = @('TVO')   # "Both" now means TVO only

# Reste abgebrochener Laeufe; was juenger als eine Stunde ist, kann noch in Arbeit sein.
Get-ChildItem (Join-Path $Overlays.TVO.Folder 'obj') -Directory -Filter 'update-*' -ErrorAction SilentlyContinue |
    Where-Object { $_.LastWriteTime -lt (Get-Date).AddHours(-1) } | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue

try {

# A rejected target stays running and untouched.
$failed = @($targets | Where-Object { -not (Test-OverlayPreflight -T $_) })
$targets = @($targets | Where-Object { $failed -notcontains $_ })
if ($targets.Count -eq 0) {
    Write-Host "OVERLAY_UPDATE_STATUS=refused ($($failed -join ', '): Vorpruefung beanstandet das Projekt, nichts beendet, nichts gebaut)"
    exit 1
}

# Ohne Freigabe per Klick passiert nichts: kein Beenden, kein Build, kein Start.
# VORFALL 22.10.2026: Dieser Block stand in geschweiften Klammern ohne Aufruf -- PowerShell legt
# dann nur einen Skriptblock an und gibt seinen Text aus, statt ihn auszufuehren. Der Dialog kam
# nie, das Update lief sofort, und die mit ausgegebenen Statuszeilen lasen sich wie "no-answer".
# Darum hier bewusst KEIN { }-Block.
$names = @($targets | ForEach-Object { "$($Overlays[$_].Name) ($_, $($Overlays[$_].Label))" })
switch (Show-UpdateDialog -Names $names) {
    'yes' { Write-Host 'OVERLAY_UPDATE_INFO=Update per Klick freigegeben.' }
    'timeout' {
        Write-Host "OVERLAY_UPDATE_STATUS=no-answer (kein Klick innerhalb von $DialogTimeoutSeconds Sekunden -- nichts geaendert)"
        exit 0
    }
    default {
        Write-Host 'OVERLAY_UPDATE_STATUS=cancelled (nichts geaendert)'
        exit 0
    }
}

foreach ($t in $targets) {
    $O = $Overlays[$t]
    Write-Head "$t  ($($O.Name) -> $($O.Label))"

    # Dieselbe Sperre wie publish.ps1, vom Bau bis zur bestaetigten neuen Fassung. Ein wartender Lauf baut danach den Stand von dann.
    $sperre = Enter-Einspielsperre "Local\$($O.Name).Deployment"
    if (-not $sperre) {
        Write-Err "${t}: Ein anderes Update des Overlays laeuft noch, nichts geaendert."
        $failed += $t
        continue
    }

    if (-not (Test-Path $O.Folder)) {
        Write-Err "Ordner fehlt: $($O.Folder)"
        $failed += $t
        continue
    }

    # The dialog may have been open for minutes, and a parallel session may have changed the repo.
    if (-not (Test-OverlayPreflight -T $t)) {
        $failed += $t
        continue
    }

    # Schritt 1: bauen, das Overlay laeuft weiter. Ein roter Build beendet nichts.
    Write-Step "Schritt 1/3: $($O.Commit.Substring(0, 9)) bauen (das Overlay laeuft weiter)..."
    if (-not (Invoke-Publish -O $O)) {
        Write-Err "Build FEHLGESCHLAGEN fuer $t, das laufende Overlay ist unberuehrt."
        $failed += $t
        continue
    }
    $artifact = Test-BuiltArtifact -O $O
    if (-not $artifact.Ok) {
        Write-Err "Build-Artefakt passt nicht zum Projekt: erwartet $($artifact.Expected), gefunden $($artifact.Actual). Das laufende Overlay ist unberuehrt."
        $failed += $t
        continue
    }
    Write-Ok 'Build erfolgreich.'

    # Schritt 2: Datenverlust-Schutz — warten, falls gerade aufgenommen/transkribiert wird —, dann beenden und tauschen.
    $reservationHeld = Wait-OverlayIdle -O $O
    Write-Step 'Schritt 2/3: Prozesse beenden (Watcher + exe) und neue Fassung einspielen...'
    try {
        Stop-Overlay -O $O
    }
    finally {
        Exit-VoiceOverlayDeploymentWindow -ProcessName $O.Name -Port $O.Port -Reserved $reservationHeld
    }
    $publishDir = Join-Path $O.Folder 'publish'
    $tausch = Copy-MitRueckbau -Neu $O.Neu -Ziel $publishDir
    if (-not $tausch.Ok) {
        Write-Err "$($tausch.Detail), bisherige Fassung $(if ($tausch.Zurueck) { 'vollstaendig zurueck' } else { 'NICHT vollstaendig zurueck' })."
        $failed += $t
        if (-not $NoStart) { try { Start-Overlay -O $O } catch { Write-Err "Neustart der bisherigen Version fehlgeschlagen: $($_.Exception.Message)" } }
        continue
    }

    # Zeitpunkt des Tauschs merken — Referenz fuer "laeuft die NEUE Version?". Nicht die Schreibzeit der exe: robocopy
    # behaelt die Bauzeit, und waehrend des Baus lief noch die alte Fassung.
    $buildTime = Get-Date

    # Schritt 3: neu starten + VERIFIZIEREN dass die NEUE Version laeuft
    if ($NoStart) {
        Write-Step 'Schritt 3/3: -NoStart gesetzt -> kein Neustart.'
        Remove-Item -LiteralPath "$publishDir.alt" -Recurse -Force -ErrorAction SilentlyContinue
        continue
    }
    Write-Step 'Schritt 3/3: Overlay neu starten + verifizieren dass die NEUE Version laeuft...'
    # WARUM DIE WARTEZEITEN SO KURZ SIND (Vorfall 30.08.2026):
    # Hier standen 10 Minuten pro Versuch, bei zwei Versuchen also bis zu 20
    # Minuten — und zwar STUMM, mit einer einzigen Zeile am Anfang. Bei einem
    # Overlay ohne Status-Server (ein vorgesehener Zustand, siehe
    # AutoEnterStatusServer) lief diese Zeit immer voll ab, ohne dass je etwas
    # kommen konnte. Ein Overlay, das ueberhaupt starten will, ist in Sekunden
    # oben; 90 s sind grosszuegig und melden sich unterwegs.
    $StartupTimeoutSeconds = 90
    # So lange darf ein Overlay ohne offenen Port als "faehrt noch hoch" gelten,
    # bevor auf die Verifikation ohne Endpunkt zurueckgefallen wird.
    $PortGraceSeconds = 20

    $verified = $false
    for ($attempt = 1; $attempt -le 2 -and -not $verified; $attempt++) {
        Start-Overlay -O $O
        $startupStarted = Get-Date
        $startupDeadline = $startupStarted.AddSeconds($StartupTimeoutSeconds)
        $announcedEndpointWait = $false
        $lastStartupProgress = $startupStarted
        $verifiedWithoutEndpoint = $false
        do {
            Start-Sleep -Seconds 2
            $r = Test-FreshVersion -O $O -BuildTime $buildTime
            if ($r.Ok) {
                Write-Ok "$t laeuft wieder ($($r.Count) exe, NEUE Version $($r.Version) VERIFIZIERT, Port $($O.Port))."
                $verified = $true
                break
            }
            if ($r.Stale -gt 0) {
                break
            }

            $waited = ((Get-Date) - $startupStarted).TotalSeconds

            # Prozesse laufen, sind alle frisch, aber es lauscht niemand auf dem
            # Port: dieses Overlay bietet den Status-Server nicht an. Das
            # faelschungssichere Kernsignal bleibt trotzdem gueltig — ein
            # Prozess, der NACH dem Build gestartet wurde, fuehrt zwingend den
            # neuen Code aus. Also verifizieren statt bis zum Timeout warten;
            # die schwaechere Grundlage wird ausdruecklich gemeldet.
            if ($r.Count -gt 0 -and -not $r.PortOpen -and $waited -ge $PortGraceSeconds) {
                Write-Warn "$t bietet keinen Status-Server auf Port $($O.Port) an (niemand lauscht nach $([int]$waited) s)."
                Write-Ok "$t laeuft wieder ($($r.Count) exe, NEUE Version $($r.Version) VERIFIZIERT ueber die Startzeit; der Aufnahme-Status ist bei diesem Overlay nicht abfragbar)."
                $verified = $true
                $verifiedWithoutEndpoint = $true
                break
            }

            if ($r.Count -gt 0 -and -not $r.Endpoint -and -not $announcedEndpointWait) {
                Write-Step "$t initialisiert noch; warte bis zu $StartupTimeoutSeconds s, bis Port $($O.Port) den Aufnahme-Status liefert..."
                $announcedEndpointWait = $true
            }
            if (((Get-Date) - $lastStartupProgress).TotalSeconds -ge 10) {
                Write-Host "  ... ${t}: seit $([int]$waited) s gestartet — exe=$($r.Count), Port offen=$($r.PortOpen), Status lesbar=$($r.Endpoint)" -ForegroundColor DarkGray
                $lastStartupProgress = Get-Date
            }
        } while ((Get-Date) -lt $startupDeadline)

        if (-not $verified) {
            if ($r.Stale -gt 0) {
                Write-Err "${t}: ALTE VERSION laeuft noch ($($r.Stale) Prozess(e) AELTER als der Build)! Toete ALLE + starte erneut (Versuch $attempt/2)."
            }
            elseif ($r.Count -lt 1) {
                Write-Warn "$t scheint NICHT gestartet (0 exe). Versuch $attempt/2."
            }
            else {
                Write-Warn "$t lieferte innerhalb von $StartupTimeoutSeconds s keinen gueltigen Aufnahme-Status auf Port $($O.Port). Versuch $attempt/2."
            }
            Stop-Overlay -O $O
            Start-Sleep -Seconds 2
        }
    }
    if (-not $verified) {
        Write-Err "${t}: Konnte NICHT verifizieren dass die NEUE Version laeuft — bitte manuell pruefen (Task-Manager, publish\watcher.log)."
        $failed += $t
        # Startet die neue Fassung nicht oder antwortet sie nie, die gesicherte zurueckholen: lieber die alte Spracheingabe als
        # keine. Beendet ist die neue hier immer, die Schleife oben hat sie nach dem letzten Versuch gestoppt.
        if ((Restore-Fassung -Ziel $publishDir)) {
            Write-Step 'Hole die bisherige Version zurueck und starte sie.'
            try { Start-Overlay -O $O } catch { Write-Err "Neustart der bisherigen Version fehlgeschlagen: $($_.Exception.Message)" }
        }
    }
    else { Remove-Item -LiteralPath "$publishDir.alt" -Recurse -Force -ErrorAction SilentlyContinue }
}

}
finally {
    foreach ($O in $Overlays.Values) {
        if ($O.Abzug) { Remove-Item -LiteralPath $O.Abzug, $O.Neu -Recurse -Force -ErrorAction SilentlyContinue }
    }
}

Write-Host ''
if ($failed.Count -eq 0) {
    Write-Host "Fertig — alle Ziele ($($targets -join ', ')) erfolgreich." -ForegroundColor Cyan
    # -NoStart baut nur: dann ist "started" falsch, der Aufrufer bekommt "built".
    Write-Host $(if ($NoStart) { 'OVERLAY_UPDATE_STATUS=built (nicht gestartet, -NoStart)' } else { 'OVERLAY_UPDATE_STATUS=started' })
    exit 0
}
else {
    Write-Host "Fertig mit Problemen bei: $($failed -join ', ')" -ForegroundColor Red
    Write-Host "OVERLAY_UPDATE_STATUS=failed ($($failed -join ', '))"
    exit 1
}
