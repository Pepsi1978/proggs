#!/usr/bin/env node
// Prüft ein Projekt ohne Browser: Modell bauen, Maße und Maßlinien abgleichen, Symmetrie erkennen,
// Vorschau zeichnen, Druckeinstellungen gegen PrusaSlicer prüfen und auf Wunsch probeweise slicen.
//
// Aufruf: node pruefen.mjs <projektordner> [--slicen] [--ohne-bild]
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { eingabenFuer, istAbgeleitet, linienLaenge, linienVon, modellBauen, werteBerechnen, zahlText } from "../seite/kern.js";
import { vorschauPng } from "./lib/bild.mjs";
import { dreimf } from "./lib/dreimf.mjs";
import { auftragLesen, geometrie, kurzname, modellLaden, netzDateien, projektOrdner, werteLesen } from "./lib/projekt.mjs";
import { bettAus, cli, dichteProzent, einstellungenErzeugen, neuesteFassung, version, wandAus } from "./lib/prusa.mjs";

const args = process.argv.slice(2);
const schalter = new Set(args.filter((a) => a.startsWith("--")));
const angabe = args.find((a) => !a.startsWith("--"));

const fehler = [];
const hinweise = [];
const zeile = (t) => console.log(t);

/** Prüft, ob das Netz zu einer Ebene durch seine Mitte spiegelgleich ist. */
function spiegelgleich(netz, achse) {
  const mitte = (netz.min[achse] + netz.max[achse]) / 2;
  const schluessel = (x, y, z) => `${Math.round(x * 50)},${Math.round(y * 50)},${Math.round(z * 50)}`;
  const menge = new Set();
  const p = netz.positionen;
  for (let i = 0; i < p.length; i += 3) menge.add(schluessel(p[i], p[i + 1], p[i + 2]));
  let fehlend = 0;
  for (let i = 0; i < p.length; i += 3) {
    const q = [p[i], p[i + 1], p[i + 2]];
    q[achse] = 2 * mitte - q[achse];
    if (!menge.has(schluessel(q[0], q[1], q[2]))) fehlend++;
  }
  return fehlend <= (p.length / 3) * 0.01;
}

function netzKennung(netz) {
  let s = 0;
  for (let i = 0; i < netz.positionen.length; i++) s += netz.positionen[i] * ((i % 7) + 1);
  return `${netz.positionen.length}:${netz.dreiecke.length}:${s.toFixed(3)}:${netz.volumen.toFixed(3)}`;
}

