# Startet Fernsteuerungs-Dienst, Weiterleitung und Dialogwächter unsichtbar, falls sie nicht schon laufen. Die Aufgabe
# „JarvisFernsteuerung“ (einrichten.ps1) ruft das bei der Anmeldung und danach jede Minute auf; beide Teile
# erkennen einen zweiten Start selbst am belegten Port und beenden sich dann sofort.
# -NurDienst: Aufruf der Aufgabe „JarvisFernsteuerungErhoeht“ (einrichten.ps1 -Erhoeht), startet nur den Dienst, mit Adminrechten.
param([switch]$NurDienst)
$ErrorActionPreference = 'SilentlyContinue'
$ordner = $PSScriptRoot
$logdir = Join-Path $env:LOCALAPPDATA 'JarvisFernsteuerung'
New-Item -ItemType Directory -Force $logdir | Out-Null

function Lauscht([int]$port) { [bool](Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) }
# Start-Process überschreibt die Protokolle; das vorige als .alt.log aufheben, sonst ist die Absturzursache weg.
function Sichern([string[]]$namen) {
    foreach ($n in $namen) {
        $p = Join-Path $logdir "$n.log"
        if (Test-Path $p) { Move-Item $p (Join-Path $logdir "$n.alt.log") -Force }
    }
}

# Gibt es die erhöhte Aufgabe, startet nur sie den Dienst: Ohne Adminrechte verwirft Windows still jede Eingabe, sobald ein
# Programm mit Adminrechten vorn liegt (HWiNFO am Power-PC, 29.12.2026).
if ($NurDienst) {
    # Läuft er doch einmal ohne Adminrechte (dienst-rechte.txt: „<pid> ohne“), hier ablösen, sonst hielte er den Port bis zur Abmeldung.
    $besitzer = (Get-NetTCPConnection -State Listen -LocalPort 47801 | Select-Object -First 1).OwningProcess
    if ($besitzer -and (Get-Content (Join-Path $logdir 'dienst-rechte.txt') -Raw).Trim() -eq "$besitzer ohne") {
        Stop-Process -Id $besitzer -Force
        Start-Sleep -Milliseconds 500
    }
}
$starten = -not (Lauscht 47801)
if ($starten -and -not $NurDienst) {
    # Nur „gibt es nicht“ zählt als fehlend; scheitert die Abfrage anders, entscheidet der nächste Aufruf in einer Minute.
    try { $starten = (Get-ScheduledTask -TaskName 'JarvisFernsteuerungErhoeht' -ErrorAction Stop).State -eq 'Disabled' }
    catch { $starten = $_.CategoryInfo.Category -eq 'ObjectNotFound' }
}
if ($starten) {
    Sichern 'dienst', 'dienst.out'
    $py = (Get-Command pythonw.exe).Source
    Start-Process -FilePath $py -ArgumentList "`"$ordner\fernsteuerung.py`"" -WindowStyle Hidden `
        -RedirectStandardError (Join-Path $logdir 'dienst.log') -RedirectStandardOutput (Join-Path $logdir 'dienst.out.log')
}
if ($NurDienst) { return }
if (-not (Lauscht 47800)) {
    Sichern 'weiterleitung', 'weiterleitung.out'
    $node = Join-Path $env:ProgramFiles 'nodejs\node.exe'
    Start-Process -FilePath $node -ArgumentList "`"$ordner\weiterleitung.js`"" -WindowStyle Hidden `
        -RedirectStandardError (Join-Path $logdir 'weiterleitung.log') -RedirectStandardOutput (Join-Path $logdir 'weiterleitung.out.log')
}
# Dialogwächter (dialogwaechter.py): meldet wartende Bestätigungsdialoge an Jarvis. Eine Instanz je Sitzung (benannter Mutex):
# Läuft er schon, beendet sich der neue Start sofort; nach einer neuen Fassung (git pull) startet ihn dieser Aufruf binnen einer Minute neu.
$wpy = (Get-Command pythonw.exe).Source
# Protokoll schreibt er selbst nach %LOCALAPPDATA%\JarvisFernsteuerung\dialogwaechter.log.
if ($wpy) { Start-Process -FilePath $wpy -ArgumentList "`"$ordner\dialogwaechter.py`"" -WindowStyle Hidden }
