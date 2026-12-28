# Kurzcheck: Flackern und Helligkeitspumpen in Unreal 5.4 bis 5.9 (Stand 28.12.2026)

- Erst trennen: Aufzeichnung gegen Monitor (VRR auf OLED/VA), Zwischenbilder aus, Belichtung fest, Welt anhalten, Show-Schalter einzeln.
- Pumpen: Belichtungsgrenzen eng oder Zielwert im Code bremsen (Min = Max hat keine Trägheit). `show VisualizeHDR`.
- Gewitter: Blitze selten (höchstens 3 je Sekunde), ohne Schatten und indirektes Licht, Option zum Abschwächen. Himmelslicht-Echtzeitaufnahme läuft über viele Bilder (`FreezeAfterCycles 2` als Probe). Wolkenschattenkarte hat ab Werk keine zeitliche Glättung.
- Schatten: Seitenvorrat (`r.Shadow.Virtual.Stats 1`), Sonne ab 5.7 `UseReceiverMaskDirectional 0`, `Clipmap.ZRangeScale 100`, Contact Shadows prüfen, Sonne stetig oder selten drehen.
- Lampen (Spot/Punkt) über WPO-Bäumen verwerfen den ganzen Schattenspeicher (UE-349990): Scheinwerfer ohne Schatten.
- Kanten: `show VisualizeReprojection`; verschobene Instanzen brauchen Vorbild-Transformationen.
- DLSS-G mit HDR: nur HDR10 (`r.HDR.Display.OutputDevice` 3 oder 4), scRGB wird nicht unterstützt.
- Effekt-Materialien, die Tiefe lesen, vor die zeitliche Glättung legen.

Volltext: `unreal-flackern-und-flimmern.md`
