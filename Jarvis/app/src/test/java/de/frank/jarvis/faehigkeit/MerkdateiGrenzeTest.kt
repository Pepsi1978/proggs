package de.frank.jarvis.faehigkeit

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vorfall vom 24.12.2026: Bei genau 40 Regeln lehnte jarvis_merken jede neue Regel ab („Diese Datei ist voll“). */
class MerkdateiGrenzeTest {
    private val heute = LocalDate.of(2026, 12, 24)
    private fun eintraege(anzahl: Int, bis: String = "") = (1..anzahl).map { Regel(it, "Regel Nummer $it", "24.12.2026", bis = bis) }

    @Test fun vierzigRegelnSindNichtVoll() {
        assertFalse(Regeln.istVoll(eintraege(40), heute))
        assertFalse(Regeln.istVoll(eintraege(41), heute))
    }

    @Test fun alleArtenHabenLuftAberEineSicherung() {
        Merkart.entries.forEach { art ->
            assertTrue(art.kennung, art.datei.hoechstens >= 150)
            assertFalse(art.kennung, art.datei.istVoll(eintraege(art.datei.hoechstens - 1), heute))
            assertTrue(art.kennung, art.datei.istVoll(eintraege(art.datei.hoechstens), heute))
        }
    }

    @Test fun abgelaufeneBlockierenNichts() {
        val grenze = Regeln.hoechstens
        assertFalse(Regeln.istVoll(eintraege(grenze, bis = "23.12.2026"), heute))
        // Der letzte Gültigkeitstag selbst zählt noch.
        assertTrue(Regeln.istVoll(eintraege(grenze, bis = "24.12.2026"), heute))
    }

    @Test fun symbioseBleibtUnveraendert() = assertEquals(30, Symbiose.hoechstens)
}
