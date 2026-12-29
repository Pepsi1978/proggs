"""Partner-Schlange: gibt Astra und Neon rund um die Uhr Arbeit (Realitätsagenten, Recherchen, Teilaufgaben), so viel, wie das Kontingent verlangt.
   python -X utf8 partner_schlange.py dauer                         Dauerprozess (startet partner_schlange_start.ps1)
   python -X utf8 partner_schlange.py stand                         was wartet, läuft, ist fertig
   python -X utf8 partner_schlange.py fuellen <neon|astra> [Thema …]      nächste Runde aus der Themenliste einreihen (realitaetsagenten.md im Projekt, sonst vorlagen/realitaetsagenten.md)
   Aufträge: <Zwischenspeicher>/partner_schlange/<neon|astra>/<Rang>_<thema>.md, kleinster Rang zuerst. Danach laeuft/, dann fertig/ oder gescheitert/. Dasselbe Thema läuft nie doppelt.
   Zahl gleichzeitiger Aufträge: schlange.gleichzeitig je Lage aus dem Kontingentwächter. Keine neuen bei GRENZE, bei vollem 5-Stunden-Fenster und solange die Datei PARTNER_PAUSE im Zwischenspeicher liegt.
   Meldet „WACHT: PARTNER FERTIG / OHNE ANTWORT / PAUSE / SCHLANGE LEER“. Die Leitung prüft jedes Ergebnis selbst."""
import json
import os
import re
import shutil
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from einstellungen import E, P, Z, hier
from partner import belegt, ordner_fuer

S = Z + 'partner_schlange/'; LEBT = Z + 'partner_schlange_lebt.txt'; ALARM = Z + 'helferwacht_alarm.jsonl'; LAGE = Z + 'kontingentlage.json'
Q = E['schlange']; KIS = [k for k in ('neon', 'astra') if k in E['kontingent']['quellen']]; NAME = {k: E['partner'][k]['anzeige'] for k in ('neon', 'astra')}


def melde(art, name, text):
    with open(ALARM, 'a', encoding='utf-8') as f:
        f.write(json.dumps(dict(zeit=time.strftime('%d.%m.%Y %H:%M:%S'), art=art, name=name, helfer='Partner-Schlange', text=text[:480]), ensure_ascii=False) + '\n')


def platz():
    """Schutz für Unreal: nur wenn genug Speicher frei ist, startet etwas Neues (letzte Zeile der Rechnerwacht, höchstens 5 min alt; ohne Messwert kein Verbot)"""
    p = Z + 'rechnerwacht.csv'; G = Q['platz']
    try:
        if time.time() - os.path.getmtime(p) > 300:
            return True
        with open(p, encoding='utf-8') as f:
            L = f.read().splitlines()
        w = dict(zip(L[0].split(';'), L[-1].split(';')))
        return float(w['ram_frei']) >= G['ram_frei_gb'] and float(w['zusage']) <= G['zusage_prozent'] and float(w['vram']) <= G['vram_gb']
    except (OSError, ValueError, KeyError, IndexError):
        return True


def darf(k):
    """wie viele Aufträge dürfen bei dieser KI gerade zugleich laufen?"""
    if os.path.exists(Z + 'PARTNER_PAUSE') or not platz():
        return 0
    lage, kurz = 'nicht lesbar', None
    try:
        if time.time() - os.path.getmtime(LAGE) < 1800:
            with open(LAGE, encoding='utf-8') as f:
                j = json.load(f)[k]
            lage, kurz = j['lage'], j['kurz']
    except (OSError, ValueError, KeyError):
        pass
    return 0 if kurz is not None and kurz >= 95 else Q['gleichzeitig'][k].get(lage, 1)


def offen(k):
    o = S + k; L = [f for f in os.listdir(o) if f.endswith('.md')] if os.path.isdir(o) else []
    return sorted(L, key=lambda f: (int(m[1]) if (m := re.match(r'(\d+)_', f)) else 999, f))


def thema(f):
    return re.sub(r'[^\w-]', '-', re.sub(r'^\d+_', '', f[:-3]))


