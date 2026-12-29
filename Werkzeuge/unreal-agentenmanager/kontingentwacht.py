"""Kontingentwächter: Claude, Astra (OpenAI) und Neon (Google) sollen jeweils zum Zurücksetzen auf den Punkt aufgebraucht sein. Alle voll ausnutzen, keine Reserve.
   python -X utf8 kontingentwacht.py einmal                 ein Durchgang mit Anzeige (schreibt Stand und Alarme)
   python -X utf8 kontingentwacht.py dauer                  alle 5 min (Dauerprozess, startet kontingentwacht_start.ps1)
   python -X utf8 kontingentwacht.py claude <Prozent> ["TT.MM.JJJJ HH:MM" des Zurücksetzens] [laufende Helfer]      Regelprüfung trägt den Verbrauch von Claude ein und bekommt einen Vorschlag für die Zahl der Helfer
   Quellen: Claude = Datei der Regelprüfung (kontingent.claude_datei), Astra = Zähler in den Codex-Protokollen, Neon = „agy usage“. Welche gelten: kontingent.quellen in einstellungen.json.
   Schreibt KONTINGENTSTAND.md, kontingente.csv und Alarme „WACHT: KONTINGENT …“ (mithoeren.py zeigt sie). Verschickt nichts, startet keine KI, gibt nur Anweisungen an die Leitung.
   Die Zähler springen in ganzen Prozent. Deshalb urteilt er bei kleinem Soll erst nach einigen Stunden, bei einem deutlichen Ausreißer schon nach 25 Minuten."""
import datetime as d
import glob
import json
import os
import re
import shutil
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from einstellungen import E, PROTOKOLLE, Z

K = E['kontingent']; PARTNER = E['partner']
CSV = Z + 'kontingente.csv'; STAND = PROTOKOLLE + 'KONTINGENTSTAND.md'; ALARM = Z + 'helferwacht_alarm.jsonl'; LEBT = Z + 'kontingentwacht_lebt.txt'; MERK = Z + 'kontingentwacht_merk.json'; LAGE = Z + 'kontingentlage.json'
WOCHE = d.timedelta(days=7); VERALTET = d.timedelta(hours=1)


def schreibe(pfad, text):
    with open(pfad + '.neu', 'w', encoding='utf-8', newline='\n') as f:
        f.write(text)
    os.replace(pfad + '.neu', pfad)


def lies_zeit(t):
    for form in ('%d.%m.%Y %H:%M', '%d.%m.%Y, %H:%M'):
        try:
            return d.datetime.strptime(t.strip(), form)
        except ValueError:
            pass
    z = d.datetime.fromisoformat(t.strip().replace('Z', '+00:00'))
    return z.astimezone().replace(tzinfo=None) if z.tzinfo else z


def weiter(p, ziel, vom, n, spanne=WOCHE):
    """Liegt das Zurücksetzen schon hinter uns, gilt die neue Spanne. Stammt der Zählerstand noch von davor, ist er hinfällig: 0 %."""
    if ziel > n:
        return p, ziel
    while ziel + spanne <= n:
        ziel += spanne
    return (0. if vom < ziel else p), ziel + spanne


# --- Quellen: (verbraucht in %, Zurücksetzen, Zählerstand von, kurzes Fenster in % oder None) ---
def claude_zeilen():
    try:
        with open(K['claude_datei'], encoding='utf-8') as f:
            q = [z.split(';') for z in f.read().split()]
    except FileNotFoundError:
        return []
    return [(d.datetime.fromisoformat(z[0]), float(z[1]), int(z[2]) if len(z) > 2 and z[2] else 0, d.datetime.fromisoformat(z[3]) if len(z) > 3 and z[3] else None) for z in q]


