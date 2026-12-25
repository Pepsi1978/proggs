# -*- coding: utf-8 -*-
"""Wettermodell für Spiele und Animationen: Großwetter, Fronten, Gewitter, Tagesgang, Böen, Blitze an EINEM Ort.
Reines Python, nur Standardbibliothek, deterministisch (kein gespeicherter Wetterzustand, beliebig vor- und zurückspulbar).

    wetter(startwert, spielzeit, echtzeit=None, eingriffe=())  -> dict mit allen Größen
    erzwinge(name, ab, dauer=None, zeitraffer=1.0)             -> ein Eingriff (in eine Liste legen, mitspeichern)
    ort_setzen(breite=..., laenge=..., start=..., ...)         -> anderer Ort, anderes Startdatum, anderes Klima

spielzeit = Sekunden SPIELzeit seit START (Großwetter, Tagesgang, Lebenszyklen).
echtzeit  = Sekunden WIRKLICH gespielte Zeit (Böen, Blitze, Donner). Ohne Angabe = spielzeit.
            So zappelt der Wind bei einem 30-Minuten-Tag nicht 48-mal zu schnell.

Aufbau, von langsam nach schnell:
  1 Großwetterlage (Markow-Kette: hoch, flach, west, trog)
  2 Druckfeld: Grundwind der Lage + wandernde Tiefs (Gauß) + Frontrinnen -> geostrophischer Wind
  3 Fronten (Stundenkurven) und Zellen (Gewitter, Schauer: Minutenkurven + Zugbahn)
  4 Tagesgang: Sonne, Temperatur, Quellwolken, Seewind, Nachtruhe, Nebel
  5 Böen (Kaimal-Spektrum + Böenstöße) und Blitze in Echtzeit
Alle Kurven stehen als Stützpunktlisten da (in Unreal: CurveTable). Zufall nur über hash32.
Herleitung, Quellen und Prüfung: ../naturwelt-wettersystem.md. Prüfprogramm: wettermodell_pruefung.py

Voreinstellung: sommergrünes Westwindklima, Binnenland in Südwestschweden (Beispielpunkt 58° N, 13° O, grob gerundet).
Für einen anderen Ort mindestens anpassen: ort_setzen(), REGIME (Lagen), SAISON, SEEWIND. Nur der SOMMER ist geprüft.
"""
import math, datetime as dt, sys, os

# ---------------------------------------------------------------- Ort und Klima (Beispielwerte, über ort_setzen() ändern)
BREITE, LAENGE = 58.0, 13.0                          # Grad Nord, Grad Ost (grob gerundeter Beispielpunkt)
ZEITZONE = 1.0                                       # Normalzeit gegen UTC in Stunden; Sommerzeit kommt von selbst dazu
START = dt.datetime(2025, 6, 1)                      # spielzeit 0 = Mitternacht Ortszeit an diesem Tag
RHO = 1.2                                            # Luftdichte kg/m³
F_COR = 2 * 7.2921e-5 * math.sin(math.radians(BREITE))
Z0_ORT = 0.05                                        # Rauigkeit in m: freie Stelle zwischen Wasser und Wald. Offene See 0,0002, Wiese 0,03, Wald 1
T_SEE = {'sommer': 19.0, 'herbst': 10.0, 'winter': 1.0, 'fruehling': 8.0}   # Oberflächentemperatur eines kleinen Sees, Schätzung
KLIMA_T = (6.2, 10.6, 200)                           # Tagesmittel: Jahresmittel °C, halbe Jahresspanne K, wärmster Tag im Jahr
SEEWIND_AUS = 230.0                                  # Richtung, aus der der Seewind kommt (Küste liegt dort)

def ort_setzen(breite=None, laenge=None, start=None, zeitzone=None, z0=None, t_see=None, klima_t=None, seewind_aus=None):
    """Ort, Startdatum und Klima ändern. Leert alle Zwischenspeicher, denn Kette und Ereignisse hängen davon ab."""
    global BREITE, LAENGE, START, ZEITZONE, F_COR, Z0_ORT, T_SEE, KLIMA_T, SEEWIND_AUS
    if breite is not None: BREITE = float(breite); F_COR = 2 * 7.2921e-5 * math.sin(math.radians(BREITE))
    if laenge is not None: LAENGE = float(laenge)
    if start is not None:
        START = dt.datetime.fromisoformat(start) if isinstance(start, str) else start
        if START.hour or START.minute or START.second: raise ValueError('START muss auf Mitternacht liegen')
    if zeitzone is not None: ZEITZONE = float(zeitzone)
    if z0 is not None: Z0_ORT = float(z0)
    if t_see is not None: T_SEE = dict(T_SEE, **t_see)
    if klima_t is not None: KLIMA_T = tuple(klima_t)
    if seewind_aus is not None: SEEWIND_AUS = float(seewind_aus)
    for c in (_KETTEN, _SYSTEME, _GEZWUNGEN, _NASS): c.clear()

# ---------------------------------------------------------------- Zufall, Kurven
def hash32(*zahlen):
    x = 0x9E3779B9
    for z in zahlen:
        x = ((x ^ (z & 0xFFFFFFFF)) * 0x85EBCA6B) & 0xFFFFFFFF
        x ^= x >> 13
        x = (x * 0xC2B2AE35) & 0xFFFFFFFF
        x ^= x >> 16
    return x

def zf(*z): return hash32(*z) / 4294967296.0
def gleich(a, b, *z): return a + (b - a) * zf(*z)
def normal(*z):
    return math.sqrt(-2 * math.log(1 - zf(*z, 7001))) * math.cos(2 * math.pi * zf(*z, 7002))
def poisson(lam, *z):
    r, p, s, k = zf(*z), math.exp(-lam), math.exp(-lam), 0
    while r > s and k < 30:
        k += 1; p *= lam / k; s += p
    return k
def wahl(paare, r):
    s = 0.0
    for name, p in paare:
        s += p
        if r < s: return name
    return paare[-1][0]

def klemm(x, a, b): return a if x < a else b if x > b else x
def mix(a, b, t): return a + (b - a) * t
def weich(x, a, b):
    t = klemm((x - a) / max(b - a, 1e-9), 0.0, 1.0)
    return t * t * (3 - 2 * t)
def kurve(x, p):
    if x <= p[0][0]: return p[0][1]
    if x >= p[-1][0]: return p[-1][1]
    for (a, fa), (b, fb) in zip(p, p[1:]):
        if x <= b: return fa + (fb - fa) * (x - a) / (b - a)
    return p[-1][1]
def rauschen(saat, kanal, t, periode):
    """Glattes Werterauschen -1..1."""
    x = t / periode
    i = math.floor(x); f = x - i
    a = zf(saat, kanal, i) * 2 - 1; b = zf(saat, kanal, i + 1) * 2 - 1
    return a + (b - a) * f * f * f * (f * (f * 6 - 15) + 10)

# ---------------------------------------------------------------- Kalender und Sonne
def datum(t_h): return START + dt.timedelta(hours=t_h)
def jahrestag(t_h): return datum(t_h).timetuple().tm_yday
def ortsstunde(t_h): return t_h % 24.0                 # START liegt um Mitternacht

def _sonnenwerte(doy):
    g = 2 * math.pi / 365 * (doy - 1)
    eot = 229.18 * (.000075 + .001868 * math.cos(g) - .032077 * math.sin(g) - .014615 * math.cos(2 * g) - .040849 * math.sin(2 * g))
    dek = .006918 - .399912 * math.cos(g) + .070257 * math.sin(g) - .006758 * math.cos(2 * g) + .000907 * math.sin(2 * g)
    versatz = ZEITZONE + (1.0 if 88 <= doy < 299 else 0.0)   # Sommerzeit, grob (Ende März bis Ende Oktober)
    mittag = 12 - LAENGE / 15 - eot / 60 + versatz     # wahrer Mittag in Ortszeit
    return dek, mittag

def sonnenhoehe(t_h):
    dek, mittag = _sonnenwerte(jahrestag(t_h))
    hw = math.radians(15 * (ortsstunde(t_h) - mittag)); b = math.radians(BREITE)
    return math.degrees(math.asin(math.sin(b) * math.sin(dek) + math.cos(b) * math.cos(dek) * math.cos(hw)))

def sonnenazimut(t_h):
    dek, mittag = _sonnenwerte(jahrestag(t_h))
    hw = math.radians(15 * (ortsstunde(t_h) - mittag)); b = math.radians(BREITE)
    return math.degrees(math.atan2(-math.sin(hw) * math.cos(dek), math.sin(dek) * math.cos(b) - math.cos(dek) * math.cos(hw) * math.sin(b))) % 360

def auf_unter(doy):
    dek, mittag = _sonnenwerte(doy); b = math.radians(BREITE)
    c = (math.sin(math.radians(-.833)) - math.sin(b) * math.sin(dek)) / (math.cos(b) * math.cos(dek))
    h = math.degrees(math.acos(klemm(c, -1, 1))) / 15
    return mittag - h, mittag + h

# ---------------------------------------------------------------- Klima und Jahreszeiten
def t_klima(doy):
    """Tagesmitteltemperatur im 30-Jahres-Mittel (Beispielwerte: Juni 15, Juli 16,5, Aug. 15,8, Jan. -4)."""
    mittel, spanne, tag = KLIMA_T
    return mittel + spanne * math.cos(2 * math.pi * (doy - tag) / 365)

_SAISONPUNKTE = ('winter', 15), ('fruehling', 105), ('sommer', 196), ('herbst', 288)
SAISON = {  # Faktoren. NUR Sommer ist gegen Klimadaten geprüft, der Rest sind Startwerte.
    'sommer':    dict(vg=1.0,  sturm=.018, gewitter=1.0, konvektion=1.0, nebel=1.0, brise=1.0, cu=1.0, amp=1.0,  hoch=1.0, flach=1.0, west=1.0, trog=1.0),
    'herbst':    dict(vg=1.35, sturm=.14, gewitter=.15, konvektion=.6,  nebel=2.2, brise=.2,  cu=.7,  amp=.65,  hoch=.8,  flach=.4,  west=1.4, trog=1.0),
    'winter':    dict(vg=1.45, sturm=.16, gewitter=.02, konvektion=.3,  nebel=1.4, brise=0.0, cu=.2,  amp=.35,  hoch=.9,  flach=.15, west=1.5, trog=1.0),
    'fruehling': dict(vg=1.2,  sturm=.08, gewitter=.3,  konvektion=.9,  nebel=1.0, brise=.6,  cu=.9,  amp=1.15, hoch=1.1, flach=.5,  west=1.0, trog=1.0),
}
def saison(doy):
    pts = [('herbst', 288 - 365)] + list(_SAISONPUNKTE) + [('winter', 15 + 365)]
    for (a, da), (b, db) in zip(pts, pts[1:]):
        if da <= doy <= db:
            t = (doy - da) / (db - da)
            d = {k: mix(SAISON[a][k], SAISON[b][k], t) for k in SAISON[a]}
            d['t_see'] = mix(T_SEE[a], T_SEE[b], t)
            return d
    d = dict(SAISON['winter']); d['t_see'] = T_SEE['winter']; return d

# ---------------------------------------------------------------- Großwetterlagen
REGIME = {
    'hoch':  dict(dauer=(48, 190), p=1020.0, vg=(2.0, 6.0), richt=((265, .34), (220, .2), (100, .22), (15, .24)), t=1.0,  td=-1.3, cu=.36, sc=.24, ci=.28, ac=.14, dunst=.22, amp=6.2, nebel=.22),
    'flach': dict(dauer=(30, 96),  p=1011.0, vg=(1.5, 4.5), richt=((150, .42), (195, .28), (90, .2), (40, .1)),  t=2.2,  td=2.8,  cu=.48, sc=.24, ci=.34, ac=.26, dunst=.55, amp=5.8, nebel=.24),
    'west':  dict(dauer=(48, 170), p=1014.0, vg=(3.8, 8.0), richt=((250, .45), (215, .28), (290, .27)),          t=-.4,  td=.3,   cu=.58, sc=.76, ci=.36, ac=.48, dunst=.08, amp=4.4, nebel=.05),
    'trog':  dict(dauer=(24, 72),  p=1008.0, vg=(4.2, 8.2), richt=((300, .5), (345, .35), (30, .15)),            t=-1.9, td=-2.0, cu=.74, sc=.34, ci=.14, ac=.18, dunst=.0,  amp=4.4, nebel=.05),
}
FOLGE = {
    'hoch':  (('flach', .35), ('west', .55), ('trog', .10)),
    'flach': (('west', .50), ('hoch', .30), ('trog', .20)),
    'west':  (('hoch', .42), ('trog', .30), ('flach', .13), ('west', .15)),
    'trog':  (('hoch', .50), ('west', .40), ('flach', .10)),
}
HG_FELDER = ('p', 'vg_o', 'vg_n', 't', 'td', 'cu', 'sc', 'ci', 'ac', 'dunst', 'amp')
_KETTEN = {}

