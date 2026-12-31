# Startprüfung des Agentenmanagements. Bei JEDEM Projektstart, Resume, nach jedem Neustart und jeder Komprimierung zuerst ausführen:
#   python -X utf8 startpruefung.py          prüft jede Rolle auf wirkliche Funktion, startet fehlende Dauerprozesse selbst, nennt den Rest als TUN-Liste
#   python -X utf8 startpruefung.py regel    dasselbe und vermerkt, dass die Regelprüfung (Zeitplan der Sitzung) lebt
# Ändert nichts an Windows und nichts an Claude-Einstellungen. Ohne Kimi auf dem Rechner läuft alles wie bisher.
import json, os, re, shutil, subprocess, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from einstellungen import E, PROTOKOLLE, Z, hier
REGEL = Z + 'regelpruefung_zuletzt.txt'; ROLLEN = Z + 'dauerrollen.json'; LEBT = Z + 'helferwacht_lebt.txt'; PW = E['programme']['pwsh']; tun = []; z = []

from pathlib import Path
from wachhilfe import atomar, sperren


def alt(p, inhalt=False):
    try:
        text = Path(p).read_text(encoding='utf-8-sig').strip() if inhalt else ''
        sek = time.time() - (int(text.split()[0]) if inhalt else os.path.getmtime(p))
        return sek if sek >= -5 else 1e9
    except (OSError, ValueError, IndexError):
        return 1e9


def zustand(p, grenze, inhalt=False):
    try:
        with open(p, encoding='utf-8-sig') as f:
            text = f.read(512).strip()
    except (OSError, ValueError):
        return 'FEHLT'
    alle_unlesbar = False
    if 'nicht lesbar' in text:
        teile = [t.strip() for t in text.split(',')]
        alle_unlesbar = bool(teile) and all('nicht lesbar' in t for t in teile)
    if not text or 'FEHLER' in text or alle_unlesbar or 'keine Sitzung' in text or ' unklar' in text:
        return 'GESTÖRT'
    return 'läuft' if alt(p, inhalt) < grenze else 'HÄNGT'


def start(d):
    try:
        r = subprocess.run([PW, '-NoProfile', '-File', d], capture_output=True, timeout=12, creationflags=0x08000000)
        if r.returncode:
            tun.append(f'Startfehler {d} ({r.returncode}) {r.stderr.decode("utf-8", "replace")[-200:]}')
            return False
        return True
    except (OSError, subprocess.SubprocessError) as e:
        tun.append(f'Startfehler {d} {e}')
        return False


def aktiv(p):
    try:
        with sperren(p):
            return False
    except BlockingIOError:
        return True


def pruefe(rollen):
    neu = {}
    for name, p, grenze, inhalt, skript in rollen:
        if skript and not aktiv(p):
            if skript.endswith('_start.ps1'):
                from prozesse import bild
                try:
                    _, liste, unklar = bild()
                except (RuntimeError, OSError) as exc:
                    tun.append(f'{name} Prozessprüfung fehlgeschlagen: {exc}')
                    continue
                datei = 'fensterwacht.py' if skript == 'wacht_start.ps1' else skript.removesuffix('_start.ps1') + '.py'
                relevante_unklar = [u for u in unklar if re.fullmatch(r'pythonw?[\d.]*\.exe|py\.exe', u[1], re.I)]
                if relevante_unklar or any(Path(q['pfad']).name.casefold() == datei.casefold() for q in liste):
                    tun.append(f'{name} Start gesperrt, laufende Instanz oder unvollständige Prozessliste prüfen')
                    continue
            neu[p] = (time.time(), start(hier + skript))
    bis = time.monotonic() + 35
    while time.monotonic() < bis and any(ok and (not aktiv(p) or alt(p) > time.time() - ab + .01)
                                         for p, (ab, ok) in neu.items()):
        time.sleep(1)
    for name, p, grenze, inhalt, skript in rollen:
        status = zustand(p, grenze, inhalt)
        if not aktiv(p):
            status = 'FEHLT'
        elif p in neu and status == 'läuft':
            ab, ok = neu[p]
            status = 'NEU GESTARTET' if ok and alt(p) <= time.time() - ab + .01 else 'NICHT BESTÄTIGT'
        z.append((name, status, os.path.basename(p)))
        if status not in ('läuft', 'NEU GESTARTET'):
            tun.append(f'{name} {status}, Lebenszeichen und Log prüfen: {p}')


def prozesse():
    try:
        return subprocess.run([PW, '-NoProfile', '-Command',
            "[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-CimInstance Win32_Process -ErrorAction Stop | Where-Object CommandLine | ForEach-Object { $_.CommandLine -replace '[\\r\\n]+',' ' }"],
            capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=12,
            check=True, creationflags=0x08000000).stdout
    except (OSError, subprocess.SubprocessError) as e:
        tun.append(f'Prozessliste fehlt {e}')
        return ''


