#!/usr/bin/env node
// Prüft die PrusaSlicer-Installation und richtet den Drucker ein, falls er dort noch fehlt
// (das, was sonst der Einrichtungsassistent von PrusaSlicer macht). Mehrfach ausführbar.
//
//   node einrichten.mjs            prüfen und, wenn nötig, den Prusa CORE One / CORE One+ einrichten
//   node einrichten.mjs --pruefen  nur prüfen, nichts ändern
import fs from "node:fs";
import path from "node:path";
import { datenordner, druckerModelle, laeuft, mitgelieferteProfile, prusaSlicerPfad, version } from "./lib/prusa.mjs";

const args = process.argv.slice(2);
const nurPruefen = args.includes("--pruefen");
const modellId = args.includes("--modell") ? args[args.indexOf("--modell") + 1] : "COREONE";
const zeile = (t) => console.log(t);

async function neuesteFassung() {
  try {
    const r = await fetch("https://api.github.com/repos/prusa3d/PrusaSlicer/releases/latest", { signal: AbortSignal.timeout(5000), headers: { "User-Agent": "cad-skill" } });
    if (!r.ok) return null;
    const tag = (await r.json()).tag_name || "";
    return tag.replace(/^version_/, "") || null;
  } catch {
    return null;
  }
}

/**
 * Stellt ab, dass PrusaSlicer bei jeder Projektdatei erst nachfragt („Als Projekt öffnen?“). Erst dann
 * lädt ein Klick auf „An PrusaSlicer senden“ Modell und Einstellungen ohne Zwischenschritt.
 * Entspricht in PrusaSlicer: Einstellungen, „Dialog beim Laden von Projektdateien anzeigen“ aus.
 */
