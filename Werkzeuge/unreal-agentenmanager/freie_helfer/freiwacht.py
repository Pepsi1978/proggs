# freiwacht.py (Frank [274] bis [277], 31.12.2026): achtet darauf, dass die kostenlosen Modelle immer Arbeit haben und nur bekommen, was sie gut können.
#   python -X utf8 freiwacht.py            Lage je Modell, Verstöße, Vorschläge aus den offenen Aufgaben
#   python -X utf8 freiwacht.py passt "Beschreibung eines Auftrags"     welches kostenlose Modell das übernehmen kann; VOR jedem eigenen Helfer aufrufen
# Eingebaut in helferwacht.py (alle 5 min, Alarm über das Mithören) und startpruefung.py (alle 20 min, TUN-Liste). Stärken ändern: nur STAERKEN hier, nach jeder Probe nachführen.
import json, os, re, sys, time
S = os.environ.get('FREI_ORDNER', 'D:/freie_helfer').rstrip('/') + '/schlange/'; P = os.environ.get('FREI_PROJEKT', 'E:/SchwedischerSee').rstrip('/') + '/'; BEFUNDE = P + 'Protokolle/FREIE_BEFUNDE.md'; PLAN = P + 'Protokolle/FAHRPLAN_TEST1.md'
FREI_AB = 10 * 60; GRENZE_BALD = 15 * 60; OFFEN_ZUVIEL = 12

# Arten: programmieren (Korrektur schreiben), codepruefung, codepruefung_gross, rechnen (Programme gegen Testfälle, Zahlen, Logik), listen (Daten, Koordinaten, Tabellen), text (kurze deutsche Texte), recherche (NETZ: ja)
# Rang = Reihenfolge, in der das Modell für diese Art genommen wird. Belege: CLAUDE.md 2h, Recherche/partner-staerken.md, Proben vom 30. und 31.12.2026
STAERKEN = {
    'glm': ('GLM 5.3', {'programmieren': 1, 'codepruefung': 1, 'text': 2, 'recherche': 1, 'listen': 3}, 'Stücke bis rund 300 Zeilen; bei Überlastung später wieder'),
    'hy4': ('Hy4.1', {'codepruefung_gross': 1, 'codepruefung': 2, 'programmieren': 2, 'rechnen': 2, 'text': 1, 'listen': 2}, 'kann als einziges große Dateien'),
    'ultra': ('Nemotron Ultra', {'rechnen': 1, 'codepruefung': 3}, 'nur Text, höchstens 300 Zeilen, keine deutschen Texte für Frank, Zeilennummern nachprüfen'),
    'deepseek': ('DeepSeek', {'listen': 1, 'rechnen': 3, 'programmieren': 3, 'codepruefung': 4}, 'nur kleine Stücke, nie großer Code'),
    'muse': ('Muse Ember', {'text': 1, 'listen': 2, 'rechnen': 4, 'codepruefung': 5}, 'nur kleine Stücke, nie großer Code'),
    'mimo': ('MiMo', {'listen': 1}, 'langsam, nur ohne Eile'),
}
# Woran man die Art eines Auftrags erkennt, das Eindeutige zuerst
MERKMALE = [
    ('recherche', r'^NETZ:\s*ja|recherch|websuche|im (inter)?netz'),
    ('programmieren', r'schreibe .{0,60}(korrektur|programm|skript|funktion)|textersetzung|korrigier|c\+\+-programmierer|"alt".{0,80}"neu"'),
    ('codepruefung', r'prüf\w* .{0,60}(code|klasse|c\+\+|skript|programm|funktion)|codeprüfung|logikfehler|\.cpp|\.h\b'),
    ('rechnen', r'rechne|testf[äa]ll|formel|zahlenbeispiel|nachrechn'),
    ('text', r'rechtschreib|deutsche[rn]? text|spieltext|formulier|umlaut'),
    ('listen', r'tabelle|liste|koordinat|spalten|je zeile|doppelt|zeilennummer'),
]
# Offene Aufgaben, die ohne Unreal und ohne Bilder gehen: daraus kommen die Vorschläge
GEEIGNET = {'codepruefung': r'absturz|hängt|fehler|speicher|ruckler|prüfen', 'text': r'\btexte?\b|schilder|hinweis|benennung|name', 'listen': r'liste|abgleich|doppelt|daten|voreinstellung', 'rechnen': r'berechn|höhe|gefälle|formel|flugbahn'}


def lies(p):
    try:
        with open(p, encoding='utf-8', errors='replace') as h: return h.read()
    except OSError: return ''


def art(t):
    m = re.match(r'(?:.*\n){0,4}?ART:\s*(\w+)', t)
    if m: return m[1].lower()
    for a, r in MERKMALE:
        if re.search(r, t, re.I | re.M): return 'codepruefung_gross' if a == 'codepruefung' and gross(t) else a
    return None


def gross(t):      # mehr als 450 Zeilen Code in den mitgegebenen Dateien
    m = re.search(r'^DATEIEN:\s*(.+)$', t, re.M)
    return bool(m) and sum(lies(x).count('\n') for x in m[1].split()) > 450


def passt(a): return sorted((v[1][a], k) for k, v in STAERKEN.items() if a in v[1])


