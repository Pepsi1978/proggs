#!/usr/bin/env node
// Druckeinstellungen lesen, erklären und setzen. Alles stammt aus der installierten PrusaSlicer-Fassung.
//
//   node einstellungen.mjs <Projekt>                       wirksame Werte, die vom Druckprofil abweichen, und woher sie kommen
//   node einstellungen.mjs <Projekt> --suche support       wirksame Werte mit „support“ im Namen oder in der Beschreibung
//   node einstellungen.mjs <Projekt> --setze support_material=1 brim_width=5     prüfen und in auftrag.json eintragen
//   node einstellungen.mjs <Projekt> --zurueck brim_width  eigenen Wert entfernen, das Profil gilt wieder
//   node einstellungen.mjs --suche stringing               ohne Projekt: Einstellungen suchen
//   node einstellungen.mjs --erklaere seam_position        Beschreibung und erlaubte Werte
import path from "node:path";
import { kunde } from "./lib/kunde.mjs";
import { auftragLesen, projektOrdner } from "./lib/projekt.mjs";
import { einstellungenErzeugen, jsonSchreiben } from "./lib/prusa.mjs";

const args = process.argv.slice(2);
const nach = (name) => {
  const i = args.indexOf(name);
  if (i < 0) return null;
  const rest = args.slice(i + 1);
  const ende = rest.findIndex((a) => a.startsWith("--"));
  return ende < 0 ? rest : rest.slice(0, ende);
};
const kurz = (t, n) => (t.length > n ? `${t.slice(0, n - 1)}…` : t);

try {
  const k = await kunde();
  const erklaere = nach("--erklaere"), suche = nach("--suche"), setze = nach("--setze"), zurueck = nach("--zurueck");
  if (erklaere) {
    for (const n of erklaere) console.log(k[n] ? `${n} [${k[n].gruppe}]: ${k[n].text}` : `${n}: gibt es in dieser PrusaSlicer-Fassung nicht. Suchen mit --suche <Wort>.`);
    process.exit(0);
  }
  const ordner = args[0] && !args[0].startsWith("--") ? projektOrdner(args[0]) : null;
  if (!ordner && (setze || zurueck || !suche)) throw new Error("Bitte den Projektordner angeben (oder ohne Projekt: --suche <Wort>, --erklaere <Schlüssel>).");
  const passt = (n) => suche.every((w) => `${n} ${k[n]?.text || ""}`.toLowerCase().includes(w.toLowerCase()));
  if (!ordner) {
    const treffer = Object.keys(k).filter(passt);
    console.log(`EINSTELLUNGEN mit „${suche.join(" ")}“ (${treffer.length}), englische Suchwörter finden mehr:`);
    for (const n of treffer.slice(0, 40)) console.log(`  ${n} [${k[n].gruppe}]: ${kurz(k[n].text, 160)}`);
    process.exit(0);
  }
  let auftrag = auftragLesen(ordner);
  if (setze || zurueck) {
    const werte = {};
    for (const paar of setze || []) {
      const m = /^([\w]+)=(.*)$/s.exec(paar);
      if (!m) throw new Error(`„${paar}“ verstehe ich nicht. Schreibweise: schluessel=wert`);
      werte[m[1]] = /^-?\d+(\.\d+)?$/.test(m[2]) ? Number(m[2]) : m[2];
    }
    const geaendert = (a) => {
      const e = { ...a.einstellungen, ...werte };
      for (const n of zurueck || []) delete e[n];
      return { ...a, einstellungen: e };
    };
    await einstellungenErzeugen(geaendert(auftrag)); // wirft bei unbekanntem Schlüssel oder falschem Wert, dann bleibt auftrag.json unberührt
    // Zwischen Lesen und Schreiben kann Frank auf der Seite etwas geändert haben (Stützen, Rand, Wand): nur die genannten Schlüssel ersetzen.
    auftrag = geaendert(auftragLesen(ordner));
    jsonSchreiben(path.join(ordner, "auftrag.json"), auftrag);
    console.log(`GESETZT in auftrag.json: ${[...(setze || []), ...(zurueck || []).map((n) => `${n} (Profilwert)`)].join(", ")}`);
  }
  const [profil, wirksam] = await Promise.all([einstellungenErzeugen({ ...auftrag, einstellungen: {} }, { roh: true }), einstellungenErzeugen(auftrag)]);
  const eigene = new Set(Object.keys(auftrag.einstellungen || {}));
  const woher = (n) => (eigene.has(n) ? "auftrag.json" : ["perimeters", "top_solid_min_thickness", "bottom_solid_min_thickness"].includes(n) ? "Außenwand" : "Druckregel");
  console.log(`PROFIL: ${auftrag.druckprofil} + ${auftrag.material}`);
  const zeigen = [...wirksam.werte.keys()].filter((n) => (suche ? passt(n) && !/gcode$/.test(n) : profil.werte.get(n) !== wirksam.werte.get(n) || eigene.has(n)));
  console.log(suche ? `WERTE mit „${suche.join(" ")}“ (${zeigen.length}):` : `ABWEICHUNGEN vom Profil (${zeigen.length}):`);
  for (const n of zeigen) {
    const alt = profil.werte.get(n), neu = wirksam.werte.get(n);
    const gewollt = wirksam.ueberschrieben.find((t) => t.startsWith(`${n} `));
    if (gewollt) console.log(`  ${n} = ${kurz(neu, 80)}  (die feste Druckregel geht vor: ${gewollt.slice(n.length + 1)})`);
    else console.log(`  ${n} = ${kurz(neu, 80)}${alt !== neu ? `  (Profil: ${kurz(alt, 40)}, gesetzt durch: ${woher(n)})` : ""}`);
  }
} catch (e) {
  console.log(`FEHLER: ${e.message}`);
  process.exit(1);
}