def kette(saat, bis_h):
    k = _KETTEN.setdefault(saat, [])
    while not k or k[-1]['bis'] <= bis_h:
        n = len(k)
        von = -4600.0 if n == 0 else k[-1]['bis']          # Kette beginnt rund 190 Tage vor START
        sai = saison(jahrestag(von))
        if n == 0:
            typ = wahl((('hoch', .4), ('west', .45), ('flach', .15)), zf(saat, 100, n))
        else:
            paare = [(a, p * sai[a]) for a, p in FOLGE[k[-1]['typ']]]
            s = sum(p for _, p in paare)
            typ = wahl([(a, p / s) for a, p in paare], zf(saat, 100, n))
        d = REGIME[typ]
        dauer = gleich(*d['dauer'], saat, 101, n)
        richtung = wahl(d['richt'], zf(saat, 102, n)) + gleich(-20, 20, saat, 103, n)
        u = gleich(*d['vg'], saat, 104, n) * sai['vg']
        r = dict(nr=n, typ=typ, von=von, bis=von + dauer,
                 p=d['p'] + 3.0 * normal(saat, 105, n), vg_o=-u * math.sin(math.radians(richtung)), vg_n=-u * math.cos(math.radians(richtung)),
                 t=d['t'] + 1.2 * normal(saat, 106, n), td=d['td'] + .9 * normal(saat, 107, n),
                 cu=klemm(d['cu'] * gleich(.35, 1.5, saat, 108, n) * sai['cu'], 0, .85), sc=klemm(d['sc'] * gleich(.3, 1.6, saat, 109, n), 0, .9),
                 ci=klemm(d['ci'] * gleich(0, 2.0, saat, 110, n), 0, .85), ac=klemm(d['ac'] * gleich(0, 2.0, saat, 111, n), 0, .7),
                 dunst=d['dunst'], amp=d['amp'] * sai['amp'])
        k.append(r)
    return k

def _regime_index(k, t_h):
    lo, hi = 0, len(k) - 1
    while lo < hi:
        m = (lo + hi) // 2
        if k[m]['bis'] <= t_h: lo = m + 1
        else: hi = m
    return lo

def _regime_werte(r, t_h):
    w = {f: r[f] for f in HG_FELDER}
    if r['typ'] == 'hoch':                             # alterndes Hoch: wärmer, schwüler, dunstiger
        alter = klemm((t_h - r['von']) / 24, 0, 6)
        w['t'] += min(2.2, .5 * alter) - .6
        w['td'] += min(1.8, .35 * alter)
        w['dunst'] = min(.8, w['dunst'] + .08 * alter)
    return w

def hintergrund(saat, t_h):
    k = kette(saat, t_h + 96)
    i = _regime_index(k, t_h); r = k[i]
    w = _regime_werte(r, t_h)
    if i > 0 and t_h - r['von'] < 7:
        a = weich(t_h, r['von'] - 7, r['von'] + 7); v = _regime_werte(k[i - 1], t_h)
        w = {f: mix(v[f], w[f], a) for f in HG_FELDER}
    elif r['bis'] - t_h < 7:
        a = weich(t_h, r['bis'] - 7, r['bis'] + 7); v = _regime_werte(k[i + 1], t_h)
        w = {f: mix(w[f], v[f], a) for f in HG_FELDER}
    return w, i, r

# ---------------------------------------------------------------- Lebensläufe
# Zellen: Zeit in MINUTEN, 0 = Böenfront/Kern erreicht den Ort. Werte 0..1 vom Höchstwert.
WAERMEGEWITTER = dict(
    turm=((-330, 0), (-210, .3), (-120, .65), (-50, 1), (30, 1), (65, .45), (140, 0)),
    amboss=((-180, 0), (-105, .2), (-55, .65), (-12, .92), (40, .75), (100, .3), (190, 0)),
    cb=((-85, 0), (-55, .12), (-30, .5), (-10, .88), (0, 1), (28, .92), (50, .5), (85, .15), (135, 0)),
    regen=((-12, 0), (-9, .012), (-2, .035), (1, .45), (4, 1), (11, .8), (18, .48), (30, .18), (48, .06), (70, .02), (90, 0)),
    boe=((-3, 0), (-.5, .35), (1, .95), (4, 1), (10, .72), (20, .38), (40, .1), (60, 0)),
    stille=((-38, 0), (-20, .6), (-8, .85), (-2.5, .8), (0, 0)),
    kalt=((-3, 0), (1, .35), (5, .8), (12, 1), (45, .85), (100, .5), (180, .2), (270, 0)),
    druck=((-65, 0), (-28, -.55), (-4, -.5), (2, 1), (12, .85), (30, .25), (58, -.3), (110, 0)),
    blitz=((-55, 0), (-40, .05), (-22, .28), (-6, .7), (3, 1), (14, .85), (28, .42), (45, .14), (70, .025), (90, 0)))
FRONTGEWITTER = dict(
    turm=((-420, 0), (-240, .25), (-90, .7), (-30, 1), (40, .9), (100, .3), (180, 0)),
    amboss=((-300, 0), (-150, .35), (-60, .8), (-15, 1), (60, .9), (140, .4), (240, 0)),
    cb=((-70, 0), (-40, .15), (-18, .6), (-5, .95), (0, 1), (35, .9), (70, .5), (120, .1), (160, 0)),
    regen=((-9, 0), (-5, .02), (-1, .1), (2, .8), (6, 1), (15, .65), (28, .3), (50, .13), (90, .08), (130, .03), (165, 0)),
    boe=((-6, 0), (-2, .25), (1, 1), (6, .9), (15, .55), (35, .25), (70, .1), (100, 0)),
    stille=((-20, 0), (-10, .35), (-4, .4), (-1, 0)),
    kalt=((-4, 0), (2, .5), (10, 1), (60, .7), (150, .3), (240, 0)),
    druck=((-90, 0), (-30, -.6), (-6, -.7), (3, 1), (20, .7), (60, -.4), (140, 0)),
    blitz=((-60, 0), (-45, .06), (-25, .3), (-8, .75), (3, 1), (20, .8), (40, .35), (70, .12), (110, .03), (130, 0)))
SCHAUER = dict(
    turm=((-90, 0), (-45, .55), (-10, .9), (10, .8), (35, .3), (70, 0)),
    amboss=((-60, 0), (-20, .15), (20, .2), (60, 0)),
    cb=((-28, 0), (-14, .35), (-4, .85), (4, 1), (13, .7), (26, .15), (38, 0)),
    regen=((-3, 0), (-1, .12), (2, .85), (5, 1), (10, .6), (16, .25), (26, .05), (32, 0)),
    boe=((-4, 0), (-1, .5), (2, 1), (7, .6), (14, .25), (24, 0)),
    stille=((-10, 0), (-5, .25), (-1, 0)),
    kalt=((-2, 0), (4, .8), (10, 1), (30, .6), (80, 0)),
    druck=((-20, 0), (-6, -.2), (3, .4), (18, 0)),
    blitz=((0, 0), (1, 0)))
ZELLTYP = dict(  # leben, Regenradius, Windradius, Himmelsradius (km), Vorlauf, Nachlauf (min)
    waerme=dict(leben=WAERMEGEWITTER, rr=4.5, rw=10.0, rs=20.0, vor=330, nach=270),
    front=dict(leben=FRONTGEWITTER, rr=40.0, rw=60.0, rs=60.0, vor=420, nach=240),
    schauer=dict(leben=SCHAUER, rr=2.8, rw=5.0, rs=9.0, vor=90, nach=80))

def phase_zelle(typ, m):
    if typ == 'schauer':
        return ('Schauer: Quellwolke wächst heran' if m < -12 else 'Schauer: Regenvorhang naht' if m < -1 else
                'Schauer' if m < 16 else 'Schauer zieht ab' if m < 32 else 'Schauer vorbei, Aufklaren')
    if typ == 'front':
        return ('Frontgewitter: schwülwarm, Druck fällt' if m < -90 else 'Frontgewitter: Aufzug, Amboss, ferner Donner' if m < -15 else
                'Frontgewitter: Böenwalze' if m < -1 else 'Frontgewitter: Böenfront' if m < 4 else
                'Frontgewitter: Höhepunkt' if m < 35 else 'Frontgewitter: Nachregen, Blitze seltener' if m < 110 else 'Frontgewitter vorbei: kühl und klar')
    return ('Wärmegewitter: Vorboten, Schwüle, Türme wachsen' if m < -60 else 'Wärmegewitter: Aufzug, Amboss, ferner Donner' if m < -20 else
            'Wärmegewitter: Stille vor der Böenfront' if m < -2 else 'Wärmegewitter: Böenfront' if m < 5 else
            'Wärmegewitter: Höhepunkt' if m < 30 else 'Wärmegewitter: Abzug, Regen und Blitze lassen nach' if m < 75 else
            'Wärmegewitter vorbei: Abkühlung, Dunst, Aufklaren')

# Fronten: Zeit in STUNDEN, 0 = Bodenfront am Ort. regen = Anteil vom Höchstwert.
FRONT = dict(
    warm=dict(v=8.0, w=70e3, amp=2.2, regen_max=2.9, vor=20, nach=4,
              ci=((-22, 0), (-17, .35), (-12, .65), (-8, .5), (-4, .15), (0, 0)),
              cs=((-15, 0), (-11, .75), (-7.5, .9), (-4, .55), (-1, .2), (1, 0)),
              ast=((-10, 0), (-7, .65), (-4.5, .95), (-1.5, .6), (1, .1), (2, 0)),
              ac=((-13, 0), (-9, .25), (-6, .1), (0, 0)),
              ns=((-6.5, 0), (-4.5, .6), (-2.5, 1), (0, .9), (1, .35), (2.5, 0)),
              regen=((-7, 0), (-5.5, .15), (-3, .65), (-1, 1), (0, .6), (.8, .1), (1.6, 0)),
              boe=((-4, 0), (-1, .4), (1, 0))),
    kalt=dict(v=11.0, w=8e3, amp=3.8, regen_max=8.5, vor=4, nach=6,
              ci=((-4, 0), (-1.5, .35), (1, .1), (3, 0)),
              cs=((-3, 0), (-1, .3), (1, 0)),
              ast=((-1.5, 0), (-.3, .55), (1, .7), (2.2, .25), (3.5, 0)),
              ac=((-6, 0), (-2, .45), (0, .2), (2, 0)),
              ns=((-.6, 0), (-.1, .7), (.7, .6), (1.8, .15), (2.8, 0)),
              regen=((-.7, 0), (-.25, .2), (0, 1), (.35, .65), (1.1, .2), (2.4, 0)),
              boe=((-.4, 0), (0, 1), (.6, .5), (2, .2), (5, 0))),
    okklusion=dict(v=8.0, w=35e3, amp=2.6, regen_max=3.5, vor=18, nach=7,
                   ci=((-18, 0), (-13, .45), (-8, .5), (-3, 0)),
                   cs=((-12, 0), (-8, .8), (-4, .35), (0, 0)),
                   ast=((-8, 0), (-5, .9), (-1.5, .45), (2, .2), (4, 0)),
                   ac=((-10, 0), (-7, .2), (-3, 0)),
                   ns=((-4.5, 0), (-2.5, .85), (1, 1), (3, .55), (5.5, 0)),
                   regen=((-5, 0), (-3, .4), (0, 1), (2, .65), (4, .25), (6, 0)),
                   boe=((-2, 0), (0, .6), (2, 0))))

