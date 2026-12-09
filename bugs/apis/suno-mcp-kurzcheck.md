# Suno MCP Kurzcheck (Bugs)

> **Nur der Kurzcheck (Stufe A).** Volltext: [`suno-mcp.md`](suno-mcp.md). Stand 09.12.2026.

## ⚡ Kurzcheck (Stufe A — vor der Arbeit lesen)

| # | Signal / Situation | Sofort-Regel | § |
|---|--------------------|--------------|---|
| 1 | „Needs authentication“ / Login klappt nicht | Early Access evtl. nicht freigeschaltet; offiziellen Status prüfen | §1 |
| 2 | Connector lässt sich in Claude/ChatGPT nicht hinzufügen | Custom Connectors nur in bezahlten Claude-/ChatGPT-Tarifen | §2 |
| 3 | Toolnamen aus Blog/Composio stimmen nicht | Nur `tools/list` nach Login ist maßgeblich | §3 |
| 4 | Download-Kontingent plötzlich leer | MCP-Downloads zählen gegen dasselbe Limit wie die Website | §4 |
| 5 | Composio 402/403/429 | 402 Credits leer; 403 `user_principal_required` = mit API-Key statt suno.com-Login verbunden; 429 Einstellungen | §5 |
| 6 | Inoffizieller Client bricht (Captcha, Feed leer) | hCaptcha bei Generierung, Feed v2→v3, AGB-Risiko | §6 |

