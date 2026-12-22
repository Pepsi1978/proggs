package de.frank.jarvis.faehigkeit

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Geht ein Löschen gar nicht, wird Frank nicht erst gefragt; ist nur die Vorschau gerade nicht zu haben, schon. */
class LoeschSchutzVorschauTest {
    private fun pruefe(vorschau: suspend (JSONObject) -> String?): Ergebnis = runBlocking {
        val w = Werkzeug("probe_aendern", "Probe", "", schema("alt" to text("")), nurLesen = false, loeschPruefung = { "die Stelle" }, loeschVorschau = vorschau) { Ergebnis("ausgeführt") }
        (LoeschSchutz.pruefe(w, JSONObject().put("alt", "x"), LoeschSchutz.Weg.Plugin) as LoeschSchutz.Entscheidung.Halt).ergebnis
    }

    @Test fun unmoeglichesFragtFrankNicht() {
        val e = pruefe { throw LoeschSchutz.NichtMoeglich("steht mehrmals im Eintrag") }
        assertTrue(e.fehler && "steht mehrmals" in e.text)
        assertFalse("RÜCKFRAGE NÖTIG" in e.text)
    }

    @Test fun ohneVorschauWirdTrotzdemGefragt() {
        assertTrue("RÜCKFRAGE NÖTIG" in pruefe { error("kein Netz") }.text)
    }
}
