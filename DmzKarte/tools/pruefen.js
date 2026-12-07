const fs = require('fs'), path = require('path');
// Aufruf: node tools/pruefen.js  – Punkte im Kartenraster, IDs eindeutig, Verweise gültig. Muss „Probleme 0“ melden.
const base = process.argv[2] || path.join(__dirname, '..', 'web');
global.window = {};
for (const f of ['data.js', 'data-markers.js', 'data-keys.js', 'data-routes.js']) eval(fs.readFileSync(path.join(base, f), 'utf8'));
const D = window.DMZ_DATA;
const all = [];
for (const m of D.markers) all.push({ id: m.id, name: m.name, w: m.w, cat: m.cat });
for (const k of D.keys) {
  const doors = k.doors || (k.door ? [k.door] : []);
  doors.forEach((d, i) => all.push({ id: 'door-' + k.id + (d.id != null ? '-' + d.id : (doors.length > 1 ? '-' + i : '')), name: k.name, w: d.w, cat: 'keyroom' }));
  if (k.find && k.find.w) all.push({ id: 'find-' + k.id, name: k.name, w: k.find.w, cat: 'keyfind' });
}
for (const p of D.pois) all.push({ id: 'poi-' + p.id, name: p.name, w: p.w, cat: 'poi' });
const ids = new Map(); let bad = 0;
for (const m of all) {
  if (!m.w) { console.log('KEINE POSITION', m.id); bad++; continue; }
  if (ids.has(m.id)) { console.log('DOPPELT', m.id); bad++; } ids.set(m.id, m);
  // Hintergrund ist nur die Originalkarte: geprüft wird, ob der Punkt im Kartenraster liegt (A–J, Zeile 0–9).
  const [x, y] = m.w;
  if (!(x >= 0 && x <= 4000 && y >= -400 && y <= 3600)) { console.log('AUSSERHALB', m.id, m.name, m.w.join(',')); bad++; }
}
for (const k of D.keys) if (k.find && k.find.ref && !ids.has(k.find.ref)) { console.log('REF FEHLT', k.id, k.find.ref); bad++; }
for (const r of D.routes) for (const s of r.stations) if (s.ref && !ids.has(s.ref)) { console.log('ROUTE REF FEHLT', r.id, s.ref); bad++; }
for (const m of D.missions) for (const ref of (m.refs || [])) if (!ids.has(ref)) { console.log('MISSION REF FEHLT', m.name, ref); bad++; }
console.log('Marker gesamt', all.length, 'Probleme', bad, 'Schlüssel', D.keys.length);
