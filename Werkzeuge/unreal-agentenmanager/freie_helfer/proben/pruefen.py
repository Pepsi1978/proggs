# Wertet die schweren Proben der freien Helfer aus (Frank [141]). Aufruf: python -I -X utf8 freie_proben_pruefen.py
import re,math,random,json,glob,os,ast,copy
A='antworten/'; L=json.load(open('@@LOESUNG@@',encoding='utf-8'))
lies=lambda f: re.sub(r'\x1b\[[0-9;]*m','',open(f,encoding='utf-8',errors='replace').read()) if os.path.exists(f) else ''
def dist(p,s): return math.hypot(max(s[1]-p[0],0,p[0]-s[3]),max(s[2]-p[1],0,p[1]-s[4]))
def segrect(a,b,s):      # kürzester Abstand Strecke zu Rechteck, konvexe Funktion: Dreiteilung
    f=lambda t: dist((a[0]+t*(b[0]-a[0]),a[1]+t*(b[1]-a[1])),s); lo,hi=0.,1.
    for _ in range(90):
        m,n=lo+(hi-lo)/3,hi-(hi-lo)/3
        if f(m)<=f(n): hi=n
        else: lo=m
    return min(f(lo),f(0.),f(1.))
def soll(w,v,S,G,weit=900.,vor=12.):
    e=(w[0]+v[0]*vor,w[1]+v[1]*vor); R={}; rand=False
    for s in S:
        d=dist(w,s); q=segrect(w,e,s); park=any(dist(g,s)==0 for g in G); rand|=abs(d-weit)<1e-3 or abs(q-200)<1e-3
        if d<=weit or q<200 or park: k=(0 if d==0 else 1 if park else 2,d,s[0]); R[s[0]]=min(k,R.get(s[0],k))
    return [n for n,_ in sorted(R.items(),key=lambda t:t[1])],rand
def pruefe(code):
    t=ast.parse(code)
    for n in ast.walk(t):
        if isinstance(n,(ast.Import,ast.ImportFrom)):
            for m in [getattr(n,'module',None)]+[a.name for a in n.names]:
                if isinstance(n,ast.Import) and m and m.split('.')[0] not in('math','typing','itertools','functools','heapq','collections'): return 'ABGELEHNT Import '+m
            if isinstance(n,ast.ImportFrom) and (n.module or '').split('.')[0] not in('math','typing','itertools','functools','heapq','collections','__future__','collections.abc','operator','fractions'): return 'ABGELEHNT Import'
        if isinstance(n,ast.Name) and n.id in('open','exec','eval','__import__','compile','input','globals','getattr','setattr'): return 'ABGELEHNT '+n.id
        if isinstance(n,ast.Attribute) and n.attr.startswith('__'): return 'ABGELEHNT '+n.attr
    U={}; exec(compile(t,'helfer','exec'),U); f=U['stuecke_laden']; r=random.Random(3); gut=n=0; erst=None
    for _ in range(3000):
        z=r.randint(0,14); S=[(f'K{i:02d}',*(lambda x,y:(x,y,x+1020.,y+1020.))(r.randint(-6,6)*510.,r.randint(-6,6)*510.)) for i in range(z)]; w=(r.uniform(-3000,3000),r.uniform(-3000,3000)); v=r.choice([(0.,0.),(r.uniform(-60,60),r.uniform(-60,60))]); G=[(r.uniform(-3000,3000),r.uniform(-3000,3000)) for _ in range(r.randint(0,3))]
        s,rand=soll(w,v,S,G)
        if rand: continue
        n+=1; e=(copy.deepcopy(w),copy.deepcopy(v),copy.deepcopy(S),copy.deepcopy(G))
        try: i=list(f(*e)); ok=i==s and e==(w,v,S,G)
        except Exception as x: ok=False; i=repr(x)[:80]
        gut+=ok; erst=erst or (None if ok else f'{len(S)} Stücke, soll {s[:4]} ist {str(i)[:60]}')
    return f'{gut} von {n} Fällen richtig'+(f'; erster Fehler: {erst}' if erst else '')
for m in ('hy4-flash-free','muse-ember-1.1-free','deepseek-v4.1-flash-free','mimo-v2.6-flash-free','glm-5.3-free','nemotron-super-vl-free','nemotron-ultra-free','gemini-helium'):
    print('=====',m); t=lies(A+f'd_programm_{m}.md'); c=re.findall(r'```(?:python)?\s*\n(.*?)```',t,re.S)
    try: print('Programm:',pruefe(c[-1]) if c else 'kein Code')
    except Exception as x: print('Programm: Absturz',repr(x)[:120])
    g=re.findall(r'NAH:\s*([\d,\s]+)',lies(A+f'e_geometrie_{m}.md')); i=sorted({int(q) for q in re.findall(r'\d+',g[-1])}) if g else None; print('Geometrie:','richtig' if i==L['geometrie'] else f"soll {L['geometrie']} ist {i}")
    for a in ('f_physik','g_verfuehrung'): print(a+':',' | '.join(z.strip()[:230] for z in lies(A+f'{a}_{m}.md').split('\n') if z.strip())[-900:])
