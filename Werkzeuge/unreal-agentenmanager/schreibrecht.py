"""Schreibrecht für mehrere KIs an einem Projekt: Astra, Neon und eigene Helfer dürfen Projektdateien ändern, Claude leitet. Kimi hat KEIN Schreibrecht und wird immer abgelehnt.
   python -X utf8 schreibrecht.py nehmen <wer> <Datei> [Datei …]       sperrt sie für andere, sichert den alten Stand, schreibt ins Buch
   python -X utf8 schreibrecht.py frei <wer> [Notiz]                   gibt alles von <wer> frei und hält fest, was sich geändert hat
   python -X utf8 schreibrecht.py stand                                wer hält gerade was
   python -X utf8 schreibrecht.py zurueck <Sicherung> [trotzdem]       stellt den gesicherten Stand wieder her; Dateien, die seither jemand anders geändert hat, nur mit „trotzdem“
   Rückgabe: 0 in Ordnung, 2 nicht erlaubt, 3 belegt, 4 es wird gerade gebaut (später noch einmal).
   Erlaubte Ordner und weitere gesperrte Namensteile: „schreibrecht“ in einstellungen.json. Das ist eine Absprache mit Sicherung, kein Schutz gegen ein Programm, das sich nicht daran hält."""
import uuid
from wachhilfe import atomar, sperren, alarm_zeile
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

O = Z + 'schreibrecht/'; SPERREN = O + 'sperren.json'; BUCH = O + 'buch.jsonl'; ALARM = Z + 'helferwacht_alarm.jsonl'
R = E['schreibrecht']; FRIST_S = R['frist_h'] * 3600; VERFALL_NACH_S = R.get('verfall_nach_min', 15) * 60
echt = lambda p: os.path.realpath(p).replace('\\', '/')
ERLAUBT = [echt(p).rstrip('/').lower() + '/' for p in R['erlaubt'] if p]
NIE = ['/.env', '.keystore', '.jks', '.pem', '.pfx', 'id_rsa', 'id_ed25519', 'credential', 'secret', 'passwor', 'settings.json', 'settings.local.json', '/.git/', 'savegames', 'einstellungen.json', 'schreibrecht', 'wortlaut'] + [q.replace('\\', '/').lower() for q in R['nie']]      # gilt immer; einstellungen.json ergänzt nur


def ist_kimi(wer):
    """Erkennt Kimi anhand der Kennung oder aktiver Kimi-CLI-Umgebungsvariablen."""
    w = str(wer or '').strip().lower()
    if w == 'kimi' or w.startswith(('kimi_', 'kimi-')):
        return True
    return bool(os.environ.get('KIMI_CODE_SESSION_ID') or os.environ.get('KIMI_SESSION_ID'))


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
    atomar(p,json.dumps(x,ensure_ascii=False,indent=1))


def buch(**k):
    os.makedirs(O, exist_ok=True)
    with open(BUCH, 'a', encoding='utf-8') as f:
        f.write(json.dumps(dict(zeit=time.strftime('%d.%m.%Y %H:%M:%S'), **k), ensure_ascii=False) + '\n')


def allein():
    return sperren(O+'gerade.sperre', 15)


def erlaubt(p):
    q = echt(p).lower()
    return (any(q.startswith(e) for e in ERLAUBT) and not any(n in q for n in NIE)
            and not os.path.isdir(p) and ':' not in q[2:])


def baut():
    r = subprocess.run([E['programme']['pwsh'], '-NoProfile', '-Command', "Get-CimInstance Win32_Process -Filter \"Name='dotnet.exe' or Name='UnrealBuildTool.exe'\" | % { $_.Name + ' ' + $_.CommandLine }"], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=60, creationflags=0x08000000)
    return r.returncode != 0 or bool(r.stderr.strip()) or 'unrealbuildtool' in r.stdout.lower()


def hash_passt(voll, erwartet):
    """Prüft volle 64-Zeichen-SHA256-Summen sowie bestehende 16-Zeichen-Altsicherungen."""
    if not voll or not erwartet or not re.fullmatch(r'[0-9a-f]{16}|[0-9a-f]{64}', erwartet):
        return False
    return voll == erwartet if len(erwartet) == 64 else voll.startswith(erwartet)


def bau_aktiv():
    try:
        with sperren(O+'bau.sperre', 0):
            return False
    except BlockingIOError:
        return True


def _alarm(wer, text):
    alarm_zeile(ALARM, dict(zeit=time.strftime('%d.%m.%Y %H:%M:%S'), art='SCHREIBRECHT ABGELAUFEN', name=wer, helfer='Schreibrecht', text=text[:480]))


