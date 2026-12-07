'use strict';
/* DMZ-Karte – eigene, schematische Vektorkarte (kein Spielbild). Positionen über das Tac-Map-Raster. */
(() => {
const D = window.DMZ_DATA || {};
const META = D.meta || {};
const COLS = META.cols || 'ABCDEFGHIJ';
const U = 400;                         // Weltmaß einer Rasterzelle
const X0 = 0, X1 = COLS.length * U;    // 0 … 4000
const Y0 = -U, Y1 = (META.rows || 9) * U; // Zeile 0 (Nordrand) … Zeile 9
const WW = X1 - X0, WH = Y1 - Y0;
const NS = 'http://www.w3.org/2000/svg';
const qs = new URLSearchParams(location.search);
const APP_VERSION = qs.get('v') || 'dev';
const BUILD = qs.get('b') || '';

const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => [...r.querySelectorAll(s)];
const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
function S(tag, attrs, parent) {
  const e = document.createElementNS(NS, tag);
  if (attrs) for (const k in attrs) if (attrs[k] != null) e.setAttribute(k, attrs[k]);
  if (parent) parent.appendChild(e);
  return e;
}
function H(tag, attrs, ...kids) {
  const e = document.createElement(tag);
  if (attrs) for (const k in attrs) {
    const v = attrs[k];
    if (v == null || v === false) continue;
    if (k === 'class') e.className = v;
    else if (k === 'html') e.innerHTML = v;
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v);
  }
  for (const c of kids.flat()) if (c != null && c !== false) e.append(c.nodeType ? c : document.createTextNode(String(c)));
  return e;
}
const esc = s => String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const store = {
  get(k, d) { try { const v = JSON.parse(localStorage.getItem('dmz.' + k)); return v ?? d; } catch { return d; } },
  set(k, v) { localStorage.setItem('dmz.' + k, JSON.stringify(v)); }
};

/* ---------------- Raster ---------------- */
// Rasterzelle "F4" → Weltpunkt (Zellmitte) + Versatz d=[dx,dy] in Zellanteilen (−0.5 … 0.5)
function cellPt(g, d) {
  const m = /^([A-Z])(\d+)$/i.exec(String(g || '').trim());
  if (!m) return null;
  const ci = COLS.indexOf(m[1].toUpperCase());
  const r = parseInt(m[2], 10);
  const dx = d ? d[0] : 0, dy = d ? d[1] : 0;
  return [(ci + 0.5 + dx) * U, (r - 0.5 + dy) * U];
}
// Gitterkoordinaten (gx 0…10, gy −1…9) → Welt
const gw = ([gx, gy]) => [gx * U, gy * U];
function gridRef(x, y) {
  const ci = Math.floor(x / U), r = Math.floor(y / U) + 1;
  if (ci < 0 || ci >= COLS.length || r < 0 || r > (META.rows || 9)) return '–';
  return COLS[ci] + r;
}

/* ---------------- Kategorien + Symbole ---------------- */
const RARITY = {
  common:    { label: 'Gewöhnlich', color: '#b9c2c8' },
  uncommon:  { label: 'Ungewöhnlich (grün)', color: '#5fd068' },
  rare:      { label: 'Selten (blau)', color: '#4aa3ff' },
  epic:      { label: 'Episch (lila)', color: '#b26bff' },
  legendary: { label: 'Legendär (orange)', color: '#ff9a2e' },
  ultra:     { label: 'Ultra (rot)', color: '#ff3b3b' },
  unknown:   { label: 'Seltenheit unbekannt', color: '#8a96a0' }
};
const IC = {
  safe: { d: 'M-7-7h14v14h-14z M-3.2 0a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0 M0-3.2v-2 M4.5-5v2' },
  bank: { d: 'M-8 7h16 M-7 4.5h14 M-5.5 4.5v-5.5 M-1.8 4.5v-5.5 M1.8 4.5v-5.5 M5.5 4.5v-5.5 M-8-2.5L0-8l8 5.5z' },
  vault: { d: 'M-7.5 0a7.5 7.5 0 1 0 15 0a7.5 7.5 0 1 0 -15 0 M-2.2 0a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0 M0-7.5v3.5 M0 4v3.5 M-7.5 0h3.5 M4 0h3.5' },
  key: { d: 'M-8 0a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0 M-0.8 0h8.6 M4.6 0v3.4 M7.6 0v2.6' },
  keyroom: { d: 'M-6-8h12v16h-12z M-3.5 1.5a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0 M-1.9 3v2.6 M3.2-1v2' },
  hospital: { d: 'M-2.4-7h4.8v4.6h4.6v4.8h-4.6v4.6h-4.8v-4.6h-4.6v-4.8h4.6z', fill: true },
  military: { d: 'M0-8l2.3 5 5.5.6-4.1 3.7 1.2 5.4L0 4l-4.9 2.7 1.2-5.4-4.1-3.7 5.5-.6z', fill: true },
  fortress: { d: 'M-8 7v-11h3v3h3v-3h4v3h3v-3h3v11z M-2 7v-4h4v4' },
  boss: { d: 'M-8 5h16l-1.5-9-4 4L0-7l-2.5 7-4-4z M-8 7.5h16', fill: true },
  loot: { d: 'M0-8l7 5.5L0 8l-7-10.5z M-7-2.5h14 M-3.2-8l-.6 5.5L0 8l3.8-10.5L3.2-8' },
  secret: { d: 'M-8.5 0q8.5-9.5 17 0q-8.5 9.5-17 0z M-2.6 0a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0' },
  mission: { d: 'M-5 8v-16 M-5-8h11l-3 4 3 4h-11' },
  drone: { d: 'M-4-4l8 8 M4-4l-8 8 M-8.5-4.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0 M3.5-4.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0 M-8.5 4.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0 M3.5 4.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0' },
  supply: { d: 'M-7-2h14v9h-14z M-7-2l14 9 M7-2l-14 9 M-6-2q6-9 12 0 M0-6.5v4.5' },
  exfil: { d: 'M0-8l6.5 6.5h-4v9h-5v-9h-4z', fill: true },
  police: { d: 'M0-8l7 3v4c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9v-4z M0-3.5l1.2 2.4 2.6.3-1.9 1.8.5 2.6L0 2.3l-2.4 1.3.5-2.6-1.9-1.8 2.6-.3z' },
  fire: { d: 'M0-8c3 3.5 6 6 6 10a6 6 0 0 1-12 0c0-2.5 1.5-4 3-5.5 0 2.5 1 3.5 2 3.5 0-3 1-5.5 1-8z', fill: true },
  uav: { d: 'M0 8v-9 M-5-5a7 7 0 0 1 10 0 M-7.5-7.5a10.6 10.6 0 0 1 15 0 M-2.5-2.5a3.5 3.5 0 0 1 5 0 M-3 8h6' },
  tower: { d: 'M-3 8l3-15 3 15 M-4.8 3h9.6 M-3.9-1.5h7.8 M-8-6.5l2.5 2.5 M8-6.5l-2.5 2.5' },
  gas: { d: 'M-6 8v-14h8v14z M-4-4h4v3h-4z M2-3h2.5v7a1.5 1.5 0 0 0 3 0v-8l-2.5-2.5' },
  cache: { d: 'M-7-3h14v10h-14z M-7-3l2-4h10l2 4 M-2.5 2h5' },
  silo: { d: 'M-6 8v-12a6 4 0 0 1 12 0v12 M-6-4h12 M-2.5 8v-5h5v5' },
  portal: { d: 'M-7 8v-10a7 7 0 0 1 14 0v10 M-3.5 8v-8a3.5 3.5 0 0 1 7 0v8' },
  event: { d: 'M2-9l-8 11h6l-2 7 8-11h-6z', fill: true },
  sam: { d: 'M-7 7h14 M-5 7l3-6h4l3 6 M-1 1l6-9 M1 1l6-9 M4.5-8.5l2.5-.5-.5 2.5' },
  custom: { d: 'M0 8.5c-4-5-6.5-8-6.5-11a6.5 6.5 0 0 1 13 0c0 3-2.5 6-6.5 11z M-2.4-2.5a2.4 2.4 0 1 0 4.8 0a2.4 2.4 0 1 0 -4.8 0' }
};
const CATS = {
  safe:     { label: 'Safes',                 color: '#f5b83d', icon: 'safe',     group: 'Wertvoll' },
  bank:     { label: 'Banken & Tresore',      color: '#ffd84d', icon: 'bank',     group: 'Wertvoll' },
  keyroom:  { label: 'Schlüsselräume',        color: '#c77dff', icon: 'keyroom',  group: 'Wertvoll' },
  keyfind:  { label: 'Schlüssel-Fundorte',    color: '#ff9a2e', icon: 'key',      group: 'Wertvoll' },
  loot:     { label: 'Top-Lootspots',         color: '#3fd8e8', icon: 'loot',     group: 'Wertvoll' },
  secret:   { label: 'Geheime Spots',         color: '#b388ff', icon: 'secret',   group: 'Wertvoll' },
  silo:     { label: 'Bunker & Silos',        color: '#9c8cff', icon: 'silo',     group: 'Wertvoll' },
  hospital: { label: 'Krankenhaus & Kliniken', color: '#46d17d', icon: 'hospital', group: 'Orte' },
  military: { label: 'Militär & Compounds',   color: '#e0524a', icon: 'military', group: 'Orte' },
  fortress: { label: 'Festungen',             color: '#c94f6d', icon: 'fortress', group: 'Orte' },
  police:   { label: 'Polizeiwachen',         color: '#4a8cff', icon: 'police',   group: 'Orte' },
  fire:     { label: 'Feuerwachen',           color: '#ff6b4a', icon: 'fire',     group: 'Orte' },
  boss:     { label: 'Bosse & Lieutenants',   color: '#ff4d6d', icon: 'boss',     group: 'Gegner' },
  mission:  { label: 'Nebenmissionen',        color: '#5aa9ff', icon: 'mission',  group: 'Aufträge & Nachschub' },
  supply:   { label: 'Nachschubkisten',       color: '#ffa94d', icon: 'supply',   group: 'Aufträge & Nachschub' },
  drone:    { label: 'Drohnen',               color: '#3dd6a5', icon: 'drone',    group: 'Aufträge & Nachschub' },
  sam:      { label: 'SAM-Stellungen',        color: '#ff7b54', icon: 'sam',      group: 'Aufträge & Nachschub' },
  event:    { label: 'Weltereignisse',        color: '#ffe066', icon: 'event',    group: 'Aufträge & Nachschub' },
  cache:    { label: 'Munitions-/Westenlager', color: '#a4b0b8', icon: 'cache',   group: 'Aufträge & Nachschub' },
  exfil:    { label: 'Exfil-Punkte',          color: '#8be04e', icon: 'exfil',    group: 'Bewegung & Technik' },
  portal:   { label: 'Zugänge (X01)',         color: '#ff3d81', icon: 'portal',   group: 'Bewegung & Technik' },
  uav:      { label: 'UAV-Türme',             color: '#c4cdd3', icon: 'uav',      group: 'Bewegung & Technik' },
  tower:    { label: 'Lieutenant-Türme',      color: '#ffb347', icon: 'tower',    group: 'Bewegung & Technik' },
  gas:      { label: 'Tankstellen',           color: '#8d99ae', icon: 'gas',      group: 'Bewegung & Technik' },
  custom:   { label: 'Eigene Markierungen',   color: '#ffffff', icon: 'custom',   group: 'Eigene' }
};
const THREAT = {
  low: { label: 'Niedrig', color: '#3fbf6a' }, medium: { label: 'Mittel', color: '#e8c23a' },
  high: { label: 'Hoch', color: '#f08a2e' }, critical: { label: 'Kritisch', color: '#e5483d' },
  extreme: { label: 'Extrem', color: '#a54bd6' }
};
const CONF = { hoch: 'Position gut belegt', mittel: 'Position aus Fan-Raster, ±1 Feld möglich', niedrig: 'Einzelquelle oder geschätzt' };

function iconSvg(cat, size = 24, colorOverride) {
  const c = CATS[cat] || CATS.custom, ic = IC[c.icon] || IC.custom;
  const col = colorOverride || c.color;
  return `<svg class="cico" viewBox="-13 -13 26 26" width="${size}" height="${size}"><circle r="12" fill="${col}" stroke="#0b0f12" stroke-width="1.6"/>` +
    `<path d="${ic.d}" transform="scale(.82)" fill="${ic.fill ? '#0b0f12' : 'none'}" stroke="#0b0f12" stroke-width="${ic.fill ? 0.6 : 1.9}" stroke-linecap="round" stroke-linejoin="round"/></svg>`;
}

/* ---------------- Daten aufbereiten ---------------- */
const markers = [];
const byId = new Map();
// metaradar.gg-Pixel → Welt (trifft 138/138 Rasterangaben), siehe CLAUDE.md
const CAL = META.pxCal || { ax: 39 / 25.13, bx: -758 * 39 / 25.13, ay: 28.5 / 18.01, by: 680 - 1471 * 28.5 / 18.01 };
function posOf(o) {
  if (!o) return null;
  if (o.p) return o.p;
  if (o.w) return o.w;
  if (o.at) return gw(o.at);
  if (o.px) return [CAL.ax * o.px[0] + CAL.bx, CAL.ay * o.px[1] + CAL.by];
  return cellPt(o.g, o.d);
}
function addMarker(m) {
  if (!m.p) { const ex = !!(m.w || m.at || m.px); m.p = posOf(m); if (ex) m.pFixed = true; }
  if (!m.p) return;
  markers.push(m); byId.set(m.id, m);
}
(D.markers || []).forEach(addMarker);

// Schlüssel → Tür-Marker (Schlüsselraum) + Fundort-Marker
const keys = (D.keys || []).map(k => ({ ...k, rarity: RARITY[k.rarity] ? k.rarity : 'unknown' }));
const keyDoors = new Map();
for (const k of keys) {
  const findId = 'find-' + k.id;
  const hasFind = !!(k.find && (k.find.w || k.find.g || k.find.p || k.find.at || k.find.px));
  const doors = k.doors || (k.door ? [k.door] : []);
  const ids = [];
  doors.forEach((dr, i) => {
    const doorId = 'door-' + k.id + (dr.id != null ? '-' + dr.id : (doors.length > 1 ? '-' + i : ''));
    ids.push(doorId);
    addMarker({ id: doorId, cat: 'keyroom', name: dr.name || k.room || k.name, w: dr.w, g: dr.g, d: dr.d, at: dr.at, px: dr.px,
      poi: dr.poi || k.poi, desc: dr.text || k.roomText, how: k.how, loot: k.loot,
      req: `${k.name} (${RARITY[k.rarity].label})`, keyfrom: k.find ? k.find.text : null,
      risk: k.risk, conf: dr.conf || k.conf, src: k.src, rarity: k.rarity, keyId: k.id,
      link: hasFind ? findId : (k.find && k.find.ref) || null });
  });
  keyDoors.set(k.id, ids);
  if (hasFind) {
    addMarker({ id: findId, cat: 'keyfind', name: k.name, w: k.find.w, g: k.find.g, d: k.find.d, at: k.find.at, px: k.find.px,
      poi: k.find.poi || k.poi, desc: k.find.text, how: k.find.how, loot: `Öffnet: ${k.room || '–'}${k.loot ? ' · ' + k.loot : ''}`,
      risk: k.risk, conf: k.find.conf || k.conf, src: k.src, rarity: k.rarity, keyId: k.id, link: ids[0] || null });
  }
}
// Fundort per Referenz (z. B. Lieutenant): Boss <-> Tür verbinden
for (const k of keys) {
  if (!k.find || !k.find.ref) continue;
  const b = byId.get(k.find.ref), ids = keyDoors.get(k.id) || [];
  if (b && ids[0]) { if (!b.link) b.link = ids[0]; b.dropKey = (b.dropKey ? b.dropKey + ', ' : '') + k.name; }
}

// Eigene Markierungen
let custom = store.get('custom', []);
function syncCustom() {
  for (let i = markers.length - 1; i >= 0; i--) if (markers[i].cat === 'custom') { byId.delete(markers[i].id); markers.splice(i, 1); }
  custom.forEach(c => addMarker({ ...c, cat: 'custom', conf: 'hoch' }));
}
syncCustom();

// Marker in derselben Zelle ohne Versatz sanft auffächern
(function spread() {
  const groups = new Map();
  for (const m of markers) {
    if (m.d) continue;
    // exakte Positionen nur bündeln, wenn sie fast deckungsgleich sind (< ~8 Einheiten)
    const k = m.pFixed ? 'f' + Math.round(m.p[0] / 8) + ',' + Math.round(m.p[1] / 8) : Math.round(m.p[0]) + ',' + Math.round(m.p[1]);
    if (!groups.has(k)) groups.set(k, []);
    groups.get(k).push(m);
  }
  for (const [key, list] of groups) {
    if (list.length < 2) continue;
    const [cx, cy] = list[0].p, r = key[0] === 'f' ? 10 + list.length * 3 : 34 + list.length * 6;
    list.forEach((m, i) => { const a = -Math.PI / 2 + i * 2 * Math.PI / list.length; m.p = [cx + Math.cos(a) * r, cy + Math.sin(a) * r]; });
  }
})();

const routes = (D.routes || []).map(r => ({ ...r, builtin: true }));
let myRoutes = store.get('myRoutes', []);
function stationPt(s) { if (s.ref && byId.get(s.ref)) return byId.get(s.ref).p; return s.p || s.w || s.g || s.at ? posOf(s) : null; }

/* ---------------- Zustand ---------------- */
const allCats = Object.keys(CATS);
const st = {
  cats: Object.assign(Object.fromEntries(allCats.map(c => [c, false])), store.get('cats', {})),
  opts: Object.assign({ grid: true, poi: true, labels: false, cluster: true, hideDone: false, conf: false, zones: false, origZones: true }, store.get('opts', {})),
  done: new Set(store.get('done', [])),
  fav: new Set(store.get('fav', [])),
  notes: store.get('notes', {}),
  sel: null, route: null, mode: null, hover: null
};
const save = () => {
  store.set('cats', st.cats); store.set('opts', st.opts); store.set('done', [...st.done]);
  store.set('fav', [...st.fav]); store.set('notes', st.notes); store.set('custom', custom); store.set('myRoutes', myRoutes);
};

/* ---------------- SVG-Grundgerüst ---------------- */
const svg = $('#map'), world = $('#world'), overlay = $('#overlay'), defs = $('#defs'), stage = $('#stage');

function smooth(pts, closed, k = 1) {
  const p = pts;
  const f = q => q[0].toFixed(1) + ',' + q[1].toFixed(1);
  if (p.length < 3) return 'M' + p.map(f).join('L') + (closed ? 'Z' : '');
  const n = p.length, get = i => closed ? p[(i + n) % n] : p[clamp(i, 0, n - 1)];
  let d = 'M' + f(p[0]);
  const last = closed ? n : n - 1;
  for (let i = 0; i < last; i++) {
    const p0 = get(i - 1), p1 = get(i), p2 = get(i + 1), p3 = get(i + 2);
    const c1 = [p1[0] + (p2[0] - p0[0]) / 6 * k, p1[1] + (p2[1] - p0[1]) / 6 * k];
    const c2 = [p2[0] - (p3[0] - p1[0]) / 6 * k, p2[1] - (p3[1] - p1[1]) / 6 * k];
    d += 'C' + f(c1) + ' ' + f(c2) + ' ' + f(p2);
  }
  return d + (closed ? 'Z' : '');
}
const poly = pts => 'M' + pts.map(q => q[0].toFixed(1) + ',' + q[1].toFixed(1)).join('L') + 'Z';
function rng(seed) { let a = seed >>> 0; return () => { a |= 0; a = a + 0x6D2B79F5 | 0; let t = Math.imul(a ^ a >>> 15, 1 | a); t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return ((t ^ t >>> 14) >>> 0) / 4294967296; }; }
function hash(s) { let h = 2166136261; for (const c of String(s)) { h ^= c.charCodeAt(0); h = Math.imul(h, 16777619); } return h >>> 0; }
function inPoly(x, y, pts) {
  let c = false;
  for (let i = 0, j = pts.length - 1; i < pts.length; j = i++) {
    const [xi, yi] = pts[i], [xj, yj] = pts[j];
    if (((yi > y) !== (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi) + xi)) c = !c;
  }
  return c;
}
function segDist(px, py, x1, y1, x2, y2) {
  const dx = x2 - x1, dy = y2 - y1, l = dx * dx + dy * dy;
  let t = l ? ((px - x1) * dx + (py - y1) * dy) / l : 0; t = clamp(t, 0, 1);
  const qx = x1 + t * dx - px, qy = y1 + t * dy - py; return Math.sqrt(qx * qx + qy * qy);
}
function circlePath([x, y], r) { return `M${x - r},${y}a${r},${r} 0 1 0 ${2 * r},0a${r},${r} 0 1 0 ${-2 * r},0Z`; }
function centroid(pts) { let x = 0, y = 0; for (const p of pts) { x += p[0]; y += p[1]; } return [x / pts.length, y / pts.length]; }

function buildDefs() {
  defs.innerHTML = `
  <pattern id="pForest" width="34" height="34" patternUnits="userSpaceOnUse">
    <rect width="34" height="34" fill="#22382a"/>
    <circle cx="8" cy="9" r="6" fill="#28432f"/><circle cx="25" cy="22" r="7" fill="#264030"/><circle cx="24" cy="6" r="4" fill="#2c4934"/><circle cx="9" cy="27" r="5" fill="#2a4532"/>
  </pattern>
  <pattern id="pField" width="40" height="40" patternUnits="userSpaceOnUse" patternTransform="rotate(28)">
    <rect width="40" height="40" fill="#3b4a2c"/><rect width="40" height="18" fill="#425234"/><path d="M0 9h40M0 29h40" stroke="#4b5c39" stroke-width="2"/>
  </pattern>
  <pattern id="pRice" width="60" height="60" patternUnits="userSpaceOnUse">
    <rect width="60" height="60" fill="#3d5a43"/><rect x="2" y="2" width="27" height="27" fill="#466b4c"/><rect x="31" y="31" width="27" height="27" fill="#466b4c"/><rect x="31" y="2" width="27" height="27" fill="#41634a"/><rect x="2" y="31" width="27" height="27" fill="#4a6f50"/>
  </pattern>
  <pattern id="pRad" width="26" height="26" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
    <rect width="26" height="26" fill="rgba(150,230,60,.10)"/><rect width="9" height="26" fill="rgba(150,230,60,.20)"/>
  </pattern>
  <pattern id="pBorder" width="18" height="18" patternUnits="userSpaceOnUse" patternTransform="rotate(-45)">
    <rect width="18" height="18" fill="rgba(120,20,20,.16)"/><rect width="5" height="18" fill="rgba(160,30,30,.22)"/>
  </pattern>
  <radialGradient id="gMount"><stop offset="0" stop-color="#6b6a58"/><stop offset=".55" stop-color="#525646"/><stop offset="1" stop-color="#3d4636"/></radialGradient>
  <radialGradient id="gVignette" cx=".5" cy=".5" r=".75"><stop offset=".6" stop-color="rgba(0,0,0,0)"/><stop offset="1" stop-color="rgba(0,0,0,.45)"/></radialGradient>
  <linearGradient id="gSea" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#173a4f"/><stop offset="1" stop-color="#0e2433"/></linearGradient>
  <filter id="fSoft" x="-5%" y="-5%" width="110%" height="110%"><feGaussianBlur stdDeviation="6"/></filter>`;
}

const AREA_FILL = {
  urban: '#3a3f44', town: '#45493f', village: '#4a5040', industrial: '#3b3d3c', port: '#3a4144', military: '#404634',
  airfield: '#3d4238', prison: '#44413b', farm: 'url(#pField)', rice: 'url(#pRice)', forest: 'url(#pForest)',
  park: '#2f4a33', plaza: '#4a4d50', rad: 'url(#pRad)', restricted: 'url(#pBorder)'
};
const BLD = { // Bebauung je Gebietstyp
  urban:      { step: 34, fill: .88, min: 14, max: 30, col: '#5a6168', gap: 16 },
  town:       { step: 34, fill: .62, min: 10, max: 20, col: '#6a6a5e', gap: 14 },
  village:    { step: 44, fill: .40, min: 8, max: 15, col: '#77705d', gap: 12 },
  industrial: { step: 70, fill: .72, min: 26, max: 56, col: '#5d6264', gap: 18 },
  port:       { step: 62, fill: .62, min: 18, max: 48, col: '#63696c', gap: 18 },
  military:   { step: 60, fill: .52, min: 16, max: 38, col: '#5e6450', gap: 16 },
  prison:     { step: 54, fill: .62, min: 16, max: 34, col: '#6a655a', gap: 14 },
  airfield:   { step: 90, fill: .30, min: 26, max: 60, col: '#5e6450', gap: 30 },
  farm:       { step: 120, fill: .10, min: 8, max: 14, col: '#7a7060', gap: 12 },
  rice:       { step: 140, fill: .06, min: 8, max: 12, col: '#7a7060', gap: 12 }
};

let roadSegs = [], noBuild = [];
function genBuildings(area, seed) {
  const cfg = BLD[area.type]; if (!cfg) return '';
  const pts = area.pw;
  const r = rng(seed);
  let minx = 1e9, miny = 1e9, maxx = -1e9, maxy = -1e9;
  for (const [x, y] of pts) { minx = Math.min(minx, x); miny = Math.min(miny, y); maxx = Math.max(maxx, x); maxy = Math.max(maxy, y); }
  const cx = (minx + maxx) / 2, cy = (miny + maxy) / 2, R = Math.hypot(maxx - minx, maxy - miny) / 2;
  const ang = (area.angle || 0) * Math.PI / 180, ca = Math.cos(ang), sa = Math.sin(ang);
  const step = cfg.step * (area.density ? 1 / area.density : 1);
  let d = '';
  const segs = roadSegs.filter(s => Math.min(s[0], s[2]) < maxx + 60 && Math.max(s[0], s[2]) > minx - 60 && Math.min(s[1], s[3]) < maxy + 60 && Math.max(s[1], s[3]) > miny - 60);
  for (let ly = -R; ly < R; ly += step) for (let lx = -R; lx < R; lx += step) {
    if (r() > cfg.fill) continue;
    const jx = lx + (r() - .5) * step * .25, jy = ly + (r() - .5) * step * .25;
    const wx = cx + jx * ca - jy * sa, wy = cy + jx * sa + jy * ca;
    if (!inPoly(wx, wy, pts)) continue;
    let blocked = false;
    for (const nb of noBuild) if (nb.c ? Math.hypot(wx - nb.c[0], wy - nb.c[1]) < nb.r : inPoly(wx, wy, nb.pts)) { blocked = true; break; }
    if (blocked) continue;
    const w = cfg.min + r() * (cfg.max - cfg.min), h = cfg.min + r() * (cfg.max - cfg.min);
    let near = false;
    for (const s of segs) if (segDist(wx, wy, s[0], s[1], s[2], s[3]) < s[4] + Math.max(w, h) * .6 + cfg.gap * .3) { near = true; break; }
    if (near) continue;
    const hw = w / 2, hh = h / 2;
    const c = [[-hw, -hh], [hw, -hh], [hw, hh], [-hw, hh]].map(([a, b]) => [wx + a * ca - b * sa, wy + a * sa + b * ca]);
    d += poly(c);
  }
  return d;
}

function contours(pw, levels, seed) {
  const c = centroid(pw), r = rng(seed); let d = '';
  for (let k = 1; k <= levels; k++) {
    const f = 1 - k / (levels + 1);
    const pts = pw.map(([x, y]) => { const j = 1 + (r() - .5) * .06; return [c[0] + (x - c[0]) * f * j, c[1] + (y - c[1]) * f * j]; });
    d += smooth(pts, true) + ' ';
  }
  return d;
}

function buildTerrain() {
  world.innerHTML = '';
  const T = D.terrain || {};
  const g = S('g', { id: 'terrain' }, world);
  S('rect', { x: X0 - 4000, y: Y0 - 4000, width: WW + 8000, height: WH + 8000, fill: 'url(#gSea)', class: 'sea' }, g);

  // Landmassen mit Flachwasser- und Strandsaum
  const land = (T.land || []).map(p => p.map(gw));
  const landD = land.map(p => smooth(p, true, .7)).join(' ');
  S('path', { d: landD, fill: 'none', stroke: '#1f5068', 'stroke-width': 120, 'stroke-linejoin': 'round', opacity: .55 }, g);
  S('path', { d: landD, fill: 'none', stroke: '#2a6a84', 'stroke-width': 50, 'stroke-linejoin': 'round', opacity: .6 }, g);
  S('path', { d: landD, fill: 'none', stroke: '#b8a77c', 'stroke-width': 16, 'stroke-linejoin': 'round' }, g);
  S('path', { d: landD, fill: '#3e4a35' }, g);

  // Geländegrund: leichtes Rauschen durch große Flecken
  const noise = S('g', { opacity: .35 }, g);
  const rn = rng(7);
  if (!land.length) noise.remove();
  for (let i = 0; i < (land.length ? 260 : 0); i++) {
    const x = X0 + rn() * WW, y = Y0 + rn() * WH;
    S('circle', { cx: x, cy: y, r: 40 + rn() * 140, fill: rn() > .5 ? '#46523b' : '#36422f' }, noise);
  }
  // Rauschen auf Land beschneiden
  const clip = S('clipPath', { id: 'cLand' }, defs); S('path', { d: landD }, clip);
  noise.setAttribute('clip-path', 'url(#cLand)');

  // Gebiete (Wald, Felder, Siedlungen, Sperrzonen …)
  const areas = (T.areas || []).map(a => ({ ...a, pw: a.poly.map(gw) }));
  const order = ['forest', 'farm', 'rice', 'park', 'restricted', 'rad', 'airfield', 'military', 'prison', 'village', 'town', 'industrial', 'port', 'urban', 'plaza'];
  areas.sort((a, b) => order.indexOf(a.type) - order.indexOf(b.type));
  const gAreas = S('g', {}, g);
  for (const a of areas) {
    if (a.type === 'mountain') continue;
    const smoothA = !['urban', 'industrial', 'port', 'airfield', 'military', 'prison', 'plaza'].includes(a.type);
    S('path', { d: smoothA ? smooth(a.pw, true, .8) : poly(a.pw), fill: AREA_FILL[a.type] || '#444',
      stroke: a.type === 'restricted' ? 'rgba(200,50,50,.5)' : 'rgba(0,0,0,.18)', 'stroke-width': a.type === 'restricted' ? 6 : 3,
      'stroke-dasharray': a.type === 'restricted' ? '30 18' : null, opacity: a.opacity || 1 }, gAreas);
  }

  // Berge mit Höhenlinien
  const gM = S('g', {}, g);
  for (const m of (T.mountains || [])) {
    const pw = m.poly.map(gw);
    S('path', { d: smooth(pw, true, .9), fill: 'url(#gMount)', opacity: .85 }, gM);
    S('path', { d: contours(pw, m.levels || 6, hash(m.name || 'm')), fill: 'none', stroke: 'rgba(230,220,190,.22)', 'stroke-width': 3 }, gM);
    if (m.peak) {
      const [px, py] = gw(m.peak);
      S('path', { d: `M${px - 18},${py + 12}L${px},${py - 16}L${px + 18},${py + 12}Z`, fill: '#d9d3bd', stroke: '#2b2b25', 'stroke-width': 3 }, gM);
    }
  }

  // Seen / Becken
  for (const w of (T.water || [])) S('path', { d: smooth(w.map(gw), true, .8), fill: '#1c4a63', stroke: '#2a6a84', 'stroke-width': 8 }, g);

  // Flüsse
  const gR = S('g', { 'stroke-linecap': 'round', 'stroke-linejoin': 'round', fill: 'none' }, g);
  for (const r of (T.rivers || [])) {
    const d = smooth(r.pts.map(gw), false, 1);
    const w = r.w || 70;
    S('path', { d, stroke: '#b8a77c', 'stroke-width': w + 16, opacity: .55 }, gR);
    S('path', { d, stroke: '#21546e', 'stroke-width': w }, gR);
    S('path', { d, stroke: '#2d6c8a', 'stroke-width': w * .45, opacity: .6 }, gR);
  }

  // Straßen + Schienen
  roadSegs = [];
  const RW = { hw: [34, 24, '#c9b26a'], main: [24, 15, '#a8a49a'], minor: [14, 8, '#8f8a7e'], track: [9, 4, '#7c7461'] };
  const gRoad = S('g', { fill: 'none', 'stroke-linecap': 'round', 'stroke-linejoin': 'round' }, g);
  const roads = (T.roads || []).map(r => ({ ...r, pw: r.pts.map(gw) }));
  for (const pass of [0, 1]) for (const r of roads) {
    if (r.cls === 'rail' || r.cls === 'mono') continue;
    const [cw, fw, col] = RW[r.cls] || RW.minor;
    const d = r.straight ? 'M' + r.pw.map(q => q.join(',')).join('L') : smooth(r.pw, false, 1);
    if (pass === 0) S('path', { d, stroke: '#1b1d1c', 'stroke-width': cw, opacity: .85 }, gRoad);
    else S('path', { d, stroke: col, 'stroke-width': fw, 'stroke-dasharray': r.cls === 'track' ? '18 12' : null }, gRoad);
  }
  for (const r of roads) for (let i = 1; i < r.pw.length; i++) roadSegs.push([r.pw[i - 1][0], r.pw[i - 1][1], r.pw[i][0], r.pw[i][1], (RW[r.cls] || RW.minor)[0] / 2]);
  for (const rv of (T.rivers || [])) { const pw = rv.pts.map(gw); for (let i = 1; i < pw.length; i++) roadSegs.push([pw[i - 1][0], pw[i - 1][1], pw[i][0], pw[i][1], (rv.w || 70) / 2 + 14]); }
  noBuild = [];
  for (const a of areas) if (['plaza', 'park'].includes(a.type)) noBuild.push({ pts: a.pw });
  for (const f of (T.features || [])) if (f.c && ['stadium', 'dome', 'dish', 'tower'].includes(f.type)) noBuild.push({ c: gw(f.c), r: (f.rx || f.r || f.s || 40) + 30 });
  for (const w of (T.water || [])) noBuild.push({ pts: w.map(gw) });
  for (const r of roads) {
    if (r.cls !== 'rail' && r.cls !== 'mono') continue;
    const d = smooth(r.pw, r.closed, 1) + (r.closed ? '' : '');
    S('path', { d, stroke: '#141516', 'stroke-width': r.cls === 'mono' ? 16 : 12 }, gRoad);
    S('path', { d, stroke: r.cls === 'mono' ? '#7fb8d6' : '#d6d1c4', 'stroke-width': r.cls === 'mono' ? 6 : 5, 'stroke-dasharray': r.cls === 'mono' ? null : '22 18' }, gRoad);
  }
  // Brücken
  for (const b of (T.bridges || [])) {
    const [a, c] = [gw(b[0]), gw(b[1])];
    S('path', { d: `M${a}L${c}`, stroke: '#121314', 'stroke-width': 34, 'stroke-linecap': 'butt' }, gRoad);
    S('path', { d: `M${a}L${c}`, stroke: b[2] === 'pontoon' ? '#8c7b5a' : '#c2bcae', 'stroke-width': 20, 'stroke-linecap': 'butt', 'stroke-dasharray': b[2] === 'pontoon' ? '16 6' : null }, gRoad);
  }

  // Bebauung
  const gB = S('g', {}, g);
  areas.forEach((a, i) => {
    const d = genBuildings(a, hash(a.name || 'a' + i));
    if (!d) return;
    S('path', { d, fill: (BLD[a.type] || {}).col || '#666', stroke: 'rgba(0,0,0,.45)', 'stroke-width': 2 }, gB);
  });

  // Sondergeometrie (Rollbahnen, Mauern, Stadion, Kuppeln …)
  const gX = S('g', {}, g);
  for (const f of (T.features || [])) {
    if (f.type === 'runway') {
      const [a, b] = [gw(f.a), gw(f.b)];
      S('path', { d: `M${a}L${b}`, stroke: '#2a2c2c', 'stroke-width': f.w || 70 }, gX);
      S('path', { d: `M${a}L${b}`, stroke: '#d8d8d0', 'stroke-width': 4, 'stroke-dasharray': '40 30' }, gX);
    } else if (f.type === 'wall') {
      S('path', { d: poly(f.pts.map(gw)), fill: 'none', stroke: '#9a9488', 'stroke-width': f.w || 10, 'stroke-dasharray': f.dash || null }, gX);
    } else if (f.type === 'stadium') {
      const [x, y] = gw(f.c);
      S('ellipse', { cx: x, cy: y, rx: f.rx || 150, ry: f.ry || 115, fill: '#55595c', stroke: '#1b1d1c', 'stroke-width': 6 }, gX);
      S('path', { d: `M${x},${y + 70}l70,-70l-70,-70l-70,70z`, fill: '#5b8a4e', stroke: '#c8b48a', 'stroke-width': 5 }, gX);
    } else if (f.type === 'dome') {
      const [x, y] = gw(f.c);
      S('circle', { cx: x, cy: y, r: f.r || 70, fill: '#8d9295', stroke: '#2a2c2c', 'stroke-width': 6 }, gX);
      S('circle', { cx: x, cy: y, r: (f.r || 70) * .55, fill: '#a5aaad' }, gX);
      if (f.broken) S('path', { d: `M${x - 30},${y - 50}l25,35l-10,20l30,15`, stroke: '#1d1f20', 'stroke-width': 8, fill: 'none' }, gX);
    } else if (f.type === 'tower') {
      const [x, y] = gw(f.c);
      S('rect', { x: x - (f.s || 30), y: y - (f.s || 30), width: (f.s || 30) * 2, height: (f.s || 30) * 2, fill: '#7b8389', stroke: '#141516', 'stroke-width': 4 }, gX);
      S('rect', { x: x - (f.s || 30) * .5, y: y - (f.s || 30) * .5, width: f.s || 30, height: f.s || 30, fill: '#9aa3a9' }, gX);
    } else if (f.type === 'dish') {
      const [x, y] = gw(f.c);
      S('circle', { cx: x, cy: y, r: f.r || 40, fill: '#c9cdd0', stroke: '#2a2c2c', 'stroke-width': 5 }, gX);
      S('circle', { cx: x, cy: y, r: 6, fill: '#2a2c2c' }, gX);
    } else if (f.type === 'pier') {
      S('path', { d: 'M' + f.pts.map(gw).map(q => q.join(',')).join('L'), stroke: '#6f6758', 'stroke-width': f.w || 40, fill: 'none', 'stroke-linecap': 'square' }, gX);
    } else if (f.type === 'dam') {
      const [a, b] = [gw(f.a), gw(f.b)];
      S('path', { d: `M${a}L${b}`, stroke: '#a7a59c', 'stroke-width': 44 }, gX);
      S('path', { d: `M${a}L${b}`, stroke: '#77766f', 'stroke-width': 8 }, gX);
    }
  }

  // Grenzlinien
  for (const b of (T.borders || [])) {
    S('path', { d: smooth(b.pts.map(gw), false, 1), fill: 'none', stroke: b.color || '#d9463b', 'stroke-width': b.w || 12, 'stroke-dasharray': b.dash || '50 26', opacity: .85 }, g);
  }

  // Gefahrenzonen wie im Spiel: genaue Umrandung, hell durchsichtig gefüllt (ohne Schraffur, damit die Karte durchscheint)
  const gO = S('g', { class: 'origzone keep' }, g);
  const sortiert = (D.origZones || []).slice().sort((a, b) => (a.farbe === 'gelb' ? 0 : 1) - (b.farbe === 'gelb' ? 0 : 1));
  for (const z of sortiert) {
    const rot = z.farbe !== 'gelb';
    const d = poly(z.pw);
    S('path', { d, fill: rot ? 'rgba(255,70,60,.20)' : 'rgba(245,220,70,.22)', stroke: rot ? '#ff3b30' : '#f0d23c', 'stroke-width': 2.2,
      'vector-effect': 'non-scaling-stroke', 'stroke-linejoin': 'round' }, gO);
  }
  const gZ = S('g', { class: 'zone keep', id: 'zonesG' }, g);
  for (const z of (D.zones || [])) {
    const t = THREAT[z.threat]; if (!t) continue;
    S('path', { d: z.c ? circlePath(gw(z.c), z.r * U) : smooth(z.poly.map(gw), true, .9), fill: t.color, 'fill-opacity': .10, stroke: t.color, 'stroke-width': 6, 'stroke-opacity': .55, 'stroke-dasharray': '24 14' }, gZ);
  }

  // Raster
  const gG = S('g', { class: 'keep' }, g);
  for (let i = 0; i <= COLS.length; i++) S('line', { class: 'gridline', x1: i * U, y1: Y0, x2: i * U, y2: Y1 }, gG);
  for (let r = 0; r <= (META.rows || 9) + 1; r++) S('line', { class: 'gridline', x1: X0, y1: (r - 1) * U, x2: X1, y2: (r - 1) * U }, gG);

  // Gebiets- und Wassernamen (Weltmaßstab)
  const gL = S('g', { id: 'worldLabels' }, world);
  for (const l of (T.labels || [])) {
    const [x, y] = gw(l.at);
    const t = S('text', { x, y, 'text-anchor': 'middle', class: (l.water ? 'water-label' : 'area-label') + ' ' + (l.minor ? 'minor' : 'major'),
      'font-size': l.size || (l.minor ? 34 : 64), transform: l.rot ? `rotate(${l.rot} ${x} ${y})` : null }, gL);
    t.textContent = l.text;
  }
  S('rect', { x: X0, y: Y0, width: WW, height: WH, fill: 'url(#gVignette)', 'pointer-events': 'none', id: 'vignette' }, world);
  applyBaseImg();
  // Weltgruppen für Routen/Verbindungen
  S('g', { id: 'worldRoutes' }, world);
}

/* ---------------- Kamera ---------------- */
const cam = { s: 1, tx: 0, ty: 0, fit: 1 };
let vw = 0, vh = 0;
function measure() { const r = stage.getBoundingClientRect(); vw = r.width; vh = r.height; }
function fitScale() { return Math.min(vw / WW, vh / WH) * 0.94; }
function fitView() {
  cam.fit = fitScale(); cam.s = cam.fit;
  cam.tx = (vw - WW * cam.s) / 2 - X0 * cam.s; cam.ty = (vh - WH * cam.s) / 2 - Y0 * cam.s; apply();
}
const minS = () => cam.fit * 0.55, maxS = () => cam.fit * 28;
function zoomAt(px, py, f) {
  const ns = clamp(cam.s * f, minS(), maxS()); const k = ns / cam.s;
  cam.tx = px - (px - cam.tx) * k; cam.ty = py - (py - cam.ty) * k; cam.s = ns; apply();
}
const toScreen = ([x, y]) => [x * cam.s + cam.tx, y * cam.s + cam.ty];
const toWorld = (sx, sy) => [(sx - cam.tx) / cam.s, (sy - cam.ty) / cam.s];
let anim = null;
// Auf Android liegt der Detailbereich über der Karte: Ziel in die freie Fläche schieben
function detailOffset() {
  if (!window.DMZ_ANDROID) return null;
  if (window.innerWidth < 700) { const h = detail.classList.contains('on') ? detail.getBoundingClientRect().height : 0; return [0, (h || window.innerHeight * 0.72) / 2]; }
  return [Math.min(380, window.innerWidth * 0.92) / 2, 0];
}
function flyTo(p, zoomRel, ms = 550, off) {
  if (anim) cancelAnimationFrame(anim);
  const s0 = cam.s, s1 = clamp(zoomRel ? cam.fit * zoomRel : cam.s, minS(), maxS());
  if (off) p = [p[0] + off[0] / s1, p[1] + off[1] / s1];
  const c0 = toWorld(vw / 2, vh / 2), t0 = performance.now();
  const step = now => {
    const t = clamp((now - t0) / ms, 0, 1), e = t < .5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
    const s = Math.exp(Math.log(s0) + (Math.log(s1) - Math.log(s0)) * e);
    const cx = c0[0] + (p[0] - c0[0]) * e, cy = c0[1] + (p[1] - c0[1]) * e;
    cam.s = s; cam.tx = vw / 2 - cx * s; cam.ty = vh / 2 - cy * s; apply();
    if (t < 1) anim = requestAnimationFrame(step); else anim = null;
  };
  anim = requestAnimationFrame(step);
}
let rafPending = false, lastClusterS = 0;
function apply() {
  if (rafPending) return; rafPending = true;
  requestAnimationFrame(() => {
    rafPending = false;
    world.setAttribute('transform', `translate(${cam.tx.toFixed(2)},${cam.ty.toFixed(2)}) scale(${cam.s.toFixed(5)})`);
    const z = cam.s / cam.fit;
    svg.dataset.z = z < 1.7 ? 1 : z < 4 ? 2 : z < 9 ? 3 : 4;
    if (Math.abs(Math.log(cam.s / (lastClusterS || 1))) > 0.08) { lastClusterS = cam.s; recluster(); }
    layoutOverlay(); drawGridLabels(); updateMini();
    $('#stZoom').textContent = Math.round(z * 100) + ' %';
  });
}

/* ---------------- Overlay (Marker, Ortsnamen, Routen) ---------------- */
const gPoi = S('g', { class: 'poi-g' }, overlay);
const gLinks = S('g', {}, overlay);
const gRouteSt = S('g', {}, overlay);
const gMk = S('g', {}, overlay);
const gMeasure = S('g', {}, overlay);
const mkEls = new Map();
let clusters = [];

function visible(m) {
  if (m.id === st.sel) return true;
  if (!st.cats[m.cat]) return false;
  if (st.rarOff && m.rarity && st.rarOff.has(m.rarity) && (m.cat === 'keyroom' || m.cat === 'keyfind')) return false;
  if (st.opts.hideDone && st.done.has(m.id) && st.sel !== m.id) return false;
  if (st.opts.conf && m.conf && m.conf !== 'hoch' && m.cat !== 'custom') return false;
  return true;
}
function markerColor(m) { return (m.rarity && (m.cat === 'keyroom' || m.cat === 'keyfind')) ? RARITY[m.rarity].color : (CATS[m.cat] || CATS.custom).color; }
function makeMarker(m) {
  const c = CATS[m.cat] || CATS.custom, ic = IC[c.icon] || IC.custom, col = markerColor(m);
  const g = S('g', { class: 'mk', 'data-id': m.id }, gMk);
  S('circle', { class: 'selring', r: 14, fill: 'none', stroke: col, 'stroke-width': 3 }, g);
  S('circle', { r: 16, fill: 'rgba(0,0,0,.35)', filter: null }, g);
  S('circle', { class: 'ring', r: 12.5, fill: col, stroke: '#0b0f12', 'stroke-width': 2, 'stroke-dasharray': m.conf === 'niedrig' ? '4 2.5' : null }, g);
  S('path', { d: ic.d, transform: 'scale(.8)', fill: ic.fill ? '#0b0f12' : 'none', stroke: '#0b0f12', 'stroke-width': ic.fill ? .6 : 2, 'stroke-linecap': 'round', 'stroke-linejoin': 'round' }, g);
  const badge = S('g', { class: 'badges' }, g);
  const lbl = S('text', { class: 'mk-label', y: 27, 'text-anchor': 'middle' }, g); lbl.textContent = m.name;
  g.addEventListener('pointerenter', e => hoverStart(m, e));
  g.addEventListener('pointerleave', hoverEnd);
  g.addEventListener('click', e => { e.stopPropagation(); if (picking()) return modeClick(e, m); select(m.id); });
  mkEls.set(m.id, { g, badge, lbl });
  return g;
}
function refreshBadges(m) {
  const el = mkEls.get(m.id); if (!el) return;
  el.badge.innerHTML = '';
  if (st.done.has(m.id)) { S('circle', { cx: 10, cy: -10, r: 6.5, fill: '#4fc3b0', stroke: '#0b0f12', 'stroke-width': 1.5 }, el.badge); S('path', { d: 'M7-10l2 2 4-4', stroke: '#0b0f12', 'stroke-width': 1.8, fill: 'none' }, el.badge); }
  if (st.fav.has(m.id)) S('path', { d: 'M-10-16l1.8 3.6 4 .5-2.9 2.8.7 4-3.6-1.9-3.6 1.9.7-4-2.9-2.8 4-.5z', fill: '#ffd84d', stroke: '#0b0f12', 'stroke-width': 1 }, el.badge);
  el.g.classList.toggle('dim', st.done.has(m.id));
}
function buildMarkers() {
  gMk.innerHTML = ''; mkEls.clear();
  for (const m of markers) { makeMarker(m); refreshBadges(m); }
  buildPoiLabels();
  lastClusterS = 0; apply();
}
function buildPoiLabels() {
  gPoi.innerHTML = '';
  for (const p of (D.pois || [])) {
    p.pw = posOf(p);
    const g = S('g', { class: 'poi-item', 'data-major': p.major ? 1 : 0 }, gPoi);
    const t = S('text', { class: 'poi-label' + (p.major ? '' : ' minor'), 'text-anchor': 'middle' }, g);
    t.textContent = p.name;
    if (p.threat && THREAT[p.threat] && p.major) {
      const tt = S('text', { class: 'poi-label minor', 'text-anchor': 'middle', dy: 15, style: `fill:${THREAT[p.threat].color};font-size:10px` }, g);
      tt.textContent = THREAT[p.threat].label.toUpperCase();
    }
    p.el = g;
  }
}
function recluster() {
  clusters = [];
  const z = cam.s / cam.fit;
  const vis = markers.filter(visible);
  if (!st.opts.cluster || z >= 3.2 || st.mode === 'calib' || st.mode === 'marker' || st.mode === 'imgcheck') { vis.forEach(m => (m.cl = null)); return; }
  const cell = 46 / cam.s; const grid = new Map();
  for (const m of vis) {
    if (m.id === st.sel) { m.cl = null; continue; }
    const k = Math.floor(m.p[0] / cell) + ':' + Math.floor(m.p[1] / cell);
    if (!grid.has(k)) grid.set(k, []);
    grid.get(k).push(m);
  }
  for (const list of grid.values()) {
    if (list.length < 3) { list.forEach(m => (m.cl = null)); continue; }
    const c = { list, p: centroid(list.map(m => m.p)) };
    list.forEach(m => (m.cl = c)); clusters.push(c);
  }
}
const gCl = S('g', {}, overlay);
function layoutOverlay() {
  const z = cam.s / cam.fit;
  const showLabels = st.opts.labels || z >= 5;
  for (const m of markers) {
    const el = mkEls.get(m.id); if (!el) continue;
    const v = visible(m) && !m.cl;
    el.g.style.display = v ? '' : 'none';
    if (!v) continue;
    const [x, y] = toScreen(m.p);
    el.g.setAttribute('transform', `translate(${x.toFixed(1)},${y.toFixed(1)})`);
    el.lbl.style.display = (showLabels || st.sel === m.id) ? '' : 'none';
    el.g.classList.toggle('sel', st.sel === m.id);
  }
  if (tipOverlay && tip.style.display !== 'none') hideTip();
  gCl.innerHTML = '';
  for (const c of clusters) {
    const [x, y] = toScreen(c.p);
    const g = S('g', { class: 'cluster', transform: `translate(${x.toFixed(1)},${y.toFixed(1)})` }, gCl);
    const cats = [...new Set(c.list.map(m => m.cat))];
    const r = 15 + Math.min(10, c.list.length);
    // Ring aus Kategoriefarben
    let a0 = -Math.PI / 2; const per = 2 * Math.PI / c.list.length;
    for (const m of c.list) {
      const a1 = a0 + per, col = markerColor(m);
      S('path', { d: `M${Math.cos(a0) * r},${Math.sin(a0) * r}A${r},${r} 0 ${per > Math.PI ? 1 : 0} 1 ${Math.cos(a1) * r},${Math.sin(a1) * r}`, stroke: col, 'stroke-width': 6, fill: 'none' }, g);
      a0 = a1;
    }
    S('circle', { r: r - 4, fill: '#e9edef', stroke: '#0b0f12', 'stroke-width': 1.5 }, g);
    const t = S('text', { 'text-anchor': 'middle', dy: 4 }, g); t.textContent = c.list.length;
    g.addEventListener('click', e => { e.stopPropagation(); if (picking()) modeClick(e, null); else flyTo(c.p, Math.min(28, (cam.s / cam.fit) * 2.6)); });
    g.addEventListener('pointerenter', e => showTip(e, `<b>${c.list.length} Orte</b><span>${cats.map(k => (CATS[k] || {}).label).join(', ')}</span>`, true));
    g.addEventListener('pointerleave', hideTip);
  }
  // Ortsnamen
  for (const p of (D.pois || [])) {
    if (!p.el) continue;
    const show = st.opts.poi && (p.major || z >= 2.2);
    p.el.style.display = show ? '' : 'none';
    if (!show) continue;
    const [x, y] = toScreen(p.pw);
    p.el.setAttribute('transform', `translate(${x.toFixed(1)},${(y - (p.major ? 22 : 16)).toFixed(1)})`);
  }
  drawLinks(); drawRouteStations(); drawMeasure();
}

/* ---------------- Schlüssel-Verbindung ---------------- */
function drawLinks() {
  gLinks.innerHTML = '';
  const m = st.sel && byId.get(st.sel); if (!m || !m.link) return;
  const o = byId.get(m.link); if (!o) return;
  const [ax, ay] = toScreen(m.p), [bx, by] = toScreen(o.p);
  const col = markerColor(m);
  S('path', { d: `M${ax},${ay}L${bx},${by}`, stroke: 'rgba(0,0,0,.6)', 'stroke-width': 6, fill: 'none' }, gLinks);
  S('path', { d: `M${ax},${ay}L${bx},${by}`, stroke: col, 'stroke-width': 3, fill: 'none', class: 'route-line' }, gLinks);
  const mx = (ax + bx) / 2, my = (ay + by) / 2;
  const t = S('text', { x: mx, y: my - 8, 'text-anchor': 'middle', class: 'mk-label' }, gLinks);
  t.textContent = m.cat === 'keyroom' ? 'Schlüssel hier' : 'öffnet';
}

/* ---------------- Tooltip + Infokarte nach 1,5 s ---------------- */
const tip = $('#tooltip');
let hoverTimer = null;
let tipOverlay = false;
function showTip(e, html, fromOverlay) {
  tipOverlay = !!fromOverlay;
  tip.innerHTML = html; tip.style.display = 'block'; tip.classList.remove('rich'); placeTip(e.clientX, e.clientY);
}
function placeTip(cx, cy) {
  const r = stage.getBoundingClientRect(), w = tip.offsetWidth, h = tip.offsetHeight;
  let x = cx - r.left + 16, y = cy - r.top + 16;
  if (x + w > r.width - 10) x = cx - r.left - w - 16;
  if (y + h > r.height - 10) y = Math.max(10, r.height - h - 10);
  tip.style.left = x + 'px'; tip.style.top = y + 'px';
}
function hideTip() { tip.style.display = 'none'; clearTimeout(hoverTimer); }
function hoverStart(m, e) {
  if (e.pointerType === 'touch') return;   // auf Touch zeigt ein Tipp die Details
  const c = CATS[m.cat] || CATS.custom;
  const rar = m.rarity && RARITY[m.rarity] ? ` · <i style="color:${RARITY[m.rarity].color};font-style:normal">${RARITY[m.rarity].label}</i>` : '';
  showTip(e, `<b>${esc(m.name)}</b><span>${esc(c.label)}${rar} · ${gridRef(m.p[0], m.p[1])}</span><em class="tip-wait">Infokarte gleich …</em>`);
  const last = { x: e.clientX, y: e.clientY }, el = e.currentTarget;
  const mv = ev => { last.x = ev.clientX; last.y = ev.clientY; if (!tip.classList.contains('rich')) placeTip(ev.clientX, ev.clientY); };
  el.addEventListener('pointermove', mv);
  el.addEventListener('pointerleave', () => el.removeEventListener('pointermove', mv), { once: true });
  clearTimeout(hoverTimer);
  hoverTimer = setTimeout(() => { richCard(m); placeTip(last.x, last.y); }, 1500);
}
function hoverEnd() { hideTip(); }
function stars(n) { n = clamp(Math.round(n || 0), 0, 5); return `<span class="stars">${'★'.repeat(n)}<i>${'★'.repeat(5 - n)}</i></span>`; }
function richCard(m) {
  const c = CATS[m.cat] || CATS.custom;
  const parts = [`<div class="rc-head">${iconSvg(m.cat, 30, markerColor(m))}<div><b>${esc(m.name)}</b><span>${esc(c.label)} · ${gridRef(m.p[0], m.p[1])}${m.poi ? ' · ' + esc(m.poi) : ''}</span></div></div>`];
  if (m.rarity && RARITY[m.rarity]) parts.push(`<div class="rc-rar" style="border-color:${RARITY[m.rarity].color};color:${RARITY[m.rarity].color}">${RARITY[m.rarity].label}</div>`);
  if (m.desc) parts.push(`<p>${esc(m.desc)}</p>`);
  if (m.how) parts.push(`<h5>So kommst du ran</h5><p>${esc(m.how)}</p>`);
  if (m.req) parts.push(`<h5>Voraussetzung</h5><p>${esc(m.req)}</p>`);
  if (m.keyfrom) parts.push(`<h5>Schlüssel bekommst du</h5><p>${esc(m.keyfrom)}</p>`);
  if (m.dropKey) parts.push(`<h5>Droppt Schlüssel</h5><p>${esc(m.dropKey)}</p>`);
  if (m.loot) parts.push(`<h5>Loot</h5><p>${esc(m.loot)}</p>`);
  const meta = [];
  if (m.value) meta.push('Wert ' + stars(m.value));
  if (m.risk) meta.push('Risiko ' + stars(m.risk));
  if (meta.length) parts.push(`<div class="rc-meta">${meta.join(' &nbsp; ')}</div>`);
  parts.push(`<div class="rc-foot">Klicken für Details${m.link ? ' und Verbindung Schlüssel ↔ Tür' : ''}</div>`);
  tip.innerHTML = parts.join(''); tip.classList.add('rich');
}

/* ---------------- Auswahl + Detailbereich ---------------- */
const detail = $('#detail');
function select(id, fly) {
  st.sel = id; const m = byId.get(id);
  if (!m) { detail.classList.remove('on'); detail.innerHTML = ''; detail.setAttribute('aria-hidden', 'true'); lastClusterS = 0; recluster(); layoutOverlay(); return; }
  hideTip();
  if (fly) flyTo(m.p, Math.max(cam.s / cam.fit, 5), 550, detailOffset());
  renderDetail(m); lastClusterS = 0; recluster(); layoutOverlay();
}
function renderDetail(m) {
  const c = CATS[m.cat] || CATS.custom, col = markerColor(m);
  const src = (m.src || []).map(u => `<a href="${esc(u)}" target="_blank" rel="noopener" title="${esc(u)}">${esc(u.replace(/^https?:\/\/(www\.)?/, ''))}</a>`).join('');
  const near = markers.filter(o => o !== m && visible(o) && Math.hypot(o.p[0] - m.p[0], o.p[1] - m.p[1]) < U * .9)
    .sort((a, b) => Math.hypot(a.p[0] - m.p[0], a.p[1] - m.p[1]) - Math.hypot(b.p[0] - m.p[0], b.p[1] - m.p[1])).slice(0, 6);
  const linked = m.link && byId.get(m.link);
  const isCustom = m.cat === 'custom';
  detail.innerHTML = `<div class="dt">
    <div class="dt-head">${iconSvg(m.cat, 40, col)}<div><h2>${esc(m.name)}</h2><div class="crumb">${esc(c.label)} · Feld ${gridRef(m.p[0], m.p[1])}${m.poi ? ' · ' + esc(m.poi) : ''}</div></div><button class="dt-x" title="Schließen (Esc)">×</button></div>
    <div class="chips">
      ${m.rarity && RARITY[m.rarity] ? `<span class="chip" style="border-color:${RARITY[m.rarity].color};color:${RARITY[m.rarity].color}">${RARITY[m.rarity].label}</span>` : ''}
      ${m.threat && THREAT[m.threat] ? `<span class="chip" style="border-color:${THREAT[m.threat].color};color:${THREAT[m.threat].color}">Gefahr: ${THREAT[m.threat].label}</span>` : ''}
      ${m.conf ? `<span class="chip conf-${m.conf}" title="${esc(CONF[m.conf] || '')}">Sicherheit: ${esc(m.conf)}</span>` : ''}
      ${m.floor ? `<span class="chip">${esc(m.floor)}</span>` : ''}
    </div>
    ${m.value || m.risk ? `<p>${m.value ? 'Wert ' + stars(m.value) + ' &nbsp; ' : ''}${m.risk ? 'Risiko ' + stars(m.risk) : ''}</p>` : ''}
    ${m.desc ? `<h4>Beschreibung</h4><p>${esc(m.desc)}</p>` : ''}
    ${m.how ? `<h4>So kommst du ran</h4><p>${esc(m.how)}</p>` : ''}
    ${m.req ? `<h4>Voraussetzung</h4><p>${esc(m.req)}</p>` : ''}
    ${m.keyfrom ? `<h4>Schlüssel bekommst du</h4><p>${esc(m.keyfrom)}</p>` : ''}
    ${m.dropKey ? `<h4>Droppt Schlüssel</h4><p>${esc(m.dropKey)}</p>` : ''}
    ${m.loot ? `<h4>Loot</h4><p>${esc(m.loot)}</p>` : ''}
    ${m.tips ? `<h4>Tipp</h4><p>${esc(m.tips)}</p>` : ''}
    ${linked ? `<h4>${m.cat === 'keyroom' ? 'Schlüssel findest du hier' : 'Öffnet'}</h4><div class="li" data-go="${esc(linked.id)}">${iconSvg(linked.cat, 20, markerColor(linked))}<span>${esc(linked.name)} · ${gridRef(linked.p[0], linked.p[1])}</span></div>` : ''}
    <div class="dt-actions">
      <button class="btn ${st.done.has(m.id) ? 'on' : ''}" data-act="done">${st.done.has(m.id) ? '✓ Erledigt' : 'Als erledigt markieren'}</button>
      <button class="btn ${st.fav.has(m.id) ? 'on' : ''}" data-act="fav">${st.fav.has(m.id) ? '★ Favorit' : '☆ Favorit'}</button>
      <button class="btn" data-act="center">Zentrieren</button>
      <button class="btn" data-act="route">Zur Route hinzufügen</button>
      ${isCustom ? '<button class="btn" data-act="delcustom">Löschen</button>' : ''}
    </div>
    ${isCustom ? `<h4>Name</h4><input class="txt" data-act="rename" value="${esc(m.name)}">` : ''}
    <h4>Eigene Notiz</h4><textarea placeholder="z. B. Code, Uhrzeit, was drin war …" data-act="note">${esc(st.notes[m.id] || '')}</textarea>
    ${near.length ? `<h4>In der Nähe</h4><div class="near">${near.map(o => `<div class="li" data-go="${esc(o.id)}">${iconSvg(o.cat, 20, markerColor(o))}<span>${esc(o.name)}</span></div>`).join('')}</div>` : ''}
    ${src ? `<h4>Quellen</h4><div class="src">${src}</div>` : ''}
    ${m.conf ? `<p class="hint" style="margin-top:14px">${esc(CONF[m.conf] || '')}. Fan-Karten weichen untereinander oft um ein Feld ab.</p>` : ''}
  </div>`;
  detail.classList.add('on'); detail.setAttribute('aria-hidden', 'false');
  $('.dt-x', detail).onclick = () => select(null);
  $$('[data-go]', detail).forEach(e => e.onclick = () => select(e.dataset.go, true));
  $$('[data-act]', detail).forEach(e => {
    const a = e.dataset.act;
    if (a === 'note') e.oninput = () => { st.notes[m.id] = e.value; if (!e.value) delete st.notes[m.id]; save(); };
    else if (a === 'rename') e.onchange = () => { const c2 = custom.find(x => x.id === m.id); if (c2) { c2.name = e.value || 'Markierung'; save(); syncCustom(); buildMarkers(); select(m.id); renderMine(); } };
    else e.onclick = () => {
      if (a === 'done') { st.done.has(m.id) ? st.done.delete(m.id) : st.done.add(m.id); }
      if (a === 'fav') { st.fav.has(m.id) ? st.fav.delete(m.id) : st.fav.add(m.id); }
      if (a === 'center') flyTo(m.p, Math.max(cam.s / cam.fit, 5), 550, detailOffset());
      if (a === 'route') { addToDraft(m); return; }
      if (a === 'delcustom') {
        custom = custom.filter(x => x.id !== m.id);
        for (const r of [...myRoutes, ...(draft ? [draft] : [])]) for (const s of r.stations) if (s.ref === m.id) { s.p = m.p; delete s.ref; }
        save(); syncCustom(); buildMarkers(); select(null); renderMine(); renderCats(); return; }
      save(); refreshBadges(m); renderDetail(m); renderMine(); layoutOverlay();
    };
  });
}

/* ---------------- Seitenleiste: Ebenen ---------------- */
function counts() { const c = {}; for (const m of markers) c[m.cat] = (c[m.cat] || 0) + 1; return c; }
function renderCats() {
  const el = $('#catList'); el.innerHTML = '';
  const cnt = counts(); let grp = null;
  for (const k of allCats) {
    if (!cnt[k] && k !== 'custom') continue;
    const c = CATS[k];
    if (c.group !== grp) { grp = c.group; el.append(H('div', { class: 'sep', style: grp === CATS[allCats[0]].group ? 'border:0;margin-top:0;padding-top:0' : '' }, grp)); }
    const row = H('div', { class: 'cat' + (st.cats[k] ? '' : ' off'), title: 'Klick: an/aus' },
      H('span', { html: iconSvg(k, 24) }), H('span', { class: 'cname' }, c.label), H('span', { class: 'cnt' }, cnt[k] || 0),
      H('button', { class: 'solo', title: 'Nur diese Ebene zeigen', onclick: e => { e.stopPropagation(); allCats.forEach(x => (st.cats[x] = x === k)); afterFilter(); } }, 'nur'));
    row.addEventListener('click', () => { st.cats[k] = !st.cats[k]; afterFilter(); });
    el.append(row);
  }
  // Schnellfilter Seltenheit
  el.append(H('div', { class: 'sep' }, 'Schlüssel nach Seltenheit'));
  const rr = H('div', { class: 'rar-row' });
  for (const r of ['uncommon', 'rare', 'epic', 'legendary', 'ultra']) {
    const n = keys.filter(k => k.rarity === r).length; if (!n) continue;
    const on = !st.rarOff || !st.rarOff.has(r);
    rr.append(H('button', { class: 'rar' + (on ? ' on' : ''), style: `--rc:${RARITY[r].color}`, title: RARITY[r].label, onclick: () => { st.rarOff = st.rarOff || new Set(); st.rarOff.has(r) ? st.rarOff.delete(r) : st.rarOff.add(r); afterFilter(); } }, RARITY[r].label.split(' ')[0] + ' ' + n));
  }
  el.append(rr);
}
function afterFilter() { save(); renderCats(); lastClusterS = 0; recluster(); layoutOverlay(); }

/* ---------------- Routen ---------------- */
const RCOL = ['#ffd84d', '#3fd8e8', '#ff6b9a', '#8be04e', '#b388ff', '#ffa94d', '#4aa3ff', '#ff5c5c', '#5ff0c0', '#f0e68c', '#ff8cf0', '#9dd0ff', '#c0ff70', '#ffb3a7'];
function routeColor(r, i) { return r.color || RCOL[i % RCOL.length]; }
function allRoutes() { return [...routes, ...myRoutes.map(r => ({ ...r, mine: true }))]; }
function renderRoutes() {
  const el = $('#routeList'); el.innerHTML = '';
  allRoutes().forEach((r, i) => {
    const col = routeColor(r, i);
    const card = H('div', { class: 'card' + (st.route && st.route.id === r.id ? ' on' : '') },
      r.mine ? H('button', { class: 'del', title: 'Route löschen', onclick: e => { e.stopPropagation(); myRoutes = myRoutes.filter(x => x.id !== r.id); if (st.route && st.route.id === r.id) showRoute(null); save(); renderRoutes(); } }, '×') : null,
      H('h3', {}, H('span', { class: 'swatch', style: `background:${col}` }), r.name),
      H('div', { class: 'meta' },
        r.kind ? H('span', {}, r.kind) : null, (r.time || r.duration) ? H('span', {}, '⏱ ' + (r.time || r.duration)) : null,
        r.risk ? H('span', {}, 'Risiko: ' + r.risk) : null, H('span', {}, (r.stations || []).length + ' Stopps'),
        r.mine ? H('span', { class: 'tag' }, 'eigene') : r.derived ? H('span', { class: 'tag derived', title: 'Aus belegten Lootspots zusammengestellt, kein fertiger Guide' }, 'abgeleitet') : H('span', { class: 'tag src' }, 'aus Guide')),
      r.desc ? H('p', {}, r.desc) : null);
    card.onclick = () => showRoute(st.route && st.route.id === r.id ? null : { ...r, color: col });
    el.append(card);
  });
}
function showRoute(r) {
  stopPlay(); st.route = r;
  const wr = $('#worldRoutes'); wr.innerHTML = '';
  const bar = $('#routeBar');
  renderRoutes();
  if (!r) { bar.classList.remove('on'); layoutOverlay(); return; }
  const pts = r.stations.map(stationPt).filter(Boolean);
  if (pts.length < 2) { layoutOverlay(); return; }
  const d = 'M' + pts.map(p => p.join(',')).join('L');
  S('path', { d, class: 'route-casing' }, wr);
  r.pathEl = S('path', { d, class: 'route-line', stroke: r.color }, wr);
  bar.innerHTML = '';
  bar.append(H('span', { class: 'swatch', style: `background:${r.color}` }), H('span', { class: 'rb-title' }, r.name),
    H('button', { class: 'btn primary', id: 'playBtn', onclick: togglePlay, title: 'Kamera läuft die Route ab' }, '▶ Abfahren'),
    H('div', { class: 'rb-steps' }, r.stations.map((s, i) => H('span', { class: 'rb-step', 'data-i': i, onclick: () => focusStation(i) }, (i + 1) + '. ' + (s.label || '')))),
    H('button', { class: 'btn ghost', onclick: () => showRoute(null), title: 'Route ausblenden' }, '×'));
  bar.classList.add('on');
  // Kamera auf die Route
  let minx = 1e9, miny = 1e9, maxx = -1e9, maxy = -1e9;
  for (const [x, y] of pts) { minx = Math.min(minx, x); miny = Math.min(miny, y); maxx = Math.max(maxx, x); maxy = Math.max(maxy, y); }
  const span = Math.max(maxx - minx, maxy - miny, U * 1.2);
  flyTo([(minx + maxx) / 2, (miny + maxy) / 2], clamp(Math.min(vw, vh) * .8 / span / cam.fit, 1, 12));
  layoutOverlay();
}
function focusStation(i) {
  const r = st.route; if (!r) return; const s = r.stations[i], p = s && stationPt(s);
  if (!p) return;
  stopPlay();
  $$('.rb-step').forEach(e => e.classList.toggle('on', +e.dataset.i === i));
  if (s.ref && byId.get(s.ref)) select(s.ref);
  flyTo(p, Math.max(cam.s / cam.fit, 6));
  showStationInfo(i);
}
function showStationInfo(i) {
  const r = st.route, s = r && r.stations[i]; if (!s || (!s.note && !s.label) || !stationPt(s)) return;
  setTimeout(() => {
    const sp = stationPt(s); if (!sp) return;
    const q = toScreen(sp);
    tip.innerHTML = `<b>${i + 1}. ${esc(s.label || '')}</b><span>${esc(s.note || '')}</span>`;
    tip.style.display = 'block'; tip.classList.remove('rich');
    const r2 = stage.getBoundingClientRect(); placeTip(q[0] + r2.left, q[1] + r2.top);
  }, 600);
}
function drawRouteStations() {
  gRouteSt.innerHTML = '';
  const r = st.route; if (!r) return;
  r.stations.forEach((s, i) => {
    const p = stationPt(s); if (!p) return;
    const [x, y] = toScreen(p);
    const g = S('g', { class: 'station', transform: `translate(${x.toFixed(1)},${y.toFixed(1)})` }, gRouteSt);
    S('circle', { r: 11, fill: r.color, stroke: '#0b0f12', 'stroke-width': 2.5 }, g);
    const t = S('text', { 'text-anchor': 'middle', dy: 4 }, g); t.textContent = i + 1;
    g.addEventListener('click', e => { e.stopPropagation(); focusStation(i); });
    g.addEventListener('pointerenter', e => showTip(e, `<b>${i + 1}. ${esc(s.label || '')}</b><span>${esc(s.note || '')}</span>`, true));
    g.addEventListener('pointerleave', hideTip);
  });
  if (playState) {
    const [x, y] = toScreen(playState.pt);
    S('circle', { cx: x, cy: y, r: 9, fill: '#fff', stroke: r.color, 'stroke-width': 4 }, gRouteSt);
  }
}
let playState = null;
function togglePlay() { playState ? stopPlay() : startPlay(); }
function startPlay() {
  const r = st.route; if (!r || !r.pathEl) return;
  const L = r.pathEl.getTotalLength(), dur = clamp(L / 280, 8, 30) * 1000, t0 = performance.now();
  const z = Math.max(cam.s / cam.fit, 4);
  playState = { pt: stationPt(r.stations[0]) };
  $('#playBtn').textContent = '■ Stopp';
  const step = now => {
    if (!playState) return;
    const t = clamp((now - t0) / dur, 0, 1);
    const q = r.pathEl.getPointAtLength(L * t); playState.pt = [q.x, q.y];
    cam.s = cam.fit * z; cam.tx = vw / 2 - q.x * cam.s; cam.ty = vh / 2 - q.y * cam.s; apply();
    if (t < 1) playState.raf = requestAnimationFrame(step); else stopPlay();
  };
  playState.raf = requestAnimationFrame(step);
}
function stopPlay() {
  if (!playState) return; cancelAnimationFrame(playState.raf); playState = null;
  const b = $('#playBtn'); if (b) b.textContent = '▶ Abfahren'; layoutOverlay();
}

// Eigene Route zeichnen
let draft = null;
function startDraft() {
  showRoute(null);
  draft = { id: 'my-' + Date.now(), name: '', stations: [] };
  setMode('route');
}
function addToDraft(m) {
  if (!draft) startDraft();
  draft.stations.push({ ref: m.id, label: m.name, note: m.desc || '' });
  renderModeBar(); previewDraft();
}
function previewDraft() {
  const wr = $('#worldRoutes'); wr.innerHTML = '';
  if (!draft || draft.stations.length < 1) return;
  const pts = draft.stations.map(stationPt).filter(Boolean);
  if (pts.length >= 2) { const d = 'M' + pts.map(p => p.join(',')).join('L'); S('path', { d, class: 'route-casing' }, wr); S('path', { d, class: 'route-line', stroke: '#ffffff' }, wr); }
  st.route = { id: draft.id, name: 'Entwurf', color: '#ffffff', stations: draft.stations };
  layoutOverlay();
}

/* ---------------- Modi: Route, Markierung, Messen ---------------- */
function setMode(mode) {
  if (st.mode === 'route' && mode !== 'route' && draft) { draft = null; st.route = null; $('#worldRoutes').innerHTML = ''; }
  // 10) Festungen nach der Bildprüfung wieder wie vorher
  if (st.mode === 'calib' && mode !== 'calib' && calibPending) {
    // Ausrichtung abgebrochen: unausgerichtete Aufnahme verwerfen, vorheriges Bild zurück
    calibPending = false; baseImg = prevImg; prevImg = null; calib = [];
    setTimeout(() => { applyBaseImg(); renderImgCtl(); }, 0);
  }
  if (st.mode === 'imgcheck' && mode !== 'imgcheck' && fortRestore !== null) { st.cats.fortress = fortRestore; fortRestore = null; afterFilter(); emptyHint(); }
  st.mode = mode;
  stage.classList.toggle('picking', !!mode && mode !== 'imgcheck');
  const wasCalib = stage.classList.contains('calib');
  stage.classList.toggle('calib', mode === 'calib');
  if (wasCalib !== (mode === 'calib') && baseImg) applyBaseImg();
  $('#measureBtn').classList.toggle('on', mode === 'measure');
  if (mode !== 'measure') measure2 = [];
  renderModeBar(); lastClusterS = 0; recluster(); layoutOverlay();
}
let fortRestore = null;
const picking = () => st.mode && st.mode !== 'imgcheck';
function renderModeBar() {
  const bar = $('#modeBar'); bar.innerHTML = '';
  if (!st.mode) { bar.classList.remove('on'); return; }
  bar.classList.add('on');
  if (st.mode === 'route') {
    const inp = H('input', { placeholder: 'Name der Route', value: draft ? draft.name : '' });
    inp.oninput = () => (draft.name = inp.value);
    bar.append(H('span', {}, `Route zeichnen: auf Marker oder Karte klicken (${draft ? draft.stations.length : 0} Stopps)`), inp,
      H('button', { class: 'btn', onclick: () => { if (draft) { draft.stations.pop(); renderModeBar(); previewDraft(); } } }, '↶'),
      H('button', { class: 'btn primary', onclick: finishDraft }, 'Speichern'),
      H('button', { class: 'btn ghost', onclick: cancelDraft }, 'Abbrechen'));
    if (draft && !draft.stations.length) setTimeout(() => inp.focus(), 0);
  } else if (st.mode === 'marker') {
    bar.append(H('span', {}, 'Klick auf die Karte setzt eine eigene Markierung.'), H('button', { class: 'btn ghost', onclick: () => setMode(null) }, 'Abbrechen'));
  } else if (st.mode === 'measure') {
    bar.append(H('span', {}, 'Entfernung messen: zwei Punkte anklicken.'), H('button', { class: 'btn ghost', onclick: () => setMode(null) }, 'Fertig'));
  } else if (st.mode === 'imgcheck') {
    bar.append(H('span', {}, 'Originalkarte geladen. Liegen die Festungssymbole des Bildes unter den Festungs-Markern?'),
      H('button', { class: 'btn primary', onclick: () => setMode(null) }, 'Passt'),
      H('button', { class: 'btn', onclick: startCalib }, 'Ausrichten (2 Klicks)'));
  } else if (st.mode === 'calib') {
    const t = CALIB_PTS[calib.length];
    bar.append(H('span', {}, `Ausrichten ${calib.length + 1}/2: Klicke im Kartenbild genau auf ${t.label}.`), H('button', { class: 'btn ghost', onclick: () => { calib = []; setMode(null); } }, 'Abbrechen'));
  }
}
function finishDraft() {
  if (!draft || draft.stations.length < 2) { cancelDraft(); return; }
  draft.name = draft.name || 'Eigene Route ' + (myRoutes.length + 1);
  draft.kind = 'eigene'; myRoutes.push(draft); save();
  const r = draft; draft = null; setMode(null); renderRoutes(); showTab('routes');
  showRoute({ ...r, color: routeColor(r, routes.length + myRoutes.length - 1), mine: true });
}
function cancelDraft() { draft = null; st.route = null; $('#worldRoutes').innerHTML = ''; $('#routeBar').classList.remove('on'); setMode(null); }
let measure2 = [];
function modeClick(e, m) {
  const r = stage.getBoundingClientRect();
  if (st.mode === 'calib') m = null;
  const wp = m ? m.p : toWorld(e.clientX - r.left, e.clientY - r.top);
  if (st.mode === 'route') {
    if (m) addToDraft(m); else { draft.stations.push({ p: wp, label: 'Wegpunkt ' + gridRef(wp[0], wp[1]) }); renderModeBar(); previewDraft(); }
  } else if (st.mode === 'marker') {
    const c = { id: 'c-' + Date.now(), name: 'Markierung ' + gridRef(wp[0], wp[1]), p: wp, pFixed: true, desc: '' };
    custom.push(c); save(); syncCustom(); setMode(null); buildMarkers(); renderCats(); renderMine(); select(c.id);
  } else if (st.mode === 'measure') {
    measure2.push(wp); if (measure2.length > 2) measure2 = [wp]; layoutOverlay();
  } else if (st.mode === 'calib') {
    const wq = toWorld(e.clientX - r.left, e.clientY - r.top);
    const f = baseImg.frame;
    calib.push([(wq[0] - f.x) / f.w, (wq[1] - f.y) / f.h]);
    if (calib.length < 2) { renderModeBar(); return; }
    const [a, b] = calib, [A, B] = CALIB_PTS.map(c => c.w);
    if (Math.abs(b[0] - a[0]) < 1e-3 || Math.abs(b[1] - a[1]) < 1e-3) { calib = []; renderModeBar(); return; }
    const w = (B[0] - A[0]) / (b[0] - a[0]), h = (B[1] - A[1]) / (b[1] - a[1]);
    baseImg.frame = { x: A[0] - a[0] * w, y: A[1] - a[1] * h, w, h }; baseImg.clip = true;
    calibPending = false; prevImg = null;
    calib = []; idbSet('baseImg', baseImg); applyBaseImg(); setMode(null); renderImgCtl(); fitView();
  }
}
function drawMeasure() {
  gMeasure.innerHTML = '';
  if (st.mode !== 'measure' || !measure2.length) return;
  const [a, b] = measure2.map(toScreen);
  S('circle', { cx: a[0], cy: a[1], r: 5, fill: '#fff' }, gMeasure);
  if (!b) return;
  S('circle', { cx: b[0], cy: b[1], r: 5, fill: '#fff' }, gMeasure);
  S('line', { x1: a[0], y1: a[1], x2: b[0], y2: b[1], class: 'measure-line' }, gMeasure);
  const dw = Math.hypot(measure2[1][0] - measure2[0][0], measure2[1][1] - measure2[0][1]);
  const cells = dw / U;
  const m = META.cellMeters ? ` ≈ ${Math.round(cells * META.cellMeters)} m` : '';
  const t = S('text', { x: (a[0] + b[0]) / 2, y: (a[1] + b[1]) / 2 - 10, 'text-anchor': 'middle', class: 'measure-text' }, gMeasure);
  t.textContent = `${cells.toFixed(2)} Felder${m}`;
}

/* ---------------- Missionen ---------------- */
function renderMissions() {
  const el = $('#missionList'); el.innerHTML = '';
  const groups = {};
  for (const m of (D.missions || [])) (groups[m.group || 'Aufträge'] = groups[m.group || 'Aufträge'] || []).push(m);
  for (const [g, list] of Object.entries(groups)) {
    el.append(H('div', { class: 'sep' }, g));
    for (const m of list) {
      const refs = (m.refs || []).map(id => byId.get(id)).filter(Boolean);
      const card = H('div', { class: 'card' },
        H('h3', {}, H('span', { html: iconSvg(m.cat || 'mission', 20) }), m.name),
        H('div', { class: 'meta' }, m.reward ? H('span', {}, '🎁 ' + m.reward) : null, m.threat && THREAT[m.threat] ? H('span', { style: `color:${THREAT[m.threat].color}` }, THREAT[m.threat].label) : null),
        m.desc ? H('p', {}, m.desc) : null,
        refs.length ? H('div', { class: 'meta', style: 'margin-top:6px' }, refs.map(r => H('span', { class: 'tag', style: 'cursor:pointer', onclick: e => { e.stopPropagation(); select(r.id, true); } }, '→ ' + r.name))) : null);
      if (refs[0]) card.onclick = () => select(refs[0].id, true);
      el.append(card);
    }
  }
  if (D.mechanics) {
    el.append(H('div', { class: 'sep' }, 'Spielmechanik kurz'));
    for (const t of D.mechanics) el.append(H('div', { class: 'card', style: 'cursor:default' }, H('h3', {}, t.title), H('p', {}, t.text)));
  }
}

/* ---------------- Schlüssel-Übersicht (im Ebenen-Tab unter "Meine") ---------------- */
function renderKeys() {
  const el = $('#keyList'); if (!el) return; el.innerHTML = '';
  const order = ['ultra', 'legendary', 'epic', 'rare', 'uncommon', 'common', 'unknown'];
  const filt = st.keyFilter || 'all';
  const bar = H('div', { class: 'rar-row' },
    H('button', { class: 'rar' + (filt === 'all' ? ' on' : ''), style: '--rc:#dfe6ea', onclick: () => { st.keyFilter = 'all'; renderKeys(); } }, 'Alle'),
    H('button', { class: 'rar' + (filt === 'hot' ? ' on' : ''), style: '--rc:#ff9a2e', onclick: () => { st.keyFilter = 'hot'; renderKeys(); } }, 'Nur orange + rot'));
  el.append(bar);
  for (const r of order) {
    if (filt === 'hot' && !['legendary', 'ultra'].includes(r)) continue;
    const list = keys.filter(k => k.rarity === r); if (!list.length) continue;
    el.append(H('div', { class: 'sep', style: `color:${RARITY[r].color}` }, RARITY[r].label + ' · ' + list.length));
    for (const k of list) {
      const door = byId.get((keyDoors.get(k.id) || [])[0]), find = byId.get('find-' + k.id) || (k.find && k.find.ref && byId.get(k.find.ref));
      el.append(H('div', { class: 'card key-card', style: `border-left:3px solid ${RARITY[r].color}`, onclick: () => select((door || find || {}).id, true) },
        H('h3', {}, H('span', { html: iconSvg('keyfind', 18, RARITY[r].color) }), k.name),
        H('div', { class: 'meta' }, k.room ? H('span', {}, '🚪 ' + k.room + (door ? ' · ' + gridRef(door.p[0], door.p[1]) : '')) : null),
        k.find && k.find.text ? H('p', {}, H('b', {}, 'Fundort: '), k.find.text) : null,
        k.loot ? H('p', {}, H('b', {}, 'Loot: '), k.loot) : null,
        k.how ? H('p', {}, H('b', {}, 'Hinkommen: '), k.how) : null));
    }
  }
}

/* ---------------- Meine ---------------- */
function renderMine() {
  const fl = $('#favList'); fl.innerHTML = '';
  const favs = [...st.fav].map(id => byId.get(id)).filter(Boolean);
  if (!favs.length) fl.append(H('div', { class: 'empty' }, 'Noch keine Favoriten. Im Detailbereich auf ☆ klicken.'));
  favs.forEach(m => fl.append(H('div', { class: 'li', onclick: () => select(m.id, true) }, H('span', { html: iconSvg(m.cat, 20, markerColor(m)) }), m.name)));
  const cl = $('#customList'); cl.innerHTML = '';
  if (!custom.length) cl.append(H('div', { class: 'empty' }, 'Keine eigenen Markierungen.'));
  custom.forEach(c => cl.append(H('div', { class: 'li', onclick: () => select(c.id, true) }, H('span', { html: iconSvg('custom', 20) }), c.name)));
  const pr = $('#progress'); pr.innerHTML = '';
  const cnt = counts();
  for (const k of ['safe', 'bank', 'keyroom', 'loot', 'secret', 'silo']) {
    if (!cnt[k]) continue;
    const done = markers.filter(m => m.cat === k && st.done.has(m.id)).length;
    pr.append(H('div', { class: 'meta', style: 'display:flex;justify-content:space-between;font-size:12px;color:#aab6bd' }, H('span', {}, CATS[k].label), H('span', {}, `${done}/${cnt[k]}`)),
      H('div', { class: 'bar' }, H('div', { style: `width:${(done / cnt[k] * 100).toFixed(0)}%` })));
  }
}

/* ---------------- Suche ---------------- */
const norm = s => String(s || '').toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '');
function search(q) {
  const box = $('#searchResults'); box.innerHTML = '';
  q = norm(q).trim(); if (!q) { box.classList.remove('on'); return []; }
  const res = [];
  for (const p of (D.pois || [])) if (norm(p.name).includes(q) || norm(p.alt).includes(q)) res.push({ kind: 'poi', p, name: p.name, sub: 'Ort · ' + (p.g || ''), score: norm(p.name).startsWith(q) ? 0 : 1 });
  for (const m of markers) {
    const hay = norm([m.name, m.poi, m.desc, m.loot, m.how, m.req].join(' '));
    if (hay.includes(q)) res.push({ kind: 'm', m, name: m.name, sub: (CATS[m.cat] || {}).label + ' · ' + gridRef(m.p[0], m.p[1]), score: norm(m.name).includes(q) ? 1 : 2 });
  }
  for (const r of allRoutes()) if (norm(r.name).includes(q)) res.push({ kind: 'r', r, name: r.name, sub: 'Lootroute', score: 1 });
  // Rasterfeld direkt
  if (/^[a-j]\d$/.test(q)) res.unshift({ kind: 'g', name: 'Feld ' + q.toUpperCase(), sub: 'Rasterfeld anspringen', score: -1, g: q.toUpperCase() });
  res.sort((a, b) => a.score - b.score);
  res.slice(0, 40).forEach((r, i) => {
    const icon = r.kind === 'm' ? iconSvg(r.m.cat, 20, markerColor(r.m)) : r.kind === 'r' ? '<span style="width:20px;text-align:center">⟿</span>' : '<span style="width:20px;text-align:center">⌖</span>';
    const it = H('div', { class: 'sr-item' + (i === 0 ? ' sel' : '') }, H('span', { html: icon }), H('div', {}, H('div', {}, r.name), H('div', { class: 'sr-sub' }, r.sub)));
    it.onclick = () => goResult(r);
    box.append(it);
  });
  if (!res.length) box.append(H('div', { class: 'sr-item' }, H('span', { class: 'sr-sub' }, 'Nichts gefunden.')));
  box.classList.add('on');
  return res;
}
let lastRes = [];
function goResult(r) {
  $('#searchResults').classList.remove('on');
  if (r.kind === 'm') { if (!st.cats[r.m.cat]) { st.cats[r.m.cat] = true; afterFilter(); } select(r.m.id, true); }
  else if (r.kind === 'poi') flyTo(r.p.pw || posOf(r.p), 4);
  else if (r.kind === 'r') { showTab('routes'); showRoute({ ...r.r, color: routeColor(r.r, allRoutes().findIndex(x => x.id === r.r.id)) }); }
  else if (r.kind === 'g') flyTo(cellPt(r.g), 4);
}

