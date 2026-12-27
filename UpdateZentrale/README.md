# UpdateZentrale

Ein Windows-Programm, das alle wichtigen Werkzeuge an einer Stelle prüft und aktualisiert:
Claude Code CLI,
Codex CLI, Kimi Code CLI, Antigravity CLI, OpenCode, GitHub CLI, PowerShell 7, die Kommandozeilen-Werkzeuge (ripgrep, fd,
bat, fzf, jq, delta, lazygit, ShellCheck, shfmt, Trivy, FFmpeg, Rclone, scrcpy, uv), Stream Deck, VPN (WireGuard,
Windscribe), die komplette Programmierumgebung (.NET 8 und 10, Node.js, Deno, Java, Gradle, Kotlin, Rust, Go,
Python, Visual Studio, VS Code, Android Studio und SDK, Git, Docker, Windows SDK, npm-Werkzeuge …), winget selbst
sowie die eigenen Werkzeuge OpenLauncher, TVO, CVO und die UpdateZentrale.

Start über die Verknüpfung **UpdateZentrale** auf dem Desktop oder im Startmenü (`create_shortcut.ps1` legt beide an).

---

## Was das Programm macht

| Bereich | Verhalten |
|---|---|
| **Prüfen** | Alle Einträge werden gleichzeitig geprüft (nur winget läuft in einer eigenen Reihe); die Fußzeile zeigt „x von n fertig". Zeigt installierte Version → verfügbare Version. Jeder Start prüft alle Programme neu: installiert, welche Version, was ist verfügbar. Das gemerkte Ergebnis füllt die Karten nur, bis ihre Prüfung beginnt; eine gescheiterte Prüfung löscht den letzten klaren Stand nicht. |
| **Repo-Abgleich** | Vor der Prüfung der eigenen Werkzeuge (OpenLauncher, TVO, CVO, UpdateZentrale) wird `~/proggs` einmal mit GitHub abgeglichen: `git fetch` und Vorspulen (`--ff-only`), nie ein Merge. Erst dadurch ist bekannt, welche Version im Repo wartet. Lässt sich das Repo nicht vorspulen (lokale Änderungen im Weg), steht das in der Fußzeile, und die Karten zählen weiter die wartenden Commits. Eine verwaiste `.git/index.lock` und ein abgebrochenes Vorspulen repariert die UpdateZentrale selbst, ohne den Arbeitsbaum anzufassen. |
| **Prüfung beim Windows-Start** | Schalter in der Fußzeile, standardmäßig an. 45 Sekunden nach der Anmeldung startet die UpdateZentrale unsichtbar (`--hintergrund`), gleicht das Repo ab, prüft alles und beendet sich wieder. Wird sie währenddessen von Hand geöffnet, erscheint das Fenster mit dem laufenden Fortschritt. Eingerichtet wird das als geplante Aufgabe „UpdateZentrale - Hintergrund" (dafür muss die App einmal mit Administratorrechten laufen), ohne den Schalter „Immer als Administrator" als normaler Autostart-Eintrag. |
| **Aktualisieren** | Läuft für jedes Programm still durch, ohne dass eine fremde Oberfläche aufgeht. Die Schaltfläche lädt nur dann zum Klick ein, wenn wirklich eine neuere Version vorliegt; ist alles aktuell, steht dort „Aktuell" und sie ist abgeschaltet. |
| **Installieren** | Findet die Prüfung ein Programm nicht, heißt der Knopf der Karte „Installieren“. Nach einer Rückfrage installiert er winget-Pakete per `winget install`, npm-Werkzeuge per `npm install -g`, native CLIs mit Hersteller-Manifest (`ersatzDownload` + `versionsUrl`, z. B. Antigravity) per geprüftem Manifest-Download nach `exePfad` samt `<exe> install` (PATH) wie das offizielle Installskript, CLIs mit `installExePfad` + `installArgumente` (z. B. Kimi Code: offizielles `install.ps1` nach `~/.kimi-code`, ohne Adminrechte, ohne cmd-Sonderzeichen) über diesen Herstellerbefehl, und baut die eigenen Werkzeuge über ihr Skript; danach bestätigt eine echte Prüfung den Stand. Programme ohne eigenen Installationsweg gehen als Installationsauftrag an eine Claude-Code-Sitzung. Nie Teil eines Sammellaufs. |
| **An CLI übergeben** | Steht auf jeder Karte mit echtem Update. Startet über den OpenLauncher eine neue Claude-Code-Sitzung (Opus 5.6, Minimal, Schnellmodus, Effort High), die das Update samt Katalogeintrag als Auftrag bekommt und vollständig ausführt. Die Auftragsdatei liegt unter `auftraege/update-<id>-….md`. |
| **Sammelknöpfe** | Zwei unabhängige Knöpfe: „⚠ CLI-kritische Updates installieren“ und „Updates installieren · nicht CLI-kritisch“. Je eine Rückfrage mit der geplanten Reihenfolge, dann in Phasen (siehe „Zwei Sammelknöpfe“). Unabhängige Selbst-Updater laufen parallel neben der seriellen Bahn. |
| **Dauer und Sortierung** | Jede Karte zeigt, wie lange ihr Update zuletzt gedauert hat (Median der letzten drei echten Updates) oder eine Schätzung. Der Schalter „⏱ nach Dauer" sortiert innerhalb jeder Gruppe die kürzesten nach oben; die Gruppen bleiben zusammen. |
| **Laufende Programme** | Wird pfadgenau erkannt (inklusive Helferprogramme). Muss ein Programm für das Update beendet werden, fragt die App vorher und startet es danach wieder, wenn es vorher lief. |
| **Autostart** | Wird pro Programm angezeigt und lässt sich auf eine geplante Aufgabe mit Administratorrechten umstellen. |
| **Als Administrator** | Schiebeschalter pro Programm sowie für die UpdateZentrale selbst. |
| **Hell und Dunkel** | Umschalter oben rechts; die Wahl wird gemerkt, die Fenstertitelleiste zieht mit. |
| **Protokoll** | Rechts oben steht die vollständige Ausgabe des jeweiligen Update-Werkzeugs. |
| **Terminal** | Rechts unten eine eingebaute PowerShell-Zeile mit den Rechten der UpdateZentrale, dazu eine Schaltfläche für ein echtes Terminalfenster. |

### Zwei Sammelknöpfe und ihre Reihenfolge

Oben stehen zwei voneinander unabhängige Knöpfe; welcher zuerst läuft, entscheidest du:

