# Verteilregel nach Stärken

**Stand: 29.12.2026.** Grundlage: eigene Erfahrung aus rund 95 Partneraufträgen (Astra, Neon), fünf blinde benotete Proben mit Kimi K3.2 Flash (`high`, 29.12.2026, 13:35 Uhr) und öffentliche Vergleichstests. Eigene Erfahrung zählt mehr. Liegt im Projekt eine neuere Auswertung (`Recherche/partner-staerken.md`, `Recherche/partner-bilanz.md`), gilt sie; nur Übertragbares hierher nachziehen.

| Aufgabe | Zuerst | Prüft gegen | Grundlage |
|---|---|---|---|
| Fehlerursache aus Film und Quelltext | Astra | Neon, dann Claude | eigen: Astra fand sie meist in einer Runde |
| C++ für Unreal, ganze Pakete mit Einbauskript und Rückweg | Astra | Claude | eigen: fast einbaufertig (**Kimi gesperrt**) |
| Shader und Materialien | Astra, **nur mit Bildern aus dem Spiel** | Neon (Bildkritik) | eigen: ohne Bilder bis zu fünf Runden (**Kimi gesperrt**) |
| Leistung messen und verbessern | Claude leitet, Astra misst | Neon (Bild vorher/nachher) | eigen: saubere Messung, Scheingewinne am Bild abfangen |
| 3D-Modelle und Kleidung per Blender-Skript | Astra (Kimi: Probe offen) | Neon am Spielbild | öffentliche Tests; Kimi nur als unverbindlicher Entwurf nach bestandener Probe |
| Figuren, Haare, Animation | Astra mit Spielbildern | Neon | eigen: vier Runden, dann hervorragend (**Kimi gesperrt**: MetaHuman-Datenschutz!) |
| Bildkritik gegen die Wirklichkeit, Realitätsagenten | Neon | Claude nimmt ab | eigen: Neon stark; Kimi-Probe gemischt (4 echte Mängel, aber 2 klare Fehlalarme, einer mit 98 % Sicherheit — **nicht freigegeben**) |
| Filme und Ton | nach Vorgabe des Besitzers Astra (Einzelbilder, Ton als Anhang) | Neon, wenn Astras Kontingent leer ist | Neon kann Filme laut Anleitung ganz ansehen |
| YouTube | Neon | Claude | Ansehen in der Befehlszeile gelang nicht; `read_file` mit Adresse noch zu erproben |
| **Recherche mit Quellen** | Neon oder **Kimi** (`ART: recherche`) | Claude (Stichprobe der Quellen) | eigen: Neon sehr gut; **Kimi-Probe sehr gut (6/6 mit Quelle, ehrlich gekennzeichnet, ~2 min)** |
| **Codeprüfung (Lesen, Fehlerjagd, Zweitblick)** | **Kimi** (`ART: codepruefung`) oder Neon | Astra (Tiefe), Claude | **Kimi-Probe sehr gut (5/6 bekannte Fehler, 1 neuer möglicher, kein klarer Fehlalarm)**; 1M Kontext |
| **Datenrechnung & CSV-/Log-Auswertung** | **Kimi** (`ART: datenrechnung`) oder Astra | per Skript nachrechnen, Claude | **Kimi-Probe sehr gut (alles richtig + echte Auffälligkeiten gefunden)** |
| Wächter und Hilfsprogramme in Python und Bash | Astra (Kimi: Probe offen, nur als Entwurf) | Neon, Claude | eigen: Astra sehr zuverlässig |
| Bedienoberflächen, HTML, Logos, SVG, Spielentwurf, Listen, Vollständigkeitsprüfung | Neon (Listen/Inventare: Kimi-Probe lohnt) | Astra / Claude | eigen: Neon hervorragend |
| Unreal bedienen, Karte ändern, Bau, Einbau, Prüffahrt, Entscheidung | Claude | – | Leitung |
| Aufgaben mit Werkzeugen dieser Sitzung (MCP, Browser) | eigener Helfer (Opus high) | – | Partner haben sie nicht |

## Kimi K3.2 Flash – Ergebnisse der 5 blinden Proben (29.12.2026, 13:35 Uhr, Denkstufe `high`, je 85–147 s)

Gesamtverbrauch aller 7 Testläufe: **~6 % des 5-Stunden-Fensters, 0,33 % des Monats**.

- **Freigegeben (`partner.kimi.aufgabenarten` nach Probe):**
  1. `codepruefung` — **sehr gut** (5 von 6 bekannten Fehlern erkannt, 1 neuer möglicher Fund, kein klarer Fehlalarm).
  2. `datenrechnung` — **sehr gut** (alle Werte korrekt, zusätzlich echte Auffälligkeiten im Datensatz gefunden).
  3. `recherche` — **sehr gut** (6 von 6 Punkten mit Quelle, sauber als gelesen/geprüft gekennzeichnet).
- **Nicht freigegeben (vorerst gesperrt):**
  - `bildkritik` — **gemischt** (4 echte Mängel, aber 2 klare Fehlalarme, davon einer mit 98 % selbst zugeschriebener Sicherheit → zu hohe Fehlalarmgefahr; zusätzlich **MetaHuman-/Personenbilder im Privat-Abo strikt verboten**!).
  - `unreal_fehlersuche` — **nicht wertbar** (Kimi las außerhalb seines übergebenen Ordners im Projekt und fand dort die fertige Lösung; meldete das ehrlich → zeigt zwingenden Bedarf für Lese-Audit & engste Ordnerübergabe).
  - **Jede schreibende Arbeit** an C++, Shadern, Karten, Konfigurationen und Projektwerkzeugen — **dauerhaft gesperrt** (kein Schreibrecht, `schreibrecht.py` lehnt Kimi ab).

## Weitere Aufgabenarten, die bei Kimi eine blinde Probe verdienen (je mit Lösungskontrolle)

Fehlende unabhängige Messwerte sind kein Ausschluss, sondern Anlass für eine kurze, objektiv prüfbare Probe im isolierten Ordner `kimi_probe_*`:

| Kandidat (`ART:`) | Was Kimi liefern soll (nur Text/Vorschlag) | Einfache Lösungskontrolle (objektiv) |
|---|---|---|
| `inventar_abgleich` | Datei-/Asset-/Einstellungslisten vergleichen (z. B. fehlende Einträge, Duplikate, tote Referenzen, Namenskonventionen) | Stichprobe + 10-Zeilen-Python-Referenzskript prüft exakte Treffer- und Fehlalarmzahl (Ziel: 0 erfundene Pfade) |
| `log_diagnostik` | Lange Unreal-/Bau-/Prozesslogs (100K+ Zeichen, 1M Kontext!) nach Erstfehler, Zeitsprüngen und Wiederholmustern verdichten | Abgleich gegen bekannte reale Log-Stellen + Zeilennummern-Check per `rg` (Ziel: exakte Zeilen, kein Raten) |
| `doku_uebersetzung` | Deutsche/englische Doku, Kurzchecks oder Spieltexte (ohne Geheimnisse) glätten/übersetzen, Umlaute und Begriffe prüfen | Umlaut-/Begriffs-Checkskript + 2-Minuten-Sichtprüfung der Leitung auf Natürlichkeit und Korrektheit |
| `testfall_entwurf` | Liste fehlender Randfälle und Unit-Test-Vorschläge (als Entwurf im Text) zu einem gegebenen Python-Skript | Leitung übernimmt 3–5 Vorschläge in `unittest` und prüft, ob sie echte Grenzfälle treffen statt trivialer Tests |
| `blender_entwurf` | Isoliertes `bpy`-Skript als Textvorschlag für einfache geometrische Hilfsobjekte (z. B. Pfosten, Kisten, einfache Stege) | Leitung prüft in Headless-Blender (kein Syntaxfehler, exakte Bounding-Box-Maße in Metern, saubere Normals/UVs) |
| `speicher_analyse` | Auswertung längerer `rechnerwacht.csv`- / `kontingente3.csv`-Reihen auf Ausreißer, Trends und Korrelationen | Unabhängiges Referenz-Python-Skript rechnet die gemeldeten Kennzahlen auf 2 Nachkommastellen nach |

