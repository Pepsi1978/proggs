"""SKRIPTREGELN: Fehler, die einen Einbau in Unreal anhalten, vorher am Text finden. Ändert nichts. Aufruf:
 python -X utf8 skriptregeln.py pruefen <datei oder ordner> …   Unreal-Python-Skripte: was die Fernsteuerung ablehnt (subprocess.run, time.sleep, urlopen, import nicht oben …), was den Editor abstürzen lässt oder anhält, Zugriff auf leere Ergebnisse, Zweitlauf-Fallen
 python -X utf8 skriptregeln.py konsole [Ordner mit neuem Quelltext …]   derselbe Konsolenbefehl zweimal im C++ des Projekts
 python -X utf8 skriptregeln.py formen <ordner> merken|pruefen   Kanäle, Tiefe und Felder gemeinsam genutzter Karten (.png .npy .npz): verliert eine einen Kanal, den andere noch lesen?
Rückgabe 1 bei FEHLER. Die Liste der abgelehnten Aufrufe kommt aus der installierten Engine selbst (Werkzeugsatz EditorToolset), sonst gilt die eingebaute von Unreal 5.9."""
import ast,glob,hashlib,json,os,re,sys,zipfile
try:
    if not os.environ.get('UNREAL_PROJEKT') and not os.path.exists(os.path.join(os.path.dirname(os.path.abspath(__file__)),'einstellungen.json')): raise ImportError      # ohne Einstellungen: Umgebung UNREAL_ENGINE und UNREAL_PROJEKT
    if os.environ.get('UNREAL_PROJEKT'): raise ImportError
    from einstellungen import E as EIN; U=EIN['unreal']; ENGINE=U['engine']; PROJEKT=U['projektordner']
except Exception: ENGINE,PROJEKT=os.environ.get('UNREAL_ENGINE',''),os.environ.get('UNREAL_PROJEKT','')
ENG=ENGINE.replace('\\','/').rstrip('/')+'/Engine/Plugins/Experimental/Toolsets/EditorToolset/Content/Python/editor_toolset/toolsets/'
# ---------------------------------------------------------------- was die Fernsteuerung ablehnt
_E=None
def engine():
    """(verbotene Aufrufe {Name: Grund}, Hilfsmodul der Engine)"""
    global _E
    if _E is None:
        d={}; h=None
        try:
            import importlib.util as iu; b=ast.parse(open(ENG+'python_scripting.py',encoding='utf-8').read())
            for k in b.body:
                if isinstance(k,ast.Assign) and getattr(k.targets[0],'id','')=='_BLOCKING_CALLS':
                    for c in k.value.elts: d.update({n:ast.literal_eval(c.args[1]).split(' - ')[0] for n in ast.literal_eval(c.args[0].args[0])})
            s=iu.spec_from_file_location('_script_ast',ENG+'_script_ast.py'); h=iu.module_from_spec(s); s.loader.exec_module(h)
        except Exception: h=None      # andere Engine-Fassung: dann die eingebaute Liste
        _E=(d or {n:'hält den Editor an' for n in('subprocess.run','subprocess.call','subprocess.check_call','subprocess.check_output','time.sleep','urllib.request.urlopen','urllib.request.urlretrieve','requests.get','requests.post','socket.create_connection')},h)
    return _E
def ziele(b):
    a={'unreal':'unreal'}
    for k in b.body:
        if isinstance(k,ast.Import): a.update({(n.asname or n.name.split('.')[0]):(n.name if n.asname else n.name.split('.')[0]) for n in k.names})
        elif isinstance(k,ast.ImportFrom) and k.module: a.update({(n.asname or n.name):f'{k.module}.{n.name}' for n in k.names})
    return a
def voll(f,a):
    t=[]
    while isinstance(f,ast.Attribute): t.append(f.attr); f=f.value
    return '.'.join([a[f.id],*reversed(t)]) if isinstance(f,ast.Name) and f.id in a else None
def baum(t):
    try: return compile(t,'x','exec',ast.PyCF_ONLY_AST|ast.PyCF_ALLOW_TOP_LEVEL_AWAIT)
    except (SyntaxError,ValueError): return None
