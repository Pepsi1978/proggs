# Rechnerüberwachung für den Agentenmanager. Wird von helferwacht.py jede Minute aufgerufen; einzeln: python -X utf8 rechnerwacht.py
# Misst Festplatten, Arbeitsspeicher, zugesagten Speicher, Prozessor, Grafikkarte, Editor; schreibt RECHNERSTAND.md und die Zeitreihe rechnerwacht.csv.
# Befunde (gehen als „WACHT: …“ an die Hauptsitzung):
#   PLATTE VOLL      unter der Grenze oder beim jetzigen Zuwachs in weniger als 24 h voll      SPEICHER KNAPP  unter der Grenze aus einstellungen.json
#   ENGPASS          viele Läufe warten, obwohl Prozessor und Karte Luft haben (nennt die Ursache)      KARTE LEER   Blender zeichnet auf dem Prozessor, obwohl die Karte frei ist
#   KARTE HEISS      über 83 Grad      NEUSTART STEHT AN  Windows wartet auf einen Neustart (Update)
# Ändert und beendet nie etwas.
import csv, ctypes, os, shutil, subprocess, time, winreg
from einstellungen import E, PROTOKOLLE, Z, hier
CSV = Z + 'rechnerwacht.csv'; AUS = PROTOKOLLE + 'RECHNERSTAND.md'; EDITOR = E['unreal']['editor_prozess'].lower(); RG = E['rechnerwacht']
GRENZE = {k: v['grenze_gb'] for k, v in E['platten'].items()}; WOZU = {k: v.get('wozu', '') for k, v in E['platten'].items()}      # GB, darunter Alarm


class M(ctypes.Structure):
    _fields_ = [('l', ctypes.c_ulong), ('p', ctypes.c_ulong)] + [(n, ctypes.c_ulonglong) for n in 'abcdefg']


def karte():
    try:
        q = subprocess.run(['nvidia-smi', '--query-gpu=utilization.gpu,memory.used,memory.total,temperature.gpu,power.draw', '--format=csv,noheader,nounits'], capture_output=True, text=True, timeout=10, creationflags=0x08000000).stdout.split(',')
        return [float(x) for x in q]
    except Exception:
        return [0, 0, 0, 0, 0]


def last():
    k = ctypes.WinDLL('kernel32'); import ctypes.wintypes as w
    def z():
        a = [w.FILETIME() for _ in range(3)]; k.GetSystemTimes(*[ctypes.byref(q) for q in a]); return [q.dwHighDateTime * 2**32 + q.dwLowDateTime for q in a]
    a = z(); time.sleep(2); b = z(); d = [y - x for x, y in zip(a, b)]; g = d[1] + d[2]
    return 100 * (1 - d[0] / g) if g else 0


def neustart():
    """Wartet Windows auf einen Neustart (Update)? Den löst nur der Nutzer selbst aus."""
    for k in (r'SOFTWARE\Microsoft\Windows\CurrentVersion\WindowsUpdate\Auto Update\RebootRequired', r'SOFTWARE\Microsoft\Windows\CurrentVersion\Component Based Servicing\RebootPending'):
        try:
            winreg.CloseKey(winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, k)); return True
        except OSError:
            pass
    return False


def messen():
    m = M(); m.l = ctypes.sizeof(M); ctypes.WinDLL('kernel32').GlobalMemoryStatusEx(ctypes.byref(m)); g = karte(); u = {}
    for l in GRENZE:
        try:
            q = shutil.disk_usage(l + ':/'); u[l] = (q.free / 2**30, q.total / 2**30)
        except OSError:
            pass
    return dict(t=time.time(), ram=m.b / 2**30, ram_ges=m.a / 2**30, zusage=100 * (1 - m.d / m.c), cpu=last(), gpu=g[0], vram=g[1] / 1024, vram_ges=g[2] / 1024, grad=g[3], watt=g[4], platten=u)


