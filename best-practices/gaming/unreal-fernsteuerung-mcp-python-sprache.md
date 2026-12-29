# Unreal fernsteuern: Installation, MCP, Python, Canvas und Spracheingabe

**Stand:** 25.12.2026 15:35 · **Gültig für:** Unreal Engine 5.9.0 (10.12.2026) und 5.8.4, Epic-Plugin für Claude Code 3.1.1, Windows 11.
**Herkunft:** Webrecherche vom 25.12.2026. Kurzfassung der Regeln: `unreal-engine.md`, Abschnitte 1, 2 und 7.

**Kennzeichen:** [B] Quelle gelesen · [S] nur Suchauszug oder Zweitquelle · [D] Drittquelle, kein Epic · [A] Folgerung oder Vorschlag. Kürzel wie [MCP59] stehen im Quellenschlüssel am Ende.

## Kurzcheck

- **Installation:** Launcher mindestens 0.132.0, sonst fehlen Komponenten. C++ mit MSVC 14.50 (14.51 gesperrt), Windows SDK 10.0.26100. Anmeldung und EULA macht ein Mensch.
- **Kosten:** 5 % Royalty erst ab 1 Mio. USD Umsatz je Produkt.
- **MCP:** `AllToolsets` und `ModelContextProtocol` sind in 5.9.0 ab Werk aktiv (`EnabledByDefault: true`; berichtigt 29.12.2026, Quelltext 5.9.0: AllToolsets.uplugin:11, ModelContextProtocol.uplugin:18), Editor zuerst starten, dann den Agenten. Adresse `http://127.0.0.1:8000/mcp`, keine Authentifizierung, nur Loopback.
- **Aufrufe nacheinander,** große Serien als ein `execute_python`-Skript, Screenshots einzeln und klein.
- **PIE vor Änderungen stoppen;** nach dem Speichern zurücklesen.
- **Kein eigenes Toolset** für Landschaft, Wasser, Nebel, Foliage-Malen: dort Python oder eigenes Python-Toolset.
- **Imports nur auf oberster Ebene,** Rückgabe ist der letzte Ausdruck, `print` landet im Output Log.
- **Remote Control API** (Port 30010) für kurze feste Befehle, mit `generateTransaction` rückgängig machbar.
- **Spracheingabe:** `/voice` braucht `language` für Deutsch und sendet erst ab drei Wörtern. Lokal: Parakeet v3 oder Whisper turbo mit Silero-VAD.
- **Skriptsteuerung mit Abo:** kein `--bare`, `ANTHROPIC_API_KEY` entfernen, offene Streaming-Sitzung statt Neustart je Befehl.
- **Unreal Canvas** ist eine generative Arbeitsfläche mit Anbieterkosten, kein Levelbau-Werkzeug.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`, Abschnitte 1, 2 und 7. Verwandt: `unreal-weltbau-leistung-und-stabilitaet.md` (Python-Bauskripte, Absturzschutz).

## 1. Version und Installation

### 1. Version und Hotfixes
- UE 5.9 ist stabil erschienen, angekündigt am 10.12.2026. [B] https://forums.unrealengine.com/t/unreal-engine-5-9-released/2880274
- Ein Hotfix 5.9.1 wurde nicht gefunden. Im Release-Thread ist er nur angekündigt: Fix für UE-419831 (Web-Export unter iOS 26.0.1 ohne UI). [B] gleiche URL
- Letzter gefundener 5.8-Stand: 5.8.4 vom 20.10.2026. [B] https://forums.unrealengine.com/t/5-8-4-hotfix-released/2842775

### 2. Systemanforderungen, Speicher, Treiber, Visual Studio
- OS: empfohlen Windows 11, Minimum Windows 10 22H2 (64 Bit) bzw. Enterprise 21H2. CPU: Quad-Core ab 2,5 GHz. 32 GB RAM. 8 GB oder mehr Grafikspeicher. DirectX-12-Karte mit neuesten Treibern. [B] https://dev.epicgames.com/documentation/unreal-engine/hardware-and-software-specifications-for-unreal-engine
- Lumen/MegaLights: ab NVIDIA RTX 2000, DX12 und SM6. Eine RTX 5090 erfüllt das. [B] gleiche URL
- Komponenten im Launcher (abwählbar, später änderbar): Core Components (Pflicht), Starter Content, Templates and Feature Packs, Engine Source, Editor symbols for debugging, Target Platforms (Android, iOS, Linux, tvOS; brauchen Zusatz-SDKs). Den Platzbedarf zeigt der Dialog "Installation Options". [B] https://dev.epicgames.com/documentation/unreal-engine/install-unreal-engine
- Achtung Launcher: Wurde 5.8/5.9 mit Launcher älter als 0.132.0 installiert, kamen nur die Core Components. Abhilfe: Drei-Punkte-Menü neben Launch, "Manage modules and plugins", "Engine Source" und "Templates & Feature Packs" aktivieren. [B] https://forums.unrealengine.com/t/unreal-engine-5-9-released/2880274
- Speicherplatz: Für 5.9 keine belastbare GB-Angabe gefunden. Ältere Forenwerte (UE 5.0): etwa 30 bis 55 GB Standard, in einem Fall 115 GB mit allen Optionen. [S] https://forums.unrealengine.com/t/unreal-eating-up-115-gb-of-disk-space/606521 und https://forums.unrealengine.com/t/size-from-unreal-engine-5-post-launch-2022/550636
- Einschätzung (keine Quelle): mindestens 100 bis 150 GB frei einplanen, mit Projekten und Shader-Cache auf SSD.
- NVIDIA-Treiber: Epic nennt keine Versionsnummer, nur den neuesten stabilen Treiber. [B] https://dev.epicgames.com/documentation/unreal-engine/hardware-and-software-specifications-for-unreal-engine
- Neuester gefundener Studio-Treiber: 621.47 vom 01.12.2026; keine Aussage zu UE 5.9 darin. [S] https://www.nvidia.com/en-us/drivers/details/288953/ (Seite selbst lieferte nur Platzhalter)
- Release Notes 5.9: empfohlen Visual Studio 2026, Minimum VS 2022 17.14; MSVC empfohlen 14.50, Minimum 14.38; Windows SDK Standard 10.0.26100.0, Minimum 10.0.22621.0; .NET 10.0 für VS 2026. [B] https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes
- VS-Einrichtungsseite: VS 2022 ab 17.14 oder VS 2026 ab 18.0; MSVC Minimum 14.44.35211, empfohlen 14.50.35723 oder neuer; **14.51 wird nicht unterstützt**; ab VS 18.10 zusätzlich Komponente `Microsoft.VisualStudio.Component.VC.14.50.18.0.x86.x64` installieren. Workload "Game development with C++", dazu "Desktop development with C++" und .NET-Desktop-Entwicklung. [B] https://dev.epicgames.com/documentation/unreal-engine/setting-up-visual-studio-development-environment-for-cplusplus-projects-in-unreal-engine
- Widerspruch beim MSVC-Minimum: 14.38 (Release Notes) gegen 14.44 (Einrichtungsseite). Sicher ist der 14.50-Toolset.

### 3. Installationsweg
- Offiziell: Epic Games Launcher installieren, anmelden, Tab Library, Engine-Version hinzufügen, EULA und Preisoptionen akzeptieren, Ort wählen, Install. [B] https://dev.epicgames.com/documentation/unreal-engine/install-unreal-engine
- Anmeldung ist Pflicht. Neues Konto verlangt Zustimmung zu ToS und Store-EULA sowie E-Mail-Bestätigung. [B] gleiche URL
- Der Launcher selbst ist laut Drittquellen still installierbar (MSI `/qn` bzw. winget `EpicGames.EpicGamesLauncher`). [S] https://silentinstallhq.com/epic-games-launcher-silent-install-how-to-guide/ und https://winget.tech/app/epic-games-launcher .
- Für die Engine selbst gibt es einen Offline-Installer mit stiller Installation (`msiexec /i UnrealEngineInstaller.msi /qn /l+ "log" /norestart`, Schalter u. a. ENGINE_SYMBOLS_CHECKED, ENGINE_SOURCE_CHECKED, ENGINE_TEMPLATES_CHECKED, ENGINE_STARTER_CHECKED, INSTALLLOCATION). Er ist **nur für Organisations-Administratoren im Developer Portal** mit gekauften Seats oder Freigabe. Für Privatnutzer also nicht nutzbar. [B] https://dev.epicgames.com/documentation/unreal-engine/offline-installer-of-unreal-engine
- Skriptbarer Umweg: Quellcode. Ab 5.9 ist das GitHub-Repo öffentlich, ohne Verknüpfung von Epic- und GitHub-Konto; 5.8 und älter brauchen die Verknüpfung. Selbstbau nötig. [S] https://dev.epicgames.com/documentation/unreal-engine/downloading-source-code-in-unreal-engine . Die genaue Repo-URL ist im Forum uneinheitlich (UnrealEngine/UnrealEngine gegen EpicGames/UnrealEngine). [B] Release-Thread
- Mensch muss selbst: Epic-Konto anlegen, E-Mail bestätigen, anmelden, EULA akzeptieren. UAC-Bestätigung beim Installer ist zu erwarten [A].

### 4. Bekannte Fehler; 5.9 oder 5.8.x
Offiziell bei 5.9 (Release-Thread, [B]): UE-419831 (iOS-Web-Export) und das Launcher-Komponenten-Problem.

Nutzerberichte zu 5.9.0, von Epic nicht bestätigt:
- Flackernde Meshes beim Sichtbarkeitswechsel (Forward Renderer), kaputte Blattschatten, Raytracing angeblich langsamer als 5.8. [B] Release-Thread
- MetaHuman Creator: etwa 1 GiB zusätzlicher VRAM je Öffnen (RTX 5080), kein Fix. [B] https://forums.unrealengine.com/t/ue-5-9-0-metahuman-creator-retains-about-1-gib-of-additional-dedicated-gpu-memory-per-reopen/2885142
- `AnimBank.SequenceTransformBuffer`-Pufferleck und Use-After-Free mit GPU-Hänger/Absturz bei Renderstate-Neuaufbau (5.8 bis 5.9.0, nicht im Spiel getestet): `UnregisterAnimBank` gibt fehlerhaft `Mapping->BufferAllocation.Count` statt `Sequence->BufferAllocation.Count` frei (berichtigt 29.12.2026, Quelltext 5.9.0: AnimBankTransformProvider.cpp:219; https://forums.unrealengine.com/t/ue-5-8-5-9-animbank-wind-buffer-leak-and-crash-on-render-state-rebuild/2885751), sowie PCG-Use-after-free im Editor, ohne Antworten. [S] https://forums.unrealengine.com/c/general/issues-and-bug-reporting-unreal-engine/243

Landschaft, Vegetation, Wasser:
- Nanite Foliage ist auch in der 5.9-Doku experimentell, Dynamic Wind ebenso (nur globale Windrichtung, keine Kollision). [B] https://dev.epicgames.com/documentation/unreal-engine/nanite-foliage
- 5.8 und 5.8.1: gepackte Builds mit PVE/Nanite-Foliage-Meshes stürzen ab (UE-386321); Fix-Stand widersprüchlich (angeblich "Fixed", Ziel 5.8.2), für 5.9 unbestätigt. [B] https://forums.unrealengine.com/t/procedural-vegetation-nanite-foliage-meshes-crash-packaged-project/2730886
- 5.9 behebt laut Release Notes mehrere Landscape-Fehler (Snap-Bereiche, Gras-Flackern in PIE, Absturz durch Streaming-Race, Assert beim Entfernen eines Levels, verlorene Target Layers). [B] Release Notes (nur teilweise gelesen)
- Wasser: keine 5.9-spezifischen Fehlerberichte gefunden. Die Water-System-Seite nennt keinen Reifegrad; das Plugin selbst führt in 5.9.0 Version `0.1`, `IsExperimentalVersion: true`, `EnabledByDefault: false` (berichtigt 29.12.2026, Quelltext 5.9.0: Water.uplugin:4,13,15). [B] https://dev.epicgames.com/documentation/unreal-engine/water-system-in-unreal-engine . Ältere Forenberichte: Landscape_WaterBrush macht Probleme in großen Welten. [S] https://forums.unrealengine.com/t/does-the-water-still-crash-the-editor-in-big-worlds/1293385

RTX 5090:
- 5.7.4 und 5.8: Hard-Crash bei PIE ohne Log berichtet (5.6 lief). [S] https://forums.unrealengine.com/t/pie-pc-hard-crash-5-7-and-above/2733801
- Ältere Treiber 576.xx machten auf RTX 50 Probleme. [S] https://forums.unrealengine.com/t/known-issues-with-rtx-5000-series-gpus/2619821

5.8.4 offen: PCG-Editor-Paint-Tool aktualisiert nicht live (UE-401568); Nutzer melden etwa 3 GB mehr RAM, Mutable-Modul lädt nicht, StateTree-Assert. [B] https://forums.unrealengine.com/t/5-8-4-hotfix-released/2842775

Bewertung [A]: Kein Beleg, dass 5.8.4 für diesen Fall klar sicherer ist. 5.9.0 ist zwei Wochen alt und ohne Hotfix. Für ein neues privates Projekt ist 5.9.0 vertretbar (früh einen gepackten Build mit Vegetation testen); wer Stabilität höher gewichtet, nimmt 5.8.4 oder wartet auf 5.9.1. Ein Projekt von 5.9 lässt sich nicht einfach auf 5.8 zurückführen (allgemeines Engine-Wissen, hier nicht belegt).

### 5. Lizenz
- Spiele: 5 % Royalty erst ab 1 Mio. USD Brutto-Lebenszeitumsatz je Produkt; 3,5 % bei berechtigten "Launch Everywhere with Epic"-Veröffentlichungen. In 5.9 unverändert. [S] https://www.unrealengine.com/news/whats-changing-in-the-unreal-engine-eula-with-5-9 ; [D] https://www.gamingonlinux.com/2026/12/epic-games-get-more-generous-with-the-new-unreal-engine-5-9-eula/
- Seat-Lizenz erst ab 10 Mio. USD Umsatz (12 Monate, Konzern); lineare Inhalte ohne Seat. Privat also kostenlos (Folgerung). [D] gamingonlinux (oben) und https://indietooling.com/posts/unreal-5-9-eula-source
- Quartale mit weniger als 10.000 USD Produktumsatz sind laut EULA-Auszug ausgenommen (keine Freibetragsregel). [S] https://www.unrealengine.com/eula/unreal (Fassung nicht geprüft)
- Umsatz aus dem Epic Games Store ist von der Royalty ausgenommen. [S] https://www.unrealengine.com/blog/we-are-updating-unreal-engine-twinmotion-and-realitycapture-pricing-in-late-april
- Vor dem Release das "Release Form" ausfüllen (laut Portal-Hinweis; seit EULA-Update 20 keine Bedingung mehr für die 1-Mio.-Ausnahme). [S] https://www.unrealengine.com/eula-change-log/unreal
- Seit 10.12.2026 neue EULA: Engine-Quellcode darf öffentlich weitergegeben werden (mit EULA, ohne Zusatzbeschränkungen, Forks kennzeichnen). Änderungslog nennt auch eine breitere royaltypflichtige Umsatzbasis. [S] https://www.unrealengine.com/eula-change-log/unreal

Offen:
- Exakte Download- und Installationsgröße von 5.9 und Größe der Debug-Symbole. Im Launcher-Dialog ablesen.
- Von Epic für 5.9 empfohlene NVIDIA-Treiberversion; Stabilität von 621.47 mit 5.9.
- Termin und Inhalt von 5.9.1.
- Vollständige "Known Issues" aus den 5.9 Release Notes (letzte etwa 19.000 von 219.000 Zeichen ergaben keine; Abschnitt nicht gefunden).
- Ob UE-386321 in 5.8.4 oder 5.9 wirklich behoben ist.
- Volltext der EULA vom 10.12.2026. www.unrealengine.com verweigerte das Lesen (HTTP 403), Lizenzangaben daraus stammen nur aus Suchauszügen. Ob "Launch Everywhere"-Bedingungen umgebaut wurden, ist unklar.
- Ein offizieller unbeaufsichtigter Engine-Installationsweg für Privatnutzer wurde nicht gefunden (auch nicht über Legendary belegt).
- Ob ein C++-Plugin vorgebaut werden kann oder das Projekt ein C++-Projekt sein muss: nicht recherchiert.

## 2. MCP-Steuerung und Unreal Canvas

### 1. Version, Erweiterungen in 5.9, Status
- Der offizielle MCP-Server ("Unreal MCP", Plugin-Kennung `ModelContextProtocol`) ist in 5.8 dokumentiert [MCP58]; Epics 5.8-Ankündigung nennt ihn ein experimentelles MCP-Plugin: https://www.unrealengine.com/news/unreal-engine-5-8-is-now-available (nur Suchausschnitt).
- Status in 5.9 weiterhin **Experimental**: APIs und Datenformate können sich ändern [MCP59], [F59].
- 5.9 wurde am 10.12.2026 angekündigt [F59].
- Neu in 5.9:
  - Startet automatisch mit dem Editor, hält Sitzungen über Neustarts [F59]; "Auto Start Server" steht standardmäßig auf true [MCP59]. Zu den Neustarts siehe die offenen Punkte unten.
  - Agenten sehen Viewport-Screenshots; erweiterte Toolsets für Rendern, Profiling, Debugging, Gameplay-Tests, Levelbau [F59].
  - "Production Toolsets" (Experimental): Source Control, World Partition/Data Layers, Game Features, Input, Navigation, MetaSounds, Texture Graphs, Media, Editor-Datenspeicher [RN59].
  - PerfToolset und separater Unreal-Insights-MCP-Server (Experimental) [RN59].
  - FabToolset [RN59]; Python-Scripting stark erweitert, Python 3.13.17; lange Operationen können per await abgewartet werden [RN59].
  - SSE-Fortschritt für `tools/call` (API-Änderung: Clients mit Progress-Token und `text/event-stream` bekommen Stream statt JSON) [RN59].
  - Externe Agenten (Claude Code, Codex, Cursor, OpenCode, Antigravity, Custom) im Unreal-Assistant-Panel per Agent Client Protocol [ACP], [RN59].
  - Vier statt drei Meta-Tools: `list_toolsets`, `describe_toolsets`, `describe_tools`, `call_tool` [MCP59]. 5.8: `list_toolsets`, `describe_toolset`, `call_tool` [MCP58]. **Das Plugin 3.1.1 beschreibt noch den 5.8-Stand** [PLUG].

### 2. Toolsets
- Werkzeuge kommen aus der Toolset Registry; `All Toolsets` lädt alle Standard-Toolsets, einzeln aktivierbar [MCP59]. Verbindlich ist nur `list_toolsets` im eigenen Editor: Epic veröffentlicht keine vollständige Liste (auf [MCP59] nur Beispiele).
- Katalog 5.8.0 (52 Toolsets, Auszug) [CAT]: EditorAppToolset, LogsToolset, SceneTools, ActorTools, AssetTools, ObjectTools, PrimitiveTools, MaterialTools (22), MaterialInstanceTools (13), StaticMeshTools, TextureTools, BlueprintTools, PCGToolset (30), PCGSpatialToolset, Niagara, Sequencer, UMG, ProgrammaticToolset, AgentSkillToolset.

Je Thema:
- **Landschaft formen:** Kein Landschafts-Toolset gefunden, weder im 5.8-Katalog [CAT] noch in der 5.9-Liste der neuen Toolsets [RN59]; ein 5.8-Anwender meldet ausdrücklich "No landscape toolset" (Sculpt, Paint, Layer, Foliage nur über Blueprint/Python) [FB]. 5.9 bringt `ULandscapeEditorSubsystem`: Python-API für Edit Layers (anlegen, umbenennen, löschen, verschieben, sperren, Heightmap/Weightmap-Alpha) [RN59]. Das ist keine belegte Sculpt-API.
- **PCG (inkl. Vegetation):** `PCGToolset`-Plugin aktivieren; Skill `Skill_PCGGraphGeneration` zuerst lesen lassen (Streuen von Vegetation, Städte, Straßen). Weitere Skills: BiomeCore, BiomeCoreRefinement, MeshPartition (Mesh Terrain), InstancingOnMeshActor, ShapeGrammar, AssetZoo, InstantLevelOperations. Data View liest Punktdaten eines Knotens; Knoten in Schleifen nicht unterstützt [PCG].
- **Foliage-Werkzeug (Painting):** kein Toolset belegt [CAT], [FB].
- **Materialien:** MaterialTools und MaterialInstanceTools [CAT]; C++-Toolset `EditorToolset.MaterialInstanceToolset` [MCP59].
- **Licht/Nebel/Wasser:** kein eigenes Toolset belegt [CAT]. Licht geht über allgemeine Actor-/Objektwerkzeuge; Epics Beispielprompt "Add a point light above the selected actor and make it warm white" [MCP59]. Für Nebel und Wasser keine Epic-Aussage gefunden; naheliegender Weg wäre `execute_python` (ungeprüft).
- **Python:** 5.9: Toolset `PythonScriptingTools` in EditorToolset mit `execute_python` (Zugriffsart Execute), `search_symbols`, `get_symbol`, `grep_stubs`, `read_me` (einmal je Gespräch). Voraussetzung "Python Editor Script Plugin". Imports nur auf oberster Ebene, keine Star-Imports; Rückgabe = letzter Ausdruck; `print` landet im Output Log (LogPython), nicht im Ergebnis; andere Werkzeuge per `await call_tool(name, ...)` [PY].
  - Ältere Fassung: `ProgrammaticToolset.execute_tool_script`, Sandbox nur für Werkzeugaufrufe [CAT], [PLUG]. In UEFN 44.00 abgeschafft zugunsten `execute_python` [UEFN44].
- **Viewport-Bild:** `EditorToolset.EditorAppToolset.CaptureViewport`; in 5.8.3 müssen die "optionalen" `captureTransform` und `annotations` als explizites `null` übergeben werden: https://github.com/EpicGames/unreal-engine-skills-for-claude-code-plugin/issues/7 . Rückgabe Base64-PNG mit 1,5 bis 2,6 Mio. Zeichen, Editor-Icons bleiben sichtbar [FB]. PIE-Bild mit HUD: `SceneCaptureToolset.CaptureGameViewport` (braucht `world` und `maxResolution`) [SK59]. "Dump Media To Disk" schreibt Bilder nach `Saved/ModelContextProtocol/` [MCP59]. Neu: Doodle-Plugin zum Einzeichnen im Viewport für Agenten [RN59].
- **Undo/Transaktionen:** Python: `with unreal.ScopedEditorTransaction("Name"):` bündelt Änderungen zu einem Undo-Eintrag; nicht alles ist rückgängig zu machen (z. B. Modellimport) [PYED]. "MCP edits are not always undoable", vorher speichern [PLUG]. In UEFN 44.00 hat jeder Tool-Aufruf einen eigenen Undo-Puffer [UEFN44]; für UE 5.9 nicht belegt. Kein eigenes Undo-Werkzeug belegt.
- **Speichern:** AssetTools-Speicherfunktionen (`save_assets`) [PLUG], [FB]; `ImportFile`-Werkzeuge haben `bReplaceExisting` und `bSave`, beide standardmäßig false [MCP59].
- **Fab:** FabToolset sucht, liest Details, durchsucht die eigene Bibliothek, lädt und installiert [RN59], [FAB]. Kann **nicht** kaufen, nicht in die Bibliothek übernehmen, nicht veröffentlichen; nicht akzeptierte EULA muss einmalig im Fab-Plugin bestätigt werden [FAB]. Die reine Fab Agent API kann keine UE-Formate installieren [FAB].

### 3. Einrichtung mit Claude Code unter Windows
1. Plugins: Unreal MCP (`ModelContextProtocol`) und `AllToolsets` sind in 5.9.0 standardmäßig aktiv (`EnabledByDefault: true`, manuelles Aktivieren nicht mehr nötig; berichtigt 29.12.2026, Quelltext 5.9.0: ModelContextProtocol.uplugin:18, AllToolsets.uplugin:11); Toolset Registry kommt automatisch [MCP59]. `.uproject`: `{"Name":"AllToolsets","Enabled":true}` (und `ModelContextProtocol`) [PLUG].
2. Server: `http://127.0.0.1:8000/mcp`, Port und Pfad in Editor Preferences > Agentic Workflows > Model Context Protocol. Konsole: `ModelContextProtocol.StartServer [port]`, `StopServer`, `RefreshTools`. Flags: `-ModelContextProtocolStartServer`, `-ModelContextProtocolPort=N` [MCP59].
3. `.mcp.json`: `ModelContextProtocol.GenerateClientConfig ClaudeCode`; liegt bei Launcher-Builds im Projektordner, bei Source-Builds im Engine-Stamm [MCP59]. Von Hand [PLUG]:
   ```json
   {"mcpServers":{"unreal-mcp":{"type":"http","url":"http://127.0.0.1:8000/mcp"}}}
   ```
