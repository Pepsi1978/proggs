# Spielfigur in Unreal: MetaHuman, Animation, Bewegung, Schwimmen, Kamera

**Stand:** 25.12.2026 15:35, ergänzt 28.12.2026 20:53 (Abschnitt 8) · **Gültig für:** Unreal Engine 5.9.0 (Windows). Tempo-, Kamera- und Tiefenwerte sind auf jede Third-Person-Figur übertragbar.
**Herkunft:** lokale Engine, Fab-Einträge, Webseiten. Der C++-Code ist ein Entwurf, hier weder übersetzt noch ausgeführt.

**Kennzeichen:** **Belegt** = in Engine, Projekt oder auf einer Webseite nachgesehen · **Abgeleitet** = Schlussfolgerung oder Schätzung · **Erfahrung** = Vorwissen, nicht nachgeprüft.

## Kurzcheck

- **Reihenfolge:** zuerst Vorlagen-Mannequin (`SKM_Manny_Simple`, `ABP_Unarmed`) mit eigener C++-Figur lauffähig machen, dann Game Animation Sample (GASP), zuletzt MetaHuman.
- **Bewegungscode:** Character Movement in C++. Mover 2.0 ist in 5.9 noch experimentell.
- **Animationen kostenlos:** GASP (500+, Motion Matching, 5.4 bis 5.9), Free Animation Library (Schwimmen, Sitzen, Aufheben, Klettern), Mixamo nur als Lückenfüller. GASP trägt „Allows usage with AI: No“.
- **Tempo:** gehen 1,5 m/s, traben 3,2, rennen 5,2, waten höchstens 1,4 / 0,8, schwimmen 0,9 bis 1,6.
- **Wasser:** ab 1,3 m Tiefe schwimmen, zurück unter 1,1 m (Hysterese gegen Flackern), Kapselmitte 35 cm unter der Oberfläche.
- **Kamera:** Schulter 1,8 m Abstand, 55 cm rechts, 75°; weit 4,5 m, 80°; Augen 90°.
- **Nanite-Verschiebung kennt keine Kollision:** mitwandernden Kollisionsteppich aus derselben Höhenrechnung bauen (5 × 5 Kacheln zu 8 m, 12,5 cm Raster).
- **Instanzierte Skelettbäume** haben ohne PhysicsAsset keine Kollision: 96 Kapseln aus den Baumpositionen um die Figur führen.
- **Eingaben und Kameras in Code** anlegen, dann braucht die Steuerung keine Handarbeit an Assets.
- **MetaHuman ist per Editor-Python baubar,** Auto-Rig und Texturen brauchen aber die Epic-Anmeldung durch einen Menschen.
- **C++-Bau:** Toolset festlegen (`-CompilerVersion=14.44.…` oder 14.50), 14.51 ist gesperrt.
- **NoAI (Stand 28.12.2026):** GASP, Epics MetaHuman-Kleidung und die meisten Fab-Frisuren tragen es. Vor dem Download klären, Modelltraining im KI-Werkzeug ausschalten (8.1).
- **UAF, Mover, MetaHuman Crowds, Mass Animation sind experimentell:** mit AnimBP, Pose Search und Character Movement bauen (8.2).
- **Ich-Ansicht:** `First Person` plus `World Space Representation`; Strähnenhaare werden dabei nicht unterstützt; Halsstumpf schließen und Kamera vor die Halsachse (8.4).
- **Schatten der eigenen Figur:** ausgeblendete Teile werfen keinen; unsichtbarer Doppelgänger mit gleicher Haltung (bugs 84). **Kamera:** nur eine Glättung, aus derselben Haltung wie der sichtbare Körper (bugs 89, 90).
- **Zwei Fassungen derselben Figur (außen, Ich-Sicht) aus EINER Kleidungsliste bauen.** Sonst wechseln Ärmellänge, Saum oder Hose mit der Perspektive; das fiel erst im Film auf.
- **Figureneditor zeigt die echte Spielfigur** (gleiche Netze, Stoffe, Haare) im echten Licht der Welt; eine eigene Bühne mit Lampen führte zu falschen Haarfarben (bugs 44).
- **Nebenfiguren:** Animation Budget Allocator und Animation Sharing vor Mass-Lösungen (8.5).

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-unterwasser-schwimmen-boot-fische.md`, `naturwelt-geraeusche.md` (Schritte), `unreal-boden-streu-und-wald.md` (Verschiebung), `fab-megascans-und-freie-inhalte.md` (Lizenzen).

## 1. Kostenlose Wege im Vergleich

### Belegt

| Weg | Inhalt | Lizenz, auch Verkauf | Bezug |
|---|---|---|---|
| **MetaHuman Creator** (Plugin, Beta) | Gesicht, Körper, Haare, Bart im Editor. Mitgeliefert: 29 Vorlagen (Ada bis Zuri), Frisuren, nur Standardshirt und kurze Hose | Teil der UE-Lizenz, frei unter 1 Mio. USD Umsatz, darüber UE-Bedingungen. In jeder Engine nutzbar. Verboten: Figur oder Animationskurven zum Trainieren oder Testen von KI. Ablauf mit KI-Werkzeugen ist erlaubt (Trainingsverbot seit 30.10.2026 für Nutzer der neuen UE-EULA aufgehoben, siehe 8.1) | schon installiert (`Engine\Plugins\MetaHuman`, rund 10 GB) |
| **Game Animation Sample** | 500+ Animationen, Motion Matching, Gehen, Laufen, Rennen, Springen, Fallen, einfaches Überwinden von Hindernissen. Vollständiges Beispielprojekt | Fab Standard License, Preis 0, "Allows usage with AI: No" | Fab bzw. Launcher, Versionen 5.4 bis 5.9, letzte Änderung 10.12.2026. Größe nicht angegeben |
| **UE-Mannequin** (Vorlage) | Idle, Gehen, Joggen in 8 Richtungen, Sprung, Fallen, `CR_Mannequin_FootIK`. Kein Hocken, Schwimmen, Sitzen | UE-Lizenz (Engine-Inhalt, nur als Teil eines Produkts) | schon im Projekt (`Content\Characters`, 126 MB) |
| **MoverExamples** (Engine) | Hocken (8 Animationen), VaultOver | UE-Lizenz | schon installiert |
| **Free Animation Library** (voxel vision) | Swim 4, Chair 4, Interaction 11, Crouch 9, Ledge Climb 6, Wall Climbing 11, Mantle 2 u. a. | Fab Standard License, Stufe "Persönlich" gratis, "Professionell" bis 11,10 € | Fab |
| **MetaHuman Cargo Pants, Hoodie, Boots, Jeans, Sweater, Techwear Outfit** (Epic) | parametrische Kleidung, Farben im Creator änderbar. Techwear = Jacke, Hose, Schuhe als EIN Stück | Cargo Pants: Fab Standard License (einzeln geprüft), Preis 0 | Fab, `.mhpkg` bzw. "Add to Project" |
| **Mixamo** | große Bewegungssammlung | laut Adobe lizenzfrei für private und kommerzielle Projekte, ausdrücklich Videospiele. Rohdateien nicht weitergeben (auch nicht gratis), kein KI-Training | Adobe-ID nötig |

Weitere Belege:
- Fab-Stufe "Persönlich" gilt bis 100.000 USD Bruttoeinnahmen der letzten 12 Monate, geprüft beim Bezug.
- UE: 5 % Royalty erst ab 1 Mio. USD je Produkt.
- "Survivor Outfit for MetaHuman" (Jacke, Hose, Stiefel, Drittanbieter) zeigt bei "License terms" nur einen Strich. **Nicht verwenden**, solange das unklar ist.
- Eine kostenlose Fab-Suche nach Schwimmanimationen ergab nur die Free Animation Library.

### Abgeleitet und Erfahrung

- Kleidung für Outdoor-Figuren: Cargo Pants plus Hoodie oder Sweater plus Boots, Farben im Creator änderbar. Für eine echte Jacke das Techwear Outfit prüfen (Jacke, Hose, Schuhe als ein Stück). Kleinteile wie Gürteltaschen als eigenes Netz am Sockel `pelvis`.
- Ähnlichkeit zu einer echten Person: Vorlage wählen und nachformen, genauer mit Kopfscan (RealityScan) und dem Engine-Skript `example_conform_from_custom_mesh.py`. Aus einem einzelnen Foto entsteht so kein Kopf.
- Erfahrung: GASP enthält auch Hocken. Es hat eine Figur auf Basis von Character Movement und das Überwinden klappt nur an dafür vorbereiteten Hindernisblöcken, nicht an natürlichen Felsen. Nach dem Anlegen prüfen.
- Mixamo-Namen (Erfahrung): "Swimming", "Treading Water", "Sitting Idle", "Stand To Sit", "Sit To Stand", "Picking Up", "Climbing".
- Waten braucht keine eigene Animation: Geh-Animation, langsamer, plus Spritzer und Ton.

## 2. Was ein Agent automatisch kann und was ein Mensch tun muss

### Belegt

- MetaHuman ist per Editor-Python steuerbar (`MetaHumanCharacter\Content\Python\examples`): anlegen, Kleidung setzen und färben, Haare, Haut, Körper und Gesicht formen, Auto-Rig anfordern, Texturen laden, zusammenbauen (`build_meta_human`).
- Auto-Rig und Texturen sind Cloud-Dienste. Ohne Anmeldung meldet die Engine "User not logged in, please autorig before downloading".
- 5.9 bringt MCP-Toolsets u. a. für **Animation Blueprints** (`AnimBlueprintToolset`, Graph als Text lesen und schreiben, experimentell), Eingaben, Blueprints, MetaHuman.
- IK-Retargeting ist skriptbar (`AutoGenerateRetargetAssets`, `RunBatchRetarget`), Übertragen zwischen Projekten auch (`migrate_packages`).
- C++ geht: Visual Studio 2026 Community (MSVC 14.52) und Build Tools 2022 (MSVC 14.44.35230), Windows SDK 10.0.26100. Laut `Windows_SDK.json` bevorzugt 5.9 die Fassungen 14.50 und 14.44.

### Abgeleitet

| Schritt | Agent automatisch | Mensch muss |
|---|---|---|
| C++-Modul anlegen, bauen (Editor zu) | ja | nichts |
| Relief und Walddaten exportieren | ja | nichts |
| Mannequin-Figur, Kameras, Eingaben, Wasser | ja | nur ausprobieren |
| Plugins einschalten (MetaHumanCharacter, PoseSearch, MotionWarping, Chooser, AnimationWarping, BlendStack) | ja | nichts |
| GASP holen | Migration danach ja | in Launcher/Fab "In Bibliothek" und "Projekt anlegen" (5.9), Lizenz bestätigen. Vorher Ja zum Download (Quelle, Größe aus dem Dialog) |
| Fab-Kleidung, Free Animation Library | Einbau ja, Download nach Ja je Paket | Lizenz einmalig bestätigen |
| MetaHuman erstellen | ja (Python) | **Epic-Anmeldung** im Editor, mögliche Bedingungen bestätigen |
| Mixamo (nur falls nötig) | Import und Retargeting ja | **Adobe-ID anmelden**, je Download Ja |
| EULA-Frage "KI-Training zustimmen" | nie | ablehnen oder selbst entscheiden |

## 3. Fußanpassung auf verschobenem Nanite-Boden

### Belegt

- Die Verschiebung liegt nur in der sichtbaren Fläche. Rechnet das Bodenmaterial den Hub aus Weltposition, Höhenkarten und ganzzahligem Rauschen, ist er in C++ exakt nachrechenbar.
- `ALandscapeProxy::GetHeightAtLocation` liefert die Grundhöhe aus dem Kollisionshöhenfeld.
- Der Engine-Knoten **Foot Placement** tastet selbst per Kugel-Sweep ab. Findet er nichts, nimmt er den Boden der Bewegungskomponente. Eine eigene Höhenfunktion lässt sich nicht einhängen (`AnimNode_FootPlacement.cpp`, `FindPlantTraceImpact`).

### Abgeleitet: Vergleich

| Weg | Wirkung | Kosten | Haken |
|---|---|---|---|
| A. Feste Kollisionsnetze aus dem Relief | alles stimmt | kleiner Bereich (etwa 70 × 70 m) bei 10 cm rund 1,04 Mio. Dreiecke. Eine Welt von 9 × 13 km bei 25 cm rund 3,7 Mrd. | nur für kleine Flächen machbar, nach jedem Reliefbau neu |
| B. **Wandernder Kollisionsteppich** (empfohlen) | alles stimmt, überall: Kapsel, Foot Placement, GASP, lose Dinge | 40 x 40 m bei 12,5 cm = 204.800 Dreiecke, 80 MB Reliefdaten, je neue Kachel geschätzt wenige ms (nicht gemessen) | Landschaftskollision muss im Spiel für Figur und Abtaststrahlen aus |
| C. Nur Höhenabfrage, Figurnetz anheben | Figur sieht richtig aus | fast nichts | Kollision, Sweeps und lose Dinge bleiben bis 28 cm falsch |
| D. Nur Foot IK | gar keine | 2 Strahlen je Bild | tastet die unverschobene Fläche ab |

Warum B: Die Kapsel kann bei negativem Hub (bis -12 cm) nicht unter die Landschaftskollision. Also muss diese für die Figur ignoriert und durch eine Fläche in richtiger Höhe ersetzt werden. Geändert wird nur die Spielwelt (PIE), nie das Editor-Level: Bau- und Prüfskripte, die auf Sichtbarkeit messen, bleiben gültig.

Danach reicht normales Foot IK (zuerst `CR_Mannequin_FootIK` aus der Vorlage, später das von GASP). Das Becken darf höchstens rund 30 cm absinken.

Rückfall, falls die Antwortkanäle an Landschaftskomponenten nicht greifen: `Kapsel->IgnoreActorWhenMoving(LandschaftsProxy, true)` und eigener Abtastkanal in `DefaultEngine.ini`, den die Landschaft ignoriert.

**Baumstämme:** In 5.9 entsteht Kollision an `InstancedSkinnedMeshComponent` nur aus einem PhysicsAsset, Megaplants bringen keines mit. Ohne Kapseln läuft die Figur durch Stämme.

## 4. Bewegung, Wasser, Kameras, Eingaben

### Belegt

- Mover 2.0 ist in 5.9 als **experimentell** markiert ("APIs and data formats are subject to change"). Character Movement ist stabil.
- `PhysSwimming` braucht ein `PhysicsVolume` mit `bWaterVolume`, sonst fällt die Figur zurück in "Falling". Der Wechsel passiert, wenn die Kapsel-**Mitte** im Volumen liegt, also etwa ab Hüfttiefe.

### Abgeleitet

**Eigener Schwimm-Modus** (`MOVE_Custom`) statt Wasservolumen: Ein per Skript erzeugtes Volumen hat leicht keinen Brush, und so sind die Schwellen frei.

| Wassertiefe | Zustand | Tempo |
|---|---|---|
| unter 25 cm | normal, Spritzer | wie an Land |
| 25 bis 60 cm | Waten | höchstens 1,4 m/s |
| 60 bis 130 cm | tiefes Waten | höchstens 0,8 m/s |
| ab 130 cm (zurück unter 110 cm) | Schwimmen, Kapselmitte bei Z -35 | 0,9 bis 1,6 m/s |
| Kapselmitte unter -55 cm | Tauchen, leichter Auftrieb | 0,9 bis 1,6 m/s |

Kameras (Taste V): **Schulter** (Abstand 1,8 m, 55 cm rechts, Blickfeld 75°), **Weit** (4,5 m, 80°), **Augen** (0 m, 90°, Kopf ausgeblendet). Abstand mit dem Mausrad, Blickfeld mit Bild auf/ab, beides wird gespeichert.

| Taste | An Land | Im Wasser |
|---|---|---|
| WASD | gehen (1,5 m/s) | schwimmen, unter Wasser in Blickrichtung |
| Maus | umsehen | umsehen |
| Umschalt halten | rennen (5,2 m/s) | schneller |
| Feststelltaste | lockerer Lauf an/aus (3,2 m/s) | |
| Strg | hocken an/aus | abtauchen |
| Leertaste | springen, an Kante klettern (45 bis 150 cm) | auftauchen |
| E kurz / E halten | aufheben / hinsetzen, aufstehen | |

Animationsstufen: (1) Mannequin mit `ABP_Unarmed`, (2) GASP-Figur auf die C++-Klasse umhängen (`BlueprintEditorLibrary.reparent_blueprint`), deren eigene Eingabe- und Kameraknoten entfernen, (3) MetaHuman folgt dem unsichtbaren GASP-Skelett per "Retarget Pose From Mesh" (Erfahrung: so macht GASP den Figurentausch).

## 5. Reihenfolge mit Prüfpunkten

| Nr. | Schritt | Prüfpunkt |
|---|---|---|
| 1 | Git-Stand sichern, Daten exportieren, Modul anlegen, bauen | Bau grün, Editor startet |
| 2 | Spielmodus setzen (auch World Settings der Karte prüfen), nur Figur und Kameras | Mannequin läuft, V, Mausrad, Umschalt |
| 3 | Kollisionsteppich | `show Collision`: Fläche deckt sich mit dem sichtbaren Boden (Fels, Moos, steile Stelle, Übergänge zwischen Reliefkarten). Fällt die Figur durch: in `CreateGridMeshTriangles` `false` auf `true`, dann Antwortkanäle prüfen |
| 4 | Foot IK | Nahaufnahme in Hanglage: Sohlen liegen auf, Becken springt nicht |
| 5 | Stämme und Felsen | gegen Kiefer, Fichte, Birke, großen Felsen laufen |
| 6 | Waten, Schwimmen, Tauchen | Wechsel bei 1,3 m ohne Flackern, kein Hängen am Ufer |
| 7 | Plugins, GASP holen, übertragen, Figur umhängen | Motion Matching läuft, Bildrate in 4K vorher/nachher |
| 8 | Free Animation Library: Schwimmen, Sitzen, Aufheben, Klettern | Montagen mit Warp-Ziel `Kante`, Abschnitte `Hin`/`Auf` |
| 9 | MetaHuman (Anmeldung durch einen Menschen) und Kleidung | sieht im Sonnenlicht richtig aus, Haare kosten Bildrate: messen |
| 10 | Zubehör, Einstellmenü, Gesicht | Sichtprüfung |

## 6. Widersprüche und offene Punkte

- **Schwimmen:** eigener Modus (hier) gegen `PhysicsVolume` (`naturwelt-unterwasser-schwimmen-boot-fische.md`). Empfohlen ist der eigene Modus.
- **Verschiebungsrichtung am Hang:** Der Entwurf verschiebt entlang der Normalen. Nanite rechnet mit nicht normierter, skalierter Normale; bei ungleicher Landscape-Skalierung (z. B. 200/200/64) kippt die Richtung am Hang seitlich (siehe `unreal-boden-streu-und-wald.md`, 2.3). Beim Teppich dieselbe Rechnung verwenden.
- **Toolset:** 14.44 und 14.50 sind bevorzugt, 14.51 gesperrt, 14.52 keine bevorzugte Fassung (`Engine/Config/Windows/Windows_SDK.json`).
- Landscape-Grass-Teile lassen sich nicht aufheben. Im Nahbereich durch echte Objekte mit Tag ersetzen.
- Lose Dinge mit Physik: die Landschaft zusätzlich für den Kanal `PhysicsBody` ignorieren und nur innerhalb des Teppichs simulieren.
- Ob sich mehrere Kleidungsstücke gleichzeitig im Slot `Outfits` wählen lassen: am Objekt prüfen.
- Ob `SetCollisionResponseToChannel` an Höhenfeldkomponenten greift: Prüfpunkt 3 (Rückfall in Abschnitt 3).
- Lizenz: Die EULA-Seiten auf unrealengine.com waren nicht abrufbar, vor einem Verkauf selbst lesen.

## 7. Codebausteine (Entwürfe)

Modulname `Spielwelt` und Klassennamen sind Beispiele. Alle Höhen gehen von Wasserspiegel Z = 0 aus.

### 7.1 Modul und Bau

`Projekt\Source\Spielwelt.Target.cs` (Editor-Ziel `SpielweltEditorTarget` genauso mit `TargetType.Editor`):
```csharp
using UnrealBuildTool;
public class SpielweltTarget : TargetRules
{
    public SpielweltTarget(TargetInfo Target) : base(Target)
    {
        Type = TargetType.Game;
        DefaultBuildSettings = BuildSettingsVersion.V8;
        IncludeOrderVersion = EngineIncludeOrderVersion.Unreal5_9;
        ExtraModuleNames.Add("Spielwelt");
    }
}
```
`Source\Spielwelt\Spielwelt.Build.cs`:
```csharp
using UnrealBuildTool;
public class Spielwelt : ModuleRules
{
    public Spielwelt(ReadOnlyTargetRules Target) : base(Target)
    {
        PCHUsage = PCHUsageMode.UseExplicitOrSharedPCHs;
        PublicDependencyModuleNames.AddRange(new string[] { "Core", "CoreUObject", "Engine", "InputCore",
            "EnhancedInput", "Landscape", "ProceduralMeshComponent", "MotionWarping" });
        PublicIncludePaths.Add("Spielwelt");
    }
}
```
`Source\Spielwelt\Spielwelt.cpp`:
```cpp
#include "Modules/ModuleManager.h"
IMPLEMENT_PRIMARY_GAME_MODULE(FDefaultGameModuleImpl, Spielwelt, "Spielwelt");
```
In `Spielwelt.uproject` ergänzen: `"Modules":[{"Name":"Spielwelt","Type":"Runtime","LoadingPhase":"Default"}]` und die Plugins `ProceduralMeshComponent`, `MotionWarping`. In `DefaultEngine.ini`: `GlobalDefaultGameMode=/Script/Spielwelt.SeeSpielmodus`.

Bauen (Editor geschlossen):
```
"<ENGINE>\Build\BatchFiles\Build.bat" SpielweltEditor Win64 Development -Project="<PROJEKT>\Projekt\Spielwelt.uproject" -WaitMutex -CompilerVersion=14.44.35230
```

### 7.2 Höhenfunktion des Bodens in C++ (Wert-Rauschen und Höhenkarten wie im Material)

Beispiel mit einer Nahkarte (72 × 72 m) und zwei gekachelten Außenkarten (32 m, 16 Bit, −12 bis +28 cm).

```cpp
// BodenRelief.h
#pragma once
#include "CoreMinimal.h"
/** Dieselbe Rechnung wie der Displacement-Knoten im Bodenmaterial. Ändert sich dort etwas, hier mitziehen. */
struct FBodenRelief
{
    bool Lade(const FString& Ordner);
    float Hub(double X, double Y, float GrundZ, float Nz) const;   // cm entlang der Normalen
private:
    TArray<float> Insel; TArray<uint16> Wald, Fels; int32 NI = 0, NW = 0;
    float LeseInsel(float U, float V) const;
    float LeseKachel(const TArray<uint16>& T, float U, float V) const;
};

