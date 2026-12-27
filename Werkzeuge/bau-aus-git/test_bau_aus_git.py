# Durchlauf der beiden Update-Skripte gegen Wegwerf-Repos: python -X utf8 test_bau_aus_git.py [launcher|overlay]
# Die Skripte werden mit anderen Namen kopiert, damit nie der laufende OpenLauncher oder das laufende Overlay getroffen wird.
import ctypes, os, re, shutil, socket, subprocess, sys, tempfile, time, unittest, uuid

REPO = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
AUS = subprocess.CREATE_NO_WINDOW
# Unsichtbares Fenster ausserhalb des Bildschirms, ohne Taskleiste und ohne Fokus: CloseMainWindow braucht ein Fenster ohne
# Besitzer (ShowInTaskbar = false gaebe ihm einen).
APP = '''using System; using System.Windows.Forms;
class F : Form { protected override bool ShowWithoutActivation => true;
  protected override CreateParams CreateParams { get { var c = base.CreateParams; c.ExStyle = c.ExStyle & ~0x40000 | 0x08000080; return c; } }
  public F() { Opacity = 0; StartPosition = FormStartPosition.Manual; Left = -32000; Text = "%s"; } }
static class P { [STAThread] static void Main() { %s Application.Run(new F()); } }
'''


def git(ordner, *args):
    e = subprocess.run(['git', '-c', 'user.name=t', '-c', 'user.email=t@t', '-c', 'core.autocrlf=false', *args], cwd=ordner, capture_output=True, text=True, encoding='utf-8', creationflags=AUS)
    assert e.returncode == 0, e.stderr
    return e.stdout.strip()


def schreibe(pfad, text):
    os.makedirs(os.path.dirname(pfad), exist_ok=True)
    with open(pfad, 'w', encoding='utf-8') as f:
        f.write(text)


def lies(*teile):
    with open(os.path.join(*teile), encoding='utf-8-sig') as f:
        return f.read()


class Gesperrt:
    """Haelt eine Datei wie ein Virenscanner: lesbar, aber nicht ersetzbar."""
    def __init__(self, pfad): self.pfad = pfad

    def __enter__(self):
        k = ctypes.WinDLL('kernel32', use_last_error=True)
        k.CreateFileW.restype = ctypes.c_void_p
        self.h = k.CreateFileW(self.pfad, 0x80000000, 1, None, 3, 0, None)
        assert self.h not in (None, ctypes.c_void_p(-1).value), ctypes.get_last_error()

    def __exit__(self, *_): ctypes.WinDLL('kernel32').CloseHandle(ctypes.c_void_p(self.h))


