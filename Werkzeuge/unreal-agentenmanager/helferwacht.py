# Agentenmanager: überwacht dauerhaft alle Helfer (Unteragenten) und Hintergrundläufe eines Unreal-Projekts. Einstellungen: einstellungen.json
#   python -u -X utf8 helferwacht.py dauer        läuft durch (startet mithoeren.py von selbst, eigener Prozess, unabhängig von der Claude-Sitzung und jeder Komprimierung)
#   python -X utf8 helferwacht.py einmal          ein Durchgang (25 s), Tabelle und Befunde auf den Schirm, ohne Alarm
# ERKENNT (Alarm nach helferwacht_alarm.jsonl, mithoeren.py zeigt ihn sofort als „WACHT: …“; jeder Fall binnen fünf Minuten, STUMM nach zwölf):
#   VERWAIST       ein Helfer wartet auf einen Vorgang, dessen Prozess es nicht mehr gibt, oder wurde beim Neustart mitten in der Arbeit abgerissen
#   WARTET AUF TOTES  eine Warteschleife wartet auf eine Datei, an der kein Prozess, kein Lauf und kein Helfer mehr arbeitet
#   STEHT STILL    ein Lauf verbraucht weder Rechenzeit noch liest oder schreibt er (Eingabe, Fenster, Netz)
#   SCHLANGE STEHT Läufe warten an der Rechenbremse, aber keiner rechnet
#   LANGSAM        ein Lauf rechnet zwar, schreibt aber seit langsam_min (Vorgabe 25) weder Ausgabe noch Dateien im Paketordner: meist eine ungünstige Zeile
#   STUMM          ein arbeitender Helfer gibt kein Lebenszeichen mehr oder brach mit einem Fehler ab
#   WACHT GESTÖRT  der Agentenmanager selbst scheitert mehrmals nacheinander
# Fortschritt eines Rechenlaufs meldet rechnen.py selbst (Rechenzeit, Ein- und Ausgabe des ganzen Laufs samt Kindern, sperre/bedarf_*.json).
# SCHREIBT jede Minute AGENTENSTAND.md: alle Helfer mit Kennung, Aufgabe, Zustand, worauf sie warten. Das ist der Agententeil jeder Übergabe.
# Erledigte Altfälle: Kennung in helferwacht_erledigt.txt eintragen (eine je Zeile, dahinter darf ein Grund mit _ stehen). Gilt nur für das, was beim Eintragen schon da war; hängt derselbe Helfer später wieder, gibt es wieder Alarm.
# Ändert und beendet nie etwas, liest nur.
import ctypes, glob, json, os, re, subprocess, sys, threading, time
from collections import deque
from wachhilfe import einmal, atomar, ende, alarm_zeile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from einstellungen import E, FRIST, MEINE, P, PROTOKOLLE, Z, gehoert
ALARM = Z + 'helferwacht_alarm.jsonl'; LEBT = Z + 'helferwacht_lebt.txt'; AUS = PROTOKOLLE + 'AGENTENSTAND.md'; ERLEDIGT = Z + 'helferwacht_erledigt.txt'; MERK = Z + 'helferwacht_merk.json'
PROJ = E['claude']['verlaeufe']; TMP = E['claude']['ausgaben']; SPERRNAME = 'Agentenmanager_' + E['projekt']; EDITOR = E['unreal']['editor_prozess'].lower()
FRISCH = FRIST['verlauf_h'] * 3600; STUMM = FRIST['stumm_min'] * 60; STILL = FRIST['stillstand_s']; STILL_UE = FRIST['stillstand_unreal_min'] * 60; TOT = 120; SCHLANGE = FRIST['schlange_min'] * 60; WIEDER = FRIST['alarm_wiederholen_min'] * 60; LANGSAM = FRIST.get('langsam_min', 25) * 60; TAKT = FRIST['takt_s']      # STILL plus zwei Durchgänge ergibt höchstens fünf Minuten bis zum Alarm
KEIN_PAKET = {'sperre'} | {q.lower() for q in E['ueberwachung']['kein_paketordner']}; MEIDEN = {'__pycache__'} | set(E['ueberwachung']['ordner_meiden']); UE_RUF = E['unreal']['aufruf_muster']
DAUER = re.compile(E['ueberwachung']['dauerlaeufe'])                 # sollen dauernd laufen, nie Alarm
SITZUNG = tuple(q.lower() for q in E['claude']['prozesse'])
START = re.compile(r'(?:running in background with ID: |moved to the background \(ID: )(\w+)'); MELDUNG = re.compile(r'<task-notification>(.*?)</task-notification>', re.S)
SCHLEIFE = re.compile(r'\b(?:until|while|for)\b.*?\bsleep\b|\btail\s+-\w*[fF]\b', re.S)
PS = ("Get-CimInstance Win32_Process | ForEach-Object { '{0}|{1}|{2}|{3:F2}|{4}|{5}|{6}' -f $_.ProcessId,$_.ParentProcessId,$_.Name,"
      "($_.CreationDate.ToUniversalTime()-[datetime]'1970-01-01').TotalSeconds,(($_.KernelModeTime+$_.UserModeTime)/1e7),($_.ReadTransferCount+$_.WriteTransferCount),($_.CommandLine -replace '[\\r\\n|]+',' ') }")
ruhig = {'bash.exe', 'conhost.exe', 'sleep.exe', 'cmd.exe', 'timeout.exe', 'tail.exe', 'grep.exe', 'cut.exe', 'sed.exe', 'cat.exe', 'env.exe', 'tasklist.exe'}
FREMD = {'claude.exe', 'chrome.exe', 'msedge.exe', 'msedgewebview2.exe', 'explorer.exe', EDITOR} | set(SITZUNG)
kern = lambda t: re.sub(r'[^a-z0-9]', '', t.lower()); gleich = lambda t: t.replace('\\', '/').lower(); ZL = gleich(Z).rstrip('/'); ZN = ZL.split('/')[-1]
uhr = lambda t: time.strftime('%H:%M', time.localtime(t))


