# Jarvis Windows (HP, Power-PC): Wecker. Fragt beim Relay /pc/hp-befehl (Power-PC: /pc/power-befehl) ab und startet die App, wenn das Handy es verlangt oder Post für sie hat.
# Gegenstück zum Faden für /pc/mac-befehl in der Mac-Brücke. Solange dieses Skript fragt, gilt der HP beim Relay als verbunden.
# Start: Aufgabenplanung „JarvisWindowsWecker“ bei der Anmeldung (publish.ps1). Zugang aus ~/SK/Jarvis/relay.properties. Protokoll: %LOCALAPPDATA%\JarvisWindows\wecker.log
$ErrorActionPreference = 'Continue'
$ordner = Join-Path $env:LOCALAPPDATA 'JarvisWindows'
New-Item -ItemType Directory -Force $ordner | Out-Null
# Identität aus geraet.json neben dem Skript (publish.ps1 -Geraet power schreibt sie). Fehlt sie: HP wie bisher.
$geraet = 'hp'
$geraetDatei = Join-Path $PSScriptRoot 'geraet.json'
if (Test-Path -LiteralPath $geraetDatei) {
    try { $g = "$((Get-Content -Raw -Encoding utf8 -LiteralPath $geraetDatei | ConvertFrom-Json).geraet)".Trim().ToLowerInvariant(); if ($g -in 'power', 'strix') { $geraet = $g } } catch {}
}
$protokoll = Join-Path $ordner ($(if ($geraet -eq 'hp') { 'wecker.log' } else { "wecker-$geraet.log" }))
# Läuft aus dem Installationsordner (publish.ps1 kopiert es dorthin): So ändert kein git pull ein laufendes Skript.
$exe = Join-Path $PSScriptRoot 'JarvisWindows.exe'
$marke = Join-Path $ordner ('installiert-gerade' + $(if ($geraet -eq 'hp') { '' } else { "-$geraet" }))

function Schreib([string]$t) {
    try {
        if ((Test-Path $protokoll) -and (Get-Item $protokoll).Length -gt 1MB) { Remove-Item $protokoll -Force }
        Add-Content -Path $protokoll -Value ("{0:dd.MM.yyyy HH:mm:ss} {1}" -f (Get-Date), $t) -Encoding utf8
    } catch {}
}

# Während publish.ps1 kopiert, nicht starten: Die App sperrte sonst ihre Dateien. Der Relay meldet eine liegende Frage bald erneut.
function Wird-Installiert {
    return (Test-Path $marke) -and ((Get-Date) - (Get-Item $marke).LastWriteTime).TotalMinutes -lt 10
}

function Starte-App([bool]$vorn) {
    for ($versuch = 1; $versuch -le 3; $versuch++) {
        try {
            if ($vorn) { Start-Process -FilePath $exe } else { Start-Process -FilePath $exe -ArgumentList '--hintergrund' }
            return
        } catch {
            Schreib "Start gescheitert (Versuch $versuch): $($_.Exception.Message)"
            Start-Sleep -Seconds 2
        }
    }
}

function Lies-Zugang {
    $werte = @{}
    foreach ($z in Get-Content (Join-Path $env:USERPROFILE 'SK\Jarvis\relay.properties')) {
        if ($z -match '^\s*([^#=\s]+)\s*=\s*(.+?)\s*$') { $werte[$Matches[1]] = $Matches[2] }
    }
    return $werte
}

# Einer zur Zeit: Die Aufgabe startet jede Minute neu, falls er nicht mehr läuft.
$sperre = [System.Threading.Mutex]::new($false, $(switch ($geraet) { 'power' { 'Local\JarvisWindowsWeckerPower' } 'strix' { 'Local\JarvisWindowsWeckerStrix' } default { 'Local\JarvisWindowsWecker' } }))
try { if (-not $sperre.WaitOne(0)) { exit 0 } } catch [System.Threading.AbandonedMutexException] { }

# Über curl.exe wie die Brücke: Invoke-WebRequest hängt auf Netzen ohne IPv6-Weiterleitung bis zum Zeitlimit, und der HP gälte als nicht verbunden
# (bugs/desktop/dotnet-httpclient-ipv6-haenger.md). Nur -4 reicht nicht: Ein filternder WLAN-Resolver beantwortet reine A-Abfragen mit toten
# Sperradressen (bugs/desktop/jarvis-relay-dns-sperradresse.md). Netzwege wie in der Brücke: -4, ohne Familie, Adresse per DNS-over-HTTPS;
# der zuletzt erfolgreiche bleibt, gewechselt wird nur, wenn der Verbindungsaufbau scheitert.
$curl = Join-Path $env:SystemRoot 'System32\curl.exe'
$netzModus = 0
$dohAdresse = $null

