# Jarvis-PC-Brücke: holt Programmieraufträge vom Jarvis-Relay ab und startet dafür am PC eine Claude-Code-Sitzung
# mit Remote Control. Frank sieht sie in der Claude-App unter Code und kann mitlesen oder Rückfragen beantworten.
#
# Ablauf: Dauerschleife GET https://<Server>/pc/auftrag (Long-Polling, bis 25 s). Solange das Skript fragt, gilt der PC
# beim Relay als da, und Jarvis schickt Aufträge hierher statt in die Cloud. Ist der PC aus, nimmt Jarvis die Cloud.
# Start: Aufgabenplanung „JarvisPcBruecke“ bei der Anmeldung (einrichten.ps1). Zugang aus ~/SK/Jarvis/relay.properties.
#
# Sitzung: Profil Minimal, Schnellmodus, Claude Opus 5.6 (1M), Effort High (Franks Vorgabe vom 15.10.2026), siehe unten.
# Anmeldung: Jede Abfrage trägt den lokalen Anmeldestand von Claude Code (X-Jarvis-Anmeldung: lokal, abgemeldet, unbekannt,
# dazu die Prüfzeit), wie die Mac-Brücke: `claude auth status` im Profilordner, höchstens alle fünf Minuten und frisch vor
# jedem Start, nur „loggedIn“. Abgemeldet startet keine Sitzung (Quittung mit anmeldung_fehlt, das Handy nimmt nicht die Cloud).

$ErrorActionPreference = 'Stop'
$Profil = 'minimal'
$Modus = 'schnell'
# Alias statt fester Kennung (Franks Regel vom 19.12.2026): Claude Code nimmt damit immer das neueste Opus mit 1M-Kontext.
$Modell = 'opus[1m]'
# Wählt Frank beim Start „Sol 6.2“: Codex CLI über den OpenLauncher (Franks Vorgabe vom 22.10.2026), Profil, Modus und Effort wie oben.
$ModellSol = 'gpt-6.2-sol'
$Effort = 'high'
$proggs = Join-Path $env:USERPROFILE 'proggs'
$protokoll = Join-Path $env:LOCALAPPDATA 'JarvisPcBruecke\bruecke.log'
New-Item -ItemType Directory -Force -Path (Split-Path $protokoll) | Out-Null

function Schreib([string]$text) {
    $zeile = "$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') $text"
    try {
        if ((Test-Path $protokoll) -and (Get-Item $protokoll).Length -gt 1MB) { Move-Item $protokoll "$protokoll.alt" -Force }
        Add-Content -Path $protokoll -Value $zeile -Encoding utf8
    } catch { }
}

# Nur eine Brücke je Anmeldung.
$sperre = [System.Threading.Mutex]::new($false, 'Local\JarvisPcBruecke')
# Wurde die Vorgängerin hart beendet (einrichten.ps1 nach Rangwechsel), ist die Sperre verwaist: dann gehört sie jetzt uns.
try { $habeSperre = $sperre.WaitOne(0) } catch {
    if ($_.Exception -is [System.Threading.AbandonedMutexException] -or $_.Exception.InnerException -is [System.Threading.AbandonedMutexException]) { $habeSperre = $true } else { throw }
}
if (-not $habeSperre) { exit 0 }

function Lies-Zugang {
    $datei = Join-Path $env:USERPROFILE 'SK\Jarvis\relay.properties'
    $werte = @{}
    foreach ($zeile in Get-Content $datei) {
        if ($zeile -match '^\s*([^#=]+?)\s*=\s*(.*)$') { $werte[$Matches[1]] = $Matches[2].Trim() }
    }
    if (-not $werte.host -or -not $werte.token) { throw "host oder token fehlt in $datei" }
    return $werte
}

function Finde-Claude {
    $kandidaten = @(
        (Join-Path $env:USERPROFILE '.local\bin\claude.exe'),
        (Join-Path $env:APPDATA 'npm\node_modules\@anthropic-ai\claude-code\bin\claude.exe')
    ) + @(Get-Command claude.exe -All -ErrorAction SilentlyContinue | ForEach-Object Source)
    $treffer = $kandidaten | Where-Object { $_ -and (Test-Path -LiteralPath $_ -PathType Leaf) } | Select-Object -First 1
    if (-not $treffer) { throw 'Keine Claude-Code-Installation gefunden.' }
    return $treffer
}

# Aufträge, Startskripte und Hook-Zustände bleiben sonst für immer liegen, samt dem vollen Auftragstext in %TEMP%.
# 14 Tage: Kein Warter lebt länger als 12 h, und so alte Sitzungen laufen nicht mehr.
function Raeume-Auf {
    $grenze = (Get-Date).AddDays(-14)
    $muster = @(
        @{ Ordner = (Join-Path $env:TEMP 'JarvisPcBruecke'); Namen = @('auftrag-*.txt', 'start-*.ps1', 'settings-*.json') },
        @{ Ordner = (Split-Path $protokoll); Namen = @('hook-*.json', 'hook-*.json.*.tmp', 'hook-*.sperre', 'hook-*.lock', 'puls-*.txt', 'warter-*.pid',
            'lokal-*.hook', 'jarvis-*.sitzung', 'entfernt-*') }
    )
    foreach ($m in $muster) {
        foreach ($name in $m.Namen) {
            Get-ChildItem -LiteralPath $m.Ordner -Filter $name -File -ErrorAction SilentlyContinue |
                Where-Object { $_.LastWriteTime -lt $grenze } | Remove-Item -Force -ErrorAction SilentlyContinue
        }
    }
}

# Der OpenLauncher-Ausgabeordner hängt am Zielframework (net8.0-windows…): suchen statt fest verdrahten, sonst landete
# nach einem Framework-Wechsel jeder Auftrag im Notweg.
function Finde-OpenLauncher {
    $wurzel = Join-Path $proggs 'OpenLauncher\bin\Release'
    Get-ChildItem -LiteralPath $wurzel -Filter 'OpenLauncher.exe' -File -Recurse -Depth 3 -ErrorAction SilentlyContinue |
        Where-Object { $_.Directory.Name -eq 'win-x64' } | Sort-Object LastWriteTime -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}

