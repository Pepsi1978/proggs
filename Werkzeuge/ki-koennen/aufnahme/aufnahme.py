"""Aufnahmeprüfung für neue KI-Helfer nach PRUEFPLAN.md. Projektfrei: Wie ein Modell gerufen wird, gibt der Aufrufer als Funktion mit.
frager(text, bilder) → (antwort, sekunden, vermerk); vermerk leer = gut, „grenze“ am Anfang = Anbieter nimmt gerade nichts an
pruefe(kennung, frager, ordner, …) → Ergebnis; bricht es ab, macht der nächste Aufruf mit demselben Ordner dort weiter (jede Antwort wird gespeichert)"""
import glob, importlib.util, json, os, random, re, sys, threading, time
from concurrent.futures import ThreadPoolExecutor
HIER = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/'; sys.path[:0] = [HIER, HIER + '..']; import ki_koennen as kk, rahmen
STUFEN = {1: 'leicht', 2: 'mittel', 3: 'schwer', 4: 'sehr schwer'}; GELOEST = .75; KURZ = ('kritisch', 'programm_klein', 'codepruefung', 'widerlegen', 'zeitablauf', 'rechnen', 'auswerten', 'text', 'anweisung')
NAMEN = {**kk.FAEHIGKEITEN, 'anweisung': 'Anweisungen genau befolgen', 'lang': 'Wichtiges in langen Texten finden'}


def kategorien(ordner=HIER):
    K = {}
    for p in sorted(glob.glob(ordner + 'aufgaben_*.py')): s = importlib.util.spec_from_file_location(os.path.basename(p)[:-3], p); m = importlib.util.module_from_spec(s); s.loader.exec_module(m); K.update(m.KATEGORIEN)
    return K


class Lauf:
    def __init__(s, frager, ordner, saat):
        s.frager, s.ordner, s.saat, s.schloss, s.rufe, s.zeiten, s.leer, s.strittig = frager, ordner.rstrip('/') + '/', saat, threading.Lock(), 0, [], 0, {}; os.makedirs(s.ordner, exist_ok=True); s.p = s.ordner + 'antworten.json'
        try: s.da = json.load(open(s.p, encoding='utf-8'))
        except (OSError, ValueError): s.da = {}
    def frage(s, name, aufgabe):
        """Antwort oder None, wenn der Anbieter dreimal nichts liefert: Das zählt nie als falsch"""
        if name in s.da: return s.da[name]
        lang = 0
        for v in range(3):
            a, z, w = s.frager(aufgabe['text'], aufgabe.get('bilder') or [])
            with s.schloss: s.rufe += 1
            if a.strip() and not w:
                with s.schloss:
                    s.da[name] = a; s.zeiten.append(z)
                    with open(s.p + '.neu', 'w', encoding='utf-8') as h: json.dump(s.da, h, ensure_ascii=False)
                    os.replace(s.p + '.neu', s.p)
                return a
            with s.schloss: s.leer += not w
            m = re.search(r'\((\d+) Zeichen gedacht', str(w)); lang += bool(m and int(m[1]) > 2000)
            if lang == 2:      # Prüfung W12: Zweimal lange nachgedacht und nichts geliefert ist ein Ergebnis des Modells, kein stummer Anbieter (raumdaten, sehr schwer, stand sonst bei allen auf „offen“)
                with s.schloss: s.da[name] = ''
                return ''
            if v < 2: time.sleep((20 if str(w).lower().startswith('grenze') else 2) * (v + 1) * PAUSE)
        return None
    def merke(s, f, stufe, nr, a, t, p, g):
        with s.schloss: s.strittig[f'{f}_{stufe}_{nr}'] = dict(faehigkeit=f, stufe=stufe, punkte=p, grund=g[:300], aufgabe=a['text'], antwort=t, muster=json.loads(json.dumps(a['loesung'], default=str)))
    def eine(s, f, K, stufe, nr):
        a = K.erzeuge(stufe, s.saat * 1000 + stufe * 100 + nr); t = s.frage(f'{f}_{stufe}_{nr}', a)
        if t is None: return None
        try:
            p, g = K.werte(a, t, rahmen)
            if 'NACHPRÜFEN' in str(g) or p < GELOEST and stufe >= 3: s.merke(f, stufe, nr, a, t, p, str(g))
        except Exception as e: return None if not hasattr(K, 'muster_gut') else (0., f'Bewertung gescheitert: {type(e).__name__}')
        return max(0., min(1., float(p))), str(g)[:160]
    def faehigkeit(s, f, K):
        """Beginn bei mittel. Gelöst → höher, nicht gelöst → zweite Aufgabe, bei zwei Fehlschlägen tiefer. Die höchste gelöste Stufe wird bestätigt (zwei von drei), ein Glückstreffer reicht nicht"""
        E = {x: [] for x in STUFEN}; stumm = False
        def ja(x): return sum(p >= GELOEST for p, _ in E[x])
        def stell(x, n):
            nonlocal stumm
            while len(E[x]) < n and not stumm:
                r = s.eine(f, K, x, len(E[x]))
                if r is None: stumm = True
                else: E[x].append(r)
                if len(E[x]) - ja(x) >= 2: break
        x = 2; oben = 0
        while 1 <= x <= 4 and not stumm:
            stell(x, 1)
            if E[x] and not ja(x): stell(x, 3)
            if ja(x) and ja(x) >= len(E[x]) - ja(x):
                oben = x
                if x == 4 or E[x + 1]: break
                x += 1
            else:
                if oben or x == 1: break
                x -= 1
        while oben and not stumm:      # bestätigen
            stell(oben, 3)
            if ja(oben) >= 2: break
            oben -= 1
        n = sum(map(len, E.values())); return dict(stufe=oben, geprueft=n, offen=stumm, je_stufe={k: [ja(k), len(v)] for k, v in E.items() if v}, gruende=[f'{STUFEN[k]}: {g}' for k, v in E.items() for p, g in v if p < GELOEST][:3])


