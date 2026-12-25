# -*- coding: utf-8 -*-
"""Prüfung von wettermodell.py: Statistik über viele Sommer, Böen, Spektrum, Stetigkeit, Blitze, Verlaufsbilder.
   Aufruf: python -X utf8 wettermodell_pruefung.py [statistik|boeen|stetig|bilder|alles] [--ziel ORDNER] [--sommer 16]
   Braucht numpy und Pillow. Bilder und wetter_statistik.json landen im Ordner ZIEL (Vorgabe: ./wetter_pruefung).
   Klimazahlen des eigenen Orts daneben legen und zuerst diese Tabelle, dann erst die Bilder beurteilen."""
import sys, math, json, time, os, datetime as dt
import numpy as np
from PIL import Image, ImageDraw, ImageFont
import wettermodell as W

ZIEL = './wetter_pruefung/'
for strom in (sys.stdout, sys.stderr): strom.reconfigure(encoding='utf-8')

# ---------------------------------------------------------------- Statistik
def statistik(sommer=16, schritt_min=20):
    """Jeder Startwert = ein Sommer (1.6. bis 31.8.)."""
    t0 = W.spielzeit_aus('2025-06-01', 0) / 3600
    n = int(92 * 24 * 60 / schritt_min); je_h = int(60 / schritt_min)
    tage = []; alle = {k: [] for k in ('wind', 'boe', 'richt', 'p', 'tend', 'regen', 'deck', 'monat', 'stunde', 'sicht')}
    lagen = {}
    for saat in range(1, sommer + 1):
        reihe = []
        for i in range(n):
            t = t0 + i * schritt_min / 60
            l = W.langsam(saat, t)
            sonne = ((1 - .85 * l['cu']) * (1 - l['sc']) * (1 - l['ns']) * (1 - l['cb']) * (1 - .9 * l['ast']) * (1 - .6 * l['ac'])
                     * (1 - .25 * l['cs']) * (1 - l['st']) * (1 - .9 * l['nebel']))
            nah = any(z['blitz_je_min'] > .08 and z['entfernung_km'] < 15 for z in l['zellen'])
            reihe.append((l['temperatur_c'], l['regen_mmh'], l['wind_mittel'], l['boe'], l['wind_richtung'], l['druck_hpa'],
                          l['himmel_bedeckt'], sonne, l['sonne_hoehe'], nah, l['sicht_m'], l['deckung']))
            lagen[l['regime']] = lagen.get(l['regime'], 0) + 1
        a = np.array(reihe, dtype=float)
        p = a[:, 5]
        alle['tend'] += list(p[3 * je_h:] - p[:-3 * je_h])
        for tag in range(92):
            b = a[tag * 24 * je_h:(tag + 1) * 24 * je_h]
            monat = 6 if tag < 30 else 7 if tag < 61 else 8
            hell = b[:, 8] > 3
            tage.append(dict(monat=monat, tmax=b[:, 0].max(), tmin=b[:, 0].min(), tm=b[:, 0].mean(),
                             mm=b[:, 1].sum() / je_h, regenh=(b[:, 1].reshape(24, je_h).mean(1) >= .1).sum(),
                             bed=b[hell, 6].mean(), sonne=b[hell, 7].mean(), sonnenh=b[hell, 7].sum() / je_h,
                             wmax=b[:, 2].max(), bmax=b[:, 3].max(), gewitter=bool(b[:, 9].any()), nebel=bool((b[:, 10] < 1000).any())))
        alle['wind'] += list(a[:, 2]); alle['boe'] += list(a[:, 3]); alle['richt'] += list(a[:, 4]); alle['p'] += list(p)
        alle['regen'] += list(a[:, 1]); alle['deck'] += list(a[:, 6]); alle['stunde'] += [((i * schritt_min / 60) % 24) for i in range(n)]
    erg = {}
    N = len(tage)
    print(f'\n=== {sommer} Sommer = {N} Tage, Schritt {schritt_min} min ===')
    for m, nm in ((6, 'Juni'), (7, 'Juli'), (8, 'August')):
        T = [d for d in tage if d['monat'] == m]; k = len(T) / sommer
        z = lambda f: float(sum(f(d) for d in T) / len(T))
        erg[nm] = dict(t_mittel=round(z(lambda d: d['tm']), 1), t_max=round(z(lambda d: d['tmax']), 1), t_min=round(z(lambda d: d['tmin']), 1),
                       regen_mm=round(z(lambda d: d['mm']) * k), regentage=round(z(lambda d: d['mm'] >= 1) * k, 1),
                       sonnenstunden=round(z(lambda d: d['sonnenh']) * k), gewittertage=round(z(lambda d: d['gewitter']) * k, 1))
        print(nm, erg[nm])
    q = lambda f: sum(1 for d in tage if f(d)) / N
    erg['tage'] = dict(sonnig=round(q(lambda d: d['sonne'] > .65), 3), wechselnd=round(q(lambda d: .3 <= d['sonne'] <= .65), 3), trueb=round(q(lambda d: d['sonne'] < .3), 3),
                       wolkenlos=round(q(lambda d: d['bed'] < .15), 3), sonnenanteil=round(float(np.mean([d['sonne'] for d in tage])), 3),
                       regentage=round(q(lambda d: d['mm'] >= 1), 3), gewittertage=round(q(lambda d: d['gewitter']), 3), nebeltage=round(q(lambda d: d['nebel']), 3),
                       t_ueber_25=round(q(lambda d: d['tmax'] >= 25), 3), t_max=round(float(max(d['tmax'] for d in tage)), 1), t_min=round(float(min(d['tmin'] for d in tage)), 1),
                       mm_max_tag=round(float(max(d['mm'] for d in tage)), 1))
    w = np.array(alle['wind']); b = np.array(alle['boe']); p = np.array(alle['p']); te = np.abs(np.array(alle['tend'])); st = np.array(alle['stunde'])
    erg['regen_stunden_anteil'] = round(float(sum(d['regenh'] for d in tage)) / (N * 24), 4)
    erg['bewoelkung_mittel'] = round(float(np.mean(alle['deck'])), 3)
    erg['wind'] = dict(mittel=round(float(w.mean()), 2), tag_13_16=round(float(w[(st >= 13) & (st < 16)].mean()), 2), nacht_1_4=round(float(w[(st >= 1) & (st < 4)].mean()), 2),
                       p50=round(float(np.percentile(w, 50)), 2), p95=round(float(np.percentile(w, 95)), 2), p99=round(float(np.percentile(w, 99)), 2), max=round(float(w.max()), 1),
                       boe_p99=round(float(np.percentile(b, 99)), 1), boe_max=round(float(b.max()), 1),
                       tage_mittel_ab_10_8_je_sommer=round(q(lambda d: d['wmax'] >= 10.8) * 92, 2), tage_mittel_ab_13_9_je_sommer=round(q(lambda d: d['wmax'] >= 13.9) * 92, 2),
                       tage_boe_ab_21_je_sommer=round(q(lambda d: d['bmax'] >= 21) * 92, 2), tage_boe_ab_25_je_sommer=round(q(lambda d: d['bmax'] >= 25) * 92, 2),
                       klassen_anteil={f'{a}-{c}': round(float(((w >= a) & (w < c)).mean()), 3) for a, c in ((0, 1), (1, 2), (2, 3), (3, 5), (5, 8), (8, 11), (11, 30))})
    r = np.array(alle['richt'])[w > 1]
    erg['richtung_anteil'] = {nm: round(float((((r - i * 45 + 22.5) % 360) < 45).mean()), 3) for i, nm in enumerate(('N', 'NO', 'O', 'SO', 'S', 'SW', 'W', 'NW'))}
    erg['druck'] = dict(mittel=round(float(p.mean()), 1), streuung=round(float(p.std()), 1), min=round(float(p.min()), 1), max=round(float(p.max()), 1),
                        tendenz_3h_p50=round(float(np.percentile(te, 50)), 2), p90=round(float(np.percentile(te, 90)), 2), p99=round(float(np.percentile(te, 99)), 2), t_max=round(float(te.max()), 1))
    s = sum(lagen.values()); erg['lagen'] = {k: round(v / s, 3) for k, v in lagen.items()}
    for k in ('tage', 'regen_stunden_anteil', 'bewoelkung_mittel', 'wind', 'richtung_anteil', 'druck', 'lagen'): print(k, erg[k])
    return erg, alle