4. Claude Code **nach** dem Editorstart aus dem Ordner mit `.mcp.json` starten; bei Bedarf neu verbinden [MCP59].
5. Autostart per Datei (5.8-Weg): `<Projekt>/Saved/Config/WindowsEditor/EditorPerProjectUserSettings.ini`, `[/Script/ModelContextProtocolEngine.ModelContextProtocolSettings]`, `bAutoStartServer=True` [PLUG].
6. Plugin: `/plugin install unreal-engine-skills-for-claude-code@claude-plugins-official`; Hook braucht Git Bash oder WSL [PLUG].
7. **Proxy** (optional, Client-Sitzung überlebt Editorneustarts): `Engine/Plugins/Experimental/ModelContextProtocol/Extras/Proxy` ist im Launcher-Build 5.9.0 vorhanden (berichtigt 29.12.2026, Quelltext 5.9.0: Engine/Plugins/Experimental/ModelContextProtocol/Extras/Proxy) [PLUG]:
   `.\Bin\Win64\unreal_mcp_proxy.exe --mcp-json "C:\Pfad\.mcp.json" install` (Rückbau: `uninstall`). Zwischengespeicherte Werkzeuge beweisen nicht, dass der Editor erreichbar ist [PLUG]. [MCP59] erwähnt den Proxy nicht.