def claude(n):
    L = claude_zeilen()
    if not L:
        raise LookupError('noch kein Verbrauch eingetragen (Regelprüfung)')
    vom, p, _, ziel = L[-1]
    if not ziel and not K['claude_zuruecksetzen']:
        raise LookupError('Zeitpunkt des Zurücksetzens fehlt')
    p, ziel = weiter(p, ziel or lies_zeit(K['claude_zuruecksetzen']), vom, n)
    return p, ziel, vom, None


def astra(n):
    wurzel = PARTNER['astra']['zuhause'] + '/sessions'; best = None
    for t in range(8):
        for f in glob.glob(f'{glob.escape(wurzel)}/{(n - d.timedelta(days=t)):%Y/%m/%d}/*.jsonl'):
            if best and os.path.getmtime(f) < best[0] - 3600:
                continue
            with open(f, 'rb') as h:
                h.seek(max(0, os.path.getsize(f) - 400_000)); zeilen = h.read().split(b'\n')
            for z in reversed(zeilen):
                if b'"rate_limits"' not in z:
                    continue
                try:
                    j = json.loads(z); r = j['payload']['rate_limits']; vom = d.datetime.fromisoformat(j['timestamp'].replace('Z', '+00:00')).timestamp()
                    if r.get('limit_id') not in (None, 'codex'):    # Sondertöpfe einzelner Modelle zählen nicht
                        continue
                    fenster = sorted((q for q in (r.get('primary'), r.get('secondary')) if q), key=lambda q: q['window_minutes'])
                except (ValueError, KeyError, TypeError, AttributeError):
                    continue
                if fenster and (not best or vom > best[0]):
                    best = (vom, fenster)
                if fenster:
                    break
        if best:
            break
    if not best:
        raise LookupError('kein Zählerstand in den Codex-Protokollen der letzten acht Tage')
    vom = d.datetime.fromtimestamp(best[0]); w = best[1][-1]; kurz = best[1][0] if len(best[1]) > 1 else None
    p, ziel = weiter(float(w['used_percent']), d.datetime.fromtimestamp(w['resets_at']), vom, n, d.timedelta(minutes=w['window_minutes']))
    return p, ziel, vom, float(kurz['used_percent']) if kurz and kurz['resets_at'] > n.timestamp() else None


def neon_text():
    u = {k: v for k, v in os.environ.items() if not k.startswith('CLAUDE')}; prog = PARTNER['neon']['programm']
    return subprocess.run([shutil.which(prog) or prog, 'usage'], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=60, env=u, creationflags=0x08000000, stdin=subprocess.DEVNULL).stdout


def neon(n):
    a = neon_text(); name = re.escape(PARTNER['neon']['zaehler'])
    w = re.search(name + r'\s+Weekly Limit Remaining\s+([\d.]+)%[ \t]*(\d{4}-\S+)?', a); h = re.search(name + r'\s+Five Hour Limit Remaining\s+([\d.]+)%', a)
    if not w:
        raise LookupError('Ausgabe von „agy usage“ nicht erkannt')
    p, ziel = weiter(100 - float(w[1]), lies_zeit(w[2]) if w[2] else n + WOCHE, n, n)
    return p, ziel, n, 100 - float(h[1]) if h else None


QUELLE = {'claude': claude, 'astra': astra, 'neon': neon}


