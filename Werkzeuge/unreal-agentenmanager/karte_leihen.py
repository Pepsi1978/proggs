# Grafikkarte leihen: Jedes Cycles-Bild, das ein Lauf unter rechnen.py zeichnet, nimmt sich für die Dauer dieses EINEN Bildes die Grafikkarte, auch wenn Blender tief in einer bash-Kette steckt und das Skript 'CPU' einträgt.
# Blender lädt diese Datei selbst (BLENDER_SYSTEM_SCRIPTS zeigt auf den Ordner darüber, wirkt auch mit --factory-startup). Ohne KARTE_LEIHEN=1 tut sie nichts.
# Wächter vor JEDEM Bild: KARTE_AUS, PAUSE, laufendes Spiel, freier Grafikspeicher (KARTE_FREI_MB, Vorgabe 7500 je laufendem Bild), höchstens KARTE_ZUGLEICH Bilder (Vorgabe 2; gemessen auf einer Karte mit 32 GB: zwei zugleich samt Entrauschen auf der Karte 6,2 statt 13,7 s je Bild, drei bringen nichts mehr). Klappt etwas nicht, zeichnet wie bisher der Prozessor. Nach dem Bild steht cycles.device wieder wie vorher.
import os,sys
if __name__=='__main__' and 'einrichten' in sys.argv:      # python karte_leihen.py einrichten   legt neben den Werkzeugen „blender_skripte“ an: Kopie der Blender-Skripte samt dieser Datei. Nach jedem Blender-Wechsel wiederholen
    import glob,shutil; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); from einstellungen import E,hier
    q=[p for p in glob.glob(os.path.dirname(E['programme']['blender'])+'/*/scripts') if os.path.isdir(p)]
    if not q: sys.exit('Blender nicht gefunden: programme.blender in einstellungen.json prüfen')
    shutil.copytree(q[0],hier+'blender_skripte',dirs_exist_ok=True); shutil.copy2(__file__,hier+'blender_skripte/startup/karte_leihen.py'); print('eingerichtet:',hier+'blender_skripte'); sys.exit(0)
import bpy,time,subprocess,msvcrt
Z=os.environ.get('KARTE_ZWISCHEN',''); S=os.environ.get('KARTE_SPERRE',Z+'sperre/karte_bild.txt'); ST={'f':None,'dev':None,'t':0.,'spiel':(0.,'')}; N=max(1,int(os.environ.get('KARTE_ZUGLEICH','2')))
def _ruf(b,t): return subprocess.run(b,capture_output=True,text=True,timeout=t,creationflags=0x08000000).stdout
try:      # Lage in rund 10 ms statt 450 ms (PowerShell, nvidia-smi), deshalb vor JEDEM Bild frisch. unreal_lage.py liegt zwei Ordner höher bei den Werkzeugen
    import importlib.util as _iu; _s=_iu.spec_from_file_location('unreal_lage',os.path.join(os.path.dirname(os.path.abspath(__file__)),'..','..','unreal_lage.py')); LAGE=_iu.module_from_spec(_s); _s.loader.exec_module(LAGE)
except Exception as _e: LAGE=None; print('KARTE: unreal_lage.py fehlt, langsamer Weg,',_e,flush=True)
def _spiel():      # läuft das Spiel, oder hält der Editor eine große Karte (KARTE_EDITOR_GB, Vorgabe 25)? Dann wird der Grafikspeicher zu knapp: eckige Schatten, fehlende Pflanzen
    if LAGE:
        try: return LAGE.besetzt()
        except Exception as e: return f'Unreal-Prüfung: {e}'
    return 'Unreal-Status unbekannt, Prozessor zeichnet'


def _darf(andere):      # andere: so viele Bilder zeichnet die Karte schon; für jedes bleibt noch einmal dieselbe Menge frei, weil es seinen Speicher vielleicht noch nicht belegt hat
    pause = os.environ.get('KARTE_PAUSE', 'PAUSE')
    if os.path.exists(Z+'KARTE_AUS') or os.path.exists(Z+pause) or os.path.exists(Z+'PAUSE'): return 'gesperrt'
    try:
        frei=LAGE.frei_mb() if LAGE else None
        if frei is None: return 'Grafikspeicher unbekannt'
    except Exception as e: return f'nvidia-smi: {e}'
    m=float(os.environ.get('KARTE_FREI_MB','7500'))
    if frei<m: return f'nur {frei:.0f} MB frei'
    if frei<m*(1+andere): return 'warten'
    return _spiel()
