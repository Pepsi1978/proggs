"""Was tut Unreal gerade, und wie viel Grafikspeicher ist frei? In rund einer Tausendstelsekunde, ohne PowerShell und nvidia-smi. Nur lesen. Genutzt von rechnen.py und karte_leihen.py.
 besetzt()   '' = Karte darf verliehen werden, sonst der Grund: Spiel läuft oder der Editor hält eine große Karte (zugesagter Arbeitsspeicher über GRENZE_GB)
 frei_mb()   freier Grafikspeicher in MB, None = unbekannt
Aufruf: python unreal_lage.py zeigt beides"""
import os,sys,re,ctypes as C
from ctypes import wintypes as W
GRENZE_GB=float(os.environ.get('KARTE_EDITOR_GB','25')); NAME=os.environ.get('KARTE_EDITOR','UnrealEditor.exe').lower()
K=C.WinDLL('kernel32',use_last_error=True); N=C.WinDLL('ntdll'); K.OpenProcess.restype=W.HANDLE; K.OpenProcess.argtypes=[W.DWORD,W.BOOL,W.DWORD]; K.CloseHandle.argtypes=[W.HANDLE]; K.CreateToolhelp32Snapshot.restype=W.HANDLE
class PE(C.Structure): _fields_=[('g',W.DWORD),('n',W.DWORD),('pid',W.DWORD),('h',C.c_size_t),('m',W.DWORD),('t',W.DWORD),('e',W.DWORD),('p',W.LONG),('f',W.DWORD),('exe',C.c_wchar*260)]
class PM(C.Structure): _fields_=[('cb',W.DWORD),('fehl',W.DWORD)]+[(q,C.c_size_t) for q in('spitze','ws','a','b','c','d','zugesagt','zspitze','privat')]
K.Process32FirstW.argtypes=K.Process32NextW.argtypes=[W.HANDLE,C.POINTER(PE)]; K.K32GetProcessMemoryInfo.argtypes=[W.HANDLE,C.c_void_p,W.DWORD]; N.NtQueryInformationProcess.argtypes=[W.HANDLE,C.c_int,C.c_void_p,W.ULONG,C.POINTER(W.ULONG)]
def prozesse():
    s=K.CreateToolhelp32Snapshot(2,0); e=PE(); e.g=C.sizeof(e); aus=[]
    if s in(None,C.c_void_p(-1).value): raise OSError('Prozessliste nicht lesbar')
    try:
        ok=K.Process32FirstW(s,C.byref(e))
        if not ok:
            raise OSError('Prozessliste unvollständig')
        while ok:
            if e.exe.lower()==NAME.lower(): aus.append(e.pid)
            ok=K.Process32NextW(s,C.byref(e))
        if C.get_last_error()!=18:
            raise OSError('Prozessliste unterbrochen')
    finally: K.CloseHandle(s)
    return aus
def zeile(h):
    n=W.ULONG(); b=C.create_string_buffer(66000)
    if N.NtQueryInformationProcess(h,60,b,66000,C.byref(n)): return None
    l=int.from_bytes(b.raw[:2],'little')
    p=int.from_bytes(b.raw[8:16],'little')
    start=p-C.addressof(b)
    if not l or l%2 or start<0 or start+l>len(b): return None
    return b.raw[start:start+l].decode('utf-16-le','replace')
def editoren():
    """[(pid, zugesagt GB, belegt GB, Befehlszeile)]"""
    aus=[]
    for p in prozesse():
        h=K.OpenProcess(0x1000,False,p)
        if not h: aus.append((p,None,None,None)); continue
        try: m=PM(); m.cb=C.sizeof(m); ok=K.K32GetProcessMemoryInfo(h,C.byref(m),m.cb); aus.append((p,m.privat/2**30 if ok else None,m.ws/2**30 if ok else None,zeile(h)))
        finally: K.CloseHandle(h)
    return aus
def besetzt():
    for p,z,b,l in editoren():
        if z is None or l is None: return f'Unreal {p} nicht lesbar'      # im Zweifel zeichnet der Prozessor
        if re.search(r' -game\b',l,re.I): return 'Spiel läuft'
        if max(z,b)>GRENZE_GB: return f'große Karte offen, Unreal {max(z,b):.0f} GB'
    return ''
_NV=None
def frei_mb():
    global _NV
    try:
        if _NV is None:
            n=C.WinDLL('nvml.dll'); d=C.c_void_p()
            if n.nvmlInit_v2() or n.nvmlDeviceGetHandleByIndex_v2(0,C.byref(d)): raise OSError
            _NV=(n,d)
        class M(C.Structure): _fields_=[('ges',C.c_ulonglong),('frei',C.c_ulonglong),('bel',C.c_ulonglong)]
        m=M(); return None if _NV[0].nvmlDeviceGetMemoryInfo(_NV[1],C.byref(m)) else m.frei/2**20
    except (OSError,AttributeError): _NV=None; return None
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8'); print('besetzt:',besetzt() or 'nein','| frei:',round(frei_mb() or -1),'MB |',[(p,z and round(z,1),b and round(b,1),(l or '')[-120:]) for p,z,b,l in editoren()])
