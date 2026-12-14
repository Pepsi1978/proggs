package de.frank.jarvis.cad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Unpersönliches Maus-Beispiel (keine Fotos von Frank): Bauplan, wie ihn Astra aus Fotos von oben, der Seite und von vorn liefert. */
class FreiformTest {
    companion object {
        val umriss = (0 until 28).map { i ->
            val t = 2 * PI * i / 28
            // hinten breiter (Handballen), vorn schmaler (Tasten)
            val x = 0.5 + 0.5 * cos(t)
            x to 0.5 + 0.5 * sin(t) * (0.82 + 0.18 * cos(t))
        }
        val seite = listOf(0.0 to 0.42, 0.1 to 0.62, 0.25 to 0.82, 0.4 to 0.95, 0.55 to 1.0, 0.7 to 0.96, 0.82 to 0.84, 0.92 to 0.62, 1.0 to 0.35)
        val front = listOf(0.0 to 0.28, 0.12 to 0.62, 0.3 to 0.88, 0.5 to 1.0, 0.68 to 0.9, 0.86 to 0.6, 1.0 to 0.22)
        fun maus(l: Double? = 118.0) = Entwurf(
            id = "maus", name = "Funkmaus",
            bauplan = Bauplan.Freiform("A", "B", "C", umriss, seite, front),
            masse = listOf(Mass("A", "Gesamtlänge", wert = l, schaetzung = if (l == null) 120.0 else null, schaetzart = Schaetzart.FOTO),
                Mass("B", "Gesamtbreite", wert = 62.0), Mass("C", "Gesamthöhe", wert = 39.0)),
        )
    }

    private fun geschlossen(n: Netz): Boolean {
        val (_, tris) = CadDateien.indiziert(n)
        val kanten = HashMap<Pair<Int, Int>, Int>()
        for (i in tris.indices step 3) for (k in 0..2) { val a = tris[i + k]; val b = tris[i + (k + 1) % 3]; kanten[a to b] = (kanten[a to b] ?: 0) + 1 }
        return kanten.all { (k, c) -> c == 1 && kanten[k.second to k.first] == 1 }
    }

    @Test fun mausIstGeschlossenUndHatGenauDieGesamtmasse() {
        val e = maus()
        assertTrue(pruefen(e).exportbereit)
        val g = geometrie(e)!!
        val n = netz(g)
        assertTrue(geschlossen(n))
        val b = n.grenzen()
        assertEquals(118.0, (b[3] - b[0]).toDouble(), 1e-3)
        assertEquals(62.0, (b[4] - b[1]).toDouble(), 1e-3)
        assertEquals(39.0, (b[5] - b[2]).toDouble(), 1e-3)
        assertEquals(0.0, b[2].toDouble(), 1e-6)
        val v = volumen(g)
        assertTrue(v > 0.3 * 118 * 62 * 39 && v < 118 * 62 * 39)
        // JSON hin und zurück ändert nichts
        assertEquals(e.bauplan, Bauplan.aus(e.bauplan!!.json()))
        assertTrue(drahtlinien(g, n).isNotEmpty())
        assertEquals(3, ansichten(g).size)
        assertTrue(masslinien3D(g).map { it.buchstabe }.containsAll(listOf("A", "B", "C")))
        assertTrue(passprobe(e, setOf(0)) is PassprobeErgebnis.Abgelehnt)
    }

    @Test fun geschaetzteGesamtlaengeSperrtDenExport() {
        val p = pruefen(maus(null))
        assertFalse(p.exportbereit)
        assertEquals(listOf("A"), p.ungemessen)
    }

    @Test fun stark_eingebuchteterUmrissWirdEhrlichAbgelehnt() {
        val stern = (0 until 20).map { i -> val t = 2 * PI * i / 20; val r = if (i % 2 == 0) 1.0 else 0.15; 0.5 + 0.5 * r * cos(t) to 0.5 + 0.5 * r * sin(t) }
        // Ein Stern um den Mittelpunkt ist sternförmig; ein Haken (C-Form) nicht.
        val haken = listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to 0.2, 0.2 to 0.2, 0.2 to 0.8, 1.0 to 0.8, 1.0 to 1.0, 0.0 to 1.0)
        val e = maus().copy(bauplan = Bauplan.Freiform("A", "B", "C", haken, seite, front))
        assertTrue(pruefen(e).widersprueche.isNotEmpty())
        assertTrue(geometrie(e) == null)
        assertTrue(sternfoermig(umrissNormiert(stern)!!))
    }

    @Test fun einsZuEinsAbstandErgibtGenauDieBildschirmgroesse() {
        val n = netz(geometrie(maus())!!)
        val gr = n.grenzen()
        val pxProMm = 420 / 25.4
        val abb = Abbildung(gr, 0.0, 90.0, Raum3D.abstandEinsZuEins(gr, 2000.0, pxProMm), 1600.0, 2000.0)
        // In der Ebene durch die Modellmitte: 10 mm entlang x = 10 mm am Bildschirm
        val m = abb.mitte
        val a = abb.bild(m[0] - 5, m[1], m[2])!!; val b = abb.bild(m[0] + 5, m[1], m[2])!!
        assertEquals(10 * pxProMm, kotlin.math.hypot(b[0] - a[0], b[1] - a[1]), 1e-6)
    }
}
