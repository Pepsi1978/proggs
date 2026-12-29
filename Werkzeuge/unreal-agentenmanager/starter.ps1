param([Parameter(Mandatory)][ValidateSet("helferwacht","kontextwacht","kontingentwacht","partner_schlange","fensterwacht")][string]$Name)
$ErrorActionPreference='Stop'
$W=$PSScriptRoot.Replace('\','/')
$cfg="$W/einstellungen.json"
if ($env:AGENTENMANAGER_EINSTELLUNGEN) {
    $cfg=(Resolve-Path -LiteralPath $env:AGENTENMANAGER_EINSTELLUNGEN).Path
}
$roh=Get-Content -Raw -Encoding UTF8 -LiteralPath $cfg | ConvertFrom-Json
$py=[Environment]::ExpandEnvironmentVariables([string]$roh.programme.python)
if (!$py -or $py -eq 'python') { $py=(Get-Command python -CommandType Application | Select-Object -First 1).Source }
$E=& $py -X utf8 "$W/einstellungen.py" | ConvertFrom-Json
if (!$E -or $LASTEXITCODE -ne 0) { throw 'Einstellungen fehlen' }
if (($Name -eq 'partner_schlange' -and !$E.schlange.an) -or
    ($Name -eq 'kontingentwacht' -and !$E.kontingent.quellen) -or
    ($Name -eq 'fensterwacht' -and !$E.fenster.an)) {return}
$Z=$E.zwischenspeicher
foreach($pfad in @($Z,$py,$cfg,$W)){
    if ($pfad -match '["%&|<>^!\r\n]'){ throw 'Unzulässiger Pfad für cmd' }
}
$zusatz=''
if ($Name -eq 'fensterwacht') {
    $zusatz=' '+([double]$E.fenster.abstand_s).ToString([Globalization.CultureInfo]::InvariantCulture)
}
$tor=[IO.File]::Open("$Z/$Name.start.lck",'OpenOrCreate','ReadWrite','None')
try {
    $m=[regex]::Escape("$W/$Name.py")+'"?\s+dauer(?:\s|$)'
    $da=Get-CimInstance Win32_Process -Filter "Name like 'python%'" | Where-Object { ($_.CommandLine -replace '\\','/') -match $m }
    if ($da) { return }
    $b='cmd.exe /d /v:off /c "set "AGENTENMANAGER_EINSTELLUNGEN={0}" && "{1}" -u -X utf8 "{2}/{3}.py" dauer{4} >> "{5}/{3}.log" 2>&1"' -f $cfg,$py,$W,$Name,$zusatz,$Z
    $s=New-CimInstance -ClassName Win32_ProcessStartup -ClientOnly -Property @{ShowWindow=[uint16]0}
    $r=Invoke-CimMethod Win32_Process -MethodName Create -Arguments @{CommandLine=$b;ProcessStartupInformation=$s}
    if($r.ReturnValue -ne 0 -or !$r.ProcessId){ throw "Prozessstart fehlgeschlagen, CIM-Code $($r.ReturnValue)" }
    $r.ProcessId
} finally {
    $tor.Dispose()
}
