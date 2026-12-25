"""Klangprofil je Wetterlage. Reines Python (kein unreal, nur Standardbibliothek), von Editor, Regler und Spiel nutzbar.
   python klangprofile.py [--klaenge ORDNER]      = Prüftabelle aller Lagen; mit ORDNER zusätzlich: ist zu jeder Schicht eine Datei da (verzeichnis.json aus klaenge_rechnen.py)
Grundsatz: Die Lautstärken folgen dem AUGENBLICKLICHEN Wind (Böen aus ../wettermodell.py), dem trägen Seegang und dem Regen in mm/h.
Das Profil gibt jeder Lage nur ihren Charakter: Anhebungen in dB, Klangfarbe, Ereignisse. Alle Pegel sind Ziel-Lautheiten in LUFS am Ohr, daraus wird mit der gemessenen
Lautheit der Datei (verzeichnis.json) der Verstärkungsfaktor. Benutzung je Tick (vorher einmal klaenge_ordner(ORDNER) aufrufen):
   p = profil('sturm')                       oder  mische(profil('windig'), profil('sturm'), u)  während eines Wetterwechsels
   m = mischung(p, wind=14.2, seewind=11.0, regen=2.0, ton=lage('sturm'), wind_soll=17)   -> {'Kiefer_Sturm': 0.71, ...}
   g = Klangregie(saat); laut, ereignisse, profil = g.tick(l, dt)    mit l = wettermodell.wetter(...)   <- der einfachste Weg, macht alles Folgende selbst
   e = Ereignisse(saat); e.schritt(p, wind, seewind, regen, dt)  -> [(Kategorie, Lautstärke 0..1, Entfernung m), ...], darin das Knarren beim Zurückschwingen"""
import json, math, pathlib, random, sys
VERZEICHNIS = pathlib.Path('./klaenge/verzeichnis.json')
def klaenge_ordner(ordner):
    """Ordner mit den gerechneten Klängen festlegen (enthält verzeichnis.json)."""
    global VERZEICHNIS; VERZEICHNIS = pathlib.Path(ordner) / 'verzeichnis.json'; _datei.clear()

# Kennwerte je Wetterlage: Wind und Böe m/s, Regen mm/h, Lautstärkewünsche 0..1 der Wettertabelle (None = nur nach Wind). Zahlen: naturwelt-wetter-licht-himmel.md, erweitert um Sturm-, Regen- und Nebellagen
LAGEFELDER = ('wind', 'boe', 'regen', 'ton_wind', 'ton_wellen', 'ton_regen', 'ton_muecken')
LAGEN = {
    # Lage                Wind Böe Regen Ton: Wind Wellen Regen Mücken
    'klar'             : (2, 4, 0, 0.25, 0.25, 0, 0.4),
    'heiter'           : (3, 6, 0, 0.35, 0.35, 0, 0.3),
    'wechselnd'        : (4, 8, 0, 0.45, 0.45, 0, 0.2),
    'abendstimmung'    : (1.8, 4, 0, 0.2, 0.25, 0, 0.6),
    'bedeckt'          : (3.5, 6, 0, 0.4, 0.4, 0, 0.2),
    'niesel'           : (2.5, 4, 0.5, 0.3, 0.3, 0.25, 0.1),
    'schauer'          : (6, 11, 8, 0.7, 0.7, 0.75, 0),
    'gewitter'         : (8, 17, 25, 0.9, 0.9, 1, 0),
    'leicht_bewoelkt'  : (3, 6, 0, 0.3, 0.3, 0, 0.3),
    'stark_bewoelkt'   : (5, 9, 0, 0.5, 0.5, 0, 0.2),
    'tiefe_wolken'     : (3, 6, 0, 0.35, 0.35, 0, 0.1),
    'windig'           : (9, 14, 0, 0.8, 0.8, 0, 0),
    'landregen'        : (4, 7, 4, 0.45, 0.5, 0.55, 0),
    'starkregen'       : (7, 12, 35, 0.7, 0.75, 1, 0),
    'sturm'            : (17, 26, 2, 1, 1, 0.35, 0),
    'orkan'            : (29, 42, 6, 1, 1, 0.5, 0),
    'gewittersturm'    : (19, 30, 32, 1, 1, 1, 0),
    'dichter_nebel'    : (0.6, 1, 0, 0.05, 0.05, 0, 0.2),
    'dunstig'          : (1.5, 3, 0, 0.15, 0.2, 0, 0.6),
    'gluehender_abend' : (1.5, 3, 0, 0.15, 0.2, 0, 0.6),
    'nach_regen'       : (0.8, 2, 0, 0.1, 0.1, 0, 0.8),
    'morgennebel'      : (0.4, 1, 0, 0.05, 0.05, 0, 0.5),
    'windstille'       : (.4, .6, 0, None, None, 0, 0),
    'saeuseln'         : (2.2, 3.3, 0, None, None, 0, 0),
    'brise'            : (5, 7.5, 0, None, None, 0, 0),
    'stuermisch'       : (13, 19.5, 0, None, None, 0, 0),
}
def lage(name): return {k: v for k, v in zip(LAGEFELDER, LAGEN[name]) if v is not None}

