"""Partner-Schlange: gibt Astra, Neon und (nur für freigegebene Aufgabenarten) Kimi Arbeit, gesteuert nach Kontingentlage und Speicherschutz für Unreal.
   python -X utf8 partner_schlange.py dauer                              Dauerprozess (startet partner_schlange_start.ps1)
   python -X utf8 partner_schlange.py stand                              was wartet, läuft, ist fertig
   python -X utf8 partner_schlange.py fuellen <neon|astra> [Thema …]     nächste Runde einreihen (NICHT für Kimi!)
   python -X utf8 partner_schlange.py abnahme <ok|durchgefallen|freigeben|stand> [art] [grund]
   Freigabeliste (einstellungen.json -> partner.<k>.aufgabenarten): Kimi startet nur Aufträge, deren erste Zeile „ART: <aufgabenart>“ in seiner Freigabeliste steht und nicht gesperrt ist. Alles andere bleibt liegen und wird gemeldet.
   Jedes Kimi-Ergebnis trägt den Stand „ungeprüft“ bis zur Abnahme durch die Leitung. Zwei nicht bestandene Abnahmen in derselben Aufgabenart sperren diese Art automatisch."""
import os
import re
import sys
import time
import json
import shutil
import subprocess
import hashlib
import uuid
from pathlib import Path
from wachhilfe import atomar, einmal, sperren, ende, alarm_zeile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from einstellungen import E, P, Z, hier
from partner import belegt as aktiv, ordner_fuer, aufgabenart_aus_text, KIMI_NICHT_ANGEMELDET

S = Z + 'partner_schlange/'; LEBT = Z + 'partner_schlange_lebt.txt'; ALARM = Z + 'helferwacht_alarm.jsonl'; LAGE = Z + 'kontingentlage.json'
ABNAHME = Z + 'kimi_abnahmen.json'
Q = E['schlange']
ALLE_PARTNER = ('neon', 'astra', 'kimi')
NAME = {k: E['partner'][k]['anzeige'] for k in ALLE_PARTNER if k in E['partner']}


def _partner_verfuegbar(k):
    if k != 'kimi':
        return True
    prog = E['partner'].get('kimi', {}).get('programm', 'kimi')
    return bool(shutil.which(prog) or os.path.isfile(prog))


# Ohne Kimi in kontingent.quellen oder ohne Kimi-CLI auf dem Rechner läuft alles wie bisher.
KIS = [k for k in ALLE_PARTNER if k in E['kontingent']['quellen'] and k in NAME and _partner_verfuegbar(k)]
TAKT = E['kontingent']['takt_s']
BASH = E['programme']['bash']


def belegt(o):
    if aktiv(o):
        return True
    if not Path(o).exists():
        return False
    try:
        with sperren(Path(o) / 'partner'):
            return False
    except BlockingIOError:
        return True


def skriptbefehl(a, o):
    k, t, n = a['k'], a['t'], a['n']
    sitzung = Path(o) / 'sitzung.txt'
    neu = [] if not a.get('neu') and sitzung.is_file() and sitzung.stat().st_size >= Q.get('sitzung_min_bytes', 1) and sitzung.read_text(encoding='utf-8-sig').strip() else ['neu']
    skript = Z
    if k == 'neon':
        return [BASH, skript + 'neon.sh', t, n + '.md', *neu], os.environ.copy()
    if k == 'kimi':
        return [BASH, skript + 'kimi.sh', t, n + '.md', *neu], os.environ.copy()
    return [BASH, skript + 'astra_partner/sprich.sh', n + '.md', *neu], dict(os.environ, ASTRA_ORDNER=o.rstrip('/'))


def befehl(a, o):
    if Q.get('skripte'):
        return skriptbefehl(a, o)
    nachfrist = Q.get('nachfrist_min', E['partner'].get('nachfrist_min', 15))
    return [sys.executable, '-u', '-X', 'utf8', hier + 'partner.py', a['k'], a['t'],
            a['n'] + '.md', *(['neu'] if a.get('neu') else []), '--grenze', str(Q['zeitgrenze_min']),
            '--nachfrist', str(nachfrist)], os.environ.copy()


