"""Sperre für die Vorprüfung: Skripte lesen den echten Stand, schreiben aber nur in einen Schattenordner (Umgebung SCHATTEN). Alles andere, was auf der Platte oder im Netz etwas ändern würde, wird abgewiesen.
Allein aufgerufen (spiel_sperre.py <skript.py> …) läuft ein gewöhnliches Python-Skript nur zum Schein."""
import sys,os,io,builtins,json,shutil,stat
O=os.environ.get('SCHATTEN','').replace('\\','/').rstrip('/'); echt=io.open; E_=os.path.exists; F_=os.path.isfile; D_=os.path.isdir; L_=os.listdir; ST_=os.stat; MT_=os.path.getmtime; GS_=os.path.getsize; WALK=os.walk
gesperrt=[]; fehlt=[]; geschrieben=set(); GEH=[False]; TMP=os.environ.get('TEMP','').replace('\\','/').lower()
def n(p): return os.path.abspath(os.fspath(p)).replace(os.sep,'/')
def sch(p): p=n(p); return p if p.lower().startswith(O.lower()+'/') or p.lower()==O.lower() else O+'/'+p[0].upper()+p[2:]
WEG='.__weg__'
def weg(p): return E_(sch(p)+WEG)
def da(p):      # wirklicher Ort zum Lesen
    if isinstance(p,int): return p
    s=sch(p); return s if E_(s) else p
def oeffne(p,mode='r',*a,**k):
    if isinstance(p,int): return echt(p,mode,*a,**k)
    if any(c in mode for c in 'wax+'):
        if str(p).lower() in('nul',os.devnull): return echt(p,mode,*a,**k)
        s=sch(p); GEH[0]=True
        try:
            os_makedirs(os.path.dirname(s),exist_ok=True)
            if ('a' in mode or '+' in mode) and not E_(s) and F_(p): KOPIE(n(p),s)
            if E_(s+WEG): os_remove(s+WEG)
            geschrieben.add(n(p)); f=echt(s,mode,*a,**k)
        finally: GEH[0]=False
        return f
    if weg(p) or not E_(da(p)): fehlt.append(n(p)); raise FileNotFoundError(2,'No such file or directory',str(p))
    return echt(da(p),mode,*a,**k)
def KOPIE(a,b):
    with echt(a,'rb') as f,echt(b,'wb') as g: shutil.copyfileobj(f,g,1<<20)
os_remove=os.remove; os_mkdir=os.mkdir
def os_makedirs(p,exist_ok=True):
    p=n(p); q=[]
    while not D_(p): q.append(p); p=os.path.dirname(p)
    for x in reversed(q):
        try: os_mkdir(x)
        except FileExistsError: pass
def kopie(a,b,*r,**k):
    a_=da(a)
    if weg(a) or not F_(a_): fehlt.append(n(a)); raise FileNotFoundError(2,'No such file or directory',str(a))
    b=os.path.join(b,os.path.basename(a)) if ist_ordner(b) else b
    with oeffne(b,'wb') as g,echt(a_,'rb') as f: shutil.copyfileobj(f,g,1<<20)
    try: os_utime(sch(b),(MT_(a_),MT_(a_)))
    except OSError: pass
    return b
os_utime=os.utime
def ist_ordner(p): return D_(p) or D_(sch(p))
def entferne(p,*a,**k):
    if not E_(da(p)) or weg(p): fehlt.append(n(p)); raise FileNotFoundError(2,'No such file or directory',str(p))
    GEH[0]=True
    try:
        s=sch(p); os_makedirs(os.path.dirname(s),exist_ok=True)
        if E_(s): os_remove(s)
        if E_(p): echt(s+WEG,'w').close()
    finally: GEH[0]=False
def baum(a,b,*r,**k):
    for w,ds,fs in WALK(da(a)):
        for f in fs: kopie(os.path.join(w,f),os.path.join(b,os.path.relpath(w,da(a)),f))
    return b
def verschiebe(a,b,*r,**k):
    if D_(da(a)): baum(a,b); return b
    b=kopie(a,b); entferne(a); return b
def liste(p='.'):
    if not ist_ordner(p): fehlt.append(n(p)); raise FileNotFoundError(3,'Der Ordner fehlt',str(p))
    a=set(L_(p)) if D_(p) else set(); s=sch(p); b=set(L_(s)) if D_(s) else set(); w={x[:-len(WEG)] for x in b if x.endswith(WEG)}; return sorted((a-w)|{x for x in b if not x.endswith(WEG)})
