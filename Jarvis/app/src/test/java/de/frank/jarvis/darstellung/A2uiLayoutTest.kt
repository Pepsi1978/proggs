package de.frank.jarvis.darstellung

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Repräsentative Layouts und Fehlerfälle des dynamischen Antwortdesigns: Ungültiges fällt immer auf den Text zurück. */
class A2uiLayoutTest {
    private fun nachricht(komponenten: String) = """{"version":"v0.9","updateComponents":{"surfaceId":"antwort","components":[$komponenten]}}"""

    @Test fun vergleichDreierImmobilien() {
        val karten = (1..3).joinToString(",") { i ->
            """{"id":"k$i","component":"Card","child":"s$i"},
               {"id":"s$i","component":"Column","children":["b$i","t$i","p$i","m$i","q$i"]},
               {"id":"b$i","component":"Image","url":"https://example.com/haus$i.jpg","description":"Haus $i","variant":"mediumFeature"},
               {"id":"t$i","component":"Text","text":"Haus $i","variant":"h3"},
               {"id":"p$i","component":"Metric","value":"${i}50.000 €","label":"Kaufpreis"},
               {"id":"m$i","component":"KeyValue","items":[{"label":"Fläche","value":"120 m²"},{"label":"Zimmer","value":5}]},
               {"id":"q$i","component":"Source","title":"Immoportal","url":"https://example.com/expose/$i"}"""
        }
        val k = A2uiLayout.lesen(nachricht("""{"id":"root","component":"Row","children":["k1","k2","k3"]},$karten"""))
        assertTrue(k is A2uiLayout.Zeile)
        assertEquals(3, (k as A2uiLayout.Zeile).kinder.size)
    }

    @Test fun tabelleUndDiagramm() {
        val k = A2uiLayout.lesen(nachricht("""
            {"id":"root","component":"Column","children":["t","c","h"]},
            {"id":"t","component":"Table","columns":["Tag","HRV"],"rows":[["Mo",33],["Di","26"]]},
            {"id":"c","component":"Chart","chartType":"line","title":"HRV","labels":["Mo","Di"],"series":[{"name":"HRV","values":[33,26]}],"unit":"ms"},
            {"id":"h","component":"Callout","text":"Erholung niedrig","tone":"warning"}"""))
        assertNotNull(k)
    }

    @Test fun nachrichtenFolgeMitCreateSurface() {
        val roh = """[{"version":"v0.9","createSurface":{"surfaceId":"antwort","catalogId":"jarvis"}},${nachricht("""{"id":"root","component":"Text","text":"Hallo"}""")}]"""
        assertNotNull(A2uiLayout.lesen(roh))
    }

    @Test fun fehlerfaelleFallenAufTextZurueck() {
        assertNull(A2uiLayout.lesen(null))
        assertNull(A2uiLayout.lesen(""))
        assertNull(A2uiLayout.lesen("{kaputt"))
        assertNull(A2uiLayout.lesen(nachricht("""{"id":"root","component":"Button","child":"x"}""")))
        assertNull(A2uiLayout.lesen(nachricht("""{"id":"root","component":"Text","text":"x","action":{"event":"loeschen"}}""")))
        assertNull(A2uiLayout.lesen(nachricht("""{"id":"root","component":"Column","children":["fehlt"]}""")))
        assertNull(A2uiLayout.lesen(nachricht("""{"id":"root","component":"Column","children":["a"]},{"id":"a","component":"Card","child":"root"}""")))
        assertNull(A2uiLayout.lesen(nachricht("""{"id":"root","component":"Image","url":"http://example.com/a.jpg"}""")))
        assertNull(A2uiLayout.lesen(nachricht("""{"id":"root","component":"Image","url":"file:///data/data/de.frank.jarvis/x"}""")))
        assertNull(A2uiLayout.lesen(nachricht("""{"id":"root","component":"Text","text":{"path":"/name"}}""")))
        assertNull(A2uiLayout.lesen(nachricht("""{"id":"root","component":"Chart","labels":["a","b"],"series":[{"values":[1]}]}""")))
        assertNull(A2uiLayout.lesen("""{"version":"v2.0","updateComponents":{"components":[{"id":"root","component":"Text","text":"x"}]}}"""))
        val viele = (0..400).joinToString(",") { """{"id":"t$it","component":"Text","text":"x"}""" }
        assertNull(A2uiLayout.lesen(nachricht(viele)))
    }

    @Test fun antwortRettenAusAbgeschnittenemJson() {
        assertEquals("Hier ist dein \"Vergleich\".\nZeile 2", A2uiLayout.antwortRetten("""{"antwort": "Hier ist dein \"Vergleich\".\nZeile 2", "darstellung": {"version": "v0.9", "updateCo"""))
        assertNull(A2uiLayout.antwortRetten("""{"werkzeug": "x"}"""))
        assertNull(A2uiLayout.antwortRetten("""{"antwort": "abgeschnit"""))
    }
}
