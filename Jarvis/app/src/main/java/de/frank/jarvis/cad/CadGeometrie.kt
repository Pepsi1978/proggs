package de.frank.jarvis.cad

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Geometrie aus dem Bauplan, ohne Android: Prüfung auf Widersprüche, Drehprofil, Dreiecksnetz und die technischen Ansichten.
 * Alles in mm. Vorschau, Zeichnung, STEP, 3MF/STL und OpenSCAD leiten sich aus genau diesen Daten ab.
 */

const val EPS = 1e-6

/** Eine Zahl mit ihrem Rechenweg aus den Maßbuchstaben (für die parametrische OpenSCAD-Quelle). */
data class W(val v: Double, val s: String) {
    operator fun plus(o: W) = if (o.s == "0") this else if (s == "0") o else W(v + o.v, "$s + ${o.s}")
    operator fun minus(o: W) = if (o.s == "0") this else W(v - o.v, "${klammer()} - ${o.klammer()}")
    fun halb() = W(v / 2, "${klammer()} / 2")
    fun klammer() = if (s.contains(' ')) "($s)" else s

    companion object {
        val NULL = W(0.0, "0")
    }
}

class Befund(val text: String, val buchstaben: List<String> = emptyList())

/** Ergebnis der Prüfung: [widersprueche] verhindern Modell und Export, [fehlend] sind Maße ohne Mess- oder Schätzwert. */
class Pruefung(val widersprueche: List<Befund>, val fehlend: List<String>, val ungemessen: List<String>) {
    val baubar get() = widersprueche.isEmpty() && fehlend.isEmpty()
    val exportbereit get() = baubar && ungemessen.isEmpty()
}

fun pruefen(e: Entwurf): Pruefung {
    val plan = e.bauplan ?: return Pruefung(emptyList(), emptyList(), emptyList())
    val benutzt = plan.buchstaben()
    val fehlend = benutzt.filter { e.mass(it)?.wirksam == null }
    val ungemessen = benutzt.filter { e.mass(it)?.wert == null }
    val w = mutableListOf<Befund>()
    benutzt.filter { e.mass(it) == null }.forEach { w += Befund("Der Bauplan nutzt $it, aber es gibt kein Maß $it.", listOf(it)) }
    w += formFehler(plan)
    if (w.isEmpty()) {
        // Widersprüche, an denen ein Platzhalter beteiligt ist, sind keine: Dort fehlt nur der Wert.
        w += widersprueche(plan, vorschauWerte(e)).filter { b -> b.buchstaben.none { it in fehlend } }
    }
    return Pruefung(w, fehlend, ungemessen)
}

/** Mindestwandstärke in mm: dünner lässt sich nichts drucken, und eine Wand der Stärke null ergäbe eine kaputte Hülle. */
const val MIN_WAND = 0.4

/**
 * Platzhalter im falschen Feld oder leere Verweise (etwa „mitte“ als Durchmesser, „durch“ als Lochlage): Der Bauplan ist dann nicht
 * baubar. Ohne diese Prüfung würden Geometrie und Export an einem fehlenden Wert abbrechen.
 */
fun formFehler(plan: Bauplan): List<Befund> {
    val w = mutableListOf<Befund>()
    fun buchstabe(r: String, feld: String) { if (r.isBlank() || r == MITTE || r == DURCH) w += Befund("Bauplan: $feld braucht einen Maßbuchstaben, nicht „$r“.") }
    when (plan) {
        is Bauplan.Drehteil -> {
            if (plan.stufen.isEmpty()) w += Befund("Das Drehteil hat keine Außenstufe.")
            plan.stufen.forEach { buchstabe(it.d, "Außendurchmesser"); buchstabe(it.h, "Stufenhöhe") }
            plan.bohrungUnten.forEachIndexed { i, b ->
                buchstabe(b.d, "Bohrungsdurchmesser")
                if (b.t == DURCH) { if (i != plan.bohrungUnten.lastIndex) w += Befund("„durch“ geht nur als letzte Bohrung von unten.") } else buchstabe(b.t, "Bohrungstiefe")
            }
            plan.bohrungOben.forEach { b ->
                buchstabe(b.d, "Bohrungsdurchmesser")
                if (b.t == DURCH) w += Befund("„durch“ geht nur als letzte Bohrung von unten.") else buchstabe(b.t, "Bohrungstiefe")
            }
        }
        is Bauplan.Platte -> {
            buchstabe(plan.l, "Länge"); buchstabe(plan.b, "Breite"); buchstabe(plan.h, "Höhe")
            plan.loecher.forEach { lo ->
                buchstabe(lo.d, "Lochdurchmesser")
                if (lo.x != MITTE) buchstabe(lo.x, "Lochlage x")
                if (lo.y != MITTE) buchstabe(lo.y, "Lochlage y")
            }
        }
        is Bauplan.Freiform -> {
            buchstabe(plan.l, "Länge"); buchstabe(plan.b, "Breite"); buchstabe(plan.h, "Höhe")
            if (w.isEmpty()) w += freiformFehler(plan)
        }
    }
    return w
}

/** Platzhalter für Maße ohne Mess- und Schätzwert: Die Zeichnung zeigt dann schematisch, wo gemessen wird. */
const val PLATZHALTER = 10.0

