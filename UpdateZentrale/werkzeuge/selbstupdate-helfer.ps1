# selbstupdate-helfer.ps1 -- abgekoppelter Teil des Selbst-Updates (Stand 23.10.2026)
#
# Gestartet von update-zentrale.ps1, nachdem der neue Build im Zwischenordner liegt. Der Helfer muss
# warten, bis keine UpdateZentrale mehr laeuft (die laufende exe ist gesperrt), kopiert dann den Build
# nach bin\Release und startet ihn.
#
# Kam das Update aus der App, uebergibt sie ihre Prozessnummer (-AppPid): sie schreibt ihr Protokoll
# fertig und beendet sich danach SELBST -- der Helfer wartet nur auf das Ende genau dieses Prozesses.
# Keine Marker-Dateien, die liegenbleiben koennten, keine feste Wartezeit. Kam es von aussen
# (-AppPid 0), schliesst der Helfer nach einer Sekunde jede laufende UpdateZentrale selbst.
# Jeder Schritt steht in -Log.
param(
    [Parameter(Mandatory)][string]$Zwischen,
    [Parameter(Mandatory)][string]$Ziel,
    [Parameter(Mandatory)][string]$Exe,
    [Parameter(Mandatory)][string]$Log,
    [int]$AppPid = 0,
    [string]$QuellCommit = '',
    # Nur fuer die Tests: ein anderer Prozessname, damit sie nie die laufende Zentrale schliessen, und weniger Versuche.
    [string]$Prozess = 'UpdateZentrale',
    [int]$Versuche = 5
)

function L([string]$Text) {
    try { Add-Content -LiteralPath $Log -Value ((Get-Date -Format 'dd.MM.yyyy HH:mm:ss') + '  ' + $Text) -Encoding utf8 } catch { }
}

L ("Helfer gestartet (PID $PID, App-PID $AppPid).")
$start = Get-Date
# Zwei Selbst-Updates kurz hintereinander: der zweite Helfer wartet, bis der erste kopiert und gestartet hat.
$sperre = [Threading.Mutex]::new($false, "Local\$Prozess-Selbstupdate")
try { $null = $sperre.WaitOne([TimeSpan]::FromMinutes(3)) } catch [Threading.AbandonedMutexException] { }

if ($AppPid -gt 0 -and (Get-Process -Id $AppPid -ErrorAction SilentlyContinue)) {
    L 'Update kam aus der App: warte, bis sie ihr Protokoll geschrieben und sich selbst beendet hat (hoechstens 60 s).'
    Wait-Process -Id $AppPid -Timeout 60 -ErrorAction SilentlyContinue
    L ('App ' + $(if (Get-Process -Id $AppPid -ErrorAction SilentlyContinue) { 'nach 60 s noch offen' } else { 'beendet nach ' + [int]((Get-Date) - $start).TotalSeconds + ' s' }) + '.')
}
else {
    Start-Sleep -Seconds 1
}

# Was jetzt noch laeuft (Start von aussen, eine zweite Instanz, eine haengende App), wird geschlossen.
$laufend = @(Get-Process $Prozess -ErrorAction SilentlyContinue)
if ($laufend.Count -gt 0) {
    L ('Schliesse ' + $laufend.Count + ' laufende UpdateZentrale.')
    $laufend | ForEach-Object { $null = $_.CloseMainWindow() }
    for ($i = 0; $i -lt 60 -and (Get-Process $Prozess -ErrorAction SilentlyContinue); $i++) { Start-Sleep -Milliseconds 500 }
    if (Get-Process $Prozess -ErrorAction SilentlyContinue) {
        L 'Nach 30 s noch offen - wird beendet.'
        Get-Process $Prozess -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
    }
}

# Ein gerade beendeter Prozess haelt seine Dateien oft noch einen Moment (Virenscanner, Entladen).
Start-Sleep -Seconds 1
# Erst die laufende Fassung sichern: Bricht das Kopieren an einer gesperrten dll ab, lagen sonst neue exe und alte dll
# nebeneinander, und die Karte hielt diese Mischung fuer die neue Fassung (27.12.2026 nachgestellt).
$alt = "$Ziel.alt"
robocopy $Ziel $alt /MIR /R:2 /W:1 /NFL /NDL /NJH /NJS | Out-Null
$gesichert = $LASTEXITCODE -lt 8
if (-not $gesichert) { L "Sicherung der bisherigen Fassung unvollstaendig (robocopy Code $LASTEXITCODE)." }
# /R:5 /W:1 statt robocopys Vorgabe (1 Million Versuche je 30 s): eine Sperre kostet so Sekunden, nicht Stunden.
robocopy $Zwischen $Ziel /E /R:$Versuche /W:1 /NFL /NDL /NJH /NJS | Out-Null
$code = $LASTEXITCODE
if ($code -ge 8) {
    $zurueck = $false
    if ($gesichert) {
        robocopy $alt $Ziel /MIR /R:20 /W:1 /NFL /NDL /NJH /NJS | Out-Null
        $zurueck = $LASTEXITCODE -lt 8
    }
    L ("FEHLER: Kopieren fehlgeschlagen (robocopy Code $code) - " + $(if ($zurueck) { 'die bisherige Fassung ist vollstaendig zurueck' } else { 'die bisherige Fassung ist NICHT vollstaendig zurueck, das naechste Update baut neu' }) + ' und wird wieder gestartet.')
    # Unbekannter Mischstand: ohne den gemerkten Commit zaehlt die App wieder ab HEAD und bietet das Update an.
    if (-not $zurueck) { Remove-Item -LiteralPath (Join-Path $Ziel 'quelle-commit.txt') -Force -ErrorAction SilentlyContinue }
    Start-Process -FilePath $Exe
    L ('Bisherige Fassung wieder gestartet: ' + (Get-Item -LiteralPath $Exe).VersionInfo.FileVersion)
    exit 1
}

L "Kopiert (robocopy Code $code)."
Remove-Item -LiteralPath $alt, $Zwischen -Recurse -Force -ErrorAction SilentlyContinue
# Erst nach erfolgreichem Kopieren: der gebaute Commit, ab dem die App neue Commits zaehlt (update-zentrale.ps1 -Quelle).
$commitDatei = Join-Path $Ziel 'quelle-commit.txt'
try {
    if ($QuellCommit -match '^[0-9a-fA-F]{40}$') { [IO.File]::WriteAllText($commitDatei, $QuellCommit); L "Gebauter Commit: $QuellCommit" }
    elseif (Test-Path -LiteralPath $commitDatei) { Remove-Item -LiteralPath $commitDatei -Force; L 'Ohne Abzug gebaut: quelle-commit.txt entfernt.' }
} catch { L ('quelle-commit.txt nicht geschrieben: ' + $_) }
Start-Process -FilePath $Exe
L ('Neue Fassung gestartet: ' + (Get-Item -LiteralPath $Exe).VersionInfo.FileVersion + ' (' + [int]((Get-Date) - $start).TotalSeconds + ' s nach dem Helferstart).')
