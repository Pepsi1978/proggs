// Seite des CAD Skills: schwenkbares Modell, beschriftete Maßlinien, Maßfelder und Übergabe an PrusaSlicer.
import * as THREE from "three";
import { OrbitControls } from "three/addons/OrbitControls.js";
import Module from "./vendor/manifold.js";
import { anzeigeNetz, dateienLaden, eingabenFuer, istAbgeleitet, linienVon, modellBauen, schildPlatz, ueberhaenge, werteBerechnen, zahlLesen, zahlText, zusammenfuehren } from "./kern.js";

const $ = (id) => document.getElementById(id);
const neu = (tag, klasse, text) => {
  const e = document.createElement(tag);
  if (klasse) e.className = klasse;
  if (text != null) e.textContent = text;
  return e;
};

const z = {
  stand: null,
  modul: null,
  dateien: new Map(), // fertige Netze aus dem Projektordner (netzDatei in der Modelldatei)
  wasm: null,
  bauten: 0,
  eingaben: {},
  gemessen: new Set(),
  geloest: new Set(),
  festgelegt: new Set(), // mit „passt“ übernommene Schätzungen: gelten, sind aber nicht gemessen
  namen: {}, // Buchstabe → Name des Maßes zum Zeitpunkt der Eingabe
  zeiten: {}, // Buchstabe → Zeitpunkt der letzten Eingabe (Millisekunden); der neuere Stand gewinnt beim Abgleich
  verlauf: [], // je Schritt das eine geänderte Maß mit seinem früheren Stand, für „Rückgängig“
  gesichert: true, // false, solange der Helfer die letzte Eingabe noch nicht bestätigt hat
  vomHandy: [], // Buchstaben, die beim letzten Abgleich aus Jarvis übernommen wurden
  werte: {},
  netz: null,
  ueber: null,
  fehler: [],
  ersteAnsicht: true,
  bestaetigt: false,
  sendet: false,
  ergebnis: null,
  getrennt: false,
  aktiv: null, // hervorgehoben: das gewählte Maß, sonst das unter dem Mauszeiger
  gewaehlt: null, // fest gewählt (Häkchen, Zeile, Feld oder Schild): Am Modell steht dann nur dieses Maß, bis Frank es abwählt
};

const NAMEN = {
  fill_density: "Füllung",
  fill_pattern: "Füllmuster",
  layer_height: "Schichthöhe",
  brim_type: "Rand, Art",
  top_solid_layers: "Deckschichten",
  bottom_solid_layers: "Bodenschichten",
  ironing: "Bügeln",
  seam_position: "Naht",
  elefant_foot_compensation: "Elefantenfuß-Ausgleich",
  xy_size_compensation: "XY-Ausgleich",
};
/** Diese Werte stehen schon als Auswahl oder in eigenen Zeilen. */
const SCHON_GEZEIGT = new Set(["support_material", "support_material_auto", "support_material_buildplate_only", "brim_width", "brim_type", "fill_density", "fill_pattern"]);

// ------------------------------------------------------------------------------------------------
// 3D-Ansicht: Parallelprojektion wie in CAD-Programmen, damit Längen in jeder Ansicht unverzerrt sind.
// Gezeichnet wird nur, wenn sich etwas ändert.
// ------------------------------------------------------------------------------------------------
const buehne = $("buehne");
const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
renderer.localClippingEnabled = true;
buehne.prepend(renderer.domElement);
const szene = new THREE.Scene();
const kamera = new THREE.OrthographicCamera(-1, 1, 1, -1, -1000, 5000);
kamera.up.set(0, 0, 1);
const steuerung = new OrbitControls(kamera, renderer.domElement);
steuerung.zoomToCursor = true; // das Rad holt die Stelle unter dem Mauszeiger heran
steuerung.addEventListener("change", zeichnen);
steuerung.addEventListener("start", () => {
  flug = null;
  for (const k of document.querySelectorAll("#ansichtsknoepfe button")) k.classList.remove("an");
  $("bedienung").hidden = true;
});
szene.add(new THREE.HemisphereLight(0xffffff, 0x9aa3b2, 1.5));
// Das Licht wandert mit der Kamera: So ist jede Seite gleich gut zu sehen, auch hinten und unten.
const licht = new THREE.DirectionalLight(0xffffff, 1.9);
szene.add(licht, licht.target);
const modellGruppe = new THREE.Group();
const bettGruppe = new THREE.Group();
const linienGruppe = new THREE.Group();
szene.add(bettGruppe, modellGruppe, linienGruppe);
const schnitt = new THREE.Plane(new THREE.Vector3(-1, 0, 0), 0);
/** Je Maßlinie: id, Endpunkte a und b der (weggeschobenen) Linie, von und nach am Körper, Schild. */
let massLinien = [];
let halb = 50; // halbe Bildhöhe in mm bei Zoom 1

let gezeichnet = 0;
function zeichnen() {
  if (gezeichnet) return;
  gezeichnet = requestAnimationFrame(() => {
    gezeichnet = 0;
    if (flug) fliegen();
    const r = new THREE.Vector3().subVectors(kamera.position, steuerung.target).normalize();
    const oben = new THREE.Vector3(0, 1, 0).applyQuaternion(kamera.quaternion), rechts = new THREE.Vector3(1, 0, 0).applyQuaternion(kamera.quaternion);
    licht.position.copy(steuerung.target).addScaledVector(r, 1).addScaledVector(oben, 0.55).addScaledVector(rechts, 0.35);
    licht.target.position.copy(steuerung.target);
    renderer.render(szene, kamera);
    schilderStellen();
    if (flug) zeichnen();
  });
}

function groesseAnpassen() {
  const b = buehne.clientWidth, h = buehne.clientHeight;
  if (!b || !h) return;
  renderer.setSize(b, h, false);
  kamera.left = (-halb * b) / h;
  kamera.right = (halb * b) / h;
  kamera.top = halb;
  kamera.bottom = -halb;
  kamera.updateProjectionMatrix();
  zeichnen();
}
new ResizeObserver(groesseAnpassen).observe(buehne);

function leeren(gruppe) {
  for (const kind of [...gruppe.children]) {
    gruppe.remove(kind);
    kind.geometry?.dispose();
    for (const m of [kind.material].flat()) m?.dispose();
  }
}

const FARBE = { koerper: [0.52, 0.69, 0.87], ueberhang: [0.9, 0.27, 0.22] };

function szeneAktualisieren() {
  leeren(modellGruppe);
  leeren(bettGruppe);
  const n = z.netz;
  if (!n) return zeichnen();
  z.ueber = ueberhaenge(n);
  const stuetzenAn = z.stand?.druck && z.stand.druck.stuetzen !== "aus";
  $("ueberhangWahl").hidden = !z.ueber.kritisch.length || stuetzenAn;
  const rot = !$("ueberhangWahl").hidden && $("ueberhangZeigen").checked;

  const { punkte, normalen, kanten } = anzeigeNetz(n);
  const geo = new THREE.BufferGeometry();
  geo.setAttribute("position", new THREE.BufferAttribute(punkte, 3));
  geo.setAttribute("normal", new THREE.BufferAttribute(normalen, 3));
  const farben = new Float32Array(punkte.length);
  for (let i = 0; i < farben.length; i += 3) farben.set(rot && z.ueber.zeichen[(i / 9) | 0] ? FARBE.ueberhang : FARBE.koerper, i);
  geo.setAttribute("color", new THREE.BufferAttribute(farben, 3));
  const ebenen = schnittStellen();
  modellGruppe.add(new THREE.Mesh(geo, new THREE.MeshStandardMaterial({ vertexColors: true, roughness: 0.7, metalness: 0, clippingPlanes: ebenen, polygonOffset: true, polygonOffsetFactor: 1, polygonOffsetUnits: 1 })));
  // Innenseiten in einer ruhigen Farbe: Beim Schnitt wirkt das Teil dadurch gefüllt.
  if (ebenen.length) modellGruppe.add(new THREE.Mesh(geo.clone(), new THREE.MeshBasicMaterial({ color: 0xf0a35e, side: THREE.BackSide, clippingPlanes: ebenen })));
  if (kanten.length) {
    const k = new THREE.BufferGeometry();
    k.setAttribute("position", new THREE.BufferAttribute(kanten, 3));
    modellGruppe.add(new THREE.LineSegments(k, new THREE.LineBasicMaterial({ color: 0x1e2c42, clippingPlanes: ebenen })));
  }

  // Druckbett als Raster unter dem Modell (10-mm-Kästchen, Rand kräftiger), damit die Größe sofort einzuschätzen ist.
  const bett = z.stand?.bett || { x: 250, y: 220 };
  const cx = (n.min[0] + n.max[0]) / 2, cy = (n.min[1] + n.max[1]) / 2, z0 = n.min[2] - 0.02;
  const raster = (p, deckkraft) => {
    const g = new THREE.BufferGeometry();
    g.setAttribute("position", new THREE.Float32BufferAttribute(p, 3));
    bettGruppe.add(new THREE.LineSegments(g, new THREE.LineBasicMaterial({ color: 0x808898, transparent: true, opacity: deckkraft })));
  };
  const p = [], bx = bett.x / 2, by = bett.y / 2;
  for (let x = -bx; x <= bx + 1e-6; x += 10) p.push(cx + x, cy - by, z0, cx + x, cy + by, z0);
  for (let y = -by; y <= by + 1e-6; y += 10) p.push(cx - bx, cy + y, z0, cx + bx, cy + y, z0);
  raster(p, 0.22);
  raster([cx - bx, cy - by, z0, cx + bx, cy - by, z0, cx + bx, cy - by, z0, cx + bx, cy + by, z0, cx + bx, cy + by, z0, cx - bx, cy + by, z0, cx - bx, cy + by, z0, cx - bx, cy - by, z0], 0.8);

  linienBauen();
  if (z.ersteAnsicht) {
    z.ersteAnsicht = false;
    blick("schraeg", true);
  }
  zeichnen();
}