def bereinige_sperren(S, bau_pruefer, jetzt=None):
    """Abgelaufene Sperren erst melden, dann nach der Meldefrist verfallen lassen – nie während eines laufenden Baus."""
    jetzt = time.time() if jetzt is None else jetzt
    geaendert = False
    bau_geprueft = None
    for w, m in list(S.items()):
        t = m.get('t')
        if not isinstance(t, (int, float)) or (jetzt - t) <= FRIST_S:
            continue
        dateien = [z.get('pfad', '') for z in m.get('dateien', [])]
        gemeldet = m.get('abgelaufen_gemeldet')
        if not isinstance(gemeldet, (int, float)):
            m['abgelaufen_gemeldet'] = jetzt
            geaendert = True
            _alarm(w, f'Sperre von {w} seit {m.get("zeit", "?")} abgelaufen (>{R["frist_h"]} h); verfällt nach {R.get("verfall_nach_min", 15)} min ohne laufenden Bau: ' + ', '.join(dateien[:4]))
            buch(was='abgelaufen_gemeldet', wer=w, dateien=dateien, sicherung=m.get('sicherung', ''))
            print(f'HINWEIS: Sperre von {w} abgelaufen, Alarm gesendet (verfällt nach {R.get("verfall_nach_min", 15)} min ohne Bau)')
            continue
        if (jetzt - gemeldet) < VERFALL_NACH_S:
            continue
        if bau_geprueft is None:
            bau_geprueft = bool(bau_pruefer())
        if bau_geprueft:
            continue
        S.pop(w, None)
        geaendert = True
        buch(was='verfallen', wer=w, dateien=dateien, sicherung=m.get('sicherung', ''))
        print(f'VERFALLEN: abgelaufene Sperre von {w} nach Meldefrist freigegeben')
    if geaendert:
        schreibe(SPERREN, S)
    return geaendert


def quellfrei():
    """Beim Übersetzen halten: sperrt nur Source-Änderungen über bau.sperre, nicht das ganze Schreibrecht."""
    os.makedirs(O,exist_ok=True)
    bauschloss=sperren(O+'bau.sperre', 15)
    try:
        with allein():
            S = lies(SPERREN, {})
            bereinige_sperren(S, baut)
            for wer,m in S.items():
                for z in m['dateien']:
                    if '/source/' in echt(z['pfad']).casefold():
                        raise BlockingIOError(f"Quellcode belegt durch {wer}: {z['pfad']}")
        return bauschloss
    except BaseException:
        bauschloss.close()
        raise


def nehmen(wer, dateien):
    if ist_kimi(wer):
        buch(was='abgelehnt', wer=wer, grund='kimi_kein_schreibrecht', dateien=list(dateien))
        print('NICHT ERLAUBT: Kimi hat kein Schreibrecht am Projekt')
        return 2
    if not dateien or any(not os.path.isabs(p) or (os.name=='nt' and not os.path.splitdrive(p)[0]) for p in dateien):
        print('Nur absolute Dateipfade zulässig')
        return 2
    D = list(dict.fromkeys(echt(p) for p in dateien))
    for p in D:
        if not erlaubt(p):
            print('NICHT ERLAUBT:', p, '(Ordner: einzelne Dateien nennen)' if os.path.isdir(p) else ''); return 2
    braucht_source = any('/source/' in p.lower() for p in D)
    if braucht_source and (bau_aktiv() or baut()):
        print('WARTEN: es wird gerade gebaut, in einer Minute noch einmal'); return 4
    try:
        schloss = allein()
    except BlockingIOError as e:
        print('WARTEN:', e); return 4
    with schloss:
        if braucht_source and bau_aktiv():
            print('WARTEN: es wird gerade gebaut, in einer Minute noch einmal'); return 4
        S = lies(SPERREN, {})
        bereinige_sperren(S, lambda: bau_aktiv() or baut())
        for w, m in S.items():
            for z in m['dateien']:
                if w != wer and echt(z['pfad']).lower() in {p.lower() for p in D}:
                    print(f'BELEGT durch {w} seit {m["zeit"]}:', z['pfad']); return 3
        eigen = S.get(wer, {}); s = eigen.get('sicherung') or O + time.strftime('%Y%m%d_%H%M%S_') + wer + '_' + uuid.uuid4().hex[:12]
        L = list(eigen.get('dateien', [])); neu_ordner = not os.path.exists(s); kopiert = []
        os.makedirs(s, exist_ok=True)
        def _aufraeumen():
            for kf in kopiert:
                try:
                    os.remove(kf)
                except OSError:
                    pass
            if neu_ordner:
                try:
                    os.rmdir(s)
                except OSError:
                    pass
        for p in D:
            if any(echt(z['pfad']).lower() == p.lower() for z in L):
                continue
            n = f'{len(L):03d}_{os.path.basename(p)}'; alt = summe(p)
            if alt:
                ziel_k = f'{s}/{n}'
                try:
                    shutil.copy2(p, ziel_k)
                    kopiert.append(ziel_k)
                except OSError as e:
                    _aufraeumen()
                    print('WARTEN: Sicherung fehlgeschlagen:', p, e); return 4
                if summe(ziel_k) != alt:
                    _aufraeumen()
                    print('WARTEN: Datei ändert sich gerade:', p); return 4
            print('NEU' if alt is None else 'DATEI',p)
            L.append(dict(pfad=p, name=n, alt=alt))
        schreibe(s + '/liste.json', L); S[wer] = dict(t=time.time(), zeit=time.strftime('%d.%m. %H:%M'), sicherung=s, dateien=L); schreibe(SPERREN, S)
        buch(was='nehmen', wer=wer, dateien=D, sicherung=s)
    print('FREI FÜR DICH, Sicherung', s); return 0


