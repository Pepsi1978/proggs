"""Klänge messen und als Bild ansehen, ohne sie abzuspielen.
   python klaenge_pruefen.py [--ordner ORDNER] messen [Muster] | bild <ziel.png> <datei.wav> [...] | tafel <ziel.png> <Muster> | uebersicht      (Vorgabe für ORDNER: ./klaenge)
Misst: Lautheit (ITU-R BS.1770-4, K-Filter mit Gatter), Spitze mit vierfacher Überabtastung, Spektralschwerpunkt, 1/3-Oktav-Spitze, Störtöne, Schleifennaht.
Vergleicht den Median des Spektrums mit dem Bereich, den die Physik erwarten lässt (SOLL). uebersicht schreibt ORDNER/uebersicht.md. Braucht numpy, scipy, Pillow."""
import sys, re, wave, glob, pathlib, json, argparse
from concurrent.futures import ProcessPoolExecutor
import numpy as np
from scipy import signal as sg
from PIL import Image, ImageDraw, ImageFont
SR = 48000
K1 = ([1.53512485958697, -2.69169618940638, 1.19839281085285], [1.0, -1.69065929318241, 0.73248077421585])       # Hochtonanhebung
K2 = ([1.0, -2.0, 1.0], [1.0, -1.99004745483398, 0.99007225036621])                                                # Hochpass


def lies(p):
    with wave.open(str(p), 'rb') as w:
        n, kan, b, r = w.getnframes(), w.getnchannels(), w.getsampwidth(), w.getframerate(); d = w.readframes(n)
    if b == 2: x = np.frombuffer(d, '<i2') / 32768.0
    else:
        q = np.frombuffer(d, 'u1').reshape(-1, 3).astype('int32'); v = q[:, 0] | (q[:, 1] << 8) | (q[:, 2] << 16); x = np.where(v >= 1 << 23, v - (1 << 24), v) / 8388608.0
    return x.reshape(-1, kan).T, r


def k_filter(x): return sg.lfilter(*K2, sg.lfilter(*K1, x, axis=-1), axis=-1)


