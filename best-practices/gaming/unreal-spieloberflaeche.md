# Spieloberfläche und Bedienung in Unreal Engine 5.9

**Stand:** 25.12.2026 20:40 · **Anker:** Unreal Engine 5.9.0 · Webrecherche plus Quelltext der Engine, Zahlen mit „Setzung“ sind eigene Vorschläge. Beispielprojekt: ruhige Naturwelt für einen Spieler, Maus/Tastatur und Gamepad, reines C++. Kürzel: [Code] = eigener oder Engine-Quelltext, [Netz n] = Quelle n am Ende, [Rechnung] = selbst gerechnet.

Kurzfassung: `unreal-spieloberflaeche-kurzcheck.md`

## 1. TECHNIK

### Befund

| Baustein | Stand 5.9 | Vollständig in C++ ohne Blueprint-Handarbeit? | Quelle |
|---|---|---|---|
| **Slate** | Grundlage von allem, im Projekt bereits benutzt. | Ja, vollständig. Fokus, Gamepad-Bild, Symbole muss man selbst bauen. | [Code] |
| **UMG** | Steht über Slate; Gestalten und Animieren im Designer. | Widgetbaum in C++ möglich, die Stärke (Designer, Animationen) geht dann verloren. | [Setzung] |
| **CommonUI** | 5.9 führt „Common UI and Input Routing“ als **Beta**: aktivierbare Widgets schalten jetzt Enhanced-Input-Modi mit [Netz 7]. | Nur mit Zusatzschritten: eigene GameViewportClient-Klasse, Datentabelle für Aktionen, `CommonUIInputData` und Controller-Daten als Blueprint laut Anleitung [Netz 9]. | [Netz 7, 9] |
| **MVVM / UMG Viewmodel** | Plugin ist **Beta** (`IsBetaVersion: true`), Doku warnt vor dem Ausliefern [Netz 10]. 5.9: Viewmodels werden an Kind-Widgets vererbt, ein gemeinsamer Kontext ist möglich (experimentell) [Netz 7]. 5.8: neuer Resolver „Context“ [Netz 11]. | ViewModel-Klassen ja (FieldNotify), die Bindungen werden im Widget-Designer angelegt [Netz 10]. | [Code], [Netz 7, 10, 11] |
| **Enhanced Input** | Umbelegen über `UEnhancedInputUserSettings` (`MapPlayerKey`, `SaveSettings`, `RegisterInputMappingContext`). | Ja. Braucht `bEnableUserSettings=True` unter `[/Script/EnhancedInput.EnhancedInputDeveloperSettings]` in DefaultInput.ini und je Aktion `UPlayerMappableKeySettings` mit eindeutigem `Name`. Das Feld an `UInputAction` ist geschützt, also eigene Unterklasse `USeeAktion`. | [Code] |
| **Eingabesymbole je Gerät** | CommonInput liefert das über Controller-Daten; ohne CommonUI: eigenes Erkennen. | Ja: `IInputProcessor` (Slate) prüft `FKey::IsGamepadKey()`, oder `UInputDeviceSubsystem::OnInputHardwareDeviceChangedNative`. Tastenkappen als abgerundete Kästen mit Text zeichnen (keine Grafiken nötig). Bilder, falls gewünscht: Kenney „Input Prompts“, CC0 [Netz 30]. | [Code], [Netz 30] |
| **Eingabemodus, Fokus** | `FInputModeUIOnly` setzt `IgnoreInput`, gibt die Maus frei und ignoriert das Spiel; `FInputModeGameOnly` fängt die Maus wieder ein und setzt den Fokus auf das Spielfenster. | Ja. Muster im Projekt ist richtig (inkl. `FlushPressedKeys`, `SetAllUserFocusToGameViewport`). | [Code] |
| **Pause** | `SetGamePaused`; Aktionen, die in der Pause feuern sollen, brauchen `bTriggerWhenPaused`; Subsysteme brauchen `IsTickableWhenPaused`. | Ja. | [Code] |
| **Hintergrundunschärfe** | `SBackgroundBlur`: Kernel = Stärke × 3, ab 9 wird herunterskaliert (2 bis 4), Höchstwert `Slate.BackgroundBlurMaxKernelSize` 255; Abschalten über `Slate.ForceBackgroundBlurLowQualityOverride` mit `LowQualityFallbackBrush`. | Ja. Kosten steigen mit Fläche und Stärke; große Kernel sind laut Engine-Hilfetext sehr teuer. | [Code] |
| **Schriften SDF** | Slate kann SDF/MSDF (`UI.SlateSDFText.Enable`, Vorgabe an), eingestellt je **FontFace-Asset** (`bEnableDistanceFieldRendering`). Ohne Asset (TTF-Datei per Pfad) wird wie gewohnt als Bitmap gerastert, bei festen Größen gestochen scharf. | SDF braucht ein Asset (einmal importieren, z. B. per Python). Für dieses Spiel nicht nötig. | [Code] |
| **Slug** | In den 5.9-Quellen (SlateCore, Slate, Engine, Plugins) nicht gefunden; auch die Websuche ergab keinen Beleg. | Nicht einplanen. | [Code], [Netz 12] |
| **4K-Skalierung** | DPI-Kurve „ShortestSide“: 720 = 0,666, 1080 = 1,0, 2160 ≈ 2,0. Widgets aus `AddViewportWidgetContent` liegen im `SDPIScaler` des `SGameLayerManager`, skalieren also von selbst. **AHUD-Canvas nicht.** | Ja. Textgröße für Spieler: `UUserInterfaceSettings::ApplicationScale` oder eigener Faktor auf die Schriftgrößen. | [Code] |
| **HDR** | Oberfläche in HDR: Grundhelligkeit `r.HDR.UI.Luminance` 203 nits, Modus 0 nutzt den Papierweiß-Wert; `r.HDR.UI.CompositeMode`, `r.HDR.UI.Level`. Epic nennt die HDR-UI-Mischung experimentell und empfiehlt, sonst wirke sie blass [Netz 13]. API: `SupportsHDRDisplayOutput`, `EnableHDRDisplayOutput`. | Ja. Die Doku sagt, HDR gehe nicht im Rahmenlos-Fenster; das wirkt veraltet, am Zielgerät prüfen. | [Code], [Netz 13] |

