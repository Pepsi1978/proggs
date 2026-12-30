# Kostenlose Modelle über OpenRouter als freie Helfer. Nur Text (bei Super VL auch Bilder) hinein, Text heraus: kein Werkzeug, kein Dateizugriff, kein Schreiben (das ist die Sandbox).
# python -I -X utf8 frei_openrouter.py <thema> <auftrag.md> [dateien …]   Umgebung: FREI_MODELL (Name aus MODELLE), ZEIT (Sekunden), DENKEN (low|medium|high), FREI_ORDNER (Sandbox), FREI_SCHLUESSEL (Datei mit dem OpenRouter-Schlüssel)
# Fest: nur Modelle mit „:free“, Kosten müssen 0 sein (sonst Selbstsperre PAUSE_OPENROUTER). Der Schlüssel wird nur zur Laufzeit gelesen und nie ausgegeben. Sperrwörter je Zeile in <FREI_ORDNER>/sperrwoerter.txt
import base64, json, os, re, sys, time, urllib.error, urllib.request
# Name → (Modell, Anbieter sammelt keine Daten). ACHTUNG: NVIDIA trainiert mit den Eingaben an die kostenlosen Modelle: vorher den Besitzer des Projekts fragen. Nie dorthin: Privates und alles, was dem Projekt nicht gehört (FREMD)
MODELLE = {'glm-5.3-free': ('z-ai/glm-5.3:free', True), 'nemotron-super-vl-free': ('nvidia/nemotron-3.5-super-vl:free', False), 'nemotron-ultra-free': ('nvidia/nemotron-3-ultra-550b-a55b:free', False)}
FREMD = re.compile(r'Copyright (Epic|[^\n]{0,20}Epic Games)|Epic Games, Inc|Engine/Source|Sonniss', re.I)
NAME = os.environ.get('FREI_MODELL', 'glm-5.3-free'); MODELL, PROJEKT = MODELLE[NAME]; W = os.environ.get('FREI_ORDNER', 'D:/freie_helfer').rstrip('/') + '/'; KEY = os.environ.get('FREI_SCHLUESSEL') or os.path.expanduser('~/SK/ClaudeCodeOpenRouter/openrouter.key')
WORTE = [w.strip() for w in open(W + 'sperrwoerter.txt', encoding='utf-8') if w.strip()] if os.path.exists(W + 'sperrwoerter.txt') else []
VERBOTEN = re.compile(r'kennz|[\\/]SK[\\/]|\.env|\.(jpg|jpeg|png|wav|mp3|mp4|uasset|fbx)$', re.I)
SPERRE = re.compile('|'.join([r'@gmail|api[_-]?key\s*=|sk-ant|sk-or-|[A-ZÄÖÜ]{1,3}-[A-Z]{1,2} ?\d{2,4}\b'] + [re.escape(w) for w in WORTE]), re.I)