# --- Beurteilung ---
def urteil(V, p, soll, rest, n):
    """-> (Lage, Anweisung, Tempo in % je h oder None). V = [(Zeit, %)] seit dem letzten Zurücksetzen.
    Geht vom kürzesten Zeitraum (25 min) aus zurück, höchstens 12 h. Ein Schritt des Zählers (1 %) ist ungewiss: Vorher urteilt er nur, wenn auch der ungünstigste Fall eindeutig ist, spätestens dort, wo 3 % zu erwarten waren."""
    schnell = soll * 1.35 + .15; langsam = soll * .7 - .05; lage, ist = 'sammelt noch', None
    if p >= 99.5:
        return 'GRENZE', '100 % erreicht, nur noch das Wichtigste, Arbeit an die anderen KIs geben', None
    for zeit, stand in reversed(V):
        t = (n - zeit).total_seconds() / 3600
        if t < 25 / 60:
            continue
        mehr = p - stand; reicht = soll * t >= 3 or t >= 12; unsicher = .5 if reicht else 1.
        neu = 'zu schnell' if (mehr - unsicher) / t > schnell else 'zu langsam' if (mehr + unsicher) / t < langsam else 'passt' if reicht else None
        if neu:
            lage, ist = neu, mehr / t; break
    if lage == 'sammelt noch':
        return lage, f'Soll {soll:.2f} % je h, noch kein sicheres Tempo; nach Soll weiterarbeiten', None
    if lage == 'zu schnell':
        return lage, f'Aufträge strecken: Soll {soll:.2f} % je h, zuletzt {ist:.2f}; so wären 100 % schon am {n + d.timedelta(hours=(100 - p) / ist):%d.%m., %H:%M} erreicht', ist
    if lage == 'zu langsam':
        return lage, f'mehr Aufträge geben: Soll {soll:.2f} % je h, zuletzt {ist:.2f}; am Ende blieben {max(0, 100 - p - ist * rest):.0f} % ungenutzt', ist
    return lage, f'Soll {soll:.2f} % je h, zuletzt {ist:.2f}', ist


def runde(n=None):
    n = n or d.datetime.now(); alt = []; merk = {}; zeilen = []; neu = []; kurzform = []; lagen = {}
    if os.path.exists(CSV):
        with open(CSV, encoding='utf-8') as f:
            alt = [z.split(';') for z in f.read().split()]
    try:
        with open(MERK, encoding='utf-8') as f:
            merk = json.load(f)
    except (OSError, ValueError):
        pass
    for q in K['quellen']:
        name = PARTNER[q]['anzeige'] if q in PARTNER else 'Claude'; m = merk.setdefault(name, {})
        try:
            p, ziel, vom, kurz = QUELLE[q](n)
        except Exception as e:
            lage = 'nicht lesbar'; was = f'Quelle prüfen: {type(e).__name__} {str(e)[:100]}'
            zeilen.append(f'| {name} | – | – | – | – | **{lage}**: {was} |'.replace('\n', ' ')); kurzform.append(f'{name} {lage}'); lagen[q] = dict(lage=lage, kurz=None)
            m['unlesbar'] = m.get('unlesbar', 0) + 1
            if m['unlesbar'] >= 3 and n.timestamp() - m.get('t_unlesbar', 0) > 5400:
                neu.append((name, 'KONTINGENT UNLESBAR', was)); m['t_unlesbar'] = n.timestamp()
            continue
        m['unlesbar'] = 0; rest = max(.05, (ziel - n).total_seconds() / 3600); V = [(d.datetime.fromisoformat(a), float(b)) for a, k, b in alt if k == name]
        vorbei = m.get('ziel') and d.datetime.fromisoformat(m['ziel']) <= n
        if V and (p < V[-1][1] - 5 or vorbei and p < V[-1][1]):     # auch bei wenig Verbrauch zählt der bekannte Zeitpunkt
            V = []; alt = [z for z in alt if z[1] != name]; m.clear()
            neu.append((name, 'KONTINGENT ZURÜCKGESETZT', f'steht wieder bei {p:.0f} %, neuer Zeitraum bis {ziel:%d.%m., %H:%M}: sofort wieder nach Soll Aufträge geben, {(100 - p) / rest:.2f} % je h'))
        m['ziel'] = ziel.isoformat(timespec='seconds'); alt.append([n.isoformat(timespec='seconds'), name, str(p)])
        soll = max(0., 100 - p) / rest; lage, was, ist = urteil(V, p, soll, rest, n)
        if q == 'claude' and n - vom > VERALTET and lage != 'GRENZE':
            lage, was = 'veraltet', f'Zählerstand zu alt, bei der Regelprüfung neu eintragen (Soll {soll:.2f} % je h)'
        if kurz is not None and kurz >= 85:
            was += f'; ACHTUNG, kurzes Zeitfenster (5 Stunden) zu {kurz:.0f} % voll, bis dahin andere KIs nehmen'
        if lage in ('zu schnell', 'zu langsam', 'GRENZE') and (m.get('lage') != lage or n.timestamp() - m.get('t', 0) > 5400):
            neu.append((name, 'KONTINGENT ' + lage.upper(), was)); m.update(lage=lage, t=n.timestamp())
        elif lage == 'passt':
            m.update(lage=lage, t=0)
        zeilen.append(f'| {name} | {p:.0f} % | {ziel:%d.%m., %H:%M} (noch {rest:.0f} h) | {soll:.2f} | {"–" if ist is None else f"{ist:.2f}"} | **{lage}**: {was} (Zählerstand von {vom:%d.%m., %H:%M}) |'); kurzform.append(f'{name} {p:.0f} % {lage}'); lagen[q] = dict(lage=lage, kurz=kurz)
    schreibe(CSV, '\n'.join(';'.join(z) for z in alt[-3000:]) + '\n'); schreibe(MERK, json.dumps(merk, ensure_ascii=False)); schreibe(LAGE, json.dumps(lagen, ensure_ascii=False))      # LAGE liest die Partner-Schlange
    schreibe(STAND, f'# KONTINGENTSTAND, {n:%d.%m.%Y, %H:%M} Uhr (kontingentwacht.py, alle {K["takt_s"] / 60:.0f} min)\nZiel: jede KI ist zum Zurücksetzen genau aufgebraucht, keine Reserve.\n\n| KI | verbraucht | Zurücksetzen | Soll % je h | Ist % je h | Lage und Anweisung |\n|---|---|---|---|---|---|\n' + '\n'.join(zeilen) + '\n')
    if neu:
        with open(ALARM, 'a', encoding='utf-8') as f:
            f.writelines(json.dumps(dict(zeit=f'{n:%d.%m.%Y %H:%M:%S}', art=art, name=name, helfer='Kontingentwächter', text=text), ensure_ascii=False) + '\n' for name, art, text in neu)
    schreibe(LEBT, f'{n:%d.%m. %H:%M:%S} ' + ', '.join(kurzform)); return zeilen, neu


