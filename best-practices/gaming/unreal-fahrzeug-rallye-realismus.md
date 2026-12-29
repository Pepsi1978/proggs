# Autos, Rallye-Gefühl und Schotterstraßen auf Spitzenniveau (Unreal Engine 5.9)

**Stand:** 25.12.2026 20:40 · **Anker:** Unreal Engine 5.9.0 · Ergänzt `unreal-fahrzeug-rallye-und-staub.md` (Physikgrundlagen, Staub). Kürzel: [B] = belegt mit Quelle, [Q] = Engine-Quelltext, [P] = Beispielprojekt, [A] = eigene Ableitung oder Schätzung.

Selbst im Bild bestätigt: Steine als einzelne Kuppen im Bodenmaterial (drei Raster, Höhe in der Nanite-Verschiebung, Steigung analytisch in die Normale, Farbe je Stein) geben einer Fahrbahn auch flach von der Seite echte Struktur; lose und dicht auf Mittelgrat und Rand, eingedrückt und selten in den Fahrspuren.

Kurzfassung: `unreal-fahrzeug-rallye-realismus-kurzcheck.md`

## 1. Aussehen

### 1.1 Was zu GTA 6 belegt ist (erschienen am 19.11.2026)
| Aussage | Güte | Beleg |
|---|---|---|
| Globale Beleuchtung und Spiegelungen per Raytracing auf PS5 und PS5 Pro, Raytracing-Schatten nur auf der Pro | [B] Presse nach Digital Foundry | https://vgtimes.com/gaming-news/175004-ray-tracing-realistic-physics-and-30-fps-digital-foundry-takes-a-technical-deep-dive-into-gta-6.html |
| Intern 1440p, 30 Bilder/s; Pro skaliert mit PSSR auf 4K | [B] ebenda | ebenda |
| Raytracing-Spiegelungen auf durchsichtigen Flächen (Scheiben, Spiegel, Brillen) werden besonders hervorgehoben | [B] Zweitquelle | https://consolepulse.com/multiplatform/gta/news/gta-6-ps5-graphics-digital-foundry-analysis |
| Verformbare Karosserieteile, die das Fahrverhalten ändern; Geländeverformung bei Geländerennen | [B] | vgtimes wie oben |
| Trailer 2: mehrere bewegte Spiegelungen am Auto, Innenraum über Raytracing-GI ausgeleuchtet | [B] | https://libertycity.net/news/gta-6/8997-digital-foundry-analyzes-gta-6s-second.html |
| Autos setzen Staub und Schmutz an; Reifen verlieren Luft | [B] schwach (Fanquelle) | https://timesaver.gg/blog/gta-6-car-damage-driving-physics-confirmed-2026 |

**Nicht belegt** (keine Quelle gefunden): Aufbau des Lacks (Klarlack, Flitter, Orangenhaut), Reifenabplattung, Scheinwerferoptik, Werte zum Schmutzaufbau. Alles dazu unten ist eigene Vorgabe.
Folgerung [A]: Der sichtbare Vorsprung kommt aus Raytracing-Spiegelungen (auch auf Glas), Licht im Innenraum, Kontaktschatten und Physik. Das Vorbild rechnet 1440p bei 30 Bildern, auf einer 5090 ist dafür Luft.

### 1.2 Lack
Stand [P] `Werkzeug/bau/53_auto_import.py:55-72`, `modell.json`: Shading Model Clear Coat (alt, nicht Substrate), Klarlack 1,0, Klarlackrauheit 0,02 (nass 0,04), Grundfarbe linear 0,078/0,082/0,0895, Metall 0,8, Rauheit 0,33, Flitter „Flocken“ als Normale und Helligkeit, Kachel 4 cm, Stärke 0,16.

Die Schwachstelle: `r.ClearCoatNormal` steht ab Werk auf 0 und ist nur beim Start änderbar [Q] `ENG/Source/Runtime/Renderer/Private/DeferredShadingRenderer.cpp:244-253`. Damit gibt es nur eine Normale für beide Schichten: **Die Flitterkörnung verzerrt auch den Klarlack**, also die Spiegelung. Echt ist es umgekehrt, der Klarlack ist glatt (bis auf Orangenhaut), der Flitter liegt darunter.
- Mit `r.ClearCoatNormal=1` ist der normale Normaleneingang die Decklage und der Ausgabeknoten `ClearCoatBottomNormal` die Unterlage [Q] `ENG/Shaders/Private/ShadingModelsMaterial.ush:103-118`, `MaterialExpressionClearCoatNormalCustomOutput.h`.
- Orangenhaut: Wellen von rund 0,5 bis 10 mm Länge [B] https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/8920938 ; Messgeräte teilen in Bänder bis 30 mm [B] https://www.pcimag.com/articles/94460-controlling-appearance . Spielwert [A]: weiches Rauschen mit 4 bis 8 mm Wellenlänge, Neigung 0,2 bis 0,4 Grad (Normalen-XY 0,004 bis 0,007). Man sieht es nur an langen, geraden Spiegelkanten aus 1 bis 3 m.
- Flitter [A]: Korn weit unter Pixelgröße. Ab etwa 3 m Abstand die Flitternormale ausblenden und dafür die Grundrauheit von 0,33 auf 0,38 heben (sonst Grieseln).

### 1.3 Substrate in 5.9: jetzt nicht umsteigen
- `r.Substrate` steht in der Engine auf 0; neue Projekte ab 5.7 bekommen es eingeschaltet, bestehende nicht [Q] `ENG/Source/Runtime/RenderCore/Private/RenderUtils.cpp:2237-2250`. Das Projekt hat keinen Eintrag, läuft also klassisch [P] `Projekt/Config/DefaultEngine.ini`.
- Epic bietet für 5.7.3+ ein Substrate-Paket mit über 280 Autowerkstoffen (mit Glints) an [B] https://www.unrealengine.com/news/get-over-280-production-ready-automotive-substrate-materials-for-ue-5-7-free-on-fab
- Gemeldete Probleme: Substrate + Clear Coat + Lumen-Hardware-Raytracing, quadratische Farbflecken (5.7) [B] https://forums.unrealengine.com/t/ue-5-7-substrate-clear-coat-lumen-hwrt-causes-colorfill-square-artifact/2716100 ; Regression 5.9.0, Rect-Light-Glanzlicht fehlt auf Substrate-Glas [B] https://forums.unrealengine.com/t/5-9-0-regression-rect-light-specular-highlight-disappears-on-substrate-glass-with-ray-traced-translucency/2881899
- [A] Umsteigen hieße alle Materialien neu übersetzen, auch das sehr große Bodenmaterial. Clear Coat mit zweiter Normale bringt fürs Auto den größten Teil des Gewinns.