CU_TAG = ((0, 0), (7.6, 0), (9.2, .35), (11, .78), (13, 1), (15.5, .95), (17.5, .62), (19.5, .22), (21, 0), (24, 0))
SEEWIND = ((0, 0), (11.5, 0), (13.2, .35), (15, 1), (18, .85), (21, 0), (24, 0))     # Ankunft einige Zehner Kilometer im Land
NEBEL_STD = ((-6.5, 0), (-4, .2), (-2, .65), (-.5, 1), (.7, 1), (1.8, .65), (3, .15), (4, 0))  # Stunden um Sonnenaufgang

# ---------------------------------------------------------------- Ereignisse je Lage
def _front(typ, t, st, kurs, v=None, gid=0):
    d = FRONT[typ]
    return dict(typ=typ, t=t, st=st, kurs=kurs, v=v or d['v'], beginn=t - d['vor'], raffer=1.0, quelle=None, id=gid)

def _zelle(typ, t, st, dmin, v, aus, gid, hagel=False):
    zt = ZELLTYP[typ]
    r = lambda i: zf(gid, 901, i)
    z = dict(typ=typ, t=t, st=st, dmin=dmin, v=v, aus=aus, id=gid, beginn=t - zt['vor'] / 60, raffer=1.0, quelle=None)
    if typ == 'schauer':
        z.update(regen_max=st * (2 + 12 * r(1) ** 1.6), boe_max=st * (2.5 + 3.5 * r(2)), dT=1 + 2 * r(3), blitz_max=0.0, hagel=False)
    elif typ == 'front':
        z.update(regen_max=st * (20 + 30 * r(1)), boe_max=st * (6 + 6 * r(2)), dT=st * (2 + 3 * r(3)), blitz_max=st * (4 + 7 * r(4)), hagel=hagel)
    else:
        z.update(regen_max=st * (20 + 36 * r(1)), boe_max=st * (6 + 7 * r(2)), dT=st * (5 + 5 * r(3)), blitz_max=st * (2.5 + 5 * r(4)), hagel=hagel)
    return z

_SYSTEME = {}

def systeme(saat, nr):
    if (saat, nr) in _SYSTEME: return _SYSTEME[(saat, nr)]
    r = kette(saat, 0)[nr]
    typ, s, e = r['typ'], r['von'], r['bis']
    sai = saison(jahrestag(s))
    tiefs, fronten, zellen, nebel = [], [], [], []
    gid = lambda *a: hash32(saat, nr, *a) & 0x7FFFFFFF

    def zelle(art, t, st, dmin, k):
        aus = gleich(190, 260, saat, nr, k, 12) if art != 'schauer' or typ != 'trog' else gleich(260, 340, saat, nr, k, 12)
        v = gleich(18, 34, saat, nr, k, 13) if art == 'waerme' else gleich(35, 55, saat, nr, k, 13) if art == 'front' else gleich(20, 45, saat, nr, k, 13)
        zellen.append(_zelle(art, t, st, dmin, v, aus, gid(k, 14), hagel=zf(saat, nr, k, 15) < .12))

    if typ == 'west':
        t, k = s + 20 * zf(saat, 201, nr), 0
        while t < e:
            sturm = zf(saat, 202, nr, k) < sai['sturm']
            tief_d = gleich(20, 28, saat, 203, nr, k) if sturm else klemm(9.5 + 3.5 * normal(saat, 203, nr, k), 4, 16)
            sued = zf(saat, 204, nr, k) < .12
            y0 = -gleich(200, 500, saat, 205, nr, k) if sued else gleich(230, 480, saat, 205, nr, k) if sturm else gleich(250, 750, saat, 205, nr, k)
            kurs = 90 + gleich(-25, 25, saat, 206, nr, k)
            v = gleich(8, 13, saat, 207, nr, k)
            tiefs.append(dict(t0=t, D=tief_d, R=gleich(430, 750, saat, 208, nr, k), v=v, y0=y0, kurs=kurs, beginn=t - 36, raffer=1.0, quelle=None))
            st = klemm(tief_d / 12, .5, 1.7) * gleich(.6, 1.25, saat, 209, nr, k)
            if sued or zf(saat, 210, nr, k) < .35:
                fronten.append(_front('okklusion', t + gleich(-2, 2, saat, 211, nr, k), st, kurs, gid=gid(k, 1)))
            else:
                tw = t - gleich(6, 11, saat, 212, nr, k); tk = t + gleich(1, 7, saat, 213, nr, k)
                fronten.append(_front('warm', tw, st, kurs - 35, gid=gid(k, 2)))
                fronten.append(_front('kalt', tk, st, kurs - 5, v=gleich(9, 15, saat, 214, nr, k), gid=gid(k, 3)))
                if zf(saat, 215, nr, k) < .42 * sai['gewitter']:
                    zelle('front', tk, gleich(.55, 1.1, saat, 216, nr, k), gleich(-4, 4, saat, 217, nr, k), 300 + k)
                for j in range(poisson(1.5 * sai['konvektion'], saat, 218, nr, k)):
                    tz = tk + gleich(3, 28, saat, 219, nr, k, j)
                    if not 8.5 <= tz % 24 <= 20.5: tz = math.floor(tz / 24) * 24 + gleich(10, 19, saat, 220, nr, k, j)
                    if tz > tk + 2.5:
                        zelle('schauer', tz, gleich(.5, 1.2, saat, 221, nr, k, j), 4.5 * normal(saat, 222, nr, k, j), 400 + k * 20 + j)
            t += gleich(46, 100, saat, 223, nr, k); k += 1
    elif typ == 'trog':
        tiefs.append(dict(t0=(s + e) / 2, D=gleich(4, 9, saat, 231, nr), R=gleich(350, 600, saat, 232, nr), v=gleich(6, 10, saat, 233, nr),
                          y0=gleich(150, 550, saat, 234, nr), kurs=110, beginn=(s + e) / 2 - 36, raffer=1.0, quelle=None))
    for tag in range(int(math.floor(s / 24)), int(math.floor(e / 24)) + 1):
        def stunde(a, b, *z): return tag * 24 + gleich(a, b, saat, 240, tag, *z)
        if typ == 'trog':
            for j in range(poisson(1.7 * sai['konvektion'], saat, 241, nr, tag)):
                tz = stunde(9.5, 20, j)
                if s <= tz < e:
                    if zf(saat, 242, nr, tag, j) < .14 * sai['gewitter']:
                        zelle('waerme', tz, gleich(.3, .65, saat, 243, nr, tag, j), 7 * normal(saat, 244, nr, tag, j), tag * 50 + j)
                    else:
                        zelle('schauer', tz, gleich(.5, 1.2, saat, 243, nr, tag, j), 4.5 * normal(saat, 244, nr, tag, j), tag * 50 + j)
        elif typ == 'flach':
            if zf(saat, 251, nr, tag) < .78 * sai['gewitter']:
                for j in range(1 + (zf(saat, 252, nr, tag) < .45)):
                    tz = stunde(12.8, 19, j) + j * 1.7
                    if s + 3 <= tz < e:
                        zelle('waerme', tz, gleich(.45, 1.15, saat, 253, nr, tag, j), 8.5 * normal(saat, 254, nr, tag, j), tag * 50 + j)
            elif zf(saat, 255, nr, tag) < .5:
                tz = stunde(12, 20, 9)
                if s <= tz < e: zelle('schauer', tz, gleich(.6, 1.2, saat, 256, nr, tag), 4 * normal(saat, 257, nr, tag), tag * 50 + 9)
        elif typ == 'hoch':
            tz = stunde(13.5, 18.5, 0)
            if s + 48 <= tz < e and zf(saat, 261, nr, tag) < .08 * sai['gewitter']:
                zelle('waerme', tz, gleich(.4, .9, saat, 262, nr, tag), 8 * normal(saat, 263, nr, tag), tag * 50)
        sr = auf_unter(jahrestag(tag * 24 + 12))[0]
        tsr = tag * 24 + sr
        if s <= tsr < e and zf(saat, 270, tag) < REGIME[typ]['nebel'] * sai['nebel']:
            nebel.append(dict(t=tsr, F=gleich(.55, 1.0, saat, 271, tag), beginn=tsr - 6.5, raffer=1.0, quelle=None))
    _SYSTEME[(saat, nr)] = (tiefs, fronten, zellen, nebel)
    return _SYSTEME[(saat, nr)]

# ---------------------------------------------------------------- Erzwungenes Wetter
# aufbau/halten/abklingen in Stunden bei zeitraffer 1. ereignisse: (art, versatz_h gegen den Höhepunkt, ...)
def _hg(**kw):
    basis = dict(p=1018.0, wind=(2.5, 260), t=0.5, td=-.5, cu=.3, sc=.05, ci=.1, ac=.0, dunst=.15, amp=5.5)
    basis.update(kw)
    u, r = basis.pop('wind')
    basis['vg_o'] = -u * math.sin(math.radians(r)); basis['vg_n'] = -u * math.cos(math.radians(r))
    return basis

