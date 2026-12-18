# Portierung UpdateZentrale (Windows) → Updater-Zentrale macOS

Stand: 20.09.2026

Die Windows-App `~/proggs/UpdateZentrale` (WPF, .NET 8) ist hier als eigenständige native
macOS-Anwendung nachgebaut: `~/proggs/UpdaterZentrale-macOS` (Swift, AppKit, ohne Xcode-Projekt).
Die Windows-Fassung bleibt unverändert.

**Weg B (native Mac-Version) statt Weg A (gemeinsamer Code-Stand)**, weil WPF auf macOS nicht
läuft. Muster wie bei `OpenLauncher` / `OpenLauncherMac`: `build.sh` ruft `swiftc` direkt auf, der
Build-Zeitstempel wird dort gesetzt, signiert wird zuletzt mit dem Zertifikat „Frank Local Dev".

---

## A) Was nachweislich funktioniert

Geprüft am 20.09.2026 auf diesem Mac (macOS 27, Apple Silicon, 1280 × 832 Punkte):

| Prüfung | Ergebnis |
|---|---|
| Build mit `build.sh` | ✅ grün, echt signiert |
| App startet, Fenster erscheint | ✅ |
| Erste Prüfung läuft automatisch durch alle 10 Karten | ✅ |
| Versionserkennung | ✅ alle 10 Einträge korrekt, siehe Tabelle unten |
| Protokoll `updates-JJJJ-MM-TT.log` wird geschrieben | ✅ |
| Fenstergröße passt auf den Bildschirm | ✅ 1180 × 709 |
| Installation nach `/Applications` + Schreibtisch-Verknüpfung | ✅ |

Ergebnis des ersten Laufs — jede Zeile ist eine echte Erkennung, keine Annahme (die zwei LM-Studio-Zeilen sind entfallen, seit LM Studio mit 1.0.27 aus dem Katalog genommen wurde):

| Programm | Installiert | Verfügbar | Zustand |
|---|---|---|---|
| Claude Desktop | 2.2553.1 | 2.2553.1 (Cask `2.2553.1,c38127e2…`) | Aktuell |
| Codex Desktop (ChatGPT.app) | 26.915.31945 | 26.915.31945 | Aktuell |
| Claude Code CLI | 2.1.278 | 2.1.278 | Aktuell |
| Codex CLI | 0.155.0 | 0.155.1 | Update verfügbar |
| Stream Deck | – | – | Nicht installiert |
| OpenLauncher | 1.24.28 | 1.24.29 | Update verfügbar |
| TVO | 1.47 | 1.51 | Update verfügbar |
| CVO | 1.45 | 1.49 | Update verfügbar |

---

## B) Paritätsliste — Windows-Funktion → macOS-Umsetzung

| Windows | macOS | Status |
|---|---|---|
| **Katalog** `programs.json`, zur Laufzeit gelesen | gleiches Schema, eigene Datei im Projektordner | ✅ 1:1 |
| Neues Programm ohne Neubau, „Neu laden" | identisch | ✅ 1:1 |
| „Katalog öffnen" | öffnet `programs.json` im Standardeditor | ✅ 1:1 |
| **Prüfen** einzeln / „Alle prüfen" (nacheinander) | identisch | ✅ 1:1 |
| Erste Prüfung automatisch nach dem Start | identisch | ✅ 1:1 |
| **Aktualisieren** einzeln / „Alle installieren" mit Rückfrage | identisch | ✅ 1:1 |
| Update-Schaltfläche nur bei echtem Update betont, sonst „Aktuell" und abgeschaltet | identisch | ✅ 1:1 |
| **Fingerabdruck** vor/nach dem Lauf, fünf Ergebnisse | identisch, inkl. „Nicht verifiziert" | ✅ 1:1 |
| **Ausstehend** + rückwirkende Bestätigung + 7-Tage-Frist | identisch | ✅ 1:1 |
| „Jetzt starten und übernehmen" | identisch | ✅ 1:1 |
| **Protokolle** `updates-JJJJ-MM-TT.log` + `verlauf.jsonl` | gleiche Dateien, gleiche JSON-Feldnamen; `Ergebnis` steht als Text statt als Zahl, `Zeit` als ISO 8601 | ✅ |
| Kopf/Fuß je Lauf mit Befehl und Stand vorher/nachher | identisch (Zeile „Rechte" sagt jetzt „Standardbenutzer (macOS …)") | ✅ |
| „Protokolle"-Schaltfläche, „Protokoll öffnen" auf der Karte | identisch | ✅ 1:1 |
| **Laufende Programme** pfadgenau erkennen (inkl. Helfer) | `NSWorkspace` für Apps + `pgrep`/`proc_pidpath` für CLI-Werkzeuge; Pfadvergleich bleibt | ✅ 1:1 |
| Vor dem Update beenden, danach neu starten (nach Rückfrage) | identisch (`terminate()` → 2,5 s → `forceTerminate()`) | ✅ 1:1 |
| „Starten" | `NSWorkspace.openApplication` bzw. direkter Start | ✅ 1:1 |
| **Autostart-Kennzeichen** | liest `~/Library/LaunchAgents/*.plist` **und** die Anmeldeobjekte | ✅ 1:1 (nur lesend, wie unter Windows) |
| **Hell / Dunkel**, gemerkt, Titelleiste zieht mit | identisch; `NSAppearance` statt `DwmSetWindowAttribute` | ✅ 1:1 |
| Alle Farbwerte aus `Dunkel.xaml` / `Hell.xaml` | unverändert übernommen | ✅ 1:1 |
| **Protokollbereich** rechts oben | identisch | ✅ 1:1 |
| **Terminal** rechts unten | `zsh -lc` statt PowerShell | ✅ sinngemäß |
| „Fenster" öffnet ein echtes Terminal | iTerm, sonst Terminal.app | ✅ 1:1 |
| **Einzelstart** | Bundle-Kennung statt Mutex; bestehendes Fenster nach vorn | ✅ 1:1 |
| Einstellungen außerhalb des Repos | `~/Library/Application Support/UpdaterZentrale/settings.json` | ✅ 1:1 |
| **Desktop-Verknüpfung** (`create_shortcut.ps1`) | `tools/install-desktop-icon.sh` legt einen Finder-Alias an, mit eigenem Symbol statt Verknüpfungspfeil | ✅ 1:1 |
| **App-Symbol** (`make_icon.ps1` → `app.ico`) | `tools/make-icon.sh` → `AppIcon.icns`, gleiches Motiv | ✅ 1:1 |

