#!/usr/bin/env node
// Öffnet das Artefakt (die Maß-Seite) eines Teils auf diesem Rechner. Die Seite liegt auf Franks Server; im Hintergrund kommt das
// Projekt auch hierher, damit „An PrusaSlicer senden“ PrusaSlicer auf diesem Rechner öffnet.
//
// Aufruf: node holen.mjs <DRUCKER-ID> [--kein-browser] [--ergebnis <datei>]
//         node holen.mjs <DRUCKER-ID> --nur-holen     Projektordner finden oder holen (Zeile ORDNER), nichts öffnen
//         node holen.mjs --alle-senden                Projekte dieses Rechners, die auf dem Server fehlen oder dort älter sind, hinschicken
import { execFile, execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { idVon, ID, merkSetzen, ordnerZuId, projektAbgleich, projektHolen, projektKennung } from "./lib/paket.mjs";
import { kurzname } from "./lib/projekt.mjs";
import { jsonSchreiben, PROJEKTE, prusaSlicerPfad } from "./lib/prusa.mjs";
import { serverStand } from "./lib/server.mjs";

const args = process.argv.slice(2);
const ergebnisDatei = args.includes("--ergebnis") ? args[args.indexOf("--ergebnis") + 1] : null;
const id = args.find((a, i) => !a.startsWith("--") && args[i - 1] !== "--ergebnis") || "";
const nurHolen = args.includes("--nur-holen");
const SEITE = path.join(path.dirname(fileURLToPath(import.meta.url)), "seite.mjs");

/** Ergebnis für Jarvis am Rechner (es wartet nur auf diese Datei) und für die Konsole. */
function melde(ok, meldung, ordner = "") {
  if (ergebnisDatei) jsonSchreiben(ergebnisDatei, { ok, meldung, ordner });
  console.log(meldung);
  if (!ok) process.exitCode = 1;
}
const seiteStarten = (ordner, ...mehr) => execFileSync(process.execPath, [SEITE, ordner, ...mehr], { stdio: ergebnisDatei ? "ignore" : "inherit", windowsHide: true, timeout: 240000 });
function browser(url) {
  if (args.includes("--kein-browser")) return;
  if (process.platform === "darwin") execFile("open", [url], () => {});
  else if (process.platform === "win32") execFile("rundll32", ["url.dll,FileProtocolHandler", url], () => {});
  else execFile("xdg-open", [url], () => {});
}
function druckrechner() {
  try {
    return Boolean(prusaSlicerPfad());
  } catch {
    return false;
  }
}

async function alleSenden() {
  let n = 0;
  const ids = new Set();
  for (const e of fs.existsSync(PROJEKTE) ? fs.readdirSync(PROJEKTE, { withFileTypes: true }) : []) if (e.isDirectory()) ids.add(idVon(path.join(PROJEKTE, e.name)));
  for (const teil of ids) {
    const ordner = teil && ordnerZuId(teil)[0];
    if (!ordner) continue;
    const s = await serverStand(teil);
    if (s === undefined) return melde(false, "PROJEKTE: Der Server ist gerade nicht erreichbar.");
    if (s && (s.kennung === projektKennung(ordner).kennung || s.stand > projektKennung(ordner).stand)) continue;
    try {
      seiteStarten(ordner, "--kein-browser");
      n++;
    } catch (e) {
      console.log(`${path.basename(ordner)}: ${e.message.split("\n")[0]}`);
    }
  }
  melde(true, `PROJEKTE: ${n} auf den Server geschickt.`);
}

/** Projektordner auf diesem Rechner, auf dem Stand des Servers; legt ihn an, wenn er fehlt. */
async function ordnerHolen(s, gast) {
  let ordner = ordnerZuId(id)[0];
  if (ordner) {
    await projektAbgleich(ordner, id, s, { nurHolen: true });
    if (!gast) merkSetzen(ordner, { gast: false });
    return ordner;
  }
  const eingang = path.join(PROJEKTE, `.eingang-${id}`);
  fs.rmSync(eingang, { recursive: true, force: true });
  await projektHolen(eingang, id);
  const quelle = fs.readFileSync(path.join(eingang, "modell.mjs"), "utf8");
  const wunsch = path.join(PROJEKTE, kurzname(/export const name = "((?:[^"\\]|\\.)*)"/.exec(quelle)?.[1] || id));
  ordner = fs.existsSync(wunsch) ? `${wunsch}-${id.slice(0, 6)}` : wunsch;
  fs.renameSync(eingang, ordner);
  merkSetzen(ordner, { gast });
  return ordner;
}

async function einzeln() {
  if (!ID.test(id)) return melde(false, "Bitte die DRUCKER-ID angeben.");
  const s = await serverStand(id);
  if (nurHolen) {
    const da = s ? await ordnerHolen(s, false) : ordnerZuId(id)[0];
    return da ? melde(true, `ORDNER: ${da}`, da) : melde(false, s === null ? "KEIN PROJEKT: Zu diesem Teil gibt es noch keins." : "Der Server ist gerade nicht erreichbar, und hier liegt das Projekt nicht.");
  }
  if (!s) {
    const ordner = ordnerZuId(id)[0];
    if (!ordner) return melde(false, s === null ? "Das Artefakt liegt noch nicht auf dem Server. Öffne auf dem Rechner, auf dem das Teil entstanden ist, einmal den Drucker-Skill in Jarvis; danach geht es überall." : "Der Server ist gerade nicht erreichbar.");
    seiteStarten(ordner, ...(args.includes("--kein-browser") ? ["--kein-browser"] : []));
    return melde(true, "Das Artefakt ist im Browser geöffnet.", ordner);
  }
  const hier = druckrechner();
  browser(hier ? `${s.url}?pc=${encodeURIComponent(os.hostname())}` : s.url);
  melde(true, "Das Artefakt ist im Browser geöffnet.");
  if (hier) seiteStarten(await ordnerHolen(s, true), "--kein-browser");
}

(args.includes("--alle-senden") ? alleSenden() : einzeln()).catch((e) => melde(false, e.message.split("\n")[0]));