// BodenRelief.cpp
#include "BodenRelief.h"
#include "Misc/FileHelper.h"
namespace
{
    float Zelle(int32 Ix, int32 Iy)                       // h(i) aus dem Shader
    {
        uint32 X = uint32(Ix + 1000000) * 1664525u + 1013904223u, Y = uint32(Iy + 1000000) * 1664525u + 1013904223u;
        X += Y * 1664525u; Y += X * 1664525u; X ^= X >> 16; Y ^= Y >> 16;
        X += Y * 1664525u; Y += X * 1664525u; X ^= X >> 16; Y ^= Y >> 16;
        return float(X >> 8) / 16777216.f;
    }
    float Wert(float X, float Y)
    {
        const int32 I = FMath::FloorToInt(X), J = FMath::FloorToInt(Y);
        float A = X - I, B = Y - J; A = A * A * (3 - 2 * A); B = B * B * (3 - 2 * B);
        return FMath::Lerp(FMath::Lerp(Zelle(I, J), Zelle(I + 1, J), A), FMath::Lerp(Zelle(I, J + 1), Zelle(I + 1, J + 1), A), B);
    }
    float F3(float X, float Y)
    {
        float A = .5f, S = 0;
        for (int32 K = 0; K < 3; ++K) { S += A * Wert(X, Y); X = X * 2.03f + 17.1f; Y = Y * 2.03f + 17.1f; A *= .5f; }
        return S + .0625f;
    }
    float Glatt(float A, float B, float X) { const float T = FMath::Clamp((X - A) / (B - A), 0.f, 1.f); return T * T * (3 - 2 * T); }
}

