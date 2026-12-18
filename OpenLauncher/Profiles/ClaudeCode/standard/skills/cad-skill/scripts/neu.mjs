#!/usr/bin/env node
// Legt einen neuen Projektordner an: ~/3D-Druck/<Datum>-<Name>/ mit Modellvorlage und Ordner für Fotos.
//
//   node neu.mjs "Kabelhalter Schreibtisch" [Foto1.jpg Foto2.jpg …]
//   node neu.mjs "Elefant Brillenhalter" ~/Downloads/elefant.stl     (fertige Datei: STL, OBJ, 3MF, STEP, AMF oder ZIP)
//
// Eine fertige Datei landet im Projektordner, modell.mjs meldet sie mit netzDatei an und hat nur ein Maß: die Gesamthöhe.
// Jede fertige Datei läuft einmal durch PrusaSlicer (--export-stl): Das liest alle Formate, wandelt sie in eine saubere
// binäre STL und liefert die echte Größe. Scheitert das, bricht das Skript mit FEHLER ab und hinterlässt keinen Ordner.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { execFileSync } from "node:child_process";
import { kurzname, SKILL } from "./lib/projekt.mjs";
import { cli, PROJEKTE } from "./lib/prusa.mjs";

const NETZ = /\.(stl|obj|3mf|step|stp|amf)$/i;
const ZIP = /\.zip$/i;
const BILD = /\.(jpe?g|png|heic|heif|webp|gif|bmp|tiff?)$/i;

function abbruch(text, ordner = null) {
  console.log(`FEHLER: ${text}`);
  if (ordner) fs.rmSync(ordner, { recursive: true, force: true });
  process.exit(1);
}

// „~“ selbst auflösen: In Anführungszeichen macht das die Shell nicht.
const heim = (p) => p.replace(/^~(?=$|[\\/])/, os.homedir());
const [name, ...roh] = process.argv.slice(2);
if (!name) abbruch('Bitte einen Namen angeben, zum Beispiel: node neu.mjs "Kabelhalter"');
const dateien = roh.map(heim);

for (const d of dateien) {
  if (!fs.existsSync(d)) abbruch(`Datei nicht gefunden: ${d}`);
  if (!NETZ.test(d) && !ZIP.test(d) && !BILD.test(d)) abbruch(`Unbekanntes Format: ${path.basename(d)}. Erlaubt sind Fotos (JPG, PNG, HEIC, WebP) und 3D-Dateien (STL, OBJ, 3MF, STEP, AMF, ZIP).`);
}

// ZIP (etwa „Alle Dateien“ von Printables): auspacken, dann wie eine einzelne Datei; 3MF zuerst, dann STL, OBJ, STEP, AMF.
const ausgepackt = [];
const zipOrdner = [];
process.on("exit", () => zipOrdner.forEach((o) => fs.rmSync(o, { recursive: true, force: true })));
for (const d of dateien.filter((x) => ZIP.test(x))) {
  const ziel = fs.mkdtempSync(path.join(os.tmpdir(), "cad-zip-"));
  zipOrdner.push(ziel);
  try {
    // bsdtar kann ZIP: am Mac /usr/bin/tar, unter Windows ausdrücklich System32 (in Git Bash stünde sonst GNU tar vorn, das kein ZIP kann).
    const tar = process.platform === "win32" ? path.join(process.env.SystemRoot || "C:\\Windows", "System32", "tar.exe") : "tar";
    execFileSync(tar, ["-xf", d, "-C", ziel]);
  } catch (e) {
    abbruch(`ZIP nicht ausgepackt (${d}): ${e.message}`);
  }
  const alle = [];
  const lauf = (o) => fs.readdirSync(o, { withFileTypes: true }).forEach((e) => {
    const p = path.join(o, e.name);
    if (e.isDirectory() && e.name !== "__MACOSX") lauf(p); else if (e.isFile() && NETZ.test(e.name)) alle.push(p);
  });
  lauf(ziel);
  const rang = (p) => ["3mf", "stl", "obj", "step", "stp", "amf"].indexOf(path.extname(p).slice(1).toLowerCase());
  alle.sort((a, b) => rang(a) - rang(b) || a.localeCompare(b));
  if (!alle.length) abbruch(`In ${path.basename(d)} liegt keine 3D-Datei (STL, OBJ, 3MF, STEP, AMF).`);
  if (alle.length > 1) console.log(`HINWEIS: ${path.basename(d)} enthält ${alle.length} 3D-Dateien: ${alle.map((p) => path.basename(p)).join(", ")}. Übernommen wird ${path.basename(alle[0])}; frag Frank, falls er ein anderes Teil meint.`);
  ausgepackt.push(...alle);
}
const netze = [...dateien.filter((d) => NETZ.test(d)), ...ausgepackt];
const fotos = dateien.filter((d) => BILD.test(d));
if (netze.length > 1) console.log(`HINWEIS: Nur die erste fertige Datei wird übernommen (${path.basename(netze[0])}).`);

