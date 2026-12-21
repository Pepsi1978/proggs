package de.frank.jarvis.faehigkeit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NadelSucheTest {
    @Test fun ohneAnthropicSchluesselKeineSucheUndKeinErsatz() {
        val grund = NadelSuche.fehlendes("repo", anthropicSchluessel = false, tavily = true)
        assertNotNull(grund)
        assertTrue(grund!!.contains("kein anderes Modell"))
    }

    @Test fun websucheBrauchtTavily() {
        assertNotNull(NadelSuche.fehlendes("web", anthropicSchluessel = true, tavily = false))
        assertNull(NadelSuche.fehlendes("web", anthropicSchluessel = true, tavily = true))
        // Repo, Ablage und Dokumente laufen über Jarvis' eigene Werkzeuge.
        assertNull(NadelSuche.fehlendes("ablage", anthropicSchluessel = true, tavily = false))
    }

    @Test fun hinweisWortlautWieVerlangt() {
        assertEquals("Für diese Suche wähle ich Claude Opus 5.6, weil es besonders gut darin ist, die Nadel im Heuhaufen zu finden.", NadelSuche.HINWEIS)
    }

    @Test fun auftragNenntZielUndFundstellenpflicht() {
        val a = NadelSuche.auftrag("Originalzitat X", "web")
        assertTrue(a.contains("Originalzitat X") && a.contains("Gefunden") && a.contains("Nicht gefunden"))
    }
}