/** Werte für Vorschau und Zeichnung: gemessen, sonst geschätzt, sonst [PLATZHALTER]. */
fun vorschauWerte(e: Entwurf): Map<String, Double> {
    val w = e.werte.toMutableMap()
    e.bauplan?.buchstaben()?.forEach { if (it !in w) w[it] = PLATZHALTER }
    return w
}

/** Bauplan und Werte, aus denen sich widerspruchsfrei Geometrie bauen lässt; null, wenn das nicht geht. */
class Geometrie(val plan: Bauplan, val werte: Map<String, Double>)

fun geometrie(e: Entwurf): Geometrie? {
    val plan = e.bauplan ?: return null
    if (plan.buchstaben().any { e.mass(it) == null } || formFehler(plan).isNotEmpty()) return null
    val werte = vorschauWerte(e)
    if (widersprueche(plan, werte).isEmpty()) return Geometrie(plan, werte)
    // Passt der feste Platzhalter nicht zu den bekannten Maßen (Bohrung größer als ein kleines Teil), andere Größen versuchen.
    val fehlend = plan.buchstaben().filter { e.mass(it)?.wirksam == null }
    if (fehlend.isEmpty()) return null
    val bekannt = e.werte.values.filter { it > 0 }.sorted()
    val basis = if (bekannt.isEmpty()) PLATZHALTER else bekannt[bekannt.size / 2]
    for (faktor in listOf(0.5, 0.25, 1.0, 0.1, 2.0, 0.05, 4.0)) {
        val versuch = e.werte.toMutableMap().apply { fehlend.forEach { put(it, basis * faktor) } }
        if (widersprueche(plan, versuch).isEmpty()) return Geometrie(plan, versuch)
    }
    return null
}

fun widersprueche(plan: Bauplan, v: Map<String, Double>): List<Befund> {
    val w = formFehler(plan).toMutableList()
    if (w.isNotEmpty()) return w
    plan.buchstaben().filter { it !in v }.forEach { w += Befund("Für $it fehlt ein Wert.", listOf(it)) }
    plan.buchstaben().forEach { b -> v[b]?.let { if (it <= 0) w += Befund("Maß $b muss größer als 0 mm sein.", listOf(b)) } }
    if (w.isNotEmpty()) return w
    when (plan) {
        is Bauplan.Drehteil -> pruefeDrehteil(plan, v, w)
        is Bauplan.Platte -> pruefePlatte(plan, v, w)
        is Bauplan.Freiform -> if ((v[plan.h] ?: 0.0) < MIN_WAND) w += Befund("Die Höhe ${plan.h} muss mindestens ${mm(MIN_WAND)} mm sein.", listOf(plan.h))
    }
    return w
}

private fun pruefeDrehteil(p: Bauplan.Drehteil, v: Map<String, Double>, w: MutableList<Befund>) {
    if (p.stufen.isEmpty()) { w += Befund("Das Drehteil hat keine Außenstufe."); return }
    val gesamt = p.stufen.sumOf { v[it.h] ?: 0.0 }
    val stufenGrenzen = p.stufen.runningFold(0.0) { z, s -> z + (v[s.h] ?: 0.0) }
    fun aussenMin(z1: Double, z2: Double): Pair<Double, String> {
        var best = Double.MAX_VALUE to ""
        p.stufen.forEachIndexed { i, s ->
            val a = stufenGrenzen[i]; val b = stufenGrenzen[i + 1]
            if (b > z1 + EPS && a < z2 - EPS) { val r = (v[s.d] ?: 0.0) / 2; if (r < best.first) best = r to s.d }
        }
        return best
    }
    // „durch“ von unten reicht bis zur Bohrung von oben (Durchgang mit Senkung), sonst bis ganz oben.
    val tiefeOben = p.bohrungOben.sumOf { v[it.t] ?: 0.0 }
    fun bohrungen(liste: List<Bohrung>, vonUnten: Boolean): Double {
        var tiefe = 0.0
        liste.forEach { b ->
            val t = if (b.t == DURCH) gesamt - tiefeOben - tiefe else v[b.t] ?: 0.0
            val z1 = if (vonUnten) tiefe else gesamt - tiefe - t
            val z2 = if (vonUnten) tiefe + t else gesamt - tiefe
            val r = (v[b.d] ?: 0.0) / 2
            val (ra, buchstabe) = aussenMin(max(0.0, z1), min(gesamt, z2))
            if (r > ra - MIN_WAND + EPS) w += Befund("Bohrung ${b.d} (Ø ${mm(2 * r)}) lässt zum Außenmaß $buchstabe (Ø ${mm(2 * ra)}) keine Wand von mindestens ${mm(MIN_WAND)} mm.", listOf(b.d, buchstabe))
            if (b.t == DURCH && t <= EPS) w += Befund("Die Bohrung von oben ist schon so tief wie das Teil; „durch“ von unten hat keine Länge mehr.", p.bohrungOben.map { it.t } + p.stufen.map { it.h })
            tiefe += t
        }
        return tiefe
    }
    val unten = bohrungen(p.bohrungUnten, true)
    val oben = bohrungen(p.bohrungOben, false)
    if (unten > gesamt + EPS) w += Befund("Die Bohrung von unten (${mm(unten)} mm) ist tiefer als das Teil hoch ist (${mm(gesamt)} mm).",
        p.bohrungUnten.map { it.t }.filter { it != DURCH } + p.stufen.map { it.h })
    if (oben > gesamt + EPS) w += Befund("Die Bohrung von oben (${mm(oben)} mm) ist tiefer als das Teil hoch ist (${mm(gesamt)} mm).",
        p.bohrungOben.map { it.t } + p.stufen.map { it.h })
    if (unten <= gesamt + EPS && oben <= gesamt + EPS && unten + oben > gesamt + EPS)
        w += Befund("Bohrungen von unten (${mm(unten)} mm) und oben (${mm(oben)} mm) sind zusammen tiefer als die Höhe (${mm(gesamt)} mm). Gehen sie ineinander über, die Tiefen so angeben, dass sie zusammen genau die Höhe ergeben.",
            (p.bohrungUnten + p.bohrungOben).map { it.t }.filter { it != DURCH } + p.stufen.map { it.h })
}

