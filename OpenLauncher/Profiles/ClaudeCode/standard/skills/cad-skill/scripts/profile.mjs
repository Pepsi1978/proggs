#!/usr/bin/env node
// Liest aus der PrusaSlicer-Installation, was für Franks Drucker wirklich verfügbar ist:
// Düsenvarianten, Druckprofile (Schichthöhen) und Filamentprofile. Nur daraus wird gewählt.
//
//   node profile.mjs                          Überblick für die gemerkte Düse
//   node profile.mjs --duese 0.4              Überblick für eine andere Düse (ohne zu merken)
//   node profile.mjs --merke-duese HF0.4      Düse merken (einmal bei Frank erfragen)
//   node profile.mjs --merke-vorrat "Prusament PETG, Prusament PLA"   vorhandenes Filament merken
//   node profile.mjs --filament asa           Filamentprofile mit „asa“ im Namen
//   node profile.mjs --werte "<Druckprofil>" "<Filament>" [--suche infill]   echte Werte dieser Kombination
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { datenordner, druckerModelle, einstellungenErzeugen, jsonLesen, jsonSchreiben, MERKORDNER, profileFuer, version } from "./lib/prusa.mjs";

const args = process.argv.slice(2);
const nach = (name) => (args.includes(name) ? args[args.indexOf(name) + 1] : undefined);
const merkDatei = path.join(MERKORDNER, "drucker.json");
const gemerkt = jsonLesen(merkDatei, {}) || {};
const modellId = nach("--modell") || gemerkt.modell || "COREONE";

function ende(text, code = 0) {
  console.log(text);
  process.exit(code);
}

try {
  let modelle = [];
  try {
    modelle = await druckerModelle();
  } catch {
    modelle = [];
  }
  const modell = modelle.find((m) => m.id === modellId);
  if (!modell) {
    ende(
      `FEHLER: Der Drucker ${modellId} ist in PrusaSlicer nicht eingerichtet (eingerichtet: ${modelle.map((m) => m.id).join(", ") || "keiner"}).\nBitte zuerst ausführen: node einrichten.mjs`,
      1,
    );
  }
  const duesen = modell.variants.map((v) => v.name);

  if (args.includes("--merke-duese")) {
    const d = nach("--merke-duese");
    if (!duesen.includes(d)) ende(`FEHLER: Düse „${d}“ gibt es nicht. Möglich: ${duesen.join(", ")}`, 1);
    jsonSchreiben(merkDatei, { ...gemerkt, modell: modellId, duese: d });
    ende(`GEMERKT: Düse ${d} für ${modell.name.replace("&&", "&")}.`);
  }
  if (args.includes("--merke-vorrat")) {
    const liste = String(nach("--merke-vorrat") || "").split(",").map((s) => s.trim()).filter(Boolean);
    jsonSchreiben(merkDatei, { ...gemerkt, modell: modellId, vorrat: liste });
    ende(`GEMERKT: Filament im Vorrat: ${liste.join(", ") || "nichts"}.`);
  }

  const duese = nach("--duese") || gemerkt.duese;
  console.log(`PRUSASLICER: ${await version()}  ·  DRUCKER: ${modell.name.replace("&&", "&")}`);
  console.log(`DÜSEN: ${duesen.join(", ")}  (HF = High Flow)`);
  if (!duese) {
    ende("DÜSE: noch nicht gemerkt. Frank einmal fragen, welche Düse eingebaut ist, dann: node profile.mjs --merke-duese <Düse>");
  }
  const variante = modell.variants.find((v) => v.name === duese);
  if (!variante) ende(`FEHLER: Düse „${duese}“ gibt es nicht. Möglich: ${duesen.join(", ")}`, 1);
  const drucker = variante.printer_profiles[0].name;
  console.log(`DÜSE: ${duese}${nach("--duese") ? "" : " (gemerkt)"}  ·  DRUCKERPROFIL: ${drucker}`);

  if (args.includes("--werte")) {
    const i = args.indexOf("--werte");
    const druckprofil = args[i + 1], material = args[i + 2];
    const cfg = await einstellungenErzeugen({ drucker, druckprofil, material });
    const suche = (nach("--suche") || "").toLowerCase();
    const wichtig = ["layer_height", "first_layer_height", "perimeters", "fill_density", "fill_pattern", "top_solid_layers", "bottom_solid_layers", "support_material", "support_material_auto", "support_material_threshold", "brim_width", "seam_position", "ironing", "elefant_foot_compensation", "xy_size_compensation", "external_perimeter_speed", "perimeter_speed", "temperature", "first_layer_temperature", "bed_temperature", "chamber_temperature", "filament_type", "filament_max_volumetric_speed", "nozzle_diameter"];
    console.log(`WERTE: ${druckprofil} + ${material}`);
    for (const [k, v] of cfg.werte) {
      if (suche ? k.includes(suche) : wichtig.includes(k)) console.log(`  ${k} = ${v.length > 100 ? `${v.slice(0, 100)} …` : v}`);
    }
    if (!suche) console.log("Weitere Schlüssel finden: --suche <Teil des Namens>, zum Beispiel --suche support oder --suche speed");
    process.exit(0);
  }

  // Profile dieser Düse, zwischengespeichert bis sich die Profile der Installation ändern.
  let stempel = "";
  try {
    const s = fs.statSync(path.join(datenordner(), "vendor", "PrusaResearch.ini"));
    stempel = `${s.mtimeMs}-${s.size}`;
  } catch {}
  const kennung = crypto.createHash("sha1").update(`${datenordner()}|${drucker}|${stempel}`).digest("hex").slice(0, 16);
  const zwischen = path.join(MERKORDNER, "cache", `${kennung}.json`);
  let profile = jsonLesen(zwischen);
  if (!profile) {
    profile = await profileFuer(drucker);
    jsonSchreiben(zwischen, profile);
  }

  const filamente = [...new Set(profile.flatMap((p) => p.filament_profiles || []))].sort();
  const suchtext = nach("--filament");
  if (suchtext) {
    const treffer = filamente.filter((f) => f.toLowerCase().includes(suchtext.toLowerCase()));
    console.log(`FILAMENTE mit „${suchtext}“ (${treffer.length}):`);
    for (const f of treffer) console.log(`  ${f}`);
    process.exit(0);
  }

  console.log(`DRUCKPROFILE (${profile.length}), Schichthöhe steht vorn:`);
  for (const p of profile) console.log(`  ${p.name}`);
  const vorrat = Array.isArray(gemerkt.vorrat) ? gemerkt.vorrat : [];
  if (vorrat.length) {
    console.log("FILAMENT IM VORRAT (gemerkt):");
    for (const v of vorrat) {
      const treffer = filamente.filter((f) => f.toLowerCase().includes(v.toLowerCase()));
      console.log(`  ${v}: ${treffer.length ? treffer.join(" | ") : "kein passendes Profil gefunden"}`);
    }
  } else {
    console.log("FILAMENT IM VORRAT: noch nicht gemerkt. Frank fragen, was da ist, dann: node profile.mjs --merke-vorrat \"…\"");
  }
  const basis = filamente.filter((f) => /^(Prusament|Generic) /.test(f));
  console.log(`FILAMENTPROFILE Prusament und Generic (${basis.length} von ${filamente.length}):`);
  console.log(`  ${basis.join(" | ")}`);
  console.log("Andere Hersteller: --filament <Text>.  Echte Werte einer Kombination: --werte \"<Druckprofil>\" \"<Filament>\"");
} catch (e) {
  ende(`FEHLER: ${e.message}`, 1);
}
