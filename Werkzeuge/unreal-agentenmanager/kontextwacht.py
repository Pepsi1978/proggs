"""Kontextwächter: prüft jede Minute, wie voll das Claude-Gespräch ist, und sorgt dafür, dass vor jeder Komprimierung eine Übergabe da ist. Übersteht Neustarts, wenn alles_starten.ps1 im Windows-Autostart steht.
python -X utf8 kontextwacht.py dauer | einmal [Prozent zum Testen]
Ab 80 %: schreibt jede Minute SELBST NOTSTAND.md (letzte Wortwechsel, Protokollende, Helfer, Rechner). Bei 80, 90 und 95 % Alarm „WACHT: KONTEXT …“ über mithoeren.py, alle 5 min wieder, bis die Übergabedatei (einstellungen.json, „uebergabe“) danach neu geschrieben ist.
Liest das Sitzungsprotokoll nur auf diesem Rechner. NOTSTAND.md enthält Gesprächstext: nie in ein öffentliches Repo."""
import sys,json,os,glob,time,re,shutil
from wachhilfe import atomar, sperren, einmal as einzelinstanz, ende as rest, alarm_zeile
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); from einstellungen import E,PROTOKOLLE,Z,hier
W=E['uebergabe']; ST=Z+'kontextwacht.json'; NOT=PROTOKOLLE+'NOTSTAND.md'; GEHEIM=re.compile(r'passwor|kennwor|api.?key|sk-ant|token=|secret',re.I)
def ende(p,n=6_000_000):
    return rest(p,n).encode('utf-8').splitlines()
def sitzung():      # die Sitzung DIESES Projekts: zuerst die in unreal_projekte.json eingetragene, sonst die, die den Projektordner am häufigsten nennt (andere Sitzungen erwähnen ihn oft nur nebenbei)
    L=[p for p in sorted(glob.glob(E['claude']['verlaeufe']+'*.jsonl'),key=os.path.getmtime,reverse=True)[:8] if time.time()-os.path.getmtime(p)<86400]
    try: fest=set(json.load(open(hier+'unreal_projekte.json',encoding='utf-8')).get('sitzungen',[]))
    except Exception: fest=set()
    for p in L:
        if os.path.basename(p)[:-6] in fest: return p
    if not E['claude']['nur_sitzungen_mit_projekt']: return L[0] if L else None
    if E['claude'].get('suchwort'):
        wort=E['claude']['suchwort'].lower().encode()
        N=[(b'\n'.join(ende(p,1_500_000)).lower().count(wort),p) for p in L]
        return max((q for q in N if q[0]>=E['claude']['treffer']),default=(0,None))[1]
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
        try:
            d=json.loads(z)
        except ValueError:
            continue
        if not isinstance(d,dict) or d.get('isSidechain'):
            continue
        if d.get('subtype')=='compact_boundary':
            n=0
            meta=d.get('compactMetadata') or {}
            q=meta.get('preTokens') or 0
            if meta.get('trigger')=='auto' and isinstance(q,int) and q>100000:
                G=grenzen()
                if G.get(os.path.basename(p)) != q:
                    G[os.path.basename(p)]=q
                    atomar(Z+'kontextgrenzen.json',json.dumps(G))
            continue
        if not isinstance(d.get('message'),dict):
            continue
        m=d.get('message') or {}; u=m.get('usage') or {}; k=u.get('input_tokens',0)+u.get('cache_read_input_tokens',0)+u.get('cache_creation_input_tokens',0)
        if k>1000: n=k+u.get('output_tokens',0)
        c=m.get('content'); x=c if isinstance(c,str) else '\n'.join(q.get('text','') for q in c or [] if isinstance(q,dict) and q.get('type')=='text')
        if x.strip() and not x.lstrip().startswith(('<system-reminder>','<task-notification>','[SYSTEM NOTIFICATION')) and 'Regelprüfung alle 20' not in x[:60]: t.append((d.get('timestamp','')[11:16],m.get('role'),'\n'.join(q for q in x.split('\n') if not GEHEIM.search(q))[:1500]))
    return n,t[-14:]
def datei(p,a=None,n=60):
    try:
        if a=='kopf':
            with open(p,encoding='utf-8',errors='replace') as f:
                l=f.read(131072).splitlines()
        else:
            l=rest(p,131072).splitlines()
        return '\n'.join(q[:600] for q in (l[:n] if a=='kopf' else l[-n:]))
    except OSError: return 'fehlt'
def zeitstand(p):
    return time.strftime('%d.%m. %H:%M',time.localtime(os.path.getmtime(p))) if os.path.exists(p) else 'fehlt'


