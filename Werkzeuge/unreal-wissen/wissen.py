"""Wissen für 3D-Spiele in Unreal gezielt abrufen, ohne ganze Dateien zu lesen (für jeden KI-Agenten und jedes Projekt).
python -X utf8 wissen.py suche "Pflanzen schwarz in der Sonne" [--n 8]   passende Abschnitte: Kennung, Titel, Umfang, Kernsatz
python -X utf8 wissen.py zeig fehler:76 wolken:3                        nur diese Abschnitte im Wortlaut
python -X utf8 wissen.py themen                                         Inhaltsverzeichnis nach Themen
python -X utf8 wissen.py index                                          best-practices/gaming/unreal-wissen-index.md neu schreiben (macht der Lehrenwächter von selbst)
Quellen: bugs/gaming/unreal-engine.md und best-practices/gaming/{unreal,naturwelt,gebaeude,fab}-*.md. Neue Dateien und Abschnitte (##, ###) werden von selbst gefunden."""
import glob,math,os,re,sys,time
R=os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)),'../..')).replace('\\','/')+'/'; IDX=R+'best-practices/gaming/unreal-wissen-index.md'
THEMEN=[('Licht, Schatten, Schwarzes','schwarz|dunkel|licht|schatten|lumen|sonne|belicht|nacht|normale','Etwas ist zu dunkel, zu hell, schwarz oder wirft falsche Schatten'),
('Bildruhe: Flackern, Krisseln, Schlieren','flacker|flimmer|kriss|schlier|geister|taa|dlss|zwischenbild|pixel|kantengl|unscharf|weich','Bild flackert, rauscht, zieht nach oder ist unscharf'),
('Bildrate und Ruckler','fps|bildrate|leistung|ruck|tempo|langsam|teuer|budget|standbild|messfalle|messen|kosten','Mehr fps, Ruckler finden, richtig messen'),
('Pflanzen, Wald, Gras','pflanz|wald|baum|bäum|gras|rasen|laub|strauch|streu|moos|vegetation|nanite','Natur setzen, beleuchten, bewegen'),
('Boden, Fels, Landschaft','boden|landschaft|landscape|fels|stein|gelände|weg|kies|kachel|textur|matsch','Gelände, Wege, Bodenstoffe, Texturschärfe'),
('Wasser und Ufer','wasser|ufer|welle|see(?!le)|gischt|schaum|unterwasser|fluss','Seen, Bäche, Spiegelung, Unterwasser'),
('Himmel, Wolken, Wetter, Jahreszeit','himmel|wolke|wetter|regen|nebel|dunst|jahreszeit|gewitter|schnee','Wolken, Wetter, Tageszeiten'),
('Autos, Fahrrad, Boote, Physik','auto|fahr|rad\\b|fahrrad|reifen|boot|physik|kollision|stoß|hindernis|spiegel|zug|gleis','Fahrzeuge, Fahrgefühl, Zusammenstöße, Spiegel'),
('Menschen, Tiere, Animation','mensch|figur|metahuman|haar|kleid|tier|animation|skelett|bewegung','Figuren, Haare, Kleidung, Tiere'),
('Gebäude und Ortschaften','gebäude|haus|häuser|stadt|dorf|fenster|innenraum|straße','Häuser, Straßen, Innenräume'),
('Klang','klang|geräusch|ton\\b|audio|metasound|musik|stimme','Naturklänge, Motor, Schritte, Stimmen'),
('Einlesen, Bauen, Editor, Abstürze','import|einles|fbx|absturz|editor|bau\\b|bauen|python|mcp|cook|paket|crash|speicher|laden|streaming|world partition','Import, Skripte, Abstürze, Laden, Speicher'),
('Vorgehen, Prüfen, KI-Helfer','vorgehen|prüf|regel|reihenfolge|agent|helfer|lehre|foto|vergleich|realis|fahrplan','Reihenfolge, Abnahme, Realismus, Arbeit mit Helfern')]
def norm(s): return s.lower().replace('ß','ss')
def dateien(): return sorted({p.replace('\\','/') for m in ('bugs/gaming/unreal-engine.md','best-practices/gaming/unreal-*.md','best-practices/gaming/fps-*.md','best-practices/gaming/naturwelt-*.md','best-practices/gaming/gebaeude-*.md','best-practices/gaming/fab-*.md') for p in glob.glob(R+m) if 'kurzcheck' not in p and not p.endswith('unreal-wissen-index.md')})
def kurz(p): n=os.path.basename(p)[:-3]; return 'fehler' if '/bugs/' in p else re.sub(r'^(unreal|naturwelt)-','',n)
def abschnitte():
    A=[]
    for p in dateien():
        L=open(p,encoding='utf-8').read().split('\n'); K=[i for i,x in enumerate(L) if re.match(r'#{2,3} ',x)]; k=kurz(p)
        for n,i in enumerate(K,1):
            e=K[n] if n<len(K) else len(L); t=L[i].lstrip('# ').strip(); m=re.match(r'(\d+)\.\s*',t); txt='\n'.join(L[i:e]).strip()
            if len(txt)-len(t)<40: continue
            A.append(dict(id=f'{k}:{m[1] if k=="fehler" and m else n}',titel=t,von=i+1,bis=e,datei=p[len(R):],text=txt,kopf=L[0].lstrip('# ')))
    return A
