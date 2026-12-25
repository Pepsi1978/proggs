# Naturwelt: Geräusche für Wald, See, Wetter und Schritte

**Stand:** 25.12.2026 15:35 · **Gültig für:** Klangquellen, Mengen und Mischregeln für jedes Spiel und jede Animation, Technikteil für Unreal Engine 5.9.0.
**Herkunft:** Klangseiten und Lizenzen einzeln geprüft, Engine-Quelltext. Nichts heruntergeladen, kein Skript ausgeführt.

**Kennzeichen:** [B] belegt: Seite, Datenschnittstelle oder Engine-Quelltext selbst gelesen · [S] nur Suchtreffer · [A] abgeleitet, geschätzt oder Vorschlag.

## Kurzcheck

- **Quellen ohne Konto:** BigSoundBank (CC0, von Hand laden) und iNaturalist (Vogelrufe, Lizenz je Datei). Freesound braucht ein kostenloses Konto. CC BY-NC immer aussortieren.
- **Nachweis sofort führen:** Lizenz, Urheber, Link je Datei beim Laden notieren, CC BY verlangt Nennung im Abspann.
- **Lücken bei CC0:** Schritte auf Moos, Kiefernnadeln und nassem Fels, Schilf, Mücken. Ersatz in Abschnitt 1, am besten selbst aufnehmen.
- **Untergrund unter dem Fuß:** `LandscapePhysicalMaterialOutput` im Bodenmaterial mit denselben Masken speisen. Auflösung = Kollisionsraster.
- **Schritte:** alle 75 cm beim Gehen, 130 cm beim Laufen; 8 bis 12 Varianten je Untergrund; Tonhöhe ±7 % streuen; mit AnimNotify nie doppelt auslösen.
- **Punktquellen mono,** Stereo nur als unverortetes Bett.
- **Große Welten:** feste Quellen nur an Handlungsorten, sonst 14 wandernde Stimmen an vorberechneten Ufer- und Waldpunkten.
- **Stimmenlimit** steht auf 32 und schneidet still ab. Auf 64 bis 96 heben, Begrenzung je Gruppe setzen.
- **Wind in drei Schleifen** (leise, mittel, Sturm) mit Wurzelkurve überblenden, gespeist aus der gemeinsamen Windquelle.
- **Unter Wasser:** Tiefpass 700 Hz auf den Welt-Submix, dazu eine Unterwasserschleife; geprüft wird die Kamerahöhe.
- **Unreal importiert kein m4a,** vorher in WAV wandeln.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-wetter-licht-himmel.md` (Lautstärken je Wetterzustand), `naturwelt-wind-und-bewegung.md`, `spielfigur-unreal.md`.

## 1. Quellen

### 1.1 Lizenzregeln

| Lizenz | Kommerziell nutzbar | Pflicht | Verwenden? |
|---|---|---|---|
| CC0 | ja | keine | bevorzugt |
| CC BY 4.0 / 3.0 | ja | Urheber, Titel, Link, Lizenz im Abspann nennen | ja, mit Nachweisliste |
| CC BY-NC (alle) | nein | | **nein** |
| Sampling+ | eingeschränkt, veraltet | | **nein** |
| Sonniss GDC v2.0 | ja, ohne Nennung | Klänge nicht als Klänge weitergeben, nicht verkaufen, kein KI-Training [B] | ja, nie ins öffentliche GitHub |

- **BigSoundBank:** Jede unten genannte Seite steht auf „CC0 (public domain)“. [B] Einzelne Dateien lädt man über den Knopf auf der Seite. Die Seite bittet ausdrücklich darum, dass keine Programme die Tondateien holen, also **von Hand laden**. Ein Sammel-Zip geht nur mit kostenlosem Konto. Nennung und Spende sind freiwillig. [B] https://bigsoundbank.com/licenses.html
- **Freesound:** Lizenz je Datei einzeln geprüft. [B] Laden nur mit kostenlosem Konto („ja“ in der Spalte Konto).
- **iNaturalist:** Lizenz laut Medieneintrag bei GBIF. [B] Die Länge steht dort nicht, deshalb ist die Dateigröße angegeben. **m4a kann Unreal nicht importieren**, vorher in WAV wandeln. [B: `Source/Editor/AudioEditor/Private/Factories/SoundFactory.cpp:170-178` kennt wav, aif, ogg, flac, opus, mp3]

### 1.2 Sammelpakete

| Paket | Lizenz | Umfang | Konto | Beleg |
|---|---|---|---|---|
| [Sonniss GameAudioGDC 2015–2024](https://sonniss.com/gameaudiogdc) | [Sonniss v2.0](https://sonniss.com/gdc-bundle-license/) | rund 207 GB, Direktlinks und Torrent | laut Lizenz nicht nötig | [B], Inhalte nicht einzeln geprüft |
| [OpenGameArt: Schritte auf Holz, Stein, Laub, Kies, Schlamm (TinyWorlds)](https://opengameart.org/node/5701) | CC0 | kurze Einzelschritte | nein | [S] |
| [OpenGameArt: Fantozzi's Footsteps (Gras/Sand, Stein)](https://opengameart.org/content/fantozzis-footsteps-grasssand-stone) | CC0 | 12 Einzelschritte | nein | [S] |
| Kenney „Impact Sounds“ (kenney.nl) | CC0 | kurze Treffer, teils Schritte | nein | [S] |
| Epic „Game Animation Sample“ (Foley im Projekt) | Epic-Inhaltslizenz | Schritte je Untergrund | Epic-Konto | Lizenz **nicht geprüft** [A] |

Nicht geeignet: BBC Sound Effects (RemArc nur privat und Bildung) und xeno-canto (überwiegend NC). Beides [A, aus Vorwissen, hier nicht geprüft].

### 1.3 Schritte

Format: Abtastrate in kHz / Bit / Kanäle. BSB = BigSoundBank, FS = Freesound.

| Klang | Fundstelle | Lizenz | Länge | Format | Konto |
|---|---|---|---|---|---|
| **Moos** (Ersatz, mit Tiefpass um 3 kHz dämpfen [A]) | [BSB 1253 Gras, langsam](https://bigsoundbank.com/s1253.html) | CC0 | 0:24 | 48/24 mono | nein |
| | [BSB 0854 kurzes Gras](https://bigsoundbank.com/s0854.html) | CC0 | 0:31 | 48/16 mono | nein |
| | [FS 413840 Man walking in the forest](https://freesound.org/s/413840/) | CC0 | 1:06 | 48/24 stereo | ja |
| **Nadelboden** | [FS 413840](https://freesound.org/s/413840/) | CC0 | 1:06 | 48/24 stereo | ja |
| | [FS 162620 Walking In The Forest](https://freesound.org/s/162620/) | CC0 | 0:30 | 48/24 stereo | ja |
| | [BSB 0137 Schritte in trockenem Laub](https://bigsoundbank.com/s0137.html) (Ersatz) | CC0 | 1:04 | 44,1/16 mono | nein |
| **Trockene Zweige** | [BSB 1301 Schritte auf Zweigen](https://bigsoundbank.com/s1301.html) | CC0 | 0:16 | 48/24 mono | nein |
| | [BSB 1299 brechende Zweige](https://bigsoundbank.com/s1299.html) | CC0 | 0:05 | 48/24 mono | nein |
| | [BSB 1300 brechende Zweige 2](https://bigsoundbank.com/s1300.html) | CC0 | 0:02 | 48/24 mono | nein |
| **Granit** | [BSB 0606 Schuhe auf Steintreppe](https://bigsoundbank.com/s0606.html) | CC0 | 0:27 | 48/16 mono | nein |
| | [FS 530589 Stiefel auf körnigem Grund](https://freesound.org/s/530589/) | CC0 | 0:11 | 48/24 mono | ja |
| | [FS 345560 Footsteps, Stones](https://freesound.org/s/345560/) | CC BY 4.0 | 0:19 | 44,1/16 stereo | ja |
| **Nasser Fels** (keine echte Aufnahme gefunden) | [FS 149245 nasser Kies](https://freesound.org/s/149245/) | CC0 | 0:32 | 48/24 mono | ja |
| | [BSB 0495 Schritte im Schlamm](https://bigsoundbank.com/s0495.html) (leise untermischen) | CC0 | 0:10 | 48/16 mono | nein |
| | [BSB 1384 Wassertropfen](https://bigsoundbank.com/s1384.html) über Granit gelegt [A] | CC0 | 0:21 | 48/24 mono | nein |
| **Gras** | [BSB 0854](https://bigsoundbank.com/s0854.html) | CC0 | 0:31 | 48/16 mono | nein |
| | [BSB 1253](https://bigsoundbank.com/s1253.html) | CC0 | 0:24 | 48/24 mono | nein |
| | [BSB 1024 hohes Gras, Stiefel](https://bigsoundbank.com/s1024.html) | CC0 | 0:45 | 48/16 mono | nein |
| **Schotter** | [BSB 3202 feiner Kies](https://bigsoundbank.com/s3202.html) | CC0 | 1:14 | 48/24 mono | nein |
| | [BSB 3216 Bergweg](https://bigsoundbank.com/s3216.html) | CC0 | 0:24 | 48/24 stereo | nein |
| | [BSB 1117 Kiesboden](https://bigsoundbank.com/s1117.html) | CC0 | 1:32 | 48/16 mono | nein |
| **Flaches Wasser** | [FS 342932 Wading in Shallow Water](https://freesound.org/s/342932/) | CC0 | 0:26 | 48/32 stereo | ja |
| | [FS 127610 splashing walk](https://freesound.org/s/127610/) | CC BY 4.0 | 0:34 | 44,1/24 stereo | ja |

### 1.4 Wind und Pflanzen

| Klang | Fundstelle | Lizenz | Länge | Format | Konto |
|---|---|---|---|---|---|
| **Kiefern leise** | [BSB 0904 Wind in den Bäumen](https://bigsoundbank.com/s0904.html) | CC0 | 3:39 | 48/16 stereo | nein |
| | [BSB 0659 Wind in einem Baum, Vögel](https://bigsoundbank.com/s0659.html) | CC0 | 1:56 | 48/16 mono | nein |
| | [FS 178136 pineforest 0–2 Bft](https://freesound.org/s/178136/) | CC BY 4.0 | 32:07 | 48/24 stereo | ja |
| **Kiefern mittel** | [FS 173031 pineforest 1–3 Bft](https://freesound.org/s/173031/) | CC BY 4.0 | 34:29 | 48/24 stereo | ja |
| | [FS 26366 windy forest](https://freesound.org/s/26366/) | CC BY 4.0 | 3:00 | 44,1/16 stereo | ja |
| | [BSB 1051 Wind, knarrende Äste](https://bigsoundbank.com/s1051.html) | CC0 | 2:33 | 48/16 mono | nein |
| **Sturm** | [BSB 1451 Sturm in Bäumen](https://bigsoundbank.com/s1451.html) | CC0 | 6:13 | 48/24 stereo | nein |
| | [BSB 1452](https://bigsoundbank.com/s1452.html) | CC0 | 3:28 | 48/24 stereo | nein |
| | [FS 813495 Strong Wind, Pines and Birches](https://freesound.org/s/813495/) | CC BY 4.0 | 4:48 | 48/16 stereo | ja |
| **Birkenlaub** | [FS 127596 Wind in birch trees](https://freesound.org/s/127596/) (ein Schaf läuft durch) | CC BY 4.0 | 10:08 | 44,1/24 stereo | ja |
| | [FS 756754 Wind in Pines and Birches](https://freesound.org/s/756754/) | CC BY 4.0 | 3:10 | 48/16 stereo | ja |
| | [BSB 0659](https://bigsoundbank.com/s0659.html) | CC0 | 1:56 | 48/16 mono | nein |
| **Schilfrascheln** | [FS 146436 trockenes Gras im Wind](https://freesound.org/s/146436/) (Ersatz, Chile) | CC0 | 3:00 | 48/24 stereo | ja |
| | [FS 27816 Schilfbestand im Wind](https://freesound.org/s/27816/) | CC BY 4.0 | 1:56 | 44,1/16 stereo | ja |
| | [FS 181166 See mit trockenem Schilf, Winter](https://freesound.org/s/181166/) | CC BY 4.0 | 26:29 | 48/24 stereo | ja |

### 1.5 Wasser

| Klang | Fundstelle | Lizenz | Länge | Format | Konto |
|---|---|---|---|---|---|
| **Felsufer** | [FS 326097 Seewellen an Felsen](https://freesound.org/s/326097/) | CC0 | 1:34 | 48/32 stereo | ja |
| | [FS 840798 Kinkaid Lake waves](https://freesound.org/s/840798/) | CC0 | 3:30 | 44,1/24 stereo | ja |
| | [BSB 1445 kleine Wellen, Felsen](https://bigsoundbank.com/s1445.html) (Meer) | CC0 | 3:55 | 48/24 stereo | nein |
| **Kleine Wellen** | [BSB 1447 kleine Wellen, Schaum](https://bigsoundbank.com/s1447.html) (Meer) | CC0 | 1:38 | 48/24 stereo | nein |
| | [BSB 0265 Strand, kleine Wellen](https://bigsoundbank.com/s0265.html) | CC0 | 0:58 | 44,1/16 stereo | nein |
| | [FS 67884 Lake Waves 2](https://freesound.org/s/67884/) | CC BY 4.0 | 0:51 | 44,1/16 stereo | ja |
| **Glucksen** | [FS 387911 Ripples 2](https://freesound.org/s/387911/) | CC BY 4.0 | 2:39 | 44,1/32 stereo | ja |
| | [BSB 0864 Bächlein](https://bigsoundbank.com/s0864.html) | CC0 | 1:25 | 48/16 mono | nein |
| | [BSB 1354 kleiner Bach](https://bigsoundbank.com/s1354.html) | CC0 | 1:45 | 48/24 stereo | nein |

### 1.6 Vögel und Mücken (Südschweden, Ende Juni)

| Art | Fundstelle | Lizenz | Ort, Datum | Größe oder Länge | Konto |
|---|---|---|---|---|---|
| **Prachttaucher** (*Gavia arctica*; kein CC0 gefunden) | [iNat 240392923](https://www.inaturalist.org/observations/240392923) | CC BY | Finnland, 07.09.2024 | m4a 1,1 MB | nein |
| | [iNat 283211139](https://www.inaturalist.org/observations/283211139) | CC BY | Russland, 22.05.2025 | m4a 0,7 MB | nein |
| | [iNat 298803110](https://www.inaturalist.org/observations/298803110) | CC BY | Russland, 17.07.2025 | mp3 | nein |
| **Buchfink** | [iNat 373497769](https://www.inaturalist.org/observations/373497769) | CC0 | Schweden, 20.06.2026 | m4a 0,2 MB | nein |
| | [iNat 373523032](https://www.inaturalist.org/observations/373523032) | CC0 | Schweden, 20.06.2026 | m4a 0,2 MB | nein |
| | [iNat 376088505](https://www.inaturalist.org/observations/376088505) | CC0 | Schweden, 28.06.2026 | m4a 0,2 MB | nein |
| **Fitis** | [iNat 220426432](https://www.inaturalist.org/observations/220426432) | CC0 | Schweden, 04.06.2024 | m4a 0,2 MB | nein |
| | [iNat 221233198](https://www.inaturalist.org/observations/221233198) | CC0 | Schweden, 08.06.2024 | m4a 0,1 MB | nein |
| | [iNat 276618051](https://www.inaturalist.org/observations/276618051) | CC0 | Schweden, 29.04.2025 | m4a 0,1 MB | nein |
| **Kuckuck** | [iNat 368853985](https://www.inaturalist.org/observations/368853985) | CC0 | Schweden, 06.06.2026 | m4a 0,1 MB | nein |
| | [iNat 220912684](https://www.inaturalist.org/observations/220912684) | CC0 | Schweden, 06.06.2024 | m4a 0,1 MB | nein |
| | [iNat 117891151](https://www.inaturalist.org/observations/117891151) | CC0 | Schweden, 20.05.2022 | m4a | nein |
| **Singdrossel** | [iNat 122981103](https://www.inaturalist.org/observations/122981103) | CC0 | Finnland, 22.06.2022 | wav 5,0 MB | nein |
| | [iNat 120690120](https://www.inaturalist.org/observations/120690120) | CC0 | Finnland, 07.06.2022 | wav 3,0 MB | nein |
| | [iNat 281468085](https://www.inaturalist.org/observations/281468085) | CC BY | Schweden, 23.04.2025 | wav | nein |
| **Waldkauz** | [BSB 0429 zwei Käuze antworten sich](https://bigsoundbank.com/s0429.html) | CC0 | | 0:29, 44,1/16 mono | nein |
| | [BSB 1763](https://bigsoundbank.com/s1763.html) | CC0 | | 0:09, 48/24 mono | nein |
| | [iNat 130041768](https://www.inaturalist.org/observations/130041768) | CC0 | Norwegen, 09.08.2022 | wav 2,3 MB | nein |
| **Mücken** | [FS 98648 mosquito](https://freesound.org/s/98648/) | CC BY 4.0 | | 0:10, 44,1/16 stereo | ja |
| | [FS 811902 Mücke über Abendfeldern](https://freesound.org/s/811902/) | CC BY 4.0 | | 0:17, 96/24 stereo | ja |
| | [BSB 0101 Fliegen/Wildbienen](https://bigsoundbank.com/s0101.html) (Ersatz) | CC0 | | 0:06, 48/16 mono | nein |

Jede iNaturalist-Aufnahme vorher anhören: Qualität und Störgeräusche schwanken, es sind Handyaufnahmen dabei. [A]

### 1.7 Wetter, Lagerfeuer, Werkzeug, Boot

| Klang | Fundstelle | Lizenz | Länge | Format | Konto |
|---|---|---|---|---|---|
| **Regen auf Zelt** | [BSB 0820 Regen und Gewitter im Zelt](https://bigsoundbank.com/s0820.html) | CC0 | 3:30 | 48/16 stereo | nein |
| | [BSB 2679 Regen unterm Schirm](https://bigsoundbank.com/s2679.html) (Ersatz) | CC0 | 0:32 | 48/24 stereo | nein |
| **Regen auf Wasser** | [BSB 1290 Tropfen auf Pfützen](https://bigsoundbank.com/s1290.html) | CC0 | 1:18 | 48/24 mono | nein |
| | [FS 248282 leichter Regen auf dem See](https://freesound.org/s/248282/) | CC BY 4.0 | 3:33 | 48/24 stereo | ja |
| | [FS 243572 Regen, unter Wasser gehört](https://freesound.org/s/243572/) | CC BY 4.0 | 5:03 | 48/24 stereo | ja |
| **Regen im Wald** | [FS 328142 leichter Regen](https://freesound.org/s/328142/) | CC0 | 1:07 | 48/32 stereo | ja |
| | [FS 184222 Wald, Regen, Wind, Vögel](https://freesound.org/s/184222/) | CC BY 4.0 | 6:15 | 48/24 stereo | ja |
| | [FS 22132 Rain in Forest](https://freesound.org/s/22132/) | CC BY 4.0 | 2:01 | 48/16 stereo | ja |
| **Donner** | [BSB 2718 Einzelschlag](https://bigsoundbank.com/s2718.html) | CC0 | 0:23 | 48/24 mono | nein |
| | [BSB 3115](https://bigsoundbank.com/s3115.html) | CC0 | 0:18 | 48/24 mono | nein |
| | [BSB 2719 Regen mit Gewitter](https://bigsoundbank.com/s2719.html) | CC0 | 34:53 | 48/24 stereo | nein |
| **Lagerfeuer** | [BSB 0987](https://bigsoundbank.com/s0987.html) / [0988](https://bigsoundbank.com/s0988.html) / [0989 Astfeuer](https://bigsoundbank.com/s0989.html) | CC0 | 0:39 / 1:17 / 2:09 | 48/16 mono | nein |
| **Reißverschluss** | [BSB 1862](https://bigsoundbank.com/s1862.html) | CC0 | 0:03 | 48/24 mono | nein |
| | [BSB 0014 langsam, schnell](https://bigsoundbank.com/s0014.html) | CC0 | 0:04 | 44,1/16 mono | nein |
| | [BSB 0271](https://bigsoundbank.com/s0271.html) | CC0 | 0:02 | 44,1/16 stereo | nein |
| **Axt** | [FS 378879 Holz mit der Axt](https://freesound.org/s/378879/) | CC0 | 2:42 | 48/24 stereo | ja |
| | [FS 240984 Wood Chop](https://freesound.org/s/240984/) | CC BY 4.0 | 0:11 | 96/24 mono | ja |
| **Säge** | [BSB 0559 Holzsäge](https://bigsoundbank.com/s0559.html) | CC0 | 0:13 | 48/16 mono | nein |
| | [BSB 0016](https://bigsoundbank.com/s0016.html) | CC0 | 0:09 | 44,1/16 mono | nein |
| **Paddel** | [FS 223800 Kanupaddel, Vögel, Insekten](https://freesound.org/s/223800/) | CC0 | 1:32 | 48/16 stereo | ja |
| | [FS 316572 einzelner Paddelschlag](https://freesound.org/s/316572/) | CC0 | 0:01 | 96/16 mono | ja |
| | [BSB 1514 langsames Rudern](https://bigsoundbank.com/s1514.html) | CC0 | 1:07 | 48/24 mono | nein |
| **Fischspringen** | [BSB 1529](https://bigsoundbank.com/s1529.html) und [1532 kleine Platscher](https://bigsoundbank.com/s1532.html) (Steinwürfe, Ersatz; die Nachbarnummern 1530–1534 gehören zur selben Reihe) | CC0 | 0:03 | 48/24 mono | nein |
| | [BSB 1519 großer Platscher](https://bigsoundbank.com/s1519.html) | CC0 | 0:04 | 48/24 mono | nein |
| | [FS 164897 See mit springenden Fischen](https://freesound.org/s/164897/) | CC BY 4.0 | 2:03 | 48/24 stereo | ja |
| **Unterwasser** | [FS 828915 Hydrofon am Steg](https://freesound.org/s/828915/) | CC0 | 25:20 | 48/24 stereo | ja |
| | [FS 445956 Hydrofon im See](https://freesound.org/s/445956/) | CC0 | 20:41 | mp3 48 stereo | ja |
| | [FS 243825 Wellen unter Wasser](https://freesound.org/s/243825/) | CC BY 4.0 | 17:52 | 48/24 stereo | ja |

Noch nicht recherchiert: Boot aufblasen, Auto, Angelrolle und Schnur, Kochen, Elch, Wolf, Uhu, Rehbock, flatterndes Zelt.

## 2. Wann klingt was

### 2.1 Tageszeit (Annahme, nach Gehör nachstellen) [A]

Rufe je Minute nach Stunden:

| Art | Fenster und Rate |
|---|---|
| Buchfink | 3–10 Uhr 4, 10–20 Uhr 1,5, 20–22 Uhr 1 |
| Fitis | 3–10 Uhr 3, 10–20 Uhr 1,5 |
| Kuckuck | 3–8 Uhr 1,2, 8–20 Uhr 0,3, 20–23 Uhr 0,8 |
| Singdrossel | 2–6 Uhr 1,5, 19–23 Uhr 1,5 |
| Waldkauz | 22–3 Uhr 0,3 |
| Prachttaucher | 2–6 Uhr und 20–24 Uhr 0,3, 0–2 Uhr 0,15 |
| Mücken | 19–24 Uhr 1,5, 2–5 Uhr 1, nur bei wenig Wind |

Bei Wind über 75 % des Höchstwerts nur ein Drittel der Rufe. Lautstärken für Wind, Wellen, Regen, Vögel und Mücken je Wetterzustand stehen in `naturwelt-wetter-licht-himmel.md`, Abschnitt 3.

### 2.2 Entfernungen [A]

Vögel 25 bis 90 m weg und 8 m hoch, Prachttaucher 150 bis 350 m, Mücken 0,4 bis 0,9 m auf Kopfhöhe.

## 3. Technischer Aufbau in Unreal 5.9

### 3.1 Untergrund unter dem Fuß [B]

| Aussage | Stelle |
|---|---|
| Der Knoten `MaterialExpressionLandscapePhysicalMaterialOutput` hat bis zu 16 Eingänge, je einen mit Physikmaterial | `Source/Runtime/Landscape/Classes/Materials/MaterialExpressionLandscapePhysicalMaterialOutput.h:34,39` |
| Je Punkt gewinnt der Eingang mit dem größten Wert | `Shaders/Private/LandscapePhysicalMaterial.usf:40ff` |
| Gerendert wird mit dem normalen Landscape-Gitter in Kollisionsauflösung, also unabhängig von Nanite und Verschiebung | `Source/Runtime/Landscape/Private/LandscapePhysicalMaterial.cpp:49-55, 345-352` |
| Ohne diesen Knoten rechnet die Engine aus Landscape-Malschichten | Kommentar in derselben `.h` |
| Neu berechnet wird von selbst, sobald sich das Material ändert; erzwingen mit Konsolenbefehl `landscape.RebuildPhysicalMaterial` | `LandscapeSubsystem.cpp:300, 923`, `LandscapeEdit.cpp:2066` |
| Strahltests aus Python und Blueprint liefern das Physikmaterial mit | `Source/Runtime/Engine/Private/KismetTraceUtils.cpp:18` |
| `UPhysicalMaterialMask` kommt im Landscape-Modul nicht vor, Masken-Texturen helfen beim Gelände also nicht | Suche in `Source/Runtime/Landscape` |
| Bei Meshes gilt: Übersteuerung am Körper, dann an der Komponente, dann BodySetup, dann Material | `Source/Runtime/Engine/Private/PhysicsEngine/BodyInstance.cpp:3186-3232` |

Abgeleitet, vor dem Verlassen darauf prüfen:
- `unreal.PhysicalMaterialInput` sollte sich setzen lassen wie `unreal.GrassInput` (gleich aufgebaut).
- `VertexNormalWS` muss in diesem Renderdurchgang sinnvolle Werte liefern: auf Fels und auf Moos je einen Strahl schießen.
- Bei 2 m Raster werden kleine Moosflecken auf Fels nicht einzeln getroffen. Für Schritte reicht das.
- Gras-Streu hat keine Kollision: „trockener Zweig“ als zufällige zweite Schicht im Wald spielen (18 % der Schritte).
- Der Physik-Ausgang gehört in das Skript, das das Bodenmaterial baut, sonst ist er beim nächsten Neubau weg.

Zuordnung (Beispiel):

| Physikmaterial | Masken im Boden | Schrittklang |
|---|---|---|
| Granit | alle Felsschichten | Granit; unter 20 cm Höhe über Wasser oder bei Regen: nasser Fels |
| Moos | Moos, Flechten | Moos |
| Waldboden, Nadeln | Streu, Nadeln | Waldboden bzw. Nadeln, gelegentlich Zweig |
| Gras, Schotter | Wiese, Weg | Gras, Schotter |
| Seegrund | unter Wasser | Trefferhöhe unter 0: flaches Wasser, tiefer als 90 cm kein Schritt |
| Holz | Meshes, Physikmaterial am Material | Holz |

### 3.2 Sound Cues und MetaSounds per Python

**Sound Cue:**

- `SoundCueFactoryNew.initial_sound_waves` setzen, dann legt die Factory eine Cue mit Zufallsknoten samt Editor-Graph an. [B: `Source/Editor/AudioEditor/Classes/Factories/SoundCueFactoryNew.h:46`, `Private/Factories/SoundCueFactoryNew.cpp:40ff`] Höchstens 32 Kinder. Das ist der einfachste Weg für Schrittvarianten.
- Den Graph selbst zusammensetzen ist nur halb möglich: `FirstNode` und `ChildNodes` sind per `set_editor_property` setzbar [B: `SoundCue.h:96`; gesperrt wird nur `EditConst`, `PropertyAccessUtil.h:105`], `AllNodes` (`SoundCue.h:112`) ist nicht erreichbar. Der Editor-Graph bliebe leer und könnte beim nächsten Speichern im Editor die Knoten verlieren. [A] Also nicht machen.
- Tonhöhe und Lautstärke beim Abspielen streuen, nicht in der Cue.

**MetaSound:**

- `unreal.MetaSoundBuilderSubsystem.create_source_builder`, `add_graph_input_node`, `add_node_by_class_name`, `connect_nodes` [B: `Plugins/Runtime/Metasound/Source/MetasoundEngine/Public/MetasoundBuilderSubsystem.h:185-194`, `MetasoundBuilderBase.h:138,180,204`]
- Speichern: `unreal.MetaSoundEditorSubsystem.build_to_asset` [B: `.../MetasoundEditor/Public/MetasoundEditorSubsystem.h:65`]
- Zusätzlich gibt es das **MetaSoundToolset** über den MCP-Server (`Plugins/Experimental/Toolsets/MetaSoundToolset`, über `AllToolsets` schon eingeschaltet). Es zeigt Knoten und Pin-Namen an und ist zum Nachsehen nützlich. Achtung aus Epics eigener Anleitung: Ein an ein Asset angehängter Builder wird mit „commit“ gespeichert, nicht mit „build“, sonst entsteht still eine Kopie. [B]

### 3.3 Fußtöne: Schrittweite oder AnimNotify

| Weg | Wann | Bemerkung |
|---|---|---|
| **Schrittweite** (7.8): Strecke aufsummieren, alle 75 cm (Gehen) bzw. 130 cm (Lauf) ein Schritt | jetzt | braucht keine Animationen, funktioniert mit der Figur aus der Third-Person-Vorlage (`DefaultEngine.ini` nutzt `BP_ThirdPersonGameMode`) [B] |
| **AnimNotify** (7.9) | sobald MetaHuman und endgültige Animationen da sind | passt genau zum Fuß. `unreal.AnimationLibrary.add_animation_notify_event` [B: `AnimationBlueprintLibrary.h:241`]; die Notify-Klasse ist ein Blueprint (über `BlueprintDslToolset`) |

`FootstepAnimEventsModifier` (Plugin AnimationModifierLibrary) setzt Fuß-Notifies selbst, die Anwenden-Funktion ist aber nicht für Python freigegeben (`AnimationModifier.h:44`), also nur per Klick. [B]

### 3.4 Ortsfeste Quellen und wandernde Stimmen [A]

- Je **Baumgruppe** eine `AmbientSound`-Quelle in Kronenhöhe (rund 6 m), nicht je Baum. Nadelgruppen bekommen den Wind-MetaSound, Birken und Weiden eine Laubschleife.
- **Schilf** tief (60 cm), kurze Reichweite. **Ufer** alle rund 20 m knapp über Wasser, an Fels „Felsufer“, sonst „kleine Wellen“, an wenigen Kanten Glucksen.
- Für ganze Seen nicht tausende Akteure setzen, sondern wenige wandernde Stimmen an die nächsten Punkte hängen (7.7 erzeugt die Punkte, 7.8 bewegt sie).

### 3.5 Wind, Unterwasser, Dämpfung

- Wind-MetaSound: Eingänge `G_Leise`, `G_Mittel`, `G_Sturm`, mit w = 0..1: `sqrt(max(0, 1−w/0,5))`, `sqrt(max(0, 1−|w−0,5|/0,5))`, `sqrt(max(0, (w−0,5)/0,5))`. Laub, Schilf, Ufer nur über die Lautstärke.
- Alternative mit Zusatz-Plugin: AudioModulation (Control Bus, MetaSound-Knoten „Get Modulator Value“), standardmäßig aus [B].
- Alle Weltklänge auf einen eigenen Submix (`SM_Welt`). Unter Wasser einen Tiefpass (700 Hz) als Effektkette darüberlegen: `unreal.AudioMixerLibrary.set_submix_effect_chain_override` [B: `Source/Runtime/AudioMixer/Public/AudioMixerBlueprintLibrary.h:285`, Python-Name Zeile 225], dazu eine Unterwasserschleife ohne Verortung.
- Geprüft wird die **Kamerahöhe** (unter 0 = unter Wasser).
- Alternative ohne Skript: ein `AudioVolume` mit `submix_override_settings` [B: `AudioVolume.h:183`]. Ein einziger Quader über die ganze Karte wäre aber auch in Senken neben dem See aktiv.

Dämpfung im Wald [A]:
1. Entfernungs-Tiefpass in der Attenuation (`attenuate_with_lpf`): Waldquellen 3000 Hz am Rand, Ufer 4000 Hz, Schritte 6000 Hz. [A]
2. Die eingebaute Verdeckung (`enable_occlusion`) wirkt nur gegen Kollision. Instanzierte Wälder haben meist keine, sie bringt im Wald also nichts. [A]
3. Besser: Baumdichte um die Figur aus den Baumpositionen zählen und damit ferne Klänge (Wasser, Kuckuck, Taucher) leiser und dumpfer machen. [A]
4. Optional ein kurzer, diffuser Hall als Send. [A]

### 3.6 Leistungsgrenzen

| Punkt | Wert oder Regel |
|---|---|
| Stimmen | Vorgabe 32 [B: `AudioSettings.h:94`]. Auf 64–96: Projekteinstellungen > Audio > Quality > Max Channels, zur Probe Konsole `au.SetAudioChannelCount 64` |
| Begrenzung | Concurrency: Schritte 4, Rufe 4, Ufer 8, Bäume 8 [A] |
| Schleifen | Virtualisierung „Play when Silent“, Attenuation mit endlicher Reichweite |
| MetaSound | Das Dekodieren der Wave Player ist der teuerste Teil; unhörbare anhalten [B: Epics Leistungsanleitung im MetaSoundToolset]. Drei Player je Windquelle: höchstens 10 Windquellen gleichzeitig [A] |
| Speicher | Geschätzt 170 Klangdateien, 200–300 MB Quelle; komprimiert (Bink) ein Bruchteil. Lange Schleifen auf 1–2 Minuten kürzen [A] |

## 4. Mengenplanung

### 4.1 Kleiner Spielbereich (Beispiel: kleine Felsinsel, rund 170 m Ufer)

| Quelle | Anzahl | Reichweite | Art |
|---|---|---|---|
| Wind Nadelwald (MetaSound, 3 Schleifen) | 4 | 46 m | fest |
| Birke, Weiden | 2 | 46 m | fest |
| Schilf | 3 | 22 m | fest |
| Ufer (Fels oder kleine Wellen) | 8–9 | 38 m | fest |
| Glucksen | 2 | 22 m | fest |
| Feuer, Zeltregen | 2 | 26 m | fest, aus bis benötigt |
| Vögel, Mücken | höchstens 4 gleichzeitig | 420 m | gelegentlich |
| Schritte | höchstens 4 gleichzeitig | 27 m | je Schritt |

Feste Quellen: rund **22**. Gleichzeitig hörbar samt Schritten und Rufen: etwa 30. Mit 64 Stimmen ist Luft. [A]

### 4.2 Großer See (Beispiel 1000 ha, 88 km Ufer)

| Variante | Ufer | Wald am Ufer | Bewertung |
|---|---|---|---|
| Feste Akteure | alle 30 m: 4172 Zellen; alle 100 m: 1066 | 120-m-Zellen bis 150 m vom Ufer, ab 40 Bäumen: 436 | 1500 bis 4600 Akteure, unnötig schwer |
| **Wandernde Stimmen (empfohlen)** | 8 an den nächsten Uferpunkten | 6 an den nächsten Waldzellen | **14 Stimmen**, egal wie groß der See ist |

### 4.3 Dateien

| Gruppe | Menge |
|---|---|
| Einzelschritte | 10 Untergründe × 8–12 = rund 100 |
| Schleifen | rund 15 |
| Rufe | 7 Arten × 2–5 = rund 25 |
| Einzelklänge (Donner, Platschen, Reißverschluss, Axt, Säge, Paddel) | rund 30 |

## 5. Widersprüche und offene Punkte

- Landscape-Physikmaterial gilt in Foren als unzuverlässig (UE-149381, UE-62830, Forum 734897), der Quelltext liest sich eindeutig. Nach dem Bau mit Stichproben prüfen und am Landscape ein Ersatz-Physikmaterial setzen.
- Mückenrufe setzen wenig Wind voraus (unter etwa 1,5 m/s); die Wettertabelle senkt sie zusätzlich je Zustand. Beide Regeln nicht doppelt anwenden.
- Vogelfenster sind Annahmen. Aufnahmen von iNaturalist schwanken stark in der Qualität.
- Gerechnete statt aufgenommene Klänge und Klangprofile je Wetterlage: `naturwelt-klangsynthese.md`.

## 6. Reihenfolge

Dateien laden und Nachweis führen → schneiden, auf mono wandeln (7.1) → Grundlagen (7.2) → Import (7.3) → Untergrund (7.4, 7.5) → Wind-MetaSound (7.6) → Punkte (7.7) → Laufzeitschleife (7.8) → AnimNotify erst mit endgültiger Figur (7.9).

## 7. Codebausteine (nicht ausgeführt)

Kategorien = Ordnernamen: `Schritt_*` (Granit, NasserFels, Moos, Waldboden, Nadeln, Zweige, Gras, Schotter, Wasser, Holz), `Schleife_*` (Wind_Leise, Wind_Mittel, Wind_Sturm, Laub, Schilf, Ufer, Fels, Glucksen, Zeltregen, Regen, Feuer, Unterwasser), `Ruf_*`, `Einzel_*`.

### 7.1 Schrittaufnahmen in Einzelschritte schneiden, Rest auf mono (numpy)

```python
# Schrittaufnahmen in Einzelschritte schneiden, alles andere auf mono. Nur WAV (16/24/32 Bit, Float).
import os, struct, wave, numpy as np
ROH='<KLANGORDNER>/roh'; FERTIG='<KLANGORDNER>/fertig'

