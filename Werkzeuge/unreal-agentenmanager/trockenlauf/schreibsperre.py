"""Startet einen Befehl so, dass WINDOWS SELBST ihm und allen Unterprozessen das Schreiben, Löschen und Umbenennen auf der Platte verweigert, außer in Ordnern, die mit freigeben() dafür geöffnet wurden.
Technik: eingeschränktes Zugangszeichen (CreateRestrictedToken, WRITE_RESTRICTED). Lesen geht wie immer. Am Rechner wird nichts umgestellt, die Sperre gilt nur für diesen Prozessbaum und endet mit ihm. Keine Adminrechte nötig.
Aufruf: python schreibsperre.py <befehl> …      In Python: lauf([befehl …],cwd=,env=,timeout=) wie subprocess.run mit capture_output"""
import sys,os,subprocess,msvcrt,tempfile,time,ctypes as C
from ctypes import wintypes as W
A=C.WinDLL('advapi32',use_last_error=True); K=C.WinDLL('kernel32',use_last_error=True); MARKE='S-1-5-12'      # Windows-Gruppe EINGESCHRÄNKT: nur freigegebene Schattenordner lassen sie schreiben
class SA(C.Structure): _fields_=[('sid',C.c_void_p),('attr',W.DWORD)]
class EA(C.Structure): _fields_=[('recht',W.DWORD),('art',C.c_int),('erbe',W.DWORD),('mehr',C.c_void_p),('viel',C.c_int),('form',C.c_int),('typ',C.c_int),('wer',C.c_void_p)]
class SI(C.Structure): _fields_=[('cb',W.DWORD),('r',C.c_wchar_p),('desk',C.c_wchar_p),('titel',C.c_wchar_p),('x',W.DWORD),('y',W.DWORD),('xs',W.DWORD),('ys',W.DWORD),('xc',W.DWORD),('yc',W.DWORD),('fa',W.DWORD),('flags',W.DWORD),('show',W.WORD),('r2',W.WORD),('r3',C.c_void_p),('ein',W.HANDLE),('aus',W.HANDLE),('feh',W.HANDLE)]
class PI(C.Structure): _fields_=[('p',W.HANDLE),('t',W.HANDLE),('pid',W.DWORD),('tid',W.DWORD)]
class JL(C.Structure): _fields_=[('a',C.c_int64),('b',C.c_int64),('flags',W.DWORD),('c',C.c_size_t),('d',C.c_size_t),('e',W.DWORD),('f',C.c_size_t),('g',W.DWORD),('h',W.DWORD),('io',C.c_uint64*6),('m1',C.c_size_t),('m2',C.c_size_t),('m3',C.c_size_t),('m4',C.c_size_t)]
def gut(x):
    if not x: raise C.WinError(C.get_last_error())
    return x
for f,a in(('OpenProcessToken',[W.HANDLE,W.DWORD,C.c_void_p]),('ConvertStringSidToSidW',[C.c_wchar_p,C.c_void_p]),('GetTokenInformation',[W.HANDLE,C.c_int,C.c_void_p,W.DWORD,C.c_void_p]),('SetTokenInformation',[W.HANDLE,C.c_int,C.c_void_p,W.DWORD]),('CreateRestrictedToken',[W.HANDLE,W.DWORD,W.DWORD,C.c_void_p,W.DWORD,C.c_void_p,W.DWORD,C.c_void_p,C.c_void_p]),('SetEntriesInAclW',[W.ULONG,C.c_void_p,C.c_void_p,C.c_void_p]),('CreateProcessAsUserW',[W.HANDLE,C.c_wchar_p,C.c_wchar_p,C.c_void_p,C.c_void_p,W.BOOL,W.DWORD,C.c_wchar_p,C.c_wchar_p,C.c_void_p,C.c_void_p])): getattr(A,f).argtypes=a
K.GetCurrentProcess.restype=W.HANDLE; K.CreateJobObjectW.restype=W.HANDLE
for f,a in(('CreateJobObjectW',[C.c_void_p,C.c_wchar_p]),('SetInformationJobObject',[W.HANDLE,C.c_int,C.c_void_p,W.DWORD]),('AssignProcessToJobObject',[W.HANDLE,W.HANDLE]),('ResumeThread',[W.HANDLE]),('WaitForSingleObject',[W.HANDLE,W.DWORD]),('GetExitCodeProcess',[W.HANDLE,C.c_void_p]),('TerminateJobObject',[W.HANDLE,W.UINT]),('CloseHandle',[W.HANDLE]),('SetHandleInformation',[W.HANDLE,W.DWORD,W.DWORD])): getattr(K,f).argtypes=a
def sid(t): s=C.c_void_p(); gut(A.ConvertStringSidToSidW(t,C.byref(s))); return s
_Z=None
def zeichen():
    global _Z
    if _Z: return _Z
    t=W.HANDLE(); gut(A.OpenProcessToken(K.GetCurrentProcess(),0x1|0x2|0x8|0x80,C.byref(t))); n=W.DWORD(); A.GetTokenInformation(t,28,None,0,C.byref(n)); b=C.create_string_buffer(n.value); gut(A.GetTokenInformation(t,28,b,n,C.byref(n))); an=C.cast(C.addressof(b)+8,C.POINTER(SA))[0].sid      # Anmeldekennung: für Pfeifen und Fensterstation
    n=W.DWORD(); A.GetTokenInformation(t,1,None,0,C.byref(n)); u=C.create_string_buffer(n.value); gut(A.GetTokenInformation(t,1,u,n,C.byref(n))); ich=C.cast(u,C.POINTER(SA))[0].sid      # das eigene Konto: ohne es startet Git Bash nicht (gemeinsamer Speicher). Folge: Ordner, die das Konto NAMENTLICH freigeben (Benutzerprofil auf C), schützt Windows hier nicht
    li=[sid('S-1-1-0'),sid(MARKE),C.c_void_p(an),C.c_void_p(ich)]; q=(SA*len(li))(*[SA(s,0) for s in li]); neu=W.HANDLE(); gut(A.CreateRestrictedToken(t,0x8|0x1,0,None,0,None,len(li),q,C.byref(neu)))      # WRITE_RESTRICTED, ohne Sonderrechte
    e=(EA*3)(*[EA(0x10000000,1,0,None,0,0,0,s.value if isinstance(s,C.c_void_p) else s) for s in(li[2],li[1],li[3])]); n=W.DWORD(); A.GetTokenInformation(t,6,None,0,C.byref(n)); d=C.create_string_buffer(n.value); gut(A.GetTokenInformation(t,6,d,n,C.byref(n))); acl=C.c_void_p()      # eigene Pfeifen und Ereignisse bleiben untereinander nutzbar
    r=A.SetEntriesInAclW(3,e,C.cast(d,C.POINTER(C.c_void_p))[0],C.byref(acl)); r and gut(0); x=C.c_void_p(acl.value); gut(A.SetTokenInformation(neu,6,C.byref(x),C.sizeof(x))); _Z=(neu,b,u); return _Z
