"""Auftrag an eine Partner-KI geben: Astra (OpenAI, codex, xhigh), Neon (Google, agy, xhigh) oder Kimi (Moonshot AI, kimi, kimi-code/k3.2-flash, high, ohne Projektschreibrecht).
   python -X utf8 partner.py <astra|neon|kimi> <thema> <nachricht.md> [neu] [--grenze Minuten] [--nachfrist Minuten] [--lesen Ordner ...] [--trocken]
   Je Thema ein Ordner <Zwischenspeicher>/<partner>_<thema>: AGENTS.md (aus Vorlage), sitzung.txt, antwort_*.md, log_*, fehler_*.
   Sicherheit für Kimi: Kimi hat KEIN Schreibrecht am Projekt (auch bei partner.ohne_rueckfragen = true). Es läuft mit --agent-file (nur Lese-/Recherchewerkzeuge), KIMI_CODE_TOOLS_DISABLED (Sperre aller Schreib-/Shell-Werkzeuge auch bei Sitzungsfortsetzung), Prüfsummenvergleich von Source/Config/Werkzeug vor und nach jedem Lauf sowie Tool-Call-Lese-Audit auf stream-json. Jedes Kimi-Ergebnis trägt den Stand „ungeprüft“ bis zur Abnahme durch die Leitung."""
import argparse
import ctypes
import filecmp
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time
from ctypes import wintypes
from pathlib import Path
from wachhilfe import sperren, atomar, alarm_zeile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from einstellungen import E, P, Z, hier

PART = E['partner']; UNSICHTBAR = 0x08000000; STUFE = 'xhigh'; MARKE = 'aus der Vorlage erzeugt'
ALARM = Z + 'helferwacht_alarm.jsonl'
KIMI_DENKSTUFEN = ('low', 'high', 'max')
KIMI_LESEWERKZEUGE = {'read', 'readmediafile', 'glob', 'grep', 'websearch', 'fetchurl', 'todolist'}
KIMI_GESPERRTE_WERKZEUGE = (
    'Bash', 'Write', 'Edit', 'TowerExec', 'Agent', 'AgentSwarm',
    'CronCreate', 'CronDelete', 'CreateGoal', 'UpdateGoal', 'SetGoalBudget',
)
KIMI_NICHT_ANGEMELDET = re.compile(
    r'Model\s+"[^"]+"\s+is not configured in config\.toml|No model configured|use /login|Authorization failed',
    re.I,
)
BILD_ENDUNGEN = ('.png', '.jpg', '.jpeg', '.webp', '.bmp', '.tif', '.tiff', '.gif', '.avif')
PERSONEN_BILD_MUSTER = re.compile(
    r'metahuman|meta_human|portrait|gesicht|person|mensch|headshot|selfie|face_|_face|figur|charakter|haar|kopf',
    re.I,
)
PRUEF_AUSLASSEN = {'__pycache__', '.git', 'Binaries', 'Intermediate', 'DerivedDataCache', 'Saved'}


def _alarm(art, name, text):
    alarm_zeile(ALARM, dict(zeit=time.strftime('%d.%m.%Y %H:%M:%S'), art=art, name=name, helfer='Partner', text=text[:480]))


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


def aufgabenart_aus_text(text):
    """Liest die erste nicht-leere Zeile; erwartet 'ART: <aufgabenart>' (sonst None)."""
    for zeile in text.splitlines():
        z = zeile.strip()
        if not z:
            continue
        m = re.fullmatch(r'ART\s*:\s*([\w-]+)', z, re.I)
        return m[1].lower() if m else None
    return None


def leseordner_aus_text(text):
    """Liest optionale Kopfzeilen 'LESEN: <ordner>' aus den ersten 20 Zeilen des Auftrags."""
    ordner = []
    for zeile in text.splitlines()[:20]:
        m = re.match(r'^\s*LESEN\s*:\s*(.+?)\s*$', zeile, re.I)
        if m:
            ordner.append(m[1].strip().strip('"').strip("'"))
    return ordner


def _normpfad(p, basis=None):
    if not p:
        return ''
    s = str(p).strip().strip('"').strip("'")
    if not s:
        return ''
    if basis and not os.path.isabs(s):
        s = os.path.join(basis, s)
    return os.path.realpath(s).replace('\\', '/').rstrip('/').lower()


def _innerhalb(pfad_norm, wurzeln_norm):
    return any(pfad_norm == w or pfad_norm.startswith(w + '/') for w in wurzeln_norm if w)


def pruefe_personenbilder(text, lese_ordner, training_abgeschaltet):
    """Verbietet MetaHuman- und Personenbilder an Kimi, solange die Trainingsnutzung im Privat-Abo nicht abgeschaltet ist."""
    if training_abgeschaltet:
        return []
    funde = []
    for m in re.finditer(r'[^\s"\'<>|]+(?:' + '|'.join(re.escape(e) for e in BILD_ENDUNGEN) + r')\b', text, re.I):
        kand = m.group(0)
        if PERSONEN_BILD_MUSTER.search(kand):
            funde.append(kand)
    for lo in lese_ordner:
        if os.path.isfile(lo) and lo.lower().endswith(BILD_ENDUNGEN) and PERSONEN_BILD_MUSTER.search(lo):
            funde.append(lo)
        elif os.path.isdir(lo):
            for wurzel, _, dateien in os.walk(lo):
                for dname in dateien:
                    voll = os.path.join(wurzel, dname)
                    if dname.lower().endswith(BILD_ENDUNGEN) and PERSONEN_BILD_MUSTER.search(voll):
                        funde.append(voll)
    return sorted(set(funde))


def schutz_ordner():
    """Zu überwachende Projektordner für den Prüfsummenvergleich vor und nach jedem Kimi-Lauf."""
    u = E['unreal']['projektordner'].rstrip('/')
    return [p for p in (u + '/Source', u + '/Config', P.rstrip('/') + '/Werkzeug') if os.path.isdir(p)]


def pruefsummen_aufnahme(ordnerliste):
    """SHA-256 jeder Datei in den geschützten Projektordnern."""
    stand = {}
    for basis in ordnerliste:
        if not os.path.isdir(basis):
            continue
        for wurzel, dirs, dateien in os.walk(basis):
            dirs[:] = sorted(d for d in dirs if d not in PRUEF_AUSLASSEN)
            for name in sorted(dateien):
                if name.endswith(('.pyc', '.lck', '.neu_tmp')):
                    continue
                pf = os.path.join(wurzel, name)
                rel = os.path.realpath(pf).replace('\\', '/')
                try:
                    with open(pf, 'rb') as h:
                        stand[rel] = hashlib.file_digest(h, 'sha256').hexdigest()
                except OSError:
                    continue
    return stand


def pruefsummen_vergleich(vorher, nachher):
    """-> (geaendert, neu, geloescht)"""
    v_k, n_k = set(vorher), set(nachher)
    geaendert = sorted(k for k in (v_k & n_k) if vorher[k] != nachher[k])
    neu = sorted(n_k - v_k)
    geloescht = sorted(v_k - n_k)
    return geaendert, neu, geloescht


def _pfade_aus_tool_args(tool_name, args_obj):
    if not isinstance(args_obj, dict):
        return []
    felder = ('path', 'file_path', 'file', 'dir', 'directory', 'cwd', 'target_directory', 'root', 'folder')
    out = []
    for k in felder:
        v = args_obj.get(k)
        if isinstance(v, str) and v.strip():
            out.append(v.strip())
    for k in ('paths', 'files', 'directories'):
        v = args_obj.get(k)
        if isinstance(v, list):
            out.extend(str(x).strip() for x in v if isinstance(x, str) and x.strip())
    return out


def kimi_stream_auswerten(log_pfad, fehler_pfad, erlaubte_ordner, arbeitsordner, ausgabeformat='stream-json', training_abgeschaltet=False):
    """Wertet Kimi-Log aus (stream-json oder text), extrahiert Antwort + Sitzungs-ID und prüft Werkzeug- und Lese-Verstöße."""
    roh = Path(log_pfad).read_text(encoding='utf-8', errors='replace') if os.path.isfile(log_pfad) else ''
    feh = Path(fehler_pfad).read_text(encoding='utf-8', errors='replace') if os.path.isfile(fehler_pfad) else ''
    wurzeln = [_normpfad(p) for p in [arbeitsordner, *erlaubte_ordner] if p]
    genutzt, json_zeilen = set(), 0
    gesperrt = {w.lower() for w in KIMI_GESPERRTE_WERKZEUGE}
    antworten, sid, retries, tools = [], '', 0, 0
    verstoesse_werkzeug, verstoesse_lesen, verstoesse_bild = [], [], []

    if ausgabeformat == 'stream-json':
        json_zeilen = 0
        for zeile in roh.splitlines():
            z = zeile.strip()
            if not z or not z.startswith('{'):
                continue
            try:
                d = json.loads(z)
            except ValueError:
                continue
            if not isinstance(d, dict):
                continue
            json_zeilen += 1
            rolle, typ = d.get('role'), d.get('type')
            if rolle == 'meta' and typ == 'session.resume_hint' and d.get('session_id'):
                sid = str(d['session_id']).strip()
            elif rolle == 'meta' and typ == 'turn.step.retrying':
                retries += 1
            elif rolle == 'assistant':
                tc = d.get('tool_calls')
                if isinstance(tc, list):
                    tools += len(tc)
                    for aufruf in tc:
                        fn = aufruf.get('function') if isinstance(aufruf, dict) else None
                        if not isinstance(fn, dict):
                            continue
                        tname = str(fn.get('name') or '').strip()
                        genutzt.add(tname.lower())
                        if tname.lower() in gesperrt:
                            verstoesse_werkzeug.append(tname)
                        raw_args = fn.get('arguments')
                        try:
                            args_obj = json.loads(raw_args) if isinstance(raw_args, str) else raw_args
                        except ValueError:
                            args_obj = {}
                        for p in _pfade_aus_tool_args(tname, args_obj):
                            np = _normpfad(p, basis=arbeitsordner)
                            if np and not _innerhalb(np, wurzeln):
                                verstoesse_lesen.append(f'{tname}: {p}')
                            if not training_abgeschaltet and p.lower().endswith(BILD_ENDUNGEN) and PERSONEN_BILD_MUSTER.search(p):
                                verstoesse_bild.append(p)
                c = d.get('content')
                if isinstance(c, str) and c.strip():
                    antworten.append((c, bool(tc)))
        finale = next((t for t, tc in reversed(antworten) if not tc), antworten[-1][0] if antworten else '')
        audit_art = 'stream-json' if json_zeilen else 'leer'
    else:
        finale = roh.strip()
        audit_art = 'text_ohne_tool_audit'

    if not sid:
        for textquelle in (roh, feh):
            m = re.findall(r'kimi\s+-[rS]\s+([^\s"\'<>]+)', textquelle)
            if m:
                sid = m[-1]
                break
    nicht_angemeldet = bool(KIMI_NICHT_ANGEMELDET.search(feh) or KIMI_NICHT_ANGEMELDET.search(roh))
    return dict(
        genutzt=sorted(genutzt), json_zeilen=json_zeilen,
        antwort=finale,
        sitzung_id=sid,
        werkzeuge=tools,
        wiederholungen=retries,
        audit_art=audit_art,
        verstoesse_werkzeug=sorted(set(verstoesse_werkzeug)),
        verstoesse_lesen=sorted(set(verstoesse_lesen)),
        verstoesse_bild=sorted(set(verstoesse_bild)),
        nicht_angemeldet=nicht_angemeldet,
    )


def vorbereiten(wer, ordner):
    os.makedirs(ordner, exist_ok=True)
    if os.path.exists(ordner + 'AGENTS.md'):
        with open(ordner + 'AGENTS.md', encoding='utf-8') as f:
            if MARKE not in f.readline():                           # eigene Regeln dieses Themas: nicht anfassen
                return
    standard_vorlage = hier + ('vorlagen/AGENTS_kimi.md' if wer == 'kimi' else 'vorlagen/AGENTS_partner.md')
    with open(PART[wer].get('vorlage') or standard_vorlage, encoding='utf-8') as f:
        t = f.read()
    # Kimi erhält niemals den [frei]-Zweig, auch nicht bei partner.ohne_rueckfragen = true.
    art = '[frei]' if (wer != 'kimi' and PART['ohne_rueckfragen'] is True) else '[eng]'
    t = ''.join(z.replace(art, '') for z in t.splitlines(True) if not z.startswith(('[frei]', '[eng]')) or z.startswith(art)); repo = E['schreibrecht']['repo']
    for a, b in (('{partner}', PART[wer]['anzeige']), ('{projekt}', E['projekt']), ('{wurzel}', P.rstrip('/')), ('{ordner}', ordner.rstrip('/')), ('{werkzeug}', hier.rstrip('/')), ('{thema}', ordner.rstrip('/').split('/')[-1]), ('{unreal}', E['unreal']['version']), ('{repo}', f' und das Repo ({repo})' if repo else '')):
        t = t.replace(a, b)
    with open(ordner + 'AGENTS.md', 'w', encoding='utf-8', newline='\n') as f:
        f.write(t)