def _greife():      # -> (Sperrdatei oder None, Zahl der anderen Bilder auf der Karte)
    f=None; andere=0
    for i in range(N):
        d=open(S if i==0 else f'{os.path.splitext(S)[0]}_{i+1}.txt','a+')
        try: d.seek(0); msvcrt.locking(d.fileno(),msvcrt.LK_NBLCK,1)
        except OSError: d.close(); andere+=1; continue
        if f is None: f=d
        else: msvcrt.locking(d.fileno(),msvcrt.LK_UNLCK,1); d.close()
    return f,andere
def _los():
    if ST['f']:
        try: msvcrt.locking(ST['f'].fileno(),msvcrt.LK_UNLCK,1)
        except OSError: pass
        ST['f'].close(); ST['f']=None
def _vor(s,*_):
    ST['t']=time.time(); ST['dev']=None
    if not s or s.render.engine!='CYCLES' or not getattr(s,'cycles',None): return
    if os.environ.get('KARTE_LEIHEN')!='1': return
    ST['alt']=s.cycles.device
    w=float(os.environ.get('KARTE_WARTEN','180')); g=''
    while True:
        try: f,andere=_greife()
        except OSError as e:
            s.cycles.device='CPU'
            print('KARTE: Sperre nicht verfügbar',e,flush=True)
            return
        if f:
            ST['f']=f; g=_darf(andere)
            if g!='warten': break
            _los()
        if time.time()-ST['t']>w: print('KARTE: besetzt, Prozessor zeichnet',flush=True); s.cycles.device='CPU'; return
        time.sleep(.2 if f is None else 1)
    if g:
        _los(); print('KARTE: nein,',g,flush=True)
        if s.cycles.device=='GPU': s.cycles.device='CPU'      # Skripte, die selbst GPU eintragen, umgehen den Wächter nicht
        return
    try:
        ST['cuda']=os.environ.pop('CUDA_VISIBLE_DEVICES',None)      # rechnen.py sperrt die Karte für alles andere in der Kette mit -1; nur dieses Bild darf
        p=bpy.context.preferences.addons['cycles'].preferences; p.compute_device_type='OPTIX'; p.get_devices(); n=0
        for d in p.devices: d.use=d.type=='OPTIX'; n+=d.use
        if not n: raise RuntimeError('kein OptiX-Gerät')
        ST['dev']=s.cycles.device; s.cycles.device='GPU'; ST['entr']=getattr(s.cycles,'denoising_use_gpu',None); ST['t']=time.time()
        if ST['entr'] is False: s.cycles.denoising_use_gpu=True      # Entrauschen lief sonst auf dem Prozessor und brauchte mehr als die Hälfte der Zeit: 14,5 auf 7,6 s je Bild, Abweichung höchstens 1 von 255
    except Exception as e:
        s.cycles.device='CPU'
        _los()
        print('KARTE: nicht verfügbar,',e,flush=True)
def _nach(s,*_):
    try:
        if ST['t']: print(f"KARTE: Bild {'auf der Karte' if ST['dev'] else 'mit dem Prozessor'} in {time.time()-ST['t']:.1f} s",flush=True)
        if ST['dev']:
            try:
                s.cycles.device=ST['dev']
                if ST.get('entr') is False: s.cycles.denoising_use_gpu=False
            except Exception: pass
        if ST.get('cuda') is not None:
            os.environ['CUDA_VISIBLE_DEVICES']=ST.pop('cuda')
        if 'alt' in ST:
            try: s.cycles.device=ST.pop('alt')
            except Exception: ST.pop('alt', None)
    finally:
        ST['dev']=None; ST['t']=0.; _los()
_vor=bpy.app.handlers.persistent(_vor); _nach=bpy.app.handlers.persistent(_nach); _vor._leihen=_nach._leihen=True
def register():
    h=bpy.app.handlers
    for l,f in((h.render_init,_vor),(h.render_complete,_nach),(h.render_cancel,_nach)):
        for q in [q for q in l if getattr(q,'_leihen',False)]: l.remove(q)      # read_factory_settings meldet Startskripte noch einmal an
        l.append(f)
def unregister(): pass
