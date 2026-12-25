# Fab, Megascans, Megaplants und freie Inhalte: Kosten, Lizenz, Assetliste Nordwald und See

**Stand:** 25.12.2026 15:35 (Preise und Lizenzangaben vom 25.12.2026) · **Gültig für:** Unreal Engine 5.8/5.9, Fab Standard License; Lizenzteil ist keine Rechtsberatung.
**Herkunft:** offizielle Fab Agent API, deutsche EULA-Fassung vom 06.04.2025, Epic- und Quixel-Seiten. Nichts gekauft, keine Lizenz angenommen.

## Kurzcheck

- **Megascans und Megaplants sind seit 05.11.2026 komplett kostenlos,** ohne genanntes Enddatum. Benötigtes früh zur Bibliothek hinzufügen: Es gelten die Bedingungen vom Erwerbszeitpunkt.
- **Verkauf im Spiel erlaubt,** Rohdateien nie weitergeben und nie in ein öffentliches Git-Repo.
- **Stufe „Persönlich“** bis 100.000 USD Bruttoeinnahmen der letzten 12 Monate.
- **NoAI-Kennzeichen je Asset prüfen:** 0 von 23.207 Megascans, aber 139 von 198 Epic-Inhalten tragen es.
- **Zugriff für Agenten** nur über Unreal MCP (Fab-Toolset) oder die Fab Agent API, nie die Website auslesen. Kaufen und zur Bibliothek hinzufügen kann nur ein Mensch.
- **Lizenzzustimmung nie durch den Agenten.**
- **Megaplants und PVE sind experimentell:** früh einen gepackten Build testen.
- **CC0-Rückfall:** Poly Haven und ambientCG. Birke, Fichte und Schilf fehlen dort.
- **Fremde Lizenzen bei Tiermodellen** (Sketchfab CC BY) einzeln prüfen und nennen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`, Abschnitt 3. Verwandt: `naturwelt-waldboden-und-vegetation-schweden.md` (was wohin gehört), `naturwelt-geraeusche.md` (Klanglizenzen), `spielfigur-unreal.md` (Figuren und Animationen).

## 1. Preisverlauf der Megascans

„Komplett kostenlos“ stimmt für die Quixel-Megascans und -Megaplants, nicht für Fab insgesamt und ohne zugesagte Dauer.

Verlauf:
- 17.09.2024: Alle Megascans bis Ende 2024 gratis. Ab 2025 "starting at": Einzelassets 0,99 USD, Asset-Packs 24,99 USD, prozedurale Kits 4,99 USD. https://forums.unrealengine.com/t/upcoming-changes-to-quixel-related-to-fabs-launch-in-october/2024362
- 11.12.2024: Ab 01.01.2025 nicht mehr komplett gratis; über 1.500 Assets bleiben gratis. https://forums.unrealengine.com/t/reminder-free-megascans-ends-soon/2203090
- 05.11.2026: Die gesamte Megascans-Bibliothek wird wieder kostenlos. Käufe von Megascans/Quixel-Bundles seit 01.01.2025 werden als Epic-Guthaben erstattet (Anmeldung und Annahme der aktuellen Bedingungen nötig, bis Ende 2026). Studio-Lizenzen laufen nach Vertrag weiter. Kein Enddatum genannt. https://quixel.com/news/update-megascans-are-going-free-again
- 25.12.2026, eigene Abfrage der Fab Agent API: Verkäufer "Quixel Megascans": 23.207 Listings, davon mit is_free=true 23.207. "Quixel Megaplants": 50 Listings, alle gratis (Personal und Professional). https://www.fab.com/sellers/Quixel%20Megascans und https://www.fab.com/sellers/Quixel%20Megaplants
- Veraltet und widersprüchlich: https://quixel.com/ai-info sagt noch, Megascans würden je Listing verkauft und nur über 2.000 seien gratis.

Folgerung (Einschätzung): Benötigte Assets jetzt zur Bibliothek hinzufügen. Laut EULA 7a gelten für bereits erworbene Inhalte, auch kostenlose, die Bedingungen zum Erwerbszeitpunkt. Ein erneuter Download ist nicht garantiert (EULA 3b), also sichern. https://cdn2.unrealengine.com/fab-eula-germany-00d314ccd30d.pdf

## 2. Lizenz

Quelle, wenn nicht anders genannt: Fab-EULA, deutsche Fassung "Zuletzt aktualisiert: 6. April 2025" (Übersetzung; maßgeblich ist Englisch, Abschnitt 16i). https://cdn2.unrealengine.com/fab-eula-germany-00d314ccd30d.pdf . Kurzfassung: https://www.fab.com/eula . Ob eine neuere englische Fassung gilt, ist offen.

**Stufen (2a):** "Persönlich" nur bei höchstens 100.000 USD Bruttoeinnahmen aus kommerziellen Aktivitäten im Bereich digitaler Inhalte in den letzten 12 Monaten (inkl. verbundene Unternehmen, inkl. Vorschüsse), geprüft zum Zeitpunkt der Transaktion. Sonst "Professionell". Gleicher Rechteumfang; kein nachträgliches Upgrade nötig, wenn man die Grenze später überschreitet (https://www.fab.com/eula). Epic-Doku: https://dev.epicgames.com/documentation/en-us/fab/licenses-and-pricing-in-fab . Zusätzlich gibt es "Persönlich - Nur Referenz" (UEFN, kein Quell-Asset).

**Spiel verkaufen:**
- Erlaubt: Spiele mit eingebauten Inhalten vertreiben, auch über Händler/Publisher (4c).
- Endnutzer dürfen die Inhalte nur eingebaut im Objektcode nutzen; Extraktion muss verhindert werden (4c).
- Kein Verkauf/Weitergabe "eigenständig"; das Projekt muss Wert über das Asset hinaus schaffen (6, ii).
- Weitergabe der Rohassets nur an Mitwirkende, z. B. in einem **privaten** Repository (5a). Also nie in ein öffentliches Git-Repo committen.
- Keine Kombination mit GPL/LGPL (außer dynamisch gelinkt) oder CC BY-SA (6a). Keine Level-Editing-Tools/Vorlagen, die Dritten den Export ermöglichen (6, iii).
- Namensnennung nicht erforderlich. https://www.fab.com/eula
- Nicht auf Unreal beschränkt ("usage is not limited to Unreal Engine"). https://www.fab.com/eula

**UE-Only:** In Fab-EULA und -Kurzfassung kommt der Begriff nicht vor. Er stammt aus der Epic Content License, die für "Legacy UEM"-Listings getrennt gilt (https://www.fab.com/llms.txt). Laut Suchauszug aus https://www.unrealengine.com/eula/content dürfen unter einem Unreal-Engine-Plan bezogene Megascans nur als UE-Only genutzt werden. Die Seite selbst ließ sich nicht laden (HTTP 403).

**NoAI und KI:**
- NoAI-Inhalte (Kennzeichnung zum Transaktionszeitpunkt) dürfen nicht (a) in Datensätzen generativer KI, (b) bei deren Entwicklung, (c) als Trainings-Input verwendet werden (EULA 6 vii, 16 l).
- "Generative KI-Programme" sind sehr weit definiert (KI/ML, die neue Inhalte erzeugt oder dabei hilft). Ausdrücklich NICHT darunter u. a. Programme, die "Anweisungen zur Anordnung vorhandener Inhalte erzeugen, ohne neue Inhalte zu erstellen", nur auf den Originalinhalten arbeiten oder nur Klassifizierungs-Tags erzeugen (16 l).
- Die Fab-ToS 3.3 formulieren strenger: "(c) als Input für generative KI-Programme" (ohne "Trainings-"). https://cdn2.unrealengine.com/fab-terms-of-service-germany-27a01ee4271b.pdf
- Folgerung (Einschätzung, keine Rechtsberatung): Ein KI-Agent, der per MCP vorhandene Assets platziert, passt zur Ausnahme "Anordnung". Sobald er neue Inhalte erzeugt oder NoAI-Material (Texturen, Screenshots) als Eingabe bekommt, ist es nicht eindeutig.
- Quixel: 0 von 23.207 Megascans und 0 von 50 Megaplants sind NoAI (API-Filter is_ai_forbidden=true). KI-Training mit Megascans/Megaplants wurde am 05.11.2026 ausdrücklich erlaubt. https://quixel.com/news/update-megascans-are-going-free-again
- **Achtung Epic-Inhalte:** 139 von 198 Listings des Verkäufers "Epic Games" sind NoAI (API, 25.12.2026), darunter "Electric Dreams Env" (https://www.fab.com/listings/d79688f5-29be-4fb2-a650-2d4a813f5306). https://www.fab.com/sellers/Epic%20Games
- ToS 3.4: Die Fab-Dienste dürfen nicht zum Trainieren von KI-Modellen genutzt werden.

**Kostenlose Epic-Inhalte:** gratis, Standard-Lizenz Personal/Professional laut API, aber häufig NoAI (s. o.). Electric Dreams ist eine Dschungel-/PCG-Demo, als "Experimental" für Live-Projekte nicht empfohlen.

## 3. Assetliste Nordwald und See

Alle Fab-Einträge: Preis 0, Fab Standard License, in der EU verfügbar, nicht NoAI (Abfrage 25.12.2026).

### 3.1 Bäume und Pflanzen: „Quixel Megaplants“ (Nanite, keine LODs, PVE experimentell)

| Titel | Art laut Listing | UE | Link |
|---|---|---|---|
| Megaplants: Baltic Pine (= Waldkiefer) | Pinus sylvestris | 5.7-5.8 | https://www.fab.com/listings/a2b04e81-5075-479f-a9d2-4940022f330a |
| Megaplants: Baltic Pine Saplings | Pinus sylvestris | 5.7-5.8 | https://www.fab.com/listings/ae732b47-14db-422e-b11d-c93537cb5165 |
| Megaplants: Dead Pine | Pinus sylvestris | 5.8 | https://www.fab.com/listings/bc9e4e89-fcf4-4be6-b0f0-8b37395a72de |
| Megaplants: Norway Spruce | Picea abies | 5.8 | https://www.fab.com/listings/f87364c9-10a2-4834-8566-a0291c717758 |
| Megaplants: Silver Birch | Betula pendula / papyrifera | 5.7-5.8 | https://www.fab.com/listings/94262633-61ed-4f4b-993e-dbc24af3e6ba |
| Megaplants: European Aspen | Populus tremula | 5.7-5.8 | https://www.fab.com/listings/ffa90e1a-e420-43d6-ade3-daa4bc189a0a |
| Megaplants: Black Alder | Alnus glutinosa | 5.7-5.8 | https://www.fab.com/listings/9257b627-e37a-4112-82c7-4a99c1a8aec6 |
| Megaplants: Goat Willow | Salix caprea | 5.7-5.8 | https://www.fab.com/listings/7186b73d-7bca-4095-b195-15f050262c64 |
| Megaplants: Rowan Tree | Sorbus aucuparia | 5.8 | https://www.fab.com/listings/aa1a2a69-9440-4c95-a143-706d247bc717 |
| Megaplants: Bilberry (Blaubeerkraut) | Vaccinium myrtillus | 5.8 | https://www.fab.com/listings/5ed2fbb3-9da1-4718-847e-5b02dd2beedc |
| Megaplants: Lingonberry | Vaccinium vitis-idaea (Listing) | 5.8 | https://www.fab.com/listings/9c7557e5-2104-424e-902c-fccd9adbeb59 |
| Megaplants: Common Heather | Calluna vulgaris | 5.8 | https://www.fab.com/listings/5d88b60a-524c-4774-a9d7-7e1cd4510be6 |
| Megaplants: Bracken Fern | Pteridium aquilinum | 5.8 | https://www.fab.com/listings/4d60e635-7a49-4f19-818c-d018046be39f |
| Megaplants: Wood Anemone | Anemonoides nemorosa | 5.8 | https://www.fab.com/listings/636348cc-22c5-49ea-b93c-ff60af8384c7 |
| Megaplants: Dry Common Reed (Schilf) | Phragmites australis | 5.8 | https://www.fab.com/listings/00299cb6-8602-4736-8565-4b19b41f5686 |
| Megaplants: Common Bulrush (Rohrkolben) | Typha latifolia | 5.8 | https://www.fab.com/listings/764be2a2-72e0-4fb8-8108-532a4a3dc046 |

### 3.2 Felsen, Boden, Totholz: „Quixel Megascans“

Nanite ist in den Listings nicht angegeben.

| Zweck | Titel | Link |
|---|---|---|
| Granit-Findling | Granite Boulder (0,84 x 1,3 x 0,47 m) | https://www.fab.com/listings/ee9235c0-440f-4acb-8599-1fc50845fee9 |
| Granit | Granite Rock | https://www.fab.com/listings/f7d3b409-69e6-4efd-9ad2-282826c9df21 |
| Granit | Granite Rocks | https://www.fab.com/listings/da9190e9-43a5-4823-95b9-e11a44878206 |
| Uferfindling | Nordic Beach Boulder | https://www.fab.com/listings/b3bad983-4670-4738-b2b4-05c687b346e8 |
| Uferstein (Tag "Lake") | Nordic Beach Rock | https://www.fab.com/listings/099ab629-c769-4be5-b506-2cfa48acfeac |
| Uferboden | Nordic Beach Rocky Ground | https://www.fab.com/listings/da9798c3-bc5c-4232-83c0-a45433015675 |
| Runde Kiesel | Rounded Cobble Pack | https://www.fab.com/listings/12d25dcf-6828-4e93-a0e8-7160287e658a |
| Waldfels | Nordic Forest Rock Large (2,99 x 3,24 x 2,26 m) | https://www.fab.com/listings/58697649-903a-484b-b6a7-90ea78b0c131 |
| Felswand | Nordic Forest Cliff Large | https://www.fab.com/listings/3a67a52f-0d3c-4f84-aa60-67b771062e0a |
| Flechtenfindling | Lichened Forest Boulder | https://www.fab.com/listings/710d5a75-8ae9-4ef8-8b4d-43618452ca0f |
| Moos (Material) | Nordic Moss | https://www.fab.com/listings/b0c9cca4-e9aa-4a5f-8d9f-ba4b7168001a |
| Moosboden (Mesh) | Nordic Mossy Ground | https://www.fab.com/listings/ec83e70d-1c43-4530-a541-cff3e621b96a |
| Waldboden (Material) | Mossy Forest Floor | https://www.fab.com/listings/31b154e8-dea5-49c8-9b29-6362fe1a4a8d |
| Nadelstreu (Material) | Fallen Pine Needles | https://www.fab.com/listings/7603ba66-b544-434e-bfc0-3a41fb440bee |
| Umgestürzter Baum | Nordic Forest Tree Fallen Medium | https://www.fab.com/listings/e33b932c-2ee5-48cd-9417-5dc320f46d20 |
| Wurzelteller | Nordic Forest Tree Uprooted Medium | https://www.fab.com/listings/7bb8c160-19ad-48a1-ae21-8205f1cf412c |
| Fichtenstamm | Nordic Forest Tree Trunk Spruce Large | https://www.fab.com/listings/348e3c45-7bb0-4d6c-bb68-ebb56f953569 |
| Stumpf | Mossy Pine Stump | https://www.fab.com/listings/cfa4e752-52ee-4a93-9a41-2256b921b155 |
| Blaubeere (statisch, auch ohne PVE) | Bilberry | https://www.fab.com/listings/0fe0b0f0-c39a-4162-808a-4aafea7a1d7b |
| Rauschbeere | Bog Bilberry | https://www.fab.com/listings/3b23a3ad-6d00-4355-86c8-e9f0c8622f39 |
| Preiselbeere (statisch) | Lingonberry | https://www.fab.com/listings/a9f7d56d-6d4c-4ae9-8b9b-f88f7e0a80fa |
| Gras/Ried (statisch) | Reed Grass | https://www.fab.com/listings/7be376a0-f032-4e45-8c6b-9d3ee80b5fb6 |

### 3.3 Unter Wasser

| Zweck | Titel | Kennung |
|---|---|---|
| Wasserpflanzen am Grund | Lake Weeds | `b01f7c60-b611-4601-b763-b019d034375d` |
| Stängel und Reste | Lake Plant Stems | `7a10990a-32dc-41b6-8e93-bd94b9896a20` |
| Aufwuchs | Riverbed Growth | `1c64729b-1fbe-45a4-b54a-40293b2ea1aa` |
| bemooster Grund | Mossy Riverbed (4 x 4 m) | `ecca0e0f-0ae5-4f4c-8db0-49537d799253` |
| Schlick | Soil Mud / Moist Chunky Mud | `594f71d6-43c3-4b09-ba18-325a92f323ff` / `80b01ee6-81a3-48c8-92eb-979f9aebcdb8` |
| Sand mit Kies | Beach Sand With Pebbles | `813aac7f-008b-4e02-9642-e10ae07a2c4a` |
| lose Steine | Small Stones Pack | `40e4d6ab-ea19-4f41-a981-cd1e7d8c67ec` |
| Treibgut | River Debris | `8fcf4f76-3c01-4c16-91d9-2f90cfd2b4cb` |
| bandförmige Blätter (Meeresart, nur optischer Ersatz) | Common Eelgrass (3D) | `ef41fa6e-99b1-445f-a527-1a5d3f4b2453` |
| Uferpflanze | Megaplants: Common Bulrush | `764be2a2-72e0-4fb8-8108-532a4a3dc046` |

Adresse je Eintrag: `https://www.fab.com/listings/<Kennung>`. „Lake Weeds“ bis „Riverbed Growth“ sind Flächen- und Ausschnitt-Texturen (0,25 bis 0,42 m), keine fertigen 3D-Pflanzen. Muscheln, Laichkraut, Armleuchteralgen: **kein Quixel-Treffer**.

