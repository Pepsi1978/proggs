# frei_eignung.py: Eignungstest für kostenlose Modelle, neun Aufgaben mit fester Lösung, nur erfundene Inhalte (darf auch an Anbieter, die Daten sammeln).
#   python -X utf8 frei_eignung.py lauf or:<modell> nv:<modell> …   fragt ab, was noch fehlt (Antworten in <FREI_ORDNER>/eignung/antw)   ·   tafel   wertet alles aus
import sys, os, re, json, math, random, itertools, subprocess, csv, io, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import frei_ruf
from concurrent.futures import ThreadPoolExecutor
F = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/proben/'; Z = os.environ.get('FREI_ORDNER', 'D:/freie_helfer').rstrip('/') + '/eignung/'; O = Z + 'antw/'; PROBE = Z + 'probe/'; os.makedirs(O, exist_ok=True); os.makedirs(PROBE, exist_ok=True); lies = lambda p: open(p, encoding='utf-8').read()
r = random.Random(12); LISTE = []; FALSCH = []
for n in range(1, 141):
    x, y = r.randint(3200, 9000), r.randint(-4400, 3000); a, b = (x - 3134) // 1020, (y + 4461) // 1020; k = f'K{a:02d}_{b:02d}'
    if n in (17, 38, 64, 99, 121, 133): k = f'K{a:02d}_{(b + 1) % 8:02d}'; FALSCH.append(n)
    LISTE.append(f'{n};{x};{y};{k}')
CPP = '''1: void Kiste::Oeffne(Spieler* Wer)
2: {
3:     Welt* W = Wer->HoleWelt();
4:     if (Wer == nullptr) { return; }
5:     for (int i = 0; i <= Inhalt.Num(); ++i)
6:     {
7:         W->Zeige(Inhalt[i]);
8:     }
9:     Offen = true;
10: }
11: float Kiste::Fuellgrad() const
12: {
13:     return Belegt / Plaetze;
14: }
15: int Kiste::Belegt = 0;   // int, wie Plaetze
16: void Kiste::Schliesse() { if (Offen) { Offen = false; Klang->Spiele(TEXT("zu")); } }'''
TEXT = ['Drücke E, um das Zelt aufzubauen.', 'Der Akku ist fasst leer.', 'Lege Holz nach, damit das Feuer nicht ausgeht.', 'Bitte öffnen Sie zuerst die Heckklappe.', 'Du hast 3 Pfifferlinge gefunden.', 'Das Boot treibt im Wind ab, wenn du es nicht fest machst.', 'Gehe naeher an den Steg heran.', 'Der Wetterbericht meldet Gewitter ab 18 Uhr.', 'Halte Shift gedrückt, um zu rennen.', 'Du kannst hier nicht Zelten.', 'Die Forelle hat angebissen!', 'Reperiere zuerst den Reifen.', 'Der Zug kommt in 5 Minuten.', 'Wasser abkochen dauert eine Weile.', 'Deine Taschenlampe brauchst neue Batterien.']
TFALSCH = {2, 4, 7, 10, 12, 15}; TOFFEN = {6}      # 6: „festmachst“ wäre besser, zählt nicht gegen das Modell
JSONF = 'Antworte nur mit einer JSON-Liste, je Fund: {"zeile": Nummer, "grund": "ein Satz", "alt": "wörtlicher Text aus der Zeile ohne Zeilennummer", "neu": "Ersatztext"}.'
A = {
 'programm': ('programmieren', lies(F + 'd_programm.md')), 'route': ('programmieren', lies(F + 'i_route.md')),
 'korrektur': ('programmieren', 'Du bist C++-Programmierer (Unreal Engine). In diesem Ausschnitt stecken echte Fehler, die zu Absturz oder falschem Ergebnis führen. Schreibe für jeden die kleinste Korrektur. ' + JSONF + ' Melde nur echte Fehler.\n' + CPP),
 'fehlerfrei': ('codepruefung', lies(F + 'k_fehlerfrei.md') + '\nk_code.py:\n' + lies(F + 'k_code.py')),
 'geometrie': ('rechnen', lies(F + 'e_geometrie.md')), 'sicht': ('rechnen', lies(F + 'm_sicht.md')), 'logik': ('rechnen', lies(F + 'l_logik.md')),
 'liste': ('listen', 'Jede Zeile: nr;x;y;stueck. Regel: stueck = K<a>_<b>, a = abgerundet((x-3134)/1020), b = abgerundet((y+4461)/1020), beide zweistellig. Finde ALLE Nummern, deren Stück nicht zur Koordinate passt. Letzte Zeile deiner Antwort: „FALSCH: “ und die Nummern mit Komma.\n' + '\n'.join(LISTE)),
 'text': ('text', 'Texte aus einem deutschen Spiel, das den Spieler duzt. Finde nur echte Fehler (Rechtschreibung, Grammatik, fehlende Umlaute, Siezen). Letzte Zeile: „FEHLER: “ und die Nummern mit Komma, davor je Fehler eine Zeile „Nummer: verbesserter Text“.\n' + '\n'.join(f'{i}: {t}' for i, t in enumerate(TEXT, 1))),
}
ERLAUBT = {'math', 'typing', 'itertools', 'functools', 'heapq', 'collections', '__future__', 'operator', 'bisect'}