/** Schnittebene nach Auswahl und Regler; leer, wenn kein Schnitt gewählt ist. */
function schnittStellen() {
  const achse = $("schnittAchse").value, n = z.netz;
  $("schnittLage").hidden = achse === "";
  if (achse === "" || !n) return [];
  const k = Number(achse), t = Number($("schnittLage").value) / 1000;
  // „von vorn“ schneidet bei kleinen Y-Werten weg, die beiden anderen bei großen X- bzw. Z-Werten.
  const seite = k === 1 ? 1 : -1, lage = seite > 0 ? n.min[k] + t * n.groesse[k] : n.max[k] - t * n.groesse[k];
  schnitt.normal.set(0, 0, 0).setComponent(k, seite);
  schnitt.constant = -seite * lage;
  return [schnitt];
}

/** Art eines Maßes für Farbe und Text: gemessen, geschaetzt oder berechnet. */
function massArt(m, a = aktiv()) {
  if (istAbgeleitet(m)) return a.geloest.has(m.id) ? "gemessen" : "berechnet";
  return a.gemessen.has(m.id) ? "gemessen" : "geschaetzt";
}

function linienBauen() {
  const alle = linienVon(z.modul, z.werte, z.netz);
  $("schilder").textContent = "";
  massLinien = [];
  for (const l of alle) {
    const m = z.modul.masse.find((x) => x.id === l.id);
    if (!m) continue;
    const v = new THREE.Vector3(...(l.versatz || [0, 0, 0]));
    const von = new THREE.Vector3(...l.von), nach = new THREE.Vector3(...l.nach);
    const schild = neu("button", "schild");
    schild.type = "button";
    schild.tabIndex = -1; // mit der Tastatur geht es über die Felder
    schild.dataset.id = l.id;
    schild.title = m.name;
    schild.append(neu("b", null, l.id), neu("span"));
    schild.addEventListener("click", () => feldZeigen(l.id));
    schild.addEventListener("pointerenter", () => hervorheben(l.id));
    schild.addEventListener("pointerleave", () => hervorheben(null));
    $("schilder").append(schild);
    massLinien.push({ id: l.id, m, von, nach, a: von.clone().add(v), b: nach.clone().add(v), schild });
  }
  schilderBeschriften();
}

/** Zahlen und Farben der Schilder nachführen; bei sehr vielen Maßen steht die Zahl nur am gewählten. */
function schilderBeschriften() {
  const a = aktiv(), viele = massLinien.length > 24;
  for (const l of massLinien) {
    l.art = massArt(l.m, a);
    l.schild.className = `schild ${l.art}${l.id === z.aktiv ? " aktiv" : ""}`;
    l.schild.lastChild.textContent = viele && l.id !== z.aktiv ? "" : ` ${/durchmesser|ø/i.test(l.m.name) ? "Ø " : ""}${zahlText(z.werte[l.id])}`;
    l.groesse = null;
  }
  auswahlAnzeigen();
}

const css = (name) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();

/** Maßlinien und Schilder in Bildpunkten: immer gleich dick, nie übereinander, Schilder innerhalb des Bilds. */
const flaeche2d = document.createElement("canvas");
flaeche2d.id = "linien";
buehne.insertBefore(flaeche2d, $("schilder"));
// Die Schilder liegen über dem Modell: Das Mausrad zoomt auch dort.
$("schilder").addEventListener("wheel", (e) => {
  e.preventDefault();
  renderer.domElement.dispatchEvent(new WheelEvent("wheel", e));
}, { passive: false });
/** Kleine Kästchen entlang der Strecken [p, q]: Das Schild des gewählten Maßes soll seine eigenen Linien nicht verdecken. */
function strecken(...paare) {
  const k = [];
  for (const [p, q] of paare) {
    const n = Math.min(60, Math.ceil(Math.hypot(q[0] - p[0], q[1] - p[1]) / 8));
    for (let i = 0; i <= n; i++) k.push({ x: p[0] + ((q[0] - p[0]) * i) / (n || 1) - 5, y: p[1] + ((q[1] - p[1]) * i) / (n || 1) - 5, b: 10, h: 10 });
  }
  return k;
}
function schilderStellen() {
  const b = buehne.clientWidth, h = buehne.clientHeight, dpr = Math.min(window.devicePixelRatio || 1, 2);
  if (flaeche2d.width !== Math.round(b * dpr) || flaeche2d.height !== Math.round(h * dpr)) {
    flaeche2d.width = Math.round(b * dpr);
    flaeche2d.height = Math.round(h * dpr);
  }
  const g = flaeche2d.getContext("2d");
  g.setTransform(dpr, 0, 0, dpr, 0, 0);
  g.clearRect(0, 0, b, h);
  const bild = (p) => {
    const q = p.clone().project(kamera);
    return [((q.x + 1) / 2) * b, ((1 - q.y) / 2) * h];
  };
  const art = $("linienArt").value, gruppeVon = (id) => z.modul?.masse.find((m) => m.id === id)?.gruppe || "";
  const farben = { gemessen: css("--gut"), geschaetzt: css("--geschaetzt"), berechnet: css("--mass"), aktiv: css("--aktiv") };
  // Mit gewähltem Maß steht nur dieses am Modell. Ohne Auswahl alle, bei vielen Maßen blass, damit das Teil erkennbar bleibt.
  const gewaehlt = massLinien.some((l) => l.id === z.gewaehlt) ? z.gewaehlt : null, ohneWahl = massLinien.length > 14 ? 1 : 2;
  const belegt = [], rahmen = [6, 6, b - 6, h - 6];
  const sichtbar = [];
  for (const l of massLinien) {
    const an = l.id === z.aktiv;
    // stufe 2 = voll, 1 = blass (damit das Modell nie ohne Buchstaben dasteht), 0 = weg
    let stufe = art === "aus" ? 0 : 2;
    if (art === "einzeln") stufe = gewaehlt ? (l.id === gewaehlt ? 2 : 0) : an ? 2 : ohneWahl;
    else if (art === "gruppe") stufe = gewaehlt ? (gruppeVon(l.id) === gruppeVon(gewaehlt) ? 2 : 0) : an ? 2 : ohneWahl;
    const pa = bild(l.a), pb = bild(l.b);
    // Von der Stirnseite gesehen ist die Linie nur ein Punkt: Dort sagt sie nichts und verdeckt nur.
    if (!an && Math.hypot(pb[0] - pa[0], pb[1] - pa[1]) < 3) stufe = 0;
    l.schild.hidden = !stufe;
    if (stufe) sichtbar.push({ l, an, stufe, pa, pb });
  }
  // Das gewählte Maß bekommt zuerst seinen Platz und liegt obenauf.
  for (const { l, an, stufe, pa, pb } of sichtbar.sort((x, y) => y.an - x.an)) {
    const farbe = an ? farben.aktiv : farben[l.art];
    g.globalAlpha = stufe === 1 ? 0.35 : 1;
    g.strokeStyle = farbe;
    g.lineWidth = an ? 2 : 1;
    g.setLineDash(an ? [6, 4] : [3, 3]);
    for (const [p, q] of [[l.von, pa], [l.nach, pb]]) {
      const s = bild(p);
      g.beginPath();
      g.moveTo(...s);
      g.lineTo(...q);
      g.stroke();
      // Beim gewählten Maß ein Punkt genau dort, wo am Teil gemessen wird.
      if (an) {
        g.beginPath();
        g.arc(s[0], s[1], 4.5, 0, 7);
        g.fillStyle = farbe;
        g.fill();
      }
    }
    g.setLineDash([]);
    g.lineWidth = an ? 3.5 : 2;
    g.beginPath();
    g.moveTo(...pa);
    g.lineTo(...pb);
    g.stroke();
    const lang = Math.hypot(pb[0] - pa[0], pb[1] - pa[1]) || 1, ux = (pb[0] - pa[0]) / lang, uy = (pb[1] - pa[1]) / lang;
    g.fillStyle = farbe;
    for (const [p, r] of [[pa, 1], [pb, -1]]) {
      g.beginPath();
      if (lang > 26) {
        g.moveTo(...p);
        g.lineTo(p[0] + r * ux * 9 - uy * 3.5, p[1] + r * uy * 9 + ux * 3.5);
        g.lineTo(p[0] + r * ux * 9 + uy * 3.5, p[1] + r * uy * 9 - ux * 3.5);
      } else g.arc(p[0], p[1], 3, 0, 7);
      g.fill();
    }
    l.groesse ??= [l.schild.offsetWidth, l.schild.offsetHeight];
    // Unter dem Mauszeiger bleibt ein Schild stehen: Mit dem Vorrang des gewählten Maßes spränge es sonst beim Anfassen weg.
    const lage = `${pa},${pb}`, [sb, sh] = l.groesse;
    const ort = l.lage === lage && l.schild.matches(":hover") ? { ...l.ort, b: sb, h: sh } : schildPlatz(pa, pb, sb, sh, an ? [...belegt, ...strecken([pa, pb], [bild(l.von), pa], [bild(l.nach), pb])] : belegt, rahmen);
    Object.assign(l, { lage, ort });
    belegt.push(ort);
    l.schild.style.transform = `translate(${Math.round(ort.x)}px, ${Math.round(ort.y)}px)`;
    l.schild.style.opacity = stufe === 1 ? 0.75 : 1;
    l.schild.style.zIndex = an ? 2 : 1;
  }
  g.globalAlpha = 1;
}