### Klare Empfehlung für dieses Projekt

**Bei reinem Slate in C++ bleiben. Kein CommonUI, kein MVVM, AHUD-Textanzeige durch ein Slate-HUD ersetzen.** [Setzung, gestützt auf die Tabelle]

Gründe: vorhandener Code ist Slate; CommonUI verlangt Editor-Assets und ist im Eingabeteil Beta, mit offenen Gamepad-Fokus-Meldungen (Kapitel 5); MVVM ist Beta und lohnt bei einer Handvoll Werte nicht; der Spieler ist Anfänger und soll keine Blueprints pflegen müssen.

Dafür vier kleine eigene Bausteine:
1. `SeeStil` (Farben, Schriften, Pinsel, Maße, Zeiten an einer Stelle, `FSlateStyleSet`).
2. `SSeeKnopf` / `SSeeZeile` mit sichtbarem Fokus für Maus, Tastatur, Gamepad.
3. `SeeEingabeArt` (IInputProcessor: Maus/Tasten oder Gamepad) und `SSeeTaste` (Tastenkappe, fragt die aktuelle Belegung ab).
4. `SSeeHud` (ein Widget am Viewport): Ding-Hinweis, Meldungsstapel, Balken, Auswahlrad.

---

## 2. BEDIENUNG DER DINGE

### Wie es die Vorbilder machen

| Spiel | Belegtes Muster | Übernehmen | Quelle |
|---|---|---|---|
| The Long Dark | Taste halten öffnet Ring samt Werten, Symbole mit Name oben, Nichtverfügbares grau; fast alles blendet nur bei Bedarf ein, dauerhaft nur die lebenswichtige Zone. Kritik: reine Symbole werden nicht verstanden; Fortschrittsbalken ohne Animation ermüden. Option „Accessible Interactions“ macht aus Halten ein Drücken. | Ring mit **Wort und** Symbol; Handbewegung statt nur Balken; Halten abschaltbar. | [Netz 14, 15, 4] |
| Red Dead Redemption 2 | Halten öffnet Waffenrad; Menü an Personen durch Halten; HUD in Stufen abschaltbar. Nutzertest: Tasche öffnen, Ziel fokussieren und Waffenwahl wurden nicht gelernt; „halten und zusätzlich Stick drücken“ verstand der Tester nicht. Kritik an ständig wiederholten Anleitungen. | Keine Zwei-Tasten-Kombinationen; Haltebalken am Ding; Hinweise verstummen nach Erfolg. | [Netz 16, 17] |
| Firewatch | Karte und Kompass sind Dinge in der Hand, kein Dauer-Kompass; Markierungstext an benutzbaren Dingen. | Karte als echtes Blatt, Kompass nur auf Wunsch. | [Netz 18] |
| Death Stranding 2 | Nur belegt: eigene 3D-Voxelkarte (GDC 2026). Zur Rucksack-Bedienung keine belastbare Quelle. | – | [Netz 19] |
| Subnautica 2 | Update Dezember 2026: sichtbarere Werkzeughinweise, nicht Herstellbares grau; ferne Signale zeigen Text erst beim Ansehen und wachsen mit der Nähe; HUD kann in Ruhe verblassen. | Fern nur Punkt, nah Text. | [Netz 20, 21] |
| GTA 6 | Nur Fan-Auswertungen: HUD kontextabhängig, verschwindet in Ruhe. Offiziell nicht belegt. | Ruhe = leerer Bildschirm. | [Netz 22] |
| Kingdom Come 2 | Keine belastbare Quelle zur Hinweis-Gestaltung; Spieler rüsten per Mod verschiebbare, zentrierte Hinweise nach. | Hinweis nah an die Bildmitte. | [Netz 23] |
| SnowRunner | Funktionsfeld auf V (Gamepad: Steuerkreuz oben); Kritik: Menü während der Fahrt umständlich, keine belegbare Schnellleiste. | Im Auto keine Menüs für häufige Handgriffe. | [Netz 24] |
| EA SPORTS WRC | HUD-Teile nur an/aus; Beifahrer-Ansage und Ansage-Zeitpunkt einstellbar. | Ansage-Vorlauf als Regler, HUD-Teile einzeln. | [Netz 25] |

