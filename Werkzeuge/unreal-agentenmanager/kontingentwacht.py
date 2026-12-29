"""Kontingentwächter: Claude, Astra (OpenAI), Neon (Google) und optional Kimi (Moonshot AI).
   python -X utf8 kontingentwacht.py einmal                 ein Durchgang mit Anzeige (schreibt Stand und Alarme)
   python -X utf8 kontingentwacht.py dauer                  alle 5 min (Dauerprozess, startet kontingentwacht_start.ps1)
   python -X utf8 kontingentwacht.py claude <Prozent> ["TT.MM.JJJJ HH:MM"] [laufende Helfer]
   python -X utf8 kontingentwacht.py kimi <Monat%> "<Monat-Reset>" [<5h%> "<5h-Reset>"]      Eintrag durch die Regelprüfung (wie bei Claude)
   Quellen: Claude = Datei der Regelprüfung / Statuszeile, Astra = Codex-Protokolle (mit Token-Zwischenschätzung nur in der Anzeige), Neon = `agy usage --json` (Bruchwert, Fallback Text), Kimi = Eintrag der Regelprüfung (`kontingent.kimi_datei`, zwei Fenster: Monat + 5 Stunden; Rücksetzzeiten immer echt, nie geraten).
   Hinweis zum Kimi-CLI-Abruf (ABGESCHALTET bis zur Freigabe durch die Leitung): Bei `kontingent.kimi_cli_abruf_freigegeben = true` würde der Wächter das OAuth-Access-Token aus `~/.kimi-code/credentials/*.json` (Feld `access_token`) nur im Arbeitsspeicher lesen und `GET <kimi_base_url>/usages` (Standard `https://api.kimi.ai/coding/v1/usages`) abfragen. Zugangsdaten werden niemals ausgegeben, protokolliert oder kopiert.
   Besonderheit Kimi: „zu langsam“ steht NUR als Hinweis im Stand, löst NIE einen Alarm aus und ist nie Grund für mehr oder andere Arbeit."""
import calendar
import datetime as d
from decimal import Decimal, ROUND_HALF_UP
import json
import math
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from einstellungen import E, PROTOKOLLE, Z
from wachhilfe import atomar as schreibe, sperren, einmal, ende, alarm_zeile

K = E['kontingent']; PARTNER = E['partner']
CSV = Z + K.get('verlauf', 'kontingente.csv'); STAND = PROTOKOLLE + 'KONTINGENTSTAND.md'; ALARM = Z + 'helferwacht_alarm.jsonl'; LEBT = Z + 'kontingentwacht_lebt.txt'; MERK = Z + 'kontingentwacht_merk.json'; LAGE = Z + 'kontingentlage.json'
WOCHE = d.timedelta(days=7); VERALTET = d.timedelta(hours=1)
ASTRA_GEWICHTE = (1.02809439, 0.02678458, 4.94174090)


class NichtAngemeldet(LookupError):
    """Signalisiert eine fehlende oder abgelaufene Anmeldung beim Anbieter (sofortiger Alarm)."""


def stunden(a, b):
    return (a.timestamp() - b.timestamp()) / 3600


def prozentwert(x):
    if isinstance(x, bool):
        raise ValueError('Boolescher Wert ist kein Prozentwert')
    p = float(x)
    if not math.isfinite(p) or not 0 <= p <= 100:
        raise ValueError('Prozentwert außerhalb 0 bis 100')
    return p


def komma(wert, stellen=2):
    return str(Decimal(str(wert)).quantize(Decimal(1).scaleb(-stellen), rounding=ROUND_HALF_UP)).replace('.', ',')


def prozent_text(wert, geschaetzt=False):
    zahl = komma(wert, 2 if geschaetzt or wert != int(wert) else 0)
    return f'≈{zahl} % (geschätzt)' if geschaetzt else f'{zahl} %'


def lies_zeit(t):
    s = str(t).strip()
    for form in ('%d.%m.%Y %H:%M', '%d.%m.%Y, %H:%M', '%Y-%m-%d %H:%M'):
        try:
            return d.datetime.strptime(s, form)
        except ValueError:
            pass
    z = d.datetime.fromisoformat(s.replace('Z', '+00:00'))
    return d.datetime.fromtimestamp(z.timestamp()) if z.tzinfo else z


def add_monat(dt):
    m = dt.month + 1
    j = dt.year + (1 if m > 12 else 0)
    m = 1 if m > 12 else m
    return dt.replace(year=j, month=m, day=min(dt.day, calendar.monthrange(j, m)[1]))


def weiter(p, ziel, vom, n, spanne=WOCHE):
    """Liegt das Zurücksetzen schon hinter uns, gilt die neue Spanne. Stammt der Zählerstand noch von davor, fehlt der neue Stand."""
    if spanne.total_seconds() <= 0:
        raise ValueError('Ungültige Spanne')
    if ziel.timestamp() > n.timestamp():
        return p, ziel
    r = (n.timestamp() - ziel.timestamp()) // spanne.total_seconds()
    ende_ts = ziel.timestamp() + (r + 1) * spanne.total_seconds()
    if vom.timestamp() < ende_ts - spanne.total_seconds():
        raise LookupError('Neuer Zählerstand nach Rücksetzung fehlt')
    return p, d.datetime.fromtimestamp(ende_ts)


