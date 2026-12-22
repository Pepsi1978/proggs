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

/**
 * Eingabetext lesen: Komma oder Punkt, „mm“, „cm“ und Zoll sind erlaubt, dazu einfaches Rechnen („80/2“, „12,5+3“, „2x4“).
 * Die Einheit gilt für den ganzen Bruch davor (1/2" = 12,7 mm), auch als gemischte Zahl (1 1/2"). Liefert NaN, solange der Text
 * keine vollständige Rechnung ist.
 */
export function zahlLesen(text) {
  const t = String(text)
    .toLowerCase()
    .replace(/(\d+)\s+([1-9]\d*)\s*\/\s*(\d+)/g, (g, ganz, z, n) => (Number(z) < Number(n) ? `(${ganz}+${z}/${n})` : g))
    .replace(/\s|mm|°|stück/g, "")
    .replace(/,/g, ".")
    .replace(/[x×·]/g, "*")
    .replace(/[:÷]/g, "/")
    .replace(/[−–]/g, "-")
    .replace(/(\([^()]*\)|\d*\.?\d+(?:\/\d*\.?\d+)?)(cm|zoll|")/g, (_, n, e) => `(${n}*${e === "cm" ? 10 : 25.4})`);
  if (!/^[\d.+\-*/()]+$/.test(t)) return NaN;
  let i = 0;
  const summe = () => {
    let v = produkt();
    while (t[i] === "+" || t[i] === "-") v = t[i++] === "+" ? v + produkt() : v - produkt();
    return v;
  };
  const produkt = () => {
    let v = wert();
    while (t[i] === "*" || t[i] === "/") v = t[i++] === "*" ? v * wert() : v / wert();
    return v;
  };
  const wert = () => {
    if (t[i] === "-") return i++, -wert();
    if (t[i] === "(") {
      i++;
      const v = summe();
      return t[i++] === ")" ? v : NaN;
    }
    const m = /^(\d+\.?\d*|\.\d+)/.exec(t.slice(i));
    if (!m) return NaN;
    i += m[0].length;
    return Number(m[0]);
  };
  const v = summe();
  return i === t.length && Number.isFinite(v) ? v : NaN;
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
 * bei gleichem Zeitstempel der aus `neu`. Ein Stand besteht aus werte, gemessen, geloest, namen, zeiten und festgelegt
 * (mit „passt“ übernommene Schätzungen: gelten wie eingetragen, heißen im Handy aber nie „gemessen“).
 * So überschreibt keine Seite (diese Seite, der Helfer, Jarvis auf dem Handy) eine neuere Eingabe der anderen.
 */
export function zusammenfuehren(alt = {}, neu = {}) {
  const feld = (o, k) => (o[k] && typeof o[k] === "object" ? o[k] : {});
  const liste = (o, k) => (Array.isArray(o[k]) ? o[k] : []);
  const ids = new Set();
  for (const o of [alt, neu]) for (const id of [...Object.keys(feld(o, "werte")), ...Object.keys(feld(o, "zeiten")), ...liste(o, "gemessen"), ...liste(o, "geloest")]) ids.add(id);
  const aus = { werte: {}, gemessen: [], geloest: [], festgelegt: [], namen: {}, zeiten: {} };
  for (const id of ids) {
    const zAlt = Number(feld(alt, "zeiten")[id]) || 0, zNeu = Number(feld(neu, "zeiten")[id]) || 0;
    const kenntNeu = id in feld(neu, "werte") || id in feld(neu, "zeiten") || liste(neu, "gemessen").includes(id) || liste(neu, "geloest").includes(id);
    const q = zNeu > zAlt || (zNeu === zAlt && kenntNeu) ? neu : alt;
    const wert = feld(q, "werte")[id];
    if (Number.isFinite(wert)) aus.werte[id] = wert;
    if (liste(q, "gemessen").includes(id)) aus.gemessen.push(id);
    if (liste(q, "geloest").includes(id)) aus.geloest.push(id);
    if (liste(q, "festgelegt").includes(id)) aus.festgelegt.push(id);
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
// Gemerkte Zwischenergebnisse je Geometriekern und je geladener Modelldatei. Wird die Modelldatei geändert,
// lädt die Seite ein neues Modul und der Speicher beginnt leer: Eine nachgebesserte Figur erscheint sofort.
const GEMERKT = new WeakMap();

export function helfer(wasm, dateien = new Map(), modul = null) {
  const { Manifold, CrossSection } = wasm;
  const Q = QUALITAET;
  const spiegel = (teil, normale) => teil.add(teil.mirror(normale));
  const grenzen = (k) => {
    if (k?.istRohnetz) return k.grenzen();
    const b = k.boundingBox();
    return { min: [...b.min], max: [...b.max], groesse: [b.max[0] - b.min[0], b.max[1] - b.min[1], b.max[2] - b.min[2]] };
  };
  const H = {
    Manifold,
    CrossSection,
    Mesh: wasm.Mesh,
    Q,
    // ---- Runde Körper und freie Formen ----
    /** Ellipsoid mit den Durchmessern x, y, z, in X/Y mittig, Unterseite auf Z = 0. */
    ellipsoid: (x, y, z) => Manifold.sphere(0.5, { minAngle: 4, minEdgeLength: 0.3 / Math.max(x, y, z, 1) }).scale([x, y, z]).translate([0, 0, z / 2]),
    /** Kapsel (Zylinder mit Halbkugeln) vom Punkt a zum Punkt b mit Durchmesser d. */
    kapsel: (a, b, d) => Manifold.hull([Manifold.sphere(d / 2, Q).translate(a), Manifold.sphere(d / 2, Q).translate(b)]),
    /** Kleinste gewölbte Hülle um mehrere Körper (füllt den Raum dazwischen). */
    huelle: (...teile) => Manifold.hull(teile.flat()),
    /**
     * Körper aus Querschnitten in verschiedenen Höhen, etwa eine Computermaus: [{ z: 0, flaeche }, { z: 12, flaeche }, …].
     * Zwischen zwei Höhen entsteht die gewölbte Verbindung. Für nach außen gewölbte Querschnitte.
     */
    schichten: (ebenen) => {
      const sortiert = [...ebenen].sort((a, b) => a.z - b.z);
      const scheibe = (e) => e.flaeche.extrude(0.01).translate([0, 0, e.z]);
      const teile = [];
      for (let i = 0; i + 1 < sortiert.length; i++) teile.push(Manifold.hull([scheibe(sortiert[i]), scheibe(sortiert[i + 1])]));
      return Manifold.union(teile);
    },
    /**
     * Freie Form wie aus Knete: mehrere runde Grundformen, die weich ineinander übergehen (Figuren, Griffe, Tiere).
     * teile: [{ art: "kugel", m: [x, y, z], d }, { art: "ellipsoid", m, g: [dx, dy, dz] },
     *         { art: "kapsel", a: [x, y, z], b: [x, y, z], d, dEnde? }, { art: "quader", m, g: [x, y, z], r? }], je optional minus: true (weich abziehen).
     * weich: Breite des Übergangs in mm. fein: Kantenlänge des Netzes in mm (kleiner = glatter, langsamer).
     */
    knete: (teile, { weich = 2, fein } = {}) => {
      const k = Math.max(0.001, weich);
      const lo = [Infinity, Infinity, Infinity], hi = [-Infinity, -Infinity, -Infinity];
      const weite = (p, r) => {
        for (let i = 0; i < 3; i++) {
          lo[i] = Math.min(lo[i], p[i] - r[i]);
          hi[i] = Math.max(hi[i], p[i] + r[i]);
        }
      };
      const formen = teile.map((t) => {
        if (t.art === "kugel") {
          const r = t.d / 2;
          if (!t.minus) weite(t.m, [r, r, r]);
          return { minus: !!t.minus, f: (p) => Math.hypot(p[0] - t.m[0], p[1] - t.m[1], p[2] - t.m[2]) - r };
        }
        if (t.art === "ellipsoid") {
          const r = t.g.map((v) => v / 2), kl = Math.min(...r);
          if (!t.minus) weite(t.m, r);
          return { minus: !!t.minus, f: (p) => (Math.hypot((p[0] - t.m[0]) / r[0], (p[1] - t.m[1]) / r[1], (p[2] - t.m[2]) / r[2]) - 1) * kl };
        }
        if (t.art === "kapsel") {
          const ra = t.d / 2, rb = (t.dEnde ?? t.d) / 2;
          const ab = [t.b[0] - t.a[0], t.b[1] - t.a[1], t.b[2] - t.a[2]];
          const ll = ab[0] * ab[0] + ab[1] * ab[1] + ab[2] * ab[2] || 1e-9;
          if (!t.minus) {
            weite(t.a, [ra, ra, ra]);
            weite(t.b, [rb, rb, rb]);
          }
          return {
            minus: !!t.minus,
            f: (p) => {
              const ap = [p[0] - t.a[0], p[1] - t.a[1], p[2] - t.a[2]];
              const h = Math.min(1, Math.max(0, (ap[0] * ab[0] + ap[1] * ab[1] + ap[2] * ab[2]) / ll));
              return Math.hypot(ap[0] - ab[0] * h, ap[1] - ab[1] * h, ap[2] - ab[2] * h) - (ra + (rb - ra) * h);
            },
          };
        }
        if (t.art === "quader") {
          const r = Math.max(0, t.r || 0), halb = t.g.map((v) => Math.max(0, v / 2 - r));
          if (!t.minus) weite(t.m, t.g.map((v) => v / 2));
          return {
            minus: !!t.minus,
            f: (p) => {
              const q = [Math.abs(p[0] - t.m[0]) - halb[0], Math.abs(p[1] - t.m[1]) - halb[1], Math.abs(p[2] - t.m[2]) - halb[2]];
              return Math.hypot(Math.max(q[0], 0), Math.max(q[1], 0), Math.max(q[2], 0)) + Math.min(Math.max(q[0], q[1], q[2]), 0) - r;
            },
          };
        }
        throw new Error(`knete: unbekannte Form „${t.art}“ (erlaubt: kugel, ellipsoid, kapsel, quader).`);
      });
      if (!Number.isFinite(lo[0])) throw new Error("knete: Es braucht mindestens eine Form ohne minus.");
      const smin = (a, b) => {
        const h = Math.max(k - Math.abs(a - b), 0) / k;
        return Math.min(a, b) - (h * h * k) / 4;
      };
      const sdf = (p) => {
        let d = Infinity;
        for (const s of formen) if (!s.minus) d = d === Infinity ? s.f(p) : smin(d, s.f(p));
        for (const s of formen) if (s.minus) d = -smin(-d, s.f(p));
        return -d;
      };
      const rand = k + 1;
      const groesste = Math.max(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]);
      const kante = fein ?? Math.min(2.5, Math.max(0.5, groesste / 80));
      return Manifold.levelSet(sdf, { min: lo.map((v) => v - rand), max: hi.map((v) => v + rand) }, kante, 0);
    },
    /** Schneidet unten `tiefe` mm ab und stellt den Körper auf Z = 0: ergibt eine ebene Standfläche für den Druck. */
    standflaeche: (koerper, tiefe = 0) => {
      const g = grenzen(koerper);
      const hoch = koerper.translate([-(g.min[0] + g.max[0]) / 2, -(g.min[1] + g.max[1]) / 2, -g.min[2] - tiefe]);
      return tiefe > 0 ? hoch.trimByPlane([0, 0, 1], 0) : hoch;
    },
    /** Größe eines Körpers: { min, max, groesse: [x, y, z] }. */
    grenzen,
    /** Skaliert gleichmäßig, bis das genannte Maß stimmt: skaliereAuf(k, { z: m.A }) macht den Körper m.A hoch. */
    skaliereAuf: (koerper, ziel) => {
      if (koerper?.istRohnetz) return koerper.skaliereAuf(ziel);
      const g = grenzen(koerper).groesse;
      const achse = ["x", "y", "z"].findIndex((a) => Number.isFinite(ziel[a]));
      if (achse < 0 || !(g[achse] > 0)) throw new Error("skaliereAuf: Bitte x, y oder z angeben.");
      return koerper.scale(ziel[["x", "y", "z"][achse]] / g[achse]);
    },
    /**
     * Fertiges Netz aus dem Projektordner (in modell.mjs mit `export const netzDatei = "figur.stl"` angemeldet).
     * Liefert ein Rohnetz: .drehe([gx, gy, gz]), .skaliereAuf({ z }), .stelleAuf(), .alsKoerper(H) für Schnitte und Bohrungen.
     */
    datei: (name) => {
      const n = name ?? dateien.keys().next().value;
      const roh = dateien.get(n);
      if (!roh) throw new Error(`Die Netzdatei ${n ? `„${n}“ ` : ""}fehlt im Projektordner oder ist nicht mit netzDatei angemeldet.`);
      return new Rohnetz(roh.positionen, roh.dreiecke);
    },
    /**
     * Merkt sich ein aufwendiges Zwischenergebnis (etwa eine Knete-Figur in Grundgröße), damit beim Ändern
     * eines Maßes nur noch skaliert wird: H.merke("figur", () => H.knete([...])).
     */
    merke: (schluessel, erzeuge) => {
      const jeKern = GEMERKT.get(wasm) ?? GEMERKT.set(wasm, new WeakMap()).get(wasm);
      const anker = modul ?? wasm;
      const speicher = jeKern.get(anker) ?? jeKern.set(anker, new Map()).get(anker);
      if (!speicher.has(schluessel)) speicher.set(schluessel, erzeuge());
      return speicher.get(schluessel);
    },
    // ---- Grundkörper ----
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

/**
 * Ein fertiges Dreiecksnetz aus einer Datei (STL oder OBJ), etwa eine aus Fotos erzeugte Figur. Es muss nicht
 * geschlossen sein; für Schnitte und Bohrungen wandelt .alsKoerper(H) es in einen Körper um (nur wenn es geschlossen ist).
 */
export class Rohnetz {
  constructor(positionen, dreiecke) {
    this.positionen = positionen;
    this.dreiecke = dreiecke;
    this.istRohnetz = true;
  }
  grenzen() {
    const min = [Infinity, Infinity, Infinity], max = [-Infinity, -Infinity, -Infinity];
    const p = this.positionen;
    for (let i = 0; i < p.length; i += 3) for (let k = 0; k < 3; k++) {
      if (p[i + k] < min[k]) min[k] = p[i + k];
      if (p[i + k] > max[k]) max[k] = p[i + k];
    }
    return { min, max, groesse: [max[0] - min[0], max[1] - min[1], max[2] - min[2]] };
  }
  mit(f) {
    const p = this.positionen, q = new Float32Array(p.length);
    for (let i = 0; i < p.length; i += 3) {
      const r = f(p[i], p[i + 1], p[i + 2]);
      q[i] = r[0];
      q[i + 1] = r[1];
      q[i + 2] = r[2];
    }
    return new Rohnetz(q, this.dreiecke);
  }
  skaliere(f) {
    return this.mit((x, y, z) => [x * f, y * f, z * f]);
  }
  verschiebe(v) {
    return this.mit((x, y, z) => [x + v[0], y + v[1], z + v[2]]);
  }
  /** Dreht nacheinander um X, Y und Z (Grad). Aus Fotos erzeugte Netze stehen oft mit Y nach oben: drehe([90, 0, 0]). */
  drehe(grad) {
    const [a, b, c] = grad.map((g) => (g * Math.PI) / 180);
    const [ca, sa, cb, sb, cc, sc] = [Math.cos(a), Math.sin(a), Math.cos(b), Math.sin(b), Math.cos(c), Math.sin(c)];
    return this.mit((x, y, z) => {
      const y1 = y * ca - z * sa, z1 = y * sa + z * ca;
      const x2 = x * cb + z1 * sb, z2 = -x * sb + z1 * cb;
      return [x2 * cc - y1 * sc, x2 * sc + y1 * cc, z2];
    });
  }
  /** Skaliert gleichmäßig, bis das genannte Maß stimmt: { x }, { y } oder { z }. */
  skaliereAuf(ziel) {
    const g = this.grenzen().groesse;
    const achse = ["x", "y", "z"].findIndex((a) => Number.isFinite(ziel[a]));
    if (achse < 0 || !(g[achse] > 0)) throw new Error("skaliereAuf: Bitte x, y oder z angeben.");
    return this.skaliere(ziel[["x", "y", "z"][achse]] / g[achse]);
  }
  /** Legt das Netz in X/Y mittig um den Ursprung und stellt es auf Z = 0. */
  stelleAuf() {
    const g = this.grenzen();
    return this.verschiebe([-(g.min[0] + g.max[0]) / 2, -(g.min[1] + g.max[1]) / 2, -g.min[2]]);
  }
  /** Wandelt in einen Körper um (für H.schneide, H.vereine …). Geht nur mit einem geschlossenen Netz. */
  alsKoerper(H) {
    try {
      const mesh = new H.Mesh({ numProp: 3, vertProperties: this.positionen, triVerts: this.dreiecke });
      mesh.merge?.();
      const k = new H.Manifold(mesh);
      if (k.isEmpty()) throw new Error("leer");
      return k;
    } catch {
      throw new Error("Das Netz ist nicht geschlossen und lässt sich deshalb nur drehen und skalieren, nicht schneiden oder bohren.");
    }
  }
}

/** Liest eine STL-Datei (binär oder Text) oder OBJ-Datei in ein Netz mit gemeinsamen Eckpunkten. */
export function netzLesen(name, puffer) {
  const bytes = new Uint8Array(puffer);
  const punkte = [], dreiecke = [];
  const kennung = new Map();
  const punkt = (x, y, z) => {
    const s = `${Math.round(x * 1e4)},${Math.round(y * 1e4)},${Math.round(z * 1e4)}`;
    let i = kennung.get(s);
    if (i === undefined) {
      i = punkte.length / 3;
      kennung.set(s, i);
      punkte.push(x, y, z);
    }
    return i;
  };
  const dreieck = (a, b, c) => {
    if (a !== b && b !== c && a !== c) dreiecke.push(a, b, c);
  };
  if (/\.obj$/i.test(name)) {
    const ecken = [];
    for (const zeile of new TextDecoder().decode(bytes).split(/\r?\n/)) {
      const t = zeile.trim().split(/\s+/);
      if (t[0] === "v") ecken.push([Number(t[1]), Number(t[2]), Number(t[3])]);
      else if (t[0] === "f") {
        const idx = t.slice(1).map((s) => {
          const n = parseInt(s, 10);
          const e = ecken[n < 0 ? ecken.length + n : n - 1];
          if (!e) throw new Error("Die OBJ-Datei ist beschädigt.");
          return punkt(e[0], e[1], e[2]);
        });
        for (let i = 1; i + 1 < idx.length; i++) dreieck(idx[0], idx[i], idx[i + 1]);
      }
    }
  } else {
    const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    const anzahl = bytes.length >= 84 ? dv.getUint32(80, true) : 0;
    const binaer = () => {
      for (let t = 0; t < anzahl; t++) {
        const o = 84 + t * 50 + 12;
        const e = [0, 1, 2].map((k) => punkt(dv.getFloat32(o + k * 12, true), dv.getFloat32(o + k * 12 + 4, true), dv.getFloat32(o + k * 12 + 8, true)));
        dreieck(e[0], e[1], e[2]);
      }
    };
    if (anzahl > 0 && 84 + anzahl * 50 === bytes.length) binaer();
    else {
      let e = [];
      for (const zeile of new TextDecoder("latin1").decode(bytes).split(/\r?\n/)) {
        const t = zeile.trim().split(/\s+/);
        if (t[0]?.toLowerCase() !== "vertex" || t.length < 4) continue;
        e.push(punkt(Number(t[1]), Number(t[2]), Number(t[3])));
        if (e.length === 3) {
          dreieck(e[0], e[1], e[2]);
          e = [];
        }
      }
      // Kein ASCII-Text, aber binär mit Füllbytes am Ende (manche Exporter): trotzdem binär lesen.
      if (!dreiecke.length && anzahl > 0 && 84 + anzahl * 50 <= bytes.length) {
        punkte.length = 0;
        kennung.clear();
        binaer();
      }
    }
  }
  if (!dreiecke.length || punkte.some((v) => !Number.isFinite(v))) throw new Error(`Die Netzdatei „${name}“ enthält kein lesbares Dreiecksnetz (erlaubt: STL, OBJ).`);
  return { positionen: new Float32Array(punkte), dreiecke: new Uint32Array(dreiecke) };
}

/** Lädt die in der Modelldatei angemeldeten Netzdateien. `lade(name)` liefert den Inhalt als ArrayBuffer. */
export async function dateienLaden(modul, lade) {
  const namen = [modul.netzDatei, ...(Array.isArray(modul.netzDateien) ? modul.netzDateien : [])].filter((n) => typeof n === "string" && n);
  const dateien = new Map();
  for (const name of namen) {
    if (!/^[\w .\-äöüÄÖÜß]+\.(stl|obj)$/i.test(name)) throw new Error(`Netzdatei „${name}“: Nur STL- oder OBJ-Dateien direkt im Projektordner sind erlaubt.`);
    dateien.set(name, netzLesen(name, await lade(name)));
  }
  return dateien;
}

function netzAusRoh(roh) {
  const g = roh.grenzen();
  const p = roh.positionen, t = roh.dreiecke;
  let v6 = 0;
  for (let i = 0; i < t.length; i += 3) {
    const a = t[i] * 3, b = t[i + 1] * 3, c = t[i + 2] * 3;
    v6 += p[a] * (p[b + 1] * p[c + 2] - p[b + 2] * p[c + 1]) - p[a + 1] * (p[b] * p[c + 2] - p[b + 2] * p[c]) + p[a + 2] * (p[b] * p[c + 1] - p[b + 1] * p[c]);
  }
  return { positionen: roh.positionen, dreiecke: roh.dreiecke, min: g.min, max: g.max, groesse: g.groesse, volumen: Math.abs(v6) / 6, teile: 1 };
}

/** Baut das Modell aus der Modelldatei mit den gegebenen Werten. Wirft eine verständliche Meldung bei Fehlern. */
export function modellBauen(modul, wasm, werte, dateien = new Map()) {
  if (typeof modul.bauen !== "function") throw new Error("In der Modelldatei fehlt die Funktion bauen(H, m).");
  let koerper;
  try {
    koerper = modul.bauen(helfer(wasm, dateien, modul), werte);
  } catch (e) {
    // Meldungen des Geometriekerns sind englisch und sagen Frank nichts: übersetzen (Original in cause), eigene deutsche Meldungen durchlassen.
    // TypeError und BindingError sind Fehler in modell.mjs, kein falsches Maß: Der Assistent braucht den Wortlaut.
    if (!["TypeError", "BindingError"].includes(e?.name) && /manifold|cross.?section|invalid|finite|parameter|memory|unreachable|out of bounds/i.test(e?.message || ""))
      throw new Error("Diese Maße passen nicht zusammen: Ein Teil des Körpers bekäme eine Größe von null oder weniger. Bitte den zuletzt geänderten Wert prüfen.", { cause: e });
    throw e;
  }
  if (koerper?.istRohnetz) {
    if (!koerper.dreiecke.length) throw new Error("Das Netz ist leer.");
    return netzAusRoh(koerper);
  }
  if (!koerper || typeof koerper.getMesh !== "function") throw new Error("bauen(H, m) muss einen Körper zurückgeben.");
  const zustand = typeof koerper.status === "function" ? koerper.status() : "NoError";
  if (zustand !== "NoError" && zustand !== 0) throw new Error(`Der Körper ist fehlerhaft (${zustand}).`);
  if (koerper.isEmpty()) throw new Error("Mit diesen Werten bleibt vom Modell nichts übrig. Bitte die Maße prüfen.");
  return netzAus(koerper);
}

/**
 * Liest die Maßlinien der Modelldatei und wirft unbrauchbare Einträge weg. Die Modelldatei bekommt als
 * zweite Angabe die Grenzen des gebauten Körpers ({ min, max, groesse }), nützlich bei freien Formen.
 */
export function linienVon(modul, werte, netz = null) {
  let roh = [];
  try {
    const grenzen = netz ? { min: [...netz.min], max: [...netz.max], groesse: [...netz.groesse] } : null;
    roh = typeof modul.linien === "function" ? modul.linien(werte, grenzen) || [] : [];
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

/** Normalen aller Dreiecke (Länge 1) und ihre Flächen. */
function dreiecksNormalen({ positionen: p, dreiecke: t }) {
  const n = t.length / 3, normal = new Float32Array(n * 3), flaeche = new Float32Array(n);
  for (let i = 0; i < n; i++) {
    const a = t[i * 3] * 3, b = t[i * 3 + 1] * 3, c = t[i * 3 + 2] * 3;
    const ux = p[b] - p[a], uy = p[b + 1] - p[a + 1], uz = p[b + 2] - p[a + 2];
    const vx = p[c] - p[a], vy = p[c + 1] - p[a + 1], vz = p[c + 2] - p[a + 2];
    const x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx, l = Math.hypot(x, y, z);
    flaeche[i] = l / 2;
    if (l > 0) normal.set([x / l, y / l, z / l], i * 3);
  }
  return { normal, flaeche };
}

/**
 * Netz für die Anzeige: je Dreiecksecke eine Normale. Flächen, die in flachem Winkel (unter `grad`) aneinanderstoßen,
 * erscheinen rund, echte Kanten bleiben scharf. Dazu die Kanten als Linienpaare (bei sehr feinen Netzen leer).
 */
export function anzeigeNetz(netz, grad = 30) {
  const { positionen: p, dreiecke: t } = netz;
  const { normal, flaeche } = dreiecksNormalen(netz);
  const nT = t.length / 3, nP = p.length / 3, grenze = Math.cos((grad * Math.PI) / 180);
  const start = new Uint32Array(nP + 1);
  for (let i = 0; i < t.length; i++) start[t[i] + 1]++;
  for (let i = 0; i < nP; i++) start[i + 1] += start[i];
  const fuell = start.slice(0, nP), nachbar = new Uint32Array(t.length);
  for (let i = 0; i < t.length; i++) nachbar[fuell[t[i]]++] = (i / 3) | 0;
  const punkte = new Float32Array(nT * 9), normalen = new Float32Array(nT * 9);
  for (let i = 0; i < nT; i++) {
    const nx = normal[i * 3], ny = normal[i * 3 + 1], nz = normal[i * 3 + 2];
    for (let k = 0; k < 3; k++) {
      const v = t[i * 3 + k], o = i * 9 + k * 3;
      let x = 0, y = 0, z = 0;
      for (let q = start[v]; q < start[v + 1]; q++) {
        const d = nachbar[q], mx = normal[d * 3], my = normal[d * 3 + 1], mz = normal[d * 3 + 2];
        if (nx * mx + ny * my + nz * mz < grenze) continue;
        x += mx * flaeche[d];
        y += my * flaeche[d];
        z += mz * flaeche[d];
      }
      const l = Math.hypot(x, y, z);
      punkte.set([p[v * 3], p[v * 3 + 1], p[v * 3 + 2]], o);
      normalen.set(l > 0 ? [x / l, y / l, z / l] : [nx, ny, nz], o);
    }
  }
  const kanten = [];
  if (nT <= 300000) {
    const erste = new Map();
    const strecke = (a, b) => kanten.push(p[a * 3], p[a * 3 + 1], p[a * 3 + 2], p[b * 3], p[b * 3 + 1], p[b * 3 + 2]);
    for (let i = 0; i < nT; i++)
      for (let k = 0; k < 3; k++) {
        const a = t[i * 3 + k], b = t[i * 3 + ((k + 1) % 3)], s = Math.min(a, b) * nP + Math.max(a, b);
        const d = erste.get(s);
        if (d === undefined) erste.set(s, i);
        else {
          erste.delete(s);
          if (normal[i * 3] * normal[d * 3] + normal[i * 3 + 1] * normal[d * 3 + 1] + normal[i * 3 + 2] * normal[d * 3 + 2] < grenze) strecke(a, b);
        }
      }
    for (const s of erste.keys()) strecke(Math.floor(s / nP), s % nP); // offene Ränder
  }
  return { punkte, normalen, kanten: new Float32Array(kanten) };
}

/** Bis zu dieser wirksamen Breite (mm) druckt der CORE One eine nach unten zeigende Fläche ohne Stützen sauber (Quadrat bis 6 × 6 mm). */
const FREI_GEDRUCKT = 3;

/**
 * Sucht Flächen, die flacher als etwa 30 Grad über dem Druckbett nach unten zeigen und nicht aufliegen; steilere druckt der
 * CORE One mit feinen Schichten frei. Gemessen wird am Modell selbst, nicht am G-Code: Dort zählt auch die Lage über der
 * eigenen Füllung als Brücke, obwohl nichts in der Luft hängt. Liefert je Dreieck ein Kennzeichen und die Stellen, die ohne
 * Stützen durchhängen (`kritisch`: flaeche in mm², breite = wirksame Breite, hoehe über dem Bett).
 */
export function ueberhaenge(netz) {
  const { positionen: p, dreiecke: t } = netz;
  const { normal, flaeche } = dreiecksNormalen(netz);
  const nT = t.length / 3, nP = p.length / 3, unten = netz.min[2] + 0.3, zeichen = new Uint8Array(nT);
  const eltern = Int32Array.from({ length: nP }, (_, i) => i);
  const wurzel = (i) => {
    while (eltern[i] !== i) i = eltern[i] = eltern[eltern[i]];
    return i;
  };
  const frei = [];
  for (let i = 0; i < nT; i++) {
    if (normal[i * 3 + 2] > -0.85) continue;
    const a = t[i * 3], b = t[i * 3 + 1], c = t[i * 3 + 2];
    if (Math.max(p[a * 3 + 2], p[b * 3 + 2], p[c * 3 + 2]) <= unten) continue;
    frei.push(i);
    eltern[wurzel(b)] = wurzel(a);
    eltern[wurzel(c)] = wurzel(a);
  }
  const stellen = new Map(), rand = new Map();
  for (const i of frei) {
    const w = wurzel(t[i * 3]);
    const s = stellen.get(w) ?? stellen.set(w, { flaeche: 0, umfang: 0, unten: Infinity, dreiecke: [] }).get(w);
    s.flaeche += flaeche[i];
    s.dreiecke.push(i);
    for (let k = 0; k < 3; k++) {
      const a = t[i * 3 + k], b = t[i * 3 + ((k + 1) % 3)], e = Math.min(a, b) * nP + Math.max(a, b);
      s.unten = Math.min(s.unten, p[a * 3 + 2]);
      if (!rand.delete(e)) rand.set(e, [s, Math.hypot(p[a * 3] - p[b * 3], p[a * 3 + 1] - p[b * 3 + 1], p[a * 3 + 2] - p[b * 3 + 2])]);
    }
  }
  for (const [s, lang] of rand.values()) s.umfang += lang;
  // Wirksame Breite = 2 · Fläche / Umfang: bei einem schmalen Streifen oder Ring genau dessen Breite, egal wie weit er reicht.
  const kritisch = [...stellen.values()]
    .map((s) => ({ ...s, breite: (2 * s.flaeche) / (s.umfang || 1), hoehe: s.unten - netz.min[2] }))
    .filter((s) => s.breite > FREI_GEDRUCKT && s.flaeche > 20)
    .sort((a, b) => b.flaeche - a.flaeche);
  for (const s of kritisch) for (const i of s.dreiecke) zeichen[i] = 1;
  return { zeichen, kritisch };
}

/**
 * Freier Platz für ein Maßschild (Breite b, Höhe h) an der Linie von a nach e in Bildpunkten: erst auf der Linie, dann daneben,
 * ohne ein Schild aus `belegt` zu überdecken und innerhalb von `rahmen` [x0, y0, x1, y1]. Liefert { x, y, b, h } (linke obere
 * Ecke); ist nirgends Platz, die Stelle mit der kleinsten Überdeckung.
 */
export function schildPlatz(a, e, b, h, belegt, rahmen) {
  const dx = e[0] - a[0], dy = e[1] - a[1], lang = Math.hypot(dx, dy) || 1;
  const nx = -dy / lang, ny = dx / lang;
  const quer = Math.abs(nx) * b * 0.5 + Math.abs(ny) * h * 0.5 + 3;
  let best = null, wenigste = Infinity;
  // Kurze Linien verdeckt ihr eigenes Schild: gleich daneben anfangen.
  const kurz = lang < Math.abs(dx / lang) * b + Math.abs(dy / lang) * h + 14;
  for (const seite of kurz ? [1, -1, 2, -2, 3, -3, 4, -4, 5, -5, 0] : [0, 1, -1, 2, -2, 3, -3, 4, -4, 5, -5])
    for (const t of [0.5, 0.35, 0.65, 0.2, 0.8]) {
      const x = Math.min(rahmen[2] - b, Math.max(rahmen[0], a[0] + dx * t + nx * quer * seite * 1.05 - b / 2));
      const y = Math.min(rahmen[3] - h, Math.max(rahmen[1], a[1] + dy * t + ny * quer * seite * 1.05 - h / 2));
      let ueber = 0;
      for (const r of belegt) ueber += Math.max(0, Math.min(x + b, r.x + r.b) - Math.max(x, r.x) + 2) * Math.max(0, Math.min(y + h, r.y + r.h) - Math.max(y, r.y) + 2);
      if (ueber < wenigste) {
        wenigste = ueber;
        best = { x, y, b, h };
      }
      if (ueber === 0) return best;
    }
  return best;
}
