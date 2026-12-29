"""Prüft Kontingentwächter, Partner-Aufruf, Partner-Schlange, Schreibrecht und Einrichten mit erfundenen Zählerständen und Schein-KIs. Ruft keine echte KI auf, startet keine Dauerprozesse, löscht nichts.
Aufruf: python -X utf8 trockenlauf/pruefe_neues.py [Wegwerf-Ordner]      legt darin einen Unterordner mit Zeitstempel an und lässt ihn liegen"""
import datetime as d
import json
import os
import subprocess
import sys
import tempfile
import time

W = os.path.dirname(os.path.dirname(os.path.abspath(__file__))).replace('\\', '/') + '/'
T = os.path.abspath(os.path.join(sys.argv[1] if len(sys.argv) > 1 else tempfile.mkdtemp(prefix='agentenmanager_'), time.strftime('lauf_%Y%m%d_%H%M%S'))).replace('\\', '/') + '/'
os.makedirs(T + 'projekt/Projekt/Source'); os.makedirs(T + 'codex'); os.makedirs(T + 'repo'); sys.stdout.reconfigure(encoding='utf-8')
with open(T + 'schein.py', 'w', encoding='utf-8') as f:
    f.write('''import json, os, sys, time
a = sys.argv[2:]; wer = sys.argv[1]
if os.path.exists(os.path.join(os.path.dirname(os.path.abspath(__file__)), "KAPUTT")): print("nicht angemeldet", file=sys.stderr); sys.exit(1)
open("schein_aufruf.txt", "a", encoding="utf-8").write(json.dumps(a) + "\\n")
if wer == "codex":
    t = sys.stdin.buffer.read().decode("utf-8"); print(json.dumps({"type": "thread.started", "thread_id": "sitzung-a"})); open(a[a.index("-o") + 1], "w", encoding="utf-8").write("Astra: " + t.strip()[:60])
else: print(json.dumps({"conversation_id": "sitzung-n", "status": "SUCCESS", "response": "Neon grüßt: " + a[a.index("-p") + 1][:60]}))
time.sleep(1)
''')
for n in ('codex', 'agy'):
    with open(T + n + '.cmd', 'w', encoding='ascii') as f:
        f.write(f'@"{sys.executable}" -X utf8 "%~dp0schein.py" {n} %*\n')
with open(T + 'einstellungen.json', 'w', encoding='utf-8') as f:
    json.dump({'projekt': 'Pruefung', 'wurzel': T + 'projekt', 'unreal': {'projektordner': '{wurzel}/Projekt'}, 'schreibrecht': {'repo': T + 'repo', 'nie': ['privat']}, 'kontingent': {'claude_zuruecksetzen': ''},
               'partner': {'astra': {'programm': T + 'codex.cmd', 'zuhause': T + 'codex'}, 'neon': {'programm': T + 'agy.cmd'}}}, f)
os.environ['AGENTENMANAGER_EINSTELLUNGEN'] = T + 'einstellungen.json'; sys.path.insert(0, W); sys.dont_write_bytecode = True
import kontingentwacht as kw
import partner
import partner_schlange as ps
import schreibrecht as sr
from einstellungen import Z

fehler = []


def pruefe(was, ist, soll=True):
    gut = ist == soll; print('  ' + ('gut   ' if gut else 'FALSCH'), was, '' if gut else f'(ist {ist!r}, soll {soll!r})'); gut or fehler.append(was)


def ruf(*a):
    return subprocess.run([sys.executable, '-B', '-X', 'utf8', *a], capture_output=True, text=True, encoding='utf-8')


print('Kontingent: Lagen mit erfundenen Zählerständen')
START = d.datetime(2030, 1, 7, 12, 0)


def verlauf(name, kurve, stunden, ziel, takt=5):
    """spielt den Wächter im Fünf-Minuten-Takt nach -> (letzte Zeile, alle Alarme); der Zähler zeigt wie in Wirklichkeit ganze Prozent"""
    for q in (kw.CSV, kw.MERK):
        if os.path.exists(q): os.replace(q, q + '.alt')
    alle = []; kw.K['quellen'] = [name]; echt = kw.QUELLE[name]; z = []
    kw.QUELLE[name] = lambda n: (*kw.weiter(float(int(kurve((n - START).total_seconds() / 3600))), ziel, n, n), n, None)
    for i in range(int(stunden * 60 / takt) + 1):
        z, neu = kw.runde(START + d.timedelta(minutes=i * takt)); alle += neu
    kw.QUELLE[name] = echt; return z[0], [a[1] for a in alle]


