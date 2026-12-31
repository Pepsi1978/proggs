"""Lehrenwächter (Vorgabe des Besitzers, 31.12.2026): Ist zu jedem gelösten schwierigen Punkt die Lehre projektübergreifend festgehalten? Für jedes Unreal-Projekt gleich.
python -X utf8 lehrenwacht.py            prüft, schreibt Protokolle/LEHRENSTAND.md, nennt fehlende Lehren (läuft in jeder Startprüfung mit, also alle 20 min)
Quelle ist der Fahrplan des Projekts. Lehrpflichtig wird ein Punkt, sobald er dort als im Spiel geprüft gilt oder als GEMESSEN bzw. VERWORFEN eingetragen ist. Nach 30 min ohne Eintrag in Protokolle/LEHREN.md meldet der Wächter „LEHRE FEHLT“.
LEHREN.md, je Zeile: | Nummer | Datum | Ort im Wissens-Repo, zum Beispiel bugs/gaming/unreal-engine.md 76, 77 (oder „keine: Grund“) | Lehre in einem Satz |
Geprüft wird auch, ob die Datei und der Abschnitt wirklich da sind und ob alles hochgeladen ist.
Einstellung: lehren.json neben dieser Datei (fahrplan, protokolle, zwischenspeicher, wissen, nummer, fertig); ohne sie gelten die Pfade aus einstellungen.json und die Stufen der Fahrplan-Vorlage (ab Stufe 4 „im Spiel gesehen“)."""
import glob,json,os,re,subprocess,sys,time
W=os.path.dirname(os.path.abspath(__file__)).replace('\\','/')+'/'; C={}
if os.path.exists(W+'lehren.json'): C=json.load(open(W+'lehren.json',encoding='utf-8'))
else:
    try:
        import einstellungen; e_=einstellungen.E; C=dict(fahrplan=e_['wurzel']+'/FAHRPLAN.md',protokolle=e_['protokolle'],zwischenspeicher=e_['zwischenspeicher'])
    except (Exception,SystemExit): C={}
w_=os.path.dirname(W.rstrip('/')); P=C.get('protokolle',w_+'/Protokolle').rstrip('/')+'/'; Z=C.get('zwischenspeicher',w_+'/Zwischenspeicher').rstrip('/')+'/'; R=os.path.expanduser(C.get('wissen','~/proggs')).replace('\\','/').rstrip('/')+'/'
FAHRPLAN=C.get('fahrplan',w_+'/FAHRPLAN.md'); NUMMER=C.get('nummer',r'[A-Z]{0,3}\d+'); FERTIG=C.get('fertig',r'(?:^|[^\d.:])[456](?=$|[ ,;:(→])'); S=Z+'lehren_gesehen.json'; FRIST=30*60
def pflicht():
    r={}
    if not os.path.exists(FAHRPLAN): return r
    for x in open(FAHRPLAN,encoding='utf-8'):
        q=[y.strip() for y in x.strip().strip('|').split(' | ')] if x.startswith('| ') else []
        if len(q)>=3 and re.fullmatch(NUMMER,q[0]) and q[1].strip('| ') and (re.search(FERTIG,q[-1]) or re.search(r'GEMESSEN|VERWORFEN',q[-1])): r[q[0]]=re.sub(r'\s+',' ',q[1])[:90]
    return r
def lehren():
    r={}; f=[]
    if os.path.exists(P+'LEHREN.md'):
        for x in open(P+'LEHREN.md',encoding='utf-8'):
            m=re.match(r'\| ('+NUMMER+r'(?:, ?'+NUMMER+r')*) \| ([^|]*) \| ([^|]*) \| ([^|]*) \|',x)
            if not m: continue
            ort=m[3].strip(); gut=True
            if not ort.startswith('keine:'):
                for d,n in re.findall(r'((?:bugs|best-practices)/[\w/.-]+\.md)((?: ?,? ?\d+)*)',ort) or [('','')]:
                    p=R+d
                    if not d or not os.path.exists(p): gut=False; f.append(f'{m[1]}: Datei fehlt oder nicht genannt ({ort[:60]})'); continue
                    t=open(p,encoding='utf-8').read()
                    for k in re.findall(r'\d+',n):
                        if not re.search(rf'^## {k}\.',t,re.M): gut=False; f.append(f'{m[1]}: Abschnitt {k} fehlt in {d}')
            if gut: r.update({q.strip():ort for q in m[1].split(',')})
    return r,f
def hochgeladen():
    try:
        a=subprocess.run(['git','-C',R,'status','--porcelain','--','bugs','best-practices'],capture_output=True,text=True,encoding='utf-8',timeout=25).stdout.strip(); b=subprocess.run(['git','-C',R,'log','--oneline','origin/main..HEAD','--','bugs','best-practices'],capture_output=True,text=True,encoding='utf-8',timeout=25).stdout.strip()
        return ([f'{len(a.splitlines())} geänderte Datei(en) in bugs oder best-practices noch nicht committet'] if a else [])+([f'{len(b.splitlines())} Commit(s) mit Lehren noch nicht hochgeladen'] if b else [])
    except Exception as e: return [f'Git-Stand nicht lesbar: {e}']
def pruefe(git=True):
    n=time.time(); O=pflicht(); L,F=lehren()
    try: g=json.load(open(S,encoding='utf-8'))
    except (OSError,ValueError): g={k:0 for k in O}      # Bestand beim ersten Lauf: 0 = Altlast, wird von einer eigenen Kopie nachgeholt
    for k in O: g.setdefault(k,n)
    json.dump(g,open(S+'.neu','w',encoding='utf-8')); os.replace(S+'.neu',S)
    fehlt=[k for k in O if k not in L and g[k] and n-g[k]>=FRIST]; wartet=[k for k in O if k not in L and g[k] and n-g[k]<FRIST]; alt=[k for k in O if k not in L and not g[k]]
    if git:
        w=R+'Werkzeuge/unreal-wissen/wissen.py'      # Inhaltsverzeichnis des Wissens nachführen
        if os.path.exists(w): subprocess.run([sys.executable,'-X','utf8',w,'index'],capture_output=True,timeout=40)
        F+=hochgeladen()
    with open(P+'LEHRENSTAND.md','w',encoding='utf-8') as h: h.write(f'# LEHRENSTAND, {time.strftime("%d.%m.%Y, %H:%M")} Uhr (lehrenwacht.py)\nFestgehalten: {sum(k in L for k in O)} von {len(O)} gelösten oder gemessenen Punkten · fehlt: {len(fehlt)} · Frist läuft: {len(wartet)} · Altbestand ohne Eintrag: {len(alt)}\n'+''.join(f'- LEHRE FEHLT {k}: {O[k]}\n' for k in fehlt)+''.join(f'- {x}\n' for x in F)+(f'- Altbestand: {", ".join(alt)}\n' if alt else ''))
    return fehlt,F,wartet,alt,O,L
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8'); fehlt,F,wartet,alt,O,L=pruefe(); print(open(P+'LEHRENSTAND.md',encoding='utf-8').read()[:1500])
