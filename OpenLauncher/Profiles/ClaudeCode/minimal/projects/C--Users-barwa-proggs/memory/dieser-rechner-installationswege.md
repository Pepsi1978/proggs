---
name: dieser-rechner-installationswege
description: "Auf diesem Windows-Rechner liegen LM Studio, Claude/Codex CLI anders als im Katalog-Standard, Stream Deck fehlt ganz"
metadata: 
  node_type: memory
  type: project
  originSessionId: 0ba21f96-de3c-4b6f-afd4-d0826569f8d6
  modified: 2026-12-16T05:06:48.618Z
---

Dieser Rechner (barwa, Windows 11) weicht bei den Werkzeug-Installationen vom anderen PC ab:
LM Studio liegt unter `C:\Program Files\LM Studio\`, nicht unter `%LOCALAPPDATA%\Programs`.
Claude Code CLI und Codex CLI sind per npm global installiert (`%APPDATA%\npm\claude.cmd`
bzw. `codex.cmd`), nicht über den nativen Installer unter `~/.local/bin` bzw. `~/.codex/packages`.
Stream Deck ist gar nicht installiert und wird hier auch nicht benutzt.
Kimi Code CLI (`@moonshot-ai/kimi-code`, Befehl `kimi`) ist seit 30.09.2026 ebenfalls global
per npm installiert; Install-Skripte müssen mit `--allow-scripts=@moonshot-ai/kimi-code,node-pty`
freigegeben werden, sonst fehlt node-pty seine native Komponente. Anmeldung per `kimi login`
(Device-Code), Konfig unter `~/.kimi-code/`.
winget steht nicht im PATH (WindowsApps fehlt im User-PATH); Aufruf über
`%LOCALAPPDATA%\Microsoft\WindowsApps\winget.exe`. Am 01.11.2026 neu eingerichtet: Antigravity CLI
(nativer Installer), ripgrep, shfmt, rclone, scrcpy (alle per winget). `~/SK/rclone` mit `gdrive.conf`
fehlte dabei auf diesem Rechner, rclone hat hier also noch keine Drive-Konfiguration.

**Warum:** Die geteilte `UpdateZentrale/programs.json` gilt für beide Rechner; ohne dieses Wissen
wirken die Karten fälschlich als „Nicht installiert".

**How to apply:** Rechnerunterschiede nie durch Gabeln des Katalogs lösen, sondern über
`exePfadAlternativen` (erster existierender Pfad gewinnt) und `ausblendenWennFehlt`.
Siehe [[updatezentrale-eingerichtet]].

winget-Download hängt hier gern (14.12.2026: `%TEMP%\WinGet\<Paket>\DO*.tmp` blieb 2 min bei 0 Bytes): nach 1 min
abbrechen und den Herstellerinstaller nehmen (Kimi Code: `iex (irm https://code.kimi.ai/kimi-code/install.ps1)`).