8. Mehrere Editoren: je eigener Port und eigener Eintragsname [MCP59].
9. Alternative im Editor: Unreal-Assistant-Panel, `npm install -g @agentclientprotocol/claude-agent-acp`, `claude-agent-acp --cli auth login`, keine Config-Datei nötig; Pakete ohne den Scope `@agentclientprotocol/` stammen von anderen Herausgebern [ACP].
10. Lange Aufrufe: Claude Code bricht nach etwa 120 s ab; Progress-Token nutzen oder Arbeit aufteilen [MCP59].

**Sicherheit**
- Keine Authentifizierung; jeder lokale Prozess (und Browserseiten von erlaubten Origins) kann die Werkzeuge aufrufen. Nur Loopback; `DefaultBindAddress=any` und zusätzliche Origins vermeiden [MCP59].
- Python-Ausführung = beliebiger Code im Editor mit Vollzugriff auf Projekt und Platte; `--dangerously-skip-permissions` bei geladenem Plugin vermeiden; vor MCP-Sitzungen committen [PLUG]. `execute_python` hat laut UEFN-Doku keine Sicherheitsprüfungen und friert den Editor bis zum Ende ein [UEFN-PY].
- Auch Cooked/Shipping-Builds können den Server hosten; nur `AIRuntimeCallable`-Werkzeuge sind dann verfügbar [MCP59].

