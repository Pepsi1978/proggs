# Unreal: Kameradrohne im Spiel und Videoaufnahme aus dem laufenden Spiel (Stand 27.12.2026 11:39, Unreal 5.9.0, Windows, D3D12)

Aus zwei Recherchen und dem Quelltext der Engine. Marken: **[Q]** Engine-Quelltext, **[D]** Herstellerangabe oder Dokumentation, **[R]** gerechnet, **[E]** Einschätzung. Im Spiel gelaufen ist davon beim Schreiben noch nichts.

## Kurzcheck
Siehe `unreal-drohne-und-spielaufnahme-kurzcheck.md`. Fallen: `bugs/gaming/unreal-engine.md`, Abschnitt 28.

## 1. Werte echter Filmdrohnen
- Rund 900 g, Körper etwa 22 × 9,5 × 7 cm, Rotoren etwa 24 cm, zwei Blätter. [E, aus mehreren Datenblättern]
- Tempo bis 25 m/s, Neigung höchstens 35 Grad, Steigen und Sinken 6 bis 10 m/s, Kamera -90 bis +60 Grad, Brennweiten 24 bis 168 mm. Bremsweg im Sportmodus mindestens 30 m. [D] https://www.dji.com/mavic-4-pro/specs , https://www.dji.com/air-3s/specs
- Klang: Grundton 180 bis 200 Hz, vier leicht verstimmte Stimmen, dazu Rauschen und Motorpfeifen; im Vorwärtsflug vorn tiefer, hinten höher. [D] https://ntrs.nasa.gov/citations/20160010139 , [R]
- Lichter: links rot, rechts grün. Eigener Entwurf statt Nachbau; auffällige Merkmale bekannter Hersteller meiden.

## 2. Flug und Hindernisse
- **Nur das Tempo zum Hindernis hin begrenzen:** `v <= sqrt(2 * a * (d - d_min))`. Das Quertempo bleibt, so gleitet die Drohne vorbei, statt anzuhalten. [R]
- **Ausweichseite mindestens 1 s festhalten**, sonst zittert sie zwischen zwei Seiten.
- **Abstand in Engstellen schrumpfen lassen**, sonst hängt sie fest.
- **Glätten unabhängig von der Bildrate:** kritisch gedämpfte Feder in geschlossener Form statt `Lerp(x, Ziel, k)` je Bild. https://www.ryanjuckett.com/damped-springs/
- **Zoom über die Brennweite, multiplikativ.** Waagrechter Bildwinkel = `2 * atan(18 / f)`; 24 mm sind rund 73,7 Grad.
- Instanzierte Bäume haben oft nur in der Nähe der Figur Kollision: für die Drohne in den Stamm- und Kronendaten suchen, nicht in der Physik.
- **Was Spieler an Drohnen- und Fotomodi tadeln:** niedrige Höhengrenze, unsichtbare Wände, kurze Leine zur Figur, vergessene Einstellungen, Rand oder Zeichen in der Aufnahme. http://framedsc.com/the_photomode_wishlist.htm , https://forums.forza.net/t/photo-video-and-drone-mode/35536?page=4

## 3. Video aus dem laufenden Spiel aufnehmen
**Hauptweg:** `FSceneViewExtension::PostRenderViewFamily_RenderThread` (Bild ohne Oberfläche) → geteilte D3D11-Textur → NV12, BT.709, 16 bis 235 → Media Foundation Sink Writer mit Hardware-H.264 und AAC → fragmentiertes MP4 → nach dem Stopp verlustfrei in normales MP4 umpacken.
**Rückfall:** derselbe Schreiber, Bild über `FRHIGPUTextureReadback` (4K60 rund 2 GB/s).
- `MF_READWRITE_ENABLE_HARDWARE_TRANSFORMS` setzen, sonst kodiert der Prozessor. [D] https://learn.microsoft.com/en-us/windows/win32/medfound/mf-readwrite-enable-hardware-transforms
- D3D12 nach D3D11: `ETextureCreateFlags::Shared`, `CreateSharedHandle`, `OpenSharedResource1`, Gerät über die LUID. [Q]
- Zeitstempel aus der echten Uhr, ein Bild zurückhalten, B-Bilder aus. Schlüsselbild jede Sekunde, dann spult es sich gut.
- Fragmentiert schreiben, weil ein Absturz sonst die ganze Datei kostet. https://obsproject.com/blog/obs-studio-hybrid-mp4
- H.264 statt HEVC: HEVC braucht unter Windows eine Erweiterung.
- Abspielen im Menü: ElectraPlayer mit Protron, ersatzweise WmfMedia. [D]
- 4K60 mit 80 Mbit/s sind rund 36 GB je Stunde. [R]
- **Nicht nehmen:** AVCodecs (experimentell), AVEncoder und GameplayMediaEncoder (veraltet seit 5.4), `OnBackBufferReadyToPresent` (enthält die Oberfläche).

## 4. Modelle und Namen
Freie Modelle lassen sich ohne Anmeldung filtern: `api.sketchfab.com/v3/search?type=models&q=…&downloadable=true&license=cc0`. Erfundene Produktnamen vor einer Veröffentlichung gegen Marken und verwandte Produkte prüfen, auch wenn es das Gerät selbst nicht gibt.
