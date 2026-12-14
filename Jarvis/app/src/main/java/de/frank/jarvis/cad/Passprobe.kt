package de.frank.jarvis.cad

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Merkmale (Löcher, Bohrungen, Außenstufen) und gezielte Passproben (reines Kotlin, alles in mm).
 * Eine Passprobe ist ein eigener, kleinerer Bauplan mit festen Werten, abgeleitet aus dem Original: Durchmesser, Tiefen und
 * Abstände der gewählten Merkmale bleiben 1:1, nur außen wird weggeschnitten. Netz, 3MF und Volumen kommen aus denselben
 * Funktionen wie beim Original. Der Entwurf selbst wird nie verändert.
 */

/** Ein Merkmal-Bereich eines Drehteils: Radius und z-Bereich (von unten gemessen). */
class DrehBereich(val id: Int, val r: Double, val z0: Double, val z1: Double)

/** Kennungen: Außenstufe i = i, Bohrung von unten j = 100 + j, Bohrung von oben k = 200 + k; Platte: Loch i = i. */
const val ID_UNTEN = 100
const val ID_OBEN = 200

class DrehBereiche(val hoehe: Double, val stufen: List<DrehBereich>, val unten: List<DrehBereich>, val oben: List<DrehBereich>) {
    /** Welches Merkmal eine Profilkante bildet (-1: Boden, Deckel, Absätze außen). */
    fun marke(s: ProfilSeg): Int {
        val ra = s.a.r.v; val rb = s.b.r.v; val za = s.a.z.v; val zb = s.b.z.v
        if (s.senkrecht) {
            val zm = (za + zb) / 2
            val liste = if (s.aussen) stufen else unten + oben
            return liste.firstOrNull { abs(it.r - ra) < 1e-6 && zm > it.z0 - EPS && zm < it.z1 + EPS }?.id ?: -1
        }
        if (s.aussen) return -1
        // Waagrechte Innenkante: Grund oder Absatz einer Bohrung gehört zur weiteren der beiden Bohrungen.
        val r = max(ra, rb)
        unten.firstOrNull { abs(it.r - r) < 1e-6 && abs(it.z1 - za) < 1e-6 }?.let { return it.id }
        oben.firstOrNull { abs(it.r - r) < 1e-6 && abs(it.z0 - za) < 1e-6 }?.let { return it.id }
        return -1
    }

    fun alle() = stufen + unten + oben
    fun innenRadius(z: Double): Double = (unten + oben).filter { z > it.z0 - EPS && z < it.z1 + EPS }.maxOfOrNull { it.r } ?: 0.0
}

fun drehBereiche(p: Bauplan.Drehteil, v: Map<String, Double>): DrehBereiche {
    val grenzen = p.stufen.runningFold(0.0) { z, s -> z + v.getValue(s.h) }
    val hoehe = grenzen.last()
    val stufen = p.stufen.mapIndexed { i, s -> DrehBereich(i, v.getValue(s.d) / 2, grenzen[i], grenzen[i + 1]) }
    val obenGesamt = p.bohrungOben.sumOf { v.getValue(it.t) }
    var t = 0.0
    val unten = p.bohrungUnten.mapIndexed { j, b ->
        val tiefe = if (b.t == DURCH) hoehe - obenGesamt - t else v.getValue(b.t)
        DrehBereich(ID_UNTEN + j, v.getValue(b.d) / 2, t, t + tiefe).also { t += tiefe }
    }
    t = 0.0
    val oben = p.bohrungOben.mapIndexed { k, b ->
        val tiefe = v.getValue(b.t)
        DrehBereich(ID_OBEN + k, v.getValue(b.d) / 2, hoehe - t - tiefe, hoehe - t).also { t += tiefe }
    }
    return DrehBereiche(hoehe, stufen, unten, oben)
}

/** Unsichtbare Scheibe in einer Öffnung (z waagrecht): Wer gerade durch ein Loch blickt, trifft sonst nichts. */
class Scheibe(val x: Double, val y: Double, val z: Double, val r: Double)