AUCH={'os.system':'startet ein Programm und hält den Editor an','os.popen':'startet ein Programm und hält den Editor an','subprocess.getoutput':'startet ein Programm und hält den Editor an','subprocess.getstatusoutput':'startet ein Programm und hält den Editor an','multiprocessing.Pool':'startet in Unreal weitere Editoren','multiprocessing.Process':'startet in Unreal weitere Editoren','concurrent.futures.ProcessPoolExecutor':'startet in Unreal weitere Editoren','input':'wartet auf eine Eingabe'}
def ablehnung(t):
    """[(Zeile, Meldung, sicher)]; sicher = Unreal lehnt das ganze Skript ab, nichts läuft"""
    b=baum(t); aus=[]
    if b is None: return aus
    d,h=engine(); a=ziele(b); it=None
    try: it=h.import_targets(b,seed={'unreal':'unreal'}) if h else None
    except Exception: pass
    for k in ast.walk(b):
        if not isinstance(k,ast.Call): continue
        n=None
        try: n=h.resolve_call_name(k.func,it) if it is not None else None
        except Exception: n=None
        n=n or voll(k.func,a)
        if n in d: aus.append((k.lineno,f'{n} lehnt Unreals Fernsteuerung ab, das Skript startet gar nicht ({d[n][:70]}). Vorher außerhalb von Unreal ausführen und nur das Ergebnis lesen',True))
        elif n in AUCH: aus.append((k.lineno,f'{n}: {AUCH[n]}. Vorher außerhalb von Unreal ausführen',False))
    if h:
        try: h.assert_top_level_imports_only(b)
        except Exception as e: aus.append((getattr(e,'lineno',0) or 0,f'Einfuhr (import) nicht erlaubt: {str(e)[:160]}',True))
    return aus
# ---------------------------------------------------------------- leere Ergebnisse
LEER={'load_asset','load_object','find_asset','get_material_instance_texture_parameter_value','get_material_default_texture_parameter_value','get_editor_subsystem_or_none','get_static_mesh','get_material','get_base_material','find_object'}
def leerfalle(t):
    b=baum(t); aus={}
    if b is None: return []
    kurz={k.targets[0].id:k.value.body.func.attr for k in ast.walk(b) if isinstance(k,ast.Assign) and isinstance(k.targets[0],ast.Name) and isinstance(k.value,ast.Lambda) and isinstance(k.value.body,ast.Call) and isinstance(k.value.body.func,ast.Attribute)}
    for k in b.body:      # auch T,S=lambda …,lambda …
        if isinstance(k,ast.Assign) and isinstance(k.targets[0],ast.Tuple) and isinstance(k.value,ast.Tuple): kurz.update({x.id:y.body.func.attr for x,y in zip(k.targets[0].elts,k.value.elts) if isinstance(x,ast.Name) and isinstance(y,ast.Lambda) and isinstance(y.body,ast.Call) and isinstance(y.body.func,ast.Attribute)})
    z=t.split('\n')
    for k in ast.walk(b):
        if isinstance(k,ast.Attribute) and k.attr in('get_path_name','get_name') and isinstance(k.value,ast.Call):
            f=k.value.func; n=f.attr if isinstance(f,ast.Attribute) else kurz.get(getattr(f,'id',''),'')
            if n in LEER and n!='load_asset' and not re.search(r'is None|is not None',' '.join(z[max(0,k.lineno-4):k.lineno])): aus[k.lineno]=f'{n}(…).{k.attr}() bricht ab, wenn der Wert leer ist, z. B. weil ein anderes Paket den Stoff schon umgestellt hat. Vorher auf None prüfen'
    return sorted(aus.items())
def zweitlauf(t):
    """hält ein zweiter Lauf an, obwohl die Arbeit getan ist?"""
    m=re.search(r'zu wenige? gefunden|Karte und Listen passen nicht zusammen',t); u=re.split(r'[\'"\n]',t[max(0,m.start()-60):m.start()])[-1]+re.split(r'[\'"\n]',t[m.start():m.end()+60])[0] if m else ''
    return u.strip() if m and re.search(r'FEHLER|raise|HALT',t[max(0,m.start()-120):m.start()]) and not re.search(r'schon gesetzt|war schon|schon da',t) else ''