SZENARIEN = {
    'sonnig':          dict(aufbau=2.5, halten=8, abkling=4, hg=_hg(p=1022, wind=(3, 270), t=2.0, td=-1.5, cu=.16, ci=.06)),
    'klar':            dict(aufbau=2.5, halten=8, abkling=4, hg=_hg(p=1024, wind=(2.5, 300), t=1.0, td=-3.0, cu=.02, sc=0, ci=.02, dunst=.05)),
    'heiter':          dict(aufbau=2.0, halten=6, abkling=4, hg=_hg(cu=.24, ci=.08)),
    'leicht_bewoelkt': dict(aufbau=2.0, halten=6, abkling=4, hg=_hg(cu=.34, ci=.18)),
    'wechselnd':       dict(aufbau=2.0, halten=6, abkling=4, hg=_hg(p=1012, wind=(7, 260), t=-.5, td=0, cu=.55, sc=.06, ci=.12, dunst=.08)),
    'stark_bewoelkt':  dict(aufbau=2.0, halten=6, abkling=4, hg=_hg(p=1012, wind=(7, 250), t=-1, td=1, cu=.3, sc=.72, ac=.2)),
    'bedeckt':         dict(aufbau=2.5, halten=6, abkling=4, hg=_hg(p=1012, wind=(5, 240), t=-1.5, td=1.5, cu=0, sc=.98, amp=2.5)),
    'tiefe_wolken':    dict(aufbau=2.5, halten=5, abkling=4, hg=_hg(p=1011, wind=(5, 220), t=-2, td=3, cu=0, sc=.95, amp=1.8, dunst=.4), tief_st=.9),
    'niesel':          dict(aufbau=3.0, halten=4, abkling=3, hg=_hg(p=1009, wind=(4, 220), t=-2, td=3.5, cu=0, sc=.98, amp=1.5, dunst=.5), niesel=.5, tief_st=.8),
    'abendstimmung':   dict(aufbau=2.0, halten=3, abkling=3, hg=_hg(p=1018, wind=(2.0, 300), cu=.03, sc=.38, ci=.1, dunst=.2), bank=1.0),
    'gluehender_abend':dict(aufbau=2.0, halten=3, abkling=3, hg=_hg(wind=(1.5, 250), cu=.02, ci=.45, ac=.4, dunst=.55)),
    'dunstig':         dict(aufbau=3.0, halten=6, abkling=4, hg=_hg(wind=(1.5, 150), t=2, td=2.5, cu=.2, dunst=1.0)),
    'windig':          dict(aufbau=3.0, halten=6, abkling=4, hg=_hg(p=1008, wind=(18, 255), t=-.5, td=-.5, cu=.5, sc=.15, ci=.2, dunst=0)),
    'dichter_nebel':   dict(aufbau=3.0, halten=3, abkling=3, hg=_hg(wind=(.8, 180), t=-1, td=2.5, cu=.05, ci=.05, amp=2.0), nebel=1.0),
    'morgennebel':     dict(aufbau=3.0, halten=2, abkling=3, hg=_hg(wind=(1.0, 180), td=2.0, cu=.05, ci=.05), nebel=.85),
    'landregen':       dict(aufbau=5.0, halten=5, abkling=4, hg=_hg(p=1008, wind=(6, 160), t=-2, td=2.5, cu=.05, sc=.6, amp=2.0),
                            ereignisse=(('front', 'okklusion', 0.5, 1.6), ('front', 'okklusion', 3.5, 1.3))),
    'starkregen':      dict(aufbau=3.5, halten=2, abkling=3, hg=_hg(p=1005, wind=(8, 180), t=-1, td=3, cu=.1, sc=.7, amp=2.0),
                            ereignisse=(('front', 'okklusion', 0.0, 2.2), ('zelle', 'front', 0.3, 1.0, 0.0, .65, .03))),
    'schauer':         dict(aufbau=1.2, halten=2, abkling=2, hg=_hg(p=1010, wind=(7, 290), t=-1.5, td=-.5, cu=.68, sc=.15),
                            ereignisse=(('zelle', 'schauer', 0.0, 1.2, 0.3), ('zelle', 'schauer', 0.8, .9, 1.5), ('zelle', 'schauer', 1.6, 1.1, .5))),
    'nach_regen':      dict(aufbau=.8, halten=2, abkling=3, hg=_hg(wind=(1.0, 260), t=0, td=2.5, cu=.35, dunst=.4),
                            ereignisse=(('zelle', 'schauer', -0.35, 1.2, 0.2),)),
    'gewitter':        dict(aufbau=3.0, halten=1.8, abkling=2.5, hg=_hg(p=1011, wind=(2.5, 170), t=3.5, td=4.0, cu=.45, ci=.15, ac=.15, dunst=.6, amp=6.0),
                            ereignisse=(('zelle', 'waerme', 0.0, 1.0, 0.4),)),
    'gewittersturm':   dict(aufbau=5.0, halten=2.5, abkling=3, hg=_hg(p=1005, wind=(8, 210), t=2.0, td=3.5, cu=.4, sc=.2, ci=.3, dunst=.4),
                            ereignisse=(('front', 'kalt', 0.0, 1.6), ('zelle', 'front', 0.0, 1.2, 0.0), ('tief', 1.5, 16, 450, 350))),
    'sturm':           dict(aufbau=9.0, halten=6, abkling=7, hg=_hg(p=1004, wind=(7, 240), t=-1.5, td=1.0, cu=.4, sc=.6, amp=2.5),
                            ereignisse=(('tief', 1.0, 21, 480, 340), ('front', 'warm', -5.0, 1.3), ('front', 'kalt', 1.0, 1.5),
                                        ('zelle', 'schauer', 3.0, 1.2, 1.0), ('zelle', 'schauer', 4.5, 1.0, 2.0))),
    # nur auf Wunsch: am Ort im Sommer natürlich nie. wind_faktor hebt den Sturm auf 20 bis 27 m/s, Bö 30 bis 41
    'orkan':           dict(aufbau=12.0, halten=4, abkling=10, wind_faktor=1.75, hg=_hg(p=998, wind=(7, 240), t=-2, td=1.5, cu=.2, sc=.85, amp=2.0),
                            ereignisse=(('tief', 1.0, 27, 450, 330), ('front', 'warm', -5.0, 1.5), ('front', 'kalt', 1.0, 1.8),
                                        ('zelle', 'schauer', 3.0, 1.2, 1.0))),
}

def erzwinge(name, ab, dauer=None, zeitraffer=1.0, nummer=0):
    """Eingriff ab Spielsekunde 'ab'. zeitraffer 8 = derselbe Aufbau achtmal schneller. Nie ein harter Schnitt."""
    if name not in SZENARIEN: raise KeyError(name)
    z = max(.1, float(zeitraffer))
    sz = SZENARIEN[name]
    return dict(name=name, ab=float(ab), dauer=float(dauer if dauer is not None else sz['halten'] * 3600 / z), zeitraffer=z, nummer=nummer)

def _eingriff_zeiten(e):
    sz = SZENARIEN[e['name']]; z = e['zeitraffer']
    ab = e['ab'] / 3600
    hoch = ab + (sz['aufbau'] - KERN_VOR) / z + KERN_VOR / min(z, KERN_RAFFER)
    ende = hoch + e['dauer'] / 3600
    return sz, ab, hoch, ende, ende + sz['abkling'] / z

def eingriff_gewicht(e, t_h):
    sz, ab, hoch, ende, aus = _eingriff_zeiten(e)
    return weich(t_h, ab, ab + .75 * (hoch - ab)) * (1 - weich(t_h, ende, aus))

_GEZWUNGEN = {}

def _erzwungene_systeme(saat, e):
    key = (saat, e['name'], e['ab'], e['dauer'], e['zeitraffer'], e['nummer'])
    if key in _GEZWUNGEN: return _GEZWUNGEN[key]
    sz, ab, hoch, ende, aus = _eingriff_zeiten(e); z = e['zeitraffer']
    tiefs, fronten, zellen, nebel = [], [], [], []
    for i, ev in enumerate(sz.get('ereignisse', ())):
        gid = hash32(saat, 5555, e['nummer'], int(e['ab']), i) & 0x7FFFFFFF
        if ev[0] == 'front':
            f = _front(ev[1], hoch + ev[2] / z, ev[3], 90, gid=gid)
            f.update(raffer=z, quelle=e, anker=f['t']); fronten.append(f)
        elif ev[0] == 'zelle':
            v = 25 if ev[1] == 'waerme' else 45 if ev[1] == 'front' else 30
            c = _zelle(ev[1], hoch + ev[2] / z, ev[3], ev[4], v, 225 + 30 * (zf(gid, 5) - .5), gid)
            werte = dict(waerme=(42, 11, 7, 5), front=(36, 10, 3, 7), schauer=(7, 4, 2, 0))[ev[1]]
            c.update(regen_max=werte[0] * ev[3], boe_max=werte[1] * ev[3], dT=werte[2] * ev[3], blitz_max=werte[3] * ev[3])
            if len(ev) > 5: c['regen_max'] *= ev[5]
            if len(ev) > 6: c['blitz_max'] *= ev[6]
            c.update(raffer=z, quelle=e, anker=c['t']); zellen.append(c)
        elif ev[0] == 'tief':
            t0 = hoch + ev[1] / z
            tiefs.append(dict(t0=t0, D=ev[2], R=ev[3], v=11.0, y0=ev[4], kurs=85, beginn=ab, raffer=z, quelle=e, anker=t0))
    if sz.get('nebel'):
        nebel.append(dict(t=hoch, F=sz['nebel'], beginn=ab, raffer=z, quelle=e, anker=hoch, fest=True))
    _GEZWUNGEN[key] = (tiefs, fronten, zellen, nebel)
    return _GEZWUNGEN[key]

def _staerke(ev, t_h, eingriffe):
    """0..1: Wie stark ein Ereignis gerade wirkt. Natürliche werden von Eingriffen weich verdrängt."""
    e = ev['quelle']
    if e is not None:
        sz, ab, hoch, ende, aus = _eingriff_zeiten(e)
        return weich(t_h, ab, ab + .2 * (hoch - ab) + .02) * (1 - weich(t_h, ende, aus))
    f = 1.0
    for x in eingriffe:
        w = max(eingriff_gewicht(x, t_h), eingriff_gewicht(x, ev['beginn']))
        f *= 1 - min(1.0, 1.35 * w)
    return f

KERN_VOR, KERN_NACH, KERN_RAFFER = .2, .5, 2.5      # Stunden um den Höhepunkt (ungerafft) und Höchstraffung darin

def _lokalzeit(ev, t_h):
    """Ereigniszeit bei Zeitraffer: lange An- und Abmarschzeiten voll gerafft, das Plötzliche (Böenfront, Regeneinsatz) kaum."""
    z = ev['raffer']
    if z == 1.0: return t_h
    zk = min(z, KERN_RAFFER); u = t_h - ev['anker']
    if u < 0: x = u * zk if -u * zk <= KERN_VOR else -KERN_VOR - (-u - KERN_VOR / zk) * z
    else: x = u * zk if u * zk <= KERN_NACH else KERN_NACH + (u - KERN_NACH / zk) * z
    return ev['anker'] + x

def sammle(saat, t_h, eingriffe):
    k = kette(saat, t_h + 96)
    i = _regime_index(k, t_h)
    tiefs, fronten, zellen, nebel = [], [], [], []
    while len(k) <= i + 2:
        kette(saat, k[-1]['bis'] + 1)
    for n in range(max(0, i - 3), i + 3):
        a, b, c, d = systeme(saat, n)
        tiefs += a; fronten += b; zellen += c; nebel += d
    for e in eingriffe:
        a, b, c, d = _erzwungene_systeme(saat, e)
        tiefs += a; fronten += b; zellen += c; nebel += d
    return tiefs, fronten, zellen, nebel

# ---------------------------------------------------------------- Druckfeld
def druckfeld(tiefs, fronten, t_h, eingriffe):
    """(Druckabweichung hPa, geostrophischer Zusatzwind Ost, Nord in m/s) aus Tiefs und Frontrinnen."""
    p, gx, gy = 0.0, 0.0, 0.0                          # Gradient in Pa/m
    for a in tiefs:
        g = _staerke(a, t_h, eingriffe)
        dts = (_lokalzeit(a, t_h) - a['t0']) * 3600
        if abs(dts) > 4 * 86400: continue
        k = math.radians(a['kurs']); ho, hn = math.sin(k), math.cos(k)
        cx = ho * a['v'] * dts - hn * a['y0'] * 1000; cy = hn * a['v'] * dts + ho * a['y0'] * 1000
        r2 = cx * cx + cy * cy; R = a['R'] * 1000
        e = math.exp(-r2 / (2 * R * R)) * a['D']
        p -= e * (g if a['quelle'] is not None else .65 + .35 * g)   # Wind wird verdrängt, das Barometer nur zum Teil
        w = e * g
        gx -= w * 100 * cx / (R * R); gy -= w * 100 * cy / (R * R)
    for f in fronten:
        g = _staerke(f, t_h, eingriffe)
        if g <= 0: continue
        s = _lokalzeit(f, t_h) - f['t']
        if abs(s) > 30: continue
        d = FRONT[f['typ']]
        k = math.radians(f['kurs']); ho, hn = math.sin(k), math.cos(k)
        q = -f['v'] * s * 3600; L = 160e3; wb = d['w']
        wurz = math.sqrt(q * q + wb * wb)
        e = d['amp'] * min(1.4, f['st']) * g * math.exp(-(wurz - wb) / L)
        p -= e
        dpq = e * 100 / L * q / wurz
        gx += dpq * ho; gy += dpq * hn
    ug, vg = -gy / (RHO * F_COR), gx / (RHO * F_COR)
    return p, ug, vg

