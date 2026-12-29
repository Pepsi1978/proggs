# Gemeinsame Bremse für alle Helfer: jeder schwere Befehl (Blender, Übersetzen, große Python-Rechnung, dxc) läuft hierüber.
# Aufruf: python -X utf8 rechnen.py <helfername> [--gb 8] [--karte | --ohne-karte] [--einmal] [--ohne-pruefung] -- <befehl> [argumente ...]
# Regelt sich selbst nach dem Rechner: Plätze nach freiem Arbeitsspeicher, zugesagtem Speicher und Prozessorlast; der Reihe nach; niedrigster Vorrang.
# SPEICHER LERNT SELBST: Jeder Lauf merkt sich seine Spitze (rechnen_bedarf.csv, je Name + Skript + Argumente). Grenze = Spitze mal 1,3, mindestens --gb (Vorgabe 8), höchstens hoechst_gb.
#   Platz wird nach dem gelernten Bedarf vergeben, nie mehr zugesagt als frei ist (reserve_gb bleiben immer für Unreal und den Menschen am Rechner). Wird ein Lauf größer, wächst seine Grenze MIT, solange der Rechner es hergibt.
#   Scheitert er trotzdem am Speicher (der Windows-Job meldet die abgelehnte Zuteilung), läuft er genau EINMAL mit der nächsten Stufe neu. Andere Fehler nie. --einmal: nie wiederholen. Läufe mit „dateien“, „weg“, „--los“, „--schreiben“ und Eingabe über „-“ werden nie wiederholt.
# VORPRÜFUNG vor dem Anstellen (rechnen_vorpruefung.py): Syntax von Kette und Python, fehlende Skripte und Module, unbekannte Namen. Befund = sofort Ende 64 statt nach langem Warten. Abschalten: --ohne-pruefung
# KURZSPUR: Läufe, die gelernt höchstens 60 s und 4 GB brauchen, kommen vor und dürfen einen Platz mehr nutzen.
# Protokoll je Lauf: rechnen_protokoll.csv (Zeit;Name;Wartezeit s;Dauer s;Spitze GB;Rückgabe;Art;Rechenzeit s;Grenze GB;Vermerk;Wartegrund;Befehl). Obergrenze der Plätze: rechenplaetze.txt
import sys,os,stat,time,re,json,hashlib,msvcrt,subprocess,ctypes,ctypes.wintypes as w
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); from einstellungen import E as EIN,P as Q,Z,hier; from wachhilfe import atomar as _atomar; Z=Z.rstrip('/'); RE=EIN['rechnen']; KA=EIN['karte']; S=RE['sperre'].rstrip('/'); BASH=EIN['programme']['bash']; os.makedirs(S,exist_ok=True); k=ctypes.WinDLL('kernel32',use_last_error=True); MAX=RE['plaetze_hoechstens']
HOECHST=float(RE['hoechst_gb']); STUFEN=tuple(q for q in (4,8,12,16,20,24,32,48,64) if q<=HOECHST) or (HOECHST,); RESERVE=float(os.environ.get('RECHNEN_RESERVE',RE['reserve_gb'])); RESERVE_ZUSAGE=float(RE['reserve_zusage_gb']); LUFT=4.      # LUFT: so viel soll ein Lauf bis zu seiner Grenze immer haben
class M(ctypes.Structure): _fields_=[('l',w.DWORD),('p',w.DWORD)]+[(n,ctypes.c_ulonglong) for n in 'abcdefg']
def speicher():
    m=M(); m.l=ctypes.sizeof(M); k.GlobalMemoryStatusEx(ctypes.byref(m)); return m.b/2**30,m.d/2**30      # frei wirklich, noch zusagbar
def last():
    def z():
        a=[w.FILETIME() for _ in range(3)]; k.GetSystemTimes(*[ctypes.byref(q) for q in a]); return [q.dwHighDateTime*2**32+q.dwLowDateTime for q in a]
    a=z(); time.sleep(.6); b=z(); d=[y-x for x,y in zip(a,b)]; g=d[1]+d[2]; return 1-d[0]/g if g else 0
def obergrenze():
    try: return max(1,min(MAX,int(open(Z+'/rechenplaetze.txt').read().split()[0])))
    except Exception: return RE['plaetze']
arg=sys.argv[1:sys.argv.index('--')]; name=arg[0]; GB=float(arg[arg.index('--gb')+1]) if '--gb' in arg else min(8.,HOECHST)
if not 0 < GB < float('inf') or not 0 < HOECHST < float('inf'):
    raise SystemExit('Ungültige Speichergrenze')
