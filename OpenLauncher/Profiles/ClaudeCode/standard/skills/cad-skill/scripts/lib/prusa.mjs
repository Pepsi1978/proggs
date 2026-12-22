// Zugriff auf die PrusaSlicer-Installation: Programm finden, Profile abfragen, Einstellungen erzeugen, öffnen.
import { execFile, spawn } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

const HOME = os.homedir();

/** Ordner für das, was sich der Skill auf diesem Rechner merkt (Düse, Vorrat, Zwischenspeicher). */
export const MERKORDNER = process.env.CAD_SKILL_MERKORDNER || path.join(HOME, ".cad-skill");

/** Standardordner für Projekte. */
export const PROJEKTE = process.env.CAD_SKILL_PROJEKTE || path.join(HOME, "3D-Druck");

/** Pfad zum PrusaSlicer-Programm (Kommandozeile). Wirft, wenn es fehlt. */
export function prusaSlicerPfad() {
  const kandidaten = [];
  if (process.env.CAD_SKILL_PRUSASLICER) kandidaten.push(process.env.CAD_SKILL_PRUSASLICER);
  if (process.platform === "darwin") {
    kandidaten.push(
      "/Applications/PrusaSlicer.app/Contents/MacOS/PrusaSlicer",
      path.join(HOME, "Applications/PrusaSlicer.app/Contents/MacOS/PrusaSlicer"),
      "/Applications/Original Prusa Drivers/PrusaSlicer.app/Contents/MacOS/PrusaSlicer",
    );
  } else if (process.platform === "win32") {
    const pf = process.env.ProgramFiles || "C:\\Program Files";
    kandidaten.push(path.join(pf, "Prusa3D", "PrusaSlicer", "prusa-slicer-console.exe"), path.join(pf, "PrusaSlicer", "prusa-slicer-console.exe"));
  } else {
    kandidaten.push("/usr/bin/prusa-slicer", "/usr/local/bin/prusa-slicer", path.join(HOME, "Applications/PrusaSlicer.AppImage"));
  }
  const treffer = kandidaten.find((k) => fs.existsSync(k));
  if (!treffer) throw new Error("PrusaSlicer wurde nicht gefunden. Bitte installieren (Mac: brew install --cask prusaslicer).");
  return treffer;
}

/** Programm, das die Oberfläche startet (unter Windows die Fassung ohne Konsolenfenster). */
function oberflaechePfad() {
  const p = prusaSlicerPfad();
  if (process.platform === "win32") {
    const gui = path.join(path.dirname(p), "prusa-slicer.exe");
    if (fs.existsSync(gui)) return gui;
  }
  return p;
}

/** Ordner mit den mitgelieferten Profilpaketen der Installation. */
export function mitgelieferteProfile() {
  const p = prusaSlicerPfad();
  const kandidaten =
    process.platform === "darwin"
      ? [path.resolve(path.dirname(p), "..", "Resources", "profiles")]
      : [path.join(path.dirname(p), "resources", "profiles"), "/usr/share/PrusaSlicer/profiles", "/usr/share/prusa-slicer/profiles"];
  return kandidaten.find((k) => fs.existsSync(k)) || null;
}

/** Einstellungsordner von PrusaSlicer (dort liegen PrusaSlicer.ini und die eingerichteten Drucker). */
export function datenordner() {
  if (process.env.CAD_SKILL_DATADIR) return process.env.CAD_SKILL_DATADIR;
  if (process.platform === "darwin") return path.join(HOME, "Library", "Application Support", "PrusaSlicer");
  if (process.platform === "win32") return path.join(process.env.APPDATA || path.join(HOME, "AppData", "Roaming"), "PrusaSlicer");
  return path.join(process.env.XDG_CONFIG_HOME || path.join(HOME, ".config"), "PrusaSlicer");
}

/** Ruft PrusaSlicer ohne Oberfläche auf. Liefert Ausgabe und Fehlertext, wirft bei Fehlschlag. */
export function cli(argumente, { zeitlimit = 120000 } = {}) {
  const args = [...argumente];
  if (process.env.CAD_SKILL_DATADIR) args.unshift("--datadir", process.env.CAD_SKILL_DATADIR);
  return new Promise((ok, fehler) => {
    // windowsHide: Der Helfer der Seite hat keine eigene Konsole, sonst ginge unter Windows bei jedem Aufruf ein schwarzes Fenster auf.
    execFile(prusaSlicerPfad(), args, { timeout: zeitlimit, maxBuffer: 64 * 1024 * 1024, windowsHide: true }, (err, stdout, stderr) => {
      if (err) {
        const text = `${stderr || ""}${stdout || ""}`.trim().split("\n").slice(-6).join("\n");
        fehler(new Error(text || err.message));
      } else ok({ stdout, stderr });
    });
  });
}

