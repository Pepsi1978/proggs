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
/**
 * Kennung (Inhalt) und Stand (jüngste Änderung) der Projektdateien, ohne Fotos. `form` (modell.mjs und Netze) und `auftrag` (Druckeinstellungen)
 * auch einzeln: Beide ändern sich unabhängig, die Form durch den Assistenten, die Druckwahl durch Frank auf der Seite.
 */
export function projektKennung(ordner) {
  const zeichen = `${dateiStand(ordner, "modell.mjs")}|${dateiStand(ordner, "auftrag.json")}${netzStand(ordner)}`;
  const alt = kennungen.get(ordner);
  if (alt?.zeichen === zeichen) return alt.wert;
  const teil = (namen) => {
    const h = crypto.createHash("sha1");
    let stand = 0;
    for (const n of namen) {
      h.update(`${n}\0${sha1(fs.readFileSync(path.join(ordner, n)))}\n`);
      stand = Math.max(stand, Math.round(fs.statSync(path.join(ordner, n)).mtimeMs));
    }
    return { kennung: h.digest("hex"), stand };
  };
  const alle = dateien(ordner);
  const form = teil(alle.filter((n) => n !== "auftrag.json")), auftrag = teil(alle.filter((n) => n === "auftrag.json"));
  const wert = { kennung: sha1(form.kennung + auftrag.kennung), stand: Math.max(form.stand, auftrag.stand), form, auftrag };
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
    alle = fs.readdirSync(PROJEKTE, { withFileTypes: true }).filter((e) => e.isDirectory() && !e.name.startsWith(".")).map((e) => path.join(PROJEKTE, e.name));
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
const warteKurz = (ms) => Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, ms);
/** Umbenennen mit Geduld: Unter Windows hält ein Betrachter oder Virenscanner eine Datei manchmal kurz fest. */
function umbenennen(von, nach) {
  for (let i = 0; ; i++) {
    try {
      return fs.renameSync(von, nach);
    } catch (e) {
      if (i >= 8 || !["EPERM", "EBUSY", "EACCES"].includes(e.code)) throw e;
      warteKurz(120);
    }
  }
}

/**
 * Hebt die jetzige Form unter .frueher/ auf. Es bleiben die letzten fünf Stände und dazu bis zu zehn, mit denen eine neue Arbeit begann
 * (mindestens eine halbe Stunde Abstand zum Stand davor): Viele Zwischenstände einer Sitzung verdrängen so nie die Form von vorher.
 */
export function formSichern(ordner) {
  const alt = dateien(ordner);
  if (!alt.includes("modell.mjs")) return;
  const wurzel = path.join(ordner, ".frueher"), form = projektKennung(ordner).form.kennung;
  const staende = () => (fs.existsSync(wurzel) ? fs.readdirSync(wurzel).filter((n) => /^\d{13}$/.test(n)).sort() : []);
  const letzter = staende().at(-1);
  if (letzter && jsonLesen(path.join(wurzel, letzter, ".form.json"), {})?.form === form) return;
  const ziel = path.join(wurzel, String(Date.now()));
  fs.mkdirSync(ziel, { recursive: true });
  for (const n of alt) fs.copyFileSync(path.join(ordner, n), path.join(ziel, n));
  jsonSchreiben(path.join(ziel, ".form.json"), { form });
  const alle = staende(), anfang = alle.filter((n, i) => i === 0 || Number(n) - Number(alle[i - 1]) > 30 * 60000);
  const bleibt = new Set([...alle.slice(-5), ...anfang.slice(-10)]);
  for (const n of alle) if (!bleibt.has(n)) fs.rmSync(path.join(wurzel, n), { recursive: true, force: true });
}

/**
 * Schreibt ein Paket in den Ordner, ganz oder gar nicht: Erst liegt alles daneben, dann wird getauscht; scheitert ein Tausch, kommt der alte Stand
 * zurück. `teile` = was übernommen wird ({ form, auftrag }); die ersetzte Form bleibt unter .frueher/.
 */