## Bekannte Schwächen
- **Astra** nennt ein Hindernis nicht immer von sich aus: jedes „fertig“ am Ergebnis prüfen. Aussehen ohne Spielbild geht oft daneben. Modell und Denkstufe immer mitgeben (`partner.sh`).
- **Neon** leert das 5-Stunden-Fenster mit vielen gleichzeitigen Läufen in unter einer Stunde: gleichmäßig verteilen. MCP-Aufrufe mit Objektlisten brechen teils ab, darum nicht für die Unreal-Bedienung einsetzen.
- **Kimi** neigt auf `max` zu 3,4× Verbosity (immer `high` nutzen), überschätzt teils eigene Sicherheit bei Bildkritik (98 %-Fehlalarm), darf außerhalb übergebener Ordner standardmäßig absolut lesen (`guardMode: "absolute-outside-allowed"` → immer `stream-json`-Lese-Audit aktiv lassen) und unterliegt im Privat-Abo der Trainingsklausel (keine MetaHuman-/Personenbilder, keine Zugangsdaten). Zwei nicht bestandene Abnahmen in einer Aufgabenart sperren die Art automatisch.

## Regeln
1. Stärke zuerst, dann Kontingentlage: Meldet der Wächter „zu schnell“, geht die Aufgabe an die nächste geeignete KI. **Kimi bekommt niemals unpassende Aufgaben, nur weil sein Kontingent voll ist.**
2. Neue Aufgabenart: kleine blinde Probe mit prüfbarem Ergebnis (bei Kimi isoliert ohne Schreibrecht und mit Lese-Audit), bewerten, erst nach bestandener Probe in die Freigabeliste aufnehmen.
3. Schwierige Fehler zweimal unabhängig untersuchen lassen, erst dann entscheiden. Keine KI bekommt die Vermutung der anderen vorgesagt.
4. Wer etwas gebaut hat, prüft es nie allein. Jedes Kimi-Ergebnis startet als **ungeprüft** bis zur Abnahme durch Claude.
5. Nach jedem Paket die Bilanz ergänzen: Aufgabe, Ergebnis, Zahl der Runden.

### Nachtrag vom 29.12.2026, 14 Uhr: weitere Proben und erster echter Einsatz
- `codepruefung` **bestätigt**: 28 Python-Werkzeuge in 9 Minuten, 13 Funde, davon 11 nach unabhängiger Gegenprüfung echt und von Astra und Neon übersehen. Andere, bekannte Fehler fand Kimi dafür nicht: immer **zusätzlicher** Prüfer, nie der einzige.
- `datenrechnung` **bestätigt**, auch ohne eigene Programme: Kimi liefert ein Skript, die Leitung liest und startet es. Lief beim ersten Mal und fand echte Planfehler. Schweregrade nachprüfen (sechs „kritische“ Punkte waren nur umgekehrte Zählrichtungen).
- `bildkritik` **durchgefallen** (zweite Probe, Triebwerk einer Dampflok): drei richtige Bauteile mit 90 bis 95 Prozent Sicherheit als schwere Fehler gemeldet. Gesperrt lassen.

## Nothelfer für besonders schwierige Fehler (Franks Regel vom 02.01.2027, dauerhaft, alle 3D-Projekte)
- Erst wenn ein Fehler nach **drei** ernsthaften Lösungsversuchen noch offen ist, darf zusätzlich **ein** Helfer mit Claude Fable 5.2 (high) oder GPT-6.3 Astra (xhigh) darauf angesetzt werden.
- Je Modell höchstens **drei Aufgaben in 24 Stunden**, jedes Mal eine andere Aufgabe.
- Wahl: zuerst Fable. Ist bei Claude nur noch wenig Kontingent übrig und bei ChatGPT mehr, dann Astra.
- Vor dem Start eintragen, das Programm lehnt Verstöße ab: `python -X utf8 Werkzeug/fable_nothelfer.py neu fable|astra "<Aufgabe>" "<Versuch 1>" "<Versuch 2>" "<Versuch 3>"`, nach der Abnahme `ergebnis`. Die Zahl steht jeden Morgen im Bericht.
- Für normale Arbeit bleiben beide zu teuer.