let fassungCache = null;
/** Version der Installation, zum Beispiel „2.9.8“ (einmal je Prozess gelesen). */
export function version() {
  return (fassungCache ??= cli(["--help"]).then(
    ({ stdout }) => stdout.match(/PrusaSlicer-([\w.+-]+)/)?.[1] || "unbekannt",
    (e) => {
      fassungCache = null;
      throw e;
    },
  ));
}

/** Hauptfassung, mit der die Profilabfragen und Einstellungen dieses Skills arbeiten. */
const HAUPTFASSUNG = 2;
const haupt = (v) => parseInt(v, 10) || 0;

/**
 * Satz zum Stand der Installation. Ein Sprung auf 3.x wird ausdrücklich nicht empfohlen: PrusaSlicer 3 liefert Profile und
 * Einstellungen über andere Befehle und als JSON. Unsere Druckdateien öffnet es richtig, erzeugen muss sie 2.9.x.
 */
export function fassungHinweis(fassung, neueste) {
  if (haupt(fassung) > HAUPTFASSUNG) return `PrusaSlicer ${fassung} ist hier als einzige Fassung gefunden worden. Der CAD Skill liest Profile bisher nur aus 2.9.x: Bitte 2.9.x zusätzlich installieren (beide laufen nebeneinander).`;
  if (!neueste || neueste === fassung) return "";
  if (haupt(neueste) > HAUPTFASSUNG) return `PrusaSlicer ${neueste} ist erschienen. Nicht ersetzen, sondern ${fassung} behalten und die neue höchstens daneben installieren: Der CAD Skill liest Profile bisher nur aus 2.9.x, die Druckdateien öffnen beide.`;
  return `PrusaSlicer ${fassung} ist nicht die neueste Fassung (${neueste}). Aktualisieren: ${process.platform === "darwin" ? "brew upgrade --cask prusaslicer" : process.platform === "win32" ? "winget upgrade Prusa3D.PrusaSlicer" : "neue Fassung von prusa3d.com"}`;
}

function tmpDatei(endung) {
  const ordner = fs.mkdtempSync(path.join(os.tmpdir(), "cad-skill-"));
  return path.join(ordner, `daten${endung}`);
}

/**
 * Stellt PrusaSlicer eine Abfrage und liest die JSON-Antwort.
 * Die Abfragen enden auch bei Erfolg mit einem Fehlercode; entscheidend ist die geschriebene Datei.
 */
async function abfrage(argumente) {
  const datei = tmpDatei(".json");
  let fehler = null;
  try {
    await cli([...argumente, "--output", datei]);
  } catch (e) {
    fehler = e;
  }
  try {
    return JSON.parse(fs.readFileSync(datei, "utf8"));
  } catch {
    throw fehler || new Error("PrusaSlicer hat auf die Abfrage nicht geantwortet.");
  } finally {
    fs.rmSync(path.dirname(datei), { recursive: true, force: true });
  }
}

/** Eingerichtete Druckermodelle mit ihren Düsenvarianten und Druckerprofilen. */
export async function druckerModelle() {
  const fassung = await version();
  if (haupt(fassung) > HAUPTFASSUNG) throw new Error(fassungHinweis(fassung));
  const daten = await abfrage(["--query-printer-models"]);
  const modelle = Array.isArray(daten.printer_models) ? daten.printer_models : [];
  // PrusaSlicer liefert Düsen wie 0.4 als Zahl und nur HF0.4 als Text: einheitlich als Text führen.
  return modelle.map((m) => ({ ...m, variants: (m.variants || []).map((v) => ({ ...v, name: String(v.name), printer_profiles: v.printer_profiles || [] })) }));
}

/** Druck- und Filamentprofile, die PrusaSlicer für ein Druckerprofil anbietet. */
export async function profileFuer(druckerprofil) {
  const daten = await abfrage(["--query-print-filament-profiles", "--printer-profile", druckerprofil]);
  return Array.isArray(daten.print_profiles) ? daten.print_profiles : [];
}

