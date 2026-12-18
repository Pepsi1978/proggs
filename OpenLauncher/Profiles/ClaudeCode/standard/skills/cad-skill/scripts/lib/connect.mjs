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

function befehl(prog, argumente, zeitlimit = 8000) {
  return new Promise((ok) => execFile(prog, argumente, { timeout: zeitlimit }, (e, out) => ok(e ? null : String(out))));
}

/** Token aus dem Schlüsselbund: { zugang, ablauf } oder null. Nur macOS. */
async function tokenLesen() {
  if (process.platform !== "darwin") return null;
  const roh = await befehl("security", ["find-generic-password", "-s", DIENST, "-w"]);
  if (!roh) return null;
  const teile = roh.trim().split("|");
  if (!teile[0]?.startsWith("eyJ")) return null;
  let ablauf = Number(teile[2]) || 0;
  if (!ablauf) {
    try {
      ablauf = JSON.parse(Buffer.from(teile[0].split(".")[1], "base64url").toString()).exp || 0;
    } catch {}
  }
  return { zugang: teile[0], ablauf };
}

const gueltig = (t) => t && t.ablauf * 1000 > Date.now() + 60000;

/** Gültiges Token holen. Ist es abgelaufen, erneuert PrusaSlicer es selbst: kurz unsichtbar starten und warten. */
async function token() {
  let t = await tokenLesen();
  if (gueltig(t) || process.platform !== "darwin" || !t) return gueltig(t) ? t : null;
  const lief = await laeuft();
  if (!lief) await befehl("open", ["-g", "-j", "-a", "PrusaSlicer"]);
  for (let i = 0; i < 25 && !gueltig(t); i++) {
    await new Promise((r) => setTimeout(r, 1000));
    t = await tokenLesen();
  }
  if (!lief) await befehl("osascript", ["-e", 'quit app "PrusaSlicer"']);
  return gueltig(t) ? t : null;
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
  nodes { spoolCount totalRemainingWeight material { name type class abbreviation brand { name }
    properties { minPrintTemperature maxPrintTemperature hardnessShoreA hardnessShoreD minNozzleDiameter } } } } } }`;

async function frischLesen(t) {
  const { printers = [] } = await abruf(`${REST}/app/printers`, t);
  const drucker = printers.map((p) => {
    const werkzeug = Object.values(p.tools || {}).find((w) => w.active) || Object.values(p.tools || {})[0] || {};
    return {
      name: p.name,
      modell: p.printer_model,
      typ: p.printer_type_name,
      duese: werkzeug.nozzle_diameter ?? p.nozzle_diameter ?? null,
      high_flow: Boolean(werkzeug.high_flow),
      gehaertet: Boolean(werkzeug.hardened),
      geladen: werkzeug.material || p.filament?.material || null,
      zustand: p.printer_state || p.connect_state || null,
    };
  });
  const ich = await abruf(GRAPHQL, t, { query: "query { authorization { me { organizations { id } } } }" });
  const lager = [];
  for (const org of ich.data?.authorization?.me?.organizations || []) {
    let after = null;
    do {
      const d = await abruf(GRAPHQL, t, { query: LAGER, variables: { o: org.id, after } });
      const m = d.data.warehouse.materials;
      for (const n of m.nodes) {
        lager.push({
          marke: n.material.brand?.name || "",
          name: n.material.name,
          typ: n.material.type || n.material.abbreviation || "",
          spulen: n.spoolCount,
          rest_g: n.totalRemainingWeight,
          eigenschaften: n.material.properties || {},
        });
      }
      after = m.pageInfo.hasNextPage ? m.pageInfo.endCursor : null;
    } while (after);
  }
  return { stand: new Date().toISOString(), drucker, lager };
}

/**
 * Drucker und Lager aus Prusa Connect. Liefert { stand, drucker, lager, frisch, grund }.
 * Wirft nie: ohne Verbindung kommt der gespeicherte Stand (frisch: false) oder null.
 */
export async function connectLesen() {
  const alt = jsonLesen(CONNECT_DATEI);
  let grund = "";
  try {
    const t = await token();
    if (t) {
      const neu = await frischLesen(t);
      jsonSchreiben(CONNECT_DATEI, neu);
      return { ...neu, frisch: true };
    }
    grund = process.platform === "darwin" ? "PrusaSlicer ist nicht bei Prusa Connect angemeldet" : "Prusa Connect wird nur am Mac direkt gelesen";
  } catch (e) {
    grund = e.message;
  }
  return alt ? { ...alt, frisch: false, grund } : { stand: null, drucker: [], lager: [], frisch: false, grund };
}

/** Düsenvariante in PrusaSlicer-Schreibweise (0.4, HF0.4) aus den Connect-Daten, falls es sie gibt. */
export function dueseAus(drucker, varianten) {
  if (!drucker || drucker.duese == null) return null;
  const d = String(Number(drucker.duese));
  const kandidaten = drucker.high_flow ? [`HF${d}`] : [d];
  return kandidaten.find((k) => varianten.includes(k)) || null;
}

/** Passendes Filamentprofil für eine Lagerspule: Marke + längster passender Name, sonst Generic + Typ. */
export function filamentprofilFuer(spule, filamente) {
  const text = `${spule.name} ${spule.typ}`.toLowerCase();
  const woerter = new Set(text.split(/[^a-z0-9+%]+/).filter(Boolean));
  const passend = (marke) =>
    filamente
      .filter((f) => f.toLowerCase().startsWith(`${marke.toLowerCase()} `))
      .map((f) => ({ f, rest: f.split(" @")[0].slice(marke.length).trim().toLowerCase() }))
      .filter(({ rest }) => rest && rest.split(/\s+/).every((w) => woerter.has(w)))
      .sort((a, b) => b.rest.length - a.rest.length || a.f.length - b.f.length);
  const treffer = (spule.marke && passend(spule.marke)[0]) || passend("Generic").find(({ rest }) => rest === spule.typ.toLowerCase()) || passend("Generic")[0];
  return treffer?.f || null;
}
