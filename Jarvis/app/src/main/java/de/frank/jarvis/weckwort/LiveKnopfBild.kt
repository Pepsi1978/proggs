package de.frank.jarvis.weckwort

/**
 * Findet Claudes Live-Knopf auf einem Bildschirmfoto: ein gefüllter Kreis mit senkrechten Strichen darin, dunkel: weiß mit
 * schwarzen Strichen, hell: schwarz mit weißen Strichen. Lage, Bildschirm, Ausrichtung und Tastatur spielen keine Rolle,
 * gesucht wird im ganzen Fenster. Andere runde Knöpfe (Plus, Kreuz, Senden-Pfeil, Quadrat, drei Punkte) haben keine Striche.
 */
internal object LiveKnopfBild {
    class Treffer(val x: Int, val y: Int, val durchmesser: Int)

    /**
     * [pixel] zeilenweise als ARGB; [dichte] = Bildpunkte je dp in genau diesem Bild. Bei mehreren Treffern der unterste, dann der
     * rechte. [erlaubt] grenzt die Stelle ein: Profilkreise mit Initialen wie „M“ sehen dem Knopf sonst zu ähnlich.
     */
    fun suche(pixel: IntArray, breite: Int, hoehe: Int, dichte: Float, erlaubt: (Int, Int) -> Boolean = { _, _ -> true }): Treffer? {
        if (breite <= 0 || hoehe <= 0 || pixel.size < breite * hoehe) return null
        return listOf(true, false).flatMap { hell -> kreise(pixel, breite, hoehe, dichte, hell) }
            .filter { erlaubt(it.x, it.y) }
            .maxWithOrNull(compareBy({ it.y / (8 * dichte).toInt().coerceAtLeast(1) }, { it.x }))
    }

    private fun kreise(pixel: IntArray, breite: Int, hoehe: Int, dichte: Float, hell: Boolean): List<Treffer> {
        val maske = BooleanArray(breite * hoehe) { knopffarbe(pixel[it], hell) }
        val besucht = BooleanArray(maske.size)
        val stapel = IntArray(maske.size)
        val treffer = ArrayList<Treffer>()
        val kleinst = KLEINST_DP * dichte
        val groesst = GROESST_DP * dichte
        for (start in maske.indices) {
            if (!maske[start] || besucht[start]) continue
            var hoch = 0
            stapel[hoch++] = start
            besucht[start] = true
            var links = breite; var rechts = -1; var oben = hoehe; var unten = -1; var flaeche = 0
            while (hoch > 0) {
                val p = stapel[--hoch]
                val x = p % breite; val y = p / breite
                flaeche++
                if (x < links) links = x
                if (x > rechts) rechts = x
                if (y < oben) oben = y
                if (y > unten) unten = y
                if (x > 0 && maske[p - 1] && !besucht[p - 1]) { besucht[p - 1] = true; stapel[hoch++] = p - 1 }
                if (x < breite - 1 && maske[p + 1] && !besucht[p + 1]) { besucht[p + 1] = true; stapel[hoch++] = p + 1 }
                if (y > 0 && maske[p - breite] && !besucht[p - breite]) { besucht[p - breite] = true; stapel[hoch++] = p - breite }
                if (y < hoehe - 1 && maske[p + breite] && !besucht[p + breite]) { besucht[p + breite] = true; stapel[hoch++] = p + breite }
            }
            val b = rechts - links + 1
            val h = unten - oben + 1
            if (b < kleinst || b > groesst || h < kleinst || h > groesst || kotlin.math.abs(b - h) > 0.12f * maxOf(b, h)) continue
            // Ein voller Kreis füllt 79 % seines Rechtecks, die Striche nehmen etwas davon weg; ein Quadrat füllt 100 %.
            if (flaeche.toFloat() / (b * h) !in 0.55f..0.82f) continue
            if (striche(maske, breite, links, oben, b, h, dichte)) treffer.add(Treffer(links + b / 2, oben + h / 2, maxOf(b, h)))
        }
        return treffer
    }

    /** In der Mitte mindestens drei schmale Striche nebeneinander, der höchste deutlich höher als breit, oben und unten im Kreis nichts. */
    private fun striche(maske: BooleanArray, breite: Int, links: Int, oben: Int, b: Int, h: Int, dichte: Float): Boolean {
        val mitte = oben + h / 2
        val von = links + (b * 0.12f).toInt()
        val bis = links + (b * 0.88f).toInt()
        var anzahl = 0
        var hoechster = 0
        var x = von
        while (x <= bis) {
            if (maske[mitte * breite + x]) { x++; continue }
            val beginn = x
            while (x <= bis && !maske[mitte * breite + x]) x++
            val dicke = x - beginn
            if (dicke > STRICH_DP * dichte) return false
            anzahl++
            val spalte = beginn + dicke / 2
            var o = mitte
            while (o > oben && !maske[(o - 1) * breite + spalte]) o--
            var u = mitte
            while (u < oben + h - 1 && !maske[(u + 1) * breite + spalte]) u++
            // Reicht ein Strich bis zum Rand, ist es kein Zeichen in einem Kreis.
            if (o <= oben + h * 0.08f || u >= oben + h * 0.92f) return false
            hoechster = maxOf(hoechster, u - o + 1)
        }
        return anzahl in 3..7 && hoechster >= HOCH_DP * dichte
    }

    private fun knopffarbe(farbe: Int, hell: Boolean): Boolean {
        val r = farbe shr 16 and 255; val g = farbe shr 8 and 255; val b = farbe and 255
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        return if (hell) min >= 190 && max - min <= 40 else max <= 75 && max - min <= 40
    }

    private const val KLEINST_DP = 28f
    private const val GROESST_DP = 60f
    private const val STRICH_DP = 5f
    private const val HOCH_DP = 7f
}
