# Warteschlange der fünf kostenlosen Helfer, für jedes Unreal-Projekt. Läuft dauernd, ein Platz je Modell: vier über frei.sh (OpenCode, Sandbox), „ultra“ = Nemotron 3 Ultra über frei_openrouter.py (nur Text hinein und heraus).
# Einrichten: README.md in diesem Ordner. Pfade: Umgebung FREI_ORDNER (Sandbox), FREI_PROJEKT (Projektwurzel), FREI_QUELLE (C++-Quellordner), FREI_ZWISCHEN (dort liegt helferwacht_alarm.jsonl).
# Auftrag: <FREI_ORDNER>/schlange/<hy4|deepseek|muse|mimo|ultra>/<Rang>_<thema>.md, Kopfzeilen „DATEIEN: <Pfad> <Pfad>“ (ohne Leerzeichen im Pfad) und „ZEIT: <Sekunden>“, danach der Text.
# Ergebnis: <FREI_ORDNER>/antworten/<thema>_<modell>.md, Buch <FREI_ORDNER>/schlange/buch.txt. Gemeldet wird gesammelt, sobald nichts mehr läuft und wartet (Alarm „FREIE HELFER FERTIG“).
# RUND UM DIE UHR: Ist die Schlange eines Modells leer, prüft es den Programmcode des Spiels stückweise. Jeden Fund versucht ein ANDERES Modell zu widerlegen; nur doppelt Bestätigtes steht in Protokolle/FREIE_BEFUNDE.md (Alarm „FREIE HELFER BEFUNDE“, gesammelt). Ungeprüft, bis die Leitung zugestimmt hat.
# Grenze des kostenlosen Plans: Auftrag bleibt liegen, neuer Versuch nach 15, 30, dann alle 60 min. Dateien mit persönlichen Angaben, Kennzeichen oder Schlüsseln werden übergangen (SPERRE).
# python -X utf8 frei_schlange.py          dauernd · stand  zeigt Lage · Neue Fassung laden: Datei NEUSTART anlegen, warten bis lebt.txt weg ist, Startskript. Pause: Datei <FREI_ORDNER>/schlange/PAUSE anlegen
import glob, hashlib, json, os, re, subprocess, sys, threading, time
W = os.environ.get('FREI_ORDNER', 'D:/freie_helfer').rstrip('/') + '/'; P = os.environ['FREI_PROJEKT'].rstrip('/') + '/'; Z = os.environ.get('FREI_ZWISCHEN', P + 'Zwischenspeicher').rstrip('/') + '/'; HIER = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/'
S = W + 'schlange/'; BASH = 'C:/Program Files/Git/bin/bash.exe'; LEBT = S + 'lebt.txt'; BUCH = S + 'buch.txt'; ALARM = Z + 'helferwacht_alarm.jsonl'
M = {'hy4': 'hy4-flash-free', 'deepseek': 'deepseek-v4.1-flash-free', 'muse': 'muse-ember-1.1-free', 'mimo': 'mimo-v2.6-flash-free', 'ultra': 'nemotron-ultra-free'}
VOR = ('WICHTIG: Du hast nur die Werkzeuge glob, grep und read. Befehle, Schreiben und Netz sind gesperrt, versuche es nicht. Alle nötigen Dateien liegen in deinem Ordner, mehr gibt es nicht. '
       'Stelle keine Fragen. Lies die Dateien einmal und schreib dann sofort die vollständige Antwort. Du MUSST mit der Zeile „LISTE FERTIG“ enden.\n')