Forschung zu Rädern: Markiermenüs sind mit etwa 3 bis 8 Einträgen je Ebene gut bedienbar, bei 8 Einträgen schneller und fehlerärmer als Listen [Netz 26].

### Regeln mit Zahlen

| Regel | Wert | Art |
|---|---|---|
| Stufe 1: kleiner Punkt am Ding im Blick | ab 3,0 m, Blickabweichung bis 12° | [Setzung] |
| Stufe 2: Name und Aktion | in Reichweite (heute 175 cm ab Körpermitte [Code]), Abweichung bis 6°, erst wieder weg ab 9° (kein Flackern) | [Setzung] |
| Ein- / Ausblenden | 120 ms / 150 ms; Wechsel des Ziels erst nach 100 ms | [Setzung], Rahmen 100–500 ms [Netz 27] |
| Gleichzeitig sichtbar | 1 Ding-Hinweis, höchstens 1 Haupttaste + 2 Nebentasten | [Setzung] |
| Zusammenhang-Taste | E (Gamepad A/X) tut immer das Naheliegende und sagt vorher, was | [Setzung] |
| Tippen | alles Rückholbare (aufheben, öffnen, einsteigen) | [Setzung] |
| Halten | 0,5 s mit Ring um die Taste, nur für folgenreiche, aber rückholbare Dinge (Boot zusammenrollen, Feuerplatz verlegen); Einstellung „Halten → Drücken“ | [Setzung]; Abschaltbarkeit [Netz 3] |
| Löschen/Verwerfen | nie per Halten bestätigen, sondern Ja/Nein | [Netz 6] |
| Auswahlrad | Q/Tab halten bzw. LB; 3 bis 8 Felder, Wort + Symbol, Zahlentasten bleiben als Abkürzung; Totzone Mitte 30 % des Radius; Loslassen wählt, Mitte bricht ab; Alternative „antippen, dann klicken“ | [Netz 26], [Netz 3], [Setzung] |
| Zielhilfe beim Aufheben | nicht Strahl allein: Kandidaten in 6°-Kegel nach (Winkel, dann Abstand) werten, bisheriges Ziel 20 % bevorzugen; Umriss oder leichtes Aufhellen abschaltbar | [Setzung] |
| Sehr Kleines | wie heute erst ganz nah (120 cm) | [Code] |
| Hinweistext | 18 px Körper mindestens (Konsole/Sofa 26 px), 4K doppelt | [Netz 1] |
| Unterlage | Text immer auf dunkler Tafel (≥ 78 % Deckung) oder mit 2 px Kontur | [Netz 2], [Rechnung] |

### Rucksack und Tasche als echte Dinge

Die Behälterphysik ist schon da (`USeeBehaelterTeil`, Hineinlegen, Herausnehmen, „X liegt darüber“) [Code]. Darauf aufbauen [Setzung]:
- E am Rucksack: hinknien, Kamera fährt in 0,4 s schräg von oben, Inhalt liegt offen; Name beim Überfahren, Klick nimmt heraus, Esc steht auf.
- Vorrat (Reisig, Fische, Essen) sichtbar am Lagerplatz statt nur als Zahl; die Zahl erscheint beim Ansehen.
- Kein Raster-Inventar.

