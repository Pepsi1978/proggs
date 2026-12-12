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
        "Der OpenLauncher läuft noch. Für das Update wird er geschlossen, die neue Version wird gebaut und danach automatisch gestartet.`n`nNicht gespeicherte Eingaben gehen dabei verloren. Jetzt aktualisieren?"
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
    Version aus der Projektdatei -- einzige Quelle der Wahrheit fuer den Versionsstand.
#>
function Get-ProjectVersion {
    $xml = [xml](Get-Content -LiteralPath $projectFile -Raw)
    foreach ($group in @($xml.Project.PropertyGroup)) {
        if ($group.Version) { return ([string]$group.Version).Trim() }
    }
    return $null
}

<#
.SYNOPSIS
    Prueft, ob der vorhandene Release-Build bereits dem Quellstand entspricht.
.DESCRIPTION
    Zwei Bedingungen: die gebaute Exe traegt die Version aus der Projektdatei, UND keine Quelldatei
    ist neuer als die Exe. Damit erkennt das Skript einen Build, der kurz zuvor schon gelaufen ist,
    und baut nicht ein zweites Mal.
#>
function Test-BuildIstAktuell {
    if (-not (Test-Path -LiteralPath $launcherExe)) { return $false }

    $projectVersion = Get-ProjectVersion
    if (-not $projectVersion) { return $false }

    $builtVersion = [System.Diagnostics.FileVersionInfo]::GetVersionInfo($launcherExe).ProductVersion
    if (-not $builtVersion) { return $false }
    # ProductVersion kann ein Suffix wie "+commit" tragen -- nur der Versionsteil zaehlt.
    $builtVersion = ($builtVersion -split '\+')[0].Trim()
    if ($builtVersion -ne $projectVersion) { return $false }

    # Nur echter Quellcode zaehlt. Laufzeitdateien wie models.json schreibt der Launcher im Betrieb
    # selbst neu -- wuerden sie mitgeprueft, gaelte der Build unmittelbar nach dem Start wieder als
    # veraltet und es wuerde bei jedem Aufruf sinnlos neu gebaut.
    $exeStand = (Get-Item -LiteralPath $launcherExe).LastWriteTimeUtc
    $quellen = Get-ChildItem -Path $projectRoot -Recurse -File -ErrorAction SilentlyContinue |
        Where-Object {
            $_.Extension -in '.cs', '.xaml', '.csproj' -and $_.FullName -notmatch '\\(bin|obj)\\'
        }
    foreach ($quelle in $quellen) {
        if ($quelle.LastWriteTimeUtc -gt $exeStand) { return $false }
    }
    return $true
}

$buildAktuell = -not $Rebuild -and (Test-BuildIstAktuell)
$runningLaunchers = @(Get-Process -Name 'OpenLauncher' -ErrorAction SilentlyContinue)

# Nichts zu tun: der Build entspricht dem Quellstand und laeuft bereits. Sofort zurueck, statt den
# Benutzer zu fragen und anschliessend denselben Stand noch einmal zu bauen.
if ($buildAktuell -and $runningLaunchers.Count -gt 0) {
    Write-Output "LAUNCHER_UPDATE_STATUS=already-current VERSION=$(Get-ProjectVersion) PID=$($runningLaunchers[0].Id)"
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

if ($runningLaunchers.Count -gt 0) {
    foreach ($launcher in $runningLaunchers) {
        if (-not $launcher.HasExited -and -not $launcher.CloseMainWindow()) {
            throw "Der laufende Launcher konnte nicht kontrolliert geschlossen werden. Bitte schließe ihn manuell und starte das Update erneut."
        }
    }

    $deadline = (Get-Date).AddSeconds(10)
    do {
        Start-Sleep -Milliseconds 200
        $runningLaunchers = @($runningLaunchers | Where-Object { -not $_.HasExited })
    } while ($runningLaunchers.Count -gt 0 -and (Get-Date) -lt $deadline)

    if ($runningLaunchers.Count -gt 0) {
        throw "Der Launcher wurde nicht innerhalb von 10 Sekunden geschlossen. Das Update wurde nicht durchgeführt."
    }
}

if ($buildAktuell) {
    Write-Output "LAUNCHER_UPDATE_INFO=Build ist bereits aktuell ($(Get-ProjectVersion)) -- es wird nur gestartet."
}
else {
    # Keine Build-Server: MSBuild-Knoten, MSBuild-Server und der Compiler-Server (VBCSCompiler)
    # bleiben sonst nach dem Build minutenlang am Leben und halten die geerbte Ausgabe-Pipe des
    # Aufrufers offen. Das Skript ist dann laengst fertig, der Agent wartet aber bis in sein
    # Timeout. Doppelt abgesichert: Umgebungsvariablen UND Kommandozeilen-Schalter.
    $env:MSBUILDDISABLENODEREUSE = '1'
    $env:DOTNET_CLI_USE_MSBUILD_SERVER = '0'
    $env:UseSharedCompilation = 'false'
    $build = Start-Process -FilePath 'dotnet' -ArgumentList @(
        'build', $projectFile, '-c', 'Release',
        '-nodeReuse:false', '-p:UseSharedCompilation=false', '-p:UseRazorBuildServer=false'
    ) -WorkingDirectory $projectRoot -Wait -PassThru -NoNewWindow
    if ($build.ExitCode -ne 0) {
        throw "Der Release-Build ist fehlgeschlagen (Exit-Code $($build.ExitCode))."
    }
    if (-not (Test-Path -LiteralPath $launcherExe)) {
        throw "Die aktualisierte Launcher-Datei wurde nicht erzeugt: $launcherExe"
    }
}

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
    Write-Output "Hinweis: OpenLauncher.exe steht auf 'Als Administrator ausfuehren'. Dieses Skript startet sie bewusst ohne erhoehte Rechte, sonst bricht der Start mit Fehler 740 ab."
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
        throw "Der aktualisierte Launcher wurde über die geplante Aufgabe (ohne Admin-Rechte) nicht gestartet (LastTaskResult=$taskErgebnis)."
    }
    Write-Output 'Hinweis: Skript lief mit Admin-Rechten -- Launcher bewusst ohne Admin-Rechte gestartet (sonst tippen TVO/CVO nicht in die CLI).'
} elseif (Test-Path -LiteralPath $startHelfer) {
    . $startHelfer
    $newLauncher = Start-ProzessOhnePipe -StartInfo $launcherStart
} else {
    Write-Output "LAUNCHER_UPDATE_INFO=Starthelfer fehlt ($startHelfer) -- Start ohne Pipe-Schutz, der Aufruf kann erst mit dem Launcher enden."
    $newLauncher = [System.Diagnostics.Process]::Start($launcherStart)
}
Start-Sleep -Seconds 1
if ($newLauncher.HasExited) {
    throw 'Der aktualisierte Launcher wurde gestartet, aber sofort wieder beendet.'
}

Write-Output "LAUNCHER_UPDATE_STATUS=started VERSION=$(Get-ProjectVersion) PID=$($newLauncher.Id)"
exit 0