# --- Quellen: (verbraucht in %, Zurücksetzen, Zählerstand von, kurzes Fenster (h5%, ende5) oder None) ---
def claude_zeilen():
    try:
        with open(K['claude_datei'], encoding='utf-8-sig') as f:
            q = [z.split(';') for z in f.read().splitlines() if z.strip()]
    except FileNotFoundError:
        return []
    return [(lies_zeit(z[0]), prozentwert(z[1]), int(z[2]) if len(z) > 2 and z[2] else 0, lies_zeit(z[3]) if len(z) > 3 and z[3] else None) for z in q]


def statuswert(n):
    profil = K.get('claude_statusprofil')
    if not profil:
        return None
    datei = Path(K['claude_statusordner']) / ('claude-usage-' + re.sub('[^A-Za-z0-9]', '_', profil))
    try:
        with datei.open(encoding='utf-8-sig') as f:
            zeilen = f.read(8192).split()
        vom = d.datetime.fromtimestamp(int(zeilen[0]))
        if not 0 <= n.timestamp() - vom.timestamp() < K.get('claude_statusfrist_s', 1200):
            return None
        w = next(x.split('|') for x in zeilen if x.startswith('7d|'))
        ziel = d.datetime.fromtimestamp(float(w[2])) if re.fullmatch(r'\d+(?:\.\d+)?', w[2]) else lies_zeit(w[2])
        if not 0 < stunden(ziel, n) <= 169:
            return None
        return prozentwert(w[1]), ziel, vom, None
    except (OSError, ValueError, IndexError, OverflowError, StopIteration):
        return None


def claude(n=None):
    n = n or d.datetime.now()
    wert = statuswert(n)
    if wert:
        return wert
    L = claude_zeilen()
    if not L:
        raise LookupError('noch kein Verbrauch eingetragen (Regelprüfung)')
    vom, p, _, ziel = L[-1]
    if not ziel and not K['claude_zuruecksetzen']:
        raise LookupError('Zeitpunkt des Zurücksetzens fehlt')
    p, ziel = weiter(p, ziel or lies_zeit(K['claude_zuruecksetzen']), vom, n)
    return p, ziel, vom, None


def claude_mit_art(n=None):
    n = n or d.datetime.now()
    wert = statuswert(n)
    if wert:
        return (*wert, True)
    p, ziel, vom, kurz = claude(n)
    return p, ziel, vom, kurz, False


def astra_dateien(n):
    base = Path(PARTNER['astra']['zuhause']) / 'sessions'
    dateien = []
    for t in range(-1, 8):
        for p in (base / (n - d.timedelta(days=t)).strftime('%Y/%m/%d')).glob('*.jsonl'):
            try:
                dateien.append((p.stat().st_mtime, p))
            except OSError:
                continue
    return sorted(dateien, reverse=True)


def astra(n):
    best = None
    for m, p in astra_dateien(n):
        if best and m < best[0] - 60:
            break
        try:
            for z in reversed(ende(p, 2_000_000).splitlines()):
                if '"rate_limits"' not in z:
                    continue
                try:
                    j = json.loads(z)
                    r = j['payload']['rate_limits']
                    if not r or r.get('limit_id') not in (None, 'codex'):
                        continue
                    ts = lies_zeit(j['timestamp']).timestamp()
                    if ts > n.timestamp() + 60:
                        continue
                    fenster = {int(v['window_minutes']): (prozentwert(v['used_percent']),
                               d.datetime.fromtimestamp(int(v['resets_at'])))
                               for v in (r.get('primary'), r.get('secondary')) if v}
                    if 10080 not in fenster:
                        continue
                    if not best or ts > best[0]:
                        best = ts, fenster[10080], fenster.get(300)
                    break
                except (ValueError, KeyError, TypeError, AttributeError, OverflowError):
                    continue
        except OSError:
            continue
    if not best:
        raise LookupError('Kein Codex-Wochenzähler in den letzten acht Tagen')
    ts, (p, z), kurz = best
    return p, z, d.datetime.fromtimestamp(ts), kurz


def astra_schaetzung(stand, token):
    if type(stand) not in (int, float) or not 0 < stand < 100 or stand != int(stand) or token is None:
        return None
    frisch = cache = ausgang = 0
    for u in token:
        if not isinstance(u, dict):
            return None
        a, b, c = (u.get(k) for k in ('input_tokens', 'cached_input_tokens', 'output_tokens'))
        if not all(type(v) is int and 0 <= v <= sys.maxsize for v in (a, b, c)) or b > a:
            return None
        frisch += a - b; cache += b; ausgang += c
    punkte = sum(x * w for x, w in zip((frisch, cache, ausgang), ASTRA_GEWICHTE)) / 1e6
    return stand + min(punkte, .99) if punkte > 0 else None