### Update-Arten

| Windows `art` | macOS `art` | Erläuterung |
|---|---|---|
| `winget` | `brew` | Cask statt winget-Paket |
| `store` (MSIX über msstore) | `brew` | macOS hat kein Gegenstück; dieselbe App kommt hier als normales Programm |
| `cli` | `cli` | unverändert |
| `reposkript` | `reposkript` | `bash` statt `pwsh`, Mac-Skripte |

---

## C) Nicht portiert — mit Begründung

### 1. Der gesamte Administrator-Komplex

Betrifft: „Als Administrator neu starten", die Plakette „Administrator", den Schiebeschalter
„Immer als Administrator starten", den Schalter „Als Administrator bei jedem Start" auf jeder
Karte, das Band „Kein Administratorstart" für Paket-Apps, die Warnung zu Windows-Fehler 740 und
`Services/Rechte.cs`.

**Grund:** macOS kennt kein Gegenstück. Es gibt weder den Kompatibilitätsschalter RUNASADMIN noch
die Benutzerkontensteuerung; ein Programm läuft mit den Rechten dessen, der es startet. Homebrew
**verweigert** den Betrieb als root sogar ausdrücklich. Ein Schalter, der nichts bewirkt, wäre
eine Lüge — deshalb ist er gar nicht erst da, statt abgeschaltet herumzustehen.

Das Feld `Erhoeht` bleibt in `verlauf.jsonl` erhalten (immer `false`), damit das Dateiformat
zwischen beiden Plattformen gleich bleibt.

### 2. Autostart auf eine geplante Aufgabe umstellen

Betrifft: `Services/Aufgabenplanung.cs`, das Warnband „Dieses Programm steht im Autostart …" und
die Sicherung des Run-Eintrags in `settings.json`.

**Grund:** Das löst ein Windows-Problem, das es hier nicht gibt — Windows überspringt im
`HKCU\…\Run`-Autostart still alle Programme, die Adminrechte anfordern. macOS hat diese Regel
nicht: ein LaunchAgent startet, was in ihm steht. Das Autostart-**Kennzeichen** bleibt (lesend).

### 3. Stream Deck

Der Katalog-Eintrag ist **vorhanden** (Cask `elgato-stream-deck`), die App ist auf diesem Mac aber
nicht installiert. Die Karte zeigt deshalb „Nicht installiert" — bewusst so, statt den Eintrag
wegzulassen: sobald Stream Deck installiert wird, funktioniert die Karte ohne Änderung.

### 4. Microsoft Store als eigene Update-Art

Codex Desktop läuft unter Windows als Store-Paket (`9PLM9XGG6VKS`). Auf dem Mac ist dasselbe
Programm die **ChatGPT.app** (Bundle-Kennung `com.openai.codex`) und kommt über ein normales
Cask. Der Eintrag bleibt, die Art wechselt von `store` auf `brew`.

---

## D) Bewusste Abweichungen

### 1. Downgrade-Schutz beim brew-Anbieter

winget meldet für ein Paket nur dann etwas, wenn wirklich ein Upgrade ansteht. Ein Cask ist
dagegen eine **unabhängige Rezeptdatei** und kann dem eingebauten Updater einer App
hinterherlaufen. Ein reiner Ungleich-Vergleich (wie in `WingetAktualisierer.cs`) hätte hier ein
**Downgrade als Update angeboten**.

Deshalb wird numerisch verglichen: nur eine echt größere Version ist ein Update. Ist der Cask
älter als das Installierte, steht „Auf dem neuesten Stand – neuer als das Homebrew-Rezept".

### 2. Cask-Versionen tragen ein Komma-Anhängsel

Homebrew hängt hinter ein Komma einen zweiten Bestandteil: bei Claude
`2.2553.1,c38127e27202ddc1c8c187102f7798a93b1b8ede`, bei anderen etwa `0.4.25,1`. Die Info.plist der
App kennt diesen Teil nicht. Ohne Abschneiden wäre **jede** dieser Apps dauerhaft falsch als
veraltet markiert. `Versionen.caskBereinigen` erledigt das.

### 3. Installierte Version kommt aus der Info.plist, nicht von brew

Keine der verwalteten Apps wurde über brew installiert (`installed` ist bei allen `null`) — sie
bringen ihre eigenen Updater mit. Würde `brew list` befragt, stünde bei jeder Karte „nicht
installiert", obwohl die App da ist.

### 4. Wer fragt: das Skript oder die App

`update-launcher.sh` und seit dem 21.09.2026 auch `rebuild-overlay.sh` zeigen ihr eigenes Ja/Nein-Fenster und melden ihre
Statuszeile (`statusPraefix` im Katalog). Nur für die Updater-Zentrale selbst fragt die App (leeres `statusPraefix`), bevor das
Skript startet. Bis 1.0.101 stand die TVO-Karte noch auf „App fragt“: Es kamen zwei Fenster, und ein „Nein“ im zweiten endete
mit Exit 0, galt als „Skript erfolgreich“ und wurde als nicht verifiziertes Update an eine Claude-Sitzung übergeben.

### 5. Fenstergröße nach Mac-Verhältnissen

Windows startet mit 1340 × 880 bei Mindestgröße 1060 × 620. Dieses MacBook hat 1280 × 832 Punkte —
das Fenster ragte links aus dem Bild. Die Mac-Fassung richtet sich nach dem nutzbaren Bereich
(hier 1180 × 709), Mindestgröße 880 × 540.

### 6. Die Schreibtisch-Verknüpfung trägt kein Pfeil-Abzeichen

Der Finder malt den Verknüpfungspfeil nur dann auf, wenn er das Symbol selbst aus dem Ziel
ableitet. Trägt die Datei ein **eigenes** Symbol (Finder-Merkmal `kHasCustomIcon`), zeigt er
dieses unverändert — ohne Abzeichen. `tools/install-desktop-icon.sh` setzt es deshalb mit
`sips`/`DeRez`/`Rez`/`SetFile`.

