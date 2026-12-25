"""Hörprobe (130 s) aus den fertigen Klängen mischen, ohne Spiel-Engine.  python hoerprobe.py [--klaenge ORDNER] [--ziel hoerprobe.wav]
Gemischt wird mit derselben Klangregie, die auch das Spiel benutzt (klangprofile.py), mit Böen aus ../wettermodell.py: Tag, Regen, Zelt, Gewittersturm, Tropfen danach, Feuer, Paddel.
Braucht alle Klänge aus klaenge_rechnen.py. ABLAUF und SETZE für die eigene Szene ändern."""
import sys, math, pathlib, wave, random, argparse
import numpy as np
from scipy import signal as sg
sys.path[:0] = [str(pathlib.Path(__file__).resolve().parent), str(pathlib.Path(__file__).resolve().parent.parent)]
import klangprofile as kp, wettermodell as wm
from klaenge_pruefen import SR, lies, lautheit, spitze
from klaenge_rechnen import begrenze
DT = .05
# Zeit s, Wetterlage, Wind m/s, Böe m/s, Regen mm/h, Nässe der Kronen, im Zelt
ABLAUF = ((0, 'heiter', 2.6, 4.5, 0, 0, 0), (26, 'heiter', 3.2, 6, 0, 0, 0), (33, 'landregen', 4.5, 8, 3, 0, 0), (42, 'landregen', 4.5, 8, 6, .8, 0), (43, 'landregen', 4.5, 8, 7, 1, 1), (53, 'landregen', 5, 9, 9, 1, 1),
          (54, 'gewittersturm', 8, 14, 14, 1, 0), (64, 'gewittersturm', 17, 26, 20, 1, 0), (84, 'gewittersturm', 19, 31, 9, 1, 0), (92, 'sturm', 12, 18, .5, 1, 0), (99, 'nach_regen', 1.6, 3, 0, 1, 0), (128, 'nach_regen', .9, 2, 0, .8, 0))
# Handgesetzte Ereignisse: Zeit, Kategorie, Lautstärke, Richtung -1..1
def gang(t0, art, n, takt=.56, laut=.9): return [(t0 + i * takt * random.Random(i).uniform(.96, 1.04), 'Schritt_' + art, laut, .12 * (-1) ** i) for i in range(n)]
SETZE = gang(4, 'Nadeln', 6) + gang(7.5, 'Moos', 5) + gang(10.4, 'Granit', 7) + [(15.5, 'Einzel_Platsch_Klein', .5, .6), (18, 'Ruf_Muecke', .35, -.5), (23, 'Einzel_Donner_Fern', .5, 0), (31, 'Einzel_Donner_Mittel', .6, 0)] + gang(35, 'Waldboden', 7, .42) + gang(38, 'Gras', 6, .42) \
    + [(56, 'Einzel_Donner_Mittel', .9, 0), (66, 'Einzel_Gischt', .8, .5), (70, 'Einzel_Donner_Nah', 1.5, 0), (74, 'Einzel_Gischt_Gross', .9, .4), (77.5, 'Einzel_Ast_Gross', .9, -.6), (82, 'Einzel_Gischt_Gross', .8, .7), (60, 'Einzel_Ast', .8, -.4), (91, 'Einzel_Donner_Fern', .6, 0)] \
    + gang(101, 'NasserFels', 6) + gang(104.6, 'Schotter', 5) + gang(107.6, 'Holz', 5) + gang(110.6, 'Wasser', 4, .75) + [(115, 'Einzel_Paddel', .9, .35), (117.2, 'Einzel_Paddel', .9, -.35), (119.4, 'Einzel_Paddel', .9, .35), (121.6, 'Einzel_Paddel', .9, -.35)]


def wert(t):
    for a, b in zip(ABLAUF, ABLAUF[1:]):
        if t <= b[0]: u = (t - a[0]) / (b[0] - a[0]); return (a[1] if u < .5 else b[1],) + tuple(x + (y - x) * u for x, y in zip(a[2:6], b[2:6])) + (a[6],)
    return ABLAUF[-1][1:]


