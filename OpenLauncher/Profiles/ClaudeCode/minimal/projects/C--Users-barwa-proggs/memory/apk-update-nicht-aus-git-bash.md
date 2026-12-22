---
name: apk-update-nicht-aus-git-bash
description: "apk-update.ps1 aus dem Bash-Tool gestartet meldet fälschlich \"origin/main ist nicht verfügbar\" — über das PowerShell-Tool starten"
metadata:
  node_type: memory
  type: feedback
  originSessionId: b63921d4-7536-463e-aead-a72d0cf7d599
  modified: 2026-10-22T09:38:44.352Z
---

apk-update.ps1 über `pwsh -File …` aus dem **Bash-Tool** (Git Bash) gestartet: alle Läufe enden mit
`APK_UPDATE_FEHLER=origin/main ist nicht verfügbar`, obwohl `git rev-parse origin/main` funktioniert.
Derselbe Aufruf über das **PowerShell-Tool** läuft sauber durch (22.10.2026, 20 Apps).

**Why:** (geklärt 22.12.2026) Im Bash-Werkzeug steht `~/.local/bin` vorn im PATH. pwsh findet dort zuerst `git` ohne Endung, eine alte Codex-Hülle
vom 15.05.2026: Der Aufruf scheitert, oder Windows öffnet „Wählen Sie eine App aus, um git zu öffnen“ und der Befehl hängt. Im PowerShell-Werkzeug
und in Hooks ist `git` das echte. Gilt für jedes PowerShell-Skript mit `git` (M94).
**How to apply:** apk-update immer über das PowerShell-Tool starten, auch in Schleifen über mehrere Apps. Siehe [[versionslog-per-skript]].
