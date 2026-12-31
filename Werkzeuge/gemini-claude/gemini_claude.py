#!/usr/bin/env python3
"""Claude Opus 5.5 und Sonnet 5.5 über das Gemini-Ultra-Abo (Antigravity-CLI „agy“) als zusätzliche Helfer, für alle Projekte.

Eigener Topf „Claude and GPT models“: zählt weder auf das Claude-Abo noch auf die Gemini-Modelle. Immer als „… über Gemini-Abo“ benennen.

  python -X utf8 gemini_claude.py stand
  python -X utf8 gemini_claude.py plan                     wie viele Aufträge jetzt passen
  python -X utf8 gemini_claude.py lauf --auftrag a.md --ordner <Arbeitsordner> [--modell opus|sonnet] [--stufe low|medium|high] [--antwort b.md] [--weiter] [--voll] [--trotzdem]

Ohne --voll darf der Helfer nur im Arbeitsordner Dateien ändern und keine Befehle ausführen. --voll schaltet alle Rückfragen ab: nur für Ordner, die der Besitzer dafür freigegeben hat.
Exitcode 0 = Antwort da, 2 = Kontingent sagt warten, 3 = keine Antwort."""
import argparse, datetime as d, json, os, re, subprocess, sys, time
from pathlib import Path

BUCH = Path.home() / '.gemini-claude' / 'buch.csv'
VORLAUF = 10.0      # so viele Prozentpunkte darf die Woche dem gleichmäßigen Plan voraus sein, weil ein Auftrag einige Prozent auf einmal kostet
JE_AUFTRAG = 3.4    # Startwert in Prozent der Woche, danach zählt der Durchschnitt aus dem Buch
NAMEN = {'opus': ('claude-opus-5-5', 'Opus 5.5 über Gemini-Abo'), 'sonnet': ('claude-sonnet-5-5', 'Sonnet 5.5 über Gemini-Abo')}


def zeit(s):
    return d.datetime.fromisoformat(s.replace('Z', '+00:00')).astimezone().replace(tzinfo=None) if s else None


def umgebung():
    return {k: v for k, v in os.environ.items() if not k.startswith('CLAUDE') and k not in ('GEMINI_API_KEY', 'AI_AGENT', 'NO_COLOR', 'FORCE_COLOR')}


def ruf(args, **kw):
    if os.name == 'nt':
        kw.setdefault('creationflags', 0x08000000)
    return subprocess.run(['agy', *args], stdin=subprocess.DEVNULL, capture_output=True, text=True, encoding='utf-8', errors='replace', env=umgebung(), **kw)


def aus_json(roh):
    g = next(g for g in json.loads(roh)['command']['data']['groups'] if 'claude' in str(g.get('name', '')).lower())
    r = {}
    for b in g['buckets']:
        f = b.get('remaining_fraction')
        if type(f) not in (int, float) or not 0 <= f <= 1:
            raise ValueError('ungültiger Rest')
        # Bei 0 % läuft noch kein Fenster: Eine gemeldete Zeit wäre nur „jetzt plus Fensterlänge“.
        r[b['window']] = (round((1 - f) * 100, 4), zeit(b.get('reset_time')) if f < 1 else None)
    return r['weekly'], r['5h']


def lies():
    return aus_json(ruf(['usage', '--json'], timeout=60).stdout)


def plan(w):
    if w[1] is None:
        return 0.0, 168.0
    rest = max(0.0, (w[1] - d.datetime.now()).total_seconds() / 3600)
    return 100 * (1 - min(1.0, rest / 168)), rest


def je_auftrag():
    try:
        k = [float(z.split(';')[6]) for z in BUCH.read_text(encoding='utf-8').splitlines()[1:] if z.split(';')[3] == 'SUCCESS']
        k = [x for x in k[-10:] if x > .5]
        return sum(k) / len(k) if k else JE_AUFTRAG
    except (OSError, ValueError, IndexError):
        return JE_AUFTRAG


def frei(w, h):
    p, _ = plan(w)
    if h[0] >= 90 or h[0] > 0 and h[0] + 2 * je_auftrag() > 100:
        return False, '5-Stunden-Fenster fast leer' + (f', weiter ab {h[1]:%H:%M} Uhr' if h[1] else '')
    if w[0] >= 97:
        return False, 'Woche verbraucht' + (f', weiter ab {w[1]:%d.%m., %H:%M} Uhr' if w[1] else '')
    if w[0] > p + VORLAUF:
        return False, f'Woche ist mehr als {VORLAUF:.0f} Punkte vor dem Plan, weiter in rund {(w[0] - p - VORLAUF) * 1.68:.0f} Stunden'
    return True, 'frei'


