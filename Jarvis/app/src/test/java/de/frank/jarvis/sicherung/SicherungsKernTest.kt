package de.frank.jarvis.sicherung

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Nachweis der Sicherheitsanforderungen der Cloud-Sicherung, ausschließlich mit künstlichen Daten in temporären Ordnern
 * und einem nachgebildeten Drive-Ordner. Echte Nutzerdaten oder Sicherungen werden nie berührt.
 */
class SicherungsKernTest {
    private lateinit var wurzel: File

    @Before fun auf() { wurzel = Files.createTempDirectory("jarvis-sicherung-test").toFile() }
    @After fun ab() { wurzel.deleteRecursively() }

    // ------------------------------------------------------------------ Hilfen

    private fun schreibe(f: File, text: String) { f.parentFile.mkdirs(); f.writeText(text) }

    /** Ein künstlicher App-Stand: files/, databases/, shared_prefs/, no_backup/. */
    private inner class App(name: String) {
        val basis = File(wurzel, name)
        val dateien = File(basis, "files")
        val db = File(basis, "databases")
        val prefs = File(basis, "shared_prefs")
        val arbeit = File(basis, "no_backup")
        init {
            schreibe(File(dateien, "merk.md"), "alter Merktext")
            schreibe(File(dateien, "gespraeche/1.json"), "{\"alt\":1}")
            schreibe(File(dateien, "nur-alt.txt"), "nur im alten Stand")
            schreibe(File(dateien, "logbuch/heute.log"), "Logbuch bleibt")
            schreibe(File(db, "wissen.db"), "ALTE-DB")
            schreibe(File(db, "wissen.db-wal"), "ALTES-WAL")
            schreibe(File(prefs, "jarvis.xml"), "<map><string name=\"a\">alt</string></map>")
            arbeit.mkdirs()
        }
        fun einspielung(stoerung: (String) -> Unit = {}) = Einspielung(dateien, db, prefs, arbeit, stoerung = stoerung)
        fun stand(): Map<String, String> = listOf(dateien, db, prefs).flatMap { d ->
            d.walkTopDown().filter { it.isFile }.map { "${d.name}/${it.relativeTo(d).invariantSeparatorsPath}" to it.readText() }.toList()
        }.toMap()
        /** Was der Test als Einstellungsschritt tut: eine Datei ändern, eine neu anlegen (wie SharedPreferences.commit). */
        val einstellungen: (File?) -> Unit = { f ->
            assertTrue(f != null && f.readText().contains("\"jarvis\""))
            schreibe(File(prefs, "jarvis.xml"), "<map><string name=\"a\">neu</string></map>")
            schreibe(File(prefs, "neu.xml"), "<map/>")
            schreibe(File(dateien, "umzug.json"), "{}")
        }
    }

    /** Baut eine künstliche Sicherung (Fassung 2, mit Prüfliste). */
    private fun neueSicherung(ziel: File = File(wurzel, "sicherung.zip")): File {
        SicherungsArchiv.Schreiber(ziel.outputStream()).use { s ->
            s.text(SicherungsArchiv.KOPF, "{\"format\":\"de.frank.jarvis.cloudsicherung\",\"version\":2}")
            s.text("files/merk.md", "neuer Merktext")
            s.text("files/gespraeche/1.json", "{\"neu\":1}")
            s.text("files/gespraeche/2.json", "{\"neu\":2}")
            s.text("databases/wissen.db", "NEUE-DB")
            s.text(SicherungsArchiv.EINSTELLUNGEN, "{\"jarvis\":{\"a\":{\"t\":\"s\",\"v\":\"neu\"}}}")
            s.abschliessen()
        }
        return ziel
    }

    private val erwartetNeu = mapOf(
        "files/merk.md" to "neuer Merktext",
        "files/gespraeche/1.json" to "{\"neu\":1}",
        "files/gespraeche/2.json" to "{\"neu\":2}",
        "files/logbuch/heute.log" to "Logbuch bleibt",
        "files/umzug.json" to "{}",
        "databases/wissen.db" to "NEUE-DB",
        "shared_prefs/jarvis.xml" to "<map><string name=\"a\">neu</string></map>",
        "shared_prefs/neu.xml" to "<map/>",
    )

