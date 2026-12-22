# Second-Brain-Server — Deployment-Konfiguration

Docker-Compose-Stack fuer Franks selbst gehostetes "zweites Gehirn" auf dem Hostinger VPS.
Strategie/Gesamtplan: `best-practices/second-brain/UMSETZUNGSPLAN.md`.

## Warum diese Dateien im Repo liegen
Portabilitaets-Versicherung fuer den geplanten Umzug (~2028): Der komplette Stack ist hier als
Code/Config gesichert und damit auf jedem Linux-Server 1:1 reproduzierbar. Beim Umzug genuegt:
neuen Server mieten -> diese Configs hochladen -> `.env` aus `~/SK/second-brain/` einspielen ->
`docker compose up -d --build` -> Daten-Volume `qdrant-data/` kopieren.

## Bausteine (Stand 2026-06-23)
| Dienst | Rolle | Port |
|--------|-------|------|
| Qdrant | Vektor-DB / "Such-Schrank" (semantische + gefilterte Suche) | 127.0.0.1:6333 (REST), 6334 (gRPC) |
| brain-api | **Wortwoertlicher 1:1-Dokument-Speicher** (qdrant-client + Gemini-Embedding direkt, KEIN mem0) | 10.8.0.1:8000 (WireGuard) |
| mcp (sb-mcp) | MCP-Server: macht das Gehirn als Werkzeuge fuer Claude Code/OpenCode verfuegbar | 10.8.0.1:8001 (WireGuard) |

**KI (NUR Embeddings, kein LLM im Speicher):** Google Gemini (Cloud) — `gemini-embedding-001` @ 1536 dim,
nur zum Wiederfinden. Seit 2026-06-23 KEIN LLM mehr (mem0 raus): Text geht 1:1 rein und 1:1 raus, keine
KI bearbeitet etwas im Speicher. Aufbereitung passiert VORHER client-seitig. (Ollama/BGE-M3 am 2026-06-22 entfernt.)

## REST-Endpunkte (brain-api)
Alle ausser `/health` und `/` brauchen den Header `Authorization: Bearer $SB_API_KEY`.

| Methode | Pfad | Zweck |
|---------|------|-------|
| GET    | `/health` | Status, Version, Qdrant-Erreichbarkeit, Anzahl Eintraege (ohne Auth) |
| POST   | `/store` | Text 1:1 speichern. Body: `{text, title?, category?, user_id}` (gleicher Titel ERSETZT) |
| GET    | `/by-title?title=…` | Exakt per Titel → ganzes Dokument 1:1 |
| GET    | `/by-category?category=…` | Alle Eintraege einer Kategorie |
| GET    | `/by-date?date=YYYY-MM-DD` | Eintraege eines Speichertags |
| POST   | `/search` | Semantische Suche. Body: `{query, user_id, limit, category?, date?, date_from?, date_to?}` |
| GET    | `/list?user_id=frank` | Titel/Kategorie/Groesse (ohne Volltexte) |
| DELETE | `/by-title?title=…` | Eintrag per Titel loeschen |

Speicher ist **wortwoertlich 1:1** (keine Fakten-Extraktion). Lange Texte werden NUR fuer die Suche
gechunkt; der volle Text liegt 1:1 im Payload. Schema-Details: `best-practices/second-brain/speicher-schema-1zu1.md`.

## Sicherheit
- Alle Dienst-Ports nur an `127.0.0.1` gebunden (nicht oeffentlich). Einziger offener Port nach
  aussen ist SSH; der externe Zugang zum Gehirn kommt spaeter ueber Reverse-Proxy (Caddy+TLS) oder VPN.
