# Jarvis-Brücken erreichen das Relay nicht: filternder WLAN-Resolver liefert für reine IPv4-Abfragen Sperradressen (12.12.2026)

**Stand:** 12.12.2026 · Windows 11, Power-PC im WLAN mit DNS 156.154.70.25/71.25 (UltraDNS/Vercara) · betrifft PC-Brücke,
Wecker von JarvisWindows, `jarvis_hook.py`, `jarvis_anhaenge.py`, Dialogwächter, Victron, grundsätzlich alles, was IPv4 erzwingt.

## Symptom
- `pc_status` am Handy: „Power-PC: nicht erreichbar (letzte Meldung vor 16 Stunden)“, obwohl der Rechner läuft und
  `jarvis_windows_power_lesen` die App als erreichbar meldet.
- `%LOCALAPPDATA%\JarvisPcBruecke\bruecke.log`: alle 31 s `curl 28: Failed to connect to srv1774016.hstgr.cloud:443 after 21 s`
  (6648 Zeilen seit 19.11.). `%LOCALAPPDATA%\JarvisWindows\wecker-power.log`: `Fehler: HTTP 000` (4159 Zeilen).
- Ping auf 168.231.83.205 geht, `ssh` geht, `Test-NetConnection -Port 443` geht, die App hält offene Verbindungen.

## Ursache
- Brücke, Wecker und die Python-Teile erzwingen IPv4 (`curl -4`, `socket.getaddrinfo(..., AF_INET)`), eingeführt gegen
  nicht geroutetes IPv6 (`desktop/dotnet-httpclient-ipv6-haenger.md`).
- Eine reine A-Abfrage landet hier beim filternden WLAN-Resolver und liefert **156.154.112.39 / 156.154.113.39** (Sperradressen,
  nehmen keine Verbindung an). Belegt: `Resolve-DnsName srv1774016.hstgr.cloud -Type A -Server 156.154.70.25`,
  `curl -4 -v` („Trying 156.154.112.39:443“), Python `getaddrinfo(host, 443, AF_INET)` → nur Sperradressen;
  ohne Familienvorgabe → 168.231.83.205 und 2a02:4780:7:1f3b::1. Am Server (tcpdump) kamen keine SYN dieses PCs an.
- Mit `--resolve srv1774016.hstgr.cloud:443:168.231.83.205` antwortet das Relay in 0,2 s. Der Server ist in Ordnung.

## Behebung (Vorbeugung für die ganze Fehlerart, IPv6 halb kaputt und Sperradressen)
- **Python:** `Jarvis/werkzeuge/pc-bruecke/jarvis_netz.py` ersetzt `socket.getaddrinfo`: Adressen aus IPv4-Abfrage und Abfrage
  ohne Familie (IPv4 zuerst), gestaffelt-paralleler Wettlauf (250 ms Abstand, 3 s Frist), bei Port 443 gewinnt nur ein
  geprüfter TLS-Handshake (eine Sperrseite mit offenem 443 verliert), ohne Gewinner DNS-over-HTTPS bei 1.1.1.1/1.0.0.1
  (parallel, ohne Proxy, Rekursionssperre). Zurück kommt nur der Gewinner, ohne Gewinner das alte Nur-IPv4-Ergebnis (nie
  eine Mischliste, die create_connection Adresse für Adresse mit vollem Zeitlimit abarbeiten würde). Gewinner 120 s,
  Fehlschlag 60 s gemerkt, im Speicher und in `%TEMP%\jarvis_netz.json` für alle Prozesse: Hook-Prozesse zahlen nichts
  (gemessen kalt 0,86 s, warm 0,17 s, Fehlschlag einmal 6,1 s). Nutzt `_socket.getaddrinfo`, damit eine schon umgebogene
  Funktion nicht als Original gilt. Eingebunden in `jarvis_pc_bruecke.py` (Mac), `jarvis_hook.py`, `jarvis_anhaenge.py`,
  `windows-fernsteuerung/dialogwaechter.py` (alle mit Rückfall auf „nur IPv4“, falls der Import scheitert);
  `jarvis_victron.py` gibt curl die geprüfte Adresse per `--resolve`.
