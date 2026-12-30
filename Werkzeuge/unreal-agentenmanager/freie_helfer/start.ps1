# Startet die Warteschlange der freien Helfer unabhängig von der Konsole; läuft sie schon, passiert nichts
param([Parameter(Mandatory)][string]$Projekt,[string]$Quelle="$Projekt/Source",[string]$Ordner='D:/freie_helfer',[string]$Zwischen="$Projekt/Zwischenspeicher")
if(-not (Get-CimInstance Win32_Process -Filter "Name like 'python%'" | ? CommandLine -match 'frei_schlange\.py')){
 $py=(Get-Command python).Source; New-Item -ItemType Directory -Force "$Ordner/schlange" | Out-Null
 $b="cmd.exe /c `"set `"FREI_ORDNER=$Ordner`"& set `"FREI_PROJEKT=$Projekt`"& set `"FREI_QUELLE=$Quelle`"& set `"FREI_ZWISCHEN=$Zwischen`"& `"$py`" -u -X utf8 `"$PSScriptRoot\frei_schlange.py`" >> `"$Ordner/schlange/lauf.log`" 2>&1`""
 $s=New-CimInstance -ClassName Win32_ProcessStartup -ClientOnly -Property @{ShowWindow=[uint16]0}
 (Invoke-CimMethod Win32_Process -MethodName Create -Arguments @{CommandLine=$b;ProcessStartupInformation=$s}).ProcessId }
