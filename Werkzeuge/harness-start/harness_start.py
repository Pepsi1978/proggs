"""Startet beim Fortsetzen einer Sitzung den Harness, mit dem sie zuletzt gearbeitet hat, prüft ihn vollständig und meldet das Ergebnis. Für beliebig viele Harnesse (02.01.2027).
harness_start.py liste                         welche Harnesse gibt es, und läuft einer?
harness_start.py verbinde <Nummer> [Sitzung]   diese Sitzung gehört ab jetzt zu Harness <Nummer> (ohne Angabe: die laufende Sitzung)
harness_start.py start <Nummer>                starten, prüfen, melden
harness_start.py uebersicht <Nummer>           Helferübersicht dieses Harness öffnen
melde_start(sitzung) benutzt der Starthaken von Claude Code.
harnesse.json neben dieser Datei beschreibt jeden Harness: name, starten (Befehl, der alles Fehlende startet und je Teil eine Zeile ausgibt), laeuft und fehlt (Muster für diese Zeilen), sitzung (Teile, die nur die Sitzung selbst starten kann), ohne (Zeilen, die keine Teile sind), uebersicht (Befehl)."""
import json, os, re, subprocess, sys, time
HIER = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/'; LISTE = os.environ.get('HS_LISTE', HIER + 'harnesse.json'); MERK = os.environ.get('HS_MERK', os.path.expanduser('~/.claude/state/harness_sitzungen.json')).replace('\\', '/')
STILL = 0x08000000 if os.name == 'nt' else 0
def lies(p):
    try: return json.load(open(p, encoding='utf-8'))
    except (OSError, ValueError): return {}
def verbinde(nr, sitzung):
    if str(nr) not in lies(LISTE): raise SystemExit(f'Harness {nr} gibt es nicht. Vorhanden: ' + ', '.join(lies(LISTE)))
    d = lies(MERK); d[sitzung] = dict(harness=str(nr), seit=time.strftime('%d.%m.%Y, %H:%M')); os.makedirs(os.path.dirname(MERK), exist_ok=True)
    with open(MERK + '.neu', 'w', encoding='utf-8') as h: json.dump(d, h, ensure_ascii=False, indent=1)
    os.replace(MERK + '.neu', MERK)
def harness_von(sitzung): return (lies(MERK).get(sitzung or '') or {}).get('harness')


def start(nr, zeit=100):
    """-> dict(name, teile, laufen, neu, fehlen[], sitzung[], ausgabe). Zweimal: erst starten, dann nachsehen, ob wirklich alles läuft"""
    H = lies(LISTE)[str(nr)]; ab = time.time(); neu = 0; aus = ''
    for versuch in range(3):
        try: aus = subprocess.run(H['starten'], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=max(10, zeit - (time.time() - ab)), creationflags=STILL).stdout
        except (OSError, subprocess.TimeoutExpired) as x: return dict(name=H['name'], teile=0, laufen=0, neu=neu, fehlen=[f'Startprogramm gescheitert: {type(x).__name__}'], sitzung=[], ausgabe=aus)
        Z = [z for z in aus.split('\n') if re.search(H['teil'], z) and not re.search(H.get('ohne') or '(?!)', z)]; n = sum(bool(re.search(H['neu'], z)) for z in Z); neu += n; F = [z for z in Z if re.search(H['fehlt'], z)]
        if not n or time.time() - ab > zeit * .6: break
        time.sleep(4)      # frisch Gestartetes braucht einen Augenblick, dann wird noch einmal nachgesehen
    name = lambda z: re.sub(H['fehlt'], '', z).strip().split('  ')[0].strip(); S = [name(z) for z in F if re.search(H.get('sitzung') or '(?!)', z)]; F = [name(z) for z in F if not re.search(H.get('sitzung') or '(?!)', z)]
    return dict(name=H['name'], teile=len(Z), laufen=len(Z) - len(F) - len(S), neu=neu, fehlen=F, sitzung=S, ausgabe=aus)
def satz(r):
    if r['fehlen']: return f"⚠ {r['name']} läuft nur teilweise: {r['laufen']} von {r['teile']} Teilen. Es fehlt: " + ', '.join(r['fehlen'][:4])
    return f"✅ {r['name']} {'wurde gestartet' if r['neu'] else 'läuft'}: {r['laufen']} von {r['teile']} Teilen laufen" + (f", die übrigen startet Claude mit deiner ersten Nachricht ({', '.join(r['sitzung'][:3])})." if r['sitzung'] else ', vollständig.')
def melde_start(sitzung):
    """(Satz für den Nutzer, Text für Claude, Ergebnis) oder None, wenn die Sitzung zu keinem Harness gehört"""
    nr = harness_von(sitzung)
    if not nr: return None
    r = start(nr); return satz(r), f"Diese Sitzung gehört zu {r['name']} (Nummer {nr}). Aufgaben laufen nur über ihn, bis der Nutzer einen anderen nennt." + (f" Jetzt sofort selbst starten: {', '.join(r['sitzung'])}." if r['sitzung'] else ''), r


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a = sys.argv[1:]; was = a[0] if a else ''
    if was == 'liste': [print(f"{k}: {v['name']} · {v.get('wofuer', '')} · Sitzungen: {sum(x['harness'] == k for x in lies(MERK).values())}") for k, v in lies(LISTE).items()]
    elif was == 'verbinde' and len(a) > 1: s = a[2] if len(a) > 2 else os.environ.get('CLAUDE_CODE_SESSION_ID') or sys.exit('Sitzung unbekannt, bitte angeben'); verbinde(a[1], s); print(f'Sitzung {s[:8]}… gehört zu Harness {a[1]}')
    elif was == 'start' and len(a) > 1: print(satz(start(a[1])))
    elif was == 'uebersicht' and len(a) > 1: subprocess.Popen(lies(LISTE)[a[1]]['uebersicht'], creationflags=STILL); print('geöffnet')
    else: print(__doc__)