class Merkmal(
    val id: Int,
    val titel: String,
    /** Maßbuchstaben, die das Merkmal bestimmen (Durchmesser zuerst). */
    val buchstaben: List<String>,
    val scheiben: List<Scheibe>,
    /** Mittelpunkt für die Auswahl per Nähe, wenn der Finger knapp danebentippt; null = nur direkt. */
    val anker: DoubleArray?,
)

fun merkmale(g: Geometrie): List<Merkmal> = when (val p = g.plan) {
    is Bauplan.Platte -> {
        val l = g.werte.getValue(p.l); val b = g.werte.getValue(p.b); val h = g.werte.getValue(p.h)
        p.loecher.mapIndexed { i, lo ->
            val (x, y) = lochMitte(lo, l, b, g.werte)!!
            val r = g.werte.getValue(lo.d) / 2
            Merkmal(i, "Loch ${i + 1} (Ø ${lo.d})", listOf(lo.d, lo.x, lo.y).filter { it != MITTE },
                listOf(Scheibe(x, y, 0.0, r), Scheibe(x, y, h, r)), doubleArrayOf(x, y, h))
        }
    }
    is Bauplan.Drehteil -> {
        val db = drehBereiche(p, g.werte)
        val liste = mutableListOf<Merkmal>()
        p.bohrungUnten.forEachIndexed { j, bo ->
            val ber = db.unten[j]
            liste += Merkmal(ber.id, "Bohrung von unten ${j + 1} (Ø ${bo.d})", listOf(bo.d, bo.t).filter { it != DURCH },
                if (j == 0) listOf(Scheibe(0.0, 0.0, 0.0, ber.r)) else emptyList(), doubleArrayOf(0.0, 0.0, ber.z0))
        }
        p.bohrungOben.forEachIndexed { k, bo ->
            val ber = db.oben[k]
            liste += Merkmal(ber.id, "Bohrung von oben ${k + 1} (Ø ${bo.d})", listOf(bo.d, bo.t),
                if (k == 0) listOf(Scheibe(0.0, 0.0, db.hoehe, ber.r)) else emptyList(), doubleArrayOf(0.0, 0.0, ber.z1))
        }
        p.stufen.forEachIndexed { i, s -> liste += Merkmal(i, "Außenstufe ${i + 1} (Ø ${s.d})", listOf(s.d, s.h), emptyList(), null) }
        liste
    }
    is Bauplan.Freiform -> emptyList()
}

/** Eine fertig abgeleitete Passprobe. Alle Längen in mm. */
class Passprobe(
    val geometrie: Geometrie,
    val name: String,
    val dateiname: String,
    val merkmale: List<Merkmal>,
    /** Relevante Maße mit Buchstaben des Originals, gut lesbar. */
    val zeilen: List<String>,
    /** Wo geschnitten wird und was echte Kante bleibt. */
    val schnitt: List<String>,
    /** Schnittgrenzen im Koordinatensystem des Originals (Strecken je 6 Werte), für die Anzeige im Modell. */
    val grenzlinien: List<DoubleArray>,
    val volumenOriginal: Double,
    val volumenProbe: Double,
) {
    val anteil get() = volumenProbe / volumenOriginal
}

sealed class PassprobeErgebnis {
    class Ok(val probe: Passprobe) : PassprobeErgebnis()
    class Abgelehnt(val grund: String) : PassprobeErgebnis()
}

/** Ab diesem Volumenanteil lohnt eine Passprobe nicht: dann ehrlich das ganze Teil empfehlen. */
const val PROBE_HOECHSTANTEIL = 0.8
/** Schnittreste unter dieser Breite werden nicht abgeschnitten, sondern bleiben am Probestück (keine dünnen Splitter). */
const val PROBE_SPLITTER = 2.0

/** Material rund um ein Merkmal: halber Durchmesser, mindestens 4 mm, höchstens 10 mm. */
fun probeRand(d: Double) = (d / 2).coerceIn(4.0, 10.0)