def notstand(pr,t):
    pro=max(glob.glob(PROTOKOLLE+E.get('protokollmuster','*.md')),key=lambda p:0 if os.path.basename(p) in('NOTSTAND.md','AGENTENSTAND.md','RECHNERSTAND.md','STARTPRUEFUNG.md','KONTINGENTSTAND.md') else os.path.getmtime(p),default=''); lauf=sorted(glob.glob(E['laufprotokolle']),key=os.path.getmtime)[-2:] if E['laufprotokolle'] else []; st=time.strftime('%d.%m. %H:%M',time.localtime(os.path.getmtime(W))) if os.path.exists(W) else 'nie'
    a=f'# NOTSTAND (von selbst geschrieben, {time.strftime("%d.%m.%Y, %H:%M:%S")} Uhr, Kontext {pr:.0f} %)\nSicherheitsnetz von kontextwacht.py. Zuerst {os.path.basename(W)} lesen (zuletzt geändert {st}); was dort fehlt, steht hier.\n\n## Letzte Wortwechsel (Zeiten in UTC)\n'+'\n\n'.join(f'**{z} {"Nutzer/System" if r=="user" else "Claude"}:** {x}' for z,r,x in t)+f'\n\n## Ende des Protokolls {os.path.basename(pro)}\n'+datei(pro,n=25)+''.join(f'\n\n## Lauf {os.path.basename(q)}\n'+datei(q,n=6) for q in lauf)+'\n\n## Helfer\n'+datei(PROTOKOLLE+'AGENTENSTAND.md','kopf',45)+'\n\n## Rechner\n'+datei(PROTOKOLLE+'RECHNERSTAND.md','kopf',14)
    atomar(NOT,a)
def alarm(tx): alarm_zeile(Z+'helferwacht_alarm.jsonl', dict(zeit=time.strftime('%d.%m. %H:%M:%S'),art='KONTEXT',name='Hauptsitzung',helfer='Kontextwächter',text=tx))
def puls(text):
    if 'dauer' in sys.argv:
        atomar(Z+'kontextwacht_lebt.txt',text)


def einmal(test=None):
    with sperren(ST, 5):
        return runde(test)


def runde(test):
    try: s=json.load(open(ST,encoding='utf-8'))
    except Exception: s={}
    p=sitzung()
    if not p:
        puls('keine Sitzung gefunden')
        return 'keine Sitzung gefunden'
    n,t=lies(p); g=float(grenzen().get(os.path.basename(p)) or E['kontextgrenze'])
    if g<=0:
        raise ValueError('Ungültige Kontextgrenze')
    pr=test if test is not None else 100*n/g
    if test is not None:
        return f'Test Kontext {pr:.0f} % ({n} Token)'
    j=time.time()
    if not isinstance(s,dict) or not isinstance(s.get('seit'),dict):
        s={}
    if n<=0:
        m=f'{time.strftime("%d.%m. %H:%M:%S")} Warte auf ersten Zählerstand (Übergabe unverändert)'
        puls(m)
        return m
    if pr<70 and s.get('seit') and os.path.exists(NOT):      # nach der Komprimierung: letzten Notstand aufheben
        os.makedirs(PROTOKOLLE+'notstand',exist_ok=True); shutil.copy2(NOT,PROTOKOLLE+'notstand/NOTSTAND_'+time.strftime('%Y-%m-%d_%H%M')+'.md')
    if pr<70 or s.get('sitzung')!=os.path.basename(p): s=dict(sitzung=os.path.basename(p),seit={})
    if pr>=80: notstand(pr,t)
    stufe=max((q for q in(80,90,95) if pr>=q),default=0)
    for q in(80,90,95):
        if pr>=q: s['seit'].setdefault(str(q),j)
    offen=bool(stufe) and (os.path.getmtime(W) if os.path.exists(W) else 0)<s['seit'][str(stufe)]
    if offen and j-s.get('alarm',0)>300 and not test: alarm(f'{pr:.0f} % voll, {os.path.basename(W)} seit der Schwelle nicht geschrieben: JETZT vollständige Übergabe schreiben (NOTSTAND.md ist als Netz da)'); s['alarm']=j
    atomar(ST,json.dumps(s)); m=f'{time.strftime("%d.%m. %H:%M:%S")} Kontext {pr:.0f} % ({n} Token) Übergabe {"FEHLT" if offen else "in Ordnung"}'; puls(m); return m
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    if 'dauer' in sys.argv:
        schutz=einzelinstanz(Z+'kontextwacht_lebt.txt')
        while True:
            try: einmal()
            except Exception as e:
                puls(f'FEHLER {e!r}'[:200])
                print(time.strftime('%d.%m. %H:%M:%S'),type(e).__name__,e,flush=True)
            time.sleep(60)
    else: print(einmal(float(sys.argv[2]) if len(sys.argv)>2 else None))
