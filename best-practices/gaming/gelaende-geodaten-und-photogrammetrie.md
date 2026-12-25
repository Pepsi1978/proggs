# Gelände aus Geodaten und Luftbildern für Unreal

**Stand:** 25.12.2026 15:35 · **Gültig für:** schwedische Geodaten (Lizenzen und Zugänge Ende 2026), GDAL, RealityScan 2.2, Import in Unreal Engine 5.9.0. Rechenwege gelten für jede Region.
**Herkunft:** Webrecherche; Kataloge und Kachelnamen anonym abgefragt. Kein Konto angelegt, keine Pipeline ausgeführt.

**Kennzeichen:** [B] Quelle selbst gelesen oder Abfrage selbst getestet · [S] nur Suchauszug · [F] Forum, Einzelmeldung · [A] eigene Ableitung oder Rechnung.

## Kurzcheck

- **Zählt nur die Form, zuerst amtliche Höhendaten.** Schweden: Lantmäteriet 1-m-Geländemodell, CC BY 4.0, auch kommerziell. Suche ohne Konto, Download mit Geotorget-Konto. Deutschland: DGM1 der Länder.
- **Photogrammetrie lohnt** nur für Details unter 1 m, den heutigen Zustand oder Bäume und Bauten als Volumen.
- **Z-Skalierung** = Höhenspanne in m × 100 / 512. Pixelwert `round((h − zmin)/(zmax − zmin)·65535)`, Actor-Z = Mitte der Spanne in cm.
- **PNG immer 16 Bit** (`-ot UInt16`), sonst Treppenstufen. Bis zum letzten Schritt in Float32 rechnen.
- **Seen haben im Geländemodell keinen Grund.** Selbst schneiden, siehe `naturwelt-seegrund.md`. zmin unter den tiefsten Grund legen.
- **Seespiegel messen:** häufigster Rasterwert der Wasserfläche, nicht aus Karten übernehmen.
- **NoData −9999 vor dem Skalieren füllen.** EPSG:3006 ist Nord/Ost, Achsreihenfolge festlegen.
- **Bruchlinien-Paket** (`_brytgeometri.gpkg`) liefert die passende Uferlinie mit konstanter Seehöhe.
- **Luftvideo:** 70 bis 80 % Überlappung, in jedem Bild mindestens 25 % Land, unscharfe Bilder vorher aussortieren, GPS aus der SRT als Flight Log.
- **Credits von Anfang an führen,** je Datensatz die Bedingungen lesen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`, Abschnitte 4 und 5. Verwandt: `unreal-regelbare-welt.md` (Edit Layers).

## 1. Lantmäteriet: Kosten, Lizenz, Auflösung

- Bestimmte „värdefulla datamängder“ sind seit Februar 2025 gebührenfrei. [B] https://www.lantmateriet.se/sv/om-lantmateriet/nyheter-och-sociala-medier/nyheter/lantmateriets-resultat-2025--fortsatt-utveckling-i-ett-utmanande-lage/ . Angekündigter Termin: 3. Februar 2025. [B] https://www.lantmateriet.se/sv/geodata/vara-produkter/Produktnyheter/Allmanna-nyheter/vardefulla-datamangder---forandringar-pa-gang/
- Lizenz dieser Datenmengen: **CC BY 4.0**, ausdrücklich „även i kommersiella sammanhang“. Ein Spiel darf also verkauft werden. [B] https://www.lantmateriet.se/globalassets/geodata/geodataprodukter/anvandningsvillkor_for_vardefulla_datamangder.pdf (Version 1.0, 01.02.2025)
- Pflichtangaben bei Verbreitung: Produktname, „©Lantmäteriet“, Hinweis auf Bearbeitung, „CC BY 4.0“. Ist das am Produkt selbst nicht praktikabel, genügt Begleitdokumentation oder Metadaten (also Credits). [B] gleiche PDF
- Die Seite „Öppna data“ nennt CC0. [B] https://www.lantmateriet.se/sv/geodata/vara-produkter/oppna-data/ . Das gilt nicht für das Höhenmodell: dort steht CC BY 4.0 (Produktseite und STAC-Feld). Also je Produkt prüfen.

| Produkt | Auflösung / Inhalt | Kosten | Lizenz / Bedingung |
|---|---|---|---|
| Markhöjdmodell Nedladdning (Nachfolger von „grid 1+“) | DTM 1 m, COG, Kacheln 10×10 km | 0 kr | CC BY 4.0 |
| Markhöjdmodell grid 50+ (HDB) | 50 m, alte Höhendatenbank, ASCII, 100×100 km | 0 kr | nicht einzeln geprüft |
| Laserdata Nedladdning, skog | Punktwolke 1–2 Pkt/m², COPC/LAZ | 0 kr | CC BY 4.0 **plus Bedingungen für Personendaten** |
| Laserdata Nedladdning, NH | Punktwolke 0,5–1 Pkt/m² | **kostenpflichtig** (einmalig 12,50 kr/km², jährlich 2,50 kr/km²) | Lizenzgebühr |

- Belege: Gebührendokument v2.32 vom 20.10.2026 [B] https://www.lantmateriet.se/globalassets/geodata/geodataprodukter/avgifter_och_leveransinformation_for_geodata.pdf ; Produktseite Höhenmodell [B] https://geotorget.lantmateriet.se/dokument/projects/markhoejdmodell-nedladdning/released/1/
- Die alten Produkte „grid 1+“ und „grid 50+ NH“ sind als „avvecklad“ geführt. [B] Gebührendokument, Änderungsverzeichnis 2.26
- Laserdata skog: Lantmäteriet stuft Laserdaten als personenbezogen ein. [B] https://www.lantmateriet.se/sv/geodata/vara-produkter/Produktnyheter/Geografisk-information/uppdatering-angaende-tillhandahallandet-av-laserdata-nedladdning-skog/ (29.05.2026). Die Bedingungen (v1.2, 04.12.2026) machen den Nutzer zum DSGVO-Verantwortlichen, Verarbeitung nur in der EU/EWR, US-Cloud nur unter dem Data Privacy Framework. [B] https://www.lantmateriet.se/globalassets/geodata/geodataprodukter/anvandningsvillkor-for-avgiftsfria-geodataprodukter-som-innehaller-pu.pdf . Für eine Spiellandschaft ist das DTM der einfachere Weg. [A]
- Technik einer DTM-Kachel: Float32, NoData −9999, 10000×10000 Pixel, 1 m, EPSG:5845 (SWEREF 99 TM + RH 2000), Beispielkachel rund 268 MB. [B] https://dl1.lantmateriet.se/hojd/pub/grid/mhm/64_4/m643_44_info.json
- Angegebene Unsicherheit (Beispielwerte): Lage 0,3 m, Höhe 0,1 m. [B] Produktseite
- Das DTM entsteht durch lineare TIN-Interpolation aus Boden- und Wasserpunkten; bei Punktdichte unter 0,25/m² (dichter Wald, Steilhänge, Wasser) kann der Detailgrad stark sinken. [B] https://www.lantmateriet.se/globalassets/geodata/geodataprodukter/hojddata/mhm1_plus.pdf (Stand 2023, altes Produkt)

## 2. Bezug konkret

- STAC-API: `https://api.lantmateriet.se/stac-hojd/v1/`, Sammlung `dtm-cog`. Doku: https://api.lantmateriet.se/stac-hojd/v1/api.html [B]
- **Suchen geht ohne Konto** [B]: `https://api.lantmateriet.se/stac-hojd/v1/search?collections=dtm-cog&bbox=<lonMin>,<latMin>,<lonMax>,<latMax>`
- **Herunterladen braucht Anmeldung**: HTTP 401 mit Basic-Auth-Aufforderung. [B] URL-Muster: `https://dl1.lantmateriet.se/hojd/data/grid/mhm/64_4/m643_44.tif` (m643_44 = Nord 6430000–6440000, Ost 440000–450000) [B]
- Je Kachel zusätzlich: `_brytgeometri.gpkg` (Wasserflächen, Anmeldung nötig), `_info.json`, `_ursprung.json`, `_thumbnail.png`. [B]
- Ablauf: Konto auf https://geotorget.lantmateriet.se/konto-privatperson , dann je Produkt unter „Beställning“ die Berechtigung bestellen, dann Basic-Auth (Benutzername und Passwort) oder OAuth2 über das API-Portal (API-Name „STAC-hojd“). [B] Produktseite und https://www.lantmateriet.se/sv/geotorget-produktstod/guider/komma-igang-i-geotorget/
- Privatpersonen: Benutzername ist die E-Mail-Adresse, Konto nur für private Zwecke. [B] Guide und Frontend
- **Personennummer:** Das öffentliche Registrierungsformular verlangt laut Frontend-Code nur Vorname, Nachname, E-Mail (zweimal) und Passwort (zweimal, 8–64 Zeichen); kein Feld für Personnummer oder BankID. Bestätigungslink per Mail, 60 Minuten gültig. [B] https://geotorget.lantmateriet.se/konto-privatperson (Code: /assets/index-CxX1todB.js). Prüfungen auf dem Server sind damit nicht ausgeschlossen. Ein gewerblich verkauftes Spiel passt evtl. nicht zu „privatem Gebrauch“; dann Organisationskonto. [A]
- Bei zu vielen Aufrufen HTTP 429. [B] https://www.lantmateriet.se/sv/geotorget-produktstod/fragor-och-svar/

