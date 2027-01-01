# fps_db.py: Wissensdatenbank zur Bildrate in großen 3D-Welten, für jede Engine. Daten: best-practices/gaming/fps-datenbank.json, lesbare Fassung fps-datenbank.md (wird daraus erzeugt, nie von Hand ändern).
#   python -X utf8 fps_db.py neu eintrag.json     einen Eintrag (oder eine Liste) anhängen, prüfen, Seite neu schreiben
#   python -X utf8 fps_db.py seite                nur die Seite neu schreiben
#   python -X utf8 fps_db.py suche "Schatten"     passende Einträge zeigen
# Felder: bereich, massnahme, prinzip (ohne Engine-Begriffe), vorher, nachher (echte fps; oder nur gewinn), bild (gleich | kaum | sichtbar | nur Messung), stand (eingebaut | einstellung = gemessen und wählbar, nicht überall aktiv | vorbereitet = Wirkung offen | obergrenze | ohne wirkung | verworfen),
#         sicher (mehrfach | einmal), uebertragbar, engine, umgebung, datum, beleg
import json, os, sys, time
R = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../..')).replace('\\', '/') + '/best-practices/gaming/'; J = R + 'fps-datenbank.json'; M = R + 'fps-datenbank.md'
PFLICHT = ('bereich', 'massnahme', 'prinzip', 'bild', 'stand', 'sicher', 'engine', 'umgebung', 'datum'); STAND = ('eingebaut', 'einstellung', 'vorbereitet', 'obergrenze', 'ohne wirkung', 'verworfen'); BILD = ('gleich', 'kaum', 'sichtbar', 'nur Messung')


def lade():
    return json.load(open(J, encoding='utf-8')) if os.path.exists(J) else []


def gewinn(e):
    if e.get('gewinn') is not None: return float(e['gewinn'])
    return round(float(e['nachher']) - float(e['vorher']), 1) if e.get('vorher') and e.get('nachher') else 0.


def pruefe(e):
    f = [k for k in PFLICHT if not e.get(k)]
    if f: sys.exit('HALT: fehlt ' + ', '.join(f) + ' bei „' + str(e.get('massnahme'))[:60] + '“')
    if e['stand'] not in STAND or e['bild'] not in BILD or e['sicher'] not in ('mehrfach', 'einmal'): sys.exit('HALT: unbekannter Wert bei stand, bild oder sicher: ' + e['massnahme'][:60])
    if e.get('gewinn') is None and not (e.get('vorher') and e.get('nachher')): sys.exit('HALT: fps vorher und nachher oder gewinn angeben: ' + e['massnahme'][:60])


def zahl(x): return ('%.1f' % x).replace('.', ',')


def zeile(e, art=True):
    g = gewinn(e); v = f"{zahl(float(e['vorher']))} → {zahl(float(e['nachher']))}" if e.get('vorher') and e.get('nachher') else ''
    gz = 'offen' if e['stand'] == 'vorbereitet' else f"**{'+' if g >= 0 else '−'}{zahl(abs(g))}**"
    return f"| {e['nr']} | {e['bereich']} | {e['massnahme']} | {gz} | {v} | {e['bild']} | {'mehrfach' if e['sicher'] == 'mehrfach' else 'einmal'} | {e['prinzip']} |"


def tabelle(L):
    return '| Nr. | Bereich | Maßnahme | fps | vorher → nachher | Bild | gemessen | Prinzip für jede Engine |\n|---:|---|---|---:|---|---|---|---|\n' + '\n'.join(zeile(e) for e in sorted(L, key=lambda e: -gewinn(e))) + '\n' if L else 'Noch keine Einträge.\n'


def seite():
    D = lade(); g = lambda *s: [e for e in D if e['stand'] in s]; ein = g('eingebaut'); U = sorted({(e['engine'], e['umgebung']) for e in D})
    t = f'''# fps-Datenbank: was in großen 3D-Welten wirklich Bilder bringt

**Stand:** {time.strftime('%d.%m.%Y, %H:%M')} Uhr · {len(D)} Einträge · von selbst erzeugt aus `fps-datenbank.json` (Werkzeug `Werkzeuge/fps-datenbank/fps_db.py`), nicht von Hand ändern.
**Zweck:** Für jede ausprobierte Maßnahme steht hier, wie viele ECHTE Bilder je Sekunde sie brachte, auch wenn es nur eines war oder gar keines. Gemessen nach dem [Leitfaden für fps-Tests](fps-tests-leitfaden.md), ohne Zwischenbilder. Gilt für jede Engine: Die Spalte „Prinzip“ kommt ohne Engine-Begriffe aus.
**Lesehilfe:** Gewinne gelten für die genannte Ausgangslage und addieren sich nicht. Ein Gewinn von 1 fps bei 30 fps ist mehr Arbeit erspart (1,1 ms) als 1 fps bei 90 (0,1 ms).

## Regeln für Einträge
1. Jede Maßnahme, die ausprobiert wurde, kommt hinein, auch Fehlschläge. Sie ersparen dem nächsten Projekt dieselbe Arbeit.
2. Immer echte fps vorher und nachher am selben Ort, dazu Auflösung und Grafikkarte. „einmal“ gemessen heißt vorläufig.
3. Das Bild wird in voller Größe verglichen: gleich, kaum zu sehen, sichtbar.
4. Bei einer neuen Engine zuerst die Prinzipien mit großem Gewinn und gleichem Bild ausprobieren und das Ergebnis als eigenen Eintrag festhalten. So zeigt sich, was übertragbar ist.

## 1. Eingebaut und bestätigt
{tabelle(ein)}
## 2. Gemessen und als Einstellung wählbar
{tabelle(g('einstellung'))}
## 3. Vorbereitet, Wirkung noch offen
{tabelle(g('vorbereitet'))}
## 4. Obergrenzen: so viel kostet ein ganzer Bereich
Ganz abgeschaltet, nur als Messung. Zeigt, wo sich Arbeit lohnt, nicht, was man bekommt.
{tabelle(g('obergrenze'))}
## 5. Ohne Wirkung oder verworfen
{tabelle(g('ohne wirkung', 'verworfen'))}
## 6. Messumgebungen
''' + '\n'.join(f'- **{a}:** {b}' for a, b in U) + '\n'
    open(M, 'w', encoding='utf-8', newline='\n').write(t); return len(D)


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a = sys.argv[1:] or ['seite']
    if a[0] == 'neu':
        D = lade(); N = json.load(open(a[1], encoding='utf-8')); N = N if isinstance(N, list) else [N]
        for e in N:
            pruefe(e)
            if any(x['massnahme'] == e['massnahme'] and x['umgebung'] == e['umgebung'] and x['datum'] == e['datum'] for x in D): print('schon da:', e['massnahme'][:60]); continue
            e['nr'] = max([x['nr'] for x in D] or [0]) + 1; D.append(e); print('neu', e['nr'], e['massnahme'][:70])
        open(J + '.neu', 'w', encoding='utf-8', newline='\n').write(json.dumps(D, ensure_ascii=False, indent=1) + '\n'); os.replace(J + '.neu', J); print(seite(), 'Einträge')
    elif a[0] == 'suche': print('\n'.join(zeile(e) + ' ' + e['stand'] for e in lade() if a[1].lower() in json.dumps(e, ensure_ascii=False).lower()))
    else: print(seite(), 'Einträge')
