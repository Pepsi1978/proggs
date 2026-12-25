# Naturwelt: Fußspuren, aufhebbare Dinge, Stoßgeräusche

**Stand:** 25.12.2026 17:52 · **Gültig für:** Unreal Engine 5.9.0 (Chaos, Nanite-Landschaft mit Displacement); Stofftafel und Klangformeln unabhängig von der Engine

## Kurzcheck

- **Fußspuren:** eigenes Höhenfeld um die Figur (1 cm je Punkt, umlaufende Adressierung), im Displacement des Bodens abgezogen. Verblassen rechnet das Material aus der Stempelzeit, die Stempelliste ist der Spielstand.
- **Spurtextur in 32-Bit-Gleitkomma** (`PF_A32B32G32R32F`): halbe Genauigkeit reicht für Zeitwerte nicht.
- **Displacement-Spielraum prüfen:** Außerhalb von Magnitude und Center schneidet `saturate` die Spur ab.
- **Normale mitrechnen:** Ohne Neigung aus den Nachbarwerten bleibt die Mulde im Licht flach.
- **Lose Dinge:** ruhend als Instanz mit stabiler Kennung (`AddInstanceById`), nur bei Berührung Physikkörper aus festem Vorrat, nach dem Einschlafen zurück.
- **Masse immer selbst setzen:** Unreal potenziert die Masse aus der Dichte mit 0,75; ein 60-kg-Stein wiegt dann 21,6 kg.
- **Rollen:** Chaos kennt keine Rollreibung. Winkeldämpfung bei Bodenkontakt hochsetzen, kantige Hüllen nehmen.
- **Stapel halten:** nach dem Zur-Ruhe-Kommen statisch machen; wirkt besser als jede Löser-Einstellung.
- **Tragen:** bis 10 kg ohne Tempoverlust, 40 bis 70 kg nur kurz anheben und absetzen.
- **Stoßklang:** Lautstärke `10·log10(m) + 26·log10(v)` dB, Tiefpass aus der Kontaktdauer nach Hertz, Tonhöhe umgekehrt zur Größe.
- **Eine Stofftafel für alles:** Dichte, Reibung, Rückprall, Klang, Spurtiefe und Staub je Untergrund an einer Stelle.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-waldboden-und-vegetation-schweden.md`, `naturwelt-klangsynthese.md`, `unreal-fahrzeug-rallye-und-staub.md`, `code/steinring_physik.py`.

**Kennzeichen:** [B] belegt im Web, Quelle genannt (Zugriff 25.12.2026) · [Q] belegt im Quelltext von Unreal 5.9.0 (Datei:Zeile) · [P] Erfahrung aus einem laufenden Projekt · [A] abgeleitet, Schätzung oder Vorschlag. Reine Schreibtischarbeit: Im Editor nachgestellt ist davon nichts, wo es nicht dabeisteht.

## 0. Kurzfazit und Empfehlungen
1. **Spuren:** eigenes Höhenfeld rund um die Figur (1 cm je Punkt), im Displacement-Knoten des Bodenmaterials abgezogen; Stempelliste ist der Spielstand; Schatten-Falle beachten (7.4). Displacement-Spielraum vorher vergrößern.
2. **Lose Dinge:** ruhend als Instanz mit stabiler Kennung, bei Berührung Physikkörper aus festem Vorrat, höchstens 10 m um die Figur (nur dort gibt es Boden), danach zurück (8.1).
3. **Masse:** `RaiseMassToPower = 1.0`, sonst wiegt ein 60-kg-Stein 21,6 kg (8.2). Rollreibung selbst nachbilden (8.3).
4. **Stapeln:** nach dem Einschlafen wieder statisch (8.4).
5. **Stoßklang:** Grundklänge vorab rechnen; zur Laufzeit `L = L_ref + 10·log10(m) + 26·log10(v)`, Tiefpass aus der Kontaktdauer, Tonhöhe aus der Größe (9).
6. **Eine Stofftafel** für alle Module (10).

**Nicht belegt, vor allem:** Spurtiefen und Erholzeiten in Moos, Nadeln und Gras (keine Messung für Einzeltritte gefunden), Zapfengewicht, Reibwerte von Zapfen, Moos und Waldboden, Trage-Tempo. Diese Zahlen stehen als [A] da.

## 7. Spuren im Boden

### 7.0 Empfehlung in einem Absatz
Ein **eigenes Spurenfeld rund um die Figur** (Höhenwerte in einer Textur mit umlaufender Adressierung, vom C++-Code gestempelt), das das vorhandene Bodenmaterial in seinem **Displacement-Knoten abzieht**. Keine Runtime Virtual Texture, kein Parallax, keine Decals. Kollision bleibt unverändert (Spuren sind nur sichtbar). Den Fußaufsatz liefert am besten der Teil, der schon die Schrittgeräusche auslöst: Er kennt Zeitpunkt und Untergrund.

### 7.1 Eindringtiefe: Formel und Parameter
Bekker-Gleichung Druck gegen Einsinken: `p = (kc/b + kphi) · z^n`, also `z = (p / (kc/b + kphi))^(1/n)`; b = kleinere Kante der Aufstandsfläche. Für ein rollendes starres Rad: `z0 = [3W / ((3-n)(kc + b·kphi)·√D)]^(2/(2n+1))` (W Radlast in N, D Raddurchmesser).

| Boden | n | kc [N/m^(n+1)] | kphi [N/m^(n+2)] |
|---|---|---|---|
| trockener Sand | 1,1 | 990 | 1 528 000 |
| sandiger Lehm | 0,7 | 5 270 | 1 515 000 |
| Ton (fest) | 0,5 | 13 190 | 692 200 |

[B] Vorlesung ENAE 788X „Terramechanics 1“, Univ. of Maryland, Folie 22: https://spacecraft.ssl.umd.edu/academics/788XF24/788XF24L07.terramechanics1.pdf

Nachgerechnet [A]:

| | Fuß, b = 0,11 m, 50 / 100 / 200 kPa | Autorad 215 mm, D 0,69 m, 2,5 / 4 / 6 kN |
|---|---|---|
| trockener Sand | 4,4 / 8,3 / 15,7 cm | 7,1 / 9,5 / 12,2 cm |
| sandiger Lehm | 0,7 / 2,0 / 5,3 cm | 2,5 / 3,7 / 5,2 cm |
| Ton (fest) | 0,4 / 1,5 / 6,1 cm | 2,2 / 3,6 / 5,4 cm |

Druck unter dem Schuh [A]: Stehen auf einem Fuß rund 45 kPa (80 kg auf 170 cm²), Gehen 80 bis 120 kPa, Laufen und Sprunglandung 200 kPa und mehr. Zum Vergleich: Spitzenwerte *im* Schuh beim Gehen um 300 kPa [B] https://pmc.ncbi.nlm.nih.gov/articles/PMC3284282 (nur Suchauszug, kleine Studie). Beim Sandgehen hängt die Tiefe unter der Ferse vor allem am Spitzendruck [B] https://www.pubmed.gov/19927372/ (Suchauszug).

### 7.2 Spielwerte je Untergrund [A]
Tiefe = Gehen (Laufen/Sprung mal 1,6). „Rest“ = Anteil, der nach dem schnellen Zurückfedern bleibt. τ1 = Zeitkonstante Zurückfedern, τ2 = Verschwinden des Rests (Echtzeit, trockenes Wetter). Alle Zahlen dieser Tabelle sind Vorschläge zum Nachstellen nach Augenschein, nur die Größenordnung bei Sand, Lehm und Ton stützt sich auf 7.1.

| Untergrund | Tiefe cm | Rest | τ1 | τ2 | Aussehen der Spur |
|---|---|---|---|---|---|
| Granit, Fels | 0 | 0 | – | 1 bis 5 min (nur nasser Abdruck) | dunkler, glänzender Sohlenumriss, wenn die Sohle nass war |
| Moos (Astmoos), feucht | 4 | 0,20 | 8 s | 20 min | weiche Mulde ohne scharfe Kante, leicht dunkler |
| Moos, trocken | 2,5 | 0,45 | 5 s | 2 h | Mulde, Halme gebrochen, etwas heller/matter |
| Torfmoos, nass | 7 | 0,35 | 20 s | 3 h | tiefe weiche Mulde, Wasser steht darin |
| Nadelstreu / Waldboden | 1,5 | 0,6 | 3 s | 1 h | Nadeln zur Seite gedrückt, Umriss unscharf |
| Humus/Erde, feucht | 1,5 (nass bis 3) | 0,95 | 2 s | 12 h | klarer Abdruck mit Profil |
| Erde, trocken | 0,4 | 0,9 | – | 6 h | schwach |
| Lehm/Matsch, nass | 4 bis 6 | 0,95 | 2 s | 2 Tage | scharfer Rand, aufgeworfener Wulst 0,5 bis 1 cm, Wasser sammelt sich |
| Sand, feucht | 2 | 1,0 | – | 6 h | sehr scharf, Sohlenprofil sichtbar |
| Sand, trocken | 4 | 1,0 | – | 1 h (Wind) | flache breite Mulde, Ränder rutschen auf etwa 33° ab |
| Schotterweg, verdichtet | 0,2 | 1,0 | – | 30 min | nur verschobene Steinchen |
| Lose Splittschicht | 1,5 | 1,0 | – | 2 h | Ränder unscharf |
| Gras 10 bis 30 cm | Halme umlegen | – | 60 s | 30 min | über Grasverdrängung, nicht über den Boden |

Regen: `τ_wirksam = τ / (1 + R/2)` mit R in mm/h [A] (bei 2 mm/h halbe Lebensdauer). Nasse Böden: Tiefe mal `1 + Nässe` (höchstens Faktor 2).

### 7.3 Was über Erholung belegt ist
- Rasen: sichtbar bleibende Fußabdrücke sind ein Zeichen für Wassermangel, weil den Zellen der Innendruck fehlt, um zurückzufedern; gesunder Rasen richtet sich auf [B] https://turf.purdue.edu/time-to-water/ , https://blogs.ifas.ufl.edu/leonco/?p=932 . Minutenwerte nennt keine dieser Quellen.
- Trittversuche messen Pflanzendecke 2 Wochen und 1 Jahr nach 0 bis 500 Überquerungen; Widerstand und Erholung sind verschiedene Eigenschaften (Cole 1995) [B] https://research.fs.usda.gov/treesearch/24581 . Das ist die Größenordnung für **Trampelpfade**, nicht für einen einzelnen Schritt.
- Für Astmoos (Pleurozium, Hylocomium) wurde **keine Messung** zum Zurückfedern nach einem Einzeltritt gefunden. Nach schweren Störungen erholt sich Pleurozium nur sehr langsam [B] https://research.fs.usda.gov/feis/species-reviews/plesch ; Torfmoos auf getretenen Pfaden kann innerhalb eines Jahres wieder eine Decke bilden [B] https://eprints.whiterose.ac.uk/193402/1/1-s2.0-S030147972202134X-main.pdf .

### 7.4 Technik in Unreal 5.9

**Wahl**

| Weg | Urteil | Grund |
|---|---|---|
| Eigenes Spurenfeld (Textur, CPU-gestempelt) im Displacement | **nehmen** | echte Geometrie durch Nanite-Tessellation, speicherbar, ohne Editor testbar |
| Scrollendes Render Target mit Zeichen-Material | möglich | Zustand liegt nur auf der GPU: Speichern und Selbsttest umständlich |
| Runtime Virtual Texture | nein | Seiten sind zwischengespeichert (`URuntimeVirtualTextureComponent::Invalidate` nötig, `Engine/Classes/Components/RuntimeVirtualTextureComponent.h:166`); Rückmeldung für nachzuladende Seiten gibt es nur aus dem Pixelshader (`Engine/Private/Materials/HLSLMaterialTranslator.cpp:7628-7630`) [Q]; im Displacement also unsicher [A] |
| Parallax Occlusion | nein | mit echter Verschiebung unnötig, auf Landschaft teuer [A] |
| Decals | nein | verschieben keine Geometrie; bei `material_decal_response = MDR_NONE` sind sie ganz unsichtbar [P] |

**Datenlayout** [A]
- Nahfeld: 2048 × 2048, `PF_A32B32G32R32F` (64 MB), Fläche 20,48 m (1 cm je Punkt). R = Tiefe beim Stempeln in cm, G = Spielzeit des Stempels in s, B = Untergrundklasse (Restanteil, τ1, τ2 stehen als kleine Tabelle im Material), A = Nässe beim Stempeln. Halbe Gleitkommazahlen (`PF_FloatRGBA`) reichen **nicht**: ab etwa 3 Stunden Spielzeit wäre die Zeit nur noch auf 8 s genau. Alternative: 1024² über 10 m (16 MB).
- Adresse umlaufend: `UV = frac(Welt_xy_cm / 2048)`; beim Mitwandern nur die neu überdeckten Streifen löschen und aus der Stempelliste neu füllen. Im Material jenseits von 9 m Abstand zur Figur weich ausblenden.
- Stempelliste (Ort, Drehung, Fußseite, Tiefe, Zeit, Art), höchstens z. B. 4000, ist der **gespeicherte Zustand**; die Textur ist nur ihr Abbild.
- Kein Neuschreiben für das Verblassen: das Material rechnet `tiefe = R · (Rest·exp(-(T-G)/τ2) + (1-Rest)·exp(-(T-G)/τ1))`.
- Schreiben mit `UTexture2D::UpdateTextureRegions` (`Engine/Classes/Engine/Texture2D.h:299`) [Q] nur für das Stempelrechteck. Übergabe an die Landschaft: `ALandscapeProxy::SetLandscapeMaterialTextureParameterValue` (`Landscape/Classes/LandscapeProxy.h:1045`, setzt `bUseDynamicMaterialInstance`, Zeile 946) [Q] oder ein Render-Target-Asset, das das Material fest referenziert und in das C++ schreibt [A].
- Sohlenform: 30 × 11 cm, Ferse und Ballen 100 %, Gewölbe 50 %, Profilrillen nur bei Sand und Matsch; Rand 2 cm weich; bei Matsch Wulst +0,7 cm außen.

**Einbau ins Material** [P]+[A]
- Beispiel: Magnitude 0,6875, Center 0,3, Landschaftsskalierung 64 ⇒ sichtbarer Bereich **-13,2 bis +30,8 cm**, das Ergebnis wird mit `saturate` begrenzt. Nutzt das Relief selbst schon -12 cm, bleiben nur 1,2 cm für eine Spur. Abhilfe: 0,78125 und 0,36 (-18 bis +32 cm). Wer die Formel für die Kollision nachbildet, muss sie dort mitändern.
- Im Knoten `dp`: `hub -= spurtiefe;` (cm). Abtastung mit `SampleLevel` (kein Pixelshader).
- Im Knoten `nb` (Normale) die Neigung aus vier Nachbarwerten ergänzen (`rel += float2(h(-1)-h(+1), ...)/(2·1cm)`), sonst bleibt die Mulde im Licht flach.
- Farbe/Rauheit: in der Spur 10 bis 20 % dunkler; bei nassem Boden Wasser in Mulden über 2 cm (Rauheit gegen 0,05).

**Falle Schatten** (wichtig)
Virtuelle Schattenkarten verwerfen Seiten nur, wenn sich Primitive bewegen oder ein Material WPO nutzt (`Shaders/Private/VirtualShadowMaps/VirtualShadowMapPageCacheCommon.ush:12-22`) [Q]. Eine per Textur geänderte Verschiebung löst nichts aus: Der alte, höhere Boden bleibt im Schattenspeicher, die neue Mulde liegt dann falsch im Schatten oder behält nach dem Verschwinden ihren Schattenrand [A]. Nutzer berichten genau das [B] https://forums.unrealengine.com/t/shadow-cache-i-think-artifact-when-updating-displacement-at-runtime/2165134 . Verschiebung ist im Sonnenschatten eingeschaltet (`r.Shadow.Virtual.Nanite.AllowTessellationDirectional` steht in 5.9 auf 1, `Renderer/Private/VirtualShadowMaps/VirtualShadowMapArray.cpp:251-261`) [Q].
Gegenmittel, in dieser Reihenfolge ausprobieren [A]:
1. Nach jedem Stempel einen winzigen, unsichtbaren, beweglichen Schattenwerfer (Würfel 5 cm, `bCastHiddenShadow`, ganz unter der Erde) an die Stempelstelle setzen und bewegen: seine alten und neuen Grenzen verwerfen die Seiten dort.
2. Reicht das nicht: `r.Shadow.Virtual.Cache.ForceInvalidateDirectional 1` nur zum Nachweis, nie dauerhaft.
3. `ShadowCacheInvalidationBehavior = Always` an der Landschaft ist zu teuer (ganzer Sonnenschatten je Bild neu).

Weitere Grenzen: Raytracing/Lumen sehen die Verschiebung nicht (siehe `3d-boden-nanite.md`); einzelne Streuteile (Zapfen) sinken nicht mit ein, bei 4 cm Spur schweben sie minimal. Forenbericht zu groben Fußspuren-Schatten in 5.8 [B] https://forums.unrealengine.com/t/ue5-runtime-landscape-deformation-cause-vsm-artifacts/2743691 .

### 7.5 Reifenspuren
- Gleiche Technik, zweites Feld: 2048² bei 4 cm je Punkt (82 m, weitere 64 MB; bei Bedarf 1024² mit 8 cm), gestempelt je Rad als Streifen zwischen letzter und jetziger Aufstandsstelle, Breite 21 cm.
- Tiefe [A]: verdichteter Schotter 0,3 cm (nur glatter/dunkler), lose Splittschicht 1 bis 2 cm mit Wulst daneben, Waldweg feucht 3 bis 6 cm, nasser Lehm 5 bis 10 cm. Zur Einordnung: eine schwedische SLU-Arbeit zu Schotterstraßen nennt Spurrillen im Mittel 23 mm, höchstens 87 mm [B] nur Suchauszug, Zuordnung zur Datei unsicher: https://stud.epsilon.slu.se/7962/7/gustafsson_o_150528.pdf
- Jenseits des Feldes (Fernsicht) genügen die festen Fahrspuren, die das Material schon hat.

### 7.6 Prüfwerte für den Selbsttest
Stempel 80 kg Gehen auf „sandiger Lehm“: 1,5 bis 2 cm; nach τ2 noch 1/e. Trockener Sand: 4 cm. Fels: 0. Feld nach 30 m Gehen und zurück: alte Stempel wieder da. Speicher je Stempel unter 32 Byte.

## 8. Handhabbare Physik

### 8.0 Empfehlung in Kürze
Lose Dinge sind im Ruhezustand **Instanzen** (je Art und Rasterzelle ein `UInstancedStaticMeshComponent`), werden nur in Figurennähe oder beim Anstoß zu einem **Physikkörper aus einem festen Vorrat** (`UStaticMeshComponent`, Chaos) und nach dem Einschlafen wieder zur Instanz. Gespeichert wird nur, was vom Ausgangszustand abweicht. Masse immer selbst setzen (siehe 8.2, sonst sind große Steine dreimal zu leicht).

### 8.1 Aufbau
**Belege aus dem Quelltext**
- Instanzen können nicht simulieren: `BodyInstance.bSimulatePhysics = false` (`Engine/Private/InstancedStaticMesh.cpp:2028`) [Q]. Je Instanz gibt es aber Kollisionskörper (`GetInstanceBodies`, `Engine/Classes/Components/InstancedStaticMeshComponent.h:523`).
- Stabile Kennungen vorhanden: `AddInstanceById`, `RemoveInstancesById`, `UpdateInstanceTransformById`, `IsValidId` (`InstancedStaticMeshComponent.h:295-318`) [Q]. Niemals Indizes merken: beim Entfernen können sie umsortiert werden (`InstancedStaticMesh.cpp:3668-3694`).
- `InstancedActors`-Plugin: experimentell, braucht Mass, DataRegistry, GameFeatures (`Plugins/Runtime/InstancedActors/InstancedActors.uplugin`) [Q]. Das alte Light-Weight-Instance-System ist abgekündigt (`ADEPRECATED_LightWeightInstanceManager`, `LightWeightInstanceManager.h:32`) [Q]. Beides nicht nehmen.

**Zustände eines Dings** [A]
1. *Instanz* (Regelfall). Steine ab etwa 2 kg und Äste ab 3 cm Dicke mit Instanzkollision (Figur stößt an); Kiesel und Zapfen ohne.
2. *Körper*: wenn Figur, Boot oder Auto näher als **4 m** sind **und** eine Berührung bevorsteht oder die Figur hinschaut; sofort bei Treffer. Höchstens 80 gleichzeitig.
3. *In der Hand*: kinematisch, keine Kollision mit der Figur, Sweep gegen die Welt.
4. *Zurück*: Körper schläft seit 1 s oder ist weiter als 8 m weg → Instanz an der neuen Lage.

**Boden** [P]: Liegt die Kollision nur als mitwandernder Teppich aus Kacheln um die Figur (hier 7 × 7 Kacheln zu 4 m, rund 12 m), haben Physikkörper nur dort Boden. Deshalb Körper spätestens bei **10 m** zurückwandeln oder einfrieren, sonst fallen sie durch die Welt (die Landschaft selbst ist dann für `ECC_PhysicsBody` abgeschaltet). Sie liegen auf der *geglätteten* Lauffläche (16 cm Raster, Abweichung bis 3 cm in 95 % der Fälle): kleine Dinge beim Erzeugen mit der genauen, gerechneten Höhe setzen und erst bei Berührung wecken. Weiter entfernt (Auto, Würfe): Höhe selbst rechnen.

**Finden**: eigenes Raster (Zelle 2 m) mit Kennung, Art, Lage; Aufheben über Blickstrahl gegen Hüllkugeln, nicht über die Physik.

**Speichern** [A]: Ausgangsverteilung ist deterministisch (Zelle + laufende Nummer aus Startwert). Gespeichert: Liste entfernter Kennungen und Liste verschobener/neuer Dinge (Art, Lage als 3 × float, Drehung als komprimiertes Quaternion, Größe): rund 24 Byte je Eintrag.

### 8.2 Die wichtigste Falle: Unreal rechnet die Masse nicht aus Volumen × Dichte
`Masse = (Volumen × Dichte)^RaiseMassToPower`, Vorgabe **0,75** (`Engine/Private/PhysicsEngine/BodyUtils.cpp:56-70`, `BodySetup.cpp:2456-2474`, `PhysicsCore/Private/PhysicalMaterial.cpp`) [Q].
Beispiel [A]: ein 60-kg-Granitblock wiegt im Spiel 60^0,75 = 21,6 kg, ein 1-kg-Stein 1 kg, ein 10-g-Zapfen 32 g.
**Abhilfe:** in jedem Physikmaterial `RaiseMassToPower = 1.0` oder je Körper `SetMassOverrideInKg`. Außerdem: Physikmaterial-Vorgaben sind `Friction 0.7`, `Restitution 0.3`, `Density 1.0 g/cm³`, Schlafschwellen 1 cm/s und 0,05 rad/s, 4 Takte (ebenda) [Q].

### 8.3 Stoffwerte
**Dichte** [kg/m³]

| Stoff | Wert | Beleg |
|---|---|---|
| Granit | 2 700 (2 650 bis 2 750; Spanne 2 520 bis 2 810) | [B] https://EN.wikipedia.com/wiki/Granite , https://www.ssab.com/en/support/how-to-design/tipper-design/dent-resistance-in-tipper-bodies/rock-weight |
| Kiefer / Fichte, trocken (12 %) | 470 / 440 | [B] https://www.swedishwood.com/wood-facts/about-wood/from-log-to-plank/properties-of-softwood/ |
| Kiefer / Fichte, frisch | 800 / 700 (Tabellenwerte für Kiefern 580 bis 850, Fichten 530 bis 625) | [B] https://www.engineeringtoolbox.com/weigt-wood-d_821.html , Mittel [A] |
| Birke, frisch / lufttrocken | 850 / 650 | [B] ebenda (Birken 800 bis 910 / 610 bis 700) |
| morsches Totholz | 250 bis 350 | [A] |
| Kiefernzapfen, offen und trocken (5 cm) | **5 g je Stück**, geschlossen und feucht 10 bis 15 g | [A], keine Messung gefunden |
| Fichtenzapfen (12 cm) | 25 g, feucht 45 g | [A] |

**Massen** [A, aus Dichte × Ellipsoidvolumen]: Kiesel Ø 5 cm 0,18 kg · faustgroß Ø 10 cm 1,4 kg · Feuerstellenstein 30 × 22 × 18 cm 17 kg · 45 × 35 × 28 cm 62 kg · Ast 1,5 m × Ø 6 cm, trocken 2 kg · Stammstück 40 cm × Ø 20 cm, frisch 10 kg · Stamm 4 m × Ø 25 cm, frisch 157 kg.

**Reibung und Rückprall** (Startwerte für Physikmaterialien)

| Stoff | Friction | Restitution | Beleg |
|---|---|---|---|
| Granit rau | 0,75 (nass 0,6) | 0,25 | Granit auf Granit 0,76 [B] https://rocscience.com/help/rocfall/documentation/slope/materials/reference-tables/dynamic-friction-and-rolling-friction-coefficients-table (Onaka 1975); Rückprall [A] |
| Holz trocken | 0,45 | 0,4 | Holz/Holz 0,25 bis 0,5, Holz/Stein 0,2 bis 0,4 [B] https://www.engineeringtoolbox.com/friction-coefficients-d_778.html |
| Holz mit Rinde | 0,6 | 0,25 | [A] |
| Holz nass | 0,2 bis 0,3 | 0,25 | nass auf nass 0,2 [B] ebenda |
| Zapfen | 0,7 | 0,3 | [A] (Schuppen verhaken) |
| Moos, Waldboden (Untergrund) | 0,9 | 0,08 | [A] |
| Schotter, Sand (Untergrund) | 0,7 | 0,1 | [A] |
| Metall (Pfanne, Axt) | 0,4 | 0,35 | [A] |
| Kunststoff, Stoff, Gummi (Boot) | 0,35 / 0,6 / 0,9 | 0,2 / 0,05 / 0,6 | [A] |

Unreal mittelt Reibung und Rückprall beider Partner, wenn nichts anderes eingestellt ist (`FrictionCombineMode`, `PhysicalMaterial.h:120-136`) [Q]; Haftreibung ist mindestens so groß wie `Friction` (`PBDCollisionConstraints.cpp:475-477`) [Q].

Zum Vergleich Stoßzahlen aus der Steinschlagforschung (Körper aus Fels auf Hang): harter Fels 0,35 bis 0,53 normal, Geröll 0,32, bewachsener Boden 0,25 bis 0,30 [B] https://www.rocscience.com/help/rocfall/documentation/slope/materials/reference-tables/rocscience-coefficient-of-restitution-table-in-rocfall

**Rollwiderstand**: Chaos kennt **keine Rollreibung** (kein Feld im Physikmaterial, keine Fundstelle in `Experimental/Chaos`) [Q]. Folge: runde Dinge rollen am Hang und in der Ebene endlos. Abhilfe [A]: bei Bodenkontakt Winkeldämpfung setzen (`AngularDamping`: Stein 1,5, Ast 2,5, Zapfen 4; in der Luft 0,05) und kantige Hüllen verwenden. Größenordnung aus der Steinschlagforschung: Rollreibungswerte 0,4 (Fels) bis 0,75 (lockeres Geröll) [B] gleiche Rocscience-Seite (Azzoni u. a. 1995), dort für Blöcke ab 0,3 m³.

### 8.4 Einstellungen für ruhiges Stapeln
- Löser-Vorgaben 8 Positions-, 2 Geschwindigkeits-, 1 Projektionsdurchgang (`Experimental/Chaos/Public/Chaos/PBDRigidsEvolutionGBF.h:63-65`) [Q]. Für getragene und gestapelte Körper je Körper auf 16 / 4 erhöhen (`SetPositionSolverIterationCount`, `SetVelocitySolverIterationCount`, `BodyInstance.h:1092-1095`) [Q] [A].
- Fester Physiktakt: `bTickPhysicsAsync` mit `AsyncFixedTimeStepSize = 1/60` (Vorgabe 1/30, `PhysicsSettings.cpp:26`) [Q] oder Substepping 1/60. Sonst hängen Ruhelage und Geräusche von der Bildrate ab [A]. **Achtung, eine Einstellung für das ganze Projekt:** Das Fahrmodell (`unreal-fahrzeug-rallye-und-staub.md` 3.3) schlägt 1/120 vor. Gemeinsam 1/120 nehmen, sobald das Auto eingebaut ist, und die Stapelproben damit prüfen.
- `MaxDepenetrationVelocity` 50 cm/s je Körper (`BodyInstance.h:598`): beim Ablegen in Überschneidung schießt nichts davon [Q] [A].
- `bInertiaConditioning` ist vorgegeben an (`BodyInstance.cpp:394`) [Q]: gut für Stapel; bei dünnen Stöcken prüfen, ob sie träge wirken [A].
- CCD (`bUseCCD`, vorgegeben aus) nur für Geworfenes: der Boden ist ein Dreiecksnetz [A].
- Hüllen: 1 konvexe Hülle je Stein mit höchstens 32 Ecken; Äste 2 bis 3 Kapseln oder Hüllen; Zapfen 1 Kapsel [A].
- Ein abgelegter Stein, der 0,5 s schläft, wird wieder **statische Instanz**: Stapel und Feuerstelle können nicht mehr kriechen. Geweckt wird nur durch Stoß über Schwelle (Impuls > Masse × 30 cm/s) [A].
- Feuerstelle erkennen [A]: Steine ab 2 kg, deren Mitten auf einem Kreis von 30 bis 80 cm Radius liegen (Ausgleichskreis, Abweichung < 12 cm), größte Winkellücke < 45°, mindestens 8 Steine.

### 8.5 Heben und Tragen
Belege: Ausgangswert der NIOSH-Hebeformel 23 kg für das ideale beidhändige Heben, alle Umstände verringern ihn [B] https://cdc.gov/niosh/ergonomics/about/RNLE.html . Die selbst gewählte Gehgeschwindigkeit sinkt mit der Last (0, 20, 40 % des Körpergewichts) [B] https://pmc.ncbi.nlm.nih.gov/articles/PMC8997774 . Energieverbrauch nach Pandolf: `M = 1,5·W + 2,0·(W+L)·(L/W)² + η·(W+L)·(1,5·V² + 0,35·V·G)` in Watt; W Körper kg, L Last kg, V m/s, G Steigung %, η Untergrund: Straße 1,0, Erdweg 1,1, leichtes Gebüsch 1,2, dichtes 1,5, Moor 1,8, loser Sand 2,1 [B] https://en.wikipedia.org/wiki/Pandolf_equation (unterschätzt bei hoher Last).

Spielwerte [A] (W = 80 kg):

| Masse | Haltung | Tempo | Rennen / Springen | Ablegen, Werfen |
|---|---|---|---|---|
| bis 0,5 kg | eine Hand, Beutel | 100 % | ja / ja | Wurf bis 25 m/s bei 0,15 kg |
| 0,5 bis 5 kg | eine Hand oder zwei | 95 % | ja / ja | Wurf; v etwa `12 m/s / (1 + m/2 kg)` |
| 5 bis 20 kg | zwei Hände, Hüfthöhe | 85 bis 65 % | nein / nein | ablegen, kurz schubsen |
| 20 bis 40 kg | vor den Bauch, Knie gebeugt beim Heben | 55 bis 40 % | nein / nein | ablegen |
| 40 bis 70 kg | nur kurz anheben, wenige Schritte | 30 % | nein / nein | absetzen; lieber rollen |
| über 70 kg | nur kippen, rollen, ziehen | Schieben 0,3 bis 0,6 m/s | – | – |

Tempo als Formel: `v = v0 · clamp(1 - 0,012·m, 0,3, 1,0)`. Ausdauer: `M` aus Pandolf, Erschöpfung ab rund 500 W über Minuten [A]. Heben dauert 0,6 s (bis 5 kg) bis 2 s (50 kg), Haltung: Knie beugen, Rücken gerade.

### 8.6 Anstoßen
Impuls auf getroffene Dinge [A]: `J = (1+e) · v_rel / (1/m_A + 1/m_B)`; Figur m_A = 80 kg (nur der Fuß: 5 kg beim Antreten eines Kiesels), Auto 1 600 kg. Chaos macht das bei echten Körpern selbst; die `CharacterMovementComponent` schiebt aber nur mit ihren eigenen Werten (`bEnablePhysicsInteraction`), deshalb schwere Steine nicht von der Kapsel wegschieben lassen, sondern als Instanz (statisch) belassen, solange m > 25 kg [A].
Dünne Äste brechen: Grenzmoment `M = σ·π·d³/32` mit σ trocken etwa 40 MPa [A]; 2 cm Ast unter einem Fuß in 20 cm Stützweite bricht (rund 600 N), 5 cm nicht.

## 9. Stoßgeräusche

### 9.0 Empfehlung
**Gemischt:** Grundklänge je Stoffpaar vorab rechnen (Modalmodell plus Kontaktrauschen in Python, siehe `code/klaenge/`), zur Laufzeit nur Auswahl, Lautstärke, Tonhöhe und Tiefpass aus Masse und Tempo setzen. Echte Aufnahmen können später dieselben Plätze füllen. Ein Plugin für Modalsynthese ist in 5.9.0 nicht dabei (Suche in `Engine/Plugins` ohne Treffer) [Q].

### 9.1 Grundmodell (belegt)
- Klang eines Körpers = Summe gedämpfter Sinusschwingungen `y(t) = Σ a_n · exp(-d_n·t) · sin(2π f_n t)`; angeregt durch die Kontaktkraft.
- Stoßkraft als Puls `1 - cos(2πt/τ)` für 0 ≤ t ≤ τ; die genaue Form ist zweitrangig, die **Dauer τ bestimmt die Härte**. Harte Stöße haben Mikro-Prellen innerhalb von 15 ms.
- Rutschen/Kratzen: Rauheitsprofil (gefärbtes Rauschen) mit Abspielrate ∝ v; Lautstärke ∝ v·F_n.
- Rollen: wie Rutschen, dazu ein einstellbarer Tiefpass; kleine Körper spüren feinere Unebenheiten.
[B] van den Doel, Kry, Pai: „FoleyAutomatic“, SIGGRAPH 2001, Abschnitt 4: https://www.cs.mcgill.ca/~kry/pubs/foleyautomatic/foleyautomatic.pdf
- Kontaktdauer nach Hertz: `τ = 2,87 · (m² / (R · E*² · v))^(1/5)`, `1/E* = (1-ν1²)/E1 + (1-ν2²)/E2` [B] https://arxiv.org/pdf/1306.4952 (Konstante 2,8683), https://arxiv.org/pdf/2611.32010
- Abgestrahlte elastische Energie eines Stoßes: `∝ m·v^(13/5)` auf Blöcken, `∝ m^(5/3)·v^(11/5)` auf Platten (Messung mit Perlen und Kies) [B] https://www.ipgp.fr/~mangeney/farin_etal_jgr_2015.pdf (gemessen als Körperschall, als Maß für Lautheit übernommen [A])

### 9.2 Laufzeitformeln [A]
- Effektive Masse `m = m1·m2/(m1+m2)` (gegen Boden: m = Masse des Dings).
- Lautstärke: `L = L_ref + 10·log10(m / 1 kg) + 26·log10(v_n / 1 m/s)` in dB; also +7,8 dB je Verdopplung des Tempos, +3 dB je Verdopplung der Masse. Unter v_n = 0,15 m/s kein Ton; über 8 m/s begrenzen. Auf weichem Boden zusätzlich: Waldboden -9 dB, Moos -18 dB, Schotter -3 dB, Wasser eigener Klang.
- Tonhöhe: Eigenfrequenzen ähnlicher Körper ∝ 1/Größe. Wiedergabetempo `p = clamp((L_ref / L_Ding)^0,7, 0,6, 1,7)`, je Schlag ±6 % Zufall.
- Helligkeit: Tiefpass `f_c ≈ 1,5 / τ` (bei τ < 0,1 ms aus).

Kontaktdauer τ in ms (gerechnet, E: Granit 50 GPa, Holz 8 GPa, Schotter 200 MPa, Waldboden 20 MPa, Moos 1 MPa) [A]:

| Paar | 0,5 m/s | 2 m/s | 6 m/s |
|---|---|---|---|
| Kiesel 0,18 kg auf Fels | 0,23 | 0,18 | 0,14 |
| Stein 1,4 kg auf Fels | 0,46 | 0,35 | 0,28 |
| Stein 17 kg auf Fels | 1,1 | 0,80 | 0,64 |
| Ast 2 kg auf Fels | 0,98 | 0,74 | 0,60 |
| Stein 1,4 kg auf Schotter | 3,2 | 2,4 | 1,9 |
| Stein 1,4 kg auf Waldboden | 7,9 | 6,0 | 4,8 |
| Stein 1,4 kg auf Moos | 26 | 20 | 16 |

Also: auf Fels klickt und klackt es hell, auf Moos bleibt nur ein dumpfes „Wumm“ unter 100 Hz.

Schlanke Äste (frei-frei-Balken, `f1 = (4,73²/(2π L²))·sqrt(E/ρ)·d/4`, E = 9 GPa, ρ = 500) [A]: 30 cm × 3 cm → 1 260 / 3 470 / 6 800 Hz; 1 m × 4 cm → 150 / 420 / 820 Hz; 1,5 m × 6 cm → 100 / 280 / 540 Hz. Verhältnis der Teiltöne 1 : 2,76 : 5,40. Für kurze dicke Klötze gilt die Formel nicht.

### 9.3 Rezepte zum Vorabrechnen [A]
| Klang | Aufbau | Dauer | Varianten |
|---|---|---|---|
| Stein auf Fels | 6 bis 10 Teiltöne 1,5 bis 9 kHz (klein) bzw. 0,4 bis 4 kHz (groß), Abklingzeit 8 bis 40 ms, plus Rauschklick τ; 2 bis 3 Nachpreller 15 bis 60 ms | 0,15 bis 0,4 s | 3 Größen × 3 Stärken × 4 |
| Stein auf Stein (Stapeln) | wie oben, leiser, ein Preller weniger, kurzes Schaben 0,1 s | 0,2 s | 2 × 2 × 5 |
| Holz auf Holz | Balken-Teiltöne, Abklingzeit 30 bis 120 ms, „hohl“ | 0,3 s | 3 × 3 × 4 |
| Holz auf Fels | Balken-Teiltöne plus heller Klick | 0,25 s | 3 × 3 × 4 |
| Aufschlag weich (Moos, Nadeln) | Tiefpassrauschen < 300 Hz, Anstieg 8 ms, dazu einige Nadelknister | 0,15 bis 0,3 s | 2 × 4 |
| Aufschlag Schotter | dumpfer Stoß plus 10 bis 40 Körnerklicks in 80 ms | 0,25 s | 3 × 4 |
| Zapfen | 3 bis 6 leise Schuppenklicks 2 bis 6 kHz | 0,1 s | 8 |
| Ast bricht | 2 bis 5 breitbandige Knackse in 20 bis 60 ms, erster am lautesten, tiefes Knarzen 80 ms davor bei dicken Ästen | 0,3 bis 0,6 s | 3 Dicken × 5 |
| Rutschen (Schleife) | Rauschen, Bandpass Mitte `400 + 900·v` Hz; Laut ∝ sqrt(v·μ·m) | Schleife 2 s | je Paar 1 |
| Rollen (Schleife) | Rauschen, Tiefpass `300 + 1500·v` Hz, Amplitudenschwankung mit `f = k·v/(2πr)`, k = 3 bis 6 Kanten | Schleife 2 s | Stein, Stamm, auf hart/weich |

### 9.4 Anschluss im Spiel [A]
- Auslöser: `OnComponentHit` der Physikkörper (`NormalImpulse` ist bei simulierenden Körpern gefüllt, `PrimitiveComponent.h:273`, `:1459`) [Q]; `bNotifyRigidBodyCollision` einschalten. `v_n` aus der Geschwindigkeit entlang der Trefferfläche im Takt davor.
- Je Körper höchstens ein Stoß je 60 ms, gesamt höchstens 8 neue je 100 ms (leiseste fallen weg); beim Zurückwandeln zur Instanz alle Schleifen beenden.
- Rutschen: Kontakt länger als 0,1 s und tangentiales Tempo > 0,1 m/s; Rollen: Winkeltempo·Radius etwa gleich dem tangentialen Tempo.
- Abspielen über eine gemeinsame Klangregie mit Ort, Lautstärke, Tonhöhe und Tiefpass als Parametern.
- Ablegen von Hand: eigener leiser Aufsetzklang plus 0,2 s Schaben, unabhängig von der Physik.

## 10. Stoff- und Untergrundtafel (fertige Werte)
Eine Tafel für Figur, Boot, Feuer und Auto. Zahlen ohne Beleg in 7 und 8 sind Startwerte [A].

| Stoff | ρ kg/m³ | Friction | Restitution | Winkeldämpfung am Boden | E für Klang | Klangfamilie |
|---|---|---|---|---|---|---|
| Granit | 2700 | 0,75 | 0,25 | 1,5 | 50 GPa | Stein |
| Stein bemoost | 2600 | 0,85 | 0,10 | 2,0 | 50 GPa, -6 dB | Stein gedämpft |
| Holz frisch | 800 | 0,5 | 0,30 | 2,5 | 8 GPa | Holz satt |
| Holz trocken | 470 | 0,45 | 0,40 | 2,5 | 9 GPa | Holz hell |
| Holz morsch | 300 | 0,6 | 0,05 | 3,0 | 1 GPa | Holz dumpf, bricht |
| Rinde | 350 | 0,6 | 0,15 | 3,0 | 1 GPa | Holz dumpf |
| Zapfen | 200 (Masse direkt setzen) | 0,7 | 0,30 | 4,0 | 1 GPa | Zapfen |
| Metall | 7800 (hohl: Masse direkt) | 0,4 | 0,35 | 1,0 | 200 GPa | Metall |
| Kunststoff | 950 (Masse direkt) | 0,35 | 0,20 | 1,0 | 2 GPa | Kunststoff |
| Gummi/Boot | Masse direkt | 0,9 | 0,60 | 1,0 | 0,05 GPa | Gummi |

| Untergrund (`PhysicalSurfaces` im Projekt) | Friction | Restitution | Spur (Tiefe cm / τ2) | Pandolf η | Rollen |
|---|---|---|---|---|---|
| Granit | 0,75 (nass 0,6) | 0,25 | 0 | 1,0 | weit |
| Moos | 0,9 | 0,05 | 4 / 20 min | 1,5 | kaum |
| Waldboden | 0,85 | 0,10 | 1,5 / 1 h | 1,2 | wenig |
| Nadeln | 0,7 | 0,08 | 1,5 / 1 h | 1,2 | wenig |
| Gras | 0,6 (nass 0,4) | 0,08 | Halme | 1,2 | wenig |
| Schotter | 0,7 | 0,12 | 0,2 / 30 min | 1,1 | mittel |
| Seegrund | 0,5 | 0,05 | 3 / 1 min (Trübung) | 1,8 | kaum |
| Holz (Steg, Stamm) | 0,5 (nass 0,25) | 0,35 | 0 | 1,0 | weit |

Unter Wasser [A]: Auftrieb `F = ρ_w·V·g` (Holz schwimmt; Granit wiegt unter Wasser nur noch 63 % seines Gewichts, je Liter Volumen 1 kg weniger), Widerstand `0,5·ρ_w·c_d·A·v²` mit c_d etwa 0,8 bis 1,0.
