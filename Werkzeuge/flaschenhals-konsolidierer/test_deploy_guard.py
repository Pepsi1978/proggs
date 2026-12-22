"""Prüft .claude/hooks/openlauncher-deploy-guard.py: Was muss blocken, was muss frei sein? Neuer Fehlalarm: Fall hier aufnehmen.

Aufruf im Ordner: python -X utf8 -m unittest test_deploy_guard   (Mac: python3; die Windows-Tabelle läuft nur unter Windows)
"""
import importlib.util
import os
import unittest

HOOK = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".claude", "hooks", "openlauncher-deploy-guard.py")
_spec = importlib.util.spec_from_file_location("deploy_guard", HOOK)
guard = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(guard)

R = r"C:\Users\barwa\proggs"
B, P = "Bash", "PowerShell"
TAB = [  # (Handgriffe erwartet, Werkzeug, cwd, Befehl)
    # --- muss weiter blocken
    ("Bauen", B, R, "dotnet build OpenLauncher/OpenLauncher.csproj -c Release"),
    ("Bauen", P, R, r"dotnet build OpenLauncher\OpenLauncher.csproj -c Release --nologo -v q"),
    ("Bauen", P, R, r"cd C:\Users\barwa\proggs\OpenLauncher; dotnet build -c Release"),
    ("Bauen", B, R, "cd ~/proggs/OpenLauncher && dotnet build -c Release 2>&1 | tail -5"),
    ("Bauen", B, R, "cd /c/Users/barwa/proggs && (cd OpenLauncher && dotnet build)"),
    ("Bauen", P, R, r'Set-Location "$env:USERPROFILE\proggs\OpenLauncher"; dotnet publish -c Release'),
    ("Bauen", P, R, r"Push-Location OpenLauncher; dotnet msbuild /t:Build; Pop-Location"),
    ("Bauen", P, R + r"\OpenLauncher", "dotnet build -c Release"),
    ("Bauen", P, R + r"\OpenLauncher", "dotnet build . -c Release"),
    ("Bauen", P, R + r"\UpdateZentrale", r"dotnet build ..\OpenLauncher\OpenLauncher.csproj"),
    ("Bauen", P, R, r"$p='OpenLauncher\OpenLauncher.csproj'; dotnet build $p -c Release"),
    ("Bauen", P, R, r"dotnet build (Get-Item OpenLauncher\*.csproj) -c Release"),
    ("Bauen", B, R, 'P=$(ls OpenLauncher/*.csproj); dotnet build "$P" -c Release'),
    ("Bauen", P, R, "dotnet build `\n  OpenLauncher\\OpenLauncher.csproj `\n  -c Release"),
    ("Bauen", B, R, "dotnet build \\\n  OpenLauncher/OpenLauncher.csproj"),
    ("Bauen", P, R, r'dotnet publish OpenLauncher\OpenLauncher.csproj -o "$env:TEMP\x"'),
    ("Bauen", P, R, r"dotnet build OpenLauncher\OpenLauncher.csproj -o C:\Users\barwa\proggs\OpenLauncher\bin\neu"),
    ("Bauen", B, R, 'dotnet build UpdateZentrale/UpdateZentrale.csproj; dotnet build "C:/Users/barwa/proggs/OpenLauncher/OpenLauncher.csproj"'),
    ("Bauen", B, R, 'pwsh -NoProfile -Command "dotnet build OpenLauncher/OpenLauncher.csproj"'),
    ("Bauen", B, R, "bash <<'EOF'\ndotnet build OpenLauncher/OpenLauncher.csproj\nEOF"),
    ("Bauen", P, R, r"dotnet build OpenLauncher\OpenLauncher.csproj -o $unbekannt"),
    ("Beenden", P, R, "Stop-Process -Name OpenLauncher -Force"),
    ("Beenden", P, R, "Get-Process OpenLauncher -ErrorAction SilentlyContinue | Stop-Process -Force"),
    ("Beenden", P, R, "Get-Process -Name 'OpenLauncher' | Stop-Process"),
    ("Beenden", P, R, "$p = Get-Process OpenLauncher; Stop-Process -Id $p.Id"),
    ("Beenden", P, R, "(Get-Process OpenLauncher).CloseMainWindow()"),
    ("Beenden", P, R, "(Get-Process openlauncher).Kill()"),
    ("Beenden", P, R, "(Get-Process openlauncher).Kill($true)"),
    ("Beenden", B, R, "taskkill //IM OpenLauncher.exe //F"),
    ("Beenden", B, R, "taskkill /F /IM openlauncher.exe"),
    ("Beenden", P, R, "Get-Process | Where-Object Name -eq 'OpenLauncher' | Stop-Process"),
    ("Beenden", P, R, "Get-Process | ? { $_.ProcessName -like '*OpenLauncher*' } | Stop-Process"),
    ("Beenden", P, R, r"Get-Process | ? { $_.Path -like '*\OpenLauncher\bin\*' } | Stop-Process"),
    ("Beenden", P, R, r"Get-Process | ? Path -like '*\OpenLauncher\*' | Stop-Process"),
    ("Beenden", P, R, "Get-CimInstance Win32_Process -Filter \"Name='OpenLauncher.exe'\" | % { Stop-Process -Id $_.ProcessId }"),
    ("Beenden", P, R, "foreach ($n in 'OpenLauncher','UpdateZentrale') { Stop-Process -Name $n }"),
    ("Beenden", B, R, 'pwsh -NoProfile -Command "Stop-Process -Name OpenLauncher"'),
    ("Beenden", B, R, 'pwsh -NoProfile -Command "Stop-Process -Name \\"OpenLauncher\\""'),
    ("Beenden", B, R, "cmd //c \"taskkill /IM OpenLauncher.exe\""),
    ("Beenden", B, R, "bash -c 'taskkill //IM OpenLauncher.exe'"),
    ("Starten", P, R, r"Start-Process C:\Users\barwa\proggs\OpenLauncher\bin\Release\net8.0-windows10.0.19041.0\win-x64\OpenLauncher.exe"),
    ("Starten", P, R, r'Start-Process "$env:USERPROFILE\Desktop\OpenLauncher.lnk"'),
    ("Starten", P, R, r"$exe='C:\Users\barwa\proggs\OpenLauncher\bin\Release\OpenLauncher.exe'; Start-Process $exe"),
    ("Starten", P, R, r"Invoke-Item C:\Users\barwa\proggs\OpenLauncher\bin\Release"),
    ("Starten", P, R, "Start-Process OpenLauncher"),
    ("Starten", P, R, r"Start-Process dotnet -ArgumentList 'build','OpenLauncher\OpenLauncher.csproj'"),
    ("Bauen+Beenden+Starten", P, R, r"Stop-Process -Name OpenLauncher; dotnet build OpenLauncher\OpenLauncher.csproj -c Release; Start-Process OpenLauncher\bin\Release\OpenLauncher.exe"),
    # --- muss frei sein
    ("", P, R, r"pwsh C:\Users\barwa\proggs\OpenLauncher\update-launcher.ps1"),
    ("", B, R, "pwsh -NoProfile -File OpenLauncher/update-launcher.ps1"),
    ("", P, R, r"Start-Process pwsh -ArgumentList '-File','C:\Users\barwa\proggs\OpenLauncher\update-launcher.ps1'"),
    ("", P, R, "Get-Process OpenLauncher | Select-Object Id,StartTime"),
    ("", P, R, r"Get-Item OpenLauncher\bin\Release\net8.0-windows10.0.19041.0\win-x64\OpenLauncher.exe | Select-Object LastWriteTime"),
    ("", P, R, r'dotnet build OpenLauncher\OpenLauncher.csproj -c Release -o "$env:TEMP\claude\ol-check"'),
    ("", B, R, 'D="C:/Users/barwa/AppData/Local/Temp/ol-pruefbau"; dotnet build OpenLauncher/OpenLauncher.csproj -c Release -o "$D" --nologo -v q 2>&1 > "$TEMP/ol.log"'),
    ("", B, R, 'S="C:/Users/barwa/AppData/Local/Temp/claude/s/1/scratchpad"; dotnet build OpenLauncher/OpenLauncher.csproj -o "$S/pruef"'),
    ("", P, R, r"$Aus = 'C:\Users\barwa\AppData\Local\Temp\x'; dotnet build OpenLauncher\OpenLauncher.csproj --output $aus"),
    ("", B, R, "dotnet build C:/Users/barwa/AppData/Local/Temp/claude/s/1/scratchpad/wt/OpenLauncher/OpenLauncher.csproj"),
    ("", B, R, "cd ~/proggs/UpdateZentrale && dotnet build -c Release && git add ../OpenLauncher/models.json"),
    ("", P, R, r"dotnet build UpdateZentrale\UpdateZentrale.csproj; git status --short OpenLauncher\models.json"),
    ("", P, R + r"\OpenLauncher", r"dotnet build ..\UpdateZentrale\UpdateZentrale.csproj"),
    ("", B, R, "cd ~/proggs/UpdateZentrale && python -X utf8 - <<'EOF'\ns='OpenLauncher/models.json'\nprint('dotnet build OpenLauncher/OpenLauncher.csproj')\nEOF\ndotnet build -v q"),
    ("", B, R, "cat > x.ps1 <<'E'\n$exe='C:\\Users\\barwa\\proggs\\OpenLauncher\\bin\\Release\\OpenLauncher.exe'\nStart-Process $exe\nE\nls"),
    ("", P, R, "@'\nStop-Process -Name OpenLauncher\n'@ | Set-Content notiz.md"),
    ("", P, R, "if($c.CommandLine -match 'openlauncher-claude-settings'){ Stop-Process -Id $x.p -Force }"),
    ("", P, R, r"Stop-Process -Name 'LM Studio' -Force; Get-Content OpenLauncher\OpenLauncher.csproj"),
    ("", B, R, 'git commit -m "OpenLauncher: Stop-Process und dotnet build OpenLauncher/OpenLauncher.csproj im Text"'),
    ("", P, R, "git commit -m 'OpenLauncher (1.24.146): x'; Stop-Process -Name UpdateZentrale"),
    ("", B, R, "grep -rn 'Stop-Process' OpenLauncher/Services"),
    ("", P, R, r"Start-Process chrome 'C:\Users\barwa\proggs\OpenLauncher\Profiles\x.html'"),
    ("", P, R, r"Start-Process notepad OpenLauncher\README.md"),
    ("", B, R, "ls ~/.openlauncher/vorwaermen; Start-Process python"),
    ("", B, R, "dotnet build OpenLauncherServer/x.csproj"),
    ("", P, R, r"dotnet build OpenLauncher\OpenLauncher.csproj -c Release # guard-aus"),
    ("", B, R, "echo hallo"),
]