GB=min(GB,HOECHST)
bef=sys.argv[sys.argv.index('--')+1:]; bef[0]=BASH if bef[0] in ('bash','sh') else bef[0]; t0=time.time(); h=None

# ---------------------------------------------------------------- Vorprüfung: scheitert ein Lauf sicher, dann jetzt und nicht nach der Warteschlange
if '--ohne-pruefung' not in arg:
    try:
        import importlib.util as iu; _s=iu.spec_from_file_location('rechnen_vorpruefung',os.path.join(os.path.dirname(os.path.abspath(__file__)),'rechnen_vorpruefung.py')); _m=iu.module_from_spec(_s); _s.loader.exec_module(_m); fehl,hinw=_m.pruefe_befehl(bef,os.getcwd())
    except Exception as q: fehl,hinw=[],[f'Vorprüfung ausgefallen ({q!r}), der Lauf geht normal weiter']
    for q in hinw[:6]: print('RECHNEN Hinweis:',q)
    if fehl:
        print(f'RECHNEN {name}: NICHT ANGESTELLT, würde sicher scheitern:'); [print('  ',q) for q in fehl[:12]]; print('  Beheben und neu starten. Irrt die Prüfung: --ohne-pruefung vor dem --.',flush=True); sys.exit(64)

# ---------------------------------------------------------------- gelernter Bedarf
def schluessel():
    v=[str(q).replace('\\','/') for q in bef]; i=next((n for n,q in enumerate(v) if n and re.search(r'\.(py|sh|ps1|bat)$',q,re.I)),None); t=next((v[n+1] for n,q in enumerate(v[:-1]) if q in('-c','-lc','-Command','--python-expr')),None)
    if t is not None and (i is None or v.index(t)<=i): sk='text:'+'+'.join(sorted(set(re.findall(r'[\w.-]+\.(?:py|sh|exe)\b',t)))[:6]); rest=re.sub(r'\s+',' ',t)
    elif i is not None: p=os.path.abspath(v[i]).replace('\\','/').lower(); sk=p.replace(Q.lower(),''); rest=' '.join(v[i+1:])
    else: sk=os.path.basename(v[0]).lower(); rest=' '.join(v[1:])
    if re.search(r'/kette_\d+\.sh$',sk):      # Wegwerfketten (Nummer im Namen): der Inhalt zählt, nicht der Name
        try: li=v[i][:-3]+'.txt'; rest=open(li if os.path.exists(li) else v[i],encoding='utf-8',errors='replace').read(); sk=re.sub(r'\d+\.sh$','#.sh',sk)+' '+'+'.join(re.findall(r'[\w-]+\.py',rest)[:6])
        except OSError: pass
    return name+'|'+hashlib.sha1((sk+'|'+rest).encode()).hexdigest()[:10],(name+'|'+sk).replace(';',',')[:200]
GENAU,GROB=schluessel(); LERN=Z+'/rechnen_bedarf.csv'
def stufe_ueber(g): return next((float(s) for s in STUFEN if s>g+.01),HOECHST)
def gelernt():      # (Bedarf GB, Dauer s, Herkunft); zuerst derselbe Befehl, sonst dasselbe Skript mit anderen Angaben. Zeile: Zeit;genau;grob;Spitze;Grenze;Rückgabe;Speicherfehler;Dauer
    try:
        with open(LERN,'rb') as f: f.seek(0,2); f.seek(max(0,f.tell()-3000000)); L=[q.split(';') for q in f.read().decode('utf-8','replace').splitlines()]
    except OSError: return None,None,'unbekannt'
    if '-' in bef[1:]: return None,None,'unbekannt'      # Programmtext über die Eingabe: jedes Mal ein anderer
    def gueltig(q):
        try:
            return (len(q)==8 and 0<=float(q[3])<=HOECHST and 0<float(q[4])<float('inf')
                    and q[6] in ('0','1') and 0<=float(q[7])<float('inf'))
        except ValueError: return False
    L=[q for q in L if gueltig(q)]      # Anforderungen über der Höchstgrenze sind Fehler im Skript (falsche Form eines Feldes), daraus wird nichts gelernt
    for sp,wert,n,her in((1,GENAU,8,'derselbe Befehl'),(2,GROB,12,'dasselbe Skript')):
        q=[r for r in L if r[sp]==wert][-n:]
        if q:
            b=max((stufe_ueber(max(float(r[4]),float(r[3])))/1.3 if r[6]=='1' else float(r[3])) for r in q); gut=[float(r[7]) for r in q if r[5]=='0']; return b,(max(gut) if gut and her=='derselbe Befehl' else None),her
    return None,None,'unbekannt'