## 3. Ufer, Inseln, Tiefen, Landbedeckung, Baumhöhe

### Uferlinien und Inseln

1. **Bruchlinien des Höhenmodells** (`_brytgeometri.gpkg`): seit Juni 2026 für abgeflachte Wasserflächen verfügbar. [B] https://www.lantmateriet.se/sv/geodata/vara-produkter/Produktnyheter/Geografisk-information/markhojdmodell-nedladdning-utokas-med-mer-innehall/ . Die Polygone stammen aus Laserdaten, mit Topografi-10-Wasserflächen beschnitten; **Seen erhalten eine konstante Höhe**, Fließgewässer abschnittsweise Gefälle. [B] https://www.lantmateriet.se/sv/om-lantmateriet/Samverkan-med-andra/geodata-for-klimatanpassning/projekt-hydrologiskt-korrigerad-markhojdmodell-och-flodeslinjer/contentassets/slutrapport_20250612.pdf . Passt exakt zum DTM. [A]
2. **Marktäcke Nedladdning, vektor**: `https://api.lantmateriet.se/stac-vektor/v1/`, Sammlung `marktacke`, CC-BY-4.0, ein GeoPackage-ZIP je Gemeinde (rund 200 MB), Katalog ohne Konto. [B] Download-Host wie beim Höhenmodell; Anmeldepflicht hier nicht getestet. Objekttyp „Sjö“ (2632) mit `hojd_over_havet` und `reglerat_vatten`; Inseln ab 20 m² ausgespart. [S] https://geotorget.lantmateriet.se/dokumentation/GEODOK/83/latest/informationsinnehall.html
3. **Topografi 10 Nedladdning, vektor**: CC BY 4.0, gebührenfrei. [B] https://geotorget.lantmateriet.se/dokument/projects/topografi-10-nedladdning-vektor/released/2026.05/ . GeoPackage, Download über Geotorget; das Gebührendokument nennt **juristische Prüfung (DSGVO) und besondere Bedingungen**. [B]
4. **Hydrografi Nedladdning**: 0 kr, aber **besondere Prüfung** erforderlich. [B] Gebührendokument. Umstellung auf STAC/GeoPackage laut Mitteilung auf 03.02.2027 verschoben. [S]
5. **OpenStreetMap**: ODbL; Namensnennung Pflicht, veränderte Datenbanken nur unter derselben Lizenz. [B] https://www.openstreetmap.org/copyright . Im Spiel genügt Nennung z. B. im Startbild, in den Credits oder im Menü. [B] https://osmfoundation.org/wiki/Licence/Attribution_Guidelines . Ob ein Spiel-Mesh „Produced Work“ oder abgeleitete Datenbank ist, regelt die Richtlinie nicht ausdrücklich; Test: Dient das Ergebnis dem Herauslösen der Daten? [B] https://osmfoundation.org/wiki/Licence/Community_Guidelines/Produced_Work_-_Guideline . Kontolos: https://download.geofabrik.de/europe/sweden-latest.osm.pbf (leitet weiter, [B])