* **⚠ CLI-kritische Updates installieren** – seit 1.3.134 vorsichtig gefasst wie am Mac (`ProgrammEintrag.CliKritischGrund`):
  die Einträge mit `cliRisiko`, dazu die eigenen Werkzeuge (`reposkript`: bauen und starten neu, auch die UpdateZentrale selbst),
  die Karten, die eine eigene CLI-Sitzung starten (OpenCode, KI-Modelle, Konsolidierer, Optimierer, Portierer), jedes Programm,
  das für das Update beendet oder neu gestartet wird, und alles aus den Gruppen „Entwicklung …“ (Sprachen, SDKs, Werkzeuge, die
  laufende Builds und Sitzungen benutzen). Genau diese Karten tragen das ⚠ mit dem Grund im Tooltip und fragen beim Klick nach.
  Die Phasen des Sammellaufs richten sich weiter nur nach `cliRisiko`. Die Rückfrage davor ist zugleich die
  Aufforderung, Claude Code, Codex, OpenCode und alle Terminalfenster zu schließen; danach fragt der Lauf nicht noch einmal.
  Eingeordnet sind (Stand 1.3.36): PowerShell 7 und Git (die Hooks und Werkzeuge der Sitzungen laufen über `pwsh` und Git Bash),
  Node.js (MCP-Server und npm-CLIs), Windows-Terminal, WSL, Go, Bun, JDK 21 (Gradle-Daemons, Android-Builds), Android SDK
  (adb-Server), VS Code (integriertes Terminal), Windscribe
  (VPN-Abbruch). Nicht kritisch sind die CLI-Selbst-Updates (Claude Code, Codex, Kimi, Antigravity: laufende Sitzungen
  behalten ihre Version) und die kleinen Kommandozeilen-Werkzeuge.
* **Updates installieren · nicht CLI-kritisch** – alles andere, in dieser Reihenfolge:

1. **Repo-Abgleich** (`git fetch` und Vorspulen) schon bei der Prüfung – erst danach ist bekannt, welche eigenen Werkzeuge neu gebaut werden müssen.
2. **UpdateZentrale zuerst und allein** (seit 1.3.134 im CLI-kritischen Lauf). Ihr Skript baut neu und startet die App neu.
   Der Rest des Sammellaufs wird vorher in `settings.json` (`sammelFortsetzen`, samt `cliBestaetigt`) gesichert; die neue Fassung
   setzt ihn nach ihrer Startprüfung ohne zweite Rückfrage fort (nur innerhalb von 30 Minuten, nie beim versteckten Start bei
   der Anmeldung).
3. **Phase 1 – Eigene Werkzeuge** (OpenLauncher, TVO, CVO): Sie fragen Ja/Nein, und direkt nach dem Klick sitzt man noch davor.
4. **Phase 2 – CLI-kritisch** gehört zum anderen Knopf. Enthält ein Plan sie doch einmal (etwa nach einer Fortsetzung), hält
   der Lauf davor an und fragt: CLIs schließen und „Ja“, oder „Nein“ – dann bleiben sie offen und der Rest läuft weiter.
5. **Phase 3 – der Rest.** Seriell: winget/MSI/Store (ein Installer zur Zeit), npm (ein gemeinsamer Baum), die Hilfsskripte
   (sie schreiben den PATH) und sdkmanager (braucht das JDK).
   Parallel daneben (höchstens drei): nur Einträge mit `parallel` – Claude Code, Codex, Antigravity, rustup und der Start
   der OpenCode-Sitzung.
   Voraussetzungen und das, was auf sie wartet (`nach`), laufen immer beide seriell.
6. **Zum Schluss** alles mit `zuletzt` (App Installer).

Was auf ein gescheitertes, abgebrochenes oder übersprungenes Update wartet (`nach`), wird ausgelassen und am Ende mit Grund
genannt. Ein Programm, das für sein Update beendet wurde, startet auch nach einem Fehlschlag wieder. Wer das Fenster während eines
Updates schließt, wird gefragt; ohne Antwort bleibt es offen (seit 1.3.185).

Die Fußzeile zeigt den Gesamtstand vollständig und darunter je laufendem Update eine Zeile mit Position, Phase, Startzeit und
erwarteter Dauer.

Innerhalb jeder Phase geht das kürzeste erwartete Update zuerst, die großen Installer (Visual Studio, Android Studio, Docker)
also ans Ende. `zuletzt` (App Installer = winget selbst) steht immer ganz hinten. Ein Sprung der Hauptversion läuft wie jedes andere
Update mit (seit 1.3.94); die Frage vor dem Sammellauf markiert ihn als „neue Hauptversion“.

### Protokolle und Verifikation

Jeder Update-Lauf wird **überprüft und dauerhaft mitgeschrieben** – ein Programm gilt erst dann
als aktualisiert, wenn sich nachweislich etwas geändert hat, nicht schon weil ein Installer
„fertig" gemeldet hat.

Dafür liest die App vor und nach dem Lauf einen *Fingerabdruck* und vergleicht beide. Was das
ist, hängt von der Update-Art ab:

| Art | Fingerabdruck |
|---|---|
| `winget`, `store` | die installierte Version (bei Paket-Apps aus `Get-AppxPackage`) |
| `cli` | die gemeldete Version, bei Werkzeugen ohne Version stattdessen der Trockenlauf-Plan – der muss danach leer sein |
| `reposkript` | Version **und** Schreibzeit der gebauten Programmdatei (die csproj-Version allein ändert sich beim Neubau nicht) |

Daraus wird eines von fünf Ergebnissen:

| Ergebnis | Bedeutung |
|---|---|
| **Erfolgreich** | Der Fingerabdruck hat sich geändert – das Update ist nachweislich angekommen. |
| **Ausstehend** | Der Installer hat das Update abgelegt, es wird beim nächsten Start des Programms aktiv. Beim nächsten Start der UpdateZentrale wird das rückwirkend bestätigt; kommt es binnen sieben Tagen nicht an, wird es als Fehler ausgewiesen. |
| **Abgebrochen** | Es war nichts offen, oder du hast im Rückfragefenster abgelehnt. |
| **Fehlgeschlagen** | Das Werkzeug selbst hat einen Fehler gemeldet – mit Grund, etwa fehlende Administratorrechte. |
| **Nicht verifiziert** | Der heikelste Fall: Erfolg gemeldet, aber nichts hat sich geändert. Wird rot ausgewiesen statt stillschweigend als Erfolg verbucht. |

Auf der Karte steht danach eine Zeile „Zuletzt: … – Ergebnis", bei Problemen zusätzlich ein rotes
Band mit dem Grund und einer Schaltfläche **Protokoll öffnen**.