BEDARF,DAUER,HERKUNFT=gelernt()
GRENZE=min(HOECHST,max(GB,(BEDARF or 0)*1.3)); ERWARTET=GB if BEDARF is None else min(HOECHST,max(1.,BEDARF*(1.15 if HERKUNFT=='derselbe Befehl' else 1.3)))
KURZ=DAUER is not None and DAUER<=60 and ERWARTET<=4

def vorrang():      # Namen in rechnen_vorrang.txt (einer je Zeile) bekommen 40 Minuten Vorsprung (nicht unbegrenzt, sonst kommen die übrigen nie dran), „!name“ kommt immer zuerst
    try: q=open(Z+'/rechnen_vorrang.txt',encoding='utf-8').read().split(); return 2 if '!'+name in q else 1 if name in q else 0      # „!name“: laufender Einbau, kommt vor allen
    except Exception: return 0
MARKE=f'warte_{time.time()-(0,2400,1e8)[vorrang()]-(3600 if KURZ else 0):.3f}_{os.getpid()}.txt'; mf=open(f'{S}/{MARKE}','a+'); msvcrt.locking(mf.fileno(),msvcrt.LK_NBLCK,1)
KLEIN=4.; GEDULD=600      # NACHRÜCKEN: Wartet der Vorderste nur auf Speicher, dürfen Läufe bis 4 GB an ihm vorbei. Gemessen: 2,5 von 3,0 h Wartezeit entstanden, weil EIN großer Lauf vorn stand. Wartet er länger als 10 min, rückt niemand mehr nach, dann sammelt sich der Speicher für ihn
def stau():      # Vorderster Wartender, der auf Speicher wartet und noch keine 10 min an der Reihe ist? Er schreibt das selbst in seine Datei
    try: d=json.load(open(S+'/stau.json')); return d['pid']!=os.getpid() and time.time()-d['zeit']<15 and time.time()-d['seit']<GEDULD
    except (OSError,ValueError,KeyError): return False
SEIT=None
def melde_stau(gr):
    global SEIT
    if gr!='Speicher' or ERWARTET<=KLEIN: SEIT=None; return
    SEIT=SEIT or time.time()
    try: _atomar(S+'/stau.json', json.dumps(dict(pid=os.getpid(),name=name,braucht=ERWARTET,zeit=time.time(),seit=SEIT)))
    except OSError: pass
def vorbei():      # ich bin klein, vorn ist Stau: nur einer rückt je Augenblick nach
    if ERWARTET>KLEIN or not stau(): return None
    f=open(S+'/nachruecken.txt','a+')
    try: msvcrt.locking(f.fileno(),msvcrt.LK_NBLCK,1); return f
    except OSError: f.close(); return None
def bin_dran():
    for n in sorted(q for q in os.listdir(S) if q.startswith('warte_')):
        if n==MARKE: return True
        try: f=open(f'{S}/{n}','a+')
        except OSError: continue
        try: msvcrt.locking(f.fileno(),msvcrt.LK_NBLCK,1); msvcrt.locking(f.fileno(),msvcrt.LK_UNLCK,1); f.close(); os.remove(f'{S}/{n}')
        except OSError: f.close(); return False
    return True
def bedarfsdatei(i): return f'{S}/bedarf_{i}.json'
def offen(ohne=None):      # was laufenden Läufen zugesagt ist, sie aber noch nicht belegt haben. Alte Fassung der Bremse schreibt keine Datei und zählt wie bisher nur über den freien Speicher
    s=0.
    for i in range(MAX):
        if i==ohne: continue
        try: d=json.load(open(bedarfsdatei(i)))
        except (OSError,ValueError): continue
        if time.time()-d['zeit']<30: s+=max(0.,d['erwartet']-d['ist'])      # älter als 30 s: der Lauf ist weg
    return s
def melde(i,erwartet,ist,**mehr):      # mehr: cpu und io des ganzen Laufs samt Kindern, daran erkennt der Agentenmanager Stillstand
    try: _atomar(bedarfsdatei(i), json.dumps(dict(name=name,pid=os.getpid(),erwartet=erwartet,ist=ist,zeit=time.time(),**mehr)))
    except OSError as e:
        print('RECHNEN: Zusage nicht gespeichert:',e,file=sys.stderr,flush=True)
        return False
    return True