### Seetiefen

- **SMHI** Damm- och sjöregister: Tiefenkarten für einen Teil der Seen als ZIP (JPEG, TIFF, PNG oder PDF), Qualität sehr unterschiedlich. Es sind Kartenbilder, kein fertiges Raster: Isobathen müssen digitalisiert werden [A]. [B] https://www.smhi.se/data/sjoar-och-vattendrag/vattenwebb/om-tjanster-i-vattenwebb/damm--och-sjoregister , Dienst: https://vattenwebb.smhi.se/svarwebb/
- Lizenz: SMHI-Offendaten CC BY 4.0 SE, kommerziell erlaubt. [B] https://www.smhi.se/data/om-smhis-data/villkor-for-anvandning . Dass auch alle Vattenwebb-Tiefenkarten Offendaten sind, steht nur in einer Forumsantwort; viele Karten stammen von Dritten. [S] https://kundo.se/org/vattenweb/d/djupdata-for-insjoar/
- **Sjöfartsverket**: Auskunft und Preis auf Anfrage, Raster 2/10/20/100/300 m; jede Herausgabe wird mit den Streitkräften abgestimmt. Für ein Spiel aufwendig [A]. [B] https://www.sjofartsverket.se/sv/tjanster/havsgranser/djupdata/ . Mindestdatenpreis 850 kr laut undatierter Preisliste [B] https://www.sjofartsverket.se/contentassets/5dc1eb57d4484380b661a9a629304f97/arlig-licens.pdf
- **Länsstyrelsen**: Tiefenlinien je Län im Geodatakatalog, Bedingungen verschieden. Östergötland: **„ej i kommersiellt syfte“**; Västra Götaland als Offendaten markiert. [S] https://ext-geodatakatalog.lansstyrelsen.se/GeodataKatalogen/srv/api/records/GetMetaDataById?id=c7afac94-dd1e-42a0-9730-4f3ed33bdc0e , https://ext-geodatakatalog.lansstyrelsen.se/GeodataKatalogen/srv/api/records/GetMetaDataById?id=f49a9549-5ad5-4a14-8005-fc7fe04a7679

### Landbedeckung und Baumhöhe

- **NMD 2023** (Naturvårdsverket): 10 m, **CC0**, Quellenangabe erbeten („NMD2023 v2.x, Naturvårdsverket“). [B] https://geodata.naturvardsverket.se/nedladdning/marktacke/NMD2023/Basskikt_v2_x/NMD2023_Produktbeskrivning_Basskikt_NMD2023_v2_x.pdf . **Ohne Konto**: https://geodata.naturvardsverket.se/nedladdning/marktacke/NMD2023/ (Basskikt v2.2 vom 18.12.2026; Zusatzschichten Baumarten sowie Objekthöhe/-deckung). [B]
- **Trädhöjd Laserdata skog** (Skogsstyrelsen): 1 m, **Werte in Dezimetern**, 16 Bit signed, 0 = auch „keine Daten“, Werte unter 0,5 m nicht empfohlen; ältere Generation MRF, Generation 3 COG. [B] https://www.skogsstyrelsen.se/globalassets/sjalvservice/karttjanster/geodatatjanster/produktbeskrivningar/raster-tradhojd-laserdata-skog---produktbeskrivning.pdf
- Lizenz CC0, soweit nichts anderes angegeben. [B] https://www.skogsstyrelsen.se/e-tjanster-och-kartor/karttjanster/geodatatjanster/villkor/
- Kein eigenes Konto: FTPS `ftps://ftpsks.skogsstyrelsen.se` mit öffentlich abgedrucktem Sammelzugang (hier nicht kopiert). [B] https://www.skogsstyrelsen.se/sjalvservice/karttjanster/geodatatjanster/ftp/

