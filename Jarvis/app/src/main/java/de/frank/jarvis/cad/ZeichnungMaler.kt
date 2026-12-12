package de.frank.jarvis.cad

import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Zeichnet eine technische Ansicht samt Maßlinien auf eine beliebige Fläche (Bildschirm, PDF, SVG). Alle drei Ausgaben nutzen
 * genau diesen Maler, damit Geometrie, Maßlinien und Buchstaben überall übereinstimmen.
 */
interface Zeichenflaeche {
    fun linie(x1: Float, y1: Float, x2: Float, y2: Float, farbe: Int, breite: Float, strich: FloatArray? = null)
    fun kreis(cx: Float, cy: Float, r: Float, farbe: Int, breite: Float, strich: FloatArray? = null)
    fun schraffur(punkte: List<Pair<Float, Float>>, farbe: Int, abstand: Float)
    fun flaeche(x: Float, y: Float, w: Float, h: Float, farbe: Int)
    fun text(x: Float, y: Float, text: String, groesse: Float, fett: Boolean, farbe: Int)
    fun textBreite(text: String, groesse: Float, fett: Boolean): Float
}

/** Fläche eines Maßbuchstabens auf der Zeichnung (zum Antippen). */
class Treffer(val buchstabe: String, val x: Float, val y: Float, val w: Float, val h: Float)

object ZeichnungMaler {
    const val PAPIER = 0xFFFFFFFF.toInt()
    const val RAHMEN = 0xFFCBD5E1.toInt()
    const val KANTE = 0xFF111827.toInt()
    const val VERDECKT = 0xFF6B7280.toInt()
    const val MITTE_FARBE = 0xFF94A3B8.toInt()
    const val SCHRAFFUR = 0xFF94A3B8.toInt()
    const val MASS = 0xFF1D4ED8.toInt()
    const val AUSWAHL = 0xFFC026D3.toInt()
    const val GEMESSEN = 0xFF166534.toInt()
    const val GESCHAETZT = 0xFFC2410C.toInt()
    const val OFFEN = 0xFFDC2626.toInt()

    const val LEGENDE = "grün = gemessen oder festgelegt, orange ≈ geschätzt oder Vorschlag (nicht gemessen), rot ? = offen"

    fun farbe(s: MassStatus) = when (s) { MassStatus.GEMESSEN -> GEMESSEN; MassStatus.GESCHAETZT -> GESCHAETZT; MassStatus.FEHLT -> OFFEN }

    /** Beschriftung eines Maßes: „A Ø24“, geschätzt „A ≈Ø24“, offen „A ?“. */
    fun beschriftung(e: Entwurf, b: String, durchmesser: Boolean): Pair<String, MassStatus> {
        val m = e.mass(b)
        val d = if (durchmesser) "Ø" else ""
        return when (m?.status) {
            MassStatus.GEMESSEN -> "$b $d${mm(m.wert!!)}" to MassStatus.GEMESSEN
            MassStatus.GESCHAETZT -> "$b ≈$d${mm(m.schaetzung!!)}" to MassStatus.GESCHAETZT
            else -> "$b ?" to MassStatus.FEHLT
        }
    }

