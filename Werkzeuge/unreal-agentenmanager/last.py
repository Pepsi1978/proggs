"""Nur passive Stichproben. Kein Start oder Stopp eines Messobjekts, keine Kommandozeilen im Protokoll."""
from pathlib import Path
import argparse, datetime as dt, json, os, time
from prozesse import bild
from paket import paket


def stichprobe(e,namen):
    t,l,u=bild()
    wurzel=e['wurzel'].replace('\\','/').lower().rstrip('/')+'/'
    lauf=('/'+wurzel[0]+wurzel[2:],wurzel)
    daten=[]
    for q in l:
        pfad=q.pop('pfad')
        n=Path(pfad).name
        if n not in namen: continue
        art='relativ' if '/' not in pfad else 'projekt' if pfad.casefold().startswith(lauf) else 'fremd'
        if art!='fremd': daten.append(dict(q,datei=n,pfadart=art))
    return dict(zeit=t,daten=daten,unklar=len(u))


def gruppen(plan):
    return {Path(n).name:n for d in plan.values() for n in d if n.endswith(('.py','.pyw','.sh','.ps1'))}


def statistik(bilder):
    if len(bilder)<2 or any(a['zeit']>=b['zeit'] for a,b in zip(bilder,bilder[1:])):
        raise ValueError('Mindestens zwei aufsteigende Messpunkte erforderlich')
    von=bilder[0]['zeit']
    bis=bilder[-1]['zeit']
    laeufe={}
    for x in bilder:
        for p in x['daten']:
            k=(p['datei'],p['pid'],p['start'])
            laeufe.setdefault(k,[]).append((x['zeit'],p))
    werte={}
    for (name,pid,ab),l in laeufe.items():
        t,q=l[0]
        u,r=l[-1]
        z=werte.setdefault(name,dict(starts=0,prozesse=0,zeit=0,relativ=False,voll=True,lang=0))
        z['relativ']|=r['pfadart']=='relativ'
        z['starts']+=int(von<ab<=bis)
        z['zeit']+=max(0,r['cpu']-(0 if ab>von else q['cpu']))
        z['voll']&=(t==von or ab>von) and u==bis
        z['prozesse']+=1
        if u==bis and bis>ab:
            z['lang']+=r['cpu']*3600/(bis-ab)
    return (bis-von)/3600,werte


def tabelle(bilder,namen):
    h,w=statistik(bilder)
    zeit=lambda t:dt.datetime.fromtimestamp(t).astimezone().strftime('%d.%m.%Y %H:%M:%S %z')
    zahl=lambda a:f'{a:.3f}'.replace('.',',')
    yield f"Vom {zeit(bilder[0]['zeit'])} bis {zeit(bilder[-1]['zeit'])} liegen {len(bilder)} Windows-Stichproben vor. Das sind {h*60:.1f} Minuten. In {sum(bool(x['unklar']) for x in bilder)} Stichproben waren einzelne Prozesse nicht lesbar."
    yield ''
    yield '| Werkzeug | CPU-s im Intervall | CPU-s/h normiert | Starts erfasst | Starts/h normiert | CPU-s/h seit Start | Zuordnung |'
    yield '|---|---:|---:|---:|---:|---:|---|'
    for name,pfad in sorted(namen.items(),key=lambda d:d[1]):
        z=w.get(name)
        if z:
            hinweis=('relativ, unsicher' if z['relativ'] else 'Projektpfad')+('' if z['voll'] else ', Teilzeit')
            if z['prozesse']>1: hinweis+=f", {z['prozesse']} Prozesse"
            yield f"| {pfad} | {zahl(z['zeit'])} | {zahl(z['zeit']/h)} | {z['starts']} | {zahl(z['starts']/h)} | {zahl(z['lang']) if z['voll'] else '–'} | {hinweis} |"
        else:
            wo={'rechnerwacht.py':'in Helferwacht','videoprotokoll.py':'in F10','hier.py':'in F9',
                '04_leere_karte.py':'im Editor','98_beenden.py':'im Editor','99_sichern.py':'im Editor'}.get(name,'nicht beobachtet')
            yield f'| {pfad} | – | – | – | – | – | {wo} |'


if __name__=='__main__':
    a=argparse.ArgumentParser(description=__doc__)
    a.add_argument('profil',type=Path)
    a.add_argument('datei',type=Path)
    a.add_argument('--dauer',type=float,help='Optional in Sekunden messen. Ohne Angabe nur vorhandene Werte lesen.')
    a.add_argument('--takt',type=float,default=2)
    x=a.parse_args()
    e=json.loads(x.profil.read_text(encoding='utf-8-sig'))
    namen=gruppen(paket(e))
    if x.dauer is not None:
        if not (0<x.dauer and .2<=x.takt<=x.dauer): a.error('Ungültiger Takt oder Zeitraum')
        stop=time.monotonic()+x.dauer
        with x.datei.open('x',encoding='utf-8') as f:
            while True:
                print(json.dumps(stichprobe(e,namen)),file=f,flush=True)
                rest=stop-time.monotonic()
                if rest<=0:break
                time.sleep(min(x.takt,rest))
    print('\n'.join(tabelle([json.loads(z) for z in x.datei.read_text(encoding='utf-8').splitlines()],namen)))