def prozesse():
    r = subprocess.run([E['programme']['pwsh'], '-NoProfile', '-Command', '[Console]::OutputEncoding=[Text.Encoding]::UTF8; ' + PS], capture_output=True, text=True, encoding='utf-8', errors='replace', creationflags=0x08000000, timeout=60, check=True).stdout
    d = {}
    for z in r.splitlines():
        q = z.split('|', 6)
        if len(q) == 7 and q[0].isdigit():
            try:
                d[int(q[0])] = dict(eltern=int(q[1]), name=q[2].lower(), start=float((q[3] or '0').replace(',', '.')), cpu=float((q[4] or '0').replace(',', '.')), io=float(q[5] or 0), bef=q[6])
            except ValueError:
                pass
    if len(d) < 20:
        raise RuntimeError(f'Prozessliste unvollständig ({len(d)})')     # sonst sähe jeder Lauf verwaist aus
    return d


class Verlauf:
    """Liest einen Helferverlauf nur ab der letzten Stelle weiter."""
    def __init__(s, pfad):
        s.pfad = pfad; s.stelle = 0; s.rest = b''; s.start = {}; s.fertig = set(); s.erledigt_ids = deque(maxlen=2000); s.letzt = ''; s.ende = None; s.zeit = 0; s.rufe = {}; s.fehler = ''; s.juengst = deque(maxlen=40)
        s.kennung = os.path.basename(pfad)[:-6].replace('agent-', ''); s.haupt = not os.path.basename(pfad).startswith('agent-')
        try:
            s.name = json.load(open(pfad[:-6] + '.meta.json', encoding='utf-8')).get('description', '')
        except Exception:
            s.name = 'Hauptsitzung' if s.haupt else ''
        if s.haupt:
            try: s.stelle = max(0, os.path.getsize(pfad) - 40_000_000)
            except OSError: s.stelle = 0

    def lies(s):
        try:
            g = os.path.getsize(s.pfad)
        except OSError:
            return
        if g < s.stelle:
            s.__init__(s.pfad)
        if g == s.stelle:
            return
        try:
            with open(s.pfad, 'rb') as f:
                f.seek(s.stelle); b = s.rest + f.read(min(g - s.stelle, 40_000_000)); s.stelle = f.tell()
            s.zeit = os.path.getmtime(s.pfad)
        except OSError:
            return
        L = b.split(b'\n'); s.rest = L.pop()
        erledigt_menge = set(s.erledigt_ids)
        for z in L:
            t = z.decode('utf-8', 'replace')
            try:
                j = json.loads(t)
            except Exception:
                continue
            if not isinstance(j,dict) or not isinstance(j.get('message') or {},dict):
                continue
            c = (j.get('message') or {}).get('content'); c = [v for v in c if isinstance(v,dict)] if isinstance(c, list) else []
            for x in c:
                if x.get('type') == 'tool_use':
                    e = x.get('input') or {}; s.juengst.append(gleich(json.dumps(e, ensure_ascii=False)[:6000]))
                    if e.get('command'):
                        s.rufe[x['id']] = (e.get('description') or '', e['command'][:20000])
                    if x.get('name') == 'TaskStop':
                        s.fertig |= {str(e.get(q)) for q in ('task_id', 'shell_id') if e.get(q)}
                elif x.get('type') == 'tool_result':
                    q = json.dumps(x.get('content'), ensure_ascii=False)
                    for m in START.finditer(q[:6000]):
                        if m[1] not in erledigt_menge and m[1] not in s.fertig:
                            s.start[m[1]] = s.rufe.get(x.get('tool_use_id'), ('', ''))
            if '<task-notification>' in t:                          # nur Endmeldungen zählen, Zwischenmeldungen eines Monitors nicht
                for m in MELDUNG.findall(t):
                    if re.search(r'<status>(?:completed|failed|killed|stopped|cancelled|terminated)</status>', m):
                        s.fertig |= set(re.findall(r'<task-id>(\w+)</task-id>', m))
            if j.get('type') in ('user', 'assistant'):
                s.letzt = j['type']; s.ende = (j.get('message') or {}).get('stop_reason'); s.fehler = ' '.join(str(x.get('text', '')) for x in c)[:160] if j.get('isApiErrorMessage') else ''
        for task in s.fertig:
            s.start.pop(task, None)
            if task not in erledigt_menge:
                s.erledigt_ids.append(task)
                erledigt_menge.add(task)
        s.fertig.clear()
        if len(s.rufe) > 600:
            s.rufe = dict(list(s.rufe.items())[-200:])

    def offen(s):
        return {k: v for k, v in s.start.items() if k not in s.fertig}

    def ruht(s):                                                    # letzte Antwort beendet: wartet auf Hintergrund oder ist fertig
        return s.letzt == 'assistant' and s.ende in ('end_turn', 'stop_sequence')


def ausgaben():
    d = {}
    for o in glob.glob(TMP + '*/*/tasks/'):
        for e in os.scandir(o):
            if e.name.endswith('.output'):
                try:
                    s = e.stat()
                except OSError:
                    continue
                if time.time() - s.st_mtime < 24 * 3600 or time.time() - s.st_ctime < 24 * 3600:
                    d[e.name[:-7]] = (getattr(s, 'st_birthtime', s.st_ctime), e.path, s.st_mtime)
    return d


def beendet(p):
    try:
        with open(p, 'rb') as f:
            f.seek(max(0, os.path.getsize(p) - 200)); return b'[exited with code' in f.read()
    except OSError:
        return False


def zeit(p):
    try:
        return os.path.getmtime(p)
    except OSError:
        return 0


