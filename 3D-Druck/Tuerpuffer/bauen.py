#!/usr/bin/env python3
"""Baut alles für den Türpuffer aus tuerpuffer.scad (einzige Maßquelle):

  ausgabe/massblatt.svg / .png        Maßblatt mit Buchstaben A … P und aktuellen Werten
  ausgabe/tuerpuffer.stl              Modell in Einbaulage
  ausgabe/tuerpuffer_drucklage.stl    Modell gedreht für den Druck (Vorderseite aufs Bett)
  ausgabe/vorschau_oben.png           3D-Ansicht von schräg oben
  ausgabe/vorschau_unten.png          3D-Ansicht von schräg unten (Stifte sichtbar)

Aufruf:  python3 bauen.py
Benötigt: openscad, xvfb-run, Node mit Playwright (nur für das PNG des Maßblatts).
"""
import re
import subprocess
import sys
from pathlib import Path

HIER = Path(__file__).resolve().parent
SCAD = HIER / "tuerpuffer.scad"
AUS = HIER / "ausgabe"


# ---------------------------------------------------------------- Parameter
def lese_parameter():
    p = {}
    for zeile in SCAD.read_text(encoding="utf-8").splitlines():
        m = re.match(r"^\s*([A-Za-z_]\w*)\s*=\s*([-\d.]+|true|false)\s*;", zeile)
        if m:
            w = m.group(2)
            p[m.group(1)] = w == "true" if w in ("true", "false") else float(w)
    return p


def de(x):
    return f"{x:.2f}".rstrip("0").rstrip(".").replace(".", ",")


# ---------------------------------------------------------------- SVG-Helfer
class Svg:
    def __init__(self, b, h):
        self.b, self.h, self.t = b, h, []

    def add(self, s):
        self.t.append(s)

    def linie(self, x1, y1, x2, y2, farbe="#222", breite=2, strich=None):
        d = f' stroke-dasharray="{strich}"' if strich else ""
        self.add(f'<line x1="{x1:.1f}" y1="{y1:.1f}" x2="{x2:.1f}" y2="{y2:.1f}" '
                 f'stroke="{farbe}" stroke-width="{breite}"{d}/>')

    def poly(self, pts, fuell="#d9dde3", rand="#222", breite=2.5, strich=None):
        d = f' stroke-dasharray="{strich}"' if strich else ""
        s = " ".join(f"{x:.1f},{y:.1f}" for x, y in pts)
        self.add(f'<polygon points="{s}" fill="{fuell}" stroke="{rand}" stroke-width="{breite}"{d}/>')

    def rechteck(self, x, y, b, h, **k):
        self.poly([(x, y), (x + b, y), (x + b, y + h), (x, y + h)], **k)

    def kreis(self, x, y, r, fuell="none", rand="#222", breite=2, strich=None):
        d = f' stroke-dasharray="{strich}"' if strich else ""
        self.add(f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r:.1f}" fill="{fuell}" '
                 f'stroke="{rand}" stroke-width="{breite}"{d}/>')

    def text(self, x, y, s, groesse=26, farbe="#222", fett=False, anker="middle"):
        w = ' font-weight="bold"' if fett else ""
        self.add(f'<text x="{x:.1f}" y="{y:.1f}" font-size="{groesse}" fill="{farbe}" '
                 f'text-anchor="{anker}" dominant-baseline="middle"{w}>{s}</text>')

    def marke(self, x, y, buchstabe, wert, links=False):
        """Roter Buchstabe im Kreis + Wert daneben (rechts oder links)."""
        if wert is not None:
            bw = 14 * len(wert) + 14
            bx = x - 23 - bw if links else x + 23
            self.add(f'<rect x="{bx:.1f}" y="{y - 16:.1f}" width="{bw:.1f}" '
                     f'height="32" rx="6" fill="#fff" fill-opacity="0.9"/>')
            self.text(x - 28 if links else x + 28, y + 1, wert, 24, "#1546a0", True,
                      "end" if links else "start")
        self.kreis(x, y, 19, fuell="#c62828", rand="#c62828")
        self.text(x, y + 1, buchstabe, 24, "#fff", True)

    def mass(self, x1, y1, x2, y2, abstand, buchstabe, wert, seite=1, links=False):
        """Maßlinie zwischen zwei Punkten, um 'abstand' px seitlich versetzt."""
        import math
        dx, dy = x2 - x1, y2 - y1
        lang = math.hypot(dx, dy) or 1
        nx, ny = -dy / lang * abstand, dx / lang * abstand
        a1, a2 = (x1 + nx, y1 + ny), (x2 + nx, y2 + ny)
        blau = "#1546a0"
        # Hilfslinien
        for (px, py), (qx, qy) in (((x1, y1), a1), ((x2, y2), a2)):
            ex, ey = (qx - px), (qy - py)
            l = math.hypot(ex, ey) or 1
            self.linie(px + ex / l * 4, py + ey / l * 4, qx + ex / l * 8, qy + ey / l * 8, blau, 1.3)
        self.linie(*a1, *a2, blau, 2)
        # Pfeile
        ux, uy = dx / lang, dy / lang
        for (px, py), r in ((a1, 1), (a2, -1)):
            p1 = (px + r * ux * 14 - uy * 5, py + r * uy * 14 + ux * 5)
            p2 = (px + r * ux * 14 + uy * 5, py + r * uy * 14 - ux * 5)
            self.poly([(px, py), p1, p2], fuell=blau, rand=blau, breite=1)
        mx, my = (a1[0] + a2[0]) / 2, (a1[1] + a2[1]) / 2
        self.marke(mx + nx / abstand * 24 * seite if abstand else mx,
                   my + ny / abstand * 24 * seite if abstand else my, buchstabe, wert, links)

    def svg(self):
        kopf = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{self.b}" height="{self.h}" '
                f'viewBox="0 0 {self.b} {self.h}" font-family="DejaVu Sans, Arial, sans-serif">'
                f'<rect width="100%" height="100%" fill="#ffffff"/>')
        return kopf + "".join(self.t) + "</svg>"


