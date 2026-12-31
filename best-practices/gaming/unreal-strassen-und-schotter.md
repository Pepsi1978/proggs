# Straßen und Schotter in Renn- und Freilandspielen (Unreal Engine 5.9)

**Stand:** 28.12.2026 20:58 · **Gültig für:** Unreal Engine 5.9.0, Windows, D3D12, TSR oder DLSS.
**Kennzeichen:** [B] belegt (Doku, Messung, Behörde, Forum mit Epic-Antwort) · [Q] Engine-Quelltext 5.9.0 · [S] nur Suchauszug oder Zweitquelle · [A] abgeleitet, nicht erprobt.
Ergänzt `unreal-fahrzeug-rallye-realismus.md` (Körnung, Steine streuen, Nanite-Verschiebung) und `unreal-weltbau-leistung-und-stabilitaet.md`.

## Kurzcheck

- **Detailkante fährt mit?** Zuerst eigene Ausblendungen im Material suchen: Wer nach `max(length(dx),length(dy))` ausblendet, verliert auf flach gesehenem Boden alles nach wenigen Metern. Besser Texturen mit `SampleGrad` (16:1 anisotrop) oder `max(kurz, lang/4…8)` mit breitem Band.
- **`r.MaxAnisotropy` ist auch auf „Episch“ nur 8** (`BaseScalability.ini`). Für Straßen 16 setzen und im laufenden Spiel abfragen. `r.VT.MaxAnisotropy` steht ebenfalls auf 8, `r.VT.AnisotropicFiltering` auf 0.
- **Custom-Knoten bekommen keinen Mip-Versatz:** Gradienten mit `View.MaterialTextureDerivativeMultiply` malnehmen.
- **Displacement Fade + Virtual Shadow Maps** kann eine Linie an Clipmap-Grenzen erzeugen (UE-363206).
- **`[SystemSettingsEditor]` gilt nur im Editor,** nicht im Spiel (auch nicht mit `-game`).
- **Schotter lesbar:** Kontrast in drei Größen (cm nah als Geometrie, 10 bis 30 cm mittel, Meterflecken fern); flache cm-Muster verschwinden längs schon nach rund 5 m.
- **Spuren:** gepflegte Schotterstraße unter 15 mm; nie schnurgerade.

## 1. Sichtbares Nachladen auf Straßen

| Ursache | Erkennen | Abhilfe | Kosten |
|---|---|---|---|
| Eigenes Ausblenden nach Pixelgröße | Kante in festem Abstand, auch ohne Bewegung; verschwindet mit kurzer Achse | siehe 1.1 | gering |
| Anisotropie zu klein | Schärfe endet bei `d ≈ N·h` (h Augenhöhe): N=8, h=1,3 m → 10 m; N=16 → 21 m; danach weicher Verlauf [A] | `r.MaxAnisotropy 16` (wirkt zur Laufzeit, Sampler werden neu gebaut [Q]) | klein |
| Virtual Texture / RVT | Kacheln werden beim Fahren erst nachträglich scharf | `r.VT.MaxAnisotropy` (steuert nur die Mip-Wahl [Q]), VT-Anisotropie im Projekt (kostet je Material, Neustart) [B], RVT-Randbreite; `r.VT.MaxUploadsPerFrame` (Code-Vorgabe 2), `r.VT.MaxTilesProducedPerFrame` (32) [Q]; `r.VT.Residency.Show 1` | Speicher |
| Textur-Nachladen | `stat streaming`, `r.Streaming.FullyLoadUsedTextures 1` | Straßentexturen `Never Stream` (4K BC7 rund 21 MB samt Mips [A]), Pool passend | Grafikspeicher |
| Mip-Versatz beim Hochskalieren | unschärfer als nativ | Unreal: `log2(Anteil) - 0,3`, Minimum -2 [Q `SceneVisibility.cpp`]; Formel `- 1,0` [S, Arm ASR; entspricht DLSS-Leitfaden laut Vorwissen]: `r.ViewTextureMipBias.Offset -1.0` | Flimmern möglich |
| Verschiebung mit Ausblenden | Schattenlinie an Clipmap-Grenze | Fade aus, Magnitude klein, große Formen ins Grundnetz; `r.Shadow.Virtual.ResolutionLodBiasDirectional` negativ schiebt die Linie weiter [B] | Fade aus: mehr Dreiecke |
| Streu, Kleinsteine, Decals, Nahfenster | Kante an Ausblendgrenze; `showflag.InstancedGrass 0` | breites Band, je Instanz gestreute Endweite, per WPO in den Boden schrumpfen (bei Nanite füllt sich `PerInstanceFadeAmount` nicht [Q]) | klein |
| Landscape-Stufen | ohne Nanite: Formsprung | Nanite-Landscape | – |

`MipFilter=point` der World-Texturgruppen in `BaseDeviceProfiles.ini` erzeugt unter D3D12 **keine** Mip-Linien: `SF_AnisotropicPoint` wird zu `D3D12_FILTER_ANISOTROPIC`, außer bei Anisotropie 1 [Q `D3D12State.cpp`].

