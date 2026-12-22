// Zeichnet eine Vorschau des Modells als PNG (acht Ansichten mit Kanten und beschrifteten Maßlinien, Überhänge rot),
// ganz ohne Browser und Grafikkarte. Damit kann der Assistent Form, Maße und Drucklage selbst prüfen.
import zlib from "node:zlib";
import { anzeigeNetz, linienLaenge, schildPlatz } from "../../seite/kern.js";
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
  ",": "00000,00000,00000,00000,00110,00100,01000", "-": "00000,00000,00000,11111,00000,00000,00000", "Ä": "01010,00000,01110,10001,11111,10001,10001",
};

const norm = (v) => {
  const l = Math.hypot(v[0], v[1], v[2]) || 1;
  return [v[0] / l, v[1] / l, v[2] / l];
};
const kreuz = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
const punkt = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];

/** Acht Blickrichtungen: w zeigt zum Betrachter, r nach rechts, u nach oben. Damit sind alle sechs Seiten der Fotos abgedeckt. */
function ansichten() {
  const schraeg = (titel, v) => {
    const w = norm(v), r = norm(kreuz([0, 0, 1], w));
    return { titel, r, u: kreuz(w, r), w, schraeg: true };
  };
  return [
    schraeg("SCHRÄG", [1, -1, 0.8]),
    { titel: "VORNE", r: [1, 0, 0], u: [0, 0, 1], w: [0, -1, 0] },
    { titel: "RECHTS", r: [0, 1, 0], u: [0, 0, 1], w: [1, 0, 0] },
    { titel: "OBEN", r: [1, 0, 0], u: [0, 1, 0], w: [0, 0, 1] },
    schraeg("SCHRÄG VON UNTEN", [-1, -1, -0.7]),
    { titel: "HINTEN", r: [-1, 0, 0], u: [0, 0, 1], w: [0, 1, 0] },
    { titel: "LINKS", r: [0, -1, 0], u: [0, 0, 1], w: [-1, 0, 0] },
    { titel: "UNTEN", r: [1, 0, 0], u: [0, -1, 0], w: [0, 0, -1] },
  ];
}

const FARBEN = { gemessen: [46, 158, 91], geschaetzt: [214, 126, 20], berechnet: [52, 98, 168] };

/**
 * Erzeugt das PNG als Buffer. angaben: { A: { text: "80", art: "gemessen" | "geschaetzt" | "berechnet" } }, ueber: Ergebnis
 * von ueberhaenge(). Jede Maßlinie steht in den Ansichten, in denen sie in wahrer Länge zu sehen ist, und in „SCHRÄG“.
 */
