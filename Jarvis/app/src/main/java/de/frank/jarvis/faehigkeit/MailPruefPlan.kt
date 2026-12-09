package de.frank.jarvis.faehigkeit

import org.json.JSONObject

/**
 * Reine Entscheidungen der Prüfung „Wichtige E-Mails“ (ohne Android, per Unit-Test geprüft): wann sie läuft, wann sie nach einer
 * Netzunterbrechung nachholt, wie ein gescheiterter Lauf den Bestand behandelt und wann eine nicht eingestufte Mail als erledigt gilt.
 */
internal object MailPruefPlan {
    const val AUTO_ABSTAND_MS = 3 * 3_600_000L
    const val FEHLER_ABSTAND_MS = 30 * 60_000L
    /** Nach einer Netzunterbrechung frühestens so lange nach dem letzten Versuch nachholen (schont Akku und Daten bei Wackelnetz). */
    const val NETZ_NACHHOL_MIN_MS = 2 * 60_000L
    /** So viele Antworten des Modells ohne brauchbares Urteil, dann gilt die Mail als unwichtig (sie hält den Bestand sonst ewig im Fehler). */
    const val HOECHSTENS_VERSUCHE = 3

    /**
     * Ist eine automatische Prüfung fällig? [netzFehler]: Der letzte Lauf scheiterte an einer Verbindungsstörung; dann gleich nachholen, sobald
     * das Internet nach dem Versuch wieder nutzbar wurde ([wiederDaSeit]), sonst spätestens nach dem Fehlerabstand. Ohne nutzbares Internet
     * fragt der Aufrufer gar nicht erst.
     */
    fun faellig(jetzt: Long, geprueft: Long, letzterVersuch: Long, fehler: Boolean, netzFehler: Boolean, wiederDaSeit: Long): Boolean = when {
        netzFehler -> jetzt - letzterVersuch >= FEHLER_ABSTAND_MS || (wiederDaSeit > letzterVersuch && jetzt - letzterVersuch >= NETZ_NACHHOL_MIN_MS)
        fehler -> jetzt - letzterVersuch >= FEHLER_ABSTAND_MS
        else -> jetzt - maxOf(geprueft, letzterVersuch) >= AUTO_ABSTAND_MS
    }

    /**
     * Neuer Merkeintrag einer Mail, die dieser Lauf nicht einstufen konnte. Ein netzbedingter Fehlschlag (Transportfehler oder kein nutzbares
     * Internet) zählt nie ([zaehlt] false), sonst würden ungeprüfte Mails nach einem schlechten Netz still unwichtig. Andere Fehlschläge zählen,
     * damit eine Mail, an der das Modell dauerhaft scheitert, den Bestand nicht ewig blockiert. Ergebnis null = nichts ändern.
     */
    fun nachFehlversuch(alt: JSONObject?, zaehlt: Boolean): JSONObject? {
        if (!zaehlt) return null
        val versuche = (alt?.optInt("v") ?: 0) + 1
        return if (versuche >= HOECHSTENS_VERSUCHE) JSONObject().put("w", false).put("a", false).put("k", "").put("x", true)
        else JSONObject().put("v", versuche)
    }

    /**
     * Bestand nach einer Prüfung (vor dem Neubilden der Einträge). Scheitert der Abruf ([posteingang] null), bleiben der letzte bestätigte
     * Posteingang und sein Zeitstempel stehen; ein abgebrochener Abruf gilt weder als gelungen noch als leer.
     */
    fun nachLauf(alt: WichtigeMails.Stand, posteingang: List<WichtigeMails.Eintrag>?, fehler: String?, manuell: Boolean, ausgeblendetVorher: Set<Long>, jetzt: Long): WichtigeMails.Stand {
        // Während der Prüfung geöffnete Einträge bleiben ausgeblendet, auch beim manuellen Aktualisieren.
        val waehrenddessen = alt.ausgeblendet - ausgeblendetVorher
        val ausgeblendet = if (manuell && posteingang != null) waehrenddessen else alt.ausgeblendet
        return alt.copy(
            posteingang = posteingang ?: alt.posteingang,
            geprueft = if (posteingang != null && fehler == null) jetzt else alt.geprueft,
            fehler = fehler,
            laeuft = false,
            // Nur nach einer Prüfung kürzen: Mails, die nicht mehr im Posteingang liegen, brauchen keine Ausblendung mehr.
            ausgeblendet = posteingang?.map { it.msgId }?.toSet()?.let { ids -> ausgeblendet.filter { it in ids }.toSet() } ?: ausgeblendet,
        )
    }
}
