# Unreal-Agentenmanager für Windows

Dieser Ordner ist die gemeinsame Quelle. Die normalen Python-Module bilden den Kern. In `module/W` und `module/Z` stehen die optionalen Werkzeuge für den Werkzeugordner und den Zwischenspeicher. Eine Endung `.in` bezeichnet eine Vorlage. Nur `paket.py` ersetzt deren Platzhalter. So funktionieren auch die Skripte, die der Editor ohne das normale Python-Modulverzeichnis ausführt. Eine erzeugte Projektkopie ist ein veröffentlichter Stand. Änderungen gehören zurück in die Quelle.

## Ein Projekt vorbereiten

1. Python ab 3.12 unter Windows, PowerShell und Git Bash verwenden. `python -B einrichten.py Beispiel D:/Projekte/Beispiel` zeigt die geplanten Dateien eines neuen Kernprojekts. Das optionale `--los` legt fehlende Dateien an. Es startet keine Wächter. Die Projektdatei und die Ordner für Assets bleiben Aufgabe des Projekts.
2. Für eigene Profile eine Kopie von `einstellungen_vorlage.json` außerhalb des Quellordners als `einstellungen.json` speichern. Die neutralen Vorgaben aktivieren keine Partneraufträge und keine Zusatzmodule. `partner.ohne_rueckfragen` erlaubt bei ausdrücklich gesetztem `true` ausschließlich Astra und Neon erweiterten Zugriff (niemals Kimi). Projektprofile nur aus vertrauenswürdiger Quelle verwenden.
3. `python -B paket.py PFAD/einstellungen.json` prüft den Aufbau und kompiliert alle erzeugten Python-Quellen im Speicher. Mit `--ausgabe PFAD/neu` entsteht ein neuer Ausgabeordner. Die beiden Unterordner `W` und `Z` entsprechen `Werkzeug` und `Zwischenspeicher`.
4. Zum Abgleich mit einem vorhandenen Projekt dient `python -B umstieg.py --ordner PFAD`. Ohne `--los` werden keine Zieldateien geändert. `--zurueck` zeigt den Rückweg, `--zurueck --los` führt ihn durch.
5. Die Betriebsprogramme ausschließlich über den jeweiligen Projektordner verwenden. Pro Projekt ist genau eine lokale Konfiguration maßgeblich.

## Freie Helfer (OpenCode, kostenlos, in jedem Projekt)

Vier kostenlose Modelle arbeiten in einer Sandbox rund um die Uhr mit. Einrichten, Stärken und Grenzen: `freie_helfer/README.md`.

## Lehrenwächter (in jedem Projekt)

`lehrenwacht.py` läuft in jeder Startprüfung mit. Er liest den Fahrplan und meldet „LEHRE FEHLT“, wenn ein im Spiel geprüfter, gemessener oder verworfener Punkt nach 30 Minuten noch nicht in `Protokolle/LEHREN.md` steht, wenn die dort genannte Datei oder der Abschnitt fehlt oder wenn Lehren noch nicht hochgeladen sind. Ziel: Kein Fehler wird im nächsten Spiel ein zweites Mal gesucht. Für Projekte mit anderem Fahrplan `lehren.json` neben das Skript legen (Felder stehen im Kopf der Datei).

## Partner-KI Kimi (Kimi Code CLI, optional)

Kimi (`@moonshot-ai/kimi-code`, Standardmodell `kimi-code/k3.2-flash`, Denkstufe `high` über `KIMI_MODEL_THINKING_EFFORT`) ist als vierter Helfer fest integriert. **Ohne Kimi auf dem Rechner oder ohne `"kimi"` in `kontingent.quellen` läuft alles exakt wie bisher.**