An Landesgrenzen enden amtliche Uferpolygone mitten im See. Rest mit OSM-Fläche und Höhengleichheit ergänzen und das Ergebnis als Karte ansehen.

## 4. Quellen ohne Konto

| Quelle | Auflösung / Art | Konto | Lizenz |
|---|---|---|---|
| Copernicus GLO-30 (AWS `copernicus-dem-30m`) | ca. 30 m, **Oberflächenmodell** (mit Wald und Gebäuden) | nein [B] | freie Copernicus-Lizenz mit Pflichthinweisen |
| AWS Terrain Tiles (`elevation-tiles-prod`) | Europa aus EU-DEM ca. 30 m (nördlich 60° auch ArcticDEM) | nein [B] | Namensnennung je Quelle |
| EU-DEM v1.1 | 25 m, ±7 m RMSE | nicht mehr bereitgestellt | eingestellt, nicht verwenden |
| OpenTopography | GLO-30 | **API: Konto und Schlüssel nötig** | wie Quelle |

- GLO-30: https://registry.opendata.aws/copernicus-dem/ , Format https://copernicus-dem-30m.s3.amazonaws.com/readme.html (zwischen 60° und 70° halbierte Spaltenzahl). Beispiel [B]: `https://copernicus-dem-30m.s3.amazonaws.com/Copernicus_DSM_COG_10_N58_00_E014_00_DEM/Copernicus_DSM_COG_10_N58_00_E014_00_DEM.tif`. Über das Copernicus Data Space selbst ist eine Registrierung nötig: https://dataspace.copernicus.eu/explore-data/data-collections/copernicus-contributing-missions/collections-description/COP-DEM
- Lizenz GLO-30-F: Vervielfältigen, Verbreiten, Bearbeiten, gebührenfrei; in Art. 3–9 kein Nichtkommerziell-Vorbehalt. Pflicht bei Bearbeitung: „produced using Copernicus WorldDEM-30 © DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 provided under COPERNICUS by the European Union and ESA; all rights reserved“ plus Haftungssatz „The organisations in charge of the Copernicus programme by law or by delegation do not incur any liability for any use of the Copernicus WorldDEM-30“. [B] https://dataspace.copernicus.eu/sites/default/files/media/files/2025-06/copernicus_contributing_mission_data_access_v2_cop_dem_licenses.pdf
- Terrain Tiles: https://registry.opendata.aws/terrain-tiles/ , Quellen https://github.com/tilezen/joerd/blob/master/docs/data-sources.md , Nennung https://github.com/tilezen/joerd/blob/master/docs/attribution.md
- EU-DEM: https://land.copernicus.eu/imagery-in-situ/eu-dem/eu-dem-v1.1 [S]
- OpenTopography: 50 Aufrufe/24 h für Nichtakademiker. [B] https://opentopography.org/developers

## 5. Weg nach Unreal

### Fakten

- EPSG:3006 = SWEREF 99 TM, Einheit Meter, **Achsreihenfolge Nord, Ost**. [B] https://epsg.io/3006 . GDAL ab 3.0 respektiert die amtliche Achsreihenfolge; Gegenmittel im Code `OAMS_TRADITIONAL_GIS_ORDER`. [B] https://gdal.org/en/stable/tutorials/osr_api_tut.html
- Importformate: 16-Bit-Graustufen-PNG, R16, R8, RAW mit JSON; Option „Flip Y Axis“; gekachelt `name_x0_y0.png` mit World Partition. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/importing-and-exporting-landscape-heightmaps-in-unreal-engine
- **Z-Skalierung = Höhenspanne in m × 100 × 0.001953125** (= Spanne × 100 / 512). [B] gleiche Seite. Wertebereich −256 bis 255,992 mal Z-Scale; bei 100 also rund ±256 m. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/landscape-technical-guide-in-unreal-engine
- Empfohlene Größen (Vertices): 8129, 4033, 2017, 1009, 505, 253, 127 (quadratisch); Quads je Sektion meist 63, bei 8129 sind es 127. [B] gleiche Seite

### Abgeleitet [A]

- Pixelwert: `v = round((h − zmin) / (zmax − zmin) × 65535)`.
- Actor-Z in cm: `(zmin + zmax) / 2 × 100`, wenn Unreal-Z = RH-2000-Höhe sein soll.
- X/Y-Scale = Bodenabstand je Vertex in cm (1 m → 100). 2017 Vertices bei 1 m = 2016 m; 4033 = 4032 m; 8129 = 8128 m. Für größere Seen auf 2 m oder 4 m umrechnen (Scale 200/400) oder kacheln.
- Höhenstufe bei Z-Scale 100: 100/128 cm, rund 0,8 cm.

### Pipeline (Vorschlag, nicht ausgeführt)

```
gdalbuildvrt dtm.vrt m*.tif
gdalwarp -te XMIN YMIN XMAX YMAX -ts 2017 2017 -r cubicspline -dstnodata -9999 dtm.vrt see.tif
# NoData prüfen/füllen, See-Grund eintragen (noch in Float32), zmin/zmax bestimmen
gdal_translate -of PNG -ot UInt16 -scale ZMIN ZMAX 0 65535 see_mit_grund.tif height.png
```

