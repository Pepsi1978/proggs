"""Sandkasten für fremden Programmtext aus Modellantworten: fuehre(code, aufruf, eingaben) → Liste der Ergebnisse oder Fehlertext.
Dreifach gesichert: sicher() lässt nur erlaubten Rechencode durch, der ausführende Prozess kennt nur die erlaubten eingebauten Funktionen, und er läuft ohne Umgebung, mit Speicher- und Zeitgrenze und ohne Kindprozesse."""
import json, os, subprocess, sys, tempfile
ERLAUBT = {'math': None, 'itertools': None, 'heapq': None, 'bisect': None, '__future__': None, 'collections': ('deque', 'Counter', 'defaultdict', 'OrderedDict', 'namedtuple', 'ChainMap'), 'collections.abc': None, 'random': ('Random', 'seed', 'random', 'randint', 'randrange', 'uniform', 'choice', 'choices', 'sample', 'shuffle', 'gauss', 'getrandbits'), 'statistics': ('mean', 'median', 'pstdev', 'stdev'), 'string': ('ascii_letters', 'ascii_lowercase', 'ascii_uppercase', 'digits', 'punctuation'), 'copy': ('copy', 'deepcopy'), 'functools': ('reduce', 'lru_cache', 'cache', 'cmp_to_key', 'partial', 'total_ordering', 'wraps'), 'operator': tuple(x for x in dir(__import__('operator')) if not x.startswith('_') and x not in ('attrgetter', 'methodcaller', 'call')),
           'typing': ('Any', 'Optional', 'Union', 'List', 'Dict', 'Set', 'FrozenSet', 'Tuple', 'Callable', 'Iterable', 'Iterator', 'Sequence', 'Mapping', 'MutableMapping', 'NamedTuple', 'Literal', 'Generator', 'TypeVar', 'Deque', 'DefaultDict', 'Hashable', 'Final')}      # Modul → erlaubte Namen; None = alle öffentlichen
EINGEBAUT = {*'abs all any bin bool bytearray bytes callable chr complex dict divmod enumerate filter float format frozenset hash hex id int isinstance issubclass iter len list map max min next oct ord pow print property range repr reversed round set slice sorted staticmethod str sum tuple zip True False None NotImplemented Ellipsis __name__ __build_class__ super object hasattr'.split(), *(n for n in dir(__import__('builtins')) if isinstance(getattr(__import__('builtins'), n), type) and issubclass(getattr(__import__('builtins'), n), Exception))}
MERKMALE = {a for o in ('', b'', bytearray(), [], {}, set(), frozenset(), (), 0, 0., 0j, range(1), slice(1), __import__('collections').deque(), __import__('collections').Counter(), __import__('collections').defaultdict(int), __import__('collections').OrderedDict(), property(), ValueError(), __import__('random').Random(0)) for a in dir(o) if not a.startswith('_')} - {'format_map', 'with_traceback', 'fget', 'fset', 'fdel', 'getter', 'deleter', 'default_factory'} | {'setter', 'send', 'close', 'cache_clear', 'cache_info', '_replace', '_asdict', '_fields', 'maps', 'new_child', 'parents'}

_t = __import__('types'); GEFAHR = {a for o in (_t.GeneratorType, _t.FrameType, _t.CodeType, _t.TracebackType, _t.FunctionType, _t.MethodType, _t.BuiltinFunctionType, _t.ModuleType, _t.CoroutineType, _t.AsyncGeneratorType, type, property, __import__('functools').partial, BaseException) for a in dir(o)} - MERKMALE      # Innereien: auch dann gesperrt, wenn das Programm selbst ein Merkmal so nennt (Gegenprobe Nr. 20, N1)
INNEREI = ('gi_', 'cr_', 'ag_', 'f_', 'tb_', 'co_', 'func_', 'im_')