def astra_zwischenstand(stand, ziel, vom):
    if type(stand) not in (int, float) or not 0 < stand < 100 or stand != int(stand):
        return None
    bis = vom.timestamp(); ab = bis - 6 * 3600; ereignisse = []; lesegrenze = 24_000_000
    for m, pfad in astra_dateien(vom):
        if m < ab:
            break
        try:
            gekuerzt = pfad.stat().st_size > lesegrenze
            zeilen = ende(pfad, lesegrenze).splitlines()
        except OSError:
            return None
        for zeile in zeilen:
            if '"token_count"' not in zeile or '"rate_limits"' not in zeile:
                continue
            try:
                j = json.loads(zeile); a = j['payload']
                if j.get('type') != 'event_msg' or a.get('type') != 'token_count':
                    continue
                r = a['rate_limits']
                if not r or r.get('limit_id') not in (None, 'codex'):
                    continue
                ts = lies_zeit(j['timestamp']).timestamp()
                if gekuerzt:
                    ab = max(ab, ts); gekuerzt = False
                if not ab <= ts <= bis:
                    continue
                w = next(v for v in (r.get('primary'), r.get('secondary')) if v and v.get('window_minutes') == 10080)
                if abs(int(w['resets_at']) - ziel.timestamp()) > 60:
                    continue
                p = prozentwert(w['used_percent']); info = a.get('info') or {}
                total = (info.get('total_token_usage') or {}).get('total_tokens')
                ereignisse.append((ts, p, pfad, total, info.get('last_token_usage')))
            except (ValueError, KeyError, TypeError, AttributeError, OverflowError, StopIteration, OSError, IndexError):
                continue
    ereignisse.sort(key=lambda e: e[0])
    if not ereignisse or ereignisse[-1][:2] != (bis, stand):
        return None
    vorher = False; start = None; gesehen = set(); token = []
    for ts, p, pfad, total, u in ereignisse:
        if ts < ab:
            continue
        if p > stand:
            return None
        if start is None:
            if p < stand:
                vorher = p == stand - 1
            elif vorher:
                start = ts
            else:
                return None
        elif p != stand and (p != stand - 1 or ts - start > 60):
            return None
        key = (pfad, total if type(total) is int else ts)
        if key not in gesehen and start is not None:
            token.append(u)
        gesehen.add(key)
    return astra_schaetzung(stand, token)


def agy_aufruf(*args):
    u = {k: v for k, v in os.environ.items() if not k.startswith('CLAUDE') and k != 'GEMINI_API_KEY'}
    prog = PARTNER['neon']['programm']
    return subprocess.run([shutil.which(prog) or prog, *args], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=60, env=u, creationflags=0x08000000, stdin=subprocess.DEVNULL, check=True).stdout


def neon_text():
    return agy_aufruf('usage')


def neon_aus_json(roh, n):
    j = json.loads(roh)
    if j.get('status') not in (None, 'SUCCESS'):
        raise LookupError('agy --json: unerwarteter Status')
    name = PARTNER['neon']['zaehler']
    B = next(g for g in j['command']['data']['groups'] if g.get('name') == name)['buckets']
    def wert(fenster):
        b = next((b for b in B if b.get('window') == fenster and 'argon' not in str(b.get('id') or '').lower()), None)
        if b is None:
            return None
        rf = b.get('remaining_fraction')
        if type(rf) not in (int, float) or not math.isfinite(rf) or not 0 <= rf <= 1:
            raise ValueError('agy --json: ungültiger Rest')
        return round((1 - rf) * 100, 6), (lies_zeit(b['reset_time']) if b.get('reset_time') else None)
    w = wert('weekly'); h = wert('5h')
    if w is None:
        raise LookupError('agy --json: Wochenlimit fehlt')
    if w[1] is None and w[0] > 0:
        raise LookupError('agy --json: Rücksetzzeit fehlt für Woche')
    if h is not None and h[1] is None:
        h = None if h[0] == 0 else (_ for _ in ()).throw(LookupError('agy --json: Rücksetzzeit fehlt für 5h'))
    return w[0], (w[1] or n + WOCHE), n, h


def neon(n):
    try:
        return neon_aus_json(agy_aufruf('usage', '--json'), n)
    except Exception:
        pass
    a = neon_text(); name = re.escape(PARTNER['neon']['zaehler'])
    def wert(art):
        m = re.search(name + r'\s+' + art + r'[ \t]+Limit Remaining[ \t]+([\d.,]+)%[ \t]*(\d{4}-\S+)?', a)
        if m and not m[2] and prozentwert(m[1].replace(',', '.')) == 100:
            if art == 'Five Hour':
                return None
            if art == 'Weekly':
                return 0.0, n + WOCHE
        if not m or not m[2]:
            raise LookupError('agy: Zähler oder Rücksetzzeit fehlt für ' + art)
        return 100 - prozentwert(m[1].replace(',', '.')), lies_zeit(m[2])
    p, ziel = wert('Weekly')
    return p, ziel, n, wert('Five Hour')


# --- Kimi (Monat + 5 Stunden; Rücksetzzeiten immer echt, nie geraten) ---
def _ratio_prozent(wert):
    if isinstance(wert, bool) or wert is None:
        return None
    v = float(wert)
    if not math.isfinite(v) or v < 0:
        return None
    return round(min(100.0, v * 100.0), 4)