private fun pruefePlatte(p: Bauplan.Platte, v: Map<String, Double>, w: MutableList<Befund>) {
    val l = v[p.l] ?: return; val b = v[p.b] ?: return
    val loecher = p.loecher.mapNotNull { lo -> lochMitte(lo, l, b, v)?.let { Triple(lo, it, (v[lo.d] ?: 0.0) / 2) } }
    loecher.forEach { (lo, m, r) ->
        if (m.first - r < MIN_WAND - EPS || m.first + r > l - MIN_WAND + EPS || m.second - r < MIN_WAND - EPS || m.second + r > b - MIN_WAND + EPS)
            w += Befund("Loch ${lo.d} (Ø ${mm(2 * r)}) lässt mit dieser Lage keinen Rand von mindestens ${mm(MIN_WAND)} mm.", listOfNotNull(lo.d, lo.x.takeIf { it != MITTE }, lo.y.takeIf { it != MITTE }, p.l, p.b))
    }
    for (i in loecher.indices) for (j in i + 1 until loecher.size) {
        val (a, ma, ra) = loecher[i]; val (c, mc, rc) = loecher[j]
        if (hypot(ma.first - mc.first, ma.second - mc.second) < ra + rc + MIN_WAND - EPS)
            w += Befund("Die Löcher ${a.d} und ${c.d} überschneiden sich oder lassen weniger als ${mm(MIN_WAND)} mm Steg.", listOf(a.d, a.x, a.y, c.d, c.x, c.y).filter { it != MITTE })
    }
}

internal fun lochMitte(lo: Loch, l: Double, b: Double, v: Map<String, Double>): Pair<Double, Double>? {
    val x = if (lo.x == MITTE) l / 2 else v[lo.x] ?: return null
    val y = if (lo.y == MITTE) b / 2 else v[lo.y] ?: return null
    return x to y
}

// ------------------------------------------------------------------ Drehprofil

data class PP(val r: W, val z: W)

/** Eine Kante des Halbschnitts (r ≥ 0, z nach oben); [aussen] = Außenkontur samt Boden und Deckel, sonst Bohrung. */
class ProfilSeg(val a: PP, val b: PP, val aussen: Boolean) {
    val achse get() = a.r.v < EPS && b.r.v < EPS
    val senkrecht get() = abs(a.r.v - b.r.v) < EPS
}

/**
 * Geschlossenes Halbschnitt-Profil gegen den Uhrzeigersinn (Material links), nur achsparallele Kanten.
 * Voraussetzung: [pruefen] ohne Befund.
 */
fun drehprofil(p: Bauplan.Drehteil, v: Map<String, Double>): List<ProfilSeg> {
    fun w(b: String) = W(v.getValue(b), b)
    val radien = p.stufen.map { w(it.d).halb() }
    val grenzen = p.stufen.runningFold(W.NULL) { z, s -> z + w(s.h) }
    val hoehe = grenzen.last()
    // Bohrungen von unten: (Radius, Tiefe kumuliert)
    var t = W.NULL
    val oben = p.bohrungOben.map { b -> t = t + w(b.t); w(b.d).halb() to t }
    val obenGesamt = t
    t = W.NULL
    // „durch“ von unten endet an der Bohrung von oben (bzw. oben am Teil).
    val unten = p.bohrungUnten.map { b -> t = if (b.t == DURCH) hoehe - obenGesamt else t + w(b.t); w(b.d).halb() to t }
    val tiefeUnten = unten.lastOrNull()?.second ?: W.NULL
    val tiefeOben = oben.lastOrNull()?.second ?: W.NULL
    val verbunden = tiefeUnten.v + tiefeOben.v >= hoehe.v - EPS

    val pkt = mutableListOf<Pair<PP, Boolean>>() // Punkt + Art der Kante, die dort beginnt
    fun add(r: W, z: W, aussen: Boolean) { pkt += PP(r, z) to aussen }
    val rStart = unten.firstOrNull()?.first ?: if (verbunden) oben.last().first else W.NULL
    add(rStart, W.NULL, true)
    radien.forEachIndexed { i, r ->
        add(r, grenzen[i], true)
        add(r, grenzen[i + 1], true)
    }
    // Deckel: von außen nach innen bis zur oberen Bohrung bzw. Achse; danach innen
    val rDeckel = oben.firstOrNull()?.first ?: if (verbunden) unten.last().first else W.NULL
    add(rDeckel, hoehe, false)
    oben.forEachIndexed { i, (r, tiefe) ->
        if (i > 0) add(r, hoehe - oben[i - 1].second, false)
        add(r, hoehe - tiefe, false)
    }
    if (!verbunden) {
        add(W.NULL, hoehe - tiefeOben, false)
        add(W.NULL, tiefeUnten, false)
    }
    for (i in unten.indices.reversed()) {
        val (r, tiefe) = unten[i]
        add(r, tiefe, false)
        add(r, if (i > 0) unten[i - 1].second else W.NULL, false)
    }
    return bereinigen(pkt)
}

