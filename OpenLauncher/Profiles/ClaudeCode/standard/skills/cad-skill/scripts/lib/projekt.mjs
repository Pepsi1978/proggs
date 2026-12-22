// Ein Projektordner enthält modell.mjs (Maße und Bauanleitung), auftrag.json (Druckeinstellungen)
// und werte.json (was Frank auf der Seite eingetragen hat).
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { eingabenFuer, modellBauen, werteBerechnen } from "../../seite/kern.js";
import { jsonLesen, PROJEKTE } from "./prusa.mjs";

export const SKILL = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "..");
export const SEITE = path.join(SKILL, "seite");
export const SKILL_VERSION = jsonLesen(path.join(SKILL, "package.json"), {}).version || "?";

let wasmCache = null;

/** Lädt den Geometriekern (einmal je Prozess). */
export async function geometrie() {
  if (!wasmCache) {
    const { default: Module } = await import(pathToFileURL(path.join(SEITE, "vendor", "manifold.js")).href);
    wasmCache = await Module({ locateFile: () => path.join(SEITE, "vendor", "manifold.wasm") });
    wasmCache.setup();
  }
  return wasmCache;
}

/** Lädt den Geometriekern beim nächsten Gebrauch frisch (er gibt Speicher nicht von selbst frei). */
export function geometrieVerwerfen() {
  wasmCache = null;
}

/** Findet den Projektordner: voller Pfad oder Name unter dem Standardordner. */
export function projektOrdner(angabe) {
  if (!angabe) throw new Error("Bitte den Projektordner angeben.");
  const kandidaten = [path.resolve(angabe), path.join(PROJEKTE, angabe)];
  const treffer = kandidaten.find((k) => fs.existsSync(path.join(k, "modell.mjs")));
  if (!treffer) throw new Error(`Kein Projekt gefunden (modell.mjs fehlt): ${kandidaten.join(" oder ")}`);
  return treffer;
}

/** Stand der Projektdateien als kurze Kennung; ändert sich, sobald eine Datei geändert wurde. */
export function dateiStand(ordner, name) {
  try {
    const s = fs.statSync(path.join(ordner, name));
    return `${Math.round(s.mtimeMs)}-${s.size}`;
  } catch {
    return "fehlt";
  }
}

/** Stand der Netzdateien (STL, OBJ) im Projektordner: Ändert sich eine, ist das Modell neu, auch bei unveränderter modell.mjs. */
export function netzStand(ordner) {
  try {
    return fs.readdirSync(ordner).filter((n) => /\.(stl|obj)$/i.test(n)).sort().map((n) => `|${n}:${dateiStand(ordner, n)}`).join("");
  } catch {
    return "";
  }
}

/** Lädt die Modelldatei frisch (ohne Zwischenspeicher) und prüft ihren Aufbau. */
export async function modellLaden(ordner) {
  const datei = path.join(ordner, "modell.mjs");
  // Mit dem Stand der Netzdateien, wie auf der Seite: Was H.merke aus einer STL gebaut hat, gilt nach deren Austausch nicht mehr.
  const modul = await import(`${pathToFileURL(datei).href}?v=${encodeURIComponent(dateiStand(ordner, "modell.mjs") + netzStand(ordner))}`);
  const fehler = [];
  if (!Array.isArray(modul.masse) || modul.masse.length === 0) fehler.push("modell.mjs braucht eine Liste „masse“ mit mindestens einem Maß.");
  if (typeof modul.bauen !== "function") fehler.push("modell.mjs braucht die Funktion bauen(H, m).");
  if (typeof modul.linien !== "function") fehler.push("modell.mjs braucht die Funktion linien(m) für die beschrifteten Maßlinien.");
  const ids = new Set();
  for (const m of modul.masse || []) {
    if (!m || typeof m.id !== "string" || !/^[A-Z]{1,2}$/.test(m.id)) fehler.push(`Maß mit ungültigem Buchstaben: ${JSON.stringify(m?.id)} (erlaubt A bis Z, danach AA, AB …).`);
    else if (ids.has(m.id)) fehler.push(`Buchstabe ${m.id} ist doppelt vergeben.`);
    else ids.add(m.id);
    if (!m?.name) fehler.push(`Maß ${m?.id} braucht einen Namen.`);
    const abgeleitet = typeof m?.aus === "function";
    if (abgeleitet && !m.grund) fehler.push(`Abgeleitetes Maß ${m.id} braucht „grund“ (zum Beispiel „Symmetrie zu B“ oder „A − 2 · D“).`);
    if (!abgeleitet && !Number.isFinite(m?.wert)) fehler.push(`Maß ${m?.id} braucht einen Startwert „wert“ (Schätzung aus den Fotos).`);
  }
  if (fehler.length) throw new Error(fehler.join("\n"));
  return modul;
}

/** Lädt die in der Modelldatei angemeldeten Netzdateien (STL, OBJ) aus dem Projektordner. */
export async function netzDateien(ordner, modul) {
  const { dateienLaden } = await import(pathToFileURL(path.join(SEITE, "kern.js")).href);
  return dateienLaden(modul, async (name) => {
    const b = fs.readFileSync(path.join(ordner, name));
    return b.buffer.slice(b.byteOffset, b.byteOffset + b.byteLength);
  });
}

let bauten = 0;
/**
 * Baut das Modell mit den gespeicherten Werten: { modul, gespeichert, sicht: { a, werte, fehler }, netz, fehlerText }.
 * Lassen sich die Werte nicht bauen, ist netz null und fehlerText nennt den Grund.
 */
export async function projektNetz(ordner) {
  const modul = await modellLaden(ordner), gespeichert = werteLesen(ordner);
  const a = eingabenFuer(modul.masse, gespeichert);
  const sicht = { a, ...werteBerechnen(modul.masse, a.werte, a.geloest) };
  let netz = null, fehlerText = sicht.fehler[0] || "";
  if (!fehlerText) {
    try {
      netz = modellBauen(modul, await geometrie(), sicht.werte, await netzDateien(ordner, modul));
      if (++bauten % 30 === 0) geometrieVerwerfen();
    } catch (e) {
      fehlerText = e?.message || "Die Maße passen nicht zusammen.";
    }
  }
  return { modul, gespeichert, sicht, netz, fehlerText };
}

/** Druckauftrag (Profile und Einstellungen) des Projekts, leer wenn noch nicht gewählt. */
export function auftragLesen(ordner) {
  return jsonLesen(path.join(ordner, "auftrag.json"), {}) || {};
}

/** Was Frank auf der Seite eingetragen hat. */
export function werteLesen(ordner) {
  const d = jsonLesen(path.join(ordner, "werte.json"), {}) || {};
  return {
    werte: d.werte && typeof d.werte === "object" ? d.werte : {},
    gemessen: Array.isArray(d.gemessen) ? d.gemessen : [],
    geloest: Array.isArray(d.geloest) ? d.geloest : [],
    festgelegt: Array.isArray(d.festgelegt) ? d.festgelegt : [],
    namen: d.namen && typeof d.namen === "object" ? d.namen : {},
    zeiten: d.zeiten && typeof d.zeiten === "object" ? d.zeiten : {},
  };
}

/** Dateiname ohne Sonderzeichen. */
export function kurzname(text) {
  return (
    String(text || "modell")
      .toLowerCase()
      .replace(/ä/g, "ae").replace(/ö/g, "oe").replace(/ü/g, "ue").replace(/ß/g, "ss")
      .replace(/[^a-z0-9]+/g, "-")
      .replace(/^-+|-+$/g, "")
      .slice(0, 48) || "modell"
  );
}