# Mac: (Handgriffe erwartet, Befehl), Stand der .sh-Fassung vom 19.11.2026
MAC = [
    ('Beenden', 'killall OpenLauncher'),
    ('Beenden', 'pkill -x OpenLauncher'),
    ('Starten', 'open -a OpenLauncher'),
    ('Starten', 'open /Applications/OpenLauncher.app'),
    ('', 'open -R /Applications/OpenLauncher.app'),
    ('Beenden', 'osascript -e \'quit app "OpenLauncher"\''),
    ('', 'bash OpenLauncherMac/build.sh'),
    ('', 'bash OpenLauncherMac/update-launcher.sh; open -a OpenLauncher'),
    ('', "cat > x.sh <<'E'\nkillall OpenLauncher\nE"),
    ('Beenden', "bash <<'E'\nkillall OpenLauncher\nE"),
    ('', 'git commit -m "killall OpenLauncher"'),
    ('Starten', '"/Applications/OpenLauncher.app/Contents/MacOS/OpenLauncher"'),
    ('Beenden', 'sudo killall -9 OpenLauncher'),
    ('', 'dotnet build OpenLauncher/OpenLauncher.csproj'),
    ('', 'git status'),
    ('Starten', 'timeout 5 open -na OpenLauncher'),
    ('', 'cat OpenLauncher/Profiles/x; killall Finder'),
]


class DeployGuard(unittest.TestCase):
    @unittest.skipUnless(os.name == "nt", "Pfadregeln der Windows-Tabelle gelten nur unter Windows")
    def test_windows(self):
        for soll, werkzeug, cwd, befehl in TAB:
            with self.subTest(befehl=befehl):
                self.assertEqual("+".join(guard.pruefe({"tool_name": werkzeug, "tool_input": {"command": befehl}, "cwd": cwd}, False)), soll)

    def test_mac(self):
        for soll, befehl in MAC:
            with self.subTest(befehl=befehl):
                self.assertEqual("+".join(guard.pruefe({"tool_name": B, "tool_input": {"command": befehl}, "cwd": "/Users/frank/proggs"}, True)), soll)

    def test_kaputte_eingabe_blockt_nie(self):
        self.assertEqual(guard.pruefe({}, False), [])
        self.assertEqual(guard.pruefe({"tool_input": {"command": None}}, True), [])


if __name__ == "__main__":
    unittest.main()