    private fun bereitlegen(app: App, zip: File = neueSicherung()) {
        val e = app.einspielung()
        SicherungsArchiv.entpacke(zip, e.neu, SicherungsArchiv.pruefe(zip))
        e.alsBereitMarkieren("05.12.2026")
    }

    /** Simuliert den Tod des Vorgangs: kein Exception, wird also von keinem Fänger aufgefangen. */
    private class Absturz(schritt: String) : Error(schritt)

    private fun schritteEinesTauschs(): List<String> {
        val app = App("aufzeichnung")
        bereitlegen(app)
        val schritte = mutableListOf<String>()
        app.einspielung { schritte += it }.beimStart(app.einstellungen)
        return schritte
    }

    // ------------------------------------------------------------------ Archiv

    @Test fun neueSicherungIstVollstaendigGeprueft() {
        val b = SicherungsArchiv.pruefe(neueSicherung())
        assertTrue(b.mitPruefliste)
        assertEquals(6, b.eintraege.size)
        assertTrue(b.kopf.contains("cloudsicherung"))
    }

    @Test fun abgeschnitteneSicherungWirdAbgelehnt() {
        val zip = neueSicherung()
        val bytes = zip.readBytes()
        for (laenge in listOf(bytes.size - 1, bytes.size - 30, bytes.size / 2, 40)) {
            val kaputt = File(wurzel, "kurz-$laenge.zip").apply { writeBytes(bytes.copyOf(laenge)) }
            try { SicherungsArchiv.pruefe(kaputt); fail("abgeschnitten auf $laenge Byte nicht erkannt") } catch (_: SicherungsFehler) {}
        }
    }

    @Test fun jedesVeraenderteByteWirdErkannt() {
        val bytes = neueSicherung().readBytes()
        val a = SicherungsArchiv.pruefe(neueSicherung(File(wurzel, "ref.zip"))).eintraege
        var erkannt = 0
        for (i in bytes.indices) {
            val b = bytes.copyOf().also { it[i] = (it[i].toInt() xor 0x5A).toByte() }
            val f = File(wurzel, "kippen.zip").apply { writeBytes(b) }
            val ok = try { SicherungsArchiv.pruefe(f); true } catch (_: SicherungsFehler) { false }
            if (!ok) erkannt++
            else {
                // Nicht erkannt sind nur Bytes ohne Inhaltsbedeutung (Zeitstempel, Kommentare); der Inhalt bleibt gleich.
                assertEquals("Byte $i verändert den Inhalt unbemerkt", a, SicherungsArchiv.pruefe(f).eintraege)
            }
        }
        assertTrue(erkannt > bytes.size / 2)
    }

    @Test fun falschePruefsummeInDerPrueflisteWirdAbgelehnt() {
        val zip = File(wurzel, "falsch.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            fun e(n: String, t: String) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
            e(SicherungsArchiv.KOPF, "{\"format\":\"de.frank.jarvis.cloudsicherung\",\"version\":2}")
            e("files/a.txt", "Inhalt")
            e(SicherungsArchiv.PRUEFLISTE, "jarvis-pruefliste 1\n" + "0".repeat(64) + " 7 files/a.txt\n" +
                SicherungsArchiv.sha256(ByteArrayInputStream("{\"format\":\"de.frank.jarvis.cloudsicherung\",\"version\":2}".toByteArray())).let { "${it.sha256} ${it.groesse} ${SicherungsArchiv.KOPF}\n" } + "anzahl 2\n")
        }
        try { SicherungsArchiv.pruefe(zip); fail() } catch (e: SicherungsFehler) { assertTrue(e.message!!.contains("Prüfsumme")) }
    }

    @Test fun fehlenderEintragLautPrueflisteWirdAbgelehnt() {
        val zip = File(wurzel, "fehlt.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry(SicherungsArchiv.KOPF)); z.write("{}".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry(SicherungsArchiv.PRUEFLISTE))
            z.write(("jarvis-pruefliste 1\n" + SicherungsArchiv.sha256(ByteArrayInputStream("{}".toByteArray())).let { "${it.sha256} 2 ${SicherungsArchiv.KOPF}\n" } +
                "${"a".repeat(64)} 5 files/weg.txt\nanzahl 2\n").toByteArray()); z.closeEntry()
        }
        try { SicherungsArchiv.pruefe(zip); fail() } catch (e: SicherungsFehler) { assertTrue(e.message!!.contains("unvollständig")) }
    }