def einsetzen(t):                                                   # einfache Variablen (P=/e/…; $P/x.txt) auflösen
    va = {}
    for m in re.finditer(r'(?:^|[;&\s])([A-Za-z_]\w*)=(?:"([^"\n]*)"|\'([^\'\n]*)\'|([^\s;&|]*))', t):
        va.setdefault(m[1], m[2] or m[3] or m[4] or '')
    for _ in range(3):
        t = re.sub(r'\$\{?([A-Za-z_]\w*)\}?', lambda m: va.get(m[1], m[0]), t)
    return t


def win(p):
    return re.sub(r'^/([a-zA-Z])/', lambda m: m[1].upper() + ':/', p.replace('\\', '/'))


def pfade(bef):                                                     # Dateien, auf die eine Schleife wartet
    t = einsetzen(bef); m = re.search(r'\b(?:until|while)\b|\btail\s+-\w*[fF]\b', t); vor = t[:m.start()] if m else ''; kopf = t[m.start():] if m else t; kopf = re.split(r'[;\n]\s*done\b', kopf)[0]
    o = [win(q) for q in re.findall(r'\bcd\s+["\']?([^\s"\';&|]+)', vor)]; o = o[-1] if o else ''; L = []
    for d in re.findall(r'(?<!\S)["\']?(?:-[fesdr]\s+["\']?)?((?:[A-Za-z]:)?[\w./\\*-]*[\w*-]+\.[A-Za-z]\w{1,7})(?=["\']?(?:[\s;\])]|$))', kopf) + re.findall(r'-[fesd]\s+["\']?([^\s"\';\])]+)', kopf):
        p = win(d)
        if re.search(r'\.(?:py|sh|exe|ps1)$', p) or '$' in p:
            continue
        p = p if ':' in p[:3] or p.startswith('/') else os.path.join(o, p); L += (glob.glob(p) or [p]) if '*' in p else [p]
    return list(dict.fromkeys(L))[:8]


def skripte(bef, tiefe=0):                                          # Namen der Skripte und Szenen eines Befehls, auch aus den Ketten, die er startet
    t = einsetzen(bef); o = [win(q) for q in re.findall(r'\bcd\s+["\']?([^\s"\';&|]+)', t)]; n = set()
    for q in re.findall(r'[\w./:\\-]+\.(?:py|sh|ps1|blend|bat)\b', t):
        b = os.path.basename(win(q)).lower(); n.add(b)
        if b.endswith('.sh') and tiefe < 2:
            for p in [win(q)] + [os.path.join(x, win(q)) for x in o]:
                if os.path.isfile(p) and os.path.getsize(p) < 200_000:
                    n |= skripte(open(p, encoding='utf-8', errors='replace').read(), tiefe + 1); break
    return n - {'rechnen.py', 'helferwacht.py', '__init__.py'}


def frisch(ordner):                                                 # neueste Datei in Ordnern (zwei Ebenen, Verknüpfungen nie betreten)
    n = 0
    for o in ordner:
        try:
            E = list(os.scandir(o))
        except OSError:
            continue
        for e in E:
            try:
                if e.is_dir(follow_symlinks=False) and not e.is_junction() and e.name not in MEIDEN:
                    n = max([n] + [q.stat().st_mtime for q in os.scandir(e.path) if q.is_file()])
                elif e.is_file():
                    n = max(n, e.stat().st_mtime)
            except OSError:
                pass
    return n


def laufend():                                                      # Läufe, die gerade einen Rechenplatz haben: {pid: Angaben}; cpu und io meldet rechnen.py für den ganzen Lauf samt Kindern
    d = {}
    for p in glob.glob(E['rechnen']['sperre'].rstrip('/') + '/bedarf_*.json'):
        try:
            j = json.load(open(p, encoding='utf-8'))
            if time.time() - j['zeit'] < 40:
                d[j['pid']] = j
        except (OSError, ValueError, KeyError):
            pass
    return d


def vorgaenger(bef, A, eigen, jetzt):
    """Nur eine echte Warteschleife (ein- oder mehrzeilig) und ein lebender oder gerade schreibender Vorgänger zählen."""
    muster=E['ueberwachung'].get('zugname',r'[\w-]+')
    for name in set(re.findall(r'\b(?:'+muster+r')\.sh\b',gleich(bef))):
        if not re.fullmatch(r'[\w-]+\.sh',name): continue
        try:
            script = ende(Z + name, 65536)
        except OSError:
            continue
        ohne_komm = '\n'.join(l for l in script.splitlines() if not l.lstrip().startswith('#'))
        bloecke = [m.group(0) for m in re.finditer(r'\b(?:while|until|for)\b[\s\S]*?\bdone\b', ohne_komm)]
        kandidaten = [l for l in ohne_komm.splitlines() if SCHLEIFE.search(l)] + [b for b in bloecke if SCHLEIFE.search(b)]
        for abschnitt in kandidaten:
            for log in re.findall(r'\b('+muster+r')\.log\b', abschnitt):
                if not re.fullmatch(r'[\w-]+',log): continue
                p = Z + log + '.log'
                try:
                    if re.search(E['ueberwachung'].get('zugende',r'FERTIG|^HALT'), ende(p,8192), re.M):
                        continue
                except OSError:
                    pass
                arbeitet = any(i not in eigen and q['name']=='bash.exe' and
                               re.search(r'(?<![\w-])'+re.escape(log)+r'\.sh\b',gleich(q['bef']))
                               for i,q in A.items())
                if arbeitet or 0 <= jetzt-zeit(p) < STILL:
                    return log
    return None


