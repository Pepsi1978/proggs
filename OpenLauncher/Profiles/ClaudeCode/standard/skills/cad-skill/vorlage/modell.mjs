// Modelldatei des CAD Skills. Sie läuft im Browser (Seite) und in Node (Prüfung, Druckdatei).
// Keine import-Zeilen verwenden: Alles Nötige kommt über H (Bausteine) und m (Maße) herein.
//
// Beispiel: Befestigungsplatte mit vier Bohrungen. Zeigt Symmetrie (F), Rechnung (G) und alle Linienarten.

export const name = "Befestigungsplatte";

// Jedes Maß bekommt einen Buchstaben, einen Namen und entweder
//   wert:  Startwert in Millimetern (Schätzung aus den Fotos), Frank misst nach, oder
//   aus:   Formel aus anderen Maßen, mit „grund“ als kurzer Begründung. Solche Maße füllt die Seite selbst aus.
// Optional: hinweis (wo genau messen), min, max, einheit ("mm" ist Vorgabe, sonst etwa "°" oder "Stück"),
//           ohneLinie: true für Maße ohne Strecke am Modell (Anzahl, Winkel).
export const masse = [
  { id: "A", name: "Länge der Platte", wert: 80, hinweis: "außen, von Kante zu Kante" },
  { id: "B", name: "Breite der Platte", wert: 40, hinweis: "außen" },
  { id: "C", name: "Dicke der Platte", wert: 4, min: 0.8 },
  { id: "D", name: "Bohrung, Durchmesser", wert: 4.5, hinweis: "für M4-Schraube 4,5 mm" },
  { id: "E", name: "Lochmitte bis linke Kante", wert: 8, hinweis: "von der Kante bis zur Lochmitte" },
  { id: "F", name: "Lochmitte bis rechte Kante", aus: (m) => m.E, grund: "Symmetrie zu E" },
  { id: "G", name: "Lochabstand in Längsrichtung", aus: (m) => m.A - m.E - m.F, grund: "A − E − F" },
  { id: "H", name: "Eckenradius", wert: 5, min: 0, nullErlaubt: true },
];

// Baut den Körper in Drucklage: Z zeigt nach oben, die Unterseite liegt auf Z = 0.
// H stellt die Bausteine bereit (siehe references/modell.md), m enthält alle Maße (gemessen und berechnet).
export function bauen(H, m) {
  const platte = H.rundquader(m.A, m.B, m.C, m.H);
  const loch = (x, y) => H.zylinder(m.D, m.C + 2).translate([x, y, -1]);
  const links = -m.A / 2 + m.E;
  const rechts = m.A / 2 - m.F;
  const y = m.B / 2 - m.E;
  // Vorn und hinten sind gleich: ein Lochpaar bauen und an der Ebene Y = 0 spiegeln.
  const loecher = H.symY(H.vereine(loch(links, y), loch(rechts, y)));
  return H.schneide(platte, loecher);
}

// Maßlinien: je Buchstabe die zwei Endpunkte am Modell (von, nach) in Millimetern.
// versatz schiebt die Linie vom Körper weg, damit sie frei lesbar ist; Hilfslinien entstehen von selbst.
// Die Länge jeder Linie muss dem Maß entsprechen (das prüft scripts/pruefen.mjs).
export function linien(m) {
  const x0 = -m.A / 2, x1 = m.A / 2, y0 = -m.B / 2, y1 = m.B / 2;
  const links = x0 + m.E, rechts = x1 - m.F, yLoch = y0 + m.E;
  const w = Math.SQRT1_2;
  return [
    { id: "A", von: [x0, y0, 0], nach: [x1, y0, 0], versatz: [0, -10, 0] },
    { id: "B", von: [x1, y0, 0], nach: [x1, y1, 0], versatz: [10, 0, 0] },
    { id: "C", von: [x0, y1, 0], nach: [x0, y1, m.C], versatz: [-8, 8, 0] },
    { id: "D", von: [links - m.D / 2, yLoch, m.C], nach: [links + m.D / 2, yLoch, m.C], versatz: [0, 0, 8] },
    { id: "E", von: [x0, y1 - m.E, m.C], nach: [links, y1 - m.E, m.C], versatz: [0, 0, 5] },
    { id: "F", von: [rechts, y1 - m.E, m.C], nach: [x1, y1 - m.E, m.C], versatz: [0, 0, 5] },
    { id: "G", von: [links, y1 - m.E, m.C], nach: [rechts, y1 - m.E, m.C], versatz: [0, 0, 12] },
    { id: "H", von: [x1 - m.H, y1 - m.H, m.C], nach: [x1 - m.H + m.H * w, y1 - m.H + m.H * w, m.C], versatz: [0, 0, 3] },
  ];
}
