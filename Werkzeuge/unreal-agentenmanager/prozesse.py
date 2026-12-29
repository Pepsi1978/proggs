"""Nur lokale Windows-Lesezugriffe. Gibt bei Fremdprozessen keine Argumente weiter."""
import ctypes as c
from ctypes import wintypes as w
from pathlib import Path
import os, re, time


def erkenne(exe, zeile):
    if not zeile:
        return None
    typ = 'pyw?' if exe.lower().startswith(('python','py.')) else 'sh' if exe.lower() in ('bash.exe','sh.exe') else 'ps1'
    # Unquotierte Programm-Pfade mit Leerzeichen (z. B. C:\Program Files\Git\bin\bash.exe ...) sauber abspalten.
    rest = zeile.lstrip()
    if rest.startswith('"'):
        ende_q = rest.find('"', 1)
        rest = rest[ende_q + 1:] if ende_q > 0 else ''
    else:
        m_exe = re.match(r'^.*?' + re.escape(exe) + r'(?=\s|$)', rest, re.I)
        if m_exe:
            rest = rest[m_exe.end():]
        else:
            teile0 = re.findall(r'"[^"]*"|\S+', rest)
            rest = ' '.join(teile0[1:])
    # Nur die ausgeführte Datei, nie Text eines -c/-Command oder eines Auftrags.
    teile = re.findall(r'"[^"]*"|\S+', rest)
    option=False
    for feld in teile:
        t=feld.strip('"')
        if option:
            option=False
            continue
        if t.lower() in ('-c','-command','-encodedcommand','-m','-'):
            return None
        if t.lower() in ('-x','-w','-executionpolicy','-ep','-windowstyle','-workingdirectory','-configurationname'):
            option=True
            continue
        if t.startswith('-'):
            continue
        if re.fullmatch(r'.+\.(?:'+typ+r')', t, re.I):
            return t.replace('\\','/')
        return None


ZUG=re.compile(r'(?<![\w.-])((?:nacht[_-]?)?zug[\w.-]*\.(?:sh|py|ps1|cmd|bat)|sammel[\w.-]*\.(?:sh|py)|nacht_fahrten[\w.-]*\.sh)(?![\w.-])',re.I)


def bild(editor=None,alle=False,details=False,zuege=False):
    if os.name!='nt':
        raise RuntimeError('Prozessprüfung benötigt Windows')
    k=c.WinDLL('kernel32',use_last_error=True)
    nt=c.WinDLL('ntdll')
    class Eintrag(c.Structure):
        _fields_=[('size',w.DWORD),('cnt',w.DWORD),('pid',w.DWORD),('heap',c.c_size_t),
                  ('modul',w.DWORD),('threads',w.DWORD),('ppid',w.DWORD),('prio',w.LONG),
                  ('flags',w.DWORD),('name',w.WCHAR*260)]
    class US(c.Structure):
        _fields_=[('len',w.USHORT),('max',w.USHORT),('ptr',c.c_void_p)]
    k.CreateToolhelp32Snapshot.restype=k.OpenProcess.restype=w.HANDLE
    s=w.HANDLE(k.CreateToolhelp32Snapshot(2,0))
    if s.value==w.HANDLE(-1).value: raise c.WinError(c.get_last_error())
    a=Eintrag()
    a.size=c.sizeof(a)
    prozesse=[]
    unklar=[]
    try:
        ok=k.Process32FirstW(s,c.byref(a))
        if not ok: raise c.WinError(c.get_last_error())
        while ok:
            exe=a.name.lower()
            if ((zuege and exe in ('cmd.exe','pwsh.exe','dash.exe','bash.exe','sh.exe')) or (exe==editor.lower() if editor else re.fullmatch(r'pythonw?[\d.]*\.exe|py\.exe|bash\.exe|sh\.exe|p(wsh|owershell)\.exe',exe))) and a.pid!=os.getpid():
                h=w.HANDLE(k.OpenProcess(0x1000,0,a.pid))
                err=c.get_last_error() if not h else 0
                try:
                    t=(c.c_uint64*4)()
                    buf=c.create_string_buffer(131072)
                    if not h:
                        # ERROR_INVALID_PARAMETER (87): kurzlebiger Prozess bereits beendet.
                        if err != 87:
                            unklar.append((a.pid,exe))
                    else:
                        code=w.DWORD()
                        if k.GetExitCodeProcess(h,c.byref(code)) and code.value!=259:
                            continue
                        if not k.GetProcessTimes(h,*[c.byref(t,i*8) for i in range(4)]) or nt.NtQueryInformationProcess(h,60,buf,len(buf),None)!=0:
                            unklar.append((a.pid,exe))
                        else:
                            u=US.from_buffer(buf)
                            if not u.len or not u.ptr or not c.addressof(buf)<=u.ptr<=c.addressof(buf)+len(buf)-u.len:
                                unklar.append((a.pid,exe))
                            else:
                                z=c.wstring_at(u.ptr,u.len//2)
                                if editor:
                                    args=[v.strip('"').replace('\\','/') for v in re.findall(r'"[^"]*"|\S+',z)]
                                    projekte=[v for v in args if v.casefold().endswith('.uproject')]
                                    p=(projekte[0] if projekte else exe) if alle else projekte[0] if len(projekte)==1 and '-game' not in [v.lower() for v in args] else None
                                else:
                                    zug=ZUG.search(z) if zuege else None
                                    p=zug[1] if zug else erkenne(exe,z)
                                if details and editor:
                                    pfad=c.create_unicode_buffer(32768)
                                    laenge=w.DWORD(len(pfad))
                                    if not k.QueryFullProcessImageNameW(h,0,pfad,c.byref(laenge)):
                                        unklar.append((a.pid,exe))
                                    else:
                                        io=(c.c_uint64*6)()
                                        geschrieben=io[4] if k.GetProcessIoCounters(h,c.byref(io)) else None
                                        prozesse.append(dict(pid=a.pid,start=t[0],args=args,cpu_ticks=t[2]+t[3],geschrieben=geschrieben,
                                                             exe=pfad.value.replace('\\','/')))
                                elif p:
                                    prozesse.append(dict(pid=a.pid,ppid=a.ppid,start=t[0]/1e7-11644473600,
                                        cpu=(t[2]+t[3])/1e7,pfad=p,dauer=bool(re.search(r'\s+dauer(?:\s|$)',z))))
                finally:
                    if h: k.CloseHandle(h)
            ok=k.Process32NextW(s,c.byref(a))
        if c.get_last_error()!=18: raise c.WinError(c.get_last_error())
    finally:
        k.CloseHandle(s)
    return time.time(),prozesse,unklar