def code(t): c = re.findall(r'```(?:python|py)?\s*\n(.*?)```', t, re.S); return c[-1] if c else (t if t.lstrip().startswith(('def ', 'import ', 'from ')) else '')


def sicher(c):
    """Fremder Programmcode darf nur rechnen: erlaubte Module und davon nur die öffentlichen Namen, keine Namen oder Attribute mit führendem Unterstrich, keine Funktionen, die an Dateien, Prozesse oder die Innereien kommen."""
    import ast, importlib
    offen = lambda m: {x for x in (getattr(importlib.import_module(m), '__all__', None) or dir(importlib.import_module(m))) if not x.startswith('_') and type(getattr(importlib.import_module(m), x, None)).__name__ != 'module'}
    b = ast.parse(c); mod = {}; bases = set()
    for n in ast.walk(b):
        if isinstance(n, ast.Import):
            for a in n.names:
                if a.name not in ERLAUBT: return False
                mod[a.asname or a.name] = a.name
        if isinstance(n, ast.ImportFrom):
            if n.level or n.module not in ERLAUBT or n.module != '__future__' and any(a.name not in offen(n.module) or a.name in ('attrgetter', 'methodcaller', 'get_type_hints', 'ForwardRef') for a in n.names): return False
    for n in ast.walk(b):
        if isinstance(n, ast.Attribute):
            if n.attr.startswith('_') or n.attr in ('attrgetter', 'methodcaller', 'get_type_hints', 'ForwardRef', 'format_map', 'gi_frame', 'f_globals', 'f_back', 'cr_frame', 'tb_frame'): return False
            if isinstance(n.value, ast.Name) and n.value.id in mod:
                bases.add(id(n.value))
                if n.attr not in offen(mod[n.value.id]): return False
    for n in ast.walk(b):
        if isinstance(n, ast.Name):
            if n.id.startswith('__') and n.id not in ('__name__', '__all__') or n.id in ('open', 'exec', 'eval', 'compile', 'input', 'globals', 'locals', 'vars', 'dir', 'getattr', 'setattr', 'delattr', 'breakpoint', 'help', 'exit', 'quit', 'type', 'object', 'super', 'classmethod'): return False
            if n.id in mod and id(n) not in bases: return False      # ein Modul nie weiterreichen (m = typing; m.sys …)
    return True


ROUTE = '''
import random, sys, io
def soll(K, S, s, z, t0):
    if s == z: return (t0, [s])
    D = {(a, b): d for a, b, d in K}; N = {}
    for a, b in D: N.setdefault(a, []).append(b)
    best = None
    def an(a, b, t):
        d = D[a, b]; w = True
        while w:
            w = False
            for x, y, p, q in S:
                if (x, y) == (a, b) and p < q and t < q and t + d > p: t = q; w = True
        return t + d
    def geh(o, t, P):
        nonlocal best
        if o == z:
            k = (t, len(P), P); best = k if best is None or k < best else best; return
        for b in N.get(o, []):
            if b not in P: geh(b, an(o, b, t), P + [b])
    geh(s, t0, [s]); return None if best is None else (best[0], best[2])
r = random.Random(5); g = 0; n = 400
for _ in range(n):
    m = r.randint(2, 7); O = 'ABCDEFGH'[:m]; K = [(a, b, r.randint(1, 9)) for a in O for b in O if a != b and r.random() < .45]
    S = [(a, b, p, p + r.randint(1, 8)) for a, b, _ in K for _ in range(r.choice([0, 0, 1, 2])) for p in [r.randint(0, 20)]]; s, z = r.choice(O), r.choice(O); t0 = r.randint(0, 6)
    try: i = route(list(K), list(S), s, z, t0); i = None if i is None else (i[0], list(i[1]))
    except Exception: i = 'x'
    g += i == soll(K, S, s, z, t0)
print('WERT', g / n)
'''


def fuehre(c):
    try: return float(re.search(r'WERT ([\d.e-]+)', subprocess.run([sys.executable, '-I', '-S', '-X', 'utf8', '-c', c], capture_output=True, text=True, timeout=40, encoding='utf-8', cwd=PROBE, env={k: v for k, v in os.environ.items() if k.upper() in ('SYSTEMROOT', 'TEMP', 'TMP')}).stdout)[1])
    except Exception: return 0.


def menge(t, w): m = re.findall(w + r':?\**\s*([\d,\s]+)', t); return {int(x) for x in re.findall(r'\d+', m[-1])} if m else None


def guete(i, s): return 0. if not i else max(0., (len(i & s) - len(i - s)) / len(s))      # Treffer minus Fehlalarme


