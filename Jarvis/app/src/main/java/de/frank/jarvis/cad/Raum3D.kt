package de.frank.jarvis.cad

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Blick auf das 3D-Modell (reines Kotlin): Drehung, Zoom, Projektion auf den Bildschirm, Strahl für die Auswahl und Maßlinien im Raum.
 * Alle Plattformen rechnen mit genau diesen Formeln, damit Bild, Maßanzeige und Antippen übereinstimmen.
 *
 * Drehung R = Rx(nick) · Ry(gier) · Zhoch: Zhoch stellt die Teilachse z nach oben (Bildschirm-y), gier dreht um die Hochachse
 * des Teils, nick kippt um die waagrechte Bildschirmachse. Beide Winkel laufen frei über 360° (kein Anschlag am Pol).
 */
object Raum3D {
    /** Senkrechter Öffnungswinkel der Kamera in Grad. */
    const val SICHTWINKEL = 35.0
    const val NAH = 0.05
    const val FERN = 50.0
    const val GIER_START = -35.0
    const val NICK_START = 25.0
    const val ABSTAND_START = 2.6
    const val ABSTAND_MIN = 1.2
    const val ABSTAND_MAX = 8.0
    /** Näher als [ABSTAND_MIN] vergrößert die Lupe (engerer Öffnungswinkel) statt der Kamera: Sie fährt so nie in das Teil hinein. */
    const val LUPE_MAX = 12.0
    /**
     * Mindestabstand der Kamera beim Zeichnen: Näheres entsteht durch einen engeren Winkel. So liegt auch bei verschobener Bildmitte nichts
     * hinter der Kamera, und die Perspektive springt beim Zoomen und Verschieben nie.
     */
    const val ABSTAND_KAMERA = 4.0
    /** Grad je Pixel beim Ziehen. */
    const val ZUG = 0.45
    /** Grad je Pfeiltaste bzw. Steuerkreuz-Druck. */
    const val SCHRITT = 15.0
    /** Faktor je Zoom-Schritt (Plus/Minus, Mausrad). */
    const val ZOOM_SCHRITT = 1.2

    /** Winkel auf 0 … 360 Grad. */
    fun winkel(w: Double): Double = ((w % 360.0) + 360.0) % 360.0

    /** Steht das Teil kopfüber, läuft die waagrechte Drehung sonst spiegelverkehrt: Vorzeichen für gier (beim Gestenbeginn festhalten). */
    fun gierRichtung(nick: Double): Double = if (cos(nick * PI / 180) < 0) -1.0 else 1.0

    fun abstand(a: Double): Double = a.coerceIn(ABSTAND_MIN, ABSTAND_MAX)

    /**
     * Zoomen um [faktor] (> 1 = näher). Liegt der bisherige Abstand außerhalb der üblichen Grenzen (nach 1:1), gilt er selbst als Grenze:
     * Der Blick springt nie, er kann nur zurück in den üblichen Bereich.
     */
    fun zoomen(alt: Double, faktor: Double): Double = (alt / faktor).coerceIn(min(ABSTAND_MIN, alt), max(ABSTAND_MAX, alt))

    /**
     * Öffnungswinkel im Maßstab 1:1: sehr eng (fast parallele Projektion), damit Vorder- und Rückseite eines Teils nahezu gleich groß
     * erscheinen und 1:1 nicht nur in der Mittelebene stimmt (bei 3° weicht ein 30 mm hohes Teil oben um unter 2 % ab).
     */
    const val SICHTWINKEL_EINS = 3.0

    /** Gleich große Darstellung beim Verlassen von 1:1: Abstand mit normalem Öffnungswinkel. */
    fun abstandNachEinsZuEins(a: Double) = a * tan(SICHTWINKEL_EINS * PI / 360) / tan(SICHTWINKEL * PI / 360)

    /** Normierung des Modells auf Einheitsgröße (1 / größte Kantenlänge der Netz-Grenzen). */
    fun massstab(grenzen: FloatArray): Double =
        1.0 / max(max(grenzen[3] - grenzen[0], grenzen[4] - grenzen[1]), grenzen[5] - grenzen[2]).toDouble().coerceAtLeast(1e-3)

