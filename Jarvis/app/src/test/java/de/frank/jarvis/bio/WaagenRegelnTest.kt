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
            val hinweis = WaagenRegeln.hinweisLetzteMessung(letzte, heute, abrufOk = true)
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

    @Test fun hinweisNachStoerungOhneEntwarnungUndMitEinzahl() {
        assertEquals("Waage: letzte Messung vom 2026-09-29 (67 Tage her).", WaagenRegeln.hinweisLetzteMessung(LocalDate.of(2026, 9, 29), heute, abrufOk = false))
        assertEquals("Waage: letzte Messung vom 2026-12-04 (1 Tag her), normal, keine Störung.", WaagenRegeln.hinweisLetzteMessung(heute.minusDays(1), heute, abrufOk = true))
        assertNull(WaagenRegeln.hinweisLetzteMessung(heute, heute, abrufOk = true))
    }

    // ---- Echte technische Fehler: werden erkannt und gemeldet ----

    @Test fun zeppOhneMessungTrotzFruehererWerteIstStoerung() {
        val a = WaagenRegeln.auswerten(antwort("r6", JSONObject().put("age", 48)), "r6", heute, hatSchonMessungen = true)
        assertTrue(a is WaagenRegeln.Antwort.Fehler)
        assertFalse((a as WaagenRegeln.Antwort.Fehler).wiederholbar)
    }

    @Test fun unbekannteMethodeIstDauerhafteStoerung() {
        val reply = JSONObject().put("jsonrpc", "2.0").put("id", "r7").put("error", JSONObject().put("code", -32601).put("message", "Method not found")).toString()
        val a = WaagenRegeln.auswerten(reply, "r7", heute) as WaagenRegeln.Antwort.Fehler
        assertFalse(a.wiederholbar)
        assertFalse(a.text.contains("Zepp öffnen"))
    }

    @Test fun zeitueberschreitungWirdNichtWiederholtUndGemeldet() {
        val a = WaagenRegeln.auswerten(null, "r8", heute) as WaagenRegeln.Antwort.Fehler
        assertTrue(WaagenRegeln.nochmal(a, 1, zeitUeberschritten = false))
        assertFalse(WaagenRegeln.nochmal(a, 1, zeitUeberschritten = true))
    }

    @Test fun zeppTextWirdGesaeubert() {
        val reply = JSONObject().put("jsonrpc", "2.0").put("id", "r9").put("error", JSONObject().put("code", -32603).put("message", "nicht\nbereit <script>\"x\"")).toString()
        val a = WaagenRegeln.auswerten(reply, "r9", heute) as WaagenRegeln.Antwort.Fehler
        assertEquals("-32603 nicht bereit script x", a.zeppGrund)
    }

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

    // ---- 2026-12-10: „callTool was null“ = Zepps Export-Client fehlt, nur Öffnen von Zepp hilft ----

    /** Zepps echte Antwort vom 10.12.2026, 09:00 (Zepp 10.11.2.). */
    private fun clientFehlt(id: String) = JSONObject().put("jsonrpc", "2.0").put("id", id)
        .put("error", JSONObject().put("code", -32000).put("message", "Internal error, callTool was null")).toString()

    @Test fun fehlenderExportClientVerlangtOeffnenStattWarten() {
        val a = WaagenRegeln.auswerten(clientFehlt("c1"), "c1", heute) as WaagenRegeln.Antwort.Fehler
        assertTrue(a.zeppOeffnen)
        // Warten hilft hier nicht (am Gerät 50 s ohne Besserung): kein blindes Wiederholen.
        assertFalse(a.wiederholbar)
        assertFalse(WaagenRegeln.nochmal(a, 1))
        // Meldungstext und Zepp-Grund bleiben wie bisher, damit Fehlermelder und Logbuch dasselbe sehen.
        assertEquals("Die Zepp-Schnittstelle ist nicht bereit. Zepp öffnen und erneut aktualisieren.", a.text)
        assertEquals("-32000 Internal error, callTool was null", a.zeppGrund)
    }

    @Test fun andereInterneFehlerBleibenWiederholbarOhneOeffnen() {
        val reply = JSONObject().put("jsonrpc", "2.0").put("id", "c2")
            .put("error", JSONObject().put("code", -32000).put("message", "JSONRPCError(code=InternalError, message=Tool not found: getProfile)")).toString()
        val a = WaagenRegeln.auswerten(reply, "c2", heute) as WaagenRegeln.Antwort.Fehler
        assertFalse(a.zeppOeffnen)
        assertTrue(a.wiederholbar)
    }

    @Test fun nachDemOeffnenGiltDieNormaleAuswertung() {
        // Steht der Client wieder, liefert dieselbe Anfrage die Messung: kein Fehler, echtes Messdatum.
        val a = WaagenRegeln.auswerten(antwort("c3", profil(heute.minusDays(72))), "c3", heute)
        assertTrue(a is WaagenRegeln.Antwort.Messung)
        assertEquals(heute.minusDays(72), (a as WaagenRegeln.Antwort.Messung).datum)
    }

    @Test fun zeppWirdNurOhneGespraechUndTelefonatUndNurEinmalGeoeffnet() {
        assertNull(WaagenRegeln.oeffnenErlaubt(schonGeoeffnet = false, gespraech = false, telefonat = false, rueckwegBekannt = true))
        // Der Live-Sprachmodus hat Vorrang: nie eine fremde App nach vorn holen, Fehler bleibt gemeldet.
        assertNotNull(WaagenRegeln.oeffnenErlaubt(schonGeoeffnet = false, gespraech = true, telefonat = false, rueckwegBekannt = true))
        assertNotNull(WaagenRegeln.oeffnenErlaubt(schonGeoeffnet = false, gespraech = false, telefonat = true, rueckwegBekannt = true))
        assertNotNull(WaagenRegeln.oeffnenErlaubt(schonGeoeffnet = true, gespraech = false, telefonat = false, rueckwegBekannt = true))
        assertNotNull(WaagenRegeln.oeffnenErlaubt(schonGeoeffnet = false, gespraech = false, telefonat = false, rueckwegBekannt = false))
        assertTrue(WaagenRegeln.oeffnenErlaubt(false, gespraech = true, telefonat = true, rueckwegBekannt = true)!!.contains("Gespräch"))
    }

    @Test fun nichtGeoeffneterClientBleibtGemeldeteStoerung() {
        val bericht = ApiSyncBericht(jetzt, "Test", listOf(waage(ok = false, messung = heute.minusDays(72),
            fehler = "Die Zepp-Schnittstelle ist nicht bereit. Zepp öffnen und erneut aktualisieren. (Zepp nicht automatisch geöffnet, weil ein Gespräch mit Jarvis läuft)")))
        assertEquals(1, bericht.probleme.size)
        assertTrue("⚠" in bericht.kurzfassung())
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
