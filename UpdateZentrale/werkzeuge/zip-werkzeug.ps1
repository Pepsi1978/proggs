# zip-werkzeug.ps1 -- Update für Werkzeuge ohne winget-Paket und ohne Selbst-Update (Stand 27.12.2026, 17:21 Uhr)
#
# Gradle, Kotlin-Compiler und uv liegen als entpackte Archive unter %LOCALAPPDATA%\Programs\<Werkzeug>\<Version>.
# Dieses Skript lädt die neueste Fassung vom Hersteller, entpackt sie daneben und lässt die Verknüpfung
# "current" (Junction) darauf zeigen. Im Benutzer-PATH steht danach nur noch ...\current\..., ältere
# versionierte Einträge desselben Werkzeugs werden entfernt -- beim nächsten Update ändert sich am PATH nichts mehr.
# Die vorige Fassung bleibt liegen (Rückweg), noch ältere werden gelöscht.
#
# Liegt das Werkzeug woanders, muss genau diese Kopie erneuert werden: Eine zweite unter %LOCALAPPDATA% stünde im PATH dahinter,
# die Karte meldete „aktuell“, und das Terminal startete weiter die alte.
#   -Wurzel C:\Gradle   dieselbe Ordnerform (<Version>, current) unter einer anderen Wurzel; der PATH-Eintrag behält seinen Platz
#   -Bin ~\.local\bin   nur uv: die Programmdateien in diesem gemeinsam genutzten Ordner austauschen, PATH bleibt unberührt
#
# Aufruf: pwsh -NoProfile -File zip-werkzeug.ps1 -Werkzeug gradle|kotlin|uv [-Wurzel <Ordner> | -Bin <Ordner>]
# Statuszeile: ZIPWERKZEUG_STATUS=installed <version> | current <version> | failed <grund>
param(
    [Parameter(Mandatory)][ValidateSet('gradle', 'kotlin', 'uv')][string]$Werkzeug,
    [string]$Wurzel = '',
    [string]$Bin = ''
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$programme = Join-Path $env:LOCALAPPDATA 'Programs'
$kopf = @{ 'User-Agent' = 'UpdateZentrale' }

function Neueste {
    switch ($Werkzeug) {
        'gradle' {
            $j = Invoke-RestMethod 'https://services.gradle.org/versions/current' -Headers $kopf
            return @{ Version = $j.version; Url = $j.downloadUrl; Sha256 = [string]$j.checksum }
        }
        'kotlin' {
            $j = Invoke-RestMethod 'https://api.github.com/repos/JetBrains/kotlin/releases/latest' -Headers $kopf
            $v = $j.tag_name.TrimStart('v')
            $a = $j.assets | Where-Object { $_.name -eq "kotlin-compiler-$v.zip" } | Select-Object -First 1
            if (-not $a) { throw "Kein Archiv kotlin-compiler-$v.zip im Release." }
            return @{ Version = $v; Url = $a.browser_download_url; Sha256 = ([string]$a.digest -replace '^sha256:', '') }
        }
        'uv' {
            $j = Invoke-RestMethod 'https://api.github.com/repos/astral-sh/uv/releases/latest' -Headers $kopf
            $v = $j.tag_name.TrimStart('v')
            $a = $j.assets | Where-Object { $_.name -eq 'uv-x86_64-pc-windows-msvc.zip' } | Select-Object -First 1
            if (-not $a) { throw 'Kein Archiv uv-x86_64-pc-windows-msvc.zip im Release.' }
            return @{ Version = $v; Url = $a.browser_download_url; Sha256 = ([string]$a.digest -replace '^sha256:', '') }
        }
    }
}

# Pro Werkzeug: Wurzel, Ordnername einer Version, bin-Ordner darin, Programmdatei, Versionsabfrage.
# Muster: Gruppe 1 ist die Version -- "gradle --version" nennt auch Kotlin und Groovy, und Gradle selbst
# hat oft nur zwei Stellen ("9.7"). Ordnermuster: nur solche Ordner räumt das Skript je auf.
$cfg = switch ($Werkzeug) {
    'gradle' { @{ Wurzel = Join-Path $programme 'Gradle'; Ordner = { param($v) "gradle-$v" }; Bin = 'bin'; Exe = 'gradle.bat'; Args = @('--version')
                  Muster = '(?m)^Gradle (\d+\.\d+(?:\.\d+)?)'; OrdnerMuster = '^gradle-\d+\.\d+(\.\d+)?$' } }
    'kotlin' { @{ Wurzel = Join-Path $programme 'Kotlin'; Ordner = { param($v) "kotlinc-$v" }; Bin = 'kotlinc\bin'; Exe = 'kotlinc.bat'; Args = @('-version')
                  Muster = 'kotlinc-jvm (\d+\.\d+\.\d+)'; OrdnerMuster = '^kotlinc-\d+\.\d+\.\d+$' } }
    'uv'     { @{ Wurzel = Join-Path $programme 'uv'; Ordner = { param($v) "$v" }; Bin = '.'; Exe = 'uv.exe'; Args = @('--version')
                  Muster = '^uv (\d+\.\d+\.\d+)'; OrdnerMuster = '^\d+\.\d+\.\d+$' } }
}

if ($Wurzel) { $cfg.Wurzel = [IO.Path]::GetFullPath([Environment]::ExpandEnvironmentVariables($Wurzel)) }

function VersionVon([string]$binOrdner) {
    $exe = Join-Path $binOrdner $cfg.Exe
    if (-not (Test-Path -LiteralPath $exe)) { return '' }
    $text = (& $exe @($cfg.Args) 2>&1 | Out-String).Trim()
    if ($text -match $cfg.Muster) { return $Matches[1] }
    return ''
}

# Der neue Eintrag tritt an den Platz des ersten alten: Ans Ende gehängt, gewänne sonst eine andere Kopie weiter vorn.
function PfadListe([string[]]$alt, [string]$ziel, [string]$wurzel) {
    $gesetzt = $false
    foreach ($eintrag in $alt) {
        $e = [Environment]::ExpandEnvironmentVariables($eintrag).TrimEnd('\')
        if (-not $e.StartsWith($wurzel, [StringComparison]::OrdinalIgnoreCase)) { $eintrag; continue }
        if ($gesetzt) { continue }
        $gesetzt = $true
        if ($e -ieq $ziel) { $eintrag } else { $ziel }
    }
    if (-not $gesetzt) { $ziel }
}

# Den Benutzer-PATH roh aus der Registry lesen und als REG_EXPAND_SZ zurückschreiben: über
# [Environment]::SetEnvironmentVariable würden alle %VAR%-Einträge fest aufgelöst und der Typ zu REG_SZ.
function PfadAufCurrent {
    $ziel = [IO.Path]::GetFullPath((Join-Path (Join-Path $cfg.Wurzel 'current') $cfg.Bin)).TrimEnd('\')
    $wurzel = [IO.Path]::GetFullPath($cfg.Wurzel).TrimEnd('\') + '\'
    $schluessel = [Microsoft.Win32.Registry]::CurrentUser.OpenSubKey('Environment', $true)
    try {
        $roh = [string]$schluessel.GetValue('Path', '', [Microsoft.Win32.RegistryValueOptions]::DoNotExpandEnvironmentNames)
        $alt = @($roh -split ';' | Where-Object { $_ })
        $neu = @(PfadListe $alt $ziel $wurzel)
        if (($neu -join ';') -ne ($alt -join ';')) {
            $schluessel.SetValue('Path', ($neu -join ';'), [Microsoft.Win32.RegistryValueKind]::ExpandString)
            # Neue Fenster sollen den PATH sofort sehen: eine (leere) Benutzervariable löschen
            # verschickt WM_SETTINGCHANGE an alle Fenster.
            [Environment]::SetEnvironmentVariable('UPDATEZENTRALE_PATH_SIGNAL', $null, 'User')
            Write-Output "Benutzer-PATH: $ziel (ersetzt die versionierten Einträge unter $wurzel, %VAR%-Einträge unverändert)."
        }
    }
    finally { $schluessel.Dispose() }
}

# Welche Datei startet ein neues Terminal? Steht eine fremde Kopie weiter vorn im PATH, sagt das Skript es, statt still Erfolg zu melden.
function TerminalHinweis([string]$erwartet) {
    foreach ($bereich in 'Machine', 'User') {
        foreach ($ordner in ([string][Environment]::GetEnvironmentVariable('Path', $bereich) -split ';' | Where-Object { $_ })) {
            $datei = Join-Path $ordner.Trim('"') $cfg.Exe
            if (-not (Test-Path -LiteralPath $datei)) { continue }
            if ([IO.Path]::GetFullPath($datei) -ine [IO.Path]::GetFullPath((Join-Path $erwartet $cfg.Exe))) {
                Write-Output "Hinweis: Neue Terminalfenster starten eine andere Kopie, sie steht im PATH weiter vorn: $datei"
            }
            return
        }
    }
}

# Lädt das Archiv nach $tmp, prüft die Prüfsumme und liefert den Ordner in der Form von $cfg.
function PaketLaden($neu, [string]$tmp) {
    $zip = Join-Path $tmp 'paket.zip'
    Write-Host "Lade $($neu.Url)"
    Invoke-WebRequest $neu.Url -OutFile $zip -Headers $kopf
    if ($neu.Sha256 -and (Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash -ine $neu.Sha256.Trim()) {
        throw 'Die Prüfsumme des Archivs stimmt nicht mit der des Herstellers überein.'
    }
    $entpackt = Join-Path $tmp 'x'
    Expand-Archive -LiteralPath $zip -DestinationPath $entpackt
    # Gradle packt in gradle-<v>\, Kotlin in kotlinc\, uv flach -- auf die Ordnerform von $cfg bringen.
    if ($Werkzeug -eq 'gradle') { return Join-Path $entpackt "gradle-$($neu.Version)" }
    return $entpackt
}

function DateienZurueck($getauscht) {
    foreach ($g in $getauscht) { Move-Item -LiteralPath $g.Alt -Destination $g.Platz -Force -ErrorAction SilentlyContinue }
}

# Ersetzt in $ziel die Programmdateien, die es dort schon gibt. Eine laufende exe lässt sich umbenennen, aber nicht
# überschreiben. Scheitert eine, kommen alle zurück: uv.exe und uvx.exe müssen dieselbe Fassung sein.
function DateienTauschen([string]$von, [string]$ziel) {
    # Je Lauf ein eigener Name: Ein MCP-Server, der seit Tagen aus der vorletzten Fassung läuft, sperrt deren Sicherung noch.
    $endung = ".alt-$([Guid]::NewGuid().ToString('N').Substring(0, 8))"
    $getauscht = @()
    try {
        foreach ($datei in Get-ChildItem -LiteralPath $von -Filter '*.exe' | Where-Object { Test-Path -LiteralPath (Join-Path $ziel $_.Name) }) {
            $platz = Join-Path $ziel $datei.Name
            Move-Item -LiteralPath $platz -Destination "$platz$endung"
            $getauscht += @{ Platz = $platz; Alt = "$platz$endung" }
            Copy-Item -LiteralPath $datei.FullName -Destination $platz
        }
    }
    catch {
        DateienZurueck $getauscht
        throw
    }
    return $getauscht
}

$tmp = Join-Path ([IO.Path]::GetTempPath()) "zipwerkzeug-$Werkzeug-$([Guid]::NewGuid().ToString('N'))"
try {
    New-Item -ItemType Directory -Path $tmp | Out-Null
    $neu = Neueste
    if ($Bin) {
        if ($Werkzeug -ne 'uv') { throw '-Bin gibt es nur für uv.' }
        $ziel = [IO.Path]::GetFullPath([Environment]::ExpandEnvironmentVariables($Bin))
        $installiert = VersionVon $ziel
        Write-Output "Neueste Version: $($neu.Version) | vorhanden in ${ziel}: $(if ($installiert) { $installiert } else { '(keine)' })"
        if (-not $installiert) { throw "In $ziel liegt keine lauffähige $($cfg.Exe)." }
        if ($installiert -ne $neu.Version) {
            $quelle = PaketLaden $neu $tmp
            $geprueft = VersionVon $quelle
            if ($geprueft -ne $neu.Version) { throw "Die entpackte Fassung meldet '$geprueft' statt $($neu.Version)." }
            $getauscht = @(DateienTauschen $quelle $ziel)
            $aktiv = VersionVon $ziel
            if ($aktiv -ne $neu.Version) {
                DateienZurueck $getauscht
                throw "Nach dem Tausch meldet uv '$aktiv' statt $($neu.Version) -- die bisherige Fassung ist zurück."
            }
            # Auch ältere Sicherungen; was noch läuft, bleibt gesperrt liegen und geht beim nächsten Lauf.
            Get-ChildItem -LiteralPath $ziel -Filter 'uv*.exe.alt-*' | Remove-Item -Force -ErrorAction SilentlyContinue
        }
        TerminalHinweis $ziel
        Write-Output "ZIPWERKZEUG_STATUS=$(if ($installiert -eq $neu.Version) { 'current' } else { 'installed' }) $($neu.Version)"
        exit 0
    }
    $current = Join-Path $cfg.Wurzel 'current'
    $installiert = VersionVon (Join-Path $current $cfg.Bin)
    Write-Output "Neueste Version: $($neu.Version) | aktiv (current): $(if ($installiert) { $installiert } else { '(keine)' })"

    $zielOrdner = Join-Path $cfg.Wurzel (& $cfg.Ordner $neu.Version)
    if ($installiert -ne $neu.Version) {
        if (-not (Test-Path -LiteralPath (Join-Path (Join-Path $zielOrdner $cfg.Bin) $cfg.Exe))) {
            $quelle = PaketLaden $neu $tmp
            if (Test-Path -LiteralPath $zielOrdner) { Remove-Item -LiteralPath $zielOrdner -Recurse -Force }
            New-Item -ItemType Directory -Path $cfg.Wurzel -Force | Out-Null
            Move-Item -LiteralPath $quelle -Destination $zielOrdner
        }
        $geprueft = VersionVon (Join-Path $zielOrdner $cfg.Bin)
        if ($geprueft -ne $neu.Version) { throw "Die entpackte Fassung meldet '$geprueft' statt $($neu.Version)." }

        $vorher = if (Test-Path -LiteralPath $current) { [string]((Get-Item -LiteralPath $current).Target | Select-Object -First 1) } else { '' }
        if (Test-Path -LiteralPath $current) { (Get-Item -LiteralPath $current).Delete() }
        try { New-Item -ItemType Junction -Path $current -Target $zielOrdner | Out-Null }
        catch {
            if ($vorher) { New-Item -ItemType Junction -Path $current -Target $vorher | Out-Null }   # nie ins Leere zeigen lassen
            throw
        }
        Write-Output "current -> $zielOrdner"

        # Aufräumen: die eben aktive und die vorige Fassung bleiben, ältere gehen. Beim ersten Umstieg
        # (noch kein current) bleibt alles liegen -- die bisher genutzte Fassung ist der Rückweg.
        # Nur Ordner mit der Namensform einer Fassung werden angefasst, und erst umbenannt: klappt das
        # nicht (eine Shell oder ein Gradle-Daemon nutzt die Fassung noch), bleibt sie ganz stehen
        # statt halb gelöscht zu werden.
        if ($vorher) {
            $behalten = @([IO.Path]::GetFullPath($zielOrdner).TrimEnd('\'), [IO.Path]::GetFullPath($vorher).TrimEnd('\'))
            Get-ChildItem -LiteralPath $cfg.Wurzel -Directory |
                Where-Object { $_.Name -match $cfg.OrdnerMuster -and ($_.Attributes -band [IO.FileAttributes]::ReparsePoint) -eq 0 -and $behalten -notcontains $_.FullName.TrimEnd('\') } |
                ForEach-Object {
                    $alt = $_
                    $weg = "$($alt.FullName).weg-$([Guid]::NewGuid().ToString('N').Substring(0, 8))"
                    try {
                        Rename-Item -LiteralPath $alt.FullName -NewName (Split-Path -Leaf $weg) -ErrorAction Stop
                        Remove-Item -LiteralPath $weg -Recurse -Force -ErrorAction Stop
                        Write-Output "Alte Fassung $($alt.Name) entfernt."
                    }
                    catch { Write-Output "Alte Fassung $($alt.Name) bleibt (in Benutzung oder nicht löschbar): $($_.Exception.Message)" }
                }
        }
    }

    PfadAufCurrent
    $aktiv = VersionVon (Join-Path $current $cfg.Bin)
    if ($aktiv -ne $neu.Version) { throw "Nach dem Umschalten meldet current '$aktiv' statt $($neu.Version)." }
    TerminalHinweis (Join-Path $current $cfg.Bin)
    if ($installiert -eq $neu.Version) { Write-Output "ZIPWERKZEUG_STATUS=current $aktiv" } else { Write-Output "ZIPWERKZEUG_STATUS=installed $aktiv" }
    Write-Output 'Neue Terminalfenster finden die Fassung über ...\current; offene Fenster behalten ihren alten PATH.'
    exit 0
}
catch {
    Write-Output "ZIPWERKZEUG_STATUS=failed $($_.Exception.Message)"
    exit 1
}
finally { Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue }
