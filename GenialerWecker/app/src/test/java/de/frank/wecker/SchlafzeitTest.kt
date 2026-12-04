package de.frank.wecker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class SchlafzeitTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    @Test fun alleViertelstundenVonSechsBisZwoelfStunden() {
        val werte = (Schlafzeit.MIN..Schlafzeit.MAX step Schlafzeit.SCHRITT).toList()
        assertEquals(25, werte.size)
        assertEquals("6 Stunden", Schlafzeit.dauer(360))
        assertEquals("9 Stunden", Schlafzeit.dauer(540))
        assertEquals("9 Stunden 15 Minuten", Schlafzeit.dauer(555))
        assertEquals("9 Stunden 30 Minuten", Schlafzeit.dauer(570))
        assertEquals("9 Stunden 45 Minuten", Schlafzeit.dauer(585))
        assertEquals("10 Stunden", Schlafzeit.dauer(600))
        assertEquals("12 Stunden", Schlafzeit.dauer(720))
        assertEquals("9 Stunden und 30 Minuten", Schlafzeit.dauer(570, und = true))
        val jetzt = LocalDateTime.of(2026, 12, 4, 23, 17, 0).atZone(berlin).toInstant().toEpochMilli()
        werte.forEach { m ->
            val a = Schlafzeit.stelle(Alarm(), m, jetzt, berlin)
            a.validate()
            assertEquals(jetzt + m * 60_000L, AlarmTime.next(a, Instant.ofEpochMilli(jetzt), berlin))
        }
    }

    @Test fun ueberMitternachtUndAufgerundet() {
        val jetzt = LocalDateTime.of(2026, 12, 4, 23, 17, 42).atZone(berlin).toInstant().toEpochMilli()
        val a = Schlafzeit.stelle(Alarm(days = setOf(1, 2, 3), sunMode = "aufgang"), 570, jetzt, berlin)
        assertFalse(a.repeats); assertTrue(a.schlafzeitAktiv)
        assertEquals("", a.startDate); assertEquals(8, a.hour); assertEquals(48, a.minute)
        val ziel = AlarmTime.next(a, Instant.ofEpochMilli(jetzt), berlin)
        assertEquals(LocalDateTime.of(2026, 12, 5, 8, 48, 0), Instant.ofEpochMilli(ziel).atZone(berlin).toLocalDateTime())
        assertTrue(ziel - jetzt >= 570 * 60_000L && ziel - jetzt < 571 * 60_000L)
        assertEquals("Dein Wecker klingelt in 9 Stunden und 30 Minuten, morgen um 08:48 Uhr.", Schlafzeit.bestaetigung(570, ziel, jetzt, berlin))
    }

    @Test fun zurueckschaltenOhneAltesDatum() {
        val jetzt = LocalDateTime.of(2026, 12, 4, 23, 0).atZone(berlin).toInstant().toEpochMilli()
        val a = Schlafzeit.stelle(Alarm(), 570, jetzt, berlin).copy(schlafzeit = false, schlafzeitBis = 0)
        val spaeter = Instant.ofEpochMilli(jetzt + 2 * 86_400_000L)
        assertFalse(a.isExpiredOnce(spaeter))
        assertTrue(AlarmTime.next(a, spaeter, berlin) > spaeter.toEpochMilli())
    }

    @Test fun echteDauerUeberZeitumstellung() {
        // Nacht der Rückstellung 2026: 9 Stunden echte Zeit, nicht Wanduhr.
        val jetzt = LocalDateTime.of(2026, 10, 24, 23, 0).atZone(berlin).toInstant().toEpochMilli()
        val a = Schlafzeit.stelle(Alarm(), 540, jetzt, berlin)
        assertEquals(jetzt + 540 * 60_000L, AlarmTime.next(a, Instant.ofEpochMilli(jetzt), berlin))
        assertEquals(a, Alarm.from(a.json()))
    }

    @Test fun lampeNurNachDemSchlaf() {
        assertTrue(Alarm(name = "Tagschicht").lampe)
        assertTrue(Alarm(name = "Nachtschicht").lampe)
        assertTrue(Alarm(name = "Sonnenaufgang", sunMode = "aufgang").lampe)
        assertTrue(Schlafzeit.stelle(Alarm(name = "Irgendwas"), 540, 0L, berlin).lampe)
        assertFalse(Alarm(name = "Mülltonne rausstellen").lampe)
        assertTrue(Alarm(name = "Mülltonne", wecklicht = true).lampe)
        assertFalse(Alarm(name = "Tagschicht", wecklicht = false).lampe)
        assertEquals(false, Alarm.from(Alarm(name = "Tagschicht", wecklicht = false).json()).wecklicht)
    }

    @Test fun abgelaufenErkannt() {
        val jetzt = LocalDateTime.of(2026, 12, 4, 23, 0).atZone(berlin).toInstant().toEpochMilli()
        val a = Schlafzeit.stelle(Alarm(), 540, jetzt, berlin)
        assertFalse(a.isExpiredOnce(Instant.ofEpochMilli(jetzt)))
        assertTrue(a.isExpiredOnce(Instant.ofEpochMilli(a.schlafzeitBis + 1000)))
        assertFalse(Alarm(name = "Medikamente", schlafzeit = true, days = setOf(1)).lampe)
    }
}