def themenliste():
    """## <thema> | <neon|astra|beide> | <Rang>, darunter der Auftrag; der Abschnitt „## GEMEINSAM“ gilt für jedes Thema"""
    eigene = P + 'realitaetsagenten.md'
    with open(eigene if os.path.exists(eigene) else hier + 'vorlagen/realitaetsagenten.md', encoding='utf-8') as f:
        teile = re.split(r'^## ', f.read(), flags=re.M)[1:]
    gemeinsam = ''; L = []
    for t in teile:
        kopf, _, text = t.partition('\n'); q = [x.strip() for x in kopf.split('|')]
        if q[0] == 'GEMEINSAM':
            gemeinsam = text.strip()
        elif len(q) == 3:
            L.append((q[0], q[1], int(q[2]), text.strip()))
    return gemeinsam, L


def fuellen(k, wahl=()):
    os.makedirs(S + k, exist_ok=True); gemeinsam, L = themenliste(); neu = []; unbekannt = set(wahl) - {q[0] for q in L}
    if unbekannt:
        raise SystemExit('Thema nicht in der Liste: ' + ', '.join(sorted(unbekannt)))
    for t, wer, rang, text in L:
        if wahl and t not in wahl or not wahl and wer not in (k, 'beide') or any(thema(f) == t for f in offen(k)) or os.path.exists(S + f'laeuft/{k}_{rang}_{t}.md'):
            continue
        o = ordner_fuer(k, t); runde = 1 + (len([f for f in os.listdir(o) if re.match(r'antwort_schlange_.*\.md$', f)]) if os.path.isdir(o) else 0)
        with open(S + f'{k}/{rang}_{t}.md', 'w', encoding='utf-8', newline='\n') as f:
            f.write(f'# {t}, Runde {runde}\nProjekt {E["projekt"]}, {P}, Unreal {E["unreal"]["version"] or "(Fassung siehe Projekt)"}. Dein Ergebnis: ergebnis_{t}_runde{runde}.md in deinem Ordner.\n\n{text}\n\n{gemeinsam}\n')
        neu.append(f'{rang}_{t}')
    return neu


def starten(k, f):
    t = thema(f); o = ordner_fuer(k, t); n = 'schlange_' + time.strftime('%Y%m%d_%H%M%S'); os.makedirs(o, exist_ok=True)
    shutil.copyfile(S + f'{k}/{f}', o + n + '.md'); a = dict(k=k, f=f, t=t, n=n, ab=time.time())
    os.replace(S + f'{k}/{f}', S + f'laeuft/{k}_{f}')
    with open(S + f'laeuft/{k}_{f}.json', 'w', encoding='utf-8') as g:
        json.dump(a, g, ensure_ascii=False)
    with open(o + n + '.txt', 'w', encoding='utf-8') as aus:
        a['p'] = subprocess.Popen([sys.executable, '-u', '-X', 'utf8', hier + 'partner.py', k, t, n + '.md', '--grenze', str(Q['zeitgrenze_min'])], cwd=o, stdout=aus, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, creationflags=0x08000000)
    return a


def fertig(a):      # eigener Lauf: Prozess fragen; nach einem Neustart der Schlange übernommener Lauf: Sperre im Themenordner
    return a['p'].poll() is not None if a.get('p') else belegt(ordner_fuer(a['k'], a['t'])) is None and time.time() - a['ab'] > 60      # die erste Minute gilt als Anlauf, da steht die Sperre womöglich noch nicht


def abschliessen(a, patzer):
    w = ordner_fuer(a['k'], a['t']) + f'antwort_{a["n"]}.md'; q = S + f'laeuft/{a["k"]}_{a["f"]}'; t = ''
    if os.path.exists(w):
        with open(w, encoding='utf-8', errors='replace') as f:
            t = f.read().strip()
    gut = bool(t) and not (a.get('p') and a['p'].returncode)
    if os.path.exists(q):
        os.replace(q, S + ('fertig/' if gut else 'gescheitert/') + f'{a["n"][9:]}_{a["k"]}_{a["f"]}')
    if os.path.exists(q + '.json'):
        os.remove(q + '.json')
    melde('PARTNER FERTIG' if gut else 'PARTNER OHNE ANTWORT', f'{NAME[a["k"]]}: {a["t"]}', f'{(time.time() - a["ab"]) / 60:.0f} min, {w if gut else w.replace("antwort_", "").replace(".md", ".txt")}: ' + ' '.join(t.split())[:330])
    patzer[a['k']] = 0 if gut else patzer.get(a['k'], 0) + 1


