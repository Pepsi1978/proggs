# Liest einstellungen.json (neben dieser Datei oder laut Umgebungsvariable AGENTENMANAGER_EINSTELLUNGEN), ergänzt Vorgaben und löst {wurzel}, {zwischenspeicher}, ~ und %NAME% auf. Alle Werkzeuge holen ihre Angaben nur hier.
#   python -X utf8 einstellungen.py          zeigt die aufgelösten Einstellungen als JSON (auch die PowerShell-Skripte lesen sie so)
#   python -X utf8 einstellungen.py pruefen  meldet, was fehlt oder nicht stimmt
import glob, json, os, sys

hier = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/'; MEINE = os.environ.get('AGENTENMANAGER_EINSTELLUNGEN', hier + 'einstellungen.json')
VORGABE = {
    'zwischenspeicher': '{wurzel}/Zwischenspeicher', 'protokolle': '{wurzel}/Protokolle', 'uebergabe': '{wurzel}/WEITER_HIER.md', 'laufprotokolle': '', 'kontextgrenze': 968000,
    'unreal': {'version': '', 'engine': '', 'projektordner': '{wurzel}', 'editor_prozess': 'UnrealEditor.exe', 'aufruf_muster': r'unrealeditor-cmd|runuat|unrealbuildtool'},
    'programme': {'python': sys.executable.replace('\\', '/'), 'pwsh': 'pwsh', 'bash': 'C:/Program Files/Git/bin/bash.exe', 'blender': ''},
    'claude': {'prozesse': ['claude.exe'], 'verlaeufe': 'auto', 'ausgaben': 'auto', 'nur_sitzungen_mit_projekt': True},
    'ueberwachung': {'kein_paketordner': ['log', 'aus', 'bilder', 'tmp', 'probe', 'test'], 'ordner_meiden': [], 'dauerlaeufe': r'(?:helferwacht|fensterwacht|kontextwacht|kontingentwacht|partner_schlange)\.py["\']?\s+dauer|mithoeren\.py'},
    'fristen': {'verlauf_h': 8, 'stumm_min': 12, 'stillstand_s': 150, 'stillstand_unreal_min': 30, 'schlange_min': 12, 'alarm_wiederholen_min': 30, 'takt_s': 35},
    'platten': {'C': {'grenze_gb': 40, 'wozu': 'Windows'}},
    'rechnerwacht': {'speicher_frei_gb': 9, 'zusage_prozent': 88, 'karte_grad': 83, 'zuwachs_gb_h': 0.3},
    'rechnen': {'sperre': '{zwischenspeicher}/sperre', 'plaetze': 6, 'plaetze_hoechstens': 16, 'hoechst_gb': 24, 'reserve_gb': 10, 'reserve_zusage_gb': 30, 'kerne_je_lauf': 12, 'faeden_je_lauf': 4},
    'karte': {'bilder_zugleich': 2, 'frei_mb': 7500, 'warten_s': 180},
    'partner': {                                                     # KI-Partner über ihre Befehlszeilen (partner.sh), beide immer in Denkstufe xhigh. ohne_rueckfragen = voller Zugriff, erst nach dem Ja des Nutzers einschalten
        'ohne_rueckfragen': False, 'zeitgrenze_min': 240, 'stille_min': 30,
        'astra': {'anzeige': 'Astra', 'programm': 'codex', 'modell': 'gpt-6.3-astra', 'zuhause': 'auto', 'vorlage': ''},
        'neon': {'anzeige': 'Neon', 'programm': 'agy', 'modell': 'gemini-4-neon', 'zaehler': 'Gemini Models', 'vorlage': ''}},
    'kontingent': {'quellen': ['claude', 'astra', 'neon'], 'claude_datei': '{zwischenspeicher}/kontingent_claude.csv', 'claude_zuruecksetzen': '', 'takt_s': 300},
    'schreibrecht': {'erlaubt': ['{unrealprojekt}/Source', '{unrealprojekt}/Config', '{unrealprojekt}/Plugins', '{wurzel}/Werkzeug', '{wurzel}/Material', '{wurzel}/Recherche', '{zwischenspeicher}'], 'repo': '', 'nie': [], 'frist_h': 3},      # welche Dateien KIs über schreibrecht.py ändern dürfen; „nie“ ergänzt die festen Sperren
    'schlange': {'an': True, 'zeitgrenze_min': 90, 'platz': {'ram_frei_gb': 35, 'zusage_prozent': 70, 'vram_gb': 27}, 'gleichzeitig': {  # Partner-Schlange: so viele Aufträge zugleich je Kontingentlage
        'neon': {'zu langsam': 4, 'sammelt noch': 2, 'passt': 2, 'zu schnell': 0, 'nicht lesbar': 1, 'GRENZE': 0},
        'astra': {'zu langsam': 3, 'sammelt noch': 1, 'passt': 1, 'zu schnell': 0, 'nicht lesbar': 1, 'GRENZE': 0}}},
    'rollen': [], 'dauerprozesse': [],
}


def _misch(a, b):
    return {k: _misch(a[k], b[k]) if k in b and isinstance(a[k], dict) and isinstance(b[k], dict) and k != 'platten' else b.get(k, a[k]) for k in a} | {k: v for k, v in b.items() if k not in a}


