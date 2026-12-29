# Startet die Partner-Schlange (partner_schlange.py dauer) dieses Projekts unabhängig von der aufrufenden Konsole; läuft sie schon oder ist sie ausgeschaltet, passiert nichts
[Console]::OutputEncoding=[Text.Encoding]::UTF8; $W=$PSScriptRoot -replace '\\','/'
$py=(Get-Command python -ErrorAction SilentlyContinue).Source; $roh=Get-Content -Raw -Encoding utf8 $(if($env:AGENTENMANAGER_EINSTELLUNGEN){$env:AGENTENMANAGER_EINSTELLUNGEN}else{"$W/einstellungen.json"}) | ConvertFrom-Json
if($roh.programme.python -and $roh.programme.python -ne 'python'){ $py=$roh.programme.python }
$E=& $py -X utf8 "$W/einstellungen.py" | ConvertFrom-Json; if(-not $E){ exit 1 }; if(-not $E.schlange.an){ exit 0 }
$da=Get-CimInstance Win32_Process -Filter "Name like 'python%'" | ? { ($_.CommandLine -replace '\\','/') -match ([regex]::Escape("$W/partner_schlange.py")+'"?\s+dauer') }
if(-not $da){
 $b='cmd.exe /c ""{0}" -u -X utf8 "{1}/partner_schlange.py" dauer >> "{2}/partner_schlange.log" 2>&1"' -f $py,$W,$E.zwischenspeicher
 $s=New-CimInstance -ClassName Win32_ProcessStartup -ClientOnly -Property @{ShowWindow=[uint16]0}
 (Invoke-CimMethod Win32_Process -MethodName Create -Arguments @{CommandLine=$b;ProcessStartupInformation=$s}).ProcessId }