def melde(art, name, text):
    alarm_zeile(ALARM, dict(zeit=time.strftime('%d.%m.%Y %H:%M:%S'), art=art,
                name=name, helfer='Partner-Schlange', text=text[:480]))


def abnahmen_laden():
    try:
        d = json.loads(Path(ABNAHME).read_text(encoding='utf-8-sig'))
        if isinstance(d, dict):
            d.setdefault('offen', [])
            d.setdefault('fehlschlaege', {})
            d.setdefault('gesperrt', [])
            d.setdefault('verlauf', [])
            return d
    except (OSError, ValueError):
        pass
    return dict(offen=[], fehlschlaege={}, gesperrt=[], verlauf=[])


def abnahmen_speichern(d):
    Path(ABNAHME).parent.mkdir(parents=True, exist_ok=True)
    atomar(ABNAHME, json.dumps(d, ensure_ascii=False, indent=1) + '\n')


def abnahme_erfassen(aktion, art=None, grund=''):
    """Verwaltet die Abnahmen von Kimi-Ergebnissen. Ab 2 nicht bestandenen Abnahmen wird eine Aufgabenart automatisch gesperrt."""
    Path(ABNAHME).parent.mkdir(parents=True, exist_ok=True)
    with sperren(ABNAHME, 5):
        d = abnahmen_laden()
        if aktion == 'stand':
            return d
        if not art or not re.fullmatch(r'[\w-]+', art):
            raise SystemExit('Aufgabenart fehlt oder ungültig')
        art = art.lower()
        zeit = time.strftime('%d.%m.%Y %H:%M:%S')
        if aktion == 'ok':
            d['offen'] = [e for e in d['offen'] if e.get('art') != art]
            d['verlauf'].append(dict(zeit=zeit, art=art, ergebnis='ok', grund=grund))
            d['verlauf'] = d['verlauf'][-200:]
            abnahmen_speichern(d)
            return f'Abnahme bestanden für {art}'
        if aktion == 'durchgefallen':
            d['offen'] = [e for e in d['offen'] if e.get('art') != art]
            zahl = int(d['fehlschlaege'].get(art, 0)) + 1
            d['fehlschlaege'][art] = zahl
            d['verlauf'].append(dict(zeit=zeit, art=art, ergebnis='durchgefallen', grund=grund, zahl=zahl))
            d['verlauf'] = d['verlauf'][-200:]
            if zahl >= 2 and art not in d['gesperrt']:
                d['gesperrt'].append(art)
                abnahmen_speichern(d)
                melde('KIMI ART GESPERRT', f'Kimi: {art}', f'Aufgabenart „{art}“ nach {zahl} nicht bestandenen Abnahmen automatisch von der Freigabeliste genommen. Grund: {grund[:200]}')
                return f'Abnahme durchgefallen ({zahl}/2): Aufgabenart „{art}“ automatisch gesperrt'
            abnahmen_speichern(d)
            return f'Abnahme durchgefallen ({zahl}/2) für {art}'
        if aktion == 'freigeben':
            d['gesperrt'] = [x for x in d['gesperrt'] if x != art]
            d['fehlschlaege'][art] = 0
            d['verlauf'].append(dict(zeit=zeit, art=art, ergebnis='freigegeben', grund=grund))
            abnahmen_speichern(d)
            return f'Sperre für {art} aufgehoben (Fehlschläge auf 0)'
        raise SystemExit(f'Unbekannte Abnahme-Aktion: {aktion}')


def freigegebene_arten(k):
    """Liste erlaubter Aufgabenarten für Partner k, oder None wenn unbeschränkt (Astra/Neon). Kimi-Vorgabe: [] (nichts frei)."""
    arten = E['partner'].get(k, {}).get('aufgabenarten', [] if k == 'kimi' else None)
    if arten is None:
        return None
    gesperrt = set(abnahmen_laden().get('gesperrt', [])) if k == 'kimi' else set()
    return [a.lower() for a in arten if isinstance(a, str) and a.lower() not in gesperrt]


