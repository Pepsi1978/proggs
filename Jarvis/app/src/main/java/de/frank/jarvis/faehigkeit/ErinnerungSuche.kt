package de.frank.jarvis.faehigkeit

import de.frank.jarvis.ablage.Erinnerung
import de.frank.jarvis.ablage.Erinnerungen

/**
 * Suche in den Erinnerungen ohne Android-Bezug. Gleichnamige sind normal (jede Hausmüll-Abholung heißt „Mülltonne rausstellen“):
 * Beim Lesen sind mehrere Treffer eine Auskunft, nur beim Ändern muss genau eine gemeint sein. Beide Antworten nennen je Treffer Datum und id.
 */
internal object ErinnerungSuche {
    private const val HOECHSTENS = 40

    fun kopf(e: Erinnerung) = "${e.datumAnzeige()}: ${e.zeile} [id ${e.id}]" + (if (e.wecker) " (Wecker)" else "") +
        (if (e.ort != null && e.ortAusgeloest > 0) " (zuletzt ausgelöst ${Erinnerungen.zeitText(e.ortAusgeloest)})" else "") + (if (e.erledigt != 0L) " (erledigt)" else "")

    /** Wortteil in Listenzeile, Kurzfassung oder Inhalt; das Nächste zuerst, dann ohne Termin, dann Vergangenes und Erledigtes (Jüngstes zuerst). */
    fun treffer(alle: List<Erinnerung>, suche: String, jetzt: Long): List<Erinnerung> {
        val wort = suche.trim().lowercase()
        if (wort.isEmpty()) return emptyList()
        val passend = alle.filter { wort in it.zeile.lowercase() || wort in it.kurz.lowercase() || wort in it.text.lowercase() }
        val (offen, vorbei) = passend.partition { e -> e.erledigt == 0L && (e.termin()?.let { it >= jetzt } ?: true) }
        return offen.sortedBy { it.termin() ?: Long.MAX_VALUE } + vorbei.sortedByDescending { it.termin() ?: 0L }
    }

    fun keine(suche: String) = "Keine Erinnerung passt zu „${suche.trim()}“."

    /** Antwort beim Lesen, wenn mehrere passen. */
    fun auswahl(suche: String, treffer: List<Erinnerung>) =
        "${treffer.size} Erinnerungen passen zu „${suche.trim()}“:\n" + liste(treffer) + "\nEine davon vollständig: mit ihrer id erneut lesen."

    /** Antwort beim Ändern, wenn mehrere passen. */
    fun rueckfrage(suche: String, treffer: List<Erinnerung>) =
        "Nichts geändert: Mehrere Erinnerungen passen zu „${suche.trim()}“:\n" + liste(treffer) +
            "\nRufe das Werkzeug mit der id der gemeinten erneut auf; ist unklar, welche, frag Frank nach dem Datum."

    /** Stehen Datum und Zeile mehrfach da, unterscheidet zusätzlich die Kurzfassung. */
    private fun liste(treffer: List<Erinnerung>): String {
        val gleich = treffer.groupingBy { it.datumAnzeige() to it.zeile }.eachCount()
        return treffer.take(HOECHSTENS).joinToString("\n") { e ->
            "- " + kopf(e) + if ((gleich[e.datumAnzeige() to e.zeile] ?: 0) > 1 && e.kurz != e.zeile) " — ${e.kurz}" else ""
        } + if (treffer.size > HOECHSTENS) "\n… und ${treffer.size - HOECHSTENS} weitere, bitte genauer suchen." else ""
    }
}