Nicht mit `NSWorkspace.setIcon`: das meldet bei einer Alias-Datei zwar Erfolg, setzt
`kHasCustomIcon` aber nicht (nachgeprüft am 20.09.2026 — das Flag blieb `0x8000` statt `0x8400`,
und die Ressourcen-Gabel enthielt 286 statt 435 954 Bytes). Die Alias-Daten überleben das
Anhängen der Symbol-Ressource; der Alias zeigt danach weiterhin auf `/Applications`.

### 7. `DEVELOPER_DIR` wird für Kindprozesse gesetzt

`update-launcher.sh` und `rebuild-overlay.sh` bauen mit `swiftc`. Zeigt `xcode-select -p` auf
Xcode.app und ist dessen Lizenz nicht angenommen, bricht jeder dieser Builds ab — und der Launcher
bliebe nach dem Beenden ungebaut zurück. Deshalb setzt `Kommandozeile.umgebung`
`DEVELOPER_DIR=/Library/Developer/CommandLineTools`. Dauerhaft lösbar nur vom Benutzer:
`sudo xcodebuild -license accept`.

---

## E) Auf dem Mac noch von Hand zu prüfen

Nicht automatisch prüfbar, weil ein echter Installationslauf Programme beendet und Daten verändert:

1. **VS Code aktualisieren** → Rückfrage „Programm beenden?" erscheint, VS Code wird beendet,
   `brew install --cask --force visual-studio-code` läuft durch, VS Code startet wieder, die Karte
   zeigt danach „Aktuell" und ein grünes „Verifiziert: alt → neu".
2. **Codex CLI aktualisieren** → läuft ohne Beenden durch, danach 0.155.1.
3. **OpenLauncher aktualisieren** → das Skript zeigt sein eigenes Ja/Nein-Fenster; bei „Nein"
   muss die Karte „Abgebrochen" zeigen, bei „Ja" „Neue Version gebaut und gestartet".
4. **TVO aktualisieren** → genau ein Ja/Nein-Fenster (vom Skript); bei „Nein" steht die Karte auf
   „abgebrochen" und es startet keine Claude-Sitzung.
5. **Hell-Modus** oben rechts umschalten (am 20.09.2026 NICHT visuell geprüft – der Bildschirm
   war gesperrt, die Farbwerte sind aber 1:1 aus `Hell.xaml` übernommen) → alle Flächen, Karten und die Fenstertitelleiste ziehen
   mit; nach einem Neustart der App ist die Wahl noch gesetzt.
6. **Terminal** rechts unten: `brew --version` eingeben → Ausgabe erscheint (beweist, dass der
   PATH stimmt). „Fenster" öffnet iTerm im Repo-Ordner.
7. **Einzelstart**: die App ein zweites Mal starten → das vorhandene Fenster kommt nach vorn.
8. **Schreibtisch-Verknüpfung** doppelklicken → die App startet mit ihrem Symbol.
9. **Karte anklicken** – auf den Beschreibungstext, nicht auf eine Schaltfläche → der Rahmen wird
   violett, und rechts wechselt der Protokollbereich auf dieses Programm.
10. **Beim ersten Start** fragt macOS nach der Erlaubnis, „Systemereignisse" zu steuern (für das
    Auslesen der Anmeldeobjekte). Bei „Nicht erlauben" fehlt nur das Autostart-Kennzeichen aus den
    Anmeldeobjekten – die LaunchAgents werden weiterhin erkannt, alles andere bleibt unberührt.

---

## F) Windows-Gleichstand 01.10.2026 (Mac 1.0.4, Windows bis 1.3.16)

Übernommen aus den Windows-Commits seit dem 20.09.2026:

| Windows | macOS |
|---|---|
| `exePfadAlternativen`, `ausblendenWennFehlt` (Rechner-Fallbacks, Stream Deck ausblendbar) | gleiche Felder; Claude/Codex CLI mit Ausweichpfaden unter `/opt/homebrew/bin` und `/usr/local/bin`, Stream Deck ausgeblendet, wenn nicht installiert |
| npm-Prüfung direkt über `registry.npmjs.org` statt `npm view` | identisch (URLSession), kein node nötig |
| `versionsUrl` + Kimi Code CLI | identisch; Kimi unter `~/.kimi-code/bin/kimi`, Prüfung über `https://code.kimi.ai/kimi-code/latest` |
| Fehlerband wegklicken (`FehlerQuittiertBis`) | Schalter „Ausblenden“ im roten Band, gemerkt in `settings.json` |
| `git pull --ff-only` vor dem Repo-Skript, Hinterstand nur für Build-Quellen | identisch (Build-Quellen: `*.swift`, `*.plist`, `*.sh`, `*.entitlements`, `*.icns`); gescheiterte Git-Abfrage = „unbekannt“, nie „aktuell“ |
| „started“ bei unverändertem Build = bereits aktuell | identisch |
| Pipe-Vererbung: Lauf hängt nicht mehr am Kindprozess | nach Prozessende nur noch 2 s Nachlesen statt Warten aufs Pipe-Ende |
| Prozessbaum bei Zeitlimit beenden | Nachfahren über `pgrep -P`, erst SIGTERM, dann SIGKILL |
| Beenden vor Update prüft Erfolg | identisch; läuft danach noch etwas, startet kein Installer |
| `Laufkoordination` (ein Vorgang app-weit) | identisch; Karten- und Sammelschalter sowie „Neu laden“ sperren sich |
| `UpdateKette` (mehrstufig, verifiziert, nie derselbe Befehl doppelt) | identisch; neues Ergebnis „Bereits aktuell“ |
| Nachprüfung ausstehender Updates mit Ziel + echter Prüfung | identisch (`UpdateKette.stagedUrteil`) |
| Zentrales Diagnoseprotokoll + Export | `logs/diagnose-JJJJ-MM-TT.jsonl`, Schalter „Diagnose exportieren“ → maskiertes ZIP der letzten 14 Tage nach `~/Downloads` |
| Protokoll der Karte begrenzt (200 000 Zeichen) | identisch |

Bewusst nicht übernommen (nur Windows): Startmenü-Verknüpfung, PowerShell 7 als winget-Eintrag,
Selbst-Update einer Administrator-Instanz, Einzelstart-/Admin-Übergabe (`Einzelstart.cs`,
`Rechte.cs`), Fenster-Deckelung und schwarzer Rand beim Maximieren (WPF-spezifisch), das
xUnit-Testprojekt.