export function auspacken(ordner, paket, stand, teile = { form: true, auftrag: true }) {
  const inhalt = JSON.parse(zlib.gunzipSync(paket, { maxOutputLength: 400_000_000 }).toString("utf8")).dateien || {};
  const namen = Object.keys(inhalt).filter(erlaubt);
  if (!namen.includes("modell.mjs")) throw new Error("Im Projekt fehlt modell.mjs.");
  fs.mkdirSync(ordner, { recursive: true });
  const gehoert = (n) => (n === "auftrag.json" ? teile.auftrag : n.startsWith("fotos/") ? true : teile.form);
  // modell.mjs zuletzt: Eine offene Seite lädt erst neu, wenn auch die Netze da sind.
  const neu = namen.filter(gehoert).sort((a, b) => (a === "modell.mjs") - (b === "modell.mjs"));
  const alt = dateien(ordner);
  if (teile.form) formSichern(ordner);
  const lager = path.join(ordner, `.tausch-${process.pid}-${Date.now()}`), getauscht = [];
  try {
    for (const n of neu) {
      const p = path.join(lager, "neu", n);
      fs.mkdirSync(path.dirname(p), { recursive: true });
      fs.writeFileSync(p, Buffer.from(inhalt[n], "base64"));
      const zeit = (n === "auftrag.json" ? stand.auftrag : stand.form) || 0;
      if (!n.startsWith("fotos/") && zeit > 0) fs.utimesSync(p, zeit / 1000, zeit / 1000);
    }
    fs.mkdirSync(path.join(lager, "alt", "fotos"), { recursive: true });
    fs.mkdirSync(path.join(ordner, "fotos"), { recursive: true });
    const weg = teile.form ? alt.filter((n) => NETZ.test(n) && !namen.includes(n)) : [];
    for (const n of [...neu, ...weg]) {
      const ziel = path.join(ordner, n), schritt = { n, alt: fs.existsSync(ziel), neu: false };
      if (schritt.alt) umbenennen(ziel, path.join(lager, "alt", n));
      getauscht.push(schritt);
      if (!weg.includes(n)) {
        umbenennen(path.join(lager, "neu", n), ziel);
        schritt.neu = true;
      }
    }
  } catch (e) {
    for (const s of getauscht.reverse()) {
      const ziel = path.join(ordner, s.n);
      if (s.neu) fs.rmSync(ziel, { force: true });
      if (s.alt) umbenennen(path.join(lager, "alt", s.n), ziel);
    }
    throw e;
  } finally {
    fs.rmSync(lager, { recursive: true, force: true });
  }
}

/** Angaben zu den Maßen, mit denen der Server Werte zuordnet, ohne die Modelldatei auszuführen. */
export const masseAngaben = (modul) => ({ name: modul.name || "", masse: modul.masse.map((m) => ({ id: m.id, name: m.name, wert: Number.isFinite(m.wert) ? m.wert : null, abgeleitet: typeof m.aus === "function" })) });

const basisVon = (k) => ({ form: k.form.kennung, auftrag: k.auftrag.kennung });

/** Holt das Projekt vom Server in den Ordner, ganz oder nur die genannten Teile. */
export async function projektHolen(ordner, id, teile = { form: true, auftrag: true }) {
  const r = await server(`projekt/${id}/paket`, { zeitlimit: 180000 });
  if (!r?.ok) throw new Error("Das Projekt ließ sich nicht vom Server holen.");
  const [form, auftrag] = (r.headers.get("x-stand") || "").split(",").map(Number);
  auspacken(ordner, Buffer.from(await r.arrayBuffer()), { form, auftrag }, teile);
}

/**
 * Bringt Ordner und Server auf denselben Stand, Form und Druckeinstellungen je für sich: Geändert hat sich nur eine Seite → die geänderte gilt;
 * beide → die jüngere. `fern` = Stand vom Server, null = dort liegt noch nichts. Liefert { geholt, gesendet }.
 */
export async function projektAbgleich(ordner, id, fern, { nurHolen = false } = {}) {
  const hier = projektKennung(ordner), merk = merkLesen(ordner).paket;
  const basis = merk && typeof merk === "object" ? merk : {};
  const dortGilt = (t) => {
    if (!fern || fern[t].kennung === hier[t].kennung || fern[t].kennung === basis[t]) return false;
    return hier[t].kennung === basis[t] || fern[t].stand > hier[t].stand;
  };
  const holen = { form: dortGilt("form"), auftrag: dortGilt("auftrag") }, geholt = holen.form || holen.auftrag;
  if (geholt) {
    await projektHolen(ordner, id, holen);
    const jetzt = basisVon(projektKennung(ordner));
    merkSetzen(ordner, { paket: { form: holen.form ? jetzt.form : basis.form, auftrag: holen.auftrag ? jetzt.auftrag : basis.auftrag } });
  }
  const jetzt = projektKennung(ordner);
  if (fern && jetzt.kennung === fern.kennung) {
    if (JSON.stringify(merkLesen(ordner).paket) !== JSON.stringify(basisVon(jetzt))) merkSetzen(ordner, { paket: basisVon(jetzt) });
    return { geholt, gesendet: false };
  }
  if (nurHolen || (!fern && merkLesen(ordner).geloescht)) return { geholt, gesendet: false };
  const frage = new URLSearchParams({ kennung: jetzt.kennung, form: jetzt.form.stand, auftrag: jetzt.auftrag.stand, erwartet: fern?.kennung || "", rechner: os.hostname() });
  const r = await server(`projekt/${id}/paket?${frage}`, { methode: "PUT", daten: packen(ordner), zeitlimit: 180000 });
  if (r?.status === 410) {
    merkSetzen(ordner, { geloescht: true }); // am Handy gelöscht: Das Projekt bleibt nur noch auf diesem Rechner
    return { geholt, gesendet: false };
  }
  if (!r?.ok) throw new Error((await r?.json().catch(() => null))?.fehler || "Der Server hat das Projekt nicht angenommen.");
  merkSetzen(ordner, { paket: basisVon(jetzt) });
  return { geholt, gesendet: true };
}
