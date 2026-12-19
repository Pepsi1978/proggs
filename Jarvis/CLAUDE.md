# Jarvis – Regeln für dieses Projekt

## Neue Einstellungen immer auch für Jarvis selbst
Jeder neue Schalter, jede Auswahl oder Zahl in den Einstellungen (`data/Einstellungen.kt`, `data/settings/SecureSettings.kt`)
kommt im selben Commit zusätzlich in den `EinstellungsKatalog` (`faehigkeit/EinstellungenFaehigkeit.kt`):
Kennung, Bereich (wie der Reiter/Bereich in der App), verständlicher Titel, ein Satz Beschreibung und dieselben
Folgeaktionen wie in der Oberfläche (Dienst abgleichen, Zeitplan neu stellen, Weckwort neu laden …).
Nur so kann Frank sie per Sprache abfragen („Was hast du beim Vorlesen für Einstellungen?“) und umstellen.
Nicht hinein gehören Zugangsschlüssel, Passwörter und Server-Adressen.

## Alles per Sprache bedienbar (Pflicht für jede neue Funktion)
Franks Grundsatz (19.12.2026): Alles, was Frank in der Jarvis-App per Finger tun kann, kann er auch per freier Sprache auslösen und ändern, über Jarvis selbst wie über Claude und ChatGPT (Plugin).
Deshalb bekommt jede neue oder geänderte Funktion, jedes neue Tool, jeder neue Knopf, Schalter, Dialog, Reiter oder Bildschirm im selben Commit ihren Sprachweg:
- Daten und Aktionen: ein Werkzeug in der passenden `faehigkeit/*Faehigkeit.kt` (neue App = neue Fähigkeit in `Register.alle`), sonst eine Aktion in `faehigkeit/AppBedienungFaehigkeit.kt`
  (Ansichten `jarvis_ansicht`, Gespräche `jarvis_gespraeche`, Reihenfolgen `jarvis_reihenfolge`, Pflege `jarvis_wartung`, Gerätehandgriffe `geraete_aktion`, Atemübungen `atemuebung`).
- Einstellungen: in den `EinstellungsKatalog` (Regel oben). Neuer Bildschirm oder Einstellungsbereich: Ziel bzw. Bereich in `jarvis_ansicht` ergänzen.
- Werkzeug-Beschreibung mit zwei, drei frei gesprochenen Beispielsätzen („Mach die Einkaufsliste grün“ → aktion farbe), damit Frank ohne Befehlsformeln spricht.
- Das Werkzeug ruft dieselbe Daten- oder ViewModel-Funktion wie der Knopf (keine zweite Logik); ViewModel-Zustand auf dem Hauptfaden über `AppViewModel.hole(context)`.
Bewusst ohne Sprachweg bleiben nur: Systemdialoge (Datei-, Foto-, Ordnerwahl, Berechtigungen, Teilen, Zwischenablage), Anmeldungen im Browser, Zugangsschlüssel und Passwörter,
Bereitschaft und App-Sperre ausschalten, die Symbiose-Liste, Helfer freigeben oder endgültig löschen, Diktat- und Eingabehilfen. Eine neue Ausnahme nur mit Begründung hier eintragen.

