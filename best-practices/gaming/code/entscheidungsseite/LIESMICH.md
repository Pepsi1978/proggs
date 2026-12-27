# Entscheidungsseite: Vorher und Nachher, zustimmen oder einsprechen
Stand: 27.12.2026 13:51. Entstanden und erprobt im Projekt „Schwedischer See“ (Unreal 5.9). Franks Wunsch: in allen künftigen 3D-Projekten so arbeiten.

**Wozu:** Der Auftraggeber sieht offene Vorschläge als bildschirmfüllenden Vergleich mit Trennlinie, stimmt zu oder spricht einen anderen Wunsch ein und schickt es mit einem Klick an die laufende Claude-Sitzung. Der Reiter zeigt die Anzahl offener Sachen, Neues erscheint von selbst.

**Teile**
- `entscheiden.html`: Übersicht und Vergleich, liest `entscheiden.json`.
- `sprich.js`: Mikrofonknopf und Abschicken.
- `seiten.pyw`: kleiner Dienst nur auf 127.0.0.1 (Host geprüft, schreibende Aufrufe nur mit eigenem Kopf `X-See`). Schreibt Antworten nach `antworten.json` und als Zeile in `neu.jsonl`. Braucht `whisper.py` mit `erkenne(ton)` für die Spracherkennung; ohne sie geht nur Tippen.
- `entscheiden.py`: Einträge anlegen und abschließen (`neu`, `fertig`, `zu`, `liste`).

**Einrichten:** Pfade `W`, `DATEN`, `NEU` oben in `seiten.pyw` und `entscheiden.py` anpassen, Ordner `entscheiden/` neben der Seite anlegen, Dienst starten, Seite im Browser des Auftraggebers öffnen. Die Sitzung hört im Hintergrund auf `neu.jsonl` (Skript, das bei neuer Zeile endet; danach sofort neu starten).

**Regeln, die sich bewährt haben**
1. Nur eintragen, was der Auftraggeber wirklich entscheiden sollte; sonst wird die Seite zur Pflichtlektüre.
2. Zu jedem Eintrag gehört, was bis zur Antwort geschieht. Nichts wartet auf ihn.
3. Bilder nie strecken, lieber oben und unten abschneiden. Eine zweite Ansicht „Ganz nah“ zeigt oft mehr als das ganze Bild.
4. Beschriften mit „Vorher“ und „Nachher“, nie mit links und rechts: Beim Verschieben der Linie ist sonst unklar, was gemeint ist.
5. Nichts von selbst abschicken, auch nicht nach dem Einsprechen.
6. Bekannte Schwächen des Vorschlags gleich dazuschreiben.
7. Nach der Antwort eintragen, was daraus wurde.
8. Zum Prüfen einen unsichtbaren Chrome (`--headless=new`, eigenes Profil) nehmen und das Abschicken abfangen, sonst landet eine Testantwort beim Agenten.
