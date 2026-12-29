# Verteilregel nach Stärken

**Stand: 29.12.2026.** Grundlage: eigene Erfahrung aus rund 95 Partneraufträgen in einem Unreal-Projekt und öffentliche Vergleichstests. Eigene Erfahrung zählt mehr. Liegt im Projekt eine neuere Auswertung (`Recherche/partner-staerken.md`, `Recherche/partner-bilanz.md`), gilt sie; nur Übertragbares hierher nachziehen.

| Aufgabe | Zuerst | Prüft gegen | Grundlage |
|---|---|---|---|
| Fehlerursache aus Film und Quelltext | Astra | Neon, dann Claude | eigen: Astra fand sie meist in einer Runde |
| C++ für Unreal, ganze Pakete mit Einbauskript und Rückweg | Astra | Claude | eigen: fast einbaufertig |
| Shader und Materialien | Astra, **nur mit Bildern aus dem Spiel** | Neon (Bildkritik) | eigen: ohne Bilder bis zu fünf Runden; keine öffentliche Messung |
| Leistung messen und verbessern | Claude leitet, Astra misst | Neon (Bild vorher/nachher) | eigen: saubere Messung, wenig Gewinn, ein Scheingewinn zerstörte das Bild |
| 3D-Modelle und Kleidung per Blender-Skript | Astra | Neon am Spielbild | öffentliche Tests; eigene Erfahrung fehlt noch |
| Figuren, Haare, Animation | Astra mit Spielbildern | Neon | eigen: vier Runden, dann hervorragend |
| Bildkritik gegen die Wirklichkeit, Realitätsagenten | Neon | Claude nimmt ab | eigen: Maße, Bildstellen, Schalternamen in einer Runde |
| Filme und Ton | nach Vorgabe des Besitzers Astra (Einzelbilder, Ton als Anhang) | Neon, wenn Astras Kontingent leer ist | Neon kann Filme laut Anleitung ganz ansehen |
| YouTube | Neon | Claude | Ansehen in der Befehlszeile gelang nicht; `read_file` mit Adresse ist noch zu erproben |
| Recherche mit Quellen | Neon | Claude (Stichprobe der Quellen) | eigen: sehr gut, kennzeichnet „gesehen“ und „nur gelesen“ |
| große Codebestände in der Breite prüfen | Neon | Astra (Tiefe), Claude | öffentlicher Vergleich: gleiche Trefferzahl bei halb so vielen Kommentaren |
| Wächter und Hilfsprogramme in Python und Bash | Astra | Neon, Claude | eigen: sehr zuverlässig |
| Bedienoberflächen, HTML, Logos, SVG, Spielentwurf, Listen, Vollständigkeitsprüfung | Neon | Astra | eigen: beim ersten Anlauf hervorragend |
| Geometrie und große Datenmengen rechnen | Astra | per Skript nachrechnen | eigen und öffentliche Tests |
| Unreal bedienen, Karte ändern, Bau, Einbau, Prüffahrt, Entscheidung | Claude | – | Leitung |
| Aufgaben mit Werkzeugen dieser Sitzung (MCP, Browser) | eigener Helfer (Opus high) | – | Partner haben sie nicht |

## Bekannte Schwächen
- **Astra** nennt ein Hindernis nicht immer von sich aus: jedes „fertig“ am Ergebnis prüfen. Aussehen ohne Spielbild geht oft daneben. Die örtliche Vorgabe von `codex` kann ein anderes Modell sein, darum Modell und Denkstufe immer mitgeben (macht `partner.sh`).
- **Neon** leert das 5-Stunden-Fenster mit vielen gleichzeitigen Läufen in unter einer Stunde: gleichmäßig verteilen. MCP-Aufrufe mit Objektlisten brechen teils ab, darum nicht für die Unreal-Bedienung einsetzen.

## Regeln
1. Stärke zuerst, dann Kontingentlage: Meldet der Wächter „zu schnell“, geht die Aufgabe an die nächste geeignete KI.
2. Neue Aufgabenart: kleine Probe mit prüfbarem Ergebnis an zwei KIs, vergleichen, Ergebnis hier eintragen (mit Datum und Grundlage).
3. Schwierige Fehler zweimal unabhängig untersuchen lassen, erst dann entscheiden. Keine KI bekommt die Vermutung der anderen vorgesagt.
4. Wer etwas gebaut hat, prüft es nie allein.
5. Nach jedem Paket die Bilanz ergänzen: Aufgabe, Ergebnis, Zahl der Runden.