### 1.1 Falle: nach der langen Achse ausblenden

Bei flachem Blick ist der Abdruck eines Bildpunkts längs um `d/h` gestreckt. `lang = d²·pw/h`, `kurz = d·pw` (pw = Weltgröße je Rechenpunkt in 1 m Abstand). Ein Detail mit Schwelle s endet nach der langen Achse bei `d = √(s·h/pw)`, nach der kurzen bei `d = s/pw`. Beispiel h = 1,3 m, pw = 0,00048, s = 1 cm: 5 m gegen 21 m [A, gerechnet].

Abhilfe in dieser Reihenfolge [A]:
1. Muster als kachelbare Textur mit Mips, `SampleGrad(S, uv, ddx, ddy)` mit den echten Gradienten. Spart zudem Hash-Rechnungen.
2. Muss es prozedural bleiben: `fp = max(kurz, lang/4)` bis `/8`, Band über Faktor 3 (`1-smoothstep(s, 3*s, fp)`), mehrere Proben längs.
3. Ausgeblendetes als mittlere Farbe **und** höhere Rauheit zurückgeben (Toksvig/Kaplanyan, [B] selfshadow, NVIDIA „NDFFiltering“).

Eigene Sampler-Aufrufe: `Material.Clamp_WorldGroupSettings` hat keinen Versatz; entweder Gradienten mit `View.MaterialTextureDerivativeMultiply` malnehmen oder `View.MaterialTextureBilinear…Sampler` nutzen [Q `SceneView.h`].

## 2. Schotter, der beim Fahren als Schotter erkennbar ist

**Echte Straßen** (Körnung 0/16, Dachprofil, Steine je m²: `unreal-fahrzeug-rallye-realismus.md`, Abschnitt 4). Schadensstufen Trafikverket „Skadekatalog grusvägar“ [B]:

| Merkmal | leicht | mittel | schwer |
|---|---|---|---|
| Loser Kies | wenig, nur am Rand | etwas auf der Bahn, kleine Randwälle | ganze Bahn, deutliche Wälle |
| Schlaglöcher | vereinzelt | 1 bis 3 je m | über 3 je m |
| Waschbrett (Rippenhöhe) | < 25 mm | 25 bis 50 mm | > 50 mm |
| Spurrinnen | 15 bis 25 mm | 25 bis 50 mm | > 50 mm |

Dammbindung (CaCl2/MgCl2) hält Feuchte, fehlt sie, entstehen Staubfahnen; im Tauwetter steht Wasser in der Deckschicht und es bilden sich Spuren [B]. Ausgebesserte Stellen: neuer Kies ist loser, kantiger, anders gefärbt; dammgebundene und feuchte Stellen dunkler [A].

**Sichtbarkeit [A]** (f = Brennweite in Rechenpunkten = Breite / (2·tan(FOV/2))): flaches Muster der Größe s längs bis `d ≈ √(s·h·f)`, quer bis `s·f`; etwas mit Höhe k bis `k·f`. Bei 1920 Punkten, 80°, h 1,3 m: 2 cm flach → 5 m, 20 cm → 17 m, 1 m → 39 m, 2 cm hoch → 23 m.

**Aufbau [A]:** (1) Untergrundschichten fest/lose/feucht, (2) Verschiebung für Spuren, Mittelgrat, Wälle, Löcher, Waschbrett, (3) echte Steine auf Grat und Rand, nach Größe bis 18/28/45 m, (4) Flecken 0,1 bis 3 m als Decal oder Maske, (5) Fernfarbe mit erhaltenem Kontrast.

**Steine im Asphalt [M, 29.12.2026]:** 7 bis 22 mm große Körner waren im Stoff vorhanden, beim Fahren aber unsichtbar. Erst gröbere, einzeln abgesetzte Steine mit kräftigerem Helligkeitsunterschied fielen im Spiel auf. Immer aus Fahrerhöhe in Bewegung beurteilen, nicht am Standbild von oben.

**Gegen „milchig“ [A]:** Kontrast im Dezimetermaß (Helligkeit ±20 bis 30 %) statt nur cm-Rauschen; Normalen nicht ganz wegblenden (flach gesehen spiegelt eine glatte raue Fläche viel Himmel); Specular in Fugen senken; Bewegungsunschärfe am Boden klein (bei 80 km/h und 6 m Abstand wandert der Boden rund 30 Ausgabepunkte je Bild bei 60 fps in 4K); Dunst und Belichtung prüfen.

