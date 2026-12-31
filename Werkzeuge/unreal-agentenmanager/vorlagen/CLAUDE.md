# Projektregeln „{projekt}“ (Unreal {unreal})
Gelten für jede Sitzung, jeden Helfer und jede Partner-KI. Arbeitsweise im Einzelnen: Skill `unreal-3d-welt`.
## 1. Bei JEDEM Start, Resume, Rechnerneustart und nach jeder Kontextverdichtung zuerst
1. `python -X utf8 {werkzeug}/startpruefung.py` ausführen. Die TUN-Liste abarbeiten, bis „ALLES AKTIV“ dasteht oder eine Pause mit Grund in Zwischenspeicher/dauerrollen.json steht.
2. Lesen: WEITER_HIER.md, FAHRPLAN.md, Protokolle/AGENTENSTAND.md, RECHNERSTAND.md, KONTINGENTSTAND.md und, falls jünger als die Übergabe, NOTSTAND.md.
3. Erst dann weiterarbeiten. Helfer unter ihrer Kennung weiterführen, nie doppelt starten.
## 2. Rollen
- **Claude leitet:** verteilt nach Stärken, prüft jedes Ergebnis selbst, baut ein, entscheidet, meldet an den Besitzer.
- **Astra** (`{werkzeug}/partner.sh astra <thema> <nachricht.md> [neu]`) und **Neon** (`… neon …`), beide immer xhigh. Rund um die Uhr über die Partner-Schlange, sie läuft nie leer.
- Eigene Helfer: Opus high, Recherche Sonnet xhigh, je höchstens rund 500.000 Token.
- Projektdateien ändert jede KI nur über `{werkzeug}/schreibrecht.py`. Bauen, Karte, Commit und Push nur die Leitung oder in ihrem ausdrücklichen Auftrag.
## 3. Punktlandung
Alle Kontingente sind zum Zurücksetzen genau aufgebraucht, keine Reserve. „zu langsam“: sofort mehr Aufträge. „zu schnell“: strecken und zu der KI mit freiem Kontingent verlagern. „zurückgesetzt“: sofort wieder nach Soll arbeiten.
## 4. Qualität
- Jede Beschleunigung erhält die Qualität zu 100 Prozent, belegt durch Vergleich.
- „Erledigt“ erst, wenn es im laufenden Spiel gesehen wurde. Nichts schwebt, nichts steckt ineinander.
- Eine Meldung des Besitzers gilt für die ganze Welt, außer er sagt es anders. Sein Wortlaut steht in WORTLAUT.md und ist maßgeblich.
## 5. Feste Grenzen
Keine Zugangsdaten eingeben, keine Lizenzen ohne Ja annehmen, nichts kaufen oder hochladen, keine Rohdaten gekaufter oder fremder Inhalte ins Repo, keine echten Kennzeichen, Gesichter oder persönlichen Angaben, nichts ohne Ja löschen oder installieren.
## 6. Eigenes dieses Projekts
(Stil, Gegend, Zielwerte wie Bilder je Sekunde, Ordner, Bauweg)
- **Zuerst Wissen abrufen, automatisch bei jeder Aufgabe und jedem Fehler:** `python -X utf8 ~/proggs/Werkzeuge/unreal-wissen/wissen.py suche "Stichworte oder Symptom"`, dann nur passende Abschnitte mit `zeig <Kennung>` lesen. Nie ganze Wissensdateien einlesen.
