# T724b NOTWEG: ersetzt in den Live-Geländedateien die Grasdaten (Höhen und Gewichte aller Grasarten) der KAPUTTEN Stücke durch die der Sicherung von 04:33 Uhr.
# Kaputt = Höhensprung an der Viertelnaht (nahttest.py live -> nahttest_live.json; vorher laufen lassen). Heile Stücke und alles andere in der Datei bleiben Byte für Byte gleich:
# gleiche Dateilänge, gleiche Stellen; Kachelspeicher (RVT), Geländehöhen, Stoffe, Prüfwert der Graskarten bleiben. Unreal muss zu sein (Editor UND Testspiel).
#   <venv>/python -X utf8 notweg.py            Trockenlauf (Vorgabe, schreibt nichts)
#   <venv>/python -X utf8 grasreparatur.py <live> <sicherung> <arbeit> los        schreiben; vorher Kopie jeder Datei nach notweg/vorher/ mit SHA-256 in notweg/protokoll.json
#   <venv>/python -X utf8 grasreparatur.py <live> <sicherung> <arbeit> zurueck    alle Kopien zurückspielen (Prüfsumme wird geprüft)
#   Zusatz --ohne-angleich: Gewichte der Sicherung unverändert (sonst je Grasart mal Verhältnis Live/Sicherung der heilen Stücke, nur bei über 15 % Abweichung, z. B. Preiselbeere)
import sys, os, json, struct, hashlib, shutil, subprocess, time
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import grasdaten as g
P_ = [a for a in sys.argv[1:] if not a.startswith('--')]; L, S, H = [p.replace('\\', '/').rstrip('/') for p in P_[:3]]; L += '/'; S += '/'      # Live-Ordner, Sicherungs-Ordner, Arbeitsordner mit nahttest_live.json
os.makedirs(H + '/notweg', exist_ok=True); V = H + '/notweg/vorher/'; PROT = H + '/notweg/protokoll.json'
art = P_[3:]; LOS = art == ['los']; ZUR = art == ['zurueck']; ANGLEICH = False      # Angleichen an eine seitdem geänderte Dichte ist projektabhängig

def sha(p):
    h = hashlib.sha256()
    with open(p, 'rb') as f:
        for c in iter(lambda: f.read(1 << 22), b''): h.update(c)
    return h.hexdigest()

def unreal_laeuft():
    try: t = subprocess.run(['tasklist', '/FO', 'CSV', '/NH'], capture_output=True, text=True, timeout=20).stdout
    except Exception: return ['tasklist nicht lesbar']
    return sorted({z.split('","')[0].strip('"') for z in t.splitlines() if z.lower().startswith(('"unrealeditor', '"crashreportclient'))})

def stuecke(b):
    """-> Liste (n, Seite, Anfang Daten, {Name: Versatz}) in Dateireihenfolge, wie grasdaten.lies"""
    N = g.namen(b); R = []
    for pos, n in sorted(_orte(b, N)):
        k = struct.unpack_from('<i', b, pos + 4)[0]; d = pos + 8 + 12 * k + 4; F = {}
        for i in range(k):
            ni, nr, off = struct.unpack_from('<iii', b, pos + 8 + 12 * i); F[N[ni] + (f'_{nr-1}' if nr else '')] = off
        R.append((n, int(round(n ** .5)), d, F))
    return R

def _orte(b, N):
    I = g.I; gesehen = set()
    for n in g.KAND:
        pos = -1; m = I.pack(n)
        while True:
            pos = b.find(m, pos + 1)
            if pos < 0: break
            if pos in gesehen or pos + 12 > len(b): continue
            k = I.unpack_from(b, pos + 4)[0]
            if not 1 <= k <= 64: continue
            e = pos + 8 + 12 * k
            if e + 4 > len(b) or I.unpack_from(b, e)[0] != n * (2 + k): continue
            E = [struct.unpack_from('<iii', b, pos + 8 + 12 * i) for i in range(k)]
            if sorted(x[2] for x in E) != [2 * n + i * n for i in range(k)] or any(not 0 <= x[0] < len(N) for x in E): continue
            gesehen.add(pos); yield (pos, n)

if ZUR:
    if unreal_laeuft(): print('HALT: Unreal läuft noch:', unreal_laeuft()); sys.exit(2)
    P = json.load(open(PROT, encoding='utf-8')); n = 0
    for f, e in P['dateien'].items():
        if not os.path.exists(V + f) or sha(V + f) != e['sha_vorher']: print('HALT: Kopie fehlt oder ist verändert:', f); sys.exit(2)
    for f, e in P['dateien'].items():
        shutil.copy2(V + f, L + f + '.t724b_neu'); os.replace(L + f + '.t724b_neu', L + f); n += sha(L + f) == e['sha_vorher']
    print('NOTWEG ZURUECK: %d von %d Dateien wieder im Stand vor dem Notweg (Prüfsumme gleich)' % (n, len(P['dateien']))); sys.exit(0 if n == len(P['dateien']) else 1)

if LOS and unreal_laeuft(): print('HALT: Unreal läuft noch (Editor oder Testspiel schließen):', unreal_laeuft()); sys.exit(2)
if LOS and os.path.exists(PROT): print('HALT: notweg/protokoll.json gibt es schon (Notweg lief bereits). Erst „zurueck“ oder die Datei umbenennen.'); sys.exit(2)
Z = json.load(open(H + '/nahttest_live.json', encoding='utf-8')); M = {}
for k, v in Z.items():
    if v['kaputt']: f, i = k.rsplit('#', 1); M.setdefault(f, []).append(int(i))
