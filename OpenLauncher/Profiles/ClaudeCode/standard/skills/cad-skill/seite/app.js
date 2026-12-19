// Seite des CAD Skills: schwenkbares Modell, beschriftete Maßlinien, Maßfelder und Übergabe an PrusaSlicer.
import * as THREE from "three";
import { OrbitControls } from "three/addons/OrbitControls.js";
import Module from "./vendor/manifold.js";
import { dateienLaden, eingabenFuer, istAbgeleitet, linienVon, modellBauen, werteBerechnen, zahlLesen, zahlText, zusammenfuehren } from "./kern.js";

const $ = (id) => document.getElementById(id);
const neu = (tag, klasse, text) => {
  const e = document.createElement(tag);
  if (klasse) e.className = klasse;
  if (text != null) e.textContent = text;
  return e;
};

const z = {
  stand: null,
  modul: null,
  dateien: new Map(), // fertige Netze aus dem Projektordner (netzDatei in der Modelldatei)
  wasm: null,
  bauten: 0,
  eingaben: {},
  gemessen: new Set(),
  geloest: new Set(),
  namen: {}, // Buchstabe → Name des Maßes zum Zeitpunkt der Eingabe
  zeiten: {}, // Buchstabe → Zeitpunkt der letzten Eingabe (Millisekunden); der neuere Stand gewinnt beim Abgleich
  vomHandy: [], // Buchstaben, die beim letzten Abgleich aus Jarvis übernommen wurden
  werte: {},
  netz: null,
  fehler: [],
  ersteAnsicht: true,
  bestaetigt: false,
  sendet: false,
  ergebnis: null,
  getrennt: false,
  aktiv: null,
};

const FARBE = { mass: 0x1565c0, aktiv: 0xd32f2f, koerper: 0xfa6831, kante: 0x5a2410 };
const NAMEN = {
  fill_density: "Füllung",
  fill_pattern: "Füllmuster",
  perimeters: "Wände",
  layer_height: "Schichthöhe",
  support_material: "Stützen",
  support_material_auto: "Stützen automatisch",
  brim_width: "Rand (Brim)",
  top_solid_layers: "Deckschichten",
  bottom_solid_layers: "Bodenschichten",
  ironing: "Bügeln",
  seam_position: "Naht",
  elefant_foot_compensation: "Elefantenfuß-Ausgleich",
  xy_size_compensation: "XY-Ausgleich",
};

// ------------------------------------------------------------------------------------------------
// 3D-Ansicht
// ------------------------------------------------------------------------------------------------
const buehne = $("buehne");
const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
buehne.appendChild(renderer.domElement);
const szene = new THREE.Scene();
const kamera = new THREE.PerspectiveCamera(35, 1, 0.1, 5000);
kamera.up.set(0, 0, 1);
const steuerung = new OrbitControls(kamera, renderer.domElement);
steuerung.enableDamping = true;
steuerung.dampingFactor = 0.12;
const himmel = new THREE.HemisphereLight(0xffffff, 0x8a8478, 1.2);
himmel.position.set(0, 0, 1);
szene.add(himmel);
const licht1 = new THREE.DirectionalLight(0xffffff, 1.7);
licht1.position.set(1, -1.3, 2);
const licht2 = new THREE.DirectionalLight(0xffffff, 0.6);
licht2.position.set(-1.2, 1, 0.6);
szene.add(licht1, licht2);
const modellGruppe = new THREE.Group();
const linienGruppe = new THREE.Group();
const bettGruppe = new THREE.Group();
szene.add(bettGruppe, modellGruppe, linienGruppe);
const massObjekte = new Map(); // Buchstabe → { material, schild, id }
const schilder = [];

function groesseAnpassen() {
  const b = buehne.clientWidth, h = buehne.clientHeight;
  if (!b || !h) return;
  renderer.setSize(b, h, false);
  kamera.aspect = b / h;
  kamera.updateProjectionMatrix();
}
new ResizeObserver(groesseAnpassen).observe(buehne);
(function schleife() {
  steuerung.update();
  renderer.render(szene, kamera);
  requestAnimationFrame(schleife);
})();

function leeren(gruppe) {
  for (const kind of [...gruppe.children]) {
    gruppe.remove(kind);
    kind.traverse?.((o) => {
      o.geometry?.dispose?.();
      if (o.material && !o.material.userData?.behalten) o.material.dispose?.();
    });
  }
}

const schildTexturen = new Map();
function schildTextur(text, farbe) {
  const schluessel = `${text}:${farbe}`;
  if (schildTexturen.has(schluessel)) return schildTexturen.get(schluessel);
  const c = document.createElement("canvas");
  c.width = c.height = 128;
  const g = c.getContext("2d");
  g.fillStyle = "#ffffff";
  g.beginPath();
  g.arc(64, 64, 62, 0, Math.PI * 2);
  g.fill();
  g.fillStyle = `#${farbe.toString(16).padStart(6, "0")}`;
  g.beginPath();
  g.arc(64, 64, 55, 0, Math.PI * 2);
  g.fill();
  g.fillStyle = "#ffffff";
  g.font = `bold ${text.length > 1 ? 58 : 76}px -apple-system, "Segoe UI", Arial, sans-serif`;
  g.textAlign = "center";
  g.textBaseline = "middle";
  g.fillText(text, 64, 69);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  schildTexturen.set(schluessel, t);
  return t;
}