def kimi_aus_payload(data, n):
    """Parst Kimi-/usages-JSON (v2.11.1 `usages.limit_*` oder v1 `usage`/`limits[]`). Rücksetzzeiten werden NIE geraten."""
    if not isinstance(data, dict):
        raise LookupError('Kimi-Antwort ist kein JSON-Objekt')
    if isinstance(data.get('usages'), dict):
        u = data['usages']
        haupt = next((u[k] for k in ('limit_month_total', 'limit_month_code') if isinstance(u.get(k), dict)), None)
        if haupt is None:
            raise LookupError('Monatslimit fehlt in Kimi-Antwort')
        p = _ratio_prozent(haupt.get('used_ratio'))
        if p is None or not haupt.get('reset_time'):
            raise LookupError('Monatswert oder Rücksetzzeit fehlt in Kimi-Antwort')
        ziel = lies_zeit(haupt['reset_time'])
        kurz = None
        e5 = u.get('limit_5h')
        if isinstance(e5, dict) and e5.get('used_ratio') is not None:
            p5 = _ratio_prozent(e5.get('used_ratio'))
            if p5 is None:
                raise LookupError('5-Stunden-Wert ungültig in Kimi-Antwort')
            if e5.get('reset_time'):
                kurz = (p5, lies_zeit(e5['reset_time']))
            elif p5 > 0:
                raise LookupError('5-Stunden-Rücksetzzeit fehlt in Kimi-Antwort')
        return p, ziel, n, kurz
    if isinstance(data.get('usage'), dict):
        u = data['usage']
        if not (u.get('resetTime') or u.get('reset_time')):
            raise LookupError('Monats-Rücksetzzeit fehlt in Kimi-Antwort')
        lim = float(u.get('limit') or 100)
        used = float(u['used']) if u.get('used') is not None else lim - float(u['remaining'])
        p = prozentwert(round(used / lim * 100.0, 4))
        ziel = lies_zeit(u.get('resetTime') or u.get('reset_time'))
        kurz = None
        for eintrag in data.get('limits') or []:
            win = eintrag.get('window') or {}; det = eintrag.get('detail') or {}
            if win.get('duration') == 300 and 'MINUTE' in str(win.get('timeUnit', '')).upper():
                if not (det.get('resetTime') or det.get('reset_time')):
                    raise LookupError('5-Stunden-Rücksetzzeit fehlt in Kimi-Antwort')
                l5 = float(det.get('limit') or 100)
                u5 = float(det['used']) if det.get('used') is not None else l5 - float(det['remaining'])
                kurz = (prozentwert(round(u5 / l5 * 100.0, 4)), lies_zeit(det.get('resetTime') or det.get('reset_time')))
                break
        return p, ziel, n, kurz
    raise LookupError('Unbekanntes Kimi-Kontingentformat')


def kimi_cli_abruf(n):
    """Direkter Abruf über Kimi-Code-/usages.
    STANDARDMÄSSIG ABGESCHALTET (`kontingent.kimi_cli_abruf_freigegeben = false`).
    Bei ausdrücklicher Freigabe durch die Leitung:
    - Gelesene Datei: `<KIMI_CODE_HOME oder ~/.kimi-code>/credentials/*.json` (Feld `access_token` / `accessToken`, nur im RAM).
    - Abgefragte Adresse: `GET <kontingent.kimi_base_url>/usages` (Standard `https://api.kimi.ai/coding/v1/usages`).
    Zugangsdaten werden niemals ausgegeben, protokolliert oder kopiert."""
    if K.get('kimi_cli_abruf_freigegeben') is not True:
        return None
    home = os.environ.get('KIMI_CODE_HOME') or os.path.join(os.path.expanduser('~'), '.kimi-code')
    cdir = os.path.join(home, 'credentials')
    tok = None
    if os.path.isdir(cdir):
        dateien = sorted((Path(cdir)).glob('*.json'), key=lambda pf: pf.stat().st_mtime, reverse=True)
        for pf in dateien:
            try:
                with pf.open(encoding='utf-8') as h:
                    obj = json.load(h)
                cand = obj.get('access_token') or obj.get('accessToken')
                if isinstance(cand, str) and cand.strip():
                    tok = cand.strip(); break
            except (OSError, ValueError, AttributeError):
                continue
    if not tok:
        raise NichtAngemeldet('Kimi nicht angemeldet (keine gültige CLI-Sitzung vorhanden)')
    url = K.get('kimi_base_url', 'https://api.kimi.ai/coding/v1').rstrip('/') + '/usages'
    req = urllib.request.Request(url, headers={'Authorization': f'Bearer {tok}', 'Accept': 'application/json', 'User-Agent': 'KimiCLI/2.11.1'})
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            payload = json.loads(resp.read().decode('utf-8', 'replace'))
    except urllib.error.HTTPError as e:
        if e.code in (401, 403):
            raise NichtAngemeldet(f'Kimi nicht angemeldet (HTTP {e.code} bei /usages)') from None
        raise LookupError(f'Kimi /usages Fehler HTTP {e.code}') from None
    except Exception as e:
        raise LookupError(f'Kimi /usages nicht erreichbar ({type(e).__name__})') from None
    return kimi_aus_payload(payload, n)


def kimi_zeilen():
    """Liest die von der Regelprüfung gepflegte Kimi-Datei: zeit;monat%;monat_reset;h5%;h5_reset."""
    pfad = K.get('kimi_datei', Z + 'kontingent_kimi.csv')
    try:
        with open(pfad, encoding='utf-8-sig') as f:
            q = [z.split(';') for z in f.read().splitlines() if z.strip()]
    except FileNotFoundError:
        return []
    out = []
    for z in q:
        if len(z) < 3 or not z[2].strip():
            raise ValueError('Kimi-Zeile unvollständig (Monats-Rücksetzzeit fehlt)')
        vom = lies_zeit(z[0]); mp = prozentwert(z[1].replace(',', '.')); mz = lies_zeit(z[2])
        kurz = None
        if len(z) >= 5 and z[3].strip() != '':
            if not z[4].strip():
                raise ValueError('Kimi-Zeile unvollständig (5h-Rücksetzzeit fehlt)')
            kurz = (prozentwert(z[3].replace(',', '.')), lies_zeit(z[4]))
        out.append((vom, mp, mz, kurz))
    return out


