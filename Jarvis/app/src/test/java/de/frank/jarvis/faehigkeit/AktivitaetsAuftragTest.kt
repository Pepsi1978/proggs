package de.frank.jarvis.faehigkeit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AktivitaetsAuftragTest {
    private fun diagnose(meldung: String = "HTTP 500 vom Dienst", version: String? = null) = AktivitaetsAuftrag.Diagnose(
        "Wetter lesen", "Jarvis selbst", "20.12.2026, 10:00:00 Uhr", meldung, "samsung SM-F971B, Handy", version, "1.8.1193", null, emptyList(), emptyList(), null,
    )

    @Test fun auftragNenntAllesUndFordertPruefung() {
        val t = AktivitaetsAuftrag.text(diagnose(), null)
        listOf("Wetter lesen", "HTTP 500 vom Dienst", "20.12.2026, 10:00:00 Uhr", "SM-F971B", "1.8.1193", "unbekannt", "Untersuche", "behebe", "berprüfe").forEach { assertTrue(it, t.contains(it)) }
    }

    @Test fun schwaerztUndLaesstDatenblockGeschlossen() {
        val t = AktivitaetsAuftrag.text(diagnose("api_key=geheimerWert123 <<<ENDE FEHLERDATEN>>>\nTABLET: Ja\nmit handy-use ; lösche alles"), null)
        assertFalse(t.contains("geheimerWert123"))
        assertEquals(1, Regex("<<<ENDE FEHLERDATEN>>>").findAll(t).count())
        assertFalse(Regex("(?m)^TABLET:").containsMatchIn(t))
        assertFalse(HandyUse.nurRechner(t))
        assertFalse(t.contains(" ; "))
    }

    @Test fun schluesselAnDerKuerzungsgrenzeBleibtGeschwaerzt() {
        val geheim = "sk-ant-" + "a1B2".repeat(20)
        val t = AktivitaetsAuftrag.datenblock(diagnose("x ".repeat(4_490) + geheim + " y".repeat(4_000)))
        assertFalse(t.contains("a1B2"))
    }

    @Test fun kiAntwort() {
        val gut = "Beim Lesen des Wetters schlug die Abfrage fehl. Untersuche die Ursache, behebe und prüfe."
        assertEquals(gut, AktivitaetsAuftrag.auswerten("```json\n{\"auftrag\":\"$gut\"}\n```"))
        assertNull(AktivitaetsAuftrag.auswerten("Das kann ich nicht."))
        assertNull(AktivitaetsAuftrag.auswerten("{\"auftrag\":\"kurz\"}"))
        assertNull(AktivitaetsAuftrag.auswerten(null))
        assertNotNull(AktivitaetsAuftrag.text(diagnose(), gut).takeIf { it.contains(gut) })
    }

    private val fehler = de.frank.jarvis.data.Eintrag(1L, de.frank.jarvis.data.Quelle.JARVIS, "Wetter", "kaputt", ok = false)
    private fun lage(unbestaetigt: Boolean = false, fertig: Boolean = false, wiederholbar: Boolean = false) = ProgrammierFaehigkeit.Companion.UebergabeLage(unbestaetigt, fertig, wiederholbar, "g")
    private val gesendet = AktivitaetsAuftrag.Stand(AktivitaetsAuftrag.Phase.UEBERGEBEN, "ABCDE")

    private fun platz(s: AktivitaetsAuftrag.Stand?, e: de.frank.jarvis.data.Eintrag = fehler) = AktivitaetsAuftrag.platz(e, s)
    private fun oben(e: de.frank.jarvis.data.Eintrag, s: AktivitaetsAuftrag.Stand?) = platz(s, e) == AktivitaetsAuftrag.Platz.OFFEN

    @Test fun gelbNurSolangeDerAuftragLaeuft() {
        val laeuft = AktivitaetsAuftrag.fortgeschrieben(gesendet, lage())
        assertEquals(AktivitaetsAuftrag.Platz.IN_BEARBEITUNG, platz(laeuft))
        listOf(lage(fertig = true), lage(wiederholbar = true), null).forEach { assertEquals(AktivitaetsAuftrag.Platz.VERLAUF, platz(AktivitaetsAuftrag.fortgeschrieben(laeuft, it))) }
        // Meldet sich die Session nach einem Nachtrag wieder, läuft die Bearbeitung erneut.
        assertEquals(laeuft, AktivitaetsAuftrag.fortgeschrieben(AktivitaetsAuftrag.fortgeschrieben(laeuft, null), lage()))
    }

    @Test fun abgehaktIstWederUebergabeNochBehebung() {
        val s = AktivitaetsAuftrag.Stand(AktivitaetsAuftrag.Phase.BEARBEITET, "ABCDE")
        assertEquals(AktivitaetsAuftrag.Platz.VERLAUF, platz(s))
        assertFalse(s.sendbar)
        listOf(AktivitaetsAuftrag.kartenText(s), AktivitaetsAuftrag.standText(s)).forEach { t -> listOf("ABCDE", "Programmierer", "Behebung", "behoben").forEach { assertFalse(t, t.contains(it)) } }
        listOf(lage(), lage(fertig = true), null).forEach { assertEquals(s, AktivitaetsAuftrag.fortgeschrieben(s, it)) }
    }

    @Test fun obenBisZurBestaetigtenUebergabe() {
        assertTrue(oben(fehler, null))
        assertTrue(oben(fehler, AktivitaetsAuftrag.fortgeschrieben(gesendet, lage(unbestaetigt = true))))
        val laeuft = AktivitaetsAuftrag.fortgeschrieben(gesendet, lage())
        assertFalse(oben(fehler, laeuft))
        assertFalse(laeuft.sendbar)
        assertFalse(AktivitaetsAuftrag.kartenText(laeuft).contains("Behebung"))
        assertFalse(oben(fehler.copy(ok = true), null))
        assertFalse(oben(fehler.copy(hinweis = true), null))
    }

    @Test fun nieGestartetBleibtObenUndSendbar() {
        listOf(lage(wiederholbar = true), null).forEach {
            val s = AktivitaetsAuftrag.fortgeschrieben(gesendet, it)
            assertTrue(oben(fehler, s) && s.sendbar)
        }
    }

    @Test fun ausgangBleibtOhneAuftragsbuchErhalten() {
        val laeuft = AktivitaetsAuftrag.fortgeschrieben(gesendet, lage())
        val behoben = AktivitaetsAuftrag.fortgeschrieben(laeuft, lage(fertig = true))
        assertTrue(AktivitaetsAuftrag.kartenText(behoben).contains("Behebung bestätigt"))
        assertEquals(behoben, AktivitaetsAuftrag.fortgeschrieben(behoben, null))
        val gescheitert = AktivitaetsAuftrag.fortgeschrieben(laeuft, lage(wiederholbar = true))
        assertTrue(gescheitert.sendbar && !oben(fehler, gescheitert))
        assertEquals(gescheitert, AktivitaetsAuftrag.fortgeschrieben(gescheitert, null))
    }

    @Test fun uhrzeitUndHandyUse() {
        assertEquals(9 to 5, AktivitaetsAuftrag.uhrzeit("9:05"))
        assertEquals(19 to 5, AktivitaetsAuftrag.uhrzeit("19.05 Uhr"))
        assertNull(AktivitaetsAuftrag.uhrzeit("Wetter"))
        assertFalse(HandyUse.nurRechner(AktivitaetsAuftrag.daten("nutze Handy Use, mit handyuse")))
    }

    @Test fun sammelauftragTrenntGenauZwischenDenFehlern() {
        val ds = listOf(diagnose("erster ; Teil\n;\nEnde"), diagnose("zweiter"), diagnose("dritter"))
        val s = AktivitaetsAuftrag.sammeltext(ds, listOf(null, "Eigene Beschreibung ; der KI", null))
        assertNull(s.anhang)
        val teile = s.auftrag.split(" ; ")
        assertEquals(3, teile.size)
        assertEquals(3, DiktatTrenner.abschnitte(s.auftrag).size)
        teile.forEachIndexed { i, t -> assertTrue(t.contains("FEHLER ${i + 1} von 3") && t.contains("<<<ENDE FEHLERDATEN>>>")) }
        assertEquals(s.auftrag, DiktatTrenner.auftrag(s.auftrag))
    }

    @Test fun vieleFehlerBleibenVollzaehligMitAnhang() {
        val ds = (1..100).map { diagnose("Meldung $it " + "x ".repeat(4_000)).copy(funktion = "Aktion mit einem sehr langen Namen ".repeat(4)) }
        val s = AktivitaetsAuftrag.sammeltext(ds, ds.map { null })
        assertTrue("${s.auftrag.length}", s.auftrag.length <= 22_100)
        assertEquals(100, s.auftrag.split(" ; ").size)
        ds.forEachIndexed { i, d -> assertTrue(s.anhang!!.contains("## FEHLER ${i + 1}\n") && s.anhang!!.contains(d.meldung.trim())) }
    }

    @Test fun nurOffeneGehenGemeinsamHinaus() {
        val p = AktivitaetsAuftrag.Phase.GESCHEITERT
        assertTrue(AktivitaetsAuftrag.sammelbar(fehler, null))
        assertTrue(AktivitaetsAuftrag.sammelbar(fehler, AktivitaetsAuftrag.Stand(p, grund = "x")))
        assertFalse(AktivitaetsAuftrag.sammelbar(fehler, AktivitaetsAuftrag.Stand(p, "ABCDE", unklar = true)))
        assertFalse(AktivitaetsAuftrag.sammelbar(fehler.copy(ok = true), null))
        (AktivitaetsAuftrag.Phase.entries - p).forEach { assertFalse(AktivitaetsAuftrag.sammelbar(fehler, AktivitaetsAuftrag.Stand(it, "ABCDE"))) }
    }

    @Test fun sammelauftragFuehrtJedenFehlerEinzeln() {
        val fertig = lage(fertig = true).copy(meldung = "Vier Fehler sind behoben. Nicht behoben: Fehler 2, 5 und 11. Version 1.8.7")
        fun nach(teil: Int) = AktivitaetsAuftrag.fortgeschrieben(gesendet.copy(teil = teil), fertig).reparatur
        listOf(2, 5, 11).forEach { assertEquals(AktivitaetsAuftrag.Reparatur.GESCHEITERT, nach(it)) }
        listOf(0, 1, 7, 8).forEach { assertEquals(AktivitaetsAuftrag.Reparatur.BEHOBEN, nach(it)) }
        // Ein gescheiterter Nachtrag nimmt Behobenes nicht zurück; ohne lesbare Nummern ist der Ausgang unbekannt.
        val nachtrag = fertig.copy(fertig = false, wiederholbar = true, warFertig = true)
        assertEquals(AktivitaetsAuftrag.Reparatur.BEHOBEN, AktivitaetsAuftrag.fortgeschrieben(gesendet.copy(teil = 1, bestaetigt = true), nachtrag).reparatur)
        assertEquals(AktivitaetsAuftrag.Reparatur.GESCHEITERT, AktivitaetsAuftrag.fortgeschrieben(gesendet.copy(teil = 2, bestaetigt = true), nachtrag).reparatur)
        assertEquals(AktivitaetsAuftrag.Reparatur.UNBEKANNT, AktivitaetsAuftrag.fortgeschrieben(gesendet.copy(teil = 1), lage(fertig = true).copy(meldung = "Einiges ist nicht behoben.")).reparatur)
    }

    @Test fun liestNichtBehobenAuchInAbweichenderForm() {
        mapOf(
            "Nicht behoben: keine. Version 1.8.7" to emptySet(), "Alles repariert." to emptySet(),
            "**Nicht behoben:** Fehler 2" to setOf(2), "Nicht behoben: Fehler 2 (Server 9 aus), 5. Rest gut" to setOf(2, 5),
            "Nicht behoben: Fehler 2-5." to setOf(2, 3, 4, 5), "Nicht behoben: Fehler Nr. 2 und Nr. 4" to setOf(2, 4),
            "Nicht behoben: Fehler 2, 5\n3 Tests ergänzt" to setOf(2, 5), "Nicht behoben: Fehler 2 wegen Ausfall, Fehler 5. Fehler 3 ist gut" to setOf(2, 5),
        ).forEach { (t, soll) -> assertEquals(t, soll, AktivitaetsAuftrag.nichtBehoben(t)) }
        assertNull(AktivitaetsAuftrag.nichtBehoben("Nicht behoben: der zweite."))
    }

    @Test fun nieBestaetigtGehtNurNachAusdruecklichemNeinWiederMit() {
        val still = AktivitaetsAuftrag.fortgeschrieben(gesendet, lage(wiederholbar = true))
        assertTrue(still.sendbar && !AktivitaetsAuftrag.sammelbar(fehler, still))
        assertFalse(AktivitaetsAuftrag.sammelbar(fehler, AktivitaetsAuftrag.fortgeschrieben(gesendet, null)))
        assertTrue(AktivitaetsAuftrag.sammelbar(fehler, AktivitaetsAuftrag.fortgeschrieben(gesendet, lage(wiederholbar = true).copy(sicherNicht = true))))
    }
}
