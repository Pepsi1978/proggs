package de.frank.jarvis.cad

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Rückweg des Drucker-Skills: Dateien des CAD Skills lesen und Maße abgleichen (der neuere Zeitstempel gewinnt). */
class DruckerAbgleichTest {
    private fun platte(): Netz {
        val e = Entwurf(id = "t", bauplan = Bauplan.Platte("A", "B", "C", emptyList()),
            masse = listOf(Mass("A", "Länge", wert = 40.0), Mass("B", "Breite", wert = 20.0), Mass("C", "Höhe", wert = 5.0)))
        return netz(geometrie(e)!!)
    }

    @Test fun `3MF und STL kommen mit denselben Dreiecken und Grenzen zurück`() {
        val n = platte()
        val mf = File.createTempFile("teil", ".3mf").apply { writeBytes(CadDateien.dreiMf(n, "Teil")); deleteOnExit() }
        val stl = File.createTempFile("teil", ".stl").apply { writeBytes(CadDateien.stl(n, "Teil")); deleteOnExit() }
        for (d in listOf(mf, stl)) {
            val g = NetzLeser.lesen(d)
            assertEquals(n.dreiecke, g.dreiecke)
            assertEquals(n.grenzen().toList(), g.grenzen().toList())
        }
    }

    @Test fun `Text-STL und Lage aus der Bauliste`() {
        val text = "solid t\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 10 0 0\nvertex 0 10 0\nendloop\nendfacet\nendsolid t\n"
        assertEquals(1, NetzLeser.stl(text.toByteArray()).dreiecke)
        val modell = """<?xml version="1.0"?><model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02"><resources>
            <object id="1" type="model"><mesh><vertices><vertex x="0" y="0" z="0"/><vertex x="10" y="0" z="0"/><vertex x="0" y="10" z="0"/></vertices>
            <triangles><triangle v1="0" v2="1" v3="2"/></triangles></mesh></object></resources>
            <build><item objectid="1" transform="1 0 0 0 1 0 0 0 1 100 0 5"/></build></model>"""
        val d = File.createTempFile("lage", ".3mf").apply { deleteOnExit() }
        java.util.zip.ZipOutputStream(d.outputStream()).use { z -> z.putNextEntry(java.util.zip.ZipEntry("3D/3dmodel.model")); z.write(modell.toByteArray()); z.closeEntry() }
        val g = NetzLeser.lesen(d).grenzen()
        assertEquals(listOf(100f, 0f, 5f, 110f, 10f, 5f), g.toList())
    }

