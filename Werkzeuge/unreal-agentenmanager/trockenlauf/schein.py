# cp, mv, rm zum Schein für Ketten (nur in den Schattenordner)
import sys,os,glob,re; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); import spiel_sperre as s
def w(p): return re.sub(r'^/([a-zA-Z])/',lambda m:m[1].upper()+':/',p)
b=sys.argv[1]; a=[w(x) for x in sys.argv[2:] if not x.startswith('-')]
try:
    if b=='rm': [s.entferne(p) for p in a if s.E_(s.da(p)) and not s.D_(p)]
    else:
        for p in a[:-1]:
            if s.D_(p): s.baum(p,a[-1]+'/'+os.path.basename(p.rstrip('/')) if s.ist_ordner(a[-1]) else a[-1])
            else: s.kopie(p,a[-1]+(os.path.basename(p) if a[-1].endswith('/') else '')); b=='mv' and s.entferne(p)
except FileNotFoundError as x: print('FEHLER:',x); sys.exit(1)