# Soll 100 % in 100 h = 1 % je h
z, a = verlauf('astra', lambda h: 4 * h, 3, START + d.timedelta(hours=100)); pruefe('4 % je h bei Soll 1: zu schnell', '**zu schnell**' in z and set(a) == {'KONTINGENT ZU SCHNELL'})
z, a = verlauf('astra', lambda h: .2 * h, 6, START + d.timedelta(hours=100)); pruefe('0,2 % je h bei Soll 1: zu langsam', '**zu langsam**' in z and set(a) == {'KONTINGENT ZU LANGSAM'})
z, a = verlauf('astra', lambda h: 1.0 * h, 30, START + d.timedelta(hours=100)); pruefe('genau nach Soll: 30 h lang kein Fehlalarm', '**passt**' in z and not a)
z, a = verlauf('claude', lambda h: 60 + .5 * h, 48, START + d.timedelta(hours=80)); pruefe('kleines Soll 0,5 je h, ganze Prozent: 48 h lang kein Fehlalarm', '**passt**' in z and not a)
z, a = verlauf('neon', lambda h: 10 * h if h < 2 else 20 + .9 * (h - 2), 14, START + d.timedelta(hours=100)); pruefe('Schub, danach nach Soll: erst zu schnell, am Ende passt', '**passt**' in z and a[:1] == ['KONTINGENT ZU SCHNELL'] and 'KONTINGENT ZU LANGSAM' not in a)
z, a = verlauf('astra', lambda h: min(100, 90 + 20 * h), 1, START + d.timedelta(hours=10)); pruefe('aufgebraucht: GRENZE', '**GRENZE**' in z)
z, a = verlauf('astra', lambda h: 98 if h < 2 else 0, 2.5, START + d.timedelta(hours=2)); pruefe('Zähler fällt von 98 auf 0: zurückgesetzt, genau ein Alarm', a.count('KONTINGENT ZURÜCKGESETZT'), 1); pruefe('neuer Zeitraum endet eine Woche später', (START + d.timedelta(days=7, hours=2)).strftime('%d.%m., %H:%M') in z)
z, a = verlauf('neon', lambda h: 3 if h < 2 else 0, 2.5, START + d.timedelta(hours=2)); pruefe('auch von 3 auf 0 zum bekannten Zeitpunkt', a.count('KONTINGENT ZURÜCKGESETZT'), 1)
z, a = verlauf('astra', lambda h: 50 if h < 2 else 10, 2.5, START + d.timedelta(hours=60)); pruefe('Bonus: Zähler fällt vor der Zeit', a.count('KONTINGENT ZURÜCKGESETZT'), 1)

z, a = verlauf('claude', lambda h: 60 + .15 * h, 24, START + d.timedelta(hours=80)); pruefe('kleines Soll, viel zu wenig Verbrauch: zu langsam', '**zu langsam**' in z and set(a) == {'KONTINGENT ZU LANGSAM'})
z, a = verlauf('neon', lambda h: h, 1, START + d.timedelta(hours=7)); pruefe('kurz vor dem Ende fast unbenutzt: binnen einer Stunde zu langsam', '**zu langsam**' in z)