- Optionen: https://gdal.org/en/stable/programs/gdalwarp.html , https://gdal.org/en/stable/programs/gdal_translate.html . Werte außerhalb des Quellbereichs werden bei `-scale` ohne `-exponent` nicht abgeschnitten. [B]
- Seemaske: `gdal_rasterize` brennt Vektoren ins Raster, `gdal_proximity` liefert Abstandsraster (Uferabstand als Basis für ein Beckenprofil). [B] https://gdal.org/en/stable/programs/gdal_rasterize.html , https://gdal.org/en/stable/programs/gdal_proximity.html
- Werkzeuge kostenlos: GDAL https://gdal.org , QGIS https://qgis.org , rasterio https://rasterio.readthedocs.io

### Seegrund

- Das DTM hat auf Seen eine flache Wasserfläche, keinen Grund (Ausnahme: laut Produktbeschreibung 2023 synthetische Höhen aus Stereomessung „in den größeren Seen“; Bedeutung im Einzelfall prüfen). [B] mhm1_plus.pdf, Änderungsverzeichnis
- Weg A: offline in die Höhenkarte schneiden (Maske, Uferabstand oder digitalisierte Isobathen, maximale Tiefe aus Seeregister). Ein Epic-Community-Tutorial beschreibt genau diese Schüssel-Methode. [S] https://dev.epicgames.com/community/learning/tutorials/Le2mo/an-8-km-open-world-from-survey-data-a-technical-guide-for-unreal-engine-developers-artists
- Weg B: Water Body Lake. Schnitzt nur bei aktivem „Enable Edit Layers“; alle Spline-Punkte auf gleicher Höhe; „Channel Depth“ für Seen; Water Body Island für Inseln. [B] https://dev.epicgames.com/documentation/en-us/unreal-engine/water-body-actors-in-unreal-engine . Das Water-Plugin liegt laut Plugin-Index unter „Experimental“. [S] https://dev.epicgames.com/documentation/unreal-engine/API/PluginIndex/Water

## 6. Photogrammetrie aus Luftvideo mit RealityScan

### 6.1 Werkzeug, Kosten, Automatisierung

**Version**
- 2.2, veröffentlicht am 24.06.2026 (AMD-GPU-Unterstützung). https://www.realityscan.com/news/realityscan-2-2-is-here-with-full-amd-gpu-support-download-today
- Die Release Notes führen 2.1, 2.1.1 und 2.2; eine neuere Version wurde nicht gefunden. https://dev.epicgames.com/documentation/realityscan/release-notes

**Videoimport: ja**
- Oberfläche: Knopf "Video" im Reiter WORKFLOW oder Drag and Drop; Formate u. a. ASF, AVI, MOV, MP4, WMV; Ausgabe als PNG; Abstand über "Jumps' length(s)". https://rshelp.capturingreality.com/en-US/tools/videoimport.htm
- Kommandozeile: `-importVideo videoFileName extractedVideoFramesLocation jumpsLength` (jumpsLength in Sekunden). https://dev.epicgames.com/documentation/realityscan/project-and-image-commands
- Keine Unschärfeprüfung: Frames werden in festem Zeitabstand genommen, ob scharf oder nicht. Rat: mehr ziehen und aussortieren, oder extern extrahieren und als Bilder importieren. https://forums.unrealengine.com/t/video-frames-import-2026/2845444
- Widerspruch: Die ältere Hilfe sagt, es würden nur Keyframes extrahiert; die Forumsantwort von 2026 sagt "fester Zeitabstand". Nicht aufgelöst.

**Kosten**
- Kostenlos, alle Funktionen: Privatpersonen und kleine Unternehmen mit weniger als 1 Mio. USD Umsatz in den letzten 12 Monaten, Bildungseinrichtungen, Studierende. https://www.realityscan.com/license
- Darüber: 1.250 USD je Sitz und Jahr; 30-Tage-Test verlinkt. https://www.realityscan.com/license
- Alternativ Unreal Subscription 1.850 USD je Sitz und Jahr (Unreal, Twinmotion, RealityScan). https://www.unrealengine.com/license (nur über Suchtreffer; der direkte Abruf ergab HTTP 403)

**Konto**
- Installation über den Epic Games Launcher, Epic-Konto nötig. https://www.realityscan.com/download und https://dev.epicgames.com/documentation/realityscan/getting-realityscan

**Systemanforderungen** https://dev.epicgames.com/documentation/realityscan/hardware-and-software-requirements
- Minimum: 64 Bit, AVX2 (Seite nennt auch SSE4.2), 8 GB RAM, 1 GB VRAM, CUDA Compute Capability 3.5.
- Empfohlen: 4 Kerne, 16 GB RAM, 1024 CUDA-Kerne, CUDA 6.1+, NVMe-SSD.
- Ohne passende GPU nur Bildausrichtung, kein Modell und keine Textur (Seite erwähnt AMD noch nicht, ist dort also nicht auf 2.2 nachgezogen).
- Windows 8 bis 11 (64 Bit), Linux vor allem für CLI. https://www.realityscan.com/download
- [A] Ein aktueller Spiele-PC liegt weit über der Empfehlung.