**Wiederholung:** Variation aus Weg-Metern der Straße statt Kachel, zweite Skalen 0,7 m / 6 m / 40 m, Hex-Tiling (Mikkelsen, JCGT 2022, https://jcgt.org/published/0011/03/05/) [B].

## 3. Beläge auf Landstraßen in Südskandinavien

| Belag | Aussehen | typisch | Beleg |
|---|---|---|---|
| Dichte Asphaltdecke (ABT) | glatt, neu fast schwarz, alt grau | größere Straßen | [B] Trafikverket |
| Steinreiche Decke (ABS) | gröber, rauer | viel Verkehr | [B] |
| Splittdecke Y1B | heller als Asphalt, anfangs loser Splitt, nach Jahren glatter | wenig Verkehr | [B] |
| Splittdecke auf Kies Y1G | dünn, Ränder fransen aus | kleine Straßen | [B], Ränder [A] |
| Tränkmakadam (IM), Halbwarm-Mischgut (MJOG) | grob bis mäßig glatt | kleine Straßen, Frosthebungen | [B] |
| Geflickt | rechteckige dunkle Felder, glänzende Vergussstreifen über Rissen, runde Lochfüllungen | alte Straßen | [A] |
| Spurrillen durch Spikes und Nachverdichtung | zwei Rinnen, Steine freigelegt | Asphalt allgemein | [B] SBUF/VTI, Aussehen [A] |
| Beton | hell, Fugen | selten; Versuchsstrecke E6 Fastarp–Heberg (1996) | [B] |
| Pflaster | kleines Granitsteinpflaster | Ortskerne | [A, unbelegt] |
| Kies, Sand, Waldboden | Mittelstreifen mit Gras, Nadeln am Rand | Forst-, Hof-, Küstenwege | [A] |

Übergänge [A]: Asphalt endet ausgefranst, Kies wird 5 bis 20 m auf den Asphalt getragen, Flickkanten mit Höhenfuge, am Ortseingang Belagwechsel.

## 4. Reifenspuren

- **Tiefe:** verdichteter Schotter fast 0 (nur glatter, dunkler), lose Schicht 1 bis 2 cm mit Wulst, feuchter Waldweg 3 bis 6 cm, nasser Lehm 5 bis 10 cm [A]. Schwedischer Forstweg unter Holzlastern: Mittel 23 mm, höchstens 87 mm [B] https://stud.epsilon.slu.se/7962/7/gustafsson_o_150528.pdf
- **Nie gerade [A]:** Fahrer streuen seitlich (Bemessungsannahme Fernstraßen 25 cm Standardabweichung [S, MEPDG]). Spurmitte ±10 bis 25 cm über 15 bis 60 m, Kanten ±3 bis 5 cm über 0,3 bis 1 m, Tiefe 0,5- bis 1,5-fach, Profilabdruck nur in weichem Grund, an Kurven und Ausweichstellen mehrere Spuren.
- **Verfahren:** Zielbild um das Fahrzeug, je Rad ein Streifen zwischen letzter und jetziger Aufstandsstelle, Höhenbild für Tiefenwirkung (MudRunner: Trapezkette plus Parallaxe [S] https://gamedeveloper.com/programming/mud-and-water-of-spintires-mudrunner). Fernab feste Spuren im Material.

## 5. Wie Spitzenspiele flüssig bleiben

Forza Horizon (eigene Engine ForzaTech): Forward+ seit FH2, laut Analyse bis FH5 mit MSAA; FH5 mit verteiltem Lichtsondennetz [S] https://www.pcgameshardware.de/Forza-Horizon-5-Spiel-73350/Specials/PC-Release-Benchmark-Test-Steam-Systemanforderungen-1382783/2/ . FH6: gleichmäßiges Nachladen von NVMe, Ruckler durch Shader-Übersetzung zu Beginn [S] https://wccftech.com/how-to/forza-horizon-6-pc-performance-analysis-tuning-guide/ . Vorträge zu ihrer Straßendarstellung nicht gefunden. Folgerung [A]: Teures einmal vorrechnen, Dynamisches nah am Spieler halten. Tempo-Hebel für Unreal: `unreal-weltbau-leistung-und-stabilitaet.md`, Abschnitt „Tempo in offenen Welten“.

## Quellen
- Verschiebung und Schattenlinie: https://forums.unrealengine.com/t/clipmap-shadow-line-when-using-displacement-fade/2708782 · https://forums.unrealengine.com/t/sporadic-seam-along-boundary-between-2-vsm-clip-levels/2726896
- Mip-Versatz: https://learn.arm.com/learning-paths/mobile-graphics-and-gaming/get-started-with-arm-asr/04-generic_library/
- VT-Einstellungen: https://dev.epicgames.com/documentation/unreal-engine/virtual-texturing-settings-and-properties-in-unreal-engine
- Trafikverket Schadenskatalog Kies: https://bransch.trafikverket.se/contentassets/48d2214f962142228c0ebaf30fba39ba/kap_j_skadekatalog_grusvagar.pdf
- Trafikverket Beläge: https://www.trafikverket.se/resa-och-trafik/underhall/sa-skotervi-vagar/underhall-av-belagda-vagar/belaggningar/
- Engine 5.9.0: `BaseScalability.ini`, `BaseDeviceProfiles.ini`, `D3D12State.cpp`, `VirtualTextureScalability.cpp`, `SceneVisibility.cpp`, `SceneView.h`, `HLSLMaterialTranslator.cpp`

## Offen
Keine Messungen zu Kosten von 16:1 auf Straßenmaterial, zum verträglichen Teiler bei prozeduralem Ausblenden und zu Rauschtexturen statt Hash.