# Verhältnis je Grasart Live/Sicherung auf den HEILEN Stücken der ganzen Karte (Summen des ersten Berichts, t724/gras_*.json): gewollte Änderungen seit der Sicherung (z. B. Preiselbeere) bleiben so erhalten
fak = {}; sl = {}; ss = {}
if ANGLEICH:
    GL = json.load(open('gras_live.json')); GS = json.load(open('gras_sich.json'))
    for f, e in GL.items():
        if f not in GS or len(e['stuecke']) != len(GS[f]['stuecke']) or e['zeit'] != int(os.path.getmtime(L + f)): continue
        for i, (x, y) in enumerate(zip(e['stuecke'], GS[f]['stuecke'])):
            if x['n'] != y['n'] or Z.get(f'{f}#{i}', dict(kaputt=True))['kaputt']: continue
            for name, w in x['gras'].items():
                if name in y['gras']: sl[name] = sl.get(name, 0) + w[0]; ss[name] = ss.get(name, 0) + y['gras'][name][0]
    fak = {k: min(1.5, max(.3, sl[k] / ss[k])) for k in sl if ss[k] > 5000000 and abs(sl[k] / ss[k] - 1) > .15}
    print('Verhältnis Live/Sicherung auf heilen Stücken (nur Abweichung über 15 % wird angeglichen):', ' '.join('%s=%.2f' % (k, sl[k] / ss[k]) for k in sorted(sl) if ss[k] > 5000000 and abs(sl[k] / ss[k] - 1) > .05) or 'keine')
prot = dict(zeit=time.strftime('%d.%m.%Y %H:%M:%S'), angleich={k: round(v, 3) for k, v in fak.items()}, dateien={}); ges = 0; fehler = 0
for f in sorted(M):
    a = bytearray(open(L + f, 'rb').read()); b = open(S + f, 'rb').read(); A = stuecke(bytes(a)); B = stuecke(b)
    if len(A) != len(B) or any(x[0] != y[0] for x, y in zip(A, B)): print('AUSGELASSEN (Stücke passen nicht):', f); fehler += 1; continue
    va = np.frombuffer(a, dtype=np.uint8); vb = np.frombuffer(b, dtype=np.uint8); E = dict(sha_vorher=sha(L + f), groesse=len(a), stuecke={})
    for i in sorted(M[f]):
        n, s, d, F = A[i]; _, _, e, G = B[i]; h = (s + 1) // 2
        Ha = va[d:d + 2 * n].view(np.uint16).reshape(s, s); Hb = vb[e:e + 2 * n].view(np.uint16).reshape(s, s); gleich = float((Ha[:h - 1, :h - 1] == Hb[:h - 1, :h - 1]).mean())
        nb = np.abs(np.diff(Hb.astype(np.float32) / 128., axis=1)); naht_s = float(nb[:, h - 2].mean() / max(nb.mean(), 1e-3))
        if gleich < .9 or naht_s > 4 or set(F) != set(G): print('AUSGELASSEN %s Stück %d: Südwestviertel nur zu %.0f %% gleich, Naht der Sicherung %.1f, Arten gleich %s' % (f[-28:-7], i, 100 * gleich, naht_s, set(F) == set(G))); fehler += 1; continue
        anders = int((va[d:d + 2 * n] != vb[e:e + 2 * n]).sum())
        if LOS: va[d:d + 2 * n] = vb[e:e + 2 * n]
        for name, off in F.items():
            neu = vb[e + G[name]:e + G[name] + n]
            if name in fak: neu = np.clip(np.rint(neu.astype(np.float32) * fak[name]), 0, 255).astype(np.uint8)
            anders += int((va[d + off:d + off + n] != neu).sum())
            if LOS: va[d + off:d + off + n] = neu
        ges += 1; E['stuecke'][i] = dict(bytes_anders=anders, suedwest_gleich=round(gleich, 4), arten=len(F))
        print('%s Stück %d: Höhen und %d Grasarten aus der Sicherung, %d Bytes anders, Südwestviertel zu %.1f %% höhengleich (= dasselbe Stück)' % (f[-28:-7], i, len(F), anders, 100 * gleich), flush=True)
    if not E['stuecke']: continue
    if LOS:
        os.makedirs(os.path.dirname(V + f), exist_ok=True)
        if not os.path.exists(V + f): shutil.copy2(L + f, V + f)
        if sha(V + f) != E['sha_vorher']: print('HALT: Sicherungskopie stimmt nicht:', f); sys.exit(2)
        with open(L + f + '.t724b_neu', 'wb') as o: o.write(a)
        c = open(L + f + '.t724b_neu', 'rb').read()
        if len(c) != E['groesse'] or [x[:3] for x in stuecke(c)] != [x[:3] for x in A]: os.remove(L + f + '.t724b_neu'); print('HALT: neue Datei nicht lesbar, nichts ersetzt:', f); sys.exit(2)
        os.replace(L + f + '.t724b_neu', L + f); E['sha_nachher'] = sha(L + f)
        prot['dateien'][f] = E; json.dump(prot, open(PROT, 'w', encoding='utf-8'), ensure_ascii=False, indent=0)
    else: prot['dateien'][f] = E
if not LOS: json.dump(prot, open(H + '/notweg/trockenlauf.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=0)
print('NOTWEG %s: %d Stücke in %d Dateien, %d ausgelassen%s' % ('GESCHRIEBEN' if LOS else 'TROCKENLAUF (nichts geschrieben)', ges, len(prot['dateien']), fehler, ' | danach: nahttest.py live (Soll 0 kaputt)' if LOS else ' | zum Schreiben: grasreparatur.py <live> <sicherung> <arbeit> los'))
sys.exit(1 if fehler else 0)
