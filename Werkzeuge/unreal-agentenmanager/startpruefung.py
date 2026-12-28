# Startprüfung des Agentenmanagements. Bei JEDEM Projektstart, Resume, nach jedem Neustart und jeder Komprimierung zuerst ausführen:
#   python -X utf8 startpruefung.py          prüft jede Rolle auf wirkliche Funktion, startet fehlende Dauerprozesse selbst, nennt den Rest als TUN-Liste
#   python -X utf8 startpruefung.py regel    dasselbe und vermerkt, dass die Regelprüfung (Zeitplan der Sitzung) lebt
# Ändert nichts an Windows und nichts an Claude-Einstellungen.
import json, os, re, subprocess, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from einstellungen import E, PROTOKOLLE, Z, hier
REGEL = Z + 'regelpruefung_zuletzt.txt'; ROLLEN = Z + 'dauerrollen.json'; LEBT = Z + 'helferwacht_lebt.txt'; PW = E['programme']['pwsh']; tun = []; z = []


def alt(p, inhalt=False):
    try:
        return time.time() - (int(open(p).read().split()[0]) if inhalt else os.path.getmtime(p))
    except (OSError, ValueError, IndexError):
        return 1e9


def start(d):
    subprocess.run([PW, '-NoProfile', '-File', d], capture_output=True, timeout=60, creationflags=0x08000000)


if 'regel' in sys.argv:
    open(REGEL, 'w').write(str(int(time.time())))
if alt(LEBT, True) > 240:                                           # 1 Agentenmanager samt Rechnerwacht
    ab = time.time(); start(hier + 'helferwacht_start.ps1')
    while time.time() - ab < 60 and alt(LEBT, True) > time.time() - ab:
        time.sleep(2)
    da = alt(LEBT, True) < 90; z.append(('Agentenmanager', 'NEU GESTARTET' if da else 'FEHLT', 'helferwacht.py')); da or tun.append('Agentenmanager startet nicht: helferwacht.log im Zwischenspeicher lesen, Fehler beheben')
else:
    z.append(('Agentenmanager', 'läuft', f'Lebenszeichen vor {alt(LEBT, True):.0f} s'))
r = alt(PROTOKOLLE + 'RECHNERSTAND.md'); z.append(('Rechnerwacht', 'läuft' if r < 300 else 'STEHT', f'RECHNERSTAND.md vor {r:.0f} s geschrieben' if r < 1e8 else 'nie'))
if r >= 300: tun.append('Rechnerwacht steht: helferwacht.log im Zwischenspeicher lesen, Fehler beheben')
kw = alt(Z + 'kontextwacht_lebt.txt')                                  # Kontextwächter: vor jeder Komprimierung eine Übergabe
if kw >= 200: start(hier + 'kontextwacht_start.ps1')
z.append(('Kontextwächter', 'läuft' if kw < 200 else 'NEU GESTARTET', f'Lebenszeichen vor {kw:.0f} s' if kw < 1e8 else 'kontextwacht.py'))
h = alt(Z + 'claude_hoert.txt', True); z.append(('Mithören der Alarme', 'läuft' if h < 60 else 'FEHLT', f'Lebenszeichen vor {h:.0f} s' if h < 1e8 else 'nie'))
if h >= 60: tun.append(f'Werkzeug Monitor starten: `python -u -X utf8 {hier}mithoeren.py`, Beschreibung „Alarme des Agentenmanagers“, timeout_ms 1800000')
g = alt(REGEL, True); z.append(('Regelprüfung alle 20 min', 'läuft' if g < 45 * 60 else 'FEHLT', f'zuletzt vor {g / 60:.0f} min' if g < 1e8 else 'nie'))
if g >= 45 * 60: tun.append(f'CronList; fehlt „Regelprüfung“: CronCreate, cron „4,24,44 * * * *“, Text: `python -X utf8 {hier}startpruefung.py regel` ausführen und die TUN-Liste abarbeiten')
if E['dauerprozesse']:
    proz = subprocess.run([PW, '-NoProfile', '-Command', "[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-CimInstance Win32_Process | ? CommandLine | % { $_.CommandLine -replace '[\\r\\n]+',' ' }"], capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=60, creationflags=0x08000000).stdout
    for d in E['dauerprozesse']:
        if re.search(d['muster'], proz): z.append((d['name'], 'läuft', ''))
        elif d.get('start'): start(d['start']); z.append((d['name'], 'NEU GESTARTET', d['start']))
        else: z.append((d['name'], 'FEHLT', '')); tun.append(f'{d["name"]} starten: {d.get("hinweis", "")}')
if E['programme']['blender']:
    k = os.path.isdir(hier + 'blender_skripte/startup'); a = os.path.exists(Z + 'KARTE_AUS'); z.append(('Grafikkarte für Blender', 'an' if k and not a else 'AUS', 'KARTE_AUS liegt' if a else ''))
    if a: tun.append('KARTE_AUS liegt im Zwischenspeicher: Grund klären, dann entfernen')
    elif not k: tun.append(f'Kartenleihe einrichten: `python -X utf8 {hier}karte_leihen.py einrichten`')
try: t = open(PROTOKOLLE + 'AGENTENSTAND.md', encoding='utf-8').read().split('## Fertig')[0]
except OSError: t = ''
try: pause = json.load(open(ROLLEN, encoding='utf-8'))
except (OSError, ValueError): pause = {}
for q in E['rollen']:                                               # Dauerrollen, die Unteragenten ausfüllen; Pausen mit Grund in dauerrollen.json
    L = [x for x in t.split('\n') if x.startswith('| ') and re.search(q['muster'], x.split('|')[1])]; g = pause.get(q['name'], '')
    z.append((q['name'], 'läuft' if L else 'PAUSE' if g else 'FEHLT', L[0].split('|')[1].strip()[:60] if L else g))
    if not L and not g: tun.append(f'{q["name"]} starten ({q.get("auftrag", "")}) oder Pause mit Grund in {ROLLEN} eintragen')
b = [q for q in t.split('\n') if q.startswith('- **')]
print(f'STARTPRÜFUNG {E["projekt"]}, {time.strftime("%d.%m.%Y, %H:%M")} Uhr'); [print(f'  {s:14} {a:32} {x}') for a, s, x in z]
print(f'  offene Befunde: {len(b)}'); [print('   ', q[:220]) for q in b[:8]]
print('TUN:' if tun else 'ALLES AKTIV'); [print(f'  {i}. {q}') for i, q in enumerate(tun, 1)]
open(PROTOKOLLE + 'STARTPRUEFUNG.md', 'w', encoding='utf-8', newline='\n').write(f'# STARTPRÜFUNG, zuletzt {time.strftime("%d.%m.%Y, %H:%M")} Uhr\n\n| Rolle | Zustand | Einzelheit |\n|---|---|---|\n' + '\n'.join(f'| {a} | {s} | {q} |' for a, s, q in z) + '\n\n' + ('**Noch zu tun:**\n' + '\n'.join('- ' + q for q in tun) if tun else 'Alles aktiv.') + '\n')
