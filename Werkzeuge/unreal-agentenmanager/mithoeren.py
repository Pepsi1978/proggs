# Zeigt die Alarme des Agentenmanagers („WACHT: …“) als Monitor-Anzeige in der Claude-Sitzung und startet ihn neu, falls er nicht lebt: python -u -X utf8 mithoeren.py
# Als Aufgabe des Werkzeugs „Monitor“ starten (timeout_ms 1800000). Der Monitor endet nach 30 Minuten von selbst, dann sofort neu starten. Alarme, die inzwischen kamen, zeigt er nach.
import json, os, subprocess, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from einstellungen import E, Z, hier

H = Z + 'claude_hoert.txt'; WA = Z + 'helferwacht_alarm.jsonl'; WL = Z + 'helferwacht_lebt.txt'; WG = Z + 'helferwacht_gelesen.txt'; wz = 0; wstart = 0


def wacht():
    """Alarme des Agentenmanagers zeigen; lebt er länger als 4 Minuten nicht, neu starten."""
    global wstart
    try:
        lebt = time.time() - int(open(WL).read().split()[0])
    except (OSError, ValueError, IndexError):
        lebt = 1e9
    if lebt > 240 and time.time() - wstart > 240:
        wstart = time.time()
        subprocess.run([E['programme']['pwsh'], '-NoProfile', '-File', hier + 'helferwacht_start.ps1'], capture_output=True, creationflags=0x08000000, timeout=60)
        if lebt < 1e8:
            print(f'WACHT: Agentenmanager stand seit {lebt / 60:.0f} min, neu gestartet', flush=True)
    if os.path.exists(WA):
        L = open(WA, encoding='utf-8', errors='replace').read().split('\n')[:-1]; n = int(open(WG).read().strip() or 0) if os.path.exists(WG) else 0
        for q in L[n:]:
            try:
                j = json.loads(q); print(f'WACHT: {j["art"]} | {j["name"]} ({j["helfer"]}) | {j["text"]}'[:700], flush=True)
            except (ValueError, KeyError):
                pass
        if len(L) != n:
            open(WG, 'w').write(str(len(L)))


while True:
    try:
        open(H, 'w').write(str(int(time.time()))); wacht()
    except (OSError, ValueError, subprocess.SubprocessError) as e:
        print('Mithören gestört: ' + str(e)[:160], flush=True)
    time.sleep(10)