const RICHTUNG = { schraeg: [1, -1.15, 0.85], vorne: [0, -1, 0], hinten: [0, 1, 0], links: [-1, 0, 0], rechts: [1, 0, 0], oben: [0, -0.0001, 1], unten: [0, -0.0001, -1] };
let herangeholt = false; // ein Maß füllt gerade das Bild („Heranholen“)
let flug = null; // laufender Schwenk zu einer Ansicht

/** Schwenkt in eine Ansicht. */
function blick(art, sofort = false) {
  if (!z.netz) return;
  for (const k of document.querySelectorAll("#ansichtsknoepfe button")) k.classList.toggle("an", k.dataset.blick === art);
  einpassen(new THREE.Vector3(...RICHTUNG[art]).normalize(), sofort);
}

/** Passt Modell und sichtbare Maßlinien aus einer Blickrichtung formatfüllend ein. */
function einpassen(richtung, sofort = false) {
  const n = z.netz;
  herangeholt = false;
  const ecken = [];
  for (const x of [n.min[0], n.max[0]]) for (const y of [n.min[1], n.max[1]]) for (const w of [n.min[2], n.max[2]]) ecken.push(new THREE.Vector3(x, y, w));
  const allein = $("linienArt").value === "einzeln" && massLinien.some((l) => l.id === z.gewaehlt);
  if ($("linienArt").value !== "aus") for (const l of massLinien) if (!allein || l.id === z.gewaehlt) ecken.push(l.a, l.b);
  const blickAuf = new THREE.Matrix4().lookAt(richtung, new THREE.Vector3(), kamera.up), kehr = blickAuf.clone().invert();
  const box = new THREE.Box3().setFromPoints(ecken.map((e) => e.clone().applyMatrix4(kehr)));
  const mitte = box.getCenter(new THREE.Vector3()).applyMatrix4(blickAuf), g = box.getSize(new THREE.Vector3());
  const seiten = buehne.clientWidth / Math.max(1, buehne.clientHeight);
  const weite = Math.hypot(...n.groesse) * 3 + 100;
  const ziel = { mitte, ort: mitte.clone().addScaledVector(richtung, weite), halb: Math.max(g.y / 2, g.x / 2 / seiten, 2) * 1.22 };
  kamera.near = -weite * 2;
  kamera.far = weite * 4;
  hinfliegen(ziel, sofort);
}

function hinfliegen(ziel, sofort = false) {
  if (sofort || matchMedia("(prefers-reduced-motion: reduce)").matches) {
    flug = null;
    blickSetzen(ziel, 1, ziel);
  } else {
    flug = { ziel, start: { mitte: steuerung.target.clone(), ort: kamera.position.clone(), halb: halb / kamera.zoom }, zeit: performance.now() };
    zeichnen();
  }
}

/** Holt das gewählte Maß groß in die Bildmitte, ohne die Blickrichtung zu ändern; gedreht wird danach um dieses Maß. */
function heranholen() {
  const l = massLinien.find((x) => x.id === z.gewaehlt);
  if (!l) return;
  herangeholt = true;
  const box = new THREE.Box3().setFromPoints([l.von, l.nach, l.a, l.b]), mitte = box.getCenter(new THREE.Vector3());
  const seiten = buehne.clientWidth / Math.max(1, buehne.clientHeight);
  const versatz = kamera.position.clone().sub(steuerung.target);
  hinfliegen({ mitte, ort: mitte.clone().add(versatz), halb: Math.max((box.getSize(new THREE.Vector3()).length() / 2 / Math.min(1, seiten)) * 1.5, 8) });
}
function blickSetzen(ziel, t, start) {
  kamera.zoom = 1;
  halb = start.halb + (ziel.halb - start.halb) * t;
  steuerung.target.lerpVectors(start.mitte, ziel.mitte, t);
  // Auf einer Kugel um das Modell schwenken, nicht hindurch.
  const a = start.ort.clone().sub(start.mitte), b = ziel.ort.clone().sub(ziel.mitte);
  const r = new THREE.Vector3().lerpVectors(a.clone().normalize(), b.clone().normalize(), t);
  if (r.lengthSq() < 0.01) r.set(0.3, -0.3, 1).normalize();
  kamera.position.copy(steuerung.target).addScaledVector(r.normalize(), a.length() + (b.length() - a.length()) * t);
  groesseAnpassen();
  steuerung.update();
}
function fliegen() {
  const t = Math.min(1, (performance.now() - flug.zeit) / 260), { ziel, start } = flug;
  if (t >= 1) flug = null;
  blickSetzen(ziel, t * t * (3 - 2 * t), start);
}

/** Hebt ein Maß unter dem Mauszeiger hervor. Ist eines fest gewählt, bleibt es dabei: Der Weg der Maus zum Modell ändert nichts. */
function hervorheben(id) {
  id = z.gewaehlt || id;
  if (id !== z.aktiv) {
    z.aktiv = id;
    schilderBeschriften();
    zeichnen();
  }
  for (const zeile of document.querySelectorAll(".zeile")) zeile.classList.toggle("aktiv", zeile.dataset.id === id);
}

/** Wählt ein Maß fest (null = keins): Am Modell steht dann nur noch dieses, das Teil lässt sich weiter drehen und zoomen. */
function waehlen(id) {
  const vorher = z.gewaehlt;
  z.gewaehlt = id && z.modul.masse.some((m) => m.id === id) ? id : null;
  // „aus“ zeigte auch das gewählte Maß nicht.
  if (z.gewaehlt && $("linienArt").value === "aus") $("linienArt").value = "einzeln";
  z.aktiv = z.gewaehlt;
  schilderBeschriften();
  hervorheben(z.gewaehlt);
  zeichnen();
  if (z.gewaehlt === vorher || !z.netz) return;
  // Liegt das neue Maß außerhalb des Bilds (nach dem Heranholen eines anderen), kommt es ins Bild; ohne Auswahl wieder das ganze Teil.
  const l = massLinien.find((x) => x.id === z.gewaehlt);
  if (l && [l.a, l.b].some((p) => { const q = p.clone().project(kamera); return Math.abs(q.x) > 1 || Math.abs(q.y) > 1; })) heranholen();
  else if (!z.gewaehlt && herangeholt) einpassen(kamera.position.clone().sub(steuerung.target).normalize());
}

