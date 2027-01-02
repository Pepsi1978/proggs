package de.frank.jarvis.bio.data.repository

import de.frank.jarvis.bio.BioModul
import de.frank.jarvis.bio.domain.usecase.ForegroundSyncManager
import de.frank.jarvis.bio.domain.usecase.WhoopAbrufPlan
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Whoop antwortete am 26.12.2026 auf einen Abruf nicht; der Abgleich lief deshalb in sein Zeitlimit von 75 Sekunden. */
class NetzWiederholungTest {
    private val pausen = mutableListOf<Long>()

    @Test fun haengenderAbrufGelingtImZweitenVersuch() = runBlocking {
        val server = MockWebServer().also { it.start() }
        try {
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            server.enqueue(MockResponse().setBody("ok"))
            val client = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()
            val gemeldet = mutableListOf<IOException>()
            val text = NetzWiederholung.lesen({ pausen += it }, { gemeldet += it }) {
                client.newCall(Request.Builder().url(server.url("/")).build()).execute().use { it.body!!.string() }
            }
            assertEquals("ok", text)
            assertEquals(1, gemeldet.size)
            assertEquals(listOf(NetzWiederholung.PAUSE_MS), pausen)
        } finally { server.shutdown() }
    }

    @Test fun genauEinZweiterVersuchUndNurBeiVerbindungsfehlern() = runBlocking {
        var versuche = 0
        try { NetzWiederholung.lesen({}, {}) { versuche++; throw SocketTimeoutException("timeout") }; fail() } catch (_: SocketTimeoutException) {}
        assertEquals(2, versuche)
        versuche = 0
        try { NetzWiederholung.lesen({}, {}) { versuche++; throw IllegalStateException("x") }; fail() } catch (_: IllegalStateException) {}
        assertEquals(1, versuche)
    }

    @Test fun beideVersuchePassenInsZeitlimitDerQuelle() =
        assertTrue(2 * BioModul.WHOOP_ABRUF_S * 1000 + NetzWiederholung.PAUSE_MS < ForegroundSyncManager.QUELLEN_ZEITLIMIT_MS)

    /** Der Knopf um 14:55:10 und 15:01:00 Uhr fragte Whoop nach dem Fehlschlag von 14:52:46 Uhr nicht noch einmal. */
    @Test fun knopfFragtNachEinemFehlschlagGleichWieder() {
        val versuch = 1_798_293_166_000L
        fun fragt(stand: WhoopAbrufPlan.Stand, nachMs: Long) =
            WhoopAbrufPlan.entscheide(stand, WhoopAbrufPlan.Anlass.AUSDRUECKLICH, versuch + nachMs, "2026-12-26").abrufen
        val begonnen = WhoopAbrufPlan.nachVersuch(WhoopAbrufPlan.Stand(letzterErfolgMs = versuch - 6 * 3_600_000L), versuch)
        val gescheitert = WhoopAbrufPlan.nachFehler(begonnen)
        assertTrue(fragt(gescheitert, 144_000L))
        assertFalse("nicht im Sekundentakt", fragt(gescheitert, 30_000L))
        assertFalse("nach einem Erfolg bleibt der Abstand", fragt(begonnen, 144_000L))
        assertFalse("Abruflimit gilt weiter", fragt(WhoopAbrufPlan.nachFehler(begonnen, versuch + 900_000L), 144_000L))
    }
}
