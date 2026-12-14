package de.frank.jarvis.cad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.math.PI

/** Abnahmebeispiel: Halteplatte 80 × 40 × 6 mm mit zwei unterschiedlich platzierten Bohrungen (Ø 5 und Ø 8 mm). */
class PassprobeTest {
    private val platte = Entwurf(
        id = "probe", name = "Halteplatte",
        bauplan = Bauplan.Platte("A", "B", "C", listOf(Loch("D", "E", MITTE), Loch("F", "G", "H"))),
        masse = listOf(
            Mass("A", "Länge", wert = 80.0), Mass("B", "Breite", wert = 40.0), Mass("C", "Dicke", wert = 6.0),
            Mass("D", "Loch 1", wert = 5.0), Mass("E", "Lage 1", wert = 12.0),
            Mass("F", "Loch 2", wert = 8.0), Mass("G", "Lage 2 x", wert = 60.0), Mass("H", "Lage 2 y", wert = 12.0),
        ),
    )

    private val hoelzchen = Entwurf(
        id = "dreh", name = "Lagerhülse",
        bauplan = Bauplan.Drehteil(listOf(Stufe("A", "B")), listOf(Bohrung("C", "D")), listOf(Bohrung("E", "F"))),
        masse = listOf(Mass("A", "Außen", wert = 30.0), Mass("B", "Höhe", wert = 40.0), Mass("C", "Bohrung unten", wert = 10.0),
            Mass("D", "Tiefe unten", wert = 15.0), Mass("E", "Bohrung oben", wert = 6.0), Mass("F", "Tiefe oben", wert = 10.0)),
    )

    private fun geschlossen(n: Netz): Boolean {
        val (_, tris) = CadDateien.indiziert(n)
        val kanten = HashMap<Pair<Int, Int>, Int>()
        for (i in tris.indices step 3) for (k in 0..2) { val a = tris[i + k]; val b = tris[i + (k + 1) % 3]; kanten[a to b] = (kanten[a to b] ?: 0) + 1 }
        return kanten.all { (k, c) -> c == 1 && kanten[k.second to k.first] == 1 }
    }