const Y = new THREE.Vector3(0, 1, 0);
function stab(a, b, r, material) {
  const d = new THREE.Vector3().subVectors(b, a);
  const lang = d.length();
  if (lang < 1e-6) return null;
  const m = new THREE.Mesh(new THREE.CylinderGeometry(r, r, lang, 10), material);
  m.position.copy(a).addScaledVector(d, 0.5);
  m.quaternion.setFromUnitVectors(Y, d.normalize());
  m.renderOrder = 5;
  return m;
}
function spitze(ort, richtung, r, material) {
  const hoch = r * 9;
  const m = new THREE.Mesh(new THREE.ConeGeometry(r * 2.8, hoch, 14), material);
  m.position.copy(ort).addScaledVector(richtung, -hoch / 2);
  m.quaternion.setFromUnitVectors(Y, richtung);
  m.renderOrder = 5;
  return m;
}

function szeneAktualisieren() {
  leeren(modellGruppe);
  leeren(linienGruppe);
  leeren(bettGruppe);
  massObjekte.clear();
  schilder.length = 0;
  const n = z.netz;
  if (!n) return;

  const roh = new THREE.BufferGeometry();
  roh.setAttribute("position", new THREE.BufferAttribute(n.positionen, 3));
  roh.setIndex(new THREE.BufferAttribute(n.dreiecke, 1));
  const geo = roh.toNonIndexed();
  roh.dispose();
  geo.computeVertexNormals();
  modellGruppe.add(new THREE.Mesh(geo, new THREE.MeshStandardMaterial({ color: FARBE.koerper, roughness: 0.78, metalness: 0, flatShading: true })));
  modellGruppe.add(new THREE.LineSegments(new THREE.EdgesGeometry(geo, 28), new THREE.LineBasicMaterial({ color: FARBE.kante })));

  // Druckbett als Raster unter dem Modell (10-mm-Kästchen), damit die Größe sofort einzuschätzen ist.
  const bett = z.stand?.bett || { x: 250, y: 220 };
  const cx = (n.min[0] + n.max[0]) / 2, cy = (n.min[1] + n.max[1]) / 2, z0 = n.min[2];
  const p = [];
  for (let x = -bett.x / 2; x <= bett.x / 2 + 1e-6; x += 10) p.push(cx + x, cy - bett.y / 2, z0, cx + x, cy + bett.y / 2, z0);
  for (let y = -bett.y / 2; y <= bett.y / 2 + 1e-6; y += 10) p.push(cx - bett.x / 2, cy + y, z0, cx + bett.x / 2, cy + y, z0);
  const raster = new THREE.BufferGeometry();
  raster.setAttribute("position", new THREE.Float32BufferAttribute(p, 3));
  bettGruppe.add(new THREE.LineSegments(raster, new THREE.LineBasicMaterial({ color: 0x8a8478, transparent: true, opacity: 0.28 })));

  // Maßlinien mit Buchstaben.
  const diag = Math.hypot(...n.groesse) || 1;
  const r = Math.max(0.05, diag * 0.0032);
  const alleLinien = linienVon(z.modul, z.werte, n);
  // Bei vielen Maßen zeigt die Ansicht von sich aus nur die Linien der gewählten Gruppe oder des gewählten Maßes.
  if (!z.linienArtGewaehlt) $("linienArt").value = alleLinien.length > 14 ? (z.modul.masse.some((m) => m.gruppe) ? "gruppe" : "einzeln") : "alle";
  for (const l of alleLinien) {
    const material = new THREE.MeshBasicMaterial({ color: FARBE.mass, depthTest: false, transparent: true });
    const von = new THREE.Vector3(...l.von), nach = new THREE.Vector3(...l.nach);
    const v = new THREE.Vector3(...(l.versatz || [0, 0, 0]));
    const a = von.clone().add(v), b = nach.clone().add(v);
    const teile = [stab(a, b, r, material)];
    if (v.lengthSq() > 1e-9) {
      const ueber = v.clone().normalize().multiplyScalar(r * 5);
      teile.push(stab(von, a.clone().add(ueber), r * 0.45, material), stab(nach, b.clone().add(ueber), r * 0.45, material));
    }
    const richtung = new THREE.Vector3().subVectors(b, a);
    if (richtung.length() > r * 24) {
      richtung.normalize();
      teile.push(spitze(b, richtung, r, material), spitze(a, richtung.clone().negate(), r, material));
    } else {
      for (const ort of [a, b]) {
        const kugel = new THREE.Mesh(new THREE.SphereGeometry(r * 2.2, 12, 8), material);
        kugel.position.copy(ort);
        kugel.renderOrder = 5;
        teile.push(kugel);
      }
    }
    const staebe = new THREE.Group();
    for (const t of teile) if (t) staebe.add(t);
    linienGruppe.add(staebe);
    const schild = new THREE.Sprite(new THREE.SpriteMaterial({ map: schildTextur(l.id, FARBE.mass), depthTest: false, sizeAttenuation: false, transparent: true }));
    schild.material.userData.behalten = false;
    schild.position.copy(a).add(b).multiplyScalar(0.5);
    schild.scale.setScalar(0.062);
    schild.renderOrder = 10;
    schild.userData.id = l.id;
    linienGruppe.add(schild);
    schilder.push(schild);
    const liste = massObjekte.get(l.id) || [];
    liste.push({ material, schild, staebe });
    massObjekte.set(l.id, liste);
  }
  hervorheben(z.aktiv);
  if (z.ersteAnsicht) {
    z.ersteAnsicht = false;
    groesseAnpassen();
    blick("schraeg");
  }
}

