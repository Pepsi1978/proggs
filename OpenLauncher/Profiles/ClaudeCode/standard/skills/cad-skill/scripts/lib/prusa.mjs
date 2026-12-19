// Zugriff auf die PrusaSlicer-Installation: Programm finden, Profile abfragen, Einstellungen erzeugen, öffnen.
import { execFile, spawn } from "node:child_process";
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
    execFile(prusaSlicerPfad(), args, { timeout: zeitlimit, maxBuffer: 64 * 1024 * 1024 }, (err, stdout, stderr) => {
      if (err) {
        const text = `${stderr || ""}${stdout || ""}`.trim().split("\n").slice(-6).join("\n");
        fehler(new Error(text || err.message));
      } else ok({ stdout, stderr });
    });
  });
}

/** Version der Installation, zum Beispiel „2.9.8“. */
export async function version() {
  const { stdout } = await cli(["--help"]);
  const m = stdout.match(/PrusaSlicer-([\w.+-]+)/);
  return m ? m[1] : "unbekannt";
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
export async function einstellungenErzeugen({ drucker, druckprofil, material, einstellungen, wand }) {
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
  if (unbekannt.length) throw new Error(`Diese Einstellungen gibt es in PrusaSlicer nicht: ${unbekannt.join(", ")}`);
  const zeilen = text.split(/\r?\n/);
  for (const [k, v] of Object.entries(eigene)) {
    // PrusaSlicer kennt nur 1 und 0; „true“ würde es stillschweigend als 0 lesen.
    const wert = typeof v === "boolean" ? (v ? "1" : "0") : String(v).replace(/[\r\n]/g, " ");
    const i = zeilen.findIndex((z) => z.startsWith(`${k} = `) || z === `${k} =`);
    zeilen[i] = `${k} = ${wert}`;
  }
  text = zeilen.join("\n");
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
const WAND_DATEI = () => path.join(MERKORDNER, "wanddicke.json");
const wandMm = (v) => {
  const n = Number(String(v).replace(",", "."));
  return Number.isFinite(n) && n >= 0.3 && n <= 30 ? Math.round(n * 100) / 100 : null;
};

/** Franks gemerkte Millimeterwerte der drei Varianten (gelten für alle Projekte, auf der Seite änderbar). */
export function wandVorgaben() {
  const gemerkt = jsonLesen(WAND_DATEI(), {})?.mm || {};
  return Object.fromEntries(WAND_VARIANTEN.map((v) => [v.id, wandMm(gemerkt[v.id]) ?? v.mm]));
}

/** Merkt neue Millimeterwerte für künftige Projekte. */
export function wandVorgabenSpeichern(mm) {
  const neu = { ...wandVorgaben() };
  for (const v of WAND_VARIANTEN) if (wandMm(mm?.[v.id]) != null) neu[v.id] = wandMm(mm[v.id]);
  jsonSchreiben(WAND_DATEI(), { mm: neu, stand: new Date().toISOString() });
  return neu;
}

/**
 * Gewählte Außenwand eines Auftrags: { variante, mm (alle drei), dicke }. Ohne Wahl gilt „normal“;
 * Millimeterwerte aus auftrag.json gehen den gemerkten vor, fehlende kommen aus den gemerkten.
 */
export function wandAus(auftrag) {
  const w = auftrag?.wand && typeof auftrag.wand === "object" ? auftrag.wand : {};
  const vorgaben = wandVorgaben();
  const mm = Object.fromEntries(WAND_VARIANTEN.map((v) => [v.id, wandMm(w.mm?.[v.id]) ?? vorgaben[v.id]]));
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
  const setzen = { perimeters: String(anzahl), top_solid_min_thickness: String(wand.dicke), bottom_solid_min_thickness: String(wand.dicke) };
  const zeilen = text.split("\n");
  for (const [k, v] of Object.entries(setzen)) {
    const i = zeilen.findIndex((z) => z.startsWith(`${k} = `) || z === `${k} =`);
    zeilen[i] = `${k} = ${v}`;
  }
  return zeilen.join("\n");
}

/** Kleinste erlaubte Füllung in Prozent (Franks feste Regel). */
export const MIN_FUELLUNG = 15;
/** Füllmuster, die innen tragen; alles andere (etwa lightning) wird durch gyroid ersetzt. */
const STABILE_MUSTER = new Set(["gyroid", "cubic", "adaptivecubic", "grid", "triangles", "stars", "honeycomb", "3dhoneycomb"]);

/**
 * Franks feste Druckregel, gilt für jeden Druck und geht auftrag.json vor:
 * Außenhaut (Wände, Ober- und Unterseiten) in der gewählten feinen Schichthöhe, die Füllung innen über
 * mehrere Schichten kombiniert, so dick wie die Düse erlaubt; Füllung nie unter 15 %, immer ein stabiles Muster.
 */
export function druckregelAnwenden(text) {
  const werte = iniLesen(text);
  const zahlAus = (k) => Math.min(...String(werte.get(k) || "").split(",").map(Number).filter((n) => n > 0));
  const schicht = Number(werte.get("layer_height")) || 0.2;
  const duese = zahlAus("nozzle_diameter");
  const druckerMax = zahlAus("max_layer_height");
  const dick = Math.min(Number.isFinite(duese) ? duese : 0.4, Number.isFinite(druckerMax) ? druckerMax : Infinity);
  const alleN = Math.max(1, Math.floor(dick / schicht + 1e-9));
  const dichte = parseFloat(String(werte.get("fill_density") || "0"));
  const muster = String(werte.get("fill_pattern") || "");
  const setzen = {
    automatic_infill_combination: "1",
    // Grenze in mm: Düse, aber nie dicker als der Drucker überhaupt Schichten zulässt („100%“ hieße 0,4 mm bei 0,4-mm-Düse).
    automatic_infill_combination_max_layer_height: String(Math.round(alleN * schicht * 1000) / 1000),
    infill_every_layers: String(alleN),
    solid_infill_every_layers: "0",
  };
  if (!(dichte >= MIN_FUELLUNG)) setzen.fill_density = `${MIN_FUELLUNG}%`;
  if (!STABILE_MUSTER.has(muster)) setzen.fill_pattern = "gyroid";
  // Fehlt ein Schlüssel der Regel, hat eine neue PrusaSlicer-Fassung ihn umbenannt: dann laut scheitern statt still falsch drucken.
  const pflicht = ["layer_height", "fill_density", "fill_pattern", "infill_every_layers"];
  const fehlend = pflicht.filter((k) => !werte.has(k));
  if (fehlend.length) throw new Error(`Druckregel: Diese Einstellungen gibt es in der installierten PrusaSlicer-Fassung nicht mehr: ${fehlend.join(", ")}. scripts/lib/prusa.mjs (druckregelAnwenden) an die neue Fassung anpassen.`);
  const zeilen = text.split("\n");
  for (const [k, v] of Object.entries(setzen)) {
    if (!werte.has(k)) continue;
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
        const kind = spawn(oberflaechePfad(), [datei], { detached: true, stdio: "ignore" });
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

/** Schreibt eine JSON-Datei gut lesbar. */
export function jsonSchreiben(datei, daten) {
  fs.mkdirSync(path.dirname(datei), { recursive: true });
  fs.writeFileSync(datei, `${JSON.stringify(daten, null, 2)}\n`);
}