def lies(p):
    d=open(p,'rb').read(); assert d[:4]==b'RIFF' and d[8:12]==b'WAVE', p
    i=12
    while i+8<=len(d):
        k,n=d[i:i+4],int.from_bytes(d[i+4:i+8],'little'); c=d[i+8:i+8+n]; i+=8+n+(n&1)
        if k==b'fmt ':
            art,kan,rate=struct.unpack('<HHI',c[:8]); bit=struct.unpack('<H',c[14:16])[0]
            if art==0xFFFE: art=struct.unpack('<H',c[24:26])[0]
        if k==b'data': roh=c
    if art==3: x=np.frombuffer(roh,'<f4').astype('float64')
    elif bit==16: x=np.frombuffer(roh,'<i2')/32768
    elif bit==24:
        b=np.frombuffer(roh[:len(roh)//3*3],'u1').reshape(-1,3).astype('int32'); v=b[:,0]|(b[:,1]<<8)|(b[:,2]<<16)
        x=np.where(v>=1<<23,v-(1<<24),v)/8388608
    else: x=np.frombuffer(roh,'<i4')/2147483648
    return x.reshape(-1,kan).mean(1), rate

def schreib(p,x,rate):
    with wave.open(p,'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(rate)
        w.writeframes((np.clip(x,-1,1)*32767).astype('<i2').tobytes())

def schritte(x,rate,hoechstens=12):
    h=int(rate*.005); n=len(x)//h
    e=np.sqrt((x[:n*h].reshape(n,h)**2).mean(1)); grenze=max(np.percentile(e,92)*.5, e.max()*.12)
    teile=[]; i=0
    while i<n and len(teile)<hoechstens:
        if e[i]>grenze:
            a=max(0,i*h-int(rate*.03)); s=x[a:a+int(rate*.45)].copy()
            aus=int(rate*.06); s[-aus:]*=np.linspace(1,0,min(aus,len(s))); teile.append(s); i+=int(.4*rate/h)
        else: i+=1
    return teile

for kat in os.listdir(ROH):
    ziel=f'{FERTIG}/{kat}'; os.makedirs(ziel,exist_ok=True)
    for f in os.listdir(f'{ROH}/{kat}'):
        if not f.lower().endswith('.wav'): print('erst in WAV wandeln:',kat,f); continue
        x,rate=lies(f'{ROH}/{kat}/{f}'); name=os.path.splitext(f)[0]
        if kat.startswith('Schritt_'):
            for i,s in enumerate(schritte(x,rate)): schreib(f'{ziel}/{name}_{i:02d}.wav', s*(.7/max(1e-6,np.abs(s).max())), rate)
        else:
            schreib(f'{ziel}/{name}.wav', x*min(8.0,.8/max(1e-6,np.abs(x).max())), rate)
    print(kat,len(os.listdir(ziel)))
```

### 7.2 Physikmaterialien, Submix, Unterwasserfilter, Dämpfung, Begrenzungen

```python
# Physikmaterialien, Submix, Unterwasserfilter, Entfernungsdämpfung, Begrenzungen
import unreal
at=unreal.AssetToolsHelpers.get_asset_tools(); al=unreal.EditorAssetLibrary; Z='/Game/See/Klang'
def hole(name,ordner,klasse,fabrik):
    p=f'{ordner}/{name}'
    return unreal.load_asset(p) if al.does_asset_exist(p) else at.create_asset(name,ordner,klasse,fabrik)
def sichern(a): al.save_loaded_asset(a,only_if_is_dirty=False)

for i,n in enumerate(('Granit','Moos','Waldboden','Nadeln','Gras','Schotter','Seegrund','Holz'),1):
    pm=hole('PM_'+n,Z+'/Physik',unreal.PhysicalMaterial,unreal.PhysicalMaterialFactoryNew())
    pm.set_editor_property('surface_type',getattr(unreal.PhysicalSurface,f'SURFACE_TYPE{i}')); sichern(pm)

sichern(hole('SM_Welt',Z,unreal.SoundSubmix,unreal.SoundSubmixFactory()))
f=unreal.SoundSubmixEffectFactory(); f.set_editor_property('sound_effect_submix_preset_class',unreal.SubmixEffectFilterPreset)
fx=hole('SFX_Unterwasser',Z,unreal.SubmixEffectFilterPreset,f)
s=fx.get_editor_property('settings')
s.set_editor_property('filter_type',unreal.SubmixFilterType.LOW_PASS); s.set_editor_property('filter_frequency',700.0); s.set_editor_property('filter_q',0.7)
fx.set_editor_property('settings',s); sichern(fx)

def daempfung(name,innen,weg,tiefpass):          # Angaben in cm und Hz
    a=hole(name,Z,unreal.SoundAttenuation,unreal.SoundAttenuationFactory()); s=a.get_editor_property('attenuation')
    for k,v in (('attenuation_shape_extents',unreal.Vector(innen,0,0)),('falloff_distance',float(weg)),
                ('distance_algorithm',unreal.AttenuationDistanceModel.NATURAL_SOUND),('attenuate_with_lpf',True),
                ('lpf_radius_min',float(innen)),('lpf_radius_max',float(innen+weg)),('lpf_frequency_at_max',float(tiefpass))):
        s.set_editor_property(k,v)
    a.set_editor_property('attenuation',s); sichern(a)
daempfung('SA_Schritt',150,2500,6000); daempfung('SA_Ufer',300,3500,4000); daempfung('SA_Baum',600,4000,3000)
daempfung('SA_Schilf',200,2000,5000); daempfung('SA_Vogel',2000,40000,2500)

for name,n in (('SCO_Schritte',4),('SCO_Rufe',4),('SCO_Ufer',8),('SCO_Baum',8)):
    c=hole(name,Z,unreal.SoundConcurrency,unreal.SoundConcurrencyFactory()); s=c.get_editor_property('concurrency')
    s.set_editor_property('max_count',n); s.set_editor_property('resolution_rule',unreal.MaxConcurrentResolutionRule.STOP_FARTHEST_THEN_OLDEST)
    c.set_editor_property('concurrency',s); sichern(c)
'Grundlagen angelegt'
```

### 7.3 Import, Schleifen markieren, Schritt-Cues bauen

```python
# Dateien aus der Bibliothek importieren, Schleifen markieren, Schritt-Cues bauen
import unreal, os
Q='<KLANGORDNER>/fertig'; Z='/Game/See/Klang'
at=unreal.AssetToolsHelpers.get_asset_tools(); al=unreal.EditorAssetLibrary
submix=unreal.load_asset(f'{Z}/SM_Welt')
for kat in sorted(os.listdir(Q)):
    auftraege=[]
    for f in sorted(os.listdir(f'{Q}/{kat}')):
        if not f.lower().endswith(('.wav','.flac','.ogg','.mp3','.aif','.aiff')): continue
        t=unreal.AssetImportTask()
        for k,v in (('filename',f'{Q}/{kat}/{f}'),('destination_path',f'{Z}/{kat}'),('replace_existing',True),('automated',True),('save',False)):
            t.set_editor_property(k,v)
        auftraege.append(t)
    at.import_asset_tasks(auftraege)
    for t in auftraege:
        for p in t.get_editor_property('imported_object_paths'):
            w=unreal.load_asset(p); w.set_editor_property('sound_submix_object',submix)
            if kat.startswith('Schleife_'):
                w.set_editor_property('looping',True); w.set_editor_property('virtualization_mode',unreal.VirtualizationMode.PLAY_WHEN_SILENT)
            al.save_loaded_asset(w,only_if_is_dirty=False)
    await asyncio.sleep(0)

for kat in sorted(os.listdir(Q)):
    if not kat.startswith('Schritt_'): continue
    name='SC_'+kat
    if al.does_asset_exist(f'{Z}/Cues/{name}'): continue          # nie überschreiben, sonst Rückfragefenster
    wellen=[unreal.load_asset(p) for p in al.list_assets(f'{Z}/{kat}',recursive=False)]
    if not wellen: continue
    f=unreal.SoundCueFactoryNew(); f.set_editor_property('initial_sound_waves',wellen[:32])
    c=at.create_asset(name,f'{Z}/Cues',unreal.SoundCue,f)
    c.set_editor_property('sound_submix_object',submix)
    c.set_editor_property('attenuation_settings',unreal.load_asset(f'{Z}/SA_Schritt'))
    c.set_editor_property('concurrency_set',{unreal.load_asset(f'{Z}/SCO_Schritte')})
    al.save_loaded_asset(c,only_if_is_dirty=False)
'Import fertig'
```

### 7.4 Untergrund im Bodenmaterial (vor `recompile_material`)

`E`, `hl`, `wp`, `no`, `T`, `GRUND`, `VERT` stammen aus dem Skript des Bodenmaterials; die Formeln summieren dessen Gewichte.

```python
# Untergrund für Schrittgeräusche: dieselben Masken wie im Bild, Ausgabe in die Landschaftskollision (2 m Raster)
gruppen=(('PM_Granit','wG+wH+wK+wA'),('PM_Moos','wM+wL'),('PM_Waldboden','wF'),('PM_Nadeln','wD'),
         ('PM_Gras','wW'),('PM_Schotter','wC'),('PM_Seegrund','wU'))
pmo=E(b,unreal.MaterialExpressionLandscapePhysicalMaterialOutput,0,4000); eingaenge=[]
for n,_ in gruppen:
    pm=unreal.load_asset('/Game/See/Klang/Physik/'+n)
    if pm is None: raise Exception('Physikmaterial fehlt: erst Baustein 7.2')
    i=unreal.PhysicalMaterialInput(); i.set_editor_property('physical_material',pm); eingaenge.append(i)
pmo.set_editor_property('inputs',eingaenge)          # die Pins heißen danach wie die Physikmaterialien
for k,(n,formel) in enumerate(gruppen):
    c=hl(b,GRUND+VERT+f'return saturate({formel});',[('W',wp),('V',no),('SI',T['SI']),('SN',T['SN']),('ZO',T['ZO']),('WM',T['WM'])],F1,-900,4000+k*160)
    if not ml.connect_material_expressions(c,'',pmo,n): raise Exception('Physik-Eingang '+n)
```

Danach (alle Regionen geladen) neu rechnen und Stichproben nehmen:

```python
import unreal
w=unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem).get_editor_world()
unreal.SystemLibrary.execute_console_command(w,'landscape.RebuildPhysicalMaterial')
await asyncio.sleep(30)
unreal.EditorLoadingAndSavingUtils.save_dirty_packages(True,True)
# Stichprobe: drei bekannte Punkte (Meter x, y)
aus=[]
for x,y in ((0,0),(10,0),(0,10)):
    h=unreal.SystemLibrary.line_trace_single(w,unreal.Vector(x*100,y*100,3000),unreal.Vector(x*100,y*100,-3000),unreal.TraceTypeQuery.TRACE_TYPE_QUERY1,True,[],unreal.DrawDebugTrace.NONE,True)
    r=unreal.GameplayStatics.break_hit_result(h) if h else None
    aus.append((x,y,r[8].get_name() if r and r[8] else None, str(r[9].get_name()) if r and r[9] else None))
str(aus)
```

### 7.5 Physikmaterial für Felsen und Holz

```python
import unreal
al=unreal.EditorAssetLibrary; ea=unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
fels=unreal.load_asset('/Game/See/Klang/Physik/PM_Granit'); holz=unreal.load_asset('/Game/See/Klang/Physik/PM_Holz')
fertig=set()
for a in ea.get_all_level_actors():
    o=str(a.get_folder_path())
    pm=fels if o.startswith(('Felsen','Steine')) else holz if o.startswith('Totholz') else None
    if pm is None: continue
    for c in a.get_components_by_class(unreal.StaticMeshComponent):
        for m in c.get_materials():
            if isinstance(m,unreal.MaterialInstanceConstant) and m.get_path_name() not in fertig:
                fertig.add(m.get_path_name()); m.set_editor_property('phys_material',pm); al.save_loaded_asset(m,only_if_is_dirty=False)
str(len(fertig))
```

### 7.6 Wind-MetaSound mit drei Stärken

```python
import unreal
al=unreal.EditorAssetLibrary; Z='/Game/See/Klang'
B=unreal.get_engine_subsystem(unreal.MetaSoundBuilderSubsystem); ED=unreal.get_editor_subsystem(unreal.MetaSoundEditorSubsystem)
def gut(r,was):
    if r!=unreal.MetaSoundBuilderResult.SUCCEEDED: raise RuntimeError('MetaSound: '+was)
def knoten(ns,name,var):
    h,r=b.add_node_by_class_name(unreal.MetasoundFrontendClassName(namespace=ns,name=name,variant=var)); gut(r,name); return h
def ein(k,n): h,r=b.find_node_input_by_name(k,n); gut(r,n); return h
def aus(k,n): h,r=b.find_node_output_by_name(k,n); gut(r,n); return h
def draht(a,z): gut(b.connect_nodes(a,z),'Verbindung')
def erste(kat):
    l=al.list_assets(f'{Z}/{kat}',recursive=False)
    if not l: raise Exception('keine Datei in '+kat)
    return unreal.load_asset(l[0])

if al.does_asset_exist(f'{Z}/MS/MS_Wind'): raise Exception('MS_Wind gibt es schon')
b,on_play,_,ausgang,r=B.create_source_builder('MSB_Wind',output_format=unreal.MetaSoundOutputAudioFormat.MONO,is_one_shot=False); gut(r,'Builder')
summe=None
for stufe in ('Leise','Mittel','Sturm'):
    g,r=b.add_graph_input_node('G_'+stufe,'Float',B.create_float_meta_sound_literal(1.0 if stufe=='Leise' else 0.0)[0]); gut(r,stufe)
    p=knoten('UE','Wave Player','Mono')
    draht(on_play,ein(p,'Play'))
    gut(b.set_node_input_default(ein(p,'Wave Asset'),B.create_object_meta_sound_literal(erste('Schleife_Wind_'+stufe))),'Wave')
    gut(b.set_node_input_default(ein(p,'Loop'),B.create_bool_meta_sound_literal(True)[0]),'Loop')
    m=knoten('UE','Multiply','Audio by Float')
    draht(aus(p,'Out Mono'),ein(m,'PrimaryOperand')); draht(g,ein(m,'AdditionalOperands'))
    if summe is None: summe=aus(m,'Out')
    else:
        s=knoten('UE','Add','Audio'); draht(summe,ein(s,'PrimaryOperand')); draht(aus(m,'Out'),ein(s,'AdditionalOperands')); summe=aus(s,'Out')
draht(summe,ausgang[0])
ms,r=ED.build_to_asset(b,'Klangwelt','MS_Wind',Z+'/MS'); gut(r,'Speichern')
ms.set_editor_property('sound_submix_object',unreal.load_asset(f'{Z}/SM_Welt'))
ms.set_editor_property('virtualization_mode',unreal.VirtualizationMode.PLAY_WHEN_SILENT)
al.save_loaded_asset(ms,only_if_is_dirty=False)
'MS_Wind gebaut'
```

### 7.7 Uferpunkte und Waldzellen vorberechnen (numpy/scipy)

```python
import json, numpy as np
from PIL import Image; Image.MAX_IMAGE_PIXELS=None
from scipy import ndimage as nd
G='<PROJEKT>/Material/Geodaten/'
w=np.asarray(Image.open(G+'ue_wassermaske.png'))>0; H,W=w.shape; X0=-(W-1); Y0=-(H-1)   # Weltkoordinate der Rasterecke in m, anpassen
ys,xs=np.nonzero(w & ~nd.binary_erosion(w)); ux=X0+2*xs; uy=Y0+2*ys
def zellen(x,y,g):
    _,i,n=np.unique(np.floor(x/g)*100000+np.floor(y/g),return_inverse=True,return_counts=True)
    return np.bincount(i,x)/n, np.bincount(i,y)/n, i, n
x,y,_,_=zellen(ux,uy,30)
ufer=[[int(a*100),int(c*100),20] for a,c in zip(x,y)]
A=np.fromfile(G+'wald.bin','float32').reshape(-1,6); V=A[np.fromfile(G+'wald_rang.bin','float32')<1]
d=nd.distance_transform_edt(~w)*2
vx,vy=V[:,0]/100,V[:,1]/100
nah=d[((vy-Y0)/2).astype(int).clip(0,H-1),((vx-X0)/2).astype(int).clip(0,W-1)]<150
x,y,i,n=zellen(vx[nah],vy[nah],120); z=np.bincount(i,V[nah,2])/n
wald=[[int(a*100),int(c*100),int(h+600)] for a,c,h,k in zip(x,y,z,n) if k>=40]
json.dump({'ufer':ufer,'wald':wald},open(G+'klang_punkte.json','w'))
print(len(ufer),'Uferpunkte',len(wald),'Waldzellen')
```

### 7.8 Laufzeitschleife im Editor-Spielmodus (Prototyp ohne Blueprint)

Einmal ausführen, dann „Spielen“. Erneut ausführen ersetzt die alte Schleife. Für ein gepacktes Spiel als Blueprint oder C++ nachbauen.

```python
import unreal, json, math, random, builtins
Z='/Game/See/Klang'; al=unreal.EditorAssetLibrary
ZUSTAND='<PROJEKT>/Regler/zustand.json'; PUNKTE='<PROJEKT>/Material/Geodaten/klang_punkte.json'
def lade(p): return unreal.load_asset(p) if al.does_asset_exist(p) else None
def alle(kat): return [unreal.load_asset(p) for p in al.list_assets(f'{Z}/{kat}',recursive=False)]

ARTEN=('Granit','NasserFels','Moos','Waldboden','Nadeln','Zweige','Gras','Schotter','Wasser','Holz')
SCHRITT={n:lade(f'{Z}/Cues/SC_Schritt_{n}') for n in ARTEN}
PM={'PM_Granit':'Granit','PM_Moos':'Moos','PM_Waldboden':'Waldboden','PM_Nadeln':'Nadeln','PM_Gras':'Gras',
    'PM_Schotter':'Schotter','PM_Holz':'Holz','PM_Seegrund':'Schotter'}
# Rufe je Minute nach Stunden (Annahme, nach Gehör nachstellen)
VOEGEL={'Buchfink':((3,10,4),(10,20,1.5),(20,22,1)), 'Fitis':((3,10,3),(10,20,1.5)),
        'Kuckuck':((3,8,1.2),(8,20,.3),(20,23,.8)), 'Singdrossel':((2,6,1.5),(19,23,1.5)),
        'Waldkauz':((22,24,.3),(0,3,.3)), 'Prachttaucher':((2,6,.3),(20,24,.3),(0,2,.15)),
        'Muecke':((19,24,1.5),(2,5,1))}
RUFE={n:alle('Ruf_'+n) for n in VOEGEL}
SUBMIX=lade(f'{Z}/SM_Welt'); FILTER=lade(f'{Z}/SFX_Unterwasser')
ATT={n:lade(f'{Z}/{n}') for n in ('SA_Ufer','SA_Baum','SA_Vogel','SA_Schritt')}
UFER=(alle('Schleife_Ufer') or [None])[0]; WIND=lade(f'{Z}/MS/MS_Wind'); TAUCHEN=(alle('Schleife_Unterwasser') or [None])[0]
try: P=json.load(open(PUNKTE))
except Exception: P={'ufer':[],'wald':[]}
S={'letzt':None,'weg':0.0,'uhr':0.0,'regler':{},'unter':False,'pool':{},'uw':None}

def regler():
    basis={'uhrzeit':19.0,'wind':60,'regen':0}
    try: basis.update(json.load(open(ZUSTAND,encoding='utf-8')))
    except Exception: pass
    return basis

def spiele(welt,klang,ort,laut=1.0,hoehe=1.0,att=None):
    if klang: unreal.GameplayStatics.play_sound_at_location(welt,klang,ort,unreal.Rotator(),laut,hoehe,0.0,att)

def schritt(welt,figur,pos,tempo):
    h=unreal.SystemLibrary.line_trace_single(welt,pos,pos+unreal.Vector(0,0,-250),unreal.TraceTypeQuery.TRACE_TYPE_QUERY1,True,[figur],unreal.DrawDebugTrace.NONE,True)
    if not h: return
    r=unreal.GameplayStatics.break_hit_result(h); ort=r[5]; pm=r[8]
    art=PM.get(pm.get_name() if pm else '','Waldboden')
    if ort.z<-3:
        if ort.z<-90: return                                  # tiefer: schwimmen, kein Schritt
        art='Wasser'
    elif art=='Granit' and (ort.z<20 or S['regler']['regen']>0): art='NasserFels'
    laut=min(1.0,.35+tempo/700)
    spiele(welt,SCHRITT.get(art),ort,laut,random.uniform(.93,1.07))
    if art in ('Nadeln','Waldboden') and random.random()<.18:
        spiele(welt,SCHRITT.get('Zweige'),ort,laut*.7,random.uniform(.9,1.1))

def windwerte(c,w):
    c.set_float_parameter('G_Leise',max(0.0,1-w/.5)**.5)
    c.set_float_parameter('G_Mittel',max(0.0,1-abs(w-.5)/.5)**.5)
    c.set_float_parameter('G_Sturm',max(0.0,(w-.5)/.5)**.5)

def wandern(welt,name,punkte,klang,att,anzahl,pos):
    if not klang or not punkte: return []
    nah=sorted((p for p in punkte if math.hypot(p[0],p[1])>8000),             # Spielbereich hat feste Quellen
               key=lambda p:(p[0]-pos.x)**2+(p[1]-pos.y)**2)[:anzahl]
    pool=S['pool'].setdefault(name,[])
    frei=[e for e in pool if e[1] not in nah]; belegt=[e[1] for e in pool if e[1] in nah]
    for p in nah:
        if p in belegt: continue
        ort=unreal.Vector(p[0],p[1],p[2])
        if len(pool)<anzahl:
            c=unreal.GameplayStatics.spawn_sound_at_location(welt,klang,ort,attenuation_settings=att,auto_destroy=False)
            if c: pool.append([c,p])
        elif frei:
            e=frei.pop(); e[0].set_world_location(ort,False,False); e[1]=p
    return [e[0] for e in pool]

def sekundlich(welt,figur):
    z=S['regler']=regler(); w=z['wind']/100.0; std=z['uhrzeit']; pos=figur.get_actor_location()
    G=unreal.GameplayStatics
    for a in G.get_all_actors_with_tag(welt,'klang_wind'): windwerte(a.get_component_by_class(unreal.AudioComponent),w)
    for tag,von,bis in (('klang_laub',.15,1.0),('klang_schilf',.1,1.0),('klang_ufer',.35,1.0)):
        for a in G.get_all_actors_with_tag(welt,tag): a.get_component_by_class(unreal.AudioComponent).set_volume_multiplier(von+(bis-von)*w)
    for a in G.get_all_actors_with_tag(welt,'klang_zeltregen'):
        c=a.get_component_by_class(unreal.AudioComponent)
        if z['regen']>0 and not c.is_playing(): c.play()
        elif z['regen']<=0 and c.is_playing(): c.stop()
    for c in wandern(welt,'ufer',P['ufer'],UFER,ATT['SA_Ufer'],8,pos): c.set_volume_multiplier(.35+.65*w)
    for c in wandern(welt,'wald',P['wald'],WIND,ATT['SA_Baum'],6,pos): windwerte(c,w)
    for n,fenster in VOEGEL.items():
        je_min=sum(rate for a,b,rate in fenster if a<=std<b)*(.3 if w>.75 else 1.0)
        if n=='Muecke' and w>.35: je_min=0
        if not RUFE[n] or random.random()>=je_min/60: continue
        winkel=random.uniform(0,6.283)
        if n=='Muecke': weit,hoch,att=random.uniform(40,90),60,ATT['SA_Schritt']
        elif n=='Prachttaucher': weit,hoch,att=random.uniform(15000,35000),0,ATT['SA_Vogel']
        else: weit,hoch,att=random.uniform(2500,9000),800,ATT['SA_Vogel']
        ort=pos+unreal.Vector(math.cos(winkel)*weit,math.sin(winkel)*weit,hoch)
        spiele(welt,random.choice(RUFE[n]),ort,1.0,random.uniform(.97,1.03),att)

def unterwasser(welt):
    cam=unreal.GameplayStatics.get_player_camera_manager(welt,0).get_camera_location()
    u=cam.z<-3
    if u==S['unter'] or not SUBMIX or not FILTER: return
    S['unter']=u
    if u:
        unreal.AudioMixerLibrary.set_submix_effect_chain_override(welt,SUBMIX,[FILTER],.25)
        if TAUCHEN: S['uw']=unreal.GameplayStatics.spawn_sound_2d(welt,TAUCHEN)
    else:
        unreal.AudioMixerLibrary.clear_submix_effect_chain_override(welt,SUBMIX,.25)
        if S['uw']: S['uw'].stop(); S['uw']=None

def tick(dt):
    welt=unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem).get_game_world()
    if not welt: S.update(letzt=None,weg=0.0,unter=False,pool={},uw=None); return
    figur=unreal.GameplayStatics.get_player_pawn(welt,0)
    if not figur: return
    S['uhr']+=dt
    if S['uhr']>1.0 or not S['regler']: S['uhr']=0.0; sekundlich(welt,figur)
    unterwasser(welt)
    pos=figur.get_actor_location(); alt=S['letzt']; S['letzt']=pos
    if alt is None: return
    d=math.hypot(pos.x-alt.x,pos.y-alt.y)
    bew=figur.get_component_by_class(unreal.CharacterMovementComponent)
    if d>300 or (bew and not bew.is_moving_on_ground()): S['weg']=0.0; return
    S['weg']+=d; tempo=d/max(dt,.001)
    if S['weg']>=(75 if tempo<250 else 130): S['weg']=0.0; schritt(welt,figur,pos,tempo)

def sicher(dt):
    try: tick(dt)
    except Exception as e:
        unreal.log_error(f'Klangschleife beendet: {e}'); unreal.unregister_slate_post_tick_callback(builtins._see_klang)

alt=getattr(builtins,'_see_klang',None)
if alt: unreal.unregister_slate_post_tick_callback(alt)
builtins._see_klang=unreal.register_slate_post_tick_callback(sicher)
'Klangschleife läuft'
```

Belege: `get_game_world` (`UnrealEditorSubsystem.h:53`), `register_slate_post_tick_callback` (`PySlate.cpp:247`), Parameterreihenfolge nach `GameplayStatics.h:682` [B].

### 7.9 AnimNotifies aus der Fußhöhe setzen

```python
import unreal
lib=unreal.AnimationLibrary; al=unreal.EditorAssetLibrary
klasse=unreal.load_class(None,'/Game/See/Klang/BP/AN_Schritt.AN_Schritt_C')
for p in al.list_assets('/Game/Characters/Mannequins/Anims/Unarmed',recursive=True):
    a=unreal.load_asset(p)
    if not isinstance(a,unreal.AnimSequence) or not ('Walk' in a.get_name() or 'Jog' in a.get_name()): continue
    if lib.is_valid_anim_notify_track_name(a,'Schritte'): continue          # schon erledigt
    lib.add_animation_notify_track(a,'Schritte'); L=lib.get_sequence_length(a); opt=unreal.AnimPoseEvaluationOptions(); n=120
    for fuss in ('foot_l','foot_r'):
        z=[unreal.AnimPoseExtensions.get_bone_pose(unreal.AnimPoseExtensions.get_anim_pose_at_time(a,L*i/n,opt),fuss,unreal.AnimPoseSpaces.WORLD).translation.z for i in range(n)]
        grenze=min(z)+3
        for i in range(n):
            if z[i]<grenze<=z[i-1]: lib.add_animation_notify_event(a,'Schritte',L*i/n,klasse)
    al.save_loaded_asset(a)
```

## Quellen

Links stehen in den Tabellen. Lizenzen: https://bigsoundbank.com/licenses.html, https://sonniss.com/gdc-bundle-license/. Engine-Quelltext 5.9.0: `LandscapePhysicalMaterial.cpp`, `LandscapePhysicalMaterial.usf`, `SoundFactory.cpp:170-178`, `SoundCueFactoryNew.cpp`, `MetasoundBuilderSubsystem.h`, `AudioMixerBlueprintLibrary.h:285`, `AudioSettings.h:94`.
Landscape-Physikmaterial: https://issues.unrealengine.com/issue/UE-149381, https://issues.unrealengine.com/issue/UE-62830, https://forums.unrealengine.com/t/ue5-1-landscape-physical-material-needs-to-be-rebuilt/734897