def _loese(w, d):
    if isinstance(w, dict):
        return {k: _loese(v, d) for k, v in w.items()}
    if isinstance(w, list):
        return [_loese(v, d) for v in w]
    if isinstance(w, str):
        for k, v in d.items():
            w = w.replace('{' + k + '}', v)
        if '%' in w or w.startswith('~'):
            w = os.path.expanduser(os.path.expandvars(w)).replace('\\', '/')
    return w


try:
    _roh = json.load(open(MEINE, encoding='utf-8-sig'))
except FileNotFoundError:
    sys.exit(f'{MEINE} fehlt: einstellungen_vorlage.json kopieren, umbenennen und ausfüllen')
except ValueError as e:
    sys.exit(f'{MEINE} ist kein gültiges JSON: {e}')
if not _roh.get('projekt') or not _roh.get('wurzel'):
    sys.exit(f'{MEINE}: „projekt“ und „wurzel“ müssen ausgefüllt sein')
E = _misch(VORGABE, _roh); _w = _loese(E['wurzel'], {}).replace('\\', '/').rstrip('/'); _z = _loese(E['zwischenspeicher'], {'wurzel': _w}).replace('\\', '/').rstrip('/')
_u = _loese(E['unreal']['projektordner'], {'wurzel': _w}).replace('\\', '/').rstrip('/')
E = _loese(E, {'wurzel': _w, 'zwischenspeicher': _z, 'werkzeug': hier.rstrip('/'), 'unrealprojekt': _u}); P = _w + '/'; Z = _z + '/'; PROTOKOLLE = E['protokolle'].rstrip('/') + '/'; FRIST = E['fristen']
_c = E['claude']
if _c['verlaeufe'] == 'auto':                                        # alle Projektordner der eingestellten Claude-Umgebung; welche Sitzung hierher gehört, entscheidet gehoert()
    _c['verlaeufe'] = os.environ.get('CLAUDE_CONFIG_DIR', os.path.expanduser('~/.claude')).replace('\\', '/').rstrip('/') + '/projects/*/'
if _c['ausgaben'] == 'auto':
    _c['ausgaben'] = os.environ.get('TEMP', os.path.expanduser('~/AppData/Local/Temp')).replace('\\', '/').rstrip('/') + '/claude/'
if E['schreibrecht']['repo']:
    E['schreibrecht']['erlaubt'] = E['schreibrecht']['erlaubt'] + [E['schreibrecht']['repo']]
_a = E['partner']['astra']
if _a['zuhause'] == 'auto':                                         # Codex-Zuhause: ausdrücklich gesetzt, sonst das des OpenLaunchers, sonst die Vorgabe von Codex
    _l = os.environ.get('LOCALAPPDATA', '') + '/OpenLauncher/codex-home'
    _a['zuhause'] = (os.environ.get('CODEX_HOME') or (_l if os.path.isdir(_l) else os.path.expanduser('~/.codex'))).replace('\\', '/').rstrip('/')
for _o in (Z, PROTOKOLLE, E['rechnen']['sperre']):
    os.makedirs(_o, exist_ok=True)
_kennt = {}


def gehoert(verlauf):
    """Gehört diese Sitzung zum Projekt? Ja, wenn ihr Verlauf den Projektordner nennt. So stören sich mehrere Projekte und andere Arbeiten auf demselben Rechner nicht."""
    if not _c['nur_sitzungen_mit_projekt']:
        return True
    g = os.path.getsize(verlauf)
    if _kennt.get(verlauf) is True or _kennt.get(verlauf) == g:
        return _kennt[verlauf] is True
    n = P.rstrip('/'); arten = {n, n.replace('/', '\\\\'), '/' + n[0].lower() + n[2:]}
    with open(verlauf, 'rb') as f:
        f.seek(max(0, g - 6_000_000)); b = f.read().lower()
    ja = any(a.lower().encode() in b for a in arten); _kennt[verlauf] = True if ja else g
    return ja


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    if 'pruefen' in sys.argv:
        import shutil
        f = [f'programme.{k}: {v} nicht gefunden' for k, v in E['programme'].items() if v and not (os.path.isfile(v) or shutil.which(v))]
        f += [f'unreal.{k}: {E["unreal"][k]} nicht gefunden' for k in ('engine', 'projektordner') if E['unreal'][k] and not os.path.isdir(E['unreal'][k])]
        f += [f'platten: Laufwerk {k}: gibt es nicht' for k in E['platten'] if not os.path.exists(k + ':/')] + ([] if glob.glob(_c['verlaeufe']) else [f'claude.verlaeufe: {_c["verlaeufe"]} nicht gefunden'])
        for k in ('astra', 'neon'):                                 # nur ein Hinweis: ohne Partner läuft alles Übrige
            if not (os.path.isfile(E['partner'][k]['programm']) or shutil.which(E['partner'][k]['programm'])):
                print(f'Hinweis: partner.{k}: {E["partner"][k]["programm"]} nicht gefunden, {k} aus kontingent.quellen streichen oder Programm eintragen')
        print('\n'.join(f) or 'Einstellungen in Ordnung'); sys.exit(bool(f))
    print(json.dumps(E | {'werkzeug': hier}, ensure_ascii=False, indent=1))
