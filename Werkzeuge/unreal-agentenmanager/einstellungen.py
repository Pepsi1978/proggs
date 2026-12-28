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
    'ueberwachung': {'kein_paketordner': ['log', 'aus', 'bilder', 'tmp', 'probe', 'test'], 'ordner_meiden': [], 'dauerlaeufe': r'(?:helferwacht|fensterwacht|kontextwacht)\.py["\']?\s+dauer|mithoeren\.py'},
    'fristen': {'verlauf_h': 8, 'stumm_min': 12, 'stillstand_s': 150, 'stillstand_unreal_min': 30, 'schlange_min': 12, 'alarm_wiederholen_min': 30, 'takt_s': 35},
    'platten': {'C': {'grenze_gb': 40, 'wozu': 'Windows'}},
    'rechnerwacht': {'speicher_frei_gb': 9, 'zusage_prozent': 88, 'karte_grad': 83, 'zuwachs_gb_h': 0.3},
    'rechnen': {'sperre': '{zwischenspeicher}/sperre', 'plaetze': 6, 'plaetze_hoechstens': 16, 'hoechst_gb': 24, 'reserve_gb': 10, 'reserve_zusage_gb': 30, 'kerne_je_lauf': 12, 'faeden_je_lauf': 4},
    'karte': {'bilder_zugleich': 2, 'frei_mb': 7500, 'warten_s': 180},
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
E = _loese(E, {'wurzel': _w, 'zwischenspeicher': _z, 'werkzeug': hier.rstrip('/')}); P = _w + '/'; Z = _z + '/'; PROTOKOLLE = E['protokolle'].rstrip('/') + '/'; FRIST = E['fristen']
_c = E['claude']
if _c['verlaeufe'] == 'auto':                                        # alle Projektordner der eingestellten Claude-Umgebung; welche Sitzung hierher gehört, entscheidet gehoert()
    _c['verlaeufe'] = os.environ.get('CLAUDE_CONFIG_DIR', os.path.expanduser('~/.claude')).replace('\\', '/').rstrip('/') + '/projects/*/'
if _c['ausgaben'] == 'auto':
    _c['ausgaben'] = os.environ.get('TEMP', os.path.expanduser('~/AppData/Local/Temp')).replace('\\', '/').rstrip('/') + '/claude/'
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
        print('\n'.join(f) or 'Einstellungen in Ordnung'); sys.exit(bool(f))
    print(json.dumps(E | {'werkzeug': hier}, ensure_ascii=False, indent=1))