bool FBodenRelief::Lade(const FString& Ordner)
{
    TArray<uint8> I, W, F;
    if (!FFileHelper::LoadFileToArray(I, *(Ordner / TEXT("relief_insel.bin"))) ||
        !FFileHelper::LoadFileToArray(W, *(Ordner / TEXT("relief_wald.bin"))) ||
        !FFileHelper::LoadFileToArray(F, *(Ordner / TEXT("relief_felswelt.bin")))) return false;
    Insel.SetNumUninitialized(I.Num() / 4); FMemory::Memcpy(Insel.GetData(), I.GetData(), I.Num());
    Wald.SetNumUninitialized(W.Num() / 2);  FMemory::Memcpy(Wald.GetData(), W.GetData(), W.Num());
    Fels.SetNumUninitialized(F.Num() / 2);  FMemory::Memcpy(Fels.GetData(), F.GetData(), F.Num());
    NI = FMath::RoundToInt(FMath::Sqrt(double(Insel.Num())));
    NW = FMath::RoundToInt(FMath::Sqrt(double(Wald.Num())));
    return true;
}

float FBodenRelief::LeseInsel(float U, float V) const
{
    const float X = U * NI - .5f, Y = V * NI - .5f;
    const int32 I = FMath::FloorToInt(X), J = FMath::FloorToInt(Y); const float A = X - I, B = Y - J;
    auto T = [this](int32 i, int32 j) { return Insel[FMath::Clamp(j, 0, NI - 1) * NI + FMath::Clamp(i, 0, NI - 1)]; };
    return FMath::Lerp(FMath::Lerp(T(I, J), T(I + 1, J), A), FMath::Lerp(T(I, J + 1), T(I + 1, J + 1), A), B);
}

float FBodenRelief::LeseKachel(const TArray<uint16>& Q, float U, float V) const
{
    const float X = U * NW - .5f, Y = V * NW - .5f;
    const int32 I = FMath::FloorToInt(X), J = FMath::FloorToInt(Y); const float A = X - I, B = Y - J;
    auto T = [&](int32 i, int32 j) { return float(Q[((j % NW + NW) % NW) * NW + ((i % NW + NW) % NW)]); };
    return FMath::Lerp(FMath::Lerp(T(I, J), T(I + 1, J), A), FMath::Lerp(T(I, J + 1), T(I + 1, J + 1), A), B) / 65535.f * 40.f - 12.f;
}