    @Test fun alteSicherungOhnePrueflisteBleibtLesbarUndEinspielbar() {
        val zip = File(wurzel, "alt.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            fun e(n: String, t: String) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
            e(SicherungsArchiv.KOPF, "{\"format\":\"de.frank.jarvis.cloudsicherung\",\"version\":1}")
            e("files/merk.md", "aus alter Sicherung")
            e("databases/wissen.db", "ALT-FORMAT-DB")
            e(SicherungsArchiv.EINSTELLUNGEN, "{\"jarvis\":{}}")
        }
        val b = SicherungsArchiv.pruefe(zip)
        assertFalse(b.mitPruefliste)
        val app = App("altformat")
        bereitlegen(app, zip)
        val r = app.einspielung().beimStart(app.einstellungen)
        assertEquals(Einspielung.Ausgang.EINGESPIELT, r.ausgang)
        assertEquals("aus alter Sicherung", File(app.dateien, "merk.md").readText())
        assertEquals("ALT-FORMAT-DB", File(app.db, "wissen.db").readText())
        assertFalse(File(app.db, "wissen.db-wal").exists())
    }

    @Test fun alteSicherungMitKaputterCrcWirdAbgelehnt() {
        val zip = File(wurzel, "alt-kaputt.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry(SicherungsArchiv.KOPF)); z.write("{}".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("files/gross.txt")); z.write("x".repeat(5000).toByteArray()); z.closeEntry()
        }
        val bytes = zip.readBytes()
        val i = bytes.size / 3
        bytes[i] = (bytes[i].toInt() xor 0xFF).toByte()
        zip.writeBytes(bytes)
        try { SicherungsArchiv.pruefe(zip); fail() } catch (_: SicherungsFehler) {}
    }

    @Test fun gefaehrlichePfadeWerdenAbgelehnt() {
        val zip = File(wurzel, "pfad.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry(SicherungsArchiv.KOPF)); z.write("{}".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("files/../../ausbruch.txt")); z.write("x".toByteArray()); z.closeEntry()
        }
        try { SicherungsArchiv.pruefe(zip); fail() } catch (e: SicherungsFehler) { assertTrue(e.message!!.contains("Pfad")) }
    }

    @Test fun ohneKopfKeineJarvisSicherung() {
        val zip = File(wurzel, "fremd.zip")
        ZipOutputStream(zip.outputStream()).use { z -> z.putNextEntry(ZipEntry("irgendwas.txt")); z.write("x".toByteArray()); z.closeEntry() }
        try { SicherungsArchiv.pruefe(zip); fail() } catch (e: SicherungsFehler) { assertTrue(e.message!!.contains("keine Jarvis-Sicherung")) }
    }

    @Test fun abgebrochenesLesenEinerQuelleLaesstDieSicherungScheitern() {
        val zip = File(wurzel, "abbruch.zip")
        val kaputt = object : InputStream() {
            var n = 0
            override fun read(): Int { if (n++ > 100) throw IOException("Quelle weg"); return 'a'.code }
        }
        try {
            SicherungsArchiv.Schreiber(zip.outputStream()).use { s ->
                s.text(SicherungsArchiv.KOPF, "{}")
                val f = File(wurzel, "quelle.txt").apply { writeText("x") }
                // Über eine Datei-Attrappe nicht möglich; der private Weg ist derselbe wie für text(): Fehler muss durchschlagen.
                val m = s.javaClass.getDeclaredMethod("schreibe", String::class.java, InputStream::class.java, java.lang.Long::class.java)
                m.isAccessible = true
                m.invoke(s, "files/quelle.txt", kaputt, f.lastModified())
                s.abschliessen()
            }
            fail("Abbruch beim Lesen wurde verschluckt")
        } catch (e: java.lang.reflect.InvocationTargetException) {
            assertTrue(e.targetException is IOException)
        }
        try { SicherungsArchiv.pruefe(zip); fail("halbe Sicherung gilt als gültig") } catch (_: SicherungsFehler) {}
    }

