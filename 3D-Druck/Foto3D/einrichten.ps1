# Richtet „Foto zu 3D“ auf diesem Rechner ein. Mehrfach ausführbar: Vorhandenes bleibt, Fehlendes wird ergänzt.
# Braucht: Windows, NVIDIA-Karte mit mindestens 12 GB, uv, git, etwa 25 GB freien Platz.
$ErrorActionPreference = 'Stop'
$daten = Join-Path $env:LOCALAPPDATA 'Foto3D'
$python = Join-Path $daten 'venv\Scripts\python.exe'
$codeStaende = [ordered]@{
    'Hunyuan3D-2.1' = '82920d643c0dc2f7bfd7255f45f62d386edfe60c'
    'Hunyuan3D-2'   = 'f8db63096c8282cb27354314d896feba5ba6ff8a'
}

function Invoke-Schritt([string]$Was, [scriptblock]$Tun) {
    Write-Host "== $Was"
    & $Tun
    if ($LASTEXITCODE) { throw "$Was ist fehlgeschlagen (Code $LASTEXITCODE)." }
}

New-Item -ItemType Directory -Force "$daten\code", "$daten\modelle" | Out-Null

foreach ($name in $codeStaende.Keys) {
    $ziel = "$daten\code\$name"
    if (-not (Test-Path "$ziel\.git")) {
        Invoke-Schritt "Programmcode $name laden" { git clone --filter=blob:none --no-checkout "https://github.com/Tencent-Hunyuan/$name" $ziel }
    }
    Invoke-Schritt "Programmcode $name auf geprüften Stand setzen" {
        git -C $ziel cat-file -e "$($codeStaende[$name])^{commit}" 2>$null
        if ($LASTEXITCODE) { git -C $ziel fetch --depth 1 origin $codeStaende[$name] }
        git -C $ziel checkout --quiet $codeStaende[$name]
    }
}

if (-not (Test-Path $python)) { Invoke-Schritt 'Python 3.11 anlegen' { uv venv --python 3.11 "$daten\venv" } }
Invoke-Schritt 'PyTorch für die Grafikkarte' { uv pip install --python $python torch==2.7.1 torchvision==0.22.1 --index-url https://download.pytorch.org/whl/cu128 }
Invoke-Schritt 'Weitere Pakete' { uv pip install --python $python -r "$PSScriptRoot\requirements.txt" }

$hf = Join-Path $daten 'venv\Scripts\huggingface-cli.exe'
Invoke-Schritt 'Modell für ein Foto (7 GB)' { & $hf download tencent/Hunyuan3D-2.1 --revision 0b94677654c57bb9a6b6845cd7b704ccf551d327 --include 'hunyuan3d-dit-v2-1/*' LICENSE Notice.txt --local-dir "$daten\modelle\tencent\Hunyuan3D-2.1" }
Invoke-Schritt 'Modell für mehrere Fotos (5 GB)' { & $hf download tencent/Hunyuan3D-2mv --revision 3a761b539b29fe4ff64714813aa9560fd66f5de0 --include 'hunyuan3d-dit-v2-mv/config.yaml' 'hunyuan3d-dit-v2-mv/model.fp16.safetensors' LICENSE NOTICE --local-dir "$daten\modelle\tencent\Hunyuan3D-2mv" }
Invoke-Schritt 'Modell zum Freistellen (0,5 GB)' { & $hf download ZhengPeng7/BiRefNet --revision ee8863f3d5a45cee9a24359528309b5b8b8ced06 --include '*.py' '*.json' 'model.safetensors' --local-dir "$daten\modelle\BiRefNet" }

$desktop = [Environment]::GetFolderPath('Desktop')
$link = (New-Object -ComObject WScript.Shell).CreateShortcut("$desktop\Foto zu 3D.lnk")
$link.TargetPath = "$daten\venv\Scripts\pythonw.exe"
$link.Arguments = "`"$PSScriptRoot\app\start.pyw`""
$link.WorkingDirectory = "$PSScriptRoot\app"
$link.IconLocation = "$PSScriptRoot\app\foto3d.ico"
$link.Description = 'Aus Fotos ein 3D-Modell für den Drucker machen'
$link.Save()
Write-Host 'Fertig. Start: „Foto zu 3D“ auf dem Desktop.'