def kind_aktiv(A, baum):
    # Nur externe/bekannte Unterprozesse (nicht beliebige hängende Skript-Subprozesse) befreien vor LANGSAM.
    externe = {'ffmpeg.exe', 'codex.exe', 'agy.exe', 'blender.exe', 'dotnet.exe', 'msbuild.exe', 'cl.exe', 'link.exe', 'dxc.exe', 'robocopy.exe', 'git.exe', 'node.exe'}
    return any(
        (A[x]['eltern'] in baum and A[x]['name'] not in ruhig | FREMD
         and (A[x]['name'] in externe or (A[A[x]['eltern']]['eltern'] in baum and A[A[x]['eltern']]['name'] != 'bash.exe'))
         and 'rechnen.py' not in A[A[x]['eltern']].get('bef', ''))
        for x in baum
    )


def projekt_claude_start(A, claude, kinder, huelle, sitz):
    """Startzeitpunkt des zu diesem Projekt gehörenden Claude-Prozesses (nie durch eine ältere Fremd-Sitzung verdeckt)."""
    if not claude:
        return 0
    if len(claude) == 1:
        return A[next(iter(claude))]['start']
    sids = {os.path.basename(q)[:-6].lower() for q in sitz if q.endswith('.jsonl')}
    pw = gleich(P).rstrip('/')
    eigen = {A[hi]['eltern'] for hi in huelle.values() if hi in A and A[hi]['eltern'] in claude}
    for cid in claude:
        if cid in eigen:
            continue
        besucht, stapel = set(), [(cid, 0)]
        while stapel:
            pid, tiefe = stapel.pop()
            if pid in besucht or pid not in A:
                continue
            besucht.add(pid)
            b = gleich(A[pid].get('bef', ''))
            if (pw and pw in b) or (ZL and ZL in b) or any(sid in b for sid in sids if len(sid) >= 8):
                eigen.add(cid)
                break
            if tiefe < 4:
                for kpid in kinder.get(pid, ()):
                    if A[kpid]['start'] >= A[pid]['start'] - 2:
                        stapel.append((kpid, tiefe + 1))
    if eigen:
        return max(A[i]['start'] for i in eigen)
    haupt_mtime = max((zeit(q) for q in sitz), default=0)
    if haupt_mtime:
        passend = [A[i]['start'] for i in claude if A[i]['start'] <= haupt_mtime + 5]
        if passend:
            return max(passend)
    return max(A[i]['start'] for i in claude)