VORTEXT = ('WICHTIG: Du hast keine Werkzeuge. Alle nötigen Dateien stehen vollständig unten im Text, mehr gibt es nicht. Stelle keine Fragen, nenne Zeilennummern nur, wenn du sie im Text siehst. Schreib die vollständige Antwort. Du MUSST mit der Zeile „LISTE FERTIG“ enden.\n')
lock = threading.Lock(); laeuft = {}; runde = []; QUELLE = os.environ.get('FREI_QUELLE', P + 'Source'); DAUER = S + 'dauer.json'; LISTE = P + 'Protokolle/FREIE_BEFUNDE.md'; STUECK = 4500; neu = []; neuab = [0.]
WORTE = [w.strip() for w in open(W + 'sperrwoerter.txt', encoding='utf-8') if w.strip()] if os.path.exists(W + 'sperrwoerter.txt') else []      # Namen, Adressen, Ordner: eine Angabe je Zeile, bleibt auf dem Rechner
SPERRE = re.compile('|'.join([r'@gmail|api[_-]?key\s*=|sk-ant|[A-ZÄÖÜ]{1,3}-[A-Z]{1,2} ?\d{2,4}\b'] + [re.escape(w) for w in WORTE]), re.I); NAMSPERRE = re.compile(r'kennz|marke', re.I); GRENZE = re.compile(r'rate.?limit|quota|\b429\b|too many requests|usage limit|free.{0,20}(limit|exceed)', re.I)

def uhr(): return time.strftime('%d.%m. %H:%M:%S')
def buch(t):
    with lock:
        with open(BUCH, 'a', encoding='utf-8') as h: h.write(f'{uhr()} {t}\n')
def melde(art, text):
    with open(ALARM, 'a', encoding='utf-8') as h: h.write(json.dumps({'zeit': uhr(), 'art': art, 'name': 'Freie Helfer', 'helfer': 'Warteschlange', 'text': text}, ensure_ascii=False) + '\n')
def wartend(k): return sorted(f for f in os.listdir(S + k) if f.endswith('.md'))
def belegt(modell):      # läuft dieses Modell schon außerhalb der Schlange? (je Modell eine Datenbank, nie zwei zugleich)
    r = subprocess.run(['powershell', '-NoProfile', '-Command', "(Get-CimInstance Win32_Process -Filter \"Name='opencode.exe'\").CommandLine"], capture_output=True, text=True, encoding='utf-8', errors='replace', creationflags=0x08000000)
    return f'opencode/{modell}' in (r.stdout or '')

def rufe(k, thema, text, dat, zeit):      # ein Lauf in der Sandbox: (Antwort, Protokollende, Hülle)
    auf = f'{S}laufend/{k}_{thema}.md'; open(auf, 'w', encoding='utf-8').write((VORTEXT if k == 'ultra' else VOR) + text); laeuft[k] = thema; ab = time.time(); a = f'{W}antworten/{thema}_{M[k]}.md'; os.path.exists(a[:-3] + '.log') and k == 'ultra' and os.remove(a[:-3] + '.log')
    ruf = [sys.executable, '-I', '-X', 'utf8', HIER + 'frei_openrouter.py', thema, auf, *dat] if k == 'ultra' else [BASH, HIER + 'frei.sh', M[k], thema, auf, *dat]
    try:
        prot = f'{W}daten/{M[k]}/opencode/log/opencode.log'; ab0 = os.path.getsize(prot) if os.path.exists(prot) else 0; grenze = False
        with open(S + f'laufend/{k}_huelle.txt', 'w+', encoding='utf-8') as hu:
            r = subprocess.Popen(ruf, stdout=hu, stderr=subprocess.STDOUT, env={**os.environ, 'ZEIT': zeit, 'FREI_MODELL': M[k]}, creationflags=0x08000000)
            while r.poll() is None:      # OpenCode wartet an der Grenze des kostenlosen Plans still bis zum Zeitlimit, die Meldung steht nur im Protokoll
                time.sleep(3)
                if not grenze and os.path.exists(prot):
                    n = os.path.getsize(prot); h = open(prot, 'rb'); h.seek(ab0 if n >= ab0 else 0); grenze = b'Free usage limit' in h.read(); h.close()
                    if grenze: subprocess.run(['powershell', '-NoProfile', '-Command', f"Get-CimInstance Win32_Process -Filter \"Name='opencode.exe'\" | ? {{ $_.CommandLine -match 'run --pure -m opencode/{M[k]} --title' }} | % {{ Stop-Process -Id $_.ProcessId -Force }}"], creationflags=0x08000000)
            hu.seek(0); huelle = hu.read()
        if grenze: return '', 'Free usage limit', huelle
        q = re.sub(r'\x1b\[[0-9;]*m', '', open(a, encoding='utf-8', errors='replace').read()) if os.path.exists(a) and os.path.getmtime(a) >= ab - 2 else ''
        l = a[:-3] + '.log'; log = open(l, encoding='utf-8', errors='replace').read()[-1500:] if os.path.exists(l) else ''
        if k == 'ultra': log = 'Free usage limit' if not q and log.startswith('HTTP') else ''      # überlastet oder Tageslimit: Auftrag bleibt liegen
        return q, log, huelle
    finally: os.path.exists(auf) and os.remove(auf); laeuft.pop(k, None)