def pruefe_freigabe(k, pfad_md):
    """-> (ok: bool, art: str|None, grund: str). Bei Kimi muss erste Zeile 'ART: <aufgabenart>' in der Freigabeliste stehen."""
    arten = E['partner'].get(k, {}).get('aufgabenarten', [] if k == 'kimi' else None)
    if arten is None:
        return True, None, ''
    try:
        text = Path(pfad_md).read_text(encoding='utf-8-sig')
    except OSError as e:
        return False, None, f'Auftrag nicht lesbar: {e}'
    art = aufgabenart_aus_text(text)
    if not art:
        return False, None, 'Erste Zeile „ART: <aufgabenart>“ fehlt (Auftrag bleibt liegen)'
    gesperrt = set(abnahmen_laden().get('gesperrt', [])) if k == 'kimi' else set()
    if art in gesperrt:
        return False, art, f'Aufgabenart „{art}“ ist nach 2 nicht bestandenen Abnahmen automatisch gesperrt (bleibt liegen)'
    erlaubt = {a.lower() for a in arten if isinstance(a, str)}
    if art not in erlaubt:
        return False, art, f'Aufgabenart „{art}“ nicht in Freigabeliste {sorted(erlaubt)} (bleibt liegen)'
    return True, art, ''


def _messalter(zeitfeld, csv_pfad):
    import datetime as dt
    jetzt = time.time()
    z = zeitfeld.strip()
    if 'T' in z or '+' in z or z.endswith('Z'):
        return jetzt - dt.datetime.fromisoformat(z.replace('Z', '+00:00')).timestamp()
    ts = time.mktime(time.strptime(z, '%Y-%m-%d %H:%M:%S'))
    alter = jetzt - ts
    if abs(alter - 3600) < 300 or abs(alter + 3600) < 300:
        mtime_alter = jetzt - os.path.getmtime(csv_pfad)
        if 0 <= mtime_alter < 600:
            return mtime_alter
    return alter


def platzgrund():
    try:
        csv_pfad = Z + 'rechnerwacht.csv'
        zeile = ende(csv_pfad, 8192)
        if not zeile.endswith('\n'):
            return 'Messung unvollständig'
        r = zeile.splitlines()[-1].split(';')
        alter = _messalter(r[0], csv_pfad)
        g = Q.get('platz', {})
        if len(r) < 9 or not 0 <= alter < g.get('max_alter_s', 180):
            return 'Messung fehlt oder ist veraltet'
        if not g.get('ram_frei_gb', 35) <= float(r[2]) < float('inf'):
            return 'Zu wenig freier Arbeitsspeicher'
        if not 0 <= float(r[3]) <= g.get('zusage_prozent', 70):
            return 'Speicherzusage zu hoch'
        if not 0 <= float(r[5]) <= g.get('vram_gb', 27):
            return 'Grafikspeicher voll oder Messung ungültig'
        return ''
    except (OSError, ValueError, IndexError, OverflowError):
        return 'Speichermessung nicht lesbar'


def platz():
    return not platzgrund()


def zustandswert(k):
    try:
        if 0 <= time.time() - os.path.getmtime(LAGE) < TAKT * 2 + 60:
            j = json.loads(Path(LAGE).read_text(encoding='utf-8-sig'))[k]
            if j.get('kurz') is not None and j['kurz'] >= 97:
                return 'GRENZE'
            return j['lage'] if j['lage'] in ('sammelt noch', 'passt', 'zu langsam', 'zu schnell', 'GRENZE', 'nicht lesbar', 'nicht angemeldet') else None
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        pass
    return None


def lage(k):
    return zustandswert(k) or 'nicht lesbar'


def darf(k):
    l = zustandswert(k)
    if os.path.exists(Z + 'PARTNER_PAUSE') or l in (None, 'GRENZE', 'nicht angemeldet') or not platz():
        return 0
    regeln = Q['gleichzeitig'].get(k, {})
    m = regeln.get(l, 0)
    # Bei Kimi darf „zu langsam“ niemals zu mehr paralleler Arbeit führen als „passt“.
    if k == 'kimi' and l == 'zu langsam':
        m = min(m, regeln.get('passt', 1))
    return min(1, m) if l == 'nicht lesbar' else m


