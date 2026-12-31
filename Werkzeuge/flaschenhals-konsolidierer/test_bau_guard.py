"""Prüft den Kill-Schutz in claude-code-setup/hooks/build-ablauf-guard.py. Neuer Fehlalarm: Fall hier aufnehmen.

Aufruf im Ordner: python -X utf8 -m unittest test_bau_guard   (die Tabelle beschreibt Git Bash und läuft nur unter Windows)
"""
import importlib.util
import os
import unittest

HOOK = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "claude-code-setup", "hooks", "build-ablauf-guard.py")
_spec = importlib.util.spec_from_file_location("bau_guard", HOOK)
guard = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(guard)

A = 'powershell.exe -NoProfile -Command "Get-CimInstance Win32_Process'
Z = r' | % { Stop-Process -Id \$_.ProcessId -Force }"'
TAB = [  # (blockt?, Befehl im Bash-Werkzeug)
    # --- trifft die eigene Shell, muss blocken
    (True, A + r" | ? { \$_.CommandLine -match 'regler.py' }" + Z),
    (True, A + r" | ? { \$_.CommandLine -match 'k.sh' -and \$_.Name -ne 'powershell.exe' }" + Z),
    (True, A + r""" -Filter \"Name='powershell.exe'\" | ? { \$_.CommandLine -match 'x.ps1' }""" + Z),
    (True, A + r""" -Filter \"Name='python.exe' or Name='bash.exe'\" | ? { \$_.CommandLine -match 'x.py' }""" + Z),
    (True, A + r""" -Filter \"Name='python.exe' or CommandLine like '%x.py%'\" | ? { \$_.CommandLine -match 'x.py' }""" + Z),
    (True, A + r" | ? { \$_.Name -eq 'python.exe' -or \$_.CommandLine -match 'x.py' }" + Z),
    (True, A + r" | ? { \$_.Name -in 'bash.exe','python.exe' -and \$_.CommandLine -match 'x.sh' }" + Z),
    (True, A + r" | ? { \$_.Name -match 'python|bash' -and \$_.CommandLine -match 'x.sh' }" + Z),
    (True, A + r" | ? { \$_.Name -like '*' -and \$_.CommandLine -match 'x.sh' }" + Z),
    (True, A + r" | ? { \$_.Name -eq '$n' -and \$_.CommandLine -match 'x.sh' }" + Z),
    (True, A + r""" -Filter \"Name='python.exe'\" | select Name; Get-CimInstance Win32_Process | ? { \$_.CommandLine -match 'x.py' }""" + Z),
    (True, A + r" | ? { -not (\$_.Name -eq 'python.exe') -and \$_.CommandLine -match 'x.sh' }" + Z),
    (True, A + r" | ? { \$_.Name -like '?ash.exe' -and \$_.CommandLine -match 'x.sh' }" + Z),
    (True, 'pkill -f blick.py; ls'),
    # --- andere Prozesse, muss frei sein
    (False, A + r""" -Filter \"Name='python.exe'\" | ? { \$_.CommandLine -match 'boden_einzel' }""" + Z),
    (False, A + r""" -Filter \"name='blender.exe'\" | Where-Object { \$_.CommandLine -like '*a*' -or \$_.CommandLine -like '*b*' }""" + Z),
    (False, A + r""" -Filter \"Name='python.exe' or Name='pythonw.exe'\" | ? CommandLine -match 'x.py'""" + Z),
    (False, A + r""" -Filter \"Name like 'python%'\" | ? CommandLine -match 'x.py'""" + Z),
    (False, A + r" | ? { \$_.CommandLine -like '*listen.py*' -and \$_.Name -like 'python*' }" + Z),
    (False, A + r" | ? { \$_.CommandLine -like '*nadel*' -and \$_.Name -in 'python.exe','messen.exe' }" + Z),
    (False, A + r""" -Filter 'ProcessId=43924' | ? { \$_.CommandLine -match 'Kornsjoe' }""" + Z),
    (False, "git commit -m \"pkill -f x beendet nichts\""),
    (False, "taskkill //IM blender.exe //F"),
]


@unittest.skipUnless(os.name == "nt", "Tabelle gilt für Git Bash")
class KillSchutz(unittest.TestCase):
    def test_tabelle(self):
        for blockt, befehl in TAB:
            with self.subTest(befehl=befehl):
                self.assertEqual(bool(guard.selbstmord(befehl)), blockt)


if __name__ == "__main__":
    unittest.main()
