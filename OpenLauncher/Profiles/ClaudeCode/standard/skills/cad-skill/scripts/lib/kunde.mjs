// Einstellungskunde: was die installierte PrusaSlicer-Fassung selbst über jede ihrer Druckeinstellungen sagt
// (Beschreibung, erlaubte Werte, Einheit). Quelle ist „--help-fff“, damit das Wissen nach jedem Update von selbst stimmt.
import path from "node:path";
import { cli, jsonLesen, jsonSchreiben, MERKORDNER, version } from "./prusa.mjs";

/** Liest die Hilfe in { schluessel: { gruppe, text, werte } }; `werte` nur bei Auswahl-Einstellungen. */
export function hilfeLesen(hilfe) {
  const kunde = {};
  let gruppe = "", namen = [], text = [];
  const ablegen = () => {
    if (!namen.length) return;
    const t = text.join(" ").replace(/\s+/g, " ").trim();
    const auswahl = /\(([^()]*?); default: [^()]*\)$/.exec(t);
    const eintrag = { gruppe, text: t, ...(auswahl ? { werte: auswahl[1].split(",").map((w) => w.trim()).filter(Boolean) } : {}) };
    for (const n of namen) kunde[n] = eintrag;
    namen = [];
    text = [];
  };
  for (const z of hilfe.split(/\r?\n/)) {
    const kopf = /^ (?:-\w, )?(--[\w-]+(?:, --[\w-]+)*)(?: [A-Z][A-Z0-9,%]*)?(?:\s{2,}(.*))?$/.exec(z);
    if (kopf) {
      ablegen();
      namen = kopf[1].split(", ").map((n) => n.slice(2).replace(/-/g, "_"));
      text = kopf[2] ? [kopf[2]] : [];
    } else if (/^\S.*:$/.test(z)) {
      ablegen();
      gruppe = z.slice(0, -1);
    } else if (/^\s{8,}\S/.test(z)) text.push(z.trim());
  }
  ablegen();
  return kunde;
}

let gemerkt = null;
/** Kunde der installierten Fassung, je Fassung einmal gelesen und zwischengespeichert. */
export async function kunde() {
  if (gemerkt) return gemerkt;
  const datei = path.join(MERKORDNER, "cache", `kunde-${await version()}.json`);
  gemerkt = jsonLesen(datei);
  if (!gemerkt) {
    gemerkt = hilfeLesen((await cli(["--help-fff"])).stdout);
    if (Object.keys(gemerkt).length > 50) jsonSchreiben(datei, gemerkt);
  }
  return gemerkt;
}

const ZAHL = /^-?\d*\.?\d+%?$/;

/**
 * Prüft eigene Werte gegen die installierte Fassung, bevor sie in die Druckdatei gehen: PrusaSlicer selbst ersetzt einen
 * falschen Wert dort still durch seine Vorgabe. `vorhanden` sind die Werte des Profils. Liefert die Gründe als Liste.
 */
export function wertePruefen(eigene, vorhanden, k) {
  const gruende = [];
  for (const [name, roh] of Object.entries(eigene)) {
    const wert = typeof roh === "boolean" ? (roh ? "1" : "0") : String(roh).trim();
    const alt = String(vorhanden.get(name) ?? "");
    const erlaubt = k[name]?.werte;
    if (erlaubt?.length > 1 && erlaubt.includes(alt)) {
      if (!erlaubt.includes(wert)) gruende.push(`${name} = ${wert}: erlaubt sind ${erlaubt.join(", ")}`);
    } else if (ZAHL.test(alt) && !ZAHL.test(wert)) gruende.push(`${name} = ${wert}: erwartet wird eine Zahl wie ${alt} (Punkt statt Komma, PrusaSlicer läse 2,5 als 2)`);
  }
  return gruende;
}
