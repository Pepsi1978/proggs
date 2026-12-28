# Kurzcheck: Spielfigur in Unreal: MetaHuman, Animation, Bewegung, Schwimmen, Kamera (Stand 25.12.2026 15:35)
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
- **Nachtrag 28.12.2026 20:53 (5.9):** GASP, Epics MetaHuman-Kleidung und die meisten Fab-Frisuren sind „NoAI“: vor Download klären, Modelltraining im KI-Werkzeug aus. UE-EULA erlaubt seit 30.10.2026 auf Wunsch Training mit UE/MetaHuman, Fab bleibt.
- **UAF, Mover, MetaHuman Crowds, Mass Animation experimentell:** AnimBP, Pose Search, Character Movement nehmen.
- **Ich-Ansicht:** `First Person` + `World Space Representation`; keine Grooms; Halsstumpf schließen, Kamera vor die Halsachse.
- **Nebenfiguren:** Animation Budget Allocator + Animation Sharing; Gang-Vielfalt über Chooser, Tempo, Stride Warping.
- **Freies Radzubehör:** Free Cycle Animation (nur Persönlich), Cycling Jersey (CC BY); Helm und Handschuhe selbst bauen.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `naturwelt-unterwasser-schwimmen-boot-fische.md`, `naturwelt-geraeusche.md` (Schritte), `unreal-boden-streu-und-wald.md` (Verschiebung), `fab-megascans-und-freie-inhalte.md` (Lizenzen).
Volltext: `spielfigur-unreal.md`