float FBodenRelief::Hub(double X, double Y, float Z, float Nz) const
{
    const float Px = float(X * .01), Py = float(Y * .01);
    const float Aussen = Glatt(33.f, 35.6f, FMath::Max(FMath::Abs(Px), FMath::Abs(Py)));
    float H = 0;
    if (Aussen < 1) H += LeseInsel(Px / 72 + .5f, Py / 72 + .5f) * (1 - Aussen);
    if (Aussen > 0)
    {
        const float A = F3(Px * .11f, Py * .11f), D = F3(Px * .9f + 7, Py * .9f + 7);
        const float Hz = Z + (A - .5f) * 70 + (D - .5f) * 55;
        float Fe = FMath::Max(1 - Glatt(52, 92, Hz), Glatt(.20f, .36f, 1 - Nz + (D - .5f) * .14f));
        Fe = FMath::Max(Fe, Glatt(.60f, .69f, F3(Px * .07f + 31, Py * .07f + 31)) * .9f);
        const float K = FMath::Lerp(LeseKachel(Wald, Px / 32, Py / 32), LeseKachel(Fels, Px / 32, Py / 32), Fe);
        H += K * Glatt(-70, -25, Z) * Aussen;
    }
    return H;
}
```

### 7.3 Kollisionsteppich und Baumstämme um die Figur

`wald.bin` = je Baum sechs float32: x, y, z in cm, Art, Größe, Drehung. `wald_rang.bin` = Anzeigerang je Baum.

```cpp
// Welt.h
#pragma once
#include "GameFramework/Actor.h"
#include "GameFramework/GameModeBase.h"
#include "BodenRelief.h"
#include "Welt.generated.h"
class UProceduralMeshComponent; class UCapsuleComponent; class ALandscapeProxy;

UCLASS()
class ABodenTeppich : public AActor
{
    GENERATED_BODY()
public:
    ABodenTeppich();
    virtual void BeginPlay() override;
    virtual void Tick(float Dt) override;
private:
    static constexpr double Kachel = 800.0;            // cm
    static constexpr int32 Teile = 64, Ring = 2;       // 12,5 cm; 5 x 5 Kacheln
    FBodenRelief Relief; bool bFertig = false; float Uhr = 0;
    UPROPERTY() TObjectPtr<ALandscapeProxy> Land;
    UPROPERTY() TMap<FIntPoint, TObjectPtr<UProceduralMeshComponent>> Kacheln;
    bool Baue(const FIntPoint& K);
    void LandschaftAusblenden();
};

UCLASS()
class ABaumStaemme : public AActor
{
    GENERATED_BODY()
public:
    ABaumStaemme();
    virtual void BeginPlay() override;
    virtual void Tick(float Dt) override;
private:
    TMap<FIntPoint, TArray<FVector4>> Gitter;          // x, y, z, Radius
    UPROPERTY() TArray<TObjectPtr<UCapsuleComponent>> Vorrat;
};

UCLASS()
class ASeeSpielmodus : public AGameModeBase
{
    GENERATED_BODY()
public:
    ASeeSpielmodus();
    virtual void StartPlay() override;
};

// Welt.cpp
#include "Welt.h"
#include "SeeFigur.h"
#include "ProceduralMeshComponent.h"
#include "KismetProceduralMeshLibrary.h"
#include "LandscapeProxy.h"
#include "LandscapeHeightfieldCollisionComponent.h"
#include "Components/CapsuleComponent.h"
#include "GameFramework/CharacterMovementComponent.h"
#include "Kismet/GameplayStatics.h"
#include "Misc/FileHelper.h"
#include "EngineUtils.h"

ABodenTeppich::ABodenTeppich()
{
    PrimaryActorTick.bCanEverTick = true;
    RootComponent = CreateDefaultSubobject<USceneComponent>(TEXT("Wurzel"));
}

void ABodenTeppich::BeginPlay()
{
    Super::BeginPlay();
    if (!Relief.Lade(FPaths::ProjectContentDir() / TEXT("Daten")))
    { UE_LOG(LogTemp, Error, TEXT("Reliefdaten fehlen")); SetActorTickEnabled(false); }
}

bool ABodenTeppich::Baue(const FIntPoint& K)
{
    constexpr int32 N = Teile + 1, R = 8, M = N + 2 * R;       // Rand: Normale über +-1 m
    const double S = Kachel / Teile; const FVector O(K.X * Kachel, K.Y * Kachel, 0);
    TArray<float> Z; Z.SetNumUninitialized(M * M);
    for (int32 i = 0; i < M; ++i) for (int32 j = 0; j < M; ++j)
    {
        const TOptional<float> H = Land->GetHeightAtLocation(O + FVector((i - R) * S, (j - R) * S, 0));
        if (!H.IsSet()) return false;                           // Landschaft noch nicht geladen
        Z[i * M + j] = H.GetValue();
    }
    TArray<FVector> P; P.Reserve(N * N);
    for (int32 i = R; i < R + N; ++i) for (int32 j = R; j < R + N; ++j)
    {
        const double X = (i - R) * S, Y = (j - R) * S;
        const FVector Nv = FVector(-(Z[(i + R) * M + j] - Z[(i - R) * M + j]) / (2 * R * S),
                                   -(Z[i * M + j + R] - Z[i * M + j - R]) / (2 * R * S), 1).GetSafeNormal();
        P.Add(FVector(X, Y, Z[i * M + j]) + Nv * Relief.Hub(O.X + X, O.Y + Y, Z[i * M + j], float(Nv.Z)));
    }
    TArray<int32> T; UKismetProceduralMeshLibrary::CreateGridMeshTriangles(N, N, false, T);
    UProceduralMeshComponent* C = NewObject<UProceduralMeshComponent>(this);
    C->bUseComplexAsSimpleCollision = true; C->bUseAsyncCooking = bFertig;
    C->SetupAttachment(RootComponent); C->RegisterComponent(); C->SetWorldLocation(O);
    C->SetCollisionProfileName(TEXT("BlockAll")); C->SetHiddenInGame(true); C->SetCanEverAffectNavigation(false);
    C->CreateMeshSection(0, P, T, {}, {}, {}, {}, true);
    Kacheln.Add(K, C);
    return true;
}

void ABodenTeppich::LandschaftAusblenden()                     // nur in der Spielwelt
{
    for (TActorIterator<ALandscapeProxy> It(GetWorld()); It; ++It)
    {
        TInlineComponentArray<UPrimitiveComponent*> Stuecke(*It);
        for (UPrimitiveComponent* C : Stuecke)
        {
            if (!C->IsA(ULandscapeHeightfieldCollisionComponent::StaticClass())) continue;
            for (ECollisionChannel Kanal : { ECC_Pawn, ECC_Visibility, ECC_Camera })
                if (C->GetCollisionResponseToChannel(Kanal) != ECR_Ignore) C->SetCollisionResponseToChannel(Kanal, ECR_Ignore);
        }
    }
}

void ABodenTeppich::Tick(float Dt)
{
    Super::Tick(Dt);
    ACharacter* F = Cast<ACharacter>(UGameplayStatics::GetPlayerPawn(this, 0));
    if (!F) return;
    if (!Land) { TActorIterator<ALandscapeProxy> It(GetWorld()); if (It) Land = *It; return; }
    const FIntPoint Mitte(FMath::FloorToInt(F->GetActorLocation().X / Kachel), FMath::FloorToInt(F->GetActorLocation().Y / Kachel));
    if (!bFertig)
    {
        F->GetCharacterMovement()->DisableMovement();
        bool bAlle = true;
        for (int32 X = -1; X <= 1; ++X) for (int32 Y = -1; Y <= 1; ++Y)
            bAlle &= Kacheln.Contains(Mitte + FIntPoint(X, Y)) || Baue(Mitte + FIntPoint(X, Y));
        if (!bAlle) return;
        LandschaftAusblenden(); bFertig = true;
        F->GetCharacterMovement()->SetMovementMode(MOVE_Falling);
        return;
    }
    if ((Uhr += Dt) > 1.f) { Uhr = 0; LandschaftAusblenden(); }          // nachgeladene Teile
    for (auto It = Kacheln.CreateIterator(); It; ++It)
        if (FMath::Max(FMath::Abs(It.Key().X - Mitte.X), FMath::Abs(It.Key().Y - Mitte.Y)) > Ring + 1)
        { It.Value()->DestroyComponent(); It.RemoveCurrent(); }
    for (int32 r = 0; r <= Ring; ++r)                                    // höchstens eine Kachel je Bild, nah zuerst
        for (int32 X = -r; X <= r; ++X) for (int32 Y = -r; Y <= r; ++Y)
            if (!Kacheln.Contains(Mitte + FIntPoint(X, Y)) && Baue(Mitte + FIntPoint(X, Y))) return;
}

ABaumStaemme::ABaumStaemme()
{
    PrimaryActorTick.bCanEverTick = true; PrimaryActorTick.TickInterval = .5f;
    RootComponent = CreateDefaultSubobject<USceneComponent>(TEXT("Wurzel"));
}

void ABaumStaemme::BeginPlay()
{
    Super::BeginPlay();
    TArray<uint8> A, B; const FString O = FPaths::ProjectContentDir() / TEXT("Daten");
    if (!FFileHelper::LoadFileToArray(A, *(O / TEXT("wald.bin"))) || !FFileHelper::LoadFileToArray(B, *(O / TEXT("wald_rang.bin")))) return;
    const float* D = reinterpret_cast<const float*>(A.GetData()); const float* Rang = reinterpret_cast<const float*>(B.GetData());
    static const float Radius[4] = { 20, 22, 12, 15 };                   // Kiefer, Fichte, Birke, tot; schätzen und ansehen
    for (int32 i = 0; i < A.Num() / 24; ++i, D += 6)
    {
        const int32 Art = int32(D[3]);
        if (Rang[i] >= 1.f || Art < 0 || Art > 3) continue;
        Gitter.FindOrAdd(FIntPoint(FMath::FloorToInt(D[0] / 1600), FMath::FloorToInt(D[1] / 1600))).Add(FVector4(D[0], D[1], D[2], Radius[Art] * D[4]));
    }
    for (int32 i = 0; i < 96; ++i)
    {
        UCapsuleComponent* C = NewObject<UCapsuleComponent>(this);
        C->SetupAttachment(RootComponent); C->RegisterComponent();
        C->SetCollisionProfileName(TEXT("BlockAll")); C->SetCanEverAffectNavigation(false);
        Vorrat.Add(C);
    }
}