/** Häkchen in der Liste und die Zeile oben im Bild: welches Maß gerade allein zu sehen ist. */
function auswahlAnzeigen() {
  for (const zeile of document.querySelectorAll(".zeile")) {
    zeile.querySelector(".nurDieses").checked = zeile.dataset.id === z.gewaehlt;
    zeile.classList.toggle("aktiv", zeile.dataset.id === z.aktiv);
  }
  const m = z.modul?.masse.find((x) => x.id === z.gewaehlt), linie = massLinien.some((l) => l.id === z.gewaehlt);
  $("auswahl").hidden = !m;
  $("bedienung").classList.toggle("weg", Boolean(m));
  if (!m) return;
  $("auswahlText").textContent = `${m.id} · ${m.name}: ${zahlText(z.werte[m.id])} ${m.einheit || "mm"}${linie ? "" : " (ohne Linie am Modell)"}`;
  $("heranholen").hidden = !linie;
}
// Vollbild: der ganze Bildschirm, wo der Browser es erlaubt, sonst das ganze Fenster.
function vollbildAnzeigen(an) {
  $("ansicht").classList.toggle("vollbild", an);
  $("vollbild").setAttribute("aria-pressed", String(an));
  $("vollbild").title = an ? "Vollbild verlassen (Esc)" : "Vollbild";
  $("vollbild").setAttribute("aria-label", $("vollbild").title);
}
$("vollbild").addEventListener("click", () => {
  const an = !$("ansicht").classList.contains("vollbild");
  vollbildAnzeigen(an);
  // Auch ein vorher angeklicktes Feld bekommt im Vollbild keine Tasten mehr.
  if (an) document.activeElement?.blur?.();
  if (an) $("ansicht").requestFullscreen?.().catch(() => {});
  else if (document.fullscreenElement) document.exitFullscreen();
});
document.addEventListener("fullscreenchange", () => vollbildAnzeigen(Boolean(document.fullscreenElement)));
$("heranholen").addEventListener("click", heranholen);
$("alleZeigen").addEventListener("click", () => waehlen(null));
document.addEventListener("keydown", (e) => {
  if (e.key !== "Escape") return;
  if ($("ansicht").classList.contains("vollbild")) {
    if (!document.fullscreenElement) vollbildAnzeigen(false);
    return;
  }
  if (!z.gewaehlt) return;
  document.activeElement?.blur?.();
  waehlen(null);
});

/** Klick auf ein Schild am Modell wählt das Maß und springt ins zugehörige Feld. */
function feldZeigen(id) {
  waehlen(id);
  // Im Vollbild ist das Feld verdeckt: Ein Tastendruck änderte dort unbemerkt das Maß.
  if ($("ansicht").classList.contains("vollbild")) return;
  const feld = document.querySelector(`.zeile[data-id="${id}"] .feld input`);
  if (!feld) return;
  // Das Feld kann in einer zugeklappten Gruppe liegen oder durch „nur offene“ ausgeblendet sein.
  const gruppe = feld.closest("details");
  if (gruppe) gruppe.open = true;
  if (feld.closest(".zeile").offsetParent === null) {
    $("nurOffene").checked = false;
    $("masse").classList.remove("nur-offene");
  }
  // Ein berechnetes Maß, das Frank am Modell anklickt, wird zum Nachsehen eingeblendet.
  if (feld.closest(".zeile").offsetParent === null) {
    $("masse").classList.add("berechnete");
    uebersichtAktualisieren();
  }
  feld.scrollIntoView({ block: "center", behavior: "smooth" });
  feld.focus({ preventScroll: true });
  feld.select();
}
for (const knopf of document.querySelectorAll("#ansichtsknoepfe button")) knopf.addEventListener("click", () => blick(knopf.dataset.blick));
$("linienArt").addEventListener("change", zeichnen);
$("schnittAchse").addEventListener("change", () => szeneAktualisieren());
$("schnittLage").addEventListener("input", () => {
  schnittStellen();
  zeichnen();
});
$("ueberhangZeigen").addEventListener("change", () => szeneAktualisieren());
$("berechneteZeigen").addEventListener("click", () => {
  $("masse").classList.toggle("berechnete");
  uebersichtAktualisieren();
});
$("nurOffene").addEventListener("change", () => $("masse").classList.toggle("nur-offene", $("nurOffene").checked));

// ------------------------------------------------------------------------------------------------
// Maßfelder
// ------------------------------------------------------------------------------------------------
/** Franks Eingaben, soweit sie zum aktuellen Modell gehören (gleicher Buchstabe, gleicher Name). */
function aktiv() {
  const a = eingabenFuer(z.modul.masse, { werte: z.eingaben, gemessen: [...z.gemessen], geloest: [...z.geloest], namen: z.namen });
  return { werte: a.werte, gemessen: new Set(a.gemessen), geloest: new Set(a.geloest) };
}

function formularBauen() {
  const box = $("masse");
  box.textContent = "";
  const masse = z.modul.masse;
  const zuMessen = masse.filter((m) => !istAbgeleitet(m)).length;
  const berechnet = masse.length - zuMessen;
  $("massErklaerung").textContent =
    `${zuMessen === 1 ? "Ein Maß" : `${zuMessen} Maße`} nachmessen und eintragen, die Buchstaben stehen am Modell. Ein Klick auf ein Maß zeigt am Modell nur dieses. Stimmt eine Schätzung, genügt „passt“. Rechnen geht auch: 80/2 oder 12,5+3.${berechnet ? ` ${berechnet === 1 ? "Ein weiteres Maß ergibt" : `${berechnet} weitere Maße ergeben`} sich daraus.` : ""}`;
  box.classList.toggle("viele", masse.length > 16);
  $("offeneWahl").hidden = zuMessen <= 6;
  // Maße mit „gruppe“ stehen unter einer aufklappbaren Überschrift; ohne Gruppen bleibt es eine einfache Liste.
  const mitGruppen = masse.some((m) => m.gruppe);
  const kaesten = new Map();
  const zielFuer = (m) => {
    if (!mitGruppen) return box;
    const name = m.gruppe || "Weitere Maße";
    if (!kaesten.has(name)) {
      const d = neu("details", "gruppe");
      d.open = true;
      d.dataset.gruppe = name;
      const s = neu("summary");
      s.append(neu("span", null, name), neu("span", "zaehler"));
      d.append(s);
      box.append(d);
      kaesten.set(name, d);
    }
    return kaesten.get(name);
  };
  for (const m of masse) {
    const zeile = neu("div", "zeile");
    zeile.dataset.id = m.id;
    const haken = neu("input", "nurDieses");
    haken.type = "checkbox";
    haken.title = "Am Modell nur dieses Maß zeigen";
    haken.setAttribute("aria-label", `Am Modell nur ${m.id} zeigen: ${m.name}`);
    haken.addEventListener("change", () => waehlen(haken.checked ? m.id : null));
    zeile.append(haken, neu("span", "marke", m.id));
    // Die ganze Zeile ist die Schaltfläche; Feld, Häkchen und Knopf darin behalten ihre eigene Aufgabe.
    zeile.addEventListener("click", (e) => {
      if (!e.target.closest("input, button")) waehlen(z.gewaehlt === m.id ? null : m.id);
    });
    const text = neu("div");
    text.append(neu("span", "name", m.name));
    if (m.hinweis) text.append(neu("span", "hinweis", m.hinweis));
    const art = neu("span", "art");
    text.append(art);
    // Ein Knopf je Zeile, je nach Zustand: Schätzung bestätigen, zurück zur Schätzung, selbst messen oder wieder berechnen.
    const knopf = neu("button", "loesen");
    knopf.type = "button";
    knopf.addEventListener("click", () => {
      const a = aktiv(), abgeleitet = istAbgeleitet(m), eigen = (abgeleitet ? a.geloest : a.gemessen).has(m.id);
      merken(m.id);
      if (eigen) {
        z.geloest.delete(m.id);
        z.gemessen.delete(m.id);
        z.festgelegt.delete(m.id);
        delete z.eingaben[m.id];
        delete z.namen[m.id];
        z.zeiten[m.id] = Date.now();
        geaendert();
      } else {
        eintragen(m, Math.round(z.werte[m.id] * 100) / 100, !abgeleitet);
        if (abgeleitet) feld.focus();
      }
    });
    text.append(knopf);
    const feldBox = neu("div", "feld");
    const feld = neu("input");
    feld.type = "text";
    feld.inputMode = "decimal";
    feld.autocomplete = "off";
    feld.setAttribute("aria-label", `${m.id}: ${m.name} in ${m.einheit || "mm"}`);
    feldBox.append(feld, neu("span", "einheit", m.einheit || "mm"));
    zeile.append(text, feldBox);
    zielFuer(m).append(zeile);

    let gemerkt = false; // ein „Rückgängig“-Schritt je Besuch im Feld, nicht je Tastendruck
    const uebernehmen = (v) => {
      if (!gemerkt) merken(m.id);
      gemerkt = true;
      eintragen(m, v);
    };
    feld.addEventListener("input", () => {
      if (feld.readOnly) return;
      const v = zahlLesen(feld.value);
      feld.classList.toggle("ungueltig", !Number.isFinite(v));
      if (Number.isFinite(v)) uebernehmen(v);
    });
    feld.addEventListener("focus", () => {
      gemerkt = false;
      waehlen(m.id);
      feld.select();
    });
    feld.addEventListener("blur", () => {
      if (!feld.readOnly && Number.isFinite(z.werte[m.id])) {
        feld.value = zahlText(z.werte[m.id]);
        feld.classList.remove("ungueltig");
      }
    });
    feld.addEventListener("keydown", (e) => {
      if ((e.key === "ArrowUp" || e.key === "ArrowDown") && !feld.readOnly && Number.isFinite(z.werte[m.id])) {
        // Pfeiltasten: 0,1 mm, mit Umschalt 1 mm; bei Stückzahlen immer 1.
        e.preventDefault();
        const schritt = (e.shiftKey || /stück/i.test(m.einheit || "") ? 1 : 0.1) * (e.key === "ArrowUp" ? 1 : -1);
        const v = Math.round((zahlLesen(feld.value) + schritt) * 100) / 100;
        if (Number.isFinite(v) && v >= 0) {
          feld.value = zahlText(v);
          uebernehmen(v);
        }
        return;
      }
      if (e.key !== "Enter") return;
      const felder = [...document.querySelectorAll("#masse .feld input:not([readonly])")].filter((f) => f.offsetParent);
      const naechstes = felder[felder.indexOf(feld) + (e.shiftKey ? -1 : 1)];
      if (naechstes) naechstes.focus();
      else feld.blur();
    });
    zeile.addEventListener("pointerenter", () => hervorheben(m.id));
    zeile.addEventListener("pointerleave", () => hervorheben(null));
  }
}

