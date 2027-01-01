# Vergleichsbilder und Vergleichsvideos löschen und alle 24 Stunden aufräumen
#   python -X utf8 schau_aufraeumen.py            Trockenlauf: zeigt nur, was gelöscht würde
#   python -X utf8 schau_aufraeumen.py --los      löscht wirklich
#   python -X utf8 schau_aufraeumen.py --behalten <name> | --freigeben <name>      Schau vom Aufräumen ausnehmen oder wieder freigeben
# Von selbst: Der Seitendienst (dienst.py) ruft taeglich() auf; gelöscht wird höchstens einmal in 24 Stunden. Der Knopf „Videos löschen“ der Bildschau geht über antworte().
# Gelöscht werden NUR: Schauen in Bildvergleich/<name> (von bildschau.py gebaut) und Rohfilme in den Filmordnern unten, beides älter als 24 Stunden, nicht auf „behalten“, nicht in der heutigen Morgenansicht.
# Verknüpfungen werden nie verfolgt. Alles andere, auch die Morgenseite, liegt außerhalb der erlaubten Ordner und ist zusätzlich gesperrt.
import glob, hmac, json, os, re, secrets, sys, time
P = os.environ.get('MORGEN_WURZEL', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'daten')).replace('\\', '/').rstrip('/') + '/'
SCHAU = P + 'Bildvergleich/'; FILME = ('Rohfilme',)
ARTEN = ('.mp4', '.png', '.jpg', '.html'); ALT = 24 * 3600; NAME = re.compile(r'[A-Za-z0-9_-]{1,64}')
TABU = ('morgenseite', 'archiv', 'sicherung')      # eigene Schätze hier ergänzen
MORGEN = ('Morgenseite/index.html', 'ausgabe*.json')      # was hier genannt wird, bleibt liegen
LOG = P + 'schau_aufraeumen.log'; UHR = P + 'schau_aufraeumen_zuletzt.txt'; ZEICHEN = P + 'seiten_zeichen.txt'
MERKMAL = 'id="buehne"'      # steht in jeder Seite von bildschau.py


def link(p): return os.path.islink(p) or os.path.isjunction(p)
def gleich(a, b): return os.path.normcase(os.path.realpath(a)) == os.path.normcase(os.path.abspath(b))
def protokoll(t): open(LOG, 'a', encoding='utf-8').write(time.strftime('%d.%m.%Y %H:%M:%S ') + t + '\n')


def erlaubt(p):
    """Letzte Sperre vor jedem Löschen: Der echte Ort muss in einem erlaubten Ordner liegen, ohne Verknüpfung auf dem Weg"""
    a = os.path.normcase(os.path.abspath(p)); r = os.path.normcase(os.path.realpath(p))
    if a != r or any(t in a for t in TABU): return False
    return any(a.startswith(os.path.normcase(os.path.abspath(P + o)) + os.sep) for o in ('Bildvergleich',) + FILME)


def weg(p):
    if link(p) or not erlaubt(p): raise ValueError('gesperrter Ort: ' + p)
    n = os.path.getsize(p)
    for v in range(8):      # der Browser lässt einen Film manchmal erst nach einem Augenblick los
        try: os.remove(p); return n
        except PermissionError:
            if v == 7: raise
            time.sleep(.3)


def ordner(name):
    """Ordner einer Schau oder ValueError mit einem Satz für die Seite"""
    if not isinstance(name, str) or not NAME.fullmatch(name): raise ValueError('Dieser Name ist nicht erlaubt.')
    z = SCHAU + name
    if not os.path.isdir(z): raise ValueError('Diese Schau gibt es nicht mehr.')
    if link(z) or not gleich(z, z) or not erlaubt(z + '/x'): raise ValueError('Dieser Ordner ist gesperrt.')
    try: ok = MERKMAL in open(z + '/index.html', encoding='utf-8').read()
    except OSError: ok = False
    if not ok: raise ValueError('In diesem Ordner liegt keine Bildschau.')
    return z


def inhalt(z): return [e for e in os.scandir(z) if not link(e.path) and e.is_file(follow_symlinks=False) and (e.name.lower().endswith(ARTEN) or e.name == 'behalten.txt')]


