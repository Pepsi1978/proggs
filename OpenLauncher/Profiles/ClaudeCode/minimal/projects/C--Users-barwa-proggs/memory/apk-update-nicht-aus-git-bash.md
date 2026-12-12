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

**Why:** Ursache nicht geklärt (vermutlich andere git/Umgebung, die Git Bash an pwsh vererbt).
**How to apply:** apk-update immer über das PowerShell-Tool starten, auch in Schleifen über mehrere Apps. Siehe [[gradle-config-cache-versionslog]].
