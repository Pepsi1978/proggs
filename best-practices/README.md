# ✅ INHALTSVERZEICHNIS BEST-PRACTICES

> **Die „richtige Seite der Medaille" zum Bug-Almanach (`~/proggs/bugs/`).**
> Für jeden Bereich, an dem gearbeitet wird, liegt hier eine `.md`-Datei mit den
> **bewährten, funktionserhaltenden Best-Practices** — *wie man es von vornherein
> richtig macht, damit der Bug gar nicht erst entsteht*. Der Almanach sagt *was
> schiefgeht und wie man es löst*, diese Seite sagt *wie man es richtig macht*.
> Beide Kurzchecks werden VOR der Arbeit gelesen (Digest-Modell, Stufe A — erst
> Almanach, dann Best Practices). Das vollständige Systemverhalten steht in
> [`SYSTEM.md`](SYSTEM.md).

---

## Struktur (seit 2026-06-16: flach, 1:1 wie `bugs/`)

Die Best-Practices liegen — exakt symmetrisch zum Bug-Almanach — in
**Kategorie-Unterordnern** mit selbst-identifizierendem Dateinamen:
`best-practices/<kategorie>/<bereich>.md` (z. B. `android/room.md`,
`claude-tooling/hooks.md`). Kein `best-practices-`-Präfix, keine
`projekt-code/`-Zwischenebene mehr — dieselben Kategorien und Dateinamen wie
`bugs/<kategorie>/<bereich>.md`, damit beide Seiten der Medaille deckungsgleich sind.

