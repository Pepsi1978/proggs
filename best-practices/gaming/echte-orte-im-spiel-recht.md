# Echte Orte in einem Spiel nachbilden: Rechtslage als Sachstand

**Stand:** 26.12.2026 · **Anker:** Entwickler in Deutschland, Vorbild Schweden/Norwegen, Vertrieb weltweit über Steam · **Kein Rechtsrat**, vor einem Verkauf anwaltlich klären. Kennzeichen: [S] Gesetz oder Urteil selbst gelesen · [W] wahrscheinlich · [?] ungeklärt.

## Kurzcheck
1. Private Nutzung auf dem eigenen Rechner ist etwas anderes als Veröffentlichen. Alles Folgende gilt ab der Weitergabe.
2. **Orts- und Gewässernamen** sind unkritisch, **Marken, Ladenketten, Logos, Wappen, echte Automodelle, Kennzeichen und Namen** vor einem Verkauf ersetzen. [W]
3. **Gewöhnliche Wohnhäuser** haben meist keinen Urheberschutz, besondere Bauwerke (Kirchen, moderne Architektur, Kunst) können ihn haben. Die deutsche Panoramafreiheit (§ 59 UrhG) deckt 3D-Modelle wahrscheinlich nicht. [W]
4. **Erkennbare Privatgrundstücke** verfremden: LG Frankfurt untersagte am 24.09.2026 eine 3D-Darstellung eines Grundstücks (nicht rechtskräftig). [W]
5. **Schweden verlangt für die Verbreitung von Material aus der Luft eine Genehmigung** (spridningstillstånd, Lag 2016:319 § 9): Luft- und Drohnenaufnahmen und daraus gewonnene Zusammenstellungen, laut Behörde auch Höhendaten und 3D-Modelle. Verstoß ist strafbar. [S] Ob Gelände aus frei veröffentlichten Behördendaten darunter fällt: [?], bei der Behörde anfragen.
6. **OpenStreetMap (ODbL):** Wer Geometrie verändert und das Ergebnis vertreibt, muss die geänderten Daten sehr wahrscheinlich anbieten. Immer Namensnennung. [W]
7. **Lantmäteriet und Kartverket:** kommerziell nutzbar unter CC BY 4.0 mit Namensnennung. [S]

## Vorgehen, das später viel Arbeit spart
- Von Anfang an ein Herkunftsregister je Datenebene führen: Quelle, Lizenz, Pflichtangabe, verändert ja/nein. Daraus den Text für die Danksagung erzeugen.
- OSM-Geometrie in einer eigenen Ebene halten und Änderungen als GeoJSON ausgeben können.
- Häuser aus Typbausteinen mit abweichenden Farben und Anordnungen statt als Abbild einzelner Grundstücke.
- Alle Namen (Orte, Schilder, Läden) aus EINER Tabelle lesen, damit sie sich an einer Stelle austauschen lassen.
- Vor der Veröffentlichung von Bildern oder Videos aus schwedischem Luftmaterial die Genehmigungspflicht und die Ausnahmen (LMFS 2016:1) prüfen.

## Unterschiede je Land (Bauwerke zeigen)
- **Schweden:** Upphovsrättslagen § 24 erlaubt das Abbilden von Gebäuden; Högsta domstolen begrenzte 2016 (NJA 2016 s. 212) das öffentliche Bereitstellen von Bildern von Kunstwerken im Freien in einer offenen Datenbank. [S]
- **Norwegen:** Åndsverkloven § 31, keine Entscheidung zu 3D-Modellen gefunden. [?]
- **Deutschland:** § 59 UrhG nennt Malerei, Grafik, Lichtbild und Film; 3D ist nicht genannt. [S] Für den Verkauf in Deutschland gilt deutsches Recht auch für ausländische Bauten. [S]
- Frankreich, China und weitere Märkte: nicht geprüft.

## Fallen bei der Recherche
- Suchzusammenfassungen kehrten die Aussage eines Urteils um. Jede Urteilsaussage am Primärtext gegenlesen.

## Quellen
- https://lagen.nu/2016:319 · https://www.lantmateriet.se/spridningstillstand/ · https://www.lantmateriet.se/sv/spridningstillstand/undantag/
- https://lagen.nu/1960:729 · https://lagen.nu/dom/nja/2016s212 · https://lovdata.no/dokument/NL/lov/2018-06-15-40
- https://www.gesetze-im-internet.de/urhg/__59.html · https://lexetius.com/2003,2286
- https://www.kartverket.no/en/api-and-data/terms-of-use