def thema(f):
    return re.sub(r'^\d+_', '', f[:-3])


def offen(k):
    if not os.path.isdir(S + k):
        return []
    return sorted((f for f in os.listdir(S + k) if f.endswith('.md')),
                  key=lambda f: (int(m[1]) if (m := re.match(r'(\d{1,12})_', f)) else 999, f))


def themenliste():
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
    if k == 'kimi':
        raise SystemExit('Automatisches Füllen der Schlange gilt für Kimi nicht (nur gezielte Aufträge mit ART: <aufgabenart>).')
    os.makedirs(S + k, exist_ok=True); gemeinsam, L = themenliste(); neu = []; unbekannt = set(wahl) - {q[0] for q in L}
    if unbekannt:
        raise SystemExit('Thema nicht in der Liste: ' + ', '.join(sorted(unbekannt)))
    for t, wer, rang, text in L:
        if wahl and t not in wahl or not wahl and wer not in (k, 'beide') or any(thema(f) == t for f in offen(k)) or os.path.exists(S + f'laeuft/{k}_{rang}_{t}.md'):
            continue
        o = ordner_fuer(k, t); runde = 1 + (len([f for f in os.listdir(o) if re.match(r'antwort_schlange_.*\.md$', f)]) if os.path.isdir(o) else 0)
        if not re.fullmatch(r'[\w-]+', t):
            raise ValueError('Ungültiger Themenname')
        atomar(S + f'{k}/{rang}_{t}.md', f'# {t}, Runde {runde}\nProjekt {E["projekt"]}, {P}, Unreal {E["unreal"]["version"] or "(Fassung siehe Projekt)"}. Dein Ergebnis: ergebnis_{t}_runde{runde}.md in deinem Ordner.\n\n{text}\n\n{gemeinsam}\n')
        neu.append(f'{rang}_{t}')
    return neu


def daten(p, standard=None):
    try:
        return json.loads(Path(p).read_text(encoding='utf-8-sig'))
    except FileNotFoundError:
        return standard


def schreiben(p, d):
    atomar(p, json.dumps(d, ensure_ascii=False))


def pfad(a):
    return Path(S) / 'laeuft' / (a['k'] + '_' + a['f'])


def schieben(q, ziel):
    if ziel.exists():
        raise FileExistsError(f'Ziel belegt, Auftrag bleibt erhalten: {ziel}')
    os.rename(q, ziel)


def ausfuehren(k, f, n):
    q = pfad(dict(k=k, f=f))
    j = str(q) + '.json'
    with sperren(Path(S) / ('auftrag-' + hashlib.sha256(q.name.encode()).hexdigest())):
        a = daten(j)
        if not a or a['n'] != n or a['phase'] != 'bereit' or not q.exists():
            return 2
        o = ordner_fuer(k, a['t'])
        key = k + '/' + f + '/' + hashlib.sha256(q.read_bytes()).hexdigest()
        v = daten(S + 'status.json', {}).get('versuche', {}).get(key, {})
        sitzung = Path(o) / 'sitzung.txt'
        try:
            gueltig = sitzung.stat().st_size >= Q.get('sitzung_min_bytes', 9) and bool(sitzung.read_text(encoding='utf-8-sig').strip())
        except (FileNotFoundError, UnicodeError):
            gueltig = False
        a.update(phase='gestartet', ab=time.time(), neu=not gueltig or bool(v.get('frisch')))
        schreiben(j, a)
        try:
            bef, env = befehl(a, o)
            rc = subprocess.run(bef, cwd=o, env=env, stdin=subprocess.DEVNULL, creationflags=0x08000000).returncode
        except OSError as e:
            print('Startfehler', e, flush=True)
            rc = 127
        schreiben(j, dict(a, phase='beendet', rc=rc))
        return rc