def wiederaufnahme():
    """Aufträge aus laeuft/ nach einem Neustart: Läuft die KI noch oder liegt ihre Antwort schon da, übernehmen; sonst zurück in die Schlange."""
    L = []
    for f in os.listdir(S + 'laeuft'):
        if not f.endswith('.md'):
            continue
        k, r = f.split('_', 1); a = None
        try:
            with open(S + f'laeuft/{f}.json', encoding='utf-8') as g:
                a = json.load(g)
            o = ordner_fuer(k, a['t']); w = o + f'antwort_{a["n"]}.md'
            if belegt(o) or time.time() - a['ab'] < 60 or os.path.exists(w) and os.path.getsize(w):
                L.append(a); continue
        except (OSError, ValueError, KeyError):
            pass
        os.replace(S + 'laeuft/' + f, S + f'{k}/{r}')
        if os.path.exists(S + f'laeuft/{f}.json'):
            os.remove(S + f'laeuft/{f}.json')
    return L


def runde(L, patzer, pause, leer):
    for a in [a for a in L if fertig(a)]:
        L.remove(a); abschliessen(a, patzer)
        if patzer[a['k']] >= 3:                                     # Anmeldung abgelaufen, kein Netz: nicht die ganze Schlange verbrennen
            pause[a['k']] = time.time() + 3600; patzer[a['k']] = 0; melde('PARTNER PAUSE', NAME[a['k']], 'dreimal nacheinander gescheitert, eine Stunde Pause: Anmeldung, Netz und die .txt-Datei im Themenordner prüfen; Aufträge liegen in partner_schlange/gescheitert')
    for k in KIS:
        O = offen(k); n = sum(a['k'] == k for a in L); laeuft = {a['t'] for a in L if a['k'] == k}; m = 0 if time.time() < pause.get(k, 0) else darf(k)
        frei = [f for f in O if thema(f) not in laeuft and not belegt(ordner_fuer(k, thema(f)))]
        if frei and n < m:
            L.append(starten(k, frei[0]))
        elif not O and n < m and time.time() - leer.get(k, 0) > 5400:
            leer[k] = time.time(); melde('PARTNER SCHLANGE LEER', NAME[k], f'Kontingent ist frei, aber es wartet nichts: neue Aufträge nach partner_schlange/{k} legen oder partner_schlange.py fuellen {k}')
    with open(LEBT, 'w', encoding='utf-8') as f:
        f.write(time.strftime('%d.%m. %H:%M:%S') + ' läuft: ' + (', '.join(f'{NAME[a["k"]]} {a["t"]}' for a in L) or 'nichts') + ' | wartet: ' + ', '.join(f'{NAME[k]} {len(offen(k))}' for k in KIS))


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); wahl = sys.argv[1] if len(sys.argv) > 1 else ''
    for o in ('neon', 'astra', 'laeuft', 'fertig', 'gescheitert'):
        os.makedirs(S + o, exist_ok=True)
    if wahl == 'stand':
        for k in KIS:
            print(f'{NAME[k]}: {len(offen(k))} warten ({", ".join(offen(k)[:12])}), höchstens {darf(k)} zugleich')
        print('läuft:', ', '.join(f for f in os.listdir(S + 'laeuft') if f.endswith('.md')) or 'nichts'); print(f'fertig: {len(os.listdir(S + "fertig"))}, gescheitert: {len(os.listdir(S + "gescheitert"))}')
    elif wahl == 'fuellen' and len(sys.argv) > 2 and sys.argv[2] in NAME:
        print('eingereiht:', ', '.join(fuellen(sys.argv[2], sys.argv[3:])) or 'nichts, alles wartet oder läuft schon')
    elif wahl == 'dauer':
        L = wiederaufnahme(); patzer = {}; pause = {}; leer = {}
        while True:
            try:
                runde(L, patzer, pause, leer)
            except Exception as e:
                print(time.strftime('%d.%m. %H:%M:%S'), repr(e)[:300], flush=True)
            time.sleep(15)
    else:
        print(__doc__); sys.exit(2)
