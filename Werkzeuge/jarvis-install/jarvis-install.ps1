# Installiert eine Jarvis-APK per adb (Tunnel, WLAN, notfalls Kabel), aber erst nach Rückfrage in Jarvis:
# Ein Overlay über jeder App bietet „Sofort“ oder „In 1 bis 5 Minuten“, damit eine laufende Aufnahme nicht abbricht.
# Ohne Antwort wird nach 30 Sekunden installiert. Die APK liegt schon vor der Frage in einer Installationssitzung am
# Handy, damit „Sofort“ wirklich sofort installiert: Nach der Antwort fehlt nur noch das Abschließen der Sitzung.
# Jarvis verlangt seinen Pflicht-Teil (assets/freigabe-teil.apk in der APK): Nacktes adb install lehnt Android deshalb
# mit INSTALL_FAILED_MISSING_SPLIT ab, nur dieses Skript und UpdateStation installieren ihn mit und stellen die Frage.
# Aufruf: jarvis-install.ps1 <apk> [-Ziel handy|tablet] [-Geraet <adb-Adresse>]
# -Ziel wählt das Gerät über seine feste Seriennummer aus Werkzeuge/adb-wlan/geraete.json (Vorgabe handy = Fold 8,
# tablet = Tab S9 „Jarvis Tablet“). Sind beide verbunden, landet die APK nie auf dem falschen Gerät.
# Seit 1.8.979 wie jarvis-install.sh für jede App: Paket und App-Name kommen aus der APK (aapt2), das Fenster und die Ansage
# nennen den echten Namen und unterscheiden Update und Erstinstallation. Pflicht-Teil, Stand-Prüfung gegen origin/main und
# Aufwecken nur bei Jarvis. Mehrere APKs gemeinsam (eine Sammelfrage) gehen über jarvis-install.sh bzw. auf-beide.sh.
# Was ohne Antwort passiert:
#   - Fenster erscheint, niemand tippt: Es schließt nach 30 Sekunden, das Skript liest die Antwortdatei noch einmal
#     (nach einem Verbindungsabriss erst neu verbinden, bis zu 30 Sekunden) und installiert dann sofort.
#   - Gerät danach nicht mehr erreichbar: nichts installiert, Status fehler.
#   - Fenster kann nicht erscheinen oder meldet sich nicht binnen 20 Sekunden: andere Apps ohne Frage installieren, Jarvis nicht;
#     fehlt Jarvis am Gerät ganz oder ist es älter als 1.8.977, andere Apps ebenfalls ohne Frage.
# Letzte Zeile JARVIS_INSTALL_STATUS: installiert oder fehler.
param([Parameter(Mandatory)][string]$Apk, [string]$Geraet = "", [string]$Ziel = "handy")

$jarvis = "de.frank.jarvis"
$paket = $jarvis
$appName = "Jarvis"
$fenster = "$jarvis/.ui.InstallFrageDienst"
$antwort = "/sdcard/Android/data/$jarvis/files/install-antwort.txt"
# Fenster mit App-Namen ab Jarvis 1.8.977 (versionCode 988).
$fensterNameAb = 988
$frageOffen = $false
# Am Handy immer nur ein Lauf: Zwischendatei, Antwortdatei und Overlay gibt es dort je nur einmal, auch über mehrere Rechner hinweg.
$sperre = "/data/local/tmp/jarvis-install.sperre"
$sperreFristS = 900
$sperreMein = $false
$zwischenlager = "/data/local/tmp/jarvis-install.apk"
$teilImApk = "assets/freigabe-teil.apk"
$teilDatei = ""
# Frist des Overlays plus Reserve; sie zählt ab seiner Meldung „offen“, damit jeder Tipp im sichtbaren Fenster noch gilt.
$warteS = 33
$meldefristS = 20
$sitzung = ""
$abgeschlossen = $false
$serie = ""
$wlanSkript = Join-Path (Split-Path $PSScriptRoot) "adb-wlan\adb-wlan.ps1"
# pwsh wie überall; nur ohne pwsh (reines Windows PowerShell) dessen eigene Shell, sonst schlüge die Neuverbindung still fehl.
$psExe = if (Get-Command pwsh -ErrorAction SilentlyContinue) { "pwsh" } else { "powershell.exe" }