# Dieselben Hooks wie OpenLauncherService.JarvisHooks(), nur für den Notweg: Ohne sie sähe Jarvis von der Sitzung nichts.
function Jarvis-Hooks {
    $skript = (Join-Path $proggs 'Jarvis\werkzeuge\pc-bruecke\jarvis_hook.py').Replace('\', '/')
    $befehl = "python `"$skript`""
    function Eintrag($matcher, $art, $timeout, [bool]$hintergrund = $false) {
        $hook = [ordered]@{ type = 'command'; command = "$befehl $art"; timeout = $timeout }
        if ($hintergrund) { $hook.async = $true }
        $e = [ordered]@{ hooks = @($hook) }
        if ($null -ne $matcher) { $e.matcher = $matcher }
        return $e
    }
    $warter = [ordered]@{ hooks = @([ordered]@{ type = 'command'; command = "$befehl warte"; timeout = 43200;
                asyncRewake = $true; rewakeSummary = 'Nachtrag von Frank über Jarvis' }) }
    return [ordered]@{
        PostToolUse        = @(Eintrag '*' 'post' 15 $true)
        PostToolUseFailure = @(Eintrag 'Bash|PowerShell' 'post' 15 $true)
        # Den Warter vor jedem Werkzeug bringt das Profil mit (nachwarter; der Notweg setzt CLAUDE_CONFIG_DIR aufs Profil): hier nicht doppelt.
        PreToolUse         = @((Eintrag 'AskUserQuestion' 'frage' 660), (Eintrag '*' 'puls' 10 $true))
        Stop               = @((Eintrag $null 'stop' 660), $warter)
        StopFailure        = @(Eintrag $null 'fehlschlag' 30)
        SessionStart       = @($warter)
    }
}

$anmeldung = @{ stand = 'unbekannt'; zeit = 0 }
$authProzess = $null
$authDatei = Join-Path $env:TEMP 'JarvisPcBruecke\auth-status.json'

# claude auth status als eigener Prozess mit Ausgabe in eine Datei: mit Zeitlimit, und Text auf stderr bricht unter
# Windows PowerShell 5.1 nichts ab. Der Profilordner kommt über die geerbte Umgebung.
function Starte-AuthStatus {
    $claude = Finde-Claude
    $alt = $env:CLAUDE_CONFIG_DIR
    $env:CLAUDE_CONFIG_DIR = Join-Path $proggs "OpenLauncher\Profiles\ClaudeCode\$Profil"
    try {
        Remove-Item -LiteralPath $authDatei -ErrorAction SilentlyContinue
        return Start-Process -FilePath $claude -ArgumentList @('auth', 'status', '--json') -RedirectStandardOutput $authDatei `
            -RedirectStandardError "$authDatei.err" -WindowStyle Hidden -PassThru
    } finally { $env:CLAUDE_CONFIG_DIR = $alt }
}

function Lies-AuthStatus {
    try {
        $angemeldet = (Get-Content -Raw -Encoding utf8 -LiteralPath $authDatei | ConvertFrom-Json).loggedIn
        if ($angemeldet -eq $true) { return 'lokal' }
        if ($angemeldet -eq $false) { return 'abgemeldet' }
    } catch { }
    return 'unbekannt'
}

function Setze-Anmeldung([string]$stand) {
    if ($stand -ne $script:anmeldung.stand) { Schreib "Anmeldung: $stand" }
    $script:anmeldung = @{ stand = $stand; zeit = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds() }
}

function Beende-Leise($prozess) {
    try { $prozess.Kill() } catch { }
}

# Regelmäßig (alle fünf Minuten) im Hintergrund: Die Abfrageschleife wartet nie darauf, sonst gäbe es eine Lücke ohne
# offene Abfrage, in der der Mac einen Auftrag des Hauptrechners übernähme.
function Pruefe-Anmeldung-Hintergrund {
    try {
        if ($script:authProzess) {
            if ($script:authProzess.HasExited) { Setze-Anmeldung (Lies-AuthStatus); $script:authProzess = $null }
            elseif (((Get-Date) - $script:authProzess.StartTime).TotalSeconds -gt 20) {
                Beende-Leise $script:authProzess
                $script:authProzess = $null; Setze-Anmeldung 'unbekannt'
            }
            return
        }
        if ([DateTimeOffset]::UtcNow.ToUnixTimeSeconds() - $script:anmeldung.zeit -ge 300) { $script:authProzess = Starte-AuthStatus }
    } catch { Schreib "Anmeldung nicht prüfbar: $($_.Exception.GetType().Name)"; Setze-Anmeldung 'unbekannt' }
}

# Frisch vor jedem Start, je Aufruf höchstens 10 s; abgemeldet: erst der Login-Abgleich (höchstens 15 s), dann noch einmal.
function Pruefe-AuthEinmal {
    if ($script:authProzess -and -not $script:authProzess.HasExited) { Beende-Leise $script:authProzess }
    $script:authProzess = $null
    $p = Starte-AuthStatus
    if (-not $p.WaitForExit(10000)) { Beende-Leise $p; return 'unbekannt' }
    return Lies-AuthStatus
}