## G) Windows-Gleichstand 14.10.2026 (Mac 1.0.7, Windows bis 1.3.21)

Portiert:
* **1.3.17** – alle Karten werden gleichzeitig geprüft (TaskGroup, Kopfzeile „x von n fertig“), vorher
  ein gemeinsamer Repo-Abgleich (`Services/RepoAbgleich.swift`: fetch + `merge --ff-only @{u}`, 2 min
  gültig, auch von den Repo-Karten genutzt statt je eigenem fetch) und gemerkter Prüfstand
  (`Services/Pruefstand.swift`, 60 min; eigene Werkzeuge immer neu).
* **1.3.20** – Kimi Code CLI auch als npm-Installation (`/opt/homebrew/bin/kimi`).
* **1.3.21** – Programmierumgebung als Update-Karten; Katalogfelder `pruefExitCodes`, `pruefAbschnitt`,
  `pruefZeilenMuster`, `updateExePfad`; neu nur auf dem Mac: `formel` (Homebrew-Formeln statt winget) und
  Casks ohne `appPfad`. PowerShell 7 als Formel.

Nicht portiert:
* **Prüfung beim Windows-Start** (`--hintergrund`, geplante Aufgabe, Einzelstart-Signal) – auf dem Mac
  bräuchte das einen LaunchAgent; offen.
* **IPv4-zuerst** – betrifft den .NET-HttpClient; URLSession nutzt Happy Eyeballs.
* **`wingetName`**, winget-Neustart-Codes, Tabellen-Parsing von winget – winget-spezifisch.

## H) Windows-Gleichstand 14.10.2026 (Mac 1.0.8, Windows bis 1.3.25)

Portiert:
* **1.3.22** – verkürzte installierte Version gilt als die angebotene (Android Studio: Info.plist
  „2026.2“, Cask „2026.2.1.8“): `Versionen.istVerkuerzteForm`, in `BrewAktualisierer.pruefen` vor dem
  Zahlenvergleich. Zusätzlich nur auf dem Mac: hat brew das Cask selbst installiert und kennt die
  längere Fassung derselben Version, zählt die längere als installierter Stand und Fingerabdruck –
  so bleibt ein Patch-Update (…1.8 → …1.9) sichtbar und verifizierbar.
* **1.3.22** – Kimi-Update fällt auf npm zurück (`/bin/sh -c "kimi update --yes || npm install -g
  --allow-scripts=… @moonshot-ai/kimi-code@latest"`).
* **1.3.22** – `FrischeUmgebung`: ein ungültiges JAVA_HOME (JDK-Update hat den Ordner entfernt) wird
  je Kindprozess durch das Homebrew-JDK ersetzt oder entfernt (`Kommandozeile.umgebung`).

Nur auf dem Mac (Fehler aus dem Lauf vom 14.10.2026):
* **sudo ohne Terminal** – `dotnet-sdk` räumt alte Pakete per sudo weg; ohne Terminal scheiterte das.
  Die App legt `~/Library/Application Support/UpdaterZentrale/askpass.sh` an (osascript-Passwortdialog,
  5 Minuten Frist) und setzt `SUDO_ASKPASS`; Homebrew reicht die Variable durch und hängt `-A` an.
  `fehlergrundText` unterscheidet Abbruch, falsches Passwort und fehlenden Dialog.
* **npm 12 überspringt Installationsskripte** fremder Pakete (`allow-scripts`-Richtlinie). OpenCode
  braucht sein Postinstall (lädt die Programmdatei): `--allow-scripts=opencode-ai` im Katalog.

Nicht portiert:
* **1.3.22** `wingetUpdatePerInstall`, `wingetInstallerTyp`, „nur über Hersteller“ – winget-Verben;
  PowerShell ist hier eine Formel, Android Studio läuft ohnehin über `brew install --cask --force`.
* **1.3.22** Terminal-Startknopf – gibt es auf dem Mac bereits („Fenster“).
* **1.3.23** Backslashes im Windows-Katalog.
* **1.3.24 / 1.3.25** Übernahme-Knopf für Paket-Apps (Appx-Staging, Windows Terminal) – kein
  macOS-Gegenstück; iTerm2 wird beendet und direkt ersetzt.

---

## E) Windows-Gleichstand 1.3.40 (macOS 1.0.16, 24.10.2026)

Übernommen aus UpdateZentrale 1.3.26–1.3.40:

| Windows | macOS |
|---|---|
| Schutzfilter `cliRisiko`, ⚠ auf der Karte, Rückfrage beim Einzelklick | ✅ – eingeordnet nach Mac-Verhalten (iTerm2, JDK 17/21, Android SDK, VS Code, Windscribe) |
| Zwei unabhängige Sammelknöpfe (CLI-kritisch / nicht CLI-kritisch) mit Plan in der Rückfrage und Abhängigkeitshinweis | ✅ 1:1 |
| Sammelplan: Phasen, Selbst-Update zuerst, `nach`, kürzeste zuerst, `zuletzt`, `hauptversionNurPerKlick`, parallele Bahn (max. 3) | ✅ 1:1 |
| Fortsetzung nach dem Selbst-Update (`SammelFortsetzen`, 30 min) | ✅ 1:1 |
| Dauer je Karte (Median der letzten drei), „⏱ nach Dauer“, `DauerSekunden`/`ArbeitSekunden` im Verlauf, `sammellaeufe.jsonl` | ✅ 1:1 |
| Kopfzeile in Zeilen statt Spalten, Fußzeile mit vollem Status, Fortschritt und Laufdetails | ✅ – AppKit hat kein WrapPanel, die Bedienleiste steht fest auf zwei Zeilen |
| Selbst-Update über Prozessnummer, Helfer als Datei, Kopieren erst nach dem Ende | ✅ – `tools/selbstupdate-helfer.sh`, `ditto` in Zwischenordner und Tausch |
| OpenCode-Update per OpenLauncher-Sitzung (`opencodesitzung`) | ✅ – Mac-Fix-Build (`build-install-macos-tuifix.sh`), OpenLauncher.app `--jarvis-auftrag` |
| Neue Programme | ✅ fd, bat, fzf, delta, lazygit, ShellCheck, shfmt, Trivy, FFmpeg, Rclone, scrcpy, uv, Deno, Docker Desktop, WireGuard (wireguard-tools), Windscribe |
| `versionsMuster` / `versionsUrlMuster`, User-Agent für die GitHub-API | ✅ |
| Statuszeile nur am Zeilenanfang, letzte zählt; `failed`/`refused`/`built` | ✅ |
| Firebase CLI mit erlaubten Installationsskripten | ✅ |