    fun male(
        a: Ansicht, e: Entwurf, f: Zeichenflaeche,
        bx: Float, by: Float, bw: Float, bh: Float, u: Float, auswahl: String? = null,
    ): List<Treffer> {
        val treffer = ArrayList<Treffer>()
        f.flaeche(bx, by, bw, bh, PAPIER)
        f.linie(bx, by, bx + bw, by, RAHMEN, 1f * u); f.linie(bx + bw, by, bx + bw, by + bh, RAHMEN, 1f * u)
        f.linie(bx + bw, by + bh, bx, by + bh, RAHMEN, 1f * u); f.linie(bx, by + bh, bx, by, RAHMEN, 1f * u)
        val rand = 10f * u; val titel = 18f * u
        f.text(bx + rand, by + rand + 11f * u, a.titel, 12f * u, true, KANTE)
        val atb = 24f * u; val alr = 50f * u
        val eo = a.ebenen(Seite.OBEN); val eu = a.ebenen(Seite.UNTEN); val el = a.ebenen(Seite.LINKS); val er = a.ebenen(Seite.RECHTS)
        val extraL = if (el > 0) el * alr + 28f * u else 6f * u
        val extraR = if (er > 0) er * alr + 28f * u else 6f * u
        val extraO = if (eo > 0) eo * atb + 10f * u else 6f * u
        val extraU = if (eu > 0) eu * atb + 10f * u else 6f * u
        val g = a.grenzen
        val gw = max(g[2] - g[0], 1e-3); val gh = max(g[3] - g[1], 1e-3)
        val verfW = bw - 2 * rand - extraL - extraR
        val verfH = bh - 2 * rand - titel - extraO - extraU
        if (verfW <= 4 || verfH <= 4) return treffer
        val s = min(verfW / gw, verfH / gh).toFloat()
        val links = bx + rand + extraL + (verfW - (gw * s).toFloat()) / 2
        val oben = by + rand + titel + extraO + (verfH - (gh * s).toFloat()) / 2
        fun sx(x: Double) = links + ((x - g[0]) * s).toFloat()
        fun sy(y: Double) = oben + ((g[3] - y) * s).toFloat()
        val verdeckt = floatArrayOf(6f * u, 4f * u)
        val mitte = floatArrayOf(14f * u, 3f * u, 2f * u, 3f * u)

        a.elemente.filterIsInstance<Element.Schnitt>().forEach { sch ->
            f.schraffur(sch.punkte.map { sx(it.first) to sy(it.second) }, SCHRAFFUR, 6f * u)
        }
        a.elemente.forEach { el ->
            when (el) {
                is Element.Strecke -> when (el.art) {
                    Linienart.KANTE -> f.linie(sx(el.x1), sy(el.y1), sx(el.x2), sy(el.y2), KANTE, 1.7f * u)
                    Linienart.VERDECKT -> f.linie(sx(el.x1), sy(el.y1), sx(el.x2), sy(el.y2), VERDECKT, 1.1f * u, verdeckt)
                    Linienart.MITTE -> f.linie(sx(el.x1), sy(el.y1), sx(el.x2), sy(el.y2), MITTE_FARBE, 0.9f * u, mitte)
                }
                is Element.Kreis -> when (el.art) {
                    Linienart.KANTE -> f.kreis(sx(el.cx), sy(el.cy), (el.r * s).toFloat(), KANTE, 1.7f * u)
                    Linienart.VERDECKT -> f.kreis(sx(el.cx), sy(el.cy), (el.r * s).toFloat(), VERDECKT, 1.1f * u, verdeckt)
                    Linienart.MITTE -> f.kreis(sx(el.cx), sy(el.cy), (el.r * s).toFloat(), MITTE_FARBE, 0.9f * u, mitte)
                }
                is Element.Schnitt -> Unit
            }
        }

        val pfeil = 7f * u
        fun pfeilSpitze(x: Float, y: Float, richtungX: Float, richtungY: Float, farbe: Int, breite: Float) {
            // Offene Pfeilspitze in Richtung (richtungX, richtungY), Spitze bei (x, y)
            val w = 0.42f
            for (sg in listOf(-1f, 1f)) {
                val c = cos(w * sg); val sn = sin(w * sg)
                val dx = -(richtungX * c - richtungY * sn) * pfeil
                val dy = -(richtungX * sn + richtungY * c) * pfeil
                f.linie(x, y, x + dx, y + dy, farbe, breite)
            }
        }
        a.masse.forEach { m ->
            val gewaehlt = auswahl != null && m.buchstabe == auswahl
            val lf = if (gewaehlt) AUSWAHL else MASS
            val lb = (if (gewaehlt) 1.8f else 1f) * u
            val (text, status) = beschriftung(e, m.buchstabe, m.durchmesser)
            val groesse = (if (gewaehlt) 13.5f else 12f) * u
            val tb = f.textBreite(text, groesse, true) + 8f * u
            val th = groesse + 6f * u
            val lx: Float; val ly: Float
            if (m.waagrecht) {
                val xa = min(sx(m.x1), sx(m.x2)); val xb = max(sx(m.x1), sx(m.x2))
                val yl = if (m.seite == Seite.OBEN) sy(g[3]) - (m.ebene + 1) * atb else sy(g[1]) + (m.ebene + 1) * atb
                val vz = if (m.seite == Seite.OBEN) -1f else 1f
                for ((px, py) in listOf(sx(m.x1) to sy(m.y1), sx(m.x2) to sy(m.y2))) f.linie(px, py + vz * 2f * u, px, yl + vz * 4f * u, lf, 0.7f * u)
                f.linie(xa, yl, xb, yl, lf, lb)
                if (xb - xa > 2.6f * pfeil) { pfeilSpitze(xa, yl, -1f, 0f, lf, lb); pfeilSpitze(xb, yl, 1f, 0f, lf, lb) }
                else { pfeilSpitze(xa, yl, 1f, 0f, lf, lb); pfeilSpitze(xb, yl, -1f, 0f, lf, lb) }
                lx = (xa + xb) / 2; ly = yl
            } else {
                val ya = min(sy(m.y1), sy(m.y2)); val yb = max(sy(m.y1), sy(m.y2))
                val xl = if (m.seite == Seite.LINKS) sx(g[0]) - (m.ebene + 1) * alr else sx(g[2]) + (m.ebene + 1) * alr
                val vz = if (m.seite == Seite.LINKS) -1f else 1f
                for ((px, py) in listOf(sx(m.x1) to sy(m.y1), sx(m.x2) to sy(m.y2))) f.linie(px + vz * 2f * u, py, xl + vz * 4f * u, py, lf, 0.7f * u)
                f.linie(xl, ya, xl, yb, lf, lb)
                if (yb - ya > 2.6f * pfeil) { pfeilSpitze(xl, ya, 0f, -1f, lf, lb); pfeilSpitze(xl, yb, 0f, 1f, lf, lb) }
                else { pfeilSpitze(xl, ya, 0f, 1f, lf, lb); pfeilSpitze(xl, yb, 0f, -1f, lf, lb) }
                lx = xl; ly = (ya + yb) / 2
            }
            val rx = lx - tb / 2; val ry = ly - th / 2
            f.flaeche(rx, ry, tb, th, if (gewaehlt) 0xFFFCE7F3.toInt() else PAPIER)
            val rahmen = if (gewaehlt) AUSWAHL else farbe(status)
            f.linie(rx, ry, rx + tb, ry, rahmen, 0.8f * u); f.linie(rx + tb, ry, rx + tb, ry + th, rahmen, 0.8f * u)
            f.linie(rx + tb, ry + th, rx, ry + th, rahmen, 0.8f * u); f.linie(rx, ry + th, rx, ry, rahmen, 0.8f * u)
            f.text(rx + 4f * u, ry + th - 4.5f * u, text, groesse, true, farbe(status))
            treffer += Treffer(m.buchstabe, rx, ry, tb, th)
        }
        return treffer
    }
}