## Löschen per Sprache nur nach ausdrücklichem Ja (Pflicht, gilt automatisch für alle künftigen Werkzeuge)
Franks Regel (19.12.2026, Schutz vor Hörfehlern): Jede per Sprache ausgelöste Löschaktion (Einträge, Dateien, Ablageordner, Reiter, Entscheidungen, Sätze, Gespräche, Profile …),
über Jarvis, Claude oder ChatGPT, fragt vorher kurz nach und löscht erst nach Franks ausdrücklichem Ja. Alles andere läuft per Sprache direkt, ohne Rückfrage.
Technik: `faehigkeit/LoeschSchutz.kt`, eingebaut an beiden Stellen, an denen Modelle Werkzeuge aufrufen (`JarvisAgent.fuehreAus`, `McpServer.rufe`). Der erste löschende Aufruf führt nie aus,
sondern liefert „RÜCKFRAGE NÖTIG“ (mit dem, was verloren ginge). In Jarvis' eigenem Gespräch bestätigt Franks nächste Nachricht („ja“, „lösch es“) den erneuten Aufruf mit denselben Angaben,
ein „nein“ oder Unklares verwirft ihn. Über das Plugin braucht der zweite Aufruf den Code (`loeschen_bestaetigt`); kommt er schneller als eine echte Antwort, verfällt er. Ein Retry mit
verbrauchtem Code löscht nie doppelt. Ändert sich bis zum Ja, was verloren ginge, fragt Jarvis neu. Hintergrund-Agenten löschen nie. Das Feld kommt zentral ins Schema (`Werkzeug.schema`).
Dieselbe Rückfrage nutzen Aktionen, die die App nur nach einem Ja ausführt (kritische Mac-Updates, CLI aufräumen, Abmelden): über `loeschPruefung`.
Noch nicht abgedeckt: Werkzeuge, die JarvisMac und JarvisWindows selbst ausführen (Ablage, Prompts, Erinnerungen über ihren `AblageAbgleich`), laufen nicht über das Handy.
Als Löschen erkennt der Schutz von selbst: Werkzeugnamen mit `loeschen`, `vergessen`, `entfernen`, `verdichten`, Felder dieses Namens mit echtem Wert (`"loeschen": "ja"`, `"leeren": "satz"`)
und Auswahlwerte im Schema mit `loeschen`, `entfernen`, `leeren`, `verwerfen`, `vergessen` (`aktion: "loeschen"`, `"ausloesung_entfernen"`). Neue Löschaktionen deshalb immer so benennen;
passt das nicht (Löschen unter anderem Namen), setzt das Werkzeug `loeschPruefung`. Was verloren ginge, nennt optional `loeschVorschau`. Eigene Rückfragen eines Werkzeugs entfallen nach dem
zentralen Ja (`LoeschSchutz.bestaetigt(a)`, `bestaetigt` wird gesetzt). Die Fingerbedienung (auch manuelles Löschen) ruft die Daten direkt auf und bleibt unberührt.

## Live-Gedächtnis knapp halten
Regel für alles, was in `jarvis_kontext`, die Plugin-Anleitung, eine Merkdatei oder einen Lernlauf fließt: so knapp wie möglich, so vollständig wie nötig,
damit ein fremdes Modell es ohne Vorwissen richtig versteht. Der Wortlaut steht einmal in `Merkdatei.KNAPP` (`faehigkeit/RegelnFaehigkeit.kt`);
jeder Prompt, der Gedächtnistext schreibt, setzt genau diese Konstante ein, nie eine eigene Formulierung. Neue Bereiche im Live-Gedächtnis:
Überschrift höchstens 120 Zeichen, Inhalt ohne Doppelungen (was ein Werkzeug oder anderer Bereich schon liefert, nur verweisen), Kurzkontext gedeckelt.
Herkunft und Anlass von Einträgen stehen nur in `jarvis_gemerktes_lesen`, nicht im Kontext. Bestehende Einträge verdichtet `jarvis_gemerktes_verdichten`.

## Live-Gedächtnis gezielt laden
Jarvis' eigener Chat und das Sprachgespräch laden je Frage nur passende Bereiche (`gedaechtnis/KontextWahl.kt`): Immer-Kern, Stichworte, Gelerntes, sonst Standard-Satz; der Rest steht als Verzeichnis im Kontext und kommt per `gedaechtnis_laden` nach. „Gesamtes Live-Gedächtnis“ lädt alles. Agenten und der MCP-Weg (`jarvis_kontext`) bleiben unverändert.
Neuer Bereich im `Bereich`-Enum: im selben Commit einen Zweig in `KontextWahl.profil` (Rolle IMMER/STANDARD/WAHL, Stichworte, Begleiter); der Compiler verlangt ihn. Gelerntes liegt in `files/kontextwahl.json`.

