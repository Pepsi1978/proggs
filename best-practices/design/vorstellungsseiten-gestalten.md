# Vorstellungsseiten gestalten (Projekt zeigen, beeindrucken, ohne Baukasten)

**Stand:** 31.12.2026 13:38 · Quellen: vier Awwwards „Site of the Day“ selbst angesehen (100yearsmonet.com, expedia.com/route66, pyzhevsky.estate, contentarchitecture.dev), dazu eigene Erfahrung an zwei Seiten (selbst erprobt in Chrome, 390 bis 1920 Pixel).

## Kurzcheck
- Ein großes Bild oder eine Bewegung je Bildschirm, riesige Schrift, wenige Worte. Keine Kachelraster aus Kennzahlen.
- Die stärkste Idee kommt aus den echten Daten des Projekts, nicht aus Effekten (hier: 1,6 Millionen Baumpositionen als WebGL-Punkte, Zoom beim Scrollen).
- Titel mit dem Bild verzahnen: Vordergrund freistellen (Farbregel plus zusammenhängende Flächen) und als zweites WebP über die Schrift legen.
- Vor dem Zeigen jede Aufnahme groß ansehen: Ordnernamen und Vorschaubilder täuschen (falsches Innenraumbild, alter Stand mit grüner Fläche).

## Technik, die sich bewährt hat
- WebGL ohne Bibliothek: x und y als uint16, Höhe als uint8, 5 Byte je Punkt; nahe Punkte zuerst, Rest gemischt, dann baut sich das Bild beim Laden gleichmäßig auf. Statisches WebP als Ersatz ohne WebGL und bei `prefers-reduced-motion`.
- Zoom über viele Größenordnungen: Maßstab exponentiell, Mittelpunkt linear in 1/Maßstab, sonst springt das Ziel aus dem Bild.
- Videos: H.264, 30 Bilder, höchstens 4,5 Mbit/s, ohne Ton, erst laden, wenn sie in die Nähe kommen. 60 Bilder mit crf 21 ergaben 48 MB für 15 Sekunden (Laub und Wasser).
- Prüfen über einen lokalen Server und das DevTools-Protokoll mit festen Scrollstellen. Ein sehr hohes Kopflos-Fenster verfälscht alles, was in vh angegeben ist.
- `file://` lädt keine Binärdaten per fetch: zum Zeigen immer `python -m http.server --bind 127.0.0.1`.
