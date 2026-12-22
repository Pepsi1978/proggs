// Zugang zu Jarvis (Franks Handy) für den Rückweg des Drucker-Skills: Modell und Maße hinschicken,
// Werte abgleichen. Jarvis ist ein zustandsloser MCP-Server; jeder Aufruf ist ein einzelner HTTP-POST.
// Die Adresse enthält einen geheimen Teil und steht deshalb nur in den Konfigurationen der CLIs und in ~/SK,
// nie im Skill: Sie wird bei jedem Start von dort gelesen und nie ausgegeben.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

const HOME = os.homedir();
let adresse; // undefined = noch nicht gesucht, null = nicht gefunden
let laufendeNummer = 1;

function lies(datei) {
  try {
    return fs.readFileSync(datei, "utf8");
  } catch {
    return null;
  }
}

/** Sucht die Adresse des Jarvis-Servers in den Konfigurationen von Claude Code, Codex und OpenCode, sonst in ~/SK/Jarvis. */
export function jarvisAdresse() {
  if (adresse !== undefined) return adresse;
  adresse = null;
  if (process.env.CAD_SKILL_JARVIS_URL) return (adresse = process.env.CAD_SKILL_JARVIS_URL);
  const gueltig = (u) => (typeof u === "string" && /^https?:\/\//.test(u) ? u : null);
  const ausJson = (text, pfad) => {
    try {
      // Kommentare in .jsonc entfernen, ohne Adressen (https://…) zu zerstören.
      let o = JSON.parse(text.replace(/^\s*\/\/.*$/gm, "").replace(/,(\s*[}\]])/g, "$1"));
      for (const teil of pfad) o = o?.[teil];
      return gueltig(o);
    } catch {
      return null;
    }
  };
  const claude = [process.env.CLAUDE_CONFIG_DIR && path.join(process.env.CLAUDE_CONFIG_DIR, ".claude.json"), path.join(HOME, ".claude.json")].filter(Boolean);
  for (const datei of claude) {
    const text = lies(datei);
    const u = text && ausJson(text, ["mcpServers", "jarvis", "url"]);
    if (u) return (adresse = u);
  }
  const codex = lies(path.join(process.env.CODEX_HOME || path.join(HOME, ".codex"), "config.toml"));
  if (codex) {
    const abschnitt = codex.split(/\r?\n(?=\[)/).find((a) => /^\[mcp_servers\.jarvis\]/.test(a));
    const u = gueltig(abschnitt?.match(/^url\s*=\s*"([^"]+)"/m)?.[1]);
    if (u) return (adresse = u);
  }
  for (const name of ["opencode.jsonc", "opencode.json"]) {
    const text = lies(path.join(process.env.XDG_CONFIG_HOME || path.join(HOME, ".config"), "opencode", name));
    const u = text && ausJson(text, ["mcp", "jarvis", "url"]);
    if (u) return (adresse = u);
  }
  // Zentrale Ablage aller Zugänge: Wo Jarvis in den CLIs nur als claude.ai-Konnektor läuft, steht seine Adresse in keiner Konfiguration.
  return (adresse = gueltig(lies(path.join(HOME, "SK", "Jarvis", "plugin-url.txt"))?.trim().split(/\s/)[0]));
}

/**
 * Ruft ein Werkzeug von Jarvis auf. Liefert { daten, text } oder wirft mit verständlichem Grund.
 * `daten` ist die strukturierte Antwort (bei den drucker_-Werkzeugen die Maßliste), sonst null.
 */
export async function jarvis(werkzeug, argumente = {}, { zeitlimit = 25000 } = {}) {
  const url = jarvisAdresse();
  if (!url) throw new Error("Die Adresse von Jarvis steht in keiner CLI-Konfiguration (mcpServers.jarvis).");
  let antwort;
  try {
    antwort = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json", Accept: "application/json, text/event-stream" },
      body: JSON.stringify({ jsonrpc: "2.0", id: laufendeNummer++, method: "tools/call", params: { name: werkzeug, arguments: argumente } }),
      signal: AbortSignal.timeout(zeitlimit),
    });
  } catch (e) {
    throw new Error(`Jarvis ist nicht erreichbar (${e.name === "TimeoutError" ? "keine Antwort" : "keine Verbindung"}). Ist das Handy an und im Netz?`);
  }
  const roh = await antwort.text();
  if (!antwort.ok) throw new Error(`Jarvis antwortet mit Fehler ${antwort.status}.`);
  let botschaft = null;
  if ((antwort.headers.get("content-type") || "").includes("event-stream")) {
    for (const zeile of roh.split(/\r?\n/)) {
      if (!zeile.startsWith("data:")) continue;
      try {
        const o = JSON.parse(zeile.slice(5).trim());
        if (o.result || o.error) botschaft = o;
      } catch {}
    }
  } else {
    try {
      botschaft = JSON.parse(roh);
    } catch {}
  }
  if (!botschaft) throw new Error("Jarvis hat unverständlich geantwortet.");
  if (botschaft.error) throw new Error(`Jarvis: ${botschaft.error.message || "Fehler"}`);
  const ergebnis = botschaft.result || {};
  const text = (ergebnis.content || []).filter((c) => c.type === "text").map((c) => c.text).join("\n");
  if (ergebnis.isError) throw new Error(`Jarvis: ${text.slice(0, 300) || "Fehler"}`);
  let daten = ergebnis.structuredContent && typeof ergebnis.structuredContent === "object" ? ergebnis.structuredContent : null;
  if (!daten) {
    const i = text.indexOf("{");
    if (i >= 0) {
      try {
        daten = JSON.parse(text.slice(i));
      } catch {
        // Hinter dem JSON kann Jarvis eigene Hinweise anhängen: bis zur letzten schließenden Klammer versuchen.
        try {
          daten = JSON.parse(text.slice(i, text.lastIndexOf("}") + 1));
        } catch {}
      }
    }
  }
  return { daten, text };
}
