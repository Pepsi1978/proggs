// Seiten-Dienst auf Franks Server (Container cad-seiten): dieselbe Maß-Seite wie auf dem Rechner (../seite), für jedes Teil unter einer
// festen Adresse. Hier rechnet nichts: Das Modell baut der Browser, Druckzeit und PrusaSlicer übernimmt der Helfer (scripts/seite.mjs)
// auf einem von Franks Rechnern. Projektdateien werden nur gespeichert und an den Browser gegeben, nie auf dem Server ausgeführt.
//
// Port 8090, öffentlich über Caddy:  /cad/<DRUCKER-ID>/<Zugriff>/…   die Seite; der Zugriff ist je Teil geheim und fest
// Port 8091, nur im Docker-Netz:     /intern/…                        für die Helfer, über das Relay (prüft das Geheimnis)
import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import { bedeutung, zusammenfuehren } from "../seite/kern.js";
import { fernUebernehmen } from "../scripts/lib/abgleich.mjs";
import { druckWaehlen, eingabenPruefen, wandWaehlen } from "../scripts/lib/auftrag.mjs";
import { jarvis } from "../scripts/lib/jarvis.mjs";
import { auftragKennung, auspacken, ID, packen, projektKennung, rechenKennung } from "../scripts/lib/paket.mjs";
import { auftragLesen, dateiStand, netzStand, SEITE, SKILL_VERSION, werteLesen } from "../scripts/lib/projekt.mjs";
import { jsonLesen, jsonSchreiben, WAND_VARIANTEN, wandAus } from "../scripts/lib/prusa.mjs";

const DATEN = process.env.CAD_DATEN || "/data";
const ADRESSE = process.env.CAD_ADRESSE || "http://localhost:8090";
const PORT = Number(process.env.PORT) || 8090, PORT_INTERN = Number(process.env.PORT_INTERN) || PORT + 1;
const PAKET_MAX = 120_000_000;

const geheimDatei = path.join(DATEN, ".geheim");
if (!fs.existsSync(geheimDatei)) fs.writeFileSync(geheimDatei, crypto.randomBytes(32).toString("hex"), { mode: 0o600 });
const GEHEIM = fs.readFileSync(geheimDatei, "utf8").trim();
const zugriff = (id) => crypto.createHmac("sha256", GEHEIM).update(id).digest("hex").slice(0, 32);
const adresse = (id) => `${ADRESSE}/cad/${id}/${zugriff(id)}/`;

// Adresse von Jarvis: Das Relay schickt sie bei jedem Aufruf eines Helfers mit.
const jarvisDatei = path.join(DATEN, ".jarvis");
if (fs.existsSync(jarvisDatei)) process.env.CAD_SKILL_JARVIS_URL = fs.readFileSync(jarvisDatei, "utf8").trim();

const ordnerVon = (id) => path.join(DATEN, "teile", id);
const gibtEs = (id) => ID.test(id) && fs.existsSync(path.join(ordnerVon(id), "modell.mjs"));

/** Was nur im Speicher liegt, je Teil. */
const lebendig = new Map();
const leben = (id) => {
  if (!lebendig.has(id)) lebendig.set(id, { nr: Date.now(), fern: Date.now(), wartende: new Set(), helfer: 0, belegt: new Map(), handy: { verbunden: true, meldung: "", zeit: 0 }, handyLauf: null });
  return lebendig.get(id);
};
/** Etwas für die Helfer Neues: wartende Abfragen sofort beantworten. */
const melden = (id) => {
  const l = leben(id);
  l.nr = Math.max(Date.now(), l.nr + 1);
  for (const f of l.wartende) f();
  l.wartende.clear();
};
const zusatzDatei = (id, name) => path.join(ordnerVon(id), name);
const druckstand = (id) => jsonLesen(zusatzDatei(id, ".druckstand.json"), null);
const wunsch = (id) => jsonLesen(zusatzDatei(id, ".wunsch.json"), null);

function werteMischen(id, neu) {
  const o = ordnerVon(id), alt = werteLesen(o), d = zusammenfuehren(alt, neu);
  if (JSON.stringify(d) === JSON.stringify(zusammenfuehren(alt, alt))) return false;
  jsonSchreiben(path.join(o, "werte.json"), { ...d, stand: new Date().toISOString() });
  leben(id).fern++; // auch die Seite auf einem zweiten Gerät übernimmt den Wert; auf der eigenen ist er schon da
  melden(id);
  return true;
}

