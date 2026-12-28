"""TROCKENLAUF: spielt eine bash-Kette samt allen darin aufgerufenen Skripten nach, ohne eine einzige echte Datei anzufassen. Aufruf: python -X utf8 trockenlauf.py [--schatten Ordner] [--grenze Sekunden] <skript.sh> [Argumente …]
Alles Geschriebene liegt danach im Schattenordner (Vorgabe: trockenlauf/schatten, Aufbau <Laufwerk>/<Pfad>). Lesen nimmt zuerst den Schatten, so sehen spätere Schritte, was frühere geschrieben hätten.
Zwei Schichten: 1. Umbau (kette_umbau.py, kette_schein.sh, spiel_sperre.py) leitet Schreiben um. 2. Windows verweigert dem ganzen Prozessbaum jedes Schreiben außerhalb des Schattens (schreibsperre.py), auch auf Umwegen; solche Stellen werden gemeldet.
Grenze: Ordner, die das Benutzerkonto NAMENTLICH freigeben (Benutzerprofil auf C:), schützt nur Schicht 1. Projekte deshalb auf eigenen Laufwerken oder Ordnern ohne solche Freigabe prüfen (icacls <Ordner>).
Unreal-Aufrufe (ue_lang.sh, siehe kette_schein.sh) werden nur in schatten/unreal_aufrufe.txt aufgeschrieben. Übersprungen: Übersetzer, Netz, taskkill, git, PowerShell und die Skripte aus TROCKEN_AUSLASSEN."""
import os,sys,re,shutil,subprocess,time
HIER=os.path.dirname(os.path.abspath(__file__)).replace(os.sep,'/')
def spiele(datei,args=(),schatten=HIER+'/schatten',cwd=None,grenze=240,python=sys.executable,bash=None,leeren=True):
    """-> (Rückgabewert, Ausgabe, [echte Pfade, die geschrieben worden wären])"""
    import schreibsperre,kette_umbau; O=os.path.abspath(schatten).replace(os.sep,'/'); M=O+'/.trockenlauf'
    if leeren and os.path.isdir(O):
        if os.listdir(O) and not os.path.exists(M): raise SystemExit(f'{O} ist kein Schattenordner dieses Werkzeugs, wird nicht geleert')      # nie einen fremden Ordner räumen
        shutil.rmtree(O)
    os.makedirs(O+'/temp',exist_ok=True); os.makedirs(O+'/kette',exist_ok=True); open(M,'w').close(); schreibsperre.freigeben(O); os.environ['SCHATTEN']=kette_umbau.O=O; py=python.replace(os.sep,'/'); T=(O+'/temp').replace('/',os.sep)
    bash=bash or next((p for p in('C:/Program Files/Git/bin/bash.exe',shutil.which('bash') or '') if p and os.path.exists(p)),None); e=dict(os.environ,SCHATTEN=O,KHIER=HIER,KPY=py,KPY_ZIEL=py,KAUF=O+'/unreal_aufrufe.txt',PYTHONUTF8='1',PYTHONDONTWRITEBYTECODE='1',TEMP=T,TMP=T)
    t,_=kette_umbau.umbau(os.path.abspath(datei)); q=O+'/kette/start.sh'; open(q,'w',encoding='utf-8',newline='\n').write(t)
    try: r=schreibsperre.lauf([bash,q,*args],cwd=cwd or os.getcwd(),env=e,timeout=grenze); rc,a=r.returncode,r.stdout.decode('utf-8','replace')
    except subprocess.TimeoutExpired: rc,a=1,f'TROCKENLAUF: nach {grenze} s abgebrochen'
    g=[]
    for w,_,fs in os.walk(O):
        k=os.path.relpath(w,O).replace(os.sep,'/')
        if re.match(r'^[A-Z](/|$)',k): g+=[k[0]+':'+k[1:]+'/'+f for f in fs]
    return rc,a,sorted(g)
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8'); sys.path.insert(0,HIER); a=sys.argv[1:]; o={}
    while a and a[0] in('--schatten','--grenze'): o[a[0][2:]]=a[1] if a[0]=='--schatten' else float(a[1]); a=a[2:]
    if not a: print(__doc__); sys.exit(2)
    t=time.time(); rc,x,g=spiele(a[0],a[1:],**o); print(x.rstrip()); print(f'TROCKENLAUF: Rückgabe {rc} nach {time.time()-t:.1f} s, {len(g)} Dateien wären geschrieben oder gelöscht worden'); [print('  ',('löscht ' if p.endswith('.__weg__') else 'schreibt ')+p.replace('.__weg__','')) for p in g[:60]]; sys.exit(rc)
