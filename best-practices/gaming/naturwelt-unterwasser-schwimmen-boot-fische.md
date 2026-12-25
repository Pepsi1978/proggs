# Naturwelt: Unter Wasser, Schwimmen, Boot und Fische

**Stand:** 25.12.2026 15:35 · **Gültig für:** Sachwerte für jede Engine, Technikteil für Unreal Engine 5.9.0.
**Herkunft:** Engine-Quelltext, Webrecherche, eigene Rechnungen. Kein Baustein ist gelaufen, alle Zeiten zur Leistung sind Schätzungen.

**Kennzeichen:** [B] belegt · [S] nur Suchauszug · [Q] Engine-Quelltext 5.9.0 · [A] abgeleitet, gerechnet oder empfohlen.

## Kurzcheck

- **Unreal kennt keine Kamera unter Wasser** bei Single Layer Water (`CameraIsUnderWater` ist fest `false`). Alles selbst bauen: ein Nachbearbeitungsmaterial plus eine Unterseite.
- **Nachbearbeitung je Bildpunkt an der Nahebene prüfen**, nicht je Kamera: So entsteht die Wasserlinie auf der Linse. Zusätzlich eine Gebietsmaske, sonst gilt jede Senke als „unter Wasser“.
- **Unterseite** als eigenes, einseitiges Unlit-Netz mit Würfelaufnahme. Snellius-Fenster: Grenzwinkel 48,6°, Öffnung 97°, Radius an der Oberfläche 1,13 × Tiefe, außerhalb Totalreflexion.
- **Dieselben Absorptions- und Streuwerte** für Oberseite, Unterseite und Unterwasserbild. Dämpfung `exp(-ext·(Blickweg + Tiefe))`.
- **Schwimmen:** eigener Bewegungsmodus mit Schwellen (waten bis 0,6 m, tief waten bis 1,3 m, darüber schwimmen, zurück unter 1,1 m) oder Wasservolumen mit Brush. Tempo 0,9 bis 1,6 m/s.
- **Auftrieb eines Schlauchboots:** Kreisabschnittsfläche je Punkt, `F = 1000·9,81·A·L`. 3-m-Packraft mit 115 kg taucht 8,5 cm ein.
- **Bootsbewegung:** Heben und Nicken 1,2 bis 1,4 s, Rollen 1,5 bis 2 s. Abdrift 3 % vom Wind, quer ±1 %.
- **Fische als Kulisse** ohne Spielcode: instanzierte Netze, Bahn und Körperwelle im World Position Offset, Verschiebungsgrenze am Material setzen.
- **Sichtweite im Braunwasser** waagerecht nur 2,5 bis 4 m, Instanzen ab 12 bis 15 m ausblenden.
- **Größtes Leistungsrisiko** ist die Würfelaufnahme (einmalig 10 bis 40 ms): selten und klein aufnehmen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-see-wasser-und-wellen.md`, `naturwelt-seegrund.md`, `spielfigur-unreal.md`.

## 1. Kamera unter Wasser

### 1.1 Belegt [Q]

- Kein Unterwasser-Pfad für Single Layer Water (`BasePassPixelShader.usf:1730`, `SingleLayerWaterComposite.usf:69`). SLW muss deckend oder maskiert sein (`MaterialShared.cpp:6688-6691`).
- Nachbearbeitung „Scene Color Before DOF“ läuft bei Renderauflösung in linearen Farben (`BlendableInterface.h:17-24`), also vor der Hochskalierung.
- Werte aus dem SceneTexture-Knoten sind von der Vorbelichtung befreit (`HLSLMaterialTranslator.cpp:8321-8324`). Ein eigener Abgriff `SceneTextureLookup(UV,14,…)` im Custom-Knoten ist es **nicht** (`MaterialTemplate.ush:3198` gegen `:3429`): mit `View.OneOverPreExposure` multiplizieren.
- In Würfelaufnahmen ist Lumen standardmäßig aus (`SceneCaptureRendering.cpp:822-826`).
- Raytracing-Transluzenz gibt es als Umschalter (`r.RayTracedTranslucency.Allowed`, `LumenReflectionTracing.cpp:212`); sie braucht Hardware-Raytracing mit Hit Lighting und ersetzt die Front-Layer-Spiegelungen aller durchsichtigen Dinge. Ihr Shader behandelt Rückseiten mit Brechung (`RayTracedTranslucency.usf:505-545`).
- Die Nahebene liegt bei 10 cm (`BaseEngine.ini:361`).

### 1.2 Wahl des Weges [A]

| Teil | Empfehlung | Verworfen, weil |
|---|---|---|
| Trübung, Tiefe, Teilchen, Strahlen, Wasserlinie, Tropfen | **ein Nachbearbeitungsmaterial** (7.5), wirkt je Bildpunkt | Exponential Height Fog und Volumetric Fog gelten für die ganze Welt statt je Kamera, sind grob und kennen die Wasserlinie nicht |
| Oberfläche von unten | **eigenes Netz, Unlit, Opaque, einseitig nach unten** (7.4) | SLW zweiseitig: kein Unterwasser-Pfad. Translucent mit Bildschirmfarbe: die Landschaft liegt wegen der Brechung oft außerhalb des Bildes |
| Sicht nach draußen | **Würfelaufnahme** knapp über dem Wasser, im Material mit gebrochener Richtung abgegriffen | Raytracing-Transluzenz: später als Vergleich testen, ungeprüft, teuer bei über 500.000 Bäumen |
| Water-Plugin | nein | experimentell, braucht Water-Body-Flächen |

- **Snellius-Fenster:** Grenzwinkel 48,6 Grad, das Fenster hat 97 Grad Öffnung; bei Tiefe h ist sein Radius an der Oberfläche 1,13·h. Außerhalb Totalreflexion: dort spiegelt sich die dunkle Tiefe. Fresnel und Totalreflexion rechnet Baustein 7.4 exakt. Der an flachen Stellen sichtbare gespiegelte Grund fehlt in der ersten Fassung; später aus der Höhenkarte ergänzbar.
- **Lumen und Raytracing:** beide Wassernetze ohne Schatten, ohne Raytracing, ohne Distanzfeld, ohne indirektes Licht. Sonst verschattet die Unterseite den ganzen Seegrund.
- **Von oben unsichtbar** ist die Unterseite durch das Wegschneiden der Rückseite, ganz ohne Logik. Umgekehrt verschwindet die obere Fläche von unten.
- **Wasserlinie auf der Linse:** Die Nahebene ist bei 90 Grad Bildwinkel etwa 11 cm hoch. Je Bildpunkt wird geprüft, ob der Punkt auf der Nahebene unter Wasser liegt. Dazu ein dunkler Saum (Meniskus).
- **Tropfen:** brauchen „Sekunden seit dem Auftauchen“, also etwas Spiellogik (Abschnitt 1.3).
- **Belichtung:** Die Belichtung der Szene bleibt, das Material hellt mit der Tiefe begrenzt auf (Regler `Anpassung`).
- **Gebiet:** Die Wassermaske wird mitgeprüft, sonst gälte jede Senke unter Z 0 als „unter Wasser“.

### 1.3 Spiellogik (Blueprint oder C++, per Python nicht baubar)

1. Tick: Kameraposition holen; `unter` = Z < 0 und Figur im Schwimmzustand.
2. Beim Eintauchen, danach nach 2 m Kamerabewegung oder alle 2 s: `Ueberwasserkamera` auf (Kamera X, Kamera Y, 30) setzen (beweglich stellen), `Capture Scene`. Figur in `Hidden Actors`.
3. Beim Auftauchen Zeit merken. Jeden Tick `Set Scalar Parameter Value` auf `MPC_Wasser.Auftauch`: unter Wasser 100, sonst Sekunden seit dem Auftauchen.
4. Ohne diese Logik bleibt die Würfelaufnahme im gestarteten Spiel vermutlich schwarz.

## 2. Schwimmen

### 2.1 Eingebauter Weg [Q]

- Figur: `NetBuoyancy = Buoyancy · Eintauchtiefe(0..1)`, Beschleunigung `g·(1 - NetBuoyancy)`; unter 0,65 Tiefe ist die Aufwärtsbeschleunigung begrenzt (`CharacterMovementComponent.cpp:4635-4657`).
- Die Eintauchtiefe kommt aus einem Strahl gegen die **Brush-Form** eines PhysicsVolume mit `water_volume` (`:3826-3855`). Ein Wasser-Volumen schaltet das Schwimmen selbst ein (`:6783-6806`). Vorgaben: `MaxSwimSpeed` 300, `Buoyancy` 1,0, `BrakingDecelerationSwimming` 0 (`:703-760`).
- `PhysSwimming` braucht ein `PhysicsVolume` mit `bWaterVolume`, sonst fällt die Figur zurück in „Falling“. Der Wechsel passiert, wenn die Kapsel-Mitte im Volumen liegt, also etwa ab Hüfttiefe.
- Per Skript erzeugte Volumen haben leicht keinen Brush. Danach `get_actor_bounds` prüfen, die Maße dürfen nicht 0 sein.

Werte für diesen Weg [A]:
1. Volumen nur über dem See (Baustein 7.2 erzeugt Quader aus 256-m-Zellen), Oberkante Z 0.
2. Treiben mit Kopf und Schultern draußen: `Buoyancy` = 1/0,87 ≈ 1,15. Beim Tauchen auf 1,0 bis 1,02.
3. `MaxSwimSpeed` 100 (kraulen bis 150), `BrakingDecelerationSwimming` 150, `fluid_friction` des Volumens 1,5.
4. **Tauchen:** Die Third-Person-Vorlage lenkt nur waagerecht. Im Schwimmzustand die Bewegung entlang der vollen Blickrichtung (mit Neigung) geben.

### 2.2 Eigener Bewegungsmodus (empfohlen, siehe `spielfigur-unreal.md`) [A]

| Wassertiefe | Zustand | Tempo |
|---|---|---|
| unter 25 cm | normal, Spritzer | wie an Land |
| 25 bis 60 cm | Waten | höchstens 1,4 m/s |
| 60 bis 130 cm | tiefes Waten | höchstens 0,8 m/s |
| ab 130 cm (zurück unter 110 cm) | Schwimmen, Kapselmitte bei Z -35 | 0,9 bis 1,6 m/s |
| Kapselmitte unter -55 cm | Tauchen, leichter Auftrieb | 0,9 bis 1,6 m/s |

## 3. Boot: Auftrieb, Widerstand, Bewegung

### 3.1 Schlauchboot als Punkte auf dem Schlauch [A]

Beispiel: Packraft 293 × 87 cm, Schlauchdurchmesser 26,5 cm. Für andere Boote Maße ersetzen.

1. Gewicht m: Boot 5 + Person 80 + Gepäck 15 bis 45 kg = 100 bis 130 kg (angenommen).
2. Zehn Punkte auf der Schlauchmitte (x vor, y seitlich, in m): (±1,33; 0), (±0,90; ±0,25), (±0,35; ±0,30). Jeder vertritt L = 0,54 m Schlauch (zusammen 5,4 m). Dazu 2 Bodenpunkte zu je 0,29 m², Boden 3 cm über der Schlauchunterkante.
3. Je Punkt: `h = clamp(r - z_Punkt, 0, 2r)` mit r = 0,1325 m.
4. Eingetauchte Querschnittsfläche: `A = r²·acos((r-h)/r) - (r-h)·sqrt(2rh - h²)`.
5. Auftrieb nach oben: `F = 1000·9,81·A·L` (Newton); Bodenpunkt: `1000·9,81·0,29·max(Tiefgang - 0,03; 0)`.
6. Dämpfung je eingetauchtem Punkt: `-100 Ns/m · v_z` (Summe 1000, etwa ein Drittel der kritischen Dämpfung).
7. Widerstand in Bootsrichtungen: längs `-0,5·1000·0,06·|v|·v` (50 N ergeben 1,3 m/s), quer mit 0,45; Gierdämpfung rund 40 Nm·s; die zwei Finnen erhöhen Quer- und Gierwert.
8. Paddel: abwechselnd links und rechts 0,55 m außen, Spitze 80 N.
9. **In Unreal:** Kräfte mit 100 malnehmen (Einheit kg·cm/s²), Drehmomente mit 10.000. Masse fest setzen, Schwerpunkt etwa 30 cm über der Schlauchmitte.
10. Ergebnis zur Kontrolle: Tiefgang 7,7 / 8,5 / 9,3 cm bei 100 / 115 / 130 kg, Federhärte etwa 19 kN/m, Eigenfrequenz um 2 Hz, seitlich stabil.

Je Teilpunkt die Wellenhöhe abfragen (4 bis 6 Punkte genügen) und Lage daraus über Feder-Dämpfer führen.

### 3.2 Eigenbewegung und Abdrift

[B] Gemessene Treibgesetze aus der Seenotrettung ([OpenDrift OBJECTPROP.DAT](https://raw.githubusercontent.com/OpenDrift/opendrift/master/opendrift/models/OBJECTPROP.DAT)), Anteil vom 10-m-Wind:

| Objekt | in Windrichtung | quer |
|---|---|---|
| Seekajak mit Person auf dem Achterdeck | 1,16 % + 11 cm/s | ± 0,41 % |
| Surfbrett mit Person | 1,93 % | ± 0,51 % |
| Rettungsinsel ohne Ballast (Mittel) | 3,70 % | ± 1,98 % |
| Rettungsinsel ohne Ballast, ohne Dach, ohne Treibanker | 5,34 % + 10 cm/s | ± 2,26 % |

Für das Packraft [A]: **3 % von U, quer ± 1 %** → 3 m/s: 0,1 m/s; 9: 0,3; 13: 0,4; 17: 0,5; 22: 0,7. Ohne Kiel dreht es sich im Stand langsam quer zum Wind und giert.

**Eigenbewegung [A]** (Masse 95 kg, Wasserlinie 2,6 × 0,8 m, mitbewegte Wassermasse berücksichtigt; keine Messungen gefunden):

| Bewegung | Eigenperiode | Dämpfung ζ |
|---|---|---|
| Heben | 1,2 bis 1,4 s | 0,3 |
| Nicken | 1,2 bis 1,4 s | 0,3 |
| Rollen | 1,5 bis 2,0 s | 0,2 |

Die Wellenperioden (1,0 bis 2,3 s) liegen genau in diesem Bereich. Wellen länger als 6 m trägt das Boot mit, unter 1,5 m mittelt es sie weg. Umsetzung: Wellenhöhe an 4 bis 6 Punkten unter dem Rumpf abfragen, Lage daraus über Feder-Dämpfer. Schräglage bei Spielwellen: 3 m/s 2°, 9 m/s 6 bis 8°, 17 m/s 10 bis 15°.

## 4. Fische

### 4.1 Belegt

- Typische Arten nährstoffarmer Waldseen Südskandinaviens: Barsch, Hecht, Plötze, Maräne, kleine Maräne, dazu Aal, selten Schleie und Forelle. Barsch und Plötze stehen vor allem bis 6 m, Maränen tiefer oder im Freiwasser (Befischungsberichte der schwedischen Bezirksverwaltungen).
- Kostenlose Modelle der europäischen Arten bei Fab: keine gefunden. „Fish - Java barb“ (CC BY) ist plötzenähnlich, aber eine asiatische Art.
- Sketchfab, Lizenz CC BY (Namensnennung), laut Schnittstelle ohne Bewegung außer beim letzten:

| Art | Modell | Flächen |
|---|---|---|
| Barsch | [European perch](https://sketchfab.com/3d-models/european-perch-fecae0f415b2400aadf298374797f8fc) | 157.000 |
| Hecht | [Northern Pike (Esox lucius)](https://sketchfab.com/3d-models/northern-pike-esox-lucius-925bde79283242cf98b93d281259aa20) | 128.000 |
| Plötze | [Common roach](https://sketchfab.com/3d-models/common-roach-71765d3b8a9c49358b12338972cee4e1) | 475.000 |
| Plötze, leicht, animiert | [Common Roach](https://sketchfab.com/3d-models/common-roach-f92e74e09784417abe611b51594f56c5) | 656 |

- [OpenGameArt Perch](https://opengameart.org/content/perch-fish), CC-BY 3.0, einfaches Modell (Suchauszug).
- Epic-Anleitung für Schwärme: [Niagara fish Schooling](https://forums.unrealengine.com/t/community-tutorial-niagara-fish-schooling-mesh-particle/649352).

Urheberschaft der Sketchfab-Modelle ist nicht geprüft. Die lizenzfreie Alternative ist das eigene Netz aus Baustein 7.7 (gut genug auf 1 bis 3 m in braunem Wasser).

### 4.2 Verhalten und Mengen [A]

- Für die Kulisse reine Materialbewegung: Kreisbahn, Körperwelle, Flucht vor der Kamera, ohne Spielcode und per Python baubar. Niagara lässt sich per Python schlecht bauen, Mass ist für rund 200 Fische zu groß.
- Mengen auf einem etwa 90 × 90 m großen Uferbereich: Barsch 6 Schwärme zu 8 bis 14 (0,8 bis 3 m tief, am Schilf), Plötze 3 zu 30 bis 50 (1 bis 3,5 m, frei), Hecht 6 bis 10 einzeln, fast stehend, an Schilf und Seerosen.
- Größen: Barsch meist 20 bis 27 cm, einzelne bis 40, Hecht 30 bis 100 cm, Plötze 12 bis 22 cm.

## 5. Leistungsbudget 4K, RTX 5090 (geschätzt, mit `stat gpu` messen)

| Posten | Schätzung |
|---|---|
| Nachbearbeitung unter Wasser (über Wasser fast 0) | 1 bis 2 ms |
| Unterseite | 0,2 bis 0,5 ms |
| Kaustik und Brechung von oben | 0,2 bis 0,5 ms |
| rund 200 Fische, Grunddinge | unter 1 ms |
| eine Würfelaufnahme (6 Ansichten) | **einmalig 10 bis 40 ms, größtes Risiko** |

Ruckelt die Aufnahme: Größe 512, `max_view_distance_override` 30000, seltener aufnehmen. Lumen in der Aufnahme erst zuschalten, wenn die Umgebung sichtbar zu dunkel ist (kostet, Nähte zwischen den Würfelseiten).

## 6. Reihenfolge und Prüfpunkte

| Nr. | Schritt | Prüfpunkt |
|---|---|---|
| 1 | Deckkraft 0 im Wassermaterial bestätigen | Grund am Ufer sichtbar |
| 2 | 7.2 Seenetz | Senken neben dem See trocken; von oben Wasser da (sonst Umlaufsinn tauschen); Volumen-Maße nicht 0 |
| 3 | Brechung und Kaustik | Ufersteine verzerren leicht, nichts verschmiert; Kaustik bei 0,3 bis 1 m |
| 4 | Seegrund-Material | keine Ersatzmuster, ab 1 m anderer Grund |
| 5 | 7.4 Unterseite | von unten Ufer im Fenster und in der richtigen Himmelsrichtung (sonst Achsen im Abgriff tauschen); Helligkeit wie direkt; von oben unverändert |
| 6 | 7.5 Nachbearbeitung | über Wasser Bild unverändert (Vergleichsfoto); halb eingetaucht saubere Linie; unter Wasser 3 m Sicht; Senken ohne Effekt |
| 7 | 7.6 Grund, dann Prüfung auf schwebende Teile | keine; Stängel treffen die Blätter |
| 8 | 7.7 Fische | schwimmen mit dem Kopf voran, kein Aufblitzen am Bildrand, Beleuchtung dreht mit |
| 9 | Spiellogik 1.3, Schwimmen | Tauchen nach Blickrichtung, Tropfen klingen ab |
| 10 | Boot | Tiefgang wie in 3.1 |

## 6a. Geprüfte Rechenkerne für Boot, Angel und Fische

Fertiges C++ ohne Unreal: `code/kerne/` (Übersicht und Prüfwerte in der README dort). Kennwerte: Tiefgang 7,5 cm bei 95 kg, Rollzeit 1,23 s, Reisetempo 4,0 km/h, Abdrift 0,12 / 0,46 / 0,89 m/s bei 3 / 9 / 17 m/s Wind, Kentern breitseits erst um 17 m/s und nur ohne Paddelstütze. Hecht beißt in der Dämmerung 1,7-mal so gut wie mittags und bei 7 statt 3 m/s Wind 1,9-mal so gut (Kuparinen u. a. 2010).

## 6b. Erprobte schlanke Fassung (25.12.2026, Unreal 5.9.0)

Fertiges Bauskript: `code/unterwasser_unreal.py`. Ergebnis angesehen: Himmelsfenster mit Baumkante, Totalreflexion, braune Trübung, Strahlen, Schwebteilchen, Wasserlinie. Unterseite 976, Nachbearbeitung 1.479 Anweisungen, Netz 110.000 Dreiecke.

- **Keine Würfelaufnahme nötig:** Der Knoten `SkyLightEnvMapSample` liefert den Himmel in der gebrochenen Richtung aus dem laufenden Himmelslicht (nur Domäne Surface). Bäume im Fenster über eine Karte der Kronenhöhen entlang des Strahls. Kosten nur unter Wasser, kein Ruckeln durch sechs Zusatzansichten.
- **Keine Spiellogik nötig:** Nachbearbeitung und Unterseite rechnen die Wellenhöhe an der Kamera selbst, mit derselben Wellenfunktion wie die Oberfläche. Wind und Wellenrichtung kommen aus der Parameter Collection.
- **Unterseite als eigenes Netz mit umgekehrtem Umlaufsinn,** 0,6 cm unter der Oberfläche; ist die Kamera höher als 2,6 m, zieht der Vertex-Shader alles in einen Punkt.
- **Farbe von Moorwasser:** Absorption (0,0061 / 0,0080 / 0,0160) und Streuung (0,000115 / 0,000121 / 0,000098) je cm, unter Wasser mal 1,5, Mehrfachstreuung 1,05. Fast gleiche Streuung in Rot und Grün wirkt gelbgrün, zu wenig Grün wirkt orange. Zielverhältnis Rot zu Grün des gestreuten Lichts rund 1,25.
- Editor-Gitter für Aufnahmen mit `ShowFlag.Grid 0` ausblenden.

## 7. Codebausteine (Unreal-Python und HLSL, ungeprüfte Entwürfe)

Fehlt in Python ein Aufzählungsname (`SceneTextureId`, `RefractionMode`, `MaterialPositionTransformSource`), mit `dir(unreal.…)` nachsehen. Zufall im HLSL nur mit ganzzahligem Hash, Eingangsnamen auf Doppelte prüfen.

### 7.1 `uw_gemeinsam.py`: Helfer, Netzbau aus Python, Kaustik und Rauschen

```python
# Gemeinsame Helfer (per exec eingebunden)
ml=unreal.MaterialEditingLibrary; at=unreal.AssetToolsHelpers.get_asset_tools(); al=unreal.EditorAssetLibrary
ea=unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
P='/Game/See/Material'; MP=unreal.MaterialProperty; OT=unreal.CustomMaterialOutputType

