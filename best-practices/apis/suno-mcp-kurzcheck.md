# Suno MCP Kurzcheck

> **Nur der Kurzcheck (Stufe A).** Volltext: [`suno-mcp.md`](suno-mcp.md). Stand 09.12.2026.

## ⚡ Kurzcheck

| # | Situation | Best Practice | § |
|---|-----------|---------------|---|
| 1 | Suno per KI/Agent ansteuern | Offiziellen MCP `https://api.suno.com/mcp` nutzen (OAuth, kein API-Key), nicht Cookie-/Reseller-Wrapper | §1 |
| 2 | Toolliste gebraucht | Nur nach Login sichtbar (`tools/list` ohne Token = 401). Toolnamen von Composio (`SUNO_MCP_*`) sind NICHT die nativen Namen | §2 |
| 3 | Eigenen Client bauen (z.B. Jarvis/Kotlin) | Erst `/.well-known/oauth-protected-resource/mcp` + `oauth-authorization-server` lesen: DCR, PKCE S256, CIMD, Refresh, Revoke sind da | §3 |
| 4 | Downloads automatisieren | Download-Kontingent (Free 7 lebenslang, Pro 20/Monat, Premier 60, Platinum 120) gilt auch über MCP → nie in Schleifen laden, vorher bestätigen | §4 |
| 5 | Generieren | 10 Credits je Aufruf = 2 Songs; Credit-Stand vorher abfragen; jede kreative Aktion braucht Bestätigung | §4 |
| 6 | Inoffizielle Endpunkte (studio-api-prod) | AGB ab 03.09.2026 verbieten Bots/Scraping und Bezug außerhalb des Download-Kanals → nur bewusst, Konto-Risiko | §5 |