function blick(art) {
  const n = z.netz;
  if (!n) return;
  const box = new THREE.Box3(new THREE.Vector3(...n.min), new THREE.Vector3(...n.max));
  for (const s of schilder) box.expandByPoint(s.position);
  const mitte = box.getCenter(new THREE.Vector3());
  const radius = box.getSize(new THREE.Vector3()).length() / 2 || 10;
  const hochkant = kamera.aspect < 1 ? 1 / kamera.aspect : 1;
  const abstand = (radius / Math.sin(THREE.MathUtils.degToRad(kamera.fov / 2))) * 1.08 * hochkant;
  const richtung = { schraeg: [1, -1.15, 0.85], vorne: [0, -1, 0.0001], oben: [0, -0.0001, 1], rechts: [1, 0, 0.0001] }[art] || [1, -1.15, 0.85];
  kamera.position.copy(mitte).addScaledVector(new THREE.Vector3(...richtung).normalize(), abstand);
  kamera.near = abstand / 200;
  kamera.far = abstand * 30;
  kamera.updateProjectionMatrix();
  steuerung.target.copy(mitte);
  steuerung.update();
}

function hervorheben(id) {
  z.aktiv = id;
  // Sichtbarkeit je nach gewählter Art: 2 = voll, 1 = blass (damit das Modell nie ohne Buchstaben dasteht), 0 = weg.
  const art = $("linienArt").value;
  linienGruppe.visible = art !== "aus";
  const gruppeVon = (b) => z.modul?.masse.find((m) => m.id === b)?.gruppe || "";
  const aktiveGruppe = id ? gruppeVon(id) : null;
  for (const [buchstabe, liste] of massObjekte) {
    const an = buchstabe === id;
    let stufe = 2;
    if (art === "einzeln") stufe = id ? (an ? 2 : 0) : 1;
    else if (art === "gruppe") stufe = id ? (gruppeVon(buchstabe) === aktiveGruppe ? 2 : 0) : 1;
    for (const { material, schild, staebe } of liste) {
      material.color.setHex(an ? FARBE.aktiv : FARBE.mass);
      material.opacity = stufe === 1 ? 0.3 : 1;
      staebe.visible = stufe > 0;
      schild.visible = stufe > 0;
      schild.material.opacity = stufe === 1 ? 0.7 : 1;
      schild.material.map = schildTextur(buchstabe, an ? FARBE.aktiv : FARBE.mass);
      schild.scale.setScalar(an ? 0.08 : stufe === 1 ? 0.046 : 0.062);
      schild.renderOrder = an ? 11 : 10;
    }
  }
  for (const zeile of document.querySelectorAll(".zeile")) zeile.classList.toggle("aktiv", zeile.dataset.id === id);
}

// Klick auf einen Buchstaben am Modell springt ins zugehörige Feld.
const strahl = new THREE.Raycaster();
let gedrueckt = null;
renderer.domElement.addEventListener("pointerdown", (e) => (gedrueckt = [e.clientX, e.clientY]));
renderer.domElement.addEventListener("pointerup", (e) => {
  if (!gedrueckt || Math.hypot(e.clientX - gedrueckt[0], e.clientY - gedrueckt[1]) > 6 || !linienGruppe.visible) return;
  const r = renderer.domElement.getBoundingClientRect();
  strahl.setFromCamera(new THREE.Vector2(((e.clientX - r.left) / r.width) * 2 - 1, -((e.clientY - r.top) / r.height) * 2 + 1), kamera);
  const treffer = strahl.intersectObjects(schilder.filter((s) => s.visible), false)[0];
  if (!treffer) return;
  const feld = document.querySelector(`.zeile[data-id="${treffer.object.userData.id}"] input`);
  if (feld) {
    // Das Feld kann in einer zugeklappten Gruppe liegen oder durch „nur offene“ ausgeblendet sein.
    const gruppe = feld.closest("details");
    if (gruppe) gruppe.open = true;
    if (feld.closest(".zeile").offsetParent === null) {
      $("nurOffene").checked = false;
      $("masse").classList.remove("nur-offene");
    }
    // Ein berechnetes Maß, auf dessen Buchstaben Frank am Modell klickt, wird zum Nachsehen eingeblendet.
    if (feld.closest(".zeile").offsetParent === null) {
      $("masse").classList.add("berechnete");
      uebersichtAktualisieren();
    }
    feld.scrollIntoView({ block: "center", behavior: "smooth" });
    feld.focus({ preventScroll: true });
    feld.select?.();
  }
});
for (const knopf of document.querySelectorAll("#ansichtsknoepfe button")) knopf.addEventListener("click", () => blick(knopf.dataset.blick));
$("linienArt").addEventListener("change", () => {
  z.linienArtGewaehlt = true;
  hervorheben(z.aktiv);
});
$("berechneteZeigen").addEventListener("click", () => {
  $("masse").classList.toggle("berechnete");
  uebersichtAktualisieren();
});
$("nurOffene").addEventListener("change", () => $("masse").classList.toggle("nur-offene", $("nurOffene").checked));

