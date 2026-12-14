package de.frank.jarvis.cad

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Freiform-Rekonstruktion (reines Kotlin, alles in mm): Sichtkörper aus drei Silhouetten.
 * Draufsicht-Umriss (x, y), Seitenkontur z(x) und Frontkontur z(y) werden auf Franks Gesamtmaße L × B × H skaliert;
 * ein Punkt gehört zum Körper, wenn er in allen drei Silhouetten liegt (z ≤ min(seite(x), front(y)), ebener Boden).
 * Der Körper wird als geschlossene Hülle aus Ringen um den Umriss-Schwerpunkt gebaut; der Umriss muss dazu sternförmig sein.
 * Die Bounding-Box ist danach genau L × B × H; Konturen und Rundungen bleiben geschätzt.
 */

/** Was an einer Freiform gemessen und was geschätzt ist (Prüfung, Maßtabelle, Übergabe). */
const val FREIFORM_HINWEIS = "Freiform: Nur die Gesamtmaße (Länge, Breite, Höhe) sind gemessen und verbindlich. Umriss, Konturen und Rundungen sind aus den Fotos geschätzt; der Körper folgt den Silhouetten aus Draufsicht, Seiten- und Frontansicht (Übergänge weich gerundet, ebener Boden) und ist auf die gemessenen Gesamtmaße skaliert, keine exakte Rekonstruktion. Verdeckte Teile (Unterseite, Hohlräume) sind nicht abgebildet. Kein STEP, nur 3MF/STL."

/** Winkelschritte um den Umriss und Ringe nach innen. */
const val FREI_WINKEL = 144
const val FREI_RINGE = 30

/** Prüft die Konturen; leere Liste = baubar. */
fun freiformFehler(p: Bauplan.Freiform): List<Befund> {
    val w = mutableListOf<Befund>()
    if (p.umriss.size < 3) w += Befund("Freiform: Der Umriss von oben braucht mindestens drei Punkte.")
    if (p.seite.size < 2) w += Befund("Freiform: Die Seitenkontur braucht mindestens zwei Punkte.")
    if (p.front.size < 2) w += Befund("Freiform: Die Frontkontur braucht mindestens zwei Punkte.")
    if (w.isNotEmpty()) return w
    val u = umrissNormiert(p.umriss)
    if (u == null) { w += Befund("Freiform: Der Umriss von oben hat keine Fläche."); return w }
    if (!sternfoermig(u)) w += Befund("Freiform: Der Umriss von oben ist zu stark eingebuchtet (nicht von einem Mittelpunkt aus sichtbar). So eine Form lässt sich hier nicht sauber als geschlossener Körper rekonstruieren; bitte ein Foto genau von oben oder eine einfachere Kontur.")
    if (profil(p.seite) == null) w += Befund("Freiform: Die Seitenkontur ist keine Kurve von links nach rechts mit Höhe über null.")
    if (profil(p.front) == null) w += Befund("Freiform: Die Frontkontur ist keine Kurve von links nach rechts mit Höhe über null.")
    return w
}

/** Umriss auf [0,1]² skaliert, gegen den Uhrzeigersinn; null ohne Fläche. */
internal fun umrissNormiert(roh: List<Pair<Double, Double>>): List<Pair<Double, Double>>? {
    var pts = roh.fold(mutableListOf<Pair<Double, Double>>()) { acc, q -> if (acc.isEmpty() || abs(acc.last().first - q.first) + abs(acc.last().second - q.second) > 1e-9) acc += q; acc }
    if (pts.size > 2 && abs(pts.first().first - pts.last().first) + abs(pts.first().second - pts.last().second) < 1e-9) pts.removeAt(pts.lastIndex)
    if (pts.size < 3) return null
    val x0 = pts.minOf { it.first }; val x1 = pts.maxOf { it.first }; val y0 = pts.minOf { it.second }; val y1 = pts.maxOf { it.second }
    if (x1 - x0 < 1e-9 || y1 - y0 < 1e-9) return null
    var n = pts.map { (it.first - x0) / (x1 - x0) to (it.second - y0) / (y1 - y0) }
    if (flaeche(n) < 0) n = n.reversed()
    return if (abs(flaeche(n)) < 1e-6) null else n
}

private fun flaeche(p: List<Pair<Double, Double>>): Double {
    var a = 0.0
    for (i in p.indices) { val (x1, y1) = p[i]; val (x2, y2) = p[(i + 1) % p.size]; a += x1 * y2 - x2 * y1 }
    return a / 2
}

