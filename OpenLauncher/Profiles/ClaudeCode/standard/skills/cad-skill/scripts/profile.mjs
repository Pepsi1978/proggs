#!/usr/bin/env node
// Liest aus der PrusaSlicer-Installation, was für Franks Drucker wirklich verfügbar ist:
// Düsenvarianten, Druckprofile (Schichthöhen) und Filamentprofile. Nur daraus wird gewählt.
//
// Drucker, Düse und Materiallager kommen bei jedem Aufruf selbst aus Prusa Connect (Anmeldung von PrusaSlicer).
//
//   node profile.mjs                          Überblick: Drucker, Düse, Lager mit Filamentprofilen, Druckprofile
//   node profile.mjs --duese 0.4              Überblick für eine andere Düse (ohne zu merken)
//   node profile.mjs --merke-duese HF0.4      Düse von Hand merken (nur falls Prusa Connect nicht lesbar ist)
//   node profile.mjs --merke-vorrat "Prusament PETG, Prusament PLA"   Vorrat von Hand merken (nur ohne lesbares Lager)
//   node profile.mjs --filament asa           Filamentprofile mit „asa“ im Namen
//   node profile.mjs --werte "<Druckprofil>" "<Filament>" [--suche infill]   echte Werte dieser Kombination
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { connectLesen, dueseAus, filamentprofilFuer, nichtDruckbar } from "./lib/connect.mjs";
import { datenordner, druckerModelle, einstellungenErzeugen, jsonLesen, jsonSchreiben, MERKORDNER, profileFuer, version, WAND_VARIANTEN, wandVorgaben } from "./lib/prusa.mjs";