def zuteilen(grenze):
    # Vorderster und Nachrücker können nach der Prozessorprobe dasselbe freie RAM sehen.
    with open(S+'/zuteilung.txt','a+b') as sperre:
        sperre.seek(0)
        try: msvcrt.locking(sperre.fileno(),msvcrt.LK_NBLCK,1)
        except OSError: return None
        a,b=speicher()
        da=min(a-RESERVE,b-RESERVE_ZUSAGE)-offen()
        if da<ERWARTET: return None
        q=greife()
        if not q: return None
        f,i=q
        if not melde(i,ERWARTET,0.):
            f.close()
            return None
        return f,i,max(ERWARTET,min(grenze,da))
def erhoehen(ziel,ist,grenze,setzen):
    with open(S+'/zuteilung.txt','a+b') as sperre:
        sperre.seek(0)
        try: msvcrt.locking(sperre.fileno(),msvcrt.LK_NBLCK,1)
        except OSError: return None
        a,b=speicher()
        frei=min(a-RESERVE,b-RESERVE_ZUSAGE)-offen(platz)
        if frei<ziel-ist or not melde(platz,ziel,ist): return None
        if not setzen(ziel):
            melde(platz,grenze,ist)
            return None
        return ziel


def greife():
    frei=[]; belegt=0
    for i in range(MAX):
        f=open(f'{S}/platz_{i}.txt','a+')
        try: msvcrt.locking(f.fileno(),msvcrt.LK_NBLCK,1); frei.append((f,i))
        except OSError: f.close(); belegt+=1
    for f,_ in frei[1:]: f.close()
    if frei and belegt<obergrenze()+(1 if KURZ else 0): return frei[0]
    if frei: frei[0][0].close()
GRUND={}; platz=None
while h is None:
    gr='Reihe'; nach=None; vorn=bin_dran()
    if vorn or (nach:=vorbei()):
        a,b=speicher(); o=offen(); da=min(a-RESERVE,b-RESERVE_ZUSAGE)-o
        if da<ERWARTET: gr='Speicher'
        elif last()>=(.97 if KURZ else .9): gr='Prozessor'
        else:
            q=zuteilen(GRENZE); gr='Platz'
            if q: h,platz,GRENZE=q; time.sleep(2)      # dem Nachbarn Zeit lassen, seinen Speicher wirklich zu belegen, bevor der Nächste prüft
    if vorn: melde_stau(gr)
    if nach: nach.close(); nach=None
    if h is None:
        if time.time()-t0>10800: print('RECHNEN: 3 Stunden kein Platz frei, NICHT gelaufen'); sys.exit(75)
        time.sleep(1.5); GRUND[gr]=GRUND.get(gr,0)+1
mf.close()
try: os.remove(f'{S}/{MARKE}')
except OSError: pass