/** Wie profileFuer, zwischengespeichert, bis sich die Profile der Installation ändern. */
export async function profileGemerkt(druckerprofil) {
  let stempel = "";
  try {
    const s = fs.statSync(path.join(datenordner(), "vendor", "PrusaResearch.ini")), e = fs.statSync(path.join(datenordner(), "PrusaSlicer.ini"));
    stempel = `${s.mtimeMs}-${s.size}-${e.mtimeMs}`; // PrusaSlicer.ini: dort steht, welche Filamente eingerichtet sind
  } catch {}
  const kennung = crypto.createHash("sha1").update(`${datenordner()}|${druckerprofil}|${stempel}`).digest("hex").slice(0, 16);
  const datei = path.join(MERKORDNER, "cache", `${kennung}.json`);
  let profile = jsonLesen(datei);
  if (!profile?.length) {
    profile = await profileFuer(druckerprofil);
    jsonSchreiben(datei, profile);
  }
  return profile;
}

/** Liest eine PrusaSlicer-Einstellungsdatei in eine Zuordnung Schlüssel → Wert. */
export function iniLesen(text) {
  const map = new Map();
  for (const zeile of text.split(/\r?\n/)) {
    if (!zeile || zeile.startsWith("#") || zeile.startsWith("[")) continue;
    const i = zeile.indexOf(" = ");
    if (i > 0) map.set(zeile.slice(0, i), zeile.slice(i + 3));
    else if (zeile.endsWith(" =")) map.set(zeile.slice(0, -2), "");
  }
  return map;
}

/** Schlüssel, die nie aus auftrag.json kommen dürfen: G-Code, Skripte, Profilkennungen, Druckerdaten, Zugänge. */
const GESPERRT = /gcode|post_process|_settings_id$|^inherits|^compatible_|^printer_(model|variant|technology|notes)$|^bed_(shape|custom)|host|password|apikey|^thumbnails/;

/**
 * Erzeugt die vollständigen Einstellungen aus drei Profilnamen und setzt einzelne Werte darüber.
 * Nur Schlüssel, die es in diesen Profilen wirklich gibt, werden angenommen.
 */
export async function einstellungenErzeugen({ drucker, druckprofil, material, einstellungen, wand }, { roh = false } = {}) {
  const eigene = einstellungen == null ? {} : einstellungen;
  if (typeof eigene !== "object" || Array.isArray(eigene)) throw new Error("„einstellungen“ in auftrag.json muss eine Liste aus Schlüssel und Wert sein.");
  const gesperrt = Object.keys(eigene).filter((k) => GESPERRT.test(k));
  if (gesperrt.length) throw new Error(`Diese Einstellungen darf der Skill nicht setzen (G-Code, Skripte, Profilkennungen, Druckerdaten): ${gesperrt.join(", ")}`);
  const ungueltig = Object.entries(eigene).filter(([, v]) => !["string", "number", "boolean"].includes(typeof v) || (typeof v === "number" && !Number.isFinite(v)));
  if (ungueltig.length) throw new Error(`Diese Einstellungen haben keinen brauchbaren Wert (erlaubt: Zahl, Text, ja/nein): ${ungueltig.map(([k]) => k).join(", ")}`);
  for (const [name, wert] of [["drucker", drucker], ["druckprofil", druckprofil], ["material", material]])
    if (!wert || typeof wert !== "string") throw new Error(`In auftrag.json fehlt „${name}“.`);
  const datei = tmpDatei(".ini");
  try {
    await cli(["--printer-profile", drucker, "--print-profile", druckprofil, "--material-profile", material, "--save", datei]);
  } catch (e) {
    throw new Error(`PrusaSlicer kennt diese Profilkombination nicht (${drucker} / ${druckprofil} / ${material}): ${e.message}`);
  }
  if (!fs.existsSync(datei)) throw new Error(`PrusaSlicer hat keine Einstellungen geliefert. Stimmen die Profilnamen? (${drucker} / ${druckprofil} / ${material})`);
  let text = fs.readFileSync(datei, "utf8");
  fs.rmSync(path.dirname(datei), { recursive: true, force: true });
  const vorhanden = iniLesen(text);
  const unbekannt = Object.keys(eigene).filter((k) => !vorhanden.has(k));
  if (unbekannt.length) throw new Error(`Diese Einstellungen gibt es in PrusaSlicer nicht: ${unbekannt.join(", ")}. Suchen mit: node einstellungen.mjs --suche <Wort>`);
  if (Object.keys(eigene).length) {
    const { kunde, wertePruefen } = await import("./kunde.mjs");
    const falsch = wertePruefen(eigene, vorhanden, await kunde().catch(() => ({})));
    if (falsch.length) throw new Error(`Diese Werte nimmt PrusaSlicer nicht an: ${falsch.join("; ")}`);
  }
  const zeilen = text.split(/\r?\n/);
  for (const [k, v] of Object.entries(eigene)) {
    // PrusaSlicer kennt nur 1 und 0; „true“ würde es stillschweigend als 0 lesen.
    const wert = typeof v === "boolean" ? (v ? "1" : "0") : String(v).replace(/[\r\n]/g, " ");
    const i = zeilen.findIndex((z) => z.startsWith(`${k} = `) || z === `${k} =`);
    zeilen[i] = `${k} = ${wert}`;
  }
  text = zeilen.join("\n");
  // roh: nur die Profilwerte (für profile.mjs --werte), ohne Wand und Druckregel.
  if (roh) return { text, werte: iniLesen(text), ueberschrieben: [] };
  const vorRegel = iniLesen(text);
  text = wandAnwenden(text, wandAus({ wand }));
  text = druckregelAnwenden(text);
  const werte = iniLesen(text);
  // Werte aus auftrag.json, die die Druckregel überschrieben hat (für einen Hinweis an Frank).
  const ueberschrieben = Object.keys(eigene).filter((k) => vorRegel.get(k) !== werte.get(k)).map((k) => `${k} ${vorRegel.get(k)} → ${werte.get(k)}`);
  return { text, werte, ueberschrieben };
}

