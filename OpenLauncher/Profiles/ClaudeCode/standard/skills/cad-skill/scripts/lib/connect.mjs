// Prusa Connect: Drucker (Modell, Düse, geladenes Material) und Materiallager lesen, nur lesend.
// Angemeldet wird über die Anmeldung von PrusaSlicer (Token im macOS-Schlüsselbund). Nie ein Passwort.
// Ohne gültige Anmeldung gilt der zuletzt gespeicherte Stand aus ~/.cad-skill/connect.json.
import { execFile } from "node:child_process";
import path from "node:path";
import { jsonLesen, jsonSchreiben, laeuft, MERKORDNER } from "./prusa.mjs";

const DIENST = "PrusaSlicer/PrusaAccount/tokens";
const REST = "https://connect.prusa3d.com";
const GRAPHQL = "https://connect-api.prusa3d.com/graphql";
const KOPF = { "User-Agent": "Mozilla/5.0 (Macintosh) cad-skill", Origin: "https://connect.prusa3d.com", Accept: "application/json" };
export const CONNECT_DATEI = path.join(MERKORDNER, "connect.json");
// Ein gescheiterter Erneuerungsversuch wird gemerkt, damit nicht jeder Aufruf erneut 25 s wartet.
const SPERRE = path.join(MERKORDNER, "connect-sperre.json");
const SPERRZEIT = 30 * 60 * 1000;

/** Führt ein Programm aus: { out, err, code, abgelaufen }. */
function befehl(prog, argumente, zeitlimit = 8000) {
  return new Promise((ok) =>
    execFile(prog, argumente, { timeout: zeitlimit }, (e, out, err) =>
      ok({ out: String(out || ""), err: String(err || ""), code: e ? (e.code ?? 1) : 0, abgelaufen: Boolean(e?.killed) }),
    ),
  );
}

/** Token aus dem Schlüsselbund: { token: { zugang, ablauf } | null, grund }. Nur macOS. */
async function tokenLesen() {
  if (process.platform !== "darwin") return { token: null, grund: "Prusa Connect wird nur am Mac direkt gelesen" };
  const r = await befehl("security", ["find-generic-password", "-s", DIENST, "-w"]);
  if (r.abgelaufen) return { token: null, grund: "der Schlüsselbund wartet auf eine Freigabe (am Mac einmal „Immer erlauben“ klicken)" };
  if (r.code !== 0) {
    if (/could not be found/i.test(r.err)) return { token: null, grund: "PrusaSlicer ist nicht bei Prusa Connect angemeldet" };
    return { token: null, grund: `Schlüsselbund-Zugriff nicht möglich (${r.err.trim() || `Code ${r.code}`})` };
  }
  const teile = r.out.trim().split("|");
  if (!teile[0]?.startsWith("eyJ")) return { token: null, grund: "die Anmeldung von PrusaSlicer hat ein unbekanntes Format" };
  // Ablauf zuerst aus dem Token selbst (exp), das dritte Feld nur als plausibler Rückfall.
  let ablauf = 0;
  try {
    ablauf = Number(JSON.parse(Buffer.from(teile[0].split(".")[1], "base64url").toString()).exp) || 0;
  } catch {}
  const feld = Number(teile[2]);
  if (!ablauf && feld > 1e9 && feld < 1e11) ablauf = feld;
  return { token: { zugang: teile[0], ablauf }, grund: "" };
}

const gueltig = (t) => Boolean(t) && t.ablauf * 1000 > Date.now() + 60000;

/** PID von PrusaSlicer oder null. */
async function slicerPid() {
  const r = await befehl("pgrep", ["-x", "PrusaSlicer"]);
  return r.code === 0 ? r.out.trim().split(/\s+/)[0] || null : null;
}

/**
 * Gültiges Token holen. Ist es abgelaufen, erneuert PrusaSlicer es selbst: unsichtbar starten, warten,
 * danach nur die selbst gestartete Instanz beenden. Liefert { token, grund }.
 */
