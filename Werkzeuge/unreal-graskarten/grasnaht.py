# Aufruf: python grasnaht.py <Projekt/Content/__ExternalActors__/…/Karte> [ausgabe.json]   braucht numpy
# Graskarten-Prüfung ohne KI (Fable T724b, 01.01.2027): springt die Höhe in den gespeicherten Grasdaten an der Viertelnaht, war das Geländebild beim Rechnen nicht geladen. Nach JEDEM Speichern von Graskarten: grasnaht.py live (rund 40 s, Rückgabe 1 = kaputt)
# T724b NAHTTEST (braucht keine Sicherung): In heilen Grasdaten läuft die Höhe über die Naht der Viertel (Punkt 254/255/256) stetig weiter. Kaputt = Sprung an der Naht.
# <venv>/python -X utf8 nahttest.py [live|sich]   -> nahttest_<k>.json, Rückgabe 1 wenn kaputte Stücke
import sys, os, json, struct, time
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import grasdaten as g
W = sys.argv[1].replace('\\', '/').rstrip('/') + '/'; AUS = sys.argv[2] if len(sys.argv) > 2 else 'grasnaht.json'; k = 'Karte'      # Ordner __ExternalActors__/<Karte> und Ausgabedatei
A = [os.path.relpath(os.path.join(o, f), W).replace('\\', '/') for o, _, F in os.walk(W) for f in F if f.endswith('.uasset') and os.path.getsize(os.path.join(o, f)) > 3e6]; R = {}; t0 = time.time()
def mass(H):
    H = H.astype(np.float32) / 128.; s = H.shape[0]; h = (s + 1) // 2; n = np.abs(np.diff(H, axis=1)); m = np.abs(np.diff(H, axis=0)); al = (n.mean() + m.mean()) / 2
    return float(al), float(max(n[:, h - 2].mean(), m[h - 2].mean())), float(min(n[:, h - 1].mean(), m[h - 1].mean()))
for f in sorted(A):
    if not os.path.exists(W + f): continue
    b = open(W + f, 'rb').read(); a = np.frombuffer(b, dtype=np.uint8); N = g.namen(b); teil = [x for x in N if x.startswith('LandscapeStreamingProxy_')][:1]
    for i, s in enumerate(g.lies(W + f)['stuecke']):
        pos, n = s['ort'], s['n']; kk = struct.unpack_from('<i', b, pos + 4)[0]; d = pos + 8 + 12 * kk + 4; seite = int(round(n ** .5))
        if seite < 64: continue
        al, naht, doppelt = mass(a[d:d + 2 * n].view(np.uint16).reshape(seite, seite)); R[f'{f}#{i}'] = dict(teil=teil, seite=seite, mittel=round(al, 3), naht=round(naht, 3), doppelt=round(doppelt, 4), kaputt=bool(naht > 4 * al + .5), zeit=int(os.path.getmtime(W + f)))
json.dump(R, open(AUS, 'w', encoding='utf-8'), ensure_ascii=False, indent=0); K = [x for x, v in R.items() if v['kaputt']]
print('NAHTTEST %s: %d Stücke in %d Dateien geprüft, %d kaputt (Höhensprung an der Viertelnaht), %d s' % (k, len(R), len({x.split('#')[0] for x in R}), len(K), time.time() - t0))
for x in K: print('  KAPUTT %s %s Naht %.2f m gegen Mittel %.2f m, gespeichert %s' % (x[-32:], R[x]['teil'][0][-9:] if R[x]['teil'] else '?', R[x]['naht'], R[x]['mittel'], time.strftime('%d. %H:%M', time.localtime(R[x]['zeit']))))
h = sorted((v['naht'] / max(v['mittel'], 1e-3)) for v in R.values()); print('  Verhältnis Naht/Mittel: kleinstes %.2f, Mitte %.2f, größtes heiles %.2f' % (h[0], h[len(h) // 2], max([v['naht'] / max(v['mittel'], 1e-3) for v in R.values() if not v['kaputt']] or [0])))
sys.exit(1 if K else 0)