/** Entfernt Kanten der Länge null und fasst gleich gerichtete Nachbarkanten zusammen. */
private fun bereinigen(roh: List<Pair<PP, Boolean>>): List<ProfilSeg> {
    val p = roh.toMutableList()
    var geaendert = true
    fun gleich(a: PP, b: PP) = abs(a.r.v - b.r.v) < EPS && abs(a.z.v - b.z.v) < EPS
    while (geaendert && p.size > 2) {
        geaendert = false
        for (i in p.indices) {
            val n = (i + 1) % p.size
            if (gleich(p[i].first, p[n].first)) {
                // Die Kante i hat Länge null: Punkt i fällt weg, die Kante davor endet nun in n.
                p.removeAt(i); geaendert = true; break
            }
        }
        if (geaendert) continue
        for (i in p.indices) {
            val vor = p[(i - 1 + p.size) % p.size].first; val hier = p[i].first; val nach = p[(i + 1) % p.size].first
            val senkrecht = abs(vor.r.v - hier.r.v) < EPS && abs(hier.r.v - nach.r.v) < EPS
            val waagrecht = abs(vor.z.v - hier.z.v) < EPS && abs(hier.z.v - nach.z.v) < EPS
            if (senkrecht || waagrecht) {
                val vi = (i - 1 + p.size) % p.size
                p[vi] = p[vi].first to (p[vi].second || p[i].second)
                p.removeAt(i); geaendert = true; break
            }
        }
    }
    return p.indices.map { i -> ProfilSeg(p[i].first, p[(i + 1) % p.size].first, p[i].second) }
}

// ------------------------------------------------------------------ Dreiecksnetz

/**
 * Dreiecke (je 9 Koordinaten) mit Normalen je Ecke, Außenseite gegen den Uhrzeigersinn. [merkmal] nennt je Dreieck das Merkmal
 * (Loch, Bohrung, Außenstufe; -1 = keins) für Auswahl und Hervorhebung in der 3D-Ansicht; die Exporte lesen nur [pos].
 */
class Netz(val pos: FloatArray, val nor: FloatArray, val merkmal: IntArray = IntArray(pos.size / 9) { -1 }) {
    val dreiecke get() = pos.size / 9
    fun grenzen(): FloatArray {
        val g = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (i in pos.indices step 3) for (k in 0..2) { g[k] = min(g[k], pos[i + k]); g[k + 3] = max(g[k + 3], pos[i + k]) }
        return g
    }
}

private class NetzBau {
    val p = ArrayList<Float>(); val n = ArrayList<Float>(); val m = ArrayList<Int>()
    /** Merkmal der nächsten Dreiecke. */
    var marke = -1
    fun tri(a: DoubleArray, b: DoubleArray, c: DoubleArray, na: DoubleArray, nb: DoubleArray, nc: DoubleArray) {
        val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
        val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
        val fl = hypot(hypot(uy * vz - uz * vy, uz * vx - ux * vz), ux * vy - uy * vx)
        if (fl < 1e-12) return
        for (q in listOf(a, b, c)) q.forEach { p += it.toFloat() }
        for (q in listOf(na, nb, nc)) q.forEach { n += it.toFloat() }
        m += marke
    }
    fun tri(a: DoubleArray, b: DoubleArray, c: DoubleArray, nn: DoubleArray) = tri(a, b, c, nn, nn, nn)
    fun netz() = Netz(p.toFloatArray(), n.toFloatArray(), m.toIntArray())
}

const val KREIS_TEILE = 96

