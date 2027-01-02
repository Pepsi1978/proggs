package de.frank.jarvis.ui

import de.frank.jarvis.data.Sitzung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LeistenReiterTest {

    /** Alle Testgespräche sind jünger: Archiviert wird hier nichts. */
    private val JETZT = 1_000L

    private fun s(id: String, projekt: String = "", programmierung: Boolean = false) = Sitzung(id, id, 1L, 2L, 3, projekt, programmierung)

    @Test fun programmiergespraecheNurUnterProgrammierung() {
        val alle = listOf(s("chat"), s("code", programmierung = true), s("projektchat", "p1"), s("projektcode", "p1", true), s("verwaist", "weg"))
        val l = aufteilen(alle, setOf("p1"), JETZT)
        assertEquals(setOf("chat", "verwaist"), l.gespraeche.map { it.id }.toSet())
        assertEquals(setOf("code", "projektcode"), l.programmierung.map { it.id }.toSet())
        // Keine Duplikate zwischen „Gespräche“ und „Programmierung“.
        assertTrue(l.gespraeche.intersect(l.programmierung.toSet()).isEmpty())
    }

    @Test fun beendeteNachLetzterArbeit() {
        // Zuerst gestartet, aber zuletzt bearbeitet: steht unten (erster Eintrag), direkt vor den laufenden.
        val alt = Sitzung("alt", "alt", 100L, 9_000L, 5, programmierung = true, auftragStart = 110L)
        val mitte = Sitzung("mitte", "mitte", 200L, 300L, 5, programmierung = true)
        val neu = Sitzung("neu", "neu", 250L, 400L, 5, programmierung = true, auftragStart = 500L)
        val l = aufteilen(listOf(alt, mitte, neu), emptySet(), JETZT)
        assertEquals(listOf("alt", "neu", "mitte"), l.programmierung.map { it.id })
    }

    @Test fun laufendeUntenInStartreihenfolge() {
        fun code(id: String, start: Long, zuletzt: Long) = Sitzung(id, id, start, zuletzt, 5, programmierung = true, auftragStart = start)
        val alle = listOf(code("fertigSpaet", 100L, 900L), code("laeuftSpaet", 500L, 510L), code("fertigFrueh", 400L, 450L), code("laeuftFrueh", 200L, 800L))
        val laufend = laufendeArbeiten(setOf("laeuftSpaet", "laeuftFrueh"), emptyMap(), emptyMap())
        val l = aufteilen(alle, emptySet(), JETZT, laufend = laufend)
        // Erster Eintrag = ganz unten.
        assertEquals(listOf("laeuftSpaet", "laeuftFrueh", "fertigSpaet", "fertigFrueh"), l.programmierung.map { it.id })
        assertEquals(listOf("laeuftSpaet", "laeuftFrueh"), gruppiert(l.programmierung, laufend.keys).first().second.map { it.id })
    }

    @Test fun laufendeAntwortUndAgentUnten() {
        val alle = listOf(Sitzung("ruht", "r", 1L, 900L, 3), Sitzung("agent", "a", 2L, 100L, 3), Sitzung("antwort", "b", 3L, 200L, 3))
        val l = aufteilen(alle, emptySet(), JETZT, laufend = laufendeArbeiten(emptySet(), mapOf("antwort" to 300L), mapOf("agent" to 400L)))
        assertEquals(listOf("agent", "antwort", "ruht"), l.gespraeche.map { it.id })
    }

    @Test fun archivierteFehlenFavoritenUndOffenesBleiben() {
        val tag = 24L * 60 * 60 * 1000
        val jetzt = 100L * tag
        val altChat = Sitzung("altChat", "a", 1L, jetzt - 31 * tag, 3)
        val jungChat = Sitzung("jungChat", "j", 1L, jetzt - 29 * tag, 3)
        val altCode = Sitzung("altCode", "c", 1L, jetzt - 11 * tag, 3, programmierung = true)
        val stern = Sitzung("stern", "s", 1L, jetzt - 90 * tag, 3, programmierung = true, favorit = true)
        val offen = Sitzung("offen", "o", 1L, jetzt - 90 * tag, 3)
        val l = aufteilen(listOf(altChat, jungChat, altCode, stern, offen), emptySet(), jetzt, offen = "offen")
        assertEquals(listOf("jungChat", "offen"), l.gespraeche.map { it.id })
        assertEquals(listOf("stern"), l.programmierung.map { it.id })
    }

    @Test fun reiterDesOffenenGespraechs() {
        assertEquals(LeistenReiter.PROGRAMMIERUNG, reiterFuer(programmierung = true, projekt = ""))
        assertEquals(LeistenReiter.PROGRAMMIERUNG, reiterFuer(programmierung = true, projekt = "p1"))
        assertEquals(LeistenReiter.PROJEKTE, reiterFuer(programmierung = false, projekt = "p1"))
        assertEquals(LeistenReiter.GESPRAECHE, reiterFuer(programmierung = false, projekt = ""))
    }
}