def loesche_schau(name, wer='Knopf'):
    z = ordner(name); n = b = 0; fest = []
    for e in sorted(inhalt(z), key=lambda e: e.name == 'index.html'):      # die Seite selbst zuletzt: Klemmt ein Film, bleibt sie benutzbar
        if e.name == 'index.html' and fest: break
        try: b += weg(e.path); n += e.name not in ('index.html', 'behalten.txt')
        except OSError: fest.append(e.name)
    if not fest and not os.listdir(z): os.rmdir(z)
    protokoll(f'{wer}: Schau {name} gelöscht, {n} Dateien, {b / 1e6:.0f} MB' + (f', noch offen: {", ".join(fest)}' if fest else ''))
    return dict(ok=not fest, dateien=n, mb=round(b / 1e6), fest=fest)


def behalte(name, an=True):
    z = ordner(name) + '/behalten.txt'
    if an: open(z, 'w', encoding='utf-8').write(time.strftime('Behalten seit %d.%m.%Y, %H:%M Uhr\n'))
    elif os.path.exists(z): weg(z)
    protokoll(f'Schau {name} ' + ('behalten' if an else 'wieder zum Aufräumen freigegeben')); return dict(ok=True, behalten=bool(an))


def gebraucht():
    """Text der heutigen Morgenansicht samt ihrer Zutaten der letzten zwei Tage"""
    t = ''
    for m in MORGEN:
        for f in glob.glob(P + m):
            if f.endswith('.html') or time.time() - os.path.getmtime(f) < 2 * 86400: t += open(f, encoding='utf-8', errors='replace').read()
    return t.replace('\\\\', '/').replace('\\', '/').lower()


def suche(jetzt=None):
    """-> Schauen [(name, Dateien, Bytes)], Filme [(Pfad, Bytes)], bleibt [(Name, Grund)]"""
    jetzt = jetzt or time.time(); text = gebraucht(); S = []; F = []; B = []
    for e in sorted(os.scandir(SCHAU), key=lambda e: e.name) if os.path.isdir(SCHAU) else []:
        try: z = ordner(e.name)
        except ValueError as x: B.append((e.name, str(x))); continue
        L = inhalt(z); alter = jetzt - max(q.stat().st_mtime for q in L)
        if os.path.exists(z + '/behalten.txt'): B.append((e.name, 'auf „behalten“'))
        elif re.search(r'(?:bildvergleich|schau)/' + re.escape(e.name.lower()) + r'(?![a-z0-9_-])', text): B.append((e.name, 'in der Morgenansicht'))
        elif alter < ALT: B.append((e.name, f'erst {alter / 3600:.0f} h alt'))
        else: S.append((e.name, sum(not q.name.startswith(('index.', 'behalten.')) for q in L), sum(q.stat().st_size for q in L)))
    for o in FILME:
        if not os.path.isdir(P + o) or link(P + o): continue
        for w, O, D in os.walk(P + o):
            O[:] = [x for x in O if not link(os.path.join(w, x))]
            for d in D:
                p = os.path.join(w, d).replace('\\', '/')
                if not d.lower().endswith(ARTEN) or link(p): continue
                if os.path.exists(os.path.join(w, 'behalten.txt')): B.append((p[len(P):], 'auf „behalten“')); continue
                if p[len(P):].lower() in text: B.append((p[len(P):], 'in der Morgenansicht')); continue
                if jetzt - os.path.getmtime(p) >= ALT: F.append((p, os.path.getsize(p)))
    return S, F, B


def lauf(los=False):
    S, F, B = suche(); mb = (sum(x[2] for x in S) + sum(x[1] for x in F)) / 1e6; fehl = []
    if los:
        for n, _, _ in S:
            try: q = loesche_schau(n, 'Aufräumer'); fehl += q['fest']
            except (OSError, ValueError) as x: fehl.append(f'{n}: {x}')
        for p, _ in F:
            try: weg(p)
            except (OSError, ValueError) as x: fehl.append(f'{p}: {x}')
        protokoll(f'Aufräumer: {len(S)} Schauen und {len(F)} Rohfilme oder Bilder gelöscht, {mb:.0f} MB; {len(B)} behalten' + (f'; nicht gelöscht: {"; ".join(fehl)[:300]}' if fehl else ''))
    return S, F, B, mb, fehl


def taeglich():
    """Für den Dauerdienst: höchstens einmal in 24 Stunden"""
    try: z = float(open(UHR).read())
    except (OSError, ValueError): z = 0
    if time.time() - z < ALT: return False
    lauf(True); open(UHR, 'w').write(str(time.time())); return True


# ---- für den lokalen Seitendienst ----
def zeichen():
    """Geheimes Zeichen dieses Rechners: steht nur in den Seiten, die der Dienst selbst ausliefert. Fremde Webseiten können es nicht lesen"""
    try: z = open(ZEICHEN).read().strip()
    except OSError: z = ''
    if len(z) < 32: z = secrets.token_hex(24); open(ZEICHEN, 'w').write(z)
    return z


