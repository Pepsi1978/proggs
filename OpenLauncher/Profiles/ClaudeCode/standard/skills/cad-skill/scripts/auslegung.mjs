#!/usr/bin/env node
// Physikalische Auslegung eines Druckteils: aus Werkstoff, Funktion und Belastung die nötige Wandstärke,
// die drei Außenwand-Varianten (sehr dünn, normal, dick) mit Empfehlung und die Fülldichte (15 bis 100 %).
//
//   node auslegung.mjs --werkstoff PETG --art deko
//   node auslegung.mjs --werkstoff PLA  --art schlaufe --last-kg 50 [--strang-breite 12 --strang-hoehe 8] [--richtung z]
//   node auslegung.mjs --werkstoff PETG --art biegung  --last-kg 5 --hebel 60 --breite 20 --hoehe 12 [--ruckartig]
//   node auslegung.mjs --werkstoff ASA  --art druck    --last-kg 20 --flaeche 400
//
// --art: deko (Figur, Vase, Schild: Fallen und Daumendruck), leicht (Halter ohne nennenswerte Last),
//        schlaufe (Zug über Schlaufe, Öse, Gurtführung), biegung (Haken, Arm, Konsole), druck (Füße, Unterlagen)
// --richtung: xy = Kraft läuft entlang der Schichten, z = quer dazu (Schichthaftung, Vorgabe weil ungünstigster Fall)
// --temperatur: höchste Temperatur am Einsatzort in °C; warnt, wenn der Werkstoff dort weich wird.
// --ruckartig: Stöße oder ruckartige Last (Hund an der Leine, Sport): doppelte Last statt 1,5-facher.
// Ausgabe: WERKSTOFF, LAST, RECHNUNG, WAND, EMPFEHLUNG, FUELLUNG, ggf. WERKSTOFF-EMPFEHLUNG und WARNUNG,
// zuletzt AUFTRAG mit dem JSON-Stück für auftrag.json.

import { WAND_VARIANTEN } from "./lib/prusa.mjs";

const args = process.argv.slice(2);
const wert = (name) => (args.includes(name) ? args[args.indexOf(name) + 1] : undefined);
const zahl = (name) => {
  const v = wert(name);
  if (v == null) return undefined;
  const n = Number(String(v).replace(",", "."));
  if (!Number.isFinite(n) || n <= 0) {
    console.log(`FEHLER: ${name} braucht eine Zahl größer 0 („${v}“).`);
    process.exit(1);
  }
  return n;
};
const text = (n) => String(Math.round(n * 10) / 10).replace(".", ",");

