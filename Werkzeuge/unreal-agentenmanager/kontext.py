"""Wie voll ist der Kontext dieser Claude-Sitzung? python -X utf8 kontext.py [Protokoll.jsonl]. Liest nur Zahlen (Token je Antwort, Komprimierungen) aus dem Sitzungsprotokoll, keinen Inhalt.
Ab 85 %: UEBERGABE.md nachführen. Nach einer Komprimierung: UEBERGABE.md, die letzten 60 Zeilen von ENTSCHEIDUNGEN.md und das Ende von der Aufgabenliste lesen."""
import sys,json,re,datetime as dt
from kontextwacht import sitzung
P=sys.argv[1] if len(sys.argv)>1 else sitzung()
if not P: sys.exit('Keine aktive Projektsitzung')
K=[]; letzte=None; erste=None; spitze=0; sp=[]
for z in open(P,'rb'):
    try:
        d=json.loads(z)
    except ValueError:
        continue
    if not isinstance(d,dict) or d.get('isSidechain'): continue
    if erste is None: erste=d.get('timestamp')
    if d.get('subtype')=='compact_boundary':
        K.append((d.get('timestamp'),d.get('compactMetadata') or {}))
        sp.append(spitze)
        spitze=0
        letzte=None
    elif isinstance(d.get('message'),dict):
        u=(d.get('message') or {}).get('usage') or {}; n=u.get('input_tokens',0)+u.get('cache_read_input_tokens',0)+u.get('cache_creation_input_tokens',0)
        if n>1000: letzte=(d.get('timestamp'),n+u.get('output_tokens',0),(d.get('message') or {}).get('model')); spitze=max(spitze,n)
o=lambda t:(dt.datetime.fromisoformat(t.replace('Z','+00:00')).astimezone()).strftime('%d.%m. %H:%M') if t else '?'
g=[m.get('preTokens') or s for (_,m),s in zip(K,sp)]; grenze=int(sorted(g)[len(g)//2]) if g else None
print('Sitzung seit',o(erste),'|',len(K),'Komprimierungen, zuletzt',[o(t) for t,_ in K[-4:]]); print('Füllung bei den Komprimierungen (Token):',g)
if letzte is None: sys.exit('Noch kein Zählerstand seit der letzten Komprimierung')
print(f'JETZT {letzte[1]:,} Token um {o(letzte[0])}'.replace(',','.')+(f' = {100*letzte[1]/grenze:.0f} % bis zur nächsten Komprimierung (bei rund {grenze:,})'.replace(',','.') if grenze else '')+f' | {letzte[2]}')
sys.exit(2 if grenze and letzte[1]>.85*grenze else 0)
