// Probeschnitt: slict die Druckdatei ohne Oberfläche und liest aus dem G-Code Druckzeit, Filament, Kosten
// und die wirklich gedruckten Schichtdicken. Benutzt von pruefen.mjs und vom Helfer der Seite.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { dreimf } from "./dreimf.mjs";
import { bettAus, cli, version } from "./prusa.mjs";

/** Druckzeit aus PrusaSlicer („1h 3m 20s“) in Minuten. */
function minuten(text) {
  const e = { d: 1440, h: 60, m: 1, s: 1 / 60 };
  return [...String(text || "").matchAll(/(\d+)([dhms])/g)].reduce((s, [, n, k]) => s + Number(n) * e[k], 0);
}

/** Druckzeit gut lesbar: „43 min“, „5 h 12 min“, „1 Tag 3 h“. */
export function zeitText(min) {
  if (!(min > 0)) return "unbekannt";
  const m = Math.max(1, Math.round(min));
  if (m < 60) return `${m} min`;
  if (m < 1440) return `${Math.floor(m / 60)} h ${m % 60} min`;
  return `${Math.floor(m / 1440)} ${m < 2880 ? "Tag" : "Tage"} ${Math.round((m % 1440) / 60)} h`;
}

/**
 * Slict ein Netz mit fertigen Einstellungen (`cfg` aus einstellungenErzeugen). Liefert minuten, gramm, kosten (Preis des
 * Filamentprofils), hoehen (dickste Lage je Linienart ab der zweiten Schicht), anteil(art) und deckHoehen.
 */
export async function probeschnitt({ name, netz, cfg, zeitlimit = 300000 }) {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), "cad-skill-"));
  try {
    const probe = path.join(tmp, "probe.3mf"), gcode = path.join(tmp, "probe.gcode");
    const text = cfg.text.replace(/^binary_gcode = .*$/m, "binary_gcode = 0");
    fs.writeFileSync(probe, dreimf({ name, positionen: netz.positionen, dreiecke: netz.dreiecke, bettMitte: bettAus(cfg.werte).mitte, einstellungenIni: text, fassung: await version() }));
    await cli(["--export-gcode", "--output", gcode, probe], { zeitlimit });
    return gcodeLesen(fs.readFileSync(gcode, "utf8"), cfg.werte);
  } finally {
    fs.rmSync(tmp, { recursive: true, force: true });
  }
}

export function gcodeLesen(inhalt, werte) {
  const wert = (re) => (inhalt.match(re) || [])[1];
  const einstellung = (k) => wert(new RegExp(`^; ${k} = (.+)$`, "m"))?.trim();
  const hoehen = {}, menge = {}, deck = new Set();
  // PrusaSlicer schreibt ;HEIGHT: nur, wenn sich die Höhe ändert: Die Höhe gilt weiter, auch über einen Typwechsel.
  let typ = "", z = 0, h = 0, gesamt = 0;
  const ersteSchicht = Number(werte.get("first_layer_height")) || Number(werte.get("layer_height")) || 0.2;
  for (const l of inhalt.split("\n")) {
    if (l.startsWith(";TYPE:")) typ = l.slice(6).trim();
    else if (l.startsWith(";Z:")) z = Number(l.slice(3)) || z;
    else if (l.startsWith(";HEIGHT:")) h = Number(l.slice(8)) || h;
    else if (l.startsWith("G1 ") && typ) {
      const e = Number((l.match(/ E(-?[\d.]+)/) || [])[1]);
      if (!(e > 0)) continue;
      // Die erste Schicht hat ihre eigene Höhe und zählt für die Regel nicht.
      if (z > ersteSchicht + 0.001) hoehen[typ] = Math.max(hoehen[typ] || 0, h);
      menge[typ] = (menge[typ] || 0) + e;
      gesamt += e;
      if (typ === "Top solid infill") deck.add(z.toFixed(2));
    }
  }
  const gramm = Number(wert(/^; total filament used \[g\] = ([\d.]+)/m) ?? wert(/^; filament used \[g\] = ([\d.]+)/m));
  const proKilo = parseFloat(werte.get("filament_cost"));
  return {
    minuten: minuten(wert(/^; estimated printing time \(normal mode\) = (.+)$/m)),
    gramm: Number.isFinite(gramm) ? gramm : null,
    kosten: gramm > 0 && proKilo > 0 ? (gramm / 1000) * proKilo : null,
    hoehen,
    anteil: (t) => (gesamt ? (menge[t] || 0) / gesamt : 0),
    deckHoehen: deck.size,
    einstellung,
  };
}