    @Test fun `mehrteiliges 3MF - gleiche Kennung in zwei Dateien, Verweis über p-path`() {
        val haupt = """<?xml version="1.0"?><model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02" xmlns:p="http://schemas.microsoft.com/3dmanufacturing/production/2015/06"><resources>
            <object id="1" type="model"><components><component p:path="/3D/Objects/teil_1.model" objectid="1" transform="1 0 0 0 1 0 0 0 1 0 0 2"/></components></object></resources>
            <build><item objectid="1" transform="1 0 0 0 1 0 0 0 1 50 0 0"/></build></model>"""
        val teil = """<?xml version="1.0"?><model unit="centimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02"><resources>
            <object id="1" type="model"><mesh><vertices><vertex x="0" y="0" z="0"/><vertex x="1" y="0" z="0"/><vertex x="0" y="1" z="0"/></vertices>
            <triangles><triangle v1="0" v2="1" v3="2"/></triangles></mesh></object></resources></model>"""
        val d = File.createTempFile("mehr", ".3mf").apply { deleteOnExit() }
        java.util.zip.ZipOutputStream(d.outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("3D/Objects/teil_1.model")); z.write(teil.toByteArray()); z.closeEntry()
            z.putNextEntry(java.util.zip.ZipEntry("3D/3dmodel.model")); z.write(haupt.toByteArray()); z.closeEntry()
        }
        assertEquals(listOf(50f, 0f, 2f, 60f, 10f, 2f), NetzLeser.lesen(d).grenzen().toList())
    }

    @Test fun `sehr feines Modell wird nur für die Anzeige ausgedünnt, Form und Größe bleiben`() {
        // Kugel mit 50 mm Radius aus gut 400 000 Dreiecken (so fein wie eine Figur).
        val n = 450
        val pos = FloatArray(n * n * 18)
        var o = 0
        fun p(i: Int, j: Int): FloatArray {
            val t = Math.PI * i / n; val f = 2 * Math.PI * j / n
            return floatArrayOf((50 * Math.sin(t) * Math.cos(f)).toFloat(), (50 * Math.sin(t) * Math.sin(f)).toFloat(), (50 * Math.cos(t)).toFloat())
        }
        for (i in 0 until n) for (j in 0 until n) {
            val a = p(i, j); val b = p(i + 1, j); val c = p(i + 1, j + 1); val d = p(i, j + 1)
            for (q in listOf(a, b, c, a, c, d)) { pos[o++] = q[0]; pos[o++] = q[1]; pos[o++] = q[2] }
        }
        val datei = File.createTempFile("kugel", ".stl").apply { writeBytes(CadDateien.stl(Netz(pos, FloatArray(pos.size)), "Kugel")); deleteOnExit() }
        val (netz, original) = NetzLeser.lesenMitAnzahl(datei)
        assertEquals(n * n * 2, original)
        assertTrue(netz.dreiecke in 20_000..NetzLeser.MAX_DREIECKE)
        val g = netz.grenzen()
        for (k in 0..2) { assertEquals(-50f, g[k], 0.5f); assertEquals(50f, g[k + 3], 0.5f) }
    }

    private fun mass(b: String, vararg mehr: Pair<String, Any?>) = JSONObject().put("buchstabe", b).put("name", "Maß $b").also { o -> mehr.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) } }

    @Test fun `Definitionen ersetzen die Liste, Franks neuerer Wert bleibt`() {
        val e = Entwurf(id = "t", masse = listOf(Mass("A", "Maß-A", wert = 42.0, zeit = 2000), Mass("Z", "fällt weg", wert = 1.0, zeit = 5)))
        val liste = JSONArray()
            .put(mass("A", "wert" to 40.0, "zeit" to 1000, "schaetzung" to 39.0, "von" to JSONArray(listOf(0, 0, 0)), "bis" to JSONArray(listOf(40, 0, 0)), "versatz" to JSONArray(listOf(0, -5, 0))))
            .put(mass("B", "wert" to 7.5, "abgeleitet" to true, "grund" to "A − 32,5"))
            .put(mass("C", "einheit" to "°", "von" to null, "bis" to null))
        val (masse, linien) = DruckerAbgleich.definitionen(e, liste)
        // Z hatte einen Messwert und fehlt in der neuen Liste: Grund für eine Version davor.
        assertTrue(DruckerAbgleich.verliertWerte(e.masse, masse))
        // Bekommt A eine andere Bedeutung, geht der alte Wert nicht auf sie über; eine Zeit in der Zukunft gilt höchstens bis jetzt.
        val anders = DruckerAbgleich.definitionen(e, JSONArray().put(JSONObject().put("buchstabe", "A").put("name", "Wandstärke").put("wert", 2.0).put("zeit", 99_999L)), jetzt = 5000).first.single()
        assertEquals(2.0, anders.wert!!, 0.0); assertEquals(5000L, anders.zeit)
        assertEquals(listOf("A", "B", "C"), masse.map { it.buchstabe })
        assertEquals(42.0, masse[0].wert!!, 0.0)
        assertEquals(39.0, masse[0].schaetzung!!, 0.0)
        assertTrue(masse[1].berechnet); assertEquals(7.5, masse[1].wert!!, 0.0)
        assertEquals("°", masse[2].einheit); assertNull(masse[2].wert)
        assertEquals(listOf("A"), linien.map { it.buchstabe })
        val l = masslinien3D(DruckModell("x.stl", 1, linien = linien)).single()
        assertEquals(listOf(0.0, -5.0, 0.0), l.a.toList()); assertEquals(listOf(40.0, -5.0, 0.0), l.b.toList())
    }

    @Test fun `Setzen - der neuere Zeitstempel gewinnt, berechnete Maße kommen immer an`() {
        val e = Entwurf(id = "t", masse = listOf(Mass("A", "a", wert = 42.0, zeit = 2000), Mass("B", "b", abgeleitet = true), Mass("C", "c")))
        val (neu, geaendert) = DruckerAbgleich.setzen(e, JSONArray()
            .put(JSONObject().put("buchstabe", "a").put("wert", 40.0).put("zeit", 1000))
            .put(JSONObject().put("buchstabe", "B").put("wert", 9.0).put("zeit", 1))
            .put(JSONObject().put("buchstabe", "C").put("wert", 3.0).put("zeit", 3000)), jetzt = 10_000)
        assertEquals(listOf("B", "C"), geaendert)
        assertEquals(42.0, neu.mass("A")!!.wert!!, 0.0)
        assertEquals(9.0, neu.mass("B")!!.wert!!, 0.0)
        assertEquals(3.0, neu.mass("C")!!.wert!!, 0.0)
        assertEquals(3000L, neu.mass("C")!!.zeit)
        assertTrue(DruckerAbgleich.stand(neu) != DruckerAbgleich.stand(e))
        // Ohne „wert“ bleibt der Wert (nur lösen), ohne „zeit“ überschreibt nichts Franks Stand, eine Zeit in der Zukunft gilt höchstens bis jetzt.
        val (nurLoesen, g2) = DruckerAbgleich.setzen(neu, JSONArray()
            .put(JSONObject().put("buchstabe", "B").put("geloest", true))
            .put(JSONObject().put("buchstabe", "A").put("wert", 40.0))
            .put(JSONObject().put("buchstabe", "C").put("wert", 5.0).put("zeit", 99_999_999L)), jetzt = 10_000)
        assertEquals(listOf("B", "C"), g2)
        assertEquals(9.0, nurLoesen.mass("B")!!.wert!!, 0.0); assertTrue(nurLoesen.mass("B")!!.geloest)
        assertEquals(42.0, nurLoesen.mass("A")!!.wert!!, 0.0)
        assertEquals(10_000L, nurLoesen.mass("C")!!.zeit)
        // Derselbe Wert noch einmal ändert nichts (kein neuer Stand, kein neuer Zeitstempel).
        assertTrue(DruckerAbgleich.setzen(neu, JSONArray().put(JSONObject().put("buchstabe", "C").put("wert", 3.0).put("zeit", 9000)), jetzt = 10_000).second.isEmpty())
        // Jarvis' späterer Wert für C überholt einen älteren von der Seite.
        val spaeter = neu.mitWert("C", 3.2, 4000)
        assertEquals(3.2, DruckerAbgleich.setzen(spaeter, JSONArray().put(JSONObject().put("buchstabe", "C").put("wert", 3.0).put("zeit", 3500)), jetzt = 10_000).first.mass("C")!!.wert!!, 0.0)
        val o = DruckerAbgleich.masseJson(Entwurf.aus(spaeter.json()))
        assertEquals(DruckerAbgleich.stand(spaeter), o.getLong("stand")); assertEquals(3, o.getJSONArray("masse").length())
        // Der Versionsvergleich übersieht reine Zeitstempel.
        val v = spaeter.copy(bauplan = Bauplan.Platte("A", "B", "C", emptyList())).versionSichern("Test").first
        assertTrue(v.mitWert("C", 3.2, 9999).letzteVersionGleich() != null)
    }

    private fun liste(vararg m: JSONObject) = JSONArray(m.toList())
    private fun def(wert: Any?, zeit: Long, gruppe: String = "") = JSONObject().put("buchstabe", "A").put("name", "Länge").put("wert", wert ?: JSONObject.NULL).put("schaetzung", 80).put("zeit", zeit).put("gruppe", gruppe)

    @Test fun `auf der Seite zurück zur Schätzung - der neuere Zeitstempel löscht den Wert, ein älterer nicht`() {
        val e = Entwurf(id = "t", masse = listOf(Mass("A", "Länge", wert = 82.0, zeit = 1000)))
        assertNull(DruckerAbgleich.definitionen(e, liste(def(null, 2000)), 5000).first[0].wert)
        assertEquals(82.0, DruckerAbgleich.definitionen(e, liste(def(null, 500)), 5000).first[0].wert!!, 0.0)
        // Wie bisher: Die Seite kennt den Wert noch gar nicht (Zeit 0), dann bleibt er.
        assertEquals(82.0, DruckerAbgleich.definitionen(e, liste(def(null, 0)), 5000).first[0].wert!!, 0.0)
    }

    @Test fun `passt auf der Seite - festgelegt, nie als gemessen, bis Frank wirklich misst`() {
        val e = Entwurf(id = "t", masse = listOf(Mass("A", "Länge", schaetzung = 80.0)))
        val passt = DruckerAbgleich.definitionen(e, liste(def(80.0, 2000).put("festgelegt", true)), 5000).first[0]
        assertEquals(80.0, passt.wert!!, 0.0); assertTrue(passt.festgelegt)
        val gemessen = DruckerAbgleich.definitionen(e.copy(masse = listOf(passt)), liste(def(81.0, 3000)), 5000).first[0]
        assertEquals(81.0, gemessen.wert!!, 0.0); assertTrue(!gemessen.festgelegt)
    }

    @Test fun `Gruppe und Druckangaben überstehen Speichern und Laden`() {
        val m = DruckerAbgleich.definitionen(Entwurf(id = "t"), liste(def(null, 0, "Bohrung 3"))).first
        val druck = DruckModell.druckZeilen(JSONArray("""[{"name":"Druckzeit","wert":"etwa 43 min"},{"name":"","wert":"x"}]"""))
        val e = Entwurf.aus(JSONObject(Entwurf(id = "t", masse = m, modell = DruckModell("a.3mf", 1, druck = druck)).json().toString()))
        assertEquals("Bohrung 3", e.masse[0].gruppe)
        assertEquals(listOf("Druckzeit" to "etwa 43 min"), e.modell!!.druck)
    }

    @Test fun `In PrusaSlicer öffnen - offener Wunsch steht in der Maßliste und ändert den Stand, erledigt verschwindet er`() {
        val ohne = Entwurf(id = "t", masse = listOf(Mass("A", "Länge")))
        val offen = ohne.copy(oeffnen = OeffnenWunsch(7000))
        assertEquals(0L, DruckerAbgleich.masseJson(ohne).getLong("oeffnen"))
        assertEquals(7000L, DruckerAbgleich.masseJson(offen).getLong("oeffnen"))
        assertTrue(DruckerAbgleich.stand(ohne) != DruckerAbgleich.stand(offen))
        val fertig = Entwurf.aus(JSONObject(offen.copy(oeffnen = OeffnenWunsch(7000, 7000, "Geöffnet.")).json().toString()))
        assertEquals(0L, DruckerAbgleich.masseJson(fertig).getLong("oeffnen"))
        assertEquals("Geöffnet.", fertig.oeffnen!!.meldung)
    }

    @Test fun `Maßschilder überdecken sich nicht und bleiben im Bild`() {
        val belegt = ArrayList<FloatArray>()
        // Zehn Maße dicht beieinander, zwei davon ganz am Rand.
        repeat(10) { i -> belegt += Raum3D.schildPlatz(20f + i * 9, 200f, 60f + i * 9, 220f, 70f, 24f, belegt, 420f, 400f) }
        belegt += Raum3D.schildPlatz(415f, 5f, 419f, 5f, 70f, 24f, belegt, 420f, 400f)
        for (i in belegt.indices) {
            val a = belegt[i]
            assertTrue(a[0] >= 0 && a[1] >= 0 && a[0] + a[2] <= 420f && a[1] + a[3] <= 400f)
            for (j in 0 until i) { val b = belegt[j]; assertTrue("$i über $j", a[0] + a[2] <= b[0] || b[0] + b[2] <= a[0] || a[1] + a[3] <= b[1] || b[1] + b[3] <= a[1]) }
        }
    }

    @Test fun `feste Ansichten zeigen die richtige Seite`() {
        // Zum Betrachter zeigt im Sichtraum die z-Achse: Für jede Ansicht muss die genannte Seite des Teils vorn liegen.
        val erwartet = mapOf("Vorne" to doubleArrayOf(0.0, -1.0, 0.0), "Hinten" to doubleArrayOf(0.0, 1.0, 0.0), "Rechts" to doubleArrayOf(1.0, 0.0, 0.0),
            "Links" to doubleArrayOf(-1.0, 0.0, 0.0), "Oben" to doubleArrayOf(0.0, 0.0, 1.0), "Unten" to doubleArrayOf(0.0, 0.0, -1.0))
        for ((name, w) in Raum3D.ANSICHTEN) erwartet[name]?.let { v ->
            val r = Raum3D.drehung(w.first, w.second)
            assertEquals(name, 1.0, r[6] * v[0] + r[7] * v[1] + r[8] * v[2], 1e-9)
        }
    }
}
