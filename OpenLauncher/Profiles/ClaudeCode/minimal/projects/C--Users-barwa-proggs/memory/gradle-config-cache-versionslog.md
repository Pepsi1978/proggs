---
name: gradle-config-cache-versionslog
description: "apk-update meldet \"Build-Ausgabe hat versionCode N-1, Versionslog N\" – globaler Gradle-Konfigurations-Cache liefert alten versionCode"
metadata:
  node_type: memory
  type: project
  originSessionId: 84b44568-d7ad-4efd-99c4-b606d6c01fbe
  modified: 2026-09-30T17:16:40.887Z
---

`~/.gradle/gradle.properties` hat `org.gradle.configuration-cache=true`. `build.gradle.kts` liest den Versionslog per
`JsonSlurper().parse(file(...))` – das ist keine verfolgte Konfigurations-Eingabe, daher bleibt für `:app:assembleRelease`
der alte versionCode im Cache, auch nach `gradlew clean` (festgestellt 30.09.2026 bei Longevity).

**Why:** apk-update bricht dann mit `APK_UPDATE_STATUS=fehler … Build veraltet?` ab.

**How to apply:** `gradlew --stop`, `rm -rf <Projekt>/.gradle/configuration-cache`, Skript erneut starten. Dauerhafte
Lösung wäre, den Versionslog über `providers.fileContents(...)` zu lesen (Vorlage UpdateStation), siehe [[android-cloud-bau-rclone]].
