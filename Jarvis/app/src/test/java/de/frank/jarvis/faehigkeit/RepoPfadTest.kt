package de.frank.jarvis.faehigkeit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Regression zu „Jarvis-Fehler: ChatGPT: Repo lesen“ (17.12.2026): aktion=dateien ohne pfad liefert die oberste Ebene statt eines Fehlers. */
class RepoPfadTest {
    @Test fun dateienOhnePfadWirdZurObersteEbene() {
        assertEquals("projekte", RepoPfad.aktion("dateien", ""))
        assertEquals("projekte", RepoPfad.aktion("dateien", RepoPfad.normalisieren("/")!!))
        assertEquals("projekte", RepoPfad.aktion("dateien", RepoPfad.normalisieren(" . ")!!))
    }

    @Test fun andereAktionenBleibenUnveraendert() {
        assertEquals("dateien", RepoPfad.aktion("dateien", "Jarvis"))
        assertEquals("datei", RepoPfad.aktion("datei", ""))
        assertEquals("suche", RepoPfad.aktion("suche", ""))
        assertEquals("verlauf", RepoPfad.aktion("verlauf", ""))
    }

    @Test fun pfadWirdBereinigt() {
        assertEquals("", RepoPfad.normalisieren(""))
        assertEquals("Jarvis/app", RepoPfad.normalisieren("./Jarvis/app/"))
        assertEquals("Jarvis/app", RepoPfad.normalisieren("\\Jarvis\\app"))
        assertNull(RepoPfad.normalisieren("Jarvis/../SK"))
    }
}