def starten(k, f):
    t = thema(f)
    if not re.fullmatch(r'[\w-]+', t):
        raise ValueError(f'Ungültiges Thema {f}')
    src = Path(S) / k / f
    ok, art, grund = pruefe_freigabe(k, src)
    if not ok:
        raise PermissionError(grund)
    o = Path(ordner_fuer(k, t))
    o.mkdir(parents=True, exist_ok=True)
    n = 'schlange_' + time.strftime('%Y%m%d_%H%M%S_') + uuid.uuid4().hex[:12]
    a = dict(k=k, f=f, t=t, n=n, art=art, ab=time.time(), phase='bereit')
    q = pfad(a)
    if q.exists():
        raise FileExistsError(q)
    j = str(q) + '.json'
    schreiben(j, a)
    schieben(src, q)
    try:
        text = q.read_bytes()
        if not text.decode('utf-8-sig').strip():
            raise ValueError('Leerer Auftrag')
        atomar(o / (n + '.md'), text)
        with open(o / (n + '.txt'), 'wb') as aus:
            a['p'] = subprocess.Popen([sys.executable, '-u', '-X', 'utf8', os.path.abspath(__file__),
                     '_auftrag', k, f, n], cwd=o, stdin=subprocess.DEVNULL,
                     stdout=aus, stderr=subprocess.STDOUT, creationflags=0x08000000)
    except (OSError, ValueError) as e:
        schreiben(j, dict(a, phase='beendet', rc=127))
        melde('PARTNER STARTFEHLER', f, str(e))
    return a


def wiederaufnahme():
    L = []
    for q in (Path(S) / 'laeuft').glob('*.md'):
        k, _, f = q.name.partition('_')
        if k not in NAME:
            melde('PARTNER PRÜFEN', q.name, 'Unbekannter Partner, keine automatische Wiederholung')
            continue
        try:
            a = daten(str(q) + '.json')
            if not (isinstance(a, dict) and isinstance(a.get('ab'), (int, float)) and a['k'] == k and a['f'] == f and a['t'] == thema(f)
                    and re.fullmatch(r'[\w-]+', a['t']) and re.fullmatch(r'schlange_[\w-]+', a['n'])
                    and a.get('phase') in ('bereit', 'gestartet', 'beendet')):
                raise ValueError('Kein eindeutiges Journal')
            L.append(a)
        except (ValueError, KeyError, TypeError):
            melde('PARTNER PRÜFEN', q.name, 'Altauftrag oder Journal beschädigt, Status von Hand klären')
            L.append(dict(k=k, f=f, t=thema(f), phase='unklar', unklar_seit=time.time()))
    return L