/** Maße mit dem Drucker-Skill im Handy abgleichen: Neueres holen, eigenes Neueres hinschicken. Läuft je Teil nur einmal zugleich. */
function handyAbgleich(id) {
  const l = leben(id);
  l.handyLauf ??= (async () => {
    try {
      const masse = (druckstand(id)?.masse || []).map((m) => ({ id: m.id, name: m.name, wert: m.wert, ...(m.abgeleitet ? { aus: () => 0 } : {}) }));
      if (!masse.length || !process.env.CAD_SKILL_JARVIS_URL) return;
      const { daten } = await jarvis("drucker_masse_lesen", { drucker_id: id, ohne_rechner: true }, { zeitlimit: 15000 });
      const r = fernUebernehmen({ masse }, daten?.masse, werteLesen(ordnerVon(id)));
      if (r.geaendert.length) werteMischen(id, r.neu);
      const w = werteLesen(ordnerVon(id)), dort = new Map((daten?.masse || []).map((m) => [m.buchstabe, m]));
      const setzen = masse.filter((m) => {
        const d = dort.get(m.id);
        // Ein Buchstabe mit neuer Bedeutung („Alles neu einlesen“) nimmt den alten Wert nie mit; Gleiches geht nicht noch einmal hin.
        if (!d || (w.namen[m.id] != null && bedeutung(w.namen[m.id]) !== bedeutung(m.name)) || bedeutung(d.name) !== bedeutung(m.name)) return false;
        const eigen = m.id in w.werte ? w.werte[m.id] : null;
        if (eigen === (d.wert ?? null) && (eigen === null || w.festgelegt.includes(m.id) === (d.festgelegt === true)) && (!m.aus || w.geloest.includes(m.id) === (d.geloest === true))) return false;
        return (Number(w.zeiten[m.id]) || 0) > (Number(d.zeit) || 0) && (!m.aus || w.geloest.includes(m.id) || d.geloest);
      }).map((m) => ({ buchstabe: m.id, wert: m.id in w.werte ? w.werte[m.id] : null, zeit: w.zeiten[m.id], festgelegt: w.festgelegt.includes(m.id), ...(m.aus ? { geloest: w.geloest.includes(m.id) } : {}) }));
      if (setzen.length) await jarvis("drucker_masse_setzen", { drucker_id: id, setzen, ohne_rechner: true }, { zeitlimit: 15000 });
      l.handy = { verbunden: true, meldung: "", zeit: Date.now() };
    } catch (e) {
      l.handy = { verbunden: false, meldung: e.message, zeit: Date.now() };
    }
  })().finally(() => (l.handyLauf = null));
  return l.handyLauf;
}

/** Sagt dem Handy die Adresse der Seite („Artefakt öffnen“), bis es sie angenommen hat. */
const ohneAdresse = new Set();
async function adresseMelden(id) {
  try {
    await jarvis("drucker_masse_setzen", { drucker_id: id, setzen: [], seite_url: adresse(id), ohne_rechner: true }, { zeitlimit: 15000 });
    jsonSchreiben(zusatzDatei(id, ".gemeldet.json"), { zeit: Date.now() });
    ohneAdresse.delete(id);
  } catch {
    ohneAdresse.add(id);
  }
}
if (fs.existsSync(path.join(DATEN, "teile"))) for (const id of fs.readdirSync(path.join(DATEN, "teile"))) if (gibtEs(id) && !fs.existsSync(zusatzDatei(id, ".gemeldet.json"))) ohneAdresse.add(id);
setInterval(async () => {
  for (const id of [...ohneAdresse].slice(0, 20)) gibtEs(id) ? await adresseMelden(id) : ohneAdresse.delete(id);
}, 120000).unref();

