# Bug-Almanach: Zwischenbilder (Frame Generation) mit DLSS, FSR und XeSS in Unreal 5
Stand 01.01.2027, 21:21 Uhr · Gegenstück: best-practices/gaming/frame-generation-alle-karten.md. Gelesen, nicht selbst erlebt, außer wo es steht.

## Kurzcheck
Zwei Anbieter zugleich = Abstürze und wirkungslose Technik · vor Auflösungswechsel ausschalten · exklusives Vollbild meiden · RTX 3070 mit XeSS auf dunkles Flackern prüfen · HDR zuletzt.

| Nr. | Symptom | Ursache | Fassung | Abhilfe | Quelle |
|---|---|---|---|---|---|
| 1 | Falsche Technik aktiv oder FG wirkungslos | mehrere Swapchain-Anbieter, der erste oder zufällige gewinnt | UE 5.6, 2024 bis 12/2025 | nur einen Anbieter laden, Neustart beim Wechsel | XeSSUnrealPlugin Issue 28; Unreal-Forum 2692628, 1950787 |
| 2 | Absturz beim Wechsel XeSS-FG auf DLSS-FG im Lauf | gemeinsame Swapchain, Reflex | UE 5.6 | Neustart | XeSSUnrealPlugin Issue 24 |
| 3 | Dunkles Flackern in Bewegung auf RTX 2060 und RTX 3070 | ungeklärt, Lumen mit Software-Strahlen | XeSS 2.1.1, 26.08.2025, offen | FG aus; neue Fassung prüfen | XeSSUnrealPlugin Issue 24 |
| 4 | Absturz beim Einschalten von HDR | XeSS-FG hält den Bildpuffer | Plugin 3.2.0, UE 5.8.3, offen | keine bestätigte; Swapchain-Übernahme aus testen | XeSSUnrealPlugin Issue 49 |
| 5 | Absturz bei Auflösungs- oder Fensterwechsel (ResizeBuffers) | FG-Haken bleibt aktiv, auch bei ausgeschalteter FG | UE 5.6 bis 5.8, 2026 | FG vorher aus; ungenutzte Anbieter ganz abschalten | NVIDIA-Forum 359208; Unreal-Forum 2702646 |
| 6 | Absturz beim Beenden | Latenzmarken von Streamline nach dem Abbau | UE 5.7.1, DLSS 8.4.0 mit XeSS 2.3.0 | Reset in ShutdownModule (Nutzer-Fix) | NVIDIA-Forum 357654 |
| 7 | XeLL wirkt nicht | Engine-Fehler | UE 5.8.0, 5.8.1 | ab UE 5.8.2 | XeSSUnrealPlugin |
| 8 | FG bleibt im exklusiven Vollbild aus | nicht unterstützt | XeSS-FG alle | randloses Fenster | XeSS-FG-Anleitung |
| 9 | „Get Default DLSS-FG Mode“ liefert auf RTX 50 „Off“ | Prüft nur Auto, obwohl Dynamisch geht (Quelltext gelesen) | DLSS-Plugin 8.9.1 | selbst wählen: Dynamisch, sonst Auto, sonst Aus | StreamlineLibraryDLSSG.cpp:338 |
| 10 | Logik in Anzeigen läuft je Bild doppelt | FSR „Slate Redraw“ ruft NativeTick zweimal | FSR-Plugin 4.1.2 | UIMode 1 oder Ticks absichern | gpuopen.com/learn/ue-fsr |
| 11 | Ungleiche Bildabstände auf RX 9000 | Taktung | FSR-FG bis 3.1.5, Treiber vor 26.10.1 | FSR-FG ab 3.1.6, Treiber ab 26.10.1 | Club386, 28.10.2026 |
| 12 | fps-Zähler zeigt keinen Zuwachs | stat FPS zählt erzeugte Bilder nicht | alle | stat XeFG, Messwerkzeug von außen | XeSSUnrealPlugin |
