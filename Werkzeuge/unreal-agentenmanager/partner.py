"""Auftrag an eine Partner-KI geben: Astra (OpenAI, Befehlszeile codex) oder Neon (Google, Befehlszeile agy). Modelle und Stufe stehen in einstellungen.json unter „partner“. Denkstufe immer xhigh, bewusst ohne Schalter.
   python -X utf8 partner.py <astra|neon> <thema> <nachricht.md> [neu] [--grenze Minuten] [--trocken]      aus bash bequemer über partner.sh
   Je Thema ein Ordner <Zwischenspeicher>/<partner>_<thema>: AGENTS.md (aus der Vorlage, wird bei jedem Auftrag aufgefrischt, solange die erste Zeile „aus der Vorlage erzeugt“ enthält), sitzung.txt, antwort_*.md, log_*, fehler_*.
   Ohne „neu“ wird die Sitzung des Themas fortgesetzt, „neu“ beginnt eine frische. Je Thema läuft immer nur ein Auftrag, verschiedene Themen gleichzeitig. --trocken zeigt nur den Befehl.
   partner.ohne_rueckfragen = true gibt vollen Zugriff auf Projekt und Repo (ohne Sandkasten, ohne Rückfragen; Änderungen dann über schreibrecht.py). Das gibt nur der Nutzer frei; sonst schreibt die KI nur in ihren Themenordner."""
import argparse
import ctypes
import filecmp
import json
import os
import re
import shutil
import subprocess
import sys
import time
from ctypes import wintypes

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from einstellungen import E, P, Z, hier

PART = E['partner']; UNSICHTBAR = 0x08000000; STUFE = 'xhigh'; MARKE = 'aus der Vorlage erzeugt'


def kennung(pid):
    """Startzeit eines lebenden Prozesses, sonst None. Zusammen mit der PID eindeutig, auch wenn Windows Nummern neu vergibt."""
    k = ctypes.WinDLL('kernel32', use_last_error=True); k.OpenProcess.restype = wintypes.HANDLE; h = k.OpenProcess(0x1000, False, int(pid))
    if not h:
        return None
    try:
        h = wintypes.HANDLE(h); code = wintypes.DWORD(); t = [ctypes.c_ulonglong() for _ in range(4)]
        if not k.GetExitCodeProcess(h, ctypes.byref(code)) or code.value != 259 or not k.GetProcessTimes(h, *map(ctypes.byref, t)):
            return None
        return t[0].value
    finally:
        k.CloseHandle(h)


def belegt(ordner):
    """PID des laufenden Auftrags in diesem Themenordner, sonst None"""
    try:
        with open(ordner + 'laeuft.txt', encoding='utf-8') as f:
            pid, start = map(int, f.read().split())
    except (OSError, ValueError):
        return None
    return pid if kennung(pid) == start else None


def ordner_fuer(wer, thema):
    if not re.fullmatch(r'[\w-]+', thema):
        raise SystemExit('Thema: nur Buchstaben, Ziffern, _ und -')
    return f'{Z}{wer}_{thema}/'


def vorbereiten(wer, ordner):
    os.makedirs(ordner, exist_ok=True)
    if os.path.exists(ordner + 'AGENTS.md'):
        with open(ordner + 'AGENTS.md', encoding='utf-8') as f:
            if MARKE not in f.readline():                           # eigene Regeln dieses Themas: nicht anfassen
                return
    with open(PART[wer]['vorlage'] or hier + 'vorlagen/AGENTS_partner.md', encoding='utf-8') as f:
        t = f.read()
    art = '[frei]' if PART['ohne_rueckfragen'] is True else '[eng]'      # Zeilen für vollen Zugriff oder nur den eigenen Ordner
    t = ''.join(z.replace(art, '') for z in t.splitlines(True) if not z.startswith(('[frei]', '[eng]')) or z.startswith(art)); repo = E['schreibrecht']['repo']
    for a, b in (('{partner}', PART[wer]['anzeige']), ('{projekt}', E['projekt']), ('{wurzel}', P.rstrip('/')), ('{ordner}', ordner.rstrip('/')), ('{werkzeug}', hier.rstrip('/')), ('{thema}', ordner.rstrip('/').split('/')[-1]), ('{unreal}', E['unreal']['version']), ('{repo}', f' und das Repo ({repo})' if repo else '')):
        t = t.replace(a, b)
    with open(ordner + 'AGENTS.md', 'w', encoding='utf-8', newline='\n') as f:
        f.write(t)