// ------------------------------------------------------------------------------------------------
// Maßfelder
// ------------------------------------------------------------------------------------------------
/** Franks Eingaben, soweit sie zum aktuellen Modell gehören (gleicher Buchstabe, gleicher Name). */
function aktiv() {
  const a = eingabenFuer(z.modul.masse, { werte: z.eingaben, gemessen: [...z.gemessen], geloest: [...z.geloest], namen: z.namen });
  return { werte: a.werte, gemessen: new Set(a.gemessen), geloest: new Set(a.geloest) };
}

function formularBauen() {
  const box = $("masse");
  box.textContent = "";
  const masse = z.modul.masse;
  const zuMessen = masse.filter((m) => !istAbgeleitet(m)).length;
  const berechnet = masse.length - zuMessen;
  $("massErklaerung").textContent =
    berechnet > 0
      ? `Nur ${zuMessen} ${zuMessen === 1 ? "Maß" : "Maße"} selbst messen. ${berechnet} ${berechnet === 1 ? "weiteres ergibt" : "weitere ergeben"} sich daraus (Symmetrie, Rechnung, Fotos) und ${berechnet === 1 ? "wird" : "werden"} automatisch berechnet.`
      : `${zuMessen} ${zuMessen === 1 ? "Maß" : "Maße"} messen und eintragen. Die Buchstaben stehen am Modell.`;
  box.classList.toggle("viele", masse.length > 16);
  $("uebersicht").hidden = masse.length <= 10;
  // Maße mit „gruppe“ stehen unter einer aufklappbaren Überschrift; ohne Gruppen bleibt es eine einfache Liste.
  const mitGruppen = masse.some((m) => m.gruppe);
  const kaesten = new Map();
  const zielFuer = (m) => {
    if (!mitGruppen) return box;
    const name = m.gruppe || "Weitere Maße";
    if (!kaesten.has(name)) {
      const d = neu("details", "gruppe");
      d.open = true;
      d.dataset.gruppe = name;
      const s = neu("summary");
      s.append(neu("span", null, name), neu("span", "zaehler"));
      d.append(s);
      box.append(d);
      kaesten.set(name, d);
    }
    return kaesten.get(name);
  };
  for (const m of masse) {
    const zeile = neu("div", "zeile");
    zeile.dataset.id = m.id;
    zeile.append(neu("span", "marke", m.id));
    const text = neu("div");
    text.append(neu("span", "name", m.name));
    if (m.hinweis) text.append(neu("span", "hinweis", m.hinweis));
    const art = neu("span", "art");
    text.append(art);
    let loesen = null;
    if (istAbgeleitet(m)) {
      loesen = neu("button", "loesen");
      loesen.type = "button";
      loesen.addEventListener("click", () => {
        const warFrei = aktiv().geloest.has(m.id);
        if (warFrei) {
          z.geloest.delete(m.id);
          delete z.eingaben[m.id];
          delete z.namen[m.id];
        } else {
          z.geloest.add(m.id);
          z.eingaben[m.id] = Math.round(z.werte[m.id] * 100) / 100;
          z.namen[m.id] = m.name;
        }
        z.zeiten[m.id] = Date.now();
        geaendert();
        if (!warFrei) feld.focus();
      });
      text.append(loesen);
    }
    const feldBox = neu("div", "feld");
    const feld = neu("input");
    feld.type = "text";
    feld.inputMode = "decimal";
    feld.autocomplete = "off";
    feld.setAttribute("aria-label", `${m.id}: ${m.name} in ${m.einheit || "mm"}`);
    feldBox.append(feld, neu("span", "einheit", m.einheit || "mm"));
    zeile.append(text, feldBox);
    zielFuer(m).append(zeile);

    feld.addEventListener("input", () => {
      if (feld.readOnly) return;
      const v = zahlLesen(feld.value);
      feld.classList.toggle("ungueltig", !Number.isFinite(v));
      if (!Number.isFinite(v)) return;
      z.eingaben[m.id] = v;
      z.gemessen.add(m.id);
      z.namen[m.id] = m.name;
      z.zeiten[m.id] = Date.now();
      geaendert();
    });
    feld.addEventListener("focus", () => hervorheben(m.id));
    feld.addEventListener("blur", () => {
      if (!feld.readOnly && Number.isFinite(z.werte[m.id])) {
        feld.value = zahlText(z.werte[m.id]);
        feld.classList.remove("ungueltig");
      }
    });
    feld.addEventListener("keydown", (e) => {
      if (e.key !== "Enter") return;
      const felder = [...document.querySelectorAll("#masse input:not([readonly])")];
      felder[felder.indexOf(feld) + 1]?.focus();
    });
    zeile.addEventListener("pointerenter", () => hervorheben(m.id));
    zeile.addEventListener("pointerleave", () => {
      const fokus = document.activeElement?.closest?.(".zeile")?.dataset.id || null;
      hervorheben(fokus);
    });
  }
}

function felderAktualisieren() {
  const a = aktiv();
  for (const m of z.modul.masse) {
    const zeile = document.querySelector(`.zeile[data-id="${m.id}"]`);
    if (!zeile) continue;
    const feld = zeile.querySelector("input");
    const art = zeile.querySelector(".art");
    const loesen = zeile.querySelector(".loesen");
    const abgeleitet = istAbgeleitet(m);
    const frei = abgeleitet && a.geloest.has(m.id);
    feld.readOnly = abgeleitet && !frei;
    zeile.classList.toggle("abgeleitet", abgeleitet && !frei);
    zeile.classList.toggle("erledigt", frei || (!abgeleitet && a.gemessen.has(m.id)));
    if (abgeleitet && !frei) {
      feld.value = zahlText(z.werte[m.id]);
      art.className = "art berechnet";
      art.textContent = `berechnet: ${m.grund}`;
      loesen.textContent = "selbst messen";
    } else {
      if (document.activeElement !== feld) feld.value = zahlText(z.werte[m.id]);
      if (frei) {
        art.className = "art gemessen";
        art.textContent = "selbst eingetragen";
        loesen.textContent = "wieder berechnen";
      } else if (a.gemessen.has(m.id)) {
        art.className = "art gemessen";
        art.textContent = "gemessen";
      } else {
        art.className = "art geschaetzt";
        art.textContent = "geschätzt, bitte nachmessen";
      }
    }
  }
  uebersichtAktualisieren();
}

