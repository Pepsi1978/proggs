# Starthaken für Claude Code (SessionStart: startup, resume, compact). Wird erst wirksam, wenn der Nutzer ihn selbst in seine Einstellungen einträgt. Liest die Angaben der Sitzung von der Eingabe und meldet sich NUR in Unreal-Projekten:
#   Arbeitsordner (oder ein Ordner darüber) enthält eine .uproject-Datei oder steht in unreal_projekte.json, oder die Sitzung ist dort eingetragen. Sonst schweigt er.
import json, os, subprocess, sys
try: e = json.load(sys.stdin)
except Exception: e = {}
W = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/'
try: J = json.load(open(W + 'unreal_projekte.json', encoding='utf-8-sig'))
except Exception: J = {}
from einstellungen import E
ordner = list(J.get('ordner') or [])
for p_neu in (E['wurzel'], E['unreal']['projektordner']):
    if p_neu and p_neu not in ordner:
        ordner.append(p_neu)
J['ordner'] = ordner
o = os.path.abspath(e.get('cwd') or os.getcwd()).replace('\\', '/').lower(); ja = e.get('session_id') in J.get('sitzungen', []) or any((o + '/').startswith(p.replace('\\', '/').lower().rstrip('/') + '/') for p in J.get('ordner', []))
q = o
while not ja and E.get("fremde_projekte",False):
    try: ja = any(n.lower().endswith('.uproject') for n in os.listdir(q))
    except OSError: pass
    if os.path.dirname(q) == q: break
    q = os.path.dirname(q)
if not ja: sys.exit(0)
if e.get('session_id'):
    os.environ['CLAUDE_CODE_SESSION_ID']=e['session_id']
try: r = subprocess.run([sys.executable, '-X', 'utf8', W + 'startpruefung.py'], capture_output=True, text=True, encoding='utf-8', timeout=110, creationflags=0x08000000); t = r.stdout if r.returncode==0 else f'Startprüfung gescheitert ({r.returncode}) {r.stderr[-800:]} {r.stdout}'
except Exception as x: t = f'Startprüfung gescheitert: {x!r}'
sys.stdout.reconfigure(encoding='utf-8'); print('Unreal-Projekt mit 3D-Welt: Agentenmanagement zuerst. Ergebnis der Startprüfung:\n' + t)

try:
    from einstellungen import E, PROTOKOLLE
    import time
    def u(p):
        try: return time.strftime('%d.%m. %H:%M',time.localtime(os.path.getmtime(p)))
        except OSError: return 'fehlt'
    ueb = E['uebergabe']; nst = PROTOKOLLE + 'NOTSTAND.md'
    teile = [f"ÜBERGABE LESEN: {ueb} (Stand {u(ueb)})"]
    if os.path.exists(nst):
        teile.append(f"danach {nst} (Stand {u(nst)})")
    print(', '.join(teile) + '.')
except Exception: pass
