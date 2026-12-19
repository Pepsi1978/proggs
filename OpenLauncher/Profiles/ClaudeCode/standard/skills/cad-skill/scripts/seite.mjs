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
import { zusammenfuehren } from "../seite/kern.js";
import { abgleichStarten, hatDruckerId } from "./lib/abgleich.mjs";
import { jarvis, jarvisAdresse } from "./lib/jarvis.mjs";
import { druckdatei } from "./lib/druckdatei.mjs";
import { auftragLesen, dateiStand, modellLaden, projektOrdner, SEITE, SKILL_VERSION, werteLesen } from "./lib/projekt.mjs";
import { bettAus, einstellungenErzeugen, jsonLesen, jsonSchreiben, oeffnen, PROJEKTE, WAND_VARIANTEN, wandAus, wandMm } from "./lib/prusa.mjs";

const args = process.argv.slice(2);
const schalter = new Set(args.filter((a) => a.startsWith("--")));
const portWunsch = Number(args[args.indexOf("--port") + 1]) || 8756;
const angabe = args.find((a, i) => !a.startsWith("--") && args[i - 1] !== "--port");

const LEERLAUF_MS = 6 * 60 * 60 * 1000;
// Projekte aus dem Drucker-Skill im Handy: Der Helfer bleibt drei Tage nach der letzten Änderung wach,
// damit Franks Eingaben im Handy auch dann ankommen, wenn am Rechner niemand die Seite offen hat.
const LEERLAUF_JARVIS_MS = 72 * 60 * 60 * 1000;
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
  await teilInJarvis(ordner);
  if (hatDruckerId(ordner)) {
    // Projekt aus dem Drucker-Skill im Handy: Modell und Maße sofort an Jarvis schicken und das Ergebnis melden.
    try {
      const r = await fetch(`${url}api/abgleich?voll=1`, { method: "POST", headers: { "Content-Type": "application/json" }, body: "{}", signal: AbortSignal.timeout(120000) });
      const j = (await r.json()).jarvis || {};
      console.log(j.verbunden ? "JARVIS: Modell und Maße sind im Handy angekommen. Der Abgleich läuft, solange die Seite gestartet ist." : `JARVIS: nicht abgeglichen. ${j.meldung || "Keine Antwort."}`);
    } catch {
      console.log("JARVIS: nicht abgeglichen. Der Helfer hat nicht rechtzeitig geantwortet.");
    }
  }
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
  let fernZaehler = 0; // zählt hoch, sobald Werte aus dem Handy übernommen wurden; die Seite lädt dann nach
  let letzteAenderung = 0;
  let abgleichUhr = null;
  const abgleich = abgleichStarten({
    ordner,
    seiteUrl: () => `http://127.0.0.1:${port}/${token}/`,
    beiAenderung: () => {
      fernZaehler++;
      letzteAenderung = letzterZugriff = Date.now();
    },
  });
  /** Nächste Abgleichrunde: zügig, solange jemand arbeitet, sonst selten (jeder Aufruf steht im Logbuch des Handys). */
  const abgleichPlanen = (ms) => {
    clearTimeout(abgleichUhr);
    abgleichUhr = setTimeout(async () => {
      const z = await abgleich.runde();
      // Takt: 10 Sekunden, solange jemand arbeitet (Seite offen oder Änderung in den letzten 10 Minuten),
      // danach 30 Sekunden, nach einer Stunde Ruhe 2 Minuten.
      const ruhe = Date.now() - Math.max(letzterZugriff, letzteAenderung);
      abgleichPlanen(!z.aktiv ? 15000 : !z.verbunden ? 60000 : ruhe < 600000 ? 10000 : ruhe < 3600000 ? 30000 : 120000);
    }, ms);
    abgleichUhr.unref?.();
  };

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

  /** Stand der Netzdateien im Projektordner: Ändert sich eine, lädt die Seite das Modell neu. */
  const netzStand = () => {
    try {
      return fs.readdirSync(ordner).filter((n) => /\.(stl|obj)$/i.test(n)).sort().map((n) => `|${n}:${dateiStand(ordner, n)}`).join("");
    } catch {
      return "";
    }
  };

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
      modellStand: `${dateiStand(ordner, "modell.mjs")}${netzStand()}`,
      auftragStand: kennung,
      auftrag,
      druckBereit: vollstaendig && passt && !bettCache.fehler,
      druckFehler: passt ? bettCache.fehler : null,
      bett: bettCache.bett,
      gespeichert: werteLesen(ordner),
      fernZaehler,
      jarvis: (({ aktiv, verbunden, meldung, zeit }) => ({ aktiv, verbunden, meldung, zeit }))(abgleich.zustand()),
      fotos: fotos(),
      wand: { ...wandAus(auftrag), varianten: WAND_VARIANTEN.map(({ id, name }) => ({ id, name })) },
    };
  };

  /**
   * Speichert eine Änderung der Außenwand von der Seite in auftrag.json: nur das, was mitkommt (die Variante oder
   * einzelne Millimeterwerte), mit dem aktuellen Stand der Datei zusammengeführt. Gilt nur für dieses Projekt,
   * weil die Millimeter je Projekt nach Werkstoff und Belastung ausgelegt sind.
   */
  const wandSpeichern = (d, versuch = 0) => {
    if (versuch > 5) throw new Error("auftrag.json ändert sich gerade laufend, bitte gleich noch einmal wählen.");
    const datei = path.join(ordner, "auftrag.json");
    let auftrag = {};
    const stand = dateiStand(ordner, "auftrag.json");
    if (fs.existsSync(datei)) {
      auftrag = JSON.parse(fs.readFileSync(datei, "utf8"));
      if (!auftrag || typeof auftrag !== "object" || Array.isArray(auftrag)) throw new Error("auftrag.json enthält kein Objekt.");
    }
    const alt = wandAus(auftrag);
    const mm = { ...alt.mm };
    for (const v of WAND_VARIANTEN) if (d?.mm && v.id in d.mm && wandMm(d.mm[v.id]) != null) mm[v.id] = wandMm(d.mm[v.id]);
    const variante = WAND_VARIANTEN.some((v) => v.id === d?.variante) ? d.variante : alt.variante;
    // Hat der Assistent die Datei inzwischen neu geschrieben, mit seinem Stand neu zusammenführen statt ihn zu überschreiben.
    if (dateiStand(ordner, "auftrag.json") !== stand) return wandSpeichern(d, (versuch || 0) + 1);
    // Erst in eine Nebendatei schreiben und dann umbenennen: Niemand liest je eine halb geschriebene auftrag.json.
    const neu = path.join(ordner, `.auftrag.json.${process.pid}.tmp`);
    fs.writeFileSync(neu, `${JSON.stringify({ ...auftrag, wand: { ...(auftrag.wand && typeof auftrag.wand === "object" ? auftrag.wand : {}), variante, mm } }, null, 2)}\n`);
    fs.renameSync(neu, datei);
    letzteAenderung = Date.now();
    abgleichPlanen(2500); // die neue Druckdatei geht auch an Jarvis
  };

  const werteSpeichern = (d) => {
    const zahlen = {};
    for (const [k, v] of Object.entries(d.werte || {})) if (/^[A-Z]{1,2}$/.test(k) && Number.isFinite(v)) zahlen[k] = v;
    const liste = (l) => (Array.isArray(l) ? l.filter((k) => typeof k === "string" && /^[A-Z]{1,2}$/.test(k)) : []);
    const namen = {};
    for (const [k, v] of Object.entries(d.namen && typeof d.namen === "object" ? d.namen : {})) if (/^[A-Z]{1,2}$/.test(k) && typeof v === "string") namen[k] = v.slice(0, 200);
    const zeiten = {};
    for (const [k, v] of Object.entries(d.zeiten && typeof d.zeiten === "object" ? d.zeiten : {})) if (/^[A-Z]{1,2}$/.test(k) && Number.isFinite(v) && v > 0) zeiten[k] = Math.round(v);
    // Mit dem vorhandenen Stand zusammenführen: Ein inzwischen aus dem Handy übernommener, neuerer Wert bleibt.
    const neu = zusammenfuehren(werteLesen(ordner), { werte: zahlen, gemessen: liste(d.gemessen), geloest: liste(d.geloest), namen, zeiten });
    jsonSchreiben(path.join(ordner, "werte.json"), { ...neu, stand: new Date().toISOString() });
    letzteAenderung = Date.now();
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
    const d = await druckdatei(ordner, await modellLaden(ordner), { positionen, dreiecke });
    const ziel = path.join(ordner, d.dateiname);
    fs.writeFileSync(ziel, d.inhalt);
    abgleichPlanen(300); // dieselbe Datei geht gleich auch an Jarvis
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
        // Fertige Netze (etwa eine aus Fotos erzeugte Figur), die die Modelldatei mit netzDatei anmeldet.
        if (pfad.startsWith("projekt/netz/")) {
          const name = pfad.slice("projekt/netz/".length);
          if (!/^[^/\\]+\.(stl|obj)$/i.test(name)) return antwort(res, 404, { fehler: "nicht gefunden" });
          return datei(res, ordner, name);
        }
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
          abgleichPlanen(2500); // kurz warten, bis die Eingabe fertig ist, dann an Jarvis weitergeben
          return antwort(res, 200, { ok: true });
        }
        if (pfad === "api/wand") {
          wandSpeichern(JSON.parse(roh.toString("utf8")));
          return antwort(res, 200, await standDaten());
        }
        if (pfad === "api/abgleich") {
          // Vor der Übergabe an PrusaSlicer (und beim Start): jetzt holen, was im Handy eingetragen wurde.
          const d = roh.length ? JSON.parse(roh.toString("utf8")) : {};
          if (d && typeof d.werte === "object" && d.werte) werteSpeichern(d);
          const voll = url.searchParams.get("voll") === "1";
          const warte = (ms) => new Promise((r) => setTimeout(r, ms));
          await Promise.race([abgleich.runde(voll ? {} : { nurHolen: true }), warte(voll ? 110000 : 10000)]);
          abgleichPlanen(voll ? 10000 : 300);
          return antwort(res, 200, await standDaten());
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
    abgleichPlanen(1500);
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
    const grenze = abgleich.zustand().aktiv ? LEERLAUF_JARVIS_MS : LEERLAUF_MS;
    if (Date.now() - Math.max(letzterZugriff, letzteAenderung) > grenze) aufraeumen();
  }, 60000).unref?.();
}

