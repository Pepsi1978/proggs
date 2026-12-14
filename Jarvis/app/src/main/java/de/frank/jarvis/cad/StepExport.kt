package de.frank.jarvis.cad

import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * STEP AP214 (ISO 10303-21) mit echter Randflächen-Geometrie: Ebenen und Zylinder, Kreise und Geraden, geschlossene Hülle
 * (MANIFOLD_SOLID_BREP), Einheit Millimeter. Kein Dreiecksnetz. Vollkreise tragen eine Naht wie bei üblichen CAD-Kernen.
 */
object StepExport {

    fun schreiben(g: Geometrie, name: String, zeitstempel: String): String {
        val s = Schreiber()
        val flaechen = when (val p = g.plan) {
            is Bauplan.Drehteil -> s.drehteil(drehprofil(p, g.werte))
            is Bauplan.Platte -> s.platte(p, g.werte)
            // Freiformen bestehen aus einem Dreiecksnetz, nicht aus Ebenen und Zylindern: dafür gibt es kein STEP.
            is Bauplan.Freiform -> throw IllegalArgumentException("STEP gibt es für Freiformen nicht.")
        }
        return s.datei(flaechen, name, zeitstempel)
    }

    private class Schreiber {
        private val daten = StringBuilder()
        private var n = 0
        private val richtungen = HashMap<String, Int>()

        fun e(text: String): Int { n++; daten.append('#').append(n).append('=').append(text).append(";\n"); return n }

