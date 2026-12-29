"""Vorprüfung vor dem Anstellen in rechnen.py. Von Hand: python -X utf8 rechnen_vorpruefung.py <datei.py|datei.sh> … | -- <befehl …>
Meldet als FEHLER nur, was sicher scheitert: Syntax (bash und Python), fehlendes Skript, fehlendes Modul, Name, der nirgends im Skript entsteht. Alles Unsichere ist nur ein Hinweis. Ändert nichts, führt nichts aus."""
import ast,builtins,json,os,re,subprocess,sys,time
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); from einstellungen import E as EIN,P as Q,Z,hier
BASH=EIN['programme']['bash']; MERK=Z+EIN['rechnen'].get('suchpfade','suchpfade.json')
norm=lambda p:p.replace('\\','/')
def win(p):      # /e/… wie in Git Bash
    p=norm(p); m=re.match(r'^/([a-zA-Z])/(.*)',p); return f'{m[1].upper()}:/{m[2]}' if m else p
def lies(p): return open(p,encoding='utf-8-sig',errors='replace').read()
def suchpfade(py):      # sys.path und eingebaute Module eines Python, einmal gemerkt
    try: D=json.load(open(MERK,encoding='utf-8'))
    except (OSError,ValueError): D={}
    k=norm(py).lower()
    if k in D and time.time()-D[k]['zeit']<86400*3: return D[k]
    try: r=json.loads(subprocess.run([py,'-X','utf8','-c','import sys,json;print(json.dumps(dict(pfad=[p for p in sys.path if p],ein=sorted(set(sys.builtin_module_names)|set(sys.stdlib_module_names)))))'],capture_output=True,text=True,timeout=20,creationflags=0x08000000).stdout)
    except Exception: return None
    r['zeit']=time.time(); D[k]=r
    try: t=MERK+f'.{os.getpid()}'; json.dump(D,open(t,'w',encoding='utf-8')); os.replace(t,MERK)
    except OSError: pass
    return r
def da_modul(n,ordner):
    for o in ordner:
        b=os.path.join(o,n)
        if os.path.isdir(b) or os.path.exists(b+'.py') or os.path.exists(b+'.pyd') or os.path.exists(b+'.pth'): return True
        try:
            if any(f.startswith(n+'.') and f.endswith('.pyd') for f in _liste(o)): return True
        except OSError: pass
    return False
_L={}; _O=[]
def _ordner():
    if not _O: _O.extend([hier.rstrip('/'),hier+'bau',*(q.path for q in os.scandir(Z) if q.is_dir())])
    return _O
def _liste(o):
    if o not in _L: _L[o]=os.listdir(o)
    return _L[o]
def baum(s,p):
    flags=ast.PyCF_ALLOW_TOP_LEVEL_AWAIT if 'unreal' in s else 0
    b=compile(s,p,'exec',ast.PyCF_ONLY_AST|flags,dont_inherit=True)
    compile(b,p,'exec',flags,dont_inherit=True)
    return b
def namen_fehlen(b,s):      # geladene Namen, die nirgends im Skript entstehen
    if re.search(r'\b(exec|eval|globals|locals|vars|setattr)\s*\(|import \*|__builtins__',s): return []
    geb=set(dir(builtins))|{'__file__','__name__','__doc__','__builtins__','__spec__','__loader__','__package__','__class__','WindowsError','reveal_type'}
    for k in ast.walk(b):
        if isinstance(k,ast.Name) and not isinstance(k.ctx,ast.Load): geb.add(k.id)
        elif isinstance(k,(ast.FunctionDef,ast.AsyncFunctionDef,ast.ClassDef)): geb.add(k.name)
        elif isinstance(k,ast.arg): geb.add(k.arg)
        elif isinstance(k,(ast.Import,ast.ImportFrom)): geb|={(q.asname or q.name).split('.')[0] for q in k.names}
        elif isinstance(k,ast.ExceptHandler) and k.name: geb.add(k.name)
        elif isinstance(k,(ast.Global,ast.Nonlocal)): geb|=set(k.names)
        elif isinstance(k,(ast.MatchAs,ast.MatchStar)) and k.name: geb.add(k.name)
        elif isinstance(k,ast.MatchMapping) and k.rest: geb.add(k.rest)
        elif isinstance(k,getattr(ast,'TypeVar',())): geb.add(k.name)
    ab={}      # wird mit „if 'NAME' in globals()“ oder try/except NameError gefragt? dann kein Befund
    for k in ast.walk(b):
        if isinstance(k,ast.Try) and any('NameError' in ast.dump(h.type) if h.type else True for h in k.handlers):
            for q in k.body:
                for m in ast.walk(q):
                    if isinstance(m,ast.Name): geb.add(m.id)
    for k in ast.walk(b):
        if isinstance(k,ast.Name) and isinstance(k.ctx,ast.Load) and k.id not in geb: ab.setdefault(k.id,k.lineno)
    bedingt={m.id for k in ast.walk(b) if isinstance(k,(ast.FunctionDef,ast.AsyncFunctionDef,ast.ClassDef,ast.Lambda,ast.If,ast.IfExp,ast.BoolOp,ast.Try,ast.While)) for m in ast.walk(k) if isinstance(m,ast.Name)}      # nur auf bestimmten Wegen erreicht: unsicher
    return [(n,z,n not in bedingt) for n,z in sorted(ab.items(),key=lambda q:q[1])]