    /**
     * Maßstab 1:1: Kameraabstand, bei dem 1 mm in der Ebene durch die Modellmitte [pxProMm] Bildpunkte groß ist.
     * Nicht begrenzt: Ist das Teil größer als die Anzeige, ragt es hinaus (Ausschnitt), statt verkleinert zu werden.
     * Nur Anzeige: Export und Geometrie bleiben unberührt.
     */
    fun abstandEinsZuEins(grenzen: FloatArray, hoehePx: Double, pxProMm: Double): Double {
        val f = 1.0 / tan(SICHTWINKEL_EINS * PI / 360)
        return max(NAH * 4, hoehePx / 2 * f * massstab(grenzen) / pxProMm)
    }

    /** Liegen alle Ecken der Netz-Grenzen im Bild? (Sonst zeigt 1:1 nur einen Ausschnitt.) */
    fun passtGanz(abb: Abbildung, g: FloatArray): Boolean {
        for (i in 0..7) {
            val p = abb.bild(if (i and 1 == 0) g[0].toDouble() else g[3].toDouble(), if (i and 2 == 0) g[1].toDouble() else g[4].toDouble(), if (i and 4 == 0) g[2].toDouble() else g[5].toDouble())
                ?: return false
            if (p[0] < 0 || p[1] < 0 || p[0] > abb.breite || p[1] > abb.hoehe) return false
        }
        return true
    }

    /** Feste Ansichten: Name → (gier, nick). „Vorne“ blickt von der Vorderkante (kleine y) auf das Teil, wie auf der Seite des CAD Skills. */
    val ANSICHTEN = listOf("Schräg" to (GIER_START to NICK_START), "Vorne" to (0.0 to 0.0), "Rechts" to (-90.0 to 0.0), "Hinten" to (180.0 to 0.0),
        "Links" to (90.0 to 0.0), "Oben" to (0.0 to 90.0), "Unten" to (0.0 to -90.0))

    /**
     * Freier Platz für ein Maßschild (Breite [b], Höhe [h]) an der Linie von (ax, ay) nach (ex, ey): erst auf der Linie, dann daneben, ohne ein
     * Rechteck aus [belegt] (x, y, b, h) zu überdecken und im Bild. Ist nirgends Platz, die Stelle mit der kleinsten Überdeckung.
     * Gleiche Regel wie schildPlatz in der Seite des CAD Skills. [daneben]: gleich neben der Linie anfangen (ein Durchmesser läge sonst über seiner Bohrung).
     */
    fun schildPlatz(ax: Float, ay: Float, ex: Float, ey: Float, b: Float, h: Float, belegt: List<FloatArray>, breite: Float, hoehe: Float, daneben: Boolean = false): FloatArray {
        val dx = ex - ax; val dy = ey - ay
        val lang = hypot(dx, dy).coerceAtLeast(1f)
        val nx = -dy / lang; val ny = dx / lang
        val quer = abs(nx) * b / 2 + abs(ny) * h / 2 + h * 0.15f
        val kurz = daneben || lang < abs(dx / lang) * b + abs(dy / lang) * h + h * 0.7f
        var best = floatArrayOf(ax, ay, b, h)
        var wenigste = Float.MAX_VALUE
        for (seite in if (kurz) intArrayOf(1, -1, 2, -2, 3, -3, 4, -4, 5, -5, 0) else intArrayOf(0, 1, -1, 2, -2, 3, -3, 4, -4, 5, -5)) for (t in floatArrayOf(0.5f, 0.35f, 0.65f, 0.2f, 0.8f)) {
            val x = (ax + dx * t + nx * quer * seite - b / 2).coerceIn(0f, max(0f, breite - b))
            val y = (ay + dy * t + ny * quer * seite - h / 2).coerceIn(0f, max(0f, hoehe - h))
            var ueber = 0f
            for (r in belegt) ueber += max(0f, min(x + b, r[0] + r[2]) - max(x, r[0])) * max(0f, min(y + h, r[1] + r[3]) - max(y, r[1]))
            if (ueber < wenigste) { wenigste = ueber; best = floatArrayOf(x, y, b, h) }
            if (ueber == 0f) return best
        }
        return best
    }

    /** 3×3-Drehmatrix zeilenweise. */
    fun drehung(gier: Double, nick: Double): DoubleArray {
        val g = gier * PI / 180; val n = nick * PI / 180
        val cg = cos(g); val sg = sin(g); val cn = cos(n); val sn = sin(n)
        // Ry(g) · Zhoch, Zhoch: (x, y, z) → (x, z, -y)
        val a = doubleArrayOf(
            cg, -sg, 0.0,
            0.0, 0.0, 1.0,
            -sg, -cg, 0.0,
        )
        // Rx(n) · a
        return doubleArrayOf(
            a[0], a[1], a[2],
            cn * a[3] - sn * a[6], cn * a[4] - sn * a[7], cn * a[5] - sn * a[8],
            sn * a[3] + cn * a[6], sn * a[4] + cn * a[7], sn * a[5] + cn * a[8],
        )
    }
}

