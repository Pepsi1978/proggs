# startup-checks.ps1 — Consolidated SessionStart Health Checks
# Event: SessionStart
# Type: command
# Platform: Windows (PowerShell 7+)
#
# CONSOLIDATION (2026-04-12): Vereint 6 einfache SessionStart-Hooks in einer Datei:
#   1. disk-guard        — Speicherplatz pruefen
#   2. path-health-check — PATH auf Orphans und Ghost-Eintraege pruefen
#   3. doctor-lite       — Cloud-MCP, .mcp.json, sequential-thinking
#   5. mcp-auth-check    — MCP-Server-Authentifizierung pruefen
#   6. mirror-check      — Mirror-Ledger ausstehende Eintraege
#   7. hook-paths        — registrierte Hook-Pfade existieren (Poka-Yoke, s. u.)
#   8. mcp-paths         — MCP-Server-Befehle und -Skriptpfade existieren (Poka-Yoke, s. u.)
#
# Jede Pruefung ist eine eigenstaendige Funktion die unabhaengig von den anderen laeuft.
# Wenn eine Pruefung fehlschlaegt, laufen die restlichen trotzdem weiter.
#
# ROBUSTNESS: Non-critical hook. Jeder Fehler → weitermachen. Am Ende immer exit 0.

$ErrorActionPreference = 'SilentlyContinue'
try { . "$PSScriptRoot/hook-log.ps1" } catch { }
try { . "$PSScriptRoot/whiteboard-insert.ps1" } catch { }

$warnings = @()
$okChecks = @()

# ============================================================
# CHECK 1: Speicherplatz (ehemals disk-guard.ps1)
# ============================================================
function Check-DiskSpace {
    try {
        $drive = Get-PSDrive C -ErrorAction Stop
        $freeGB = [math]::Round($drive.Free / 1GB, 1)
        $usagePct = [math]::Round(($drive.Used / ($drive.Free + $drive.Used)) * 100, 0)

        if ($usagePct -ge 95) {
            $script:warnings += "Speicherplatz KRITISCH: ${usagePct}% belegt, nur ${freeGB}GB frei!"
            # Cooldown 2026-05-10: gestufte Eskalation gegen Spam (war: 30 Eintraege/Woche)
            #   95-96% → max 1 Eintrag pro Tag
            #   97-98% → max 1 Eintrag pro 4h
            #   99%+ → bei jedem Lauf
            $cooldownFile = Join-Path $env:USERPROFILE ".claude\.disk-warn-last"
            $shouldLog = $true
            if ($usagePct -lt 99 -and (Test-Path $cooldownFile)) {
                try {
                    $lastWrite = Get-Item $cooldownFile -ErrorAction Stop
                    $hoursSince = ((Get-Date) - $lastWrite.LastWriteTime).TotalHours
                    if ($usagePct -le 96 -and $hoursSince -lt 24) { $shouldLog = $false }
                    elseif ($usagePct -le 98 -and $hoursSince -lt 4) { $shouldLog = $false }
                } catch { }
            }
            if ($shouldLog) {
                try {
                    $entry = "### $(Get-Date -Format 'yyyy-MM-dd HH:mm') — Hook: startup-checks.ps1 — Speicherplatz KRITISCH bei ${usagePct}%"
                    Insert-WhiteboardEntry -Section "Offene Fehler & Probleme" -Entry $entry
                    Set-Content -Path $cooldownFile -Value $usagePct -ErrorAction SilentlyContinue
                } catch { }
            }
        } elseif ($usagePct -ge 90) {
            $script:warnings += "Speicherplatz bei ${usagePct}% — ${freeGB}GB frei (Achtung)"
        } else {
            $script:okChecks += "Disk: ${freeGB}GB frei (${usagePct}%)"
        }
    } catch {
        $script:warnings += "Disk-Check fehlgeschlagen: $_"
    }
}

