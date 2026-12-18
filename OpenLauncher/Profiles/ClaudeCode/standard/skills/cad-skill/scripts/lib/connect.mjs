// Prusa Connect: Drucker (Modell, Düse, geladenes Material) und Materiallager lesen, nur lesend.
// Angemeldet wird über die Anmeldung von PrusaSlicer (Token im macOS-Schlüsselbund bzw. in der
// Windows-Anmeldeinformationsverwaltung). Nie ein Passwort. Linux (Hostinger-Server) ist bewusst außen vor.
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

// Windows: PrusaSlicer legt die Anmeldung über wxSecretStore als generische Anmeldeinformation mit dem
// Ziel DIENST ab. Gelesen wird genau dieser Eintrag (CredRead, Typ 1), ausgegeben als Base64 der Rohbytes.
// Exit 3 = nicht vorhanden (1168), Exit 4 = anderer Windows-Fehler (Code auf stderr).
const WINDOWS_LESEN = `$ErrorActionPreference='Stop'
Add-Type -TypeDefinition @"
using System; using System.Runtime.InteropServices;
public static class CadSkillCred {
  [StructLayout(LayoutKind.Sequential, CharSet=CharSet.Unicode)]
  public struct CREDENTIAL { public int Flags; public int Type; public string TargetName; public string Comment;
    public System.Runtime.InteropServices.ComTypes.FILETIME LastWritten; public int CredentialBlobSize; public IntPtr CredentialBlob;
    public int Persist; public int AttributeCount; public IntPtr Attributes; public string TargetAlias; public string UserName; }
  [DllImport("advapi32.dll", CharSet=CharSet.Unicode, SetLastError=true)]
  public static extern bool CredRead(string target, int type, int flags, out IntPtr cred);
  [DllImport("advapi32.dll")] public static extern void CredFree(IntPtr p);
  public static int Fehler;
  public static string Lesen(string ziel) {
    IntPtr p;
    if (!CredRead(ziel, 1, 0, out p)) { Fehler = Marshal.GetLastWin32Error(); return null; }
    try {
      CREDENTIAL c = (CREDENTIAL)Marshal.PtrToStructure(p, typeof(CREDENTIAL));
      if (c.CredentialBlobSize <= 0 || c.CredentialBlob == IntPtr.Zero) { Fehler = 1168; return null; }
      byte[] b = new byte[c.CredentialBlobSize];
      Marshal.Copy(c.CredentialBlob, b, 0, b.Length);
      return Convert.ToBase64String(b);
    } finally { CredFree(p); }
  }
}
"@
$r = [CadSkillCred]::Lesen('${DIENST}')
if ($r) { $r } elseif ([CadSkillCred]::Fehler -eq 1168) { exit 3 } else { [Console]::Error.WriteLine("Windows-Fehler " + [CadSkillCred]::Fehler); exit 4 }`;

/** Rohtext der PrusaSlicer-Anmeldung: { text, grund }. */
async function anmeldungRoh() {
  if (process.platform === "darwin") {
    const r = await befehl("security", ["find-generic-password", "-s", DIENST, "-w"]);
    if (r.abgelaufen) return { text: null, grund: "der Schlüsselbund wartet auf eine Freigabe (am Mac einmal „Immer erlauben“ klicken)" };
    if (r.code !== 0) {
      if (/could not be found/i.test(r.err)) return { text: null, grund: "PrusaSlicer ist nicht bei Prusa Connect angemeldet" };
      return { text: null, grund: `Schlüsselbund-Zugriff nicht möglich (${r.err.trim() || `Code ${r.code}`})` };
    }
    return { text: r.out, grund: "" };
  }
  if (process.platform === "win32") {
    const r = await befehl("powershell.exe", ["-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", WINDOWS_LESEN], 20000);
    if (r.code === 3) return { text: null, grund: "PrusaSlicer ist nicht bei Prusa Connect angemeldet" };
    if (r.code !== 0 || !r.out.trim()) return { text: null, grund: `Windows-Anmeldeinformationen nicht lesbar (${r.err.trim().split("\n")[0] || `Code ${r.code}`})` };
    const roh = Buffer.from(r.out.trim(), "base64");
    // wxSecretStore speichert die Bytes, wie PrusaSlicer sie übergibt (UTF-8); UTF-16 nur, wenn es eindeutig passt.
    const utf8 = roh.toString("utf8");
    const utf16 = roh.toString("utf16le");
    return { text: !utf8.startsWith("eyJ") && utf16.startsWith("eyJ") ? utf16 : utf8, grund: "" };
  }
  return { text: null, grund: "Prusa Connect wird nur am Mac und unter Windows gelesen" };
}

