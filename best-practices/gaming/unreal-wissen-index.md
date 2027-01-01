# Wissensindex: 3D-Spiele in Unreal (von selbst erzeugt, nicht von Hand ändern)
Stand 01.01.2027. 880 Abschnitte in 41 Dateien, zusammen rund 385 Tausend Token. **Die Sammlung nie ganz einlesen; hier genügen die ersten 30 Zeilen.**

## So findest du etwas
 1. Unten das Thema ansehen: Gibt es etwas zu deiner Aufgabe?
 2. `python -X utf8 ~/proggs/Werkzeuge/unreal-wissen/wissen.py suche "Stichworte oder Symptom"` nennt die passenden Abschnitte mit Kernsatz.
 3. `… wissen.py zeig fehler:76 wolken:3` gibt nur diese Abschnitte aus. Ohne Python: Datei mit den Zeilennummern unten gezielt lesen.

## Themen
| Thema | Wann nachsehen | Bekannte Fehler (`fehler:Nummer`) | Dateien (Kennung vor dem Doppelpunkt) |
|---|---|---|---|
| **Licht, Schatten, Schwarzes** | Etwas ist zu dunkel, zu hell, schwarz oder wirft falsche Schatten | 14, 16, 26, 29, 31, 33, 42, 44, 49, 71, 72, 76, 77, 78, 80, 82, 84, 87, 90, 103, 124, 135, 150 | wetter-licht-himmel, wolken |
| **Bildruhe: Flackern, Krisseln, Schlieren** | Bild flackert, rauscht, zieht nach oder ist unscharf | 19, 23, 38, 37, 53, 54, 56, 57, 70, 72, 86, 88, 127 | bildqualitaet, flackern-und-flimmern |
| **Bildrate und Ruckler** | Mehr fps, Ruckler finden, richtig messen | 2, 18, 23, 30, 43, 49, 52, 55, 62, 70, 71, 73, 75, 81, 86, 87, 89, 93, 100, 101, 105, 106, 110, 125, 126, 137, 138, 144, 145, 146, 147, 149, 150, 151, 152 | fab-megascans-und-freie-inhalte, fps-datenbank, fps-tests-leitfaden, agentenmanagement-und-leistung, fernsteuerung-mcp-python-sprache, leistung-wald-100fps, weltbau-leistung-und-stabilitaet |
| **Pflanzen, Wald, Gras** | Natur setzen, beleuchten, bewegen | 6, 11, 12, 15, 24, 27, 34, 41, 51, 55, 63, 66, 76, 77, 79, 86, 90, 100, 115, 117, 123, 125, 129, 131, 148, 151 | fab-megascans-und-freie-inhalte, geraeusche, mountainbike-naturtrails, pilze-suedskandinavien, waldboden-und-vegetation-schweden, wind-und-bewegung, boden-streu-und-wald, boden-und-gras-guenstig, fernsicht-und-kameraeffekte, leistung-wald-100fps |
| **Boden, Fels, Landschaft** | Gelände, Wege, Bodenstoffe, Texturschärfe | 6, 12, 13, 17, 24, 26, 33, 34, 38, 42, 48, 55, 63, 65, 66, 68, 83, 85, 87, 88, 100, 105, 114, 118, 125, 127, 129, 132, 133, 136, 140, 141, 146, 150, 151, 153 | mountainbike-naturtrails, waldboden-und-vegetation-schweden, wind-und-bewegung, boden-streu-und-wald, boden-und-gras-guenstig, bodenplatten-kachelspeicher, leistung-wald-100fps, regelbare-welt |
| **Wasser und Ufer** | Seen, Bäche, Spiegelung, Unterwasser | 8, 9, 23, 63, 123, 138 | fab-megascans-und-freie-inhalte, geraeusche, schaum-und-gischt, see-wasser-und-wellen, seegrund, unterwasser-schwimmen-boot-fische, waldboden-und-vegetation-schweden |
| **Himmel, Wolken, Wetter, Jahreszeit** | Wolken, Wetter, Tageszeiten | 9, 19, 33, 13, 43, 51, 82, 83, 85, 94, 136 | geraeusche, wetter-licht-himmel, wettersystem, regelbare-welt, wolken |
| **Autos, Fahrrad, Boote, Physik** | Fahrzeuge, Fahrgefühl, Zusammenstöße, Spiegel | 12, 13, 19, 21, 22, 28, 36, 39, 41, 68, 76, 78, 79, 81, 83, 86, 91, 98, 99, 103, 106, 109, 120, 123, 130, 132, 142 | see-wasser-und-wellen, unterwasser-schwimmen-boot-fische, bildqualitaet, boden-und-gras-guenstig, fahrzeug-rallye-realismus, fahrzeug-rallye-und-staub |
| **Menschen, Tiere, Animation** | Figuren, Haare, Kleidung, Tiere | 9, 40, 43, 44, 73, 84, 89, 101, 109, 115, 130 | wind-und-bewegung |
| **Gebäude und Ortschaften** | Häuser, Straßen, Innenräume | 104 | gebaeude-westschweden-blender-unreal |
| **Klang** | Naturklänge, Motor, Schritte, Stimmen | 36, 124, 131, 139 | geraeusche, klangsynthese, spuren-lose-dinge-stossklang |
| **Einlesen, Bauen, Editor, Abstürze** | Import, Skripte, Abstürze, Laden, Speicher | 2, 7, 8, 9, 10, 13, 14, 16, 17, 18, 24, 25, 26, 30, 31, 32, 33, 34, 37, 44, 48, 50, 53, 54, 58, 63, 65, 73, 74, 78, 102, 109, 110, 112, 114, 116, 117, 118, 121, 125, 129, 133, 134, 139, 140, 142, 151 | gebaeude-westschweden-blender-unreal, bauen-regelwerk, mountainbike-naturtrails, 3d-welt-lernmomente, bodenplatten-kachelspeicher, fernsteuerung-mcp-python-sprache, weltbau-leistung-und-stabilitaet |
| **Vorgehen, Prüfen, KI-Helfer** | Reihenfolge, Abnahme, Realismus, Arbeit mit Helfern | 6, 31, 34, 45, 46, 102, 103, 127, 128, 132, 142 | bauen-regelwerk, realismus-suedskandinavien, agentenmanagement-und-leistung, fahrzeug-rallye-realismus, regelbare-welt, wolken |

