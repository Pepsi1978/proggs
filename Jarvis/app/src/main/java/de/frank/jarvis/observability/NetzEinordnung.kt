package de.frank.jarvis.observability

/**
 * Eine Aufgabe startet bewusst nicht, weil kein nutzbares Internet da ist ([Netzlage.nutzbar] false). Gilt in der Einordnung als
 * Transportfehler ins Internet: [Logbuch.fehler] trägt sie als Netzunterbrechung ein, ohne Meldung.
 */
class KeinInternetException(nachricht: String = "Kein nutzbares Internet") : java.io.IOException(nachricht)

/**
 * Reine Einordnung einer Verbindungsstörung (ohne Android, darum per Unit-Test prüfbar), genutzt von [Netzlage] und [Logbuch.fehler].
 *
 * Nur ein echter Transportfehler (Zeitüberschreitung, Namensauflösung, Verbindungsabbruch) wird überhaupt eingeordnet. Anmelde-, Rechte-,
 * Konfigurations- und Programmfehler bleiben unangetastet Fehler mit Meldung, ebenso Störungen bei Geräten im Heimnetz (Kaffeemaschine, Lampe,
 * Tenda, Tunnel), denn die hängen nicht am Internet. Als Netzunterbrechung gilt ein Transportfehler nur mit einem Beleg aus der Netzlage;
 * sonst ist der Anbieter gestört und die Meldung bleibt.
 */
object NetzEinordnung {
    enum class Ursache(val text: String, val netzbedingt: Boolean) {
        /** Kein Transportfehler: Anmeldung, Rechte, Konfiguration oder Programm. Bisheriger Weg mit Meldung. */
        KEIN_TRANSPORT("", false),
        /** Transportfehler gegen ein Gerät im Heimnetz oder im Tunnel: hat mit dem Internet nichts zu tun. Bisheriger Weg mit Meldung. */
        LOKALES_GERAET("", false),
        NETZ_FEHLT("Kein nutzbares Internet zum Störungszeitpunkt", true),
        /** Das Gerät selbst hat die offene Verbindung beendet ([vomGeraetGetrennt]), nicht der Anbieter. */
        NETZ_GETRENNT("Laufende Verbindung durch einen Netz- oder VPN-Wechsel am Gerät getrennt", true),
        NETZ_INSTABIL("Instabile oder schwache Internetverbindung zum Störungszeitpunkt", true),
        /** Internet nachweislich erreichbar (Probe gelungen), nur dieser Dienst nicht: echte Störung, Meldung bleibt. */
        ANBIETER("Internet zum Störungszeitpunkt erreichbar, nur dieser Dienst antwortete nicht", false),
        /** Netz vom System bestätigt, Probe aber nicht gelaufen (Sprachgespräch): Ursache offen, Meldung bleibt, ohne etwas zu behaupten. */
        UNGEPRUEFT("Netz vom System als verbunden gemeldet, Internetprobe nicht gelaufen; Ursache offen", false),
    }

    /**
     * Netzlage rund um den Störungszeitpunkt.
     * [nutzbar]: aktives Netz mit Internet, vom System als funktionierend bestätigt (VALIDATED) und nicht gesperrt (etwa Schlafmodus).
     * [abbruchImFenster]: Das Netz war kurz vor oder nach der Störung unbrauchbar (Abbruch, Wechsel, Wiederverbindung).
     * [sonde]: Ergebnis der kurzen Internetprobe an zwei unabhängige Ziele; null = nicht geprüft.
     * [andereGestoert]: Zahl anderer Funktionen mit Transportfehlern kurz davor oder danach.
     * [signalSchwach]: Mobilfunk- oder WLAN-Empfang gemessen schwach.
     * [getrennt]: Die Störung ist eine vom Gerät selbst beendete Verbindung ([vomGeraetGetrennt]).
     */
    data class Lage(
        val nutzbar: Boolean,
        val abbruchImFenster: Boolean = false,
        val sonde: Boolean? = null,
        val andereGestoert: Int = 0,
        val signalSchwach: Boolean = false,
        val getrennt: Boolean = false,
    )

    /** Ab so vielen anderen gleichzeitig gestörten Funktionen gilt die Verbindung als instabil (drei unabhängige Dienste zusammen). */
    const val ANDERE_FUER_INSTABIL = 2

    fun einordnen(fehler: Throwable?, lage: Lage): Ursache = when {
        fehler == null || !transportfehler(fehler) -> Ursache.KEIN_TRANSPORT
        lokalesZiel(fehler) -> Ursache.LOKALES_GERAET
        else -> einordnen(lage.copy(getrennt = lage.getrennt || vomGeraetGetrennt(fehler)))
    }

    /** Transportfehler ins Internet (nicht ins Heimnetz): nur solche ordnet [Netzlage] ein. */
    fun internetTransport(fehler: Throwable): Boolean = transportfehler(fehler) && !lokalesZiel(fehler)

