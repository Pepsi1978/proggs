package de.frank.jarvis.faehigkeit

import de.frank.jarvis.ablage.AgentenKontext
import de.frank.jarvis.auth.codexFenster
import de.frank.jarvis.faehigkeit.KontingenteFaehigkeit.Anbieter
import de.frank.jarvis.faehigkeit.KontingenteFaehigkeit.Limit
import de.frank.jarvis.faehigkeit.KontingenteFaehigkeit.Stand
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KontingenteGenauigkeitTest {
    private fun claude(felder: String) = KontingenteFaehigkeit.claudeLimits(
        JSONObject("""{"five_hour":null,"seven_day":{$felder}}"""),
    )

    @Test fun genauesFeldHatVorrangAuchBeiNullProzent() {
        val l = claude(""""utilization":35,"utilization_precise":34.125""").single()
        assertEquals(34.125, l.genutzt, 0.0)
        assertEquals("34,13 %", l.anteil(0))
        assertEquals("65,87 %", l.anteil(0, rest = true))
        assertEquals(65.875, l.uebrigJetzt(0), 0.0)
        assertEquals("34,1 Prozent", l.anteil(0, vorlesen = true))
        assertEquals("0,00 %", claude(""""utilization":1,"utilization_precise":0""").single().anteil(0))
        assertEquals("35 %", claude(""""utilization":35,"utilization_precise":null""").single().anteil(0))
        assertEquals("34,10 %", claude(""""utilization":34.1""").single().anteil(0))
        assertTrue(l.resetSatz(0).contains("unbekannt"))
    }

    @Test fun fehlendeUndUngueltigeProzentSindKeinNullverbrauch() {
        assertTrue(claude("").isEmpty())
        assertTrue(claude(""""utilization":null""").isEmpty())
        assertTrue(claude(""""utilization":-1""").isEmpty())
        assertTrue(codexFenster(JSONObject()).isEmpty())
        assertNull(KontingenteFaehigkeit.limitAusJson(JSONObject("""{"name":"Woche","fenster":604800,"reset":0}""")))
        assertNull(KontingenteFaehigkeit.limitAusJson(null))
    }

    @Test fun ueberzogenesLimitBleibtAlsAufgebrauchtSichtbar() {
        val l = claude(""""utilization":104,"utilization_precise":103.7""").single()
        assertEquals("100,00 %", l.anteil(0))
        assertEquals("0,00 %", l.anteil(0, rest = true))
        val w = codexFenster(JSONObject("""{"rate_limit":{"primary_window":{"used_percent":101,"limit_window_seconds":604800}}}""")).single()
        assertEquals(100.0, w.genutzt, 0.0)
        val alt = JSONObject("""{"name":"Woche","genutzt":104.0,"fenster":604800,"reset":5000,"gelesen":1000}""")
        assertEquals("100 %", KontingenteFaehigkeit.limitAusJson(alt, ausSpeicher = true)!!.anteil(2000))
        assertNull(KontingenteFaehigkeit.limitAusJson(alt))
    }

    @Test fun fastLeeresLimitHeisstNichtSchonHundertProzent() {
        val l = Limit("Woche", 99.97, 100000L, 101000L, 51000L)
        assertEquals("99,9 Prozent", l.anteil(51000, vorlesen = true))
        assertEquals("0,1 Prozent", l.anteil(51000, rest = true, vorlesen = true))
        assertEquals("99,97 %", l.anteil(51000))
        assertTrue(l.tempoText(51000).contains("leer"))
        assertEquals("99,99 %", Limit("Woche", 99.998, 100000L, 0L).anteil(0))
        assertEquals("0,01 %", Limit("Woche", 99.998, 100000L, 0L).anteil(0, rest = true))
        assertEquals("100 Prozent", Limit("Woche", 100.0, 100000L, 0L, genau = true).anteil(0, vorlesen = true))
        assertEquals("100,00 %", Limit("Woche", 100.0, 100000L, 0L, genau = true).anteil(0))
    }

    @Test fun vorleseformatNurImSprachgespraechSelbst() {
        fun g(gewuenscht: Boolean, sprache: Boolean, k: AgentenKontext?) = KontingenteFaehigkeit.gesprochen(gewuenscht, sprache, k)
        assertFalse(g(false, true, null)) // Gesamtbild, Plugin
        assertTrue(g(false, true, AgentenKontext(null, false))) // Jarvis' eigenes Gespräch
        assertFalse(g(false, true, AgentenKontext("Recherche", true))) // Hintergrundagent
        assertFalse(g(false, false, AgentenKontext(null, false))) // getippter Chat
        assertTrue(g(true, false, null))
    }

    @Test fun winzigerVerbrauchOhneExponentialzahl() {
        val l = KontingenteFaehigkeit.limitAusJson(JSONObject("""{"name":"Woche","remaining_fraction":0.9999999,"fenster":604800,"reset":0}"""))!!
        assertEquals("0,00 %", l.anteil(0))
        assertEquals("100,00 %", l.anteil(0, rest = true))
    }

    @Test fun codexLiestBeideFensterOhneRundungOderErfundeneWoche() {
        val j = JSONObject("""{"rate_limit":{
            "primary_window":{"used_percent":35.0,"limit_window_seconds":604800,"reset_at":5000},
            "secondary_window":{"limit_window_seconds":18000,"reset_at":3000}}}""")
        val w = codexFenster(j).single()
        assertEquals("35 %", Limit("Woche", w.genutzt, w.sekunden, w.reset).anteil(0))
        j.getJSONObject("rate_limit").getJSONObject("secondary_window").put("used_percent", 0.375)
        assertEquals(0.375, codexFenster(j).last().genutzt, 0.0)
        j.getJSONObject("rate_limit").getJSONObject("primary_window").remove("limit_window_seconds")
        assertEquals(18000L, codexFenster(j).single().sekunden)
    }

    @Test fun exakterVergleichVorDerAnzeigerundung() {
        val l = Limit("Woche", 50.004, 100000L, 101000L, 51000L)
        assertEquals("50,00 %", l.anteil(51000))
        assertEquals(100.008, l.hochrechnung(55000)!!, 1e-10)
        assertTrue(l.zuSchnell(55000))
        assertTrue(l.leerAm(55000)!! < l.reset)
        val knapp = Limit("Woche", 49.982, 100000L, 101000L, 51000L)
        assertFalse(knapp.zuSchnell(55000))
        assertTrue(knapp.tempoText(55000).contains("etwa 99 %"))
        assertEquals("0,00 %", l.anteil(l.reset))
        assertNull(l.hochrechnung(l.reset))
    }

    @Test fun geminiUndAlterSpeicherBrauchenNurDenKommawert() {
        val j = JSONObject("""{"name":"Woche","genutzt":37.456,"fenster":604800,"reset":0}""")
        val l = KontingenteFaehigkeit.limitAusJson(j)!!
        assertEquals("37,46 %", l.anteil(0))
        assertEquals("62,54 %", l.anteil(0, rest = true))
        assertEquals("37,5 Prozent", l.anteil(0, vorlesen = true))
        assertEquals("37,46 %", KontingenteFaehigkeit.limitAusJson(j, ausSpeicher = true)!!.anteil(0))
    }

    @Test fun schaetzungBleibtInSpeicherTextJsonUndSpracheGekennzeichnet() {
        val l = Limit("Woche", 21.67, 604800, 0, geschaetzt = true)
        val neu = KontingenteFaehigkeit.limitAusJson(l.json(), ausSpeicher = true)!!
        assertEquals(l.gelesen, neu.gelesen)
        val s = Stand(listOf(Anbieter("gemini", "Gemini", "", listOf(neu), null, false, 0)), 0)
        assertTrue(s.text().contains("≈21,67 % (geschätzt)"))
        assertTrue(s.text().contains("≈78,33 % (geschätzt)"))
        assertTrue(s.text(true).contains("geschätzt 21,7 Prozent"))
        assertFalse(s.text(true).contains("≈"))
        val json = s.alsJson().getJSONArray("anbieter").getJSONObject(0).getJSONArray("limits").getJSONObject(0)
        assertTrue(json.getBoolean("geschaetzt"))
        assertFalse(json.getBoolean("genau"))
        assertEquals(21.67, json.getDouble("genutzt"), 0.0)
        assertEquals(neu.anteil(0), json.getString("genutztText"))
        assertEquals("0 %", Limit("Woche", 10.0, 100, 120, geschaetzt = true).anteil(120))
    }

    @Test fun geminiLimitsMitRemainingFractionUndGenau() {
        val antwort = JSONObject("""{"limits":[
            {"name":"Gemini-Modelle: Wochenlimit","genutzt":27.097386,"remaining_fraction":0.7290261387825012,"genau":true,"fenster":604800,"reset":1798552310},
            {"name":"Gemini-Modelle: 5-Stunden-Limit","genutzt":1.191533,"remaining_fraction":0.9880846738815308,"genau":true,"fenster":18000,"reset":1798562268},
            {"name":"Claude und GPT: Wochenlimit","genutzt":0.0,"remaining_fraction":1.0,"genau":true,"fenster":604800,"reset":0}
        ]}""")
        val limits = KontingenteFaehigkeit.geminiLimits(antwort)
        assertEquals(3, limits.size)
        assertEquals("27,10 %", limits[0].anteil(0))
        assertEquals("72,90 %", limits[0].anteil(0, rest = true))
        assertEquals("27,1 Prozent", limits[0].anteil(0, vorlesen = true))
        assertEquals("1,19 %", limits[1].anteil(0))
        assertEquals("98,81 %", limits[1].anteil(0, rest = true))
        assertEquals("0,00 %", limits[2].anteil(0))
        assertEquals("100,00 %", limits[2].anteil(0, rest = true))
        assertTrue(limits[2].resetSatz(0).contains("beginnt mit der nächsten Nutzung"))
        // Speicher-Rundreise erhält genau=true auch bei exakten 0,00 %
        val geladen = KontingenteFaehigkeit.limitAusJson(limits[2].json(), ausSpeicher = true)!!
        assertEquals("0,00 %", geladen.anteil(0))
    }

    @Test fun geminiLimitsRueckfallOhneGenauUndMitExakterDezimalrechnung() {
        val antwort = JSONObject("""{"limits":[
            {"name":"Gemini-Modelle: Wochenlimit","genutzt":27.0,"fenster":604800,"reset":1798552310},
            {"name":"Gemini-Modelle: 5-Stunden-Limit","remaining_fraction":0.99,"fenster":18000,"reset":1798562268},
            {"name":"Ungueltig","remaining_fraction":1.5,"genutzt":150.0,"fenster":18000,"reset":1}
        ]}""")
        val limits = KontingenteFaehigkeit.geminiLimits(antwort)
        assertEquals(2, limits.size)
        assertEquals("27 %", limits[0].anteil(0))
        assertEquals(1.0, limits[1].genutzt, 0.0)
        assertEquals("1,00 %", limits[1].anteil(0))
        assertEquals("99,00 %", limits[1].anteil(0, rest = true))
    }
}
