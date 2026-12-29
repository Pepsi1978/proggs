# Zeigt die Alarme des Agentenmanagers („WACHT: …“) als Monitor-Anzeige in der Claude-Sitzung und startet ihn neu, falls er nicht lebt: python -u -X utf8 mithoeren.py
# Als Aufgabe des Werkzeugs „Monitor“ starten (timeout_ms 1800000). Der Monitor endet nach 30 Minuten von selbst, dann sofort neu starten. Alarme, die inzwischen kamen, zeigt er nach.
import json, os, subprocess, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from einstellungen import E, Z, hier

H = Z + 'claude_hoert.txt'; WA = Z + 'helferwacht_alarm.jsonl'; WL = Z + 'helferwacht_lebt.txt'; WG = Z + 'helferwacht_gelesen.txt'; wstart = 0


from wachhilfe import atomar, einmal

F=Z+'sprachauftraege/neu.jsonl'
G=Z+'sprachauftraege/gelesen.txt'
WO = {'editor': 'F9 im Editor', 'spiel': 'F9 im Spiel', 'seite': 'Internetseite', 'schalter': 'Schalter'}
FEST = {'zeit', 'satz', 'bild', 'name', 'quelle', 'auge_cm', 'blick', 'treffer_cm', 'abstand_m', 'ding', 'netz', 'teil', 'rechner', 'maus', 'maus_spur'}


def text(j):
    u = j.get('zeit', ''); u = f'{u[9:11]}:{u[11:13]}:{u[13:15]} Uhr' if len(u) >= 15 else u
    q = f'{WO.get(j.get("quelle"), "Meldung")}, {u}: „{" ".join(str(j.get("satz", "")).split())}“'
    d = []
    t = j.get('treffer_cm') or j.get('auge_cm')
    if j.get('ding') and j['ding'] != 'nichts':
        d.append(j['ding'])
    if t and any(t):
        d.append(f'Ort {t[0]:.0f},{t[1]:.0f}')
    r = j.get('rechner') or {}
    if r:
        d.append(f'Grafikkarte {(r.get("karte_prozent") or 0):.0f} %, {(r.get("karte_grad") or 0):.0f} Grad, {(r.get("karte_watt") or 0):.0f} W, {(r.get("karte_mb") or 0) / 1024:.0f} GB')
        d.append(f'Prozessor {(r.get("prozessor_prozent") or 0):.0f} %, frei {(r.get("speicher_frei_gb") or 0):.0f} GB')
    for k, v in j.items():                                        # im Spiel: Bildrate, Grafik- und Spieleinstellungen, Uhrzeit, Wetter ...
        if k not in FEST and v not in (None, '', [], {}):
            d.append(f'{k}: ' + (', '.join(f'{a} {b}' for a, b in v.items()) if isinstance(v, dict) else str(v))[:400])
    return q + (' | ' + ' | '.join(d) if d else '')


def alarm(j):
    return f'WACHT: {j["art"]} | {j["name"]} ({j["helfer"]}) | {j["text"]}'[:700]

def lesen(quelle,zaehler,form):
    """Merke nur vollständige Zeilen. Bei beschädigtem Stand ist eine Wiederholung sicherer als Verlust."""
    try:
        with open(zaehler,encoding='utf-8-sig') as f: n=int(f.read().strip())
        if n<0: raise ValueError()
    except FileNotFoundError:
        n=0
    except ValueError:
        print(f'Mithören: {zaehler} unlesbar, wiederhole Meldungen',flush=True)
        n=0
    try:
        f=open(quelle,'rb')
    except FileNotFoundError:
        return
    with f:
        ident=os.fstat(f.fileno())
        stand=(ident.st_dev,ident.st_ino)
        alt=position.get(quelle)
        if alt and (alt[0]!=stand or alt[2]>ident.st_size):
            print(f'Mithören: {quelle} ersetzt oder verkürzt, lese ab Anfang',flush=True)
            atomar(zaehler,'0')
            n=0
            alt=None
        if alt and alt[:2]==(stand,n):
            f.seek(alt[2])
        else:
            for _ in range(n):
                if not f.readline().endswith(b'\n'):
                    f.seek(0); n=0
                    print(f'Mithören: {quelle} verkürzt, lese ab Anfang',flush=True)
                    atomar(zaehler,'0')
                    break
        position[quelle]=(stand,n,f.tell())
        for zeile in iter(f.readline,b''):
            if not zeile.endswith(b'\n'): break
            try:
                j=json.loads(zeile)
                ausgabe=form(j)
            except (TypeError,AttributeError,KeyError,ValueError,IndexError,OverflowError,RecursionError):
                ausgabe='Meldung nicht lesbar: '+zeile.decode('utf-8','replace')[:240]
            print(' '.join(ausgabe.split()),flush=True)
            n+=1
            atomar(zaehler,str(n))
            position[quelle]=(stand,n,f.tell())

position={}

def wacht():
    global wstart
    lesen(WA,WG,alarm)
    try:
        with open(WL, encoding='utf-8-sig') as f: lebt=time.time()-int(f.read().split()[0])
    except (OSError,ValueError,IndexError):
        lebt=1e9
    if not -5<=lebt<=240 and (not wstart or time.monotonic()-wstart>240):
        wstart=time.monotonic()
        try:
            r=subprocess.run([E['programme']['pwsh'], '-NoProfile', '-File', hier + 'helferwacht_start.ps1'], capture_output=True, creationflags=0x08000000, timeout=60)
            if r.returncode:
                print(f'WACHT: Start fehlgeschlagen (Code {r.returncode})',flush=True)
            else:
                print('WACHT: Start angefordert, Lebenszeichen steht aus',flush=True)
        except (OSError,subprocess.SubprocessError) as e:
            print(f'WACHT: Start fehlgeschlagen: {e}',flush=True)

def main():
    sperre=einmal(H)
    naechste=0
    naechster_puls=0
    puls_abstand=max(5, E['monitor'].get('takt_s', 1))
    while True:
        try:
            if E['monitor']['sprache']: lesen(F,G,lambda j: text(j)[:2400])
            jetzt_m=time.monotonic()
            if jetzt_m>=naechste:
                naechste=jetzt_m+E['monitor']['alarm_s']
                wacht()
            if jetzt_m>=naechster_puls:
                atomar(H,str(int(time.time())))
                naechster_puls=jetzt_m+puls_abstand
        except OSError as e:
            print('Mithören gestört: '+str(e)[:160],flush=True)
            time.sleep(5)
        time.sleep(E['monitor']['takt_s'])

if __name__=='__main__':
    main()
