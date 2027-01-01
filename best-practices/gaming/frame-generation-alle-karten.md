# Zwischenbilder (Frame Generation) auf NVIDIA, AMD und Intel in einem Unreal-Spiel
Stand 01.01.2027, 21:21 Uhr · Unreal Engine 5.9, DirectX 12, Windows · recherchiert mit Claude Sonnet 5.6, GPT-6.1 Terra, GPT-6 Luna, Kimi K3.2 Flash · [B] belegt beim Hersteller, [F] Fachpresse oder Forum, [R] gerechnet, [V] vermutet. In diesem Gebiet veraltet vieles in Monaten: vor dem Einbau nachprüfen, nach der CES (ab 05.01.2027) erneut.

## Welche Karte kann was?
| Karte | DLSS-FG | Intel XeSS-FG | AMD FSR-FG |
|---|---|---|---|
| RTX 50 | 2x bis 6x, Dynamisch [B] | 2x [B] | 2x [B] |
| RTX 40 | 2x [B] | 2x [B] | 2x [B] |
| RTX 20, 30 | nein [B] | 2x, empfohlen ab RTX 3000 [B] | 2x analytisch, empfohlen ab RTX 30, ohne Support durch AMD [B] |
| RX 9000 | nein | 2x [B] | 2x mit KI, Windows 11 [B] |
| ältere Radeon | nein | 2x ab Shader Model 6.4, empfohlen ab RX 6000 [B] | 2x analytisch [B] |
| Intel Arc A und B, Core Ultra mit Arc | nein | 2x, 3x, 4x [B] | 2x analytisch (Shader Model 6.2) [V] |

## Voraussetzungen
| | DLSS-FG | XeSS-FG | FSR-FG |
|---|---|---|---|
| Windows | 10 ab 2004, 64 Bit | 10 ab 19043, 11 ab 22000 | 10 und 11; KI-Fassung nur 11 |
| HAGS (GPU-Planung) | Pflicht, Spieler darauf hinweisen | nicht genannt | nicht als Pflicht gefunden |
| Verzögerung senken | Reflex Pflicht | XeLL Pflicht; auf fremden Karten nur zusammen mit XeSS-FG; Reflex dann aus | Anti-Lag 2 nur AMD |
| Vollbild | vor Wechsel ausschalten | kein exklusives Vollbild: randlos | randlos empfohlen |
| Treiber | 2x ab 536.99, Dynamisch ab 595.41 | Intel ab 32.0.101.7029 | RX 9000: ab 26.10.1 |
| Grafikspeicher | rund 272 MB (1080p), 489 (1440p), 725 (4K) | nicht gefunden | nicht gefunden |
| Unreal 5.9 | nur Beta 8.9.1, laut NVIDIA nicht für ausgelieferte Spiele | Plugin 3.2.2 vom 11.12.2026 | Plugin 4.1.2 nur bis 5.8 |
| Lizenz | Meldung vor Verkaufsstart, Zeichen auf Startbild und im Abspann | Plugin MIT, SDK-Dateien unverändert weitergeben, Hinweise beilegen | SDK-Dateien laut AMD MIT, Plugin-Lizenz prüfen |

## Was es bringt und kostet
- Intel nennt 40 echte fps als Untergrenze und 60 als Empfehlung, AMD 60 [B]. Bei 30 bis 40 fps werden Bildfehler und Trägheit deutlich [F].
- Die Zwischenbilder kosten Rechenzeit: RTX 5090 1,5 ms, RTX 4090 1,8 ms (DLSS, 1440p, 2x) [B]; auf RTX 30 rund 2,4 bis 3,3 ms in 1440p, 6 bis 7 ms in 4K [R, F: Werte aus einem Mod]. Aus 60 echten fps werden so rund 51 [R]. Auf RTX 30 deshalb nur bis 1440p empfehlen.
- Die Steuerung folgt den echten Bildern. Angezeigte fps nie als echte fps ausgeben.

## Einbau in ein Spiel mit mehreren Anbietern
1. Technik („Aus, DLSS, FSR, XeSS“) getrennt von der Hochrechnung wählen lassen. FSR- und XeSS-Zwischenbilder dürfen mit DLSS-Hochrechnung laufen (AMD erlaubt es ausdrücklich).
2. Fähigkeit je Anbieter abfragen: „Is DLSS-FG Mode Supported“ je Faktor; „Is Intel XeSS-FG Supported“ und r.XeFG.MaxInterpolatedFramesSupported. Nur Passendes zeigen.
3. Genau einen Anbieter an die Swapchain lassen, die anderen vor dem Start abschalten: r.XeFG.OverrideSwapChain=0 · r.FidelityFX.FI.OverrideSwapChainDX12=0 · r.Streamline.InitializePlugin=false.
4. Wechsel des Anbieters: Hinweis „wirkt erst nach Neustart“ mit „Jetzt neu starten“ und „Später“. An, aus und Faktor beim selben Anbieter gehen bei DLSS sofort; bei XeSS und FSR erproben.
5. Ausschalten bei Menü, Karte, Laden, Pause, Fokusverlust und vor jedem Auflösungs- oder Fensterwechsel.
6. Messen: stat FPS zählt erzeugte Bilder nicht mit, stat XeFG schon. Eigene Bildgrenzen und Bewegungsunschärfe prüfen.
7. Je Anbieter eine Filmprobe der Anzeigen und Schrift.

Quellen: NVIDIA Streamline-Anleitung (github.com/NVIDIA-RTX/Streamline) · Intel XeSS (github.com/intel/xess, github.com/GameTechDev/XeSSUnrealPlugin) · AMD (gpuopen.com/amd-fsr-framegeneration, gpuopen.com/learn/ue-fsr).