## Dateien
| Kennung | Inhalt | Abschnitte | Tausend Token | Datei |
|---|---|---|---|---|
| fab-megascans-und-freie-inhalte | Fab, Megascans, Megaplants und freie Inhalte: Kosten, Lizenz, Assetliste Nordwald und See | 12 | 5 | best-practices/gaming/fab-megascans-und-freie-inhalte.md |
| fps-datenbank | fps-Datenbank: was in großen 3D-Welten wirklich Bilder bringt | 7 | 14 | best-practices/gaming/fps-datenbank.md |
| fps-tests-leitfaden | fps-Tests: Leitfaden zum Finden und Beheben von Leistungsfressern | 10 | 4 | best-practices/gaming/fps-tests-leitfaden.md |
| gebaeude-westschweden-blender-unreal | Gebäude: Häuser in Westschweden bauen (Blender, Unreal) | 6 | 3 | best-practices/gaming/gebaeude-westschweden-blender-unreal.md |
| bauen-regelwerk | Natur bauen: Regelwerk aus einem ganzen Projekt (Unreal Engine 5.9) | 22 | 11 | best-practices/gaming/naturwelt-bauen-regelwerk.md |
| geraeusche | Naturwelt: Geräusche für Wald, See, Wetter und Schritte | 32 | 14 | best-practices/gaming/naturwelt-geraeusche.md |
| klangsynthese | Naturwelt: Naturklänge rechnen statt aufnehmen | 20 | 7 | best-practices/gaming/naturwelt-klangsynthese.md |
| lagerfeuer-und-kochen | Naturwelt: Lagerfeuer, Holz und Kochen | 4 | 3 | best-practices/gaming/naturwelt-lagerfeuer-und-kochen.md |
| mountainbike-naturtrails | Mountainbike-Naturtrails in einer nordischen Waldlandschaft bauen | 20 | 6 | best-practices/gaming/naturwelt-mountainbike-naturtrails.md |
| pilze-suedskandinavien | Speisepilze in südskandinavischen Waldwelten setzen (Stand 28.12.2026) | 4 | 1 | best-practices/gaming/naturwelt-pilze-suedskandinavien.md |
| realismus-suedskandinavien | Realismus an Orten um 59° Nord: vergleichen, benoten, verbessern | 6 | 2 | best-practices/gaming/naturwelt-realismus-suedskandinavien.md |
| schaum-und-gischt | Naturwelt: Schaum und Gischt auf Seen und an Ufern | 24 | 12 | best-practices/gaming/naturwelt-schaum-und-gischt.md |
| see-wasser-und-wellen | Naturwelt: Seewasser, Wellen, Schaum, Spiegelung und Uferlinie | 26 | 11 | best-practices/gaming/naturwelt-see-wasser-und-wellen.md |
| seegrund | Naturwelt: Seegrund, Uferprofile, Tiefen und Unterwasserbewuchs | 15 | 5 | best-practices/gaming/naturwelt-seegrund.md |
| spuren-lose-dinge-stossklang | Naturwelt: Fußspuren, aufhebbare Dinge, Stoßgeräusche | 22 | 9 | best-practices/gaming/naturwelt-spuren-lose-dinge-stossklang.md |
| unterwasser-schwimmen-boot-fische | Naturwelt: Unter Wasser, Schwimmen, Boot und Fische | 24 | 12 | best-practices/gaming/naturwelt-unterwasser-schwimmen-boot-fische.md |
| waldboden-und-vegetation-schweden | Naturwelt: Waldboden, Baumfüße, Ufervegetation und Farben in Südschweden | 23 | 9 | best-practices/gaming/naturwelt-waldboden-und-vegetation-schweden.md |
| wetter-licht-himmel | Naturwelt: Tageszeit, Licht, Himmel, Wolken, Nebel und Regen | 35 | 23 | best-practices/gaming/naturwelt-wetter-licht-himmel.md |
| wettersystem | Naturwelt: Wettersystem mit Großwetter, Fronten, Gewitter-Lebensläufen und Böen | 27 | 11 | best-practices/gaming/naturwelt-wettersystem.md |
| wind-und-bewegung | Naturwelt: Wind und Bewegung von Bäumen, Sträuchern, Gras und Schilf | 32 | 15 | best-practices/gaming/naturwelt-wind-und-bewegung.md |
| 3d-welt-lernmomente | Eine 3D-Welt in Unreal 5.9 bauen: gleich beim ersten Mal richtig | 3 | 2 | best-practices/gaming/unreal-3d-welt-lernmomente.md |
| agentenmanagement-und-leistung | Agentenmanagement, Rechnerüberwachung und Aufgabenverteilung für große Unreal-Projekte | 12 | 4 | best-practices/gaming/unreal-agentenmanagement-und-leistung.md |
| bildqualitaet | Bildqualität: ruhig, weich und scharf zugleich (Unreal Engine 5.9.0, 4K, RTX 5090) | 25 | 8 | best-practices/gaming/unreal-bildqualitaet.md |
| boden-streu-und-wald | Unreal: 3D-Boden mit Nanite-Verschiebung, Bodenstreu und Massenwald | 25 | 14 | best-practices/gaming/unreal-boden-streu-und-wald.md |
| boden-und-gras-guenstig | Boden und Gras mit wenig Rechenzeit darstellen: Verfahren mit Messzahlen | 9 | 5 | best-practices/gaming/unreal-boden-und-gras-guenstig.md |
| bodenplatten-kachelspeicher | Bodenplatten: fertig gemischter Boden aus dem Kachelspeicher (Runtime Virtual Texture) in Unrea | 6 | 1 | best-practices/gaming/unreal-bodenplatten-kachelspeicher.md |
| drohne-und-spielaufnahme | Unreal: Kameradrohne im Spiel und Videoaufnahme aus dem laufenden Spiel (Stand 27.12.2026 11:39 | 5 | 1 | best-practices/gaming/unreal-drohne-und-spielaufnahme.md |
| engine | Unreal Engine 5.9: Best Practices | 14 | 6 | best-practices/gaming/unreal-engine.md |
| fahrzeug-rallye-realismus | Autos, Rallye-Gefühl und Schotterstraßen auf Spitzenniveau (Unreal Engine 5.9) | 33 | 10 | best-practices/gaming/unreal-fahrzeug-rallye-realismus.md |
| fahrzeug-rallye-und-staub | Unreal: Auto auf Schotter, Rallye-Fahrgefühl, Staubfahne, Rückspiegel | 33 | 12 | best-practices/gaming/unreal-fahrzeug-rallye-und-staub.md |
| fernsicht-und-kameraeffekte | Glaubwürdige Ferne, Kameraeffekte und Grafikschalter (Unreal Engine 5.9) | 26 | 9 | best-practices/gaming/unreal-fernsicht-und-kameraeffekte.md |
| fernsteuerung-mcp-python-sprache | Unreal fernsteuern: Installation, MCP, Python, Canvas und Spracheingabe | 19 | 13 | best-practices/gaming/unreal-fernsteuerung-mcp-python-sprache.md |
| flackern-und-flimmern | Flackern, Flimmern und Helligkeitspumpen in Unreal Engine 5 | 7 | 6 | best-practices/gaming/unreal-flackern-und-flimmern.md |
| leistung-wald-100fps | Unreal 5.9: Bildrate im dichten Wald, Weg zu 100 fps (RTX 5090, 4080, 3080) | 8 | 3 | best-practices/gaming/unreal-leistung-wald-100fps.md |
| rechner-auslasten | Best Practices: Rechner beim Entwickeln mit Unreal 5.9 auslasten | 3 | 1 | best-practices/gaming/unreal-rechner-auslasten.md |
| regelbare-welt | Unreal: per Skript regelbare Welt (PCG, Landscape Edit Layers, Himmel, Rücknahme) | 10 | 5 | best-practices/gaming/unreal-regelbare-welt.md |
| spieloberflaeche | Spieloberfläche und Bedienung in Unreal Engine 5.9 | 22 | 8 | best-practices/gaming/unreal-spieloberflaeche.md |
| strassen-und-schotter | Straßen und Schotter in Renn- und Freilandspielen (Unreal Engine 5.9) | 9 | 3 | best-practices/gaming/unreal-strassen-und-schotter.md |
| weltbau-leistung-und-stabilitaet | Unreal: Weltbau-Ablauf, Leistung, Rechnernutzung und Absturzschutz | 30 | 17 | best-practices/gaming/unreal-weltbau-leistung-und-stabilitaet.md |
| wolken | Volumenwolken in Unreal Engine 5.9: realistisch für jedes Wetter | 55 | 14 | best-practices/gaming/unreal-wolken.md |
| engine | Unreal Engine 5.8/5.9: Bugs und Fallen | 155 | 67 | bugs/gaming/unreal-engine.md |

## Bekannte Fehler und ihre Lösung (bugs/gaming/unreal-engine.md)
- 1 · Version und Installation (Z. 7–15)
- 2 · MCP-Steuerung und Unreal Canvas (Z. 16–29)
- 3 · Fab, Megascans, Lizenzen (Z. 30–36)
- 4 · RealityScan / Photogrammetrie (Z. 37–66)
- 5 · Höhen- und Geodaten (Schweden) (Z. 67–78)
- 6 · Regelbare Welt: PCG, Landscape, Vegetation (Z. 79–90)
- 7 · Spracheingabe zum Editor (Z. 91–100)
- 8 · Selbst im Editor erlebt (5.9.0, Projekt Schwedischer See, 25.12.2026) (Z. 101–130)
- 9 · Abstürze beim Bauen, Himmel, Wind, Wasser, Figur (25.12.2026 14:38) (Z. 131–160)
- 10 · Wind, Material, Editor: weitere Fallen (25.12.2026 15:37) (Z. 161–218)
- 11 · Gelöschte Akteure kehren zurück, Gras verschwindet, Schließen wird abgelehnt (selbst erlebt, 5.9.0, 25.12 (Z. 219–235)
- 12 · Teile der Welt fehlen nach dem Start, Nanite lässt Bäume weg, Autoglas (5.9.0, 25.12.2026 20:40) (Z. 236–248)
- 13 · Zitternde Fahnen, Boden sticht durch Dinge, Spiegel, Bau (selbst erlebt, 5.9.0, 25.12.2026 22:12) (Z. 249–278)
- 14 · Nachtbau: Aufnahmen, Sammlungen, Importe (selbst erlebt, 5.9.0, 26.12.2026) (Z. 279–294)
- 15 · Erster Spielstart, Gras, Lack, Bauzeiten (selbst erlebt, 5.9.0, 26.12.2026, 05:30 bis 06:00) (Z. 295–314)
- 16 · Echtes Spiel, zweites Unreal, FBX und Schatten (selbst erlebt, 5.9.0, 26.12.2026, 06:45 bis 07:40) (Z. 315–326)
- 17 · Zweiter Zwischenspeicher-Dienst, Landschaftsmitte, Raytracing-Material, Stoffplätze (selbst erlebt, 5.9.0 (Z. 327–348)
- 18 · Bildgrenze im Stoff, Verzeichnis, Fernsteuerung, Speicher (selbst erlebt, 5.9.0, 26.12.2026, 14:47) (Z. 349–361)
- 19 · Erster Spieltest mit Zuruf: DLSS, Wolken, Spiegelkästen, Wetter (selbst erlebt, 5.9.0, 26.12.2026, 18:54  (Z. 362–381)
- 20 · Rundflug durch die fertige Welt: Nähte, Löcher, Schweben (selbst erlebt, 5.9.0, 26.12.2026, 21:20 bis 21: (Z. 382–394)
- 21 · Raster, gestreckte Teile, gespiegelte Achse (selbst erlebt, 5.9.0, 26.12.2026, 22:20 bis 22:46) (Z. 395–402)
- 22 · Kontrollfahrt im echten Spiel: Splitter, Randlinien, Abdrücke (selbst erlebt, 5.9.0, 26.12.2026, 23:44 bi (Z. 403–413)
- 23 · Flackernde Kästchen auf fernem Wasser (selbst erlebt und gemessen, 5.9.0, 27.12.2026) (Z. 414–426)
- 24 · Absturz beim Speichern eines geänderten Nanite-Geländes, Speicher voll (selbst erlebt, 5.9.0, 27.12.2026, (Z. 427–433)
- 25 · Editor startet nicht oder Skripte finden kurz nach dem Start nichts (selbst erlebt, 5.9.0, 27.12.2026) (Z. 434–440)
- 26 · Frisch geladene Fab-Modelle nur im Speicher, schwarze Löcher im Bodenstoff, unsichtbares Original (selbst (Z. 441–447)
- 27 · Nur im Spiel sichtbar: graue Stoffe, zu viele Grasarten, Weltrand (selbst erlebt, 5.9.0, 27.12.2026, 08:0 (Z. 448–454)
- 28 · Videoaufnahme, Kameradrohne, Spiegelungen: bekannte Fallen (Recherche und Engine-Quelltext, 5.9.0, 27.12. (Z. 455–479)
- 29 · Eigener HLSL-Code mit OpaqueBasePass übersetzt im Hauptdurchlauf, aber nicht für die Lumen-Karten (selbst (Z. 480–486)
- 30 · Stapelbau über die Fernsteuerung: falsche Aufnahmen, falsche Erfolge (selbst erlebt, 5.9.0, 27.12.2026, S (Z. 487–495)
- 31 · Betrieb mit vielen Helfern: verwaiste Läufe, volle Karte, Schatten der Editor-Symbole (selbst erlebt, 5.9 (Z. 496–504)
- 32 · Großer Sammeleinbau: vier Fallen, die erst beim Einbau auffielen (selbst erlebt, 5.9.0, 28.12.2026, 00:41 (Z. 505–511)
- 33 · Schwarzer Boden in Gräben bei bedecktem Himmel, Absturz beim Beenden, voller Grafikspeicher im Editor (se (Z. 512–518)
- 34 · Geländebau mit Nanite belegt fast den ganzen Arbeitsspeicher, Prüfungen auf feste Texturnamen veralten (s (Z. 519–523)
- 35 · Tiefenunschärfe (Diaphragm DOF): bekannte Fallen (Recherche und Engine-Quelltext, 5.9.0, 28.12.2026) (Z. 524–539)
- 36 · Fahrgeräusche: Überblendung, Schleifen, Drehzahl (Engine-Quelltext 5.9.0 und Recherche, 28.12.2026) (Z. 540–551)
- 38 · Flackern und Flimmern: bekannte Engine-Fehler mit Ausweg (Recherche 28.12.2026 20:55, UE 5.5 bis 5.9) (Z. 552–563)
- 38 · Quellenschlüssel zu Abschnitt 2 (Z. 564–596)
- 13 · Schlechtwetter: Wolken, Regen, Blitze (28.12.2026 20:47, 5.9.0, aus dem Quelltext gelesen, nicht im Spiel (Z. 597–606)
- 37 · Grafik, DLSS/HDR, Einstellungen, Paketbau: Webrecherche zu 5.9/UE5 (28.12.2026 20:55) (Z. 607–641)
- 40 · Figuren: MetaHuman, Ich-Ansicht, instanzierte Netze (Recherche 28.12.2026 20:53, 5.9.0, nicht selbst erle (Z. 642–650)
- 39 · Straße: Detailkante fährt vor dem Auto her, Schotter milchig (28.12.2026 20:58, 5.9.0, aus Quelltext und  (Z. 651–657)
- 41 · Im eigenen Projekt bewiesen: Streifen hinter dem Auto, Starthänger durch Gras (Zucken auf Schotter noch o (Z. 658–665)
- 42 · Nacht der Einbauten: sechs Fallen mit Ausweg (selbst erlebt, 5.9.0, RTX 5090, Stand 29.12.2026, 02:16 Uhr (Z. 666–679)
- 43 · MetaHuman-Kopf an eigener Figur, Strähnenhaar, Regentropfen, Messfallen (selbst erlebt, 5.9.0, RTX 5090,  (Z. 680–691)
- 44 · Netze neu einlesen, Bereitschaft von Stoffen, Bauskripte, Haarfarbe, Editorlicht (selbst erlebt, 5.9.0, R (Z. 692–701)
- 45 · Netze ohne Stoff, Bauskripte in Endlosschleife, Prüfung an der falschen Datei, Partner-KI und private Fot (Z. 702–710)
- 46 · Gesicherte 5.8/5.9-Fehler aus Quelltextprüfung und Herstellerbelegen (29.12.2026, nicht im Spiel getestet (Z. 711–729)
- 47 · Engine-Regler mit teurem Rückruf: ein Umstellen je Aufnahme legt die ganze Welt neu an (0,5 statt 45 Bild (Z. 730–736)
- 48 · Scharfe Texturen laden nur mit rund 90 MB/s nach: 50-MB-Grenze, und Einträge im falschen Ini-Abschnitt (Z. 737–744)
- 49 · Nacht wird nach einem Zeitsprung taghell oder später vollkommen schwarz (UE 5.9, selbst gemessen, 30.12.2 (Z. 745–750)
- 50 · Bauen per Python: acht Fallen eines Vormittags (selbst erlebt, 5.9.0, RTX 5090, 30.12.2026, 10:00 Uhr) (Z. 751–760)
- 51 · Senkrechte Fäden am Himmel, „springende Bäume“: die kleine Quixel-Erle NIE verwenden (selbst erlebt und b (Z. 761–768)
- 52 · Drei Fallen beim Messen der Bildrate (selbst erlebt, 5.9.0, RTX 5090, 30.12.2026, 21:21 Uhr) (Z. 769–773)
- 53 · Absturz: DLSS-Zwischenbilder beim Verlust des Vordergrunds im exklusiven Vollbild (selbst erlebt, 5.9.0,  (Z. 774–776)
- 54 · Absturz: Wechsel der DLSS-Stufe, während die dynamische Auflösung im selben Bild einschaltet (selbst erle (Z. 777–779)
- 55 · Verschiebung (Tessellation) auf Nanite-Landschaften läuft bis in mehrere hundert Meter mit (selbst gemess (Z. 780–782)
- 56 · `r.ScreenPercentage` taugt nicht zum Testen von DLSS-Stufen (selbst erlebt, 5.9.0, 30.12.2026, 23:33 Uhr) (Z. 783–785)
- 57 · Schrift, Karte und Instrumente wandern in den DLSS-Zwischenbildern mit der Straße mit (im Film nachgewies (Z. 786–788)
- 58 · Kaputter Stoff wird mitgespeichert: `recompile_material` meldet den Fehler nur beim ersten Mal (selbst er (Z. 789–791)
- 59 · Kommentar mitten in einer langen Zeile verschluckt den Rest (selbst erlebt, 31.12.2026, 00:50 Uhr) (Z. 792–794)
- 60 · Neue Stoffinstanz ist weiß: Beim Wechsel des Elternstoffs gehen die Bilder verloren (selbst erlebt, 5.9.0 (Z. 795–797)
- 61 · HLSL im Custom-Knoten: `for(int k…)` und später `float k` beißen sich (selbst erlebt, 5.9.0, 31.12.2026,  (Z. 798–800)
- 62 · Bildrate an der falschen Stelle gemessen (selbst erlebt, 31.12.2026, 01:33 Uhr) (Z. 801–803)
- 63 · Graskarten gerechnet, bevor die Bilder geladen sind: Seegrund-Felsen auf dem ganzen Land (selbst erlebt,  (Z. 804–806)
- 64 · „Mehrfach ausführbar“ stimmt nicht: Setzskript verschiebt relativ und erkennt kleine Unterschiede nicht ( (Z. 807–809)
- 65 · Absturz „PerInstancePrevTransform.IsValidIndex“ bei bewegten Instanzen (selbst erlebt, 5.9.0, 31.12.2026, (Z. 810–812)
- 66 · Landschaftsgras schwebt über Boden mit Nanite-Verschiebung (selbst erlebt, 5.9.0, 31.12.2026, 06:44 Uhr) (Z. 813–815)
- 67 · Blick bleibt nach dem Hinsetzen nach hinten gerichtet (selbst erlebt, 31.12.2026, 06:55 Uhr) (Z. 816–818)
- 68 · Geländeabtrag läuft unter der Straße aus: Grube vor der Einfahrt (selbst erlebt, 31.12.2026, 07:52 Uhr) (Z. 819–821)
- 69 · Falsche EULA-Fassung gelesen (Webrecherche, 31.12.2026) (Z. 822–824)
- 70 · Zwischenbilder (DLSS-G) deckeln die echte Bildrate (selbst erlebt, 5.9.0, 31.12.2026) (Z. 825–827)
- 71 · Lokale Schattenlichter viel zu fein: Lagerfeuer und Scheinwerfer kosten bis 8 fps (selbst erlebt, 5.9.0,  (Z. 828–830)
- 72 · Neue Weichschatten von 5.9 (SPCSS) wirken härter als die alten (selbst erlebt, 5.9.0, 31.12.2026) (Z. 831–833)
- 73 · Standbilder 0,3 bis 0,8 s ohne Laden: Aufräumen des Skelettspeichers (5.9.0, 31.12.2026, Ursache sehr wah (Z. 834–836)
- 74 · UnrealEditor -game wartet beim Nachladen auf jedes Netz (selbst erlebt, 5.9.0, 31.12.2026) (Z. 837–839)
- 75 · Messfalle: gemessen wurde nicht der Ort, den man meint (selbst erlebt, 31.12.2026) (Z. 840–842)
- 76 · Pflanzen in der Sonne fast schwarz: gespiegelte Instanzen mit zweiseitigem Stoff (selbst erlebt, 5.9.0, 3 (Z. 843–845)
- 77 · Rasenhalme pechschwarz: Weltnormalen im zweiseitigen Stoff (selbst erlebt, 5.9.0, 31.12.2026) (Z. 846–848)
- 78 · Bauteile gleichmäßig viel zu dunkel: V der zweiten UV-Lage beim FBX-Einlesen gespiegelt (selbst erlebt, 5 (Z. 849–851)
- 79 · Unsichtbare Hindernisse: Stoßkörper-Daten passen nicht mehr zu den gesetzten Bäumen (selbst erlebt, 31.12 (Z. 852–854)
- 80 · Schatten-Regler falsch verstanden: WPODisableDistance ist bei der Sonne ein Schalter (selbst erlebt, 5.9. (Z. 855–857)
- 81 · Rückspiegel und andere Szenenaufnahmen: teuer durch Grundlast, nicht durch Bildpunkte (selbst gemessen, 5 (Z. 858–860)
- 82 · Sonnenlicht blitzt im ganzen Bild: Zufallsversatz der Wolken würfelt auch die Schattenkarte (selbst erleb (Z. 861–863)
- 83 · Hinter dem Kartenrand gilt still der letzte Randwert: Auto unter der Welt, Steine am Himmel (selbst erleb (Z. 864–866)
- 84 · Schatten der Spielfigur ohne Kopf oder Körper: verdeckte Teile werfen keinen Schatten (selbst erlebt, 5.9 (Z. 867–869)
- 85 · Himmelsschlitze und Kulissen zwischen Geländestücken (selbst erlebt, 5.9.0, 30.12.2026) (Z. 870–872)
- 86 · Gras, Reifen und Hände am Bildrand schubweise weich: meist DLSS-Zwischenbilder, nicht die Pflanze (am Fil (Z. 873–875)
- 87 · Einzelne Ähren blitzen schwarz: ganze 8er-Kacheln, OFFEN (am Film gemessen, 5.9.0, 31.12.2026) (Z. 876–878)
- 88 · Felswand mit langen Schlieren, obwohl der Stoff schon dreiseitig projiziert (selbst erlebt, 5.9.0, 30.12. (Z. 879–881)
- 89 · Figur und Haar rucken beim Laufen: Gehplanung springt an, Kamera doppelt verzögert (am Film und im Rechen (Z. 882–884)
- 90 · Schwarze Striche und Fetzen fliegen durchs Bild: Kamera steckt im eigenen Körper oder im Baum (selbst erl (Z. 885–887)
- 91 · Rad rollt bergab nicht: Einsinken und Rollwiderstand doppelt gezählt, Autowerte am Fahrrad (selbst erlebt (Z. 888–891)
- 92 · Schnellreise zeigt den Ladebildschirm, danach steht man am alten Ort (selbst erlebt, 31.12.2026) (Z. 892–894)
- 93 · Bildrate klebt fest auf 36,0 fps, Grafikkarte nicht ausgelastet (selbst erlebt, 5.9.0, Streamline, 30.12. (Z. 895–897)
- 94 · Staubwolke an einer senkrechten Linie abgeschnitten (selbst erlebt, 5.9.0, 29.12.2026) (Z. 898–900)
- 95 · Jacke mit tiefer Mittelfalte im Rücken: Gewichte, nicht Falten im Netz (selbst erlebt, 29.12.2026) (Z. 901–903)
- 96 · Pfeil auf der Karte zeigt immer nach Osten (selbst erlebt, 29.12.2026) (Z. 904–906)
- 97 · Anzeige zeigt beim Ausblenden kurz den falschen Zustand (selbst erlebt, 30. und 31.12.2026) (Z. 907–909)
- 98 · Außenspiegel halb abgeschnitten, Schildpfosten hohl: Löcher und verkehrte Flächen in eigenen Netzen (selb (Z. 910–912)
- 99 · Rad klingt auf der Holzbrücke nach Erde (selbst erlebt, 31.12.2026; Hörprobe steht aus) (Z. 913–915)
- 100 · Maskierte Baumstoffe auf dem langsamen Rasterweg: großer Verdacht, gemessen kein Gewinn (selbst gemessen, (Z. 916–918)
- 101 · Alt gegen alt gemessen: Der Schalter existierte nicht (selbst erlebt, 31.12.2026) (Z. 919–921)
- 102 · Schutzprüfsumme über die ganze Datei hält den Bau grundlos auf (selbst erlebt, 31.12.2026) (Z. 922–924)
- 103 · Gestrichelte schwarze Linien im Bild, aber nur auf Prüffotos in Fahrt (selbst erlebt, 5.9.0, 31.12.2026) (Z. 925–927)
- 104 · Wandstücke fehlen, sobald man dem begehbaren Haus nahe kommt (selbst erlebt und behoben, 31.12.2026) (Z. 928–930)
- 105 · Felsen werden nach einem Ortswechsel nie ganz scharf (selbst gemessen, 5.9.0, 31.12.2026) (Z. 931–933)
- 106 · Zurücksetzendes Verkehrsauto wandert seitlich (Hinweis eines kostenlosen Modells, am Quelltext bestätigt, (Z. 934–936)
- 107 · Grenze gilt für die Maus, aber nicht für die Taste (selbst erlebt, 01.01.2027; Behebung im Quelltext, Spi (Z. 937–939)
- 108 · Als behoben gemeldet, aber die Teile liegen elf Meter unter der Erde (selbst erlebt, 01.01.2027) (Z. 940–942)
- 109 · Importierte Bauteile stehen spiegelverkehrt (am Netz bewiesen, 01.01.2027; eingebaut und im Spiel gesehen (Z. 943–945)
- 110 · 57 GB Arbeitsspeicher, davon nur rund 20 GB Spiel (selbst gemessen, 5.9.0, 01.01.2027) (Z. 946–948)
- 111 · Neuer Wert im Quelltext bleibt wirkungslos, weil eine Wertedatei ihn überschreibt (bewiesen, 01.01.2027) (Z. 949–951)
- 112 · Importskript setzt den Grundstoff zurück, die Verformung im Stoff fällt still aus (bewiesen, 01.01.2027) (Z. 952–954)
- 113 · „Material references too many MaterialParameterCollections“ bricht eine Sammelübersetzung ab (5.9.0, 01.0 (Z. 955–957)
- 114 · „imports must be at the top level of the script“ (Python über den MCP-Weg, 5.9, 01.01.2027) (Z. 958–960)
- 115 · ShowFlags blenden instanzierte Skelettbäume nicht aus, die Obergrenze ist dann wertlos (bewiesen, 5.9.0,  (Z. 961–963)
- 116 · Aufbau eines Sammeleinbaus: erzeugte Dateien nie von Hand ändern (eigener Fehler, 01.01.2027) (Z. 964–966)
- 117 · Absturz in InstancedStaticMesh.cpp:1194 beim Aufbau von Pflanzengruppen (Quelltext belegt, 5.9.0, 01.01.2 (Z. 967–969)
- 118 · Schnurgerade Kanten und Stufen im Boden, wo Karten mit wenigen Punkten gemischt werden (gerechnet, 01.01. (Z. 970–972)
- 119 · Schrift aus einer variablen Schriftdatei wirkt zerschnitten, wenn man sie in Holz fräst (Blender nach Unr (Z. 973–975)
- 120 · Physikalisch richtige Fußabdrücke wirken viel zu tief (01.01.2027) (Z. 976–978)
- 121 · Absturz in FrontLayerTranslucency.cpp:254, wenn eine Konsolenvariable je Ansicht im Zeichenfaden umgescha (Z. 979–981)
- 122 · Ein einziger fehlender Eintrag verwirft stillschweigend eine ganze Datendatei (eigener Fehler, 01.01.2027 (Z. 982–984)
- 123 · Spiegelbild der Bäume im Wasser verschwindet beim Umsehen (Film, Quelltext und Messung, 5.9.0, RTX 5090,  (Z. 985–987)
- 124 · Modell bleibt pechschwarz, obwohl Farbe und Stoff stimmen: Flächenrichtungen zeigen nach innen (Blender n (Z. 988–990)
- 125 · Bildrate fällt nach einem reinen Bodenumbau auf weniger als die Hälfte: Bodenformel steckt auch in jedem  (Z. 991–993)
- 126 · Ausreißer in der Bildrate als Durchbruch gemeldet (eigener Fehler, 01.01.2027) (Z. 994–996)
- 127 · Weiche Übergänge im Boden erzeugen ausgestanzte Scheiben (Bildprüfung an 18 Orten, 01.01.2027) (Z. 997–999)
- 128 · Gesamte Prüfung läuft ins Leere, weil eine Ortsliste Windows-Zeilenenden hat (eigener Fehler, Git Bash, 0 (Z. 1000–1002)
- 129 · Editor braucht beim Berechnen der Graskarten bis 130 GB Arbeitsspeicher (5.9.0, 101 Geländeteile, 01.01.2 (Z. 1003–1005)
- 130 · Klobiger Kasten am Auto: Innenverkleidung stößt durch die Außenhaut (Messung, 01.01.2027) (Z. 1006–1008)
- 131 · Gras fehlt am Straßenrand, obwohl die Graskarten stimmen: ein eigener Ladefilter löscht es (am Code und a (Z. 1009–1011)
- 132 · Zwei Prüfer sagen „Weg ist zugewachsen“, im Spiel ist er sauber (Code-Review gegen Bild, 01.01.2027) (Z. 1012–1014)
- 133 · Steine „schweben“ laut Liste, liegen aber auf Fels (Messung im Editor, 01.01.2027) (Z. 1015–1017)
- 134 · Editor-Python bricht ab: „imports must be at the top level of the script“ (5.9.0, 01.01.2027) (Z. 1018–1020)
- 135 · Regler ohne Wirkung, weil das falsche Nachbearbeitungsvolumen geändert wird (am Quelltext belegt, Bildpaa (Z. 1021–1023)
- 136 · Nasser Fels wird bei Regen heller statt dunkler (Bildpaar, 01.01.2027) (Z. 1024–1026)
- 137 · Bildrate im echten Spiel ein Drittel niedriger als im Testlauf (Verdacht, noch nicht bestätigt, 5.9.0, 01 (Z. 1027–1029)
- 138 · Bugwelle im Wasserstoff kaum sichtbar, aber teuer (gemessen, 01.01.2027) (Z. 1030–1032)
- 139 · Asphalt sieht aus wie Sandbeton, obwohl echte Asphalt-Scans geladen sind (am Bild, 01.01.2027) (Z. 1033–1035)
- 140 · Rundstrecke: zuerst im vorhandenen Wegenetz suchen, dann bauen (01.01.2027) (Z. 1036–1038)
- 141 · Echte Markennamen in Texturen vor dem Verkauf (01.01.2027) (Z. 1039–1041)
- 142 · Eingleisige Bahn nach Fahrplan: erst der ganze Tag als Rechnung, dann der Einbau (01.01.2027) (Z. 1042–1044)
- 143 · Zeichenfaden zeigt hohe Zeit, bremst aber nicht (ausgewertet, 5.9.0, 01.01.2027) (Z. 1045–1047)
- 144 · Leere Testwelt hängt an der Bildbegrenzung: Schichten wirken zu billig (gemessen, 5.9.0, 01.01.2027) (Z. 1048–1050)
- 145 · Rücklesen großer Konsolenwerte: Unreal rundet auf sechs Stellen (gemessen, 5.9.0, 01.01.2027) (Z. 1051–1053)
- 146 · Höchstens 64 Texturen je Shader, die Engine zählt mit (gemessen, 5.9.0, 01.01.2027) (Z. 1054–1056)
- 147 · Stofffunktion per Skript neu gebaut: Alle Stoffe verlieren still ihre Verbindungen (gemessen, 5.9.0, 01.0 (Z. 1057–1059)
- 148 · Gras: Windgrenze der Engine schneidet auch die Lage ab, nicht nur den Wind (Quelltext, 5.9.0, 01.01.2027) (Z. 1060–1062)
- 149 · Ein Rücksprung im Custom-Knoten hält den teuren Farbteil in der Rasterung (gemessen, 5.9.0, 01.01.2027) (Z. 1063–1065)
- 150 · Runtime Virtual Texture bleibt leer, Boden in der Ferne schwarz (gemessen und Quelltext, 5.9.0, 01.01.202 (Z. 1066–1068)
- 151 · Gras und Kleinpflanzen fehlen nach Bodenbau oder Speichern der Karte: Graskarten leer oder mit falschen H (Z. 1069–1090)
- 152 · Befehle und Regler, die es gar nicht gibt oder die im laufenden Spiel nichts tun (gemessen, 5.9.0, 01.01. (Z. 1091–1097)
- 153 · Rechner stürzt beim Beenden des Testspiels ab: Bild weg, dann reagiert nichts mehr (erlebt, 5.9.0, Treibe (Z. 1098–1111)
