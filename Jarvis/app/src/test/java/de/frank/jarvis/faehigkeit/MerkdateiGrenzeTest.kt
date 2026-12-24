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

    @Test fun verlaufHaeltDieGanzeAlteFassungFest() {
        val alt = Regel(7, "Nie nachts anrufen", "01.12.2026", "Gespräch", geltung = "nur Papa", bis = "31.12.2026", anlass = "Telefonat")
        val j = Merkdatei.verlaufsEintrag("regeln.json", alt, alt.copy(text = "Nie nach 22 Uhr anrufen"), "jarvis_merken", 5L)
        assertEquals("regeln", j.getString("datei"))
        assertEquals("Nie nachts anrufen", j.getString("alt"))
        assertEquals("jarvis_merken", j.getString("quelle"))
        assertEquals(listOf("01.12.2026", "Gespräch", "nur Papa", "31.12.2026", "Telefonat"), listOf("stand", "quelle", "geltung", "bis", "anlass").map { j.getString("alt_$it") })
        val (zeit, text) = Merkdatei.verlaufsTreffer(j.toString())!!
        assertEquals(5L, zeit)
        assertEquals("regeln [7] früher: „Nie nachts anrufen“ (galt nur: nur Papa; bis: 31.12.2026) → danach: „Nie nach 22 Uhr anrufen“", text)
        assertEquals(null, Merkdatei.verlaufsTreffer("kaputt"))
        // Zeilen der Lernläufe ohne die neuen Felder bleiben lesbar.
        assertEquals("ziele [3] früher: „Alt“ → entfernt oder zusammengelegt", Merkdatei.verlaufsTreffer("""{"zeit":1,"datei":"ziele","id":3,"alt":"Alt","neu":"","quelle":"Lernlauf"}""")?.second)
    }

    @Test fun auchNurGeaenderteGeltungZaehltAlsAenderung() {
        val alt = Regel(7, "Nie nachts anrufen", "01.12.2026", geltung = "nur Papa")
        assertTrue(Merkdatei.inhaltGeaendert(alt, alt.copy(geltung = "")))
        assertFalse(Merkdatei.inhaltGeaendert(alt, alt.copy(stand = "24.12.2026")))
    }

    @Test fun symbioseBleibtUnveraendert() = assertEquals(30, Symbiose.hoechstens)
}