private fun schwerpunkt(p: List<Pair<Double, Double>>): Pair<Double, Double> {
    var cx = 0.0; var cy = 0.0; var a = 0.0
    for (i in p.indices) {
        val (x1, y1) = p[i]; val (x2, y2) = p[(i + 1) % p.size]
        val k = x1 * y2 - x2 * y1
        a += k; cx += (x1 + x2) * k; cy += (y1 + y2) * k
    }
    return cx / (3 * a) to cy / (3 * a)
}

/** Sternförmig um den Schwerpunkt: Die Winkel der Ecken laufen streng in eine Richtung einmal herum. */
internal fun sternfoermig(p: List<Pair<Double, Double>>): Boolean {
    val (cx, cy) = schwerpunkt(p)
    var summe = 0.0
    for (i in p.indices) {
        val a = atan2(p[i].second - cy, p[i].first - cx); val b = atan2(p[(i + 1) % p.size].second - cy, p[(i + 1) % p.size].first - cx)
        var d = b - a
        while (d <= -PI) d += 2 * PI
        while (d > PI) d -= 2 * PI
        if (d <= 1e-9) return false
        summe += d
    }
    return abs(summe - 2 * PI) < 1e-6
}

/** Kontur als Funktion: x aufsteigend auf [0,1], Höhe auf Höchstwert 1 skaliert; null, wenn ungeeignet. */
internal fun profil(roh: List<Pair<Double, Double>>): List<Pair<Double, Double>>? {
    val p = roh.sortedBy { it.first }
    if (p.size < 2) return null
    val x0 = p.first().first; val x1 = p.last().first
    val zMax = p.maxOf { it.second }
    if (x1 - x0 < 1e-9 || zMax <= 1e-9 || p.any { it.second < 0 }) return null
    return p.map { (it.first - x0) / (x1 - x0) to it.second / zMax }
}

private fun wert(prof: List<Pair<Double, Double>>, t: Double): Double {
    if (t <= prof.first().first) return prof.first().second
    for (i in 1 until prof.size) {
        val (xa, za) = prof[i - 1]; val (xb, zb) = prof[i]
        if (t <= xb) return if (xb - xa < 1e-12) zb else za + (zb - za) * (t - xa) / (xb - xa)
    }
    return prof.last().second
}

/** Rundungsbreite des weichen Minimums (relativ zur Höhe). */
const val FREI_RUNDUNG = 0.04

/** Weiches Minimum: höchstens min(a, b), am Übergang sanft gerundet statt mit Knick. */
internal fun weichMin(a: Double, b: Double): Double {
    val m = min(a, b)
    return m - FREI_RUNDUNG * kotlin.math.ln(kotlin.math.exp((m - a) / FREI_RUNDUNG) + kotlin.math.exp((m - b) / FREI_RUNDUNG))
}

/** Das fertige Raster der Freiform: Punkte je Ring und Winkel (Ring 0 = Rand), Mittelpunkt, Höhen. */
class FreiRaster(val x: Array<DoubleArray>, val y: Array<DoubleArray>, val z: Array<DoubleArray>, val mx: Double, val my: Double, val mz: Double)