fun netz(g: Geometrie): Netz = when (val plan = g.plan) {
    is Bauplan.Drehteil -> drehBereiche(plan, g.werte).let { b -> drehnetz(drehprofil(plan, g.werte)) { b.marke(it) } }
    is Bauplan.Platte -> plattennetz(plan, g.werte)
    is Bauplan.Freiform -> NetzBau().also { bau ->
        val r = freiRaster(plan, g.werte)
        val glatt = freiNormalen(r)
        // Punkte der Deckfläche (z > 0 und Lage im Raster) bekommen die gemittelte Normale, Wand und Boden ihre Flächennormale.
        val lage = HashMap<Triple<Long, Long, Long>, DoubleArray>()
        fun schluessel(p: DoubleArray) = Triple(Math.round(p[0] * 1e6), Math.round(p[1] * 1e6), Math.round(p[2] * 1e6))
        for (k in r.x.indices) for (i in 0 until FREI_WINKEL) lage[schluessel(doubleArrayOf(r.x[k][i], r.y[k][i], r.z[k][i]))] = glatt.n[k][i]
        lage[schluessel(doubleArrayOf(r.mx, r.my, r.mz))] = glatt.mitte
        freiNetzDreiecke(r) { a, b, c ->
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]; val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            val l = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-12)
            val flach = doubleArrayOf(nx / l, ny / l, nz / l)
            // Deckfläche: Normale zeigt nach oben (Wand waagrecht, Boden nach unten).
            if (flach[2] > 0.05) bau.tri(a, b, c, lage[schluessel(a)] ?: flach, lage[schluessel(b)] ?: flach, lage[schluessel(c)] ?: flach)
            else bau.tri(a, b, c, flach)
        }
    }.netz()
}

private fun drehnetz(profil: List<ProfilSeg>, marke: (ProfilSeg) -> Int): Netz {
    val bau = NetzBau()
    val c = DoubleArray(KREIS_TEILE + 1) { cos(2 * PI * (it % KREIS_TEILE) / KREIS_TEILE) }
    val s = DoubleArray(KREIS_TEILE + 1) { sin(2 * PI * (it % KREIS_TEILE) / KREIS_TEILE) }
    profil.filter { !it.achse }.forEach { seg ->
        val ra = seg.a.r.v; val za = seg.a.z.v; val rb = seg.b.r.v; val zb = seg.b.z.v
        val dr = rb - ra; val dz = zb - za; val l = hypot(dr, dz)
        val nr = dz / l; val nz = -dr / l
        bau.marke = marke(seg)
        for (i in 0 until KREIS_TEILE) {
            val a0 = doubleArrayOf(ra * c[i], ra * s[i], za); val a1 = doubleArrayOf(ra * c[i + 1], ra * s[i + 1], za)
            val b0 = doubleArrayOf(rb * c[i], rb * s[i], zb); val b1 = doubleArrayOf(rb * c[i + 1], rb * s[i + 1], zb)
            val n0 = doubleArrayOf(nr * c[i], nr * s[i], nz); val n1 = doubleArrayOf(nr * c[i + 1], nr * s[i + 1], nz)
            bau.tri(a0, a1, b1, n0, n1, n1)
            bau.tri(a0, b1, b0, n0, n1, n0)
        }
    }
    return bau.netz()
}

private fun plattennetz(p: Bauplan.Platte, v: Map<String, Double>): Netz {
    val l = v.getValue(p.l); val b = v.getValue(p.b); val h = v.getValue(p.h)
    val bau = NetzBau()
    val n = KREIS_TEILE / 2
    val kreise = p.loecher.map { lo ->
        val (x, y) = lochMitte(lo, l, b, v)!!
        val r = v.getValue(lo.d) / 2
        // Im Uhrzeigersinn (Loch im gegen den Uhrzeigersinn laufenden Außenrand)
        Triple(x, y, r) to List(n) { k -> val t = -2 * PI * k / n; doubleArrayOf(x + r * cos(t), y + r * sin(t)) }
    }
    val daten = ArrayList<Double>()
    listOf(0.0 to 0.0, l to 0.0, l to b, 0.0 to b).forEach { daten += it.first; daten += it.second }
    val lochStart = ArrayList<Int>()
    kreise.forEach { (_, pts) -> lochStart += daten.size / 2; pts.forEach { daten += it[0]; daten += it[1] } }
    val xy = daten.toDoubleArray()
    val tris = Earcut.dreiecke(xy, lochStart.toIntArray())
    for (i in tris.indices step 3) {
        var (i0, i1, i2) = Triple(tris[i], tris[i + 1], tris[i + 2])
        val f = (xy[2 * i1] - xy[2 * i0]) * (xy[2 * i2 + 1] - xy[2 * i0 + 1]) - (xy[2 * i1 + 1] - xy[2 * i0 + 1]) * (xy[2 * i2] - xy[2 * i0])
        if (f < 0) { val tmp = i1; i1 = i2; i2 = tmp }
        fun pt(k: Int, z: Double) = doubleArrayOf(xy[2 * k], xy[2 * k + 1], z)
        bau.tri(pt(i0, h), pt(i1, h), pt(i2, h), doubleArrayOf(0.0, 0.0, 1.0))
        bau.tri(pt(i0, 0.0), pt(i2, 0.0), pt(i1, 0.0), doubleArrayOf(0.0, 0.0, -1.0))
    }
    plattenSeiten(l, b, h).forEach { (ecken, nn) ->
        bau.tri(ecken[0], ecken[1], ecken[2], nn); bau.tri(ecken[0], ecken[2], ecken[3], nn)
    }
    kreise.forEachIndexed { lochNr, (m, pts) ->
        bau.marke = lochNr
        for (k in pts.indices) {
            // Wand: Punkte laufen im Uhrzeigersinn; Normale zeigt in das Loch.
            val a = pts[k]; val c = pts[(k + 1) % pts.size]
            val na = doubleArrayOf((m.first - a[0]) / m.third, (m.second - a[1]) / m.third, 0.0)
            val nc = doubleArrayOf((m.first - c[0]) / m.third, (m.second - c[1]) / m.third, 0.0)
            val a0 = doubleArrayOf(a[0], a[1], 0.0); val a1 = doubleArrayOf(a[0], a[1], h)
            val c0 = doubleArrayOf(c[0], c[1], 0.0); val c1 = doubleArrayOf(c[0], c[1], h)
            bau.tri(a0, c1, a1, na, nc, na)
            bau.tri(a0, c0, c1, na, nc, nc)
        }
    }
    return bau.netz()
}