# ---------------------------------------------------------------- Maßblatt
def massblatt(p):
    A, B, C = p["A_gehaeuse_breite"], p["B_gehaeuse_tiefe"], p["C_gehaeuse_hoehe"]
    D, E, F = p["D_laschen_breite"], p["E_laschen_tiefe"], p["F_laschen_hoehe"]
    G, P, H = p["G_laschen_hoehe_aussen"], p["P_fase_breite"], p["H_laschen_abstand_vorne"]
    Ja, Q, K, L = p["J_loch_aussen"], p["Q_loch_innen"], p["K_loch_durchmesser"], p["L_loch_tiefe"]
    Mv, R, N = p["M_loch_vorne_kante"], p["R_loch_hinten_kante"], p["N_loch_versatz_x"]
    J = (Ja + Q) / 2 if Q > 0 else Ja - K          # Mittenabstand (wie in der .scad)
    M = (Mv + R) / 2 if R > 0 else Mv + K / 2      # Lochmitte von vorne
    ueber, spiel, luft = p["stift_uebermass"], p["stift_spiel"], p["stift_luft_unten"]

    W, HH = 1600, 2560
    g = Svg(W, HH)
    g.text(W / 2, 50, "Türpuffer ohne Stößel – Maßblatt (alle Maße in mm)", 40, fett=True)
    g.text(W / 2, 98, "Rote Buchstaben mit dem Messschieber messen und so zurückmelden: "
           "A=…, B=…, C=…", 25, "#444")

    s = min(560 / max(D, 1), 520 / max(B, 1), 14)  # px pro mm

    # ---------- 1) Draufsicht
    g.text(400, 160, "1) Draufsicht (von oben, vorne = unten)", 30, fett=True, anker="middle")
    cx, fy = 520, 250 + B * s                # Mitte X, Vorderkante Y
    X = lambda x: cx + x * s
    Y = lambda y: fy - y * s
    g.rechteck(X(-D / 2), Y(H + E), D * s, E * s, fuell="#e8ebef")
    # Schräge der Laschen als Linie
    for sg in (-1, 1):
        xf = sg * (D / 2 - P)
        g.linie(X(xf), Y(H), X(xf), Y(H + E), "#555", 1.5)
    g.rechteck(X(-A / 2), Y(B), A * s, B * s, fuell="#cfd5dd")
    for sg in (-1, 1):
        g.kreis(X(N + sg * J / 2), Y(M), K / 2 * s, rand="#c62828", breite=2.5, strich="6,4")
        g.linie(X(N + sg * J / 2) - 12, Y(M), X(N + sg * J / 2) + 12, Y(M), "#c62828", 1)
        g.linie(X(N + sg * J / 2), Y(M) - 12, X(N + sg * J / 2), Y(M) + 12, "#c62828", 1)
    g.text(X(0), Y(B / 2), "Block", 24, "#555")
    g.text(X(0), fy - 20, "▼ vorne (glatt)", 20, "#555")
    g.mass(X(-A / 2), Y(B), X(A / 2), Y(B), -40, "A", de(A))
    g.mass(X(-A / 2), Y(B), X(-A / 2), Y(0), (D - A) / 2 * s + 200, "B", de(B), -1)
    g.mass(X(-D / 2), Y(0), X(D / 2), Y(0), 170, "D", de(D))
    g.mass(X(D / 2), Y(H), X(D / 2), Y(H + E), 40, "E", de(E))
    g.mass(X(N - J / 2 - K / 2), Y(0), X(N + J / 2 + K / 2), Y(0), 110, "J", de(Ja))
    if Q > 0:
        g.mass(X(N - J / 2 + K / 2), Y(M), X(N + J / 2 - K / 2), Y(M), M * s + 55, "Q", de(Q))
    g.mass(X(N - J / 2), Y(M - K / 2), X(N - J / 2), Y(0), (D / 2 - J / 2 + N) * s + 45, "M", de(Mv), 1, True)
    if R > 0:
        g.mass(X(N - J / 2), Y(M + K / 2), X(N - J / 2), Y(0), (D / 2 - J / 2 + N) * s + 120, "R", de(R), 1, True)
    g.text(X(0) + 60, fy + 232, f"berechnet: Mitte–Mitte {de(J)} mm · Lochmitte {de(M)} mm hinter Vorderkante",
           21, "#1546a0", True)
    if H > 0:
        g.mass(X(D / 2), Y(0), X(D / 2), Y(H), -40, "H", de(H))

    # ---------- 2) Vorderansicht
    oy0 = 160
    g.text(1170, oy0, "2) Vorderansicht (von vorne)", 30, fett=True)
    cx2, by = 1170, oy0 + 90 + C * s + 40     # Brettlinie
    X2 = lambda x: cx2 + x * s
    Z2 = lambda z: by - z * s
    # Brett
    g.rechteck(X2(-D / 2 - 6), Z2(0), (D + 12) * s, (L + 6) * s, fuell="#f3e7d3", rand="#b08a55", breite=1.5)
    for sg in (-1, 1):
        lx = X2(N + sg * J / 2)
        g.rechteck(lx - K / 2 * s, Z2(0), K * s, L * s, fuell="#fff", rand="#b08a55", breite=1.5, strich="5,3")
    for sg in (-1, 1):
        prof = [(0, 0), (D / 2, 0), (D / 2, G), (D / 2 - P, F), (0, F)]
        g.poly([(X2(sg * x), Z2(z)) for x, z in prof], fuell="#e8ebef")
    g.rechteck(X2(-A / 2), Z2(C), A * s, C * s, fuell="#cfd5dd")
    # Stifte
    lst = L - luft
    for sg in (-1, 1):
        lx = X2(N + sg * J / 2)
        ra, rk = (K + ueber) / 2 * s, (K - spiel) / 2 * s
        g.poly([(lx - rk, Z2(0)), (lx + rk, Z2(0)), (lx + ra, Z2(-lst + 1)), (lx + rk - 2, Z2(-lst)),
                (lx - rk + 2, Z2(-lst)), (lx - ra, Z2(-lst + 1))], fuell="#9fb7d9", rand="#1546a0", breite=1.5)
    g.text(X2(0), Z2(0) + (L + 6) * s + 24, "Brett mit den vorhandenen Schraubenlöchern", 20, "#8a6a3a")
    g.mass(X2(-A / 2), Z2(C), X2(-A / 2), Z2(0), (D - A) / 2 * s + 160, "C", de(C), 1, True)
    g.mass(X2(D / 2 - P), Z2(F), X2(D / 2 - P), Z2(0), -(P * s + 40), "F", de(F), 1)
    g.mass(X2(-D / 2), Z2(G), X2(-D / 2), Z2(0), 40, "G", de(G), 1, True)
    g.mass(X2(-D / 2), Z2(F), X2(-D / 2 + P), Z2(F), -45, "P", de(P))
    lx = X2(N + J / 2)
    g.mass(lx + K / 2 * s, Z2(0), lx + K / 2 * s, Z2(-L), -50 - (D / 2 - J / 2 - K / 2) * s, "L", de(L), 1)
    lx = X2(N - J / 2)
    g.mass(lx - K / 2 * s, Z2(-L), lx + K / 2 * s, Z2(-L), 40, "K", de(K))

    # ---------- 3) Stift-Detail
    dy0 = max(fy + 290, by + (L + 6) * s + 90)
    g.text(400, dy0, "3) Dübelstift (wird automatisch berechnet)", 30, fett=True)
    sd = min(26, 380 / max(lst, 1))
    sx, sy = 260, dy0 + 50
    ra, rk = (K + ueber) / 2, (K - spiel) / 2
    n_r = max(1, int((lst - p["stift_spitze"] - p["stift_schaft_glatt"]) // p["stift_ring_hoehe"]))
    # Profil (von oben = Lasche nach unten = Spitze), Sägezahn
    rechts = [(rk, 0)]
    zz = lst - p["stift_spitze"]
    stufen = []
    for i in range(n_r):
        z_unten = zz - i * p["stift_ring_hoehe"]           # Abstand von Lasche, unteres Ende Zahn
        z_oben = z_unten - p["stift_ring_hoehe"]
        stufen.append((z_oben, z_unten))
    for z_oben, z_unten in reversed(stufen):
        rechts += [(rk, z_oben), (ra, z_oben + 0.15), (rk, z_unten)]
    rechts += [(rk, lst - p["stift_spitze"]), (rk - 0.35, lst)]
    pts = [(sx + r * sd, sy + z * sd) for r, z in rechts]
    pts += [(sx - r * sd, sy + z * sd) for r, z in reversed(rechts)]
    g.rechteck(sx - 4.5 * sd, sy - 1.2 * sd, 9 * sd, 1.2 * sd, fuell="#e8ebef")
    g.poly(pts, fuell="#9fb7d9", rand="#1546a0", breite=2)
    g.text(sx, sy - 0.6 * sd, "Lasche", 20, "#555")
    tx = sx + 3.2 * sd + 30
    zeilen = [
        f"Kanten-Außenmaß = K + {de(ueber)} = {de(K + ueber)} mm (klemmt)",
        f"Kern = K − {de(spiel)} = {de(K - spiel)} mm",
        f"Länge = L − {de(luft)} = {de(lst)} mm",
        f"{int(p['stift_kanten'])}-kantig, {n_r} Widerhaken-Ringe",
        "Spitze angeschrägt zum Einführen",
    ]
    for i, z in enumerate(zeilen):
        g.text(tx, sy + 20 + i * 38, z, 23, "#222", anker="start")

    # ---------- 4) Messtabelle
    ty = max(sy + lst * sd + 80, sy + 5 * 38 + 80)
    g.text(W / 2, ty, "4) Messliste – so misst du jeden Wert", 30, fett=True)
    zeilen = [
        ("A", "Breite Block", "Block links bis rechts (nicht die Laschen)", A),
        ("B", "Tiefe Block", "Vorderseite (ohne Stößel!) bis Hinterkante", B),
        ("C", "Höhe Block", "Brett bis Oberkante Block", C),
        ("D", "Breite Laschen", "Außenkante linke bis Außenkante rechte Lasche", D),
        ("E", "Tiefe Lasche", "Lasche vorne bis hinten", E),
        ("F", "Höhe Lasche", "Brett bis Oberseite Lasche (flacher Teil neben dem Block)", F),
        ("G", "Höhe Lasche außen", "Brett bis Oberkante ganz außen (unter der Schräge)", G),
        ("P", "Länge Schräge", "Waagerecht: wo die Schräge beginnt bis Laschenende", P),
        ("H", "Laschen-Versatz", "Block-Vorderkante bis Laschen-Vorderkante (bündig = 0)", H),
        ("J", "Löcher außen", "Brett: Außenkante linkes Loch bis Außenkante rechtes Loch", Ja),
        ("Q", "Löcher innen", "Brett: Innenkante bis Innenkante (die zwei nahen Kanten) *", Q),
        ("K", "Loch-Ø", "Lochdurchmesser im Brett (Innenmessschenkel)", K),
        ("L", "Lochtiefe", "Tiefenmaß des Messschiebers ins Loch stecken", L),
        ("M", "Loch vorne", "Original-Teil: Block-Vorderkante bis VORDERE Kante Laschenloch", Mv),
        ("R", "Loch hinten", "Original-Teil: Block-Vorderkante bis HINTERE Kante Laschenloch *", R),
    ]
    zy = ty + 45
    g.add(f'<rect x="60" y="{zy - 24}" width="{W - 120}" height="42" fill="#1546a0"/>')
    for x, t in ((95, "Bu."), (160, "Was"), (440, "Wie messen"), (1290, "jetzt"), (1420, "dein Wert")):
        g.text(x, zy - 2, t, 22, "#fff", True, "start" if x > 100 else "middle")
    for i, (bu, was, wie, wert) in enumerate(zeilen):
        y = zy + 44 + i * 46
        if i % 2 == 0:
            g.add(f'<rect x="60" y="{y - 23}" width="{W - 120}" height="46" fill="#f1f4f9"/>')
        g.kreis(95, y, 16, fuell="#c62828", rand="#c62828")
        g.text(95, y + 1, bu, 21, "#fff", True)
        g.text(160, y, was, 22, "#222", True, "start")
        g.text(440, y, wie, 21, "#333", anker="start")
        g.text(1290, y, de(wert), 22, "#1546a0", True, "start")
        g.linie(1420, y + 12, 1530, y + 12, "#999", 1.5)
    fy2 = zy + 44 + len(zeilen) * 46 + 20
    hinweise = [
        "* Mitte–Mitte rechnet das Programm selbst: (J + Q) / 2. Q und R sind optional, machen es aber genauer:",
        "   ohne Q gilt J − K, ohne R gilt M + K/2. Mit beiden Kanten ist der Lochdurchmesser für die Lage egal.",
        "M und R am ausgebauten Original messen (Schraubenlöcher der Laschen = Lage der Löcher im Brett).",
        f"N (seitlicher Versatz Loch zu Blockmitte) ist auf {de(N)} gesetzt – nur melden, wenn der Block nicht mittig sitzt.",
        "Druck: liegend auf der glatten Vorderseite (Datei tuerpuffer_drucklage.stl) – so werden die Stifte bruchfest.",
    ]
    for i, h in enumerate(hinweise):
        g.text(70, fy2 + i * 36, h, 21, "#444", anker="start")
    g.h = int(fy2 + len(hinweise) * 36 + 30)
    return g.svg().replace(f'height="{HH}"', f'height="{g.h}"').replace(f"0 0 {W} {HH}", f"0 0 {W} {g.h}")


# ---------------------------------------------------------------- Ablauf
def lauf(befehl):
    r = subprocess.run(befehl, capture_output=True, text=True, timeout=55)
    aus = (r.stdout + r.stderr)
    if r.returncode != 0 or "ERROR" in aus or "WARNING" in aus:
        print(aus)
        if r.returncode != 0 or "ERROR" in aus:
            sys.exit(f"Fehlgeschlagen: {' '.join(befehl)}")


def main():
    AUS.mkdir(exist_ok=True)
    p = lese_parameter()
    svg = massblatt(p)
    (AUS / "massblatt.svg").write_text(svg, encoding="utf-8")
    hoehe = int(re.search(r'height="(\d+)"', svg).group(1))
    js = f"""
const {{ chromium }} = require('playwright');
(async () => {{
  const b = await chromium.launch();
  const pg = await b.newPage({{ viewport: {{ width: 1600, height: {hoehe} }}, deviceScaleFactor: 1 }});
  const svg = require('fs').readFileSync('{AUS / "massblatt.svg"}', 'utf8');
  await pg.setContent('<html><body style="margin:0">' + svg + '</body></html>');
  await pg.screenshot({{ path: '{AUS / "massblatt.png"}', animations: 'disabled', caret: 'initial' }});
  await b.close();
}})();"""
    lauf(["node", "-e", js])

    lauf(["openscad", "-o", str(AUS / "tuerpuffer.stl"), str(SCAD)])
    lauf(["openscad", "-o", str(AUS / "tuerpuffer_drucklage.stl"), "-D", "druck_lage=true", str(SCAD)])
    bild = ["xvfb-run", "-a", "openscad", "--imgsize=1400,1000", "--colorscheme=Tomorrow",
            "--projection=p", "--autocenter", "--viewall"]
    lauf(bild + ["--camera=0,0,0,55,0,25,0", "-o", str(AUS / "vorschau_oben.png"), str(SCAD)])
    lauf(bild + ["--camera=0,0,0,125,0,205,0", "-o", str(AUS / "vorschau_unten.png"), str(SCAD)])
    print("Fertig:", ", ".join(sorted(f.name for f in AUS.iterdir())))


if __name__ == "__main__":
    main()