def main():
    assert MODELL.endswith(':free'); sys.stdout.reconfigure(encoding='utf-8'); thema, auftrag, *dat = sys.argv[1:]; aus = f'{W}antworten/{thema}_{NAME}'; os.makedirs(W + 'antworten', exist_ok=True)
    text = open(auftrag, encoding='utf-8').read()
    bilder = [f for f in dat if re.match('(?i)' + re.escape(W) + r'bilder/[\w.-]+\.jpg$', f.replace('\\', '/'))]; dat = [f for f in dat if f not in bilder]      # Bilder nur aus diesen Ordnern: die Leitung legt sie dort geprüft ab (ohne Kennzeichen, Personen, private Fotos)
    if bilder and NAME != 'nemotron-super-vl-free': print('HALT:', NAME, 'kann keine Bilder lesen'); return 1
    for f in dat:
        if VERBOTEN.search(f): print('HALT:', f, 'darf nicht zu den freien Helfern'); return 1
        t = open(f, encoding='utf-8', errors='replace').read()
        if not PROJEKT and FREMD.search(t): print('HALT:', os.path.basename(f), 'enthält fremdes Material, das nicht in ein Training darf'); return 1
        if SPERRE.search(t): print('HALT:', os.path.basename(f), 'enthält gesperrte Angaben'); return 1
        text += f'\n\n===== DATEI {os.path.basename(f)} =====\n{t}'
    if SPERRE.search(text): print('HALT: Auftrag enthält gesperrte Angaben'); return 1
    m = re.search(r'sk-or-v1-[A-Za-z0-9]+', open(KEY, encoding='utf-8', errors='replace').read())
    if not m: print('HALT: kein OpenRouter-Zugang gefunden'); return 1
    koerper = {'model': MODELL, 'messages': [{'role': 'user', 'content': [{'type': 'text', 'text': text}] + [{'type': 'image_url', 'image_url': {'url': 'data:image/jpeg;base64,' + base64.b64encode(open(f, 'rb').read()).decode()}} for f in bilder] if bilder else text}], 'provider': {'data_collection': 'deny' if PROJEKT else 'allow', 'allow_fallbacks': False}, 'usage': {'include': True}, 'reasoning': {'effort': os.environ.get('DENKEN', 'high')}}
    if os.environ.get('DATEN') == 'egal': koerper['provider'].pop('data_collection')      # nur für die harmlose Gegenprobe ohne Projektinhalt
    q = urllib.request.Request('https://openrouter.ai/api/v1/chat/completions', json.dumps(koerper).encode(), {'Authorization': 'Bearer ' + m[0], 'Content-Type': 'application/json'}); ab = time.time()
    ende = ab + float(os.environ.get('ZEIT', '900')); n = 0; j = None
    while j is None:      # geteilte Gratisleitung, höchstens zwei Versuche je Minute, denn auch Fehlversuche können aufs Tageslimit zählen: 429, 502 und 503 heißen „gleich noch einmal“; Tageslimit (free-models-per-day) heißt aufhören
        try:
            with urllib.request.urlopen(q, timeout=max(20., ende - time.time())) as r: j = json.loads(r.read().decode('utf-8').strip())
            if 'choices' not in j and re.search(r'429|502|503|overload|rate', json.dumps(j.get('error', {}))) and time.time() < ende - 30: j = None; n += 1; time.sleep(min(30, 8 * n)); continue
        except urllib.error.HTTPError as x:
            t = x.read().decode('utf-8', 'replace')[:900]
            if x.code in (429, 502, 503, 524) and 'per-day' not in t and time.time() < ende - 30: n += 1; time.sleep(min(30, 8 * n)); continue
            open(aus + '.log', 'w', encoding='utf-8').write(f'HTTP {x.code} nach {n} Wiederholungen {t}'); print(f'Fehler HTTP {x.code} nach {n} Wiederholungen: {t[:300]}'); return 4 if 'per-day' in t else 2
        except Exception as x: open(aus + '.log', 'w', encoding='utf-8').write(repr(x)); print('Fehler', repr(x)[:200]); return 2
    if 'choices' not in j: open(aus + '.log', 'w', encoding='utf-8').write(json.dumps(j)[:900]); print('Fehler', json.dumps(j)[:400]); return 2
    a = j['choices'][0]['message'].get('content') or ''; u = j.get('usage', {}); kosten = u.get('cost') or 0
    open(aus + '.md', 'w', encoding='utf-8').write(a); open(aus + '.log', 'w', encoding='utf-8').write(json.dumps({k: j.get(k) for k in ('model', 'provider', 'usage')}, ensure_ascii=False))
    print(f"{NAME} {thema} Ende {j['choices'][0].get('finish_reason')} ({n} Wiederholungen) nach {time.time() - ab:.0f} s, {len(a)} Zeichen, Anbieter {j.get('provider')}, Modell {j.get('model')}, Kosten {kosten} → {aus}.md")
    if kosten: open(W + 'schlange/PAUSE_OPENROUTER', 'w').write(str(kosten)); print('HALT: Es sind Kosten entstanden, OpenRouter ist gesperrt'); return 3
    return 0

if __name__ == '__main__':
    if os.path.exists(W + 'schlange/PAUSE_OPENROUTER'): print('HALT: OpenRouter ist gesperrt (PAUSE_OPENROUTER)'); sys.exit(1)
    sys.exit(main())