def kimi(n=None):
    n = n or d.datetime.now()
    marker = Path(Z) / 'kimi_nicht_angemeldet.txt'
    if marker.is_file():
        try:
            teile = marker.read_text(encoding='utf-8-sig').strip().split(' ', 1)
            ts = int(teile[0])
            if 0 <= n.timestamp() - ts < 86400:
                raise NichtAngemeldet(teile[1] if len(teile) > 1 else 'Kimi nicht angemeldet')
        except (OSError, ValueError):
            pass
    if K.get('kimi_cli_abruf_freigegeben') is True:
        wert = kimi_cli_abruf(n)
        if wert is not None:
            return wert
    L = kimi_zeilen()
    if not L:
        raise LookupError('noch kein Kimi-Verbrauch eingetragen (Regelprüfung; CLI-Abruf ist abgeschaltet)')
    vom, mp, mz, kurz = L[-1]
    if mz.timestamp() <= n.timestamp():
        raise LookupError('Monats-Rücksetzung vorbei, frischen Kimi-Stand eintragen')
    if kurz and kurz[1].timestamp() <= n.timestamp():
        raise LookupError('5-Stunden-Fenster abgelaufen, frischen Kimi-Stand eintragen')
    return mp, mz, vom, kurz


QUELLE = {'claude': claude, 'astra': astra, 'neon': neon, 'kimi': kimi}


# --- Beurteilung ---
def urteil(V, p, soll, rest, n, genau=False, monat=False):
    p_hoch = .05 if monat else .15
    p_tief = min(.05, soll * .25) if monat else .05
    schnell = soll * 1.35 + p_hoch; langsam = soll * .7 - p_tief; lage, ist = 'sammelt noch', None
    if p >= 99.5:
        return 'GRENZE', '100 % erreicht, nur noch das Wichtigste, Arbeit an die anderen KIs geben', None
    for zeit, stand in reversed(V):
        t = stunden(n, zeit)
        if t < 25 / 60 or t > 12.5:
            continue
        mehr = max(0., p - stand); reicht = soll * t >= (1.0 if monat else 3.0) or t >= 11.5; unsicher = .5 if reicht else 1.
        if genau:
            unsicher = .01
            reicht = True
        neu = 'zu schnell' if (mehr - unsicher) / t > schnell else 'zu langsam' if (mehr + unsicher) / t < langsam else 'passt' if reicht else None
        if neu:
            lage, ist = neu, mehr / t; break
    if lage == 'sammelt noch':
        return lage, f'Soll {komma(soll)} % je h, noch kein sicheres Tempo; nach Soll weiterarbeiten', None
    if lage == 'zu schnell':
        return lage, f'Aufträge strecken: Soll {komma(soll)} % je h, zuletzt {komma(ist)}; so wären 100 % schon am {d.datetime.fromtimestamp(n.timestamp() + (100 - p) / ist * 3600):%d.%m., %H:%M} erreicht', ist
    if lage == 'zu langsam':
        if monat:
            return lage, f'Hinweis: unter Monatssoll ({komma(soll)} % je h, zuletzt {komma(ist)}); Kimi trotzdem nur passende, freigegebene Aufgaben geben', ist
        return lage, f'mehr Aufträge geben: Soll {komma(soll)} % je h, zuletzt {komma(ist)}; am Ende blieben {max(0, 100 - p - ist * rest):.0f} % ungenutzt', ist
    return lage, f'Soll {komma(soll)} % je h, zuletzt {komma(ist)}', ist


def tempo(q, p, ziel, kurz, V, n, m, vom=None, genau=False):
    vom = vom or n
    rest = stunden(ziel, n)
    if rest <= 0:
        raise LookupError('Rücksetzung vorbei, frischen Zähler abwarten')
    monat = (q == 'kimi')
    soll = (100 - p) / rest
    zusatz = ''
    zu_frueh = False
    plan = 0.
    if kurz:
        h, ende5 = kurz
        diff = stunden(ende5, n)
        if not 0 < diff <= 5.05 or stunden(ende5, vom) > 5.05:
            raise LookupError('Fünfstundenstand abgelaufen oder widersprüchlich')
        eff_diff = min(diff, rest)
        kurzsoll = (100 - h) / eff_diff
        faktor = K.get('fensteranteil', {}).get(q, .26 if q == 'neon' else None)
        if faktor is not None:
            if not 0 < faktor <= 1:
                raise ValueError('Fensteranteil außerhalb (0,1]')
            soll = min(soll, kurzsoll * faktor)
        plan = max(0., 100 - 20 * diff)
        zu_frueh = (rest > diff) and (h > plan + 8)
        zusatz = f' · 5-Stunden-Fenster {prozent_text(h)} bis {ende5:%d.%m. %H:%M}, höchstens {komma(kurzsoll)} Fensterpunkte/h'
        if faktor is not None:
            weitere = math.ceil(max(0., rest - diff) / 5)
            maximal = p + (100 - h + 100 * weitere) * faktor
            if maximal < 99.5:
                zusatz += f' · Ziel mit diesem Fensteranteil rechnerisch unerreichbar (höchstens ca. {maximal:.1f} %)'
        if h >= 97:
            return 'GRENZE', f'5-Stunden-Fenster voll, neue Aufträge ab {ende5:%H:%M}' + zusatz, None, soll
    ist_genau = genau or (q == 'kimi') or (q in ('claude', 'neon') and p != int(p))
    lage, was, ist = urteil(V, p, soll, rest, vom, ist_genau, monat=monat)
    if zu_frueh and lage != 'GRENZE':
        lage, was = 'zu schnell', f'Kurzes Fenster vor Plan ({plan:.1f} %), neue Aufträge strecken'
    return lage, was + zusatz, ist, soll


