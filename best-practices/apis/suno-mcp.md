# Best Practices: Suno MCP (offizieller Remote-MCP) und Suno-Zugriff allgemein

> **Stand:** 09.12.2026 · **Anker:** suno-mcp=beta-2026-10-28 · Recherche: Engine C (Sonnet-Schwarm, 7 Researcher)
> Bug-Gegenseite: [`bugs/apis/suno-mcp.md`](../../bugs/apis/suno-mcp.md) · Projekte: SunoDownload, Jarvis
> Markierung: **offiziell** = suno.com / help.suno.com / öffentliche OAuth-Metadaten; **extern** = Dritt-Blog/Aggregator.

## ⚡ Kurzcheck

| # | Situation | Best Practice | § |
|---|-----------|---------------|---|
| 1 | Suno per KI/Agent ansteuern | Offiziellen MCP `https://api.suno.com/mcp` nutzen (OAuth, kein API-Key), nicht Cookie-/Reseller-Wrapper | §1 |
| 2 | Toolliste gebraucht | Nur nach Login sichtbar (`tools/list` ohne Token = 401). Toolnamen von Composio (`SUNO_MCP_*`) sind NICHT die nativen Namen | §2 |
| 3 | Eigenen Client bauen (z.B. Jarvis/Kotlin) | Erst `/.well-known/oauth-protected-resource/mcp` + `oauth-authorization-server` lesen: DCR, PKCE S256, CIMD, Refresh, Revoke sind da | §3 |
| 4 | Downloads automatisieren | Download-Kontingent (Free 7 lebenslang, Pro 20/Monat, Premier 60, Platinum 120) gilt auch über MCP → nie in Schleifen laden, vorher bestätigen | §4 |
| 5 | Generieren | 10 Credits je Aufruf = 2 Songs; Credit-Stand vorher abfragen; jede kreative Aktion braucht Bestätigung | §4 |
| 6 | Inoffizielle Endpunkte (studio-api-prod) | AGB ab 03.09.2026 verbieten Bots/Scraping und Bezug außerhalb des Download-Kanals → nur bewusst, Konto-Risiko | §5 |

## §1 Was es gibt (offiziell)
- Offizieller Suno-MCP, Beta seit **28.10.2026** (suno.com/release-notes/suno-mcp-beta), Endpunkt `https://api.suno.com/mcp`, Remote über HTTP, Anmeldung mit Suno-Konto. Produktseite: https://suno.com/mcp; Einrichtung: https://help.suno.com/en/articles/14551425; Tarife: https://help.suno.com/en/articles/14486145 („works with all Suno plans, including Free“).
- Genannte Clients: ChatGPT, Claude, Claude Code, Cursor, Gemini, sonst jeder MCP-Client als Custom Connector. Claude Code: `claude mcp add --transport http suno https://api.suno.com/mcp`, dann `/mcp` zum Anmelden.
- Release-Notes nennen anfangs eine Early-Access-Anmeldung; Help-Center erwähnt keine Warteliste mehr (extern: Öffnung für alle am 19.11.2026 gemeldet, nicht verifiziert).
- Keine öffentliche Suno-REST-API: nur geschlossenes Partnerprogramm (Ankündigung 01.07.2026, Portal platform.suno.com, Beta).

## §2 Funktionsumfang
- **Offiziell belegt (Funktionsgruppen, keine Toolnamen):** Songs erzeugen aus Text/Lyrics/Stil (2 Versionen), eigenes Audio hochladen; Cover, Extend, Mashup, Remix, Stems von Bibliotheks-Songs; Cover-Art und Videoclips (nur bezahlte Pläne); Playlists/Workspaces, Voices, Credit-Stand.
- **OAuth-Scopes (offiziell, öffentliche Metadaten):** `library:read`, `library:search`, `library:write`, `download`, `credits:spend`, `profile:read`, `api:v0`, `offline_access` → Bibliothek lesen/suchen, Downloads und Credit-Verbrauch sind vorgesehen.
- **Extern (Composio, 61 Tools, 01.12.2026):** u.a. `SUNO_MCP_AUDIO_ANALYSIS`, `_AUDIO_LYRICS_ALIGNMENT`, `_AUDIO_LISTEN`, `_AUDIO_STEMS_CREATE` (5/25 Credits), `_AUDIO_MIDI` (10 Credits), `_LIBRARY_LIST`, `_LIBRARY_SEARCH`, `_LIBRARY_LIKED`, `_AUDIO_RETRIEVE`, `_AUDIO_DOWNLOAD` (`confirm: true` bei Download-Credit), `_ACCOUNT_USAGE`. Ein Tester zählte am 30.10.2026 32 native Tools. Kein Löschen/Umbenennen belegt.

## §3 Eigener MCP-Client
- Vor dem Bau Metadaten ohne Konto lesen: `https://api.suno.com/.well-known/oauth-protected-resource/mcp` und den dort genannten Authorization-Server (`…/api/v2/external/oauth/.well-known/oauth-authorization-server`). Belegt: Authorization Code + PKCE S256, Dynamic Client Registration, Client-ID-Metadata-Documents, öffentliche Clients, Refresh (`offline_access`), Revocation.
- **Rücksprungadressen (selbst getestet 09.12.2026 per DCR):** eigene App-Schemata (`de.frank…:/…`, `cursor://…`) lehnt Suno mit `invalid_redirect_uri` ab; Loopback `http://127.0.0.1:<port>/callback`, `http://localhost:<port>/…` und `https://…` werden angenommen. Android-App also per Loopback-Empfänger (RFC 8252) wie in Jarvis (`suno/SunoKonto.kt`), nicht per AppAuth-Schema. Authorize mit allen 8 MCP-Scopes + `resource=https://api.suno.com/mcp` leitet auf `suno.com/link-account` (Freigabeseite). Token-Laufzeiten nicht veröffentlicht.
- Alternative ohne eigenen Client: ein LLM-Anbieter mit Remote-MCP-Unterstützung (z.B. Anthropic Messages API `mcp_servers`) bekommt das Bearer-Token; OAuth macht dann trotzdem die App.

## §4 Kosten und Grenzen (offiziell, suno.com/pricing, help.suno.com/en/articles/13614785)
- Free 0 $: 50 Credits/Tag, 7 Download-Trials lebenslang, keine kommerziellen Rechte. Pro 10 $/Monat: 2.500 Credits, 20 Downloads. Premier 30 $: 10.000 Credits, 60 Downloads. Platinum 120 $: 15.000 Credits, 120 Downloads. Kein Übertrag. Re-Downloads desselben Songs zählen nicht erneut.
- Generierung 10 Credits = 2 Songs. Rate-Limits nicht veröffentlicht. Bibliothek lesen kostet nichts (extern belegt).

## §5 Rechtliches
- AGB (gültig ab 03.09.2026, suno.com/terms): Bots/Scraping und Zugriff über nicht vorgesehene Wege verboten; Output nur über Sunos Download-Kanal kommerziell nutzbar. Offizieller MCP ist der vorgesehene Kanal. (Auslegung, keine Rechtsberatung.)

## Quellen
https://suno.com/mcp · https://suno.com/release-notes/suno-mcp-beta · https://help.suno.com/en/articles/14551425 · https://help.suno.com/en/articles/14486145 · https://help.suno.com/en/articles/13614785 · https://suno.com/pricing · https://suno.com/terms · https://api.suno.com/.well-known/oauth-protected-resource/mcp · extern: https://composio.dev/toolkits/suno_mcp · https://www.aimusicpreneur.com/ai-tools-news/how-to-use-suno-mcp/