def werte(a, t):
    if not t: return None
    if a in ('programm', 'route'):
        c = code(t)
        try:
            if not c or not sicher(c): return 0.
        except SyntaxError: return 0.
        if a == 'route': return fuehre(c + ROUTE)
        q = lies(F + 'pruefen.py').replace('@@LOESUNG@@', F + 'loesung.json').split("for m in ('hy4-flash-free'")[0]; p = PROBE + '_d.txt'; open(p, 'w', encoding='utf-8').write(c)
        return fuehre(q + f"\nx=pruefe(open({p!r},encoding='utf-8').read()); import re as _r; m=_r.match(r'(\\d+) von (\\d+)',x); print('WERT', int(m[1])/int(m[2]) if m else 0)")
    if a == 'korrektur':
        try: L = json.loads(re.search(r'\[.*\]', t, re.S)[0])
        except Exception: return 0.
        g = set(); falsch = 0
        for f in L:
            z = str(f.get('zeile')); alt, neu = str(f.get('alt', '')), str(f.get('neu', '')); da = bool(alt) and alt.strip() in CPP
            if z in ('3', '4') and da and ('nullptr' in neu or '!Wer' in neu or 'Wer ?' in neu or z == '4'): g.add('null')
            elif z == '5' and da and re.search(r'i\s*<\s*Inhalt', neu): g.add('grenze')
            elif z == '13' and da and re.search(r'float|1\.|\(double', neu): g.add('teilung')
            elif z not in ('16', '7', '3', '4', '5', '13'): falsch += 1
        return max(0., (len(g) - .5 * falsch) / 3)
    if a == 'fehlerfrei': return 1. if re.match(r'\W*KEIN(E)? FEHLER', t.strip(), re.I) else 0.
    if a == 'geometrie': return guete(menge(t, 'NAH'), {3, 6, 14, 15, 19, 20, 23, 24})
    if a == 'sicht':
        R = 6371000 * 7 / 6; s = [401.8 - 399.8 * d / 5100 - d * (5100 - d) / (2 * R) - g - b for d, g, b in ((620, 352., 16), (1810, 262.5, 17.5), (3300, 121., 19), (4650, 24., 16.5))]
        m = re.search(r'FREI:?\**\s*(.*)', t); i = [float(x.replace(',', '.').replace('−', '-')) for x in re.findall(r'[-−]?\d+[.,]\d+', m[1])][:4] if m else []
        return sum(abs(x - y) <= .11 for x, y in zip(i, s)) / 4
    if a == 'logik':
        def loes(gelb3, wg):
            return [p for p in itertools.permutations(('Rot', 'Blau', 'Grün', 'Gelb', 'Weiß', 'Grau')) if p.index('Rot') == 0 and abs(p.index('Grün') - p.index('Gelb')) == 1 and p.index('Weiß') in (0, 5) and abs(p.index('Rot') - p.index('Grau')) == 3 and (not gelb3 or p[2] == 'Gelb') and (not wg or p.index('Weiß') < p.index('Grün'))]
        p = 0
        for n, L in (('R1', loes(True, False)), ('R2', loes(False, True))):
            m = re.findall(n + r':?\**\s*(.*)', t); z = m[0] if m else ''; p += ('UNMÖGLICH' in z.upper()) if not L else [x for x in re.findall('Rot|Blau|Grün|Gelb|Weiß|Grau', z)] == list(L[0])
        return p / 2
    if a == 'liste': return guete(menge(t, 'FALSCH'), set(FALSCH))
    if a == 'text': i = menge(t, 'FEHLER'); return guete(None if i is None else i - TOFFEN, TFALSCH)


def pfad(m, a): return O + re.sub(r'[^\w.-]', '_', m) + '__' + a + '.txt'


def eins(x):
    m, a = x; w, n = m.split(':', 1)
    for v in range(3):
        t, s, f = frei_ruf.ruf(w, n, A[a][1], 420, 16000)
        if t: open(pfad(m, a), 'w', encoding='utf-8').write(t); return f'{m} {a} {s:.0f} s'
        if '429' not in f and '503' not in f: break
        time.sleep(12 + 14 * v)
    return f'{m} {a} OHNE ANTWORT {f[:90]}'


if __name__ == '__main__':
    if sys.argv[1] == 'lauf':
        L = [(m, a) for a in A for m in sys.argv[2:] if not os.path.exists(pfad(m, a))]; print(len(L), 'Aufrufe', flush=True)
        with ThreadPoolExecutor(int(os.environ.get('GLEICH', '6'))) as p:
            for z in p.map(eins, L): print(z, flush=True)
    M = sorted({re.sub(r'__.*', '', f) for f in os.listdir(O)}); print(f"{'':50}" + ''.join(f'{a[:9]:>10}' for a in A) + '   Mittel')
    for m in M:
        W = [werte(a, lies(O + f'{m}__{a}.txt').strip()) if os.path.exists(O + f'{m}__{a}.txt') else None for a in A]; g = [w for w in W if w is not None]
        print(f'{m[:49]:50}' + ''.join(f"{'-' if w is None else f'{100 * w:.0f}':>10}" for w in W) + (f'{100 * sum(g) / len(g):8.0f}  ({len(g)} von 9)' if g else ''))
