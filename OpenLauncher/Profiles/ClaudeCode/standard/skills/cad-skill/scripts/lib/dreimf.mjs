// Schreibt eine PrusaSlicer-Projektdatei (.3mf): Netz plus alle Druckeinstellungen.
// PrusaSlicer legt beim Export über die Kommandozeile keine Einstellungen in die Datei,
// deshalb wird die Datei hier vollständig selbst aufgebaut.
import zlib from "node:zlib";

const CRC_TABELLE = (() => {
  const t = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    t[n] = c >>> 0;
  }
  return t;
})();

export function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) c = CRC_TABELLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

/** Baut ein ZIP-Archiv aus [{ name, daten }] (Deflate). */
export function zip(dateien) {
  const teile = [];
  const verzeichnis = [];
  let offset = 0;
  for (const { name, daten } of dateien) {
    const roh = Buffer.isBuffer(daten) ? daten : Buffer.from(daten, "utf8");
    const gepackt = zlib.deflateRawSync(roh, { level: 6 });
    const nameBuf = Buffer.from(name, "utf8");
    const crc = crc32(roh);
    const kopf = Buffer.alloc(30);
    kopf.writeUInt32LE(0x04034b50, 0);
    kopf.writeUInt16LE(20, 4);
    kopf.writeUInt16LE(0x0800, 6);
    kopf.writeUInt16LE(8, 8);
    kopf.writeUInt16LE(0, 10);
    kopf.writeUInt16LE(0x21, 12);
    kopf.writeUInt32LE(crc, 14);
    kopf.writeUInt32LE(gepackt.length, 18);
    kopf.writeUInt32LE(roh.length, 22);
    kopf.writeUInt16LE(nameBuf.length, 26);
    kopf.writeUInt16LE(0, 28);
    teile.push(kopf, nameBuf, gepackt);
    const eintrag = Buffer.alloc(46);
    eintrag.writeUInt32LE(0x02014b50, 0);
    eintrag.writeUInt16LE(20, 4);
    eintrag.writeUInt16LE(20, 6);
    eintrag.writeUInt16LE(0x0800, 8);
    eintrag.writeUInt16LE(8, 10);
    eintrag.writeUInt16LE(0, 12);
    eintrag.writeUInt16LE(0x21, 14);
    eintrag.writeUInt32LE(crc, 16);
    eintrag.writeUInt32LE(gepackt.length, 20);
    eintrag.writeUInt32LE(roh.length, 24);
    eintrag.writeUInt16LE(nameBuf.length, 28);
    eintrag.writeUInt32LE(offset, 42);
    verzeichnis.push(eintrag, nameBuf);
    offset += kopf.length + nameBuf.length + gepackt.length;
  }
  const vz = Buffer.concat(verzeichnis);
  const ende = Buffer.alloc(22);
  ende.writeUInt32LE(0x06054b50, 0);
  ende.writeUInt16LE(dateien.length, 8);
  ende.writeUInt16LE(dateien.length, 10);
  ende.writeUInt32LE(vz.length, 12);
  ende.writeUInt32LE(offset, 16);
  return Buffer.concat([...teile, vz, ende]);
}

