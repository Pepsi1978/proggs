"""Neues Unreal-Projekt mit der ganzen Arbeitsweise einrichten: Ordner, Werkzeuge, Einstellungen, CLAUDE.md, Fahrplan, Wortlaut- und Übergabedatei.
   python -X utf8 einrichten.py <Name> <Projektordner> [--unreal <Ordner mit .uproject>] [--engine <UE-Ordner>] [--version 5.9] [--repo <Ordner>] [--partner-frei] [--los]
   Ohne --los nur Trockenlauf. Überschreibt nie etwas, abweichende Dateien werden genannt. Startet nichts.
   --partner-frei  Astra und Neon arbeiten ohne Sandkasten und Rückfragen mit vollem Zugriff; Kimi hat NIEMALS Projektschreibrecht.
   --repo          weiterer Ordner, in dem Astra und Neon über schreibrecht.py ändern dürfen.
   Ohne Kimi auf dem Rechner läuft alles unverändert wie bisher; mit installiertem Kimi sind nur die Aufgabenarten frei, die es in blinden Proben bestanden hat (codepruefung, datenrechnung, recherche)."""
import argparse
import glob
import json
import os
import re
import shutil
import sys
import time

HIER = os.path.dirname(os.path.abspath(__file__)).replace('\\', '/') + '/'
g = lambda p: os.path.abspath(p).replace('\\', '/').rstrip('/') if p else ''


def grenzen(ram, vram):
    if ram <= 0 or vram <= 0:
        raise ValueError('Speichergrößen fehlen')
    return dict(ram_frei_gb=round(ram * .27, 1), vram_gb=round(vram * .85, 1),
                zusage_prozent=70, max_alter_s=300)


def hardware():
    import ctypes, winreg
    a = (ctypes.c_ulonglong * 8)()
    a[0] = ctypes.sizeof(a)
    if not ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(a)):
        raise OSError('RAM nicht messbar')
    karten = []
    with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, r'SYSTEM\CurrentControlSet\Control\Class\{4d36e968-e325-11ce-bfc1-08002be10318}') as k:
        for i in range(winreg.QueryInfoKey(k)[0]):
            try:
                with winreg.OpenKey(k, winreg.EnumKey(k, i)) as q:
                    wert = winreg.QueryValueEx(q, 'HardwareInformation.qwMemorySize')[0]
                    if isinstance(wert, bytes) and len(wert) in (4, 8):
                        wert = int.from_bytes(wert, 'little')
                    if isinstance(wert, int) and wert >= 2**30:
                        karten.append(wert)
            except OSError:
                continue
    if not karten:
        raise OSError('Grafikspeicher nicht bekannt')
    return grenzen(a[1] / 2**30, max(karten) / 2**30)


def festlegen(e, umgebung):
    c = e.setdefault('claude', {})
    home = os.path.expanduser('~')
    if c.get('verlaeufe', 'auto') == 'auto':
        c['verlaeufe'] = g(umgebung.get('CLAUDE_CONFIG_DIR') or home + '/.claude') + '/projects/*/'
    if c.get('ausgaben', 'auto') == 'auto':
        c['ausgaben'] = g(umgebung.get('TEMP') or home + '/AppData/Local/Temp') + '/claude/'


