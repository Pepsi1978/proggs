# Prueft den Zeiger current.json und das erneute Einspielen derselben Version (beide Bauskripte), ohne zu bauen.
# Aufruf: pwsh -NoProfile -File opencode-setup/test-zeiger.ps1
$ErrorActionPreference = 'Stop'
$InstallRoot = Join-Path ([IO.Path]::GetTempPath()) "oc-zeiger-$PID"
$versionsDir = Join-Path $InstallRoot 'versions'; $stagingDir = Join-Path $InstallRoot 'staging'
$pointerPath = Join-Path $InstallRoot 'current.json'; $statePath = Join-Path $InstallRoot 'update-state.json'
$runId = 'test'; $candidate = 'x'; $Force = $false
function Erwarte($Ist, $Soll, [string]$Was) { if ("$Ist" -cne "$Soll") { throw "$Was`: '$Ist' statt '$Soll'" } }
try {
    New-Item -ItemType Directory -Path $versionsDir, $stagingDir -Force | Out-Null
    $skript = [Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot 'build-install-windows-mousefix.ps1'), [ref]$null, [ref]$null)
    $skript.FindAll({ $args[0] -is [Management.Automation.Language.FunctionDefinitionAst] }, $true) | ForEach-Object { . ([scriptblock]::Create($_.Extent.Text)) }
    # Drei winzige Programme, die auf --version antworten (Windows PowerShell kann als einzige eine exe erzeugen).
    foreach ($p in @(@('alt', '1.0-a'), @('neu', '2.0-a'), @('neu2', '2.0-a'))) {
        $code = "public static class P { public static void Main() { System.Console.WriteLine(`"$($p[1])`"); } } // $($p[0])"
        if ($p[0] -eq 'neu2') { $code = $code.Replace('class P {', 'class P { public static int Neu = 2;') }
        [IO.File]::WriteAllText("$InstallRoot\$($p[0]).cs", $code)
        powershell.exe -NoProfile -Command "Add-Type -Path '$InstallRoot\$($p[0]).cs' -OutputAssembly '$InstallRoot\$($p[0]).exe' -OutputType ConsoleApplication"
    }
    $null = Publish-Candidate "$InstallRoot\alt.exe" '1.0' '1.0-a' 'c1'
    $null = Publish-Candidate "$InstallRoot\neu.exe" '2.0' '2.0-a' 'c2'
    Erwarte (Read-Json $pointerPath).previous.customVersion '1.0-a' 'Vorversion nach dem Update'
    $Force = $true
    $null = Publish-Candidate "$InstallRoot\neu2.exe" '2.0' '2.0-a' 'c3'
    $zeiger = Read-Json $pointerPath
    Erwarte $zeiger.previous.customVersion '1.0-a' 'Vorversion nach erneutem Einspielen'
    Erwarte $zeiger.active.sha256 (Get-FileHash "$InstallRoot\neu2.exe").Hash.ToLowerInvariant() 'Neuer Bau uebernommen'
    Erwarte @(Get-ChildItem "$versionsDir\2.0-a").Count 1 'Reste im Versionsordner'

    # Mac: derselbe Zeiger, der eingebettete Python-Teil.
    $sh = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'build-install-macos-tuifix.sh'))
    [IO.File]::WriteAllText("$InstallRoot\zeiger.py", ([regex]::Matches($sh, "(?s)<<'PYEOF'\r?\n(.*?)\r?\nPYEOF") | ForEach-Object { $_.Groups[1].Value } | Where-Object { $_ -match 'activatedAtUtc' }))
    $macZeiger = Join-Path $InstallRoot 'mac\current.json'
    foreach ($lauf in @('1.0', '1.0-t', 'c1'), @('2.0', '2.0-t', 'c2'), @('2.0', '2.0-t', 'unveraendert')) {
        python -X utf8 "$InstallRoot\zeiger.py" $macZeiger $InstallRoot $lauf[0] $lauf[1] "$InstallRoot\alt.exe" $lauf[2] | Out-Null
    }
    $mac = Get-Content $macZeiger -Raw | ConvertFrom-Json
    Erwarte $mac.previous.customVersion '1.0-t' 'Mac: Vorversion'
    Erwarte $mac.active.sourceCommit 'c2' 'Mac: Quellcommit'
    'PASS: Rueckfallversion bleibt erhalten, erneuter Bau derselben Version wird uebernommen.'
}
finally { Remove-Item -LiteralPath $InstallRoot -Recurse -Force -ErrorAction SilentlyContinue }