def lage():      # je Modell: läuft gezielt?, wartende Aufträge, Grenze bis (Sekunden ab jetzt), Alter des letzten gezielten Auftrags
    t = lies(S + 'lebt.txt'); r = {}; q = time.localtime(); buch = lies(S + 'buch.txt').split('\n')[-2500:]
    lauf = dict(re.findall(r'(\w+) (\S+?)(?:,|$)', (re.search(r'läuft: ([^|]*)', t) or [0, ''])[1].strip())); gr = dict(re.findall(r'(\w+) bis (\d\d:\d\d)', t))
    for k in STAERKEN:
        try: w = sorted(f for f in os.listdir(S + k) if f.endswith('.md'))
        except OSError: w = []
        z = 0
        for x in reversed(buch):
            if re.match(r'\d\d\.\d\d\. \d\d:\d\d:\d\d ' + k + r' (?!dauer)\S+: ', x):
                z = time.mktime((q.tm_year - (int(x[3:5]) > q.tm_mon), int(x[3:5]), int(x[:2]), int(x[7:9]), int(x[10:12]), 0, 0, 0, -1)); break
        g = 0
        if k in gr:
            g = (int(gr[k][:2]) * 60 + int(gr[k][3:]) - q.tm_hour * 60 - q.tm_min) * 60; g += 86400 if g < -43200 else 0
        v = lauf.get(k, ''); r[k] = dict(gezielt=bool(v) and not v.startswith('dauer'), lauf=v, wartet=w, grenze=max(0, g), alt=time.time() - z if z else 1e9)
    return r


def offene_befunde(): return [z for z in lies(BEFUNDE).split('\n') if z.startswith('- [ ]') and 'bestätigt von' in z]


def vorschlaege(k, zahl=3):
    r = []
    if 'programmieren' in STAERKEN[k][1] and (n := len(offene_befunde())): r.append(f'{n} bestätigte Codefunde korrigieren (Muster glm_fix, Protokolle/FREIE_BEFUNDE.md)')
    for z in lies(PLAN).split('\n'):
        m = re.match(r'\| (T\d+) \| ([^|]+)\| [^|]*\| *(.*)', z)
        if not m or not (s := re.findall(r'(?:^|; ?)([0-4]) \d\d:\d\d', m[3])) or s[-1] in '34': continue
        for a in STAERKEN[k][1]:
            if a in GEEIGNET and re.search(GEEIGNET[a], m[2], re.I): r.append(f'{m[1]} ({a}): {m[2].strip()[:70]}'); break
        if len(r) >= zahl: break
    return r[:zahl]


_merk = {'seit': {}, 'zeit': 0., 'liste': []}


def pruefe():      # Verstöße: (Kennung, Modell, Text)
    L = lage(); r = []; jetzt = time.time()
    for k, d in L.items():
        n, st, h = STAERKEN[k]; arbeit = d['gezielt'] or d['wartet']
        if arbeit or d['grenze'] > GRENZE_BALD: _merk['seit'].pop(k, None)
        else:
            ab = _merk['seit'].setdefault(k, jetzt)
            if jetzt - ab >= FREI_AB or d['alt'] > 3600:
                b = sorted(st, key=st.get)[:3]; r.append(('FREIER HELFER OHNE AUFTRAG', n, f"kann {', '.join(b)} ({h}). Vorschläge: " + (' · '.join(vorschlaege(k)) or 'Codeprüfung der zuletzt geänderten Dateien')))
        for f in d['wartet']:
            a = art(lies(S + k + '/' + f))
            if a and a not in st:
                bes = passt(a); r.append(('FALSCHER HELFER', n, f"{f}: „{a}“ ist keine Stärke von {n}, besser {STAERKEN[bes[0][1]][0] if bes else 'eine eigene Kopie'} (Auftrag verschieben nach schlange/{bes[0][1] if bes else '…'})"))
    if (n := len(offene_befunde())) > OFFEN_ZUVIEL: r.append(('FUNDE LIEGEN', 'Kostenlose Helfer', f'{n} bestätigte Funde in Protokolle/FREIE_BEFUNDE.md sind nicht abgearbeitet: GLM die Korrekturen schreiben lassen, prüfen, einbauen, abhaken'))
    return r


def fuer_waechter():      # für helferwacht.py: höchstens alle 5 min neu gerechnet, gleiche Form wie seine Befunde; er wiederholt sie alle 30 min
    if time.time() - _merk['zeit'] > 300:
        _merk['zeit'] = time.time(); _merk['liste'] = [(a, m, 'Freiwacht', t[:460], f'freiwacht_{a}_{m}') for a, m, t in pruefe()]
    return _merk['liste']


if __name__ == '__main__':
    if len(sys.argv) > 2 and sys.argv[1] == 'passt':
        a = art(sys.argv[2]); L = lage()
        if not a or not passt(a): print('Art:', a or 'nicht erkannt', '· kein kostenloses Modell bewährt, eigene Kopie oder Opus 5.5 über Gemini-Abo'); sys.exit(1)
        print('Art:', a)
        for _, k in passt(a):
            d = L[k]; print(f"  {STAERKEN[k][0]:15} {'Grenze noch %d min' % (d['grenze'] // 60) if d['grenze'] else 'verfügbar'}, {len(d['wartet'])} warten · {STAERKEN[k][2]} · Ordner {S}{k}")
        sys.exit()
    for k, d in lage().items():
        print(f"{STAERKEN[k][0]:15} {'arbeitet: ' + d['lauf'] if d['lauf'] else 'frei':28} wartet {len(d['wartet'])} · " + (f"Grenze noch {d['grenze'] // 60} min" if d['grenze'] else 'keine Grenze') + (f" · letzter gezielter Auftrag vor {d['alt'] / 3600:.1f} h" if d['alt'] < 1e8 else ' · noch kein gezielter Auftrag'))
    B = pruefe(); print(len(B), 'Verstöße'); [print('  ', *b, sep=' | ') for b in B]