def registrieren():
    x = hier + 'unreal_projekte.json'
    sid = os.environ.get('CLAUDE_CODE_SESSION_ID')
    if sid and os.path.exists(x):
        try:
            with sperren(x, 3):
                u = json.loads(Path(x).read_text(encoding='utf-8-sig'))
                if sid not in u.setdefault('sitzungen', []):
                    u['sitzungen'] = (u['sitzungen'] + [sid])[-40:]
                    atomar(x, json.dumps(u, ensure_ascii=False, indent=1))
        except (OSError, ValueError) as e:
            tun.append(f'Sitzungsregistrierung fehlgeschlagen {e}')


def claude_aktuell():
    if alt(E['kontingent']['claude_datei']) <= 3600:
        return True
    try:
        import datetime as _dt
        from kontingentwacht import statuswert
        return statuswert(_dt.datetime.now()) is not None
    except Exception:
        return False


def kimi_aktuell():
    if E['kontingent'].get('kimi_cli_abruf_freigegeben') is True:
        return True
    return alt(E['kontingent'].get('kimi_datei', Z + 'kontingent_kimi.csv')) <= 21600


def kimi_pruefen():
    """Prüft Kimi-Status, ohne je ein automatisches Füllen der Kimi-Schlange zu fordern."""
    if 'kimi' not in E['kontingent']['quellen']:
        return
    prog = E['partner'].get('kimi', {}).get('programm', 'kimi')
    if not (shutil.which(prog) or os.path.isfile(prog)):
        z.append(('Partner Kimi', 'FEHLT', f'{prog} nicht gefunden'))
        return
    if Path(Z, 'kimi_nicht_angemeldet.txt').is_file() and alt(Z + 'kimi_nicht_angemeldet.txt') < 86400:
        z.append(('Partner Kimi', 'ABGEMELDET', 'kimi login erforderlich'))
        tun.append('Kimi ist nicht angemeldet: kimi login ausführen')
    else:
        arten = E['partner'].get('kimi', {}).get('aufgabenarten') or []
        z.append(('Partner Kimi', 'bereit' if arten else 'GESPERRT', f'Freigabeliste: {", ".join(arten) or "leer"}'))
    if not kimi_aktuell():
        tun.append('Verbrauch von Kimi aktualisieren (kontingentwacht.py kimi <Monat%> "<Reset>" <5h%> "<Reset>")')
    ab_pfad = Path(Z) / 'kimi_abnahmen.json'
    if ab_pfad.is_file():
        try:
            offene = json.loads(ab_pfad.read_text(encoding='utf-8-sig')).get('offen', [])
            if offene:
                tun.append(f'{len(offene)} ungeprüfte(s) Kimi-Ergebnis(se) abnehmen (partner_schlange.py abnahme stand)')
        except (OSError, ValueError):
            pass