def abschliessen(a, state):
    q = pfad(a)
    k, f, t, n = (a[x] for x in ('k', 'f', 't', 'n'))
    o = Path(ordner_fuer(k, t))
    w = o / ('antwort_' + n + '.md')
    antwort = w.read_text(encoding='utf-8-sig', errors='replace').strip() if w.exists() else ''
    fehler = '\n'.join(ende(p, 8192) for p in (o / ('fehler_' + n + '.txt'), o / (n + '.txt')) if p.exists())
    if a['rc'] or not antwort:
        log = o / ('log_' + n + ('.json' if k == 'neon' else '.jsonl'))
        if log.exists():
            for line in ende(log, 65536).splitlines():
                try:
                    row = json.loads(line)
                    if isinstance(row, dict):
                        fehler += ' ' + str(row.get('error') or row.get('short_error') or '')
                except ValueError:
                    continue
    gut = a['rc'] == 0 and bool(antwort) and not a.get('abgebrochen')
    nicht_angemeldet = (k == 'kimi' and not gut and not a.get('abgebrochen') and bool(KIMI_NICHT_ANGEMELDET.search(fehler)))
    leer = not gut and not nicht_angemeldet and not a.get('abgebrochen') and (lage(k) == 'GRENZE' or re.search(
            r'quota reached|resource_exhausted|usage limit|insufficient_quota|rate.limit exceeded', fehler, re.I))
    key = k + '/' + f + '/' + hashlib.sha256(q.read_bytes()).hexdigest()
    versuche = state.setdefault('versuche', {})
    v = versuche.get(key, {})
    zahl = v.get('zahl', 0) + int(not leer and not nicht_angemeldet and not gut and v.get('n') != n)
    ziel = Path(S) / ('fertig' if gut else 'gescheitert') / (n[9:] + '_' + k + '_' + f)
    if gut:
        art = 'PARTNER FERTIG'
    elif a.get('abgebrochen'):
        art = 'PARTNER PRÜFEN'
    elif nicht_angemeldet:
        pause = state.setdefault('pause', {})
        pause[k] = max(pause.get(k, 0), time.time() + 3600)
        art = 'PARTNER NICHT ANGEMELDET'
        ziel = Path(S) / k / f
        if ziel.exists():
            ziel = Path(S) / 'gescheitert' / (n[9:] + '_' + k + '_' + f)
    else:
        pause = state.setdefault('pause', {})
        ende_pause = v.get('pause', 0) if v.get('n') == n else time.time() + 900
        pause[k] = max(pause.get(k, 0), ende_pause)
        art = 'PARTNER PAUSE' if leer else 'PARTNER OHNE ANTWORT' if not antwort else 'PARTNER FEHLER'
        if zahl < 6 and (not antwort or leer):
            ziel = Path(S) / k / f
            if ziel.exists():
                ziel = Path(S) / 'gescheitert' / (n[9:] + '_' + k + '_' + f)
                art = 'PARTNER PRÜFEN'
            frisch = v.get('frisch', False) if leer else (not a.get('neu', True) and not v.get('versucht'))
            versuche[key] = dict(n=n, zahl=zahl, pause=ende_pause, frisch=frisch,
                                  versucht=bool(v.get('versucht') or (not leer and v.get('frisch'))))
        else:
            art = 'PARTNER PRÜFEN'
    schreiben(S + 'status.json', state)
    schieben(q, ziel)
    if ziel.parent.name in ('fertig', 'gescheitert'):
        versuche.pop(key, None)
        schreiben(S + 'status.json', state)
    Path(str(q) + '.json').unlink(missing_ok=True)
    if gut and k == 'kimi':
        with sperren(ABNAHME, 5):
            ab = abnahmen_laden()
            ab['offen'].append(dict(zeit=time.strftime('%d.%m.%Y %H:%M:%S'), thema=t, art=a.get('art') or 'unbekannt', antwort=str(w), stand='ungeprueft'))
            abnahmen_speichern(ab)
    meldung = (
        'Kimi nicht angemeldet (Model nicht in config.toml), pausiert' if nicht_angemeldet
        else 'Kontingent erschöpft, erneut eingereiht' if leer
        else ('STAND: UNGEPRÜFT (Abnahme durch Leitung offen) | ' if gut and k == 'kimi' else '') + ' '.join((antwort or fehler).split())[:220]
    )
    if ziel.parent.name == 'gescheitert':
        meldung = (
            'Begleiter abgebrochen, Partner läuft nicht mehr; in gescheitert/ erhalten, Platz freigegeben.'
            if a.get('abgebrochen') else
            'In gescheitert/ erhalten. Kollision, Teilantwort oder Versuchsgrenze prüfen.'
        )
    melde(art, NAME[k] + ': ' + t, f'{(time.time() - a["ab"]) / 60:.0f} min, Code {a["rc"]}, {ziel.name}, {w}: {meldung}')