# ---------------------------------------------------------------- Fronten und Zellen auswerten
def front_wirkung(fronten, t_h, eingriffe, saat):
    w = dict(ci=0.0, cs=0.0, ast=0.0, ac=0.0, ns=0.0, regen=0.0, glatt=0.0, boe=0.0, dT=0.0, dTd=0.0, klar=0.0, niesel=0.0, warmsektor=0.0, lage=None, rang=0.0)
    for f in fronten:
        g = _staerke(f, t_h, eingriffe)
        if g <= 0: continue
        tl = _lokalzeit(f, t_h); s = tl - f['t']
        if s < -30 or s > 48: continue
        d = FRONT[f['typ']]; st = f['st']
        for name in ('ci', 'cs', 'ast', 'ac', 'ns'):
            v = kurve(s, d[name]) * klemm(.45 + .55 * st, 0, 1.0) * g
            w[name] = 1 - (1 - w[name]) * (1 - v)
        # Regenwolke folgt der glatten Regenkurve (nicht den einzelnen Schüben, sonst flackert sie)
        w['ns'] = max(w['ns'], min(1.0, 2.5 * kurve(s, d['regen'])) * g * (1.0 if f['quelle'] is not None or zf(f['id'], 34) > .30 else .45))
        luecken = 1.0 if f['quelle'] is None else .35     # erzwungener Regen ohne lange Pausen
        schub = 1 - .2 * luecken + luecken * (rauschen(f['id'], 31, tl, .9) + .45 * rauschen(f['id'], 32, tl, .17))   # Schübe mit Pausen
        nass = 1.0 if f['quelle'] is not None or zf(f['id'], 34) > .30 else .08          # manche Sommerfront bleibt fast trocken
        w['regen'] += kurve(s, d['regen']) * d['regen_max'] * st ** 1.3 * max(0.0, schub) * nass * g
        w['glatt'] += kurve(s, d['regen']) * d['regen_max'] * st ** 1.3 * nass * g
        w['boe'] = max(w['boe'], kurve(s, d['boe']) * 4.5 * st * g)
        if f['typ'] == 'warm':                          # Warmluft kommt mit der Front und geht mit der Kaltfront
            a = weich(s, -1.0, 1.5) * (1 - weich(s, 9, 22)) * g
            w['dT'] += 2.0 * a; w['dTd'] += 2.5 * a; w['warmsektor'] = max(w['warmsektor'], a)
            w['niesel'] = max(w['niesel'], a * klemm(rauschen(f['id'], 33, tl, 1.6) * .9 - .45, 0, .35))
        elif f['typ'] == 'kalt':
            a = weich(s, -.1, .35) * (1 - weich(s, 14, 40)) * g
            w['dT'] -= 4.0 * min(1.3, st) * a; w['dTd'] -= 4.5 * min(1.3, st) * a
            w['klar'] = max(w['klar'], weich(s, 1.0, 3.5) * (1 - weich(s, 16, 36)) * g)
            x = weich(s, -9, -3) * (1 - weich(s, -.1, .3)) * g      # Warmsektor vor der Kaltfront
            w['warmsektor'] = max(w['warmsektor'], x)
        else:
            a = weich(s, -.5, 2.0) * (1 - weich(s, 12, 30)) * g
            w['dT'] -= 1.5 * a; w['dTd'] -= 1.0 * a
        rang = max(w['ns'] if s > -6 else 0, kurve(s, d['ns']), kurve(s, d['cs']) * .6, kurve(s, d['ci']) * .4) * g
        if rang > w['rang'] and -d['vor'] < s < d['nach']:
            name = dict(warm='Warmfront', kalt='Kaltfront', okklusion='Okklusion')[f['typ']]
            text = ('Aufzug hoher Schleierwolken' if s < -9 else 'Wolken sinken und verdichten sich' if s < -5 else
                    'Regen setzt ein' if s < -2 and f['typ'] != 'kalt' else 'Wolken türmen sich auf' if s < -.3 else
                    'Durchzug' if s < 1.0 else 'zieht ab, Aufklaren')
            w['rang'] = rang; w['lage'] = f'{name}: {text}'; w['stunden_bis'] = f['t'] - t_h if f['raffer'] == 1.0 else f['anker'] - t_h
    return w

def _lage_zelle(c, m):
    k = math.radians(c['aus'] + 180); ho, hn = math.sin(k), math.cos(k)
    weg = c['v'] * m / 60
    px = ho * weg - hn * c['dmin']; py = hn * weg + ho * c['dmin']
    return math.hypot(px, py), math.degrees(math.atan2(px, py)) % 360

def zell_wirkung(zellen, t_h, eingriffe):
    w = dict(turm=0.0, amboss=0.0, cb=0.0, regen=0.0, tropfen=0.0, boe=0.0, aus_o=0.0, aus_n=0.0, stille=0.0, dT=0.0, druck=0.0,
             blitz=0.0, dunkel=0.0, lage=None, rang=0.0, hagel=0.0, zellen=[], vorhaenge=[], schwuel=0.0, dunst_danach=0.0)
    for c in zellen:
        zt = ZELLTYP[c['typ']]
        m = (_lokalzeit(c, t_h) - c['t']) * 60
        if m < -zt['vor'] or m > zt['nach']: continue
        g = _staerke(c, t_h, eingriffe)
        if g <= 0: continue
        L = zt['leben']; st = c['st']
        dmin = abs(c['dmin'])
        nah_r = math.exp(-(dmin / zt['rr']) ** 2); nah_w = math.exp(-(dmin / zt['rw']) ** 2); nah_s = math.exp(-(dmin / zt['rs']) ** 2)
        dist, peil = _lage_zelle(c, m)
        zug = klemm(st, 0, 1.0)
        turm = kurve(m, L['turm']) * zug * (.45 + .55 * nah_s) * g
        amb = kurve(m, L['amboss']) * zug * nah_s * g * (1 if c['typ'] != 'schauer' else .5)
        cb = kurve(m, L['cb']) * math.exp(-(dmin / (zt['rr'] * 1.7)) ** 2) * g
        regen = kurve(m, L['regen']) * c['regen_max'] * nah_r * g
        boe = kurve(m, L['boe']) * c['boe_max'] * nah_w * g
        stille = kurve(m, L['stille']) * nah_w * g
        w['turm'] = max(w['turm'], turm)
        w['amboss'] = 1 - (1 - w['amboss']) * (1 - amb)
        w['cb'] = 1 - (1 - w['cb']) * (1 - cb)
        w['regen'] += regen
        if regen > .01:
            # erste dicke Tropfen am Rand des Aufwinds, dann mit der Stärke wachsend
            d_mm = max(.9 * regen ** .21, 3.5 if m < 0 and c['typ'] != 'schauer' else 0)
            w['tropfen'] = max(w['tropfen'], d_mm)
        if boe > w['boe']:
            w['boe'] = boe
        # Ausströmen: die Böenfront läuft mit der Zelle, der Wind kommt also aus der Zugrichtung (seitlich versetzt aufgefächert)
        pr = math.radians(c['aus'] + 40 * klemm(c['dmin'] / zt['rw'], -1, 1))
        w['aus_o'] += -math.sin(pr) * boe * .5; w['aus_n'] += -math.cos(pr) * boe * .5
        w['stille'] = max(w['stille'], stille)
        w['dT'] += kurve(m, L['kalt']) * c['dT'] * nah_w * g
        w['druck'] += kurve(m, L['druck']) * 1.8 * st * nah_w * g
        rate = kurve(m, L['blitz']) * c['blitz_max'] * g
        w['blitz'] += rate
        w['dunkel'] = max(w['dunkel'], max(cb, amb * .55))
        if c['typ'] == 'waerme':
            w['schwuel'] = max(w['schwuel'], kurve(m, ((-330, 0), (-200, .6), (-30, 1), (0, .8), (8, 0))) * nah_s * g)
        if c['typ'] != 'schauer' and c['hagel']: w['hagel'] = max(w['hagel'], nah_r * g * weich(m, 2, 4) * (1 - weich(m, 11, 14)))
        w['dunst_danach'] = max(w['dunst_danach'], nah_r * g * weich(m, 20, 60) * (1 - weich(m, 120, zt['nach'])))
        if rate > 0 or regen > .01 or (cb + turm > .2):
            w['zellen'].append(dict(typ=c['typ'], minute=m, entfernung_km=dist, richtung=peil, blitz_je_min=rate, staerke=st * g, id=c['id']))
        # Regenvorhang am Horizont (auch wenn er vorbeizieht)
        aktiv = c['regen_max'] * g * max(kurve(0 if -25 < m < 25 else m - math.copysign(25, m), L['cb']) - .15, 0)
        if aktiv > .5 and 1.0 < dist < 40:
            w['vorhaenge'].append(dict(richtung=peil, entfernung_km=dist, breite_km=zt['rr'] * 2 if c['typ'] != 'front' else 40, regen_mmh=aktiv))
        rang = max(cb, amb * .6, turm * .3, min(1, regen / 3)) * (1 if c['typ'] != 'schauer' else .7)
        if rang > w['rang'] and rang > .08:
            w['rang'] = rang; w['lage'] = phase_zelle(c['typ'], m); w['minuten_bis'] = -m if c['raffer'] == 1.0 else (c['anker'] - t_h) * 60
    return w

