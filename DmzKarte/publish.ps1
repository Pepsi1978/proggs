# Baut die DMZ-Karte, installiert nach %LOCALAPPDATA%\Programs\DmzKarte, legt Startmenü- und Desktop-Verknüpfung an und startet die App.
# Aufruf: pwsh -File publish.ps1            → bauen, installieren, starten
#         pwsh -File publish.ps1 -NurBauen  → nur bauen
param([switch]$NurBauen)
$ErrorActionPreference = 'Stop'
$projekt = $PSScriptRoot
$ziel = Join-Path $env:LOCALAPPDATA 'Programs\DmzKarte'
$aus = Join-Path $projekt 'publish'

dotnet publish (Join-Path $projekt 'DmzKarte.csproj') -c Release -r win-x64 --self-contained true -o $aus --nologo -v q
if ($LASTEXITCODE -ne 0) { throw 'Bau fehlgeschlagen' }
if ($NurBauen) { Write-Output "Gebaut: $aus"; return }

# Laufende Fassung aus dem Zielordner beenden, sonst sind die Dateien gesperrt.
$exe = Join-Path $ziel 'DmzKarte.exe'
Get-Process DmzKarte -ErrorAction SilentlyContinue | Where-Object { $_.Path -and $_.Path -ieq $exe } | ForEach-Object {
    $null = $_.CloseMainWindow()
    if (-not $_.WaitForExit(5000)) { Stop-Process -Id $_.Id -Force }
}
New-Item -ItemType Directory -Force $ziel | Out-Null
robocopy $aus $ziel /MIR /R:2 /W:1 /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "Kopieren fehlgeschlagen ($LASTEXITCODE)" }
$global:LASTEXITCODE = 0

$sh = New-Object -ComObject WScript.Shell
foreach ($ordner in @([Environment]::GetFolderPath('Programs'), [Environment]::GetFolderPath('Desktop'))) {
    $lnk = $sh.CreateShortcut((Join-Path $ordner 'DMZ-Karte Hajin.lnk'))
    $lnk.TargetPath = $exe
    $lnk.WorkingDirectory = $ziel
    $lnk.Description = 'Interaktive Karte MW4 DMZ Hajin'
    $lnk.Save()
}
Start-Process -FilePath $exe
Write-Output "Installiert und gestartet: $exe"