# ============================================================
# CHECK 2: PATH-Gesundheit (ehemals path-health-check.ps1)
# ============================================================
function Check-PathHealth {
    $issues = @()
    $machinePath = [Environment]::GetEnvironmentVariable('Path', 'Machine')
    $userPath = [Environment]::GetEnvironmentVariable('Path', 'User')
    $persistentDirs = (($machinePath + ';' + $userPath) -split ';') | Where-Object { $_ -ne '' }

    foreach ($dir in $persistentDirs) {
        $dirOk = try { Test-Path $dir -ErrorAction Stop } catch { $false }
        if ($dirOk -and $dir -match 'Python.*Scripts') {
            $pipPath = Join-Path $dir 'pip.exe'
            if (Test-Path $pipPath) {
                $parentDir = Split-Path $dir -Parent
                $pythonPath = Join-Path $parentDir 'python.exe'
                if (-not (Test-Path $pythonPath)) {
                    $issues += "ORPHANED PYTHON: $dir hat pip.exe aber kein python.exe"
                }
            }
        }
    }

    foreach ($dir in $persistentDirs) {
        if ($dir -and $dir -notmatch '^\$|^%') {
            $exists = try { Test-Path $dir -ErrorAction Stop } catch { $true }
            if (-not $exists -and $dir -match 'Python|node|npm|cargo|rustup|Go\\|gradle|Kotlin|Android|bun') {
                $issues += "GHOST-PATH: $dir existiert nicht mehr"
            }
        }
    }

    if ($issues.Count -gt 0) {
        foreach ($issue in $issues) {
            $script:warnings += "PATH: $issue"
        }
    } else {
        $script:okChecks += "PATH: OK"
    }
}

# ============================================================
# CHECK 2b: Python-Stub-Shadowing (WindowsApps App-Ausfuehrungsalias)
# ============================================================
# Root Cause (2026-05-26): Windows legt in %LOCALAPPDATA%\Microsoft\WindowsApps
# 0-Byte-Reparse-Point-Stubs fuer python.exe/python3.exe/pythonw.exe/py.exe an
# (App-Ausfuehrungsalias). Stehen sie im PATH VOR dem echten Python, faengt der Stub
# jeden python-Aufruf ab und gibt nur "Python wurde nicht gefunden" aus — Hooks die
# python/python3 aufrufen (SessionStart, UserPromptSubmit, Stop) schlagen dann fehl.
# Poka-Yoke Stufe 3: Tote Stubs bei jedem Start automatisch entfernen — ABER nur wenn
# ein ECHTES Python anderswo existiert (Graceful Degradation: nie das einzige Python loeschen).
function Check-PythonStub {
    try {
        $waDir = Join-Path $env:LOCALAPPDATA 'Microsoft\WindowsApps'
        if (-not (Test-Path $waDir)) { return }

        # Gibt es ein ECHTES Python (ausserhalb WindowsApps, >0 Bytes)?
        $realPython = $null
        foreach ($cmd in @('python', 'python3')) {
            $resolved = Get-Command $cmd -All -ErrorAction SilentlyContinue |
                Where-Object {
                    $_.Source -and $_.Source -notmatch 'WindowsApps' -and
                    (Test-Path $_.Source) -and ((Get-Item $_.Source -ErrorAction SilentlyContinue).Length -gt 0)
                } | Select-Object -First 1
            if ($resolved) { $realPython = $resolved.Source; break }
        }
        if (-not $realPython) {
            # Kein echtes Python gefunden — Stubs NICHT entfernen (Graceful Degradation)
            return
        }

        $healed = @()
        foreach ($stub in @('python.exe', 'python3.exe', 'pythonw.exe', 'py.exe')) {
            $p = Join-Path $waDir $stub
            if (Test-Path $p) {
                $item = Get-Item $p -ErrorAction SilentlyContinue
                $isDeadStub = $item -and ($item.Length -eq 0) -and
                    ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)
                if ($isDeadStub) {
                    try { Remove-Item $p -Force -ErrorAction Stop; $healed += $stub } catch { }
                }
            }
        }

        if ($healed.Count -gt 0) {
            $script:warnings += "Python-Stub geheilt: $($healed -join ', ') aus WindowsApps entfernt (ueberschatteten echtes Python). python-aufrufende Hooks funktionieren wieder."
            try {
                $entry = "### $(Get-Date -Format 'yyyy-MM-dd HH:mm') — Hook: startup-checks.ps1 — Python-Stub-Shadowing automatisch geheilt: $($healed -join ', ') aus WindowsApps entfernt (echtes Python: $realPython)"
                Insert-WhiteboardEntry -Section "Offene Fehler & Probleme" -Entry $entry
            } catch { }
        }
    } catch {
        $script:warnings += "Python-Stub-Check fehlgeschlagen: $_"
    }
}