/* ---------------- Gitterbeschriftung + Minikarte + Status ---------------- */
const gl = $('#gridLabels');
function drawGridLabels() {
  gl.innerHTML = '';
  if (typeof refreshXhair === 'function') refreshXhair();
  if (!st.opts.grid) return;
  if (U * cam.s >= 46) { drawCellLabels(); return; } // Feldnamen in den Zellen ersetzen die Randbeschriftung
  const topY = clamp(toScreen([0, Y0])[1] + 12, 12, vh - 12), leftX = clamp(toScreen([X0, 0])[0] + 12, 12, vw - 12);
  for (let i = 0; i < COLS.length; i++) {
    const [x] = toScreen([(i + .5) * U, 0]); if (x < 0 || x > vw) continue;
    gl.append(H('span', { style: `left:${x}px;top:${topY}px` }, COLS[i]));
  }
  for (let r = 0; r <= (META.rows || 9); r++) {
    const [, y] = toScreen([0, (r - .5) * U]); if (y < 0 || y > vh) continue;
    gl.append(H('span', { style: `left:${leftX}px;top:${y}px` }, r));
  }
}
// Feldname oben links in jeder sichtbaren Zelle, sobald die Zellen groß genug sind
function drawCellLabels() {
  for (let i = 0; i < COLS.length; i++) for (let r = 0; r <= (META.rows || 9); r++) {
    const [x, y] = toScreen([i * U, (r - 1) * U]);
    if (x > vw || y > vh || x + U * cam.s < 0 || y + U * cam.s < 0) continue;
    gl.append(H('b', { class: 'cell', style: `left:${x + 5}px;top:${y + 4}px` }, COLS[i] + r));
  }
}
// Fadenkreuz am Mauszeiger mit Rasterfeld daneben
const xh = H('div', { id: 'xhair' }, H('i', { class: 'h' }), H('i', { class: 'v' }), H('span', {}));
stage.append(xh);
function moveXhair(cx, cy) {
  const r = stage.getBoundingClientRect(), x = cx - r.left, y = cy - r.top;
  const [wx, wy] = toWorld(x, y);
  xh.style.transform = `translate(${x}px,${y}px)`; xh.style.display = 'block';
  const g = gridRef(wx, wy);
  // Feinposition im Feld (wie Ziffernblock 1–9: 7 8 9 oben, 1 2 3 unten) hilft beim Finden im Spiel
  const fx = ((wx % U) + U) % U / U, fy = ((wy % U) + U) % U / U;
  const sub = [7, 8, 9, 4, 5, 6, 1, 2, 3][Math.min(2, Math.floor(fy * 3)) * 3 + Math.min(2, Math.floor(fx * 3))];
  xh.lastChild.textContent = g === '–' ? '' : g + ' · ' + sub;
}
let lastPtr = null;
stage.addEventListener('pointermove', e => {
  if (e.pointerType === 'touch') { xh.style.display = 'none'; return; }
  lastPtr = [e.clientX, e.clientY];
  if (e.target.closest && !e.target.closest('#map')) { xh.style.display = 'none'; stage.classList.add('no-xh'); return; }
  stage.classList.remove('no-xh'); moveXhair(e.clientX, e.clientY);
});
stage.addEventListener('pointerleave', () => { xh.style.display = 'none'; lastPtr = null; });
function refreshXhair() { if (lastPtr && xh.style.display !== 'none') moveXhair(lastPtr[0], lastPtr[1]); }
const mini = $('#mini'); let miniView;
function buildMini() {
  mini.setAttribute('viewBox', `${X0} ${Y0} ${WW} ${WH}`);
  mini.innerHTML = '';
  S('use', { href: '#terrain' }, mini);
  miniView = S('rect', { fill: 'rgba(255,255,255,.08)', stroke: '#e8b23a', 'stroke-width': 30 }, mini);
}
function updateMini() {
  if (!miniView) return;
  const [a, b] = [toWorld(0, 0), toWorld(vw, vh)];
  miniView.setAttribute('x', a[0]); miniView.setAttribute('y', a[1]);
  miniView.setAttribute('width', b[0] - a[0]); miniView.setAttribute('height', b[1] - a[1]);
}
$('#miniWrap').addEventListener('click', e => {
  const r = mini.getBoundingClientRect();
  const k = Math.min(r.width / WW, r.height / WH), ox = (r.width - WW * k) / 2, oy = (r.height - WH * k) / 2;
  flyTo([X0 + (e.clientX - r.left - ox) / k, Y0 + (e.clientY - r.top - oy) / k], null, 400);
});