Das rote Band bleibt stehen, bis es über das **✕** rechts oben weggeklickt wird – es verschwindet
also nicht von allein und geht beim Schließen der App nicht verloren. Weggeklickt wird nur die
Anzeige: im Tagesprotokoll und in `verlauf.jsonl` steht der Lauf unverändert, und die graue
Zeile „Zuletzt: …" nennt ihn weiter. Tritt später ein **neuer** Fehler auf, erscheint das Band
wieder, weil sein Zeitstempel jenseits der quittierten Marke liegt.

Abgelegt wird alles in `%LOCALAPPDATA%\UpdateZentrale\logs\`:

* `updates-JJJJ-MM-TT.log` – ein Tagesprotokoll. Pro Lauf ein Kopf mit Zeit, Programm, Art,
  genauem Befehl, ob erhöht gelaufen wurde und dem Stand vorher; danach die rohe Ausgabe des
  Werkzeugs; am Ende Ergebnis, Begründung, Stand nachher und Exit-Code. Auch Programmausnahmen
  landen hier.
* `verlauf.jsonl` – eine Zeile je Lauf, maschinenlesbar. Daraus lädt die App beim Start, was
  zuletzt passiert ist. Seit 1.3.31 mit `DauerSekunden` (ganzer Klick, Vorprüfung bis Urteil) sowie `SammelId`,
  `SammelPhase` und `SammelPosition`, wenn der Lauf Teil von „Alle Updates installieren" war.
* `probleme.jsonl` – **alles, was nicht klappte** (seit 1.3.183): gescheiterte, abgebrochene und nicht verifizierte Updates, Prüfungen
  ohne Ergebnis oder über 30 s, Repo-Abgleich, abgewiesene Starts, unbeantwortete Fenster, Übergaben, Ausnahmen. Je Problem der Befehl
  darunter mit Exit-Code und dem Ende seiner Ausgabe, ob es der versteckte Start war, und ein Schlüssel: Dasselbe Problem am selben Tag
  ist nur eine kurze Zeile `wiederholt`. Geheimnisse sind maskiert. Bleibt über die 30 Tage der Tagesprotokolle hinaus (höchstens
  5 MB, dann fällt die ältere Hälfte weg). Gefüllt wird die Datei an der einen Stelle, durch die jedes Diagnose-Ereignis läuft
  (`Services/Problemprotokoll.cs`); neue Provider brauchen dafür nichts Eigenes. Der UpdateZentrale-Optimierer beginnt damit.
* `prueflaeufe.jsonl` – je Prüflauf aller Karten eine Zeile: Version, sichtbar oder versteckt, Gesamtdauer, Repo-Abgleich, je Karte
  Millisekunden und Zustand. Damit ist die Geschwindigkeit auch über Monate vergleichbar.
* `diagnose-JJJJ-MM-TT.jsonl` – jeder Schritt einzeln: Vorgänge, Karten, Befehle mit Argumenten, Dauer, Exit-Code und Ausgabe, Antworten
  in den Ja/Nein-Fenstern (30 Tage).
* `sammellaeufe.jsonl` – je Sammellauf eine Zeile `plan` (Reihenfolge, Phase, parallel ja/nein, erwartete Dauer,
  gemessen oder geschätzt) und eine Abschlusszeile mit Beginn, Ende, Dauer und Ergebnis je Programm sowie der
  Gesamtdauer. Damit lassen sich Reihenfolge und Schätzungen später gegen die echten Zeiten prüfen.
* Im Tagesprotokoll stehen im Fuß jedes Laufs `Dauer:` und `Sammellauf:`. Die strukturierte Diagnose misst zusätzlich
  jede Prüfung und jedes Update als Vorgang mit Dauer.
* winget-Prüfungen nutzen eine gemeinsame Abfrage `winget list --source winget` (90 s gültig, nach jedem Installer
  verworfen); das Tagesprotokoll vermerkt sie unter `[winget]`. Konnte winget seinen Katalog nicht auffrischen (es endet
  trotzdem mit Code 0) und ist der letzte Stand älter als sechs Stunden, steht keine winget-Karte auf „aktuell“.

Die Schaltfläche **Protokolle** in der Fußzeile öffnet diesen Ordner.

### Administratorrechte

Zum **Prüfen** braucht die UpdateZentrale keine Administratorrechte, ebenso wenig für die
Kommandozeilen-Werkzeuge und die eigenen Werkzeuge. Gebraucht werden sie nur zum **Installieren**
von Paket-Apps (Claude Desktop, Codex Desktop, PowerShell 7). Schlägt eine Prüfung fehl, liegt es
also nicht an den Rechten – siehe `bugs/desktop/dotnet-httpclient-ipv6-haenger.md`.

* Die UpdateZentrale markiert sich beim ersten Start selbst mit dem Windows-Kompatibilitätsschalter
  **RUNASADMIN**. Dadurch startet sie erhöht – egal ob über die Desktop-Verknüpfung, das Startmenü
  oder einen Doppelklick auf die Programmdatei. Der Schalter in der Fußzeile schaltet das wieder ab.
* **Ausnahme Autostart:** Programme, die Administratorrechte brauchen, überspringt Windows im
  normalen Autostart (`HKCU\...\Run`) still – das ist eine Vorgabe der Benutzerkontensteuerung.
  Deshalb bietet jede betroffene Karte die Umstellung auf eine **geplante Aufgabe** an
  (Anmelde-Trigger, höchste Rechte, keine Rückfrage). Der bisherige Autostart-Eintrag wird dabei
  gesichert und beim Zurückstellen wiederhergestellt. Das Anlegen der Aufgabe setzt voraus, dass die
  UpdateZentrale gerade selbst erhöht läuft.
* Das Programmmanifest bleibt bewusst auf `asInvoker`: ein fest erzwungenes
  `requireAdministrator` würde auch jeden Installer erhöht starten, und benutzerbezogene
  Installationen (winget, Squirrel) landen dann im falschen Profil.

---

## Neue Programme hinzufügen (ohne Neubau)

Alles steht in **`programs.json`** im Projektordner. Die App liest die Datei bei jedem Start und
über die Schaltfläche **Neu laden**. Ein neues Programm ist also ein weiteres Objekt in
`programme` – kein Code, kein Build.

```jsonc
{
  "id": "beispiel",                    // eindeutig, dient als Schlüssel für Einstellungen und Aufgaben
  "name": "Beispielprogramm",
  "gruppe": "KI-Anwendungen",          // Überschrift in der Liste; freie Wahl
  "beschreibung": "Kurztext auf der Karte.",
  "art": "winget",                     // siehe Tabelle unten
  "wingetId": "Hersteller.Paket",
  "exePfad": "%LOCALAPPDATA%/Programs/Beispiel/Beispiel.exe",
  "prozesse": ["Beispiel"],            // Hauptprozess(e), ohne .exe
  "helferProzesse": ["BeispielTray"],  // Helfer, die den Installer sonst blockieren
  "beendenVorUpdate": true,
  "neuStartenNachUpdate": true,
  "akzent": "#3FA9F5"                  // Farbe des Kennzeichens
}
```

Pfade werden mit **Schrägstrichen** geschrieben (kein Escaping nötig); `%VARIABLEN%` werden
aufgelöst und Windows bekommt intern die gewohnte Schreibweise.

Prozessnamen werden immer gegen den Ordner aus `exePfad` geprüft. Kollidieren zwei Programme im
Namen und lässt sich das nicht über den Pfad trennen (etwa `claude` als CLI und als Store-App),
bleibt `prozesse` besser leer – lieber kein Merkmal als ein falsches.

### Die Update-Arten

| `art` | Wofür | Pflichtfelder | Prüfung | Update |
|---|---|---|---|---|
| `winget` | Alles, was winget kennt | `wingetId` | `winget list --id …` (bzw. `--name …`) | `winget upgrade --id … --silent` (bzw. `--name …`) |
| `cli` | Werkzeuge, die sich selbst aktualisieren | `exePfad`, `updateArgumente` | `pruefArgumente` (Trockenlauf) **oder** `npmPaket` **oder** `versionsUrl` | `exePfad updateArgumente` |
| `store` | Store-signierte MSIX-Pakete | `appxName`, `packageFamilyName`, `storeProduktId` | `Get-AppxPackage` + `winget upgrade`-Liste | `winget upgrade --id <ProduktId> --source msstore --silent` |
| `reposkript` | Eigene Werkzeuge in `~/proggs` | `skript`, `statusPraefix` | `git rev-list HEAD..origin/main` + csproj-Version gegen gebaute Exe | ruft das vorhandene PowerShell-Skript auf |
| `opencodesitzung` | OpenCode mit Windows-Fix | `npmPaket` | npm-Version gegen `current.json` | startet eine OpenLauncher-Sitzung (`--jarvis-auftrag`: Opus 5.6, minimal, Schnellmodus, high), die die neue Version mit dem Fix verschmilzt und baut; die Karte steht auf „Sitzung baut", bis eine Prüfung die neue Version sieht |
| `kimodelle` | KI-Modell-Updater: bezahlte Modelle von OpenAI, Gemini, Anthropic, Kimi überall aktuell halten | – | `Werkzeuge/ki-modelle/ki_modelle.py pruefen`: models.dev + OpenRouter gegen `OpenLauncher/models.json` auf origin/main; nur eine höhere Version einer schon genutzten Familie (Astra, Opus, Argon, Kimi Pro …) zählt, neue Familien sind nur ein Hinweis | `ki_modelle.py starten` beansprucht das Modell per Push ins Buch `Werkzeuge/ki-modelle/daten` (nur ein Rechner gewinnt) und startet eine OpenLauncher-Sitzung (neuestes Opus aus models.json, minimal, Schnellmodus, high), die es überall einbaut – Jarvis auf dem Fold 8 zuerst – und den Vorgänger derselben Familie entfernt; „Sitzung baut“, bis models.json das neue Modell zeigt. Der versteckte Anmeldestart liest nur |
| `flaschenhals` | Session-Flaschenhals-Regel-Konsolidierer: einmal pro Woche alle Regeln des Skills `session-flaschenhals` prüfen, konsolidieren und verbessern, damit sie das Programmieren beschleunigen statt bremsen | – | `Werkzeuge/flaschenhals-konsolidierer/konsolidierer.py status`: liest das Buch `daten/stand.json` auf origin/main; fällig, wenn die letzte Konsolidierung (auf irgendeinem Rechner) mindestens 7 Tage her ist. Die Karte zeigt letzte und nächste Prüfung | `konsolidierer.py starten` beansprucht die Woche per Push ins Buch (nur ein Rechner gewinnt) und startet eine OpenLauncher-Sitzung (neuestes Opus aus models.json, minimal, Schnellmodus, Effort high) mit dem Auftrag aus `auftrag-vorlage.md`: messen, Maßnahmen zurücknehmen/zusammenlegen/verbessern, Bericht unter `berichte/`, Standard-Review (zwei Agenten, höchstens 20 Befunde), dann `melden --ergebnis erledigt`. Bestätigt wird der Klick sofort (der Fingerabdruck enthält den Anspruch); solange die Sitzung läuft, steht die Karte auf allen Rechnern auf „aktuell“ mit dem Hinweis, wo sie läuft. Der versteckte Anmeldestart liest nur |
| `uzoptimierer` | UpdateZentrale-Optimierer: alle 8 Tage die Update-Zentralen selbst (Windows und Mac, jede Karte, auch Jarvis, OpenLauncher und die Zentrale) auf Fehler, Logikfehler und Flaschenhälse prüfen und verbessern | – | `Werkzeuge/updatezentrale-optimierer/optimierer.py status`: liest das Buch `daten/stand.json` auf origin/main; fällig, wenn die letzte Prüfung (auf irgendeinem Rechner) mindestens 8 Tage her ist. Die Karte zeigt letzte und nächste Prüfung | `optimierer.py starten` beansprucht den Lauf per Push ins Buch (nur ein Rechner gewinnt) und startet eine OpenLauncher-Sitzung (neuestes Opus aus models.json, minimal, Schnellmodus, Effort xhigh) mit dem Auftrag aus `auftrag-vorlage.md`: Läufe und Protokolle auswerten, Fehler und Flaschenhälse belegen, beheben (Windows und Mac gleichziehen), Bericht unter `berichte/`, Standard-Review (zwei Agenten, höchstens 20 Befunde), dann `melden --ergebnis erledigt`. Der versteckte Anmeldestart liest nur |
| `uzportierer` | macOS-UpdateZentrale-Portierer: neue, portierbare Funktionen der macOS-UpdaterZentrale in die Windows-UpdateZentrale übernehmen (Gegenstück am Mac: Windows-UpdateZentrale-Portierer, Richtung `windows-nach-mac`) | – | `Werkzeuge/updatezentrale-portierer/portierer.py status --richtung mac-nach-windows`: liest das Buch `daten/mac-nach-windows.json` und zählt Commits seit `bisCommit`, die nur `UpdaterZentrale-macOS/` ändern (nicht im Gleichschritt, ohne Markierung „Portierung von …“/„Gleichstand“); fällig, wenn es welche gibt und der neueste mindestens 60 Minuten alt ist | `portierer.py starten` beansprucht die Richtung per Push (Basis-Commit festgehalten, nicht während Optimierer oder Konsolidierer) und startet eine OpenLauncher-Sitzung (neuestes Opus, minimal, Schnellmodus, Effort high): einordnen, portieren mit Markierung „(Portierung von macOS)“, bauen, Standard-Review (zwei Agenten, höchstens 20 Befunde), dann `melden --bis <basis> --ergebnis erledigt`. Der versteckte Anmeldestart liest nur |

Weitere optionale Felder:

| Feld | Bedeutung |
|---|---|
| `wingetQuelle` | Nur `winget`: die Quelle des Pakets, Standard `winget`. Mit Quelle dauert eine Abfrage 1 s, ohne fragt winget zusätzlich den Store ab (45–95 s). Leer = alle Quellen. |
| `exePfadAlternativen` | Weitere Orte für dieselbe Programmdatei; der erste Pfad, den es auf diesem Rechner wirklich gibt, gewinnt. So läuft derselbe Katalog auf mehreren Rechnern (CLIs als npm-Shim statt nativem Installer). |
| `ausblendenWennFehlt` | Blendet die Karte aus, wenn auf diesem Rechner keiner der Pfadkandidaten existiert – für Programme, die nur auf einem Teil der Geräte benutzt werden. |
| `versionsArgumente` | Argumente, die die installierte Version ausgeben (z. B. `--version`) |
| `pruefArgumente` | Trockenlauf-Befehl; Zeilen mit `→` bzw. `->` gelten als geplante Updates |
| `npmPaket` | Vergleichsquelle für die neueste Version, wenn das Werkzeug auf npm liegt |
| `versionsUrl` | Vergleichsquelle als Klartext-Adresse, deren Antwort die neueste Version nennt (z. B. Kimi Code: `https://code.kimi.ai/kimi-code/latest`) |
| `storeProduktId` | Store-Produkt-ID für das stille Update über die msstore-Quelle |
| `appxAnwendungsId` | Anwendungs-ID im MSIX-Paket (fast immer `App`) |
| `startArgumente` | Argumente beim Start über die Schaltfläche „Starten" und in der geplanten Aufgabe |
| `zeitlimitMinuten` | Zeitlimit des Update-Laufs (Standard 20) |
| `dialogWartezeitSekunden` | Nur `reposkript`: wie lange auf den Ja/Nein-Klick gewartet wird |
| `hinweis` | Kursive Zeile auf der Karte |
| `cliRisiko` | Grund, warum dieses Update laufende CLI-Sitzungen (Claude Code, Codex, Terminalfenster) beenden kann. Die Karte zeigt ein Warndreieck ⚠ neben dem Namen (Grund im Tooltip), der Einzelknopf fragt nach, und die Updates laufen nur über den eigenen Knopf „⚠ CLI-kritische Updates installieren“, nie mit den unkritischen. |
| `pfeilZaehlen` | Dokumentiert, dass die Prüfausgabe ihre Updates als `alt → neu` auflistet |
| `wingetName` | Nur `winget`: Paket per Anzeigename statt per Kennung auswählen (`--name` statt `--id … --exact`), bei Prüfung **und** Update. Nötig für Programme, die nicht über winget installiert wurden: winget ordnet sie nur über den Namen zu (PowerShell als MSI meldet bei `--id` „kein installiertes Paket“). Die Tabellenzeile wird weiter über `wingetId` gefunden, ein loser Name greift also nie ein fremdes Paket. |
| `versionsDatei`, `versionsDateiMuster` | Nur `winget`: Datei, die die installierte Version genauer nennt als die winget-Tabelle, und das Muster (Gruppe 1), das sie liest. Ohne sie vergleicht die Zentrale die Tabelle streng: `2.56.1` gegen `2.56.1.2` ist ein echtes Update (Git für Windows .windows.2). Android Studio meldet in der Tabelle für jeden 2026.2.x-Stand nur `2026.2`; mit `product-info.json` (`AndroidStudio2026.2.1`) zählen die Zusatzstellen des Angebots (`2026.2.1.8`) als derselbe Stand, `2026.2.3.6` aber als Update. Derselbe Wert ist der Fingerabdruck, ein neuer Stand (2026.2.1 → 2026.2.3) ist damit nachweisbar. Nennt die Tabelle denselben Stand genauer (Android Studio trägt seit Dezember 2026 `2026.2.3.6` ein), gilt sie, damit auch Patches auffallen (seit 1.3.181). Ist die Datei eingetragen, aber nicht lesbar, steht die Karte auf „Unbekannt“ und installiert nichts (kein ewiges `install --force`). |
| `warteHinweis` | Was zu tun ist, wenn `warteAufProzesse` nach `warteMinuten` noch laufen (Git: offene Claude-Code- und Git-Bash-Fenster schließen). |
| `wingetUpdatePerInstall` | Nur `winget`: Update mit `winget install --id … --exact` statt `upgrade`. `upgrade` findet nicht zugeordnete Pakete auch mit `--name` nicht (PowerShell-MSI); das neuere MSI ersetzt die alte Fassung beim Installieren selbst. |
| `wingetInstallerTyp` | Nur `winget`: Installer-Typ des Updates festlegen (`wix` = MSI). Ohne ihn nimmt winget den bevorzugten Typ des Manifests – bei PowerShell das MSIX-Paket, das sich **neben** die MSI-Installation legt statt sie zu ersetzen. Bietet `winget list` eine Version ohne diesen Typ an (PowerShell 7.7.0 gibt es nur als MSIX), sucht die Prüfung per `winget show --version … --installer-type …` die neueste Version mit diesem Typ und zeigt diese als Angebot; ist das die installierte, steht die Karte auf „aktuell“. |
| `pruefExitCodes` | Nur `cli`: Exit-Codes der Prüfung, die eine gültige Antwort sind (Standard `[0]`). `rustup check` endet mit 100, sobald Updates anstehen. |
| `pruefAbschnitt` | Nur `cli`: erst Zeilen nach der ersten Zeile mit diesem Text zählen (sdkmanager: `Available Updates`). Fehlt der Abschnitt, ist nichts offen. |
| `pruefNachweis` | Nur `cli`: Text, den nur eine vollständige Prüfausgabe enthält (sdkmanager: `Available Packages`). Fehlt er und ist kein Update gelistet, ist der Stand unbekannt statt „aktuell“: Ohne Netz endet `sdkmanager --list` trotzdem mit Code 0. |
| `pfadWege` | Nur `cli`: Updateweg je installierter Kopie (`pfad`, dazu `npmPaket`, `updateExePfad`, `updateArgumente`). Kimi: nativ aktualisiert `kimi update`, die npm-Kopie `npm install -g`, mit dem Schutz der npm-Karten. |
| `pruefZeilenMuster` | Nur `cli`: regulärer Ausdruck für eine geplante Update-Zeile statt des Pfeils – für Werkzeuge mit Tabellenausgabe. |
| `uebernahmeText` | Text des Bandes „wird übernommen" statt des Standards „nach dem Neustart des Programms" (OpenCode-Sitzung). |
| `hauptversionNurPerKlick` | Veraltet, ohne Wirkung (seit 1.3.94): Hauptversionssprünge laufen mit den Sammelknöpfen mit. |
| `dauerSchaetzungSekunden` | Erwartete Update-Dauer, bis echte Messungen vorliegen (sonst ein Viertel von `zeitlimitMinuten`). |
| `zuletzt` | Immer das letzte Update eines Sammellaufs, nach allen Phasen (App Installer: ersetzt winget). |
| `parallel` | Darf im Sammellauf in der parallelen Bahn laufen. Nur für Selbst-Updater, die nichts mit einem anderen Eintrag teilen (Claude Code, Codex, Antigravity, rustup, OpenCode-Sitzung); bewusst kein Raten aus der Befehlszeile. |
| `nach` | Ids, die im selben Lauf vorher drankommen müssen (Android SDK und Gradle/Kotlin nach dem JDK, die npm-Werkzeuge nach Node.js). Steht die Voraussetzung im anderen Knopf noch offen, nennt die Rückfrage das. |
| `versionsMuster` / `versionsUrlMuster` | Regulärer Ausdruck, dessen Gruppe 1 die Version in der Versionsausgabe bzw. in der Antwort von `versionsUrl` ist (Gradle „9.7“ hat nur zwei Stellen, `gradle --version` nennt auch Kotlin). |
| `updateExePfad` | Nur `cli`: anderes Programm für den Update-Lauf als für die Versionsabfrage (npm-Pakete: Version über `firebase.cmd --version`, Update über `npm.cmd install -g …`). Läuft im eigenen Ordner, damit npm seine Module findet. |