def runde(n=None):
    with sperren(CSV, 5):
        return _runde(n or d.datetime.now())


def _runde(n):
    alt, merk, zeilen, neu, kurzform, lagen = [], {}, [], [], [], {}
    if os.path.exists(CSV):
        for z in ende(CSV, 500000).splitlines():
            if not z.strip():
                continue
            try:
                a, k, b = z.split(';')
                prozentwert(b)
                if lies_zeit(a).timestamp() <= n.timestamp():
                    alt.append([a, k, b])
            except (ValueError, OverflowError):
                print('Ungültige Verlaufszeile ausgelassen', file=sys.stderr)
    try:
        merk = json.loads(Path(MERK).read_text(encoding='utf-8-sig'))
        if not isinstance(merk, dict):
            merk = {}
    except (OSError, ValueError):
        pass
    for q in K['quellen']:
        name = PARTNER[q]['anzeige'] if q in PARTNER else 'Claude'
        m = merk.setdefault(name, {})
        if not isinstance(m, dict):
            m = merk[name] = {}
        try:
            genau = False
            if q == 'claude' and QUELLE[q] is claude:
                p, ziel, vom, kurz, genau = claude_mit_art(n)
            else:
                p, ziel, vom, kurz = QUELLE[q](n)
                genau = (q == 'kimi') or (q == 'neon' and p != int(p))
            p = prozentwert(p)
            alter = stunden(n, vom)
            if q == 'astra' and (ziel.timestamp() <= n.timestamp() or (kurz and kurz[1].timestamp() <= n.timestamp())):
                if ziel.timestamp() > n.timestamp() and p >= 99.5:
                    kurz = None
                else:
                    raise LookupError('Fenster abgelaufen, ein Messlauf darf einen neuen Stand beschaffen')
            max_alter = 24.0 if q in ('claude', 'astra', 'kimi') else 1.0
            if not -1 / 60 <= alter <= max_alter and not (q == 'astra' and p >= 99.5 and alter > max_alter):
                raise LookupError('Zählerstand veraltet oder künftig. Frischen Zähler extern abfragen, Partner wartet')
            if not isinstance(m.get('vom', 0), (int, float)) or not isinstance(m.get('t', 0), (int, float)):
                m.clear()
            csv_rueckfall = (q == 'claude' and not genau and m.get('genau') is True)
            if not csv_rueckfall and vom.timestamp() < m.get('vom', 0):
                raise LookupError('Ältere Messung als zuletzt')
            V = [(lies_zeit(a), float(b)) for a, k, b in alt if k == name]
            rest = stunden(ziel, n)
            if rest <= 0 or (kurz and stunden(kurz[1], n) <= 0):
                raise LookupError('Fenster abgelaufen. Frischen Zähler extern abfragen, Partner wartet')
            try:
                vorbei = bool(m.get('ziel')) and lies_zeit(m['ziel']).timestamp() <= vom.timestamp()
            except (ValueError, TypeError, AttributeError):
                m.pop('ziel', None)
                vorbei = False
            sprung = bool(V) and p < V[-1][1] - 5
            if V and (vorbei or sprung):
                V = []
                alt = [z for z in alt if z[1] != name]
                m.clear()
                neu.append((name, 'KONTINGENT ZURÜCKGESETZT' if vorbei else 'KONTINGENT SPRUNG',
                            f'Neue Messreihe bei {prozent_text(p)}, Ziel {ziel:%d.%m. %H:%M}'))
            lage, was, ist, soll = tempo(q, p, ziel, kurz, V, n, m, vom, genau=genau)
            m.update(ziel=ziel.astimezone().isoformat(), unlesbar=0, genau=genau,
                     gesperrt_bis=max(ziel.timestamp() if p >= 99.5 else 0,
                                      kurz[1].timestamp() if kurz and kurz[0] >= 97 else 0))
            if V and int(V[-1][0].timestamp()) == int(vom.timestamp()):
                alt = [z for z in alt if z[1] != name or int(lies_zeit(z[0]).timestamp()) != int(vom.timestamp())]
            if not V or vom.timestamp() >= V[-1][0].timestamp():
                alt.append([vom.astimezone().isoformat(timespec='seconds'), name, str(p)])
            if not csv_rueckfall:
                m['vom'] = vom.timestamp()
            kurz_p = kurz[0] if kurz else None
        except NichtAngemeldet as e:
            lage = 'nicht angemeldet'
            was = str(e)[:120].replace('|', '/').replace('\n', ' ')
            zeilen.append(f'| {name} | – | – | – | – | **{lage}**: {was} |')
            kurzform.append(f'{name} {lage}')
            lagen[q] = dict(lage=lage, kurz=None)
            if m.get('lage') != lage or n.timestamp() - m.get('t', 0) > 5400:
                neu.append((name, 'KONTINGENT NICHT ANGEMELDET', was))
                m.update(lage=lage, t=n.timestamp())
            continue
        except Exception as e:
            lage = 'nicht lesbar'
            was = f'Quelle prüfen: {type(e).__name__} {str(e)[:100]}'.replace('|', '/').replace('\n', ' ')
            zeilen.append(f'| {name} | – | – | – | – | **{lage}**: {was} |')
            kurzform.append(f'{name} {lage}')
            bis = m.get('gesperrt_bis', 0)
            gesperrt = isinstance(bis, (int, float)) and bis > n.timestamp()
            lagen[q] = dict(lage='GRENZE' if gesperrt else lage, kurz=None)
            if not isinstance(m.get('unlesbar'), int) or not isinstance(m.get('t_unlesbar', 0), (int, float)):
                m.pop('t_unlesbar', None); m['unlesbar'] = 0
            m['unlesbar'] += 1
            ab = K.get('unlesbar_nach', 1 if q == 'astra' else 3)
            intervall = K.get('unlesbar_wieder')
            melden = (m['unlesbar'] == ab or m['unlesbar'] > ab and m['unlesbar'] % intervall == 0) if intervall else (m['unlesbar'] >= ab and n.timestamp() - m.get('t_unlesbar', 0) > 5400)
            if melden:
                neu.append((name, 'KONTINGENT UNLESBAR', was))
                m['t_unlesbar'] = n.timestamp()
            continue

        # Alarm-Regel: bei Kimi ist „zu langsam“ NUR Hinweis im Stand, NIE ein Alarm!
        alarm_arten = ('zu schnell', 'GRENZE') if q == 'kimi' else ('zu schnell', 'zu langsam', 'GRENZE')
        if lage in alarm_arten and (m.get('lage') != lage or n.timestamp() - m.get('t', 0) > 5400):
            art = 'KONTINGENT 5-STUNDEN-FENSTER VOLL' if (lage == 'GRENZE' and kurz_p is not None and kurz_p >= 97) else ('KONTINGENT ' + lage.upper())
            neu.append((name, art, was)); m.update(lage=lage, t=n.timestamp())
        elif lage == 'passt' or (q == 'kimi' and lage == 'zu langsam'):
            m.update(lage=lage, t=0)
        try:
            ca = astra_zwischenstand(p, ziel, vom) if q == 'astra' else None
        except Exception:
            ca = None
        anzeige_p = prozent_text(p) if ca is None else prozent_text(ca, True)
        zeilen.append(f'| {name} | {anzeige_p} | {ziel:%d.%m., %H:%M} (noch {rest:.0f} h) | {komma(soll)} | {"–" if ist is None else komma(ist)} | **{lage}**: {was} (Zählerstand von {vom:%d.%m., %H:%M}) |')
        kurzform.append(f'{name} {p:.0f} % {lage}'); lagen[q] = dict(lage=lage, kurz=kurz_p)
    if neu:
        for name, art, text in neu:
            alarm_zeile(ALARM, dict(zeit=f'{n:%d.%m.%Y %H:%M:%S}', art=art, name=name, helfer='Kontingentwächter', text=text))
    schreibe(CSV, '\n'.join(';'.join(z) for z in alt[-3000:]) + '\n'); schreibe(LAGE, json.dumps(lagen, ensure_ascii=False))
    schreibe(STAND, f'# KONTINGENTSTAND, {n:%d.%m.%Y, %H:%M} Uhr (kontingentwacht.py, alle {K["takt_s"] / 60:.0f} min)\nZiel: Claude, Astra und Neon zum Zurücksetzen auf den Punkt aufbrauchen; Kimi nur für freigegebene Aufgaben nutzen („zu langsam“ nur als Hinweis).\n\n| KI | verbraucht | Zurücksetzen | Soll % je h | Ist % je h | Lage und Anweisung |\n|---|---|---|---|---|---|\n' + '\n'.join(zeilen) + '\n')
    if 'dauer' in sys.argv:
        schreibe(LEBT, f'{n:%d.%m. %H:%M:%S} ' + ', '.join(kurzform))
    schreibe(MERK, json.dumps(merk, ensure_ascii=False))
    return zeilen, neu


