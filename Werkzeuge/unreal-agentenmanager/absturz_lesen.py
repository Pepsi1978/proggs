# Speicherabbild (.dmp) lesen: Ausnahme, Module, Rücksprungadressen im Stapel des abgestürzten Fadens; Namen aus den PDB über dbghelp.dll. Aufruf: absturz_lesen.py <datei.dmp> [Zahl]
# Unreal legt Abbilder unter Projekt/Saved/Crashes ab, Windows unter %LOCALAPPDATA%/CrashDumps; ein Absturz beim Beenden erscheint nur dort. Symboldateien (.pdb): die des Projekts entstehen beim Bau, die der Engine sind eine Zusatzauswahl im Epic-Launcher
import sys,struct,ctypes as C,os
try:
    if os.environ.get('SYMBOLE'): raise ImportError      # Ordner mit den .dll und .pdb, durch Strichpunkt getrennt
    from einstellungen import E as EIN; ORDNER=[EIN['unreal']['projektordner']+'/Binaries/Win64',EIN['unreal']['engine']+'/Engine/Binaries/Win64']
except ImportError: ORDNER=[p for p in os.environ.get('SYMBOLE','').split(';') if p]
ORDNER=[os.path.normpath(p) for p in ORDNER]+[r'C:\Windows\System32']
from ctypes import wintypes as W
D=open(sys.argv[1],'rb').read(); N=int(sys.argv[2]) if len(sys.argv)>2 else 40
sig,ver,n,rva=struct.unpack_from('<4sIII',D,0); S={}
for i in range(n): t,sz,r=struct.unpack_from('<III',D,rva+12*i); S.setdefault(t,(sz,r))
print('Ströme',sorted(S))
def text(r): l=struct.unpack_from('<I',D,r)[0]; return D[r+4:r+4+l].decode('utf-16le')
M=[]; r=S[4][1]; k=struct.unpack_from('<I',D,r)[0]
for i in range(k):
    b,sz,_,_,nr=struct.unpack_from('<QIIII',D,r+4+108*i); M.append((b,sz,text(nr)))
if 14 in S:      # entladene Module
    r=S[14][1]; h,e,k=struct.unpack_from('<III',D,r)
    for i in range(k): b,sz,_,_,nr=struct.unpack_from('<QIIII',D,r+h+e*i); M.append((b,sz,'ENTLADEN '+text(nr)))
def mod(a): return next((m for m in M if m[0]<=a<m[0]+m[1]),None)
r=S[6][1]; tid=struct.unpack_from('<I',D,r)[0]; code,fl,_,adr,np_,_=struct.unpack_from('<IIQQII',D,r+8); inf=struct.unpack_from('<15Q',D,r+8+32); cs,cr=struct.unpack_from('<II',D,r+8+152)
rsp,rip=struct.unpack_from('<Q',D,cr+0x98)[0],struct.unpack_from('<Q',D,cr+0xF8)[0]; m=mod(adr); print(f'Faden {tid} Ausnahme {code:#x} bei {adr:#x}',(os.path.basename(m[2]),hex(adr-m[0])) if m else 'kein Modul','Zugriff',[hex(q) for q in inf[:np_]],f'rip {rip:#x} rsp {rsp:#x}')
R=[]      # Speicherbereiche
if 5 in S:
    r=S[5][1]
    for i in range(struct.unpack_from('<I',D,r)[0]): a,sz,q=struct.unpack_from('<QII',D,r+4+16*i); R.append((a,sz,q))
if 9 in S:
    r=S[9][1]; k,q=struct.unpack_from('<QQ',D,r)
    for i in range(k): a,sz=struct.unpack_from('<QQ',D,r+16+16*i); R.append((a,sz,q)); q+=sz
def lies(a,l):
    for b,sz,q in R:
        if b<=a<b+sz: return D[q+a-b:q+a-b+min(l,b+sz-a)]
    return b''
dh=C.WinDLL('dbghelp'); h=C.c_void_p(0x1234); dh.SymInitializeW.argtypes=[C.c_void_p,C.c_wchar_p,W.BOOL]; dh.SymSetOptions(0x2|0x4|0x10); dh.SymInitializeW(h,None,False)
dh.SymLoadModuleExW.restype=C.c_uint64; dh.SymLoadModuleExW.argtypes=[C.c_void_p,C.c_void_p,C.c_wchar_p,C.c_wchar_p,C.c_uint64,W.DWORD,C.c_void_p,W.DWORD]; geladen=set()
class SI(C.Structure): _fields_=[('Size',W.ULONG),('Type',W.ULONG),('R',C.c_uint64*2),('Index',W.ULONG),('SizeS',W.ULONG),('ModBase',C.c_uint64),('Flags',W.ULONG),('Value',C.c_uint64),('Address',C.c_uint64),('Register',W.ULONG),('Scope',W.ULONG),('Tag',W.ULONG),('NameLen',W.ULONG),('MaxNameLen',W.ULONG),('Name',C.c_wchar*600)]
dh.SymFromAddrW.argtypes=[C.c_void_p,C.c_uint64,C.POINTER(C.c_uint64),C.POINTER(SI)]
def name(a,m):
    p=m[2].replace('ENTLADEN ','')
    if '\\' not in p:
        for o in ORDNER:
            if os.path.exists(o+'\\'+p): p=o+'\\'+p; break
    if m[0] not in geladen: dh.SymLoadModuleExW(h,None,p,None,m[0],m[1],None,0); geladen.add(m[0])
    s=SI(); s.Size=88; s.MaxNameLen=590; d=C.c_uint64(); return f'{s.Name}+{d.value:#x}' if dh.SymFromAddrW(h,a,C.byref(d),C.byref(s)) else ''
b=lies(rsp,1<<16); print('Stapel',len(b),'Byte'); z=0
for i in range(0,len(b)-7,8):
    a=struct.unpack_from('<Q',b,i)[0]; m=mod(a)
    if m and z<N:
        nm=name(a,m); print(f'  +{i:5x} {os.path.basename(m[2]) if "ENTLADEN" not in m[2] else m[2]} {a-m[0]:#x} {nm}'[:230]); z+=1