def satz(w, h):
    z = lambda x: f'bis {x[1]:%d.%m., %H:%M} Uhr' if x[1] else 'Fenster beginnt mit der ersten Nutzung'
    p, rest = plan(w); k = je_auftrag(); n = max(0, int(min((p + VORLAUF - w[0]) / k, (90 - h[0]) / (2 * k))))
    return f'Claude im Gemini-Abo: Woche {w[0]:.2f} % ({z(w)}) · 5 Stunden {h[0]:.2f} % ({z(h)}) · Plan jetzt {p:.1f} % · im Schnitt {k:.1f} % je Auftrag, jetzt passen {n}, bis zum Zurücksetzen noch rund {max(0, int((100 - w[0]) / k))}'


def buche(name, thema, status, token, sek, w0, h0):
    try:
        w, h = lies()
    except Exception:      # Abfrage hängt: der Lauf selbst war trotzdem gut
        w, h = (w0, None), (h0, None)
    BUCH.parent.mkdir(exist_ok=True); neu = not BUCH.exists()
    with open(BUCH, 'a', encoding='utf-8') as f:
        if neu:
            f.write('Zeit;Modell;Thema;Status;Token;Sekunden;Woche Prozent;5h Prozent;Woche danach;5h danach\n')
        f.write(f'{time.strftime("%d.%m.%Y %H:%M:%S")};{name};{thema};{status};{token};{sek};{w[0] - w0:.2f};{h[0] - h0:.2f};{w[0]:.2f};{h[0]:.2f}\n')
    return f'Kosten: {w[0] - w0:.2f} % der Woche, {h[0] - h0:.2f} % des 5-Stunden-Fensters\n{satz(w, h)}'


def lauf(a):
    w, h = lies(); ok, grund = frei(w, h)
    if not ok and not a.trotzdem:
        print(satz(w, h)); print('WARTEN:', grund); return 2
    modell, name = NAMEN[a.modell]; ordner = Path(a.ordner).resolve(); auftrag = Path(a.auftrag).resolve(); merk = ordner / f'.gemini_claude_{a.modell}.txt'
    args = ['-p', (lambda t: t if len(t) < 28000 else f'Lies die Datei {auftrag} vollständig und erledige den Auftrag darin.')(auftrag.read_text(encoding='utf-8')), '--model', f'{modell}-{a.stufe}', '--disable-slash-commands', '--output-format', 'json', '--add-dir', str(ordner)]
    args += ['--dangerously-skip-permissions'] if a.voll else ['--mode', 'accept-edits']
    if a.weiter and merk.exists() and merk.read_text().strip():
        args += ['-r', merk.read_text().strip()]
    print('HELFER:', name, '·', a.stufe); r = ruf(args, cwd=ordner)
    try:
        j = json.loads(r.stdout); text = j.get('response') or ''; status = str(j.get('status')).replace(' ', '_'); merk.write_text(j.get('conversation_id') or (merk.read_text() if merk.exists() else ''))
        token, sek = j.get('usage', {}).get('total_tokens', 0), round(j.get('duration_seconds', 0))
    except (ValueError, AttributeError):
        text, status, token, sek = '', 'KEINE_ANTWORT', 0, 0; print(r.stderr[-400:])
    ziel = Path(a.antwort) if a.antwort else auftrag.with_name('antwort_' + auftrag.name); ziel.write_text(text, encoding='utf-8')
    print(buche(name, re.sub(r'[;\n]', ' ', a.thema or auftrag.stem), status, token, sek, w[0], h[0])); print('Antwort:', ziel)
    return 0 if text.strip() else 3


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter); s = p.add_subparsers(dest='was', required=True)
    s.add_parser('stand'); s.add_parser('plan'); l = s.add_parser('lauf')
    l.add_argument('--auftrag', required=True); l.add_argument('--ordner', required=True); l.add_argument('--modell', choices=NAMEN, default='opus'); l.add_argument('--stufe', choices=('low', 'medium', 'high'), default='high')
    l.add_argument('--antwort'); l.add_argument('--thema')
    for x in ('--weiter', '--voll', '--trotzdem'):
        l.add_argument(x, action='store_true')
    a = p.parse_args()
    if a.was == 'lauf':
        return lauf(a)
    w, h = lies(); print(satz(w, h)); ok, grund = frei(w, h); print(grund); return 0 if ok or a.was == 'stand' else 2


if __name__ == '__main__':
    sys.exit(main())