def module(b,s,p,py,extra=()):      # (sicher fehlend, vielleicht fehlend)
    d=suchpfade(py) if py else None
    if not d: return [],[]
    versuch={id(m) for k in ast.walk(b) if isinstance(k,(ast.Try,ast.If,ast.FunctionDef,ast.AsyncFunctionDef,ast.ClassDef)) for m in ast.walk(k)}
    ordner=[os.path.dirname(os.path.abspath(p)),*d['pfad'],*extra]; frei='sys.path' in s or 'site.addsitedir' in s or bool(os.environ.get('PYTHONPATH'))
    for m in re.findall(r"['\"]([A-Za-z]:[\\/][^'\"\n]*?)['\"]",s): ordner.append(m) if os.path.isdir(m) else None
    n={q.name.split('.')[0]:k.lineno for k in ast.walk(b) if isinstance(k,ast.Import) and id(k) not in versuch for q in k.names}|{k.module.split('.')[0]:k.lineno for k in ast.walk(b) if isinstance(k,ast.ImportFrom) and id(k) not in versuch and k.module and not k.level}
    lokal=[os.path.dirname(os.path.abspath(p)),*[o for o in ordner if o not in d['pfad']]]
    for m in n:      # ein eigenes Modul davor kann den Suchpfad erweitern
        q=next((os.path.join(o,m+'.py') for o in lokal if os.path.isfile(os.path.join(o,m+'.py'))),None)
        if q and not frei and 'sys.path' in lies(q): frei=True
    f=[(m,z) for m,z in n.items() if m not in d['ein'] and m not in('unreal','bpy','bmesh','mathutils','gpu','bl_math','_stellen') and not da_modul(m,ordner)]
    eigen=lambda m:any(os.path.exists(f'{o}/{m}.py') for o in _ordner())      # eigenes Modul aus einem anderen Helferordner: kommt oft über PYTHONPATH der Kette, deshalb nur ein Hinweis
    return ([],[q for q in f if not eigen(q[0])]) if frei else ([q for q in f if not eigen(q[0])],[q for q in f if eigen(q[0])])
def pruefe_py(p,py=None,extra=()):
    s=lies(p); kurz=norm(p).replace(Q,'')
    if '\0' in s: return [f'{kurz}: Nullbyte im Python-Skript'],[]
    try:
        import warnings
        with warnings.catch_warnings(): warnings.simplefilter('ignore'); b=baum(s,p)
    except SyntaxError as q: return [f'{kurz}, Zeile {q.lineno}: Python-Syntax, {q.msg}'],[]
    f=[]; h=[]
    if 'unreal' not in s:
        na=namen_fehlen(b,s); [(f if sicher else h).append(f'{kurz}, Zeile {z}: Name „{n}“ entsteht nirgends im Skript') for n,z,sicher in na]
    a,c=module(b,s,p,py,extra); f+=[f'{kurz}, Zeile {z}: Modul „{n}“ gibt es in {norm(py)} nicht' for n,z in a]; h+=[f'{kurz}, Zeile {z}: Modul „{n}“ nicht gefunden (Suchpfad wird im Skript geändert)' for n,z in c]
    return f,h
def bash_syntax(args,cwd=None):
    if not os.path.exists(BASH): return None
    try: r=subprocess.run([BASH,'-n',*args],capture_output=True,timeout=10,cwd=cwd,creationflags=0x08000000)
    except (OSError,subprocess.TimeoutExpired): return None
    return r.stderr.decode('utf-8','replace').strip().splitlines()[0][:220] if r.returncode else None
def skripte_in(t,orte):      # .py- und .sh-Dateien, die eine Kette nennt und die es gibt; feste Namen, keine Variablen
    va=dict(re.findall(r'(?:^|[;\s])([A-Za-z_]\w*)=["\']?([A-Za-z]:/[^\s;"\']+|/[a-z]/[^\s;"\']+)',t)); t2=re.sub(r'\$\{?(\w+)\}?',lambda m:va.get(m[1],m[0]),t); orte=list(orte)+[win(q) for q in re.findall(r'\bcd\s+["\']?([^\s;&|"\']+)',t2) if '$' not in q]; aus=[]
    for m in re.finditer(r'(?:python(?:\.exe)?|\bPY\}?|\bR\}?|bash(?:\.exe)?)["\']?((?:\s+-X\s+utf8|\s+-u|\s+-B)*)\s+["\']?([\w./:\\-]+\.(?:py|sh))',t2):
        q=win(m[2]); k=[q] if re.match(r'^[A-Za-z]:',q) else [os.path.join(o,q) for o in orte]; d=next((x for x in k if os.path.isfile(x)),None)
        aus.append((q,d,m.start()))
    return aus