def runde(warten=0, prozesse=None):
    """-> Liste (Art, Kürzel, Text). prozesse: {pid: {name, cpu, bef}} aus helferwacht"""
    e = messen(); neu = not os.path.exists(CSV); B = []
    with open(CSV, 'a', encoding='utf-8', newline='') as f:
        if neu:
            f.write('zeit;cpu;ram_frei;zusage;gpu;vram;grad;watt;warten;' + ';'.join(GRENZE) + '\n')
        f.write(';'.join([time.strftime('%Y-%m-%d %H:%M:%S')] + [f'{e[k]:.1f}' for k in ('cpu', 'ram', 'zusage', 'gpu', 'vram', 'grad', 'watt')] + [str(warten)] + [f'{e["platten"].get(l, (0, 0))[0]:.1f}' for l in GRENZE]) + '\n')
    L = list(csv.DictReader(open(CSV, encoding='utf-8'), delimiter=';'))[-1500:]; jetzt = time.time()
    def zeit(q): return time.mktime(time.strptime(q['zeit'], '%Y-%m-%d %H:%M:%S'))
    k15 = [q for q in L if jetzt - zeit(q) < 900]; tag = [q for q in L if jetzt - zeit(q) < 6 * 3600]; mittel = lambda n: sum(float(q[n]) for q in k15) / max(1, len(k15)); pl = []
    for l, (frei, ges) in e['platten'].items():
        rate = 0
        if len(tag) > 20 and float(tag[0][l]):
            h = (jetzt - zeit(tag[0])) / 3600; rate = (float(tag[0][l]) - frei) / h if h > .5 else 0                      # GB je Stunde Zuwachs
        rest = frei / rate if rate > RG['zuwachs_gb_h'] else 1e9; pl.append((l, frei, ges, rate, rest))
        if frei < GRENZE[l] or rest < 24 and frei < 3 * GRENZE[l]:
            B.append(('PLATTE VOLL', 'platte_' + l, f'{l}: nur noch {frei:.0f} GB frei' + (f', beim jetzigen Zuwachs in {rest:.0f} h voll' if rest < 100 else '') + f' ({WOZU[l]})'))
    if e['ram'] < RG['speicher_frei_gb'] or e['zusage'] > RG['zusage_prozent']:
        B.append(('SPEICHER KNAPP', 'speicher', f'{e["ram"]:.0f} GB frei, {e["zusage"]:.0f} % zugesagt'))
    ns = neustart()
    if ns:
        B.append(('NEUSTART STEHT AN', 'neustart', 'Windows wartet auf einen Neustart: alles sichern, dem Nutzer sofort Bescheid geben, damit er ihn selbst auslöst; nie selbst neu starten'))
    if e['grad'] > RG['karte_grad']:
        B.append(('KARTE HEISS', 'heiss', f'{e["grad"]:.0f} Grad bei {e["watt"]:.0f} W'))
    ed = [q for q in (prozesse or {}).values() if q['name'] == EDITOR]; bl = [q for q in (prozesse or {}).values() if q['name'] == 'blender.exe']
    if len(k15) > 10 and warten > 5 and mittel('cpu') < 45 and mittel('warten') > 5:
        B.append(('ENGPASS', 'engpass', f'{warten} Läufe warten, Prozessor nur {mittel("cpu"):.0f} %, frei {mittel("ram_frei"):.0f} GB: ' + ('Arbeitsspeicher bremst' + (', der Editor läuft (große Karte schließen, wenn er nicht gebraucht wird)' if ed else '') if mittel('ram_frei') < 40 else 'Rechenbremse vergibt zu wenige Plätze, siehe wer_rechnet.ps1')))
    if len(k15) > 10 and bl and mittel('gpu') < 25 and e['vram_ges'] - e['vram'] > 9 and not os.path.isdir(hier + 'blender_skripte'):
        B.append(('KARTE LEER', 'leer', f'{len(bl)} Blender-Läufe zeichnen auf dem Prozessor, Karte {mittel("gpu"):.0f} %, {e["vram_ges"] - e["vram"]:.0f} GB frei'))
    T = [f'# RECHNERSTAND (von selbst geschrieben, {time.strftime("%d.%m.%Y, %H:%M:%S")} Uhr)', 'Erzeugt jede Minute von rechnerwacht.py (über den Agentenmanager). Gehört zu JEDER Übergabe. Verlauf: rechnerwacht.csv', '',
         f'- Prozessor {e["cpu"]:.0f} % (15 min: {mittel("cpu"):.0f} %) · Arbeitsspeicher frei {e["ram"]:.0f} von {e["ram_ges"]:.0f} GB · zugesagt {e["zusage"]:.0f} %',
         f'- Grafikkarte {e["gpu"]:.0f} % (15 min: {mittel("gpu"):.0f} %) · {e["vram"]:.0f} von {e["vram_ges"]:.0f} GB · {e["grad"]:.0f} Grad · {e["watt"]:.0f} W',
         f'- Rechenschlange {warten} · Unreal-Editor {"läuft" if ed else "aus"} · Blender-Läufe {len(bl)} · Windows-Neustart {"STEHT AN" if ns else "steht nicht an"} · Leihe der Karte für Blender {"an" if os.path.isdir(hier + "blender_skripte") and not os.path.exists(Z + "KARTE_AUS") else "AUS"}', '',
         '| Platte | frei | Grenze | Zuwachs je Stunde | wofür |', '|---|---|---|---|---|'] + [f'| {l}: | {f:.0f} von {g:.0f} GB | {GRENZE[l]} | {r:+.1f} GB | {WOZU[l]} |' for l, f, g, r, _ in pl] + ['', '## Befunde'] + ([f'- **{b[0]}** {b[2]}' for b in B] or ['- keine'])
    x = AUS + '.neu'; open(x, 'w', encoding='utf-8', newline='\n').write('\n'.join(T) + '\n')
    for _ in range(5):
        try:
            os.replace(x, AUS); break
        except OSError:
            time.sleep(.3)
    return B


if __name__ == '__main__':
    print(runde()); print(open(AUS, encoding='utf-8').read())