if __name__ == '__main__':
    registrieren()
    if 'regel' in sys.argv:
        atomar(REGEL, str(int(time.time())))
    rollen = [('Agentenmanager', Z + 'helferwacht_lebt.txt', 240, True, 'helferwacht_start.ps1'),
              ('Kontextwächter', Z + 'kontextwacht_lebt.txt', 200, False, 'kontextwacht_start.ps1'),
              ('Mithören', Z + 'claude_hoert.txt', 60, True, None)]
    if E['kontingent']['quellen']:
        rollen.append(('Kontingentwächter', Z + 'kontingentwacht_lebt.txt', 2 * E['kontingent']['takt_s'] + 60, False, 'kontingentwacht_start.ps1'))
        if 'claude' in E['kontingent']['quellen'] and not claude_aktuell():
            tun.append('Verbrauch von Claude aktualisieren')
    if E['schlange']['an']:
        rollen.append(('Partner-Schlange', Z + 'partner_schlange_lebt.txt', 120, False, 'partner_schlange_start.ps1'))
        # Automatisches Nachfüllen gilt nur für Neon und Astra, niemals für Kimi.
        for k in ('neon', 'astra'):
            if k in E['kontingent']['quellen'] and not any((Path(Z) / 'partner_schlange' / k).glob('*.md')):
                tun.append(f'Partner-Schlange {k} leer, bei Bedarf nachfüllen')
    if E['fenster']['an']:
        rollen.append(('Fensterwacht', Z + 'fensterwacht_lebt.txt', 60, True, 'wacht_start.ps1'))
    pruefe(rollen)
    kimi_pruefen()
    if E['notizen']['an']:
        t = E['notizen']['takt_min']
        zust = zustand(Z + 'notizen_sichern_lebt.txt', t * 60 + 300, True) if aktiv(Z + 'notizen_sichern') else 'FEHLT'
        z.append(('Notizen sichern', zust, 'letzte erfolgreiche Sicherung'))
        if zust != 'läuft':
            tun.append(f'Notizensicherung {zust}, Log prüfen. Bei Stillstand im Werkzeugordner bash notizen_sichern.sh dauer {t}')
    try:      # Lehrenwächter: gelöste Punkte müssen projektübergreifend festgehalten sein
        import lehrenwacht
        fehlt, lf = lehrenwacht.pruefe()[:2]
        z.append(('Lehrenwächter', 'FEHLT' if fehlt or lf else 'läuft', f'{len(fehlt)} Lehren fehlen, {len(lf)} Hinweise' if fehlt or lf else 'alle Lehren festgehalten'))
        for k in fehlt[:5]:
            tun.append(f'LEHRE FEHLT {k}: Symptom, Ursache, was half (mit Zahl) in bugs/gaming/unreal-engine.md oder best-practices/gaming eintragen, hochladen, in Protokolle/LEHREN.md vermerken')
        tun.extend(f'Lehren: {x}' for x in lf[:4])
    except Exception as exc:
        z.append(('Lehrenwächter', 'STEHT', str(exc)[:90]))
    r = alt(PROTOKOLLE + 'RECHNERSTAND.md')
    z.append(('Rechnerwacht', 'läuft' if r < 300 else 'STEHT', f'Stand vor {r:.0f} s'))
    if r >= 300:
        tun.append('Rechnerwacht steht, helferwacht.log prüfen')
    h = alt(Z + 'claude_hoert.txt', True)
    if h >= 60 or not aktiv(Z + 'claude_hoert.txt'):
        tun.append(f'Werkzeug Monitor starten: `python -u -X utf8 {hier}mithoeren.py`, Beschreibung „Alarme des Agentenmanagers“, timeout_ms 1800000')
    g = alt(REGEL, True); z.append(('Regelprüfung alle 20 min', 'läuft' if g < 45 * 60 else 'FEHLT', f'zuletzt vor {g / 60:.0f} min' if g < 1e8 else 'nie'))
    if g >= 45 * 60:
        tun.append('CronList; fehlt „Regelprüfung“: CronCreate, cron „4,24,44 * * * *“, Text: ' + (f'Inhalt von {Z}regelpruefung.txt' if os.path.exists(Z + 'regelpruefung.txt') else f'`python -X utf8 {hier}startpruefung.py regel` ausführen und die TUN-Liste abarbeiten'))
    if E['dauerprozesse']:
        proz = prozesse()
        for d in E['dauerprozesse']:
            if re.search(d['muster'], proz):
                z.append((d['name'], 'läuft', ''))
            elif d.get('start'):
                ok = start(d['start']) and re.search(d['muster'], prozesse())
                z.append((d['name'], 'NEU GESTARTET' if ok else 'FEHLT', d['start']))
                if not ok:
                    tun.append(d['name'] + ' Start nicht bestätigt')
            else:
                z.append((d['name'], 'FEHLT', '')); tun.append(f'{d["name"]} starten: {d.get("hinweis", "")}')
    if E['programme']['blender']:
        k = os.path.isdir(hier + 'blender_skripte/startup'); a = os.path.exists(Z + 'KARTE_AUS'); z.append(('Grafikkarte für Blender', 'an' if k and not a else 'AUS', 'KARTE_AUS liegt' if a else ''))
        if a:
            tun.append('KARTE_AUS liegt im Zwischenspeicher: Grund klären, dann entfernen')
        elif not k:
            tun.append(f'Kartenleihe einrichten: `python -X utf8 {hier}karte_leihen.py einrichten`')
    try:
        t = open(PROTOKOLLE + 'AGENTENSTAND.md', encoding='utf-8').read().split('## Fertig')[0]
    except OSError:
        t = ''
    try:
        pause = json.load(open(ROLLEN, encoding='utf-8'))
    except (OSError, ValueError):
        pause = {}
    for q in E['rollen']:
        L = [x for x in t.split('\n') if x.startswith('| ') and len(x.split('|')) > 3 and x.split('|')[3].strip() in ('ARBEITET', 'WARTET') and alt(PROTOKOLLE + 'AGENTENSTAND.md') < 240 and re.search(q['muster'], x.split('|')[1])]; g = pause.get(q['name'], '')
        z.append((q['name'], 'läuft' if L else 'PAUSE' if g else 'FEHLT', L[0].split('|')[1].strip()[:60] if L else g))
        if not L and not g:
            tun.append(f'{q["name"]} starten ({q.get("auftrag", "")}) oder Pause mit Grund in {ROLLEN} eintragen')
    b = [q for q in t.split('\n') if q.startswith('- **')]
    print(f'STARTPRÜFUNG {E["projekt"]}, {time.strftime("%d.%m.%Y, %H:%M")} Uhr'); [print(f'  {s:14} {a:32} {x}') for a, s, x in z]
    print(f'  offene Befunde: {len(b)}'); [print('   ', q[:220]) for q in b[:8]]
    print('TUN:' if tun else 'ALLES AKTIV'); [print(f'  {i}. {q}') for i, q in enumerate(tun, 1)]
    atomar(PROTOKOLLE + 'STARTPRUEFUNG.md', f'# STARTPRÜFUNG, zuletzt {time.strftime("%d.%m.%Y, %H:%M")} Uhr\n\n| Rolle | Zustand | Einzelheit |\n|---|---|---|\n' + '\n'.join(f'| {a} | {s} | {q} |' for a, s, q in z) + '\n\n' + ('**Noch zu tun:**\n' + '\n'.join('- ' + q for q in tun) if tun else 'Alles aktiv.') + '\n')