class Wacht:
    sitzung = SITZUNG

    def __init__(s):
        s.v = {}; s.marke = {}; s.seit = {}; s.gemeldet = {}; s.leer = None; s.nz = {}; s.schrieb = {}
        try:
            s.merk = json.load(open(MERK, encoding='utf-8'))
        except (OSError, ValueError):
            s.merk = {}

    def fortschritt(s, k, cpu, io, pids, jetzt, mehr=0):            # Zeitpunkt des letzten nachweisbaren Fortschritts eines Laufs
        a = s.marke.get(k)
        if a is None:
            s.marke[k] = (cpu, io, pids, jetzt, jetzt); return jetzt
        dt = max(1, jetzt - a[4]); ja = cpu - a[0] > .1 + .02 * dt or io - a[1] > 5000 * dt or cpu < a[0] - .01 or pids != a[2]      # über 2 % eines Kerns oder 5 kB je Sekunde; eine Warteschleife mit sleep bleibt darunter
        s.marke[k] = (cpu, io, pids, jetzt if ja else a[3], jetzt)
        return max(s.marke[k][3], min(mehr, jetzt))

    def zuglage(s, jetzt, A, lauf, ruhe, marken):                   # ruhig, aber richtig so? Rechnet ein Paket über die Bremse, zählt dessen Messung; sonst die übliche Dauer des Schritts mit Zuschlag, höchstens 30 min
        try:
            g = json.load(open(E['ueberwachung']['zugstand'], encoding='utf-8'))
        except (OSError, ValueError):
            return None
        if not isinstance(g, dict) or not g.get('name') or not isinstance(g.get('seit'), (int, float)) or g.get('pid') not in A or not A[g['pid']]['name'].startswith('python'):
            return None
        um = {str(p).lower() for p in g.get('pakete', [])}; dran = [p for p, j in lauf.items() if str(j.get('name', '')).lower() in um and p in ruhe]; seit = jetzt - g['seit']
        if dran:
            return ('RECHNET', f'Sammelzug: {g["name"]}, der Lauf dahinter rechnet', None) if min(ruhe[p] for p in dran) < STILL else None
        if um and any(re.search(r'rechnen\.py"?\s+(?:' + '|'.join(map(re.escape, um)) + r')\b', A[p]['bef'], re.I) for p in marken if p in A):
            return 'SCHLANGE', f'Sammelzug: {g["name"]} wartet auf einen Rechenplatz', None
        darf = min(1800, max(STILL * 1.6, 1.5 * (g.get('erwartet') or 0) + 90))
        return ('RECHNET', f'Sammelzug: {g["name"]} seit {seit / 60:.0f} min, üblich {(g.get("erwartet") or 0) / 60:.0f} min', None) if seit < darf else None

    def erledigt(s, *k):                                            # Kennungen, um die sich schon jemand gekümmert hat: gilt nur für das, was beim Eintragen schon da war
        L = [s.merk[q] for q in k if q in s.merk]
        return max(L) if L else 0

    def runde(s):
        jetzt = time.time(); A = prozesse(); T = ausgaben(); kinder = {}; ich = os.getpid(); s.stand = {}
        for i, q in A.items():
            kinder.setdefault(q['eltern'], []).append(i)

        def baum(i, n=0):
            return [i] + [x for k in kinder.get(i, []) if k != i and n < 12 and A[k]['start'] >= A[i]['start'] - 2 for x in baum(k, n + 1)]
        sitz = [q for q in glob.glob(PROJ + '*.jsonl') if jetzt - zeit(q) < FRISCH and gehoert(q)]
        dat = sitz + [q for z in sitz for q in glob.glob(z[:-6] + '/subagents/**/*.jsonl', recursive=True) if jetzt - zeit(q) < FRISCH]
        s.v = {f:s.v[f] for f in dat if f in s.v}
        s.schrieb = {k:v for k,v in s.schrieb.items() if k in T}
        s.gemeldet = {k:t for k,t in s.gemeldet.items() if jetzt-t<WIEDER}
        for f in dat:
            if f not in s.v:
                s.v[f] = Verlauf(f)
            s.v[f].lies()
        weg = set(open(ERLEDIGT, encoding='utf-8').read().split()) if os.path.exists(ERLEDIGT) else set(); neu = {q: jetzt for q in weg if q not in s.merk}
        if neu or set(s.merk) - weg:
            s.merk = {q: s.merk.get(q, jetzt) for q in weg}; atomar(MERK,json.dumps(s.merk))
        claude = {i for i, q in A.items() if q['name'] in s.sitzung}
        huellen = [i for i, q in A.items() if q['name'] in ('bash.exe', 'pwsh.exe', 'powershell.exe') and q['eltern'] in claude]
        umh = {i for i, q in A.items() if q['name'].startswith('python') and 'rechnen.py' in q['bef']}
        marken = {int(m[1]) for m in (re.match(r'warte_.*_(\d+)\.txt$', n) for n in (os.listdir(E['rechnen']['sperre']) if os.path.isdir(E['rechnen']['sperre']) else [])) if m} & umh
        lauf = laufend(); B = []; zeilen = []
        # Rechenläufe: rechnen.py misst Rechenzeit und Ein- und Ausgabe des ganzen Laufs selbst, das ist genauer als jede Prozessliste
        ruhe = {}
        for p, j in lauf.items():
            if 'cpu' in j:
                ruhe[p] = jetzt - s.fortschritt(('platz', p), j['cpu'], j.get('io', 0), p, jetzt)
        # Jede Aufgabe bekommt höchstens EINE Hülle, die zeitlich nächste (zwei Hüllen in derselben Sekunde verdeckten sonst den Ausfall der einen)
        huelltext = {i: kern(A[i]['bef']) for i in huellen}
        auf = [(f, k, b) for f in dat for k, b in s.v[f].offen().items() if k in T and not beendet(T[k][1])]
        paare = sorted((abs(A[i]['start'] - T[k][0]) - (6 if len(b[1]) > 12 and kern(b[1])[:600] in huelltext[i] else 0), k, i) for _, k, b in auf for i in huellen if abs(A[i]['start'] - T[k][0]) <= 6); huelle = {}; belegt = set()
        for _, k, i in paare:
            if k not in huelle and i not in belegt:
                huelle[k] = i; belegt.add(i)
        cstart = projekt_claude_start(A, claude, kinder, huelle, sitz)
        eigen = {k: set(baum(i)) for k, i in huelle.items()}; vergeben = {x: k for k, q in eigen.items() for x in q}
        streuner = [i for i, q in A.items() if q['eltern'] not in A and i not in vergeben and q['name'] not in ruhig | FREMD and i != ich and i not in umh]
        editor = [q for q in A.values() if q['name'] == EDITOR]; ed_ruhe = jetzt - s.fortschritt('editor', sum(q['cpu'] for q in editor), 0, len(editor), jetzt) if editor else 1e9
        andere_v = [(v, jetzt - v.zeit < STUMM and not v.ruht()) for v in (s.v[f] for f in dat)]

        def paketordner(bef):
            return set(re.findall(r'(?:(?<![\w/.:-])|(?<=\.\./)|(?<=/' + re.escape(gleich(P).rstrip('/').split('/')[-1]) + '/))' + re.escape(ZN) + r'/([\w-]+)(?=[/\s"\';)]|$)', gleich(einsetzen(bef)))) - KEIN_PAKET

        def zustand(k, v, bef):                                     # -> (Wort, Erklärung, Alarmart oder None)
            if k not in T:
                return 'UNBEKANNT', 'keine Ausgabedatei', None
            geb, pfad, geaendert = T[k]
            if beendet(pfad):                                       # wer gerade arbeitet, bekommt die Meldung erst nach seinem nächsten Schritt
                return ('FERTIG', 'beendet, Meldung unterwegs', None) if jetzt - geaendert < TOT or not v.ruht() and jetzt - v.zeit < STUMM else ('VERWAIST', f'seit {(jetzt - geaendert) / 60:.0f} min beendet, die Fertigmeldung kam nie an', 'VERWAIST')
            if k not in huelle:
                return ('STARTET', '', None) if jetzt - geb < 45 else ('VERWAIST', 'Prozess gibt es nicht mehr (letzte Ausgabe ' + uhr(geaendert) + ' Uhr), ' + (f'Claude wurde um {uhr(cstart)} Uhr neu gestartet' if cstart > geb + 5 else 'abgestürzt oder beendet'), 'VERWAIST')
            nk = set(eigen[k]); paket = paketordner(bef); namen = skripte(bef)
            # Unter Git-Bash reißt die Abstammung oft ab: deshalb auch jüngere Prozesse ohne lebende Eltern, deren Befehl den Paketordner oder ein Skript des Befehls nennt
            for i, q in A.items():
                if i not in vergeben and i != ich and q['name'] not in FREMD and not DAUER.search(q['bef']) and q['start'] >= geb - 5 and (paket or namen):
                    b = gleich(q['bef'])
                    if any(re.search(r'(?<![\w-])' + re.escape(o) + r'(?![\w-])', b) for o in paket) or any('/' + n in b or ' ' + n in b for n in namen):
                        nk.update(baum(i))                         # samt Kindern: Unterprozesse (multiprocessing) nennen das Skript nicht
            text = ' '.join(A[x]['bef'] for x in nk)
            if len(bef) < 500 and DAUER.search(bef) or any(len(A[x]['bef']) < 500 and DAUER.search(A[x]['bef']) for x in eigen[k]):      # lange Befehle enthalten oft nur Text, der einen Wächter nennt
                return 'DAUERLAUF', '', None
            dran = [p for p in nk if p in ruhe]
            if not dran and nk & marken:
                return 'SCHLANGE', 'wartet auf einen Rechenplatz', None
            akt = [x for x in nk if A[x]['name'] not in ruhig and x not in umh]; schleife = bool(SCHLEIFE.search(bef)); w = pfade(bef) if schleife else []
            if not dran and not akt:
                wartet = vorgaenger(bef+' '+text, A, eigen[k], jetzt)
                if wartet:
                    return 'WARTET', 'auf Vorgänger '+wartet, None
            if schleife and not dran and not any(jetzt - A[x]['start'] > 45 or A[x]['cpu'] > 5 for x in akt):
                return 'SCHLEIFE', w, None                          # wird unten beurteilt, wenn alle anderen Läufe feststehen
            if dran:                                                # genaue Messung vorhanden
                still = min(ruhe[p] for p in dran)
            else:
                nz = max(geaendert, frisch([Z + o for o in paket]) if paket else 0) if not akt or jetzt - s.marke.get(k, (0, 0, 0, 0))[3] > 90 else geaendert
                still = jetzt - s.fortschritt(k, sum(A[x]['cpu'] for x in akt), sum(A[x]['io'] for x in akt), tuple(sorted(akt)), jetzt, nz)
            if still < 60:
                if kind_aktiv(A, nk):
                    return 'RECHNET', 'Unterprozess aktiv', None
                return 'RECHNET', '', None
            pause = [int(m[1]) - (jetzt - A[x]['start']) for x in nk for m in [re.search(r'sleep(?:\.exe)?"?\s+(\d+)\s*$', A[x]['bef'])] if m and int(m[1]) >= 60]
            if not schleife and not pause and not akt:               # unter Git-Bash hängt sleep.exe oft nicht mehr am Baum: dann zählt, was im Befehl steht
                pause = [sum(int(q) for q in re.findall(r'\bsleep\s+(\d+)', bef)) - (jetzt - geb)] if re.search(r'\bsleep\s+\d{2,}', bef) else []
            if pause and max(pause) > -20 and not akt:
                return 'WARTET', f'feste Pause, noch {max(0, max(pause)):.0f} s', None
            grenze = STILL
            if re.search(UE_RUF, text, re.I):                             # Aufruf an Unreal: der Rufer ruht, während Unreal arbeitet. Steht Unreal selbst oder ist es weg, gilt die kurze Frist
                grenze = STILL_UE if editor and ed_ruhe < 90 else STILL
            elif not dran and not akt:                              # nichts zuzuordnen: arbeitet ein herrenloser Prozess, der danach entstand, gehört er vielleicht dazu
                fr = [i for i in streuner if A[i]['start'] >= geb - 5]
                if fr and jetzt - s.fortschritt(('fremd', k), sum(A[i]['cpu'] for i in fr), 0, len(fr), jetzt) < 60:
                    grenze = STILL * 6
            zug = s.zuglage(jetzt, A, lauf, ruhe, marken) if E["ueberwachung"].get("zugstand") and still > grenze and re.search(E['ueberwachung'].get('sammelaufruf',r'(?!)'), bef + ' ' + text) else None      # Sammelzug: sammel.py meldet selbst, was gerade läuft und wie lange das sonst dauert (Runde 8)
            if zug:
                return zug
            if still > grenze:
                wer = sorted({A[x]['name'] for x in akt}) or ['nur noch die Befehlshülle']
                return 'STEHT STILL', f'{still / 60:.0f} min ohne Rechenzeit und ohne Ein- oder Ausgabe ({", ".join(wer)[:60]}), wartet vermutlich auf eine Eingabe, ein Fenster oder das Netz' + (', Unreal ist nicht da' if re.search(UE_RUF, text, re.I) and not editor else ''), 'STEHT STILL'
            return 'RECHNET', f'gerade ruhig ({still / 60:.0f} min)', None

        def schleifenlage(k, v, bef, w):                            # Schreibt noch jemand an dem, worauf die Schleife wartet?
            geb = T[k][0]; namen = {os.path.basename(p).lower() for p in w}; stamm = {n for n in namen if len(n.split('.')[0]) > 4}
            ordner = {gleich(os.path.dirname(p)).rstrip('/') for p in w} - {'', ZL, ZL + '/sperre'}; kurz = {o.split('/')[-1] for o in ordner if len(o.split('/')) > 2 and o.split('/')[-1] not in KEIN_PAKET}; kurz |= {q[len(ZL) + 1:].split('/')[0] for q in ordner if q.startswith(ZL + '/')} - KEIN_PAKET
            nennt = lambda t: any(n in t for n in stamm) or any(re.search(r'(?<![\w-])' + re.escape(o) + r'(?![\w-])', t) for o in kurz)
            ziel = ', '.join(os.path.basename(p) for p in w[:3]) or 'etwas, das sich nicht ablesen lässt'; wer = ''
            for i, q in A.items():
                if i not in eigen[k] and i != ich and (i in umh or q['name'] not in ruhig | FREMD) and nennt(gleich(q['bef'])) and not SCHLEIFE.search(q['bef']):
                    wer = q['name']; break
            if not wer:
                for k2, (wort, _, art) in s.stand.items():
                    if k2 != k and not art and wort in ('RECHNET', 'SCHLANGE', 'STARTET') and nennt(gleich(einsetzen(bfl[k2]))):
                        wer = 'Lauf ' + k2; break
            if not wer:
                for v2, arbeitet in andere_v:
                    if v2 is not v and arbeitet and any(nennt(q) for q in v2.juengst):
                        wer = 'Helfer ' + v2.name[:40]; break
            if wer:
                return 'WARTET', f'Schleife auf {ziel}, daran arbeitet {wer}', None
            letzte = max([zeit(p) for p in w] + [frisch([o for o in ordner])] + [geb]); still = jetzt - letzte
            if still > (STILL if w else STILL * 4):
                return 'WARTET AUF TOTES', f'Schleife wartet auf {ziel}, aber seit {still / 60:.0f} min schreibt niemand daran und kein Lauf und kein Helfer arbeitet dort', 'WARTET AUF TOTES'
            return 'WARTET', f'Schleife auf {ziel}, zuletzt bewegt vor {still / 60:.0f} min', None

        bfl = {k: b[1] for _, k, b in auf}; alle = [(s.v[f], k, b) for f in dat for k, b in s.v[f].offen().items() if k in T or not s.v[f].haupt]
        for v, k, b in alle:
            s.stand[k] = zustand(k, v, b[1])
            if s.stand[k][:2] == ('RECHNET', '') and k in T and jetzt - T[k][0] > LANGSAM and not re.search(UE_RUF, b[1], re.I) and T[k][0] > s.erledigt('langsam' + k, v.kennung):      # rechnet, kommt aber nichts heraus? (höchstens alle zwei Minuten nachsehen)
                g = s.schrieb.get(k, (0, 0))
                if jetzt - g[0] > 120:
                    o = paketordner(b[1]); g = s.schrieb[k] = (jetzt, max(T[k][2], frisch([Z + q for q in o]) if o else 0, T[k][0]))
                if jetzt - max(g[1], T[k][2]) > LANGSAM:
                    B.append(('LANGSAM', v.kennung, v.name, f'{v.start[k][0] or k}: rechnet, schreibt aber seit {(jetzt - g[1]) / 60:.0f} min nichts. Ungünstige Zeile? Skript ansehen, eine Aufgabe einzeln messen', 'langsam' + k))
        for v, k, b in alle:
            if s.stand[k][0] == 'SCHLEIFE':
                s.stand[k] = schleifenlage(k, v, b[1], s.stand[k][1])
        gezeigt = set()
        for f in dat:
            v = s.v[f]; alter = jetzt - v.zeit; off = {k: s.stand[k] for k in v.offen() if k in s.stand and s.stand[k][0] != 'UNBEKANNT'}
            for k, (wort, erkl, art) in off.items():
                if art and T[k][0] > s.erledigt(k, v.kennung) and (not v.haupt or jetzt - T[k][0] < 12 * 3600):
                    B.append((art, v.kennung, v.name, f'{v.start[k][0] or k}: {erkl}', k)); gezeigt |= eigen.get(k, set())
            if v.haupt:
                zeilen += [('Hauptsitzung', k, v.start[k][0] or k, q[0], q[1], 0) for k, q in off.items() if q[0] != 'VERWAIST']; continue
            tot = [q for q in off.values() if q[2]]; leben = [q for q in off.values() if not q[2]]; stumm_weg = v.zeit <= s.erledigt(v.kennung) + 120
            if v.fehler and not leben and alter > 120:
                z = 'ABGEBROCHEN'
                if not stumm_weg:
                    B.append(('STUMM', v.kennung, v.name, f'mit einem Fehler abgebrochen: {v.fehler}', v.kennung))
            elif v.ruht():
                z = 'FERTIG' if not off else 'WARTET, STEHT' if tot and not leben else 'WARTET'
            else:
                ab = cstart and v.zeit < cstart - 5                 # mitten in der Arbeit, und Claude ist jünger als sein letztes Zeichen: niemand führt ihn weiter
                z = 'ABGERISSEN' if ab else 'ARBEITET' if alter < STUMM else 'STUMM'
                if z != 'ARBEITET' and stumm_weg:
                    continue
                if ab:
                    B.append(('VERWAIST', v.kennung, v.name, f'mitten in der Arbeit abgerissen (letztes Zeichen {uhr(v.zeit)} Uhr), Claude wurde um {uhr(cstart)} Uhr neu gestartet', v.kennung))
                elif z == 'STUMM' and not leben:
                    B.append(('STUMM', v.kennung, v.name, f'seit {alter / 60:.0f} min kein Lebenszeichen, kein eigener Lauf', v.kennung))
            zeilen.append((v.name, v.kennung, ' · '.join(f'{v.start[k][0] or k}' for k in off)[:140], z, ' · '.join(dict.fromkeys(f'{q[0]} {q[1]}'.strip() for q in off.values()))[:200], alter))
        for p, r in ruhe.items():                                   # Rechenplatz, der steht, auch wenn sein Auftraggeber nicht zu finden ist
            if r > STILL and p not in gezeigt and not any(b[0] == 'STEHT STILL' and lauf[p]['name'] in b[3] for b in B):
                B.append(('STEHT STILL', '', 'Rechenplatz', f'„{lauf[p]["name"]}“ (PID {p}) hält einen Platz, aber seit {r / 60:.0f} min ohne Rechenzeit und ohne Ein- oder Ausgabe', f'platz{p}'))
        # Schlange: wartet jemand, obwohl nichts läuft oder nur Stehendes?
        rech = Z + 'rechnen_protokoll.csv'; still = jetzt - zeit(rech) if zeit(rech) else 0; steht = not lauf or len(ruhe) == len(lauf) and min(ruhe.values()) > STILL
        s.leer = (s.leer or jetzt) if marken and steht else None
        if s.leer and (jetzt - s.leer > STILL - 20 or lauf):
            B.append(('SCHLANGE STEHT', '', 'Rechenbremse', f'{len(marken)} warten seit {(jetzt - s.leer) / 60:.0f} min, ' + (f'alle {len(lauf)} belegten Plätze stehen still' if lauf else 'aber kein einziger Lauf rechnet') + grund(), 'schlange'))
        elif len(marken) > 2 and still > SCHLANGE and lauf and steht and not any(q[0] == 'RECHNET' for q in s.stand.values()):
            B.append(('SCHLANGE STEHT', '', 'Rechenbremse', f'{len(marken)} warten, seit {still / 60:.0f} min wurde keiner fertig', 'schlange'))
        try:                                                        # ganzer Rechner: Platten, Speicher, Prozessor, Karte, Engpässe
            import rechnerwacht; B += [(a, '', 'Rechner', x, k) for a, k, x in rechnerwacht.runde(len(marken), A)]
        except Exception as e:
            B.append(('WACHT GESTÖRT', '', 'Rechnerwacht', repr(e)[:200], 'rechner'))
            print(time.strftime('%d.%m. %H:%M:%S'), 'Rechnerwacht:', repr(e)[:200], flush=True)
        s.schreibe(zeilen, B, len(marken), still); lebt = set(T) | {('platz', p) for p in lauf} | {'editor'}
        for k in [k for k in s.marke if k not in lebt and not (isinstance(k, tuple) and k[0] == 'fremd' and k[1] in T)]:
            s.marke.pop(k)
        return zeilen, B

    def schreibe(s, L, B, warten, still):
        n = time.strftime('%d.%m.%Y, %H:%M:%S'); da = [q for q in L if q[0] != 'Hauptsitzung' and q[3] != 'FERTIG']; fe = sorted([q for q in L if q[3] == 'FERTIG' and q[5] < 6 * 3600], key=lambda q: q[5]); ha = [q for q in L if q[0] == 'Hauptsitzung']
        t = [f'# AGENTENSTAND (von selbst geschrieben, {n} Uhr)', 'Erzeugt jede Minute von helferwacht.py. Gehört zu JEDER Übergabe; Regeln und Aufgaben der Dauerrollen: AGENTENMANAGEMENT.md.', '',
             f'**Aktiv {len(da)} · fertig in den letzten 6 h {len(fe)} · Rechenschlange {warten} · letzter fertiger Lauf vor {still / 60:.0f} min · Befunde {len(B)}**', '']
        if B:
            t += ['## BEFUNDE'] + [f'- **{b[0]}** {b[2]} ({b[1]}): {b[3]}' for b in B] + ['']
        t += ['## Aktive Helfer', '| Helfer | Kennung | Zustand | wartet auf | letztes Zeichen |', '|---|---|---|---|---|'] + [f'| {q[0]} | {q[1]} | {q[3]} | {(q[2] + ": " + q[4]).replace("|", "/")[:260] if q[2] else ""} | vor {q[5] / 60:.0f} min |' for q in sorted(da, key=lambda q: q[3])]
        t += ['', '## Hintergrundläufe der Hauptsitzung'] + [f'- {q[2]} ({q[1]}): {q[3]} {q[4]}' for q in ha] + ['', '## Fertig (letzte 6 Stunden, neueste zuerst)'] + [f'- {q[0]} ({q[1]}), vor {q[5] / 60:.0f} min' for q in fe[:40]]
        atomar(AUS, '\n'.join(t)+'\n')

    def melde(s, B):
        jetzt = time.time(); da = {(b[0], b[4]) for b in B}
        for k in list(s.seit):
            if k not in da:
                s.seit.pop(k)
        for b in B:
            k = (b[0], b[4]); s.seit.setdefault(k, jetzt)
            if jetzt - s.seit[k] < 25 or jetzt - s.gemeldet.get(k, 0) < WIEDER:                       # erst, wenn der Befund in zwei Durchgängen nacheinander steht
                continue
            alarm(b); s.gemeldet[k] = jetzt


