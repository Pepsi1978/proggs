"""Startet beim Fortsetzen einer Sitzung den Harness, mit dem sie zuletzt gearbeitet hat, prüft ihn vollständig und meldet das Ergebnis. Für beliebig viele Harnesse (02.01.2027).
harness_start.py liste                         welche Harnesse gibt es, und läuft einer?
harness_start.py verbinde <Nummer> [Sitzung]   diese Sitzung gehört ab jetzt zu Harness <Nummer> (ohne Angabe: die laufende Sitzung)
harness_start.py start <Nummer>                starten, prüfen, melden
harness_start.py uebersicht <Nummer>           Helferübersicht dieses Harness öffnen
melde_start(sitzung) benutzt der Starthaken von Claude Code. „weiter“ ist ein zweiter Haken (SessionStart, resume, asyncRewake): Er wartet, bis der Start fertig ist, und weckt dann Claude, damit die Arbeit ohne Zutun des Nutzers beginnt.
harnesse.json neben dieser Datei beschreibt jeden Harness: name, starten (Befehl, der alles Fehlende startet, je Teil eine Zeile ausgibt und nur dann 0 zurückgibt, wenn er zu Ende lief; HS_ZEIT nennt ihm die Sekunden, die er hat), teil (Muster einer Teilzeile mit den Gruppen zustand und name), gut und neu (Zustände; alles Übrige gilt als fehlend, auch ein unbekannter), sitzung (Teile, die nur die Sitzung selbst starten kann), ohne (Zeilen, die keine Teile sind), uebersicht (Befehl), weiter (was Claude nach dem Fortsetzen zuerst tut)."""
import contextlib, json, os, re, subprocess, sys, time
HIER = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/'; LISTE = os.environ.get('HS_LISTE', HIER + 'harnesse.json'); MERK = os.environ.get('HS_MERK', os.path.expanduser('~/.claude/state/harness_sitzungen.json')).replace('\\', '/')
STILL = 0x08000000 if os.name == 'nt' else 0
class Kaputt(Exception): pass
def lies(p):
    """fehlende Datei = leer; unlesbare Datei = letzte Sicherung, sonst Kaputt. Nie still leer: Sonst startet der Harness nach einem Absturz nicht, und niemand merkt es"""
    for q in (p, p + '.sicher'):
        try:
            with open(q, encoding='utf-8') as h: d = json.load(h)
            if isinstance(d, dict): return d
        except (OSError, ValueError): pass
    if os.path.exists(p): raise Kaputt(os.path.basename(p))
    return {}
def lege(p, d, sicherung=False):
    os.makedirs(os.path.dirname(p), exist_ok=True); n = f'{p}.{os.getpid()}.neu'
    for z in (p, p + '.sicher') if sicherung else (p,):
        with open(n, 'w', encoding='utf-8') as h: json.dump(d, h, ensure_ascii=False, indent=1); h.flush(); os.fsync(h.fileno())
        for v in range(40):
            try: os.replace(n, z); break
            except PermissionError:      # ein Leser hält die Datei gerade offen
                if v == 39: raise
                time.sleep(.05)
@contextlib.contextmanager
def allein(name, warten):
    """Nur einer zur Zeit, über Prozesse hinweg. Das Betriebssystem löst die Sperre auch nach einem Absturz; nach warten Sekunden geht es trotzdem weiter"""
    os.makedirs(os.path.dirname(MERK), exist_ok=True); h = open(os.path.dirname(MERK) + f'/harness_{name}.sperre', 'a+b'); ab = time.time(); hat = False
    while not hat:
        try:
            h.seek(0)
            if os.name == 'nt': import msvcrt; msvcrt.locking(h.fileno(), msvcrt.LK_NBLCK, 1)
            else: import fcntl; fcntl.flock(h, fcntl.LOCK_EX | fcntl.LOCK_NB)
            hat = True
        except OSError:
            if time.time() - ab > warten: break
            time.sleep(.1)
    try: yield hat
    finally:
        if hat and os.name == 'nt': h.seek(0); msvcrt.locking(h.fileno(), msvcrt.LK_UNLCK, 1)
        h.close()
