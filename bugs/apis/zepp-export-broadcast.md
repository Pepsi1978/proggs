# Zepp-Export-Broadcast (com.huami.health.mcp.EXPORT_DATA)

Stand: 10.12.2026, Zepp 10.11.2-play, am Fold 8 gemessen (Jarvis 1.8.1035, `bio/data/repository/ZeppBodyRepository.kt`).

## -32000 „Internal error, callTool was null“
- Ursache: Zepps interner MCP-Client (`HEALTH-CONTEXT-CLIENT`) ist abgebaut. Zepp baut ihn bei einem Abmelde-Ereignis
  (Grund ≠ BOOT, z. B. TOKEN_EXPIRE) ab und erst beim Öffnen der App (Activity-Start) wieder auf. Ein Start nur über den
  Broadcast (Prozess kalt) aktiviert den Empfänger, baut den Client aber nie auf: 50 s gemessen, ohne Besserung.
- Warten/Wiederholen hilft nicht. Abhilfe: Zepp-Launcher-Activity kurz starten, binnen ~1 s bereit, auch bei
  ausgeschaltetem Bildschirm. Danach zurück zur vorherigen App.
- Reproduzieren ohne Gesundheitsdaten: `am force-stop com.huami.watch.hmwatchmanager`, dann Broadcast mit
  `tools/call` und unbekanntem Tool-Namen: bereit = „Tool not found: …“, kaputt = „callTool was null“.
  `adb shell am broadcast -n com.huami.watch.hmwatchmanager/com.huami.health.matrix.context.broadcast.McpBroadcastReceiver -a com.huami.health.mcp.EXPORT_DATA -f 0x10000020 --es mcpRequest '<json>'`

## Falle bei der Rückkehr
- Bedienungshilfen merken sich oft nur Apps mit Starteintrag; der Startbildschirm (Launcher) hat keinen. Ohne
  Sonderfall landet die Rückkehr in der zuvor genutzten App statt auf dem Startbildschirm.