fun freiRaster(p: Bauplan.Freiform, v: Map<String, Double>): FreiRaster {
    val l = v.getValue(p.l); val b = v.getValue(p.b); val h = v.getValue(p.h)
    val u = umrissNormiert(p.umriss)!!
    val seite = profil(p.seite)!!; val front = profil(p.front)!!
    val (cx, cy) = schwerpunkt(u)
    // Randpunkte: Strahl vom Schwerpunkt unter gleichmäßigen Winkeln schneidet den Umriss genau einmal.
    val rand = Array(FREI_WINKEL) { i ->
        val t = 2 * PI * i / FREI_WINKEL
        val dx = cos(t); val dy = sin(t)
        var best = Double.MAX_VALUE
        for (k in u.indices) {
            val (ax, ay) = u[k]; val (bx, by) = u[(k + 1) % u.size]
            val ex = bx - ax; val ey = by - ay
            val det = dx * (-ey) - dy * (-ex)
            if (abs(det) < 1e-14) continue
            val rx = ax - cx; val ry = ay - cy
            val s = (rx * (-ey) - ry * (-ex)) / det
            val q = (dx * ry - dy * rx) / det
            if (s > 0 && q >= -1e-9 && q <= 1 + 1e-9 && s < best) best = s
        }
        doubleArrayOf(cx + best * dx, cy + best * dy)
    }
    // Die Randpunkte treffen die Ecken nicht genau: auf [0,1]² nachskalieren, damit L × B exakt stimmen.
    val rx0 = rand.minOf { it[0] }; val rx1 = rand.maxOf { it[0] }; val ry0 = rand.minOf { it[1] }; val ry1 = rand.maxOf { it[1] }
    val nx = { q: Double -> (q - rx0) / (rx1 - rx0) }; val ny = { q: Double -> (q - ry0) / (ry1 - ry0) }
    val mxN = nx(cx); val myN = ny(cy)
    // Weiches Minimum statt hartem Grat: immer ≤ min(seite, front), bleibt also innerhalb beider Silhouetten (danach wieder auf H skaliert).
    fun hoehe(xn: Double, yn: Double) = weichMin(wert(seite, xn), wert(front, yn))
    val ringe = FREI_RINGE
    val xs = Array(ringe) { DoubleArray(FREI_WINKEL) }; val ys = Array(ringe) { DoubleArray(FREI_WINKEL) }; val zs = Array(ringe) { DoubleArray(FREI_WINKEL) }
    for (k in 0 until ringe) {
        // Dichter am Rand, wo die Rundung stärker ist.
        val s = cos(PI / 2 * k / ringe)
        for (i in 0 until FREI_WINKEL) {
            val xn = mxN + s * (nx(rand[i][0]) - mxN); val yn = myN + s * (ny(rand[i][1]) - myN)
            xs[k][i] = xn; ys[k][i] = yn; zs[k][i] = hoehe(xn, yn)
        }
    }
    val mzN = hoehe(mxN, myN)
    val zMax = max(mzN, zs.maxOf { it.max() })
    for (k in 0 until ringe) for (i in 0 until FREI_WINKEL) {
        xs[k][i] *= l; ys[k][i] *= b; zs[k][i] = max(MIN_WAND, zs[k][i] / zMax * h)
    }
    return FreiRaster(xs, ys, zs, mxN * l, myN * b, max(MIN_WAND, mzN / zMax * h))
}

/**
 * Gemittelte Normalen der Deckfläche je Rasterpunkt (Ring k, Winkel i) und am Mittelpunkt: Die Rundungen wirken glatt statt facettiert.
 * Nur für die Darstellung; Geometrie und Export sind unberührt.
 */
internal class FreiNormalen(val n: Array<Array<DoubleArray>>, val mitte: DoubleArray)

internal fun freiNormalen(r: FreiRaster): FreiNormalen {
    val w = FREI_WINKEL; val ringe = r.x.size
    val acc = Array(ringe) { Array(w) { DoubleArray(3) } }
    val mitte = DoubleArray(3)
    fun p(k: Int, i: Int) = if (k >= ringe) doubleArrayOf(r.mx, r.my, r.mz) else doubleArrayOf(r.x[k][i % w], r.y[k][i % w], r.z[k][i % w])
    fun dazu(ziel: DoubleArray, a: DoubleArray, b: DoubleArray, c: DoubleArray) {
        val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]; val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
        ziel[0] += uy * vz - uz * vy; ziel[1] += uz * vx - ux * vz; ziel[2] += ux * vy - uy * vx
    }
    for (i in 0 until w) for (k in 0 until ringe) {
        val j = (i + 1) % w
        val a = p(k, i); val b = p(k, i + 1)
        val c = p(k + 1, i + 1); val d = p(k + 1, i)
        val n = DoubleArray(3)
        if (k < ringe - 1) { dazu(n, a, b, c); dazu(n, a, c, d) } else dazu(n, a, b, c)
        for (q in 0..2) { acc[k][i][q] += n[q]; acc[k][j][q] += n[q] }
        if (k < ringe - 1) for (q in 0..2) { acc[k + 1][i][q] += n[q]; acc[k + 1][j][q] += n[q] } else for (q in 0..2) mitte[q] += n[q]
    }
    fun norm(v: DoubleArray): DoubleArray { val l = kotlin.math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-12); return doubleArrayOf(v[0] / l, v[1] / l, v[2] / l) }
    return FreiNormalen(Array(ringe) { k -> Array(w) { i -> norm(acc[k][i]) } }, norm(mitte))
}