/** Die vier Seitenflächen einer Platte, Ecken gegen den Uhrzeigersinn von außen gesehen, mit Außennormale. */
internal fun plattenSeiten(l: Double, b: Double, h: Double): List<Pair<List<DoubleArray>, DoubleArray>> {
    fun p(x: Double, y: Double, z: Double) = doubleArrayOf(x, y, z)
    return listOf(
        listOf(p(0.0, 0.0, 0.0), p(l, 0.0, 0.0), p(l, 0.0, h), p(0.0, 0.0, h)) to p(0.0, -1.0, 0.0),
        listOf(p(0.0, b, 0.0), p(0.0, b, h), p(l, b, h), p(l, b, 0.0)) to p(0.0, 1.0, 0.0),
        listOf(p(0.0, 0.0, 0.0), p(0.0, 0.0, h), p(0.0, b, h), p(0.0, b, 0.0)) to p(-1.0, 0.0, 0.0),
        listOf(p(l, 0.0, 0.0), p(l, b, 0.0), p(l, b, h), p(l, 0.0, h)) to p(1.0, 0.0, 0.0),
    )
}

// ------------------------------------------------------------------ Technische Ansichten

enum class Linienart { KANTE, VERDECKT, MITTE }
enum class Seite { OBEN, UNTEN, LINKS, RECHTS }

sealed class Element {
    data class Strecke(val x1: Double, val y1: Double, val x2: Double, val y2: Double, val art: Linienart = Linienart.KANTE) : Element()
    data class Kreis(val cx: Double, val cy: Double, val r: Double, val art: Linienart = Linienart.KANTE) : Element()
    /** Geschnittenes Material (schraffiert). */
    data class Schnitt(val punkte: List<Pair<Double, Double>>) : Element()
}

/**
 * Maßlinie zwischen zwei Punkten der Ansicht. Waagrecht ([waagrecht]) misst x-Abstand, sonst y-Abstand. Die Linie liegt
 * außerhalb der Ansicht auf [seite] in Stufe [ebene] (Abstand in Bildschirmeinheiten, nicht in mm); [durchmesser] setzt „Ø“.
 */
data class Bemassung(
    val buchstabe: String, val x1: Double, val y1: Double, val x2: Double, val y2: Double,
    val waagrecht: Boolean, val seite: Seite, val ebene: Int, val durchmesser: Boolean = false,
)

class Ansicht(val titel: String, val elemente: List<Element>, val masse: List<Bemassung>) {
    /** Umriss der Geometrie in mm: minX, minY, maxX, maxY. */
    val grenzen: DoubleArray by lazy {
        val g = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
        fun dazu(x: Double, y: Double) { g[0] = min(g[0], x); g[1] = min(g[1], y); g[2] = max(g[2], x); g[3] = max(g[3], y) }
        elemente.forEach { el ->
            when (el) {
                is Element.Strecke -> { dazu(el.x1, el.y1); dazu(el.x2, el.y2) }
                is Element.Kreis -> { dazu(el.cx - el.r, el.cy - el.r); dazu(el.cx + el.r, el.cy + el.r) }
                is Element.Schnitt -> el.punkte.forEach { dazu(it.first, it.second) }
            }
        }
        g
    }
    fun ebenen(s: Seite) = masse.filter { it.seite == s }.maxOfOrNull { it.ebene + 1 } ?: 0
}

fun ansichten(g: Geometrie): List<Ansicht> = when (val plan = g.plan) {
    is Bauplan.Drehteil -> drehteilAnsichten(plan, g.werte)
    is Bauplan.Platte -> plattenAnsichten(plan, g.werte)
    is Bauplan.Freiform -> freiformAnsichten(plan, g.werte)
}