/* ---------------- Eingabe: Ziehen, Zoomen, Tasten ---------------- */
const ptrs = new Map(); let drag = null, pinch = null, moved = false, pinchAt = 0, lastTap = null;
// Langes Drücken (Touch/Stift) auf ein Kartensymbol öffnet dessen Infos; Maus bleibt unverändert
const LP_MS = 480, LP_TOL = 10; let lp = null, lpFired = false;
function lpCancel() { if (lp) { clearTimeout(lp.t); lp = null; } }
function lpStart(e) {
  lpCancel();
  if (e.pointerType === 'mouse' || ptrs.size !== 1 || picking()) return;
  const g = e.target && e.target.closest && e.target.closest('.mk'); if (!g || !byId.get(g.dataset.id)) return;
  const id = g.dataset.id;
  lp = { x: e.clientX, y: e.clientY, t: setTimeout(() => {
    lp = null; lpFired = true;
    drag = null; stage.classList.remove('dragging'); hideTip();
    try { navigator.vibrate && navigator.vibrate(15); } catch { }
    select(id);
    // schmal: Symbol über das Blatt von unten schieben, ohne Zoom
    if (window.innerWidth < 700) { const m = byId.get(id); if (m) requestAnimationFrame(() => flyTo(m.p, null, 400, detailOffset())); }
  }, LP_MS) };
}
svg.addEventListener('contextmenu', e => { if (lp || lpFired) e.preventDefault(); });
svg.addEventListener('pointerdown', e => {
  if (e.button !== 0 && e.pointerType === 'mouse') return;
  ptrs.set(e.pointerId, [e.clientX, e.clientY]);
  lpFired = false;
  if (ptrs.size === 1) lpStart(e); else lpCancel();
  if (ptrs.size === 1) { drag = { x: e.clientX, y: e.clientY, tx: cam.tx, ty: cam.ty }; moved = false; }
  if (ptrs.size === 2) { pinchAt = performance.now(); lastTap = null; const [a, b] = [...ptrs.values()]; pinch = { d: Math.hypot(a[0] - b[0], a[1] - b[1]), m: [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2] }; pinched = true; hideTip(); stopPlay(); }
});
svg.addEventListener('pointermove', e => {
  const r = stage.getBoundingClientRect();
  const [wx, wy] = toWorld(e.clientX - r.left, e.clientY - r.top);
  $('#stGrid').textContent = gridRef(wx, wy);
  if (!ptrs.has(e.pointerId)) return;
  ptrs.set(e.pointerId, [e.clientX, e.clientY]);
  if (lp && Math.hypot(e.clientX - lp.x, e.clientY - lp.y) > LP_TOL) lpCancel();
  if (lpFired) return;
  if (pinch && ptrs.size === 2) {
    const [a, b] = [...ptrs.values()], d = Math.hypot(a[0] - b[0], a[1] - b[1]);
    const m = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];
    cam.tx += m[0] - pinch.m[0]; cam.ty += m[1] - pinch.m[1];          // mitverschieben
    zoomAt(m[0] - r.left, m[1] - r.top, d / pinch.d);                    // um die Fingermitte zoomen
    pinch.d = d; pinch.m = m; pinchAt = performance.now(); return;
  }
  if (drag) {
    const dx = e.clientX - drag.x, dy = e.clientY - drag.y;
    // Touch: 10 px Spielraum, damit ein Tipp auf ein Symbol nicht als Verschieben zählt
    if (!moved && Math.hypot(dx, dy) > (e.pointerType === 'mouse' ? 4 : LP_TOL)) { moved = true; lpCancel(); stage.classList.add('dragging'); hideTip(); stopPlay(); try { svg.setPointerCapture(e.pointerId); } catch { } }
    if (moved) { cam.tx = drag.tx + dx; cam.ty = drag.ty + dy; apply(); }
  }
});
const endPtr = e => {
  ptrs.delete(e.pointerId);
  if (ptrs.size < 2 && pinch) { pinch = null; const rest = [...ptrs.values()][0]; if (rest) drag = { x: rest[0], y: rest[1], tx: cam.tx, ty: cam.ty }; }
  if (ptrs.size === 0) { stage.classList.remove('dragging'); drag = null; }
};
let pinched = false;
svg.addEventListener('pointerup', e => {
  if (!ptrs.has(e.pointerId)) return;
  lpCancel();
  const wasDrag = moved || pinched; endPtr(e);
  if (ptrs.size === 0) pinched = false;
  if (lpFired) return;
  if (e.button !== 0 && e.pointerType === 'mouse') return;
  if (!wasDrag && e.target.closest && !e.target.closest('.mk,.cluster,.station')) {
    if (picking()) modeClick(e, null); else if (st.sel) select(null);
  }
});
svg.addEventListener('pointercancel', e => { lpCancel(); endPtr(e); });
svg.addEventListener('wheel', e => {
  e.preventDefault(); stopPlay();
  const r = stage.getBoundingClientRect();
  const delta = e.deltaMode === 1 ? e.deltaY * 30 : e.deltaY;
  zoomAt(e.clientX - r.left, e.clientY - r.top, Math.pow(1.0018, -delta));
}, { passive: false });
svg.addEventListener('pointerup', e => {
  if (e.pointerType !== 'touch' || pinched || moved) return;
  if (lpFired) { lastTap = null; return; }
  const now = performance.now();
  if (picking() || now - pinchAt < 450) { lastTap = null; return; }
  if (lastTap && now - lastTap.t < 320 && Math.hypot(e.clientX - lastTap.x, e.clientY - lastTap.y) < 30) {
    const r = stage.getBoundingClientRect(); smoothZoom(e.clientX - r.left, e.clientY - r.top, 2.2); lastTap = null; return;
  }
  lastTap = { t: now, x: e.clientX, y: e.clientY };
});
svg.addEventListener('dblclick', e => {
  if (e.pointerType === 'touch' || (e.sourceCapabilities && e.sourceCapabilities.firesTouchEvents)) return; const r = stage.getBoundingClientRect(); smoothZoom(e.clientX - r.left, e.clientY - r.top, e.shiftKey ? 1 / 2.2 : 2.2); });
