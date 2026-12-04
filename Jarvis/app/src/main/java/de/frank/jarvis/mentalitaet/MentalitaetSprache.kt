package de.frank.jarvis.mentalitaet

import java.util.Locale

/** Vergleichsform eines Satzes: klein, Umlaute ausgeschrieben, ohne Satzzeichen und Anführungszeichen, einfache Leerzeichen. */
fun satzNormiert(text: String): String = text.lowercase(Locale.GERMAN)
    .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
    .replace(Regex("[^a-z0-9]+"), " ").trim()

/** Ergebnis der Suche nach dem gemeinten Satz. */
sealed class SatzSuche {
    data class Gefunden(val satz: MentalSatz) : SatzSuche()
    /** Mehrere passen (etwa derselbe Satz in mehreren Reitern): nachfragen, nie raten. */
    data class Mehrdeutig(val kandidaten: List<MentalSatz>) : SatzSuche()
    /** Keiner passt; [aehnlich] sind die nächstliegenden zum Nachfragen. */
    data class Keiner(val aehnlich: List<MentalSatz>) : SatzSuche()
}

private fun woerter(t: String): Set<String> = satzNormiert(t).split(' ').filter { it.isNotEmpty() }.toSet()

private fun aehnlichkeit(a: String, b: String): Double {
    val x = woerter(a)
    val y = woerter(b)
    if (x.isEmpty() || y.isEmpty()) return 0.0
    return (x intersect y).size.toDouble() / (x union y).size
}

/**
 * Findet den gemeinten Satz: zuerst über die [id] (falls genannt und vorhanden), sonst über den Text
 * (gleich in Vergleichsform, dann eindeutig enthalten, dann nur bei klar bester, sehr hoher Wortübereinstimmung),
 * eingegrenzt auf [reiterId], wenn genannt. Mehrere gleich gute Treffer ergeben [SatzSuche.Mehrdeutig].
 */
fun satzFinden(text: String?, id: Long?, reiterId: Long?, saetze: List<MentalSatz>, reiterListe: List<MentalReiter>): SatzSuche {
    val pool = if (reiterId != null) saetze.filter { effektiverReiter(it, reiterListe) == reiterId } else saetze
    if (id != null) pool.firstOrNull { it.id == id }?.let { return SatzSuche.Gefunden(it) }
    val suche = text?.let(::satzNormiert).orEmpty()
    if (suche.isEmpty()) return SatzSuche.Keiner(emptyList())
    fun ergebnis(treffer: List<MentalSatz>): SatzSuche? = when (treffer.size) {
        0 -> null
        1 -> SatzSuche.Gefunden(treffer.first())
        else -> SatzSuche.Mehrdeutig(treffer)
    }
    ergebnis(pool.filter { satzNormiert(it.text) == suche })?.let { return it }
    ergebnis(pool.filter { satzNormiert(it.text).contains(suche) })?.let { return it }
    val bewertet = pool.map { it to aehnlichkeit(it.text, text!!) }.filter { it.second > 0.0 }.sortedByDescending { it.second }
    val bester = bewertet.firstOrNull()
    if (bester != null && bester.second >= 0.75) {
        val gleichGut = bewertet.filter { it.second >= bester.second - 0.1 }
        return if (gleichGut.size == 1) SatzSuche.Gefunden(bester.first) else SatzSuche.Mehrdeutig(gleichGut.map { it.first })
    }
    return SatzSuche.Keiner(bewertet.filter { it.second >= 0.3 }.take(3).map { it.first })
}

/** Zielreiter für Anlegen, Kopieren und Verschieben: nur ein echter Reiter; „Zufall“/„alle“ zählen hier nicht. */
fun zielReiterWaehlen(eingabe: String, liste: List<MentalReiter>): MentalReiter? =
    (reiterWaehlen(eingabe, liste) as? ReiterWahl.Gefunden)?.reiter

/**
 * Gewünschte Stelle in einem Reiter mit [anzahl] Sätzen, ausgehend von der bisherigen Stelle [jetzt] (beides 0-basiert):
 * „ganz oben/hoch/vorne“, „oben“, „anfang“ → 0; „ganz unten/runter/hinten“, „unten“, „ende“ → letzte;
 * „auf Platz 3“, „an die dritte Stelle“, „3“ → Stelle 3 (1-basiert); „eins hoch“, „zwei nach unten“, „um zwei Plätze nach oben“ → relativ.
 * null bei unverständlicher Angabe.
 */
fun zielStelle(angabe: String, jetzt: Int, anzahl: Int): Int? {
    val a = satzNormiert(angabe)
    val letzte = (anzahl - 1).coerceAtLeast(0)
    val teile = a.split(' ')
    val zahl = teile.firstNotNullOfOrNull { w -> w.toIntOrNull() ?: STELLEN_WOERTER[w] }
    fun hat(muster: String) = Regex("\\b($muster)\\b").containsMatchIn(a)
    val auf = hat("hoch|rauf|herauf|oben|vor|vorn|vorne|nach vorne")
    val ab = hat("runter|herunter|unten|zurueck|hinten|nach hinten")
    val ganz = "ganz" in teile
    return when {
        ganz && auf -> 0
        ganz && ab -> letzte
        // „auf Platz 3“, „an die dritte Stelle“: feste Stelle (mit Richtung wie „eine Stelle nach oben“ relativ).
        zahl != null && hat("platz|stelle|position|nummer|rang") && !auf && !ab -> (zahl - 1).coerceIn(0, letzte)
        // „eins hoch“, „zwei nach unten“, „um zwei Plätze nach oben“; „hoch“/„runter“ allein = eine Stelle.
        (zahl != null && (auf || ab)) || hat("hoch|rauf|herauf|runter|herunter|zurueck") ->
            (if (auf) jetzt - (zahl ?: 1) else jetzt + (zahl ?: 1)).coerceIn(0, letzte)
        hat("oben|anfang|erste|ersten|top|spitze|vorne|vorn") -> 0
        hat("unten|ende|letzte|letzten|schluss|hinten") -> letzte
        zahl != null -> (zahl - 1).coerceIn(0, letzte)
        else -> null
    }
}

private val STELLEN_WOERTER = mapOf(
    "eins" to 1, "einen" to 1, "eine" to 1, "zwei" to 2, "drei" to 3, "vier" to 4, "fuenf" to 5, "sechs" to 6, "sieben" to 7, "acht" to 8, "neun" to 9, "zehn" to 10,
    "zweite" to 2, "zweiten" to 2, "dritte" to 3, "dritten" to 3, "vierte" to 4, "vierten" to 4, "fuenfte" to 5, "fuenften" to 5, "sechste" to 6, "sechsten" to 6,
    "siebte" to 7, "siebten" to 7, "achte" to 8, "achten" to 8, "neunte" to 9, "neunten" to 9, "zehnte" to 10, "zehnten" to 10,
)