def verbinde(nr, sitzung):
    if str(nr) not in lies(LISTE): raise SystemExit(f'Harness {nr} gibt es nicht. Vorhanden: ' + ', '.join(lies(LISTE)))
    with allein('zuordnung', 10):
        try: d = lies(MERK)
        except Kaputt: os.replace(MERK, MERK + '.kaputt'); d = {}
        d[sitzung] = dict(harness=str(nr), seit=time.strftime('%d.%m.%Y, %H:%M')); lege(MERK, d, True)
def harness_von(sitzung): return (lies(MERK).get(sitzung or '') or {}).get('harness')


def start(nr, zeit=100):
    """-> dict(name, teile, laufen, neu, fehlen[], sitzung[], ausgabe). So oft, bis nichts mehr frisch gestartet wird und die Prüfung zu Ende lief, höchstens zeit Sekunden. Zwei Sitzungen zugleich starten nacheinander, nicht doppelt"""
    H = lies(LISTE).get(str(nr)); ab = time.time(); neu = set(); aus = ''; Z = []; grund = ''
    if not H: return dict(name=f'Harness {nr}', teile=0, laufen=0, neu=0, fehlen=['kein Eintrag in harnesse.json'], sitzung=[], ausgabe='')
    with allein(f'start{nr}', zeit * .6):
        for versuch in range(4):
            rest = max(10, zeit - (time.time() - ab))
            try: p = subprocess.run(H['starten'], stdin=subprocess.DEVNULL, capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=rest, creationflags=STILL, env={**os.environ, 'HS_ZEIT': str(int(rest * .7))}); aus = p.stdout or ''; rc = p.returncode; grund = '' if not rc else ((p.stderr or '').strip().split('\n')[-1] or next((z for z in aus.split('\n') if 'ABGEBROCHEN' in z), '') or f'Rückgabe {rc}')[:160]
            except (OSError, subprocess.TimeoutExpired) as x: rc = 1; grund = type(x).__name__
            Z = [(m['zustand'].strip(), m['name'].strip()) for m in (re.search(H['teil'], z) for z in aus.split('\n')) if m and not re.search(H.get('ohne') or '(?!)', m[0])]; frisch = {n for z, n in Z if re.fullmatch(H['neu'], z)}; neu |= frisch
            if not frisch and not rc or time.time() - ab > zeit * .7 or versuch == 3 or rc and not Z and versuch: break      # abgestürzt ohne eine Zeile: ein zweiter Versuch genügt
            time.sleep(4)      # frisch Gestartetes braucht einen Augenblick, dann wird noch einmal nachgesehen
    F = [n if z else n for z, n in Z if not re.fullmatch(H['gut'], z)]; S = [n for n in F if re.search(H.get('sitzung') or '(?!)', n)]; F = [n for n in F if n not in S]
    if grund or not Z: F.insert(0, 'Startprüfung nicht zu Ende gelaufen' + (f' ({grund})' if grund else ', keine Teile gemeldet'))
    return dict(name=H['name'], teile=len(Z), laufen=len(Z) - len([n for n in F if n in {x for _, x in Z}]) - len(S), neu=len(neu), fehlen=F, sitzung=S, ausgabe=aus)
def satz(r):
    if r['fehlen']: return f"⚠ {r['name']} läuft nur teilweise: {r['laufen']} von {r['teile']} Teilen. Es fehlt: " + ', '.join(r['fehlen'][:4])
    return f"✅ {r['name']} {'wurde gestartet' if r['neu'] else 'läuft'}: {r['laufen']} von {r['teile']} Teilen laufen" + (f", die übrigen startet Claude mit deiner ersten Nachricht ({', '.join(r['sitzung'][:3])})." if r['sitzung'] else ', vollständig.')