SPALTEN = ('wald', 'laub', 'schilf', 'ohr', 'ufer', 'fernbrandung', 'regen', 'zelt', 'nachtropfen', 'insekten', 'fernweite', 'tiefpass', 'knarren_ab', 'ast', 'grossast', 'gischt', 'text')
# wald laub schilf ohr ufer fernbrandung regen zelt = Anhebung in dB; nachtropfen, insekten 0..1; fernweite = wie weit ferne Rufe tragen (1 = normal); tiefpass = Klangfarbe der Ferne in Hz
# knarren_ab = Böe in m/s, ab der Stämme beim Zurückschwingen knarren; ast, grossast = Brüche je Minute; gischt = Faktor auf die aus Welle und Takt berechneten Gischtschläge
PROFILE = {
    #                    wald laub schilf ohr ufer fernb regen zelt nachtr insekt weite tiefp knarr ast  gross gischt
    'klar':             (-1,   2,   1,   -3,  0,   -3,   0,   0,    0,    1.0,  1.0, 16000, 9.0, .00, 0,    0,   'Warmer Sommertag: feines Laubrascheln vor leisem Kiefernsäuseln, Glucksen am Fels, Hummeln'),
    'heiter':           (0,    1,   1,   -2,  0,   -2,   0,   0,    0,    1.0,  1.0, 16000, 9.0, .00, 0,    0,   'Leichte Brise, Laub und Schilf wechseln sich ab, kleine Wellen'),
    'wechselnd':        (0,    0,   0,   -1,  0,   -1,   0,   0,    0,    .6,   1.0, 15000, 8.5, .02, 0,    .5,  'Wind kommt und geht, das Rauschen wandert durch den Wald'),
    'abendstimmung':    (-3,   1,   0,   -5,  2,   -4,   0,   0,    0,    .3,   1.3, 15000, 9.0, .00, 0,    0,   'Stiller Abend: jedes Plätschern ist zu hören, Mücken am Ohr, Rufe tragen weit über den See'),
    'bedeckt':          (0,    -1,  0,   -1,  0,   -1,   0,   0,    0,    .3,   .9,  12000, 9.0, .01, 0,    0,   'Gedämpfter grauer Tag, gleichmäßiges tiefes Rauschen'),
    'niesel':           (-2,   -4,  -2,  -3,  0,   -2,   0,   0,    .5,   0,    .7,  8000,  10., .00, 0,    0,   'Feines Zischeln auf Blättern und Zelt, einzelne Tropfen aus den Kronen, sonst fast still'),
    'schauer':          (1,    0,   0,   0,   0,   0,    1,   0,    .4,   0,    .6,  9000,  8.0, .05, 0,    .7,  'Böe voraus, dann prasselt es los und reißt ebenso plötzlich ab'),
    'gewitter':         (2,    1,   0,   1,   1,   1,    1,   2,    .4,   0,    .6,  8000,  7.5, .20, .02,  1.0, 'Fallwind, schwerer Regen, Donner aus wechselnder Entfernung, erste brechende Äste'),
    'leicht_bewoelkt':  (0,    1,   1,   -2,  0,   -2,   0,   0,    0,    .9,   1.0, 16000, 9.0, .00, 0,    0,   'Wie heiter, etwas ruhiger'),
    'stark_bewoelkt':   (1,    0,   0,   0,   0,   0,    0,   0,    0,    .3,   .9,  12000, 8.5, .03, 0,    .6,  'Frischer Wind, dunkleres Waldrauschen, Wellen klatschen'),
    'tiefe_wolken':     (-1,   -2,  -1,  -2,  0,   0,    0,   0,    .2,   0,    .7,  7000,  9.5, .00, 0,    0,   'Schwere, feuchte Luft: Nahes klar, Fernes dumpf'),
    'windig':           (1,    1,   2,   1,   0,   0,    0,   1,    0,    0,    .7,  13000, 7.5, .10, 0,    1.0, 'Kräftige Böen, Stämme knarren beim Zurückschwingen, Schilf rauscht, Zelt schlägt'),
    'landregen':        (-1,   -3,  -2,  -1,  0,   0,    0,   0,    .7,   0,    .6,  8000,  9.0, .01, 0,    .3,  'Gleichmäßiges Rauschen auf Laub und Wasser, dazu dicke Tropfen aus den Kronen'),
    'starkregen':       (0,    -3,  -3,  0,   -2,  -2,   1,   1,    .6,   0,    .4,  6000,  8.0, .05, 0,    .6,  'Wolkenbruch: der Regen deckt Wald und Ufer fast zu, das Zelt dröhnt'),
    'sturm':            (2,    0,   1,   2,   1,   3,    0,   3,    .2,   0,    .4,  12000, 7.0, .60, .10,  1.3, 'Tiefes Brausen, Brandung an Fels und fern rings um den See, ächzende Stämme, Äste brechen'),
    'gewittersturm':    (3,    0,   0,   3,   1,   3,    1,   4,    .2,   0,    .3,  9000,  6.5, .90, .22,  1.6, 'Alles zugleich: Orkanböen, Regenwände, Donner in schneller Folge, splitternde Äste'),
    'dichter_nebel':    (-6,   -6,  -4,  -8,  -1,  -6,   0,   0,    .45,  0,    .5,  3500,  12., .00, 0,    0,   'Gedämpfte Stille: kein Wind, nur Nebeltropfen und ein Glucksen, alles Ferne wie in Watte'),
    'dunstig':          (-3,   0,   0,   -5,  0,   -5,   0,   0,    0,    1.0,  .9,  9000,  9.0, .00, 0,    0,   'Schwüle Ruhe, Insekten summen, Wasser kaum hörbar'),
    'gluehender_abend': (-3,   0,   0,   -5,  2,   -4,   0,   0,    0,    .4,   1.3, 14000, 9.0, .00, 0,    0,   'Windarmer Abend, Mückenschwarm am Ufer, weit tragende Rufe'),
    'nach_regen':       (-3,   -4,  -3,  -6,  1,   -4,   0,   0,    1.0,  .3,   1.1, 11000, 9.0, .00, 0,    0,   'Es tropft von allen Ästen, bei jedem Windhauch ein kleiner Schauer aus den Kronen, Vögel setzen ein'),
    'morgennebel':      (-6,   -5,  -4,  -8,  2,   -5,   0,   0,    .25,  0,    1.4, 7000,  12., .00, 0,    0,   'Windstille: kalte Luft über dem Wasser trägt Rufe kilometerweit, sonst nur Glucksen'),
    # Zwischenstufen nach Wind, von lage_name() vergeben
    'windstille':       (-5,   -6,  -5,  -10, 1,   -6,   0,   0,    0,    1.0,  1.4, 16000, 12., .00, 0,    0,   'Kein Hauch: man hört Insekten, das eigene Gehen und das Glucksen unter dem Fels'),
    'saeuseln':         (0,    2,   1,   -4,  0,   -4,   0,   0,    0,    1.0,  1.1, 16000, 10., .00, 0,    0,   'Die Birke flüstert vor den Kiefern'),
    'brise':            (0,    1,   1,   -1,  0,   -2,   0,   0,    0,    .6,   1.0, 15000, 9.0, .01, 0,    .5,  'Kiefern rauschen auf und ab, kleine Wellen schlagen an'),
    'stuermisch':       (2,    1,   2,   2,   1,   1,    0,   2,    0,    0,    .6,  13000, 7.2, .30, .03,  1.1, 'Lautes Sausen, Stämme knarren bei jeder Böe, Gischt am Anlegefels'),
    'orkan':            (3,    0,   0,   4,   2,   4,    0,   5,    .1,   0,    .2,  10000, 6.5, 1.6, .45,  1.8, 'Dröhnender Wald, Wind reißt an den Ohren, Bäume brechen, Brandung wie am Meer'),
}

