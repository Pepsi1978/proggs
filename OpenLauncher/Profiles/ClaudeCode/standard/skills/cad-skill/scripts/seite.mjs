#!/usr/bin/env node
// Startet die Maß-Seite eines Projekts: schwenkbares 3D-Modell, Maßfelder A, B, C … und der Knopf
// „An PrusaSlicer senden“. Der kleine Helfer läuft nur auf diesem Rechner (127.0.0.1), bleibt nach
// dem Aufruf im Hintergrund aktiv und beendet sich nach sechs Stunden ohne Zugriff selbst.
//
// Aufruf: node seite.mjs <projektordner> [--kein-browser] [--stopp] [--port N]
import { execFile, spawn } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { dreimf } from "./lib/dreimf.mjs";
import { auftragLesen, dateiStand, kurzname, modellLaden, projektOrdner, SEITE, SKILL_VERSION, werteLesen } from "./lib/projekt.mjs";
import { bettAus, einstellungenErzeugen, jsonLesen, jsonSchreiben, oeffnen, PROJEKTE } from "./lib/prusa.mjs";

const args = process.argv.slice(2);
const schalter = new Set(args.filter((a) => a.startsWith("--")));
const portWunsch = Number(args[args.indexOf("--port") + 1]) || 8756;
const angabe = args.find((a, i) => !a.startsWith("--") && args[i - 1] !== "--port");

const LEERLAUF_MS = 6 * 60 * 60 * 1000;
const MAX_KOERPER = 96 * 1024 * 1024;

function zustandsDatei(ordner) {
  return path.join(ordner, ".seite.json");
}

async function erreichbar(zustand) {
  if (!zustand?.port || !zustand?.token) return false;
  try {
    const r = await fetch(`http://127.0.0.1:${zustand.port}/${zustand.token}/api/stand`, { signal: AbortSignal.timeout(1500) });
    return r.ok;
  } catch {
    return false;
  }
}

function browserOeffnen(url) {
  if (process.platform === "darwin") execFile("open", [url], () => {});
  else if (process.platform === "win32") execFile("cmd", ["/c", "start", "", url], () => {});
  else execFile("xdg-open", [url], () => {});
}

// ---------------------------------------------------------------------------------------------
// Aufrufer: startet den Helfer abgekoppelt und meldet die Adresse.
// ---------------------------------------------------------------------------------------------
async function aufrufer() {
  if (schalter.has("--stopp")) {
    // Beenden geht auch bei fehlerhafter oder fehlender Modelldatei: Es zählt nur der Ordner mit dem Zustand.
    if (!angabe) throw new Error("Bitte den Projektordner angeben.");
    const kandidaten = [path.resolve(angabe), path.join(PROJEKTE, angabe)];
    const ort = kandidaten.find((k) => fs.existsSync(zustandsDatei(k)));
    if (!ort) {
      console.log("SEITE: lief nicht.");
      return;
    }
    const alt = jsonLesen(zustandsDatei(ort));
    // Nur beenden, wenn unter Port und Kennung wirklich der Helfer antwortet: Die gemerkte Prozessnummer
    // kann nach Absturz oder Neustart längst einem anderen Programm gehören.
    const lebt = await erreichbar(alt);
    if (lebt && Number.isInteger(alt.pid) && alt.pid > 1) {
      try {
        process.kill(alt.pid);
      } catch {}
    }
    fs.rmSync(zustandsDatei(ort), { force: true });
    console.log(lebt ? "SEITE: beendet." : "SEITE: lief nicht mehr, Zustand aufgeräumt.");
    return;
  }
  const ordner = projektOrdner(angabe);
  await modellLaden(ordner); // Fehler in der Modelldatei sofort melden, nicht erst im Browser.
  const datei = zustandsDatei(ordner);
  let zustand = jsonLesen(datei);
  if (!(await erreichbar(zustand))) {
    fs.rmSync(datei, { force: true });
    const protokoll = fs.openSync(path.join(ordner, ".seite.log"), "a");
    const kind = spawn(process.execPath, [fileURLToPath(import.meta.url), ordner, "--helfer", "--port", String(portWunsch)], {
      detached: true,
      stdio: ["ignore", protokoll, protokoll],
      env: process.env,
    });
    kind.unref();
    const ende = Date.now() + 8000;
    do {
      await new Promise((r) => setTimeout(r, 150));
      zustand = jsonLesen(datei);
    } while (!(zustand && (await erreichbar(zustand))) && Date.now() < ende);
    if (!zustand) throw new Error(`Die Seite ist nicht gestartet. Protokoll: ${path.join(ordner, ".seite.log")}`);
  }
  const url = `http://127.0.0.1:${zustand.port}/${zustand.token}/`;
  console.log(`SEITE: ${url}`);
  console.log("Die Seite lädt Änderungen an modell.mjs und auftrag.json von selbst nach.");
  if (!schalter.has("--kein-browser")) browserOeffnen(url);
}

// ---------------------------------------------------------------------------------------------
// Helfer: liefert die Seite aus und übergibt an PrusaSlicer.
// ---------------------------------------------------------------------------------------------
const TYPEN = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".mjs": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".wasm": "application/wasm",
  ".json": "application/json; charset=utf-8",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
  ".heic": "image/heic",
  ".gif": "image/gif",
};