    private fun modellXml(b: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(b)).use { z ->
            while (true) { val e = z.nextEntry ?: break; if (e.name == "3D/3dmodel.model") return z.readBytes().toString(Charsets.UTF_8) }
        }
        error("kein Modell")
    }

    @Test fun lochplatteProbeIstKleinerMassgleichUndGeschlossen() {
        val vorher = platte.json().toString()
        val g = geometrie(platte)!!
        val m = merkmale(g)
        assertEquals(2, m.size)
        val erg = passprobe(platte, setOf(1)) as PassprobeErgebnis.Ok
        val p = erg.probe
        val plan = p.geometrie.plan as Bauplan.Platte
        assertEquals(1, plan.loecher.size)
        assertEquals(8.0, p.geometrie.werte.getValue(plan.loecher[0].d), 1e-9)
        assertEquals(6.0, p.geometrie.werte.getValue(plan.h), 1e-9)
        // Fenster: Rand 4 mm um Ø 8 → 16 × 16 mm, Loch mittig
        assertEquals(16.0, p.geometrie.werte.getValue(plan.l), 1e-9)
        assertEquals(8.0, p.geometrie.werte.getValue(plan.loecher[0].x), 1e-9)
        assertEquals(16.0 * 16 * 6 - PI * 16 * 6, p.volumenProbe, 1e-6)
        assertTrue(p.anteil < 0.15)
        val n = netz(p.geometrie)
        assertTrue(geschlossen(n))
        val xml = modellXml(CadDateien.dreiMf(n, p.name))
        assertTrue(xml.contains("unit=\"millimeter\""))
        assertEquals(vorher, platte.json().toString())
    }

    @Test fun beideLoecherBehaltenIhrenAbstand() {
        val p = (passprobe(platte, setOf(0, 1)) as PassprobeErgebnis.Ok).probe
        val plan = p.geometrie.plan as Bauplan.Platte
        val w = p.geometrie.werte
        assertEquals(60.0 - 12.0, w.getValue(plan.loecher[1].x) - w.getValue(plan.loecher[0].x), 1e-9)
        assertEquals(12.0 - 20.0, w.getValue(plan.loecher[1].y) - w.getValue(plan.loecher[0].y), 1e-9)
        assertTrue(geschlossen(netz(p.geometrie)))
    }

    @Test fun schaetzungenErgebenKeineProbe() {
        val e = platte.copy(masse = platte.masse.map { if (it.buchstabe == "F") it.copy(wert = null, schaetzung = 8.0) else it })
        assertTrue(passprobe(e, setOf(1)) is PassprobeErgebnis.Abgelehnt)
    }

    @Test fun drehteilBohrungVonUntenWirdAlsRingHerausgeloest() {
        val g = geometrie(hoelzchen)!!
        val n = netz(g)
        assertTrue(n.merkmal.any { it == ID_UNTEN } && n.merkmal.any { it == ID_OBEN } && n.merkmal.any { it == 0 })
        val p = (passprobe(hoelzchen, setOf(ID_UNTEN)) as PassprobeErgebnis.Ok).probe
        val plan = p.geometrie.plan as Bauplan.Drehteil
        val w = p.geometrie.werte
        assertEquals(10.0, w.getValue(plan.bohrungUnten[0].d), 1e-9)
        assertEquals(15.0, w.getValue(plan.bohrungUnten[0].t), 1e-9)
        // Band 0 … 20 mm, außen auf Ø 20 abgedreht
        assertEquals(20.0, w.getValue(plan.stufen[0].h), 1e-9)
        assertEquals(20.0, w.getValue(plan.stufen[0].d), 1e-9)
        assertEquals(PI * (100.0 * 20 - 25.0 * 15), p.volumenProbe, 1e-6)
        assertTrue(geschlossen(netz(p.geometrie)))
    }

    @Test fun blickDrehtFreiUndStrahlTrifftDasLoch() {
        // Kopfüber: Matrix bleibt orthonormal, Winkel laufen ohne Anschlag weiter.
        val r = Raum3D.drehung(123.0, 200.0)
        for (i in 0..2) assertEquals(1.0, r[i * 3] * r[i * 3] + r[i * 3 + 1] * r[i * 3 + 1] + r[i * 3 + 2] * r[i * 3 + 2], 1e-12)
        assertEquals(10.0, Raum3D.winkel(370.0), 1e-12)
        assertEquals(350.0, Raum3D.winkel(-10.0), 1e-12)
        assertEquals(-1.0, Raum3D.gierRichtung(180.0), 0.0)
        val g = geometrie(platte)!!
        val n = netz(g)
        // Senkrecht von oben (nick 90°): Mitte von Loch 2 anvisieren.
        val abb = Abbildung(n.grenzen(), 0.0, 90.0, 2.6, 1000.0, 800.0)
        val pkt = abb.bild(60.0, 12.0, 6.0)!!
        assertEquals(1, treffer(n, merkmale(g), abb, pkt[0], pkt[1], 20.0))
        val (o, d) = abb.strahl(pkt[0], pkt[1])
        val t = (6.0 - o[2]) / d[2]
        assertEquals(60.0, o[0] + t * d[0], 1e-6)
        assertEquals(12.0, o[1] + t * d[1], 1e-6)
    }

    @Test fun masslinienNennenJedenBuchstabenEinmal() {
        val l = masslinien3D(geometrie(platte)!!)
        assertEquals(l.map { it.buchstabe }.toSet().size, l.size)
        assertTrue(l.map { it.buchstabe }.containsAll(listOf("A", "B", "C", "D", "E", "F", "G", "H")))
        val e = platte.copy(masse = platte.masse.map { if (it.buchstabe == "F") it.copy(wert = null, schaetzung = 8.0) else it })
        assertTrue(massText(e, l.first { it.buchstabe == "F" }).text.contains("≈"))
    }
}