const args = process.argv.slice(2);
const nach = (name) => (args.includes(name) ? args[args.indexOf(name) + 1] : undefined);
const merkDatei = path.join(MERKORDNER, "drucker.json");
const gemerkt = jsonLesen(merkDatei, {}) || {};
// --werte und --filament brauchen Connect nicht; alles andere gleicht zuerst mit Prusa Connect ab.
const connect = args.includes("--werte") || args.includes("--filament") ? null : await connectLesen();
const modellId = nach("--modell") || gemerkt.modell || "COREONE";
// Drucker dieses Modells; auf einen anderen nur ausweichen, wenn das Konto genau einen Drucker hat.
const connectDruckerListe = connect?.drucker ?? [];
const connectDrucker =
  connectDruckerListe.find((d) => String(d.modell || "").toUpperCase() === modellId.toUpperCase()) ||
  (connectDruckerListe.length === 1 ? connectDruckerListe[0] : null);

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
    jsonSchreiben(merkDatei, { ...gemerkt, modell: modellId, duese: d, duese_von_hand: Date.now() });
    ende(`GEMERKT: Düse ${d} für ${modell.name.replace("&&", "&")}.`);
  }
  if (args.includes("--merke-vorrat")) {
    const liste = String(nach("--merke-vorrat") || "").split(",").map((s) => s.trim()).filter(Boolean);
    jsonSchreiben(merkDatei, { ...gemerkt, vorrat: liste });
    ende(`GEMERKT: Filament im Vorrat: ${liste.join(", ") || "nichts"}.`);
  }
  // Düse nur aus frisch gelesenen Connect-Daten übernehmen und merken, damit sie auch ohne Netz gilt.
  // Ein alter Stand überschreibt nie eine von Hand gemerkte Düse.
  const connectDuese = connect?.frisch ? dueseAus(connectDrucker, duesen) : null;
  if (connectDuese && connectDuese !== gemerkt.duese) {
    gemerkt.duese = connectDuese;
    delete gemerkt.duese_von_hand;
    jsonSchreiben(merkDatei, gemerkt);
  }
  const duese = nach("--duese") || gemerkt.duese;
  console.log(`PRUSASLICER: ${await version()}  ·  DRUCKER: ${modell.name.replace("&&", "&")}`);
  const wandMm = wandVorgaben();
  console.log(`WANDDICKE: ${WAND_VARIANTEN.map((v) => `${v.name} ${String(wandMm[v.id]).replace(".", ",")} mm`).join(" · ")}  (für die Frage „Wie dick soll die Außenwand werden?“)`);
  if (connect) {
    const stand = connect.stand ? new Date(connect.stand).toLocaleString("de-DE", { dateStyle: "short", timeStyle: "short" }) : "";
    const quelle = connect.frisch ? `Prusa Connect, eben gelesen` : connect.stand ? `Prusa Connect, Stand vom ${stand}; frisch nicht lesbar: ${connect.grund}` : `Prusa Connect nicht erreichbar: ${connect.grund}`;
    console.log(`CONNECT: ${quelle}`);
    if (connectDrucker) {
      const d = connectDrucker;
      const fluss = d.high_flow === true ? " High Flow" : d.high_flow === false ? "" : " (High Flow unbekannt)";
      const haerte = d.gehaertet === true ? "gehärtet (Carbon-/Glasfaser möglich)" : d.gehaertet === false ? "nicht gehärtet (keine Carbon-/Glasfaser-Sorten)" : "Härtung unbekannt (Faser-Sorten meiden)";
      console.log(`  DRUCKER IN CONNECT: ${d.name} (${d.typ || d.modell}) · Düse ${d.duese ?? "unbekannt"} mm${fluss}, ${haerte} · geladen: ${d.geladen || "nichts"} · Zustand: ${d.zustand || "unbekannt"}`);
    } else if (connectDruckerListe.length > 1) {
      console.log(`  DRUCKER IN CONNECT: keiner vom Modell ${modellId} (im Konto: ${connectDruckerListe.map((d) => `${d.name} [${d.modell}]`).join(", ")})`);
    }
  }
  console.log(`DÜSEN: ${duesen.join(", ")}  (HF = High Flow)`);
  if (!duese) {
    ende(
      process.platform === "darwin" || process.platform === "win32"
        ? `DÜSE: unbekannt, Prusa Connect hat keine eindeutige Düse geliefert (${connect?.grund || "Angabe fehlt"}). Ausnahme von „nie fragen“: Frank einmal fragen, welche Düse eingebaut ist, dann --merke-duese <Düse>. Dauerhaft hilft: PrusaSlicer auf diesem Rechner öffnen und bei Prusa Connect angemeldet lassen.`
        : "DÜSE: unbekannt. Der CAD-Skill druckt nur vom Mac und von Windows-Rechnern, nicht vom Hostinger-Server.",
    );
  }
  const variante = modell.variants.find((v) => v.name === duese);
  if (!variante) ende(`FEHLER: Düse „${duese}“ gibt es nicht. Möglich: ${duesen.join(", ")}`, 1);
  const drucker = variante.printer_profiles[0].name;
  console.log(`DÜSE: ${duese}${nach("--duese") ? "" : connectDuese === duese ? " (aus Prusa Connect)" : gemerkt.duese_von_hand ? " (von Hand gemerkt)" : " (gemerkt)"}  ·  DRUCKERPROFIL: ${drucker}`);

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
  const lagerBekannt = Boolean(connect?.stand) && connect?.lager_gelesen !== false;
  const vorrat = Array.isArray(gemerkt.vorrat) ? gemerkt.vorrat : [];
  if (lager.length) {
    console.log(`LAGER (Prusa Connect, ${lager.length} Materialien auf Lager) → Filamentprofil für diese Düse:`);
    for (const l of lager) {
      const profil = filamentprofilFuer(l, filamente);
      const sperre = nichtDruckbar(l, connectDrucker);
      const groesste = l.groesste_spule_g != null && l.spulen > 1 ? `, größte Spule ${l.groesste_spule_g} g` : "";
      const temp = l.eigenschaften?.minPrintTemperature ? `, ${l.eigenschaften.minPrintTemperature}–${l.eigenschaften.maxPrintTemperature} °C` : "";
      console.log(`  ${l.marke} ${l.name} [${l.typ}], ${l.spulen} Spule${l.spulen === 1 ? "" : "n"}, ${l.rest_g} g übrig${groesste}${temp} → ${sperre ? `NICHT DRUCKBAR: ${sperre}` : profil || "kein passendes Profil, mit --filament suchen"}`);
    }
  } else if (lagerBekannt) {
    console.log("LAGER: in Prusa Connect ist nichts auf Lager eingetragen. Nur das eingelegte Filament ist sicher da; Nachkauf nur empfehlen, wenn auch das eingelegte nicht taugt.");
  } else if (vorrat.length) {
    console.log(`LAGER: aus Prusa Connect nicht lesbar (${connect?.grund || "unbekannt"}). Von Hand gemerkter Vorrat:`);
    for (const v of vorrat) {
      const treffer = filamente.filter((f) => f.toLowerCase().includes(v.toLowerCase()));
      console.log(`  ${v}: ${treffer.length ? treffer.join(" | ") : "kein passendes Profil gefunden"}`);
    }
  } else {
    console.log(`LAGER: unbekannt, Prusa Connect nicht lesbar (${connect?.grund || "unbekannt"}). Die Frage „Welches Filament?“ fragt dann zugleich nach dem Vorrat (Freitext); die Antwort mit --merke-vorrat "…" merken. Nie ein Material nur deshalb zum Nachkauf empfehlen.`);
  }
  // Eingelegtes Filament: Connect kennt nur den Typ (etwa „PETG“), nicht Marke, Farbe oder Spule.
  // Profil und Sperre deshalb nur aus dem Typ, nie von einer zufälligen Lagerspule gleichen Typs.
  const ALIAS = { FLEX: "TPU", TPU: "TPU" };
  const grundtyp = (t) => {
    const w = String(t || "").trim().toUpperCase().split(/[\s_-]+/)[0] || "";
    return ALIAS[w] || w;
  };
  const geladen = String(connectDrucker?.geladen || "").trim();
  const alt = connect?.frisch ? "" : " (älterer Stand)";
  if (!connectDrucker) console.log(`EINGELEGT: unbekannt (kein passender Drucker in Prusa Connect${connect?.grund ? `: ${connect.grund}` : ""})`);
  else if (!geladen || /^[-–—\s]*$|^(none|unknown|null)$/i.test(geladen)) console.log(`EINGELEGT: nichts laut Prusa Connect${alt}`);
  else if (connectDrucker.eingelegte_spule && grundtyp(connectDrucker.eingelegte_spule.typ) === grundtyp(geladen)) {
    // Spule über den NFC-Leser bekannt: Marke, Farbe und Rest stehen fest.
    const sp = connectDrucker.eingelegte_spule;
    const sperre = nichtDruckbar(sp, connectDrucker);
    console.log(`EINGELEGT: ${sp.marke} ${sp.name} [${sp.typ}], ${sp.rest_g != null ? `${sp.rest_g} g übrig` : "Rest unbekannt"} (NFC-Spule laut Prusa Connect${alt}) → ${sperre ? `NICHT DRUCKBAR: ${sperre}` : filamentprofilFuer(sp, filamente) || "kein passendes Profil, mit --filament suchen"}`);
  } else {
    if (connectDrucker.eingelegte_spule) console.log(`HINWEIS: Connect nennt als eingelegte Spule ${connectDrucker.eingelegte_spule.name}, der Drucker meldet aber ${geladen}; die Spule gilt als unbekannt.`);
    const gleich = lager.filter((l) => grundtyp(l.typ) === grundtyp(geladen) && !nichtDruckbar(l, connectDrucker));
    const sperre = nichtDruckbar({ name: geladen, typ: geladen }, connectDrucker);
    // Haben alle Lagerspulen dieses Typs dasselbe Profil (etwa nur Prusament PETG), ist es mit großer Sicherheit das richtige.
    const lagerProfile = [...new Set(gleich.map((l) => filamentprofilFuer(l, filamente)).filter(Boolean))];
    const profil = lagerProfile.length === 1 ? lagerProfile[0] : filamentprofilFuer({ name: geladen, typ: geladen, marke: "" }, filamente);
    const herkunft = lagerProfile.length === 1 ? "wie alle Lagerspulen dieses Typs" : "Generic-Profil des Typs, Marke unbekannt";
    const spulen = gleich.length ? gleich.map((l) => `${l.marke} ${l.name} (${l.rest_g} g)`).join(", ") : "keine im LAGER";
    const nfc = connectDrucker.nfc_mehrdeutig ? "NFC-Spule nicht eindeutig zuzuordnen" : connectDrucker.nfc_gelesen ? "Spule ohne NFC-Zuordnung" : "NFC-Spule nicht ermittelbar";
    console.log(`EINGELEGT: ${geladen} laut Prusa Connect${alt}, ${nfc} (Marke, Farbe und Rest unbekannt) → ${sperre ? `NICHT DRUCKBAR: ${sperre}` : `${profil || "kein passendes Profil"} (${herkunft})`} · Lagerspulen dieses Typs: ${spulen}`);
  }
  console.log("MATERIALWAHL: eingelegtes Filament (Zeile EINGELEGT) für den Zweck bewerten und im Rückfragen-Block fragen: das eingelegte zuerst, wenn es taugt, dazu nur die gut geeigneten aus dem LAGER (references/druck.md).");
  const basis = filamente.filter((f) => /^(Prusament|Generic) /.test(f));
  console.log(`FILAMENTPROFILE Prusament und Generic (${basis.length} von ${filamente.length}):`);
  console.log(`  ${basis.join(" | ")}`);
  console.log("Andere Hersteller: --filament <Text>.  Echte Werte einer Kombination: --werte \"<Druckprofil>\" \"<Filament>\"");
} catch (e) {
  ende(`FEHLER: ${e.message}`, 1);
}