/** Trägt einen Wert von Frank ein (gemessen, bestätigt oder ein gelöstes berechnetes Maß). */
function eintragen(m, v, passt = false) {
  z.eingaben[m.id] = v;
  (istAbgeleitet(m) ? z.geloest : z.gemessen).add(m.id);
  z.festgelegt[passt ? "add" : "delete"](m.id);
  z.namen[m.id] = m.name;
  z.zeiten[m.id] = Date.now();
  geaendert();
}

/** Merkt den jetzigen Stand eines Maßes für „Rückgängig“ (die letzten 50 Schritte). Nur dieses eine: Was inzwischen aus dem Handy kam, bleibt. */
function merken(id) {
  z.verlauf.push({ id, wert: z.eingaben[id], name: z.namen[id], gemessen: z.gemessen.has(id), geloest: z.geloest.has(id), festgelegt: z.festgelegt.has(id) });
  if (z.verlauf.length > 50) z.verlauf.shift();
  $("rueckgaengig").disabled = false;
}

function rueckgaengig() {
  const alt = z.verlauf.pop();
  $("rueckgaengig").disabled = !z.verlauf.length;
  if (!alt) return;
  for (const [ziel, wert] of [[z.eingaben, alt.wert], [z.namen, alt.name]])
    if (wert === undefined) delete ziel[alt.id];
    else ziel[alt.id] = wert;
  for (const [menge, war] of [[z.gemessen, alt.gemessen], [z.geloest, alt.geloest], [z.festgelegt, alt.festgelegt]]) menge[war ? "add" : "delete"](alt.id);
  z.zeiten[alt.id] = Date.now();
  document.activeElement?.blur?.();
  geaendert();
}
$("rueckgaengig").addEventListener("click", rueckgaengig);
document.addEventListener("keydown", (e) => {
  if (!(e.ctrlKey || e.metaKey) || e.shiftKey || e.key.toLowerCase() !== "z" || !z.verlauf.length) return;
  e.preventDefault();
  rueckgaengig();
});

function felderAktualisieren() {
  const a = aktiv();
  for (const m of z.modul.masse) {
    const zeile = document.querySelector(`.zeile[data-id="${m.id}"]`);
    if (!zeile) continue;
    const feld = zeile.querySelector(".feld input");
    const art = zeile.querySelector(".art");
    const loesen = zeile.querySelector(".loesen");
    const abgeleitet = istAbgeleitet(m);
    const frei = abgeleitet && a.geloest.has(m.id);
    feld.readOnly = abgeleitet && !frei;
    zeile.classList.toggle("abgeleitet", abgeleitet && !frei);
    zeile.classList.toggle("erledigt", frei || (!abgeleitet && a.gemessen.has(m.id)));
    if (abgeleitet && !frei) {
      feld.value = zahlText(z.werte[m.id]);
      art.className = "art berechnet";
      art.textContent = `berechnet: ${m.grund}`;
      loesen.textContent = "selbst messen";
      loesen.className = "loesen";
    } else {
      if (document.activeElement !== feld) feld.value = zahlText(z.werte[m.id]);
      if (frei) {
        art.className = "art gemessen";
        art.textContent = "selbst eingetragen";
        loesen.textContent = "wieder berechnen";
        loesen.className = "loesen";
      } else if (a.gemessen.has(m.id)) {
        art.className = "art gemessen";
        art.textContent = z.festgelegt.has(m.id) ? "Schätzung übernommen" : "eingetragen";
        loesen.textContent = "zurück zur Schätzung";
        loesen.className = "loesen";
      } else {
        art.className = "art geschaetzt";
        art.textContent = "geschätzt";
        loesen.textContent = "passt";
        loesen.className = "loesen passt";
        loesen.title = "Die Schätzung stimmt: als Maß übernehmen";
      }
    }
  }
  uebersichtAktualisieren();
}

/** Fortschritt über allen Maßen und je Gruppe. */
function uebersichtAktualisieren() {
  const zeilen = [...document.querySelectorAll("#masse .zeile")];
  const zuMessen = zeilen.filter((e) => !e.classList.contains("abgeleitet"));
  const fertig = zuMessen.filter((e) => e.classList.contains("erledigt")).length;
  $("fortschritt").textContent = `${fertig} von ${zuMessen.length} eingetragen`;
  $("balken").max = zuMessen.length || 1;
  $("balken").value = fertig;
  // Berechnete Maße stehen nicht in der Eingabe; ein Knopf blendet sie zum Nachsehen oder Selbstmessen ein.
  const anzahlBerechnet = zeilen.length - zuMessen.length;
  const knopf = $("berechneteZeigen");
  knopf.hidden = anzahlBerechnet === 0;
  const offen = $("masse").classList.contains("berechnete");
  knopf.textContent = offen
    ? "berechnete Maße ausblenden"
    : `${anzahlBerechnet} ${anzahlBerechnet === 1 ? "berechnetes Maß" : "berechnete Maße"} zeigen (nur zum Nachsehen oder Selbstmessen)`;
  for (const d of document.querySelectorAll("#masse details.gruppe")) {
    const eigene = [...d.querySelectorAll(".zeile")].filter((e) => !e.classList.contains("abgeleitet"));
    d.classList.toggle("nur-berechnet", eigene.length === 0);
    const erledigt = eigene.filter((e) => e.classList.contains("erledigt")).length;
    const zaehler = d.querySelector(".zaehler");
    zaehler.textContent = eigene.length ? `${erledigt} von ${eigene.length}` : "berechnet";
    zaehler.classList.toggle("fertig", erledigt === eigene.length);
    d.classList.toggle("fertig", erledigt === eigene.length);
  }
}

function offeneMasse() {
  if (!z.modul) return [];
  const gemessen = aktiv().gemessen;
  return z.modul.masse.filter((m) => !istAbgeleitet(m) && !gemessen.has(m.id)).map((m) => m.id);
}

/** Ob das Modell größer ist als der Druckraum; wird bei jedem Aufruf frisch bestimmt. */
function zuGross() {
  const n = z.netz;
  if (!n) return false;
  const bett = z.stand?.bett || { x: 250, y: 220, z: 270 };
  return n.groesse[0] > bett.x || n.groesse[1] > bett.y || n.groesse[2] > bett.z;
}

