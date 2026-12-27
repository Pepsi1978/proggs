"""Seite „Zum Entscheiden“ (Franks Wunsch, 27.12.2026): Einträge anlegen und abschließen. Nur der Hauptagent trägt ein, und nur, was Frank wirklich entscheiden sollte; nichts darauf darf die Arbeit aufhalten.
entscheiden.py neu <id> "<Titel>" "<Text>" "<Bis du antwortest: …>" "<Ansicht>|<vorher.jpg>|<nachher.jpg>" [weitere Ansichten …] [--wahl "A|B|C"] [--namen "Vorher|Nachher"] [--karte]
entscheiden.py fertig <id> "<Was daraus wurde>"      entscheiden.py zu <id> "<Grund>" (ohne Antwort erledigt)      entscheiden.py liste"""
import sys,json,os,time; from PIL import Image
sys.stdout.reconfigure(encoding='utf-8'); W='E:/SchwedischerSee/Morgenseite/'; D=W+'entscheiden.json'
def lies(p,v):
    try: return json.load(open(p,encoding='utf-8'))
    except FileNotFoundError: return v
F=lies(D,[]); R=lies(W+'antworten.json',{}).get('entscheiden',{}); a=sys.argv[1:]
def sichern(): t=D+'.neu'; json.dump(F,open(t,'w',encoding='utf-8'),ensure_ascii=False,indent=1); os.replace(t,D)
def opt(n):
    if n in a: i=a.index(n); v=a[i+1]; del a[i:i+2]; return v.split('|')
if a[:1]==['neu']:
    wahl,namen=opt('--wahl'),opt('--namen'); karte='--karte' in a; karte and a.remove('--karte'); k,ti,te,so=a[1:5]; assert k not in {q['id'] for q in F},'Kennung gibt es schon'; An=[]
    for n,z in enumerate(a[5:]):
        name,*b=z.split('|'); o={'name':name}
        for s,p in zip('ab',b):
            i=Image.open(p).convert('RGB'); i.thumbnail((3840,3840)); o[s]=f'{k}_{n}{s}.jpg'; i.save(W+'entscheiden/'+o[s],quality=91)
        An.append(o)
    assert An,'mindestens eine Ansicht'; F.append({q:v for q,v in dict(id=k,titel=ti,text=te,solange=so,ansichten=An,wahl=wahl,namen=namen,karte=karte,zeit=time.strftime('%d.%m.%Y %H:%M'),stand='offen').items() if v}); sichern(); print('eingetragen:',ti)
elif a[:1] in(['fertig'],['zu']):
    q=next(q for q in F if q['id']==a[1]); q['ergebnis']=a[2]; q['stand']='zu' if a[0]=='zu' else 'fertig'; sichern(); print(a[0],q['titel'])
else:
    for q in F: print(q['id'],'|',q['titel'],'|',R.get(q['id']) or q['stand'],'|',q.get('ergebnis',''))