class Basis(unittest.TestCase):
    prozess = ''

    def setUp(self):
        self.prozess += uuid.uuid4().hex[:6]   # je Test ein eigener Prozessname: die Tests laufen auch gleichzeitig
        self.repo = os.path.realpath(tempfile.mkdtemp(prefix='uz-bau-'))
        shutil.copytree(os.path.join(REPO, 'Werkzeuge', 'start-ohne-pipe'), os.path.join(self.repo, 'Werkzeuge', 'start-ohne-pipe'))
        shutil.copytree(os.path.join(REPO, 'Werkzeuge', 'bau-aus-git'), os.path.join(self.repo, 'Werkzeuge', 'bau-aus-git'), ignore=shutil.ignore_patterns('*.py', '__pycache__'))
        schreibe(os.path.join(self.repo, '.gitignore'), 'bin/\nobj/\npublish/\n')
        git(self.repo, 'init', '-q', '-b', 'main')

    def tearDown(self):
        subprocess.run(['taskkill', '/F', '/IM', self.prozess + '.exe'], capture_output=True, creationflags=AUS)
        time.sleep(.5)
        shutil.rmtree(self.repo, ignore_errors=True)

    def pids(self):
        e = subprocess.run(['tasklist', '/FI', f'IMAGENAME eq {self.prozess}.exe', '/FO', 'CSV', '/NH'], capture_output=True, text=True, creationflags=AUS)
        return re.findall(r'\.exe","(\d+)"', e.stdout)

    def commit(self, text='x'):
        git(self.repo, 'add', '-A')
        git(self.repo, 'commit', '-qm', text)
        return git(self.repo, 'rev-parse', 'HEAD')

    def pwsh(self, *args):
        # In eine Datei statt in eine Pipe: das gestartete Programm hielte sie offen.
        aus = os.path.join(self.repo, 'obj', 'ausgabe.txt')
        os.makedirs(os.path.dirname(aus), exist_ok=True)
        with open(aus, 'wb') as f:
            code = subprocess.run(['pwsh', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', *args], cwd=self.repo, stdout=f, stderr=subprocess.STDOUT, creationflags=AUS, timeout=170).returncode
        return code, lies(aus)


class Launcher(Basis):
    prozess = 'UzTestStarter'

    def setUp(self):
        super().setUp()
        self.app = os.path.join(self.repo, self.prozess)
        self.skript = os.path.join(self.app, 'update-launcher.ps1')
        schreibe(self.skript, lies(REPO, 'OpenLauncher', 'update-launcher.ps1').replace('OpenLauncher', self.prozess))
        self.version('1.0.1')
        self.ziel = os.path.join(self.app, 'bin', 'Release', 'net8.0-windows10.0.19041.0', 'win-x64')

    def version(self, v, vorher=''):
        schreibe(os.path.join(self.app, self.prozess + '.csproj'), f'''<Project Sdk="Microsoft.NET.Sdk"><PropertyGroup><OutputType>WinExe</OutputType>
<TargetFramework>net8.0-windows10.0.19041.0</TargetFramework><UseWindowsForms>true</UseWindowsForms><RuntimeIdentifier>win-x64</RuntimeIdentifier><SelfContained>false</SelfContained>
<EnableDefaultCompileItems>false</EnableDefaultCompileItems><Version>{v}</Version></PropertyGroup><ItemGroup><Compile Include="App.cs" /></ItemGroup></Project>''')
        schreibe(os.path.join(self.app, 'App.cs'), APP % (self.prozess, vorher))

    def lauf(self, *args): return self.pwsh(self.skript, '-Force', *args)

    def test_ablauf(self):
        sha = self.commit()
        # 1. Halbfertige Datei einer anderen Sitzung: gebaut wird trotzdem, aus HEAD.
        schreibe(os.path.join(self.app, 'App.cs'), 'halbfertig {')
        code, aus = self.lauf()
        self.assertEqual(code, 0, aus)
        self.assertIn('LAUNCHER_UPDATE_STATUS=started VERSION=1.0.1', aus)
        self.assertEqual(lies(self.ziel, 'quelle-commit.txt'), sha)
        self.assertFalse([o for o in os.listdir(os.path.join(self.app, 'obj')) if o.startswith('update-')])
        self.assertFalse(os.path.exists(self.ziel + '.alt'))
        alt = self.pids()
        self.assertEqual(len(alt), 1)

        # 2. Dieselbe offene Datei macht den Build nicht "veraltet".
        code, aus = self.lauf()
        self.assertIn('already-current VERSION=1.0.1', aus)

        # 3. Roter Bau: der laufende Launcher bleibt offen.
        self.version('1.0.2')
        schreibe(os.path.join(self.app, 'App.cs'), 'kaputt {')
        self.commit()
        code, aus = self.lauf()
        self.assertEqual(code, 1)
        self.assertIn('LAUNCHER_UPDATE_STATUS=failed', aus)
        self.assertEqual(self.pids(), alt)

        # 4. Gesperrte Datei beim Einspielen: die alte Fassung ist ganz zurueck und laeuft wieder.
        self.version('1.0.3')
        self.commit()
        with Gesperrt(os.path.join(self.ziel, self.prozess + '.deps.json')):
            code, aus = self.lauf()
        self.assertEqual(code, 1, aus)
        self.assertIn('vollstaendig zurueck; sie laeuft wieder', aus)
        self.assertEqual(lies(self.ziel, 'quelle-commit.txt'), sha)
        self.assertIn('1.0.1', lies(self.ziel, self.prozess + '.deps.json'))
        self.assertEqual(len(self.pids()), 1)

    def test_absturz_und_konflikt(self):
        self.commit()
        code, aus = self.lauf()
        self.assertEqual(code, 0, aus)
        # 5. Die neue Fassung beendet sich sofort: die alte liegt wieder bereit.
        self.version('1.0.2', 'return;')
        self.commit()
        code, aus = self.lauf()
        self.assertEqual(code, 1, aus)
        self.assertIn('beendete sich sofort wieder; die bisherige Fassung ist zurueck und laeuft wieder', aus)
        self.assertIn('1.0.1', lies(self.ziel, self.prozess + '.deps.json'))
        self.assertEqual(len(self.pids()), 1)
        self.assertFalse(os.path.exists(self.ziel + '.alt'))
        # 6. Konfliktmarker im Ordner: nichts bauen, nichts beenden.
        git(self.repo, 'checkout', '-qb', 'b')
        schreibe(os.path.join(self.app, 'models.json'), 'b\n')
        self.commit()
        git(self.repo, 'checkout', '-q', 'main')
        schreibe(os.path.join(self.app, 'models.json'), 'a\n')
        self.commit()
        subprocess.run(['git', '-c', 'user.name=t', '-c', 'user.email=t@t', 'merge', 'b'], cwd=self.repo, capture_output=True, creationflags=AUS)
        code, aus = self.lauf()
        self.assertEqual(code, 1)
        self.assertIn('LAUNCHER_UPDATE_STATUS=refused', aus)


class Overlay(Basis):
    prozess = 'UzTestOverlay'

    def setUp(self):
        super().setUp()
        self.app = os.path.join(self.repo, self.prozess + '-Windows')
        self.skript = os.path.join(self.repo, 'rebuild-overlay.ps1')
        text = lies(REPO, 'rebuild-overlay.ps1').replace('TerminalVoiceOverlay', self.prozess).replace('ClaudeVoiceOverlay', 'UzTestAlt')
        with socket.socket() as frei:   # je Test ein eigener Port: die Tests laufen auch gleichzeitig
            frei.bind(('127.0.0.1', 0))
            self.port = str(frei.getsockname()[1])
        text = text.replace('Spracheingabe - ', 'UzTest - ').replace('5723', self.port).replace('5724', self.port)
        frage = 'switch (Show-UpdateDialog -Names $names)'
        self.assertIn(frage, text)
        schreibe(self.skript, text.replace(frage, "switch ('yes')"))
        shutil.copy(os.path.join(REPO, 'voice-overlay-deploy-guard.ps1'), self.repo)
        schreibe(os.path.join(self.repo, 'Jarvis/app/src/main/assets/parakeet/bpe.vocab'), 'v')
        self.version('1.0.1')
        self.ziel = os.path.join(self.app, 'publish')

    def version(self, v, vorher=''):
        schreibe(os.path.join(self.app, self.prozess + '.csproj'), f'''<Project Sdk="Microsoft.NET.Sdk"><PropertyGroup><OutputType>WinExe</OutputType>
<TargetFramework>net8.0-windows</TargetFramework><UseWindowsForms>true</UseWindowsForms><EnableDefaultCompileItems>false</EnableDefaultCompileItems><Version>{v}</Version></PropertyGroup>
<ItemGroup><Compile Include="App.cs" /><Content Include="..\\Jarvis\\app\\src\\main\\assets\\parakeet\\bpe.vocab" Link="bpe.vocab"><CopyToPublishDirectory>PreserveNewest</CopyToPublishDirectory>
<ExcludeFromSingleFile>true</ExcludeFromSingleFile></Content></ItemGroup></Project>''')
        schreibe(os.path.join(self.app, 'App.cs'), APP % (self.prozess, vorher))

    def lauf(self): return self.pwsh(self.skript, 'TVO')

    def test_ablauf(self):
        self.commit()
        schreibe(os.path.join(self.app, 'App.cs'), 'halbfertig {')
        schreibe(os.path.join(self.ziel, '.env'), 'bleibt')
        code, aus = self.lauf()
        self.assertEqual(code, 0, aus)
        self.assertIn('OVERLAY_UPDATE_STATUS=started', aus)
        self.assertEqual(lies(self.ziel, '.env'), 'bleibt')
        self.assertTrue(os.path.exists(os.path.join(self.ziel, 'bpe.vocab')))
        self.assertFalse(os.path.exists(self.ziel + '.alt'))
        self.assertFalse([o for o in os.listdir(os.path.join(self.app, 'obj')) if o.startswith('update-')])
        alt = self.pids()
        self.assertEqual(len(alt), 1)

        # Roter Bau: das Overlay laeuft weiter, dieselbe PID.
        self.version('1.0.2')
        schreibe(os.path.join(self.app, 'App.cs'), 'kaputt {')
        self.commit()
        code, aus = self.lauf()
        self.assertEqual(code, 1)
        self.assertIn('OVERLAY_UPDATE_STATUS=failed', aus)
        self.assertEqual(self.pids(), alt)

        # Gesperrte Datei beim Einspielen: alte Fassung ganz zurueck und wieder gestartet.
        self.version('1.0.3')
        self.commit()
        with Gesperrt(os.path.join(self.ziel, self.prozess + '.pdb')):
            code, aus = self.lauf()
        self.assertEqual(code, 1, aus)
        self.assertIn('vollstaendig zurueck', aus)
        self.assertEqual(len(self.pids()), 1)
        self.assertNotEqual(self.pids(), alt)


    def test_neue_fassung_startet_nicht(self):
        # Zwei Startversuche scheitern, die gesicherte Fassung kommt zurueck und laeuft. Kurze Frist statt zweimal 90 s.
        self.commit()
        text = lies(self.skript)
        self.assertIn('$StartupTimeoutSeconds = 90', text)
        self.assertIn('$PortGraceSeconds = 20', text)
        schreibe(self.skript, text.replace('$StartupTimeoutSeconds = 90', '$StartupTimeoutSeconds = 8').replace('$PortGraceSeconds = 20', '$PortGraceSeconds = 2'))
        code, aus = self.lauf()
        self.assertEqual(code, 0, aus)
        # Haengt mit offenem Port, antwortet aber nie: der Prozess lebt, die Pruefung scheitert trotzdem.
        self.version('1.0.2', 'var l = new System.Net.Sockets.TcpListener(System.Net.IPAddress.Loopback, ' + self.port + '); l.Start();')
        self.commit()
        code, aus = self.lauf()
        self.assertEqual(code, 1, aus)
        self.assertIn('Hole die bisherige Version zurueck', aus)
        self.assertEqual(len(self.pids()), 1)
        self.assertFalse(os.path.exists(self.ziel + '.alt'))

    def test_zweiter_lauf_wartet_auf_den_ersten(self):
        halter = subprocess.Popen(['pwsh', '-NoProfile', '-Command', f"$m = [Threading.Mutex]::new($true, 'Local\\{self.prozess}.Deployment'); 'hat'; Start-Sleep 12"],
                                  stdout=subprocess.PIPE, creationflags=AUS)
        self.addCleanup(halter.stdout.close)
        self.assertEqual(halter.stdout.readline().strip(), b'hat')
        self.commit()
        beginn = time.monotonic()
        code, aus = self.lauf()
        self.assertIn('Ein anderes Update desselben Programms laeuft noch', aus)
        self.assertEqual(code, 0, aus)
        self.assertGreater(time.monotonic() - beginn, 10)
        halter.wait(30)


if __name__ == '__main__':
    if len(sys.argv) > 1 and sys.argv[1].lower() in ('launcher', 'overlay'):
        sys.argv[1] = {'launcher': 'Launcher', 'overlay': 'Overlay'}[sys.argv[1].lower()]
    unittest.main(verbosity=2)