function statusAktualisieren() {
  const meldung = $("meldung");
  const knopf = $("senden");
  meldung.className = "";
  knopf.textContent = "An PrusaSlicer senden";
  const n = z.netz;
  const g = $("groesse");
  if (n) {
    const bett = z.stand?.bett || { x: 250, y: 220, z: 270 };
    const gross = zuGross();
    g.className = gross ? "zu-gross" : "";
    g.textContent = `Größe ${zahlText(n.groesse[0])} × ${zahlText(n.groesse[1])} × ${zahlText(n.groesse[2])} mm · ${zahlText(n.volumen / 1000)} cm³${gross ? ` · zu groß für den Druckraum ${bett.x} × ${bett.y} × ${bett.z} mm` : ""}`;
  }
  if (z.getrennt) {
    meldung.className = "fehler";
    meldung.textContent = "Der Helfer am Rechner antwortet nicht. Sobald der Assistent die Seite neu startet, geht es hier von selbst weiter; deine Eingaben bleiben stehen.";
    knopf.disabled = true;
  } else if (z.fehler.length) {
    meldung.className = "fehler";
    meldung.textContent = z.fehler[0];
    knopf.disabled = true;
  } else if (zuGross()) {
    meldung.className = "fehler";
    meldung.textContent = "Das Modell ist größer als der Druckraum.";
    knopf.disabled = true;
  } else if (!z.stand?.druckBereit) {
    meldung.textContent = z.stand?.druckFehler || (z.stand?.druckPrueft ? "Die Druckeinstellungen werden geprüft …" : "Die Druckeinstellungen sind noch nicht gewählt.");
    if (z.stand?.druckFehler) meldung.className = "fehler";
    knopf.disabled = true;
  } else if (z.sendet) {
    meldung.textContent = "Wird an PrusaSlicer übergeben …";
    knopf.disabled = true;
  } else if (z.ergebnis) {
    meldung.className = z.ergebnis.ok ? "gut" : "fehler";
    meldung.textContent = z.ergebnis.meldung;
    knopf.disabled = false;
  } else {
    const offen = offeneMasse();
    // Bei vielen offenen Maßen nur Anzahl und die ersten Buchstaben nennen, sonst wird die Zeile unlesbar.
    const offenText = offen.length > 8 ? `${offen.length} Maße (${offen.slice(0, 5).join(", ")} … ${offen[offen.length - 1]})` : offen.join(", ");
    knopf.disabled = false;
    if (offen.length && z.bestaetigt) {
      meldung.textContent = `Noch nicht nachgemessen: ${offenText}. Zum Senden mit den geschätzten Werten noch einmal klicken.`;
      knopf.textContent = "Trotzdem senden";
    } else if (offen.length) {
      meldung.textContent = `Noch geschätzt: ${offenText}. Am besten erst nachmessen.`;
    } else if (z.ueber?.kritisch.length && z.stand.druck?.stuetzen === "aus") {
      meldung.textContent = "Alle Maße sind eingetragen. Die roten Flächen hängen in der Luft: rechts unter „Druck“ Stützen einschalten.";
    } else {
      meldung.textContent = "Alle Maße sind eingetragen.";
    }
  }
}

/** Druckzeit, Filament und Kosten aus dem Probeschnitt, neben dem Knopf. */
function schaetzungAnzeigen() {
  const e = $("schaetzung"), s = z.stand?.schaetzung;
  e.hidden = !s && !z.stand?.schaetzungLaeuft;
  if (e.hidden) return;
  const text = s?.zeit ? `Druckzeit etwa ${s.zeit}${s.gramm ? ` · ${zahlText(Math.ceil(s.gramm))} g Filament` : ""}${s.kosten ? ` · etwa ${s.kosten.toFixed(2).replace(".", ",")} €` : ""}` : s?.fehler ? `Probeschnitt nicht möglich: ${s.fehler}` : "";
  e.textContent = z.stand.schaetzungLaeuft ? text ? `${text} · wird neu berechnet …` : "Druckzeit und Filament werden berechnet …" : text;
  e.classList.toggle("alt", Boolean(z.stand.schaetzungLaeuft));
}

/** Oberfläche, Stützen und Rand: Auswahl, die sofort in auftrag.json und in die nächste Druckdatei geht. */
function druckWahlAnzeigen() {
  const d = z.stand?.druck;
  $("druckWahl").hidden = !d;
  if (!d) return;
  const wahl = $("druckprofil");
  const liste = d.profile.filter((p) => p.passt || p.name === z.stand.auftrag.druckprofil);
  if (wahl.dataset.liste !== liste.map((p) => p.name).join("|")) {
    wahl.dataset.liste = liste.map((p) => p.name).join("|");
    wahl.textContent = "";
    for (const p of liste) {
      const o = neu("option", null, profilText(p.name));
      o.value = p.name;
      wahl.append(o);
    }
  }
  if (document.activeElement !== wahl) wahl.value = z.stand.auftrag.druckprofil;
  if (document.activeElement !== $("stuetzen")) $("stuetzen").value = d.stuetzen;
  const rand = $("rand");
  if (![...rand.options].some((o) => Number(o.value) === d.rand)) {
    const o = neu("option", null, `${zahlText(d.rand)} mm`);
    o.value = d.rand;
    rand.append(o);
  }
  if (document.activeElement !== rand) rand.value = String(d.rand);
}
const ART_TEXT = { "FAST DETAIL": "feinste Oberfläche", BALANCED: "ausgewogen", STRUCTURAL: "stabil und maßhaltig", SPEED: "schnell", DRAFT: "Entwurf, am schnellsten" };
/** „0.10mm FAST DETAIL @COREONE 0.4“ → „0,10 mm, feinste Oberfläche“. */
function profilText(name) {
  const m = /^([\d.]+)\s*mm\s+(.+?)\s*(?:@.*)?$/.exec(name);
  return m ? `${m[1].replace(".", ",")} mm, ${ART_TEXT[m[2]] || m[2]}` : name;
}

function druckAnzeigen() {
  druckWahlAnzeigen();
  const a = z.stand?.auftrag || {};
  const dl = $("druck");
  dl.textContent = "";
  const eintrag = (name, wert) => {
    if (wert == null || wert === "") return;
    dl.append(neu("dt", null, name), neu("dd", null, String(wert)));
  };
  eintrag("Worauf es ankommt", a.prioritaet);
  eintrag("Drucker", a.drucker);
  eintrag("Filament", a.material?.split(/\s*@/)[0]);
  if (!z.stand?.druck) eintrag("Druckprofil", a.druckprofil);
  eintrag("Füllung innen", z.stand?.druck?.fuellung.replace(".", ","));
  for (const [k, v] of Object.entries(a.einstellungen || {})) if (!SCHON_GEZEIGT.has(k)) eintrag(NAMEN[k] || k, v === 1 || v === "1" ? "ja" : v === 0 || v === "0" ? "nein" : v);
  if (!a.drucker) dl.append(neu("dd", null, "Noch nicht gewählt."));
  const liste = $("gruende");
  liste.textContent = "";
  for (const g of Array.isArray(a.begruendung) ? a.begruendung : a.begruendung ? [a.begruendung] : []) liste.append(neu("li", null, g));
  $("begruendung").hidden = !liste.children.length;
}

/**
 * Auswahl der Außenwanddicke: drei Varianten per Klick, Millimeter je Variante änderbar. Die Karte wird einmal
 * gebaut und danach nur aufgefrischt: Ein Feld, in dem Frank gerade tippt, behält Fokus und Inhalt.
 */
function wandAnzeigen() {
  const w = z.stand?.wand;
  const karte = $("wandKarte");
  karte.hidden = !w || !z.modul;
  if (karte.hidden) return;
  const box = $("wand");
  if (box.dataset.varianten !== w.varianten.map((v) => v.id).join("|")) {
    box.dataset.varianten = w.varianten.map((v) => v.id).join("|");
    box.textContent = "";
    for (const v of w.varianten) {
      const zeile = neu("div", "wahl");
      zeile.dataset.id = v.id;
      const knopf = neu("button", null, v.name);
      knopf.type = "button";
      knopf.setAttribute("role", "radio");
      knopf.addEventListener("click", () => wandSenden({ variante: v.id }));
      const feld = neu("input");
      feld.type = "text";
      feld.inputMode = "decimal";
      feld.setAttribute("aria-label", `${v.name} in Millimetern`);
      feld.addEventListener("change", () => {
        const n = zahlLesen(feld.value);
        const bisher = z.stand.wand.mm[v.id];
        if (!Number.isFinite(n) || n < 0.3 || n > 30) {
          feld.value = zahlText(bisher);
          $("meldung").className = "fehler";
          $("meldung").textContent = "Die Wanddicke muss zwischen 0,3 und 30 mm liegen.";
          return;
        }
        if (n !== bisher) wandSenden({ mm: { [v.id]: n } });
      });
      feld.addEventListener("keydown", (e) => e.key === "Enter" && feld.blur());
      // Nach dem Tippen den gespeicherten Stand zeigen, falls inzwischen etwas anderes kam.
      feld.addEventListener("blur", () => setTimeout(wandAnzeigen, 0));
      zeile.append(knopf, feld, neu("span", null, "mm"));
      box.append(zeile);
    }
  }
  for (const zeile of box.children) {
    const id = zeile.dataset.id;
    zeile.classList.toggle("gewaehlt", id === w.variante);
    zeile.querySelector("button").setAttribute("aria-checked", String(id === w.variante));
    const feld = zeile.querySelector("input");
    if (document.activeElement !== feld) feld.value = zahlText(w.mm[id]);
  }
}

