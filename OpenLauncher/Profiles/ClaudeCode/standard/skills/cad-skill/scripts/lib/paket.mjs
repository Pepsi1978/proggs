// Projekte auf Franks Server: modell.mjs, auftrag.json, Netze und Fotos liegen dort, damit die Maß-Seite (das „Artefakt“) von überall
// aufgeht und eine neue Form überall die alte ersetzt. Franks Werte (werte.json) reisen je Buchstabe mit Zeitstempel getrennt.
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import zlib from "node:zlib";
import { auftragLesen, dateiStand, netzStand, werteLesen } from "./projekt.mjs";
import { jsonLesen, jsonSchreiben, PROJEKTE } from "./prusa.mjs";
import { server } from "./server.mjs";

const NETZ = /^[^/\\]+\.(stl|obj)$/i;
const FOTO = /^[^/\\]+\.(png|jpe?g|webp|gif)$/i;
const FOTOS_MAX = 40_000_000;
export const ID = /^[A-Za-z0-9]{6,40}$/;

const MERK = ".jarvis-teil.json";
export const merkLesen = (ordner) => jsonLesen(path.join(ordner, MERK), {}) || {};
export const merkSetzen = (ordner, neu) => jsonSchreiben(path.join(ordner, MERK), { ...merkLesen(ordner), ...neu });
export const idVon = (ordner) => {
  const id = String(auftragLesen(ordner).drucker_id || "").trim();
  return ID.test(id) ? id : "";
};
const sha1 = (b) => crypto.createHash("sha1").update(b).digest("hex");

function dateien(ordner) {
  const netze = fs.readdirSync(ordner).filter((n) => NETZ.test(n)).sort();
  return ["auftrag.json", ...netze, "modell.mjs"].filter((n) => fs.existsSync(path.join(ordner, n)));
}

const kennungen = new Map(); // Ordner → { zeichen, wert }: große Netze nicht bei jeder Abfrage neu lesen
/** Kennung (Inhalt) und Stand (jüngste Änderung) der Projektdateien, ohne Fotos. */
export function projektKennung(ordner) {
  const zeichen = `${dateiStand(ordner, "modell.mjs")}|${dateiStand(ordner, "auftrag.json")}${netzStand(ordner)}`;
  const alt = kennungen.get(ordner);
  if (alt?.zeichen === zeichen) return alt.wert;
  const h = crypto.createHash("sha1");
  let stand = 0;
  for (const n of dateien(ordner)) {
    h.update(`${n}\0${sha1(fs.readFileSync(path.join(ordner, n)))}\n`);
    stand = Math.max(stand, Math.round(fs.statSync(path.join(ordner, n)).mtimeMs));
  }
  const wert = { kennung: h.digest("hex"), stand };
  kennungen.set(ordner, { zeichen, wert });
  return wert;
}

export const auftragKennung = (ordner) => (fs.existsSync(path.join(ordner, "auftrag.json")) ? sha1(fs.readFileSync(path.join(ordner, "auftrag.json"))) : "");
/** Wofür Druckzeit und Gewicht gerechnet sind: Projektdateien und eingetragene Werte. */
export function rechenKennung(ordner) {
  const w = werteLesen(ordner);
  return sha1(projektKennung(ordner).kennung + JSON.stringify(Object.keys(w.werte).sort().map((k) => [k, w.werte[k], w.gemessen.includes(k), w.geloest.includes(k)])));
}

/** Alle Projektordner mit dieser DRUCKER-ID, der zuletzt geänderte zuerst. */
export function ordnerZuId(id) {
  let alle = [];
  try {
    alle = fs.readdirSync(PROJEKTE, { withFileTypes: true }).filter((e) => e.isDirectory()).map((e) => path.join(PROJEKTE, e.name));
  } catch {}
  return alle.filter((o) => fs.existsSync(path.join(o, "modell.mjs")) && idVon(o) === id).sort((a, b) => projektKennung(b).stand - projektKennung(a).stand);
}

/** Packt die Projektdateien samt Fotos. */
export function packen(ordner) {
  const inhalt = {};
  for (const n of dateien(ordner)) inhalt[n] = fs.readFileSync(path.join(ordner, n)).toString("base64");
  const fotos = path.join(ordner, "fotos");
  let platz = FOTOS_MAX;
  for (const n of fs.existsSync(fotos) ? fs.readdirSync(fotos).filter((x) => FOTO.test(x)).sort() : []) {
    const b = fs.readFileSync(path.join(fotos, n));
    if ((platz -= b.length) < 0) break;
    inhalt[`fotos/${n}`] = b.toString("base64");
  }
  return zlib.gzipSync(JSON.stringify({ format: 1, dateien: inhalt }));
}