    @Test fun verschwundeneQuelleWirdUebergangen() {
        val zip = File(wurzel, "weg.zip")
        SicherungsArchiv.Schreiber(zip.outputStream()).use { s ->
            s.text(SicherungsArchiv.KOPF, "{}")
            assertFalse(s.datei("files/weg.txt", File(wurzel, "gibt-es-nicht.txt")))
            s.abschliessen()
        }
        assertEquals(setOf(SicherungsArchiv.KOPF), SicherungsArchiv.pruefe(zip).eintraege.keys)
    }

    // ------------------------------------------------------------------ Einspielen

    @Test fun erfolgreichesEinspielenErsetztVollstaendigUndBehaeltLogbuch() {
        val app = App("erfolg")
        bereitlegen(app)
        val r = app.einspielung().beimStart(app.einstellungen)
        assertEquals(Einspielung.Ausgang.EINGESPIELT, r.ausgang)
        assertEquals(erwartetNeu, app.stand())
        assertFalse(File(app.arbeit, "wiederherstellung-alt").exists())
        assertFalse(File(app.arbeit, "wiederherstellung-neu").exists())
        assertFalse(File(app.arbeit, "wiederherstellung-tausch").exists())
        // Zweiter Start: nichts mehr zu tun.
        assertEquals(Einspielung.Ausgang.NICHTS, app.einspielung().beimStart(app.einstellungen).ausgang)
        assertEquals(erwartetNeu, app.stand())
    }

    @Test fun unvollstaendigerZwischenstandWirdVerworfenOhneDatenZuBeruehren() {
        val app = App("unfertig")
        val vorher = app.stand()
        val e = app.einspielung()
        SicherungsArchiv.entpacke(neueSicherung(), e.neu, SicherungsArchiv.pruefe(neueSicherung()))
        // Keine Bereit-Marke: Auspacken wurde nicht abgeschlossen.
        assertEquals(Einspielung.Ausgang.NICHTS, e.beimStart(app.einstellungen).ausgang)
        assertEquals(vorher, app.stand())
        assertFalse(e.neu.exists())
    }

    @Test fun fehlerAnJedemSchrittRolltVollstaendigZurueck() {
        val schritte = schritteEinesTauschs()
        assertTrue(schritte.size >= 10)
        for (schritt in schritte) {
            val app = App("fehler-${schritte.indexOf(schritt)}")
            val vorher = app.stand()
            bereitlegen(app)
            val r = app.einspielung { if (it == schritt) throw IOException("künstlicher Fehler bei $it") }.beimStart(app.einstellungen)
            if (schritt == "nach-abschluss") {
                // Nach dem Abschluss ist der neue Stand gültig; nur das Aufräumen fehlt und wird nachgeholt.
                assertEquals(erwartetNeu, app.stand())
                assertEquals(Einspielung.Ausgang.EINGESPIELT, r.ausgang)
                assertEquals(Einspielung.Ausgang.NICHTS, app.einspielung().beimStart(app.einstellungen).ausgang)
                assertEquals(erwartetNeu, app.stand())
                continue
            }
            assertEquals("Schritt $schritt", Einspielung.Ausgang.ZURUECKGEROLLT, r.ausgang)
            assertEquals("Schritt $schritt", vorher, app.stand())
            assertEquals("Schritt $schritt", schritt == "vor-abschluss", r.neustartNoetig)
            assertFalse(File(app.arbeit, "wiederherstellung-tausch").exists())
            assertFalse(File(app.arbeit, "wiederherstellung-alt").exists())
            // Der abgelehnte Zwischenstand darf nie später doch noch eingespielt werden.
            assertFalse("Schritt $schritt", app.einspielung().bereit())
            assertEquals(Einspielung.Ausgang.NICHTS, app.einspielung().beimStart(app.einstellungen).ausgang)
            assertEquals("Schritt $schritt", vorher, app.stand())
        }
    }