const WAND_FELDER = ["wand", "druck", "auftrag", "auftragStand", "druckBereit", "druckPrueft", "druckFehler", "bett"];
// Änderungen nacheinander senden, damit eine ältere Antwort nie eine neuere Eingabe zurückdreht.
let wandKette = Promise.resolve();
let wandZaehler = 0; // steigt mit jeder gespeicherten Änderung
const druckSenden = (daten) => wandSenden(daten, "api/druck");
$("druckprofil").addEventListener("change", (e) => druckSenden({ druckprofil: e.target.value }));
$("stuetzen").addEventListener("change", (e) => druckSenden({ stuetzen: e.target.value }));
$("rand").addEventListener("change", (e) => druckSenden({ rand: Number(e.target.value) }));
/** Gibt die eben benutzte Druck-Auswahl frei (ihre id heißt wie der Wert in `daten`), damit sie den gespeicherten Stand zeigt. Jedes andere Feld behält den Fokus. */
function auswahlLoslassen(daten) {
  if (document.activeElement?.id in daten) document.activeElement.blur();
}
function wandSenden(daten, weg = "api/wand") {
  wandKette = wandKette.then(async () => {
    try {
      const r = await fetch(weg, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(daten) }).catch(() => {
        throw new Error("Der Helfer antwortet nicht.");
      });
      if (!r.ok) throw new Error((await r.json().catch(() => ({}))).fehler || `Fehler ${r.status}.`);
      const neuerStand = await r.json();
      // Nur die Druck-Angaben übernehmen: Modell- und Handy-Stand erkennt weiter die regelmäßige Abfrage.
      for (const k of WAND_FELDER) z.stand[k] = neuerStand[k];
      wandZaehler++;
      z.ergebnis = null;
      auswahlLoslassen(daten);
      druckAnzeigen();
      wandAnzeigen();
      statusAktualisieren();
      if (daten.stuetzen) szeneAktualisieren(); // Überhänge sind nur ohne Stützen rot
    } catch (e) {
      auswahlLoslassen(daten);
      druckWahlAnzeigen(); // nicht gespeichert: Die Auswahl zeigt wieder, was wirklich gilt
      $("meldung").className = "fehler";
      $("meldung").textContent = `Die Auswahl konnte nicht gespeichert werden: ${e.message}`;
    }
  });
}

function fotosAnzeigen() {
  const box = $("fotos");
  const namen = z.stand?.fotos || [];
  box.hidden = namen.length === 0;
  if (box.dataset.stand === namen.join("|")) return;
  box.dataset.stand = namen.join("|");
  box.textContent = "";
  for (const name of namen) {
    const link = neu("a");
    link.href = `projekt/fotos/${encodeURIComponent(name)}`;
    link.target = "_blank";
    link.rel = "noopener";
    const bild = neu("img");
    bild.src = link.href;
    bild.alt = `Foto ${name}`;
    bild.loading = "lazy";
    link.append(bild);
    box.append(link);
  }
}

// ------------------------------------------------------------------------------------------------
// Rechnen, speichern, senden
// ------------------------------------------------------------------------------------------------
async function geometrieLaden() {
  const wasm = await Module({ locateFile: () => new URL("./vendor/manifold.wasm", import.meta.url).href });
  wasm.setup();
  return wasm;
}

function rechnen() {
  const a = aktiv();
  const { werte, fehler } = werteBerechnen(z.modul.masse, a.werte, [...a.geloest]);
  z.werte = werte;
  z.fehler = [...fehler];
  if (!fehler.length) {
    try {
      z.netz = modellBauen(z.modul, z.wasm, werte, z.dateien);
    } catch (e) {
      z.fehler.push(e?.message ? e.message : "Das Modell lässt sich mit diesen Werten nicht bauen.");
    }
    // Der Geometriekern gibt Speicher nicht von selbst frei: nach vielen Neuberechnungen frisch laden.
    if (++z.bauten % 40 === 0) geometrieLaden().then((w) => (z.wasm = w)).catch(() => {});
  }
  felderAktualisieren();
  if (z.fehler.length) {
    // Das letzte gültige Modell bleibt stehen, nur die Schilder zeigen den neuen Stand.
    schilderBeschriften();
    zeichnen();
  } else szeneAktualisieren();
  statusAktualisieren();
}

let rechenUhr = 0, speicherUhr = 0;
function geaendert() {
  z.gesichert = false;
  z.bestaetigt = false;
  z.ergebnis = null;
  felderAktualisieren();
  schilderBeschriften();
  zeichnen();
  if (z.stand.schaetzung) {
    z.stand.schaetzungLaeuft = true;
    schaetzungAnzeigen();
  }
  clearTimeout(rechenUhr);
  rechenUhr = setTimeout(rechnen, 120);
  clearTimeout(speicherUhr);
  speicherUhr = setTimeout(speichern, 700);
}

function speicherDaten() {
  return { werte: z.eingaben, gemessen: [...z.gemessen], geloest: [...z.geloest], festgelegt: [...z.festgelegt], namen: z.namen, zeiten: z.zeiten };
}

/** Übernimmt einen Stand vom Helfer (Datei oder Handy): je Buchstabe gilt der neuere Zeitstempel, bei Gleichstand der vom Helfer. */
function standUebernehmen(gespeichert) {
  const d = zusammenfuehren(speicherDaten(), gespeichert || {});
  // Was im Handy neuer eingetragen wurde, nimmt „Rückgängig“ nicht mehr zurück.
  z.verlauf = z.verlauf.filter((s) => (d.zeiten[s.id] || 0) === (z.zeiten[s.id] || 0));
  $("rueckgaengig").disabled = !z.verlauf.length;
  z.eingaben = d.werte;
  z.gemessen = new Set(d.gemessen);
  z.geloest = new Set(d.geloest);
  z.festgelegt = new Set(d.festgelegt);
  z.namen = d.namen;
  z.zeiten = d.zeiten;
}

/** Zeile zum Abgleich mit Jarvis über den Maßfeldern; ohne DRUCKER-ID im Projekt bleibt sie weg. */
function jarvisAnzeigen() {
  const j = z.stand?.jarvis;
  const e = $("jarvis");
  e.hidden = !j?.aktiv;
  if (!j?.aktiv) return;
  e.className = j.verbunden ? "verbunden" : "getrennt";
  e.textContent = j.verbunden
    ? "Abgleich mit Jarvis läuft: Eingaben hier und im Handy gelten beide, der zuletzt eingetragene Wert zählt."
    : `Kein Abgleich mit Jarvis: ${j.meldung || "Das Handy antwortet nicht."} Es gelten die Werte dieser Seite.`;
}

/** Speichert die Eingaben beim Helfer. Nimmt er sie nicht an (neu gestartet, Datei kurz gesperrt), holt die Abfrage alle zwei Sekunden es nach. */
async function speichern() {
  speicherUhr = 0;
  const daten = JSON.stringify(speicherDaten());
  try {
    const r = await fetch("api/werte", { method: "POST", headers: { "Content-Type": "application/json" }, body: daten });
    if (r.ok && daten === JSON.stringify(speicherDaten())) z.gesichert = true;
  } catch {}
}

