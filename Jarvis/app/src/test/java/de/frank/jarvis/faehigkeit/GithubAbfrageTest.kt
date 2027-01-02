package de.frank.jarvis.faehigkeit

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import de.frank.jarvis.data.GithubSchluessel

/** Regression zum 401 bei „Repo lesen“ (11.12.2026): Schlüssel bereinigen, Fehler weiterhin richtig einordnen. Die Testschlüssel sind bewusst keine echten Token. */
class GithubAbfrageTest {
    private lateinit var server: MockWebServer
    private val client = OkHttpClient.Builder().readTimeout(2, TimeUnit.SECONDS).build()
    private val basis get() = server.url("").toString().trimEnd('/')

    // Form wie ein klassischer bzw. fein granularer Schlüssel, aber erkennbar Attrappen.
    private val klassisch = "ghp_" + "TESTWERT".repeat(5)
    private val fein = "github_pat_" + "TEST_WERT_".repeat(6)

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun ende() { server.shutdown() }

    private fun abfrage(token: String) = GithubAbfrage.abfragen(client, "/repos/a/b/contents", token, basis = basis, takt = takt)

    private fun z(code: Int) = Char(code).toString()

    @Test fun bereinigtBeiwerkAusDerZwischenablage() {
        val erwartet = klassisch
        val nbsp = z(0xA0)
        listOf(
            erwartet, " $erwartet\n", "\"$erwartet\"", "${z(0x201E)}$erwartet${z(0x201C)}", "Bearer $erwartet", "token $erwartet", "Authorization: Bearer $erwartet",
            z(0x200B) + erwartet + z(0xFEFF), "${erwartet.take(10)}\n${erwartet.drop(10)}", nbsp + erwartet + nbsp, "Bearer$nbsp$erwartet",
            z(0x200E) + erwartet + z(0x202C) + z(0x2063), "GITHUB_TOKEN=$erwartet", "token: $erwartet,",
        ).forEach { assertEquals("Eingabe: ${it.length} Zeichen", erwartet, GithubSchluessel.bereinigt(it)) }
        assertEquals(fein, GithubSchluessel.bereinigt("  'Bearer $fein'  "))
        assertEquals(fein, GithubSchluessel.bereinigt("GH_TOKEN=$fein"))
        assertEquals("", GithubSchluessel.bereinigt("  \n "))
        assertEquals("", GithubSchluessel.bereinigt("\"\"" + z(0x200B)))
    }

    @Test fun erkenntDieFormEchterSchluessel() {
        assertTrue(GithubSchluessel.formPasst(klassisch))
        assertTrue(GithubSchluessel.formPasst(fein))
        assertTrue("alter Schlüssel ohne Kennung", GithubSchluessel.formPasst("0123456789abcdef".repeat(3).take(40)))
        assertFalse(GithubSchluessel.formPasst("ghp_kurz"))
        assertFalse(GithubSchluessel.formPasst("mein-passwort"))
    }

    @Test fun sendetBereinigtenSchluesselAlsBearer() {
        server.enqueue(MockResponse().setBody("[]"))
        assertEquals("[]", abfrage("Bearer \"$klassisch\"\n"))
        val anfrage = server.takeRequest()
        assertEquals("Bearer $klassisch", anfrage.getHeader("Authorization"))
        assertEquals("GET", anfrage.method)
    }