function Ende([string]$status, [string]$text = "") {
    if ($text) { "JARVIS_INSTALL_STATUS=$status ($text)" } else { "JARVIS_INSTALL_STATUS=$status" }
    if ($schnapp) { Remove-Item $schnapp -Force -ErrorAction SilentlyContinue }
    if ($status -eq "fehler") { exit 1 }
    exit 0
}

if (-not (Test-Path $Apk)) { Ende fehler "APK nicht gefunden: $Apk" }
$argApk = $Apk
# Schnappschuss: Ein paralleler Bau überschreibt app\build\… sonst mitten im Lauf (Basis und Pflicht-Teil aus zwei Bauten, 21.11.2026).
$schnapp = Join-Path ([IO.Path]::GetTempPath()) ("jarvis-install-" + [guid]::NewGuid().ToString("N") + ".apk")
try { Copy-Item $Apk $schnapp -ErrorAction Stop; $Apk = $schnapp } catch { Ende fehler "APK ließ sich nicht sichern" }
$adb = @($env:ADB, "$env:ANDROID_HOME\platform-tools\adb.exe", "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe", (Get-Command adb -ErrorAction SilentlyContinue).Source) |
    Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $adb) { Ende fehler "adb nicht gefunden" }
# Paket, Name und versionCode der App aus der APK. aapt2 schreibt UTF-8: sonst würden Umlaute im Namen verstümmelt.
$aapt2 = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools\*\aapt2.exe", "$env:ANDROID_HOME\build-tools\*\aapt2.exe" -ErrorAction SilentlyContinue |
    Sort-Object { try { [version]$_.Directory.Name } catch { [version]"0.0" } } | Select-Object -Last 1
