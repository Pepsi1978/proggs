// Baut die Druckdatei eines Projekts: die PrusaSlicer-Projektdatei (.3mf) mit Netz und allen Einstellungen.
// Genau diese Datei öffnet „An PrusaSlicer senden“, und genau diese Datei geht an Jarvis aufs Handy.
import path from "node:path";
import { dreimf, lageVerschiebung } from "./dreimf.mjs";
import { auftragLesen, dateiStand, kurzname } from "./projekt.mjs";
import { bettAus, einstellungenErzeugen, version } from "./prusa.mjs";

// Die Einstellungen kommen aus einem Aufruf von PrusaSlicer (knapp eine Sekunde): je Stand von auftrag.json nur einmal holen.
const zwischenspeicher = new Map();

/** Geprüfte Einstellungen des Projekts samt Druckregel, je Stand von auftrag.json einmal erzeugt. */
export async function einstellungen(ordner) {
  const kennung = `${ordner}|${dateiStand(ordner, "auftrag.json")}`;
  if (!zwischenspeicher.has(kennung)) {
    const cfg = await einstellungenErzeugen(auftragLesen(ordner));
    zwischenspeicher.clear();
    zwischenspeicher.set(kennung, cfg);
  }
  return zwischenspeicher.get(kennung);
}

/**
 * Liefert { name, dateiname, inhalt, verschiebung, bett }. `verschiebung` ist der Weg vom Koordinatensystem
 * der Modelldatei zur Lage auf dem Druckbett; um ihn müssen Maßlinien verschoben werden, die zur Datei passen sollen.
 * Wirft, wenn die Druckeinstellungen in auftrag.json fehlen oder nicht stimmen.
 */
export async function druckdatei(ordner, modul, netz) {
  const cfg = await einstellungen(ordner);
  const bett = bettAus(cfg.werte);
  const name = modul.name || auftragLesen(ordner).name || path.basename(ordner);
  return {
    name,
    dateiname: `${kurzname(name)}.3mf`,
    inhalt: dreimf({ name, positionen: netz.positionen, dreiecke: netz.dreiecke, bettMitte: bett.mitte, einstellungenIni: cfg.text, fassung: await version() }),
    verschiebung: lageVerschiebung(netz.positionen, bett.mitte),
    bett,
  };
}