def pruefe_befehl(bef,cwd):
    f=[]; h=[]; import shutil
    if not (os.path.isfile(bef[0]) or shutil.which(bef[0]) or os.path.isfile(os.path.join(cwd,bef[0]))): return [f'Programm nicht gefunden: {bef[0]}'],h
    prog=os.path.basename(norm(bef[0])).lower(); a=bef[1:]; py=shutil.which(bef[0]) or bef[0]
    if prog.startswith('python'):
        i=0
        while i<len(a) and a[i].startswith('-'):
            if a[i] in('-c','-m','-'): break
            i+=2 if a[i] in('-X','-W') else 1
        if i<len(a) and a[i]=='-c' and i+1<len(a):
            try: baum(a[i+1],'<-c>')
            except SyntaxError as q: f.append(f'Python-Syntax im Befehl, Zeile {q.lineno}: {q.msg}')
        elif i<len(a) and not a[i].startswith('-'):
            p=a[i] if os.path.isabs(a[i]) else os.path.join(cwd,a[i])
            if not os.path.exists(p): f.append(f'Skript nicht gefunden: {a[i]} (Ordner {norm(cwd)})')
            elif p.lower().endswith('.py'): f2,h2=pruefe_py(p,py); f+=f2; h+=h2
    elif prog in('bash.exe','bash') and a:
        if a[0] in('-c','-lc') and len(a)>1: t=a[1]; s=bash_syntax([a[0],t],cwd); wo='Befehl'
        elif not a[0].startswith('-'):
            p=win(a[0]); p=p if os.path.isabs(p) else os.path.join(cwd,p); wo=a[0]
            if not os.path.isfile(p): return [f'Kette nicht gefunden: {a[0]} (Ordner {norm(cwd)})'],h
            t=lies(p); s=bash_syntax([norm(p)],cwd)
        else: return f,h
        if s: f.append(f'bash-Syntax in {wo}: {s}')
        t='\n'.join(re.sub(r'(^|\s)#.*','',z) for z in t.splitlines()); orte=[cwd]+([os.path.dirname(p)] if wo!='Befehl' else []); gesehen=set()
        for q,d,_ in skripte_in(t,orte):
            if q in gesehen: continue
            gesehen.add(q)
            if d is None:
                if t.count(os.path.basename(q))==1: h.append(f'{wo} ruft {q} auf, das es in {", ".join(sorted({norm(o) for o in orte}))} nicht gibt')
            elif d.endswith('.py'):
                try: baum(lies(d),d)
                except SyntaxError as z: f.append(f'{norm(d).replace(Q,"")}, Zeile {z.lineno}: Python-Syntax, {z.msg}')
                except ValueError: pass
                else: f2,h2=pruefe_py(d,None); f+=f2; h+=h2
            elif (z:=bash_syntax([norm(d)])): f.append(f'bash-Syntax in {q}: {z}')
    elif prog.startswith('blender'):
        for n,q in enumerate(a[:-1]):
            if q in('-P','--python'):
                p=a[n+1] if os.path.isabs(a[n+1]) else os.path.join(cwd,a[n+1])
                if not os.path.exists(p): f.append(f'Blender-Skript nicht gefunden: {a[n+1]}')
                else: f2,h2=pruefe_py(p,None); f+=f2
        for q in a:
            if q.lower().endswith('.blend') and a[max(0,a.index(q)-1)] not in('-o','--') and a.index(q)<2 and not os.path.exists(os.path.join(cwd,q)): f.append(f'Szene nicht gefunden: {q}')
    try:
        if shutil.disk_usage(Z).free<8*2**30: h.append('Das Laufwerk mit dem Zwischenspeicher hat weniger als 8 GB frei')
    except OSError: pass
    return f,h
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a=sys.argv[1:]; t=time.time()
    if a and a[0]=='--': a=a[1:]; a[0]=BASH if a[0] in('bash','sh') else a[0]; f,h=pruefe_befehl(a,os.getcwd())
    else:
        f=[]; h=[]
        for p in a: x=pruefe_py(p) if p.endswith('.py') else ([z] if (z:=bash_syntax([norm(p)])) else [],[]); f+=x[0]; h+=x[1]
    [print('FEHLER ',q) for q in f]; [print('Hinweis',q) for q in h]; print(f'{len(f)} Fehler, {len(h)} Hinweise, {time.time()-t:.1f} s'); sys.exit(bool(f))
