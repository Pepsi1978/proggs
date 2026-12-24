# UpdateZentrale: Internet weg, 13 Karten rot, Prüffehler trotzdem an Claude Code übergeben

**Stand:** 24.12.2026 · Windows 11 · UpdateZentrale 1.3.175 · macOS UpdaterZentrale 1.0.113

## Symptom
- Eine Sammelprüfung färbt auf einen Schlag 13 Karten rot (Claude/Codex/OpenCode/Bun/Firebase über
  registry.npmjs.org, uv/Kotlin über api.github.com, Deno, Gradle, Kimi, Antigravity, rustup, KI-Modelle).
- Jede Meldung: „Der Name … ließ sich nicht auflösen (System-DNS und DNS-over-HTTPS)“, rustup
  „os error 11001“, Python „getaddrinfo failed“, git „Could not resolve host: github.com“.
- Die Prüffehler-Übergabe startet trotzdem eine Claude-Code-Sitzung, deren MCP-Server ebenfalls
  mit ENOTFOUND scheitern. Kurz darauf geht das Netz wieder.

## Ursache
Der Rechner hatte kurz gar kein Internet (auch DoH an 1.1.1.1/1.0.0.1 per IP scheiterte), der WLAN-Adapter
blieb aber verbunden. Die einzige Sperre vor der Übergabe war `NetworkInterface.GetIsNetworkAvailable()` –
die ist wahr, sobald irgendein Adapter „up“ ist, auch ohne Internet. macOS genauso: `NWPathMonitor`
meldet `.satisfied` auch dann, wenn DNS und Routing dahinter tot sind. Die 600-ms-Wiederholung in
`Netzdienst.HolenAsync` und die 20 s Ruhezeit überbrücken keinen Ausfall von über einer Minute.

## Vorbeugung (für die ganze Fehlerart, nicht nur DNS)
- `Netzdienst.InternetErreichbarAsync()`: echte Sonde – TCP auf 443 zu 1.1.1.1, 8.8.8.8, 9.9.9.9 per IP
  parallel (keine Namensauflösung: DNS-Cache oder Router-Forwarder antworten auch ohne Uplink), 5 s, Ergebnis 5 s für alle Karten geteilt; in Tests über
  `Netzdienst.InternetPruefer` ersetzbar. macOS: `Internetsonde` (NWConnection zu denselben IPs).
- Sammelprüfung (Windows) wartet bis 90 s auf das Internet, bevor sie startet.
- Übergabe ohne Internet: nichts starten, bis 2 h aufs Netz warten, dann die Karten nachprüfen; nur was
  dann wieder scheitert, kommt zurück.
- Mit Internet bekommt JEDER Prüffehler genau eine Nachprüfung nach 30 s (Timeouts, HTTP 5xx,
  Ratenlimit, DNS-Schluckauf). Erst ein zweiter Fehler geht an Claude Code. Die Marke `Nachgeprueft`
  verhindert, dass sich die Nachprüfung endlos selbst einreiht; eine fehlerfreie Prüfung löscht sie.
- Nachprüfungen warten, bis kein Sammellauf die Karten hält (sonst würde die Prüfung abgewiesen und
  der Fehler ginge verloren). Bekommt die Nachprüfung 30 min keinen Lauf, geht der Fehler markiert weiter; die Marke wird erst direkt vor dem echten Nachprüfen gesetzt.

## Merksatz
„Adapter verbunden“ ist nicht „Internet da“. Vor jeder Fehler-Übergabe eine echte Verbindung prüfen
und den Fehler einmal nachprüfen.