# ---------------------------------------------------------------- Böen und Spektrum
def boeenpruefung():
    hz = 4; erg = []
    saat = 3
    probe = []
    for tag in range(0, 60):
        for h in (3, 14):
            probe.append(W.spielzeit_aus('2025-06-10', 0) / 3600 + tag * 24 + h)
    for t in probe:
        l = W.langsam(saat, t)
        if l['zellen'] or l['wind_mittel'] < 1.5: continue
        n = 600 * hz
        b = [W.boen(saat, t * 3600 + i / hz, l) for i in range(n)]
        v = np.array([x['wind_jetzt'] for x in b]); d = np.array([((x['richtung_jetzt'] - l['wind_richtung'] + 180) % 360) - 180 for x in b])
        drei = np.convolve(v, np.ones(3 * hz) / (3 * hz), 'valid')
        erg.append((l['wind_mittel'], v.mean(), drei.max() / v.mean(), v.std() / v.mean(), d.std(), t % 24, l['boe'] / l['wind_mittel']))
    a = np.array(erg)
    aus = {}
    for nm, m in (('alle', a[:, 0] > 0), ('schwach 1,5-3', a[:, 0] < 3), ('mäßig 3-6', (a[:, 0] >= 3) & (a[:, 0] < 6)), ('frisch ab 6', a[:, 0] >= 6), ('nachts', a[:, 5] < 6), ('nachmittags', a[:, 5] > 12)):
        if m.sum():
            aus[nm] = dict(fenster=int(m.sum()), boeenfaktor=round(float(a[m, 2].mean()), 2), turbulenzgrad=round(float(a[m, 3].mean()), 3), richtungsstreuung_grad=round(float(a[m, 4].mean()), 1),
                           mittel_abweichung=round(float((a[m, 1] / a[m, 0]).mean()), 2), boe_formel_faktor=round(float(a[m, 6].mean()), 2))
    for k, v in aus.items(): print(k, v)
    # Spektrum: 1 Stunde bei festen Bedingungen
    l = dict(wind_mittel=5.0, sigma=1.0, wind_richtung=270.0)
    n = 3600 * hz
    u = np.array([W.boen(11, i / hz, l)['wind_jetzt'] for i in range(n * 4)])
    seg = 2048 * 2; fen = np.hanning(seg); P = 0; k = 0
    for s in range(0, len(u) - seg, seg // 2):
        x = u[s:s + seg]; x = (x - x.mean()) * fen
        P = P + np.abs(np.fft.rfft(x)) ** 2; k += 1
    f = np.fft.rfftfreq(seg, 1 / hz); P = P / k * 2 / (hz * (fen ** 2).sum())
    kanten = np.logspace(math.log10(.002), math.log10(1.0), 26)
    fm, pm = [], []
    for lo, hi in zip(kanten, kanten[1:]):
        m = (f >= lo) & (f < hi)
        if m.any(): fm.append(math.sqrt(lo * hi)); pm.append(P[m].mean())
    T = 57.0 / 5.0; var = (.86 * 1.0) ** 2
    kaimal = [var * 4 * T / (1 + 6 * x * T) ** (5 / 3) for x in fm]
    karman = [var * 4 * T / (1 + 70.8 * (x * T) ** 2) ** (5 / 6) for x in fm]
    m = [(x, p_, k_) for x, p_, k_ in zip(fm, pm, kaimal) if .02 < x < .5]
    steig = np.polyfit(np.log([x for x, _, _ in m if x > .15]), np.log([p_ for x, p_, _ in m if x > .15]), 1)[0]
    aus['spektrum'] = dict(verhaeltnis_zu_kaimal_median=round(float(np.median([p_ / k_ for _, p_, k_ in m])), 2), steigung_ueber_0_15_hz=round(float(steig), 2))
    print('spektrum', aus['spektrum'])
    bild(ZIEL + 'wetter_spektrum.png', 'Böenspektrum bei 5 m/s (Modell gegen Kaimal und von Kármán), beide Achsen logarithmisch',
         [dict(titel='S(f) in (m/s)²/Hz, log10', reihen=[('Modell', [math.log10(x) for x in fm], [math.log10(x) for x in pm], (0, 90, 200)),
                                                       ('Kaimal', [math.log10(x) for x in fm], [math.log10(x) for x in kaimal], (210, 60, 40)),
                                                       ('von Kármán', [math.log10(x) for x in fm], [math.log10(x) for x in karman], (40, 140, 60))])],
         xlabel='log10 Frequenz in Hz', hoehe=520)
    v = [W.boen(11, i / 4.0, dict(wind_mittel=5.0, sigma=1.0, wind_richtung=270.0)) for i in range(2400)]
    xs = [i / 4.0 for i in range(2400)]
    bild(ZIEL + 'wetter_boeen.png', '10 Minuten Wind bei Mittel 5 m/s, sigma 1,0 m/s (4 Werte je Sekunde)',
         [dict(titel='Wind jetzt m/s', reihen=[('jetzt', xs, [x['wind_jetzt'] for x in v], (0, 90, 200)), ('langsame Schwankung + 5', xs, [5 + x['boe_langsam'] for x in v], (210, 60, 40))]),
          dict(titel='Richtung aus (Grad)', reihen=[('jetzt', xs, [x['richtung_jetzt'] for x in v], (90, 60, 160))])], xlabel='Sekunden', hoehe=260)
    return aus

# ---------------------------------------------------------------- Stetigkeit und Determinismus
def stetigkeit():
    def groesste(saat, t_von, t_bis, eing=()):
        m = {k: 0.0 for k in ('wind_mittel', 'regen_mmh', 'deckung', 'temperatur_c', 'druck_hpa', 'licht', 'boe')}
        alt = None; t = t_von
        while t <= t_bis:
            l = W.langsam(saat, t, eing)
            if alt:
                for k in m: m[k] = max(m[k], abs(l[k] - alt[k]))
            alt = l; t += 1 / 60
        return {k: round(v, 3) for k, v in m.items()}
    t0 = W.spielzeit_aus('2025-07-01', 0) / 3600
    print('größter Sprung je Minute, 30 natürliche Tage:', groesste(2, t0, t0 + 30 * 24))
    for name, z in (('sonnig', 1), ('gewitter', 1), ('gewitter', 8), ('sturm', 1), ('dichter_nebel', 4), ('landregen', 6), ('sonnig', 8)):
        ab = (t0 + 36.3) * 3600
        e = [W.erzwinge(name, ab, zeitraffer=z)]
        _, a, hoch, ende, aus = W._eingriff_zeiten(e[0])
        print(f'größter Sprung je Spielminute, erzwinge {name} x{z}:', groesste(2, a - 1, aus + 2, e))
    a = W.wetter(5, 123456.7, 999.25)                     # gleicher Aufruf vor und nach weitem Vorspulen
    W._KETTEN.clear(); W._SYSTEME.clear(); W._NASS.clear(); W._PHASEN.clear()
    W.wetter(5, 9e6)                                      # erst weit vorspulen, dann zurück
    b = W.wetter(5, 123456.7, 999.25)
    print('deterministisch nach Vorspulen:', json.dumps(a, sort_keys=True) == json.dumps(b, sort_keys=True))
    t = time.perf_counter()
    for i in range(500): W.wetter(5, 200000 + i * 60, mit_naesse=False)
    print(f'Aufrufdauer ohne Nässe: {(time.perf_counter() - t) / 500 * 1000:.2f} ms (Python)')

# ---------------------------------------------------------------- Zeichnen (Pillow)
def _schrift(g):
    for name in ('arial.ttf', 'DejaVuSans.ttf', 'Arial.ttf'):
        try: return ImageFont.truetype(name, g)
        except OSError: pass
    return ImageFont.load_default()

def bild(pfad, titel, felder, xlabel='Stunden', marken=(), hoehe=170, breite=1800, xfmt=None):
    fs, fk, ft = _schrift(15), _schrift(13), _schrift(20)
    L, R, oben = 70, 230, 40 + (92 if marken else 0)
    H = oben + len(felder) * (hoehe + 30) + 30
    im = Image.new('RGB', (breite, H), (252, 252, 250)); d = ImageDraw.Draw(im)
    d.text((L, 8), titel, font=ft, fill=(20, 20, 20))
    xs_all = [x for f in felder for r in f['reihen'] for x in r[1]]
    x0, x1 = min(xs_all), max(xs_all)
    px = lambda x: L + (x - x0) / (x1 - x0) * (breite - L - R)
    for i, (x, text) in enumerate(marken):
        yy = 36 + (i % 5) * 17
        d.line([(px(x), yy + 15), (px(x), H - 30)], fill=(205, 195, 170), width=1)
        d.text((px(x) + 2, yy), text, font=fk, fill=(120, 80, 20))
    y = oben
    for f in felder:
        werte = [v for r in f['reihen'] for v in r[2] if v is not None]
        lo, hi = f.get('lim', (min(werte), max(werte)))
        if hi - lo < 1e-6: hi = lo + 1
        if 'lim' not in f: r_ = (hi - lo) * .06; lo -= r_; hi += r_
        py = lambda v: y + hoehe - (min(max(v, lo), hi) - lo) / (hi - lo) * hoehe
        d.rectangle([L, y, breite - R, y + hoehe], outline=(160, 160, 160))
        for k in range(5):
            v = lo + (hi - lo) * k / 4
            d.line([(L, py(v)), (breite - R, py(v))], fill=(228, 228, 228))
            d.text((8, py(v) - 8), f'{v:.1f}' if hi - lo < 40 else f'{v:.0f}', font=fk, fill=(70, 70, 70))
        for k in range(13):
            x = x0 + (x1 - x0) * k / 12
            d.line([(px(x), y + hoehe), (px(x), y + hoehe + 4)], fill=(90, 90, 90))
            d.text((px(x) - 14, y + hoehe + 5), xfmt(x) if xfmt else f'{x:.1f}', font=fk, fill=(70, 70, 70))
        d.text((L + 6, y + 3), f['titel'], font=fs, fill=(20, 20, 20))
        for j, r in enumerate(f['reihen']):
            name, xs, ys, farbe = r[:4]
            if len(r) > 4 and r[4] == 'band':
                for x, v, v2 in zip(xs, ys, r[5]):
                    d.line([(px(x), py(v)), (px(x), py(v2))], fill=farbe, width=1)
            else:
                pts = [(px(x), py(v)) for x, v in zip(xs, ys)]
                d.line(pts, fill=farbe, width=2)
            d.line([(breite - R + 10, y + 12 + j * 18), (breite - R + 34, y + 12 + j * 18)], fill=farbe, width=4)
            d.text((breite - R + 40, y + 4 + j * 18), name, font=fk, fill=(30, 30, 30))
        y += hoehe + 30
    d.text((L, H - 18), xlabel, font=fk, fill=(70, 70, 70))
    im.save(pfad)
    print('Bild', pfad)

def verlauf(pfad, titel, saat, t_von, t_bis, eing=(), schritt_min=None, xbezug=None):
    dauer = t_bis - t_von
    schritt = (schritt_min or max(1, dauer * 60 / 900)) / 60
    ts = [t_von + i * schritt for i in range(int(dauer / schritt) + 1)]
    ls = [W.langsam(saat, t, eing) for t in ts]
    lo, hi = [], []
    for t, l in zip(ts, ls):
        v = [W.boen(saat, t * 3600 + k * 7.0, l)['wind_jetzt'] for k in range(9)]
        lo.append(min(v)); hi.append(max(v))
    basis = xbezug if xbezug is not None else math.floor(t_von / 24) * 24
    x = [t - basis for t in ts]
    hhmm = lambda v: '{:02d}:{:02d}'.format(*divmod(int(round((v + basis) * 60)) % 1440, 60))
    g = lambda k: [l[k] for l in ls]
    marken, letzte, lx = [], None, -1e9
    for xx, l in zip(x, ls):
        if l['lage'] != letzte and xx - lx > dauer / 60:
            kurz = l['lage'].replace('Wärmegewitter: ', '').replace('Frontgewitter: ', '').replace('Schauer: ', '')
            marken.append((xx, f'{hhmm(xx)} {kurz}'[:40])); lx = xx
            letzte = l['lage']
    u = [next((s['unterkante_m'] for s in l['wolken'] if s['gattung'] in ('Cumulonimbus', 'Nimbostratus')), None) for l in ls]
    felder = [
        dict(titel='Wolkendeckung je Gattung (0..1)', lim=(0, 1.05), reihen=[
            ('Cirrus', x, g('ci'), (150, 190, 235)), ('Cirrostratus', x, g('cs'), (90, 150, 220)), ('Altostratus', x, g('ast'), (130, 110, 200)),
            ('Altocumulus', x, g('ac'), (200, 130, 200)), ('Cumulus', x, g('cu'), (240, 160, 30)), ('Stratocumulus', x, g('sc'), (150, 150, 110)),
            ('Nimbostratus', x, g('ns'), (80, 80, 80)), ('Cumulonimbus', x, g('cb'), (200, 30, 30)), ('Turmindex', x, g('tuerme'), (30, 150, 90))]),
        dict(titel='Regen mm/h und Blitze je Minute', reihen=[('Regen', x, g('regen_mmh'), (20, 90, 200)), ('Blitze/min', x, g('blitz_je_min'), (220, 140, 0))]),
        dict(titel='Wind m/s (Band = Böen jetzt)', reihen=[('jetzt (Spanne)', x, lo, (185, 205, 225), 'band', hi), ('10-min-Mittel', x, g('wind_mittel'), (0, 70, 170)), ('Bö', x, g('boe'), (210, 50, 50))]),
        dict(titel='Windrichtung aus (Grad)', lim=(0, 360), reihen=[('Richtung', x, g('wind_richtung'), (90, 60, 160))]),
        dict(titel='Temperatur und Taupunkt °C', reihen=[('Temperatur', x, g('temperatur_c'), (210, 60, 30)), ('Taupunkt', x, g('taupunkt_c'), (30, 130, 90))]),
        dict(titel='Luftdruck hPa', reihen=[('Druck', x, g('druck_hpa'), (60, 60, 60))]),
        dict(titel='Sicht (log10 m) und Licht (x5)', lim=(1.5, 5.2), reihen=[('Sicht log10 m', x, [math.log10(v) for v in g('sicht_m')], (90, 90, 90)),
                                                               ('Licht x5', x, [v * 5 for v in g('licht')], (220, 170, 20))])]
    bild(pfad, titel, felder, xlabel='Uhrzeit', marken=marken, hoehe=130, xfmt=hhmm)

def finde(saat_bis, pruef):
    t0 = W.spielzeit_aus('2025-06-05', 0) / 3600
    for saat in range(1, saat_bis):
        W.kette(saat, t0 + 2000)
        k = W._KETTEN[saat]
        for r in k:
            if not t0 < r['von'] < t0 + 1900: continue
            tiefs, fronten, zellen, nebel = W.systeme(saat, r['nr'])
            x = pruef(saat, r, tiefs, fronten, zellen, nebel)
            if x is not None: return saat, x
    raise RuntimeError('nichts gefunden')

def bilder():
    s, z = finde(60, lambda s, r, ti, fr, ze, ne: next((c for c in ze if c['typ'] == 'waerme' and abs(c['dmin']) < 1.2 and c['st'] > .9 and r['typ'] == 'flach' and 13 < c['t'] % 24 < 18), None))
    verlauf(ZIEL + 'wetter_waermegewitter.png', f'Wärmegewitter, natürlich aus dem Modell (Startwert {s}, {W.datum(z["t"]):%d.%m.})', s, z['t'] - 8, z['t'] + 5, schritt_min=1)
    s, z = finde(80, lambda s, r, ti, fr, ze, ne: next((c for c in ze if c['typ'] == 'front' and abs(c['dmin']) < 2.5 and c['st'] > .85), None))
    verlauf(ZIEL + 'wetter_frontgewitter.png', f'Frontgewitter an einer Kaltfront (Startwert {s}, {W.datum(z["t"]):%d.%m.})', s, z['t'] - 9, z['t'] + 6, schritt_min=1)
    s, z = finde(60, lambda s, r, ti, fr, ze, ne: next((c for c in ze if c['typ'] == 'schauer' and abs(c['dmin']) < .8 and c['st'] > .9 and r['typ'] == 'trog' and 12 < c['t'] % 24 < 16
                                                       and all(abs(o['t'] - c['t']) > 1.3 for o in ze if o is not c)), None))
    verlauf(ZIEL + 'wetter_schauer.png', f'Rückseitenschauer (Startwert {s}, {W.datum(z["t"]):%d.%m.})', s, z['t'] - 2.5, z['t'] + 2, schritt_min=.5)
    s, f = finde(60, lambda s, r, ti, fr, ze, ne: next((f for f in fr if f['typ'] == 'warm' and 1.0 < f['st'] < 1.5 and f['t'] % 24 > 10), None))
    verlauf(ZIEL + 'wetter_dauerregen.png', f'Tiefdruckdurchzug: Warmfront, Dauerregen, Warmsektor, Kaltfront, Rückseite (Startwert {s})', s, f['t'] - 24, f['t'] + 30, schritt_min=4, xbezug=math.floor((f['t'] - 24) / 24) * 24)
    s, a = finde(200, lambda s, r, ti, fr, ze, ne: next((a for a in ti if a['D'] >= 24 and a['y0'] > 0), None))
    verlauf(ZIEL + 'wetter_sturmtief.png', f'Sommerliches Sturmtief, sehr selten (Startwert {s}, {W.datum(a["t0"]):%d.%m.})', s, a['t0'] - 30, a['t0'] + 30, schritt_min=4, xbezug=math.floor((a['t0'] - 30) / 24) * 24)
    s, n = finde(60, lambda s, r, ti, fr, ze, ne: next((n for n in ne if r['typ'] == 'hoch' and n['F'] > .9 and n['t'] - r['von'] > 30
                                                       and W.langsam(s, n['t'])['nebel'] > .6), None))
    verlauf(ZIEL + 'wetter_nebel.png', f'Strahlungsnebel über dem See (Startwert {s}, {W.datum(n["t"]):%d.%m.})', s, n['t'] - 9, n['t'] + 6, schritt_min=2)
    s, r = finde(60, lambda s, r, ti, fr, ze, ne: (r if r['typ'] == 'hoch' and r['bis'] - r['von'] > 100 and .2 < r['cu'] and not any(c['t'] < r['von'] + 96 for c in ze) else None))
    a = math.ceil(r['von'] / 24) * 24 + 24
    verlauf(ZIEL + 'wetter_schoenwetter.png', f'Schönwettertag im Hoch mit Seewind (Startwert {s}, {W.datum(a):%d.%m.})', s, a + 2, a + 26, schritt_min=3)
    # erzwungen: Gewitter im Zeitraffer und Aufklaren aus Regen
    s, f = finde(60, lambda s, r, ti, fr, ze, ne: next((f for f in fr if f['typ'] == 'okklusion' and f['st'] > 1.0 and 9 < f['t'] % 24 < 15), None))
    e = [W.erzwinge('sonnig', (f['t'] - 1) * 3600, dauer=3 * 3600)]
    verlauf(ZIEL + 'wetter_erzwungen_sonnig.png', '"mach schönes Wetter" mitten im Dauerregen: erzwungen, gehalten, weich zurück ins Modell', s, f['t'] - 4, f['t'] + 13, e, schritt_min=2)
    t = W.spielzeit_aus('2025-07-08', 13) / 3600          # Hochdrucktag mit Sonne (Startwert 1)
    e = [W.erzwinge('gewitter', t * 3600, zeitraffer=8)]
    verlauf(ZIEL + 'wetter_erzwungen_gewitter.png', '"mach ein Gewitter" bei Sonnenschein, Zeitraffer 8: Schwüle, Türme, Amboss, Stille, Böenfront, Regen, Abzug', 1, t - .15, t + 1.5, e, schritt_min=.15)
    # zwei Wochen am Stück
    t = W.spielzeit_aus('2025-07-01', 0) / 3600
    verlauf(ZIEL + 'wetter_sommer.png', 'Zwei Wochen ab 01.07. (Startwert 1)', 1, t, t + 14 * 24, schritt_min=20)

# Blitz- und Donnerprüfung
def blitzpruefung():
    s, z = finde(60, lambda s, r, ti, fr, ze, ne: next((c for c in ze if c['typ'] == 'waerme' and abs(c['dmin']) < 1.2 and c['st'] > .9), None))
    ph = {}
    for m in range(-60, 90):
        t = (z['t'] + m / 60) * 3600
        l = W.langsam(s, t / 3600)
        nur = [c for c in l['zellen'] if c['id'] == z['id']]
        for b in W.blitze(s, t, t + 60, l['blitz_je_min'], nur):
            k = 'Aufzug -60..-20' if m < -20 else 'Stille/Front -20..5' if m < 5 else 'Höhepunkt 5..30' if m < 30 else 'Abzug 30..90'
            ph.setdefault(k, []).append(b)
    for k, v in ph.items():
        cg = [b for b in v if b['art'] == 'Wolke-Boden']
        print(f"{k:22s} Blitze {len(v):4d}  Wolke-Boden {len(cg) / len(v) * 100:3.0f} %  Entfernung Median {np.median([b['entfernung_m'] for b in v]) / 1000:4.1f} km  "
              f"hörbar {sum(b['donner_nach_s'] is not None for b in v) / len(v) * 100:3.0f} %  Teilentladungen Wolke-Boden {np.mean([len(b['teilentladungen']) for b in cg]) if cg else 0:.1f}  "
              f"Dauer {np.mean([b['dauer_s'] for b in cg]) if cg else 0:.2f} s")

if __name__ == '__main__':
    import argparse
    o = argparse.ArgumentParser(description='Prüfung des Wettermodells')
    o.add_argument('was', nargs='?', default='alles', choices=('statistik', 'boeen', 'stetig', 'bilder', 'alles')); o.add_argument('--ziel', default=ZIEL); o.add_argument('--sommer', type=int, default=16)
    o = o.parse_args(); was = o.was; ZIEL = o.ziel.rstrip('/\\') + '/'; os.makedirs(ZIEL, exist_ok=True)
    if was in ('statistik', 'alles'):
        erg, alle = statistik(o.sommer)
        json.dump(erg, open(ZIEL + 'wetter_statistik.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
        kl = [.5 * i for i in range(33)]
        h = np.histogram(alle['wind'], bins=kl)[0] / len(alle['wind'])
        hb = np.histogram(alle['boe'], bins=kl)[0] / len(alle['boe'])
        hd = np.histogram(alle['deck'], bins=np.linspace(0, 1, 9))[0] / len(alle['deck'])
        tend = np.histogram(alle['tend'], bins=np.linspace(-6, 6, 49))[0] / len(alle['tend'])
        bild(ZIEL + 'wetter_statistik.png', f'Verteilungen über {o.sommer} Sommer (Anteil der Zeit)', [
            dict(titel='Windmittel und Bö (m/s)', reihen=[('Mittel', kl[:-1], list(h), (0, 90, 200)), ('Bö', kl[:-1], list(hb), (210, 60, 40))])], xlabel='m/s', hoehe=280, breite=1200)
        bild(ZIEL + 'wetter_statistik_druck.png', 'Drucktendenz je 3 h und Bedeckung', [
            dict(titel='3-h-Tendenz hPa', reihen=[('Anteil', list(np.linspace(-5.875, 5.875, 48)), list(tend), (60, 60, 60))])], xlabel='hPa je 3 h', hoehe=280, breite=1200)
    if was in ('boeen', 'alles'): boeenpruefung()
    if was in ('stetig', 'alles'): stetigkeit(); blitzpruefung()
    if was in ('bilder', 'alles'): bilder()
