# Jarvis-Desktop: Löschschutz des Handys liefert die Rückfrage als scheinbaren Erfolg (19.12.2026)

> Am Mac behoben in JarvisMac 1.0.109 (`Sources/Gehirn/Lernen.swift`, `Sources/Gehirn/LoeschSchutz.swift`). JarvisWindows noch offen (siehe unten).

## Symptom

Am Mac unter Gedächtnis → „Gedächtnis verdichten“ verschwand ein Vorschlag nach „Übernehmen“, als wäre er übernommen. Am Handy hatte sich nichts geändert.

## Ursache

- Seit Handy 1.8.1120 (`faehigkeit/LoeschSchutz.kt`) gilt jeder Werkzeugaufruf mit `loeschen`, `vergessen`, `entfernen` oder `verdichten` im Namen, in einem Feld oder in einem Auswahlwert als Löschen. Über das Plugin (MCP) führt der erste Aufruf nie aus. Er liefert `RÜCKFRAGE NÖTIG … loeschen_bestaetigt: "CODE"`, **ohne Fehlerkennzeichen** (`isError` false, nur `keineAenderung`).
- Die Desktop-Fassungen rufen manche dieser Werkzeuge direkt aus der Oberfläche auf, nicht über das Modell. Am Mac `Verdichter.uebernehmen` mit `jarvis_gemerktes_verdichten`. Sie werten `!r.fehler` als Erfolg.
- Zweite Fehlerquelle: Werkzeuge, die der Desktop selbst ausführt (`ablage_loeschen`, `prompt_speichern` und `erinnerung_speichern` über den AblageAbgleich), erreichen den Schutz des Handys nie. Per Sprache löschten sie ohne Rückfrage.

## Behebung (Vorbeugung für die ganze Fehlerart)

- Der direkte Oberflächenaufruf erkennt die Rückfrage (`LoeschSchutz.code(in:)`). Franks Klick ist das ausdrückliche Ja: Nach der Mindestwartezeit des Handys (4 s, `PLUGIN_MINDESTENS_MS`) schickt die App den Code mit. Bleibt es bei einer Rückfrage (`istRueckfrage`), gilt das als nicht übernommen.
- Eigener Löschschutz am Mac für alles, was der Mac selbst ausführt, mit Ablauf und Wortlaut wie im Gespräch am Handy. Codes von Handy-Rückfragen gelten nur in Franks direkt nächster Nachricht, nur für dasselbe Werkzeug mit denselben Angaben. Agentenkanal und Helfer löschen nie.
- **Regel:** Ruft Desktop-Code ein Handy-Werkzeug direkt auf, dessen Name, Felder oder Auswahlwerte ein Lösch-Wort tragen, muss er die Rückfrage behandeln. `!fehler` allein ist kein Erfolg. Neue direkte Aufrufe deshalb gegen `LoeschSchutz.kt` (`NAME`, `WORT`) prüfen.

## Offen

- JarvisWindows: `Sources/Gehirn/Lernen.cs` ruft `jarvis_gemerktes_verdichten` direkt auf, dieselbe stille Wirkungslosigkeit. Ein Löschschutz für die eigenen Ablage-Werkzeuge fehlt dort.
- Handy: Die Rückfrage im Plugin-Weg sollte ein strukturiertes Kennzeichen tragen (etwa `structuredContent.rueckfrage`), damit Aufrufer sie nicht am Text erkennen müssen (`mcp/McpServer.kt`, Zweig `LoeschSchutz.Entscheidung.Halt`).