### 1.4 Spiegelungen (Lumen und Raytracing in 5.9)
Stand [P]: Hardware-Raytracing an, `r.ScreenPercentage=66.7`.
- `r.Lumen.HardwareRayTracing.LightingMode` steht auf 0: Spiegelungen zeigen nur den Surface Cache (vereinfachte Flächen). Wert 2 rechnet am Treffpunkt das echte Material, nur für Spiegelungen [Q] `.../Renderer/Private/Lumen/LumenHardwareRayTracingCommon.cpp:36-44`.
- `r.Lumen.TranslucencyReflections.FrontLayer.EnableForProject` steht auf 0: Scheiben bekommen nur die „glänzende“ Ersatzspiegelung aus dem Radiance Cache [Q] `.../Renderer/Private/FrontLayerTranslucency.cpp:25-39`. Im Material zusätzlich „Allow Front Layer Translucency“ prüfen [Q] `.../Engine/Public/Materials/Material.h:1008-1010`. Nur die vorderste Glasschicht bekommt scharfe Spiegelungen [B] (Foren, ältere 5.x) https://forums.unrealengine.com/t/lumen-reflections-look-incorrect-on-stacked-translucent-materials/2602058
- Mehrfachspiegelung nur mit Hit Lighting: `r.Lumen.Reflections.MaxBounces` (0 = Post-Process-Volume) [Q] `LumenReflectionTracing.cpp:183`. Vorschlag 2.
- Nanite-Teile erscheinen in den Strahlen als Ersatznetz: `r.RayTracing.Nanite.Mode` 0 = Fallback (Vorgabe), 1 = echtes gestreamtes Netz [Q] `.../Engine/Private/Rendering/NaniteResources.cpp:196-208`. Sehen Spiegelungen des eigenen Wagens eckig aus: beim Auto den Fallback-Fehler klein stellen oder Mode 1 messen [A].