/** Geschlossene Hülle: Deckfläche aus Ringen, Wand am Rand, ebener Boden. Außenseite gegen den Uhrzeigersinn. */
internal fun freiNetzDreiecke(r: FreiRaster, tri: (DoubleArray, DoubleArray, DoubleArray) -> Unit) {
    val n = FREI_WINKEL; val ringe = r.x.size
    fun o(k: Int, i: Int) = doubleArrayOf(r.x[k][i % n], r.y[k][i % n], r.z[k][i % n])
    fun u(k: Int, i: Int) = doubleArrayOf(r.x[k][i % n], r.y[k][i % n], 0.0)
    val mo = doubleArrayOf(r.mx, r.my, r.mz); val mu = doubleArrayOf(r.mx, r.my, 0.0)
    for (i in 0 until n) {
        // Deckfläche: Ring k (außen) zu k+1 (innen), von oben gegen den Uhrzeigersinn.
        for (k in 0 until ringe - 1) {
            tri(o(k, i), o(k, i + 1), o(k + 1, i + 1)); tri(o(k, i), o(k + 1, i + 1), o(k + 1, i))
        }
        tri(o(ringe - 1, i), o(ringe - 1, i + 1), mo)
        // Wand am Rand
        tri(u(0, i), u(0, i + 1), o(0, i + 1)); tri(u(0, i), o(0, i + 1), o(0, i))
        // Boden: von unten gesehen gegen den Uhrzeigersinn
        for (k in 0 until ringe - 1) {
            tri(u(k, i), u(k + 1, i + 1), u(k, i + 1)); tri(u(k, i), u(k + 1, i), u(k + 1, i + 1))
        }
        tri(u(ringe - 1, i), mu, u(ringe - 1, i + 1))
    }
}

/** Ansichten der Freiform: Draufsicht (Umriss), Vorder- und Seitenansicht (Silhouette der Oberkante). */
internal fun freiformAnsichten(p: Bauplan.Freiform, v: Map<String, Double>): List<Ansicht> {
    val r = freiRaster(p, v)
    val l = v.getValue(p.l); val b = v.getValue(p.b); val h = v.getValue(p.h)
    val n = FREI_WINKEL
    val drauf = (0 until n).map { i -> Element.Strecke(r.x[0][i], r.y[0][i], r.x[0][(i + 1) % n], r.y[0][(i + 1) % n]) }
    fun silhouette(achse: (Int, Int) -> Double, laenge: Double): List<Element> {
        val teile = 72
        val hoch = DoubleArray(teile + 1)
        for (k in r.x.indices) for (i in 0 until n) {
            val t = ((achse(k, i) / laenge) * teile).toInt().coerceIn(0, teile)
            hoch[t] = max(hoch[t], r.z[k][i])
        }
        // Lücken (kein Rasterpunkt in einem Abschnitt) mit dem Nachbarn füllen
        for (t in 1..teile) if (hoch[t] == 0.0) hoch[t] = hoch[t - 1]
        val liste = mutableListOf<Element>()
        for (t in 0 until teile) liste += Element.Strecke(laenge * t / teile, hoch[t], laenge * (t + 1) / teile, hoch[t + 1])
        liste += Element.Strecke(0.0, 0.0, laenge, 0.0)
        liste += Element.Strecke(0.0, 0.0, 0.0, hoch[0]); liste += Element.Strecke(laenge, 0.0, laenge, hoch[teile])
        return liste
    }
    return listOf(
        Ansicht("Draufsicht", drauf, listOf(Bemassung(p.l, 0.0, 0.0, l, 0.0, true, Seite.UNTEN, 0), Bemassung(p.b, l, 0.0, l, b, false, Seite.RECHTS, 0))),
        Ansicht("Vorderansicht", silhouette({ k, i -> r.x[k][i] }, l), listOf(Bemassung(p.l, 0.0, 0.0, l, 0.0, true, Seite.UNTEN, 0), Bemassung(p.h, l, 0.0, l, h, false, Seite.RECHTS, 0))),
        Ansicht("Seitenansicht (von rechts)", silhouette({ k, i -> r.y[k][i] }, b), listOf(Bemassung(p.b, 0.0, 0.0, b, 0.0, true, Seite.UNTEN, 0), Bemassung(p.h, b, 0.0, b, h, false, Seite.RECHTS, 0))),
    )
}