def pruefen(a, state):
    if a.get('p') and a['p'].poll() is None:
        return False
    q = pfad(a)
    try:
        schloss = sperren(Path(S) / ('auftrag-' + hashlib.sha256(q.name.encode()).hexdigest()))
    except BlockingIOError:
        return False
    with schloss:
        if not q.exists():
            return True
        jetzt = time.time()
        frist = float(Q.get('unklar_frist_s', 60))
        if not a.get('n'):
            # Beschädigtes Journal aus wiederaufnahme(): Platz nur halten, solange der Partner noch läuft.
            if belegt(ordner_fuer(a['k'], a['t'])):
                return False
            seit = a.setdefault('unklar_seit', jetzt)
            if jetzt - seit < frist:
                return False
            ziel = Path(S) / 'gescheitert' / ('unklar_' + time.strftime('%Y%m%d_%H%M%S_') + uuid.uuid4().hex[:8] + '_' + q.name)
            schieben(q, ziel)
            Path(str(q) + '.json').unlink(missing_ok=True)
            melde('PARTNER PRÜFEN', q.name, f'Unklarer Altauftrag ohne laufenden Partner nach {ziel.name} geräumt, Platz freigegeben.')
            return True
        j = daten(str(q) + '.json')
        if not j or j.get('n') != a['n']:
            raise ValueError('Journal stimmt nicht mehr')
        if j['phase'] == 'bereit' and jetzt - j['ab'] >= 60:
            j.update(phase='beendet', rc=127)
            schreiben(str(q) + '.json', j)
        if j['phase'] == 'gestartet':
            if not j.get('unklar_seit'):
                j['unklar_seit'] = jetzt
                schreiben(str(q) + '.json', j)
                melde('PARTNER PRÜFEN', q.name, 'Begleiter abgebrochen, möglicher laufender Partner. Räume nach Karenzzeit ohne Wiederholung.')
            a['phase'] = 'unklar'
            if belegt(ordner_fuer(j['k'], j['t'])):
                return False
            if jetzt - j['unklar_seit'] < frist:
                return False
            j.update(phase='beendet', rc=126, abgebrochen=True)
            schreiben(str(q) + '.json', j)
        if j['phase'] != 'beendet':
            return False
        abschliessen(j, state)
        return True


def runde(L, state, leer):
    for a in L[:]:
        try:
            if pruefen(a, state):
                L.remove(a)
            elif (a.get('ab') and time.time() - a['ab'] > Q['zeitgrenze_min'] * 60
                  and time.time() - a.get('alarm', 0) > 1800):
                melde('PARTNER PRÜFEN', a['f'], 'Zeitgrenze überschritten, Partner beendet sich nach Nachfrist geordnet')
                a['alarm'] = time.time()
        except (OSError, ValueError, KeyError) as e:
            if time.time() - a.get('alarm', 0) > 900:
                melde('PARTNER PRÜFEN', a['f'], str(e))
                a['alarm'] = time.time()
    grund = platzgrund() if any(offen(k) for k in KIS) else ''
    if grund and time.time() - leer.get('speicher', 0) > 1800:
        melde('PARTNER WARTET', 'Speicherschutz', grund)
        leer['speicher'] = time.time()
    max_gesamt = int(Q.get('max_gesamt', 5))
    order = sorted(KIS, key=lambda k: k == state.get('zuletzt'))
    for k in order:
        O = offen(k)
        besetzt = [a['t'].casefold() for a in L if a['k'] == k]
        m = 0 if time.time() < state.get('pause', {}).get(k, 0) else darf(k)
        if len(besetzt) >= m or len(L) >= max_gesamt:
            continue
        # Automatisches Nachfüllen / Leer-Alarm gilt NICHT für Kimi.
        if k != 'kimi' and not O and not besetzt and time.time() - leer.get(k, 0) > 5400:
            melde('PARTNER SCHLANGE LEER', NAME[k], 'Keine Aufträge mehr')
            leer[k] = time.time()
        for f in O:
            t = thema(f)
            if not re.fullmatch(r'[\w-]+', t):
                if time.time() - leer.get((k, f), 0) > 5400:
                    melde('PARTNER PRÜFEN', f, 'Ungültiges Thema')
                    leer[k, f] = time.time()
                continue
            if t.casefold() in besetzt or belegt(ordner_fuer(k, t)):
                continue
            src = Path(S) / k / f
            if time.time() - src.stat().st_mtime < 5:
                continue
            ok_frei, _, grund_frei = pruefe_freigabe(k, src)
            if not ok_frei:
                if time.time() - leer.get((k, f, 'frei'), 0) > 3600:
                    melde('PARTNER GESPERRT', f'{NAME[k]}: {f}', grund_frei)
                    leer[k, f, 'frei'] = time.time()
                continue
            messung = ende(Z + 'rechnerwacht.csv', 8192).splitlines()[-1].split(';')[0]
            if messung == state.get('messung') or not platz():
                break
            messlauf_stand = None
            if zustandswert(k) == 'nicht lesbar':
                messlauf_stand = Path(LAGE).stat().st_mtime_ns
                if state.setdefault('messlauf', {}).get(k) == messlauf_stand:
                    break
            if len(besetzt) >= darf(k) or len(L) >= max_gesamt:
                break
            try:
                with sperren(S + 'eingang', 3):
                    gestartet = starten(k, f)
            except (OSError, ValueError, PermissionError) as exc:
                if time.time() - leer.get((k, f, 'start'), 0) > 900:
                    melde('PARTNER PRÜFEN', f, f'Start blockiert: {exc}')
                    leer[k, f, 'start'] = time.time()
                continue
            L.append(gestartet)
            if messlauf_stand is not None:
                state.setdefault('messlauf', {})[k] = messlauf_stand
            state.update(messung=messung, zuletzt=k)
            schreiben(S + 'status.json', state)
            break
    text = ', '.join(a['k'] + ' ' + a['t'] + (' unklar' if a['phase'] == 'unklar' else '') for a in L)
    atomar(LEBT, time.strftime('%d.%m. %H:%M:%S') + ' läuft: ' + text + ' | wartet: ' +
           ', '.join(f'{NAME[k]} {len(offen(k))}' for k in KIS) + (' | ' + grund if grund else ''))