# ---------------------------------------------------------------- Windows-Job: Grenze, Meldung abgelehnter Zuteilungen, Verbrauch
class B(ctypes.Structure): _fields_=[('pt',ctypes.c_longlong),('jt',ctypes.c_longlong),('fl',w.DWORD),('mi',ctypes.c_size_t),('ma',ctypes.c_size_t),('ap',w.DWORD),('af',ctypes.c_size_t),('pr',w.DWORD),('sc',w.DWORD)]
class X(ctypes.Structure): _fields_=[('b',B),('io',ctypes.c_ulonglong*6),('pm',ctypes.c_size_t),('jm',ctypes.c_size_t),('pp',ctypes.c_size_t),('pj',ctypes.c_size_t)]
class C(ctypes.Structure): _fields_=[('key',ctypes.c_void_p),('port',w.HANDLE)]
KERNE=RE['kerne_je_lauf']; k.CreateJobObjectW.restype=w.HANDLE; k.SetInformationJobObject.argtypes=[w.HANDLE,ctypes.c_int,ctypes.c_void_p,w.DWORD]; k.AssignProcessToJobObject.argtypes=[w.HANDLE,w.HANDLE]; k.QueryInformationJobObject.argtypes=[w.HANDLE,ctypes.c_int,ctypes.c_void_p,w.DWORD,ctypes.c_void_p]
k.CreateIoCompletionPort.restype=w.HANDLE; k.CreateIoCompletionPort.argtypes=[w.HANDLE,w.HANDLE,ctypes.c_void_p,w.DWORD]; k.GetQueuedCompletionStatus.argtypes=[w.HANDLE,ctypes.POINTER(w.DWORD),ctypes.POINTER(ctypes.c_void_p),ctypes.POINTER(ctypes.c_void_p),w.DWORD]
k.OpenProcess.restype=w.HANDLE; k.OpenProcess.argtypes=[w.DWORD,w.BOOL,w.DWORD]; k.GetExitCodeProcess.argtypes=[w.HANDLE,ctypes.POINTER(w.DWORD)]; k.CloseHandle.argtypes=[w.HANDLE]; nt=ctypes.WinDLL('ntdll'); nt.NtResumeProcess.argtypes=[w.HANDLE]
n_=os.cpu_count() or 8; eng=vorrang()<2 and KERNE+4<n_<=64      # höchstens 12 Kerne je Lauf; nur der Einbau („!name“) darf alle
e=dict(os.environ,**{q+'_NUM_THREADS':str(RE['faeden_je_lauf']) for q in ('OMP','OPENBLAS','MKL','NUMEXPR')},OMP_WAIT_POLICY=os.environ.get('OMP_WAIT_POLICY','PASSIVE'))      # wartende Rechenfäden schlafen: numba startet so viele Fäden, wie der Rechner Kerne hat, auch wenn der Lauf nur wenige bekommt; aktives Warten machte kleine Aufrufe hundertmal langsamer. Ergebnis bitgleich
# KARTE : Blender-Bilder zeichnet die Grafikkarte, solange niemand spielt und genug Grafikspeicher frei ist. Ein Lauf zugleich; sonst wie bisher Prozessor. Abschalten: Datei KARTE_AUS oder --ohne-karte
kf=None
def karte_frei():
    if '--ohne-karte' in arg or os.path.exists(Z+'/KARTE_AUS') or os.path.exists(Z+'/'+EIN.get('pausendatei','PAUSE')): return False
    try:      # in rund 10 ms, siehe unreal_lage.py; bei ungewisser Lage nur Prozessor
        import unreal_lage as ul; ul.NAME=EIN['unreal']['editor_prozess']; ul.GRENZE_GB=float(KA.get('editor_gb',25)); f=ul.frei_mb()
        if f is not None: return f>=KA['frei_mb'] and not ul.besetzt()
    except Exception as e:
        print('KARTE: Unreal-Status nicht lesbar, nur Prozessor',e,flush=True)
    return False
LEIH=os.path.isdir(hier+'blender_skripte') and ('--ohne-karte' not in arg or os.path.exists(Z+'/KARTE_LEIHEN_ALLE'))      # auch ein einzelner Blender-Lauf nimmt sich die Karte nur je Bild, statt sie beim Laden und Bauen der Szene festzuhalten
if (bef[0].lower().replace('\\','/').endswith('blender.exe') and not LEIH or '--karte' in arg) and karte_frei():
    kf=open(S+'/karte.txt','a+')
    try: msvcrt.locking(kf.fileno(),msvcrt.LK_NBLCK,1)
    except OSError: kf.close(); kf=None
if LEIH: e.update(KARTE_LEIHEN='1',BLENDER_SYSTEM_SCRIPTS=hier+'blender_skripte',KARTE_ZWISCHEN=Z+'/',KARTE_PAUSE=EIN.get('pausendatei','PAUSE'),KARTE_SPERRE=S+'/karte_bild.txt',KARTE_FREI_MB=str(KA['frei_mb']),KARTE_ZUGLEICH=str(KA['bilder_zugleich']),KARTE_WARTEN=str(KA['warten_s']),KARTE_EDITOR=EIN['unreal']['editor_prozess'],KARTE_EDITOR_GB=str(KA.get('editor_gb',25)))      # KARTE LEIHEN: Jeder Blender, auch tief in einer bash-Kette und auch mit --karte (dort zeichnete früher der Prozessor), nimmt sich je Bild die Grafikkarte. CUDA nicht sperren, Blender liest die Sperre schon beim Start
elif kf is None: e['CUDA_VISIBLE_DEVICES']='-1'
elif bef[0].lower().endswith('blender.exe'):
    i=next((n for n,q in enumerate(bef) if q in('-P','--python','--python-expr')),len(bef)); bef[i:i]=['-P',hier+'blender_karte.py']
start=list(bef)      # bash liest eine Kette beim Laufen Zeile für Zeile nach: Wer sie währenddessen ändert, zerstört den Lauf. „.“ liest sie vorher ganz ein; $0, Angaben und Verhalten bleiben gleich
if start[0].lower().endswith('bash.exe') and len(start)>1 and start[1].lower().endswith('.sh') and os.path.isfile(start[1]): start=[start[0],'-c','. "$0"',start[1] if re.search(r'[/\\]',start[1]) else './'+start[1],*start[2:]]
def datei_von(fd):      # Ausgabe in eine Datei? Dann lässt sich nach dem Lauf nachlesen, woran er starb
    try:
        hd=msvcrt.get_osfhandle(fd)
        if k.GetFileType(w.HANDLE(hd))!=1: return None
        bu=ctypes.create_unicode_buffer(1024); k.GetFinalPathNameByHandleW(w.HANDLE(hd),bu,1024,0); p=bu.value; return (p,os.path.getsize(p)) if p else None
    except (OSError,ValueError): return None
