// =====================================================================
//  Türpuffer / Türstopper – parametrische CAD-Vorlage (OpenSCAD)
//  Version 1.4.0 · Stand 18.12.2026, 12:38 Uhr
//
//  Nachbau des grauen Doppel-Türdämpfers, aber:
//   - vorne OHNE die zwei Stößel (glatte Front, massiver Block)
//   - unten ZWEI angeformte Dübelstifte statt der zwei Schrauben;
//     sie werden in die vorhandenen Schraubenlöcher im Brett gedrückt.
//
//  Koordinaten:  X = Breite (links/rechts)
//                Y = Tiefe  (0 = Vorderseite, nach hinten positiv)
//                Z = Höhe   (0 = Auflagefläche auf dem Brett)
//
//  Alle Maße in Millimeter. Die Buchstaben A … P stehen genauso auf
//  dem Maßblatt (ausgabe/massblatt.png). Werte mit „SCHÄTZUNG“ sind
//  vom Foto geschätzt und müssen mit dem Messschieber ersetzt werden.
// =====================================================================

/* [Gehäuse – der lange Block] */
A_gehaeuse_breite   = 24.57;  // A  GEMESSEN  Breite des Blocks (links–rechts)
B_gehaeuse_tiefe    = 36.52;  // B  GEMESSEN  Länge des Blocks (vorne–hinten), OHNE Stößel
C_gehaeuse_hoehe    = 14.11;  // C  GEMESSEN  Höhe des Blocks (Brett bis Oberkante)

/* [Laschen – die zwei Füße mit den Schrauben] */
D_laschen_breite    = 49.53;  // D  GEMESSEN  Gesamtbreite über beide Laschen (außen–außen)
E_laschen_tiefe     = 14.96;  // E  GEMESSEN  Tiefe einer Lasche (vorne–hinten)
F_laschen_hoehe     =  5.00;  // F  GEMESSEN  Höhe der Lasche am Block (flacher Teil)
G_laschen_hoehe_aussen = 5.00; // G = F     Höhe der Lasche ganz außen (nach der Schräge)
P_fase_breite       =  0.00;  // P  KEINE SCHRÄGE  Waagerechte Länge der Schräge am Laschenende
H_laschen_abstand_vorne = 0.00; // H bündig Abstand Laschen-Vorderkante zur Block-Vorderkante (0 = bündig)

/* [Bohrlöcher im Brett] */
J_loch_aussen       = 36.89;  // J  GEMESSEN  Außenkante Loch links bis Außenkante Loch rechts
Q_loch_innen        = 0.00;  // Q  nicht gemessen  Innenkante bis Innenkante (0 = nicht gemessen)
V_kontrolle_mitte   = 31.30; // V  nur KONTROLLE (Augenmaß), wird NICHT für die Geometrie verwendet
K_loch_durchmesser  =  4.94;  // K  GEMESSEN  Durchmesser der Löcher im Brett
L_loch_tiefe        = 10.50;  // L  GEMESSEN  Tiefe der Löcher im Brett
M_loch_vorne_kante  =  0.00;  // M  nicht gemessen  Block-Vorderkante bis VORDERE Kante der Laschenbohrung
R_loch_hinten_kante =  8.07;  // R  GEMESSEN  Block-Vorderkante bis HINTERE Kante des Stifts/Lochs (0 = nicht gemessen)
N_loch_versatz_x    =  0.0;  // N  Seitlicher Versatz der Lochmitte zur Blockmitte (meist 0)

/* [Dübelstifte – Feineinstellung, normalerweise nicht messen] */
stift_uebermass     = 0.30;  // Kanten-Außenmaß = K + Übermaß (Klemmung im Holz)
stift_spiel         = 0.15;  // Kern = K - Spiel (Platz für verdrängtes Material)
stift_luft_unten    = 0.80;  // Stift endet so viel vor dem Lochgrund
stift_kanten        = 8;     // Kantenzahl des Stifts (8 = Achtkant, 0 = rund)
stift_ring_hoehe    = 1.40;  // Höhe eines Widerhaken-Rings
stift_spitze        = 1.00;  // Einführschräge an der Spitze
stift_schaft_glatt  = 0.60;  // glattes Stück direkt unter der Lasche