PAUSE = 1.
def pruefe(kennung, frager, ordner, name=None, auswahl=None, plaetze=4, saat=None, bilder=False, K=None):
    K = K or kategorien(); W = [f for f in (auswahl or K) if f in K and (bilder or f != 'bilder')]; st = ordner.rstrip('/') + '/stand.json'
    try: saat = json.load(open(st))['saat']
    except (OSError, ValueError, KeyError): saat = saat or random.SystemRandom().randrange(1, 10 ** 6); os.makedirs(ordner, exist_ok=True); json.dump(dict(saat=saat, kennung=kennung), open(st, 'w'))
    L = Lauf(frager, ordner, saat); ab = time.time()
    with ThreadPoolExecutor(plaetze) as ex: R = dict(zip(W, ex.map(lambda f: L.faehigkeit(f, K[f]), W)))
    # [612] Auch die Musterlösung kann irren: Widerspricht ein Modell ihr auf einer Stufe, die es sonst beherrscht, oder löst es angeblich Unlösbares, prüft das ein starkes zweites Modell oder die Leitung nach
    N = {k: v for k, v in L.strittig.items() if 'NACHPRÜFEN' in v['grund'] or R[v['faehigkeit']]['stufe'] >= v['stufe'] - 1 >= 2}; json.dump(N, open(L.ordner + 'nachpruefen.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    z = sorted(L.zeiten); return dict(nachpruefen=sorted(N), kennung=kennung, name=name or kennung, datum=time.strftime('%d.%m.%Y'), faehigkeiten=R, rufe=L.rufe, leer=L.leer, sekunden=round(z[len(z) // 2], 1) if z else None, dauer_min=round((time.time() - ab) / 60, 1))


def start(stufe):
    """Startstufe in echter Arbeit (Skala 1 bis 5 der Datenbank): eine unter der Prüfung, denn Übungen fallen immer besser aus"""
    return max(1, min(2, stufe - 1)) if stufe else 0      # höchstens 2: gemessen am 02.01.2027 an 504 Antworten sind die Stufen 2, 3 und 4 gleich schwer (87, 87, 89 % gelöst), „sehr schwer“ sagt also nicht mehr als „mittel“. Höher kommt ein Modell nur durch echte Arbeit; sobald die Stufen trennen, wieder stufe - 1
def eintragen(r, eigenschaften=None):
    Z = [dict(modell=r['kennung'], faehigkeit=f, stufe=int(s), geprueft=n, gut=g, uebung=True, zuletzt=r['datum']) for f, e in r['faehigkeiten'].items() if f in kk.FAEHIGKEITEN for s, (g, n) in e['je_stufe'].items()]
    p = 'aufnahme-' + r['kennung']; d = kk.lies(); Z += [{k: v for k, v in m.items() if k != 'projekt'} for m in d['messwerte'] if m['projekt'] == p and m['faehigkeit'] not in r['faehigkeiten']]; alt = (d['modelle'].get(r['kennung'], {}).get('aufnahme') or {}).get('start') or {}      # Prüfung W09: eine Nachprüfung einzelner Fähigkeiten löschte sonst alle übrigen Ergebnisse
    return kk.setze(p, Z, {r['kennung']: dict(name=r['name'], aufnahme=dict(datum=r['datum'], start={**alt, **{f: start(e['stufe']) for f, e in r['faehigkeiten'].items() if not e['offen']}}), **(eigenschaften or {}))})
def nachgeprueft(r, schluessel, bestaetigt, K, ordner):
    """Urteil der Nachprüfung. Bestätigt: Das Modell hatte recht gegen die Musterlösung. Die Aufgabe zählt als gelöst, das Modell bekommt den Vermerk „besonders stark“, und die Aufgabenart muss berichtigt werden"""
    v = json.load(open(ordner.rstrip('/') + '/nachpruefen.json', encoding='utf-8'))[schluessel]; r['nachpruefen'] = [x for x in r['nachpruefen'] if x != schluessel]
    if bestaetigt: e = r['faehigkeiten'][v['faehigkeit']]; j = e['je_stufe'][v['stufe']]; j[0] += 1; e['stufe'] = max([e['stufe']] + [s for s, (g, n) in e['je_stufe'].items() if g >= 2 or g == n]); r.setdefault('besonders', []).append(f"{NAMEN.get(v['faehigkeit'], v['faehigkeit'])}, {STUFEN[v['stufe']]}: gegen die Musterlösung recht behalten")
    return r
def bericht(r):
    F = r['faehigkeiten']; w = lambda f: NAMEN.get(f, f); G = {k: sorted(w(f) for f, e in F.items() if b(e)) for k, b in (('Sofort einsetzbar', lambda e: not e['offen'] and e['stufe'] >= 3), ('Für leichtere Aufgaben', lambda e: not e['offen'] and e['stufe'] == 2), ('Nur sehr Leichtes', lambda e: not e['offen'] and e['stufe'] == 1), ('Lieber nicht', lambda e: not e['offen'] and not e['stufe']), ('Unklar, Anbieter antwortete nicht', lambda e: e['offen']))}
    o = [f"# Aufnahmeprüfung: {r['name']}", '', f"{r['datum']}, {r['rufe']} Anfragen in {r['dauer_min']} Minuten, eine Antwort dauert meist {r['sekunden']} Sekunden".replace('.', ',', 0) + (f", {r['leer']} leere Antworten" if r['leer'] else '') + '.', ''] + [f'- **{k}:** ' + ', '.join(v) for k, v in G.items() if v]
    o += [f'- **Besonders stark:** ' + '; '.join(r['besonders'])] if r.get('besonders') else []
    o += [f"- **Noch nachzuprüfen:** {len(r['nachpruefen'])} Antworten widersprechen der Musterlösung und könnten trotzdem stimmen."] if r.get('nachpruefen') else []
    o += ['', '| Fähigkeit | geschafft bis | beginnt in echter Arbeit auf Stufe | gelöst je Stufe | woran es scheiterte |', '|---|---|---|---|---|'] + [f"| {w(f)} | {STUFEN.get(e['stufe'], 'nichts')}{' (offen)' if e['offen'] else ''} | {start(e['stufe']) or '–'} | " + ', '.join(f'{STUFEN[int(s)]} {g}/{n}' for s, (g, n) in e['je_stufe'].items()) + f" | {(e['gruende'] or ['–'])[0]} |" for f, e in sorted(F.items(), key=lambda x: -x[1]['stufe'])]
    return '\n'.join(o + ['', 'Danach folgt die Probezeit: Die ersten 20 echten Aufgaben je Fähigkeit werden alle geprüft. Erst echte Arbeit entscheidet.']) + '\n'