SPEI=re.compile(r'MemoryError|Unable to allocate|bad_alloc|bad allocation|[Oo]ut of memory|Malloc returns null|C1060|C1076|insufficient memory|cannot allocate memory|virtual memory exhausted')
def text_sagt(stellen):      # True: Speicher, False: anderer Fehler, None: nichts Lesbares
    t=''
    for p,ab in {q[0]:q for q in stellen if q}.values():
        try:
            with open(p,'rb') as f: f.seek(max(ab,os.path.getsize(p)-60000)); t+=f.read().decode('utf-8','replace')
        except OSError: pass
    t='\n'.join(q for q in t.splitlines() if not q.startswith('RECHNEN'))
    f=re.findall(r'^(?:[\w.]+\.)?(\w*(?:Error|Exception|Interrupt|Exit))\b.*$',t,re.M)      # letzte Fehlerzeile eines Tracebacks
    if 'Traceback' in t and f: return bool(SPEI.search([q for q in t.splitlines() if re.match(r'^(?:[\w.]+\.)?\w*(?:Error|Exception|Interrupt|Exit)\b',q)][-1]))
    return True if SPEI.search(t) else None
def stdin_pipe():
    """True, wenn stdin eine nicht positionierbare Pipe/FIFO/Socket ist (nach einmaligem Lesen erschöpft)."""
    try:
        st=os.fstat(0).st_mode
        if stat.S_ISFIFO(st) or stat.S_ISSOCK(st): return True
    except OSError: pass
    try: return k.GetFileType(w.HANDLE(msvcrt.get_osfhandle(0)))==3
    except (OSError,ValueError): return False
def eingabe():
    try: return os.lseek(0,0,1)
    except OSError: return None

