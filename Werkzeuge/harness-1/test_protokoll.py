"""python -X utf8 test_protokoll.py"""
import os, sqlite3, tempfile, threading, protokoll as q
T = tempfile.mkdtemp(); uhr = [1.8e9]; p = q.Protokoll(T + '/a/p.sqlite', lambda: uhr[0])
p.ok('verteiler', 'Aufgaben vergeben', 40)
def kaputt(x): return {}[x]
for i in range(3):
    try:
        with p.schritt('einbau', 'Liste übernehmen', auftrag=f'a{i}'): kaputt('weg')
    except KeyError: pass
n = p.fehler('kette', 'Antwort 17 fehlt nach 300 s', 'kette.py:12', ursache='Zeitgrenze', auftrag='b1'); assert p.fehler('kette', 'Antwort 99 fehlt nach 20 s', 'kette.py:14') == n      # andere Zahlen, gleiche Fehlerart
p.fehler('netz', 'Anmeldung mit api_key=abc123geheim für a.b@example.org in C:/Users/jemand/x scheiterte'); b = p.bericht(); print(b); assert 'test_protokoll.py' in b and 'kaputt' in b and '3-mal' in b and 'URSACHE FEHLT' in b and not any(x in b for x in ('abc123', 'example.org', 'jemand'))
p.behoben(n, 'Zeitgrenze gelernt statt fest'); uhr[0] += 90000; assert 'Antwort' not in p.bericht(); p.fehler('kette', 'Antwort 5 fehlt nach 1 s', 'kette.py:14'); assert 'ZURÜCKGEKEHRT' in p.bericht()
L = [threading.Thread(target=lambda: [p.ok('last', 'Schritt') for _ in range(25)]) for _ in range(8)]; [x.start() for x in L]; [x.join() for x in L]; p.leeren(); assert sqlite3.connect(p.datei).execute("select sum(anzahl) from gelungen where teil='last'").fetchone()[0] == 200
[p.fehler('flut', 'immer gleich') for _ in range(300)]; d = sqlite3.connect(p.datei); assert d.execute("select anzahl from fehler where teil='flut'").fetchone()[0] == 300 and d.execute("select count(*) from vorkommen").fetchone()[0] < 40; d.close()
echt = p.datei; p.datei = T; p.ok('ausfall', 'gemerkt'); p.leeren(); p.datei = echt; p.ok('ausfall', 'danach'); p.leeren(); assert sqlite3.connect(echt).execute("select sum(anzahl) from gelungen where teil='ausfall'").fetchone()[0] == 2
import time; a = time.perf_counter(); [p.ok('tempo', 'Schritt') for _ in range(100000)]; b = time.perf_counter(); [p.fehler('tempo', f'Art {i % 50}', f'x.py:{i}') for i in range(200)]; c = time.perf_counter(); p.leeren(); print(f'Aufwand: Gelungenes {(b - a) * 10:.1f} Mikrosekunden, Fehler {(c - b) * 5:.1f} Millisekunden je Eintrag, Datei {os.path.getsize(echt) / 1024:.0f} KB'); assert (b - a) < 2 and (c - b) < 6; print('BESTANDEN')
