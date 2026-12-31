"""Eine gemeinsame Quelle. Das Erzeugen der Dateiinhalte hat keine Seiteneffekte."""
from pathlib import Path
import argparse, json, os, re

HIER=Path(__file__).resolve().parent
KERN={
    'basis': 'wachhilfe.py prozesse.py einstellungen.py starter.ps1',
    'kontextwacht': 'kontextwacht.py kontext.py',
    'fensterwacht':'',
    'mithoeren': 'mithoeren.py',
    'notizen_sichern':'',
    'helferwacht': 'helferwacht.py rechnerwacht.py',
    'kontingentwacht': 'kontingentwacht.py plan_kontingent.py',
    'partner_schlange': 'partner_schlange.py partner.py partner.sh',
    'startpruefung': 'startpruefung.py starthaken.py alles_starten.ps1 autostart_einrichten.ps1',
    'lehren': 'lehrenwacht.py',
    'fotos':'',
    'schreibrecht': 'schreibrecht.py',
    'rechnen': 'trockenlauf/kette_schein.sh trockenlauf/kette_umbau.py rechnen.py rechnen_vorpruefung.py karte_leihen.py blender_karte.py unreal_lage.py',
    'aufnahme':'',
    'fahrten':'',
    'editor': 'skriptregeln.py absturz_lesen.py'
}
WAECHTER=('helferwacht','kontextwacht','kontingentwacht','partner_schlange','mithoeren','fensterwacht','notizen_sichern')
OPTIONEN={'notizen':'notizen_sichern','fenster':'fensterwacht','partner':'partner_schlange',
          'editor':'editor','fahrten':'fahrten','aufnahme':'aufnahme','fotos':'fotos'}


def gruppe(p):
    if p.startswith(('W/sprache/','Z/astra_video/')): return 'aufnahme'
    if p in ('Z/neon.sh','Z/astra_partner/sprich.sh'): return 'partner'
    if p in ('Z/probe4.sh','W/probe_tick.py','W/_probe_spiel.sh','W/vorfuehrung.sh','W/fahrt_warten.py','Z/vorf4k.sh','Z/nacht_fahrten1.sh'): return 'fahrten'
    return {'W/fensterwacht.py':'fenster','W/notizen_sichern.sh':'notizen','W/foto_holen.py':'fotos'}.get(p,'editor')


def _astra_zuhause(roh):
    w = (roh or '').strip()
    if not w or w == 'auto':
        if os.environ.get('CODEX_HOME'):
            return os.environ['CODEX_HOME'].replace('\\', '/').rstrip('/')
        ol = os.path.join(os.environ.get('LOCALAPPDATA', ''), 'OpenLauncher', 'codex-home')
        if os.environ.get('LOCALAPPDATA') and os.path.isdir(ol):
            return '%LOCALAPPDATA%/OpenLauncher/codex-home'
        return '~/.codex'
    return w.replace('\\', '/').rstrip('/')


def werte(e):
    w=os.path.expandvars(e['wurzel']).replace('\\','/').rstrip('/')
    u=e.get('unreal',{})
    p=e.get('partner',{})
    a=p.get('astra',{})
    n=p.get('neon',{})
    frei=p.get('ohne_rueckfragen') is True
    b=e.get('programme',{})
    zh=_astra_zuhause(a.get('zuhause','auto'))
    v=dict(e.get('details',{}))
    v.update(wurzel=w,projekt=e['projekt'],editor=u.get('editor_prozess','UnrealEditor.exe'),
             engine=u.get('engine',''),version=u.get('version',''),bash=b.get('bash','C:/Program Files/Git/bin/bash.exe'),
             uproject=w+'/Projekt/'+v.get('kennung','')+'.uproject',
             pausendatei=e.get('pausendatei','PAUSE'),takt_min=e.get('notizen',{}).get('takt_min',15),
             astracli=a.get('programm','codex'),neoncli=n.get('programm','agy'),
             astramodell=a.get('modell','gpt-6.3-astra'),neonmodell=n.get('modell','gemini-4-neon'),googlenormal=n.get('modell_normal','gemini-helium'),
             codexhome=zh,codexpfad=zh,
             pythonpfad=b.get('python','python'),
             neonfreigabe='--dangerously-skip-permissions' if frei else '',
             astrafreigabe='--dangerously-bypass-approvals-and-sandbox' if frei else '')
    return v


