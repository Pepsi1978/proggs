"""Kontextwächter: prüft jede Minute, wie voll das Claude-Gespräch ist, und sorgt dafür, dass vor jeder Komprimierung eine Übergabe da ist. Übersteht Neustarts, wenn alles_starten.ps1 im Windows-Autostart steht.
python -X utf8 kontextwacht.py dauer | einmal [Prozent zum Testen]
Ab 80 %: schreibt jede Minute SELBST NOTSTAND.md (letzte Wortwechsel, Protokollende, Helfer, Rechner). Bei 80, 90 und 95 % Alarm „WACHT: KONTEXT …“ über mithoeren.py, alle 5 min wieder, bis die Übergabedatei (einstellungen.json, „uebergabe“) danach neu geschrieben ist.
Liest das Sitzungsprotokoll nur auf diesem Rechner. NOTSTAND.md enthält Gesprächstext: nie in ein öffentliches Repo."""
import sys,json,os,glob,time,re,shutil
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); from einstellungen import E,PROTOKOLLE,Z,hier
W=E['uebergabe']; ST=Z+'kontextwacht.json'; NOT=PROTOKOLLE+'NOTSTAND.md'; GEHEIM=re.compile(r'passwor|kennwor|api.?key|sk-ant|token=|secret',re.I)
def ende(p,n=6_000_000):
    with open(p,'rb') as f: f.seek(max(0,os.path.getsize(p)-n)); return f.read().split(b'\n')[1:]
def sitzung():      # die Sitzung DIESES Projekts: zuerst die in unreal_projekte.json eingetragene, sonst die, die den Projektordner am häufigsten nennt (andere Sitzungen erwähnen ihn oft nur nebenbei)
    L=[p for p in sorted(glob.glob(E['claude']['verlaeufe']+'*.jsonl'),key=os.path.getmtime,reverse=True)[:8] if time.time()-os.path.getmtime(p)<86400]
    try: fest=set(json.load(open(hier+'unreal_projekte.json',encoding='utf-8')).get('sitzungen',[]))
    except Exception: fest=set()
    for p in L:
        if os.path.basename(p)[:-6] in fest: return p
    if not E['claude']['nur_sitzungen_mit_projekt']: return L[0] if L else None
    n=E['wurzel'].rstrip('/'); arten=[a.lower().encode() for a in {n,n.replace('/','\\\\'),'/'+n[0].lower()+n[2:]}]
    N=[]
    for p in L:
        b=b'\n'.join(ende(p,1_500_000)).lower(); N.append((sum(b.count(a) for a in arten),p))
    N=[q for q in N if q[0]>=30]
    return max(N)[1] if N else None
def grenzen():
    try: return json.load(open(Z+'kontextgrenzen.json',encoding='utf-8'))
    except Exception: return {}
def lies(p):
    n=0; t=[]
    for z in ende(p):
        if b'"isSidechain":true' in z: continue
        if b'"subtype":"compact_boundary"' in z:
            n=0; q=re.search(rb'"trigger":"auto".*?"preTokens":(\d+)|"preTokens":(\d+).*?"trigger":"auto"',z); q=int(q.group(1) or q.group(2)) if q else 0
            if q>100000: G=grenzen(); G[os.path.basename(p)]=q; json.dump(G,open(Z+'kontextgrenzen.json','w',encoding='utf-8'))      # Grenze DIESER Sitzung aus ihrer letzten Komprimierung lernen
            continue
        if b'"message"' not in z: continue
        try: d=json.loads(z)
        except Exception: continue
        m=d.get('message') or {}; u=m.get('usage') or {}; k=u.get('input_tokens',0)+u.get('cache_read_input_tokens',0)+u.get('cache_creation_input_tokens',0)
        if k>1000: n=k+u.get('output_tokens',0)
        c=m.get('content'); x=c if isinstance(c,str) else '\n'.join(q.get('text','') for q in c or [] if isinstance(q,dict) and q.get('type')=='text')
        if x.strip() and not x.lstrip().startswith(('<system-reminder>','<task-notification>','[SYSTEM NOTIFICATION')) and 'Regelprüfung alle 20' not in x[:60]: t.append((d.get('timestamp','')[11:16],m.get('role'),'\n'.join(q for q in x.split('\n') if not GEHEIM.search(q))[:1500]))
    return n,t[-14:]