// Richtwerte (gerundet) aus den Datenblättern von Prusament und gängigen Herstellern. zug_xy = Zugfestigkeit
// entlang der Schichten, zug_z = quer zu den Schichten (Schichthaftung, vorsichtig geschätzt), haerte = Shore,
// dehnung = Bruchdehnung in %, steif = Zug-E-Modul in MPa (Durchbiegung). Zähe Werkstoffe (hohe Dehnung) überstehen Stöße und Stürze besser.
const WERKSTOFFE = {
  PLA: { name: "PLA", steif: 2300, zug_xy: 57, zug_z: 30, haerte: "Shore D 80", dehnung: 3, zaeh: false, waerme: 55 },
  PETG: { name: "PETG", steif: 1500, zug_xy: 47, zug_z: 30, haerte: "Shore D 75", dehnung: 20, zaeh: true, waerme: 70 },
  ASA: { name: "ASA", steif: 1600, zug_xy: 41, zug_z: 25, haerte: "Shore D 76", dehnung: 10, zaeh: true, waerme: 95 },
  PC: { name: "PC Blend", steif: 1900, zug_xy: 63, zug_z: 40, haerte: "Shore D 80", dehnung: 50, zaeh: true, waerme: 110 },
  PA: { name: "PA (Nylon, Carbon)", steif: 3500, zug_xy: 80, zug_z: 35, haerte: "Shore D 77", dehnung: 25, zaeh: true, waerme: 120 },
  PETGCF: { name: "PETG Carbon", steif: 2600, zug_xy: 55, zug_z: 28, haerte: "Shore D 78", dehnung: 5, zaeh: false, waerme: 75 },
  PCTG: { name: "PCTG", steif: 1700, zug_xy: 45, zug_z: 32, haerte: "Shore D 75", dehnung: 60, zaeh: true, waerme: 72 },
  TPU: { name: "TPU (flexibel)", steif: 50, zug_xy: 30, zug_z: 20, haerte: "Shore A 95", dehnung: 400, zaeh: true, waerme: 60 },
};
// Der Werkstoff steht oft mitten im Namen („Prusament PETG“, „rPLA“, „PC Blend“): das längste Kürzel zuerst suchen,
// sonst gälte PCTG als PC und PETG-CF als PETG.
const KUERZEL = [["PCTG", "PCTG"], ["PETG", "PETG"], ["PLA", "PLA"], ["ASA", "ASA"], ["ABS", "ASA"], ["TPU", "TPU"], ["FLEX", "TPU"], ["NYLON", "PA"], ["PAHT", "PA"], ["PC", "PC"], ["PA", "PA"]];
const werkstoffAus = (t) => {
  const woerter = String(t || "").toUpperCase().split(/[^A-Z]+/).filter(Boolean);
  for (const [k, id] of KUERZEL)
    if (woerter.some((w) => w === k || (k.length > 2 && w.includes(k)) || new RegExp(`^${k}(CF|GF)$`).test(w)))
      return id === "PETG" && woerter.some((w) => /^(CF|GF|CARBON)$|(CF|GF)$/.test(w)) ? WERKSTOFFE.PETGCF : WERKSTOFFE[id];
  return null;
};

const werkstoff = werkstoffAus(wert("--werkstoff"));
const art = String(wert("--art") || "").toLowerCase();
const ARTEN = ["deko", "leicht", "schlaufe", "biegung", "druck"];
if (!werkstoff || !ARTEN.includes(art)) {
  console.log(`FEHLER: --werkstoff (${Object.keys(WERKSTOFFE).join(", ")}) und --art (${ARTEN.join(", ")}) angeben.`);
  process.exit(1);
}

const G = 9.81;
const ruckartig = args.includes("--ruckartig");
const stoss = ruckartig ? 2 : 1.5; // Last bei ruckartiger bzw. normaler Benutzung
const SICHERHEIT = 2; // Sicherheitsfaktor gegen Bruch (Kriechen, Fehlstellen, Alterung)
const richtung = wert("--richtung") === "xy" ? "xy" : "z";
const festigkeit = richtung === "xy" ? werkstoff.zug_xy : werkstoff.zug_z;
const erlaubt = festigkeit / SICHERHEIT; // MPa = N/mm²
const LINIE = 0.45; // Breite einer Wandlinie bei 0,4-mm-Düse

const zeilen = [];
const zeile = (t) => zeilen.push(t);
const warnungen = [];
zeile(`WERKSTOFF: ${werkstoff.name}: Zugfestigkeit ${werkstoff.zug_xy} MPa entlang, etwa ${werkstoff.zug_z} MPa quer zu den Schichten, ${werkstoff.haerte}, Bruchdehnung etwa ${werkstoff.dehnung} % (${werkstoff.zaeh ? "zäh" : "spröde"}), formstabil bis etwa ${werkstoff.waerme} °C`);

const temperatur = zahl("--temperatur");
if (temperatur && temperatur > werkstoff.waerme - 10)
  warnungen.push(`${werkstoff.name} wird bei ${text(temperatur)} °C zu weich (formstabil bis etwa ${werkstoff.waerme} °C, 10 °C Abstand nötig). Geeignet: ${Object.values(WERKSTOFFE).filter((w) => w.waerme - 10 >= temperatur && w !== WERKSTOFFE.TPU).map((w) => w.name).join(", ") || "keiner dieser Werkstoffe"}.`);

// Grundwerte je Art: Mindestwand normal, Fülldichte, empfohlene Variante.
let normal, fuellung, empfehlung = "normal", grund;
let massiv = false;
let durchbiegung = null; // (Wand in mm) → Absenkung am Hebelende in mm
const lastKg = zahl("--last-kg");

