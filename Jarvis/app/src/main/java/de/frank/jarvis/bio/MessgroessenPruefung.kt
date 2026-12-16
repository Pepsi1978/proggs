package de.frank.jarvis.bio

/**
 * Prüft die angefragten Messgrößen-ids von `auswertung` und `verlauf`.
 *
 * Bewusst entfernte Messgrößen ([ENTFERNT]) lassen den Aufruf nicht mehr scheitern: Ältere Aufrufer (JarvisWindows und
 * JarvisMac bis 1.0.55) fragen `bmi` noch mit ab, und dann lehnte das Handy die ganze Auswertung ab (Fehler vom 16.12.2026).
 * Sie werden ausgelassen und in der Antwort als „nicht mehr geführt“ genannt, nie berechnet oder erfunden.
 * Jede andere unbekannte id bleibt ein Fehler.
 */
object MessgroessenPruefung {
    /** id → Anzeigename. BMI auf Franks Wunsch seit 17.11.2026 weder in Anzeige noch Auswertung. */
    val ENTFERNT: Map<String, String> = mapOf("bmi" to "BMI")

    data class Ergebnis(val behalten: List<String>, val entfernt: List<String>, val unbekannt: String?)

    fun pruefe(angefragt: List<String>, bekannt: Set<String>): Ergebnis {
        val (entfernt, rest) = angefragt.partition { it in ENTFERNT }
        return Ergebnis(rest, entfernt.distinct(), rest.firstOrNull { it !in bekannt })
    }

    /** Satz für die Antwort, leer ohne entfernte ids. */
    fun hinweis(entfernt: List<String>): String =
        if (entfernt.isEmpty()) ""
        else entfernt.joinToString(", ") { ENTFERNT[it] ?: it } + " führt Jarvis auf Franks Wunsch nicht mehr (seit 17.11.2026); dafür gibt es keine Werte."
}