function Pruefe-Anmeldung-Jetzt {
    $stand = 'unbekannt'
    try {
        $stand = Pruefe-AuthEinmal
        $sync = Join-Path $proggs 'OpenLauncher\Profiles\hooks\claude-login-sync.py'
        if ($stand -eq 'abgemeldet' -and (Test-Path -LiteralPath $sync)) {
            $py = Start-Process -FilePath 'python' -ArgumentList @("`"$sync`"") -WindowStyle Hidden -PassThru
            if (-not $py.WaitForExit(15000)) { Beende-Leise $py }
            $stand = Pruefe-AuthEinmal
        }
    } catch { Schreib "Anmeldung nicht prüfbar: $($_.Exception.GetType().Name)"; $stand = 'unbekannt' }
    Setze-Anmeldung $stand
    return $stand
}

# Wie review_zeile und tablet_zeile in jarvis_review.py (Franks Wunsch vom 04.12.2026): CLIs ohne Rückfrageweg (Codex, Kimi, Antigravity)
# bekommen Franks Vorabwahl verbindlich; Review nach Commit und Push, erst danach ein Bau und eine Installation je Gerät.
function Review-Zeile($auftrag) {
    $ablauf = 'nach Commit und Push, vor dem einen Bau und der Installation'
    if (-not $auftrag.review) { return "REVIEW: Nein (von Frank vor dem Start in Jarvis entschieden, verbindlich: kein Review und keine Review-Frage; nach Commit und Push direkt einmal bauen und installieren)`r`n" }
    if ("$($auftrag.review_umfang)" -eq 'sehr_ausfuehrlich') {
        return "REVIEW: Ja, maximal (von Frank vor dem Start in Jarvis gewählt, verbindlich: $ablauf die Änderungen dieser Sitzung " +
            "sehr gründlich auf alle Fehlerarten und ausdrücklich auf Logikfehler prüfen, höchstens 50 Befunde, die Befunde beheben, committen und pushen, erst danach einmal bauen und installieren; frag nicht nach einem Review)`r`n"
    }
    if ("$($auftrag.review_umfang)" -eq 'gruendlich') {
        return "REVIEW: Ja, gründlich (von Frank vor dem Start in Jarvis gewählt, verbindlich: $ablauf die Änderungen dieser Sitzung gründlich auf " +
            "alle Fehlerarten und ausdrücklich auf Logikfehler prüfen, höchstens 35 Befunde, möglichst mit vier Unteragenten (zwei suchen, einer prüft alle Befunde gegen, einer sucht danach nach Lücken), sonst als eigene Durchgänge, die Befunde beheben, committen und pushen, erst danach einmal bauen und installieren; frag nicht nach einem Review)`r`n"
    }
    $herkunft = if ("$($auftrag.review_umfang)" -eq 'standard') { 'von Frank vor dem Start in Jarvis gewählt' } else { 'Umfang nicht übermittelt, nenne das in der Fertig-Meldung' }
    return "REVIEW: Ja, Standard ($herkunft, verbindlich: $ablauf den gesamten Diff " +
        "gründlich auf Fehler und ausdrücklich auf Logikfehler prüfen, höchstens 20 Befunde, danach jeden Befund in einem zweiten, unabhängigen Durchgang (möglichst als Unteragent) am Code zu widerlegen versuchen und nach Übersehenem suchen, bestätigte Befunde beheben, mögliche vorher am Code prüfen, widerlegte weglassen, committen und pushen, erst danach einmal bauen und installieren; frag nicht nach einem Review)`r`n"
}

function Tablet-Zeile($auftrag) {
    $wort = ("$($auftrag.app)" -replace '[(/]', ' ').Trim() -split '\s+' | Select-Object -First 1
    if ("$wort" -ne 'Jarvis') { return '' }
    if ($auftrag.tablet -eq $true) {
        return "TABLET: Ja (von Frank vor dem Start in Jarvis gewählt, verbindlich: dieselbe endgültige APK nach Handy auch aufs Tablet, mit Werkzeuge/jarvis-install und Ziel tablet; frag nicht danach)`r`n"
    }
    $grund = if ($auftrag.tablet -eq $false) { 'von Frank vor dem Start in Jarvis entschieden' } else { 'nicht gewählt' }
    return "TABLET: Nein ($grund, verbindlich: nur aufs Handy, kein Verbindungs- oder Installationsversuch am Tablet; frag nicht danach)`r`n"
}

function Starte-Sitzung($auftrag) {
    $app = ($auftrag.app -replace '[^\p{L}\p{N} ._-]', '').Trim()
    if (-not $app) { $app = 'App' }
    # Handy und Tablet sofort prüfen und nach einem Geräte-Neustart wieder verbinden (Wachhund-Aufgabe, läuft im Hintergrund).
    # Nur bei Android-Apps (gradle-Projekt im Repo).
    if (Test-Path -LiteralPath (Join-Path $PSScriptRoot "..\..\..\$app\app\build.gradle.kts")) {
        try { Start-ScheduledTask -TaskName 'adb-wlan-wachhund' -ErrorAction Stop } catch {}
    }
    $name = "Jarvis: $app"
    # Franks Wahl beim Start: opus (Vorgabe, Claude Code wie bisher) oder sol (Codex CLI mit Sol 6.2, Minimal, Schnellmodus, Effort High).
    $sol = "$($auftrag.modell)" -eq 'sol'
    # Frei gewähltes Modell aus dem OpenLauncher-Angebot: genau mit Franks Angaben (die App hat sie geprüft), nie still Opus.
    $katalog = "$($auftrag.modell)" -eq 'katalog'
    $katalogCli = if ($katalog) { $c = "$($auftrag.cli)"; if ($c) { $c } else { 'claude' } } else { '' }
    if ($katalog -and $katalogCli -notin 'claude', 'codex', 'opencode', 'kimi', 'antigravity') { throw "Unbekanntes CLI im Auftrag." }
    # Sol 6.2 läuft im Codex CLI (Vorgabe) oder im OpenCode CLI (Franks Wahl per Knopf in Jarvis).
    $openCode = ($sol -and "$($auftrag.cli)" -eq 'opencode') -or $katalogCli -eq 'opencode'
    $codex = ($sol -and -not $openCode) -or $katalogCli -in 'codex', 'kimi', 'antigravity'
    $mitClaude = -not $sol -and $katalogCli -in '', 'claude'
    if ($katalog) {
        $modellName = ("$($auftrag.name)" -replace '[^\p{L}\p{N} ._()-]', '').Trim()
        if (-not $modellName) { $modellName = ("$($auftrag.slug)" -replace '[^\p{L}\p{N} ._()-]', '').Trim() }
        $name += " ($modellName$(if ($katalogCli -ne 'claude') { ", $katalogCli" }))"
    }
    # Opus und OpenCode fragen nach Commit und Push selbst (Review, bei Jarvis Tablet): Der Kopf nennt es dann nicht (Franks Wahl vom 22.10.2026).
    $reviewZeile = ''
    $abschluss = 'die Abschlussrunde: Review-Frage, bei Jarvis im selben Fragenblock zuerst die Tablet-Frage; das gewählte Review samt Fix-Commit und Push (an den Text der Review-Frage gehört deine Zeile „Empfehlung: Code-Review JA“ oder „Empfehlung: Code-Review NEIN“ mit kurzem, konkretem Grund; Maßstab ist vor allem das Risiko unentdeckter Logikfehler im Zusammenspiel mit der bestehenden Software, nicht allein der Umfang)'
    $kopf = 'Programmierauftrag von Frank über Jarvis (Sprachassistent auf seinem Handy); Frank verfolgt die Sitzung per Remote Control.'
    $unklar1 = 'Nicht eindeutig: Frank mit AskUserQuestion fragen und die Kandidaten nennen.'
    $unklar2 = '2. Wesentliche Unklarheiten mit AskUserQuestion klären, Kleinigkeiten selbst entscheiden.'
    if ($openCode) {
        # OpenCode: Rückfragen über das Werkzeug question; das Jarvis-Plugin bringt sie aufs Handy und die Antwort zurück.
        $kopf = 'Programmierauftrag von Frank über Jarvis (Sprachassistent auf seinem Handy); Frank verfolgt die Schritte in Jarvis.'
        $unklar1 = 'Nicht eindeutig: Frank mit dem Werkzeug question fragen und die Kandidaten nennen.'
        $unklar2 = '2. Wesentliche Unklarheiten mit dem Werkzeug question klären, Kleinigkeiten selbst entscheiden.'
    }
    if ($codex) {
        # Codex CLI: keine Rückfragen und kein /code-review, und niemand antwortet im Terminal. Das Review hat Frank in Jarvis gewählt.
        $unklar1 = 'Nicht eindeutig: die wahrscheinlichste App nehmen und das in der ersten Meldung nennen.'
        $unklar2 = '2. Niemand antwortet in dieser Sitzung: Unklarheiten selbst sinnvoll entscheiden und in der Meldung nennen, nie auf eine Antwort warten.'
        $reviewZeile = (Review-Zeile $auftrag) + (Tablet-Zeile $auftrag)
        $abschluss = 'ohne Rückfrage nach den Zeilen REVIEW und TABLET oben: gegebenenfalls das Review samt Fix-Commit und Push'
        $hook =(Join-Path $proggs 'Jarvis\werkzeuge\pc-bruecke\jarvis_hook.py').Replace('\', '/')
        $kopf = "Programmierauftrag von Frank über Jarvis (Sprachassistent auf seinem Handy); Frank verfolgt die Schritte in Jarvis.`r`n" +
            "MELDEN (statt programmier_fortschritt, das es hier nicht gibt): python `"$hook`" melde <laeuft|fertig|fehler> `"<ein Satz>`""
    }
    # Anhänge vom Handy: vor dem Start vollständig auf dem Rechner. Bei Claude Code fügt der SessionStart-Hook die Bilder als [Image #n] ein.
    $anhangText = ''
    if ($auftrag.anhaenge) {
        $anhangOrdner = Join-Path $env:TEMP 'JarvisPcBruecke'
        New-Item -ItemType Directory -Force -Path $anhangOrdner | Out-Null
        $anhangEin = Join-Path $anhangOrdner "anhaenge-$($auftrag.nummer).json"
        $anhangAus = Join-Path $anhangOrdner "anhaenge-$($auftrag.nummer).txt"
        [System.IO.File]::WriteAllText($anhangEin, ($auftrag | ConvertTo-Json -Depth 6 -Compress), [System.Text.UTF8Encoding]::new($false))
        $mitEinfuegen = if ($mitClaude -and "$($auftrag.nummer)" -match '^[A-Za-z0-9]{1,20}$') { '1' } else { '0' }
        try { & python (Join-Path $proggs 'Jarvis\werkzeuge\pc-bruecke\jarvis_anhaenge.py') hole $anhangEin $anhangAus $mitEinfuegen 2>&1 | ForEach-Object { Schreib "Anhänge: $_" } } catch { Schreib "Anhänge: $_" }
        if (Test-Path -LiteralPath $anhangAus) { $anhangText = Get-Content -Raw -Encoding utf8 -LiteralPath $anhangAus }
        else { $anhangText = "`r`n`r`nFrank hat Anhänge geschickt, sie konnten nicht geladen werden: melde das Frank." }
        Remove-Item -LiteralPath $anhangEin, $anhangAus -Force -ErrorAction SilentlyContinue
    }
    $text = @"
$kopf

APP: $($auftrag.app)
$($reviewZeile)AUFTRAG:
$($auftrag.auftrag)$anhangText

VORGEHEN
1. App im Repo finden. Bekannt: Geniale Aufgaben = Aufgaben, Genialer Wecker = GenialerWecker (die Store-Fassung GenialerWeckerAndroid nur, wenn Frank sie ausdrücklich meint), Geniale Ideen = GenialeIdeen, Entropie Reductor = EntropieReductor, Jarvis = Jarvis, UpdateStation = UpdateStation. $unklar1
$unklar2
3. Nach den Profilregeln vollständig abschließen, in dieser Reihenfolge (Regel „Abschlussrunde vor Bau und Installation“): Version, Commit, Push; dann $abschluss; erst danach genau einmal bauen und per WLAN installieren (die App Jarvis nie mit nacktem adb install, sondern immer über Werkzeuge/jarvis-install, das vorher per Overlay nach dem Zeitpunkt fragt), bei Android-Apps Skill apk-update. Vor dem Review nichts installieren. Abschlussmeldung auf Deutsch.
"@
    # Die Brücke läuft tagelang und behielte sonst die Umgebung von ihrem Start: Nach einem JDK-Update zeigte
    # JAVA_HOME in jeder neuen Sitzung auf den gelöschten Ordner, und gradlew brach ab. Darum vor jedem Auftrag
    # JAVA_HOME und PATH frisch aus Windows lesen, wie ein neu gestartetes Programm.
    $javaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
    if (-not $javaHome) { $javaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Machine') }
    if ($javaHome) { $env:JAVA_HOME = $javaHome.TrimEnd('\') }
    $env:PATH = [Environment]::ExpandEnvironmentVariables(
        ([Environment]::GetEnvironmentVariable('PATH', 'Machine').TrimEnd(';') + ';' + [Environment]::GetEnvironmentVariable('PATH', 'User')))
    # Fehlt das CLI, meldete der OpenLauncher trotzdem „gestartet“ und das Skript endete still im Terminal: lieber gleich klar absagen.
    # Gilt auch für die Standardwahl Sol: Sie läuft über Codex CLI oder OpenCode.
    $pruefCli = if ($sol) { if ($openCode) { 'opencode' } else { 'codex' } } else { $katalogCli }
    if ($pruefCli -in 'codex', 'opencode', 'kimi', 'antigravity') {
        $programm = @{ codex = 'codex'; opencode = 'opencode'; kimi = 'kimi'; antigravity = 'agy' }[$pruefCli]
        $vorhanden = Get-Command $programm -ErrorAction SilentlyContinue
        if (-not $vorhanden -and $pruefCli -eq 'kimi') { $vorhanden = Test-Path -LiteralPath (Join-Path $env:USERPROFILE '.kimi-code\bin\kimi.exe') }
        if (-not $vorhanden -and $pruefCli -eq 'antigravity') { $vorhanden = Test-Path -LiteralPath (Join-Path $env:LOCALAPPDATA 'agy\bin\agy.exe') }
        if (-not $vorhanden) { throw "Das CLI $programm ist auf $env:COMPUTERNAME nicht installiert." }
    }
    # Auftrags-App sofort vorbauen (wärmt den Gradle-Daemon, während die Sitzung noch liest), wie am Server.
    # Erst nach den Prüfungen oben, damit ein abgelehnter Auftrag keinen Bau auslöst. Sitzungsbauten warten per Hook darauf.
    try {
        $vorwaermen = Join-Path $proggs 'Werkzeuge\vorwaermen\vorwaermen.py'
        $pyw = Join-Path (Split-Path (Get-Command python -ErrorAction Stop).Source) 'pythonw.exe'
        if ((Test-Path -LiteralPath $vorwaermen) -and (Test-Path -LiteralPath $pyw)) {
            Start-Process -FilePath $pyw -ArgumentList "`"$vorwaermen`"", 'lauf', '--app', "`"$app`"" -WindowStyle Hidden
        }
    } catch { Schreib "Vorwärmen: $_" }
    $stempel =Get-Date -Format 'yyyyMMdd-HHmmss'
    $ordner = Join-Path $env:TEMP 'JarvisPcBruecke'
    New-Item -ItemType Directory -Force -Path $ordner | Out-Null
    Raeume-Auf
    $auftragDatei = Join-Path $ordner "auftrag-$stempel.txt"
    Set-Content -Path $auftragDatei -Value $text -Encoding utf8
    $nummer = "$($auftrag.nummer)"
    $mitHooks = $nummer -match '^[A-Za-z0-9]{1,20}$'

    # Normalfall: über den OpenLauncher, genau wie der Startknopf (Profil Minimal, Schnellmodus, Opus 5.6, Effort High),
    # dazu Remote Control mit Namen und der Auftrag als erste Nachricht. Ab OpenLauncher 1.24.89 (--jarvis-auftrag).
    $openLauncher = Finde-OpenLauncher
    $kannJarvis = $false
    # Sol (Codex CLI) erst ab OpenLauncher 1.24.98 (--cli codex); einen Notweg ohne OpenLauncher gibt es dafür nicht.
    # OpenCode mit Jarvis-Auftrag erst ab 1.24.99 (--cli opencode).
    # Frei gewählt: Claude Code und Codex CLI können das schon lange; Kimi, Antigravity und OpenCode mit fremdem Anbieter erst ab 1.24.111.
    $ab = if ($katalogCli -in 'kimi', 'antigravity', 'opencode') { '1.24.111' } elseif ($katalogCli -eq 'codex') { '1.24.123' } elseif ($katalog) { '1.24.89' }
        elseif ($openCode) { '1.24.99' } elseif ($sol) { '1.24.98' } else { '1.24.89' }
    if ($openLauncher -and (Test-Path -LiteralPath $openLauncher)) {
        try { $kannJarvis = [version](Get-Item -LiteralPath $openLauncher).VersionInfo.ProductVersion.Split('+')[0] -ge [version]$ab } catch { }
    }
    if ($sol -and -not $kannJarvis) { throw "Sol 6.2 braucht OpenLauncher ab $ab ($(if ($openCode) { 'OpenCode CLI' } else { 'Codex CLI' })); bitte den OpenLauncher aktualisieren." }
    # Der Notweg kennt nur Opus: ein frei gewähltes Modell nie still als Opus starten.
    if ($katalog -and -not $kannJarvis) { throw "$katalogCli braucht am Windows-PC OpenLauncher ab $ab; bitte den OpenLauncher über das Updatescript aktualisieren." }
    if ($kannJarvis) {
        $argumente = @('--jarvis-auftrag', "`"$auftragDatei`"", '--name', "`"$name`"", '--profil', $Profil, '--modus', $Modus, '--modell', "`"$Modell`"", '--effort', $Effort)
        if ($katalog) {
            function Feld($wert, [string]$vorgabe) { $w = "$wert" -replace '["\r\n]', ''; if ($w) { $w } else { $vorgabe } }
            $argumente = @('--jarvis-auftrag', "`"$auftragDatei`"", '--name', "`"$name`"", '--profil', "`"$(Feld $auftrag.profil $Profil)`"", '--modus', "`"$(Feld $auftrag.modus $Modus)`"",
                '--modell', "`"$(Feld $auftrag.slug $Modell)`"", '--effort', "`"$(Feld $auftrag.effort $Effort)`"", '--cli', $katalogCli)
            $anbieter = Feld $auftrag.anbieter ''
            if ($anbieter) { $argumente += @('--anbieter', "`"$anbieter`"") }
        }
        elseif ($sol) {
            $argumente = @('--jarvis-auftrag', "`"$auftragDatei`"", '--name', "`"$name (Sol 6.2$(if ($openCode) { ', OpenCode' }))`"", '--profil', $Profil, '--modus', $Modus,
                '--cli', $(if ($openCode) { 'opencode' } else { 'codex' }), '--modell', $ModellSol, '--effort', $Effort)
        }
        # Mit der Nummer bekommt die Sitzung die Jarvis-Hooks: Fortschritt und Rückfragen erscheinen im Jarvis-Chat.
        if ($mitHooks) { $argumente += @('--auftrag-id', $nummer) }
        $prozess = Start-Process -FilePath $openLauncher -ArgumentList $argumente -PassThru -WindowStyle Hidden
        # Spätestens 40 s nach Abholen des Auftrags quittieren, samt Anmeldeprüfung davor: Der Relay wartet 45 s, danach wüsste das Handy nicht, ob die Sitzung läuft.
        # Kein Fehler melden, wenn der OpenLauncher nur langsam ist: Er startet die Sitzung womöglich noch. Mit ok=false
        # spränge das Handy auf die Cloud aus, und zwei Sitzungen arbeiteten am selben Repo.
        $restMs = [Math]::Max(1000, [int](40000 - ((Get-Date) - $script:auftragBeginn).TotalMilliseconds))
        if (-not $prozess.WaitForExit($restMs)) {
            Schreib 'OpenLauncher noch nicht fertig, Start unbestätigt'
            return "$name (Start unbestätigt: der OpenLauncher war noch nicht fertig)"
        }
        if ($prozess.ExitCode -ne 0) { throw "Der OpenLauncher konnte die Sitzung nicht starten (Code $($prozess.ExitCode), siehe OpenLauncher-Log)." }
        return $name
    }

    # Notlösung für einen älteren OpenLauncher: direkt starten (Profil-Ordner, Modell und Effort wie oben; die aktive
    # CLAUDE.md und damit der Modus bleiben dann so, wie der OpenLauncher sie zuletzt geschrieben hat). Mit der Nummer
    # bekommt auch diese Sitzung die Jarvis-Hooks und JARVIS_AUFTRAG_ID, wie am Mac.
    Schreib 'OpenLauncher ohne --jarvis-auftrag, starte direkt'
    $configDir = Join-Path $proggs "OpenLauncher\Profiles\ClaudeCode\$Profil"
    $claude = Finde-Claude
    $einstellungen = Join-Path $ordner "settings-$stempel.json"
    # Leer hebt CLAUDE_CODE_EFFORT_LEVEL=high aus .claude/settings.json auf (nur für die Cloud), sonst wirkt --effort nicht.
    $daten = [ordered]@{ model = $Modell; effortLevel = $Effort; env = @{ CLAUDE_CODE_EFFORT_LEVEL = '' } }
    if ($mitHooks) { $daten.hooks = Jarvis-Hooks }
    [System.IO.File]::WriteAllText($einstellungen, ($daten | ConvertTo-Json -Depth 10 -Compress), [System.Text.UTF8Encoding]::new($false))
    # Ohne Hooks nie eine geerbte Nummer stehen lassen: Mit ihr schwiegen die Profil-Hooks der Sitzung (28.10.2026).
    $auftragId = if ($mitHooks) { "`$env:JARVIS_AUFTRAG_ID = '$nummer'" } else { "Remove-Item Env:JARVIS_AUFTRAG_ID -ErrorAction SilentlyContinue" }
    $start = Join-Path $ordner "start-$stempel.ps1"
    @"
`$Host.UI.RawUI.WindowTitle = '$($name -replace "'", "''")'
Set-Location -LiteralPath '$($proggs -replace "'", "''")'
`$env:CLAUDE_CONFIG_DIR = '$($configDir -replace "'", "''")'
$auftragId
`$sync = Join-Path `$env:USERPROFILE 'proggs\OpenLauncher\Profiles\hooks\claude-login-sync.py'
if (Test-Path `$sync) { try { `$null = python `$sync 2>`$null } catch { } }
`$auftrag = Get-Content -Raw -Encoding utf8 -LiteralPath '$($auftragDatei -replace "'", "''")'
& '$($claude -replace "'", "''")' --dangerously-skip-permissions --settings '$($einstellungen -replace "'", "''")' --model '$Modell' --effort '$Effort' --remote-control '$($name -replace "'", "''")' `$auftrag
"@ | Set-Content -Path $start -Encoding utf8

    $pwsh = (Get-Command pwsh.exe -ErrorAction SilentlyContinue).Source
    if (-not $pwsh) { $pwsh = 'powershell.exe' }
    $wt = Join-Path $env:LOCALAPPDATA 'Microsoft\WindowsApps\wt.exe'
    if (Test-Path $wt) {
        Start-Process -FilePath $wt -ArgumentList @('-w', 'new', '--title', "`"$name`"", '-d', "`"$proggs`"", $pwsh, '-NoExit', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$start`"")
    } else {
        Start-Process -FilePath $pwsh -WorkingDirectory $proggs -ArgumentList @('-NoExit', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$start`"")
    }
    return $name
}

# Abfragen über curl.exe: Invoke-WebRequest versucht IPv6 zuerst und hängt auf Netzen ohne IPv6-Weiterleitung bis zum Zeitlimit
# (bugs/desktop/dotnet-httpclient-ipv6-haenger.md). Nur -4 reicht aber nicht: Ein filternder WLAN-Resolver beantwortet reine
# A-Abfragen mit toten Sperradressen (bugs/desktop/jarvis-relay-dns-sperradresse.md). Deshalb Netzwege der Reihe nach
# (-4, ohne Familie, Adresse per DNS-over-HTTPS); der zuletzt erfolgreiche bleibt, gewechselt wird nur, wenn der Aufbau scheitert.
$curl = Join-Path $env:SystemRoot 'System32\curl.exe'
$netzModus = 0
$dohAdresse = $null

function Doh-Adresse([string]$name) {
    $ErrorActionPreference = 'Continue'
    foreach ($server in '1.1.1.1', '1.0.0.1') {
        try {
            $json = & $curl -s --max-time 5 -H 'accept: application/dns-json' "https://$server/dns-query?name=$name&type=A" 2>$null
            $a = @(("$json" | ConvertFrom-Json).Answer | Where-Object { $_.type -eq 1 -and "$($_.data)" -match '^\d{1,3}(\.\d{1,3}){3}$' })
            if ($a.Count -gt 0) { return "$($a[0].data)" }
        } catch { }
    }
    return $null
}

function Netz-Argumente([string]$adresse) {
    switch ($script:netzModus) {
        0 { return @('-4') }
        1 { return @() }
        default {
            $name = ([Uri]$adresse).Host
            if (-not $script:dohAdresse) { $script:dohAdresse = Doh-Adresse $name }
            if ($script:dohAdresse) { return @('--resolve', "$($name):443:$($script:dohAdresse)") }
            return @('-4')
        }
    }
}
$antwortDatei = Join-Path $env:TEMP 'JarvisPcBruecke\antwort.json'
$quittungDatei = Join-Path $env:TEMP 'JarvisPcBruecke\quittung.json'
New-Item -ItemType Directory -Force -Path (Split-Path $antwortDatei) | Out-Null

# Der Token gehört nicht in die Befehlszeile von curl: Die sieht jede Prozessliste und eine Prozess-Überwachung
# (Ereignis 4688). curl liest die Kopfzeilen darum aus einer Datei, die nur der eigene Benutzer lesen darf.
$kopfDatei = Join-Path (Split-Path $protokoll) 'kopf.txt'
$kopfToken = $null

# Platz beim Relay aus der lokalen Einstellung %LOCALAPPDATA%\JarvisPcBruecke\rechner.json ({"rang":"power","sol":true},
# geschrieben von einrichten.ps1 -Rang power). Fehlt sie: kein Rang (Platz haupt) und kein Sol-Kopf, wie bisher.
# Ist sie da, aber unlesbar oder mit unbekanntem Rang (erlaubt nur haupt und power), endet die Brücke: Sonst nähme der
# Power-PC still den Platz des Laptops ein. Der Wächter startet neu, das Protokoll nennt den Grund.
# X-Jarvis-Sol nur, wenn sol gesetzt ist UND Codex CLI oder OpenCode hier wirklich gefunden wird (wie sol_clis() am Mac).
$rechnerDatei = Join-Path (Split-Path $protokoll) 'rechner.json'
$rang = ''
$kannSol = $false
if (Test-Path -LiteralPath $rechnerDatei) {
    try {
        $rechner = Get-Content -Raw -Encoding utf8 -LiteralPath $rechnerDatei | ConvertFrom-Json
        $rang = "$($rechner.rang)".Trim().ToLowerInvariant()
        $kannSol = $rechner.sol -eq $true
        if ($rang -and $rang -notin 'haupt', 'power') { throw "Rang '$rang' unbekannt (erlaubt: haupt, power)" }
        if ($rang -eq 'haupt') { $rang = '' }
    } catch {
        Schreib "rechner.json unlesbar oder ungültig, Brücke endet: $($_.Exception.Message)"
        exit 1
    }
}
if ($kannSol) {
    $solPfad = [Environment]::ExpandEnvironmentVariables(
        ([Environment]::GetEnvironmentVariable('PATH', 'Machine').TrimEnd(';') + ';' + [Environment]::GetEnvironmentVariable('PATH', 'User')))
    $altPfad = $env:PATH
    $env:PATH = $solPfad
    $kannSol = [bool](Get-Command codex, opencode -ErrorAction SilentlyContinue)
    $env:PATH = $altPfad
    if (-not $kannSol) { Schreib 'rechner.json will Sol, aber weder codex noch opencode ist installiert: kein X-Jarvis-Sol.' }
}
$kopfZusatz = ''
if ($rang) { $kopfZusatz += "X-Jarvis-Rang: $rang`r`n" }
if ($kannSol) { $kopfZusatz += "X-Jarvis-Sol: 1`r`n" }

function Schreib-Kopf([string]$token) {
    if ($script:kopfToken -eq $token -and (Test-Path -LiteralPath $kopfDatei)) { return }
    if (-not (Test-Path -LiteralPath $kopfDatei)) {
        # Zuerst leer anlegen und abschließen, erst dann den Token hineinschreiben.
        [System.IO.File]::WriteAllText($kopfDatei, '', [System.Text.UTF8Encoding]::new($false))
    }
    & icacls.exe $kopfDatei /inheritance:r /grant:r "$($env:USERNAME):(R,W,D)" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Rechte der Kopfzeilen-Datei ließen sich nicht einschränken.' }
    [System.IO.File]::WriteAllText($kopfDatei, "X-Jarvis-Token: $token`r`nX-Jarvis-Rechner: $env:COMPUTERNAME`r`nX-Jarvis-Katalog: 1`r`n$kopfZusatz", [System.Text.UTF8Encoding]::new($false))
    $script:kopfToken = $token
}

function Rufe([string]$adresse, [string]$token, [int]$sekunden, [string]$rumpfDatei) {
    Schreib-Kopf $token
    $argumente = @('-s', '-S', '--connect-timeout', 8, '--max-time', $sekunden, '-o', $antwortDatei, '-w', '%{http_code}',
        '-H', "@$kopfDatei", '-H', "X-Jarvis-Anmeldung: $($script:anmeldung.stand)", '-H', "X-Jarvis-Anmeldung-Zeit: $($script:anmeldung.zeit)")
    if ($rumpfDatei) { $argumente += @('-X', 'POST', '-H', 'Content-Type: application/json; charset=utf-8', '--data-binary', "@$rumpfDatei") }
    # Scheitert der Verbindungsaufbau, sofort der nächste Netzweg (höchstens jeder einmal); andere Fehler wie bisher.
    # Nur hier Continue: Unter Windows PowerShell 5.1 machte 'Stop' aus der ersten stderr-Zeile von curl sofort einen Abbruch.
    $ErrorActionPreference = 'Continue'
    for ($weg = 0; $weg -lt 3; $weg++) {
        Remove-Item -LiteralPath $antwortDatei -ErrorAction SilentlyContinue
        $code = & $curl @(Netz-Argumente $adresse) @argumente $adresse 2>&1
        $exit = $LASTEXITCODE
        if ($exit -eq 0) {
            if ($weg -gt 0) { Schreib "Netzweg $($script:netzModus) trägt (0 = -4, 1 = ohne Familie, 2 = DNS-over-HTTPS)" }
            return [int]("$code".Trim())
        }
        # Aufbau gescheitert (6, 7, 28 beim Verbinden) oder TLS falsch (35, 51, 58, 60: etwa eine Sperrseite mit eigenem Zertifikat).
        $aufbau = $exit -in 6, 7, 35, 51, 58, 60 -or ($exit -eq 28 -and "$code" -match 'Failed to connect|Connection timed out|Resolving timed out|Could not resolve')
        if (-not $aufbau) { break }
        $script:netzModus = ($script:netzModus + 1) % 3
        if ($script:netzModus -eq 2) { $script:dohAdresse = $null }
    }
    throw "curl $exit`: $code"
}

Schreib $(if ($rang) { "Brücke gestartet (Rang $rang$(if ($kannSol) { ', Sol' }))" } else { 'Brücke gestartet' })
Raeume-Auf
$pause = 2
# Am PC direkt gestartete Claude-Code-Sitzungen ohne Hooks liest jarvis_lokal.py für Jarvis mit (eigener Prozess, endet nach Sekunden).
$scanner = (Join-Path $proggs 'Jarvis\werkzeuge\pc-bruecke\jarvis_lokal.py')
$codexWaechter = (Join-Path $proggs 'Jarvis\werkzeuge\pc-bruecke\jarvis_codex_warter.py')
$letzterScan = [DateTime]::MinValue
# Victron-Anlage (Batterie, Laderegler) per Bluetooth: jede Minute ein kurzer Scan, der Stand geht an den Relay (jarvis_victron.py).
$victron = (Join-Path $proggs 'Jarvis\werkzeuge\pc-bruecke\jarvis_victron.py')
$letzterVictron = [DateTime]::MinValue
# Neue Fassung dieses Skripts (git pull): beenden, die Aufgabenplanung startet binnen einer Minute die neue.
$eigenerStand = (Get-Item -LiteralPath $PSCommandPath).LastWriteTimeUtc
while ($true) {
    try {
        if ((Get-Item -LiteralPath $PSCommandPath).LastWriteTimeUtc -ne $eigenerStand) { Schreib 'Neue Fassung, Neustart'; exit 0 }
        if (((Get-Date) - $letzterScan).TotalSeconds -ge 30) {
            $letzterScan = Get-Date
            try { Start-Process -FilePath 'python' -ArgumentList @("`"$scanner`"", 'scan') -WindowStyle Hidden | Out-Null }
            catch { Schreib "Scanner nicht gestartet: $($_.Exception.Message)" }
            # Nachträge für Codex-Sitzungen (ohne Hooks): ein Wächter je Rechner, ein zweiter Start endet sofort (jarvis_codex_warter.py).
            try { Start-Process -FilePath 'python' -ArgumentList @("`"$codexWaechter`"", 'waechter') -WindowStyle Hidden | Out-Null }
            catch { Schreib "Codex-Wächter nicht gestartet: $($_.Exception.Message)" }
        }
        if (((Get-Date) - $letzterVictron).TotalSeconds -ge 60 -and (Test-Path -LiteralPath (Join-Path $env:USERPROFILE 'SK\Victron\victron.json'))) {
            $letzterVictron = Get-Date
            try { Start-Process -FilePath 'python' -ArgumentList @("`"$victron`"") -WindowStyle Hidden | Out-Null }
            catch { Schreib "Victron nicht gestartet: $($_.Exception.Message)" }
        }
        $zugang = Lies-Zugang
        Pruefe-Anmeldung-Hintergrund
        $code = Rufe "https://$($zugang.host)/pc/auftrag" $zugang.token 40 $null
        $pause = 2
        if ($code -eq 204) { continue }
        if ($code -ne 200) { throw "HTTP $code" }
        $auftrag = Get-Content -Raw -Encoding utf8 -LiteralPath $antwortDatei | ConvertFrom-Json
        Schreib "Auftrag für $($auftrag.app)"
        $script:auftragBeginn = Get-Date
        try {
            # Ohne Anmeldung keine Sitzung: Sie bliebe sofort bei „Please run /login“ stehen.
            # Sol und frei gewählte andere CLIs haben eigene Anmeldungen: Die von Claude Code zählt dort nicht.
            $brauchtClaude = "$($auftrag.modell)" -ne 'sol' -and ("$($auftrag.modell)" -ne 'katalog' -or "$($auftrag.cli)" -in '', 'claude')
            if ($brauchtClaude -and (Pruefe-Anmeldung-Jetzt) -eq 'abgemeldet') {
                $quittung = @{ id = $auftrag.id; ok = $false; anmeldung_fehlt = $true
                    text = "Claude Code auf $env:COMPUTERNAME ist nicht angemeldet. Claude Code auf dem Rechner öffnen und /login ausführen, danach den Auftrag neu senden." }
                Schreib 'Nicht gestartet: nicht angemeldet'
            } else {
                $name = Starte-Sitzung $auftrag
                $quittung = @{ id = $auftrag.id; ok = $true; text = "Sitzung '$name' gestartet" }
                Schreib "Sitzung '$name' gestartet"
            }
        } catch {
            $quittung = @{ id = $auftrag.id; ok = $false; text = "Start fehlgeschlagen: $($_.Exception.Message)" }
            Schreib $quittung.text
        }
        [System.IO.File]::WriteAllText($quittungDatei, ($quittung | ConvertTo-Json -Compress), [System.Text.UTF8Encoding]::new($false))
        # Ohne Quittung kennt das Handy die Sitzung nicht und verwirft ihre Meldungen: kurz wiederholen.
        for ($versuch = 1; $versuch -le 3; $versuch++) {
            try {
                $quittungCode = Rufe "https://$($zugang.host)/pc/quittung" $zugang.token 20 $quittungDatei
                # curl meldet HTTP-Fehler nur als Code (etwa 502 beim Neustart des Relays): auch das ist ein Fehlversuch.
                if ($quittungCode -ge 300) { throw "HTTP $quittungCode" }
                break
            }
            catch { Schreib "Quittung, Versuch $versuch`: $($_.Exception.Message)"; if ($versuch -lt 3) { Start-Sleep -Seconds 2 } }
        }
    } catch {
        Schreib "Fehler: $($_.Exception.Message)"
        Start-Sleep -Seconds $pause
        $pause = [Math]::Min($pause * 2, 10)
    }
}