def eintragen(prozent, ziel=None, helfer=0, n=None):
    if K.get('spalten') == 3:
        if ziel is not None:
            raise ValueError('Bei drei Spalten das Ziel in den Einstellungen setzen')
        from plan_kontingent import eintrag
        eintrag(prozent, helfer, n or d.datetime.now())
        return ''
    Path(K['claude_datei']).parent.mkdir(parents=True, exist_ok=True)
    with sperren(K['claude_datei'], 10):
        return _eintragen(prozent, ziel, helfer, n)


def _eintragen(prozent, ziel=None, helfer=0, n=None):
    n = n or d.datetime.now(); L = claude_zeilen(); z = ziel or (L[-1][3] if L else None) or (lies_zeit(K['claude_zuruecksetzen']) if K['claude_zuruecksetzen'] else None)
    if not z:
        raise SystemExit('Zeitpunkt des Zurücksetzens fehlt: als zweite Angabe "TT.MM.JJJJ HH:MM" mitgeben')
    if not 0 <= prozent <= 100:
        raise SystemExit('Prozent muss zwischen 0 und 100 liegen')
    if ziel and ziel <= n:
        raise SystemExit(f'Das Zurücksetzen liegt in der Vergangenheit ({ziel:%d.%m.%Y %H:%M})')
    alt_ziel = z; _, z = weiter(prozent, z, n, n)
    if L and (prozent < L[-1][1] - 2 or alt_ziel <= n):
        L = []
    L.append((n, prozent, helfer, z)); os.makedirs(os.path.dirname(K['claude_datei']) or '.', exist_ok=True)
    schreibe(K['claude_datei'], '\n'.join(f'{a.astimezone().isoformat(timespec="seconds")};{b};{c};{e.isoformat(timespec="minutes") if e else ""}' for a, b, c, e in L) + '\n')
    rest = max(.05, stunden(z, n)); soll = (100 - prozent) / rest; A = ([q for q in L if stunden(n, q[0]) >= .75][-1:] or L[:1])[0]; t = stunden(n, A[0])
    if t < .2:
        return f'{prozent:.0f} % verbraucht, noch {rest:.0f} h; Soll {soll:.2f} % je h, Tempo noch zu früh'
    ist = (prozent - A[1]) / t; a = f'{prozent:.0f} % verbraucht, noch {rest:.0f} h; Soll {soll:.2f} % je h, Ist {ist:.1f} % je h (über {t * 60:.0f} min, Ungenauigkeit ±{.5 / t:.1f})'
    if ist > 0:
        M = [q[2] for q in L if q[0] >= A[0]]; m = sum(M) / len(M)
        a += f'\nVorschlag: {max(0, round((m + 2) * soll / ist - 2))} Helfer (bisher im Mittel {m:.1f}), ungefährer Anhalt; bei „zu langsam“ schrittweise erhöhen'
    return a