if (art === "deko") {
  // Fallen aus Tischhöhe und Daumendruck (etwa 50 N): Mindestens drei Wandlinien und eine Füllung, deren Zellen
  // kleiner sind als eine Daumenkuppe, dann gibt die Wand nicht nach und die Figur bricht nicht beim Aufprall.
  normal = werkstoff.zaeh ? 1.2 : 1.6;
  fuellung = 20;
  grund = `Deko: muss einen Sturz vom Tisch und festen Daumendruck (etwa 50 N) aushalten; ${werkstoff.zaeh ? "zäher Werkstoff federt Stöße ab" : "spröder Werkstoff braucht dafür dickere Wände"}, 20 % Füllung stützt Wände und innere Deckflächen engmaschig (Zellen etwa 4 bis 5 mm).`;
} else if (art === "leicht") {
  normal = 1.6;
  fuellung = 25;
  grund = "Leichte Last (bis etwa 1 kg, Halter, Kabelführung): drei bis vier Wandlinien und 25 % Füllung genügen mit Reserve.";
} else if (art === "schlaufe") {
  // Eine Schlaufe trägt die Last auf zwei Strängen; an der Umlenkung kommt durch Biegung etwa das 1,5-Fache dazu.
  if (!lastKg) {
    console.log("FEHLER: Für --art schlaufe die Last angeben: --last-kg <kg> (bei einer Spanne den größten Wert).");
    process.exit(1);
  }
  const kraft = lastKg * G * stoss;
  const jeStrang = (kraft / 2) * 1.5;
  const flaeche = jeStrang / erlaubt;
  zeile(`LAST: ${text(lastKg)} kg × ${text(stoss)} (${ruckartig ? "ruckartig" : "normale Benutzung"}) = ${Math.round(kraft)} N, je Strang mit Umlenkung etwa ${Math.round(jeStrang)} N`);
  zeile(`RECHNUNG: nötiger Querschnitt je Strang ${Math.round(flaeche)} mm² (${Math.round(jeStrang)} N / ${text(erlaubt)} N/mm², Sicherheit ${SICHERHEIT}, Kraft ${richtung === "z" ? "quer zu den Schichten" : "entlang der Schichten"}), das ist etwa ${text(Math.sqrt(flaeche))} × ${text(Math.sqrt(flaeche))} mm massiv`);
  const b = zahl("--strang-breite"), h = zahl("--strang-hoehe");
  if (b && h) {
    const vorhanden = b * h;
    zeile(`STRANG: ${text(b)} × ${text(h)} mm = ${Math.round(vorhanden)} mm² ${vorhanden >= flaeche ? "reicht massiv gedruckt" : "reicht NICHT"}`);
    if (vorhanden < flaeche) warnungen.push(`Der Strang ist zu dünn: ${Math.round(vorhanden)} mm² statt mindestens ${Math.round(flaeche)} mm². Strang im Modell auf etwa ${text(Math.sqrt(flaeche * (b / h)))} × ${text(Math.sqrt(flaeche * (h / b)))} mm vergrößern${richtung === "z" ? " oder das Teil so legen, dass die Kraft entlang der Schichten läuft (dann --richtung xy)" : ""}.`);
  }
  // Ab etwa 10 kg trägt bei einer Schlaufe nur massives Material zuverlässig: Wand allein reicht nicht.
  massiv = lastKg >= 10;
  normal = massiv ? Math.max(2.4, Math.sqrt(flaeche) / 2) : Math.max(1.6, Math.sqrt(flaeche) / 3);
  // Bei 50 % Füllung trägt nur der Wandring voll, der Kern etwa zu einem Drittel: reicht das nicht, massiv drucken.
  if (!massiv && b && h) {
    const kern = Math.max(0, b - 2 * normal) * Math.max(0, h - 2 * normal);
    const wirksam = b * h - kern + kern / 3;
    if (wirksam < flaeche) {
      massiv = true;
      zeile(`STRANG: mit 50 % Füllung trägt er nur etwa ${Math.round(wirksam)} mm², deshalb massiv`);
    }
  }
  fuellung = massiv ? 100 : 50;
  empfehlung = massiv ? "dick" : "normal";
  grund = massiv
    ? `Schlaufe mit ${text(lastKg)} kg: nur massiv gedruckt (100 % Füllung) trägt der Querschnitt zuverlässig.`
    : "Schlaufe mit kleiner Last: dicke Wände und 50 % Füllung.";
  if (lastKg >= 20 && werkstoff !== WERKSTOFFE.PC && werkstoff !== WERKSTOFFE.PA)
    zeile(`WERKSTOFF-EMPFEHLUNG: PC Blend (Schichthaftung etwa 40 MPa, sehr zäh, kein Sprödbruch); ${werkstoff.name} hält quer zu den Schichten nur etwa ${werkstoff.zug_z} MPa.`);
} else if (art === "biegung") {
  // Haken, Arm, Konsole: Biegemoment M = F × Hebel; Spannung im Hohlquerschnitt mit Wand t, Rest Füllung (vorsichtig: Füllung trägt nicht).
  const b = zahl("--breite"), h = zahl("--hoehe"), hebel = zahl("--hebel");
  if (!lastKg || !b || !h || !hebel) {
    console.log("FEHLER: Für --art biegung angeben: --last-kg, --hebel (mm vom Befestigungspunkt bis zur Last), --breite und --hoehe des Querschnitts an der Befestigung (mm, Höhe in Lastrichtung).");
    process.exit(1);
  }
  const kraft = lastKg * G * stoss;
  const moment = kraft * hebel;
  const spannung = (t) => {
    const tt = Math.min(t, b / 2, h / 2);
    const traeg = (b * h ** 3 - (b - 2 * tt) * (h - 2 * tt) ** 3) / 12;
    return (moment * (h / 2)) / traeg;
  };
  const voll = spannung(Math.max(b, h));
  durchbiegung = (t) => {
    const tt = Math.min(t, b / 2, h / 2);
    const traeg = (b * h ** 3 - (b - 2 * tt) * (h - 2 * tt) ** 3) / 12;
    return (lastKg * G * hebel ** 3) / (3 * werkstoff.steif * traeg);
  };
  zeile(`LAST: ${text(lastKg)} kg × ${text(stoss)} = ${Math.round(kraft)} N am Hebel ${text(hebel)} mm, Biegemoment ${Math.round(moment / 1000)} Nm`);
  if (voll > erlaubt) {
    massiv = true;
    normal = Math.min(b, h) / 2;
    warnungen.push(`Auch massiv hält der Querschnitt ${text(b)} × ${text(h)} mm nicht sicher (${text(voll)} N/mm² bei erlaubten ${text(erlaubt)} N/mm²). Querschnitt vergrößern, vor allem die Höhe in Lastrichtung: nötig etwa ${text(Math.sqrt((6 * moment) / (b * erlaubt)))} mm bei ${text(b)} mm Breite.`);
  } else {
    let t = 0.4;
    while (spannung(t) > erlaubt && t < Math.min(b, h) / 2) t += 0.1;
    zeile(`RECHNUNG: nötige Wand ${text(t)} mm (Spannung ${text(spannung(t))} N/mm² ≤ ${text(erlaubt)} N/mm², Sicherheit ${SICHERHEIT}, Füllung nicht mitgerechnet)`);
    massiv = t >= Math.min(b, h) * 0.35;
    normal = Math.max(1.6, t);
  }
  fuellung = massiv ? 100 : lastKg >= 5 ? 50 : 35;
  empfehlung = lastKg >= 3 || massiv ? "dick" : "normal";
  grund = massiv ? "Biegung: Der Querschnitt muss massiv sein (100 % Füllung)." : `Biegung: Wand nach Rechnung, ${fuellung} % Füllung stützt die Wände gegen Einknicken.`;
  if (lastKg >= 10 && werkstoff !== WERKSTOFFE.PC && werkstoff !== WERKSTOFFE.PA) zeile("WERKSTOFF-EMPFEHLUNG: PC Blend oder PA: höhere Schichthaftung und zäh, bricht nicht schlagartig.");
} else {
  // Druck (Füße, Unterlagen): Flächenpressung auf Wand und Füllung.
  const flaeche = zahl("--flaeche");
  if (!lastKg || !flaeche) {
    console.log("FEHLER: Für --art druck angeben: --last-kg und --flaeche (Auflagefläche in mm²).");
    process.exit(1);
  }
  const pressung = (lastKg * G * stoss) / flaeche;
  zeile(`LAST: ${text(lastKg)} kg auf ${Math.round(flaeche)} mm² = ${text(pressung)} N/mm²`);
  // Gyroid trägt etwa anteilig zur Dichte; 100 % bei hoher Pressung.
  const noetig = Math.min(100, Math.max(20, Math.ceil(((pressung * SICHERHEIT) / werkstoff.zug_z) * 100 / 5) * 5));
  zeile(`RECHNUNG: nötige Fülldichte etwa ${noetig} % (Pressung × ${SICHERHEIT} / Festigkeit quer zu den Schichten)`);
  fuellung = noetig;
  massiv = noetig >= 100;
  normal = 1.6;
  empfehlung = massiv || noetig >= 50 ? "dick" : "normal";
  grund = `Druck: Die Füllung trägt die Last, deshalb ${noetig} %.`;
}