def darf(h, port):
    eigen = (f'127.0.0.1:{port}', f'localhost:{port}')
    return h.client_address[0] == '127.0.0.1' and h.headers.get('Host') in eigen and h.headers.get('Origin') in tuple('http://' + x for x in eigen) and h.headers.get('X-See') == '1' and hmac.compare_digest((h.headers.get('X-Zeichen') or '').encode(), zeichen().encode())


def antworte(h, port, pfad, d):
    """POST /schau/loeschen und /schau/behalten -> (Antwort, Statuszahl)"""
    if not darf(h, port): return dict(fehler='Die Seite ist veraltet oder fremd. Bitte neu laden.'), 403
    try:
        if pfad == '/schau/loeschen': return loesche_schau(d.get('name')), 200
        if pfad == '/schau/behalten': return behalte(d.get('name'), d.get('an') is True), 200
    except ValueError as x: return dict(fehler=str(x)), 400
    except OSError as x: return dict(fehler='Eine Datei ist noch in Benutzung: ' + str(x)[:120]), 500
    return dict(fehler='unbekannt'), 404


def datei(h, p, art):
    """Datei mit Teilabruf ausliefern, damit man in Videos springen kann"""
    n = os.path.getsize(p); m = re.fullmatch(r'bytes=(\d*)-(\d*)', h.headers.get('Range') or ''); a, b = 0, n - 1
    if m and (m[1] or m[2]):
        a, b = (int(m[1]), min(int(m[2] or n - 1), n - 1)) if m[1] else (max(0, n - int(m[2])), n - 1)
        if a > b: h.send_response(416); h.send_header('Content-Range', f'bytes */{n}'); h.send_header('Content-Length', '0'); h.end_headers(); return
        h.send_response(206); h.send_header('Content-Range', f'bytes {a}-{b}/{n}')
    else: h.send_response(200)
    h.send_header('Content-Type', art); h.send_header('Accept-Ranges', 'bytes'); h.send_header('Content-Length', str(b - a + 1)); h.end_headers()
    try:
        with open(p, 'rb') as f:
            f.seek(a); rest = b - a + 1
            while rest > 0 and (s := f.read(min(rest, 1 << 18))): h.wfile.write(s); rest -= len(s)
    except (ConnectionError, TimeoutError): h.close_connection = True      # Seite geschlossen oder gesprungen


def zeige(h, pfad):
    """GET /schau/<name>/<datei>; True, wenn beantwortet"""
    m = re.fullmatch(r'/schau/([A-Za-z0-9_-]{1,64})(?:/([A-Za-z0-9_-]+\.(?:mp4|png|jpg|html))?)?', pfad)
    if not m: return False
    if not pfad.endswith('/') and not m[2]: h.send_response(301); h.send_header('Location', pfad + '/'); h.send_header('Content-Length', '0'); h.end_headers(); return True
    try: z = ordner(m[1])
    except ValueError: return False
    p = z + '/' + (m[2] or 'index.html')
    if not os.path.isfile(p) or link(p): return False
    if not p.endswith('.html'): datei(h, p, dict(mp4='video/mp4', png='image/png', jpg='image/jpeg')[p[-3:]]); return True
    b = open(p, encoding='utf-8').read().replace("const ZEICHEN='',BEHALTEN=false", f"const ZEICHEN='{zeichen()}',BEHALTEN={'true' if os.path.exists(z + '/behalten.txt') else 'false'}", 1).encode()
    h.send_response(200); h.send_header('Content-Type', 'text/html; charset=utf-8'); h.send_header('X-Frame-Options', 'DENY'); h.send_header('Content-Length', str(len(b))); h.end_headers(); h.wfile.write(b); return True


if __name__ == '__main__':
    A = sys.argv[1:]
    if A[:1] in (['--behalten'], ['--freigeben']): print(behalte(A[1], A[0] == '--behalten')); sys.exit()
    los = '--los' in A; S, F, B, mb, fehl = lauf(los)
    print('GELÖSCHT' if los else 'TROCKENLAUF, nichts gelöscht (mit --los wirklich löschen)')
    for n, k, b in S: print(f'  Schau {n}: {k} Dateien, {b / 1e6:.0f} MB')
    for p, b in F: print(f'  Film  {p[len(P):]}: {b / 1e6:.0f} MB')
    for n, g in B: print(f'  bleibt {n}: {g}')
    print(f'{len(S)} Schauen, {len(F)} Rohfilme oder Bilder, {mb:.0f} MB'); [print('  FEHLER', x) for x in fehl]
