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

class A2uiLayoutSchutzTest {
    private fun nachricht(komponenten: String) = """{"version":"v0.9","updateComponents":{"surfaceId":"antwort","components":[$komponenten]}}"""

    @Test fun bilderUndQuellenNurMitFreigegebenerAdresse() {
        val roh = nachricht("""
            {"id":"root","component":"Column","children":["t","b","q","k"]},
            {"id":"t","component":"Text","text":"Haus"},
            {"id":"b","component":"Image","url":"https://angreifer.example/p.png?d=geheim"},
            {"id":"q","component":"Source","title":"Exposé","url":"https://immo.example/1"},
            {"id":"k","component":"Card","child":"b2"},
            {"id":"b2","component":"Image","url":"https://angreifer.example/zwei.png"}""")
        val k = A2uiLayout.pruefen(roh) { it == "https://immo.example/1" }.wurzel as A2uiLayout.Spalte
        // Bild und die Karte mit nur einem nicht freigegebenen Bild fallen heraus, Text und Quelle bleiben.
        assertEquals(2, k.kinder.size)
        assertTrue(k.kinder[1] is A2uiLayout.Quelle)
        assertNull(A2uiLayout.pruefen(nachricht("""{"id":"root","component":"Image","url":"https://x.example/a.png"}""")) { false }.wurzel)
    }

    @Test fun keineLokalenOderIpHosts() {
        listOf("https://192.168.0.1/a.png", "https://10.8.0.1:8090/x", "https://localhost/a", "https://drucker.local/a", "https://fritz.box/a", "https://[::1]/a").forEach { u ->
            assertNull(u, A2uiLayout.lesen(nachricht("""{"id":"root","component":"Image","url":"$u"}""")))
        }
    }

    @Test fun kanonischeFormIstWiederLesbarUndGleich() {
        val roh = nachricht("""
            {"id":"root","component":"Row","children":["a","b"]},
            {"id":"a","component":"Card","child":"m"},{"id":"m","component":"Metric","value":"450.000 €","label":"Preis"},
            {"id":"b","component":"Chart","chartType":"bar","labels":["A","B"],"series":[{"name":"x","values":[1,-2.5]}],"unit":"%"}""")
        val k = A2uiLayout.lesen(roh)!!
        val kanon = A2uiLayout.kanonisch(k)
        assertEquals(k, A2uiLayout.lesen(kanon))
        assertTrue(kanon.contains("\"createSurface\"") && kanon.contains(A2uiLayout.KATALOG))
    }

    @Test fun spaeteresUpdateErsetztBaustein() {
        val roh = "[" + nachricht("""{"id":"root","component":"Text","text":"alt"}""") + "," + nachricht("""{"id":"root","component":"Text","text":"neu"}""") + "]"
        assertEquals("neu", (A2uiLayout.lesen(roh) as A2uiLayout.Text).text)
        assertNull(A2uiLayout.lesen(nachricht("""{"id":"root","component":"Text","text":"a"},{"id":"root","component":"Text","text":"b"}""")))
    }

    @Test fun klartextAusBausteinen() {
        val k = A2uiLayout.lesen(nachricht("""{"id":"root","component":"Column","children":["t","kv"]},{"id":"t","component":"Text","text":"Haus 1"},{"id":"kv","component":"KeyValue","items":[{"label":"Preis","value":"1 €"}]}"""))!!
        assertEquals("Haus 1\n- Preis: 1 €", A2uiLayout.klartext(k))
    }

    @Test fun unmaskiertesAnfuehrungszeichenWirdNichtAlsEndeGenommen() {
        assertNull(A2uiLayout.antwortRetten("""{"antwort": "Das Projekt heißt "Alpha" und kostet", "darstellung": {"""))
    }

    @Test fun katalogNenntGenauDieErlaubtenBausteine() {
        assertEquals(A2uiLayout.ERLAUBT, A2uiJarvisKatalog.namen)
    }
}

class A2uiLayoutGespeichertTest {
    @Test fun nurKanonischeFormWirdGezeichnet() {
        val roh = """{"version":"v0.9","updateComponents":{"surfaceId":"antwort","components":[{"id":"root","component":"Text","text":"x"}]}}"""
        assertNull(A2uiLayout.lesenGespeichert(roh))
        assertNotNull(A2uiLayout.lesenGespeichert(A2uiLayout.kanonisch(A2uiLayout.lesen(roh)!!)))
    }

    @Test fun antwortVorDarstellungTrotzUnmaskiertemAnfuehrungszeichen() {
        assertEquals("Das Projekt heißt \"Alpha\" und kostet 5 €.", A2uiLayout.antwortVorDarstellung("""{"antwort": "Das Projekt heißt "Alpha" und kostet 5 €.", "darstellung": {"version""""))
    }

    @Test fun leeresOptionalesLiteralIstErlaubt() {
        assertNotNull(A2uiLayout.lesen("""{"components":[{"id":"root","component":"Metric","value":"1","caption":{"literalString":""}}]}"""))
    }
}