def befehl(wer, ordner, name, sitzung, lese_ordner=()):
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
    if wer == 'kimi':
        fmt = q.get('ausgabeformat', 'stream-json')
        if fmt not in ('stream-json', 'text'):
            raise SystemExit(f'partner.kimi.ausgabeformat ungültig: {fmt} (erlaubt: stream-json, text)')
        # WICHTIG (Kimi Code CLI 2.11.1): -p darf NIEMALS mit --auto, --yolo oder --plan kombiniert werden (Abbruch Exit 1).
        # --agent-file darf nicht zusammen mit -S/-c stehen; beim Sitzungsstart wird das eingeschränkte Profil gebunden,
        # und bei jedem Lauf sperrt zusätzlich KIMI_CODE_TOOLS_DISABLED alle Schreib-/Shell-Werkzeuge.
        g = [prog, '-m', q['modell'], '-p', '--file', f'{name}.md', '--output-format', fmt]
        if sitzung:
            g += ['-S', sitzung]
        else:
            agent_pfad = q.get('agent_vorlage') or (hier + 'vorlagen/kimi_agent.md')
            if os.path.isfile(agent_pfad):
                g += ['--agent-file', W(os.path.abspath(agent_pfad))]
        for lo in lese_ordner:
            if os.path.isdir(lo):
                g += ['--add-dir', W(os.path.abspath(lo))]
        return g, None
    # Google: das günstigere Modell ist der Normalfall, die Kopfzeile „MODELL: neon“ im Auftrag nimmt das große (Vorgabe des Besitzers, 30.12.2026)
    modell = q['modell'] if re.search(r'(?im)^MODELL:[ \t]*neon\b', text) else q.get('modell_normal') or q['modell']
    if len(text) > 20000 or prog.lower().endswith(('.cmd', '.bat')):      # Windows begrenzt die Befehlszeile, .cmd verträgt keine Zeilenumbrüche
        text = f'Dein Auftrag steht in der Datei {name}.md in deinem Ordner {ordner.rstrip("/")}. Lies sie ganz und führe sie aus.'
    rechte = ['--dangerously-skip-permissions'] if frei else ['--mode', 'accept-edits', '--sandbox']
    return [prog, '-p', text, '--model', modell, '--effort', STUFE, *rechte, '--output-format', 'json', '--add-dir', W(ordner.rstrip('/')), *(['-r', sitzung] if sitzung else [])], None


def umgebung(wer):      # die Partner sollen nicht glauben, sie liefen in Claude Code
    u = {k: v for k, v in os.environ.items() if not re.match(r'CLAUDE|NO_COLOR|AI_AGENT|FORCE_COLOR', k)}
    if wer == 'astra':
        return u | {'CODEX_HOME': PART['astra']['zuhause'].replace('/', os.sep)}
    if wer == 'kimi':
        stufe = str(PART['kimi'].get('denkstufe', 'high')).strip().lower()
        if stufe not in KIMI_DENKSTUFEN:
            raise SystemExit(f'partner.kimi.denkstufe ungültig: {stufe} (erlaubt: {", ".join(KIMI_DENKSTUFEN)})')
        return u | {
            'KIMI_MODEL_THINKING_EFFORT': stufe,
            'KIMI_CODE_NO_AUTO_UPDATE': '1',
            'KIMI_CODE_TRUST_WORKSPACE': '1',
            'KIMI_CODE_TOOLS_DISABLED': ','.join(KIMI_GESPERRTE_WERKZEUGE),
        }
    return u


def _prozessbaum_beenden(p, warte_s=5):
    """Beendet einen überfälligen Partnerprozess samt Kindprozessbaum geordnet."""
    try:
        p.terminate()
    except OSError:
        pass
    try:
        p.wait(timeout=warte_s)
        return
    except subprocess.TimeoutExpired:
        pass
    if os.name == 'nt' and getattr(p, 'pid', None):
        try:
            subprocess.run(
                ['taskkill', '/PID', str(p.pid), '/T', '/F'],
                capture_output=True, timeout=15, creationflags=UNSICHTBAR,
            )
        except (OSError, subprocess.SubprocessError):
            pass
    try:
        if p.poll() is None:
            p.kill()
        p.wait(timeout=5)
    except (OSError, subprocess.SubprocessError):
        pass