const xml = (s) => String(s).replace(/[<>&"']/g, (c) => ({ "<": "&lt;", ">": "&gt;", "&": "&amp;", '"': "&quot;", "'": "&apos;" })[c]);
const zahl = (v) => String(Math.round(v * 1e5) / 1e5);

/** Grenzen des Netzes in X und Y sowie die tiefste Stelle. */
function grenzen(positionen) {
  let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity, minZ = Infinity;
  for (let i = 0; i < positionen.length; i += 3) {
    const x = positionen[i], y = positionen[i + 1], z = positionen[i + 2];
    if (x < minX) minX = x;
    if (x > maxX) maxX = x;
    if (y < minY) minY = y;
    if (y > maxY) maxY = y;
    if (z < minZ) minZ = z;
  }
  return { cx: (minX + maxX) / 2, cy: (minY + maxY) / 2, minZ };
}

/**
 * Weg vom Koordinatensystem der Modelldatei zur Lage in der Projektdatei (mittig auf dem Bett, Unterseite auf Z = 0).
 * Ein Punkt p der Modelldatei liegt in der Projektdatei bei p + verschiebung.
 */
export function lageVerschiebung(positionen, bettMitte) {
  const g = grenzen(positionen);
  return [bettMitte[0] - g.cx, bettMitte[1] - g.cy, -g.minZ];
}

/**
 * Baut die Projektdatei.
 * @param name Anzeigename des Objekts
 * @param positionen Float32Array (x, y, z je Punkt)
 * @param dreiecke Uint32Array (drei Punktnummern je Dreieck)
 * @param bettMitte [x, y] Mitte des Druckbetts
 * @param einstellungenIni vollständige PrusaSlicer-Einstellungen als Text
 * @param fassung PrusaSlicer-Fassung, aus der die Einstellungen stammen („2.9.8“). Sie muss als „PrusaSlicer-<Fassung>“ in der
 *   Datei stehen: PrusaSlicer 3 erkennt nur daran ein Projekt aus 2.x und verwirft sonst alle Einstellungen ohne Meldung.
 */
export function dreimf({ name, positionen, dreiecke, bettMitte, einstellungenIni, fassung }) {
  if (!/^\d+\.\d+/.test(String(fassung))) throw new Error("Druckdatei: Die PrusaSlicer-Fassung ist unbekannt.");
  const anzahl = positionen.length / 3;
  // Netz um die eigene Mitte legen und auf Z = 0 stellen, die Lage auf dem Bett kommt über die Verschiebung.
  const { cx, cy, minZ } = grenzen(positionen);
  const punkte = new Array(anzahl);
  for (let i = 0; i < anzahl; i++)
    punkte[i] = `     <vertex x="${zahl(positionen[i * 3] - cx)}" y="${zahl(positionen[i * 3 + 1] - cy)}" z="${zahl(positionen[i * 3 + 2] - minZ)}"/>`;
  const nTri = dreiecke.length / 3;
  const flaechen = new Array(nTri);
  for (let i = 0; i < nTri; i++) flaechen[i] = `     <triangle v1="${dreiecke[i * 3]}" v2="${dreiecke[i * 3 + 1]}" v3="${dreiecke[i * 3 + 2]}"/>`;
  const heute = new Date().toISOString().slice(0, 10);
  const modell = `<?xml version="1.0" encoding="UTF-8"?>
<model unit="millimeter" xml:lang="en-US" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02" xmlns:slic3rpe="http://schemas.slic3r.org/3mf/2017/06">
 <metadata name="slic3rpe:Version3mf">1</metadata>
 <metadata name="Title">${xml(name)}</metadata>
 <metadata name="Designer"></metadata>
 <metadata name="Description">${xml(name)}</metadata>
 <metadata name="Copyright"></metadata>
 <metadata name="LicenseTerms"></metadata>
 <metadata name="Rating"></metadata>
 <metadata name="CreationDate">${heute}</metadata>
 <metadata name="ModificationDate">${heute}</metadata>
 <metadata name="Application">PrusaSlicer-${xml(fassung)}</metadata>
 <resources>
  <object id="1" type="model">
   <mesh>
    <vertices>
${punkte.join("\n")}
    </vertices>
    <triangles>
${flaechen.join("\n")}
    </triangles>
   </mesh>
  </object>
 </resources>
 <build>
  <item objectid="1" transform="1 0 0 0 1 0 0 0 1 ${zahl(bettMitte[0])} ${zahl(bettMitte[1])} 0" printable="1"/>
 </build>
</model>
`;
  const modellConfig = `<?xml version="1.0" encoding="UTF-8"?>
<config>
 <object id="1" instances_count="1">
  <metadata type="object" key="name" value="${xml(name)}"/>
  <volume firstid="0" lastid="${nTri - 1}">
   <metadata type="volume" key="name" value="${xml(name)}"/>
   <metadata type="volume" key="volume_type" value="ModelPart"/>
   <metadata type="volume" key="matrix" value="1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1"/>
   <mesh edges_fixed="0" degenerate_facets="0" facets_removed="0" facets_reversed="0" backwards_edges="0"/>
  </volume>
 </object>
</config>
`;
  // Einstellungen im Format der Projektdatei: jede Zeile mit „; “ davor.
  const zeilen = einstellungenIni.split(/\r?\n/).filter((z) => z.trim() !== "");
  const kopf = zeilen[0]?.startsWith("#") ? zeilen.shift().replace(/^#\s*/, "; ") : "; generated by PrusaSlicer";
  const config = `${kopf}\n\n${zeilen.filter((z) => !z.startsWith("#")).map((z) => `; ${z}`).join("\n")}\n`;
  const inhaltstypen = `<?xml version="1.0" encoding="UTF-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
 <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
 <Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/>
 <Default Extension="png" ContentType="image/png"/>
</Types>
`;
  const beziehungen = `<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
 <Relationship Target="/3D/3dmodel.model" Id="rel-1" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/>
</Relationships>
`;
  return zip([
    { name: "[Content_Types].xml", daten: inhaltstypen },
    { name: "_rels/.rels", daten: beziehungen },
    { name: "3D/3dmodel.model", daten: modell },
    { name: "Metadata/Slic3r_PE.config", daten: config },
    { name: "Metadata/Slic3r_PE_model.config", daten: modellConfig },
  ]);
}