void ABaumStaemme::Tick(float Dt)
{
    const APawn* F = UGameplayStatics::GetPlayerPawn(this, 0); if (!F) return;
    const FVector Ort = F->GetActorLocation();
    const FIntPoint M(FMath::FloorToInt(Ort.X / 1600), FMath::FloorToInt(Ort.Y / 1600));
    TArray<FVector4> Nah;
    for (int32 X = -1; X <= 1; ++X) for (int32 Y = -1; Y <= 1; ++Y)
        if (const TArray<FVector4>* L = Gitter.Find(M + FIntPoint(X, Y))) Nah.Append(*L);
    Nah.Sort([&](const FVector4& a, const FVector4& b) { return FVector2D(a.X - Ort.X, a.Y - Ort.Y).SizeSquared() < FVector2D(b.X - Ort.X, b.Y - Ort.Y).SizeSquared(); });
    for (int32 i = 0; i < Vorrat.Num() && i < Nah.Num(); ++i)
    {
        Vorrat[i]->SetCapsuleSize(Nah[i].W, 250);
        Vorrat[i]->SetWorldLocation(FVector(Nah[i].X, Nah[i].Y, Nah[i].Z + 200));
    }
}

ASeeSpielmodus::ASeeSpielmodus() { DefaultPawnClass = ASeeFigur::StaticClass(); }
void ASeeSpielmodus::StartPlay()
{
    GetWorld()->SpawnActor<ABodenTeppich>();
    GetWorld()->SpawnActor<ABaumStaemme>();
    Super::StartPlay();
}
```

### 7.4 Bewegung mit Waten, Schwimmen, Tauchen

```cpp
// SeeBewegung.h
#pragma once
#include "GameFramework/CharacterMovementComponent.h"
#include "SeeBewegung.generated.h"
UCLASS()
class USeeBewegung : public UCharacterMovementComponent
{
    GENERATED_BODY()
public:
    bool bRennt = false, bTrab = false;
    bool Schwimmt() const { return MovementMode == MOVE_Custom && CustomMovementMode == 1; }
    float GewaesserTiefe() const;
    virtual void UpdateCharacterStateBeforeMovement(float Dt) override;
    virtual float GetMaxSpeed() const override;
protected:
    virtual void PhysCustom(float Dt, int32 Iterations) override;
};

// SeeBewegung.cpp
#include "SeeBewegung.h"
#include "GameFramework/Character.h"
#include "Components/CapsuleComponent.h"

float USeeBewegung::GewaesserTiefe() const                  // Wasserspiegel Z = 0
{
    const FVector O = UpdatedComponent->GetComponentLocation();
    FHitResult H; FCollisionQueryParams P(NAME_None, false, CharacterOwner);
    return GetWorld()->LineTraceSingleByChannel(H, O + FVector(0, 0, 50), O - FVector(0, 0, 3000), ECC_Visibility, P)
        ? FMath::Max(0.f, float(-H.ImpactPoint.Z)) : 0.f;
}

void USeeBewegung::UpdateCharacterStateBeforeMovement(float Dt)
{
    Super::UpdateCharacterStateBeforeMovement(Dt);
    if (!CharacterOwner || !UpdatedComponent || MovementMode == MOVE_None || MovementMode == MOVE_Flying) return;
    const float Tiefe = GewaesserTiefe(), Z = UpdatedComponent->GetComponentLocation().Z;
    if (!Schwimmt() && Tiefe > 130 && (IsMovingOnGround() || (IsFalling() && Z < -20)))
    {
        if (IsCrouching()) UnCrouch();
        Velocity *= .5f; SetMovementMode(MOVE_Custom, 1);
    }
    else if (Schwimmt() && Tiefe < 110) SetMovementMode(MOVE_Walking);
}

float USeeBewegung::GetMaxSpeed() const
{
    if (Schwimmt()) return bRennt ? 160.f : 90.f;
    if (IsCrouching()) return MaxWalkSpeedCrouched;
    if (!IsMovingOnGround()) return Super::GetMaxSpeed();
    float V = bRennt ? 520.f : bTrab ? 320.f : 150.f;
    const float Nass = -(UpdatedComponent->GetComponentLocation().Z - CharacterOwner->GetCapsuleComponent()->GetScaledCapsuleHalfHeight());
    if (Nass > 60) V = FMath::Min(V, 80.f); else if (Nass > 25) V = FMath::Min(V, 140.f);
    return V;
}

void USeeBewegung::PhysCustom(float Dt, int32 Iterations)
{
    if (CustomMovementMode != 1 || Dt < MIN_TICK_TIME) return;
    const float Z = UpdatedComponent->GetComponentLocation().Z;
    FVector Ziel = Acceleration.GetSafeNormal() * GetMaxSpeed();
    if (Z > -55 && Acceleration.Z >= -1) Ziel.Z = (-35 - Z) * 3;     // an der Oberfläche halten
    else Ziel.Z += 12;                                                // leichter Auftrieb beim Tauchen
    if (Z > -35) Ziel.Z = FMath::Min(Ziel.Z, 0.0);
    Velocity = FMath::VInterpTo(Velocity, Ziel, Dt, 2.f);
    const FVector Weg = Velocity * Dt; FHitResult H;
    SafeMoveUpdatedComponent(Weg, UpdatedComponent->GetComponentQuat(), true, H);
    if (H.IsValidBlockingHit()) { HandleImpact(H, Dt, Weg); SlideAlongSurface(Weg, 1.f - H.Time, H.Normal, H, true); }
}
```

### 7.5 Figur mit Eingaben, drei Kameras, Sitzen, Aufheben, Klettern

```cpp
// SeeFigur.h
#pragma once
#include "GameFramework/Character.h"
#include "SeeFigur.generated.h"
class USpringArmComponent; class UCameraComponent; class UInputAction; class UInputMappingContext;
class UMotionWarpingComponent; struct FInputActionValue;

UCLASS(config=GameUserSettings)
class ASeeFigur : public ACharacter
{
    GENERATED_BODY()
public:
    ASeeFigur(const FObjectInitializer& OI);
    virtual void SetupPlayerInputComponent(UInputComponent* PIC) override;
    virtual void PawnClientRestart() override;
    virtual void BeginPlay() override;
    UPROPERTY(EditAnywhere) TObjectPtr<UAnimMontage> MontageKlettern;
    UPROPERTY(EditAnywhere) TObjectPtr<UAnimMontage> MontageAufheben;
    UPROPERTY(EditAnywhere) TObjectPtr<UAnimMontage> MontageSitzen;   // Abschnitte Hin, Schleife, Auf
private:
    UPROPERTY(VisibleAnywhere) TObjectPtr<USpringArmComponent> Arm;
    UPROPERTY(VisibleAnywhere) TObjectPtr<UCameraComponent> Kamera;
    UPROPERTY(VisibleAnywhere) TObjectPtr<UMotionWarpingComponent> Warping;
    UPROPERTY() TObjectPtr<UInputMappingContext> Belegung;
    UPROPERTY() TArray<TObjectPtr<UInputAction>> Aktionen;
    UPROPERTY(Config) int32 Ansicht = 0;
    UPROPERTY(Config) float Abstand[3];
    UPROPERTY(Config) float Blickfeld[3];
    bool bSitzt = false; double NutzenSeit = 0;
    class USeeBewegung* Bew() const;
    void BaueEingaben(); void SetzeKamera();
    void Gehen(const FInputActionValue& W); void Schauen(const FInputActionValue& W);
    void Zoom(const FInputActionValue& W);  void Blick(const FInputActionValue& W);
    void RennenAn(); void RennenAus(); void Trab(); void TiefStart(); void TiefHalten();
    void HochStart(); void HochHalten(); void HochEnde(); void NutzenStart(); void NutzenEnde();
    void NaechsteKamera(); void Sitzen(); void Aufheben(); bool Klettern();
};

// SeeFigur.cpp
#include "SeeFigur.h"
#include "SeeBewegung.h"
#include "Animation/AnimInstance.h"
#include "Animation/AnimMontage.h"
#include "Camera/CameraComponent.h"
#include "Components/CapsuleComponent.h"
#include "Components/SkeletalMeshComponent.h"
#include "Engine/OverlapResult.h"
#include "GameFramework/SpringArmComponent.h"
#include "EnhancedInputComponent.h"
#include "EnhancedInputSubsystems.h"
#include "InputMappingContext.h"
#include "InputModifiers.h"
#include "MotionWarpingComponent.h"
#include "TimerManager.h"
#include "UObject/ConstructorHelpers.h"

enum { A_Gehen, A_Schauen, A_Rennen, A_Trab, A_Tief, A_Hoch, A_Nutzen, A_Kamera, A_Zoom, A_Blick, A_Anzahl };