/** Die drei Wanddicken-Varianten in fester Reihenfolge, mit Anzeigenamen und Werkswert in mm. */
export const WAND_VARIANTEN = [
  { id: "sehr_duenn", name: "sehr dünn", mm: 0.8 },
  { id: "normal", name: "normal", mm: 1.6 },
  { id: "dick", name: "dick", mm: 5 },
];
export const wandMm = (v) => {
  const n = Number(String(v).replace(",", "."));
  return Number.isFinite(n) && n >= 0.3 && n <= 30 ? Math.round(n * 100) / 100 : null;
};

/**
 * Gewählte Außenwand eines Auftrags: { variante, mm (alle drei), dicke }. Die Millimeter legt die Auslegung
 * (scripts/auslegung.mjs) je Projekt fest, Frank kann sie auf der Seite ändern; fehlt etwas, gelten die Werkswerte.
 */
export function wandAus(auftrag) {
  const w = auftrag?.wand && typeof auftrag.wand === "object" ? auftrag.wand : {};
  const mm = Object.fromEntries(WAND_VARIANTEN.map((v) => [v.id, wandMm(w.mm?.[v.id]) ?? v.mm]));
  const variante = WAND_VARIANTEN.some((v) => v.id === w.variante) ? w.variante : "normal";
  return { variante, mm, dicke: mm[variante] };
}

/** Breite einer Extrusion in mm aus PrusaSlicer-Angaben („0“ = automatisch, „112.5%“ = vom Düsendurchmesser). */
function breite(wert, duese) {
  const t = String(wert ?? "").trim();
  if (t.endsWith("%")) return (parseFloat(t) / 100) * duese || 1.125 * duese;
  const n = Number(t);
  return n > 0 ? n : 1.125 * duese;
}

/**
 * Setzt die gewählte Außenwanddicke: Anzahl der Wände (Perimeter) so, dass ihre Summe der Dicke am nächsten kommt,
 * und dieselbe Dicke als Mindeststärke für Ober- und Unterseite. Die Schichthöhe bleibt unberührt.
 */