# ============================================================
# CHECK 3: Doctor-Lite (ehemals doctor-lite.ps1)
# ============================================================
function Check-DoctorLite {
    $localWarnings = 0
    $claudeJson = "$env:USERPROFILE\.claude.json"
    if (Test-Path $claudeJson) {
        $raw = Get-Content $claudeJson -Raw -ErrorAction SilentlyContinue

        # Cloud MCP connectors active but not blocked?
        $flagActive = $raw -match '"tengu_claudeai_mcp_connectors":\s*true'
        $hasBlocker = $raw -match '"disabledMcpjsonServers":\s*\[' -and $raw -match '"claude\.ai'
        if ($flagActive -and -not $hasBlocker) {
            $script:warnings += "Cloud-MCP-Connectoren aktiv und NICHT blockiert (~21K Token)"
            $localWarnings++
        }

        # sequential-thinking sneaked back?
        if ($raw -match '"sequential-thinking"') {
            $script:warnings += "sequential-thinking MCP-Server ist wieder konfiguriert (redundant)"
            $localWarnings++
        }
    }

    # Check .mcp.json for macOS paths on Windows
    $mcpJson = "$env:USERPROFILE\.mcp.json"
    if (Test-Path $mcpJson) {
        $macosServers = @()
        $serverName = ""
        foreach ($line in (Get-Content $mcpJson)) {
            if ($line -match '"(\w[\w-]+)":\s*\{') { $serverName = $Matches[1] }
            if ($line -match '/opt/homebrew/') {
                $macosServers += $serverName
            }
        }
        if ($macosServers.Count -gt 0) {
            $script:warnings += ".mcp.json: macOS-Pfade auf Windows: $($macosServers -join ', ')"
            $localWarnings++
        }
    }

    if ($localWarnings -eq 0) {
        $script:okChecks += "Doctor-Lite: OK"
    }
}

# ============================================================
# CHECK 5: MCP-Auth (DISABLED 2026-04-12)
# ============================================================
# REMOVED: "claude mcp list" spawns orphan MCP server processes on every call.
# This was a root cause of the process leak and session destruction bug.
# The check provided minimal value (just showing auth status) while actively
# making the system worse by spawning 2-5 orphan node.exe processes per session start.
# See observation #4072: "MCP Server Duplication Root Cause: claude mcp list Spawns Orphans"
function Check-McpAuth {
    $script:okChecks += "MCP-Auth: Pruefung deaktiviert (spawnte Orphans)"
}

# ============================================================
# CHECK 6: Mirror-Ledger (ehemals mirror-check.ps1)
# ============================================================
function Check-MirrorLedger {
    $ledger = Join-Path $env:USERPROFILE "proggs\claude-code-setup\mirror-ledger.md"
    if (-not (Test-Path $ledger)) { return }

    $pattern = "APPLIED: windows/claude-code=PENDING"
    $count = (Select-String -Pattern ([regex]::Escape($pattern)) -Path $ledger -SimpleMatch -ErrorAction SilentlyContinue | Measure-Object).Count
    if ($null -eq $count) { $count = 0 }

    if ($count -gt 0) {
        $script:warnings += "Mirror-Bridge: $count ausstehende Eintraege von anderen Plattformen"
    }
}

# ============================================================
# Gemeinsame Helfer fuer CHECK 7 + 8 (gleich zu PY_GEMEINSAM in startup-checks.sh)
# ============================================================
$script:UnixPfad = '^/(Users|opt|usr|home|Applications|Library)/'

