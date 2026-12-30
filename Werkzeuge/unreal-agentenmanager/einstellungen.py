# Liest einstellungen.json (neben dieser Datei oder laut Umgebungsvariable AGENTENMANAGER_EINSTELLUNGEN), ergänzt Vorgaben und löst {wurzel}, {zwischenspeicher}, ~ und %NAME% auf. Alle Werkzeuge holen ihre Angaben nur hier.
#   python -X utf8 einstellungen.py          zeigt die aufgelösten Einstellungen als JSON (auch die PowerShell-Skripte lesen sie so)
#   python -X utf8 einstellungen.py pruefen  meldet, was fehlt oder nicht stimmt
import glob, json, os, sys, re

hier = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/'; MEINE = os.environ.get('AGENTENMANAGER_EINSTELLUNGEN', hier + 'einstellungen.json')
if os.path.isfile(hier + 'einstellungen.json'):
    try:
        _gleich = os.path.isfile(MEINE) and os.path.samefile(MEINE, hier + 'einstellungen.json')
    except OSError:
        _gleich = False
    if not _gleich:
        sys.exit('Diese Projektkopie ist an ihre lokalen Einstellungen gebunden.')
VORGABE = {
    'zwischenspeicher': '{wurzel}/Zwischenspeicher', 'protokolle': '{wurzel}/Protokolle', 'uebergabe': '{wurzel}/WEITER_HIER.md', 'laufprotokolle': '', 'kontextgrenze': 968000,
    'unreal': {'version': '', 'engine': '', 'projektordner': '{wurzel}', 'editor_prozess': 'UnrealEditor.exe', 'aufruf_muster': r'ue\.py|ue_lang|unrealeditor-cmd|runuat|unrealbuildtool|vorfuehrung\.sh|nacht_fahrten\d*\.sh|nacht_zug\d+\.sh|neustart\.sh|vorf4k\.sh|figur_einbauen\.py'},
    'programme': {'python': sys.executable.replace('\\', '/'), 'pwsh': 'pwsh', 'bash': 'C:/Program Files/Git/bin/bash.exe', 'blender': ''},
    'claude': {'prozesse': ['claude.exe'], 'verlaeufe': 'auto', 'ausgaben': 'auto', 'nur_sitzungen_mit_projekt': True},
    'ueberwachung': {'kein_paketordner': ['log', 'aus', 'bilder', 'tmp', 'probe', 'test'], 'ordner_meiden': [], 'dauerlaeufe': r'(?:helferwacht|fensterwacht|kontextwacht|kontingentwacht|partner_schlange)\.py["\']?\s+dauer|mithoeren\.py'},
    'fristen': {'verlauf_h': 8, 'stumm_min': 12, 'stillstand_s': 150, 'stillstand_unreal_min': 30, 'schlange_min': 12, 'alarm_wiederholen_min': 30, 'takt_s': 35},
    'platten': {'C': {'grenze_gb': 40, 'wozu': 'Windows'}},
    'rechnerwacht': {'speicher_frei_gb': 9, 'zusage_prozent': 88, 'karte_grad': 83, 'zuwachs_gb_h': 0.3},
    'rechnen': {'sperre': '%ProgramData%/UnrealAgentenmanager/sperre', 'plaetze': 6, 'plaetze_hoechstens': 16, 'hoechst_gb': 24, 'reserve_gb': 10, 'reserve_zusage_gb': 30, 'kerne_je_lauf': 12, 'faeden_je_lauf': 4},
    'karte': {'bilder_zugleich': 2, 'frei_mb': 7500, 'warten_s': 180},
    'partner': {                                                     # KI-Partner über ihre Befehlszeilen (partner.sh): Astra & Neon in xhigh, Kimi in high und IMMER ohne Projektschreibrecht.
        'ohne_rueckfragen': False, 'zeitgrenze_min': 240, 'nachfrist_min': 15, 'stille_min': 30,
        'astra': {'anzeige': 'Astra', 'programm': 'codex', 'modell': 'gpt-6.3-astra', 'zuhause': 'auto', 'vorlage': '', 'aufgabenarten': None},
        'neon': {'anzeige': 'Neon', 'programm': 'agy', 'modell': 'gemini-4-neon', 'modell_normal': 'gemini-helium', 'zaehler': 'Gemini Models', 'vorlage': '', 'aufgabenarten': None},
        'kimi': {
            'anzeige': 'Kimi', 'programm': 'kimi', 'modell': 'kimi-code/k3.2-flash', 'denkstufe': 'high',
            'ausgabeformat': 'stream-json', 'vorlage': '', 'agent_vorlage': '',
            'schreibrecht': False, 'training_abgeschaltet': False, 'aufgabenarten': [],
        }},
    'kontingent': {
        'fensteranteil': {'neon': 0.26}, 'quellen': ['claude', 'astra', 'neon'],
        'claude_datei': '{zwischenspeicher}/kontingent_claude.csv', 'claude_zuruecksetzen': '',
        'kimi_datei': '{zwischenspeicher}/kontingent_kimi.csv',
        'kimi_cli_abruf_freigegeben': False,                         # Abgeschaltet bis zur ausdrücklichen Freigabe durch die Leitung (liest sonst keine CLI-Zugangsdaten).
        'kimi_base_url': 'https://api.kimi.ai/coding/v1',
        'takt_s': 300,
    },
    'schreibrecht': {'erlaubt': ['{unrealprojekt}/Source', '{unrealprojekt}/Config', '{unrealprojekt}/Plugins', '{wurzel}/Werkzeug', '{wurzel}/Material', '{wurzel}/Recherche', '{zwischenspeicher}'], 'repo': '', 'nie': [], 'frist_h': 3, 'verfall_nach_min': 15},      # welche Dateien KIs über schreibrecht.py ändern dürfen; „nie“ ergänzt die festen Sperren
    'schlange': {
        'an': True, 'max_gesamt': 5, 'platz': {'ram_frei_gb': 35, 'vram_gb': 27, 'zusage_prozent': 70}, 'zeitgrenze_min': 90, 'nachfrist_min': 15, 'unklar_frist_s': 60,
        'gleichzeitig': {                                            # Partner-Schlange: so viele Aufträge zugleich je Kontingentlage; bei Kimi gibt „zu langsam“ nie mehr Arbeit
            'neon': {'zu langsam': 4, 'sammelt noch': 2, 'passt': 2, 'zu schnell': 0, 'nicht lesbar': 0, 'GRENZE': 0},
            'astra': {'zu langsam': 3, 'sammelt noch': 1, 'passt': 1, 'zu schnell': 0, 'nicht lesbar': 1, 'GRENZE': 0},
            'kimi': {'zu langsam': 1, 'sammelt noch': 1, 'passt': 1, 'zu schnell': 0, 'nicht lesbar': 0, 'nicht angemeldet': 0, 'GRENZE': 0}}},
    'fenster': {'an': False, 'abstand_s': 0.5},
    'monitor': {'sprache': False, 'takt_s': 10, 'alarm_s': 10},
    'notizen': {'an': False, 'takt_min': 15},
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
_rw = os.environ.get('RECHNEN_WURZEL', '')
if os.path.basename(sys.argv[0]) == 'rechnen.py' and _rw and os.path.isdir(os.path.join(_rw, 'Zwischenspeicher')):
    _roh['wurzel'] = _rw
E = _misch(VORGABE, _roh); _w = _loese(E['wurzel'], {}).replace('\\', '/').rstrip('/'); _z = _loese(E['zwischenspeicher'], {'wurzel': _w}).replace('\\', '/').rstrip('/')
_u = _loese(E['unreal']['projektordner'], {'wurzel': _w}).replace('\\', '/').rstrip('/')
E = _loese(E, {'wurzel': _w, 'zwischenspeicher': _z, 'werkzeug': hier.rstrip('/'), 'unrealprojekt': _u}); P = _w + '/'; Z = _z + '/'; PROTOKOLLE = E['protokolle'].rstrip('/') + '/'; FRIST = E['fristen']
_c = E['claude']
if _c.get('profilordner'):
    basis=os.path.expanduser(_c['profilordner']).replace('\\','/').rstrip('/')
    _c['verlaeufe']=_c['verlaeufe'].replace('{profil}',re.sub('[^a-zA-Z0-9]', '-',basis))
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
# Kimi hat niemals Schreibrecht am Projekt, auch wenn es in einer Profildatei anders eingetragen wäre.
E['partner']['kimi']['schreibrecht'] = False
# Import und Trockenlauf legen keine Projektordner an.
_kennt = {}


def gehoert(verlauf):
    """Gehört diese Sitzung zum Projekt? Ja, wenn ihr Verlauf den Projektordner nennt. So stören sich mehrere Projekte und andere Arbeiten auf demselben Rechner nicht."""
    if not _c['nur_sitzungen_mit_projekt']:
        return True
    if _c.get('projektende'):
        try:
            with open(hier+'unreal_projekte.json',encoding='utf-8-sig') as f:
                if os.path.basename(verlauf)[:-6] in json.load(f).get('sitzungen',[]): return True
        except (ValueError,OSError): pass
        from wachhilfe import ende
        try:
            t=ende(verlauf, int(_c['projektende'])).lower().replace('\\','/')
        except OSError:
            return False
        t=re.sub('/+', '/',t)
        return P.lower() in t or ('/'+P[0].lower()+P[2:].lower()) in t
    try:
        g = os.path.getsize(verlauf)
    except OSError:
        return False
    if _kennt.get(verlauf) is True or _kennt.get(verlauf) == g:
        return _kennt[verlauf] is True
    n = P.rstrip('/'); arten = {n, n.replace('/', '\\\\'), '/' + n[0].lower() + n[2:]}
    with open(verlauf, 'rb') as f:
        f.seek(max(0, g - 6_000_000)); b = f.read().lower()
    if len(_kennt)>4096: _kennt.clear()
    ja = any(a.lower().encode() in b for a in arten); _kennt[verlauf] = True if ja else g
    return ja


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    if 'pruefen' in sys.argv:
        import shutil
        f = [f'programme.{k}: {v} nicht gefunden' for k, v in E['programme'].items() if v and not (os.path.isfile(v) or shutil.which(v))]
        f += [f'unreal.{k}: {E["unreal"][k]} nicht gefunden' for k in ('engine', 'projektordner') if E['unreal'][k] and not os.path.isdir(E['unreal'][k])]
        f += [f'platten: Laufwerk {k}: gibt es nicht' for k in E['platten'] if not os.path.exists(k + ':/')] + ([] if glob.glob(_c['verlaeufe']) else [f'claude.verlaeufe: {_c["verlaeufe"]} nicht gefunden'])
        for k in ('astra', 'neon', 'kimi'):                         # nur ein Hinweis: ohne Kimi oder andere Partner läuft alles Übrige wie bisher
            if k == 'kimi' and 'kimi' not in E['kontingent']['quellen']:
                continue
            if not (os.path.isfile(E['partner'][k]['programm']) or shutil.which(E['partner'][k]['programm'])):
                print(f'Hinweis: partner.{k}: {E["partner"][k]["programm"]} nicht gefunden, {k} aus kontingent.quellen streichen oder Programm eintragen')
        print('\n'.join(f) or 'Einstellungen in Ordnung'); sys.exit(bool(f))
    print(json.dumps(E | {'werkzeug': hier}, ensure_ascii=False, indent=1))