## Tätigkeitsanzeige für neue Werkzeuge und Apps
Was Jarvis gerade tut, steht im Chat, in der Sprachblase und bei Agenten als kurzer Satz aus `agent/Taetigkeit.kt`.
Neue Werkzeuge und Apps erscheinen dort von selbst (nach App und Art: „schaut in …“, „arbeitet in …“, „löscht etwas in …“).
Passt das nicht gut, bekommt das neue Werkzeug im selben Commit `taetigkeit = "…"` (ohne Subjekt, für Menschen lesbar,
kein Werkzeugname: „stellt einen Wecker“). Nur echte Tätigkeiten, keine erfundenen Zwischenschritte.

## Installation aufs Handy nur über das Skript
Jarvis nie mit nacktem `adb install` installieren, sondern über `Werkzeuge/jarvis-install/jarvis-install.sh <apk>` (Windows: `.ps1`).
Es fragt per Overlay nach dem Zeitpunkt (`ui/InstallFrageDienst.kt`), damit eine laufende Aufnahme nicht abbricht; ohne Antwort installiert es nach 30 Sekunden.
Technischer Schutz: Das Manifest verlangt den Pflicht-Teil `freigabe` (`requiredSplitTypes`). Gradle legt ihn signiert als `assets/freigabe-teil.apk` in die APK; nur jarvis-install und UpdateStation holen ihn heraus und installieren ihn mit. Nacktes `adb install` und `installDebug` scheitern daher mit `INSTALL_FAILED_MISSING_SPLIT`. UpdateStation ist die Rückfallebene für den Notfall: Es installiert den Teil mit, stellt aber bewusst keine Frage.
Der Drive-Upload ist für Jarvis derzeit ausgesetzt (`driveUploadAusgesetzt` im Skill `apk-update`): Die Rückfallebene zeigt dann nur noch Cloud- und Server-Bauten; `APK_UPDATE_STATUS=ausgesetzt` ist kein Fehler.

## Live-Modus
Der Live-Knopf (orange Blase unten rechts) startet dieselbe Gesprächsschleife wie „Hey Jarvis“ in der geöffneten App
(`AppViewModel.weckwortStart(perKnopf = true)`): zuhören, antworten, vorlesen, wieder zuhören. Es gibt keine zweite
Gesprächsvariante mehr; das frühere Echtzeit-Live-Gespräch (OpenAI/Gemini, Paket `live/`) ist entfernt (1.8.633).

## Sprachkette messen, ohne zu sprechen
`adb shell am broadcast -a de.frank.jarvis.SPRACH_MESSLAUF -p de.frank.jarvis --es frage "…"` startet die Kette wie nach dem Weckwort mit Text statt Mitschrift (nur Shell und System dürfen das). Der Lauf beginnt ein neues Gespräch und spricht laut, also vorher fragen; ist Jarvis vorn oder läuft schon ein Sprachgespräch, lehnt er ab. Ergebnis im Logbuch: „Kette Mikrofon“, „Kette Weckwort“, „Blase“.

## Mac gleichwertig zum Windows-PC
Jede neue Funktion der PC-Brücke (`werkzeuge/pc-bruecke/jarvis-pc-bruecke.ps1`), des Vorwärmens (`Werkzeuge/vorwaermen`) oder von JarvisWindows bekommt im selben Auftrag ihr Mac-Gegenstück (`jarvis_pc_bruecke.py`, LaunchAgent per `einrichten.sh`, JarvisMac), damit der Mac den Windows-PC jederzeit voll ersetzt. Gemeinsame Python-Skripte bleiben plattformneutral (`jarvis_victron.py`, `vorwaermen.py`). Prüfung des Mac-Dauerbetriebs: `zsh Werkzeuge/mac-dauerbetrieb/einrichten.sh pruefen`.
