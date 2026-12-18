// Gemeinsamer Kern des CAD Skills. Läuft unverändert im Browser (Seite) und in Node (Skripte),
// damit Vorschau, Prüfung und Druckdatei aus genau derselben Rechnung stammen.

/** Feinheit runder Formen: höchstens 4 Grad je Segment, Kanten nicht kürzer als 0,3 mm. */
export const QUALITAET = { minAngle: 4, minEdgeLength: 0.3 };

/** Ein Maß ist abgeleitet, wenn es eine Formel `aus` hat (Symmetrie oder Rechnung). */
export function istAbgeleitet(mass) {
  return typeof mass.aus === "function";
}

/** Zahl für die Anzeige: höchstens zwei Nachkommastellen, deutsches Komma. */
export function zahlText(v) {
  if (!Number.isFinite(v)) return "";
  return String(Math.round(v * 100) / 100).replace(".", ",");
}

/** Eingabetext lesen: Komma oder Punkt, Leerzeichen und „mm“ sind erlaubt. */
export function zahlLesen(text) {
  const t = String(text).trim().replace(/\s|mm|°/g, "").replace(",", ".");
  if (t === "" || !/^-?\d*\.?\d+$|^-?\d+\.$/.test(t)) return NaN;
  return Number(t);
}

/**
 * Wählt aus dem Gespeicherten, was zum aktuellen Modell gehört. Ein Wert zählt nur, wenn es seinen
 * Buchstaben noch gibt und das Maß noch so heißt wie bei der Eingabe: Wird ein Buchstabe neu vergeben,
 * landet ein alter Messwert nicht beim falschen Maß. Gespeichertes wird dabei nie gelöscht.
 */
export function eingabenFuer(masse, gespeichert = {}) {
  const roh = gespeichert.werte || {};
  const namen = gespeichert.namen || {};
  const warGemessen = new Set(gespeichert.gemessen || []);
  const warGeloest = new Set(gespeichert.geloest || []);
  const werte = {}, gemessen = [], geloest = [];
  for (const m of masse) {
    if (!Number.isFinite(roh[m.id])) continue;
    if (namen[m.id] != null && namen[m.id] !== m.name) continue;
    if (istAbgeleitet(m)) {
      if (!warGeloest.has(m.id)) continue;
      geloest.push(m.id);
    } else if (warGemessen.has(m.id)) gemessen.push(m.id);
    werte[m.id] = roh[m.id];
  }
  return { werte, gemessen, geloest };
}

/** Gleiche Bedeutung trotz anderer Schreibweise („Außen-Durchmesser“ = „Außendurchmesser“), wie in Jarvis. */
export function bedeutung(name) {
  return String(name ?? "").toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");
}

/**
 * Führt zwei gespeicherte Stände zusammen: Je Buchstabe gilt der Stand mit dem neueren Zeitstempel,
 * bei gleichem Zeitstempel der aus `neu`. Ein Stand besteht aus werte, gemessen, geloest, namen, zeiten.
 * So überschreibt keine Seite (diese Seite, der Helfer, Jarvis auf dem Handy) eine neuere Eingabe der anderen.
 */
export function zusammenfuehren(alt = {}, neu = {}) {
  const feld = (o, k) => (o[k] && typeof o[k] === "object" ? o[k] : {});
  const liste = (o, k) => (Array.isArray(o[k]) ? o[k] : []);
  const ids = new Set();
  for (const o of [alt, neu]) for (const id of [...Object.keys(feld(o, "werte")), ...Object.keys(feld(o, "zeiten")), ...liste(o, "gemessen"), ...liste(o, "geloest")]) ids.add(id);
  const aus = { werte: {}, gemessen: [], geloest: [], namen: {}, zeiten: {} };
  for (const id of ids) {
    const zAlt = Number(feld(alt, "zeiten")[id]) || 0, zNeu = Number(feld(neu, "zeiten")[id]) || 0;
    const kenntNeu = id in feld(neu, "werte") || id in feld(neu, "zeiten") || liste(neu, "gemessen").includes(id) || liste(neu, "geloest").includes(id);
    const q = zNeu > zAlt || (zNeu === zAlt && kenntNeu) ? neu : alt;
    const wert = feld(q, "werte")[id];
    if (Number.isFinite(wert)) aus.werte[id] = wert;
    if (liste(q, "gemessen").includes(id)) aus.gemessen.push(id);
    if (liste(q, "geloest").includes(id)) aus.geloest.push(id);
    if (typeof feld(q, "namen")[id] === "string") aus.namen[id] = feld(q, "namen")[id];
    const zeit = Math.max(zAlt, zNeu);
    if (zeit > 0) aus.zeiten[id] = zeit;
  }
  return aus;
}

