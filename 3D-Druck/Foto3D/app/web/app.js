import * as THREE from "three";
import { OrbitControls } from "three/addons/OrbitControls.js";

const $ = (id) => document.getElementById(id);
const ANSICHTEN = {
  vorne: ["Vorne", "nötig"],
  links: ["Seite", "Nase zeigt nach links"],
  hinten: ["Hinten", "Rücken zu dir"],
  rechts: ["Andere Seite", "Nase zeigt nach rechts"],
};
const fotos = {};
let aktuell = null; // angezeigtes Modell
let abfrage = 0;

async function hole(pfad, optionen) {
  let antwort;
  try {
    antwort = await fetch(pfad, optionen);
  } catch {
    throw new Error("Das Programm läuft nicht mehr. Bitte „Foto zu 3D“ auf dem Desktop erneut anklicken und diese Seite neu laden.");
  }
  const daten = await antwort.json().catch(() => ({}));
  if (!antwort.ok) throw new Error(typeof daten.detail === "string" ? daten.detail : "Das hat nicht geklappt. Bitte die Eingaben prüfen.");
  return daten;
}

// ---------- Fotos ----------
function setze(ansicht, datei) {
  if (fotos[ansicht]) URL.revokeObjectURL(fotos[ansicht].bild);
  if (datei) fotos[ansicht] = { datei, bild: URL.createObjectURL(datei) };
  else delete fotos[ansicht];
  zeichneFelder();
}

function verteile(dateien, start) {
  const bilder = [...dateien].filter((d) => d.type.startsWith("image/") || /\.(heic|heif)$/i.test(d.name));
  if (!bilder.length) return;
  const folge = Object.keys(ANSICHTEN);
  setze(start, bilder.shift());
  for (const a of folge) if (bilder.length && !fotos[a]) setze(a, bilder.shift());
}

function zeichneFelder() {
  $("felder").replaceChildren(...Object.entries(ANSICHTEN).map(([a, [titel, hilfe]]) => {
    const feld = document.createElement("div");
    feld.className = "feld" + (fotos[a] ? " voll" : "");
    const wahl = document.createElement("button");
    wahl.type = "button";
    wahl.className = "wahl";
    if (fotos[a]) {
      const bild = document.createElement("img");
      bild.src = fotos[a].bild;
      bild.alt = "";
      bild.onerror = () => bild.remove(); // HEIC zeigt der Browser nicht an, verarbeitet wird es trotzdem
      wahl.append(bild);
      wahl.draggable = true;
      wahl.ondragstart = (e) => e.dataTransfer.setData("text/ansicht", a);
    }
    const b = document.createElement("b"), s = document.createElement("small");
    b.textContent = titel;
    s.textContent = hilfe;
    wahl.append(b, s);
    wahl.onclick = () => {
      const eingabe = Object.assign(document.createElement("input"), { type: "file", accept: "image/*,.heic,.heif", multiple: true });
      eingabe.onchange = () => verteile(eingabe.files, a);
      eingabe.click();
    };
    feld.append(wahl);
    if (fotos[a]) {
      const weg = Object.assign(document.createElement("button"), { type: "button", className: "weg", textContent: "×", title: "Foto entfernen" });
      weg.setAttribute("aria-label", `Foto ${titel} entfernen`);
      weg.onclick = () => setze(a, null);
      feld.append(weg);
    }
    feld.ondragover = (e) => { e.preventDefault(); feld.classList.add("ueber"); };
    feld.ondragleave = () => feld.classList.remove("ueber");
    feld.ondrop = (e) => {
      e.preventDefault();
      e.stopPropagation();
      const von = e.dataTransfer.getData("text/ansicht");
      if (!von) { verteile(e.dataTransfer.files, a); zeichneFelder(); return; }
      [fotos[von], fotos[a]] = [fotos[a], fotos[von]];
      for (const k of [von, a]) if (!fotos[k]) delete fotos[k];
      zeichneFelder();
    };
    return feld;
  }));
}
addEventListener("dragover", (e) => e.preventDefault());
addEventListener("drop", (e) => {
  e.preventDefault();
  if (e.dataTransfer.getData("text/ansicht")) return; // eigenes Foto daneben losgelassen
  if (e.dataTransfer.files.length) verteile(e.dataTransfer.files, Object.keys(ANSICHTEN).find((a) => !fotos[a]) || "vorne");
});

