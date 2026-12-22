package de.frank.jarvis.gedaechtnis

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wann eine gezielte Änderung als Löschen gilt und Franks Ja braucht. */
class CortexAendernTest {
    @Test fun entfernenUndKuerzenBrauchtEinJa() {
        assertTrue(Cortex.entferntText(" (ausdrücklich L-I-L-L-Y geschrieben)", ""))
        assertTrue(Cortex.entferntText("Lilly (ausdrücklich so geschrieben) ist", "Lilly ist"))
        assertTrue(Cortex.entferntText("Frank mag keinen Kaffee", "Frank mag Kaffee"))
        assertTrue(Cortex.entferntText("Lilly ist orange-weiß und schläft gern im Bett", "Lilly ist rot-weiß und schläft"))
        assertTrue(Cortex.entferntText("5 mg Ramipril, morgens, und verträgt es gut", "10 mg Ramipril morgens"))
        assertTrue(Cortex.entferntText("Eine lange Stelle mit vielen Angaben über Vermieter und Adresse", "Etwas anderes"))
    }

    @Test fun einEintragStehtUnterJederSeinerKategorien() {
        val katzen = Cortex.Kurz("1", "Manus Katzen", listOf("Manu", "Katzen"), false, "", "")
        assertTrue(katzen.unter("Manu", false) && katzen.unter("katzen", false))
        assertFalse(katzen.unter("Persönlich", false) || katzen.unter("Bug-Cases", true))
        assertTrue(Cortex.Kurz("3", "x", listOf("Ziele", "Programmierung/Rules"), false, "", "").let { it.unter("Ziele", false) && it.unter("Programmierung", true) })
        assertTrue(Cortex.Kurz("4", "x", emptyList(), false, "", "").unter("Ohne Kategorie", false))
        assertTrue(Cortex.Kurz("2", "x", listOf("bug-cases/android/ai"), true, "", "").unter("Bug-Cases", true))
        assertTrue(Cortex.anzeigeTitel("Gedanke · EntropieReductor:ideas · 77") == "Gedanke")
    }

    @Test fun gesprocheneKategorieFindetDieVorhandene() {
        val da = listOf("Katzen", "Ziele", "Ziele 2026", "KI/KI-Arbeitsweise", "Auto")
        assertTrue(Cortex.meint("katze", da) == "Katzen" && Cortex.meint("Ziel", da) == "Ziele" && Cortex.meint("ki-arbeitsweise", da) == "KI/KI-Arbeitsweise")
        assertTrue(Cortex.meint("Autobahn", da) == null && Cortex.meint("Musik", da) == null && Cortex.meint("", da) == null)
    }

    @Test fun berichtigenLaeuftDirekt() {
        assertFalse(Cortex.entferntText("Lilli", "Lilly"))
        assertFalse(Cortex.entferntText("Baujahr 2018", "Baujahr 2019"))
        assertFalse(Cortex.entferntText("Lilly, ist", "Lilly ist"))
        assertFalse(Cortex.entferntText("ein RAV4", "ein Toyota RAV4 in Grün"))
    }
}