/** SVG-Ausgabe für [ZeichnungMaler]. */
class SvgFlaeche : Zeichenflaeche {
    val inhalt = StringBuilder()
    private fun c(farbe: Int) = String.format(Locale.ROOT, "#%06X", farbe and 0xFFFFFF)
    private fun n(v: Float) = String.format(Locale.ROOT, "%.2f", v)
    private fun strich(s: FloatArray?) = s?.let { " stroke-dasharray=\"${it.joinToString(",") { v -> n(v) }}\"" }.orEmpty()
    private var muster = 0

    override fun linie(x1: Float, y1: Float, x2: Float, y2: Float, farbe: Int, breite: Float, strich: FloatArray?) {
        inhalt.append("<line x1=\"${n(x1)}\" y1=\"${n(y1)}\" x2=\"${n(x2)}\" y2=\"${n(y2)}\" stroke=\"${c(farbe)}\" stroke-width=\"${n(breite)}\"${strich(strich)} stroke-linecap=\"round\"/>\n")
    }
    override fun kreis(cx: Float, cy: Float, r: Float, farbe: Int, breite: Float, strich: FloatArray?) {
        inhalt.append("<circle cx=\"${n(cx)}\" cy=\"${n(cy)}\" r=\"${n(r)}\" fill=\"none\" stroke=\"${c(farbe)}\" stroke-width=\"${n(breite)}\"${strich(strich)}/>\n")
    }
    override fun schraffur(punkte: List<Pair<Float, Float>>, farbe: Int, abstand: Float) {
        val id = "schraffur${muster++}"
        inhalt.append("<defs><pattern id=\"$id\" patternUnits=\"userSpaceOnUse\" width=\"${n(abstand)}\" height=\"${n(abstand)}\" patternTransform=\"rotate(45)\">" +
            "<line x1=\"0\" y1=\"0\" x2=\"0\" y2=\"${n(abstand)}\" stroke=\"${c(farbe)}\" stroke-width=\"0.8\"/></pattern></defs>\n")
        inhalt.append("<polygon points=\"${punkte.joinToString(" ") { "${n(it.first)},${n(it.second)}" }}\" fill=\"url(#$id)\" stroke=\"none\"/>\n")
    }
    override fun flaeche(x: Float, y: Float, w: Float, h: Float, farbe: Int) {
        inhalt.append("<rect x=\"${n(x)}\" y=\"${n(y)}\" width=\"${n(w)}\" height=\"${n(h)}\" fill=\"${c(farbe)}\"/>\n")
    }
    override fun text(x: Float, y: Float, text: String, groesse: Float, fett: Boolean, farbe: Int) {
        val t = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        inhalt.append("<text x=\"${n(x)}\" y=\"${n(y)}\" font-family=\"Helvetica, Arial, sans-serif\" font-size=\"${n(groesse)}\"" +
            (if (fett) " font-weight=\"bold\"" else "") + " fill=\"${c(farbe)}\">$t</text>\n")
    }
    override fun textBreite(text: String, groesse: Float, fett: Boolean) = text.length * groesse * (if (fett) 0.6f else 0.55f)
}