### Lernen ohne Handbuch

Belege: Hinweise beim Tun statt Textwände; ein kritisches Beispiel zeigt, dass ewige Wiederholung stört [Netz 17]. Als Grundregeln gelten: Textfenster im eigenen Tempo weiterklicken, interaktive Anleitungen, Start ohne viele Menüs [Netz 28].

Vorschlag [Setzung]:
- Je Handgriff ein Zähler in `USeeEinstellungen`. 0 bis 1 Erfolge: voller Satz („E  Packraft aufblasen“). Ab 2 Erfolgen nur Taste + Wort. Ab 5 nur Punkt; Text nach 2 s Verweilen wieder.
- Einstellung „Hinweise: immer / lernend / aus“.
- Erster Spaziergang: drei Dinge nacheinander (Stein aufheben, Holz ans Feuer, Packraft). Nie mehr als ein Lernhinweis zugleich.
- Seite „Notizbuch“ im Menü: nur das schon Entdeckte, mit den aktuellen Tasten. Ersetzt die H-Textwand.

---

## 3. MENÜS

### Befunde

- **Startbildschirm:** Firewatch bewegt für Menüseiten die Kamera an andere Stellen im Wald [Netz 29]. Das Spiel hat die lebende Welt schon hinter dem Menü [Code]. Bewegter Hintergrund hinter Text muss abschaltbar oder ruhig sein [Netz 8]. „Weiterspielen“ mit einem Druck [Netz 28].
- **Pausenmenü:** Fokus beim Öffnen sichtbar, Zurück immer an derselben Stelle, gleiche Reihenfolge auf allen Seiten, Listen laufen am Ende um, alles rein digital bedienbar [Netz 4a].
- **Karte:** Zu jeder Karte eine Textliste der Orte [Netz 4a].
- **Speichern/Laden:** Überschreiben und Löschen bestätigen oder rückgängig machbar; Änderungen ohne „Anwenden“ nicht still verlieren; „Auf Vorgabe zurücksetzen“ [Netz 6].
- **Ladebildschirm:** `MoviePlayer` und `PreLoadScreen` vertrugen sich zumindest in 5.5 nicht (UE-203175) [Netz 31]. Fürs Warten auf die Welt gibt es `UWorldPartitionSubsystem::IsStreamingCompleted` / `IsAllStreamingCompleted`, für Übergänge `APlayerCameraManager::StartCameraFade` [Code].
- **Bewegung:** 100 bis 500 ms, Fenster 200 bis 300 ms, Ausblenden etwas kürzer als Einblenden [Netz 27].
- **Beispielsammlungen:** https://interfaceingame.com/games/ (407 Spiele; die fünf gesuchten Titel standen nicht auf der ersten Seite) und https://www.gameuidatabase.com/ (automatischer Abruf abgelehnt, im Browser ansehen). Entwicklervorträge: GDC „3D UI Voxel Map“ zu Death Stranding 2 [Netz 19]; zu Firewatch fand sich kein Vortrag zur Oberfläche.

### Einstellungen, die Spieler erwarten

| Reiter | Punkte | Technik |
|---|---|---|
| Spiel | Hinweise (immer/lernend/aus), HUD-Teile einzeln, Tageslänge, Wetterwechsel | `USeeEinstellungen` [Code] |
| Grafik | Voreinstellung, Schatten, Pflanzen, Effekte, Sichtweite, Bildrate-Grenze, V-Sync, „Automatisch erkennen“ | `UGameUserSettings` (`SetFrameRateLimit`, `SetVSyncEnabled`, `RunHardwareBenchmark`) [Code] |
| Bild | Modus, Auflösung (mit 15-s-Rückfall `ConfirmVideoMode`/`RevertVideoMode`), Bildschärfe, Helligkeit, Blickfeld, Kamerawackeln, Bewegungsunschärfe, HDR (nur wenn unterstützt) | [Code], [Netz 8] |
| Ton | Gesamt + 8 Gruppen, dazu Oberfläche; Schieber in % | `See.Klang`-Logik [Code], getrennte Regler [Netz 28] |
| Maus & Gamepad | Empfindlichkeit (`MausTempo` existiert, fehlt im Menü [Code]), Y und X umkehren, je Stick, mindestens ±50 % Spielraum, Totzonen, Vibration | [Netz 3] |
| Tasten | jede Aktion umbelegbar, auch Esc; Konflikte anzeigen; Vorgabe wiederherstellen; Hinweise zeigen die neue Taste | [Netz 3] |
| Barrierefreiheit | Textgröße 100/150/200 %, Unterlage 60–100 %, hoher Kontrast (7:1), Halten→Drücken, Sprinten als Umschalter, ruhiger Menühintergrund | [Netz 1, 2, 3, 8] |

