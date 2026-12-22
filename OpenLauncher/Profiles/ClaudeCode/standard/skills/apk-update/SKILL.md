---
name: apk-update
description: >
  Baut nach einem Update einer bestehenden Android-App die Update-APK (Debug-Build als Standard, signiert
  mit dem gemeinsamen Debug-Key bzw. der passenden Variante), prüft Paket, versionCode und Signatur an
  der fertigen APK und legt sie zusammen mit einer update.json in den Google-Drive-Ordner
  "C:\Users\barwa\Meine Ablage\Dokumente\Updates\<Projekt>". Von dort holt die Handy-App
  UpdateStation die APK, vergleicht die Version mit der installierten und installiert nur Neueres.
  Nutze diesen Skill IMMER wenn der Benutzer sagt: "apk update", "starte den skill apk update",
  "starte apk update", "APK-Update", "leg die APK in den Update-Ordner", "Update-APK bereitstellen",
  "APK fürs Handy bereitstellen", "schieb das Update in den Updates-Ordner". Typisch per
  Fernwartung direkt nach einem Update-Auftrag an eine App.
invocation: user
---

# APK Update — Update-APK in den Drive-Ordner legen

## Zweck

Frank gibt per Fernwartung Update-Aufträge an die CLI und sagt danach „starte den Skill apk update".
Die fertige APK landet in `Meine Ablage\Dokumente\Updates\<Projekt>\`, Google Drive synchronisiert
sie, und die Handy-App **UpdateStation** (`~/proggs/UpdateStation`) meldet „Update für App X
gefunden" und installiert nur, wenn der `versionCode` wirklich höher ist als der installierte.

## Nie auf den Upload warten

Das APK-Update ist Franks Rückfallebene, entscheidend ist die Installation auf dem Handy. Reihenfolge am Ende einer
Aufgabe (Profilregel „Abschlussrunde vor Bau und Installation“): Version, Commit, Push, Review- und Tablet-Frage, gewähltes
Review samt Fix-Commit und Push, genau ein Bau, Installation, dann dieser Skill als letzter Schritt und **sofort** die
Abschlussmeldung, ohne erneute Review-Frage. Am Mac baut und prüft das Skript, übergibt das Ablegen und das Warten auf Google Drive an einen
eigenständigen Prozess und endet mit `APK_UPDATE_STATUS=gestartet`. Dieser Prozess überlebt das Schließen der Sitzung.
Ändert ein späterer Nachtrag die App, den Skill danach erneut starten: Der neue Lauf bricht einen noch laufenden Upload ab, nimmt
dessen APK aus dem Ordner und lädt die neue hoch. Unter Windows entfällt das Warten, weil das Skript dort keinen Upload-Beleg abfragt.

## Bauen aus der Cloud

Kommt „apk update“ in einer **Cloud-Sitzung** (kein `C:\Users\barwa\SK`, kein Windows-PC), gilt
dieser Ablauf statt des Skripts:

- **Nicht selbst signieren**, `apk-update.ps1` **nicht** starten und **nie** nach dem Keystore fragen.
- Einen neuen Eintrag unten in `app/src/main/assets/versionslog.json` anhängen (versionCode + 1,
  siehe Abschnitt Versionslog), testen, soweit es ohne Signatur geht (Unit-Tests, `assembleDebug` mit
  Wegwerf-Schlüssel nur zur Kompilierprüfung, das Ergebnis **nie** hochladen), Pull Request öffnen und
  **selbst mergen**, ohne Rückfrage (von Frank am 26.09.2026 dauerhaft freigegeben). Maßgeblich ist der
  Skill `apk-update-cloud` (zentraler Skill-Ordner, in der Cloud über den Verweis-Ordner `.claude/skills/apk-update-cloud`), den jede Cloud-Sitzung automatisch lädt.
- Nach dem Merge ruft `.github/workflows/android-cloud-build.yml` auf einem Windows-Rechner von GitHub
  genau dieses Skript auf (`-ProggsWurzel`, `-UpdatesWurzel`, `-OhneGeraet`), prüft die Signatur und lädt
  APK und `update.json` per rclone nach `Dokumente/Updates/<Projekt>/`. Der Keystore liegt nur als
  Secret im Environment `android-signing` (nur `main`). Direkte Pushes vom PC baut der Ablauf nicht.
- Ausgeschlossen ist nur BestJournalAndroid (Play-Store-Key). EntropieReductor bekommt seinen Maps-Schlüssel
  aus dem Secret `SK_ENTROPIEREDUCTOR_MAPS_API_KEY`. Jarvis bekommt Server-Adresse/-Schlüssel, Tavily-Schlüssel
  und Google-Zugang aus `SK_JARVIS_RELAY_PROPERTIES`, `SK_TAVILY_API_KEY` und `SK_RCLONE_GOOGLE_OAUTH_CLIENT`
  (Inhalt der gleichnamigen Dateien unter `~/SK`; ändert sich dort etwas, das Secret neu setzen).
  Apps backen sonst keine SK-Dateien ein: API-Schlüssel
  trägt man in der App in den Einstellungen ein.
- Hintergrund und Einrichtung: `docs/cloud-android-build/EINRICHTUNG-FUER-KI.md`.

## Ablauf

**Git-Ziel am lokalen Windows-PC:** Jede fertige App-Änderung muss vor der Veröffentlichung auf
`origin/main` liegen. Ein Push nur auf einen Arbeits-Branch reicht nicht, auch wenn dieser Branch
der lokale Upstream ist. Nach dem Rebase den geprüften Commit per Fast Forward nach `main` pushen
(`git -C ~/proggs push origin HEAD:main`); bei Ablehnung erst den neuen `main`-Stand abgleichen,
nie mit Force pushen. Das Skript prüft, dass der gebaute HEAD genau `origin/main` ist. Nur der
separate Skill `apk-update-cloud` nutzt einen `claude/…`-Branch mit Pull Request und Merge nach
`main`.

1. **Projekt bestimmen.** Das Projekt, das in dieser Sitzung gerade aktualisiert wurde, oder das
   im Aufruf genannte (z. B. „apk update GenialerWecker"). Ist es unklar: Unterordner von
   `Updates` auflisten und fragen.
2. **Update muss fertig sein.** `git -C ~/proggs status -sb -- <Projekt>` prüfen. Offene
   Änderungen am Projekt zuerst nach Regel 9 abschließen (Version bumpen, committen, pushen,
   Abschlussrunde, dann bauen). Nie halbfertigen Code als Update ausliefern. Sind es fremde Änderungen einer parallelen Sitzung:
   `git worktree add --detach <scratchpad>/wt origin/main`, Skript mit `-ProggsWurzel <scratchpad>/wt`; meldet es
   „HEAD ist nicht origin/main“, `git fetch` und `git -C <wt> checkout --detach origin/main`, dann neu starten.
3. **Skript starten** (mit dem höchsten Zeitlimit: Es wartet nur auf den Build, nicht auf den Upload; dauert der Build länger
   und das Werkzeug verschiebt den Befehl in den Hintergrund, auf das Ende warten und nie abbrechen):
   ```powershell
   pwsh -NoProfile -File "C:\Users\barwa\proggs\OpenLauncher\Profiles\ClaudeCode\standard\skills\apk-update\scripts\apk-update.ps1" -Projekt <Projekt>
   ```
   Am Mac dasselbe Skript mit `pwsh` (Homebrew); der Drive-Ordner wird unter
   `~/Library/CloudStorage/GoogleDrive-*/Meine Ablage/Dokumente/Updates` selbst gefunden:
   ```bash
   pwsh -NoProfile -File ~/proggs/OpenLauncher/Profiles/ClaudeCode/standard/skills/apk-update/scripts/apk-update.ps1 -Projekt <Projekt>
   ```
   Das Skript
   - liest `projekte.json` (Gradle-Task, APK-Ordner, erwartetes Paket; liegt direkt im Skill-Ordner
     `apk-update/projekte.json`, nicht unter `scripts/`),
   - liest den **Versionslog** `<Projekt>/app/src/main/assets/versionslog.json` (siehe unten) —
     sein letzter Eintrag ist die Version, die gebaut wird,
   - prüft den Projektnamen (nur Buchstaben, Ziffern, `_ . -`, Ordner direkt unter `~/proggs`)
     und übernimmt die Schreibweise vom Datenträger,
   - prüft **vor jeder Versionsentscheidung** den Git-Stand: keine offenen Änderungen unter
     `<Projekt>` (Index und Arbeitsbaum), `fetch` erfolgreich, HEAD gleich `origin/main` — sonst
     `fehler`,
   - entscheidet mit N = Versionslog, I = am Handy installiert (0 ohne adb), P = zuletzt
     veröffentlicht:
     - P kommt aus `update.json`. **Unlesbares** Manifest: P = höchste `-vcX.apk` im Ordner
       (konservativ, nie dieselbe Nummer erneut). **Fehlendes** Manifest oder älteres Manifest:
       eine APK mit genau vcN ist ein abgebrochener eigener Lauf und wird ersetzt
       (`APK_UPDATE_WARNUNG=verwaiste … wird ersetzt`), sofern Name, Paket und vc passen —
       sonst `fehler` („fremde Datei“); alle anderen verwaisten APKs zählen weiter.
     - **Veröffentlicht, wenn N > P und N ≥ I** (N = I ist erlaubt, z. B. nach adb-Installation).
     - Nennt `update.json` schon N und ist alles unverändert (APK-Hash, Manifest-Commit auflösbar,
       kein Projekt-Diff seit diesem Commit, I ≤ N) → `already-current`, ohne Build.
     - Sonst **hängt das Skript selbst einen Eintrag an** (versionCode = max(P, I) + 1,
       versionName + 1 in der letzten Stelle, Stand = jetzt, Notiz = Commit-Betreffe seit der
       letzten Änderung am Versionslog). Die erste Veröffentlichung braucht keinen Extra-Bump,
   - **veröffentlicht nie, was es selbst geändert hat:** Hat es den Versionslog eingerichtet oder
     ergänzt, stoppt es mit `APK_UPDATE_STATUS=vorbereitet` (Exit 2), ohne zu bauen,
   - läuft pro Projekt exklusiv (Sperrdatei, eindeutige Temp-Dateien pro Lauf); ein zweiter Lauf
     für dasselbe Projekt bricht mit Fehler ab,
   - baut, nimmt die APK **eindeutig aus `output-metadata.json`** des Ausgabeordners (genau ein
     Element, Paket und versionCode müssen passen; APK-Splits werden nicht unterstützt) und
     signiert **jede** APK mit `~/SK/Android/debug-shared.keystore`, egal ob Debug oder Release und
     auch wenn Gradle sie schon selbst signiert hat (Franks Regel vom 01.10.2026). Ausnahme sind nur
     `GenialerWeckerAndroid` und `BestJournalAndroid`: Ihr Build signiert mit dem eigenen Schlüssel,
     das Skript lässt diese Signatur stehen und bricht bei einer unsignierten APK ab,
   - fragt das Handy nur lesend über dieselbe adb wie das WLAN-Werkzeug ab (`$env:ADB`, sonst
     SDK-adb); `-OhneGeraet` (nur für Tests) überspringt das,
   - liest Paket, versionCode, versionName und Signatur **aus der fertigen APK** (aapt2, apksigner)
     und bricht ab, wenn Paket oder Version nicht passen,
   - übergibt am Mac ab hier an den eigenständigen Upload-Prozess (Protokoll
     `~/Library/Logs/apk-update/<Projekt>.log`, Frist 6 Stunden je Datei; `-Vordergrund` wartet stattdessen im Skript),
   - legt die APK als `<Projekt>-<versionName>-vc<versionCode>.apk` ab und **wartet am Mac auf den
     Upload-Beleg von Google Drive** (`upload-status.swift`). Bricht Drive den Upload ab und löscht die
     Datei, legt das Skript sie bis zu dreimal neu ab. Ohne Beleg nimmt es die APK wieder heraus, meldet
     `fehler` und lässt `update.json` unverändert: Der bisherige Stand bleibt gültig,
   - schreibt erst danach `update.json` (inkl. der letzten 15 Versionslog-Einträge für „Neu in dieser
     Version" in UpdateStation) und wartet auch auf deren Beleg. `update.json` ist damit der
     Veröffentlichungspunkt. Erst dann meldet es `ok`, sendet das Signal ans Handy und räumt auf: **die 5
     neuesten APKs** bleiben, dazu immer die bisher referenzierte.
4. **Ausgabe auswerten** (Zeilen mit `APK_UPDATE_`):
   - `APK_UPDATE_STATUS=gestartet` (Exit 0) → fertig für diese Sitzung, der Upload läuft im Hintergrund. Als
     „APK-Update: ja (Upload läuft im Hintergrund), versionCode …“ melden und **nicht** nachsehen, ob er durch ist.
   - `APK_UPDATE_STATUS=laeuft` (Exit 0) → Für genau diesen Stand läuft schon ein Upload; nichts zu tun. Nur wenn Frank
     meldet, dass er hängt: erneut mit `-UploadErsetzen` starten.
   - `APK_UPDATE_ERSETZT=…` → Der neue Stand ist gebaut und geprüft, der ältere Upload wurde dafür abgebrochen.
   - `APK_UPDATE_WARNUNG=Der letzte Upload im Hintergrund ist gescheitert: …` → In der Abschlussmeldung nennen. Der aktuelle
     Lauf veröffentlicht trotzdem neu.
   - `APK_UPDATE_STATUS=ausgesetzt` (Exit 0) → Der Drive-Upload dieser App ist per `projekte.json` ausgesetzt (siehe Sonderfälle): nichts gebaut, nichts
     hochgeladen, ein laufender Upload wurde beendet (`APK_UPDATE_ABGEBROCHEN=…`). Ab 14 Tagen seit `driveUploadAusgesetztSeit` kommt eine `APK_UPDATE_WARNUNG`: in der Abschlussmeldung nennen. Kein Fehler; als „APK-Update: nein (ausgesetzt)“ melden. Die Installation per adb bleibt Pflicht.
   - `APK_UPDATE_STATUS=already-current` (Exit 0) → schon veröffentlicht und unverändert;
     nichts zu tun, **kein Commit** (typisch bei einer Wiederholung per Fernwartung).
   - `APK_UPDATE_STATUS=ok` mit `APK_UPDATE_BEREIT=cloud` → Google Drive hat beide Uploads bestätigt.
     Mit `APK_UPDATE_BEREIT=lokal` (Windows, Cloud-Bau) gibt es diesen Beleg nicht: nicht als „in der
     Cloud“ melden.
   - `APK_UPDATE_STATUS=vorbereitet` (Exit 2) → **nichts veröffentlicht.** Das Skript hat
     Projektdateien vorbereitet, `APK_UPDATE_COMMIT_NOETIG` nennt sie:
     - `APK_UPDATE_VERSIONSLOG_EINGERICHTET=vcN (<log>, <gradle>)`: neues Projekt auf den
       Versionslog umgestellt (bestehende Nummer, kein Bump),
     - `APK_UPDATE_VERSIONSLOG_ERGAENZT=a->b (<pfad>)`: Versionslog um einen Eintrag ergänzt.

     Diese Pfade zusammen mit der eigentlichen App-Änderung committen (genau ein Versionsbump,
     **nur mit Pfaden** — im Monorepo liegen fremde Änderungen, nie pauschal stagen), dann
     `git -C ~/proggs fetch -q origin && git -C ~/proggs rebase --autostash origin/main` (kein pull, M71),
     `git -C ~/proggs push origin HEAD:main` und das Skript erneut
     starten. Z. B.:
     `git -C ~/proggs commit -m "<Projekt>: Version für APK-Update anheben" -- <Pfade aus APK_UPDATE_COMMIT_NOETIG>`.
   - `APK_UPDATE_NEUES_PROJEKT=…` → Projekt fehlt in `projekte.json`, läuft mit den Standards.
   - `APK_UPDATE_STATUS=fehler` → `APK_UPDATE_FEHLER` lesen, Ursache beheben (z. B. falsche
     Variante in `projekte.json`, roter Build, offene Änderungen, nicht gepusht, anderer Lauf
     aktiv), erneut starten. Nie eine APK von Hand in den Ordner kopieren — ohne passende
     `update.json` sieht die Handy-App sie nicht.
5. **Neues Projekt?** Die App muss direkt unter `~/proggs/<Projekt>/app` liegen; eine Android-App in einem Unterordner
   (z. B. `DmzKarte/android`) findet das Skript nicht – dann als eigenes Projekt daneben anlegen und gemeinsame Teile per
   `../Gemeinsam/…` in `build.gradle.kts` einbinden (zählt dann automatisch zum App-Stand). Das Skript veröffentlicht es auch ohne Eintrag in `projekte.json`
   (Standard `assembleDebug`, Paket = die eine `applicationId`) in einen eigenen Unterordner.
   Fehlt der Versionslog, stellt es nur das eindeutige Standardmuster um (genau eine Zeile
   `versionCode = <Zahl>` und `versionName = "x.y.z"`, genau ein `android {`); alles andere bricht
   mit Anleitung ab — dann den Block `versionslogAktuell` aus `UpdateStation/app/build.gradle.kts`
   von Hand übernehmen. Ein Eintrag in `projekte.json` ist nur nötig, wenn Gradle-Task,
   APK-Ordner oder Paket vom Standard abweichen (z. B. Variante `debug`, mehrere
   `applicationId`); dann nachtragen, den Skill committen und pushen.

## Update-Ordner prüfen und reparieren

Meldet UpdateStation „Update-Ordner … nicht stimmig“ oder „APK fehlt“, nie von Hand kopieren, sondern
(im Hintergrund, ohne Build, ohne Versionsänderung):

```bash
pwsh -NoProfile -File ~/proggs/OpenLauncher/Profiles/ClaudeCode/standard/skills/apk-update/scripts/apk-update.ps1 -Projekt <Projekt oder Alle> -Reparieren
```

Je Ordner kommt eine Zeile `APK_UPDATE_ORDNER=<Ordner>|<ok, repariert, fehler, ohne-manifest oder ausgesetzt>|<Hinweis>`; `ausgesetzt` heißt: nicht geprüft (Sonderfälle), bei nur diesem Ordner endet der Lauf mit `APK_UPDATE_STATUS=ausgesetzt`. Geprüft werden auch der Upload von `update.json` und, wenn die APK lokal liegt, ihre Prüfsumme. Eine fehlende APK holt das
Skript nur mit exakt der Prüfsumme aus `update.json` aus dem Drive-Speicher (`canceled_uploads`,
`lost_and_found`) zurück. Bei `fehler` die App neu veröffentlichen. Hintergrund:
`bugs/werkzeuge/google-drive-desktop-abgebrochene-uploads.md`.

## Format von update.json (Vertrag mit der Handy-App — nur erweitern, nie umbenennen)

```json
{
  "format": 1,
  "projekt": "FisetinBegleiter",
  "paket": "de.frank.fisetinbegleiter",
  "versionCode": 30,
  "versionName": "1.0.29",
  "versionStand": "23.09.2026, 14:05 Uhr",
  "apk": "FisetinBegleiter-1.0.29-vc30.apk",
  "groesse": 8123456,
  "sha256": "…",
  "signaturSha256": "f782131c…",
  "variante": "release",
  "erstelltAm": "23.09.2026 14:10",
  "erstelltAmIso": "2026-09-23T14:10:00+02:00",
  "commit": "a1b2c3d4e",
  "versionslog": [ { "versionCode": 30, "versionName": "1.0.29", "stand": "23.09.2026, 14:05 Uhr", "notiz": "…" } ]
}
```

## Versionslog (in jeder Android-App)

`app/src/main/assets/versionslog.json`, neuester Eintrag **unten**, ein Eintrag pro Zeile:

```json
{
  "format": 1,
  "app": "FisetinBegleiter",
  "eintraege": [
    { "versionCode": 29, "versionName": "1.0.28", "stand": "07.09.2026, 14:18 Uhr", "notiz": "Stand vor Einführung des Versionslogs" },
    { "versionCode": 30, "versionName": "1.0.29", "stand": "23.09.2026, 15:10 Uhr", "notiz": "Versionslog eingeführt" }
  ]
}
```

- `build.gradle.kts` liest `versionCode`, `versionName` und `VERSION_BUMPED_AT` aus dem letzten
  Eintrag (Block `versionslogAktuell` vor `android {`). Dort nie Versionen von Hand eintragen.
- Die Datei liegt als Asset in der APK: UpdateStation liest sie direkt aus der installierten App
  (`createPackageContext(paket, 0).assets`) und zeigt den Versionsverlauf.
- Regel 6: Jeder Commit an einer App hängt einen Eintrag an (versionCode + 1). Dafür
  `python -X utf8 ~/proggs/Werkzeuge/versionslog/eintrag.py <App-Ordner> "<Notiz>"` (Mac und Server:
  `python3 ~/proggs/Werkzeuge/versionslog/eintrag.py …`; liest den letzten Eintrag
  frisch und nimmt die Systemzeit), nie die Nummer von Hand einsetzen: Parallele Sitzungen vergeben sie sonst doppelt.
- Neues Projekt: Datei anlegen und den Block aus `UpdateStation/app/build.gradle.kts` übernehmen.

Die Handy-App vergleicht **nur `versionCode`** (streng größer) — `versionName` ist nicht sortierbar
(drei Kompass-Apps haben `0.6.11`, QwenTtsBench `1.04.0`). Zusätzlich prüft sie SHA-256 der Datei
und dass die Signatur der APK zur installierten App passt.

## Sonderfälle

- **Upload aussetzen:** `"driveUploadAusgesetzt": true` am Projekt in `projekte.json` schaltet den Upload vom Mac und vom Windows-PC ab, derzeit nur bei
  **Jarvis** (seit 01.11.2026, Franks Internet zu schwach). Der GitHub-Bau für Cloud- und Server-Sitzungen (`-CloudBau`) lädt weiter hoch: Der Upload läuft
  über GitHub, nur das Vorladen in UpdateStation läuft danach über das Netz des Handys. Solange das Feld gesetzt ist, zeigt UpdateStation vom Rechner aus keine neuen
  Stände, die Rückfallebene veraltet also. Einmalig im Notfall: `-TrotzAussetzung`. Beim Aussetzen `driveUploadAusgesetztSeit` (JJJJ-MM-TT) mit eintragen. Steht `driveUploadAusgesetztBis` (Franks Bedingung), entfällt die 14-Tage-Erinnerung: nie nach dem Wiedereinschalten fragen. Wiedereinschalten: Feld auf `false`, committen, pushen, Skill einmal
  starten; er veröffentlicht dann den aktuellen Stand.
- **Standard ist Debug** (Franks Vorgabe vom 30.09.2026): Auf dem Handy laufen Debug-Builds, damit
  App-Daten und Logs per adb lesbar sind und Ruckeln sichtbar wird. Release nur, wenn Frank es für
  eine App ausdrücklich will (dann `gradleTask`/`apkOrdner` in `projekte.json` eintragen).
- **BestJournalAndroid**: bleibt Release – mit dem Play-Store-Key signiert. Passt nur, wenn am Handy die
  Release-Variante installiert ist; sonst meldet die Handy-App „Signatur weicht ab".
- **EntropieReductor, BestJournalFrank, VoiceKey**: Die Debug-Variante hat das Suffix `.debug`; am
  Handy ist genau diese installiert.
- **GenialerWeckerAndroid**: signiert Debug und Release mit dem eigenen Schlüssel der Verkaufs-App.
  Am Mac fehlt der Schlüssel: lokal kompiliert nichts, Fehler zeigt erst `gh workflow run android-cloud-build.yml -f projekt=GenialerWeckerAndroid` (~6 min); Overrides vorher selbst prüfen. Die APK aus dem Drive-Ordner lädt am Mac oft nicht (0 Byte): nicht warten, Installation über UpdateStation melden.
- **Schlüssel-Regel (Frank, 01.10.2026):** Jede App bekommt den gemeinsamen Schlüssel, nur
  BestJournalAndroid und GenialerWeckerAndroid ihren eigenen – unabhängig von Debug oder Release.
- Welche Variante am Handy liegt, zeigt `adb shell pm list packages`. Passt das Paket nicht, zeigt
  die Handy-App die APK als „nicht auf diesem Handy".
- Meldet die Handy-App „Signatur weicht ab": nie deinstallieren (Regel 15), sondern Variante in
  `projekte.json` korrigieren.

## Abschluss melden

Am Mac gilt der Upload dabei als gestartet, nicht als fertig. Scheitert er später, steht der Grund im Protokoll, `update.json`
bleibt beim bisherigen Stand, und der nächste Lauf für diese App meldet es. Ein Neustart des Macs beendet den Upload; auch das holt
der nächste Lauf nach.

Projekt, Version alt → neu (versionCode), Pfad der APK, ob `build.gradle.kts` angehoben und
committet wurde. Die Handy-App findet das Update bei der nächsten Prüfung (Standard alle 30 Minuten oder
über „Jetzt prüfen"); das Prüfintervall stellt man in UpdateStation per Regler ein. Installiert wird
am Handy nur nach eigenem Tippen und Android-Bestätigung.
