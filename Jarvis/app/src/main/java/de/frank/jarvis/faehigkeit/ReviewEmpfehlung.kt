package de.frank.jarvis.faehigkeit

/**
 * Die Einschätzung der Programmier-Sitzung in ihrer Code-Review-Frage (Franks Wunsch vom 25.12.2026): eine Zeile
 * „Empfehlung: Code-Review JA – Grund“ oder „… NEIN – Grund“ im Fragetext. Nur Entscheidungshilfe, sie wählt nichts vor.
 * Der Fragetext selbst bleibt unverändert (die Antwort wird ihm zugeordnet). Gegenstück am Rechner: jarvis_review_max.py.
 * Rein und ohne Android (ReviewEmpfehlungTest).
 */
data class ReviewEmpfehlung(val ja: Boolean, val grund: String) {
    val titel: String get() = "Empfehlung: Code-Review " + if (ja) "JA" else "NEIN"

    companion object {
        /** Bis zum Ende des Grundes: auch Folgezeilen, solange sie keine Frage enthalten. */
        private val ZEILE = Regex("\\s*\\**Empfehlung\\**\\s*:\\s*\\**\\s*Code[- ]?Review\\s*:?\\s*\\**\\s*(JA|NEIN)\\b([^\\n]*(?:\\n(?![^\\n]*\\?)[^\\n]*)*)", RegexOption.IGNORE_CASE)

        fun aus(frage: String): ReviewEmpfehlung? = ZEILE.find(frage)?.let { m ->
            val roh = m.groupValues[2].trim().trimStart('*', ' ', '–', '—', '-', ':', '.', ',')
            // „(Grund)“ ohne die äußeren Klammern, Klammern im Grund bleiben.
            val grund = if (roh.startsWith("(") && roh.trimEnd('.').endsWith(")")) roh.trimEnd('.').drop(1).dropLast(1) else roh
            ReviewEmpfehlung(m.groupValues[1].equals("JA", ignoreCase = true), grund.trim().trimEnd('*').trim())
        }

        /** Der Fragetext ohne die Empfehlung: für die Anzeige und damit ihr Grund nie bestimmt, welche Frage es ist. Bliebe nichts übrig, der ganze Text. */
        fun ohne(frage: String): String = ZEILE.replace(frage, "").trim().ifEmpty { frage.trim() }
    }
}