Grafik mit Vorschau [Setzung]: Änderungen wirken sofort, die Tafel bleibt links schmal, rechts sieht man die Welt; Unschärfe und Schleier auf diesem Reiter aus; Taste „Vorher ansehen“ halten. Auswirkung in Worten („kostet viel Leistung“) und aktuelle Bilder je Sekunde.

---

## 4. BENUTZERFREUNDLICHKEIT: Mindestwerte

| Thema | Wert | Quelle |
|---|---|---|
| Text PC | ≥ 18 px (1080p), ≥ 36 px (4K), Körperhöhe | XAG 101 [Netz 1] |
| Text Konsole/Sofa | ≥ 26 px / 52 px | [Netz 1] |
| Vergrößerbar | bis 200 %, ohne Verlust, nur eine Scrollrichtung | [Netz 1, 4a] |
| Textblöcke | ≤ 80 Zeichen je Zeile, Zeilenabstand ≥ 1,5, linksbündig, normale Groß-/Kleinschreibung, serifenlose Wahl | [Netz 1] |
| Symbole | Text darin ebenso groß wie Fließtext, wachsen mit | [Netz 1] |
| Kontrast | 4,5:1 normal; 3:1 groß (PC ab 36 px @1080p) und inaktiv; 7:1 im Modus „hoher Kontrast“; an der schlechtesten Stelle messen | XAG 102 [Netz 2] |
| Farbe | nie allein Informationsträger (Schnurzug rot/grün braucht Wort oder Form) | [Netz 2, 28] |
| Eingabe | alles umbelegbar; keine Pflicht zum gleichzeitigen Drücken, Hämmern oder langen Halten; Menüs rein digital; Auslösen beim Loslassen | XAG 107 [Netz 3] |
| Navigation | gleiche Orte und Tasten, linear umlaufend | XAG 112 [Netz 4a] |
| Fokus | immer sichtbar, nie außerhalb des Bildes, in Dialogen gefangen | XAG 113 [Netz 5] |
| Fehler | Bestätigung oder Rückgängig; kein Halten als Bestätigung | XAG 115 [Netz 6] |
| Bewegung | Wackeln, Kopfwippen, Bewegungsunschärfe abschaltbar; Blickfeld einstellbar; Ich- und Verfolgerblick | XAG 117 [Netz 8] |
| Basis (GAG) | getrennte Lautstärken, Einstellungen speichern, einfache Sprache, lesbare Vorgabeschrift | [Netz 28] |

Microsoft führt die XAG inzwischen auf docs.xbox.com; gelesen wurde die archivierte Fassung auf learn.microsoft.com (Stand 02.12.2026).

---

## 5. BEKANNTE FEHLER

| Fehler | Fassung | Abhilfe | Quelle |
|---|---|---|---|
| CommonUI springt beim Öffnen des Menüs per Gamepad auf Maus/Tastatur, nachdem die Maus bewegt wurde | 5.6, 5.7, 5.8 laut Forumsbericht (Juni 2026), 5.5 nicht; 5.9 ungeprüft; keine Epic-Antwort | kurz nach dem Öffnen Eingabeart auf Gamepad setzen (Notlösung). Eigenes Slate: Eingabeart erst bei echter Mausbewegung (> 3 px) wechseln [Setzung] | [Netz 32] |
| CommonUI: falsche `WM_MOUSEMOVE` lassen Gamepad-Klick ins Leere gehen | 5.1 bis 5.5, Korrektur für 5.6 angekündigt | Fassung ≥ 5.6 | [Netz 33] |
| CommonUI: Maus blieb nach Levelwechsel im falschen Fangmodus | behoben in 5.9 (`CommonUI.DeferInputConfigCacheUntilCommit`, Vorgabe an) | bei Auffälligkeiten prüfen | [Netz 7], [Code] |
| Nach Schließen des Menüs reagiert das Spiel nicht / Maus frei | allgemein, kein 5.9-Eintrag gefunden | immer `FInputModeGameOnly`, Cursor aus, Fokus ans Spielfenster; Menü-Schließen an genau einer Stelle. Projekt macht das bereits | [Netz 34], [Code] |
| Beim Neuaufbau einer Menüseite verschwindet der fokussierte Knopf | Slate-Verhalten, im Spiel prüfen | nach jedem Seitenwechsel gezielt `SetKeyboardFocus` auf den ersten Eintrag, beim Zurück auf den zuvor gewählten | [Setzung] |
| HDR: Oberfläche blass | HDR-UI-Mischung experimentell | `r.HDR.UI.Level` anheben, HDR zunächst nicht anbieten | [Netz 13] |
| Unschärfe teuer in 4K | allgemein | nur hinter der Tafel, Stärke ≤ 8 [Setzung], Ersatzpinsel bei niedriger Grafik | [Code] |
| Vollbild/Alt+Tab | kein belastbarer 5.9-Fehler gefunden | Vorgabe „randloses Vollbild“, echtes Vollbild nur auf Wunsch | [Setzung] |
| Esc beendet im Editor das Spiel | Editor | Tab dort benutzen (steht schon im Code) oder Editor-Tastenkürzel umlegen | [Code] |