private fun drehteilAnsichten(p: Bauplan.Drehteil, v: Map<String, Double>): List<Ansicht> {
    val profil = drehprofil(p, v)
    val hoehe = p.stufen.sumOf { v.getValue(it.h) }
    val rMax = p.stufen.maxOf { v.getValue(it.d) } / 2
    val ueber = max(1.5, 0.06 * max(hoehe, 2 * rMax))
    val mitte = Element.Strecke(0.0, -ueber, 0.0, hoehe + ueber, Linienart.MITTE)

    // Vorderansicht: Außenkontur sichtbar, Bohrungen verdeckt
    fun kontur(verdecktInnen: Boolean): List<Element> = buildList {
        profil.filter { !it.achse }.forEach { s ->
            val art = if (s.aussen || !verdecktInnen) Linienart.KANTE else Linienart.VERDECKT
            if (s.senkrecht) {
                val r = s.a.r.v
                add(Element.Strecke(r, s.a.z.v, r, s.b.z.v, art)); add(Element.Strecke(-r, s.a.z.v, -r, s.b.z.v, art))
            } else {
                val r = max(s.a.r.v, s.b.r.v); val z = s.a.z.v
                if (verdecktInnen) add(Element.Strecke(-r, z, r, z, art))
                else {
                    val r0 = min(s.a.r.v, s.b.r.v)
                    add(Element.Strecke(r0, z, r, z, art)); add(Element.Strecke(-r, z, -r0, z, art))
                }
            }
        }
        add(mitte)
    }
    val grenzen = p.stufen.runningFold(0.0) { z, s -> z + v.getValue(s.h) }
    val durchmesser = p.stufen.mapIndexed { i, s -> Triple(s.d, v.getValue(s.d) / 2, grenzen[i]) }.distinctBy { it.first }
        .sortedBy { it.second }
    val aussenMasse = buildList {
        durchmesser.forEachIndexed { k, (b, r, z) -> add(Bemassung(b, -r, z, r, z, true, Seite.UNTEN, k, durchmesser = true)) }
        p.stufen.forEachIndexed { i, s ->
            val r = v.getValue(s.d) / 2
            add(Bemassung(s.h, r, grenzen[i], r, grenzen[i + 1], false, Seite.RECHTS, 0))
        }
    }
    val liste = mutableListOf(Ansicht("Vorderansicht", kontur(true), aussenMasse))

    val bohrungen = p.bohrungUnten.isNotEmpty() || p.bohrungOben.isNotEmpty()
    if (bohrungen) {
        val schnittR = profil.map { it.a.r.v to it.a.z.v }
        val schnittL = profil.map { -it.a.r.v to it.a.z.v }
        val innen = buildList {
            var t = 0.0
            var ebeneU = 0
            p.bohrungUnten.forEachIndexed { i, b ->
                val r = v.getValue(b.d) / 2
                val tiefe = if (b.t == DURCH) hoehe - t - p.bohrungOben.sumOf { o -> v.getValue(o.t) } else v.getValue(b.t)
                add(Bemassung(b.d, -r, t, r, t, true, Seite.UNTEN, ebeneU++, durchmesser = true))
                if (b.t != DURCH) add(Bemassung(b.t, -r, t, -r, t + tiefe, false, Seite.LINKS, i))
                t += tiefe
            }
            t = 0.0
            var ebeneO = 0
            p.bohrungOben.forEachIndexed { i, b ->
                val r = v.getValue(b.d) / 2
                val tiefe = v.getValue(b.t)
                add(Bemassung(b.d, -r, hoehe - t, r, hoehe - t, true, Seite.OBEN, ebeneO++, durchmesser = true))
                add(Bemassung(b.t, -r, hoehe - t, -r, hoehe - t - tiefe, false, Seite.LINKS, p.bohrungUnten.size + i))
                t += tiefe
            }
            p.stufen.forEachIndexed { i, s ->
                val r = v.getValue(s.d) / 2
                add(Bemassung(s.h, r, grenzen[i], r, grenzen[i + 1], false, Seite.RECHTS, 0))
            }
        }
        liste += Ansicht("Schnitt A–A (Mitte)", listOf(Element.Schnitt(schnittR), Element.Schnitt(schnittL)) + kontur(false), innen)
    }

    // Draufsicht: Kreise um die Achse
    val kreise = buildList {
        p.stufen.forEachIndexed { i, s ->
            val r = v.getValue(s.d) / 2
            val verdeckt = p.stufen.drop(i + 1).any { v.getValue(it.d) / 2 > r + EPS }
            add(Element.Kreis(0.0, 0.0, r, if (verdeckt) Linienart.VERDECKT else Linienart.KANTE))
        }
        val obenMin = p.bohrungOben.minOfOrNull { v.getValue(it.d) / 2 }
        p.bohrungOben.forEach { add(Element.Kreis(0.0, 0.0, v.getValue(it.d) / 2)) }
        val tiefeO = p.bohrungOben.sumOf { v.getValue(it.t) }
        val tiefeU = if (p.bohrungUnten.any { it.t == DURCH }) hoehe - tiefeO else p.bohrungUnten.sumOf { v.getValue(it.t) }
        val durch = tiefeU + tiefeO >= hoehe - EPS
        p.bohrungUnten.forEach {
            val r = v.getValue(it.d) / 2
            val sichtbar = durch && (obenMin == null || r <= obenMin + EPS) && p.bohrungUnten.all { o -> v.getValue(o.d) / 2 >= r - EPS }
            add(Element.Kreis(0.0, 0.0, r, if (sichtbar) Linienart.KANTE else Linienart.VERDECKT))
        }
        val m = rMax * 1.12
        add(Element.Strecke(-m, 0.0, m, 0.0, Linienart.MITTE)); add(Element.Strecke(0.0, -m, 0.0, m, Linienart.MITTE))
    }
    val draufMasse = buildList {
        durchmesser.forEachIndexed { k, (b, r, _) -> add(Bemassung(b, -r, 0.0, r, 0.0, true, Seite.UNTEN, k, durchmesser = true)) }
        p.bohrungOben.firstOrNull()?.let { b -> val r = v.getValue(b.d) / 2; add(Bemassung(b.d, -r, 0.0, r, 0.0, true, Seite.OBEN, 0, durchmesser = true)) }
    }
    liste += Ansicht("Draufsicht", kreise, draufMasse)
    return liste
}

