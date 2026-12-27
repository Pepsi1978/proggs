# Nur nach ausdrücklichem Ja des Nutzers ausführen. Autostart für diesen Benutzer, ohne Adminrechte: Verknüpfung im Autostart-Ordner, die alles_starten.ps1 unsichtbar ausführt.  Einrichten: autostart_einrichten.ps1   Entfernen: autostart_einrichten.ps1 weg
param([string]$Was='an')
$n=(Get-Content -Raw -Encoding utf8 "$PSScriptRoot/einstellungen.json" | ConvertFrom-Json).projekt
$z=Join-Path ([Environment]::GetFolderPath('Startup')) "Unreal-Agentenmanager $n.lnk"
if($Was -eq 'weg'){ if(Test-Path $z){ Remove-Item $z -Confirm:$false; 'Autostart entfernt' } else { 'war nicht eingerichtet' }; exit }
$s=(New-Object -ComObject WScript.Shell).CreateShortcut($z); $s.TargetPath=(Get-Command pwsh).Source; $s.Arguments='-NoProfile -WindowStyle Hidden -File "{0}\alles_starten.ps1"' -f $PSScriptRoot; $s.WindowStyle=7; $s.Description='Startet die Wächter des Unreal-Projekts'; $s.Save(); "Autostart eingerichtet: $z"