def sicher(c):
    """ERLAUBNISLISTE (Code-Review Nr. 20 fand in der früheren Sperrliste zwei Auswege über asynchrone Generatoren und functools.update_wrapper): Es gelten nur die Module und Namen oben, eingebaute Funktionen ohne Zugriff auf Dateien, Prozesse und Innereien,
    öffentliche Merkmale gewöhnlicher Werte und alles, was das Programm selbst anlegt. Der ausführende Prozess kennt die übrigen eingebauten Funktionen gar nicht erst (KIND)."""
    import ast, builtins, importlib
    b = ast.parse(c); mod = {}; W = list(ast.walk(b)); oeff = lambda m: ERLAUBT[m] or [x for x in dir(importlib.import_module(m)) if not x.startswith('_')]
    if any(isinstance(n, (ast.AsyncFunctionDef, ast.AsyncFor, ast.AsyncWith, ast.Await, ast.MatchClass)) or isinstance(n, ast.comprehension) and n.is_async for n in W): return False
    for n in W:
        if isinstance(n, ast.Import):
            for a in n.names:
                if a.name not in ERLAUBT or '.' in a.name: return False
                mod[a.asname or a.name] = a.name
        if isinstance(n, ast.ImportFrom) and (n.level or n.module not in ERLAUBT or any(a.name not in oeff(n.module) for a in n.names) and n.module != '__future__'): return False
    eigen = {n.attr for n in W if isinstance(n, ast.Attribute) and isinstance(n.ctx, ast.Store)} | {f.name for n in W if isinstance(n, ast.ClassDef) for f in n.body if isinstance(f, ast.FunctionDef)} | {t.id for n in W if isinstance(n, ast.ClassDef) for f in n.body for t in ([f.target] if isinstance(f, ast.AnnAssign) else f.targets if isinstance(f, ast.Assign) else []) if isinstance(t, ast.Name)} | {s for n in W if isinstance(n, ast.Call) and isinstance(n.func, (ast.Name, ast.Attribute)) and (getattr(n.func, 'id', '') or getattr(n.func, 'attr', '')) == 'namedtuple' for a in n.args[1:2] for s in (a.value.replace(',', ' ').split() if isinstance(a, ast.Constant) and isinstance(a.value, str) else [e.value for e in getattr(a, 'elts', []) if isinstance(e, ast.Constant) and isinstance(e.value, str)])}
    if any(isinstance(n, ast.Attribute) and isinstance(n.ctx, ast.Store) and (n.attr in GEFAHR or n.attr.startswith(INNEREI)) for n in W): return False
    eigen = {x for x in eigen if not x.startswith(('__', *INNEREI)) and x not in GEFAHR}; ruf = lambda n, name: isinstance(n, ast.Call) and isinstance(n.func, ast.Name) and n.func.id == name and not n.keywords; typ = {id(n.func) for n in W if ruf(n, 'type') and len(n.args) == 1 and not isinstance(n.args[0], ast.Starred)}; bases = set()
    if {'type', 'super', 'object', '__build_class__'} & {n.id for n in W if isinstance(n, ast.Name) and not isinstance(n.ctx, ast.Load)}: return False
    for n in W:
        if isinstance(n, ast.Attribute):
            if n.attr == '__name__' and id(getattr(n.value, 'func', None)) in typ and isinstance(n.ctx, ast.Load) or n.attr == '__init__' and ruf(n.value, 'super') and not n.value.args: continue
            if isinstance(n.value, ast.Name) and n.value.id in mod:
                bases.add(id(n.value))
                if not isinstance(n.ctx, ast.Load) or n.attr not in oeff(mod[n.value.id]): return False
            elif n.attr not in MERKMALE and n.attr not in eigen: return False
    brav = {id(n.func) for n in W if isinstance(n, ast.Call) and len(n.args) == 1 and not n.keywords and not isinstance(n.args[0], ast.Starred)}; wr = {a.asname or a.name for n in W if isinstance(n, ast.ImportFrom) for a in n.names if a.name == 'wraps'}
    if any((isinstance(n, ast.Attribute) and n.attr == 'wraps' or isinstance(n, ast.Name) and n.id in wr) and id(n) not in brav for n in W): return False      # wraps nur in der üblichen Form wraps(f), ohne eigene Merkmalliste
    leer = {id(n.func) for n in W if (ruf(n, 'object') or ruf(n, 'super')) and not n.args}; da = {n.id for n in W if isinstance(n, ast.Name) and isinstance(n.ctx, ast.Store)} | {a.arg for n in W if isinstance(n, ast.arguments) for a in (*n.posonlyargs, *n.args, *n.kwonlyargs, *filter(None, (n.vararg, n.kwarg)))} | {n.name for n in W if isinstance(n, (ast.FunctionDef, ast.ClassDef, ast.ExceptHandler)) and n.name}
    for n in W:
        if not isinstance(n, ast.Name): continue
        if n.id in ('type', 'object', 'super'):
            if id(n) in typ or id(n) in leer: continue
            return False
        if n.id in mod and id(n) not in bases: return False      # ein Modul nie weiterreichen
        if n.id.startswith('__') and n.id not in ('__name__', '__all__') and n.id not in da or hasattr(builtins, n.id) and n.id not in EINGEBAUT and n.id not in da: return False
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
q = json.loads(sys.stdin.read()); aus = sys.stdout; sys.stdout = sys.stderr; o = []; import builtins as _b
_m = set(q['module']); _i = _b.__import__
def _hole(name, g=None, l=None, von=(), tiefe=0):
    if tiefe or name not in _m: raise ImportError('nicht erlaubt: ' + str(name))
    return _i(name, None, None, von, 0)
n = {'__name__': 'aufgabe', '__builtins__': {**{k: getattr(_b, k) for k in q['eingebaut'] if hasattr(_b, k)}, 'type': lambda x: _b.type(x), '__import__': _hole}}      # zweite Sicherung: eval, open, getattr … gibt es hier nicht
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
    try: p = subprocess.run([sys.executable, '-I', '-S', '-X', 'utf8', '-c', KIND], input=json.dumps(dict(code=code, aufruf=aufruf, eingaben=eingaben, module=sorted(ERLAUBT), eingebaut=sorted(EINGEBAUT))), capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=zeit, cwd=tempfile.gettempdir(), env={k: v for k, v in os.environ.items() if k.upper() in ('SYSTEMROOT', 'TEMP', 'TMP')}, creationflags=0x08000000 if os.name == 'nt' else 0)
    except subprocess.TimeoutExpired: return f'länger als {zeit} s'
    try: r = json.loads(p.stdout)
    except ValueError: return 'abgebrochen (Speicher oder Absturz)'
    return r.get('gut', r.get('fehler'))


def code(t):
    """Programmtext aus einer Antwort: letzter Codeblock, sonst die ganze Antwort, wenn sie wie ein Programm beginnt"""
    import re
    c = re.findall(r'```(?:python|py)?[ \t]*\n(.*?)```', t or '', re.S); return c[-1] if c else t if (t or '').lstrip().startswith(('def ', 'import ', 'from ', 'class ', '#')) else ''
