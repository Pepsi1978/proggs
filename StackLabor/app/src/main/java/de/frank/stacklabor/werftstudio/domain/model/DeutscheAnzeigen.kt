package de.frank.stacklabor.werftstudio.domain.model

import java.math.BigDecimal
import java.util.Locale

fun Darreichungsform.anzeige(): String = when (this) {
    Darreichungsform.KAPSEL -> "Kapsel"
    Darreichungsform.TABLETTE -> "Tablette"
    Darreichungsform.LOEFFEL -> "Löffel"
    Darreichungsform.TASSE -> "Tasse"
    Darreichungsform.PULVER -> "Pulver"
    Darreichungsform.TROPFEN -> "Tropfen"
    Darreichungsform.SONSTIGE -> "Sonstige"
}

fun Mittel.darreichungsformAnzeige(): String {
    val eigenerText = darreichungsformText?.trim().orEmpty()
    return eigenerText.toDarreichungsformOrNull()?.anzeige()
        ?: eigenerText.mitDeutschenUmlauten().ifBlank { darreichungsform.anzeige() }
}

fun Mittel.darreichungsformAnzeige(stueckzahl: BigDecimal): String = formAnzeige(darreichungsformAnzeige(), stueckzahl)

/** „Kapsel“ oder „Kapseln“, passend zur Stückzahl. */
fun formAnzeige(form: String, stueckzahl: BigDecimal): String {
    if (stueckzahl.compareTo(BigDecimal.ONE) == 0) return form
    return when (form.lowercase(Locale.GERMANY)) {
        "kapsel" -> "Kapseln"
        "tablette" -> "Tabletten"
        else -> form
    }
}

fun Einheit.anzeige(): String = when (this) {
    Einheit.UG -> "µg"
    Einheit.STUECK -> "Stück"
    else -> name.lowercase()
}

fun StackEintragDosis.einheitAnzeige(): String =
    einheitText?.trim().orEmpty().mitDeutschenUmlauten().ifBlank { einheit?.anzeige().orEmpty() }

fun StackEintrag.frequenzAnzeige(): String {
    val text = frequenzText?.trim().orEmpty().mitDeutschenUmlauten()
    return when (frequenzTyp) {
        FrequenzTyp.NACH_BEDARF -> if (text.isBlank()) "Nach Bedarf" else "Nach Bedarf: $text"
        FrequenzTyp.TAEGLICH -> text.ifBlank { "Täglich" }
        FrequenzTyp.ALLE_N_TAGE -> text.ifBlank { "Alle ${alleNTage ?: 2} Tage" }
    }
}

/** Höchstlänge einer frei formulierten Frequenz bzw. Bedarfsbedingung. */
const val FREQUENZ_TEXT_MAX = 200

private val BEDARF_MUSTER = Regex(
    "^(nach|bei)\\s+bedarf\\b\\s*[:,–-]?\\s*(.*)$",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)

/** Bedingung aus einem Text wie „nach Bedarf: nur wenn ich erkältet bin“ ("" ohne Bedingung), sonst null. */
fun bedarfBedingung(text: String): String? = BEDARF_MUSTER.find(text.trim())?.groupValues?.get(2)?.trim()

/** Nach Bedarf, auch bei alten Einträgen, die „nach/bei Bedarf“ als Freitext mit Typ TAEGLICH tragen. */
fun StackEintrag.istNachBedarf(): Boolean =
    frequenzTyp == FrequenzTyp.NACH_BEDARF ||
        (frequenzTyp == FrequenzTyp.TAEGLICH && frequenzText?.let(::bedarfBedingung) != null)

/** Anzeige des regelmäßigen Intervalls: 1 = Täglich, sonst „Alle X Tage“. */
fun intervallText(tage: Int): String = if (tage <= 1) "Täglich" else "Alle $tage Tage"

/** Freitexte, die „täglich“ bedeuten – gemeinsam für Jarvis-Brücke, Editor und Anzeige. */
val TAEGLICH_TEXTE: Set<String> = setOf("täglich", "taeglich", "jeden tag", "1x täglich", "1 x täglich", "einmal täglich")

fun String.istTaeglichText(): Boolean = trim().lowercase(Locale.GERMAN) in TAEGLICH_TEXTE

/**
 * Einnahmeintervall für die Dosiszeile, oder null bei täglicher Einnahme.
 * Freitext wie „1x wöchentlich“ zählt als nicht täglich, auch wenn der Typ TAEGLICH ist.
 */
fun StackEintrag.intervallHinweis(): String? {
    // Nach Bedarf zeigt die Dosiszeile die Bedingung selbst („nur bei Erkältung“), ohne Bedingung „nach Bedarf“.
    if (istNachBedarf()) {
        val text = frequenzText?.trim().orEmpty()
        val bedingung = (bedarfBedingung(text) ?: text).trim().mitDeutschenUmlauten()
        return bedingung.ifBlank { "nach Bedarf" }
    }
    val text = frequenzText?.trim().orEmpty()
    val taeglich = if (text.isBlank()) frequenzTyp == FrequenzTyp.TAEGLICH else text.istTaeglichText()
    if (taeglich) return null
    val anzeige = frequenzAnzeige()
    return if (anzeige.startsWith("Alle ")) "alle" + anzeige.removePrefix("Alle") else anzeige
}

fun Loeslichkeit.anzeige(): String = when (this) {
    Loeslichkeit.WASSER -> "wasserlöslich"
    Loeslichkeit.FETT -> "fettlöslich"
    Loeslichkeit.BEIDES -> "wasser- und fettlöslich"
}

fun String.toDarreichungsformOrNull(): Darreichungsform? {
    val wert = trim().replace("ö", "oe", ignoreCase = true).uppercase(Locale.GERMANY)
    return Darreichungsform.entries.firstOrNull { it.name == wert || it.anzeige().equals(trim(), true) }
}

fun String.toEinheitOrNull(): Einheit? {
    val wert = trim().replace("µ", "U").replace("μ", "U").replace("ü", "ue", ignoreCase = true)
    return Einheit.entries.firstOrNull { it.name.equals(wert, true) || it.anzeige().equals(trim(), true) }
}

fun String.mitDeutschenUmlauten(): String = TECHNISCHE_SCHREIBWEISEN.fold(this) { text, (muster, neu) ->
    text.replace(muster, neu)
}

private val TECHNISCHE_SCHREIBWEISEN = linkedMapOf(
    "LOEFFEL" to "Löffel",
    "Loeffel" to "Löffel",
    "loeffel" to "löffel",
    "STUECK" to "Stück",
    "Stueck" to "Stück",
    "stueck" to "stück",
    "TAEGLICH" to "Täglich",
    "Taeglich" to "Täglich",
    "taeglich" to "täglich",
    "STUETZT" to "stützt",
    "Stuetzt" to "Stützt",
    "stuetzt" to "stützt",
    "STOERT" to "stört",
    "Stoert" to "Stört",
    "stoert" to "stört",
    "LOESLICHKEIT" to "Löslichkeit",
    "Loeslichkeit" to "Löslichkeit",
    "loeslichkeit" to "löslichkeit",
).map { (alt, neu) -> Regex("\\b${Regex.escape(alt)}\\b") to neu }