def neu(name):
    z=f'{P}/{name}'
    if al.does_asset_exist(z):
        m=unreal.load_asset(z); ml.delete_all_material_expressions(m); return m
    return at.create_asset(name,P,unreal.Material,unreal.MaterialFactoryNew())
def E(m,k,x=-1300,y=0): return ml.create_material_expression(m,k,x,y)
def kn(m,k,y): return (E(m,k,-1300,y),'')
def sk(m,n,v,y):
    e=E(m,unreal.MaterialExpressionScalarParameter,-1300,y); e.set_editor_property('parameter_name',n); e.set_editor_property('default_value',v); return (e,'')
def ve(m,n,v,y):
    e=E(m,unreal.MaterialExpressionVectorParameter,-1300,y); e.set_editor_property('parameter_name',n); e.set_editor_property('default_value',unreal.LinearColor(*v)); return (e,'')
def tx(m,n,textur,art,y):
    e=E(m,unreal.MaterialExpressionTextureObjectParameter,-1300,y); e.set_editor_property('parameter_name',n); e.set_editor_property('texture',textur); e.set_editor_property('sampler_type',art); return (e,'')
def hl(m,code,ein,typ,y=0,x=-600):
    namen=[n for n,_ in ein]
    if len(namen)!=len(set(namen)): raise Exception('Doppelte Eingangsnamen '+str(namen))
    e=E(m,unreal.MaterialExpressionCustom,x,y); e.set_editor_property('code',code); e.set_editor_property('output_type',typ)
    l=[]
    for n in namen:
        i=unreal.CustomInput(); i.set_editor_property('input_name',n); l.append(i)
    e.set_editor_property('inputs',l)
    for n,(q,aus) in ein:
        if not ml.connect_material_expressions(q,aus,e,n): raise Exception('Eingang '+n)
    return (e,'')
