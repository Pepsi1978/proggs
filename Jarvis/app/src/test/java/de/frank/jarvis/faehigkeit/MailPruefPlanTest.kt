package de.frank.jarvis.faehigkeit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Erhalt des E-Mail-Bestands und automatische Wiederaufnahme der Prüfung nach einer Netzunterbrechung (Auftrag 2VT5A). */
class MailPruefPlanTest {
    private val min = 60_000L
    private val t0 = 1_800_000_000_000L

    private fun eintrag(id: Long) = WichtigeMails.Eintrag(id, id, "Bank <bank@example.de>", "Rechnung $id", t0 - id * min, "Rechnung prüfen", false, wichtig = true)

    @Test fun abgebrochenerAbrufBewahrtBestandUndZeitstempel() {
        val alt = WichtigeMails.Stand(eintraege = listOf(eintrag(1), eintrag(2)), geprueft = t0 - 60 * min, posteingang = listOf(eintrag(1), eintrag(2), eintrag(3)), laeuft = true, ausgeblendet = setOf(2L))
        val neu = MailPruefPlan.nachLauf(alt, posteingang = null, fehler = "Kein nutzbares Internet", manuell = true, ausgeblendetVorher = setOf(2L), jetzt = t0)
        assertEquals(alt.posteingang, neu.posteingang)
        assertEquals(t0 - 60 * min, neu.geprueft)
        assertEquals(setOf(2L), neu.ausgeblendet)
        assertFalse(neu.laeuft)
        // Weder gelungen noch leer: der Bestand gilt nicht als bestätigt, der Grund steht dabei.
        assertFalse(neu.bestaetigt)
        assertEquals("Kein nutzbares Internet", neu.fehler)
    }

    @Test fun gelungenerLaufNachWiederverbindungBestaetigt() {
        val alt = WichtigeMails.Stand(geprueft = t0 - 60 * min, fehler = "Kein nutzbares Internet", posteingang = listOf(eintrag(1)))
        val neu = MailPruefPlan.nachLauf(alt, posteingang = listOf(eintrag(1), eintrag(4)), fehler = null, manuell = false, ausgeblendetVorher = emptySet(), jetzt = t0)
        assertEquals(t0, neu.geprueft)
        assertTrue(neu.bestaetigt)
        assertEquals(2, neu.posteingang.size)
    }

    @Test fun netzbedingteFehlschlaegeMachenMailsNieUnwichtig() {
        var u: JSONObject? = null
        repeat(10) { MailPruefPlan.nachFehlversuch(u, geantwortet = false)?.let { u = it } }
        assertNull(u)
    }

    @Test fun echteFehlversucheDesModellsZaehlenWeiterhin() {
        var u: JSONObject? = null
        repeat(2) { u = MailPruefPlan.nachFehlversuch(u, geantwortet = true) }
        assertEquals(2, u!!.optInt("v"))
        assertFalse(u!!.has("w"))
        // Ein Netzabbruch dazwischen ändert den Zähler nicht.
        assertNull(MailPruefPlan.nachFehlversuch(u, geantwortet = false))
        u = MailPruefPlan.nachFehlversuch(u, geantwortet = true)
        assertTrue(u!!.has("w"))
        assertFalse(u!!.optBoolean("w"))
    }

    @Test fun wiederaufnahmeSobaldDasInternetZurueckIst() {
        val versuch = t0
        // Netz noch nicht zurück: nicht vor dem Fehlerabstand.
        assertFalse(MailPruefPlan.faellig(versuch + 10 * min, 0L, versuch, fehler = true, netzFehler = true, wiederDaSeit = versuch - min))
        // Internet wieder da: nach kurzer Mindestpause nachholen, nicht erst nach 30 Minuten.
        assertFalse(MailPruefPlan.faellig(versuch + 1 * min, 0L, versuch, fehler = true, netzFehler = true, wiederDaSeit = versuch + 30_000L))
        assertTrue(MailPruefPlan.faellig(versuch + 3 * min, 0L, versuch, fehler = true, netzFehler = true, wiederDaSeit = versuch + 2 * min))
        // Nach dem Nachholen (neuer Versuch nach der Wiederkehr) keine Doppelaktion.
        val nachgeholt = versuch + 3 * min
        assertFalse(MailPruefPlan.faellig(nachgeholt + 3 * min, 0L, nachgeholt, fehler = true, netzFehler = true, wiederDaSeit = versuch + 2 * min))
        // Spätestens nach dem Fehlerabstand ein neuer Versuch, auch ohne erkannten Netzwechsel (keine Endlosschleife, kein Dauerwarten).
        assertTrue(MailPruefPlan.faellig(nachgeholt + 30 * min, 0L, nachgeholt, fehler = true, netzFehler = true, wiederDaSeit = 0L))
    }

    @Test fun normalerRhythmusUnveraendert() {
        assertFalse(MailPruefPlan.faellig(t0 + 2 * 60 * min, t0, t0, fehler = false, netzFehler = false, wiederDaSeit = t0 + min))
        assertTrue(MailPruefPlan.faellig(t0 + 3 * 60 * min, t0, t0, fehler = false, netzFehler = false, wiederDaSeit = 0L))
        // Echter Fehler (etwa Anmeldung): weiter nach 30 Minuten, nicht bei jedem Netzwechsel.
        assertFalse(MailPruefPlan.faellig(t0 + 5 * min, 0L, t0, fehler = true, netzFehler = false, wiederDaSeit = t0 + 2 * min))
        assertTrue(MailPruefPlan.faellig(t0 + 30 * min, 0L, t0, fehler = true, netzFehler = false, wiederDaSeit = 0L))
    }
}