/** Fortschritt über allen Maßen und je Gruppe. */
function uebersichtAktualisieren() {
  const zeilen = [...document.querySelectorAll("#masse .zeile")];
  const zuMessen = zeilen.filter((e) => !e.classList.contains("abgeleitet"));
  const fertig = zuMessen.filter((e) => e.classList.contains("erledigt")).length;
  $("fortschritt").textContent = `${fertig} von ${zuMessen.length} eingetragen${zeilen.length > zuMessen.length ? ` · ${zeilen.length - zuMessen.length} berechnet` : ""}`;
  // Berechnete Maße stehen nicht in der Eingabe; ein Knopf blendet sie zum Nachsehen oder Selbstmessen ein.
  const anzahlBerechnet = zeilen.length - zuMessen.length;
  const knopf = $("berechneteZeigen");
  knopf.hidden = anzahlBerechnet === 0;
  const offen = $("masse").classList.contains("berechnete");
  knopf.textContent = offen
    ? "berechnete Maße ausblenden"
    : `${anzahlBerechnet} ${anzahlBerechnet === 1 ? "berechnetes Maß" : "berechnete Maße"} zeigen (nur zum Nachsehen oder Selbstmessen)`;
  for (const d of document.querySelectorAll("#masse details.gruppe")) {
    const eigene = [...d.querySelectorAll(".zeile")].filter((e) => !e.classList.contains("abgeleitet"));
    d.classList.toggle("nur-berechnet", eigene.length === 0);
    const erledigt = eigene.filter((e) => e.classList.contains("erledigt")).length;
    const zaehler = d.querySelector(".zaehler");
    zaehler.textContent = eigene.length ? `${erledigt} von ${eigene.length}` : "berechnet";
    zaehler.classList.toggle("fertig", erledigt === eigene.length);
    d.classList.toggle("fertig", erledigt === eigene.length);
  }
}

function offeneMasse() {
  if (!z.modul) return [];
  const gemessen = aktiv().gemessen;
  return z.modul.masse.filter((m) => !istAbgeleitet(m) && !gemessen.has(m.id)).map((m) => m.id);
}

/** Ob das Modell größer ist als der Druckraum; wird bei jedem Aufruf frisch bestimmt. */
function zuGross() {
  const n = z.netz;
  if (!n) return false;
  const bett = z.stand?.bett || { x: 250, y: 220, z: 270 };
  return n.groesse[0] > bett.x || n.groesse[1] > bett.y || n.groesse[2] > bett.z;
}

function statusAktualisieren() {
  const meldung = $("meldung");
  const knopf = $("senden");
  meldung.className = "";
  knopf.textContent = "An PrusaSlicer senden";
  const n = z.netz;
  const g = $("groesse");
  if (n) {
    const bett = z.stand?.bett || { x: 250, y: 220, z: 270 };
    const gross = zuGross();
    g.className = gross ? "zu-gross" : "";
    g.textContent = `Größe ${zahlText(n.groesse[0])} × ${zahlText(n.groesse[1])} × ${zahlText(n.groesse[2])} mm · ${zahlText(n.volumen / 1000)} cm³${gross ? ` · zu groß für den Druckraum ${bett.x} × ${bett.y} × ${bett.z} mm` : ""}`;
  }
  if (z.getrennt) {
    meldung.className = "fehler";
    meldung.textContent = "Die Verbindung zum Helfer ist weg. Bitte im Assistenten die Seite neu starten lassen.";
    knopf.disabled = true;
  } else if (z.fehler.length) {
    meldung.className = "fehler";
    meldung.textContent = z.fehler[0];
    knopf.disabled = true;
  } else if (zuGross()) {
    meldung.className = "fehler";
    meldung.textContent = "Das Modell ist größer als der Druckraum.";
    knopf.disabled = true;
  } else if (!z.stand?.druckBereit) {
    meldung.textContent = z.stand?.druckFehler || "Die Druckeinstellungen sind noch nicht gewählt.";
    if (z.stand?.druckFehler) meldung.className = "fehler";
    knopf.disabled = true;
  } else if (z.sendet) {
    meldung.textContent = "Wird an PrusaSlicer übergeben …";
    knopf.disabled = true;
  } else if (z.ergebnis) {
    meldung.className = z.ergebnis.ok ? "gut" : "fehler";
    meldung.textContent = z.ergebnis.meldung;
    knopf.disabled = false;
  } else {
    const offen = offeneMasse();
    // Bei vielen offenen Maßen nur Anzahl und die ersten Buchstaben nennen, sonst wird die Zeile unlesbar.
    const offenText = offen.length > 8 ? `${offen.length} Maße (${offen.slice(0, 5).join(", ")} … ${offen[offen.length - 1]})` : offen.join(", ");
    knopf.disabled = false;
    if (offen.length && z.bestaetigt) {
      meldung.textContent = `Noch nicht nachgemessen: ${offenText}. Zum Senden mit den geschätzten Werten noch einmal klicken.`;
      knopf.textContent = "Trotzdem senden";
    } else if (offen.length) {
      meldung.textContent = `Noch geschätzt: ${offenText}. Am besten erst nachmessen.`;
    } else {
      meldung.textContent = "Alle Maße sind eingetragen.";
    }
  }
}