def datei(p,a=None,n=60):
    try: l=open(p,encoding='utf-8',errors='replace').read().split('\n'); return '\n'.join(q[:600] for q in (l[:n] if a=='kopf' else l[-n:]))
    except OSError: return 'fehlt'
def notstand(pr,t):
    pro=max(glob.glob(PROTOKOLLE+'*.md'),key=lambda p:0 if os.path.basename(p) in('NOTSTAND.md','AGENTENSTAND.md','RECHNERSTAND.md','STARTPRUEFUNG.md') else os.path.getmtime(p),default=''); lauf=sorted(glob.glob(E['laufprotokolle']),key=os.path.getmtime)[-2:] if E['laufprotokolle'] else []; st=time.strftime('%d.%m. %H:%M',time.localtime(os.path.getmtime(W))) if os.path.exists(W) else 'nie'
    a=f'# NOTSTAND (von selbst geschrieben, {time.strftime("%d.%m.%Y, %H:%M:%S")} Uhr, Kontext {pr:.0f} %)\nSicherheitsnetz von kontextwacht.py. Zuerst {os.path.basename(W)} lesen (zuletzt geändert {st}); was dort fehlt, steht hier.\n\n## Letzte Wortwechsel (Zeiten in UTC)\n'+'\n\n'.join(f'**{z} {"Nutzer/System" if r=="user" else "Claude"}:** {x}' for z,r,x in t)+f'\n\n## Ende des Protokolls {os.path.basename(pro)}\n'+datei(pro,n=25)+''.join(f'\n\n## Lauf {os.path.basename(q)}\n'+datei(q,n=6) for q in lauf)+'\n\n## Helfer\n'+datei(PROTOKOLLE+'AGENTENSTAND.md','kopf',45)+'\n\n## Rechner\n'+datei(PROTOKOLLE+'RECHNERSTAND.md','kopf',14)
    open(NOT+'.neu','w',encoding='utf-8',newline='\n').write(a); os.replace(NOT+'.neu',NOT)
def alarm(tx): open(Z+'helferwacht_alarm.jsonl','a',encoding='utf-8').write(json.dumps(dict(zeit=time.strftime('%d.%m. %H:%M:%S'),art='KONTEXT',name='Hauptsitzung',helfer='Kontextwächter',text=tx),ensure_ascii=False)+'\n')
def einmal(test=None):
    try: s=json.load(open(ST,encoding='utf-8'))
    except Exception: s={}
    p=sitzung()
    if not p: return 'keine Sitzung gefunden'
    n,t=lies(p); g=float(grenzen().get(os.path.basename(p)) or E['kontextgrenze']); pr=test or 100*n/g; j=time.time()
    if pr<70 and s.get('seit') and os.path.exists(NOT):      # nach der Komprimierung: letzten Notstand aufheben
        os.makedirs(PROTOKOLLE+'notstand',exist_ok=True); shutil.copy2(NOT,PROTOKOLLE+'notstand/NOTSTAND_'+time.strftime('%Y-%m-%d_%H%M')+'.md')
    if pr<70 or s.get('sitzung')!=os.path.basename(p): s=dict(sitzung=os.path.basename(p),seit={})
    if pr>=80: notstand(pr,t)
    stufe=max((q for q in(80,90,95) if pr>=q),default=0)
    for q in(80,90,95):
        if pr>=q: s['seit'].setdefault(str(q),j)
    offen=bool(stufe) and (os.path.getmtime(W) if os.path.exists(W) else 0)<s['seit'][str(stufe)]
    if offen and j-s.get('alarm',0)>300 and not test: alarm(f'{pr:.0f} % voll, {os.path.basename(W)} seit der Schwelle nicht neu geschrieben: JETZT vollständige Übergabe schreiben (NOTSTAND.md ist als Netz da)'); s['alarm']=j
    json.dump(s,open(ST,'w',encoding='utf-8')); m=f'{time.strftime("%d.%m. %H:%M:%S")} Kontext {pr:.0f} % ({n} Token) Übergabe {"FEHLT" if offen else "in Ordnung"}'; open(Z+'kontextwacht_lebt.txt','w',encoding='utf-8').write(m); return m
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    if 'dauer' in sys.argv:
        while True:
            try: einmal()
            except Exception as e: print(time.strftime('%d.%m. %H:%M:%S'),type(e).__name__,e,flush=True)
            time.sleep(60)
    else: print(einmal(float(sys.argv[2]) if len(sys.argv)>2 else None))