---

## Bauplan für dieses Spiel

Alle Maße in Slate-Einheiten bei 1080p (wachsen in 4K von selbst). Alles [Setzung], soweit nicht belegt.

### Schrift

| Rolle | Schrift | Slate-Größe | etwa px @1080p |
|---|---|---|---|
| Spieltitel | Roboto Light (liegt der Engine bei) | 48 | 64 |
| Seitenüberschrift | Roboto Light | 28 | 37 |
| Knopf, Ding-Name | Roboto Medium bzw. Inter Medium | 18 | 24 |
| Fließtext | Inter Regular | 16 | 21 |
| Nebentext (kleinste) | Inter Regular | 15 | 20 |
| Tastenkappe | Inter SemiBold | 15 | 20 |

Inter steht unter SIL OFL 1.1 [Netz 35]; wahlweise „leicht lesbar“: Atkinson Hyperlegible Next, OFL 1.1 [Netz 36]. Lizenzdatei mit ausliefern. TTF nach `Content/UI/Schrift`, laden mit `FSlateFontInfo(Pfad, Größe)`, beim Verpacken unter „Additional Non-Asset Directories to Package“ eintragen. Für den Anfang reicht Roboto ohne jede Datei.

### Farben („Nordsee im Abendlicht“, sRGB-Hex)

| Zweck | Hex | Kontrast auf Tafel deckend / 86 % über Weiß |
|---|---|---|
| Tafel (Tannendunkel) | #0F1A1C, Deckung 86 % | – |
| Text (Birkenweiß) | #F2EEE3 | 15,3 / 10,1 |
| Nebentext (Nebelgrau) | #C3CCC8 | 10,8 / 7,1 |
| Akzent, Fokus (Harzgold) | #E3A857 | 8,4 / 5,6 |
| Wasser, Info | #8FB8C9 | 8,3 / 5,5 |
| Gut (Moos) | #9CCB86 | 9,5 / 6,3 |
| Warnung (Falunrot hell) | #FF8A70 | 7,7 / 5,1 |

Kontraste selbst gerechnet [Rechnung]. 78 % Deckung reicht nur für Text und Nebentext; farbige Schrift braucht 86 %.

### Maße

- Sicherer Rand 5 % (96 × 54).
- Menütafel links, 560 breit, Verlauf nach rechts auslaufend; Knöpfe 56 hoch, Abstand 8, Ecken 8.
- Fokus: Füllung Akzent, Schrift dunkel (8,4:1), dazu 4 breiter Balken links. Unterscheidet sich also in Form und Helligkeit, nicht nur Farbe.
- Ding-Hinweis: Punkt 6, unter dem Ding 16 Abstand, Tafel mit Innenabstand 12 × 8, höchstens 420 breit.
- Meldungen oben links, höchstens 3 gestapelt, 420 breit.
- Balken unten Mitte 320 × 10 mit Wort darüber.
- Auswahlrad Durchmesser 420, Totzone 30 %.

### Zeiten

| Was | Dauer |
|---|---|
| Fokuswechsel | 80 ms |
| Ding-Hinweis ein / aus | 120 / 150 ms |
| Menü ein / aus | 220 / 160 ms, weiches Auslaufen (ease-out), 16 Versatz |
| Seitenwechsel | 180 ms Überblenden |
| Rad | 120 ms, Spielzeit am Feuer nicht anhalten |
| Meldung | 2 s + 0,35 s je Wort, höchstens 10 s (angelehnt an 160–180 Wörter/min bei Untertiteln [Netz 37]; 4–10 s bei Kurzmeldungen nach Zweitquelle [Netz 38]) |
| Reisen | 0,6 s nach dunkel (Ton mit), warten bis Welt geladen, 1,2 s auf |
| Erster Start | von Dunkel in 2 s in die lebende Welt |

### Klänge

