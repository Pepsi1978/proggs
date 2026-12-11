package de.frank.jarvis.data

/**
 * Reine Textregeln für den GitHub-Schlüssel (ohne Netz, ohne Context), damit Einstellungen und Abfrage dieselben nutzen.
 * Der Wert selbst steht nie in einer Meldung.
 */
object GithubSchluessel {
    /** Vorangestelltes „Bearer “, „token “ oder „Authorization: Bearer “ (nach Vereinheitlichung jedes Leerraums zu ' '). */
    private val VORSATZ = Regex("^(authorization *: *)?(bearer|token) +", RegexOption.IGNORE_CASE)
    private val ANFUEHRUNG = "\"'`„“”‚‘’«»"
    /** Schlüssel mit Kennung: klassisch ghp_, OAuth/App gho_/ghu_/ghs_/ghr_, fein granular github_pat_. */
    private val MIT_KENNUNG = Regex("gh[pousr]_[A-Za-z0-9]{30,251}|github_pat_[A-Za-z0-9_]{40,245}")
    /** Alte klassische Schlüssel von vor April 2021: 40 Hex-Zeichen ohne Kennung. */
    private val ALT = Regex("[0-9a-f]{40}")

    /** Unsichtbare Formatzeichen (Nullbreite, BOM, Richtungsmarken, weiches Trennzeichen …), die beim Kopieren mitkommen. */
    private fun unsichtbar(c: Char) = Character.getType(c) == Character.FORMAT.toInt()

    /**
     * Der Schlüssel, wie GitHub ihn erwartet: ohne unsichtbare Zeichen, Anführungszeichen, vorangestelltes „Bearer “/„token “,
     * Leerraum und Steuerzeichen. Steckt im Eingefügten genau ein Schlüssel mit Kennung (etwa „GITHUB_TOKEN=ghp_…“), gilt nur er.
     */
    fun bereinigt(roh: String): String {
        var t = roh.filterNot(::unsichtbar).map { if (it.isWhitespace()) ' ' else it }.joinToString("").trim().trim { it in ANFUEHRUNG }.trim()
        t = VORSATZ.replace(t, "").trim().trim { it in ANFUEHRUNG }
        t = t.filterNot { it.isWhitespace() || it.isISOControl() }
        if (MIT_KENNUNG.matches(t)) return t
        return MIT_KENNUNG.findAll(t).map { it.value }.toList().singleOrNull() ?: t
    }

    /** Hat [t] die Form eines GitHub-Schlüssels? */
    fun formPasst(t: String): Boolean = MIT_KENNUNG.matches(t) || ALT.matches(t)
}