ASeeFigur::ASeeFigur(const FObjectInitializer& OI)
    : Super(OI.SetDefaultSubobjectClass<USeeBewegung>(ACharacter::CharacterMovementComponentName))
{
    GetCapsuleComponent()->InitCapsuleSize(32, 90);
    static ConstructorHelpers::FObjectFinder<USkeletalMesh> Netz(TEXT("/Game/Characters/Mannequins/Meshes/SKM_Manny_Simple.SKM_Manny_Simple"));
    static ConstructorHelpers::FClassFinder<UAnimInstance> Anim(TEXT("/Game/Characters/Mannequins/Anims/Unarmed/ABP_Unarmed"));
    GetMesh()->SetSkeletalMeshAsset(Netz.Object); GetMesh()->SetAnimInstanceClass(Anim.Class);
    GetMesh()->SetRelativeLocationAndRotation(FVector(0, 0, -90), FRotator(0, -90, 0));
    UCharacterMovementComponent* M = GetCharacterMovement();
    M->MaxWalkSpeed = 520; M->MaxAcceleration = 800; M->BrakingDecelerationWalking = 1200;
    M->RotationRate = FRotator(0, 360, 0); M->JumpZVelocity = 350; M->AirControl = .2f;
    M->MaxStepHeight = 45; M->SetWalkableFloorAngle(50); M->PerchRadiusThreshold = 15;
    M->NavAgentProps.bCanCrouch = true; M->SetCrouchedHalfHeight(60); M->bCanWalkOffLedgesWhenCrouching = true;
    Arm = CreateDefaultSubobject<USpringArmComponent>(TEXT("Arm"));
    Arm->SetupAttachment(RootComponent); Arm->bUsePawnControlRotation = true;
    Arm->bEnableCameraLag = true; Arm->CameraLagSpeed = 12; Arm->ProbeSize = 10;
    Kamera = CreateDefaultSubobject<UCameraComponent>(TEXT("Kamera"));
    Kamera->SetupAttachment(Arm, USpringArmComponent::SocketName);
    Warping = CreateDefaultSubobject<UMotionWarpingComponent>(TEXT("Warping"));
    Abstand[0] = 180; Abstand[1] = 450; Abstand[2] = 0;
    Blickfeld[0] = 75; Blickfeld[1] = 80; Blickfeld[2] = 90;
}

USeeBewegung* ASeeFigur::Bew() const { return CastChecked<USeeBewegung>(GetCharacterMovement()); }
void ASeeFigur::BeginPlay() { Super::BeginPlay(); SetzeKamera(); }

void ASeeFigur::SetzeKamera()
{
    const bool bAugen = Ansicht == 2;
    Arm->SetRelativeLocation(bAugen ? FVector(14, 0, 70) : FVector(0, 0, 55));
    Arm->TargetArmLength = Abstand[Ansicht];
    Arm->SocketOffset = Ansicht == 0 ? FVector(0, 55, 10) : Ansicht == 1 ? FVector(0, 0, 60) : FVector::ZeroVector;
    Arm->bDoCollisionTest = !bAugen; Arm->bEnableCameraLag = !bAugen;
    Kamera->SetFieldOfView(Blickfeld[Ansicht]);
    if (bAugen) GetMesh()->HideBoneByName(TEXT("head"), PBO_None); else GetMesh()->UnHideBoneByName(TEXT("head"));
    bUseControllerRotationYaw = bAugen; GetCharacterMovement()->bOrientRotationToMovement = !bAugen;
    // Beim MetaHuman zusätzlich Gesicht und Haare (Komponenten-Tag "Kopf") auf SetOwnerNoSee(bAugen).
}

void ASeeFigur::BaueEingaben()                        // alles in Code, keine Eingabe-Assets nötig
{
    if (Belegung) return;
    Belegung = NewObject<UInputMappingContext>(this);
    for (int32 i = 0; i < A_Anzahl; ++i)
    {
        UInputAction* A = NewObject<UInputAction>(this);
        A->ValueType = (i == A_Gehen || i == A_Schauen) ? EInputActionValueType::Axis2D
                     : (i == A_Zoom || i == A_Blick) ? EInputActionValueType::Axis1D : EInputActionValueType::Boolean;
        Aktionen.Add(A);
    }
    auto Taste = [this](int32 A, FKey K, bool bNachY = false, bool bMinus = false)
    {
        FEnhancedActionKeyMapping& Z = Belegung->MapKey(Aktionen[A], K);
        if (bNachY) Z.Modifiers.Add(NewObject<UInputModifierSwizzleAxis>(Belegung));
        if (bMinus) Z.Modifiers.Add(NewObject<UInputModifierNegate>(Belegung));
    };
    Taste(A_Gehen, EKeys::W, true); Taste(A_Gehen, EKeys::S, true, true);
    Taste(A_Gehen, EKeys::D);       Taste(A_Gehen, EKeys::A, false, true);
    {
        FEnhancedActionKeyMapping& Z = Belegung->MapKey(Aktionen[A_Schauen], EKeys::Mouse2D);
        UInputModifierNegate* N = NewObject<UInputModifierNegate>(Belegung); N->bX = false; N->bZ = false; Z.Modifiers.Add(N);
    }
    Taste(A_Rennen, EKeys::LeftShift); Taste(A_Trab, EKeys::CapsLock); Taste(A_Tief, EKeys::LeftControl);
    Taste(A_Hoch, EKeys::SpaceBar);    Taste(A_Nutzen, EKeys::E);      Taste(A_Kamera, EKeys::V);
    Taste(A_Zoom, EKeys::MouseWheelAxis); Taste(A_Blick, EKeys::PageUp); Taste(A_Blick, EKeys::PageDown, false, true);
}

void ASeeFigur::SetupPlayerInputComponent(UInputComponent* PIC)
{
    BaueEingaben();
    UEnhancedInputComponent* E = CastChecked<UEnhancedInputComponent>(PIC);
    using T = ETriggerEvent;
    E->BindAction(Aktionen[A_Gehen], T::Triggered, this, &ASeeFigur::Gehen);
    E->BindAction(Aktionen[A_Schauen], T::Triggered, this, &ASeeFigur::Schauen);
    E->BindAction(Aktionen[A_Rennen], T::Started, this, &ASeeFigur::RennenAn);
    E->BindAction(Aktionen[A_Rennen], T::Completed, this, &ASeeFigur::RennenAus);
    E->BindAction(Aktionen[A_Trab], T::Started, this, &ASeeFigur::Trab);
    E->BindAction(Aktionen[A_Tief], T::Started, this, &ASeeFigur::TiefStart);
    E->BindAction(Aktionen[A_Tief], T::Triggered, this, &ASeeFigur::TiefHalten);
    E->BindAction(Aktionen[A_Hoch], T::Started, this, &ASeeFigur::HochStart);
    E->BindAction(Aktionen[A_Hoch], T::Triggered, this, &ASeeFigur::HochHalten);
    E->BindAction(Aktionen[A_Hoch], T::Completed, this, &ASeeFigur::HochEnde);
    E->BindAction(Aktionen[A_Nutzen], T::Started, this, &ASeeFigur::NutzenStart);
    E->BindAction(Aktionen[A_Nutzen], T::Completed, this, &ASeeFigur::NutzenEnde);
    E->BindAction(Aktionen[A_Kamera], T::Started, this, &ASeeFigur::NaechsteKamera);
    E->BindAction(Aktionen[A_Zoom], T::Triggered, this, &ASeeFigur::Zoom);
    E->BindAction(Aktionen[A_Blick], T::Triggered, this, &ASeeFigur::Blick);
}

void ASeeFigur::PawnClientRestart()
{
    Super::PawnClientRestart(); BaueEingaben();
    if (APlayerController* PC = Cast<APlayerController>(Controller))
        if (auto* S = ULocalPlayer::GetSubsystem<UEnhancedInputLocalPlayerSubsystem>(PC->GetLocalPlayer()))
            S->AddMappingContext(Belegung, 0);
}

void ASeeFigur::Gehen(const FInputActionValue& W)
{
    if (bSitzt) return;
    const FVector2D V = W.Get<FVector2D>(); FRotator R = GetControlRotation(); R.Roll = 0;
    if (!(Bew()->Schwimmt() && Kamera->GetComponentLocation().Z < 0)) R.Pitch = 0;
    AddMovementInput(FRotationMatrix(R).GetUnitAxis(EAxis::X), V.Y);
    AddMovementInput(FRotationMatrix(R).GetUnitAxis(EAxis::Y), V.X);
}
void ASeeFigur::Schauen(const FInputActionValue& W) { const FVector2D V = W.Get<FVector2D>(); AddControllerYawInput(V.X); AddControllerPitchInput(V.Y); }
void ASeeFigur::Zoom(const FInputActionValue& W)
{ if (Ansicht == 2) return; Abstand[Ansicht] = FMath::Clamp(Abstand[Ansicht] - W.Get<float>() * 30, 100.f, 800.f); SetzeKamera(); SaveConfig(); }
void ASeeFigur::Blick(const FInputActionValue& W)
{ Blickfeld[Ansicht] = FMath::Clamp(Blickfeld[Ansicht] + W.Get<float>() * .5f, 50.f, 110.f); SetzeKamera(); SaveConfig(); }
void ASeeFigur::RennenAn()  { Bew()->bRennt = true; }
void ASeeFigur::RennenAus() { Bew()->bRennt = false; }
void ASeeFigur::Trab()      { Bew()->bTrab = !Bew()->bTrab; }
void ASeeFigur::TiefStart() { if (!Bew()->Schwimmt()) { if (bIsCrouched) UnCrouch(); else Crouch(); } }
void ASeeFigur::TiefHalten() { if (Bew()->Schwimmt()) AddMovementInput(FVector::UpVector, -1); }
void ASeeFigur::HochStart() { if (!Bew()->Schwimmt() && !bSitzt && !Klettern()) Jump(); }
void ASeeFigur::HochHalten() { if (Bew()->Schwimmt()) AddMovementInput(FVector::UpVector, 1); }
void ASeeFigur::HochEnde()  { StopJumping(); }
void ASeeFigur::NaechsteKamera() { Ansicht = (Ansicht + 1) % 3; SetzeKamera(); SaveConfig(); }
void ASeeFigur::NutzenStart() { NutzenSeit = GetWorld()->GetTimeSeconds(); }
void ASeeFigur::NutzenEnde() { if (GetWorld()->GetTimeSeconds() - NutzenSeit > .5) Sitzen(); else Aufheben(); }