$apkCode = 0
$apkVersion = ""
$gelesen = $false
if ($aapt2) {
    $altKodierung = [Console]::OutputEncoding
    try {
        [Console]::OutputEncoding = [Text.Encoding]::UTF8
        $badging = @(& $aapt2.FullName dump badging $Apk 2>$null)
    }
    finally { [Console]::OutputEncoding = $altKodierung }
    $kopf = $badging | Select-Object -First 1
    if ($kopf -match "^package: name='([^']+)'") { $paket = $Matches[1]; $appName = $paket; $gelesen = $true }
    if ($kopf -match "versionCode='(\d+)'") { $apkCode = [int]$Matches[1] }
    if ($kopf -match "versionName='([^']*)'") { $apkVersion = $Matches[1] }
    $label = $badging | Where-Object { $_ -match "^application-label:'(.*)'$" } | Select-Object -First 1
    if ($label -and $label -match "^application-label:'(.*)'$") {
        # Anführungszeichen und Shell-Zeichen würden den Aufruf am Gerät brechen; „|“ trennt dort Namen der Sammelfrage.
        $name = $Matches[1] -replace '[''"\\$`|]', ''
        if ($name.Trim()) { $appName = $name.Trim() }
    }
}
if (-not $gelesen) {
    # Ohne lesbares Paket gilt nur eine Jarvis-APK als Jarvis, alles andere bricht ab.
    if ($argApk -match '[\\/]Jarvis[\\/]app[\\/]' -or (Split-Path $argApk -Leaf) -match '^[Jj]arvis.*\.apk$') { $paket = $jarvis; $appName = "Jarvis" }
    else { Ende fehler "Paket der APK nicht lesbar (aapt2 fehlt oder scheitert): $argApk" }
}
$istJarvis = $paket -eq $jarvis
# Delta wie am Mac (Werkzeuge/apk-delta, braucht Git Bash mit python3): nur geänderte Einträge statt 136 MB über die Leitung.
$gitBash = "C:\Program Files\Git\bin\bash.exe"
$deltaSh = (Join-Path (Split-Path $PSScriptRoot) "apk-delta\delta-push.sh").Replace('\', '/')
$apkUnix = (Resolve-Path $Apk).Path.Replace('\', '/')

# Feste Seriennummer des Zielgeräts: Ohne sie (Datei fehlt, altes Repo) gilt wie früher das erste verbundene Gerät.
$geraeteDatei = Join-Path (Split-Path $PSScriptRoot) "adb-wlan\geraete.json"
$zielSerie = ""
if (Test-Path $geraeteDatei) {
    $register = Get-Content $geraeteDatei -Raw -Encoding utf8 | ConvertFrom-Json
    if (-not $register.$Ziel) { Ende fehler "Ziel '$Ziel' steht nicht in $geraeteDatei" }
    $zielSerie = "$($register.$Ziel.serial)".Trim()
}
elseif ($Ziel -ne "handy") { Ende fehler "geraete.json fehlt, Ziel '$Ziel' unbekannt" }

function Ist-Ziel([string]$adresse) {
    if (-not $zielSerie) { return $true }
    return ((& $adb -s $adresse shell getprop ro.serialno 2>$null | Out-String).Trim() -eq $zielSerie)
}
# WLAN oder Tunnel (IP:Port) vor Kabel; ohne Verbindung einmal das WLAN-Werkzeug fragen. Nur das Zielgerät zählt.
function Waehle-Geraet {
    $bereit = @(& $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\sdevice$" } | ForEach-Object { ($_ -split "\s+")[0] } | Where-Object { Ist-Ziel $_ })
    # WLAN im selben Netz vor Tunnel (10.8.0.x): große APKs laufen dort um ein Vielfaches schneller (16.12.2026).
    $netz = @($bereit | Where-Object { $_ -match ":\d+$" } | Sort-Object { $_ -like "10.8.0.*" }) | Select-Object -First 1
    if ($netz) { return $netz }
    return $bereit | Select-Object -First 1
}
function Verbinde {
    if ($script:Geraet -and (& $adb -s $script:Geraet get-state 2>$null) -eq "device" -and (Ist-Ziel $script:Geraet)) { return $true }
    $script:Geraet = ""
    $script:Geraet = Waehle-Geraet
    if ($script:Geraet) { return $true }
    # Läuft gleichzeitig ein zweites jarvis-install (Handy und Tablet parallel), bräche ein adb-Neustart durch das
    # WLAN-Werkzeug dessen Übertragung ab (Sitzung 05.12.2026): dann nur neu verbinden lassen, nicht neu starten.
    if (-not (Andere-Installation)) { & $psExe -NoProfile -ExecutionPolicy Bypass -File $wlanSkript -Geraet $Ziel *> $null }
    $script:Geraet = Waehle-Geraet
    return [bool]$script:Geraet
}
function Andere-Installation {
    try {
        return [bool](Get-CimInstance Win32_Process -Filter "Name LIKE 'p%sh%.exe'" -ErrorAction Stop |
            Where-Object { $_.ProcessId -ne $PID -and $_.CommandLine -like '*jarvis-install.ps1*' })
    } catch { return $false }
}
function Handy { (& $adb -s $script:Geraet shell @args 2>&1 | Out-String).Trim() }
# Nach einer Wartezeit (Frist, gewählte Minuten) kann der Tunnel kurz weg sein: bis zu 30 Sekunden neu verbinden,
# aber nur zurück zum selben Gerät, denn die Sitzung gilt nur dort.
function Verbinde-Geduldig {
    $bis = (Get-Date).AddSeconds(30)
    while ($true) {
        if ((Verbinde) -and (Handy getprop ro.serialno) -eq $script:serie) { return $true }
        if ((Get-Date) -ge $bis) { return $false }
        Start-Sleep -Seconds 2
    }
}
# Lange Läufe (Upload durch den Tunnel, dann bis zu 5 Minuten Wartezeit) dürfen nie als verwaist gelten.
function Frische-Sperre { if ($script:sperreMein) { Handy touch $sperre | Out-Null } }
function Nimm-Sperre {
    $bis = [DateTimeOffset]::Now.ToUnixTimeSeconds() + $sperreFristS + 60
    $gemeldet = $false
    while (Handy mkdir $sperre) {
        # Ein abgestürzter Lauf hinterlässt die Sperre: Älter als jeder echte Lauf heißt verwaist.
        $alter = 0
        try { $alter = [long](Handy date +%s) - [long](Handy stat -c %Y $sperre) } catch { }
        # Abgebrochener Lauf auf diesem Rechner (Prozess tot): sofort frei statt 15 Minuten warten.
        $eigner = (Handy cat "$sperre/eigner") -split ' '
        $tot = $eigner.Count -eq 2 -and $eigner[0] -eq $env:COMPUTERNAME -and -not (Get-Process -Id ([int]($eigner[1] -replace '\D', '0')) -ErrorAction SilentlyContinue)
        if ($alter -gt $sperreFristS -or $tot) { Handy rm -rf $sperre | Out-Null; continue }
        if ([DateTimeOffset]::Now.ToUnixTimeSeconds() -ge $bis) { Ende fehler "Eine andere Jarvis-Installation blockiert das Handy" }
        if (-not $gemeldet) { "Eine andere Jarvis-Installation läuft, warte ..." | Write-Host; $gemeldet = $true }
        Start-Sleep -Seconds 3
        if (-not (Verbinde)) { Ende fehler "Gerät ($Ziel) nicht erreichbar" }
    }
    $script:sperreMein = $true
    Handy "echo '$($env:COMPUTERNAME) $PID' > $sperre/eigner" | Out-Null
    # Ohne innere Anführungszeichen: Das Muster muss die Shell am Gerät auflösen (PowerShell globbt native Argumente nicht).
    Handy rm -f "/data/local/tmp/jarvis-install*.apk" | Out-Null
}
function Installiere {
    # Nach einem Verbindungsabriss kann die Adresse wechseln (WLAN, Tunnel); die Sitzung gilt aber nur auf diesem Gerät.
    if (-not (Verbinde-Geduldig)) {
        if (Verbinde) { Ende fehler "anderes Gerät verbunden, Sitzung gehört zu $script:serie" }
        Ende fehler "Gerät ($Ziel) nicht erreichbar"
    }
    $ausgabe = Handy pm install-commit $script:sitzung
    $ausgabe
    if ($ausgabe -match "(?m)^Success") {
        $script:abgeschlossen = $true
        # Diese APK ist jetzt die Basis am Gerät: fürs nächste Delta merken.
        if (Test-Path $gitBash) { & $gitBash -c "export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*'; source '$deltaSh' && delta_merken '$apkUnix' '$paket'" *> $null }
        # Samsung startet Jarvis nach dem Update nicht immer von selbst (war die App vorn, fehlten Dienst und Verbindung bis zum
        # nächsten Öffnen): den Prozess wecken. Ältere Fassungen kennen die Aktion nicht, dann passiert nichts.
        if ($istJarvis) { Handy am broadcast -a de.frank.jarvis.AUFWACHEN -p $jarvis | Out-Null }
        Ende installiert $script:Geraet
    }
    Ende fehler "Installation gescheitert: $ausgabe"
}

# Eine ausdrücklich genannte Adresse muss zum Ziel passen: Sonst landete die APK stillschweigend auf dem anderen Gerät.
if ($Geraet -and $zielSerie -and (& $adb -s $Geraet get-state 2>$null) -eq "device" -and -not (Ist-Ziel $Geraet)) {
    Ende fehler "Die Adresse $Geraet gehört laut geraete.json nicht zum Ziel '$Ziel'. Das gemeinte Gerät mit -Ziel handy oder -Ziel tablet nennen."
}

try {
    if (-not (Verbinde)) { Ende fehler "Gerät ($Ziel) nicht erreichbar" }
    $serie = Handy getprop ro.serialno
    # Erstinstallation oder Update: Nur so nennt das Fenster den richtigen Satz.
    $erst = -not ((Handy pm path $paket) -match "(?m)^package:")
    # Diese Zeile liest auch der Jarvis-Hook (Meldung „📲 Auf dem Handy installiert …: <Name> <Version>“).
    "App: $appName$(if ($apkVersion) { " $apkVersion" }) ($paket), $(if ($erst) { 'Erstinstallation' } else { 'Update' })"
    Nimm-Sperre

    # Vor dem minutenlangen Hochladen: Ist am Gerät schon eine neuere Fassung (eine parallele Sitzung hat installiert), lehnt
    # Android am Ende mit INSTALL_FAILED_VERSION_DOWNGRADE ab. Dann sofort mit klarem Hinweis abbrechen.
    if ($apkCode -gt 0) {
        $amGeraet = 0; if ((Handy dumpsys package $paket) -match "versionCode=(\d+)") { $amGeraet = [int]$Matches[1] }
        if ($apkCode -gt 0 -and $amGeraet -gt $apkCode) {
            Ende fehler "Am Gerät ist schon versionCode $amGeraet, die APK hat erst $apkCode (vermutlich hat eine parallele Sitzung installiert): Stand holen, Version anheben, neu bauen"
        }
        # Liegt auf origin/main schon eine neuere Jarvis-Fassung (parallele Sitzung baut und installiert sie), wäre das Hochladen vergeudet.
        $repo = Split-Path (Split-Path $PSScriptRoot)
        if ($istJarvis) { git -C $repo fetch -q origin main 2>$null }
        $mainCode = 0; if ($istJarvis) { try { $mainCode = [int]((git -C $repo show origin/main:Jarvis/app/src/main/assets/versionslog.json 2>$null | Out-String | ConvertFrom-Json).eintraege[-1].versionCode) } catch { } }
        if ($apkCode -gt 0 -and $mainCode -gt $apkCode) {
            Ende fehler "Auf origin/main liegt schon Jarvis versionCode $mainCode, die APK hat erst $apkCode (parallele Sitzung): nicht hochladen; Stand holen und neu bauen oder die andere Sitzung installieren lassen"
        }
    }

    "Lade $appName vorab aufs Gerät über $Geraet ..."
    $global:LASTEXITCODE = 1
    # MSYS_NO_PATHCONV: Sonst macht Git Bash aus /data/local/tmp/… beim Aufruf von adb.exe „C:/Program Files/Git/data/local/tmp/…“.
    # delta_push überträgt bei fehlendem Delta schon selbst die ganze APK (lz4, dann ohne): Ohne Git Bash hier dasselbe.
    if (Test-Path $gitBash) { & $gitBash -c "export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*'; source '$deltaSh' && delta_push '$($adb.Replace('\', '/'))' '$Geraet' '$apkUnix' '$zwischenlager' '$paket'" | Write-Host }
    else {
        # lz4 spart über den Tunnel rund ein Sechstel der Übertragung; ältere adb ohne -z: ohne Kompression.
        & $adb -s $Geraet push -z lz4 $Apk $zwischenlager *> $null
        if ($LASTEXITCODE -ne 0) { & $adb -s $Geraet push $Apk $zwischenlager *> $null }
    }
    if ($LASTEXITCODE -ne 0) {
        # Hängender Tunnel (10.8.0.7): Das WLAN-Werkzeug verbindet neu, oft direkt im LAN (belegt 11.11.2026: zweiter Versuch
        # über 192.168.0.197 gelungen); dann ein zweiter Versuch am selben Handy.
        & $psExe -NoProfile -ExecutionPolicy Bypass -File $wlanSkript -Geraet $Ziel *> $null
        $script:Geraet = Waehle-Geraet
        # pwsh, adb devices und getprop setzen LASTEXITCODE auf 0: Ohne zweiten Push muss er wieder als gescheitert gelten.
        $selbesHandy = $Geraet -and (Handy getprop ro.serialno) -eq $serie
        $global:LASTEXITCODE = 1
        if ($selbesHandy) { "Neuer Versuch über $Geraet ..."; & $adb -s $Geraet push $Apk $zwischenlager *> $null }
    }
    if ($LASTEXITCODE -ne 0) { Ende fehler "APK ließ sich nicht aufs Handy laden" }
    $groesse = (Get-Item $Apk).Length
    # Ältere Jarvis-APKs haben den Teil noch nicht und brauchen ihn auch nicht.
    $teilGroesse = 0
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $Apk).Path)
    try {
        $eintrag = if ($istJarvis) { $zip.GetEntry($teilImApk) } else { $null }
        if ($eintrag) {
            $teilDatei = [System.IO.Path]::GetTempFileName()
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($eintrag, $teilDatei, $true)
            $teilGroesse = (Get-Item $teilDatei).Length
        }
    }
    finally { $zip.Dispose() }
    $ausgabe = Handy pm install-create -r -S ($groesse + $teilGroesse)
    if ($ausgabe -notmatch "\[(\d+)\]") { Ende fehler "Installationssitzung ließ sich nicht anlegen: $ausgabe" }
    $sitzung = $Matches[1]
    $ausgabe = Handy pm install-write -S $groesse $sitzung base.apk $zwischenlager
    Handy rm -f $zwischenlager | Out-Null
    if ($ausgabe -notmatch "(?m)^Success") { Ende fehler "APK ließ sich nicht in die Sitzung schreiben: $ausgabe" }
    if ($teilDatei) {
        & $adb -s $Geraet push -z lz4 $teilDatei $zwischenlager *> $null
        if ($LASTEXITCODE -ne 0) { & $adb -s $Geraet push $teilDatei $zwischenlager *> $null }
        if ($LASTEXITCODE -ne 0) { Ende fehler "Pflicht-Teil ließ sich nicht aufs Handy laden" }
        $ausgabe = Handy pm install-write -S $teilGroesse $sitzung freigabe.apk $zwischenlager
        Handy rm -f $zwischenlager | Out-Null
        if ($ausgabe -notmatch "(?m)^Success") { Ende fehler "Pflicht-Teil ließ sich nicht in die Sitzung schreiben: $ausgabe" }
    }

    $kennung = "$([DateTimeOffset]::Now.ToUnixTimeSeconds())-$PID"
    Handy rm -f $antwort | Out-Null
    Frische-Sperre
    # Für andere Apps braucht es Jarvis ab 1.8.977: Ältere Fassungen nennten sonst „Jarvis“ statt der App.
    if (-not $istJarvis) {
        $jv = 0; if ((Handy dumpsys package $jarvis) -match "versionCode=(\d+)") { $jv = [int]$Matches[1] }
        if ($jv -lt $fensterNameAb) {
            "Jarvis am Gerät ist zu alt oder fehlt ($(if ($jv) { $jv } else { 'keins' })), installiere $appName ohne Rückfrage."
            Installiere
        }
    }
    # Einfache Anführungszeichen für die Shell am Gerät: Namen mit Leerzeichen bleiben ein Wert.
    $start = Handy am start-foreground-service -n $fenster --es kennung $kennung --es app "'$appName'" --ez erst $(if ($erst) { 'true' } else { 'false' })
    if ($start -cmatch "Not found") {
        # Jarvis fehlt am Gerät oder kennt das Overlay noch nicht: nur dann ohne Rückfrage.
        "Jarvis am Gerät hat das Installationsfenster nicht, installiere ohne Rückfrage."
        Installiere
    }
    if ($start -match "(?m)^Error.*") { Ende fehler "Overlay ließ sich nicht öffnen: $($Matches[0])" }
    $frageOffen = $true

    $startZeit = Get-Date
    $meldungBis = $startZeit.AddSeconds($meldefristS)
    $bis = $null
    $wahl = ""
    while ($true) {
        $jetzt = Get-Date
        if ($bis -and $jetzt -ge $bis) { break }
        if (-not $bis -and $jetzt -ge $meldungBis) {
            # Erst neu verbinden und die Datei noch einmal lesen: Ein kurzer Abriss sähe sonst aus wie ein fehlendes Fenster.
            if (-not (Verbinde-Geduldig)) { Ende fehler "Gerät nach dem Öffnen der Frage nicht mehr erreichbar, nicht installiert" }
            $zeile = Handy cat $antwort
            if ($zeile -eq "$kennung offen") {
                # Das Fenster öffnete frühestens mit dem Start: Seine Frist endet spätestens $warteS Sekunden danach.
                $bis = $startZeit.AddSeconds($warteS)
                "Overlay geöffnet, warte auf Antwort ..."
                continue
            }
            if ($zeile -match "^$([regex]::Escape($kennung)) ([0-5])$") { $wahl = $Matches[1]; $frageOffen = $false; break }
            # Andere Apps dürfen nicht an einem hängenden Jarvis scheitern (abgeglichene Apps brauchen gleiche Fassungen).
            if ($istJarvis) { Ende fehler "Overlay hat sich nicht gemeldet, nicht installiert" }
            "Jarvis-Fenster hat sich nicht gemeldet, installiere $appName ohne Rückfrage."
            Installiere
        }
        $zeile = Handy cat $antwort
        if ($zeile -eq "$kennung offen") {
            if (-not $bis) {
                $bis = $jetzt.AddSeconds($warteS)
                "Overlay geöffnet, warte auf Antwort ..."
            }
        }
        elseif ($zeile -eq "$kennung fehler") {
            $frageOffen = $false
            if ($istJarvis) { Ende fehler "Overlay konnte nicht erscheinen, nicht installiert" }
            "Jarvis-Fenster konnte nicht erscheinen, installiere $appName ohne Rückfrage."
            Installiere
        }
        elseif ($zeile.StartsWith("$kennung ")) { $wahl = $zeile.Substring($kennung.Length + 1); $frageOffen = $false; break }
        Start-Sleep -Milliseconds 200
    }

    # Keine Antwort gelesen: Ein Verbindungsabriss während der Frist darf eine gewählte Zeit nie überspringen. Deshalb vor dem
    # automatischen Start neu verbinden und die Antwortdatei noch einmal lesen. Erst wenn sie nichts enthält, gilt „keine Antwort“.
    if (-not $wahl) {
        if (-not (Verbinde-Geduldig)) { Ende fehler "Gerät nach der Frage nicht mehr erreichbar, nicht installiert" }
        $zeile = Handy cat $antwort
        if ($zeile -match "^$([regex]::Escape($kennung)) ([0-5])$") { $wahl = $Matches[1] }
        # Das Fenster schließt sich mit der Frist selbst; ein Tipp danach zählt dort nicht mehr.
        $frageOffen = $false
    }

    switch -Regex ($wahl) {
        "^$" { "Keine Antwort: installiere jetzt."; break }
        "^0$" { "Gewählt: Sofort"; break }
        "^[1-5]$" {
            "Gewählt: in $wahl Minute(n), Installation um $((Get-Date).AddMinutes([int]$wahl).ToString('HH:mm')) Uhr"
            # In Schritten warten und dabei die Sperre frisch halten; ein kurzer Abriss währenddessen ist kein Fehler.
            for ($m = 0; $m -lt [int]$wahl; $m++) { Start-Sleep -Seconds 60; if (Verbinde) { Frische-Sperre } }
            break
        }
        default { Ende fehler "unbekannte Antwort: $wahl" }
    }
    Installiere
}
finally {
    if ($teilDatei) { Remove-Item $teilDatei -Force -ErrorAction SilentlyContinue }
    Remove-Item $schnapp -Force -ErrorAction SilentlyContinue
    # Auch bei Abbruch: Die Sitzung hält sonst die ganze APK am Handy, bis Android sie Tage später entsorgt.
    # Nach einem Verbindungsabriss erst neu verbinden; auf einem anderen Gerät gehört uns dort nichts.
    if ($sperreMein -and (Verbinde) -and (Handy getprop ro.serialno) -eq $serie) {
        if ($sitzung -and -not $abgeschlossen) { Handy pm install-abandon $sitzung | Out-Null }
        # Abbruch während der Frage: Das Fenster soll nicht weiter fragen, wenn niemand mehr wartet.
        if ($frageOffen) { Handy am stop-service -n $fenster | Out-Null }
        Handy rm -f $zwischenlager $antwort | Out-Null
        Handy rm -rf $sperre | Out-Null
    }
}
