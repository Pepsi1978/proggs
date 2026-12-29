"""Schreibrecht für mehrere KIs an einem Projekt: Astra, Neon und eigene Helfer dürfen Projektdateien ändern, Claude leitet. Wer ändern will, nimmt sich die Dateien vorher.
   python -X utf8 schreibrecht.py nehmen <wer> <Datei> [Datei …]       sperrt sie für andere, sichert den alten Stand, schreibt ins Buch
   python -X utf8 schreibrecht.py frei <wer> [Notiz]                   gibt alles von <wer> frei und hält fest, was sich geändert hat
   python -X utf8 schreibrecht.py stand                                wer hält gerade was
   python -X utf8 schreibrecht.py zurueck <Sicherung> [trotzdem]       stellt den gesicherten Stand wieder her; Dateien, die seither jemand anders geändert hat, nur mit „trotzdem“
   Rückgabe: 0 in Ordnung, 2 nicht erlaubt, 3 belegt, 4 es wird gerade gebaut (später noch einmal).
   Erlaubte Ordner und weitere gesperrte Namensteile: „schreibrecht“ in einstellungen.json. Das ist eine Absprache mit Sicherung, kein Schutz gegen ein Programm, das sich nicht daran hält."""
import contextlib
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from einstellungen import E, Z

O = Z + 'schreibrecht/'; SPERREN = O + 'sperren.json'; BUCH = O + 'buch.jsonl'; R = E['schreibrecht']; FRIST_S = R['frist_h'] * 3600
echt = lambda p: os.path.realpath(p).replace('\\', '/')
ERLAUBT = [echt(p).rstrip('/').lower() + '/' for p in R['erlaubt'] if p]
NIE = ['/.env', '.keystore', '.jks', '.pem', '.pfx', 'id_rsa', 'id_ed25519', 'credential', 'secret', 'passwor', 'settings.json', 'settings.local.json', '/.git/', 'savegames', 'einstellungen.json', 'schreibrecht', 'wortlaut'] + [q.replace('\\', '/').lower() for q in R['nie']]      # gilt immer; einstellungen.json ergänzt nur