def freigeben(ordner):
    """öffnet EINEN eigenen Schattenordner für gesperrte Prozesse"""
    r=subprocess.run(['icacls',os.path.abspath(ordner),'/grant',f'*{MARKE}:(OI)(CI)M'],capture_output=True)
    if r.returncode: raise RuntimeError('Schattenordner nicht freigegeben: '+(r.stdout+r.stderr).decode('cp850','replace'))
def lauf(bef,cwd=None,env=None,timeout=None,ausgabe=None):
    """wie subprocess.run(…,capture_output=True), stdout und stderr zusammen in .stdout; ausgabe=Datei statt Speicher. Zeitgrenze beendet den ganzen Prozessbaum"""
    z=zeichen()[0]; f=open(ausgabe,'w+b') if ausgabe else tempfile.TemporaryFile(); nul=open(os.devnull,'rb'); ha,he=msvcrt.get_osfhandle(f.fileno()),msvcrt.get_osfhandle(nul.fileno()); [K.SetHandleInformation(h,1,1) for h in(ha,he)]
    si=SI(); si.cb=C.sizeof(si); si.flags=0x100; si.ein,si.aus,si.feh=he,ha,ha; pi=PI(); u=None
    if env is not None: u=C.create_unicode_buffer('\0'.join(f'{k}={v}' for k,v in sorted(env.items(),key=lambda q:q[0].upper()))+'\0\0')
    job=gut(K.CreateJobObjectW(None,None)); jl=JL(); jl.flags=0x2000; gut(K.SetInformationJobObject(job,9,C.byref(jl),C.sizeof(jl)))
    try:
        gut(A.CreateProcessAsUserW(z,None,C.create_unicode_buffer(subprocess.list2cmdline(bef)),None,None,True,0x4|0x400|0x08000000|0x4000,u,cwd and os.path.abspath(cwd),C.byref(si),C.byref(pi))); gut(K.AssignProcessToJobObject(job,pi.p)); K.ResumeThread(pi.t)
        w=K.WaitForSingleObject(pi.p,int(timeout*1000) if timeout else 0xFFFFFFFF)
        if w==0x102: K.TerminateJobObject(job,1); K.WaitForSingleObject(pi.p,5000)
        rc=W.DWORD(); K.GetExitCodeProcess(pi.p,C.byref(rc)); f.seek(0); a=f.read()
        if w==0x102: raise subprocess.TimeoutExpired(bef,timeout,a)
        return subprocess.CompletedProcess(bef,rc.value,a,b'')
    finally: [K.CloseHandle(h) for h in(pi.t,pi.p,job) if h]; f.close(); nul.close()
if __name__=='__main__': r=lauf(sys.argv[1:],env=dict(os.environ)); sys.stdout.buffer.write(r.stdout); sys.exit(r.returncode)
