param(
    [string]$Version = "",
    [string]$PatchRevision = "23",
    [switch]$Force,
    [switch]$SkipTests,
    [string]$InstallRoot = ""
)

# Stand: v1.00.27 – 16.10.2026 11:33 (windowsfix.23)

$ErrorActionPreference = "Stop"
$sourceVersion = $Version
$runId = [Guid]::NewGuid().ToString("N")
$patchPath = Join-Path $PSScriptRoot "patches\opencode-1.17.18-windows-mouse.patch"
$cacheTelemetryPatchPath = Join-Path $PSScriptRoot "patches\opencode-1.18.3-cache-telemetry.patch"
if (-not $InstallRoot) { $InstallRoot = Join-Path $HOME ".local\share\opencode-mousefix" }
$versionsDir = Join-Path $InstallRoot "versions"
$stagingDir = Join-Path $InstallRoot "staging"
$pointerPath = Join-Path $InstallRoot "current.json"
$statePath = Join-Path $InstallRoot "update-state.json"
$lockPath = Join-Path $InstallRoot "update.lock"
$legacyTarget = Join-Path $InstallRoot "opencode.exe"
$lock = $null
$candidate = $null

function Write-Utf8NoBom([string]$Path, [string]$Content) {
    [IO.File]::WriteAllText($Path, $Content, [Text.UTF8Encoding]::new($false))
}

function Resolve-OpenTuiRendererBundle([string]$OpenTuiDir) {
    $candidates = @(
        foreach ($pattern in @('index-*.js', 'chunk-bun-*.js')) {
            Get-ChildItem -LiteralPath $OpenTuiDir -Filter $pattern -File
        }
    )
    $rendererBundles = @($candidates | Where-Object {
        [IO.File]::ReadAllText($_.FullName).Contains('reportNativeRenderFailure()')
    })
    if ($rendererBundles.Count -ne 1) {
        throw "OpenTUI-Renderer-Bundle konnte nicht eindeutig bestimmt werden: $($rendererBundles.Count) Treffer."
    }
    return $rendererBundles[0].FullName
}

function Write-AtomicJson([string]$Path, [object]$Value) {
    $temp = "$Path.$runId.tmp"
    Write-Utf8NoBom $temp ($Value | ConvertTo-Json -Depth 12)
    if (Test-Path -LiteralPath $Path) {
        [IO.File]::Replace($temp, $Path, "$Path.bak", $true)
    } else {
        [IO.File]::Move($temp, $Path)
    }
}

function Read-Json([string]$Path) {
    if (-not (Test-Path -LiteralPath $Path)) { return $null }
    try { return [IO.File]::ReadAllText($Path) | ConvertFrom-Json } catch { return $null }
}

function Set-UpdateState([string]$Status, [string]$Message, [int]$RetryHours = 24) {
    Write-AtomicJson $statePath ([ordered]@{
        schemaVersion = 1
        status = $Status
        message = $Message
        candidateVersion = $candidate
        lastAttemptUtc = [DateTime]::UtcNow.ToString("o")
        nextCheckNotBeforeUtc = [DateTime]::UtcNow.AddHours($RetryHours).ToString("o")
        runId = $runId
    })
}