def lauf(grenze,erwartet):
    job=k.CreateJobObjectW(None,None); x=X(); x.b.fl=0x200|(0x10 if eng else 0); x.b.af=((1<<KERNE)-1)<<(os.getpid()//4*4%(n_-KERNE+1)) if eng else 0
    def setze(g): x.jm=int(g*2**30); return k.SetInformationJobObject(job,9,ctypes.byref(x),ctypes.sizeof(x))      # Speicher des ganzen Laufs begrenzt, keine Zwangsbeendigung beim Schließen des Handles
    if not job or not setze(grenze):
        if job: k.CloseHandle(job)
        raise SystemExit('RECHNEN: Windows-Speichergrenze nicht eingerichtet')
    port=k.CreateIoCompletionPort(w.HANDLE(-1),None,None,1)
    c=C(1,port)
    if not port or not k.SetInformationJobObject(job,7,ctypes.byref(c),ctypes.sizeof(c)):
        if port: k.CloseHandle(port)
        k.CloseHandle(job)
        raise SystemExit('RECHNEN: Windows-Job nicht überwachbar')
    st=[datei_von(1),datei_von(2)]; t1=time.time()
    try: p=subprocess.Popen(start,env=e,creationflags=0x40|4)      # angehalten starten, damit auch der erste Kindprozess sicher unter der Grenze liegt
    except OSError as q:
        k.CloseHandle(job); k.CloseHandle(port)
        print('RECHNEN: Befehl lässt sich nicht starten:',q); sys.exit(127)
    try:
        if not k.AssignProcessToJobObject(job,int(p._handle)):
            raise SystemExit('RECHNEN: Windows-Job abgelehnt, Befehl nicht ausgeführt')
        if nt.NtResumeProcess(int(p._handle)) != 0:
            raise SystemExit('RECHNEN: Windows konnte den Befehl nicht fortsetzen')
    except BaseException:
        p.terminate()  # ausschließlich der eigene, angehalten erzeugte Prozess
        p.wait(timeout=10)
        k.CloseHandle(job)
        k.CloseHandle(port)
        raise
    kinder={}; kaputt=[]; abgelehnt=0; y=X(); mu=(ctypes.c_ulonglong*2)(); zz=(ctypes.c_ulonglong*12)(); n=0; gehoben=0; hoch=0.
    def lies():
        nonlocal abgelehnt
        a_=w.DWORD(); b_=ctypes.c_void_p(); c_=ctypes.c_void_p()
        while k.GetQueuedCompletionStatus(port,ctypes.byref(a_),ctypes.byref(b_),ctypes.byref(c_),0):
            if a_.value in(9,10): abgelehnt=abgelehnt or time.time()
            elif a_.value==6 and c_.value and len(kinder)<4000:
                q=k.OpenProcess(0x1000,False,c_.value)
                if q: kinder[c_.value]=q
            elif a_.value in(7,8) and c_.value in kinder:
                q=kinder.pop(c_.value); r=w.DWORD(); k.GetExitCodeProcess(q,ctypes.byref(r)); k.CloseHandle(q)
                if r.value and abgelehnt: kaputt.append(r.value)      # Kind endet mit Fehler, NACHDEM eine Zuteilung abgelehnt wurde
    try:
        while True:
            try:
                rc=p.wait(.25)
                # Ein fertiges Elternprogramm kann noch schreibende Kinder haben.
                statistik=(ctypes.c_ulonglong*6)()
                if not k.QueryInformationJobObject(job,1,ctypes.byref(statistik),48,None):
                    print('RECHNEN: Aktive Kinder nicht feststellbar, keine Wiederholung',file=sys.stderr,flush=True)
                    raise SystemExit(74)
                aktiv=ctypes.c_uint32.from_buffer(statistik,40).value
                if aktiv==0:
                    break
                time.sleep(.25)
            except subprocess.TimeoutExpired: pass
            lies(); n+=1; k.QueryInformationJobObject(job,28,ctypes.byref(mu),16,None); ist=mu[0]/2**30
            if ist>grenze-LUFT and grenze<HOECHST:      # Grenze wächst mit, solange nach Abzug aller Zusagen genug frei bleibt
                neu=min(HOECHST,ist+LUFT+2)
                if neu>grenze+.25 and erhoehen(neu,ist,grenze,setze):
                    grenze=erwartet=neu
                    gehoben+=1
            hoch=max(hoch,ist)
            if n%8==0: k.QueryInformationJobObject(job,8,ctypes.byref(zz),96,None); melde(platz,min(erwartet,hoch*1.3+1) if not gehoben and BEDARF is None and time.time()-t1>60 else erwartet,ist,cpu=(zz[0]+zz[1])/1e7,io=zz[9]+zz[10])      # nach 60 s zählt für die anderen der gezeigte Bedarf, nicht mehr die Vorgabe von 8 GB
        lies(); k.QueryInformationJobObject(job,9,ctypes.byref(y),ctypes.sizeof(y),None); sp=y.pj/2**30; ac=(ctypes.c_longlong*6)(); k.QueryInformationJobObject(job,1,ctypes.byref(ac),48,None); cpu=(ac[0]+ac[1])/1e7      # echte Rechenzeit aller Kinder, auch der schon beendeten
    finally:
        for q in kinder.values(): k.CloseHandle(q)
        k.CloseHandle(job); k.CloseHandle(port)
    tx=text_sagt(st); mem=bool(tx is not False and (rc and (abgelehnt or tx) or rc==0 and abgelehnt and kaputt))      # Ketten verschlucken den Fehler oft und melden 0: dann zählt das gescheiterte Kind
    if rc&0xffffffff in(0xC0000017,0xC000012D): mem=True      # Windows selbst: kein Speicher, Auslagerung voll
    return rc,sp,time.time()-t1,cpu,grenze,mem,bool(abgelehnt),gehoben
def merke(sp,grenze,rc,mem,d):
    try: open(LERN,'a',encoding='utf-8').write(f'{time.strftime("%d.%m. %H:%M:%S")};{GENAU};{GROB};{sp:.2f};{grenze:.1f};{rc};{int(mem)};{d:.0f}\n')
    except OSError: pass
def protokoll(wart,d,sp,rc,cpu,grenze,ver):
    try: open(Z+'/rechnen_protokoll.csv','a',encoding='utf-8').write(f'{time.strftime("%d.%m. %H:%M:%S")};{name};{wart:.0f};{d:.0f};{sp:.1f};{rc};{"karte" if kf else "cpu"};{cpu:.0f};{grenze:.0f};{ver};{max(GRUND,key=GRUND.get) if GRUND else ""};{GROB.split("|",1)[1][:110]} {" ".join(bef[2:])[:60]}'.replace('\n',' ').replace('\r',' ')+'\n')
    except OSError: pass
print('RECHNEN: '+('Grafikkarte' if kf else 'Prozessor'),flush=True)
wart=time.time()-t0; print(f'RECHNEN {name}: Platz nach {wart:.0f} s, Grenze {GRENZE:.0f} GB'+(f' (gelernt: {BEDARF:.1f} GB, {HERKUNFT})' if BEDARF else ''),flush=True)
def wiederholbar(bef,arg):
    if '--einmal' in arg or '-' in bef[1:] or len(bef)<2: return False
    text=' '.join(bef)
    for pfad in bef:
        if pfad.lower().endswith(('.sh','.bash')):
            try:
                with open(pfad,encoding='utf-8-sig') as f: kette=f.read(1048577)
            except (OSError,UnicodeError): return False
            if len(kette)>1048576 or re.search(r'(?:^|[\s;&|])(?:source|bash|sh|eval|\.)\s',kette): return False
            text+='\n'+kette
    return not re.search(r'(?<![\w-])(?:dateien|weg|schreiben|--los|--schreiben|--zurueck)\b',text,re.I)


text=' '.join(bef[1:]); WIEDERHOLBAR=wiederholbar(bef,arg)
ein=eingabe(); EIN_PIPE=stdin_pipe()
rc,sp,d,cpu,gr,mem,abg,geh=lauf(GRENZE,ERWARTET); merke(sp,gr,rc,mem,d); ver='gehoben' if geh and sp>GRENZE else ''
if mem:
    neu=stufe_ueber(max(gr*1.2,sp+.3));      # die Spitze des Jobs enthält auch die abgelehnte Anforderung (gemessen), sie nennt also den wirklichen Bedarf
    grund='' if gr<HOECHST-.01 else 'die höchste Stufe war schon erreicht, in Blöcken rechnen'
    if not grund and sp>HOECHST: grund=f'der Lauf verlangt {sp:.0f} GB, mehr als die höchste Stufe. In Blöcken rechnen'
    if not grund and not WIEDERHOLBAR: grund='dieser Lauf wird nie von selbst wiederholt (--einmal, schreibender Schritt oder Programmtext über die Eingabe)'
    if not grund and (EIN_PIPE or eingabe()!=ein): grund='die Eingabe (Pipe oder bereits gelesen) lässt sich nicht wiederholen'
    if not grund:
        bis=time.monotonic()+120
        while not erhoehen(neu,0.,0.,lambda _:True):
            if time.monotonic()>bis:
                grund=f'keine bestätigte Zusage für {neu:.0f} GB'
                break
            time.sleep(2)
    if grund: ver='SPEICHER, nicht wiederholt'; print(f'RECHNEN {name}: SPEICHER REICHTE NICHT (Grenze {gr:.0f} GB, Spitze {sp:.1f} GB). Kein zweiter Versuch: {grund}.'+(f' Der nächste Start bekommt von selbst {min(HOECHST,neu):.0f} GB.' if sp<HOECHST else ''),flush=True)
    else:
        protokoll(wart,d,sp,rc,cpu,gr,'SPEICHER, wird wiederholt'); print(f'RECHNEN {name}: SPEICHER REICHTE NICHT (Grenze {gr:.0f} GB, Spitze {sp:.1f} GB, Rückgabe {rc}, nach {d:.0f} s). ZWEITER UND LETZTER VERSUCH mit {neu:.0f} GB.',flush=True); wart=0
        rc,sp,d,cpu,gr,mem,abg,geh=lauf(neu,neu); merke(sp,gr,rc,mem,d); ver='zweiter Versuch, '+('SPEICHER' if mem else 'gelungen' if rc==0 else 'anderer Fehler')
        if mem: print(f'RECHNEN {name}: SPEICHER REICHTE AUCH IM ZWEITEN VERSUCH NICHT ({gr:.0f} GB). In Blöcken rechnen.')
    if mem and rc==0: rc=12; print('RECHNEN: Die Kette meldete 0, ein Teil ist aber am Speicher gescheitert. Rückgabe deshalb 12.')
elif abg: ver=(ver+' Zuteilung abgelehnt').strip(); print(f'RECHNEN: Hinweis, eine Speicheranforderung über {gr:.0f} GB wurde abgelehnt; '+('der Lauf ging trotzdem ohne Fehler zu Ende.' if rc==0 else 'gescheitert ist er aber an etwas anderem.'))
try: os.remove(bedarfsdatei(platz))
except OSError: pass
protokoll(wart,d,sp,rc,cpu,gr,ver); print(f'RECHNEN {name}: Ende {rc} nach {d:.0f} s, Spitze {sp:.1f} GB'); sys.exit(rc)