    @Test fun ohneSchluesselKeinAuthorizationKopf() {
        server.enqueue(MockResponse().setBody("{}"))
        abfrage("  ")
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun abgelehnterSchluesselBleibtUngueltigOderAbgelaufen() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"message\":\"Bad credentials\"}"))
        val f = fehler { abfrage(klassisch) }
        assertEquals(401, f.code)
        assertTrue(f.message!!.startsWith(GithubAbfrage.UNGUELTIG))
        assertTrue(f.message!!.contains("GitHub: Bad credentials"))
        assertFalse("Form passt, also kein Formhinweis", f.message!!.contains("nicht die Form"))
        assertFalse(f.message!!.contains(klassisch))
    }

    @Test fun abgelehnterWertOhneSchluesselformBekommtHinweis() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"message\":\"Bad credentials\"}"))
        val f = fehler { abfrage("ghp_abgeschnitten") }
        assertTrue(f.message!!.startsWith(GithubAbfrage.UNGUELTIG))
        assertTrue(f.message!!.contains("nicht die Form eines GitHub-Schlüssels"))
        assertFalse(f.message!!.contains("ghp_abgeschnitten"))
    }

    @Test fun nichtSendbareZeichenWerdenAlsSchluesselfehlerGemeldetOhneWert() {
        val f = fehler { abfrage("ghp_" + z(0xE4) + "wert") }
        assertEquals(0, f.code)
        assertEquals(GithubAbfrage.NICHT_SENDBAR, f.message)
        assertEquals("nichts gesendet", 0, server.requestCount)
    }

    @Test fun abfragegrenzeBerechtigungUndNichtGefundenWieBisher() {
        server.enqueue(MockResponse().setResponseCode(403).addHeader("x-ratelimit-remaining", "0").setBody("{}"))
        assertTrue(fehler { abfrage(klassisch) }.message!!.startsWith("Die Abfragegrenze von GitHub ist erreicht. In einigen Minuten"))
        server.enqueue(MockResponse().setResponseCode(403).addHeader("x-ratelimit-remaining", "0").setBody("{}"))
        assertTrue(fehler { abfrage("") }.message!!.contains("ohne Schlüssel 60 Abfragen"))
        server.enqueue(MockResponse().setResponseCode(403).setBody("{\"message\":\"Resource not accessible by personal access token\"}"))
        assertEquals("GitHub verweigert das; dem Schlüssel fehlt vermutlich die Berechtigung (Resource not accessible by personal access token).", fehler { abfrage(klassisch) }.message)
        server.enqueue(MockResponse().setResponseCode(404).setBody("{\"message\":\"Not Found\"}"))
        assertEquals("Auf GitHub nicht gefunden (Pfad oder Zweig prüfen).", fehler { abfrage(klassisch) }.message)
        server.enqueue(MockResponse().setResponseCode(502).setBody("{\"message\":\"Server Error\"}"))
        assertEquals("GitHub meldet Fehler 502: Server Error", fehler { abfrage(klassisch) }.message)
    }

    @Test fun verbindungsabbruchBleibtNetzfehler() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        try { abfrage(klassisch); fail("IOException erwartet") } catch (e: IOException) { /* zentral als Netzunterbrechung eingeordnet */ }
    }

    @Test fun abgelehnterSchluesselLiestOhneSchluesselUndMeldetDenFehler() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"message\":\"Bad credentials\"}"))
        server.enqueue(MockResponse().setBody("[1]"))
        var gemeldet: GithubAbfrage.GithubFehler? = null
        assertEquals("[1]", GithubAbfrage.abfragen(client, "/repos/a/b/contents", klassisch, basis = basis, takt = takt, ohneSchluessel = { gemeldet = it }))
        assertEquals(401, gemeldet!!.code)
        assertTrue(gemeldet!!.message!!.startsWith(GithubAbfrage.UNGUELTIG))
        assertEquals("Bearer $klassisch", server.takeRequest().getHeader("Authorization"))
        assertNull("zweiter Versuch ohne Schlüssel", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun scheitertAuchOhneSchluesselKommtDerUrspruenglicheFehler() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"message\":\"Bad credentials\"}"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("{\"message\":\"Not Found\"}"))
        var gemeldet = false
        val f = fehler { GithubAbfrage.abfragen(client, "/repos/a/privat", klassisch, basis = basis, takt = takt, ohneSchluessel = { gemeldet = true }) }
        assertEquals(401, f.code)
        assertFalse(gemeldet)
    }

    @Test fun nichtSendbarerSchluesselLiestOhneSchluessel() {
        server.enqueue(MockResponse().setBody("{}"))
        var gemeldet: GithubAbfrage.GithubFehler? = null
        assertEquals("{}", GithubAbfrage.abfragen(client, "/x", "ghp_" + z(0xE4) + "wert", basis = basis, takt = takt, ohneSchluessel = { gemeldet = it }))
        assertEquals(0, gemeldet!!.code)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun andereFehlerOhneZweitenVersuch() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("{}"))
        fehler { GithubAbfrage.abfragen(client, "/x", klassisch, basis = basis, takt = takt, ohneSchluessel = { fail("kein Zweitversuch") }) }
        assertEquals(1, server.requestCount)
    }

    @Test fun zweiteAbfragegrenzeUndLeererGrund() {
        server.enqueue(MockResponse().setResponseCode(403).setBody("{\"message\":\"You have exceeded a secondary rate limit.\"}"))
        assertTrue(fehler { abfrage(klassisch) }.message!!.startsWith("Die Abfragegrenze von GitHub ist erreicht"))
        server.enqueue(MockResponse().setResponseCode(429).setBody(""))
        assertTrue(fehler { abfrage(klassisch) }.message!!.startsWith("Die Abfragegrenze von GitHub ist erreicht"))
        server.enqueue(MockResponse().setResponseCode(502).setBody("<html>"))
        assertEquals("GitHub meldet Fehler 502.", fehler { abfrage(klassisch) }.message)
        server.enqueue(MockResponse().setResponseCode(403).setBody(""))
        assertEquals("GitHub verweigert das; dem Schlüssel fehlt vermutlich die Berechtigung.", fehler { abfrage(klassisch) }.message)
    }

    // ---- Abfragegrenze abwarten (02.01.2027, 10:24:14: elfte Code-Suche in einer Minute) ----

    @Volatile private var zeit = 1_000_000_000_000L
    private val pausen = mutableListOf<Long>()
    private val takt = GithubTakt(uhr = { zeit }, warten = { zeit += it; pausen += it })
    private fun datum() = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(java.time.Instant.ofEpochMilli(zeit).atZone(java.time.ZoneOffset.UTC))
    private fun grenze(resetInS: Long) = MockResponse().setResponseCode(403).addHeader("Date", datum()).addHeader("x-ratelimit-remaining", "0")
        .addHeader("x-ratelimit-reset", (zeit / 1000 + resetInS).toString()).setBody("{\"message\":\"API rate limit exceeded\"}")
    private fun suche(token: String = klassisch) = GithubAbfrage.abfragen(client, "/search/code?q=x", token, basis = basis, takt = takt)

    /** GitHub nachgebildet: je Minute zehn Code-Suchen, die Minute beginnt mit der ersten. Dreißig schnelle Suchen gelingen alle. */
    @Test fun vieleSchnelleSuchenGelingenAlleOhneFehler() {
        var beginn = 0L
        var anzahl = 0
        var abgelehnt = 0
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                if (zeit - beginn >= 60_000L) { beginn = zeit; anzahl = 0 }
                anzahl++
                val reset = ((beginn + 60_000L) / 1000).toString()
                val kopf = MockResponse().addHeader("Date", datum()).addHeader("x-ratelimit-reset", reset).addHeader("x-ratelimit-remaining", maxOf(0, 10 - anzahl).toString())
                return if (anzahl > 10) { abgelehnt++; kopf.setResponseCode(403).setBody("{}") } else kopf.setBody("{\"items\":[]}")
            }
        }
        repeat(30) { assertEquals("{\"items\":[]}", suche()); zeit += 2_400L }
        assertEquals("die Grenze wird abgewartet, nicht ausprobiert", 0, abgelehnt)
        assertEquals(2, pausen.size)
        assertTrue(pausen.toString(), pausen.all { it in 1_000L..61_000L })
    }

    @Test fun erreichteGrenzeWirdAbgewartetUndWiederholt() {
        server.enqueue(grenze(26))
        server.enqueue(MockResponse().setBody("{}"))
        assertEquals("{}", suche())
        assertEquals(listOf(27_000L), pausen)
        assertEquals(2, server.requestCount)
    }

    @Test fun zweiteGrenzeMitRetryAfterWirdAbgewartet() {
        server.enqueue(MockResponse().setResponseCode(429).addHeader("retry-after", "30").setBody(""))
        server.enqueue(MockResponse().setBody("{}"))
        assertEquals("{}", suche())
        assertEquals(listOf(30_000L), pausen)
    }

    @Test fun langeSperreBleibtFehlerMitWartezeitUndFragtNichtWeiter() {
        server.enqueue(grenze(40 * 60))
        assertEquals("Die Abfragegrenze von GitHub ist erreicht. Wieder möglich in etwa 41 Minuten.", fehler { suche() }.message)
        assertTrue(fehler { suche() }.message!!.startsWith("Die Abfragegrenze von GitHub ist erreicht"))
        assertEquals("während der Sperre keine weitere Anfrage", 1, server.requestCount)
        assertTrue(pausen.isEmpty())
    }

    @Test fun sperreDerSucheBetrifftWederDateienNochEinenNeuenSchluessel() {
        server.enqueue(grenze(40 * 60))
        fehler { suche() }
        server.enqueue(MockResponse().setBody("[]"))
        assertEquals("[]", GithubAbfrage.abfragen(client, "/repos/a/b/contents", klassisch, basis = basis, takt = takt))
        server.enqueue(MockResponse().setBody("{}"))
        assertEquals("{}", suche(fein))
    }

    @Test fun wartetInsgesamtHoechstensGutEineMinute() {
        repeat(3) { server.enqueue(grenze(40)) }
        assertTrue(fehler { suche() }.message!!.startsWith("Die Abfragegrenze von GitHub ist erreicht"))
        assertTrue(pausen.sum() <= 62_000L)
    }

    /** Ohne Schlüssel zählt GitHub je IP: Nach einem Netzwechsel ist wieder Platz, also immer fragen. */
    @Test fun ohneSchluesselKeineEigeneSperre() {
        server.enqueue(grenze(50 * 60))
        assertTrue(fehler { abfrage("") }.message!!.contains("ohne Schlüssel 60 Abfragen"))
        server.enqueue(MockResponse().setBody("[]"))
        assertEquals("[]", abfrage(""))
        assertTrue(pausen.isEmpty())
    }

    @Test fun ohneTaktWirdNieGewartet() {
        server.enqueue(grenze(20))
        assertEquals(403, fehler { GithubAbfrage.abfragen(client, "/x", klassisch, basis = basis, takt = null) }.code)
        assertEquals(1, server.requestCount)
    }

    /** Das Plugin hat vier Plätze für repo_lesen: Drei Suchen dürfen warten, der vierte Platz bleibt für Dateien frei. */
    @Test fun hoechstensDreiWartenGleichzeitig() {
        val frei = java.util.concurrent.CountDownLatch(1)
        val warten = java.util.concurrent.CountDownLatch(3)
        val t = GithubTakt(uhr = { zeit }, warten = { warten.countDown(); frei.await(); zeit = 1_000_000_100_000L })
        t.merke("s", 30_000L)
        fun lauf() = t.ausfuehren("s", { GithubAbfrage.GithubFehler(429, "gesperrt", it) }, {}) { "ok" }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
        try {
            val drei = List(3) { pool.submit<String> { lauf() } }
            assertTrue(warten.await(5, TimeUnit.SECONDS))
            assertEquals("gesperrt", fehler { lauf() }.message)
            frei.countDown()
            drei.forEach { assertEquals("ok", it.get(5, TimeUnit.SECONDS)) }
        } finally { frei.countDown(); pool.shutdownNow() }
    }

    private fun fehler(block: () -> Unit): GithubAbfrage.GithubFehler =
        try { block(); fail("GithubFehler erwartet"); throw IllegalStateException() } catch (f: GithubAbfrage.GithubFehler) { f }
}
