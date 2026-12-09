package de.frank.jarvis.observability

import de.frank.jarvis.observability.NetzEinordnung.Lage
import de.frank.jarvis.observability.NetzEinordnung.Ursache
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.mail.AuthenticationFailedException
import javax.mail.FolderClosedException
import javax.mail.MessagingException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Die Fälle aus dem Auftrag 2VT5A (09.12.2026) gegen die reine Einordnung, mit vorgegebener Netzlage. */
class NetzEinordnungTest {
    /** Wie am 09.12.2026 um 11:48:45: JavaMail meldet „Read timed out“ mit der Socket-Zeitüberschreitung als Folgeausnahme. */
    private val gmailTimeout = MessagingException("Read timed out", SocketTimeoutException("Read timed out"))
    private val stabil = Lage(nutzbar = true, sonde = true)

    @Test fun stabilesInternetMitAusfallEinesAnbietersBleibtMeldung() {
        assertEquals(Ursache.ANBIETER, NetzEinordnung.einordnen(gmailTimeout, stabil))
        assertFalse(Ursache.ANBIETER.netzbedingt)
    }

    @Test fun vollstaendigOfflineIstNetzunterbrechung() {
        val u = NetzEinordnung.einordnen(UnknownHostException("Unable to resolve host \"imap.gmail.com\": No address associated with hostname"), Lage(nutzbar = false))
        assertEquals(Ursache.NETZ_FEHLT, u)
        assertTrue(u.netzbedingt)
    }

    @Test fun verbundenOhneInternetzugangErkenntDieProbe() {
        assertEquals(Ursache.NETZ_FEHLT, NetzEinordnung.einordnen(gmailTimeout, Lage(nutzbar = true, sonde = false)))
    }

    @Test fun schwacheVerbindungIstInstabil() {
        assertEquals(Ursache.NETZ_INSTABIL, NetzEinordnung.einordnen(gmailTimeout, Lage(nutzbar = true, sonde = true, signalSchwach = true)))
        // Mehrere unabhängige Dienste zugleich gestört (Gmail, Google, Anthropic): instabile Verbindung, auch wenn die Probe einmal durchkam.
        assertEquals(Ursache.NETZ_INSTABIL, NetzEinordnung.einordnen(gmailTimeout, Lage(nutzbar = true, sonde = true, andereGestoert = 2)))
        // Nur ein weiterer Dienst reicht nicht als Beleg: unklare Ursache wird nicht als Netzproblem ausgegeben.
        assertEquals(Ursache.ANBIETER, NetzEinordnung.einordnen(gmailTimeout, Lage(nutzbar = true, sonde = true, andereGestoert = 1)))
    }

    @Test fun kurzzeitigerAbbruchWaehrendDerAufgabe() {
        val abbruch = FolderClosedException(null, "Verbindung zu Gmail abgebrochen")
        assertTrue(NetzEinordnung.transportfehler(abbruch))
        assertTrue(NetzEinordnung.transportfehler(SocketException("Software caused connection abort")))
        assertEquals(Ursache.NETZ_INSTABIL, NetzEinordnung.einordnen(abbruch, Lage(nutzbar = true, abbruchImFenster = true, sonde = true)))
    }

    @Test fun eingepackteUrsacheWirdErkannt() {
        val codex = IOException("Codex Cloud nicht erreichbar: timeout", ConnectException("Failed to connect to chatgpt.com/104.18.32.47:443"))
        assertTrue(NetzEinordnung.internetTransport(codex))
    }

    @Test fun ungueltigeAnmeldungBleibtFehlerAuchOhneNetz() {
        val anmeldung = AuthenticationFailedException("[AUTHENTICATIONFAILED] Invalid credentials (Failure)")
        assertEquals(Ursache.KEIN_TRANSPORT, NetzEinordnung.einordnen(anmeldung, Lage(nutzbar = false)))
        assertEquals(Ursache.KEIN_TRANSPORT, NetzEinordnung.einordnen(IOException("HTTP 401 Unauthorized"), Lage(nutzbar = false)))
    }

    @Test fun programmfehlerBleibtFehlerAuchOhneNetz() {
        assertEquals(Ursache.KEIN_TRANSPORT, NetzEinordnung.einordnen(NullPointerException("x"), Lage(nutzbar = false)))
        assertEquals(Ursache.KEIN_TRANSPORT, NetzEinordnung.einordnen(IllegalStateException("Gmail-Ordner nicht gefunden"), Lage(nutzbar = false)))
        assertEquals(Ursache.KEIN_TRANSPORT, NetzEinordnung.einordnen(null, Lage(nutzbar = false)))
    }

    @Test fun zertifikatsfehlerIstKeinNetzproblem() {
        assertFalse(NetzEinordnung.transportfehler(SSLHandshakeException("java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.")))
    }

    @Test fun heimnetzGeraeteZaehlenNieAlsInternetausfall() {
        val kaffee = ConnectException("failed to connect to /192.168.1.114 (port 80) from /192.168.1.20 (port 41234) after 5000ms")
        assertEquals(Ursache.LOKALES_GERAET, NetzEinordnung.einordnen(kaffee, Lage(nutzbar = false)))
        assertEquals(Ursache.LOKALES_GERAET, NetzEinordnung.einordnen(SocketTimeoutException("connect to 10.8.0.1:8090 timed out"), Lage(nutzbar = false)))
        assertFalse(NetzEinordnung.lokalesZiel(UnknownHostException("Unable to resolve host \"imap.gmail.com\"")))
    }
}
