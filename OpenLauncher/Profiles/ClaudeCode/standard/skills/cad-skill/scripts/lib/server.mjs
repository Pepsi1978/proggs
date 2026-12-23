// Zugang zum Seiten-Dienst auf Franks Server (server/server.mjs): Dort liegt jedes Projekt, und dort läuft dieselbe Maß-Seite unter
// einer festen Adresse, erreichbar von Handy, Tablet und jedem Rechner. Der Weg führt über das Relay von Jarvis, das den Zugang prüft.
import { jarvisAdresse } from "./jarvis.mjs";

function basis() {
  const u = jarvisAdresse();
  return u && /\/mcp\/?$/.test(u) ? u.replace(/\/mcp\/?$/, "/cad") : null;
}

/** Ein Aufruf. Liefert die Antwort; undefined = Server nicht erreichbar oder zu alt. */
export async function server(weg, { methode = "GET", json, daten, zeitlimit = 20000 } = {}) {
  const b = basis();
  if (!b) return undefined;
  try {
    return await fetch(`${b}/${weg}`, {
      method: methode,
      headers: json ? { "Content-Type": "application/json" } : daten ? { "Content-Type": "application/octet-stream" } : {},
      body: json ? JSON.stringify(json) : daten,
      signal: AbortSignal.timeout(zeitlimit),
    });
  } catch {
    return undefined;
  }
}

/** Stand eines Teils: { nr, kennung, stand, werte, wunsch, url }. null = liegt dort noch nicht, undefined = nicht erreichbar. */
export async function serverStand(id, { seit = 0, warte = 0 } = {}) {
  const r = await server(`projekt/${id}?seit=${seit}&warte=${warte}`, { zeitlimit: (warte + 20) * 1000 });
  if (!r) return undefined;
  const d = await r.json().catch(() => null);
  if ((r.status === 404 || r.status === 410) && d?.fehlt === true) return null;
  return r.ok && d ? d : undefined;
}
