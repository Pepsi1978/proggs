# Prüft die reinen Teile von zip-werkzeug.ps1, ohne Netz und ohne den echten PATH: pwsh -NoProfile -File test-zip-werkzeug.ps1
$ErrorActionPreference = 'Stop'
$skript = [Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot 'zip-werkzeug.ps1'), [ref]$null, [ref]$null)
$skript.FindAll({ $args[0] -is [Management.Automation.Language.FunctionDefinitionAst] }, $true) | ForEach-Object { . ([scriptblock]::Create($_.Extent.Text)) }
function Erwarte($Ist, $Soll, [string]$Was) { if ("$Ist" -cne "$Soll") { throw "$Was`: '$Ist' statt '$Soll'" } }

# Der neue Eintrag behält den Platz des alten: am Ende gewänne sonst eine andere Kopie.
Erwarte ((PfadListe @('C:\A', 'C:\Gradle\gradle-9.6.1\bin', 'C:\B', 'C:\Gradle\gradle-9.5\bin\') 'C:\Gradle\current\bin' 'C:\Gradle\') -join ';') 'C:\A;C:\Gradle\current\bin;C:\B' 'PATH-Umbau'
Erwarte ((PfadListe @('C:\A', 'C:\Gradle\current\bin', 'C:\B') 'C:\Gradle\current\bin' 'C:\Gradle\') -join ';') 'C:\A;C:\Gradle\current\bin;C:\B' 'PATH unverändert'
Erwarte ((PfadListe @('%SystemRoot%', 'C:\B') 'C:\Gradle\current\bin' 'C:\Gradle\') -join ';') '%SystemRoot%;C:\B;C:\Gradle\current\bin' 'PATH-Neueintrag'

# Austausch in einem gemeinsam genutzten Ordner: nur vorhandene Dateien, und bei einem Fehler kommen alle zurück.
$ordner = Join-Path ([IO.Path]::GetTempPath()) "zipwerkzeug-test-$PID"
$von = Join-Path $ordner 'neu'; $ziel = Join-Path $ordner 'bin'
try {
    New-Item -ItemType Directory -Path $von, $ziel -Force | Out-Null
    foreach ($n in 'uv.exe', 'uvw.exe', 'uvx.exe') { Set-Content (Join-Path $von $n) 'neu' }
    foreach ($n in 'claude.exe', 'uv.exe', 'uvx.exe') { Set-Content (Join-Path $ziel $n) 'alt' }
    $sperre = [IO.File]::Open((Join-Path $ziel 'uvx.exe'), 'Open', 'Read', 'Read')
    $gescheitert = $false
    try { $null = DateienTauschen $von $ziel } catch { $gescheitert = $true } finally { $sperre.Dispose() }
    Erwarte $gescheitert 'True' 'gesperrte Datei'
    Erwarte (Get-Content (Join-Path $ziel 'uv.exe')) 'alt' 'uv.exe nach dem Rückbau'
    $null = DateienTauschen $von $ziel
    # Zweites Update, während die Sicherung des ersten noch von einem laufenden Programm gesperrt ist.
    $sperren = @(Get-ChildItem $ziel -Filter '*.alt-*' | ForEach-Object { [IO.File]::Open($_.FullName, 'Open', 'Read', 'Read') })
    try { $null = DateienTauschen $von $ziel } finally { $sperren | ForEach-Object { $_.Dispose() } }
    Erwarte ((Get-ChildItem $ziel -Filter '*.exe' | ForEach-Object { "$($_.Name)=$(Get-Content $_.FullName)" }) -join ' ') 'claude.exe=alt uv.exe=neu uvx.exe=neu' 'Austausch'
    'PASS'
}
finally { Remove-Item -LiteralPath $ordner -Recurse -Force -ErrorAction SilentlyContinue }
