package de.frank.jarvis.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// ================================================================================================
// 3D-Szene 6: Langzeitgedächtnis — ein durchsichtiger Kristall, der sich langsam dreht und Erinnerungen bewahrt: Goldene Funken
// ziehen aus der Umgebung heran, tauchen in ihn ein und bleiben als leuchtende Punkte in seinen Schichten; die Schicht blitzt kurz auf.
// ================================================================================================

internal val LANGZEIT_GRUEN = Color(0xFF8BDC65)
private val LANG_BLASS = Color(0xFFE3FFD2)
private val LANG_TIEF = Color(0xFF2C7A34)
private val LANG_GOLD = Color(0xFFFFD166)
private val LANG_LICHT = Color(0xFFFFF6DC)

private const val LANG_FOKAL = 3.4f
private const val LANG_TAU = (2.0 * PI).toFloat()
private const val LANG_FLUG_S = 5.5f
private const val LANG_FUNKEN = 5
private const val LANG_OBEN = -0.40f
private const val LANG_UNTEN = 0.24f
private const val LANG_R = 0.40f
/** Höhen der Schichten im Kristall; in ihnen bleiben die Erinnerungen liegen. */
private val LANG_SCHICHT = floatArrayOf(-0.30f, -0.12f, 0.05f, 0.20f)

/** Schon bewahrte Erinnerungen: Winkel, Abstand zur Mitte (Anteil), Schicht, Eigenphase. */
private val LANG_PUNKTE: List<FloatArray> = List(22) { i -> floatArrayOf(i * 2.399963f, 0.18f + 0.66f * sqrt((i % 11 + 0.5f) / 11f), (i % 4).toFloat(), i * 0.77f) }

internal class LangzeitZeichenPuffer {
    val pfad = Path()
    /** Ecken: 0 = Spitze oben, 1–6 oberer Ring, 7–12 unterer Ring, 13 = Spitze unten. */
    val x = FloatArray(14)
    val y = FloatArray(14)
    val tiefe = FloatArray(14)
}

private fun sanft(x: Float): Float = 0.5f - 0.5f * cos(PI.toFloat() * x.coerceIn(0f, 1f))