/** Alles, was die Seite anzeigt; dieselben Felder wie standDaten in scripts/seite.mjs. */
function standDaten(id) {
  const o = ordnerVon(id), l = leben(id), auftrag = auftragLesen(o), ds = druckstand(id);
  const vollstaendig = Boolean(auftrag.drucker && auftrag.druckprofil && auftrag.material);
  const frisch = ds?.auftrag === auftragKennung(o), gerechnet = ds?.gerechnet === rechenKennung(o), rechnerDa = Date.now() - l.helfer < 80000;
  const fehler = frisch ? ds.fehler || null : null;
  let fotos = [];
  try {
    fotos = fs.readdirSync(path.join(o, "fotos")).filter((n) => /\.(png|jpe?g|webp|gif)$/i.test(n)).sort();
  } catch {}
  return {
    skillVersion: SKILL_VERSION, fern: true, ordner: "",
    modellStand: `${dateiStand(o, "modell.mjs")}${netzStand(o)}`, auftragStand: dateiStand(o, "auftrag.json"), auftrag,
    // Ohne laufenden Helfer lässt sich nichts neu prüfen: Das macht der Rechner spätestens beim Übergeben an PrusaSlicer.
    druckBereit: vollstaendig && !fehler, druckPrueft: false, druckFehler: fehler,
    bett: ds?.bett || { x: 250, y: 220, z: 270, mitte: [125, 110] }, druck: ds?.druck || null,
    schaetzung: gerechnet || rechnerDa ? ds?.schaetzung || null : null, schaetzungLaeuft: vollstaendig && !fehler && !gerechnet && rechnerDa,
    gespeichert: werteLesen(o), fernZaehler: l.fern,
    jarvis: { aktiv: true, verbunden: l.handy.verbunden, meldung: l.handy.meldung, zeit: l.handy.zeit },
    fotos, wand: { ...wandAus(auftrag), varianten: WAND_VARIANTEN.map(({ id: v, name }) => ({ id: v, name })) },
  };
}

/** Wunsch „An PrusaSlicer senden“: ein Helfer auf dem Rechner führt ihn aus. Wartet auf dessen Antwort. */
async function anPrusaSlicer(id, pc) {
  const zeit = Date.now(), l = leben(id);
  jsonSchreiben(zusatzDatei(id, ".wunsch.json"), { zeit, pc });
  melden(id);
  const da = Date.now() - l.helfer < 80000;
  // Hat ein Rechner den Wunsch übernommen, darf er dauern: Er überträgt vielleicht gerade ein großes Modell.
  while (Date.now() < zeit + (wunsch(id)?.rechner ? 180000 : 40000)) {
    await new Promise((r) => setTimeout(r, 400));
    const w = wunsch(id);
    if (w?.zeit !== zeit) return { ok: false, meldung: "Es wurde inzwischen noch einmal gesendet." };
    if (w.erledigt) return { ok: w.ok === true, meldung: w.meldung };
  }
  // Nicht liegen lassen: Ohne diesen Eintrag übernimmt ihn auch später kein Rechner mehr.
  const uebernommen = wunsch(id)?.rechner;
  fs.rmSync(zusatzDatei(id, ".wunsch.json"), { force: true });
  return { ok: false, meldung: uebernommen ? `${uebernommen} hat angefangen, aber nicht geantwortet. Bitte dort nachsehen, ob PrusaSlicer offen ist.` : da ? "Der Rechner hat nicht rechtzeitig geantwortet. Bitte noch einmal versuchen."
    : "Gerade ist kein Rechner mit PrusaSlicer bereit. Öffne das Artefakt einmal in Jarvis am PC oder Mac, danach klappt es von überall. Deine Maße sind gespeichert." };
}

