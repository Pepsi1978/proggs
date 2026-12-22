---
name: versionslog-per-skript
description: "Versionslog-Eintrag (Android) nur per Werkzeuge/versionslog/eintrag.py, nie von Hand: sonst doppelte versionCode und alte Nummer aus dem Gradle-Konfigurations-Cache"
metadata:
  node_type: memory
  type: feedback
  modified: 2026-12-22T13:24:14.684Z
---

Jeden Eintrag in `app/src/main/assets/versionslog.json` (Profilregel 19) schreibt
`python -X utf8 C:/Users/barwa/proggs/Werkzeuge/versionslog/eintrag.py <App-Ordner> "<Notiz>"`, nie ein eigenes Skript, nie Edit.

**Why:** Am 22.12.2026 bumpten beide Android-Sitzungen dieses PCs von Hand; eine vergab versionCode 1152 doppelt (roter Bau, 3 Aufrufe).
Das Skript gleicht vorher mit origin/main ab, nimmt die echte Systemzeit und löscht den Gradle-Konfigurations-Cache des Projekts: Der
verfolgt den Versionslog nicht und lieferte sonst die alte Nummer („Build-Ausgabe hat versionCode N-1, Versionslog N“, Longevity
30.09.2026). Am Mac verschwanden die Handeinträge mit derselben Regel (vorher 13 von 14 Sitzungen, danach 0 von 12).

**How to apply:**
- Eintrag erst direkt vor dem letzten Bau, dann bauen, committen, sofort pushen ([[parallele-sitzung-nimmt-dateien-mit]]).
- `VERSIONSLOG_FEHLER: origin/main ist schon bei …`: `git rebase --autostash origin/main`, dann erneut aufrufen.
- Meldet apk-update trotzdem „Build veraltet?“: `<Projekt>/.gradle/configuration-cache` löschen, neu bauen. Siehe [[android-cloud-bau-rclone]].