WINDSTUFEN = {'Kiefer': (('Windstille', .9), ('Saeuseln', 2.2), ('Brise', 5), ('Stark', 9.5), ('Sturm', 17), ('Orkan', 28)), 'Birke': (('Saeuseln', 2.7), ('Brise', 5), ('Stark', 9.5), ('Sturm', 18)),
              'Schilf': (('Saeuseln', 2.7), ('Brise', 5), ('Sturm', 13)), 'Ohrwind': (('Brise', 5), ('Stark', 10), ('Sturm', 18), ('Orkan', 28))}
REGENSTUFEN = (('Niesel', .6), ('Landregen', 4), ('Starkregen', 32))
KURVE = ((0, 0), (.4, .05), (1.5, .16), (2, .25), (3, .35), (4, .45), (5, .56), (6, .68), (9, .82), (17, 1.0), (28, 1.17), (40, 1.27))      # Windtempo -> Lautstärkewunsch ton_wind


def linie(x, punkte):
    if x <= punkte[0][0]: return punkte[0][1]
    for (a, fa), (b, fb) in zip(punkte, punkte[1:]):
        if x <= b: return fa + (fb - fa) * (x - a) / (b - a)
    return punkte[-1][1]


def stufen(x, anker):
    """Gleiche Leistung überblenden, logarithmisch zwischen den Stufen: höchstens zwei Schleifen gleichzeitig. -> {Stufe: 0..1}"""
    aus = {n: 0.0 for n, _ in anker}; l = math.log(max(x, 1e-3))
    if l <= math.log(anker[0][1]): aus[anker[0][0]] = 1.0; return aus
    for (a, xa), (b, xb) in zip(anker, anker[1:]):
        if l <= math.log(xb): t = (l - math.log(xa)) / math.log(xb / xa); aus[a] = math.cos(t * math.pi / 2); aus[b] = math.sin(t * math.pi / 2); return aus
    aus[anker[-1][0]] = 1.0; return aus