- **Kein Projektschreibrecht:** `schreibrecht.py` lehnt `kimi` immer mit Rückgabe `2` ab. `partner.py` startet Kimi mit `--agent-file vorlagen/kimi_agent.md` (bei neuer Sitzung; erlaubt nur Lese-/Recherchewerkzeuge), sperrt zusätzlich bei jedem Lauf `KIMI_CODE_TOOLS_DISABLED=Bash,Write,Edit,TowerExec,Agent,AgentSwarm,CronCreate,CronDelete,CreateGoal,UpdateGoal,SetGoalBudget`, vergleicht SHA-256-Prüfsummen von `Source`, `Config` und `Werkzeug` vor und nach jedem Lauf (`KIMI SCHREIBVERSTOSS`) und prüft im `stream-json`-Log alle Werkzeugaufrufe auf Lesen außerhalb übergebener Ordner (`KIMI LESEN AUSSERHALB`).
- **Aufruf-Falle:** `-p` darf bei Kimi Code CLI 2.11.1 **niemals** mit `--auto`, `--yolo` oder `--plan` kombiniert werden (Exit 1). Die Fehlermeldung `Model "…" is not configured in config.toml` bedeutet, dass Kimi nicht angemeldet ist (`kimi login`).
- **Freigabeliste (`partner.kimi.aufgabenarten`):** Vorgabe sind die drei in blinden Proben bestandenen Arten `codepruefung`, `datenrechnung`, `recherche`; ohne Eintrag gilt `[]` (nichts). Kimi startet nur Aufträge, deren erste nicht-leere Zeile `ART: <aufgabenart>` in dieser Liste steht; alles andere bleibt liegen und meldet `PARTNER GESPERRT`. Automatisches Nachfüllen (`partner_schlange.py fuellen kimi`) ist gesperrt. Vorschlag nach bestandenen Proben: `["codepruefung", "datenrechnung", "recherche"]`.
- **Abnahme & automatische Sperre:** Jedes Kimi-Ergebnis trägt den Stand **ungeprüft**, bis die Leitung es über `partner_schlange.py abnahme ok <art>` abnimmt. Nach **zwei nicht bestandenen Abnahmen** (`abnahme durchgefallen <art>`) wird die Aufgabenart automatisch von der Freigabeliste genommen (`KIMI ART GESPERRT`).
- **Datenschutz:** Solange `partner.kimi.training_abgeschaltet` auf `false` steht, sperrt `partner.py` MetaHuman- und Personenbilder vor und nach dem Lauf (`KIMI DATENSCHUTZ`).
- **Kontingentwächter (5 Stunden + Monat):** Standardweg ist der Eintrag durch die Regelprüfung (`python -X utf8 kontingentwacht.py kimi <Monat%> "<Monat-Reset>" <5h%> "<5h-Reset>"`) mit echten Rücksetzzeiten (nie geraten). Alarme: `zu schnell`, `GRENZE`, `5-Stunden-Fenster voll`, `nicht lesbar`, `nicht angemeldet`. **`zu langsam` steht bei Kimi nur als Hinweis im Stand, löst nie einen Alarm aus und führt nie zu mehr oder anderer Arbeit.**
- **CLI-Abruf (abgeschaltet bis zur Freigabe):** Der direkte Abruf über die CLI-Sitzung ist über `kontingent.kimi_cli_abruf_freigegeben = false` abgeschaltet. Erst nach ausdrücklicher Freigabe durch die Leitung würde `kontingentwacht.py` die Datei `<KIMI_CODE_HOME oder ~/.kimi-code>/credentials/*.json` (Feld `access_token`) ausschließlich im Arbeitsspeicher lesen und `GET <kontingent.kimi_base_url>/usages` (Standard `https://api.kimi.ai/coding/v1/usages`) abfragen. Zugangsdaten werden niemals ausgegeben, protokolliert oder kopiert.

## Vertrag der Zusatzmodule

Die bisherige Ordnerstruktur der Zusatzmodule unter der Projektwurzel umfasst `Werkzeug`, `Zwischenspeicher`, `Protokolle` und `Projekt`. Für Projekte mit einer anderen Struktur lässt sich der Kern separat betreiben.

- `fenster`, `notizen`, `partner`, `editor`, `fahrten`, `aufnahme`, `fotos` verhalten sich unverändert wie im Hauptvertrag beschrieben.
- Nur die Inhalte dieses Quellordners sind für eine Veröffentlichung vorgesehen. Lokale Einstellungen, registrierte Sitzungen, Sicherungen, Originale, Berichte, Messdaten und erzeugte Projektkopien gehören außerhalb des öffentlichen Repositorys.
