# apk-update.ps1 - baut die Update-APK eines Android-Projekts und legt sie mit update.json
# in den Google-Drive-Ordner "Meine Ablage\Dokumente\Updates\<Projekt>".
# Die Handy-App UpdateStation liest update.json und vergleicht versionCode + Signatur.
#
# Aufruf: pwsh -File apk-update.ps1 -Projekt FisetinBegleiter [-OhneBuild]
# Ausgabe-Zeilen mit Präfix APK_UPDATE_ sind für den Skill maschinenlesbar.
# Exit 0 = veröffentlicht (ok), schon veröffentlicht (already-current), Upload im Hintergrund gestartet (gestartet)
# oder schon laufend (laeuft), bei den beiden letzten ist noch nichts bestätigt; oder Upload per projekte.json ausgesetzt (ausgesetzt). 1 = Fehler, 2 = Versionslog vorbereitet, erst committen.
#
# update.json ist der Veröffentlichungspunkt: Sie kommt erst in den Drive-Ordner, wenn Drive den Upload
# der APK bestätigt hat. Google Drive für Desktop bricht große Uploads teils ab und löscht die APK danach
# lokal (bugs/werkzeuge/google-drive-desktop-abgebrochene-uploads.md).
#
# Prüfen und reparieren ohne Build: pwsh -File apk-update.ps1 -Projekt <Projekt oder Alle> -Reparieren
#
# Am Mac wartet die Sitzung nicht auf Google Drive: Das Skript baut und prüft, übergibt das Ablegen und das Warten auf den
# Upload-Beleg an einen eigenständigen Prozess und endet mit APK_UPDATE_STATUS=gestartet. Der Prozess überlebt das Schließen
# der Sitzung, aber keinen Neustart des Macs (Protokoll: ~/Library/Logs/apk-update/<Projekt>.log). Ein neuer Lauf mit geändertem
# Stand baut und prüft zuerst, bricht erst danach einen noch laufenden Upload ab und ersetzt ihn; bei unverändertem Stand meldet er
# APK_UPDATE_STATUS=laeuft, außer -UploadErsetzen erzwingt den Neubeginn. -Vordergrund wartet wie früher. Einen gescheiterten
# Upload meldet der nächste Lauf als APK_UPDATE_WARNUNG.

param(
    [Parameter(Mandatory = $true)][string]$Projekt,
    [switch]$OhneBuild,
    # Nur für Tests: andere Wurzeln statt ~/proggs und des Drive-Ordners, kein Handy abfragen.
    # Leer = Vorgabe je System (Windows: %USERPROFILE%, macOS: $HOME und der Drive-Ordner unter ~/Library/CloudStorage).
    [string]$ProggsWurzel = '',
    [string]$UpdatesWurzel = '',
    [switch]$OhneGeraet,
    # Ohne Build: Vergleicht update.json mit der APK und holt abgebrochene Uploads aus dem Drive-Speicher zurück.
    [switch]$Reparieren,
    # Höchste Wartezeit je Datei auf den Upload-Beleg von Google Drive.
    [int]$UploadFristMinuten = 45,
    # Bis zum Upload-Beleg warten, statt den Upload im Hintergrund weiterlaufen zu lassen.
    [switch]$Vordergrund,
    # Einen hängenden Upload auch bei unverändertem Stand ersetzen.
    [switch]$UploadErsetzen,
    # Nur der GitHub-Bau: Er lädt über GitHubs Leitung hoch und ist der einzige Weg von Cloud-Sitzungen aufs Handy, driveUploadAusgesetzt gilt für ihn nicht.
    [switch]$CloudBau,
    # Einmalige Veröffentlichung im Notfall, obwohl driveUploadAusgesetzt gesetzt ist.
    [switch]$TrotzAussetzung,
    # Nur intern: Der eigenständige Upload-Prozess bekommt hier seine Auftragsdatei.
    [string]$UploadAuftrag = ''
)

$ErrorActionPreference = 'Stop'
$utf8 = New-Object System.Text.UTF8Encoding($false)

$script:aufraeumen = [System.Collections.Generic.List[string]]::new()
$script:sperre = $null
function Aufraeumen {
    foreach ($f in $script:aufraeumen) { Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue }
    if ($script:sperre) { $script:sperre.Dispose(); $script:sperre = $null }
}
function Fehler([string]$text) {
    # Im Hintergrund liest das niemand: Der nächste Lauf für dieses Projekt meldet es.
    if ($UploadAuftrag) { try { [IO.File]::WriteAllText((Join-Path $HOME "Library/Logs/apk-update/$Projekt.fehler"), "$(Get-Date -Format 'dd.MM.yyyy HH:mm'): $text", [Text.UTF8Encoding]::new($false)) } catch { } }
    Aufraeumen
    Write-Host "APK_UPDATE_STATUS=fehler"
    Write-Host "APK_UPDATE_FEHLER=$text"
    exit 1
}
# Jeder unerwartete Fehler (Datei-, Git-, JSON-Operationen; ErrorActionPreference=Stop) endet
# maschinenlesbar mit genau einer Statuszeile und gibt Sperre und Temp-Dateien frei.
trap {
    Fehler "Unerwarteter Fehler: $($_.Exception.Message) (Zeile $($_.InvocationInfo.ScriptLineNumber))"
}