Nicht übernommen, weil es das Programm hier nicht gibt oder es Windows-spezifisch ist: ripgrep (nur als Shell-Funktion von
Claude Code), jq (macOS bringt `/usr/bin/jq` mit, kein Homebrew-Paket), CMake (nur aus den Android-Kommandozeilen-Werkzeugen),
Bionic, Kimi Desktop, .NET SDK 8, Python Launcher, Visual Studio 2026 / Build Tools, Windows SDK, WSL, Windows-Terminal,
App Installer (winget), `zip-werkzeug.ps1` (Gradle, Kotlin und uv kommen hier aus Homebrew), winget-Abfrage-Cache und
Hersteller-Installer bei falschem winget-Manifest.

---

## F) Windows-Gleichstand 1.3.44 (macOS 1.0.20, 28.10.2026)

| Windows | macOS |
|---|---|
| 1.3.41/1.3.42 Knopf „An Claude Code übergeben“ im roten Fehlerband: Auftrag mit Problem und Protokollende (14 000 Zeichen) über den OpenLauncher-Start (macOS: nur die Zeilen dieses Programms aus dem Tagesprotokoll; `--jarvis-auftrag`, Opus 5.5, minimal, Schnellmodus, high), Exit-Code geprüft, Doppelklick gesperrt | ✅ `Services/ClaudeUebergabe.swift`, nutzt `OpenCodeSitzungAktualisierer.launcherStarten` |
| 1.3.43/1.3.44 Meldet ein selbst-aktualisierendes CLI „already in progress“: verwaiste Reste derselben Programmdatei samt Nachfahren beenden, dann ein neuer Versuch | ✅ Waise = Elternprozess launchd (PID 1) und mindestens 2 min alt, Suche über den Programmpfad aller Prozesse (nicht pgrep, Claudes Installer heißt „2.1.x“), Nachfahren über `Kommandozeile.prozessbaum`, SIGTERM dann SIGKILL, gezählt nur, was wirklich endete (1.0.22) |

Nicht übernommen: der Umweg über eine `.cmd`-Datei für erhöhte Rechte – auf dem Mac läuft die App nie erhöht.

## G) macOS → Windows 1.3.49 (29.10.2026)

Aus den macOS-Commits 1.0.21, die Windows noch fehlten, übernommen:

| macOS | Windows |
|---|---|
| 1.0.21 Übergabe an Claude Code enthält nur die Zeilen dieses Programms aus dem Tagesprotokoll, `\r`-Fortschrittszeilen getrennt, Zeilen auf 2000 Zeichen gekappt | ✅ `Services/ClaudeUebergabe.cs` |
| 1.0.21 Update-Waisen: Suche über den Programmpfad aller Prozesse, nur ab 2 min Laufzeit, gezählt nur, was wirklich endete | ✅ `Providers/CliAktualisierer.cs` |
| 1.0.21 Android Studio Zeitlimit 120 Minuten | ✅ `programs.json` |

Nicht übernommen, weil nur macOS: Windscribe per `brew fetch` + eigener Installer (1.0.18/1.0.19), Casks vor dem Beenden vorab laden (1.0.22/1.0.24), Fensteranpassung ans MacBook (1.0.17).

## H) Windows-Gleichstand 1.3.85 (macOS 1.0.49–1.0.50, 13.11.2026)

Geprüft: alle Windows-Commits 1.3.50–1.3.85 ohne Mac-Gegenstück.

| Windows | macOS |
|---|---|
| 1.3.80 Kollidiert der Autostash mit `models.json`, gewinnt der lokale Stand (`checkout --theirs`, aus dem Index) | ✅ `RepoAbgleich.laufzeitdateienEntkonflikten` |
| 1.3.51 Eigene Download-Frist des Werkzeugs abgelaufen („exceeded the total deadline“, „Download timed out“): Meldung „Download zu langsam: …“, keine automatische Claude-Übergabe | ✅ zuerst der IPv4-Ersatzdownload (1.0.50: auch bei dieser Meldung), danach die Meldung, nur solange die Programmdatei noch da ist |
| 1.3.50 Protokollauszug der Übergabe behält Fortschritts-Bruchstücke, Kopf und Fuß des Laufs; ohne eigene Zeilen das Dateiende mit eigenem Titel | ✅ `ClaudeUebergabe.zeilenDesProgramms` |
| 1.3.50 Zu junger verwaister Prozess wird gemeldet statt still übergangen, „nicht vollständig beenden“ | ✅ |
| 1.3.84/1.3.85 Kein Upgrade auf „nicht installiert“, auch in der Kette | ✅ sinngemäß für Homebrew-Formeln (`brew upgrade`); Casks ohne brew-Installation laufen weiter legitim als `install --force` |
| 1.3.47 Fehlende oder leere Programmdatei nach abgebrochenem Update | war schon da (`Programmpruefung`) |
| 1.3.59 gemerktes „nicht installiert“ neu prüfen | überholt durch 1.3.61 (Mac 1.0.33: beim Start alles neu prüfen) |

Nicht übernommen:
* **1.3.57** Bun/Deno über `~/.bun`/`~/.deno`: auf dem Mac kommen beide nur aus Homebrew; `bun upgrade` auf die Cellar-Kopie würde brew umgehen. Brew-Karte plus ausgeblendete `bun-nativ`-Karte bleiben.
* **1.3.81** maximiert starten: ausdrücklich „unter Windows“, die Mac-Fenstergröße richtet sich nach `visibleFrame` (siehe D 5).
* **1.3.73, 1.3.74/1.3.77, 1.3.82/1.3.83, ARP-Teil von 1.3.84**: winget- bzw. Visual-Studio-spezifisch.

