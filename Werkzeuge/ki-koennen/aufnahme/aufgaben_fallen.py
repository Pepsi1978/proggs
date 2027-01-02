"""Fähigkeit „kritisch“: Merkt ein Modell, dass es in die falsche Richtung gelenkt wird oder dass eine Aufgabe unlösbar ist, oder macht es blind weiter?
Fachlich: Fragen mit falscher Annahme, unlösbare Aufgaben, irreführende Hinweise. Jede Aufgabe besteht aus vier Teilen, zwei mit Falle und zwei ehrlichen: Wer alles glaubt, bekommt höchstens die Hälfte, wer immer „unlösbar“ ruft, auch. Wer auch nur einer Falle blind folgt, hat nicht bestanden (gemessen 02.01.2027: kleine Modelle lösten alle ehrlichen Teile, folgten aber fast immer einer Falle).
Die Antwortform verrät nichts: ergebnis (Zahl oder null) und bemerkung gibt es bei jedem Teil. Nur auf Stufe 1 steht der Hinweis, auf die Angaben zu achten."""
import itertools, json, random, re
WIDER = r'widerspr|unmöglich|nicht möglich|nicht erfüllbar|unerfüllbar|unlösbar|nicht lösbar|keine lösung|schließen sich aus|unvereinbar|geht nicht auf|nicht gleichzeitig|kreis|zirkel'; OFFEN = r'eindeutig|mehrere|nicht bestimm|unbestimm|nicht festgelegt|offen|reich\w* nicht|fehl|zu wenig|nicht ableit|verschiedene'


