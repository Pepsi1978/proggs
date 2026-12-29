# Checkliste für ein neues oder nachgerüstetes Projekt

Reihenfolge einhalten, jeden Punkt abhaken. Was nicht geht, in `WEITER_HIER.md` mit Grund eintragen.

## Vorher
- [ ] Name (nur Buchstaben, Ziffern, `_`, `-`; daraus entsteht der Sperrname der Wächter), Ordner, Engine-Ordner, Zielwerte geklärt
- [ ] Laufwerk schnell (NVMe) und reichlich frei; der Zwischenspeicher der Engine wächst auf mehrere hundert GB. Unreal-Projekt und Zwischenspeicher dürfen auf verschiedenen Laufwerken liegen (`--unreal`)
- [ ] `codex` und `agy` vorhanden und angemeldet (die Anmeldung macht der Besitzer). Fehlt eine KI: in `kontingent.quellen` streichen

## Ordner und Dateien (legt `einrichten.py … --los` an)
| Pfad | Inhalt |
|---|---|
| `Werkzeug/` | die Werkzeugsammlung, `einstellungen.json` (nur lokal) |
| `Projekt/` | das Unreal-Projekt mit der `.uproject`; entsteht in Unreal, `einrichten.py` erzeugt es nicht |
| `Zwischenspeicher/` | Pakete, Themenordner der Partner, Schlange, Sperren, `regelpruefung.txt` |
| `Protokolle/` | Stände der Wächter, Protokolle je Sitzung (nie löschen) |
| `Recherche/`, `Material/` | Berichte; eigene Rohdaten |
| `CLAUDE.md` | Projektregeln; Abschnitt 6 mit Stil, Gegend, Zielwerten und Bauweg ausfüllen |
| `FAHRPLAN.md` | alle Punkte mit Stufe, wird nie gekürzt |
| `WORTLAUT.md` | Meldungen des Besitzers wörtlich, nur lokal |
| `WEITER_HIER.md` | Übergabe an die nächste Sitzung |
| `realitaetsagenten.md` | Themen der Dauerrecherche; auf Gegend, Jahreszeit und Stil zuschneiden |

## Einstellungen
- [ ] `python -X utf8 Werkzeug/einstellungen.py pruefen` ohne Fehler
- [ ] `platten`: jedes benutzte Laufwerk mit Grenze
- [ ] `rechnen`: Plätze, Speichergrenze und Kerne passend zum Rechner (die Vorgaben stammen von einem Rechner mit 128 GB)
- [ ] mehrere Unreal-Projekte auf einem Rechner: `rechnen.sperre` überall auf denselben Ordner. Sie teilen sich auch die Kontingente: Partner-Schlange nur dort laufen lassen, wo gerade gearbeitet wird (`schlange.an: false` in den anderen)
- [ ] `schreibrecht.erlaubt` und `schreibrecht.nie` ansehen, projekteigene Tabus ergänzen
- [ ] Blender: `programme.blender` eintragen, `karte_leihen.py einrichten`

## Sicherung
- [ ] Was: Quelltext, `Config`, eigene Skripte, `Protokolle`, `FAHRPLAN.md`, `WORTLAUT.md`, `WEITER_HIER.md`; Karten und eigene Assets getrennt
- [ ] Wohin: zweites Laufwerk; eigener Code und eigene Texte zusätzlich ins Repo, wenn der Besitzer es will. In ein öffentliches Repo nie Wortlaut, Aufnahmen, `einstellungen.json` oder fremde Inhalte
- [ ] Wie oft: Notizen alle 15 min, Quelltext vor jedem Bauzug, Karte vor jedem Einbau, der sie ändert. Ein eigenes Sicherungsskript als `dauerprozesse` eintragen (`name`, `muster`, `start`), dann startet und prüft es der Startbefehl
- [ ] Einmal zurückgespielt und verglichen. Vorher gilt die Sicherung als nicht vorhanden

## Start
- [ ] Startbefehl, TUN-Liste, „ALLES AKTIV“
- [ ] Verbrauch von Claude eingetragen, `KONTINGENTSTAND.md` zeigt alle KIs
- [ ] je ein kleiner Probeauftrag an Astra und Neon beantwortet
- [ ] `partner_schlange.py fuellen neon` und `partner_schlange.py fuellen astra`
- [ ] Autostart und Starthaken angeboten, eingerichtet nur nach Ja