    @Test fun geraetelokaleDateienBleibenUndAenderungszeitKommtAusDerSicherung() {
        val app = App("lokal")
        schreibe(File(app.dateien, "zugang.json"), "lokaler Zugang")
        val zip = File(wurzel, "zeit.zip")
        SicherungsArchiv.Schreiber(zip.outputStream()).use { s ->
            s.text(SicherungsArchiv.KOPF, "{}")
            val quelle = File(wurzel, "q.md").apply { writeText("alt"); setLastModified(1_700_000_000_000L) }
            s.datei("files/merk.md", quelle)
            s.text(SicherungsArchiv.EINSTELLUNGEN, "{\"jarvis\":{}}")
            s.abschliessen()
        }
        val e = Einspielung(app.dateien, app.db, app.prefs, app.arbeit, bleibt = setOf("logbuch", "zugang.json"))
        SicherungsArchiv.entpacke(zip, e.neu, SicherungsArchiv.pruefe(zip))
        e.alsBereitMarkieren("x")
        assertEquals(Einspielung.Ausgang.EINGESPIELT, e.beimStart(app.einstellungen).ausgang)
        assertEquals("lokaler Zugang", File(app.dateien, "zugang.json").readText())
        assertEquals(1_700_000_000_000L / 2000, File(app.dateien, "merk.md").lastModified() / 2000)
    }

    @Test fun verworfeneDateiMitNeuerKennungWirdUeberDenNamenGefunden() {
        val o = ordnerMitVierzehn(); val m = Merker()
        val id = o.anlegen(neuerName); o.dateien[id] = neuerName to ByteArray(10)
        // Anbieter vergibt nach dem Hochladen eine andere Kennung.
        o.dateien["umbenannt"] = o.dateien.remove(id)!!
        m.verworfen = setOf(Ablageordner.Datei(id, neuerName))
        Hochladen.aufraeumen(o, o.liste(), 14, m, null, ::gehoert)
        assertFalse(o.dateien.containsKey("umbenannt"))
        // Die halbe Datei zählt nicht mit: Es bleiben die 13 neuesten geprüften (Platz 14 gehört der neuen Sicherung).
        assertEquals(13, o.liste().count { gehoert(it.name) })
        assertTrue(o.liste().any { it.name == "Jarvis-Sicherung-2026-11-14_03-00.zip" })
        assertTrue(m.verworfen.isEmpty())
    }

    @Test fun absturzAnJedemSchrittWirdBeimNaechstenStartZurueckgerollt() {
        val schritte = schritteEinesTauschs()
        for (schritt in schritte) {
            val app = App("absturz-${schritte.indexOf(schritt)}")
            val vorher = app.stand()
            bereitlegen(app)
            try { app.einspielung { if (it == schritt) throw Absturz(it) }.beimStart(app.einstellungen); fail() } catch (_: Absturz) {}
            val r = app.einspielung().beimStart(app.einstellungen)
            if (schritt == "vor-journal") {
                // Absturz, bevor irgendetwas angefasst wurde: Der nächste Start spielt wie gewünscht ein.
                assertEquals(Einspielung.Ausgang.EINGESPIELT, r.ausgang)
                assertEquals(erwartetNeu, app.stand())
                continue
            }
            if (schritt == "nach-abschluss") {
                assertEquals(erwartetNeu, app.stand())
                assertEquals(Einspielung.Ausgang.NICHTS, r.ausgang)
                assertFalse(File(app.arbeit, "wiederherstellung-alt").exists())
                continue
            }
            assertEquals("Schritt $schritt", Einspielung.Ausgang.ZURUECKGEROLLT, r.ausgang)
            assertEquals("Schritt $schritt", vorher, app.stand())
        }
    }

    @Test fun absturzWaehrendDesZurueckrollensWirdFortgesetzt() {
        // Schritte des Zurückrollens aufzeichnen (nach einem Absturz kurz vor dem Abschluss: der schwerste Fall).
        val auf = App("rueck-aufzeichnung")
        bereitlegen(auf)
        try { auf.einspielung { if (it == "vor-abschluss") throw Absturz(it) }.beimStart(auf.einstellungen) } catch (_: Absturz) {}
        val rueck = mutableListOf<String>()
        auf.einspielung { rueck += it }.beimStart(auf.einstellungen)
        assertTrue(rueck.any { it.startsWith("zurueck:") } && rueck.contains("zurueck-einstellungen"))
        for (abbruchTausch in listOf("auslagern:nur-alt.txt", "einsetzen:merk.md", "einstellungen", "vor-abschluss")) {
            for (abbruchRueck in rueck) {
                val app = App("rueck-${abbruchTausch.hashCode()}-${rueck.indexOf(abbruchRueck)}")
                val vorher = app.stand()
                bereitlegen(app)
                try { app.einspielung { if (it == abbruchTausch) throw Absturz(it) }.beimStart(app.einstellungen) } catch (_: Absturz) {}
                try { app.einspielung { if (it == abbruchRueck) throw Absturz(it) }.beimStart(app.einstellungen) } catch (_: Absturz) {}
                app.einspielung().beimStart(app.einstellungen)
                assertEquals("Tausch $abbruchTausch, Rückrollen $abbruchRueck", vorher, app.stand())
                assertFalse(File(app.arbeit, "wiederherstellung-tausch").exists())
            }
        }
    }