def auftrag(wer, thema, nachricht, neu=False, grenze=None, trocken=False, lese_ordner=(), nachfrist=None):
    """-> Rückgabewert: 0 nur, wenn die KI fehlerfrei endete UND eine Antwort da ist (bei Kimi zudem ohne Schreibverstoß)"""
    o = ordner_fuer(wer, thema)
    os.makedirs(o, exist_ok=True)
    try:
        with sperren(o + 'partner'), sperren(o + 'auftrag'):
            return _auftrag(wer, thema, nachricht, neu, grenze, trocken, lese_ordner, nachfrist)
    except BlockingIOError:
        pid = belegt(o)
        zusatz = f' (PID {pid})' if pid else ''
        raise SystemExit(f'In {o} läuft schon ein Auftrag{zusatz}: warten oder anderes Thema nehmen')


def _auftrag(wer, thema, nachricht, neu=False, grenze=None, trocken=False, lese_ordner=(), nachfrist=None):
    o = ordner_fuer(wer, thema); vorbereiten(wer, o); name = re.sub(r'\.md$', '', os.path.basename(nachricht)); ziel = o + name + '.md'
    if os.path.isfile(nachricht) and os.path.abspath(nachricht) != os.path.abspath(ziel):
        if os.path.exists(ziel) and not filecmp.cmp(nachricht, ziel, shallow=False):
            raise SystemExit(f'{ziel} gibt es schon mit anderem Inhalt: Nachricht umbenennen')
        shutil.copyfile(nachricht, ziel)
    if not os.path.isfile(ziel):
        raise SystemExit(f'{nachricht} nicht gefunden')
    auftrag_text = Path(ziel).read_text(encoding='utf-8-sig')
    alle_lese = list(dict.fromkeys([*lese_ordner, *leseordner_aus_text(auftrag_text)])) if wer == 'kimi' else []
    if wer == 'kimi':
        verbotene_bilder = pruefe_personenbilder(auftrag_text, alle_lese, bool(PART['kimi'].get('training_abgeschaltet')))
        if verbotene_bilder:
            _alarm('KIMI DATENSCHUTZ', f'Kimi: {thema}', 'MetaHuman-/Personenbild gesperrt (Trainingsnutzung im Privat-Abo aktiv): ' + ', '.join(verbotene_bilder[:3]))
            raise SystemExit('ABBRUCH: MetaHuman- oder Personenbilder an Kimi gesperrt, solange training_abgeschaltet=false: ' + ', '.join(verbotene_bilder[:3]))
    sitzung = ''
    if not neu and os.path.exists(o + 'sitzung.txt'):
        with open(o + 'sitzung.txt', encoding='utf-8') as f:
            sitzung = f.read().strip()
    bef, ein = befehl(wer, o, name, sitzung, alle_lese)
    if trocken:
        print('TROCKEN:', json.dumps([q if len(q) < 200 else q[:200] + '…' for q in bef], ensure_ascii=False)); return 0
    if belegt(o):
        raise SystemExit(f'In {o} läuft schon ein Auftrag (PID {belegt(o)}): warten oder anderes Thema nehmen')
    with open(o + 'laeuft.txt', 'w', encoding='utf-8') as f:
        f.write(f'{os.getpid()} {kennung(os.getpid())}')
    antwort = o + f'antwort_{name}.md'
    ext = 'jsonl' if wer in ('astra', 'kimi') else 'json'
    log = o + f'log_{name}.{ext}'; tmp = antwort + '.' + str(os.getpid()) + '.tmp'; ab = time.time(); grenze = PART['zeitgrenze_min'] if grenze is None else grenze
    nachfrist = PART.get('nachfrist_min', 15) if nachfrist is None else nachfrist
    aus = ''; ueber_seit = None; abgebrochen_zeit = False
    vorher_summen = pruefsummen_aufnahme(schutz_ordner()) if wer == 'kimi' else None
    kimi_audit = None
    schreibverstoss = False
    try:
        with open(log, 'wb') as l, open(o + f'fehler_{name}.txt', 'wb') as e:
            if wer == 'astra':
                bef[bef.index('-o') + 1] = os.path.basename(tmp)
            p = subprocess.Popen(bef, cwd=o, env=umgebung(wer), stdin=subprocess.PIPE if ein else subprocess.DEVNULL, stdout=l, stderr=e, creationflags=UNSICHTBAR)
            if ein:
                try:
                    p.stdin.write(ein.encode('utf-8')); p.stdin.close()
                except OSError:
                    pass
            punkt = gewachsen = ab; groesse = 0
            while p.poll() is None:
                time.sleep(.2 if time.time() - ab < 5 else 2); jetzt = time.time(); g = os.path.getsize(log)
                if g != groesse:
                    groesse, gewachsen = g, jetzt
                if jetzt - punkt > 60 and jetzt - gewachsen < PART['stille_min'] * 60:
                    print('.', end='', flush=True); punkt = jetzt
                if jetzt - ab > grenze * 60 and not aus:
                    ueber_seit = jetzt
                    aus = f', Zeitgrenze {grenze} min überschritten'
                    _alarm('PARTNER ZEITGRENZE', f'{PART[wer]["anzeige"]}: {thema}',
                           f'Zeitgrenze {grenze} min überschritten; geordnetes Ende nach Nachfrist {nachfrist} min, falls nicht vorher fertig.')
                    print(aus + f', Alarm gesendet, Nachfrist {nachfrist} min', flush=True)
                if ueber_seit is not None and nachfrist is not None and (jetzt - ueber_seit) >= max(0.0, float(nachfrist)) * 60:
                    _alarm('PARTNER BEENDET', f'{PART[wer]["anzeige"]}: {thema}',
                           f'Nachfrist {nachfrist} min nach Zeitgrenze {grenze} min abgelaufen; Partnerlauf wird geordnet beendet, Platz wird freigegeben.')
                    print(f'\nNachfrist {nachfrist} min abgelaufen, beende Partnerlauf geordnet …', flush=True)
                    _prozessbaum_beenden(p)
                    abgebrochen_zeit = True
                    aus += f' (nach Nachfrist {nachfrist} min geordnet beendet)'
                    break
        rc = 124 if abgebrochen_zeit else p.returncode; neu_id = ''
        if wer == 'kimi':
            nachher_summen = pruefsummen_aufnahme(schutz_ordner())
            gea, neu_d, gel = pruefsummen_vergleich(vorher_summen, nachher_summen)
            kimi_audit = kimi_stream_auswerten(
                log, o + f'fehler_{name}.txt', alle_lese, o,
                ausgabeformat=PART['kimi'].get('ausgabeformat', 'stream-json'),
                training_abgeschaltet=bool(PART['kimi'].get('training_abgeschaltet')),
            )
            neu_id = kimi_audit['sitzung_id']
            # Auch die Leitung und andere Partner ändern während eines Laufs Dateien: Hat Kimi nachweislich nur gelesen, ist das kein Verstoß.
            nur_gelesen = kimi_audit['json_zeilen'] > 0 and not set(kimi_audit['genutzt']) - KIMI_LESEWERKZEUGE
            if (gea or neu_d or gel) and nur_gelesen:
                print(f'Hinweis: {len(gea) + len(neu_d) + len(gel)} Projektdateien von anderen geändert (Kimi benutzte nur: {", ".join(kimi_audit["genutzt"]) or "nichts"})', flush=True)
            elif gea or neu_d or gel:
                schreibverstoss = True
                rc = 3
                _alarm('KIMI SCHREIBVERSTOSS', f'Kimi: {thema}', f'Projektdateien verändert (geändert={len(gea)}, neu={len(neu_d)}, gelöscht={len(gel)}): ' + ', '.join((gea + neu_d + gel)[:4]))
            if kimi_audit['verstoesse_werkzeug']:
                _alarm('KIMI WERKZEUGVERSTOSS', f'Kimi: {thema}', 'Gesperrte Werkzeuge angefordert: ' + ', '.join(kimi_audit['verstoesse_werkzeug']))
            if kimi_audit['verstoesse_lesen']:
                _alarm('KIMI LESEN AUSSERHALB', f'Kimi: {thema}', 'Lesen außerhalb übergebener Ordner: ' + '; '.join(kimi_audit['verstoesse_lesen'][:4]))
            if kimi_audit['verstoesse_bild']:
                _alarm('KIMI DATENSCHUTZ', f'Kimi: {thema}', 'MetaHuman-/Personenbild gelesen: ' + ', '.join(kimi_audit['verstoesse_bild'][:3]))
            marker = Path(Z) / 'kimi_nicht_angemeldet.txt'
            if kimi_audit['nicht_angemeldet']:
                atomar(marker, f'{int(time.time())} Kimi nicht angemeldet (Model nicht in config.toml konfiguriert)\n')
                _alarm('KONTINGENT NICHT ANGEMELDET', 'Kimi', 'Kimi ist nicht angemeldet (Model nicht in config.toml konfiguriert). Bitte kimi login ausführen.')
            elif rc == 0 and kimi_audit['antwort'].strip() and marker.exists():
                marker.unlink(missing_ok=True)
            with open(tmp, 'w', encoding='utf-8', newline='\n') as f:
                f.write(kimi_audit['antwort'])
        elif wer == 'astra':
            with open(log, encoding='utf-8', errors='replace') as f:
                roh = next((line for line in f if '"thread_id"' in line), '')
            m = re.search(r'"thread_id":\s*"([^"]+)"', roh); neu_id = m[1] if m else ''
        else:
            with open(log, encoding='utf-8', errors='replace') as f:
                roh = f.read()
            try:
                j = json.loads(roh)
                if j.get('status') not in ('SUCCESS', None):
                    rc = rc or 1
                neu_id = j.get('conversation_id') or ''
                with open(tmp, 'w', encoding='utf-8', newline='\n') as f:
                    f.write(j.get('response') or '')
            except (ValueError, AttributeError):
                pass
        t = ''
        if os.path.isfile(tmp):
            with open(tmp, encoding='utf-8-sig', errors='replace') as f:
                t = f.read()
        if rc == 0 and t.strip() and not schreibverstoss:
            os.replace(tmp, antwort)
            if neu_id:
                atomar(o + 'sitzung.txt', neu_id)
            if wer == 'kimi':
                meta = dict(
                    partner='kimi', thema=thema, name=name, art=aufgabenart_aus_text(auftrag_text),
                    stand='ungeprueft', zeit=time.strftime('%d.%m.%Y %H:%M:%S'),
                    audit=dict(
                        art=kimi_audit['audit_art'],
                        lesen_ausserhalb=kimi_audit['verstoesse_lesen'],
                        werkzeug_verstoss=kimi_audit['verstoesse_werkzeug'],
                        bild_verstoss=kimi_audit['verstoesse_bild'],
                    ),
                )
                atomar(o + f'abnahme_{name}.json', json.dumps(meta, ensure_ascii=False, indent=1) + '\n')
    finally:
        if os.path.exists(tmp):
            os.remove(tmp)
        if os.path.exists(o + 'laeuft.txt'):
            os.remove(o + 'laeuft.txt')
    with open(o + f'fehler_{name}.txt', encoding='utf-8', errors='replace') as f:
        fehler = f.read().strip().split('\n')[-3:]
    gut = rc == 0 and bool(t.strip()) and not schreibverstoss
    stand_hinweis = ' [STAND: UNGEPRÜFT – Abnahme durch Leitung offen]' if wer == 'kimi' and gut else ''
    print(f'\nPARTNER {PART[wer]["anzeige"]}, {thema}: {"Ende 0" if gut else f"NICHT GELUNGEN, Rückgabe {rc}"}{aus}{stand_hinweis} nach {(time.time() - ab) / 60:.1f} min, Sitzung {neu_id or sitzung or "keine"}\nAntwort: {antwort}\n{t.strip() or "KEINE ANTWORT"}')
    if not gut:
        print('\n'.join(q[:300] for q in fehler)); return rc or 1
    return 0


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument('partner', choices=['astra', 'neon', 'kimi']); a.add_argument('thema'); a.add_argument('nachricht'); a.add_argument('neu', nargs='?', choices=['neu'])
    a.add_argument('--grenze', type=float); a.add_argument('--nachfrist', type=float); a.add_argument('--lesen', action='append', default=[], help='Zusätzlicher Leseordner für Kimi (wiederholbar)')
    a.add_argument('--trocken', action='store_true'); w = a.parse_args()
    sys.exit(auftrag(w.partner, w.thema, w.nachricht, bool(w.neu), w.grenze, w.trocken, tuple(w.lesen), w.nachfrist))