void ASeeFigur::Sitzen()
{
    if (!MontageSitzen || (!GetCharacterMovement()->IsMovingOnGround() && !bSitzt)) return;
    bSitzt = !bSitzt;
    if (bSitzt) { GetCharacterMovement()->DisableMovement(); PlayAnimMontage(MontageSitzen, 1, TEXT("Hin")); }
    else
    {
        GetMesh()->GetAnimInstance()->Montage_JumpToSection(TEXT("Auf"), MontageSitzen);
        FTimerHandle T; GetWorldTimerManager().SetTimer(T, [this] { GetCharacterMovement()->SetMovementMode(MOVE_Walking); }, 1.5f, false);
    }
}

void ASeeFigur::Aufheben()
{
    if (bSitzt) return;
    TArray<FOverlapResult> L; FCollisionQueryParams P(NAME_None, false, this);
    const FVector O = GetActorLocation() + GetActorForwardVector() * 70 - FVector(0, 0, 70);
    GetWorld()->OverlapMultiByObjectType(L, O, FQuat::Identity, FCollisionObjectQueryParams::AllObjects, FCollisionShape::MakeSphere(60), P);
    for (const FOverlapResult& R : L)
        if (AActor* A = R.GetActor(); A && A->ActorHasTag(TEXT("Aufhebbar")))
        {
            if (MontageAufheben) PlayAnimMontage(MontageAufheben);
            A->SetActorEnableCollision(false); A->SetLifeSpan(.6f);      // später ins Inventar
            return;
        }
}

bool ASeeFigur::Klettern()
{
    if (!MontageKlettern || !GetCharacterMovement()->IsMovingOnGround()) return false;
    const float R = GetCapsuleComponent()->GetScaledCapsuleRadius(), H = GetCapsuleComponent()->GetScaledCapsuleHalfHeight();
    const FVector Fuss = GetActorLocation() - FVector(0, 0, H), Vor = GetActorForwardVector(), Brust = Fuss + FVector(0, 0, 60);
    FCollisionQueryParams P(NAME_None, false, this); FHitResult Wand, Oben;
    if (!GetWorld()->SweepSingleByChannel(Wand, Brust, Brust + Vor * 90, FQuat::Identity, ECC_Visibility, FCollisionShape::MakeSphere(15), P)) return false;
    const FVector Start = FVector(Wand.ImpactPoint.X, Wand.ImpactPoint.Y, Fuss.Z + 220) + Vor * 25;
    if (!GetWorld()->LineTraceSingleByChannel(Oben, Start, Start - FVector(0, 0, 260), ECC_Visibility, P)) return false;
    const float Hoehe = Oben.ImpactPoint.Z - Fuss.Z;
    if (Hoehe < 45 || Hoehe > 150 || Oben.ImpactNormal.Z < .7f) return false;
    if (GetWorld()->OverlapBlockingTestByChannel(Oben.ImpactPoint + FVector(0, 0, H + 3), FQuat::Identity, ECC_Pawn, FCollisionShape::MakeCapsule(R, H), P)) return false;
    Warping->AddOrUpdateWarpTargetFromLocationAndRotation(TEXT("Kante"), Oben.ImpactPoint, FRotator(0, (-Wand.ImpactNormal).Rotation().Yaw, 0));
    GetCharacterMovement()->SetMovementMode(MOVE_Flying);
    PlayAnimMontage(MontageKlettern);
    FOnMontageEnded Ende; Ende.BindLambda([this](UAnimMontage*, bool) { GetCharacterMovement()->SetMovementMode(MOVE_Walking); });
    GetMesh()->GetAnimInstance()->Montage_SetEndDelegate(Ende, MontageKlettern);
    return true;
}
```

### 7.6 MetaHuman per Editor-Python bauen (nach Anmeldung)

```python
import unreal
al = unreal.EditorAssetLibrary
ZIEL = '/Game/Figur/MHC_Figur'
KLEIDER = []   # Pfade der WI_*-Assets aus den geladenen Fab-Paketen eintragen
if not al.does_asset_exist(ZIEL):
    al.duplicate_asset('/MetaHumanCharacter/Optional/Presets/Bruce', ZIEL)   # Vorlage nach Ansehen wählen
c = unreal.load_asset(ZIEL)
sub = unreal.get_editor_subsystem(unreal.MetaHumanCharacterEditorSubsystem)
if not sub.try_add_object_to_edit(c): raise RuntimeError('Figur ist schon geöffnet')
try:
    for p in KLEIDER:
        k = c.internal_collection.try_add_item_from_wardrobe_item('Outfits', unreal.load_asset(p))
        c.internal_collection.default_instance.try_add_slot_selection(
            unreal.MetaHumanPipelineSlotSelection(slot_name='Outfits', selected_item=k))
    sub.assemble_for_preview(character=c)   # Farben: get_instance_parameters(...).set_color, siehe example_add_clothing.py
    r = unreal.MetaHumanCharacterAutoRiggingRequestParams()
    r.blocking, r.report_progress, r.rig_type = True, False, unreal.MetaHumanRigType.JOINTS_AND_BLENDSHAPES
    sub.request_auto_rigging(c, r)
    t = unreal.MetaHumanCharacterTextureRequestParams(); t.blocking, t.report_progress = True, False
    sub.request_texture_sources(c, t)
    b = unreal.MetaHumanCharacterEditorBuildParameters()
    b.pipeline_type = unreal.MetaHumanDefaultPipelineType.OPTIMIZED
    b.pipeline_quality = unreal.MetaHumanQualityLevel.HIGH
    b.absolute_build_path, b.common_folder_path = '/Game/MetaHumans', '/Game/MetaHumans/Common'
    sub.build_meta_human(character=c, params=b)
finally:
    if sub.is_object_added_for_editing(c): sub.remove_object_to_edit(c)
al.save_asset(ZIEL)
```

### 7.7 Inhalte aus GASP übertragen (im GASP-Projekt ausführen)

```python
import unreal
reg = unreal.AssetRegistryHelpers.get_asset_registry()
pakete = [str(a.package_name) for a in reg.get_assets_by_path('/Game', recursive=True)
          if not str(a.package_name).startswith(('/Game/Levels', '/Game/__External'))]   # Ordner nach Ansehen eingrenzen
