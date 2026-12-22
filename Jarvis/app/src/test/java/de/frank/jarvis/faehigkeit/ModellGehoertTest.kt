package de.frank.jarvis.faehigkeit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModellGehoertTest {
    private val kimi = ProgrammiererVorlage.MODELL_KIMI

    @Test fun kimiFlashIstNieDerKnopfKimiPro() {
        for (t in listOf("Kimi Flash", "Kimi Flasch", "Kimi Flesh", "Kimmi 3.2", "Kimi 3 2", "Kimi 32", "Kimi K32", "Kimi K3.2 Flash", "Kimi drei Punkt zwei", "Nimm bitte Kimi Flash")) {
            assertEquals(t, "", ModellGehoert.modell(t))
            assertEquals(t, "", ModellGehoert.antwort(t, "modell"))
            assertEquals(t, "", ProgrammierFaehigkeit.festesModellAusAntwort(t))
            assertTrue(t, ModellGehoert.nurKimiFlash(t))
        }
    }

    @Test fun kimiProBleibtDerKnopf() {
        for (t in listOf("Kimi", "Kimi 3.1 Pro", "Kimi K3.1 Pro", "Kimi drei Punkt eins", "nimm Kimi bitte")) {
            assertEquals(t, kimi, ModellGehoert.modell(t))
            assertEquals(t, kimi, ProgrammierFaehigkeit.festesModellAusAntwort(t))
            assertFalse(t, ModellGehoert.nurKimiFlash(t))
        }
        assertFalse(ModellGehoert.nurKimiFlash("Kimi K3 256K"))
        assertFalse(ModellGehoert.nurKimiFlash("Gemini 3.8 Flash"))
    }
}