// Die drei Varianten: normal = nötige Wand (auf eine Wandlinie aufgerundet), sehr dünn = schneller, aber
// mindestens zwei Linien, dick = doppelte Reserve, bei massivem Teil mindestens 5 mm.
const aufLinie = (mm) => Math.round(Math.ceil(mm / LINIE - 0.15) * LINIE * 10) / 10;
const mm = {
  sehr_duenn: Math.max(0.8, aufLinie(normal * 0.5)),
  normal: aufLinie(normal),
  dick: Math.max(aufLinie(normal * 2), massiv ? 5 : 3),
};
// Die Seite nimmt höchstens 30 mm je Variante; dick bleibt nie unter normal.
for (const k of Object.keys(mm)) mm[k] = Math.min(30, mm[k]);
mm.dick = Math.max(mm.dick, mm.normal);
if (art === "deko" || art === "leicht") mm.sehr_duenn = Math.max(0.8, Math.min(mm.sehr_duenn, mm.normal - LINIE));
const namen = Object.fromEntries(WAND_VARIANTEN.map((v) => [v.id, v.name]));
zeile(`WAND: ${WAND_VARIANTEN.map((v) => `${v.name} ${text(mm[v.id])} mm`).join(" · ")}`);
zeile(`EMPFEHLUNG: ${namen[empfehlung]} (${text(mm[empfehlung])} mm). ${grund}${empfehlung !== "sehr_duenn" ? ` „sehr dünn“ nur, wenn Frank Zeit sparen will und das Teil ${art === "deko" ? "nie herunterfällt" : "kaum belastet wird"}.` : ""}`);
if (durchbiegung) {
  const f = durchbiegung(massiv ? Infinity : mm[empfehlung]), hebel = zahl("--hebel");
  zeile(`DURCHBIEGUNG: am Ende etwa ${text(Math.max(0.1, f))} mm unter ruhender Last (E-Modul etwa ${werkstoff.steif} MPa; unter Dauerlast mit den Monaten etwa das Doppelte)`);
  if (f > hebel / 50) warnungen.push(`Das Teil gibt unter Last sichtbar nach (${text(f)} mm auf ${text(hebel)} mm). Höhe in Lastrichtung vergrößern: Doppelte Höhe biegt sich nur noch ein Achtel so weit.`);
}
const muster = fuellung >= 100 ? "rectilinear" : "gyroid"; // gyroid lehnt PrusaSlicer bei 100 % ab
zeile(`FUELLUNG: ${fuellung} %, ${muster}${fuellung >= 100 ? " (massiv)" : ""}`);
for (const w of warnungen) zeile(`WARNUNG: ${w}`);
zeile(`AUFTRAG: ${JSON.stringify({ wand: { variante: empfehlung, mm }, einstellungen: { fill_density: `${fuellung}%`, fill_pattern: muster } })}`);
console.log(zeilen.join("\n"));
