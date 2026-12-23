// Rückweg zu Jarvis und beidseitiger Abgleich der Maße (Drucker-Skill im Handy).
// Der Helfer der Seite schickt Modell und Maße A, B, C … an Jarvis und holt, was Frank im Handy einträgt.
// Je Buchstabe gilt der zuletzt eingetragene Wert, egal wo er eingetragen wurde. Jarvis entscheidet das
// anhand der Zeitstempel und meldet die geltende Liste zurück; die Seite übernimmt sie.
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { bedeutung, eingabenFuer, istAbgeleitet, linienVon, zusammenfuehren } from "../../seite/kern.js";
import { druckdatei } from "./druckdatei.mjs";
import { jarvis, jarvisAdresse } from "./jarvis.mjs";
import { masseAngaben, merkLesen, merkSetzen, projektAbgleich, projektKennung } from "./paket.mjs";
import { server, serverStand } from "./server.mjs";
import { auftragLesen, dateiStand, kurzname, modellLaden, netzStand, projektNetz, werteLesen } from "./projekt.mjs";
import { jsonLesen, jsonSchreiben } from "./prusa.mjs";

/** Größe eines Stücks der Modelldatei vor der Base64-Umwandlung (Jarvis: Stücke bis etwa 500 kB). */
const STUECK = 360 * 1024;
const JARVIS_GRENZE = 40_000_000;

/** Binäre STL-Datei im unverschobenen Koordinatensystem des Modells (dort liegen auch die Maßlinien). */
export function stl(positionen, dreiecke) {
  const n = dreiecke.length / 3;
  const buf = Buffer.alloc(84 + n * 50);
  buf.write("CAD Skill", 0, "ascii");
  buf.writeUInt32LE(n, 80);
  let o = 84;
  for (let t = 0; t < n; t++) {
    const p = [0, 1, 2].map((k) => {
      const i = dreiecke[t * 3 + k] * 3;
      return [positionen[i], positionen[i + 1], positionen[i + 2]];
    });
    const u = [p[1][0] - p[0][0], p[1][1] - p[0][1], p[1][2] - p[0][2]];
    const v = [p[2][0] - p[0][0], p[2][1] - p[0][1], p[2][2] - p[0][2]];
    let nx = u[1] * v[2] - u[2] * v[1], ny = u[2] * v[0] - u[0] * v[2], nz = u[0] * v[1] - u[1] * v[0];
    const l = Math.hypot(nx, ny, nz) || 1;
    for (const w of [nx / l, ny / l, nz / l]) o = buf.writeFloatLE(w, o);
    for (const q of p) for (const w of q) o = buf.writeFloatLE(w, o);
    o = buf.writeUInt16LE(0, o);
  }
  return buf;
}

const rund = (v) => Math.round(v * 1000) / 1000;

/**
 * Die Maßliste in der Form, die Jarvis erwartet. `verschiebung` legt die Maßlinien in das Koordinatensystem
 * der gesendeten Datei (die Druckdatei liegt mittig auf dem Bett, die Modelldatei rechnet um ihren Ursprung).
 */
