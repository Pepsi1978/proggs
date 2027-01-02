"""Sandkasten für fremden Programmtext aus Modellantworten: fuehre(code, aufruf, eingaben) → Liste der Ergebnisse oder Fehlertext.
Zweifach gesichert: sicher() lässt nur reinen Rechencode durch (keine Dateien, Prozesse, kein Netz, keine Innereien), danach läuft er in einem eigenen Prozess ohne Umgebung, mit Speicher- und Zeitgrenze und ohne Kindprozesse."""
import json, os, subprocess, sys, tempfile
ERLAUBT = {'math', 'typing', 'itertools', 'functools', 'heapq', 'collections', '__future__', 'operator', 'bisect'}


def sicher(c):
    """Fremder Programmcode darf nur rechnen: erlaubte Module und davon nur die öffentlichen Namen, keine Namen oder Attribute mit führendem Unterstrich, keine Funktionen, die an Dateien, Prozesse oder die Innereien kommen."""
    import ast, importlib
    offen = lambda m: {x for x in (getattr(importlib.import_module(m), '__all__', None) or dir(importlib.import_module(m))) if not x.startswith('_') and type(getattr(importlib.import_module(m), x, None)).__name__ != 'module'}
    b = ast.parse(c); mod = {}; bases = set()
    for n in ast.walk(b):
        if isinstance(n, ast.Import):
            for a in n.names:
                if a.name not in ERLAUBT: return False
                mod[a.asname or a.name] = a.name
        if isinstance(n, ast.ImportFrom):
            if n.level or n.module not in ERLAUBT | {'collections.abc'} or n.module != '__future__' and any(a.name not in offen(n.module) or a.name in ('attrgetter', 'methodcaller', 'get_type_hints', 'ForwardRef', 'singledispatch', 'singledispatchmethod') for a in n.names): return False
    eigen = {n.attr for n in ast.walk(b) if isinstance(n, ast.Attribute) and isinstance(n.ctx, ast.Store) and isinstance(n.value, ast.Name) and not n.attr.startswith('__')} | {f.name for n in ast.walk(b) if isinstance(n, ast.ClassDef) for f in n.body if isinstance(f, ast.FunctionDef)}      # selbst angelegte private Namen wie self._cache sind harmlos (Review 7)
    typ = {id(n.func) for n in ast.walk(b) if isinstance(n, ast.Call) and isinstance(n.func, ast.Name) and n.func.id == 'type' and len(n.args) == 1 and not n.keywords and not isinstance(n.args[0], ast.Starred)}
    leer = {id(n.func) for n in ast.walk(b) if isinstance(n, ast.Call) and isinstance(n.func, ast.Name) and n.func.id == 'object' and not n.args and not n.keywords}      # object() als Platzhalter ist harmlos
    for n in ast.walk(b):
        if isinstance(n, ast.MatchClass): return False      # case H(__globals__=g) umgeht die Prüfung der Attribute
        if isinstance(n, ast.Attribute):
            if n.attr == '__name__' and isinstance(n.value, ast.Call) and id(n.value.func) in typ and isinstance(n.ctx, ast.Load): continue      # type(x).__name__ liefert nur einen Text
            if n.attr.startswith('__') or n.attr.startswith('_') and n.attr not in eigen or n.attr in ('singledispatch', 'singledispatchmethod', 'register', 'mro', 'attrgetter', 'methodcaller', 'get_type_hints', 'ForwardRef', 'format_map', 'gi_frame', 'f_globals', 'f_back', 'cr_frame', 'tb_frame'): return False
            if isinstance(n.value, ast.Name) and n.value.id in mod:
                bases.add(id(n.value))
                if n.attr not in offen(mod[n.value.id]): return False
    for n in ast.walk(b):
        if isinstance(n, ast.Name):
            if n.id == 'type' and id(n) in typ or n.id == 'object' and id(n) in leer: continue
            if n.id.startswith('__') and n.id not in ('__name__', '__all__') or n.id in ('open', 'exec', 'eval', 'compile', 'input', 'globals', 'locals', 'vars', 'dir', 'getattr', 'setattr', 'delattr', 'breakpoint', 'help', 'exit', 'quit', 'type', 'object', 'super', 'classmethod'): return False
            if n.id in mod and id(n) not in bases: return False      # ein Modul nie weiterreichen (m = typing; m.sys …)
    return True


