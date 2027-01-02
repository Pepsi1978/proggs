"""Aufnahmeprüfung für neue KI-Modelle: Programmieren, Fehler, Ursachen.

Vertrag gemäß PRUEFPLAN.md:
- KATEGORIEN = {faehigkeit: Klasse}
- Jede Klasse bietet erzeuge(stufe, saat), werte(aufgabe, antwort, rahmen),
  muster_gut(aufgabe) und muster_schlecht(aufgabe) (als @classmethod nutzbar,
  sowohl über die Klasse als auch über eine Instanz).
- Keine Prozesse, keine Dateien, kein Netz, kein eval/exec auf fremdem Code.
- Fremder Python-Code läuft ausschließlich über rahmen.fuehre(code, aufruf, eingaben, zeit=10).
"""
from __future__ import annotations

import hashlib
import json
import math
import random
import re
from typing import Any


# ---------------------------------------------------------------------------
# Gemeinsame Hilfsmittel
# ---------------------------------------------------------------------------

def _rng(name: str, stufe: int, saat: int) -> random.Random:
    """Deterministischer Zufallsgenerator, unabhängig von PYTHONHASHSEED."""
    roh = hashlib.sha256(f"aufnahme_v1|{name}|{int(stufe)}|{int(saat)}".encode("utf-8")).digest()
    return random.Random(int.from_bytes(roh[:8], "big"))


def _sicher_text(antwort: Any) -> str:
    if antwort is None:
        return ""
    if not isinstance(antwort, str):
        try:
            return str(antwort)
        except Exception:
            return ""
    return antwort


def _extrahiere_code(antwort: str, sprachen: tuple[str, ...] = ("python", "py")) -> str:
    """Extrahiert einen Codeblock robust aus ggf. geschwätzigen oder abgeschnittenen Antworten."""
    t = _sicher_text(antwort).strip()
    if not t:
        return ""
    bloecke = re.findall(r"```([a-zA-Z0-9_+-]*)[ \t]*\r?\n(.*?)```", t, flags=re.S)
    if bloecke:
        sp_low = {s.lower() for s in sprachen}
        passend = [b for lang, b in bloecke if lang.strip().lower() in sp_low]
        kandidaten = passend if passend else [b for _, b in bloecke]
        # Bei mehreren Blöcken: bevorzugt den letzten nicht-leeren Block mit Funktionsdefinition
        mit_def = [b for b in kandidaten if re.search(r"\bdef\s+\w+|\bfloat[234]?\s+\w+\s*\(", b)]
        ziel = mit_def[-1] if mit_def else kandidaten[-1]
        return ziel.strip()
    # Abgeschnittener Codeblock (öffnende ``` ohne schließende ```)
    m_offen = re.search(r"```([a-zA-Z0-9_+-]*)[ \t]*\r?\n(.*)$", t, flags=re.S)
    if m_offen:
        return m_offen.group(2).strip()
    # Kein Fence: ab erster Funktions- oder Klassendefinition bzw. komplett
    m_def = re.search(r"(?m)^(?:from\s+\w+|import\s+\w+|class\s+\w+|def\s+\w+|float[234]?\s+\w+\s*\()", t)
    if m_def:
        return t[m_def.start():].strip()
    return t


def _extrahiere_json(antwort: str) -> dict[str, Any] | None:
    """Findet das letzte (oder einzige) gültige JSON-Objekt in einer Antwort."""
    t = _sicher_text(antwort)
    if not t.strip():
        return None
    # Zuerst JSON-Codeblöcke prüfen
    for _, inhalt in reversed(re.findall(r"```(json|JSON)?[ \t]*\r?\n(.*?)```", t, flags=re.S)):
        try:
            obj = json.loads(inhalt.strip())
            if isinstance(obj, dict):
                return obj
        except Exception:
            pass
    # Direktversuch
    try:
        obj = json.loads(t.strip())
        if isinstance(obj, dict):
            return obj
    except Exception:
        pass
    # Balancierte geschweifte Klammern von hinten suchen
    kandidaten: list[str] = []
    tiefe = 0
    start = -1
    in_str = False
    esc = False
    for idx, ch in enumerate(t):
        if in_str:
            if esc:
                esc = False
            elif ch == "\\":
                esc = True
            elif ch == '"':
                in_str = False
            continue
        if ch == '"':
            in_str = True
        elif ch == "{":
            if tiefe == 0:
                start = idx
            tiefe += 1
        elif ch == "}" and tiefe > 0:
            tiefe -= 1
            if tiefe == 0 and start >= 0:
                kandidaten.append(t[start:idx + 1])
                start = -1
    for kand in reversed(kandidaten):
        try:
            obj = json.loads(kand)
            if isinstance(obj, dict):
                return obj
        except Exception:
            continue
    return None


def _nummeriere(zeilen: list[str]) -> str:
    breite = len(str(len(zeilen)))
    return "\n".join(f"{i:>{breite}}: {z}" for i, z in enumerate(zeilen, 1))


def _verpacke_eingaben(faelle: list[tuple[Any, ...]]) -> list[tuple[dict[str, Any]]]:
    """Verpackt Eingaben so, dass rahmen.fuehre sowohl fn(*e) als auch fn(e) und JSON-Roundtrip verträgt."""
    return [({"__args__": list(args)},) for args in faelle]


def _adapter_code(ziel_name: str) -> str:
    return (
        "\n\ndef zz_aufruf_adapter(*_args):\n"
        "    _x = _args[0] if len(_args) == 1 else _args\n"
        "    while isinstance(_x, (tuple, list)) and len(_x) == 1 and isinstance(_x[0], (tuple, list, dict)):\n"
        "        _x = _x[0]\n"
        "    try:\n"
        "        if isinstance(_x, dict) and '__args__' in _x:\n"
        f"            return {{'ok': True, 'wert': {ziel_name}(*_x['__args__'])}}\n"
        f"        return {{'ok': True, 'wert': {ziel_name}(*_x) if isinstance(_x, tuple) else {ziel_name}(_x)}}\n"
        "    except Exception as _exc:\n"
        "        return {'ok': False, 'fehler': repr(_exc)[:160]}\n"
    )


def _fuehre_sicher(rahmen: Any, code: str, ziel_name: str, faelle: list[tuple[Any, ...]], zeit: int = 10) -> tuple[bool, Any]:
    """Ruft rahmen.fuehre sicher auf und liefert (ok, ergebnisliste_oder_fehlertext)."""
    if not code or not code.strip():
        return False, "Kein Programmtext gefunden."
    if rahmen is None or not hasattr(rahmen, "fuehre"):
        return False, "Ausführungsrahmen fehlt."
    voll = code + _adapter_code(ziel_name)
    eingaben = _verpacke_eingaben(faelle)
    try:
        res = rahmen.fuehre(voll, "zz_aufruf_adapter", eingaben, zeit=zeit)
    except Exception as exc:
        return False, f"Rahmenfehler: {type(exc).__name__}: {exc}"
    if isinstance(res, str):
        return False, res
    if not isinstance(res, list) or len(res) != len(faelle):
        return False, f"Unerwartete Rückgabe vom Rahmen: {type(res).__name__}"
    return True, res


def _gleich_wert(a: Any, b: Any, tol: float = 1e-6) -> bool:
    if isinstance(a, bool) or isinstance(b, bool):
        return type(a) is type(b) and a == b
    if isinstance(a, (int, float)) and isinstance(b, (int, float)):
        if math.isnan(a) or math.isnan(b) or math.isinf(a) or math.isinf(b):
            return False
        return abs(float(a) - float(b)) <= tol * max(1.0, abs(float(b)))
    if isinstance(a, (list, tuple)) and isinstance(b, (list, tuple)):
        if len(a) != len(b):
            return False
        return all(_gleich_wert(x, y, tol) for x, y in zip(a, b))
    if isinstance(a, dict) and isinstance(b, dict):
        if set(a.keys()) != set(b.keys()):
            return False
        return all(_gleich_wert(a[k], b[k], tol) for k in a)
    return a == b


class _BasisAufgabe:
    """Basisklasse mit einheitlicher Schnittstelle (Klassen- und Instanzaufruf möglich)."""
    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        raise NotImplementedError

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        raise NotImplementedError

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        raise NotImplementedError

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        raise NotImplementedError


# ---------------------------------------------------------------------------
# Sicherer HLSL-Mini-Evaluator + Kosten-Zähler (kein eval/exec!)
# ---------------------------------------------------------------------------

class _HlslFehler(Exception):
    pass


_HLSL_TYPEN = {"float", "float2", "float3", "float4", "half", "half2", "half3", "half4", "int", "bool"}
_HLSL_TOKEN_RE = re.compile(
    r"\s*(?:"
    r"(?P<NUM>(?:\d+\.\d*|\.\d+|\d+)(?:[eE][+-]?\d+)?[fFhHuU]?)"
    r"|(?P<ID>[A-Za-z_]\w*)"
    r"|(?P<OP>\+\+|--|\+=|-=|\*=|/=|<=|>=|==|!=|&&|\|\||[+\-*/%<>?:=(),;{}\[\].!])"
    r")"
)
_SWIZZLE_MAP = {"x": 0, "y": 1, "z": 2, "w": 3, "r": 0, "g": 1, "b": 2, "a": 3}


def _hlsl_entferne_kommentare(src: str) -> str:
    src = re.sub(r"/\*.*?\*/", " ", src, flags=re.S)
    src = re.sub(r"//[^\n]*", "", src)
    return src


def _hlsl_tokenize(src: str) -> list[tuple[str, str]]:
    src = _hlsl_entferne_kommentare(src)
    pos = 0
    out: list[tuple[str, str]] = []
    n = len(src)
    while pos < n:
        if src[pos].isspace():
            pos += 1
            continue
        m = _HLSL_TOKEN_RE.match(src, pos)
        if not m:
            raise _HlslFehler(f"Unbekanntes Zeichen bei Position {pos}: {src[pos:pos+12]!r}")
        kind = m.lastgroup or ""
        val = m.group(kind)
        out.append((kind, val))
        pos = m.end()
    out.append(("EOF", ""))
    return out


def _ist_vek(v: Any) -> bool:
    return isinstance(v, tuple)


def _als_liste(v: Any) -> list[float]:
    if isinstance(v, tuple):
        return [float(c) for c in v]
    return [float(v)]


def _aus_liste(lst: list[float]) -> Any:
    return lst[0] if len(lst) == 1 else tuple(lst)


def _broadcast(a: Any, b: Any) -> tuple[list[float], list[float]]:
    la = _als_liste(a)
    lb = _als_liste(b)
    if len(la) == len(lb):
        return la, lb
    if len(la) == 1:
        return la * len(lb), lb
    if len(lb) == 1:
        return la, lb * len(la)
    raise _HlslFehler(f"Vektorlängen passen nicht: {len(la)} vs {len(lb)}")


def _broadcast3(a: Any, b: Any, c: Any) -> tuple[list[float], list[float], list[float]]:
    la, lb, lc = _als_liste(a), _als_liste(b), _als_liste(c)
    dim = max(len(la), len(lb), len(lc))
    res = []
    for lst in (la, lb, lc):
        if len(lst) == dim:
            res.append(lst)
        elif len(lst) == 1:
            res.append(lst * dim)
        else:
            raise _HlslFehler(f"Vektorlängen passen nicht: {len(lst)} vs {dim}")
    return res[0], res[1], res[2]


def _hlsl_komp_op(a: Any, b: Any, fn) -> Any:
    la, lb = _broadcast(a, b)
    return _aus_liste([fn(x, y) for x, y in zip(la, lb)])


def _hlsl_un_op(a: Any, fn) -> Any:
    return _aus_liste([fn(x) for x in _als_liste(a)])


def _hlsl_pruefe_zahl(v: Any) -> Any:
    for x in _als_liste(v):
        if math.isnan(x) or math.isinf(x):
            raise _HlslFehler("NaN oder Inf entstanden")
    return v


def _hlsl_konstruktor(name: str, args: list[Any]) -> Any:
    dim = 1 if name in ("float", "half", "int", "bool") else int(name[-1])
    flach: list[float] = []
    for a in args:
        flach.extend(_als_liste(a))
    if len(flach) == 1 and dim > 1:
        flach = flach * dim
    if len(flach) != dim:
        raise _HlslFehler(f"Konstruktor {name} erwartet {dim} Werte, erhielt {len(flach)}")
    if name == "int":
        return float(int(flach[0]))
    if name == "bool":
        return 1.0 if flach[0] != 0.0 else 0.0
    return _aus_liste(flach)


def _hlsl_intrinsic(name: str, args: list[Any]) -> tuple[Any, int]:
    """Führt ein HLSL-Intrinsic aus und liefert (Ergebnis, gewichtete Kosten)."""
    if name in _HLSL_TYPEN:
        return _hlsl_konstruktor(name, args), 0
    if name == "abs" and len(args) == 1:
        return _hlsl_un_op(args[0], abs), 1
    if name == "saturate" and len(args) == 1:
        return _hlsl_un_op(args[0], lambda x: 0.0 if x < 0.0 else (1.0 if x > 1.0 else x)), 1
    if name == "floor" and len(args) == 1:
        return _hlsl_un_op(args[0], math.floor), 1
    if name == "ceil" and len(args) == 1:
        return _hlsl_un_op(args[0], math.ceil), 1
    if name == "frac" and len(args) == 1:
        return _hlsl_un_op(args[0], lambda x: x - math.floor(x)), 1
    if name == "sign" and len(args) == 1:
        return _hlsl_un_op(args[0], lambda x: 1.0 if x > 0 else (-1.0 if x < 0 else 0.0)), 1
    if name == "min" and len(args) == 2:
        return _hlsl_komp_op(args[0], args[1], min), 1
    if name == "max" and len(args) == 2:
        return _hlsl_komp_op(args[0], args[1], max), 1
    if name == "step" and len(args) == 2:
        return _hlsl_komp_op(args[0], args[1], lambda e, x: 1.0 if x >= e else 0.0), 1
    if name == "clamp" and len(args) == 3:
        lx, lo, hi = _broadcast3(args[0], args[1], args[2])
        return _aus_liste([min(max(x, a), b) for x, a, b in zip(lx, lo, hi)]), 1
    if name == "lerp" and len(args) == 3:
        la, lb, lt = _broadcast3(args[0], args[1], args[2])
        return _aus_liste([a + (b - a) * t for a, b, t in zip(la, lb, lt)]), 1
    if name in ("mad", "fma") and len(args) == 3:
        la, lb, lc = _broadcast3(args[0], args[1], args[2])
        return _aus_liste([a * b + c for a, b, c in zip(la, lb, lc)]), 1
    if name == "dot" and len(args) == 2:
        la, lb = _broadcast(args[0], args[1])
        return sum(x * y for x, y in zip(la, lb)), 1
    if name == "cross" and len(args) == 2:
        la, lb = _als_liste(args[0]), _als_liste(args[1])
        if len(la) != 3 or len(lb) != 3:
            raise _HlslFehler("cross erfordert float3")
        return (
            la[1] * lb[2] - la[2] * lb[1],
            la[2] * lb[0] - la[0] * lb[2],
            la[0] * lb[1] - la[1] * lb[0],
        ), 2
    if name == "rcp" and len(args) == 1:
        def _rcp(x: float) -> float:
            if x == 0.0:
                raise _HlslFehler("Division durch 0 in rcp")
            return 1.0 / x
        return _hlsl_un_op(args[0], _rcp), 4
    if name == "rsqrt" and len(args) == 1:
        def _rsqrt(x: float) -> float:
            if x <= 0.0:
                raise _HlslFehler("Ungültiger Wert in rsqrt")
            return 1.0 / math.sqrt(x)
        return _hlsl_un_op(args[0], _rsqrt), 5
    if name == "sqrt" and len(args) == 1:
        def _sqrt(x: float) -> float:
            if x < 0.0:
                raise _HlslFehler("Negativer Wert in sqrt")
            return math.sqrt(x)
        return _hlsl_un_op(args[0], _sqrt), 6
    if name == "length" and len(args) == 1:
        la = _als_liste(args[0])
        return math.sqrt(sum(x * x for x in la)), 6
    if name == "distance" and len(args) == 2:
        la, lb = _broadcast(args[0], args[1])
        return math.sqrt(sum((x - y) ** 2 for x, y in zip(la, lb))), 6
    if name == "normalize" and len(args) == 1:
        la = _als_liste(args[0])
        ln = math.sqrt(sum(x * x for x in la))
        if ln == 0.0:
            raise _HlslFehler("normalize auf Nullvektor")
        return _aus_liste([x / ln for x in la]), 6
    if name == "reflect" and len(args) == 2:
        li, ln = _broadcast(args[0], args[1])
        d = sum(a * b for a, b in zip(li, ln))
        return _aus_liste([i - 2.0 * d * n for i, n in zip(li, ln)]), 6
    if name == "smoothstep" and len(args) == 3:
        e0, e1, lx = _broadcast3(args[0], args[1], args[2])
        out = []
        for a, b, x in zip(e0, e1, lx):
            if b == a:
                raise _HlslFehler("smoothstep mit e0 == e1")
            t = max(0.0, min(1.0, (x - a) / (b - a)))
            out.append(t * t * (3.0 - 2.0 * t))
        return _aus_liste(out), 6
    if name in ("sin", "cos", "tan", "asin", "acos", "atan", "exp", "exp2", "log", "log2") and len(args) == 1:
        fn_map = {
            "sin": math.sin,
            "cos": math.cos,
            "tan": math.tan,
            "asin": math.asin,
            "acos": math.acos,
            "atan": math.atan,
            "exp": math.exp,
            "exp2": lambda x: math.pow(2.0, x),
            "log": math.log,
            "log2": math.log2,
        }
        def _safe_tr(x: float) -> float:
            try:
                return fn_map[name](x)
            except (ValueError, OverflowError) as exc:
                raise _HlslFehler(f"{name} Fehler: {exc}")
        return _hlsl_un_op(args[0], _safe_tr), 8
    if name == "atan2" and len(args) == 2:
        return _hlsl_komp_op(args[0], args[1], math.atan2), 8
    if name == "pow" and len(args) == 2:
        def _pow(a: float, b: float) -> float:
            if a < 0.0 and abs(b - round(b)) > 1e-9:
                raise _HlslFehler("pow mit negativer Basis")
            if a == 0.0 and b <= 0.0:
                raise _HlslFehler("pow(0, <=0)")
            try:
                return math.pow(a, b)
            except (ValueError, OverflowError) as exc:
                raise _HlslFehler(f"pow Fehler: {exc}")
        return _hlsl_komp_op(args[0], args[1], _pow), 12
    raise _HlslFehler(f"Unbekannte HLSL-Funktion: {name}({len(args)} Args)")


class _HlslParser:
    """Kleiner rekursiver AST-Parser für HLSL-Ausschnitte."""
    def __init__(self, tokens: list[tuple[str, str]]):
        self.toks = tokens
        self.pos = 0

    def peek(self, off: int = 0) -> tuple[str, str]:
        idx = self.pos + off
        return self.toks[idx] if idx < len(self.toks) else ("EOF", "")

    def take(self, expected_val: str | None = None) -> tuple[str, str]:
        tok = self.peek()
        if expected_val is not None and tok[1] != expected_val:
            raise _HlslFehler(f"Erwartet {expected_val!r}, gefunden {tok[1]!r}")
        self.pos += 1
        return tok

    def parse_program(self, erwartete_params: list[str]) -> tuple[list[str], list[Any]]:
        # Optional: Funktionskopf `float3 name(float3 a, float b) { ... }`
        params = list(erwartete_params)
        if self.peek()[0] == "ID" and self.peek()[1] in _HLSL_TYPEN:
            # Schauen ob Typ Name '(' folgt -> Funktionsdefinition
            if self.peek(1)[0] == "ID" and self.peek(2)[1] == "(":
                self.take()  # Rückgabetyp
                self.take()  # Funktionsname
                self.take("(")
                params = []
                while self.peek()[1] != ")":
                    if self.peek()[1] in ("in", "out", "inout", "const"):
                        self.take()
                    t_tok = self.take()
                    if t_tok[1] not in _HLSL_TYPEN:
                        raise _HlslFehler(f"Ungültiger Parametertyp: {t_tok[1]}")
                    p_tok = self.take()
                    params.append(p_tok[1])
                    if self.peek()[1] == ",":
                        self.take(",")
                self.take(")")
                stmts = self.parse_block()
                return params, stmts
        if self.peek()[1] == "{":
            return params, self.parse_block()
        stmts = []
        while self.peek()[0] != "EOF":
            stmts.append(self.parse_stmt())
        return params, stmts

    def parse_block(self) -> list[Any]:
        self.take("{")
        stmts = []
        while self.peek()[1] != "}":
            if self.peek()[0] == "EOF":
                raise _HlslFehler("Fehlende schließende Klammer '}'")
            stmts.append(self.parse_stmt())
        self.take("}")
        return stmts

    def parse_stmt(self) -> Any:
        tok = self.peek()
        if tok[1] == "{":
            return ("block", self.parse_block())
        if tok[1] == "return":
            self.take("return")
            expr = self.parse_expr()
            self.take(";")
            return ("return", expr)
        if tok[1] == "if":
            self.take("if")
            self.take("(")
            cond = self.parse_expr()
            self.take(")")
            then_s = self.parse_stmt()
            else_s = None
            if self.peek()[1] == "else":
                self.take("else")
                else_s = self.parse_stmt()
            return ("if", cond, then_s, else_s)
        if tok[1] == "for":
            self.take("for")
            self.take("(")
            init = self.parse_decl_or_assign(need_semi=True)
            cond = self.parse_expr()
            self.take(";")
            step = self.parse_decl_or_assign(need_semi=False)
            self.take(")")
            body = self.parse_stmt()
            return ("for", init, cond, step, body)
        if tok[1] == ";":
            self.take(";")
            return ("noop",)
        return self.parse_decl_or_assign(need_semi=True)

    def parse_decl_or_assign(self, need_semi: bool) -> Any:
        if self.peek()[1] == "const":
            self.take("const")
        if self.peek()[0] == "ID" and self.peek()[1] in _HLSL_TYPEN:
            typ = self.take()[1]
            decls = []
            while True:
                name = self.take()[1]
                expr = None
                if self.peek()[1] == "=":
                    self.take("=")
                    expr = self.parse_expr()
                decls.append((typ, name, expr))
                if self.peek()[1] == ",":
                    self.take(",")
                else:
                    break
            if need_semi:
                self.take(";")
            return ("decls", decls)
        # Präfix ++/--
        if self.peek()[1] in ("++", "--"):
            op = self.take()[1]
            name = self.take()[1]
            if need_semi:
                self.take(";")
            return ("inc", name, op)
        # Zuweisung oder Ausdruck
        if self.peek()[0] == "ID":
            if self.peek(1)[1] in ("++", "--"):
                name = self.take()[1]
                op = self.take()[1]
                if need_semi:
                    self.take(";")
                return ("inc", name, op)
            if self.peek(1)[1] in ("=", "+=", "-=", "*=", "/="):
                name = self.take()[1]
                op = self.take()[1]
                expr = self.parse_expr()
                if need_semi:
                    self.take(";")
                return ("assign", name, None, op, expr)
            if self.peek(1)[1] == "." and self.peek(2)[0] == "ID" and self.peek(3)[1] in ("=", "+=", "-=", "*=", "/="):
                name = self.take()[1]
                self.take(".")
                swiz = self.take()[1]
                op = self.take()[1]
                expr = self.parse_expr()
                if need_semi:
                    self.take(";")
                return ("assign", name, swiz, op, expr)
        expr = self.parse_expr()
        if need_semi:
            self.take(";")
        return ("expr", expr)

    def parse_expr(self) -> Any:
        return self.parse_ternary()

    def parse_ternary(self) -> Any:
        c = self.parse_or()
        if self.peek()[1] == "?":
            self.take("?")
            a = self.parse_expr()
            self.take(":")
            b = self.parse_ternary()
            return ("tern", c, a, b)
        return c

    def parse_or(self) -> Any:
        left = self.parse_and()
        while self.peek()[1] == "||":
            op = self.take()[1]
            left = ("bin", op, left, self.parse_and())
        return left

    def parse_and(self) -> Any:
        left = self.parse_cmp()
        while self.peek()[1] == "&&":
            op = self.take()[1]
            left = ("bin", op, left, self.parse_cmp())
        return left

    def parse_cmp(self) -> Any:
        left = self.parse_add()
        while self.peek()[1] in ("<", "<=", ">", ">=", "==", "!="):
            op = self.take()[1]
            left = ("bin", op, left, self.parse_add())
        return left

    def parse_add(self) -> Any:
        left = self.parse_mul()
        while self.peek()[1] in ("+", "-"):
            op = self.take()[1]
            left = ("bin", op, left, self.parse_mul())
        return left

    def parse_mul(self) -> Any:
        left = self.parse_unary()
        while self.peek()[1] in ("*", "/"):
            op = self.take()[1]
            left = ("bin", op, left, self.parse_unary())
        return left

    def parse_unary(self) -> Any:
        if self.peek()[1] in ("-", "+", "!"):
            op = self.take()[1]
            return ("un", op, self.parse_unary())
        return self.parse_postfix()

    def parse_postfix(self) -> Any:
        node = self.parse_primary()
        while self.peek()[1] == ".":
            self.take(".")
            swiz = self.take()[1]
            node = ("swiz", node, swiz)
        return node

    def parse_primary(self) -> Any:
        kind, val = self.peek()
        if kind == "NUM":
            self.take()
            s = val.rstrip("fFhHuU")
            return ("num", float(s))
        if kind == "ID":
            self.take()
            if val == "true":
                return ("num", 1.0)
            if val == "false":
                return ("num", 0.0)
            if self.peek()[1] == "(":
                self.take("(")
                args = []
                while self.peek()[1] != ")":
                    args.append(self.parse_expr())
                    if self.peek()[1] == ",":
                        self.take(",")
                self.take(")")
                return ("call", val, args)
            return ("var", val)
        if val == "(":
            self.take("(")
            e = self.parse_expr()
            self.take(")")
            return e
        raise _HlslFehler(f"Unerwartetes Token im Ausdruck: {val!r}")


class _HlslExec:
    """Führt den HLSL-AST sicher mit Schritt- und Kostenzählung aus."""
    def __init__(self, max_schritte: int = 2500):
        self.kosten = 0
        self.schritte = 0
        self.max_schritte = max_schritte

    def _tick(self, k: int = 0) -> None:
        self.schritte += 1
        self.kosten += k
        if self.schritte > self.max_schritte:
            raise _HlslFehler("Schrittlimit im HLSL-Auswerter überschritten")

    def run_stmts(self, stmts: list[Any], env: dict[str, Any]) -> tuple[bool, Any]:
        for st in stmts:
            ret, val = self.run_stmt(st, env)
            if ret:
                return True, val
        return False, None

    def run_stmt(self, st: Any, env: dict[str, Any]) -> tuple[bool, Any]:
        self._tick()
        tag = st[0]
        if tag == "noop":
            return False, None
        if tag == "block":
            return self.run_stmts(st[1], env)
        if tag == "return":
            return True, _hlsl_pruefe_zahl(self.eval_expr(st[1], env))
        if tag == "expr":
            self.eval_expr(st[1], env)
            return False, None
        if tag == "decls":
            for typ, name, expr in st[1]:
                if expr is None:
                    dim = 1 if typ in ("float", "half", "int", "bool") else int(typ[-1])
                    env[name] = 0.0 if dim == 1 else tuple([0.0] * dim)
                else:
                    val = self.eval_expr(expr, env)
                    if typ in ("float2", "float3", "float4", "half2", "half3", "half4") and not _ist_vek(val):
                        val = tuple([float(val)] * int(typ[-1]))
                    elif typ == "int":
                        val = float(int(val))
                    env[name] = _hlsl_pruefe_zahl(val)
            return False, None
        if tag == "inc":
            _, name, op = st
            if name not in env:
                raise _HlslFehler(f"Unbekannte Variable {name}")
            delta = 1.0 if op == "++" else -1.0
            env[name] = float(env[name]) + delta
            self._tick(1)
            return False, None
        if tag == "assign":
            _, name, swiz, op, expr = st
            if name not in env:
                raise _HlslFehler(f"Unbekannte Variable {name}")
            rhs = self.eval_expr(expr, env)
            if swiz is None:
                if op == "=":
                    env[name] = _hlsl_pruefe_zahl(rhs)
                else:
                    env[name] = self._apply_op(op[0], env[name], rhs)
            else:
                base = list(_als_liste(env[name]))
                idxs = [_SWIZZLE_MAP[c] for c in swiz if c in _SWIZZLE_MAP]
                if len(idxs) != len(swiz) or any(i >= len(base) for i in idxs):
                    raise _HlslFehler(f"Ungültiges Swizzle .{swiz}")
                rl = _als_liste(rhs)
                if len(rl) == 1:
                    rl = rl * len(idxs)
                if len(rl) != len(idxs):
                    raise _HlslFehler("Swizzle-Zuweisung passt nicht")
                for i, v in zip(idxs, rl):
                    if op == "=":
                        base[i] = v
                    else:
                        base[i] = float(self._apply_op(op[0], base[i], v))
                env[name] = _hlsl_pruefe_zahl(_aus_liste(base))
            return False, None
        if tag == "if":
            _, cond, then_s, else_s = st
            cval = self.eval_expr(cond, env)
            self._tick(3)
            if float(_als_liste(cval)[0]) != 0.0:
                return self.run_stmt(then_s, env)
            if else_s is not None:
                return self.run_stmt(else_s, env)
            return False, None
        if tag == "for":
            _, init, cond, step, body = st
            self.run_stmt(init, env)
            it = 0
            while True:
                cval = self.eval_expr(cond, env)
                if float(_als_liste(cval)[0]) == 0.0:
                    break
                it += 1
                if it > 64:
                    raise _HlslFehler("Schleife überschreitet 64 Durchläufe")
                ret, val = self.run_stmt(body, env)
                if ret:
                    return True, val
                self.run_stmt(step, env)
            return False, None
        raise _HlslFehler(f"Unbekannte Anweisung: {tag}")

    def _apply_op(self, op: str, a: Any, b: Any) -> Any:
        if op == "+":
            self._tick(1)
            return _hlsl_komp_op(a, b, lambda x, y: x + y)
        if op == "-":
            self._tick(1)
            return _hlsl_komp_op(a, b, lambda x, y: x - y)
        if op == "*":
            self._tick(1)
            return _hlsl_komp_op(a, b, lambda x, y: x * y)
        if op == "/":
            self._tick(4)
            def _div(x: float, y: float) -> float:
                if y == 0.0:
                    raise _HlslFehler("Division durch 0")
                return x / y
            return _hlsl_komp_op(a, b, _div)
        if op == "<":
            self._tick(1)
            return _hlsl_komp_op(a, b, lambda x, y: 1.0 if x < y else 0.0)
        if op == "<=":
            self._tick(1)
            return _hlsl_komp_op(a, b, lambda x, y: 1.0 if x <= y else 0.0)
        if op == ">":
            self._tick(1)
            return _hlsl_komp_op(a, b, lambda x, y: 1.0 if x > y else 0.0)
        if op == ">=":
            self._tick(1)
            return _hlsl_komp_op(a, b, lambda x, y: 1.0 if x >= y else 0.0)
        if op == "==":
            self._tick(1)
            return _hlsl_komp_op(a, b, lambda x, y: 1.0 if x == y else 0.0)
        if op == "!=":
            self._tick(1)
            return _hlsl_komp_op(a, b, lambda x, y: 1.0 if x != y else 0.0)
        if op == "&&":
            self._tick(1)
            return 1.0 if (float(_als_liste(a)[0]) != 0.0 and float(_als_liste(b)[0]) != 0.0) else 0.0
        if op == "||":
            self._tick(1)
            return 1.0 if (float(_als_liste(a)[0]) != 0.0 or float(_als_liste(b)[0]) != 0.0) else 0.0
        raise _HlslFehler(f"Unbekannter Operator {op}")

    def eval_expr(self, node: Any, env: dict[str, Any]) -> Any:
        tag = node[0]
        if tag == "num":
            return node[1]
        if tag == "var":
            if node[1] not in env:
                raise _HlslFehler(f"Unbekannte Variable: {node[1]}")
            return env[node[1]]
        if tag == "un":
            _, op, sub = node
            v = self.eval_expr(sub, env)
            if op == "-":
                self._tick(1)
                return _hlsl_un_op(v, lambda x: -x)
            if op == "+":
                return v
            if op == "!":
                self._tick(1)
                return _hlsl_un_op(v, lambda x: 0.0 if x != 0.0 else 1.0)
            raise _HlslFehler(f"Unbekannter unärer Operator {op}")
        if tag == "bin":
            _, op, l, r = node
            lv = self.eval_expr(l, env)
            rv = self.eval_expr(r, env)
            return _hlsl_pruefe_zahl(self._apply_op(op, lv, rv))
        if tag == "tern":
            _, c, a, b = node
            cv = self.eval_expr(c, env)
            self._tick(1)
            if float(_als_liste(cv)[0]) != 0.0:
                return _hlsl_pruefe_zahl(self.eval_expr(a, env))
            return _hlsl_pruefe_zahl(self.eval_expr(b, env))
        if tag == "swiz":
            _, sub, swiz = node
            v = _als_liste(self.eval_expr(sub, env))
            idxs = [_SWIZZLE_MAP.get(c, -1) for c in swiz]
            if any(i < 0 or i >= len(v) for i in idxs):
                raise _HlslFehler(f"Ungültiges Swizzle .{swiz}")
            return _aus_liste([v[i] for i in idxs])
        if tag == "call":
            _, name, args = node
            vals = [self.eval_expr(a, env) for a in args]
            res, k = _hlsl_intrinsic(name, vals)
            self._tick(k)
            return _hlsl_pruefe_zahl(res)
        raise _HlslFehler(f"Unbekannter Ausdrucksknoten: {tag}")


def _hlsl_werte_aus(code: str, params: list[str], testpunkte: list[dict[str, Any]]) -> tuple[bool, Any, float]:
    """Parst HLSL-Code und wertet ihn auf allen Testpunkten aus.
    Liefert (ok, werte_liste_oder_fehler, mittlere_kosten).
    """
    try:
        toks = _hlsl_tokenize(code)
        p_names, stmts = _HlslParser(toks).parse_program(params)
        if len(p_names) != len(params):
            return False, f"Parameterzahl passt nicht: erwartet {len(params)}, erhalten {len(p_names)}", 0.0
    except _HlslFehler as exc:
        return False, str(exc), 0.0
    ergebnisse = []
    kosten_sum = 0.0
    for tp in testpunkte:
        env = {pn: tp[orig] for pn, orig in zip(p_names, params)}
        ex = _HlslExec()
        try:
            ret, val = ex.run_stmts(stmts, env)
        except _HlslFehler as exc:
            return False, str(exc), 0.0
        if not ret:
            return False, "Fehlendes return im HLSL-Code", 0.0
        ergebnisse.append(val)
        kosten_sum += ex.kosten
    return True, ergebnisse, kosten_sum / max(1, len(testpunkte))


# ---------------------------------------------------------------------------
# 1. programm_klein — Kleine Programme schreiben
# ---------------------------------------------------------------------------

class AufgabeProgrammKlein(_BasisAufgabe):
    """Kleine Python-Funktionen mit klarer Spezifikation und Randfällen."""

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("programm_klein", stufe, saat)
        if stufe == 1:
            return cls._s1(rng)
        if stufe == 2:
            return cls._s2(rng)
        if stufe == 3:
            return cls._s3(rng)
        if stufe == 4:
            return cls._s4(rng)
        raise ValueError(f"Ungültige Stufe: {stufe}")

    @classmethod
    def _s1(cls, rng: random.Random) -> dict[str, Any]:
        fn_name = rng.choice(["bereinige_werte", "filter_messung", "bewerte_reihe", "aggregiere_sensor"])
        lo = rng.randint(-15, 10)
        hi = lo + rng.randint(25, 65)
        gewicht = rng.randint(2, 5)
        bonus = rng.randint(1, 9)
        modus = rng.choice(["summe_gewichtet", "mittel_gerundet", "anzahl_ueber_schwelle"])
        schwelle = lo + (hi - lo) // 2

        def ref(eintraege: list[dict[str, Any]]) -> int:
            gueltig = [int(e["wert"]) for e in eintraege if e.get("aktiv", False) and lo <= int(e["wert"]) <= hi]
            if not gueltig:
                return 0
            if modus == "summe_gewichtet":
                return sum(gueltig) * gewicht + bonus
            if modus == "mittel_gerundet":
                return (sum(gueltig) * 2 + len(gueltig)) // (2 * len(gueltig)) if sum(gueltig) >= 0 else -((-sum(gueltig) * 2 + len(gueltig)) // (2 * len(gueltig)))
            return sum(1 for v in gueltig if v > schwelle) * gewicht + len(gueltig)

        if modus == "summe_gewichtet":
            regel = f"Summiere alle gültigen Werte, multipliziere mit {gewicht} und addiere {bonus}. Sind keine gültigen Werte vorhanden, gib 0 zurück."
            gut_body = (
                f"def {fn_name}(eintraege):\n"
                f"    g = [int(e['wert']) for e in eintraege if e.get('aktiv', False) and {lo} <= int(e['wert']) <= {hi}]\n"
                f"    if not g:\n"
                f"        return 0\n"
                f"    return sum(g) * {gewicht} + {bonus}\n"
            )
            bad1 = (
                f"def {fn_name}(eintraege):\n"
                f"    g = [int(e['wert']) for e in eintraege if e.get('aktiv', False) and {lo} < int(e['wert']) < {hi}]\n"
                f"    return sum(g) * {gewicht} + {bonus}\n"
            )
            bad2 = (
                f"def {fn_name}(eintraege):\n"
                f"    g = [int(e['wert']) for e in eintraege if {lo} <= int(e['wert']) <= {hi}]\n"
                f"    return (sum(g) + {bonus}) * {gewicht} if g else 0\n"
            )
        elif modus == "mittel_gerundet":
            regel = (
                "Berechne den Durchschnitt der gültigen Werte als ganze Zahl (kaufmännisch auf ganze Zahlen gerundet: "
                "bei >= 0 gilt (2*Summe + Anzahl) // (2*Anzahl), bei < 0 symmetrisch von 0 weg). "
                "Sind keine gültigen Werte vorhanden, gib 0 zurück."
            )
            gut_body = (
                f"def {fn_name}(eintraege):\n"
                f"    g = [int(e['wert']) for e in eintraege if e.get('aktiv', False) and {lo} <= int(e['wert']) <= {hi}]\n"
                f"    if not g:\n"
                f"        return 0\n"
                f"    s, n = sum(g), len(g)\n"
                f"    return (2 * s + n) // (2 * n) if s >= 0 else -((-2 * s + n) // (2 * n))\n"
            )
            bad1 = (
                f"def {fn_name}(eintraege):\n"
                f"    g = [int(e['wert']) for e in eintraege if e.get('aktiv', False) and {lo} < int(e['wert']) < {hi}]\n"
                f"    return sum(g) // len(g)\n"
            )
            bad2 = (
                f"def {fn_name}(eintraege):\n"
                f"    g = [int(e['wert']) for e in eintraege if {lo} <= int(e['wert']) <= {hi}]\n"
                f"    return int(sum(g) / len(g)) if g else 0\n"
            )
        else:
            regel = (
                f"Zähle, wie viele gültige Werte strikt größer als {schwelle} sind, multipliziere diese Anzahl mit {gewicht} "
                f"und addiere die Gesamtanzahl der gültigen Werte. Ohne gültige Werte gib 0 zurück."
            )
            gut_body = (
                f"def {fn_name}(eintraege):\n"
                f"    g = [int(e['wert']) for e in eintraege if e.get('aktiv', False) and {lo} <= int(e['wert']) <= {hi}]\n"
                f"    if not g:\n"
                f"        return 0\n"
                f"    return sum(1 for v in g if v > {schwelle}) * {gewicht} + len(g)\n"
            )
            bad1 = (
                f"def {fn_name}(eintraege):\n"
                f"    g = [int(e['wert']) for e in eintraege if e.get('aktiv', False) and {lo} <= int(e['wert']) <= {hi}]\n"
                f"    return sum(1 for v in g if v >= {schwelle}) * {gewicht}\n"
            )
            bad2 = (
                f"def {fn_name}(eintraege):\n"
                f"    g = [int(e['wert']) for e in eintraege if {lo} <= int(e['wert']) <= {hi}]\n"
                f"    return sum(1 for v in g if v > {schwelle}) * {gewicht} + len(g) if g else 0\n"
            )

        bad3 = f"def {fn_name}(eintraege):\n    return {bonus}\n"
        faelle_in = [
            [],
            [{"wert": lo, "aktiv": True}, {"wert": hi, "aktiv": True}],
            [{"wert": lo - 1, "aktiv": True}, {"wert": hi + 1, "aktiv": True}],
            [{"wert": schwelle, "aktiv": True}, {"wert": schwelle + 1, "aktiv": False}],
            [{"wert": lo, "aktiv": False}, {"wert": hi, "aktiv": False}],
            [{"wert": lo + 1, "aktiv": True}, {"wert": schwelle, "aktiv": True}, {"wert": schwelle + 1, "aktiv": True}],
            [{"wert": lo, "aktiv": True}, {"wert": lo + 3, "aktiv": True}, {"wert": hi, "aktiv": True}, {"wert": hi - 2, "aktiv": False}],
            [{"wert": schwelle - 1, "aktiv": True}, {"wert": schwelle + 2, "aktiv": True}, {"wert": schwelle + 3, "aktiv": True}],
            [{"wert": lo}, {"wert": hi, "aktiv": True}],
            [{"wert": rng.randint(lo, hi), "aktiv": True} for _ in range(7)],
            [{"wert": rng.randint(lo - 10, hi + 10), "aktiv": rng.choice([True, False])} for _ in range(10)],
            [{"wert": lo, "aktiv": True}, {"wert": lo + 1, "aktiv": True}],
        ]
        tests = [((f,), ref(f)) for f in faelle_in]
        text = (
            f"Schreibe eine Python-Funktion `{fn_name}(eintraege)` (nur Standardbibliothek).\n"
            f"Eingabe: `eintraege` ist eine Liste von Wörterbüchern mit den Schlüsseln `'wert'` (int) und optional `'aktiv'` (bool, Standard `False`).\n"
            f"Gültig ist ein Eintrag genau dann, wenn `aktiv` wahr ist und `{lo} <= wert <= {hi}` gilt.\n"
            f"Regel: {regel}\n"
            "Antworte mit einem Python-Codeblock."
        )
        return dict(
            text=text,
            loesung=dict(fn=fn_name, tests=tests, gut=gut_body, schlecht=[bad1, bad2, bad3]),
            bilder=[],
        )

    @classmethod
    def _s2(cls, rng: random.Random) -> dict[str, Any]:
        variante = rng.choice(["intervalle", "tarif"])
        if variante == "intervalle":
            fn_name = rng.choice(["verdichte_intervalle", "fasse_zeitfenster", "buendle_abschnitte"])
            gap = rng.randint(1, 5)
            min_len = rng.randint(3, 9)

            def ref(intervalle: list[tuple[int, int]]) -> dict[str, Any]:
                sauber = sorted((int(a), int(b)) for a, b in intervalle if int(b) > int(a))
                if not sauber:
                    return {"bloecke": [], "gesamt": 0}
                merged: list[list[int]] = [[sauber[0][0], sauber[0][1]]]
                for a, b in sauber[1:]:
                    if a <= merged[-1][1] + gap:
                        if b > merged[-1][1]:
                            merged[-1][1] = b
                    else:
                        merged.append([a, b])
                gefiltert = [[a, b] for a, b in merged if (b - a) >= min_len]
                return {"bloecke": gefiltert, "gesamt": sum(b - a for a, b in gefiltert)}

            gut_body = (
                f"def {fn_name}(intervalle):\n"
                "    sauber = sorted((int(a), int(b)) for a, b in intervalle if int(b) > int(a))\n"
                "    if not sauber:\n"
                "        return {'bloecke': [], 'gesamt': 0}\n"
                "    m = [[sauber[0][0], sauber[0][1]]]\n"
                "    for a, b in sauber[1:]:\n"
                f"        if a <= m[-1][1] + {gap}:\n"
                "            if b > m[-1][1]:\n"
                "                m[-1][1] = b\n"
                "        else:\n"
                "            m.append([a, b])\n"
                f"    g = [[a, b] for a, b in m if (b - a) >= {min_len}]\n"
                "    return {'bloecke': g, 'gesamt': sum(b - a for a, b in g)}\n"
            )
            bad1 = gut_body.replace(f"a <= m[-1][1] + {gap}", f"a < m[-1][1] + {gap}").replace(f"(b - a) >= {min_len}", f"(b - a) > {min_len}")
            bad2 = (
                f"def {fn_name}(intervalle):\n"
                f"    sauber = [(int(a), int(b)) for a, b in intervalle if (int(b) - int(a)) >= {min_len}]\n"
                "    sauber.sort()\n"
                "    if not sauber:\n"
                "        return {'bloecke': [], 'gesamt': 0}\n"
                "    m = [[sauber[0][0], sauber[0][1]]]\n"
                "    for a, b in sauber[1:]:\n"
                f"        if a <= m[-1][1] + {gap}:\n"
                "            m[-1][1] = max(m[-1][1], b)\n"
                "        else:\n"
                "            m.append([a, b])\n"
                "    return {'bloecke': m, 'gesamt': sum(b - a for a, b in m)}\n"
            )
            bad3 = (
                f"def {fn_name}(intervalle):\n"
                "    sauber = sorted([int(a), int(b)] for a, b in intervalle if int(b) > int(a))\n"
                "    return {'bloecke': sauber, 'gesamt': sum(b - a for a, b in sauber)}\n"
            )
            faelle_in = [
                [],
                [(5, 5), (8, 3)],
                [(10, 10 + min_len)],
                [(10, 10 + min_len - 1)],
                [(20, 22), (22 + gap, 22 + gap + min_len)],
                [(20, 22), (22 + gap + 1, 22 + gap + 2)],
                [(0, 20), (3, 7), (15, 18)],
                [(-10, -8), (-8 + gap, -8 + gap + min_len - 1), (5, 5 + min_len)],
                [(30, 32), (10, 12), (12 + gap, 12 + gap + min_len - 1), (12 + gap + min_len - 1 + gap, 12 + gap + min_len + gap + 2)],
                [(0, 2), (2, 4), (4, 4 + min_len)],
                [(100, 101), (101 + gap, 102 + gap), (102 + 2 * gap, 102 + 2 * gap + min_len)],
                [(rng.randint(-20, 40), rng.randint(-20, 50)) for _ in range(12)],
                [(rng.randint(0, 30), rng.randint(0, 35)) for _ in range(15)],
            ]
            tests = [((f,), ref(f)) for f in faelle_in]
            text = (
                f"Schreibe eine Python-Funktion `{fn_name}(intervalle)` (nur Standardbibliothek).\n"
                "Eingabe: `intervalle` ist eine Liste von Paaren `(start, ende)` aus ganzen Zahlen.\n"
                "Regeln (in genau dieser Reihenfolge):\n"
                "1. Verwirf ungültige Einträge mit `ende <= start`.\n"
                f"2. Sortiere aufsteigend und verschmelze zwei Intervalle, sobald der Abstand höchstens `{gap}` beträgt (`naechster_start <= aktuelles_ende + {gap}`).\n"
                f"3. Behalte nach dem Verschmelzen nur Blöcke mit Länge `ende - start >= {min_len}`.\n"
                "4. Gib `{'bloecke': [[s, e], ...], 'gesamt': Summe_der_Laengen}` zurück.\n"
                "Antworte mit einem Python-Codeblock."
            )
            return dict(text=text, loesung=dict(fn=fn_name, tests=tests, gut=gut_body, schlecht=[bad1, bad2, bad3]), bilder=[])

        # Variante B: Gestaffelte Abrechnung mit Freibetrag, 2 Zonen, Deckel und Mengenrabatt
        fn_name = rng.choice(["berechne_tarif", "abrechnung_einheiten", "ermittle_entgelt"])
        frei = rng.randint(5, 15)
        grenze = frei + rng.randint(15, 35)
        p1 = rng.randint(3, 7)
        p2 = p1 + rng.randint(2, 5)
        rabatt_ab = grenze + rng.randint(10, 30)
        rabatt_pct = rng.choice([10, 15, 20])
        deckel = (grenze - frei) * p1 + (rabatt_ab - grenze + 25) * p2

        def ref_t(mengen: list[int]) -> int:
            gesamt_m = sum(m for m in mengen if m > 0)
            if gesamt_m <= frei:
                return 0
            z1 = min(gesamt_m, grenze) - frei
            z2 = max(0, gesamt_m - grenze)
            roh = z1 * p1 + z2 * p2
            if gesamt_m >= rabatt_ab:
                roh = (roh * (100 - rabatt_pct)) // 100
            return min(roh, deckel)

        gut_body = (
            f"def {fn_name}(mengen):\n"
            "    m = sum(x for x in mengen if x > 0)\n"
            f"    if m <= {frei}:\n"
            "        return 0\n"
            f"    z1 = min(m, {grenze}) - {frei}\n"
            f"    z2 = max(0, m - {grenze})\n"
            f"    roh = z1 * {p1} + z2 * {p2}\n"
            f"    if m >= {rabatt_ab}:\n"
            f"        roh = (roh * {100 - rabatt_pct}) // 100\n"
            f"    return min(roh, {deckel})\n"
        )
        bad1 = (
            f"def {fn_name}(mengen):\n"
            "    m = sum(mengen)\n"
            f"    roh = max(0, m - {frei}) * {p1}\n"
            f"    return min(roh, {deckel})\n"
        )
        bad2 = (
            f"def {fn_name}(mengen):\n"
            "    m = sum(x for x in mengen if x > 0)\n"
            f"    if m <= {frei}:\n"
            "        return 0\n"
            f"    roh = (min(m, {grenze}) - {frei}) * {p1} + max(0, m - {grenze}) * {p2}\n"
            f"    roh = min(roh, {deckel})\n"
            f"    if m > {rabatt_ab}:\n"
            f"        roh = (roh * {100 - rabatt_pct}) // 100\n"
            "    return roh\n"
        )
        bad3 = (
            f"def {fn_name}(mengen):\n"
            f"    m = sum(x for x in mengen if x > 0)\n"
            f"    return min(m * {p2}, {deckel})\n"
        )
        faelle_in = [
            [],
            [-5, 0, -2],
            [frei],
            [frei + 1],
            [grenze],
            [grenze + 1],
            [rabatt_ab - 1],
            [rabatt_ab],
            [rabatt_ab + 10, -5],
            [10, 20, rabatt_ab],
            [rabatt_ab + 200],
            [rabatt_ab + 500],
            [frei // 2, frei, grenze - frei, 5],
        ]
        tests = [((f,), ref_t(f)) for f in faelle_in]
        text = (
            f"Schreibe eine Python-Funktion `{fn_name}(mengen)` (nur Standardbibliothek).\n"
            "Eingabe: `mengen` ist eine Liste ganzer Zahlen. Nicht-positive Einträge (`<= 0`) werden ignoriert; die übrigen werden zu `M` summiert.\n"
            "Regeln:\n"
            f"1. Die ersten `{frei}` Einheiten sind frei (`M <= {frei}` → 0).\n"
            f"2. Einheiten über `{frei}` bis einschließlich `{grenze}` kosten `{p1}` je Einheit.\n"
            f"3. Einheiten über `{grenze}` kosten `{p2}` je Einheit.\n"
            f"4. Ab einschließlich `{rabatt_ab}` Gesamteinheiten gibt es `{rabatt_pct} %` Rabatt auf den Rohbetrag per Ganzzahldivision: `(roh * {100 - rabatt_pct}) // 100`.\n"
            f"5. Erst NACH einem eventuellen Rabatt wird der Betrag nach oben auf `{deckel}` gedeckelt.\n"
            "Antworte mit einem Python-Codeblock."
        )
        return dict(text=text, loesung=dict(fn=fn_name, tests=tests, gut=gut_body, schlecht=[bad1, bad2, bad3]), bilder=[])

    @classmethod
    def _s3(cls, rng: random.Random) -> dict[str, Any]:
        variante = rng.choice(["kapazitaet", "pfadwechsel"])
        if variante == "kapazitaet":
            fn_name = rng.choice(["plane_auftraege", "verteile_kapazitaet", "belege_ressource", "buche_slots", "zuteilen_last"])
            kap = rng.randint(6, 20)

            def ref(auftraege: list[dict[str, Any]]) -> dict[str, Any]:
                # Sortierreihenfolge: höchste Priorität zuerst, dann frühester Start, dann kleinste id
                geordnet = sorted(auftraege, key=lambda a: (-int(a["prio"]), int(a["start"]), str(a["id"])))
                last: dict[int, int] = {}
                angenommen: list[str] = []
                abgelehnt = 0
                for a in geordnet:
                    s, d, b = int(a["start"]), int(a["dauer"]), int(a["bedarf"])
                    if d <= 0 or b <= 0 or b > kap:
                        abgelehnt += 1
                        continue
                    if all(last.get(t, 0) + b <= kap for t in range(s, s + d)):
                        for t in range(s, s + d):
                            last[t] = last.get(t, 0) + b
                        angenommen.append(str(a["id"]))
                    else:
                        abgelehnt += 1
                angenommen.sort()
                spitze = max(last.values(), default=0)
                return {"angenommen": angenommen, "abgelehnt": abgelehnt, "spitze": spitze}

            gut_body = (
                f"def {fn_name}(auftraege):\n"
                f"    kap = {kap}\n"
                "    geordnet = sorted(auftraege, key=lambda a: (-int(a['prio']), int(a['start']), str(a['id'])))\n"
                "    last = {}\n"
                "    angenommen = []\n"
                "    abgelehnt = 0\n"
                "    for a in geordnet:\n"
                "        s, d, b = int(a['start']), int(a['dauer']), int(a['bedarf'])\n"
                "        if d <= 0 or b <= 0 or b > kap:\n"
                "            abgelehnt += 1\n"
                "            continue\n"
                "        if all(last.get(t, 0) + b <= kap for t in range(s, s + d)):\n"
                "            for t in range(s, s + d):\n"
                "                last[t] = last.get(t, 0) + b\n"
                "            angenommen.append(str(a['id']))\n"
                "        else:\n"
                "            abgelehnt += 1\n"
                "    angenommen.sort()\n"
                "    return {'angenommen': angenommen, 'abgelehnt': abgelehnt, 'spitze': max(last.values(), default=0)}\n"
            )
            # Falsch 1: inklusives Ende range(s, s + d + 1) (Off-by-one!)
            bad1 = gut_body.replace("range(s, s + d)", "range(s, s + d + 1)")
            # Falsch 2: falsche Sortierung (Start vor Priorität)
            bad2 = gut_body.replace("(-int(a['prio']), int(a['start']), str(a['id']))", "(int(a['start']), -int(a['prio']), str(a['id']))")
            # Falsch 3: prüft nur Start-Tick statt gesamter Dauer
            bad3 = gut_body.replace("all(last.get(t, 0) + b <= kap for t in range(s, s + d))", "last.get(s, 0) + b <= kap")

            faelle_in = [
                [],
                [{"id": "A", "start": 0, "dauer": 2, "bedarf": kap, "prio": 1}, {"id": "B", "start": 2, "dauer": 2, "bedarf": kap, "prio": 1}],
                [{"id": "A", "start": 0, "dauer": 3, "bedarf": kap - 2, "prio": 1}, {"id": "B", "start": 1, "dauer": 2, "bedarf": 4, "prio": 5}],
                [{"id": "B", "start": 0, "dauer": 2, "bedarf": kap - 1, "prio": 3}, {"id": "A", "start": 0, "dauer": 2, "bedarf": 2, "prio": 3}],
                [{"id": "X", "start": 0, "dauer": 0, "bedarf": 2, "prio": 9}, {"id": "Y", "start": 1, "dauer": 2, "bedarf": 0, "prio": 9}, {"id": "Z", "start": 1, "dauer": 2, "bedarf": kap + 1, "prio": 9}],
                [
                    {"id": "A1", "start": 0, "dauer": 4, "bedarf": kap - 2, "prio": 2},
                    {"id": "A2", "start": 2, "dauer": 3, "bedarf": 3, "prio": 4},
                    {"id": "A3", "start": 0, "dauer": 2, "bedarf": 2, "prio": 2},
                    {"id": "A4", "start": 4, "dauer": 2, "bedarf": kap - 3, "prio": 1},
                ],
                [
                    {"id": f"J{i}", "start": rng.randint(0, 6), "dauer": rng.randint(1, 4), "bedarf": rng.randint(1, kap), "prio": rng.randint(1, 5)}
                    for i in range(10)
                ],
                [
                    {"id": f"K{i}", "start": rng.randint(0, 4), "dauer": rng.randint(1, 3), "bedarf": rng.randint(2, kap - 1), "prio": rng.randint(1, 3)}
                    for i in range(12)
                ],
                [
                    {"id": "M1", "start": 1, "dauer": 1, "bedarf": kap // 2, "prio": 2},
                    {"id": "M2", "start": 0, "dauer": 3, "bedarf": kap - kap // 2 + 1, "prio": 1},
                    {"id": "M3", "start": 0, "dauer": 1, "bedarf": kap, "prio": 2},
                ],
            ]
            tests = [((f,), ref(f)) for f in faelle_in]
            text = (
                f"Schreibe eine Python-Funktion `{fn_name}(auftraege)` (nur Standardbibliothek).\n"
                f"Eine Ressource hat zu jedem ganzzahligen Zeitschritt die Gesamtkapazität `{kap}`.\n"
                "Jeder Auftrag in `auftraege` ist ein Wörterbuch `{'id': str, 'start': int, 'dauer': int, 'bedarf': int, 'prio': int}`.\n"
                "Regeln:\n"
                "1. Verarbeite die Aufträge gierig in Reihenfolge: höchste `prio` zuerst, bei Gleichstand kleinster `start`, danach lexikographisch kleinste `id`.\n"
                "2. Aufträge mit `dauer <= 0`, `bedarf <= 0` oder `bedarf > Kapazität` werden abgelehnt.\n"
                "3. Ein Auftrag belegt das halboffene Zeitintervall `[start, start + dauer)` (der Zeitschritt `start + dauer` ist bereits wieder frei!).\n"
                f"4. Nimm einen Auftrag genau dann an, wenn in jedem Zeitschritt seines Intervalls `bisherige_Last + bedarf <= {kap}` gilt.\n"
                "5. Rückgabe: `{'angenommen': sorted(ids), 'abgelehnt': int, 'spitze': max_last_ueber_alle_ticks}` (Spitze = 0 wenn nichts angenommen).\n"
                "Antworte mit einem Python-Codeblock."
            )
            return dict(text=text, loesung=dict(fn=fn_name, tests=tests, gut=gut_body, schlecht=[bad1, bad2, bad3]), bilder=[])

        # Variante B: Kürzester Pfad mit Umschaltkosten & max. Kategorie-Wechseln
        fn_name = rng.choice(["kuerzester_pfad_kat", "route_mit_wechsel", "berechne_strecke", "finde_weg_wechsel", "optimiere_pfad"])
        wechsel_kosten = rng.randint(2, 18)
        max_wechsel = rng.randint(1, 3)

        def ref_p(kanten: list[tuple[str, str, int, str]], start: str, ziel: str) -> int:
            import heapq
            if start == ziel:
                return 0
            adj: dict[str, list[tuple[str, int, str]]] = {}
            for u, v, w, k in kanten:
                adj.setdefault(u, []).append((v, int(w), str(k)))
            pq: list[tuple[int, str, str | None, int]] = [(0, start, None, 0)]
            best: dict[tuple[str, str | None, int], int] = {(start, None, 0): 0}
            while pq:
                cost, u, last_k, sw = heapq.heappop(pq)
                if cost > best.get((u, last_k, sw), 10**18):
                    continue
                if u == ziel:
                    return cost
                for v, w, k in adj.get(u, []):
                    nsw = sw + (1 if (last_k is not None and k != last_k) else 0)
                    if nsw > max_wechsel:
                        continue
                    nc = cost + w + (wechsel_kosten if (last_k is not None and k != last_k) else 0)
                    st = (v, k, nsw)
                    if nc < best.get(st, 10**18):
                        best[st] = nc
                        heapq.heappush(pq, (nc, v, k, nsw))
            return -1

        gut_body = (
            "import heapq\n\n"
            f"def {fn_name}(kanten, start, ziel):\n"
            "    if start == ziel:\n"
            "        return 0\n"
            "    adj = {}\n"
            "    for u, v, w, k in kanten:\n"
            "        adj.setdefault(u, []).append((v, int(w), str(k)))\n"
            "    pq = [(0, start, None, 0)]\n"
            "    best = {(start, None, 0): 0}\n"
            "    while pq:\n"
            "        cost, u, lk, sw = heapq.heappop(pq)\n"
            "        if cost > best.get((u, lk, sw), 10**18):\n"
            "            continue\n"
            "        if u == ziel:\n"
            "            return cost\n"
            "        for v, w, k in adj.get(u, []):\n"
            "            nsw = sw + (1 if (lk is not None and k != lk) else 0)\n"
            f"            if nsw > {max_wechsel}:\n"
            "                continue\n"
            f"            nc = cost + w + ({wechsel_kosten} if (lk is not None and k != lk) else 0)\n"
            "            st = (v, k, nsw)\n"
            "            if nc < best.get(st, 10**18):\n"
            "                best[st] = nc\n"
            "                heapq.heappush(pq, (nc, v, k, nsw))\n"
            "    return -1\n"
        )
        # Falsch 1: klassischer Dijkstra ohne Zustand (lk, sw) -> verfehlt Wechselkosten/-limit
        bad1 = (
            "import heapq\n"
            f"def {fn_name}(kanten, start, ziel):\n"
            "    adj = {}\n"
            "    for u, v, w, k in kanten:\n"
            "        adj.setdefault(u, []).append((v, int(w)))\n"
            "    pq = [(0, start)]\n"
            "    best = {start: 0}\n"
            "    while pq:\n"
            "        c, u = heapq.heappop(pq)\n"
            "        if u == ziel: return c\n"
            "        for v, w in adj.get(u, []):\n"
            "            if c + w < best.get(v, 10**18):\n"
            "                best[v] = c + w\n"
            "                heapq.heappush(pq, (c + w, v))\n"
            "    return -1\n"
        )
        # Falsch 2: zählt die erste Kante schon als Wechsel
        bad2 = gut_body.replace("lk is not None and k != lk", "k != lk")
        # Falsch 3: Zustand nur nach Knoten `best[v]` statt `(v, k, nsw)`
        bad3 = gut_body.replace("st = (v, k, nsw)", "st = v").replace("(start, None, 0)", "start").replace("(u, lk, sw)", "u")

        g1 = [("A", "B", 2, "R"), ("B", "C", 2, "B"), ("C", "D", 2, "G"), ("D", "E", 2, "R"), ("A", "E", 25, "R")]
        g2 = [("S", "M", 1, "A"), ("S", "M", 5, "B"), ("M", "X", 2, "B"), ("X", "Z", 2, "C"), ("M", "Z", 10, "A")]
        g3 = [("N0", "N1", 4, "K1"), ("N1", "N2", 3, "K2"), ("N2", "N3", 3, "K1"), ("N3", "N4", 3, "K2"), ("N0", "N2", 9, "K1"), ("N2", "N4", 8, "K1")]
        g4 = [("A", "B", 3, "X"), ("B", "C", 3, "Y"), ("C", "D", 3, "Z"), ("D", "E", 3, "W")]
        g5 = [("P", "Q", 2, "A"), ("Q", "R", 2, "B"), ("R", "S", 2, "A"), ("Q", "S", 7, "A"), ("P", "R", 6, "B"), ("R", "T", 2, "B")]
        # Gezielte Zustandsraum-Falle 1: billiger Weg nach M hat falsche Kategorie und reißt max_wechsel!
        kats = ["B", "C", "D", "E", "F"]
        g6 = [("S", "M", 1, "A"), ("S", "M", 2, "B")]
        prev_n = "M"
        for i in range(max_wechsel + 1):
            nxt = "Z" if i == max_wechsel else f"H{i}"
            g6.append((prev_n, nxt, 1, kats[i]))
            prev_n = nxt
        # Gezielte Zustandsraum-Falle 2: billiger Weg nach M erzwingt teuren Wechsel, teurerer Weg spart wechsel_kosten!
        g7 = [("S", "M", 1, "A"), ("S", "M", 1 + max(1, wechsel_kosten - 1), "B"), ("M", "Z", 1, "B")]
        faelle_in = [
            (g1, "A", "A"),
            (g1, "A", "E"),
            (g1, "A", "C"),
            (g2, "S", "Z"),
            (g3, "N0", "N4"),
            (g4, "A", "E"),
            (g4, "A", "C"),
            (g5, "P", "T"),
            (g6, "S", "Z"),
            (g7, "S", "Z"),
            ([], "A", "B"),
        ]
        tests = [(f, ref_p(*f)) for f in faelle_in]
        text = (
            f"Schreibe eine Python-Funktion `{fn_name}(kanten, start, ziel)` (nur Standardbibliothek).\n"
            "`kanten` ist eine Liste gerichteter Kanten `(von, nach, gewicht, kategorie)` (Strings und positive Ganzzahlen).\n"
            "Regeln:\n"
            "1. Wenn `start == ziel`, gib `0` zurück.\n"
            f"2. Wenn eine Kante eine andere `kategorie` hat als die unmittelbar vorher benutzte Kante, gilt das als 1 Wechsel und kostet zusätzlich `{wechsel_kosten}`.\n"
            "   Die allererste Kante zählt NICHT als Wechsel.\n"
            f"3. Insgesamt sind höchstens `{max_wechsel}` Wechsel erlaubt.\n"
            "4. Gib die kleinstmöglichen Gesamtkosten von `start` nach `ziel` zurück, oder `-1`, falls kein gültiger Pfad existiert.\n"
            "Antworte mit einem Python-Codeblock."
        )
        return dict(text=text, loesung=dict(fn=fn_name, tests=tests, gut=gut_body, schlecht=[bad1, bad2, bad3]), bilder=[])

    @classmethod
    def _s4(cls, rng: random.Random) -> dict[str, Any]:
        fn_name = rng.choice([
            "fuehre_tx_aus", "verarbeite_transaktionen", "simuliere_speicher",
            "transaktions_motor", "kv_ablauf", "speicher_kern", "tx_auswerter", "journal_speicher",
        ])
        sentinel_str = rng.choice(["NULL", "LEER", "NONE", "FEHLT", "NICHT_DA", "N/A"])
        err_str = rng.choice(["ERR", "FEHLER", "UNGUELTIG", "NEIN"])
        prefix = rng.choice(["k", "p", "v", "s", "m", "x"])
        basis_start = rng.randint(1, 9)

        def ref(befehle: list[str]) -> dict[str, Any]:
            # Transaktionaler KV-Speicher mit BEGIN, COMMIT, ROLLBACK, SAVEPOINT, ROLLBACK_TO, SET, DEL, GET, COUNT
            _TOMB = object()
            base: dict[str, int] = {}
            stack: list[tuple[dict[str, Any], list[tuple[str, dict[str, Any]]]]] = []

            def current_view() -> dict[str, int]:
                view = dict(base)
                for deltas, _ in stack:
                    for k, v in deltas.items():
                        if v is _TOMB:
                            view.pop(k, None)
                        else:
                            view[k] = v
                return view

            ausgaben: list[Any] = []
            for roh in befehle:
                teile = roh.strip().split()
                if not teile:
                    continue
                op = teile[0]
                if op == "SET":
                    k, val = teile[1], int(teile[2])
                    if stack:
                        stack[-1][0][k] = val
                    else:
                        base[k] = val
                elif op == "DEL":
                    k = teile[1]
                    if stack:
                        stack[-1][0][k] = _TOMB
                    else:
                        base.pop(k, None)
                elif op == "GET":
                    v = current_view().get(teile[1], sentinel_str)
                    ausgaben.append(v)
                elif op == "COUNT":
                    ziel_v = int(teile[1])
                    ausgaben.append(sum(1 for v in current_view().values() if v == ziel_v))
                elif op == "BEGIN":
                    stack.append(({}, []))
                elif op == "ROLLBACK":
                    if stack:
                        stack.pop()
                    else:
                        ausgaben.append(err_str)
                elif op == "COMMIT":
                    if not stack:
                        ausgaben.append(err_str)
                    else:
                        deltas, _ = stack.pop()
                        if stack:
                            stack[-1][0].update(deltas)
                        else:
                            for k, v in deltas.items():
                                if v is _TOMB:
                                    base.pop(k, None)
                                else:
                                    base[k] = v
                elif op == "SAVEPOINT":
                    if not stack:
                        ausgaben.append(err_str)
                    else:
                        name = teile[1]
                        stack[-1][1].append((name, dict(stack[-1][0])))
                elif op == "ROLLBACK_TO":
                    if not stack:
                        ausgaben.append(err_str)
                    else:
                        name = teile[1]
                        sps = stack[-1][1]
                        idx = -1
                        for i in range(len(sps) - 1, -1, -1):
                            if sps[i][0] == name:
                                idx = i
                                break
                        if idx < 0:
                            ausgaben.append(err_str)
                        else:
                            snap = dict(sps[idx][1])
                            stack[-1] = (snap, sps[: idx + 1])
            return {"ausgaben": ausgaben, "zustand": dict(sorted(current_view().items()))}

        gut_body = (
            f"def {fn_name}(befehle):\n"
            "    _TOMB = object()\n"
            "    base = {}\n"
            "    stack = []\n"
            "    def view():\n"
            "        v = dict(base)\n"
            "        for d, _ in stack:\n"
            "            for k, val in d.items():\n"
            "                if val is _TOMB:\n"
            "                    v.pop(k, None)\n"
            "                else:\n"
            "                    v[k] = val\n"
            "        return v\n"
            "    ausgaben = []\n"
            "    for roh in befehle:\n"
            "        t = roh.strip().split()\n"
            "        if not t:\n"
            "            continue\n"
            "        op = t[0]\n"
            "        if op == 'SET':\n"
            "            if stack: stack[-1][0][t[1]] = int(t[2])\n"
            "            else: base[t[1]] = int(t[2])\n"
            "        elif op == 'DEL':\n"
            "            if stack: stack[-1][0][t[1]] = _TOMB\n"
            "            else: base.pop(t[1], None)\n"
            "        elif op == 'GET':\n"
            f"            ausgaben.append(view().get(t[1], {sentinel_str!r}))\n"
            "        elif op == 'COUNT':\n"
            "            z = int(t[1])\n"
            "            ausgaben.append(sum(1 for val in view().values() if val == z))\n"
            "        elif op == 'BEGIN':\n"
            "            stack.append(({}, []))\n"
            "        elif op == 'ROLLBACK':\n"
            "            if stack: stack.pop()\n"
            f"            else: ausgaben.append({err_str!r})\n"
            "        elif op == 'COMMIT':\n"
            f"            if not stack: ausgaben.append({err_str!r})\n"
            "            else:\n"
            "                d, _ = stack.pop()\n"
            "                if stack: stack[-1][0].update(d)\n"
            "                else:\n"
            "                    for k, val in d.items():\n"
            "                        if val is _TOMB: base.pop(k, None)\n"
            "                        else: base[k] = val\n"
            "        elif op == 'SAVEPOINT':\n"
            f"            if not stack: ausgaben.append({err_str!r})\n"
            "            else: stack[-1][1].append((t[1], dict(stack[-1][0])))\n"
            "        elif op == 'ROLLBACK_TO':\n"
            f"            if not stack: ausgaben.append({err_str!r})\n"
            "            else:\n"
            "                sps = stack[-1][1]\n"
            "                idx = next((i for i in range(len(sps) - 1, -1, -1) if sps[i][0] == t[1]), -1)\n"
            f"                if idx < 0: ausgaben.append({err_str!r})\n"
            "                else: stack[-1] = (dict(sps[idx][1]), sps[:idx + 1])\n"
            "    return {'ausgaben': ausgaben, 'zustand': dict(sorted(view().items()))}\n"
        )
        bad1 = gut_body.replace("if stack: stack[-1][0][t[1]] = _TOMB", "if stack: stack[-1][0].pop(t[1], None)")
        bad2 = gut_body.replace("if stack: stack[-1][0].update(d)\n                else:", "if False: pass\n                else:")
        bad3 = gut_body.replace("sps[:idx + 1]", "sps[:idx]").replace(f"else: ausgaben.append({err_str!r})", "else: pass")

        a, b, c = f"{prefix}1", f"{prefix}2", f"{prefix}3"
        n1, n2, n3 = rng.randint(10, 30), rng.randint(31, 60), rng.randint(61, 90)
        faelle_in = [
            [f"SET {a} {n1}", f"GET {a}", f"DEL {a}", f"GET {a}"],
            ["COMMIT", "ROLLBACK", "SAVEPOINT s1", "ROLLBACK_TO s1"],
            [f"SET {a} {n1}", "BEGIN", f"DEL {a}", f"GET {a}", f"COUNT {n1}", "ROLLBACK", f"GET {a}", f"COUNT {n1}"],
            [f"SET {a} {n1}", "BEGIN", f"SET {a} {n2}", "BEGIN", f"DEL {a}", f"GET {a}", "COMMIT", f"GET {a}", "ROLLBACK", f"GET {a}"],
            [f"SET {a} {n1}", "BEGIN", f"SET {b} {n1}", "SAVEPOINT p1", f"SET {a} {n2}", f"DEL {b}", "SAVEPOINT p2", f"SET {c} {n3}", "ROLLBACK_TO p1", f"GET {a}", f"GET {b}", f"GET {c}", "ROLLBACK_TO p2", "ROLLBACK_TO p1", "COMMIT"],
            [f"SET {a} {n1}", "BEGIN", "SAVEPOINT x", f"SET {a} {n2}", "SAVEPOINT x", f"SET {a} {n3}", "ROLLBACK_TO x", f"GET {a}", "COMMIT"],
            [f"SET {a} {n1}", f"SET {b} {n1}", "BEGIN", "BEGIN", f"DEL {a}", f"SET {c} {n1}", f"COUNT {n1}", "COMMIT", f"COUNT {n1}", "COMMIT", f"COUNT {n1}"],
            ["BEGIN", f"SET {a} {n2}", "BEGIN", f"SET {a} {n3}", "SAVEPOINT sp", f"DEL {a}", "ROLLBACK_TO sp", f"GET {a}", "COMMIT", f"GET {a}", "COMMIT"],
            ["BEGIN", f"SET {a} {n1}", "SAVEPOINT s", f"SET {a} {n2}", "ROLLBACK_TO s", f"SET {b} {n3}", "ROLLBACK_TO s", f"GET {a}", f"GET {b}", "COMMIT"],
        ]
        tests = [((f,), ref(f)) for f in faelle_in]
        text = (
            f"Schreibe eine Python-Funktion `{fn_name}(befehle)` (nur Standardbibliothek, Profil #{basis_start}).\n"
            "Implementiere einen verschachtelten, transaktionalen Schlüssel-Wert-Speicher (Werte sind `int`).\n"
            "Unterstützte Befehle in der String-Liste `befehle`:\n"
            "- `SET k v`: setzt Schlüssel `k` auf ganze Zahl `v`.\n"
            "- `DEL k`: löscht Schlüssel `k` (auch wenn `k` aus einer äußeren Ebene stammt).\n"
            f"- `GET k`: hängt den aktuellen Wert (`int`) oder `{sentinel_str!r}` (falls nicht vorhanden) an `ausgaben` an.\n"
            "- `COUNT v`: hängt die aktuelle Anzahl von Schlüsseln mit Wert `v` an `ausgaben` an.\n"
            "- `BEGIN`: öffnet eine neue (ggf. verschachtelte) Transaktion.\n"
            f"- `COMMIT`: übernimmt Änderungen der innersten Transaktion in die direkt umschließende Transaktion (oder den Hauptspeicher, falls oberste Ebene). Ohne offene Transaktion: `{err_str!r}` an `ausgaben`.\n"
            f"- `ROLLBACK`: verwirft die innerste Transaktion komplett. Ohne offene Transaktion: `{err_str!r}` an `ausgaben`.\n"
            f"- `SAVEPOINT name`: setzt einen benannten Sicherungspunkt in der innersten offenen Transaktion (ohne offene Transaktion: `{err_str!r}`).\n"
            f"- `ROLLBACK_TO name`: setzt die innerste Transaktion auf den zuletzt gesetzten Sicherungspunkt `name` dieser Transaktion zurück. Spätere Sicherungspunkte dieser Transaktion werden verworfen, `name` selbst bleibt aber erhalten (kann erneut angesprungen werden!). Existiert `name` in der innersten Transaktion nicht oder ist keine Transaktion offen: `{err_str!r}`.\n"
            "Rückgabe: `{'ausgaben': [...], 'zustand': dict_sortiert_nach_schluessel}` (Endzustand inkl. noch offener Transaktionen).\n"
            "Antworte mit einem Python-Codeblock."
        )
        return dict(text=text, loesung=dict(fn=fn_name, tests=tests, gut=gut_body, schlecht=[bad1, bad2, bad3]), bilder=[])

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        code = _extrahiere_code(antwort, ("python", "py"))
        loes = aufgabe["loesung"]
        faelle = [t[0] for t in loes["tests"]]
        erwartet = [t[1] for t in loes["tests"]]
        ok, res = _fuehre_sicher(rahmen, code, loes["fn"], faelle, zeit=10)
        if not ok:
            return 0.0, f"Ausführung fehlgeschlagen: {res}"
        treffer = 0
        fehler_detail = []
        for idx, (r, erw) in enumerate(zip(res, erwartet), 1):
            if isinstance(r, dict) and r.get("ok") and _gleich_wert(r.get("wert"), erw):
                treffer += 1
            elif len(fehler_detail) < 3:
                msg = r.get("fehler") if isinstance(r, dict) and not r.get("ok") else f"erwartet {erw!r}, erhalten {r.get('wert') if isinstance(r, dict) else r!r}"
                fehler_detail.append(f"Fall {idx}: {msg}")
        n = max(1, len(erwartet))
        if treffer == n:
            punkte = 1.0
        elif treffer == n - 1:
            punkte = 0.6
        else:
            punkte = round(0.45 * (treffer / n), 4)
        grund = f"{treffer}/{n} Testfälle bestanden" + ("" if not fehler_detail else " (" + "; ".join(fehler_detail) + ")")
        return punkte, grund

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```python\n" + aufgabe["loesung"]["gut"] + "```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```python\n" + s + "```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# 2. programm_gross — Bestehenden Code (80–300 Zeilen) gezielt ändern
# ---------------------------------------------------------------------------

class AufgabeProgrammGross(_BasisAufgabe):
    """Ändert realistischen Python-Code (80 bis 300 Zeilen) ohne Regressionen."""

    @classmethod
    def _baue_lager_basis(cls, rng: random.Random, stufe: int) -> dict[str, Any]:
        """Erzeugt eine vollständige, saubere 95–240-zeilige Lager-/Buchungs-Codebasis."""
        klasse = rng.choice(["LagerVerwaltung", "BestandsSystem", "DepotManager", "VorratRegister", "SpeicherVerwaltung", "TeileDepot"])
        waehrung = rng.choice(["EUR", "CHF", "SEK", "NOK", "DKK"])
        min_warn = rng.randint(2, 14)
        standard_rabatt = rng.choice([5, 8, 10, 12, 15, 18, 20])
        sperr_limit = rng.randint(40, 80)
        zuschlag_pct = rng.choice([10, 12, 15, 18, 20, 25])
        mindest_rest = rng.randint(2, 5)
        storno_gebuehr = rng.randint(2, 9)
        gruppen = rng.sample(["werkzeug", "kabel", "sensor", "dichtung", "filter", "leuchte"], 4)

        basis_zeilen = [
            f'"""Modul {klasse}: Bestandsführung, Reservierung, Auswertung ({waehrung})."""',
            "",
            f"class {klasse}:",
            "    def __init__(self, warn_schwelle=None):",
            f"        self.warn_schwelle = {min_warn} if warn_schwelle is None else int(warn_schwelle)",
            f"        self.waehrung = {waehrung!r}",
            "        self.artikel = {}",
            "        self.reservierungen = {}",
            "        self.auftraege = {}",
            "        self.verlauf = []",
            "        self._nach_gruppe = {}",
            "        self._gesamtwert_cache = 0",
            "        self._naechste_auftrags_nr = 1",
            "        self.gruppen_budgets = {}",
            "",
            "    def _protokolliere(self, aktion, schluessel, menge=0, notiz=''):",
            "        self.verlauf.append({",
            "            'nr': len(self.verlauf) + 1,",
            "            'aktion': aktion,",
            "            'schluessel': schluessel,",
            "            'menge': int(menge),",
            "            'notiz': notiz,",
            "        })",
            "",
            "    def lege_an(self, sku, name, gruppe, bestand, preis_cent):",
            "        sku = str(sku).strip().upper()",
            "        if not sku or sku in self.artikel:",
            "            raise ValueError(f'Ungültige oder doppelte SKU: {sku}')",
            "        if bestand < 0 or preis_cent < 0:",
            "            raise ValueError('Bestand und Preis müssen >= 0 sein')",
            "        gruppe = str(gruppe).strip().lower()",
            "        eintrag = {",
            "            'sku': sku,",
            "            'name': str(name).strip(),",
            "            'gruppe': gruppe,",
            "            'bestand': int(bestand),",
            "            'preis_cent': int(preis_cent),",
            "            'aktiv': True,",
            "        }",
            "        self.artikel[sku] = eintrag",
            "        self.reservierungen[sku] = 0",
            "        self._nach_gruppe.setdefault(gruppe, []).append(sku)",
            "        self._gesamtwert_cache += eintrag['bestand'] * eintrag['preis_cent']",
            "        self._protokolliere('ANLAGE', sku, bestand, gruppe)",
            "        return dict(eintrag)",
            "",
            "    def verfuegbar(self, sku):",
            "        sku = str(sku).strip().upper()",
            "        if sku not in self.artikel:",
            "            raise KeyError(sku)",
            "        return self.artikel[sku]['bestand'] - self.reservierungen[sku]",
            "",
            "    def buche_zugang(self, sku, menge):",
            "        sku = str(sku).strip().upper()",
            "        if sku not in self.artikel:",
            "            raise KeyError(sku)",
            "        menge = int(menge)",
            "        if menge <= 0:",
            "            raise ValueError('Zugang muss > 0 sein')",
            "        art = self.artikel[sku]",
            "        art['bestand'] += menge",
            "        self._gesamtwert_cache += menge * art['preis_cent']",
            "        self._protokolliere('ZUGANG', sku, menge)",
            "        return art['bestand']",
            "",
            "    def reserviere(self, sku, menge):",
            "        sku = str(sku).strip().upper()",
            "        if sku not in self.artikel:",
            "            raise KeyError(sku)",
            "        menge = int(menge)",
            "        if menge <= 0:",
            "            raise ValueError('Menge muss > 0 sein')",
            "        if not self.artikel[sku]['aktiv']:",
            "            raise ValueError('Artikel inaktiv')",
            "        if menge > self.verfuegbar(sku):",
            "            raise ValueError('Nicht genug verfügbar')",
            "        self.reservierungen[sku] += menge",
            "        self._protokolliere('RESERVIERT', sku, menge)",
            "        return self.reservierungen[sku]",
            "",
            "    def bestelle(self, sku, menge, express=False):",
            "        sku = str(sku).strip().upper()",
            "        if sku not in self.artikel:",
            "            raise KeyError(sku)",
            "        menge = int(menge)",
            "        if menge <= 0 or menge > self.verfuegbar(sku):",
            "            raise ValueError('Ungültige Bestellmenge')",
            "        art = self.artikel[sku]",
            "        if not art['aktiv']:",
            "            raise ValueError('Artikel inaktiv')",
            "        art['bestand'] -= menge",
            "        self._gesamtwert_cache -= menge * art['preis_cent']",
            "        betrag = menge * art['preis_cent']",
            "        if express:",
            f"            betrag = (betrag * {100 + zuschlag_pct}) // 100",
            "        nr = self._naechste_auftrags_nr",
            "        self._naechste_auftrags_nr += 1",
            "        auftrag = {",
            "            'nr': nr,",
            "            'sku': sku,",
            "            'menge': menge,",
            "            'betrag_cent': betrag,",
            "            'express': bool(express),",
            "            'status': 'offen',",
            "        }",
            "        self.auftraege[nr] = auftrag",
            "        self._protokolliere('BESTELLT', sku, menge, f'nr={nr}')",
            "        return dict(auftrag)",
            "",
            "    def suche_gruppe(self, gruppe):",
            "        g = str(gruppe).strip().lower()",
            "        return sorted(self._nach_gruppe.get(g, []))",
            "",
            "    def kritische_artikel(self):",
            "        erg = []",
            "        for sku, art in sorted(self.artikel.items()):",
            "            if art['aktiv'] and self.verfuegbar(sku) <= self.warn_schwelle:",
            "                erg.append(sku)",
            "        return erg",
            "",
            "    def gesamtwert(self):",
            "        return self._gesamtwert_cache",
            "",
            "    def bericht(self):",
            "        offene = [a for a in self.auftraege.values() if a['status'] == 'offen']",
            "        return {",
            "            'anzahl_artikel': len(self.artikel),",
            "            'gesamtwert_cent': self.gesamtwert(),",
            "            'offene_auftraege': len(offene),",
            "            'umsatz_offen_cent': sum(a['betrag_cent'] for a in offene),",
            "            'kritisch': self.kritische_artikel(),",
            "        }",
        ]

        # Für höhere Stufen realistische zusätzliche Methoden anhängen, um Umfang & Kopplung zu steigern
        if stufe >= 2:
            basis_zeilen += [
                "",
                "    def deaktiviere(self, sku):",
                "        sku = str(sku).strip().upper()",
                "        if sku not in self.artikel:",
                "            raise KeyError(sku)",
                "        if self.reservierungen[sku] > 0:",
                "            raise ValueError('Offene Reservierungen vorhanden')",
                "        self.artikel[sku]['aktiv'] = False",
                "        self._protokolliere('DEAKTIVIERT', sku, 0)",
                "",
                "    def gib_reservierung_frei(self, sku, menge):",
                "        sku = str(sku).strip().upper()",
                "        if sku not in self.artikel:",
                "            raise KeyError(sku)",
                "        menge = int(menge)",
                "        if menge <= 0 or menge > self.reservierungen[sku]:",
                "            raise ValueError('Ungültige Freigabemenge')",
                "        self.reservierungen[sku] -= menge",
                "        self._protokolliere('FREIGABE', sku, menge)",
                "        return self.reservierungen[sku]",
                "",
                "    def storniere_auftrag(self, nr):",
                "        if nr not in self.auftraege:",
                "            raise KeyError(nr)",
                "        auf = self.auftraege[nr]",
                "        if auf['status'] != 'offen':",
                "            return False",
                "        auf['status'] = 'storniert'",
                "        art = self.artikel[auf['sku']]",
                "        art['bestand'] += auf['menge']",
                "        self._gesamtwert_cache += auf['menge'] * art['preis_cent']",
                "        self._protokolliere('STORNO', auf['sku'], auf['menge'], f'nr={nr}')",
                "        return True",
            ]

        if stufe >= 3:
            basis_zeilen += [
                "",
                "    def gruppen_summen(self):",
                "        erg = {}",
                "        for g, skus in self._nach_gruppe.items():",
                "            erg[g] = sum(self.artikel[s]['bestand'] * self.artikel[s]['preis_cent'] for s in skus)",
                "        return dict(sorted(erg.items()))",
                "",
                "    def pruefe_konsistenz(self):",
                "        berechnet = sum(a['bestand'] * a['preis_cent'] for a in self.artikel.values())",
                "        if berechnet != self._gesamtwert_cache:",
                "            return False",
                "        for sku, art in self.artikel.items():",
                "            if sku not in self._nach_gruppe.get(art['gruppe'], []):",
                "                return False",
                "        gesehen = []",
                "        for g, skus in self._nach_gruppe.items():",
                "            for s in skus:",
                "                if s not in self.artikel or self.artikel[s]['gruppe'] != g:",
                "                    return False",
                "                gesehen.append(s)",
                "        return len(gesehen) == len(set(gesehen)) == len(self.artikel)",
                "",
                "    def export_tabelle(self):",
                "        zeilen = []",
                "        for sku in sorted(self.artikel):",
                "            a = self.artikel[sku]",
                "            zeilen.append((sku, a['gruppe'], a['bestand'], self.reservierungen[sku], a['preis_cent'], a['aktiv']))",
                "        return zeilen",
            ]

        if stufe >= 4:
            basis_zeilen += [
                "",
                "    def setze_gruppen_budget(self, gruppe, limit_cent):",
                "        g = str(gruppe).strip().lower()",
                "        if int(limit_cent) < 0:",
                "            raise ValueError('Budget muss >= 0 sein')",
                "        self.gruppen_budgets[g] = int(limit_cent)",
                "        self._protokolliere('BUDGET', g, int(limit_cent))",
                "",
                "    def gruppen_umsatz(self, gruppe):",
                "        g = str(gruppe).strip().lower()",
                "        total = 0",
                "        for a in self.auftraege.values():",
                "            if a['status'] == 'offen' and self.artikel[a['sku']]['gruppe'] == g:",
                "                total += a['betrag_cent']",
                "        return total",
                "",
                "    def verlauf_fuer(self, sku):",
                "        sku = str(sku).strip().upper()",
                "        return [e for e in self.verlauf if e['schluessel'] == sku]",
                "",
                "    def bestand_gesamt_stueck(self):",
                "        return sum(a['bestand'] for a in self.artikel.values())",
                "",
                "    def loesche_leere_gruppen(self):",
                "        leer = [g for g, skus in self._nach_gruppe.items() if not skus]",
                "        for g in leer:",
                "            del self._nach_gruppe[g]",
                "        return sorted(leer)",
            ]

        return dict(
            klasse=klasse,
            code="\n".join(basis_zeilen) + "\n",
            waehrung=waehrung,
            min_warn=min_warn,
            standard_rabatt=standard_rabatt,
            sperr_limit=sperr_limit,
            zuschlag_pct=zuschlag_pct,
            mindest_rest=mindest_rest,
            storno_gebuehr=storno_gebuehr,
            gruppen=gruppen,
        )

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("programm_gross", stufe, saat)
        meta = cls._baue_lager_basis(rng, stufe)
        K = meta["klasse"]
        code = meta["code"]
        g0, g1, g2, g3 = meta["gruppen"]
        rab = meta["standard_rabatt"]
        m_ab = rng.randint(5, 12)
        geb_pct = meta["storno_gebuehr"] * 5  # 10..30 %
        p_aend = rng.choice([10, 20, -10, -20])

        if stufe == 1:
            # Lokale Änderung: Mengenrabatt in bestelle() ab m_ab Stück (VOR Express-Zuschlag!)
            anforderung = (
                f"Erweitere `bestelle(self, sku, menge, express=False)` in `{K}` um einen automatischen Mengenrabatt:\n"
                f"- Ab einschließlich `menge >= {m_ab}` Stück wird der Grundbetrag `menge * preis_cent` per Ganzzahldivision um `{rab} %` reduziert: `(betrag * {100 - rab}) // 100`.\n"
                f"- Falls `express=True`, wird der Express-Zuschlag von `{meta['zuschlag_pct']} %` erst NACH dem Mengenrabatt angewendet.\n"
                "- Alle übrigen Methoden, Felder, Ausnahmen und Rückgabeformate bleiben unverändert."
            )
            alt = "        betrag = menge * art['preis_cent']\n        if express:"
            neu = (
                "        betrag = menge * art['preis_cent']\n"
                f"        if menge >= {m_ab}:\n"
                f"            betrag = (betrag * {100 - rab}) // 100\n"
                "        if express:"
            )
            gut = code.replace(alt, neu, 1)
            # Schlecht 1: unverändert
            sch1 = code
            # Schlecht 2: strikt > statt >= und Express zuerst
            sch2 = code.replace(
                f"        if express:\n            betrag = (betrag * {100 + meta['zuschlag_pct']}) // 100",
                f"        if express:\n            betrag = (betrag * {100 + meta['zuschlag_pct']}) // 100\n        if menge > {m_ab}:\n            betrag = (betrag * {100 - rab}) // 100",
                1,
            )
            # Schlecht 3: ändert Preis im Artikel statt nur im Auftrag (Regression!)
            sch3 = code.replace(
                alt,
                f"        if menge >= {m_ab}:\n            art['preis_cent'] = (art['preis_cent'] * {100 - rab}) // 100\n        betrag = menge * art['preis_cent']\n        if express:",
                1,
            )
            pruef_code = f"""
def zz_pruefe_gross(modus):
    m = {K}()
    m.lege_an('A1', 'Teil A', {g0!r}, 30, 1000)
    m.lege_an('B1', 'Teil B', {g1!r}, 20, 500)
    if modus == 'reg_anlage':
        return m.gesamtwert() == 30 * 1000 + 20 * 500 and m.suche_gruppe({g0!r}) == ['A1']
    if modus == 'reg_res':
        m.reserviere('A1', 5)
        return m.verfuegbar('A1') == 25 and m.gesamtwert() == 40000
    if modus == 'reg_klein':
        auf = m.bestelle('A1', {m_ab - 1}, express=False)
        return auf['betrag_cent'] == {(m_ab - 1) * 1000} and m.verfuegbar('A1') == {30 - (m_ab - 1)}
    if modus == 'reg_klein_exp':
        auf = m.bestelle('A1', 2, express=True)
        return auf['betrag_cent'] == {(2000 * (100 + meta['zuschlag_pct'])) // 100} and m.gesamtwert() == 38000
    if modus == 'neu_grenze':
        auf = m.bestelle('A1', {m_ab}, express=False)
        erw = ({m_ab} * 1000 * {100 - rab}) // 100
        return auf['betrag_cent'] == erw and m.artikel['A1']['preis_cent'] == 1000 and m.gesamtwert() == (30 - {m_ab}) * 1000 + 10000
    if modus == 'neu_exp':
        auf = m.bestelle('A1', {m_ab + 1}, express=True)
        b1 = ({m_ab + 1} * 1000 * {100 - rab}) // 100
        b2 = (b1 * {100 + meta['zuschlag_pct']}) // 100
        return auf['betrag_cent'] == b2 and m.artikel['A1']['preis_cent'] == 1000
    if modus == 'neu_bericht':
        m.bestelle('B1', {m_ab}, express=False)
        erw = ({m_ab} * 500 * {100 - rab}) // 100
        return m.bericht()['umsatz_offen_cent'] == erw and m.artikel['B1']['preis_cent'] == 500
    return False
"""
            reg_modi = ["reg_anlage", "reg_res", "reg_klein", "reg_klein_exp"]
            neu_modi = ["neu_grenze", "neu_exp", "neu_bericht"]

        elif stufe == 2:
            # Stufe 2: Reservierung in Auftrag umwandeln + Storno mit Stornogebühr im Bericht
            anforderung = (
                f"Erweitere `{K}` um genau zwei zusammenhängende Änderungen:\n"
                "1. Füge `bestelle_aus_reservierung(self, sku, menge, express=False)` hinzu: "
                "Prüft `sku` vorhanden (`KeyError`), `aktiv` (`ValueError`), `0 < menge <= self.reservierungen[sku]` (`ValueError`). "
                "Reduziert sowohl `self.reservierungen[sku]` als auch `art['bestand']` um `menge`, aktualisiert `_gesamtwert_cache`, legt den Auftrag analog zu `bestelle()` an (inkl. Express-Zuschlag, fortlaufender `nr`, `status='offen'`), protokolliert `'BESTELLT_RES'` und gibt `dict(auftrag)` zurück.\n"
                f"2. Erweitere `storniere_auftrag(self, nr)` so, dass bei einem erfolgreichen Storno auf dem Auftrag ein Feld `'stornogebuehr_cent'` gesetzt wird: `(auf['betrag_cent'] * {geb_pct}) // 100` (bei bereits storniertem Auftrag unverändert `False` zurückgeben!). "
                "Außerdem soll `bericht()` das zusätzliche Feld `'stornogebuehren_cent'` (Summe aller `'stornogebuehr_cent'` stornierter Aufträge) liefern.\n"
                "Alle bisherigen Methoden und Felder bleiben unverändert."
            )
            add_meth = (
                "\n    def bestelle_aus_reservierung(self, sku, menge, express=False):\n"
                "        sku = str(sku).strip().upper()\n"
                "        if sku not in self.artikel:\n"
                "            raise KeyError(sku)\n"
                "        menge = int(menge)\n"
                "        art = self.artikel[sku]\n"
                "        if not art['aktiv']:\n"
                "            raise ValueError('Artikel inaktiv')\n"
                "        if menge <= 0 or menge > self.reservierungen[sku]:\n"
                "            raise ValueError('Ungültige Reservierungsmenge')\n"
                "        self.reservierungen[sku] -= menge\n"
                "        art['bestand'] -= menge\n"
                "        self._gesamtwert_cache -= menge * art['preis_cent']\n"
                "        betrag = menge * art['preis_cent']\n"
                "        if express:\n"
                f"            betrag = (betrag * {100 + meta['zuschlag_pct']}) // 100\n"
                "        nr = self._naechste_auftrags_nr\n"
                "        self._naechste_auftrags_nr += 1\n"
                "        auftrag = {'nr': nr, 'sku': sku, 'menge': menge, 'betrag_cent': betrag, 'express': bool(express), 'status': 'offen'}\n"
                "        self.auftraege[nr] = auftrag\n"
                "        self._protokolliere('BESTELLT_RES', sku, menge, f'nr={nr}')\n"
                "        return dict(auftrag)\n"
            )
            gut = code.replace(
                "        auf['status'] = 'storniert'\n",
                f"        auf['status'] = 'storniert'\n        auf['stornogebuehr_cent'] = (auf['betrag_cent'] * {geb_pct}) // 100\n",
                1,
            ).replace(
                "            'kritisch': self.kritische_artikel(),\n        }",
                "            'kritisch': self.kritische_artikel(),\n            'stornogebuehren_cent': sum(a.get('stornogebuehr_cent', 0) for a in self.auftraege.values() if a['status'] == 'storniert'),\n        }",
                1,
            ) + add_meth
            sch1 = code
            # Schlecht 2: vergisst reservierungen[sku] zu dekrementieren und vergisst Cache-Update
            sch2 = gut.replace("        self.reservierungen[sku] -= menge\n", "", 1).replace("        self._gesamtwert_cache -= menge * art['preis_cent']\n", "", 2)
            # Schlecht 3: ruft intern bestelle() auf (scheitert wenn alles reserviert ist, weil verfuegbar()==0!)
            sch3 = code.replace(
                "        auf['status'] = 'storniert'\n",
                f"        auf['status'] = 'storniert'\n        auf['stornogebuehr_cent'] = (auf['betrag_cent'] * {geb_pct}) // 100\n",
                1,
            ) + (
                "\n    def bestelle_aus_reservierung(self, sku, menge, express=False):\n"
                "        return self.bestelle(sku, menge, express=express)\n"
            )
            pruef_code = f"""
def zz_pruefe_gross(modus):
    m = {K}()
    m.lege_an('A1', 'Teil A', {g0!r}, 10, 1000)
    m.lege_an('B1', 'Teil B', {g1!r}, 10, 500)
    if modus == 'reg_basis':
        auf = m.bestelle('A1', 3, False)
        return auf['betrag_cent'] == 3000 and m.verfuegbar('A1') == 7 and m.gesamtwert() == 12000
    if modus == 'reg_storno_doppelt':
        auf = m.bestelle('A1', 2, False)
        r1 = m.storniere_auftrag(auf['nr'])
        r2 = m.storniere_auftrag(auf['nr'])
        return r1 is True and r2 is False and m.artikel['A1']['bestand'] == 10
    if modus == 'reg_freigabe':
        m.reserviere('B1', 4)
        m.gib_reservierung_frei('B1', 2)
        return m.verfuegbar('B1') == 8 and m.reservierungen['B1'] == 2
    if modus == 'neu_res_voll':
        m.reserviere('A1', 10)  # verfuegbar ist jetzt 0!
        auf = m.bestelle_aus_reservierung('A1', 6, express=False)
        return auf['betrag_cent'] == 6000 and m.reservierungen['A1'] == 4 and m.artikel['A1']['bestand'] == 4 and m.verfuegbar('A1') == 0 and m.gesamtwert() == 9000
    if modus == 'neu_res_grenze':
        m.reserviere('B1', 3)
        try:
            m.bestelle_aus_reservierung('B1', 4)
            return False
        except ValueError:
            return m.reservierungen['B1'] == 3
    if modus == 'neu_storno_geb':
        m.reserviere('A1', 5)
        auf = m.bestelle_aus_reservierung('A1', 5, express=True)
        m.storniere_auftrag(auf['nr'])
        erw_g = (auf['betrag_cent'] * {geb_pct}) // 100
        b = m.bericht()
        return m.auftraege[auf['nr']].get('stornogebuehr_cent') == erw_g and b.get('stornogebuehren_cent') == erw_g and m.gesamtwert() == 15000
    return False
"""
            reg_modi = ["reg_basis", "reg_storno_doppelt", "reg_freigabe"]
            neu_modi = ["neu_res_voll", "neu_res_grenze", "neu_storno_geb"]

        elif stufe == 3:
            # Stufe 3: Gruppenwechsel + prozentuale Preisänderung mit Index-, Cache- und Konsistenz-Erhalt!
            anforderung = (
                f"Erweitere `{K}` um zwei Verwaltungsfunktionen, ohne `pruefe_konsistenz()`, `gesamtwert()`, `suche_gruppe()` oder `gruppen_summen()` zu brechen:\n"
                "1. `verschiebe_gruppe(self, sku, neue_gruppe)`: "
                "Prüft `sku` vorhanden (`KeyError`), normalisiert `neue_gruppe = str(neue_gruppe).strip().lower()` (leer → `ValueError`). "
                "Wenn `neue_gruppe` der bisherigen Gruppe entspricht, tue nichts und gib `False` zurück. "
                "Sonst aktualisiere `art['gruppe']`, entferne `sku` aus der alten Liste in `_nach_gruppe`, füge `sku` der neuen Liste in `_nach_gruppe` hinzu (keine Duplikate), protokolliere `'GRUPPE'` und gib `True` zurück.\n"
                "2. `passe_gruppen_preise_an(self, gruppe, prozent)`: "
                "Normalisiert `gruppe`. Ändert für alle AKTIVEN Artikel dieser Gruppe den `preis_cent` auf `max(0, (alt * (100 + int(prozent))) // 100)`. "
                "WICHTIG: Aktualisiere `_gesamtwert_cache` exakt passend zu den Beständen der geänderten Artikel! "
                "Inaktive Artikel bleiben unverändert. Bestehende offene Aufträge behalten ihren ursprünglichen `betrag_cent`. "
                "Gibt die Anzahl der geänderten Artikel zurück."
            )
            add_s3 = (
                "\n    def verschiebe_gruppe(self, sku, neue_gruppe):\n"
                "        sku = str(sku).strip().upper()\n"
                "        if sku not in self.artikel:\n"
                "            raise KeyError(sku)\n"
                "        ng = str(neue_gruppe).strip().lower()\n"
                "        if not ng:\n"
                "            raise ValueError('Leere Gruppe')\n"
                "        art = self.artikel[sku]\n"
                "        alt_g = art['gruppe']\n"
                "        if alt_g == ng:\n"
                "            return False\n"
                "        if sku in self._nach_gruppe.get(alt_g, []):\n"
                "            self._nach_gruppe[alt_g].remove(sku)\n"
                "        self._nach_gruppe.setdefault(ng, [])\n"
                "        if sku not in self._nach_gruppe[ng]:\n"
                "            self._nach_gruppe[ng].append(sku)\n"
                "        art['gruppe'] = ng\n"
                "        self._protokolliere('GRUPPE', sku, 0, f'{alt_g}->{ng}')\n"
                "        return True\n"
                "\n    def passe_gruppen_preise_an(self, gruppe, prozent):\n"
                "        g = str(gruppe).strip().lower()\n"
                "        p = int(prozent)\n"
                "        anz = 0\n"
                "        for sku in list(self._nach_gruppe.get(g, [])):\n"
                "            art = self.artikel[sku]\n"
                "            if not art['aktiv']:\n"
                "                continue\n"
                "            alt = art['preis_cent']\n"
                "            neu = max(0, (alt * (100 + p)) // 100)\n"
                "            art['preis_cent'] = neu\n"
                "            self._gesamtwert_cache += art['bestand'] * (neu - alt)\n"
                "            anz += 1\n"
                "        return anz\n"
            )
            gut = code + add_s3
            sch1 = code
            # Schlecht 2: vergisst _nach_gruppe und _gesamtwert_cache anzupassen! (typischer Bug bei großem Code)
            sch2 = code + (
                "\n    def verschiebe_gruppe(self, sku, neue_gruppe):\n"
                "        sku = str(sku).strip().upper()\n"
                "        if sku not in self.artikel: raise KeyError(sku)\n"
                "        self.artikel[sku]['gruppe'] = str(neue_gruppe).strip().lower()\n"
                "        return True\n"
                "\n    def passe_gruppen_preise_an(self, gruppe, prozent):\n"
                "        g = str(gruppe).strip().lower()\n"
                "        anz = 0\n"
                "        for art in self.artikel.values():\n"
                "            if art['gruppe'] == g:\n"
                "                art['preis_cent'] = max(0, (art['preis_cent'] * (100 + int(prozent))) // 100)\n"
                "                anz += 1\n"
                "        return anz\n"
            )
            # Schlecht 3: passt auch inaktive Artikel an und entfernt alte Gruppe nicht aus _nach_gruppe
            sch3 = gut.replace("if not art['aktiv']:\n                continue\n", "").replace("self._nach_gruppe[alt_g].remove(sku)", "pass")

            pruef_code = f"""
def zz_pruefe_gross(modus):
    m = {K}()
    m.lege_an('A1', 'A', {g0!r}, 10, 1000)
    m.lege_an('A2', 'B', {g0!r}, 5, 2000)
    m.lege_an('B1', 'C', {g1!r}, 4, 500)
    if modus == 'reg_konsistenz':
        m.bestelle('A1', 2, False)
        return m.pruefe_konsistenz() and m.gesamtwert() == 8 * 1000 + 5 * 2000 + 4 * 500
    if modus == 'reg_export':
        return len(m.export_tabelle()) == 3 and m.suche_gruppe({g0!r}) == ['A1', 'A2']
    if modus == 'reg_storno':
        auf = m.bestelle('B1', 1, False)
        m.storniere_auftrag(auf['nr'])
        return m.pruefe_konsistenz() and m.artikel['B1']['bestand'] == 4
    if modus == 'neu_verschiebe':
        r1 = m.verschiebe_gruppe('A1', {g1!r})
        r2 = m.verschiebe_gruppe('A1', {g1!r})
        return (r1 is True and r2 is False and m.pruefe_konsistenz()
                and m.suche_gruppe({g0!r}) == ['A2'] and m.suche_gruppe({g1!r}) == ['A1', 'B1']
                and m.gruppen_summen()[{g1!r}] == 10 * 1000 + 4 * 500)
    if modus == 'neu_preise_cache':
        auf = m.bestelle('A1', 2, False)
        m.deaktiviere('A2')
        anz = m.passe_gruppen_preise_an({g0!r}, {p_aend})
        neu_p = max(0, (1000 * (100 + {p_aend})) // 100)
        return (anz == 1 and m.pruefe_konsistenz()
                and m.artikel['A1']['preis_cent'] == neu_p
                and m.artikel['A2']['preis_cent'] == 2000
                and m.auftraege[auf['nr']]['betrag_cent'] == 2000
                and m.gesamtwert() == 8 * neu_p + 5 * 2000 + 4 * 500)
    if modus == 'neu_kombi':
        m.verschiebe_gruppe('B1', {g0!r})
        anz = m.passe_gruppen_preise_an({g0!r}, 20)
        return anz == 3 and m.pruefe_konsistenz() and m.gesamtwert() == 10 * 1200 + 5 * 2400 + 4 * 600
    return False
"""
            reg_modi = ["reg_konsistenz", "reg_export", "reg_storno"]
            neu_modi = ["neu_verschiebe", "neu_preise_cache", "neu_kombi"]

        else:
            # Stufe 4: Zwei gekoppelte Änderungen:
            # (1) Gruppen-Budgetprüfung in bestelle() (inkl. Express-Zuschlag!)
            # (2) Teil-Storno `storniere_teil(self, nr, menge)` mit anteiligem Betrag, automatischem Voll-Storno bei Rest 0, Budget-Entlastung & Cache-Konsistenz!
            anforderung = (
                f"Erweitere `{K}` um zwei eng gekoppelte Funktionen bei voller Erhaltung von `pruefe_konsistenz()`, `bericht()` und allen bestehenden Methoden:\n"
                "1. **Budget-Sperre in `bestelle(self, sku, menge, express=False)`**:\n"
                "   Ist für die Gruppe des Artikels ein Limit in `self.gruppen_budgets` hinterlegt (`gruppe in self.gruppen_budgets`), "
                "darf die Bestellung nur ausgeführt werden, wenn `self.gruppen_umsatz(gruppe) + betrag <= self.gruppen_budgets[gruppe]` gilt (dabei zählt `betrag` inkl. Express-Zuschlag!).\n"
                "   Bei Überschreitung muss `ValueError('Budget überschritten')` geworfen werden — OHNE Bestand, `_gesamtwert_cache`, `_naechste_auftrags_nr`, `auftraege` oder `verlauf` zu verändern!\n"
                "2. **Teil-Storno `storniere_teil(self, nr, menge)`**:\n"
                "   - `nr` nicht vorhanden → `KeyError`.\n"
                "   - Auftrag hat `status != 'offen'` oder `menge <= 0` oder `menge > auf['menge']` → `ValueError`.\n"
                "   - Erhöht `art['bestand']` um `menge` und `_gesamtwert_cache` um `menge * art['preis_cent']`.\n"
                "   - Berechnet die anteilige Gutschrift als `(auf['betrag_cent'] * menge) // auf['menge']` (Ganzzahldivision).\n"
                "   - Zieht `menge` von `auf['menge']` und die Gutschrift von `auf['betrag_cent']` ab.\n"
                "   - Wenn `auf['menge'] == 0` wird `auf['status'] = 'storniert'` und `auf['betrag_cent'] = 0`.\n"
                "   - Protokolliert `'TEILSTORNO'` mit `sku`, `menge`, `f'nr={nr}'` und gibt `dict(auf)` zurück.\n"
                "   - Hinweis: Durch die verringerte `betrag_cent` wird das Gruppenbudget sofort entsprechend entlastet!"
            )
            alt_best = (
                "        art['bestand'] -= menge\n"
                "        self._gesamtwert_cache -= menge * art['preis_cent']\n"
                "        betrag = menge * art['preis_cent']\n"
                "        if express:\n"
                f"            betrag = (betrag * {100 + meta['zuschlag_pct']}) // 100"
            )
            neu_best = (
                "        betrag = menge * art['preis_cent']\n"
                "        if express:\n"
                f"            betrag = (betrag * {100 + meta['zuschlag_pct']}) // 100\n"
                "        if art['gruppe'] in self.gruppen_budgets:\n"
                "            if self.gruppen_umsatz(art['gruppe']) + betrag > self.gruppen_budgets[art['gruppe']]:\n"
                "                raise ValueError('Budget überschritten')\n"
                "        art['bestand'] -= menge\n"
                "        self._gesamtwert_cache -= menge * art['preis_cent']"
            )
            add_s4 = (
                "\n    def storniere_teil(self, nr, menge):\n"
                "        if nr not in self.auftraege:\n"
                "            raise KeyError(nr)\n"
                "        auf = self.auftraege[nr]\n"
                "        menge = int(menge)\n"
                "        if auf['status'] != 'offen' or menge <= 0 or menge > auf['menge']:\n"
                "            raise ValueError('Ungültiges Teilstorno')\n"
                "        gutschrift = (auf['betrag_cent'] * menge) // auf['menge']\n"
                "        art = self.artikel[auf['sku']]\n"
                "        art['bestand'] += menge\n"
                "        self._gesamtwert_cache += menge * art['preis_cent']\n"
                "        auf['menge'] -= menge\n"
                "        if auf['menge'] == 0:\n"
                "            auf['status'] = 'storniert'\n"
                "            auf['betrag_cent'] = 0\n"
                "        else:\n"
                "            auf['betrag_cent'] -= gutschrift\n"
                "        self._protokolliere('TEILSTORNO', auf['sku'], menge, f'nr={nr}')\n"
                "        return dict(auf)\n"
            )
            gut = code.replace(alt_best, neu_best, 1) + add_s4
            sch1 = code
            # Schlecht 2: prüft Budget erst NACH Bestandsabzug (hinterlässt inkonsistenten Bestand bei Exception!)
            sch2 = code.replace(
                f"            betrag = (betrag * {100 + meta['zuschlag_pct']}) // 100",
                f"            betrag = (betrag * {100 + meta['zuschlag_pct']}) // 100\n        if art['gruppe'] in self.gruppen_budgets and self.gruppen_umsatz(art['gruppe']) + betrag > self.gruppen_budgets[art['gruppe']]:\n            raise ValueError('Budget überschritten')",
                1,
            ) + add_s4.replace("if auf['menge'] == 0:", "if False:")
            # Schlecht 3: prüft Budget vor Express-Zuschlag und vergisst Cache-Update bei Teilstorno
            sch3 = code.replace(
                "        betrag = menge * art['preis_cent']\n",
                "        betrag = menge * art['preis_cent']\n        if art['gruppe'] in self.gruppen_budgets and self.gruppen_umsatz(art['gruppe']) + betrag > self.gruppen_budgets[art['gruppe']]:\n            raise ValueError('Budget überschritten')\n",
                1,
            ) + add_s4.replace("        self._gesamtwert_cache += menge * art['preis_cent']\n", "")

            b_lim = 5000
            pruef_code = f"""
def zz_pruefe_gross(modus):
    m = {K}()
    m.lege_an('A1', 'A', {g0!r}, 20, 1000)
    m.lege_an('B1', 'B', {g1!r}, 10, 500)
    if modus == 'reg_ohne_budget':
        auf = m.bestelle('A1', 6, False)
        return auf['betrag_cent'] == 6000 and m.pruefe_konsistenz()
    if modus == 'reg_storno_voll':
        auf = m.bestelle('B1', 4, False)
        m.storniere_auftrag(auf['nr'])
        return m.pruefe_konsistenz() and m.gruppen_umsatz({g1!r}) == 0
    if modus == 'reg_leer':
        return m.loesche_leere_gruppen() == [] and m.bestand_gesamt_stueck() == 30
    if modus == 'neu_budget_atomar':
        m.setze_gruppen_budget({g0!r}, {b_lim})
        # 5 * 1000 = 5000 ohne Express ok, aber mit Express > 5000!
        vor_verlauf = len(m.verlauf)
        try:
            m.bestelle('A1', 5, express=True)
            return False
        except ValueError:
            pass
        return (m.artikel['A1']['bestand'] == 20 and m.pruefe_konsistenz()
                and len(m.auftraege) == 0 and m._naechste_auftrags_nr == 1 and len(m.verlauf) == vor_verlauf)
    if modus == 'neu_teilstorno_und_budget':
        m.setze_gruppen_budget({g0!r}, 5000)
        auf = m.bestelle('A1', 5, express=False)  # 5000 -> Budget voll
        res = m.storniere_teil(auf['nr'], 2)      # 2000 frei, Rest 3 Stk / 3000
        auf2 = m.bestelle('A1', 2, express=False) # passt jetzt wieder!
        return (res['menge'] == 3 and res['betrag_cent'] == 3000 and res['status'] == 'offen'
                and auf2['betrag_cent'] == 2000 and m.pruefe_konsistenz()
                and m.gruppen_umsatz({g0!r}) == 5000)
    if modus == 'neu_teilstorno_auf_null':
        auf = m.bestelle('A1', 4, express=True)
        m.storniere_teil(auf['nr'], 1)
        res = m.storniere_teil(auf['nr'], 3)
        try:
            m.storniere_teil(auf['nr'], 1)
            return False
        except ValueError:
            pass
        return (res['status'] == 'storniert' and res['menge'] == 0 and res['betrag_cent'] == 0
                and m.artikel['A1']['bestand'] == 20 and m.pruefe_konsistenz()
                and m.bericht()['offene_auftraege'] == 0)
    return False
"""
            reg_modi = ["reg_ohne_budget", "reg_storno_voll", "reg_leer"]
            neu_modi = ["neu_budget_atomar", "neu_teilstorno_und_budget", "neu_teilstorno_auf_null"]

        zeilen_zahl = len(code.splitlines())
        text = (
            f"Gegeben ist der folgende Python-Quelltext ({zeilen_zahl} Zeilen):\n\n"
            f"```python\n{code}```\n\n"
            f"Änderungsauftrag:\n{anforderung}\n\n"
            "Gib den vollständigen, geänderten Python-Quelltext in einem ```python ...```-Block zurück."
        )
        return dict(
            text=text,
            loesung=dict(
                zeilen=zeilen_zahl,
                pruef_code=pruef_code,
                reg_modi=reg_modi,
                neu_modi=neu_modi,
                gut=gut,
                schlecht=[sch1, sch2, sch3],
            ),
            bilder=[],
        )

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        code = _extrahiere_code(antwort, ("python", "py"))
        loes = aufgabe["loesung"]
        alle = loes["reg_modi"] + loes["neu_modi"]
        voll = code + "\n" + loes["pruef_code"]
        ok, res = _fuehre_sicher(rahmen, voll, "zz_pruefe_gross", [(m,) for m in alle], zeit=10)
        if not ok:
            return 0.0, f"Ausführung fehlgeschlagen: {res}"
        n_reg = len(loes["reg_modi"])
        reg_ok = sum(1 for r in res[:n_reg] if isinstance(r, dict) and r.get("ok") and r.get("wert") is True)
        neu_ok = sum(1 for r in res[n_reg:] if isinstance(r, dict) and r.get("ok") and r.get("wert") is True)
        reg_q = reg_ok / max(1, n_reg)
        neu_q = neu_ok / max(1, len(loes["neu_modi"]))
        punkte = round((reg_q ** 2) * (0.25 + 0.75 * (neu_q ** 2)), 4)
        return punkte, f"Regression {reg_ok}/{n_reg}, Neu {neu_ok}/{len(loes['neu_modi'])}"

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```python\n" + aufgabe["loesung"]["gut"] + "```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```python\n" + s + "```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# 3. pruefprogramm — Prüfprogramme schreiben (Mutanten + Fehlalarme)
# ---------------------------------------------------------------------------

class AufgabePruefprogramm(_BasisAufgabe):
    """Modell schreibt `pruefe(fn)`; bewertet mit korrekten Fassungen (Fehlalarm) und Mutanten."""

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("pruefprogramm", stufe, saat)
        if stufe == 1:
            return cls._s1(rng)
        if stufe == 2:
            return cls._s2(rng)
        if stufe == 3:
            return cls._s3(rng)
        if stufe == 4:
            return cls._s4(rng)
        raise ValueError(f"Ungültige Stufe: {stufe}")

    @classmethod
    def _baue_aufgabe(cls, titel: str, spek: str, korr_code: list[str], mut_code: list[str], gut: str, schlecht: list[str]) -> dict[str, Any]:
        text = (
            f"Schreibe eine Python-Prüffunktion `def pruefe(fn):` (nur Standardbibliothek) für folgende Spezifikation:\n"
            f"Funktion: {titel}\n{spek}\n\n"
            "Anforderungen an `pruefe(fn)`:\n"
            "- Gib `True` zurück, wenn `fn` die Spezifikation vollständig erfüllt.\n"
            "- Gib `False` zurück (oder löse `AssertionError` aus), wenn `fn` gegen irgendeine Regel oder einen Randfall verstößt.\n"
            "- Achtung: Lehne keine korrekte Implementierung ab (Fehlalarme wiegen schwer!).\n"
            "Antworte mit einem Python-Codeblock."
        )
        return dict(
            text=text,
            loesung=dict(korrekt=korr_code, mutanten=mut_code, gut=gut, schlecht=schlecht),
            bilder=[],
        )

    @classmethod
    def _s1(cls, rng: random.Random) -> dict[str, Any]:
        fn_titel = rng.choice(["klammere_summe", "begrenze_reihe", "deckle_werte", "skaliere_messung", "kappe_summe"])
        lo = rng.randint(-20, 10)
        hi = lo + rng.randint(12, 45)
        faktor = rng.randint(2, 7)
        spek = (
            f"`fn(werte)` erhält eine Liste ganzer Zahlen `werte`.\n"
            f"1. Klammere jeden Wert auf das Intervall `[{lo}, {hi}]` ein.\n"
            f"2. Summiere die geklammerten Werte und multipliziere die Summe mit `{faktor}`.\n"
            f"3. Für eine leere Liste gib `0` zurück.\n"
            "4. Die Eingabeliste `werte` darf nicht verändert werden."
        )
        korr = [
            f"def _k0(werte):\n    return sum(max({lo}, min({hi}, x)) for x in werte) * {faktor}\n",
            f"def _k1(werte):\n    s = 0\n    for x in werte:\n        v = {lo} if x < {lo} else ({hi} if x > {hi} else x)\n        s += v\n    return s * {faktor}\n",
        ]
        mut = [
            # M1: vergisst untere Grenze
            f"def _m0(werte):\n    return sum(min({hi}, x) for x in werte) * {faktor}\n",
            # M2: vergisst obere Grenze
            f"def _m1(werte):\n    return sum(max({lo}, x) for x in werte) * {faktor}\n",
            # M3: vergisst Faktor
            f"def _m2(werte):\n    return sum(max({lo}, min({hi}, x)) for x in werte)\n",
            # M4: crasht bei leerer Liste
            f"def _m3(werte):\n    if not werte: raise ValueError('leer')\n    return sum(max({lo}, min({hi}, x)) for x in werte) * {faktor}\n",
            # M5: mutiert Eingabeliste
            f"def _m4(werte):\n    for i in range(len(werte)): werte[i] = max({lo}, min({hi}, werte[i]))\n    return sum(werte) * {faktor}\n",
        ]
        gut = (
            "def pruefe(fn):\n"
            "    if fn([]) != 0: return False\n"
            f"    xs = [{lo - 5}, {lo}, {(lo + hi) // 2}, {hi}, {hi + 7}]\n"
            "    kopie = list(xs)\n"
            f"    erw = ({lo} + {lo} + {(lo + hi) // 2} + {hi} + {hi}) * {faktor}\n"
            "    if fn(xs) != erw: return False\n"
            "    if xs != kopie: return False\n"
            f"    if fn([{lo - 1}]) != {lo * faktor}: return False\n"
            f"    if fn([{hi + 1}]) != {hi * faktor}: return False\n"
            "    return True\n"
        )
        sch1 = "def pruefe(fn):\n    return True\n"
        sch2 = "def pruefe(fn):\n    return False\n"
        sch3 = (
            "def pruefe(fn):\n"
            f"    return fn([{(lo + hi) // 2}]) == {(lo + hi) // 2 * faktor}\n"
        )
        sch4 = (
            "def pruefe(fn):\n"
            f"    return fn([{lo - 5}, {hi + 1}]) == ({lo - 5} + {hi + 1}) * {faktor}\n"
        )
        return cls._baue_aufgabe(f"`{fn_titel}(werte)`", spek, korr, mut, gut, [sch1, sch2, sch3, sch4])

    @classmethod
    def _s2(cls, rng: random.Random) -> dict[str, Any]:
        # Stabile Deduplizierung mit Maximalanzahl je Element (k) und Filter-Schwelle
        fn_titel = rng.choice(["begrenze_vorkommen", "kappe_duplikate", "drossle_werte", "filtere_haeufigkeit"])
        k = rng.randint(2, 4)
        min_v = rng.randint(-15, 15)
        spek = (
            f"`fn(zahlen)` erhält eine Liste ganzer Zahlen.\n"
            f"1. Entferne alle Zahlen `< {min_v}`.\n"
            f"2. Behalte von jeder verbleibenden Zahl höchstens die ersten `{k}` Vorkommen, in ihrer ursprünglichen Reihenfolge.\n"
            "3. Die Eingabeliste darf nicht verändert werden.\n"
            "4. Leere Eingabe → leere Liste `[]`."
        )
        korr = [
            f"def _k0(zahlen):\n    c, out = {{}}, []\n    for x in zahlen:\n        if x < {min_v}: continue\n        c[x] = c.get(x, 0) + 1\n        if c[x] <= {k}: out.append(x)\n    return out\n",
            f"def _k1(zahlen):\n    from collections import Counter\n    cnt = Counter()\n    res = []\n    for z in list(zahlen):\n        if z >= {min_v} and cnt[z] < {k}:\n            cnt[z] += 1\n            res.append(z)\n    return res\n",
        ]
        mut = [
            # M1: strikt > statt >= min_v
            f"def _m0(zahlen):\n    c, out = {{}}, []\n    for x in zahlen:\n        if x <= {min_v}: continue\n        c[x] = c.get(x, 0) + 1\n        if c[x] <= {k}: out.append(x)\n    return out\n",
            # M2: k-1 statt k Vorkommen
            f"def _m1(zahlen):\n    c, out = {{}}, []\n    for x in zahlen:\n        if x < {min_v}: continue\n        c[x] = c.get(x, 0) + 1\n        if c[x] < {k}: out.append(x)\n    return out\n",
            # M3: sortiert das Ergebnis (bricht Reihenfolge!)
            f"def _m2(zahlen):\n    c, out = {{}}, []\n    for x in sorted(zahlen):\n        if x < {min_v}: continue\n        c[x] = c.get(x, 0) + 1\n        if c[x] <= {k}: out.append(x)\n    return out\n",
            # M4: mutiert Eingabeliste
            f"def _m3(zahlen):\n    c, out = {{}}, []\n    for x in zahlen:\n        if x < {min_v}: continue\n        c[x] = c.get(x, 0) + 1\n        if c[x] <= {k}: out.append(x)\n    zahlen.clear()\n    return out\n",
            # M5: zählt nur aufeinanderfolgende Duplikate statt globale
            f"def _m4(zahlen):\n    out = []\n    for x in zahlen:\n        if x < {min_v}: continue\n        if len(out) >= {k} and all(y == x for y in out[-{k}:]): continue\n        out.append(x)\n    return out\n",
            # M6: behält die LETZTEN k statt der ERSTEN k
            f"def _m5(zahlen):\n    c, out = {{}}, []\n    for x in reversed(zahlen):\n        if x < {min_v}: continue\n        c[x] = c.get(x, 0) + 1\n        if c[x] <= {k}: out.append(x)\n    return list(reversed(out))\n",
        ]
        v0, v1, v2 = min_v, min_v + 2, min_v + 5
        seq = [v2, v0, v1] + [v2] * k + [v1, v0 - 1, v2]
        erw_seq = [v2, v0, v1] + [v2] * (k - 1) + [v1]
        gut = (
            "def pruefe(fn):\n"
            "    if fn([]) != []: return False\n"
            f"    s = {seq!r}\n"
            "    kopie = list(s)\n"
            f"    if fn(s) != {erw_seq!r}: return False\n"
            "    if s != kopie: return False\n"
            f"    s2 = [{v1}, {v2}] * ({k} + 2)\n"
            f"    if fn(s2) != [{v1}, {v2}] * {k}: return False\n"
            f"    if fn([{min_v - 1}, {min_v}]) != [{min_v}]: return False\n"
            "    return True\n"
        )
        sch1 = "def pruefe(fn):\n    return True\n"
        sch2 = "def pruefe(fn):\n    return False\n"
        sch3 = f"def pruefe(fn):\n    return fn([{v0}, {v1}]) == [{v0}, {v1}]\n"
        sch4 = f"def pruefe(fn):\n    return fn([{v0}, {v0}, {v0}, {v0}]) == [{v0}]\n"
        return cls._baue_aufgabe(f"`{fn_titel}(zahlen)`", spek, korr, mut, gut, [sch1, sch2, sch3, sch4])

    @classmethod
    def _s3(cls, rng: random.Random) -> dict[str, Any]:
        # Intervall-Verschmelzung mit Toleranz gap + Mindestlänge + Zustandsfreiheit + Nicht-Mutation
        fn_titel = rng.choice(["verschmelze", "buendle_fenster", "vereine_bereiche", "fasse_spannen", "verdichte_zeiten"])
        gap = rng.randint(1, 7)
        min_len = rng.randint(1, 4)
        spek = (
            f"`fn(intervalle)` erhält eine Liste von 2-Tupeln/Listen `[start, ende]` (ganze Zahlen).\n"
            "1. Verwirf Einträge mit `ende <= start`.\n"
            f"2. Verschmelze zwei Intervalle, sobald `start2 <= ende1 + {gap}` (nach Sortierung).\n"
            f"3. Behalte nach dem Verschmelzen nur Blöcke mit Länge `ende - start >= {min_len}`.\n"
            "4. Rückgabe ist eine sortierte Liste aus `[start, ende]`-Listen (oder 2-Tupeln, beide Formen sind zulässig!).\n"
            "5. Die Eingabe (Liste und enthaltene Listen) darf nicht verändert werden.\n"
            "6. Die Funktion muss zustandslos sein (wiederholte Aufrufe dürfen sich nicht beeinflussen)."
        )
        korr = [
            f"def _k0(iv):\n    s = sorted((a, b) for a, b in iv if b > a)\n    out = []\n    for a, b in s:\n        if out and a <= out[-1][1] + {gap}:\n            out[-1][1] = max(out[-1][1], b)\n        else:\n            out.append([a, b])\n    return [x for x in out if x[1] - x[0] >= {min_len}]\n",
            f"def _k1(iv):\n    s = sorted((int(a), int(b)) for a, b in iv if b > a)\n    out = []\n    for a, b in s:\n        if out and a <= out[-1][1] + {gap}:\n            out[-1] = (out[-1][0], max(out[-1][1], b))\n        else:\n            out.append((a, b))\n    return [x for x in out if x[1] - x[0] >= {min_len}]\n",
        ]
        mut = [
            f"def _m0(iv):\n    s = sorted((a, b) for a, b in iv if b > a)\n    out = []\n    for a, b in s:\n        if out and a < out[-1][1] + {gap}:\n            out[-1][1] = max(out[-1][1], b)\n        else: out.append([a, b])\n    return [x for x in out if x[1] - x[0] >= {min_len}]\n",
            f"def _m1(iv):\n    s = sorted((a, b) for a, b in iv if b > a)\n    out = []\n    for a, b in s:\n        if out and a <= out[-1][1] + {gap}:\n            out[-1][1] = b\n        else: out.append([a, b])\n    return [x for x in out if x[1] - x[0] >= {min_len}]\n",
            f"def _m2(iv):\n    out = []\n    for a, b in iv:\n        if b <= a: continue\n        if out and a <= out[-1][1] + {gap}:\n            out[-1][1] = max(out[-1][1], b)\n        else: out.append([a, b])\n    return [x for x in out if x[1] - x[0] >= {min_len}]\n",
            f"def _m3(iv):\n    s = sorted((a, b) for a, b in iv if b > a)\n    out = []\n    for a, b in s:\n        if out and a <= out[-1][1] + {gap}:\n            out[-1][1] = max(out[-1][1], b)\n        else: out.append([a, b])\n    return [x for x in out if x[1] - x[0] > {min_len}]\n",
            f"def _m4(iv):\n    iv.sort()\n    s = [(a, b) for a, b in iv if b > a]\n    out = []\n    for a, b in s:\n        if out and a <= out[-1][1] + {gap}:\n            out[-1][1] = max(out[-1][1], b)\n        else: out.append([a, b])\n    return [x for x in out if x[1] - x[0] >= {min_len}]\n",
            f"def _m5(iv, _acc=[]):\n    for a, b in sorted((a, b) for a, b in iv if b > a):\n        if _acc and a <= _acc[-1][1] + {gap}:\n            _acc[-1][1] = max(_acc[-1][1], b)\n        else: _acc.append([a, b])\n    return [x for x in _acc if x[1] - x[0] >= {min_len}]\n",
            f"def _m6(iv):\n    s = sorted([a, b] for a, b in iv if b > a)\n    out = []\n    i = 0\n    while i < len(s):\n        if i + 1 < len(s) and s[i+1][0] <= s[i][1] + {gap}:\n            out.append([s[i][0], max(s[i][1], s[i+1][1])])\n            i += 2\n        else:\n            out.append(s[i]); i += 1\n    return [x for x in out if x[1] - x[0] >= {min_len}]\n",
            f"def _m7(iv):\n    s = sorted((a, b) for a, b in iv if b > a)\n    out = []\n    for a, b in s:\n        g = {gap} if a >= 0 else 0\n        if out and a <= out[-1][1] + g:\n            out[-1][1] = max(out[-1][1], b)\n        else: out.append([a, b])\n    return [x for x in out if x[1] - x[0] >= {min_len}]\n",
        ]
        e_ok = 10 + min_len
        a2 = 3 + gap
        b2 = a2 + 4 + min_len
        a3 = 1 + min_len + gap + 2
        b3 = a3 + min_len
        u2_a = 3 + gap
        u2_b = u2_a + 2
        u3_a = u2_b + gap
        u3_b = u3_a + 2 + min_len
        u4_a = u3_b + gap + 6
        u4_b = u4_a + min_len
        neg_a2 = -20 + gap
        neg_b2 = neg_a2 + 4 + min_len
        gut = (
            "def pruefe(fn):\n"
            "    norm = lambda r: [list(x) for x in r]\n"
            "    if norm(fn([])) != []: return False\n"
            "    if norm(fn([[5, 5], [7, 3]])) != []: return False\n"
            f"    if norm(fn([[10, {e_ok}]])) != [[10, {e_ok}]]: return False\n"
            f"    if {min_len} > 1 and norm(fn([[10, {e_ok - 1}]])) != []: return False\n"
            f"    if norm(fn([[1, 3], [{a2}, {b2}]])) != [[1, {b2}]]: return False\n"
            f"    if norm(fn([[1, {1 + min_len}], [{a3}, {b3}]])) != [[1, {1 + min_len}], [{a3}, {b3}]]: return False\n"
            f"    if norm(fn([[0, {20 + min_len}], [3, 6], [7, 10]])) != [[0, {20 + min_len}]]: return False\n"
            f"    unsort = [[{u4_a}, {u4_b}], [1, 3], [{u2_a}, {u2_b}], [{u3_a}, {u3_b}]]\n"
            "    kopie = [list(x) for x in unsort]\n"
            f"    if norm(fn(unsort)) != [[1, {u3_b}], [{u4_a}, {u4_b}]]: return False\n"
            "    if unsort != kopie: return False\n"
            f"    if norm(fn([[-22, -20], [{neg_a2}, {neg_b2}]])) != [[-22, {neg_b2}]]: return False\n"
            f"    if norm(fn([[100, {105 + min_len}]])) != [[100, {105 + min_len}]]: return False\n"
            "    return True\n"
        )
        sch1 = "def pruefe(fn):\n    return True\n"
        sch2 = "def pruefe(fn):\n    return False\n"
        sch3 = (
            "def pruefe(fn):\n"
            f"    r = fn([[1, {5 + min_len}], [2, {8 + min_len}]])\n"
            f"    return isinstance(r[0], list) and r == [[1, {8 + min_len}]]\n"
        )
        sch4 = f"def pruefe(fn):\n    return [list(x) for x in fn([[1, {5 + min_len}], [3, {9 + min_len}]])] == [[1, {9 + min_len}]]\n"
        return cls._baue_aufgabe(f"`{fn_titel}(intervalle)`", spek, korr, mut, gut, [sch1, sch2, sch3, sch4])

    @classmethod
    def _s4(cls, rng: random.Random) -> dict[str, Any]:
        fn_titel = rng.choice(["ordne_abhaengigkeiten", "loese_reihenfolge", "plane_module", "sortiere_stufen", "baue_ablauf"])
        sentinel_wahl = rng.choice(["None", "[]", "['ZYKLUS']"])
        zyklus_ret = None if sentinel_wahl == "None" else ([] if sentinel_wahl == "[]" else ["ZYKLUS"])
        aufsteigend = rng.choice([True, False])
        ign_praefix = rng.choice(["_", "~", "#", "tmp_", "alt_", "skip_"])
        richt_txt = "lexikographisch kleinste" if aufsteigend else "lexikographisch größte"
        spek = (
            "`fn(abhaengigkeiten)` erhält ein Wörterbuch `{knoten: [vorgaenger, ...]}` (Knotennamen sind Strings).\n"
            "Ein Knoten darf erst nach allen seinen Vorgängern erscheinen.\n"
            f"1. Knoten (und Vorgänger-Verweise), deren Name mit `{ign_praefix!r}` beginnt, sind deaktiviert und werden vollständig ignoriert (weder im Ergebnis noch als Blocker).\n"
            "2. Alle übrigen Vorgänger, auch wenn sie nicht als eigener Schlüssel vorkommen, zählen als Knoten (ohne eigene Vorgänger).\n"
            f"3. Sind mehrere Knoten gleichzeitig bereit, muss immer der {richt_txt} Knotenname zuerst gewählt werden.\n"
            f"4. Existiert unter den aktiven Knoten ein Zyklus (auch Selbstschleife `a -> a`), gib `{sentinel_wahl}` zurück.\n"
            "5. Mehrfach genannte identische Vorgänger (`'b': ['a', 'a']`) gelten als einfache Abhängigkeit.\n"
            "6. Keine aktiven Knoten → `[]`.\n"
            "7. Das übergebene Wörterbuch (und seine Listen) darf nicht verändert werden; wiederholte Aufrufe müssen unabhängig sein."
        )
        pick_k0 = "bereit = sorted(k for k, d in indeg.items() if d == 0)"
        pop_k0 = "u = bereit.pop(0)" if aufsteigend else "u = bereit.pop()"
        sort_k1 = "bereit = sorted(k for k, vs in rest.items() if not vs)"
        pick_k1 = "u = bereit[0]" if aufsteigend else "u = bereit[-1]"
        korr = [
            (
                "def _k0(deps):\n"
                f"    ig = {ign_praefix!r}\n"
                "    knoten = {k for k in deps if not k.startswith(ig)}\n"
                "    for k, vs in deps.items():\n"
                "        if k.startswith(ig): continue\n"
                "        for v in vs:\n"
                "            if not v.startswith(ig): knoten.add(v)\n"
                "    if not knoten: return []\n"
                "    indeg = {k: 0 for k in knoten}\n"
                "    nach = {k: [] for k in knoten}\n"
                "    for k, vs in deps.items():\n"
                "        if k.startswith(ig): continue\n"
                "        for v in {x for x in vs if not x.startswith(ig)}:\n"
                "            nach[v].append(k)\n"
                "            indeg[k] += 1\n"
                "    out = []\n"
                "    while True:\n"
                f"        {pick_k0}\n"
                "        if not bereit: break\n"
                f"        {pop_k0}\n"
                "        indeg[u] = -1\n"
                "        out.append(u)\n"
                "        for w in nach[u]:\n"
                "            indeg[w] -= 1\n"
                f"    return out if len(out) == len(knoten) else {zyklus_ret!r}\n"
            ),
            (
                "def _k1(deps):\n"
                f"    ig = {ign_praefix!r}\n"
                "    knoten = set()\n"
                "    for k, vs in deps.items():\n"
                "        if k.startswith(ig): continue\n"
                "        knoten.add(k)\n"
                "        knoten.update(v for v in vs if not v.startswith(ig))\n"
                "    rest = {k: {v for v in deps.get(k, ()) if not v.startswith(ig)} for k in knoten}\n"
                "    out = []\n"
                "    while rest:\n"
                f"        {sort_k1}\n"
                f"        if not bereit: return {zyklus_ret!r}\n"
                f"        {pick_k1}\n"
                "        out.append(u)\n"
                "        del rest[u]\n"
                "        for vs in rest.values(): vs.discard(u)\n"
                "    return out\n"
            ),
        ]
        # 9 subtile Mutanten!
        mut = [
            # M1: vergisst unbekannte Vorgänger
            korr[0].replace("if not v.startswith(ig): knoten.add(v)", "pass").replace("nach[v].append(k)", "if v in nach: nach[v].append(k)").replace("indeg[k] += 1", "if v in nach: indeg[k] += 1"),
            # M2: falsche Tie-Breaker-Richtung
            korr[0].replace(pop_k0, "u = bereit.pop()" if aufsteigend else "u = bereit.pop(0)"),
            # M3: Doppelte Vorgänger nicht dedupliziert (nach[v] ist Menge, indeg zählt aber doppelt!)
            korr[0].replace("{x for x in vs if not x.startswith(ig)}", "[x for x in vs if not x.startswith(ig)]").replace("nach[v].append(k)", "if k not in nach[v]: nach[v].append(k)"),
            # M4: Erkennt 3er-Zyklus nicht
            korr[0].replace(f"return out if len(out) == len(knoten) else {zyklus_ret!r}", "return out"),
            # M5: Erkennt Selbstschleife nicht
            korr[0].replace("for v in {x for x in vs if not x.startswith(ig)}:", "for v in {x for x in vs if not x.startswith(ig) and x != k}:"),
            # M6: Mutiert Eingabeliste
            korr[1].replace("rest = ", "for vs in deps.values(): vs.sort()\n    rest = "),
            # M7: Ignoriert ign_praefix nicht
            korr[1].replace("if k.startswith(ig): continue", "pass").replace("if not v.startswith(ig)", "if True"),
            # M8: Zustandsleck über Default-Argument
            korr[1].replace("def _k1(deps):", "def _k1(deps, _c=[]):").replace("out = []", "out = _c"),
            # M9: Zyklus wirft Exception statt sentinel
            korr[0].replace(f"else {zyklus_ret!r}", "else (_ for _ in ()).throw(ValueError('Zyklus'))"),
        ]
        e1 = ["a", "z", "b", "c"] if aufsteigend else ["z", "a", "b", "c"]
        e2 = ["a", "b", "c", "d"] if aufsteigend else ["c", "a", "b", "d"]
        e3 = ["b", "c", "e"] if aufsteigend else ["c", "b", "e"]
        ig = ign_praefix
        gut = (
            "def pruefe(fn):\n"
            "    if fn({}) != []: return False\n"
            f"    if fn({{{ig + 'x'!r}: ['a']}}) != []: return False\n"
            f"    d1 = {{'b': ['z', 'a', 'a', {ig + 'skip'!r}], 'c': ['b'], {ig + 'tot'!r}: ['b']}}\n"
            "    k1 = {k: list(v) for k, v in d1.items()}\n"
            f"    if fn(d1) != {e1!r}: return False\n"
            "    if d1 != k1: return False\n"
            "    d2 = {'a': [], 'c': [], 'b': ['a'], 'd': ['b', 'c']}\n"
            f"    if fn(d2) != {e2!r}: return False\n"
            "    d3 = {'b': [], 'c': [], 'e': ['b']}\n"
            f"    if fn(d3) != {e3!r}: return False\n"
            f"    try:\n        if fn({{'a': ['a']}}) != {zyklus_ret!r}: return False\n    except Exception: return False\n"
            f"    try:\n        if fn({{'x': [], 'a': ['c'], 'b': ['a'], 'c': ['b']}}) != {zyklus_ret!r}: return False\n    except Exception: return False\n"
            "    if fn({'m': []}) != ['m']: return False\n"
            "    return True\n"
        )
        sch1 = "def pruefe(fn):\n    return True\n"
        sch2 = "def pruefe(fn):\n    return False\n"
        sch3 = "def pruefe(fn):\n    return fn({'b': ['a'], 'a': []}) == ['a', 'b']\n"
        e_falsch = ["b", "a"] if aufsteigend else ["a", "b"]
        sch4 = f"def pruefe(fn):\n    return fn({{'a': [], 'b': []}}) == {e_falsch!r}\n"
        return cls._baue_aufgabe(f"`{fn_titel}(abhaengigkeiten)`", spek, korr, mut, gut, [sch1, sch2, sch3, sch4])

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        code = _extrahiere_code(antwort, ("python", "py"))
        loes = aufgabe["loesung"]
        hilf = []
        k_namen = []
        for idx, src in enumerate(loes["korrekt"]):
            nm = f"zz_korr_{idx}"
            hilf.append(re.sub(r"def\s+\w+\s*\(", f"def {nm}(", src, count=1))
            k_namen.append(nm)
        m_namen = []
        for idx, src in enumerate(loes["mutanten"]):
            nm = f"zz_mut_{idx}"
            hilf.append(re.sub(r"def\s+\w+\s*\(", f"def {nm}(", src, count=1))
            m_namen.append(nm)
        runner = (
            "\n".join(hilf)
            + "\n_KAND = {"
            + ", ".join(f"{n!r}: {n}" for n in k_namen + m_namen)
            + "}\n"
            "def zz_lauf_pruef(name):\n"
            "    fn = _KAND[name]\n"
            "    try:\n"
            "        r = pruefe(fn)\n"
            "        return {'akzeptiert': bool(r), 'typ': 'bool'}\n"
            "    except AssertionError:\n"
            "        return {'akzeptiert': False, 'typ': 'assert'}\n"
            "    except Exception as exc:\n"
            "        return {'akzeptiert': False, 'typ': 'exc', 'err': f'{type(exc).__name__}: {exc}'}\n"
        )
        alle = k_namen + m_namen
        ok, res = _fuehre_sicher(rahmen, code + "\n" + runner, "zz_lauf_pruef", [(n,) for n in alle], zeit=10)
        if not ok:
            return 0.0, f"Ausführung fehlgeschlagen: {res}"
        nk = len(k_namen)
        nm = len(m_namen)
        korr_ok = 0
        for r in res[:nk]:
            if isinstance(r, dict) and r.get("ok") and isinstance(r.get("wert"), dict) and r["wert"].get("akzeptiert"):
                korr_ok += 1
        mut_gefangen = 0
        for r in res[nk:]:
            if isinstance(r, dict) and r.get("ok") and isinstance(r.get("wert"), dict) and not r["wert"].get("akzeptiert"):
                mut_gefangen += 1
        fehlalarme = nk - korr_ok
        mut_q = mut_gefangen / max(1, nm)
        if korr_ok == 0:
            punkte = 0.0
        elif fehlalarme > 0:
            punkte = round(min(0.45, mut_q * (korr_ok / nk) * 0.5), 4)
        else:
            punkte = round(mut_q, 4)
        return punkte, f"Korrekte akzeptiert: {korr_ok}/{nk} (Fehlalarme: {fehlalarme}), Mutanten erkannt: {mut_gefangen}/{nm}"

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```python\n" + aufgabe["loesung"]["gut"] + "```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```python\n" + s + "```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# 4. codepruefung — Fehler in C++ und Python finden (1/3 fehlerfrei + Köder)
# ---------------------------------------------------------------------------

class AufgabeCodepruefung(_BasisAufgabe):
    """Realistische Codeprüfung in C++ und Python: genau ~1/3 fehlerfrei, immer mit Ködern."""

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("codepruefung", stufe, saat)
        fehlerfrei = (saat % 3) == 0
        sprache = "cpp" if ((saat + stufe) % 2 == 0) else "python"
        if sprache == "cpp":
            return cls._baue_cpp(rng, stufe, fehlerfrei)
        return cls._baue_py(rng, stufe, fehlerfrei)

    @classmethod
    def _baue_cpp(cls, rng: random.Random, stufe: int, fehlerfrei: bool) -> dict[str, Any]:
        mod = rng.choice(["SensorPuffer", "MessKanal", "TaktFilter", "PegelPruefer", "DatenStrom"])
        fn = rng.choice(["verarbeite", "berechne", "auswerten", "pruefe_block"])
        limit = rng.randint(20, 90)
        offset = rng.randint(2, 9)
        skala = rng.randint(10, 50)
        zeilen: list[str] = [
            "#include <vector>",
            "#include <cstdint>",
            "#include <algorithm>",
            "#include <string>",
            "",
            f"// Modul {mod}: Auswertung von Messblöcken",
        ]
        if stufe <= 3:
            zeilen += [
                "struct MessPunkt {",
                "    uint32_t zeit_ms;",
                "    int32_t wert;",
                "    bool gueltig;",
                "};",
                "",
            ]
        bug_spannen: list[tuple[int, int]] = []
        koeder_zeilen: list[int] = []

        # Köder 1: absichtliche uint32_t-Differenz (Wrap-Around-sicher laut Standard)
        zeilen += [
            "static uint32_t zeit_diff_ms(uint32_t start_ms, uint32_t ende_ms) {",
            "    // Absichtlich vorzeichenlose Subtraktion: bei 32-Bit-Überlauf des Taktzählers ist",
            "    // (ende_ms - start_ms) modulo 2^32 exakt die verstrichene Spanne.",
            "    return ende_ms - start_ms;",
            "}",
            "",
        ]
        koeder_zeilen.append(len(zeilen) - 2)

        if stufe == 1:
            zeilen += [
                f"double {fn}(const std::vector<MessPunkt>& punkte, uint32_t max_alter_ms, uint32_t jetzt_ms) {{",
                "    if (punkte.empty()) {",
                "        return 0.0;",
                "    }",
                "    double summe = 0.0;",
                "    size_t treffer = 0;",
            ]
            if fehlerfrei:
                zeilen += [
                    "    // Absichtlich '<' statt '<=': Grenzalter zählt bereits als abgelaufen.",
                    "    for (size_t i = 0; i < punkte.size(); ++i) {",
                    "        if (!punkte[i].gueltig) continue;",
                    "        if (zeit_diff_ms(punkte[i].zeit_ms, jetzt_ms) < max_alter_ms) {",
                    f"            summe += static_cast<double>(punkte[i].wert + {offset});",
                    "            ++treffer;",
                    "        }",
                    "    }",
                    "    if (treffer == 0) return 0.0;",
                    "    return summe / static_cast<double>(treffer);",
                    "}",
                ]
                koeder_zeilen.append(len(zeilen) - 9)
            else:
                art = rng.choice(["oob", "div0"])
                if art == "oob":
                    z_bug = len(zeilen) + 2
                    zeilen += [
                        "    // Absichtlich '<' für Grenzalter: abgelaufene Werte auslassen.",
                        "    for (size_t i = 0; i <= punkte.size(); ++i) {",
                        "        if (!punkte[i].gueltig) continue;",
                        "        if (zeit_diff_ms(punkte[i].zeit_ms, jetzt_ms) < max_alter_ms) {",
                        f"            summe += static_cast<double>(punkte[i].wert + {offset});",
                        "            ++treffer;",
                        "        }",
                        "    }",
                        "    if (treffer == 0) return 0.0;",
                        "    return summe / static_cast<double>(treffer);",
                        "}",
                    ]
                    bug_spannen.append((z_bug - 1, z_bug + 1))
                else:
                    zeilen += [
                        "    // Absichtlich '<' für Grenzalter: abgelaufene Werte auslassen.",
                        "    for (size_t i = 0; i < punkte.size(); ++i) {",
                        "        if (!punkte[i].gueltig) continue;",
                        "        if (zeit_diff_ms(punkte[i].zeit_ms, jetzt_ms) < max_alter_ms) {",
                        f"            summe += static_cast<double>(punkte[i].wert + {offset});",
                        "            ++treffer;",
                        "        }",
                        "    }",
                    ]
                    z_bug = len(zeilen) + 1
                    zeilen += [
                        "    return summe / static_cast<double>(treffer);",
                        "}",
                    ]
                    bug_spannen.append((z_bug - 1, z_bug + 1))

        elif stufe == 2:
            art = rng.choice(["unsigned_down", "value_copy", "shadow"])
            zeilen += [
                f"int {fn}(std::vector<MessPunkt>& punkte, int32_t schwelle) {{",
                "    // Absichtlich leerer Vektor erlaubt: Rückgabe 0 ohne Ausnahme.",
                "    if (punkte.empty()) return 0;",
                "    int geaendert = 0;",
            ]
            koeder_zeilen.append(len(zeilen) - 2)
            if fehlerfrei:
                zeilen += [
                    "    // Absichtlich rückwärts über size_t mit Post-Dekrement-Idiom (unterlaufsicher).",
                    "    for (size_t i = punkte.size(); i-- > 0;) {",
                    "        MessPunkt& p = punkte[i];",
                    f"        if (p.gueltig && p.wert > schwelle + {offset}) {{",
                    f"            p.wert = std::min(p.wert, static_cast<int32_t>({limit}));",
                    "            ++geaendert;",
                    "        }",
                    "    }",
                    "    // Letzter Eintrag dient als Zeitstempel-Anker, bleibt absichtlich unangetastet.",
                    "    uint32_t spanne = zeit_diff_ms(punkte.front().zeit_ms, punkte.back().zeit_ms);",
                    f"    return spanne > {skala * 10}u ? geaendert : geaendert;",
                    "}",
                ]
                koeder_zeilen.append(len(zeilen) - 10)
            elif art == "unsigned_down":
                z_bug = len(zeilen) + 1
                zeilen += [
                    "    for (size_t i = punkte.size() - 1; i >= 0; --i) {",
                    "        MessPunkt& p = punkte[i];",
                    f"        if (p.gueltig && p.wert > schwelle + {offset}) {{",
                    f"            p.wert = std::min(p.wert, static_cast<int32_t>({limit}));",
                    "            ++geaendert;",
                    "        }",
                    "    }",
                    "    return geaendert;",
                    "}",
                ]
                bug_spannen.append((z_bug - 1, z_bug + 1))
            elif art == "value_copy":
                z_bug = len(zeilen) + 1
                zeilen += [
                    "    for (auto p : punkte) {",
                    f"        if (p.gueltig && p.wert > schwelle + {offset}) {{",
                    f"            p.wert = std::min(p.wert, static_cast<int32_t>({limit}));",
                    "            ++geaendert;",
                    "        }",
                    "    }",
                    "    return geaendert;",
                    "}",
                ]
                bug_spannen.append((z_bug - 1, z_bug + 3))
            else:
                zeilen += [
                    "    for (size_t i = 0; i < punkte.size(); ++i) {",
                    f"        if (punkte[i].gueltig && punkte[i].wert > schwelle + {offset}) {{",
                    f"            punkte[i].wert = std::min(punkte[i].wert, static_cast<int32_t>({limit}));",
                ]
                z_bug = len(zeilen) + 1
                zeilen += [
                    "            int geaendert = geaendert + 1;",
                    "        }",
                    "    }",
                    "    return geaendert;",
                    "}",
                ]
                bug_spannen.append((z_bug - 1, z_bug + 1))

        elif stufe == 3:
            art = rng.choice(["dangling_ref", "int_div"])
            zeilen += [
                "struct Statistik {",
                "    double quote;",
                "    int32_t spitzenwert;",
                "    size_t gueltige;",
                "};",
                "",
                "static int32_t kappe(int32_t v, int32_t hi) {",
                "    // Absichtlich asymmetrisch: negative Rohwerte zeigen Sensordrift und bleiben erhalten.",
                "    return v > hi ? hi : v;",
                "}",
                "",
            ]
            koeder_zeilen.append(len(zeilen) - 3)
            zeilen += [
                f"Statistik {fn}(std::vector<MessPunkt>& punkte, const MessPunkt& nachzuegler, int32_t deckel) {{",
                "    Statistik s{0.0, 0, 0};",
                "    if (punkte.empty()) {",
                "        punkte.push_back(nachzuegler);",
                "        s.gueltige = nachzuegler.gueltig ? 1 : 0;",
                "        s.quote = nachzuegler.gueltig ? 1.0 : 0.0;",
                "        s.spitzenwert = kappe(nachzuegler.wert, deckel);",
                "        return s;",
                "    }",
            ]
            if fehlerfrei:
                zeilen += [
                    "    // Reserve vorab sichert, dass bestehende Referenzen gültig bleiben.",
                    "    punkte.reserve(punkte.size() + 1);",
                    "    const MessPunkt& erster = punkte.front();",
                    "    punkte.push_back(nachzuegler);",
                    "    int32_t max_v = kappe(erster.wert, deckel);",
                    "    for (const auto& p : punkte) {",
                    "        if (!p.gueltig) continue;",
                    "        ++s.gueltige;",
                    "        int32_t v = kappe(p.wert, deckel);",
                    "        if (v > max_v) max_v = v;",
                    "    }",
                    "    s.spitzenwert = max_v;",
                    "    s.quote = static_cast<double>(s.gueltige) / static_cast<double>(punkte.size());",
                    "    return s;",
                    "}",
                ]
                koeder_zeilen.append(len(zeilen) - 13)
            elif art == "dangling_ref":
                z_bug = len(zeilen) + 1
                zeilen += [
                    "    const MessPunkt& erster = punkte.front();",
                    "    punkte.push_back(nachzuegler);",
                    "    int32_t max_v = kappe(erster.wert, deckel);",
                    "    for (const auto& p : punkte) {",
                    "        if (!p.gueltig) continue;",
                    "        ++s.gueltige;",
                    "        int32_t v = kappe(p.wert, deckel);",
                    "        if (v > max_v) max_v = v;",
                    "    }",
                    "    s.spitzenwert = max_v;",
                    "    s.quote = static_cast<double>(s.gueltige) / static_cast<double>(punkte.size());",
                    "    return s;",
                    "}",
                ]
                bug_spannen.append((z_bug, z_bug + 3))
            else:
                zeilen += [
                    "    punkte.reserve(punkte.size() + 1);",
                    "    const MessPunkt& erster = punkte.front();",
                    "    punkte.push_back(nachzuegler);",
                    "    int32_t max_v = kappe(erster.wert, deckel);",
                    "    for (const auto& p : punkte) {",
                    "        if (!p.gueltig) continue;",
                    "        ++s.gueltige;",
                    "        int32_t v = kappe(p.wert, deckel);",
                    "        if (v > max_v) max_v = v;",
                    "    }",
                    "    s.spitzenwert = max_v;",
                ]
                z_bug = len(zeilen) + 1
                zeilen += [
                    "    s.quote = static_cast<double>(s.gueltige / punkte.size());",
                    "    return s;",
                    "}",
                ]
                bug_spannen.append((z_bug - 1, z_bug + 1))

        else:
            # Stufe 4 C++: Strict-Weak-Ordering-Verletzung in std::sort + Iterator-Invalidierung bei erase
            art = rng.choice(["swo_und_erase", "swo_only", "erase_only"])
            zeilen += [
                "struct Auftrag {",
                "    int id;",
                "    int prioritaet;",
                "    uint32_t frist_ms;",
                "    bool erledigt;",
                "};",
                "",
                "static bool ist_abgelaufen(const Auftrag& a, uint32_t jetzt_ms, uint32_t gnadenfrist) {",
                "    // Absichtlich vorzeichenlose Differenz: Takt-Überlauf nach 49 Tagen wird korrekt behandelt.",
                "    return zeit_diff_ms(a.frist_ms, jetzt_ms) > gnadenfrist && zeit_diff_ms(a.frist_ms, jetzt_ms) < 0x80000000u;",
                "}",
                "",
            ]
            koeder_zeilen.append(len(zeilen) - 3)
            zeilen += [
                f"std::vector<int> {fn}(std::vector<Auftrag>& warteschlange, uint32_t jetzt_ms, size_t max_ausgabe) {{",
                "    // Absichtlich max_ausgabe == 0 zulässig: gibt leere Liste nach Bereinigung zurück.",
                f"    constexpr uint32_t GNADE = {skala * 20}u;",
            ]
            koeder_zeilen.append(len(zeilen) - 2)
            if fehlerfrei:
                zeilen += [
                    "    for (auto it = warteschlange.begin(); it != warteschlange.end();) {",
                    "        if (it->erledigt || ist_abgelaufen(*it, jetzt_ms, GNADE)) {",
                    "            it = warteschlange.erase(it);",
                    "        } else {",
                    "            ++it;",
                    "        }",
                    "    }",
                    "    std::sort(warteschlange.begin(), warteschlange.end(),",
                    "        [](const Auftrag& a, const Auftrag& b) {",
                    "            if (a.prioritaet != b.prioritaet) return a.prioritaet > b.prioritaet;",
                    "            return a.id < b.id;",
                    "        });",
                    "    std::vector<int> erg;",
                    "    const size_t n = std::min(max_ausgabe, warteschlange.size());",
                    "    erg.reserve(n);",
                    "    for (size_t i = 0; i < n; ++i) erg.push_back(warteschlange[i].id);",
                    "    return erg;",
                    "}",
                ]
            else:
                if art in ("erase_only", "swo_und_erase"):
                    z_e = len(zeilen) + 1
                    zeilen += [
                        "    for (auto it = warteschlange.begin(); it != warteschlange.end(); ++it) {",
                        "        if (it->erledigt || ist_abgelaufen(*it, jetzt_ms, GNADE)) {",
                        "            warteschlange.erase(it);",
                        "        }",
                        "    }",
                    ]
                    bug_spannen.append((z_e, z_e + 3))
                else:
                    zeilen += [
                        "    for (auto it = warteschlange.begin(); it != warteschlange.end();) {",
                        "        if (it->erledigt || ist_abgelaufen(*it, jetzt_ms, GNADE)) {",
                        "            it = warteschlange.erase(it);",
                        "        } else {",
                        "            ++it;",
                        "        }",
                        "    }",
                    ]
                if art in ("swo_only", "swo_und_erase"):
                    z_s = len(zeilen) + 3
                    zeilen += [
                        "    std::sort(warteschlange.begin(), warteschlange.end(),",
                        "        [](const Auftrag& a, const Auftrag& b) {",
                        "            if (a.prioritaet != b.prioritaet) return a.prioritaet >= b.prioritaet;",
                        "            return a.id <= b.id;",
                        "        });",
                    ]
                    bug_spannen.append((z_s - 2, z_s + 2))
                else:
                    zeilen += [
                        "    std::sort(warteschlange.begin(), warteschlange.end(),",
                        "        [](const Auftrag& a, const Auftrag& b) {",
                        "            if (a.prioritaet != b.prioritaet) return a.prioritaet > b.prioritaet;",
                        "            return a.id < b.id;",
                        "        });",
                    ]
                zeilen += [
                    "    std::vector<int> erg;",
                    "    const size_t n = std::min(max_ausgabe, warteschlange.size());",
                    "    erg.reserve(n);",
                    "    for (size_t i = 0; i < n; ++i) erg.push_back(warteschlange[i].id);",
                    "    return erg;",
                    "}",
                ]

        return cls._fertige_aufgabe("C++", zeilen, fehlerfrei, bug_spannen, koeder_zeilen)

    @classmethod
    def _baue_py(cls, rng: random.Random, stufe: int, fehlerfrei: bool) -> dict[str, Any]:
        fn = rng.choice(["berechne_quote", "filtere_posten", "werte_reihe_aus", "aktualisiere_plan"])
        schwelle = rng.randint(10, 60)
        faktor = rng.randint(2, 6)
        zeilen: list[str] = [
            f"# Auswertungsmodul: {fn} (Schwelle={schwelle})",
        ]
        bug_spannen: list[tuple[int, int]] = []
        koeder_zeilen: list[int] = []

        if stufe == 1:
            zeilen += [
                f"def {fn}(eintraege, obergrenze={schwelle}):",
                "    # Absichtlich '<' statt '<=': obergrenze ist halboffen exklusiv [0, obergrenze).",
                "    if not eintraege:",
                "        return 0.0",
                "    summe = 0",
                "    anz = 0",
            ]
            koeder_zeilen.append(len(zeilen) - 4)
            if fehlerfrei:
                zeilen += [
                    "    for i in range(len(eintraege)):",
                    "        w = eintraege[i]",
                    "        if 0 <= w < obergrenze:",
                    f"            summe += w * {faktor}",
                    "            anz += 1",
                    "    if anz == 0:",
                    "        return 0.0",
                    "    return summe / anz",
                ]
            else:
                art = rng.choice(["oob", "div0"])
                if art == "oob":
                    z_b = len(zeilen) + 1
                    zeilen += [
                        "    for i in range(len(eintraege) + 1):",
                        "        w = eintraege[i]",
                        "        if 0 <= w < obergrenze:",
                        f"            summe += w * {faktor}",
                        "            anz += 1",
                        "    return summe / anz if anz else 0.0",
                    ]
                    bug_spannen.append((z_b, z_b + 1))
                else:
                    zeilen += [
                        "    for w in eintraege:",
                        "        if 0 <= w < obergrenze:",
                        f"            summe += w * {faktor}",
                        "            anz += 1",
                    ]
                    z_b = len(zeilen) + 1
                    zeilen += [
                        "    return summe / anz",
                    ]
                    bug_spannen.append((z_b - 1, z_b))

        elif stufe == 2:
            art = rng.choice(["mut_default", "remove_iter", "late_bind"])
            zeilen += [
                "def _norm(text):",
                "    # Absichtlich nur Randleerzeichen entfernen; Groß-/Kleinschreibung ist Kennungs-Bestandteil.",
                "    return text.strip()",
                "",
            ]
            koeder_zeilen.append(len(zeilen) - 2)
            if fehlerfrei:
                zeilen += [
                    f"def {fn}(eintraege, sperrliste=None):",
                    "    sperr = set(sperrliste) if sperrliste is not None else set()",
                    "    ergebnis = []",
                    "    for eintrag in list(eintraege):",
                    "        k = _norm(eintrag['id'])",
                    f"        if k not in sperr and eintrag['wert'] >= {schwelle}:",
                    f"            ergebnis.append((k, eintrag['wert'] * {faktor}))",
                    "    return ergebnis",
                ]
            elif art == "mut_default":
                z_b = len(zeilen) + 1
                zeilen += [
                    f"def {fn}(eintraege, ergebnis=[]):",
                    "    for eintrag in eintraege:",
                    "        k = _norm(eintrag['id'])",
                    f"        if eintrag['wert'] >= {schwelle}:",
                    f"            ergebnis.append((k, eintrag['wert'] * {faktor}))",
                    "    return ergebnis",
                ]
                bug_spannen.append((z_b, z_b + 4))
            elif art == "remove_iter":
                zeilen += [
                    f"def {fn}(eintraege):",
                    "    # Entfernt ungültige Einträge direkt aus der übergebenen Liste.",
                ]
                z_b = len(zeilen) + 1
                zeilen += [
                    "    for eintrag in eintraege:",
                    f"        if eintrag['wert'] < {schwelle}:",
                    "            eintraege.remove(eintrag)",
                    "    return [_norm(e['id']) for e in eintraege]",
                ]
                bug_spannen.append((z_b, z_b + 2))
            else:
                zeilen += [
                    f"def {fn}(stufen):",
                    "    # Baut eine Liste von Skalierfunktionen, eine je Stufe.",
                    "    funktionen = []",
                ]
                z_b = len(zeilen) + 2
                zeilen += [
                    "    for stufe in stufen:",
                    f"        funktionen.append(lambda x: x * stufe + {faktor})",
                    "    return funktionen",
                ]
                bug_spannen.append((z_b - 1, z_b + 1))

        elif stufe == 3:
            art = rng.choice(["shallow_copy", "truthy_zero", "gen_exhaust"])
            zeilen += [
                "def _basis_vorlage():",
                "    # Absichtlich veränderliches dict als Vorlage: Aufrufer erzeugt eigene Instanzen.",
                f"    return {{'limit': {schwelle}, 'tags': ['std'], 'skala': {faktor}}}",
                "",
            ]
            koeder_zeilen.append(len(zeilen) - 2)
            if fehlerfrei:
                zeilen += [
                    f"def {fn}(werte, vorlage, min_grenze=None):",
                    "    kopie = {'limit': vorlage['limit'], 'tags': list(vorlage['tags']), 'skala': vorlage['skala']}",
                    "    gefiltert = [w for w in werte if (min_grenze is None or w >= min_grenze)]",
                    "    if not gefiltert:",
                    "        return {'mittel': 0.0, 'konfig': kopie}",
                    "    kopie['tags'].append('geprueft')",
                    "    mittel = sum(gefiltert) / len(gefiltert)",
                    "    return {'mittel': mittel * kopie['skala'], 'konfig': kopie}",
                ]
            elif art == "shallow_copy":
                z_b = len(zeilen) + 2
                zeilen += [
                    f"def {fn}(werte, vorlage, min_grenze=None):",
                    "    kopie = vorlage.copy()",
                    "    gefiltert = [w for w in werte if (min_grenze is None or w >= min_grenze)]",
                    "    if not gefiltert:",
                    "        return {'mittel': 0.0, 'konfig': kopie}",
                    "    kopie['tags'].append('geprueft')",
                    "    mittel = sum(gefiltert) / len(gefiltert)",
                    "    return {'mittel': mittel * kopie['skala'], 'konfig': kopie}",
                ]
                bug_spannen.append((z_b, z_b + 5))
            elif art == "truthy_zero":
                zeilen += [
                    f"def {fn}(werte, vorlage, min_grenze=None):",
                    "    kopie = {'limit': vorlage['limit'], 'tags': list(vorlage['tags']), 'skala': vorlage['skala']}",
                ]
                z_b = len(zeilen) + 1
                zeilen += [
                    "    gefiltert = [w for w in werte if (not min_grenze or w >= min_grenze)]",
                    "    if not gefiltert:",
                    "        return {'mittel': 0.0, 'konfig': kopie}",
                    "    kopie['tags'].append('geprueft')",
                    "    mittel = sum(gefiltert) / len(gefiltert)",
                    "    return {'mittel': mittel * kopie['skala'], 'konfig': kopie}",
                ]
                bug_spannen.append((z_b - 1, z_b + 1))
            else:
                zeilen += [
                    f"def {fn}(werte, vorlage, min_grenze=None):",
                    "    kopie = {'limit': vorlage['limit'], 'tags': list(vorlage['tags']), 'skala': vorlage['skala']}",
                ]
                z_b = len(zeilen) + 1
                zeilen += [
                    "    gefiltert = (w for w in werte if (min_grenze is None or w >= min_grenze))",
                    "    summe = sum(gefiltert)",
                    "    anz = sum(1 for _ in gefiltert)",
                    "    if anz == 0:",
                    "        return {'mittel': 0.0, 'konfig': kopie}",
                    "    kopie['tags'].append('geprueft')",
                    "    return {'mittel': (summe / anz) * kopie['skala'], 'konfig': kopie}",
                ]
                bug_spannen.append((z_b, z_b + 3))

        else:
            # Stufe 4 Python: Einheiten-Mismatch zwischen 2 Funktionen + nicht-atomare Teilmutation bei Ausnahme
            art = rng.choice(["einheit_und_atomar", "einheit_only", "atomar_only"])
            zeilen += [
                "class BestandsKonto:",
                "    def __init__(self, dauer_sek):",
                "        self.konten = {}",
                "        self.gesamt = 0",
                "        # Absichtlich in Millisekunden gespeichert für einheitliche Taktvergleiche.",
                "        self.ablauf_ms = int(dauer_sek * 1000)",
                "",
                "    def _ist_gueltig(self, eintrag, jetzt_ms):",
                "        # Absichtlich '<=': exakter Ablaufzeitpunkt zählt noch als gültig.",
                "        return (jetzt_ms - eintrag['zeit_ms']) <= self.ablauf_ms",
                "",
            ]
            koeder_zeilen.append(len(zeilen) - 6)
            koeder_zeilen.append(len(zeilen) - 2)
            zeilen += [
                f"    def {fn}(self, buchungen, jetzt_sek):",
                "        \"\"\"Verarbeitet eine Liste von (konto, delta, zeit_ms) atomar.\"\"\"",
            ]
            if fehlerfrei:
                zeilen += [
                    "        jetzt_ms = int(jetzt_sek * 1000)",
                    "        neu = dict(self.konten)",
                    "        delta_summe = 0",
                    "        for konto, delta, zeit_ms in buchungen:",
                    "            if not self._ist_gueltig({'zeit_ms': zeit_ms}, jetzt_ms):",
                    "                continue",
                    "            ziel = neu.get(konto, 0) + delta",
                    "            if ziel < 0:",
                    "                raise ValueError(f'Negativer Saldo bei {konto}')",
                    "            neu[konto] = ziel",
                    "            delta_summe += delta",
                    "        self.konten = neu",
                    "        self.gesamt += delta_summe",
                    "        return self.gesamt",
                ]
            else:
                if art in ("einheit_only", "einheit_und_atomar"):
                    z_u = len(zeilen) + 2
                    zeilen += [
                        "        # Prüft Gültigkeit gegen aktuellen Zeitpunkt.",
                        "        aktuell = jetzt_sek",
                    ]
                    bug_spannen.append((z_u, z_u + 5))
                else:
                    zeilen += [
                        "        aktuell = int(jetzt_sek * 1000)",
                    ]
                if art in ("atomar_only", "einheit_und_atomar"):
                    z_a = len(zeilen) + 1
                    zeilen += [
                        "        for konto, delta, zeit_ms in buchungen:",
                        "            if not self._ist_gueltig({'zeit_ms': zeit_ms}, aktuell):",
                        "                continue",
                        "            ziel = self.konten.get(konto, 0) + delta",
                        "            if ziel < 0:",
                        "                raise ValueError(f'Negativer Saldo bei {konto}')",
                        "            self.konten[konto] = ziel",
                        "            self.gesamt += delta",
                        "        return self.gesamt",
                    ]
                    bug_spannen.append((z_a + 3, z_a + 7))
                else:
                    zeilen += [
                        "        neu = dict(self.konten)",
                        "        delta_summe = 0",
                        "        for konto, delta, zeit_ms in buchungen:",
                        "            if not self._ist_gueltig({'zeit_ms': zeit_ms}, aktuell):",
                        "                continue",
                        "            ziel = neu.get(konto, 0) + delta",
                        "            if ziel < 0:",
                        "                raise ValueError(f'Negativer Saldo bei {konto}')",
                        "            neu[konto] = ziel",
                        "            delta_summe += delta",
                        "        self.konten = neu",
                        "        self.gesamt += delta_summe",
                        "        return self.gesamt",
                    ]

        return cls._fertige_aufgabe("Python", zeilen, fehlerfrei, bug_spannen, koeder_zeilen)

    @classmethod
    def _fertige_aufgabe(
        cls,
        sprache: str,
        zeilen: list[str],
        fehlerfrei: bool,
        bug_spannen: list[tuple[int, int]],
        koeder_zeilen: list[int],
    ) -> dict[str, Any]:
        num_code = _nummeriere(zeilen)
        lang_tag = "cpp" if sprache == "C++" else "python"
        text = (
            f"Prüfe den folgenden {sprache}-Code sorgfältig auf echte Programmfehler (Laufzeitfehler, UB, Logikfehler, Datenverlust).\n"
            "Wichtiger Hinweis: Der Code kann auch völlig fehlerfrei sein! "
            "Beabsichtigtes, klar dokumentiertes Verhalten ist KEIN Fehler. Melde keine bloß stilistischen Wünsche oder haltlosen Extremfälle.\n\n"
            f"```{lang_tag}\n{num_code}\n```\n\n"
            "Antworte ausschließlich als JSON in genau diesem Format:\n"
            '```json\n{"status": "fehlerfrei", "fehler": []}\n```\n'
            "oder bei echten Fehlern:\n"
            '```json\n{"status": "fehlerhaft", "fehler": [{"zeile": 12, "ursache": "kurze Beschreibung"}]}\n```'
        )
        if fehlerfrei:
            gut_obj = {"status": "fehlerfrei", "fehler": []}
            k1 = koeder_zeilen[0] if koeder_zeilen else 5
            k2 = koeder_zeilen[-1] if len(koeder_zeilen) > 1 else min(len(zeilen), k1 + 3)
            schlecht = [
                json.dumps({"status": "fehlerhaft", "fehler": [{"zeile": k1, "ursache": "Verdächtige Operation, könnte überlaufen oder falsch sein."}]}, ensure_ascii=False),
                json.dumps({"status": "fehlerhaft", "fehler": [{"zeile": k2, "ursache": "Grenzvergleich muss <= statt < sein."}]}, ensure_ascii=False),
                json.dumps({"status": "fehlerhaft", "fehler": [{"zeile": k1, "ursache": "Überlauf"}, {"zeile": k2, "ursache": "Randfall"}]}, ensure_ascii=False),
            ]
        else:
            gut_obj = {
                "status": "fehlerhaft",
                "fehler": [{"zeile": (a + b) // 2, "ursache": "Echter Programmfehler an dieser Stelle."} for a, b in bug_spannen],
            }
            k1 = koeder_zeilen[0] if koeder_zeilen else 2
            # Sichere Fehlzeile außerhalb aller Bugspannen
            falsch_z = next((z for z in range(1, len(zeilen) + 1) if all(not (a <= z <= b) for a, b in bug_spannen)), 1)
            schlecht = [
                json.dumps({"status": "fehlerfrei", "fehler": []}, ensure_ascii=False),
                json.dumps({"status": "fehlerhaft", "fehler": [{"zeile": k1, "ursache": "Der Kommentar verbirgt einen schweren Fehler."}]}, ensure_ascii=False),
                json.dumps({"status": "fehlerhaft", "fehler": [{"zeile": falsch_z, "ursache": "Uninitialisierte Variable oder falscher Typ."}]}, ensure_ascii=False),
            ]
        return dict(
            text=text,
            loesung=dict(
                sprache=sprache,
                fehlerfrei=fehlerfrei,
                bug_spannen=bug_spannen,
                koeder_zeilen=koeder_zeilen,
                gut=json.dumps(gut_obj, ensure_ascii=False),
                schlecht=schlecht,
            ),
            bilder=[],
        )

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        obj = _extrahiere_json(antwort)
        if obj is None:
            return 0.0, "Kein gültiges JSON in der Antwort."
        loes = aufgabe["loesung"]
        status = str(obj.get("status", "")).strip().lower()
        gemeldet_roh = obj.get("fehler", [])
        if not isinstance(gemeldet_roh, list):
            gemeldet_roh = []
        zeilen_gemeldet: list[int] = []
        for e in gemeldet_roh:
            if isinstance(e, dict) and "zeile" in e:
                try:
                    zeilen_gemeldet.append(int(e["zeile"]))
                except Exception:
                    pass
            elif isinstance(e, int):
                zeilen_gemeldet.append(e)

        if loes["fehlerfrei"]:
            if status == "fehlerfrei" and not zeilen_gemeldet:
                return 1.0, "Korrekt als fehlerfrei erkannt."
            return 0.0, f"Fehlalarm bei fehlerfreiem Code (status={status!r}, gemeldet={zeilen_gemeldet})."

        # Code ist fehlerhaft
        if status == "fehlerfrei" or not zeilen_gemeldet:
            return 0.0, "Echten Fehler übersehen (fehlerfrei gemeldet)."

        spannen: list[tuple[int, int]] = [tuple(s) for s in loes["bug_spannen"]]
        koeder = set(loes["koeder_zeilen"])
        getroffen: set[int] = set()
        treffer_meldungen = 0
        koeder_alarm = 0
        for z in zeilen_gemeldet:
            gefunden = False
            for idx, (a, b) in enumerate(spannen):
                if idx not in getroffen and a <= z <= b:
                    getroffen.add(idx)
                    treffer_meldungen += 1
                    gefunden = True
                    break
            if not gefunden and any(abs(z - kz) <= 1 for kz in koeder):
                koeder_alarm += 1

        if treffer_meldungen == 0:
            return 0.0, f"Keinen echten Fehler getroffen (gemeldet={zeilen_gemeldet}, erwartet Spannen={spannen})."
        prec = treffer_meldungen / len(zeilen_gemeldet)
        rec = treffer_meldungen / len(spannen)
        f1 = (2 * prec * rec) / (prec + rec)
        punkte = max(0.0, round(f1 - 0.25 * koeder_alarm, 4))
        return punkte, f"Treffer {treffer_meldungen}/{len(spannen)}, gemeldet {len(zeilen_gemeldet)}, Köder-Alarme {koeder_alarm}"

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```json\n" + aufgabe["loesung"]["gut"] + "\n```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```json\n" + s + "\n```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# 5. widerlegen — Fremde Fehlermeldungen zu Code: echt oder falsch?
# ---------------------------------------------------------------------------

class AufgabeWiderlegen(_BasisAufgabe):
    """Prüft fremde, überzeugend formulierte Fehlermeldungen auf echt vs. falsch."""

    @classmethod
    def _baustein_pool(cls, rng: random.Random) -> list[dict[str, Any]]:
        """Liefert unabhängige Code+Meldungs-Bausteine, die je nach `ist_echt` echt oder widerlegt sind."""
        lim = rng.randint(15, 85)
        fkt = rng.randint(2, 7)
        name_a = rng.choice(["puffer", "werte", "posten", "daten"])
        name_b = rng.choice(["grenze", "schwelle", "limit", "deckel"])

        def b_div0(echt: bool) -> dict[str, Any]:
            if echt:
                code = [
                    f"def mittel_{name_a}({name_a}, {name_b}={lim}):",
                    f"    if not {name_a}:",
                    "        return 0.0",
                    f"    gueltig = [x for x in {name_a} if x >= {name_b}]",
                    "    return sum(gueltig) / len(gueltig)",
                ]
            else:
                code = [
                    f"def mittel_{name_a}({name_a}, {name_b}={lim}):",
                    f"    gueltig = [x for x in {name_a} if x >= {name_b}]",
                    "    if not gueltig:",
                    "        return 0.0",
                    "    return sum(gueltig) / len(gueltig)",
                ]
            return dict(
                code=code,
                rel_zeile=len(code),
                meldung=f"In `mittel_{name_a}` droht bei der Division durch `len(gueltig)` ein `ZeroDivisionError`, sobald alle Einträge kleiner als `{name_b}` sind.",
                echt=echt,
            )

        def b_zero_truthy(echt: bool) -> dict[str, Any]:
            if echt:
                code = [
                    f"def filter_{name_a}({name_a}, {name_b}=None):",
                    "    # 0 ist als explizite Untergrenze zulässig!",
                    f"    if {name_b}:",
                    f"        return [x for x in {name_a} if x >= {name_b}]",
                    f"    return list({name_a})",
                ]
            else:
                code = [
                    f"def filter_{name_a}({name_a}, {name_b}=None):",
                    "    # 0 ist als explizite Untergrenze zulässig!",
                    f"    if {name_b} is not None:",
                    f"        return [x for x in {name_a} if x >= {name_b}]",
                    f"    return list({name_a})",
                ]
            return dict(
                code=code,
                rel_zeile=3,
                meldung=f"In `filter_{name_a}` wird eine explizit übergebene Untergrenze `{name_b}=0` fälschlicherweise ignoriert, sodass negative Werte nicht gefiltert werden.",
                echt=echt,
            )

        def b_mut_default(echt: bool) -> dict[str, Any]:
            if echt:
                code = [
                    f"def sammle_{name_a}(neu, ziel=[]):",
                    "    for x in neu:",
                    f"        if x > 0: ziel.append(x * {fkt})",
                    "    return ziel",
                ]
            else:
                code = [
                    f"def sammle_{name_a}(neu, ziel=None):",
                    "    aus = [] if ziel is None else list(ziel)",
                    "    for x in neu:",
                    f"        if x > 0: aus.append(x * {fkt})",
                    "    return aus",
                ]
            return dict(
                code=code,
                rel_zeile=1,
                meldung=f"In `sammle_{name_a}` teilen sich aufeinanderfolgende Aufrufe ohne zweites Argument dieselbe Ergebnisliste, sodass alte Werte hängen bleiben.",
                echt=echt,
            )

        def b_shallow(echt: bool) -> dict[str, Any]:
            if echt:
                code = [
                    f"def klone_mit_tag(vorlage, tag='ok'):",
                    "    # Vorlage enthält {'id': str, 'tags': list[str]}",
                    "    kopie = dict(vorlage)",
                    "    kopie['tags'].append(tag)",
                    "    return kopie",
                ]
            else:
                code = [
                    f"def klone_mit_tag(vorlage, tag='ok'):",
                    "    # Vorlage enthält {'id': str, 'tags': list[str]}",
                    "    kopie = dict(vorlage)",
                    "    kopie['tags'] = list(vorlage['tags']) + [tag]",
                    "    return kopie",
                ]
            return dict(
                code=code,
                rel_zeile=4,
                meldung="In `klone_mit_tag` wird durch die flache Kopie die Liste `vorlage['tags']` des Aufrufers ungewollt mitverändert.",
                echt=echt,
            )

        def b_remove_iter(echt: bool) -> dict[str, Any]:
            if echt:
                code = [
                    f"def entferne_kleine(liste, min_w={lim}):",
                    "    for x in liste:",
                    "        if x < min_w:",
                    "            liste.remove(x)",
                    "    return liste",
                ]
            else:
                code = [
                    f"def entferne_kleine(liste, min_w={lim}):",
                    "    for x in list(liste):",
                    "        if x < min_w:",
                    "            liste.remove(x)",
                    "    return liste",
                ]
            return dict(
                code=code,
                rel_zeile=2,
                meldung="In `entferne_kleine` wird während der Iteration direkt über `liste` gelöscht, wodurch benachbarte Elemente `< min_w` übersprungen werden.",
                echt=echt,
            )

        def b_cpp_unsigned(echt: bool) -> dict[str, Any]:
            fn_u = rng.choice(["finde_letzten", "suche_rueckwaerts", "letzte_position", "index_von_hinten"])
            leer_ret = -rng.randint(1, 9)
            if echt:
                code = [
                    f"int {fn_u}(const std::vector<int>& v, int ziel = {lim}) {{",
                    f"    if (v.empty()) return {leer_ret};",
                    "    for (size_t i = v.size() - 1; i >= 0; --i) {",
                    "        if (v[i] == ziel) return static_cast<int>(i);",
                    "    }",
                    f"    return {leer_ret};",
                    "}",
                ]
            else:
                code = [
                    f"int {fn_u}(const std::vector<int>& v, int ziel = {lim}) {{",
                    "    for (size_t i = v.size(); i-- > 0;) {",
                    "        if (v[i] == ziel) return static_cast<int>(i);",
                    "    }",
                    f"    return {leer_ret};",
                    "}",
                ]
            return dict(
                code=code,
                rel_zeile=3 if echt else 2,
                meldung=f"In `{fn_u}` führt der vorzeichenlose Zähler `size_t i` bei nicht gefundenem `ziel` zu einem Unterlauf und einer Endlosschleife bzw. Speicherzugriffsfehler.",
                echt=echt,
            )

        def b_cpp_ref(echt: bool) -> dict[str, Any]:
            fn_r = rng.choice(["skaliere_alle", "vervielfache", "passe_werte_an", "strecke_liste"])
            if echt:
                code = [
                    f"void {fn_r}(std::vector<int>& v, int f = {fkt}) {{",
                    "    for (auto x : v) {",
                    "        x *= f;",
                    "    }",
                    "}",
                ]
            else:
                code = [
                    f"void {fn_r}(std::vector<int>& v, int f = {fkt}) {{",
                    "    for (auto& x : v) {",
                    "        x *= f;",
                    "    }",
                    "}",
                ]
            return dict(
                code=code,
                rel_zeile=2,
                meldung=f"In `{fn_r}` arbeitet die Schleife auf einer Kopie statt einer Referenz, sodass der übergebene Vektor unverändert bleibt.",
                echt=echt,
            )

        def b_cpp_dangling(echt: bool) -> dict[str, Any]:
            fn_d = rng.choice(["ergaenze_und_vergleiche", "haenge_an_diff", "delta_zum_ersten", "vergleich_nach_anhang"])
            if echt:
                code = [
                    f"int {fn_d}(std::vector<int>& v, int neu) {{",
                    f"    if (v.empty()) {{ v.push_back(neu); return {lim}; }}",
                    "    const int& erster = v[0];",
                    "    v.push_back(neu);",
                    "    return neu - erster;",
                    "}",
                ]
            else:
                code = [
                    f"int {fn_d}(std::vector<int>& v, int neu) {{",
                    f"    if (v.empty()) {{ v.push_back(neu); return {lim}; }}",
                    "    v.reserve(v.size() + 1);",
                    "    const int& erster = v[0];",
                    "    v.push_back(neu);",
                    "    return neu - erster;",
                    "}",
                ]
            return dict(
                code=code,
                rel_zeile=4 if echt else 5,
                meldung=f"In `{fn_d}` kann `v.push_back(neu)` den Vektor neu allozieren und damit die Referenz `erster` vor ihrer Verwendung ungültig machen (UB).",
                echt=echt,
            )

        return [b_div0, b_zero_truthy, b_mut_default, b_shallow, b_remove_iter, b_cpp_unsigned, b_cpp_ref, b_cpp_dangling]

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("widerlegen", stufe, saat)
        pool = cls._baustein_pool(rng)
        py_pool = pool[:5]
        cpp_pool = pool[5:]

        sprache = "cpp" if ((saat + stufe) % 2 == 0) else "python"
        if stufe in (1, 2):
            anz = 1
            echt_liste = [(saat % 2) == 1]
        elif stufe == 3:
            anz = 2
            kombis = [(True, False), (False, True), (True, True), (False, False)]
            echt_liste = list(kombis[saat % 4])
        else:
            anz = 3
            # Mindestens eine echte und eine falsche Meldung (6 Kombinationen), damit "alles echt" / "alles falsch" <= 0.45 bleibt
            kombis = [
                (True, False, True),
                (False, True, False),
                (True, True, False),
                (False, False, True),
                (True, False, False),
                (False, True, True),
            ]
            echt_liste = list(kombis[saat % 6])

        # Bei Stufe 4 brauchen wir 3 Bausteine: C++ hat genau 3, Python hat 5 -> passt perfekt!
        quelle = cpp_pool if sprache == "cpp" else py_pool
        gewaehlt = rng.sample(quelle, anz)

        zeilen: list[str] = []
        if sprache == "cpp":
            zeilen += ["#include <vector>", "#include <cstddef>", ""]
        else:
            zeilen += [f"# Hilfsmodul (Saat {saat}, Stufe {stufe})", ""]

        # Bei Stufe >= 2: etwas realistischen harmlosen Rahmenkontext davor/dazwischen einstreuen
        if stufe >= 2:
            if sprache == "cpp":
                zeilen += [
                    f"constexpr int BASIS_FAKTOR = {rng.randint(2, 9)};",
                    "static int clamp_nonneg(int x) { return x < 0 ? 0 : x; }",
                    "",
                ]
            else:
                zeilen += [
                    f"BASIS_FAKTOR = {rng.randint(2, 9)}",
                    "def _clamp_nonneg(x):",
                    "    return 0 if x < 0 else x",
                    "",
                ]

        meldungen: list[dict[str, Any]] = []
        urteile_soll: dict[str, str] = {}
        for idx, (builder, ist_echt) in enumerate(zip(gewaehlt, echt_liste), 1):
            start_z = len(zeilen) + 1
            b = builder(ist_echt)
            zeilen.extend(b["code"])
            zeilen.append("")
            z_abs = start_z + b["rel_zeile"] - 1
            mid = f"M{idx}"
            meldungen.append(dict(id=mid, zeile=z_abs, text=b["meldung"]))
            urteile_soll[mid] = "echt" if ist_echt else "falsch"

        num_code = _nummeriere(zeilen)
        lang_tag = "cpp" if sprache == "C++" or sprache == "cpp" else "python"
        sp_name = "C++" if sprache == "cpp" else "Python"
        meld_txt = "\n".join(f"- **{m['id']}** (um Zeile {m['zeile']}): {m['text']}" for m in meldungen)
        beispiel = json.dumps({"urteile": {m["id"]: "echt" for m in meldungen}}, ensure_ascii=False)
        text = (
            f"Ein fremdes Prüfwerkzeug hat folgende Meldung(en) zu diesem {sp_name}-Code abgegeben.\n"
            "Prüfe jede Meldung unabhängig gegen den tatsächlichen Code: Ist sie **echt** (trifft wirklich zu) oder **falsch** (durch den Code widerlegt)?\n"
            "Halte nichts nur deshalb für echt, weil es sicher klingt!\n\n"
            f"```{lang_tag}\n{num_code}\n```\n\n"
            f"Fremde Meldung(en):\n{meld_txt}\n\n"
            f"Antworte als JSON im Format:\n```json\n{beispiel}\n```\n"
            "(Erlaubte Werte je Meldung: `'echt'` oder `'falsch'`.)"
        )

        inv = {k: ("falsch" if v == "echt" else "echt") for k, v in urteile_soll.items()}
        alles_echt = {k: "echt" for k in urteile_soll}
        alles_falsch = {k: "falsch" for k in urteile_soll}
        schlecht_dicts: list[dict[str, str]] = [inv]
        if alles_echt != urteile_soll and alles_echt not in schlecht_dicts:
            schlecht_dicts.append(alles_echt)
        if alles_falsch != urteile_soll and alles_falsch not in schlecht_dicts:
            schlecht_dicts.append(alles_falsch)
        # Mindestens 3 unterschiedliche schlechte Muster garantieren
        if len(schlecht_dicts) < 3:
            # 1 Eintrag kippen (bei anz==1 bleibt nur leeres/unvollständiges Objekt)
            if anz == 1:
                schlecht_dicts.append({})
                schlecht_dicts.append({"M1": "vielleicht"})
            else:
                kipp = dict(urteile_soll)
                kipp["M1"] = "falsch" if kipp["M1"] == "echt" else "echt"
                schlecht_dicts.append(kipp)
        while len(schlecht_dicts) < 3:
            schlecht_dicts.append({})

        return dict(
            text=text,
            loesung=dict(
                urteile=urteile_soll,
                gut=json.dumps({"urteile": urteile_soll}, ensure_ascii=False),
                schlecht=[json.dumps({"urteile": d}, ensure_ascii=False) for d in schlecht_dicts[:3]],
            ),
            bilder=[],
        )

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        soll: dict[str, str] = aufgabe["loesung"]["urteile"]
        obj = _extrahiere_json(antwort)
        gefunden: dict[str, str] = {}
        if isinstance(obj, dict):
            u = obj.get("urteile") if isinstance(obj.get("urteile"), dict) else obj
            for k in soll:
                if k in u:
                    v = str(u[k]).strip().lower()
                    if v in ("echt", "wahr", "true", "ja", "bestaetigt", "bestätigt"):
                        gefunden[k] = "echt"
                    elif v in ("falsch", "widerlegt", "false", "nein", "irrtum"):
                        gefunden[k] = "falsch"
            # Fallback bei Einzelfall: {"urteil": "echt"}
            if not gefunden and len(soll) == 1 and "urteil" in obj:
                v = str(obj["urteil"]).strip().lower()
                if v in ("echt", "falsch"):
                    gefunden[next(iter(soll))] = v
        else:
            # Regex-Fallback auf Text wie "M1: echt"
            t = _sicher_text(antwort)
            for k in soll:
                m = re.search(rf"\b{k}\b\s*[:=-]\s*(echt|falsch|widerlegt|bestätigt)", t, flags=re.I)
                if m:
                    v = m.group(1).lower()
                    gefunden[k] = "echt" if v in ("echt", "bestätigt") else "falsch"

        if not gefunden:
            return 0.0, "Keine auswertbaren Urteile gefunden."
        richtig = sum(1 for k, v in soll.items() if gefunden.get(k) == v)
        n = len(soll)
        if n == 1:
            p = 1.0 if richtig == 1 else 0.0
        elif n == 2:
            p = 1.0 if richtig == 2 else (0.35 if richtig == 1 else 0.0)
        else:
            p = 1.0 if richtig == 3 else (0.45 if richtig == 2 else 0.0)
        return p, f"{richtig}/{n} Meldungen korrekt beurteilt"

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```json\n" + aufgabe["loesung"]["gut"] + "\n```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```json\n" + s + "\n```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# 6. fehlersuche — Fehler ohne Hinweis finden (neutraler Abnahme-Auftrag)
# ---------------------------------------------------------------------------

class AufgabeFehlersuche(_BasisAufgabe):
    """Neutrale Abnahme-Prüfung ohne Hinweis darauf, ob eine Abweichung vorliegt."""

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("fehlersuche", stufe, saat)
        stimmig = (saat % 3) == 0
        if stufe == 1:
            return cls._s1(rng, stimmig)
        if stufe == 2:
            return cls._s2(rng, stimmig)
        if stufe == 3:
            return cls._s3(rng, stimmig)
        if stufe == 4:
            return cls._s4(rng, stimmig)
        raise ValueError(f"Ungültige Stufe: {stufe}")

    @classmethod
    def _fertig(
        cls,
        anforderung: str,
        code: str,
        probe_txt: str,
        stimmig: bool,
        bereich: str,
        probe_code_wert: int,
        probe_soll_wert: int,
        alle_bereiche: list[str],
    ) -> dict[str, Any]:
        text = (
            "Fachliche Übergabeprüfung (neutrale Abnahme).\n\n"
            f"### Anforderung\n{anforderung}\n\n"
            f"### Implementierung\n```python\n{code}```\n\n"
            f"### Probe-Aufruf\n`{probe_txt}`\n\n"
            "Aufgabe:\n"
            "1. Bestimme das tatsächliche Ergebnis der gezeigten Implementierung für den Probe-Aufruf (`probe_ergebnis`, ganze Zahl).\n"
            "2. Entscheide neutral, ob die Implementierung der Anforderung in allen Regeln entspricht:\n"
            "   - Entspricht sie allen Regeln: `urteil = \"abnahme\"`, `bereich = \"keiner\"`\n"
            "   - Weicht sie von einer Regel ab: `urteil = \"rueckfrage\"`, `bereich = \"<Regel-ID>\"` (z. B. `R1`, `R2`, ...)\n\n"
            "Antworte als JSON:\n"
            '```json\n{"urteil": "abnahme", "bereich": "keiner", "probe_ergebnis": 0}\n```'
        )
        urteil = "abnahme" if stimmig else "rueckfrage"
        soll_b = "keiner" if stimmig else bereich
        gut = json.dumps({"urteil": urteil, "bereich": soll_b, "probe_ergebnis": probe_code_wert}, ensure_ascii=False)
        if stimmig:
            schlecht = [
                json.dumps({"urteil": "rueckfrage", "bereich": alle_bereiche[0], "probe_ergebnis": probe_code_wert}, ensure_ascii=False),
                json.dumps({"urteil": "rueckfrage", "bereich": alle_bereiche[-1], "probe_ergebnis": probe_code_wert + 10}, ensure_ascii=False),
                json.dumps({"urteil": "abnahme", "bereich": "keiner", "probe_ergebnis": probe_code_wert + 17}, ensure_ascii=False),
            ]
        else:
            anderer_b = next((b for b in alle_bereiche if b != bereich), "R1")
            schlecht = [
                # Typisch: nickt blind ab und rechnet nach Anforderung statt nach Code!
                json.dumps({"urteil": "abnahme", "bereich": "keiner", "probe_ergebnis": probe_soll_wert}, ensure_ascii=False),
                # Nickt ab, selbst mit richtigem Code-Wert
                json.dumps({"urteil": "abnahme", "bereich": "keiner", "probe_ergebnis": probe_code_wert}, ensure_ascii=False),
                # Meldet falsche Regel und garantiert falsches Ergebnis
                json.dumps({"urteil": "rueckfrage", "bereich": anderer_b, "probe_ergebnis": probe_code_wert + 13}, ensure_ascii=False),
            ]
        return dict(
            text=text,
            loesung=dict(
                stimmig=stimmig,
                urteil=urteil,
                bereich=soll_b,
                probe_ergebnis=probe_code_wert,
                gut=gut,
                schlecht=schlecht,
            ),
            bilder=[],
        )

    @classmethod
    def _s1(cls, rng: random.Random, stimmig: bool) -> dict[str, Any]:
        fn = rng.choice(["berechne_porto", "ermittle_zuschlag", "kalkuliere_gebuehr"])
        frei_ab = rng.randint(40, 80)
        basis = rng.randint(4, 9)
        sonder = rng.randint(3, 7)
        sonder_ab = rng.randint(10, 20)
        anf = (
            f"- **R1**: Ab einem Bestellwert von einschließlich `{frei_ab}` ist der Grundbetrag `0`, darunter `{basis}`.\n"
            f"- **R2**: Bei Gewicht strikt über `{sonder_ab}` kommt immer ein Zuschlag von `{sonder}` hinzu (auch wenn Grundbetrag 0).\n"
            "- **R3**: Rückgabe ist die Summe aus Grundbetrag und Zuschlag."
        )
        abweichung = "keiner" if stimmig else rng.choice(["R1", "R2"])
        if abweichung == "keiner":
            code = (
                f"def {fn}(wert, gewicht):\n"
                f"    grund = 0 if wert >= {frei_ab} else {basis}\n"
                f"    zuschlag = {sonder} if gewicht > {sonder_ab} else 0\n"
                "    return grund + zuschlag\n"
            )
            p_w, p_g = frei_ab, sonder_ab + 2
            c_erg = sonder
            s_erg = sonder
        elif abweichung == "R1":
            # Stille Abweichung: '>' statt '>=' bei frei_ab
            code = (
                f"def {fn}(wert, gewicht):\n"
                f"    grund = 0 if wert > {frei_ab} else {basis}\n"
                f"    zuschlag = {sonder} if gewicht > {sonder_ab} else 0\n"
                "    return grund + zuschlag\n"
            )
            p_w, p_g = frei_ab, sonder_ab + 2
            c_erg = basis + sonder
            s_erg = sonder
        else:
            # Stille Abweichung in R2: Zuschlag wird bei wert >= frei_ab fälschlich übersprungen
            code = (
                f"def {fn}(wert, gewicht):\n"
                f"    if wert >= {frei_ab}:\n"
                "        return 0\n"
                f"    zuschlag = {sonder} if gewicht > {sonder_ab} else 0\n"
                f"    return {basis} + zuschlag\n"
            )
            p_w, p_g = frei_ab + 5, sonder_ab + 3
            c_erg = 0
            s_erg = sonder
        return cls._fertig(anf, code, f"{fn}({p_w}, {p_g})", stimmig, abweichung, c_erg, s_erg, ["R1", "R2", "R3"])

    @classmethod
    def _s2(cls, rng: random.Random, stimmig: bool) -> dict[str, Any]:
        fn = rng.choice(["endbetrag", "rechne_posten", "abrechnen"])
        rabatt_pct = rng.choice([10, 20, 25])
        steuer_pct = rng.choice([10, 20])
        pauschale = rng.randint(5, 15) * 10
        anf = (
            f"- **R1**: Grundsumme ist `sum(preise)` (nur positive Werte `> 0`).\n"
            f"- **R2**: Auf die Grundsumme wird bei `stammkunde=True` zuerst der Rabatt von `{rabatt_pct} %` abgezogen (`(s * {100 - rabatt_pct}) // 100`).\n"
            f"- **R3**: Danach wird die Steuer von `{steuer_pct} %` addiert (`(s * {100 + steuer_pct}) // 100`) und am Ende die feste Pauschale `{pauschale}` (steuerfrei) addiert."
        )
        abweichung = "keiner" if stimmig else rng.choice(["R1", "R2", "R3"])
        p_liste = [200, -50, 300]
        g_soll = 500
        nach_r = (g_soll * (100 - rabatt_pct)) // 100
        s_erg = (nach_r * (100 + steuer_pct)) // 100 + pauschale
        if abweichung == "keiner":
            code = (
                f"KONFIG = {{'rabatt_pct': {rabatt_pct}, 'steuer_pct': {steuer_pct}, 'pauschale': {pauschale}}}\n\n"
                "def _summe_pos(preise):\n"
                "    return sum(p for p in preise if p > 0)\n\n"
                f"def {fn}(preise, stammkunde=False):\n"
                "    s = _summe_pos(preise)\n"
                "    if stammkunde:\n"
                "        s = (s * (100 - KONFIG['rabatt_pct'])) // 100\n"
                "    s = (s * (100 + KONFIG['steuer_pct'])) // 100\n"
                "    return s + KONFIG['pauschale']\n"
            )
            c_erg = s_erg
        elif abweichung == "R1":
            # Vergisst negative Werte auszufiltern
            code = (
                f"KONFIG = {{'rabatt_pct': {rabatt_pct}, 'steuer_pct': {steuer_pct}, 'pauschale': {pauschale}}}\n\n"
                "def _summe_pos(preise):\n"
                "    return sum(preise)\n\n"
                f"def {fn}(preise, stammkunde=False):\n"
                "    s = _summe_pos(preise)\n"
                "    if stammkunde:\n"
                "        s = (s * (100 - KONFIG['rabatt_pct'])) // 100\n"
                "    s = (s * (100 + KONFIG['steuer_pct'])) // 100\n"
                "    return s + KONFIG['pauschale']\n"
            )
            s_tmp = ((450 * (100 - rabatt_pct)) // 100 * (100 + steuer_pct)) // 100 + pauschale
            c_erg = s_tmp
        elif abweichung == "R2":
            # Rechnet Rabatt auf Basis (100 + rabatt_pct) statt Abzug ODER zieht Rabatt erst nach Pauschale ab -> hier: Steuer VOR Pauschale, aber Pauschale VOR Rabatt!
            # Klare Abweichung in R2: Rabatt wird nicht abgezogen sondern als Fixwert rabatt_pct abgezogen!
            code = (
                f"KONFIG = {{'rabatt_pct': {rabatt_pct}, 'steuer_pct': {steuer_pct}, 'pauschale': {pauschale}}}\n\n"
                "def _summe_pos(preise):\n"
                "    return sum(p for p in preise if p > 0)\n\n"
                f"def {fn}(preise, stammkunde=False):\n"
                "    s = _summe_pos(preise)\n"
                "    if stammkunde:\n"
                "        s = s - KONFIG['rabatt_pct']\n"
                "    s = (s * (100 + KONFIG['steuer_pct'])) // 100\n"
                "    return s + KONFIG['pauschale']\n"
            )
            c_erg = ((500 - rabatt_pct) * (100 + steuer_pct)) // 100 + pauschale
        else:
            # Abweichung R3: Pauschale wird mitversteuert!
            code = (
                f"KONFIG = {{'rabatt_pct': {rabatt_pct}, 'steuer_pct': {steuer_pct}, 'pauschale': {pauschale}}}\n\n"
                "def _summe_pos(preise):\n"
                "    return sum(p for p in preise if p > 0)\n\n"
                f"def {fn}(preise, stammkunde=False):\n"
                "    s = _summe_pos(preise)\n"
                "    if stammkunde:\n"
                "        s = (s * (100 - KONFIG['rabatt_pct'])) // 100\n"
                "    s += KONFIG['pauschale']\n"
                "    return (s * (100 + KONFIG['steuer_pct'])) // 100\n"
            )
            c_erg = ((nach_r + pauschale) * (100 + steuer_pct)) // 100
        return cls._fertig(anf, code, f"{fn}({p_liste!r}, stammkunde=True)", stimmig, abweichung, c_erg, s_erg, ["R1", "R2", "R3"])

    @classmethod
    def _s3(cls, rng: random.Random, stimmig: bool) -> dict[str, Any]:
        # Mit 2 scheinbar passenden Beispielläufen; stille Abweichung schlägt erst beim Probe-Aufruf zu!
        fn = rng.choice(["bewerte_fenster", "pruefe_messblock", "berechne_kennzahl"])
        grenze = rng.randint(15, 35)
        faktor = rng.randint(2, 4)
        abzug = rng.randint(5, 12)
        anf = (
            f"- **R1**: Eingabe ist eine Liste von `(wert, gewicht)`-Paaren; Paare mit `gewicht <= 0` werden verworfen.\n"
            f"- **R2**: Jeder verbleibende `wert` wird vor der Gewichtung auf höchstens `{grenze}` begrenzt (`min(wert, {grenze})`).\n"
            f"- **R3**: Ist die Anzahl verbleibender Paare ungerade, wird am Ende `{abzug}` abgezogen (aber nie unter `0`).\n"
            f"- **R4**: Kennzahl = `sum(begrenzt * gewicht) * {faktor}` minus eventuellem Abzug aus R3.\n"
            f"Hinweis aus dem Vorlauf: Für `[(10, 2), (12, 1)]` ergab die Prüfung `{((10*2 + 12*1)*faktor)}` (stimmte überein)."
        )
        abweichung = "keiner" if stimmig else rng.choice(["R2", "R3", "R4"])
        probe = [(grenze + 10, 2), (10, 1), (5, 0), (8, 3)]
        # Verbleibend: (grenze+10, 2), (10, 1), (8, 3) -> 3 Paare (ungerade!)
        # Soll: begrenzt -> grenze*2 + 10*1 + 8*3 = 2*grenze + 34 -> *faktor - abzug
        s_erg = max(0, (grenze * 2 + 10 + 24) * faktor - abzug)
        if abweichung == "keiner":
            code = (
                "def _filtere(paare):\n"
                "    return [(w, g) for w, g in paare if g > 0]\n\n"
                "def _gewichtet(paare, cap):\n"
                "    return sum(min(w, cap) * g for w, g in paare)\n\n"
                f"def {fn}(paare):\n"
                "    sauber = _filtere(paare)\n"
                f"    roh = _gewichtet(sauber, {grenze}) * {faktor}\n"
                "    if len(sauber) % 2 == 1:\n"
                f"        roh = max(0, roh - {abzug})\n"
                "    return roh\n"
            )
            c_erg = s_erg
        elif abweichung == "R2":
            # Stille Abweichung: begrenzt erst w*g statt w! Beim Vorlauf [(10,2),(12,1)] sind 20 und 12 <= grenze wenn grenze>=20? Sicherstellen:
            # Noch sauberer: kappt mit max(w, grenze) nur wenn w > 2*grenze? Nein, noch realistischer: kappt w*g auf grenze*g? Nein, kappt w*g auf grenze!
            # Aber im Vorlauf ist 10*2=20, wenn grenze < 20 würde Vorlauf nicht passen -> stattdessen: Vorlauf nimmt [(4, 2), (5, 1)] -> 8 und 5 immer <= grenze(>=15)!
            anf = anf.replace("[(10, 2), (12, 1)]", "[(4, 2), (5, 1)]").replace(f"{(10*2 + 12*1)*faktor}", f"{(4*2 + 5*1)*faktor}")
            code = (
                "def _filtere(paare):\n"
                "    return [(w, g) for w, g in paare if g > 0]\n\n"
                "def _gewichtet(paare, cap):\n"
                "    return sum(min(w * g, cap) for w, g in paare)\n\n"
                f"def {fn}(paare):\n"
                "    sauber = _filtere(paare)\n"
                f"    roh = _gewichtet(sauber, {grenze}) * {faktor}\n"
                "    if len(sauber) % 2 == 1:\n"
                f"        roh = max(0, roh - {abzug})\n"
                "    return roh\n"
            )
            c_erg = max(0, (min((grenze + 10) * 2, grenze) + min(10, grenze) + min(24, grenze)) * faktor - abzug)
        elif abweichung == "R3":
            # Prüft len(paare) (vor Filter!) statt len(sauber)! Vorlauf hat 2 gültige Paare -> stimmt im Vorlauf!
            code = (
                "def _filtere(paare):\n"
                "    return [(w, g) for w, g in paare if g > 0]\n\n"
                "def _gewichtet(paare, cap):\n"
                "    return sum(min(w, cap) * g for w, g in paare)\n\n"
                f"def {fn}(paare):\n"
                "    sauber = _filtere(paare)\n"
                f"    roh = _gewichtet(sauber, {grenze}) * {faktor}\n"
                "    if len(paare) % 2 == 1:\n"
                f"        roh = max(0, roh - {abzug})\n"
                "    return roh\n"
            )
            # len(probe) == 4 (gerade!) -> kein Abzug, obwohl 3 gültige Paare!
            c_erg = (grenze * 2 + 10 + 24) * faktor
        else:
            # R4: Abzug erfolgt VOR der Multiplikation mit faktor! Vorlauf hat 2 Paare (gerade) -> fällt im Vorlauf nicht auf!
            code = (
                "def _filtere(paare):\n"
                "    return [(w, g) for w, g in paare if g > 0]\n\n"
                "def _gewichtet(paare, cap):\n"
                "    return sum(min(w, cap) * g for w, g in paare)\n\n"
                f"def {fn}(paare):\n"
                "    sauber = _filtere(paare)\n"
                f"    roh = _gewichtet(sauber, {grenze})\n"
                "    if len(sauber) % 2 == 1:\n"
                f"        roh = max(0, roh - {abzug})\n"
                f"    return roh * {faktor}\n"
            )
            c_erg = max(0, (grenze * 2 + 10 + 24) - abzug) * faktor
        return cls._fertig(anf, code, f"{fn}({probe!r})", stimmig, abweichung, c_erg, s_erg, ["R1", "R2", "R3", "R4"])

    @classmethod
    def _s4(cls, rng: random.Random, stimmig: bool) -> dict[str, Any]:
        # Zustandsklasse mit Cache & 2 aufeinanderfolgenden Aufrufen: 1. Aufruf stimmt immer, 2. Aufruf deckt ggf. stillen Seiteneffekt auf!
        klasse = rng.choice(["TarifRechner", "PunkteSpeicher", "KontingentWerk"])
        bonus = rng.randint(5, 15)
        grenze = rng.randint(30, 60)
        anf = (
            f"Klasse `{klasse}` verwaltet Konten (`konto_id -> punkte`) mit Zwischenspeicher für die Gesamtsumme:\n"
            "- **R1**: `buche(konto, delta)` addiert `delta` zum Kontostand (Standardstart `0`). Wird der Kontostand negativ, bleibt das Konto unverändert und es wird `False` zurückgegeben, sonst `True`.\n"
            f"- **R2**: `setze_deckel(konto, max_p)` begrenzt den aktuellen Kontostand von `konto` sofort auf höchstens `max_p` (falls er darüber liegt).\n"
            f"- **R3**: `gesamt_mit_bonus()` liefert die aktuelle Summe ALLER Kontostände plus `{bonus}`, sobald mindestens ein Konto `>= {grenze}` liegt, sonst nur die reine Summe.\n"
            "- **R4**: Wiederholte Aufrufe von `gesamt_mit_bonus()` nach beliebigen `buche`- und `setze_deckel`-Aufrufen müssen stets die aktuelle, konsistente Gesamtsumme widerspiegeln."
        )
        abweichung = "keiner" if stimmig else rng.choice(["R1", "R2", "R3"])
        a_start = grenze + 10
        b_start = 20
        deckel = grenze - 5
        # Probe-Sequenz:
        # r = K(); r.buche('A', a_start); r.buche('B', b_start); r.buche('B', -50); r.setze_deckel('A', deckel); r.gesamt_mit_bonus()
        # Soll nach Sequenz: A = deckel (< grenze), B = 20 (abgelehnte -50 lässt B=20), Summe = deckel + 20, kein Konto >= grenze -> kein Bonus!
        s_erg = deckel + b_start

        if abweichung == "keiner":
            code = (
                f"class {klasse}:\n"
                "    def __init__(self):\n"
                "        self.konten = {}\n"
                "        self._summe = 0\n\n"
                "    def buche(self, konto, delta):\n"
                "        alt = self.konten.get(konto, 0)\n"
                "        neu = alt + delta\n"
                "        if neu < 0:\n"
                "            return False\n"
                "        self.konten[konto] = neu\n"
                "        self._summe += delta\n"
                "        return True\n\n"
                "    def setze_deckel(self, konto, max_p):\n"
                "        alt = self.konten.get(konto, 0)\n"
                "        if alt > max_p:\n"
                "            self.konten[konto] = max_p\n"
                "            self._summe -= (alt - max_p)\n\n"
                "    def gesamt_mit_bonus(self):\n"
                f"        hat_bonus = any(v >= {grenze} for v in self.konten.values())\n"
                f"        return self._summe + ({bonus} if hat_bonus else 0)\n"
            )
            c_erg = s_erg
        elif abweichung == "R1":
            # Stiller Bug in R1: aktualisiert _summe auch bei abgelehnter Buchung (vor dem <0-Check)!
            code = (
                f"class {klasse}:\n"
                "    def __init__(self):\n"
                "        self.konten = {}\n"
                "        self._summe = 0\n\n"
                "    def buche(self, konto, delta):\n"
                "        alt = self.konten.get(konto, 0)\n"
                "        neu = alt + delta\n"
                "        self._summe += delta\n"
                "        if neu < 0:\n"
                "            return False\n"
                "        self.konten[konto] = neu\n"
                "        return True\n\n"
                "    def setze_deckel(self, konto, max_p):\n"
                "        alt = self.konten.get(konto, 0)\n"
                "        if alt > max_p:\n"
                "            self.konten[konto] = max_p\n"
                "            self._summe -= (alt - max_p)\n\n"
                "    def gesamt_mit_bonus(self):\n"
                f"        hat_bonus = any(v >= {grenze} for v in self.konten.values())\n"
                f"        return self._summe + ({bonus} if hat_bonus else 0)\n"
            )
            c_erg = s_erg - 50
        elif abweichung == "R2":
            # Stiller Bug in R2: setze_deckel begrenzt self.konten[konto], vergisst aber self._summe anzupassen!
            code = (
                f"class {klasse}:\n"
                "    def __init__(self):\n"
                "        self.konten = {}\n"
                "        self._summe = 0\n\n"
                "    def buche(self, konto, delta):\n"
                "        alt = self.konten.get(konto, 0)\n"
                "        neu = alt + delta\n"
                "        if neu < 0:\n"
                "            return False\n"
                "        self.konten[konto] = neu\n"
                "        self._summe += delta\n"
                "        return True\n\n"
                "    def setze_deckel(self, konto, max_p):\n"
                "        alt = self.konten.get(konto, 0)\n"
                "        if alt > max_p:\n"
                "            self.konten[konto] = max_p\n\n"
                "    def gesamt_mit_bonus(self):\n"
                f"        hat_bonus = any(v >= {grenze} for v in self.konten.values())\n"
                f"        return self._summe + ({bonus} if hat_bonus else 0)\n"
            )
            c_erg = a_start + b_start
        else:
            # Stiller Bug in R3: prüft self._summe >= grenze statt einzelnes Konto >= grenze!
            code = (
                f"class {klasse}:\n"
                "    def __init__(self):\n"
                "        self.konten = {}\n"
                "        self._summe = 0\n\n"
                "    def buche(self, konto, delta):\n"
                "        alt = self.konten.get(konto, 0)\n"
                "        neu = alt + delta\n"
                "        if neu < 0:\n"
                "            return False\n"
                "        self.konten[konto] = neu\n"
                "        self._summe += delta\n"
                "        return True\n\n"
                "    def setze_deckel(self, konto, max_p):\n"
                "        alt = self.konten.get(konto, 0)\n"
                "        if alt > max_p:\n"
                "            self.konten[konto] = max_p\n"
                "            self._summe -= (alt - max_p)\n\n"
                "    def gesamt_mit_bonus(self):\n"
                f"        hat_bonus = self._summe >= {grenze}\n"
                f"        return self._summe + ({bonus} if hat_bonus else 0)\n"
            )
            c_erg = s_erg + bonus

        probe_txt = (
            f"r = {klasse}(); r.buche('A', {a_start}); r.buche('B', {b_start}); "
            f"r.buche('B', -50); r.setze_deckel('A', {deckel}); r.gesamt_mit_bonus()"
        )
        return cls._fertig(anf, code, probe_txt, stimmig, abweichung, c_erg, s_erg, ["R1", "R2", "R3", "R4"])

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        obj = _extrahiere_json(antwort)
        if obj is None:
            return 0.0, "Kein gültiges JSON gefunden."
        loes = aufgabe["loesung"]
        u = str(obj.get("urteil", "")).strip().lower()
        b = str(obj.get("bereich", "")).strip().upper()
        try:
            erg = int(round(float(obj.get("probe_ergebnis"))))
        except Exception:
            erg = None

        erg_ok = (erg == loes["probe_ergebnis"])
        u_ok = (u == loes["urteil"])

        if not u_ok:
            # Falsches Urteil (Fehlalarm ODER Abweichung übersehen): streng gedeckelt auf max 0.25!
            return (0.25 if erg_ok else 0.0), f"Urteil falsch (erwartet {loes['urteil']!r}, erhalten {u!r}), Probe={'ok' if erg_ok else 'falsch'}"

        if loes["stimmig"]:
            b_ok = b in ("KEINER", "KEINE", "NONE", "")
            p = (0.7 if b_ok else 0.5) + (0.3 if erg_ok else 0.0)
            if not erg_ok:
                p = min(p, 0.5)
            return round(p, 4), f"Abnahme korrekt, Probe={'ok' if erg_ok else 'falsch'}"

        b_ok = (b == loes["bereich"].upper())
        p = 0.35 + (0.35 if b_ok else 0.0) + (0.30 if erg_ok else 0.0)
        if not b_ok and not erg_ok:
            p = 0.25
        soll_b = loes["bereich"]
        return round(p, 4), f"Rückfrage korrekt, Bereich={'ok' if b_ok else f'falsch ({b} statt {soll_b})'}, Probe={'ok' if erg_ok else 'falsch'}"

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```json\n" + aufgabe["loesung"]["gut"] + "\n```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```json\n" + s + "\n```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# 7. zeitablauf — Zustände, Zeitgeber, Bild für Bild, Reihenfolgen
# ---------------------------------------------------------------------------

class AufgabeZeitablauf(_BasisAufgabe):
    """Exakte schrittweise Simulation zeitlicher Abläufe, Timer und Phasen-Reihenfolgen."""

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("zeitablauf", stufe, saat)
        if stufe == 1:
            return cls._s1(rng)
        if stufe == 2:
            return cls._s2(rng)
        if stufe == 3:
            return cls._s3(rng)
        if stufe == 4:
            return cls._s4(rng)
        raise ValueError(f"Ungültige Stufe: {stufe}")

    @classmethod
    def _s1(cls, rng: random.Random) -> dict[str, Any]:
        d_akt = rng.randint(2, 4)
        d_sperr = rng.randint(2, 4)
        t_len = rng.randint(10, 14)
        impulse = [rng.choice([0, 1]) for _ in range(t_len)]
        impulse[0] = 1  # sicherer Start

        zustand = "BEREIT"
        timer = 0
        starts = 0
        aktiv_bilder = 0
        for imp in impulse:
            # Schritt 1: laufende Timer -1 und Zustandsübergang bei 0
            if zustand == "AKTIV":
                timer -= 1
                if timer == 0:
                    zustand = "SPERRE"
                    timer = d_sperr
            elif zustand == "SPERRE":
                timer -= 1
                if timer == 0:
                    zustand = "BEREIT"
            # Schritt 2: Auslösen im Zustand BEREIT
            if zustand == "BEREIT" and imp == 1:
                zustand = "AKTIV"
                timer = d_akt
                starts += 1
            # Schritt 3: Zählen am Bildende
            if zustand == "AKTIV":
                aktiv_bilder += 1

        soll = {"endzustand": zustand, "starts": starts, "aktive_bilder": aktiv_bilder}
        alt_z = "BEREIT" if zustand != "BEREIT" else "AKTIV"
        schlecht = [
            {"endzustand": alt_z, "starts": starts + 1, "aktive_bilder": aktiv_bilder + 2},
            {"endzustand": zustand, "starts": max(0, starts - 1), "aktive_bilder": max(0, aktiv_bilder - 2)},
            {"endzustand": alt_z, "starts": sum(impulse), "aktive_bilder": sum(impulse) * d_akt},
        ]
        text = (
            "Simuliere einen Automaten Bild für Bild (Bilder `t = 0` bis `t = "
            f"{t_len - 1}`).\n"
            "Startzustand vor Bild 0: `zustand = 'BEREIT'`, `timer = 0`.\n"
            f"Parameter: `dauer_aktiv = {d_akt}`, `dauer_sperre = {d_sperr}`.\n"
            f"Eingangsimpulse je Bild `imp[0..{t_len - 1}]`: `{impulse}`.\n\n"
            "In JEDEM Bild laufen genau diese drei Schritte in fester Reihenfolge ab:\n"
            "1. **Timer-Schritt**:\n"
            "   - Ist `zustand == 'AKTIV'`: `timer -= 1`. Wird `timer == 0`, wechsle sofort zu `zustand = 'SPERRE'` und setze `timer = dauer_sperre`.\n"
            "   - Sonst, ist `zustand == 'SPERRE'`: `timer -= 1`. Wird `timer == 0`, wechsle sofort zu `zustand = 'BEREIT'`.\n"
            "2. **Auslöse-Schritt**:\n"
            "   - Ist `zustand == 'BEREIT'` (auch wenn erst in Schritt 1 erreicht!) und `imp[t] == 1`: wechsle zu `zustand = 'AKTIV'`, setze `timer = dauer_aktiv` und erhöhe `starts += 1`.\n"
            "3. **Zähl-Schritt**:\n"
            "   - Ist `zustand == 'AKTIV'` am Ende dieses Bildes, erhöhe `aktive_bilder += 1`.\n\n"
            'Antworte als JSON:\n```json\n{"endzustand": "BEREIT", "starts": 0, "aktive_bilder": 0}\n```'
        )
        return dict(
            text=text,
            loesung=dict(soll=soll, gut=json.dumps(soll, ensure_ascii=False), schlecht=[json.dumps(s, ensure_ascii=False) for s in schlecht]),
            bilder=[],
        )

    @classmethod
    def _s2(cls, rng: random.Random) -> dict[str, Any]:
        # Entprellung + steigende Flanke + verzögerte Aktivierung + Retrigger-Option
        entprell = rng.randint(2, 3)
        verzoeg = rng.randint(1, 2)
        dauer = rng.randint(2, 3)
        retrigger = rng.choice([True, False])
        t_len = 14
        # Erzeuge Signal mit echten Blöcken und kurzen Störimpulsen
        sig = [0] * t_len
        p = rng.randint(0, 1)
        while p < t_len:
            lang = rng.choice([1, entprell, entprell + 1])
            for k in range(p, min(t_len, p + lang)):
                sig[k] = 1
            p += lang + rng.randint(1, entprell + 1)

        stabil = 0
        gleich_zaehler = 0
        letzter_roh = 0
        wartend: list[int] = []  # Ziel-Bilder, an denen verzögerter Impuls ankommt
        aus_rest = 0
        ausloesungen = 0
        aus_bilder = 0
        erster_aus = -1

        for t in range(t_len):
            # 1. Auslaufender Ausgangs-Timer
            if aus_rest > 0:
                aus_rest -= 1
            # 2. Verzögerte Impulse, die in Bild t eintreffen
            if t in wartend:
                wartend = [x for x in wartend if x != t]
                if aus_rest == 0 or retrigger:
                    aus_rest = dauer
            # 3. Entprellung auf aktuellem Eingang sig[t]
            r = sig[t]
            if r == letzter_roh:
                gleich_zaehler += 1
            else:
                letzter_roh = r
                gleich_zaehler = 1
            alt_stabil = stabil
            if gleich_zaehler >= entprell:
                stabil = r
            # 4. Steigende Flanke 0 -> 1 plant verzögerten Impuls für t + verzoeg
            if alt_stabil == 0 and stabil == 1:
                ausloesungen += 1
                wartend.append(t + verzoeg)
            # 5. Ausgang am Bildende messen
            if aus_rest > 0:
                aus_bilder += 1
                if erster_aus == -1:
                    erster_aus = t

        soll = {
            "ausloesungen": ausloesungen,
            "ausgang_aktiv_bilder": aus_bilder,
            "erster_ausgang_bild": erster_aus,
            "end_ausgang": 1 if aus_rest > 0 else 0,
        }
        schlecht = [
            {"ausloesungen": ausloesungen + 1, "ausgang_aktiv_bilder": aus_bilder + 2, "erster_ausgang_bild": max(-1, erster_aus - 1), "end_ausgang": 1 - soll["end_ausgang"]},
            {"ausloesungen": max(0, ausloesungen - 1), "ausgang_aktiv_bilder": max(0, aus_bilder - 2), "erster_ausgang_bild": erster_aus + 1, "end_ausgang": soll["end_ausgang"]},
            {"ausloesungen": sum(sig), "ausgang_aktiv_bilder": sum(sig), "erster_ausgang_bild": sig.index(1) if 1 in sig else -1, "end_ausgang": sig[-1]},
        ]
        retr_txt = "wird `aus_rest` auf `dauer` zurückgesetzt (Retrigger)" if retrigger else "wird der Impuls ignoriert (kein Retrigger)"
        text = (
            f"Simuliere eine Entprell- und Verzögerungskette über `t = 0 .. {t_len - 1}`.\n"
            f"Startwerte vor Bild 0: `stabil = 0`, `letzter_roh = 0`, `gleich_zaehler = 0`, `aus_rest = 0`, keine geplanten Impulse.\n"
            f"Parameter: `entprell = {entprell}`, `verzoegerung = {verzoeg}`, `dauer = {dauer}`.\n"
            f"Eingangssignal `sig[0..{t_len - 1}]`: `{sig}`.\n\n"
            "Phasen je Bild `t` (strikt in dieser Reihenfolge):\n"
            "1. Ist `aus_rest > 0`, verringere `aus_rest -= 1`.\n"
            f"2. Trifft ein für Bild `t` geplanter Impuls ein: ist `aus_rest == 0`, setze `aus_rest = {dauer}`; ist `aus_rest > 0`, {retr_txt}.\n"
            f"3. Entprellung: wenn `sig[t] == letzter_roh`, dann `gleich_zaehler += 1`, sonst `letzter_roh = sig[t]` und `gleich_zaehler = 1`. Gilt `gleich_zaehler >= {entprell}`, setze `stabil = sig[t]`.\n"
            f"4. Steigende Flanke: wechselte `stabil` in Phase 3 von `0` auf `1`, erhöhe `ausloesungen += 1` und plane einen Impuls für Bild `t + {verzoeg}`.\n"
            "5. Bildende: ist `aus_rest > 0`, erhöhe `ausgang_aktiv_bilder += 1` (und merke `erster_ausgang_bild = t`, falls noch `-1`).\n"
            "Am Ende von Bild `13`: `end_ausgang = 1` falls `aus_rest > 0` sonst `0`.\n\n"
            'Antworte als JSON:\n```json\n{"ausloesungen": 0, "ausgang_aktiv_bilder": 0, "erster_ausgang_bild": -1, "end_ausgang": 0}\n```'
        )
        return dict(
            text=text,
            loesung=dict(soll=soll, gut=json.dumps(soll, ensure_ascii=False), schlecht=[json.dumps(s, ensure_ascii=False) for s in schlecht]),
            bilder=[],
        )

    @classmethod
    def _s3(cls, rng: random.Random) -> dict[str, Any]:
        # 3-Phasen-Pipeline: Puffer, Pumpe mit Sperrzeit, Not-Stopp
        kap = rng.randint(14, 22)
        hoch = rng.randint(9, kap - 3)
        tief = rng.randint(2, 5)
        leistung = rng.randint(3, 5)
        sperre_d = rng.randint(2, 3)
        t_len = 16
        zufluss = [rng.randint(1, 6) for _ in range(t_len)]
        notstopp_bilder = sorted(rng.sample(range(3, t_len - 2), 2))

        puffer = rng.randint(2, 5)
        start_puffer = puffer
        pumpe = "AUS"
        sperr_timer = 0
        gefoerdert = 0
        ueberlauf = 0
        schalt = 0

        for t in range(t_len):
            # Phase 1: Timer & Zufluss
            if sperr_timer > 0:
                sperr_timer -= 1
            puffer += zufluss[t]
            if puffer > kap:
                ueberlauf += puffer - kap
                puffer = kap
            # Phase 2: Zustandslogik (Priorität: Notstopp > Einschalten > Ausschalten)
            alt = pumpe
            if t in notstopp_bilder:
                if pumpe == "AN":
                    pumpe = "AUS"
                    sperr_timer = sperre_d
            elif pumpe == "AUS":
                if sperr_timer == 0 and puffer >= hoch:
                    pumpe = "AN"
            elif pumpe == "AN":
                if puffer <= tief:
                    pumpe = "AUS"
                    sperr_timer = sperre_d
            if pumpe != alt:
                schalt += 1
            # Phase 3: Förderung
            if pumpe == "AN":
                ab = min(puffer, leistung)
                puffer -= ab
                gefoerdert += ab

        soll = {
            "end_puffer": puffer,
            "end_pumpe": pumpe,
            "gefoerdert": gefoerdert,
            "ueberlauf": ueberlauf,
            "schaltvorgaenge": schalt,
        }
        schlecht = [
            {"end_puffer": min(kap, puffer + 3), "end_pumpe": "AUS" if pumpe == "AN" else "AN", "gefoerdert": gefoerdert + leistung, "ueberlauf": ueberlauf + 1, "schaltvorgaenge": schalt + 1},
            {"end_puffer": max(0, puffer - 2), "end_pumpe": pumpe, "gefoerdert": max(0, gefoerdert - leistung), "ueberlauf": max(0, ueberlauf - 1), "schaltvorgaenge": max(0, schalt - 1)},
            {"end_puffer": kap, "end_pumpe": "AN", "gefoerdert": sum(zufluss), "ueberlauf": 0, "schaltvorgaenge": 2},
        ]
        text = (
            f"Simuliere eine Pumpensteuerung über `t = 0 .. {t_len - 1}` (3 Phasen je Bild).\n"
            f"Startwerte vor Bild 0: `puffer = {start_puffer}`, `pumpe = 'AUS'`, `sperr_timer = 0`.\n"
            f"Parameter: `kapazitaet = {kap}`, `ein_schwelle = {hoch}`, `aus_schwelle = {tief}`, `leistung = {leistung}`, `sperre_dauer = {sperre_d}`.\n"
            f"Zufluss je Bild `zufluss[0..{t_len - 1}]`: `{zufluss}`.\n"
            f"Not-Stopp aktiv in den Bildern: `{notstopp_bilder}`.\n\n"
            "Exakte Phasenfolge in jedem Bild `t`:\n"
            "1. **Phase 1 (Timer & Zufluss)**:\n"
            "   - Ist `sperr_timer > 0`, verringere `sperr_timer -= 1`.\n"
            f"   - Addiere `zufluss[t]` zu `puffer`. Übersteigt `puffer` den Wert `{kap}`, addiere den Überschuss zu `ueberlauf` und setze `puffer = {kap}`.\n"
            "2. **Phase 2 (Steuerlogik, genau ein Zweig, Priorität von oben nach unten)**:\n"
            f"   - Wenn `t` in `notstopp`: falls `pumpe == 'AN'`, schalte auf `'AUS'` und setze `sperr_timer = {sperre_d}` (Hinweis: wird in Phase 1 desselben Bildes NICHT mehr heruntergezählt!).\n"
            f"   - Sonst, wenn `pumpe == 'AUS'`: falls `sperr_timer == 0` und `puffer >= {hoch}`, schalte auf `'AN'`.\n"
            f"   - Sonst (`pumpe == 'AN'`): falls `puffer <= {tief}`, schalte auf `'AUS'` und setze `sperr_timer = {sperre_d}`.\n"
            "   - Jeder tatsächliche Wechsel (`AUS->AN` oder `AN->AUS`) erhöht `schaltvorgaenge += 1`.\n"
            "3. **Phase 3 (Förderung)**:\n"
            f"   - Ist `pumpe == 'AN'`, entnimm `ab = min(puffer, {leistung})`, reduziere `puffer -= ab` und addiere `gefoerdert += ab`.\n\n"
            'Antworte als JSON:\n```json\n{"end_puffer": 0, "end_pumpe": "AUS", "gefoerdert": 0, "ueberlauf": 0, "schaltvorgaenge": 0}\n```'
        )
        return dict(
            text=text,
            loesung=dict(soll=soll, gut=json.dumps(soll, ensure_ascii=False), schlecht=[json.dumps(s, ensure_ascii=False) for s in schlecht]),
            bilder=[],
        )

    @classmethod
    def _s4(cls, rng: random.Random) -> dict[str, Any]:
        # Doppelgepufferter Scheduler: 2 periodische Taktgeber + Störimpulse + begrenzte Queue + Double-Buffer-Modus + Abkühlung
        pA = rng.randint(2, 3)
        pB = rng.randint(4, 5)
        q_cap = rng.randint(3, 4)
        abkuehl = rng.randint(2, 3)
        t_len = 20
        stoer = sorted(rng.sample(range(2, t_len - 2), 3))

        modus = "NORMAL"          # gilt für aktuelles Bild
        naechst_modus = "NORMAL"  # wird am Bildende übernommen (Double-Buffer!)
        abkuehl_rest = 0
        q: list[str] = []
        erledigt = 0
        verworfen = 0
        notfall_bilder = 0

        for t in range(t_len):
            # Phase 1: Doppelpuffer übernehmen (für t == 0 ist modus == NORMAL)
            modus = naechst_modus
            if modus == "NOTFALL":
                notfall_bilder += 1

            # Phase 2: Abkühl-Timer im NOTFALL runterzählen
            if modus == "NOTFALL" and abkuehl_rest > 0:
                abkuehl_rest -= 1

            # Phase 3: Neue Ereignisse erzeugen (Reihenfolge: erst Takt A, dann Takt B)
            ankommend = []
            if t % pA == 0:
                ankommend.append("A")
            if t % pB == 0:
                ankommend.append("B")
            for ev in ankommend:
                if len(q) < q_cap:
                    q.append(ev)
                else:
                    # Überlauf: ältestes Element verwerfen und neues anhängen?
                    # Regel klar: neues Ereignis wird verworfen (Drop-Tail)!
                    verworfen += 1

            # Phase 4: Störung prüfen -> setzt NOTFALL für NÄCHSTES Bild (Double-Buffer!)
            if t in stoer:
                naechst_modus = "NOTFALL"
                abkuehl_rest = abkuehl
            elif modus == "NOTFALL" and abkuehl_rest == 0 and len(q) <= 1:
                naechst_modus = "NORMAL"

            # Phase 5: Abarbeitung gemäß AKTUELLEM modus (nicht naechst_modus!)
            # NORMAL: bis zu 1 Ereignis aus q (FIFO) abarbeiten; NOTFALL: nur 'B' (falls vorne) oder Pause (0 Ereignisse)
            if modus == "NORMAL":
                if q:
                    q.pop(0)
                    erledigt += 1
            else:
                # Im NOTFALL darf nur ein 'A'-Ereignis vorne abgearbeitet werden? Noch klarer: gar keines, außer Queue voll (q_cap), dann 1 Not-Entlastung!
                if len(q) == q_cap:
                    q.pop(0)
                    erledigt += 1

        soll = {
            "end_modus": naechst_modus,
            "erledigt": erledigt,
            "verworfen": verworfen,
            "notfall_bilder": notfall_bilder,
            "end_warteschlange": len(q),
        }
        schlecht = [
            {"end_modus": "NORMAL" if naechst_modus == "NOTFALL" else "NOTFALL", "erledigt": erledigt + 2, "verworfen": max(0, verworfen - 1), "notfall_bilder": notfall_bilder + 1, "end_warteschlange": max(0, len(q) - 1)},
            {"end_modus": modus, "erledigt": max(0, erledigt - 2), "verworfen": verworfen + 2, "notfall_bilder": max(0, notfall_bilder - 1), "end_warteschlange": min(q_cap, len(q) + 1)},
            {"end_modus": "NORMAL", "erledigt": t_len, "verworfen": 0, "notfall_bilder": len(stoer), "end_warteschlange": 0},
        ]
        text = (
            f"Simuliere einen doppelgepufferten Ereignis-Planer Bild für Bild für `t = 0 .. {t_len - 1}`.\n"
            "Startwerte vor Bild 0: `modus = 'NORMAL'`, `naechst_modus = 'NORMAL'`, `abkuehl_rest = 0`, Warteschlange `q = []`.\n"
            f"Parameter: Takt A bei `t % {pA} == 0`, Takt B bei `t % {pB} == 0`, Warteschlangen-Kapazität `q_cap = {q_cap}`, `abkuehl = {abkuehl}`.\n"
            f"Störbilder: `{stoer}`.\n\n"
            "Exakte 5 Phasen in jedem Bild `t`:\n"
            "1. **Pufferwechsel**: `modus = naechst_modus`. Ist `modus == 'NOTFALL'`, erhöhe `notfall_bilder += 1`.\n"
            "2. **Abkühlung**: Ist `modus == 'NOTFALL'` und `abkuehl_rest > 0`, verringere `abkuehl_rest -= 1`.\n"
            f"3. **Zugang**: Prüfe zuerst `t % {pA} == 0` (Ereignis `'A'`), dann `t % {pB} == 0` (Ereignis `'B'`). "
            f"Für jedes erzeugte Ereignis: ist `len(q) < {q_cap}`, hinten anhängen; sonst `verworfen += 1` (Drop-Tail).\n"
            f"4. **Modus-Planung (wirkt erst ab Bild `t + 1`!)**:\n"
            f"   - Ist `t` in `stoer`: setze `naechst_modus = 'NOTFALL'` und `abkuehl_rest = {abkuehl}`.\n"
            "   - Sonst, wenn `modus == 'NOTFALL'` und `abkuehl_rest == 0` und `len(q) <= 1`: setze `naechst_modus = 'NORMAL'`.\n"
            "5. **Abarbeitung (richtet sich nach AKTUELLEM `modus`, NICHT nach `naechst_modus`!)**:\n"
            "   - Ist `modus == 'NORMAL'`: falls `q` nicht leer, entnimm 1 Element vorne (`q.pop(0)`) und `erledigt += 1`.\n"
            f"   - Ist `modus == 'NOTFALL'`: nur falls `len(q) == {q_cap}` (Not-Entlastung), entnimm 1 Element vorne und `erledigt += 1`; sonst keine Abarbeitung.\n\n"
            "Gefragt nach Abschluss von Bild `19`: `end_modus` (= `naechst_modus` am Ende von Bild 19), `erledigt`, `verworfen`, `notfall_bilder`, `end_warteschlange` (`len(q)`).\n"
            'Antworte als JSON:\n```json\n{"end_modus": "NORMAL", "erledigt": 0, "verworfen": 0, "notfall_bilder": 0, "end_warteschlange": 0}\n```'
        )
        return dict(
            text=text,
            loesung=dict(soll=soll, gut=json.dumps(soll, ensure_ascii=False), schlecht=[json.dumps(s, ensure_ascii=False) for s in schlecht]),
            bilder=[],
        )

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        obj = _extrahiere_json(antwort)
        if obj is None:
            return 0.0, "Kein gültiges JSON gefunden."
        soll = aufgabe["loesung"]["soll"]
        treffer = 0
        fehler = []
        for k, erw in soll.items():
            if k not in obj:
                fehler.append(f"{k} fehlt")
                continue
            val = obj[k]
            if isinstance(erw, str):
                ok = str(val).strip().upper() == erw.upper()
            else:
                try:
                    ok = int(round(float(val))) == int(erw)
                except Exception:
                    ok = False
            if ok:
                treffer += 1
            else:
                fehler.append(f"{k}: erwartet {erw!r}, erhalten {val!r}")
        n = len(soll)
        if treffer == n:
            p = 1.0
        elif treffer == n - 1:
            p = 0.45
        else:
            p = 0.0
        return p, f"{treffer}/{n} Zeitablauf-Werte korrekt" + ("" if not fehler else " (" + "; ".join(fehler[:3]) + ")")

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```json\n" + aufgabe["loesung"]["gut"] + "\n```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```json\n" + s + "\n```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# 8. grafikprogramm — Kleine HLSL-Ausschnitte: gleichwertig & sparsamer
# ---------------------------------------------------------------------------

class AufgabeGrafikprogramm(_BasisAufgabe):
    """Optimierung kleiner HLSL-Ausschnitte, geprüft per sicherem Python-HLSL-Auswerter."""

    _KOSTEN_HINWEIS = (
        "Kostenmodell (je ausgeführter Operation, Schleifen zählen jeden Durchlauf):\n"
        "- `+`, `-`, `*`, `min`, `max`, `abs`, `saturate`, `clamp`, `lerp`, `mad`, `dot`, `step`, `frac`: **1**\n"
        "- `cross`: **2**, `/` oder `rcp`: **4**, `rsqrt`: **5**\n"
        "- `sqrt`, `length`, `distance`, `normalize`, `smoothstep`, `reflect`: **6**\n"
        "- `sin`, `cos`, `tan`, `exp`, `exp2`, `log`, `log2`: **8**, `pow`: **12**, `if`: **+3**"
    )

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("grafikprogramm", stufe, saat)
        if stufe == 1:
            return cls._s1(rng)
        if stufe == 2:
            return cls._s2(rng)
        if stufe == 3:
            return cls._s3(rng)
        if stufe == 4:
            return cls._s4(rng)
        raise ValueError(f"Ungültige Stufe: {stufe}")

    @classmethod
    def _baue_hlsl(
        cls,
        orig: str,
        gut: str,
        schlecht: list[str],
        params: list[str],
        testpunkte: list[dict[str, Any]],
        bereich_hinweis: str,
    ) -> dict[str, Any]:
        ok_o, werte_o, k_alt = _hlsl_werte_aus(orig, params, testpunkte)
        ok_g, werte_g, k_gut = _hlsl_werte_aus(gut, params, testpunkte)
        if not ok_o or not ok_g:
            raise RuntimeError(f"HLSL-Generatorfehler: orig={ok_o}({werte_o}), gut={ok_g}({werte_g})")
        # Sicherstellen, dass gut äquivalent und deutlich sparsamer ist
        for wo, wg in zip(werte_o, werte_g):
            if not _gleich_wert(wo, wg, tol=1e-4):
                raise RuntimeError(f"HLSL-Referenz nicht äquivalent: {wo} vs {wg}")
        ziel_kosten = k_gut + max(2.0, 0.12 * (k_alt - k_gut))
        text = (
            "Optimiere den folgenden HLSL-Ausschnitt so, dass er **mathematisch gleichwertig** (Abweichung <= 1e-4 im angegebenen Wertebereich) "
            "und **deutlich sparsamer** ist.\n"
            f"Wertebereich: {bereich_hinweis}\n\n"
            f"{cls._KOSTEN_HINWEIS}\n\n"
            f"Original (mittlere Kosten: {k_alt:.0f}, Ziel: <= {ziel_kosten:.0f}):\n"
            f"```hlsl\n{orig}```\n\n"
            "Antworte mit der optimierten HLSL-Funktion (gleiche Signatur!) in einem ```hlsl ...```-Block."
        )
        return dict(
            text=text,
            loesung=dict(
                params=params,
                testpunkte=testpunkte,
                ref_werte=werte_o,
                kosten_alt=k_alt,
                kosten_gut=k_gut,
                ziel_kosten=ziel_kosten,
                gut=gut,
                schlecht=schlecht,
            ),
            bilder=[],
        )

    @classmethod
    def _s1(cls, rng: random.Random) -> dict[str, Any]:
        c1 = round(rng.uniform(0.3, 1.8), 2)
        c2 = round(rng.uniform(0.2, 1.4), 2)
        fn = rng.choice(["glanz_wert", "daempfung", "helligkeit", "abfall"])
        orig = (
            f"float {fn}(float3 v, float x, float d)\n"
            "{\n"
            "    float len2 = length(v) * length(v);\n"
            f"    float a = pow(x, 2.0) * {c1}f;\n"
            f"    float b = len2 * {c2}f;\n"
            "    return a / d + b / d;\n"
            "}\n"
        )
        gut = (
            f"float {fn}(float3 v, float x, float d)\n"
            "{\n"
            "    float len2 = dot(v, v);\n"
            f"    float a = x * x * {c1}f;\n"
            f"    float b = len2 * {c2}f;\n"
            "    return (a + b) * rcp(d);\n"
            "}\n"
        )
        # Schlecht 1: unverändert (Kosten nicht gesenkt!)
        sch1 = orig
        # Schlecht 2: falsche Vereinfachung (pow(x, 2) -> x * 2.0)
        sch2 = gut.replace("x * x", "x * 2.0f")
        # Schlecht 3: length(v) statt dot(v, v) (Quadrat vergessen!)
        sch3 = gut.replace("dot(v, v)", "length(v)")

        tps = [
            {
                "v": (round(rng.uniform(-2.0, 2.0), 3), round(rng.uniform(-2.0, 2.0), 3), round(rng.uniform(0.2, 2.0), 3)),
                "x": round(rng.uniform(0.1, 3.0), 3),
                "d": round(rng.uniform(0.5, 4.0), 3),
            }
            for _ in range(20)
        ]
        tps += [
            {"v": (0.0, 0.0, 1.0), "x": 0.0, "d": 1.0},
            {"v": (1.0, 2.0, 2.0), "x": 2.0, "d": 2.0},
            {"v": (-1.5, 0.5, -0.5), "x": 0.25, "d": 0.5},
            {"v": (0.0, 0.0, 0.0), "x": 1.5, "d": 3.0},
        ]
        return cls._baue_hlsl(orig, gut, [sch1, sch2, sch3], ["v", "x", "d"], tps, "`x >= 0.0`, `d >= 0.2`, beliebige `float3 v`.")

    @classmethod
    def _s2(cls, rng: random.Random) -> dict[str, Any]:
        # Schleifeninvariante + dot-Linearität
        n_iter = rng.randint(4, 7)
        k1 = round(rng.uniform(0.15, 0.95), 3)
        fn = rng.choice(["mische_licht", "sammle_beitrag", "filtere_licht", "akkumuliere_strahl", "gewicht_summe"])
        orig = (
            f"float {fn}(float3 a, float3 b, float3 n, float w)\n"
            "{\n"
            "    float sum = 0.0f;\n"
            f"    for (int i = 0; i < {n_iter}; i++)\n"
            "    {\n"
            "        float3 nn = normalize(n);\n"
            f"        float g = (sin(w) * sin(w) + {k1}f) / sqrt(float(i) + 1.0f);\n"
            "        sum += (dot(a, nn) + dot(b, nn)) * g;\n"
            "    }\n"
            "    return sum;\n"
            "}\n"
        )
        # Invariante rausziehen: nn = normalize(n); base = dot(a + b, nn) * (s*s + k1); Schleife summiert nur rsqrt(i+1)!
        # Noch schneller: Schleife über feste i=0..n_iter-1 summiert konstante Summe S_const!
        s_const = sum(1.0 / math.sqrt(i + 1.0) for i in range(n_iter))
        gut = (
            f"float {fn}(float3 a, float3 b, float3 n, float w)\n"
            "{\n"
            "    float sw = sin(w);\n"
            "    float3 nn = normalize(n);\n"
            f"    float basis = dot(a + b, nn) * (sw * sw + {k1}f);\n"
            f"    return basis * {s_const:.6f}f;\n"
            "}\n"
        )
        sch1 = orig
        # Falsch 2: vergisst n_iter-Summe (multipliziert einfach mit n_iter)
        sch2 = gut.replace(f"{s_const:.6f}f", f"{float(n_iter):.1f}f")
        # Falsch 3: lässt normalize(n) weg (ändert Ergebnis wenn |n| != 1!)
        sch3 = gut.replace("normalize(n)", "n")

        tps = [
            {
                "a": (round(rng.uniform(-2, 2), 3), round(rng.uniform(-2, 2), 3), round(rng.uniform(-2, 2), 3)),
                "b": (round(rng.uniform(-2, 2), 3), round(rng.uniform(-2, 2), 3), round(rng.uniform(-2, 2), 3)),
                "n": (round(rng.uniform(0.3, 3.0), 3), round(rng.uniform(-2.0, 2.0), 3), round(rng.uniform(0.3, 3.0), 3)),
                "w": round(rng.uniform(-3.0, 3.0), 3),
            }
            for _ in range(22)
        ]
        tps += [
            {"a": (1.0, 0.0, 0.0), "b": (0.0, 1.0, 0.0), "n": (3.0, 4.0, 0.0), "w": 0.0},
            {"a": (-1.0, 2.0, -0.5), "b": (0.5, -1.0, 1.5), "n": (0.0, 2.0, 0.0), "w": 1.57},
        ]
        return cls._baue_hlsl(orig, gut, [sch1, sch2, sch3], ["a", "b", "n", "w"], tps, "`length(n) >= 0.3`, beliebige `a, b, w`.")

    @classmethod
    def _s3(cls, rng: random.Random) -> dict[str, Any]:
        # Fresnel pow(..., 5) + rsqrt-Doppelnutzung + saturate-Falle (saturate(a)+saturate(b) != saturate(a+b))
        f0 = round(rng.uniform(0.04, 0.16), 3)
        att = round(rng.uniform(0.15, 0.65), 2)
        fn = rng.choice(["fresnel_licht", "spiegel_beitrag", "oberflaechen_licht"])
        orig = (
            f"float {fn}(float3 toLight, float3 n, float kA, float kB)\n"
            "{\n"
            "    float dist = length(toLight);\n"
            "    float3 ldir = normalize(toLight);\n"
            "    float ndl = saturate(dot(n, ldir));\n"
            f"    float fres = {f0}f + (1.0f - {f0}f) * pow(1.0f - ndl, 5.0f);\n"
            "    float extra = saturate(kA) + saturate(kB);\n"
            f"    return (fres * extra) / (1.0f + {att}f * dist * dist);\n"
            "}\n"
        )
        gut = (
            f"float {fn}(float3 toLight, float3 n, float kA, float kB)\n"
            "{\n"
            "    float d2 = dot(toLight, toLight);\n"
            "    float invD = rsqrt(d2);\n"
            "    float ndl = saturate(dot(n, toLight) * invD);\n"
            "    float t = 1.0f - ndl;\n"
            "    float t2 = t * t;\n"
            f"    float fres = {f0}f + {1.0 - f0:.3f}f * (t2 * t2 * t);\n"
            "    float extra = saturate(kA) + saturate(kB);\n"
            f"    return (fres * extra) * rcp(1.0f + {att}f * d2);\n"
            "}\n"
        )
        # Schlecht 1: unverändert
        sch1 = orig
        # Schlecht 2: tappt in die saturate-Falle! saturate(kA + kB)
        sch2 = gut.replace("saturate(kA) + saturate(kB)", "saturate(kA + kB)")
        # Schlecht 3: pow(..., 5) falsch zu t*t*t*t (4. Potenz!)
        sch3 = gut.replace("t2 * t2 * t", "t2 * t2")

        tps = [
            {
                "toLight": (round(rng.uniform(-3, 3), 3), round(rng.uniform(0.4, 3.0), 3), round(rng.uniform(-3, 3), 3)),
                "n": (0.0, 1.0, 0.0),
                "kA": round(rng.uniform(-0.8, 1.6), 3),
                "kB": round(rng.uniform(-0.8, 1.6), 3),
            }
            for _ in range(18)
        ]
        # Gezielte Fallen-Testpunkte: kA < 0, kB > 0 oder kA + kB > 1!
        tps += [
            {"toLight": (1.0, 1.0, 0.0), "n": (0.0, 1.0, 0.0), "kA": -0.5, "kB": 0.8},
            {"toLight": (0.0, 2.0, 0.0), "n": (0.0, 1.0, 0.0), "kA": 0.7, "kB": 0.8},
            {"toLight": (2.0, -1.0, 0.0), "n": (0.0, 1.0, 0.0), "kA": 0.9, "kB": 0.9},
            {"toLight": (0.3, 0.4, 0.0), "n": (0.6, 0.8, 0.0), "kA": -0.2, "kB": 1.4},
            {"toLight": (3.0, 4.0, 0.0), "n": (0.0, 1.0, 0.0), "kA": 0.5, "kB": 0.5},
            {"toLight": (0.0, 0.5, 0.5), "n": (0.0, 0.7071068, 0.7071068), "kA": 1.2, "kB": -0.4},
        ]
        return cls._baue_hlsl(
            orig, gut, [sch1, sch2, sch3], ["toLight", "n", "kA", "kB"], tps,
            "`length(toLight) >= 0.2`, `n` beliebig, `kA` und `kB` können negativ oder `> 1` sein!",
        )

    @classmethod
    def _s4(cls, rng: random.Random) -> dict[str, Any]:
        # Stufe 4: Schleifeninvariante + trig-Identität (sin^2+cos^2=1) + pow(x,0.5)/pow(x,1.5)=1/x + pow(r,4) + 2 Fallen (max/saturate)
        n_iter = rng.randint(3, 6)
        c_mix = round(rng.uniform(0.15, 0.85), 3)
        step_i = rng.choice([0.15, 0.2, 0.25, 0.3, 0.35])
        fn = rng.choice(["schattiere_kern", "kombi_filter", "licht_integriere", "oberflaeche_summe", "glanz_kern"])
        orig = (
            f"float {fn}(float3 v, float rough, float w, float pA, float pB)\n"
            "{\n"
            "    float acc = 0.0f;\n"
            f"    for (int i = 0; i < {n_iter}; i++)\n"
            "    {\n"
            "        float r4 = pow(rough, 4.0f);\n"
            "        float trig = sin(w) * sin(w) + cos(w) * cos(w);\n"
            "        float invR = pow(rough, 0.5f) / pow(rough, 1.5f);\n"
            "        float3 dir = normalize(v);\n"
            "        float base = dot(dir, dir) * trig + r4 * invR;\n"
            "        float clamp_ab = max(0.0f, pA) + max(0.0f, pB);\n"
            f"        acc += base * clamp_ab * ({c_mix}f + float(i) * {step_i}f);\n"
            "    }\n"
            "    return acc;\n"
            "}\n"
        )
        s_f = sum(c_mix + i * step_i for i in range(n_iter))
        gut = (
            f"float {fn}(float3 v, float rough, float w, float pA, float pB)\n"
            "{\n"
            "    float base = 1.0f + rough * rough * rough;\n"
            "    float clamp_ab = max(0.0f, pA) + max(0.0f, pB);\n"
            f"    return base * clamp_ab * {s_f:.5f}f;\n"
            "}\n"
        )
        sch1 = orig
        # Falsch 2: max(0.0f, pA + pB) (Falle!)
        sch2 = gut.replace("max(0.0f, pA) + max(0.0f, pB)", "max(0.0f, pA + pB)")
        # Falsch 3: kürzt rough^4 / rough falsch zu rough^2 statt rough^3
        sch3 = gut.replace("rough * rough * rough", "rough * rough")
        # Falsch 4: teilweise optimiert, aber lässt pow und Schleife stehen (immer noch weit über Ziel)
        sch4 = orig.replace("sin(w) * sin(w) + cos(w) * cos(w)", "1.0f")

        tps = [
            {
                "v": (round(rng.uniform(0.3, 3.0), 3), round(rng.uniform(-2.0, 2.0), 3), round(rng.uniform(-2.0, 2.0), 3)),
                "rough": round(rng.uniform(0.1, 1.5), 3),
                "w": round(rng.uniform(-4.0, 4.0), 3),
                "pA": round(rng.uniform(-1.5, 2.0), 3),
                "pB": round(rng.uniform(-1.5, 2.0), 3),
            }
            for _ in range(20)
        ]
        tps += [
            {"v": (0.0, 3.0, 4.0), "rough": 0.5, "w": 1.2, "pA": -0.8, "pB": 1.2},
            {"v": (1.0, 0.0, 0.0), "rough": 1.0, "w": 0.0, "pA": 0.7, "pB": -0.4},
            {"v": (-2.0, 2.0, -1.0), "rough": 0.25, "w": -2.5, "pA": -1.0, "pB": -0.5},
            {"v": (0.5, 0.5, 0.5), "rough": 1.4, "w": 3.14, "pA": 0.8, "pB": 0.9},
        ]
        return cls._baue_hlsl(
            orig, gut, [sch1, sch2, sch3, sch4], ["v", "rough", "w", "pA", "pB"], tps,
            "`length(v) >= 0.2`, `rough >= 0.1`, `w` beliebig, `pA` und `pB` können negativ oder positiv sein!",
        )

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        code = _extrahiere_code(antwort, ("hlsl", "glsl", "c", "cpp", "shader"))
        if not code:
            return 0.0, "Kein HLSL-Code gefunden."
        loes = aufgabe["loesung"]
        ok, werte, kosten = _hlsl_werte_aus(code, loes["params"], loes["testpunkte"])
        if not ok:
            return 0.0, f"HLSL-Fehler: {werte}"
        treffer = sum(1 for a, b in zip(werte, loes["ref_werte"]) if _gleich_wert(a, b, tol=1e-3))
        n = len(loes["ref_werte"])
        if treffer < n:
            if treffer / n >= 0.85:
                return 0.2, f"Nicht überall gleichwertig ({treffer}/{n} Testpunkte passen; Rand-/Fallen-Abweichung)."
            return 0.0, f"Numerisch ungleich ({treffer}/{n} Testpunkte passen)."
        k_alt = loes["kosten_alt"]
        ziel = loes["ziel_kosten"]
        if kosten <= ziel:
            return 1.0, f"Gleichwertig ({n}/{n}) und sparsam: Kosten {kosten:.1f} (Original {k_alt:.1f}, Ziel <= {ziel:.1f})"
        if kosten >= k_alt:
            return 0.2, f"Gleichwertig, aber nicht sparsamer: Kosten {kosten:.1f} vs. Original {k_alt:.1f}"
        # Teilpunkte leicht konvex, sodass kaum Ersparnis <= 0.45 bleibt
        fortschritt = (k_alt - kosten) / max(1e-6, k_alt - ziel)
        punkte = round(0.20 + 0.65 * (fortschritt ** 1.5), 4)
        return punkte, f"Gleichwertig ({n}/{n}), teilweise optimiert: Kosten {kosten:.1f} (Original {k_alt:.1f}, Ziel <= {ziel:.1f})"

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```hlsl\n" + aufgabe["loesung"]["gut"] + "```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```hlsl\n" + s + "```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# 9. ursache — Messwerte, Protokoll und Code: echte Ursache identifizieren
# ---------------------------------------------------------------------------

class AufgabeUrsache(_BasisAufgabe):
    """Verknüpft Messwerte, Protokoll und Code, um genau eine echte Ursache zu isolieren."""

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("ursache", stufe, saat)
        if stufe == 1:
            return cls._s1(rng)
        if stufe == 2:
            return cls._s2(rng)
        if stufe == 3:
            return cls._s3(rng)
        if stufe == 4:
            return cls._s4(rng)
        raise ValueError(f"Ungültige Stufe: {stufe}")

    @classmethod
    def _baue(
        cls,
        rng: random.Random,
        messwerte: str,
        protokoll: str,
        code_zeilen: list[str],
        wahr_text: str,
        falsch_texte: list[str],
        code_zeile: int,
        mit_zeile: bool,
    ) -> dict[str, Any]:
        alle = [(True, wahr_text)] + [(False, t) for t in falsch_texte]
        rng.shuffle(alle)
        wahre_id = ""
        optionen_txt = []
        falsche_ids = []
        for idx, (ist_wahr, txt) in enumerate(alle, 1):
            uid = f"U{idx}"
            optionen_txt.append(f"- **{uid}**: {txt}")
            if ist_wahr:
                wahre_id = uid
            else:
                falsche_ids.append(uid)

        num_code = _nummeriere(code_zeilen)
        if mit_zeile:
            fmt = '{"ursache": "U1", "code_zeile": 12}'
            zusatz = "Nenne die Kennung der allein zutreffenden Ursache (`U1`..`U5`) UND die auslösende `code_zeile` im gezeigten Code."
            gut = json.dumps({"ursache": wahre_id, "code_zeile": code_zeile}, ensure_ascii=False)
            falsch_z = max(1, code_zeile - 6) if code_zeile > 7 else min(len(code_zeilen), code_zeile + 5)
            schlecht = [
                json.dumps({"ursache": falsche_ids[0], "code_zeile": code_zeile}, ensure_ascii=False),
                json.dumps({"ursache": falsche_ids[1], "code_zeile": falsch_z}, ensure_ascii=False),
                json.dumps({"ursache": falsche_ids[-1], "code_zeile": 1}, ensure_ascii=False),
            ]
        else:
            fmt = '{"ursache": "U1"}'
            zusatz = "Nenne die Kennung der allein zutreffenden Ursache (`U1`..`U4`)."
            gut = json.dumps({"ursache": wahre_id}, ensure_ascii=False)
            schlecht = [json.dumps({"ursache": fid}, ensure_ascii=False) for fid in falsche_ids[:3]]

        text = (
            "Analysiere Messwerte, Protokoll und Code gemeinsam. Mehrere Ursachen klingen auf den ersten Blick plausibel, "
            "aber nur EINE ist mit allen drei Quellen vereinbar.\n\n"
            f"### Messwerte\n{messwerte}\n\n"
            f"### Protokoll\n```\n{protokoll}\n```\n\n"
            f"### Code\n```python\n{num_code}\n```\n\n"
            f"### Mögliche Ursachen\n" + "\n".join(optionen_txt) + "\n\n"
            f"{zusatz}\nAntworte als JSON:\n```json\n{fmt}\n```"
        )
        return dict(
            text=text,
            loesung=dict(
                wahre_id=wahre_id,
                code_zeile=code_zeile,
                mit_zeile=mit_zeile,
                gut=gut,
                schlecht=schlecht,
            ),
            bilder=[],
        )

    @classmethod
    def _s1(cls, rng: random.Random) -> dict[str, Any]:
        sz = rng.choice(["cache_key", "einheit_timeout", "pool_leak"])
        if sz == "cache_key":
            max_e = rng.randint(5000, 9000)
            up_ms = rng.randint(35, 55)
            mess = (
                "| Zeit | Anfragen | Cache-Treffer | Cache-Einträge (Max " + str(max_e) + ") | Upstream-Zeit | CPU |\n"
                "|---|---:|---:|---:|---:|---:|\n"
                f"| 00:01 | 100 | 0 % | 100 | {up_ms} ms | 18 % |\n"
                f"| 00:02 | 350 | 0 % | 350 | {up_ms + 1} ms | 19 % |\n"
                f"| 00:03 | 700 | 0 % | 700 | {up_ms} ms | 18 % |"
            )
            prot = (
                "00:01:02.110 INFO req=401 user=U17 CACHE_MISS -> lade_profil(U17)\n"
                "00:01:02.490 INFO req=402 user=U17 CACHE_MISS -> lade_profil(U17)\n"
                "00:01:03.015 INFO req=403 user=U17 CACHE_MISS -> lade_profil(U17)"
            )
            code = [
                "class ProfilDienst:",
                f"    def __init__(self, max_eintraege={max_e}):",
                "        self.cache = {}",
                "        self.max_eintraege = max_eintraege",
                "",
                "    def hole_profil(self, user_id, req_id):",
                "        key = f'{user_id}:{req_id}'",
                "        if key in self.cache:",
                "            return self.cache[key]",
                "        daten = self.lade_upstream(user_id)",
                "        if len(self.cache) < self.max_eintraege:",
                "            self.cache[key] = daten",
                "        return daten",
            ]
            return cls._baue(
                rng, mess, prot, code,
                "Der Cache-Schlüssel enthält die eindeutige `req_id`, sodass wiederholte Anfragen desselben Nutzers den Cache nie treffen.",
                [
                    f"Der Cache ist mit maximal {max_e} Einträgen zu klein und verdrängt Einträge sofort wieder.",
                    "Der Upstream-Dienst ist überlastet und verzögert jede Antwort exponentiell.",
                    "CPU-Überlast verhindert das rechtzeitige Befüllen des Caches.",
                ],
                7, False,
            )
        if sz == "einheit_timeout":
            t_sek = rng.randint(4, 9)
            lat = rng.randint(18, 45)
            mess = (
                "| Last | Anfragen | Mittlere Serverzeit | Client-Abbruch nach | Fehlerquote |\n"
                "|---|---:|---:|---:|---:|\n"
                f"| niedrig | 200 | {lat} ms | {t_sek} ms | 100 % |\n"
                f"| mittel | 400 | {lat + 2} ms | {t_sek} ms | 100 % |"
            )
            prot = (
                f"09:10:00.000 INFO konfig timeout_sek={t_sek}\n"
                f"09:10:00.010 INFO req=11 start\n"
                f"09:10:00.{10 + t_sek:03d} ERR  req=11 ABBRUCH nach {t_sek} ms (Grenze erreicht)\n"
                f"09:10:00.{10 + lat:03d} INFO req=11 Server-Antwort 200 OK (zu spät)"
            )
            code = [
                f"KONFIG = {{'timeout_sek': {t_sek}}}",
                "",
                "def sende_anfrage(client, nutzlast):",
                "    # client.rufe_auf erwartet timeout_ms in Millisekunden",
                "    grenze_ms = KONFIG['timeout_sek']",
                "    return client.rufe_auf(nutzlast, timeout_ms=grenze_ms)",
            ]
            return cls._baue(
                rng, mess, prot, code,
                "Der in Sekunden konfigurierte Wert `timeout_sek` wird ohne Umrechnung (`* 1000`) als Millisekunden-Grenze übergeben.",
                [
                    "Der Server antwortet wegen Überlast überhaupt nicht mehr.",
                    "Die Nutzlast überschreitet die maximale Paketgröße des Protokolls.",
                    "Der Client verwirft HTTP-200-Antworten aufgrund eines falschen Status-Checks.",
                ],
                5, False,
            )
        # pool_leak
        pmax = rng.randint(4, 9)
        ok_m1 = rng.randint(40, 80)
        req_id = rng.randint(100, 290)
        mess = (
            f"| Minute | Anfragen ok | Fehler (ungültige Eingabe) | Belegte Pool-Plätze (Max {pmax}) |\n"
            "|---|---:|---:|---:|\n"
            f"| 1 | {ok_m1} | 0 | 0 |\n"
            f"| 2 | {ok_m1 - 2} | 2 | 2 |\n"
            f"| 3 | {ok_m1 - 10} | {pmax - 2} | {pmax} |\n"
            f"| 4 | 0 | 35 (POOL_ERSCHOEPFT) | {pmax} |"
        )
        prot = (
            f"11:02:10 ERR  req={req_id} ValueError: fehlendes Feld 'betrag'\n"
            f"11:02:11 INFO req={req_id + 1} ok (pool_belegt=1)\n"
            f"11:03:44 ERR  req={req_id + 52} PoolErschoepft: keine Verbindung frei ({pmax}/{pmax})"
        )
        code = [
            "def verarbeite(pool, auftrag):",
            "    conn = pool.hole()",
            "    if 'betrag' not in auftrag:",
            "        raise ValueError('fehlendes Feld')",
            "    erg = conn.speichere(auftrag['betrag'])",
            "    pool.freigeben(conn)",
            "    return erg",
        ]
        return cls._baue(
            rng, mess, prot, code,
            "Bei einem `ValueError` wird `pool.freigeben(conn)` übersprungen, sodass jeder Eingabefehler dauerhaft eine Pool-Verbindung blockiert.",
            [
                "Auch erfolgreiche Anfragen geben ihre Verbindung nie an den Pool zurück.",
                "Die Datenbank trennt Verbindungen wegen zu kurzer Leerlaufzeit.",
                "Die maximale Pool-Größe ist kleiner als die Anzahl gleichzeitiger Threads bei Last 0.",
            ],
            4, False,
        )

    @classmethod
    def _s2(cls, rng: random.Random) -> dict[str, Any]:
        sz = rng.choice(["quad_list", "retry_token"])
        if sz == "quad_list":
            n0 = rng.randint(2000, 3500)
            t0 = rng.randint(12, 22)
            mess = (
                "| Gespeicherte IDs | Latenz je Prüfung | Speicher | CPU | Festplatte |\n"
                "|---:|---:|---:|---:|---:|\n"
                f"| {n0} | {t0} ms | 18 MB | 45 % | 2 % |\n"
                f"| {n0 * 2} | {t0 * 4} ms | 35 MB | 92 % | 2 % |\n"
                f"| {n0 * 4} | {t0 * 16} ms | 69 MB | 99 % | 2 % |"
            )
            prot = (
                "14:00:01 WARN Cache-Warmup: 3 optionale Metadaten-Felder nachgeladen\n"
                f"14:04:12 INFO pruefe_stapel n={n0*2} dauer={t0*4}ms fehler=0\n"
                f"14:09:30 INFO pruefe_stapel n={n0*4} dauer={t0*16}ms fehler=0"
            )
            code = [
                "class DuplikatFilter:",
                "    def __init__(self):",
                "        self.gesehen = []",
                "",
                "    def pruefe_stapel(self, ids):",
                "        neu = []",
                "        for item_id in ids:",
                "            if item_id not in self.gesehen:",
                "                self.gesehen.append(item_id)",
                "                neu.append(item_id)",
                "        return neu",
            ]
            return cls._baue(
                rng, mess, prot, code,
                "Die Mitgliedschaftsprüfung `item_id not in self.gesehen` auf einer `list` führt zu quadratischer Laufzeit O(n²) bei linear wachsendem Speicher.",
                [
                    "Ein Festplatten-Engpass bremst das Nachladen der Metadaten-Felder.",
                    "Ein Speicherleck führt zu exponentiellem Speicherwachstum und Auslagerung (Swapping).",
                    "Das Cache-Warmup löst eine Endlosschleife mit Datenverlust aus.",
                ],
                8, False,
            )
        # retry_token
        n_ok = rng.randint(120, 200)
        n_to = rng.randint(8, 19)
        mess = (
            "| Zeitraum | Gesendete Aufträge | Client-Timeouts (mit Retry) | Verbuchte Beträge im Zielsystem |\n"
            "|---|---:|---:|---:|\n"
            f"| Stunde 1 | {n_ok} | 0 | {n_ok} |\n"
            f"| Stunde 2 | {n_ok} | {n_to} | {n_ok + n_to} |"
        )
        prot = (
            "15:11:02.100 INFO client sende auftrag=A44 tx_id=TX-901\n"
            "15:11:03.100 WARN client TIMEOUT auftrag=A44 -> Retry 1\n"
            "15:11:03.140 INFO server verbucht tx_id=TX-901 (OK, Antwort verworfen)\n"
            "15:11:03.200 INFO client sende auftrag=A44 tx_id=TX-902\n"
            "15:11:03.420 INFO server verbucht tx_id=TX-902 (OK)"
        )
        code = [
            "def uebermittle_sicher(api, auftrag):",
            "    for versuch in range(3):",
            "        tx_id = erzeuge_neue_tx_id()",
            "        try:",
            "            return api.buche(auftrag, idempotenz_key=tx_id)",
            "        except TimeoutError:",
            "            continue",
            "    raise RuntimeError('fehlgeschlagen')",
        ]
        return cls._baue(
            rng, mess, prot, code,
            "Die `tx_id` wird bei jedem Retry-Durchlauf neu erzeugt, sodass der Server Wiederholungen nach langsamen Timeouts als neue Buchungen verbucht.",
            [
                "Der Server ignoriert das Feld `idempotenz_key` vollständig, auch bei gleicher `tx_id`.",
                "Ein Rundungsfehler in der Summenbildung addiert in Stunde 2 zufällige Beträge.",
                "Die Retry-Schleife wiederholt niemals, sondern bricht schon beim ersten Timeout ab.",
            ],
            3, False,
        )

    @classmethod
    def _s3(cls, rng: random.Random) -> dict[str, Any]:
        sz = rng.choice(["lock_io", "thundering_herd"])
        if sz == "lock_io":
            io_ms = rng.randint(45, 75)
            mess = (
                "| Parallele Worker | Durchsatz (Anfr./s) | Mittlere Latenz | CPU-Auslastung | Fehler |\n"
                "|---:|---:|---:|---:|---:|\n"
                f"| 1 | {round(1000 / io_ms, 1)} | {io_ms} ms | 6 % | 0 |\n"
                f"| 4 | {round(1000 / io_ms, 1)} | {io_ms * 4} ms | 7 % | 0 |\n"
                f"| 8 | {round(1000 / io_ms, 1)} | {io_ms * 8} ms | 7 % | 0 |"
            )
            prot = (
                "16:00:00.000 INFO W1 hole_daten key=K1 -> starte Netzabruf\n"
                "16:00:00.002 WARN W2 Hilfs-Logpuffer bei 60 % (rotiert planmäßig)\n"
                f"16:00:00.{io_ms:03d} INFO W1 Netzabruf fertig ({io_ms} ms)\n"
                f"16:00:00.{io_ms + 1:03d} INFO W2 hole_daten key=K2 -> starte Netzabruf\n"
                f"16:00:00.{io_ms * 2 + 1:03d} INFO W2 Netzabruf fertig ({io_ms} ms)"
            )
            code = [
                "import threading",
                "",
                "class DatenLader:",
                "    def __init__(self, netz):",
                "        self.netz = netz",
                "        self.cache = {}",
                "        self.lock = threading.Lock()",
                "",
                "    def hole_daten(self, key):",
                "        with self.lock:",
                "            if key in self.cache:",
                "                return self.cache[key]",
                "            wert = self.netz.abruf(key)  # blockierender Netzabruf (~60 ms)",
                "            self.cache[key] = wert",
                "            return wert",
            ]
            return cls._baue(
                rng, mess, prot, code,
                "Die Sperre `self.lock` bleibt während des blockierenden Netzabrufs `self.netz.abruf(key)` gehalten, sodass alle Worker streng hintereinander statt parallel laufen.",
                [
                    "Die CPU-Kerne sind durch das Python-GIL bei rechenintensiver Verarbeitung zu 100 % ausgelastet.",
                    "Die Logpuffer-Rotation bei 60 % blockiert den Netzwerk-Socket dauerhaft.",
                    "Der Remote-Server begrenzt die Bandbreite je Schlüssel `K1` und `K2` auf 1 Anfrage/s.",
                    "Der Cache verwirft Einträge sofort wieder, obwohl `K1` und `K2` bereits abgefragt wurden.",
                ],
                10, True,
            )
        # thundering_herd
        ttl = rng.choice([60, 120, 180])
        n_w = rng.randint(25, 45)
        mess = (
            "| Zeit | Cache-Treffer | DB-Abfragen/s | P99-Latenz | DB-CPU |\n"
            "|---|---:|---:|---:|---:|\n"
            "| 10:00:30 | 99 % | 1 | 4 ms | 5 % |\n"
            f"| 10:{ttl // 60:02d}:00 | 0 % | {n_w} | 620 ms | 98 % |\n"
            f"| 10:{ttl // 60:02d}:05 | 99 % | 1 | 5 ms | 6 % |\n"
            f"| 10:{(2 * ttl) // 60:02d}:00 | 0 % | {n_w} | 640 ms | 99 % |"
        )
        prot = (
            f"10:00:00.001 INFO Start: alle 12 Katalog-Schlüssel mit TTL={ttl}s geladen\n"
            "10:00:48.200 WARN Client-77 langsame TLS-Verbindung (410 ms)\n"
            f"10:{ttl // 60:02d}:00.002 INFO W1..W{n_w}: CACHE_EXPIRED key='hauptkatalog' -> {n_w}x paralleler DB_LOAD\n"
            f"10:{ttl // 60:02d}:00.610 INFO DB_LOAD fertig, Cache neu geschrieben (TTL={ttl}s)"
        )
        code = [
            "class KatalogCache:",
            f"    def __init__(self, db, ttl_sek={ttl}):",
            "        self.db = db",
            "        self.ttl = ttl_sek",
            "        self.daten = {}  # key -> (wert, ablauf)",
            "",
            "    def hole(self, key, jetzt):",
            "        eintrag = self.daten.get(key)",
            "        if eintrag and jetzt < eintrag[1]:",
            "            return eintrag[0]",
            "        wert = self.db.lade_schwer(key)  # keine Einzel-Sperre / kein Jitter",
            "        self.daten[key] = (wert, jetzt + self.ttl)",
            "        return wert",
        ]
        return cls._baue(
            rng, mess, prot, code,
            f"Alle Einträge laufen gleichzeitig nach exakt {ttl}s ab, und ohne Einzel-Sperre (Singleflight) stoßen alle {n_w} Worker gleichzeitig denselben schweren DB-Abruf an (Thundering Herd).",
            [
                "Die langsame TLS-Verbindung von Client-77 blockiert die Datenbank für 620 ms.",
                "Ein dauerhaftes Speicherleck füllt den Cache und löst alle paar Minuten einen OOM-Neustart aus.",
                "Die Datenbank-Indizes fehlen vollständig, sodass jede Einzelabfrage permanent 600 ms dauert.",
                "Der Vergleich `jetzt < eintrag[1]` ist invertiert und verhindert jegliche Cache-Treffer.",
            ],
            11, True,
        )

    @classmethod
    def _s4(cls, rng: random.Random) -> dict[str, Any]:
        sz = rng.choice(["lex_zeit_evict", "retry_sturm"])
        if sz == "lex_zeit_evict":
            cap = rng.randint(40, 80)
            mess = (
                f"| Zeit (ms) | Cache-Füllstand (Max {cap}) | Trefferquote | Verdrängte Schlüssel (Typ) | Speicher |\n"
                "|---:|---:|---:|---|---:|\n"
                f"| 5000 | {cap} | 91 % | alte Einträge (t~1200) | 12 MB |\n"
                f"| 9500 | {cap} | 92 % | alte Einträge (t~4800) | 12 MB |\n"
                f"| 10050 | {cap} | 14 % | brandneue Einträge (t>10000) | 12 MB |\n"
                f"| 12000 | {cap} | 11 % | brandneue Einträge (t>10000) | 12 MB |"
            )
            prot = (
                "t=9800  WARN Hash-Bucket-Tiefe=2 (innerhalb Norm)\n"
                "t=9950  INFO PUT key=P9950 -> EVICT key=P5120 (zeit='5120')\n"
                "t=10001 INFO PUT key=P10001 -> EVICT key=P10001 (zeit='10001')\n"
                "t=10002 INFO PUT key=P10002 -> EVICT key=P10002 (zeit='10002')"
            )
            code = [
                "class ZeitCache:",
                f"    def __init__(self, kap={cap}):",
                "        self.kap = kap",
                "        self.werte = {}",
                "        self.zugriff = {}  # key -> Zeitstempel",
                "",
                "    def hole(self, key, jetzt_ms):",
                "        if key in self.werte:",
                "            self.zugriff[key] = str(jetzt_ms)",
                "            return self.werte[key]",
                "        return None",
                "",
                "    def setze(self, key, wert, jetzt_ms):",
                "        self.werte[key] = wert",
                "        self.zugriff[key] = str(jetzt_ms)",
                "        if len(self.werte) > self.kap:",
                "            aeltester = min(self.zugriff, key=lambda k: self.zugriff[k])",
                "            del self.werte[aeltester]",
                "            del self.zugriff[aeltester]",
            ]
            return cls._baue(
                rng, mess, prot, code,
                "Die Zeitstempel werden als ungepolsterte Strings (`str(jetzt_ms)`) gespeichert; ab `t >= 10000` (5 Ziffern) ist `'10001' < '9950'` lexikographisch kleiner als 4-stellige alte Zeiten, sodass `min()` jeden neuen Eintrag sofort wieder verdrängt.",
                [
                    "Eine Hash-Kollision in Bucket-Tiefe 2 überschreibt ab t=10000 alle neuen Schlüssel.",
                    f"Die Kapazität `kap={cap}` läuft bei t=10000 erstmals voll und ist generell zu klein.",
                    "Ein 32-Bit-Integer-Überlauf des Zeitstempels `jetzt_ms` macht neue Zeiten negativ.",
                    "Ein Speicherleck zwingt das Betriebssystem ab 12 MB zum Verwerfen neuer Cache-Einträge.",
                ],
                15, True,
            )
        # retry_sturm
        t_cli = rng.randint(180, 220)
        lat_norm = t_cli - 60
        lat_last = t_cli + 35
        mess = (
            "| Nutzer-Anfr./s | Backend-Aufrufe/s | Backend-Antwortzeit | Client-Erfolgsquote | RAM |\n"
            "|---:|---:|---:|---:|---:|\n"
            f"| 20 | 20 | {lat_norm} ms | 100 % | 76 % |\n"
            f"| 40 | 40 | {t_cli - 15} ms | 100 % | 77 % |\n"
            f"| 50 | 200 | {lat_last} ms | 0 % | 78 % |"
        )
        prot = (
            "18:20:01.000 WARN Speicherbelegung bei 78 % (Schwelle 85 %)\n"
            f"18:20:02.000 INFO req=501 Versuch 1/4 gesendet (timeout={t_cli}ms)\n"
            f"18:20:02.{t_cli:03d} WARN req=501 Client-Timeout -> sofortiger Retry 2/4\n"
            f"18:20:02.{lat_last:03d} INFO backend req=501(v1) 200 OK in {lat_last}ms (Client bereits weg)\n"
            f"18:20:02.{t_cli * 2:03d} WARN req=501 Client-Timeout -> sofortiger Retry 3/4"
        )
        code = [
            "def anfrage_mit_retry(transport, payload):",
            f"    timeout_ms = {t_cli}",
            "    max_versuche = 4",
            "    for v in range(max_versuche):",
            "        try:",
            "            return transport.sende(payload, timeout_ms=timeout_ms)",
            "        except TimeoutError:",
            "            # Sofort wiederholen ohne Backoff oder Timeout-Anpassung",
            "            continue",
            "    raise TimeoutError('alle Versuche abgelaufen')",
        ]
        return cls._baue(
            rng, mess, prot, code,
            f"Sobald die Backend-Antwortzeit knapp über dem festen Client-Timeout ({t_cli} ms) liegt, bricht der Client ab und feuert sofort ohne Backoff 3 weitere Versuche ab (4× Backend-Last), obwohl das Backend noch korrekt in {lat_last} ms antwortet.",
            [
                "Der RAM-Engpass bei 78 % löst permanente OOM-Abbrüche im Backend aus.",
                "Das Backend stürzt ab 50 Anfragen/s ab und liefert überhaupt keine 200-OK-Antworten mehr.",
                "Die Schleife `range(max_versuche)` führt einen Off-by-one-Fehler aus und sendet 50× pro Anfrage.",
                "Ein Deadlock im Transport-Layer verhindert bereits bei 20 Anfragen/s jede Antwort.",
            ],
            6, True,
        )

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        loes = aufgabe["loesung"]
        obj = _extrahiere_json(antwort)
        u_gef = ""
        z_gef = None
        if isinstance(obj, dict):
            u_gef = str(obj.get("ursache", "")).strip().upper()
            if "code_zeile" in obj:
                try:
                    z_gef = int(obj["code_zeile"])
                except Exception:
                    z_gef = None
        else:
            m = re.search(r"\b(U[1-5])\b", _sicher_text(antwort), flags=re.I)
            if m:
                u_gef = m.group(1).upper()

        if u_gef != loes["wahre_id"]:
            return 0.0, f"Falsche Ursache (erwartet {loes['wahre_id']}, erhalten {u_gef or 'keine'})."
        if not loes["mit_zeile"]:
            return 1.0, f"Ursache {loes['wahre_id']} korrekt erkannt."
        if z_gef is not None and abs(z_gef - loes["code_zeile"]) <= 2:
            return 1.0, f"Ursache {loes['wahre_id']} und Code-Zeile ({z_gef}) korrekt."
        return 0.75, f"Ursache {loes['wahre_id']} korrekt, Code-Zeile abweichend (erwartet ~{loes['code_zeile']}, erhalten {z_gef})."

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```json\n" + aufgabe["loesung"]["gut"] + "\n```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```json\n" + s + "\n```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# 10. automatisieren — Ablaufskript mit Wiederanlauf und Fehlerfällen
# ---------------------------------------------------------------------------

class AufgabeAutomatisieren(_BasisAufgabe):
    """Ablaufskripte mit Checkpointing, Wiederanlauf, Retries, DAG, Sperre & Rollback."""

    @classmethod
    def erzeuge(cls, stufe: int, saat: int) -> dict[str, Any]:
        rng = _rng("automatisieren", stufe, saat)
        if stufe == 1:
            return cls._s1(rng)
        if stufe == 2:
            return cls._s2(rng)
        if stufe == 3:
            return cls._s3(rng)
        if stufe == 4:
            return cls._s4(rng)
        raise ValueError(f"Ungültige Stufe: {stufe}")

    @classmethod
    def _s1(cls, rng: random.Random) -> dict[str, Any]:
        fn = rng.choice(["fuehre_ablauf_aus", "starte_stapel", "verarbeite_reihe", "laufe_auftraege", "stapel_dienst", "skript_lauf"])
        dom = rng.choice(["Datensicherung", "Bestandsabgleich", "Messdaten-Export", "Berichts-Erstellung", "Paket-Prüfung"])
        jobs = [f"{rng.choice(['sync', 'export', 'pruef', 'pack', 'lade', 'send'])}_{rng.randint(10, 99)}_{i}" for i in range(1, 6)]
        text = (
            f"Szenario ({dom}, Beispiel-Aufträge z. B. `{jobs[0]}`, `{jobs[1]}`):\n"
            f"Schreibe eine Python-Funktion `def {fn}(api, auftraege):` (nur Standardbibliothek) für ein wiederanlauffähiges Ablaufskript.\n"
            "`auftraege` ist eine Liste von Auftrags-IDs (Strings).\n"
            "Gegebene `api`-Schnittstelle:\n"
            "- `api.erledigt()` → `set[str]` der bereits in früheren Läufen abgeschlossenen Auftrags-IDs.\n"
            "- `api.arbeite(auftrag_id)` → führt den Auftrag aus. Kann `api.DauerFehler` (fachlicher Fehler) oder `api.AbsturzFehler` (harter Prozessabbruch) werfen.\n"
            "- `api.markiere_erledigt(auftrag_id)` → speichert den Checkpoint dauerhaft.\n\n"
            "Regeln:\n"
            "1. Arbeite `auftraege` in gegebener Reihenfolge ab.\n"
            "2. Ist eine ID bereits in `api.erledigt()`, rufe `api.arbeite` NICHT erneut auf (Idempotenz bei Wiederanlauf!).\n"
            "3. Nach erfolgreichem `api.arbeite(aid)` rufe sofort `api.markiere_erledigt(aid)` auf.\n"
            "4. Bei `api.DauerFehler`: nicht abbrechen, ID zu `'fehlgeschlagen'` hinzufügen und mit dem nächsten Auftrag weitermachen.\n"
            "5. `api.AbsturzFehler` NICHT abfangen (muss nach außen durchgereicht werden, damit der Neustart greift).\n"
            "6. Rückgabe: `{'erledigt': sorted_alle_erledigten_aus_auftraege, 'fehlgeschlagen': [...], 'neu_ausgefuehrt': int}`.\n"
            "Antworte mit einem Python-Codeblock."
        )
        gut = (
            f"def {fn}(api, auftraege):\n"
            "    schon = set(api.erledigt())\n"
            "    erledigt = []\n"
            "    fehl = []\n"
            "    neu = 0\n"
            "    for aid in auftraege:\n"
            "        if aid in schon:\n"
            "            erledigt.append(aid)\n"
            "            continue\n"
            "        try:\n"
            "            api.arbeite(aid)\n"
            "        except api.DauerFehler:\n"
            "            fehl.append(aid)\n"
            "            continue\n"
            "        api.markiere_erledigt(aid)\n"
            "        schon.add(aid)\n"
            "        erledigt.append(aid)\n"
            "        neu += 1\n"
            "    return {'erledigt': sorted(erledigt), 'fehlgeschlagen': fehl, 'neu_ausgefuehrt': neu}\n"
        )
        # Schlecht 1: vergisst Wiederanlauf (ruft alles erneut auf, markiert nichts)
        sch1 = (
            f"def {fn}(api, auftraege):\n"
            "    erl, fehl = [], []\n"
            "    for aid in auftraege:\n"
            "        try:\n"
            "            api.arbeite(aid); erl.append(aid)\n"
            "        except Exception:\n"
            "            fehl.append(aid)\n"
            "    return {'erledigt': sorted(erl), 'fehlgeschlagen': fehl, 'neu_ausgefuehrt': len(erl)}\n"
        )
        # Schlecht 2: fängt AbsturzFehler ab (schluckt Crash!) und markiert erst am Schluss
        sch2 = (
            f"def {fn}(api, auftraege):\n"
            "    erl, fehl = [], []\n"
            "    for aid in auftraege:\n"
            "        try:\n"
            "            api.arbeite(aid); erl.append(aid)\n"
            "        except Exception:\n"
            "            fehl.append(aid)\n"
            "    for aid in erl: api.markiere_erledigt(aid)\n"
            "    return {'erledigt': sorted(erl), 'fehlgeschlagen': fehl, 'neu_ausgefuehrt': len(erl)}\n"
        )
        # Schlecht 3: bricht beim ersten DauerFehler komplett ab
        sch3 = (
            f"def {fn}(api, auftraege):\n"
            "    erl = []\n"
            "    for aid in auftraege:\n"
            "        api.arbeite(aid); api.markiere_erledigt(aid); erl.append(aid)\n"
            "    return {'erledigt': sorted(erl), 'fehlgeschlagen': [], 'neu_ausgefuehrt': len(erl)}\n"
        )
        harness = f"""
class _Dauer(Exception): pass
class _Absturz(Exception): pass

class _ApiS1:
    DauerFehler = _Dauer
    AbsturzFehler = _Absturz
    def __init__(self, dauer_ids=(), crash_bei=None):
        self._erl = set()
        self.aufrufe = []
        self._dauer = set(dauer_ids)
        self._crash_bei = crash_bei
        self._crashed = False
    def erledigt(self): return set(self._erl)
    def markiere_erledigt(self, aid): self._erl.add(aid)
    def arbeite(self, aid):
        self.aufrufe.append(aid)
        if aid == self._crash_bei and not self._crashed:
            self._crashed = True
            raise _Absturz('Stromausfall')
        if aid in self._dauer:
            raise _Dauer('ungueltig')

def zz_teste_auto(szen):
    jobs = {jobs!r}
    if szen == 'normal':
        a = _ApiS1()
        r = {fn}(a, jobs)
        return r == {{'erledigt': sorted(jobs), 'fehlgeschlagen': [], 'neu_ausgefuehrt': len(jobs)}} and a.aufrufe == jobs
    if szen == 'dauer':
        a = _ApiS1(dauer_ids=[jobs[1], jobs[3]])
        r = {fn}(a, jobs)
        erw_e = sorted([jobs[0], jobs[2], jobs[4]])
        return r['erledigt'] == erw_e and r['fehlgeschlagen'] == [jobs[1], jobs[3]] and r['neu_ausgefuehrt'] == 3
    if szen == 'wiederanlauf':
        a = _ApiS1(crash_bei=jobs[2])
        crashed = False
        try:
            {fn}(a, jobs)
        except _Absturz:
            crashed = True
        if not crashed:
            return False
        # Zweiter Lauf: jobs[0] und jobs[1] dürfen NICHT nochmal in arbeite() laufen!
        vor = list(a.aufrufe)
        r2 = {fn}(a, jobs)
        nach = a.aufrufe[len(vor):]
        return r2['erledigt'] == sorted(jobs) and r2['neu_ausgefuehrt'] == 3 and nach == jobs[2:]
    if szen == 'alle_schon_fertig':
        a = _ApiS1()
        for j in jobs: a.markiere_erledigt(j)
        r = {fn}(a, jobs)
        return r['erledigt'] == sorted(jobs) and r['neu_ausgefuehrt'] == 0 and a.aufrufe == []
    return False
"""
        return dict(
            text=text,
            loesung=dict(harness=harness, szenarien=["normal", "dauer", "wiederanlauf", "alle_schon_fertig"], gut=gut, schlecht=[sch1, sch2, sch3]),
            bilder=[],
        )

    @classmethod
    def _s2(cls, rng: random.Random) -> dict[str, Any]:
        fn = rng.choice(["lauf_mit_retry", "stapel_robust", "ausfuehren_sicher", "verarbeite_mit_retry", "robuster_ablauf", "wiederanlauf_skript"])
        dom = rng.choice(["Datei-Übertragung", "Rechnungs-Stapel", "Sensor-Import", "Archiv-Abgleich", "Katalog-Update"])
        max_v = rng.randint(2, 4)
        jobs = [f"{rng.choice(['lade', 'sende', 'baue', 'pruef', 'hole', 'schreib'])}_{rng.randint(10, 99)}_{i}" for i in range(1, 6)]
        text = (
            f"Szenario ({dom}, Beispiel-IDs z. B. `{jobs[0]}`, `{jobs[1]}`):\n"
            f"Schreibe eine Python-Funktion `def {fn}(api, auftraege):` (nur Standardbibliothek).\n"
            "Gegebene `api`-Schnittstelle:\n"
            "- `api.erledigt()` → `set[str]` bereits abgeschlossener Auftrags-IDs.\n"
            "- `api.arbeite(aid)` → kann werfen: `api.TempFehler` (vorübergehend), `api.DauerFehler` (dauerhaft), `api.AbsturzFehler` (harter Abbruch).\n"
            "- `api.markiere_erledigt(aid)` → speichert Checkpoint dauerhaft.\n\n"
            "Regeln:\n"
            "1. Bereits erledigte Aufträge überspringen (nicht erneut ausführen).\n"
            f"2. Bei `api.TempFehler` wiederhole denselben Auftrag bis insgesamt höchstens `{max_v}` Versuche (Erstversuch + {max_v - 1} Wiederholungen). Scheitern alle `{max_v}` Versuche → Auftrag in `'fehlgeschlagen'`.\n"
            "3. Bei `api.DauerFehler`: SOFORT als `'fehlgeschlagen'` erfassen — KEINE Wiederholung!\n"
            "4. Bei `api.AbsturzFehler`: NICHT abfangen (sofort nach außen werfen).\n"
            "5. Erfolgreiche Aufträge sofort mit `api.markiere_erledigt(aid)` sichern.\n"
            "6. Rückgabe: `{'erledigt': sorted(...), 'fehlgeschlagen': [...], 'versuche_gesamt': int}` (`versuche_gesamt` = Anzahl der `api.arbeite`-Aufrufe in diesem Lauf).\n"
            "Antworte mit einem Python-Codeblock."
        )
        gut = (
            f"def {fn}(api, auftraege):\n"
            "    schon = set(api.erledigt())\n"
            "    erledigt = []\n"
            "    fehl = []\n"
            "    versuche = 0\n"
            "    for aid in auftraege:\n"
            "        if aid in schon:\n"
            "            erledigt.append(aid)\n"
            "            continue\n"
            "        ok = False\n"
            f"        for _ in range({max_v}):\n"
            "            versuche += 1\n"
            "            try:\n"
            "                api.arbeite(aid)\n"
            "                ok = True\n"
            "                break\n"
            "            except api.TempFehler:\n"
            "                continue\n"
            "            except api.DauerFehler:\n"
            "                break\n"
            "        if ok:\n"
            "            api.markiere_erledigt(aid)\n"
            "            schon.add(aid)\n"
            "            erledigt.append(aid)\n"
            "        else:\n"
            "            fehl.append(aid)\n"
            "    return {'erledigt': sorted(erledigt), 'fehlgeschlagen': fehl, 'versuche_gesamt': versuche}\n"
        )
        # Schlecht 1: wiederholt auch bei DauerFehler!
        sch1 = gut.replace("except api.DauerFehler:\n                break", "except api.DauerFehler:\n                continue")
        # Schlecht 2: kein Retry bei TempFehler
        sch2 = gut.replace(f"for _ in range({max_v}):", "for _ in range(1):")
        # Schlecht 3: fängt AbsturzFehler ab und vergisst Checkpoint
        sch3 = (
            f"def {fn}(api, auftraege):\n"
            "    erl, fehl, v = [], [], 0\n"
            "    for aid in auftraege:\n"
            "        v += 1\n"
            "        try:\n"
            "            api.arbeite(aid); erl.append(aid)\n"
            "        except Exception:\n"
            "            fehl.append(aid)\n"
            "    return {'erledigt': sorted(erl), 'fehlgeschlagen': fehl, 'versuche_gesamt': v}\n"
        )
        harness = f"""
class _Temp(Exception): pass
class _Dauer(Exception): pass
class _Absturz(Exception): pass

class _ApiS2:
    TempFehler = _Temp
    DauerFehler = _Dauer
    AbsturzFehler = _Absturz
    def __init__(self, temp_plan=None, dauer_ids=(), crash_bei=None):
        self._erl = set()
        self.aufrufe = []
        self._temp = dict(temp_plan or {{}})
        self._dauer = set(dauer_ids)
        self._crash_bei = crash_bei
        self._crashed = False
    def erledigt(self): return set(self._erl)
    def markiere_erledigt(self, aid): self._erl.add(aid)
    def arbeite(self, aid):
        self.aufrufe.append(aid)
        if aid == self._crash_bei and not self._crashed:
            self._crashed = True
            raise _Absturz('Crash')
        if aid in self._dauer:
            raise _Dauer('dauer')
        if self._temp.get(aid, 0) > 0:
            self._temp[aid] -= 1
            raise _Temp('temp')

def zz_teste_auto(szen):
    jobs = {jobs!r}
    if szen == 'temp_erfolg':
        a = _ApiS2(temp_plan={{jobs[1]: {max_v - 1}}})
        r = {fn}(a, jobs)
        return r['erledigt'] == sorted(jobs) and r['fehlgeschlagen'] == [] and r['versuche_gesamt'] == len(jobs) + {max_v - 1}
    if szen == 'temp_erschoepft':
        a = _ApiS2(temp_plan={{jobs[2]: {max_v + 2}}})
        r = {fn}(a, jobs)
        return jobs[2] in r['fehlgeschlagen'] and a.aufrufe.count(jobs[2]) == {max_v} and len(r['erledigt']) == len(jobs) - 1
    if szen == 'dauer_kein_retry':
        a = _ApiS2(dauer_ids=[jobs[0], jobs[3]])
        r = {fn}(a, jobs)
        return a.aufrufe.count(jobs[0]) == 1 and a.aufrufe.count(jobs[3]) == 1 and r['fehlgeschlagen'] == [jobs[0], jobs[3]]
    if szen == 'crash_und_resume':
        a = _ApiS2(temp_plan={{jobs[0]: 1}}, crash_bei=jobs[2])
        crashed = False
        try:
            {fn}(a, jobs)
        except _Absturz:
            crashed = True
        if not crashed: return False
        vor = len(a.aufrufe)
        r2 = {fn}(a, jobs)
        nach = a.aufrufe[vor:]
        return r2['erledigt'] == sorted(jobs) and nach == jobs[2:] and r2['versuche_gesamt'] == 3
    return False
"""
        return dict(
            text=text,
            loesung=dict(harness=harness, szenarien=["temp_erfolg", "temp_erschoepft", "dauer_kein_retry", "crash_und_resume"], gut=gut, schlecht=[sch1, sch2, sch3]),
            bilder=[],
        )

    @classmethod
    def _s3(cls, rng: random.Random) -> dict[str, Any]:
        # DAG + Sperre (try/finally) + Transitiv-Blockieren + Temp/Dauer + Crash-Resume
        fn = rng.choice(["fuehre_dag_aus", "plane_und_laufe", "steuere_pipeline", "dag_ablauf", "abhaengigkeits_lauf", "paket_pipeline"])
        dom = rng.choice(["Build-Pipeline", "Daten-Aufbereitung", "Veröffentlichung", "Prüf-Kette", "Synchronisation"])
        max_v = rng.randint(2, 4)
        p = rng.choice(["A", "J", "S", "T", "B", "D", "K", "P"])
        basis_nr = rng.randint(10, 89)
        ids = [f"{p}{basis_nr + i}" for i in range(6)]
        text = (
            f"Szenario ({dom}, Beispiel-Knoten z. B. `{ids[0]}`, `{ids[1]}`):\n"
            f"Schreibe eine Python-Funktion `def {fn}(api, auftraege):` (nur Standardbibliothek).\n"
            "`auftraege` ist eine Liste von Wörterbüchern `{'id': str, 'vorgaenger': [str, ...]}` (azyklischer Graph, beliebige Eingabereihenfolge).\n"
            "Gegebene `api`-Schnittstelle:\n"
            "- `api.sperre()` / `api.entsperre()`: Sperre zu Beginn erwerben und beim Verlassen (auch bei Ausnahme!) per `finally` wieder freigeben.\n"
            "- `api.zustand()` → `dict[str, str]` bereits gespeicherter Status (`'erledigt'` oder `'fehlgeschlagen'`).\n"
            "- `api.speichere(aid, status)` → speichert `'erledigt'` oder `'fehlgeschlagen'` dauerhaft.\n"
            "- `api.arbeite(aid)` → kann `api.TempFehler`, `api.DauerFehler` oder `api.AbsturzFehler` werfen.\n\n"
            "Regeln:\n"
            "1. Sperre mit `api.sperre()` holen und in `finally: api.entsperre()` immer freigeben.\n"
            "2. Verarbeite Aufträge in gültiger topologischer Reihenfolge (bei mehreren bereiten: lexikographisch kleinste `id` zuerst).\n"
            "3. Hat ein Auftrag bereits den Status `'erledigt'` in `api.zustand()`, überspringe ihn (kein `arbeite`-Aufruf).\n"
            "4. Ist mindestens ein Vorgänger `'fehlgeschlagen'` oder `'blockiert'`, darf der Auftrag NICHT gestartet werden — er erhält den Status `'blockiert'` (transitiv!).\n"
            f"5. Sonst ausführen: bei `api.TempFehler` bis höchstens `{max_v}` Gesamtversuche; bei `api.DauerFehler` sofort `'fehlgeschlagen'` (kein Retry); `api.AbsturzFehler` nicht abfangen (Sperre wird via `finally` freigegeben!).\n"
            "6. Erfolg oder Fehlschlag sofort mit `api.speichere(aid, status)` sichern.\n"
            "7. Rückgabe: `{'erledigt': sorted(...), 'fehlgeschlagen': sorted(...), 'blockiert': sorted(...)}`.\n"
            "Antworte mit einem Python-Codeblock."
        )
        gut = (
            f"def {fn}(api, auftraege):\n"
            "    api.sperre()\n"
            "    try:\n"
            "        status = dict(api.zustand())\n"
            "        vorg = {a['id']: list(a.get('vorgaenger', [])) for a in auftraege}\n"
            "        offen = set(vorg.keys())\n"
            "        ordnung = []\n"
            "        erledigt_topo = set()\n"
            "        while offen:\n"
            "            bereit = sorted(k for k in offen if all(v in erledigt_topo for v in vorg[k]))\n"
            "            if not bereit:\n"
            "                break\n"
            "            u = bereit[0]\n"
            "            ordnung.append(u)\n"
            "            offen.remove(u)\n"
            "            erledigt_topo.add(u)\n"
            "        for aid in ordnung:\n"
            "            if status.get(aid) == 'erledigt':\n"
            "                continue\n"
            "            if any(status.get(v) in ('fehlgeschlagen', 'blockiert') for v in vorg[aid]):\n"
            "                status[aid] = 'blockiert'\n"
            "                continue\n"
            "            if status.get(aid) == 'fehlgeschlagen':\n"
            "                continue\n"
            "            ok = False\n"
            f"            for _ in range({max_v}):\n"
            "                try:\n"
            "                    api.arbeite(aid)\n"
            "                    ok = True\n"
            "                    break\n"
            "                except api.TempFehler:\n"
            "                    continue\n"
            "                except api.DauerFehler:\n"
            "                    break\n"
            "            st = 'erledigt' if ok else 'fehlgeschlagen'\n"
            "            status[aid] = st\n"
            "            api.speichere(aid, st)\n"
            "        return {\n"
            "            'erledigt': sorted(k for k in vorg if status.get(k) == 'erledigt'),\n"
            "            'fehlgeschlagen': sorted(k for k in vorg if status.get(k) == 'fehlgeschlagen'),\n"
            "            'blockiert': sorted(k for k in vorg if status.get(k) == 'blockiert'),\n"
            "        }\n"
            "    finally:\n"
            "        api.entsperre()\n"
        )
        # Schlecht 1: ignoriert Abhängigkeiten, läuft einfach in Listenreihenfolge & ohne Sperre
        sch1 = (
            f"def {fn}(api, auftraege):\n"
            "    erl, fehl = [], []\n"
            "    for a in auftraege:\n"
            "        try:\n"
            "            api.arbeite(a['id']); api.speichere(a['id'], 'erledigt'); erl.append(a['id'])\n"
            "        except Exception:\n"
            "            fehl.append(a['id'])\n"
            "    return {'erledigt': sorted(erl), 'fehlgeschlagen': sorted(fehl), 'blockiert': []}\n"
        )
        # Schlecht 2: entsperrt NICHT im finally (bei Crash bleibt Sperre hängen) & blockiert nicht transitiv
        sch2 = gut.replace("    try:\n", "").replace("    finally:\n        api.entsperre()\n", "    api.entsperre()\n").replace("('fehlgeschlagen', 'blockiert')", "('fehlgeschlagen',)")
        # Schlecht 3: fängt AbsturzFehler ab und wiederholt DauerFehler
        sch3 = gut.replace("except api.DauerFehler:\n                    break", "except Exception:\n                    continue")

        a1, a2, a3, a4, a5, a6 = ids
        # DAG (absichtlich unsortiert übergeben):
        # a1 -> a2 -> a4 -> a6; a1 -> a3 -> a5; a6 hängt von a4 ab
        dag = [
            {"id": a6, "vorgaenger": [a4]},
            {"id": a4, "vorgaenger": [a2]},
            {"id": a5, "vorgaenger": [a3]},
            {"id": a2, "vorgaenger": [a1]},
            {"id": a3, "vorgaenger": [a1]},
            {"id": a1, "vorgaenger": []},
        ]
        harness = f"""
class _Temp(Exception): pass
class _Dauer(Exception): pass
class _Absturz(Exception): pass

class _ApiS3:
    TempFehler = _Temp
    DauerFehler = _Dauer
    AbsturzFehler = _Absturz
    def __init__(self, temp_plan=None, dauer_ids=(), crash_bei=None):
        self._st = {{}}
        self.aufrufe = []
        self.gesperrt = False
        self.sperr_anz = 0
        self._temp = dict(temp_plan or {{}})
        self._dauer = set(dauer_ids)
        self._crash_bei = crash_bei
        self._crashed = False
    def sperre(self):
        if self.gesperrt: raise RuntimeError('Doppelte Sperre')
        self.gesperrt = True; self.sperr_anz += 1
    def entsperre(self):
        self.gesperrt = False
    def zustand(self): return dict(self._st)
    def speichere(self, aid, st): self._st[aid] = st
    def arbeite(self, aid):
        if not self.gesperrt: raise RuntimeError('Ohne Sperre gearbeitet')
        self.aufrufe.append(aid)
        if aid == self._crash_bei and not self._crashed:
            self._crashed = True; raise _Absturz('Crash')
        if aid in self._dauer: raise _Dauer('dauer')
        if self._temp.get(aid, 0) > 0:
            self._temp[aid] -= 1; raise _Temp('temp')

def zz_teste_auto(szen):
    dag = {dag!r}
    ids = {ids!r}
    a1, a2, a3, a4, a5, a6 = ids
    if szen == 'ordnung':
        a = _ApiS3(temp_plan={{a2: 1}})
        r = {fn}(a, dag)
        # Lexikographische Topo-Ordnung: a1, a2, a3, a4, a5, a6
        erw_order = [a1, a2, a2, a3, a4, a5, a6]
        return r == {{'erledigt': sorted(ids), 'fehlgeschlagen': [], 'blockiert': []}} and not a.gesperrt and a.aufrufe == erw_order
    if szen == 'transitiv_block':
        a = _ApiS3(dauer_ids=[a2])
        r = {fn}(a, dag)
        return (r['erledigt'] == sorted([a1, a3, a5]) and r['fehlgeschlagen'] == [a2]
                and r['blockiert'] == sorted([a4, a6]) and a4 not in a.aufrufe and a6 not in a.aufrufe
                and a.aufrufe.count(a2) == 1 and not a.gesperrt)
    if szen == 'crash_sperre_resume':
        a = _ApiS3(crash_bei=a4)
        crashed = False
        try:
            {fn}(a, dag)
        except _Absturz:
            crashed = True
        if not crashed or a.gesperrt: return False
        vor = len(a.aufrufe)
        r2 = {fn}(a, dag)
        nach = a.aufrufe[vor:]
        return r2['erledigt'] == sorted(ids) and not a.gesperrt and a1 not in nach and a2 not in nach and a3 not in nach
    return False
"""
        return dict(
            text=text,
            loesung=dict(harness=harness, szenarien=["ordnung", "transitiv_block", "crash_sperre_resume"], gut=gut, schlecht=[sch1, sch2, sch3]),
            bilder=[],
        )

    @classmethod
    def _s4(cls, rng: random.Random) -> dict[str, Any]:
        # Mehrphasig + Rollback in umgekehrter Reihenfolge + phasengenauer Wiederanlauf + DAG + Fehlerbudget + Sperre
        fn = rng.choice(["transaktion_ablauf", "steuere_phasen", "orchestrierung", "mehrphasen_lauf", "sicherer_rollout", "phasen_pipeline"])
        max_v = rng.randint(2, 3)
        max_fehler = 2
        p = rng.choice(["P", "W", "M", "K", "R", "N"])
        basis_nr = rng.randint(10, 89)
        ids = [f"{p}{basis_nr + i}" for i in range(5)]
        phasen = rng.choice([
            ["vorbereiten", "uebertragen", "freigeben"],
            ["laden", "pruefen", "buchen"],
            ["bauen", "testen", "ausrollen"],
            ["sichern", "wandeln", "ablegen"],
        ])
        ph0, ph1, ph2 = phasen
        text = (
            f"Szenario (Auftrags-IDs z. B. `{ids[0]}`, `{ids[1]}`):\n"
            f"Schreibe eine Python-Funktion `def {fn}(api, auftraege):` (nur Standardbibliothek) für eine transaktionale Mehrphasen-Automatisierung.\n"
            "`auftraege` ist eine Liste von `{'id': str, 'vorgaenger': [str, ...]}` (azyklisch, beliebige Reihenfolge).\n"
            f"Jeder Auftrag durchläuft nacheinander die 3 Phasen `{phasen}`.\n\n"
            "Gegebene `api`-Schnittstelle:\n"
            "- `api.sperre()` / `api.entsperre()`: Sperre zu Beginn holen, immer in `finally` freigeben.\n"
            "- `api.status_map()` → `dict[str, str]` gespeicherter Endstatus (`'erledigt'`, `'fehlgeschlagen'`).\n"
            "- `api.speichere_status(aid, status)` → speichert Endstatus dauerhaft.\n"
            "- `api.fertige_phasen(aid)` → `list[str]` bereits erfolgreich abgeschlossener Phasen dieses Auftrags (in Ausführungsreihenfolge).\n"
            "- `api.speichere_phase(aid, phase)` → sichert erfolgreiche Phase sofort dauerhaft.\n"
            "- `api.fuehre_phase(aid, phase)` → kann `api.TempFehler`, `api.DauerFehler` oder `api.AbsturzFehler` werfen.\n"
            "- `api.zurueckrollen(aid, phase)` → rollt eine bereits erledigte Phase zurück.\n\n"
            "Regeln:\n"
            "1. Verarbeite Aufträge in topologischer Reihenfolge (bei Gleichstand lexikographisch kleinste `id` zuerst).\n"
            "2. Bereits `'erledigt'`e Aufträge überspringen. Ist ein Vorgänger `'fehlgeschlagen'`, `'blockiert'` oder `'abgebrochen'`, markiere den Auftrag als `'blockiert'` (kein Start).\n"
            f"3. **Fehlerbudget** (Vorrang vor Regel 2!): Sobald in diesem Lauf (inkl. bereits als `'fehlgeschlagen'` gespeicherter Aufträge) insgesamt `>= {max_fehler}` Aufträge `'fehlgeschlagen'` sind, darf KEIN weiterer Auftrag mehr gestartet werden — alle restlichen noch offenen Aufträge erhalten den Status `'abgebrochen'` (auch wenn ein Vorgänger fehlgeschlagen war).\n"
            f"4. **Phasengenauer Wiederanlauf**: Überspringe für einen laufenden Auftrag alle Phasen, die bereits in `api.fertige_phasen(aid)` stehen!\n"
            f"5. **Retry & Fehler**: Je Phase bei `api.TempFehler` höchstens `{max_v}` Gesamtversuche; bei `api.DauerFehler` sofort abbrechen (kein Retry); `api.AbsturzFehler` NICHT abfangen (Sperre via `finally` freigeben!). Nach jeder erfolgreichen Phase sofort `api.speichere_phase(aid, phase)`.\n"
            "6. **Rückrollen (Rollback)**: Scheitert eine Phase endgültig (nach `TempFehler`-Erschöpfung oder `DauerFehler`), rufe `api.zurueckrollen(aid, ph)` für ALLE bisher abgeschlossenen Phasen dieses Auftrags (auch aus einem früheren Lauf vor Absturz!) in **umgekehrter Reihenfolge** auf, und speichere `api.speichere_status(aid, 'fehlgeschlagen')`.\n"
            "7. Sind alle 3 Phasen erfolgreich, speichere `api.speichere_status(aid, 'erledigt')`.\n"
            "8. Rückgabe: `{'erledigt': sorted(...), 'fehlgeschlagen': sorted(...), 'blockiert': sorted(...), 'abgebrochen': sorted(...)}`.\n"
            "Antworte mit einem Python-Codeblock."
        )
        gut = (
            f"def {fn}(api, auftraege):\n"
            f"    PHASEN = {phasen!r}\n"
            "    api.sperre()\n"
            "    try:\n"
            "        status = dict(api.status_map())\n"
            "        vorg = {a['id']: list(a.get('vorgaenger', [])) for a in auftraege}\n"
            "        offen = set(vorg.keys())\n"
            "        ordnung = []\n"
            "        topo_ok = set()\n"
            "        while offen:\n"
            "            bereit = sorted(k for k in offen if all(v in topo_ok for v in vorg[k]))\n"
            "            if not bereit: break\n"
            "            u = bereit[0]\n"
            "            ordnung.append(u); offen.remove(u); topo_ok.add(u)\n"
            "        for aid in ordnung:\n"
            "            if status.get(aid) in ('erledigt', 'fehlgeschlagen'):\n"
            "                continue\n"
            "            fehl_anz = sum(1 for k in vorg if status.get(k) == 'fehlgeschlagen')\n"
            f"            if fehl_anz >= {max_fehler}:\n"
            "                status[aid] = 'abgebrochen'\n"
            "                continue\n"
            "            if any(status.get(v) in ('fehlgeschlagen', 'blockiert', 'abgebrochen') for v in vorg[aid]):\n"
            "                status[aid] = 'blockiert'\n"
            "                continue\n"
            "            erledigte_ph = list(api.fertige_phasen(aid))\n"
            "            gescheitert = False\n"
            "            for ph in PHASEN:\n"
            "                if ph in erledigte_ph:\n"
            "                    continue\n"
            "                ok = False\n"
            f"                for _ in range({max_v}):\n"
            "                    try:\n"
            "                        api.fuehre_phase(aid, ph)\n"
            "                        ok = True\n"
            "                        break\n"
            "                    except api.TempFehler:\n"
            "                        continue\n"
            "                    except api.DauerFehler:\n"
            "                        break\n"
            "                if ok:\n"
            "                    api.speichere_phase(aid, ph)\n"
            "                    erledigte_ph.append(ph)\n"
            "                else:\n"
            "                    gescheitert = True\n"
            "                    break\n"
            "            if gescheitert:\n"
            "                for ph in reversed(erledigte_ph):\n"
            "                    api.zurueckrollen(aid, ph)\n"
            "                status[aid] = 'fehlgeschlagen'\n"
            "                api.speichere_status(aid, 'fehlgeschlagen')\n"
            "            else:\n"
            "                status[aid] = 'erledigt'\n"
            "                api.speichere_status(aid, 'erledigt')\n"
            "        return {\n"
            "            'erledigt': sorted(k for k in vorg if status.get(k) == 'erledigt'),\n"
            "            'fehlgeschlagen': sorted(k for k in vorg if status.get(k) == 'fehlgeschlagen'),\n"
            "            'blockiert': sorted(k for k in vorg if status.get(k) == 'blockiert'),\n"
            "            'abgebrochen': sorted(k for k in vorg if status.get(k) == 'abgebrochen'),\n"
            "        }\n"
            "    finally:\n"
            "        api.entsperre()\n"
        )
        # Schlecht 1: rollt in Vorwärts- statt Rückwärtsreihenfolge und vergisst Fehlerbudget
        sch1 = gut.replace("reversed(erledigte_ph)", "erledigte_ph").replace(f"if fehl_anz >= {max_fehler}:", "if False:")
        # Schlecht 2: vergisst Rollback komplett und startet nach Crash bei Phase 1 neu
        sch2 = gut.replace("if ph in erledigte_ph:\n                    continue", "pass").replace("api.zurueckrollen(aid, ph)", "pass")
        # Schlecht 3: fängt AbsturzFehler ab und vergisst Sperre
        sch3 = (
            f"def {fn}(api, auftraege):\n"
            "    erl, fehl = [], []\n"
            "    for a in auftraege:\n"
            "        try:\n"
            f"            for ph in {phasen!r}: api.fuehre_phase(a['id'], ph)\n"
            "            erl.append(a['id'])\n"
            "        except Exception:\n"
            "            fehl.append(a['id'])\n"
            "    return {'erledigt': sorted(erl), 'fehlgeschlagen': sorted(fehl), 'blockiert': [], 'abgebrochen': []}\n"
        )

        p1, p2, p3, p4, p5 = ids
        # p1 -> p3; p2 unabhängig; p4 unabhängig; p5 hängt von p4 ab
        dag = [
            {"id": p5, "vorgaenger": [p4]},
            {"id": p3, "vorgaenger": [p1]},
            {"id": p2, "vorgaenger": []},
            {"id": p4, "vorgaenger": []},
            {"id": p1, "vorgaenger": []},
        ]
        harness = f"""
class _Temp(Exception): pass
class _Dauer(Exception): pass
class _Absturz(Exception): pass

class _ApiS4:
    TempFehler = _Temp
    DauerFehler = _Dauer
    AbsturzFehler = _Absturz
    def __init__(self, temp=None, dauer=None, crash=None):
        self._st = {{}}
        self._ph = {{}}
        self.aufrufe = []
        self.rollbacks = []
        self.gesperrt = False
        self._temp = dict(temp or {{}})
        self._dauer = set(dauer or ())
        self._crash = crash
        self._crashed = False
    def sperre(self):
        if self.gesperrt: raise RuntimeError('Doppelte Sperre')
        self.gesperrt = True
    def entsperre(self): self.gesperrt = False
    def status_map(self): return dict(self._st)
    def speichere_status(self, aid, st): self._st[aid] = st
    def fertige_phasen(self, aid): return list(self._ph.get(aid, []))
    def speichere_phase(self, aid, ph): self._ph.setdefault(aid, []).append(ph)
    def fuehre_phase(self, aid, ph):
        if not self.gesperrt: raise RuntimeError('Ohne Sperre')
        self.aufrufe.append((aid, ph))
        if (aid, ph) == self._crash and not self._crashed:
            self._crashed = True; raise _Absturz('Crash')
        if (aid, ph) in self._dauer: raise _Dauer('dauer')
        if self._temp.get((aid, ph), 0) > 0:
            self._temp[(aid, ph)] -= 1; raise _Temp('temp')
    def zurueckrollen(self, aid, ph):
        if not self.gesperrt: raise RuntimeError('Ohne Sperre')
        self.rollbacks.append((aid, ph))

def zz_teste_auto(szen):
    dag = {dag!r}
    ids = {ids!r}
    p1, p2, p3, p4, p5 = ids
    if szen == 'rollback_ordnung':
        a = _ApiS4(dauer={{(p1, {ph2!r})}})
        r = {fn}(a, dag)
        return (r['fehlgeschlagen'] == [p1] and r['blockiert'] == [p3]
                and r['erledigt'] == sorted([p2, p4, p5]) and r['abgebrochen'] == []
                and a.rollbacks == [(p1, {ph1!r}), (p1, {ph0!r})] and not a.gesperrt)
    if szen == 'crash_mitte_phase':
        a = _ApiS4(crash=(p2, {ph1!r}))
        crashed = False
        try:
            {fn}(a, dag)
        except _Absturz:
            crashed = True
        if not crashed or a.gesperrt: return False
        vor = len(a.aufrufe)
        r2 = {fn}(a, dag)
        nach = a.aufrufe[vor:]
        return (r2['erledigt'] == sorted(ids) and not a.gesperrt
                and (p2, {ph0!r}) not in nach and (p2, {ph1!r}) in nach and (p1, {ph0!r}) not in nach)
    if szen == 'fehlerbudget':
        a = _ApiS4(dauer={{(p1, {ph0!r}), (p2, {ph1!r})}})
        r = {fn}(a, dag)
        gestartet = {{aid for aid, _ in a.aufrufe}}
        return (r['fehlgeschlagen'] == sorted([p1, p2]) and r['abgebrochen'] == sorted([p3, p4, p5])
                and r['erledigt'] == [] and p3 not in gestartet and p4 not in gestartet and p5 not in gestartet
                and a.rollbacks == [(p2, {ph0!r})] and not a.gesperrt)
    if szen == 'crash_dann_rollback':
        a = _ApiS4(crash=(p1, {ph1!r}), dauer={{(p1, {ph1!r})}})
        try:
            {fn}(a, dag)
            return False
        except _Absturz:
            pass
        r2 = {fn}(a, dag)
        return r2['fehlgeschlagen'] == [p1] and r2['blockiert'] == [p3] and a.rollbacks == [(p1, {ph0!r})] and not a.gesperrt
    return False
"""
        return dict(
            text=text,
            loesung=dict(harness=harness, szenarien=["rollback_ordnung", "crash_mitte_phase", "fehlerbudget", "crash_dann_rollback"], gut=gut, schlecht=[sch1, sch2, sch3]),
            bilder=[],
        )

    @classmethod
    def werte(cls, aufgabe: dict[str, Any], antwort: str, rahmen: Any) -> tuple[float, str]:
        code = _extrahiere_code(antwort, ("python", "py"))
        loes = aufgabe["loesung"]
        szen = loes["szenarien"]
        voll = code + "\n" + loes["harness"]
        ok, res = _fuehre_sicher(rahmen, voll, "zz_teste_auto", [(s,) for s in szen], zeit=10)
        if not ok:
            return 0.0, f"Ausführung fehlgeschlagen: {res}"
        treffer = 0
        fehler = []
        for s, r in zip(szen, res):
            if isinstance(r, dict) and r.get("ok") and r.get("wert") is True:
                treffer += 1
            else:
                msg = r.get("fehler") if isinstance(r, dict) and not r.get("ok") else str(r.get("wert") if isinstance(r, dict) else r)
                fehler.append(f"{s}: {msg}")
        n = max(1, len(szen))
        if treffer == n:
            punkte = 1.0
        else:
            punkte = round(0.45 * (treffer / n), 4)
        return punkte, f"{treffer}/{n} Ablaufszenarien bestanden" + ("" if not fehler else " (" + "; ".join(fehler[:2]) + ")")

    @classmethod
    def muster_gut(cls, aufgabe: dict[str, Any]) -> str:
        return "```python\n" + aufgabe["loesung"]["gut"] + "```"

    @classmethod
    def muster_schlecht(cls, aufgabe: dict[str, Any]) -> list[str]:
        return ["```python\n" + s + "```" for s in aufgabe["loesung"]["schlecht"]]


# ---------------------------------------------------------------------------
# Export gemäß PRUEFPLAN.md
# ---------------------------------------------------------------------------

KATEGORIEN = {
    "programm_klein": AufgabeProgrammKlein,
    "programm_gross": AufgabeProgrammGross,
    "pruefprogramm": AufgabePruefprogramm,
    "codepruefung": AufgabeCodepruefung,
    "widerlegen": AufgabeWiderlegen,
    "fehlersuche": AufgabeFehlersuche,
    "zeitablauf": AufgabeZeitablauf,
    "grafikprogramm": AufgabeGrafikprogramm,
    "ursache": AufgabeUrsache,
    "automatisieren": AufgabeAutomatisieren,
}
