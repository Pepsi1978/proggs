package de.frank.jarvis.bio

import de.frank.jarvis.bio.domain.usecase.ApiSyncBericht
import de.frank.jarvis.bio.domain.usecase.QuellenStand
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Die Waage (Zepp) unterscheidet zwischen „keine neue Messung“ (normal, Frank wiegt sich etwa monatlich) und echten
 * technischen Abruf-Fehlern. Whoop und Oura melden Veraltung weiter wie bisher.
 */
class WaagenRegelnTest {
    private val heute = LocalDate.of(2026, 12, 5)
    private val jetzt = java.time.ZonedDateTime.of(2026, 12, 5, 9, 0, 0, 0, java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun antwort(id: String, profil: JSONObject?): String = JSONObject().put("jsonrpc", "2.0").put("id", id)
        .put("result", JSONObject().put("content", org.json.JSONArray().put(JSONObject().put("text", (profil ?: JSONObject()).toString())))).toString()

    private fun profil(datum: LocalDate) = JSONObject().put(
        "lastBodyMeasurement",
        JSONObject().put("date", datum.toString()).put("weight", "82,95").put("leanBodyMass", "61,22").put("muscle", "58,10")
            .put("boneMass", "3,10").put("visceralFat", 14).put("proteinRate", "16%").put("moisture", "51%"),
    )

    private fun waage(ok: Boolean, messung: LocalDate?, fehler: String? = null) = QuellenStand(
        id = "waage", name = "Waage (Zepp)", verbunden = true, ok = ok, anzahl = if (ok) 10 else 0, fehler = fehler,
        zuletztOkMs = 0L, eingriffNoetig = false, neueWerte = false,
        neuesteMessungMs = messung?.let { WaagenRegeln.zeitstempel(it) } ?: 0L,
    )

    // ---- Geglückter Abruf ohne neue Messung: nie eine Störung, egal wie alt ----

    @Test fun alteMessungWirdGelesenMitIhremDatum() {
        for (tage in listOf(0L, 7L, 67L, 200L, 400L)) {
            val datum = heute.minusDays(tage)
            val a = WaagenRegeln.auswerten(antwort("r1", profil(datum)), "r1", heute)
            assertTrue("$tage Tage alt muss als Messung gelten", a is WaagenRegeln.Antwort.Messung)
            a as WaagenRegeln.Antwort.Messung
            assertEquals(datum, a.datum)
            assertEquals(82.95, a.werte.getValue(WaagenRegeln.METRIC_WEIGHT), 0.001)
        }
    }

    @Test fun monateOhneNeueMessungErzeugenKeinProblemUndKeineWarnung() {
        for (tage in listOf(7L, 31L, 67L, 120L, 200L, 400L)) {
            val letzte = heute.minusDays(tage)
            val bericht = ApiSyncBericht(jetzt, "Test", listOf(waage(ok = true, messung = letzte)))
            assertTrue("$tage Tage ohne Wiegen darf kein Problem sein", bericht.probleme.isEmpty())
            val kurz = bericht.kurzfassung()
            assertFalse("kein Warnzeichen bei $tage Tagen: $kurz", "⚠" in kurz)
            assertTrue("Messdatum bleibt sichtbar: $kurz", WaagenRegeln.messdatum(WaagenRegeln.zeitstempel(letzte)) in kurz)
            assertNull(WaagenRegeln.veraltetProblem("waage", "Waage", true, letzte, heute, veraltetTage = 2))
            val hinweis = WaagenRegeln.hinweisLetzteMessung(letzte, heute)
            assertNotNull(hinweis)
            assertTrue(hinweis!!.contains(letzte.toString()) && hinweis.contains("keine Störung"))
        }
    }

    @Test fun messdatumOhneUhrzeitUndOhneZeitzonenVersatz() {
        assertEquals("29.09.2026", WaagenRegeln.messdatum(WaagenRegeln.zeitstempel(LocalDate.of(2026, 9, 29))))
    }

    @Test fun zeppOhneJeMessungIstKeinFehler() {
        val a = WaagenRegeln.auswerten(antwort("r2", JSONObject().put("age", 48)), "r2", heute)
        assertTrue(a is WaagenRegeln.Antwort.OhneMessung)
    }

    // ---- Echte technische Fehler: werden erkannt und gemeldet ----

    @Test fun fehlerantwortVonZeppIstStoerungUndWirdWiederholt() {
        val reply = JSONObject().put("jsonrpc", "2.0").put("id", "r3")
            .put("error", JSONObject().put("code", -32603).put("message", "context not ready")).toString()
        val a = WaagenRegeln.auswerten(reply, "r3", heute)
        assertTrue(a is WaagenRegeln.Antwort.Fehler)
        a as WaagenRegeln.Antwort.Fehler
        assertTrue(a.wiederholbar)
        assertEquals("-32603 context not ready", a.zeppGrund)
        // Erst nach allen Versuchen ist es eine gemeldete Störung.
        assertTrue(WaagenRegeln.nochmal(a, 1))
        assertFalse(WaagenRegeln.nochmal(a, WaagenRegeln.VERSUCHE))
    }

    @Test fun keineOderKaputteAntwortIstStoerung() {
        for (reply in listOf(null, "", "kein json", JSONObject().put("jsonrpc", "2.0").put("id", "fremd").toString())) {
            val a = WaagenRegeln.auswerten(reply, "r4", heute)
            assertTrue("„$reply“ muss ein Fehler sein", a is WaagenRegeln.Antwort.Fehler)
        }
    }

    @Test fun abgelehnterExportIstStoerungOhneWiederholung() {
        val reply = JSONObject().put("jsonrpc", "2.0").put("id", "r5").put("result", JSONObject().put("isError", true)).toString()
        val a = WaagenRegeln.auswerten(reply, "r5", heute) as WaagenRegeln.Antwort.Fehler
        assertFalse(a.wiederholbar)
        assertFalse(WaagenRegeln.nochmal(a, 1))
    }

    @Test fun gescheiterterAbrufLandetAlsProblemImBericht() {
        val bericht = ApiSyncBericht(jetzt, "Test", listOf(waage(ok = false, messung = heute.minusDays(67), fehler = "Die Zepp-Schnittstelle ist nicht bereit.")))
        assertEquals(1, bericht.probleme.size)
        assertTrue(bericht.probleme.single().startsWith("Waage (Zepp): Die Zepp-Schnittstelle ist nicht bereit."))
        assertTrue("⚠" in bericht.kurzfassung())
    }

    // ---- Whoop und Oura unverändert ----

    @Test fun whoopUndOuraMeldenVeraltungWeiter() {
        val alt = heute.minusDays(3)
        val whoop = WaagenRegeln.veraltetProblem("whoop", "Whoop", true, alt, heute, veraltetTage = 2)
        val oura = WaagenRegeln.veraltetProblem("oura", "Oura", true, alt, heute, veraltetTage = 2)
        assertEquals(
            "Whoop: Der Abruf klappt, aber Whoop hat seit dem $alt (3 Tage) keine neuen Werte geliefert. Vermutlich wurde das Band nicht mit der Whoop-App abgeglichen: Whoop-App öffnen.",
            whoop,
        )
        assertTrue(oura!!.contains("der Ring"))
        assertNull(WaagenRegeln.veraltetProblem("whoop", "Whoop", true, heute.minusDays(1), heute, veraltetTage = 2))
        assertNull(WaagenRegeln.veraltetProblem("training", "Training", true, heute.minusDays(30), heute, veraltetTage = 2))
    }
}