/**
 * Abbildung für einen Blick: Modell (mm) → Sichtraum (Einheitsgröße, Kamera bei z = abstand) → Bildpunkte (x nach rechts, y nach unten).
 * [grenzen] = Netz-Grenzen (minX, minY, minZ, maxX, maxY, maxZ).
 */
class Abbildung(grenzen: FloatArray, val gier: Double, val nick: Double, val abstand: Double, val breite: Double, val hoehe: Double,
                val sichtwinkel: Double = Raum3D.SICHTWINKEL, fokus: DoubleArray? = null) {
    /** Punkt des Modells in der Bildmitte, um ihn wird gedreht: [fokus] oder die Mitte der Grenzen. */
    val mitte = fokus ?: doubleArrayOf((grenzen[0] + grenzen[3]) / 2.0, (grenzen[1] + grenzen[4]) / 2.0, (grenzen[2] + grenzen[5]) / 2.0)
    val massstab = Raum3D.massstab(grenzen)
    val r = Raum3D.drehung(gier, nick)
    /** Weiteste Ecke der Grenzen von der Bildmitte aus (Einheitsgröße), mit Luft für Maßlinien neben dem Teil. */
    private val reichweite = massstab * (0..7).maxOf { i ->
        val dx = grenzen[if (i and 1 == 0) 0 else 3] - mitte[0]; val dy = grenzen[if (i and 2 == 0) 1 else 4] - mitte[1]; val dz = grenzen[if (i and 4 == 0) 2 else 5] - mitte[2]
        sqrt(dx * dx + dy * dy + dz * dz)
    } + 0.6
    /** Nahebene dicht vor dem Teil (gute Tiefenauflösung), Fernebene dahinter: Beide wandern mit, nichts wird abgeschnitten. */
    val nah = max(Raum3D.NAH, abstand - reichweite)
    val fern = max(Raum3D.FERN, abstand + reichweite)
    private val f = 1.0 / tan(sichtwinkel * PI / 360)
    private val seiten = if (hoehe > 0) breite / hoehe else 1.0

    /** Punkt im Sichtraum (vor der Kamera-Verschiebung). */
    fun sicht(x: Double, y: Double, z: Double): DoubleArray {
        val a = (x - mitte[0]) * massstab; val b = (y - mitte[1]) * massstab; val c = (z - mitte[2]) * massstab
        return doubleArrayOf(r[0] * a + r[1] * b + r[2] * c, r[3] * a + r[4] * b + r[5] * c, r[6] * a + r[7] * b + r[8] * c)
    }

    /** Bildpunkt in Pixeln; null, wenn der Punkt hinter der Kamera liegt. */
    fun bild(x: Double, y: Double, z: Double): DoubleArray? {
        val s = sicht(x, y, z)
        val tiefe = abstand - s[2]
        if (tiefe < nah) return null
        val nx = f / seiten * s[0] / tiefe; val ny = f * s[1] / tiefe
        return doubleArrayOf((nx + 1) / 2 * breite, (1 - ny) / 2 * hoehe)
    }

    /** Sehstrahl durch einen Bildpunkt im Modellraum (mm): Ursprung und Richtung. */
    fun strahl(px: Double, py: Double): Pair<DoubleArray, DoubleArray> {
        val nx = px / breite * 2 - 1; val ny = 1 - py / hoehe * 2
        val d = doubleArrayOf(nx * seiten / f, ny / f, -1.0)
        val o = doubleArrayOf(0.0, 0.0, abstand)
        // Rücktransformation: R ist orthonormal, also R^T
        fun zurueck(v: DoubleArray) = doubleArrayOf(r[0] * v[0] + r[3] * v[1] + r[6] * v[2], r[1] * v[0] + r[4] * v[1] + r[7] * v[2], r[2] * v[0] + r[5] * v[1] + r[8] * v[2])
        val om = zurueck(o).let { doubleArrayOf(it[0] / massstab + mitte[0], it[1] / massstab + mitte[1], it[2] / massstab + mitte[2]) }
        val dm = zurueck(d).let { doubleArrayOf(it[0] / massstab, it[1] / massstab, it[2] / massstab) }
        return om to dm
    }

    /** Modellmatrix für OpenGL (spaltenweise 4×4): Sichtraum = R · s · (p − mitte). */
    fun glModell(): FloatArray {
        val s = massstab
        val t = DoubleArray(3) { i -> -(r[i * 3] * mitte[0] + r[i * 3 + 1] * mitte[1] + r[i * 3 + 2] * mitte[2]) * s }
        return floatArrayOf(
            (r[0] * s).toFloat(), (r[3] * s).toFloat(), (r[6] * s).toFloat(), 0f,
            (r[1] * s).toFloat(), (r[4] * s).toFloat(), (r[7] * s).toFloat(), 0f,
            (r[2] * s).toFloat(), (r[5] * s).toFloat(), (r[8] * s).toFloat(), 0f,
            t[0].toFloat(), t[1].toFloat(), t[2].toFloat(), 1f,
        )
    }

    /** Nur die Drehung (für die Normalen), spaltenweise 4×4. */
    fun glDrehung(): FloatArray = floatArrayOf(
        r[0].toFloat(), r[3].toFloat(), r[6].toFloat(), 0f,
        r[1].toFloat(), r[4].toFloat(), r[7].toFloat(), 0f,
        r[2].toFloat(), r[5].toFloat(), r[8].toFloat(), 0f,
        0f, 0f, 0f, 1f,
    )
}