fun passprobe(e: Entwurf, auswahl: Set<Int>): PassprobeErgebnis {
    if (auswahl.isEmpty()) return PassprobeErgebnis.Abgelehnt("Bitte zuerst ein Loch, eine Bohrung oder eine Außenstufe im Modell antippen.")
    val pr = pruefen(e)
    if (!pr.exportbereit) {
        val offen = (pr.widersprueche.map { it.text } + listOfNotNull(
            pr.ungemessen.takeIf { it.isNotEmpty() }?.let { (if (e.ausIdee) "noch festzulegen: " else "noch zu messen: ") + it.joinToString(", ") },
        )).joinToString("; ")
        return PassprobeErgebnis.Abgelehnt("Eine Passprobe braucht echte Maße: Alle Maße müssen ${if (e.ausIdee) "festgelegt" else "gemessen"} und widerspruchsfrei sein ($offen). Mit Schätzungen entstünde eine falsche Probe.")
    }
    val g = geometrie(e) ?: return PassprobeErgebnis.Abgelehnt("Das Modell lässt sich nicht bauen.")
    val alle = merkmale(g)
    val gewaehlt = alle.filter { it.id in auswahl }
    if (gewaehlt.size != auswahl.size) return PassprobeErgebnis.Abgelehnt("Die Auswahl passt nicht mehr zum Modell. Bitte neu antippen.")
    val erg = when (val p = g.plan) {
        is Bauplan.Platte -> plattenProbe(e, p, g.werte, gewaehlt)
        is Bauplan.Drehteil -> drehProbe(e, p, g.werte, gewaehlt)
        is Bauplan.Freiform -> PassprobeErgebnis.Abgelehnt("Eine Freiform hat keine Bohrungen oder Stufen, die sich als Passprobe herauslösen lassen.")
    }
    if (erg !is PassprobeErgebnis.Ok) return erg
    val probe = erg.probe
    // Sicherheitsnetz: Der Probeplan muss für sich widerspruchsfrei sein.
    widersprueche(probe.geometrie.plan, probe.geometrie.werte).firstOrNull()?.let {
        return PassprobeErgebnis.Abgelehnt("Dieses Merkmal lässt sich nicht sauber als Probestück herauslösen (${it.text}).")
    }
    if (probe.anteil > PROBE_HOECHSTANTEIL) return PassprobeErgebnis.Abgelehnt(
        "Das Probestück wäre fast so groß wie das ganze Teil (${(probe.anteil * 100).toInt()} % des Volumens). Hier spart eine Passprobe kaum Material; drucke besser das Teil selbst.")
    return erg
}

private fun wort(e: Entwurf, b: String) = e.mass(b)?.let { e.wertWort(it) } ?: "gemessen"

