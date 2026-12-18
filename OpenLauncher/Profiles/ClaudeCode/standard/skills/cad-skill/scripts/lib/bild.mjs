// Zeichnet eine Vorschau des Modells als PNG (vier Ansichten mit beschrifteten Maßlinien),
// ganz ohne Browser und Grafikkarte. Damit kann der Assistent Form und Maßlinien selbst prüfen.
import zlib from "node:zlib";
import { crc32 } from "./dreimf.mjs";

const SCHRIFT = {
  A: "01110,10001,10001,11111,10001,10001,10001", B: "11110,10001,10001,11110,10001,10001,11110",
  C: "01110,10001,10000,10000,10000,10001,01110", D: "11110,10001,10001,10001,10001,10001,11110",
  E: "11111,10000,10000,11110,10000,10000,11111", F: "11111,10000,10000,11110,10000,10000,10000",
  G: "01110,10001,10000,10111,10001,10001,01111", H: "10001,10001,10001,11111,10001,10001,10001",
  I: "01110,00100,00100,00100,00100,00100,01110", J: "00111,00010,00010,00010,00010,10010,01100",
  K: "10001,10010,10100,11000,10100,10010,10001", L: "10000,10000,10000,10000,10000,10000,11111",
  M: "10001,11011,10101,10101,10001,10001,10001", N: "10001,11001,10101,10011,10001,10001,10001",
  O: "01110,10001,10001,10001,10001,10001,01110", P: "11110,10001,10001,11110,10000,10000,10000",
  Q: "01110,10001,10001,10001,10101,10010,01101", R: "11110,10001,10001,11110,10100,10010,10001",
  S: "01111,10000,10000,01110,00001,00001,11110", T: "11111,00100,00100,00100,00100,00100,00100",
  U: "10001,10001,10001,10001,10001,10001,01110", V: "10001,10001,10001,10001,10001,01010,00100",
  W: "10001,10001,10001,10101,10101,11011,10001", X: "10001,10001,01010,00100,01010,10001,10001",
  Y: "10001,10001,01010,00100,00100,00100,00100", Z: "11111,00001,00010,00100,01000,10000,11111",
  0: "01110,10001,10011,10101,11001,10001,01110", 1: "00100,01100,00100,00100,00100,00100,01110",
  2: "01110,10001,00001,00010,00100,01000,11111", 3: "11110,00001,00001,01110,00001,00001,11110",
  4: "00010,00110,01010,10010,11111,00010,00010", 5: "11111,10000,11110,00001,00001,10001,01110",
  6: "00110,01000,10000,11110,10001,10001,01110", 7: "11111,00001,00010,00100,01000,01000,01000",
  8: "01110,10001,10001,01110,10001,10001,01110", 9: "01110,10001,10001,01111,00001,00010,01100",
};

const norm = (v) => {
  const l = Math.hypot(v[0], v[1], v[2]) || 1;
  return [v[0] / l, v[1] / l, v[2] / l];
};
const kreuz = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
const punkt = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];

function ansichten() {
  const w = norm([1, -1, 0.8]);
  const r = norm(kreuz([0, 0, 1], w));
  return [
    { titel: "3D", r, u: kreuz(w, r), w },
    { titel: "VORNE", r: [1, 0, 0], u: [0, 0, 1], w: [0, -1, 0] },
    { titel: "OBEN", r: [1, 0, 0], u: [0, 1, 0], w: [0, 0, 1] },
    { titel: "RECHTS", r: [0, 1, 0], u: [0, 0, 1], w: [1, 0, 0] },
  ];
}