async function projektDialogAbstellen() {
  const ini = path.join(datenordner(), "PrusaSlicer.ini");
  if (!fs.existsSync(ini)) return;
  const text = fs.readFileSync(ini, "utf8");
  const dialogAus = /^show_drop_project_dialog = 0$/m.test(text);
  const alsProjekt = /^drop_project_action = 1$/m.test(text);
  if (dialogAus && alsProjekt) {
    zeile("ÜBERGABE: Projektdateien öffnen sich ohne Nachfrage.");
    return;
  }
  if (nurPruefen) {
    zeile("ÜBERGABE: PrusaSlicer fragt bei jeder Projektdatei noch nach. Abstellen mit: node einrichten.mjs");
    return;
  }
  if (await laeuft()) {
    zeile("HINWEIS: PrusaSlicer läuft, deshalb bleibt die Nachfrage „Als Projekt öffnen?“ vorerst. PrusaSlicer beenden und einrichten.mjs erneut ausführen, dann entfällt sie.");
    return;
  }
  const sicherung = `${ini}.vor-cad-skill`;
  if (!fs.existsSync(sicherung)) fs.copyFileSync(ini, sicherung);
  const setze = (t, schluessel, wert) => {
    const re = new RegExp(`^${schluessel} = .*$`, "m");
    if (re.test(t)) return t.replace(re, `${schluessel} = ${wert}`);
    // Allgemeine Einstellungen stehen vor dem ersten Abschnitt.
    const i = t.search(/^\[/m);
    return i < 0 ? `${t.replace(/\s*$/, "")}\n${schluessel} = ${wert}\n` : `${t.slice(0, i).replace(/\s*$/, "")}\n${schluessel} = ${wert}\n\n${t.slice(i)}`;
  };
  fs.writeFileSync(ini, setze(setze(text, "show_drop_project_dialog", 0), "drop_project_action", 1));
  zeile("EINGERICHTET: Projektdateien öffnen sich jetzt ohne Nachfrage als Projekt.");
}

try {
  const programm = prusaSlicerPfad();
  const fassung = await version();
  const neueste = await neuesteFassung();
  zeile(`PRUSASLICER: ${fassung}  (${programm})`);
  if (!neueste) zeile("AKTUELL: nicht geprüft (keine Verbindung zu GitHub).");
  else if (neueste === fassung) zeile("AKTUELL: ja, das ist die neueste stabile Fassung.");
  else zeile(`AKTUELL: nein, neueste stabile Fassung ist ${neueste}.${process.platform === "darwin" ? " Aktualisieren: brew upgrade --cask prusaslicer" : ""}`);

  // Wurde PrusaSlicer noch nie gestartet, fehlt der Einstellungsordner und die Abfrage schlägt fehl: Dann ist nichts eingerichtet.
  let modelle = [];
  try {
    modelle = await druckerModelle();
  } catch {
    modelle = [];
  }
  if (modelle.some((m) => m.id === modellId)) {
    const m = modelle.find((x) => x.id === modellId);
    zeile(`DRUCKER: ${m.name.replace("&&", "&")} ist eingerichtet (Düsen: ${m.variants.map((v) => v.name).join(", ")}).`);
    await projektDialogAbstellen();
    zeile("ERGEBNIS: in Ordnung.");
    process.exit(0);
  }
  if (nurPruefen) {
    zeile(`DRUCKER: ${modellId} ist noch nicht eingerichtet. Einrichten mit: node einrichten.mjs`);
    process.exit(1);
  }
  if (await laeuft()) {
    zeile("FEHLER: PrusaSlicer läuft gerade und würde die Einrichtung beim Beenden überschreiben. Bitte PrusaSlicer beenden und erneut starten.");
    process.exit(1);
  }

  const ordner = datenordner();
  const quelle = mitgelieferteProfile();
  if (!quelle || !fs.existsSync(path.join(quelle, "PrusaResearch.ini"))) throw new Error("Die mitgelieferten Prusa-Profile wurden in der Installation nicht gefunden.");
  const paket = fs.readFileSync(path.join(quelle, "PrusaResearch.ini"), "utf8");
  const abschnitt = paket.split(/\r?\n(?=\[)/).find((a) => a.startsWith(`[printer_model:${modellId}]`));
  const varianten = abschnitt?.match(/^variants = (.+)$/m)?.[1];
  if (!varianten) throw new Error(`Das Druckermodell ${modellId} steht nicht im Profilpaket dieser PrusaSlicer-Fassung.`);

  fs.mkdirSync(path.join(ordner, "vendor"), { recursive: true });
  const ziel = path.join(ordner, "vendor", "PrusaResearch.ini");
  if (!fs.existsSync(ziel)) {
    fs.copyFileSync(path.join(quelle, "PrusaResearch.ini"), ziel);
    zeile("EINGERICHTET: Profilpaket Prusa Research übernommen.");
  }

  const ini = path.join(ordner, "PrusaSlicer.ini");
  let text = fs.existsSync(ini) ? fs.readFileSync(ini, "utf8") : `version = ${fassung}\n`;
  const sicherung = `${ini}.vor-cad-skill`;
  if (fs.existsSync(ini) && !fs.existsSync(sicherung)) fs.copyFileSync(ini, sicherung);
  const eintrag = `model:${modellId} = ${varianten.split(";").map((v) => v.trim()).join(";")}`;
  if (/^\[vendor:PrusaResearch\]$/m.test(text)) text = text.replace(/^\[vendor:PrusaResearch\]$/m, `[vendor:PrusaResearch]\n${eintrag}`);
  else text = `${text.replace(/\s*$/, "")}\n\n[vendor:PrusaResearch]\n${eintrag}\n`;
  fs.writeFileSync(ini, text);
  zeile(`EINGERICHTET: ${modellId} mit allen Düsenvarianten (${varianten}).`);
  if (fs.existsSync(sicherung)) zeile(`SICHERUNG der bisherigen Einstellungen: ${sicherung}`);

  modelle = await druckerModelle();
  if (!modelle.some((m) => m.id === modellId)) throw new Error("PrusaSlicer meldet den Drucker nach der Einrichtung nicht. Bitte PrusaSlicer einmal öffnen und den Drucker im Einrichtungsassistenten wählen.");
  await projektDialogAbstellen();
  zeile("ERGEBNIS: in Ordnung, der Drucker ist eingerichtet.");
} catch (e) {
  zeile(`FEHLER: ${e.message}`);
  process.exit(1);
}
