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
        // Mehrere Dienste zugleich gestört, Probe nicht gelaufen (Sprachgespräch): instabile Verbindung.
        assertEquals(Ursache.NETZ_INSTABIL, NetzEinordnung.einordnen(gmailTimeout, Lage(nutzbar = true, sonde = null, andereGestoert = 2)))
        // Gelungene Probe schlägt die Zählung (mehrere Funktionen können denselben Anbieter treffen).
        assertEquals(Ursache.ANBIETER, NetzEinordnung.einordnen(gmailTimeout, Lage(nutzbar = true, sonde = true, andereGestoert = 3)))
        // Ohne Probe und ohne Beleg: offen, nie als Netzproblem und nie als „Internet erreichbar“ ausgegeben.
        val offen = NetzEinordnung.einordnen(gmailTimeout, Lage(nutzbar = true, sonde = null, andereGestoert = 1))
        assertEquals(Ursache.UNGEPRUEFT, offen)
        assertFalse(offen.netzbedingt)
    }

    @Test fun kurzzeitigerAbbruchWaehrendDerAufgabe() {
        val abbruch = FolderClosedException(null, "Verbindung zu Gmail abgebrochen")
        assertTrue(NetzEinordnung.transportfehler(abbruch))
        assertTrue(NetzEinordnung.transportfehler(SocketException("Software caused connection abort")))
        assertEquals(Ursache.NETZ_INSTABIL, NetzEinordnung.einordnen(abbruch, Lage(nutzbar = true, abbruchImFenster = true, sonde = true)))
    }

    /** Fehler F1798664570781 (30.12.2026, 22:02:50): VPN-Wechsel trennt den Antwortstream, die Probe danach gelingt schon wieder. */
    @Test fun vomGeraetGetrennteVerbindungIstNetzunterbrechungTrotzGelungenerProbe() {
        val abbruch = SocketException("Software caused connection abort")
        val lernlauf = de.frank.jarvis.auth.CodexAuthException(de.frank.jarvis.auth.AuthErrorKind.NETWORK, "Die Antwort konnte nicht vollständig empfangen werden.", abbruch)
        assertEquals(Ursache.NETZ_GETRENNT, NetzEinordnung.einordnen(lernlauf, stabil))
        assertTrue(Ursache.NETZ_GETRENNT.netzbedingt)
        val ssl = javax.net.ssl.SSLException("Read error: ssl=0x7: I/O error during system call, Software caused connection abort", abbruch)
        assertEquals(Ursache.NETZ_GETRENNT, NetzEinordnung.einordnen(ssl, stabil))
        // Was der Anbieter auslösen kann, bleibt eine Meldung; ein Heimnetz-Gerät zählt nie dazu.
        assertEquals(Ursache.ANBIETER, NetzEinordnung.einordnen(SocketException("Connection reset"), stabil))
        assertEquals(Ursache.ANBIETER, NetzEinordnung.einordnen(java.io.EOFException("unexpected end of stream"), stabil))
        assertFalse(NetzEinordnung.vomGeraetGetrennt(SocketException("Software caused connection abort: /192.168.1.114")))
        assertFalse(NetzEinordnung.vomGeraetGetrennt(IllegalStateException("Software caused connection abort")))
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
        // Die eigene Adresse im Heim-WLAN macht ein Internetziel nicht lokal.
        val openai = SocketTimeoutException("failed to connect to api.openai.com/104.18.7.192 (port 443) from /192.168.178.20 (port 39548) after 10000ms")
        assertFalse(NetzEinordnung.lokalesZiel(openai))
        assertEquals(Ursache.NETZ_FEHLT, NetzEinordnung.einordnen(openai, Lage(nutzbar = false)))
    }

    @Test fun bewussteZurueckstellungOhneInternetIstNetzunterbrechung() {
        val zurueck = KeinInternetException("Kein nutzbares Internet, Whoop-Abruf zurückgestellt.")
        assertTrue(NetzEinordnung.internetTransport(zurueck))
        assertEquals(Ursache.NETZ_FEHLT, NetzEinordnung.einordnen(zurueck, Lage(nutzbar = false)))
    }

    @Test fun stimmenZeitlimitUndVerpackteUrsachenWerdenErkannt() {
        // Edge/Chirp antworten bei schwachem 4G nicht rechtzeitig: wird eingeordnet, nicht pauschal gemeldet.
        val zeitlimit = de.frank.jarvis.speech.SyntheseZeitlimit("Edge hat nicht binnen 12 s geantwortet.")
        assertTrue(NetzEinordnung.internetTransport(zeitlimit))
        assertEquals(Ursache.NETZ_INSTABIL, NetzEinordnung.einordnen(zeitlimit, Lage(nutzbar = true, signalSchwach = true)))
        // Vorlesen kam gar nicht durch: die Ursache des letzten Absatzes reist mit.
        val vorlesen = IllegalStateException("Das Vorlesen kam nicht durch.", UnknownHostException("Unable to resolve host \"speech.platform.bing.com\""))
        assertEquals(Ursache.NETZ_FEHLT, NetzEinordnung.einordnen(vorlesen, Lage(nutzbar = false)))
        // Ohne Ursache bleibt es ein Fehler mit Meldung (nie pauschal unterdrückt).
        assertEquals(Ursache.KEIN_TRANSPORT, NetzEinordnung.einordnen(IllegalStateException("Das Vorlesen kam nicht durch."), Lage(nutzbar = false)))
    }
}