def lautheit(x, schleife=False):
    """BS.1770-4: 400-ms-Blöcke, 75 % Überlappung, Gatter -70 LUFS und -10 LU. Kurze Klänge: lautester 400-ms-Block. -> (integriert, lautester Block)"""
    x = np.atleast_2d(x); v = np.concatenate([x[:, -SR:], x], 1)[:, :] if schleife and x.shape[1] > SR else np.pad(x, ((0, 0), (SR, 0)))
    y = k_filter(v)[:, SR:]; n = int(.4 * SR)
    if y.shape[1] < n: y = np.pad(y, ((0, 0), (0, n - y.shape[1])))
    c = np.concatenate([np.zeros((y.shape[0], 1)), np.cumsum(y * y, 1)], 1); a = np.arange(0, y.shape[1] - n + 1, n // 4)
    z = ((c[:, a + n] - c[:, a]) / n).sum(0) + 1e-15; L = -.691 + 10 * np.log10(z); g = z[L > -70]
    if not len(g): return -99.0, float(L.max())
    g2 = g[-.691 + 10 * np.log10(g) > -.691 + 10 * np.log10(g.mean()) - 10]
    return float(-.691 + 10 * np.log10(g2.mean())), float(L.max())


def spitze(x): return float(20 * np.log10(max(1e-9, max(np.abs(sg.resample_poly(z, 4, 1)).max() for z in np.atleast_2d(x)))))


def psd(x, n=8192):
    x = np.atleast_2d(x); f, p = sg.welch(x, SR, nperseg=min(n, x.shape[1]), axis=-1); return f, p.mean(0)


def schwerpunkt(f, p, lo=40):                    # Schwerpunkt des Leistungsspektrums und Median (halbe Energie darunter)
    m = f >= lo; c = np.cumsum(p[m]); return float((f[m] * p[m]).sum() / c[-1]), float(f[m][np.searchsorted(c, c[-1] / 2)])


def terzen(f, p):
    fm = 1000 * 2 ** (np.arange(-16, 14) / 3); return fm, np.array([p[(f >= a / 2 ** (1 / 6)) & (f < a * 2 ** (1 / 6))].sum() + 1e-20 for a in fm])


def stoerton(x, lo=150, hi=16000):
    """Höchste schmale Linie über der geglätteten Umgebung in dB (über 9 dB: hörbarer Ton)."""
    f, p = psd(x, 16384); d = 10 * np.log10(p + 1e-20); u = sg.medfilt(d, 61); m = (f > lo) & (f < hi) & (d > d.max() - 60)
    if not m.any(): return 0.0, 0.0
    i = np.argmax(np.where(m, d - u, -99)); return float((d - u)[i]), float(f[i])


def naht(x, dauer=.05):
    """Vergleicht den Übergang Ende->Anfang mit gewöhnlichen Stellen: Rang des Abtastsprungs unter allen Schritten der Datei und Rang des Pegelsprungs unter 400 Stellen (1 = auffälligste Stelle)."""
    x = np.atleast_2d(x); n = x.shape[1]; w = int(dauer * SR); r = np.random.default_rng(1).integers(w, n - w, 400)
    sprung = (np.abs(np.diff(x, axis=1)).max(0) < np.abs(x[:, 0] - x[:, -1]).max()).mean()
    y = np.concatenate([x[:, -w:], x[:, :w]], 1); e = lambda z: np.log10((z[:, :w] ** 2).mean() + 1e-12) - np.log10((z[:, w:] ** 2).mean() + 1e-12)
    v = abs(e(y)); alle = np.array([abs(e(x[:, i - w:i + w])) for i in r]); return float(sprung), float((alle < v).mean())


def schleifig(p): return any(q in str(p).replace(chr(92), '/').split('/')[-2] for q in ('Schleife', 'Bett_'))


def messwerte(p):
    x, r = lies(p); assert r == SR, p
    f, q = psd(x); c, med = schwerpunkt(f, q); fm, t = terzen(f, q); L, Lm = lautheit(x, schleifig(p)); st, sf = stoerton(x)
    a = dict(datei=pathlib.Path(p).stem, sekunden=round(x.shape[1] / SR, 2), kanaele=x.shape[0], lufs=round(L, 1), lufs_max=round(Lm, 1), spitze=round(spitze(x), 1), schwerpunkt=round(c), median=round(med),
             terz=round(float(fm[np.argmax(t)])), kurtosis=round(float(((x - x.mean()) ** 4).mean() / (x.var() ** 2 + 1e-20)), 1), ton_db=round(st, 1), ton_hz=round(sf), gleich=float(abs(x.mean())))
    if schleifig(p): s, g = naht(x); a.update(sprung=round(s, 4), nahtrang=round(g, 2))
    return a


FARBEN = np.array([(0, 0, 0), (20, 11, 52), (80, 18, 123), (150, 44, 128), (222, 73, 104), (252, 146, 88), (252, 230, 150), (255, 255, 235)], float)


def spektrogramm(x, titel='', breite=1100, hoehe=330, fmin=40, fmax=20000, spanne=75):
    """Bild: oben Wellenform, darunter Spektrogramm mit logarithmischer Frequenzachse."""
    x = np.atleast_2d(x).mean(0); n = len(x); W = 2048 if n > 3 * SR else 1024; W0 = W
    hop = max(16, n // breite); f, t, Z = sg.stft(np.pad(x, (0, W)), SR, nperseg=W, noverlap=W - min(hop, W - 1) if hop < W else 0, nfft=8192, boundary=None) if hop < W else (None, None, None)
    if Z is None:
        a = np.arange(0, n - W, hop); F = np.stack([x[i:i + W] for i in a]) * np.hanning(W); Z = np.fft.rfft(F, 8192).T; f = np.fft.rfftfreq(8192, 1 / SR)
    P = np.abs(Z) ** 2; y = np.geomspace(fmax, fmin, hoehe - 60); B = np.empty((len(y), P.shape[1]))
    for i, q in enumerate(y):
        lo, hi = q / 1.012, q * 1.012; a, b = np.searchsorted(f, (lo, hi)); B[i] = P[max(a - 1, 0):max(b, a + 1)].mean(0) * q      # mal f: rosa Rauschen erscheint gleichmäßig
    D = 10 * np.log10(B + 1e-18); D = np.clip((D - D.max() + spanne) / spanne, 0, 1); i = np.linspace(0, P.shape[1] - 1, breite).astype(int); D = D[:, i] * (len(FARBEN) - 1.001)
    k = D.astype(int); c = FARBEN[k] + (FARBEN[k + 1] - FARBEN[k]) * (D - k)[..., None]
    b = Image.new('RGB', (breite, hoehe), (12, 12, 16)); b.paste(Image.fromarray(c.astype('u1')), (0, 60)); d = ImageDraw.Draw(b)
    g = np.array_split(x, breite); m = np.abs(x).max() + 1e-9
    for j, s in enumerate(g): d.line((j, 39 - 19 * s.max() / m, j, 39 - 19 * s.min() / m), fill=(110, 200, 255)) if len(s) else None
    s = schrift(13); d.text((4, 1), titel, font=s, fill='white')
    for q in (100, 300, 1000, 3000, 10000):
        yy = 60 + int((hoehe - 60) * np.log(fmax / q) / np.log(fmax / fmin)); d.line((0, yy, 8, yy), fill='white'); d.text((10, yy - 9), f'{q} Hz', font=s, fill=(255, 255, 255))
    sek = n / SR; st = next(v for v in (.05, .1, .2, .5, 1, 2, 5, 10, 20, 60) if sek / v <= 12)
    for j in range(1, int(sek / st) + 1): xx = int(j * st / sek * breite); d.line((xx, hoehe - 6, xx, hoehe), fill='white'); d.text((xx - 14, hoehe - 22), f'{j * st:g} s', font=s, fill='white')
    return b


def schrift(g):
    for n in ('segoeui.ttf', 'DejaVuSans.ttf', 'Arial.ttf'):
        try: return ImageFont.truetype(n, g)
        except OSError: pass
    return ImageFont.load_default()


def tafel(ziel, bilder, spalten=1):
    w, h = bilder[0].size; z = -(-len(bilder) // spalten); b = Image.new('RGB', (w * spalten + 4 * (spalten - 1), (h + 4) * z), (60, 60, 60))
    for i, x in enumerate(bilder): b.paste(x, ((i % spalten) * (w + 4), (i // spalten) * (h + 4)))
    b.save(ziel)


# Erwarteter Median des Spektrums in Hz (Hälfte der Energie darunter) und Begründung
SOLL = (('Kiefer_|Bett_Kiefern', None, 'Wirbelton an Nadeln: 0,2 x örtlicher Wind / 1,25 mm (Strouhal)'), ('Birke_', (2000, 5000), 'Blattrauschen liegt breit bei 2 bis 5 kHz und wandert kaum mit dem Wind'), ('Schilf_', (2000, 5000), 'Reibung trockener Halme, wie Laub'),
        ('Ohrwind_', (30, 300), 'Turbulenz am Ohr, fast alles unter 300 Hz'), ('Zelt_Flattern', (150, 1500), 'schlagendes Tuch, Grundton um 100 bis 300 Hz mit hellem Knall'), ('Fels_|Glucksen|Kleine_', (400, 2500), 'Blasen von 1,3 bis 8 mm: 3,26/r = 400 bis 2500 Hz (Minnaert)'),
        ('Brandung_', (400, 2000), 'brechende Welle: Rauschen 0,2 bis 5 kHz'), ('Ferne_Brandung', (150, 800), 'Luft und Wald nehmen die Höhen weg'), ('Regen_Wasser', (2000, 7000), 'Aufprall und Blasen, 1 bis 15 kHz'), ('Regen_Laub', (1000, 4000), 'gedämpfte Blattmembran'),
        ('Regen_Fels', (3000, 8000), 'harter Aufprall, Anstoßdauer = Durchmesser / Fallgeschwindigkeit'), ('Regen_Zelt', (200, 900), 'schwingende Zelthaut'), ('Nachtropfen|Tropfen_', (300, 3500), 'Moos dumpf, Blatt hell, Pfütze klingend'), ('Unterwasser', (40, 400), 'tiefe Anteile der Wellen'),
        ('Feuer_', (60, 3000), 'Vergleich mit echten Aufnahmen: 9 bis 16 Knackser je s, 4 bis 7 ms'), ('Donner_', (30, 220), 'Hauptenergie um 50 bis 200 Hz'), ('Muecke', (380, 720), 'Flügelschlag 380 bis 520 je s, Männchen bis 700'), ('Hummel|Fliege', (130, 900), 'Flügelschlag 130 bis 230 je s mit starken Obertönen'),
        ('Stammknarren_Duenn', (450, 2200), 'Eigentöne dünner Stämme'), ('Stammknarren_Dick', (200, 1200), 'Eigentöne dicker Stämme'), ('Zweig_', (2000, 8000), 'kurzer heller Bruch'), ('Ast_Bruch|Grosser_Ast', (200, 2500), 'je dicker, desto tiefer'), ('Gischt', (90, 1500), 'dumpfer Schlag, dann helles Prasseln'),
        ('Schritt_Granit', (400, 3000), 'harte Sohle auf Stein'), ('Schritt_NasserFels', (700, 4000), 'dazu Wasserfilm'), ('Schritt_Moos', (150, 1500), 'weich, kaum Höhen'), ('Schritt_Nadeln', (700, 5000), 'trockenes Knistern'), ('Schritt_Waldboden', (300, 1500), 'dumpf, krümelig'), ('Schritt_Gras', (2000, 6500), 'Streifen der Halme'),
        ('Schritt_Schotter', (1500, 5000), 'Stein gegen Stein: c/(2 pi a) bei 5 bis 20 mm Radius'), ('Schritt_Holz', (90, 600), 'schwingende Bohle'), ('Schritt_Wasser|Platsch|Schwimm|Auftauchen|Paddel', (200, 2500), 'Spritzer und Blasen'), ('Eintauchen', (80, 1200), 'großer Hohlraum'), ('Atemblasen', (150, 700), 'Blasen von 6 bis 18 mm Radius'))
WINDTEMPO = dict(Windstille=.9, Saeuseln=2.2, Brise=5, Stark=9.5, Sturm=17, Orkan=28)


def soll(name):
    for m, b, t in SOLL:
        if re.match('(' + m + ')', name):
            if b is None: f = .2 * WINDTEMPO[name.split('_')[-1]] * .62 / .00125; b = (max(120, f * .45), max(500, f * 2.2))
            return b, t
    return (0, 24000), ''


def befund(a):
    (lo, hi), _ = soll(a['datei']); f = []; tonal = re.match('Muecke|Hummel|Fliege|Stammknarren|Atemblasen|Schritt_Holz|Tropfen_', a['datei'])
    if not lo <= a['median'] <= hi: f.append(f"Klangfarbe {a['median']} Hz, erwartet {lo:.0f} bis {hi:.0f}")
    if a['spitze'] > -.9: f.append('Spitze zu hoch')
    if a['gleich'] > .001: f.append('Gleichanteil')
    if 'sprung' in a and (a['sprung'] > .9999 or a['nahtrang'] > .995): f.append('Naht')
    if 'sprung' in a and not tonal and a['ton_db'] > 6: f.append(f"Störton {a['ton_hz']} Hz")
    return f


def uebersicht(ordner):
    import klangprofile
    O = pathlib.Path(ordner); d = sorted(O.glob('*/*.wav'))
    with ProcessPoolExecutor(6) as p: M = list(p.map(messwerte, map(str, d)))
    kat = {pathlib.Path(q).stem: q.parent.name for q in d}; G = {}
    for a in M: G.setdefault(re.sub(r'_\d\d$', '', a['datei']), []).append(a)
    sp = lambda v, k, f='{:g}': f.format(min(x[k] for x in v)) if min(x[k] for x in v) == max(x[k] for x in v) else (f + ' bis ' + f).format(min(x[k] for x in v), max(x[k] for x in v)); schlecht = [(a['datei'], f) for a in M if (f := befund(a))]
    z = ['# Gerechnete Klänge: Übersicht', '', f"{len(M)} Dateien, {sum(q.stat().st_size for q in d) / 1e6:.0f} MB, 48 kHz, 16 Bit. Erzeugt von `klaenge_rechnen.py`, gemessen von `klaenge_pruefen.py uebersicht`.", '',
         f'- {len(M) - len(schlecht)} von {len(M)} ohne Befund. Geprüft: Spitze unter -0,9 dBTP, kein Gleichanteil, Median der Klangfarbe im erwarteten Bereich, bei Schleifen Naht unauffällig und keine schmale Linie über 6 dB.',
         '- Offen gemeldet: ' + ('; '.join(f"{n}: {', '.join(f)}" for n, f in schlecht) or 'nichts'), '- Gemessen wird nur. Ob ein Klang echt wirkt, entscheidet das Ohr.', '',
         '| Klang | Ordner | Zahl | Länge s | Lautheit LUFS | Spitze dB | Median Hz | Erwartet Hz | Begründung |', '|---|---|---|---|---|---|---|---|---|']
    for n, v in G.items(): (lo, hi), t_ = soll(v[0]['datei']); w = 'lufs' if 'sprung' in v[0] else 'lufs_max'; z.append(f"| {n}{' (Schleife)' if 'sprung' in v[0] else ''} | {kat[v[0]['datei']]} | {len(v)} | {sp(v, 'sekunden')} | {sp(v, w)} | {sp(v, 'spitze')} | {sp(v, 'median')} | {lo:.0f} bis {hi:.0f} | {t_} |")
    z += ['', 'Lautheit: bei Schleifen über die ganze Länge (ITU-R BS.1770-4), bei Einzelklängen der lauteste 0,4-s-Abschnitt.', '', '## Klangprofil je Wetterlage', '', '| Lage | Wind / Böe m/s | Regen mm/h | Pegel Mittel / Böe LUFS | Lauteste Schichten | Charakter |', '|---|---|---|---|---|---|']
    for n, u, b, R, L, Lb, k, t_ in klangprofile.tabelle(): z.append(f"| {n} | {u:g} / {b:g} | {R:g} | {L:.0f} / {Lb:.0f} | {', '.join(q.rsplit(' ', 1)[0] for q in k[:3])} | {t_} |")
    (O / 'uebersicht.md').write_text('\n'.join(z) + '\n', encoding='utf-8'); print(f'{len(M)} Klänge, {len(schlecht)} mit Befund:', schlecht)


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8'); o = argparse.ArgumentParser(description='Klänge messen'); o.add_argument('--ordner', default='./klaenge'); o.add_argument('was', choices=('messen', 'bild', 'tafel', 'uebersicht')); o.add_argument('rest', nargs='*'); o = o.parse_args(); ORT = o.ordner.rstrip('/') + '/'
    if o.was == 'messen':
        for p in sorted(glob.glob(ORT + '**/*' + (o.rest[0] if o.rest else '') + '*.wav', recursive=True)): print(json.dumps(messwerte(p), ensure_ascii=False))
    elif o.was == 'uebersicht': uebersicht(ORT)
    else:
        d = o.rest[1:] if o.was == 'bild' else sorted(glob.glob(ORT + '**/*' + o.rest[1] + '*.wav', recursive=True)); sp = 1 if len(d) <= 4 else 2 if len(d) <= 10 else 4; B = []
        for p in d:
            x, _ = lies(p); m = messwerte(p); B.append(spektrogramm(x, f"{m['datei']}  {m['lufs']} LUFS  Spitze {m['spitze']} dB  Schwerpunkt {m['schwerpunkt']} Hz", (1100, 900, 0, 480)[sp - 1], (330, 270, 0, 210)[sp - 1]))
        tafel(o.rest[0], B, sp)