object ZeichnungsBlatt {
    /** Ein Blatt mit allen Ansichten, Kopf und Maßtabelle; Maße in mm. */
    fun svg(e: Entwurf, g: Geometrie, version: Int?, stand: String): String {
        val ansichten = ansichten(g)
        val spalten = 2
        val zw = 460f; val zh = 340f; val rand = 20f
        val zeilen = (ansichten.size + spalten - 1) / spalten
        val tabelle = e.masse.filter { it.buchstabe in e.benutzt }
        val tabH = 40f + 18f * (tabelle.size + e.annahmen.size + 2)
        val breite = rand * 2 + spalten * zw + (spalten - 1) * 12f
        val hoehe = rand * 2 + 50f + zeilen * (zh + 12f) + tabH
        val f = SvgFlaeche()
        f.flaeche(0f, 0f, breite, hoehe, ZeichnungMaler.PAPIER)
        f.text(rand, rand + 18f, e.name + (if (version != null) " – Version $version" else ""), 20f, true, ZeichnungMaler.KANTE)
        f.text(rand, rand + 38f, "Maße in mm · Stand $stand · " + ZeichnungMaler.LEGENDE, 12f, false, ZeichnungMaler.VERDECKT)
        ansichten.forEachIndexed { i, a ->
            val x = rand + (i % spalten) * (zw + 12f); val y = rand + 50f + (i / spalten) * (zh + 12f)
            ZeichnungMaler.male(a, e, f, x, y, zw, zh, 1f)
        }
        var y = rand + 50f + zeilen * (zh + 12f) + 20f
        f.text(rand, y, "Maßtabelle (mm)", 14f, true, ZeichnungMaler.KANTE)
        tabelle.forEach { m ->
            y += 18f
            val wert = when (m.status) { MassStatus.GEMESSEN -> mm(m.wert!!) + " mm"; MassStatus.GESCHAETZT -> "≈ " + mm(m.schaetzung!!) + " mm"; else -> "?" } + " – " + CadDateien.statusText(e, m)
            f.text(rand, y, "${m.buchstabe}  ${m.name}: $wert", 12f, false, ZeichnungMaler.farbe(m.status))
        }
        e.annahmen.forEach { y += 18f; f.text(rand, y, "Annahme: $it", 12f, false, ZeichnungMaler.GESCHAETZT) }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"${breite.toInt()}\" height=\"${hoehe.toInt()}\" " +
            "viewBox=\"0 0 ${breite.toInt()} ${hoehe.toInt()}\">\n" + f.inhalt + "</svg>\n"
    }

}