const erlaubt = (n) => n === "modell.mjs" || n === "auftrag.json" || NETZ.test(n) || (n.startsWith("fotos/") && FOTO.test(n.slice(6)));

/** Schreibt ein Paket in den Ordner. Der bisherige Stand bleibt unter .frueher/ erhalten (die letzten fünf). */
export function auspacken(ordner, paket, stand) {
  const inhalt = JSON.parse(zlib.gunzipSync(paket, { maxOutputLength: 400_000_000 }).toString("utf8")).dateien || {};
  const namen = Object.keys(inhalt).filter(erlaubt);
  if (!namen.includes("modell.mjs")) throw new Error("Im Projekt fehlt modell.mjs.");
  fs.mkdirSync(ordner, { recursive: true });
  const alt = dateien(ordner);
  if (alt.includes("modell.mjs")) {
    const wurzel = path.join(ordner, ".frueher"), ziel = path.join(wurzel, new Date().toISOString().replace(/[:.]/g, "-"));
    fs.mkdirSync(ziel, { recursive: true });
    for (const n of alt) fs.copyFileSync(path.join(ordner, n), path.join(ziel, n));
    for (const n of fs.readdirSync(wurzel).sort().slice(0, -5)) fs.rmSync(path.join(wurzel, n), { recursive: true, force: true });
  }
  // modell.mjs zuletzt: Eine offene Seite lädt erst neu, wenn auch die Netze da sind.
  for (const n of namen.sort((a, b) => (a === "modell.mjs") - (b === "modell.mjs"))) {
    const ziel = path.join(ordner, n);
    fs.mkdirSync(path.dirname(ziel), { recursive: true });
    fs.writeFileSync(`${ziel}.neu`, Buffer.from(inhalt[n], "base64"));
    fs.renameSync(`${ziel}.neu`, ziel);
    if (!n.startsWith("fotos/") && stand > 0) fs.utimesSync(ziel, stand / 1000, stand / 1000);
  }
  for (const n of alt) if (NETZ.test(n) && !namen.includes(n)) fs.rmSync(path.join(ordner, n), { force: true });
}

/** Holt das Projekt vom Server in den Ordner. */
export async function projektHolen(ordner, id) {
  const r = await server(`projekt/${id}/paket`, { zeitlimit: 180000 });
  if (!r?.ok) throw new Error("Das Projekt ließ sich nicht vom Server holen.");
  auspacken(ordner, Buffer.from(await r.arrayBuffer()), Number(r.headers.get("x-stand")) || 0);
  merkSetzen(ordner, { paket: projektKennung(ordner).kennung });
}

/**
 * Bringt Ordner und Server auf denselben Stand: Geändert hat sich nur eine Seite → die geänderte gilt; beide → die jüngere.
 * `fern` = Stand vom Server, null = dort liegt noch nichts. Liefert "gleich", "gesendet" oder "geholt".
 */
export async function projektAbgleich(ordner, id, fern, { nurHolen = false } = {}) {
  const hier = projektKennung(ordner), basis = merkLesen(ordner).paket;
  if (fern?.kennung === hier.kennung) {
    if (basis !== hier.kennung) merkSetzen(ordner, { paket: hier.kennung });
    return "gleich";
  }
  const hierNeu = hier.kennung !== basis, dortNeu = Boolean(fern) && fern.kennung !== basis;
  if (dortNeu && (!hierNeu || fern.stand > hier.stand)) {
    await projektHolen(ordner, id);
    return "geholt";
  }
  if (nurHolen) return "gleich";
  const frage = new URLSearchParams({ kennung: hier.kennung, stand: hier.stand, erwartet: fern?.kennung || "", rechner: os.hostname() });
  const r = await server(`projekt/${id}/paket?${frage}`, { methode: "PUT", daten: packen(ordner), zeitlimit: 180000 });
  if (!r?.ok) throw new Error((await r?.json().catch(() => null))?.fehler || "Der Server hat das Projekt nicht angenommen.");
  merkSetzen(ordner, { paket: hier.kennung });
  return "gesendet";
}