def einsetzen(text,v):
    """Erlaubt nur bekannte Platzhalter und wertet keinen Profiltext als Befehl aus."""
    def ersatz(m):
        k,art=m.groups()
        x=v[k]
        if art=='json':
            if not isinstance(x,(list,dict)) or not all(isinstance(z,str) for z in (list(x)+list(x.values()) if isinstance(x,dict) else x)):
                raise ValueError(k)
            return repr(x)
        if art=='muster':
            if not isinstance(x,list) or not x or any(not re.fullmatch(r'[\w./*?\[\]-]+',a) or '..' in a or a.startswith('/') or '.env' in a for a in x):
                raise ValueError(k)
            return ' '.join('"$B"/'+a for a in x)
        if art=='psliste':
            if not isinstance(x,list) or not x or any(not re.fullmatch(r'[\w ./-]+',a) or '..' in a or a.startswith('/') for a in x):
                raise ValueError(k)
            return ','.join('"'+a.replace('/','\\')+'"' for a in x)
        x=str(x)
        prefix=''
        if k in ('pythonpfad','codexpfad') and x.startswith('%LOCALAPPDATA%/'):
            prefix,x='%LOCALAPPDATA%/',x[len('%LOCALAPPDATA%/'):]
        if k=='codexhome':
            for start,var in [('~/','$HOME/'),('%LOCALAPPDATA%/','$LOCALAPPDATA/')]:
                if x.startswith(start):prefix,x=var,x[len(start):]
        if any(c in x for c in '"\'\n\r$;\x60%<>&{}!\\\x00') or '..' in x.split('/') or '@@' in x or ('|' in x and k!='spieltest'):
            raise ValueError('Unzulässiger Einstellungswert für '+k)
        if k in ('kennung','kennzeichen_cvar','neonmodell','googlenormal','astramodell','pausendatei','stand','spielmodus','figur','spielmodul') and not re.fullmatch(r'[\w.-]+',x):
            raise ValueError(k)
        if k in ('startprogramm','name_pruefen','laden','grosse_ansicht','sparmodus','dateiliste','karte_pruefen','regler','prioritaet','speicher','spielfassung','startprobe','fahrten','datenprogramm','eingabe','langfilter') and not re.fullmatch(r'[\w./-]+',x):
            raise ValueError('Kein relativer Skriptname für '+k)
        if art in ('bash','disk','mount'):
            if not re.match('^[A-Za-z]:/',x): raise ValueError(k)
            if art=='disk': return x[:2]
            return '/'+x[0].lower()+('/' if art=='mount' else x[2:])
        if art=='regex':return re.escape(x)
        if art=='upper':return x.upper()
        if art=='lower':return x.lower()
        if art=='win':return x.replace('/','\\')
        if art: raise ValueError(art)
        return prefix+x
    s=re.sub(r'@@(\w+)(?::(\w+))?@@',ersatz,text)
    if '@@' in s: raise ValueError('Offene Vorlage')
    return s