function Resolve-PointerExe($Entry) {
    if ($null -eq $Entry -or -not $Entry.relativeExe) { return $null }
    $root = [IO.Path]::GetFullPath($InstallRoot).TrimEnd('\') + '\'
    $path = [IO.Path]::GetFullPath((Join-Path $InstallRoot ([string]$Entry.relativeExe)))
    if (-not $path.StartsWith($root, [StringComparison]::OrdinalIgnoreCase)) { return $null }
    if (Test-Path -LiteralPath $path) { return $path }
    return $null
}

function Publish-Candidate([string]$Built, [string]$UpstreamVersion, [string]$CustomVersion, [string]$SourceCommit) {
    $finalDir = Join-Path $versionsDir $CustomVersion
    $finalExe = Join-Path $finalDir "opencode.exe"
    $vorhanden = Test-Path -LiteralPath $finalExe
    # -Force baut dieselbe Version neu (Patch korrigiert, Revision gleich): Ohne diesen Zweig wurde der neue Bau verworfen
    # und trotzdem "Installiert" gemeldet.
    if (-not $vorhanden -or $Force) {
        $stage = Join-Path $stagingDir "$CustomVersion-$runId"
        New-Item -ItemType Directory -Path $stage -Force | Out-Null
        Copy-Item -LiteralPath $Built -Destination (Join-Path $stage "opencode.exe") -Force
        $stagedVersion = (& (Join-Path $stage "opencode.exe") --version).Trim()
        if ($stagedVersion -ne $CustomVersion) {
            throw "Versionsprüfung fehlgeschlagen: erwartet $CustomVersion, erhalten $stagedVersion"
        }
        if (-not $vorhanden) { Move-Item -LiteralPath $stage -Destination $finalDir }
        else {
            # Eine laufende exe laesst sich nicht ueberschreiben, aber umbenennen: offene Sitzungen laufen mit der alten weiter.
            Get-ChildItem -LiteralPath $finalDir -Filter 'opencode.exe.alt-*' | Remove-Item -Force -ErrorAction SilentlyContinue
            $altName = "opencode.exe.alt-$runId"
            Rename-Item -LiteralPath $finalExe -NewName $altName
            try { Move-Item -LiteralPath (Join-Path $stage "opencode.exe") -Destination $finalExe }
            catch { Rename-Item -LiteralPath (Join-Path $finalDir $altName) -NewName "opencode.exe"; throw }
            Remove-Item -LiteralPath $stage, (Join-Path $finalDir $altName) -Recurse -Force -ErrorAction SilentlyContinue
        }
    }

    $actual = (& $finalExe --version).Trim()
    if ($actual -ne $CustomVersion) { throw "Installiertes Binary meldet unerwartet $actual" }
    $sha256 = (Get-FileHash -LiteralPath $finalExe -Algorithm SHA256).Hash.ToLowerInvariant()
    $current = Read-Json $pointerPath
    $pointer = [ordered]@{
        schemaVersion = 1
        active = [ordered]@{
            upstreamVersion = $UpstreamVersion
            customVersion = $CustomVersion
            relativeExe = "versions/$CustomVersion/opencode.exe"
            sha256 = $sha256
            sourceTag = "v$UpstreamVersion"
            sourceCommit = $SourceCommit
            capabilities = [ordered]@{
                windowsMouseHybrid = "present"
                fullRepaintRecovery = "present"
                tuiVariant = "present"
                tuiVariantControl = "present"
                runtimePluginToggle = "present"
                tuiErrorHandlers = "present"
                cacheTelemetry = "present"
            }
        }
        # Der Rueckfall bleibt eine andere Version: beim erneuten Einspielen derselben zeigte er sonst auf sie selbst.
        previous = $(if ($current.active.customVersion -ne $CustomVersion) { $current.active } else { $current.previous })
        activatedAtUtc = [DateTime]::UtcNow.ToString("o")
    }
    Write-AtomicJson $pointerPath $pointer
    Set-UpdateState "installed" "OpenCode $CustomVersion ist für neue Sitzungen aktiv."
    "Installiert: $finalExe ($actual)"
}

New-Item -ItemType Directory -Path $InstallRoot, $versionsDir, $stagingDir -Force | Out-Null
try {
    try {
        $lock = [IO.File]::Open($lockPath, [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::ReadWrite, [IO.FileShare]::None)
    } catch [IO.IOException] {
        "OPENCODE_UPDATE_STATUS=busy"
        return
    }

    $state = Read-Json $statePath
    if (-not $Force -and -not $sourceVersion -and $state.nextCheckNotBeforeUtc) {
        $nextValue = $state.nextCheckNotBeforeUtc
        $next = if ($nextValue -is [DateTime]) {
            $nextValue.ToUniversalTime()
        } else {
            [DateTime]::Parse(
                [string]$nextValue,
                [Globalization.CultureInfo]::InvariantCulture,
                [Globalization.DateTimeStyles]::RoundtripKind
            ).ToUniversalTime()
        }
        if ($next -gt [DateTime]::UtcNow) {
            "OPENCODE_UPDATE_STATUS=deferred;$($next.ToString('o'))"
            return
        }
    }

    if (-not $Version) {
        $npm = Get-Command npm.cmd -ErrorAction SilentlyContinue
        if (-not $npm) { $npm = Get-Command npm -ErrorAction Stop }
        $raw = (& $npm.Source view opencode-ai dist-tags.latest --json 2>$null) -join ""
        if ($LASTEXITCODE -ne 0 -or -not $raw) { throw "Neueste OpenCode-Version konnte nicht abgefragt werden." }
        $Version = [string]($raw | ConvertFrom-Json)
    }
    if ($Version -notmatch '^\d+\.\d+\.\d+$') { throw "Keine stabile OpenCode-Version: $Version" }
    $candidate = $Version
    $customVersion = "$Version-windowsfix.$PatchRevision"

    $current = Read-Json $pointerPath
    $activeExe = Resolve-PointerExe $current.active
    if ($activeExe -and $current.active.customVersion -eq $customVersion -and -not $Force) {
        Set-UpdateState "up-to-date" "OpenCode $customVersion ist bereits aktiv."
        "Bereits aktuell: $activeExe"
        return
    }

    if (-not $current -and (Test-Path -LiteralPath $legacyTarget)) {
        $legacyVersion = (& $legacyTarget --version).Trim()
        if ($legacyVersion -eq $customVersion) {
            Publish-Candidate $legacyTarget $Version $customVersion "legacy-migration"
            return
        }
    }

    foreach ($requiredPatch in @($patchPath, $cacheTelemetryPatchPath)) {
        if (-not (Test-Path -LiteralPath $requiredPatch)) { throw "Patch nicht gefunden: $requiredPatch" }
    }
    foreach ($command in @("git", "bun")) {
        if (-not (Get-Command $command -ErrorAction SilentlyContinue)) { throw "Voraussetzung fehlt: $command" }
    }

    Set-UpdateState "building" "OpenCode $customVersion wird geprüft und gebaut." 1
    $workDir = Join-Path $env:TEMP "opencode-windowsfix-$Version-$runId"
    git clone --depth 1 --branch "v$Version" https://github.com/anomalyco/opencode.git $workDir
    if ($LASTEXITCODE -ne 0) { throw "OpenCode v$Version konnte nicht geklont werden." }

    Push-Location $workDir
    try {
        git apply --check --ignore-space-change $patchPath
        if ($LASTEXITCODE -ne 0) { throw "Windows-Funktionen sind mit OpenCode v$Version noch nicht kompatibel." }
        git apply --ignore-space-change $patchPath
        if ($LASTEXITCODE -ne 0) { throw "Windows-Stabilitätspatch konnte nicht angewendet werden." }

        git apply --check --ignore-space-change $cacheTelemetryPatchPath
        if ($LASTEXITCODE -ne 0) { throw "Cache-Telemetriepatch ist mit OpenCode v$Version nicht kompatibel." }
        git apply --ignore-space-change $cacheTelemetryPatchPath
        if ($LASTEXITCODE -ne 0) { throw "Cache-Telemetriepatch konnte nicht angewendet werden." }

        bun install --ignore-scripts
        if ($LASTEXITCODE -ne 0) { throw "Bun-Abhängigkeiten konnten nicht installiert werden." }

        $openTuiDir = Join-Path $workDir "packages\tui\node_modules\@opentui\core"
        $openTuiBundle = Resolve-OpenTuiRendererBundle $openTuiDir
        $rendererSource = [IO.File]::ReadAllText($openTuiBundle)
        $newline = if ($rendererSource.Contains("`r`n")) { "`r`n" } else { "`n" }
        $needle = "  reportNativeRenderFailure() {${newline}    console.error(`"[CliRenderer] Native frame render failed; waiting for the next render request to force repaint`");"
        $replacement = "  reportNativeRenderFailure() {${newline}    this.forceFullRepaintRequested = true;${newline}    console.error(`"[CliRenderer] Native frame render failed; waiting for the next render request to force repaint`");"
        if ($rendererSource.Contains($needle)) {
            Write-Utf8NoBom $openTuiBundle ($rendererSource.Replace($needle, $replacement))
        } elseif (-not $rendererSource.Contains($replacement)) {
            throw "OpenTUI-Full-Repaint-Recovery ist weder vorhanden noch sicher patchbar."
        }

        # windowsfix.13: process-level error handlers for the TUI MAIN thread (almanac #14a).
        # Unhandled errors printed raw Bun stack traces to stderr — the TTY the TUI renders
        # on — corrupting the diff-rendered screen until a manual resize. The server worker
        # (cli/tui/worker.ts) already installs handlers; the main thread had NONE. Log to a
        # file instead of swallowing so errors stay observable.
        $tuiCmdPath = Join-Path $workDir "packages\opencode\src\cli\cmd\tui.ts"
        $tuiCmdSource = [IO.File]::ReadAllText($tuiCmdPath)
        $tuiNewline = if ($tuiCmdSource.Contains("`r`n")) { "`r`n" } else { "`n" }
        $handlerAnchor = "  handler: async (args) => {${tuiNewline}    if (args.replay === true) {"
        $handlerMarker = "windowsfix: unhandled errors in the TUI main thread"
        $handlerInjection = @(
            "  handler: async (args) => {"
            "    // windowsfix: unhandled errors in the TUI main thread must never reach stderr —"
            "    // stderr is the TTY the TUI renders on; raw stack traces corrupt the diff-rendered"
            "    // screen until a full repaint (bugs/opencode/opencode-cli.md #14a). Mirror the"
            "    // server worker's process-level handlers, but log to a file (stay observable)."
            "    {"
            "      const fs = await import(`"node:fs`")"
            "      const os = await import(`"node:os`")"
            "      const crashLog = path.join(os.homedir(), `".local`", `"share`", `"opencode`", `"log`", `"tui-crash.log`")"
            "      const logUnhandled = (kind: string, error: unknown) => {"
            "        try {"
            "          fs.mkdirSync(path.dirname(crashLog), { recursive: true })"
            "          const text = error instanceof Error ? (error.stack ?? error.message) : String(error)"
            "          fs.appendFileSync(crashLog, new Date().toISOString() + `" `" + kind + `": `" + text + `"\n`")"
            "        } catch {"
            "          // last resort: swallowing here is deliberate — a failing crash logger"
            "          // must never take down or corrupt the TUI it protects"
            "        }"
            "      }"
            "      process.on(`"unhandledRejection`", (error) => logUnhandled(`"unhandledRejection`", error))"
            "      process.on(`"uncaughtException`", (error) => logUnhandled(`"uncaughtException`", error))"
            "    }"
            "    if (args.replay === true) {"
        ) -join $tuiNewline
        if ($tuiCmdSource.Contains($handlerAnchor)) {
            Write-Utf8NoBom $tuiCmdPath ($tuiCmdSource.Replace($handlerAnchor, $handlerInjection))
        } elseif (-not $tuiCmdSource.Contains($handlerMarker)) {
            throw "TUI-Error-Handler-Patch ist weder vorhanden noch sicher anwendbar."
        }

        foreach ($package in @("core", "plugin", "tui", "opencode")) {
            bun run --cwd "packages/$package" typecheck
            if ($LASTEXITCODE -ne 0) { throw "Typecheck fehlgeschlagen: packages/$package" }
        }
        if (-not $SkipTests) {
            $configEnvironmentNames = @("OPENCODE_CONFIG", "OPENCODE_CONFIG_DIR", "OPENCODE_CONFIG_CONTENT")
            $configEnvironment = @{}
            foreach ($name in $configEnvironmentNames) {
                $value = [Environment]::GetEnvironmentVariable($name, "Process")
                if ($null -ne $value) { $configEnvironment[$name] = $value }
                [Environment]::SetEnvironmentVariable($name, $null, "Process")
            }
            try {
                Push-Location "packages\tui"
                try {
                    bun test "test/context/local.test.ts" "test/clipboard.test.ts"
                    if ($LASTEXITCODE -ne 0) { throw "TUI-Regressionstests fehlgeschlagen." }
                } finally { Pop-Location }
                Push-Location "packages\opencode"
                try {
                    # Process startup on Windows can exceed Bun's 5 s default even when isolated.
                    bun test --timeout 15000 "test/cli/tui/thread.test.ts"
                    if ($LASTEXITCODE -ne 0) { throw "CLI-Livetests fehlgeschlagen." }
                    # plugin-toggle spies on process-global state (process.cwd, TuiConfig) and flaked when
                    # sharing a run with other suites (2026-07-11: 1 fail in-suite, 3/3 pass standalone).
                    # Same isolation reasoning as thread.test.ts above — all tests still run.
                    # --timeout 15000 lifts bun's 5 s default: under full build load the machine is busy
                    # (config Git-Bash-path test needed 6.5 s on 2026-07-11); tests with an explicit
                    # per-test timeout keep their own value.
                    bun test --timeout 15000 "test/cli/tui/plugin-toggle.test.ts"
                    if ($LASTEXITCODE -ne 0) { throw "Plugin-Toggle-Regressionstest fehlgeschlagen." }
                    # Beide Suites verändern prozessglobale Config-/Temp-Zustände und bleiben deshalb getrennt.
                    bun test --timeout 15000 "test/plugin/install.test.ts"
                    if ($LASTEXITCODE -ne 0) { throw "Plugin-Install-Regressionstests fehlgeschlagen." }
                    # Git Bash/MSYS2 process startup exceeded 15 s under a full Windows build on 2026-07-20.
                    bun test --timeout 30000 "test/config/config.test.ts"
                    if ($LASTEXITCODE -ne 0) { throw "Config-Regressionstests fehlgeschlagen." }
                } finally { Pop-Location }
            } finally {
                foreach ($name in $configEnvironmentNames) {
                    $value = if ($configEnvironment.ContainsKey($name)) { $configEnvironment[$name] } else { $null }
                    [Environment]::SetEnvironmentVariable($name, $value, "Process")
                }
            }
        }

        $env:OPENCODE_VERSION = $customVersion
        bun run --cwd packages/opencode script/build.ts --single --skip-install --skip-embed-web-ui
        if ($LASTEXITCODE -ne 0) { throw "Custom-Binary konnte nicht gebaut werden." }
        $built = Join-Path $workDir "packages\opencode\dist\opencode-windows-x64\bin\opencode.exe"
        if (-not (Test-Path -LiteralPath $built)) { throw "Build-Artefakt fehlt: $built" }
        $sourceCommit = (git rev-parse HEAD).Trim()
        Publish-Candidate $built $Version $customVersion $sourceCommit
    } finally {
        Pop-Location
        # Klon samt node_modules: ohne Aufraeumen sammelten sich in %TEMP% je Lauf mehrere hundert MB.
        Remove-Item -LiteralPath $workDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
catch {
    if ($lock) { Set-UpdateState "failed" $_.Exception.Message 1 }
    throw
}
finally {
    if ($null -ne $lock) { $lock.Dispose() }
}
