package de.frank.jarvis.faehigkeit

import de.frank.jarvis.ablage.Erinnerung
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vorfall vom 25.12.2026: „Mehrere passen, bitte genauer: Mülltonne rausstellen; Mülltonne rausstellen; Mülltonne rausstellen“ beim bloßen Lesen. */
class ErinnerungSucheTest {
    private val jetzt = LocalDateTime.of(2026, 12, 25, 8, 13).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun e(id: String, datum: String?, uhrzeit: String? = null, zeile: String = "Mülltonne rausstellen", kurz: String = zeile, erledigt: Long = 0L) =
        Erinnerung(id = id, allgemein = datum == null, zeile = zeile, kurz = kurz, text = kurz, datum = datum, uhrzeit = uhrzeit, form = Erinnerung.FORM_WECKER, erledigt = erledigt)

    private val muell = listOf(e("a1", "2026-11-25", "16:50"), e("a2", "2026-12-09", "16:50"), e("a3", "2026-12-22", "17:40"))
    private val dazn = e("d1", "2027-08-28", zeile = "DAZN-Vertrag prüfen")

    @Test fun gleichnamigeSindMitDatumUndIdUnterscheidbar() {
        val t = ErinnerungSuche.treffer(muell + dazn, " mülltonne ", jetzt)
        assertEquals(listOf("a3", "a2", "a1"), t.map { it.id })
        for (text in listOf(ErinnerungSuche.auswahl("Mülltonne", t), ErinnerungSuche.rueckfrage("Mülltonne", t))) {
            val zeilen = text.lines().filter { it.startsWith("- ") }
            assertEquals(3, zeilen.distinct().size)
            assertTrue(text, zeilen[0].contains("22. Dezember 2026 · 17:40 Uhr: Mülltonne rausstellen [id a3] (Wecker)"))
            assertFalse(text, text.contains("DAZN"))
        }
        assertTrue(ErinnerungSuche.auswahl("Mülltonne", t).startsWith("3 Erinnerungen passen zu „Mülltonne“:"))
        assertTrue(ErinnerungSuche.rueckfrage("Mülltonne", t).startsWith("Nichts geändert:"))
    }

    @Test fun eindeutigerTrefferBleibtEiner() = assertEquals(listOf(dazn), ErinnerungSuche.treffer(muell + dazn, "dazn", jetzt))

    @Test fun ohneTrefferUndLeereSuche() {
        assertTrue(ErinnerungSuche.treffer(muell, "Restabfall", jetzt).isEmpty())
        assertTrue(ErinnerungSuche.treffer(muell, "  ", jetzt).isEmpty())
        assertEquals("Keine Erinnerung passt zu „Restabfall“.", ErinnerungSuche.keine("Restabfall "))
    }

    @Test fun naechsteZuerstDannOhneTerminDannVergangeneUndErledigte() {
        val alle = muell + e("o", null) + e("n2", "2027-01-20", "16:50") + e("n1", "2027-01-06", "16:50") + e("x", "2027-02-03", "16:50", erledigt = 1L)
        assertEquals(listOf("n1", "n2", "o", "x", "a3", "a2", "a1"), ErinnerungSuche.treffer(alle, "mülltonne", jetzt).map { it.id })
    }

    @Test fun gleichesDatumNenntDieKurzfassung() {
        val t = listOf(e("k1", null, kurz = "Hausmüll am Tor"), e("k2", null, kurz = "Papier an die Straße"))
        val text = ErinnerungSuche.auswahl("mülltonne", t)
        assertTrue(text, text.contains("[id k1] (Wecker) — Hausmüll am Tor") && text.contains("[id k2] (Wecker) — Papier an die Straße"))
    }

    @Test fun vieleTrefferSindBegrenzt() {
        val text = ErinnerungSuche.auswahl("mülltonne", (1..45).map { e("i$it", "2027-01-06", "16:50") })
        assertEquals(40, text.lines().count { it.startsWith("- ") })
        assertTrue(text, text.contains("… und 5 weitere"))
    }
}