def summe(p):
    if not os.path.exists(p):
        return None
    with open(p, 'rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def lies(p, sonst):
    try:
        with open(p, encoding='utf-8') as f:
            return json.load(f)
    except FileNotFoundError:
        return sonst


def schreibe(p, x):
    with open(p + '.neu', 'w', encoding='utf-8') as f:
        json.dump(x, f, ensure_ascii=False, indent=1)
    os.replace(p + '.neu', p)


def buch(**k):
    with open(BUCH, 'a', encoding='utf-8') as f:
        f.write(json.dumps(dict(zeit=time.strftime('%d.%m.%Y %H:%M:%S'), **k), ensure_ascii=False) + '\n')


@contextlib.contextmanager
def allein():      # zwei KIs greifen im selben Augenblick zu: nacheinander
    m = O + 'gerade.sperre'; ab = time.time()
    while True:
        try:
            os.close(os.open(m, os.O_CREAT | os.O_EXCL)); break
        except (FileExistsError, PermissionError):
            with contextlib.suppress(OSError):
                if time.time() - os.path.getmtime(m) > 120:         # Rest eines abgebrochenen Aufrufs
                    os.remove(m); continue
            if time.time() - ab > 150:
                raise SystemExit('Schreibrecht: Sperre gibt nicht nach, ' + m)
            time.sleep(.1)
    try:
        yield
    finally:
        os.remove(m)


def baut():
    r = subprocess.run([E['programme']['pwsh'], '-NoProfile', '-Command', "Get-CimInstance Win32_Process -Filter \"Name='dotnet.exe' or Name='UnrealBuildTool.exe'\" | % { $_.Name + ' ' + $_.CommandLine }"], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=60, creationflags=0x08000000)
    return 'UnrealBuildTool' in r.stdout


def nehmen(wer, dateien):
    D = list(dict.fromkeys(echt(p) for p in dateien))
    for p in D:
        q = p.lower()
        if any(n in q for n in NIE) or not any(q.startswith(e) for e in ERLAUBT) or os.path.isdir(p):
            print('NICHT ERLAUBT:', p, '(Ordner: einzelne Dateien nennen)' if os.path.isdir(p) else ''); return 2
    if any('/source/' in p.lower() for p in D) and baut():
        print('WARTEN: es wird gerade gebaut, in einer Minute noch einmal'); return 4
    with allein():
        S = lies(SPERREN, {})
        for w, m in S.items():
            for z in m['dateien']:
                if w != wer and time.time() - m['t'] < FRIST_S and z['pfad'].lower() in {p.lower() for p in D}:
                    print(f'BELEGT durch {w} seit {m["zeit"]}:', z['pfad']); return 3
        eigen = S.get(wer, {}); s = eigen.get('sicherung') or O + time.strftime('%Y%m%d_%H%M%S_') + wer; L = eigen.get('dateien', []); os.makedirs(s, exist_ok=True)
        for p in D:
            if any(z['pfad'].lower() == p.lower() for z in L):
                continue
            n = f'{len(L):03d}_{os.path.basename(p)}'; alt = summe(p)
            if alt:
                shutil.copy2(p, f'{s}/{n}')
                if summe(f'{s}/{n}') != alt:
                    print('WARTEN: Datei ändert sich gerade:', p); return 4
            L.append(dict(pfad=p, name=n, alt=alt))
        schreibe(s + '/liste.json', L); S[wer] = dict(t=time.time(), zeit=time.strftime('%d.%m. %H:%M'), sicherung=s, dateien=L); schreibe(SPERREN, S)
        buch(was='nehmen', wer=wer, dateien=D, sicherung=s)
    print('FREI FÜR DICH, Sicherung', s); return 0


def frei(wer, notiz=''):
    with allein():
        S = lies(SPERREN, {}); m = S.pop(wer, None)
        if not m:
            print(wer, 'hält nichts'); return 0
        L = [z | {'neu': summe(z['pfad'])} for z in m['dateien']]; g = [z['pfad'] for z in L if z['neu'] != z['alt']]
        schreibe(m['sicherung'] + '/liste.json', L); schreibe(SPERREN, S); buch(was='frei', wer=wer, geaendert=g, notiz=notiz, sicherung=m['sicherung'])
    print(len(g), 'geändert, Sicherung', m['sicherung']); return 0


def zurueck(s, trotzdem=False):
    s = echt(s).rstrip('/')
    if os.path.dirname(s).lower() != echt(O).rstrip('/').lower() or not os.path.exists(s + '/liste.json'):
        print('Keine Sicherung aus', O); return 2
    rc = 0
    with allein():
        S = lies(SPERREN, {})
        for z in lies(s + '/liste.json', []):
            p = z['pfad']; jetzt = summe(p); hat = [w for w, m in S.items() if m['sicherung'] != s and time.time() - m['t'] < FRIST_S and any(q['pfad'].lower() == p.lower() for q in m['dateien'])]
            if jetzt == z['alt']:
                continue
            if hat:
                print(f'BELEGT durch {hat[0]}:', p); rc = 3
            elif 'neu' in z and jetzt != z['neu'] and not trotzdem:
                print('SEITHER WEITER GEÄNDERT, nur mit „trotzdem“:', p); rc = 3
            elif z['alt'] is None:
                print('war neu, bleibt liegen, bitte die Leitung fragen:', p)
            else:
                shutil.copy2(f'{s}/{z["name"]}', p); print('wieder da:', p)
        buch(was='zurueck', sicherung=s, rueckgabe=rc)
    return rc


def main(a):
    os.makedirs(O, exist_ok=True)
    if a[:1] == ['stand']:
        print(json.dumps(lies(SPERREN, {}), ensure_ascii=False, indent=1)); return 0
    if len(a) >= 2 and a[0] == 'zurueck':
        return zurueck(a[1], 'trotzdem' in a[2:])
    if len(a) >= 2 and a[0] in ('nehmen', 'frei') and re.fullmatch(r'[\w-]+', a[1]):
        if a[0] == 'frei':
            return frei(a[1], ' '.join(a[2:]))
        if len(a) > 2:
            return nehmen(a[1], a[2:])
    print(__doc__); return 2


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); sys.exit(main(sys.argv[1:]))