def profil(name):
    if name not in PROFILE: raise KeyError(f'Kein Klangprofil für die Wetterlage „{name}“, bitte in klangprofile.py ergänzen')
    return dict(zip(SPALTEN, PROFILE[name]), name=name)


def mische(a, b, u):
    """Zwei Profile weich überblenden (u 0..1), Tiefpass logarithmisch."""
    aus = {k: a[k] + (b[k] - a[k]) * u for k in SPALTEN if k not in ('text', 'tiefpass')}
    aus['tiefpass'] = math.exp(math.log(a['tiefpass']) * (1 - u) + math.log(b['tiefpass']) * u); aus['name'], aus['text'] = (a, b)[u > .5]['name'], (a, b)[u > .5]['text']; return aus


_datei = {}
def dateien():
    if not _datei: _datei.update(json.loads(VERZEICHNIS.read_text(encoding='utf-8')))
    return _datei


def wellenhoehe(u): return .05 * u * min(1, max(0, (u - .9) / 3.2))            # dieselbe Formel wie im Wassermaterial und in klaenge_rechnen.seegang
def wellentakt(u): return math.sqrt(2 * math.pi * 1.264 * max(u, .5) ** .667 / 9.81)


def zielpegel(p, wind, seewind=None, regen=0.0, ton=None, wind_soll=None, kronen=0.0, ort=None, zelt=False, muecken=None):
    """Ziel-Lautheit je Schicht in LUFS. wind = augenblicklich (m/s), seewind = über Minuten geglättet, regen = mm/h, ton = Zeile der Wettertabelle (ton_wind, ton_wellen, ton_regen verschieben den Pegel),
    wind_soll = Mittelwind dieser Lage, kronen = Nässe der Kronen 0..1, ort = {'wald','fels','ufer'} Anteile um den Hörer, zelt = Hörer sitzt im Zelt."""
    seewind = wind if seewind is None else seewind; ton = ton or {}; ort = ort or dict(wald=.5, fels=.25, ufer=.25); innen = -7.0 if zelt else 0.0; L = {}
    nenn = linie(wind_soll if wind_soll is not None else ton.get('wind', wind), KURVE)
    kw = linie(wind, KURVE) + (ton['ton_wind'] - nenn if 'ton_wind' in ton else 0); ks = linie(seewind, KURVE) + (ton['ton_wellen'] - nenn if 'ton_wellen' in ton else 0)
    wald = -50 + 29 * kw + p['wald'] + innen
    for n, g in stufen(wind, WINDSTUFEN['Kiefer']).items(): L['Bett_Kiefern_' + n] = (wald - 2, g); L['Kiefer_' + n] = (wald - 4, g)
    for n, g in stufen(wind, WINDSTUFEN['Birke']).items(): L['Birke_' + n] = (wald - 3 + 3 * max(0, 1 - wind / 6) + p['laub'] - 30 * max(0, 1 - wind / 1.4), g)
    for n, g in stufen(wind, WINDSTUFEN['Schilf']).items(): L['Schilf_' + n] = (wald - 5 + p['schilf'] - 30 * max(0, 1 - wind / 1.2), g)
    ohr = -59 + 29 * math.log10(max(wind, .3)) + p['ohr'] - (30 if zelt else 0)
    for n, g in stufen(wind, WINDSTUFEN['Ohrwind']).items(): L['Ohrwind_' + n] = (ohr, g)
    ufer = -48 + 27 * ks + p['ufer'] + innen; h = wellenhoehe(seewind); u1 = min(1, max(0, (seewind - 1.8) / 2.7)); u2 = min(1, max(0, (seewind - 5) / 4))
    L['Fels_Plaetschern'] = (max(ufer, -44) , math.cos(u1 * u2 * math.pi / 2)); L['Glucksen'] = (max(-46, ufer - 3) + 2 * (p['ufer'] > 0), 1 - .8 * u2); L['Kleine_Wellen'] = (ufer, math.sin(u1 * math.pi / 2) * math.cos(u2 * math.pi / 2))
    for n, g in stufen(seewind, (('Stark', 9.5), ('Sturm', 17), ('Orkan', 26))).items(): L['Brandung_' + n] = (ufer + 1, g * math.sin(u2 * math.pi / 2))
    L['Ferne_Brandung'] = (-41 + 24 * max(0, ks - .7) / .47 * .7 + p['fernbrandung'] + innen, min(1, max(0, (seewind - 5) / 5)))
    if regen > .02:
        r = -45 + 15.5 * math.log10(max(regen, .05) / .5) + p['regen'] + (8 * (ton['ton_regen'] - linie(math.log10(max(regen, .05)), ((-1.3, 0), (-.3, .25), (.6, .55), (.9, .75), (1.4, 1.0)))) if 'ton_regen' in ton else 0)
        for n, g in stufen(regen, REGENSTUFEN).items():
            for wo, anteil in (('Laub', ort['wald']), ('Fels', ort['fels']), ('Wasser', ort['ufer'])): L[f'Regen_{wo}_{n}'] = (r + innen, g * math.sqrt(anteil))
            L['Regen_Zelt_' + n] = (r + (6 if zelt else -3) + p['zelt'] * .3, g)
    L['Nachtropfen'] = (-39 + innen, max(p['nachtropfen'] * (1 if regen < .2 else .7), kronen * min(1, max(0, 1.2 - 2 * regen))))
    L['Zelt_Flattern'] = (-60 + 30 * math.log10(max(wind, 1)) + p['zelt'] + (8 if zelt else 0), min(1, max(0, (wind - 4) / 4)))
    L['Mueckenschwarm'] = (-46, min(1, (muecken if muecken is not None else ton.get('ton_muecken', 0)) / .6) * max(0, 1 - wind / 4)); return L


