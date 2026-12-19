package de.frank.jarvis.bio.data.repository

import kotlinx.coroutines.runBlocking
import okhttp3.Headers.Companion.headersOf
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

/** Fehler „Jarvis-Fehler: Biomarker Biomarker & Analyse“ vom 18.12.2026 21:00:02: Open-Meteo antwortete zur vollen Stunde mit 503. */
class OpenMeteoWiederholungTest {

    private fun http(code: Int, retryAfter: String? = null): HttpException {
        val roh = okhttp3.Response.Builder()
            .request(Request.Builder().url("https://api.open-meteo.com/v1/forecast").build())
            .protocol(Protocol.HTTP_1_1).code(code).message("x")
            .headers(if (retryAfter != null) headersOf("Retry-After", retryAfter) else headersOf())
            .build()
        return HttpException(Response.error<Any>("".toResponseBody(), roh))
    }

    @Test
    fun `503 zur vollen Stunde, danach gelingt der zweite Versuch`() = runBlocking {
        val pausen = mutableListOf<Long>()
        val vermerke = mutableListOf<String>()
        var aufrufe = 0
        val ergebnis = OpenMeteoWiederholung.abrufen({ pausen += it }, { vermerke += it }) {
            aufrufe++
            if (aufrufe == 1) throw http(503) else "ok"
        }
        assertEquals("ok", ergebnis)
        assertEquals(2, aufrufe)
        assertEquals(listOf(8_000L), pausen)
        assertEquals(1, vermerke.size)
    }

    @Test
    fun `dauerhaft 503 wirft nach drei Versuchen den letzten Fehler`() = runBlocking {
        val pausen = mutableListOf<Long>()
        var aufrufe = 0
        val letzter = http(503)
        try {
            OpenMeteoWiederholung.abrufen<String>({ pausen += it }, {}) {
                aufrufe++
                throw if (aufrufe == 3) letzter else http(503)
            }
            fail("Fehler erwartet")
        } catch (e: HttpException) {
            assertSame(letzter, e)
        }
        assertEquals(3, aufrufe)
        assertEquals(listOf(8_000L, 17_000L), pausen)
        assertEquals(503, OpenMeteoWiederholung.voruebergehenderCode(letzter))
    }

    @Test
    fun `400 wird nicht wiederholt und gilt nicht als voruebergehend`() = runBlocking {
        var aufrufe = 0
        val fehler = http(400)
        try {
            OpenMeteoWiederholung.abrufen<String>({ fail("keine Pause erwartet") }, {}) { aufrufe++; throw fehler }
            fail("Fehler erwartet")
        } catch (e: HttpException) {
            assertSame(fehler, e)
        }
        assertEquals(1, aufrufe)
        assertNull(OpenMeteoWiederholung.voruebergehenderCode(fehler))
    }

    @Test
    fun `Transportfehler geht ohne Wiederholung durch`() = runBlocking {
        var aufrufe = 0
        try {
            OpenMeteoWiederholung.abrufen<String>({ fail("keine Pause erwartet") }, {}) { aufrufe++; throw java.net.SocketTimeoutException("timeout") }
            fail("Fehler erwartet")
        } catch (e: java.net.SocketTimeoutException) {
            // erwartet: Netzunterbrechung bleibt Sache der Netz-Einordnung
        }
        assertEquals(1, aufrufe)
    }

    @Test
    fun `Retry-After wird beachtet und gedeckelt`() {
        assertEquals(5_000L, OpenMeteoWiederholung.pauseMs(http(429, "5"), 0))
        assertEquals(15_000L, OpenMeteoWiederholung.pauseMs(http(503, "3600"), 0))
        assertEquals(17_000L, OpenMeteoWiederholung.pauseMs(http(503), 1))
    }

    @Test
    fun `Pausen bleiben auch mit Retry-After im Budget des 75-s-Abgleichs`() = runBlocking {
        val pausen = mutableListOf<Long>()
        var aufrufe = 0
        try {
            OpenMeteoWiederholung.abrufen<String>({ pausen += it }, {}) { aufrufe++; throw http(429, "3600") }
            fail("Fehler erwartet")
        } catch (e: HttpException) {
            assertEquals(429, e.code())
        }
        // 15 s + 15 s läge über 25 s: nach der ersten Pause ist Schluss.
        assertEquals(listOf(15_000L), pausen)
        assertEquals(2, aufrufe)
    }

    @Test
    fun `ohne Wiederholung genau ein Abruf`() = runBlocking {
        var aufrufe = 0
        try {
            OpenMeteoWiederholung.abrufen<String>({ fail("keine Pause erwartet") }, {}, wiederholen = false) { aufrufe++; throw http(503) }
            fail("Fehler erwartet")
        } catch (e: HttpException) {
            assertEquals(503, e.code())
        }
        assertEquals(1, aufrufe)
    }
}