Nicht über winget installierte Programme, deren Datei unter `exePfad` existiert, erscheinen nie mehr als
„Nicht installiert“: Findet winget sie nicht, steht dort „Unbekannt“ mit dem Hinweis auf `wingetName`.
Bei mehreren installierten Fassungen desselben Pakets (.NET SDK 10.0.2xx neben 10.0.4xx) zählt die
neueste. winget-Versionen wie `< 3.14.7` oder `> 17.14.41` werden als eine Angabe gelesen. Endet ein
winget-Update mit „Neustart nötig“ (Dateien in Benutzung, MSI 3010), gilt es als ausstehend, nicht als Fehler.

### Entwicklungswerkzeuge

Die Gruppen „Entwicklung: …“ halten die Programmierumgebung aktuell: .NET SDK, Node.js, JDK 21, Rust
(rustup), Go, Python, Visual Studio, Build Tools, VS Code, Android Studio, Android SDK (sdkmanager),
Git, GitHub CLI, CMake, Bun, WSL, Windows-Terminal sowie globale npm-Pakete (Firebase CLI, TypeScript,
tsx, Biome, npm, OpenCode CLI). Hauptversionssprünge (z. B. TypeScript 6 → 7, npm 11 → 12)
zeigt die Karte an, ausgelöst werden sie nur bewusst per Klick. Das Windows-Terminal-Update schließt
alle Terminalfenster samt laufender CLI-Sitzungen.

