---
datum: 2026-12-17
bereich: UpdaterZentrale-macOS, UpdateZentrale, Werkzeuge (Update-Zentralen)
stand: macOS 1.0.102, Windows 1.3.160
---

# Update-Zentralen: Zustände, die etwas anderes sagten, als wirklich war

Gefunden vom UpdateZentrale-Optimierer am 17.12.2026, jeder Fall aus Protokollen oder per Test belegt.

| Symptom | Ursache | Vorbeugung |
|---|---|---|
| Sitzungen warten bis zu zwei Stunden auf einen Sammellauf, den es nicht gibt | „letzte Zeile `plan` in `sammellaeufe.jsonl`“ als Zeichen für „läuft“: 8 von 65 Läufen am Mac endeten ohne Abschlusszeile (App beendet) | Lebenszeichen mit Zeitstempel fragen (`fern/stand.json`, `zeit` höchstens 60 s alt), nie das Fehlen einer Endzeile |
| Selbst-Update „eingespielt“ und „gestartet“, es läuft aber die alte Fassung (29.11.2026, 1.0.65) | Die App reagierte 90 s nicht auf „Beenden“ (offenes Fenster); der Helfer tauschte das Bündel unter ihr, `open` holte nur die alte Instanz nach vorn | Nach der Frist den Prozess beenden, alte Fassung bis zum Erfolg als `.alt` behalten, Start am Prozess prüfen, Exit-Code an das Skript geben |
| „Nein“ beim Overlay-Update startet eine Claude-Reparatursitzung | Skript fragt seit September selbst, Katalog stand noch auf „App fragt“: „Nein“ endet mit Exit 0 und galt als Erfolg ohne Wirkung | `statusPraefix` setzen, unbekannter Status = Fehler |
| Gescheiterte KI-Modell-Sitzung steht als „Nachträglich bestätigt … aktiv“ im Verlauf | Der Fingerabdruck enthält auch Fehl-Einträge, damit nichts ewig aussteht | Das Werkzeug nennt Sitzungen ohne Einbau getrennt (`nichtUebernommen`), die Kette wertet sie vor dem Fingerabdruck |
| Jarvis-Installation auf einer Plattform für immer gesperrt | Sitzung starb zwischen Push des Ports und `melden`; `schonPortiert` schloss einen neuen Versuch aus | Verfallener Anspruch mit vorhandenem Port bekommt einen Auftrag „NUR FREIGABE“ |
| Eigener Anspruch gilt beim Melden als fremd, Karte „läuft“ bis zum Verfall | `gethostname()` am Mac folgt dem Netz („Mac.lan“, „MacBook-Air-von-Frank“) | `scutil --get LocalHostName`, einmal festgehalten |

Nicht geklärt: 29 Homebrew-Prüfungen meldeten zwischen 24.11. und 17.12.2026 „keine lesbare Antwort“. Nachstellen mit 38 gleichzeitigen
`brew info` gelang nicht (8 Runden). Zwei Schwachstellen sind beseitigt (stderr hing am JSON, ein ungültiges Byte leerte die ganze Ausgabe), und
eine unlesbare Antwort steht jetzt mit Exit-Code und Anfang als `brew.unlesbar` in der Diagnose: beim nächsten Auftreten dort nachsehen.