### 4. Grenzen und Verhalten während PIE
- Aufrufe laufen nacheinander auf dem Game Thread; nicht überlappend senden [MCP59].
- Nur Streamable HTTP/SSE, kein stdio/WebSocket; keine Prompts; Live Coding registriert keine neuen UFUNCTIONs (Neustart nötig) [MCP59].
- Läuft im Editorprozess: stürzt der Editor ab, ist der Server weg (Gateway zeigt nur HTTP 502): https://forums.unrealengine.com/t/unreal-mcp-in-5-8-cause-an-unreal-automation-crash-hidden-behind-http-502-code/2735582
- **PIE:** [MCP59] behandelt PIE nicht. Belegt: Editor-only-Werkzeuge (besonders Asset-Erzeugung) verhalten sich anders, PIE prüfen und stoppen [PLUG]; `save_assets` meldet Erfolg, speichert aber nicht, manche Assets werden schreibgeschützt (5.8) [FB]; Level-Änderungen scheitern still, Spawns können `None` liefern, keine fremde PIE-Sitzung stoppen (5.9.0) [SK59]. `StartPIE`/`StopPIE` existieren im EditorAppToolset [SK59], [FB]. Python ist kein Gameplay-Skripting und in laufenden Spielen (auch PIE) nicht verfügbar [PYED].
- Weitere Fehler siehe Bug-Almanach, Abschnitt 2.