/* [Hohlraum – spart Filament, Wände bleiben massiv] */
hohl                = true;  // true = Block innen hohl
wand_seite          = 2.4;   // Wandstärke links/rechts
wand_unten          = 2.4;   // Wandstärke zur Auflagefläche (Brett)
wand_oben           = 2.4;   // Wandstärke Oberseite
wand_vorne          = 4.0;   // Wandstärke Vorderseite, massiv (hier schlägt die Tür an)
wand_hinten         = 2.4;   // Wandstärke Rückseite
// Der Hohlraum endet hinten mit 45°-Dach, damit er stehend ohne Stützen druckbar ist.
// Stifte und Laschen bleiben komplett massiv. Im Slicer 100 % Füllung wählen: gespart wird nur durch den Hohlraum.

/* [Sonstiges] */
kanten_radius       = 0.8;   // Rundung der senkrechten Blockkanten (0 = scharf)
druck_lage          = false; // true = für den Druck gedreht (Vorderseite aufs Druckbett)
schnitt             = false; // nur Vorschau: rechte Hälfte weggeschnitten, Hohlraum sichtbar
$fn                 = 48;

// ---------------------------------------------------------------------
//  Abgeleitete Werte
// ---------------------------------------------------------------------
stift_laenge = L_loch_tiefe - stift_luft_unten;
r_aussen     = (K_loch_durchmesser + stift_uebermass) / 2;
r_kern       = (K_loch_durchmesser - stift_spiel) / 2;
// Mittenabstand: aus Außen- und Innenmaß gemittelt (dann ist K egal), sonst Außenmaß minus K
J_loch_abstand   = Q_loch_innen > 0 ? (J_loch_aussen + Q_loch_innen) / 2
                                    : J_loch_aussen - K_loch_durchmesser;
if (V_kontrolle_mitte > 0 && abs(V_kontrolle_mitte - J_loch_abstand) > 0.3)
    echo(str("HINWEIS: Kontrollmaß V = ", V_kontrolle_mitte, " weicht von Mitte–Mitte ",
             J_loch_abstand, " ab – verwendet wird der Wert aus J/K"));
// Lochmitte von vorne: Mitte zwischen vorderer und hinterer Kante, sonst vordere Kante + K/2
M_loch_von_vorne =
    (M_loch_vorne_kante > 0 && R_loch_hinten_kante > 0) ? (M_loch_vorne_kante + R_loch_hinten_kante) / 2
  : R_loch_hinten_kante > 0 ? R_loch_hinten_kante - K_loch_durchmesser / 2
  :                           M_loch_vorne_kante + K_loch_durchmesser / 2;
echo(str("Mittenabstand der Stifte = ", J_loch_abstand, " mm, Stiftmitte von vorne = ", M_loch_von_vorne, " mm"));
if (Q_loch_innen > 0 && abs((J_loch_aussen - Q_loch_innen) / 2 - K_loch_durchmesser) > 0.3)
    echo(str("HINWEIS: (J - Q) / 2 = ", (J_loch_aussen - Q_loch_innen) / 2,
             " passt nicht zu K = ", K_loch_durchmesser, " – bitte J, Q und K nachmessen"));
laschen_y0   = H_laschen_abstand_vorne;
laschen_y1   = H_laschen_abstand_vorne + E_laschen_tiefe;

// ---------------------------------------------------------------------
//  Plausibilitätsprüfungen (Fehlermeldung in der Konsole)
// ---------------------------------------------------------------------
assert(D_laschen_breite > A_gehaeuse_breite, "D muss größer als A sein");
assert(Q_loch_innen == 0 || Q_loch_innen < J_loch_aussen, "Q muss kleiner als J sein");
assert(J_loch_abstand/2 + abs(N_loch_versatz_x) + r_aussen < D_laschen_breite/2,
       "Loch liegt außerhalb der Lasche (J/N/D prüfen)");
assert(M_loch_von_vorne - r_aussen >= laschen_y0 && M_loch_von_vorne + r_aussen <= laschen_y1,
       "Loch liegt vorne/hinten außerhalb der Lasche (M/H/E prüfen)");
assert(G_laschen_hoehe_aussen <= F_laschen_hoehe, "G darf nicht größer als F sein");
assert(F_laschen_hoehe <= C_gehaeuse_hoehe, "F darf nicht größer als C sein");
assert(stift_laenge > stift_spitze + stift_schaft_glatt + stift_ring_hoehe,
       "Loch zu flach für einen Stift (L prüfen)");