function druckAnzeigen() {
  const a = z.stand?.auftrag || {};
  const dl = $("druck");
  dl.textContent = "";
  const eintrag = (name, wert) => {
    if (wert == null || wert === "") return;
    dl.append(neu("dt", null, name), neu("dd", null, String(wert)));
  };
  eintrag("Worauf es ankommt", a.prioritaet);
  eintrag("Drucker", a.drucker);
  eintrag("Material", a.material);
  eintrag("Druckprofil", a.druckprofil);
  const w = z.stand?.wand;
  if (w) eintrag("Außenwand", `${w.varianten.find((v) => v.id === w.variante)?.name || w.variante}, ${zahlText(w.dicke)} mm`);
  for (const [k, v] of Object.entries(a.einstellungen || {})) eintrag(NAMEN[k] || k, v === 1 || v === "1" ? "ja" : v === 0 || v === "0" ? "nein" : v);
  if (!a.drucker) dl.append(neu("dd", null, "Noch nicht gewählt."));
  const liste = $("gruende");
  liste.textContent = "";
  for (const g of Array.isArray(a.begruendung) ? a.begruendung : a.begruendung ? [a.begruendung] : []) liste.append(neu("li", null, g));
}

/**
 * Auswahl der Außenwanddicke: drei Varianten per Klick, Millimeter je Variante änderbar. Die Karte wird einmal
 * gebaut und danach nur aufgefrischt: Ein Feld, in dem Frank gerade tippt, behält Fokus und Inhalt.
 */
function wandAnzeigen() {
  const w = z.stand?.wand;
  const karte = $("wandKarte");
  karte.hidden = !w || !z.modul;
  if (karte.hidden) return;
  const box = $("wand");
  if (box.dataset.varianten !== w.varianten.map((v) => v.id).join("|")) {
    box.dataset.varianten = w.varianten.map((v) => v.id).join("|");
    box.textContent = "";
    for (const v of w.varianten) {
      const zeile = neu("div", "wahl");
      zeile.dataset.id = v.id;
      const knopf = neu("button", null, v.name);
      knopf.type = "button";
      knopf.setAttribute("role", "radio");
      knopf.addEventListener("click", () => wandSenden({ variante: v.id }));
      const feld = neu("input");
      feld.type = "text";
      feld.inputMode = "decimal";
      feld.setAttribute("aria-label", `${v.name} in Millimetern`);
      feld.addEventListener("change", () => {
        const n = zahlLesen(feld.value);
        const bisher = z.stand.wand.mm[v.id];
        if (!Number.isFinite(n) || n < 0.3 || n > 30) {
          feld.value = zahlText(bisher);
          $("meldung").className = "fehler";
          $("meldung").textContent = "Die Wanddicke muss zwischen 0,3 und 30 mm liegen.";
          return;
        }
        if (n !== bisher) wandSenden({ mm: { [v.id]: n } });
      });
      feld.addEventListener("keydown", (e) => e.key === "Enter" && feld.blur());
      // Nach dem Tippen den gespeicherten Stand zeigen, falls inzwischen etwas anderes kam.
      feld.addEventListener("blur", () => setTimeout(wandAnzeigen, 0));
      zeile.append(knopf, feld, neu("span", null, "mm"));
      box.append(zeile);
    }
  }
  for (const zeile of box.children) {
    const id = zeile.dataset.id;
    zeile.classList.toggle("gewaehlt", id === w.variante);
    zeile.querySelector("button").setAttribute("aria-checked", String(id === w.variante));
    const feld = zeile.querySelector("input");
    if (document.activeElement !== feld) feld.value = zahlText(w.mm[id]);
  }
}

const WAND_FELDER = ["wand", "auftrag", "auftragStand", "druckBereit", "druckFehler", "bett"];
// Änderungen nacheinander senden, damit eine ältere Antwort nie eine neuere Eingabe zurückdreht.
let wandKette = Promise.resolve();
let wandZaehler = 0; // steigt mit jeder gespeicherten Wand-Änderung
function wandSenden(daten) {
  wandKette = wandKette.then(async () => {
    try {
      const r = await fetch("api/wand", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(daten) });
      if (!r.ok) throw new Error();
      const neuerStand = await r.json();
      // Nur die Druck-Angaben übernehmen: Modell- und Handy-Stand erkennt weiter die regelmäßige Abfrage.
      for (const k of WAND_FELDER) z.stand[k] = neuerStand[k];
      wandZaehler++;
      z.ergebnis = null;
      druckAnzeigen();
      wandAnzeigen();
      statusAktualisieren();
    } catch {
      $("meldung").className = "fehler";
      $("meldung").textContent = "Die Wanddicke konnte nicht gespeichert werden: Der Helfer antwortet nicht.";
    }
  });
}