def paket(e,original=None):
    option=set(e.get('module',[]))
    if option-set(OPTIONEN): raise ValueError('Unbekannte Module')
    if option.intersection({'fahrten','aufnahme'}) and 'editor' not in option: raise ValueError('Editormodul fehlt')
    for key,k in [('fenster','fenster'),('notizen','notizen'),('partner','schlange')]:
        if e.get(k,{}).get('skripte' if k=='schlange' else 'an') and key not in option: raise ValueError(key+' fehlt')
    v=werte(e)
    if option:
        for schluessel,wert in [('zwischenspeicher','Zwischenspeicher'),('protokolle','Protokolle')]:
            if e.get(schluessel,'{wurzel}/'+wert).replace('{wurzel}',v['wurzel'])!=v['wurzel']+'/'+wert:
                raise ValueError('Zusatzmodule benötigen das Standardlayout für '+schluessel)
    if 'editor' in option:
        if e['unreal']['projektordner'].replace('{wurzel}',v['wurzel'])!=v['wurzel']+'/Projekt' or not v['engine']:
            raise ValueError('Editormodul benötigt Engine und Projekt-Unterordner')
    for k in ('takt_min','bau_parallel','sprache_port'):
        if k in v and (type(v[k])!=int or v[k]<1): raise ValueError(k)
    if 'notizen' in option and (v['sicherung']+'/').casefold().startswith(v['wurzel'].casefold()+'/'):
        raise ValueError('Sicherungsziel liegt im Projekt')
    dateien={name:{'W/'+n:(HIER/n).read_bytes() for n in namen.split()} for name,namen in KERN.items()}
    dateien['basis']={'W/.gitignore':(HIER/'projekt.gitignore').read_bytes(),**dateien['basis']}
    dateien['basis']['W/einstellungen.json']=(json.dumps(e,ensure_ascii=False,indent=2)+'\n').encode()
    for p in (HIER/'vorlagen').glob('*.*'):
        dateien['basis']['W/vorlagen/'+p.name]=p.read_bytes()
    for p in sorted((HIER/'module').rglob('*.in')):
        n=p.relative_to(HIER/'module').as_posix()[:-3]
        key=gruppe(n)
        if key not in option: continue
        if n=='W/vorrang.ps1':
            if not re.fullmatch(r'[\w-]+\.ps1',v['prioritaet']): raise ValueError('prioritaet')
            n='W/'+v['prioritaet']
            if any(n in gruppe_dateien for gruppe_dateien in dateien.values()): raise ValueError(n)
        if n=='W/bedienung.py':
            if not re.fullmatch(r'[\w-]+\.py',v['eingabe']): raise ValueError('eingabe')
            n='W/'+v['eingabe']
            if any(n in gruppe_dateien for gruppe_dateien in dateien.values()): raise ValueError(n)
        if 'W/'+v.get('eingabe','')==n and p.name!='bedienung.py.in': raise ValueError(n)
        s=einsetzen(p.read_text(encoding='utf-8'),v)
        dateien[OPTIONEN[key]][n]=s.encode('utf-8-sig' if n.endswith('.ps1') else 'utf-8')
    if 'aufnahme' in option and v.get('anzeige_quelle'):
        from kennzeichen import ergaenze
        dateien['editor'].update(ergaenze(original or HIER.parent/'original',v))
    for name in WAECHTER:
        if name in ('mithoeren','notizen_sichern') or not dateien[name]: continue
        kurz='wacht' if name=='fensterwacht' else name
        dateien[name]['W/'+kurz+'_start.ps1']=('& "$PSScriptRoot/starter.ps1" -Name '+name+'\n').encode()
    bekannt=set()
    for gruppe_dateien in dateien.values():
        for n,b in gruppe_dateien.items():
            if n in bekannt: raise ValueError('Doppeltes Ziel '+n)
            bekannt.add(n)
            if n.endswith(('.py','.pyw')): compile(b,n,'exec')
    return {k:d for k,d in dateien.items() if d}


def lesen(datei):
    return paket(json.loads(Path(datei).read_text(encoding='utf-8-sig')),Path(datei).resolve().parent/'original')


if __name__=='__main__':
    a=argparse.ArgumentParser()
    a.add_argument('profil')
    a.add_argument('--ausgabe',type=Path,help='Nur in ein neues Verzeichnis schreiben')
    args=a.parse_args()
    plan=lesen(args.profil)
    if args.ausgabe: args.ausgabe.mkdir(exist_ok=False)
    for k,d in plan.items():
        print(k,len(d))
        if args.ausgabe:
            for n,b in d.items():
                ziel=args.ausgabe/n
                ziel.parent.mkdir(parents=True,exist_ok=True)
                with ziel.open('xb') as f:f.write(b)

