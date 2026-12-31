# frei_ruf.py (Vorgabe [278]): ein Aufruf an ein kostenloses Modell bei OpenRouter (nur „:free“, Kosten müssen 0 sein) oder NVIDIA (build.nvidia.com, Testzugang). Schlüssel nur zur Laufzeit, nie in Ausgaben.
import json, os, re, time, urllib.request, urllib.error
def schluessel(w):
    if w == 'or': return re.search(r'sk-or-v1-[A-Za-z0-9]{20,}', open(os.path.expanduser('~/SK/ClaudeCodeOpenRouter/openrouter.key'), encoding='utf-8').read())[0]      # die Datei hat Kommentarzeilen
    return re.search(r'^\s*NVIDIA_API_KEY\s*=\s*(.+)$', open(os.path.expanduser('~/SK/NvidiaDev/.env'), encoding='utf-8').read(), re.M)[1].strip().strip('"\'')
URL = {'or': 'https://openrouter.ai/api/v1/', 'nv': 'https://integrate.api.nvidia.com/v1/'}
def hole(w, pfad): return json.load(urllib.request.urlopen(urllib.request.Request(URL[w] + pfad, headers={'Authorization': 'Bearer ' + schluessel(w)} if w == 'nv' else {}), timeout=30))
def ruf(w, modell, text, zeit=120, mehr=4000, sperre_daten=False, extra=None):
    """(Antwort, Sekunden, Vermerk); Vermerk leer = gut"""
    if w == 'or': assert modell.endswith(':free'), 'nur kostenlose Modelle'
    import frei_filter
    if (x := frei_filter.pruefe(text)): return '', 0., 'NICHT GESENDET, enthält: ' + ', '.join(x)      # Vorgabe [281]
    k = dict(model=modell, messages=[dict(role='user', content=text)], max_tokens=mehr, temperature=.2, **(extra or {}))
    if w == 'or': k['usage'] = dict(include=True); k.update(provider=dict(data_collection='deny') if sperre_daten else {})
    ab = time.time(); k['stream'] = True; r = ''; denk = 0; kosten = 0.; fehler = ''      # fortlaufend empfangen: NVIDIA denkt oft minutenlang, am Stück bricht die Leitung ab
    if w == 'or': k['stream_options'] = dict(include_usage=True)
    try:
        with urllib.request.urlopen(urllib.request.Request(URL[w] + 'chat/completions', json.dumps(k).encode(), {'Authorization': 'Bearer ' + schluessel(w), 'Content-Type': 'application/json', 'Accept': 'text/event-stream'}), timeout=min(zeit, 580)) as h:
            for z in h:
                z = z.decode('utf-8', 'replace').strip()
                if time.time() - ab > zeit: fehler = f'nach {zeit} s abgebrochen ({denk} Zeichen gedacht)'; break
                if not z.startswith('data:') or z[5:].strip() == '[DONE]': continue
                d = json.loads(z[5:])
                if d.get('error'): fehler = str(d['error'])[:160]; break
                kosten = max(kosten, float((d.get('usage') or {}).get('cost') or 0))
                for c in d.get('choices') or []:
                    m = c.get('delta') or {}; r += m.get('content') or ''; denk += len(m.get('reasoning_content') or m.get('reasoning') or '')
    except urllib.error.HTTPError as e: return '', time.time() - ab, f'HTTP {e.code} ' + re.sub(r'(sk-|nvapi-)\S+', '…', e.read(300).decode('utf-8', 'replace'))[:160]
    except Exception as e: return '', time.time() - ab, type(e).__name__ + (' ' + str(e)[:60] if isinstance(e, (TimeoutError, OSError)) else '')      # nie den Text anderer Fehler zeigen: er kann den Schlüssel enthalten
    if kosten > 0: return '', time.time() - ab, 'KOSTEN NICHT NULL'
    return r.strip() if not fehler else '', time.time() - ab, fehler or ('' if r.strip() else f'leer ({denk} Zeichen gedacht)')