if (schalter.has("--helfer")) helfer();
else
  aufrufer().catch((e) => {
    console.error(`FEHLER: ${e.message}`);
    process.exit(1);
  });

/**
 * Am Rechner begonnenes Projekt (ohne DRUCKER-ID): einmal ein Teil im Drucker-Skill von Jarvis anlegen, damit Frank auch
 * dieses Modell im Handy sieht. Der Stand liegt zusätzlich in .jarvis-teil.json (Projektschlüssel, Kennung, abgewählt):
 * Schreibt der Agent auftrag.json ohne drucker_id neu, kommt die Kennung von dort zurück, statt ein zweites Teil anzulegen.
 */
async function teilInJarvis(ordner) {
  const merkDatei = path.join(ordner, ".jarvis-teil.json");
  const merk = jsonLesen(merkDatei, {}) || {};
  if (schalter.has("--ohne-jarvis") && !merk.aus) jsonSchreiben(merkDatei, { ...merk, aus: true });
  if (schalter.has("--ohne-jarvis") || merk.aus || !jarvisAdresse()) return;
  const auftragDatei = path.join(ordner, "auftrag.json");
  let auftrag = {};
  if (fs.existsSync(auftragDatei)) {
    try {
      auftrag = JSON.parse(fs.readFileSync(auftragDatei, "utf8").replace(/^\uFEFF/, ""));
    } catch (e) {
      console.log(`JARVIS: Teil nicht angelegt, auftrag.json ist nicht lesbar (${e.message}). Datei reparieren und seite.mjs erneut starten.`);
      return;
    }
    if (!auftrag || typeof auftrag !== "object" || Array.isArray(auftrag)) {
      console.log("JARVIS: Teil nicht angelegt, auftrag.json enthält kein Objekt.");
      return;
    }
  }
  const schreiben = (id) => {
    const neu = { ...auftrag, drucker_id: id };
    const tmp = `${auftragDatei}.tmp`;
    fs.writeFileSync(tmp, `${JSON.stringify(neu, null, 2)}\n`);
    fs.renameSync(tmp, auftragDatei);
  };
  if ("drucker_id" in auftrag) {
    if (!/^[A-Za-z0-9]{6,40}$/.test(String(auftrag.drucker_id || "").trim())) console.log(`JARVIS: drucker_id in auftrag.json ist ungültig („${auftrag.drucker_id}“). Die DRUCKER-ID aus dem Auftrag eintragen.`);
    return;
  }
  if (merk.drucker_id) {
    schreiben(merk.drucker_id);
    console.log(`JARVIS: drucker_id ${merk.drucker_id} wieder in auftrag.json eingetragen (fehlte nach dem Neuschreiben).`);
    return;
  }
  // Nur ein Lauf legt an: Sperrdatei exklusiv; eine liegen gebliebene Sperre gilt nach zwei Minuten als frei.
  const sperre = path.join(ordner, ".jarvis-teil.lock");
  try {
    if (fs.existsSync(sperre) && Date.now() - fs.statSync(sperre).mtimeMs > 120000) fs.rmSync(sperre, { force: true });
    fs.closeSync(fs.openSync(sperre, "wx"));
  } catch {
    console.log("JARVIS: Ein anderer Start legt das Teil gerade an.");
    return;
  }
  try {
    const projekt = merk.projekt || crypto.randomUUID();
    if (!merk.projekt) jsonSchreiben(merkDatei, { ...merk, projekt });
    const quelle = fs.readFileSync(path.join(ordner, "modell.mjs"), "utf8");
    const name = (/export const name = "((?:[^"\\]|\\.)*)"/.exec(quelle)?.[1] || path.basename(ordner)).replace(/\\"/g, '"');
    const datei = /export const netzDatei = "([^"]+)"/.exec(quelle)?.[1];
    const { daten } = await jarvis("drucker_teil_anlegen", {
      name,
      projekt,
      ordner,
      beschreibung: datei ? `Fertige Datei ${datei}, am Rechner mit dem CAD Skill begonnen.` : "Am Rechner mit dem CAD Skill begonnen.",
    }, { zeitlimit: 60000 });
    const id = String(daten?.drucker_id || "");
    if (!/^[A-Za-z0-9]{6,40}$/.test(id)) throw new Error("Jarvis hat keine DRUCKER-ID geliefert.");
    jsonSchreiben(merkDatei, { ...merk, projekt, drucker_id: id });
    schreiben(id);
    console.log(`JARVIS: Teil „${name}“ im Drucker-Skill angelegt (DRUCKER-ID ${id}).`);
  } catch (e) {
    const grund = /gibt es nicht|unbekannt/i.test(e.message) && /Werkzeug|drucker_teil_anlegen/.test(e.message) ? "Jarvis auf dem Handy ist zu alt (Werkzeug drucker_teil_anlegen fehlt)." : e.message;
    console.log(`JARVIS: Teil nicht angelegt. ${grund} Beim nächsten Start von seite.mjs wird es erneut versucht (ohne doppeltes Teil).`);
  } finally {
    fs.rmSync(sperre, { force: true });
  }
}
