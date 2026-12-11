package de.frank.jarvis.faehigkeit

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Regression zum 401 bei „Repo lesen“ (11.12.2026): Schlüssel bereinigen, Fehler weiterhin richtig einordnen. Die Testschlüssel sind bewusst keine echten Token. */
class GithubAbfrageTest {
    private lateinit var server: MockWebServer
    private val client = OkHttpClient.Builder().readTimeout(2, TimeUnit.SECONDS).build()
    private val basis get() = server.url("").toString().trimEnd('/')

    // Form wie ein klassischer bzw. fein granularer Schlüssel, aber erkennbar Attrappen.
    private val klassisch = "ghp_" + "TESTWERT".repeat(5)
    private val fein = "github_pat_" + "TEST_WERT_".repeat(6)

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun ende() { server.shutdown() }

    private fun abfrage(token: String) = GithubAbfrage.abfragen(client, "/repos/a/b/contents", token, basis = basis)

    @Test fun bereinigtBeiwerkAusDerZwischenablage() {
        val erwartet = klassisch
        listOf(
            erwartet, " $erwartet\n", "\"$erwartet\"", "„$erwartet“", "Bearer $erwartet", "token $erwartet", "Authorization: Bearer $erwartet",
            "​$erwartet﻿", "${erwartet.take(10)}\n${erwartet.drop(10)}", " $erwartet ",
        ).forEach { assertEquals("Eingabe: ${it.length} Zeichen", erwartet, GithubAbfrage.schluessel(it)) }
        assertEquals(fein, GithubAbfrage.schluessel("  'Bearer $fein'  "))
        assertEquals("", GithubAbfrage.schluessel("  \n "))
    }

    @Test fun erkenntDieFormEchterSchluessel() {
        assertTrue(GithubAbfrage.formPasst(klassisch))
        assertTrue(GithubAbfrage.formPasst(fein))
        assertFalse(GithubAbfrage.formPasst("ghp_kurz"))
        assertFalse(GithubAbfrage.formPasst("mein-passwort"))
    }

    @Test fun sendetBereinigtenSchluesselAlsBearer() {
        server.enqueue(MockResponse().setBody("[]"))
        assertEquals("[]", abfrage("Bearer \"$klassisch\"\n"))
        val anfrage = server.takeRequest()
        assertEquals("Bearer $klassisch", anfrage.getHeader("Authorization"))
        assertEquals("GET", anfrage.method)
    }

    @Test fun ohneSchluesselKeinAuthorizationKopf() {
        server.enqueue(MockResponse().setBody("{}"))
        abfrage("  ")
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun abgelehnterSchluesselBleibtUngueltigOderAbgelaufen() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"message\":\"Bad credentials\"}"))
        val f = fehler { abfrage(klassisch) }
        assertEquals(401, f.code)
        assertTrue(f.message!!.startsWith(GithubAbfrage.UNGUELTIG))
        assertTrue(f.message!!.contains("GitHub: Bad credentials"))
        assertFalse("Form passt, also kein Formhinweis", f.message!!.contains("nicht die Form"))
        assertFalse(f.message!!.contains(klassisch))
    }

    @Test fun abgelehnterWertOhneSchluesselformBekommtHinweis() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"message\":\"Bad credentials\"}"))
        val f = fehler { abfrage("ghp_abgeschnitten") }
        assertTrue(f.message!!.startsWith(GithubAbfrage.UNGUELTIG))
        assertTrue(f.message!!.contains("nicht die Form eines GitHub-Schlüssels"))
        assertFalse(f.message!!.contains("ghp_abgeschnitten"))
    }

    @Test fun nichtSendbareZeichenWerdenAlsSchluesselfehlerGemeldetOhneWert() {
        val f = fehler { abfrage("ghp_ä€wert") }
        assertEquals(0, f.code)
        assertEquals(GithubAbfrage.NICHT_SENDBAR, f.message)
        assertEquals("nichts gesendet", 0, server.requestCount)
    }

    @Test fun abfragegrenzeBerechtigungUndNichtGefundenWieBisher() {
        server.enqueue(MockResponse().setResponseCode(403).addHeader("x-ratelimit-remaining", "0").setBody("{}"))
        assertTrue(fehler { abfrage(klassisch) }.message!!.startsWith("Die Abfragegrenze von GitHub ist erreicht. In einigen Minuten"))
        server.enqueue(MockResponse().setResponseCode(403).addHeader("x-ratelimit-remaining", "0").setBody("{}"))
        assertTrue(fehler { abfrage("") }.message!!.contains("ohne Schlüssel 60 Abfragen"))
        server.enqueue(MockResponse().setResponseCode(403).setBody("{\"message\":\"Resource not accessible by personal access token\"}"))
        assertEquals("GitHub verweigert das; dem Schlüssel fehlt vermutlich die Berechtigung (Resource not accessible by personal access token).", fehler { abfrage(klassisch) }.message)
        server.enqueue(MockResponse().setResponseCode(404).setBody("{\"message\":\"Not Found\"}"))
        assertEquals("Auf GitHub nicht gefunden (Pfad oder Zweig prüfen).", fehler { abfrage(klassisch) }.message)
        server.enqueue(MockResponse().setResponseCode(502).setBody("{\"message\":\"Server Error\"}"))
        assertEquals("GitHub meldet Fehler 502: Server Error", fehler { abfrage(klassisch) }.message)
    }

    @Test fun verbindungsabbruchBleibtNetzfehler() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        try { abfrage(klassisch); fail("IOException erwartet") } catch (e: IOException) { /* zentral als Netzunterbrechung eingeordnet */ }
    }

    private fun fehler(block: () -> Unit): GithubAbfrage.GithubFehler =
        try { block(); fail("GithubFehler erwartet"); throw IllegalStateException() } catch (f: GithubAbfrage.GithubFehler) { f }
}
