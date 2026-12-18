#!/usr/bin/env node
// Legt einen neuen Projektordner an: ~/3D-Druck/<Datum>-<Name>/ mit Modellvorlage und Ordner für Fotos.
//
//   node neu.mjs "Kabelhalter Schreibtisch" [Foto1.jpg Foto2.jpg …]
import fs from "node:fs";
import path from "node:path";
import { kurzname, SKILL } from "./lib/projekt.mjs";
import { PROJEKTE } from "./lib/prusa.mjs";

const [name, ...fotos] = process.argv.slice(2);
if (!name) {
  console.log('FEHLER: Bitte einen Namen angeben, zum Beispiel: node neu.mjs "Kabelhalter"');
  process.exit(1);
}
const heute = new Date();
const datum = `${heute.getFullYear()}-${String(heute.getMonth() + 1).padStart(2, "0")}-${String(heute.getDate()).padStart(2, "0")}`;
let ordner = path.join(PROJEKTE, `${datum}-${kurzname(name)}`);
for (let i = 2; fs.existsSync(ordner); i++) ordner = path.join(PROJEKTE, `${datum}-${kurzname(name)}-${i}`);
fs.mkdirSync(path.join(ordner, "fotos"), { recursive: true });
const vorlage = fs.readFileSync(path.join(SKILL, "vorlage", "modell.mjs"), "utf8");
fs.writeFileSync(path.join(ordner, "modell.mjs"), vorlage.replace('export const name = "Befestigungsplatte";', `export const name = ${JSON.stringify(name)};`));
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
console.log(`  modell.mjs  Vorlage, jetzt durch das echte Modell ersetzen`);
console.log(`  fotos/      ${kopiert} Foto(s) kopiert`);
console.log("  auftrag.json fehlt noch: Drucker, Druckprofil, Material und Einstellungen eintragen");