SCHICHTDATEI = {'Fels_Plaetschern': 'Fels_Plaetschern_01', 'Kleine_Wellen': 'Kleine_Wellen_01'}
def summe(L):
    """Gesamtlautheit am Ohr in LUFS; Punktquellen (Kiefer_, Zelt) zählen nicht mit, sie sind nur aus der Nähe laut."""
    return 10 * math.log10(sum(g * g * 10 ** (p / 10) for n, (p, g) in L.items() if g > .01 and not n.startswith(('Kiefer_', 'Regen_Zelt', 'Zelt_'))) + 1e-9)


def deckel(S): return .55 * max(0.0, S + 22)                                    # ab -22 LUFS wird gestaucht: Sturm soll laut wirken, aber nicht übersteuern und Donner noch durchlassen


def mischung(p, wind, **lage):
    """Verstärkungsfaktor je Schicht (0 = stumm). Schichtname = Dateiname, nur Fels_Plaetschern und Kleine_Wellen haben zwei Fassungen."""
    V = dateien(); aus = {}; L = zielpegel(p, wind, **lage); ab = deckel(summe(L))
    for n, (q, g) in L.items(): aus[n] = 0.0 if g < .01 or q < -68 else round(min(2.0, g * 10 ** ((q - ab - V[SCHICHTDATEI.get(n, n)]['lufs']) / 20)), 4)
    return aus


