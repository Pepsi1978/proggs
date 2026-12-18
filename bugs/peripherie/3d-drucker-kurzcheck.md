# 3D-Drucker – Kurzcheck (Stand 19.11.2026)
- B1 „Filter“ ≠ HEPA: P1S/P2S/X1C/QIDI Plus4 nur Kohle → keine Partikelfilterung.
- B2 Gesättigte Kohle/undichtes Gehäuse lassen VOC durch; früh wechseln, nachlüften.
- B3 Weiches TPU nie durch AMS/QIDI Box/CFS; H2D/H2C 85A nur rechte Düse; QIDI < 95A klemmt.
- B4 TPU/PA/PC/PET-CF vor dem Druck trocknen.
- B5 CF/GF nur mit gehärteter Düse.
- B6 Kammerheizung prüfen (K2 Pro schafft 60 °C nicht; QIDI manuell setzen).
- B7 PLA in beheizter Kammer → Heat Creep; Heizung aus/Tür auf.
- B8 H2D-Verschleißteile (Lüfter, Spindelmutter) vorrätig; Prusa-Spannrolle fetten; QIDI Box meiden.
- B9 Amazon.de: 110-V-/Importlistings, „Verkauf durch“ prüfen; amazon.de per WebFetch HTTP 503.
- B10 CORE One+ Gen 2: Wiper-Position (Issue 5496) offen; Kammer nur über Bett → ABS/PC-Warping.
Volltext: bugs/peripherie/3d-drucker.md
- B11 PrusaSlicer-Kommandozeile 2.9.8: `--export-3mf` ohne Einstellungen und ohne Anordnung; Profilabfragen enden trotz Erfolg mit Fehlercode; frische Installation kennt keinen Drucker (CORE One+ = Modell `COREONE`). Lösung liegt im Skill `cad-skill`.
