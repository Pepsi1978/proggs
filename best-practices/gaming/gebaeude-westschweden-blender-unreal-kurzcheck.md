# Kurzcheck: Gebäude: Häuser in Westschweden bauen (Blender, Unreal) (Stand 25.12.2026 17:52)
- **Häufigster Haustyp:** „Westschwedisches Doppelhaus“, anderthalb Geschosse, Fenster in den Giebeln, kleine Fenster unter der Traufe, oft Zwerchgiebel und Glasveranda.
- **Schalung senkrecht mit Deckleisten,** Nebengebäude rau und ohne Leisten. Eckbretter 22 mm dick, 120 bis 145 mm breit.
- **Farben:** Falunrot mit weißen Kanten, daneben Weiß und Gelb in Ölfarbe mit dunkleren Fenstern.
- **Dächer:** zweikuppige Ziegel (deckt 240 x 375 mm), Schiefer an älteren Wohnhäusern, Wellplatten auf Scheunen.
- **Flächentexturen plus eine Maske je Haus** statt alles einzeln zu backen.
- **Echte Geometrie je Brett und Ziegel,** mit eigenem Texturversatz über eine dritte UV-Lage.
- **Glas undurchsichtig mit gerechnetem Raum:** läuft mit Nanite.
- **Sockel 3 m tief,** damit am Hang nichts schwebt.
- **Bildmaße nur mit gerechneter Kamera** ableiten, am Rand sonst 20 % falsch.

Gegenstück Bugs: `bugs/gaming/unreal-engine.md`. Verwandt: `gelaende-geodaten-und-photogrammetrie.md`, `unreal-weltbau-leistung-und-stabilitaet.md`, `fab-megascans-und-freie-inhalte.md`.
Volltext: `gebaeude-westschweden-blender-unreal.md`
- Haus wirkt wie Spielzeug → Kleinkram (Lampe, Antenne, Dachleiter, Töpfe, Stauden, Bank), Fenster mit Laibung, Vorhängen und je Scheibe gekippt (0,3 Grad); Unreal spiegelt V beim FBX-Einlesen.