function fotosAnzeigen() {
  const box = $("fotos");
  const namen = z.stand?.fotos || [];
  box.hidden = namen.length === 0;
  if (box.dataset.stand === namen.join("|")) return;
  box.dataset.stand = namen.join("|");
  box.textContent = "";
  for (const name of namen) {
    const link = neu("a");
    link.href = `projekt/fotos/${encodeURIComponent(name)}`;
    link.target = "_blank";
    link.rel = "noopener";
    const bild = neu("img");
    bild.src = link.href;
    bild.alt = `Foto ${name}`;
    bild.loading = "lazy";
    link.append(bild);
    box.append(link);
  }
}

// ------------------------------------------------------------------------------------------------
// Rechnen, speichern, senden
// ------------------------------------------------------------------------------------------------
async function geometrieLaden() {
  const wasm = await Module({ locateFile: () => new URL("./vendor/manifold.wasm", import.meta.url).href });
  wasm.setup();
  return wasm;
}

function rechnen() {
  const a = aktiv();
  const { werte, fehler } = werteBerechnen(z.modul.masse, a.werte, [...a.geloest]);
  z.werte = werte;
  z.fehler = [...fehler];
  if (!fehler.length) {
    try {
      z.netz = modellBauen(z.modul, z.wasm, werte, z.dateien);
    } catch (e) {
      z.fehler.push(e?.message ? e.message : "Das Modell lässt sich mit diesen Werten nicht bauen.");
    }
    // Der Geometriekern gibt Speicher nicht von selbst frei: nach vielen Neuberechnungen frisch laden.
    if (++z.bauten % 40 === 0) geometrieLaden().then((w) => (z.wasm = w)).catch(() => {});
  }
  felderAktualisieren();
  szeneAktualisieren();
  statusAktualisieren();
}

let rechenUhr = 0, speicherUhr = 0;
function geaendert() {
  z.bestaetigt = false;
  z.ergebnis = null;
  felderAktualisieren();
  clearTimeout(rechenUhr);
  rechenUhr = setTimeout(rechnen, 120);
  clearTimeout(speicherUhr);
  speicherUhr = setTimeout(speichern, 700);
}

function speicherDaten() {
  return { werte: z.eingaben, gemessen: [...z.gemessen], geloest: [...z.geloest], namen: z.namen, zeiten: z.zeiten };
}

/** Übernimmt einen Stand vom Helfer (Datei oder Handy): je Buchstabe gilt der neuere Zeitstempel, bei Gleichstand der vom Helfer. */
function standUebernehmen(gespeichert) {
  const d = zusammenfuehren(speicherDaten(), gespeichert || {});
  z.eingaben = d.werte;
  z.gemessen = new Set(d.gemessen);
  z.geloest = new Set(d.geloest);
  z.namen = d.namen;
  z.zeiten = d.zeiten;
}

/** Zeile zum Abgleich mit Jarvis über den Maßfeldern; ohne DRUCKER-ID im Projekt bleibt sie weg. */
function jarvisAnzeigen() {
  const j = z.stand?.jarvis;
  const e = $("jarvis");
  e.hidden = !j?.aktiv;
  if (!j?.aktiv) return;
  e.className = j.verbunden ? "verbunden" : "getrennt";
  e.textContent = j.verbunden
    ? "Abgleich mit Jarvis läuft: Eingaben hier und im Handy gelten beide, der zuletzt eingetragene Wert zählt."
    : `Kein Abgleich mit Jarvis: ${j.meldung || "Das Handy antwortet nicht."} Es gelten die Werte dieser Seite.`;
}

function speichern() {
  fetch("api/werte", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(speicherDaten()) }).catch(() => {});
}

$("senden").addEventListener("click", async () => {
  if (z.sendet || !z.netz || z.fehler.length || zuGross()) return;
  if (offeneMasse().length && !z.bestaetigt) {
    z.bestaetigt = true;
    z.ergebnis = null;
    statusAktualisieren();
    return;
  }
  z.sendet = true;
  z.ergebnis = null;
  z.vomHandy = [];
  statusAktualisieren();
  // Zuerst abgleichen: Was Frank eben noch im Handy eingetragen hat, gehört in das Modell, das gedruckt wird.
  clearTimeout(speicherUhr);
  let jarvisHinweis = "";
  try {
    const vorher = JSON.stringify(aktiv().werte);
    const r = await fetch("api/abgleich", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(speicherDaten()) });
    if (r.ok) {
      z.stand = await r.json();
      standUebernehmen(z.stand.gespeichert);
      jarvisAnzeigen();
      const a = aktiv().werte;
      const alt = JSON.parse(vorher);
      z.vomHandy = z.modul.masse.map((m) => m.id).filter((id) => a[id] !== alt[id]);
      if (z.vomHandy.length) jarvisHinweis = ` Aus dem Handy übernommen: ${z.vomHandy.join(", ")}.`;
      else if (z.stand.jarvis?.aktiv && !z.stand.jarvis.verbunden) jarvisHinweis = " Jarvis war nicht erreichbar, es gelten die Werte dieser Seite.";
    }
  } catch {
    // Ohne Antwort des Helfers scheitert gleich auch das Senden und meldet das.
  }
  clearTimeout(rechenUhr);
  rechnen();
  if (!z.netz || z.fehler.length || zuGross()) {
    z.sendet = false;
    statusAktualisieren();
    return;
  }
  try {
    const n = z.netz;
    const kopf = new TextEncoder().encode(JSON.stringify({ ...speicherDaten(), punkte: n.positionen.length / 3, dreiecke: n.dreiecke.length / 3 }));
    const start = 4 + kopf.length + ((4 - (kopf.length % 4)) % 4);
    const puffer = new ArrayBuffer(start + n.positionen.byteLength + n.dreiecke.byteLength);
    new DataView(puffer).setUint32(0, kopf.length, true);
    new Uint8Array(puffer).set(kopf, 4);
    new Uint8Array(puffer).set(new Uint8Array(n.positionen.buffer, n.positionen.byteOffset, n.positionen.byteLength), start);
    new Uint8Array(puffer).set(new Uint8Array(n.dreiecke.buffer, n.dreiecke.byteOffset, n.dreiecke.byteLength), start + n.positionen.byteLength);
    const antwort = await fetch("api/senden", { method: "POST", headers: { "Content-Type": "application/octet-stream" }, body: puffer });
    z.ergebnis = await antwort.json();
    if (typeof z.ergebnis?.meldung !== "string") z.ergebnis = { ok: false, meldung: "Die Übergabe ist fehlgeschlagen." };
    else if (z.ergebnis.ok) z.ergebnis.meldung += jarvisHinweis;
  } catch {
    z.ergebnis = { ok: false, meldung: "Die Übergabe ist fehlgeschlagen: Der Helfer antwortet nicht." };
  }
  z.sendet = false;
  z.bestaetigt = false;
  statusAktualisieren();
});