### 5. "Unreal Canvas"
- Offizielles, **experimentelles** Epic-Werkzeug in 5.9: kartenbasierte generative Arbeitsfläche für Bilder, Videos, Meshes u. a. mit eigenen Agenten; im Editor oder als eigene "Unreal Canvas App" [RN59]. Also kein Landschafts- oder Levelbau-Automat und nicht das UMG "Canvas Panel" oder das Canvas-Asset [CAN-O].
- Kann: Text/Bild/Szene zu Bild, Video, 3D-Modell; Viewport-Renderings, Render-Passes, Assets und räumliche Annotationen aus UE übernehmen; Mesh/Bild/Gaussian-Splat importieren und ins Level setzen; Graphen, Batch, Cutout-Actors, Auto-Rig [CAN-O].
- Technik: Plugin "Unreal Canvas Bridge" aktivieren; zieht Spatial Annotations, Canvas Graph, Unreal MCP, Python usw. mit; lokaler Server; lokale Modelle (SAM 2.1, Depth Anything 3) ca. 1,8 GB; Import standardmäßig nach `/Game/Merlin` [CAN-O], [CAN-S].
- Voraussetzungen: NVIDIA-GPU mit mindestens 8 GB VRAM, eigener API-Schlüssel (Pre-Release-Builds: fal.ai, Scenario, Luma, World Labs, lokale Modelle), optional Claude Code oder Codex [CAN-S]. Die Anleitung spricht noch von "5.9 Preview".
- **Kosten:** Epic liefert und subventioniert keine Modelle/Agenten; Generierung läuft nicht über Epic-Dienste [RN59]. Jeder Anbieter rechnet selbst ab; Batch und Re-run lösen neue kostenpflichtige Aufrufe aus; lokale Verarbeitung ohne Anbietergebühr [CAN-O], [CAN-S].
- Quick Render nutzt standardmäßig PIE (Level-Logik läuft dabei) [CAN-O].
- UEFN-Canvas ist eine getrennte Ausprägung (laut Suchausschnitt mit eingebauten Modellen): https://dev.epicgames.com/documentation/fortnite/uefn-canvas-in-fortnite?lang=en-US

### 6. Alternative Steuerwege
- **Eigene Python-Toolsets** (erster Weg, wenn etwas fehlt, z. B. Landschaft/Wasser): Modul in `<Plugin>/Content/Python`, Klasse von `unreal.ToolsetDefinition`, `@toolset_registry.tool_call(mode=...)` + `@staticmethod`, Registrierung in `init_unreal.py`, dann `ModelContextProtocol.RefreshTools` und neu verbinden [PY]. Zusätzlich Skills als `SKILL.md` in `<Projekt>/Skills/` [MCP59]. Claude-Skill `create-toolset` [PLUG].
- **Python Remote Execution:** Project Settings > Python > "Enable Remote Execution"; UDP-Multicast, Bind-Adresse, TTL (0 = nur lokaler Rechner, 1 = Subnetz) [PYSET]. Epics Seite nennt keine Standardwerte.
- **Remote Control API** (Beta): Plugin aktivieren, `WebControl.StartServer`, HTTP-Port 30010, Autostart `WebControl.EnableServerOnStartup` (gilt auch für PIE und `-game`), `PUT /remote/object/property` und `/remote/object/call`; standardmäßig nur 127.0.0.1, nicht ins Internet stellen [RC]. WebSocket 30020 [RCWS].
- **Editor Utility Widgets** (Beta): UMG-Werkzeugfenster im Editor, per "Run Editor Utility Widget" [EUW]; Bedienoberfläche für Menschen, kein externer Steuerkanal [A].
- **Drittserver** (nicht geprüft), mit beanspruchter Landschaft/Foliage-Abdeckung: https://github.com/db-lyon/ue-mcp , https://github.com/kevinpbuckley/VibeUE , https://github.com/ChiR24/Unreal_mcp ; Zusatz-Toolset für Landschaft (5.8): https://github.com/X-RAY-1/LandscapeMCP

Offen und widersprüchlich:
- Exaktes Veröffentlichungsdatum von 5.8 (Quellen nennen 17. oder 23.06.2026, kein Primärbeleg gelesen).
- Vollständige Toolset- und Werkzeugliste von 5.9: nicht veröffentlicht; im Editor per `list_toolsets`/`describe_toolsets` ermitteln.
- Ob `execute_python` in 5.9 Landschaft sculpten/bemalen und Foliage malen kann: nicht belegt.
- Ob `ProgrammaticToolset` in Standard-UE 5.9 noch existiert: geklärt — in Standard-UE 5.9.0 nicht mehr vorhanden (berichtigt 29.12.2026, Quelltext 5.9.0: Engine/Plugins/Experimental/Toolsets/).
- Ob All Toolsets in 5.9 final standardmäßig an ist: geklärt — in 5.9.0 final ab Werk aktiv (`EnabledByDefault: true`; berichtigt 29.12.2026, Quelltext 5.9.0: AllToolsets.uplugin:11).
- Widerspruch [PCG] ("disabled by default, server doesn't start on its own") gegen [MCP59] (an, Autostart true): [PCG] wirkt veraltet.
- Widerspruch [F59] (Sitzungen überleben Neustarts) gegen [MCP59] ("Clients must reconnect" nach Neustart).
- Ob der Proxy in Launcher-Builds 5.9 enthalten ist: geklärt — im Launcher-Build 5.9.0 vorhanden (berichtigt 29.12.2026, Quelltext 5.9.0: Engine/Plugins/Experimental/ModelContextProtocol/Extras/Proxy).
- Verhalten während PIE: keine offizielle Aussage.
- Lizenz-/Nutzungsgebühr für Canvas selbst: nichts ausdrücklich gefunden; ebenso keine Aussage zu Rechten am generierten Inhalt (nur Hinweis, selbst rechtlich zu prüfen [CAN-O]).
- Keine bestätigten 5.9-final-MCP-Abstürze gefunden (5.9 ist erst 15 Tage alt; Forenseiten nur teilweise gelesen).

Eigene Erfahrung mit 5.9.0:
- Synchrone Skripte laufen in einer Undo-Transaktion und lassen den Speicher wachsen; erste Anweisung `await asyncio.sleep(0)`.
- `execute_python` lehnt Importe innerhalb von Funktionen ab (`python_scripting.py:87-105`). Das Argument heißt `script`, nicht `code`.
- Welt-Subsysteme holt `unreal.get_world_subsystem(welt, Klasse)`; `SubsystemBlueprintLibrary.get_world_subsystem` ist nicht freigegeben.
- Bricht der Client wegen Zeitlimit ab, läuft das Skript weiter. Schritte wiederholbar bauen und danach zählen.
- Assets ohne passende Python-Funktion über `import_text`, `set_editor_property` auf ganze Strukturen oder Arrays setzen, nie Elemente an Ort und Stelle ändern.

