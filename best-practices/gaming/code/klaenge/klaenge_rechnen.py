"""Naturklänge rechnen statt aufnehmen: Wind in Nadeln, Laub, Schilf und am Ohr, Wasser, Regen, Donner, Feuer, Holz, Insekten, Schritte.
   python klaenge_rechnen.py [--ziel ORDNER] [--kerne 7] [liste | alle | <Teil des Namens> ...]      -> ORDNER/<Kategorie>/<Name>.wav und ORDNER/verzeichnis.json
Braucht numpy, scipy, numba (klaenge_pruefen.py zusätzlich Pillow). Alles zusammen: 260 Dateien, rund 460 MB. Erst mit einem Teilnamen probieren, z. B. „Schritt_Granit“.
48 kHz, 16 Bit mit Dither (Unreal wandelt 24 Bit beim Import ohnehin auf 16). Schleifen sind im Kreis gerechnet: jede Hüllkurve, jeder Filter und jedes Ereignis läuft über das Ende
hinaus in den Anfang, die Naht ist deshalb eine Stelle wie jede andere. Jeder Klang hat seinen eigenen festen Zufallsstart (aus dem Namen), ein neuer Lauf ergibt dieselbe Datei.

Physik (Lehrbuchformeln aus Vorwissen, nicht neu recherchiert; Herleitung und Zahlen: ../../naturwelt-klangsynthese.md):
 Nadeln und Zweige: Wirbelablösung f = St(Re)*U/d (Strouhal, Roshko), Schallleistung ~ U^6, Windprofil im Bestand, Dämpfung durch Laub und Luft
 Blätter: viele kurze Stöße, Takt aus dem Flattern; Wasser: Luftblasen nach Minnaert f = 3,26/r mit Dämpfung und Anstieg nach van den Doel
 Regen: Tropfenverteilung Marshall-Palmer, Fallgeschwindigkeit Atlas, 1/r über die Fläche ringsum; Wellentakt aus Windtempo und rund 3 km freier Strecke (seegang)
 Donner: gewundener Blitzkanal, je Stück eine N-Welle (Few, Ribner und Roy), Luftdämpfung nach ISO 9613-1; Feuer: Knacksernester mit Potenzverteilung, Flackertakt 1,5/sqrt(D)
 Schritte: Bodenkraft mit Ferse, Ballen und Abstoß treibt Körnerhaufen (Cook), Körner nach Material"""
import os
for _k in ('OMP_NUM_THREADS', 'OPENBLAS_NUM_THREADS', 'MKL_NUM_THREADS', 'NUMBA_NUM_THREADS'): os.environ.setdefault(_k, '1')
import sys, json, zlib, wave, time, pathlib, functools, argparse
from concurrent.futures import ProcessPoolExecutor
import numpy as np
from numba import njit
from scipy import ndimage as nd, fft as sf
from klaenge_pruefen import SR, lautheit, spitze
PI2 = 2 * np.pi

# ---------------------------------------------------------------- Rechenkern


@njit(cache=True)
def _toene(b, t0, f, d, sig, a, an, ph):
    """Gedämpfte Schwinger, im Kreis addiert. f Hz, d 1/s, sig relativer Frequenzanstieg je s, an Anschlagzeit s."""
    n = b.shape[0]
    for i in range(t0.shape[0]):
        k0 = int(t0[i] * 48000); L = min(n, int(6.5 / d[i] * 48000)); p = ph[i]; e = a[i]; ed = np.exp(-d[i] / 48000); s = 1.0; sd = np.exp(-1 / (48000 * max(an[i], 1e-6)))
        for k in range(L):
            q = f[i] * (1 + sig[i] * k / 48000)
            if q > 21000: break
            s *= sd; b[(k0 + k) % n] += e * (1 - s) * np.sin(p); p += 6.283185307 * q / 48000; e *= ed


@njit(cache=True)
def _stoesse(b, t0, f, q, tau, an, a, saat):
    """Kurze Rauschstöße durch einen Bandpass (f, Güte q), Abklingzeit tau, im Kreis addiert."""
    np.random.seed(saat); n = b.shape[0]
    for i in range(t0.shape[0]):
        w = 6.283185307 * min(f[i], 21000.0) / 48000; al = np.sin(w) / (2 * q[i]); a0 = 1 + al; b0 = al / a0; a1 = -2 * np.cos(w) / a0; a2 = (1 - al) / a0
        g = a[i] * np.sqrt(24000 / max(60.0, 1.57 * f[i] / q[i])); L = min(n, int((6.5 * tau[i] + 2 * an[i] + 2 * q[i] / f[i]) * 48000) + 8); k0 = int(t0[i] * 48000)
        x1 = x2 = y1 = y2 = 0.0; e = 1.0; ed = np.exp(-1 / (48000 * tau[i])); s = 1.0; sd = np.exp(-1 / (48000 * max(an[i], 1e-6)))
        for k in range(L):
            s *= sd; x = np.random.standard_normal() * e * (1 - s); e *= ed
            y = b0 * (x - x2) - a1 * y1 - a2 * y2; x2 = x1; x1 = x; y2 = y1; y1 = y; b[(k0 + k) % n] += g * y


def feld(v, n): return np.broadcast_to(np.asarray(v, float), (n,)).copy()
def anzahl(*v): return 0 if any(np.size(q) == 0 for q in v) else max(np.size(q) for q in v)
def toene(b, t, f, d, a, an=0.0, sig=0.0, ph=0.0): n = anzahl(t, f, d, a, an, sig, ph); _toene(b, *(feld(v, n) for v in (t, f, d, sig, a, an, ph))) if n else None
def stoesse(b, r, t, f, q, tau, a, an=0.0): n = anzahl(t, f, q, tau, a, an); _stoesse(b, *(feld(v, n) for v in (t, f, q, tau, an, a)), int(r.integers(1 << 30))) if n else None


def blasen(b, r, t, radius_mm, a, xi=.1, streu=1.0):
    """Luftblasen: Eigenton f = 3,26/r (Minnaert), Dämpfung d = 0,13/r + 0,0072 r^-1,5, Anstieg xi*d (van den Doel 2005). Leise Blasen sind häufig, laute selten."""
    n = anzahl(t, radius_mm, a); t = feld(t, n) if n else np.zeros(0); R = np.clip(feld(radius_mm, n) if n else np.zeros(0), .17, 60) / 1000; d = .13 / R + .0072 * R ** -1.5 + 30 * np.minimum(R / .01, 1.5)                    # große Hohlräume sind offen und nicht rund: sie klingen schneller ab
    if not n: return
    toene(b, t, 3.26 / R, d, feld(a, n) * r.random(n) ** streu, .15 / (3.26 / R), xi * d * r.uniform(.2, 1.3, n) * .5, r.uniform(0, PI2, n))


def lg(r, median, sigma, n=None): return median * np.exp(r.normal(0, sigma, n))
def gross(r, n, alpha=1.6, lo=1.0, hi=60.0): u = r.random(n); return (lo ** -alpha - u * (lo ** -alpha - hi ** -alpha)) ** (-1 / alpha)          # Potenzverteilung
def spektrum(x, H): return sf.irfft(sf.rfft(x, axis=-1) * H, x.shape[-1], axis=-1)
def achse(n): f = sf.rfftfreq(n, 1 / SR); f[0] = f[1] if len(f) > 1 else 1; return f
def band(f, lo, hi, s_lo=12, s_hi=12): return (1 + (lo / f) ** (s_lo / 3.01)) ** -.5 * (1 + (f / hi) ** (s_hi / 3.01)) ** -.5                      # Flanken in dB je Oktave
def rauschen(n, r, H): x = spektrum(r.standard_normal(n), H(achse(n))); return x / x.std()


def langsam(m, dt, r, fg, stufe=5 / 6, unten=0.0):
    """Periodisches langsames Zufallssignal (Streuung 1): flach bis fg, darüber fallend; stufe 5/6 = Turbulenz (-5/3)."""
    f = sf.rfftfreq(m, dt); H = (1 + (f / fg) ** 2) ** (-stufe / 2 * 1.0); H[0] = 0
    if unten: H *= (1 + (unten / np.maximum(f, 1e-6)) ** 4) ** -.5
    x = sf.irfft(sf.rfft(r.standard_normal(m)) * H, m); return x / x.std()


HOP, NF = 1024, 4096
FB = sf.rfftfreq(NF, 1 / SR); FB[0] = FB[1] / 2


def zeitspektrum(n, r, A):
    """Rauschen, dessen Klangfarbe sich ändert: A[Rahmen, 2049] = gewünschte Amplitude je Frequenz. Läuft im Kreis."""
    m = n // HOP; assert m * HOP == n and len(A) == m, (n, len(A)); w = np.sin(np.pi * (np.arange(NF) + .5) / NF); x = r.standard_normal(n); aus = np.zeros(n + NF); x = np.concatenate([x, x[:NF]])
    for a in range(0, m, 256):
        i = np.arange(a, min(m, a + 256)); s = np.stack([x[k * HOP:k * HOP + NF] for k in i]) * w; y = sf.irfft(sf.rfft(s, axis=1) * A[i], NF, axis=1) * w
        for k, z in zip(i, y): aus[k * HOP:k * HOP + NF] += z
    aus[:NF] += aus[n:n + NF]; return aus[:n] / 2


def laenge(s): return int(round(s * SR / HOP)) * HOP
def rahmen(n, fein=1): return n // HOP * fein
def auf(n, v): m = len(v); return np.interp(np.arange(n) * m / n, np.arange(m + 1), np.append(v, v[0]))                                             # periodisch auf Abtastwerte dehnen


LUFT = ((63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000), (.1, .4, 1.1, 2.4, 4.7, 9.9, 29.7, 105, 300))                                           # dB je km, 15 °C, 70 % (ISO 9613-1)
LAUB = ((63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000), (.02, .03, .04, .05, .06, .08, .09, .12, .16))                                         # dB je m dichter Wald (ISO 9613-2)
def weg(f, meter, wald=0.0): return 10 ** (-(np.interp(np.log(f), np.log(LUFT[0]), LUFT[1]) * meter / 1000 + np.interp(np.log(f), np.log(LAUB[0]), LAUB[1]) * min(wald, 200)) / 20)


def stereo(teile):
    """teile = [(Signal, Richtung in Grad, 0 = vorn, 90 = rechts)]: gleiche Leistung je Ohr und kleiner Laufzeitunterschied."""
    n = len(teile[0][0]); a = np.zeros((2, n))
    for x, w in teile:
        s = np.sin(np.radians(w)); p = (s * .8 + 1) * np.pi / 4; d = int(abs(s) * .0006 * SR); a[0] += np.cos(p) * (np.roll(x, d) if s > 0 else x); a[1] += np.sin(p) * (np.roll(x, d) if s < 0 else x)
    return a


# ---------------------------------------------------------------- Wind

@functools.lru_cache(None)
def nadeltafel():
    """Schallspektrum eines Kiefernbestands für Kronenwind 0,5 bis 34 m/s: 60.000 zufällige Nadeln und Zweige, jede mit eigener Anströmung und Wirbelfrequenz."""
    r = np.random.default_rng(7); n = 60000; hoch = np.clip(r.beta(4, 2, n), .2, 1); art = r.random(n) < .82
    d = np.where(art, np.clip(lg(r, 1.25, .2, n), .7, 2.2), np.clip(lg(r, 4.5, .85, n), 1.8, 45)) / 1000                                                 # Nadeln 1,25 mm, Zweige 2 bis 45 mm
    winkel = np.sqrt(1 - r.uniform(0, 1, n) ** 2); stoer = np.exp(r.normal(0, .3, n)); T = []; kante = np.geomspace(20, 20000, 181); mitte = np.sqrt(kante[1:] * kante[:-1])
    for U in np.arange(1, 69) * .5:
        u = U * np.exp(-1.6 * (1 - hoch)) * winkel * stoer; Re = u * d / 1.5e-5; f = .212 * (1 - 21.2 / np.maximum(Re, 22)) * u / d
        P = np.where(Re > 47, u ** 6, 0) * np.where(art, 1, .9 * (d / .00125) ** .5); h = np.histogram(f, kante, weights=P)[0]; h = nd.gaussian_filter1d(h, 5.5, mode='constant') / np.diff(kante)
        breit = (1 + (U / 13) ** 2) * U ** 6 * 2.2e-5 * band(mitte, 180, 900, 6, 10) ** 2 * n / 60000                                                                      # breitbandige Turbulenz an den Kronen
        h = h + breit; h += h.max() * .016 * band(mitte, 300, 2300 * (U / 5) ** .3, 3, 7) ** 2                                                         # Nadelspitzen und Reibung: heller Rest
        T.append(np.exp(np.interp(np.log(FB), np.log(mitte), np.log(h + 1e-12))))
    return np.sqrt(np.array(T))


