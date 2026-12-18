#!/usr/bin/env node
// Liest aus der PrusaSlicer-Installation, was für Franks Drucker wirklich verfügbar ist:
// Düsenvarianten, Druckprofile (Schichthöhen) und Filamentprofile. Nur daraus wird gewählt.
//
// Drucker, Düse und Materiallager kommen bei jedem Aufruf selbst aus Prusa Connect (Anmeldung von PrusaSlicer).
//
//   node profile.mjs                          Überblick: Drucker, Düse, Lager mit Filamentprofilen, Druckprofile
//   node profile.mjs --duese 0.4              Überblick für eine andere Düse (ohne zu merken)
//   node profile.mjs --merke-duese HF0.4      Düse von Hand merken (nur falls Prusa Connect nie erreichbar ist)
//   node profile.mjs --filament asa           Filamentprofile mit „asa“ im Namen
//   node profile.mjs --werte "<Druckprofil>" "<Filament>" [--suche infill]   echte Werte dieser Kombination
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { connectLesen, dueseAus, filamentprofilFuer } from "./lib/connect.mjs";
import { datenordner, druckerModelle, einstellungenErzeugen, jsonLesen, jsonSchreiben, MERKORDNER, profileFuer, version } from "./lib/prusa.mjs";

const args = process.argv.slice(2);
const nach = (name) => (args.includes(name) ? args[args.indexOf(name) + 1] : undefined);
const merkDatei = path.join(MERKORDNER, "drucker.json");
const gemerkt = jsonLesen(merkDatei, {}) || {};
// --werte und --filament brauchen Connect nicht; alles andere gleicht zuerst mit Prusa Connect ab.
const connect = args.includes("--werte") || args.includes("--filament") ? null : await connectLesen();
const connectDrucker = connect?.drucker.find((d) => d.modell === (nach("--modell") || gemerkt.modell || "COREONE")) || connect?.drucker[0];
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
  // Düse aus Prusa Connect übernehmen und merken, damit sie auch ohne Netz gilt.
  const connectDuese = dueseAus(connectDrucker, duesen);
  if (connectDuese && connectDuese !== gemerkt.duese) {
    gemerkt.duese = connectDuese;
    jsonSchreiben(merkDatei, { ...gemerkt, modell: modellId });
  }
  const duese = nach("--duese") || gemerkt.duese;
  console.log(`PRUSASLICER: ${await version()}  ·  DRUCKER: ${modell.name.replace("&&", "&")}`);
  if (connect) {
    const stand = connect.stand ? new Date(connect.stand).toLocaleString("de-DE", { dateStyle: "short", timeStyle: "short" }) : "";
    const quelle = connect.frisch ? `Prusa Connect, eben gelesen` : connect.stand ? `Prusa Connect, Stand vom ${stand}; frisch nicht lesbar: ${connect.grund}` : `Prusa Connect nicht erreichbar: ${connect.grund}`;
    console.log(`CONNECT: ${quelle}`);
    if (connectDrucker) {
      const d = connectDrucker;
      console.log(`  DRUCKER IN CONNECT: ${d.name} (${d.typ || d.modell}) · Düse ${d.duese} mm${d.high_flow ? " High Flow" : ""}, ${d.gehaertet ? "gehärtet (Carbon-/Glasfaser möglich)" : "nicht gehärtet (keine Carbon-/Glasfaser-Sorten)"} · geladen: ${d.geladen || "nichts"} · Zustand: ${d.zustand || "unbekannt"}`);
    }
  }
  console.log(`DÜSEN: ${duesen.join(", ")}  (HF = High Flow)`);
  if (!duese) {
    ende("DÜSE: unbekannt, Prusa Connect hat keine Düse geliefert. Frank bitten, PrusaSlicer einmal zu öffnen und bei Prusa Connect angemeldet zu lassen, dann profile.mjs erneut. Notfalls einmal fragen und --merke-duese <Düse>.");
  }
  const variante = modell.variants.find((v) => v.name === duese);
  if (!variante) ende(`FEHLER: Düse „${duese}“ gibt es nicht. Möglich: ${duesen.join(", ")}`, 1);
  const drucker = variante.printer_profiles[0].name;
  console.log(`DÜSE: ${duese}${nach("--duese") ? "" : connectDuese === duese ? " (aus Prusa Connect)" : " (gemerkt)"}  ·  DRUCKERPROFIL: ${drucker}`);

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
  const lager = connect?.lager || [];
  if (lager.length) {
    console.log(`LAGER (Prusa Connect, ${lager.length} Materialien auf Lager) → Filamentprofil für diese Düse:`);
    for (const l of lager) {
      const profil = filamentprofilFuer(l, filamente);
      console.log(`  ${l.marke} ${l.name} [${l.typ}], ${l.spulen} Spule${l.spulen === 1 ? "" : "n"}, ${l.rest_g} g übrig → ${profil || "kein passendes Profil, mit --filament suchen"}`);
    }
    console.log("MATERIALWAHL: bestes Material für den Zweck bestimmen. Liegt es im LAGER, nehmen. Sonst als Nachkauf empfehlen und das zweitbeste aus dem LAGER drucken (references/druck.md).");
  } else {
    console.log("LAGER: in Prusa Connect ist nichts auf Lager eingetragen oder nicht lesbar. Material nach Zweck wählen und in der Begründung sagen, dass es nachgekauft werden muss.");
  }
  const basis = filamente.filter((f) => /^(Prusament|Generic) /.test(f));
  console.log(`FILAMENTPROFILE Prusament und Generic (${basis.length} von ${filamente.length}):`);
  console.log(`  ${basis.join(" | ")}`);
  console.log("Andere Hersteller: --filament <Text>.  Echte Werte einer Kombination: --werte \"<Druckprofil>\" \"<Filament>\"");
} catch (e) {
  ende(`FEHLER: ${e.message}`, 1);
}