**Automatisierung**
- Befehle als Parameter an RealityScan.exe, als .bat oder .rscmd (`-execRSCMD`). https://dev.epicgames.com/documentation/realityscan/command-line-operations
- Vorhanden u. a.: `-headless`, `-addFolder`, `-importVideo`, `-importFlightLog`, `-setProjectCoordinateSystem`, `-dtmClassify`, `-calculateOrthoProjection`, `-exportOrthoProjection`, `-exportModel`, `-save`, `-quit`. https://dev.epicgames.com/documentation/realityscan/all-commands
- `-exportOrthoProjection` braucht eine params.xml (aus dem GUI-Export erzeugbar); ohne Dateiendung entsteht TIFF. `-exportModel modelName fileName [params.xml]`. https://dev.epicgames.com/documentation/realityscan/model-tools

### 6.2 Eignung von Luftvideo

**Wasser**
- Bewegte, merkmalsarme Wasserflächen lassen die Merkmalserkennung (z. B. SIFT) schlecht arbeiten. https://isprs-archives.copernicus.org/articles/XLIII-B2-2022/37/2022/isprs-archives-XLIII-B2-2022-37-2022.pdf
- Esri: etwa 25 % jedes Bildes sollten Land zeigen, höher fliegen hilft; Aufnahmen mit viel Wasser gelingen selten. https://www.esri.com/arcgis-blog/products/drone2map/3d-gis/generating-high-quality-outputs-from-drone-imagery (nur Suchauszug, Abruf HTTP 403)
- [A] Die Seemitte nicht rekonstruieren wollen. Reine Wasserbilder aussortieren, Wasserfläche später als ebene Fläche setzen. Abendlicht (tiefe Sonne: Glanz, lange Schatten, wenig Licht) ist eher ungünstig.

**Unschärfe, Überlappung, Blickwinkel**
- Nachbarbilder über 60 % Überlappung für beste Qualität; unter 20 % die Einstellung "Image overlap" auf Low. https://rshelp.capturingreality.com/en-US/appbasics/alignsettings.htm
- Mobile-Leitfaden: ca. 70 % in jede Richtung, höchstens 30 Grad Blickwinkeländerung, scharfe ruhige Aufnahmen, keine bewegten Objekte. https://dev.epicgames.com/documentation/realityscan-mobile/Photogrammetry-Camera-Movement
- Beispiel Skydio für Fremdsoftware: 80 % Overlap und Sidelap. https://support.skydio.com/hc/en-us/articles/4414035230875

**Bildzahl** [A]
- Bildabstand in Sekunden ≈ Bodenabdeckung in Flugrichtung (m) × (1 − Überlappung) / Fluggeschwindigkeit (m/s). Beispiel: 100 m Abdeckung, 75 % Überlappung, 8 m/s ergibt rund 3 s.
- Beispiel: 20 min Video bei 2 s Abstand = 600 Bilder. Unkomprimiert hat ein 3840×2160-RGB-Bild rund 25 MB, 600 PNG liegen also unter ca. 15 GB.
- Ein einzelner Rundflug ohne Querbahnen kann Lücken in der Mitte und hinter Bäumen lassen.

**DJI-SRT, GPS, Maßstab, Georeferenz**
- Zwei SRT-Layouts: neuere Modelle mit `[latitude] [longitude] [rel_alt abs_alt]`, ältere mit GPS(...)-Zeile und Barometerwert. rel = Höhe über Startpunkt, abs = über Meer. https://raw.githubusercontent.com/CallMarcus/dji-drone-metadata-embedder/master/docs/SRT_FORMATS.md
- RealityScan liest ein Flight Log (Textformat, z. B. Name, Lon, Lat, Alt; eigene Formate über flightlogs.xml) und erzeugt damit georeferenzierte, maßstäbliche Modelle. Vorher das passende Projekt-Koordinatensystem setzen. SRT wird auf der Seite nicht erwähnt. https://rshelp.capturingreality.com/en-US/tools/flightlogimport.htm
- [A] SRT also in eine CSV mit einer Zeile je Frame-Datei umwandeln.
- GPS-Priors: Schalter "Use camera priors for georeferencing", Genauigkeit und "hardness" einstellbar. https://rshelp.capturingreality.com/en-US/appbasics/alignsettings.htm
- Bessere Genauigkeit über Ground Control Points. https://rshelp.capturingreality.com/en-US/tools/gcpimport.htm
- [F] SRT-Koordinaten teils auf 6 Nachkommastellen gerundet (ca. 1 m). https://forum.dji.com/thread-316545-1-1.html
- Absolute DJI-Höhe stammt je nach Modell und Firmware aus dem Barometer, Semantik variiert. https://photogrammetrycommunity.github.io/metashape-expert-manual/workflow/project-setup/dji-drone-metadata/

**Rechenzeit, Speicher**
- Ausrichtung hängt vor allem an der CPU; ältere Puget-Tests (RealityCapture, RTX 30) fanden die GPU dafür praktisch ohne Einfluss. https://www.pugetsystems.com/labs/articles/RealityCapture-1-1---NVIDIA-GeForce-RTX-30-Series-Multi-GPU-Performance-2040/
- Konkrete Zeiten für RTX 5090 / 128 GB: nicht belegt (siehe Abschnitt 7).

### 6.3 Export und Weg nach Unreal