def boenzug(m, r, U, dt=HOP / SR): g = langsam_glatt(langsam(m, dt, r, max(.03, U / 90), 5 / 6, .11), dt, .5); return g / g.std()               # zieht über den ganzen Wald, jeder Baum bekommt es zu seiner Zeit. Alles unter 0,1 Hz (die eigentlichen Böen) kommt im Spiel aus dem Wettermodell


def kronenwind(m, r, U, ti, mittel=1.0, zug=None, spaeter=0.0):
    """Windtempo in der Krone: Turbulenz mit rund 60 m Wirbelgröße, geglättet über die Krone, dazu das Schwanken des Baums und der gemeinsame Böenzug."""
    dt = HOP / SR; g = langsam(m, dt, r, max(.02, U / 60), 5 / 6, .09); g = langsam_glatt(g, dt, max(.25, U / 9) * mittel) + .28 * mittel * langsam(m, dt, r, .9, 2.0, .3)
    g = g / g.std(); g = g if zug is None else .55 * g + .85 * np.roll(zug, int(spaeter / dt)); return np.clip(U * (1 + ti * np.where(g > 0, g * 1.12, g * .88)), .3, 34)


def langsam_glatt(g, dt, fg): f = sf.rfftfreq(len(g), dt); return sf.irfft(sf.rfft(g) / (1 + (f / fg) ** 2), len(g))


def kiefern(name, U, ti, sekunden, bett):
    r = zufall(name); n = laenge(sekunden); m = rahmen(n); T = nadeltafel(); g = np.arange(1, 69) * .5; teile = []; zug = boenzug(m, r, U)
    ringe = ((7, 5, 1.0, .75), (38, 28, .55, .9), (150, 90, .35, 1.0)) if bett else ((5, 2, 1.0, 1.0), (12, 8, .8, .55))                              # Abstand, Laubweg, Schwankungsanteil, Gewicht
    for abstand, wald, schw, gew in ringe:
        for k in range(6 if bett else 2):
            az = k * 60 + r.uniform(-20, 20) + 30; u = kronenwind(m, r, U * r.uniform(.88, 1.1), ti * (.45 + .55 * schw), schw, zug, abstand * np.cos(np.radians(az)) / U); i = np.clip(u / .5 - 1, 0, 66.999); j = i.astype(int); q = (i - j)[:, None]
            A = (T[j] * (1 - q) + T[j + 1] * q) * weg(FB, abstand, wald) * band(FB, 45, 9000, 12, 7)
            teile.append((zeitspektrum(n, r, A) * gew, az))
    if bett: x = stereo(teile)
    else: x = sum(t[0] for t in teile)[None]
    return x


def birke(name, U, sekunden):
    """Laub: Blattgruppen flattern mit 3 bis 7 Hz, jeder Anschlag ist ein Stoß von 0,3 bis 2 ms. Böen ziehen durch die Krone, ruhige Zweige setzen aus; dahinter das Sausen der Zweige."""
    r = zufall(name); n = laenge(sekunden); m0 = rahmen(n); m = m0 * 8; dt = HOP / 8 / SR; b = np.zeros(n); kraft = np.zeros(m); zug = boenzug(m0, r, U); T = nadeltafel()
    for k in range(11):
        u = np.interp(np.arange(m) / 8, np.arange(m0), kronenwind(m0, r, U * r.uniform(.8, 1.15), .20, 1.0, zug, r.uniform(0, 1.6))); phase = np.cumsum((2.6 + .45 * u + .7 * langsam(m, dt, r, .7)) * dt); phase *= round(phase[-1]) / phase[-1]
        tor = np.clip(np.cos(PI2 * phase + r.uniform(0, 6)) * .5 + .5, 0, 1) ** 1.6 * np.clip(1 + .8 * langsam(m, dt, r, .6, 1.4), 0, 3); staerke = (np.clip(u - 1.1, 0, 20) / 4) ** 1.5; rate = 150 * np.clip(u - 1.1, 0, 14) ** 1.3 * (.12 + tor); kraft += rate * staerke ** 2
        anz = r.poisson(rate * dt); j = np.repeat(np.arange(m), anz); t = (j + r.random(anz.sum())) * dt; z = len(t); g = r.uniform(.3, 1); a = g * staerke[j] * gross(r, z, 1.8, 1, 18) * .1
        stoesse(b, r, t, np.clip(lg(r, 3000, .45, z), 700, 12000), r.uniform(.7, 2.2, z), np.clip(lg(r, .0009, .55, z), .0002, .005), a, .00015)
        w = r.random(z) < .05; z2 = int(w.sum()); toene(b, t[w], lg(r, 800, .4, z2), lg(r, 300, .3, z2), a[w] * .8 * r.random(z2), .0005, 0, r.uniform(0, 6, z2))              # dumpfer Anteil dünner Zweige
    h = auf(n, np.sqrt(nd.gaussian_filter1d(kraft, 24, mode='wrap'))); h /= h.max(); bett = rauschen(n, r, lambda f: band(f, 1200, 4300, 9, 9)) * h; i = np.clip(kronenwind(m0, r, U, .25, 1, zug) / .5 - 1, 0, 66).astype(int); aeste = zeitspektrum(n, r, T[i] * band(FB, 90, 1500, 9, 9))
    return spektrum(b / b.std() + .5 * bett / bett.std() + min(.5, .05 * U) * aeste / aeste.std(), weg(achse(n), 14, 7))[None]


