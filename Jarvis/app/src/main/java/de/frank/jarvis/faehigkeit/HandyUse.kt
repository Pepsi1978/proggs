package de.frank.jarvis.faehigkeit

/**
 * Skill `handy-use`: Die CLI bedient das Handy über adb. Jarvis gibt ihr Aufgaben auf dem Handy weiter, die seine eigenen Werkzeuge
 * nicht können, vor allem Einstellungen, die Frank nicht findet (Franks Wunsch vom 02.11.2026). Die Cloud erreicht das Handy nicht,
 * darum gehen solche Aufträge nur an einen Rechner. Rein und ohne Android (HandyUseTest).
 */
object HandyUse {
    const val EINSTIEG = "Nutze den Skill handy-use:"

    const val HINWEIS = "HANDY-USE: Die CLI kann mit dem Skill handy-use Franks Handy bedienen: Bildschirm lesen, tippen, Einstellungen finden, prüfen und setzen. " +
        "Sucht Frank eine Einstellung auf dem Handy außerhalb von Jarvis (Android, Samsung, eine andere App), weiß er nicht, wo oder wie sie stehen muss, " +
        "oder soll etwas auf dem Handy nachgesehen oder geprüft werden, was deine Werkzeuge nicht können, dann übergib das mit programmieren, ohne app und ohne Rückfrage. " +
        "Der Auftrag beginnt mit „$EINSTIEG“ und nennt, was zu finden oder zu prüfen ist, welcher Zustand richtig wäre und ob die CLI ihn setzen soll. Setzen nur, wenn Frank es will; " +
        "sonst findet und meldet sie nur. Das ist die einzige Ausnahme von „keine Lösungswege“. Jarvis' eigene Einstellungen bleiben beim Werkzeug einstellungen, und Termine, Aufgaben und Mails bei deinen Werkzeugen. " +
        "Nie für Banking, PIN, Passwörter oder Codes. Handy-Use läuft nur am Mac, am Windows-PC, am Power-PC und auf dem Hostinger-Server, nicht in der Cloud."

    const val KEIN_RECHNER = "Der Handy-Use-Auftrag ist nicht gestartet: Kein Rechner (Mac, Windows-PC, Power-PC, Hostinger-Server) nimmt ihn gerade an, und die Cloud erreicht das Handy nicht."

    /** Aufträge aus dem Drucker-Skill an den CAD Skill: Sie brauchen PrusaSlicer, also einen von Franks Rechnern. */
    private val DRUCKER = Regex("DRUCKER-ID: ?[A-Za-z0-9]{6,}")
    fun druckerAuftrag(auftrag: String): Boolean = DRUCKER.containsMatchIn(auftrag)

    /** Der Rechner, den Frank beim Abschicken im Drucker-Skill gewählt hat (mac, windows, power); leer ohne Angabe. */
    private val ZIELRECHNER = Regex("(?m)^ZIELRECHNER: (mac|windows|power)(?!\\p{L})")
    fun zielrechner(auftrag: String): String = if (druckerAuftrag(auftrag)) ZIELRECHNER.find(auftrag)?.groupValues?.get(1).orEmpty() else ""

    /** Nennt Frank später einen anderen Rechner („dann nimm den Mac“), ersetzt er die Wahl im Auftragstext. */
    fun umgelenkt(auftrag: String, ziel: String): String =
        if (ziel in listOf("mac", "windows", "power") && zielrechner(auftrag).isNotEmpty()) ZIELRECHNER.replaceFirst(auftrag, "ZIELRECHNER: $ziel") else auftrag

    private const val DRUCKER_KEIN_RECHNER = "Der Auftrag an den CAD Skill ist nicht gestartet: Kein Rechner mit PrusaSlicer (Mac, Windows-PC, Power-PC) nimmt ihn gerade an. In der Cloud gibt es keinen PrusaSlicer."

    /** Der Auftrag läuft nur an einem Rechner (Handy-Use oder CAD Skill), nie in der Cloud. */
    fun nurRechner(auftrag: String): Boolean = verlangt(auftrag) || druckerAuftrag(auftrag)
    fun keinRechner(auftrag: String): String = if (!verlangt(auftrag) && druckerAuftrag(auftrag)) DRUCKER_KEIN_RECHNER else KEIN_RECHNER
    fun nichtInCloud(auftrag: String): String = if (!verlangt(auftrag) && druckerAuftrag(auftrag)) DRUCKER_KEIN_RECHNER else NICHT_IN_CLOUD

    const val NICHT_IN_CLOUD = "Der Handy-Use-Auftrag ist nicht gestartet: Die Cloud erreicht das Handy nicht. Er läuft nur am Mac, am Windows-PC, am Power-PC oder auf dem Hostinger-Server."

    /**
     * Soll der Auftrag das Handy bedienen? Der Name allein genügt nicht: „Ändere im Skill handy-use die Wartezeit“ ist normale
     * Programmierarbeit und darf in die Cloud.
     */
    // \p{L} statt \b: \b behandelt „ü“ je nach Regex-Maschine (JVM, Android) verschieden.
    private val BEDIENEN = Regex("(?i)(?<!\\p{L})(nutze|nimm|benutze|verwende|mit|über|per)(?!\\p{L})[^.;:\\n]{0,30}(?<!\\p{L})handy[- ]?use(?!\\p{L}|-\\p{L})")

    fun verlangt(auftrag: String): Boolean = BEDIENEN.containsMatchIn(auftrag)
}