function helfer() {
  const ordner = projektOrdner(angabe);
  const token = crypto.randomBytes(12).toString("hex");
  let letzterZugriff = Date.now();
  let bettCache = { kennung: "", bett: { x: 250, y: 220, z: 270, mitte: [125, 110] }, fehler: null, zeit: 0 };

  const antwort = (res, code, daten, typ = "application/json; charset=utf-8") => {
    const body = Buffer.isBuffer(daten) || typeof daten === "string" ? daten : JSON.stringify(daten);
    res.writeHead(code, { "Content-Type": typ, "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" });
    res.end(body);
  };

  const datei = (res, basis, relativ) => {
    const ziel = path.resolve(basis, relativ);
    if (ziel !== basis && !ziel.startsWith(basis + path.sep)) return antwort(res, 403, { fehler: "nicht erlaubt" });
    fs.readFile(ziel, (e, daten) => {
      if (e) return antwort(res, 404, { fehler: "nicht gefunden" });
      antwort(res, 200, daten, TYPEN[path.extname(ziel).toLowerCase()] || "application/octet-stream");
    });
  };

  const koerper = (req) =>
    new Promise((ok, fehler) => {
      const teile = [];
      let groesse = 0;
      req.on("data", (c) => {
        groesse += c.length;
        if (groesse > MAX_KOERPER) {
          fehler(new Error("Die Daten sind zu groß."));
          req.destroy();
        } else teile.push(c);
      });
      req.on("end", () => ok(Buffer.concat(teile)));
      req.on("error", fehler);
    });

  const fotos = () => {
    try {
      return fs.readdirSync(path.join(ordner, "fotos")).filter((n) => /\.(png|jpe?g|webp|gif)$/i.test(n)).sort();
    } catch {
      return [];
    }
  };

  /** Liest die Druckeinstellungen; das Druckbett wird je Stand von auftrag.json nur einmal ermittelt. */
  const standDaten = async () => {
    const auftrag = auftragLesen(ordner);
    const kennung = dateiStand(ordner, "auftrag.json");
    const vollstaendig = Boolean(auftrag.drucker && auftrag.druckprofil && auftrag.material);
    // Neu prüfen, wenn sich auftrag.json geändert hat. Ein Fehler wird nur kurz gemerkt: Seine Ursache kann
    // außerhalb der Datei behoben werden (Drucker in PrusaSlicer eingerichtet), dann muss er verschwinden.
    const veraltet = kennung !== bettCache.kennung || (bettCache.fehler && Date.now() - bettCache.zeit > 5000);
    if (veraltet) {
      let bett = bettCache.bett, fehler = null;
      if (vollstaendig) {
        try {
          bett = bettAus((await einstellungenErzeugen(auftrag)).werte);
        } catch (e) {
          fehler = e.message;
        }
      }
      // Nur eintragen, wenn die Datei während der Prüfung nicht schon wieder geändert wurde.
      if (dateiStand(ordner, "auftrag.json") === kennung) bettCache = { kennung, bett, fehler, zeit: Date.now() };
    }
    const passt = bettCache.kennung === kennung;
    return {
      skillVersion: SKILL_VERSION,
      ordner,
      modellStand: dateiStand(ordner, "modell.mjs"),
      auftragStand: kennung,
      auftrag,
      druckBereit: vollstaendig && passt && !bettCache.fehler,
      druckFehler: passt ? bettCache.fehler : null,
      bett: bettCache.bett,
      gespeichert: werteLesen(ordner),
      fotos: fotos(),
    };
  };

  const werteSpeichern = (d) => {
    const zahlen = {};
    for (const [k, v] of Object.entries(d.werte || {})) if (/^[A-Z]{1,2}$/.test(k) && Number.isFinite(v)) zahlen[k] = v;
    const liste = (l) => (Array.isArray(l) ? l.filter((k) => typeof k === "string" && /^[A-Z]{1,2}$/.test(k)) : []);
    const namen = {};
    for (const [k, v] of Object.entries(d.namen && typeof d.namen === "object" ? d.namen : {})) if (/^[A-Z]{1,2}$/.test(k) && typeof v === "string") namen[k] = v.slice(0, 200);
    jsonSchreiben(path.join(ordner, "werte.json"), { werte: zahlen, gemessen: liste(d.gemessen), geloest: liste(d.geloest), namen, stand: new Date().toISOString() });
  };

  /** Nimmt das auf der Seite angezeigte Netz entgegen, schreibt die Projektdatei und öffnet PrusaSlicer. */
  const senden = async (roh) => {
    if (roh.length < 8) throw new Error("Es sind keine Modelldaten angekommen.");
    const kopfLaenge = roh.readUInt32LE(0);
    if (kopfLaenge > 1024 * 1024 || 4 + kopfLaenge > roh.length) throw new Error("Die Modelldaten sind unvollständig.");
    const kopf = JSON.parse(roh.subarray(4, 4 + kopfLaenge).toString("utf8"));
    const nP = Number(kopf.punkte), nT = Number(kopf.dreiecke);
    const start = 4 + kopfLaenge + ((4 - (kopfLaenge % 4)) % 4);
    if (!Number.isInteger(nP) || !Number.isInteger(nT) || nP < 4 || nT < 4 || start + nP * 12 + nT * 12 !== roh.length) throw new Error("Die Modelldaten sind unvollständig.");
    const daten = new Uint8Array(roh.subarray(start)).buffer;
    const positionen = new Float32Array(daten, 0, nP * 3);
    const dreiecke = new Uint32Array(daten, nP * 12, nT * 3);
    for (let i = 0; i < positionen.length; i++) if (!Number.isFinite(positionen[i])) throw new Error("Das Modell enthält ungültige Punkte.");
    for (let i = 0; i < dreiecke.length; i++) if (dreiecke[i] >= nP) throw new Error("Das Modell enthält ungültige Dreiecke.");

    werteSpeichern(kopf);
    const auftrag = auftragLesen(ordner);
    const cfg = await einstellungenErzeugen(auftrag);
    const bett = bettAus(cfg.werte);
    const modul = await modellLaden(ordner);
    const name = modul.name || auftrag.name || path.basename(ordner);
    const ziel = path.join(ordner, `${kurzname(name)}.3mf`);
    fs.writeFileSync(ziel, dreimf({ name, positionen, dreiecke, bettMitte: bett.mitte, einstellungenIni: cfg.text }));
    if (process.env.CAD_SKILL_NICHT_OEFFNEN !== "1") await oeffnen(ziel);
    return { ok: true, datei: ziel, meldung: "PrusaSlicer ist geöffnet. Bitte kurz kontrollieren und auf „Jetzt slicen“ klicken." };
  };

  const server = http.createServer(async (req, res) => {
    letzterZugriff = Date.now();
    try {
      const host = String(req.headers.host || "");
      if (!/^(127\.0\.0\.1|localhost)(:\d+)?$/.test(host)) return antwort(res, 403, { fehler: "nicht erlaubt" });
      const url = new URL(req.url, "http://127.0.0.1");
      const teile = url.pathname.split("/").filter(Boolean).map(decodeURIComponent);
      if (teile.shift() !== token) return antwort(res, 404, { fehler: "nicht gefunden" });
      const pfad = teile.join("/");

      if (req.method === "GET") {
        if (pfad === "") {
          if (!url.pathname.endsWith("/")) {
            res.writeHead(302, { Location: `/${token}/` });
            return res.end();
          }
          return datei(res, SEITE, "index.html");
        }
        if (pfad === "api/stand") return antwort(res, 200, await standDaten());
        if (pfad === "projekt/modell.mjs") return datei(res, ordner, "modell.mjs");
        if (pfad.startsWith("projekt/fotos/")) return datei(res, path.join(ordner, "fotos"), pfad.slice("projekt/fotos/".length));
        return datei(res, SEITE, pfad);
      }
      if (req.method === "POST") {
        // Nur die eigene Seite darf schreiben und senden.
        const herkunft = req.headers.origin;
        if (herkunft && !/^http:\/\/(127\.0\.0\.1|localhost)(:\d+)?$/.test(herkunft)) return antwort(res, 403, { fehler: "nicht erlaubt" });
        const roh = await koerper(req);
        if (pfad === "api/werte") {
          werteSpeichern(JSON.parse(roh.toString("utf8")));
          return antwort(res, 200, { ok: true });
        }
        if (pfad === "api/senden") {
          try {
            return antwort(res, 200, await senden(roh));
          } catch (e) {
            console.error(new Date().toISOString(), "senden:", e.message);
            return antwort(res, 200, { ok: false, meldung: e.message });
          }
        }
      }
      antwort(res, 404, { fehler: "nicht gefunden" });
    } catch (e) {
      console.error(new Date().toISOString(), e.message);
      antwort(res, 500, { fehler: e.message });
    }
  });

  let port = portWunsch;
  server.on("error", (e) => {
    if (e.code === "EADDRINUSE" && port < portWunsch + 40) server.listen(++port, "127.0.0.1");
    else {
      console.error(e.message);
      process.exit(1);
    }
  });
  server.on("listening", () => {
    jsonSchreiben(zustandsDatei(ordner), { pid: process.pid, port, token, gestartet: new Date().toISOString() });
    console.log(new Date().toISOString(), `Seite läuft auf Port ${port}`);
  });
  server.listen(port, "127.0.0.1");

  const aufraeumen = () => {
    const z = jsonLesen(zustandsDatei(ordner));
    if (z?.pid === process.pid) fs.rmSync(zustandsDatei(ordner), { force: true });
    process.exit(0);
  };
  process.on("SIGTERM", aufraeumen);
  process.on("SIGINT", aufraeumen);
  setInterval(() => {
    if (Date.now() - letzterZugriff > LEERLAUF_MS) aufraeumen();
  }, 60000).unref?.();
}

if (schalter.has("--helfer")) helfer();
else
  aufrufer().catch((e) => {
    console.error(`FEHLER: ${e.message}`);
    process.exit(1);
  });
