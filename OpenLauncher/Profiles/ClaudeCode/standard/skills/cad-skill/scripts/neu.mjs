#!/usr/bin/env node
// Legt einen neuen Projektordner an: ~/3D-Druck/<Datum>-<Name>/ mit Modellvorlage und Ordner für Fotos.
//
//   node neu.mjs "Kabelhalter Schreibtisch" [Foto1.jpg Foto2.jpg …]
//   node neu.mjs "Elefant Brillenhalter" ~/Downloads/elefant.stl     (fertige Datei: STL, OBJ oder 3MF)
//
// Eine fertige Datei landet im Projektordner, modell.mjs meldet sie mit netzDatei an und hat nur ein Maß: die Gesamthöhe.
import fs from "node:fs";
import path from "node:path";
import { kurzname, SKILL } from "./lib/projekt.mjs";
import { cli, PROJEKTE } from "./lib/prusa.mjs";

const [name, ...dateien] = process.argv.slice(2);
if (!name) {
  console.log('FEHLER: Bitte einen Namen angeben, zum Beispiel: node neu.mjs "Kabelhalter"');
  process.exit(1);
}
const heute = new Date();
const datum = `${heute.getFullYear()}-${String(heute.getMonth() + 1).padStart(2, "0")}-${String(heute.getDate()).padStart(2, "0")}`;
let ordner = path.join(PROJEKTE, `${datum}-${kurzname(name)}`);
for (let i = 2; fs.existsSync(ordner); i++) ordner = path.join(PROJEKTE, `${datum}-${kurzname(name)}-${i}`);
fs.mkdirSync(path.join(ordner, "fotos"), { recursive: true });

const netze = dateien.filter((d) => /\.(stl|obj|3mf)$/i.test(d));
const fotos = dateien.filter((d) => !netze.includes(d));

// Fertige Datei übernehmen: STL und OBJ direkt, 3MF über PrusaSlicer als STL.
let netz = null;
if (netze.length > 1) console.log(`HINWEIS: Nur die erste fertige Datei wird übernommen (${path.basename(netze[0])}).`);
if (netze.length) {
  const quelle = netze[0];
  const basis = kurzname(path.basename(quelle).replace(/\.[^.]+$/, "")) || "figur";
  try {
    if (/\.3mf$/i.test(quelle)) {
      netz = `${basis}.stl`;
      await cli(["--export-stl", "--output", path.join(ordner, netz), quelle]);
    } else {
      netz = `${basis}${path.extname(quelle).toLowerCase()}`;
      fs.copyFileSync(quelle, path.join(ordner, netz));
    }
  } catch (e) {
    console.log(`FEHLER: Fertige Datei nicht übernommen (${quelle}): ${e.message}`);
    netz = null;
  }
}

if (netz) {
  // Größe aus PrusaSlicer, damit die Gesamthöhe als Startwert stimmt.
  let hoehe = 100;
  let zeilen = "";
  try {
    const { stdout } = await cli(["--info", path.join(ordner, netz)]);
    zeilen = stdout;
    const z = /size_z = ([\d.]+)/.exec(stdout);
    if (z) hoehe = Math.round(Number(z[1]) * 10) / 10;
  } catch (e) {
    console.log(`HINWEIS: Größe nicht lesbar (${e.message}); Gesamthöhe steht auf ${hoehe} mm.`);
  }
  const modell = `// Fertige Datei als Netz. Frank stellt nur die Gesamthöhe ein, das Netz wird gleichmäßig skaliert.
export const name = ${JSON.stringify(name)};
export const netzDatei = ${JSON.stringify(netz)};
export const masse = [{ id: "A", name: "Gesamthöhe", wert: ${hoehe}, hinweis: "Originalgröße der Datei: ${hoehe} mm" }];
export function bauen(H, m) {
  // Steht das Netz falsch herum (oft Y nach oben), vor skaliereAuf ein .drehe([90, 0, 0]) einfügen.
  return H.datei().skaliereAuf({ z: m.A }).stelleAuf();
}
export function linien(m, g) {
  return [{ id: "A", von: [g.max[0], 0, 0], nach: [g.max[0], 0, m.A], versatz: [8, 0, 0] }];
}
`;
  fs.writeFileSync(path.join(ordner, "modell.mjs"), modell);
  const groesse = ["x", "y", "z"].map((a) => {
    const t = new RegExp(`size_${a} = ([\\d.]+)`).exec(zeilen);
    return t ? Number(t[1]).toFixed(1) : "?";
  }).join(" × ");
  const dreiecke = /number_of_facets = (\d+)/.exec(zeilen)?.[1];
  const dicht = /manifold = (\w+)/.exec(zeilen)?.[1];
  console.log(`NETZ: ${netz}  ·  ${groesse} mm  ·  ${dreiecke ?? "?"} Dreiecke  ·  geschlossen: ${dicht ?? "?"}`);
} else {
  const vorlage = fs.readFileSync(path.join(SKILL, "vorlage", "modell.mjs"), "utf8");
  fs.writeFileSync(path.join(ordner, "modell.mjs"), vorlage.replace('export const name = "Befestigungsplatte";', `export const name = ${JSON.stringify(name)};`));
}

let kopiert = 0;
for (const foto of fotos) {
  try {
    fs.copyFileSync(foto, path.join(ordner, "fotos", path.basename(foto)));
    kopiert++;
  } catch (e) {
    console.log(`HINWEIS: Foto nicht kopiert (${foto}): ${e.message}`);
  }
}
console.log(`PROJEKT: ${ordner}`);
console.log(netz ? `  modell.mjs  fertig für die Datei ${netz} (nur Gesamthöhe A), Lage in vorschau.png prüfen` : `  modell.mjs  Vorlage, jetzt durch das echte Modell ersetzen`);
console.log(`  fotos/      ${kopiert} Foto(s) kopiert`);
console.log("  auftrag.json fehlt noch: Drucker, Druckprofil, Material und Einstellungen eintragen");