---

## Besonderheiten der eingetragenen Programme

* **Claude Desktop** – winget führt das Paket als `Anthropic.Claude` mit dem offiziellen
  Installer von `downloads.claude.ai`. Das Update läuft still und vollautomatisch. Der Installer
  **legt die neue Fassung aber nur bereit** und schaltet sie erst beim nächsten Start von Claude
  Desktop um. Bis dahin meldet jede Prüfung weiter die alte Version – früher sah das aus, als sei
  das Update gar nicht angekommen. Die Karte weist das jetzt als **Ausstehend** aus, bietet
  „Jetzt starten und übernehmen" an und bestätigt es später rückwirkend.
* **Codex Desktop** – das installierte Paket ist Store-signiert und im Microsoft Store als
  „ChatGPT" gelistet (Produkt-ID `9PLM9XGG6VKS`, Publisher-Seite openai.com/codex). Das Update
  läuft still über die Store-Quelle von winget; der Weg über die App war nur die sichtbare
  Variante desselben Mechanismus.
* **Paket-Apps und Administratorrechte** – Windows lässt MSIX-Pakete grundsätzlich nicht erhöht
  laufen; für sie gibt es keinen Kompatibilitätsschalter. Deshalb zeigen diese Karten statt des
  Schalters eine Erklärung. Das Update selbst braucht sehr wohl Adminrechte – die bringt die
  UpdateZentrale mit.