def befehl(wer, ordner, name, sitzung):
    """-> (Befehl, Text für die Eingabe oder None)"""
    q = PART[wer]; prog = shutil.which(q['programm']) or (q['programm'] if os.path.isfile(q['programm']) else None); frei = PART['ohne_rueckfragen'] is True; W = lambda p: p.replace('/', os.sep)
    if not prog:
        raise SystemExit(f'{q["programm"]} nicht gefunden (partner.{wer}.programm in einstellungen.json)')
    with open(ordner + name + '.md', encoding='utf-8-sig') as f:
        text = f.read()
    if not text.strip():
        raise SystemExit(f'{name}.md ist leer')
    if wer == 'astra':
        rechte = ['--dangerously-bypass-approvals-and-sandbox'] if frei else ['-c', 'sandbox_mode=workspace-write', '-c', 'approval_policy=never']
        g = ['-m', q['modell'], '-c', 'model_reasoning_effort=' + STUFE, '-c', 'project_doc_max_bytes=1048576', *rechte, '--skip-git-repo-check', '--json', '-o', f'antwort_{name}.md']
        return ([prog, 'exec', 'resume', sitzung, *g, '-'] if sitzung else [prog, 'exec', *g, '-C', W(ordner.rstrip('/')), '-']), text
    if len(text) > 20000 or prog.lower().endswith(('.cmd', '.bat')):      # Windows begrenzt die Befehlszeile, .cmd verträgt keine Zeilenumbrüche
        text = f'Dein Auftrag steht in der Datei {name}.md in deinem Ordner {ordner.rstrip("/")}. Lies sie ganz und führe sie aus.'
    rechte = ['--dangerously-skip-permissions'] if frei else ['--mode', 'accept-edits', '--sandbox']
    return [prog, '-p', text, '--model', q['modell'], '--effort', STUFE, *rechte, '--output-format', 'json', '--add-dir', W(ordner.rstrip('/')), *(['-r', sitzung] if sitzung else [])], None


def umgebung(wer):      # die Partner sollen nicht glauben, sie liefen in Claude Code
    u = {k: v for k, v in os.environ.items() if not re.match(r'CLAUDE|NO_COLOR|AI_AGENT|FORCE_COLOR', k)}
    return u | {'CODEX_HOME': PART['astra']['zuhause'].replace('/', os.sep)} if wer == 'astra' else u