Aus den vorhandenen Naturklängen: Fokus = leises Holz-Tick, Bestätigen = Kiesel, Zurück = weicherer Kiesel, Menü auf = Stoffrascheln. Eigene Lautstärkegruppe „Oberfläche“. In der Pause Naturklang gedämpft weiterlaufen lassen (Tiefpass, −6 dB).

### Bildschirme und Elemente

1. **Start:** Titel, „Weiterspielen“ (Fokus), „Neu beginnen“, „Ort wählen“, „Einstellungen“, „Beenden“. Hintergrund lebende Welt, Kamera driftet sehr langsam (abschaltbar), keine Unschärfe. Beim allerersten Start vorher eine Seite: Textgröße, Halten/Drücken, ruhiger Hintergrund [Netz 4a].
2. **Pause:** Weiterspielen, Karte, Ausrüstung, Tag und Wetter, Notizbuch, Einstellungen, Zum Start, Beenden. Leichte Unschärfe (Stärke 6) und Verlauf links.
3. **Einstellungen:** Reiter wie in Kapitel 3, Wechsel mit Q/E bzw. LB/RB, Erklärzeile unten, „Vorgabe“ je Reiter.
4. **Karte:** gezeichnetes Blatt aus den Geodaten, 4 Orte (Lager, Feuer, Packraft, Auto) als Marken und daneben als Liste; Reisen mit Bestätigung.
5. **Speichern:** selbsttätig (Schlafen, Reisen, Beenden) mit kleinem Zeichen unten rechts; 3 Plätze mit Bild, Ort, Spieldatum; Überschreiben fragt nach.
6. **Spiel-HUD:** im Ruhezustand leer. Ding-Hinweis, Meldungen, Balken, Rad.
7. **Rucksack-Blick** und **Notizbuch** wie in Kapitel 2.
8. **Auto/Rallye:** Tempo, Gang, Beifahrer-Zeichen oben Mitte; jedes Teil einzeln abschaltbar, Ansage-Vorlauf als Regler.

### Reihenfolge der Umsetzung nach Wirkung

1. Lautstärke-Regler reparieren, alle Regler speichern (Kapitel 0, Nr. 1 und 2). Sehr klein.
2. `SeeStil`: Farben, Größen ≥ 15, dunkle Tafel, sichtbarer Fokus (Nr. 3, 4, 6, 9). Klein.
3. `SSeeHud` statt Canvas-Text: Tastenkappe, Ding-Hinweis mit Überblenden, Meldungsstapel (Nr. 7, 8). Mittel. Größter sichtbarer Sprung.
4. Zielhilfe und lernende Hinweise, Notizbuch statt H-Liste. Mittel.
5. Einstellungen in Reitern mit Ton getrennt, Maus, Bildschirm samt Rückfall. Mittel.
6. Gamepad für Gehen, Umsehen, Aufheben, Boot, Angeln, Feuer; Symbole je Gerät. Mittel.
7. Tasten umbelegen (`USeeAktion`, User Settings). Mittel, vor allem weil jede Komponente eigene Belegungen baut.
8. Auswahlrad am Feuer. Mittel.
9. Rucksack-Blick, Karte, Reise-Überblendung, Klänge, Speicherplätze. Größer.

---

## BEST-PRACTICES-KANDIDATEN

1. Unreal: `UGameViewportClient::AddViewportWidgetContent` wird über die DPI-Kurve skaliert, `AHUD`-Canvas nicht.
2. Slate-Schriftgröße sind Punkte bei 96 DPI (px = Größe × 4/3); für XAG 18 px Körper mindestens Größe 15 wählen.
3. Farben in Slate aus sRGB-Hex erzeugen (`FromSRGBColor`), nie als gefühlte lineare Zahlen.
4. Reines-C++-Projekt ohne Designer: Slate statt CommonUI/MVVM.
5. Jeder Regler schreibt in ein gespeichertes Einstellungsobjekt und wird beim Start angewendet, nie nur in eine Konsolenvariable.
6. Kontrast immer gegen den hellsten möglichen Welt-Hintergrund rechnen, Text auf Tafel ≥ 86 %, wenn farbig.
7. Eigene Widget-Stile brauchen einen Fokus-Zustand zusätzlich zu Hovered.

## BUG-KANDIDATEN

