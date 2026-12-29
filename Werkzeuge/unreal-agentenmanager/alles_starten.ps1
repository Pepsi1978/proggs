$ErrorActionPreference='Stop'
# Nach einem Neustart des Rechners oder der Sitzung: startet alle Dauerwächter, die fehlen (was schon läuft, bleibt). Aufruf: pwsh -NoProfile -File alles_starten.ps1
[Console]::OutputEncoding=[Text.Encoding]::UTF8; $W=$PSScriptRoot -replace '\\','/'
if (Test-Path "$W/wacht_start.ps1") { & "$W/wacht_start.ps1" | Out-Null }
& "$W/helferwacht_start.ps1"  | Out-Null; & "$W/kontextwacht_start.ps1" | Out-Null; & "$W/kontingentwacht_start.ps1" | Out-Null; & "$W/partner_schlange_start.ps1" | Out-Null; Start-Sleep 3
$cfg="$W/einstellungen.json"
if ($env:AGENTENMANAGER_EINSTELLUNGEN) { $cfg=(Resolve-Path -LiteralPath $env:AGENTENMANAGER_EINSTELLUNGEN).Path }
$roh=Get-Content -Raw -Encoding UTF8 -LiteralPath $cfg | ConvertFrom-Json
$py=[Environment]::ExpandEnvironmentVariables([string]$roh.programme.python)
if (!$py -or $py -eq 'python') { $py=(Get-Command python -CommandType Application | Select-Object -First 1).Source }
$E=& $py -X utf8 "$W/einstellungen.py" | ConvertFrom-Json; if(-not $E){ 'Einstellungen fehlen oder sind fehlerhaft'; exit 1 }
foreach($d in $E.dauerprozesse){ if($d.start -and -not (Get-CimInstance Win32_Process | ? CommandLine -match $d.muster)){ & pwsh -NoProfile -File $d.start | Out-Null } }
$p=Get-CimInstance Win32_Process -Filter "Name like 'python%'" | ? { ($_.CommandLine -replace '\\','/') -match ([regex]::Escape("$W/helferwacht.py")+'"?\s+dauer') } | select -First 1
"$($E.projekt), Agentenmanager: " + $(if($p){"läuft (PID $($p.ProcessId))"}else{'FEHLT'})
$q=Get-CimInstance Win32_Process -Filter "Name like 'python%'" | ? { ($_.CommandLine -replace '\\','/') -match ([regex]::Escape("$W/kontingentwacht.py")+'"?\s+dauer') } | select -First 1
"Kontingentwächter: " + $(if($q){"läuft (PID $($q.ProcessId))"}elseif(-not $E.kontingent.quellen){'aus (keine Quellen eingetragen)'}else{'FEHLT'})
$s=Get-CimInstance Win32_Process -Filter "Name like 'python%'" | ? { ($_.CommandLine -replace '\\','/') -match ([regex]::Escape("$W/partner_schlange.py")+'"?\s+dauer') } | select -First 1
"Partner-Schlange: " + $(if($s){"läuft (PID $($s.ProcessId))"}elseif(-not $E.schlange.an){'aus'}else{'FEHLT'})
if ($E.kontingent.quellen -contains 'kimi') {
    $kProg = [string]$E.partner.kimi.programm; if (!$kProg) { $kProg = 'kimi' }
    $kDa = (Get-Command $kProg -ErrorAction SilentlyContinue) -or (Test-Path -LiteralPath $kProg)
    $kArten = @($E.partner.kimi.aufgabenarten)
    "Partner Kimi: " + $(if(!$kDa){"CLI ($kProg) fehlt (optional)"}elseif($kArten.Count -eq 0){'bereit, Freigabeliste leer (gesperrt)'}else{"bereit, Freigabeliste: $($kArten -join ', ')"})
}
"Grafikkarte für Blender: " + $(if((Test-Path "$W/blender_skripte") -and -not (Test-Path "$($E.zwischenspeicher)/KARTE_AUS")){'an'}else{'AUS'})
"Danach in der Sitzung: Startprüfung ausführen (python -X utf8 $W/startpruefung.py) und ihre TUN-Liste abarbeiten"