// ---------- 3D-Ansicht ----------
const buehne = $("buehne");
const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
buehne.prepend(renderer.domElement);
const szene = new THREE.Scene();
const kamera = new THREE.PerspectiveCamera(35, 1, 1, 5000);
kamera.up.set(0, 0, 1);
const steuerung = new OrbitControls(kamera, renderer.domElement);
szene.add(new THREE.HemisphereLight(0xffffff, 0x6b5f57, 1.5));
const licht = new THREE.DirectionalLight(0xffffff, 2.4);
kamera.add(licht);
licht.position.set(-1.2, 1.4, 0.6);
szene.add(kamera);
let koerper = null, platte = null, letzteGroesse = 0;
const zeichne = () => renderer.render(szene, kamera);
steuerung.addEventListener("change", zeichne);
new ResizeObserver(() => {
  const { clientWidth: b, clientHeight: h } = buehne;
  if (!b || !h) return;
  renderer.setSize(b, h);
  kamera.aspect = b / h;
  kamera.updateProjectionMatrix();
  zeichne();
}).observe(buehne);

function leeren() {
  for (const o of [koerper, platte]) if (o) { szene.remove(o); o.geometry.dispose(); o.material.dispose(); }
  koerper = platte = null;
  zeichne();
}

function stlLesen(puffer) {
  const sicht = new DataView(puffer), n = sicht.getUint32(80, true);
  const orte = new Float32Array(n * 9), normalen = new Float32Array(n * 9);
  for (let i = 0; i < n; i++) {
    const o = 84 + i * 50;
    for (let k = 0; k < 9; k++) {
      orte[i * 9 + k] = sicht.getFloat32(o + 12 + k * 4, true);
      normalen[i * 9 + k] = sicht.getFloat32(o + (k % 3) * 4, true);
    }
  }
  const g = new THREE.BufferGeometry();
  g.setAttribute("position", new THREE.BufferAttribute(orte, 3));
  g.setAttribute("normal", new THREE.BufferAttribute(normalen, 3));
  return g;
}

async function modellZeigen(d, blickBehalten) {
  const antwort = await fetch(`/datei/${d.id}/modell.stl?f=${d.fassung}`);
  if (!antwort.ok) throw new Error("Die Modelldatei fehlt.");
  const geometrie = stlLesen(await antwort.arrayBuffer());
  if (aktuell?.id !== d.id) return geometrie.dispose();
  leeren();
  koerper = new THREE.Mesh(geometrie, new THREE.MeshStandardMaterial({ color: 0xe07a4a, roughness: 0.65 }));
  const [x, y, z] = d.masse, gross = Math.max(x, y, z);
  platte = new THREE.GridHelper(Math.ceil((gross * 1.6) / 20) * 20, Math.ceil((gross * 1.6) / 20) * 2, 0x99908a, 0x99908a);
  platte.material.transparent = true;
  platte.material.opacity = 0.35;
  platte.rotation.x = Math.PI / 2;
  szene.add(koerper, platte);
  const ziel = new THREE.Vector3(0, 0, z / 2);
  if (blickBehalten && letzteGroesse) kamera.position.sub(steuerung.target).multiplyScalar(gross / letzteGroesse).add(ziel);
  else kamera.position.set(gross * 1.1, -gross * 2.1, z / 2 + gross * 0.6);
  letzteGroesse = gross;
  steuerung.target.copy(ziel);
  steuerung.update();
  zeichne();
}

// ---------- Ablauf ----------
const zahl = (v) => v.toLocaleString("de-DE");

function zeige(d) {
  const laeuft = d.stand === "laeuft";
  $("leer").hidden = laeuft || d.stand === "fertig";
  $("leertext").textContent = d.stand === "fehler" ? d.text : "Hier erscheint dein Modell zum Drehen und Ansehen.";
  $("nochmalFehler").hidden = d.stand !== "fehler" || !d.ansichten;
  $("leertext").classList.toggle("fehler", d.stand === "fehler");
  $("fortschritt").hidden = !laeuft;
  $("fertig").hidden = d.stand !== "fertig";
  $("bedienung").hidden = d.stand !== "fertig";
  if (laeuft) {
    $("ftext").textContent = d.text;
    $("fbalken").value = d.anteil;
    $("fzeit").textContent = `${Math.max(0, Math.round((Date.now() - new Date(d.erstellt)) / 1000))} Sekunden`;
  }
  if (d.stand !== "fertig") return;
  $("titel").textContent = d.name;
  $("daten").textContent = `${d.masse.map(zahl).join(" × ")} mm · ${zahl(d.volumen_cm3)} cm³ · ${zahl(d.dreiecke)} Dreiecke · ${d.modell} · ${zahl(d.sekunden)} Sekunden`;
  const gut = d.geschlossen && d.slicer_ok !== false;
  $("pruefung").className = gut ? "gut" : "schlecht";
  $("pruefung").textContent = !gut ? "Modell hat noch Fehler" : d.slicer_ok ? "Druckfertig, von PrusaSlicer geprüft" : "Geschlossenes Modell";
  $("hinweise").replaceChildren(...d.hinweise.map((h) => Object.assign(document.createElement("li"), { textContent: h })));
  $("hoehe").value = d.hoehe;
  $("standflaeche").value = d.standflaeche;
  $("stl").href = `/datei/${d.id}/modell.stl`;
  $("dreimf").href = `/datei/${d.id}/modell.3mf`;
  $("frei").replaceChildren(...d.ansichten.map((a) => Object.assign(new Image(), { src: `/datei/${d.id}/frei-${a}.png`, alt: `Freigestellt: ${ANSICHTEN[a][0]}`, title: `Freigestellt: ${ANSICHTEN[a][0]}` })));
}