- **PowerShell (Brücke, Wecker):** Netzwege der Reihe nach `-4` → ohne Familie → `--resolve` mit DoH-Adresse; der zuletzt
  erfolgreiche bleibt, Wechsel nur bei Fehlern im Verbindungsaufbau (curl 6, 7, 28 mit „Failed to connect“/„Connection timed
  out“/„Resolving timed out“/„Could not resolve“, nicht „Operation timed out“ am Ende des Long-Polls) oder falschem TLS
  (35, 51, 58, 60); `$ErrorActionPreference = 'Continue'` lokal in `Rufe`, damit stderr nie zum Abbruch wird; `--connect-timeout 8`
  statt 21 s Windows-Standard. Gemessen: vorher jede Abfrage nach 21 s abgebrochen, nachher einmalig 8,2 s Wechsel, dann 0,15 s.

## Erkennen
`curl -4 -v https://<host>/` zeigt „Trying 156.154.x.x“ oder eine andere fremde Adresse; `Get-DnsClientServerAddress` nennt
156.154.70.25/71.25 am WLAN. Python: `socket.getaddrinfo(host, 443, socket.AF_INET)` gegen `socket.getaddrinfo(host, 443)`.

## Nicht tun
- DNS-Server am Adapter umstellen oder IPv6 abschalten (Systemänderung, fremdes Netz möglich).
- Nur `-4` streichen: Auf Netzen mit nicht geroutetem IPv6 und Sperradressen scheitert auch Dual-Stack.
- Die Brücke nur über die Aufgabenplanung neu starten; sie lädt eine geänderte Fassung selbst neu.

## Auch in JarvisWindows (behoben 23.12.2026, 1.0.87/1.0.88)
`VerbindeIPv4Zuerst` probierte Adressen nacheinander, je 10 s: Am Power-PC liefert `GetHostAddresses` nur die beiden Sperradressen und die echte
IPv6, also 2 × 10 s = Frist von `initialize` → beim App-Start „Handy-Jarvis nicht erreichbar: Zeitüberschreitung der Anfrage.“.
Seitdem gestaffelter Wettlauf (`JarvisWindows/Sources/Gehirn/Verbindungswettlauf.cs`, 250 ms), auch für Sprachdienste und Konsolen-Anmeldung:
bei gleicher DNS-Antwort 2,2 s nach dem Start verbunden. Kein DoH-Rückfall: Liefert DNS nur Sperradressen, scheitert die Verbindung weiter.

## Gleiche Meldung, andere Ursache: Anfrage auf toter Handyverbindung verloren (02.01.2027, JarvisWindows 1.0.103/1.0.104)
Erkennen am Server: `docker logs --since <Zeit> jarvis-relay` zeigt „Handy getrennt/verbunden“ und dazu `tools/list -> 200 (75007 ms)`. Behoben im
Client durch erneutes Anfragen (`Nachfassen.cs`); der Relay stellt verlorene Anfragen nach der Rückkehr des Handys weiterhin nicht neu zu.

## Vom Mac aus mit dem Power-PC arbeiten (Logbuch lesen, JarvisWindows installieren)
- `jarvis_windows_power_sprechen` läuft oft nach 60 s in „The operation timed out“ (9 von 17 Aufrufen). Die Nachricht ist trotzdem angekommen: nie
  erneut senden, Antwort mit `jarvis_windows_power_lesen` holen, in derselben Runde andere Arbeit erledigen. Kleine Fragen antworten rechtzeitig.
- Installieren: Agent holt das Repo und startet `publish.ps1 -Geraet power -ImHintergrund` losgelöst (Start-Process), denn die App beendet sich dabei.
  Beleg: Im Relay-Protokoll erscheint `ua=JarvisWindows/<neue Version>` (02.01.2027: nach gut einer Minute).
