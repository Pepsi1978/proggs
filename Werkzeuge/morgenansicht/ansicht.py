"""Morgenansicht bauen: immer derselbe Aufbau in zehn Teilen.
ansicht.py muster <ausgabe.json>      leere Ausgabe mit allen Feldern anlegen
ansicht.py pruefe <ausgabe.json>      Lücken melden
ansicht.py gesehen <ausgabe.json>     nach dem Ansehen jedes Bildes
ansicht.py bau <ausgabe.json> [--entwurf Name.html]      bauen und unsichtbar mit Chrome prüfen
Das Vorfüllen (sammle) gehört ins jeweilige Projekt: Es liest dessen Aufgabenliste, Messwerte und Protokolle und schreibt dieselben Felder."""
import json, os, re, subprocess, sys, time, urllib.request
import morgen_seite as ms, schau_aufraeumen as schau
HIER = os.path.dirname(os.path.abspath(__file__)); SEITE = schau.P + 'Morgenseite/'; DIENST = 'http://127.0.0.1:8795/'
MUSTER = dict(titel='Guten Morgen', kurz=[], nacht=[], vergleiche=[], videos=[], fps=dict(satz='', orte=[]), bestaetigen=[], offen=dict(satz='', punkte=[]), helfer=dict(satz='', zeilen=[], ohne=[], ersparnis={}), reviews=dict(satz='', zeilen=[]), start=dict(schritte=[], anleitung=''))


def zeige(A): L, H = ms.pruefe(A); [print('LÜCKE  ', x) for x in L]; [print('Hinweis', x) for x in H]; print(f'{len(L)} Lücken' if L else 'KEINE LÜCKEN'); return L


def bau(A, name):
    if zeige(A) and name == 'index.html': return 1
    os.makedirs(SEITE + 'archiv', exist_ok=True); q = SEITE + 'index.html'
    if name == 'index.html' and os.path.exists(q): open(SEITE + 'archiv/index_' + time.strftime('%Y-%m-%d_%H%M', time.localtime(os.path.getmtime(q))) + '.html', 'w', encoding='utf-8').write(re.sub(r'((?:src|href|poster)=")(?![a-z]+:|[#/])', r'\1../', open(q, encoding='utf-8').read()))
    z = ms.baue(A, SEITE, name, name != 'index.html', DIENST)
    try: urllib.request.urlopen(DIENST + 'daten', timeout=2); ort = DIENST + name
    except OSError: ort = 'file:///' + z.lstrip('/'); print('dienst.py läuft nicht, Antwortknöpfe gehen so nicht')
    print(ort); return subprocess.run(['node', HIER + '/morgen_probe.mjs', ort, schau.P + 'probe'], timeout=58).returncode


if __name__ == '__main__':
    a = sys.argv[1:]
    if len(a) < 2: print(__doc__, '\n\nFelder:\n' + ms.FELDER); sys.exit()
    if a[0] == 'muster':
        if os.path.exists(a[1]): sys.exit('Die Datei gibt es schon.')
        json.dump(MUSTER, open(a[1], 'w', encoding='utf-8'), ensure_ascii=False, indent=1); sys.exit()
    A = json.load(open(a[1], encoding='utf-8'))
    if a[0] == 'pruefe': sys.exit(bool(zeige(A)))
    if a[0] == 'gesehen': A['bilder_gesehen'] = ms.gesehen_marke(A); json.dump(A, open(a[1], 'w', encoding='utf-8'), ensure_ascii=False, indent=1); print(len(A['bilder_gesehen']), 'Bilder vermerkt')
    if a[0] == 'bau':
        n = a[a.index('--entwurf') + 1] if '--entwurf' in a else 'index.html'
        if not re.fullmatch(r'[A-Za-z0-9_-]+\.html', n) or '--entwurf' in a and n == 'index.html': sys.exit('Dateiname nicht erlaubt')
        sys.exit(bau(A, n))