* **Codex Desktop vs. Codex CLI** – zwei getrennte Installationen: das MSIX-Paket und der
  Standalone-Build unter `~/.codex/packages`. Deshalb zwei Karten mit unterschiedlichen Wegen.
* **Claude Code CLI** – laufende Sessions werden nie beendet; das Update greift beim nächsten Start.
* **Stream Deck** – die Helferdienste werden beim Update mitbeendet, sonst hängt der Installer.
* **UpdateZentrale selbst** – nach „Ja“ baut `update-zentrale.ps1` in einen Zwischenordner und startet
  `werkzeuge/selbstupdate-helfer.ps1`. Kam das Update aus der App, übergibt sie ihre Prozessnummer (`-AppPid`): sie schreibt
  Protokoll und Verlauf fertig und beendet sich danach selbst (etwa eine Sekunde nach dem Build); der Helfer wartet nur auf
  das Ende genau dieses Prozesses (höchstens 60 s), kopiert die neue Fassung (`robocopy /R:5 /W:1`) und startet sie. Kam es
  von außen, schließt er die App nach einer Sekunde. Vor dem Kopieren sichert er die laufende Fassung; schlägt es fehl,
  kommt sie vollständig zurück und startet wieder, und die Karte zeigt den Grund sofort statt sieben Tage „Neustart nötig“ (1.3.184). Jeder Schritt steht in `%LOCALAPPDATA%\UpdateZentrale\logs\selbstupdate.log`. Wer die App vorher von Hand
  schließt, schadet nichts: der Helfer kopiert und startet trotzdem.
* **Gradle, Kotlin, uv** – ohne winget-Paket und ohne Selbst-Update. `werkzeuge/zip-werkzeug.ps1 -Werkzeug …` lädt die
  neueste Fassung beim Hersteller, entpackt sie nach `%LOCALAPPDATA%\Programs\<Werkzeug>\<Version>` und lässt die Junction
  `current` darauf zeigen; der Benutzer-PATH zeigt danach nur noch auf `current` (beim ersten Lauf umgestellt). Die vorige
  Fassung bleibt als Rückweg liegen. Liegt das Werkzeug woanders (`C:\Gradle`, `C:\Kotlin`, uv in `~\.local\bin`), erneuert das
  Skript genau diese Kopie (`pfadWege` mit `-Wurzel` bzw. `-Bin`); bis 1.3.185 fehlten diese drei Karten auf dem Power-PC ganz.
