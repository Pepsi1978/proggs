package de.frank.jarvis.faehigkeit

import de.frank.jarvis.gedaechtnis.Cortex
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vorfall vom 24.12.2026: Ein nicht vorhandener Titel stand als Fehler in der Aktivität, die Meldung endete mit zwei Punkten. */
class CortexNichtGefundenTest {
    private val meldung = "Es gibt keinen Eintrag mit dem Titel „X“. Erst suchen und den Titel genau übernehmen."

    @Test fun lesenOhneEintragIstEineAuskunft() = runBlocking {
        val r = versuche("Der Eintrag ist nicht lesbar", nurLesen = true) { throw Cortex.ausnahme(404, meldung) }
        assertFalse(r.fehler)
        assertTrue(r.keineAenderung)
        assertEquals(null, r.ursache)
        assertEquals("Nicht gefunden: $meldung", r.text)
    }

    @Test fun vorhandenerEintragBleibtUnveraendert() = runBlocking {
        val r = versuche("Der Eintrag ist nicht lesbar", nurLesen = true) { Ergebnis("Text") }
        assertEquals(Ergebnis("Text"), r)
    }

    @Test fun aendernOhneEintragBleibtEinFehler() = runBlocking {
        val r = versuche("Nicht geändert") { throw Cortex.ausnahme(404, meldung) }
        assertTrue(r.fehler)
        assertEquals("Nicht geändert: $meldung", r.text)
    }

    @Test fun echteFehlerBleibenFehler() = runBlocking {
        for (e in listOf(Cortex.ausnahme(404, ""), Cortex.ausnahme(404, "Not Found"), Cortex.ausnahme(403, "Kein Zugriff"), Cortex.ausnahme(502, "Cortex ist nicht erreichbar"), Cortex.AusgangOffen(), IOException("Netz weg")))
            assertTrue("$e", versuche("Der Eintrag ist nicht lesbar", nurLesen = true) { throw e }.fehler)
        assertTrue(Cortex.ausnahme(404, "") is Cortex.Abgelehnt)
        assertEquals("Der Server kennt diesen Weg noch nicht oder lehnt das Gerät ab", Cortex.ausnahme(404, "Not Found").message)
        assertFalse(Cortex.ausnahme(502, "x") is Cortex.Abgelehnt)
    }

    @Test fun genauEinSatzzeichenAmEnde() {
        assertEquals("Vorn: Grund.", mitGrund("Vorn", "Grund"))
        assertEquals("Vorn: Grund.", mitGrund("Vorn", "Grund. "))
        assertEquals("Vorn: Wirklich?", mitGrund("Vorn", "Wirklich?"))
    }
}
