"""python -X utf8 test_harness_start.py: zwei erfundene Harnesse, einer startet Fehlendes, einer bleibt unvollständig"""
import json, os, sys, tempfile
T = tempfile.mkdtemp().replace('\\', '/') + '/'; os.environ['HS_LISTE'] = T + 'l.json'; os.environ['HS_MERK'] = T + 'm/s.json'
open(T + 'eins.py', 'w', encoding='utf-8').write(f"import os,sys\nsys.stdout.reconfigure(encoding='utf-8')\np='{T}da'\nprint('  läuft          A   x')\nprint('  läuft          B   x' if os.path.exists(p) else '  NEU GESTARTET  B   x')\nopen(p,'w').close()\nprint('  FEHLT          Mithören   x')\n"); open(T + 'zwei.py', 'w', encoding='utf-8').write("import sys\nsys.stdout.reconfigure(encoding='utf-8')\nprint('  läuft          A   x\\n  STEHT          Verteiler   kaputt')\n")
G = dict(teil='^  (läuft|NEU GESTARTET|FEHLT|STEHT)  ', neu='^  NEU GESTARTET', fehlt='^  (FEHLT|STEHT) +', sitzung='Mithören'); json.dump({'1': dict(G, name='Harness 1', starten=[sys.executable, T + 'eins.py']), '2': dict(G, name='Harness 2', starten=[sys.executable, T + 'zwei.py'])}, open(T + 'l.json', 'w', encoding='utf-8'))
import harness_start as h; h.time.sleep = lambda s: None
h.verbinde(1, 'sitz-a'); h.verbinde(2, 'sitz-b'); assert h.melde_start('fremd') is None
s, t, r = h.melde_start('sitz-a'); print(s); assert 'Harness 1 wurde gestartet: 2 von 3' in s and 'Mithören' in t and not r['fehlen']
s, t, r = h.melde_start('sitz-b'); print(s); assert s.startswith('⚠ Harness 2') and 'Verteiler' in s
h.verbinde(2, 'sitz-a'); assert h.harness_von('sitz-a') == '2'; assert h.weiter(dict(session_id='sitz-a', source='startup')) is None and h.weiter(dict(session_id='fremd', source='resume')) is None
w = h.weiter(dict(session_id='sitz-b', source='resume'), 5); assert 'Harness 2' in w or 'noch nicht' in w; h.melde_start('sitz-b'); w = h.weiter(dict(session_id='sitz-b', source='resume'), 5); print(w[:150]); assert 'Harness 2 läuft nur teilweise' in w and 'keine Nachricht des Nutzers' in w
import subprocess; q = subprocess.run([sys.executable, '-X', 'utf8', h.HIER + 'harness_start.py', 'weiter'], input=json.dumps(dict(session_id='sitz-b', source='resume')), capture_output=True, text=True, encoding='utf-8', env=dict(os.environ)); assert q.returncode == 2 and 'Harness 2' in q.stderr; print('BESTANDEN')