$skillDir   = Split-Path -Parent $PSScriptRoot
# Linux/macOS kennen kein USERPROFILE: dort liegen proggs und SK unter $HOME.
$heim = if ($env:USERPROFILE) { $env:USERPROFILE } else { $HOME }
if (-not $ProggsWurzel) { $ProggsWurzel = Join-Path $heim 'proggs' }
if (-not $UpdatesWurzel) {
    if ($IsMacOS) {
        # Google Drive für den Desktop legt „Meine Ablage“ unter ~/Library/CloudStorage/GoogleDrive-<Konto> ab.
        $UpdatesWurzel = Get-ChildItem (Join-Path $HOME 'Library/CloudStorage') -Directory -Filter 'GoogleDrive-*' -ErrorAction SilentlyContinue |
            ForEach-Object { Join-Path $_.FullName 'Meine Ablage/Dokumente/Updates' } | Where-Object { Test-Path $_ -PathType Container } | Select-Object -First 1
        if (-not $UpdatesWurzel) { Fehler "Drive-Ordner 'Meine Ablage/Dokumente/Updates' unter ~/Library/CloudStorage nicht gefunden (Google Drive für den Desktop angemeldet?)." }
    } else { $UpdatesWurzel = Join-Path $heim 'Meine Ablage\Dokumente\Updates' }
}
$proggs     = [IO.Path]::GetFullPath($ProggsWurzel).TrimEnd('\')
$updatesDir = [IO.Path]::GetFullPath($UpdatesWurzel).TrimEnd('\')
# Linux (GitHub-Rechner des Cloud-Baus) kennt kein USERPROFILE: dort liegt SK unter $HOME (= Javas user.home).
# Die Bedingung prüft Linux/macOS, damit Windows (auch ohne $IsWindows) genau den bisherigen Weg nimmt.
$aufUnix    = [bool]($IsLinux -or $IsMacOS)
$keystore   = if ($aufUnix) { Join-Path $HOME 'SK/Android/debug-shared.keystore' } else { Join-Path $env:USERPROFILE 'SK\Android\debug-shared.keystore' }

# --- Upload-Beleg von Google Drive für Desktop ----------------------------------------------
$script:uploadPruefer = $null
function Upload-Pruefer {
    if ($script:uploadPruefer) { return $script:uploadPruefer }
    $quelle = Join-Path $PSScriptRoot 'upload-status.swift'
    $kennung = (Get-FileHash $quelle -Algorithm SHA256).Hash.Substring(0, 12).ToLower()
    $programm = Join-Path ([IO.Path]::GetTempPath()) "apk-update-upload-status-$kennung"
    if (-not (Test-Path $programm)) {
        # Ohne Xcode-Lizenz scheitert swiftc über Xcode.app, die Command Line Tools genügen hier.
        $alterEntwicklerPfad = $env:DEVELOPER_DIR
        if (Test-Path '/Library/Developer/CommandLineTools') { $env:DEVELOPER_DIR = '/Library/Developer/CommandLineTools' }
        $ausgabe = & swiftc -O -o "$programm.$PID" $quelle 2>&1
        $code = $LASTEXITCODE
        $env:DEVELOPER_DIR = $alterEntwicklerPfad
        if ($code -ne 0) { throw "Upload-Prüfer ließ sich nicht bauen, ohne Upload-Beleg wird nicht veröffentlicht: $($ausgabe -join ' ')" }
        [IO.File]::Move("$programm.$PID", $programm, $true)
    }
    $script:uploadPruefer = $programm
    return $programm
}
function Upload-Status([string]$pfad) {
    $zeile = & (Upload-Pruefer) $pfad 2>$null | Select-Object -First 1
    $t = "$zeile".Split('|', 6)
    if ($t.Count -ne 6) { throw "Upload-Prüfer lieferte keine lesbare Antwort für $pfad." }
    [pscustomobject]@{ vorhanden = $t[0] -eq '1'; cloud = $t[1] -eq '1'; hochgeladen = $t[2] -eq '1'; laedt = $t[3] -eq '1'; lokal = $t[4] -eq '1'; fehler = $t[5] }
}
# Prüfbar ist der Upload nur unter macOS in einem Ordner des Dateianbieters. Cloud-Bau: rclone lädt danach synchron hoch.
function Upload-Pruefbar([string]$ordner) { $IsMacOS -and $ordner -like (Join-Path $HOME 'Library/CloudStorage/*') }
# Legt die Datei atomar in den Ordner; die Quelle bleibt für einen erneuten Versuch erhalten.
function Lege-Ab([string]$quelle, [string]$ziel) {
    # Die Kopie liegt im Temp-Ordner: Die Quelle kann in Drives privatem Speicher liegen.
    New-Item -ItemType Directory -Force -Path $sperrDir | Out-Null
    $kopie = Join-Path $sperrDir "$($Projekt.ToLowerInvariant()).job-$([guid]::NewGuid().ToString('N')).ablage"
    $script:aufraeumen.Add($kopie)
    Copy-Item -LiteralPath $quelle -Destination $kopie -Force
    [IO.File]::Move($kopie, $ziel, $true)
}
# Wartet, bis Drive die Datei bestätigt. Rückgabe: $null = hochgeladen, sonst der Grund.
# Mit $quelle wurde die Datei gerade abgelegt: Löscht Drive sie nach einem Abbruch, legt die Funktion sie
# höchstens dreimal neu ab. Ohne $quelle liegt sie schon länger dort, ein bestätigter Stand gilt sofort.
# Direkt nach dem Überschreiben zeigt der Status noch den Vorgänger und wechselt binnen etwa einer Sekunde
# auf "lädt hoch". Darum gilt der Beleg 20 Sekunden nach dem beobachteten Upload, sonst erst nach 60 Sekunden.
# Die Frist zählt nur die Wartezeit dieser Schleife: Im Ruhezustand des Macs läuft sie nicht weiter.
function Warte-Auf-Upload([string]$pfad, [string]$quelle, [int]$fristMinuten = $UploadFristMinuten) {
    $name = Split-Path $pfad -Leaf
    if (-not $quelle) {
        $s = Upload-Status $pfad
        if ($s.cloud -and $s.hochgeladen -and -not $s.laedt) { return $null }
    }
    $start = Get-Date
    $gewartet = 0
    $neuVersuche = 0
    $nichtCloud = 0
    $sahUpload = $false
    $belegSeit = $null
    $letzterFehler = ''
    while ($gewartet -lt ($fristMinuten * 60) -and -not ($script:gesamtFrist -and (Get-Date) -ge $script:gesamtFrist)) {
        $s = Upload-Status $pfad
        if (-not $s.vorhanden) {
            $sahUpload = $false
            $belegSeit = $null
            if (-not $quelle -or $neuVersuche -ge 3) { return "Google Drive hat den Upload von $name abgebrochen und die Datei entfernt ($neuVersuche neue Versuche)." }
            $neuVersuche++
            Write-Host "APK_UPDATE_WARNUNG=Google Drive hat den Upload von $name abgebrochen, Versuch $neuVersuche von 3"
            Lege-Ab $quelle $pfad
            continue
        }
        if (-not $s.cloud) {
            # Direkt nach dem Ablegen oder bei einem Lesefehler kann das Merkmal kurz fehlen.
            if (++$nichtCloud -ge 30) { return "$name ist keine Datei von Google Drive für Desktop, der Upload ist nicht prüfbar." }
            Start-Sleep -Seconds 2
            $gewartet += 2
            continue
        }
        $nichtCloud = 0
        if ($s.fehler -and $s.fehler -ne $letzterFehler) {
            # Drive wiederholt solche Fehler selbst: erst Abbruch oder Frist beenden das Warten.
            Write-Host "Hinweis: Google Drive meldet beim Upload von ${name}: $($s.fehler)"
            $letzterFehler = $s.fehler
        }
        if ($s.hochgeladen -and -not $s.laedt) {
            if (-not $belegSeit) { $belegSeit = Get-Date }
            if (((Get-Date) - $belegSeit).TotalSeconds -ge $(if ($sahUpload) { 20 } else { 60 })) { return $null }
        } else {
            $sahUpload = $true
            $belegSeit = $null
        }
        $takt = if (((Get-Date) - $start).TotalSeconds -lt 30) { 2 } else { 10 }
        Start-Sleep -Seconds $takt
        $gewartet += $takt
    }
    return "Google Drive hat den Upload von $name nicht binnen der Frist bestätigt."
}
# Sperre je Projekt; endet der Prozess, gibt das System sie frei. Die Datei bleibt liegen: Würde sie beim Schließen gelöscht,
# könnten zwei Läufe gleichzeitig eine Sperre halten, einer auf der gelöschten und einer auf der neuen Datei.
$sperrDir = Join-Path ([IO.Path]::GetTempPath()) 'apk-update-sperren'
function Nimm-Sperre([string]$name) {
    New-Item -ItemType Directory -Force -Path $sperrDir | Out-Null
    try {
        [IO.FileStream]::new((Join-Path $sperrDir "$($name.ToLowerInvariant()).lock"),
            [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::ReadWrite, [IO.FileShare]::None)
    } catch { $null }
}
function Warte-Auf-Sperre([string]$name) {
    foreach ($i in 1..40) {
        $s = Nimm-Sperre $name
        if ($s) { return $s }
        Start-Sleep -Milliseconds 250
    }
    return $null
}
# Die 5 neuesten APKs (nach versionCode) bleiben liegen, ältere werden gelöscht – nie die neue
# und nie die bisher referenzierte (Handys mit altem Manifest-Stand laden sie evtl. noch).
function Raeume-Alte-Apks([string]$ordner, [string]$neueApk, [string]$bisherigeApk) {
    Get-ChildItem $ordner -Filter *.apk |
        Sort-Object { VcNummer $_.Name } -Descending |
        Select-Object -Skip 5 |
        Where-Object { $_.Name -ne $neueApk -and $_.Name -ne $bisherigeApk } |
        Remove-Item -Force
}
function VcNummer([string]$name) { $m = [regex]::Match($name, '-vc(\d+)\.apk$'); if ($m.Success) { [int]$m.Groups[1].Value } else { 0 } }
# Echtzeit-Signal ans Handy: Jarvis-Relay → Jarvis → UpdateStation prüft sofort und lädt vor.
# Nur ein Anstoß; scheitert er, findet die regelmäßige Prüfung das Update trotzdem.
function Sende-Signal([string]$projektName, [string]$paketName, [int]$code) {
    try {
        $relay = @{}
        Get-Content (Join-Path $HOME 'SK/Jarvis/relay.properties') -ErrorAction Stop | ForEach-Object { $k, $v = $_ -split '=', 2; if ($v) { $relay[$k.Trim()] = $v.Trim() } }
        $signalDatei = Join-Path ([IO.Path]::GetTempPath()) "apk-update-signal-$([guid]::NewGuid().ToString('N').Substring(0, 8)).json"
        [IO.File]::WriteAllText($signalDatei, (@{ signal = 'update'; projekt = $projektName; paket = $paketName; versionCode = $code } | ConvertTo-Json -Compress), $utf8)
        # -4: IPv6 zu diesem Server hängt von diesem PC aus bis zum Zeitlimit (memory http-timeouts-fallback-wartezeit).
        $curl = if ($aufUnix) { 'curl' } else { 'curl.exe' }
        $antwort = & $curl -4 -s --max-time 10 -X POST -H "X-Jarvis-Token: $($relay.token)" -H "Content-Type: application/json" --data-binary "@$signalDatei" "https://$($relay.host)/geraet/signal"
        Remove-Item $signalDatei -ErrorAction SilentlyContinue
        if ($LASTEXITCODE -eq 0 -and $antwort -match 'zugestellt') { Write-Host "APK_UPDATE_SIGNAL=$antwort" }
        else { Write-Host "APK_UPDATE_WARNUNG=Signal ans Handy nicht gesendet (curl $LASTEXITCODE)" }
    } catch { Write-Host "APK_UPDATE_WARNUNG=Signal ans Handy nicht gesendet: $($_.Exception.Message)" }
}

# --- Eigenständiger Upload-Prozess ----------------------------------------------------------
function Upload-Marker([string]$name) { Join-Path $sperrDir "$($name.ToLowerInvariant()).upload.json" }
# Der Marker des laufenden Upload-Prozesses, oder $null, wenn keiner mehr läuft.
function Lies-Upload-Marker([string]$name) {
    $pfad = Upload-Marker $name
    if (-not (Test-Path -LiteralPath $pfad)) { return $null }
    try { $m = Get-Content -LiteralPath $pfad -Raw -Encoding utf8 | ConvertFrom-Json } catch { return $null }
    # Die Prozessnummer kann neu vergeben sein: Nur ein echter Upload-Prozess zählt.
    $befehl = (& ps -o command= -p ([int]$m.pid) 2>$null) -join ' '
    if ("$befehl" -notlike '*-UploadAuftrag*') { return $null }
    return $m
}
# Bricht den Upload ab. Die APK geht aus dem Drive-Ordner, damit Drive sie nicht weiter hochlädt,
# außer update.json nennt sie schon: Dann ist sie bestätigt und bleibt der gültige Stand.
function Beende-Upload($m, [string]$name) {
    Stop-Process -Id ([int]$m.pid) -Force -ErrorAction SilentlyContinue
    foreach ($i in 1..40) {
        if (-not (Get-Process -Id ([int]$m.pid) -ErrorAction SilentlyContinue)) { break }
        Start-Sleep -Milliseconds 250
    }
    $ordner = Join-Path $updatesDir $name
    $genannt = ''
    $sicher = $true
    $manifestDatei = Join-Path $ordner 'update.json'
    # Unlesbar heißt nicht unbenannt: Im Zweifel bleibt die APK liegen, ein späterer Lauf räumt sie auf.
    if (Test-Path -LiteralPath $manifestDatei) {
        try { $genannt = "$((Get-Content -LiteralPath $manifestDatei -Raw -Encoding utf8 | ConvertFrom-Json).apk)" } catch { $sicher = $false }
    }
    if ($sicher -and "$($m.apkDatei)" -and "$($m.apkDatei)" -ne $genannt) { Remove-Item -LiteralPath (Join-Path $ordner "$($m.apkDatei)") -Force -ErrorAction SilentlyContinue }
    foreach ($f in "$($m.temp)", "$($m.auftrag)", (Upload-Marker $name)) { if ("$f") { Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue } }
}
# Nur der committete, gepushte Stand zählt. Sonst nennt update.json einen Commit, aus dem die APK nicht gebaut wurde.
function Pruefe-Git-Stand {
    $offen = @(git -C $proggs status --porcelain -- @quellen 2>&1)
    if ($LASTEXITCODE -ne 0) { Fehler "git status für $Projekt fehlgeschlagen: $($offen -join ' ')" }
    if ($offen.Count -gt 0) { Fehler "Offene Änderungen in $Projekt ($(($offen | Select-Object -First 5) -join '; ')). Erst committen und pushen, dann veröffentlichen." }
    # Ohne erfolgreichen Abgleich ist nicht belegt, dass der Stand gepusht und aktuell ist: abbrechen.
    git -C $proggs fetch --quiet 2>$null
    if ($LASTEXITCODE -ne 0) { Fehler "git fetch fehlgeschlagen – ohne Abgleich mit origin wird nicht veröffentlicht." }
    $mainStand = git -C $proggs rev-parse --verify 'refs/remotes/origin/main' 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $mainStand) { Fehler "origin/main ist nicht verfügbar. Erst den Hauptbranch von origin abrufen." }
    $lokalStand = git -C $proggs rev-parse HEAD 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $lokalStand) { Fehler "Lokaler HEAD konnte nicht ermittelt werden." }
    # Cloud-Bau: Kam während des Laufs ein neuer Push auf main, der diese App nicht berührt, gilt der Stand weiter.
    # Sonst ginge die App verloren: Der neuere Lauf baut nur die Apps, die sein eigener Push geändert hat.
    if ($CloudBau -and $lokalStand -ne $mainStand) {
        git -C $proggs merge-base --is-ancestor $lokalStand $mainStand 2>$null
        if ($LASTEXITCODE -eq 0) {
            $geaendert = @(git -C $proggs diff --name-only $lokalStand $mainStand -- @quellen 2>$null)
            if ($LASTEXITCODE -eq 0 -and $geaendert.Count -eq 0) {
                Write-Host "origin/main ist während des Baus weitergerückt, ohne $Projekt zu ändern: der gebaute Stand bleibt gültig."
                return
            }
        }
    }
    if ($lokalStand -ne $mainStand) { Fehler "Der gebaute HEAD ist nicht origin/main. Erst den aktuellen main-Stand abgleichen und per Fast Forward nach main pushen (git push origin HEAD:main)." }
}

# Startet den eigenständigen Prozess als eigene Sitzung, so überlebt er das Ende von Skript und Claude-Sitzung.
# Die Bausperre bleibt bis zu seinem Marker gehalten: So räumt kein anderer Lauf den Auftrag weg, bevor er angelaufen ist.
function Starte-Upload-Prozess($auftrag, [string]$basis) {
    [IO.File]::WriteAllText("$basis.json", ($auftrag | ConvertTo-Json -Depth 5), $utf8)
    $protokollDir = Join-Path $HOME 'Library/Logs/apk-update'
    New-Item -ItemType Directory -Force -Path $protokollDir | Out-Null
    $protokoll = Join-Path $protokollDir "$Projekt.log"
    $start = 'log=$1; shift; /usr/bin/perl -MPOSIX -e "POSIX::setsid(); exec @ARGV" "$@" </dev/null >>"$log" 2>&1 &'
    & /bin/sh -c $start sh $protokoll (Get-Process -Id $PID).Path -NoProfile -File $PSCommandPath -Projekt $Projekt -ProggsWurzel $proggs -UpdatesWurzel $updatesDir -UploadFristMinuten 360 -UploadAuftrag "$basis.json" -OhneGeraet:$OhneGeraet
    foreach ($i in 1..240) {
        $laeuft = Lies-Upload-Marker $Projekt
        if ($laeuft -and "$($laeuft.auftrag)" -eq "$basis.json") { return $protokoll }
        Start-Sleep -Milliseconds 250
    }
    # Ohne Auftrag gibt ein spät startender Prozess sofort auf: Die Meldung „nicht angelaufen“ stimmt dann auch.
    foreach ($f in "$basis.json", "$basis.apk") { Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue }
    Fehler "Der Upload-Prozess ist nicht angelaufen, siehe $protokoll."
}

# Ablegen: erst APK mit Upload-Beleg, dann update.json mit Upload-Beleg, zuletzt aufräumen.
# Beide Dateien entstehen außerhalb des Drive-Ordners und kommen per Umbenennen hinein: lokal ist
# so nie eine halb geschriebene Datei sichtbar. Bis zum Beleg bleibt die Quelle für neue Versuche erhalten.
function Veroeffentlichen($a, [bool]$uploadPruefbar) {
    $zielDir = Join-Path $updatesDir $Projekt
    $manifestPfad = Join-Path $zielDir 'update.json'
    $zielApk = Join-Path $zielDir "$($a.apkDatei)"
    $offenMarker = Join-Path $sperrDir "$($Projekt.ToLowerInvariant()).offen"
    $verwaist = @($a.verwaistPfade | Where-Object { $_ })
    New-Item -ItemType Directory -Force -Path $zielDir | Out-Null
    foreach ($o in $verwaist) { Write-Host "APK_UPDATE_WARNUNG=verwaiste $(Split-Path $o -Leaf) (unvollständiger Lauf) wird ersetzt" }
    Lege-Ab "$($a.temp)" $zielApk
    if ((Get-FileHash $zielApk -Algorithm SHA256).Hash.ToLower() -ne "$($a.sha256)") { Fehler "APK im Zielordner weicht nach dem Ablegen ab ($zielApk)." }

    if ($uploadPruefbar) {
        Write-Host "Warte auf den Upload-Beleg von Google Drive für $($a.apkDatei) ..."
        $grund = Warte-Auf-Upload $zielApk "$($a.temp)"
        if ($grund) {
            # Der bisherige Stand bleibt gültig: Ohne Beleg kommt keine update.json, die neue APK geht wieder raus.
            Remove-Item -LiteralPath $zielApk -Force -ErrorAction SilentlyContinue
            Fehler "$grund update.json bleibt unverändert, nichts wurde ausgeliefert. Erneut starten, sobald Google Drive wieder hochlädt."
        }
    } elseif (-not $OhneGeraet) {
        Write-Host "APK_UPDATE_WARNUNG=Upload hier nicht prüfbar, Google Drive übernimmt ihn ohne Beleg"
    }

    $jetzt = Get-Date
    # Die letzten 15 Einträge des Versionslogs gehen mit, damit UpdateStation "Neu in dieser Version" zeigt.
    $eintraegeListe = @($a.eintraege)
    $verlauf = @($eintraegeListe | Select-Object -Last 15 | ForEach-Object {
        [ordered]@{ versionCode = [int]$_.versionCode; versionName = "$($_.versionName)"; stand = "$($_.stand)"; notiz = "$($_.notiz)" }
    })
    $manifest = [ordered]@{
        format         = 1
        projekt        = $Projekt
        paket          = "$($a.paket)"
        versionCode    = [int]$a.apkCode
        versionName    = "$($a.apkName)"
        versionStand   = "$($eintraegeListe[-1].stand)"
        apk            = "$($a.apkDatei)"
        groesse        = [long]$a.groesse
        sha256         = "$($a.sha256)"
        signaturSha256 = "$($a.signatur)"
        variante       = "$($a.apkOrdner)"
        erstelltAm     = $jetzt.ToString('dd.MM.yyyy HH:mm')
        erstelltAmIso  = $jetzt.ToString('yyyy-MM-ddTHH:mm:sszzz')
        commit         = "$($a.commit)"
        versionslog    = $verlauf
    }
    $manifestTemp = Join-Path $sperrDir "$($Projekt.ToLowerInvariant()).job-$($a.lauf)-update.json"
    $script:aufraeumen.Add($manifestTemp)
    [IO.File]::WriteAllText($manifestTemp, ($manifest | ConvertTo-Json -Depth 5), $utf8)
    if ($uploadPruefbar) { [IO.File]::WriteAllText($offenMarker, "$($a.apkDatei)", $utf8) }
    Lege-Ab $manifestTemp $manifestPfad
    $kontrolle = Get-Content $manifestPfad -Raw -Encoding utf8 | ConvertFrom-Json
    if ([int]$kontrolle.versionCode -ne [int]$a.apkCode -or "$($kontrolle.sha256)" -ne "$($a.sha256)") { Fehler "update.json nach dem Schreiben nicht stimmig ($manifestPfad)." }
    if ($uploadPruefbar) {
        $grund = Warte-Auf-Upload $manifestPfad $manifestTemp
        if ($grund) { Fehler "$grund Die APK ist bestätigt, ein neuer Lauf wiederholt den Beleg für update.json." }
    }

    # Weitere verwaiste Dateien mit genau dieser Nummer (anderer Name) sind jetzt überholt.
    foreach ($o in $verwaist) { if ((Split-Path $o -Leaf) -ne "$($a.apkDatei)") { Remove-Item -LiteralPath $o -Force -ErrorAction SilentlyContinue } }
    Raeume-Alte-Apks $zielDir "$($a.apkDatei)" $(if ($a.alteApk) { "$($a.alteApk)" } else { $null })

    Write-Host "APK_UPDATE_STATUS=ok"
    # Im Cloud-Bau (-OhneGeraet) liegen die Dateien hier erst lokal: Dort sendet der Workflow das Signal nach dem Upload.
    if ($OhneGeraet) { Write-Host "APK_UPDATE_SIGNAL=übersprungen (Cloud-Bau sendet nach dem Upload)" }
    else { Sende-Signal $Projekt "$($a.paket)" ([int]$a.apkCode) }
    Remove-Item $offenMarker -Force -ErrorAction SilentlyContinue
    if ($uploadPruefbar) { Write-Host "APK_UPDATE_BEREIT=cloud (Google Drive hat den Upload von APK und update.json bestätigt)" }
    else { Write-Host "APK_UPDATE_BEREIT=lokal (liegt im Ordner; den Upload übernimmt Google Drive oder der Cloud-Bau)" }
    Write-Host "APK_UPDATE_PAKET=$($a.paket)"
    Write-Host "APK_UPDATE_VERSION=$($a.apkName) (versionCode $($a.apkCode), vorher veröffentlicht: $($a.P), am Handy: $($a.I))"
    Write-Host "APK_UPDATE_SIGNATUR=$($a.signiert), SHA-256 $("$($a.signatur)".Substring(0,16))..."
    Write-Host "APK_UPDATE_DATEI=$zielApk"
    Aufraeumen
}

# Der eigenständige Upload-Prozess: übernimmt die fertig geprüfte APK oder holt den Beleg für einen schon abgelegten Stand nach.
if ($UploadAuftrag) {
    Write-Host "--- $(Get-Date -Format 'dd.MM.yyyy HH:mm:ss') Upload-Prozess $PID für $Projekt"
    if (-not (Test-Path -LiteralPath $UploadAuftrag)) { Write-Host "Auftrag zurückgezogen, nichts zu tun."; exit 0 }
    $auftrag = Get-Content -LiteralPath $UploadAuftrag -Raw -Encoding utf8 | ConvertFrom-Json
    $script:aufraeumen.Add($UploadAuftrag)
    if ($auftrag.temp) { $script:aufraeumen.Add("$($auftrag.temp)") }
    # Eine eigene Sperre: Die Bausperre hält der startende Lauf, bis der Marker unten steht.
    $script:sperre = Warte-Auf-Sperre "$Projekt.upload"
    if (-not $script:sperre) { Fehler "Für $Projekt läuft schon ein anderer Upload-Prozess." }
    $markerPfad = Upload-Marker $Projekt
    $script:aufraeumen.Add($markerPfad)
    [IO.File]::WriteAllText($markerPfad, (@{ pid = $PID; commit = "$($auftrag.commit)"; apkDatei = "$($auftrag.apkDatei)"; temp = "$($auftrag.temp)"; auftrag = $UploadAuftrag; start = (Get-Date -Format 'dd.MM.yyyy HH:mm') } | ConvertTo-Json), $utf8)
    if ($auftrag.nachholen) {
        $ordner = Join-Path $updatesDir $Projekt
        $grund = Warte-Auf-Upload (Join-Path $ordner "$($auftrag.apkDatei)") ''
        if (-not $grund) { $grund = Warte-Auf-Upload (Join-Path $ordner 'update.json') '' }
        if ($grund) { Fehler "$grund vc$($auftrag.apkCode) bleibt unverändert." }
        Raeume-Alte-Apks $ordner "$($auftrag.apkDatei)" "$($auftrag.apkDatei)"
        if (-not $OhneGeraet) { Sende-Signal $Projekt "$($auftrag.paket)" ([int]$auftrag.apkCode) }
        Remove-Item (Join-Path $sperrDir "$($Projekt.ToLowerInvariant()).offen") -Force -ErrorAction SilentlyContinue
        Write-Host "APK_UPDATE_STATUS=ok"
        Aufraeumen
        exit 0
    }
    Veroeffentlichen $auftrag $true
    exit 0
}

# --- Reparieren: update.json und APK ohne Build abgleichen ------------------------------------
# Veröffentlichte Stände bleiben unverändert; zurück kommt nur die APK mit exakt der Prüfsumme aus update.json.
function Suche-Abgebrochene([string]$apkName, [long]$groesse, [string]$sha) {
    $drive = Join-Path $HOME 'Library/Application Support/Google/DriveFS'
    $stamm = [IO.Path]::GetFileNameWithoutExtension($apkName)
    foreach ($bereich in 'canceled_uploads', 'lost_and_found') {
        $wurzel = Join-Path $drive $bereich
        if (-not (Test-Path $wurzel)) { continue }
        $treffer = Get-ChildItem $wurzel -Recurse -File -ErrorAction SilentlyContinue |
            Where-Object { ($_.Name -eq $apkName -or $_.Name -like "$stamm (*).apk") -and $_.Length -eq $groesse }
        foreach ($d in $treffer) {
            if ((Get-FileHash -LiteralPath $d.FullName -Algorithm SHA256).Hash -ieq $sha) { return $d.FullName }
        }
    }
    return $null
}
function Pruefe-Ordner([string]$ordner) {
    $name = Split-Path $ordner -Leaf
    $manifestDatei = Join-Path $ordner 'update.json'
    if (-not (Test-Path $manifestDatei)) { Write-Host "APK_UPDATE_ORDNER=$name|ohne-manifest"; return $true }
    try { $m = Get-Content $manifestDatei -Raw -Encoding utf8 | ConvertFrom-Json } catch { $m = $null }
    if (-not $m -or "$($m.apk)" -notmatch '^[^/\\]+\.apk$' -or "$($m.sha256)" -notmatch '^[0-9a-fA-F]{64}$') {
        Write-Host "APK_UPDATE_ORDNER=$name|fehler|update.json unlesbar"; return $false
    }
    $apkPfad = Join-Path $ordner $m.apk
    $pruefbar = Upload-Pruefbar $ordner
    $repariert = $false
    if (Test-Path -LiteralPath $apkPfad) {
        $ist = (Get-Item -LiteralPath $apkPfad).Length
        if ($ist -ne [long]$m.groesse) { Write-Host "APK_UPDATE_ORDNER=$name|fehler|$($m.apk) hat $ist Bytes, update.json nennt $($m.groesse). Neu veröffentlichen."; return $false }
        # Eine nur online liegende Datei wird für die Prüfsumme nicht heruntergeladen; sie prüft das Handy.
        if ((-not $pruefbar -or (Upload-Status $apkPfad).lokal) -and (Get-FileHash -LiteralPath $apkPfad -Algorithm SHA256).Hash -ine "$($m.sha256)") {
            Write-Host "APK_UPDATE_ORDNER=$name|fehler|$($m.apk) weicht von der Prüfsumme in update.json ab. Neu veröffentlichen."; return $false
        }
        if (-not $pruefbar) { Write-Host "APK_UPDATE_ORDNER=$name|ok|vc$($m.versionCode), Upload nicht prüfbar"; return $true }
        $grund = Warte-Auf-Upload $apkPfad ''
    } else {
        if (-not $pruefbar) { Write-Host "APK_UPDATE_ORDNER=$name|fehler|$($m.apk) fehlt. Neu veröffentlichen."; return $false }
        $gerettet = Suche-Abgebrochene $m.apk ([long]$m.groesse) "$($m.sha256)"
        if (-not $gerettet) { Write-Host "APK_UPDATE_ORDNER=$name|fehler|$($m.apk) fehlt und liegt nicht im Drive-Speicher. Neu veröffentlichen."; return $false }
        Write-Host "Stelle $($m.apk) aus $gerettet wieder her ..."
        Lege-Ab $gerettet $apkPfad
        $grund = Warte-Auf-Upload $apkPfad $gerettet
        $repariert = $true
    }
    if (-not $grund) { $grund = Warte-Auf-Upload $manifestDatei '' }
    if ($grund) { Write-Host "APK_UPDATE_ORDNER=$name|fehler|$grund"; return $false }
    if ($repariert) {
        Write-Host "APK_UPDATE_ORDNER=$name|repariert|vc$($m.versionCode)"
        Sende-Signal $name "$($m.paket)" ([int]$m.versionCode)
    } else { Write-Host "APK_UPDATE_ORDNER=$name|ok|vc$($m.versionCode)" }
    return $true
}
if ($Reparieren) {
    # Unlesbar darf hier keinen Ordner aufhalten: Dann gilt nichts als ausgesetzt.
    try { $reparierCfg = Get-Content (Join-Path $skillDir 'projekte.json') -Raw -Encoding utf8 | ConvertFrom-Json } catch { $reparierCfg = $null }
    if (-not (Test-Path $updatesDir -PathType Container)) { Fehler "Update-Ordner $updatesDir fehlt." }
    $ordnerListe = if ($Projekt -eq 'Alle') { @(Get-ChildItem $updatesDir -Directory | ForEach-Object FullName) }
        elseif ($Projekt -match '^[A-Za-z0-9][A-Za-z0-9_.\-]{0,63}$' -and -not $Projekt.Contains('..') -and (Test-Path (Join-Path $updatesDir $Projekt) -PathType Container)) { @(Join-Path $updatesDir $Projekt) }
        else { Fehler "Update-Ordner für '$Projekt' fehlt." }
    $alleOk = $true
    $ausgesetzte = 0
    # Gemeinsame Frist: Ein Drive-Ausfall hält den Lauf nicht je Ordner erneut auf.
    $script:gesamtFrist = (Get-Date).AddMinutes($UploadFristMinuten)
    foreach ($o in $ordnerListe) {
        $ordnerName = Split-Path $o -Leaf
        if ($reparierCfg.projekte.$ordnerName.driveUploadAusgesetzt -and -not $TrotzAussetzung) { Write-Host "APK_UPDATE_ORDNER=$ordnerName|ausgesetzt|Nicht geprüft, der Upload ist ausgesetzt."; $ausgesetzte++; continue }
        if (Lies-Upload-Marker $ordnerName) { Write-Host "APK_UPDATE_ORDNER=$ordnerName|fehler|Ein Upload läuft gerade im Hintergrund."; $alleOk = $false; continue }
        $ordnerSperre = Nimm-Sperre $ordnerName
        if (-not $ordnerSperre) { Write-Host "APK_UPDATE_ORDNER=$ordnerName|fehler|Ein anderer apk-update-Lauf arbeitet gerade daran."; $alleOk = $false; continue }
        try {
            # Ein Fehler in einem Ordner darf die übrigen nicht aufhalten.
            if (-not (Pruefe-Ordner $o)) { $alleOk = $false }
        } catch {
            Write-Host "APK_UPDATE_ORDNER=$ordnerName|fehler|$($_.Exception.Message)"
            $alleOk = $false
        } finally { $ordnerSperre.Dispose() }
    }
    Aufraeumen
    Write-Host "APK_UPDATE_STATUS=$(if (-not $alleOk) { 'fehler' } elseif ($ausgesetzte -eq @($ordnerListe).Count) { 'ausgesetzt' } else { 'ok' })"
    exit $(if ($alleOk) { 0 } else { 1 })
}

# --- Projekt sicher bestimmen ---------------------------------------------------------------
# Der Name wird Ordnername in Drive: nur einfache Zeichen, kein Pfad, direkt unter ~/proggs.
if ($Projekt -notmatch '^[A-Za-z0-9][A-Za-z0-9_.\-]{0,63}$' -or $Projekt.Contains('..')) {
    Fehler "Ungültiger Projektname '$Projekt' (erlaubt: Buchstaben, Ziffern, _ . -; kein Pfad)."
}
$projektDir = [IO.Path]::GetFullPath((Join-Path $proggs $Projekt))
if ((Split-Path $projektDir -Parent) -ne $proggs -or -not (Test-Path $projektDir -PathType Container)) {
    Fehler "Projektordner $projektDir fehlt oder liegt nicht direkt unter $proggs."
}
# Schreibweise vom Datenträger übernehmen, damit Drive-Ordner und Projekt gleich heißen.
$Projekt = (Get-Item $projektDir).Name

$gradleFile = Join-Path $projektDir 'app\build.gradle.kts'
if (-not (Test-Path $gradleFile)) {
    if (Test-Path (Join-Path $projektDir 'app\build.gradle')) {
        Fehler "Groovy-Buildskript (app/build.gradle) wird nicht automatisch umgestellt. Versionslog von Hand einbinden (SKILL.md, Abschnitt Versionslog)."
    }
    Fehler "Kein Android-Projekt: $gradleFile fehlt."
}

# --- Konfiguration --------------------------------------------------------------------------
$cfg = Get-Content (Join-Path $skillDir 'projekte.json') -Raw -Encoding utf8 | ConvertFrom-Json
$eintrag = $cfg.projekte.$Projekt
$gradleTask = if ($eintrag.gradleTask) { $eintrag.gradleTask } else { $cfg.standard.gradleTask }
$apkOrdner  = if ($eintrag.apkOrdner)  { $eintrag.apkOrdner }  else { $cfg.standard.apkOrdner }

$gradleText = [IO.File]::ReadAllText($gradleFile)
# Gemeinsame Quellordner neben dem Projekt (z. B. rootProject.file("../KompassKern/src/main/java")) gehören
# zum Stand der App: Ihre Änderungen zählen bei allen Git-Prüfungen und der Entscheidung "schon aktuell" mit.
$quellen = @($Projekt) + @([regex]::Matches($gradleText, '\.\./([A-Za-z0-9][A-Za-z0-9_.\-]*)/') | ForEach-Object { $_.Groups[1].Value } |
    Where-Object { $_ -ne $Projekt -and (Test-Path (Join-Path $proggs $_) -PathType Container) } | Sort-Object -Unique)

# --- Exklusiv pro Projekt: parallele Läufe (andere Sitzungen) dürfen sich nicht überschreiben ---
$lauf = [guid]::NewGuid().ToString('N').Substring(0, 8)
$script:sperre = Nimm-Sperre $Projekt
# Per projekte.json ausgesetzt: kein Bau, kein Upload, update.json bleibt beim bisherigen Stand, ein laufender Upload endet.
$ausgesetzt = $eintrag.driveUploadAusgesetzt -and -not $CloudBau -and -not $TrotzAussetzung
function Melde-Ausgesetzt {
    Aufraeumen
    # Die Aussetzung ist vorübergehend gedacht: Ab 14 Tagen erinnert jeder Lauf daran. Ein Lesefehler darf hier nichts aufhalten.
    # Hat Frank eine Bedingung gesetzt (driveUploadAusgesetztBis), gilt sie: dann keine Erinnerung und keine Rückfrage.
    if ("$($eintrag.driveUploadAusgesetztBis)".Trim()) {
        Write-Host "APK_UPDATE_STATUS=ausgesetzt"
        Write-Host "APK_UPDATE_HINWEIS=Drive-Upload für $Projekt bleibt ausgesetzt bis: $($eintrag.driveUploadAusgesetztBis). Als 'APK-Update: nein (ausgesetzt)' melden, nicht nach dem Wiedereinschalten fragen."
        exit 0
    }
    try {
        $seit = [datetime]::ParseExact("$($eintrag.driveUploadAusgesetztSeit)", 'yyyy-MM-dd', [Globalization.CultureInfo]::InvariantCulture)
        $tage = [int]((Get-Date).Date - $seit).TotalDays
        if ($tage -ge 14) { Write-Host "APK_UPDATE_WARNUNG=Der Drive-Upload für $Projekt ist seit $tage Tagen ausgesetzt, UpdateStation veraltet so lange. In der Abschlussmeldung nennen und fragen, ob er wieder eingeschaltet werden soll." }
    } catch { }
    Write-Host "APK_UPDATE_STATUS=ausgesetzt"
    Write-Host "APK_UPDATE_HINWEIS=Drive-Upload für $Projekt ist ausgesetzt, nichts gebaut oder hochgeladen. Als 'APK-Update: nein (ausgesetzt)' melden. Wiedereinschalten: driveUploadAusgesetzt in projekte.json auf false. Einmalig im Notfall: -TrotzAussetzung."
    exit 0
}
if (-not $script:sperre) {
    if ($ausgesetzt) { Melde-Ausgesetzt }
    Fehler "$Projekt wird gerade von einem anderen apk-update-Lauf gebaut. Warten und erneut starten."
}
# Ohne laufenden Upload-Prozess können Reste eines abgestürzten weg.
if (-not (Lies-Upload-Marker $Projekt)) {
    Get-ChildItem $sperrDir -Filter "$($Projekt.ToLowerInvariant()).job-*" -ErrorAction SilentlyContinue | Remove-Item -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath (Upload-Marker $Projekt) -Force -ErrorAction SilentlyContinue
}
if ($ausgesetzt) {
    $upload = Lies-Upload-Marker $Projekt
    if ($upload) {
        Write-Host "APK_UPDATE_ABGEBROCHEN=Upload von $($upload.apkDatei) beendet, der Drive-Upload für $Projekt ist ausgesetzt"
        Beende-Upload $upload $Projekt
    }
    Melde-Ausgesetzt
}
$fehlerDatei = Join-Path $HOME "Library/Logs/apk-update/$Projekt.fehler"
if (Test-Path -LiteralPath $fehlerDatei) {
    Write-Host "APK_UPDATE_WARNUNG=Der letzte Upload im Hintergrund ist gescheitert: $(Get-Content -LiteralPath $fehlerDatei -Raw -Encoding utf8)"
    Remove-Item -LiteralPath $fehlerDatei -Force -ErrorAction SilentlyContinue
}
# Merkt einen Lauf, der update.json abgelegt, aber Signal und Aufräumen noch nicht erreicht hat.
$offenMarker = Join-Path $sperrDir "$($Projekt.ToLowerInvariant()).offen"
$erwartetesPaket = $eintrag.paket
if (-not $erwartetesPaket) {
    $ids = [regex]::Matches($gradleText, 'applicationId\s*=\s*"([^"]+)"')
    if ($ids.Count -ne 1) { Fehler "applicationId in build.gradle.kts nicht eindeutig ($($ids.Count) Treffer). Paket in projekte.json eintragen." }
    $erwartetesPaket = $ids[0].Groups[1].Value
    Write-Host "APK_UPDATE_NEUES_PROJEKT=$Projekt (nicht in projekte.json; Standard $gradleTask, Paket $erwartetesPaket)"
}

# --- Build-Tools ----------------------------------------------------------------------------
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($IsMacOS) { Join-Path $HOME 'Library/Android/sdk' } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
# Unter Windows Batch- und exe-Dateien, unter Linux dieselben Werkzeuge ohne Endung.
$apksignerName = if ($aufUnix) { 'apksigner' } else { 'apksigner.bat' }
$aapt2Name     = if ($aufUnix) { 'aapt2' } else { 'aapt2.exe' }
$bt = Get-ChildItem (Join-Path $sdk 'build-tools') -Directory |
    Where-Object { Test-Path (Join-Path $_.FullName $apksignerName) } |
    Sort-Object { [version]($_.Name -replace '[^\d\.].*$', '') } | Select-Object -Last 1
if (-not $bt) { Fehler "Keine Android build-tools mit apksigner gefunden unter $sdk." }
$apksigner = Join-Path $bt.FullName $apksignerName
$aapt2     = Join-Path $bt.FullName $aapt2Name

function Badging([string]$apk) {
    $zeile = (& $aapt2 dump badging $apk 2>$null | Select-Object -First 1)
    $m = [regex]::Match("$zeile", "name='([^']+)' versionCode='(\d+)' versionName='([^']*)'")
    if (-not $m.Success) { return $null }
    [pscustomobject]@{ paket = $m.Groups[1].Value; code = [int]$m.Groups[2].Value; name = $m.Groups[3].Value }
}

# --- Zustand im Drive-Ordner (nur lesen; entschieden wird erst mit dem Versionslog) ----------
$zielDir = Join-Path $updatesDir $Projekt
$manifestPfad = Join-Path $zielDir 'update.json'
$apkListe = @()
if (Test-Path $zielDir) {
    $apkListe = @(Get-ChildItem $zielDir -Filter *.apk | ForEach-Object { [pscustomobject]@{ vc = VcNummer $_.Name; datei = $_ } })
}
# Manifest-Zustand: FEHLT, UNLESBAR oder OK. UNLESBAR bleibt konservativ (siehe unten).
$manifestZustand = 'FEHLT'
$alt = $null
$manifestCode = 0
$alteApk = $null
if (Test-Path $manifestPfad) {
    try {
        $alt = Get-Content $manifestPfad -Raw -Encoding utf8 | ConvertFrom-Json
        $manifestCode = [int]$alt.versionCode
        $alteApk = "$($alt.apk)"
        if ($manifestCode -le 0) { throw "versionCode fehlt" }
        # Pflichtfelder streng prüfen, bevor sie in Pfade, Hash-Vergleiche oder Git gelangen:
        # apk = einzelner Dateiname "<Projekt>-<Name>-vc<versionCode>.apk", sha256 = 64 Hexzeichen.
        # Ungültige Felder = Manifest nicht vertrauenswürdig = UNLESBAR (konservativ, siehe unten).
        $apkMuster = '^' + [regex]::Escape($Projekt) + '-[A-Za-z0-9_.\-]+-vc' + $manifestCode + '\.apk$'
        if ($alteApk -notmatch $apkMuster -or $alteApk.Contains('..')) { throw "apk-Feld ungültig" }
        if ("$($alt.sha256)" -notmatch '^[0-9a-fA-F]{64}$') { throw "sha256-Feld ungültig" }
        $manifestZustand = 'OK'
    } catch {
        $manifestZustand = 'UNLESBAR'
        $manifestCode = 0
        $alteApk = $null
        if ($apkListe.Count -eq 0) { Fehler "update.json in $zielDir ist unlesbar und keine APK liegt daneben. Datei prüfen, nicht blind überschreiben." }
    }
}

# --- Am Handy installierte Version (falls per adb erreichbar, WLAN-Gerät bevorzugt) ---------
# Dieselbe adb wie das WLAN-Werkzeug (erst $env:ADB, dann SDK): eine abweichende adb-Version
# würde den laufenden adb-Server neu starten. Hier wird nur gelesen.
$installiertCode = 0
if (-not $OhneGeraet) {
    $adb = @($env:ADB, (Join-Path $sdk $(if ($aufUnix) { 'platform-tools/adb' } else { 'platform-tools\adb.exe' }))) | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
    if (-not $adb) { $adb = 'adb' }
    try {
        $geraete = @(& $adb devices 2>$null | Select-String '^(\S+)\s+device$' | ForEach-Object { $_.Matches[0].Groups[1].Value })
        # Handy und Tablet können gleichzeitig verbunden sein: Gemeint ist das Handy (feste Seriennummer aus geraete.json).
        $geraeteDatei = Join-Path $proggs 'Werkzeuge\adb-wlan\geraete.json'
        if (Test-Path $geraeteDatei) {
            $handySerie = "$((Get-Content $geraeteDatei -Raw -Encoding utf8 | ConvertFrom-Json).handy.serial)".Trim()
            if ($handySerie) { $geraete = @($geraete | Where-Object { ((& $adb -s $_ shell getprop ro.serialno 2>$null) | Out-String).Trim() -eq $handySerie }) }
        }
        $geraet = ($geraete | Where-Object { $_ -match ':' } | Select-Object -First 1)
        if (-not $geraet) { $geraet = $geraete | Select-Object -First 1 }
        if ($geraet) {
            $d = & $adb -s $geraet shell dumpsys package $erwartetesPaket 2>$null | Select-String 'versionCode=(\d+)' | Select-Object -First 1
            if ($d) { $installiertCode = [int]$d.Matches[0].Groups[1].Value }
            Write-Host "Am Handy ($geraet) installiert: versionCode $installiertCode"
        }
    } catch { }
}

# --- Versionslog: einzige Quelle für versionCode, versionName und Stand ----------------------
$logRel = "$Projekt/app/src/main/assets/versionslog.json"
$gradleRel = "$Projekt/app/build.gradle.kts"
$logPfad = Join-Path $projektDir 'app\src\main\assets\versionslog.json'
$eintraege = [System.Collections.Generic.List[object]]::new()
# Vom Skript geänderte Projektdateien: dann wird NICHT veröffentlicht, erst committen und pushen.
$vorbereitet = [System.Collections.Generic.List[string]]::new()

# JSON-Stringliteral über den JSON-Serialisierer: maskiert Anführungszeichen, Backslash und alle
# Steuerzeichen (z. B. Tab aus Commit-Betreffen); Umlaute bleiben lesbar (pwsh 7).
function J([string]$s) { ConvertTo-Json -InputObject ($s -replace "`r?`n", ' ') -Compress }
function Schreibe-Versionslog {
    $nl = "`n"
    $zeilen = $eintraege | ForEach-Object {
        "    { `"versionCode`": $([int]$_.versionCode), `"versionName`": $(J $_.versionName), `"stand`": $(J $_.stand), `"notiz`": $(J $_.notiz) }"
    }
    $text = "{$nl  `"format`": 1,$nl  `"app`": $(J $Projekt),$nl  `"eintraege`": [$nl" + ($zeilen -join ",$nl") + "$nl  ]$nl}$nl"
    New-Item -ItemType Directory -Force -Path (Split-Path $logPfad -Parent) | Out-Null
    # Erst als Temp-Datei schreiben und prüfen, dann ersetzen: nie einen kaputten Versionslog hinterlassen.
    $logTemp = "$logPfad.$lauf.tmp"
    $script:aufraeumen.Add($logTemp)
    [IO.File]::WriteAllText($logTemp, $text, $utf8)
    $pruef = $null
    try { $pruef = Get-Content $logTemp -Raw -Encoding utf8 | ConvertFrom-Json } catch { }
    $letzter = @($pruef.eintraege)[-1]
    if (-not $pruef -or @($pruef.eintraege).Count -ne $eintraege.Count -or [int]$letzter.versionCode -ne [int]$eintraege[-1].versionCode -or "$($letzter.notiz)" -ne ("$($eintraege[-1].notiz)" -replace "`r?`n", ' ')) {
        Fehler "Versionslog ließ sich nicht gültig schreiben; $logRel bleibt unverändert."
    }
    [IO.File]::Move($logTemp, $logPfad, $true)
}
function Stopp-Vorbereitet {
    Aufraeumen
    Write-Host "APK_UPDATE_STATUS=vorbereitet"
    Write-Host "APK_UPDATE_COMMIT_NOETIG=$($vorbereitet -join ' ')"
    Write-Host "APK_UPDATE_HINWEIS=Nichts veröffentlicht. Diese Pfade mit der App-Änderung committen (nur mit Pfaden) und pushen, dann das Skript erneut starten."
    exit 2
}

if (-not (Test-Path $logPfad)) {
    # Bootstrap für neue Projekte: nur das eindeutige Standardmuster wird umgestellt, sonst Anleitung.
    $anleitung = "Versionslog von Hand einbinden: Block 'versionslogAktuell' aus UpdateStation/app/build.gradle.kts übernehmen und $logRel nach Vorlage UpdateStation/app/src/main/assets/versionslog.json anlegen."
    if ($gradleText -match 'versionslogAktuell') { Fehler "build.gradle.kts liest schon einen Versionslog, aber $logRel fehlt. $anleitung" }
    $mc = [regex]::Matches($gradleText, '(?m)^([ \t]*)versionCode\s*=\s*(\d+)[ \t]*\r?$')
    $mn = [regex]::Matches($gradleText, '(?m)^([ \t]*)versionName\s*=\s*"([^"\r\n]+)"[ \t]*\r?$')
    $ma = [regex]::Matches($gradleText, '(?m)^android\s*\{')
    $mb = [regex]::Matches($gradleText, '(?m)^([ \t]*)buildConfigField\("String",\s*"VERSION_BUMPED_AT",.*$')
    $eindeutig = $mc.Count -eq 1 -and $mn.Count -eq 1 -and $ma.Count -eq 1 -and $mb.Count -le 1 -and
        ([regex]::Matches($gradleText, 'versionCode')).Count -eq 1 -and ([regex]::Matches($gradleText, 'versionName')).Count -eq 1
    if (-not $eindeutig) { Fehler "Kein Versionslog und kein eindeutiges Versionsmuster (genau eine Zeile versionCode = <Zahl> und versionName = `"x.y.z`"). $anleitung" }

    $nlG = if ($gradleText.Contains("`r`n")) { "`r`n" } else { "`n" }
    $block = @(
        '// Version kommt aus dem Versionslog (app/src/main/assets/versionslog.json, neuester Eintrag unten).'
        '// Die Datei liegt als Asset in der APK, damit UpdateStation Verlauf und Neuerungen anzeigen kann.'
        '@Suppress("UNCHECKED_CAST")'
        'val versionslogAktuell = ((groovy.json.JsonSlurper().parse(file("src/main/assets/versionslog.json"), "UTF-8") as Map<String, Any>)["eintraege"] as List<Map<String, Any>>).last()'
        ''
        ''
    ) -join $nlG
    $neu = $gradleText
    $neu = $neu.Remove($mc[0].Index, $mc[0].Length).Insert($mc[0].Index, $mc[0].Groups[1].Value + 'versionCode = (versionslogAktuell["versionCode"] as Number).toInt()' + $(if ($mc[0].Value.EndsWith("`r")) { "`r" } else { '' }))
    $mn = [regex]::Matches($neu, '(?m)^([ \t]*)versionName\s*=\s*"([^"\r\n]+)"[ \t]*\r?$')
    $neu = $neu.Remove($mn[0].Index, $mn[0].Length).Insert($mn[0].Index, $mn[0].Groups[1].Value + 'versionName = versionslogAktuell["versionName"] as String' + $(if ($mn[0].Value.EndsWith("`r")) { "`r" } else { '' }))
    $mb = [regex]::Matches($neu, '(?m)^([ \t]*)buildConfigField\("String",\s*"VERSION_BUMPED_AT",.*?(\r?)$')
    if ($mb.Count -eq 1) {
        $neu = $neu.Remove($mb[0].Index, $mb[0].Length).Insert($mb[0].Index, $mb[0].Groups[1].Value + 'buildConfigField("String", "VERSION_BUMPED_AT", "\"${versionslogAktuell["stand"]}\"")' + $mb[0].Groups[2].Value)
    }
    $ma = [regex]::Match($neu, '(?m)^android\s*\{')
    $neu = $neu.Insert($ma.Index, $block)

    $startCode = [int]$mc[0].Groups[2].Value
    $startName = $mn[0].Groups[2].Value
    $eintraege.Add([pscustomobject]@{
        versionCode = $startCode
        versionName = $startName
        stand       = (Get-Date -Format 'dd.MM.yyyy, HH:mm') + ' Uhr'
        notiz       = 'Versionslog eingerichtet (erste Veröffentlichung über UpdateStation)'
    })
    Schreibe-Versionslog
    [IO.File]::WriteAllText($gradleFile, $neu, $utf8)
    Write-Host "APK_UPDATE_VERSIONSLOG_EINGERICHTET=vc$startCode ($logRel, $gradleRel)"
    $vorbereitet.Add($logRel); $vorbereitet.Add($gradleRel)
    # Erst committen; die Versionsentscheidung fällt im nächsten Lauf auf sauberem Stand.
    Stopp-Vorbereitet
}

$versionslog = Get-Content $logPfad -Raw -Encoding utf8 | ConvertFrom-Json
$eintraege.Clear()
foreach ($e in @($versionslog.eintraege)) { $eintraege.Add($e) }
if ($eintraege.Count -eq 0) { Fehler "Versionslog $logPfad hat keine Einträge." }
$versionCode = [int]$eintraege[-1].versionCode

# --- Nur committeten, gepushten Stand bewerten (vor jeder Bump- oder Veröffentlichungsentscheidung) ---
Pruefe-Git-Stand
# Hier festhalten: Während des Baus oder Uploads kann eine andere Sitzung weitere Commits ziehen.
$commit = git -C $proggs rev-parse --short HEAD 2>$null
# Für genau diesen Stand läuft schon ein Upload: nichts zu tun.
$upload = Lies-Upload-Marker $Projekt
if ($upload -and -not $UploadErsetzen) {
    git -C $proggs diff --quiet "$($upload.commit)" HEAD -- @quellen 2>$null
    if ($LASTEXITCODE -eq 0) {
        Aufraeumen
        Write-Host "APK_UPDATE_STATUS=laeuft"
        Write-Host "APK_UPDATE_HINWEIS=Der Upload von $($upload.apkDatei) läuft seit $($upload.start) im Hintergrund und passt zum aktuellen Stand; nichts zu tun. Hängt er, ersetzt ihn -UploadErsetzen."
        exit 0
    }
}

# --- Zuletzt veröffentlichter Stand P (konservativ je Manifest-Zustand) ---------------------
#   UNLESBAR: höchste APK inklusive N – unklar, ob vcN schon öffentlich war, daher nie gleich
#             nummeriert erneut veröffentlichen (führt zum Bump).
#   FEHLT oder OK mit M < N: eine APK mit genau N ohne Manifest ist ein unvollständiger eigener
#             Lauf (Abbruch zwischen APK und update.json) und wird – wenn plausibel – ersetzt.
#             Alle anderen verwaisten APKs zählen weiter und müssen übertroffen werden.
#   OK mit M >= N: Manifest und alle APKs zählen (weiter mit already-current bzw. Bump).
$N = $versionCode
$maxVc = { param($liste) (@($liste | ForEach-Object { $_.vc }) + 0 | Measure-Object -Maximum).Maximum }
$verwaistN = @()
if ($manifestZustand -eq 'UNLESBAR') {
    # Unlesbares/ungültiges Manifest nie durch unerkannte Dateien umgehen: jede APK im Ordner muss
    # eine erkennbare -vcN-Nummer tragen, sonst ist der veröffentlichte Stand unbestimmbar.
    $unerkannt = @($apkListe | Where-Object { $_.vc -le 0 })
    if ($unerkannt.Count -gt 0) { Fehler "update.json unlesbar und im Ordner liegen APKs ohne erkennbare Nummer ($(($unerkannt | ForEach-Object { $_.datei.Name }) -join ', ')). Ordner prüfen, nicht blind veröffentlichen." }
    $P = & $maxVc $apkListe
    if ($P -le 0) { Fehler "update.json unlesbar und keine erkennbare -vcN.apk im Ordner. Ordner prüfen, nicht blind veröffentlichen." }
    Write-Host "WARNUNG: update.json unlesbar oder ungültig, nutze höchste APK-Nummer $P als veröffentlichte Version."
} elseif ($manifestZustand -eq 'OK' -and $manifestCode -ge $N) {
    $P = [Math]::Max($manifestCode, (& $maxVc $apkListe))
} else {
    $P = [Math]::Max($manifestCode, (& $maxVc ($apkListe | Where-Object { $_.vc -ne $N })))
    $verwaistN = @($apkListe | Where-Object { $_.vc -eq $N -and $_.datei.Name -ne $alteApk })
    foreach ($o in $verwaistN) {
        $b = Badging $o.datei.FullName
        $plausibel = $o.datei.Name -like "$Projekt-*-vc$N.apk" -and $b -and $b.paket -eq $erwartetesPaket -and $b.code -eq $N
        if (-not $plausibel) { Fehler "Fremde Datei im Update-Ordner: $($o.datei.Name) (Name, Paket oder versionCode passen nicht). Prüfen, nicht überschreiben." }
    }
}
$I = $installiertCode

# --- Wiederholung eines schon abgeschlossenen Laufs: already-current -----------------------
# Nur wenn alles eindeutig übereinstimmt; jede Unsicherheit führt auf den konservativen Weg.
$belegOffen = $false
if ($manifestZustand -eq 'OK' -and $manifestCode -eq $N) {
    $grund = $null
    $apkPfadAlt = if ($alteApk) { Join-Path $zielDir $alteApk } else { $null }
    # P == N: eine höher nummerierte APK im Ordner schließt "schon aktuell" aus (konservativ bumpen).
    if ($P -ne $N) { $grund = "höher nummerierte APK vc$P im Ordner" }
    elseif (-not $apkPfadAlt -or -not (Test-Path $apkPfadAlt)) { $grund = 'APK aus update.json fehlt' }
    # Eine nur online liegende Datei würde für die Prüfsumme heruntergeladen: Dort genügt die Größe.
    elseif ((Upload-Pruefbar $zielDir) -and -not (Upload-Status $apkPfadAlt).lokal) { if ((Get-Item -LiteralPath $apkPfadAlt).Length -ne [long]$alt.groesse) { $grund = 'APK-Größe weicht von update.json ab' } }
    elseif ((Get-FileHash $apkPfadAlt -Algorithm SHA256).Hash.ToLower() -ne "$($alt.sha256)".ToLower()) { $grund = 'APK-Hash weicht von update.json ab' }
    if ($grund) { }
    elseif ("$($alt.commit)" -notmatch '^[0-9a-f]{7,40}$') { $grund = 'Commit im Manifest fehlt oder ist kein Hex-Commit' }
    else {
        $voll = git -C $proggs rev-parse --verify --quiet "$($alt.commit)^{commit}" 2>$null
        if ($LASTEXITCODE -ne 0 -or -not $voll) { $grund = "Commit $($alt.commit) nicht eindeutig auflösbar" }
        else {
            git -C $proggs diff --quiet $voll HEAD -- @quellen 2>$null
            if ($LASTEXITCODE -ne 0) { $grund = "$Projekt seit Commit $($alt.commit) geändert" }
            elseif ($I -gt $N) { $grund = "am Handy ist schon vc$I installiert" }
            elseif (Upload-Pruefbar $zielDir) {
                # Ein früherer Lauf kann vor dem Beleg geendet haben. Ein Drive-Problem ist kein Grund für eine neue Version.
                # Ohne -Vordergrund nur nachsehen; fehlt der Beleg, holt ihn der eigenständige Prozess nach.
                $frist = if ($Vordergrund) { $UploadFristMinuten } else { 0 }
                $beleg = Warte-Auf-Upload $apkPfadAlt '' $frist
                if (-not $beleg) { $beleg = Warte-Auf-Upload $manifestPfad '' $frist }
                if ($beleg -and $Vordergrund) { Fehler "$beleg vc$N bleibt unverändert, keine neue Version. Erneut starten, sobald Google Drive wieder hochlädt." }
                if ($beleg) { $belegOffen = $true }
            }
        }
    }
    if (-not $grund -and $belegOffen) {
        $null = Upload-Pruefer
        $alteLaeufer = Lies-Upload-Marker $Projekt
        if ($alteLaeufer) { Beende-Upload $alteLaeufer $Projekt }
        $protokoll = Starte-Upload-Prozess ([ordered]@{ nachholen = $true; commit = "$($alt.commit)"; apkDatei = $alteApk; paket = "$($alt.paket)"; apkCode = $N }) (Join-Path $sperrDir "$($Projekt.ToLowerInvariant()).job-$lauf")
        Aufraeumen
        Write-Host "APK_UPDATE_STATUS=gestartet"
        Write-Host "APK_UPDATE_HINWEIS=vc$N liegt schon im Ordner, der Upload-Beleg wird im Hintergrund nachgeholt. Nicht darauf warten."
        Write-Host "APK_UPDATE_PROTOKOLL=$protokoll"
        exit 0
    }
    if (-not $grund) {
        # Der frühere Lauf endete vor Signal und Aufräumen: Das holt der belegte Stand jetzt nach.
        if (Test-Path $offenMarker) {
            Raeume-Alte-Apks $zielDir $alteApk $alteApk
            Sende-Signal $Projekt "$($alt.paket)" $N
            Remove-Item $offenMarker -Force -ErrorAction SilentlyContinue
        }
        Aufraeumen
        Write-Host "APK_UPDATE_STATUS=already-current"
        Write-Host "APK_UPDATE_BEREIT=$(if (Upload-Pruefbar $zielDir) { 'cloud' } else { 'lokal' }) (bereits veröffentlicht: vc$N aus Commit $($alt.commit); nichts zu tun, kein Commit)"
        Write-Host "APK_UPDATE_DATEI=$apkPfadAlt"
        exit 0
    }
    Write-Host "Hinweis: vc$N ist schon veröffentlicht, aber nicht als unverändert belegbar ($grund)."
}

# --- Entscheidung: veröffentlichen, wenn N > P und N >= I; sonst Versionslog ergänzen -------
# N == I ist erlaubt (Release nach adb-Installation derselben Nummer).
if (-not ($N -gt $P -and $N -ge $I)) {
    $neu = [Math]::Max($P, $I) + 1
    $teile = "$($eintraege[-1].versionName)".Split('.')
    $teile[-1] = [string]([int]($teile[-1] -replace '\D.*$', '') + 1)
    # Notiz = Commits am Projekt seit der letzten Änderung am Versionslog.
    $seit = git -C $proggs log -1 --format=%H -- $logRel 2>$null
    $betreffe = if ($seit) { @(git -C $proggs log --format=%s "$seit..HEAD" -- @quellen 2>$null) } else { @() }
    $notiz = ($betreffe | ForEach-Object { $_ -replace "^$([regex]::Escape($Projekt)):\s*", '' } | Select-Object -First 8) -join '; '
    if (-not $notiz) { $notiz = 'Update bereitgestellt' }
    $eintraege.Add([pscustomobject]@{
        versionCode = $neu
        versionName = $teile -join '.'
        stand       = (Get-Date -Format 'dd.MM.yyyy, HH:mm') + ' Uhr'
        notiz       = $notiz
    })
    Schreibe-Versionslog
    Write-Host "APK_UPDATE_VERSIONSLOG_ERGAENZT=$N->$neu ($logRel)"
    $vorbereitet.Add($logRel)
    Stopp-Vorbereitet
}

# --- Bauen ----------------------------------------------------------------------------------
if (-not $OhneBuild) {
    Write-Host "Baue $Projekt mit :app:$gradleTask ..."
    # Vorwärmen (Werkzeuge/vorwaermen): pausieren und einen laufenden Vorbau abwarten, nie zwei Bauten gleichzeitig.
    $vorwaermen = Join-Path $HOME 'proggs/Werkzeuge/vorwaermen/vorwaermen.py'
    # Windows und Mac (Werkzeuge/vorwaermen); der Linux-Server hat sein eigenes Vorwärmen mit Bau-Sperre im Hook.
    if ((-not $aufUnix -or $IsMacOS) -and (Test-Path -LiteralPath $vorwaermen)) {
        try { if ($IsMacOS) { & python3 $vorwaermen warte } else { & python $vorwaermen warte } } catch { }
    }
    Push-Location $projektDir
    try {
        # Unter Linux über sh: gradlew ist in Git oft nicht als ausführbar markiert, und chmod
        # würde git status verändern (siehe Prüfung auf offene Änderungen oben).
        # --no-configuration-cache: build.gradle.kts liest den Versionslog per JsonSlurper, den der Cache nicht verfolgt;
        # nach einem Eintrag ohne eintrag.py baute der Cache sonst die alte versionCode (StackLabor, 01.12.2026).
        if ($aufUnix) { & sh ./gradlew ":app:$gradleTask" --console=plain --no-configuration-cache } else { & .\gradlew.bat ":app:$gradleTask" --console=plain --no-configuration-cache }
        $exit = $LASTEXITCODE
    } finally { Pop-Location }
    if ($exit -ne 0) { Fehler "Gradle-Build :app:$gradleTask ist fehlgeschlagen (Exit $exit)." }
}

# --- Build-Ausgabe eindeutig über output-metadata.json bestimmen ---------------------------
# Nicht "neueste *.apk": bei mehreren oder liegengebliebenen Dateien wäre die Wahl geraten.
$ausgabeDir = Join-Path $projektDir "app\build\outputs\apk\$apkOrdner"
$metaPfad = Join-Path $ausgabeDir 'output-metadata.json'
if (-not (Test-Path $metaPfad)) { Fehler "output-metadata.json fehlt unter app\build\outputs\apk\$apkOrdner – Build-Ausgabe nicht eindeutig bestimmbar." }
$meta = Get-Content $metaPfad -Raw -Encoding utf8 | ConvertFrom-Json
$elemente = @($meta.elements)
if ($elemente.Count -ne 1 -or "$($elemente[0].type)" -ne 'SINGLE') { Fehler "Build-Ausgabe nicht eindeutig ($($elemente.Count) Elemente; APK-Splits werden nicht unterstützt)." }
if ("$($meta.applicationId)" -ne $erwartetesPaket) { Fehler "Build-Ausgabe gehört zu '$($meta.applicationId)', erwartet '$erwartetesPaket'. Variante prüfen (projekte.json)." }
if ([int]$elemente[0].versionCode -ne $N) { Fehler "Build-Ausgabe hat versionCode $($elemente[0].versionCode), Versionslog $N. Build veraltet?" }
$ausgabeName = "$($elemente[0].outputFile)"
if (-not $ausgabeName -or $ausgabeName -match '[\\/]' -or $ausgabeName.Contains('..')) { Fehler "Ungültiger outputFile-Eintrag in output-metadata.json." }
$apkQuelle = Get-Item -LiteralPath (Join-Path $ausgabeDir $ausgabeName) -ErrorAction SilentlyContinue
if (-not $apkQuelle) { Fehler "APK $ausgabeName aus output-metadata.json fehlt unter app\build\outputs\apk\$apkOrdner." }

# --- Signieren: immer der festgelegte Schlüssel, egal ob Debug- oder Release-Build ---------------
# Jede App bekommt den gemeinsamen Schlüssel – auch wenn Gradle sie schon selbst signiert hat (ein Debug-Build
# nimmt sonst den Debug-Key, den er auf dem Bau-Rechner findet oder zufällig neu anlegt; in der Cloud geschehen bei
# NewsKompass, Aufgaben und Longevity). Nur Apps mit eigenem Schlüssel signiert ihr Gradle-Build selbst mit diesem
# Schlüssel; sie werden nie umsigniert, und eine unsignierte APK ist bei ihnen ein Fehler.
$jobBasis = Join-Path $sperrDir "$($Projekt.ToLowerInvariant()).job-$lauf"
$temp = "$jobBasis.apk"
$script:aufraeumen.Add($temp); $script:aufraeumen.Add("$temp.idsig")
$eigenerKey = @('GenialerWeckerAndroid', 'BestJournalAndroid') -contains $Projekt
if ($eigenerKey) {
    if ($apkQuelle.Name -match 'unsigned') { Fehler "$Projekt muss mit seinem eigenen Schlüssel signiert sein, die APK ist aber unsigniert (signingConfig im Build prüfen)." }
    Copy-Item $apkQuelle.FullName $temp -Force
    $signiert = 'eigener Schlüssel der App (vom Build signiert)'
} else {
    if (-not (Test-Path $keystore)) { Fehler "Gemeinsamer Debug-Key fehlt: $keystore" }
    # apksigner ersetzt eine vorhandene Signatur vollständig.
    & $apksigner sign --ks $keystore --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out $temp $apkQuelle.FullName
    if ($LASTEXITCODE -ne 0) { Fehler "apksigner sign ist fehlgeschlagen." }
    Remove-Item "$temp.idsig" -ErrorAction SilentlyContinue
    $signiert = 'gemeinsamer Schlüssel (vom Skill signiert)'
}

# --- Fakten aus der fertigen APK, nicht aus Gradle ------------------------------------------
$fakten = Badging $temp
if (-not $fakten) { Fehler "aapt2 konnte Paket und Version nicht aus der APK lesen." }
$paket = $fakten.paket
$apkCode = $fakten.code
$apkName = $fakten.name

$certs = & $apksigner verify --print-certs $temp 2>&1
if ($LASTEXITCODE -ne 0) { Fehler "apksigner verify: APK ist nicht gültig signiert." }
$cm = [regex]::Match(($certs -join "`n"), 'certificate SHA-256 digest:\s*([0-9a-fA-F]+)')
if (-not $cm.Success) { Fehler "Signatur-Fingerabdruck nicht lesbar." }
$signatur = $cm.Groups[1].Value.ToLower()

if ($paket -ne $erwartetesPaket) { Fehler "Paket in der APK ist '$paket', erwartet '$erwartetesPaket'. Variante prüfen (projekte.json)." }
if ($apkCode -ne $N) { Fehler "versionCode der APK ($apkCode) passt nicht zum Versionslog ($N). Liest build.gradle.kts den Versionslog? Build veraltet?" }
if ($apkCode -le $P -or $apkCode -lt $I) { Fehler "versionCode $apkCode ist nicht höher als veröffentlicht ($P) bzw. niedriger als installiert ($I)." }

# --- Ablegen, am Mac im eigenständigen Prozess -----------------------------------------------
$sicherName = ($apkName -replace '[^\w\.\-]', '_')
$apkDatei = "$Projekt-$sicherName-vc$apkCode.apk"
$uploadPruefbar = Upload-Pruefbar $zielDir
# Ohne Prüfer kein Beleg: Das soll hier auffallen, nicht erst im Hintergrund.
if ($uploadPruefbar) { $null = Upload-Pruefer }
$veroeffentlichung = [ordered]@{
    temp = $temp; lauf = $lauf; commit = "$commit"; apkDatei = $apkDatei; sha256 = (Get-FileHash $temp -Algorithm SHA256).Hash.ToLower(); groesse = (Get-Item $temp).Length
    signatur = $signatur; signiert = $signiert; paket = $paket; apkCode = $apkCode; apkName = $apkName; apkOrdner = $apkOrdner; alteApk = $alteApk
    verwaistPfade = @($verwaistN | ForEach-Object { $_.datei.FullName }); eintraege = @($eintraege | Select-Object -Last 15); P = $P; I = $I
}

# Erst jetzt ist der neue Stand gebaut und geprüft: Der alte Upload weicht ihm.
$upload = Lies-Upload-Marker $Projekt
if ($upload) {
    Write-Host "APK_UPDATE_ERSETZT=Upload von $($upload.apkDatei) abgebrochen, der neue Stand wird veröffentlicht"
    Beende-Upload $upload $Projekt
    # Der alte Upload kann währenddessen fertig geworden sein.
    $jetztStand = 0
    try { $jetztStand = [int](Get-Content -LiteralPath $manifestPfad -Raw -Encoding utf8 | ConvertFrom-Json).versionCode } catch { }
    if ($jetztStand -ge $apkCode) { Fehler "vc$jetztStand wurde gerade veröffentlicht, die neue APK hat vc$apkCode. Skript erneut starten, es hebt die Version an." }
}

if ($uploadPruefbar -and -not $Vordergrund) {
    $protokoll = Starte-Upload-Prozess $veroeffentlichung $jobBasis
    # Die APK gehört jetzt dem Upload-Prozess.
    $null = $script:aufraeumen.Remove($temp)
    Aufraeumen
    Write-Host "APK_UPDATE_STATUS=gestartet"
    Write-Host "APK_UPDATE_VERSION=$apkName (versionCode $apkCode, vorher veröffentlicht: $P, am Handy: $I)"
    Write-Host "APK_UPDATE_PROTOKOLL=$protokoll"
    Write-Host "APK_UPDATE_HINWEIS=Der Upload läuft eigenständig weiter, auch nach dem Schließen der Sitzung. Nicht darauf warten."
    exit 0
}
Veroeffentlichen ([pscustomobject]$veroeffentlichung) $uploadPruefbar
