---
name: android-immer-debug
description: Alle Android-Apps aufs Handy als Debug-Build (apk-update-Standard assembleDebug) – nie mehr Release/schnell/benchmark installieren
metadata:
  node_type: memory
  type: feedback
  originSessionId: 84b44568-d7ad-4efd-99c4-b606d6c01fbe
  modified: 2026-09-30T17:32:47.326Z
---

Seit 30.09.2026 laufen alle eigenen Android-Apps auf dem Handy als Debug-Build; `projekte.json` des apk-update-Skills hat
`assembleDebug` als Standard. Ausnahme bleibt nur BestJournalAndroid (Play-Store-Fassung mit Play-Key).

**Why:** Frank will App-Daten und Logs per adb auslesen können (run-as geht nur bei debuggable Apps) und das Ruckeln im
Debug-Build sehen, um es gezielt zu untersuchen. Vorher gab es Release-Ausnahmen (GenialeIdeen `schnell`,
NewsKompass Release, GenialerWecker `isDebuggable = false`) wegen Ruckeln – die sind aufgehoben.

**How to apply:** Installieren per `installDebug` bzw. die Debug-APK aus dem apk-update-Lauf. Kein `installSchnell`,
kein Release, kein `isDebuggable = false` neu einführen. Ruckeln ist ein Befund zum Untersuchen, kein Grund für Release.
