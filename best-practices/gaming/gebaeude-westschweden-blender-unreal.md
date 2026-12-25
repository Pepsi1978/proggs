# Gebäude: Häuser in Westschweden bauen (Blender, Unreal)

**Stand:** 25.12.2026 17:52 · **Gültig für:** Wohnhäuser, Scheunen und Nebengebäude in Westschweden und am norwegischen Rand; Blender 4/5 nach Unreal Engine 5.9.0. Modelle in Blender geprüft

## Kurzcheck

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

**Herkunft:** amtliche Bestandsaufnahmen, Herstellerangaben, Drohnenbilder. Angesehen, nichts daraus übernommen.

## 1. Bauweise (Grundlage der Modelle)

| Bauteil | Befund | Quelle |
|---|---|---|
| Haustyp | „Westschwedisches Doppelhaus“: anderthalb Geschosse mit erhöhter Wand, Fenster in den Giebeln und kleine Fenster unter der Traufe, oft großer Zwerchgiebel und Glasveranda; in der Gegend nach 1870 fast ausschließlich so gebaut | Länsstyrelsen 2008:85, S. 45 bis 48 |
| Schalung | senkrecht mit Deckleisten, an Wohnhäusern schmale profilierte Leisten, an älteren breite; Nebengebäude glatte raue Bretter ohne Leisten; vereinzelt waagrecht oder gespundet | ebenda S. 60, Einzelhöfe; kommunale Bestandsaufnahme 2013 |
| Farbe | Falunrot, daneben helle Ölfarben (weiß, gelb) mit dunkleren Fenstern in Englischrot, Ocker oder Grün | ebenda S. 62 |
| Dach | einkuppige Ziegel vor 1900, zweikuppige danach, Schiefer häufig auf Wohnhäusern, Wellplatten (Eternit) auf Scheunen, Betonsteine ab Mitte 20. Jh., Dachpappe | ebenda S. 61, 62 |
| Eckbrett | 22 mm dick, 120 bis 145 mm breit | Svenskt Trä, Lathunden Träradhuset 2018 |
| Ziegelmaß | zweikuppig 420 x 266 mm, deckt 240 x 375 mm, Aufbau 60 mm; Betonstein Lattenabstand 310 bis 375 mm | Monier T11, Benders |
| Fenster | zwei Flügel mit je drei Scheiben (19. Jh.), ab 1900 größere Scheiben mit Oberlicht | Riksantikvarieämbetet, Upplandsmuseet |
| 1970er Haus | weißer Kalksandstein („Mexitegel“), dunkle Holzflächen, Betonsteine, eingezogene Balkone | Strängnäs Kulturmiljöprogram, Kiruna 1960-tal |

## 2. Häuser in Blender rechnen lassen

- **Flächentexturen plus Hausmaske:** Zehn nahtlose 4K-Oberflächen (Holz, Ziegel, Schiefer, Putz ...) für alle Häuser, dazu je Haus eine Maske (Rot Regenfahnen und Schmutz, Grün Moos, Blau Abnutzung). Scharf aus der Nähe (20 Punkte je cm), rund 20 s Rechenzeit je Haus, Farbvarianten ohne neue Texturen.
- **Jedes Brett, jede Leiste, jeder Dachziegel ist echte Geometrie** mit eigenem Texturversatz: keine Wiederholungen, mit Nanite bezahlbar (50 bis 400 Tausend Dreiecke je Haus).
- **Zufallswerte je Bauteil über eine dritte UV-Lage** mitgeben, nicht über Scheitelfarben: Deren Farbraum ist beim FBX-Import nicht sicher.
- **Undurchsichtiges Glas mit gerechnetem Raum dahinter** (Interior Mapping) spart durchsichtige Flächen und läuft mit Nanite.
- **Sockel als eigenes Netz, gut 3 m tief:** So passt dasselbe Haus an jeden Hang, ohne zu schweben.
- **Türen, Tore, Fensterflügel** als eigene Netze mit Drehpunkt am Scharnier.
- **Zwerchgiebel** dürfen das Hauptdach einfach durchdringen; nur nach außen gewölbte Grate müssen beschnitten werden.
- **Vor der FBX-Ausgabe alles in Dreiecke wandeln:** Bestimmte Vielecke ergeben in Unreal 5.9 leere Netze (siehe Bugs).

## 3. Maße aus Bildern und Karten

- **Hausmaße aus Drohnenbildern nur mit gerechneter Kamera** ableiten: Am Bildrand verzerrt das Weitwinkel Breiten um rund 20 Prozent.
- **Dorf aus Geodaten:** Grundrisse nach Länge, Breite und Nutzung wenigen Modellen zuordnen, Maßstab 0,72 bis 1,4, Eingang bergauf, sonst zur nächsten Straße. Rund 20 Modelle mit Farbvarianten reichen für 600 Gebäude.
- **Platzhalter zuerst:** maßgleiche Klötze mit demselben Ursprung wie das spätere Modell; dann genügt Austauschen.

## 4. Quellen

- [Länsstyrelsen 2008:85](https://catalog.lansstyrelsen.se/store/13/resource/2008_85)
- [Svenskt Trä, Lathunden](https://integration.svenskttra.se/siteassets/6-om-oss/publikationer/pdfer/svt_lathunden_traradhuset_2018.pdf), [Monier T11](https://www.bygghemma.se/hus-och-bygg/tak/takpannor-och-taktegel/tvakupiga-takpannor/takpanna-monier-vittinge-klassisk-t11-naturrod/p-662178), [Benders Tvilling](https://www.benders.se/globalassets/c4-assets/document/PB-SE-2017---TAK-Pannor-Tvilling-H200-LU.pdf)
- [RAÄ Fenster](https://www.raa.se/publicerat/9789172095892.pdf), [Upplandsmuseet Fenster](https://www.upplandsmuseet.se/globalassets/fonsterrenoveringensdag.pdf), [Strängnäs, jüngere Villen](https://strangnas.se/download/18.162270ba1900c77c0e05d2b5/1718701950853/23.%20BILAGA%20-%20Stadsbyggnads-%20och%20kulturmilj%C3%B6program%20-%20Yngre%20villabebyggelse.pdf)
