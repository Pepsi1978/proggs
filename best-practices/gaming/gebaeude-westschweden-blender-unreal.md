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
## Zweite Fassung nach Fotos (selbst gebaut, Stand 25.12.2026 20:55)

Woran das Auge ein echtes schwedisches Waldhaus erkennt und woran das erste Modell scheiterte:

| Merkmal | Echt (Maß) | Bisher bei uns falsch |
|---|---|---|
| Baukörper | einfacher, schmaler Kasten 9 bis 14 m lang, 6,5 bis 8 m tief; Wandhöhe ab Sockel 2,7 m (Stuga), 3,5 bis 3,9 m (anderthalb Geschosse, kleine liegende Fenster unter der Traufe), 4,8 bis 5,2 m (zwei Geschosse, meist nur Falunrot) | Häuser zu breit und zu hoch gegiebelt, dadurch Spielzeugform |
| Dachneigung | Wohnhäuser 35 bis 45 Grad, 1940er 45 bis 50, 1970er 14 bis 22; Mansarddach häufig (1910 bis 1930) | nur ein Dachtyp |
| Dachüberstand | Traufe 30 bis 45 cm mit sichtbaren Sparrenköpfen und Brettern, Giebel 25 bis 40 cm | stimmt grob, aber ohne Tiefe |
| Ortgang | zwei Bretter übereinander (unten 12 bis 17 cm, oben 7 cm vorspringend), Ziegel enden daneben, oft Blechkante | ein glattes Brett |
| Schalung | Bretter 15 bis 20 cm mit 4,5 bis 6 cm breiten Deckleisten; jede Leiste wirft einen deutlichen Schatten, das gibt der Wand die senkrechten dunklen Linien; auf halber Höhe oft waagrechter Stoß mit Wasserbrett | Weiß glatt gespundet: wirkt wie Papier |
| Ecken | weiße Eckbretter 12 bis 15 cm, bei Weiß auch wandfarben oder abgesetzt (dunkelgrün, rot, grau) | in Ordnung |
| Fenster | zwei Flügel, je Flügel 1 x 2, 1 x 3 oder 2 x 2 über großer Scheibe; Rahmenaußenmaß 1,0 bis 1,2 x 1,2 bis 1,5 m, unter der Traufe 0,8 x 0,5 m; Mittelstück mit beiden Flügeln 12 bis 14 cm breit | Mittelteil zu dünn, Scheiben ohne Inhalt |
| Glas | jede Scheibe steht minimal anders: Himmel, Bäume und Dunkel springen von Scheibe zu Scheibe; dahinter fast immer weiße geraffte Vorhänge am Rand, Pelargonien oder kleine Lampe auf der Bank | schwarze oder weiße Platte, Schabrackenkante wie Zähne |
| Bekleidung | Bretter 9,5 bis 12 cm, unten Brett mit Tropfkante, oben Abdeckbrett 6 bis 8 cm vorstehend; bei Weiß häufig farbig (grün, rot, grau) | zu glatt, ohne Schatten |
| Sockel | Stuga: lose Feldsteine 10 bis 30 cm; Wohnhaus ab 1900: Granitquader oder Putz 40 bis 80 cm, mit Gittern; Gras und Stauden wachsen bis an die Wand | Kante im Rasen, nackt |
| Farbe | Falunrot dunkel und fleckig (Mittel sRGB 110/45/38), unter der Traufe dunkler, Südseite heller und rosig; Weiß im Schatten blaugrau, unten grünlich; Gelb gebrochen (205/175/110) | zu hell, zu gleichmäßig |
| Dachdeckung | zweikuppige Ziegel, dunkel verwittert, Moosstreifen; Schiefer graugrün; schwarze Betonsteine; Pappe | Muster gut, zu sauber |
| Schornstein | gemauert mit Kragen oder weiß verputzt, 50 bis 70 cm, mittig am First; schwarze Blechhaube | gut, Haube fehlt |
| Eingang | Vordach auf Pfosten oder kleine Veranda mit Sägewerk, Holz- oder Betontreppe | zu glatt |
| Drumherum | Antenne, Leiter an der Wand, Fallrohr, Hauslampe, Zählerkasten, weiße Plastikstühle, Bank, Blumentöpfe, Flieder, alter Apfelbaum, Fahnenmast, Kiesweg mit Grasmitte | leerer Rasen |

Gelernt beim Nachbauen:

- Unreal spiegelt beim FBX-Einlesen die V-Richtung jeder UV-Lage (V = 1 - V). Wer in UV Maße statt Bildkoordinaten ablegt, muss das zurückrechnen, sonst stimmt die Vorschau in Blender, in Unreal aber nicht. Trick: zweiten Kennwert mit Versatz 2 ablegen, dann ist die Spiegelung am Vorzeichen erkennbar.
- Fenster wirken erst echt durch: jede Scheibe einzeln und um rund 0,3 Grad gekippt, helle geraffte Vorhänge am Rand, Dinge auf der Bank mit eigener Tiefe, sichtbare Laibung. Eine gerechnete Tafel plus Tiefenversatz im undurchsichtigen Stoff reicht dafür, ohne durchsichtige Flächen und mit Nanite.
- Bezugsvektoren im Stoff aus Weltnormale und Welt-Hochachse bilden statt aus dem Tangentenraum: unabhängig von UV-Spiegelung und Tangenten-Vorzeichen.
- Vergleich mit Drohnenbildern am Bildrand nur mit versetzter Bildebene (Kameraversatz in Blender) statt gedrehter Kamera, sonst passt die Schräglage nie.
- Haus ohne Kleinkram (Lampe, Antenne, Dachleiter, Zählerkasten, Töpfe, Stauden am Sockel, Bank) liest das Auge als Spielzeug; diese Teile kosten zusammen unter 80.000 Dreiecke.
- Falunrot aus Fotos: im Schatten sRGB rund 95/47/38, in der Sonne 165/79/65, also Grundfarbe rund 6c3025 und matt. Gelbes Haus im Video 200/182/135.
- Cycles liefert in OSL den Blickvektor I vom Punkt zur Kamera; bei selbst gerechneter Tiefe die Richtung über das Skalarprodukt mit der Normale prüfen.