class Stamm:
    """Stamm als gedämpfter Schwinger (Kiefer 12 m: rund 0,3 Hz, Dämpfung 6 %). Die Böe biegt ihn (Kraft ~ U²), beim Zurückschwingen reibt er am Nachbarn: genau dann meldet schritt() ein Knarren."""
    def __init__(self, saat=0): r = random.Random(saat); self.w = 2 * math.pi * r.uniform(.22, .42); self.d = r.uniform(.05, .09); self.dick = self.w < 2 * math.pi * .31; self.x = self.v = 0.0; self.tief = 0.0; self.r = r; self.pause = 0.0; self.stolz = r.uniform(.9, 1.6)
    def schritt(self, wind, dt, ab):
        """-> 0 oder Stärke des Knarrens 0,1..1. ab = Schwelle in m/s aus dem Profil. x = Auslenkung in der Einheit (m/s)²/100."""
        self.pause -= dt; n = max(1, int(dt / .03)); h = dt / n; aus = 0.0; ziel = (wind / 10) ** 2
        for _ in range(n):
            a = self.w ** 2 * (ziel - self.x) - 2 * self.d * self.w * self.v; v0 = self.v; self.v += a * h; self.x += self.v * h
            if v0 > 0 >= self.v:                                                # Umkehrpunkt: ab hier schwingt er zurück
                hub = self.x - self.tief; grenze = (ab * self.stolz / 10) ** 2 * 1.15
                if hub > grenze and self.x > (ab / 10) ** 2 * .8 and self.pause <= 0 and self.r.random() < .55: aus = min(1.0, .15 + .5 * (hub / grenze - 1)); self.pause = self.r.uniform(5, 28)
            elif v0 < 0 <= self.v: self.tief = self.x
        return aus


class Ereignisse:
    """Seltene Klänge einer Lage. schritt() liefert [(Kategorie, Lautstärke 0..1, Entfernung in m)]; Kategorie = Ordnername und Name des Sound Cues (SC_<Kategorie>)."""
    def __init__(self, saat=1, staemme=5): self.r = random.Random(saat); self.staemme = [Stamm(saat * 100 + i) for i in range(staemme)]; self.boe = 0.0
    def schritt(self, p, wind, seewind, regen, dt, kronen=0.0, muecken=0.0, stunde=12.0):
        r = self.r; aus = []; self.boe = max(wind, self.boe * math.exp(-dt / 6)); wurf = lambda je_min: r.random() < je_min * dt / 60
        for s in self.staemme:
            k = s.schritt(wind, dt, p['knarren_ab'])
            if k: aus.append(('Einzel_Knarren_Dick' if s.dick else 'Einzel_Knarren_Duenn', k, r.uniform(4, 25)))
        f = min(4.0, (self.boe / 17) ** 3)                                      # Brüche häufen sich in den stärksten Böen
        if wurf(p['ast'] * f): aus.append(('Einzel_Ast', r.uniform(.4, 1), r.uniform(10, 60)))
        if wurf(p['grossast'] * f): aus.append(('Einzel_Ast_Gross', r.uniform(.6, 1), r.uniform(30, 150)))
        h = wellenhoehe(seewind); je_min = 60 / wellentakt(seewind) * min(.22, max(0, h - .28) * .5) * p['gischt']
        if wurf(je_min): aus.append(('Einzel_Gischt_Gross' if h > .6 and r.random() < .4 else 'Einzel_Gischt', min(1.0, .35 + h * .8 * r.uniform(.6, 1.1)), r.uniform(5, 30)))
        if wurf(24 * max(kronen, p['nachtropfen'])): aus.append(('Einzel_Tropfen', r.uniform(.2, 1), r.uniform(.8, 6)))
        hell = 9 <= stunde <= 20
        if hell and regen < .05 and wind < 6:
            if wurf(1.1 * p['insekten']): aus.append(('Ruf_Hummel', r.uniform(.15, .5), r.uniform(.8, 3)))
            if wurf(1.6 * p['insekten']): aus.append(('Ruf_Fliege', r.uniform(.15, .5), r.uniform(.5, 2.5)))
        if wurf(3.0 * muecken * max(0, 1 - wind / 3.5)): aus.append(('Ruf_Muecke', r.uniform(.5, 1), r.uniform(.3, .9)))
        return aus