def kimi_eintragen(monat_p, monat_ziel, h5_p=None, h5_ziel=None, n=None):
    """Trägt den Kimi-Verbrauch (Monat + 5 Stunden, mit echten Rücksetzzeiten) durch die Regelprüfung ein."""
    n = n or d.datetime.now()
    mp = prozentwert(monat_p)
    if not monat_ziel or monat_ziel <= n:
        raise SystemExit('Monats-Rücksetzzeit fehlt oder liegt in der Vergangenheit')
    if h5_p is not None:
        hp = prozentwert(h5_p)
        if not h5_ziel or h5_ziel <= n or stunden(h5_ziel, n) > 5.05:
            raise SystemExit('5-Stunden-Rücksetzzeit fehlt, liegt in der Vergangenheit oder > 5 h voraus')
    else:
        hp = None
    pfad = K.get('kimi_datei', Z + 'kontingent_kimi.csv')
    Path(pfad).parent.mkdir(parents=True, exist_ok=True)
    with sperren(pfad, 10):
        L = kimi_zeilen()
        if L and (mp < L[-1][1] - 2 or L[-1][2] <= n):
            L = []
        L.append((n, mp, monat_ziel, (hp, h5_ziel) if hp is not None else None))
        zeilen = [
            f'{a.astimezone().isoformat(timespec="seconds")};{b};{c.isoformat(timespec="minutes")};'
            + (f'{k[0]};{k[1].isoformat(timespec="minutes")}' if k else ';')
            for a, b, c, k in L[-500:]
        ]
        schreibe(pfad, '\n'.join(zeilen) + '\n')
    Path(Z, 'kimi_nicht_angemeldet.txt').unlink(missing_ok=True)
    return f'Kimi eingetragen: Monat {komma(mp)} % bis {monat_ziel:%d.%m.%Y %H:%M}' + (f', 5h {komma(hp)} % bis {h5_ziel:%H:%M}' if hp is not None else '')


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); wahl = sys.argv[1] if len(sys.argv) > 1 else ''
    if wahl == 'dauer':
        schutz = einmal(LEBT)
        while True:
            try:
                runde()
            except Exception as e:
                print(time.strftime('%d.%m. %H:%M:%S'), repr(e)[:300], flush=True); schreibe(LEBT, f'{time.strftime("%d.%m. %H:%M:%S")} FEHLER {e!r}'[:200])
            time.sleep(K['takt_s'])
    elif wahl == 'einmal':
        zeilen, neu = runde(); print('\n'.join(zeilen)); print('Alarme:', '; '.join(f'{b} {a}' for a, b, _ in neu) or 'keine')
    elif wahl == 'claude' and len(sys.argv) > 2:
        rest = sys.argv[3:]; ziel = lies_zeit(rest.pop(0)) if rest and not rest[0].isdigit() else None
        print(eintragen(float(sys.argv[2].replace(',', '.').rstrip('% ')), ziel, int(rest[0]) if rest else 0))
    elif wahl == 'kimi' and len(sys.argv) >= 4:
        mp = float(sys.argv[2].replace(',', '.').rstrip('% '))
        mz = lies_zeit(sys.argv[3])
        hp = float(sys.argv[4].replace(',', '.').rstrip('% ')) if len(sys.argv) >= 6 else None
        hz = lies_zeit(sys.argv[5]) if len(sys.argv) >= 6 else None
        print(kimi_eintragen(mp, mz, hp, hz))
    else:
        print(__doc__); sys.exit(2)
