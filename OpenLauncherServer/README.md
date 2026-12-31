# OpenLauncher Server

Programmieraufträge von Jarvis auf dem Hostinger-Server: dieselben CLIs, Modelle, Profile und Modi wie auf Mac und Windows, ohne Oberfläche, in tmux. Entstehung und Entscheidungen: `PLAN.md`.

| Teil | Datei | Läuft als |
|---|---|---|
| Launcher-Kern (Profile, Modi, Startskripte, Sitzungen) | `kern/launcher.py` | Bibliothek und `launcher.py starten/liste/schliessen/abgleich` |
| Brücke zum Jarvis-Relay (`X-Jarvis-Rang: server`) | `bruecke/server_bruecke.py` | `jarvis-server-bruecke.service` |
| Server-Konsole (nur im Tunnel, `http://10.8.0.1:8090`) | `web/` | `jarvis-konsole.service` |
| Programmier-Software täglich um 4:30 Uhr Berliner Zeit aktualisieren: CLIs, Browser-Steuerung, Node, npm-Werkzeuge, uv, Android SDK, Trivy, lazygit, Rclone, Bun und Deno. Was gerade läuft oder scheitert, holt der Timer stündlich nach | `kern/clis.py` | `jarvis-clis.timer` |
| Systempakete täglich um 4:30 Uhr: gh, Chrome, .NET, Java, PowerShell, git, CMake, Ninja, ffmpeg und weitere. tmux nie, sonst passt die Fassung nicht mehr zum laufenden Server | `systemd/jarvis-pakete-aktualisieren.sh` (als Kopie in `/usr/local/sbin`) | `jarvis-powershell.timer` |
| Repo vorspulen alle 5 Minuten; Dienste starten bei neuer Fassung selbst neu | `kern/launcher.py abgleich` | `jarvis-repo.timer` |
| Tmux ohne Präfix (`tmux.conf`, beim Konsolenstart auch im laufenden tmux gesetzt), damit Strg+B bei der CLI ankommt | `kern/launcher.py tmux_praefix_aus` | Konsole |
| tmux mit Speicher- und CPU-Deckel | `systemd/jarvis-tmux.service` | enthält alle Sitzungen |
| Jarvis und Second Brain in allen CLIs (Adresse aus `~/SK`, nie im Repo) | `kern/mcp_anbindung.py` | jeder Sitzungsstart, `installieren.sh` und `jarvis-clis.timer` |
| Node.js auf der neuesten LTS halten; nach einem Wechsel der Hauptversion wird Kimi neu installiert | `kern/node_aktualisieren.sh` | `jarvis-clis.timer` |
| Regeln für Sitzungen auf dem Server (gehen dem Profil vor) | `server-zusatz.md` | wird an Profil und Modus gehängt |

**Einrichten:** Vom Mac `~/SK/Jarvis/relay.properties`, `~/SK/Jarvis/adressen.properties`, `~/SK/Jarvis/plugin-url.txt`, `~/SK/Jarvis/fernsteuerung-token.txt` und `~/SK/Android/debug-shared.keystore` und `~/SK/NvidiaDev/.env` und `~/SK/ClaudeCodeOpenRouter/openrouter.key` an dieselbe Stelle unter `/home/jarvis/SK/` kopieren (also `/home/jarvis/SK/NvidiaDev/.env`), aus der `auth.json` von OpenCode die API-Einträge für OpenRouter, Google und OpenCode Go in die des Servers übernehmen (sonst scheitern Modelle dieser Anbieter erst beim Start; LM Studio läuft nur am eigenen Rechner), dann `installieren.sh` als root ausführen (beliebig oft ausführbar). Meldet es `DEPLOY_KEY_FEHLT`, den genannten Schlüssel mit `gh repo deploy-key add --allow-write` eintragen und neu starten. Danach in der Konsole unter System anmelden.

**Fallen auf dem Server:**
- `/etc/hosts` zeigte den eigenen Namen auf 127.0.1.1, die Brücke kam nicht zum Relay. Geändert in `/etc/hosts` und `/etc/cloud/templates/hosts.debian.tmpl`.
- Tests per `ssh … sudo -iu jarvis bash -lc` spiegeln nicht die Umgebung der Sitzungen (11.12.2026: Codex „nicht angemeldet“, OpenCode „UnknownError“, beides falsch). Prüfen über `programmieren` mit `ziel=server` oder `tmux -L jarvis capture-pane`.
- tmux meldet für ein laufendes Startskript immer `bash`. Das Ende einer CLI steht deshalb in `~/.openlauncher/sitzungen/<name>.fertig`.
- Mehrere Sitzungen teilen sich `~/proggs` und die eine `AGENTS.md` (im Repo ignoriert), wie am Mac: Startet eine andere CLI mit anderem Profil, gilt für eine neu lesende Sitzung dessen Fassung.

**Bei einer Neuinstallation:** Kimi fragt beim ersten Start „Trust this folder?“. Einmal von Hand bestätigen, gemerkt wird das in `~/.kimi-code/workspace-trust/`; sonst bleibt jeder Kimi-Auftrag dort stehen.

**Version:** `VERSION`, Form `0.1.9`, angezeigt im Reiter System; pro Commit an diesem Ordner einmal erhöhen.