const heute = new Date();
const datum = `${heute.getFullYear()}-${String(heute.getMonth() + 1).padStart(2, "0")}-${String(heute.getDate()).padStart(2, "0")}`;
let ordner = path.join(PROJEKTE, `${datum}-${kurzname(name)}`);
for (let i = 2; fs.existsSync(ordner); i++) ordner = path.join(PROJEKTE, `${datum}-${kurzname(name)}-${i}`);
fs.mkdirSync(path.join(ordner, "fotos"), { recursive: true });

let netz = null;
if (netze.length) {
  const quelle = netze[0];
  netz = `${kurzname(path.basename(quelle).replace(/\.[^.]+$/, "")) || "figur"}.stl`;
  const ziel = path.join(ordner, netz);
  // Mehrere Objekte (3MF mit mehreren Teilen oder Platten) werden beim Export zu einem Netz vereint: vorher zählen.
  let objekte = 1;
  try {
    const { stdout } = await cli(["--info", quelle]);
    objekte = Math.max(1, (stdout.match(/^\[.+\]\s*$/gm) || []).length);
  } catch (e) {
    abbruch(`PrusaSlicer kann ${path.basename(quelle)} nicht lesen: ${e.message}`, ordner);
  }
  try {
    await cli(["--export-stl", "--output", ziel, quelle]);
  } catch (e) {
    abbruch(`Fertige Datei nicht übernommen (${path.basename(quelle)}): ${e.message}`, ordner);
  }
  let info = "";
  try {
    info = (await cli(["--info", ziel])).stdout;
  } catch (e) {
    abbruch(`Größe nicht lesbar (${netz}): ${e.message}`, ordner);
  }
  const mass = (a) => Number(new RegExp(`size_${a} = ([\\d.]+)`).exec(info)?.[1]);
  const [x, y, z] = ["x", "y", "z"].map(mass);
  if (![x, y, z].every((v) => v > 0)) abbruch(`PrusaSlicer nennt keine Größe für ${netz}.`, ordner);
  const hoehe = Math.round(z * 10) / 10;
  const modell = `// Fertige Datei als Netz. Frank stellt nur die Gesamthöhe ein, das Netz wird gleichmäßig skaliert.
// Originalgröße der Datei: X ${x.toFixed(1)} × Y ${y.toFixed(1)} × Z ${z.toFixed(1)} mm.
export const name = ${JSON.stringify(name)};
export const netzDatei = ${JSON.stringify(netz)};
export const masse = [{ id: "A", name: "Gesamthöhe", wert: ${hoehe}, hinweis: "Originalgröße der Datei: ${hoehe} mm" }];
export function bauen(H, m) {
  // Steht das Netz falsch herum (oft Y nach oben), vor skaliereAuf ein .drehe([90, 0, 0]) einfügen UND bei A
  // wert und hinweis auf die Ausdehnung setzen, die danach nach oben zeigt (bei [90, 0, 0] die Y-Größe oben),
  // sonst wird die Figur auf die alte Höhe skaliert.
  return H.datei().skaliereAuf({ z: m.A }).stelleAuf();
}
export function linien(m, g) {
  return [{ id: "A", von: [g.max[0], 0, 0], nach: [g.max[0], 0, m.A], versatz: [8, 0, 0] }];
}
`;
  fs.writeFileSync(path.join(ordner, "modell.mjs"), modell);
  const dreiecke = /number_of_facets = (\d+)/.exec(info)?.[1];
  const dicht = /manifold = (\w+)/.exec(info)?.[1];
  console.log(`NETZ: ${netz}  ·  X ${x.toFixed(1)} × Y ${y.toFixed(1)} × Z ${z.toFixed(1)} mm  ·  ${dreiecke ?? "?"} Dreiecke  ·  geschlossen: ${dicht ?? "?"}`);
  if (objekte > 1) console.log(`HINWEIS: ${path.basename(quelle)} enthält ${objekte} Objekte; sie sind jetzt EIN Netz und werden gemeinsam skaliert. Farben und Mehrfarbdruck gehen verloren. Passt das nicht (Teile auf mehreren Platten), Frank fragen, welches Teil er will.`);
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