def zeichen(sitzung): return os.path.dirname(MERK) + '/harness_gestartet/' + re.sub(r'[^\w-]', '_', sitzung) + '.json'      # je Sitzung eine Datei: In einer gemeinsamen überschrieb die zweite Sitzung das Zeichen der ersten
def fertig(sitzung, text):      # Zeichen für den zweiten Haken: Der Start dieser Sitzung ist durch
    lege(zeichen(sitzung), dict(sitzung=sitzung, zeit=time.time(), satz=text))
    for x in os.scandir(os.path.dirname(zeichen(sitzung))):
        if time.time() - x.stat().st_mtime > 7 * 86400: os.remove(x.path)
def weiter(e, warten=150):
    """Text, mit dem Claude nach dem Fortsetzen geweckt wird, oder None. Der erste Haken darf 120 s brauchen, dieser 180 s"""
    if e.get('source') != 'resume' or not e.get('session_id'): return None
    ab = time.time(); mehr = ''
    try:
        nr = harness_von(e['session_id'])
        if not nr: return None
        mehr = (lies(LISTE).get(nr) or {}).get('weiter', '')
    except Kaputt as x: q = dict(satz=f'⚠ Harness nicht gestartet: {x} ist unlesbar. Datei ansehen und berichtigen.')
    else:
        while time.time() - ab < warten:
            try: q = lies(zeichen(e['session_id']))
            except Kaputt: q = {}
            if q.get('zeit', 0) > ab - 30: break
            time.sleep(1)
        else: q = dict(satz=f'⚠ Harness {nr}: Der Start meldete sich nach {warten} Sekunden noch nicht. Zuerst harness_start.py start {nr} ausführen.')
    return f"Automatischer Hinweis des Starthakens, keine Nachricht des Nutzers. {q['satz']}\nDie Sitzung wurde fortgesetzt, der Nutzer erwartet, dass die Arbeit jetzt ohne weitere Eingabe beginnt. " + (mehr or 'Starte zuerst die Teile, die nur du starten kannst, und arbeite dann am letzten Stand weiter.')
def melde_start(sitzung):
    """(Satz für den Nutzer, Text für Claude, Ergebnis) oder None, wenn die Sitzung zu keinem Harness gehört. Geht etwas schief, steht das im Satz, nie Schweigen"""
    try:
        nr = harness_von(sitzung)
        if not nr: return None
        r = start(nr)
    except Kaputt as x: s = f'⚠ Harness nicht gestartet: {x} ist unlesbar.'; return s, s + ' Datei ansehen, berichtigen, dann harness_start.py verbinde <Nummer> und start <Nummer>.', dict(ausgabe='', fehlen=[str(x)], sitzung=[])
    fertig(sitzung, satz(r)); return satz(r), f"Diese Sitzung gehört zu {r['name']} (Nummer {nr}). Aufgaben laufen nur über ihn, bis der Nutzer einen anderen nennt." + (f" Jetzt sofort selbst starten: {', '.join(r['sitzung'])}." if r['sitzung'] else ''), r


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a = sys.argv[1:]; was = a[0] if a else ''
    if was == 'liste': [print(f"{k}: {v['name']} · {v.get('wofuer', '')} · Sitzungen: {sum(x['harness'] == k for x in lies(MERK).values())}") for k, v in lies(LISTE).items()]
    elif was == 'verbinde' and len(a) > 1: s = a[2] if len(a) > 2 else os.environ.get('CLAUDE_CODE_SESSION_ID') or sys.exit('Sitzung unbekannt, bitte angeben'); verbinde(a[1], s); print(f'Sitzung {s[:8]}… gehört zu Harness {a[1]}')
    elif was == 'start' and len(a) > 1: r = start(a[1]); print(satz(r)); sys.exit(bool(r['fehlen']))
    elif was == 'weiter':
        try: e = json.load(sys.stdin)
        except ValueError: e = {}
        t = weiter(e)
        if t: sys.stderr.reconfigure(encoding='utf-8'); sys.stderr.write(t); sys.exit(2)      # Rückgabe 2 weckt Claude
    elif was == 'uebersicht' and len(a) > 1: subprocess.Popen(lies(LISTE)[a[1]]['uebersicht'], creationflags=STILL); print('geöffnet')
    else: print(__doc__)