/** Token der PrusaSlicer-Anmeldung: { token: { zugang, ablauf } | null, grund }. */
async function tokenLesen() {
  const { text, grund } = await anmeldungRoh();
  if (!text) return { token: null, grund };
  const teile = text.trim().split("|");
  // Abgemeldet schreibt PrusaSlicer leere Felder („|||“).
  if (!teile[0]) return { token: null, grund: "PrusaSlicer ist nicht bei Prusa Connect angemeldet" };
  if (!teile[0].startsWith("eyJ")) return { token: null, grund: "die Anmeldung von PrusaSlicer hat ein unbekanntes Format" };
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

/** PID von PrusaSlicer oder null (nur macOS, dort startet `open` die Instanz). */
async function slicerPid() {
  const r = await befehl("pgrep", ["-x", "PrusaSlicer"]);
  return r.code === 0 ? r.out.trim().split(/\s+/)[0] || null : null;
}

/** PrusaSlicer unsichtbar starten (nur macOS); liefert die PID der eigenen Instanz oder null. */
async function slicerVerstecktStarten() {
  if (process.platform !== "darwin") return null;
  await befehl("open", ["-g", "-j", "-a", "PrusaSlicer"]);
  for (let i = 0; i < 5; i++) {
    await new Promise((r) => setTimeout(r, 500));
    const pid = await slicerPid();
    if (pid) return pid;
  }
  return null;
}

/**
 * Gültiges Token holen. Ist es abgelaufen, erneuert PrusaSlicer es selbst: am Mac unsichtbar starten, warten,
 * danach nur die selbst gestartete Instanz beenden. Unter Windows lässt sich PrusaSlicer nicht sicher unsichtbar
 * starten und nur hart beenden: dort nie starten, sondern den letzten Stand nehmen. Liefert { token, grund }.
 */
async function token() {
  let { token: t, grund } = await tokenLesen();
  if (gueltig(t)) return { token: t, grund: "" };
  if (!t) return { token: null, grund };
  const sperre = jsonLesen(SPERRE);
  if (sperre?.zeit && Date.now() - sperre.zeit < SPERRZEIT) return { token: null, grund: "die Anmeldung von PrusaSlicer ist abgelaufen und ließ sich vor Kurzem nicht erneuern" };
  if (process.platform !== "darwin") return { token: null, grund: "die Anmeldung von PrusaSlicer ist abgelaufen (PrusaSlicer auf diesem Rechner einmal öffnen, dann erneuert sie sich)" };
  const lief = await laeuft();
  const eigenePid = lief ? null : await slicerVerstecktStarten();
  if (lief || eigenePid) {
    const frist = Date.now() + 25000;
    while (!gueltig(t) && Date.now() < frist) {
      await new Promise((r) => setTimeout(r, 1000));
      t = (await tokenLesen()).token;
    }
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
// Dasselbe mit der eingelegten Spule: Der NFC-Leser im Drucker meldet sie, Connect markiert sie mit loaded und printer.
const SPULEN_EINGELEGT = `query($o: String!, $after: String) { warehouse { items(organizationId: $o, first: 100, after: $after) {
  pageInfo { hasNextPage endCursor } nodes { remainingWeight empty archived materialUuid loaded printer { name } } } } }`;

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
  const eingelegt = new Map(); // Druckername → eingelegte Spulen aus dem Lager (Connect verbindet Spule und Drucker nur über den Namen)
  let nfcGelesen = false;
  try {
    const ich = await abruf(GRAPHQL, t, { query: "query { authorization { me { organizations { id } } } }" });
    for (const org of ich.data?.authorization?.me?.organizations || []) {
      try {
        const materialien = await alleSeiten(t, LAGER, org.id, "materials");
        let groesste = new Map();
        try {
          let spulen;
          try {
            spulen = await alleSeiten(t, SPULEN_EINGELEGT, org.id, "items");
            nfcGelesen = true;
          } catch {
            spulen = await alleSeiten(t, SPULEN, org.id, "items");
          }
          for (const s of spulen) {
            // Je Druckername alle eingelegten Spulen sammeln; mehr als eine gilt später als nicht eindeutig.
            if (s.loaded && s.printer?.name && !s.empty && !s.archived) {
              const rest = Number(s.remainingWeight);
              eingelegt.set(s.printer.name, [...(eingelegt.get(s.printer.name) || []), { materialUuid: s.materialUuid, rest_g: s.remainingWeight != null && Number.isFinite(rest) ? rest : null }]);
            }
            if (s.archived || s.empty || !s.materialUuid) continue;
            groesste.set(s.materialUuid, Math.max(groesste.get(s.materialUuid) || 0, Number(s.remainingWeight) || 0));
          }
        } catch {
          groesste = new Map();
        }
        for (const n of materialien) {
          if (!n?.material) continue;
          lager.push({
            uuid: n.material.uuid,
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
  for (const d of drucker) {
    d.nfc_gelesen = nfcGelesen;
    // Nur eindeutig: ein Drucker mit diesem Namen und genau eine eingelegte Spule dazu.
    const e = eingelegt.get(d.name);
    if (!e) continue;
    if (e.length !== 1 || drucker.filter((x) => x.name === d.name).length !== 1) {
      d.nfc_mehrdeutig = true;
      continue;
    }
    const l = lager.find((x) => x.uuid === e[0].materialUuid);
    if (l) d.eingelegte_spule = { marke: l.marke, name: l.name, typ: l.typ, rest_g: e[0].rest_g, eigenschaften: l.eigenschaften };
    else d.nfc_mehrdeutig = true;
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