function Doh-Adresse([string]$name) {
    foreach ($server in '1.1.1.1', '1.0.0.1') {
        try {
            $json = & $curl -s --max-time 5 -H 'accept: application/dns-json' "https://$server/dns-query?name=$name&type=A" 2>$null
            $a = @(("$json" | ConvertFrom-Json).Answer | Where-Object { $_.type -eq 1 -and "$($_.data)" -match '^\d{1,3}(\.\d{1,3}){3}$' })
            if ($a.Count -gt 0) { return "$($a[0].data)" }
        } catch { }
    }
    return $null
}

function Netz-Argumente([string]$name) {
    switch ($script:netzModus) {
        0 { return @('-4') }
        1 { return @() }
        default {
            if (-not $script:dohAdresse) { $script:dohAdresse = Doh-Adresse $name }
            if ($script:dohAdresse) { return @('--resolve', "$($name):443:$($script:dohAdresse)") }
            return @('-4')
        }
    }
}

# Eine Abfrage; scheitert der Verbindungsaufbau, sofort der nächste Netzweg (höchstens jeder einmal).
function Frage-Relay($z) {
    for ($weg = 0; $weg -lt 3; $weg++) {
        Remove-Item -LiteralPath $antwortDatei -ErrorAction SilentlyContinue
        $code = & $curl @(Netz-Argumente $z.host) -s -S --connect-timeout 8 --max-time 40 -H "@$kopfDatei" -o $antwortDatei -w '%{http_code}' "https://$($z.host)/pc/$geraet-befehl" 2>&1
        $exit = $LASTEXITCODE
        if ($exit -eq 0) {
            if ($weg -gt 0) { Schreib "Netzweg $($script:netzModus) trägt (0 = -4, 1 = ohne Familie, 2 = DNS-over-HTTPS)" }
            return "$code".Trim()
        }
        # Aufbau gescheitert (6, 7, 28 beim Verbinden) oder TLS falsch (35, 51, 58, 60: etwa eine Sperrseite mit eigenem Zertifikat).
        $aufbau = $exit -in 6, 7, 35, 51, 58, 60 -or ($exit -eq 28 -and "$code" -match 'Failed to connect|Connection timed out|Resolving timed out|Could not resolve')
        if (-not $aufbau) { break }
        $script:netzModus = ($script:netzModus + 1) % 3
        if ($script:netzModus -eq 2) { $script:dohAdresse = $null }
    }
    return '000'
}
$zusatz = $(if ($geraet -eq 'hp') { '' } else { "-$geraet" })
$antwortDatei = Join-Path $ordner "wecker-antwort$zusatz.json"
$kopfDatei = Join-Path $ordner "wecker-kopf$zusatz.txt"
$kopfToken = $null
$kopfRechte = $false

# Wie Schreib-Kopf der Brücke: zuerst leer anlegen, Rechte auf den eigenen Benutzer einschränken, erst dann den Token hineinschreiben.
function Schreib-Kopf([string]$token) {
    if ($script:kopfToken -eq $token -and (Test-Path -LiteralPath $kopfDatei)) { return }
    if (-not (Test-Path -LiteralPath $kopfDatei)) {
        [System.IO.File]::WriteAllText($kopfDatei, '', [System.Text.UTF8Encoding]::new($false))
        $script:kopfRechte = $false
    }
    if (-not $script:kopfRechte) {
        & icacls.exe $kopfDatei /inheritance:r /grant:r "$($env:USERNAME):(R,W,D)" | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Rechte der Kopfzeilen-Datei ließen sich nicht einschränken.' }
        $script:kopfRechte = $true
    }
    [System.IO.File]::WriteAllText($kopfDatei, "X-Jarvis-Token: $token`n", [System.Text.UTF8Encoding]::new($false))
    $script:kopfToken = $token
}

Schreib "Wecker gestartet ($geraet)"
$pause = 2
while ($true) {
    try {
        $z = Lies-Zugang
        # Der Token steht in einer Datei, nicht in der Befehlszeile: Die kann jedes Programm lesen.
        Schreib-Kopf $z.token
        $code = Frage-Relay $z
        if ($code -eq '204') { $pause = 2; continue }
        if ($code -ne '200') { throw "HTTP $code" }
        $pause = 2
        $befehl = Get-Content -Raw -Encoding utf8 -LiteralPath $antwortDatei | ConvertFrom-Json
        if ($befehl.befehl -eq 'jarvis_starten') {
            Schreib "Start angefordert, vorn=$($befehl.vorn)"
            # Die App ist Einzelinstanz: Läuft sie schon, holt der zweite Start nur das Fenster nach vorn.
            if (Wird-Installiert) { Schreib 'Wird gerade installiert, kein Start.' } else { Starte-App ([bool]$befehl.vorn) }
        }
    } catch {
        Schreib "Fehler: $($_.Exception.Message)"
        Start-Sleep -Seconds $pause
        $pause = [Math]::Min($pause * 2, 30)
    }
}