def schilf(name, U, sekunden):
    """Halme und Blätter streifen aneinander: längere Reibgeräusche als bei Birkenlaub, dazu hohles Klacken der Halme."""
    r = zufall(name); n = laenge(sekunden); m = rahmen(n, 8); dt = HOP / 8 / SR; b = np.zeros(n); zug = boenzug(m // 8, r, U)
    for k in range(7):
        u = np.interp(np.arange(m) / 8, np.arange(m // 8), kronenwind(m // 8, r, U * r.uniform(.8, 1.2), .22, 1, zug, r.uniform(0, 2))); wiegen = np.clip(1 + .9 * langsam(m, dt, r, .8, 1.6, .35), 0, 4)
        rate = 26 * np.clip(u - .7, 0, 12) ** 1.15 * wiegen; anz = r.poisson(rate * dt); j = np.repeat(np.arange(m), anz); t = (j + r.random(anz.sum())) * dt; z = len(t); st = (np.clip(u - .7, .05, 20) / 4)[j] ** 1.2
        stoesse(b, r, t, np.clip(lg(r, 2700, .45, z), 700, 11000), r.uniform(.6, 1.5, z), np.clip(lg(r, .011, .7, z), .002, .06), st * gross(r, z, 1.7, 1, 12) * .06, lg(r, .006, .5, z))
        z = len(t) // 28; toene(b, r.choice(t, z), lg(r, 760, .35, z), lg(r, 210, .3, z), .16 * r.random(z) ** 2.5, .0004, 0, r.uniform(0, 6, z)); toene(b, r.choice(t, z), lg(r, 1900, .3, z), lg(r, 380, .3, z), .09 * r.random(z) ** 2.5, .0002)
    return spektrum(b, band(achse(n), 180, 9000, 6, 6))[None]


def ohrwind(name, U, sekunden):
    """Druckschwankungen der Turbulenz direkt an der Ohrmuschel: ~U², Eckfrequenz U/Kopfgröße, beide Ohren nur in den großen Wirbeln gleich."""
    r = zufall(name); n = laenge(sekunden); m = rahmen(n); dt = HOP / SR; gem = langsam(m, dt, r, .35, 5 / 6, .10); aus = []; T = []
    for ohr in (0, 1):
        g = .75 * gem + .5 * langsam(m, dt, r, .9) + .42 * langsam(m, dt, r, 5, 1.2); u = np.clip(U * (1 + .33 * g), .4, None); q = np.clip(u, .4, 40)[:, None]; ecke = .35 * q / .17
        A = q ** 2 * (1 + (FB / ecke) ** 2) ** -.62 * band(FB, 28, 1, 18, 0) * (1 + (FB / (55 * q)) ** 2) ** -.7
        A += q ** 3 * .0011 * band(FB, 260, 1700, 9, 9); aus.append(zeitspektrum(n, r, A))
    return np.array(aus)


def knarren(name, i, dick):
    """Stamm schwingt nach einer Bö zurück und reibt am Nachbarn (Haften und Gleiten). Reibgeschwindigkeit = halbe Sinuswelle der Stammschwingung, Pulsfolge und Tonlage folgen ihr;
    dick: 0 = Jungkiefer (1,0 s, helle Eigentöne), 1 = Altkiefer (1,9 s, tief und rau)."""
    r = zufall(f'{name}{i}'); s = (1.0 + .9 * dick) * r.uniform(.8, 1.2); n = int((s + .7) * SR); b = np.zeros(n); grund = (780 - 420 * dick) * r.uniform(.8, 1.25); moden = np.clip(grund * np.cumprod(np.append(1, r.uniform(1.22, 1.62, 8))), 150, 7000)
    bas = (62 - 30 * dick) * r.uniform(.8, 1.25); schief = r.uniform(.8, 1.5); rauh = r.uniform(.10, .24); t = .03 + .06 * s; T = []; A = []; pause = r.uniform(.25, .75) if r.random() < .5 else 9
    while t < s * .97:
        h = np.sin(np.pi * (t / s) ** schief)
        if abs(t / s - pause) > .035: T.append(t); A.append(h ** .7 * r.uniform(.4, 1))                       # kurzes Haften mitten in der Bewegung
        t += lg(r, 1, rauh) / (bas * (.45 + 1.3 * h))
    T, A = np.array(T), np.array(A); h = np.sin(np.pi * (T / s) ** schief)
    for j, f in enumerate(moden): toene(b, T + r.uniform(0, .0005, len(T)), f * (.95 + .09 * h) * lg(r, 1, .012, len(T)), 60 + f * .20, A * (grund / f) ** .6 * r.uniform(.4, 1.2), .0005, 0, r.uniform(0, 6))
    stoesse(b, r, T, lg(r, 1900 - 700 * dick, .35, len(T)), 1.1, .0018, A * .55); stoesse(b, r, T, lg(r, 240, .3, len(T)), .9, .008, A * .16 * dick)
    return spektrum(b, weg(achse(n), 12, 10))[None]


def zeltflattern(name, U, sekunden):
    """Zeltbahn im Wind: Tuchwellen laufen mit rund U*0,35 über die freie Länge, am Umschlagpunkt schlägt der Stoff kurz an."""
    r = zufall(name); n = laenge(sekunden); m = rahmen(n, 8); dt = HOP / 8 / SR; b = np.zeros(n); tuch = np.zeros(n)
    for k in range(4):
        L = r.uniform(.35, 1.1); u = np.interp(np.arange(m) / 8, np.arange(m // 8), kronenwind(m // 8, r, U, .3)); ph = np.cumsum(np.clip(.35 * u / L * (1 + .3 * langsam(m, dt, r, 1.5)), 0, 30) * dt); ph *= round(ph[-1]) / ph[-1]
        t = np.interp(np.arange(1, int(ph[-1])) + r.uniform(-.13, .13, int(ph[-1]) - 1), ph, np.arange(m) * dt); z = len(t); v = np.interp(t, np.arange(m) * dt, u) / U; a = np.clip(v - .72, 0, 2) ** 1.7 * r.random(z) ** 1.2
        stoesse(b, r, t, lg(r, 260 / L ** .5, .25, z), .8, lg(r, .016, .3, z), a * 1.0, .002); stoesse(b, r, t + r.uniform(0, .004, z), lg(r, 1500, .35, z), .7, lg(r, .006, .4, z), a * .55, .0006); toene(b, t, lg(r, 95 / L ** .5, .12, z), 38, a * .8, .003, 0, r.uniform(0, 6, z))
        h = np.clip(u / U, 0, 3) ** 2.2 * (1 + .8 * np.cos(PI2 * ph)); tuch += rauschen(n, r, lambda f: band(f, 350, 2600, 9, 10)) * auf(n, np.clip(h, 0, None))
    return (b / b.std() + .30 * tuch / tuch.std())[None]


# ---------------------------------------------------------------- Wasser

def seegang(U): return 1.264 * max(U, .5) ** .667, .05 * U * min(1, max(0, (U - .9) / 3.2))                                                        # Wellenlänge m, Höhe m bei rund 3 km freier Strecke (spielüberhöht). Dieselben Formeln wie im Wassermaterial nehmen, sonst laufen Bild und Ton auseinander
def takt(U): return (PI2 * seegang(U)[0] / 9.81) ** .5


def wellenfolge(sekunden, T, r, streu=.22):
    """Ankunft und Höhe der Wellen am Ufer, im Kreis: Abstände streuen, hohe Wellen kommen in Gruppen (Rayleigh)."""
    k = max(3, round(sekunden / T)); d = np.exp(r.normal(0, streu, k)); t = (np.cumsum(d) - d[0]) / d.sum() * sekunden + r.uniform(0, T); g = langsam(max(k, 8), 1, r, .12)[:k]; h = np.sqrt(-2 * np.log(1 - r.random(k) * .985)) / 1.25
    return t, np.clip(.45 * h + .55 * np.exp(.45 * g), .08, 2.4)


def schwall(b, r, t, h, lo, hi, auf_s, ab_s, a):
    """Rauschender Wasserschwall: Helligkeit folgt der Welle, zerlegt in viele kurze Stöße statt einer glatten Hüllkurve."""
    for ti, hi_ in zip(t, h):
        z = max(20, int(2200 * (auf_s + ab_s) * (.5 + hi_))); q = r.gamma(2.4, ab_s / 2.4, z) + auf_s * (r.random(z) + r.random(z)) / 2 * r.uniform(.8, 1.6); q0 = np.exp(-q / ab_s)
        stoesse(b, r, ti + q, np.clip(lo + (hi - lo) * q0 * r.random(z) ** .7 * min(1.3, hi_), 120, 14000), r.uniform(.5, 1.1, z), lg(r, .012, .5, z), a * hi_ ** 1.3 * gross(r, z, 2.2, 1, 6) / z ** .5 * (.3 + q0), .004)


def platsch(b, r, t0, a, hohl_mm, blas, dauer, spritz=0, hell=1.0):
    """Etwas trifft aufs Wasser: Schlag, Hohlraum schließt sich und tönt, Blasenschwarm, zurückfallende Tropfen."""
    stoesse(b, r, [t0, t0 + .001], [900 * hell, 2600 * hell], .6, [.010, .005], [a * .8, a * .5], .0008)
    if hohl_mm: k = r.integers(1, 4); blasen(b, r, t0 + .9 * np.sqrt(hohl_mm / 1000 / 9.81) + r.random(k) * .05, hohl_mm * lg(r, 1, .22, k), a * r.uniform(.5, 1, k), .28, .4)
    z = int(blas); t = t0 + r.gamma(1.7, dauer / 4.5, z); R = lg(r, 1.35, .55, z); blasen(b, r, t, R, a * .34 * (R / 1.5) ** .9 * np.exp(-(t - t0) / dauer), .1, 1.8)
    schwall(b, r, [t0], [1.0], 500 * hell, 4200 * hell, .015, dauer * .38, a * .5)
    if spritz: t = t0 + .1 + r.gamma(2.6, .11, spritz); tropfen_fallen(b, r, t, a * .28 * r.random(spritz) ** 1.6)


def tropfen_fallen(b, r, t, a, gross_mm=1.5):
    """Einzelne Tropfen auf Wasser: feines Ticken beim Aufprall, dann meist eine Blase, die hell aufklingt."""
    t = np.atleast_1d(t); z = len(t); a = feld(a, z); stoesse(b, r, t, lg(r, 5200, .3, z), .8, .0006, a * .5); j = r.random(z) < .7; k = int(j.sum()); R = np.clip(lg(r, gross_mm, .38, k), .35, 6); blasen(b, r, t[j] + r.uniform(.012, .035, k), R, a[j] * (R / 1.5) ** .5, .13, .5)


def plaetschern(name, U, sekunden, stellen, hohl, wucht):
    """Kleine Wellen an Granit: jede Stelle hat ihre eigenen Spalten (feste Hohlraumgrößen), Glucksen beim Füllen, Rieseln beim Ablaufen."""
    r = zufall(name); n = laenge(sekunden); b = np.zeros(n); T = takt(U) * 1.25
    for s in range(stellen):
        t, h = wellenfolge(sekunden, T * r.uniform(.9, 1.3), r); g = r.uniform(.4, 1) if s else 1.0; spalten = lg(r, hohl, .38, 3); c = np.zeros(n); schwall(c, r, t, h, 350, 2600, .20, .34, .10 * wucht)
        for ti, hi in zip(t, h):
            for sp in spalten:
                if r.random() < .42 * min(1.4, hi): k = r.integers(1, 4); blasen(c, r, ti + r.uniform(.02, .3) + np.cumsum(r.uniform(.03, .13, k)), sp * lg(r, 1, .16, k), .34 * min(hi, 1.3) * r.uniform(.5, 1, k), .3, .45)
            z = r.poisson(26 * hi); R = lg(r, 1.7, .5, z); blasen(c, r, ti + r.gamma(2, .11, z), R, .20 * hi * (R / 1.7), .1, 2.0)
            z = r.poisson(20 * hi); R = lg(r, 1.05, .42, z); blasen(c, r, ti + .25 + r.gamma(2.2, .2, z), R, .09 * hi * (R / 1.1), .1, 2.0)                      # Ablaufen
            if r.random() < .5 * hi: stoesse(c, r, ti + .05 + r.random() * .05, r.uniform(300, 700), .7, r.uniform(.015, .035), .10 * hi * wucht, .004)
        b += g * spektrum(c, band(achse(n), 70, 9500, 9, 6))
    return (b + .035 * b.std() * rauschen(n, r, lambda f: band(f, 250, 2500, 6, 6)))[None]


def kleine_wellen(name, U, sekunden, stellen):
    """Flaches Ufer: die Welle läuft auf, wird heller, zieht sich zurück; Schaumbläschen zischen aus."""
    r = zufall(name); n = laenge(sekunden); b = np.zeros(n); T = takt(U)
    for s in range(stellen):
        t, h = wellenfolge(sekunden, T * r.uniform(.95, 1.25), r, .16); g = 1.0 if not s else r.uniform(.35, .8); c = np.zeros(n); schwall(c, r, t, h, 260, 1900, .34, .42, .17); schwall(c, r, t + .32, h * .8, 900, 6500, .15, .5, .075)
        for ti, hi in zip(t, h):
            z = r.poisson(70 * hi); R = lg(r, 1.15, .5, z); blasen(c, r, ti + .12 + r.gamma(2.2, .15, z), R, .11 * hi * (R / 1.2), .1, 2.2)
            if r.random() < .5: k = r.integers(1, 3); blasen(c, r, ti + r.uniform(.05, .3, k), lg(r, 7, .4, k), .16 * hi, .25, 1)
            stoesse(c, r, ti + .10 + r.random(3) * .14, r.uniform(80, 180, 3), .8, .05, .05 * hi, .03)
        b += g * c
    return (b + .10 * b.std() * rauschen(n, r, lambda f: band(f, 180, 1500, 6, 7)))[None]


def brandung(name, U, sekunden, stellen):
    """Brechende Wellen am Fels, Höhe und Takt aus dem Windtempo (17 m/s: 0,85 m, 2,3 s). Dumpfer Schlag, heller Bruch, langes Zischen des Schaums, zurückfallende Gischt."""
    r = zufall(name); n = laenge(sekunden); wucht = seegang(U)[1] / .85; m = rahmen(n, 4); dt = HOP / 4 / SR; b = np.zeros(n); T = takt(U); x = np.arange(m) * dt
    for s in range(stellen):
        t, h = wellenfolge(sekunden, T * r.uniform(1, 1.35), r, .25); g = 1.0 if s < 2 else r.uniform(.25, .7); c = np.zeros(n); A = np.zeros((4, m))
        for ti, hi in zip(t, h):
            q = (x - ti) % sekunden; e = hi ** 1.15; an = r.uniform(.07, .2)
            for k, (tau, st) in enumerate(((.16, 1.1), (.34, 1.0), (.75, .62), (1.25, .30))): A[k] += e * st * r.uniform(.7, 1.3) * (1 - np.exp(-(q / (an * (1 + .55 * k))) ** 2)) * np.exp(-q / (tau * wucht ** .5 * (.7 + .4 * hi))) * wucht ** ((.5, .2, 0, -.1)[k])
            z = r.poisson(110 * hi); R = lg(r, 2.2, .7, z); blasen(c, r, ti + r.gamma(1.8, .22, z), R, .12 * e * (R / 2), .1, 2.0)
            k = r.poisson(1.6 * hi); blasen(c, r, ti + r.uniform(0, .15, k), lg(r, 22, .4, k), .5 * e, .2, .7); toene(c, ti + r.uniform(0, .02), r.uniform(48, 95), 20, .45 * e * wucht, .02, 0, r.uniform(0, 6)); stoesse(c, r, ti + r.uniform(.02, .12, 3), r.uniform(90, 260, 3) / wucht ** .4, .8, .06 * wucht ** .4, .35 * e * wucht ** .7, .02)
            z = r.poisson(75 * hi); tz = ti + .3 + r.gamma(2.4, .2, z); stoesse(c, r, tz, lg(r, 3800, .4, z), .9, lg(r, .0025, .5, z), .10 * e * r.random(z) ** 2)
        F = ((60, 420, 6, 9), (180, 1300, 6, 8), (500, 3600, 6, 7), (1800, 8000, 6, 8))
        for k in range(4): zittern = np.clip(1 + .45 * langsam(m, dt, r, 7, 1.0), .05, 3); c += rauschen(n, r, lambda f: band(f, *F[k])) * auf(n, A[k] * zittern) * (.40, .5, .42, .26)[k]
        b += g * spektrum(c, weg(achse(n), 12 + 14 * s))
    return (b + .22 * b.std() * rauschen(n, r, lambda f: band(f, 90, 700, 6, 8)))[None]


def ferne_brandung(name, sekunden):
    """Das Ufer rings um den See in 150 bis 900 m: hunderte Brecher verschmelzen zu einem tiefen, atmenden Rauschen, nur die nächsten Uferstücke lassen noch einzelne Wellen ahnen."""
    r = zufall(name); n = laenge(sekunden); m = rahmen(n); dt = HOP / SR; x = np.arange(m) * dt; teile = []
    for k in range(9):
        t, h = wellenfolge(sekunden, 2.6, r, .3); ab = r.uniform(150, 900); A = np.full(m, .9)
        for ti, hi in zip(t, h): q = (x - ti) % sekunden; A += .55 * hi ** 1.2 * np.exp(-((q - .5) / .55) ** 2)
        teile.append((rauschen(n, r, lambda f: band(f, 70, 750, 9, 7) * weg(f, ab, 25)) * auf(n, A * np.exp(.12 * langsam(m, dt, r, .12))) * (300 / ab) ** .5, k * 40 + r.uniform(-15, 15)))
    return stereo(teile)


def gischt(name, i, wucht):
    """Eine Welle schlägt gegen den Fels: dumpfer Stoß, die Gischt fährt fauchend hoch, eine halbe bis eine Sekunde später prasseln die Tropfen auf Stein und Wasser, der Rest läuft ab."""
    r = zufall(f'{name}{i}'); n = int((2.6 + 1.2 * wucht) * SR); b = np.zeros(n); a = r.uniform(.8, 1.1); t0 = .08
    schwall(b, r, [0.0], [.6], 250, 1500, .10, .10, .35); stoesse(b, r, t0 + np.array([0, .012, .03]), np.array([95, 210, 480]) / (1 + .5 * wucht) * r.uniform(.85, 1.2), .7, [.075, .05, .03], a * np.array([.5 + .5 * wucht, .6, .45]), .006); blasen(b, r, t0 + r.uniform(.02, .12, 3), lg(r, 18, .3, 3), .4 * wucht, .25, .5)
    z = int(1500 + 2500 * wucht); q = r.gamma(2.0, .07 + .05 * wucht, z); stoesse(b, r, t0 + q, np.clip(lg(r, 2600, .5, z) * (1 + .8 * np.exp(-q / .1)), 500, 13000), r.uniform(.5, 1.1, z), lg(r, .009, .5, z), a * .75 * gross(r, z, 2.0, .3, 4) / z ** .5 * np.exp(-q / .45), .003)
    h = .5 + 1.1 * wucht; flug = 2 * np.sqrt(2 * h / 9.81); z = int(260 + 900 * wucht); q = t0 + np.clip(r.normal(flug * .85, flug * .27, z), .12, n / SR - .3 - t0); w = r.random(z) < .55; k = int(w.sum())      # Flugzeit aus der Steighöhe
    stoesse(b, r, q[w], lg(r, 5200, .4, k), .7, lg(r, .0013, .4, k), a * .13 * gross(r, k, 1.8, .15, 1.5), .00005); k = z - k; stoesse(b, r, q[~w], lg(r, 3600, .4, k), .8, .001, a * .07 * r.random(k)); R = lg(r, 1.3, .45, k); blasen(b, r, q[~w] + .015, R, a * .10 * (R / 1.3), .12, 1.5)
    schwall(b, r, [t0 + flug * .9], [.8], 350, 2600, .25, .45, .22); k = int(30 + 30 * wucht); t = t0 + flug + r.gamma(2, .3, k); t = t[t < n / SR - .3]; tropfen_fallen(b, r, t, .10 * r.random(len(t)) ** 1.5); return b[None]


def unterwasser(name, sekunden):
    """Unter der Oberfläche: Grollen der Wellen (nur tiefe Anteile dringen ein), Gluckern einzelner Blasen, Ticken aufsteigender Pflanzenbläschen."""
    r = zufall(name); n = laenge(sekunden); aus = []; m = rahmen(n); dt = HOP / SR; t, h = wellenfolge(sekunden, 1.9, r, .3); c = np.zeros(n)
    for ti, hi in zip(t, h): z = 40; stoesse(c, r, ti + r.gamma(2.5, .25, z), lg(r, 210, .45, z), .8, lg(r, .05, .4, z), .05 * hi * r.random(z), .03)
    for ohr in (0, 1):
        g = np.exp(.32 * langsam(m, dt, r, .3) + .15 * langsam(m, dt, r, 2)); x = rauschen(n, r, lambda f: (1 + (f / 55) ** 2) ** -.62 * band(f, 32, 1400, 12, 14)) * auf(n, g); x += .8 * c / c.std() * .5
        for k in range(int(sekunden / 3.2)): t0 = r.uniform(0, sekunden); z = r.integers(2, 9); blasen(x, r, t0 + np.cumsum(lg(r, .07, .5, z)), lg(r, 5.5, .35, z), 1.0 * r.uniform(.25, 1), .06, .8)
        z = int(5 * sekunden); blasen(x, r, r.uniform(0, sekunden, z), lg(r, 1.4, .3, z), .10, .03, 3); aus.append(x)
    a = np.array(aus); q = a.mean(0); return spektrum(.6 * a + .4 * q, band(achse(n), 30, 2200, 12, 10))


def paddelschlag(name, i):
    r = zufall(f'{name}{i}'); n = int(2.1 * SR); b = np.zeros(n); z = r.uniform(.75, 1.1); platsch(b, r, .03, .5 * z, r.uniform(9, 17), 30, .28, 4, .7)                    # Blatt taucht ein: kurzes Plopp
    t = np.arange(n) / SR; zug = np.exp(-((t - .42) / .20) ** 2); b += .11 * z * zug * rauschen(n, r, lambda f: band(f, 140, 900, 9, 10)) * np.clip(1 + .5 * auf(n, langsam(256, n / SR / 256, r, 8)), 0, 3)
    k = r.integers(16, 40); R = lg(r, 4.2, .5, k); blasen(b, r, .2 + .55 * r.beta(2, 2, k), R, .20 * z * (R / 4), .16, 1.5)                                                # Wirbel zieht Luft mit: Gurgeln
    schwall(b, r, [.72 + r.uniform(-.05, .05)], [.7], 500, 3200, .05, .12, .16 * z); k = r.integers(10, 22); tr = .8 + np.sort(r.gamma(1.6, .22, k)); tropfen_fallen(b, r, tr[tr < 1.95], .15 * z * r.random((tr < 1.95).sum()) ** 1.6, 1.8)
    return b[None]


def schwimmzug(name, i):
    r = zufall(f'{name}{i}'); n = int(2.2 * SR); b = np.zeros(n); t = np.arange(n) / SR; platsch(b, r, .04, .42, r.uniform(12, 24), 70, .4, 10, .75); zug = np.exp(-((t - .55) / .30) ** 2)
    b += .20 * zug * rauschen(n, r, lambda f: band(f, 110, 750, 9, 9)) * np.clip(1 + .6 * auf(n, langsam(256, n / SR / 256, r, 6)), 0, 3); schwall(b, r, [.35 + r.uniform(0, .1), .95], [1, .7], 300, 2600, .12, .3, .28)
    k = r.integers(50, 90); R = lg(r, 3, .6, k); blasen(b, r, .15 + r.gamma(2.5, .2, k), R, .15 * (R / 3), .15, 1.6); k = r.integers(12, 26); tropfen_fallen(b, r, .8 + r.uniform(0, 1.1, k), .13 * r.random(k) ** 1.4); return b[None]


def eintauchen(name, i, groesse):
    """Sprung oder Fisch: der Hohlraum schnürt sich nach rund 0,9*sqrt(Größe/g) ab, tönt tief, dann steigt der Blasenschwarm auf."""
    r = zufall(f'{name}{i}'); s = 1.5 + 2.2 * groesse; n = int(s * SR); b = np.zeros(n); g = groesse; platsch(b, r, .03, .9, 8 + 42 * g, 90 + 500 * g, .35 + .65 * g, int(25 + 120 * g), 1.05 - .35 * g)
    toene(b, .032, r.uniform(150, 190) / (1 + 1.5 * g), 34, .8 * g, .003); stoesse(b, r, [.03, .05], [140, 320], .7, [.07, .05], [.7 * g, .5 * g], .004); schwall(b, r, [.05, .05 + .28 * (1 + g)], [1.2, .9], 350, 5200 - 1500 * g, .04, .25 + .45 * g, .5)
    k = int(40 + 160 * g); R = lg(r, 3 + 3 * g, .6, k); blasen(b, r, .15 + r.gamma(2.2, .12 + .16 * g, k), R, .20 * (R / 4) ** .8, .12, 1.6); return b[None]


def auftauchen(name, i):
    r = zufall(f'{name}{i}'); n = int(2.6 * SR); b = np.zeros(n); schwall(b, r, [.02, .3], [1.3, .8], 400, 3600, .09, .4, .5); platsch(b, r, .08, .35, 15, 120, .5, 30, .8)
    k = 80; t = .25 + r.gamma(1.8, .38, k); t = t[t < 2.4]; tropfen_fallen(b, r, t, .22 * r.random(len(t)) ** 1.3 * np.exp(-t / 1.6)); return b[None]


def atemblasen(name, i):
    """Ausatmen unter Wasser: große Blasen reißen 10 bis 17 mal je Sekunde ab, Radius 6 bis 18 mm."""
    r = zufall(f'{name}{i}'); s = r.uniform(1.1, 1.9); n = int((s + .5) * SR); b = np.zeros(n); t = .03 + np.cumsum(lg(r, .072, .3, 40)); t = t[t < s]; h = np.interp(t / s, (0, .12, .7, 1), (.4, 1, .8, .25)); R = np.clip(lg(r, 10.5, .28, len(t)), 5, 24)
    blasen(b, r, t, R, h, .07, .25); blasen(b, r, t + r.uniform(.004, .02, len(t)), R * .55, h * .5, .07, .5); k = 9 * len(t); blasen(b, r, np.repeat(t, 9) + r.gamma(1.5, .02, k), lg(r, 3.2, .45, k), .16 * np.repeat(h, 9), .06, 1.5)
    q = np.interp(np.arange(n) / SR / s, (0, .1, .8, 1.1), (0, 1, .7, 0)); b += .10 * q * rauschen(n, r, lambda f: band(f, 120, 900, 9, 9)); return spektrum(b, band(achse(n), 40, 2600, 12, 9))[None]


# ---------------------------------------------------------------- Regen

def tropfenarten(R):
    """Tropfen je m² und Sekunde nach Größe (Marshall-Palmer 1948, Atlas 1973)."""
    D = np.array([.5, .7, .9, 1.2, 1.6, 2.1, 2.7, 3.4, 4.2, 5.2]); dD = np.gradient(D); v = 9.65 - 10.3 * np.exp(-.6 * D); return D, v, 8000 * np.exp(-4.1 * R ** -.21 * D) * v * dD


def aufprall(r, wo, D, v, k):
    """Klang eines Tropfens auf dem jeweiligen Untergrund. Anstoßdauer rund D/v: große Tropfen klingen dunkler."""
    b = np.zeros(int(.12 * SR)); fk = np.clip(1100 * v / D, 900, 9000); u = r.uniform
    if wo == 'wasser':
        stoesse(b, r, .001, fk * u(.9, 1.5), .7, .0005 + .0002 * D, .55, .00005)
        if D > 2.5: z = r.integers(2, 6); stoesse(b, r, .01 + r.random(z) * .05, lg(r, 6000, .25, z), .8, .0005, .10)
    elif wo == 'laub':
        stoesse(b, r, .001, fk * u(.5, 1.1), .8, .0008 + .0004 * D, .6, .00015); f = lg(r, 1500 / D ** .35, .33); toene(b, .001, f, f * u(.35, .7), .55, .0002, 0, u(0, 6)); toene(b, .001, f * u(1.7, 2.6), f * u(.7, 1.1), .3, .0001)
    elif wo == 'fels':
        stoesse(b, r, .001, fk * u(1.0, 2.0), .6, .0007 + .0004 * D, .8, .00004); z = r.integers(3, 9); stoesse(b, r, .003 + r.gamma(1.5, .006, z), lg(r, 6800, .3, z), .8, .0006, .16 * r.random(z))
        if D > 2: stoesse(b, r, .001, u(700, 1300), .8, .004, .22)
    elif wo == 'zelt':                                                                                       # gespanntes Tuch: gedämpfte Hautschwingung, innen gehört
        f = np.clip(lg(r, 430 / D ** .25, .28), 170, 1100)
        for q, a in ((1, .8), (1.59, .5), (2.14, .32), (2.65, .2)): toene(b, .001, f * q * u(.97, 1.03), 75 + .22 * f * q, a, .0004, -.8, u(0, 6))
        stoesse(b, r, .001, fk * .55, .7, .0012 + .0004 * D, .5, .0001)
    return b


def regen(name, wo, R, sekunden):
    """Alle Tropfen der Umgebung: Zahl wächst mit dem Abstand, Schalldruck fällt mit 1/r. Die stärksten einzeln, der Rest als dichtes Rauschen."""
    r = zufall(name); n = laenge(sekunden); D, v, fluss = tropfenarten(R); kraft = D ** 2.4 * v; kraft /= kraft.max(); V = 30 if wo in ('laub', 'zelt') else 14; hoechstens = 1.6e6 if wo != 'zelt' else 6e5; f = achse(n); S = np.zeros((2, len(f)), complex); perlen = np.zeros((2, n))
    r0, r1 = (.55, 1.9) if wo == 'zelt' else (.9, 45); am = 1.0
    zahl = lambda am: sum(fl * np.pi * max(0, min(r1, max(r0, kr / am)) ** 2 - r0 ** 2) * (.5 if wo == 'zelt' else 1) * sekunden for fl, kr in zip(fluss, kraft))
    lo, hi = 1e-7, 10.0
    for _ in range(60): am = (lo * hi) ** .5; lo, hi = (am, hi) if zahl(am) > hoechstens else (lo, am)
    rest = 0.0; bettform = np.zeros(len(f)); m = 256; schub = np.exp(.16 * langsam(m, sekunden / m, r, .25))                                                           # der Regen selbst schwankt leicht
    cdf = np.append(0, np.cumsum(schub)); cdf /= cdf[-1]
    for Di, vi, fl, kr in zip(D, v, fluss, kraft):
        rk = min(r1, max(r0, kr / am)); halb = .5 if wo == 'zelt' else 1; k = r.poisson(fl * np.pi * (rk ** 2 - r0 ** 2) * halb * sekunden); ab = np.sqrt(r.uniform(r0 ** 2, rk ** 2, k)) if k else np.zeros(0)
        t = np.interp(r.random(k), cdf, np.linspace(0, 1, m + 1)) * n; s = np.sin(r.uniform(0, PI2, k)); a = kr / np.maximum(ab, r0) * r.uniform(.5, 1.3, k) * r.choice([-1, 1], k); var = r.integers(0, V, k); fern_p = fl * PI2 * kr ** 2 * max(0, np.log(r1 / max(rk, r0))) * halb
        if wo == 'wasser' and k and (Di > 1.9 or .75 < Di < 1.15):                                       # Tropfen um 1 mm schließen Blasen um 14 kHz ein, große Tropfen Blasen von 0,6 bis 3 mm
            w = np.nonzero(r.random(k) < (.5 if Di > 1.9 else .6))[0]; w = w[np.argsort(-np.abs(a[w]))[:60000]]; R = lg(r, .38 + .27 * Di, .42, len(w)) if Di > 1.9 else r.uniform(.2, .3, len(w))
            for o, vz in ((0, -1), (1, 1)): q = zufall(name + 'perlen'); blasen(perlen[o], q, t[w] / SR + r.uniform(.012, .04), R, np.abs(a[w]) * np.sqrt(.5 + .38 * vz * s[w]) * (.8 if Di > 1.9 else .35), .12, .8)
        for j in range(V):
            ir = aufprall(r, wo, Di, vi, j); I = sf.rfft(ir * np.exp(-np.arange(len(ir)) / SR * 12), n); w = var == j
            if fern_p > 0: bettform += np.abs(I) ** 2 * fern_p / V
            if not w.any(): continue
            for o, vz in ((0, -1), (1, 1)): S[o] += sf.rfft(np.bincount(np.minimum(t[w].astype(int), n - 1), a[w] * np.sqrt(.5 + .38 * vz * s[w]), n)) * I
    luft = weg(f, 6 if wo == 'zelt' else 9, 6 if wo == 'laub' else 0)
    for o in (0, 1): S[o] = (S[o] + sf.rfft(r.standard_normal(n)) * np.sqrt(bettform / 2 / SR)) * luft
    a = np.array([sf.irfft(S[0], n), sf.irfft(S[1], n)]) + spektrum(perlen, luft)
    if wo in ('laub', 'zelt'):                                                                               # aus den Kronen fallen große Sammeltropfen
        rate = (6 if wo == 'laub' else 1.6) * (R / 4) ** .4; k = r.poisson(rate * sekunden); t = r.uniform(0, sekunden, k); p = r.uniform(.15, .85, k); staerke = a.std() * 6 * gross(r, k, 1.8, .2, 2.2)
        for o in (0, 1): b = np.zeros(n); g = staerke * np.sqrt(p if o else 1 - p); stoesse(b, r, t, lg(r, 900, .45, k), .8, lg(r, .0035, .3, k), g, .0002); toene(b, t, lg(r, 420 if wo == 'laub' else 230, .45, k), 190, g * .55, .0006); a[o] += b
    return a * auf(n, schub ** .5) if wo != 'zelt' else a


def nachtropfen(name, sekunden):
    """Nach dem Regen: aus den Kronen lösen sich 3 bis 5 mm große Tropfen, treffen Moos (dumpf), Blätter (hell), Pfützen (klingend). Windstöße schütteln Schauer herunter."""
    r = zufall(name); n = laenge(sekunden); m = 512; h = np.exp(.75 * langsam(m, sekunden / m, r, .22)); c = np.append(0, np.cumsum(h)); c /= c[-1]; teile = []
    for s in range(5):
        b = np.zeros(n); k = int(sekunden * 1.7); t = np.interp(r.random(k), c, np.linspace(0, sekunden, m + 1)); a = 1 / np.sqrt(r.uniform(.6, 60, k)); art = r.random(k); w = art < .5; z = int(w.sum())
        stoesse(b, r, t[w], lg(r, 700, .4, z), .8, lg(r, .0045, .3, z), a[w] * .55, .0005); toene(b, t[w], lg(r, 260, .4, z), 170, a[w] * .35, .001); stoesse(b, r, t[w], lg(r, 330, .4, z), .8, .008, a[w] * .3, .001); w = (art >= .5) & (art < .82); z = int(w.sum())
        f = lg(r, 1300, .35, z); stoesse(b, r, t[w], f * 1.8, .8, .0018, a[w] * .55, .0002); toene(b, t[w], f, f * .42, a[w] * .5, .0002); w = art >= .82; tropfen_fallen(b, r, t[w], a[w] * .6, 1.9); teile.append((b, s * 72 + 10))
    return stereo(teile)


def tropfen_einzeln(name, i):
    r = zufall(f'{name}{i}'); b = np.zeros(int(.35 * SR)); art = i % 3
    if art == 0: tropfen_fallen(b, r, [.004], [1.0], r.uniform(1.5, 2.6)); blasen(b, r, .004 + r.uniform(.018, .03), r.uniform(1.6, 3.0), .8, .14, .1)
    elif art == 1: f = lg(r, 1250, .3); stoesse(b, r, .004, f * 1.8, .8, .002, .6, .0002); toene(b, .004, [f, f * 2.2], [f * .42, f], [.6, .3], .0002)
    else: stoesse(b, r, .004, lg(r, 700, .25), .8, .005, .6, .0005); toene(b, .004, lg(r, 260, .3), 170, .35, .001); stoesse(b, r, .004, lg(r, 330, .3), .8, .009, .4, .001)
    return b[None]


# ---------------------------------------------------------------- Donner

def donner(name, i, abstand):
    """Blitzkanal als gewundene Linie aus 0,2-m-Stücken; jedes sendet eine N-Welle. Die Ankunftszeiten ergeben Krachen (Kanalstücke quer zum Hörer) und Rollen von selbst."""
    r = zufall(f'{name}{i}'); H = r.uniform(3500, 5500); quer = r.uniform(1500, 4500) * (1 if abstand > 1500 else .8); schritt = .2; kan = []

    def linie(L, start, richtung, staerke, rauh=1.0):
        k = int(L / 4); f = sf.rfftfreq(k, 4.0); f[0] = 1; e = np.stack([sf.irfft(sf.rfft(r.standard_normal(k)) * np.where(f > 1 / (L * 1.2), f ** -1.32, 0) * rauh, k) for _ in range(3)]); e *= .055 * L / (np.abs(e).max() + 1e-9); e -= e[:, :1]
        fein = nd.gaussian_filter1d(r.standard_normal((3, k)), .7, axis=1) * 1.15; p = np.array(start)[:, None] + np.array(richtung)[:, None] * np.arange(k) * 4 + e + fein; s = np.arange(0, k - 1, schritt / 4)
        m1 = int(len(s) * schritt) + 2; kan.append((np.stack([np.interp(s, np.arange(k), q) + np.interp(s * 4, np.arange(m1), r.normal(0, .30, m1)) for q in p]), staerke, np.interp(s, np.arange(k), langsam(k, 1, r, .02, 1.2)))); return p
    az = r.uniform(0, PI2); w = r.uniform(-.25, .25, 2); u = np.array([w[0], w[1], 1.0]); haupt = linie(H, (abstand, 0, 0), u / np.linalg.norm(u), 1.0); ende = haupt[:, -1]
    linie(quer, ende, (np.cos(az), np.sin(az), r.uniform(-.05, .12)), .75)
    if r.random() < .7: linie(quer * .6, ende, (np.cos(az + 2.4), np.sin(az + 2.4), .05), .5)
    for _ in range(r.integers(3, 7)): j = r.integers(len(haupt[0]) // 5, len(haupt[0]) * 4 // 5); q = r.normal(0, 1, 3); q[2] = -abs(q[2]); linie(r.uniform(150, 900), haupt[:, j], q / np.linalg.norm(q), .3)
    dist = [np.sqrt((p[0]) ** 2 + p[1] ** 2 + (p[2] - 1.7) ** 2) for p, _, _ in kan]; frueh = min(d.min() for d in dist); spaet = max(d.max() for d in dist); dauer = min(28.0, (spaet - frueh) / 343 + (4.5 if abstand > 1500 else 3.5)); n = int(dauer * SR); f = achse(n); S = np.zeros(len(f), complex); grenzen = np.geomspace(frueh * .999, spaet * 1.001, 19); R0 = r.uniform(.35, .6)
    for a, b in zip(grenzen, grenzen[1:]):
        rm = (a * b) ** .5; W = np.zeros(len(f), complex)
        for g in range(5):                                                                                   # fünf Energiestufen: verschieden lange N-Wellen, sonst löschen sich feste Töne aus
            z = np.zeros(n); lo, hi = (-9, -1, -.35, .35, 1, 9)[g:g + 2]
            for (p, st, en), d in zip(kan, dist): w = (d >= a) & (d < b) & (en >= lo) & (en < hi); z += np.bincount(np.minimum(((d[w] - frueh) / 343 * SR + .012 * SR).astype(int), n - 1), st * schritt / d[w], n) if w.any() else 0
            if not z.any(): continue
            TN = .0052 * (R0 / .45) * (rm / 300) ** .15 * (.52, .74, 1, 1.35, 1.9)[g] * lg(r, 1, .06); k = int(TN * SR); welle = np.append(np.linspace(1, -1, k), np.zeros(8)); W += sf.rfft(z) * sf.rfft(nd.gaussian_filter1d(np.pad(welle, 400), max(.5, rm / 1500 * .00008 * SR)), n) * (.6, .8, 1, 1.25, 1.6)[g]       # Hauptton 100 bis 200 Hz (Few 1969), Stoßfront verschleift mit dem Weg
        S += W * weg(f, rm * (1.0 if abstand < 1500 else .8), min(14, abstand / 60))
    x = sf.irfft(S, n)
    for v, st in ((r.uniform(.045, .07), .55), (r.uniform(.11, .17), .32))[:r.integers(1, 3)]: x += st * np.concatenate([np.zeros(int(v * SR)), x])[:n]                                                       # Folgeblitze im selben Kanal
    aus = []; t = np.arange(n) / SR
    for ohr in (0, 1):                                                                                       # Nachhall von Hängen, Wald und Wolken: tiefe Töne bleiben länger
        hall = np.zeros(n)
        for lo, hi, rt in ((25, 90, 7.5), (90, 250, 5.5), (250, 700, 3.2), (700, 2500, 1.5)): q = rauschen(n, r, lambda f: band(f, lo, hi, 18, 18)) * np.exp(-6.9 * t / rt) * (1 - np.exp(-t / .12)); hall += q / np.sqrt((q ** 2).sum()) * (90 / lo) ** .25
        y = spektrum(np.pad(x, (0, n)), sf.rfft(np.pad(hall, (0, n))))[:n]; y *= np.sqrt((x ** 2).sum() / (y ** 2).sum()) * (.42 if abstand < 1500 else .75); aus.append(x + y)
    a = spektrum(np.array(aus), band(f, 48, 12000, 15, 6) * np.clip(f / 100, .4, 40) ** (.42 if abstand < 1500 else .28)); return a * np.interp(t, (0, dauer - 2.5, dauer), (1, 1, 0)) ** 1.5


# ---------------------------------------------------------------- Mücken, Feuer, Holz

def muecke(name, i, sekunden=None):
    """Weibliche Stechmücke: Flügelschlag 380 bis 520 je Sekunde mit vielen Obertönen; Flugbahn um den Kopf bestimmt Lautstärke (1/r) und Tonhöhe."""
    r = zufall(f'{name}{i}'); s = sekunden or r.uniform(3.5, 7.5); n = laenge(s); m = 1024; dt = n / SR / m; p = np.stack([langsam(m, dt, r, .55, 2.6) for _ in range(3)]) * .33; f0 = r.uniform(385, 520)
    if not sekunden: x = np.linspace(-1, 1, m); p = p * .5 + np.stack([x * r.uniform(1.5, 2.6), np.abs(x) ** 1.5 * r.uniform(.8, 2) * r.choice([-1, 1]), x * r.uniform(-.7, .7)])
    ab = np.sqrt((p ** 2).sum(0) + .07 ** 2); v = np.gradient(ab, dt); fr = f0 * (1 - v / 343) * (1 + .011 * langsam(m, dt, r, 2.5, 1.2) + .012 * np.clip(-v, -1, 1)); fr = auf(n, fr) if sekunden else np.interp(np.arange(n) / n * (m - 1), np.arange(m), fr)
    fr = fr * (1 + .0022 * langsam(n, 1 / SR, r, 45, 1.5)); ph = np.cumsum(fr) / SR; ph *= round(ph[-1]) / ph[-1] if sekunden else 1; laut = auf(n, .1 / ab) if sekunden else np.interp(np.arange(n) / n * (m - 1), np.arange(m), .1 / ab); b = np.zeros(n)
    for k in range(1, 17): b += 10 ** (-(0, 3, 8, 9, 14, 15, 19, 21, 25, 27, 30, 32, 35, 37, 40, 42)[k - 1] / 20) * np.sin(PI2 * k * ph + r.uniform(0, 6)) * np.clip(1 + .10 * k ** .5 * langsam(n, 1 / SR, r, 30, 1.5), 0, 3)
    b = b * laut + .012 * laut * rauschen(n, r, lambda f: band(f, 900, 7000, 6, 9)) * (1 + np.sin(PI2 * ph))
    if not sekunden: e = int(.35 * SR); b[:e] *= np.linspace(0, 1, e) ** 2; b[-e:] *= np.linspace(1, 0, e) ** 2
    return b[None]


def mueckenschwarm(name, sekunden):
    """Tanzender Abendschwarm: rund 45 Tiere in 1,5 bis 6 m, Männchen 560 bis 700 Hz, keines hält den Ton genau."""
    r = zufall(name); n = laenge(sekunden); m = 2048; dt = n / SR / m; teile = []
    for i in range(45):
        f0 = r.normal(625, 38) if r.random() < .85 else r.normal(450, 35); fr = auf(n, f0 * (1 + .022 * langsam(m, dt, r, 1.1, 1.4))); ph = np.cumsum(fr) / SR; ph *= round(ph[-1]) / ph[-1]; ab = np.exp(.35 * langsam(m, dt, r, .5, 2)) * r.uniform(1.5, 6)
        x = sum(10 ** (-g / 20) * np.sin(PI2 * k * ph + r.uniform(0, 6)) for k, g in ((1, 0), (2, 5), (3, 10), (4, 13), (5, 17), (6, 20))) * auf(n, 1 / ab); teile.append((x, r.uniform(0, 360)))
    a = stereo(teile) * auf(n, np.exp(.22 * langsam(m, dt, r, .25))); return a + a.std() * .05 * np.array([rauschen(n, r, lambda f: band(f, 1500, 6000, 6, 9)) for _ in (0, 1)])


def feuer(name, D, rate, brausen, sekunden):
    """Holzfeuer: Brausen der Flamme (Flackertakt 1,5/sqrt(D) nach Cetegen), Knackser in Nestern mit Potenzverteilung, seltenes lautes Springen, leises Zischen austretender Gase.
    An zwei echten Lagerfeueraufnahmen geeicht: 9 bis 16 hörbare Knackser je Sekunde, je 4 bis 7 ms, fast nur oberhalb von 3 kHz."""
    r = zufall(name); n = laenge(sekunden); m = rahmen(n, 8); dt = HOP / 8 / SR; b = np.zeros(n); ff = 1.5 / D ** .5; flack = langsam(m, dt, r, ff * 1.6, 1.8, ff * .45); atem = langsam(m, dt, r, .12, 1.5)
    h = np.exp(.38 * flack + .35 * atem); tief = rauschen(n, r, lambda f: (1 + (f / 85) ** 2) ** -.55 * band(f, 32, 420, 12, 10)); mitte = rauschen(n, r, lambda f: band(f, 350, 1800, 6, 8)); b += brausen * (tief * auf(n, h) + .05 * mitte * auf(n, h ** 1.8))
    z = int(sekunden * 3.2); t = r.uniform(0, sekunden, z); stoesse(b, r, t, lg(r, 130, .4, z), .7, lg(r, .035, .35, z), brausen * 1.5 * r.random(z) ** 1.5, .012)                                  # Luftstöße der Flammenzungen (auch in der Vergleichsaufnahme einer Glut)
    akt = np.exp(.9 * langsam(m, dt, r, .15, 1.4)); c = np.append(0, np.cumsum(akt)); c /= c[-1]; k = r.poisson(rate * sekunden / 3.2); mutter = np.interp(r.random(k), c, np.arange(m + 1) * dt); kinder = r.geometric(1 / 3.2, k); t = np.repeat(mutter, kinder) + r.exponential(.045, kinder.sum()) * (r.random(kinder.sum()) < .8); z = z0 = len(t)
    a = gross(r, z, 1.15, .03, 1.0); tau = np.clip(.0014 * (a / .1) ** .3 * lg(r, 1, .45, z), .0003, .008); stoesse(b, r, t, np.clip(lg(r, 7200, .42, z) * (a / .1) ** -.12, 1400, 16000), r.uniform(.5, 1.4, z), tau, a * 1.4, .00003)
    w = a > .10; z = int(w.sum()); f = lg(r, 1250, .5, z); toene(b, t[w], f, f * r.uniform(.25, .6, z), a[w] * .5, .00008, 0, r.uniform(0, 6, z)); stoesse(b, r, t[w], lg(r, 480, .4, z), .8, lg(r, .005, .3, z), a[w] * .45, .0002)
    w = (a > .45) & (r.random(z0) < .5); toene(b, t[w], lg(r, 210, .35, int(w.sum())), 110, a[w] * .5, .0006)                                                                                                              # Stamm springt: Körper im Klang
    zisch = np.clip(langsam(m, dt, r, 1.3, 1.5) - 1.5, 0, 2); b += brausen * .07 * rauschen(n, r, lambda f: band(f, 3800, 9500, 12, 9)) * auf(n, .8 * np.exp(.5 * atem) + .7 * zisch); return spektrum(b, band(achse(n), 28, 14000, 12, 6))[None]


def ast(name, i, dick):
    """Zweig bricht: Fasern reißen in dichter werdender Folge, dann der Bruch (unter 1 ms), das Holzstück klingt kurz nach. Dick (cm) bestimmt die Tonhöhe."""
    r = zufall(f'{name}{i}'); n = int((.35 + .25 * dick) * SR); b = np.zeros(n); tb = .03 + .06 * min(dick, 2) * r.random(); k = r.integers(3, 8 + int(8 * dick)); t = tb - np.sort(r.random(k) ** 2.2)[::-1] * (tb - .003); a = gross(r, k, 1.5, .03, .4); g = 3200 / dick ** .62
    stoesse(b, r, t, np.clip(lg(r, g * 1.4, .4, k), 600, 14000), .9, lg(r, .0008, .4, k), a, .00003); stoesse(b, r, [tb, tb + .0004, tb + .0011], [g * 2.2, g, g * .45], .6, [.0013, .003, .006 * dick ** .4], [1.3, 1.1, .8], .00003)
    mo = g * .42 * np.array([1, 2.76, 5.4]) * lg(r, 1, .06, 3); mo = np.clip(mo, 90, 15000); toene(b, tb, mo, 60 + mo * .13, np.array([.75, .5, .25]), .0001, 0, r.uniform(0, 6, 3))
    k = r.integers(2, 7); t = tb + r.gamma(1.4, .03, k); stoesse(b, r, t, lg(r, g * 1.6, .4, k), 1, .0008, gross(r, k, 1.6, .04, .35))
    if dick > 1.5: k = 14; t = tb + .12 + r.gamma(2, .07, k); stoesse(b, r, t, lg(r, 2600, .4, k), .8, .003, .10 * r.random(k)); tf = tb + r.uniform(.22, .4); toene(b, tf, [85, 160], 60, [.16, .10], .003); stoesse(b, r, [tf, tf + .07], [170, 260], .7, .03, [.22, .12], .003)                       # Ast fällt auf den Waldboden
    return b[None]


def grosser_ast(name, i):
    """Armdicker Ast oder Stamm im Sturm: langes Splittern der Fasern, Bruch, Rauschen durchs Geäst, Aufschlag."""
    r = zufall(f'{name}{i}'); n = int(4.2 * SR); b = np.zeros(n); tb = r.uniform(.35, .8); k = r.integers(30, 70); t = tb - r.exponential(.16, k); t = t[t > .01]; k = len(t); a = gross(r, k, 1.3, .03, .5); stoesse(b, r, t, lg(r, 1500, .5, k), .9, lg(r, .0016, .5, k), a, .00003); f = lg(r, 520, .4, k); toene(b, t, f, f * .3, a * .5, .0002)
    stoesse(b, r, tb + np.array([0, .001, .004, .018]), [3600, 1500, 620, 260], .6, [.003, .007, .014, .035], [1.0, 1.1, 1.0, .8], .00005); mo = np.array([150, 330, 610, 980]) * r.uniform(.8, 1.25); toene(b, tb, mo, 40 + mo * .12, [.5, .45, .3, .2], .0004, 0, r.uniform(0, 6, 4))
    fall = r.uniform(.8, 1.4); z = 420; q = tb + .1 + fall * r.beta(2.2, 1.6, z); stoesse(b, r, q, lg(r, 2700, .45, z), .8, lg(r, .008, .6, z), .10 * gross(r, z, 1.8, .2, 2), .002); k = 9; q = tb + .15 + fall * r.random(k); stoesse(b, r, q, lg(r, 1700, .4, k), .9, .0025, .30 * r.random(k), .00005)                       # streift andere Äste, kleine brechen mit
    te = tb + .15 + fall; stoesse(b, r, [te, te + .01, te + .13, te + .22], [85, 210, 140, 260], .7, [.07, .04, .05, .03], [.8, .5, .3, .2], .003); z = 60; stoesse(b, r, te + r.gamma(1.6, .06, z), lg(r, 1900, .5, z), .8, .004, .09 * gross(r, z, 1.7, .2, 2)); return spektrum(b, weg(achse(n), 25, 12))[None]


def insekt(name, i, f0, dauer):
    """Hummel oder Fliege im Vorbeiflug: Flügelschlag 130 bis 230 je Sekunde, starke Obertöne, kurzes Verharren, Dopplerverschiebung."""
    r = zufall(f'{name}{i}'); n = laenge(dauer * r.uniform(.8, 1.3)); m = 1024; dt = n / SR / m; x = np.linspace(-1, 1, m); weg_ = np.sign(x) * np.abs(x) ** r.uniform(1.2, 2.4) * r.uniform(4, 8); ab = np.sqrt(weg_ ** 2 + r.uniform(.5, 1.2) ** 2 + .2 * langsam(m, dt, r, .8, 2) ** 2); v = np.gradient(ab, dt); g = lambda q: np.interp(np.arange(n) / n * (m - 1), np.arange(m), q)
    fr = f0 * r.uniform(.92, 1.08) * (1 - v / 343) * (1 + .018 * langsam(m, dt, r, 1.6, 1.2)); ph = np.cumsum(g(fr) * (1 + .004 * langsam(n, 1 / SR, r, 40, 1.5))) / SR; b = np.zeros(n)
    for k in range(1, 26): b += 10 ** (-(2.0 * abs(k - 2.5) ** .95 + r.uniform(0, 5)) / 20) * np.sin(PI2 * k * ph + r.uniform(0, 6)) * np.clip(1 + .16 * k ** .5 * langsam(n, 1 / SR, r, 35, 1.5), 0, 3)
    e = np.clip(np.minimum(np.arange(n), n - np.arange(n)) / (.5 * SR), 0, 1) ** 2; return spektrum((b + .15 * rauschen(n, r, lambda f: band(f, 300, 3000, 6, 9))) * g(1 / ab) * e, band(achse(n), 100, 5000, 6, 6))[None]


# ---------------------------------------------------------------- Schritte

def schritt(name, i):
    """Bodenkraft: Ferse (0 s), Ballen (rund 0,13 s), Abstoß (rund 0,48 s). Körner werden dort gezogen, wo sich die Kraft ändert."""
    art = name; r = zufall(f'{name}{i}'); n = int(.95 * SR); b = np.zeros(n); t0 = .012; tb = t0 + r.normal(.128, .014); ta = t0 + r.normal(.46, .03); u = r.uniform; st = u(.85, 1.12); ball = u(.45, .75); x = np.arange(n) / SR

    def zeiten(k, t1=.03, t2=.05, ab=.18): k = max(1, int(k)); w = r.random(k); g = np.where(w < 1 / (1 + ball + ab), t0 + r.exponential(t1, k), np.where(w < (1 + ball) / (1 + ball + ab), tb + r.exponential(t2, k), ta + r.normal(0, .045, k))); return np.clip(g, .002, .85)
    def dumpf(f, d, a, an=.002):                                                                             # Fuß federt auf dem Boden: breiter, rasch gedämpfter Stoß, nur ein Rest davon als Ton
        for q, s_ in ((t0, 1.0), (tb, ball)): f_ = np.array(f) * u(.88, 1.12); toene(b, q, f_, np.array(d) * 1.6, np.array(a) * s_ * st * .28, an, -1.2, r.uniform(-.4, .4, len(f))); stoesse(b, r, q, f_ * 1.15, .75, .55 / np.array(d), np.array(a) * s_ * st * .30, an)
    def sohle(f, q, tau, a, an=.0008): stoesse(b, r, [t0, tb], [f * u(.85, 1.15), f * u(.95, 1.35)], q, [tau, tau * 1.2], [a * st, a * st * ball], an)
    def korn(k, f, sf_, tau, a, alpha=1.5, q=1.0, t1=.03, t2=.05, ab=.18, an=.00003): k = max(1, r.poisson(k)); stoesse(b, r, zeiten(k, t1, t2, ab), np.clip(lg(r, f, sf_, k), 250, 16000), q, np.clip(lg(r, tau, .5, k), .00015, .03), a * st * gross(r, k, alpha, .05, 1.0), an)
    def reiben(lo, hi, a, breite=(.05, .08, .09), hoehe=(1, .7, .5), slo=9, shi=9):
        h = sum(q * u(.35, 1.3) * np.exp(-np.abs((x - c - w * .6 * v) / (w * v)) ** 1.7) for c, w, q, v in zip((t0, tb, ta), breite, hoehe, lg(r, 1, .25, 3))) * np.exp(.55 * langsam(n, 1 / SR, r, 13, 1.3) - .2); b[:] += a * st * h * rauschen(n, r, lambda f: band(f, lo, hi, slo, shi)) * np.clip(1 + .55 * langsam(n, 1 / SR, r, 60, 1.4), 0, 3)

    if art == 'Granit':
        dumpf((88, 172, 260), (48, 62, 90), (.55, .42, .2), .0016); sohle(1250, .7, .0032, .55, .0003); sohle(430, .8, .009, .42); sohle(3600, .7, .0012, .22, .0001); korn(34, 5200, .4, .0008, .32, 1.5, 1.1, .02, .035, .5); reiben(1600, 6500, .018, (.02, .03, .05), (.6, .6, 1))
    elif art == 'NasserFels':
        dumpf((85, 165), (50, 66), (.5, .34), .0022); sohle(950, .7, .006, .42, .0006); sohle(2600, .7, .004, .24, .0004); reiben(900, 5200, .055, (.018, .028, .04), (1, .8, .8)); k = r.integers(20, 40); R = lg(r, 1.05, .45, k); blasen(b, r, zeiten(k, .025, .035, .7), R, .12 * (R / 1.1), .15, 2.6)
        stoesse(b, r, ta + r.uniform(-.02, .03, 9), lg(r, 1900, .35, 9), 1.2, .005, .14 * r.random(9), .002); korn(12, 4800, .35, .0009, .15)
    elif art == 'Moos':
        dumpf((58, 104), (26, 38), (.62, .30), .009); sohle(260, .7, .030, .34, .008); reiben(500, 2300, .045, (.055, .075, .08), (1, .9, .6), 9, 10); korn(75, 1900, .45, .0016, .055, 1.9, .9, .05, .07, .4, .0004); k = r.integers(3, 9); blasen(b, r, zeiten(k, .06, .06, .8), lg(r, 1.7, .35, k), .035, .1, 1.3)
    elif art == 'Nadeln':
        dumpf((62, 118), (30, 44), (.52, .26), .006); sohle(330, .7, .022, .26, .004); reiben(1100, 5600, .040, (.045, .065, .07), (1, .9, .7), 9, 9); korn(240, 3400, .5, .0007, .24, 1.55, 1.2, .040, .060, .45); korn(18, 1500, .35, .002, .20, 1.4, 1.6, .03, .05, .3)
        if r.random() < .35: q = r.choice([t0, tb]) + u(.004, .03); stoesse(b, r, [q, q + .0008], [3400, 1500], .8, [.0012, .004], [.5, .35], .00004); toene(b, q, u(900, 1700), 260, .25, .0001)
    elif art == 'Waldboden':
        dumpf((66, 122, 205), (32, 46, 70), (.62, .42, .18), .004); sohle(420, .7, .017, .40, .0025); reiben(300, 1700, .050, (.04, .06, .07), (1, .8, .5), 8, 9); korn(95, 1250, .5, .0021, .22, 1.6, .9, .035, .055, .3, .0002); korn(26, 4000, .4, .0008, .12, 1.6, 1.1, .03, .05, .4)
    elif art == 'Gras':
        dumpf((60, 110), (30, 42), (.44, .22), .007); sohle(300, .7, .022, .20, .005); reiben(1500, 5200, .105, (.055, .080, .095), (.9, 1, .8), 9, 8); reiben(600, 2200, .035, (.05, .07, .08), (1, .8, .4)); korn(130, 3600, .45, .0016, .13, 1.7, 1.0, .05, .07, .6, .0002)
    elif art == 'Schotter':                                                                                  # Stein gegen Stein: Schallmaximum bei c/(2 pi a), a = Steinradius; Hohlräume tönen um 1 bis 2 kHz
        dumpf((72, 140, 240), (34, 50, 80), (.50, .36, .2), .003); k = r.poisson(190); a_mm = np.clip(lg(r, 7.5, .42, k), 2.5, 24); tz = zeiten(k, .045, .070, .40); am = st * gross(r, k, 1.35, .04, 1.0); stoesse(b, r, tz, np.clip(343 / (PI2 * a_mm / 1000) * .62, 900, 14000), r.uniform(.9, 2, k), .00035 + a_mm * .00011, am * .62, .00003)
        stoesse(b, r, tz, lg(r, 1350, .35, k), 1.3, lg(r, .0035, .4, k), am * .34, .0002); reiben(700, 4200, .055, (.05, .075, .08), (1, .9, .6))
    elif art == 'Holz':
        mo = np.array([96, 188, 305, 470, 690, 980]) * u(.92, 1.09); fe = lg(r, 1, .04, 6); toene(b, t0, mo * fe, 24 + mo * .11, st * np.array([.62, .7, .5, .34, .2, .12]) * r.uniform(.6, 1.2, 6), .0009, 0, r.uniform(-.5, .5, 6)); toene(b, tb, mo * fe * 1.015, 26 + mo * .12, st * ball * np.array([.45, .6, .5, .34, .22, .12]) * r.uniform(.6, 1.2, 6), .0012, 0, r.uniform(-.5, .5, 6))
        sohle(2100, .7, .0024, .55, .0003); sohle(620, .8, .008, .42); sohle(4200, .8, .001, .25, .0001); korn(14, 4200, .4, .0008, .14); reiben(1500, 5200, .010, (.02, .03, .04), (.6, .6, 1))
        if r.random() < .25: tq = ta - .05 + np.cumsum(lg(r, .011, .2, 9)); toene(b, tq, u(520, 800), 130, .10 * np.hanning(11)[1:-1], .0006)
    elif art == 'Wasser':
        n2 = int(1.25 * SR); b2 = np.zeros(n2); platsch(b2, r, .015, .62 * st, u(11, 21), 120, .42, r.integers(14, 28), .85); platsch(b2, r, .015 + u(.12, .17), .30 * st, u(7, 13), 60, .30, 6, .8); schwall(b2, r, [.05, ta], [1.0, .75], 380, 3400, .06, .20, .32 * st)
        k = r.integers(14, 28); tropfen_fallen(b2, r, ta + .05 + r.gamma(1.7, .11, k), .16 * r.random(k) ** 1.3); k = 40; R = lg(r, 4.5, .4, k); blasen(b2, r, .05 + r.gamma(2, .11, k), R, .13 * (R / 4), .15, 1.4); toene(b2, .015, 82, 30, .30, .005); return b2[None]
    return b[None]


# ---------------------------------------------------------------- Verzeichnis

def zufall(name): return np.random.default_rng(zlib.crc32(name.encode()))


K = {}                                                                                                       # Name -> (Kategorie, Lautheit in LUFS, Schleife?, Funktion, Argumente)
def neu(kat, name, lufs, schleife, fn, *arg): K[name] = (kat, lufs, schleife, fn, arg)
for _n, _U, _ti, _s, _L in (('Windstille', .9, .22, 60, -30), ('Saeuseln', 2.2, .13, 60, -25), ('Brise', 5, .13, 66, -23), ('Stark', 9.5, .13, 72, -21), ('Sturm', 17, .13, 78, -19), ('Orkan', 28, .12, 84, -17)):
    neu('Bett_Kiefern', 'Bett_Kiefern_' + _n, _L, True, kiefern, 'Bett_Kiefern_' + _n, _U, _ti, _s, True); neu('Schleife_Kiefer', 'Kiefer_' + _n, _L, True, kiefern, 'Kiefer_' + _n, _U, _ti, _s - 13, False)
for _n, _U, _s, _L in (('Saeuseln', 2.7, 47, -26), ('Brise', 5, 53, -23), ('Stark', 9.5, 57, -21), ('Sturm', 18, 61, -19)): neu('Schleife_Birke', 'Birke_' + _n, _L, True, birke, 'Birke_' + _n, _U, _s)
for _n, _U, _s, _L in (('Saeuseln', 2.7, 43, -26), ('Brise', 5, 49, -24), ('Sturm', 13, 55, -20)): neu('Schleife_Schilf', 'Schilf_' + _n, _L, True, schilf, 'Schilf_' + _n, _U, _s)
for _n, _U, _s, _L in (('Brise', 5, 44, -27), ('Stark', 10, 50, -24), ('Sturm', 18, 56, -21), ('Orkan', 28, 62, -18)): neu('Bett_Ohrwind', 'Ohrwind_' + _n, _L, True, ohrwind, 'Ohrwind_' + _n, _U, _s)
neu('Schleife_Zeltflattern', 'Zelt_Flattern', -23, True, zeltflattern, 'Zelt_Flattern', 11, 45)
for _i, (_h, _st) in enumerate(((13, 3), (19, 3)), 1): neu('Schleife_Fels', f'Fels_Plaetschern_{_i:02d}', -25, True, plaetschern, f'Fels_Plaetschern_{_i:02d}', 2.4, 47 + 6 * _i, _st, _h, 1.0)
neu('Schleife_Glucksen', 'Glucksen', -27, True, plaetschern, 'Glucksen', 1.6, 41, 1, 24, .45)
for _i in (1, 2): neu('Schleife_Ufer', f'Kleine_Wellen_{_i:02d}', -24, True, kleine_wellen, f'Kleine_Wellen_{_i:02d}', 4.5, 45 + 7 * _i, 3)
for _n, _U, _s, _L in (('Stark', 9.5, 57, -21), ('Sturm', 17, 63, -19), ('Orkan', 26, 69, -17)): neu('Schleife_Brandung', 'Brandung_' + _n, _L, True, brandung, 'Brandung_' + _n, _U, _s, 6)
neu('Bett_Ferne_Brandung', 'Ferne_Brandung', -24, True, ferne_brandung, 'Ferne_Brandung', 71)
for _w, _n in (('wasser', 'Wasser'), ('laub', 'Laub'), ('fels', 'Fels'), ('zelt', 'Zelt')):
    for _m, _R, _s, _L in (('Niesel', .6, 43, -30), ('Landregen', 4, 47, -25), ('Starkregen', 32, 53, -20)): neu(('Schleife_' if _w == 'zelt' else 'Bett_') + 'Regen_' + _n, f'Regen_{_n}_{_m}', _L, True, regen, f'Regen_{_n}_{_m}', _w, _R, _s)
neu('Bett_Nachtropfen', 'Nachtropfen', -30, True, nachtropfen, 'Nachtropfen', 58)
neu('Bett_Unterwasser', 'Unterwasser', -25, True, unterwasser, 'Unterwasser', 61)
neu('Schleife_Feuer', 'Feuer_Gross', -23, True, feuer, 'Feuer_Gross', .6, 40, .070, 59); neu('Schleife_Feuer', 'Feuer_Glut', -30, True, feuer, 'Feuer_Glut', .2, 24, .032, 47)
neu('Schleife_Muecken', 'Mueckenschwarm', -32, True, mueckenschwarm, 'Mueckenschwarm', 31); neu('Schleife_Muecken', 'Muecke_Kreisend', -27, True, muecke, 'Muecke_Kreisend', 0, 23)
EINZEL = (('Ruf_Muecke', 'Muecke', 6, -24, muecke, ()), ('Einzel_Tropfen', 'Tropfen', 9, -26, tropfen_einzeln, ()), ('Einzel_Knarren_Duenn', 'Stammknarren_Duenn', 7, -25, knarren, (0,)), ('Einzel_Knarren_Dick', 'Stammknarren_Dick', 7, -24, knarren, (1,)), ('Einzel_Ast_Gross', 'Grosser_Ast', 4, -17, grosser_ast, ()),
    ('Einzel_Gischt', 'Gischt', 8, -20, gischt, (.45,)), ('Einzel_Gischt_Gross', 'Gischt_Gross', 5, -16, gischt, (1.0,)), ('Ruf_Hummel', 'Hummel', 4, -27, insekt, (155, 5.0)), ('Ruf_Fliege', 'Fliege', 4, -29, insekt, (205, 3.0)), ('Schritt_Zweige', 'Zweig', 10, -20, ast, (.7,)), ('Einzel_Ast', 'Ast_Bruch', 6, -17, ast, (2.6,)),
    ('Einzel_Paddel', 'Paddelschlag', 10, -23, paddelschlag, ()), ('Einzel_Schwimmzug', 'Schwimmzug', 8, -22, schwimmzug, ()), ('Einzel_Platsch_Klein', 'Platsch_Klein', 6, -21, eintauchen, (.12,)), ('Einzel_Eintauchen', 'Eintauchen', 4, -16, eintauchen, (1.0,)),
    ('Einzel_Auftauchen', 'Auftauchen', 4, -20, auftauchen, ()), ('Einzel_Atemblasen', 'Atemblasen', 5, -21, atemblasen, ()))
for _kat, _n, _z, _L, _fn, _a in EINZEL:
    for _i in range(1, _z + 1): neu(_kat, f'{_n}_{_i:02d}', _L, False, _fn, _n, _i, *_a)
for _kat, _n, _ab in (('Einzel_Donner_Nah', 'Donner_Nah', (330, 620, 1100)), ('Einzel_Donner_Mittel', 'Donner_Mittel', (1900, 2600, 3300)), ('Einzel_Donner_Fern', 'Donner_Fern', (4300, 5400, 6500, 7800))):
    for _i, _d in enumerate(_ab, 1): neu(_kat, f'{_n}_{_i:02d}', {'Nah': -14, 'Mittel': -19, 'Fern': -24}[_n[7:]], False, donner, _n, _i, _d)
SCHRITTE = dict(Granit=-25, NasserFels=-25, Moos=-30, Nadeln=-26, Waldboden=-26, Gras=-26, Schotter=-21, Holz=-22, Wasser=-21)
for _n, _L in SCHRITTE.items():
    for _i in range(1, 13 if _n == 'Schotter' else 11): neu('Schritt_' + _n, f'Schritt_{_n}_{_i:02d}', _L, False, schritt, _n, _i)


def begrenze(x, grenze, schleife):
    """Weicher Begrenzer mit 4 ms Vorschau, bei Schleifen im Kreis."""
    art = 'wrap' if schleife else 'nearest'; k = int(.004 * SR) | 1; g = np.minimum(1, grenze / np.maximum(np.abs(x).max(0), 1e-9)); g = nd.minimum_filter1d(g, k, mode=art); g = nd.gaussian_filter1d(g, k / 5, mode=art, truncate=2.5); return x * np.minimum(g, 1)


def fertig(name, ziel):
    """Rechnen, Lautheit einstellen, Spitzen unter -1 dBTP, Ausklang kürzen, schreiben."""
    kat, lufs, schleife, fn, arg = K[name]; t = time.time(); x = np.atleast_2d(np.asarray(fn(*arg), float)); assert np.isfinite(x).all(), name; x = x if schleife else np.pad(x, ((0, 0), (SR // 4, SR // 2))); f = achse(x.shape[1]); x = spektrum(x, band(f, 22, 20500, 24, 60))
    if not schleife:
        h = np.abs(spektrum(x, band(f, 60, 20000, 24, 24))).max(0); laut = np.nonzero(h > h.max() * 10 ** (-50 / 20))[0]; anf = max(0, laut[0] - int(.002 * SR)); x = x[:, anf:min(x.shape[1], laut[-1] + int(.05 * SR))]; e = min(int(.04 * SR), x.shape[1] // 4); x[:, -e:] *= np.cos(np.linspace(0, np.pi / 2, e)) ** 2; a = int(.0015 * SR); x[:, :a] *= np.linspace(0, 1, a)
        if fn in (schritt, ast, tropfen_einzeln): lufs += float(zufall(name + 'pegel').normal(0, 1.0))        # Schritte sind nie gleich laut
    x = x * 10 ** ((lufs - lautheit(x, schleife)[0 if schleife else 1]) / 20); hoechst = 10 ** (-1.2 / 20); s = 10 ** (spitze(x) / 20)
    if s > hoechst * 2: x *= hoechst * 2 / s                                                                 # höchstens 6 dB wegbegrenzen, sonst leiser
    if s > hoechst: x = begrenze(x, hoechst * .97, schleife); s = 10 ** (spitze(x) / 20); x *= min(1, hoechst / s)
    eintrag = dict(kategorie=kat, schleife=schleife, kanaele=x.shape[0], sekunden=round(x.shape[1] / SR, 3), lufs=round(lautheit(x, schleife)[0 if schleife else 1], 1), spitze=round(20 * np.log10(np.abs(x).max()), 1))
    r = zufall(name + 'dither'); d = r.random(x.shape) - r.random(x.shape); y = np.clip(np.round(x * 32767 + d), -32768, 32767).astype('<i2'); p = pathlib.Path(ziel) / kat; p.mkdir(parents=True, exist_ok=True)
    with wave.open(str(p / f'{name}.wav'), 'wb') as w: w.setnchannels(y.shape[0]); w.setsampwidth(2); w.setframerate(SR); w.writeframes(y.T.tobytes())
    return name, eintrag, time.time() - t


def hauptlauf():
    sys.stdout.reconfigure(encoding='utf-8'); o = argparse.ArgumentParser(description='Naturklänge rechnen'); o.add_argument('--ziel', default='./klaenge'); o.add_argument('--kerne', type=int, default=7); o.add_argument('was', nargs='*', default=['alle'])
    o = o.parse_args(); w = o.was or ['alle']; ziel = pathlib.Path(o.ziel)
    if w == ['liste']: print('\n'.join(f'{k:28s} {v[0]}' for k, v in K.items())); return
    namen = [k for k in K if w == ['alle'] or any(q in k or q in K[k][0] for q in w)]; namen.sort(key=lambda k: not K[k][2]); t = time.time()
    if not namen: print('kein Klang heißt so, siehe: liste'); return
    ziel.mkdir(parents=True, exist_ok=True); vz = ziel / 'verzeichnis.json'; V = json.loads(vz.read_text(encoding='utf-8')) if vz.exists() else {}
    with ProcessPoolExecutor(min(o.kerne, len(namen))) as p:
        for n, e, d in p.map(functools.partial(fertig, ziel=str(ziel)), namen): V[n] = e; print(f"{n:28s} {e['sekunden']:6.2f} s  {e['kanaele']} Kanal  {e['lufs']:6.1f} LUFS  gerechnet in {d:5.1f} s", flush=True)
    V = {k: V[k] for k in K if k in V}; vz.write_text(json.dumps(V, indent=0, ensure_ascii=False), encoding='utf-8')
    print(f'{len(namen)} Klänge in {time.time() - t:.0f} s, Verzeichnis: {len(V)}')


if __name__ == '__main__': hauptlauf()