export function jarvisMasse(modul, sicht, zeiten, linien, verschiebung = [0, 0, 0], festgelegt = []) {
  const lage = (p) => p.map((v, i) => rund(v + verschiebung[i]));
  const gemessen = new Set(sicht.a.gemessen), geloest = new Set(sicht.a.geloest);
  return modul.masse.map((m) => {
    const abgeleitet = istAbgeleitet(m);
    const frei = abgeleitet && geloest.has(m.id);
    const eigen = frei || (!abgeleitet && gemessen.has(m.id));
    const linie = linien.find((l) => l.id === m.id);
    const berechnet = Number.isFinite(sicht.werte[m.id]) ? rund(sicht.werte[m.id]) : null;
    return {
      buchstabe: m.id,
      name: m.name,
      hinweis: m.hinweis || "",
      einheit: m.einheit || "mm",
      // Gemessen oder gelöst: Franks Wert. Berechnet: der ausgerechnete Wert. Sonst kein Wert, nur die Schätzung.
      wert: eigen ? rund(sicht.a.werte[m.id]) : abgeleitet ? berechnet : null,
      schaetzung: abgeleitet ? null : Number.isFinite(m.wert) ? m.wert : null,
      // Auch ein gelöschter Wert trägt seinen Zeitstempel: Sonst holte der nächste Abgleich ihn aus Jarvis zurück.
      zeit: eigen || (!abgeleitet && zeiten[m.id]) ? Number(zeiten[m.id]) || 0 : 0,
      min: Number.isFinite(m.min) ? m.min : null,
      max: Number.isFinite(m.max) ? m.max : null,
      abgeleitet,
      grund: m.grund || "",
      geloest: frei,
      festgelegt: eigen && festgelegt.includes(m.id),
      gruppe: m.gruppe || "",
      durchmesser: m.durchmesser === true || (m.durchmesser !== false && /durchmesser|ø/i.test(m.name)),
      von: linie ? lage(linie.von) : null,
      bis: linie ? lage(linie.nach) : null,
      versatz: linie?.versatz ? linie.versatz.map(rund) : null,
    };
  });
}

/**
 * Übernimmt aus der Maßliste von Jarvis, was dort neuer ist als hier. Liefert den neuen Stand und die
 * geänderten Buchstaben. Berechnete Maße kommen nie von Jarvis; ein Buchstabe mit anderer Bedeutung zählt nicht.
 */
export function fernUebernehmen(modul, liste, gespeichert) {
  const neu = {
    werte: { ...gespeichert.werte },
    gemessen: [...gespeichert.gemessen],
    geloest: [...gespeichert.geloest],
    festgelegt: [...(gespeichert.festgelegt || [])],
    namen: { ...gespeichert.namen },
    zeiten: { ...gespeichert.zeiten },
  };
  const hier = eingabenFuer(modul.masse, gespeichert);
  const geaendert = [];
  const ohne = (l, id) => l.filter((x) => x !== id);
  for (const r of Array.isArray(liste) ? liste : []) {
    const m = modul.masse.find((x) => x.id === r?.buchstabe);
    if (!m || bedeutung(r.name) !== bedeutung(m.name)) continue;
    const abgeleitet = istAbgeleitet(m);
    if (abgeleitet && !r.geloest) continue;
    const zeitHier = Number(neu.zeiten[m.id]) || 0;
    const zeitDort = Number(r.zeit) || 0;
    const eigen = abgeleitet ? hier.geloest.includes(m.id) : hier.gemessen.includes(m.id);
    const wertHier = eigen && m.id in hier.werte ? rund(hier.werte[m.id]) : null;
    const wertDort = Number.isFinite(r.wert) ? r.wert : null;
    if (wertDort === wertHier) {
      if (wertDort !== null && zeitDort > zeitHier) neu.zeiten[m.id] = zeitDort;
      continue;
    }
    if (wertDort === null) {
      // Jarvis hat keinen Wert: Entweder hat es unseren noch nicht (dann kommt er mit der nächsten Sendung),
      // oder Frank hat ihn im Handy gelöscht. Das erkennt man am neueren Zeitstempel.
      if (zeitDort > zeitHier && wertHier !== null) {
        delete neu.werte[m.id];
        neu.gemessen = ohne(neu.gemessen, m.id);
        neu.geloest = ohne(neu.geloest, m.id);
        neu.festgelegt = ohne(neu.festgelegt, m.id);
        neu.zeiten[m.id] = zeitDort;
        geaendert.push(m.id);
      }
      continue;
    }
    if (zeitDort >= zeitHier) {
      neu.werte[m.id] = wertDort;
      neu.namen[m.id] = m.name;
      neu.zeiten[m.id] = Math.max(zeitDort, 1);
      neu.festgelegt = r.festgelegt ? [...new Set([...neu.festgelegt, m.id])] : ohne(neu.festgelegt, m.id);
      if (abgeleitet) {
        if (!neu.geloest.includes(m.id)) neu.geloest.push(m.id);
      } else if (!neu.gemessen.includes(m.id)) neu.gemessen.push(m.id);
      geaendert.push(m.id);
    }
  }
  return { neu, geaendert };
}