def auftrag(k):      # erster Auftrag der Leitung; True = erledigt, False = keiner da, None = Grenze erreicht
    L = wartend(k)
    if not L or time.time() - os.path.getmtime(S + k + '/' + L[0]) < 3: return False
    f = L[0]; thema = re.sub(r'^\d+_', '', f[:-3]); t = open(S + k + '/' + f, encoding='utf-8').read(); dat = []; zeit = '600'
    while (m := re.match(r'(DATEIEN|ZEIT):[ \t]*(.*)\n', t)):
        if m[1] == 'ZEIT': zeit = str(int(m[2]))
        else: dat = m[2].split()
        t = t[m.end():]
    ab = time.time(); q, log, h = rufe(k, thema, t, dat, zeit)
    if len(q.strip()) < 40 and GRENZE.search(log): return None
    os.replace(S + k + '/' + f, f"{S}fertig/{time.strftime('%d%H%M%S')}_{k}_{f}")
    e = f'{k} {thema}: ' + ('vollständig' if 'LISTE FERTIG' in q[-200:] else 'OHNE SCHLUSSZEILE') + f', {time.time() - ab:.0f} s, {len(q)} Zeichen' + (' ' + h.strip()[:120] if 'HALT' in h else ''); buch(e); runde.append(e); return True

def lese(): return json.load(open(DAUER, encoding='utf-8')) if os.path.exists(DAUER) else {}
def merke(key, **w):
    with lock:
        d = lese(); d.setdefault(key, {}).update(w); t = DAUER + '.neu'; json.dump(d, open(t, 'w', encoding='utf-8'), ensure_ascii=False, indent=0); os.replace(t, DAUER)
def stuecke():      # zuletzt geänderte Dateien zuerst; Schlüssel hängt am Inhalt, geänderter Code kommt also von selbst wieder dran
    F = sorted((f for e in ('cpp', 'h') for f in glob.glob(f'{QUELLE}/**/*.{e}', recursive=True)), key=os.path.getmtime, reverse=True)
    for f in F:
        t = open(f, encoding='utf-8', errors='replace').read()
        if NAMSPERRE.search(os.path.basename(f)) or SPERRE.search(t): continue
        a = 1; blk = []; n = 0; Z_ = t.split('\n')
        for i, z in enumerate(Z_, 1):
            blk.append(f'{i}: {z}'); n += len(z) + 1
            if n >= STUECK and (z.startswith('}') or n >= STUECK * 1.5) or i == len(Z_):
                q = '\n'.join(blk)
                if n > 400: yield f'{os.path.basename(f)}:{a}-{i}:' + hashlib.sha256(q.encode()).hexdigest()[:10], f, q
                blk = []; n = 0; a = i + 1