def kern(a):
    z=[x for x in a['text'].split('\n')[1:] if x.strip()]; z=next((x for x in z if '**Symptom' in x),z[0] if z else ''); return re.sub(r'\s+',' ',re.sub(r'[*`]','',z))[:150]
def suche(frage,n=8):
    W=[w for w in re.findall(r'[\wäöü]{3,}',norm(frage)) if w not in ('der','die','das','und','ist','sind','mit','für','von','den','dem','ein','eine','einen','wie','was','auf','aus','bei','nicht','werden','wird','unreal','engine','spiel','welt')]; S=[w[:6] if len(w)>7 else w[:5] for w in W]; A=abschnitte(); N=len(A); T=[(norm(a['titel']),norm(a['text'])) for a in A]
    idf={s:math.log(1+N/(1+sum(s in x for _,x in T))) for s in S}; P=[]
    for a,(t,x) in zip(A,T):
        p=sum(idf[s]*((4 if s in t else 0)+(1+math.log(1+x.count(s)) if s in x else 0)) for s in S)*(.35+.65*sum(s in x for s in S)/max(1,len(S)))/(1+len(x)/9000)
        if p>0: P.append((p,a))
    return [a for _,a in sorted(P,key=lambda q:-q[0])[:n]]
def schreibe_index():
    A=abschnitte(); D={}
    for a in A: D.setdefault(a['datei'],[]).append(a)
    o=['# Wissensindex: 3D-Spiele in Unreal (von selbst erzeugt, nicht von Hand ändern)',f'Stand {time.strftime("%d.%m.%Y")}. {len(A)} Abschnitte in {len(D)} Dateien, zusammen rund {sum(len(a["text"]) for a in A)//3500} Tausend Token. **Die Sammlung nie ganz einlesen; hier genügen die ersten 30 Zeilen.**','','## So findest du etwas',' 1. Unten das Thema ansehen: Gibt es etwas zu deiner Aufgabe?',' 2. `python -X utf8 ~/proggs/Werkzeuge/unreal-wissen/wissen.py suche "Stichworte oder Symptom"` nennt die passenden Abschnitte mit Kernsatz.',' 3. `… wissen.py zeig fehler:76 wolken:3` gibt nur diese Abschnitte aus. Ohne Python: Datei mit den Zeilennummern unten gezielt lesen.','','## Themen','| Thema | Wann nachsehen | Bekannte Fehler (`fehler:Nummer`) | Dateien (Kennung vor dem Doppelpunkt) |','|---|---|---|---|']
    for n,m,w in THEMEN:
        f=[a['id'].split(':')[1] for a in A if a['id'].startswith('fehler:') and re.search(m,norm(a['titel']))]; d=[kurz(p) for p in D if '/bugs/' not in '/'+p and not p.startswith('bugs/') and re.search(m,norm(os.path.basename(p)+' '+D[p][0]['kopf']))]
        o.append(f'| **{n}** | {w} | {", ".join(f) or "–"} | {", ".join(d) or "–"} |')
    o+=['','## Dateien','| Kennung | Inhalt | Abschnitte | Tausend Token | Datei |','|---|---|---|---|---|']+[f'| {kurz(p)} | {q[0]["kopf"][:95].replace("|","/")} | {len(q)} | {sum(len(a["text"]) for a in q)/3500:.0f} | {p} |' for p,q in D.items()]
    o+=['','## Bekannte Fehler und ihre Lösung (bugs/gaming/unreal-engine.md)']+[f'- {a["id"].split(":")[1]} · {re.sub(r"^[0-9]+[.] *","",a["titel"])[:105]} (Z. {a["von"]}–{a["bis"]})' for a in A if a['id'].startswith('fehler:')]
    t='\n'.join(o)+'\n'; alt=open(IDX,encoding='utf-8').read() if os.path.exists(IDX) else ''
    if re.sub(r'Stand [\d.]+','',alt.replace('\r\n','\n'))!=re.sub(r'Stand [\d.]+','',t): open(IDX,'w',encoding='utf-8',newline='\n').write(t); return True
    return False
if __name__=='__main__':
    sys.stdout.reconfigure(encoding='utf-8'); b=sys.argv[1:] or ['themen']
    if b[0]=='suche':
        n=int(b[b.index('--n')+1]) if '--n' in b else 8
        for a in suche(' '.join(x for i,x in enumerate(b[1:]) if x!='--n' and (i==0 or b[i]!='--n')),n): print(f'{a["id"]:<34} {a["titel"][:110]} [{max(1,len(a["text"])//350)/10:.1f} Tsd. Token]\n    {kern(a)}')
    elif b[0]=='zeig':
        A={a['id']:a for a in abschnitte()}
        for i in b[1:]: print(f'=== {i} ({A[i]["datei"]}, Zeile {A[i]["von"]})\n{A[i]["text"][:9000]}\n' if i in A else f'{i}: gibt es nicht')
    elif b[0]=='index': print('Index neu geschrieben' if schreibe_index() else 'Index ist aktuell',os.path.getsize(IDX)//1000,'KB')
    else: schreibe_index(); t=open(IDX,encoding='utf-8').read(); print(t[t.index('## Themen'):t.index('## Dateien')])