async function token() {
  let { token: t, grund } = await tokenLesen();
  if (gueltig(t)) return { token: t, grund: "" };
  if (!t) return { token: null, grund };
  const sperre = jsonLesen(SPERRE);
  if (sperre?.zeit && Date.now() - sperre.zeit < SPERRZEIT) return { token: null, grund: "die Anmeldung von PrusaSlicer ist abgelaufen und ließ sich vor Kurzem nicht erneuern" };
  const lief = await laeuft();
  let eigenePid = null;
  if (!lief) {
    await befehl("open", ["-g", "-j", "-a", "PrusaSlicer"]);
    for (let i = 0; i < 5 && !eigenePid; i++) {
      await new Promise((r) => setTimeout(r, 500));
      eigenePid = await slicerPid();
    }
  }
  for (let i = 0; i < 25 && !gueltig(t); i++) {
    await new Promise((r) => setTimeout(r, 1000));
    t = (await tokenLesen()).token;
  }
  // Nur die eigene, unsichtbar gestartete Instanz beenden; ein von Frank geöffnetes Fenster bleibt.
  if (eigenePid) await befehl("kill", ["-TERM", eigenePid]);
  if (gueltig(t)) return { token: t, grund: "" };
  jsonSchreiben(SPERRE, { zeit: Date.now() });
  return { token: null, grund: "die Anmeldung von PrusaSlicer ist abgelaufen und PrusaSlicer hat sie nicht erneuert (PrusaSlicer einmal öffnen und angemeldet lassen)" };
}

async function abruf(url, t, body) {
  const antwort = await fetch(url, {
    method: body ? "POST" : "GET",
    headers: { ...KOPF, Authorization: `Bearer ${t.zugang}`, ...(body ? { "Content-Type": "application/json" } : {}) },
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(15000),
  });
  if (!antwort.ok) throw new Error(`Prusa Connect antwortet ${antwort.status}`);
  const daten = await antwort.json();
  if (daten.errors?.length) throw new Error(`Prusa Connect: ${daten.errors[0].message}`);
  return daten;
}

const LAGER = `query($o: String!, $after: String) { warehouse { materials(organizationId: $o, first: 100, after: $after, inStock: true) {
  pageInfo { hasNextPage endCursor }
  nodes { spoolCount totalRemainingWeight material { uuid name type class abbreviation brand { name }
    properties { minPrintTemperature maxPrintTemperature hardnessShoreA hardnessShoreD minNozzleDiameter } } } } } }`;

const SPULEN = `query($o: String!, $after: String) { warehouse { items(organizationId: $o, first: 100, after: $after) {
  pageInfo { hasNextPage endCursor } nodes { remainingWeight empty archived materialUuid } } } }`;

/** Alle Seiten einer GraphQL-Liste unter warehouse.<feld> lesen. */
async function alleSeiten(t, query, org, feld) {
  const knoten = [];
  let after = null;
  do {
    const d = await abruf(GRAPHQL, t, { query, variables: { o: org, after } });
    const liste = d.data?.warehouse?.[feld];
    if (!liste) break;
    knoten.push(...(liste.nodes || []));
    after = liste.pageInfo?.hasNextPage ? liste.pageInfo.endCursor : null;
  } while (after);
  return knoten;
}

const janein = (w) => (typeof w === "boolean" ? w : null);

async function frischLesen(t) {
  const { printers = [] } = await abruf(`${REST}/app/printers`, t);
  const drucker = printers.map((p) => {
    const werkzeuge = Object.values(p.tools || {});
    const werkzeug = werkzeuge.find((w) => w.active) || werkzeuge[0] || null;
    return {
      name: p.name,
      modell: p.printer_model,
      typ: p.printer_type_name,
      duese: werkzeug?.nozzle_diameter ?? p.nozzle_diameter ?? null,
      // Fehlt die Angabe, bleibt sie unbekannt (null) statt „nein“.
      high_flow: janein(werkzeug?.high_flow ?? p.high_flow),
      gehaertet: janein(werkzeug?.hardened ?? p.hardened),
      geladen: werkzeug?.material || p.filament?.material || null,
      zustand: p.printer_state || p.connect_state || null,
    };
  });
  // Das Lager je Organisation für sich: ein Fehler dort kostet nicht die Druckerdaten.
  let lager = [];
  let lagerFehler = "";
  try {
    const ich = await abruf(GRAPHQL, t, { query: "query { authorization { me { organizations { id } } } }" });
    for (const org of ich.data?.authorization?.me?.organizations || []) {
      try {
        const materialien = await alleSeiten(t, LAGER, org.id, "materials");
        let groesste = new Map();
        try {
          for (const s of await alleSeiten(t, SPULEN, org.id, "items")) {
            if (s.archived || s.empty || !s.materialUuid) continue;
            groesste.set(s.materialUuid, Math.max(groesste.get(s.materialUuid) || 0, Number(s.remainingWeight) || 0));
          }
        } catch {
          groesste = new Map();
        }
        for (const n of materialien) {
          if (!n?.material) continue;
          lager.push({
            marke: n.material.brand?.name || "",
            name: n.material.name,
            typ: n.material.type || n.material.abbreviation || "",
            spulen: n.spoolCount,
            rest_g: n.totalRemainingWeight,
            groesste_spule_g: groesste.has(n.material.uuid) ? groesste.get(n.material.uuid) : null,
            eigenschaften: n.material.properties || {},
          });
        }
      } catch (e) {
        lagerFehler = e.message;
      }
    }
  } catch (e) {
    lagerFehler = e.message;
  }
  return { stand: new Date().toISOString(), drucker, lager, lager_gelesen: !lagerFehler || lager.length > 0, lagerFehler };
}

