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

    @Test fun doppelteSchraegstricheWerdenZusammengefasst() {
        assertEquals("Jarvis/x.kt", RepoPfad.normalisieren("Jarvis//x.kt"))
    }

    @Test fun zweigBrichtNichtAusDemRepoAus() {
        assertEquals("main", RepoPfad.zweig(""))
        assertEquals("main", RepoPfad.zweig("  "))
        assertEquals("feature/neu", RepoPfad.zweig("feature/neu"))
        assertEquals("95a9e02511cbe2bdaa347866cdb20d7e3c846965", RepoPfad.zweig("95a9e02511cbe2bdaa347866cdb20d7e3c846965"))
        assertNull(RepoPfad.zweig("../../../SK/git/trees/main"))
        assertNull(RepoPfad.zweig("a/./b"))
        assertNull(RepoPfad.zweig("-x"))
        assertNull(RepoPfad.zweig("a//b"))
        assertNull(RepoPfad.zweig("a\nb"))
    }
}
