package de.frank.jarvis.cad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class CadKernTest {
    private fun teil(plan: Bauplan, werte: Map<String, Double?>) =
        Entwurf(id = "t", name = "Prüfteil", bauplan = plan, masse = werte.map { (b, v) -> Mass(b, "Maß $b", wert = v, schaetzung = if (v == null) 5.0 else null) })

    private val kappe = Bauplan.Drehteil(listOf(Stufe("A", "B")), listOf(Bohrung("C", "D")), emptyList())

    @Test fun kappeHatDasRechnerischeVolumenUndIstExportbereit() {
        val e = teil(kappe, mapOf("A" to 24.0, "B" to 12.0, "C" to 20.0, "D" to 10.0))
        assertTrue(pruefen(e).exportbereit)
        val g = geometrie(e)!!
        assertEquals(PI * (144.0 * 12 - 100.0 * 10), volumen(g), 1e-6)
        val step = StepExport.schreiben(g, "Kappe", "2026-12-12T00:00:00")
        assertTrue(step.contains("SI_UNIT(.MILLI.,.METRE.)"))
        assertTrue(step.contains("CYLINDRICAL_SURFACE"))
        assertTrue(step.contains("MANIFOLD_SOLID_BREP"))
    }

    @Test fun geschaetzteMasseSperrenCadDateienAberNichtDieVorschau() {
        val e = teil(kappe, mapOf("A" to 24.0, "B" to 12.0, "C" to 20.0, "D" to null))
        val p = pruefen(e)
        assertFalse(p.exportbereit)
        assertEquals(listOf("D"), p.ungemessen)
        assertNotNull(geometrie(e))
    }

    @Test fun bohrungGroesserAlsAussenmassIstWiderspruch() {
        val e = teil(kappe, mapOf("A" to 10.0, "B" to 12.0, "C" to 12.0, "D" to 5.0))
        assertTrue(pruefen(e).widersprueche.any { "C" in it.buchstaben })
        assertNull(geometrie(e))
    }

    @Test fun lochplatteVolumenUndGeschlossenesNetz() {
        val plan = Bauplan.Platte("A", "B", "C", listOf(Loch("D", "E", MITTE)))
        val e = teil(plan, mapOf("A" to 60.0, "B" to 20.0, "C" to 5.0, "D" to 4.0, "E" to 10.0))
        val g = geometrie(e)!!
        assertEquals(6000.0 - PI * 4 * 5, volumen(g), 1e-6)
        val (_, tris) = CadDateien.indiziert(netz(g))
        val kanten = HashMap<Pair<Int, Int>, Int>()
        for (i in tris.indices step 3) for (k in 0..2) { val a = tris[i + k]; val b = tris[i + (k + 1) % 3]; kanten[a to b] = (kanten[a to b] ?: 0) + 1 }
        assertTrue(kanten.all { (k, n) -> n == 1 && kanten[k.second to k.first] == 1 })
    }

    @Test fun astraBehaeltMesswerteUndBuchstaben() {
        val alt = teil(kappe, mapOf("A" to 24.0, "B" to 12.0, "C" to 20.0, "D" to null)).copy(vergeben = setOf("A", "B", "C", "D", "X"))
        val antwort = """{"name":"Kappe","erkannt":"Kappe","bauplan":{"typ":"drehteil","stufen":[{"d":"A","h":"B"}],"bohrung_unten":[{"d":"C","t":"D"}],"bohrung_oben":[]},
            "masse":[{"buchstabe":"A","name":"Außen","schaetzung":34,"art":"foto"},{"buchstabe":"B","name":"Höhe","schaetzung":12,"art":"foto"},
            {"buchstabe":"C","name":"Innen","schaetzung":20,"art":"foto"},{"buchstabe":"D","name":"Tiefe","schaetzung":9,"art":"annahme"},
            {"buchstabe":"X","name":"Fase","schaetzung":1,"art":"annahme"}],"annahmen":["Boden geschlossen"],"fragen":[]}"""
        val erg = CadAstra.uebernehmen(alt, antwort)
        assertEquals(24.0, erg.entwurf.mass("A")!!.wert!!, 0.0)
        assertEquals(9.0, erg.entwurf.mass("D")!!.schaetzung!!, 0.0)
        // X war früher vergeben und ist nicht aktiv: neues Maß bekommt einen freien Buchstaben.
        assertNull(erg.entwurf.mass("X"))
        assertTrue(erg.entwurf.masse.any { it.name == "Fase" && it.buchstabe == "E" })
        assertTrue(erg.hinweise.any { it.startsWith("A:") })
    }

    @Test fun versionWirdNurBeiAenderungNeuAngelegt() {
        val e = teil(kappe, mapOf("A" to 24.0, "B" to 12.0, "C" to 20.0, "D" to 10.0))
        val (e1, v1) = e.versionSichern("x", 1)
        val (e2, v2) = e1.versionSichern("y", 2)
        assertEquals(v1, v2)
        val (_, v3) = e2.copy(masse = e2.masse.map { if (it.buchstabe == "D") it.copy(wert = 11.0) else it }).versionSichern("z", 3)
        assertEquals(2, v3.nr)
    }

    @Test fun durchgangMitSenkungIstBaubarUndHatRichtigesVolumen() {
        val plan = Bauplan.Drehteil(listOf(Stufe("A", "B")), listOf(Bohrung("C", DURCH)), listOf(Bohrung("E", "F")))
        val e = teil(plan, mapOf("A" to 20.0, "B" to 10.0, "C" to 5.0, "E" to 10.0, "F" to 3.0))
        assertTrue(pruefen(e).widersprueche.map { it.text }.toString(), pruefen(e).exportbereit)
        assertEquals(PI * (100.0 * 10 - 6.25 * 7 - 25.0 * 3), volumen(geometrie(e)!!), 1e-6)
    }

    @Test fun platzhalterImFalschenFeldSperrtStattAbzustuerzen() {
        val plan = Bauplan.Platte("A", "B", "C", listOf(Loch("D", DURCH, MITTE)))
        val e = teil(plan, mapOf("A" to 60.0, "B" to 20.0, "C" to 5.0, "D" to 4.0))
        assertTrue(pruefen(e).widersprueche.isNotEmpty())
        assertNull(geometrie(e))
    }

    @Test fun platzhalterErzeugtKeinenScheinwiderspruch() {
        val e = teil(kappe, mapOf("A" to 8.0, "B" to 12.0, "C" to null, "D" to 5.0)).let { t ->
            t.copy(masse = t.masse.map { if (it.buchstabe == "C") it.copy(schaetzung = null) else it })
        }
        assertTrue(pruefen(e).widersprueche.isEmpty())
        assertNotNull(geometrie(e))
    }
}