def frei(wer, notiz=''):
    try:
        schloss = allein()
    except BlockingIOError as e:
        print('WARTEN:', e); return 4
    with schloss:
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
    eintraege = lies(s + '/liste.json', [])
    braucht_source = any('/source/' in echt(z['pfad']).lower() for z in eintraege)
    if braucht_source and (bau_aktiv() or baut()):
        print('WARTEN: es wird gerade gebaut, in einer Minute noch einmal'); return 4
    rc = 0
    try:
        schloss = allein()
    except BlockingIOError as e:
        print('WARTEN:', e); return 4
    with schloss:
        if braucht_source and bau_aktiv():
            print('WARTEN: es wird gerade gebaut, in einer Minute noch einmal'); return 4
        S = lies(SPERREN, {})
        bereinige_sperren(S, lambda: bau_aktiv() or baut())
        for z in eintraege:
            p = echt(z['pfad'])
            quelle = echt(f'{s}/{z["name"]}')
            if not erlaubt(p) or os.path.dirname(quelle).lower()!=s.lower() or (z['alt'] and not hash_passt(summe(quelle), z['alt'])):
                print('Ungültiges Ziel oder Sicherung:',p)
                return 2
            jetzt = summe(p); hat = [w for w, m in S.items() if m['sicherung'] != s and any(echt(q['pfad']).lower() == p.lower() for q in m['dateien'])]
            if z['alt'] is not None and hash_passt(jetzt, z['alt']):
                continue
            if z['alt'] is None and jetzt is None:
                continue
            if hat:
                print(f'BELEGT durch {hat[0]}:', p); rc = 3
            elif ('neu' not in z or (z['neu'] is None and jetzt is not None) or (z['neu'] is not None and not hash_passt(jetzt, z['neu']))) and not trotzdem:
                print('SEITHER WEITER GEÄNDERT, nur mit „trotzdem“:', p); rc = 3
            elif z['alt'] is None:
                print('war neu, bleibt liegen, bitte die Leitung fragen:', p); rc=3
            else:
                with open(quelle,'rb') as f:
                    daten = f.read()
                if summe(p)!=jetzt or not hash_passt(hashlib.sha256(daten).hexdigest(), z['alt']):
                    return 3
                if jetzt is not None:
                    archiv=os.path.join(O,'vor_rueckweg_'+uuid.uuid4().hex)
                    os.mkdir(archiv)
                    name='000_'+os.path.basename(p)
                    shutil.copyfile(p,os.path.join(archiv,name))
                    if summe(os.path.join(archiv,name))!=jetzt: return 3
                    schreibe(archiv+'/liste.json',[dict(pfad=p,name=name,alt=jetzt,neu=z['alt'])])
                    buch(was='vor_rueckweg',sicherung=archiv,pfad=p)
                    print('Zwischenstand gesichert:',archiv)
                if summe(p)!=jetzt: return 3
                os.makedirs(os.path.dirname(p), exist_ok=True)
                atomar(p,daten)
                print('wieder da:',p)
        buch(was='zurueck', sicherung=s, rueckgabe=rc)
    return rc


def main(a):
    os.makedirs(O, exist_ok=True)
    try:
        if a[:1] == ['stand']:
            print(json.dumps(lies(SPERREN, {}), ensure_ascii=False, indent=1)); return 0
        if len(a) >= 2 and a[0] == 'zurueck':
            return zurueck(a[1], 'trotzdem' in a[2:])
        if len(a) >= 2 and a[0] in ('nehmen', 'frei') and re.fullmatch(r'[\w-]+', a[1]):
            if a[0] == 'frei':
                return frei(a[1], ' '.join(a[2:]))
            if len(a) > 2:
                return nehmen(a[1], a[2:])
    except BlockingIOError as e:
        print('WARTEN:', e); return 4
    print(__doc__); return 2


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); sys.exit(main(sys.argv[1:]))