// ---------------------------------------------------------------------
//  Bauteile
// ---------------------------------------------------------------------
module gehaeuse() {
    r = min(kanten_radius, A_gehaeuse_breite/2 - 0.01);
    translate([-A_gehaeuse_breite/2, 0, 0])
    linear_extrude(C_gehaeuse_hoehe)
        if (r > 0)
            translate([r, r]) offset(r = r)
                square([A_gehaeuse_breite - 2*r, B_gehaeuse_tiefe - 2*r]);
        else
            square([A_gehaeuse_breite, B_gehaeuse_tiefe]);
}

// Querschnitt einer Lasche (rechte Seite) in der X-Z-Ebene
module laschen_profil() {
    xi = 0;                          // Blockmitte (überlappt den Block)
    xa = D_laschen_breite/2;         // Außenkante
    if (P_fase_breite > 0)
        polygon([[xi, 0], [xa, 0], [xa, G_laschen_hoehe_aussen],
                 [xa - P_fase_breite, F_laschen_hoehe], [xi, F_laschen_hoehe]]);
    else
        square([xa, F_laschen_hoehe]);   // ohne Schräge: einfacher Quader
}

module laschen() {
    module eine() translate([0, laschen_y1, 0]) rotate([90, 0, 0])
        linear_extrude(E_laschen_tiefe) laschen_profil();
    eine();
    mirror([1, 0, 0]) eine();
}

// Dübelstift: Achtkant mit Widerhaken-Ringen (Sägezahn), Spitze unten
module duebelstift() {
    n_ringe = max(1, floor((stift_laenge - stift_spitze - stift_schaft_glatt) / stift_ring_hoehe));
    z_spitze = -stift_laenge;
    z_ringe0 = z_spitze + stift_spitze;
    pts = concat(
        [[0, z_spitze], [r_kern - 0.35, z_spitze], [r_kern, z_ringe0]],
        [for (i = [0 : n_ringe - 1]) each [
            [r_kern,   z_ringe0 + i * stift_ring_hoehe],
            [r_aussen, z_ringe0 + (i + 1) * stift_ring_hoehe - 0.15],
            [r_kern,   z_ringe0 + (i + 1) * stift_ring_hoehe]
        ]],
        [[r_kern, 0.01], [0, 0.01]]
    );
    rotate_extrude($fn = stift_kanten > 2 ? stift_kanten : $fn) polygon(pts);
}

// Innerer Hohlraum, hinten mit 45°-Dach (in Drucklage oben: selbsttragend)
hr_x  = A_gehaeuse_breite/2 - wand_seite;              // halbe Breite
hr_z0 = wand_unten;
hr_z1 = C_gehaeuse_hoehe - wand_oben;
hr_y0 = wand_vorne;
hr_y1 = B_gehaeuse_tiefe - wand_hinten;
hr_t  = min(hr_x, (hr_z1 - hr_z0) / 2);               // Länge der Dachschräge
hohl_ok = hohl && hr_x > 1 && hr_z1 - hr_z0 > 1 && hr_y1 - hr_y0 > hr_t + 1;

module hohlraum() {
    e = 0.01;
    hull() {
        translate([-hr_x, hr_y0, hr_z0]) cube([2*hr_x, hr_y1 - hr_t - hr_y0, hr_z1 - hr_z0]);
        translate([-(hr_x - hr_t) - e, hr_y1 - e, hr_z0 + hr_t - e])
            cube([2*(hr_x - hr_t) + 2*e, e, (hr_z1 - hr_z0) - 2*hr_t + 2*e]);
    }
}

module tuerpuffer() {
    union() {
        difference() {
            union() { gehaeuse(); laschen(); }
            if (hohl_ok) hohlraum();
        }
        for (s = [-1, 1])
            translate([N_loch_versatz_x + s * J_loch_abstand/2, M_loch_von_vorne, 0])
                duebelstift();
    }
}

// ---------------------------------------------------------------------
//  Ausgabe
// ---------------------------------------------------------------------
if (druck_lage)
    // Vorderseite nach unten aufs Druckbett: Stifte liegen dann waagerecht
    // und werden entlang der Fasern gedruckt (viel bruchfester).
    rotate([90, 0, 0]) tuerpuffer();
else if (schnitt)
    difference() { tuerpuffer(); translate([0, -50, -50]) cube(200); }
else
    tuerpuffer();
