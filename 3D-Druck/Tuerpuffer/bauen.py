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

    def marke(self, x, y, buchstabe, wert, links=False, grau=False):
        """Roter Buchstabe im Kreis + Wert daneben (rechts oder links)."""
        if wert is not None:
            bw = 14 * len(wert) + 14
            bx = x - 23 - bw if links else x + 23
            self.add(f'<rect x="{bx:.1f}" y="{y - 16:.1f}" width="{bw:.1f}" '
                     f'height="32" rx="6" fill="#fff" fill-opacity="0.9"/>')
            self.text(x - 28 if links else x + 28, y + 1, wert, 24, "#1546a0", True,
                      "end" if links else "start")
        rot = "#5f6b7a" if grau else "#c62828"
        self.kreis(x, y, 19, fuell=rot, rand=rot)
        self.text(x, y + 1, buchstabe, 24, "#fff", True)

    def mass(self, x1, y1, x2, y2, abstand, buchstabe, wert, seite=1, links=False, grau=False):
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
                   my + ny / abstand * 24 * seite if abstand else my, buchstabe, wert, links, grau)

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
    V = p.get("V_kontrolle_mitte", 0)               # nur Kontrolle (Augenmaß), nicht verwendet
    J = (Ja + Q) / 2 if Q > 0 else Ja - K           # Mittenabstand (wie in der .scad)
    if Mv > 0 and R > 0:                           # Lochmitte von vorne (wie in der .scad)
        M = (Mv + R) / 2
    elif R > 0:
        M = R - K / 2
    else:
        M = Mv + K / 2
    ueber, spiel, luft = p["stift_uebermass"], p["stift_spiel"], p["stift_luft_unten"]

    W, HH = 1600, 2560
    g = Svg(W, HH)
    g.text(W / 2, 50, "Türpuffer ohne Stößel – Technische Zeichnung (Maße in mm)", 40, fett=True)
    g.text(W / 2, 98, "Rot = mit dem Messschieber gemessen · Grau = daraus berechnet", 25, "#444")

    s = min(560 / max(D, 1), 520 / max(B, 1), 14)  # px pro mm

    # ---------- 1) Draufsicht
    g.text(400, 160, "1) Draufsicht (von oben, vorne = unten)", 30, fett=True, anker="middle")
    cx, fy = 520, 250 + B * s                # Mitte X, Vorderkante Y
    X = lambda x: cx + x * s
    Y = lambda y: fy - y * s
    g.rechteck(X(-D / 2), Y(H + E), D * s, E * s, fuell="#e8ebef")
    # Schräge der Laschen als Linie
    for sg in (-1, 1) if P > 0 else ():
        xf = sg * (D / 2 - P)
        g.linie(X(xf), Y(H), X(xf), Y(H + E), "#555", 1.5)
    g.rechteck(X(-A / 2), Y(B), A * s, B * s, fuell="#cfd5dd")
    # Hohlraum (gestrichelt), hinten mit 45°-Dach
    hohl = p.get("hohl", False)
    if hohl:
        hx = A / 2 - p["wand_seite"]
        hz0, hz1 = p["wand_unten"], C - p["wand_oben"]
        hy0, hy1 = p["wand_vorne"], B - p["wand_hinten"]
        ht = min(hx, (hz1 - hz0) / 2)
        hohl = hx > 1 and hz1 - hz0 > 1 and hy1 - hy0 > ht + 1
    if hohl:
        g.poly([(X(-hx), Y(hy0)), (X(hx), Y(hy0)), (X(hx), Y(hy1 - ht)), (X(hx - ht), Y(hy1)),
                (X(-hx + ht), Y(hy1)), (X(-hx), Y(hy1 - ht))], fuell="#ffffff", rand="#5f6b7a",
               breite=1.8, strich="7,5")
    for sg in (-1, 1):
        g.kreis(X(N + sg * J / 2), Y(M), K / 2 * s, rand="#c62828", breite=2.5, strich="6,4")
        g.linie(X(N + sg * J / 2) - 12, Y(M), X(N + sg * J / 2) + 12, Y(M), "#c62828", 1)
        g.linie(X(N + sg * J / 2), Y(M) - 12, X(N + sg * J / 2), Y(M) + 12, "#c62828", 1)
    g.text(X(0), Y(B / 2), "Block" if not p.get("hohl") else "Hohlraum", 22, "#555")
    g.text(X(0), fy - 20, "▼ vorne (glatt)", 20, "#555")
    g.mass(X(-A / 2), Y(B), X(A / 2), Y(B), -40, "A", de(A))
    g.mass(X(-A / 2), Y(B), X(-A / 2), Y(0), (D - A) / 2 * s + 200, "B", de(B), -1)
    g.mass(X(-D / 2), Y(0), X(D / 2), Y(0), 170, "D", de(D))
    g.mass(X(-D / 2), Y(H + E), X(-D / 2), Y(H), 40, "E", de(E), 1, True)
    g.mass(X(N - J / 2 - K / 2), Y(0), X(N + J / 2 + K / 2), Y(0), 110, "J", de(Ja))
    if Q > 0:
        g.mass(X(N - J / 2 + K / 2), Y(M), X(N + J / 2 - K / 2), Y(M), M * s + 55, "Q", de(Q))
    else:   # Mitte–Mitte (berechnet) an derselben Stelle wie sonst Q
        g.mass(X(N - J / 2), Y(M), X(N + J / 2), Y(M), M * s + 55, "S", de(J), grau=True)
    # vorne–hinten: links vom linken Stift
    # vorne–hinten: rechts vom rechten Stift
    xr, lx0 = X(N + J / 2), (D / 2 - J / 2 - N) * s
    if Mv > 0:
        g.mass(xr, Y(M - K / 2), xr, Y(0), -(lx0 + 40), "M", de(Mv))
    else:
        g.mass(xr, Y(M), xr, Y(0), -(lx0 + 40), "T", de(M), grau=True)
    if R > 0:
        g.mass(xr, Y(M + K / 2), xr, Y(0), -(lx0 + 135), "R", de(R))
    g.text(X(0) + 60, fy + 232, f"Stiftmitte zu Stiftmitte {de(J)} mm · Stiftmitte {de(M)} mm hinter der Vorderkante",
           21, "#1546a0", True)
    if V > 0:
        g.text(X(0) + 60, fy + 262, f"Kontrolle nach Augenmaß: Mitte–Mitte {de(V)} mm (nicht verwendet)", 19, "#5f6b7a")
    if H > 0:
        g.mass(X(D / 2), Y(0), X(D / 2), Y(H), -40, "H", de(H))

    # ---------- 2) Vorderansicht
    oy0 = fy + 300
    g.text(W / 2, oy0, "2) Vorderansicht (von vorne)", 30, fett=True)
    cx2, by = W / 2, oy0 + 50 + C * s + 40     # Brettlinie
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
    if hohl:
        g.rechteck(X2(-hx), Z2(hz1), 2 * hx * s, (hz1 - hz0) * s, fuell="#ffffff", rand="#5f6b7a",
                   breite=1.8, strich="7,5")
    # Stifte
    lst = L - luft
    for sg in (-1, 1):
        lx = X2(N + sg * J / 2)
        ra, rk = (K + ueber) / 2 * s, (K - spiel) / 2 * s
        g.poly([(lx - rk, Z2(0)), (lx + rk, Z2(0)), (lx + ra, Z2(-lst + 1)), (lx + rk - 2, Z2(-lst)),
                (lx - rk + 2, Z2(-lst)), (lx - ra, Z2(-lst + 1))], fuell="#9fb7d9", rand="#1546a0", breite=1.5)
    g.text(X2(0), Z2(0) + (L + 6) * s + 24, "Brett mit den vorhandenen Löchern", 20, "#8a6a3a")
    g.mass(X2(-A / 2), Z2(C), X2(-A / 2), Z2(0), (D - A) / 2 * s + 160, "C", de(C), 1, True)
    g.mass(X2(D / 2 - P), Z2(F), X2(D / 2 - P), Z2(0), -(P * s + 40), "F", de(F), 1)
    if P > 0:
        g.mass(X2(-D / 2), Z2(G), X2(-D / 2), Z2(0), 40, "G", de(G), 1, True)
        g.mass(X2(-D / 2), Z2(F), X2(-D / 2 + P), Z2(F), -45, "P", de(P))
    lx = X2(N + J / 2)
    g.mass(lx + K / 2 * s, Z2(0), lx + K / 2 * s, Z2(-L), -50 - (D / 2 - J / 2 - K / 2) * s, "L", de(L), 1)
    lx = X2(N - J / 2)
    g.mass(lx - K / 2 * s, Z2(-L), lx + K / 2 * s, Z2(-L), 40, "K", de(K))

    # ---------- 3) Stift-Detail
    dy0 = 160
    g.text(1270, dy0, "3) Dübelstift (berechnet)", 30, fett=True)
    sd = min(26, 300 / max(lst, 1))
    sx, sy = 1250, dy0 + 70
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
    tx, ty0 = 1040, sy + lst * sd + 50
    zeilen = [
        f"Kanten außen = K + {de(ueber)} = {de(K + ueber)} mm",
        f"Kern = K − {de(spiel)} = {de(K - spiel)} mm",
        f"Länge = L − {de(luft)} = {de(lst)} mm",
        f"{int(p['stift_kanten'])}-kantig, {n_r} Widerhaken-Ringe",
        "Spitze angeschrägt zum Einführen",
    ]
    for i, z in enumerate(zeilen):
        g.text(tx, ty0 + i * 36, z, 23, "#222", anker="start")

    # ---------- 4) Maßliste
    ty = by + (L + 6) * s + 100
    g.text(W / 2, ty, "4) Maßliste", 30, fett=True)
    GM, BR = "gemessen", "berechnet"
    zeilen = [
        ("A", "Breite Block", "Block links bis rechts (ohne Laschen)", de(A), GM),
        ("B", "Tiefe Block", "Glatte Vorderseite bis Hinterkante", de(B), GM),
        ("C", "Höhe Block", "Brett bis Oberkante Block", de(C), GM),
        ("D", "Breite Laschen", "Außenkante linke bis Außenkante rechte Lasche", de(D), GM),
        ("E", "Tiefe Lasche", "Lasche vorne bis hinten", de(E), GM),
        ("F", "Höhe Lasche", "Brett bis Oberseite Lasche", de(F), GM),
    ]
    if P > 0:
        zeilen += [("G", "Höhe Lasche außen", "Brett bis Oberkante ganz außen", de(G), GM),
                   ("P", "Länge Schräge", "Beginn der Schräge bis Laschenende", de(P), GM)]
    zeilen += [("H", "Laschen-Versatz", "Block-Vorderkante bis Laschen-Vorderkante",
                de(H) if H > 0 else "0 (bündig)", GM if H > 0 else "Vorgabe")]
    zeilen += [("J", "Löcher außen", "Außenkante linkes bis Außenkante rechtes Loch (Hauptmaß)", de(Ja), GM)]
    if Q > 0:
        zeilen += [("Q", "Löcher innen", "Innenkante bis Innenkante", de(Q), GM)]
    zeilen += [("K", "Loch-Ø", "Lochdurchmesser im Brett", de(K), GM),
               ("L", "Lochtiefe", "Tiefe der Löcher im Brett", de(L), GM)]
    if Mv > 0:
        zeilen += [("M", "Loch vorne", "Vorderkante bis vordere Kante Stift/Loch", de(Mv), GM)]
    if R > 0:
        zeilen += [("R", "Loch hinten", "Vorderkante bis hintere Kante Stift/Loch", de(R), GM)]
    zeilen += [
        ("S", "Mitte–Mitte", "(J + Q) / 2" if Q > 0 else f"J − K = {de(Ja)} − {de(K)}", de(J), BR),
    ] + ([("V", "Kontrolle Mitte–Mitte", f"nach Augenmaß, nur Vergleich (Abweichung {de(V - J)})",
            de(V), "Kontrolle")] if V > 0 else []) + [
        ("T", "Stiftmitte v. vorne", ("(M + R) / 2" if Mv > 0 and R > 0 else
                                      f"R − K/2 = {de(R)} − {de(K / 2)}" if R > 0 else "M + K/2"), de(M), BR),
        ("Ø", "Stift außen / Kern", f"K + {de(ueber)} / K − {de(spiel)} (klemmt im Holz)",
         f"{de(K + ueber)} / {de(K - spiel)}", BR),
        ("↓", "Stiftlänge", f"L − {de(luft)} (Luft am Lochgrund)", de(lst), BR),
    ]
    zy = ty + 45
    g.add(f'<rect x="60" y="{zy - 24}" width="{W - 120}" height="42" fill="#1546a0"/>')
    for x, t in ((95, "Bu."), (160, "Was"), (470, "Bedeutung / Rechnung"), (1170, "Maß (mm)"), (1380, "Quelle")):
        g.text(x, zy - 2, t, 22, "#fff", True, "start" if x > 100 else "middle")
    for i, (bu, was, wie, wert, quelle) in enumerate(zeilen):
        y = zy + 44 + i * 46
        if i % 2 == 0:
            g.add(f'<rect x="60" y="{y - 23}" width="{W - 120}" height="46" fill="#f1f4f9"/>')
        farbe = "#c62828" if quelle == GM else "#5f6b7a"
        g.kreis(95, y, 16, fuell=farbe, rand=farbe)
        g.text(95, y + 1, bu, 21, "#fff", True)
        g.text(160, y, was, 22, "#222", True, "start")
        g.text(470, y, wie, 21, "#333", anker="start")
        g.text(1170, y, wert, 23, "#1546a0", True, "start")
        g.text(1380, y, quelle, 21, farbe, quelle == GM, "start")
    fy2 = zy + 44 + len(zeilen) * 46 + 20
    hinweise = [
        "Stifte: 8-kantig mit Widerhaken-Ringen, Spitze angeschrägt. Zu fest/zu locker: stift_uebermass in der .scad ändern.",
    ]
    if hohl:
        hinweise += [
            f"Hohlraum (gestrichelt): Wände {de(p['wand_seite'])} mm, Vorderseite {de(p['wand_vorne'])} mm massiv; "
            "Stifte und Laschen massiv. Hinten 45°-Dach (ohne Stützen druckbar).",
        ]
    hinweise += [
        "PrusaSlicer: liegend auf der Vorderseite (tuerpuffer_drucklage.stl), FÜLLUNG 100 %, "
        "Stützen „nur auf dem Druckbett“.",
        "Material: PETG. Gespart wird allein durch den Hohlraum – alles Gedruckte ist massiv.",
    ]
    for i, h in enumerate(hinweise):
        g.text(70, fy2 + i * 36, h, 21, "#444", anker="start")
    g.h = int(fy2 + len(hinweise) * 36 + 30)
    return g.svg().replace(f'height="{HH}"', f'height="{g.h}"').replace(f"0 0 {W} {HH}", f"0 0 {W} {g.h}")