def raus(q,prop):
    if not ml.connect_material_property(q[0],q[1],prop): raise Exception('Ausgang '+str(prop))
def fertig(m):
    ml.recompile_material(m)
    if not ml.get_statistics(m).get_editor_property('num_pixel_shader_instructions'): raise Exception('Material übersetzt nicht: '+m.get_name())
    al.save_loaded_asset(m)

def netz(name,verts,tris,uvs=None):
    z=f'/Game/See/Netze/{name}'
    sm=unreal.load_asset(z) if al.does_asset_exist(z) else al.duplicate_asset('/Engine/BasicShapes/Plane',z)
    d=unreal.StaticMesh.create_static_mesh_description(); pg=d.create_polygon_group(); ids=[]
    for v in verts:
        i=d.create_vertex(); d.set_vertex_position(i,unreal.Vector(*v)); ids.append(i)
    for t in tris:
        ecke=[]
        for k in t:
            a=d.create_vertex_instance(ids[k]); d.set_vertex_instance_uv(a,unreal.Vector2D(*(uvs[k] if uvs else (0,0))),0); ecke.append(a)
        d.create_triangle(pg,ecke)
    sm.build_from_static_mesh_descriptions([d],False,False)
    es=unreal.get_editor_subsystem(unreal.StaticMeshEditorSubsystem); b=es.get_lod_build_settings(sm,0)
    b.set_editor_property('recompute_normals',True); b.set_editor_property('recompute_tangents',True); es.set_lod_build_settings(sm,0,b)
    al.save_loaded_asset(sm); return sm

