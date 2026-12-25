package de.frank.jarvis.faehigkeit

import de.frank.jarvis.faehigkeit.ProgrammiererVorlage.VORSPANN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgrammiererVorlageTest {
    @Test fun einstiegMitModellGiltVerbindlich() {
        assertEquals(ProgrammiererVorlage.MODELL_OPUS, ProgrammiererVorlage.modell("${ProgrammiererVorlage.VORSPANN_OPUS} A ; B"))
        assertEquals(ProgrammiererVorlage.MODELL_SOL, ProgrammiererVorlage.modell("  ${ProgrammiererVorlage.VORSPANN_SOL} A"))
        assertNull(ProgrammiererVorlage.modell("$VORSPANN A"))
        assertNull(ProgrammiererVorlage.modell("Nimm bitte Opus 5.6"))
        assertTrue(ProgrammiererVorlage.hinweis("${ProgrammiererVorlage.VORSPANN_SOL} A").contains("modell=sol"))
        assertEquals(ProgrammiererVorlage.HINWEIS, ProgrammiererVorlage.hinweis("$VORSPANN A"))
    }

    @Test fun anderesModellErsetztDenEinstiegUndGetipptesBleibt() {
        val opus = ProgrammiererVorlage.einsetzen("Filter", ProgrammiererVorlage.VORSPANN_OPUS)
        assertEquals("${ProgrammiererVorlage.VORSPANN_OPUS} Filter", opus)
        assertEquals("${ProgrammiererVorlage.VORSPANN_SOL} Filter", ProgrammiererVorlage.einsetzen(opus, ProgrammiererVorlage.VORSPANN_SOL))
        assertEquals("Filter", ProgrammiererVorlage.entfernen(opus))
        assertEquals("Filter", ProgrammiererVorlage.aufgabe(opus))
        assertTrue(ProgrammiererVorlage.aktiv(opus))
        assertFalse(ProgrammiererVorlage.aktiv("Filter"))
    }

    @Test fun jederModellknopfHatEinenEinstieg() {
        ProgrammiererVorlage.MODELL_OPTIONEN.forEach { (wert, label) ->
            val einstieg = ProgrammiererVorlage.vorspannFuer(wert)
            assertTrue(einstieg.contains(label))
            assertEquals(wert, ProgrammiererVorlage.modell("$einstieg A"))
        }
    }

    @Test fun vorspannPasstZumModell() {
        assertEquals(ProgrammiererVorlage.VORSPANN_OPUS, ProgrammiererVorlage.vorspannFuer(ProgrammiererVorlage.MODELL_OPUS))
        assertEquals(ProgrammiererVorlage.VORSPANN_SOL, ProgrammiererVorlage.vorspannFuer(ProgrammiererVorlage.MODELL_SOL))
    }

    @Test(expected = IllegalArgumentException::class) fun unbekanntesModellWirdNieZuOpus() {
        ProgrammiererVorlage.vorspannFuer("fable")
    }

    @Test fun gewaehlterRechnerStehtVerbindlichImEinstieg() {
        val frei = ProgrammiererVorlage.vorspannFrei(ProgrammiererVorlage.FreieWahl("GPT-6.3 Astra", "OpenAI", "gpt-6.3-astra:x", "High", "Minimal", "Schnellmodus", "Codex CLI"))
        val neon = ProgrammiererVorlage.vorspannFuer(ProgrammiererVorlage.MODELL_NEON, "antigravity", ProgrammiererVorlage.REVIEW_STANDARD)
        listOf(ProgrammiererVorlage.STANDARD_EINSTIEG, ProgrammiererVorlage.VORSPANN_SOL, frei, neon).forEach { ohne ->
            listOf("mac", "windows", "power", "server").forEach { kennung ->
                val mit = ProgrammiererVorlage.mitRechner(ohne, kennung)
                val text = "$mit Aufgabe A ; Aufgabe B: C"
                assertEquals(mit, ProgrammiererVorlage.vorspannIn(text))
                assertEquals(kennung, ProgrammiererVorlage.rechner(text))
                assertEquals("Aufgabe A ; Aufgabe B: C", ProgrammiererVorlage.aufgabe(text))
                assertEquals(ProgrammiererVorlage.modell(ohne), ProgrammiererVorlage.modell(text))
                assertEquals(ProgrammiererVorlage.cli(ohne), ProgrammiererVorlage.cli(text))
                assertEquals(ProgrammiererVorlage.review(ohne), ProgrammiererVorlage.review(text))
                assertEquals(ProgrammiererVorlage.freieWahl(ohne), ProgrammiererVorlage.freieWahl(text))
                assertTrue(ProgrammiererVorlage.hinweis(text).contains("ziel=$kennung"))
                assertEquals("$ohne Aufgabe A ; Aufgabe B: C", ProgrammiererVorlage.einsetzen(text, ohne))
            }
            assertNull(ProgrammiererVorlage.rechner("$ohne baue ein, Rechner Mac: zeigen"))
            assertEquals(ohne, ProgrammiererVorlage.vorspannIn("$ohne baue ein, Rechner Mac: zeigen"))
        }
    }

    @Test fun nurEinGenannterOrtLenktDenRechnerUm() {
        listOf("mac" to "nimm den Mac", "power" to "Dann lieber auf dem PowerPC", "power" to "Power-PC bitte", "windows" to "nimm den HP", "windows" to "auf dem Windows-PC",
            "server" to "schick es an die Konsole", "automatisch" to "egal welcher Rechner", "automatisch" to "nimm einen anderen Rechner").forEach { (ziel, worte) ->
            assertEquals(worte, ziel, ProgrammiererVorlage.umlenkung(ziel, worte))
            if (ziel != "automatisch") assertEquals(worte, "", ModellGehoert.modell(worte))
        }
        listOf("windows" to "die Windows-Version", "windows" to "für die Windows-App", "mac" to "in der Mac-App", "mac" to "nimm den Power-PC", "" to "nimm den Mac",
            "automatisch" to "nimm den Mac").forEach { (ziel, worte) -> assertNull("$ziel: $worte", ProgrammiererVorlage.umlenkung(ziel, worte)) }
    }

    @Test fun leererEntwurfBekommtGenauDenVorspann() = assertEquals("$VORSPANN ", ProgrammiererVorlage.einsetzen(""))

    @Test fun getipptesBleibtAlsAufgabeDahinter() =
        assertEquals("$VORSPANN Knopf in Jarvis grün machen", ProgrammiererVorlage.einsetzen(" Knopf in Jarvis grün machen "))

    @Test fun vorspannKommtNichtDoppelt() {
        val schon = "$VORSPANN Filter in Geniale Aufgaben"
        assertEquals(schon, ProgrammiererVorlage.einsetzen(schon))
    }

    @Test fun nurVorspannStartetKeinenAuftrag() {
        assertTrue(ProgrammiererVorlage.ohneAufgabe("$VORSPANN "))
        assertTrue(ProgrammiererVorlage.ohneAufgabe("$VORSPANN …"))
        assertFalse(ProgrammiererVorlage.ohneAufgabe("$VORSPANN baue in Jarvis einen Filter ein"))
    }

    @Test fun ohneVorspannIstEsKeinProgrammiererText() {
        assertNull(ProgrammiererVorlage.aufgabe("Wie wird das Wetter?"))
        assertFalse(ProgrammiererVorlage.ohneAufgabe("Wie wird das Wetter?"))
        assertEquals("Filter einbauen", ProgrammiererVorlage.aufgabe("$VORSPANN Filter einbauen"))
    }
}