### 3.4 CC0-Rückfall

- **Poly Haven:** alles CC0, auch kommerziell (https://polyhaven.com/license). Scraping der Website ohne Erlaubnis verboten; für die API gelten eigene Bedingungen: kostenlos, auch kommerziell, eindeutiger User-Agent/Referer Pflicht (https://github.com/Poly-Haven/Public-API/blob/master/ToS.md).
- **ambientCG:** alles CC0 (https://docs.ambientcg.com/license/).

Poly Haven, Modelle (Aussehen nicht geprüft):
- Kiefer: https://polyhaven.com/a/pine_tree_01 (17,4 Mio.), https://polyhaven.com/a/pine_sapling_small , https://polyhaven.com/a/pine_sapling_medium , https://polyhaven.com/a/pine_roots
- Tanne (nicht Fichte): https://polyhaven.com/a/fir_tree_01
- Felsen: https://polyhaven.com/a/boulder_01 , https://polyhaven.com/a/rock_moss_set_01 , https://polyhaven.com/a/rock_moss_set_02 , https://polyhaven.com/a/coast_rocks_01
- Moos/Farn: https://polyhaven.com/a/moss_01 , https://polyhaven.com/a/fern_02
- Totholz: https://polyhaven.com/a/dead_tree_trunk , https://polyhaven.com/a/dead_tree_trunk_02 , https://polyhaven.com/a/tree_stump_01 , https://polyhaven.com/a/tree_stump_02
- Waldboden (Textur): https://polyhaven.com/a/forest_ground_04
- Birke, Fichte, Schilf: in der Modellliste (522 Einträge) per Namenssuche nicht gefunden.

ambientCG, Materialien:
- https://ambientcg.com/a/Moss002
- https://ambientcg.com/a/PineNeedles001
- https://ambientcg.com/a/Ground037
- https://ambientcg.com/a/Ground106
- https://ambientcg.com/a/Rock064

### 3.5 Fische und Figuren

Fischmodelle mit Lizenz stehen in `naturwelt-unterwasser-schwimmen-boot-fische.md`, Abschnitt 4. Figuren, Kleidung und Animationen in `spielfigur-unreal.md`, Abschnitt 1.

## 4. Import und Automatisierung

- Megaplants und der Procedural Vegetation Editor (PVE) sind **Experimental**; die Listings raten davon ab, Projekte damit auszuliefern. Nötig: Plugin "Procedural Vegetation Editor" und Projekteinstellung "Nanite Foliage (Experimental)". https://www.fab.com/listings/a2b04e81-5075-479f-a9d2-4940022f330a
- Neue Megaplants nur ab UE 5.8. https://quixel.com/news/discover-the-latest-quixel-megascans-and-free-megaplants

**Editor:** Window > Fab (Abschnitt "Get Content") oder Fab-Knopf im Content Drawer. Fab-Plugin standardmäßig aktiv. "My Library" > Plus-Symbol fügt ins Projekt ein. Megascans-Qualität unter Fab settings: Low, Medium (Standard), High, Raw. https://dev.epicgames.com/documentation/en-us/unreal-engine/fab-window-in-unreal-engine
**Launcher:** bei UE-Dateien "Add to project" / "Install plugin" / "Create project". https://dev.epicgames.com/documentation/en-us/fab/exporting-assets-from-fab-in-launcher (nur aus Suchauszug)

**Für KI-Agenten offiziell vorgesehen** (News vom 15.12.2026, https://www.fab.com/o/news/fab-meets-your-ai-agent-search-and-install-assets-through-unreal-mcp):
- Fab-Toolset in **Unreal MCP** (UE 5.8+, experimentell; u. a. Claude Code): suchen, Details/Kompatibilität/Preise lesen, Bibliothek durchsuchen, ins offene Projekt installieren. Arbeitet als im Editor angemeldeter Nutzer.
- **Fab Agent API** (HTTP, ohne Anmeldung): suchen, Details, kostenlose Assets laden, nach Lizenzzustimmung des Nutzers. Laut News keine Unreal-/UEFN-Formate (die bleiben dem Editor).
- Beide können **nicht** kaufen, nicht "claimen" (zur Bibliothek hinzufügen), nicht publizieren.
- Spezifikation: https://www.fab.com/llms.txt . Limits: Suche 500/h anonym (1000 angemeldet), Details 60/min, Download-Info 30/min.
- Forum-Ankündigung 09.11.2026: https://forums.unrealengine.com/t/fab-agent-api-and-mcp-experimental/2852871

**Was ein Mensch tun muss:** Epic-Konto anlegen und anmelden; EULA einmal je Lizenzart selbst annehmen (bei anonymem API-Download: mindestens einmal je Projekt und Vereinbarung, der Agent muss vorher fragen); Claim/Kauf auf fab.com; Lizenzstufe nach Umsatz wählen.

**Nutzungsbedingungen zum automatisierten Zugriff** (Fab-ToS 1.8, Stand 06.04.2025): Zugriff über von Epic bereitgestellte oder genehmigte Schnittstellen; kein Zugriff mit automatisierten Mitteln (Skripte, Crawler), um Inhalte zu extrahieren, zu analysieren, zu kopieren usw. https://cdn2.unrealengine.com/fab-terms-of-service-germany-27a01ee4271b.pdf
Folgerung: Unreal MCP und Agent API sind von Epic bereitgestellt und damit der erlaubte Weg. Website-Scraping und interne Endpunkte sind es nicht. Die ToS-Fassung ist älter als die Agent API und nennt sie nicht.

- Fab-Importe liegen bis `save_dirty_packages` nur im Arbeitsspeicher.
- Beim Nachbau nach Bildern echte Scans passend wählen statt Farben zu verstellen; je Bodenart 2 bis 3 Scans, je Streuteil 5 Varianten.

## 5. Offene Punkte

- Wie lange Megascans gratis bleiben: kein Enddatum und keine Dauerzusage gefunden.
- Aktuelle englische Fab-EULA und ToS: nur deutsche PDFs vom 06.04.2025 gelesen; ob danach geändert, offen. Der Wortlaut der neuen Quixel-KI-Trainingsrechte wurde nicht gefunden.
- UE-Only: Originaltext (unrealengine.com/eula/content) nicht ladbar. Ob Electric Dreams zusätzlich ein UE-Only-Label trägt, ist unbestätigt (nur ein Drittkatalog: https://github.com/TMHSDigital/Free-Game-Dev-Assets/blob/main/catalog/environment/electric-dreams-environment.md).
- Nanite bei Megascans (statische Meshes): keine Listing-Angabe; ob der Fab-Import Nanite automatisch aktiviert, nicht belegt.
- Ob Claude mit MCP rechtlich ein "generatives KI-Programm" im Sinne von 16 l ist, hängt von der Tätigkeit ab; keine Aussage von Epic dazu gefunden.
- Agent API und UE-Formate: News sagt "nur im Editor", llms.txt beschreibt Download-Parameter für unreal-engine (vermutlich nur mit Token; nicht geprüft).
- Ob der Unreal-MCP-Toolset ein noch nicht in der Bibliothek liegendes Gratis-Asset installiert, ohne Claim: nicht praktisch geprüft.

## Quellen

- Fab-EULA (deutsch, 06.04.2025): https://cdn2.unrealengine.com/fab-eula-germany-00d314ccd30d.pdf · Fab-ToS: https://cdn2.unrealengine.com/fab-terms-of-service-germany-27a01ee4271b.pdf
- Quixel, wieder kostenlos: https://quixel.com/news/update-megascans-are-going-free-again
- Fab Agent API: https://www.fab.com/llms.txt
- Weitere Links stehen an den Aussagen.
