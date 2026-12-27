# Kurzcheck: Agentenmanagement und Rechnerleistung für Unreal-Projekte (Stand 27.12.2026 22:05)
- **Für alle** Unreal-Projekte mit 3D-Welten (5.9, 6 und Nachfolger, keine Obergrenze), nicht für andere Projekte. Qualität bleibt bei jeder Beschleunigung zu 100 % erhalten, mit Vergleich belegt.
- **Erster Schritt bei Start, Resume, Neustart, nach Komprimierung:** startpruefung.py; TUN-Liste abarbeiten, bis „ALLES AKTIV“.
- **Verwaiste Helfer:** gestartete Läufe minus Fertigmeldungen, dazu der Prozess mit passender Startzeit; fehlt er, wartet der Helfer auf Totes. Nach einem Rechnerneustart immer prüfen.
- **Wächter als eigener Prozess**, nicht nur als Zeitplan der Sitzung; Alarm über einen Monitor, beide starten sich gegenseitig neu.
- **Git-Bash:** Prozessabstammung reißt ab, deshalb auch Arbeitsordner im Befehl und frische Dateien prüfen.
- **Editor nach großer Karte neu starten**, leere Karte allein gibt weder Arbeits- noch Grafikspeicher frei (35 auf 85 GB gemessen).
- **Blender auf die Karte:** Haken in BLENDER_SYSTEM_SCRIPTS/startup, 6,5 GB frei, ein Bild zugleich; CUDA_VISIBLE_DEVICES=-1 nie beim Start setzen.
- **Rechenbremse:** Bedarf lernen, Vorhalt senken, kleine Läufe vorbeilassen; --gb knapp angeben.
- **Platten:** Grenze, Zuwachs je Stunde, Zeit bis voll; nie selbst löschen.
- **Vor Sammeleinbauten** alle Bauskripte mit nachgebildetem Unreal durchspielen.
- **Kontingent:** wenige Helfer zugleich, nicht durch Nachsehen warten.

Volltext: `unreal-agentenmanagement-und-leistung.md`. Werkzeuge: `~/proggs/Werkzeuge/unreal-agentenmanager`.