1. Projekt: `SeeMenue.cpp` Lautstärke-Schieber greift ins Leere (`FindConsoleVariable` liefert null, keine Meldung). Allgemein: CVar-Schieber ohne Null-Meldung.
2. Projekt: Menü-Regler nicht gespeichert.
3. CommonUI 5.6–5.8: Wechsel auf Maus/Tastatur beim Menüöffnen per Gamepad [Netz 32].
4. CommonUI 5.1–5.5: Faux-Cursor und Plattform-Cursor laufen auseinander [Netz 33].
5. 5.5 (UE-203175): `GetMoviePlayer` kollidiert mit `PreLoadScreen` [Netz 31].

## Nicht belegt / offen

- Keine Quelle für Blickwinkel, Einblendabstände und Haltedauer: alle Zahlen dazu sind Setzungen.
- Death Stranding 2 (Bedienung), Kingdom Come 2, Firewatch-Menü, GTA 6: nur dünn oder nur Zweitquellen.
- 5.9 ist erst zwei Wochen alt (laut [Netz 39] erschienen am 10.12.2026); eigene 5.9-Fehlerberichte zur Oberfläche fanden sich nicht.
- Die 5.9-Versionshinweise wurden bis auf die letzten rund 17 000 Zeichen gelesen.
- Nichts davon wurde im laufenden Spiel oder Editor ausprobiert.

## Quellen

1. https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/101
2. https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/102
3. https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/107
4. (The-Long-Dark-Option) Beispiel in Quelle 3
4a. https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/112
5. https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/113
6. https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/115
7. https://dev.epicgames.com/documentation/unreal-engine/unreal-engine-5-9-release-notes
8. https://learn.microsoft.com/en-us/gaming/accessibility/xbox-accessibility-guidelines/117
9. https://dev.epicgames.com/documentation/unreal-engine/common-ui-quickstart-guide-for-unreal-engine
10. https://dev.epicgames.com/documentation/unreal-engine/umg-viewmodel-for-unreal-engine
11. https://dev.epicgames.com/documentation/en-us/unreal-engine/unreal-engine-5-8-release-notes
12. https://alphapixeldev.com/sdf-vs-msdf-vs-slug-vs-rive-gpu-text-rendering/
13. https://dev.epicgames.com/documentation/unreal-engine/high-dynamic-range-display-output-in-unreal-engine
14. https://www.gamedeveloper.com/design/long-dark-survival-game-hud-ui
15. https://steamcommunity.com/app/305620/discussions/0/357285562495578535/
16. https://mp1st.com/news/red-dead-redemption-2-hud-customizable-interesting-factoids und https://mattbishop.me/red-dead-redemption-2
17. https://medium.com/lunar-works-lab/red-dead-redemption-iis-design-the-good-the-bad-and-the-ugly-afae6891ecee
18. https://www.gamedeveloper.com/design/how-firewatch-s-ui-enhances-player-immersion
19. https://schedule.gdconf.com/session/death-stranding-2-making-of-voxel-3d-ui-map/914844
20. https://steamdb.info/patchnotes/26494769/
21. https://sn2wiki.com/guides/subnautica-2-building-bases-dev-vlog
22. https://gta6data.com/gta-6-hud-ui-extended-look/
23. https://www.nexusmods.com/kingdomcomedeliverance2/mods/4035
24. https://steamcommunity.com/app/1465360/discussions/0/3159831641998508095
25. https://racinggames.gg/article/ea-sports-wrc-how-to-change-co-driver-settings
26. https://damassets.autodesk.net/content/dam/autodesk/research/publications-assets/pdf/the-design-and-evaluation.pdf
27. https://nngroup.com/articles/animation-duration
28. https://gameaccessibilityguidelines.com/basic/
29. https://medium.com/the-virtual-diary/subject-1-firewatch-e9694b8ac34c
30. https://www.kenney.nl/assets/input-prompts
31. https://forums.unrealengine.com/t/ue-203175-getmovieplayer-is-not-compatible-with-preloadscreen-ue-5-5-still-present/2189298
32. https://forums.unrealengine.com/t/commonui-forces-mouse-keyb-input-when-opening-menu-via-gamepad/2635557
33. https://forums.unrealengine.com/t/commonui-focus-loss-due-to-spurious-wm-mousemove-messages/2533777
34. https://forums.unrealengine.com/t/set-input-game-only-double-click-issue-suggested-fixes-not-working/259326
35. https://components.espressif.com/components/cleishm/idfxx_font_inter/license (Lizenztext von Inter)
36. https://fontsource.org/fonts/atkinson-hyperlegible-next/about
37. https://clevercast.com/bbc-subtitling-guidelines
38. https://material.io/components/snackbars (die Spanne 4–10 s stammt aus einer Zweitquelle, nicht von dieser Seite)
39. https://ludusengine.com/blog/unreal-engine-5-9-whats-new