export function vorschauPng({ netz, linien = [], angaben = {}, ueber = null }, breite = 2000, hoehe = 1060) {
  const { positionen, dreiecke } = netz;
  const { normalen, kanten } = anzeigeNetz(netz);
  const bild = Buffer.alloc(breite * hoehe * 3, 247);
  const tiefe = new Float32Array(breite * hoehe).fill(-Infinity);
  const setze = (x, y, f) => {
    if (x < 0 || y < 0 || x >= breite || y >= hoehe) return;
    const i = (y * breite + x) * 3;
    bild[i] = f[0];
    bild[i + 1] = f[1];
    bild[i + 2] = f[2];
  };
  const kasten = (x0, y0, b, h, f) => {
    for (let y = y0; y < y0 + h; y++) for (let x = x0; x < x0 + b; x++) setze(x, y, f);
  };
  const scheibe = (cx, cy, rad, f) => {
    for (let y = -rad; y <= rad; y++) for (let x = -rad; x <= rad; x++) if (x * x + y * y <= rad * rad) setze(Math.round(cx) + x, Math.round(cy) + y, f);
  };
  const strich = (p, q, f, dick = 1, tief = false) => {
    const n = Math.max(1, Math.ceil(Math.hypot(q[0] - p[0], q[1] - p[1])));
    for (let i = 0; i <= n; i++) {
      const x = Math.round(p[0] + ((q[0] - p[0]) * i) / n), y = Math.round(p[1] + ((q[1] - p[1]) * i) / n);
      if (tief) {
        // Modellkante: nur zeichnen, wo keine Fläche davor liegt.
        if (x < 0 || y < 0 || x >= breite || y >= hoehe || p[2] + ((q[2] - p[2]) * i) / n < tiefe[y * breite + x] - tief) continue;
        setze(x, y, f);
      } else if (dick <= 1) setze(x, y, f);
      else scheibe(x, y, Math.floor(dick / 2), f);
    }
  };
  const textBreite = (s, gross = 2) => String(s).length * 6 * gross - gross;
  const text = (s, x, y, f, gross = 2) => {
    let cx = x;
    for (const z of String(s).toUpperCase()) {
      SCHRIFT[z]?.split(",").forEach((reihe, ry) => {
        for (let rx = 0; rx < 5; rx++) if (reihe[rx] === "1") kasten(cx + rx * gross, y + ry * gross, gross, gross, f);
      });
      cx += 6 * gross;
    }
  };

  const kachelB = breite / 4, kachelH = hoehe / 2;
  const plus = (a, b) => [a[0] + b[0], a[1] + b[1], a[2] + b[2]];
  const P = (i) => [positionen[i * 3], positionen[i * 3 + 1], positionen[i * 3 + 2]];
  const diag = Math.hypot(...netz.groesse) || 1;

  ansichten().forEach((a, nr) => {
    const ox = (nr % 4) * kachelB, oy = Math.floor(nr / 4) * kachelH;
    const sichtbar = linien.filter((l) => {
      if (a.schraeg) return nr === 0;
      const d = [l.nach[0] - l.von[0], l.nach[1] - l.von[1], l.nach[2] - l.von[2]];
      return Math.abs(punkt(d, a.w)) < 0.2 * linienLaenge(l);
    });
    // Bildausschnitt aus Netz und Maßlinien bestimmen.
    let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
    const merke = (p) => {
      const x = punkt(p, a.r), y = punkt(p, a.u);
      if (x < minX) minX = x;
      if (x > maxX) maxX = x;
      if (y < minY) minY = y;
      if (y > maxY) maxY = y;
    };
    for (let i = 0; i < positionen.length / 3; i++) merke(P(i));
    for (const l of sichtbar) {
      const v = l.versatz || [0, 0, 0];
      merke(plus(l.von, v));
      merke(plus(l.nach, v));
    }
    const rand = 56;
    const mass = Math.min((kachelB - 2 * rand) / Math.max(1e-6, maxX - minX), (kachelH - 2 * rand) / Math.max(1e-6, maxY - minY));
    const mx = (minX + maxX) / 2, my = (minY + maxY) / 2;
    const zuBild = (p) => [ox + kachelB / 2 + (punkt(p, a.r) - mx) * mass, oy + kachelH / 2 - (punkt(p, a.u) - my) * mass, punkt(p, a.w)];
    const L = norm([0, 1, 2].map((k) => 0.35 * a.r[k] + 0.45 * a.u[k] + 0.85 * a.w[k]));
    const x1k = Math.floor(ox + kachelB) - 1, y1k = Math.floor(oy + kachelH) - 1;

    for (let t = 0; t < dreiecke.length; t += 3) {
      const A = zuBild(P(dreiecke[t])), B = zuBild(P(dreiecke[t + 1])), C = zuBild(P(dreiecke[t + 2]));
      const flaeche = (B[0] - A[0]) * (C[1] - A[1]) - (B[1] - A[1]) * (C[0] - A[0]);
      if (flaeche > -1e-9) continue; // Rückseite oder von der Kante gesehen (Bild-Y zeigt nach unten)
      const licht = [0, 3, 6].map((k) => Math.max(0, punkt(normalen.subarray(t * 3 + k, t * 3 + k + 3), L)));
      const grund = ueber?.zeichen[t / 3] ? [226, 70, 60] : [132, 176, 222];
      const xa = Math.max(ox, Math.floor(Math.min(A[0], B[0], C[0]))), xb = Math.min(x1k, Math.ceil(Math.max(A[0], B[0], C[0])));
      const ya = Math.max(oy, Math.floor(Math.min(A[1], B[1], C[1]))), yb = Math.min(y1k, Math.ceil(Math.max(A[1], B[1], C[1])));
      for (let y = ya; y <= yb; y++) {
        for (let x = xa; x <= xb; x++) {
          const px = x + 0.5, py = y + 0.5;
          const w0 = ((B[0] - px) * (C[1] - py) - (B[1] - py) * (C[0] - px)) / flaeche;
          const w1 = ((C[0] - px) * (A[1] - py) - (C[1] - py) * (A[0] - px)) / flaeche;
          const w2 = 1 - w0 - w1;
          if (w0 < -1e-4 || w1 < -1e-4 || w2 < -1e-4) continue;
          const z = w0 * A[2] + w1 * B[2] + w2 * C[2], i = y * breite + x;
          if (z <= tiefe[i]) continue;
          tiefe[i] = z;
          const hell = 0.42 + 0.63 * (w0 * licht[0] + w1 * licht[1] + w2 * licht[2]);
          setze(x, y, grund.map((g) => Math.min(255, Math.round(g * hell))));
        }
      }
    }
    for (let k = 0; k < kanten.length; k += 6) strich(zuBild(kanten.subarray(k, k + 3)), zuBild(kanten.subarray(k + 3, k + 6)), [30, 44, 66], 1, diag * 0.004);

    const schilder = [];
    for (const l of sichtbar) {
      const v = l.versatz || [0, 0, 0], f = FARBEN[angaben[l.id]?.art] || FARBEN.berechnet;
      const a0 = zuBild(plus(l.von, v)), a1 = zuBild(plus(l.nach, v));
      strich(zuBild(l.von), a0, [150, 160, 175]);
      strich(zuBild(l.nach), a1, [150, 160, 175]);
      strich(a0, a1, f, 3);
      scheibe(a0[0], a0[1], 4, f);
      scheibe(a1[0], a1[1], 4, f);
      schilder.push({ l, a0, a1, f });
    }
    // Schilder entlang ihrer Linie so verschieben, dass sie sich nicht überdecken.
    const belegt = [];
    for (const { l, a0, a1, f } of schilder) {
      const s = angaben[l.id]?.text ? `${l.id} ${angaben[l.id].text}` : l.id;
      const b = textBreite(s) + 12, h = 24;
      const ort = schildPlatz(a0, a1, b, h, belegt, [ox + 2, oy + 34, x1k - 2, y1k - 2]);
      belegt.push(ort);
      kasten(Math.round(ort.x), Math.round(ort.y), b, h, f);
      text(s, Math.round(ort.x) + 6, Math.round(ort.y) + 5, [255, 255, 255]);
    }
    text(a.titel, ox + 14, oy + 12, [70, 70, 70]);
    for (let x = ox; x <= x1k; x++) setze(x, y1k, [205, 205, 205]);
    for (let y = oy; y <= y1k; y++) setze(x1k, y, [205, 205, 205]);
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