/** Erzeugt das PNG als Buffer. */
export function vorschauPng({ positionen, dreiecke, linien = [] }, breite = 1400, hoehe = 1000) {
  const bild = Buffer.alloc(breite * hoehe * 3, 247);
  const tiefe = new Float32Array(breite * hoehe).fill(-Infinity);
  const setze = (x, y, f) => {
    if (x < 0 || y < 0 || x >= breite || y >= hoehe) return;
    const i = (y * breite + x) * 3;
    bild[i] = f[0];
    bild[i + 1] = f[1];
    bild[i + 2] = f[2];
  };
  const scheibe = (cx, cy, rad, f) => {
    for (let y = -rad; y <= rad; y++) for (let x = -rad; x <= rad; x++) if (x * x + y * y <= rad * rad) setze(Math.round(cx) + x, Math.round(cy) + y, f);
  };
  const strich = (x0, y0, x1, y1, f, dick = 1) => {
    const n = Math.max(1, Math.ceil(Math.hypot(x1 - x0, y1 - y0)));
    for (let i = 0; i <= n; i++) {
      const x = x0 + ((x1 - x0) * i) / n, y = y0 + ((y1 - y0) * i) / n;
      if (dick <= 1) setze(Math.round(x), Math.round(y), f);
      else scheibe(x, y, Math.floor(dick / 2), f);
    }
  };
  const text = (s, x, y, f, gross = 2) => {
    let cx = x;
    for (const z of String(s).toUpperCase()) {
      const g = SCHRIFT[z];
      if (g) {
        g.split(",").forEach((reihe, ry) => {
          for (let rx = 0; rx < 5; rx++) if (reihe[rx] === "1") for (let a = 0; a < gross; a++) for (let b = 0; b < gross; b++) setze(cx + rx * gross + a, y + ry * gross + b, f);
        });
      }
      cx += 6 * gross;
    }
  };

  const kachelB = breite / 2, kachelH = hoehe / 2;
  const licht = (a) => norm([0.35 * a.r[0] + 0.45 * a.u[0] + 0.85 * a.w[0], 0.35 * a.r[1] + 0.45 * a.u[1] + 0.85 * a.w[1], 0.35 * a.r[2] + 0.45 * a.u[2] + 0.85 * a.w[2]]);
  const nP = positionen.length / 3;
  const P = (i) => [positionen[i * 3], positionen[i * 3 + 1], positionen[i * 3 + 2]];
  const plus = (a, b) => [a[0] + b[0], a[1] + b[1], a[2] + b[2]];

  ansichten().forEach((a, nr) => {
    const ox = (nr % 2) * kachelB, oy = Math.floor(nr / 2) * kachelH;
    // Bildausschnitt aus Netz und Maßlinien bestimmen.
    let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
    const merke = (p) => {
      const x = punkt(p, a.r), y = punkt(p, a.u);
      if (x < minX) minX = x;
      if (x > maxX) maxX = x;
      if (y < minY) minY = y;
      if (y > maxY) maxY = y;
    };
    for (let i = 0; i < nP; i++) merke(P(i));
    for (const l of linien) {
      const v = l.versatz || [0, 0, 0];
      merke(l.von); merke(l.nach); merke(plus(l.von, v)); merke(plus(l.nach, v));
    }
    const rand = 60;
    const mass = Math.min((kachelB - 2 * rand) / Math.max(1e-6, maxX - minX), (kachelH - 2 * rand) / Math.max(1e-6, maxY - minY));
    const mx = (minX + maxX) / 2, my = (minY + maxY) / 2;
    const zuBild = (p) => [ox + kachelB / 2 + (punkt(p, a.r) - mx) * mass, oy + kachelH / 2 - (punkt(p, a.u) - my) * mass, punkt(p, a.w)];
    const L = licht(a);
    const x0k = Math.floor(ox), x1k = Math.floor(ox + kachelB) - 1, y0k = Math.floor(oy), y1k = Math.floor(oy + kachelH) - 1;

    for (let t = 0; t < dreiecke.length; t += 3) {
      const pa = P(dreiecke[t]), pb = P(dreiecke[t + 1]), pc = P(dreiecke[t + 2]);
      const n = norm(kreuz([pb[0] - pa[0], pb[1] - pa[1], pb[2] - pa[2]], [pc[0] - pa[0], pc[1] - pa[1], pc[2] - pa[2]]));
      if (punkt(n, a.w) <= 0) continue;
      const hell = 0.3 + 0.7 * Math.max(0, punkt(n, L));
      const farbe = [Math.round(250 * hell), Math.round(120 * hell), Math.round(60 * hell)];
      const A = zuBild(pa), B = zuBild(pb), C = zuBild(pc);
      const flaeche = (B[0] - A[0]) * (C[1] - A[1]) - (B[1] - A[1]) * (C[0] - A[0]);
      if (Math.abs(flaeche) < 1e-9) continue;
      const xa = Math.max(x0k, Math.floor(Math.min(A[0], B[0], C[0]))), xb = Math.min(x1k, Math.ceil(Math.max(A[0], B[0], C[0])));
      const ya = Math.max(y0k, Math.floor(Math.min(A[1], B[1], C[1]))), yb = Math.min(y1k, Math.ceil(Math.max(A[1], B[1], C[1])));
      for (let y = ya; y <= yb; y++) {
        for (let x = xa; x <= xb; x++) {
          const px = x + 0.5, py = y + 0.5;
          const w0 = ((B[0] - px) * (C[1] - py) - (B[1] - py) * (C[0] - px)) / flaeche;
          const w1 = ((C[0] - px) * (A[1] - py) - (C[1] - py) * (A[0] - px)) / flaeche;
          const w2 = 1 - w0 - w1;
          if (w0 < -1e-4 || w1 < -1e-4 || w2 < -1e-4) continue;
          const z = w0 * A[2] + w1 * B[2] + w2 * C[2];
          const i = y * breite + x;
          if (z > tiefe[i]) {
            tiefe[i] = z;
            setze(x, y, farbe);
          }
        }
      }
    }

    const blau = [21, 101, 192], hellblau = [120, 160, 210], weiss = [255, 255, 255];
    for (const l of linien) {
      const v = l.versatz || [0, 0, 0];
      const s0 = zuBild(l.von), s1 = zuBild(l.nach), a0 = zuBild(plus(l.von, v)), a1 = zuBild(plus(l.nach, v));
      strich(s0[0], s0[1], a0[0], a0[1], hellblau, 1);
      strich(s1[0], s1[1], a1[0], a1[1], hellblau, 1);
      strich(a0[0], a0[1], a1[0], a1[1], blau, 3);
      scheibe(a0[0], a0[1], 4, blau);
      scheibe(a1[0], a1[1], 4, blau);
    }
    for (const l of linien) {
      const v = l.versatz || [0, 0, 0];
      const a0 = zuBild(plus(l.von, v)), a1 = zuBild(plus(l.nach, v));
      const cx = Math.round((a0[0] + a1[0]) / 2), cy = Math.round((a0[1] + a1[1]) / 2);
      const rad = l.id.length > 1 ? 17 : 13;
      scheibe(cx, cy, rad, blau);
      text(l.id, cx - (l.id.length * 12 - 2) / 2, cy - 7, weiss, 2);
    }
    text(a.titel, ox + 16, oy + 14, [70, 70, 70], 2);
    for (let x = x0k; x <= x1k; x++) setze(x, y1k, [215, 215, 215]);
    for (let y = y0k; y <= y1k; y++) setze(x1k, y, [215, 215, 215]);
  });

  // PNG schreiben.
  const roh = Buffer.alloc((breite * 3 + 1) * hoehe);
  for (let y = 0; y < hoehe; y++) bild.copy(roh, y * (breite * 3 + 1) + 1, y * breite * 3, (y + 1) * breite * 3);
  const block = (typ, daten) => {
    const kopf = Buffer.alloc(8);
    kopf.writeUInt32BE(daten.length, 0);
    kopf.write(typ, 4, "ascii");
    const pruef = Buffer.alloc(4);
    pruef.writeUInt32BE(crc32(Buffer.concat([kopf.subarray(4), daten])), 0);
    return Buffer.concat([kopf, daten, pruef]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(breite, 0);
  ihdr.writeUInt32BE(hoehe, 4);
  ihdr[8] = 8;
  ihdr[9] = 2;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), block("IHDR", ihdr), block("IDAT", zlib.deflateSync(roh)), block("IEND", Buffer.alloc(0))]);
}