if __name__ == '__main__':
    wahl = sys.argv[1] if len(sys.argv) > 1 else 'stand'
    if wahl == '_thema':
        skript, *args = sys.argv[2:]
        basis_name = os.path.basename(skript)
        if basis_name == 'neon.sh':
            o = Path(ordner_fuer('neon', args[0]))
        elif basis_name == 'kimi.sh':
            o = Path(ordner_fuer('kimi', args[0]))
        else:
            o = Path(os.environ['ASTRA_ORDNER']) if os.environ.get('ASTRA_ORDNER') else Path(skript).resolve().parent
        o.mkdir(parents=True, exist_ok=True)
        with sperren(o / 'partner'):
            sys.exit(subprocess.call([BASH, skript, *args], env=dict(os.environ, AM_PARTNER_SPERRE='1')))
    if wahl == '_auftrag':
        sys.exit(ausfuehren(*sys.argv[2:]))
    for o in (*KIS, 'laeuft', 'fertig', 'gescheitert'):
        os.makedirs(S + o, exist_ok=True)
    if wahl == 'stand':
        print({k: offen(k) for k in KIS}, 'läuft', [q.name for q in (Path(S) / 'laeuft').glob('*.md')])
    elif wahl == 'abnahme' and len(sys.argv) >= 3:
        erg = abnahme_erfassen(sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else None, ' '.join(sys.argv[4:]))
        print(json.dumps(erg, ensure_ascii=False, indent=1) if isinstance(erg, dict) else erg)
    elif wahl == 'fuellen' and len(sys.argv) > 2 and sys.argv[2] in NAME:
        with sperren(S + 'eingang', 5):
            print('eingereiht:', ', '.join(fuellen(sys.argv[2], sys.argv[3:])) or 'nichts')
    elif wahl == 'dauer':
        schutz = einmal(LEBT)
        state = None
        L, leer = None, {}
        fehler = 0
        while True:
            try:
                if state is None:
                    state = daten(S + 'status.json', {})
                    if not isinstance(state, dict):
                        raise ValueError('Ungültiger Schlangenzustand')
                if L is None:
                    L = wiederaufnahme()
                runde(L, state, leer)
                fehler = 0
            except Exception as e:
                print(time.strftime('%d.%m. %H:%M:%S'), repr(e)[:300], flush=True)
                L = state = None
                fehler += 1
                try:
                    if fehler == 3 or fehler % 90 == 0:
                        melde('PARTNER GESTÖRT', 'Schlange', str(e))
                    atomar(LEBT, f'FEHLER {e!r}'[:200])
                except OSError as aus:
                    print(aus, file=sys.stderr, flush=True)
            time.sleep(20)
    else:
        sys.exit(__doc__)