def donner(entfernung_m):
    """-> (Kategorie, Verzögerung s, Lautstärke 0..1). Entfernungen und Zeiten liefert wettermodell.blitze()."""
    d = entfernung_m; k = 'Einzel_Donner_Nah' if d < 1500 else 'Einzel_Donner_Mittel' if d < 3900 else 'Einzel_Donner_Fern'; ref = {'Einzel_Donner_Nah': 600, 'Einzel_Donner_Mittel': 2500, 'Einzel_Donner_Fern': 5000}[k]
    return k, d / 343, min(1.5, 1.3 * (ref / d) ** .9)


def donner_aus(b):
    """Blitz aus wettermodell.blitze() -> None (zu weit) oder dict(kategorie, nach_s, laut, tiefpass_hz). Der Knall eines nahen Einschlags bleibt hell, Wolkenblitze klingen dumpfer."""
    if b.get('donner_nach_s') is None: return None
    k, _, laut = donner(b['entfernung_m']); wolke = b['art'] == 'Wolke-Wolke'; laut *= .7 if wolke else 1.0
    return dict(kategorie='Einzel_Donner_Mittel' if wolke and k == 'Einzel_Donner_Nah' else k, nach_s=b['donner_nach_s'], laut=round(max(.08, laut), 3), tiefpass_hz=min(16000, b['donner_tiefpass_hz'] * (4 if b.get('donner_knall') else 2)))


def lage_name(l):
    """Name des Klangprofils zu einem Ergebnis von wettermodell.wetter(); verfeinert dessen Zustand um Windstille, stürmisch und Orkan."""
    n, u = l['tabelle']['zustand'], l['wind_mittel']; trocken = l['regen_mmh'] < .05
    if n in ('sturm', 'gewittersturm') and (u > 19 or l['boe'] > 31): return 'orkan'
    if n in ('windig', 'stark_bewoelkt', 'wechselnd') and u > 9 and trocken: return 'stuermisch'
    if u < .7 and trocken and n in ('klar', 'heiter', 'leicht_bewoelkt', 'wechselnd', 'bedeckt', 'stark_bewoelkt'): return 'windstille'
    return n