function smoothZoom(px, py, f) {
  const [wx, wy] = toWorld(px, py); const target = clamp(cam.s * f, minS(), maxS());
  const c = toWorld(vw / 2, vh / 2);
  const k = cam.s / target;
  flyTo([wx + (c[0] - wx) * k, wy + (c[1] - wy) * k], target / cam.fit, 320);
}
$('#zIn').onclick = () => smoothZoom(vw / 2, vh / 2, 1.8);
$('#zOut').onclick = () => smoothZoom(vw / 2, vh / 2, 1 / 1.8);
$('#zFit').onclick = () => { measure(); const s0 = fitScale(); flyTo([(X0 + X1) / 2, (Y0 + Y1) / 2], s0 / cam.fit, 450); };
$('#measureBtn').onclick = () => setMode(st.mode === 'measure' ? null : 'measure');
$('#fsBtn').onclick = () => toggleFs();

document.addEventListener('keydown', e => {
  if ((e.altKey && e.key.toLowerCase() === 'm') || e.key === 'F11') { e.preventDefault(); toggleFs(); return; }
  const ae = document.activeElement;
  const typing = ae && (ae.tagName === 'TEXTAREA' || (ae.tagName === 'INPUT' && /^(text|search|)$/.test(ae.type || '')));
  if (e.ctrlKey && e.key.toLowerCase() === 'f') { e.preventDefault(); if (fsOn) toggleFs(false); setSide(true); setTimeout(() => { $('#search').focus(); $('#search').select(); }, 0); return; }
  if (e.key === 'Escape') {
    if (!$('#modal').hidden) return closeModal();
    if (typing) { document.activeElement.blur(); $('#searchResults').classList.remove('on'); return; }
    if (st.mode) { if (st.mode === 'route') cancelDraft(); else setMode(null); return; }
    if (playState) return stopPlay();
    if (st.sel) return select(null);
    if (st.route) return showRoute(null);
    if (fsOn) return toggleFs(false);
    return;
  }
  if (typing) return;
  const P = 120;
  if (e.key === '+' || e.key === '=') smoothZoom(vw / 2, vh / 2, 1.6);
  else if (e.key === '-') smoothZoom(vw / 2, vh / 2, 1 / 1.6);
  else if (e.key === '0') $('#zFit').click();
  else if (e.key === 'ArrowLeft') { stopPlay(); cam.tx += P; apply(); }
  else if (e.key === 'ArrowRight') { stopPlay(); cam.tx -= P; apply(); }
  else if (e.key === 'ArrowUp') { stopPlay(); cam.ty += P; apply(); }
  else if (e.key === 'ArrowDown') { stopPlay(); cam.ty -= P; apply(); }
  else if (e.key.toLowerCase() === 'm') $('#measureBtn').click();
  else if (e.key.toLowerCase() === 'g') { $('#optGrid').click(); }
  else if (e.key.toLowerCase() === 'l') { $('#optLabels').click(); }
  else if (e.key.toLowerCase() === 'e' && st.sel) { const b = $('[data-act="done"]', detail); if (b) b.click(); }
  else if (e.key.toLowerCase() === 'f' && st.sel) { const b = $('[data-act="fav"]', detail); if (b) b.click(); }
  else if (e.key === '?') openHelp();
  else if (e.key.toLowerCase() === 'b' && !e.altKey && !e.ctrlKey) setSide(!!$('#app').classList.contains('noside'));
  else if (/^[1-5]$/.test(e.key)) showTab(['layers', 'routes', 'keys', 'missions', 'mine'][+e.key - 1]);
});