## 3. Spracheingabe und Sprachsteuerung

### 1. Claude Code /voice
- `/voice` diktiert live in die Eingabezeile der CLI. Aufruf `/voice hold`, `/voice tap`, `/voice off`. [B] https://code.claude.com/docs/en/voice-dictation
- Die Audiodaten gehen an Anthropic-Server, es wird nicht lokal verarbeitet. Nötig sind ein claude.ai-Konto und ein lokales Mikrofon. Mit API-Schlüssel, Bedrock usw. geht es nicht, auch nicht in SSH- oder Cloud-Sitzungen. [B] ebd.
- Die Transkription verbraucht keine Nachrichten oder Tokens und zählt nicht gegen die `/usage`-Limits. Ein Claude-Abo ist Voraussetzung (Fehlertext „/voice needs a Claude subscription“). [B] ebd.
- Windows nativ wird unterstützt (eingebautes Aufnahmemodul). Mikrofonfreigabe für Desktop-Apps nötig. [B] ebd.
- Deutsch (`de`) wird unterstützt, gesteuert über die Einstellung `language` (z. B. `"language": "german"` bzw. `de`). Ohne Einstellung wird Englisch diktiert. [B] ebd.
- Halten-Modus (Vorgabe): Leertaste halten, kurze Anlaufzeit, loslassen. Ohne `voice.autoSubmit: true` muss man Enter drücken. Automatisch gesendet wird nur ab **drei Wörtern**. [B] ebd.
- Antipp-Modus: Leertaste antippen (Start nur bei leerer Eingabe), erneut antippen sendet, ebenfalls erst ab drei Wörtern. Selbststopp nach 60 s ohne erkannte Wörter oder nach 10 Minuten, dann wird nicht gesendet. [B] ebd.
- [A] Kurzbefehle wie „weniger Bäume“ (2 Wörter) werden nicht automatisch gesendet.
- Taste umlegbar in `~/.claude/keybindings.json` (`voice:pushToTalk`, z. B. `meta+k`), Kontext `Chat`. Manche Tasten (Feststelltaste) sind im Terminal nicht belegbar. [B] ebd.
- [A] Die Taste wirkt nur im fokussierten Claude-Code-Terminal, nicht global aus dem Unreal-Fenster. Ein Aktivierungswort oder freihändiger Start ist nicht dokumentiert. `/voice` ist damit nicht freihändig.
- Kosten: kein Zusatzpreis, aber Abo nötig, also nicht „kostenlos“ ohne Abo. [A]

### 2. Claude Code per Skript
- `claude -p "…"`; `--output-format text|json|stream-json`; `--continue` bzw. `--resume <session-id>` (auch aus anderem Verzeichnis). [B] https://code.claude.com/docs/en/headless
- Dauerhafte Sitzung über die CLI: `claude -p --input-format stream-json --output-format stream-json --verbose` (optional `--include-partial-messages`, `--replay-user-messages`). [B] https://code.claude.com/docs/en/cli-reference
- Agent SDK (Python/TypeScript): „Streaming input“ hält eine Sitzung offen, mehrere Nachrichten, `interrupt()` möglich. Python `ClaudeSDKClient`. [B] https://code.claude.com/docs/en/agent-sdk/streaming-vs-single-mode
- TypeScript `startup()` wärmt den CLI-Unterprozess vor, damit der erste `query()` keine Startkosten trägt. Keine Latenzzahlen dokumentiert. [B] https://code.claude.com/docs/en/agent-sdk/typescript
- Nachrichten während laufender Werkzeugaufrufe erreichen Claude erst danach. [B] https://code.claude.com/docs/en/agent-sdk/streaming-vs-single-mode
- `--bare` startet schneller (ohne Hooks, Skills, MCP-Autosuche, CLAUDE.md), **nutzt aber nicht den Abo-Login** und liest `CLAUDE_CODE_OAUTH_TOKEN` nicht. Laut Doku soll `--bare` künftig Vorgabe für `-p` werden. [B] https://code.claude.com/docs/en/headless
- Ab v2.1.302 starten `claude -p`-Läufe ohne gesetzten Modus in „Manual“: genehmigungspflichtige Aufrufe werden abgelehnt. Also `--allowedTools` oder `--permission-mode` setzen. [B] ebd.
- Abo statt API-Schlüssel: Agent SDK, `claude -p` und Drittanbieter-Apps zehren bei Anmeldung mit dem Claude-Plan weiter vom Abo-Limit. Die für den 15.06.2026 angekündigte Umstellung wurde pausiert. Seit 07.10.2026 haben Max, Ultra und Team monatliche API-Guthaben, die nur mit API-Schlüssel der verknüpften Console-Organisation gelten. [B] https://support.claude.com/en/articles/15036540-use-the-claude-agent-sdk-with-your-claude-plan
- Regeln: Drittentwickler dürfen ohne Genehmigung weder claude.ai-Login anbieten noch Anfragen über Abo-Zugangsdaten ihrer Nutzer leiten. Erlaubt bleibt, dass sich ein Endnutzer im unveränderten Claude-Code-Binary mit eigenem Abo anmeldet. Limits setzen „ordinary, individual usage“ voraus. [B] https://code.claude.com/docs/en/legal-and-compliance und https://code.claude.com/docs/en/agent-sdk/overview
- Langlebiges Token: `claude setup-token` (1 Jahr) als `CLAUDE_CODE_OAUTH_TOKEN`. Rangfolge: `ANTHROPIC_API_KEY` steht vor dem Abo und wird in `-p` immer genutzt, wenn gesetzt. [B] https://code.claude.com/docs/en/authentication
- Startzeit/Antwortzeit: in der gelesenen offiziellen Doku keine Zahlen. [S, unbestätigt] Ein Drittprojekt nennt bei offenem Prozess Zug 1 ≈ 7,4 s, ab Zug 2 ≈ 4 s, erstes Textstück ≈ 2,2 s: https://spotcircuit.github.io/rebar-wiki-site/patterns/persistent-claude-session. Ein gespiegeltes Issue nennt Sekunden an Kaltstart, v. a. durch Hooks: https://claudeissues.com/issue/43655-feature-add-fast-flag-for-minimal-cli-boot-in-p-print-mode

### 3. Lokale Spracherkennung
**Whisper large-v3-turbo / faster-whisper**
- Turbo: MIT, Decoder von 32 auf 4 Schichten gekürzt, deutlich schneller bei leicht schlechterer Qualität; kann halluzinieren und Text wiederholen. [B] https://huggingface.co/openai/whisper-large-v3-turbo
- faster-whisper: MIT; CUDA 12 mit cuBLAS und cuDNN 9; Silero-VAD eingebaut (`vad_filter`, entfernt standardmäßig Stille über 2 s, per `vad_parameters` z. B. 500 ms). README misst nur large-v2 (RTX 3070 Ti: int8 2926 MB, fp16 4525 MB). [B] https://github.com/SYSTRAN/faster-whisper
- Turbo auf RTX 2080 Ti: int8 ≈ 1545 MB, fp16 ≈ 2537 MB VRAM. [S] https://huggingface.co/deepdml/faster-whisper-large-v3-turbo-ct2/discussions/3
- Turbo auf RTX 5090, float16: Spitze 2592 MiB VRAM (fremdes Audit, Sprache nicht genannt). [S] https://github.com/fvanevski/nemovox/issues/159