private fun plattenProbe(e: Entwurf, p: Bauplan.Platte, v: Map<String, Double>, gewaehlt: List<Merkmal>): PassprobeErgebnis {
    val l = v.getValue(p.l); val b = v.getValue(p.b); val h = v.getValue(p.h)
    class L(val nr: Int, val lo: Loch, val x: Double, val y: Double, val r: Double)
    val loecher = p.loecher.mapIndexed { i, lo -> val (x, y) = lochMitte(lo, l, b, v)!!; L(i, lo, x, y, v.getValue(lo.d) / 2) }
    val drin = gewaehlt.map { m -> loecher[m.id] }.toMutableList()
    fun fenster(): DoubleArray {
        var x0 = drin.minOf { it.x - it.r - probeRand(2 * it.r) }; var x1 = drin.maxOf { it.x + it.r + probeRand(2 * it.r) }
        var y0 = drin.minOf { it.y - it.r - probeRand(2 * it.r) }; var y1 = drin.maxOf { it.y + it.r + probeRand(2 * it.r) }
        if (x0 < PROBE_SPLITTER) x0 = 0.0; if (l - x1 < PROBE_SPLITTER) x1 = l
        if (y0 < PROBE_SPLITTER) y0 = 0.0; if (b - y1 < PROBE_SPLITTER) y1 = b
        return doubleArrayOf(x0, y0, max(x0, min(l, x1)), max(y0, min(b, y1)))
    }
    // Nachbarlöcher, die das Fenster anschneiden würden, kommen ganz hinein (ihre Lage zu den gewählten bleibt so erhalten).
    var f = fenster()
    var runden = 0
    while (true) {
        val angeschnitten = loecher.filter { it !in drin }.filter { lo ->
            val beruehrt = lo.x + lo.r > f[0] - MIN_WAND && lo.x - lo.r < f[2] + MIN_WAND && lo.y + lo.r > f[1] - MIN_WAND && lo.y - lo.r < f[3] + MIN_WAND
            beruehrt
        }
        if (angeschnitten.isEmpty()) break
        drin += angeschnitten
        f = fenster()
        if (++runden > loecher.size + 1) return PassprobeErgebnis.Abgelehnt("Die Löcher liegen so dicht, dass sich kein sauberes Probestück abgrenzen lässt.")
    }
    drin.sortBy { it.nr }
    val (x0, y0, x1, y1) = listOf(f[0], f[1], f[2], f[3])
    val pl = x1 - x0; val pb = y1 - y0
    val werte = mutableMapOf("p_l" to pl, "p_b" to pb, "p_h" to h)
    val probeLoecher = drin.mapIndexed { k, lo ->
        werte["p_d$k"] = 2 * lo.r; werte["p_x$k"] = lo.x - x0; werte["p_y$k"] = lo.y - y0
        Loch("p_d$k", "p_x$k", "p_y$k")
    }
    val plan = Bauplan.Platte("p_l", "p_b", "p_h", probeLoecher)
    val geo = Geometrie(plan, werte)
    val zeilen = mutableListOf<String>()
    zeilen += "Probestück ${mm(pl)} × ${mm(pb)} mm, Dicke ${p.h} = ${mm(h)} mm wie im Original (Maßstab 1:1, Einheit mm)."
    drin.forEach { lo ->
        val extra = if (gewaehlt.none { it.id == lo.nr }) " (liegt mit im Fenster)" else ""
        zeilen += "Loch ${lo.nr + 1}$extra: Ø ${lo.lo.d} = ${mm(2 * lo.r)} mm ${wort(e, lo.lo.d)}, Mitte ${mm(lo.x - x0)} mm ab linker und ${mm(lo.y - y0)} mm ab vorderer Probekante."
    }
    for (i in drin.indices) for (j in i + 1 until drin.size) {
        val a = drin[i]; val c = drin[j]
        zeilen += "Abstand Loch ${a.nr + 1} → Loch ${c.nr + 1}: ${mm(abs(c.x - a.x))} mm in x, ${mm(abs(c.y - a.y))} mm in y (wie im Original)."
    }
    val schnitt = mutableListOf<String>()
    fun kante(name: String, echt: Boolean, wo: String) { schnitt += "$name: " + if (echt) "echte Außenkante des Teils" else "Schnittkante bei $wo" }
    kante("Links", x0 <= EPS, "x = ${mm(x0)} mm"); kante("Rechts", x1 >= l - EPS, "x = ${mm(x1)} mm")
    kante("Vorne", y0 <= EPS, "y = ${mm(y0)} mm"); kante("Hinten", y1 >= b - EPS, "y = ${mm(y1)} mm")
    val linien = quader(x0, y0, 0.0, x1, y1, h)
    val name = "${e.name} – Passprobe " + gewaehlt.joinToString("+") { "Loch ${it.id + 1}" }
    return PassprobeErgebnis.Ok(Passprobe(geo, name, dateiname(e.name, gewaehlt.map { "loch${it.id + 1}" }), gewaehlt, zeilen, schnitt, linien,
        volumen(Geometrie(p, v)), volumen(geo)))
}