/**
 * Hält ein Projekt mit Jarvis im Gleichstand. `beiAenderung(buchstaben)` wird gerufen, wenn Werte aus
 * dem Handy übernommen wurden; `druckAngaben()` die Zeilen für die Karte „Druck“
 * im Handy. `beiOeffnen()` öffnet PrusaSlicer, wenn Frank das im Handy antippt, und liefert den Satz für ihn.
 */
export function abgleichStarten({ ordner, beiAenderung = () => {}, druckAngaben = () => [], serverAngaben = () => ({}), beiOeffnen = null }) {
  let gesendet = ""; // Kennung des zuletzt übertragenen Stands (Modell und Maße)
  let gesendeteDatei = ""; // Kennung der zuletzt übertragenen Modelldatei: Unverändert geht sie nicht noch einmal mit
  let geprueft = ""; // Dateistände der letzten Runde: Hat sich nichts getan, wird das Modell nicht neu gerechnet
  let modellDort = false; // Ob Jarvis schon ein Modell von uns hat
  let stand = null; // Prüfwert der Maßliste in Jarvis
  let fern; // Stand des Projekts auf Franks Server; undefined = noch nicht gefragt, null = liegt dort noch nicht
  let serverOffen = false, zuletztBaubar = false; // Hochladen gescheitert: jede Runde holt es nach
  let angaben = ""; // zuletzt dorthin geschickte Druckangaben
  let still = false; // unveränderte Form auf einem weiteren Rechner geöffnet: keine Meldung „3D-Modell da“ am Handy
  let letzteLinien = new Map(); // Buchstabe → { von, bis, versatz } des zuletzt baubaren Modells
  let schlange = Promise.resolve();
  let zustand = { aktiv: false, verbunden: false, meldung: "", zeit: 0, uebernommen: [] };

  const merkDatei = path.join(ordner, ".jarvis-teil.json");
  /**
   * Wunsch „In PrusaSlicer öffnen“ aus dem Handy genau einmal ausführen und das Ergebnis zurückmelden. Kommt die Rückmeldung
   * nicht an, steht der Wunsch im Handy weiter offen: Dann holt die nächste Runde nur sie nach, geöffnet wird nicht noch einmal.
   */
  async function oeffnenWunsch(id, wunsch) {
    const merk = jsonLesen(merkDatei, {}) || {};
    if (!beiOeffnen || wunsch < (merk.geoeffnet || 0)) return;
    if (wunsch !== merk.geoeffnet) {
      // Ein nur mitlaufender Rechner (holen.mjs) lässt dem Rechner, auf dem das Teil entstand, den Vortritt; ist der aus, übernimmt er.
      if (merk.gast && Date.now() - wunsch < 20000) return void (stand = null);
      const frei = await beanspruchen(id, wunsch, "handy");
      if (frei === false || (frei === undefined && merk.gast)) return;
    }
    let meldung = merk.geoeffnet_meldung || "Der Wunsch ist am Rechner angekommen. Bitte dort nachsehen, ob PrusaSlicer offen ist.";
    if (wunsch !== merk.geoeffnet) {
      jsonSchreiben(merkDatei, { ...merk, geoeffnet: wunsch, geoeffnet_meldung: "" });
      if (Date.now() - wunsch > 15 * 60000) meldung = "Der Rechner war nicht erreichbar, als du getippt hast. Bitte noch einmal tippen.";
      else {
        try {
          meldung = await beiOeffnen();
        } catch (e) {
          meldung = `Nicht geöffnet: ${e.message}`;
        }
      }
      jsonSchreiben(merkDatei, { ...(jsonLesen(merkDatei, {}) || {}), geoeffnet: wunsch, geoeffnet_meldung: meldung });
    }
    await jarvis("drucker_masse_setzen", { drucker_id: id, setzen: [], geoeffnet: wunsch, geoeffnet_meldung: meldung });
  }

  const kennungVon = (id) => (/^[A-Za-z0-9]{6,40}$/.test(id) ? id : "");

  function speichern(neu) {
    // Mit dem frischen Stand der Datei zusammenführen: Die Seite kann inzwischen geschrieben haben.
    const d = zusammenfuehren(werteLesen(ordner), neu);
    jsonSchreiben(path.join(ordner, "werte.json"), { ...d, stand: new Date().toISOString() });
  }

  /** Belegt einen Wunsch auf dem Server; nur einer der laufenden Rechner bekommt true. undefined = Server nicht erreichbar. */
  async function beanspruchen(id, zeit, art = "seite") {
    const r = await server(`projekt/${id}/beanspruchen`, { methode: "POST", json: { zeit, art, rechner: os.hostname() } });
    return r?.ok ? (await r.json().catch(() => null))?.ok === true : undefined;
  }

  /** Ob dieser Rechner den Wunsch „An PrusaSlicer senden“ von der Seite auf dem Server übernimmt. Fragt sofort, auch während eine Runde läuft. */
  async function serverWunsch(id, w) {
    if (!beiOeffnen || !(w?.zeit > (merkLesen(ordner).serverwunsch || 0)) || w.rechner) return false;
    if (w.pc && w.pc.toLowerCase() !== os.hostname().toLowerCase()) return false;
    // Ohne genannten Rechner (Handy, Tablet) hat der Rechner Vortritt, auf dem das Teil entstand.
    if (!w.pc && merkLesen(ordner).gast) await new Promise((r) => setTimeout(r, 6000));
    if ((await beanspruchen(id, w.zeit)) !== true) return false;
    merkSetzen(ordner, { serverwunsch: w.zeit });
    return true;
  }

  async function wunschAusfuehren(id, w) {
    let ok = true, meldung;
    try {
      meldung = `${await beiOeffnen()} (${os.hostname()})`;
    } catch (e) {
      ok = false;
      meldung = e.message;
    }
    await server(`projekt/${id}/erledigt`, { methode: "POST", json: { zeit: w.zeit, ok, meldung } });
  }

  /** Übernimmt vom Server, was dort neuer ist: Franks Werte und eine neue Form. Liefert, ob sich hier etwas geändert hat; wirft, wenn das Holen scheitert. */
  async function vomServer(id, s) {
    let neu = (await projektAbgleich(ordner, id, s, { nurHolen: true })).geholt;
    const alt = werteLesen(ordner), d = zusammenfuehren(alt, s.werte);
    if (JSON.stringify(d) !== JSON.stringify(zusammenfuehren(alt, alt))) {
      jsonSchreiben(path.join(ordner, "werte.json"), { ...d, stand: new Date().toISOString() });
      neu = true;
    }
    fern = s; // erst jetzt: Nach einem Fehler gilt der alte Stand weiter, und die nächste Abfrage versucht es noch einmal
    if (neu) beiAenderung([]);
    return neu;
  }

  /** Bringt Form, Werte und Druckangaben auf den Server; scheitert das, holt es die nächste Runde nach. Der Abgleich mit dem Handy läuft davon unabhängig. */
  async function zumServer(id, modul, baubar) {
    zuletztBaubar = baubar;
    serverOffen = true;
    try {
      if (fern === undefined) {
        const s = await serverStand(id);
        if (s) await vomServer(id, s);
        else fern = s;
        if (fern === undefined) return;
      }
      if (baubar && projektKennung(ordner).kennung !== fern?.kennung) {
        await projektAbgleich(ordner, id, fern);
        const s = await serverStand(id);
        if (!s) return void (serverOffen = s === undefined);
        fern = s;
      }
      if (!fern) return void (serverOffen = false);
      const hier = werteLesen(ordner);
      if (JSON.stringify(zusammenfuehren(fern.werte, hier)) !== JSON.stringify(zusammenfuehren(fern.werte, fern.werte)) && !(await server(`projekt/${id}/werte`, { methode: "POST", json: hier }))?.ok) return;
      const d = { rechner: os.hostname(), ...serverAngaben(), ...masseAngaben(modul) }, text = JSON.stringify(d);
      if (text !== angaben) {
        if (!(await server(`projekt/${id}/druckstand`, { methode: "POST", json: d }))?.ok) return;
        angaben = text;
      }
      serverOffen = false;
    } catch (e) {
      fern = undefined; // Stand frisch holen, etwa nach „ein anderer Rechner hat inzwischen geändert“
      console.error(new Date().toISOString(), "Server:", e.message);
    }
  }

  async function senden(id, masse, sendung, fehlerText, zusatz = "") {
    const hinweis = fehlerText ? `Mit diesen Werten lässt sich das Modell nicht bauen: ${fehlerText} Das Bild zeigt noch den letzten gültigen Stand.` : hinweisText(masse);
    const basis = { drucker_id: id, masse, hinweis: zusatz ? `${zusatz} ${hinweis}` : hinweis, druck: druckAngaben(), still };
    // Nur die Adresse auf dem Server: Eine örtliche (127.0.0.1) nützt am Handy nichts und verdrängte dort die richtige.
    if (fern?.url) basis.seite_url = fern.url;
    if (!sendung) return jarvis("drucker_modell_senden", basis);
    const { datei, dateiname } = sendung;
    const teile = Math.max(1, Math.ceil(datei.length / STUECK));
    if (teile === 1) return jarvis("drucker_modell_senden", { ...basis, dateiname, inhalt_base64: datei.toString("base64") }, { zeitlimit: 60000 });
    const kennung = crypto.randomBytes(8).toString("hex");
    let antwort = null;
    for (let teil = 1; teil <= teile; teil++) {
      const stueck = { drucker_id: id, dateiname, kennung, teil, teile, inhalt_base64: datei.subarray((teil - 1) * STUECK, teil * STUECK).toString("base64") };
      antwort = await jarvis("drucker_modell_senden", teil === teile ? { ...basis, ...stueck } : stueck, { zeitlimit: 60000 });
    }
    return antwort;
  }

  function hinweisText(masse) {
    const offen = masse.filter((m) => !m.abgeleitet && m.wert === null).map((m) => m.buchstabe);
    return offen.length ? `Noch zu messen: ${offen.join(", ")}.` : "Alle Maße sind eingetragen.";
  }

  /** Eine Runde: eigenen Stand schicken, wenn er sich geändert hat, sonst nur nachsehen, was im Handy neu ist. */
  async function runde({ nurHolen = false } = {}) {
    const auftrag = auftragLesen(ordner);
    const id = kennungVon(String(auftrag.drucker_id || "").trim());
    if (!id) {
      zustand = { aktiv: false, verbunden: false, meldung: "", zeit: 0, uebernommen: [] };
      return zustand;
    }
    if (!jarvisAdresse()) {
      zustand = { ...zustand, aktiv: true, verbunden: false, meldung: "Die Adresse von Jarvis steht in keiner CLI-Konfiguration." };
      return zustand;
    }
    let uebernommen = [];
    if (fern === undefined) {
      const s = await serverStand(id);
      try {
        if (s) await vomServer(id, s);
        else fern = s;
      } catch (e) {
        console.error(new Date().toISOString(), "Server:", e.message);
      }
      still = gesendet === "" && Boolean(s) && projektKennung(ordner).kennung === s.kennung;
    }
    try {
      let antwort, modul;
      const staende = [id, ...["modell.mjs", "auftrag.json", "werte.json"].map((n) => dateiStand(ordner, n)), netzStand(ordner), JSON.stringify([druckAngaben(), serverAngaben()])].join("|");
      if (nurHolen) {
        modul = await modellLaden(ordner);
        antwort = await jarvis("drucker_masse_lesen", { drucker_id: id });
      } else if (staende === geprueft && stand !== null) {
        modul = await modellLaden(ordner);
        if (serverOffen) await zumServer(id, modul, zuletztBaubar);
        antwort = await jarvis("drucker_masse_lesen", { drucker_id: id, seit: stand });
      } else {
        const p = await projektNetz(ordner);
        const { gespeichert, sicht, netz, fehlerText } = p;
        modul = p.modul;
        await zumServer(id, modul, Boolean(netz));
        // Gesendet wird genau die Druckdatei, die auch PrusaSlicer bekommt. Fehlen die Druckeinstellungen noch,
        // geht das reine Netz als STL, damit Frank das Modell trotzdem schon sieht.
        let sendung = null, verschiebung = [0, 0, 0], nochEinmal = false;
        if (netz) {
          try {
            const d = await druckdatei(ordner, modul, netz);
            sendung = { datei: d.inhalt, dateiname: d.dateiname, ziel: path.join(ordner, d.dateiname) };
            verschiebung = d.verschiebung;
          } catch {
            sendung = { datei: stl(netz.positionen, netz.dreiecke), dateiname: `${kurzname(modul.name)}.stl`, ziel: null };
            // Sind die Einstellungen gewählt, liegt es an PrusaSlicer (etwa Drucker noch nicht eingerichtet): nächste Runde wieder versuchen.
            nochEinmal = Boolean(auftrag.drucker && auftrag.druckprofil && auftrag.material);
          }
        }
        // Jarvis nimmt höchstens 40 MB an (DruckerFaehigkeit.MAX_BYTES). Größere Dateien (etwa sehr feine
        // heruntergeladene Figuren) gar nicht erst schicken: Sonst lädt jede Runde alles neu hoch und scheitert wieder.
        let zuGross = "";
        if (sendung && sendung.datei.length > JARVIS_GRENZE) {
          if (sendung.ziel) fs.writeFileSync(sendung.ziel, sendung.datei);
          zuGross = `Das Modell ist mit ${Math.round(sendung.datei.length / 1e6)} MB zu groß fürs Handy (Grenze 40 MB). Ansehen und senden geht auf der Seite am Rechner.`;
          sendung = null;
        }
        const masse = jarvisMasse(modul, sicht, gespeichert.zeiten, netz ? linienVon(modul, sicht.werte, netz) : [], verschiebung, gespeichert.festgelegt);
        if (netz) {
          letzteLinien = new Map(masse.map((m) => [m.buchstabe, { von: m.von, bis: m.bis, versatz: m.versatz }]));
        } else {
          // Unbaubar (etwa durch einen Wert aus dem Handy): Die Maßlinien des letzten gültigen Modells bleiben stehen,
          // und der Hinweis nennt Frank den Grund. Sonst verschwänden im Handy alle Buchstaben ohne Erklärung.
          for (const m of masse) Object.assign(m, letzteLinien.get(m.buchstabe) || {});
        }
        const pruef = crypto.createHash("sha1").update(id).update(dateiStand(ordner, "modell.mjs")).update(dateiStand(ordner, "auftrag.json"));
        if (netz) pruef.update(Buffer.from(netz.positionen.buffer, netz.positionen.byteOffset, netz.positionen.byteLength)).update(Buffer.from(netz.dreiecke.buffer, netz.dreiecke.byteOffset, netz.dreiecke.byteLength));
        const dateiKennung = pruef.digest("hex") + (sendung ? `:${sendung.dateiname}` : ":ohne");
        const kennung = `${dateiKennung}:${crypto.createHash("sha1").update(JSON.stringify([masse, druckAngaben()])).digest("hex")}`;
        // Zu groß und noch nie ein Modell dort: Jarvis nähme die Maße ohne Modell nicht an. Nicht senden, nur abgleichen.
        if (zuGross && !modellDort && kennung !== gesendet) {
          console.error(new Date().toISOString(), "Jarvis:", zuGross);
          gesendet = kennung;
        }
        if (kennung !== gesendet && (netz || modellDort)) {
          // Die Druckdatei im Projektordner aktuell halten: Sie ist dieselbe, die an Jarvis geht.
          if (sendung?.ziel) fs.writeFileSync(sendung.ziel, sendung.datei);
          antwort = await senden(id, masse, dateiKennung === gesendeteDatei ? null : sendung, netz ? "" : fehlerText, zuGross);
          gesendet = kennung;
          still = false;
          if (netz && sendung) {
            modellDort = true;
            gesendeteDatei = dateiKennung;
          }
        } else {
          antwort = await jarvis("drucker_masse_lesen", stand === null ? { drucker_id: id } : { drucker_id: id, seit: stand });
        }
        geprueft = nochEinmal ? "" : staende;
      }
      const daten = antwort?.daten;
      if (daten && Array.isArray(daten.masse)) {
        if (daten.stand != null) stand = daten.stand;
        const r = fernUebernehmen(modul, daten.masse, werteLesen(ordner));
        if (r.geaendert.length) {
          speichern(r.neu);
          uebernommen = r.geaendert;
          beiAenderung(r.geaendert);
        }
        if (daten.oeffnen > 0) await oeffnenWunsch(id, daten.oeffnen);
      }
      // offen: Frank hat dieses Teil gerade im Handy vor sich, dann fragt der Helfer schneller nach.
      zustand = { aktiv: true, verbunden: true, meldung: "", zeit: Date.now(), uebernommen, offen: daten?.offen === true };
    } catch (e) {
      geprueft = "";
      stand = null; // die ganze Liste neu holen: Ein offener Wunsch aus dem Handy steht nur dort
      const text = /gibt es nicht/.test(e.message) && /Werkzeug/.test(e.message) ? "Jarvis auf dem Handy kennt den Drucker-Skill noch nicht. Bitte Jarvis aktualisieren." : e.message;
      zustand = { aktiv: true, verbunden: false, meldung: text, zeit: zustand.zeit, uebernommen: [] };
      console.error(new Date().toISOString(), "Jarvis:", text);
    }
    return zustand;
  }

  return {
    /** Runden laufen nacheinander, nie gleichzeitig. */
    runde: (optionen) => (schlange = schlange.then(() => runde(optionen), () => runde(optionen))),
    zustand: () => zustand,
    /** Wartet auf Neues vom Server (die Abfrage bleibt dort bis zu 50 Sekunden offen). Liefert, ob sich hier etwas geändert hat. */
    horchen: async () => {
      const id = kennungVon(String(auftragLesen(ordner).drucker_id || "").trim());
      const ruhe = (ms) => new Promise((r) => setTimeout(r, ms));
      if (!id || !fern) return ruhe(5000).then(() => false);
      const s = await serverStand(id, { seit: fern.nr, warte: 50 });
      if (!s) return ruhe(20000).then(() => false);
      if (s.nr === fern?.nr) return false;
      // Den Wunsch sofort belegen (die Seite weiß dann, dass etwas geschieht), ausführen erst mit dem neuesten Stand.
      const meiner = s.wunsch ? await serverWunsch(id, s.wunsch) : false;
      const arbeit = async () => {
        let neu = false, fehler = null;
        try {
          neu = await vomServer(id, s);
        } catch (e) {
          fehler = e;
        }
        if (meiner && fehler) await server(`projekt/${id}/erledigt`, { methode: "POST", json: { zeit: s.wunsch.zeit, ok: false, meldung: `Der Rechner konnte die neueste Form nicht holen: ${fehler.message}` } });
        else if (meiner) await wunschAusfuehren(id, s.wunsch);
        if (fehler) throw fehler;
        return neu;
      };
      return (schlange = schlange.then(arbeit, arbeit)).catch((e) => {
        console.error(new Date().toISOString(), "Server:", e.message);
        return ruhe(5000).then(() => false);
      });
    },
  };
}

/** Ob das Projekt eine DRUCKER-ID hat (dann wird mit Jarvis abgeglichen). */
export function hatDruckerId(ordner) {
  return /^[A-Za-z0-9]{6,40}$/.test(String(auftragLesen(ordner).drucker_id || "").trim()) && fs.existsSync(path.join(ordner, "modell.mjs"));
}