    /** Für einen bereits als Transportfehler ins Internet erkannten Fehler. */
    fun einordnen(lage: Lage): Ursache = when {
        !lage.nutzbar -> Ursache.NETZ_FEHLT
        // Vor der Probe: Die gelingt nach einem Netzwechsel schon wieder und sagt nichts über die getrennte Verbindung.
        lage.getrennt -> Ursache.NETZ_GETRENNT
        lage.abbruchImFenster -> Ursache.NETZ_INSTABIL
        lage.sonde == false -> Ursache.NETZ_FEHLT
        lage.signalSchwach -> Ursache.NETZ_INSTABIL
        // Die gelungene Probe schlägt die Zählung: Mehrere Funktionen können denselben ausgefallenen Anbieter treffen.
        lage.sonde == true -> Ursache.ANBIETER
        lage.andereGestoert >= ANDERE_FUER_INSTABIL -> Ursache.NETZ_INSTABIL
        else -> Ursache.UNGEPRUEFT
    }

    private val TRANSPORT_KLASSEN = setOf(
        "java.net.SocketTimeoutException", "java.net.UnknownHostException", "java.net.ConnectException", "java.net.NoRouteToHostException",
        "java.net.PortUnreachableException", "de.frank.jarvis.observability.KeinInternetException", "java.net.SocketException", "java.io.InterruptedIOException", "java.io.EOFException",
        "javax.mail.FolderClosedException", "javax.mail.StoreClosedException", "com.sun.mail.iap.ConnectionException",
        "com.sun.mail.util.SocketConnectException", "com.sun.mail.util.MailConnectException",
        "android.system.ErrnoException",
    )
    private val TRANSPORT_TEXT = Regex(
        "connection reset|broken pipe|software caused connection abort|network is unreachable|unable to resolve host|failed to connect|" +
            "timed out|timeout|unexpected end of stream|connection closed by peer|connection dropped|read error|write error",
        RegexOption.IGNORE_CASE,
    )
    private val KEIN_TRANSPORT_TEXT = Regex("certificate|trust anchor|handshake_failure|unauthori[sz]ed|forbidden|invalid credentials|authenticat", RegexOption.IGNORE_CASE)

    /** Die Ursachenkette (cause, bei JavaMail auch die Folgeausnahme) ohne Schleifen. */
    fun kette(t: Throwable): List<Throwable> {
        val liste = ArrayList<Throwable>()
        var x: Throwable? = t
        while (x != null && liste.none { it === x } && liste.size < 12) {
            liste += x
            x = x.cause ?: (x as? javax.mail.MessagingException)?.nextException
        }
        return liste
    }

    /** Ist irgendwo in der Kette ein Transportfehler? Anmelde- und Zertifikatsfehler zählen nie dazu. */
    fun transportfehler(t: Throwable): Boolean {
        val k = kette(t)
        if (k.any { it is javax.mail.AuthenticationFailedException || it is javax.net.ssl.SSLPeerUnverifiedException || it is java.security.cert.CertificateException }) return false
        if (k.any { e -> klassen(e).any { it in TRANSPORT_KLASSEN } && !(e is javax.net.ssl.SSLException) }) return true
        // SSL-Fehler nur, wenn sie erkennbar ein Abbruch sind (nie bei Zertifikat- oder Handshake-Ablehnung).
        return k.any { e -> e is javax.net.ssl.SSLException && TRANSPORT_TEXT.containsMatchIn(e.message.orEmpty()) && !KEIN_TRANSPORT_TEXT.containsMatchIn(e.message.orEmpty()) }
    }

    /**
     * Hat das Gerät selbst die offene Verbindung beendet? ECONNABORTED setzt nur der eigene Netzwerkstapel, wenn Android beim Wechsel von Netz
     * oder VPN die alten Verbindungen schließt; ein Anbieter kann es nicht auslösen (er erzeugt „connection reset“, Streamende oder Zeitüberschreitung).
     */
    fun vomGeraetGetrennt(t: Throwable): Boolean = internetTransport(t) && kette(t).any { GETRENNT_TEXT.containsMatchIn(it.message.orEmpty()) }

    private val GETRENNT_TEXT = Regex("software caused connection abort|ECONNABORTED", RegexOption.IGNORE_CASE)

    private fun klassen(e: Throwable): Sequence<String> = generateSequence<Class<*>>(e.javaClass) { it.superclass }.map { it.name }

    private val LOKAL = Regex(
        "(^|[^0-9.])(10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|192\\.168\\.\\d{1,3}\\.\\d{1,3}|172\\.(1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3}|127\\.0\\.0\\.1)([^0-9]|$)|" +
            "localhost|\\.lan\\b|\\.local\\b|fritz\\.box|tendawifi",
        RegexOption.IGNORE_CASE,
    )

    /** Die eigene Adresse des Geräts („… from /192.168.178.20 (port 39548)“) ist nie das Ziel. */
    private val EIGENE_ADRESSE = Regex("\\bfrom\\s+/?[0-9a-fA-F:.%\\w-]+(\\s*\\(port\\s*\\d+\\))?", RegexOption.IGNORE_CASE)

    /** Ziel im Heimnetz oder Tunnel (private Adresse, .lan, .local …): steht in den Ausnahmetexten der Kette, ohne die eigene Adresse. */
    fun lokalesZiel(t: Throwable): Boolean = kette(t).any { LOKAL.containsMatchIn(it.message.orEmpty().replace(EIGENE_ADRESSE, " ")) }
}
