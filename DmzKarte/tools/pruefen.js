const fs = require('fs'), path = require('path');
// Aufruf: node tools/pruefen.js  – Marker auf Land, IDs eindeutig, Verweise gültig. Muss „Probleme 0“ melden.
const base = process.argv[2] || path.join(__dirname, '..', 'web');
const ERLAUBT = ['poi-rbc', 'poi-dam']; // Grenzübergang auf der Brücke, Staudamm
global.window = {};
for (const f of ['data.js', 'data-terrain.js', 'data-markers.js', 'data-keys.js', 'data-routes.js']) eval(fs.readFileSync(path.join(base, f), 'utf8'));
const D = window.DMZ_DATA, T = D.terrain;
const inPoly = (x, y, p) => { let c = false; for (let i = 0, j = p.length - 1; i < p.length; j = i++) { const [xi, yi] = p[i], [xj, yj] = p[j]; if ((yi > y) !== (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c; } return c; };
const segD = (px, py, a, b) => { const dx = b[0] - a[0], dy = b[1] - a[1]; const t = Math.max(0, Math.min(1, ((px - a[0]) * dx + (py - a[1]) * dy) / (dx * dx + dy * dy))); return Math.hypot(px - a[0] - t * dx, py - a[1] - t * dy); };
const all = [];
for (const m of D.markers) all.push({ id: m.id, name: m.name, w: m.w, cat: m.cat });
for (const k of D.keys) {
  const doors = k.doors || (k.door ? [k.door] : []);
  doors.forEach((d, i) => all.push({ id: 'door-' + k.id + (doors.length > 1 ? '-' + i : ''), name: k.name, w: d.w, cat: 'keyroom' }));
  if (k.find && k.find.w) all.push({ id: 'find-' + k.id, name: k.name, w: k.find.w, cat: 'keyfind' });
}
for (const p of D.pois) all.push({ id: 'poi-' + p.id, name: p.name, w: p.w, cat: 'poi' });
const ids = new Map(); let bad = 0;
for (const m of all) {
  if (!m.w) { console.log('KEINE POSITION', m.id); bad++; continue; }
  if (ids.has(m.id)) { console.log('DOPPELT', m.id); bad++; } ids.set(m.id, m);
  const gx = m.w[0] / 400, gy = m.w[1] / 400;
  const onLand = T.land.some(p => inPoly(gx, gy, p));
  const inWater = T.water.some(p => inPoly(gx, gy, p));
  let inRiver = null;
  for (const r of T.rivers) for (let i = 1; i < r.pts.length; i++) if (segD(gx, gy, r.pts[i - 1], r.pts[i]) * 400 < (r.w || 70) / 2) inRiver = r.name;
  const water = m.cat === 'gas' && /Boot/.test(m.name);
  if ((!onLand || inWater || inRiver) && !water && m.cat !== 'portal' && !ERLAUBT.includes(m.id)) { console.log('WASSER/AUSSEN', m.id, m.name, m.w.join(','), inWater ? 'see' : '', inRiver || ''); bad++; }
}
for (const k of D.keys) if (k.find && k.find.ref && !ids.has(k.find.ref)) { console.log('REF FEHLT', k.id, k.find.ref); bad++; }
for (const r of D.routes) for (const s of r.stations) if (s.ref && !ids.has(s.ref)) { console.log('ROUTE REF FEHLT', r.id, s.ref); bad++; }
for (const m of D.missions) for (const ref of (m.refs || [])) if (!ids.has(ref)) { console.log('MISSION REF FEHLT', m.name, ref); bad++; }
console.log('Marker gesamt', all.length, 'Probleme', bad, 'Schlüssel', D.keys.length);