- brain-api laeuft als nicht-root-User, Bearer-Token-Auth auf allen Schreib-/Lese-Endpunkten.
- Secrets stehen in `.env` (NICHT im Repo, per globaler `.gitignore`-Regel `.env.*` ausgeschlossen —
  bewusst, damit nie ein echtes Secret committet wird). Backup der `.env` + SSH-Schluessel:
  `~/SK/second-brain/` auf Franks Rechner. Benoetigte Variablen (Vorlage, echte Werte nur lokal/Server):
  ```
  QDRANT_API_KEY=...        # langes Zufalls-Token (Such-Schrank)
  GEMINI_API_KEY=...        # Google Gemini, NUR fuer Embeddings (kein LLM mehr)
  GOOGLE_API_KEY=...        # = GEMINI_API_KEY (google-genai liest auch GOOGLE_API_KEY)
  SB_API_KEY=...            # REST-Bearer-Token: python -c "import secrets;print(secrets.token_urlsafe(48))"
  SB_JARVIS_KEY=...         # nur für das Jarvis-Relay, darf nur /kontext* (= CORTEX_SCHLUESSEL in /opt/jarvis/.env)
  ```

## Zugang von außen (WireGuard-VPN)
Das Gehirn ist **öffentlich unsichtbar** — kein HTTP-Port ist im Internet offen. Der Zugriff
läuft ausschließlich über einen WireGuard-Tunnel (Split-Tunnel). Nur **UDP 51820** ist öffentlich.

- Server-Interface `wg0` = **10.8.0.1/24**. `brain-api` ist an `10.8.0.1:8000` gebunden → nur über
  den Tunnel erreichbar (nicht via `eth0`/öffentlich; bewusst NICHT `0.0.0.0` wegen Docker-UFW-Falle).
- Clients erreichen das Gehirn dann unter **`http://10.8.0.1:8000`** (z.B. `…/health`, `…/store`).
- Boot-Reihenfolge abgesichert: `docker.service` startet nach `wg-quick@wg0` (systemd-drop-in
  `/etc/systemd/system/docker.service.d/wait-for-wireguard.conf`).