def eintragen(prozent, ziel=None, helfer=0, n=None):
    """Verbrauch von Claude eintragen und die passende Zahl der Helfer vorschlagen (Tempo über mindestens 45 min; die Leitung selbst zählt wie zwei Helfer)."""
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
    schreibe(K['claude_datei'], '\n'.join(f'{a.isoformat(timespec="seconds")};{b};{c};{e.isoformat(timespec="minutes") if e else ""}' for a, b, c, e in L) + '\n')
    rest = max(.05, (z - n).total_seconds() / 3600); soll = (100 - prozent) / rest; A = ([q for q in L if (n - q[0]).total_seconds() >= 2700][-1:] or L[:1])[0]; t = (n - A[0]).total_seconds() / 3600
    if t < .2:
        return f'{prozent:.0f} % verbraucht, noch {rest:.0f} h; Soll {soll:.2f} % je h, Tempo noch zu früh'
    ist = (prozent - A[1]) / t; a = f'{prozent:.0f} % verbraucht, noch {rest:.0f} h; Soll {soll:.2f} % je h, Ist {ist:.1f} % je h (über {t * 60:.0f} min, Ungenauigkeit ±{.5 / t:.1f})'
    if ist > 0:
        M = [q[2] for q in L if q[0] >= A[0]]; m = sum(M) / len(M)
        a += f'\nVorschlag: {max(0, round((m + 2) * soll / ist - 2))} Helfer (bisher im Mittel {m:.1f}), ungefährer Anhalt; bei „zu langsam“ schrittweise erhöhen'
    return a


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); wahl = sys.argv[1] if len(sys.argv) > 1 else ''
    if wahl == 'dauer':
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
    else:
        print(__doc__); sys.exit(2)