o = unreal.MigrationOptions()
o.set_editor_property('prompt', False)
o.set_editor_property('asset_conflict', unreal.AssetMigrationConflict.SKIP)
unreal.AssetToolsHelpers.get_asset_tools().migrate_packages(pakete, '<PROJEKT>/Projekt/Content', o)
```
Danach Plugins, Gameplay-Tags und Kollisionskanäle aus den `.ini` von GASP nachtragen.

### 7.8 Fremde Animationen umsetzen (IK-Retargeting per Python)

```python
import unreal
at = unreal.AssetToolsHelpers.get_asset_tools()
quelle = unreal.load_asset('/Game/Figur/Mixamo/Quelle/SKM_Mixamo')          # vorher per AssetImportTask importiert
ziel = unreal.load_asset('/Game/Characters/Mannequins/Meshes/SKM_Manny_Simple')
neu = lambda n, k, f: at.create_asset(n, '/Game/Figur/Retarget', k, f)
rq = neu('IK_Quelle', unreal.IKRigDefinition, unreal.IKRigDefinitionFactory())
rz = neu('IK_Ziel', unreal.IKRigDefinition, unreal.IKRigDefinitionFactory())
rt = neu('RTG_Quelle_Manny', unreal.IKRetargeter, unreal.IKRetargetFactory())
unreal.IKRetargetBatchOperation.auto_generate_retarget_assets(quelle, ziel, rq, rz, rt)
reg = unreal.AssetRegistryHelpers.get_asset_registry()
e = unreal.IKRetargetBatchOperationInputs()
e.assets_to_retarget = [a for a in reg.get_assets_by_path('/Game/Figur/Mixamo/Quelle', True) if str(a.asset_class_path.asset_name) == 'AnimSequence']
e.source_mesh, e.target_mesh, e.ik_retarget_asset, e.target_path = quelle, ziel, rt, '/Game/Figur/Anim'
unreal.IKRetargetBatchOperation.run_batch_retarget(e)
```

## 8. Nachtrag 28.12.2026 20:53: KI-Rechte, 5.9, Kleidung, Ich-Ansicht, Nebenfiguren, Spitzenspiele

**Belegt** = offizielle Seite oder Fab Agent API · **Sekundär** = Forum, Presse oder nur Suchauszug · **Abgeleitet** = nicht gemessen.

### 8.1 KI-Rechte und Lizenzen (berichtigt Abschnitt 1)

- Sekundär: UE-EULA Änderung 22 (30.10.2026) streicht in 6(e) die Verbote, UE-Inhalte sowie MetaHuman-Figuren und Kurven zum KI-Training zu nutzen. Bestandsnutzer müssen selbst zustimmen. Änderung 23 (10.12.2026) ordnet den Vertrag sprachlich neu. https://www.unrealengine.com/en-US/eula-change-log/unreal
- **Fab-NoAI bleibt.** Belegt (Fab-API, 28.12.2026): NoAI haben Game Animation Sample, alle geprüften Epic-MetaHuman-Kleidungsstücke, Survivor Outfit, die geprüften Fab-Frisuren und die Free Animation Library.
- Sekundär (Antwort im Epic-Forum, 13.10.2026): Maßgeblich ist der EULA-Wortlaut „als Trainingseingabe“. Werkzeuge, die nur auf den Originalinhalten arbeiten oder Schlagworte erzeugen, fallen meist nicht darunter, sofern der Anbieter nicht damit trainiert. Ob ein Programmier-Assistent NoAI-Dateien lesen darf, ist **unbeantwortet**. https://forums.unrealengine.com/t/noai-content-inputs-or-training-inputs/2838630
- Praxis (abgeleitet, keine Rechtsberatung): Modellverbesserung im KI-Konto ausschalten (Claude: https://privacy.claude.com/en/articles/12109829-how-do-i-change-my-model-improvement-privacy-settings), Assets nur platzieren und einstellen, nie in Generatoren geben, den Menschen entscheiden lassen.
- Belegt: „Survivor Outfit for MetaHuman“ zeigt in der API jetzt Persönlich und Professionell zu 0 € (der Strich aus Abschnitt 1 ist überholt).

### 8.2 Stand 5.9 bei Bewegung und Verformung

- Belegt: **UAF** experimentell (Motion Matching, Chooser, Montagen werden darauf neu gebaut); Motion Warping kann Sockel als Warp-Punkt nehmen; Mass Animation und Mass Characters experimentell. https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes
- Belegt: GASP-Doku 5.9 nennt Motion Matching, Traversal, Chooser, Orientation Warping, Steering, Offset Root Bone (experimentell), Leg-IK, MetaHuman-Körperwechsel. Figur tauschen: IK Rig, Retargeter (Quelle `UEFN_Mannequin`), Eintrag in `ABP_GenericRetarget` → `IKRetargeter_Map`, Kind von `CBP_Sandbox_Character`.
- Sekundär: GASP 5.8 brachte Physics Control Component und Asset samt Ragdoll-Level.
- Belegt: MetaHuman-Körperkorrektive ab Werk nur auf LOD 0; Halskorrektive kosten viel bei wenig sichtbarem Gewinn. https://dev.epicgames.com/documentation/metahuman/the-metahuman-component-for-unreal-engine
- Belegt: MetaHuman 5.9 entfernt den +2-cm-Versatz im Basisskelett; 5.9-Figuren laufen nur ab 5.9, nach dem Umstieg neu zusammenbauen. https://dev.epicgames.com/documentation/metahuman/metahuman-5-9-upgrade-scenarios-in-unreal-engine
- Belegt: Haare nah als Strähnen, sonst Karten; `r.HairStrands.UseCardsInsteadOfStrands 1` oder „Minimum LOD“ erzwingt Karten.
- Sekundär: Contextual Animation liegt im Experimental-Ordner; Control Rig Physics ebenso.
- Abgeleitet: ML Deformer braucht Trainingsdaten aus einer Muskelsimulation; für Einzelentwickler selten lohnend.

### 8.3 Kostenlose Ergänzungen (Fab-API, 28.12.2026)

| Paket | Größe | Lizenz | NoAI |
|---|---|---|---|
| Free Cycle Animation (voxel vision): Start, Anfahren, Treten, Anhalten, Sturz. https://www.fab.com/listings/bedc6c58-5de5-4673-9d61-f9e933781d16 | 12 MB | nur Persönlich 0 € | nein |
| Cycling Jersey (SEV), OBJ. https://www.fab.com/listings/d68fb36f-3337-4fc4-b489-6c85ab6d93fc | 13 MB | CC BY | nein |
| Epic: Techwear 421 MB, Boots 471, Hoodie 302, Shorts 278, Cargo 262, Sweater 336, T-Shirts 1.702 | | Fab Standard, 0 € | ja |
| Nomad Wave Undercut (Männerfrisur, 5.7 bis 5.9). https://www.fab.com/listings/0d3d4066-49b8-4c7c-a416-a0b5c12ba7d0 | 178 MB | Fab Standard, 0 € | ja |

Kein freier Mountainbike-Helm und keine Radhandschuhe mit klarer Lizenz gefunden (selbst modellieren).

### 8.4 Ich-Ansicht mit First Person Rendering

Belegt (https://dev.epicgames.com/documentation/unreal-engine/first-person-rendering):
- Eigenes Netz `First Person`, volle Figur `World Space Representation` (Owner No See wird selbst gesetzt); Kamera-Schalter für First-Person-Blickfeld und -Skalierung.
- First-Person-Netze werfen keine Schatten und erscheinen nicht in Raytracing-Spiegelungen. Selbstschatten: `r.FirstPerson.SelfShadow 1` (Screen-Space).
- Nötig: kein Forward/Mobil, „Allow Static Lighting“ aus, Virtual Shadow Maps oder Raytracing-Schatten. **Grooms werden nicht unterstützt.**

Abgeleitet: Beim MetaHuman ist Kopf samt Hals das Gesichtsnetz. Ausblenden hinterlässt ein Loch im Körper, deshalb den Halsausschnitt der Ich-Fassung schließen; Kamera 10 bis 15 cm vor die Halsachse (beim Blick nach unten bis 8 cm mehr), an der Kapsel mit geglätteter Kopfhöhe statt starr am Kopfknochen.

### 8.5 Viele Nebenfiguren

- Belegt: Animation Budget Allocator (`a.Budget.BudgetMs`, Vorgabe 1,0 ms; `SkeletalMeshComponentBudgeted`). https://dev.epicgames.com/documentation/unreal-engine/animation-budget-allocator-in-unreal-engine
- Belegt: MetaHuman Crowds (experimentell, Mass; Grooms werden Kartennetze, fern `InstancedSkinnedMeshComponent` ohne Post-Process-AnimBP). https://dev.epicgames.com/documentation/metahuman/metahuman-crowds-in-unreal-engine
- Abgeleitet: unter rund 100 Menschen reichen eigene Stufen, Budget Allocator und Animation Sharing. Abwechslung über Chooser-Datenbanken je Gang-Stil, Tempo 0,92 bis 1,08, Stride Warping, Haltungs-Zusatzebene, versetzte Phase, Custom Primitive Data für Farben.

### 8.6 Was Spitzenspiele nachweislich tun

- Belegt: Motion Matching in For Honor (GDC 2016, https://www.gdcvault.com/play/1022985/Motion-Matching-and-The-Road) und The Last of Us Part II (GDC 2021, https://gdcvault.com/play/1027118/Motion-Matching-in-The-Last).
- Belegt: Take-Two-Patent US 11,620,781 (erteilt 04.04.2023): datengetriebene Bewegungsbausteine, Archetypen mit Rückfall, „Blackboard“ (Wetter, Wasser) wählt den Stil. https://patents.google.com/patent/US11620781B1/en
- Nicht belegt: dass GTA 6 (erschienen 19.11.2026, laut Presse 30 Bilder/s auf Konsolen) dieses Patent, Motion Matching oder Euphoria nutzt.

## Quellen

- https://www.metahuman.com/license (Preis, Grenze 1 Mio. USD, jede Engine, KI-Verbot)
- https://www.fab.com/listings/880e319a-a59e-4ed2-b268-b32dac7fa016 (GASP: 5.4 bis 5.9, 10.12.2026, Standard License)
- https://www.fab.com/listings/481ef75b-892b-424f-a213-f1cc058c9c19 (Free Animation Library)
- https://www.fab.com/listings/586d2fd4-9ae9-4d91-9e61-2a362008d052 (MetaHuman Cargo Pants), https://www.fab.com/listings/9e04c752-1979-4723-b78f-6d24afc532bc (Techwear Outfit)
- https://www.fab.com/listings/230a9d3e-f502-4ad2-924d-ee7995693710 (Survivor Outfit, Lizenzfeld leer)
- https://helpx.adobe.com/creative-cloud/faq/mixamo-faq.html (lizenzfrei, Videospiele, Adobe-ID)
- https://community.adobe.com/questions-696/mixamo-faq-licensing-royalties-ownership-eula-and-tos-589400 (keine Rohdateien weitergeben, kein KI-Training; Community-Beitrag, nicht die Vertragsfassung)
- https://dev.epicgames.com/documentation/unreal-engine/game-animation-sample-project-in-unreal-engine
