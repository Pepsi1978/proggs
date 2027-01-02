"""python -X utf8 test_ki_koennen.py   (arbeitet in einem eigenen Ordner, nie an der echten Datenbank)"""
import os, tempfile
os.environ['KK_DATEI'] = tempfile.mkdtemp().replace('\\', '/') + '/koennen.json'
import ki_koennen as k
Z = lambda m, n, g, s=2, **x: dict(modell=m, faehigkeit='codepruefung', stufe=s, geprueft=n, gut=g, **x)
assert k.setze('a', [Z('fleissig', 40, 36), Z('glueck', 2, 2), Z('blender', 50, 50, uebung=True), Z('schwach', 30, 10), Z('meister', 10, 10, 4)], {'fleissig': dict(name='Fleißig', kostenlos=True)})
L = [x['modell'] for x in k.waehle('codepruefung', 2)]; assert L[0] in ('fleissig', 'meister') and L.index('blender') == 2, L      # echte Arbeit vor Übung, Glück mit zwei Treffern nicht vorn
assert [x['modell'] for x in k.waehle('codepruefung', 4)] == ['meister'] and [x['modell'] for x in k.waehle('codepruefung', 1, kostenlos=True)] == ['fleissig']
assert not k.setze('a', [Z('fleissig', 40, 36), Z('glueck', 2, 2), Z('blender', 50, 50, uebung=True), Z('schwach', 30, 10), Z('meister', 10, 10, 4)])      # gleicher Stand: Datei bleibt unberührt, nichts zählt doppelt
k.setze('b', [Z('fleissig', 10, 0)]); assert next(x for x in k.waehle('codepruefung', 2) if x['modell'] == 'fleissig')['geprueft'] == 50      # zweites Projekt kommt dazu
k.melde('neu', 'planung', 3, True); k.melde('neu', 'planung', 3, False, grund='vergisst Randfälle'); assert k.waehle('planung', 3)[0]['quote'] == .5
for schlecht in (lambda: k.melde('x', 'zaubern', 1, True), lambda: k.setze('c', [Z('x', 1, 2)]), lambda: k.melde('x', 'planung', 1, False, grund='siehe C:/Users/geheim')):
    try: schlecht(); raise SystemExit('FEHLER: hätte abgelehnt werden müssen')
    except ValueError: pass
k.setze('b', [Z('fleissig', 10, 9)], {'fleissig': dict(nie=['codepruefung'])}); assert 'fleissig' not in [x['modell'] for x in k.waehle('codepruefung', 2)]; k.setze('b', [Z('fleissig', 10, 9)], {'fleissig': dict(nie=[])}); assert 'fleissig' in [x['modell'] for x in k.waehle('codepruefung', 2)]      # aufgehobenes Verbot wirkt wieder
k.melde('x', 'planung', 1, True, grund='Task-Liste'); import threading; T = [threading.Thread(target=k.melde, args=('gleich', 'ordnen', 1, True)) for _ in range(20)]; [x.start() for x in T]; [x.join() for x in T]; assert k.waehle('ordnen', 1)[0]['geprueft'] == 20      # gleichzeitige Meldungen gehen nicht verloren
assert 'Fleißig' in k.uebersicht(); print('BESTANDEN')