### 1.5 Scheiben, Schmutz, Licht, Reifen, Innenraum
**Scheiben** [P]: klares Glas Deckung 0,10, dunkles 0,86, Rauheit 0,02. Passt [A] zu rund 75 bis 80 % Durchlass vorn und 15 bis 25 % hinten (vorn mindestens 70 % in Europa [B] https://eur-lex.europa.eu/eli/reg/2014/43(2)/oj/eng , Zahl für Privacy-Glas geschätzt). Fehlt [A]: Wischbogen auf der Frontscheibe (Staub darin ×0,15, außerhalb ×1,0) und die Spiegelung der Armaturenbrett-Oberseite in der Frontscheibe von innen (rund 4 % je Glasfläche, zusammen etwa 8 %, Physik). Das ist eines der stärksten Zeichen für „echtes Auto“.

**Staub je Bauteil** [A] (Faktor auf den vorhandenen Staubwert, unterhalb 0,7 m Höhe jeweils voll): Heck und Heckklappe 1,0; Seiten unten 0,8, nach hinten zunehmend; Radläufe 1,0; Felgen 0,6; Seiten oben 0,35; Front 0,3 (dafür Steinschlag und Insekten); Dach und Haube 0,15. Voller Film nach 5 bis 10 km trockenem Schotter, Regen wäscht in 2 bis 5 min Fahrt auf 0,3 herunter.

**Scheinwerfer** [P] `SeeAutoGestalt.cpp:374-386`: zwei SpotLights, 18 000 cd, Kegel 9/34 Grad, 4300 K, Reichweite 140 m, kein IES, keine Lichtfunktion. Fehlt [A]: Abblendlicht mit scharfer Hell-Dunkel-Grenze (IES-Profil oder Lichtfunktion), Linsenglas vor dem leuchtenden Kern, und Licht auf der Staubfahne (ist unbeleuchtet gerechnet [P] `auto-stand.md` Abschnitt 7; die zwei Lampenkegel im Ballenmaterial selbst rechnen).

**Reifenverformung:** Reifennetz ist starr [P]. Aus Radlast und Reifenfeder 220 kN/m [P] `FahrKern.h` folgt eine Einfederung von rund 20 mm vorn und 15 mm hinten [A]. Die Flanke eines 215/60 R17 ist 129 mm hoch [B] https://www.thetyrelab.com/215-60-r17 . Umsetzung im Reifenmaterial per World Position Offset [A]: Punkte unter der Aufstandsebene auf die Ebene ziehen, Flanke dort um die halbe Einfederung ausbeulen, sichtbar 12 bis 18 mm (Aufstandslänge dann rund 18 bis 22 cm). Bei Nanite `MaxWorldPositionOffsetDisplacement` auf 3 cm setzen [Q] `Material.h:1242`.

**Schatten unter dem Wagen** [A]: Sonnenlicht `ContactShadowLength` 0,02 bis 0,05 (Bildschirmanteil) [Q] `LightComponent.h:132`; dazu ein weiches Abdunkel-Decal unter dem Wagen (Deckung 0,35 in der Mitte, 0 am Umriss + 20 cm), weil Kontaktschatten außerhalb des Bildes abreißen.

**Spaltmaße** sind durch das Abstandsfeld gleichmäßig [P] `auto-modell-stand.md`. Gegen Flimmern an Fugen und Flanschen: Materialschalter „Normal Curvature to Roughness“ [Q] `Material.h:999-1001`.

**Rückspiegel:** Aufbau steht [P] `SeeSpiegel.cpp`. Für Licht darin zählt nur: Aufnahme in HDR mit derselben festen Belichtung wie das Hauptbild, damit tiefe Sonne und Scheinwerfer des eigenen Staubs im Hauptbild überstrahlen [A].

### 1.6 Das sollten wir jetzt ändern (nach Wirkung)
Umsetzung in UE 5.9: Projekteinstellungen, `53_auto_import.py` (Materialien), `SeeAutoGestalt.cpp`. Die Schalter in Punkt 1, 2 und 8 sind im 5.9-Quelltext geprüft.

1. `r.Lumen.HardwareRayTracing.LightingMode=2`, `r.Lumen.TranslucencyReflections.FrontLayer.EnableForProject=1`, Spiegelungs-Bounces 2 (DefaultEngine.ini unter `[/Script/Engine.RendererSettings]`, Kosten mit `stat GPU` messen).
2. `r.ClearCoatNormal=1`; Lack: Normaleneingang = Orangenhaut (4 bis 8 mm, XY 0,005), `ClearCoatBottomNormal` = Flitter (4 cm Kachel, Stärke 0,16, ab 3 m ausblenden). Klarlackrauheit 0,02 bleibt.
3. Reifen abplatten (WPO, 15 mm sichtbar, Flanke 7 mm ausbeulen).
4. Kontaktschatten 0,03 und Abdunkel-Decal 0,35 unter dem Wagen.
5. Staub nach Zonen (Werte oben) mit Wischbogen auf der Frontscheibe.
6. Armaturenbrett-Spiegelung in der Frontscheibe (Innenkameras, Stärke 0,08).
7. Abblendlicht mit IES-Grenze; die zwei Kegel auch in der Staubfahne rechnen.
8. „Normal Curvature to Roughness“ an Lack, Glanzschwarz, Chrom, Glas. Nicht auf Substrate umstellen.

---

## 2. Klang

### 2.1 Wie es andere bauen
| Verfahren | Kern | Beleg |
|---|---|---|
| Schleifen je Drehzahl, getrennt mit und ohne Last | Aufnahmen etwa alle 500 /min, weiter verstimmt klingt gezogen; noch am weitesten verbreitet | [B] https://www.boomlibrary.com/blog/the-car-engine-sound-primer-mike-caviezel/ |
| Körnige Synthese (REV u. a.) | je eine Hochlauf- und Ausrollaufnahme von etwa 10 s, in Körner zerlegt; wenig Speicher, mehr Rechenzeit, teils synthetisch | [B] ebenda, https://designingsound.org/2014/08/11/vehicle-engine-design-project-cars-forza-motorsport-5-and-rev/ |
| Rechnung | bildet den Motortakt nach (z. B. AudioMotors) | [B] https://mcvuk.com/development-news/how-to-make-racing-car-engines-roar-using-audiomotors-fmod/ |
| EA Sports WRC | echte Aufnahmen moderner und historischer Wagen, wenig Hall | [B] https://www.ea.com/news/deep-dive-gameplay |
| Codemasters Innenraum | Raumklang-Mikrofone in vielen Rallye-Karosserien | [B] https://www.sennheiser.com/en-lt/stories/pro-talk/chris-jojo |
| DiRT Rally | eigens aufgenommen: Schotterwurf, Wastegate, Heulen des geradverzahnten Getriebes | [B] https://en.wikipedia.org/wiki/Dirt_Rally |

**Bausteine in 5.9** [Q]: eigener `USynthComponent` (so macht es das Projekt), MetaSounds mit Granulator-Knoten nur im Plugin `Experimental/MetasoundExperimental` (`MetasoundGranulatorNode.h`), `UGranularSynth` im Plugin `Runtime/Synthesis`, `Runtime/AudioMotorSim` (als experimentell gekennzeichnet; rechnet Drehzahl und Gänge, erzeugt selbst keinen Klang). Empfehlung [A]: beim eigenen Synthesizer `AutoKlang` bleiben, er passt zu stufenlosem Getriebe und E-Maschine besser als Schleifen.

### 2.2 Kompakt-SUV mit Hybrid: was zu hören sein muss
- Vierzylinder zündet mit `Drehzahl/30` Hz (1 500 /min = 50 Hz, 5 200 /min = 173 Hz). Atkinson-Betrieb [A]: weich, wenig Bellen.
- Stufenlos: Drehzahl springt bei Vollgas hoch und bleibt, das Tempo zieht nach (`AntriebKern` vorhanden).
- E-Maschine: Ordnungen 8, 24, 48 der MG2-Drehzahl sind eingebaut [P] `AutoKlangKern.cpp:10-11`; bei 50 km/h (4 932 /min) sind das 658 Hz, 2,0 kHz, 3,9 kHz.
- Umrichter: Grundschaltfrequenzen um 4 kHz kommen in Patenten vor, für dieses Modell nicht belegt [B] https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/10044317 . Spielwert [A]: sehr leiser Ton bei 4 bis 5 kHz mit Seitenbändern im Abstand der doppelten elektrischen Frequenz, nur bei Strom (Anfahren, Rückgewinnen).

### 2.3 Rallyewagen
Turbo, Abblasen, Fehlzündungen (Anti-Lag), geradverzahntes Getriebe mit deutlichem Heulen und harten Schaltschlägen, Steinhagel. Der Schalter „Rallye“ im Spiel ändert Fahrwerk und Reifen, der Antrieb bleibt Hybrid [P] `FahrKern.cpp`. [A] Nur Auspuff 4 dB lauter und heller, kein erfundenes Turbogeräusch.

### 2.4 Reifen, Steine, Wind, Klappern, Hall
- Rollgeräusch wächst mit `30·log v`, rund 9 dB je Tempoverdopplung [B] https://www.trl.co.uk/uploads/trl/documents/LR601.pdf , https://www.ioa.org.uk/system/files/publications/PM%20NELSON%20THE%20GENERATION%20OF%20LORRY%20TYRE%20NOISE.pdf (ältere Straßenmessungen, Physik unverändert). Das sind Amplitude `v^1,5`; im Code 1,6 und 1,2 [P] `AutoKlangKern.cpp` `Stelle()`: passt.
- Wind [A] (Faustregel für Strömungsgeräusch, hier ohne Quelle): etwa `60·log v`, also Amplitude `v^3`. Im Code `v^2,2`: oben zu leise, unten zu laut. (Widerspruch zu `unreal-fahrzeug-rallye-und-staub.md` Abschn. 6.3 mit `v²`; für `v³` fehlt eine belegte Messung oder Primärquelle — vor Übernahme am Klang gegen echte Aufnahmen abgleichen; berichtigt 29.12.2026, Abgleich mit `unreal-fahrzeug-rallye-und-staub.md` 6.3.)
- Schotterknistern: Impulse je Meter Weg, rund 2 000 /s bei 72 km/h [P]. Gut als Teppich.
- **Fehlt: Treffer im Radkasten** [A]: eigene Schicht je Rad, Rate `0,5 · v[m/s] · Steine` je Sekunde (bei 72 km/h auf losem Belag etwa 10), zwei Klangfarben: Kunststoffschale dumpf 200 bis 900 Hz, Blech am Boden hell 1 bis 3 kHz; 30 bis 150 ms Streuung; Hinterräder lauter als vorn.
- Links und rechts getrennt [A]: Heute Mittel aller Räder [P] `FBild::Steine, Rau`. Je Seite getrennt hört man, wenn ein Rad auf den losen Grat gerät.
- Klappern [A]: auslösen, wenn die senkrechte Beschleunigung sich schneller als 50 m/s³ ändert.
- Innen [P]: Außengeräusche über Tiefpass 1,5 kHz, Motor und E-Maschine ungefiltert. [A] Motor innen Tiefpass 2,5 kHz, E-Heulen −6 dB.
- Hall [P]: keiner; `bAllowSpatialization=false` (`SeeAutoKlang.cpp:10`). [A] Außenkameras: zwei Echos von den Waldrändern (Abstand 5 bis 10 m = 30 bis 60 ms, −18 bis −24 dB, Tiefpass 3 kHz). Innen reicht fast nichts (Nachhall um 0,1 s).

### 2.5 Kostenlose Aufnahmen (nur Adressen, nichts geladen; Lizenz vor Gebrauch auf der Seite prüfen)
| Adresse | Inhalt | Lizenz | Größe, Länge |
|---|---|---|---|
| https://freesound.org/people/felix.blume/sounds/668552/ | Geländewagen, Schotter und Pfützen, Mikrofon am Fenster | CC0 | 186,5 MB, 11:19 |
| https://freesound.org/people/felix.blume/sounds/685233/ | schnelle Fahrt auf Erdstraße, durchs Fenster | CC0 | 104,2 MB, 3:10, 96 kHz |
| https://freesound.org/people/felix.blume/sounds/685230/ | Schotter, außen hinter dem Rad | CC0 | 92,6 MB, 2:48, 96 kHz |
| https://freesound.org/people/TRP/sounds/577501/ | Räder langsam auf Schotter | CC0 | 14,9 MB, 3:40 |
| https://freesound.org/people/cognito%20perceptu/sounds/97605/ | Fahrt auf Schotter | CC0 | 4,9 MB, 0:29 |
| https://freesound.org/people/jaromarsalek/sounds/377133/ | Rallyewagen fährt vorbei | CC0 | 1,8 MB, 0:11 |
| https://freesound.org/people/Marschal/sounds/718299/ | im SUV auf Schotter, leise Stimmen | CC0 | 454 KB, 0:56 |
| https://freesound.org/people/OBXJohn/sounds/251661/ | Anhängerreifen auf Schotter (wie Hagel) | CC0 | 201 KB, 0:13 |
| https://freesound.org/s/476833/ | Fahrt im Kompakt-Hybrid (Yaris) | **CC BY 4.0**, Nennung „klankbeeld“ und freesound.org | 239,3 MB, 25:31 |

Keine CC0-Aufnahme für Steinschlag am Unterboden gefunden (Suche auf freesound leer).

### 2.6 Das sollten wir jetzt ändern
Umsetzung in UE 5.9: alles im vorhandenen `USynthComponent` (`AutoKlangKern`, `SeeAutoKlang`), kein MetaSounds-Umbau.

1. Radkasten-Treffer als eigene Schicht (Rate und Klangfarben oben), an `Steine` und Radtempo gekoppelt.
2. Schotter je Fahrzeugseite getrennt (Grat links und rechts hörbar).
3. Echos der Waldränder für Außenkameras (30 bis 60 ms, −20 dB).
4. Wind-Exponent 2,2 gegen echte Aufnahmen (2.5) abgleichen statt blind auf 3,0 zu setzen (`v³` ist unbelegte Faustregel, vgl. `v²` in `unreal-fahrzeug-rallye-und-staub.md` 6.3; berichtigt 29.12.2026), Pegel bei 100 km/h gleich lassen.
5. Innen: Motor-Tiefpass 2,5 kHz, E-Maschinen −6 dB.
6. Klappern bei Ruck über 50 m/s³ (Armaturen, Ladung, Abdeckung).
7. Leiser Umrichterton 4 bis 5 kHz unter Last.
8. Spektrogramm des Synthesizers gegen 685233 (Schotter) und 476833 (Hybrid) vergleichen, Pegel nachstellen.

---

## 3. Fahrgefühl

Umsetzung in UE 5.9 im eigenen Rechenkern `FahrKern` (reines C++). Chaos Vehicles und Modular Vehicles bleiben in 5.9 experimentell [Q] (`Plugins/Experimental/ChaosVehiclesPlugin`, `ChaosModularVehicle`); in den gelesenen Abschnitten der 5.9-Versionshinweise steht nichts Neues dazu [B] https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes

### 3.1 Zahlen
| Aussage | Zahl | Beleg |
|---|---|---|
| Schräglaufwinkel mit größter Seitenkraft, Rallyereifen | Asphalt 6 Grad, Erde 16 Grad | [B] https://www.chassissim.com/wp-content/uploads/Rally_Dynamics_blog.pdf |
| Abfall jenseits davon auf losem Belag | deutlich über 20 Grad nur etwa 10 % | [B] ebenda (nach einer Arbeit aus Cranfield) |
| Richard Burns Rally, nachgemessen (Gemeinschaftsprojekt, kein Hersteller) | Asphalt Maximum bei 9,5 Grad (4 kN), Längsschlupf 0,12 bis 0,16; Schotter zu Asphalt Kraftschluss 0,67 | [B] https://github.com/JodusNodus/rerbr/blob/main/notes/tyre-model.md |
| Loser Belag: Kraft steigt mit dem Schlupf weiter, weil der Reifen einsinkt und einen Keil schiebt | ohne Zahl | [B] https://www.researchgate.net/publication/288662220_Tire_Modeling_for_Off-Road_Vehicle_Simulation |

Probe des Projektmodells [P]+[A]: Schotterspur 0,70 zu Asphalt 1,05 ergibt 0,667, das deckt sich mit 0,67. Mit `a_s` 9 Grad und Pflug 0,1 sind bei 16 Grad etwa 85 % der Höchstkraft erreicht: Ein Drift um 15 bis 30 Grad bleibt fangbar. Passt, nicht ändern.

**Gewichtsverlagerung** [A] (1 550 kg, Schwerpunkt 0,62 m): Bremsen mit 0,6 g nimmt der Hinterachse 2,1 kN (−32 %). Kurve mit 0,67 g verschiebt insgesamt 4,0 kN nach außen.

### 3.2 Techniken
- **Anstellen und Pendeln (Scandinavian Flick):** erst zur Kurvenaußenseite lenken, Gas weg und leicht bremsen, dann einlenken [B] https://en.wikipedia.org/wiki/Scandinavian_flick . Braucht schnelle Lenkung: heute 38 Grad/s (Serie) und 62 Grad/s (Rallye) am Rad [P] `FahrKern.h`, `FahrKern.cpp:24`.
- **Links bremsen:** beim Einlenken wenig Bremse zum gehaltenen Gas, das dreht schneller ein [B] https://dirtfish.com/archive/why-we-start-every-student-on-the-skid-pad/ . Im Projekt nimmt ESP beim Bremsen das Gas weg (`FahrKern.cpp:206`), das geht also nur mit ESP aus (richtig für das Serienauto). Mit Tastatur ist S aber 100 % Bremse.
- **Handbremse** [P]+[A]: 1 900 Nm (Rallye 3 300). Auf losem Belag blockiert die Hinterachse ab rund 1 400 Nm, passt.
- **Sprünge:** Gas nicht lupfen, kurzer Bremstipp vor der Kante hebt die Nase, beim Landen nur wenig Gas [B] https://dirtfish.com/learn/how-to/how-to-jump-a-rally-car/ . Nicken in der Luft per Gas und Bremse ist eingebaut [P] `FahrKern.cpp:306`.
- Auf Schotter Bremsen und Lenken eher nacheinander [B] https://dirtfish.com/learn/how-to/how-to-drive-on-gravel-vs-asphalt/

### 3.3 Fahrhilfen und Eingabe (Stand [P])
- Vorhanden und gut: Einschlag wird mit dem Tempo begrenzt, Gegenlenken hilft mit (`FahrKern.cpp:97-118`), Rückstellen 1,25-mal schneller.
- Gamepad: linker Stock linear, Totzone 0,08, keine Kennlinie (`SeeFahrer.cpp:96`). EA WRC bietet Totzone, Sättigung, Empfindlichkeit und Linearität getrennt [B] https://www.ea.com/able/resources/ea-sports-wrc . In 5.9 gibt es `UInputModifierResponseCurveExponential` [Q] `Plugins/EnhancedInput/.../InputModifiers.h:307`.
- Tastatur, Vergleichswert eines offenen Projekts (ein Entwickler, keine Norm): voller Einschlag in 0,17 bis 0,4 s, zurück in 0,15 bis 0,3 s [B] https://github.com/gambarini/racing/pull/75
- **Keine Vibration:** im ganzen Modul kein ForceFeedback [P] (Suche in `Spielmodul`). In 5.9: `APlayerController::PlayDynamicForceFeedback` [Q] `PlayerController.h:1324`.
- **Kein Waschbrett und keine Schlaglöcher** in Boden oder Physik [P] (Suche in `SeeKern.cpp`, `AutoBoden.cpp`, Bauskripten), obwohl `rallye.md` 2.3 sie vorsieht.

### 3.4 Kamera
Vorhanden [P] `SeeAuto.cpp:738-797`: innen 78 Grad, außen 70 Grad, +8 Grad von 30 bis 110 km/h, Kopf an 2-Hz-Feder, Blick in die Kurve, Verfolger 5,5/9 m mit 0,15/0,25 s, Richtung 60:40. EA WRC hat getrennte Blickfeldregler innen und außen und einen Wackelregler [B] EA-Seite oben.
Ergänzen [A]: Verfolger rüttelt leicht (Drehrauschen 0,1 Grad bei 12 bis 16 Hz, mal Rauheit mal `min(v/30 m/s, 1)`, mit der Kopfbewegung abschaltbar); Abstand wächst mit dem Tempo von 550 auf 600 cm und gibt beim Beschleunigen 0,15 s nach.

### 3.5 „Fühlt sich gut an, weil …“ (Startwerte, alle [A] außer [P])
| … weil | Tastatur | Gamepad |
|---|---|---|
| der Druck sofort wirkt | Gas 0 auf 100 % in 0,15 s, weg in 0,10 s | Trigger direkt |
| man schnell gegenlenken kann | Lenktempo 62 Grad/s; bei Gegenrichtung ×1,8 (rund 110 Grad/s) | Stock: Exponent 1,6, Sättigung 0,95, Totzone 0,08 |
| Tempo nicht zum Zappeln führt | Begrenzung mit Tempo bleibt [P]; Lenkhilfe Serie 1,0 | Lenkhilfe 0,6 |
| der Drift fangbar bleibt | Gegenlenkhilfe 0,82 bleibt [P]; Rallye Lenkhilfe 0,7 | Rallye 0,4 |
| man links bremsen kann | W und S zugleich: Bremse 0,35 statt 1,0 (nur ESP aus) | beide Trigger direkt |
| man den Belag spürt | – | kleiner Motor 0,15 bis 0,35 je nach Rauheit und `min(v/25, 1)` |
| Treffer Gewicht haben | Kamerastoß | großer Motor 0,6 bis 1,0 für 120 ms je Stoß |
| Blockieren merkbar ist | Klang | Puls 15 Hz bei ABS-Regelung |
| das Tempo sichtbar ist | Blickfeld +8 Grad, Rütteln, Nahes am Rand | ebenso |

### 3.6 Das sollten wir jetzt ändern
Umsetzung in UE 5.9: `FahrKern`/`AutoBoden` (eigene Rechnung, kein Chaos Vehicle), Enhanced Input in `SeeFahrer.cpp`, Kamera in `SeeAuto.cpp`.

1. Gamepad-Vibration (Belag, Stöße, ABS; Werte oben).
2. Waschbrett (0,7 m Wellenlänge, 1 bis 2,5 cm) und vereinzelte Schlaglöcher in die Bodenhöhe, die Physik und Material gemeinsam benutzen.
3. Tastatur: Gegenlenken ×1,8 schneller.
4. Tastatur: Bremse 0,35, wenn Gas gehalten wird und ESP aus ist.
5. Gamepad-Kennlinie: Exponent 1,6, Sättigung 0,95.
6. Verfolgerkamera: Rütteln 0,1 Grad und Abstand mit Tempo.
7. „Rallye“ setzt die Lenkhilfe auf 0,7 (Tastatur) bzw. 0,4 (Gamepad).
8. Reifenmodell so lassen; erst am Gerät nachstellen (Querprüfung mit RBR-Verhältnis passt).

---

## 4. Schotterstraße (grusväg, skogsbilväg)

### 4.1 Aufbau und Körnung
Trafikverket, Handbuch für private Wege [B] https://trafikverket.diva-portal.org/smash/get/diva2:1977567/FULLTEXT01.pdf
- Deckschicht 50 bis 70 mm, staubgebunden.
- Körnung im fertigen Weg, Siebdurchgang in Gewichtsprozent (Tabelle 4-11):

| Sieb mm | 0,063 | 0,5 | 1 | 2 | 4 | 8 | 16 | 22,4 |
|---|---|---|---|---|---|---|---|---|
| obere Grenze | 15 | 35 | 40 | 50 | 65 | 85 | 99 | – |
| untere Grenze | 8 | 10 | 15 | 22 | 35 | 55 | 85 | 100 |

Lesart [A]: rund 15 bis 45 % liegen über 8 mm, nur 1 bis 15 % über 16 mm, nichts über 22 mm. Also ein Splitt-Lehm-Gemisch, keine Kiesel.
- Finnische Waldwegempfehlung 0/16: Feinanteil unter 0,063 mm 8 bis 14 % [B] https://metsanhoidonsuositukset.fi/sv/atgarder/material-underhall-av-skogsbilvagar
- Querneigung: Gerade 3,0 %; Waldwege in Kurven unter 200 m Radius 5 % zur Innenseite; Fahrbahn Waldweg mindestens 4,0 m [B] Handbuch oben. Zustandsklasse 1: Dachprofil 4 %, Kurvenneigung 5,5 %; unter 2 % schlechteste Klasse [B] TDOK 2014:0135, https://tekniskhandbok.norrkoping.se/download/18.2d472b181618888b565123d/1527835564694/Bed%C3%B6mning%20av%20grusv%C3%A4glag.pdf . Loser Kies ist dort nur in Worten gestuft (von „kaum“ bis „ausgeprägte Wälle am Rand“).
- Das Projekt hat das Dachprofil schon: 3,2 % auf Schotter [P] `Werkzeug/strassen_planen.py:270`.
- Waschbrett und Ausmagern drohen bei zu wenig Feinanteil (unter 10 % unter 0,075 mm), über 20 % wird es trocken staubig und nass rutschig [B] Zweitzitat in https://github.com/JodusNodus/rerbr/blob/main/notes/tyre-model.md (nach Jones, UCPRC-GL-2017-03). Maße des Waschbretts siehe `rallye.md`.

### 4.2 Angesehene Fotos [F]
| Fundstelle | Zu sehen |
|---|---|
| `Material/Drohnenbilder_2025-06-24_21-35/see_01341.jpg` | echte Uferstraße: je Seite helle, glatte Spuren, dunklerer loser Streifen in der Mitte, grobe lose Ränder, Grasbüschel, Einmündung mit verschmierten Spuren |
| ebenda `see_01356.jpg` | Bankett und Haltebucht von oben: graue Steine etwa 1 bis 3 cm (Maßstab Fahrzeuglänge 4,36 m), dazwischen Feinmaterial mit Profilabdrücken, Graspolster; die Fahrspur selbst fast körnungslos glatt |
| ebenda `see_00151.jpg` | aus der Höhe: gleichmäßig hellgraues Band |
| https://commons.wikimedia.org/wiki/File:Tyl%C3%B6.JPG (CC0, Närke) | hell beigebraun, feste Spuren, loses Material an den Rändern |
| https://commons.wikimedia.org/wiki/File:Brunnberg2_(V%C3%A4rmland).jpg | rötlicher Kies (Farbe des örtlichen Gesteins) |
| https://commons.wikimedia.org/wiki/File:Fabodvagen1_Sweden.jpg | breit, grau, viele feine Längsstreifen |
| https://commons.wikimedia.org/wiki/File:Last_stretch_of_Carl_Fredriksens_transport_in_Norway.jpg (CC BY-SA 3.0) | Waldweg: zwei Rinnen, Grasmittelstreifen |
| https://commons.wikimedia.org/wiki/Category:Gravel_roads_in_Sweden | 87 Bilder |
| https://commons.wikimedia.org/wiki/File:Gravel_road_(close-up).jpg | runde Kiesel und Feuerstein um 30 mm: **keine** 0/16-Deckschicht, nicht als Vorlage nehmen |

### 4.3 Steine je m² und Farbe [A]
Keine Messung „lose Steine je m²“ gefunden. Abgeleitet aus Körnung und Flächendeckung (`Anzahl = Deckung / Kornfläche`), nur obenauf sichtbare Steine:

| Zone | ab 8 mm | davon ab 16 mm | Deckung loser Körner |
|---|---|---|---|
| Fahrspur (fest) | 100 bis 400 | 0 bis 5 | 2 bis 5 % |
| Mittelgrat und Spurrand | 1 500 bis 3 000 | 15 bis 60 | 40 bis 70 % |
| Randwall / Bankett | 1 000 bis 2 500 | 30 bis 100 | 50 bis 80 % |

Farbe (Augenmaß aus den Bildern, sRGB): trockene Spur um 165/162/156, loser Grat 125/121/114; nass rund 55 % der Helligkeit [P] `07_boden.py:190`. Pfützen zuerst in den Spuren (so eingebaut).

### 4.4 Abgleich mit dem Bodenmaterial
Die gerechneten Steine [P] `07_boden.py:93-107`: drei Raster 6,2 / 3,2 / 1,65 cm. Daraus folgen Steine von rund **3,3 bis 6,4 cm** (13 bis 109 je m²), **1,7 bis 3,3 cm** (290 bis 700 je m²) und 0,9 bis 1,7 cm (2 300 bis 3 200 je m²). Die beiden groben Stufen liegen weit über der 0/16-Körnung: Die Straße wirkt dadurch wie grober Schotter statt wie ein grusväg.
Spurtiefe im Material bis 6,5 cm [P] `07_boden.py:210`; für einen gepflegten Weg eher 1 bis 3 cm [A].

### 4.5 Das sollten wir jetzt ändern
Umsetzung in UE 5.9: Custom-Knoten und Verschiebung in `07_boden.py` (Nanite-Landschaft), Bodenhöhe in `SeeKern`.

1. Steinraster auf 3,0 / 1,8 / 1,0 cm (Steine etwa 1,6 bis 3,1 / 1,0 bis 1,9 / 0,5 bis 1,0 cm); Belegungsanteil grob 0,02 bis 0,12, mittel 0,20 bis 0,55, fein 0,55 bis 0,85. Ausblendschwellen mitziehen: statt 0,020 / 0,0105 / 0,0055 m etwa 0,010 / 0,006 / 0,0035 m.
2. Echte lose Steine als Instanzen auf Grat und Rand (Abschnitt 5).
3. Spurtiefe 6,5 auf 3,5 cm (schmale Wege 3,2 auf 2 cm).
4. Spur, Grat, Rand in Farbe und Rauheit klar trennen (Werte 4.3), mit leicht welliger Spurkante (±10 cm).
5. Waschbrettfelder sichtbar und fahrbar: 8 bis 20 m lang vor Kurven und an Steigungen.
6. Schlaglöcher vereinzelt, in Spuren an Senken: 20 bis 60 cm, 3 bis 6 cm tief, nach Regen mit Wasser.
7. Randwall aus losem Material 30 bis 60 cm breit, 2 bis 4 cm hoch.
8. Körnungsfarbe an das örtliche Gestein binden (grau mit einzelnen rötlichen Körnern, 10 bis 15 %).

---

## 5. Schotter in Unreal 5.9

### 5.1 Was die Nanite-Verschiebung leisten kann
Vorhanden [P] `07_boden.py:218-220`: Tessellierung an, Magnitude 0,78125 (flach 50 cm Hubbereich), Ausblenden 14 bis 5 Pixel, Steine gehen als Höhe und Normale ein.
Rechnung [A] (intern 2 560 Punkte breit bei `r.ScreenPercentage=66.7` in 4K, Blickfeld 78 Grad: rund 1 580 Punkte je Radiant; Mikrodreieck 2 Punkte, mindestens 4 je Steindurchmesser):

| Stein | als Geometrie erkennbar bis | unter 1 Bildpunkt ab |
|---|---|---|
| 1 cm | 2 m | 16 m |
| 2 cm | 4 m | 32 m |
| 4 cm | 8 m | 63 m |

Folge: Verschiebung gibt Spuren, Grat, Waschbrett und das Relief ganz nah. Einzelne Steine mit Umriss, Schatten und Kante aus Fahrerhöhe und Verfolger (ab 2 bis 6 m) brauchen echte Netze. Kollision und Raytracing sehen die Verschiebung weiterhin nicht (`3d-boden-nanite.md`).

### 5.2 Kleinsteine streuen
Empfehlung [A]: **eigene `InstancedStaticMeshComponent`en mit Nanite-Netzen**, vom C++ je 4-m-Straßenstück deterministisch gefüllt (Lage aus demselben Straßenfeld wie der Boden), Ring 40 m voraus, 10 m zurück.
- Fläche: Grat plus zwei Ränder, zusammen rund 1,5 m breit, also 75 m². Bei 150 bis 300 Steinen je m² ab 1,2 cm sind das 11 000 bis 22 000 Instanzen, je 100 bis 300 Dreiecke. Für Nanite wenig; Schatten ruhen im VSM-Zwischenspeicher, solange sich nichts ändert.
- Drei Größenklassen in getrennten Komponenten mit eigenem Ende: 1 bis 1,6 cm bis 18 m, 1,6 bis 2,5 cm bis 28 m, 2,5 bis 4 cm bis 45 m (`InstanceStartCullDistance`/`InstanceEndCullDistance` [Q] `Engine/Private/InstancedStaticMesh.cpp:1116-1117`).
- Keine Kollision, `bVisibleInRayTracing=false`, Schatten an.
- Weiches Ausblenden: Der Materialknoten `PerInstanceFadeAmount` liefert nur etwas, wenn das Instanz-Culling ihn füllt [Q] `MaterialTemplate.ush:1954-1968`; die Nanite-Vertexfabrik setzt nur `PerInstanceRandom` [Q] `NaniteVertexFactory.ush:225, 966`. Also nicht darauf bauen: erst jenseits der 1-Punkt-Grenze abschneiden und die Endweite je Instanzklasse staffeln [A].
- Nicht Landscape Grass (2-m-Raster im Projekt, Dichte je 100 m²). PCG mit FastGeo liegt in 5.9 unter `Plugins/Experimental/PCGInterops` [Q], hier unnötig.

### 5.3 Ferne und Flimmern
- Das Material blendet die drei Steinstufen schon nach Pixelgröße aus [P] `07_boden.py:189`. Ergänzen [A]: Was als Normale verschwindet, als Rauheit zurückgeben (+0,08 bis +0,15 bei voll ausgeblendet) und die mittlere Farbe der Steine behalten, sonst wird die Ferne glatter, dunkler oder glitzert.
- „Normal Curvature to Roughness“ am Boden probeweise an [Q] `Material.h:999-1001`.
- Im Verschiebungsknoten nichts vom Kameraabstand abhängig machen (sonst passen Schatten nicht, `3d-boden-nanite.md`).
- `r.TSR.ThinGeometryDetection` steht im CVar zwar auf 0, aktiviert sich bei `r.Nanite.Foliage=1` aber automatisch (nur ein negativer Wert schaltet es ausdrücklich ab; berichtigt 29.12.2026, Quelltext 5.9.0: TemporalSuperResolution.cpp:503-521); es zielt auf dünne Geometrie und ist für Steine nicht extra zu setzen [A].

### 5.4 Aufgewirbelte Steine und Reifenspuren
- Vorhanden [P] `SeeStaubfahne.cpp:79-95, 196-222`: bis 220 Steine als Instanzen, eigene Wurfbahn, Rückprall am Boden aus den Weltdaten. Das ist der richtige Weg; Niagara mit GPU-Raytracing-Kollision ist experimentell und ein Bild verzögert [B] https://dev.epicgames.com/documentation/unreal-engine/gpu-raytracing-collisions-in-niagara-for-unreal-engine
- Ergänzen [A]: Größe an 0/16 anpassen (heute 0,5 bis 2,7 cm, meist klein: passt), Obergrenze bei Vollgas auf losem Grat 400, gelandete Steine als Treffer im Klang (2.4).
- Spuren: Texturen rund um das Auto sind eingebaut [P] (`RT_SpurenNah/Weit`). Ergänzen [A]: In der Spur auf losem Belag die Instanzsteine wegräumen oder an den Spurrand schieben, sonst fährt man durch Steine hindurch.

### 5.5 Bekannte Fehler
| Fehler | Version | Stand | Beleg |
|---|---|---|---|
| Nanite-Tessellierung verschiebt auf Landschaften mit ungleicher Z-Skalierung fast senkrecht, Streifen an Hängen (UE-367789) | gemeldet 5.5 bis 5.8 | in 5.9 nicht bestätigt; der Quelltext rechnet weiter mit der unnormierten Normale (`NaniteVertexFactory.ush:374`). Projekt 200/200/64 ist betroffen (Gräben, Böschungen) | [B] https://forums.unrealengine.com/t/nanite-tessellation-pushes-displacement-in-the-wrong-direction-on-landscapes-with-z-scale-ue-367789-still-in-5-8/2845653 |
| Harte Schattenkante an Clipmap-Grenzen, wenn Displacement Fade an ist (UE-363206) | offen laut Suchauszug | beobachten | [B] https://issues.unrealengine.com/issue/UE-363206 (Seite selbst nicht abrufbar) |
| Darstellungsfehler und Abstürze mit Displacement Fade bei Substrate „Adaptive GBuffer“ | 5.8 | trifft ohne Substrate nicht | [B] https://forums.unrealengine.com/t/nanite-rendering-bug-with-displacement-fade-enabled/2730428 |
| Dunkle flimmernde Linien auf normaler Landschaft bei flachem Blick (UE-423064) | 5.8 und 5.9 | offen, „Needs Triage“, auch ohne Nanite | [B] https://forums.unrealengine.com/t/dark-flickering-lines-on-standard-landscape-in-a-fresh-ue-5-8-5-9-project/2881553 |
| Behoben in 5.9: Löcher bei extremer Verstärkung, Fehlverhalten bei Wave Size über 32 | – | behoben | [B] 5.9-Versionshinweise |

### 5.6 Das sollten wir jetzt ändern
Alles UE 5.9.0.

1. Lose Instanzsteine auf Grat und Rand (Ring 40/10 m, 150 bis 300 je m², drei Klassen mit 18/28/45 m).
2. Steinraster im Material verkleinern (4.5 Punkt 1) und die Höhe der Instanzen auf die verschobene Fläche setzen (dieselbe Höhenformel).
3. Ausgeblendete Normale als Rauheit und Farbe zurückgeben.
4. In den Reifenspuren Instanzsteine entfernen oder zur Seite schieben.
5. Displacement nur für Spur, Grat, Waschbrett, Löcher und die Stufen ab 1,5 cm; feinste Stufe nur Normale (so eingebaut, beibehalten).
6. Steinschläge aus der vorhandenen Wurfliste an den Klang melden.
7. Gräben und Böschungen auf den Z-Skalierungsfehler ansehen; Verschiebung dort klein halten.
8. Bildzeit messen: `stat GPU` mit und ohne Instanzsteine, `r.Nanite.Tessellation 0/1`.

---

## BEST-PRACTICES-KANDIDATEN
1. Autolack in UE 5.9 ohne Substrate: `r.ClearCoatNormal=1`, Orangenhaut auf den Normaleneingang, Flitter auf `ClearCoatBottomNormal`. Quelle: `DeferredShadingRenderer.cpp:244`, `ShadingModelsMaterial.ush:103-118`.
2. Autos brauchen `r.Lumen.HardwareRayTracing.LightingMode=2` und Front-Layer-Spiegelungen fürs Glas. Quelle: `LumenHardwareRayTracingCommon.cpp:36-44`, `FrontLayerTranslucency.cpp:25-39`.
3. Körnung eines Schotterwegs aus der Sieblinie ableiten (0/16: höchstens 15 % über 16 mm), nicht aus dem Augenschein von Zierkies. Quelle: Trafikverket Handbuch, Tabelle 4-11.
4. Steine unter 2 cm sind per Nanite-Verschiebung nur auf wenige Meter Geometrie; Faustformel `Entfernung = Durchmesser × Pixel je Radiant / 8`. Quelle: Ableitung.
5. Nanite-Instanzen nicht über `PerInstanceFadeAmount` ausblenden; über Größenklassen mit eigener Cull-Weite. Quelle: `MaterialTemplate.ush:1954`, `NaniteVertexFactory.ush:225`.
6. Fahrzeugklang: Rollgeräusch Amplitude `v^1,5` (30 log v); Steintreffer als eigene Ereignisschicht neben dem Knistern. Quelle: TRL LR601; Ableitung.
7. Rallye-Gefühl auf losem Belag: größte Seitenkraft erst um 16 Grad Schräglauf, danach fast kein Abfall; Kraftschluss Schotter zu Asphalt 0,67. Quelle: ChassisSim-Beitrag, ReRBR-Notizen.

## BUG-KANDIDATEN
1. **Spiegelung im Autolack grieselig.** Ursache: Flitternormale wirkt ohne `r.ClearCoatNormal` auch auf den Klarlack. Fix: Einstellung an, Normalen trennen. Quelle: `DeferredShadingRenderer.cpp:244-253` (nur Quelltext, nicht am Bild bestätigt).
2. **Autoscheiben spiegeln matt und verwaschen.** Ursache: Front-Layer-Spiegelungen ab Werk aus. Quelle: `FrontLayerTranslucency.cpp:34-39`.
3. **Nanite-Displacement auf Landschaft mit ungleicher Z-Skalierung streift an Hängen** (UE-367789, bis mindestens 5.8). Quelle: Forum 2845653.
4. **Dunkle Linien auf der Landschaft in 5.9** (UE-423064), ohne bekannte Abhilfe. Quelle: Forum 2881553.
5. **Schotterweg sieht nach grobem Schotter aus:** prozedurale Steine größer als die Deckschichtkörnung. Fix: Raster an die Sieblinie binden.

## Motorklang: Quellen, Lizenzen und Aufbau (Stand 26.12.2026 15:45)
- Sonniss GameAudioGDC (extern, Lizenz v2.0 ab 27.08.2026): kommerziell ohne Nennung, Rohklänge nie weitergeben (auch nicht ins öffentliche Git), kein KI-Training. Rallye-Turbo-Vierzylinder in GDC 2024 (C3 R5, Fiesta WRC2, DS3, Xsara) und 2021–23 (Fabia R5). Spiegel sind nicht autorisiert. https://sonniss.com/gdc-bundle-license/
- BBC RemArc: nicht kommerziell. REV: kostenpflichtig je Titel. engine-sim: Code MIT, Impulsantworten ungeklärt (Issue 466) – eigene IR verwenden. https://sound-effects.bbcrewind.co.uk/licensing
- Vierzylinder: f = U/min ÷ 30. Schleifen alle 500 U/min (unten 250), wahre Drehzahl messen; granular braucht Hoch-, Runter-Rampe und Leerlauf. https://www.boomlibrary.com/blog/the-car-engine-sound-primer-mike-caviezel/
- Forza Horizon 5 schneidet Schaltkracher aus den Rampen und spielt Schalten als eigene Schicht. https://www.asoundeffect.com/forza-5-game-audio/
