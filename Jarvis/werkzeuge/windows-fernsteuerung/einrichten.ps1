# Einmalig: richtet die Windows-Fernsteuerung ein. Aufgabe „JarvisFernsteuerung“ startet sie bei jeder Anmeldung
# unsichtbar in der Benutzersitzung (nur dort gibt es Bild und Eingaben) und prüft jede Minute, ob sie noch läuft.
# Ohne Administratorrechte, nur der Treiber für den virtuellen Bildschirm fragt einmal per UAC. Mehrfach ausführbar.
# Token: derselbe wie am Mac, liegt in ~/SK/Jarvis/fernsteuerung-token.txt (fehlt er, vom Handy holen:
#   adb -s <IP>:5555 shell "run-as de.frank.jarvis cat files/fernsteuerung-token.txt" > ~/SK/Jarvis/fernsteuerung-token.txt)
# -Erhoeht (Power-PC): Der Dienst läuft zusätzlich über die Aufgabe „JarvisFernsteuerungErhoeht“ mit Adminrechten (eine UAC-Abfrage).
#   Nur so kommen Maus und Tastatur auch an, wenn ein Programm mit Adminrechten vorn liegt (HWiNFO, Task-Manager, Installer).
#   Weiterleitung und Dialogwächter bleiben ohne Adminrechte. Zurück (als Admin): Unregister-ScheduledTask JarvisFernsteuerungErhoeht
#   und den Prozess auf Port 47801 beenden; die normale Aufgabe übernimmt binnen einer Minute.
#   Nur für Rechner, deren UAC ohnehin still erhöht (ConsentPromptBehaviorAdmin=0): Der Code liegt im Repo-Ordner, den jedes
#   Programm des Benutzers ändern kann; bei fragender UAC wäre die Aufgabe ein Weg daran vorbei.
param([switch]$Erhoeht)
$ErrorActionPreference = 'Stop'
$admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if ($Erhoeht -and (Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Policies\System').ConsentPromptBehaviorAdmin -ne 0) {
    throw 'Dieser Rechner fragt bei Adminrechten nach; -Erhoeht würde das umgehen und wird hier nicht eingerichtet.'
}
$token = Join-Path $HOME 'SK\Jarvis\fernsteuerung-token.txt'
if (-not (Test-Path $token)) { throw "Token fehlt: $token" }
# Virtueller Bildschirm für den zugeklappten Laptop (virtueller_bildschirm.py): Parsec-Treiber, einmalig mit Adminrechten.
# Nur dieser Teil braucht Adminrechte; scheitert er (UAC abgelehnt), läuft die Fernsteuerung trotzdem, nur ohne diesen Notweg.
if (-not (Get-PnpDevice -FriendlyName 'Parsec Virtual Display Adapter' -ErrorAction SilentlyContinue)) {
    try {
        $p = Start-Process winget -Verb RunAs -Wait -PassThru -WindowStyle Hidden -ArgumentList 'install --id Parsec.ParsecVDD -e --silent --accept-package-agreements --accept-source-agreements --disable-interactivity'
        if ($p.ExitCode -ne 0) { Write-Warning "Parsec-Treiber: winget meldet $($p.ExitCode)" }
    } catch { Write-Warning "Parsec-Treiber nicht installiert: $($_.Exception.Message)" }
}
$skript = Join-Path $PSScriptRoot 'starten.ps1'
$pwsh = (Get-Command pwsh.exe -ErrorAction SilentlyContinue).Source
if (-not $pwsh) { $pwsh = (Get-Command powershell.exe).Source }
# conhost --headless: kein aufblitzendes Konsolenfenster beim Wächter-Start jede Minute (wie JarvisPcBruecke).
$conhost = Join-Path $env:SystemRoot 'System32\conhost.exe'
$aktion = New-ScheduledTaskAction -Execute $conhost -Argument "--headless `"$pwsh`" -NoProfile -ExecutionPolicy Bypass -File `"$skript`""
$anmeldung = New-ScheduledTaskTrigger -AtLogOn -User "$env:USERDOMAIN\$env:USERNAME"
$waechter = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(1) -RepetitionInterval (New-TimeSpan -Minutes 1)
$einstellungen = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable `
    -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew
$haupt = New-ScheduledTaskPrincipal -UserId "$env:USERDOMAIN\$env:USERNAME" -LogonType Interactive -RunLevel Limited
# Nicht im erhöhten Zweitlauf: Eine als Administrator angelegte Aufgabe dürfte der normale Benutzer später nicht mehr ändern.
if (-not ($Erhoeht -and $admin -and (Get-ScheduledTask -TaskName 'JarvisFernsteuerung' -ErrorAction SilentlyContinue))) {
    Register-ScheduledTask -TaskName 'JarvisFernsteuerung' -Action $aktion -Trigger @($anmeldung, $waechter) -Settings $einstellungen -Principal $haupt -Force | Out-Null
}
if ($Erhoeht) {
    if (-not $admin) {
        $p = Start-Process $pwsh -Verb RunAs -Wait -PassThru -WindowStyle Hidden -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" -Erhoeht"
        if ($p.ExitCode -ne 0) { throw "Erhöhte Aufgabe nicht eingerichtet (Code $($p.ExitCode))" }
        return
    }
    $aktionDienst = New-ScheduledTaskAction -Execute $conhost -Argument "--headless `"$pwsh`" -NoProfile -ExecutionPolicy Bypass -File `"$skript`" -NurDienst"
    $hauptDienst = New-ScheduledTaskPrincipal -UserId "$env:USERDOMAIN\$env:USERNAME" -LogonType Interactive -RunLevel Highest
    Register-ScheduledTask -TaskName 'JarvisFernsteuerungErhoeht' -Action $aktionDienst -Trigger @($anmeldung, $waechter) -Settings $einstellungen -Principal $hauptDienst -Force | Out-Null
    # Der bisherige Dienst ohne Adminrechte gibt den Port frei, die neue Aufgabe übernimmt ihn sofort.
    Get-NetTCPConnection -State Listen -LocalPort 47801 -ErrorAction SilentlyContinue | ForEach-Object { Stop-Process -Id $_.OwningProcess -Force }
    Start-ScheduledTask -TaskName 'JarvisFernsteuerungErhoeht'
}
Start-ScheduledTask -TaskName 'JarvisFernsteuerung'
Write-Output 'JarvisFernsteuerung eingerichtet und gestartet. Protokoll: %LOCALAPPDATA%\JarvisFernsteuerung\'