> **Historie:** Bis 2026-06-16 lag Projekt-Wissen unter
> `best-practices/projekt-code/<kat>/best-practices-<bereich>.md` und das generische
> Harness-Wissen in nummerierten Ordnern `01-hooks` … `12-neues`. Beides wurde auf die
> flache, präfixlose 1:1-Struktur migriert (Commits #46839–#46848 ff.). `check-coupling.py`
> paart weiterhin über den Bereichs-Namen (rekursiv gesucht), ein Kategorie-Wechsel ist
> also unkritisch.

```
best-practices/
├── README.md · SYSTEM.md · _state.json · _changelog-archiv.md   (oben, kategorielos)
├── android/          Kotlin, Jetpack Compose, Android-Platform/SDK, Firebase/Billing, Drive-Backup, WorkManager, Hilt, Retrofit, Media3, Coil3, 3D (Filament), Voice-Trigger
├── android-build/    Gradle/AGP, R8, Play-Store-Release
├── desktop/          .NET/WPF (Windows), Swift/AppKit (macOS), Overlays, Whisper-STT, Text-Injection, 3D (Metal/.NET/Rust/Godot), Windows-Tastenkombinationen
├── web/              Chrome-Erweiterungen, TypeScript/Node, 3D (Three.js/WebGPU), Webseitenbau/Webdesign/Effekte, Lottie/Rive/SVG-Animationen
├── apis/             LLM-/HTTP-API-Integration + OAuth/Auth (OpenAI, OpenAI Live/Realtime, Anthropic, Gemini, Groq, OpenRouter, xAI, Mistral, DeepSeek, lokal, OAuth, TTS, STT, …)
├── peripherie/       Elgato Stream-Deck-Plugin
├── gaming/           PC-Gaming-Tuning (NVIDIA DLSS Override, DLSS-5-Mod inoffiziell), Unreal Engine, Naturwelten (Wind, Wasser, Wetter, Wald, Klang)
├── assets/           App-Icon-Building, 3D-Visuelle-Qualität (PBR/Licht/PostFX)
├── agents/           Boss-/Orchestrator-Agent im Multi-Agenten-System + Loop Engineering (autonome Agenten-Schleifen) + Anti-Halluzinations-Regeln (Modelle/Agenten zum Nicht-Erfinden bewegen)
├── second-brain/     Selbstgehostetes persönliches Memory-System („zweites Gehirn"/PKM): VPS, Memory-Backends, Datenmodell, Orchestrator+Suche, Schreibpfad, Multi-Client, Sicherheit, Qualität, Referenz-Architekturen
└── claude-tooling/   Claude-Code-Werkzeuge (Harness) — siehe Doppelnatur unten
```

---

## Kategorie-Übersicht

| Kategorie | Dateien | Inhalt | Bug-Gegenstück |
|-----------|--------:|--------|----------------|
| `android/` | 13 | Kotlin/Compose/Android-Stack + Libraries | `bugs/android/` |
| `android-build/` | 3 | Gradle/AGP, R8, Play-Store-Release | `bugs/android-build/` |
| `desktop/` | 14 | .NET/WPF, Swift/AppKit, Overlays, STT, 3D nativ, Windows-Tastenkombinationen | `bugs/desktop/` |
| `web/` | 6 | Chrome-Erweiterungen, TypeScript, 3D Web, Webseitenbau/Webdesign/Effekte, Lottie/Rive/SVG-Animationen, Terminal-Farbschemata | `bugs/web/` |
| `apis/` | 17 | LLM-/HTTP-APIs + OAuth (16 gepaart + `multi-provider` ungepaart; neu: `stt-provider`) | `bugs/apis/` |
| `peripherie/` | 1 | Elgato Stream-Deck | `bugs/peripherie/` |
| `gaming/` | 27 | NVIDIA DLSS Override (App/Profile Inspector, Anti-Cheat), DLSS-5-Mod inoffiziell (OptiScaler-DLSSNR), Unreal Engine 5.9 (`gaming/unreal-engine.md`), 22 Vertiefungen zu Unreal und Naturwelten (Liste unten), Rechenprogramme in `gaming/code/` | `bugs/gaming/` (Naturwelten ungepaart) |
| `assets/` | 2 | Icon-Building, 3D-Optik | `bugs/assets/` |
| `agents/` | 4 | Orchestrator-Agent, Loop Engineering, Anti-Halluzinations-Regeln (konzeptionell, ungepaart), KI-Agenten selbst bauen (`agenten-bauen.md`, Stand 04.10.2026) | `bugs/agents/` |
| `second-brain/` | 9 | Selbstgehostetes persönliches Memory („zweites Gehirn") — Architektur/Best-Practices (konzeptionell) | — (ungepaart) |
| `claude-tooling/` | 23 | Harness — Bug-gepaart **und** generisches Harness-Wissen; **Helfermodelle im Vergleich** (`claude-tooling/helfer-modelle.md`: Stärken, Grenzen, Preise, Protokoll, laufend ergänzen) | `bugs/claude-tooling/` (teilweise) |
| `design/` | 2 | Design-zu-Code-Treue: Handoff-Formate, Responsivität, Verifikation · KI-Designstudio: Spec→Design-Konsistenz, Effekt-Rendering, parallele Aufträge, Geschwindigkeit | `bugs/design/` |
| `schneller-programmieren/` | 1 | Programmieraufträge beschleunigen: Android-Bau auf dem Hostinger-Server (Vorwärmen, warmer Daemon, Bau-Sperre, Ablauf in der Sitzung, Messwerte) | `bugs/schneller-programmieren/` |

---

## Doppelnatur von `claude-tooling/`

`claude-tooling/` enthält zwei Sorten Dateien, die bewusst koexistieren:

1. **Bug-gepaarte Digests** (Gegenstück zu `bugs/claude-tooling/<x>.md`):
   `claude-hooks.md`, `mcp-server.md`, `claude-config.md`, `cowork.md`,
   `cowork-git-push.md`, `cowork-scheduled-tasks.md`, `python-windows.md`,
   `claude-code-desktop-vs-cli.md`, `agent-knowledge-system.md`. Diese tragen die
   Bezugs-Tabelle zum Almanach und werden von `check-coupling.py` als Paar geführt.

2. **Generisches Harness-Wissen** (früher die nummerierten Ordner `01-hooks`…`12-neues`):
   `hooks.md`, `skills.md`, `agents.md`, `plugins.md`, `mcp.md`, `commands.md`,
   `settings.md`, `kontext.md`, `token-effizienz.md`, `arbeitsweise.md`,
   `researcher.md`, `neues.md`. Das sind die ausführlichen Best-Practices **wie man die
   Claude-Code-Werkzeuge am besten benutzt**. Sie haben (noch) kein eigenes Bug-Pendant
   und erscheinen in `check-coupling.py` daher als `[INFO]` (ungepaart). Wo ein
   spezifischer Digest auf den Volltext zeigt (z. B. `claude-hooks.md` → `hooks.md`),
   ist die ausführliche Datei die Tiefe.

> `neues.md` ist die Auffangzone für Themen ohne eigene Kategorie und bleibt das
> generische Sammelbecken des Horizont-Scans.

---

## Quellen & Pflege

- **Quellen-Rangordnung:** Offiziell (Hersteller-Doku/Changelog) = Grundwahrheit,
  extern = klar gelabelte Alternative. Jeder Eintrag trägt Quelle (URL) + Datum + Version
  + `offiziell`/`extern`-Flag.
- **Versions-Anker:** die live ermittelte installierte Version der jeweiligen Software.
- **Stand des Harness-Wissens:** siehe [`_state.json`](_state.json) (`last_version` / `last_checked`).
- **Claude-Code-Changelog-Archiv (Recherche-Quelle):** [`_changelog-archiv.md`](_changelog-archiv.md) — das
  **wortwörtliche** Claude-Code-Changelog von GitHub, vom `best-practices`-Skill bei jedem Lauf neu geholt
  (NICHT von Hand bearbeiten — wird überschrieben).
- **Struktur-/System-Historie dieses Ordners:** [`SYSTEM.md`](SYSTEM.md) §8 (persistent).
- **Wer schreibt hier rein:**
  - `bug-almanach-recherche`-Skill — trägt bei jeder Bug-Recherche die Prävention/Best-Practice ein.
  - `best-practices`-Skill — rollt eine Software/ein Harness-Thema gezielt auf und pflegt die neuesten Empfehlungen.
- **Kopplung:** `python bugs/check-coupling.py` prüft, dass jede gepaarte Datei wechselseitig
  mit ihrem Almanach verlinkt ist; `python bugs/health.py` ist der Gesamt-Selbsttest.

## PCIe-Grafikkarten und BIOS-Diagnose (20.09.2026)

[PCIe-Grafikkarten: Volltext](desktop/pcie-grafikkarten.md) · [Kurzcheck](desktop/pcie-grafikkarten-kurzcheck.md). Maximalfähigkeit und aktive Verbindung, Lastvergleich, exakte MSI-DDR4-BIOS-Zuordnung.

## Laptop-Helligkeit diagnostizieren (03.11.2026)

[Laptop-Helligkeit: Volltext](desktop/laptop-helligkeit-asus-nvidia.md) · [Kurzcheck](desktop/laptop-helligkeit-asus-nvidia-kurzcheck.md). Helligkeitspfad in Windows, BIOS-Vergleich, GPU-Modus-Gegenprobe und sichere Reihenfolge für ASUS ROG mit NVIDIA.

## Windows-CLIs über WSL/tmux (22.09.2026)

[WSL/tmux: Volltext](desktop/openlauncher-windows-tmux.md) · [Kurzcheck](desktop/openlauncher-windows-tmux-kurzcheck.md). Getrennte Argumente, Instanz-Interop für Panes, Halteprozess, CIM-Bestätigung, kontrollierte Wiederholung.

## Unreal Engine und Naturwelten für Spiele und Animationen (25.12.2026)

Sachwissen und Bausteine, jeweils mit Kurzcheck vorn und eigener `-kurzcheck.md`. Einstieg: [`unreal-engine.md`](gaming/unreal-engine.md).

- **[Zielhardware der Spieler](gaming/zielhardware-spieler.md): vor jeder Verkaufsversion lesen.** Verbreitete Grafikkarten und Prozessoren (Intel, AMD, NVIDIA), mittlere Karte und mittlerer Prozessor, Optimierungsanker, Höchstwerte je Bild und neun Richtlinien.
- **[fps-Tests, Leitfaden](gaming/fps-tests-leitfaden.md): vor jeder Leistungssuche lesen.** Testplan in sieben Stufen (Ausblenden, Aufbauen, Menge, Licht, Tageszeit, Wetter, Bewegung), richtige Deutung, Zwischenbilder, typische Messfehler; gilt für jedes Spiel.
- [gaming/studiowissen-fps.md](gaming/studiowissen-fps.md): wie große Studios echte fps gewinnen, zwölf Bereiche mit Werten, Quellen und verworfenen Wegen (Stand 01.01.2027)
- **[fps-Datenbank](gaming/fps-datenbank.md): was wie viele Bilder brachte.** Jede ausprobierte Maßnahme in großen 3D-Welten mit echten fps vorher und nachher, Bildurteil und Prinzip für jede Engine, auch Fehlschläge.
- **[Natur bauen, Regelwerk](gaming/naturwelt-bauen-regelwerk.md): zuerst lesen.** Reihenfolge, Abwechslung, Fels, Ufer, Häuser, Licht, typische Anfangsfehler und Prüfliste aus einem ganzen Projekt.
- [Mountainbike-Naturtrails](gaming/naturwelt-mountainbike-naturtrails.md): Spurbreite, Gefälle, Wurzeln, Stege, Kehren, Sprunghügel, Schotterzufahrten mit Quellen; Liniensuche im Höhenmodell und Fahrprobe auf dem Prüfstand.
- [Wind und Bewegung](gaming/naturwelt-wind-und-bewegung.md): Schwingfrequenz und Ausschlag von Bäumen, Gras, Schilf je Windstufe, Böen, DynamicWind.
- [Seewasser und Wellen](gaming/naturwelt-see-wasser-und-wellen.md): Wellenhöhe nach Wind und freier Strecke, Schaum, braunes Wasser, Spiegelung, Uferlinie.
- [Schaum und Gischt](gaming/naturwelt-schaum-und-gischt.md): Lebenslauf eines Brechers, Flächenanteil nach Wind, Schaumtextur in Python, HLSL ohne Render Target, Spritzer am Fels.
- [Unter Wasser, Schwimmen, Boot, Fische](gaming/naturwelt-unterwasser-schwimmen-boot-fische.md): Unterwasserbild, Auftrieb, Abdrift, Fischschwärme.
- [Seegrund](gaming/naturwelt-seegrund.md): Uferprofile, Tiefenanteile, Steine je m² nach Tiefe, Bewuchs.
- [Waldboden und Vegetation Schweden](gaming/naturwelt-waldboden-und-vegetation-schweden.md): Streu je m², Totholz, Moose, Baumfuß, Uferzonen, Farbwerte.
- [Entscheidungsseite](gaming/code/entscheidungsseite/LIESMICH.md): Vorher und Nachher im Browser, zustimmen oder einsprechen, direkt an die Sitzung; Vorlage für alle 3D-Projekte.
- [Realismus um 59° Nord](gaming/naturwelt-realismus-suedskandinavien.md): Vergleich mit echten Fotos, Noten, zehn Regeln, Zahlen nach Herkunft, Pflanzen je Standort.
- [Wetter, Licht, Himmel](gaming/naturwelt-wetter-licht-himmel.md): Lux und EV nach Sonnenstand, zehn Wetterzustände, Wolken, Nebel, Regen, Sonne und Mond.
- [Wettersystem](gaming/naturwelt-wettersystem.md): Großwetterlagen, Fronten, Lebensläufe von Gewitter bis Nebel, Böen, Klimawerte Südwestschweden, Prüfverfahren; Programm [`wettermodell.py`](gaming/code/wettermodell.py).
- [Geräusche](gaming/naturwelt-geraeusche.md): freie Klangquellen mit Lizenz, Schritte je Untergrund, Stimmenplanung.
- [Fahrgeräusche](gaming/fahrgeraeusche.md): Auto innen und außen, Beläge, Hybrid, E-Bike; Maßstab in dB(A), Aufbau der Schichten, Prüfmaße.
- [Klangsynthese](gaming/naturwelt-klangsynthese.md): Wind, Regen, Wasser, Feuer, Donner und Schritte rechnen, Klangprofil je Wetterlage; Programme in [`code/klaenge/`](gaming/code/klaenge/).
- [Spielfigur](gaming/spielfigur-unreal.md): MetaHuman, Animationen, Bewegung, Schwimmen, Kollisionsteppich.
- [Spuren, lose Dinge, Stoßklang](gaming/naturwelt-spuren-lose-dinge-stossklang.md): Fußspuren auf Nanite-Boden, Steine heben und stapeln, Stofftafel, Aufprallgeräusche.
- [Lagerfeuer und Kochen](gaming/naturwelt-lagerfeuer-und-kochen.md): Abbrand je Scheit, Flamme als Raumkasten, Licht, Glut, Garzeiten; C++-Kerne in [`code/kerne/`](gaming/code/kerne/).
- [Auto, Rallye, Staub, Spiegel](gaming/unreal-fahrzeug-rallye-und-staub.md): eigenes Fahrwerk, Reifen auf Schotter, stehende Staubfahne, Rückspiegel, Kameras, Beifahreransagen.
- [Autos, Rallye-Gefühl, Schotterstraßen](gaming/unreal-fahrzeug-rallye-realismus.md): Lack, Spiegelungen, Klangschichten, Werte für Tastatur und Gamepad, Körnung und 3D-Steine einer Schotterdecke.
- [Spieloberfläche und Bedienung](gaming/unreal-spieloberflaeche.md): Slate gegen CommonUI, Menüs, Hinweise am Ding, Schriftgrößen, Kontraste, Einstellungen, Barrierefreiheit.
- [Ferne, Kameraeffekte, Grafikschalter](gaming/unreal-fernsicht-und-kameraeffekte.md): Luftperspektive, Fernwald, Hänge, Häuser in der Ferne, Effektwerte, Liste der Menüschalter.
- [3D-Welt in Unreal: gleich beim ersten Mal richtig](gaming/unreal-3d-welt-lernmomente.md): Einstieg vor jedem neuen 3D-Projekt, je Thema erster Versuch und was am Ende gut war.
- [Volumenwolken für jedes Wetter](gaming/unreal-wolken.md): erprobte und abgenommene Werte zuerst, Körnung an den Rändern, Abtastung, Dichteaufbau, Licht, mitgelieferte Wolken, Maße und Aussehen echter Wolken, Voreinstellungen je Wetterlage.
- [Häuser in Westschweden](gaming/gebaeude-westschweden-blender-unreal.md): Bauweise, Maße, Farben, Häuser in Blender rechnen lassen.
- [Ruhiges, scharfes Bild](gaming/unreal-bildqualitaet.md): TSR, Renderanteil, Wasserfilter, Wolkenkorn, Schattenspeicher, DLSS-Stand, Messen.
- [3D-Boden, Streu, Massenwald](gaming/unreal-boden-streu-und-wald.md): Nanite-Verschiebung, Landscape Grass, Megaplants.
- [Bildrate im dichten Wald, Weg zu 100 fps](gaming/unreal-leistung-wald-100fps.md): gemessene Gewinne je Schalter in 4K, was nichts bringt, kleinere Karten, DLSS und Zwischenbilder.
- [Weltbau, Leistung, Stabilität](gaming/unreal-weltbau-leistung-und-stabilitaet.md): Phasen, Bildbudget, Rechnereinstellungen, Absturzschutz.
- [Straßen und Schotter](gaming/unreal-strassen-und-schotter.md): Detailkante beim Fahren, Anisotropie und Mip-Versatz, Schotter, Beläge, Reifenspuren.
- [Regelbare Welt](gaming/unreal-regelbare-welt.md): PCG, Edit Layers, Rücknahme.
- [Drohne und Spielaufnahme](gaming/unreal-drohne-und-spielaufnahme.md): Kameradrohne, Ausweichen, Video aus dem laufenden Spiel.
- [Fernsteuerung](gaming/unreal-fernsteuerung-mcp-python-sprache.md): Installation, MCP, Python, Spracheingabe.
- [Geodaten und Photogrammetrie](gaming/gelaende-geodaten-und-photogrammetrie.md): schwedische Höhendaten, Lizenzen, Weg nach Unreal.
- [Arcade-Fahrgefühl und Fahrzeug-Innenräume](gaming/arcade-fahrgefuehl.md): Drift- und Gegenlenkhilfe, Kamera, Sprünge, Startwerte.
- [Angelposen, Bisse und Wurf](gaming/angelposen-bisse-und-wurf.md): Posenarten, Bissbilder je Fischart, Rutenspitze, Zahlen fürs Rechenmodell.
- [Unreal: Agentenmanagement und Rechnerleistung](gaming/unreal-agentenmanagement-und-leistung.md): Überwachung der Helfer, verwaiste Läufe, Platten, Speicher, Blender auf der Grafikkarte, Startprüfung (nur Unreal-Projekte mit 3D-Welten).
- [Fab, Megascans, freie Inhalte](gaming/fab-megascans-und-freie-inhalte.md): Lizenz, NoAI, Assetliste Nordwald und See.

## Einmalige Recherchebelege

- [Halo: Campaign Evolved auf Intel Arc 140V](gaming/recherchen/halo-campaign-evolved-arc-140v.md) — Spiel-/Hardware-Abgleich, keine neue allgemeine Hook-Regel.
