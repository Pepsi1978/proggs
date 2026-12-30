package de.frank.jarvis.weckwort

import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StimmVergleichTest {
    private val zufall = Random(3)
    private fun vektor() = FloatArray(192) { zufall.nextGaussian().toFloat() }
    /** Proben um eine Richtung herum, wie Rufe derselben Umgebung. */
    private fun runde(mitte: FloatArray, n: Int, streuung: Float) = List(n) { SprecherErkenner.normiert(FloatArray(192) { mitte[it] + streuung * zufall.nextGaussian().toFloat() }) }

    @Test fun weitereRundeMachtRuhigeRufeNieSchlechterUndAutoRufeBesser() {
        val stimme = vektor()
        val auto = FloatArray(192).also { a -> val laerm = vektor(); for (i in a.indices) a[i] = 0.5f * stimme[i] + laerm[i] }
        val ruhig = runde(stimme, 15, 1f)
        val imAuto = runde(auto, 15, 1f)
        val alle = ruhig + imAuto
        val runden = List(15) { 1 } + List(15) { 2 }
        for (f in runde(stimme, 20, 1f)) assertTrue(StimmVergleich.wert(f, alle, runden) >= StimmVergleich.wert(f, ruhig, List(15) { 1 }) - 1e-5f)
        for (f in runde(auto, 20, 1f)) assertTrue(StimmVergleich.wert(f, alle, runden) > StimmVergleich.wert(f, ruhig, List(15) { 1 }) + 0.1f)
    }

    @Test fun kleineRundeHatKeineEigeneMitte() {
        val s = runde(vektor(), 5, 1f)
        val einzeln = SprecherErkenner.normiert(vektor())
        // Zwei Ausreißer als eigene Runde: Eine einzelne Übereinstimmung zählt nur zu einem Drittel (drei ähnlichste Proben).
        val wert = StimmVergleich.wert(einzeln, s + listOf(einzeln, SprecherErkenner.normiert(vektor())), List(5) { 1 } + listOf(2, 2))
        assertTrue(wert < 0.6f)
    }

    @Test fun hochpassDaempftRollgeraeuschUndLaesstSpracheDurch() {
        fun pegel(hz: Double): Double {
            val h = Hochpass()
            val y = DoubleArray(16_000) { h.naechster(Math.sin(2 * Math.PI * hz * it / 16_000).toFloat()).toDouble() }.drop(4_000)
            return sqrt(y.sumOf { it * it } / y.size) * sqrt(2.0)
        }
        assertTrue(pegel(50.0) < 0.15)
        assertEquals(1.0, pegel(1_000.0), 0.02)
        assertTrue(abs(pegel(140.0) - 0.707) < 0.02)
    }
}