* **OpenCode CLI** – das Bauskript allein scheiterte, sobald der Windows-Fix nicht mehr auf die neue Version passte. Ein Update
  startet deshalb eine OpenLauncher-Sitzung mit dem Auftrag, die Version über `opencode-setup/build-install-windows-mousefix.ps1`
  zu bauen und den Fix bei Bedarf anzupassen. Eine zweite Sitzung für dieselbe Version startet frühestens nach drei Stunden.
* **TVO / CVO** – Updates ausschließlich nach dem Klick auf „Ja" in `rebuild-overlay.ps1`. `update.ps1` leitet dorthin weiter,
  `publish.ps1` und das Publish-Ziel im csproj bauen nur noch den allerersten Stand und verweigern jedes Update. Statuszeilen
  werden nur am Zeilenanfang gelesen, die letzte zählt.
* **OpenLauncher / TVO / CVO** – die App ruft ausschließlich die vorhandenen Skripte auf
  (`update-launcher.ps1`, `rebuild-overlay.ps1`), **nie mit `-Force`**, und beendet deren Prozesse
  niemals selbst. Jedes Skript zeigt sein eigenes Ja/Nein-Fenster; die Antwort (`started`,
  `already-current`, `cancelled`, `no-answer`, `failed`, `refused`) wird ausgelesen und im Klartext angezeigt. Seit 27.12.2026 bauen
  beide zuerst den Commit HEAD aus Git (`Werkzeuge/bau-aus-git`) und beenden das laufende Programm erst, wenn der Bau fertig ist;
  scheitert Bau, Einspielen oder Start, bleibt oder kommt die bisherige Fassung zurück. `quelle-commit.txt` neben der exe des
  OpenLaunchers sagt, woraus sie gebaut ist.

---

## Gleichstand mit der macOS-UpdaterZentrale

Neue Funktionen der Mac-Fassung (`UpdaterZentrale-macOS/`) holt die Karte „macOS-UpdateZentrale-Portierer“ herüber; jeder
Portier-Commit trägt „(Portierung von macOS)“.

**Erstabgleich bis 2ffa4d25b (12.12.2026, 1.3.131–1.3.137)**, geprüft: alle Mac-Commits 1.0.50–1.0.81 ohne Windows-Gegenstück.

| macOS | Windows |
|---|---|
| 1.0.51 Eben gestarteter früherer Lauf hält die Update-Sperre → „Update läuft noch: …“, keine Claude-Übergabe | ✅ 1.3.131 `CliAktualisierer` |
| 1.0.51 Download-Frist zählt nur, wenn das Werkzeug selbst aufgab; scheitert danach auch der Ersatzdownload, bleibt es bei „Download zu langsam: …“; Text ohne feste Minutenzahl | ✅ 1.3.131 |
| 1.0.51 Protokollauszug: „=====“-Zeile vor einem Laufkopf weder doppelt noch beim vorigen Programm; Zeitstempel mit festen Ziffern | ✅ 1.3.132 `ClaudeUebergabe.ZeilenDesProgramms`, `Protokollierung` |
| 1.0.51 Abgewiesenes Update ohne Aufruf schreibt `kette.urteil` und zeigt die Begründung auf der Karte | ✅ 1.3.133 für `WingetNichtInstalliert` und `PerInstallOhneAngebot` |
| 1.0.54/1.0.55 CLI-kritisch vorsichtig gefasst, auch auf den Karten | ✅ 1.3.134 `CliKritischGrund`, 1.3.137 Fortsetzung nach dem Selbst-Update fragt nicht erneut |
| 1.0.79 OpenCode-Karte installiert über ihre Fix-Build-Sitzung | ✅ 1.3.135 `Installation.WegFuer` |
| 1.0.79 Anmeldestart ohne Drosselung (LaunchAgent ohne `ProcessType Background`) | ✅ 1.3.136 sinngemäß: geplante Aufgabe mit Priorität 4 statt 7, wird einmal neu angelegt |
| 1.0.80 Hinweis zur Anmeldeprüfung berichtigt | ✅ 1.3.136 Tooltip „Beim Windows-Start prüfen“ |
| 1.0.50 Ersatzdownload auch bei abgelaufener Download-Frist; 1.0.51 Autostash nur `OpenLauncher/models.json` samt Stash-Drop, Zeilenkopf per Regex | schon vorhanden (1.3.51, 1.3.80, 1.3.125) |
| 1.0.52/1.0.53 Prüffehler automatisch an Claude Code | schon vorhanden (1.3.88/1.3.89) |
| 1.0.79 Zielordner und npm-Ordner bei der Installation, Warten aufs Netz; 1.0.80 Installation abbrechbar | schon vorhanden (`ManifestInstallierenAsync`, Arbeitsordner npm, Aufgabe 45 s verzögert, 1.3.108) |
| 1.0.79/1.0.81 Fensterbitte während des versteckten Starts geht nicht verloren, auch wenn die versteckte Instanz gerade endet | ✅ 1.3.142: Das Ereignis „Zeigen“ entsteht direkt nach der Einzelstart-Sperre statt nach dem Fensteraufbau. Ein zweiter Start wartet auf die Bestätigung „Gezeigt“; kommt sie nicht (die Anmeldeprüfung endet gerade), wartet er bis 3 s auf die Sperre und startet selbst normal |
| 1.0.64/1.0.65 brew-Casks mit `auto_updates` per `reinstall`, Downgrade-Schutz | nicht portierbar: Homebrew-Eigenheit („no newer app version was detected“), winget kennt sie nicht |
| 1.0.81 Startzeit der versteckten Instanz vom System | nicht nötig: Windows nutzt ein bleibendes Ereignis statt einer Datei mit Zeitvergleich |

**Zweiter Lauf bis 692a9dc40 (14.12.2026, 1.3.142–1.3.143).**

**Jarvis-Fernsteuerung, App-Teil portiert** (Mac 1.0.54/1.0.55, 1.0.69/1.0.70: Startkarte „Mac-Update-Zentrale“ in Jarvis
prüft aus der Ferne, installiert unkritische, kritische oder ein einzelnes Update, meldet gescheiterte zum erneuten
Versuch). 1.3.143 bringt `Services/Fernsteuerung.cs` mit demselben Dateivertrag wie am Mac: Aufträge als
`%LOCALAPPDATA%\UpdateZentrale\fern\auftraege\<kennung>.json` (`pruefen`, `unkritisch`, `kritisch`, `einzeln` mit `id`), Stand in
`fern\stand.json` (Lebenszeichen alle 5 s, `pid`), Vorgang samt erledigten Kennungen in `fern\vorgang.json` (übersteht das
Selbst-Update). Dazu im `HauptViewModel` `FernPlan`, `FernEinzelPlan`, `EinzelMoeglich`, `LetzterFehlschlag`, `LaufArt`,
`PruefungEnde`, `ErstePruefungFertig`; `Dialoge` meldet offene Fenster („Fenster am PC offen“). Sie startet mit dem ersten
sichtbaren Fenster, nie aus der versteckten Anmeldeprüfung. Texte sagen „am PC“ statt „am Mac“.

