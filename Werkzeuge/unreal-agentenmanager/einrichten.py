"""Neues Unreal-Projekt mit der ganzen Arbeitsweise einrichten: Ordner, Werkzeuge, Einstellungen, CLAUDE.md, Fahrplan, Wortlaut- und Übergabedatei.
   python -X utf8 einrichten.py <Name> <Projektordner> [--unreal <Ordner mit .uproject>] [--engine <UE-Ordner>] [--version 5.9] [--repo <Ordner>] [--partner-frei] [--los]
   Ohne --los nur Trockenlauf. Überschreibt nie etwas, abweichende Dateien werden genannt. Startet nichts.
   --partner-frei  Astra und Neon arbeiten ohne Sandkasten und Rückfragen mit vollem Zugriff; nur, wenn der Nutzer das für sich entschieden hat
   --repo          weiterer Ordner, in dem die KIs über schreibrecht.py ändern dürfen"""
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
        if len(F) != 1: hinweis.append(f'{len(F)} .uproject gefunden, angenommen: {unreal} (sonst --unreal angeben)')
    version = w.version or (m[1] if (m := re.search(r'UE_(\d[\d.]*)', w.engine)) else '')
    if not w.engine: hinweis.append('--engine fehlt: unreal.engine und version in einstellungen.json nachtragen')

    def lege(p, inhalt=None, quelle=None):
        daten = inhalt.encode('utf-8') if quelle is None else open(quelle, 'rb').read()
        if os.path.exists(p):
            with open(p, 'rb') as f:
                if f.read().replace(b'\r\n', b'\n') != daten.replace(b'\r\n', b'\n'): anders.append(p)
            return
        neu.append(p)
        if w.los:
            os.makedirs(os.path.dirname(p), exist_ok=True)
            if quelle: shutil.copyfile(quelle, p)
            else:
                with open(p, 'wb') as f: f.write(daten)

    for o in ('', 'Werkzeug', 'Protokolle', 'Zwischenspeicher', 'Recherche', 'Material'):
        w.los and os.makedirs(f'{wurzel}/{o}', exist_ok=True)
    for q in sorted(q.replace('\\', '/') for m in ('*.py', '*.ps1', '*.sh', '*_vorlage.json', 'README.md', '.gitignore', 'trockenlauf/*.py', 'trockenlauf/*.sh', 'vorlagen/*.*') for q in glob.glob(HIER + m)):
        lege(ziel + q[len(HIER):], quelle=q)
    with open(HIER + 'einstellungen_vorlage.json', encoding='utf-8') as f:
        E = json.load(f)
    lw = wurzel[0].upper(); E.update(projekt=w.name, wurzel=wurzel, platten={'C': E['platten']['C']} | ({lw: {'grenze_gb': 60, 'wozu': 'Unreal-Projekt, Zwischenspeicher'}} if lw != 'C' else {}))
    E['unreal'].update(engine=g(w.engine), version=version, projektordner=unreal); E['partner']['ohne_rueckfragen'] = w.partner_frei; E['schreibrecht']['repo'] = g(w.repo)
    lege(ziel + 'einstellungen.json', json.dumps(E, ensure_ascii=False, indent=1) + '\n'); lege(ziel + 'unreal_projekte.json', json.dumps({'ordner': [wurzel], 'sitzungen': []}, ensure_ascii=False, indent=1) + '\n')
    for n in ('CLAUDE.md', 'FAHRPLAN.md', 'WORTLAUT.md', 'WEITER_HIER.md'):
        with open(HIER + 'vorlagen/' + n, encoding='utf-8') as f:
            t = f.read()
        for x, y in (('{projekt}', w.name), ('{wurzel}', wurzel), ('{werkzeug}', ziel.rstrip('/')), ('{unreal}', version or '(Fassung eintragen)'), ('{datum}', time.strftime('%d.%m.%Y, %H:%M Uhr'))):
            t = t.replace(x, y)
        lege(f'{wurzel}/{n}', t)
    with open(HIER + 'vorlagen/regelpruefung.txt', encoding='utf-8') as f:
        lege(wurzel + '/Zwischenspeicher/regelpruefung.txt', f.read().replace('{werkzeug}', ziel.rstrip('/')))
    lege(wurzel + '/realitaetsagenten.md', quelle=HIER + 'vorlagen/realitaetsagenten.md')
    print(('ANGELEGT' if w.los else 'TROCKENLAUF, würde anlegen') + f': {len(neu)} Dateien in {wurzel}'); [print('  ', p) for p in neu if not p.startswith(ziel)]
    [print('   gibt es schon mit anderem Inhalt, bleibt:', p) for p in anders]; [print('HINWEIS:', q) for q in hinweis]
    print(f'Partner: {"voller Zugriff, ohne Rückfragen" if w.partner_frei else "nur eigener Ordner (voller Zugriff mit --partner-frei)"}')
    print(f'Danach: python -X utf8 {ziel}einstellungen.py pruefen, dann python -X utf8 {ziel}startpruefung.py' if w.los else 'Anlegen mit --los')