/**
 * Welches Merkmal liegt unter dem Bildpunkt? Zuerst das vorderste Dreieck mit Merkmal; trifft der Strahl gar nichts (Blick durch ein Loch),
 * die nächste Öffnungsscheibe; sonst das Merkmal, dessen Mittelpunkt höchstens [toleranz] Pixel entfernt liegt. -1 = keins.
 */
fun treffer(netz: Netz, merkmale: List<Merkmal>, abb: Abbildung, px: Double, py: Double, toleranz: Double): Int {
    val (o, d) = abb.strahl(px, py)
    var best = Double.MAX_VALUE
    var bestId = -1
    val p = netz.pos
    for (t in 0 until netz.dreiecke) {
        val i = t * 9
        val tt = dreieckStrahl(o, d, p[i].toDouble(), p[i + 1].toDouble(), p[i + 2].toDouble(), p[i + 3].toDouble(), p[i + 4].toDouble(), p[i + 5].toDouble(),
            p[i + 6].toDouble(), p[i + 7].toDouble(), p[i + 8].toDouble())
        if (tt != null && tt < best) { best = tt; bestId = netz.merkmal.getOrElse(t) { -1 } }
    }
    if (bestId >= 0) return bestId
    // Blick durch eine Öffnung: Scheiben nur, wenn der Strahl gar nichts trifft.
    var bestS = Double.MAX_VALUE
    if (best == Double.MAX_VALUE) merkmale.forEach { m ->
        m.scheiben.forEach { s ->
            if (abs(d[2]) > 1e-12) {
                val t = (s.z - o[2]) / d[2]
                if (t > 0 && t < bestS && hypot(o[0] + t * d[0] - s.x, o[1] + t * d[1] - s.y) <= s.r) { bestS = t; bestId = m.id }
            }
        }
    }
    if (bestId >= 0) return bestId
    // Knapp daneben (etwa auf die Fläche neben einem kleinen Loch): das nächste Merkmal innerhalb der Toleranz.
    var bestA = toleranz
    merkmale.forEach { m ->
        val a = m.anker ?: return@forEach
        val b = abb.bild(a[0], a[1], a[2]) ?: return@forEach
        val dist = hypot(b[0] - px, b[1] - py)
        if (dist <= bestA) { bestA = dist; bestId = m.id }
    }
    return bestId
}

/** Möller–Trumbore, beidseitig; Abstand t entlang des Strahls oder null. */
private fun dreieckStrahl(o: DoubleArray, d: DoubleArray, ax: Double, ay: Double, az: Double, bx: Double, by: Double, bz: Double, cx: Double, cy: Double, cz: Double): Double? {
    val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
    val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az
    val px = d[1] * e2z - d[2] * e2y; val py = d[2] * e2x - d[0] * e2z; val pz = d[0] * e2y - d[1] * e2x
    val det = e1x * px + e1y * py + e1z * pz
    if (abs(det) < 1e-14) return null
    val inv = 1 / det
    val tx = o[0] - ax; val ty = o[1] - ay; val tz = o[2] - az
    val u = (tx * px + ty * py + tz * pz) * inv
    if (u < 0 || u > 1) return null
    val qx = ty * e1z - tz * e1y; val qy = tz * e1x - tx * e1z; val qz = tx * e1y - ty * e1x
    val v = (d[0] * qx + d[1] * qy + d[2] * qz) * inv
    if (v < 0 || u + v > 1) return null
    val t = (e2x * qx + e2y * qy + e2z * qz) * inv
    return if (t > 1e-9) t else null
}