- **Kein** IP-Forwarding/MASQUERADE nötig (Dienst läuft AUF dem Host = Split-Tunnel; siehe
  `bugs/server/wireguard.md` #1). Server-Config: `/etc/wireguard/wg0.conf` (chmod 600).
- Secrets (Server- + Client-Keys, `.conf`, QR) liegen NUR auf dem Server + Backup
  `~/SK/second-brain/wireguard/` — niemals im Repo.

**Neues Gerät hinzufügen** (auf dem Server): Client-Keypair mit `umask 077; wg genkey | tee priv | wg
pubkey > pub` erzeugen, in `/etc/wireguard/wg0.conf` einen `[Peer]` mit `PublicKey` + freier
`AllowedIPs = 10.8.0.X/32` ergänzen, `wg syncconf wg0 <(wg-quick strip wg0)` (oder `systemctl restart
wg-quick@wg0`), Client-`.conf` (Address `10.8.0.X/24`, `Endpoint 168.231.83.205:51820`,
`AllowedIPs = 10.8.0.0/24`, `PersistentKeepalive = 25`) erzeugen und ans Gerät geben.
**Nie eine Client-Konfiguration auf ein zweites Gerät kopieren:** Jedes Gerät braucht zwingend ein
eigenes Schlüsselpaar und eine eigene `10.8.0.X`-Adresse. Zwei Geräte mit derselben Peer-Identität
lassen den Server-Endpoint fortlaufend umspringen; Antworten und SSE-Heartbeats landen dann am
falschen Gerät.

## Dateien schnell kopieren (Laufwerke `daten` + `gedanken`)

Die SMB-Freigaben lassen sich im Finder/Explorer einbinden — zum **Stöbern** ist das genau richtig.
Für **viele kleine Dateien** ist der Finder aber der falsche Weg: SMB arbeitet pro Datei seriell,
und bei rund 48 ms Latenz zum VPS dominieren die Round-Trips. Gemessen am 27.08.2026:

| Fall | Finder/Explorer | `cortex-copy` (rclone) | Unterschied |
|------|-----------------|------------------------|-------------|
| **200 Dateien × 50 KB** (Fotos, Dokumente) | 1,5 Dateien/s — brach mit Timeouts ab | **29,8 Dateien/s** | rund **20×** |
| **Wenige große Dateien** | 33,1 Mbit/s | 36,4 Mbit/s | kaum ein Unterschied |

Kurz: **Bei großen Dateien ist der Finder in Ordnung, bei vielen kleinen ist er unbrauchbar.**
Das mitgelieferte Werkzeug wählt das passende Profil automatisch anhand der mittleren Dateigröße
und legt seine rclone-Konfiguration beim ersten Start selbst aus `~/SK/second-brain/samba.env` an:

```bash
# macOS (einmalig: brew install rclone)
second-brain-server/macos/cortex-copy.sh push ~/Fotos daten:Fotos          # hochladen
second-brain-server/macos/cortex-copy.sh pull gedanken:Notizen ~/Notizen   # herunterladen
second-brain-server/macos/cortex-copy.sh sync ~/Projekte daten:Backup      # abgleichen (fragt nach!)
second-brain-server/macos/cortex-copy.sh bench                             # Durchsatz messen
```

```powershell
# Windows (einmalig: winget install Rclone.Rclone)
.\second-brain-server\windows\cortex-copy.ps1 push C:\Fotos daten:Fotos
```

### Windows: schnell einfügen direkt im Explorer (empfohlen)

Damit man den schnellen Weg nicht bewusst wählen muss, gibt es ihn unter Windows als
Kontextmenü-Eintrag. Der Ablauf bleibt exakt der gewohnte:

1. Dateien/Ordner markieren, **Strg+C** (bzw. **Strg+X** zum Verschieben)
2. Zielordner öffnen — egal ob lokal oder auf `Y:`/`Z:`
3. Rechtsklick ins Leere → **„Weitere Optionen anzeigen"** → **„Cortex: Hier schnell einfügen"**
   (**Umschalt+F10** öffnet das alte Menü direkt, ohne den Zwischenschritt)

Das Skript liest die normale Windows-Zwischenablage, erkennt selbst die Richtung
(hoch- oder herunterladen) und ob kopiert oder verschoben werden soll, und wählt
**Profil und Transportweg** nach der mittleren Dateigröße — genau wie `cortex-copy.sh`
unter macOS: Schnitt < 2 MB → SMB mit 64 gleichzeitigen Übertragungen, Schnitt ≥ 2 MB →
**SFTP** über den Schlüssel aus `~/SK/second-brain/id_ed25519`. Fehlt der Schlüssel oder
antwortet SSH nicht, fällt alles auf SMB zurück. Nach einem SFTP-Transfer setzt das Skript
`chown -R frank:frank` auf den Zielpfad, weil SSH als `root` schreibt und die Dateien sonst
über den SMB-Mount nicht mehr änderbar wären.

Gemessen 28.08.2026 auf diesem Rechner (24 MB nach `Y:`): SMB **17 s** gegen SFTP rund
**3 s** (8,2 MiB/s ≈ 68 Mbit/s). Einzelne Dateien werden nach
Elternordner gebündelt und über `--files-from` in **einem** rclone-Aufruf übertragen —
sonst liefen sie wieder nacheinander, also genau in das Problem hinein, das gelöst werden soll.

Eine Windows-Eigenheit nimmt das Skript dabei mit ab: OpenSSH verweigert private Schlüssel,
auf die mehr als der eigene Benutzer zugreifen darf, und Dateien in `%USERPROFILE%` erben ab
Werk Rechte für SYSTEM und Administratoren. Der Schlüssel wird deshalb einmalig per `icacls`
geradegezogen, statt daran zu scheitern.

```powershell
.\second-brain-server\windows\cortex-menu-install.ps1              # einrichten (kein Admin)
.\second-brain-server\windows\cortex-menu-install.ps1 -Entfernen   # wieder entfernen
```

Warum Windows 11 den Eintrag ins erweiterte Menü schiebt: das schlanke Menü nimmt nur
Einträge von signierten Shell-Erweiterungen (`IExplorerCommand`) auf; ein Skript kommt dort
grundsätzlich nicht hinein. Der Kontextmenü-Befehl startet bewusst `powershell.exe -STA` —
die Zwischenablage ist COM und braucht ein Single-Threaded-Apartment, `pwsh` 7 läuft ab Werk
als MTA und würde beim Auslesen scheitern.

### Windows: SMB-Client auf hohe Latenz einstellen

Windows ist ab Werk für ein LAN mit unter 1 ms Latenz konfiguriert. Über den Tunnel kostet
jede dieser Voreinstellungen zusätzliche Round-Trips — spürbar vor allem beim **Blättern**
durch `Y:`/`Z:` und bei mittelgroßen Kopien, die weiterhin über den Explorer laufen:

```powershell
# als Administrator
powershell -ExecutionPolicy Bypass -File .\second-brain-server\windows\cortex-tuning.ps1
.\second-brain-server\windows\cortex-tuning.ps1 -Zeigen         # nur Stand anzeigen
.\second-brain-server\windows\cortex-tuning.ps1 -Zuruecksetzen  # Windows-Standard zurück
```

| Wert | Windows ab Werk | Tunnel-Profil | Warum |
|------|-----------------|---------------|-------|
| `DirectoryCacheLifetime` | 10 s | **60 s** | Der Explorer holt sonst bei jedem Blick das ganze Listing neu — Hauptgrund für das träge Gefühl |
| `FileInfoCacheLifetime` | 10 s | **60 s** | dito für Größe/Datum/Attribute |
| `FileNotFoundCacheLifetime` | 5 s | **30 s** | Programme fragen sehr oft nach nicht existierenden Sidecar-Dateien |
| `MaxCmds` | 50 | **2048** | Pipeline-Tiefe: mehr ausstehende Befehle = mehr Arbeit pro Round-Trip |
| `DormantFileLimit` | 1023 | **4096** | Handles bleiben offen → erneutes Öffnen spart den kompletten Open-Round-Trip |
| `EnableBandwidthThrottling` | an | **aus** | Windows drosselt SMB absichtlich, um andere Verbindungen zu schonen — auf einer WAN-Strecke kostet das direkt Durchsatz |
| `*CacheEntriesMax` (Registry) | 16 / 64 / 128 | **4096 / 32768 / 32768** | die obigen Caches greifen nur, wenn auch genug Einträge hineinpassen |

Die drei Registry-Werte wirken erst nach einem Neustart des Arbeitsstationsdienstes
(`LanmanWorkstation`), am einfachsten per Windows-Neustart; alles andere wirkt sofort.

**Nicht angefasst:** Signing und `smb encrypt`. Beide kosten CPU, aber keine Round-Trips —
Abschalten brächte kaum Tempo und gäbe Sicherheit auf. Der Server verlangt sie ohnehin
(`smb encrypt = required`).

Gemessen 28.08.2026 auf diesem Rechner (31 × 50 KB nach `Y:`, Tuning bereits aktiv):
serielles SMB-Kopieren **23,5 s** gegenüber rund **5 s** über „Hier schnell einfügen".
Der Abstand wächst mit der Dateianzahl, weil das Parallelprofil erst bei vielen Dateien
seine 64 gleichzeitigen Übertragungen ausspielt.

Protokoll: `~/Library/Logs/cortex-copy/` (macOS) bzw. `%LOCALAPPDATA%\cortex-copy\` (Windows).

**Zwei Dinge, die kein Tuning aufhebt:**
- Der Durchsatz ist durch den **Uplink** gedeckelt — bei 60 Mbit/s dauert **1 TB rund 37 Stunden**,
  auch perfekt parallelisiert. Für große Erstbefüllungen ist ein physischer Datenträger schneller
  als jede Leitung; danach nur noch Deltas per `sync`.
- Eine **parallel laufende Last** (großer Download, Cloud-Sync) verfälscht per Bufferbloat jede
  Messung und lässt SMB einbrechen (48 ms → 218 ms Latenz, SMB auf 5 Mbit/s). Vor dem Messen die
  Leitung leerräumen und mit `netstat -ib` gegenprüfen.

Hintergrund, Messreihen und die ausgeschlossenen Fehlerursachen: `bugs/server/samba-wireguard.md`
§14; Vorgehen: `best-practices/server/samba-wireguard.md` §5.

## Cockpit im Browser: HTTPS ohne "Nicht sicher"
Das Web-Cockpit erreicht man über **`https://10.8.0.1`** (Caddy, Port 443 an der WireGuard-IP).
`http://10.8.0.1` wird per 301 dorthin umgeleitet, und Caddy setzt `Strict-Transport-Security`
(max-age 1 Jahr). Der direkte HTTP-Port `10.8.0.1:8003` bleibt für interne Aufrufe bestehen —
im Browser bitte **nicht** benutzen (dort steht zu Recht "Nicht sicher").

Das Zertifikat kommt von Caddys **eigener interner CA** (bewusst kein Let's Encrypt: kein
öffentlicher DNS-Name, keine offenen Ports 80/443 nach außen). Diese CA kennt kein Browser ab
Werk — deshalb muss ihre Wurzel-Bescheinigung **einmal pro Gerät** importiert werden:

```bash
bash ~/proggs/second-brain-server/macos/install-cortex-ca.sh        # macOS (kein sudo nötig)
pwsh -NoProfile -File .\windows\install-cortex-ca.ps1               # Windows (kein Admin nötig)
```

Beide Skripte sind idempotent: Sie holen `root.crt` frisch aus dem `caddy_data`-Volume
(`docker exec sb-caddy cat /data/caddy/pki/authorities/local/root.crt`), entfernen alte Kopien,
importieren in den Benutzer-Zertifikatspeicher und prüfen zum Schluss mit einem echten
HTTPS-Aufruf (`CORTEX_CA_OK`). Sicherungskopie der CA: `~/SK/second-brain/caddy-root-ca.crt`
(gültig bis 2036-05-02). **Chrome danach einmal komplett beenden**, damit er den Speicher neu liest.

## Observability
brain-api schreibt strukturierte JSON-Lines nach `/app/logs/brain-api.jsonl` (Host: `./brain-logs/`,
rotierend) und spiegelt sie nach stdout. Live mitlesen auf dem Server:
```bash
docker compose logs -f brain-api                 # stdout-Strom
tail -f /opt/second-brain/brain-logs/brain-api.jsonl   # Logdatei
# nur Intent-Checkpoints (erwartet vs. tatsaechlich):
grep '"kind": "CHECKPOINT"' /opt/second-brain/brain-logs/brain-api.jsonl
```

## Deployment (auf dem Server, Verzeichnis /opt/second-brain)
```bash
docker network create cortex_bruecke 2>/dev/null || true   # einmalig, gemeinsames Netz mit dem Jarvis-Relay
docker compose up -d --build   # bauen + starten
docker compose ps              # Status
docker compose logs -f         # Logs
docker compose down            # stoppen
```

## Schnelltest (auf dem Server)
```bash
SB=$(grep '^SB_API_KEY=' .env | cut -d= -f2-)
curl -s 10.8.0.1:8000/health | python3 -m json.tool
curl -s -X POST 10.8.0.1:8000/store -H "Authorization: Bearer $SB" \
  -H 'Content-Type: application/json' \
  -d '{"text":"Frank trinkt morgens gerne gruenen Tee","title":"Lieblingsgetraenk","category":"persoenlich","user_id":"frank"}'
curl -s -X POST 10.8.0.1:8000/search -H "Authorization: Bearer $SB" \
  -H 'Content-Type: application/json' -d '{"query":"Was trinkt Frank?","user_id":"frank","limit":3}'
```

## Offene TODOs
- ✅ Qdrant auf `v1.18.2` gepinnt; WireGuard-Zugang + MCP-Endpunkt (sb-mcp) eingerichtet; mem0 raus -> brain-api 1:1.
- Harte Embedding-/Kosten-Caps in der Google AI Studio / Cloud Console setzen (Budget-Stopp, nicht nur Alert).
- **Offsite-Backup von `qdrant-data/`** einrichten + monatlicher Restore-Test (Flugplan Phase 1.1 — naechster Schritt).
- Eigener Gemini-Key fuers Gehirn (Kontingent vom geteilten TVO-Key trennen).
- RAG/Chunking-Ingest fuer Dokumente (z.B. die 3 Direktiven) + Bibliothekar-Agent (Schicht 3, liest nur) — Phase 4.