def kimi_vorbereiten(e):
    """Stellt sichere Kimi-Vorgaben her (kein Schreibrecht, Freigabe nur für bestandene Aufgabenarten, CLI-Abruf aus). Gibt Hinweis zurück."""
    k = e.setdefault('partner', {}).setdefault('kimi', {})
    k['schreibrecht'] = False
    k.setdefault('modell', 'kimi-code/k3.2-flash')
    k.setdefault('denkstufe', 'high')
    k.setdefault('ausgabeformat', 'stream-json')
    k.setdefault('training_abgeschaltet', False)
    k.setdefault('aufgabenarten', ['codepruefung', 'datenrechnung', 'recherche'])      # blinde Proben vom 29.12.2026 bestanden; weitere Arten erst nach eigener Probe
    e.setdefault('kontingent', {}).setdefault('kimi_cli_abruf_freigegeben', False)
    if shutil.which(k.get('programm', 'kimi')):
        q = e['kontingent']['quellen'] = e['kontingent'].get('quellen') or ['claude', 'astra', 'neon']      # leer = Vorgabe aller drei, nie nur Kimi
        if 'kimi' not in q:
            q.append('kimi')
        return 'Kimi CLI gefunden: Kontingentwächter (5 Stunden und Monat) an, freigegeben: ' + ', '.join(k['aufgabenarten']) + '. Weitere Aufgabenarten erst nach bestandener Probe.'
    return 'Kimi CLI auf diesem Rechner nicht gefunden (optional; alles Übrige läuft ohne Kimi wie bisher).'


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument('name'); a.add_argument('wurzel')
    for q in ('--unreal', '--engine', '--version', '--repo'):
        a.add_argument(q, default='')
    a.add_argument('--partner-frei', action='store_true'); a.add_argument('--los', action='store_true'); w = a.parse_args()
    if not re.fullmatch(r'[\w-]+', w.name):
        sys.exit('Name: nur Buchstaben, Ziffern, _ und - (daraus entsteht der Sperrname)')
    wurzel = g(w.wurzel); ziel = wurzel + '/Werkzeug/'; neu = []; anders = []; hinweis = []
    if ziel.lower() == HIER.lower() or HIER.lower().startswith(wurzel.lower() + '/'):
        sys.exit('Der Projektordner darf die Werkzeugsammlung nicht enthalten')
    unreal = g(w.unreal)
    if not unreal:
        F = glob.glob(glob.escape(wurzel) + '/*.uproject') + glob.glob(glob.escape(wurzel) + '/*/*.uproject'); unreal = g(os.path.dirname(F[0])) if len(F) == 1 else wurzel + '/Projekt'
        if len(F) != 1:
            hinweis.append(f'{len(F)} .uproject gefunden, angenommen: {unreal} (sonst --unreal angeben)')
    version = w.version or (m[1] if (m := re.search(r'UE_(\d[\d.]*)', w.engine)) else '')
    if not w.engine:
        hinweis.append('--engine fehlt: unreal.engine und version in einstellungen.json nachtragen')

    def lege(p, inhalt=None, quelle=None):
        daten = inhalt.encode('utf-8') if quelle is None else open(quelle, 'rb').read()
        if os.path.exists(p):
            with open(p, 'rb') as f:
                if f.read().replace(b'\r\n', b'\n') != daten.replace(b'\r\n', b'\n'):
                    anders.append(p)
            return
        neu.append(p)
        if w.los:
            os.makedirs(os.path.dirname(p), exist_ok=True)
            if quelle:
                shutil.copyfile(quelle, p)
            else:
                with open(p, 'xb') as f:
                    f.write(daten)

    for o in ('', 'Werkzeug', 'Protokolle', 'Zwischenspeicher', 'Recherche', 'Material'):
        w.los and os.makedirs(f'{wurzel}/{o}', exist_ok=True)
    from paket import paket
    with open(HIER + 'einstellungen_vorlage.json', encoding='utf-8') as f:
        E = json.load(f)
    lw = wurzel[0].upper(); E.update(projekt=w.name, wurzel=wurzel, platten={'C': E['platten']['C']} | ({lw: {'grenze_gb': 60, 'wozu': 'Unreal-Projekt, Zwischenspeicher'}} if lw != 'C' else {}))
    E['unreal'].update(engine=g(w.engine), version=version, projektordner=unreal); E['partner']['ohne_rueckfragen'] = w.partner_frei; E['schreibrecht']['repo'] = g(w.repo)
    festlegen(E, os.environ)
    hinweis.append(kimi_vorbereiten(E))
    try:
        E['schlange']['platz'] = hardware()
    except (OSError, ValueError, ImportError, AttributeError) as exc:
        hinweis.append(f'{exc}. Vor Aktivierung der Schlange die Speichergrenzen setzen.')
    print('Speichergrenzen:', E['schlange']['platz'], 'Gemeinsame Sperre:', E['rechnen']['sperre'])
    for dateien in paket(E).values():
        for pfad, daten in dateien.items():
            lege((ziel if pfad.startswith('W/') else wurzel + '/Zwischenspeicher/') + pfad[2:], daten.decode('utf-8'))
    lege(ziel + 'unreal_projekte.json', json.dumps({'ordner': [wurzel], 'sitzungen': []}, ensure_ascii=False, indent=1) + '\n')
    for n in ('CLAUDE.md', 'FAHRPLAN.md', 'WORTLAUT.md', 'WEITER_HIER.md'):
        with open(HIER + 'vorlagen/' + n, encoding='utf-8') as f:
            t = f.read()
        for x, y in (('{projekt}', w.name), ('{wurzel}', wurzel), ('{werkzeug}', ziel.rstrip('/')), ('{unreal}', version or '(Fassung eintragen)'), ('{datum}', time.strftime('%d.%m.%Y, %H:%M Uhr'))):
            t = t.replace(x, y)
        lege(f'{wurzel}/{n}', t)
    with open(HIER + 'vorlagen/regelpruefung.txt', encoding='utf-8') as f:
        lege(wurzel + '/Zwischenspeicher/regelpruefung.txt', f.read().replace('{werkzeug}', ziel.rstrip('/')))
    lege(wurzel + '/realitaetsagenten.md', quelle=HIER + 'vorlagen/realitaetsagenten.md')
    lege(wurzel + '/Protokolle/LEHREN.md', quelle=HIER + 'vorlagen/LEHREN.md')
    print(('ANGELEGT' if w.los else 'TROCKENLAUF, würde anlegen') + f': {len(neu)} Dateien in {wurzel}'); [print('  ', p) for p in neu if not p.startswith(ziel)]
    [print('   gibt es schon mit anderem Inhalt, bleibt:', p) for p in anders]; [print('HINWEIS:', q) for q in hinweis]
    print(f'Partner Astra/Neon: {"voller Zugriff, ohne Rückfragen" if w.partner_frei else "nur eigener Ordner (voller Zugriff mit --partner-frei)"}; Kimi: immer ohne Projektschreibrecht, nur für bestandene Aufgabenarten')
    print(f'Danach: python -X utf8 {ziel}einstellungen.py pruefen, dann python -X utf8 {ziel}startpruefung.py' if w.los else 'Anlegen mit --los')