KON=re.compile(r'(?:FAutoConsole\w+(?:<\w+>)?\s+\w+\s*[({]|RegisterConsole(?:Command|Variable\w*)\s*\()\s*(?:TEXT\()?"([^"]+)"')
def konsole_doppelt(ordner=None,ersatz=lambda p:p):
    """derselbe Konsolenbefehl an zwei Stellen: Unreal gibt den ersten frei, beim Beenden greift sein Aufräumer ins Leere, Unreal stürzt still ab und wartet 60 s auf den Absturzmelder"""
    d={}; gesehen=set(); ordner=ordner or (PROJEKT+'/Source',PROJEKT+'/Plugins')
    for o in ordner:
        if not o or not os.path.isdir(o): continue
        for w,ds,fs in os.walk(o):
            ds[:]=[x for x in ds if x not in('Intermediate','Binaries','Content','DLSS') and not x.startswith('Streamline')]
            for f in fs:
                if f.endswith(('.cpp','.h')):
                    p=os.path.join(w,f).replace(os.sep,'/')
                    echt_p=os.path.realpath(p).replace('\\','/').lower()
                    if echt_p in gesehen: continue
                    gesehen.add(echt_p)
                    try: t=open(ersatz(p),encoding='utf-8',errors='replace').read()
                    except OSError: continue
                    for m in KON.finditer(t): d.setdefault(m[1].lower(),[]).append((p,t.count('\n',0,m.start())+1,m[1]))
    return [(v[0][2],[f'{p.split("/Source/")[-1]}:{z}' for p,z,_ in v]) for v in d.values() if len(v)>1]
# ---------------------------------------------------------------- Form geteilter Karten
def form(p):
    e=p.lower().rsplit('.',1)[-1]
    try:
        if e in('png','jpg','tif','tiff'):
            if e=='png':      # nur der Kopf, ohne Bildbibliothek
                k=open(p,'rb').read(29)
                if k[:8]!=b'\x89PNG\r\n\x1a\n': return None
                return dict(art='bild',kanaele={0:1,2:3,3:1,4:2,6:4}[k[25]],tiefe=k[24],groesse=[int.from_bytes(k[16:20],'big'),int.from_bytes(k[20:24],'big')])
            return None
        if e=='npy': return dict(art='feld',felder={'':_npy(open(p,'rb'))})
        if e=='npz':
            with zipfile.ZipFile(p) as z: return dict(art='feld',felder={n[:-4]:_npy(z.open(n)) for n in z.namelist() if n.endswith('.npy')})
    except (OSError,KeyError,ValueError,SyntaxError,zipfile.BadZipFile): return dict(art='kaputt')
def _npy(f):
    k=f.read(10); n=int.from_bytes(k[8:10],'little') if k[6]==1 else int.from_bytes(k[8:10]+f.read(2),'little'); d=ast.literal_eval(f.read(n).decode('latin1')); return [str(d['descr']) if isinstance(d['descr'],str) else 'Satz '+','.join(q[0] for q in d['descr']),list(d['shape'])]
def formen(ordner,namen=None): return {n:f for n in sorted(namen if namen is not None else os.listdir(ordner)) if n.lower().endswith(('.png','.npz','.npy')) and os.path.isfile(ordner+n) and (f:=form(ordner+n))}
def formfehler(alt,neu):
    """[(Datei, Meldung, schwer)]: verlorene Kanäle, Felder und Spalten sind schwer, anderes nur ein Hinweis"""
    aus=[]
    for n,b in neu.items():
        a=alt.get(n)
        if not a or a==b: continue
        if b['art']=='kaputt': aus.append((n,'ist nicht mehr lesbar',True)); continue
        if a['art']!=b['art']: continue
        if a['art']=='bild':
            if a['kanaele']!=b['kanaele']: aus.append((n,f"hat jetzt {b['kanaele']} statt {a['kanaele']} Kanäle"+(', ein Kanal ist verloren gegangen (anderer Inhalt steckt im selben Bild, z. B. der Ufersaum im Alphakanal)' if b['kanaele']<a['kanaele'] else ', Leser mit fester Kanalzahl prüfen'),b['kanaele']<a['kanaele']))
            if a['tiefe']!=b['tiefe']: aus.append((n,f"hat jetzt {b['tiefe']} statt {a['tiefe']} Bit",b['tiefe']<a['tiefe']))
            if a['groesse']!=b['groesse']: aus.append((n,f"ist jetzt {b['groesse']} statt {a['groesse']} groß",False))
        else:
            f=set(a['felder'])-set(b['felder']); f and aus.append((n,'Felder verloren: '+', '.join(sorted(f)[:6]),True))
            for k in set(a['felder'])&set(b['felder']):
                (d1,s1),(d2,s2)=a['felder'][k],b['felder'][k]
                if len(s1)!=len(s2) or len(s1)>1 and s1[1:]!=s2[1:] and len(s1)==2 and s1[1]<40: aus.append((n,f'Feld {k}: Form {s2} statt {s1}',len(s1)!=len(s2) or s2[1]<s1[1]))
                elif d1!=d2: aus.append((n,f'Feld {k}: Zahlenart {d2} statt {d1}',False))
    return aus