export function wandAnwenden(text, wand) {
  const werte = iniLesen(text);
  for (const k of ["perimeters", "top_solid_min_thickness", "bottom_solid_min_thickness"])
    if (!werte.has(k)) throw new Error(`Außenwand: Die Einstellung ${k} gibt es in der installierten PrusaSlicer-Fassung nicht mehr. scripts/lib/prusa.mjs (wandAnwenden) anpassen.`);
  const duese = Math.min(...String(werte.get("nozzle_diameter") || "0.4").split(",").map(Number).filter((n) => n > 0)) || 0.4;
  const schicht = Number(werte.get("layer_height")) || 0.2;
  const aussen = breite(werte.get("external_perimeter_extrusion_width"), duese);
  // Abstand benachbarter Wände: Breite minus die Überlappung der abgerundeten Ränder.
  const abstand = breite(werte.get("perimeter_extrusion_width"), duese) - schicht * (1 - Math.PI / 4);
  const anzahl = Math.max(1, 1 + Math.round((wand.dicke - aussen) / abstand));
  // Ober- und Unterseite mindestens so dick wie die Wand, oben nie unter 1,2 mm und unten nie unter 0,8 mm: So viele
  // geschlossene Lagen überbrücken die Füllung darunter sauber, auch innenliegende obere Flächen bleiben ohne Löcher.
  const oben = Math.max(wand.dicke, 1.2), unten = Math.max(wand.dicke, 0.8);
  const setzen = { perimeters: String(anzahl), top_solid_min_thickness: String(oben), bottom_solid_min_thickness: String(unten) };
  const zeilen = text.split("\n");
  for (const [k, v] of Object.entries(setzen)) {
    const i = zeilen.findIndex((z) => z.startsWith(`${k} = `) || z === `${k} =`);
    zeilen[i] = `${k} = ${v}`;
  }
  return zeilen.join("\n");
}

/** Kleinste erlaubte Füllung in Prozent (Franks feste Regel). */
export const MIN_FUELLUNG = 15;
/** Füllmuster, die PrusaSlicer bei 100 % zulässt; jedes andere (auch gyroid) lehnt es dort ab. */
const MASSIV_MUSTER = new Set(["rectilinear", "alignedrectilinear", "concentric"]);
/** Füllmuster, die innen kaum tragen; sie werden durch gyroid ersetzt. Alle anderen bleiben, wie gewählt. */
const SCHWACHE_MUSTER = new Set(["lightning", "hilbertcurve", "archimedeanchords", "octagramspiral"]);

/** Fülldichte in Prozent; PrusaSlicer liest eine Zahl ohne „%“ als Anteil (0.3 = 30 %). */
export function dichteProzent(wert) {
  const t = String(wert ?? "").trim();
  const n = parseFloat(t);
  if (!Number.isFinite(n)) return NaN;
  return t.endsWith("%") ? n : n * 100;
}

/**
 * Franks feste Druckregel, gilt für jeden Druck und geht auftrag.json vor:
 * Außenhaut (Wände, Ober- und Unterseiten) in der gewählten feinen Schichthöhe, die Füllung innen über
 * mehrere Schichten kombiniert, bis zur größten Schichtdicke, die Düse und Drucker zulassen; Füllung 15 bis 100 %,
 * immer ein stabiles Muster. Im Vasenmodus (keine Füllung) bleiben Dichte und Muster unberührt.
 */
export function druckregelAnwenden(text) {
  const werte = iniLesen(text);
  // Fehlt ein Schlüssel der Regel, hat eine neue PrusaSlicer-Fassung ihn umbenannt: dann laut scheitern statt still falsch drucken.
  const pflicht = ["layer_height", "nozzle_diameter", "fill_density", "fill_pattern", "infill_every_layers", "solid_infill_every_layers", "automatic_infill_combination", "automatic_infill_combination_max_layer_height"];
  const fehlend = pflicht.filter((k) => !werte.has(k));
  if (fehlend.length) throw new Error(`Druckregel: Diese Einstellungen gibt es in der installierten PrusaSlicer-Fassung nicht mehr: ${fehlend.join(", ")}. scripts/lib/prusa.mjs (druckregelAnwenden) an die neue Fassung anpassen.`);
  const zahlAus = (k) => Math.min(...String(werte.get(k) || "").split(",").map(Number).filter((n) => n > 0));
  const schicht = Number(werte.get("layer_height")) || 0.2;
  const duese = zahlAus("nozzle_diameter");
  // max_layer_height ist die größte Schicht, die der Drucker mit dieser Düse zulässt; 0 heißt bei PrusaSlicer 75 % der Düse.
  const d = Number.isFinite(duese) ? duese : 0.4;
  const druckerMax = zahlAus("max_layer_height");
  const dick = Math.min(d, Number.isFinite(druckerMax) ? druckerMax : 0.75 * d);
  const alleN = Math.max(1, Math.floor(dick / schicht + 1e-9));
  const setzen = {
    automatic_infill_combination: alleN > 1 ? "1" : "0",
    // Grenze in mm statt Werkswert „100%“ (der hieße 0,4 mm bei 0,4-mm-Düse, über der Druckergrenze).
    automatic_infill_combination_max_layer_height: String(Math.round(alleN * schicht * 1000) / 1000),
    infill_every_layers: String(alleN),
    solid_infill_every_layers: "0",
  };
  if (werte.get("spiral_vase") !== "1") {
    const dichte = dichteProzent(werte.get("fill_density"));
    setzen.fill_density = `${Number.isFinite(dichte) ? Math.min(100, Math.max(MIN_FUELLUNG, Math.round(dichte * 100) / 100)) : MIN_FUELLUNG}%`;
    if (SCHWACHE_MUSTER.has(String(werte.get("fill_pattern") || ""))) setzen.fill_pattern = "gyroid";
    if (setzen.fill_density === "100%" && !MASSIV_MUSTER.has(setzen.fill_pattern || String(werte.get("fill_pattern") || ""))) setzen.fill_pattern = "rectilinear";
  }
  const zeilen = text.split("\n");
  for (const [k, v] of Object.entries(setzen)) {
    const i = zeilen.findIndex((z) => z.startsWith(`${k} = `) || z === `${k} =`);
    zeilen[i] = `${k} = ${v}`;
  }
  return zeilen.join("\n");
}