/* ---------------- Eigenes Kartenbild (Screenshot der Tac-Map) ---------------- */
const CALIB_PTS = [
  { label: 'das Festungssymbol (Turm) der Zitadelle – im Gefängnis ganz im Nordwesten', w: [686, 996] },
  { label: 'das Festungssymbol (Turm) der NuriGO Mall – im Osten, nördlich der Innenstadt', w: [2942, 2169] }
];
let baseImg = null, calib = [], prevImg = null, calibPending = false;
let idbConn = null;
function idb() {
  if (idbConn) return idbConn;
  return idbConn = new Promise((res, rej) => { const q = indexedDB.open('dmzkarte', 1); q.onupgradeneeded = () => q.result.createObjectStore('kv'); q.onsuccess = () => res(q.result); q.onerror = () => rej(q.error); });
}
async function idbGet(k) { try { const db = await idb(); return await new Promise(r => { const q = db.transaction('kv').objectStore('kv').get(k); q.onsuccess = () => r(q.result); q.onerror = () => r(null); }); } catch { return null; } }
async function idbSet(k, v) {
  try {
    const db = await idb();
    await new Promise((res, rej) => { const t = db.transaction('kv', 'readwrite'); if (v == null) t.objectStore('kv').delete(k); else t.objectStore('kv').put(v, k); t.oncomplete = res; t.onerror = () => rej(t.error); t.onabort = () => rej(t.error); });
    const wv = window.chrome && window.chrome.webview;
    if (k === 'baseImg' && wv) wv.postMessage('saveImg:' + JSON.stringify(v == null ? null : v));
    return true;
  } catch (err) { alert('Das Kartenbild konnte nicht dauerhaft gespeichert werden (' + ((err && err.name) || 'Fehler') + '). Es bleibt nur bis zum Schließen sichtbar.'); return false; }
}
let imgChecked = false;
const IMG_FRAME = () => ({ ...(META.imgFrame || { x: 0, y: 680, w: 3900, h: 2850 }) });
// Nur die Originalkarte: die eigene Zeichnung bleibt immer ausgeblendet, ohne Bild erscheint das Ladefeld.
function applyBaseImg() {
  const g = $('#terrain'); if (!g) return;
  const old = $('#baseImg'); if (old) old.remove();
  svg.classList.add('img-on');
  // Eigene Zeichnung vollständig entfernen (auch aus der Minikarte, die #terrain per <use> spiegelt)
  [...g.children].forEach(c => { if (!c.classList.contains('keep')) c.remove(); });
  for (const id of ['#worldLabels', '#vignette']) { const e = $(id); if (e) e.remove(); }
  const lp = $('#loadPanel'); if (lp) lp.style.display = (imgChecked && !baseImg) ? '' : 'none';
  if (!baseImg) return;
  const f = baseImg.frame;
  const im = S('image', { id: 'baseImg', class: 'keep', href: baseImg.url, x: f.x, y: f.y, width: f.w, height: f.h, preserveAspectRatio: 'none', opacity: baseImg.op ?? 1 });
  if (baseImg.clip && st.mode !== 'calib') {
    if (!$('#cMapRect')) { const cp = S('clipPath', { id: 'cMapRect' }, defs); S('rect', { x: X0, y: Y0, width: WW, height: WH }, cp); }
    im.setAttribute('clip-path', 'url(#cMapRect)');
  }
  g.insertBefore(im, $('.origzone') || $('#zonesG'));
}
function renderImgCtl() {
  const el = $('#imgCtl'); if (!el) return; el.innerHTML = '';
  if (canCapture) el.append(H('button', { class: 'btn primary', onclick: captureFromGame }, baseImg ? 'Neu aus dem Spiel aufnehmen' : 'Aus dem Spiel aufnehmen'));
  el.append(H('button', { class: 'btn' + (isAndroid ? ' primary' : ''), onclick: () => $('#imgFile').click() }, isAndroid ? 'Bild auswählen…' : 'Bilddatei wählen…'));
  if (host && baseImg && !calibPending) el.append(H('p', { class: 'hint' }, isAndroid ? 'Gesichert auf diesem Gerät (wird bei Bedarf automatisch neu geladen).' : 'Gesichert auf diesem PC (wird bei Bedarf automatisch neu geladen). ',
    isAndroid ? null : H('a', { href: '#', onclick: e => { e.preventDefault(); host.postMessage('openImgDir'); } }, 'Ordner öffnen')));
  if (META.fullMapUrl) el.append(H('p', { class: 'hint' }, 'Volle Auflösung: ', H('a', { href: META.fullMapUrl, target: '_blank', rel: 'noopener' }, 'Karte' + (META.fullMapLabel ? ' ' + META.fullMapLabel : '') + ' öffnen'),
    isAndroid ? ', lange drücken → „Bild herunterladen“, dann hier „Bild auswählen“.' : ', Rechtsklick → „Bild kopieren“, hier Strg+V.'));
  if (!baseImg) { el.append(H('p', { class: 'hint' }, canCapture ? 'Tac-Map im Spiel öffnen, dann „Aus dem Spiel aufnehmen“. Das Bild bleibt nur auf diesem PC.' : isAndroid ? 'Kartenbild aus der Galerie oder den Downloads wählen.' : 'Screenshot der Tac-Map mit Strg+V einfügen oder Bilddatei wählen.')); return; }
  const op = H('input', { type: 'range', min: 20, max: 100, value: Math.round((baseImg.op ?? 1) * 100), class: 'img-op' });
  op.oninput = () => { baseImg.op = op.value / 100; const im = $('#baseImg'); if (im) im.setAttribute('opacity', baseImg.op); };
  op.onchange = () => idbSet('baseImg', baseImg);
  el.append(H('div', { class: 'img-row' }, H('span', {}, 'Deckkraft'), op),
    H('div', { class: 'img-row' },
      H('button', { class: 'btn', onclick: startCalib }, 'Ausrichten (2 Klicks)'),
      !baseImg.std ? null : H('button', { class: 'btn ghost', title: 'Rahmen des erkannten Kartenbilds wiederherstellen', onclick: () => { baseImg.frame = { ...baseImg.std }; baseImg.clip = false; idbSet('baseImg', baseImg); applyBaseImg(); } }, 'Standardrahmen'),
      H('button', { class: 'btn ghost', onclick: () => { if (!confirm('Originalkarte entfernen?')) return; baseImg = null; idbSet('baseImg', null); applyBaseImg(); renderImgCtl(); } }, 'Entfernen')));
}
function startCalib() { calib = []; fitView(); setMode('calib'); }
function loadImgFile(f) {
  const isImg = f && (/^image\//.test(f.type) || (!f.type && /\.(png|jpe?g|webp|gif|bmp|avif)$/i.test(f.name || '')));
  if (!isImg) { alert('Bitte eine Bilddatei (PNG, JPG, WebP) wählen.'); return; }
  if (st.mode === 'route' || st.mode === 'measure' || st.mode === 'marker') { alert('Bitte zuerst den laufenden Modus (Route, Messen, Markierung) beenden.'); return; }
  const rd = new FileReader();
  rd.onerror = () => alert('Das Bild konnte nicht gelesen werden.');
  rd.onload = () => useImage(rd.result, false);
  rd.readAsDataURL(f);
}
// Bild übernehmen. Bildschirmaufnahme: Rahmen unbekannt → sofort 2-Klick-Ausrichtung.
function useImage(url, screenshot) {
  const probe = new Image();
  probe.onerror = () => alert('Das Bild konnte nicht gelesen werden.');
  probe.onload = () => { calib = []; if (screenshot) startScreenshotCalib(url, probe); else useFileImage(url, probe); };
  probe.src = url;
}
// Bildschirmaufnahme oder unbekanntes Format: Rahmen geschätzt, Speichern erst nach der 2-Klick-Ausrichtung
function startScreenshotCalib(url, probe) {
  const w = 5600, h = w * probe.naturalHeight / probe.naturalWidth;
  if (!calibPending) prevImg = baseImg;
  baseImg = { url, frame: { x: 2000 - w / 2, y: 1600 - h / 2, w, h }, op: 1, clip: false, screenshot: true };
  calibPending = true;
  applyBaseImg(); renderImgCtl(); fitView(); setMode('calib');
}
// Bekanntes Kartenbild (Seitenverhältnis UND Pixelbreite) → sitzt sofort
function useFileImage(url, probe) {
  const nw = probe.naturalWidth, nh = probe.naturalHeight, asp = nw / nh;
  const known = (META.imgFrames || []).find(k => Math.abs(asp - k.aspect) < 0.01 && (!k.widths || k.widths.includes(nw)));
  if (!known) { startScreenshotCalib(url, probe); return; }
  calibPending = false; prevImg = null; calib = [];
  baseImg = { url, frame: { ...known.frame }, std: { ...known.frame }, op: 1, clip: false };
  idbSet('baseImg', baseImg); applyBaseImg(); renderImgCtl(); fitView();
  // Festungen für die Prüfung zeigen, danach wieder wie vorher
  if (!st.cats.fortress && fortRestore === null) { fortRestore = false; st.cats.fortress = true; afterFilter(); emptyHint(); }
  setMode('imgcheck');
}
// Aufnahme aus dem laufenden Spiel (nur in der Windows-App; die App fotografiert den Bildschirm, keine Spieldateien)
const host = window.chrome && window.chrome.webview;
const isAndroid = !!window.DMZ_ANDROID;
const canCapture = !!host && !isAndroid;
function captureFromGame() {
  if (!host) { alert('Die Aufnahme geht nur in der Windows-App.'); return; }
  if (st.mode === 'route' || st.mode === 'measure' || st.mode === 'marker') { alert('Bitte zuerst den laufenden Modus beenden.'); return; }
  if (baseImg && !confirm('Neue Aufnahme machen? Die jetzige Originalkarte wird erst ersetzt, wenn die neue ausgerichtet ist.')) return;
  host.postMessage('capture:6');
}
if (host) host.addEventListener('message', ev => {
  const d = ev.data;
  if (!d || d.type !== 'capture') return;
  if (d.err || !d.url) { alert('Aufnahme fehlgeschlagen: ' + (d.err || 'kein Bild') + '\nTipp: Spiel im Modus „Randlos“ oder „Fenster“ laufen lassen.'); return; }
  useImage(d.url, true);
});
function initBaseImg() {
  const lp = H('div', { id: 'loadPanel' },
    H('h2', {}, isAndroid ? 'Originalkarte laden' : 'Originalkarte aus dem Spiel holen'),
    isAndroid ? H('ol', { class: 'lp-steps' },
      H('li', {}, 'Auf „Karte im Browser öffnen“ tippen.'),
      H('li', {}, 'Im Browser lange auf die Karte drücken → „Bild herunterladen“.'),
      H('li', {}, 'Zurück in die App und „Bild auswählen“ → das heruntergeladene Bild wählen. Es sitzt sofort und bleibt gespeichert.')) : null,
    isAndroid && META.fullMapUrl ? H('div', { class: 'lp-btns' },
      H('a', { class: 'btn', href: META.fullMapUrl, target: '_blank', rel: 'noopener' }, 'Karte im Browser öffnen'),
      H('button', { class: 'btn primary', onclick: () => $('#imgFile').click() }, 'Bild auswählen…')) : null,
    isAndroid ? null : H('p', {}, host ? 'Die App bringt kein Kartenbild mit – sie holt es einmal aus deinem Spiel:' : 'Lade ein Bild der Hajin-Tac-Map: Screenshot mit Win+Umschalt+S, dann hier Strg+V.'),
    !canCapture ? null : H('ol', { class: 'lp-steps' },
      H('li', {}, 'Spiel starten, in DMZ die Tac-Map von Hajin öffnen und ganz herauszoomen.'),
      H('li', {}, 'Hier auf „Aus dem Spiel aufnehmen“ klicken. Die App verschwindet für 6 Sekunden – in der Zeit ins Spiel wechseln (Alt+Tab), die Karte muss sichtbar sein.'),
      H('li', {}, 'Die App kommt zurück: zweimal klicken (Zitadelle, NuriGO Mall), fertig. Ab dann zeigt sie bei jedem Start diese Originalkarte.')),
    canCapture ? H('button', { class: 'btn primary', onclick: captureFromGame }, 'Aus dem Spiel aufnehmen') : null,
    META.fullMapUrl && !isAndroid ? H('div', { class: 'lp-full' },
      H('b', {}, 'Ganze Karte in voller Auflösung' + (META.fullMapLabel ? ' (' + META.fullMapLabel + ')' : '') + ': '),
      H('a', { href: META.fullMapUrl, target: '_blank', rel: 'noopener' }, 'Bild im Browser öffnen'),
      ', dort Rechtsklick → „Bild kopieren“, hier Strg+V. Passt sofort, ohne Ausrichten.') : null,
    isAndroid ? H('p', { class: 'hint' }, 'Das Bild bleibt nur auf diesem Gerät und muss nur einmal geladen werden.') :
    H('p', { class: 'hint' }, 'Alternativ: Screenshot mit Win+Umschalt+S und hier Strg+V – oder eine Bilddatei ',
      H('a', { href: '#', onclick: e => { e.preventDefault(); $('#imgFile').click(); } }, 'auswählen'), ' bzw. hierher ziehen. Spiel am besten im Modus „Randlos“.'));
  stage.append(lp);
  const fi = $('#imgFile');
  if (fi) fi.onchange = e => { loadImgFile(e.target.files[0]); e.target.value = ''; };
  const hasFiles = e => [...((e.dataTransfer && e.dataTransfer.types) || [])].includes('Files');
  document.addEventListener('dragover', e => { if (hasFiles(e)) { e.preventDefault(); stage.classList.add('drop'); } });
  document.addEventListener('dragleave', e => { if (!e.relatedTarget) stage.classList.remove('drop'); });
  document.addEventListener('drop', e => { if (!hasFiles(e)) return; e.preventDefault(); stage.classList.remove('drop'); loadImgFile(e.dataTransfer.files[0]); });
  // Strg+V: kopiertes Kartenbild (z. B. Rechtsklick → „Bild kopieren“ im Browser) einfügen
  document.addEventListener('paste', e => {
    const ae = document.activeElement;
    if (ae && (ae.tagName === 'TEXTAREA' || (ae.tagName === 'INPUT' && /^(text|search|)$/.test(ae.type || '')))) return;
    const it = [...(e.clipboardData ? e.clipboardData.items : [])].find(i => i.kind === 'file' && /^image\//.test(i.type));
    if (!it) return;
    e.preventDefault();
    if (baseImg && !confirm('Die geladene Originalkarte durch das eingefügte Bild ersetzen?')) return;
    loadImgFile(it.getAsFile());
  });
  applyBaseImg();
  idbGet('baseImg').then(v => {
    if (v && v.url) { baseImg = v; imgChecked = true; applyBaseImg(); renderImgCtl(); return; }
    if (!host) { imgChecked = true; applyBaseImg(); renderImgCtl(); return; }
    // Sicherung auf dem PC fragen; ohne Antwort nach 2 s das Ladefeld zeigen
    const fallback = setTimeout(() => { host.removeEventListener('message', onMsg); imgChecked = true; applyBaseImg(); renderImgCtl(); }, 2000);
    const onMsg = ev => {
      const d = ev.data; if (!d || d.type !== 'savedImg') return;
      host.removeEventListener('message', onMsg); clearTimeout(fallback);
      if (baseImg || calibPending) return;
      let saved = null; try { saved = d.data ? JSON.parse(d.data) : null; } catch { }
      if (saved && saved.url && saved.frame) { baseImg = saved; idbSet('baseImg', saved); }
      imgChecked = true; applyBaseImg(); renderImgCtl();
    };
    host.addEventListener('message', onMsg);
    host.postMessage('loadImg');
  });
}

/* ---------------- Tabs, Optionen, Suche verdrahten ---------------- */
function showTab(t) {
  $$('.tabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === t));
  $$('.tab').forEach(s => s.classList.toggle('on', s.id === 'tab-' + t));
}
$$('.tabs button').forEach(b => (b.onclick = () => showTab(b.dataset.tab)));
const optMap = { optGrid: 'grid', optPoi: 'poi', optLabels: 'labels', optCluster: 'cluster', optHideDone: 'hideDone', optConf: 'conf', optZones: 'zones', optOrigZones: 'origZones' };
for (const [id, k] of Object.entries(optMap)) {
  const el = document.getElementById(id); el.checked = !!st.opts[k];
  el.onchange = () => { st.opts[k] = el.checked; applyOpts(); save(); lastClusterS = 0; recluster(); layoutOverlay(); drawGridLabels(); };
}
function applyOpts() {
  svg.classList.toggle('hide-grid', !st.opts.grid); stage.classList.toggle('hide-grid', !st.opts.grid);
  svg.classList.toggle('hide-poi', !st.opts.poi); svg.classList.toggle('hide-zones', !st.opts.zones); svg.classList.toggle('hide-origzones', !st.opts.origZones);
}
$('#allOn').onclick = () => { allCats.forEach(k => (st.cats[k] = true)); afterFilter(); };
$('#allOff').onclick = () => { allCats.forEach(k => (st.cats[k] = false)); afterFilter(); };
$('#newRoute').onclick = () => startDraft();
$('#newMarker').onclick = () => setMode('marker');
$('#resetDone').onclick = () => { if (!st.done.size || !confirm(`Alle ${st.done.size} erledigten Markierungen zurücksetzen?`)) return; st.done.clear(); save(); markers.forEach(refreshBadges); renderMine(); layoutOverlay(); if (st.sel) renderDetail(byId.get(st.sel)); };
$('#exportBtn').onclick = () => {
  const json = JSON.stringify({ app: 'DmzKarte', v: 1, done: [...st.done], fav: [...st.fav], notes: st.notes, custom, myRoutes }, null, 2);
  if (window.DMZ_ANDROID) { window.chrome.webview.postMessage('saveText:dmz-karte-daten.json\n' + json); return; }
  const blob = new Blob([json], { type: 'application/json' });
  const url = URL.createObjectURL(blob);
  const a = H('a', { href: url, download: 'dmz-karte-daten.json' }); document.body.append(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 4000);
};
$('#importBtn').onclick = () => $('#importFile').click();
$('#importFile').onchange = async e => {
  const f = e.target.files[0]; if (!f) return;
  try {
    const j = JSON.parse(await f.text());
    const arr = v => v == null || Array.isArray(v);
    const okPt = q => Array.isArray(q) && q.length === 2 && q.every(Number.isFinite);
    if (!j || typeof j !== 'object' || !arr(j.done) || !arr(j.fav) || !arr(j.custom) || !arr(j.myRoutes) || (j.notes != null && typeof j.notes !== 'object')) throw new Error('Form');
    if ((j.custom || []).some(c => !c || typeof c.id !== 'string' || !okPt(c.p) || (c.src != null && !Array.isArray(c.src)))) throw new Error('Markierung');
    if ((j.myRoutes || []).some(r => !r || typeof r.id !== 'string' || !Array.isArray(r.stations) || r.stations.some(s => !s || (!s.ref && !okPt(s.p))))) throw new Error('Route');
    (j.done || []).forEach(x => st.done.add(x)); (j.fav || []).forEach(x => st.fav.add(x));
    Object.assign(st.notes, j.notes || {});
    for (const c of (j.custom || [])) if (!custom.some(x => x.id === c.id)) custom.push(c);
    for (const r of (j.myRoutes || [])) if (!myRoutes.some(x => x.id === r.id)) myRoutes.push(r);
    save(); syncCustom(); buildMarkers(); renderAll();
  } catch { alert('Datei konnte nicht gelesen werden.'); }
  e.target.value = '';
};
const sIn = $('#search');
sIn.addEventListener('input', () => (lastRes = search(sIn.value)));
sIn.addEventListener('keydown', e => { if (e.key === 'Enter' && lastRes[0]) { goResult(lastRes[0]); sIn.blur(); } });
document.addEventListener('pointerdown', e => { if (!e.target.closest('.search')) $('#searchResults').classList.remove('on'); });

/* ---------------- Modal ---------------- */
function openModal(html) { $('#modalBody').innerHTML = html; $('#modal').hidden = false; }
function closeModal() { $('#modal').hidden = true; }
$('#modal').addEventListener('click', e => { if (e.target.id === 'modal' || e.target.classList.contains('modal-x')) closeModal(); });
function openHelp() {
  if (window.DMZ_ANDROID) return openModal(`<h2>Bedienung</h2><table class="keys">
  <tr><td>Zwei Finger</td><td>Zoomen und gleichzeitig verschieben</td></tr>
  <tr><td>Ein Finger ziehen</td><td>Karte verschieben</td></tr>
  <tr><td>Doppeltipp</td><td>Hineinzoomen</td></tr>
  <tr><td>Tipp oder langes Drücken auf Marker</td><td>Details, Notiz, erledigt, Favorit, Schlüssel-Verbindung</td></tr>
  <tr><td>☰ / «</td><td>Seitenleiste ein-/ausblenden</td></tr>
  <tr><td>⛶</td><td>Vollbild ohne Statusleiste</td></tr>
  <tr><td>◎</td><td>Ganze Karte zeigen</td></tr>
  <tr><td>Zurück-Taste</td><td>Auswahl, Modus, Schublade oder Vollbild schließen</td></tr>
  <tr><td>Orange Feldnamen</td><td>Rasterfelder wie im Spiel (z. B. F4)</td></tr></table>`);
  openModal(`<h2>Bedienung</h2><table class="keys">
  <tr><td>Mausrad</td><td>Zoomen (um den Mauszeiger)</td></tr>
  <tr><td>Langes Drücken (Touch/Stift)</td><td>Details eines Markers öffnen</td></tr>
  <tr><td>Ziehen</td><td>Karte verschieben</td></tr>
  <tr><td>Doppelklick</td><td>Hineinzoomen (mit <kbd>Umschalt</kbd>: heraus)</td></tr>
  <tr><td>Maus 1,5 s auf Marker</td><td>Infokarte mit Beschreibung, Zugang und Loot</td></tr>
  <tr><td>Klick auf Marker</td><td>Details, Notiz, erledigt, Favorit, Schlüssel-Verbindung</td></tr>
  <tr><td><kbd>Strg</kbd>+<kbd>F</kbd></td><td>Suchen (auch Rasterfeld wie „F4“)</td></tr>
  <tr><td><kbd>+</kbd> <kbd>−</kbd> <kbd>0</kbd></td><td>Zoom / ganze Karte</td></tr>
  <tr><td>Pfeiltasten</td><td>Verschieben</td></tr>
  <tr><td><kbd>1</kbd>–<kbd>5</kbd></td><td>Reiter Ebenen, Routen, Schlüssel, Missionen, Meine</td></tr>
  <tr><td><kbd>E</kbd> / <kbd>F</kbd></td><td>Ausgewählten Ort erledigt / Favorit</td></tr>
  <tr><td><kbd>M</kbd></td><td>Entfernung messen</td></tr>
  <tr><td><kbd>G</kbd> / <kbd>L</kbd></td><td>Raster / Markernamen umschalten</td></tr>
  <tr><td><kbd>B</kbd></td><td>Seitenleiste ein-/ausblenden</td></tr>
  <tr><td><kbd>Alt</kbd>+<kbd>M</kbd> / <kbd>F11</kbd></td><td>Vollbild: nur die Karte (<kbd>Esc</kbd> beendet)</td></tr>
  <tr><td><kbd>Esc</kbd></td><td>Auswahl, Modus oder Route schließen</td></tr></table>`);
}
$('#helpBtn').onclick = openHelp;
$('#infoBtn').onclick = () => {
  const srcs = new Map();
  for (const m of markers) for (const u of (m.src || [])) { try { const h = new URL(u).hostname.replace(/^www\./, ''); srcs.set(h, (srcs.get(h) || 0) + 1); } catch { } }
  openModal(`<h2>DMZ-Karte · ${esc(META.name || '')}</h2>
  <p><b>${esc(META.full || '')}</b> · ${esc(META.game || '')}<br>Datenstand ${esc(META.stand || '')} · ${esc(META.season || '')}</p>
  <p>Version ${esc(APP_VERSION)}${BUILD ? ' · gebaut ' + esc(BUILD) + ' Uhr' : ''}</p>
  <p>${esc(META.hint || '')}</p>
  <h3>Wie genau sind die Positionen?</h3>
  <p>Es gibt keine offiziellen Koordinaten. Orte, Festungen, Compounds, Türme, Lager, Wachen, Tankstellen und Exfils (Sicherheit „hoch“) sitzen auf den Koordinaten der Fan-Karten metaradar.gg, dmzmap.com und dmzcodex.com (Bunker, Silos, SAM-Stellungen, Schlüsselräume, Tastenfeld-Türen, Nachschub, Drohnen); die Umrechnung trifft alle 138 Rasterangaben und die Compounds auf 0 Einheiten genau. „Mittel“ = Gebäude oder Feld belegt, die Stelle darin geschätzt; „niedrig“ = nur das Rasterfeld ist bekannt (gestrichelter Ring). Codes von Banken und Keypads wechseln jede Runde.</p>
  <p>Hintergrund ist ausschließlich die Originalkarte, die du selbst lädst (Reiter Ebenen → Originalkarte). Sie bleibt nur auf diesem ${window.DMZ_ANDROID ? 'Gerät' : 'PC'}. Inoffizielles Fan-Werkzeug, nicht mit Activision oder Infinity Ward verbunden.</p>
  <h3>Quellen (${srcs.size})</h3><p>${[...srcs.entries()].sort((a, b) => b[1] - a[1]).map(([h, n]) => esc(h) + ' (' + n + ')').join(' · ')}</p>`);
};

/* ---------------- Start ---------------- */
/* ---------------- Seitenleiste ein-/ausblenden ---------------- */
function setSide(show) {
  if (window.innerWidth >= 700 && !$('#app').classList.contains('fs')) { st.opts.side = show; save(); }
  $('#app').classList.toggle('noside', !show);
}
(function initSide() {
  const hide = H('button', { id: 'sideHide', class: 'side-hide', title: 'Seitenleiste ausblenden (B)', onclick: () => setSide(false) }, '«');
  $('#side .brand').append(hide);
  stage.append(H('button', { id: 'sideOpen', title: 'Seitenleiste einblenden (B)', onclick: () => setSide(true) }, '☰'));
  const schmal = () => window.innerWidth < 700;
  if (schmal()) $('#app').classList.add('noside'); else setSide(st.opts.side !== false);
  // Schublade schließt beim Tippen auf die Karte (nur schmal)
  stage.addEventListener('pointerdown', () => { if (schmal() && !$('#app').classList.contains('noside')) $('#app').classList.add('noside'); }, true);
  // Beim Auf-/Zuklappen: schmal → Schublade zu, breit → gespeicherte Wahl
  let warSchmal = schmal();
  window.addEventListener('resize', () => { const jetzt = schmal(); if (jetzt === warSchmal) return; warSchmal = jetzt;
    if ($('#app').classList.contains('fs')) return;   // im Vollbild entscheidet der Nutzer per ☰
    $('#app').classList.toggle('noside', jetzt ? true : st.opts.side === false); });
})();
// Zurück-Taste (Android): true = in der Karte erledigt
window.__dmzBack = () => {
  if (!$('#modal').hidden) { closeModal(); return true; }
  if (window.innerWidth < 700 && !$('#app').classList.contains('noside')) { $('#app').classList.add('noside'); return true; }
  if (st.mode) { if (st.mode === 'route') cancelDraft(); else setMode(null); return true; }
  if (playState) { stopPlay(); return true; }
  if (st.sel) { select(null); return true; }
  if (st.route) { showRoute(null); return true; }
  if (fsOn) { toggleFs(false); return true; }
  return false;
};
/* ---------------- Vollbild: nur die Karte, ohne Titelleiste und Taskleiste ---------------- */
let fsOn = false, fsSideVorher = null;
function toggleFs(on) {
  fsOn = on === undefined ? !fsOn : !!on;
  if (fsOn) { fsSideVorher = { offen: !$('#app').classList.contains('noside'), schmal: window.innerWidth < 700 }; $('#app').classList.add('noside'); }
  else if (fsSideVorher !== null) {
    const schmalJetzt = window.innerWidth < 700;
    // Breite hat sich im Vollbild geändert (Fold auf-/zugeklappt, Fenster) → Standard der neuen Breite statt des alten Zustands
    const offen = schmalJetzt !== fsSideVorher.schmal ? (!schmalJetzt && st.opts.side !== false) : fsSideVorher.offen;
    $('#app').classList.toggle('noside', !offen); fsSideVorher = null;
  }
  $('#app').classList.toggle('fs', fsOn);
  const b = $('#fsBtn'); if (b) b.classList.toggle('on', fsOn);
  const wv = window.chrome && window.chrome.webview;
  if (wv) wv.postMessage('fullscreen:' + (fsOn ? 1 : 0));
  else if (fsOn && !document.fullscreenElement) document.documentElement.requestFullscreen().catch(() => { });
  else if (!fsOn && document.fullscreenElement) document.exitFullscreen().catch(() => { });
}
if (window.chrome && window.chrome.webview) window.chrome.webview.postMessage('fullscreen:0');
document.addEventListener('fullscreenchange', () => { if (!document.fullscreenElement && fsOn && !(window.chrome && window.chrome.webview)) toggleFs(false); });
function renderAll() { renderCats(); renderRoutes(); renderMissions(); renderKeys(); renderMine(); emptyHint(); }
function emptyHint() {
  let h = $('#emptyHint');
  if (!h) { h = H('div', { id: 'emptyHint' }, 'Links eine Ebene anklicken (z. B. Schlüsselräume), um Orte auf der Karte zu zeigen.'); stage.append(h); }
  h.style.display = allCats.some(c => st.cats[c]) ? 'none' : '';
}
function init() {
  $('#mapTitle').textContent = META.name || 'Hajin';
  $('#mapSub').textContent = (META.full || 'DMZ') + ' · MW4';
  $('#stand').textContent = 'Daten ' + (META.stand || '') + ' · v' + APP_VERSION;
  document.title = 'DMZ-Karte – ' + (META.name || 'Hajin');
  buildDefs(); buildTerrain(); buildMini(); initBaseImg();
  measure(); fitView(); buildMarkers(); applyOpts(); renderAll();
  const remeasure = () => { if (!vw) return; const c = toWorld(vw / 2, vh / 2), z = cam.s / cam.fit; measure(); cam.fit = fitScale(); cam.s = cam.fit * z; cam.tx = vw / 2 - c[0] * cam.s; cam.ty = vh / 2 - c[1] * cam.s; apply(); drawGridLabels(); refreshXhair(); };
  window.addEventListener('resize', remeasure);
  if (window.ResizeObserver) new ResizeObserver(() => { const r = stage.getBoundingClientRect(); if (Math.abs(r.width - vw) > 1 || Math.abs(r.height - vh) > 1) remeasure(); }).observe(stage);
}
init();
})();
