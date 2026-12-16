package de.frank.jarvis.bio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fehler vom 16.12.2026: Ältere Aufrufer fragen das entfernte „bmi“ mit ab; das darf nicht den ganzen Aufruf scheitern lassen. */
class MessgroessenPruefungTest {
    private val bekannt = setOf("gewicht", "koerperfett", "muskelmasse", "viszeralfett", "wasseranteil", "erholung")

    @Test fun bmiImFuenferblockWirdAusgelassen() {
        val e = MessgroessenPruefung.pruefe(listOf("muskelmasse", "viszeralfett", "bmi", "wasseranteil"), bekannt)
        assertEquals(listOf("muskelmasse", "viszeralfett", "wasseranteil"), e.behalten)
        assertEquals(listOf("bmi"), e.entfernt)
        assertNull(e.unbekannt)
        assertTrue(MessgroessenPruefung.hinweis(e.entfernt).startsWith("BMI führt Jarvis"))
    }

    @Test fun nurBmiErgibtLeereListeMitHinweis() {
        val e = MessgroessenPruefung.pruefe(listOf("bmi"), bekannt)
        assertTrue(e.behalten.isEmpty())
        assertNull(e.unbekannt)
        assertEquals(listOf("bmi"), e.entfernt)
    }

    @Test fun echtUnbekannteIdBleibtFehler() {
        val e = MessgroessenPruefung.pruefe(listOf("gewicht", "bmi", "blutdruck"), bekannt)
        assertEquals("blutdruck", e.unbekannt)
    }

    @Test fun ohneEntfernteKeinHinweis() {
        val e = MessgroessenPruefung.pruefe(listOf("erholung"), bekannt)
        assertTrue(e.entfernt.isEmpty())
        assertEquals("", MessgroessenPruefung.hinweis(e.entfernt))
    }
}