/** Eine Maßlinie im Raum (mm) mit dem Buchstaben des Maßes. */
class Masslinie3D(val buchstabe: String, val a: DoubleArray, val b: DoubleArray, val durchmesser: Boolean)

/**
 * Die Maßlinien der technischen Ansichten, in den Raum gelegt (jeder Buchstabe einmal): Sie liegen direkt auf den gemessenen Kanten.
 * Drehteil: Vorder- und Schnittansicht (x, y) → (x, 0, y), Draufsicht (x, y) → (x, y, Höhe). Platte: Draufsicht → (x, y, Höhe),
 * Vorderansicht (x, y) → (x, 0, y), Seitenansicht (x, y) → (Länge, x, y).
 */
fun masslinien3D(g: Geometrie): List<Masslinie3D> {
    val ans = ansichten(g)
    val abbildungen: List<(Double, Double) -> DoubleArray> = when (val p = g.plan) {
        is Bauplan.Drehteil -> {
            val h = p.stufen.sumOf { g.werte.getValue(it.h) }
            ans.map { a -> if (a.titel == "Draufsicht") { x: Double, y: Double -> doubleArrayOf(x, y, h) } else { x: Double, y: Double -> doubleArrayOf(x, 0.0, y) } }
        }
        is Bauplan.Platte -> {
            val l = g.werte.getValue(p.l); val h = g.werte.getValue(p.h)
            listOf({ x: Double, y: Double -> doubleArrayOf(x, y, h) }, { x: Double, y: Double -> doubleArrayOf(x, 0.0, y) }, { x: Double, y: Double -> doubleArrayOf(l, x, y) })
        }
        is Bauplan.Freiform -> {
            // Länge und Breite am Boden, Höhe an der Ecke vorn rechts (die Freiform berührt die Box nur stellenweise).
            val l = g.werte.getValue(p.l)
            listOf({ x: Double, y: Double -> doubleArrayOf(x, y, 0.0) }, { x: Double, y: Double -> doubleArrayOf(x, 0.0, y) }, { x: Double, y: Double -> doubleArrayOf(l, x, y) })
        }
    }
    val gesehen = HashSet<String>()
    val liste = mutableListOf<Masslinie3D>()
    ans.forEachIndexed { i, a ->
        val zu = abbildungen.getOrNull(i) ?: return@forEachIndexed
        a.masse.forEach { m ->
            if (!gesehen.add(m.buchstabe)) return@forEach
            // Waagrecht misst den x-Abstand, senkrecht den y-Abstand: die Linie liegt auf Höhe bzw. Lage des zweiten Punkts.
            val (p1, p2) = if (m.waagrecht) zu(m.x1, m.y2) to zu(m.x2, m.y2) else zu(m.x2, m.y1) to zu(m.x2, m.y2)
            liste += Masslinie3D(m.buchstabe, p1, p2, m.durchmesser)
        }
    }
    return liste
}

/** Maßlinien eines Modells vom CAD Skill, um ihren Versatz vom Körper weggeschoben. */
fun masslinien3D(m: DruckModell): List<Masslinie3D> = m.linien.map { l ->
    val v = l.versatz.takeIf { it.size == 3 } ?: listOf(0.0, 0.0, 0.0)
    Masslinie3D(l.buchstabe, DoubleArray(3) { l.von[it] + v[it] }, DoubleArray(3) { l.bis[it] + v[it] }, l.durchmesser)
}

/** Beschriftung einer Maßlinie: nur echte Werte als Zahl; Schätzungen mit ≈, fehlende Werte als „?“ (nie der Platzhalter). */
class MassText(val text: String, val status: MassStatus)

fun massText(e: Entwurf, l: Masslinie3D): MassText {
    val m = e.mass(l.buchstabe)
    val ø = if (l.durchmesser) "Ø" else ""
    return when (m?.status) {
        MassStatus.GEMESSEN -> MassText("${l.buchstabe} $ø${mm(m.wert!!)}", MassStatus.GEMESSEN)
        MassStatus.GESCHAETZT -> MassText("${l.buchstabe} ≈$ø${mm(m.schaetzung!!)}", MassStatus.GESCHAETZT)
        else -> MassText("${l.buchstabe} ?", MassStatus.FEHLT)
    }
}