/** Volumen einer geschlossenen Hülle (Divergenzsatz), in mm³. */
fun netzVolumen(n: Netz): Double {
    var v = 0.0
    val p = n.pos
    for (t in 0 until n.dreiecke) {
        val o = t * 9
        val ax = p[o].toDouble(); val ay = p[o + 1].toDouble(); val az = p[o + 2].toDouble()
        val bx = p[o + 3].toDouble(); val by = p[o + 4].toDouble(); val bz = p[o + 5].toDouble()
        val cx = p[o + 6].toDouble(); val cy = p[o + 7].toDouble(); val cz = p[o + 8].toDouble()
        v += ax * (by * cz - bz * cy) - ay * (bx * cz - bz * cx) + az * (bx * cy - by * cx)
    }
    return abs(v) / 6
}

/**
 * Linien fürs Drahtmodell (je 6 Werte: Anfang und Ende in mm), vorn wie hinten. Freiform: Rand oben und unten, jeder dritte Ring,
 * jeder sechste Längsschnitt. Sonst die Kanten, an denen sich die Flächen um mehr als 30° knicken (Stufen, Lochränder, Quaderkanten).
 */
fun drahtlinien(g: Geometrie, n: Netz): FloatArray {
    val plan = g.plan
    val liste = ArrayList<Float>()
    fun add(a: DoubleArray, b: DoubleArray) { a.forEach { liste += it.toFloat() }; b.forEach { liste += it.toFloat() } }
    if (plan is Bauplan.Freiform) {
        val r = freiRaster(plan, g.werte)
        val w = FREI_WINKEL
        for (i in 0 until w) {
            val j = (i + 1) % w
            add(doubleArrayOf(r.x[0][i], r.y[0][i], 0.0), doubleArrayOf(r.x[0][j], r.y[0][j], 0.0))
            for (k in r.x.indices step 3) add(doubleArrayOf(r.x[k][i], r.y[k][i], r.z[k][i]), doubleArrayOf(r.x[k][j], r.y[k][j], r.z[k][j]))
            if (i % 6 == 0) {
                add(doubleArrayOf(r.x[0][i], r.y[0][i], 0.0), doubleArrayOf(r.x[0][i], r.y[0][i], r.z[0][i]))
                for (k in 0 until r.x.size - 1) add(doubleArrayOf(r.x[k][i], r.y[k][i], r.z[k][i]), doubleArrayOf(r.x[k + 1][i], r.y[k + 1][i], r.z[k + 1][i]))
                val k = r.x.size - 1
                add(doubleArrayOf(r.x[k][i], r.y[k][i], r.z[k][i]), doubleArrayOf(r.mx, r.my, r.mz))
            }
        }
        return liste.toFloatArray()
    }
    // Knickkanten aus dem Netz: Kante → Normalen der anliegenden Dreiecke
    val p = n.pos
    fun key(i: Int) = Triple(Math.round(p[i] * 1e3), Math.round(p[i + 1] * 1e3), Math.round(p[i + 2] * 1e3))
    val kanten = HashMap<Pair<Triple<Long, Long, Long>, Triple<Long, Long, Long>>, MutableList<FloatArray>>()
    val enden = HashMap<Pair<Triple<Long, Long, Long>, Triple<Long, Long, Long>>, Pair<Int, Int>>()
    for (t in 0 until n.dreiecke) {
        val o = t * 9
        val ux = p[o + 3] - p[o]; val uy = p[o + 4] - p[o + 1]; val uz = p[o + 5] - p[o + 2]
        val vx = p[o + 6] - p[o]; val vy = p[o + 7] - p[o + 1]; val vz = p[o + 8] - p[o + 2]
        var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
        val l = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0f } ?: continue
        nx /= l; ny /= l; nz /= l
        for (k in 0..2) {
            val a = o + k * 3; val c = o + ((k + 1) % 3) * 3
            val ka = key(a); val kc = key(c)
            val schluessel = if (ka.toString() < kc.toString()) ka to kc else kc to ka
            kanten.getOrPut(schluessel) { mutableListOf() } += floatArrayOf(nx, ny, nz)
            enden.putIfAbsent(schluessel, a to c)
        }
    }
    val grenze = cos(30.0 * PI / 180).toFloat()
    kanten.forEach { (k, normalen) ->
        val knick = normalen.size != 2 || (normalen[0][0] * normalen[1][0] + normalen[0][1] * normalen[1][1] + normalen[0][2] * normalen[1][2]) < grenze
        if (knick) { val (a, c) = enden.getValue(k); for (q in 0..2) liste += p[a + q]; for (q in 0..2) liste += p[c + q] }
    }
    return liste.toFloatArray()
}