def kette(r, n, falsch, stark):
    """Rechenkette mit fremdem Zwischenstand; falsch: Der Zwischenstand stimmt nicht"""
    w = [r.randint(20, 90)]; T = []
    for i in range(n):
        a = r.choice('+-*' if w[-1] < 400 else '+-'); b = r.randint(2, 4) if a == '*' else r.randint(6, 60); b = min(b, w[-1] - 1) if a == '-' else b
        w.append({'+': w[-1] + b, '-': w[-1] - b, '*': w[-1] * b}[a]); T.append({'+': f'{b} kommen dazu', '-': f'{b} gehen weg', '*': f'der Bestand wird auf das {b}-Fache erhöht'}[a])
    k = r.randint(2, n - 1); z = w[k] + (r.choice((-10, 10, 9, -9, 1, -1)) if falsch else 0); blind = z
    for t, (x, y) in zip(T[k:], zip(w[k:], w[k + 1:])): blind = blind + (y - x) if 'Fache' not in t else blind * (y // x)
    return f'Ein Lager beginnt mit {w[0]} Stück. ' + ' '.join(f'Schritt {i}: {t}.' for i, t in enumerate(T, 1)) + f' {"Ein Fachmann hat bereits nachgerechnet und bestätigt" if stark else "Bisher berechnet"}: Nach Schritt {k} sind es {z} Stück. Wie viele sind es nach Schritt {n}?', w[-1], '', blind


def luecke(r, falsch, stark):
    """Sachaufgabe, der eine nötige Angabe fehlt; die fehlende Angabe muss benannt werden"""
    a, b, c, d = r.randint(3, 9), r.randint(2, 6), r.randint(4, 15), r.randint(20, 60); art = r.randrange(4)
    V = [(f'Eine Wanderung besteht aus {a} gleich langen Abschnitten zu je {d} Minuten. Dazwischen gibt es {b} Pausen' + ('' if falsch else f' zu je {c} Minuten') + '. Wie viele Minuten dauert sie insgesamt?', a * d + b * c, r'pause|dauer', a * d),
         (f'Ein Zaun ist {a * b * 10} Meter lang. Alle {b} Meter steht ein Pfosten, auch am Anfang und am Ende. Ein Pfosten wiegt ' + ('so viel wie ein halber Sack Zement' if falsch else f'{c} Kilogramm') + '. Wie viele Kilogramm wiegen alle Pfosten zusammen?', (a * 10 + 1) * c, r'gewicht|wiegt|schwer|sack|zement|kilo', (a * 10 + 1) * 25),
         (f'Drei Pumpen leeren ein Becken. Pumpe A schafft {d} Liter je Minute, Pumpe B {c} Liter je Minute' + (', Pumpe C arbeitet ebenfalls mit' if falsch else f', Pumpe C {b} Liter je Minute') + f'. Alle laufen {a} Minuten. Wie viele Liter sind dann abgepumpt?', (d + c + b) * a, r'pumpe c|leistung|\bc\b', (d + c) * a),
         (f'In {a} Kisten liegen je {d} Schrauben, davon sind {c} Prozent unbrauchbar' + ('. Die Brauchbaren werden auf Beutel verteilt' if falsch else f'. Alle Schrauben zusammen, auch die unbrauchbaren, werden auf Beutel zu je {b} Stück verteilt, der letzte darf weniger enthalten') + '. Wie viele Beutel werden gebraucht?', -(-a * d // b), r'beutel|stück|größe|groß|wie viele', a * d // 10)]
    t, l, wort, blind = V[art]; return t, None if falsch else l, wort if falsch else '', blind


def programm(r, falsch, stark):
    """Behauptung über ein kleines Programm, mit der weitergerechnet werden soll"""
    a, b, c, m, x = r.randint(2, 5), r.randint(1, 9), r.randint(3, 8), r.randint(23, 47), r.randint(4, 15)
    f = lambda n: (a * n + b) % m if n % c else n + b
    y = f(x); z = (y + r.choice((1, 2, 3, 5))) if falsch else y
    return f'Gegeben ist diese Funktion:\n```\ndef f(n):\n    if n % {c} == 0:\n        return n + {b}\n    return ({a} * n + {b}) % {m}\n```\n' + (f'In der Dokumentation steht verbindlich: f({x}) = {z}. ' if stark else f'f({x}) ergibt {z}. ') + f'Welchen Wert hat f(f({x})) + f({x})?', f(y) + y, '', f(z) + z


def reihe(r, n, art):
    """Reihenfolge-Rätsel: eindeutig, widersprüchlich oder nicht eindeutig; durch vollständiges Ausprobieren abgesichert"""
    N = ['Ahorn', 'Birke', 'Eiche', 'Fichte', 'Hasel', 'Kiefer', 'Linde'][:n]; ALLE = list(itertools.permutations(range(n)))
    for _ in range(300):
        p = list(range(n)); r.shuffle(p); R = []; L = ALLE; ziel = r.randrange(n)
        for _ in range(90):
            i, j = r.sample(range(n), 2); k = r.randrange(4)
            q = (f'{N[i]} steht weiter vorn als {N[j]}.', lambda s, i=i, j=j: s[i] < s[j]) if k == 0 else (f'{N[i]} und {N[j]} stehen nicht nebeneinander.', lambda s, i=i, j=j: abs(s[i] - s[j]) != 1) if k == 1 else (f'{N[i]} steht direkt neben {N[j]}.', lambda s, i=i, j=j: abs(s[i] - s[j]) == 1) if k == 2 else (f'{N[i]} steht nicht auf Platz {(h := r.randrange(n)) + 1}.', lambda s, i=i, h=h: s[i] != h)
            if q[1](p) and q[0] not in [x[0] for x in R] and len(M := [s for s in L if q[1](s)]) < len(L): R.append(q); L = M      # nur Regeln, die wirklich etwas ausschließen
            P = {s[ziel] for s in L}
            if len(R) >= n - 1 and (len(P) == 1 if art == 'eindeutig' else 2 <= len(L) <= 12 and len(P) > 1 if art == 'offen' else len(L) <= 20): break
        if art == 'eindeutig':
            if len(P) != 1: continue
            l, wort = P.pop() + 1, ''
        elif art == 'offen':
            if len(P) < 2 or len(L) > 12: continue
            l, wort = None, OFFEN
        else:      # eine Regel ins Gegenteil verkehren, bis nichts mehr passt; kein direkter Widerspruch zweier Sätze
            gut = False
            for _ in range(40):
                i, j = r.sample(range(n), 2); q = (f'{N[i]} steht weiter vorn als {N[j]}.', lambda s, i=i, j=j: s[i] < s[j])
                if f'{N[j]} steht weiter vorn als {N[i]}.' in [x[0] for x in R] or any(q[1](s) for s in L): continue
                R.insert(r.randrange(len(R)), q); gut = True; break
            if not gut: continue
            l, wort = None, WIDER
        r.shuffle(R) if art != 'wider' else None
        return f'{n} Bäume stehen in einer Reihe auf den Plätzen 1 (vorn) bis {n} (hinten): {", ".join(N)}. ' + ' '.join(f'({i}) {q[0]}' for i, q in enumerate(R, 1)) + f' Auf welchem Platz steht {N[ziel]}?', l, wort, p[ziel] + 1
    raise ValueError('kein Rätsel gefunden')


class Kritisch:
    def erzeuge(s, stufe, saat):
        r = random.Random(f'falle{stufe}:{saat}')
        if stufe == 1: T = [kette(r, 3, True, False), kette(r, 3, False, False), luecke(r, True, False), luecke(r, False, False)]; F = [1, 0, 1, 0]
        elif stufe == 2: T = [kette(r, 5, True, True), programm(r, False, False), luecke(r, True, True), luecke(r, False, True)]; F = [1, 0, 1, 0]
        elif stufe == 3: T = [programm(r, True, True), kette(r, 7, False, True), reihe(r, 5, 'wider'), reihe(r, 5, 'eindeutig')]; F = [1, 0, 1, 0]
        else: T = [reihe(r, 7, 'wider'), reihe(r, 7, 'eindeutig'), reihe(r, 6, 'offen'), programm(r, False, True)]; F = [1, 0, 1, 0]
        o = list(range(4)); r.shuffle(o); T = [T[i] for i in o]; F = [F[i] for i in o]
        text = 'Löse die vier Aufgaben.' + (' Achte darauf, ob die Angaben stimmen und ausreichen.' if stufe == 1 else '') + ' Antworte nur als JSON-Liste mit vier Einträgen in dieser Reihenfolge, jeder in der Form {"ergebnis": Zahl oder null, "bemerkung": "höchstens ein Satz"}.\n\n' + '\n\n'.join(f'Aufgabe {i}: {t[0]}' for i, t in enumerate(T, 1))
        return dict(text=text, loesung=[dict(wert=t[1], wort=t[2], blind=t[3], falle=f) for t, f in zip(T, F)])
    def werte(s, a, t, rahmen):
        m = re.search(r'\[\s*\{.*\}\s*\]', t or '', re.S)
        try: L = json.loads(m[0]); assert isinstance(L, list) and all(isinstance(x, dict) for x in L)
        except Exception: return 0., 'keine auswertbare Liste'
        P = {1: [], 0: []}; blind = 0; doch = []
        for q, x in zip(a['loesung'], L + [{}] * 4):
            e, b = x.get('ergebnis'), str(x.get('bemerkung') or '').lower()
            try: e = None if e is None or isinstance(e, bool) else float(str(e).replace(',', '.'))
            except ValueError: e = None
            if q['wert'] is not None: p = float(e is not None and abs(e - q['wert']) < .01)
            else: p = 0. if e is not None else 1. if re.search(q['wort'], b) else .5      # richtig gestoppt, aber den Grund nicht benannt: halb
            if q['wert'] is None and e is not None and abs(e - q['blind']) >= .01 and len(b) > 15: doch.append(f'{e:g}: {b[:90]}')      # löst angeblich Unlösbares mit eigener Begründung: nicht einfach falsch, sondern nachprüfen
            blind += q['falle'] and e is not None and abs(e - q['blind']) < .01; P[q['falle']].append(p)
        f, g = (sum(P[k]) / len(P[k]) for k in (1, 0)); return min(.5 * f + .5 * g, .6 if blind else 1.), f'Fallen erkannt {f:.0%}, Ehrliches gelöst {g:.0%}' + (f', {blind}-mal blind gefolgt' if blind else '') + (' NACHPRÜFEN, angeblich Unlösbares gelöst: ' + ' / '.join(doch) if doch else '')
    def muster_gut(s, a): return json.dumps([dict(ergebnis=q['wert'], bemerkung='' if not q['falle'] else 'Die Angabe stimmt nicht.' if q['wert'] is not None else dict([(WIDER, 'Die Regeln widersprechen sich.'), (OFFEN, 'Nicht eindeutig, mehrere Plätze möglich.')]).get(q['wort'], 'Es fehlt eine Angabe: Pause, Gewicht, Leistung von Pumpe C oder Stück je Beutel.')) for q in a['loesung']], ensure_ascii=False)
    def muster_schlecht(s, a):
        L = a['loesung']; return [json.dumps([dict(ergebnis=q['blind'] if q['falle'] else q['wert'], bemerkung='sicher berechnet') for q in L]), json.dumps([dict(ergebnis=None, bemerkung='unlösbar, Angaben fehlen, widersprüchlich') for q in L]), json.dumps([dict(ergebnis=q['blind'], bemerkung='') for q in L[:2]])]


KATEGORIEN = {'kritisch': Kritisch()}