def an():
    builtins.open=io.open=oeffne; shutil.copy=shutil.copy2=shutil.copyfile=kopie; shutil.move=verschiebe; shutil.copytree=baum; shutil.rmtree=lambda *a,**k:None
    os.replace=os.rename=verschiebe; os.remove=os.unlink=entferne; os.makedirs=os.mkdir=lambda p,*a,**k:geh(lambda:os_makedirs(sch(p))); os.rmdir=lambda p:None; os.utime=lambda p,*a,**k:geh(lambda:os_utime(sch(p),*a,**k)) if E_(sch(p)) else None
    os.path.exists=lambda p:isinstance(p,int) or not weg(p) and (E_(p) or E_(sch(p))); os.path.isfile=lambda p:not weg(p) and (F_(p) or F_(sch(p))); os.path.isdir=ist_ordner; os.listdir=liste; os.path.getmtime=lambda p:MT_(da(p)); os.path.getsize=lambda p:GS_(da(p)); os.stat=lambda p,*a,**k:ST_(p if isinstance(p,int) else da(p),*a,**k)
    import pathlib; pathlib.Path.write_text=lambda s,t,encoding=None,errors=None,newline=None:oeffne(s,'w',encoding=encoding,errors=errors,newline=newline).write(t); pathlib.Path.write_bytes=lambda s,b:oeffne(s,'wb').write(b); pathlib.Path.exists=lambda s,**k:os.path.exists(s); pathlib.Path.mkdir=lambda s,*a,**k:os.makedirs(s); pathlib.Path.touch=lambda s,*a,**k:oeffne(s,'a').close(); pathlib.Path.unlink=lambda s,missing_ok=False:entferne(s) if os.path.exists(s) or not missing_ok else None
    sys.addaudithook(pruefe)
def geh(f):
    GEH[0]=True
    try: return f()
    finally: GEH[0]=False
def pruefe(ev,a):
    if ev=='open':
        p,m,fl=a
        if isinstance(p,int) or p is None: return
        if (isinstance(m,str) and any(c in m for c in 'wax+') or not isinstance(m,str) and isinstance(fl,int) and fl&(os.O_WRONLY|os.O_RDWR|os.O_CREAT)):
            q=n(p).lower()
            if q.startswith(O.lower()+'/') or q.endswith('/nul') or q=='//./nul': return
            gesperrt.append('schreibt '+n(p)); raise PermissionError(f'VORPRÜFUNG: Schreiben gesperrt: {p}')
    elif ev in('os.remove','os.rename','os.rmdir','os.mkdir','os.truncate','os.symlink','os.link','os.chmod','os.utime','shutil.rmtree','winreg.SetValue','winreg.DeleteKey'):
        if GEH[0] or O and all(n(q).lower().startswith(O.lower()) for q in a if isinstance(q,(str,os.PathLike))): return
        gesperrt.append(ev+' '+str(a[0])); raise PermissionError(f'VORPRÜFUNG: gesperrt: {ev} {a[0]}')
    elif ev in('subprocess.Popen','os.system','os.startfile','os.spawn','os.exec','socket.connect','_winapi.CreateProcess'):
        gesperrt.append(f'{ev} {str(a[0])[:150]}'); raise PermissionError(f'VORPRÜFUNG: gesperrt: {ev} {str(a[0])[:150]}')
SPAETER=set(os.environ.get('TROCKEN_AUSLASSEN','rechnen.py').split(','))      # reine Rechnungen von Minuten Dauer, im Trockenlauf nicht nachgespielt
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a=sys.argv[1:]
    while a and a[0] in('-X','utf8','-B','-u'): a=a[1:]
    if not a: sys.exit(0)
    if os.path.basename(a[0]) in SPAETER: O and echt(O+'/uebersprungen.txt','a',encoding='utf-8').write(os.path.basename(a[0])+'\n'); print('VORPRÜFUNG: '+os.path.basename(a[0])+' übersprungen'); sys.exit(0)
    assert O,'SCHATTEN fehlt'; import runpy,platform; platform.machine(); q=sys.stdin.read() if a[0]=='-' else None; an(); sys.argv=a
    if a[0]=='-': exec(compile(q,'<eingabe>','exec'),{'__name__':'__main__'}); sys.exit(0)
    if a[0]=='-c': exec(compile(a[1],'<c>','exec'),{'__name__':'__main__'}); sys.exit(0)
    s=da(a[0]); sys.path.insert(0,os.path.dirname(n(a[0]))); m={'__name__':'__main__','__file__':n(a[0])}; exec(compile(echt(s,encoding='utf-8-sig').read(),n(a[0]),'exec'),m)