**NVIDIA Parakeet TDT 0.6B v3**
- CC-BY-4.0, kommerziell und privat nutzbar; 25 Sprachen inkl. Deutsch mit automatischer Erkennung, Satzzeichen und Großschreibung. [B] https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3
- Deutsch WER 5,04 % (FLEURS), 4,84 % (CoVoST), ohne Zeichensetzung/Großschreibung gerechnet. Mindestens 2 GB RAM zum Laden. [B] ebd.
- Offiziell nennt die Modellkarte nur Linux (NeMo). Für Windows: `onnx-asr` (MIT) mit CUDA/TensorRT oder DirectML, inkl. Silero-VAD; RTFx für v2/v3: 320 auf RTX 5070 Ti (TensorRT), 36 auf Ryzen 9800X3D (CPU). [B] https://github.com/istupakov/onnx-asr
- [A] Für 3 bis 10 s lange Befehle reicht sogar die CPU (RTFx 36), das schont den VRAM für Unreal. Auf dem Zielrechner messen.

**whisper.cpp**
- MIT, Windows unterstützt, CUDA über `-DGGML_CUDA=1`, Silero-VAD per `--vad`; „large“ ≈ 3,9 GB Speicher (keine eigene Turbo-Zeile). Beispiele `whisper-stream` und `whisper-command`. [B] https://github.com/ggml-org/whisper.cpp

**Sprechpausen (Silero VAD)**
- MIT (LICENSE-Datei geprüft), ~2 MB, < 1 ms je 30-ms-Stück auf einem CPU-Kern, 8/16 kHz. [B] https://github.com/snakers4/silero-vad

