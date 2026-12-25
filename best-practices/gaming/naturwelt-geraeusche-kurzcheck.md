# Kurzcheck: Naturwelt: Geräusche für Wald, See, Wetter und Schritte (Stand 25.12.2026 15:35)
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
Volltext: `naturwelt-geraeusche.md`