def auftrag(wer, thema, nachricht, neu=False, grenze=None, trocken=False):
    """-> Rückgabewert: 0 nur, wenn die KI fehlerfrei endete UND eine Antwort da ist"""
    o = ordner_fuer(wer, thema); vorbereiten(wer, o); name = re.sub(r'\.md$', '', os.path.basename(nachricht)); ziel = o + name + '.md'
    if os.path.isfile(nachricht) and os.path.abspath(nachricht) != os.path.abspath(ziel):
        if os.path.exists(ziel) and not filecmp.cmp(nachricht, ziel, shallow=False):
            raise SystemExit(f'{ziel} gibt es schon mit anderem Inhalt: Nachricht umbenennen')
        shutil.copyfile(nachricht, ziel)
    if not os.path.isfile(ziel):
        raise SystemExit(f'{nachricht} nicht gefunden')
    sitzung = ''
    if not neu and os.path.exists(o + 'sitzung.txt'):
        with open(o + 'sitzung.txt', encoding='utf-8') as f:
            sitzung = f.read().strip()
    bef, ein = befehl(wer, o, name, sitzung)
    if trocken:
        print('TROCKEN:', json.dumps([q if len(q) < 200 else q[:200] + '…' for q in bef], ensure_ascii=False)); return 0
    if belegt(o):
        raise SystemExit(f'In {o} läuft schon ein Auftrag (PID {belegt(o)}): warten oder anderes Thema nehmen')
    with open(o + 'laeuft.txt', 'w', encoding='utf-8') as f:
        f.write(f'{os.getpid()} {kennung(os.getpid())}')
    antwort = o + f'antwort_{name}.md'; log = o + f'log_{name}.json' + ('l' if wer == 'astra' else ''); open(antwort, 'w').close(); ab = time.time(); grenze = grenze or PART['zeitgrenze_min']; aus = ''
    try:
        with open(log, 'wb') as l, open(o + f'fehler_{name}.txt', 'wb') as e:
            p = subprocess.Popen(bef, cwd=o, env=umgebung(wer), stdin=subprocess.PIPE if ein else subprocess.DEVNULL, stdout=l, stderr=e, creationflags=UNSICHTBAR)
            if ein:
                try:
                    p.stdin.write(ein.encode('utf-8')); p.stdin.close()
                except OSError:
                    pass                                            # gleich beendet: der Rückgabewert sagt es
            punkt = gewachsen = ab; groesse = 0
            while p.poll() is None:
                time.sleep(.2 if time.time() - ab < 5 else 2); jetzt = time.time(); g = os.path.getsize(log)
                if g != groesse:
                    groesse, gewachsen = g, jetzt
                if jetzt - punkt > 60 and jetzt - gewachsen < PART['stille_min'] * 60:      # Lebenszeichen für den Agentenmanager, endet bei langer Stille: dann meldet er STEHT STILL
                    print('.', end='', flush=True); punkt = jetzt
                if jetzt - ab > grenze * 60:
                    subprocess.run(['taskkill', '/PID', str(p.pid), '/T', '/F'], capture_output=True, creationflags=UNSICHTBAR); aus = f', nach {grenze} min abgebrochen'; p.wait(30); break
        rc = p.returncode or (1 if aus else 0); neu_id = ''
        with open(log, encoding='utf-8', errors='replace') as f:
            roh = f.read()
        if wer == 'astra':
            m = re.search(r'"thread_id":\s*"([^"]+)"', roh); neu_id = m[1] if m else ''
        else:
            try:
                j = json.loads(roh); neu_id = j.get('conversation_id') or ''
                with open(antwort, 'w', encoding='utf-8', newline='\n') as f:
                    f.write(j.get('response') or '')
            except (ValueError, AttributeError):
                pass
        if neu_id:
            with open(o + 'sitzung.txt', 'w', encoding='utf-8') as f:
                f.write(neu_id)
    finally:
        os.remove(o + 'laeuft.txt')
    with open(antwort, encoding='utf-8', errors='replace') as f:
        t = f.read()
    with open(o + f'fehler_{name}.txt', encoding='utf-8', errors='replace') as f:
        fehler = f.read().strip().split('\n')[-3:]
    gut = rc == 0 and bool(t.strip())
    print(f'\nPARTNER {PART[wer]["anzeige"]}, {thema}: {"Ende 0" if gut else f"NICHT GELUNGEN, Rückgabe {rc}"}{aus} nach {(time.time() - ab) / 60:.1f} min, Sitzung {neu_id or sitzung or "keine"}\nAntwort: {antwort}\n{t.strip() or "KEINE ANTWORT"}')
    if not gut:
        print('\n'.join(q[:300] for q in fehler)); return rc or 1
    return 0


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument('partner', choices=['astra', 'neon']); a.add_argument('thema'); a.add_argument('nachricht'); a.add_argument('neu', nargs='?', choices=['neu'])
    a.add_argument('--grenze', type=float); a.add_argument('--trocken', action='store_true'); w = a.parse_args()
    sys.exit(auftrag(w.partner, w.thema, w.nachricht, bool(w.neu), w.grenze, w.trocken))
