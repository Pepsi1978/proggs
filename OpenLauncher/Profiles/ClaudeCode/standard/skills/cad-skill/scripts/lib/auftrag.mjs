// Was Frank auf der Seite an den Druckeinstellungen wählt, gleich auf dem Rechner und auf dem Server angewendet.
import { WAND_VARIANTEN, wandAus, wandMm } from "./prusa.mjs";

/** Außenwand: nur das, was mitkommt (Variante oder einzelne Millimeter). */
export function wandWaehlen(auftrag, d) {
  const alt = wandAus(auftrag), mm = { ...alt.mm };
  for (const v of WAND_VARIANTEN) if (d?.mm && v.id in d.mm && wandMm(d.mm[v.id]) != null) mm[v.id] = wandMm(d.mm[v.id]);
  const variante = WAND_VARIANTEN.some((v) => v.id === d?.variante) ? d.variante : alt.variante;
  return { ...auftrag, wand: { ...(auftrag.wand && typeof auftrag.wand === "object" ? auftrag.wand : {}), variante, mm } };
}

const STUETZEN = { aus: { support_material: 0 }, auto: { support_material: 1, support_material_auto: 1, support_material_buildplate_only: 0 }, bett: { support_material: 1, support_material_auto: 1, support_material_buildplate_only: 1 } };

/** Druckprofil (Schichthöhe), Stützen und Haftrand. `profile` = bekannte Druckprofile [{ name, passt }]. */
export function druckWaehlen(auftrag, d, profile = []) {
  const e = { ...(auftrag.einstellungen || {}) };
  if (Object.hasOwn(STUETZEN, d?.stuetzen ?? "")) {
    for (const k of Object.keys(STUETZEN.auto)) delete e[k];
    Object.assign(e, STUETZEN[d.stuetzen]);
  }
  if (Number.isFinite(d?.rand) && d.rand >= 0 && d.rand <= 20) {
    e.brim_width = d.rand;
    if (d.rand > 0) e.brim_type = "outer_only";
    else delete e.brim_type;
  }
  const profil = profile.find((p) => p.name === d?.druckprofil && p.passt);
  // Die Schichthöhe kommt aus dem gewählten Profil; ein eigener Wert von früher würde sie überdecken.
  if (profil) delete e.layer_height;
  return { ...auftrag, einstellungen: e, ...(profil ? { druckprofil: profil.name } : {}) };
}

/** Eingaben der Seite prüfen und in die Form von werte.json bringen. */
export function eingabenPruefen(d) {
  const id = (k) => typeof k === "string" && /^[A-Z]{1,2}$/.test(k);
  const paare = (o, gut) => Object.fromEntries(Object.entries(o && typeof o === "object" ? o : {}).filter(([k, v]) => id(k) && gut(v)));
  const liste = (l) => (Array.isArray(l) ? l.filter(id) : []);
  const namen = paare(d?.namen, (v) => typeof v === "string"), zeiten = paare(d?.zeiten, (v) => Number.isFinite(v) && v > 0);
  for (const k in namen) namen[k] = namen[k].slice(0, 200);
  for (const k in zeiten) zeiten[k] = Math.min(Math.round(zeiten[k]), Date.now() + 60000);
  return { werte: paare(d?.werte, Number.isFinite), gemessen: liste(d?.gemessen), geloest: liste(d?.geloest), festgelegt: liste(d?.festgelegt), namen, zeiten };
}