/**
 * Rechnet aus den eingegebenen Werten alle Maße aus.
 * - Gemessene Maße: Eingabe, sonst der Startwert aus der Modelldatei.
 * - Abgeleitete Maße: Formel `aus(m)`, außer Frank hat das Maß „gelöst“ und selbst eingetragen.
 * Abgeleitete Maße dürfen aufeinander aufbauen; die Reihenfolge in der Datei ist egal.
 */
export function werteBerechnen(masse, eingaben = {}, geloest = []) {
  const werte = {};
  const fehler = [];
  const frei = new Set(geloest);
  const offen = [];
  for (const m of masse) {
    const eingabe = eingaben[m.id];
    if (!istAbgeleitet(m)) {
      werte[m.id] = Number.isFinite(eingabe) ? eingabe : m.wert;
    } else if (frei.has(m.id) && Number.isFinite(eingabe)) {
      werte[m.id] = eingabe;
    } else {
      offen.push(m);
    }
  }
  for (let runde = 0; runde <= offen.length; runde++) {
    let geaendert = false;
    for (const m of offen) {
      let v;
      try {
        v = Number(m.aus(werte));
      } catch {
        v = NaN;
      }
      if (Number.isFinite(v) && v !== werte[m.id]) {
        werte[m.id] = v;
        geaendert = true;
      }
    }
    if (!geaendert) break;
  }
  for (const m of masse) {
    const v = werte[m.id];
    if (!Number.isFinite(v)) {
      fehler.push(
        istAbgeleitet(m)
          ? `${m.id} (${m.name}) lässt sich nicht berechnen. Bitte die Werte prüfen, aus denen es entsteht.`
          : `${m.id} (${m.name}) hat keinen gültigen Wert.`,
      );
      continue;
    }
    const min = m.min ?? 0;
    if (v < min) fehler.push(`${m.id} (${m.name}) ist ${zahlText(v)} und muss mindestens ${zahlText(min)} sein.`);
    if (m.max != null && v > m.max) fehler.push(`${m.id} (${m.name}) ist ${zahlText(v)} und darf höchstens ${zahlText(m.max)} sein.`);
    if (!istAbgeleitet(m) && min === 0 && v === 0 && m.nullErlaubt !== true)
      fehler.push(`${m.id} (${m.name}) darf nicht 0 sein.`);
  }
  return { werte, fehler };
}

/**
 * Bausteine für die Modelldatei. Grundregel: Jeder Grundkörper liegt in X und Y mittig um den
 * Ursprung und steht mit der Unterseite auf Z = 0 (dem Druckbett). Z zeigt nach oben.
 */
export function helfer(wasm) {
  const { Manifold, CrossSection } = wasm;
  const Q = QUALITAET;
  const spiegel = (teil, normale) => teil.add(teil.mirror(normale));
  const H = {
    Manifold,
    CrossSection,
    Q,
    /** Quader x × y × z, in X/Y mittig, Unterseite auf Z = 0. */
    quader: (x, y, z) => Manifold.cube([x, y, z], true).translate([0, 0, z / 2]),
    /** Zylinder mit Durchmesser d und Höhe h, Achse Z, Unterseite auf Z = 0. Optional oberer Durchmesser dOben (Kegel). */
    zylinder: (d, h, dOben) => Manifold.cylinder(h, d / 2, (dOben ?? d) / 2, Q),
    /** Kugel mit Durchmesser d um den Ursprung. */
    kugel: (d) => Manifold.sphere(d / 2, Q),
    /** Quader mit gerundeten senkrechten Kanten (Radius r), in X/Y mittig, auf Z = 0. */
    rundquader: (x, y, z, r) => H.rundrechteck(x, y, r).extrude(z),
    /** Quader, an dem alle Kanten mit Radius r gerundet sind, in X/Y mittig, auf Z = 0. */
    kissen: (x, y, z, r) => {
      const rr = Math.max(0.01, Math.min(r, x / 2, y / 2, z / 2));
      const ecken = [];
      for (const sx of [-1, 1]) for (const sy of [-1, 1]) for (const sz of [-1, 1])
        ecken.push(Manifold.sphere(rr, Q).translate([sx * (x / 2 - rr), sy * (y / 2 - rr), z / 2 + sz * (z / 2 - rr)]));
      return Manifold.hull(ecken);
    },
    /** Fläche: Rechteck x × y, mittig. */
    rechteck: (x, y) => CrossSection.square([x, y], true),
    /** Fläche: Rechteck mit gerundeten Ecken (Radius r), mittig. */
    rundrechteck: (x, y, r) => {
      const rr = Math.max(0, Math.min(r, x / 2 - 0.001, y / 2 - 0.001));
      if (rr <= 0) return CrossSection.square([x, y], true);
      return CrossSection.square([x - 2 * rr, y - 2 * rr], true).offset(rr, "Round", 2, Q);
    },
    /** Fläche: Kreis mit Durchmesser d. */
    kreis: (d) => CrossSection.circle(d / 2, Q),
    /** Fläche aus Eckpunkten [[x, y], …], gegen den Uhrzeigersinn. */
    profil: (punkte) => new CrossSection([punkte]),
    /** Fläche um die Höhe h nach oben ziehen (Unterseite auf Z = 0). */
    extrudiere: (flaeche, h) => flaeche.extrude(h),
    /** Fläche (rechts der Y-Achse gezeichnet, Y = Höhe) um die Z-Achse drehen. */
    drehkoerper: (flaeche, grad = 360) => flaeche.revolve(Q, grad),
    /** Mehrere Körper zu einem vereinen. */
    vereine: (...teile) => Manifold.union(teile.flat()),
    /** Vom ersten Körper alle weiteren abziehen (Bohrungen, Taschen, Ausschnitte). */
    schneide: (basis, ...abzuege) => (abzuege.flat().length ? basis.subtract(Manifold.union(abzuege.flat())) : basis),
    /** Körper plus sein Spiegelbild an der Ebene X = 0 (links/rechts gleich). */
    symX: (teil) => spiegel(teil, [1, 0, 0]),
    /** Körper plus sein Spiegelbild an der Ebene Y = 0 (vorn/hinten gleich). */
    symY: (teil) => spiegel(teil, [0, 1, 0]),
    /** Körper in allen vier Vierteln (gespiegelt an X = 0 und Y = 0), etwa vier Eckbohrungen. */
    symXY: (teil) => spiegel(spiegel(teil, [1, 0, 0]), [0, 1, 0]),
    /** Körper n-mal gleichmäßig um die Z-Achse verteilen (Lochkreis, Speichen). */
    kreismuster: (teil, n, startGrad = 0) =>
      Manifold.union(Array.from({ length: Math.max(1, Math.round(n)) }, (_, i) => teil.rotate([0, 0, startGrad + (360 * i) / Math.max(1, Math.round(n))]))),
    /** Körper n-mal im Abstand [dx, dy, dz] aufreihen. */
    reihe: (teil, n, schritt) =>
      Manifold.union(Array.from({ length: Math.max(1, Math.round(n)) }, (_, i) => teil.translate([schritt[0] * i, schritt[1] * i, (schritt[2] ?? 0) * i]))),
  };
  return H;
}