**Ergebnisse in RealityScan**
- Ablauf: ausrichten, Rekonstruktionsregion, Modell rechnen und texturieren, Orthoprojektion, für DTM vorher klassifizieren; Export von Orthofoto, DSM, DTM. https://rshelp.capturingreality.com/en-US/tutorials/aerialimport.htm
- Georeferenziert nur mit Projektionstyp "Top". https://rshelp.capturingreality.com/en-US/tutorials/orthophoto.htm
- 16 Bit gilt nur für DSM/DTM, die Orthofoto-Farbe ist 8 Bit. [F] https://forums.unrealengine.com/t/is-it-possible-to-maintain-16-bit-depth-when-exporting-an-ortho-projection/2841733

**Bäume entfernen**
- `-dtmClassify` (AI Classify; Klassen Ground, Artificial Object, None, Ignored; Stärke 0 bis 1). https://rshelp.capturingreality.com/en-US/tools/classification.htm
- `setSelectedClassAsGroundForDTM` legt fest, welche Klassen ins DTM eingehen. https://dev.epicgames.com/documentation/realityscan/model-tools
- [A] Unter dichtem Kronendach sieht die Kamera den Boden nicht; das DTM ist dort interpoliert und grob. Danach in einem Höhenkarten- oder Landscape-Werkzeug glätten.

