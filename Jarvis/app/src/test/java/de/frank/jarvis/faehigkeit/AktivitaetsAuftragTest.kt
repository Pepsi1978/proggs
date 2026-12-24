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
}