internal fun DrawScope.zeichneLangzeit3D(t: Float, puffer: LangzeitZeichenPuffer) {
    val mitteX = size.width * 0.5f
    val mitteY = size.height * 0.515f
    val skala = size.minDimension * 0.525f
    val dreh = t * 0.42f
    val neig = 0.30f + 0.03f * sin(t * 0.5f)
    val cn = cos(neig)
    val sn = sin(neig)
    val schweb = 0.018f * sin(t * 0.9f)
    fun tiefe(y: Float, z: Float) = y * sn + z * cn
    fun mass(y: Float, z: Float) = LANG_FOKAL / (LANG_FOKAL + tiefe(y, z)).coerceAtLeast(1f)
    fun p(x: Float, y: Float, z: Float): Offset { val m = mass(y, z) * skala; return Offset(mitteX + x * m, mitteY + (y * cn - z * sn) * m) }

    // 1) Waldboden: weicher Schein und Lichtring unter dem Kristall
    val boden = 0.74f
    val bm = p(0f, boden, 0f)
    val br = skala * 0.86f
    drawOval(Brush.radialGradient(listOf(LANGZEIT_GRUEN.copy(alpha = 0.30f), LANGZEIT_GRUEN.copy(alpha = 0.07f), Color.Transparent), bm, br), Offset(bm.x - br, bm.y - br * 0.34f), Size(br * 2f, br * 0.68f))
    val puls = (t * 0.28f) % 1f
    val rr = skala * (0.26f + 0.52f * puls)
    drawOval(LANG_BLASS.copy(alpha = 0.26f * (1f - puls) * sanft(puls * 5f)), Offset(bm.x - rr, bm.y - rr * 0.32f), Size(rr * 2f, rr * 0.64f), style = Stroke(1.2f * density))

    // Funken: jeder hat seinen Flug (0..1); bis 0,70 kommt er an, danach blitzt seine Schicht auf.
    fun flug(i: Int): Float = ((t / LANG_FLUG_S + i / LANG_FUNKEN.toFloat()) % 1f + 1f) % 1f
    fun schichtVon(i: Int): Int = (i * 3 + kotlin.math.floor(t / LANG_FLUG_S + i / LANG_FUNKEN.toFloat()).toInt()) and 3
    fun funke(i: Int, vorne: Boolean) {
        val f = flug(i)
        if (f > 0.72f) return
        val k = sanft(f / 0.70f)
        for (s in 7 downTo 0) {                                   // Schweif aus kleiner werdenden Punkten
            val ks = (k - s * 0.022f).coerceAtLeast(0f)
            val a = i * 1.2566f + 0.6f + ks * 3.6f
            val r = 0.88f - 0.76f * ks * ks
            val z = sin(a) * r
            if ((z < 0f) != vorne) continue
            val yy = (0.34f - 0.62f * ((i * 2) % 5) / 4f) * (1f - ks) + (LANG_SCHICHT[schichtVon(i)] + schweb) * ks
            val o = p(cos(a) * r, yy, z)
            val da = sanft(f / 0.10f) * (1f - s / 8.5f)
            val g = skala * 0.028f * mass(yy, z) * (1f - s * 0.09f)
            if (s == 0) drawCircle(Brush.radialGradient(listOf(LANG_GOLD.copy(alpha = 0.62f * da), Color.Transparent), o, g * 4.2f), g * 4.2f, o, blendMode = BlendMode.Plus)
            drawCircle(if (s == 0) LANG_LICHT.copy(alpha = da) else LANG_GOLD.copy(alpha = 0.55f * da), g, o)
        }
    }
    for (i in 0 until LANG_FUNKEN) funke(i, vorne = false)

    // 2) Ecken des Kristalls
    for (e in 0..13) {
        val (ex, ey, ez) = when (e) {
            0 -> Triple(0f, -0.80f, 0f)
            13 -> Triple(0f, 0.60f, 0f)
            else -> { val a = dreh + ((e - 1) % 6) * LANG_TAU / 6f; Triple(cos(a) * LANG_R, if (e <= 6) LANG_OBEN else LANG_UNTEN, sin(a) * LANG_R) }
        }
        val o = p(ex, ey + schweb, ez)
        puffer.x[e] = o.x; puffer.y[e] = o.y; puffer.tiefe[e] = ez
    }
    fun flaeche(vararg e: Int) {
        puffer.pfad.rewind()
        puffer.pfad.moveTo(puffer.x[e[0]], puffer.y[e[0]])
        for (i in 1 until e.size) puffer.pfad.lineTo(puffer.x[e[i]], puffer.y[e[i]])
        puffer.pfad.close()
    }
    /** Seite [s] (0..5) von oben, Mitte und unten; Licht kommt von links vorn. */
    fun seite(s: Int, vorne: Boolean) {
        val a = dreh + (s + 0.5f) * LANG_TAU / 6f
        if ((sin(a) < 0f) != vorne) return
        val o1 = 1 + s
        val o2 = 1 + (s + 1) % 6
        val u1 = 7 + s
        val u2 = 7 + (s + 1) % 6
        val licht = (0.5f - 0.5f * cos(a - 0.9f)).coerceIn(0f, 1f)
        val glanz = licht * licht * licht
        val deck = if (vorne) 0.12f + 0.30f * glanz else 0.30f
        val ton = lerp(LANG_TIEF, LANGZEIT_GRUEN, 0.25f + 0.75f * licht)
        flaeche(0, o1, o2)
        drawPath(puffer.pfad, Brush.linearGradient(listOf(lerp(ton, LANG_BLASS, 0.45f + 0.4f * glanz).copy(alpha = deck + 0.12f), ton.copy(alpha = deck)), Offset(puffer.x[0], puffer.y[0]), Offset(puffer.x[o1], puffer.y[o1])))
        flaeche(o1, o2, u2, u1)
        drawPath(puffer.pfad, Brush.linearGradient(listOf(lerp(ton, LANG_BLASS, 0.30f * glanz).copy(alpha = deck), ton.copy(alpha = deck * 0.72f)), Offset(puffer.x[o1], puffer.y[o1]), Offset(puffer.x[u2], puffer.y[u2])))
        flaeche(13, u1, u2)
        drawPath(puffer.pfad, Brush.linearGradient(listOf(ton.copy(alpha = deck * 0.8f), lerp(ton, LANG_TIEF, 0.6f).copy(alpha = deck + 0.10f)), Offset(puffer.x[u1], puffer.y[u1]), Offset(puffer.x[13], puffer.y[13])))
        if (vorne && glanz > 0.45f) {                              // Glanzstreifen auf der Seite, die gerade ins Licht dreht
            val g = (glanz - 0.45f) / 0.55f
            fun m(i: Int, j: Int, k: Float) = Offset(puffer.x[i] + (puffer.x[j] - puffer.x[i]) * k, puffer.y[i] + (puffer.y[j] - puffer.y[i]) * k)
            drawLine(LANG_LICHT.copy(alpha = 0.55f * g), m(o1, o2, 0.24f), m(u1, u2, 0.24f), 2.6f * density, StrokeCap.Round, blendMode = BlendMode.Plus)
        }
    }
    fun kanten(vorne: Boolean) {
        val st = (if (vorne) 1.5f else 0.8f) * density
        val fa = if (vorne) LANG_BLASS.copy(alpha = 0.80f) else LANG_BLASS.copy(alpha = 0.26f)
        for (s in 0..5) {
            val n = (s + 1) % 6
            fun linie(i: Int, j: Int) = drawLine(fa, Offset(puffer.x[i], puffer.y[i]), Offset(puffer.x[j], puffer.y[j]), st, StrokeCap.Round)
            if ((puffer.tiefe[1 + s] < 0f) == vorne) { linie(0, 1 + s); linie(1 + s, 7 + s); linie(7 + s, 13) }
            if ((puffer.tiefe[1 + s] + puffer.tiefe[1 + n] < 0f) == vorne) { linie(1 + s, 1 + n); linie(7 + s, 7 + n) }
        }
    }

    // 3) Rückseite, dann das Innere: Lichtkern, Schichten, bewahrte Erinnerungen
    for (s in 0..5) seite(s, vorne = false)
    kanten(vorne = false)
    val kern = p(0f, -0.06f + schweb, 0f)
    val atem = 0.5f + 0.5f * sin(t * 1.3f)
    val kr = skala * (0.40f + 0.05f * atem)
    drawCircle(Brush.radialGradient(listOf(LANG_LICHT.copy(alpha = 0.30f + 0.12f * atem), LANGZEIT_GRUEN.copy(alpha = 0.20f), Color.Transparent), kern, kr), kr, kern, blendMode = BlendMode.Plus)
    for (l in LANG_SCHICHT.indices) {
        val blitz = (0 until LANG_FUNKEN).maxOf { i -> val f = flug(i); if (f > 0.68f && schichtVon(i) == l) 1f - sanft((f - 0.68f) / 0.32f) else 0f }
        val y = LANG_SCHICHT[l] + schweb
        fun ring(anteil: Float) {
            puffer.pfad.rewind()
            for (e in 0..5) { val a = dreh + e * LANG_TAU / 6f; val o = p(cos(a) * LANG_R * anteil, y, sin(a) * LANG_R * anteil); if (e == 0) puffer.pfad.moveTo(o.x, o.y) else puffer.pfad.lineTo(o.x, o.y) }
            puffer.pfad.close()
        }
        ring(0.93f)
        drawPath(puffer.pfad, lerp(LANGZEIT_GRUEN, LANG_GOLD, blitz).copy(alpha = 0.10f + 0.34f * blitz), blendMode = BlendMode.Plus)
        drawPath(puffer.pfad, lerp(LANG_BLASS, LANG_LICHT, blitz).copy(alpha = 0.26f + 0.60f * blitz), style = Stroke((0.8f + 1.4f * blitz) * density, join = StrokeJoin.Round))
        if (blitz > 0.02f) { ring(0.93f * (1f - blitz)); drawPath(puffer.pfad, LANG_LICHT.copy(alpha = 0.7f * blitz), style = Stroke(1.3f * density)) }
    }
    for (d in LANG_PUNKTE) {
        val a = dreh + d[0]
        val r = LANG_R * 0.86f * d[1]
        val z = sin(a) * r
        val y = LANG_SCHICHT[d[2].toInt()] + schweb
        val o = p(cos(a) * r, y, z)
        val funkeln = 0.55f + 0.45f * sin(t * 1.7f + d[3])
        val g = skala * 0.0165f * mass(y, z) * (0.8f + 0.5f * funkeln)
        // Normal gemischt statt addiert: Auf dem Grün würde Gold sonst zu Gelbgrün.
        drawCircle(Brush.radialGradient(listOf(LANG_GOLD.copy(alpha = 0.75f * funkeln), LANG_GOLD.copy(alpha = 0f)), o, g * 3.4f), g * 3.4f, o)
        drawCircle(lerp(LANG_GOLD, LANG_LICHT, 0.55f * funkeln).copy(alpha = 0.85f + 0.15f * funkeln), g, o)
    }

    // 4) Vorderseite wie Glas darüber, zuletzt die Funken davor
    for (s in 0..5) seite(s, vorne = true)
    kanten(vorne = true)
    val spitze = Offset(puffer.x[0], puffer.y[0])
    drawCircle(Brush.radialGradient(listOf(LANG_LICHT.copy(alpha = 0.55f), Color.Transparent), spitze, skala * 0.11f), skala * 0.11f, spitze, blendMode = BlendMode.Plus)
    for (i in 0 until LANG_FUNKEN) funke(i, vorne = true)
}
