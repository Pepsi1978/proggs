package de.frank.jarvis.ui

import de.frank.jarvis.gedaechtnis.LangzeitSpeicher.Zeile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LangzeitSpektrumTest {
    private fun z(id: String, zeit: Long, vararg k: String) = Zeile(id, id, k.toList(), 0, zeit, 0, "", id)
    private val alle = listOf(z("a", 5, "KI/Arbeitsweise", "KI/Modelle", "Ziele"), z("b", 9, "ki", "Katzen"), z("c", 1, "Katzen"), z("d", 3), z("e", 2, "Äpfel"))

    @Test fun `jeder Eintrag zaehlt je Hauptkategorie einmal, gleich geschrieben oder nicht`() {
        val t = spektrum(alle, "", LangzeitSortierung.MENGE).associate { it.pfad.lowercase() to it.anzahl }
        assertEquals(mapOf("ki" to 2, "katzen" to 2, "ziele" to 1, "ohne kategorie" to 1, "äpfel" to 1), t)
    }

    @Test fun `Aktualitaet folgt dem juengsten Eintrag, Alphabet deutsch`() {
        assertEquals(listOf("katzen", "ki"), spektrum(alle, "", LangzeitSortierung.AKTUALITAET).take(2).map { it.pfad.lowercase() })
        assertEquals(listOf("Äpfel", "Katzen", "KI", "Ohne Kategorie", "Ziele"), spektrum(alle, "", LangzeitSortierung.ALPHABET).map { it.name })
    }

    @Test fun `eine Ebene tiefer nur die Unterkategorien, die Auswahl trifft auch sie`() {
        assertEquals(listOf("KI/Arbeitsweise", "KI/Modelle"), spektrum(alle, "KI", LangzeitSortierung.ALPHABET).map { it.pfad })
        assertEquals(listOf("a", "b"), alle.filter { it.unter("KI") }.map { it.id })
        assertEquals(listOf("a"), alle.filter { it.unter("KI/Modelle") }.map { it.id })
        assertTrue(alle.single { it.id == "d" }.unter("Ohne Kategorie"))
        assertTrue(alle.none { it.unter("Kat") })
    }
}