def hoerprobe(ordner, ziel):
    kp.klaenge_ordner(ordner); QUELLE = pathlib.Path(ordner); V = kp.dateien(); dauer = ABLAUF[-1][0] + 2; n = int(dauer * SR); aus = np.zeros((2, n + 30 * SR)); r = random.Random(11); regie = kp.Klangregie(5); m = int(dauer / DT); G = {}; ereig = list(SETZE); tief = np.zeros(m)
    for i in range(m):
        t = i * DT; name, U, B, R, kr, zelt = wert(t); w = dict(kp.lage(name), wind=U, regen=R); l = dict(wind_mittel=U, sigma=max(.2, (B - U) / 3), wind_richtung=250, boe=B, regen_mmh=R, stunde=14, kronen_naesse=kr, tabelle=dict(w, zustand=name)); l.update(wm.boen(3, 500 + t, l))
        laut, e, p = regie.tick(l, DT, dt_spiel=DT * 60, zelt=bool(zelt), name=name); tief[i] = p['tiefpass']
        for k, g in laut.items():
            if g > 0: G.setdefault(k, np.zeros(m))[i] = g
        ereig += [(t, k, s * min(1, (6 / max(d, 1)) ** .6) * (.4 if zelt else 1), r.uniform(-.8, .8)) for k, s, d in e if not k.startswith('Einzel_Gischt')]
    for t, a, b in ((112, 'Feuer_Gross', 130),): G[a] = np.interp(np.arange(m) * DT, (t, t + 4, b), (0, .5, .5))
    x = np.arange(n) / SR / DT
    for k, g in G.items():
        d, _ = lies(QUELLE / V[kp.SCHICHTDATEI.get(k, k)]['kategorie'] / f'{kp.SCHICHTDATEI.get(k, k)}.wav'); L = d.shape[1]; i = (np.arange(n) + int(r.random() * L)) % L; y = d[:, i] * np.interp(x, np.arange(m), g)
        if len(d) == 1: p = (r.uniform(-.6, .6) + 1) * math.pi / 4; y = np.vstack([y * math.cos(p), y * math.sin(p)]) * (1 if k.startswith(('Zelt', 'Regen_Zelt', 'Feuer')) else .8)
        aus[:, :n] += y
    zuletzt = {}
    for t, k, g, p in sorted(ereig):
        q = [f for f, e in V.items() if e['kategorie'] == k and f != zuletzt.get(k)]; f = r.choice(q); zuletzt[k] = f; d, _ = lies(QUELLE / k / f'{f}.wav'); h = 1 / r.uniform(.96, 1.04); d = sg.resample_poly(d, int(h * 100), 100, axis=1)
        w = (p + 1) * math.pi / 4; d = np.vstack([d[0] * math.cos(w), d[0] * math.sin(w)]) * 1.2 if len(d) == 1 else d; a = int(t * SR); e = min(aus.shape[1], a + d.shape[1]); aus[:, a:e] += d[:, :e - a] * g
    aus = aus[:, :n]; ein = np.minimum(1, np.minimum(np.arange(n) / (1.5 * SR), (n - np.arange(n)) / (4 * SR))); aus *= ein; aus *= 10 ** ((-19 - lautheit(aus)[0]) / 20)
    aus = begrenze(aus, 10 ** (-1.4 / 20), False)
    aus *= min(1, 10 ** (-1 / 20) / 10 ** (spitze(aus) / 20))
    with wave.open(str(ziel), 'wb') as f: f.setnchannels(2); f.setsampwidth(2); f.setframerate(SR); f.writeframes((np.clip(aus, -1, 1) * 32767).round().astype('<i2').T.tobytes())
    print(f'Hörprobe {n / SR:.0f} s, {lautheit(aus)[0]:.1f} LUFS, Spitze {spitze(aus):.1f} dB, {len(G)} Schichten, {len(ereig)} Ereignisse'); return ereig


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); o = argparse.ArgumentParser(description='Hörprobe mischen'); o.add_argument('--klaenge', default='./klaenge'); o.add_argument('--ziel', default='./hoerprobe.wav'); o = o.parse_args(); hoerprobe(o.klaenge, o.ziel)