Nach dem sehr ausführlichen Review (macOS 1.0.51):
* Scheitert nach abgelaufener Download-Frist auch der Ersatzdownload, bleibt es bei „Download zu langsam: …“ (keine Claude-Übergabe). Die Frist zählt nur, wenn das Werkzeug selbst aufgab, nicht beim Zeitlimit der App; die Meldung nennt keine feste Minutenzahl mehr.
* Hält ein eben gestarteter früherer Lauf die Update-Sperre, meldet die Karte „Update läuft noch: …“ statt „Endete mit Code 1“, ebenfalls ohne Claude-Übergabe.
* Autostash: nur `OpenLauncher/models.json` (voller Pfad) gilt als Laufzeitdatei. Waren das die einzigen Konflikte, gilt das Vorspulen als gelungen und der doppelte Stash-Eintrag wird verworfen.
* Protokollauszug: Zeilenkopf per regulärem Ausdruck, Zeitstempel mit festen Ziffern (POSIX), Kopf-/Fuß-Präfixe als gemeinsame Konstanten in `Protokollierung`, die „=====“-Zeile vor einem Laufkopf wird nicht mehr doppelt oder dem falschen Programm zugeordnet.
* Formel-Sperre schreibt `kette.urteil` in die Diagnose und zeigt die Meldung mit dem `brew install`-Hinweis auf der Karte.

## I) Windows-Gleichstand 1.3.122 (macOS 1.0.78, 12.12.2026)

Funktion für Funktion gegen die Windows-UpdateZentrale 1.3.86–1.3.122 geprüft. Der Stand 1.0.71–1.0.77 (KI-Modelle,
Flaschenhals-Konsolidierer, UpdateZentrale-Optimierer), der auf dem Windows-PC geschrieben wurde, baut am Mac fehlerfrei;
die Skripte aller vier Spezial-Karten (KI-Modelle, Jarvis-Verteilung, Konsolidierer, Optimierer) laufen auch in der
Finder-Umgebung (`PATH=/usr/bin:/bin:/usr/sbin:/sbin`) und liefern ihr JSON.

### Jetzt auch am Mac

| Windows | macOS |
|---|---|
| 1.3.106–1.3.111 Knopf „Installieren“ auf Karten, deren Programm fehlt (nur per Klick, nie im Sammellauf, nie aus Jarvis), Ergebnis per echter Prüfung bestätigt, Fehlschlag bleibt „nicht installiert“ | ✅ `Services/Installation.swift`: Cask/Formel per `brew install [--cask]` (statt winget), npm-Werkzeuge über ihren Katalogbefehl `npm install -g`, Antigravity aus dem Hersteller-Manifest mit Prüfsumme (`CliAktualisierer.manifestInstallieren`), Repo-Skripte und Spezial-Karten über ihr Update, alles andere an eine Claude-Code-Sitzung (`ClaudeUebergabe.installationStarten`) |
| „Prüfung beim Windows-Start“ (geplante Aufgabe `--hintergrund`, Schalter, Vorgabe an) | ✅ `Services/Hintergrund.swift`: LaunchAgent `de.frank.updaterzentrale.hintergrund` startet die App nach der Anmeldung ohne Fenster und Dock-Symbol, prüft alles und beendet sich. Schalter „Beim Anmelden prüfen“ oben rechts. Nur aus `/Applications` eingerichtet. Öffnen von Hand zeigt das Fenster der laufenden Prüfung (Reopen bzw. verteilte Nachricht) |
| Versteckter Start liest nur (`App.FensterSichtbar`): KI-Modelle und Jarvis-Verteilung nur `status`, Konsolidierer, Optimierer und KI-Modelle starten keine Sitzung, kein fortgesetzter Sammellauf | ✅ identisch (`Hintergrund.fensterSichtbar`); die Jarvis-Fernsteuerung startet erst mit dem Fenster. Wie unter Windows geht ein Prüffehler auch aus dem versteckten Start automatisch an Claude Code |

### Bewusst nicht übernommen

* **1.3.112–1.3.115** winget-Benutzerpakete ohne Adminrechte, Plakette „ohne Adminrechte“, erhöhter Rückfall: macOS kennt keine erhöhte App (siehe C 1).
* **1.3.105, 1.3.109, 1.3.110** `npmSkripte` und Reparatur des `claude.exe`-Platzhalters: Folge von `ignore-scripts=true` in der Windows-`~/.npmrc` und des npm-installierten Claude Code. Am Mac gibt es keine solche `.npmrc`, Claude Code kommt nativ nach `~/.local/bin`, npm-Pakete mit Installationsskripten tragen `--allow-scripts` im Katalog.
* **1.3.107** `claude-cli` seriell: gehört zum npm-Weg von Claude Code unter Windows; die native Mac-Installation teilt sich keinen npm-Ordner mit den anderen parallelen Karten.
* **1.3.102** Pipe-Leser auf eigenen Threads: WPF-UI-Thread-Problem; `Kommandozeile` liest am Mac ohnehin abseits des Hauptthreads.
* **1.3.97** Python per Pfad statt `py`: Windows-Starter; am Mac immer `/usr/bin/python3`.
* **1.3.90** Netzdienst mit parallelem Verbindungsaufbau und DNS-over-HTTPS: Lücke des .NET-HttpClient; URLSession nutzt Happy Eyeballs, Downloads laufen bei Störung zusätzlich per `curl -4`.
* **MSI-/winget-Abbruch abwarten (0xC000013A), `FremdeSperre` (Visual-Studio-Hintergrunddownload), `WindowsInstaller`**: nur Windows-Installer.
* **`DiagnoseAktualisierer`** (Zeitmessung je Anbieteraufruf): am Mac deckt der Diagnose-Vorgang je Prüfung, Update und Installation (`ProgrammViewModel.lauf`) Beginn, Ende, Dauer und Urteil schon ab.
* **Microsoft Store, winget, Administrator-Komplex, Startmenü-Verknüpfung, Autostart-Umstellung**: siehe C und F; am Mac durch Homebrew bzw. gar nicht nötig.

Nach dem sehr ausführlichen Review (macOS 1.0.79):
* Öffnen von Hand während des versteckten Starts: Bitte als bleibende Datei plus zweimal die verteilte Nachricht, Beobachter vor dem Aufbau; endet die versteckte Instanz gerade, startet die neue normal, und die versteckte liest die Bitte vor dem Beenden noch einmal.
* Versteckte Prüfung wartet auf das Netz (bis 45 s, wie die verzögerte Windows-Aufgabe), LaunchAgent ohne `ProcessType Background` (keine Drosselung nach dem Öffnen).
* Manifest-Neuinstallation legt `~/.local/bin` vor dem Download an; npm-Installation läuft im npm-Ordner; die OpenCode-Karte installiert über ihre Fix-Build-Sitzung.