/** Neueste stabile PrusaSlicer-Fassung laut GitHub, null ohne Verbindung. */
export async function neuesteFassung() {
  try {
    const r = await fetch("https://api.github.com/repos/prusa3d/PrusaSlicer/releases/latest", { signal: AbortSignal.timeout(5000), headers: { "User-Agent": "cad-skill" } });
    if (!r.ok) return null;
    const tag = (await r.json()).tag_name || "";
    return tag.replace(/^version_/, "") || null;
  } catch {
    return null;
  }
}

/** Druckbett aus den Einstellungen: Breite, Tiefe, Mitte und größte Druckhöhe. */
export function bettAus(werte) {
  const punkte = String(werte.get("bed_shape") || "0x0,250x0,250x220,0x220")
    .split(",")
    .map((p) => p.split("x").map(Number));
  const xs = punkte.map((p) => p[0]);
  const ys = punkte.map((p) => p[1]);
  const minX = Math.min(...xs), maxX = Math.max(...xs), minY = Math.min(...ys), maxY = Math.max(...ys);
  return {
    x: maxX - minX,
    y: maxY - minY,
    z: Number(werte.get("max_print_height")) || 270,
    mitte: [(minX + maxX) / 2, (minY + maxY) / 2],
  };
}

/** Ob PrusaSlicer gerade mit Oberfläche läuft. */
export function laeuft() {
  return new Promise((ok) => {
    if (process.platform === "win32") {
      execFile("tasklist", ["/FI", "IMAGENAME eq prusa-slicer.exe", "/NH"], (e, out) => ok(!e && /prusa-slicer/i.test(out || "")));
    } else {
      execFile("pgrep", ["-x", process.platform === "darwin" ? "PrusaSlicer" : "prusa-slicer"], (e, out) => ok(!e && String(out).trim() !== ""));
    }
  });
}

/** Öffnet eine Projektdatei in PrusaSlicer (startet das Programm oder nutzt das laufende Fenster). */
export function oeffnen(datei) {
  return new Promise((ok, fehler) => {
    if (process.platform === "darwin") {
      const app = prusaSlicerPfad().replace(/\/Contents\/MacOS\/[^/]+$/, "");
      execFile("open", ["-a", app, datei], (e, _o, err) => (e ? fehler(new Error(String(err || e.message).trim())) : ok()));
    } else {
      try {
        // --single-instance: Jede Übergabe geht ins offene Fenster, statt jedes Mal ein weiteres PrusaSlicer zu starten.
        const kind = spawn(oberflaechePfad(), ["--single-instance", datei], { detached: true, stdio: "ignore" });
        kind.on("error", (e) => fehler(e));
        kind.unref();
        setTimeout(ok, 300);
      } catch (e) {
        fehler(e);
      }
    }
  });
}

/** Liest eine JSON-Datei, liefert bei Fehlen oder Fehler den Ersatzwert. */
export function jsonLesen(datei, ersatz = null) {
  try {
    return JSON.parse(fs.readFileSync(datei, "utf8"));
  } catch {
    return ersatz;
  }
}

/** Schreibt eine JSON-Datei gut lesbar, erst daneben und dann umbenannt: Niemand liest je eine halbe Datei. */
export function jsonSchreiben(datei, daten) {
  fs.mkdirSync(path.dirname(datei), { recursive: true });
  const neu = `${datei}.${process.pid}.tmp`;
  fs.writeFileSync(neu, `${JSON.stringify(daten, null, 2)}\n`);
  fs.renameSync(neu, datei);
}