print('Kontingent: Quellen lesen')
jetzt = d.datetime.now(); o = T + f'codex/sessions/{jetzt:%Y/%m/%d}/'; os.makedirs(o); zeit = lambda s: (jetzt + d.timedelta(seconds=s)).astimezone(d.timezone.utc).isoformat().replace('+00:00', 'Z')
eintrag = lambda s, p, art='codex', kurz=None, ende=86400: json.dumps({'timestamp': zeit(s), 'type': 'event_msg', 'payload': {'type': 'token_count', 'rate_limits': {'limit_id': art, 'primary': kurz or {'used_percent': p, 'window_minutes': 10080, 'resets_at': int(jetzt.timestamp()) + ende}, 'secondary': {'used_percent': p, 'window_minutes': 10080, 'resets_at': int(jetzt.timestamp()) + ende} if kurz else None}}})
with open(o + 'a.jsonl', 'w', encoding='utf-8') as f: f.write('abgeschnitten"rate_limits"\n' + eintrag(-600, 29.) + '\n' + eintrag(-60, 5., 'anderes_modell') + '\n')
pruefe('Astra: neuester Stand, Sondertopf zählt nicht', kw.astra(jetzt)[0], 29.)
with open(o + 'b.jsonl', 'w', encoding='utf-8') as f: f.write(eintrag(-30, 31., kurz={'used_percent': 90., 'window_minutes': 300, 'resets_at': int(jetzt.timestamp()) + 900}) + '\n')
r = kw.astra(jetzt); pruefe('Astra: Woche und kurzes Fenster unterschieden', (r[0], r[3]), (31., 90.))
r = kw.astra(jetzt + d.timedelta(days=2)); pruefe('Astra: nach dem Zurücksetzen ohne neue Nutzung 0 %', r[0], 0.)
kw.neon_text = lambda: 'Gemini Models\n  Weekly Limit Remaining   88.5%  2030-01-14T10:00:00Z\nGemini Models\n  Five Hour Limit Remaining   7%  2030-01-07T15:00:00Z\n'
r = kw.neon(START); pruefe('Neon: Woche, Ende und 5-Stunden-Fenster', (r[0], r[1].year, r[3]), (11.5, 2030, 93.))
kw.neon_text = lambda: 'Please sign in'; kw.K['quellen'] = ['neon']; al = []
for i in range(4): al += kw.runde(jetzt + d.timedelta(minutes=5 * i))[1]
pruefe('Neon nicht lesbar: ein Alarm nach drei Durchgängen', [q[1] for q in al], ['KONTINGENT UNLESBAR'])
ende = d.datetime.now().replace(second=0, microsecond=0) + d.timedelta(hours=50); kw.eintragen(20., ende, 3, n=ende - d.timedelta(hours=52)); t = kw.eintragen(24., None, 3, n=ende - d.timedelta(hours=50))
pruefe('Claude eintragen: Soll, Ist und Vorschlag', 'Soll 1.52' in t and 'Ist 2.0' in t and 'Vorschlag: 2 Helfer' in t); pruefe('Claude lesen', kw.claude(jetzt)[:2], (24., ende))
kw.K['quellen'] = ['claude']; pruefe('Claude: alter Zählerstand wird als veraltet gemeldet', '**veraltet**' in kw.runde(jetzt + d.timedelta(hours=2))[0][0]); pruefe('Claude: nach dem Zurücksetzen 0 %', kw.claude(ende + d.timedelta(hours=1))[0], 0.)
r = ruf(W + 'kontingentwacht.py', 'claude', '25', f'{ende:%d.%m.%Y %H:%M}', '2'); pruefe('Claude eintragen über die Befehlszeile', r.returncode == 0 and '25 % verbraucht' in r.stdout)

print('Partner')
with open(T + 'n1.md', 'w', encoding='utf-8') as f: f.write('Prüfe „Wasser“ & Ufer | 100 %')
bash = next((p for p in ('C:/Program Files/Git/bin/bash.exe',) if os.path.exists(p)), 'bash'); sh = lambda *a: subprocess.run([bash, W + 'partner.sh', *a], capture_output=True, text=True, encoding='utf-8')
r = sh('astra', 'wasser', T + 'n1.md'); A = Z + 'astra_wasser/'; pruefe('Astra antwortet, Umlaute heil', r.returncode == 0 and 'Astra: Prüfe „Wasser“ & Ufer | 100 %' in r.stdout); print('' if r.returncode == 0 else r.stdout + r.stderr, end='')
sh('astra', 'wasser', T + 'n1.md'); sh('astra', 'wasser', 'n1.md', 'neu'); auf = [json.loads(q) for q in open(A + 'schein_aufruf.txt', encoding='utf-8')]
pruefe('neu, fortgesetzt, wieder neu', [q[1] == 'resume' for q in auf], [False, True, False]); pruefe('Astra immer xhigh', all('model_reasoning_effort=xhigh' in q for q in auf)); pruefe('ohne Freigabe kein voller Zugriff', not any('dangerously' in x for q in auf for x in q))
r = sh('neon', 'wasser', T + 'n1.md'); r2 = sh('neon', 'wasser', T + 'n1.md'); auf = [json.loads(q) for q in open(Z + 'neon_wasser/schein_aufruf.txt', encoding='utf-8')]
pruefe('Neon antwortet, zweites Mal fortgesetzt, xhigh', r.returncode == 0 and 'Neon grüßt' in r.stdout and [('-r' in q) for q in auf] == [False, True] and all(q[q.index('--effort') + 1] == 'xhigh' for q in auf))
regeln = open(A + 'AGENTS.md', encoding='utf-8').read(); pruefe('AGENTS.md: enge Regeln, keine Platzhalter', 'nur LESEN' in regeln and 'VOLLER' not in regeln and '{' not in regeln and '[eng]' not in regeln)
partner.PART['ohne_rueckfragen'] = True; partner.vorbereiten('astra', A); regeln = open(A + 'AGENTS.md', encoding='utf-8').read(); pruefe('AGENTS.md nach der Freigabe aufgefrischt', 'VOLLER ZUGRIFF' in regeln and 'nur LESEN' not in regeln)
pruefe('mit Freigabe voller Zugriff', '--dangerously-bypass-approvals-and-sandbox' in partner.befehl('astra', A, 'n1', '')[0]); partner.PART['ohne_rueckfragen'] = False
with open(T + 'n1.md', 'w', encoding='utf-8') as f: f.write('anderer Inhalt')
pruefe('gleicher Name, anderer Inhalt: abgelehnt', sh('astra', 'wasser', T + 'n1.md').returncode != 0)
with open(A + 'laeuft.txt', 'w') as f: f.write(f'{os.getpid()} {partner.kennung(os.getpid())}')
pruefe('zwei Aufträge im selben Thema: abgelehnt', sh('astra', 'wasser', 'n1.md').returncode != 0)
with open(A + 'laeuft.txt', 'w') as f: f.write(f'{os.getpid()} 1')
pruefe('alte Sperre mit neu vergebener Nummer hindert nicht', sh('astra', 'wasser', 'n1.md').returncode, 0)