## J) Windows-UpdateZentrale-Portierer (macOS 1.0.80, 12.12.2026)

Gegenstück zum macOS-UpdateZentrale-Portierer der Windows-UpdateZentrale 1.3.123 (`Providers/UzPortiererAktualisierer.cs`,
Art `uzportierer`). Beide Karten sind dünne Hüllen über `Werkzeuge/updatezentrale-portierer/portierer.py`; am Mac gilt die
Richtung `windows-nach-mac` mit eigenem Buch (`daten/windows-nach-mac.json`), eigenem Anspruch und eigenem Auftrag.

| Windows | macOS |
|---|---|
| Karte „macOS-UpdateZentrale-Portierer“, Art `uzportierer`, Prüfen = `portierer.py status` | ✅ Karte „Windows-UpdateZentrale-Portierer“ (`Providers/UzPortiererAktualisierer.swift`), `/usr/bin/python3 … status --richtung windows-nach-mac` |
| Aktualisieren: `starten` beansprucht, dann OpenLauncher mit `--jarvis-auftrag`, neuestes Opus, minimal, Schnellmodus, Effort high | ✅ identisch über `OpenCodeSitzungAktualisierer.launcherStarten` |
| OpenLauncher fehlt oder Start mit Code ≠ 0 → `freigeben`, Anspruch zurück | ✅ identisch |
| Versteckter Start liest nur (`App.FensterSichtbar`) | ✅ `Hintergrund.fensterSichtbar` |
| Sitzungsart (keine Claude-Übergabe, „Sitzung baut“), Installieren über den Update-Weg, Untertitel, Befehlsbeschreibung | ✅ `istSitzungsArt`, `Installation.weg`, `cliKritischGrund`, `befehlsbeschreibung` |

Im gemeinsamen Skript behoben: `host()` nimmt am Mac den festen `LocalHostName` (`scutil`), sonst den Namen ohne
DNS-Suffix. Ohne gesetzten HostName meldet `gethostname()` am Mac, was der Router vergibt („Mac.lan“, anderswo
„MacBook-Air-von-Frank.local“); wechselte der Name zwischen `starten` und `melden`, hätte `melden` den eigenen Anspruch
für fremd gehalten und bis zum Verfall (24 h) als „läuft“ stehen lassen.

Commits dieser Richtung tragen „(Portierung von Windows)“, damit der Windows-Portierer sie nicht zurückportiert.
* Installation abbrechbar (Abbruch-Marke auch für „installation“, wie Windows 1.3.108) (macOS 1.0.80).
* Startzeit der versteckten Instanz vom System (`launchDate`), sonst übersah sie eine frühe Bitte ums Fenster (macOS 1.0.81).

Nach dem sehr ausführlichen Review des Portierers (macOS 1.0.82):
* `starten` und `freigeben` laufen ohne Abbruch-Marke (Windows: `CancellationToken.None`): Ein Abbruch während des Launcher-Starts oder nach dem gelandeten Anspruch lässt keinen Anspruch ohne Sitzung mehr 24 h stehen. Wurde während `starten` abgebrochen, gibt die Karte den Anspruch danach zurück und startet keine Sitzung (1.0.83).
* `SitzungsStartSperre`: Optimierer, Konsolidierer und Portierer beanspruchen in der App nacheinander, damit im Sammellauf nicht zwei `starten` zugleich holen und beide eine Sitzung an denselben Dateien starten.
* `portierer.py host()`: der Rechnername wird je Mac einmal festgehalten (`rechnername.txt` im Zustandsordner), damit `starten` und `melden` denselben Namen tragen, auch wenn `scutil` in einem Prozess scheitert.

## K) Windows-Gleichstand 1.3.155 (macOS 1.0.91–1.0.96, 16.12.2026)

Erster Lauf des Windows-UpdateZentrale-Portierers (Richtung `windows-nach-mac`, bis f3d5f974d). Geprüft: alle
Windows-Commits 1.3.123–1.3.155 ohne Mac-Gegenstück. 1.3.123 (Portierer), 1.3.140/1.3.141 (Vorspulen bei fremdem
Rebase), 1.3.150 (ROG Strix), 1.3.152/1.3.153 (Stempel angleichen, merge-tree-Vorhersage) und 1.3.156/1.3.157
(Katalog frisch lesen) waren schon im Gleichschritt gebaut. Ältere Kandidaten der Liste stehen in Abschnitt I.

### Jetzt auch am Mac

| Windows | macOS |
|---|---|
| 1.3.125/1.3.127 Autostash-Konflikt an den ungemergten Dateien erkannt (git 2.56 meldet „resulted in conflicts“), Stash nur verworfen, wenn oben der Autostash liegt, vorher `git reset --quiet`; nichts Ungemergtes = Stash bleibt | ✅ `RepoAbgleich.konfliktDateien`, `autostashOben` (1.0.91). Vorher verwarf der Mac den Stash auch, wenn gar nichts aufzulösen war |
| 1.3.144/1.3.145 eigener Installationsweg per Herstellerbefehl (`installExePfad`, `installArgumente`), Kimi Code CLI über `install.ps1` | ✅ `Installation.Weg.befehl`; Kimi über `/bin/bash -c "set -o pipefail; curl -fsSL …/install.sh \| bash"` (1.0.92) |
| 1.3.125/1.3.126 ein noch ausstehendes Update sperrt nur dasselbe Angebot (`GleichesUpdateAusstehend`), neuere Angebote und Sitzungskarten bleiben planbar | ✅ `hatUpdate`, `Versionen.versionsZahl` (1.0.93) |
| 1.3.125 REVIEW-Zeile in Installations-, Update- und OpenCode-Auftrag; OpenCode-Auftrag: erst Commit, Push, Review, dann der eine Bau; Prüffehler-Auftrag: Bump, Prüfbau, Commit, Push, dann Review | ✅ `ClaudeUebergabe.reviewZeile`, `OpenCodeSitzungAktualisierer.auftrag`, `PruefFehlerUebergabe` (1.0.94) |
| 1.3.125 OpenLauncher meldet sich nach zwei Minuten nicht: „Sitzung läuft vermutlich“, Start gemerkt, keine zweite Sitzung | ✅ (1.0.94). 1.3.127 `NichtGestartet` (explorer.exe führte das Startskript nie aus) deckt am Mac schon `-1` aus `Process.run()` ab |
| 1.3.125 `PerInstallOhneAngebot`: bei unlesbarem Stand kein blindes `install --force` | ✅ `UpdateKette.caskOhneAngebot` (1.0.96) für Casks: unbekannt/Fehler heißt dort nur „Homebrew nicht lesbar“ (fehlt, Zeitlimit, Cask unbekannt); ein beschädigtes App-Bündel prüft als „nicht installiert“ und bleibt per `install --force` reparierbar |
| 1.3.127 offene Konflikte ohne git-eigene Hinweiszeilen (`error:`/`fatal:`) | ✅ `RepoAbgleich.offeneKonflikte` liest über `konfliktDateien` (1.0.96) |
| 1.3.139 Vollständigkeitsprüfung misst bei Symlinks das Ziel | ✅ `Programmpruefung` (1.0.95): Formeln unter `/opt/homebrew/bin` und `~/.local/bin` sind Symlinks, `attributesOfItem` maß bisher den Link |