const TYPEN = { ".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8", ".mjs": "text/javascript; charset=utf-8", ".css": "text/css; charset=utf-8", ".wasm": "application/wasm", ".json": "application/json; charset=utf-8", ".png": "image/png", ".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".webp": "image/webp", ".gif": "image/gif", ".txt": "text/plain; charset=utf-8" };
const antwort = (res, code, daten, kopf = {}) => {
  const body = Buffer.isBuffer(daten) || typeof daten === "string" ? daten : JSON.stringify(daten);
  res.writeHead(code, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff", "X-Robots-Tag": "noindex, nofollow", "Referrer-Policy": "same-origin", ...kopf });
  res.end(body);
};
const nichtGefunden = (res) => antwort(res, 404, { fehler: "nicht gefunden" });
function datei(res, wurzel, relativ, haltbar = false) {
  const ziel = path.resolve(wurzel, relativ);
  if (!ziel.startsWith(wurzel + path.sep)) return nichtGefunden(res);
  fs.stat(ziel, (e, s) => {
    if (e || !s.isFile()) return nichtGefunden(res);
    res.writeHead(200, { "Content-Type": TYPEN[path.extname(ziel).toLowerCase()] || "application/octet-stream", "Content-Length": s.size, "Cache-Control": haltbar ? "private, max-age=86400" : "no-store", "X-Content-Type-Options": "nosniff", "X-Robots-Tag": "noindex, nofollow", "Referrer-Policy": "same-origin" });
    fs.createReadStream(ziel).on("error", () => res.destroy()).pipe(res);
  });
}
const koerper = (req, max) => new Promise((ok, fehler) => {
  const teile = [];
  let n = 0;
  req.on("data", (c) => {
    if ((n += c.length) > max) {
      fehler(Object.assign(new Error("Die Daten sind zu groß."), { code: 413 }));
      req.destroy();
    } else teile.push(c);
  });
  req.on("end", () => ok(Buffer.concat(teile)));
  req.on("error", fehler);
});
const jsonKoerper = async (req, max = 1_000_000) => {
  const d = JSON.parse((await koerper(req, max)).toString("utf8") || "{}");
  if (!d || typeof d !== "object" || Array.isArray(d)) throw Object.assign(new Error("Ungültige Daten."), { code: 400 });
  return d;
};

async function seite(req, res, url, id, pfad) {
  const o = ordnerVon(id), l = leben(id);
  if (req.method === "GET") {
    if (pfad === "") return datei(res, SEITE, "index.html");
    if (pfad === "api/stand") {
      if (url.searchParams.get("aktiv") === "1") {
        if (Date.now() - l.handy.zeit > 8000) handyAbgleich(id);
      }
      return antwort(res, 200, standDaten(id));
    }
    if (pfad === "projekt/modell.mjs") return datei(res, o, "modell.mjs");
    if (pfad.startsWith("projekt/netz/")) return /^[^/\\]+\.(stl|obj)$/i.test(pfad.slice(13)) ? datei(res, o, pfad.slice(13), true) : nichtGefunden(res);
    if (pfad.startsWith("projekt/fotos/")) return datei(res, path.join(o, "fotos"), pfad.slice(14), true);
    return datei(res, SEITE, pfad, pfad.startsWith("vendor/"));
  }
  if (req.method !== "POST") return nichtGefunden(res);
  if (req.headers.origin && req.headers.origin !== new URL(ADRESSE).origin) return antwort(res, 403, { fehler: "nicht erlaubt" });
  if (pfad === "api/werte") {
    werteMischen(id, eingabenPruefen(await jsonKoerper(req)));
    handyAbgleich(id);
    return antwort(res, 200, { ok: true });
  }
  if (pfad === "api/wand" || pfad === "api/druck") {
    const d = await jsonKoerper(req), ds = druckstand(id), auftrag = auftragLesen(o);
    jsonSchreiben(path.join(o, "auftrag.json"), pfad === "api/wand" ? wandWaehlen(auftrag, d) : druckWaehlen(auftrag, d, ds?.druck?.profile));
    if (ds?.druck && pfad === "api/druck") {
      // Bis der Rechner nachgeprüft hat, zeigt die Seite schon die neue Wahl.
      if (["aus", "auto", "bett"].includes(d.stuetzen)) ds.druck.stuetzen = d.stuetzen;
      if (Number.isFinite(d.rand)) ds.druck.rand = d.rand;
      jsonSchreiben(zusatzDatei(id, ".druckstand.json"), ds);
    }
    melden(id);
    return antwort(res, 200, standDaten(id));
  }
  if (pfad === "api/abgleich") {
    const d = await jsonKoerper(req);
    if (d.werte) werteMischen(id, eingabenPruefen(d));
    await Promise.race([handyAbgleich(id), new Promise((r) => setTimeout(r, 8000))]);
    return antwort(res, 200, standDaten(id));
  }
  if (pfad === "api/senden") {
    werteMischen(id, eingabenPruefen(await jsonKoerper(req)));
    let pc = "";
    try {
      pc = (new URL(req.headers.referer).searchParams.get("pc") || "").slice(0, 80);
    } catch {}
    return antwort(res, 200, await anPrusaSlicer(id, pc));
  }
  return nichtGefunden(res);
}

async function intern(req, res, url, teile) {
  const jarvisUrl = req.headers["x-jarvis-adresse"];
  if (jarvisUrl && jarvisUrl !== process.env.CAD_SKILL_JARVIS_URL) {
    const vorher = process.env.CAD_SKILL_JARVIS_URL;
    process.env.CAD_SKILL_JARVIS_URL = jarvisUrl;
    fs.writeFileSync(jarvisDatei, jarvisUrl, { mode: 0o600 });
    // jarvis.mjs merkt sich die erste Adresse: nach einem Wechsel frisch starten (Docker startet neu).
    if (vorher) setTimeout(() => process.exit(0), 1500);
  }
  const [art, id, was] = teile;
  if (art !== "projekt" || !ID.test(id || "")) return nichtGefunden(res);
  const o = ordnerVon(id), grab = path.join(DATEN, "geloescht", id);
  if (req.method === "DELETE" && !was) {
    // Frank hat das Teil am Handy gelöscht: Seite, Fotos und alle früheren Stände verschwinden auch hier. Der Vermerk verhindert, dass ein
    // Rechner, der das Projekt noch hat, es wieder hochlädt.
    fs.mkdirSync(path.dirname(grab), { recursive: true });
    fs.writeFileSync(grab, "");
    fs.rmSync(o, { recursive: true, force: true });
    ohneAdresse.delete(id);
    melden(id);
    lebendig.delete(id);
    console.log(new Date().toISOString(), `Projekt ${id} gelöscht`);
    return antwort(res, 200, { ok: true });
  }
  if (fs.existsSync(grab)) return antwort(res, 410, { fehlt: true, geloescht: true, fehler: "Dieses Teil wurde am Handy gelöscht." });
  if (req.method === "PUT" && was === "paket") {
    const paket = await koerper(req, PAKET_MAX), q = url.searchParams;
    const hier = gibtEs(id) ? projektKennung(o).kennung : "";
    if (hier && hier !== q.get("erwartet") && hier !== q.get("kennung")) return antwort(res, 409, { fehler: "Ein anderer Rechner hat dieses Projekt inzwischen geändert; es wurde nichts ersetzt." });
    const zeit = (n) => Math.min(Number(q.get(n)) || Date.now(), Date.now());
    auspacken(o, paket, { form: zeit("form"), auftrag: zeit("auftrag") });
    console.log(new Date().toISOString(), `Projekt ${id} von ${(q.get("rechner") || "?").slice(0, 60)}, ${Math.round(paket.length / 1024)} kB`);
    melden(id);
    if (!fs.existsSync(zusatzDatei(id, ".gemeldet.json"))) adresseMelden(id);
    return antwort(res, 200, { ok: true, url: adresse(id) });
  }
  if (!gibtEs(id)) return antwort(res, 404, { fehlt: true });
  const l = leben(id);
  if (req.method === "GET" && !was) {
    const seit = Number(url.searchParams.get("seit")) || 0, warte = Math.min(Number(url.searchParams.get("warte")) || 0, 55);
    if (warte) {
      l.helfer = Date.now();
      if (seit === l.nr) await new Promise((ok) => {
        const uhr = setTimeout(fertig, warte * 1000);
        function fertig() {
          clearTimeout(uhr);
          l.wartende.delete(fertig);
          ok();
        }
        l.wartende.add(fertig);
        res.on("close", fertig);
      });
    }
    if (!gibtEs(id)) return antwort(res, 404, { fehlt: true });
    const w = wunsch(id);
    return antwort(res, 200, { nr: l.nr, ...projektKennung(o), werte: werteLesen(o), wunsch: w && !w.erledigt ? w : null, url: adresse(id) });
  }
  if (req.method === "GET" && was === "paket") return antwort(res, 200, packen(o), { "Content-Type": "application/octet-stream", "X-Stand": `${projektKennung(o).form.stand},${projektKennung(o).auftrag.stand}` });
  if (req.method === "POST" && was === "werte") {
    werteMischen(id, eingabenPruefen(await jsonKoerper(req)));
    return antwort(res, 200, { ok: true });
  }
  if (req.method === "POST" && was === "druckstand") {
    const d = await jsonKoerper(req), alt = druckstand(id);
    // Ein Rechner ohne eingerichteten Drucker verdrängt nie den guten Stand eines anderen; nur die Maße gelten auch von ihm.
    const schlechter = alt && alt.rechner !== d.rechner && alt.druck && !alt.fehler && (d.fehler || !d.druck);
    jsonSchreiben(zusatzDatei(id, ".druckstand.json"), schlechter ? { ...alt, name: d.name, masse: d.masse } : d);
    return antwort(res, 200, { ok: true });
  }
  if (req.method === "POST" && was === "beanspruchen") {
    // Genau ein Rechner führt einen Wunsch aus („An PrusaSlicer senden“ hier, „In PrusaSlicer öffnen“ am Handy): der erste, der fragt.
    const d = await jsonKoerper(req), rechner = String(d.rechner || "?").slice(0, 60);
    if (d.art === "handy") {
      const schluessel = Number(d.zeit), frei = !l.belegt.has(schluessel);
      if (frei) l.belegt.set(schluessel, rechner);
      if (l.belegt.size > 50) l.belegt.delete(l.belegt.keys().next().value);
      return antwort(res, 200, { ok: frei });
    }
    const w = wunsch(id), frei = Boolean(w) && w.zeit === d.zeit && !w.rechner && !w.erledigt;
    if (frei) jsonSchreiben(zusatzDatei(id, ".wunsch.json"), { ...w, rechner });
    return antwort(res, 200, { ok: frei });
  }
  if (req.method === "POST" && was === "erledigt") {
    const d = await jsonKoerper(req), w = wunsch(id);
    if (w && w.zeit === d.zeit) jsonSchreiben(zusatzDatei(id, ".wunsch.json"), { ...w, erledigt: true, ok: d.ok === true, meldung: String(d.meldung || "").slice(0, 400) });
    return antwort(res, 200, { ok: true });
  }
  return nichtGefunden(res);
}

/** Der Pfad genau wie angefragt: „//cad/…“ darf nie als Rechnername gelesen werden. */
const pfadTeile = (req) => {
  const [weg] = String(req.url).split("?");
  if (!weg.startsWith("/") || weg.includes("//") || weg.includes("\\")) return null;
  return { url: new URL(`http://cad${req.url}`), teile: weg.split("/").slice(1).map(decodeURIComponent) };
};
const dienst = (behandle) => http.createServer(async (req, res) => {
  try {
    const p = pfadTeile(req);
    if (!p) return nichtGefunden(res);
    await behandle(req, res, p.url, p.teile);
  } catch (e) {
    console.error(new Date().toISOString(), req.method, e.message);
    if (!res.headersSent) antwort(res, e.code === 413 ? 413 : e.code === 400 || e instanceof SyntaxError || e instanceof URIError ? 400 : 500, { fehler: e.message });
  }
});

dienst(async (req, res, url, [bereich, id, z, ...rest]) => {
  if (bereich !== "cad" || !gibtEs(id || "") || !/^[0-9a-f]{32}$/.test(z || "") || !crypto.timingSafeEqual(Buffer.from(z), Buffer.from(zugriff(id)))) return nichtGefunden(res);
  if (!rest.length) return antwort(res, 302, "", { Location: `/cad/${id}/${z}/${url.search}` });
  return seite(req, res, url, id, rest.join("/"));
}).listen(PORT, () => console.log(new Date().toISOString(), `CAD-Seiten ${SKILL_VERSION} auf Port ${PORT}`));

// Eigener Port: Caddy kennt ihn nicht, von außen führt also kein Pfad hierher.
dienst(async (req, res, url, [bereich, ...teile]) => {
  if (bereich === "lebt") return antwort(res, 200, { fassung: SKILL_VERSION });
  return bereich === "intern" ? intern(req, res, url, teile) : nichtGefunden(res);
}).listen(PORT_INTERN, () => console.log(new Date().toISOString(), `Helfer-Zugang auf Port ${PORT_INTERN}`));
process.on("SIGTERM", () => process.exit(0));
