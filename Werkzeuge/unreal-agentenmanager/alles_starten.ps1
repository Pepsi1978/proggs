# Nach einem Neustart des Rechners oder der Sitzung: startet alle Dauerwächter, die fehlen (was schon läuft, bleibt). Aufruf: pwsh -NoProfile -File alles_starten.ps1
[Console]::OutputEncoding=[Text.Encoding]::UTF8; $W=$PSScriptRoot -replace '\\','/'
& "$W/helferwacht_start.ps1" | Out-Null; & "$W/kontextwacht_start.ps1" | Out-Null; & "$W/kontingentwacht_start.ps1" | Out-Null; & "$W/partner_schlange_start.ps1" | Out-Null; Start-Sleep 3
$E=& python -X utf8 "$W/einstellungen.py" | ConvertFrom-Json; if(-not $E){ 'Einstellungen fehlen oder sind fehlerhaft'; exit 1 }
foreach($d in $E.dauerprozesse){ if($d.start -and -not (Get-CimInstance Win32_Process | ? CommandLine -match $d.muster)){ & pwsh -NoProfile -File $d.start | Out-Null } }
$p=Get-CimInstance Win32_Process -Filter "Name like 'python%'" | ? { ($_.CommandLine -replace '\\','/') -match ([regex]::Escape("$W/helferwacht.py")+'"?\s+dauer') } | select -First 1
"$($E.projekt), Agentenmanager: " + $(if($p){"läuft (PID $($p.ProcessId))"}else{'FEHLT'})
$q=Get-CimInstance Win32_Process -Filter "Name like 'python%'" | ? { ($_.CommandLine -replace '\\','/') -match ([regex]::Escape("$W/kontingentwacht.py")+'"?\s+dauer') } | select -First 1
"Kontingentwächter: " + $(if($q){"läuft (PID $($q.ProcessId))"}elseif(-not $E.kontingent.quellen){'aus (keine Quellen eingetragen)'}else{'FEHLT'})
$s=Get-CimInstance Win32_Process -Filter "Name like 'python%'" | ? { ($_.CommandLine -replace '\\','/') -match ([regex]::Escape("$W/partner_schlange.py")+'"?\s+dauer') } | select -First 1
"Partner-Schlange: " + $(if($s){"läuft (PID $($s.ProcessId))"}elseif(-not $E.schlange.an){'aus'}else{'FEHLT'})
"Grafikkarte für Blender: " + $(if((Test-Path "$W/blender_skripte") -and -not (Test-Path "$($E.zwischenspeicher)/KARTE_AUS")){'an'}else{'AUS'})
"Danach in der Sitzung: Startprüfung ausführen (python -X utf8 $W/startpruefung.py) und ihre TUN-Liste abarbeiten"
