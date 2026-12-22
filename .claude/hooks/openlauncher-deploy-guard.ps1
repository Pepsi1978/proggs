# openlauncher-deploy-guard: nur noch Huelle, die Logik steht in openlauncher-deploy-guard.py (Windows und Mac gemeinsam).
# .claude/settings.json ruft die .py direkt auf; die Huelle bedient Sitzungen, die noch die alte Hook-Zeile geladen haben.
try {
    $utf8 = [System.Text.UTF8Encoding]::new($false)
    [Console]::InputEncoding = $utf8; [Console]::OutputEncoding = $utf8; $OutputEncoding = $utf8
    [Console]::In.ReadToEnd() | python -X utf8 (Join-Path $PSScriptRoot 'openlauncher-deploy-guard.py') 2>$null
} catch { }
exit 0
