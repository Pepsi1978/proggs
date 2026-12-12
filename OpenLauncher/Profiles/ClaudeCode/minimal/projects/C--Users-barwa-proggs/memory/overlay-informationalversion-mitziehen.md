---
name: overlay-informationalversion-mitziehen
description: "TVO/CVO-Windows-csproj: nur Version bumpen, InformationalVersion und Zeitstempel leiten sich beim Bauen daraus ab und werden nie von Hand gesetzt"
metadata:
  node_type: memory
  type: feedback
  originSessionId: 0adeaa1c-efc6-4ed3-b68e-7b6dde95ac50
  modified: 2026-11-01T11:29:18.443Z
---

Beim Versions-Bump von TerminalVoiceOverlay-Windows und ClaudeVoiceOverlay-Windows in der .csproj nur `<Version>` ändern. `<VersionStand>` entsteht beim Bauen aus der Systemzeit, `<InformationalVersion>` bleibt `$(Version) ($(VersionStand))`; beide nie von Hand setzen.

**Why:** Eine zweite Versionsnummer in `InformationalVersion` ließ `rebuild-overlay.ps1` am 22.10. und 01.11.2026 mit "Build-Artefakt passt nicht zum Projekt" scheitern, die Merkregel allein half nicht.

**How to apply:** Seit rebuild-overlay.ps1 1.8.1 meldet eine Vorprüfung den Widerspruch vor dem Ja/Nein-Fenster mit `OVERLAY_UPDATE_STATUS=refused` und beendet nichts. Details: `bugs/bug-cases/2026-11-01-overlays-informationalversion-versatz.md`.
