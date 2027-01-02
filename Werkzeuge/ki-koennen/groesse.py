"""Wie groß darf ein Auftrag für dieses Modell sein? Keine feste Zeilenzahl: Die Größe wird je Modell und Aufgabenart aus den Ergebnissen gelernt. Projektfrei.
g = Groesse(datei); z = g.zeilen(modell, art, fenster_zeilen, bekannt=None); …; g.melde(modell, art, z, gut)
Beginn groß: halbes Fenster des Modells, oder der schon bekannte Wert. Gemessen wird in Stufen von 50 bis 51.200 Zeilen, jede doppelt so groß wie die davor. Gesucht ist die Stufe mit den meisten RICHTIG erledigten Zeilen je Auftrag,
deren Trefferquote das Ziel hält. Fehler durch fehlende Unterlagen oder einen stummen Anbieter nie melden: Sie sagen nichts über die Größe."""
import json, math, os, random
STUFEN = [50 * 2 ** i for i in range(11)]; ZIEL = .75; SICHER = 6; PROBE = .15; NEUGIER = .6      # ab so vielen Ergebnissen gilt eine Stufe als gemessen · Anteil der Aufträge, die eine schon gemessene bzw. eine noch ungemessene größere Stufe versuchen


def stufe(zeilen): return max(0, min(len(STUFEN) - 1, int(math.log2(max(1, zeilen) / STUFEN[0]) + 1e-9)))
class Groesse:
    def __init__(s, datei=None, zufall=None):
        s.datei, s.r = datei, zufall or random.Random()
        try: s.d = json.load(open(datei, encoding='utf-8'))
        except (OSError, ValueError, TypeError): s.d = {}
    def _w(s, modell, art): return s.d.setdefault(f'{modell}|{art}', dict(jetzt=None, s={}))
    @staticmethod
    def quote(v): return sum(v) / len(v) if v else None
    def zeilen(s, modell, art, fenster=8000, bekannt=None):
        """Größe für den nächsten Auftrag. fenster = was technisch hineinpasst; der Auftrag darf kleiner sein, wenn es nicht mehr Stoff gibt"""
        w = s._w(modell, art); oben = stufe(fenster)
        if w['jetzt'] is None: w['jetzt'] = min(oben, stufe(bekannt or fenster / 2))
        j = min(w['jetzt'], oben); v = w['s'].get(str(j), []); h = w['s'].get(str(j + 1), [])
        if j < oben and len(v) >= SICHER and s.quote(v) >= ZIEL and not (len(h) >= SICHER and s.quote(h) < ZIEL - .1 and s.r.random() > .2) and s.r.random() < (NEUGIER if len(h) < SICHER else PROBE): return STUFEN[j + 1]      # noch nicht gemessene größere Stufe zügig klären, sonst nur gelegentlich nachsehen; was klar zu groß war, selten
        return STUFEN[j]
    def melde(s, modell, art, zeilen, gut):
        w = s._w(modell, art); k = stufe(zeilen); v = w['s'].setdefault(str(k), []); v.append(int(bool(gut))); del v[:-20]; j = w['jetzt'] = k if w['jetzt'] is None else w['jetzt']
        a = w['s'].get(str(j), []); q = s.quote(a)
        if k == j and j > 0 and (len(a) >= 3 and not any(a[-3:]) or len(a) >= SICHER and q < ZIEL - .05): w['jetzt'] = j - 1      # drei Fehlschläge nacheinander oder Quote unter dem Ziel: halbieren
        elif k < j and not gut and (len(v) >= 3 and not any(v[-3:]) or len(v) >= SICHER and s.quote(v) < ZIEL - .05): w['jetzt'] = max(0, k - 1)      # scheitert es schon an Kleinerem, ist Größeres erst recht zu viel
        elif k == j + 1 and len(v) >= SICHER and s.quote(v) >= ZIEL: w['jetzt'] = k
        if s.datei:
            with open(s.datei + '.neu', 'w', encoding='utf-8') as h: json.dump(s.d, h, ensure_ascii=False)
            os.replace(s.datei + '.neu', s.datei)
    def stand(s): return {k: dict(zeilen=STUFEN[w['jetzt']], gemessen={STUFEN[int(i)]: f'{sum(v)}/{len(v)}' for i, v in sorted(w['s'].items(), key=lambda x: int(x[0]))}) for k, w in s.d.items() if w['jetzt'] is not None}


if __name__ == '__main__':      # Probe: erfundene Modelle mit bekannter wahrer Grenze; die Quote fällt, sobald der Auftrag größer wird als die Grenze
    for grenze, fenster, bekannt in ((120, 8000, None), (300, 8000, None), (1000, 8000, None), (3000, 20000, None), (9000, 40000, None), (1000, 8000, 300), (6000, 6000, None)):
        wahr = lambda z: .92 if z <= grenze else .92 * (grenze / z) ** 1.6; soll = max((x for x in STUFEN if x <= fenster and wahr(x) >= ZIEL), default=50)      # richtig ist die größte Stufe, die das Ziel wirklich noch hält
        treffer = nah = 0; weg = []
        for lauf in range(60):
            r = random.Random(lauf); g = Groesse(zufall=r); erst = None
            for n in range(80):
                z = g.zeilen('m', 'a', fenster, bekannt); p = wahr(z); g.melde('m', 'a', z, r.random() < p); j = STUFEN[g.d['m|a']['jetzt']]
                if erst is None and j == soll: erst = n + 1
            e = STUFEN[g.d['m|a']['jetzt']]; treffer += e == soll; nah += abs(stufe(e) - stufe(soll)) <= 1; weg.append(erst or 80)
        weg.sort(); print(f'wahre Grenze {grenze:5} Zeilen, Start {bekannt or "groß"}: nach 80 Aufträgen genau {treffer / 60:.0%}, höchstens eine Stufe daneben {nah / 60:.0%}, gefunden nach {weg[30]} Aufträgen'); assert nah >= 57 and treffer >= 33, (treffer, nah)
    g = Groesse(); g.zeilen('k', 'a', 8000); [g.melde('k', 'a', 1600, False) for _ in range(5)]; assert g.zeilen('k', 'a', 8000) < 1600      # Code-Review Nr. 20, Nr. 16
    g = Groesse(zufall=random.Random(1)); z0 = g.zeilen('neu', 'x', 8000); assert z0 == 3200; print('BESTANDEN, neues Modell beginnt mit', z0, 'Zeilen')
