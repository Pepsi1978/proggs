# Speisepilze in südskandinavischen Waldwelten setzen (Stand 28.12.2026)

Für Spiele und 3D-Welten. „gemessen“ = Zählung oder Funddaten, „Schätzung“ = Arbeitsvorgabe.

## Zahlen

| Art | Spitze | Trupps/ha passender Wald (Schätzung) | Fruchtkörper je Fundmeldung: Median / 75 % / 90 % (gemessen) |
|---|---|---|---|
| Pfifferling | Aug bis Mitte Sep | 8 | 4 / 12 / 30 |
| Steinpilz | Ende Aug bis Mitte Sep | 6 | 1 / 2 / 6 |
| Marone | Sep | 5 | 1 / 2 / 5 |
| Trompetenpfifferling | Sep bis Okt | 12 | 15 / 50 / 100 |

- Steinpilzertrag Ostfinnland, Fichte: 5,4 kg/ha/Jahr (gemessen, Tahvanainen 2020, DOI 10.14214/df.291).
- Halbmonat 16.–31.7. trägt erst 8 % (Steinpilz), 5 % (Marone), 12 % (Pfifferling) der Jahresfunde.
- Jahresfaktor 0,3 (Dürre) bis 2.

## Setzregeln, die echt wirken

1. Stark klumpen: 10 % der passenden Fläche Dichte ×4, 30 % ×1,5, Rest ×0,15. Die Mehrheit der 50×50-m-Felder bleibt je Art leer.
2. Nie: nasses Moor, nackter Fels, gedüngte Wiese, Hof, frischer Kahlschlag, dichtes Jungholz.
3. Bevorzugt: Wegböschungen, Waldränder, moosiger Fichten- und Birkenwald.
4. Alle Pilzarten zusammen (Schätzung): leere 10×10-m-Felder Juli 80 %, Aug 60 %, Sep 50 %.
5. Speisepilze bleiben besonders, wenn sie im Spätsommer nur 10 bis 25 % aller sichtbaren Gruppen stellen.

## Wie man solche Zahlen holt (ohne Feldarbeit)

- GBIF-Schnittstelle: `occurrence/search?taxonKey=…&decimalLatitude=a,b&decimalLongitude=c,d&limit=0&facet=month` (oder `startDayOfYear`, `year`, `speciesKey`).
- Truppgrößen: schwedische Meldungen (Datensatz Artportalen) mit `organismQuantityType=fruit-bodies`.
- Verzerrung beachten: Seltenes wird öfter gemeldet als Alltägliches.

## Fallen

- Fab: Die Suchergebnisse nennen das NoAI-Kennzeichen nicht; je Angebot `fab.com/i/listings/<uid>` → `isAiForbidden` prüfen (im Browser auf fab.com). Viele Pilz-Scans sind NoAI. Megascans hat Röhrlinge und Stäublinge, keinen Pfifferling.
- Wikimedia-Suche antwortet oft „too busy“; Kategorienabfrage (`generator=categorymembers`) geht trotzdem.
- jukuri.luke.fi und research.fs.usda.gov sperren automatische Abrufe.
