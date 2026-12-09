# Bekannte Bugs & Fallen: Suno MCP und Suno-Zugriff

> **PFLICHT-LESEN vor Arbeit an Suno-Anbindungen** (SunoDownload, geplante Jarvis-Anbindung).
> **Stand:** 09.12.2026 (Recherche Engine C, Sonnet-Schwarm).
> **Anker:** suno-mcp=beta-2026-10-28  <!-- maschinenlesbar fuer check-version-anchor.py -->
> Best-Practices-Gegenseite: [`best-practices/apis/suno-mcp.md`](../../best-practices/apis/suno-mcp.md).
> Verwandt: [`bug-cases/2026-09-05-suno-api-feed-statt-bibliothek.md`](../bug-cases/2026-09-05-suno-api-feed-statt-bibliothek.md).

---

## ⚡ Kurzcheck (Stufe A — vor der Arbeit lesen)

| # | Signal / Situation | Sofort-Regel | § |
|---|--------------------|--------------|---|
| 1 | „Needs authentication“ / Login klappt nicht | Early Access evtl. nicht freigeschaltet; offiziellen Status prüfen | §1 |
| 2 | Connector lässt sich in Claude/ChatGPT nicht hinzufügen | Custom Connectors nur in bezahlten Claude-/ChatGPT-Tarifen | §2 |
| 3 | Toolnamen aus Blog/Composio stimmen nicht | Nur `tools/list` nach Login ist maßgeblich | §3 |
| 4 | Download-Kontingent plötzlich leer | MCP-Downloads zählen gegen dasselbe Limit wie die Website | §4 |
| 5 | Composio 402/403/429 | 402 Credits leer; 403 `user_principal_required` = mit API-Key statt suno.com-Login verbunden; 429 Einstellungen | §5 |
| 6 | Inoffizieller Client bricht (Captcha, Feed leer) | hCaptcha bei Generierung, Feed v2→v3, AGB-Risiko | §6 |

## §1 Early-Access-Widerspruch
- **Symptom:** Anmeldung am MCP scheitert („Needs authentication“). **Ursache:** Release-Notes 28.10.2026 nennen Early-Access-Anmeldung, Help-Center sagt „alle Pläne inkl. Free“. **Fix:** auf suno.com/mcp freischalten lassen bzw. Status real testen. Quelle: https://suno.com/release-notes/suno-mcp-beta, https://www.aimusicpreneur.com/ai-tools-news/how-to-use-suno-mcp/

## §2 Free-Pläne der KI-Clients
- **Symptom:** Suno-Connector nicht hinzufügbar. **Ursache:** Claude/ChatGPT Free erlauben keine Custom Connectors; Suno steht nicht im Connector-Verzeichnis. **Fix:** bezahlter Client-Tarif oder Claude Code/Cursor. Gemini nutzt ohne „@Suno“ Lyria. Quelle: https://glitchwire.com/news/suno-releases-official-mcp-server-letting-ai-assistants-generate-music-without-t/

## §3 Falsche Toolnamen
- **Symptom:** Tools wie `suno_generate_music`, `search_library`, `SUNO_MCP_*` existieren am offiziellen Server nicht. **Ursache:** stammen von AceDataCloud/SunoBoard/Composio. **Fix:** nach Login `tools/list` lesen (Dritt-Blog: 32 Tools, 30.10.2026).

## §4 Download-Kontingent
- **Symptom:** Downloads gesperrt. **Ursache:** seit 03.09.2026 Free 7 lebenslang, Pro 20/Monat, Premier 60, Platinum 120, auch für alte Songs und über MCP. **Fix:** Downloads nur einzeln nach Bestätigung, nie in Agentenschleifen; Re-Downloads zählen nicht neu. Quelle: https://help.suno.com/en/articles/13614785

## §5 Composio-Fehlercodes
- 402 = Song-Credits leer; 403 `user_principal_required` bei Bibliothek/Download/Visuals mit API-Key-Konto (nur DCR-OAuth-Login nutzen); `feature_not_on_plan` bei Stems/MIDI auf Free; 429 bei >20 Einstellungsänderungen/Minute. Quelle: https://composio.dev/toolkits/suno_mcp.md

## §6 Inoffizielle Clients (SunoDownload-Weg)
- hCaptcha („Captcha required (version 2)“) bei Generierung, headless scheitert still: https://forum.cursor.com/t/grok-bot-agent-computer-blocked-by-cloudflare-hcaptcha-on-suno-create-often-silent-fails/168082
- Feed vermutlich `/api/feed/v2` → `POST /api/feed/v3` (April 2026, unbestätigt); Clerk-JWT ~1 h, Header `device-id`, `browser-token`: https://docs.rs/crate/suno-cli/0.2.0/source/API_INTELLIGENCE.md
- AGB ab 03.09.2026 verbieten Scraping/Bots und Bezug außerhalb des Download-Kanals → Konto-Risiko. https://suno.com/terms
- AceDataCloud mcp-suno: Toolliste lädt auch mit ungültigem Token (Fehler erst beim Aufruf); Generierung nicht wiederholt absenden (doppelte Abrechnung). https://github.com/AceDataCloud/MCPSuno
