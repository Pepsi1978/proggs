# Kurzcheck: Unreal fernsteuern: Installation, MCP, Python, Canvas und Spracheingabe (Stand 25.12.2026 15:35)
- **Installation:** Launcher mindestens 0.132.0, sonst fehlen Komponenten. C++ mit MSVC 14.50 (14.51 gesperrt), Windows SDK 10.0.26100. Anmeldung und EULA macht ein Mensch.
- **Kosten:** 5 % Royalty erst ab 1 Mio. USD Umsatz je Produkt.
- **MCP:** `AllToolsets` und `ModelContextProtocol` sind in 5.9.0 ab Werk aktiv (`AllToolsets.uplugin:11`, berichtigt 29.12.2026); Editor zuerst starten, dann den Agenten. Adresse `http://127.0.0.1:8000/mcp`, keine Authentifizierung, nur Loopback.
- **Aufrufe nacheinander,** große Serien als ein `execute_python`-Skript, Screenshots einzeln und klein.
- **PIE vor Änderungen stoppen;** nach dem Speichern zurücklesen.
- **Kein eigenes Toolset** für Landschaft, Wasser, Nebel, Foliage-Malen: dort Python oder eigenes Python-Toolset.
- **Imports nur auf oberster Ebene,** Rückgabe ist der letzte Ausdruck, `print` landet im Output Log.
- **Remote Control API** (Port 30010) für kurze feste Befehle, mit `generateTransaction` rückgängig machbar.
- **Spracheingabe:** `/voice` braucht `language` für Deutsch und sendet erst ab drei Wörtern. Lokal: Parakeet v3 oder Whisper turbo mit Silero-VAD.
- **Skriptsteuerung mit Abo:** kein `--bare`, `ANTHROPIC_API_KEY` entfernen, offene Streaming-Sitzung statt Neustart je Befehl.
- **Unreal Canvas** ist eine generative Arbeitsfläche mit Anbieterkosten, kein Levelbau-Werkzeug.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`, Abschnitte 1, 2 und 7. Verwandt: `unreal-weltbau-leistung-und-stabilitaet.md` (Python-Bauskripte, Absturzschutz).
Volltext: `unreal-fernsteuerung-mcp-python-sprache.md`