try {
  const ordner = projektOrdner(angabe);
  const modul = await modellLaden(ordner);
  const wasm = await geometrie();
  const dateien = await netzDateien(ordner, modul);
  const gespeichert = eingabenFuer(modul.masse, werteLesen(ordner));
  const { werte, fehler: wertFehler } = werteBerechnen(modul.masse, gespeichert.werte, gespeichert.geloest);
  fehler.push(...wertFehler);

  zeile(`PROJEKT: ${modul.name || path.basename(ordner)}  (${ordner})`);
  const gemessen = modul.masse.filter((m) => !istAbgeleitet(m));
  const abgeleitet = modul.masse.filter(istAbgeleitet);
  zeile(`MASSE: ${gemessen.length} zu messen, ${abgeleitet.length} berechnet`);
  for (const m of modul.masse) {
    const art = istAbgeleitet(m)
      ? gespeichert.geloest.includes(m.id) ? "selbst eingetragen" : `berechnet: ${m.grund}`
      : gespeichert.gemessen.includes(m.id) ? "gemessen" : "geschätzt";
    zeile(`  ${m.id.padEnd(2)} ${zahlText(werte[m.id]).padStart(8)} ${(m.einheit || "mm").padEnd(5)} ${m.name}  [${art}]`);
  }

  let netz = null;
  if (!fehler.length) {
    try {
      netz = modellBauen(modul, wasm, werte, dateien);
    } catch (e) {
      fehler.push(`Modell lässt sich nicht bauen: ${e.message}`);
    }
  }

  if (netz) {
    const g = netz.groesse.map((v) => zahlText(v));
    zeile(`MODELL: ${g[0]} × ${g[1]} × ${g[2]} mm, ${zahlText(netz.volumen / 1000)} cm³, ${netz.dreiecke.length / 3} Dreiecke, ${netz.teile} Körper`);
    if (netz.teile > 1) hinweise.push(`Das Modell besteht aus ${netz.teile} getrennten Körpern. Gewollt? Sonst hängen Teile nicht zusammen.`);
    if (Math.abs(netz.min[2]) > 0.01) hinweise.push(`Die Unterseite liegt bei Z = ${zahlText(netz.min[2])} statt auf 0. Die Druckdatei stellt das Modell trotzdem aufs Bett.`);

    const ebenen = [["X", 0], ["Y", 1]].filter(([, a]) => spiegelgleich(netz, a)).map(([n]) => n);
    zeile(`SYMMETRIE: ${ebenen.length ? `spiegelgleich zur Mittelebene ${ebenen.join(" und ")}` : "keine Spiegelsymmetrie in X oder Y erkannt"}`);
    const gleiche = [];
    for (let i = 0; i < gemessen.length; i++)
      for (let j = i + 1; j < gemessen.length; j++)
        if ((gemessen[i].einheit || "mm") === (gemessen[j].einheit || "mm") && gemessen[i].wert === gemessen[j].wert) gleiche.push(`${gemessen[i].id} = ${gemessen[j].id}`);
    if (gleiche.length) {
      const gezeigt = gleiche.slice(0, 8).join(", ") + (gleiche.length > 8 ? ` und ${gleiche.length - 8} weitere Paare` : "");
      hinweise.push(`Gleiche Startwerte bei zu messenden Maßen (${gezeigt}). Sind das Gegenstücke einer Symmetrie oder Wiederholungen desselben Maßes? Dann nur eines messen lassen und die anderen mit „aus“ ableiten.`);
    }

    // Maßlinien: jede Strecke braucht ihren Buchstaben, und die Linie muss so lang sein wie das Maß.
    const linien = linienVon(modul, werte, netz);
    const mitLinie = new Set(linien.map((l) => l.id));
    for (const m of modul.masse) {
      const strecke = (m.einheit || "mm") === "mm" && !m.ohneLinie;
      if (strecke && !mitLinie.has(m.id)) fehler.push(`Maß ${m.id} (${m.name}) hat keine Maßlinie in linien(m).`);
    }
    for (const l of linien) {
      const m = modul.masse.find((x) => x.id === l.id);
      if (!m) {
        fehler.push(`Maßlinie ${l.id} gehört zu keinem Maß.`);
        continue;
      }
      if (linien.filter((x) => x.id === l.id).length > 1 && linien.find((x) => x.id === l.id) === l) hinweise.push(`Buchstabe ${l.id} hat mehrere Linien. Eindeutiger ist eine Linie je Buchstabe.`);
      const lang = linienLaenge(l);
      if ((m.einheit || "mm") === "mm" && Math.abs(lang - werte[m.id]) > 0.02 && !l.frei)
        fehler.push(`Maßlinie ${l.id} ist ${zahlText(lang)} mm lang, das Maß ${l.id} ist aber ${zahlText(werte[m.id])} mm. Endpunkte in linien(m) korrigieren.`);
    }

    // Jedes zu messende Maß muss das Modell wirklich verändern und darf es dabei nicht zerstören.
    const basis = netzKennung(netz);
    for (const m of gemessen) {
      const probe = { ...gespeichert.werte, [m.id]: werte[m.id] * 1.07 + (werte[m.id] === 0 ? 0.5 : 0) };
      const r = werteBerechnen(modul.masse, probe, gespeichert.geloest);
      if (r.fehler.length) continue;
      try {
        const n2 = modellBauen(modul, wasm, r.werte, dateien);
        if (netzKennung(n2) === basis) hinweise.push(`Maß ${m.id} (${m.name}) verändert das Modell nicht. Wird es in bauen(H, m) benutzt? Sonst weglassen.`);
      } catch (e) {
        hinweise.push(`Mit ${m.id} um 7 % größer lässt sich das Modell nicht bauen (${e.message}). Abhängigkeiten prüfen.`);
      }
    }

    if (!schalter.has("--ohne-bild")) {
      const bild = path.join(ordner, "vorschau.png");
      fs.writeFileSync(bild, vorschauPng({ positionen: netz.positionen, dreiecke: netz.dreiecke, linien }));
      zeile(`VORSCHAU: ${bild}  (ansehen und mit den Fotos vergleichen)`);
    }
  }

  // Druckeinstellungen gegen die echte PrusaSlicer-Installation prüfen.
  const auftrag = auftragLesen(ordner);
  if (!auftrag.drucker || !auftrag.druckprofil || !auftrag.material) {
    hinweise.push("auftrag.json ist noch unvollständig (drucker, druckprofil, material). Ohne das kann die Seite nichts an PrusaSlicer senden.");
  } else if (netz) {
    try {
      const cfg = await einstellungenErzeugen(auftrag);
      const bett = bettAus(cfg.werte);
      zeile(`DRUCK: ${auftrag.drucker} · ${auftrag.druckprofil} · ${auftrag.material}`);
      const extra = Object.entries(auftrag.einstellungen || {}).map(([k, v]) => `${k} = ${v}`);
      if (extra.length) zeile(`  eigene Werte: ${extra.join(", ")}`);
      const w = cfg.werte;
      const wd = wandAus(auftrag);
      const wandName = { sehr_duenn: "sehr dünn", normal: "normal", dick: "dick" }[wd.variante] || wd.variante;
      zeile(`  WAND: ${wandName} ${zahlText(wd.dicke)} mm → ${w.get("perimeters")} Wände, Oberseite mindestens ${zahlText(Number(w.get("top_solid_min_thickness")))} mm, Unterseite ${zahlText(Number(w.get("bottom_solid_min_thickness")))} mm`);
      const nRegel = Number(w.get("infill_every_layers")) || 1;
      zeile(`  REGEL: Außenhaut ${w.get("layer_height")} mm, Füllung ${w.get("fill_pattern")} ${w.get("fill_density")}, ${nRegel > 1 ? `kombiniert über ${nRegel} Schichten bis ${w.get("automatic_infill_combination_max_layer_height")} mm je Lage` : `nicht kombiniert: schon die Schichthöhe ist die dickste, die Düse und Drucker zulassen`}`);
      if (cfg.ueberschrieben?.length) hinweise.push(`Die feste Druckregel hat Werte aus auftrag.json überschrieben (${cfg.ueberschrieben.join(", ")}). Gedruckt wird mit den neuen Werten; einstellungen und begruendung in auftrag.json daran anpassen.`);
      const fassung = await version();
      const neueste = await neuesteFassung();
      zeile(`PRUSASLICER: ${fassung}${neueste && neueste !== fassung ? ` (neueste stabile Fassung: ${neueste}; aktualisieren, dann prüft die Druckregel die neuen Einstellungen beim nächsten Lauf selbst)` : neueste ? " (neueste)" : ""}`);
      if (neueste && neueste !== fassung) hinweise.push(`PrusaSlicer ${fassung} ist nicht die neueste Fassung (${neueste}).${process.platform === "darwin" ? " Aktualisieren: brew upgrade --cask prusaslicer" : ""}`);
      if (netz.groesse[0] > bett.x || netz.groesse[1] > bett.y || netz.groesse[2] > bett.z)
        fehler.push(`Das Modell (${netz.groesse.map(zahlText).join(" × ")} mm) passt nicht in den Druckraum ${bett.x} × ${bett.y} × ${bett.z} mm.`);
      if (schalter.has("--slicen")) {
        const tmp = fs.mkdtempSync(path.join(os.tmpdir(), "cad-skill-"));
        const probe = path.join(tmp, `${kurzname(modul.name)}.3mf`);
        const text = cfg.text.replace(/^binary_gcode = .*$/m, "binary_gcode = 0");
        fs.writeFileSync(probe, dreimf({ name: modul.name || "Modell", positionen: netz.positionen, dreiecke: netz.dreiecke, bettMitte: bett.mitte, einstellungenIni: text }));
        const gcode = path.join(tmp, "probe.gcode");
        await cli(["--export-gcode", "--output", gcode, probe], { zeitlimit: 300000 });
        const inhalt = fs.readFileSync(gcode, "utf8");
        const wert = (re) => (inhalt.match(re) || [])[1];
        const zeit = wert(/; estimated printing time \(normal mode\) = (.+)/);
        const gramm = wert(/; (?:total )?filament used \[g\] = ([\d.]+)/);
        const dichteProbe = wert(/; fill_density = (.+)/);
        zeile(`PROBESCHNITT: Druckzeit etwa ${zeit || "unbekannt"}, Filament etwa ${gramm ? `${zahlText(Number(gramm))} g` : "unbekannt"}${dichteProbe ? `, Füllung ${dichteProbe}` : ""}`);
        // Druckregel am fertigen G-Code nachmessen und das Modell auf Schwachstellen abklopfen (auch fremde Vorlagen).
        const hoehen = {};
        const menge = {};
        const deckZ = new Set();
        // PrusaSlicer schreibt ;HEIGHT: nur, wenn sich die Höhe ändert: Die Höhe gilt weiter, auch über einen Typwechsel.
        let typ = "", z = 0, h = 0, gesamt = 0;
        const ersteSchicht = Number(w.get("first_layer_height")) || Number(w.get("layer_height")) || 0.2;
        for (const l of inhalt.split("\n")) {
          if (l.startsWith(";TYPE:")) typ = l.slice(6).trim();
          else if (l.startsWith(";Z:")) z = Number(l.slice(3)) || z;
          else if (l.startsWith(";HEIGHT:")) h = Number(l.slice(8)) || h;
          else if (l.startsWith("G1 ") && typ) {
            const e = Number((l.match(/ E(-?[\d.]+)/) || [])[1]);
            if (e > 0) {
              // Die erste Schicht hat ihre eigene Höhe und zählt für die Regel nicht.
              if (z > ersteSchicht + 0.001) hoehen[typ] = Math.max(hoehen[typ] || 0, h);
              menge[typ] = (menge[typ] || 0) + e;
              gesamt += e;
              if (typ === "Top solid infill") deckZ.add(z.toFixed(2));
            }
          }
        }
        const aussen = hoehen["External perimeter"] || 0, innen = hoehen["Internal infill"] || 0;
        const schicht = Number(w.get("layer_height"));
        const grenze = Number(w.get("automatic_infill_combination_max_layer_height")) || schicht * nRegel;
        zeile(`GEMESSEN: Außenwand bis ${zahlText(aussen)} mm, innere Füllung bis ${zahlText(innen)} mm je Lage`);
        const zeileImGcode = (k) => wert(new RegExp(`; ${k} = (.+)`));
        if (innen > grenze + 0.01) fehler.push(`Druckregel greift nicht: Die innere Füllung ist ${zahlText(innen)} mm dick, erlaubt sind höchstens ${zahlText(grenze)} mm. scripts/lib/prusa.mjs (druckregelAnwenden) an die PrusaSlicer-Fassung anpassen.`);
        else if (nRegel >= 2 && innen < schicht * 1.5) {
          if (zeileImGcode("automatic_infill_combination") !== "1" || zeileImGcode("infill_every_layers") !== String(nRegel))
            fehler.push(`Druckregel greift nicht: PrusaSlicer hat die Füllungskombination nicht übernommen (Füllung nur ${zahlText(innen)} mm dick). scripts/lib/prusa.mjs (druckregelAnwenden) an die PrusaSlicer-Fassung anpassen.`);
          else if (innen > 0) hinweise.push("Die Füllung ließ sich nicht kombinieren, weil zwischen Ober- und Unterseite zu wenige Füllschichten liegen (flaches oder dünnes Teil). Das ist in Ordnung.");
        }
        const anteil = (t) => (gesamt ? (menge[t] || 0) / gesamt : 0);
        const prozent = (x) => `${zahlText(x * 100)} %`;
        zeile(`SCHWACHSTELLEN: dünne Stellen (Gap fill) ${prozent(anteil("Gap fill"))}, Überhänge ${prozent(anteil("Overhang perimeter"))}, Brücken ${prozent(anteil("Bridge infill"))}, obere Flächen auf ${deckZ.size} Höhen (geschlossen mit mindestens ${zahlText(Number(w.get("top_solid_min_thickness")))} mm)`);
        if (anteil("Gap fill") > 0.02) hinweise.push(`Viele sehr dünne Stellen (${prozent(anteil("Gap fill"))} Gap fill): Dort ist das Modell dünner als zwei Wandlinien und bricht leicht. Diese Stellen im Modell verstärken oder das Teil größer skalieren.`);
        if (anteil("Overhang perimeter") + anteil("Bridge infill") > 0.05) hinweise.push(`Viele Überhänge und Brücken (${prozent(anteil("Overhang perimeter") + anteil("Bridge infill"))}): Drucklage und Stützen prüfen, sonst hängen Flächen durch.`);
        fs.rmSync(tmp, { recursive: true, force: true });
      }
    } catch (e) {
      fehler.push(`Druckeinstellungen: ${e.message}`);
    }
  }
} catch (e) {
  fehler.push(e.message);
}

for (const h of hinweise) zeile(`HINWEIS: ${h}`);
for (const f of fehler) zeile(`FEHLER: ${f}`);
zeile(fehler.length ? `ERGEBNIS: ${fehler.length} Fehler, bitte beheben.` : "ERGEBNIS: in Ordnung.");
process.exit(fehler.length ? 1 : 0);