        fun pt(x: Double, y: Double, z: Double) = e("CARTESIAN_POINT('',(${r(x)},${r(y)},${r(z)}))")
        fun dir(x: Double, y: Double, z: Double): Int {
            val k = "${r(x)},${r(y)},${r(z)}"
            return richtungen.getOrPut(k) { e("DIRECTION('',($k))") }
        }
        fun ax(o: DoubleArray, z: DoubleArray, x: DoubleArray) =
            e("AXIS2_PLACEMENT_3D('',#${pt(o[0], o[1], o[2])},#${dir(z[0], z[1], z[2])},#${dir(x[0], x[1], x[2])})")
        fun vertex(x: Double, y: Double, z: Double) = e("VERTEX_POINT('',#${pt(x, y, z)})")
        fun kreisKante(mx: Double, my: Double, z: Double, rad: Double, v: Int): Int {
            val c = e("CIRCLE('',#${ax(d(mx, my, z), Z, X)},${r(rad)})")
            return e("EDGE_CURVE('',#$v,#$v,#$c,.T.)")
        }
        fun gerade(von: DoubleArray, bis: DoubleArray, va: Int, vb: Int): Int {
            val dx = bis[0] - von[0]; val dy = bis[1] - von[1]; val dz = bis[2] - von[2]
            val l = hypot(hypot(dx, dy), dz)
            val vec = e("VECTOR('',#${dir(dx / l, dy / l, dz / l)},${r(l)})")
            val line = e("LINE('',#${pt(von[0], von[1], von[2])},#$vec)")
            return e("EDGE_CURVE('',#$va,#$vb,#$line,.T.)")
        }
        fun schleife(kanten: List<Pair<Int, Boolean>>): Int {
            val oe = kanten.map { (k, vor) -> e("ORIENTED_EDGE('',*,*,#$k,${if (vor) ".T." else ".F."})") }
            return e("EDGE_LOOP('',(${oe.joinToString(",") { "#$it" }}))")
        }
        fun flaeche(aussen: Int, innen: List<Int>, flaeche: Int, gleich: Boolean): Int {
            val grenzen = listOf(e("FACE_OUTER_BOUND('',#$aussen,.T.)")) + innen.map { e("FACE_BOUND('',#$it,.T.)") }
            return e("ADVANCED_FACE('',(${grenzen.joinToString(",") { "#$it" }}),#$flaeche,${if (gleich) ".T." else ".F."})")
        }
        fun ebene(o: DoubleArray, normale: DoubleArray, x: DoubleArray) = e("PLANE('',#${ax(o, normale, x)})")
        fun zylinder(mx: Double, my: Double, rad: Double) = e("CYLINDRICAL_SURFACE('',#${ax(d(mx, my, 0.0), Z, X)},${r(rad)})")

        /** Drehteil: jede Profilkante wird eine Ebene (Ring/Scheibe) oder ein Zylinder; jede Ecke mit r > 0 ein Vollkreis. */
        fun drehteil(profil: List<ProfilSeg>): List<Int> {
            val kreise = HashMap<Int, Int>()     // Profilecke -> Kreiskante
            val ecken = HashMap<Int, Int>()      // Profilecke -> Vertex
            profil.forEachIndexed { i, s ->
                if (s.a.r.v > EPS) {
                    val v = vertex(s.a.r.v, 0.0, s.a.z.v)
                    ecken[i] = v
                    kreise[i] = kreisKante(0.0, 0.0, s.a.z.v, s.a.r.v, v)
                }
            }
            val n = profil.size
            val flaechen = ArrayList<Int>()
            profil.forEachIndexed { i, s ->
                if (s.achse) return@forEachIndexed
                val j = (i + 1) % n
                if (s.senkrecht) {
                    val rad = s.a.r.v
                    val hoch = s.b.z.v > s.a.z.v
                    val unten = if (hoch) i else j
                    val oben = if (hoch) j else i
                    val zu = min(s.a.z.v, s.b.z.v); val zo = max(s.a.z.v, s.b.z.v)
                    val naht = gerade(d(rad, 0.0, zu), d(rad, 0.0, zo), ecken.getValue(unten), ecken.getValue(oben))
                    val ku = kreise.getValue(unten); val ko = kreise.getValue(oben)
                    val loop = if (hoch) schleife(listOf(ku to true, naht to true, ko to false, naht to false))
                    else schleife(listOf(naht to true, ko to true, naht to false, ku to false))
                    flaechen += flaeche(loop, emptyList(), zylinder(0.0, 0.0, rad), hoch)
                } else {
                    val z = s.a.z.v
                    val nachAussen = s.b.r.v > s.a.r.v
                    val nz = if (nachAussen) -1.0 else 1.0
                    val aussenEcke = if (s.a.r.v > s.b.r.v) i else j
                    val innenEcke = if (s.a.r.v > s.b.r.v) j else i
                    val aussen = schleife(listOf(kreise.getValue(aussenEcke) to (nz > 0)))
                    val innen = kreise[innenEcke]?.let { listOf(schleife(listOf(it to (nz < 0)))) } ?: emptyList()
                    flaechen += flaeche(aussen, innen, ebene(d(0.0, 0.0, z), d(0.0, 0.0, nz), X), true)
                }
            }
            return flaechen
        }

        /** Platte: sechs Ebenen, Löcher als Zylinder mit Kreisen in Deck- und Bodenfläche. */
        fun platte(p: Bauplan.Platte, v: Map<String, Double>): List<Int> {
            val l = v.getValue(p.l); val b = v.getValue(p.b); val h = v.getValue(p.h)
            fun ecke(k: Int) = d(if (k and 1 != 0) l else 0.0, if (k and 2 != 0) b else 0.0, if (k and 4 != 0) h else 0.0)
            val vtx = IntArray(8) { val c = ecke(it); vertex(c[0], c[1], c[2]) }
            val kanten = HashMap<Pair<Int, Int>, Int>()
            fun kante(a: Int, c: Int): Pair<Int, Boolean> {
                val key = if (a < c) a to c else c to a
                val k = kanten.getOrPut(key) { gerade(ecke(key.first), ecke(key.second), vtx[key.first], vtx[key.second]) }
                return k to (a < c)
            }
            fun ring(idx: List<Int>) = schleife(idx.indices.map { kante(idx[it], idx[(it + 1) % idx.size]) })
            val loecher = p.loecher.map { lo ->
                val (x, y) = lochMitte(lo, l, b, v)!!
                val rad = v.getValue(lo.d) / 2
                val vu = vertex(x + rad, y, 0.0); val vo = vertex(x + rad, y, h)
                val ku = kreisKante(x, y, 0.0, rad, vu); val ko = kreisKante(x, y, h, rad, vo)
                val naht = gerade(d(x + rad, y, 0.0), d(x + rad, y, h), vu, vo)
                val wand = flaeche(schleife(listOf(naht to true, ko to true, naht to false, ku to false)), emptyList(), zylinder(x, y, rad), false)
                Triple(ku, ko, wand)
            }
            val flaechen = ArrayList<Int>()
            flaechen += flaeche(ring(listOf(0, 2, 3, 1)), loecher.map { schleife(listOf(it.first to true)) }, ebene(d(0.0, 0.0, 0.0), d(0.0, 0.0, -1.0), X), true)
            flaechen += flaeche(ring(listOf(4, 5, 7, 6)), loecher.map { schleife(listOf(it.second to false)) }, ebene(d(0.0, 0.0, h), Z, X), true)
            flaechen += flaeche(ring(listOf(0, 1, 5, 4)), emptyList(), ebene(d(0.0, 0.0, 0.0), d(0.0, -1.0, 0.0), X), true)
            flaechen += flaeche(ring(listOf(2, 6, 7, 3)), emptyList(), ebene(d(0.0, b, 0.0), d(0.0, 1.0, 0.0), X), true)
            flaechen += flaeche(ring(listOf(0, 4, 6, 2)), emptyList(), ebene(d(0.0, 0.0, 0.0), d(-1.0, 0.0, 0.0), Y), true)
            flaechen += flaeche(ring(listOf(1, 3, 7, 5)), emptyList(), ebene(d(l, 0.0, 0.0), d(1.0, 0.0, 0.0), Y), true)
            loecher.forEach { flaechen += it.third }
            return flaechen
        }

        fun datei(flaechen: List<Int>, name: String, zeit: String): String {
            val hülle = e("CLOSED_SHELL('',(${flaechen.joinToString(",") { "#$it" }}))")
            val koerper = e("MANIFOLD_SOLID_BREP('${text(name)}',#$hülle)")
            val mm = e("(LENGTH_UNIT() NAMED_UNIT(*) SI_UNIT(.MILLI.,.METRE.))")
            val rad = e("(NAMED_UNIT(*) PLANE_ANGLE_UNIT() SI_UNIT($,.RADIAN.))")
            val sr = e("(NAMED_UNIT(*) SI_UNIT($,.STERADIAN.) SOLID_ANGLE_UNIT())")
            val gen = e("UNCERTAINTY_MEASURE_WITH_UNIT(LENGTH_MEASURE(1.E-06),#$mm,'distance_accuracy_value','Genauigkeit')")
            val ctx = e("(GEOMETRIC_REPRESENTATION_CONTEXT(3) GLOBAL_UNCERTAINTY_ASSIGNED_CONTEXT((#$gen)) " +
                "GLOBAL_UNIT_ASSIGNED_CONTEXT((#$mm,#$rad,#$sr)) REPRESENTATION_CONTEXT('Context3D','3D-Kontext, Millimeter'))")
            val ursprung = ax(d(0.0, 0.0, 0.0), Z, X)
            val darst = e("ADVANCED_BREP_SHAPE_REPRESENTATION('${text(name)}',(#$ursprung,#$koerper),#$ctx)")
            val appCtx = e("APPLICATION_CONTEXT('core data for automotive mechanical design processes')")
            e("APPLICATION_PROTOCOL_DEFINITION('international standard','automotive_design',2000,#$appCtx)")
            val prodCtx = e("PRODUCT_CONTEXT('',#$appCtx,'mechanical')")
            val produkt = e("PRODUCT('${text(name)}','${text(name)}','CAD Skill (Jarvis)',(#$prodCtx))")
            e("PRODUCT_RELATED_PRODUCT_CATEGORY('part',$,(#$produkt))")
            val form = e("PRODUCT_DEFINITION_FORMATION('','',#$produkt)")
            val defCtx = e("PRODUCT_DEFINITION_CONTEXT('part definition',#$appCtx,'design')")
            val def = e("PRODUCT_DEFINITION('design','',#$form,#$defCtx)")
            val shape = e("PRODUCT_DEFINITION_SHAPE('','',#$def)")
            e("SHAPE_DEFINITION_REPRESENTATION(#$shape,#$darst)")
            return "ISO-10303-21;\nHEADER;\n" +
                "FILE_DESCRIPTION(('CAD Skill - ${text(name)} - Masse in mm'),'2;1');\n" +
                "FILE_NAME('${text(name)}.step','$zeit',('Jarvis'),(''),'Jarvis CAD Skill','Jarvis','');\n" +
                "FILE_SCHEMA(('AUTOMOTIVE_DESIGN { 1 0 10303 214 1 1 1 1 }'));\nENDSEC;\nDATA;\n" +
                daten + "ENDSEC;\nEND-ISO-10303-21;\n"
        }
    }

    private val X = doubleArrayOf(1.0, 0.0, 0.0)
    private val Y = doubleArrayOf(0.0, 1.0, 0.0)
    private val Z = doubleArrayOf(0.0, 0.0, 1.0)
    private fun d(x: Double, y: Double, z: Double) = doubleArrayOf(x, y, z)

    /** STEP-Zahl: immer mit Dezimalpunkt. */
    private fun r(x: Double): String {
        val v = if (abs(x) < 1e-12) 0.0 else x
        val s = String.format(Locale.ROOT, "%.9f", v).trimEnd('0')
        return if (s.endsWith('.')) s else s
    }

    /** STEP-Zeichenkette: Hochkomma verdoppelt, Nicht-ASCII als \X2\…\X0\. */
    fun text(s: String): String {
        val b = StringBuilder()
        s.forEach { c ->
            when {
                c == '\'' -> b.append("''")
                c == '\\' -> b.append("\\\\")
                c.code in 32..126 -> b.append(c)
                else -> b.append("\\X2\\").append(String.format(Locale.ROOT, "%04X", c.code)).append("\\X0\\")
            }
        }
        return b.toString()
    }
}