    @Test fun beschaedigteSicherungKommtNieInDenZwischenstand() {
        val app = App("kaputt")
        val vorher = app.stand()
        val zip = neueSicherung()
        val bytes = zip.readBytes()
        zip.writeBytes(bytes.copyOf(bytes.size - 10))
        try { bereitlegen(app, zip); fail() } catch (_: SicherungsFehler) {}
        assertFalse(app.einspielung().bereit())
        assertEquals(Einspielung.Ausgang.NICHTS, app.einspielung().beimStart(app.einstellungen).ausgang)
        assertEquals(vorher, app.stand())
    }

    // ------------------------------------------------------------------ Hochladen

    /** Nachgebildeter Drive-Ordner mit einstellbaren Fehlern. */
    private class FalscherOrdner : Ablageordner {
        val dateien = linkedMapOf<String, Pair<String, ByteArray>>()
        var naechste = 0
        var schreibFehler = false
        var rueckleseFehler = 0
        var kippen = false
        var loeschenGeht = true
        var gemeldeteGroesse: Long? = null
        override fun liste() = dateien.map { (id, d) -> Ablageordner.Datei(id, d.first) }
        override fun anlegen(name: String) = "id${naechste++}".also { dateien[it] = name to ByteArray(0) }
        override fun schreibe(id: String, quelle: File) {
            if (schreibFehler) { dateien[id] = dateien[id]!!.first to quelle.readBytes().copyOf(100); throw IOException("Netz weg") }
            dateien[id] = dateien[id]!!.first to quelle.readBytes()
        }
        override fun oeffne(id: String): InputStream {
            if (rueckleseFehler-- > 0) throw IOException("noch nicht lesbar")
            val b = dateien[id]!!.second.copyOf()
            if (kippen && b.isNotEmpty()) b[b.size / 2] = (b[b.size / 2] + 1).toByte()
            return ByteArrayInputStream(b)
        }
        override fun groesse(id: String) = gemeldeteGroesse ?: dateien[id]?.second?.size?.toLong()
        override fun loesche(id: String) = loeschenGeht && dateien.remove(id) != null
    }

    private class Merker : Hochlademerker {
        override var offen: Ablageordner.Datei? = null
        override var verworfen: Set<Ablageordner.Datei> = emptySet()
    }

    private fun ordnerMitVierzehn(): FalscherOrdner = FalscherOrdner().apply {
        for (i in 1..14) { val id = anlegen("Jarvis-Sicherung-2026-11-%02d_03-00.zip".format(i)); dateien[id] = dateien[id]!!.first to "alt$i".toByteArray() }
        dateien["fremd"] = "Notizen.txt" to "x".toByteArray()
    }

    private fun gehoert(n: String) = n.startsWith("Jarvis-Sicherung-") && n.endsWith(".zip")
    private val neuerName = "Jarvis-Sicherung-2026-12-05_03-00.zip"

    private fun lauf(o: FalscherOrdner, m: Merker): Result<String> {
        Hochladen.liegengebliebenVerwerfen(m)
        val vorher = o.liste()
        return runCatching { Hochladen.hochladenUndPruefen(o, neueSicherung(), neuerName, m, warte = {}) }
            .onSuccess { Hochladen.aufraeumen(o, vorher, 14, m, it, ::gehoert) }
    }