async function modellLaden() {
  z.modul = await import(`./projekt/modell.mjs?v=${encodeURIComponent(z.stand.modellStand)}`);
  z.dateien = await dateienLaden(z.modul, async (name) => {
    const r = await fetch(`projekt/netz/${encodeURIComponent(name)}?v=${encodeURIComponent(z.stand.modellStand)}`);
    if (!r.ok) throw new Error(`Die Netzdatei „${name}“ fehlt im Projektordner.`);
    return r.arrayBuffer();
  });
  // Eingaben bleiben vollständig erhalten, auch wenn ein Buchstabe gerade fehlt oder anders heißt:
  // Was nicht zum aktuellen Modell passt, wird beim Rechnen übergangen (siehe aktiv()), nie gelöscht.
  const name = z.modul.name || "Modell";
  $("titel").textContent = name;
  document.title = `${name} · CAD Skill`;
  formularBauen();
}

async function standHolen() {
  const r = await fetch("api/stand", { cache: "no-store" });
  if (!r.ok) throw new Error("stand");
  return r.json();
}

async function start() {
  try {
    z.wasm = await geometrieLaden();
    z.stand = await standHolen();
    const g = z.stand.gespeichert || {};
    for (const [k, v] of Object.entries(g.werte || {})) if (Number.isFinite(v)) z.eingaben[k] = v;
    z.gemessen = new Set(g.gemessen || []);
    z.geloest = new Set(g.geloest || []);
    z.namen = g.namen && typeof g.namen === "object" ? { ...g.namen } : {};
    z.zeiten = g.zeiten && typeof g.zeiten === "object" ? { ...g.zeiten } : {};
    $("fassung").textContent = `CAD Skill ${z.stand.skillVersion}`;
    await modellLaden();
    druckAnzeigen();
    wandAnzeigen();
    fotosAnzeigen();
    jarvisAnzeigen();
    rechnen();
  } catch (e) {
    $("meldung").className = "fehler";
    $("meldung").textContent = `Die Seite konnte das Modell nicht laden: ${e?.message || e}`;
    return;
  }
  // Änderungen des Assistenten an Modell oder Druckeinstellungen kommen ohne Neuladen an.
  setInterval(async () => {
    try {
      const zaehlerVorher = wandZaehler;
      const neuerStand = await standHolen();
      // Kam während der Abfrage eine Wand-Änderung zurück, ist deren Stand neuer als diese Antwort.
      if (wandZaehler !== zaehlerVorher) for (const k of WAND_FELDER) neuerStand[k] = z.stand[k];
      const modellNeu = neuerStand.modellStand !== z.stand.modellStand;
      const auftragNeu = neuerStand.auftragStand !== z.stand.auftragStand || neuerStand.druckBereit !== z.stand.druckBereit;
      const warGetrennt = z.getrennt;
      const fernNeu = neuerStand.fernZaehler !== z.stand.fernZaehler;
      z.getrennt = false;
      z.stand = neuerStand;
      jarvisAnzeigen();
      if (fernNeu && !z.sendet) {
        // Im Handy wurde etwas eingetragen: übernehmen, Felder und Modell nachführen.
        standUebernehmen(neuerStand.gespeichert);
        z.ergebnis = null;
        z.bestaetigt = false;
        if (!modellNeu) rechnen();
      }
      if (modellNeu) {
        try {
          await modellLaden();
          z.ergebnis = null;
          rechnen();
        } catch (e) {
          z.fehler = [`Die Modelldatei hat einen Fehler: ${e?.message || e}`];
          statusAktualisieren();
        }
      }
      if (auftragNeu) {
        druckAnzeigen();
        wandAnzeigen();
      }
      fotosAnzeigen();
      if (auftragNeu || warGetrennt) {
        if (auftragNeu) z.ergebnis = null;
        statusAktualisieren();
        if (auftragNeu && !modellNeu) szeneAktualisieren();
      }
    } catch {
      if (!z.getrennt) {
        z.getrennt = true;
        statusAktualisieren();
      }
    }
  }, 2000);
}
start();