reserviert = set(); GR = {k: {'bis': 0., 'stufe': 0} for k in M}      # Die Grenze gilt je Modell (30.12.2026, 12:53: Muse arbeitete, während MiMo gesperrt war)
def dauer(k):      # erst fremde Funde widerlegen, dann neues Stück prüfen
    with lock:
        d = lese(); wahl = None
        for key, f, q in stuecke():
            e = d.get(key, {}); s = e.get('stufe', 0)
            if key in reserviert or k in e.get('leer', []): continue
            if s == 1 and e['finder'] != k: wahl = (key, f, q, e); break
            if s == 0 and wahl is None: wahl = (key, f, q, e)
        if not wahl: return False
        key, f, q, e = wahl; reserviert.add(key)
    try:
        T = f'{S}teile/{k}/'; os.makedirs(T, exist_ok=True); n = os.path.basename(f); c = T + 'stueck_' + n + '.txt'; open(c, 'w', encoding='utf-8').write(q); dat = [c]; kopf = f[:-3] + 'h' if f.endswith('.cpp') else ''
        if kopf and os.path.exists(kopf) and os.path.getsize(kopf) < 12000 and not SPERRE.search(open(kopf, encoding='utf-8', errors='replace').read()): dat.append(kopf)
        lage = f'Die Datei stueck_{n}.txt ist ein Ausschnitt (mit Zeilennummern) aus {n}, C++ für ein Spiel in Unreal Engine 5. Außerhalb des Ausschnitts gibt es weiteren Code, den du nicht siehst; was dort steht, darfst du nicht als fehlend melden. '
        if e.get('stufe') == 1:
            a, log, _ = rufe(k, 'dauer_gegen', lage + 'Ein anderer Prüfer meldet diese Fehler:\n' + '\n'.join(f'{i}. {b}' for i, b in enumerate(e['befunde'], 1)) + '\nVersuche jeden am Code zu WIDERLEGEN. Je Nummer eine Zeile: „BESTÄTIGT <Nummer> | <Beleg mit Zeile>“ nur, wenn der Fehler aus dem gezeigten Code sicher folgt, sonst „WIDERLEGT <Nummer> | <Grund>“.', dat, '600')
        else: a, log, _ = rufe(k, 'dauer_suche', lage + 'Suche echte Fehler: Absturz, falsches Ergebnis, hängender Zustand, Zeiger auf Gelöschtes, Teilen durch null, Verhalten bei niedriger Bildrate, Laden und Kartenwechsel. Kein Stil, keine Vermutung über unsichtbaren Code. Höchstens 4 Befunde, je eine Zeile: „BEFUND | <Zeile> | <Sicherheit in Prozent> | <Ablauf bis zum Fehler> | <kleinste Korrektur>“. Gibt es keinen, schreib „KEIN FEHLER“. Erfinde nichts.', dat, '600')
        if len(a.strip()) < 40 and GRENZE.search(log): return None
        if 'LISTE FERTIG' not in a[-300:]: merke(key, leer=e.get('leer', []) + [k]); buch(f'{k} dauer {key}: ohne Schlusszeile'); return True
        if e.get('stufe') == 1:
            ja = [(int(m[1]), m[2].strip()) for m in re.finditer(r'BESTÄTIGT\W*(\d+)\W*\|(.*)', a) if 0 < int(m[1]) <= len(e['befunde'])]; merke(key, stufe=2, gegen=k, bestaetigt=ja); buch(f"{k} dauer {key}: {len(ja)} von {len(e['befunde'])} bestätigt")
            for i, g in ja:
                b = f"- [ ] {time.strftime('%d.%m. %H:%M')} **{n}** {e['befunde'][i - 1]} · bestätigt von {k} (gefunden von {e['finder']}): {g[:300]}"; neu.append(b)
                with lock:
                    kopfz = '' if os.path.exists(LISTE) else '# Funde der freien Helfer, von zwei Modellen bestätigt, von der Leitung NOCH NICHT geprüft\nHaken setzen: [x] behoben, [-] widerlegt.\n\n'
                    with open(LISTE, 'a', encoding='utf-8') as h: h.write(kopfz + b + '\n')
        else:
            B = [z.strip(' -*').split('|', 1)[1].strip()[:700] for z in a.split('\n') if re.match(r'[\s\-*\d.]*BEFUND\s*\|', z)][:4]; B = [b for b in B if not re.search(r'\|\s*\**([0-5]?\d)\s*%?\**\s*\|', b)]; merke(key, stufe=1 if B else 3, finder=k, befunde=B); buch(f'{k} dauer {key}: {len(B)} Funde')
        return True
    finally: reserviert.discard(key)