    @Test fun erfolgreichesHochladenBereinigtErstDanachAufVierzehn() {
        val o = ordnerMitVierzehn(); val m = Merker()
        assertTrue(lauf(o, m).isSuccess)
        val namen = o.liste().map { it.name }.filter(::gehoert).sorted()
        assertEquals(14, namen.size)
        assertEquals(neuerName, namen.last())
        assertFalse("älteste muss weg", namen.contains("Jarvis-Sicherung-2026-11-01_03-00.zip"))
        assertTrue("fremde Dateien bleiben", o.liste().any { it.name == "Notizen.txt" })
        assertEquals(null, m.offen)
    }

    @Test fun abgebrochenerUploadLaesstAlleVierzehnUnberuehrt() {
        val o = ordnerMitVierzehn().apply { schreibFehler = true }; val m = Merker()
        val vorher = o.dateien.mapValues { it.value.second.toList() }
        assertTrue(lauf(o, m).isFailure)
        assertEquals(vorher, o.dateien.mapValues { it.value.second.toList() })
        assertEquals(null, m.offen)
    }

    @Test fun abweichendesZuruecklesenLaesstAlleVierzehnUnberuehrt() {
        val o = ordnerMitVierzehn().apply { kippen = true }; val m = Merker()
        val vorher = o.dateien.keys.toSet()
        val e = lauf(o, m).exceptionOrNull()
        assertTrue(e is SicherungsFehler && e.message!!.contains("weicht"))
        assertEquals(vorher, o.dateien.keys.toSet())
    }

    @Test fun falscheGemeldeteGroesseGiltAlsFehler() {
        val o = ordnerMitVierzehn().apply { gemeldeteGroesse = 7 }; val m = Merker()
        assertTrue(lauf(o, m).isFailure)
        assertEquals(15, o.dateien.size)
    }

    @Test fun kurzzeitigNichtLesbarWirdNachVersuchenGeprueft() {
        val o = ordnerMitVierzehn().apply { rueckleseFehler = 2 }; val m = Merker()
        assertTrue(lauf(o, m).isSuccess)
    }

    @Test fun nichtLoeschbareUngepruefteDateiVerdraengtNieEineGepruefte() {
        val o = ordnerMitVierzehn().apply { kippen = true; loeschenGeht = false }; val m = Merker()
        assertTrue(lauf(o, m).isFailure)
        assertEquals(1, m.verworfen.size)
        // Nächster Lauf gelingt: die ungeprüfte Datei wird entfernt und nie als Sicherung mitgezählt.
        o.kippen = false; o.loeschenGeht = true
        val vorherigeGute = o.liste().filter { gehoert(it.name) && m.verworfen.none { v -> v.id == it.id } }.map { it.name }.sortedDescending()
        assertTrue(runCatching {
            val vorher = o.liste()
            val id = Hochladen.hochladenUndPruefen(o, neueSicherung(), "Jarvis-Sicherung-2026-12-06_03-00.zip", m, warte = {})
            Hochladen.aufraeumen(o, vorher, 14, m, id, ::gehoert)
        }.isSuccess)
        val jetzt = o.liste().filter { gehoert(it.name) }.map { it.name }.sortedDescending()
        assertEquals(14, jetzt.size)
        assertEquals(listOf("Jarvis-Sicherung-2026-12-06_03-00.zip") + vorherigeGute.take(13), jetzt)
        assertTrue(m.verworfen.isEmpty())
    }

    @Test fun absturzWaehrendDesHochladensWirdBeimNaechstenLaufVerworfen() {
        val o = ordnerMitVierzehn(); val m = Merker()
        // Lauf stirbt nach dem Anlegen: Merker steht, Datei halb in Drive.
        val id = o.anlegen(neuerName); m.offen = Ablageordner.Datei(id, neuerName)
        o.dateien[id] = neuerName to ByteArray(10)
        assertTrue(lauf(o, m).isSuccess)
        assertFalse("halbe Datei muss weg", o.dateien.containsKey(id))
        assertEquals(14, o.liste().count { gehoert(it.name) })
        assertTrue(o.liste().filter { gehoert(it.name) }.all { d -> o.dateien[d.id]!!.second.size != 10 })
    }

    @Test fun ergebnisDesZuruecklesensUnterscheidetInhalte() {
        assertNotEquals(SicherungsArchiv.sha256(ByteArrayInputStream("a".toByteArray())), SicherungsArchiv.sha256(ByteArrayInputStream("b".toByteArray())))
    }
}