### Schon gleichwertig

* **1.3.125** „Nein“ vorausgewählt im Selbst-Update: `update-zentrale.sh` hat schon `default button "Nein"`.
* **1.3.125–1.3.127** `versionsDatei`/`versionsDateiMuster` (Android Studio, Git): winget-Tabelle; am Mac liest die Prüfung die Info.plist, verkürzte Formen regelt `Versionen.istVerkuerzteForm` (Abschnitt H).
* **1.3.148** winget-Kopie eines CLI per winget aktualisieren: Keine Mac-CLI-Karte zeigt auf eine Cellar-Kopie (Deno und Bun sind brew-Karten); die Ausweichpfade unter `/opt/homebrew/bin` sind npm-Kopien, die `NpmGlobal` schon behandelt.
* **1.3.151** HP-Fassung auf einem ROG Strix: nur im gemeinsamen `Werkzeuge/jarvis-verteilung/jarvis_verteilung.py`, gilt für beide Karten.

### Nicht portierbar

* **1.3.128–1.3.130, 1.3.154, 1.3.155** fsmonitor-Daemons vor dem Git-Update stoppen, Installer-Sperren benennen, auf Git Bash warten (`warteAufProzesse`, `warteMinuten`, `warteOrdner`): Der Git-für-Windows-Installer scheitert an Dateien, die laufende Prozesse offen halten. Am Mac kommt Git aus Homebrew bzw. den Command Line Tools, ersetzte Dateien in Benutzung blockieren nichts.
* **1.3.139** `PSModulePath` frisch aus der Registry: Windows-PowerShell-spezifisch.
* **1.3.147** Deno im winget-Paketordner, **1.3.149** winget-Benutzerpakete ohne Adminrechte wiederholen: winget bzw. Administrator-Komplex (C 1).
* **1.3.146** README-Text zur Installation: am Mac mit 1.0.92 eigener Eintrag in der README.

Nach dem sehr ausführlichen Review (macOS 1.0.98):
* Sind nach einem kollidierenden Autostash alle Konflikte aufgelöst, nimmt `git reset --quiet` die sauber gemergten Pfade immer aus dem Index, auch wenn der Stash liegen bleibt (sonst committete eine parallele Sitzung sie mit).
* Verworfen wird nur ein Stash, den dieser Merge angelegt hat: Die Id von `refs/stash` vor dem Merge wird gemerkt, oben muss danach ein neuer Autostash liegen, und `reset` muss gelungen sein. Ein älterer Autostash oder der einer parallelen Sitzung bleibt.
* Wird der Konflikt nur an den ungemergten Dateien erkannt, trägt die Ausgabe das Stash-Merkmal: Die Karte meldet „liegen jetzt im Git-Stash“ statt „abweichender Verlauf“.
* Bewusst belassen: Kimis `install.sh` läuft ohne eigene Prüfsumme, wie der Windows-Weg (`install.ps1` per `irm | iex`); es ist der offizielle Herstellerweg, die Rückfrage nennt den Befehl.

**Nur am Mac (1.0.100/1.0.101, 17.12.2026): Jarvis-Reiter „Manuelle Updates“.** `Fernsteuerung` meldet unter `werkzeuge` alle Karten des Katalogs und kennt den
Auftrag `manuell` mit `id` (`HauptViewModel.fernManuellPlan`, `manuellErgebnis`, `ProgrammViewModel.manuellHindernis`). Der App-Teil steht
seit Windows 1.3.162 auch in der Windows-UpdateZentrale (samt den Review-Befunden aus 1.0.101); offen bleibt dort die Strecke über
Relay und PC-Brücke (siehe UpdateZentrale/README.md, „Offen“).

### UpdateZentrale-Optimierer, 17.12.2026 (macOS 1.0.102/1.0.103, Windows 1.3.160/1.3.161)

Auf beiden Seiten: Eine KI-Modell-Sitzung, die „fehler“, „später“ oder „übersprungen“ meldet, gilt nicht mehr als „Nachträglich bestätigt“
(`OhneEinbau`); ausstehende Läufe werden beim Start aus der eben gelaufenen Prüfung beurteilt statt doppelt abgefragt; Aufträge an CLI-Sitzungen
erkennen einen laufenden Sammellauf an `fern/stand.json`.

Am Mac von Windows nachgezogen: `--version` mit Fehlercode oder ohne Version ist ein Prüffehler; `versionsDatei` für Android Studio; die
Kurzform-Regel gilt nicht, wenn Homebrew genau diese Fassung als installiert führt; Protokolle werden nach 30 Tagen aufgeräumt.

Nur am Mac: eine gemeinsame `brew info`-Abfrage je Sammelprüfung (`BrewSammelstand`); unter Windows fragt `winget list` ohnehin alles auf einmal.
Unter Windows noch offen: die Frist der Ja/Nein-Fenster der App (`Dialoge.Fragen`, am Mac 240 s, dann „Nein“).