# $HOME / ~ / $USERPROFILE / %VAR% / $CLAUDE_PROJECT_DIR aufloesen, wie es die Shell tun wuerde.
# $HOME nur als ganzes Wort ersetzen, sonst wuerde $HOMEDRIVE zerstoert.
function Resolve-ConfigPath {
    param([string]$Pfad, [string]$Projekt)
    $heim = ($env:USERPROFILE -replace '\\', '/')
    $p = $Pfad.Trim('"', "'")
    $p = $p.Replace('${CLAUDE_PROJECT_DIR}', $Projekt).Replace('$CLAUDE_PROJECT_DIR', $Projekt)
    $p = $p -replace '\$\{HOME\}|\$HOME(?!\w)|\$USERPROFILE(?!\w)', $heim.Replace('$', '$$')
    $p = [Environment]::ExpandEnvironmentVariables($p)
    if ($p -eq '~') { $p = $heim }
    elseif ($p.StartsWith('~/') -or $p.StartsWith('~\')) { $p = $heim + $p.Substring(1) }
    return $p
}

# Fremde Plattform klar benennen — sonst sucht man an der falschen Stelle.
function Get-PathFailureKind {
    param([string]$Pfad, [string]$Standard)
    if ($Pfad -cmatch $script:UnixPfad) { return 'macOS/Linux-Pfad auf dieser Plattform' }
    return $Standard
}

function ConvertTo-Dict {
    param($Wert)
    if ($Wert -is [System.Collections.IDictionary]) { return $Wert }
    return @{}
}

function ConvertTo-List {
    param($Wert)
    if ($null -eq $Wert) { return }
    if ($Wert -is [System.Collections.IList] -and $Wert -isnot [string]) { foreach ($x in $Wert) { , $x } }
    else { , $Wert }
}

function Get-Entries {
    param($Wert)
    if ($Wert -is [System.Collections.IDictionary]) {
        foreach ($k in @($Wert.Keys)) { [pscustomobject]@{ Key = [string]$k; Value = $Wert[$k] } }
    }
}

# Liegt das Projekt im Home-Ordner, waeren Quellen doppelt -> doppelte Meldungen.
# Windows-Pfade sind gross/klein-unabhaengig, also auch so vergleichen.
function Get-UniqueSources {
    param([string[]]$Pfade)
    $gesehen = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($p in $Pfade) {
        $voll = [IO.Path]::GetFullPath($p)
        if ($gesehen.Add($voll)) { $voll }
    }
}

# Config-JSON laden: BOM-tolerant, leer = Fehler, Wurzel muss ein JSON-Objekt sein.
# -AsHashtable: Keys, die sich nur in Gross/Klein unterscheiden (z. B. C:/ und c:/ in
# .claude.json "projects"), wuerden ConvertFrom-Json sonst die ganze Datei verwerfen lassen.
function Read-ConfigJson {
    param([string]$Pfad)
    $raw = Get-Content -LiteralPath $Pfad -Raw -Encoding UTF8 -ErrorAction Stop
    if ([string]::IsNullOrWhiteSpace($raw)) { throw 'leere Datei' }
    $daten = $raw | ConvertFrom-Json -AsHashtable -ErrorAction Stop
    if ($daten -isnot [System.Collections.IDictionary]) { throw 'keine JSON-Objekt-Wurzel' }
    return $daten
}

# Jede Quelle einzeln pruefen; ein Fehler in einer Datei kostet nie die Funde der anderen.
function Invoke-ConfigPathCheck {
    param([string]$Label, [string]$OkText, [string[]]$Quellen, [scriptblock]$PruefeDatei, [string]$Lesefehler)
    $probleme = [System.Collections.Generic.List[string]]::new()
    $zaehler = @{ n = 0 }
    try {
        foreach ($q in (Get-UniqueSources $Quellen)) {
            if (-not (Test-Path -LiteralPath $q -PathType Leaf)) { continue }
            $datei = Split-Path $q -Leaf
            try { $daten = Read-ConfigJson $q }
            catch { $probleme.Add("$datei ist nicht lesbar/valide — $Lesefehler"); continue }
            try { & $PruefeDatei $datei $daten $probleme $zaehler }
            catch { $probleme.Add("$Label-Check: interner Fehler bei $datei ($($_.Exception.GetType().Name))") }
        }
    } catch {
        $probleme.Add("$Label-Check: interner Fehler ($($_.Exception.GetType().Name))")
    }
    foreach ($p in $probleme) { $script:warnings += $p }
    if ($probleme.Count -eq 0 -and $zaehler.n -gt 0) {
        $script:okChecks += "${OkText}: $($zaehler.n)/$($zaehler.n) vorhanden"
    }
}

function Get-ProjectDir {
    $projekt = if ($env:CLAUDE_PROJECT_DIR) { $env:CLAUDE_PROJECT_DIR } else { (Get-Location).Path }
    return ($projekt -replace '\\', '/')
}

# ============================================================
# CHECK 7: Hook-Pfade existieren (Poka-Yoke, 2026-08-26 / Windows-Port 2026-12-11)
# ============================================================
# Ausloeser: In proggs/.claude/settings.json stand ein PreToolUse-Hook mit einem
# Pfad, der auf der anderen Plattform nicht existiert -> der Interpreter brach mit
# einem Usage-Banner auf stdout ab, bei JEDEM Tool-Aufruf. Almanach-Fall
# bugs/claude-tooling/claude-hooks.md §16.5. Niemand hat es gemeldet, weil kein
# Mechanismus die registrierten Pfade prueft. Dieser Check faengt die Fehlerklasse ab.
# Funktional identisch zu check_hook_paths in startup-checks.sh.
function Check-HookPaths {
    $projekt = Get-ProjectDir
    $quellen = @(
        (Join-Path $env:USERPROFILE '.claude/settings.json'),
        (Join-Path $env:USERPROFILE '.claude/settings.local.json'),
        (Join-Path $projekt '.claude/settings.json'),
        (Join-Path $projekt '.claude/settings.local.json')
    )
    # Dateiendungen, die auf ein Hook-Skript hindeuten.
    $skript = [regex]'[^\s"'']+\.(?:sh|ps1|py|ts|js|cjs|mjs)\b'
    $pruefe = {
        param($Datei, $Daten, $Probleme, $Zaehler)
        foreach ($ev in (Get-Entries $Daten['hooks'])) {
            foreach ($gruppe in (ConvertTo-List $ev.Value)) {
                foreach ($hookRoh in (ConvertTo-List (ConvertTo-Dict $gruppe)['hooks'])) {
                    $hook = ConvertTo-Dict $hookRoh
                    $cmd = [string]$hook['command']
                    $teile = @($cmd) + @(ConvertTo-List $hook['args'] | ForEach-Object { [string]$_ })
                    # Enthaelt der Command eine Plattform-Weiche (uname), ist der Zweig der
                    # ANDEREN Plattform hier absichtlich tot — kein Fehler, sondern die richtige
                    # Loesung fuer eine geteilte settings.json im Repo.
                    $weiche = $cmd -cmatch 'uname'   # -cmatch: gross/klein wie in Python
                    foreach ($teil in $teile) {
                        foreach ($m in $skript.Matches($teil)) {
                            $treffer = $m.Value
                            if ($weiche -and -not ($treffer -match '^[A-Za-z]:[\\/]')) { continue }
                            $Zaehler.n++
                            if (Test-Path -LiteralPath (Resolve-ConfigPath $treffer $projekt)) { continue }
                            $Probleme.Add("Hook-Pfad tot ($($ev.Key), $Datei): $treffer — $(Get-PathFailureKind $treffer 'Datei fehlt')")
                        }
                    }
                }
            }
        }
    }
    Invoke-ConfigPathCheck 'Hook-Pfad' 'Hook-Pfade' $quellen $pruefe 'eine kaputte Settings-Datei killt ALLE Hooks still'
}

# ============================================================
# CHECK 8: MCP-Pfade existieren (Poka-Yoke, 2026-12-11)
# ============================================================
# Ausloeser: In claude_desktop_config.json stand ein MCP-Server (elgato), dessen
# node-Skript laengst deinstalliert war. Folge bei JEDEM Session-Start: "An MCP server
# did not start" — ohne Hinweis, WELCHE Datei den toten Eintrag traegt. Dieser Check
# liest alle MCP-Quellen (Claude Code UND Desktop-App), prueft Befehl + Skript-Argumente
# auf Existenz und nennt Server, Quelldatei und Pfad. Almanach bugs/claude-tooling/mcp-server.md §5.8.
# Funktional identisch zu check_mcp_paths in startup-checks.sh.

# Befehl vorhanden? Pfad -> Datei muss existieren; sonst/zusaetzlich PATH-Suche.
# Get-Command als zweite Chance: Windows haengt fehlende Endungen (.exe/.cmd) selbst an.
function Test-McpCommand {
    param([string]$Befehl, [string]$Projekt)
    $ziel = Resolve-ConfigPath $Befehl $Projekt
    if ($Befehl -match '[\\/]' -and (Test-Path -LiteralPath $ziel -PathType Leaf)) { return $true }
    return [bool](Get-Command $ziel -CommandType Application -ErrorAction SilentlyContinue)
}

function Check-McpPaths {
    $projekt = Get-ProjectDir
    $quellen = @(
        (Join-Path $env:USERPROFILE '.claude.json'),
        (Join-Path $env:USERPROFILE '.claude/settings.json'),
        (Join-Path $env:USERPROFILE '.mcp.json'),
        (Join-Path $projekt '.mcp.json')
    )
    if ($env:APPDATA) { $quellen += (Join-Path $env:APPDATA 'Claude/claude_desktop_config.json') }
    # Argumente, die wie ein Dateipfad aussehen. Ein fuehrender "/" zaehlt nur mit mindestens zwei
    # Segmenten, sonst waere der Windows-Schalter "/c" (cmd /c npx ...) ein vermeintlicher Pfad.
    $pfadArg = [regex]'^(?:[A-Za-z]:[\\/]|/[^/\s]+/|~[\\/]|\$\{HOME\}|\$HOME(?!\w)|\$USERPROFILE(?!\w)|%[A-Za-z_]+%)'
    $pruefe = {
        param($Datei, $Daten, $Probleme, $Zaehler)
        # Server einsammeln: global (mcpServers) + projektweise (.claude.json: projects.*.mcpServers)
        $server = [System.Collections.Specialized.OrderedDictionary]::new([StringComparer]::Ordinal)
        foreach ($e in (Get-Entries $Daten['mcpServers'])) { $server[$e.Key] = $e.Value }
        foreach ($pr in (Get-Entries $Daten['projects'])) {
            foreach ($e in (Get-Entries (ConvertTo-Dict $pr.Value)['mcpServers'])) {
                $server["$($e.Key) [Projekt $($pr.Key)]"] = $e.Value
            }
        }
        foreach ($sname in @($server.Keys)) {
            $s = ConvertTo-Dict $server[$sname]
            $cmd = ([string]$s['command']).Trim()
            if (-not $cmd) { continue }   # http/sse-Server: kein lokaler Pfad
            $Zaehler.n++
            if (-not (Test-McpCommand $cmd $projekt)) {
                $Probleme.Add("MCP-Pfad tot ($sname, $Datei): Befehl '$cmd' — $(Get-PathFailureKind $cmd 'Befehl nicht gefunden (weder Datei noch im PATH)')")
            }
            foreach ($a in (ConvertTo-List $s['args'])) {
                $arg = [string]$a
                if (-not $pfadArg.IsMatch($arg)) { continue }
                $Zaehler.n++
                if (Test-Path -LiteralPath (Resolve-ConfigPath $arg $projekt)) { continue }
                $Probleme.Add("MCP-Pfad tot ($sname, $Datei): $arg — $(Get-PathFailureKind $arg 'Datei fehlt')")
            }
        }
    }
    Invoke-ConfigPathCheck 'MCP-Pfad' 'MCP-Pfade' $quellen $pruefe 'MCP-Server daraus werden still ignoriert'
}

# ============================================================
# MAIN: Alle Checks ausfuehren
# ============================================================

# Reihenfolge: Schnelle lokale Checks zuerst, langsamer externer Check (MCP-Auth) zuletzt.
# So bekommt der Benutzer die lokalen Ergebnisse sofort, auch wenn MCP-Auth haengt.
Check-DiskSpace
Check-PathHealth
Check-PythonStub
Check-DoctorLite
Check-MirrorLedger
Check-HookPaths
Check-McpPaths
Check-McpAuth  # LETZTER Check — ruft claude mcp list auf (kann bis zu 5s dauern)

# ============================================================
# OUTPUT: Kompakte Zusammenfassung
# ============================================================

if ($warnings.Count -gt 0) {
    Write-Output "Startup-Checks: $($warnings.Count) Problem(e):"
    foreach ($w in $warnings) {
        Write-Output "  ! $w"
    }
}

# Show OK summary only if no warnings (keep output clean)
if ($warnings.Count -eq 0 -and $okChecks.Count -gt 0) {
    Write-Output "Startup-Checks: Alle OK ($($okChecks.Count) Pruefungen bestanden)"
}

exit 0