/**
 * Drucker und Lager aus Prusa Connect. Liefert { stand, drucker, lager, lager_gelesen, frisch, grund }.
 * Wirft nie: ohne Verbindung kommt der gespeicherte Stand (frisch: false) oder ein leerer Stand mit stand: null.
 */
export async function connectLesen() {
  const roh = jsonLesen(CONNECT_DATEI);
  const alt =
    roh && typeof roh === "object" && roh.stand
      ? { ...roh, drucker: Array.isArray(roh.drucker) ? roh.drucker : [], lager: Array.isArray(roh.lager) ? roh.lager : [], lager_gelesen: roh.lager_gelesen !== false }
      : null;
  let grund = "";
  try {
    const { token: t, grund: g } = await token();
    if (t) {
      const neu = await frischLesen(t);
      // Lager nicht lesbar: das zuletzt gelesene Lager behalten statt es zu verlieren.
      if (!neu.lager_gelesen && alt?.lager_gelesen) Object.assign(neu, { lager: alt.lager, lager_gelesen: true, lager_stand: alt.lager_stand || alt.stand });
      jsonSchreiben(CONNECT_DATEI, neu);
      return { ...neu, frisch: true, grund: neu.lagerFehler ? `Lager: ${neu.lagerFehler}` : "" };
    }
    grund = g;
  } catch (e) {
    grund = e.message;
  }
  return alt ? { ...alt, frisch: false, grund } : { stand: null, drucker: [], lager: [], lager_gelesen: false, frisch: false, grund };
}

/** Düsenvariante in PrusaSlicer-Schreibweise (0.4, HF0.4) aus den Connect-Daten, nur wenn eindeutig. */
export function dueseAus(drucker, varianten) {
  if (!drucker || drucker.duese == null || typeof drucker.high_flow !== "boolean") return null;
  const d = String(Number(drucker.duese));
  const variante = drucker.high_flow ? `HF${d}` : d;
  return varianten.includes(variante) ? variante : null;
}

/** Warum eine Spule mit dieser Düse nicht druckbar ist, sonst "". */
export function nichtDruckbar(spule, drucker) {
  const min = Number(spule.eigenschaften?.minNozzleDiameter);
  if (drucker?.duese != null && min && min > Number(drucker.duese)) return `braucht mindestens ${min} mm Düse`;
  const text = `${spule.name} ${spule.typ}`;
  if (/\b(CF|GF)\b|carbon|glass|glas/i.test(text) && drucker?.gehaertet === false) return "Faser-Material, Düse nicht gehärtet";
  return "";
}

const woerterVon = (text) => text.toLowerCase().split(/[^a-z0-9+%]+/).filter(Boolean);

/** Passendes Filamentprofil für eine Lagerspule: Marke + längster passender Name, sonst Generic + Typ. */
export function filamentprofilFuer(spule, filamente) {
  const woerter = new Set(woerterVon(`${spule.name} ${spule.typ}`));
  const passend = (marke) =>
    filamente
      .filter((f) => f.toLowerCase().startsWith(`${marke.toLowerCase()} `))
      .map((f) => ({ f, rest: woerterVon(f.split(" @")[0].slice(marke.length)) }))
      .filter(({ rest }) => rest.length && rest.every((w) => woerter.has(w)))
      .sort((a, b) => b.rest.length - a.rest.length || a.f.length - b.f.length);
  const typ = woerterVon(spule.typ || "").join(" ");
  const treffer = (spule.marke && passend(spule.marke)[0]) || passend("Generic").find(({ rest }) => rest.join(" ") === typ) || passend("Generic")[0];
  return treffer?.f || null;
}