async function oeffne(kennung) {
  const runde = ++abfrage;
  $("meldung").textContent = "";
  let vorher = null;
  while (runde === abfrage) {
    let d;
    try {
      d = await hole(`/api/auftrag/${kennung}`);
    } catch (e) {
      d = { id: kennung, stand: "fehler", text: e.message };
    }
    if (runde !== abfrage) return;
    if (aktuell?.id !== d.id || d.stand !== "fertig") leeren();
    aktuell = d;
    zeige(d);
    if (d.stand !== vorher) liste();
    vorher = d.stand;
    if (d.stand === "fertig") await modellZeigen(d).catch((e) => ($("meldung").textContent = e.message));
    if (d.stand !== "laeuft") return;
    await new Promise((f) => setTimeout(f, 700));
  }
}

async function liste() {
  const alle = await hole("/api/auftraege").catch(() => null);
  if (!alle) return; // Server weg: vorhandene Liste stehen lassen
  $("liste").replaceChildren(...(alle.length ? alle.map((d) => {
    const k = Object.assign(document.createElement("button"), { type: "button", className: "eintrag" + (d.id === aktuell?.id ? " an" : "") });
    const bild = d.freigestellt?.length ? Object.assign(new Image(), { src: `/datei/${d.id}/frei-${d.freigestellt[0]}.png`, alt: "", loading: "lazy" }) : document.createElement("i");
    const text = document.createElement("span");
    text.textContent = d.name;
    const wann = new Date(d.erstellt).toLocaleString("de-DE", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" });
    text.append(Object.assign(document.createElement("small"), { textContent: d.stand === "fehler" ? "Fehlgeschlagen" : d.stand === "laeuft" ? "Läuft …" : wann }));
    k.append(bild, text);
    k.onclick = () => oeffne(d.id);
    return k;
  }) : [Object.assign(document.createElement("small"), { textContent: "Noch keine." })]));
}

async function mitKnopf(arbeit) {
  const knoepfe = [...document.querySelectorAll("#fertig button, #nochmalFehler")];
  for (const k of knoepfe) k.disabled = true;
  try {
    await arbeit();
  } catch (e) {
    $("meldung").textContent = e.message;
    if (aktuell?.stand === "fehler") $("leertext").textContent = e.message;
  } finally {
    for (const k of knoepfe) k.disabled = false;
  }
}

$("formular").onsubmit = async (e) => {
  e.preventDefault();
  $("formfehler").textContent = "";
  if (!fotos.vorne) return void ($("formfehler").textContent = "Bitte mindestens das Foto „Vorne“ einfügen.");
  $("los").disabled = true;
  try {
    const daten = new FormData();
    for (const [a, f] of Object.entries(fotos)) daten.append(a, f.datei);
    daten.append("name", $("name").value);
    daten.append("qualitaet", $("qualitaet").value);
    const d = await hole("/api/auftrag", { method: "POST", body: daten });
    oeffne(d.id);
  } catch (f) {
    $("formfehler").textContent = f.message;
  } finally {
    $("los").disabled = false;
  }
};

$("anwenden").onclick = () => mitKnopf(async () => {
  const id = aktuell.id;
  $("meldung").textContent = "Wird angepasst …";
  const d = await hole(`/api/auftrag/${id}/anpassen`, {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ hoehe: Number($("hoehe").value), standflaeche: $("standflaeche").value }),
  });
  if (aktuell?.id !== id) return;
  aktuell = d;
  zeige(d);
  await modellZeigen(d, true);
  $("meldung").textContent = "";
});
$("slicer").onclick = () => mitKnopf(async () => {
  await hole(`/api/auftrag/${aktuell.id}/prusaslicer`, { method: "POST" });
  $("meldung").textContent = "PrusaSlicer öffnet sich.";
});
$("ordner").onclick = () => mitKnopf(() => hole(`/api/auftrag/${aktuell.id}/ordner`, { method: "POST" }));
$("nochmal").onclick = $("nochmalFehler").onclick = () => mitKnopf(async () => {
  const d = await hole(`/api/auftrag/${aktuell.id}/nochmal`, { method: "POST" });
  oeffne(d.id);
});

zeichneFelder();
liste();
hole("/api/stand").then((s) => ($("fassung").textContent = `Version ${s.version}`)).catch(() => {});