# ---------------------------------------------------------------- langsame Größen
def langsam(saat, t_h, eingriffe=()):
    """Alles außer Böen und Blitzen, als Funktion der Spielstunde."""
    hg, ri, reg = hintergrund(saat, t_h)
    doy = jahrestag(t_h); sai = saison(doy)
    zwang = dict(tief_st=0.0, niesel=0.0, bank=0.0, g=0.0, name=None, wind_faktor=1.0)
    for e in eingriffe:
        g = eingriff_gewicht(e, t_h)
        if g <= 0: continue
        sz = SZENARIEN[e['name']]
        hg = {f: mix(hg[f], sz['hg'][f], g * (.45 if f == 'p' else 1.0)) for f in HG_FELDER}
        for k in ('tief_st', 'niesel', 'bank'):
            zwang[k] = mix(zwang[k], sz.get(k, 0.0), g)
        zwang['wind_faktor'] = mix(zwang['wind_faktor'], sz.get('wind_faktor', 1.0), g)
        if g > zwang['g']: zwang['g'] = g; zwang['name'] = e['name']
    tiefs, fronten, zellen, nebelliste = sammle(saat, t_h, eingriffe)
    fw = front_wirkung(fronten, t_h, eingriffe, saat)
    zw = zell_wirkung(zellen, t_h, eingriffe)
    stunde = ortsstunde(t_h); hs = sonnenhoehe(t_h)
    sr, su = auf_unter(doy)

    # ----- Druck und geostrophischer Wind
    dp, ug, vgn = druckfeld(tiefs, fronten, t_h, eingriffe)
    ug += hg['vg_o']; vgn += hg['vg_n']
    druck = (hg['p'] + dp + 2.2 * rauschen(saat, 1, t_h, 26) + .7 * rauschen(saat, 2, t_h, 7)
             + .35 * math.cos(4 * math.pi * (stunde - 11) / 24) + zw['druck'])
    g_speed = math.hypot(ug, vgn)

    # ----- Wolken: Wind gegen Mittag/Nacht
    klar = fw['klar']
    # an manchen Hochdrucktagen ist der Himmel ganz wolkenfrei (gleitet über Nacht hinein und heraus)
    frei_f = 0.0
    if reg['typ'] == 'hoch':
        tag_nr = int(math.floor((t_h - 3) / 24))
        for d_ in (tag_nr - 1, tag_nr, tag_nr + 1):
            if zf(saat, 290, d_) < .30: frei_f = max(frei_f, weich(t_h, d_ * 24 + 0, d_ * 24 + 5) * (1 - weich(t_h, d_ * 24 + 24, d_ * 24 + 29)))
        frei_f *= weich(t_h, reg['von'] + 6, reg['von'] + 14) * (1 - weich(t_h, reg['bis'] - 14, reg['bis'] - 6)) * (1 - zwang['g'])
        hg = dict(hg, cu=hg['cu'] * (1 - .93 * frei_f), sc=hg['sc'] * (1 - .95 * frei_f), ci=hg['ci'] * (1 - .9 * frei_f), ac=hg['ac'] * (1 - .95 * frei_f))
    ci = 1 - (1 - hg['ci'] * klemm(.6 + .8 * rauschen(saat, 3, t_h, 9), 0, 1.3)) * (1 - fw['ci'])
    cs = 1 - (1 - fw['cs']) * (1 - zw['amboss'] * .85)
    ast = fw['ast']
    ac = 1 - (1 - hg['ac'] * klemm(.85 + .7 * rauschen(saat, 4, t_h, 9), 0, 1.4)) * (1 - fw['ac'])
    ns = fw['ns']
    sc = hg['sc'] * klemm(.75 + .75 * rauschen(saat, 5, t_h, 6) + .35 * rauschen(saat, 6, t_h, 1.7), 0, 1.5)
    sc = 1 - (1 - klemm(sc, 0, 1) * (1 - .65 * klar)) * (1 - .8 * fw['warmsektor'] * klemm(.75 + rauschen(saat, 7, t_h, 3), 0, 1))
    if zwang['g'] > 0 and zwang['name'] in SZENARIEN:
        ziel = SZENARIEN[zwang['name']]['hg']
        sc = mix(sc, ziel['sc'], zwang['g']); ci = mix(ci, max(ziel['ci'], fw['ci']), zwang['g'])
    cb = zw['cb']
    cu_tag = kurve((stunde - (sr - 4.0) * .25), CU_TAG)
    cu = hg['cu'] * cu_tag * klemm(1 + (.45 * rauschen(saat, 8, t_h, 2.3) + .25 * rauschen(saat, 9, t_h, .6)) * (1 - .7 * zwang['g']), .2, 1.7)
    cu += .25 * hg['cu'] * (1 - cu_tag) * klemm(rauschen(saat, 10, t_h, 4), 0, 1)     # Reste in der Nacht
    cu = klemm(cu, 0, .9) * (1 - .85 * max(ns, cb)) * (1 - .45 * cs) * (1 - .3 * sc)
    cu = max(cu, .6 * zw['turm'] * (1 - .8 * cb))       # vor Gewitter und Schauer wachsen die Quellwolken sichtbar zu

    # ----- Regen
    niesel = max(fw['niesel'], zwang['niesel'] * klemm(.8 + .5 * rauschen(saat, 11, t_h, .7), 0, 1.3))
    regen = fw['regen'] + zw['regen'] + niesel
    regen_glatt = fw['glatt'] + zw['regen'] + niesel    # ohne Schübe: sonst zappeln Temperatur und Taupunkt
    sc += (.96 - min(sc, .96)) * weich(niesel, 0.0, .35)

    # ----- Temperatur und Feuchte
    bed_schwer = 1 - (1 - ns) * (1 - .6 * sc) * (1 - .6 * ast)
    amp = hg['amp'] * (1 - .55 * bed_schwer)
    t_min_std = sr + .2; t_max_std = 15.6
    if t_min_std <= stunde <= t_max_std:
        f_tag = -math.cos(math.pi * (stunde - t_min_std) / (t_max_std - t_min_std))
    else:
        f_tag = math.cos(math.pi * ((stunde - t_max_std) % 24) / (24 - t_max_std + t_min_std))
    tagnoise = 1.6 * rauschen(saat, 12, t_h, 30) + .6 * rauschen(saat, 13, t_h, 8)
    temp = t_klima(doy) + hg['t'] + tagnoise + amp * f_tag + fw['dT'] - zw['dT']
    temp += .7 * klemm(rauschen(saat, 14, t_h, .9), -1, 1) * cu * .8 - .8 * min(1.0, regen_glatt / 2)
    td = t_klima(doy) - 5.0 + hg['td'] + fw['dTd'] + .8 * rauschen(saat, 15, t_h, 20) - .12 * zw['dT'] + 1.5 * zw['schwuel']
    if regen_glatt > 0: td = min(td + 1.8, mix(td, temp - .8, min(.7, regen_glatt / 6)))

    # ----- Bodenwind
    tag = weich(hs, -3, 14)
    klar_nacht = 1 - klemm(sc + ns + cb + ast, 0, 1)
    k_boden = mix(mix(.31, .22, klar_nacht), .41, tag)
    alpha = math.radians(mix(38, 22, tag))
    wo = (ug * math.cos(alpha) - vgn * math.sin(alpha)) * k_boden
    wn = (ug * math.sin(alpha) + vgn * math.cos(alpha)) * k_boden
    wettrig = klemm(1 - .8 * (sc + ns + cb) - .3 * cs, 0, 1)
    brise = (2.6 * sai['brise'] * kurve(stunde, SEEWIND) * wettrig * weich(temp, 15.0, 20.0)
             * (1 - weich(g_speed, 7.0, 12.0)))
    wo += brise * math.sin(math.radians(SEEWIND_AUS - 180)); wn += brise * math.cos(math.radians(SEEWIND_AUS - 180))
    # Gewitter: Stille davor, dann Ausströmen
    daempf = 1 - .92 * zw['stille']
    wo = wo * daempf + zw['aus_o']; wn = wn * daempf + zw['aus_n']
    flau = 1 + .22 * rauschen(saat, 16, t_h, 1.9) + .12 * rauschen(saat, 17, t_h, .45)
    wo *= flau * zwang['wind_faktor']; wn *= flau * zwang['wind_faktor']
    wind = math.hypot(wo, wn)
    richtung = math.degrees(math.atan2(-wo, -wn)) % 360

    # ----- Turbulenz
    ustern = .4 * wind / math.log(10.0 / Z0_ORT)
    sonne_kraft = klemm(math.sin(math.radians(max(hs, 0))) * (1 - .75 * klemm(sc + ns + cb + ast, 0, 1)), 0, 1)
    konv = .55 * math.sqrt(sonne_kraft)
    stabil = mix(mix(.85, .65, weich(klar_nacht, .3, .7)), 1.0, max(tag, 1 - klar_nacht))
    sigma = math.hypot(2.4 * ustern * stabil, konv * min(1.0, .35 + wind / 3)) + .10 * zw['boe']
    sigma *= 1 - .6 * zw['stille']
    boe10 = wind + 2.7 * sigma + .22 * zw['boe'] + .35 * fw['boe']

    # ----- Nebel
    nebel = 0.0
    for n in nebelliste:
        g = _staerke(n, t_h, eingriffe)
        if g <= 0: continue
        if n.get('fest'):
            e = n['quelle']; _, ab, hoch, ende, aus = _eingriff_zeiten(e)
            nebel = max(nebel, n['F'] * weich(t_h, ab + .25 * (hoch - ab), hoch))
            g = 1 - weich(t_h, ende, aus); nebel *= g
        else:
            nebel = max(nebel, n['F'] * kurve(t_h - n['t'], NEBEL_STD) * g)
    # Nebel auch nach nassem Vortag bei klarer, stiller Nacht
    if stunde < 9 or stunde > 21.2:
        tsr = math.floor((t_h + 2) / 24) * 24 + sr
        nass = 0.0
        for dh in (6.0, 9.0, 13.0):
            nass += front_wirkung(fronten, tsr - dh, eingriffe, saat)['regen'] + zell_wirkung(zellen, tsr - dh, eingriffe)['regen']
        if nass > .6:
            nebel = max(nebel, .75 * min(1.0, nass / 4) * kurve(t_h - tsr, NEBEL_STD))
    if not any(n.get('fest') and _staerke(n, t_h, eingriffe) > 0 for n in nebelliste):
        nebel *= klemm((3.2 - wind) / 2.0, 0, 1) * klemm(1 - 1.3 * max(0, sc + ns - .35), 0, 1) * (1 - min(1.0, regen / 1.5))
    nebel = klemm(nebel, 0, 1)
    if nebel > .02:
        td = mix(td, temp, min(1.0, nebel * 1.5))
    td = min(td, temp - .2 * (1 - nebel))
    es = lambda x: 6.112 * math.exp(17.62 * x / (243.12 + x))
    feuchte = klemm(100 * es(td) / es(temp), 15, 100)
    seenebel = max(nebel, klemm((sai['t_see'] - temp - 5) / 6, 0, .6) * klemm((2.5 - wind) / 2, 0, 1) * (1 - min(1.0, regen)))
    dunst_nach = zw['dunst_danach'] * klemm((2.5 - wind) / 2, 0, 1) * (1 - min(1.0, regen / 1.5))
    st_tief = max(zwang['tief_st'], weich(nebel, .1, .5) * weich(stunde, sr + .8, sr + 2.0) * .6 * (1 - weich(stunde, 9.5, 11.5)))

    # ----- Sicht
    dunst = klemm(hg['dunst'] * (1 - klar) * (1 + .3 * rauschen(saat, 18, t_h, 14)), 0, 1)
    v_basis = mix(40000.0, 8000.0, dunst) * (1 + .25 * klar)
    beta = 3.0 / v_basis
    beta += .00033 * max(0.0, regen - niesel) ** .65 + .00075 * niesel
    beta += 3.0 / 150.0 * nebel ** 3.2 + 3.0 / 4000 * nebel
    beta += 3.0 / 3500.0 * dunst_nach
    beta += .0006 * zw['hagel']
    beta += max(0.0, feuchte - 92) / 8 * 3.0 / 12000
    sicht = 3.0 / beta

    # ----- Wolkenschichten
    richt_g = math.degrees(math.atan2(-ug, -vgn)) % 360
    cu_basis = klemm(125 * max(0.0, temp - td), 350, 2600)
    schichten = []
    def schicht(gattung, deckung, unter, dicke, aus, zug):
        if deckung > .02:
            schichten.append(dict(gattung=gattung, deckung=round(klemm(deckung, 0, 1), 3), unterkante_m=round(unter), dicke_m=round(dicke), zug_aus_grad=round(aus % 360), zug_ms=round(max(1.0, zug), 1)))
    turm = max(zw['turm'], klemm((hg['cu'] - .42) * 2.2, 0, .75) * cu_tag)
    mittel_aus, mittel_v = richt_g + 18, g_speed * 1.35 + 4
    hoch_aus, hoch_v = 262 + 30 * rauschen(saat, 19, t_h, 40), 24 + 9 * rauschen(saat, 20, t_h, 30)
    schicht('Nebel/Stratus', st_tief, 120, 300, richt_g, g_speed * .5)
    schicht('Cumulus', cu, cu_basis, 250 + 1400 * turm + 500 * cu, richt_g, g_speed * .85)
    schicht('Cumulonimbus', cb, klemm(cu_basis, 500, 1500), 4000 + 6000 * zw['turm'], 225, 9)
    schicht('Stratocumulus', sc, klemm(cu_basis * .9 + 200, 400, 1800), 500, richt_g + 5, g_speed * .9)
    schicht('Nimbostratus', ns, mix(900, 400, min(1.0, regen / 2)), 3000, mittel_aus, mittel_v * .8)
    schicht('Altocumulus', ac, 3400, 450, mittel_aus + 10, mittel_v)
    schicht('Altostratus', ast, mix(4200, 2200, fw['ns']), 1500, mittel_aus, mittel_v)
    schicht('Cirrostratus', cs, 7200, 900, hoch_aus, hoch_v)
    schicht('Cirrus', ci, 8500, 600, hoch_aus + 8, hoch_v + 6)

    # ----- Licht, Gesamtwerte
    licht = ((1 - .10 * ci) * (1 - .24 * cs) * (1 - .62 * ast) * (1 - .30 * ac) * (1 - .82 * sc) * (1 - .38 * cu)
             * (1 - .86 * ns) * (1 - .95 * cb) * (1 - .7 * st_tief))
    licht = max(.03, licht) * (1 - .45 * nebel)
    deckung = 1 - (1 - cu) * (1 - sc) * (1 - ns) * (1 - cb) * (1 - st_tief) * (1 - .75 * ac) * (1 - .85 * ast)
    himmel_gesamt = 1 - (1 - deckung) * (1 - .8 * cs) * (1 - .45 * ci)

    tropfen = 0.0
    if regen > .01:
        d_strat = .9 * max(fw['regen'], .05) ** .21
        anteile = ((niesel, .35), (fw['regen'], d_strat), (zw['regen'], max(zw['tropfen'], .8)))
        tropfen = sum(a * d for a, d in anteile) / max(1e-6, sum(a for a, _ in anteile))
    art = 'kein'
    if regen > .02:
        art = 'Niesel' if niesel > .5 * regen else 'Regen'
        if zw['regen'] > .5 * regen: art = 'Gewitterregen' if zw['blitz'] > .1 else 'Schauer'
        if zw['hagel'] > .3: art = 'Regen mit Hagel'
        if temp < 1.0: art = 'Schnee'

    # ----- Lage in Worten und Vorzeichen
    if zw['lage'] and zw['rang'] >= min(.3, fw['rang'] + .05): lage = zw['lage']
    elif fw['lage'] and fw['rang'] > .12: lage = fw['lage']
    elif nebel > .25: lage = 'Nebel über dem See'
    elif zw['lage']: lage = zw['lage']
    elif zwang['g'] > .5: lage = f"gewählt: {zwang['name']}"
    else:
        lage = dict(hoch='Hochdruck', flach='schwülwarme Luft, flache Druckverteilung', west='Westwetterlage', trog='Rückseitenwetter')[reg['typ']]
        if cu > .1: lage += ', Quellwolken'
        elif himmel_gesamt < .15: lage += ', wolkenlos'

    return dict(t_h=t_h, stunde=stunde, sonne_hoehe=hs, regime=reg['typ'], lage=lage, zwang=zwang['name'],
                druck_hpa=druck, temperatur_c=temp, taupunkt_c=td, feuchte=feuchte,
                wind_mittel=wind, wind_richtung=richtung, wind_o=wo, wind_n=wn, sigma=sigma, boe=max(boe10, wind),
                geo_ms=g_speed, brise_ms=brise,
                wolken=schichten, deckung=deckung, himmel_bedeckt=himmel_gesamt, cu=cu, sc=sc, ns=ns, cb=cb, ci=ci, cs=cs, ast=ast, ac=ac, st=st_tief,
                tuerme=turm, bank=zwang['bank'], regen_mmh=regen, niederschlag=art, tropfen_mm=tropfen,
                sicht_m=sicht, nebel=nebel, seenebel=seenebel, dunst=dunst, dunst_nach_regen=dunst_nach, licht=licht, dunkel=zw['dunkel'],
                blitz_je_min=zw['blitz'], zellen=zw['zellen'], regenvorhaenge=zw['vorhaenge'], hagel=zw['hagel'],
                front=fw['lage'], stunden_bis_front=fw.get('stunden_bis'), minuten_bis_zelle=zw.get('minuten_bis'), schwuel=zw['schwuel'])