/** Wandelt einen Manifold-Körper in ein schlichtes Dreiecksnetz mit Kennzahlen um. */
export function netzAus(koerper) {
  const mesh = koerper.getMesh();
  const n = mesh.numProp;
  const vp = mesh.vertProperties;
  const anzahl = vp.length / n;
  const positionen = new Float32Array(anzahl * 3);
  const min = [Infinity, Infinity, Infinity];
  const max = [-Infinity, -Infinity, -Infinity];
  for (let i = 0; i < anzahl; i++) {
    for (let k = 0; k < 3; k++) {
      const v = vp[i * n + k];
      positionen[i * 3 + k] = v;
      if (v < min[k]) min[k] = v;
      if (v > max[k]) max[k] = v;
    }
  }
  const dreiecke = new Uint32Array(mesh.triVerts);
  let teile = 1;
  try {
    teile = koerper.decompose().length;
  } catch {
    teile = 1;
  }
  return {
    positionen,
    dreiecke,
    min,
    max,
    groesse: [max[0] - min[0], max[1] - min[1], max[2] - min[2]],
    volumen: koerper.volume(),
    teile,
  };
}

/** Baut das Modell aus der Modelldatei mit den gegebenen Werten. Wirft eine verständliche Meldung bei Fehlern. */
export function modellBauen(modul, wasm, werte) {
  if (typeof modul.bauen !== "function") throw new Error("In der Modelldatei fehlt die Funktion bauen(H, m).");
  const koerper = modul.bauen(helfer(wasm), werte);
  if (!koerper || typeof koerper.getMesh !== "function") throw new Error("bauen(H, m) muss einen Körper zurückgeben.");
  const zustand = typeof koerper.status === "function" ? koerper.status() : "NoError";
  if (zustand !== "NoError" && zustand !== 0) throw new Error(`Der Körper ist fehlerhaft (${zustand}).`);
  if (koerper.isEmpty()) throw new Error("Mit diesen Werten bleibt vom Modell nichts übrig. Bitte die Maße prüfen.");
  return netzAus(koerper);
}

/** Liest die Maßlinien der Modelldatei und wirft unbrauchbare Einträge weg. */
export function linienVon(modul, werte) {
  let roh = [];
  try {
    roh = typeof modul.linien === "function" ? modul.linien(werte) || [] : [];
  } catch {
    roh = [];
  }
  const punkt = (p) => Array.isArray(p) && p.length === 3 && p.every(Number.isFinite);
  return roh.filter((l) => l && typeof l.id === "string" && punkt(l.von) && punkt(l.nach) && (l.versatz == null || punkt(l.versatz)));
}

/** Länge einer Maßlinie. */
export function linienLaenge(l) {
  return Math.hypot(l.nach[0] - l.von[0], l.nach[1] - l.von[1], l.nach[2] - l.von[2]);
}