print('Partner-Schlange')
for q in ('neon', 'astra', 'laeuft', 'fertig', 'gescheitert'): os.makedirs(ps.S + q, exist_ok=True)
lage = lambda n, a, kurz=None: kw.schreibe(kw.LAGE, json.dumps({'neon': {'lage': n, 'kurz': kurz}, 'astra': {'lage': a, 'kurz': None}}))
lage('zu langsam', 'zu schnell'); pruefe('Plätze nach Lage', (ps.darf('neon'), ps.darf('astra')), (4, 0)); lage('zu langsam', 'passt', 96.); pruefe('volles 5-Stunden-Fenster bremst', ps.darf('neon'), 0)
lage('zu langsam', 'zu schnell'); messwert = lambda r, zu, v: kw.schreibe(ps.Z + 'rechnerwacht.csv', f'zeit;cpu;ram_frei;zusage;gpu;vram\n2026-12-29 08:00:00;50;{r};{zu};5;{v}\n')
for r, zu, v, soll in ((60, 40, 20, 4), (20, 40, 20, 0), (60, 80, 20, 0), (60, 40, 30, 0)): messwert(r, zu, v); pruefe(f'Schutz für Unreal bei {r} GB frei, {zu} % zugesagt, {v} GB Grafikspeicher', ps.darf('neon'), soll)
os.remove(ps.Z + 'rechnerwacht.csv'); pruefe('ohne Messwert kein Verbot', ps.darf('neon'), 4)
lage('zu langsam', 'zu schnell'); E = ps.fuellen('neon'); pruefe('Themenliste eingereiht', len(E) >= 7 and E[0] == '10_landschaft'); pruefe('kein zweites Mal', ps.fuellen('neon'), []); ps.fuellen('astra', ['klang'])
L, patzer, pause, leer = [], {}, {}, {}
for _ in range(3): ps.runde(L, patzer, pause, leer)
pruefe('drei Neon-Aufträge zugleich, Astra wartet', ([a['k'] for a in L], len(ps.offen('astra'))), (['neon'] * 3, 1)); W2 = ps.wiederaufnahme(); pruefe('Neustart der Schlange übernimmt laufende Aufträge', (len(W2), len(os.listdir(ps.S + 'laeuft'))), (3, 6))
lage('GRENZE', 'zu schnell'); ab = time.time()
while L and time.time() - ab < 60: time.sleep(.5); ps.runde(L, patzer, pause, leer)
pruefe('alle fertig abgelegt', (len(L), len(os.listdir(ps.S + 'fertig')), len(os.listdir(ps.S + 'laeuft'))), (0, 3, 0))
open(T + 'KAPUTT', 'w').close(); lage('zu langsam', 'zu schnell'); ab = time.time()
while not pause and time.time() - ab < 60: ps.runde(L, patzer, pause, leer); time.sleep(.5)
pruefe('dreimal gescheitert: Pause', 'neon' in pause); wartet = len(ps.offen('neon')); ps.runde(L, patzer, pause, leer); pruefe('in der Pause startet nichts, der Rest bleibt', len(ps.offen('neon')), wartet); os.replace(T + 'KAPUTT', T + 'KAPUTT_weg')
ab = time.time()
while L and time.time() - ab < 60: time.sleep(.5); ps.runde(L, patzer, pause, leer)
alarme = [json.loads(q)['art'] for q in open(ps.ALARM, encoding='utf-8')]; pruefe('Meldungen da', {'PARTNER FERTIG', 'PARTNER OHNE ANTWORT', 'PARTNER PAUSE'} <= set(alarme))

