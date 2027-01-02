"""python -X utf8 test_aufnahme.py: Prüfungsablauf mit erfundenen Modellen bekannter Stärke, ohne echte Aufrufe und ohne die echte Datenbank"""
import collections, os, random, tempfile
T = tempfile.mkdtemp().replace('\\', '/') + '/'; os.environ['KK_DATEI'] = T + 'koennen.json'; import aufnahme as a; a.PAUSE = 0
class Rechne:
    def erzeuge(s, stufe, saat): r = random.Random(saat); x = [r.randint(2, 99) for _ in range(stufe + 1)]; return dict(text=f'STUFE{stufe} SAAT{saat} Summe von {x}', loesung=sum(x))
    def werte(s, q, t, rahmen): return (1., '') if str(q['loesung']) in t.split() else (0., 'falsche Summe')
    def muster_gut(s, q): return str(q['loesung'])
K = {f: Rechne() for f in ('rechnen', 'planung', 'ordnen')}; import re
def modell(koennen, sicher=.92, ausfall=0., r=None):      # löst Stufen bis „koennen“ meistens, darüber selten
    r = r or random.Random(7)
    def f(text, bilder):
        if r.random() < ausfall: return '', 1., 'Grenze: zu viele'
        st = int(text[5]); z = [int(x) for x in re.findall(r'\d+', text.split('[')[1])]; return (str(sum(z)) if r.random() < (sicher if st <= koennen else .08) else 'keine Ahnung 0'), 1., ''
    return f
for wahr in range(5):
    Z = collections.Counter(); n = 0
    for i in range(40): e = a.pruefe(f'm{wahr}', modell(wahr, r=random.Random(i)), f'{T}{wahr}_{i}', K=K, saat=i + 1, plaetze=1); n += e['rufe']; Z.update(x['stufe'] for x in e['faehigkeiten'].values())
    treffer = Z[wahr] / sum(Z.values()); print(f'wahres Können {wahr}: erkannt {treffer:.0%}, Verteilung {dict(sorted(Z.items()))}, {n / 120:.1f} Anfragen je Fähigkeit'); assert treffer >= .75 and sum(v for k, v in Z.items() if abs(k - wahr) > 1) <= 4
e = a.pruefe('stumm', lambda t, b: ('', 0., 'Grenze'), T + 'stumm', K=K); assert all(x['offen'] and not x['geprueft'] for x in e['faehigkeiten'].values()); print('Anbieter stumm: nichts wird als falsch gezählt')
zahl = [0]; g = modell(4, 1.)
def bricht(t, b):
    zahl[0] += 1
    if zahl[0] > 5: raise KeyboardInterrupt
    return g(t, b)
try: a.pruefe('bruch', bricht, T + 'bruch', K=K, plaetze=1)
except KeyboardInterrupt: pass
e = a.pruefe('bruch', g, T + 'bruch', K=K); ganz = a.pruefe('ganz', modell(4, 1.), T + 'ganz', K=K); assert e['rufe'] == ganz['rufe'] - 5; print(f"nach Abbruch weiter: {e['rufe']} statt {ganz['rufe']} Anfragen")
assert a.eintragen(e) and a.kk.waehle('rechnen', 1)[0]['kandidat'] and not a.kk.waehle('rechnen', 1)[0]['geeignet']; t = a.bericht(e); assert 'Sofort einsetzbar' in t; print(t[:420]); print('BESTANDEN')
# [612] Ein Modell, das gegen die Musterlösung recht hat: wird gemerkt, nachgeprüft und als besonders stark vermerkt
class Irrt(Rechne):
    def erzeuge(s, stufe, saat): q = super().erzeuge(stufe, saat); q['loesung'] += stufe == 4 and saat % 100 == 0; return q      # die erste sehr schwere Aufgabe hat eine falsche Musterlösung
K2 = {'rechnen': Irrt()}; e = a.pruefe('klug', modell(4, 1.), T + 'klug', K=K2); assert e['nachpruefen'] == ['rechnen_4_0'], e['nachpruefen']
e = a.nachgeprueft(e, 'rechnen_4_0', True, K2, T + 'klug'); assert e['faehigkeiten']['rechnen']['stufe'] == 4 and 'Besonders stark' in a.bericht(e) and not e['nachpruefen']
import aufgaben_fallen as fa; F = fa.Kritisch(); q = next(q for q in (F.erzeuge(4, i) for i in range(50)) if any(x['wert'] is None for x in q['loesung'])); import json
g = F.werte(q, json.dumps([dict(ergebnis=x['wert'] if x['wert'] is not None else 99, bemerkung='mit einer zusätzlichen Überlegung doch lösbar') for x in q['loesung']]), None)[1]; assert 'NACHPRÜFEN' in g, g; print('NACHPRÜFUNG BESTANDEN')