**Aktivierungswort**
- openWakeWord: Code Apache 2.0, mitgelieferte Modelle CC-BY-NC-SA 4.0, **nur Englisch**. [B] https://github.com/dscripka/openWakeWord
- Porcupine kann Deutsch ([S], Suchauszug aus https://github.com/Picovoice/porcupine), aber der Free Tier wurde laut zitierter Picovoice-Antwort zum 30.06.2026 abgeschaltet, Schlüssel deaktiviert. [S] https://community.home-assistant.io/t/fyi-picovoice-confirmed-free-tier-accesskeys-will-stop-working-after-june-30-2026/1012744
- Eigene deutsche Modelle: livekit-wakeword (https://github.com/livekit/livekit-wakeword), microWakeWord. Deutsche Qualität nicht belegt. [S]

### 4. Windows-Bordmittel
**Win+H (Spracheingabe)**
- Braucht Internet (Azure Speech), Mikrofon und Cursor in einem Textfeld. Deutsch wird unterstützt; „Automatische Zeichensetzung“ im Zahnrad. Stopp per „Diktieren stoppen“ oder Mikrofonknopf. [B] https://support.microsoft.com/en-us/windows/use-voice-typing-to-talk-instead-of-type-on-your-pc-fec94565-c4bd-329d-e59a-af033fa5689f
- Kein automatisches Absenden beschrieben, aber Sprachbefehl „Eingabetaste drücken“, „Drücke die Eingabetaste“, „Drücke Enter“. [B] https://support.microsoft.com/de-de/windows/use-voice-typing-to-talk-instead-of-type-on-your-pc-fec94565-c4bd-329d-e59a-af033fa5689f
- Erkennungsqualität Deutsch: keine belastbare Messung gefunden.

**Sprachzugriff (Voice Access) als freihändiger Weg**
- Ab Windows 11 22H2, Deutsch (Deutschland), nach einmaligem Sprachdownload offline. [B] https://support.microsoft.com/en-us/accessibility/windows/voice-access/set-up-voice-access
- Befehle: „<Elementname> klicken“, „Taste drücken <Taste>“, „Stummschalten“, „Stummschaltung aufheben“/„Sprachzugriff reaktivieren“. [B] https://support.microsoft.com/de-de/Accessibility/windows/voice-access/voice-access-command-list
- [A] Heißt der große Knopf z. B. „Sprechen“, kann man ihn per „Sprechen klicken“ ohne Hände auslösen. Ob Sprachzugriff und die eigene Aufnahme sich am Mikrofon stören oder mitdiktieren, ist offen.

### 5. Bauform
- `WS_EX_TOPMOST` hält ein Fenster oben; `WS_EX_NOACTIVATE` verhindert, dass es beim Klick den Vordergrund übernimmt. [B] https://learn.microsoft.com/en-us/windows/win32/winmsg/extended-window-styles
- `RegisterHotKey` ist systemweit, scheitert bei bereits belegter Kombination; Win-Kombinationen dem System vorbehalten, F12 dem Debugger; `MOD_NOREPEAT` gegen Autowiederholung. Meldet nur `WM_HOTKEY` (Drücken). [B] https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-registerhotkey
- Für „halten und loslassen“: `WH_KEYBOARD_LL`-Hook liefert KEYDOWN und KEYUP, braucht Nachrichtenschleife, wird bei zu langsamer Verarbeitung ab Windows 7 still entfernt (max. 1000 ms). Microsoft empfiehlt meist Raw Input. [B] https://learn.microsoft.com/en-us/windows/win32/winmsg/lowlevelkeyboardproc
- [A] Antippen-Start plus automatisches Ende durch Silero-VAD braucht nur `RegisterHotKey` und ist für Laien am einfachsten.
- Editor Utility Widget: Foren berichten, dass Tastatureingaben Widget-Fokus brauchen („Is Focusable“) und der Viewport den Fokus zurückholt. Eine Tastenbelegung für eigene Utility-Widgets ist nicht dokumentiert gefunden; es gibt eine Feature-Anfrage. [S] https://forums.unrealengine.com/t/ue-5-4-editor-utility-widget-docked-web-browser-input-focus-immediately-stolen-by-viewport/2682180 und https://forums.unrealengine.com/t/feature-request-editor-utility-widget-keybindings/2640938
- [A] Ein externes kleines Fenster ist für globale Taste, Mikrofon und lokale Modelle der einfachere Weg als ein Editor Utility Widget.
- Direktbefehle ohne KI: Remote Control API (Beta), Plugin aktivieren, `WebControl.StartServer` bzw. `WebControl.EnableServerOnStartup`, Port 30010, Bindung an 127.0.0.1. [B] https://dev.epicgames.com/documentation/unreal-engine/remote-control-quick-start-for-unreal-engine
- `PUT /remote/object/call` ruft jede Blueprint-aufrufbare Funktion eines geladenen Objekts auf; `generateTransaction` legt den Aufruf in die Rückgängig-Historie. [B] https://dev.epicgames.com/documentation/unreal-engine/remote-control-api-http-reference-for-unreal-engine
- Komplexe Wünsche: Epics „Unreal MCP“ (Experimental, gelesene Doku-Fassung 5.9): HTTP auf `http://127.0.0.1:8000/mcp`, „Generate Client Config“ für Claude Code, Werkzeugsätze separat aktivieren („All Toolsets“), keine Authentifizierung, Aufrufe laufen nacheinander im Game-Thread. [B] https://dev.epicgames.com/documentation/unreal-engine/unreal-mcp-in-unreal-editor
- [A] Ablauf: globale Taste/Knopf → Aufnahme → VAD-Ende → lokales STT → Text anzeigen → passt er auf eine kleine Befehlsliste („weniger/mehr Bäume“, „heller“, „rückgängig“), dann eigene Blueprint-Funktion über Port 30010, sonst an eine dauerhaft offene Claude-Sitzung (MCP auf Port 8000). Antwort und „arbeite…“-Zustand groß anzeigen, Abbrechen-Knopf = `interrupt()`.

Offen:
- Startzeit und Antwortzeit von `claude -p` bzw. offener Sitzung: keine offiziellen Zahlen; auf dem Zielrechner messen.
- Deutsche Erkennungsqualität und Latenz auf RTX 5090 (turbo gegen Parakeet v3) im direkten Vergleich: nicht belegt. Fachbegriffe/Eigennamen ebenfalls.
- VRAM-Bedarf von Parakeet v3 auf der GPU im Betrieb und Restspeicher neben Unreal: nicht belegt. large-v3 (nicht turbo) nicht primär belegt.
- Qualität der Anthropic-Transkription für Deutsch: keine Zahlen. Aktuelle Windows-/Deutsch-Fehler von `/voice`: gh-Suche nach „voice German/Deutsch“ ergab nichts Passendes (Suche nicht erschöpfend).
- Ob ein weitergegebenes Werkzeug, das Agent SDK oder `claude -p` mit dem Abo eines anderen Nutzers antreibt, zulässig ist: Wortlaut ist einschränkend; vor Weitergabe mit Anthropic klären. Reine Eigennutzung ist über das Abo-Limit ausdrücklich beschrieben.
- Globale Taste, wenn Unreal mit Administratorrechten läuft: nicht recherchiert belegt.
- Win+H: Verhalten bei Sprechpausen (Selbststopp) und deutsche Qualität nicht belegt.
- Sprachzugriff parallel zur eigenen Mikrofonaufnahme: nicht belegt.
- Unreal-Version des Ziels: Unreal MCP (Seite ohne Mindestversion); Drittquellen nennen 5.8.
- Deutsches Aktivierungswort kostenlos und zuverlässig: keine belegte fertige Lösung.

## Spieltest und Sprachtest ohne Mensch (erprobt 25.12.2026, 5.9.0)

- **Figur ohne Tastatur steuern:** `code/spieltest_unreal.py`. `StartPIE` über das EditorAppToolset, dann je Bild `add_movement_input` in einem `register_slate_post_tick_callback`; Spur aus Zeit, Ort, Fußhöhe, Tempo und Bewegungsart mitschreiben. Bilder über `SceneCaptureToolset.CaptureGameViewport` mit der Welt vom Typ PIE.
- `GameplayStatics.get_player_pawn` mit der Spielwelt aus `UnrealEditorSubsystem.get_game_world()`; versetzen mit `set_actor_location(ort, False, True)`, `teleport_to` gibt es in Python nicht.
- **Spracherkennung prüfen:** Windows-Stimme (System.Speech, 16 kHz, mono) spricht typische Sätze in WAV-Dateien, die echte Erkennung und der echte Satzversteher werten sie aus. 14 von 14 Sätzen richtig, 0,6 s je Satz, Laden 3 s (Parakeet v3, int8, CPU).
- **HLSL vorab prüfen:** Bauskript mit einem Ersatz für `unreal` ausführen, Custom-Knoten einsammeln und mit `dxc` übersetzen. Findet Tippfehler in Sekunden statt nach Minuten im Editor. Knotentypen, Ausgabearten und View-Felder im Ersatz mitpflegen.
- **Parameter Collection nur setzen, wenn Werte dazukommen:** `set_editor_property('scalar_parameters', …)` übersetzt jedes Material neu, das sie benutzt (hier 50 bis 100 s).

## Quellenschlüssel zu Abschnitt 2

Epic, direkt gelesen:
- [MCP59] https://dev.epicgames.com/documentation/unreal-engine/unreal-mcp-in-unreal-editor?lang=en-US
- [MCP58] https://dev.epicgames.com/documentation/unreal-engine/unreal-mcp-in-unreal-editor?application_version=5.8
- [RN59] https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes?lang=en-US
- [PY] https://dev.epicgames.com/documentation/unreal-engine/using-python-with-ai-agents-in-unreal-engine?lang=en-US
- [PYED] https://dev.epicgames.com/documentation/unreal-engine/scripting-the-unreal-editor-using-python?lang=en-US
- [PCG] https://dev.epicgames.com/documentation/unreal-engine/working-with-pcg-and-llms-using-unreal-mcp-in-unreal-engine
- [ACP] https://dev.epicgames.com/documentation/unreal-engine/run-external-ai-agents-in-the-unreal-assistant-panel-in-unreal-engine?lang=en-US
- [CAN-O] https://dev.epicgames.com/documentation/unreal-engine/unreal-canvas-overview-in-unreal-engine
- [CAN-S] https://dev.epicgames.com/documentation/unreal-engine/getting-started-with-unreal-canvas-in-unreal-engine
- [UEFN-PY] https://dev.epicgames.com/documentation/fortnite/python-scripting-with-uefn-mcp (UEFN, nicht Standard-UE)
- [UEFN44] https://dev.epicgames.com/documentation/fortnite/44-00-fortnite-ecosystem-updates-and-release-notes (UEFN)

Epic, über Zusammenfassungsdienst gelesen:
- [F59] https://forums.unrealengine.com/t/unreal-engine-5-9-released/2880274
- [PREV] https://forums.unrealengine.com/t/unreal-engine-5-9-megajam-preview/2852840
- [QFE] https://forums.unrealengine.com/t/current-available-quick-fix-solutions/2829
- [FAB] https://www.fab.com/o/news/fab-meets-your-ai-agent-search-and-install-assets-through-unreal-mcp
- [PYSET] https://dev.epicgames.com/documentation/unreal-engine/python-settings-in-the-unreal-engine-project-settings?lang=en-US
- [RC] https://dev.epicgames.com/documentation/en-us/unreal-engine/remote-control-quick-start-for-unreal-engine
- [RCWS] https://dev.epicgames.com/documentation/unreal-engine/remote-control-api-websocket-reference-for-unreal-engine?lang=en-US (nur Suchausschnitt)
- [EUW] https://dev.epicgames.com/documentation/unreal-engine/editor-utility-widgets-in-unreal-engine?lang=en-US

Epics Claude-Code-Plugin (lokale Kopie, Version 3.1.1, gelesen; Repo https://github.com/EpicGames/unreal-engine-skills-for-claude-code-plugin):
- [PLUG] README.md, skills/unreal-mcp/SKILL.md, references/setup.md, references/operations.md

Community (nicht von Epic bestätigt):
- [CAT] https://tc-imba.github.io/ue-official-mcp/references/toolsets/ (Toolset-Katalog, 5.8.0)
- [FB] https://forums.unrealengine.com/t/feedback-after-using-modelcontextprotocol-toolsets-agentically/2731505
- [SK59] https://github.com/chongdashu/unreal-5.9-skill/blob/main/.claude/skills/unreal-5-9/SKILL.md (5.9.0, unter macOS erprobt)