def vorzeichen(l, tendenz):
    v = []
    if l['cs'] > .45 and l['regen_mmh'] < .05: v.append('Halo um die Sonne möglich (Schleierwolken)')
    if l['ast'] > .5 and l['regen_mmh'] < .05: v.append('Sonne wie durch Milchglas')
    if l['schwuel'] > .4: v.append('drückende Schwüle, Mücken und tief fliegende Schwalben')
    if l['schwuel'] > .2 and l['stunde'] < 11: v.append('Türmchenwolken am Vormittag (Altocumulus castellanus)')
    if l['tuerme'] > .6 and l['blitz_je_min'] < .05 and l['schwuel'] > .2: v.append('mächtige Quelltürme')
    if tendenz < -1.6: v.append('Luftdruck fällt deutlich')
    if tendenz > 1.6: v.append('Luftdruck steigt deutlich')
    if l['blitz_je_min'] > .05: v.append('Donner oder Wetterleuchten in der Ferne' if not l['cb'] > .5 else 'Gewitter nah')
    if l['nebel'] > .1 and l['stunde'] < 6: v.append('Nebel zieht über dem See auf')
    return v

# ---------------------------------------------------------------- Böen (Echtzeit)
def _log_frequenzen(f1, f2, n):
    q = (f2 / f1) ** (1.0 / n)
    return [(f1 * q ** (i + .5), f1 * q ** (i + 1) - f1 * q ** i) for i in range(n)]
F_SCHNELL = _log_frequenzen(1 / 600.0, 1.0, 40)
F_LANGSAM = _log_frequenzen(1 / 3600.0, 1 / 150.0, 14)
_PHASEN = {}

def _phasen(saat):
    if saat not in _PHASEN:
        _PHASEN[saat] = [[(zf(saat, 800 + k, i) * 2 * math.pi, gleich(-2, 2, saat, 830 + k, i), zf(saat, 860 + k, i)) for i in range(40)] for k in range(4)]
    return _PHASEN[saat]

def _synthese(saat, kanal, freq, t, U, L, quer):
    """Summe aus Kosinuswellen; Amplitude aus dem Kaimal-Spektrum S(f) = 4 L/U / (1 + 6 f L/U)^(5/3), Varianz 1."""
    T = L / max(U, .5)
    ph = _phasen(saat)[kanal]
    s, var = 0.0, 0.0
    for i, (f, df) in enumerate(freq):
        a2 = 4 * T / (1 + 6 * f * T) ** (5.0 / 3.0) * df
        jitter = 1 + (ph[i][2] - .5) * df / f           # feste Frequenz je Stufe, nicht streng periodisch
        s += math.sqrt(2 * a2) * math.cos(2 * math.pi * f * jitter * t + ph[i][0] + 2 * math.pi * f * ph[i][1] * quer)
        var += a2
    return s / math.sqrt(max(var, 1e-9))

def _stoesse(saat, t, quer):
    """Böenstöße: in 1 bis 4 s da, in 4 bis 12 s abklingend (in Vielfachen von sigma)."""
    s = 0.0
    zelle = int(math.floor(t / 23.0))
    band = int(math.floor(quer / 8.0))
    for z in (zelle - 2, zelle - 1, zelle):
        if zf(saat, 880, z, band) > .55: continue
        t0 = z * 23.0 + gleich(0, 23, saat, 881, z, band)
        tau = t - t0
        if tau <= 0: continue
        auf = gleich(1.0, 4.0, saat, 882, z, band); ab = gleich(4.0, 12.0, saat, 883, z, band)
        form = weich(tau, 0, auf) if tau < auf else math.exp(-(tau - auf) / ab)
        s += gleich(.5, 1.6, saat, 884, z, band) * form
    return s - .22                                      # Mittel wieder abziehen

def boen(saat, te, l, x_ost=0.0, y_nord=0.0):
    """Wind jetzt an einem Ort (m relativ zum Bezugspunkt). Böenfelder wandern mit dem Wind (Taylor-Hypothese)."""
    U = l['wind_mittel']; sigma = l['sigma']
    r = math.radians(l['wind_richtung'] + 180)          # wohin
    laengs = x_ost * math.sin(r) + y_nord * math.cos(r)
    quer_m = x_ost * math.cos(r) - y_nord * math.sin(r)
    Uc = max(U, 1.0)
    t = te - laengs / Uc; quer = quer_m / Uc
    lang = _synthese(saat, 0, F_LANGSAM, t, U, 900.0, quer * .3) * (.12 * U + .10 + .25 * min(sigma, 1.5))
    schnell = _synthese(saat, 1, F_SCHNELL, t, U, 60.0, quer)          # L_u = 8,1 * 0,7 * 10 m
    stoss = _stoesse(saat, t, quer)
    u = sigma * (.80 * schnell + .55 * stoss)
    v = .78 * sigma * _synthese(saat, 2, F_SCHNELL, t, U, 20.0, quer)
    maeander = klemm(5 + 18 / (U + .4), 6, 45) * _synthese(saat, 3, F_LANGSAM, t, max(U, 1.0), 900.0, quer * .3) * .8
    betrag = max(0.0, U + lang + u)
    dreh = math.degrees(math.atan2(v, max(.6, U + lang + u)))
    return dict(wind_jetzt=math.hypot(betrag, v), richtung_jetzt=(l['wind_richtung'] + maeander + dreh) % 360,
                boe_schnell=u, boe_langsam=lang, richtung_schwankung=maeander + dreh)

def abschattung(abstand_luv_m, baumhoehe_m=18.0):
    """Faktor auf den Wind im Lee von Wald oder Ufer: nah am Ufer rund 0,4, nach etwa 20 Baumhöhen fast frei."""
    x = max(0.0, abstand_luv_m) / (8.0 * baumhoehe_m)
    return 1.0 - .6 * math.exp(-x ** 1.3)

def windprofil(u10, z, z0=.0002, d=0.0):
    """Logarithmisches Profil. See z0 = 0,0002 m, Wald z0 = 1 m und d = 0,7 * Baumhöhe."""
    return u10 * math.log(max(z - d, z0 * 2) / z0) / math.log(max(10.0 - d, z0 * 2) / z0) if z - d > z0 else 0.0

# ---------------------------------------------------------------- Blitze (Echtzeit)
def blitze(saat, te_von, te_bis, rate_je_min, zellen):
    """Alle Blitze mit Beginn in [te_von, te_bis). Raster 4 s, je Zelle. Zeiten in Echtsekunden."""
    aus = []
    for z in zellen:
        rate = z['blitz_je_min']
        if rate <= 0: continue
        m = z['minute']
        for slot in range(int(math.floor(te_von / 4.0)), int(math.floor((te_bis - 1e-6) / 4.0)) + 1):
            zid = z['id']
            n = poisson(rate * 4.0 / 60.0, saat, zid, slot, 600)
            for i in range(n):
                r = lambda k: zf(saat, zid, slot, i, k)
                t = slot * 4.0 + 4.0 * r(601)
                if not te_von <= t < te_bis: continue
                p_ic = .96 if m < -22 else .75 if m < 25 else .68
                wolke = r(602) < p_ic
                dist = max(.08, z['entfernung_km'] + 2.6 * normal(saat, zid, slot, i, 603))
                richt = (z['richtung'] + math.degrees(math.atan2(2.5 * normal(saat, zid, slot, i, 604), max(z['entfernung_km'], 1.0)))) % 360
                stoesse, zeit = [], 0.0
                if wolke:
                    for k in range(3 + int(6 * r(605))):
                        stoesse.append((round(zeit, 3), round(.25 + .5 * zf(saat, zid, slot, i, 606, k), 2)))
                        zeit += .02 + .09 * zf(saat, zid, slot, i, 607, k)
                else:
                    zahl = 1 + min(14, int(-math.log(1 - r(605)) * 2.9))
                    for k in range(zahl):
                        stoesse.append((round(zeit, 3), round(1.0 if k == 0 else .35 + .5 * zf(saat, zid, slot, i, 606, k), 2)))
                        zeit += .060 * math.exp(.7 * normal(saat, zid, slot, i, 607 + k))      # geometrisches Mittel 60 ms
                hell = (1.0 if not wolke else .55) / (1 + (dist / 4.0) ** 2)
                hoerbar = dist < 14 + 8 * r(608)
                aus.append(dict(t=t, art='Wolke-Wolke' if wolke else 'Wolke-Boden', entfernung_m=round(dist * 1000), richtung=round(richt),
                                teilentladungen=stoesse, dauer_s=round(zeit + .08, 2), helligkeit=round(hell, 3),
                                donner_nach_s=round(dist * 1000 / 343.0, 2) if hoerbar else None,
                                donner_dauer_s=round(3 + 9 * r(609) + .9 * min(dist, 15), 1),
                                donner_tiefpass_hz=round(klemm(4000.0 / (1 + dist) ** 1.2, 80, 4000)),
                                donner_knall=(not wolke) and dist < 1.8,
                                donner_pegel=round(klemm(1.0 / (1 + dist / 1.5) * (.6 if wolke else 1.0), 0, 1), 3)))
    return sorted(aus, key=lambda b: b['t'])

def gefahr(l, auf_wasser=False, unter_baum=False, exponiert=False):
    """Gefahr für die Figur 0..1 und Rat. 30-30-Regel: unter 30 s zwischen Blitz und Donner Schutz suchen."""
    d = min((z['entfernung_km'] for z in l['zellen'] if z['blitz_je_min'] > .05), default=99.0)
    g = klemm((14 - d) / 12, 0, 1)
    f = 1.0 + (.8 if auf_wasser else 0) + (.6 if unter_baum else 0) + (.5 if exponiert else 0)
    g = klemm(g * f / 1.8, 0, 1)
    if d > 16: rat = 'keine Gefahr'
    elif d > 10: rat = 'Gewitter in der Nähe: Boot an Land, Lager sichern'
    else: rat = 'Schutz suchen: runter vom Wasser, weg von einzelnen hohen Bäumen, in die Hocke, 30 Minuten nach dem letzten Donner warten'
    return dict(wert=g, naechste_zelle_km=None if d > 90 else d, rat=rat)

# ---------------------------------------------------------------- Nässe, Regenbogen, Tabelle
_NASS = {}