private fun drehProbe(e: Entwurf, p: Bauplan.Drehteil, v: Map<String, Double>, gewaehlt: List<Merkmal>): PassprobeErgebnis {
    val db = drehBereiche(p, v)
    val hoehe = db.hoehe
    val bereiche = gewaehlt.map { m -> db.alle().first { it.id == m.id } }
    val nurBohrungen = bereiche.all { it.id >= ID_UNTEN }
    // z-Band: gewählte Bereiche plus Rand, Reste unter PROBE_SPLITTER bleiben dran.
    val rand = probeRand(2 * bereiche.maxOf { it.r })
    var z0 = max(0.0, bereiche.minOf { it.z0 } - rand)
    var z1 = min(hoehe, bereiche.maxOf { it.z1 } + rand)
    if (z0 < PROBE_SPLITTER) z0 = 0.0
    if (hoehe - z1 < PROBE_SPLITTER) z1 = hoehe
    // Liegt eine Stufen- oder Bohrungskante knapp innerhalb des Bands, wandert die Schnittebene auf sie: sonst bliebe ein Absatz,
    // dünner als PROBE_SPLITTER, der sich nicht drucken lässt (der Rand um das Merkmal ist ≥ 4 mm, bleibt also ≥ 2 mm).
    val kanten = db.alle().flatMap { listOf(it.z0, it.z1) }
    kanten.filter { it > z0 + EPS && it < z0 + PROBE_SPLITTER }.maxOrNull()?.let { z0 = it }
    kanten.filter { it < z1 - EPS && it > z1 - PROBE_SPLITTER }.minOrNull()?.let { z1 = it }
    val band = z1 - z0
    if (band <= EPS) return PassprobeErgebnis.Abgelehnt("Dieser Bereich hat keine Höhe.")

    // Bei reinen Bohrungen wird außen abgedreht: weitester Bohrungsradius im Band plus Rand (Schnittfläche).
    val schnittpunkte = (listOf(z0, z1) + db.alle().flatMap { listOf(it.z0, it.z1) }.filter { it > z0 + EPS && it < z1 - EPS }).sorted()
        .fold(mutableListOf<Double>()) { acc, z -> if (acc.isEmpty() || z - acc.last() > 1e-9) acc += z; acc }
    val rInnenMax = (0 until schnittpunkte.size - 1).maxOf { db.innenRadius((schnittpunkte[it] + schnittpunkte[it + 1]) / 2) }
    val rSchnitt = if (nurBohrungen) rInnenMax + probeRand(2 * rInnenMax) else Double.MAX_VALUE
    var abgedreht = false
    data class Abschnitt(val z0: Double, val z1: Double, val ra: Double, val ri: Double)
    val abschnitte = (0 until schnittpunkte.size - 1).map { i ->
        val a = schnittpunkte[i]; val c = schnittpunkte[i + 1]; val zm = (a + c) / 2
        val raOrig = db.stufen.first { zm > it.z0 - EPS && zm < it.z1 + EPS }.r
        val ra = if (raOrig > rSchnitt + EPS) { abgedreht = true; rSchnitt } else raOrig
        Abschnitt(a, c, ra, db.innenRadius(zm))
    }
    // Stufen außen und Bohrungen innen als neuer Bauplan, gleiche Nachbarn zusammengefasst.
    val werte = mutableMapOf<String, Double>()
    val stufen = mutableListOf<Stufe>()
    var k = 0
    abschnitte.fold(mutableListOf<Abschnitt>()) { acc, s -> if (acc.isNotEmpty() && abs(acc.last().ra - s.ra) < 1e-9) acc[acc.lastIndex] = acc.last().copy(z1 = s.z1) else acc += s; acc }
        .forEach { s -> werte["p_sd$k"] = 2 * s.ra; werte["p_sh$k"] = s.z1 - s.z0; stufen += Stufe("p_sd$k", "p_sh$k"); k++ }
    val innen = abschnitte.fold(mutableListOf<Abschnitt>()) { acc, s -> if (acc.isNotEmpty() && abs(acc.last().ri - s.ri) < 1e-9) acc[acc.lastIndex] = acc.last().copy(z1 = s.z1) else acc += s; acc }
    // Von unten: alle Bohrungsabschnitte ab dem Bandboden bis zum ersten massiven; von oben entsprechend von der Bandoberkante.
    val vonUnten = innen.takeWhile { it.ri > EPS }
    val vonOben = if (vonUnten.size == innen.size) emptyList() else innen.reversed().takeWhile { it.ri > EPS }
    val unten = vonUnten.mapIndexed { j, s -> werte["p_ud$j"] = 2 * s.ri; werte["p_ut$j"] = s.z1 - s.z0; Bohrung("p_ud$j", "p_ut$j") }
    val oben = vonOben.mapIndexed { j, s -> werte["p_od$j"] = 2 * s.ri; werte["p_ot$j"] = s.z1 - s.z0; Bohrung("p_od$j", "p_ot$j") }
    val plan = Bauplan.Drehteil(stufen, unten, oben)
    val geo = Geometrie(plan, werte)

    val zeilen = mutableListOf<String>()
    zeilen += "Probestück: Höhe ${mm(band)} mm (Original z ${mm(z0)} bis ${mm(z1)} mm von unten), Maßstab 1:1, Einheit mm."
    gewaehlt.forEach { m ->
        val ber = bereiche.first { it.id == m.id }
        val d = m.buchstaben.first()
        val tiefe = when {
            m.id >= ID_OBEN -> p.bohrungOben[m.id - ID_OBEN].t.let { t -> "Tiefe $t = ${mm(ber.z1 - ber.z0)} mm ${wort(e, t)}" }
            m.id >= ID_UNTEN -> p.bohrungUnten[m.id - ID_UNTEN].t.let { t -> if (t == DURCH) "durchgehend, ${mm(ber.z1 - ber.z0)} mm lang" else "Tiefe $t = ${mm(ber.z1 - ber.z0)} mm ${wort(e, t)}" }
            else -> p.stufen[m.id].h.let { h -> "Höhe $h = ${mm(ber.z1 - ber.z0)} mm ${wort(e, h)}" }
        }
        zeilen += "${m.titel.substringBefore(" (")}: Ø $d = ${mm(2 * ber.r)} mm ${wort(e, d)}, $tiefe – unverändert."
    }
    val schnitt = mutableListOf<String>()
    schnitt += if (z0 <= EPS) "Unten: echte Unterseite des Teils" else "Unten: Schnittebene bei z = ${mm(z0)} mm"
    schnitt += if (z1 >= hoehe - EPS) "Oben: echte Oberseite des Teils" else "Oben: Schnittebene bei z = ${mm(z1)} mm"
    schnitt += if (abgedreht) "Außen: auf Ø ${mm(2 * rSchnitt)} mm abgedreht (Schnittfläche, nicht das Außenmaß des Teils)" else "Außen: Außenkontur wie im Original"
    val rZeige = abschnitte.maxOf { it.ra }
    val linien = buildList {
        for (z in listOf(z0, z1)) addAll(kreisLinien(rZeige, z))
    }
    val name = "${e.name} – Passprobe " + gewaehlt.joinToString("+") { it.titel.substringBefore(" (") }
    val teile = gewaehlt.map { m -> when { m.id >= ID_OBEN -> "oben${m.id - ID_OBEN + 1}"; m.id >= ID_UNTEN -> "unten${m.id - ID_UNTEN + 1}"; else -> "stufe${m.id + 1}" } }
    return PassprobeErgebnis.Ok(Passprobe(geo, name, dateiname(e.name, teile), gewaehlt, zeilen, schnitt, linien, volumen(Geometrie(p, v)), volumen(geo)))
}

private fun dateiname(teil: String, merkmale: List<String>): String {
    val basis = teil.lowercase().map { c -> if (c.isLetterOrDigit()) c else '-' }.joinToString("").replace(Regex("-+"), "-").trim('-').ifBlank { "teil" }.take(40)
    return "passprobe-$basis-${merkmale.joinToString("-")}.3mf"
}

/** Die zwölf Kanten eines Quaders als Strecken. */
fun quader(x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double): List<DoubleArray> {
    val e = listOf(
        doubleArrayOf(x0, y0, z0), doubleArrayOf(x1, y0, z0), doubleArrayOf(x1, y1, z0), doubleArrayOf(x0, y1, z0),
        doubleArrayOf(x0, y0, z1), doubleArrayOf(x1, y0, z1), doubleArrayOf(x1, y1, z1), doubleArrayOf(x0, y1, z1),
    )
    val paare = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 0, 4 to 5, 5 to 6, 6 to 7, 7 to 4, 0 to 4, 1 to 5, 2 to 6, 3 to 7)
    return paare.map { (a, c) -> e[a] + e[c] }
}

/** Kreis um die z-Achse als Strecken (48 Teile). */
fun kreisLinien(r: Double, z: Double, teile: Int = 48): List<DoubleArray> = (0 until teile).map { i ->
    val a = 2 * PI * i / teile; val c = 2 * PI * (i + 1) / teile
    doubleArrayOf(r * kotlin.math.cos(a), r * kotlin.math.sin(a), z, r * kotlin.math.cos(c), r * kotlin.math.sin(c), z)
}
