# Gemeinsame Bausteine der Update-Skripte (OpenLauncher/update-launcher.ps1, rebuild-overlay.ps1): einen Commit statt der
# Arbeitskopie bauen und den fertigen Bau mit Rueckbau einspielen. Einbinden per Punkt-Aufruf.
#
# Warum: Im gemeinsamen Checkout liegen halbfertige Dateien paralleler Sitzungen. Der Bau der Arbeitskopie wurde davon rot
# oder nahm fremden, ungetesteten Code mit, und das Programm war da schon beendet (27.12.2026).

<#
.SYNOPSIS
    Packt $Pfade aus $Commit nach $Ziel aus. Wirft bei jedem Fehler.
#>
function Expand-GitCommit([string]$Repo, [string]$Commit, [string[]]$Pfade, [string]$Ziel) {
    if (Test-Path -LiteralPath $Ziel) { Remove-Item -LiteralPath $Ziel -Recurse -Force }
    New-Item -ItemType Directory -Path $Ziel -Force | Out-Null
    # In eine Datei statt durch eine Pipe: pwsh-Pipes verfaelschen Binaerdaten.
    $archiv = Join-Path $Ziel 'quelle.tar'
    git -C $Repo archive --format=tar -o $archiv $Commit -- @Pfade
    if ($LASTEXITCODE -ne 0) { throw "git archive endete mit Code $LASTEXITCODE." }
    # Das tar von Windows fest: aus Git Bash gestartet fuehrt PATH zu GNU tar, das "C:\..." als Rechnernamen liest.
    & (Join-Path $env:SystemRoot 'System32\tar.exe') -xf $archiv -C $Ziel
    if ($LASTEXITCODE -ne 0) { throw "tar endete mit Code $LASTEXITCODE." }
    Remove-Item -LiteralPath $archiv -Force
}

<#
.SYNOPSIS
    Ein Update je Programm zur Zeit: Zwei gleichzeitige spiegelten sonst denselben Ordner nach "$Ziel.alt", und keines kaeme zurueck.
    Rueckgabe: die Sperre (gilt, bis der Prozess endet oder ReleaseMutex), $null nach $Minuten ohne Freigabe.
#>
function Enter-Einspielsperre([string]$Name, [int]$Minuten = 5) {
    $sperre = [Threading.Mutex]::new($false, $Name)
    try {
        if ($sperre.WaitOne(0)) { return $sperre }
        Write-Host "Ein anderes Update desselben Programms laeuft noch, warte hoechstens $Minuten Minuten."
        if ($sperre.WaitOne([TimeSpan]::FromMinutes($Minuten))) { return $sperre }
    }
    catch [Threading.AbandonedMutexException] { return $sperre }   # der Vorgaenger wurde beendet, die Sperre gehoert jetzt uns
    $sperre.Dispose()
    return $null
}

<#
.SYNOPSIS
    Kopiert den fertigen Bau $Neu ueber $Ziel. Vorher sichert es $Ziel nach "$Ziel.alt"; scheitert das Kopieren, kommt die alte
    Fassung ganz zurueck. Rueckgabe: Ok, Zurueck (alte Fassung vollstaendig vorhanden), Detail.
.DESCRIPTION
    "$Ziel.alt" bleibt liegen, bis der Aufrufer den Start der neuen Fassung bestaetigt hat (Remove-Item oder Restore-Fassung).
    Dateien, die nur in $Ziel liegen (.env, watcher.log), bleiben.
#>
function Copy-MitRueckbau([string]$Neu, [string]$Ziel, [int]$Versuche = 5) {
    $gesichert = $false
    if (Test-Path -LiteralPath $Ziel) {
        robocopy $Ziel "$Ziel.alt" /MIR /R:2 /W:1 /NFL /NDL /NJH /NJS | Out-Null
        $gesichert = $LASTEXITCODE -lt 8
        # Ohne vollstaendige Sicherung nichts anfassen: die laufende Fassung ist dann noch ganz.
        if (-not $gesichert) { return @{ Ok = $false; Zurueck = $true; Detail = "Sicherung der bisherigen Fassung gescheitert (robocopy Code $LASTEXITCODE)" } }
    }
    robocopy $Neu $Ziel /E /R:$Versuche /W:1 /NFL /NDL /NJH /NJS | Out-Null
    $code = $LASTEXITCODE
    if ($code -lt 8) { return @{ Ok = $true; Zurueck = $false; Detail = '' } }
    $zurueck = $gesichert -and (Restore-Fassung -Ziel $Ziel)
    return @{ Ok = $false; Zurueck = $zurueck; Detail = "Kopieren gescheitert (robocopy Code $code)" }
}

<#
.SYNOPSIS
    Holt die von Copy-MitRueckbau gesicherte Fassung zurueck. $true = vollstaendig.
#>
function Restore-Fassung([string]$Ziel) {
    if (-not (Test-Path -LiteralPath "$Ziel.alt")) { return $false }
    robocopy "$Ziel.alt" $Ziel /MIR /R:10 /W:1 /NFL /NDL /NJH /NJS | Out-Null
    if ($LASTEXITCODE -ge 8) { return $false }
    Remove-Item -LiteralPath "$Ziel.alt" -Recurse -Force -ErrorAction SilentlyContinue
    return $true
}