def alarm(b):
    alarm_zeile(ALARM, dict(zeit=time.strftime('%Y%m%d_%H%M%S'), art=b[0], helfer=b[1], name=b[2], text=b[3], lauf=b[4]))


def grund():                                                        # warum bekommt gerade niemand einen Platz?
    try:
        import rechnerwacht; m = rechnerwacht.M(); m.l = ctypes.sizeof(rechnerwacht.M); ctypes.WinDLL('kernel32').GlobalMemoryStatusEx(ctypes.byref(m)); return f' (frei {m.b / 2**30:.0f} GB, noch zusagbar {m.d / 2**30:.0f} GB)'
    except Exception:
        return ''


if __name__ == '__main__':
    if 'dauer' in sys.argv:
        schutz = einmal(LEBT)
        w = Wacht(); puls = [time.monotonic()]; fehler = 0

        def waechter():                                             # hängt ein Durchgang über 4 min, beendet sich nur der Agentenmanager selbst; mithoeren.py startet ihn neu
            while time.monotonic() - puls[0] < 240:
                time.sleep(5)
            print(time.strftime('%d.%m. %H:%M:%S'), 'Durchgang hängt über 4 min, beende mich zum Neustart', flush=True); os._exit(3)
        threading.Thread(target=waechter, daemon=True).start()
        while True:
            try:
                L, B = w.runde(); w.melde(B); atomar(LEBT, f'{int(time.time())} {os.getpid()}'); fehler = 0
            except Exception as e:
                fehler += 1; print(time.strftime('%d.%m. %H:%M:%S'), 'Fehler:', repr(e)[:300], flush=True)
                if fehler in (3, 40):
                    try: alarm(('WACHT GESTÖRT', '', 'Agentenmanager', f'{fehler} Durchgänge nacheinander gescheitert: {e!r}'[:300], 'wacht'))
                    except OSError as ae: print('Alarm fehlgeschlagen:', repr(ae)[:200], flush=True)
            puls[0] = time.monotonic(); time.sleep(TAKT)
    w = Wacht(); w.runde(); time.sleep(20); L, B = w.runde()
    for q in L:
        if q[3] != 'FERTIG':
            print(f'{q[3]:16} {q[0][:44]:44} {q[1]:18} {q[4][:110]}')
    print(len(B), 'Befunde'); [print('  ', b) for b in B]