class Klangregie:
    """Verbindet Wettermodell und Klänge. tick() liefert (Verstärkung je Schicht, Ereignisse, gemischtes Profil).
    Wald, Ohr und Zelt folgen dem Wind sofort (Glättung 0,25 s), die Brandung dem Seegang (träge, rund 12 Spielminuten auf und 25 ab), das Profil gleitet in 15 s Echtzeit; auch ein sprunghafter Lagenwechsel klingt deshalb weich."""
    def __init__(self, saat=1): self.e = Ereignisse(saat); self.p = None; self.ziel = None; self.u = self.see = None; self.t = {}; self.regen = None
    def tick(self, l, dt, dt_spiel=None, zelt=False, ort=None, name=None):
        dt_spiel = dt if dt_spiel is None else dt_spiel; n = name or lage_name(l); neu = profil(n)
        if self.p is None: self.p, self.u, self.see = neu, l['wind_jetzt'], l['wind_mittel']
        self.p = mische(self.p, neu, 1 - math.exp(-dt / 5)) if self.p['name'] != n or self.ziel == n else self.p; self.ziel = n
        self.u += (l['wind_jetzt'] - self.u) * (1 - math.exp(-dt / .25)); self.see += (l['wind_mittel'] - self.see) * (1 - math.exp(-dt_spiel / (720 if l['wind_mittel'] > self.see else 1500)))
        t = {k: l['tabelle'][k] for k in ('wind', 'ton_wind', 'ton_wellen', 'ton_regen', 'ton_muecken')}; t['kronen'] = l.get('kronen_naesse', 0.0); g = 1 - math.exp(-dt / 3); self.t = {k: self.t.get(k, v) + (v - self.t.get(k, v)) * g for k, v in t.items()}; t = self.t; kr = t['kronen']
        self.regen = l['regen_mmh'] if self.regen is None else self.regen + (l['regen_mmh'] - self.regen) * (1 - math.exp(-dt / 1.5)); laut = mischung(self.p, self.u, seewind=self.see, regen=self.regen, ton=t, wind_soll=t['wind'], kronen=kr, ort=ort, zelt=zelt)
        return laut, self.e.schritt(self.p, self.u, self.see, l['regen_mmh'], dt, kr if l['regen_mmh'] < .2 else 0.0, t['ton_muecken'], l['stunde']), self.p


def ohrwinkel(kopf_rad, wind_rad):
    """Wind von vorn faucht am stärksten, von hinten rund 6 dB leiser. wind_rad = Richtung, WOHIN er weht (wie im Wettermodell). -> Faktor auf Ohrwind_*"""
    return .75 - .25 * math.cos(kopf_rad - wind_rad)


def tabelle():
    z = []
    for n in PROFILE:
        w = lage(n); u, b, R = w['wind'], w['boe'], w['regen']; p = profil(n); kw = dict(regen=R, ton=w if 'ton_wind' in w else None, wind_soll=u)
        P = zielpegel(p, u, **kw); laut = sorted(((L + 20 * math.log10(g), k) for k, (L, g) in P.items() if g > .05 and not k.startswith(('Kiefer_', 'Regen_Zelt'))), reverse=True)[:4]; z.append((n, u, b, R, *(S - deckel(S) for S in (summe(P), summe(zielpegel(p, b, seewind=u, **kw)))), [f'{k} {v:.0f}' for v, k in laut], p['text']))
    return z


if __name__ == '__main__':
    import argparse
    sys.stdout.reconfigure(encoding='utf-8'); o = argparse.ArgumentParser(description='Prüftabelle der Klangprofile'); o.add_argument('--klaenge'); o = o.parse_args(); assert set(LAGEN) == set(PROFILE), set(LAGEN) ^ set(PROFILE)
    for n, u, b, R, L, Lb, k, t in tabelle(): print(f'{n:17s} Wind {u:4.1f} Böe {b:4.1f} Regen {R:4.1f} | Mittel {L:6.1f} LUFS, Böe {Lb:6.1f} | {", ".join(k)}')
    if o.klaenge:
        klaenge_ordner(o.klaenge); V = dateien(); namen = {q for n in PROFILE for q in zielpegel(profil(n), 12, regen=5)}; fehlt = sorted(q for q in namen if SCHICHTDATEI.get(q, q) not in V); print('Schichten ohne Datei:', fehlt or 'keine')
    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent)); import wettermodell          # Probelauf: 30 Minuten Ereignisse mit den Böen des Wettermodells
    for n in ('klar', 'windig', 'sturm', 'gewittersturm', 'nach_regen'):
        w = lage(n); e = Ereignisse(3); z = {}; l = dict(wind_mittel=w['wind'], sigma=(w['boe'] - w['wind']) / 3, wind_richtung=250)
        for i in range(18000):
            for k, s, d in e.schritt(profil(n), wettermodell.boen(3, i * .1, l)['wind_jetzt'], w['wind'], w['regen'], .1, 0, w['ton_muecken']): z[k] = z.get(k, 0) + 1
        print(f'30 Minuten {n}:', dict(sorted(z.items())))