print('Schreibrecht')
q = T + 'projekt/Projekt/Source/A.cpp'; open(q, 'w').write('alt'); r = lambda *a: sr.main(list(a)); echo = sys.stdout; os.makedirs(sr.O, exist_ok=True); sr.baut = lambda: False
sys.stdout = open(T + 'schreibrecht.txt', 'w', encoding='utf-8')
e = [r('nehmen', 'astra', q), r('nehmen', 'neon', q), r('nehmen', 'neon', T + 'aussen.txt'), r('nehmen', 'neon', T + 'repo/.env'), r('nehmen', 'neon', T + 'repo/privat/x.txt'), r('nehmen', 'neon', T + 'projekt/Projekt/../../aussen.txt'), r('nehmen', 'neon', T + 'repo/neu.txt')]
open(q, 'w').write('neu'); e += [r('frei', 'astra', 'fertig')]; s = [x for x in os.listdir(sr.O) if x.endswith('_astra')][0]; open(q, 'w').write('noch neuer'); e += [r('zurueck', sr.O + s)]; mitte = open(q).read(); e += [r('zurueck', sr.O + s, 'trotzdem')]
sr.baut = lambda: True; e += [r('nehmen', 'helfer', q)]; sys.stdout.close(); sys.stdout = echo
pruefe('nehmen, belegt, außen, .env, eigene Sperre, Umweg, Repo, frei, geschützt, zurück, Bau', e, [0, 3, 2, 2, 2, 2, 0, 0, 3, 0, 4]); pruefe('Rückweg stellt den alten Stand her, fremde Änderung erst mit „trotzdem“', (mitte, open(q).read()), ('noch neuer', 'alt'))

print('Einrichten und Startskripte')
neu = T + 'neues_projekt'; r = ruf(W + 'einrichten.py', 'Neu', neu, '--version', '5.9'); pruefe('Trockenlauf legt nichts an', r.returncode == 0 and not os.path.exists(neu)); r = ruf(W + 'einrichten.py', 'Neu', neu, '--version', '5.9', '--los')
pruefe('angelegt', r.returncode == 0 and all(os.path.exists(f'{neu}/{x}') for x in ('CLAUDE.md', 'FAHRPLAN.md', 'WORTLAUT.md', 'WEITER_HIER.md', 'realitaetsagenten.md', 'Werkzeug/partner.sh', 'Werkzeug/vorlagen/AGENTS_partner.md', 'Werkzeug/einstellungen.json', 'Zwischenspeicher/regelpruefung.txt'))); print(r.stderr, end='')
pruefe('Vorlagen ausgefüllt', not any('{' in open(f'{neu}/{x}', encoding='utf-8').read() for x in ('CLAUDE.md', 'FAHRPLAN.md', 'WEITER_HIER.md', 'WORTLAUT.md', 'Zwischenspeicher/regelpruefung.txt'))); r = ruf(W + 'einrichten.py', 'Neu', neu, '--version', '5.9', '--los'); pruefe('zweiter Lauf ändert nichts', 'ANGELEGT: 0 Dateien' in r.stdout)
u = {k: v for k, v in os.environ.items() if k != 'AGENTENMANAGER_EINSTELLUNGEN'}; r = subprocess.run([sys.executable, '-B', '-X', 'utf8', neu + '/Werkzeug/einstellungen.py'], capture_output=True, text=True, encoding='utf-8', env=u); E2 = json.loads(r.stdout) if r.returncode == 0 else {}
pruefe('Einstellungen des neuen Projekts lesbar, Pfade aufgelöst, Freigabe aus', E2 and E2['schreibrecht']['erlaubt'][0] == neu + '/Projekt/Source' and '{' not in ''.join(E2['schreibrecht']['erlaubt']) and E2['partner']['ohne_rueckfragen'] is False)
for p in [x for x in os.listdir(W) if x.endswith('.ps1')]:
    r = subprocess.run(['pwsh', '-NoProfile', '-Command', "$f=$null; [void][Management.Automation.Language.Parser]::ParseFile('" + W + p + "',[ref]$null,[ref]$f); $f.Count"], capture_output=True, text=True); pruefe('Syntax ' + p, r.stdout.strip(), '0')
print(f'\n{"ALLES GUT" if not fehler else f"{len(fehler)} FEHLER: " + "; ".join(fehler)}      Ordner: {T}'); sys.exit(bool(fehler))