KIND = r'''
import ctypes, json, sys
if sys.platform == 'win32':
    import ctypes.wintypes as w
    def einsperren():
        class B(ctypes.Structure): _fields_ = [('a', ctypes.c_int64), ('b', ctypes.c_int64), ('flags', w.DWORD), ('min', ctypes.c_size_t), ('max', ctypes.c_size_t), ('prozesse', w.DWORD), ('aff', ctypes.c_size_t), ('klasse', w.DWORD), ('takt', w.DWORD)]
        class E(ctypes.Structure): _fields_ = [('b', B), ('io', ctypes.c_uint64 * 6), ('pmem', ctypes.c_size_t), ('jmem', ctypes.c_size_t), ('p1', ctypes.c_size_t), ('p2', ctypes.c_size_t)]
        k = ctypes.WinDLL('kernel32', use_last_error=True); k.CreateJobObjectW.restype = w.HANDLE; k.GetCurrentProcess.restype = w.HANDLE
        k.SetInformationJobObject.argtypes = [w.HANDLE, ctypes.c_int, ctypes.c_void_p, w.DWORD]; k.AssignProcessToJobObject.argtypes = [w.HANDLE, w.HANDLE]
        k.SetErrorMode(0x8007); e = E(); e.b.flags = 0x8 | 0x20 | 0x100; e.b.prozesse = 1; e.b.klasse = 0x40; e.pmem = 1536 << 20; j = k.CreateJobObjectW(None, None)      # kein Fehlerfenster bei Absturz
        if not j or not k.SetInformationJobObject(j, 9, ctypes.byref(e), ctypes.sizeof(e)) or not k.AssignProcessToJobObject(j, k.GetCurrentProcess()): raise SystemExit('{"fehler": "Sperre ließ sich nicht setzen"}')
        return j
    _sperre = einsperren()
else:
    import resource; resource.setrlimit(resource.RLIMIT_AS, (1536 << 20,) * 2); resource.setrlimit(resource.RLIMIT_NPROC, (0, 0))
q = json.loads(sys.stdin.read()); aus = sys.stdout; sys.stdout = sys.stderr; n = {'__name__': 'aufgabe'}; o = []
def rein(x): return json.loads(json.dumps(x, default=lambda v: sorted(v, key=repr) if isinstance(v, (set, frozenset)) else list(v) if hasattr(v, '__iter__') else repr(v)))
try:
    exec(compile(q['code'], 'antwort', 'exec'), n); f = n[q['aufruf']]
    for e in q['eingaben']:
        try: o.append(rein(f(*e)))
        except Exception as x: o.append({'fehler': type(x).__name__ + ': ' + str(x)[:120]})
    r = {'gut': o}
except BaseException as x: r = {'fehler': type(x).__name__ + ': ' + str(x)[:160]}
aus.write(json.dumps(r)); aus.flush()
'''


def fuehre(code, aufruf, eingaben, zeit=10):
    """eingaben: Liste von Argumentlisten. Ergebnis je Eingabe, ein Fehler je Eingabe steht als {"fehler": …}; ein Text heißt: gar nicht gelaufen"""
    try:
        if not sicher(code): return 'nicht erlaubter Befehl im Programm'
    except SyntaxError as e: return f'Schreibfehler in Zeile {e.lineno}'
    except Exception as e: return f'nicht prüfbar: {type(e).__name__}'
    try: p = subprocess.run([sys.executable, '-I', '-S', '-X', 'utf8', '-c', KIND], input=json.dumps(dict(code=code, aufruf=aufruf, eingaben=eingaben)), capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=zeit, cwd=tempfile.gettempdir(), env={k: v for k, v in os.environ.items() if k.upper() in ('SYSTEMROOT', 'TEMP', 'TMP')}, creationflags=0x08000000 if os.name == 'nt' else 0)
    except subprocess.TimeoutExpired: return f'länger als {zeit} s'
    try: r = json.loads(p.stdout)
    except ValueError: return 'abgebrochen (Speicher oder Absturz)'
    return r.get('gut', r.get('fehler'))


def code(t):
    """Programmtext aus einer Antwort: letzter Codeblock, sonst die ganze Antwort, wenn sie wie ein Programm beginnt"""
    import re
    c = re.findall(r'```(?:python|py)?[ \t]*\n(.*?)```', t or '', re.S); return c[-1] if c else t if (t or '').lstrip().startswith(('def ', 'import ', 'from ', 'class ', '#')) else ''
