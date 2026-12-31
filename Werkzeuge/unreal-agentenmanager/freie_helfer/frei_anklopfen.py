# frei_anklopfen.py (Vorgabe [286], 31.12.2026): klopft regelmäßig bei kostenlosen NVIDIA-Modellen an, die gelistet sind, aber nicht antworten. Antwortet eines, läuft sofort der Eignungstest, und die Leitung bekommt einen Alarm.
#   python -X utf8 frei_anklopfen.py          dauernd (alle 20 min) · einmal   eine Runde. Läuft als Faden in frei_schlange.py mit
import json, os, subprocess, sys, time; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import frei_ruf
from concurrent.futures import ThreadPoolExecutor
M = ['z-ai/glm-5.3-flash', 'moonshotai/kimi-k3.1-pro', 'stepfun-ai/step-5-preview', 'minimaxai/minimax-m3.1-flash', 'nvidia/nemotron-3.5-bolt-e4b']; Z = os.environ.get('FREI_ZWISCHEN', os.environ.get('FREI_PROJEKT', '.') + '/Zwischenspeicher').rstrip('/') + '/'; O = os.environ.get('FREI_ORDNER', 'D:/freie_helfer').rstrip('/') + '/schlange/'; S = O + 'anklopfen.json'; L = O + 'anklopfen.txt'
def lese(): return json.load(open(S, encoding='utf-8')) if os.path.exists(S) else {}
def runde():
    d = lese(); offen = [m for m in M if not d.get(m)]
    def f(m): a = frei_ruf.ruf('nv', m, 'Rechne 17 mal 23 und antworte nur mit der Zahl.', 560, 3000); return m, a
    with ThreadPoolExecutor(5) as p:
        for m, (r, s, v) in p.map(f, offen):
            open(L, 'a', encoding='utf-8').write(f"{time.strftime('%d.%m. %H:%M')} {m}: {'ANTWORTET ' + r[:20] if r else 'stumm'} {s:.0f} s {v[:90]}\n")
            if r:
                d[m] = time.strftime('%d.%m.%Y %H:%M'); json.dump(d, open(S, 'w', encoding='utf-8'), indent=1)
                open(Z + 'helferwacht_alarm.jsonl', 'a', encoding='utf-8').write(json.dumps(dict(zeit=time.strftime('%d.%m. %H:%M:%S'), art='FREIES MODELL ANTWORTET', name=m, helfer='Anklopfen', text=f'{m} antwortet in {s:.0f} s, Eignungstest läuft jetzt (frei_eignung.py tafel), danach Platz in frei_schlange.py prüfen'), ensure_ascii=False) + '\n')
                subprocess.Popen([sys.executable, '-X', 'utf8', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'frei_eignung.py'), 'lauf', 'nv:' + m], stdout=open(O + 'anklopfen_test.txt', 'a', encoding='utf-8'), stderr=subprocess.STDOUT, env={**os.environ, 'GLEICH': '3'}, creationflags=0x08000000)
    return len(offen)
if __name__ == '__main__':
    if sys.argv[1:] == ['einmal']: runde(); print(open(L, encoding='utf-8').read()[-600:]); sys.exit()
    while any(not lese().get(m) for m in M): runde(); time.sleep(1200)
