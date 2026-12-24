package de.frank.jarvis.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtokollTest {
    private fun e(zeit: Long, ok: Boolean, werkzeug: String = "Wetter", text: String = "Text") = Eintrag(zeit, Quelle.JARVIS, werkzeug, text, ok)

    @Test fun alteFehlerWerdenNichtVerdraengt() {
        val liste = Protokoll.begrenzt((500L downTo 1L).map { e(it, ok = it > 5) })
        assertEquals(5, liste.count { !it.ok })
        assertEquals(200, liste.count { it.ok })
        assertEquals(500L, liste.first().zeit)
    }

    @Test fun derselbeFehlerStehtNurEinmal() {
        val liste = listOf(e(10_000, false, "Tagesauswertung", "Fehlgeschlagen: Anbieter antwortet nicht"))
        assertTrue(Protokoll.verzeichnet(liste, "Jarvis: Tagesauswertung", "IOException: x", 10_100))
        assertTrue(Protokoll.verzeichnet(liste, "Tagesauswertung fehlgeschlagen", "IOException: Anbieter antwortet nicht | 09:00", 9_900))
        assertFalse(Protokoll.verzeichnet(liste, "Sprachausgabe", "IOException: Schlüssel ungültig", 10_000))
        assertFalse(Protokoll.verzeichnet(liste, "Jarvis: Tagesauswertung", "IOException: x", 60_000))
    }
}
