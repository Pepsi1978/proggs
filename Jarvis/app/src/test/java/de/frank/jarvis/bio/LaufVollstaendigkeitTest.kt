package de.frank.jarvis.bio

import de.frank.jarvis.bio.data.local.entities.AmazfitWorkoutEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Die drei Fälle aus Franks Auftrag vom 19.12.2026: nur Fremddaten, nachträgliche Vervollständigung, regulärer Lauf. */
class LaufVollstaendigkeitTest {
    private val jetzt = 1_797_700_000_000L
    private val start = jetzt - 26 * 3_600_000L

    private fun lauf(
        source: String,
        avgHr: Int? = 146,
        maxHr: Int? = 179,
        serie: String? = "[[0,120],[60,146]]",
        startMs: Long = start,
        trackId: String = "hc_$startMs",
    ) = AmazfitWorkoutEntity(
        trackId = trackId, dateKey = "2026-12-18", startMs = startMs, endMs = startMs + 3_660_000L, durationSeconds = 3660L,
        sportName = "Traillauf", distanceMeters = 7850.0, avgPaceSecPerKm = 464.0, calories = 704.0,
        avgHeartRate = avgHr, maxHeartRate = maxHr, heartRateSeriesJson = serie, source = source, createdAt = startMs,
    )

    private val frueherPolar = lauf("health_connect:fi.polar.polarflow", startMs = start - 15 * 86_400_000L)

    @Test
    fun nurZeppTeildatenOhnePolarIstFehler() {
        val zepp = lauf("health_connect:com.huami.watch.hmwatchmanager", avgHr = null, maxHr = null, serie = null)
        val l = LaufVollstaendigkeit.pruefe(listOf(zepp, frueherPolar), jetzt, internet = true)
        assertEquals(1, l.size)
        assertTrue(l[0].polarFehlt)
        assertEquals(LaufVollstaendigkeit.Zustand.FEHLER, l[0].zustand)
        assertTrue("Durchschnittspuls" in l[0].fehlt)
        assertNotNull(l[0].vo2Grund)
        assertTrue(LaufVollstaendigkeit.meldung(l[0], emptyList()).contains("Zepp"))
    }

    @Test
    fun zeppMitAllenWertenAberOhnePolarIstTrotzdemUnvollstaendig() {
        val zepp = lauf("health_connect:com.huami.watch.hmwatchmanager")
        val l = LaufVollstaendigkeit.pruefe(listOf(zepp, frueherPolar), jetzt, internet = true)
        assertTrue(l.single().polarFehlt)
    }

    @Test
    fun kurzNachDemLaufUndOhneNetzKeinFehler() {
        val frisch = lauf("health_connect:com.huami.watch.hmwatchmanager", avgHr = null, startMs = jetzt - 3_660_000L - 3_600_000L)
        assertEquals(LaufVollstaendigkeit.Zustand.WARTET, LaufVollstaendigkeit.pruefe(frisch, true, jetzt, true)?.zustand)
        val alt = lauf("health_connect:com.huami.watch.hmwatchmanager", avgHr = null)
        assertEquals(LaufVollstaendigkeit.Zustand.NETZ, LaufVollstaendigkeit.pruefe(alt, true, jetzt, false)?.zustand)
    }

    @Test
    fun nachPolarVervollstaendigungVerschwindetDieLuecke() {
        // Derselbe Lauf (gleiche trackId) nach dem Polar-Abgleich: Quelle Polar, Puls vorhanden.
        val vervollstaendigt = lauf("health_connect:fi.polar.polarflow")
        assertNull(LaufVollstaendigkeit.pruefe(vervollstaendigt, true, jetzt, true))
    }

    @Test
    fun regulaererPolarLaufOhneFehlalarm() {
        val l = LaufVollstaendigkeit.pruefe(listOf(lauf("health_connect:fi.polar.polarflow"), frueherPolar), jetzt, internet = true)
        assertTrue(l.isEmpty())
    }

    @Test
    fun fremdzeileNebenPolarLaufIstKeineLuecke() {
        val polar = lauf("health_connect:fi.polar.polarflow")
        val whoop = lauf("health_connect:com.whoop.android", avgHr = null, startMs = start + 7 * 60_000L)
        assertTrue(LaufVollstaendigkeit.pruefe(listOf(polar, whoop), jetzt, internet = true).isEmpty())
    }

    @Test
    fun eislaufenIstKeinLauf() {
        assertTrue(!LaufVollstaendigkeit.istLauf("Eislaufen") && !LaufVollstaendigkeit.istLauf("Skilanglauf"))
        assertTrue(LaufVollstaendigkeit.istLauf("Traillauf") && LaufVollstaendigkeit.istLauf("Laufen"))
    }

    @Test
    fun nachfristBeginntErstMitWiederkehrDesInternets() {
        val alt = lauf("health_connect:com.huami.watch.hmwatchmanager", avgHr = null)
        val l = LaufVollstaendigkeit.pruefe(alt, true, jetzt, internet = true, nachfristAbMs = jetzt - 60_000L)
        assertEquals(LaufVollstaendigkeit.Zustand.WARTET, l?.zustand)
    }

    @Test
    fun nurPassendeRechteSindGesicherteUrsache() {
        val l = LaufVollstaendigkeit.pruefe(lauf("health_connect:com.huami.watch.hmwatchmanager"), true, jetzt, true)!!
        assertTrue(LaufVollstaendigkeit.relevanteRechte(l, listOf("Tempo", "Puls")).isEmpty())
    }

    @Test
    fun ohnePolarGeschichteNurPflichtwerteZaehlen() {
        val zepp = lauf("health_connect:com.huami.watch.hmwatchmanager")
        assertTrue(LaufVollstaendigkeit.pruefe(listOf(zepp), jetzt, internet = true).isEmpty())
    }
}