private fun plattenAnsichten(p: Bauplan.Platte, v: Map<String, Double>): List<Ansicht> {
    val l = v.getValue(p.l); val b = v.getValue(p.b); val h = v.getValue(p.h)
    val loecher = p.loecher.map { lo -> Triple(lo, lochMitte(lo, l, b, v)!!, v.getValue(lo.d) / 2) }
    val ueber = max(1.0, 0.04 * max(l, b))
    fun rechteck(w: Double, hh: Double) = listOf(
        Element.Strecke(0.0, 0.0, w, 0.0), Element.Strecke(w, 0.0, w, hh), Element.Strecke(w, hh, 0.0, hh), Element.Strecke(0.0, hh, 0.0, 0.0),
    )
    val drauf = buildList {
        addAll(rechteck(l, b))
        loecher.forEach { (_, m, r) ->
            add(Element.Kreis(m.first, m.second, r))
            add(Element.Strecke(m.first - r - ueber, m.second, m.first + r + ueber, m.second, Linienart.MITTE))
            add(Element.Strecke(m.first, m.second - r - ueber, m.first, m.second + r + ueber, Linienart.MITTE))
        }
    }
    val draufMasse = buildList {
        add(Bemassung(p.l, 0.0, 0.0, l, 0.0, true, Seite.UNTEN, 0))
        add(Bemassung(p.b, l, 0.0, l, b, false, Seite.RECHTS, 0))
        var oben = 0; var links = 0
        loecher.distinctBy { it.first.d }.forEach { (lo, m, r) ->
            add(Bemassung(lo.d, m.first - r, m.second, m.first + r, m.second, true, Seite.OBEN, oben++, durchmesser = true))
        }
        loecher.filter { it.first.x != MITTE }.distinctBy { it.first.x }.forEach { (lo, m, _) ->
            add(Bemassung(lo.x, 0.0, b, m.first, m.second, true, Seite.OBEN, oben++))
        }
        loecher.filter { it.first.y != MITTE }.distinctBy { it.first.y }.forEach { (lo, m, _) ->
            add(Bemassung(lo.y, 0.0, 0.0, m.first, m.second, false, Seite.LINKS, links++))
        }
    }
    val vorne = buildList {
        addAll(rechteck(l, h))
        loecher.forEach { (_, m, r) ->
            add(Element.Strecke(m.first - r, 0.0, m.first - r, h, Linienart.VERDECKT))
            add(Element.Strecke(m.first + r, 0.0, m.first + r, h, Linienart.VERDECKT))
            add(Element.Strecke(m.first, -ueber, m.first, h + ueber, Linienart.MITTE))
        }
    }
    val seite = buildList {
        addAll(rechteck(b, h))
        loecher.forEach { (_, m, r) ->
            add(Element.Strecke(m.second - r, 0.0, m.second - r, h, Linienart.VERDECKT))
            add(Element.Strecke(m.second + r, 0.0, m.second + r, h, Linienart.VERDECKT))
            add(Element.Strecke(m.second, -ueber, m.second, h + ueber, Linienart.MITTE))
        }
    }
    return listOf(
        Ansicht("Draufsicht", drauf, draufMasse),
        Ansicht("Vorderansicht", vorne, listOf(Bemassung(p.l, 0.0, 0.0, l, 0.0, true, Seite.UNTEN, 0), Bemassung(p.h, l, 0.0, l, h, false, Seite.RECHTS, 0))),
        Ansicht("Seitenansicht (von rechts)", seite, listOf(Bemassung(p.b, 0.0, 0.0, b, 0.0, true, Seite.UNTEN, 0), Bemassung(p.h, b, 0.0, b, h, false, Seite.RECHTS, 0))),
    )
}

/** Volumen in mm³ (zur Kontrolle der Exporte). */
fun volumen(g: Geometrie): Double {
    val plan = g.plan
    val v = g.werte
    return when (plan) {
        is Bauplan.Drehteil -> {
            // Pappus/Guldin über das Profil: V = 2π · ∮ r·z dr … einfacher: Summe der Ringe je waagrechter Schicht
            val prof = drehprofil(plan, v)
            var a = 0.0
            prof.forEach { s -> a += (s.a.r.v * s.a.r.v) * (s.b.z.v - s.a.z.v) }
            // ∮ r² dz über die geschlossene Kurve = Volumen/π mit Vorzeichen
            abs(a) * PI
        }
        is Bauplan.Platte -> {
            val l = v.getValue(plan.l); val b = v.getValue(plan.b); val h = v.getValue(plan.h)
            l * b * h - plan.loecher.sumOf { val r = v.getValue(it.d) / 2; PI * r * r * h }
        }
        is Bauplan.Freiform -> netzVolumen(netz(g))
    }
}