def arbeite(k):
    warte = 0
    while True:
        time.sleep(4)
        try:
            if time.time() < max(warte, GR[k]['bis']) or os.path.exists(S + 'PAUSE') or os.path.exists(S + 'NEUSTART') or k == 'ultra' and os.path.exists(S + 'PAUSE_OPENROUTER') or k != 'ultra' and belegt(M[k]): continue
            r = auftrag(k)
            if r is False and not os.path.exists(S + 'KEINE_DAUER'): r = dauer(k); r and time.sleep(15)
            if r is None:
                g = GR[k]; g['bis'] = time.time() + (900, 1800, 3600)[min(g['stufe'], 2)]; g['stufe'] += 1; buch(f"{k}: Grenze des kostenlosen Plans, neuer Versuch {time.strftime('%H:%M', time.localtime(g['bis']))}")
                if g['stufe'] == 1 and all(q['stufe'] for q in GR.values()): melde('FREIE HELFER AM LIMIT', 'alle; Aufträge bleiben liegen, jeder versucht es nach 15, 30, dann alle 60 min von selbst')
            elif r:
                if GR[k]['stufe']: GR[k]['stufe'] = 0; buch(f'{k}: Grenze vorbei')
        except Exception as x: laeuft.pop(k, None); buch(f'{k} FEHLER {x!r}'[:300]); warte = time.time() + 60

if __name__ == '__main__':
    for d in (*M, 'laufend', 'fertig'): os.makedirs(S + d, exist_ok=True)
    if sys.argv[1:] == ['stand']:
        print('Lebenszeichen vor', round(time.time() - os.path.getmtime(LEBT)) if os.path.exists(LEBT) else '-', 's |', open(LEBT, encoding='utf-8').read() if os.path.exists(LEBT) else ''); print(''.join(open(BUCH, encoding='utf-8').readlines()[-12:]) if os.path.exists(BUCH) else ''); sys.exit()
    if os.path.exists(LEBT) and time.time() - os.path.getmtime(LEBT) < 25: print('läuft schon'); sys.exit()
    for k in M: threading.Thread(target=arbeite, args=(k,), daemon=True).start()
    while True:
        if os.path.exists(S + 'NEUSTART') and not laeuft: os.remove(S + 'NEUSTART'); os.remove(LEBT); buch('beendet für Neustart'); os._exit(0)      # Datei NEUSTART: laufende Aufträge zu Ende, dann Schluss; das Startskript startet neu
        n = {k: len(wartend(k)) - (not laeuft.get(k, 'dauer_').startswith('dauer_')) for k in M}
        with open(LEBT, 'w', encoding='utf-8') as h: h.write(f"{uhr()} läuft: {', '.join(f'{k} {v}' for k, v in laeuft.items()) or '-'}" + (' | GRENZE: ' + ', '.join(f"{k} bis {time.strftime('%H:%M', time.localtime(g['bis']))}" for k, g in GR.items() if time.time() < g['bis']) if any(time.time() < g['bis'] for g in GR.values()) else '') + " | wartet: " + ', '.join(f'{k} {v}' for k, v in n.items()))
        if neu and (len(neu) >= 8 or neuab[0] and time.time() - neuab[0] > 7200): melde('FREIE HELFER BEFUNDE', f'{len(neu)} neue, von zwei Modellen bestätigte Funde in Protokolle/FREIE_BEFUNDE.md: am Quelltext prüfen, echte beheben'); neu.clear(); neuab[0] = 0
        elif neu and not neuab[0]: neuab[0] = time.time()
        if runde and not sum(n.values()) and not [v for v in laeuft.values() if not v.startswith('dauer_')]: t = ' · '.join(runde); runde.clear(); melde('FREIE HELFER FERTIG', t[:560] + ' | Stichprobe machen, neue Aufträge nachlegen')
        time.sleep(5)