**Weg A: Landscape-Heightmap**
- Import: 16-Bit-PNG, R16, R8, RAW mit JSON. Z-Scale = Höhe in m × 100 × 0,001953125. https://dev.epicgames.com/documentation/unreal-engine/importing-and-exporting-landscape-heightmaps-in-unreal-engine
- Wertebereich -256 bis 255,992 mal Z-Scale; empfohlene Größen u. a. 505, 1009, 2017, 4033, 8129 Vertices. https://dev.epicgames.com/documentation/unreal-engine/landscape-technical-guide-in-unreal-engine
- [A] Umwandlung in QGIS/GDAL: NoData und Wasser zuerst auf eine feste Höhe füllen, dann `gdal_translate -ot UInt16 -scale <min> <max> 0 65535 -outsize 1009 1009 -of PNG dtm.tif height.png` (Optionssyntax: https://gdal.org/en/stable/programs/gdal_translate.html; Befehl nicht getestet). Z-Scale dann mit (max − min) rechnen. X/Y-Scale aus Ausdehnung in cm / (Vertices − 1); nicht an Epic-Doku geprüft.

**Weg B: Mesh**
- Export per `-exportModel` (OBJ/FBX werden in der Befehlsdoku als Beispiele genannt). https://dev.epicgames.com/documentation/realityscan/model-tools
- Unreal-FBX-Import hat die Option "Build Nanite". https://dev.epicgames.com/documentation/en-us/unreal-engine/python-api/class/FbxStaticMeshImportData?application_version=5.5

**Uferlinie**
- Water Body Lake ist eine geschlossene Spline, alle Punkte auf gleicher Höhe, sie schneidet die Landscape aus; eigener Typ "Island" hält Land über Wasser; Water Zone nötig. https://dev.epicgames.com/documentation/en-us/unreal-engine/water-body-actors-in-unreal-engine
- [A] Uferlinie in QGIS vom Orthofoto nachzeichnen und als Spline-Punkte übernehmen. Ein automatischer Uferlinien-Export aus RealityScan wurde nicht gefunden.

### 6.4 Kostenlose Alternativen

| Werkzeug | Vorteile | Nachteile |
|---|---|---|
| OpenDroneMap / WebODM | Nimmt Video plus SRT direkt (ab ODM 3.0.4), DSM und DTM (SMRF), AGPL, freier Windows-Installer | `video-limit` standardmäßig nur 500 Frames; SRT-Parser hatte Probleme mit neuen DJI-Formaten; kein dokumentiertes Wasser-Masking gefunden |
| COLMAP 4.2.1 (29.09.2026) | Sehr flexibel, globaler Mapper, skriptbar, CUDA-Builds | [A] Forschungswerkzeug: kein fertiger DTM/Orthofoto-Weg; Nachbearbeitung selbst |
| Meshroom 2026.1.0 (24.12.2026) | Kostenlos, grafische Knoten-Oberfläche | Dichte Rekonstruktion braucht NVIDIA-CUDA; Version ist einen Tag alt; kein GIS-Export belegt |
| Gaussian Splatting | Fotorealistische Ansicht; Unreal-Plugin vorhanden | Plugin experimentell; keine Kollision, kein Schattenwurf/Lumen; liefert keine belegte Höhenkarte |

Quellen:
- ODM Video/SRT, Windows, Lizenz: https://github.com/OpenDroneMap/ODM
- video-limit 500, 0 = unbegrenzt: https://docs.opendronemap.org/arguments/video-limit/
- DTM mit `--dtm`, SMRF: https://docs.opendronemap.org/arguments/dtm/
- WebODM-Installer kostenlos, Lightning-Cloud kostenpflichtig: https://webodm.org/download
- COLMAP: https://github.com/colmap/colmap/releases
- Meshroom: https://github.com/alicevision/Meshroom/releases/tag/v2026.1.0 ; CUDA: https://meshroom-manual.readthedocs.io/en/bibtex1/install/requirements/requirements.html
- Splats: https://dev.epicgames.com/documentation/unreal-engine/gaussian-splats-technical-reference-in-unreal-engine und https://dev.epicgames.com/documentation/unreal-engine/gaussian-splats-in-unreal-engine

### 6.5 Photogrammetrie gegen amtliche Höhendaten

- BKG-DGM1: 1-m-Gitter, Höhengenauigkeit bis ±0,3 m, GeoTIFF, UTM32, Stand 2000 bis 2022 (Teilupdates), NoData -9999, in Gewässern Höhensprünge möglich. https://sg.geodatenzentrum.de/public/gdz/dokumentation/deu/dgm1.pdf
- Wasserflächen sind im DGM meist nur durch Interpolation geschlossen; Seegrund fehlt (dafür DGM-W). https://www.dgpf.de/src/tagung/jt2022/proceedings/proceedings/paper/24_DLT2022_Weiss_Mechernich.pdf
- Offene Downloads u. a. Niedersachsen (DGM1/DOM1 als COG) https://lgln.niedersachsen.de/download/207140/Kundeninformation_1_2024.pdf ; Sachsen https://www.landesvermessung.sachsen.de/download-offene-geodaten-und-testdaten-8647.html ; Rheinland-Pfalz (dl-de/by-2-0) https://metaportal.rlp.de/gui/pdf/ab69aa3d-e786-41f8-95dc-7b34abb06c41
- [A] Für Inselform, Uferverlauf und grobes Relief ist DGM1 der kürzere Weg: bereits georeferenziert, Bäume entfernt, kein Wasserproblem beim Rechnen, Stunden statt Versuchsreihen. Photogrammetrie lohnt, wenn Details unter 1 m an Ufer/Fels/Steg nötig sind, der heutige Zustand zählt, Bäume und Bauten als Volumen gebraucht werden oder es keine offenen Daten gibt. Sinnvolle Kombination: DGM1 für das Gelände, Video nur als Vorlage für Aussehen und Vegetation. Lizenz und Namensnennung je Land beachten.

## 7. Widersprüche und offene Punkte

- Lantmäteriet nennt auf der Seite „Öppna data“ CC0, für das Höhenmodell gilt CC BY 4.0. Je Produkt prüfen.
- RealityScan-Videoimport: Ältere Hilfe sagt „nur Keyframes“, Forumsantwort von 2026 sagt „fester Zeitabstand“.
- Dauer der Freischaltung in Geotorget: nirgends dokumentiert gefunden.
- Ob die Bestellung ohne schwedische Personennummer oder aus dem Ausland serverseitig wirklich durchgeht: nicht getestet (kein Konto angelegt). Nur das Formular ist geprüft.
- Ob ein Privatkonto für ein kommerziell verkauftes Spiel zulässig ist („nur privater Gebrauch“ im Formular gegen CC BY, kommerziell erlaubt): bei Lantmäteriet nachfragen.
- Lizenz von grid 50+ HDB nicht einzeln geprüft.
- Topografi 10: CC BY 4.0 (Produktseite) und zugleich juristische Prüfung (Gebührendokument); tatsächlicher Bestellablauf offen.
- Marktäcke: Layernamen und Attribute nur aus Suchauszug; Anmeldepflicht beim Download nicht getestet.
- SMHI-Tiefenkarten: keine förmliche Lizenzangabe je Karte; Rechte Dritter ungeklärt.
- Sjöfartsverket: aktuelle Preise und Nutzungsrechte für Binnenseen und Spiele offen. Ob für Verbreitung eines Spiels ein „spridningstillstånd“ nach Lag (2016:319) nötig sein könnte (vor allem bei selbst erhobenen oder Luftbild-Daten), nicht geklärt: https://www.riksdagen.se/sv/dokument-och-lagar/dokument/svensk-forfattningssamling/lag-2016319-om-skydd-for-geografisk-information_sfs-2016-319/
- Länsstyrelsen: Bedingungen je Datensatz prüfen; für alle anderen Län offen.
- Ob beim Import eine Spiegelung entsteht (Bildzeile 0 = Nord, Unreal-Achsen): mit asymmetrischem Merkmal im Editor prüfen, ggf. „Flip Y Axis“.
- Epic-Aussage „Scale 100 = 1 m je Quad“ nicht wörtlich gefunden.
- Rechenzeit, RAM- und Cache-Bedarf auf RTX 5090 / 128 GB: kein belastbarer Benchmark gefunden.
- Sinnvolle Höchst-/Mindestbildzahl für diesen Fall: keine Quelle.
- Ob RealityScan 10-Bit-HEVC (.mp4) direkt liest: nicht belegt. Die Epic-Artikel zu Videoproblemen und Aufnahmetipps lieferten nur Titel: https://dev.epicgames.com/community/learning/knowledge-base/15JB/realityscan-video-import-and-possible-issues , https://dev.epicgames.com/community/learning/tutorials/XmVV/realityscan-how-to-take-photos-for-realitycapture
- Exaktes DSM/DTM-Dateiformat (GeoTIFF Float/16 Bit/PNG): im Exportdialog prüfen und mit GDAL kontrollieren.
- Wie das Flight Log Zeilen den Bildern zuordnet (vermutlich Dateiname): nicht dokumentiert gefunden.
- Offline-Nutzung von RealityScan nach Anmeldung: nicht belegt.
- Amtliche Unschärfe- oder Wasser-Empfehlungen von Epic für Desktop: nicht gefunden.

## Quellen

Links stehen an den Aussagen. Werkzeuge: GDAL https://gdal.org, QGIS https://qgis.org, rasterio https://rasterio.readthedocs.io, RealityScan-Doku https://dev.epicgames.com/documentation/realityscan/release-notes