def volumen(stl, hohl=True):
    """Volumen in cm³ aus einer ASCII-STL; hohl=False rendert vorher die massive Variante."""
    if not hohl:
        stl = AUS / "_massiv.stl"
        lauf(["openscad", "-o", str(stl), "-D", "hohl=false", str(SCAD)])
    v = [tuple(map(float, m)) for m in
         re.findall(r"vertex\s+(\S+)\s+(\S+)\s+(\S+)", Path(stl).read_text())]
    t = 0.0
    for i in range(0, len(v), 3):
        a, b, c = v[i:i + 3]
        t += (a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0])
              + a[2] * (b[0] * c[1] - b[1] * c[0])) / 6
    if not hohl:
        stl.unlink()
    return abs(t) / 1000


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
    lauf(bild + ["--render", "--camera=0,0,0,50,0,40,0", "-D", "schnitt=true", "-o", str(AUS / "vorschau_schnitt.png"), str(SCAD)])
    voll, hohl = volumen(AUS / "tuerpuffer.stl", hohl=False), volumen(AUS / "tuerpuffer.stl")
    print(f"Volumen: {hohl:.2f} cm³ ≈ {hohl * 1.27:.1f} g PETG bei 100 % Füllung "
          f"(massiv wären es {voll:.2f} cm³ ≈ {voll * 1.27:.1f} g)")
    print("Fertig:", ", ".join(sorted(f.name for f in AUS.iterdir())))


if __name__ == "__main__":
    main()