# ---------------------------------------------------------------- Aufrufe, an denen der Editor abstürzt
def absturz(t):
    b=baum(t); aus=[]
    if b is None: return aus
    for k in ast.walk(b):
        if not isinstance(k,ast.Call) or not isinstance(k.func,ast.Attribute): continue
        if k.func.attr=='set_vertex_instance_uv':
            u=k.args[2] if len(k.args)>2 else next((q.value for q in k.keywords if q.arg=='uv_index'),None)
            if u is not None and not(isinstance(u,ast.Constant) and u.value==0): aus.append((k.lineno,f'UV-Kanal {ast.unparse(u)}: StaticMeshDescription hat in Python nur Kanal 0, ein zweiter bricht den Editor ab. Über FBX-Import oder Vertexfarbe lösen',isinstance(u,ast.Constant)))
        elif k.func.attr.startswith('add_simple_collisions') and not re.search('num_source_models|is_mesh_description_valid|get_num_triangles',t): aus.append((k.lineno,'einfache Kollision auf einem Netz ohne Quelldaten bricht den Editor ab. Vorher get_num_triangles(0)>0 prüfen',False))
    return aus
def syntax(t):
    try: compile(t,'x','exec',ast.PyCF_ALLOW_TOP_LEVEL_AWAIT); return []
    except (SyntaxError,ValueError) as e: return [(getattr(e,'lineno',0) or 0,f'Syntax: {e}',True)]
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a=sys.argv[1:]; F=0
    if a[:1]==['pruefen']:
        n=0
        for p in [q for x in a[1:] for q in ([x] if os.path.isfile(x) else glob.glob(x+'/**/*.py',recursive=True))]:
            t=open(p,encoding='utf-8-sig',errors='replace').read()
            if not re.search(r'\bunreal\b',t): continue
            n+=1
            for z,x,s in syntax(t)+ablehnung(t)+absturz(t): F+=s; print('FEHLER ' if s else 'Hinweis',f'{p}, Zeile {z}: {x}')
            for z,x in leerfalle(t)[:3]: print('Hinweis',f'{p}, Zeile {z}: {x}')
            x=zweitlauf(t); x and print('Hinweis',f'{p}: hält an, wenn seine Arbeit schon getan ist („{x[:90]}“)')
        print(n,'Skripte,',F,'Fehler')
    elif a[:1]==['konsole']:
        for n,l in konsole_doppelt(tuple([PROJEKT+'/Source',PROJEKT+'/Plugins',*a[1:]])): F+=1; print('FEHLER ',f'Konsolenbefehl „{n}“ steht mehrmals: {", ".join(l)}. Unreal und Spiel stürzen dann beim Beenden still ab und brauchen jedes Mal 60 s länger')
        print(F,'doppelte Namen')
    elif a[:1]==['formen'] and len(a)==3:
        o=a[1].replace('\\','/').rstrip('/')+'/'; m=o+'.formen.json'
        if a[2]=='merken': json.dump(formen(o),open(m,'w',encoding='utf-8')); print('gemerkt:',m)
        else:
            for n,x,s in formfehler(json.load(open(m,encoding='utf-8')),formen(o)): F+=s; print('FEHLER ' if s else 'Hinweis',n,x)
            print(F,'Fehler')
    else: print(__doc__)
    sys.exit(bool(F))