def naesse(saat, t_h, eingriffe=()):
    """Rechnet die letzten 14 Stunden in 10-Minuten-Schritten nach (kein gespeicherter Zustand nötig)."""
    schluessel = (saat, tuple((e['name'], e['ab'], e['zeitraffer'], e['dauer'], e['nummer']) for e in eingriffe))
    cache = _NASS.setdefault(schluessel, {})
    i1 = int(math.floor(t_h * 6))
    s = dict(nass=0.0, pfuetze=0.0, kronen=0.0)
    for i in range(i1 - 84, i1 + 1):
        if i not in cache:
            l = langsam(saat, i / 6.0, eingriffe)
            cache[i] = (l['regen_mmh'], l['licht'], l['wind_mittel'], l['sonne_hoehe'])
        regen, licht, wind, hs = cache[i]
        s = _naesse_schritt(s, regen, licht, wind, hs, 10.0 if i < i1 else (t_h * 6 - i1) * 10.0)
    return s

def _naesse_schritt(s, regen, licht, wind, hs, minuten):          # wie naesse_schritt in naturwelt-wetter-licht-himmel.md, 7.2
    mm = regen * minuten / 60
    sonne = max(0.0, math.sin(math.radians(hs))) * licht
    nass = 1 - (1 - s['nass']) * math.exp(-mm / .4)
    pf = min(1.0, s['pfuetze'] + max(0.0, regen - 1.5) * minuten / 60 / 6)
    kr = min(1.0, s['kronen'] + mm / 1.2)
    if regen < .05:
        nass *= math.exp(-minuten * (.4 + 1.2 * sonne + .15 * wind) / 240)
        pf *= math.exp(-minuten * (1 + sonne) / 240)
        kr *= math.exp(-minuten / 25)
    return dict(nass=nass, pfuetze=pf, kronen=kr)

def regenbogen(l):
    """Sonne frei, tiefer als 42°, Regen gegenüber der Sonne (oder Regen hier bei Sonnenschein)."""
    hs = l['sonne_hoehe']
    if not 0.5 < hs < 42: return None
    az = sonnenazimut(l['t_h']); gegen = (az + 180) % 360
    frei = klemm(1 - l['cb'] - l['ns'] - l['sc'] - .5 * l['cu'] - l['ast'], 0, 1)
    best = 0.0
    for v in l['regenvorhaenge']:
        ab = abs((v['richtung'] - gegen + 180) % 360 - 180)
        if ab < 55 and v['entfernung_km'] < 15:
            best = max(best, klemm(v['regen_mmh'] / 4, 0, 1) * (1 - ab / 70))
    if .05 < l['regen_mmh'] < 6: best = max(best, .7)
    k = best * klemm(frei * 2.2, 0, 1)
    if k < .15: return None
    return dict(staerke=round(k, 2), mitte_richtung=round(gegen), bogen_hoehe_grad=round(42 - hs, 1), nebenbogen=k > .55)

_ton = lambda x: round(klemm(x, 0, 1), 3)

def auf_tabelle(l, boen_jetzt=None):
    """Abbildung auf die Felder der Wettertabelle (naturwelt-wetter-licht-himmel.md, 7.2) plus wind_wolken, nebel_dichte, windrichtung_rad, zustand."""
    teile = dict(Cumulus=(.045, 1), Cumulonimbus=(.105, 3), Stratocumulus=(.055, 1.2), Nimbostratus=(.072, 2), Altocumulus=(.030, .25),
                 Altostratus=(.035, .3), Cirrostratus=(.016, .05), Cirrus=(.016, .03))
    teile['Nebel/Stratus'] = (.060, 1)
    sw, su, sd, se = 1e-3, 1.8 * 1e-3, .5 * 1e-3, math.log(.030) * 1e-3
    for s in l['wolken']:
        ext, gew = teile[s['gattung']]
        w = gew * s['deckung'] ** 2
        sw += w; su += w * s['unterkante_m'] / 1000; sd += w * min(s['dicke_m'], 7000) / 1000; se += w * math.log(ext)
    hs = l['sonne_hoehe']
    U = l['wind_mittel'] + (boen_jetzt['boe_langsam'] if boen_jetzt else 0)
    tag = weich(hs, -4, 6)
    morgen = 1 + .5 * weich(l['stunde'], 2.5, 4.0) * (1 - weich(l['stunde'], 6.5, 9))
    mr = math.atan2(-math.cos(math.radians(l['wind_richtung'] + 180)), math.sin(math.radians(l['wind_richtung'] + 180)))
    d = dict(
        deckung=l['deckung'], bank=l['bank'], tuerme=l['tuerme'], unterkante_km=su / sw, dicke_km=sd / sw, extinktion=math.exp(se / sw),
        licht=l['licht'], sicht_m=l['sicht_m'],
        nebel_abfall=mix(.10, 1.5, max(l['nebel'], .7 * l['dunst_nach_regen'])), nebel_g=mix(.20 + .1 * min(1, l['regen_mmh']), .72, max(l['nebel'], l['dunst_nach_regen'])),
        seenebel=max(l['seenebel'], .6 * l['dunst_nach_regen']), regen=l['regen_mmh'], tropfen_mm=max(l['tropfen_mm'], .2) if l['regen_mmh'] > .01 else 1.0,
        wind=max(.2, U), boe=l['boe'], blitz_min=l['blitz_je_min'],
        ton_wind=_ton(.05 + U / 11), ton_wellen=_ton(.05 + U / 11), ton_regen=_ton((l['regen_mmh'] / 10) ** .45) if l['regen_mmh'] > .02 else 0.0,
        ton_voegel=_ton(tag * morgen * (1 - min(1, l['regen_mmh'] / 2)) * (1 - min(1, U / 12)) * (1 - l['cb']) * .9),
        ton_muecken=_ton(weich(l['temperatur_c'], 9, 18) * (1 - weich(U, 1.0, 3.5)) * (.35 + .65 * weich(-hs, -20, 0)) * (1 - min(1, l['regen_mmh']))))
    d['wind_wolken'] = next((s['zug_ms'] for s in l['wolken'] if s['gattung'] in ('Cumulus', 'Stratocumulus', 'Cumulonimbus', 'Nimbostratus')), 2.5 * U + 2)
    d['nebel_dichte'] = min(1.0, 43.2 / max(20.0, l['sicht_m']))
    d['windrichtung_rad'] = mr                           # wohin der Wind weht, Weltachsen X Ost / Y Süd (Unreal)
    d['zustand'] = naechster_zustand(l, d)
    return d

def naechster_zustand(l, d):
    """Name des Wetterzustands, der am besten passt (nur Anzeige und Kompatibilität)."""
    r, w, n = l['regen_mmh'], d['wind'], l['nebel']
    if l['blitz_je_min'] > .3 and (w > 8 or r > 1): return 'gewittersturm' if l['boe'] > 15 else 'gewitter'
    if w > 22 or l['boe'] > 32: return 'orkan'
    if w > 10.5 or l['boe'] > 18: return 'sturm'
    if l['sicht_m'] < 500 or n > .7: return 'morgennebel' if l['stunde'] < 9 else 'dichter_nebel'
    if r > 15: return 'starkregen'
    if r > .05:
        if l['niederschlag'] == 'Niesel' or r < .4: return 'niesel'
        return 'schauer' if l['niederschlag'] in ('Schauer', 'Gewitterregen', 'Regen mit Hagel') else 'landregen'
    if l['dunst_nach_regen'] > .3 or n > .2: return 'nach_regen'
    if w > 6.0: return 'windig'
    if l['st'] > .5: return 'tiefe_wolken'
    if l['deckung'] > .85: return 'bedeckt'
    if l['deckung'] > .65: return 'stark_bewoelkt'
    if l['bank'] > .5: return 'abendstimmung'
    if l['deckung'] > .48: return 'wechselnd'
    if l['deckung'] > .34: return 'leicht_bewoelkt'
    if l['sicht_m'] < 12000: return 'dunstig'
    if 0 < l['sonne_hoehe'] < 8 and l['stunde'] > 15 and l['ci'] + l['ac'] > .35: return 'gluehender_abend'
    return 'heiter' if l['himmel_bedeckt'] > .18 else 'klar'

# ---------------------------------------------------------------- Hauptfunktion
def wetter(startwert, spielzeit, echtzeit=None, eingriffe=(), mit_naesse=True, ort=(0.0, 0.0), blitz_fenster=10.0):
    te = spielzeit if echtzeit is None else echtzeit
    t_h = spielzeit / 3600.0
    l = langsam(startwert, t_h, eingriffe)
    vor = langsam(startwert, t_h - 3.0, eingriffe)
    l['tendenz_hpa_3h'] = l['druck_hpa'] - vor['druck_hpa']
    b = boen(startwert, te, l, *ort)
    l.update(b)
    l['boe'] = max(l['boe'], b['wind_jetzt'])
    l['blitze'] = blitze(startwert, te, te + blitz_fenster, l['blitz_je_min'], l['zellen'])
    l['regenbogen'] = regenbogen(l)
    l['vorzeichen'] = vorzeichen(l, l['tendenz_hpa_3h'])
    l['gefahr'] = gefahr(l)
    if mit_naesse:
        n = naesse(startwert, t_h, eingriffe)
        l.update(naesse=n['nass'], pfuetzen=n['pfuetze'], kronen_naesse=n['kronen'])
    l['zeit'] = datum(t_h).isoformat(timespec='minutes')
    l['tabelle'] = auf_tabelle(l, b)
    return l

def spielzeit_aus(tag, uhrzeit):
    """('2025-07-10', 14.5) -> Spielsekunden seit START."""
    return (dt.datetime.fromisoformat(tag) - START).total_seconds() + uhrzeit * 3600

def zeile(l):
    return (f"{l['zeit'][5:].replace('T', ' ')}  {l['druck_hpa']:6.1f} hPa ({l['tendenz_hpa_3h']:+.1f})  {l['temperatur_c']:4.1f}°C  {l['feuchte']:3.0f}%  "
            f"Wind {l['wind_mittel']:4.1f} Bö {l['boe']:4.1f} aus {l['wind_richtung']:3.0f}°  Wolken {l['deckung'] * 100:3.0f}%  "
            f"Regen {l['regen_mmh']:4.1f}  Sicht {l['sicht_m'] / 1000:4.1f} km  Blitz {l['blitz_je_min']:.1f}/min  [{l['tabelle']['zustand']}] {l['lage']}")

if __name__ == '__main__':
    import argparse, json
    for strom in (sys.stdout, sys.stderr):
        if hasattr(strom, 'reconfigure'): strom.reconfigure(encoding='utf-8')
    a = argparse.ArgumentParser(description='Wettermodell')
    a.add_argument('--startwert', type=int, default=1)
    a.add_argument('--tag', help='JJJJ-MM-TT, ohne Angabe der Starttag')
    a.add_argument('--breite', type=float)
    a.add_argument('--laenge', type=float)
    a.add_argument('--start', help='Starttag JJJJ-MM-TT (spielzeit 0)')
    a.add_argument('--uhrzeit', type=float, default=12.0)
    a.add_argument('--stunden', type=float, default=0, help='Verlauf über so viele Stunden ausgeben')
    a.add_argument('--schritt', type=float, default=1.0, help='Schritt in Stunden')
    a.add_argument('--erzwinge', choices=sorted(SZENARIEN), help='Lage ab --uhrzeit erzwingen')
    a.add_argument('--zeitraffer', type=float, default=1.0)
    a.add_argument('--json', action='store_true')
    o = a.parse_args()
    ort_setzen(breite=o.breite, laenge=o.laenge, start=o.start)
    t0 = spielzeit_aus(o.tag or START.date().isoformat(), o.uhrzeit)
    eing = [erzwinge(o.erzwinge, t0, zeitraffer=o.zeitraffer)] if o.erzwinge else []
    if o.stunden:
        x = 0.0
        while x <= o.stunden + 1e-9:
            print(zeile(wetter(o.startwert, t0 + x * 3600, eingriffe=eing, mit_naesse=False)))
            x += o.schritt
    else:
        l = wetter(o.startwert, t0, eingriffe=eing)
        print(json.dumps(l, ensure_ascii=False, indent=1) if o.json else zeile(l))