# Kaustik, Rauschen, gebrochene Sonnenrichtung (pcg3d-Hash)
HLSL_U=r'''struct U{
 uint3 h(int3 c){uint3 v=uint3(c+1048576)*1664525u+1013904223u; v.x+=v.y*v.z; v.y+=v.z*v.x; v.z+=v.x*v.y; v^=v>>16u; v.x+=v.y*v.z; v.y+=v.z*v.x; v.z+=v.x*v.y; return v;}
 float3 r(int3 c){return float3(h(c)>>8u)/16777216.0;}
 float w(float2 p){int2 i=int2(floor(p)); float2 f=frac(p); f=f*f*(3-2*f);
  return lerp(lerp(r(int3(i,0)).x,r(int3(i+int2(1,0),0)).x,f.x),lerp(r(int3(i+int2(0,1),0)).x,r(int3(i+int2(1,1),0)).x,f.x),f.y);}
 float zelle(float2 p,float t){int2 i=int2(floor(p)); float2 f=frac(p); float a=8,b=8;
  for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++){ float3 z=r(int3(i+int2(x,y),7));
   float2 q=float2(x,y)+.5+.38*sin(t*(.7+z.z)+6.2831853*z.xy)-f; float d=dot(q,q);
   if(d<a){b=a;a=d;} else if(d<b){b=d;} }
  return 1-saturate((sqrt(b)-sqrt(a))*2.2);}
 float kau(float2 x,float t){float2 v=float2(w(x/37+t*.21),w(x/37+19.3-t*.17))-.5;
  float a=zelle(x/23+v*.9,t*1.7), b=zelle(x/41-v*.7+5.2,t*1.1); return a*a*a*a*.65+b*b*b*b*.5-.233;}
 float3 sonne(){float2 h=ResolvedView.DirectionalLightDirection.xy/1.333; return float3(h,sqrt(max(1-dot(h,h),.05)));}
} u;
'''
```

### 7.2 Wasserfläche nur über dem See, Schwimm-Volumen aus der Wassermaske

`X0, Y0` = Rasterindex des Weltursprungs, `RASTER` = Pixelabstand in cm.

```python
import sys; sys.path[:0]=['<PROJEKT>/Werkzeug/ue_pakete']
import numpy as np
from PIL import Image
exec(open('uw_gemeinsam.py',encoding='utf-8').read()); X0,Y0,RASTER=2048,2048,200.0   # an die eigene Karte anpassen
Image.MAX_IMAGE_PIXELS=None
w=np.asarray(Image.open('<PROJEKT>/Material/Geodaten/ue_wassermaske.png'))>0
def zellen(Z):
    ny,nx=-(-w.shape[0]//Z),-(-w.shape[1]//Z); p=np.zeros((ny*Z,nx*Z),bool); p[:w.shape[0],:w.shape[1]]=w
    return p.reshape(ny,Z,nx,Z).any((1,3))
def welt(i,j): return ((i-X0)*RASTER,(j-Y0)*RASTER)      # Rasterpunkt -> cm

c=zellen(32); d=c.copy(); d[1:]|=c[:-1]; d[:-1]|=c[1:]       # 64-m-Zellen, eine Zelle Rand
e=d.copy(); e[:,1:]|=d[:,:-1]; e[:,:-1]|=d[:,1:]
ids={}; verts=[]; tris=[]
def v(i,j):
    if (i,j) not in ids:
        ids[(i,j)]=len(verts); x,y=welt(i*32,j*32); verts.append((x,y,0.0))
    return ids[(i,j)]
for j,i in zip(*np.nonzero(e)):
    i,j=int(i),int(j); a,b,c_,d_=v(i,j),v(i+1,j),v(i,j+1),v(i+1,j+1)
    tris+=[(a,c_,b),(b,c_,d_)]                                  # Normale nach oben
oben=netz('SM_Seeflaeche',verts,tris)
unten=netz('SM_SeeUnterseite',verts,[(t[0],t[2],t[1]) for t in tris])

def akteur(name,sm,mat=None):
    a=next((a for a in ea.get_all_level_actors() if a.get_actor_label()==name),None) or ea.spawn_actor_from_class(unreal.StaticMeshActor,unreal.Vector(0,0,0))
    a.set_actor_label(name); a.set_folder_path('See'); a.set_actor_location(unreal.Vector(0,0,0),False,False); a.set_actor_scale3d(unreal.Vector(1,1,1))
    a.set_editor_property('is_spatially_loaded',False)
    k_=a.static_mesh_component; k_.set_static_mesh(sm); k_.set_collision_enabled(unreal.CollisionEnabled.NO_COLLISION)
    for k in ('cast_shadow','affect_dynamic_indirect_lighting','affect_distance_field_lighting','visible_in_ray_tracing'): k_.set_editor_property(k,False)
    if mat: k_.set_material(0,mat)
akteur('Wasser',oben,unreal.load_asset(P+'/M_Wasser'))
akteur('WasserUnten',unten)

# Schwimm-Volumen: 256-m-Zellen gierig zu Rechtecken
g=zellen(128); frei=g.copy(); kaesten=[]
for j in range(g.shape[0]):
    for i in range(g.shape[1]):
        if not frei[j,i]: continue
        n=1
        while i+n<g.shape[1] and frei[j,i+n]: n+=1
        h=1
        while j+h<g.shape[0] and frei[j+h,i:i+n].all(): h+=1
        frei[j:j+h,i:i+n]=False; kaesten.append((i,j,n,h))
for a in ea.get_all_level_actors():
    if str(a.get_folder_path()).startswith('See/Schwimmen'): ea.destroy_actor(a)
for i,j,n,h in kaesten:
    x0,y0=welt(i*128,j*128); x1,y1=welt((i+n)*128,(j+h)*128); t=3500.0
    a=ea.spawn_actor_from_class(unreal.PhysicsVolume,unreal.Vector((x0+x1)/2,(y0+y1)/2,-t/2))
    a.set_actor_scale3d(unreal.Vector((x1-x0)/200,(y1-y0)/200,t/200))
    a.set_editor_property('water_volume',True); a.set_editor_property('fluid_friction',1.5)
    a.set_editor_property('is_spatially_loaded',False); a.set_folder_path('See/Schwimmen')
f'{len(tris)} Dreiecke, {len(kaesten)} Volumen, Maße letztes: {a.get_actor_bounds(False)[1]}'
```

### 7.3 Brechung und Kaustik der Oberseite

Siehe `naturwelt-see-wasser-und-wellen.md`, Abschnitt 6.2.

### 7.4 Würfelaufnahme und Unterseite (Unlit, Opaque)

`WELLEN` ist der Wellencode des Oberflächenmaterials ohne Ufertiefe.

```python
exec(open('uw_gemeinsam.py',encoding='utf-8').read())
z=P+'/RT_Ueberwasser'
rt=unreal.load_asset(z) if al.does_asset_exist(z) else at.create_asset('RT_Ueberwasser',P,unreal.TextureRenderTargetCube,unreal.TextureRenderTargetCubeFactoryNew())
rt.set_editor_property('size_x',1024); rt.set_editor_property('hdr',True); al.save_loaded_asset(rt)
for a in ea.get_all_level_actors():
    if a.get_actor_label()=='Ueberwasserkamera': ea.destroy_actor(a)
cap=ea.spawn_actor_from_class(unreal.SceneCaptureCube,unreal.Vector(3000,3000,40))     # dort ist Wasser
cap.set_actor_label('Ueberwasserkamera'); cap.set_folder_path('See')
cc=cap.get_editor_property('capture_component_cube')
weg=[a for a in ea.get_all_level_actors() if a.get_actor_label() in ('Wasser','WasserUnten')]
for k,v in (('texture_target',rt),('capture_source',unreal.SceneCaptureSource.SCS_SCENE_COLOR_HDR),('capture_every_frame',False),
            ('capture_on_movement',False),('always_persist_rendering_state',True),('hidden_actors',weg)): cc.set_editor_property(k,v)
cc.capture_scene()

# Wellen: derselbe Code wie oben, ohne Ufertiefe
src=open('wassermaterial.py',encoding='utf-8').read()
WELLEN=src.split("WELLEN=r'''")[1].split("'''")[0]
alt='float tief=max(SD-PD,0)/max(PD,1)*max(K.z-W.z,0);'
if alt not in WELLEN: raise Exception('Wellencode hat sich geändert')
WELLEN=WELLEN.replace(alt,'float tief=100;')
OPTIK=r'''
float3 I=normalize(W-K), N=normalize(NW.xyz);
float ci=saturate(dot(I,N)), k=1-1.777*(1-ci*ci);
float3 ext=max(Ext,1e-5), S0=(Streu/ext)/(4*PI);
float3 licht=ResolvedView.DirectionalLightColor.rgb*PI*saturate(ResolvedView.DirectionalLightDirection.z*4)+Himmel;
float3 R=I-2*dot(I,N)*N;
float3 spiegel=S0*licht/(1-min(R.z,0));
float F=1; float3 luft=0;
if(k>0){ float ct=sqrt(k); float3 T=normalize(1.333*I-(1.333*ci-ct)*N);
 float rs=(1.333*ci-ct)/(1.333*ci+ct), rp=(ci-1.333*ct)/(ci+1.333*ct); F=.5*(rs*rs+rp*rp);
 luft=Wuerfel.SampleLevel(WuerfelSampler,T,0).rgb*Helligkeit; }
return lerp(luft,spiegel,F);
'''
m=neu('M_Wasser_Unten'); m.set_editor_property('shading_model',unreal.MaterialShadingModel.MSM_UNLIT)
wp=kn(m,unreal.MaterialExpressionWorldPosition,0); ka=kn(m,unreal.MaterialExpressionCameraPositionWS,80); ti=kn(m,unreal.MaterialExpressionTime,160)
nw=hl(m,WELLEN,[('W',wp),('T',ti),('K',ka),('Wind',sk(m,'Wind_ms',2.2,240)),('WR',sk(m,'Windrichtung_rad',.6,320)),
                ('PW',sk(m,'PixelWinkel',.0007,400)),('RM',sk(m,'RauheitMax',.26,480))],OT.CMOT_FLOAT4,0,-900)
x=hl(m,OPTIK,[('W',wp),('K',ka),('NW',nw),('Ext',ve(m,'Ext',(.0063,.00926,.03422,0),560)),('Streu',ve(m,'Streuung',(.0003,.00026,.00022,0),660)),
              ('Himmel',ve(m,'Himmel_lux',(9000,11000,14000,0),760)),('Wuerfel',tx(m,'Ueberwasser',rt,unreal.MaterialSamplerType.SAMPLERTYPE_LINEAR_COLOR,860)),
              ('Helligkeit',sk(m,'Helligkeit',1.0,960))],OT.CMOT_FLOAT3,300,-400)
raus(x,MP.MP_EMISSIVE_COLOR); fertig(m)
for a in ea.get_all_level_actors():
    if a.get_actor_label()=='WasserUnten': a.static_mesh_component.set_material(0,m)
'Unterseite fertig'
```

`Helligkeit`: physikalisch wäre die Strahldichte im Wasser 1,78-mal höher; nach Augenmaß einstellen.

### 7.5 Nachbearbeitung: Trübung, Lichtstrahlen, Schwebteilchen, Wasserlinie, Tropfen

`URSPRUNG` und `KARTE` = Ursprung und Größe der Wassermaske in Pixeln bei 200 cm je Pixel.

```python
exec(open('uw_gemeinsam.py',encoding='utf-8').read())
t=unreal.AssetImportTask()
for k,v in (('filename','<PROJEKT>/Material/Geodaten/ue_wassermaske.png'),('destination_path',P),('destination_name','T_wassermaske'),
            ('replace_existing',True),('automated',True),('save',False)): t.set_editor_property(k,v)
at.import_asset_tasks([t]); mk=unreal.load_asset(P+'/T_wassermaske')
for k,v in (('srgb',False),('compression_settings',unreal.TextureCompressionSettings.TC_GRAYSCALE),('mip_gen_settings',unreal.TextureMipGenSettings.TMGS_NO_MIPMAPS),
            ('never_stream',True),('address_x',unreal.TextureAddress.TA_CLAMP),('address_y',unreal.TextureAddress.TA_CLAMP)): mk.set_editor_property(k,v)
al.save_loaded_asset(mk)
z=P+'/MPC_Wasser'
mpc=unreal.load_asset(z) if al.does_asset_exist(z) else at.create_asset('MPC_Wasser',P,unreal.MaterialParameterCollection,unreal.MaterialParameterCollectionFactoryNew())
s=unreal.CollectionScalarParameter(); s.set_editor_property('parameter_name','Auftauch'); s.set_editor_property('default_value',100.0)
mpc.set_editor_property('scalar_parameters',[s]); al.save_loaded_asset(mpc)

PP=r'''
float3 szene=Farbe.rgb, bild=szene;
float3 K=Kam, ray=-normalize(CV);
float vor=max(dot(ray,ResolvedView.ViewForward),1e-3);
float see=step(.01,Maske.SampleLevel(MaskeSampler,(K.xy/200+URSPRUNG)/KARTE,0).r);
float3 Pn=K+ray*(ResolvedView.NearPlane/vor);
float hw=(u.w(Pn.xy/37+Zeit*.9)+u.w(Pn.xy/11-Zeit*1.3)-1)*Welle;
float ab=hw-Pn.z;
float nass=see*saturate(ab/.1+.5);
[branch] if(nass>0){
 float3 ext=max(Ext,1e-5);
 float d=min(Tiefe.r/vor,1e5); if(K.z<0 && ray.z>1e-4) d=min(d,-K.z/ray.z);
 float3 P=K+ray*d; float zp=max(-P.z,0), h0=max(-K.z,0);
 float3 s=u.sonne(); float hell=saturate(ResolvedView.DirectionalLightDirection.z*4);
 float3 C=szene;
 [branch] if(zp>2 && d<1500){
  float weich=smoothstep(3,25,zp)*exp(-zp/150)*saturate(Normale.z*1.3)*(1-smoothstep(700,1500,d))*hell;
  C*=max(1+Kaustik*3*weich*u.kau(P.xy+s.xy/s.z*zp,Zeit),.25); }
 float3 Es=ResolvedView.DirectionalLightColor.rgb*PI*hell;
 float3 S0=(Streu/ext)/(4*PI);
 float m=max(1-ray.z,1e-3);
 float cs=dot(ray,s), hg=.64/pow(1.36-1.2*cs,1.5);
 float3 L=S0*(Es*(.6+.4*hg)+Himmel)*exp(-ext*h0)*(1-exp(-ext*m*d))/m;
 // Lichtstrahlen
 float dt=min(d,600)/20, jit=u.r(int3(int2(Parameters.SvPosition.xy),int(View.StateFrameIndexMod8))).x, summe=0;
 for(int k=0;k<20;k++){ float t=(k+jit)*dt; float3 p=K+ray*t; float tz=max(-p.z,0); float2 q=p.xy+s.xy/s.z*tz;
  float a=u.w(q/31+Zeit*float2(.35,.2)), b=u.w(q/53-Zeit*float2(.2,.31)+7.1), v=saturate(1-abs(a-b)*2.5); v*=v;
  summe+=(v*v-.193)*exp(-ext.g*(t+tz))*dt; }
 L=max(L+Strahlen*S0*Es*hg*ext*summe,0);
 // Schwebteilchen: Lauf durch 12-cm-Zellen
 float3 drift=float3(6*sin(Zeit*.11),6*cos(Zeit*.07),Zeit*.35);
 float3 o=(K+drift)/12; int3 c=int3(floor(o)); int3 st=int3(lerp(-1.0,1.0,step(0,ray)));
 float3 td=1/max(abs(ray),1e-4), tm=lerp(o-floor(o),floor(o)+1-o,step(0,ray))*td;
 float teil=0;
 for(int k=0;k<24;k++){
  if(u.r(c).x<.22){ float3 pp=(float3(c)+.2+.6*u.r(c+int3(91,17,53)))*12-drift-K; float t=dot(pp,ray);
   if(t>8 && t<d) teil+=saturate(1-length(pp-ray*t)/(.05+.06*u.r(c).y+t*.0007))*exp(-ext.g*t); }
  if(tm.x<tm.y && tm.x<tm.z){c.x+=st.x; tm.x+=td.x;} else if(tm.y<tm.z){c.y+=st.y; tm.y+=td.y;} else {c.z+=st.z; tm.z+=td.z;} }
 L+=Teilchen*teil*S0*(Es*hg+Himmel)*exp(-ext*h0);
 float3 uw=(C*exp(-ext*(d+zp))+L)*min(exp(ext.g*h0*Anpassung),3);
 bild=lerp(szene,uw,nass);
}
float rand_=ab/.22;                                   // kein pow mit negativer Basis
bild*=1-.45*see*exp(-rand_*rand_);
[branch] if(Auftauch<5){
 float2 vp=GetViewportUV(Parameters);
 float2 g=vp*float2(ResolvedView.ViewSizeAndInvSize.x*ResolvedView.ViewSizeAndInvSize.w,1)*9; g.y-=Auftauch*.35;
 float3 z=u.r(int3(int2(floor(g)),31)); float2 dm=frac(g)-(.25+.5*z.xy); float q=length(dm)/(.07+.14*z.z);
 if(z.x<.5 && q<1){
  float2 uv=ViewportUVToSceneTextureUV(saturate(vp-dm*.12),14);
  float3 tr=SceneTextureLookup(ClampSceneTextureUV(uv,14),14,true).rgb*View.OneOverPreExposure;
  bild=lerp(bild,tr,saturate(1-Auftauch/5)*(1-smoothstep(.75,1,q))); } }
return bild;
'''
m=neu('M_Unterwasser'); m.set_editor_property('material_domain',unreal.MaterialDomain.MD_POST_PROCESS)
m.set_editor_property('blendable_location',unreal.BlendableLocation.BL_SCENE_COLOR_BEFORE_DOF)
def st(i,y):
    e=E(m,unreal.MaterialExpressionSceneTexture,-1300,y); e.set_editor_property('scene_texture_id',i); return (e,'Color')
auf=E(m,unreal.MaterialExpressionCollectionParameter,-1300,1500); auf.set_editor_property('collection',mpc); auf.set_editor_property('parameter_name','Auftauch')
ein=[('Farbe',st(unreal.SceneTextureId.PPI_POST_PROCESS_INPUT0,0)),('Tiefe',st(unreal.SceneTextureId.PPI_SCENE_DEPTH,120)),
 ('Normale',st(unreal.SceneTextureId.PPI_WORLD_NORMAL,240)),('CV',kn(m,unreal.MaterialExpressionCameraVectorWS,360)),
 ('Kam',kn(m,unreal.MaterialExpressionCameraPositionWS,440)),('Zeit',kn(m,unreal.MaterialExpressionTime,520)),
 ('Maske',tx(m,'Maske',mk,unreal.MaterialSamplerType.SAMPLERTYPE_LINEAR_GRAYSCALE,600)),('Auftauch',(auf,'')),
 ('Ext',ve(m,'Ext',(.0063,.00926,.03422,0),700)),('Streu',ve(m,'Streuung',(.0003,.00026,.00022,0),800)),('Himmel',ve(m,'Himmel_lux',(9000,11000,14000,0),900)),
 ('Welle',sk(m,'Welle_cm',.6,1000)),('Kaustik',sk(m,'Kaustik',.35,1080)),('Strahlen',sk(m,'Strahlen',.6,1160)),
 ('Teilchen',sk(m,'Teilchen',.5,1240)),('Anpassung',sk(m,'Anpassung',.35,1320))]
raus(hl(m,HLSL_U+PP,ein,OT.CMOT_FLOAT3,0,-500),MP.MP_EMISSIVE_COLOR); fertig(m)
next(a for a in ea.get_all_level_actors() if a.get_actor_label()=='Bildstimmung').add_or_update_blendable(m,1.0)
'Nachbearbeitung fertig'
```

### 7.6 Seerosenstängel, Steine und Totholz auf den Grund

`raeume`, `merke_alles`, `boden`, `setze`, `streuakteure` sind eigene Helfer: Ordner leeren, Bodenhöhe messen, Teil aufsetzen, Instanzen je Netz anlegen.

```python
exec(open('uw_gemeinsam.py',encoding='utf-8').read())
random.seed(35); raeume('Inselgrund'); merke_alles()
R,N=8,12; V=[]; T=[]
for k in range(N+1):
    t=k/N; cx,cy=7*math.sin(math.pi*t),4*math.sin(2*math.pi*t)
    for j in range(R+1):
        a_=2*math.pi*j/R; V.append((cx+.55*math.cos(a_),cy+.55*math.sin(a_),-100*(1-t)))
for k in range(N):
    for j in range(R):
        a=k*(R+1)+j; b=a+R+1; T+=[(a,b,a+1),(b,b+1,a+1)]
stiel=netz('SM_Seerosenstiel',V,T)
m=neu('M_Stiel'); c=E(m,unreal.MaterialExpressionConstant3Vector,-300,0); c.set_editor_property('constant',unreal.LinearColor(.045,.05,.012,1)); raus((c,''),MP.MP_BASE_COLOR)
r=E(m,unreal.MaterialExpressionConstant,-300,200); r.set_editor_property('r',.6); raus((r,''),MP.MP_ROUGHNESS)
m.set_editor_property('used_with_instanced_static_meshes',True); fertig(m); stiel.set_material(0,m); al.save_loaded_asset(stiel)
stiele=[]
for a in ea.get_all_level_actors():
    if a.get_actor_label()=='Insel_Seerosen':
        for c_ in a.get_components_by_class(unreal.InstancedStaticMeshComponent):
            for i in range(c_.get_instance_count()):
                o=c_.get_instance_transform(i,True).translation; g=boden(o.x,o.y)
                if g is not None and g<-15: stiele.append(unreal.Transform(unreal.Vector(o.x,o.y,0),unreal.Rotator(roll=0,pitch=0,yaw=random.uniform(0,360)),unreal.Vector(1,1,-g/100)))
streuakteure({('Stiele',stiel.get_path_name()):stiele},'Inselgrund','Grund_')

reg=unreal.AssetRegistryHelpers.get_asset_registry(); alle={}
for a in reg.get_assets_by_path('/Game/Fab/Megascans/3D',True):
    if str(a.asset_class_path.asset_name)=='StaticMesh' and '/Raw/' not in str(a.package_name):
        alle.setdefault(str(a.package_name).split('/3D/')[1].split('/')[0].lower(),[]).append(a)
def M(*q): return [x.get_asset() for k in alle if k.startswith(q) for x in alle[k]]
STEINE=M('mossy_stones_pack','small_granite_rock','nordic_beach_rocks','small_tundra_rock')
HOLZ=M('eroded_pine_log','birch_log','dead_branches','fallen_pine_branches','mossy_branch')
def streue(teile,ordner,anzahl,tmin,tmax,gr,weit=4500):
    k=v=0
    while teile and k<anzahl and v<anzahl*30:
        v+=1; x,y=random.uniform(-weit,weit),random.uniform(-weit,weit); g=boden(x,y)
        if g is None or not -tmax<g<-tmin: continue
        if setze(random.choice(teile),x,y,random.uniform(*gr),ordner,.2,4): k+=1
    return k
a_=streue(STEINE,'Inselgrund/Steine',220,20,300,(.5,1.2)); b_=streue(HOLZ,'Inselgrund/Holz',40,40,350,(.6,1.1))
f'Stängel {len(stiele)}, Steine {a_}, Holz {b_}'
```

### 7.7 Eigene Fische mit Schwimmbewegung im Material

```python
exec(open('uw_gemeinsam.py',encoding='utf-8').read())
random.seed(36); raeume('Fische'); merke_alles()

def netz_fisch(name,L,hoch,dick,prof,flossen):
    V=[]; U=[]; T=[]; NS,NA=24,14; xp,fp=zip(*prof)
    for i in range(NS+1):
        s=i/NS; r=float(np.interp(s,xp,fp))
        for j in range(NA+1):
            a=2*math.pi*j/NA; V.append(((.5-s)*L*.88,math.sin(a)*r*dick*L/2,math.cos(a)*r*hoch*L/2)); U.append((s,j/NA))
    for i in range(NS):
        for j in range(NA):
            a=i*(NA+1)+j; b=a+NA+1; T.extend([(a,b,a+1),(b,b+1,a+1)])
    def flosse(pkt):
        n=len(V)
        for p in pkt: V.append(p); U.append((2.0,0.0))
        for k in range(1,len(pkt)-1): T.append((n,n+k,n+k+1))
    e=-.44*L
    flosse([(e,0,0),(e-.14*L,0,.13*L),(e-.08*L,0,0),(e-.14*L,0,-.13*L)])          # Schwanz
    def rand_(s,vz): return ((.5-s)*L*.88,0,vz*float(np.interp(s,xp,fp))*hoch*L/2*.92)
    for s0,s1,h,vz in flossen:
        a,b=rand_(s0,vz),rand_(s1,vz); flosse([a,(a[0]-.03*L,0,a[2]+vz*h*L),(b[0]-.02*L,0,b[2]+vz*h*L*.55),b])
    return netz(name,V,T,U)

FARBE=r'''float s=UV.x, a=UV.y; float3 aus;
if(s>1.5) aus= Art<.5? float3(.30,.06,.015) : Art<1.5? float3(.14,.08,.02) : float3(.28,.07,.02);
else{ float ob=cos(a*6.2831853), seit=min(a,1-a);
 if(Art<.5){ aus=lerp(float3(.30,.27,.09),float3(.025,.05,.018),smoothstep(-.1,.8,ob)); aus=lerp(aus,float3(.55,.54,.42),smoothstep(.55,.9,-ob));
  aus*=1-.75*smoothstep(.55,.85,.5+.5*sin(s*40+1))*smoothstep(-.5,.2,ob)*step(.2,s)*step(s,.86); }
 else if(Art<1.5){ aus=lerp(float3(.13,.16,.045),float3(.03,.045,.015),smoothstep(-.1,.8,ob));
  int2 z=int2(floor(float2(s*30+floor(a*16)*.5,a*16))); uint v=(uint(z.x+4096)*1664525u)^(uint(z.y+4096)*1013904223u); v^=v>>13; v*=1274126177u;
  aus=lerp(aus,float3(.42,.40,.16),step(.62,float(v>>24)/255.0)*step(.2,s)*(1-smoothstep(.5,.8,ob)));
  aus=lerp(aus,float3(.6,.58,.45),smoothstep(.6,.9,-ob)); }
 else aus=lerp(float3(.52,.54,.52),float3(.06,.10,.08),smoothstep(.2,.85,ob));
 float e=length(float2(s-.085,(seit-.22)*.5));
 if(e<.024) aus= e<.012? float3(.004,.004,.004) : (Art>1.5? float3(.45,.04,.015) : float3(.42,.28,.04)); }
return aus;'''
BAHN='''float R=Radius*(.35+.65*frac(Z*37.13)), ph=Zeit*Tempo/Radius+Z*.9, h2=frac(Z*91.7)*6.2831853;
float2 p=float2(cos(ph)*R+sin(ph*2.7+h2)*R*.15, sin(ph)*R*.6+sin(ph*1.9+h2*2)*R*.15);
float2 dp=float2(-sin(ph)*R+cos(ph*2.7+h2)*R*.405, cos(ph)*R*.6+cos(ph*1.9+h2*2)*R*.285);
float th=atan2(dp.y,dp.x), co=cos(th), si=sin(th);
'''
ORT=BAHN+'''float3 v=W-A; float s=saturate(.5-v.x/Laenge), wb=6.2831853*Tempo/(.7*Laenge);
float3 q=v; q.y+=Laenge*(.006+.075*s*s)*sin(6.6*s-Zeit*wb-Z*20);
float3 mitte=A+float3(p,sin(ph*2+h2)*6);
float3 weg=mitte-Kam; float ab=length(weg);
mitte+=weg/max(ab,1)*max(Flucht-ab,0)*.8;
mitte.z=min(mitte.z,-10);
return mitte+float3(co*q.x-si*q.y, si*q.x+co*q.y, q.z)-W;'''
NORMALE=BAHN+'return float3(co*Nv.x-si*Nv.y, si*Nv.x+co*Nv.y, Nv.z);'

def mat_fisch(name,art,L,radius,tempo,flucht):
    m=neu(name)
    for k,v in (('two_sided',True),('tangent_space_normal',False),('used_with_instanced_static_meshes',True),('max_world_position_offset_displacement',radius*1.2+flucht+L)): m.set_editor_property(k,v)
    an=E(m,unreal.MaterialExpressionTransformPosition,-1300,600)
    an.set_editor_property('transform_source_type',unreal.MaterialPositionTransformSource.TRANSFORMPOSSOURCE_INSTANCE)
    an.set_editor_property('transform_type',unreal.MaterialPositionTransformSource.TRANSFORMPOSSOURCE_WORLD)
    null=E(m,unreal.MaterialExpressionConstant3Vector,-1500,600); ml.connect_material_expressions(null,'',an,'')
    Z=kn(m,unreal.MaterialExpressionPerInstanceRandom,0); ti=kn(m,unreal.MaterialExpressionTime,80)
    ra=sk(m,'Radius',radius,160); te=sk(m,'Tempo',tempo,240)
    raus(hl(m,FARBE,[('UV',kn(m,unreal.MaterialExpressionTextureCoordinate,320)),('Art',sk(m,'Art',art,400))],OT.CMOT_FLOAT3,0),MP.MP_BASE_COLOR)
    gleich=[('Z',Z),('Zeit',ti),('Radius',ra),('Tempo',te)]
    raus(hl(m,ORT,gleich+[('W',kn(m,unreal.MaterialExpressionWorldPosition,480)),('A',(an,'')),('Laenge',sk(m,'Laenge',L,700)),
        ('Kam',kn(m,unreal.MaterialExpressionCameraPositionWS,780)),('Flucht',sk(m,'Flucht',flucht,860))],OT.CMOT_FLOAT3,500),MP.MP_WORLD_POSITION_OFFSET)
    raus(hl(m,NORMALE,gleich+[('Nv',kn(m,unreal.MaterialExpressionVertexNormalWS,940))],OT.CMOT_FLOAT3,1000),MP.MP_NORMAL)
    for wert,prop,y in ((.35,MP.MP_ROUGHNESS,200),(.35 if art==2 else .1,MP.MP_METALLIC,300)):
        c=E(m,unreal.MaterialExpressionConstant,-300,y); c.set_editor_property('r',wert); raus((c,''),prop)
    fertig(m); return m

# Name: Länge, Höhe, Dicke, Profil, Flossen, Art, Radius, Tempo, Flucht, Schwärme, Anzahl, Tiefe von/bis, Größen
ARTEN={
 'Barsch':(26,.30,.13,[(0,.05),(.08,.55),(.2,.9),(.33,1),(.55,.8),(.75,.45),(.9,.24),(1,.2)],[(.30,.50,.10,1),(.53,.66,.07,1),(.62,.74,.06,-1),(.30,.38,.07,-1)],0,120,18,130,6,(8,14),80,300,(.9,1.15)),
 'Ploetze':(18,.28,.11,[(0,.06),(.1,.55),(.25,.92),(.4,1),(.62,.75),(.8,.4),(.92,.22),(1,.2)],[(.42,.56,.11,1),(.66,.78,.07,-1),(.42,.50,.07,-1)],2,200,22,150,3,(30,50),100,350,(.75,1.15)),
 'Hecht':(60,.17,.11,[(0,.04),(.1,.45),(.25,.75),(.5,.92),(.72,.9),(.88,.48),(1,.32)],[(.70,.84,.07,1),(.70,.84,.06,-1),(.45,.52,.05,-1)],1,25,4,100,8,(1,1),60,200,(.55,1.6))}
info=[]
for name,(L,hoch,dick,prof,fl,art,radius,tempo,flucht,nsch,anz,t0,t1,gr) in ARTEN.items():
    sm=netz_fisch('SM_'+name,L,hoch,dick,prof,fl); sm.set_material(0,mat_fisch('M_Fisch_'+name,art,L,radius,tempo,flucht)); al.save_loaded_asset(sm)
    liste=[]; n=v=0
    while n<nsch and v<900:
        v+=1; x,y=random.uniform(-4500,4500),random.uniform(-4500,4500); g=boden(x,y)
        if g is None or not -t1<g<-t0: continue
        n+=1; tief=random.uniform(g+25,-25)
        for _ in range(random.randint(*anz)):
            s=random.uniform(*gr)      # Drehung muss 0 bleiben, das Material dreht selbst
            liste.append(unreal.Transform(unreal.Vector(x+random.gauss(0,35),y+random.gauss(0,35),tief+random.gauss(0,8)),unreal.Rotator(roll=0,pitch=0,yaw=0),unreal.Vector(s,s,s)))
    streuakteure({(name,sm.get_path_name()):liste},'Fische','Fisch_'); info.append(f'{name} {len(liste)}')
for a in ea.get_all_level_actors():
    if str(a.get_folder_path()).startswith('Fische'):
        for c in a.get_components_by_class(unreal.InstancedStaticMeshComponent):
            for k in ('cast_shadow','visible_in_ray_tracing','affect_dynamic_indirect_lighting','affect_distance_field_lighting'): c.set_editor_property(k,False)
            c.set_editor_property('instance_start_cull_distance',1200); c.set_editor_property('instance_end_cull_distance',1500)
str(info)
```

## 8. Widersprüche und offene Punkte

- **Schwimmen:** Ein Bericht nutzt `PhysicsVolume` mit Auftriebswerten (`Buoyancy` 1,15), der andere einen eigenen `MOVE_Custom`-Modus. Empfohlen ist der eigene Modus: keine Brush-Falle, freie Schwellen, kein Umschalten schon ab Hüfttiefe.
- **Eigenfrequenz des Boots:** Aus Federhärte und reiner Masse ergeben sich rund 2 Hz, mit mitbewegter Wassermasse 0,7 bis 0,8 Hz (Periode 1,2 bis 1,4 s). Der zweite Wert ist der echte. In der Physik also die Masse oder Dämpfung für die Hubbewegung erhöhen, sonst zappelt das Boot.
- **Wellen für den Auftrieb:** Frühere Annahme 0,5 bis 2 cm Höhenwelle gilt nur bei fast Windstille. Werte nach Wind stehen in `naturwelt-see-wasser-und-wellen.md`.
- Raytracing-Transluzenz (`r.RayTracedTranslucency.Allowed`) als Alternative zur Unterseite ist ungeprüft und bei großen Wäldern teuer.
- Keine Messwerte zu Nick- und Rollperioden eines Packrafts gefunden.

## Quellen

Links stehen an den Werten. Engine-Quelltext 5.9.0: `BasePassPixelShader.usf`, `SingleLayerWaterShading.ush`, `SceneCaptureRendering.cpp:822-826`, `LumenReflectionTracing.cpp:212`, `MaterialTemplate.ush:3198, 3429`, `CharacterMovementComponent.cpp:703-760, 3826-3855, 4635-4657, 6783-6806`.