**Dritter Lauf bis 337e558bc (18.12.2026, 1.3.162).**

| macOS | Windows |
|---|---|
| 1.0.100/1.0.101 Jarvis-Reiter „Manuelle Updates“: Auftrag `manuell` mit `id` und `bestaetigt` startet ein Werkzeug auch ohne offenes Update; `stand.json` meldet unter `werkzeuge` jede Karte mit `hindernis` und `zuletzt` | ✅ 1.3.162 App-Teil: `Fernsteuerung` (`manuell`, `werkzeuge`, „unklar“ nach Neustart der App), `HauptViewModel.FernManuellPlan`/`ManuellErgebnis`, `ProgrammViewModel.ManuellHindernis`. Eigene Werkzeuge laufen wie „Manuell starten“, alle anderen nur, was wirklich neu ist; CLI-kritisch ohne `bestaetigt` wird abgewiesen |
| 1.0.101 Manueller Start ohne offenes Update, abgelehnt oder nichts zu tun: Karte bleibt beim Befund der Vorprüfung | ✅ 1.3.162 im Update-Kern der Karte, gilt auch für den Knopf „Manuell starten“ |
| 1.0.101 Homebrew-Katalog vor dem Einzellauf auffrischen (`brew update`) | nicht nötig: winget frischt seine Quelle selbst auf, und die gemeinsame `winget list` der Gesamtprüfung gilt höchstens 90 s (`SammelGueltig`), danach fragt der Einzellauf winget neu; scheitert das Auffrischen, gilt nichts als „aktuell“ (seit 1.3.181) |
| 1.0.69/1.0.70, 1.0.54/1.0.55, 1.0.52/1.0.53, 1.0.64/1.0.65, 1.0.79–1.0.81 | schon in den Läufen davor abgehakt (siehe oben) |

**Offen** bleibt die Strecke von Jarvis bis zum Ordner, sie liegt außerhalb der UpdateZentrale:
1. Relay (`Jarvis/server/relay/relay.py`, `UpdateZentraleStand`): kennt nur einen Stand und gibt Aufträge nur über den
   Mac-Brückenkanal aus; bräuchte je Rechner (Power-PC, HP) einen eigenen Stand und Auftragsweg, Deploy auf dem Server.
2. Jarvis-App: eine Karte je Windows-Rechner (Gegenstück zu `MacUpdateStartKarte.kt`).
3. PC-Brücke (`Jarvis/werkzeuge/pc-bruecke/jarvis_pc_bruecke.py`): Windows-Zweig für `uz_befehl`/`uz_faden`
   (Ordner `%LOCALAPPDATA%`-Gegenstück zu `~/Library/Application Support/UpdaterZentrale/fern`, App bei Bedarf starten).
   Die Windows-Brücke (`jarvis-pc-bruecke.ps1`) hat bisher keinen Befehlskanal wie `/pc/mac-befehl`.

## Dateien

| Datei | Zweck |
|---|---|
| `programs.json` | Der Katalog. Hier werden Programme hinzugefügt. |
| `Models/` | Katalog-Eintrag und Prüfergebnis |
| `Services/` | Pfade, Prozesse, Registry, Aufgabenplanung, Rechte, Terminal, Kommandozeile, Einstellungen, Darstellung, Konverter |
| `Providers/` | Je eine Implementierung pro Update-Art |
| `ViewModels/` | Karten- und Fensterlogik |
| `HauptFenster.xaml` | Oberfläche |
| `Theme.xaml` | Formen und Typografie (ohne Farben) |
| `Themes/Dunkel.xaml`, `Themes/Hell.xaml` | Die beiden Farbsätze; gleiche Schlüssel, zur Laufzeit tauschbar |
| `create_shortcut.ps1` | Verknüpfung auf dem Desktop und im Startmenü |
| `make_icon.ps1` | Erzeugt `app.ico` |

Benutzereinstellungen (Administrator-Schalter, Hell/Dunkel, gesicherte Autostart-Einträge) liegen
außerhalb des Repos in `%LOCALAPPDATA%\UpdateZentrale\settings.json`, damit `programs.json`
sauber bleibt.

## Bauen

```powershell
cd ~\proggs\UpdateZentrale
dotnet build -c Release
pwsh -File .\create_shortcut.ps1
```

Läuft die UpdateZentrale, sperrt sie `bin\Release\…\UpdateZentrale.exe` (MSB3021). Ein Probebau geht dann nur in einen eigenen Ordner, etwa `dotnet build -c Release -o $env:TEMP\uz-build-check`. Die neue Fassung kommt nur über `update-zentrale.ps1` auf den Rechner.

## Prüfbau und Tests neben parallelen Sitzungen

- Baut die Arbeitskopie wegen fremder halbfertiger Änderungen nicht: `git worktree add --detach <scratchpad>/wt origin/main`, nur die eigenen Dateien hineinkopieren, dort bauen. Die volle Testsuite braucht über 60 s, deshalb `dotnet test --filter` auf die betroffenen Klassen.
- Seit 27.12.2026 (1.3.184) ist die volle Suite grün; ein roter Test ist ein echter Befund. Der lange rote Stempel-Test hatte einen Fehler angezeigt, der das Vorspulen blockierte. Ausnahme: aus Git Bash gestartet scheitert `Nur_Quellcode_Commits_zaehlen` (`cannot find 'sh' in PATH`), deshalb aus PowerShell starten.
- Schnell: einmal `dotnet build UpdateZentrale/Tests`, dann die Klassen in mehreren gleichzeitigen `dotnet test --no-build --filter …`. Immer Debug: `-c Release` scheitert, weil die laufende App `bin\Release` sperrt. Die Tests schreiben nur in einen Temp-Ordner, nie in `%LOCALAPPDATA%\UpdateZentrale`.
- `dotnet test` nie mit `-o` in einen Ordner außerhalb des Repos: Drei Tests (PowerShell_Name, Versionsdatei, Warten_auf_den_Windows_Installer) scheiterten so am 24.12.2026 und waren ohne `-o` grün. Das Testprojekt hat ein eigenes `bin`, die laufende App stört nicht.