$("senden").addEventListener("click", async () => {
  if (z.sendet || !z.netz || z.fehler.length || zuGross()) return;
  if (offeneMasse().length && !z.bestaetigt) {
    z.bestaetigt = true;
    z.ergebnis = null;
    statusAktualisieren();
    return;
  }
  z.sendet = true;
  z.ergebnis = null;
  z.vomHandy = [];
  statusAktualisieren();
  // Zuerst abgleichen: Was Frank eben noch im Handy eingetragen hat, gehört in das Modell, das gedruckt wird.
  clearTimeout(speicherUhr);
  speicherUhr = 0;
  let jarvisHinweis = "";
  try {
    const vorher = JSON.stringify(aktiv().werte);
    const r = await fetch("api/abgleich", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(speicherDaten()) });
    if (r.ok) {
      z.gesichert = true;
      z.stand = await r.json();
      standUebernehmen(z.stand.gespeichert);
      jarvisAnzeigen();
      const a = aktiv().werte;
      const alt = JSON.parse(vorher);
      z.vomHandy = z.modul.masse.map((m) => m.id).filter((id) => a[id] !== alt[id]);
      if (z.vomHandy.length) jarvisHinweis = ` Aus dem Handy übernommen: ${z.vomHandy.join(", ")}.`;
      else if (z.stand.jarvis?.aktiv && !z.stand.jarvis.verbunden) jarvisHinweis = " Jarvis war nicht erreichbar, es gelten die Werte dieser Seite.";
    }
  } catch {
    // Ohne Antwort des Helfers scheitert gleich auch das Senden und meldet das.
  }
  clearTimeout(rechenUhr);
  rechnen();
  if (!z.netz || z.fehler.length || zuGross()) {
    z.sendet = false;
    statusAktualisieren();
    return;
  }
  try {
    const n = z.netz;
    // Auf dem Server genügen die Werte: Das Modell baut der Rechner mit PrusaSlicer aus denselben Projektdateien.
    const fern = z.stand.fern === true;
    const kopf = new TextEncoder().encode(JSON.stringify({ ...speicherDaten(), punkte: n.positionen.length / 3, dreiecke: n.dreiecke.length / 3 }));
    const start = 4 + kopf.length + ((4 - (kopf.length % 4)) % 4);
    const puffer = new ArrayBuffer(start + n.positionen.byteLength + n.dreiecke.byteLength);
    new DataView(puffer).setUint32(0, kopf.length, true);
    new Uint8Array(puffer).set(kopf, 4);
    new Uint8Array(puffer).set(new Uint8Array(n.positionen.buffer, n.positionen.byteOffset, n.positionen.byteLength), start);
    new Uint8Array(puffer).set(new Uint8Array(n.dreiecke.buffer, n.dreiecke.byteOffset, n.dreiecke.byteLength), start + n.positionen.byteLength);
    const antwort = fern ? await fetch("api/senden", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(speicherDaten()) })
      : await fetch("api/senden", { method: "POST", headers: { "Content-Type": "application/octet-stream" }, body: puffer });
    z.ergebnis = await antwort.json();
    if (typeof z.ergebnis?.meldung !== "string") z.ergebnis = { ok: false, meldung: "Die Übergabe ist fehlgeschlagen." };
    else if (z.ergebnis.ok) z.ergebnis.meldung += jarvisHinweis;
  } catch {
    z.ergebnis = { ok: false, meldung: "Die Übergabe ist fehlgeschlagen: Der Helfer antwortet nicht." };
  }
  z.sendet = false;
  z.bestaetigt = false;
  statusAktualisieren();
});

async function modellLaden() {
  z.modul = await import(`./projekt/modell.mjs?v=${encodeURIComponent(z.stand.modellStand)}`);
  z.dateien = await dateienLaden(z.modul, async (name) => {
    const r = await fetch(`projekt/netz/${encodeURIComponent(name)}?v=${encodeURIComponent(z.stand.modellStand)}`);
    if (!r.ok) throw new Error(`Die Netzdatei „${name}“ fehlt im Projektordner.`);
    return r.arrayBuffer();
  });
  // Eingaben bleiben vollständig erhalten, auch wenn ein Buchstabe gerade fehlt oder anders heißt:
  // Was nicht zum aktuellen Modell passt, wird beim Rechnen übergangen (siehe aktiv()), nie gelöscht.
  const name = z.modul.name || "Modell";
  $("titel").textContent = name;
  document.title = `${name} · CAD Skill`;
  formularBauen();
  if (!z.modul.masse.some((m) => m.id === z.gewaehlt)) z.gewaehlt = z.aktiv = null;
}

// Nur solange Frank die Seite wirklich bedient, fragt der Helfer das Handy im Schnelltakt.
let bedient = Date.now();
for (const art of ["pointerdown", "pointermove", "keydown", "wheel"]) addEventListener(art, () => (bedient = Date.now()), { passive: true });

async function standHolen() {
  const aktivJetzt = document.visibilityState === "visible" && Date.now() - bedient < 5 * 60000;
  const r = await fetch(`api/stand?aktiv=${aktivJetzt ? 1 : 0}`, { cache: "no-store" });
  if (!r.ok) throw new Error("stand");
  return r.json();
}

async function start() {
  try {
    z.wasm = await geometrieLaden();
    z.stand = await standHolen();
    const g = z.stand.gespeichert || {};
    for (const [k, v] of Object.entries(g.werte || {})) if (Number.isFinite(v)) z.eingaben[k] = v;
    z.gemessen = new Set(g.gemessen || []);
    z.geloest = new Set(g.geloest || []);
    z.festgelegt = new Set(g.festgelegt || []);
    z.namen = g.namen && typeof g.namen === "object" ? { ...g.namen } : {};
    z.zeiten = g.zeiten && typeof g.zeiten === "object" ? { ...g.zeiten } : {};
    $("fassung").textContent = `CAD Skill ${z.stand.skillVersion}`;
    await modellLaden();
    druckAnzeigen();
    wandAnzeigen();
    fotosAnzeigen();
    jarvisAnzeigen();
    schaetzungAnzeigen();
    rechnen();
  } catch (e) {
    // Etwa ein Tippfehler in modell.mjs: Sobald der Assistent ihn behoben hat, lädt die Seite von selbst.
    $("meldung").className = "fehler";
    $("meldung").textContent = `Die Seite konnte das Modell nicht laden: ${e?.message || e}. Neuer Versuch läuft …`;
    setTimeout(() => location.reload(), 5000);
    return;
  }
  // Änderungen des Assistenten an Modell oder Druckeinstellungen kommen ohne Neuladen an.
  // Im Hintergrund ruht die Abfrage (Akku und Datenvolumen am Handy); beim Zurückkehren holt sie sofort nach.
  let laeuft = false;
  const nachsehen = async () => {
    if (laeuft || (document.hidden && z.gesichert && !z.sendet)) return;
    laeuft = true;
    try {
      const zaehlerVorher = wandZaehler;
      const neuerStand = await standHolen();
      // Kam während der Abfrage eine Wand-Änderung zurück, ist deren Stand neuer als diese Antwort.
      if (wandZaehler !== zaehlerVorher) for (const k of WAND_FELDER) neuerStand[k] = z.stand[k];
      const modellNeu = neuerStand.modellStand !== z.stand.modellStand;
      // Auch „wird geprüft“ → Fehler ist neu: Beides ist nicht druckbereit, der Grund stünde sonst nie da.
      const auftragGeschrieben = neuerStand.auftragStand !== z.stand.auftragStand;
      const auftragNeu = auftragGeschrieben || ["druckBereit", "druckPrueft", "druckFehler"].some((k) => neuerStand[k] !== z.stand[k]);
      const warGetrennt = z.getrennt;
      const fernNeu = neuerStand.fernZaehler !== z.stand.fernZaehler;
      // Kommt während des Sendens etwas aus dem Handy, übernimmt es die nächste Abfrage danach.
      if (z.sendet) neuerStand.fernZaehler = z.stand.fernZaehler;
      z.getrennt = false;
      z.stand = neuerStand;
      if (!z.gesichert && !speicherUhr && !z.sendet) speichern();
      jarvisAnzeigen();
      schaetzungAnzeigen();
      if (fernNeu && !z.sendet) {
        // Im Handy wurde etwas eingetragen: übernehmen, Felder und Modell nachführen.
        standUebernehmen(neuerStand.gespeichert);
        z.ergebnis = null;
        z.bestaetigt = false;
        if (!modellNeu) rechnen();
      }
      if (modellNeu) {
        try {
          await modellLaden();
          z.ergebnis = null;
          rechnen();
        } catch (e) {
          z.fehler = [`Die Modelldatei hat einen Fehler: ${e?.message || e}`];
          statusAktualisieren();
        }
      }
      if (auftragNeu) {
        druckAnzeigen();
        wandAnzeigen();
      }
      fotosAnzeigen();
      if (auftragNeu || warGetrennt) {
        if (auftragGeschrieben) z.ergebnis = null;
        statusAktualisieren();
        if (auftragNeu && !modellNeu) szeneAktualisieren();
      }
    } catch {
      if (!z.getrennt) {
        z.getrennt = true;
        statusAktualisieren();
      }
    } finally {
      laeuft = false;
    }
  };
  setInterval(nachsehen, 2000);
  document.addEventListener("visibilitychange", nachsehen);
}
start();
