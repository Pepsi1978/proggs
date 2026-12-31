package de.frank.jarvis.speech

import de.frank.jarvis.observability.IdeenLog
import de.frank.jarvis.text.UmlautKorrektur

/**
 * Macht Text vorlesbar, bevor er an eine Stimme geht (Kapitel 4.5).
 *
 * Zwei Stellen setzen die Regel durch: der Systemprompt an das Modell erzeugt den Text schon
 * sauber, und diese Aufbereitung ist das Netz davor. Sie läuft **immer**, auch bei selbst
 * getipptem Text.
 *
 * Wichtig: **Der angezeigte Text ändert sich nicht.** Hier wird nur der Weg zur Synthese
 * aufbereitet — auf dem Bildschirm bleibt alles stehen, wie es geschrieben wurde. Und was nie
 * gesprochen wird (Protokoll, Diagnose, technische Bezeichner), läuft hier gar nicht erst durch.
 */
object SprechText {

    private val CODEBLOCK = Regex("```[\\s\\S]*?```")
    private val INLINE_CODE = Regex("`([^`]*)`")
    private val URL = Regex("""(?i)\b(?:https?://|www\.)\S+""")
    private val EMAIL = Regex("""\b[\w.-]+@[\w.-]+\.\w{2,}\b""")
    // Kein Wortzeichen davor und mindestens ein zweiter Trenner — sonst würde „und/oder“ ein Pfad.
    private val DATEIPFAD = Regex("""(?<![\w])(?:[A-Za-z]:\\|/)[\w.\\-]+[/\\][\w./\\-]+""")

    /** Quellenangaben: (vgl. Meier 2020), (S. 12), [3], [Quelle: …]. */
    private val QUELLE = Regex(
        """\((?:vgl\.|siehe|vergleiche|Quelle:?|S\.|Seite|Abb\.|Kap\.)[^)]*\)""" +
            """|\[[^\]]{0,80}\]""",
        RegexOption.IGNORE_CASE,
    )

    /** Aufzählungszeichen am Zeilenanfang — die Zeile wird ein eigener Satz. */
    /** Ein Datum wie „3. Oktober“ am Zeilenanfang ist keine Aufzählung. */
    private val AUFZAEHLUNG = Regex(
        """(?m)^\s{0,6}(?:[-*•·+]|\d{1,2}[.)](?!\s*(?:Januar|Februar|März|April|Mai|Juni|Juli|""" +
            """August|September|Oktober|November|Dezember)\b))\s+""",
    )

    /**
     * Markdown-Auszeichnung, die sonst als Zeichen gesprochen würde. Ein einzelnes „>“ oder „~“
     * mitten im Text bleibt stehen — dafür hat [ERSATZ] ein gesprochenes Wort.
     */
    private val MARKDOWN_ZEICHEN = Regex("""[*_#]|~~|(?m:^[ \t]*>+)""")

    /** Zeichen, die ausgesprochen statt buchstabiert werden. */
    private val ERSATZ = linkedMapOf(
        // Zuerst, sonst würden „-“, „=“ und „>“ einzeln gesprochen.
        "->" to " führt zu ",
        "=>" to " führt zu ",
        "&" to " und ",
        "%" to " Prozent ",
        "€" to " Euro ",
        "$" to " Dollar ",
        "£" to " Pfund ",
        "+" to " plus ",
        "=" to " gleich ",
        "<" to " kleiner als ",
        ">" to " grösser als ",
        "→" to " führt zu ",
        "←" to " kommt von ",
        "@" to " at ",
        "/" to " oder ",
        "|" to ". ",
        "•" to ". ",
        "·" to ". ",
        "…" to ". ",
        "„" to "",
        "“" to "",
        "”" to "",
        "\"" to "",
        "«" to "",
        "»" to "",
        "–" to " - ",
        "—" to " - ",
        "\\" to " ",
        "^" to " ",
        "~" to " ",
        "©" to "",
        "®" to "",
        "™" to "",
    )

    /**
     * Abkürzungen, die eine Stimme sonst buchstabiert. Ersetzt werden nur genau diese —
     * geraten wird nie (dieselbe Vorsicht wie bei der Umlaut-Korrektur, Baustein M.4).
     */
    private val ABKUERZUNGEN = linkedMapOf(
        "z. B." to "zum Beispiel",
        "z.B." to "zum Beispiel",
        "u. a." to "unter anderem",
        "u.a." to "unter anderem",
        "d. h." to "das heisst",
        "d.h." to "das heisst",
        "bzw." to "beziehungsweise",
        "ca." to "circa",
        "ggf." to "gegebenenfalls",
        "evtl." to "eventuell",
        "inkl." to "inklusive",
        "exkl." to "exklusive",
        "usw." to "und so weiter",
        "etc." to "und so weiter",
        "vgl." to "vergleiche",
        "Nr." to "Nummer",
        "Abb." to "Abbildung",
        "Kap." to "Kapitel",
        "Mio." to "Millionen",
        "Mrd." to "Milliarden",
        "Std." to "Stunden",
        "Min." to "Minuten",
        "Sek." to "Sekunden",
        "Tsd." to "Tausend",
        "max." to "maximal",
        "min." to "mindestens",
        "s. o." to "siehe oben",
        "s. u." to "siehe unten",
    )

    /** Einheiten hinter einer Zahl. */
    private val EINHEITEN = linkedMapOf(
        "kg" to "Kilogramm",
        "g" to "Gramm",
        "km" to "Kilometer",
        "cm" to "Zentimeter",
        "mm" to "Millimeter",
        "m" to "Meter",
        "l" to "Liter",
        "ml" to "Milliliter",
        "h" to "Stunden",
        "min" to "Minuten",
        "kWh" to "Kilowattstunden",
        "°C" to "Grad",
    )

    /** „50 km/h“, „5 min/km“, „3 m/s“ — ein Schrägstrich zwischen Einheiten heisst „pro“, nicht „oder“. */
    private val PRO_EINHEIT = Regex("""\b(\d+(?:,\d+)?)\s*(km|m|min)/(h|km|s)\b""")
    private val PRO_WORT = mapOf(
        "km" to "Kilometer",
        "m" to "Meter",
        "min" to "Minuten",
        "h" to "Stunde",
        "s" to "Sekunde",
    )

    /** „Version 1.8“, „v2.1.84“: Mit diesem Wort davor ist eine Punktfolge nie ein Datum und nie eine große Zahl. */
    private val VERSION_GENANNT = Regex("""(?i)\b(version:?\s+|v(?=\d))(\d+(?:\.\d+)+)""")
    /** „1.8.1223“, „10.8.0.7“: drei und mehr Zahlen mit Punkten, die kein Datum sind. */
    private val PUNKTFOLGE = Regex("""(?<![\d.])\d+(?:\.\d+){2,}""")
    /** „1.500“, „1.234.567“ */
    private val TAUSENDER = Regex("""(?<![\d.,])[1-9]\d{0,2}(?:\.\d{3})+(?!\.?\d)""")
    /** „192.168.178.100“: genau vier Blöcke von 0 bis 255. Vor den Tausenderpunkten, sonst würde daraus eine Milliardenzahl. */
    private val IP_ADRESSE = Regex("""(?<![\d.])(?:(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(?!\.?\d)""")
    /** „6.30“ in „von 6.30 bis 7.30 Uhr“: Das „Uhr“ steht erst hinter der zweiten Zeit. */
    private val UHRZEIT_SPANNE = Regex("""(?<![\d.:])(\d{1,2})\.(\d{2})(?=\s*(?:bis|und|-|–)\s*\d{1,2}[.:]\d{2}\s*Uhr\b)""")
    /** Vor „5.4.26“: Mit so einem Wort davor ist es ein Datum, keine Versionsnummer. */
    private val DATUM_VORWORT = Regex("""(?i)\b(?:am|vom|bis|seit|zum|den|dem|der|ab)\s+$""")
    /** „12.5.“, „12.05.2026“, „31.12.26“; ein angehängter Zahlenrest („1.8.633“) ist kein Datum. */
    private val DATUM = Regex("""(?<![\d.])(\d{1,2})\.(\d{1,2})\.(?:(\d{4})(?!\.?\d)|(\d{2})(?!\.?\d)|(?!\d))""")
    /** „14:30“, „14:30 Uhr“, „14.30 Uhr“; mit Punkt nur, wenn „Uhr“ folgt. */
    private val UHRZEIT = Regex("""(?<![\d.:])(\d{1,2})(?::(\d{2})(?![\d:])(?:\s*Uhr\b)?|\.(\d{2})\s*Uhr\b)""")

    /** „10 min.“ hinter einer Zahl sind Minuten, nicht „mindestens“. */
    private val MINUTEN_MIT_PUNKT = Regex("""(\d)\s*min\.""")

    /** Satzgrenze für den Schnitt hinter dem ersten Satz — nicht hinter „am 3.“ vor einem Monat. */
    private val ABKUERZUNG = Regex("""(?:^|[\s(])(?:Dr|Prof|Hr|Fr|Nr|St|ca|bzw|ggf|inkl|exkl|usw|etc|evtl|Mio|Mrd|Std|Min|Tel|Str|vgl|z\.\s?B|u\.\s?a|d\.\s?h)\.$""")
    private val SATZGRENZE = Regex("""(?<=[.!?])(?<!\d\.)\s+(?=\p{Lu})""")

    private val MONATE = listOf(
        "Januar", "Februar", "März", "April", "Mai", "Juni",
        "Juli", "August", "September", "Oktober", "November", "Dezember",
    )

    /** Was nach allem übrig bleiben darf: Buchstaben, Ziffern und die guten Satzzeichen. */
    private val UNERWUENSCHT = Regex("""[^\p{L}\p{N} .,!?;:\-'\n]""")

    /**
     * Bereitet [roh] fürs Vorlesen auf. Im Zweifel wird ein Zeichen gestrichen, nie ein Wort —
     * nichts wird sinnentstellend gekürzt.
     */
    fun fuerStimme(roh: String): String {
        if (roh.isBlank()) return ""
        // Werkzeugaufrufe, Tags und JSON werden nie vorgelesen.
        var text = de.frank.jarvis.text.WerkzeugMarkup.entferne(roh)

        // Code ergibt gesprochen nie einen Satz.
        text = CODEBLOCK.replace(text, " Codebeispiel. ")
        text = INLINE_CODE.replace(text) { it.groupValues[1] }

        // Adressen und Pfade werden benannt, nicht buchstabiert.
        text = Regex("""\[([^\]]+)]\([^)]*\)""").replace(text) { it.groupValues[1] }
        text = URL.replace(text, " Link ")
        text = EMAIL.replace(text, " E-Mail-Adresse ")
        text = DATEIPFAD.replace(text, " Dateipfad ")
        text = QUELLE.replace(text, " ")

        // Aufzählungen werden zu eigenen Sätzen.
        text = AUFZAEHLUNG.replace(text, "")
        text = MARKDOWN_ZEICHEN.replace(text, "")

        // Klammerzeichen weg, Inhalt bleibt als Einschub.
        text = text.replace(Regex("""[(){}\[\]]"""), ", ")

        text = schreibeAbkuerzungenAus(text)
        text = schreibeZahlenAus(text)

        ERSATZ.forEach { (zeichen, wort) -> text = text.replace(zeichen, wort) }
        text = UNERWUENSCHT.replace(text, " ")

        text = UmlautKorrektur.korrigiere(text) { ersetzung ->
            IdeenLog.debug(
                "SprechText",
                "fuerStimme",
                "Umlaut korrigiert",
                mapOf("vorher" to ersetzung.vorher, "nachher" to ersetzung.nachher),
            )
        }

        // Aufräumen: Mehrfachzeichen, doppelte Satzzeichen, Absätze bleiben erhalten.
        text = text.replace(Regex("[ \\t]+"), " ")
        text = text.replace(Regex("([!?.])\\1{1,}"), "$1")
        // Zwischen zwei Ziffern gehört der Punkt zur Zahl („3.5“, „16:9“): kein Leerzeichen, sonst liest die Stimme zwei Zahlen.
        text = text.replace(Regex("(?<=\\d)([.:])(?=\\d)| ?([.,!?;:]) ?")) { it.groupValues[1].ifEmpty { it.groupValues[2] + " " } }
        text = text.replace(Regex("([.,!?;:])(?:\\s*\\1)+"), "$1")
        text = text.replace(Regex(",\\s*\\."), ".")
        text = text.replace(Regex("\\n{3,}"), "\n\n")
        return text.lines().joinToString("\n") { it.trim() }.trim()
    }

    private fun schreibeAbkuerzungenAus(roh: String): String {
        // Vor der Abkürzungsliste, die „min.“ sonst zu „mindestens“ macht. Endet dort der Satz,
        // bleibt sein Punkt stehen.
        var text = MINUTEN_MIT_PUNKT.replace(roh) { treffer ->
            val danach = roh.substring(treffer.range.last + 1).trimStart(' ', '\t').firstOrNull()
            val satzende = danach == null || danach == '\n' || danach.isUpperCase()
            treffer.groupValues[1] + " Minuten" + if (satzende) "." else ""
        }
        // Nur am Wortanfang — sonst wird aus „Termin.“ ein „Termindestens“.
        ABKUERZUNGEN.forEach { (kurz, lang) ->
            text = Regex("(?<!\\p{L})" + Regex.escape(kurz)).replace(text, Regex.escapeReplacement(lang))
        }
        return text
    }

    /**
     * Bringt Datum, Uhrzeit, Kommazahlen und Einheiten in gesprochene Form.
     * Nur eindeutige Muster — eine Zahl ohne klaren Zusammenhang bleibt, wie sie ist.
     */
    private fun schreibeZahlenAus(roh: String): String {
        var text = roh

        // 50 km/h → 50 Kilometer pro Stunde. Zuerst, sonst nähme die Komma- oder Einheitenregel
        // das „km“ weg und der Schrägstrich würde zu „oder“.
        text = PRO_EINHEIT.replace(text) { treffer ->
            val zahl = treffer.groupValues[1].replace(",", " Komma ")
            "$zahl ${PRO_WORT[treffer.groupValues[2]]} pro ${PRO_WORT[treffer.groupValues[3]]}"
        }

        // Version 1.8.1223 → Version 1 Punkt 8 Punkt 1223. Vor Datum und Tausenderpunkten.
        text = VERSION_GENANNT.replace(text) { it.groupValues[1] + it.groupValues[2].replace(".", " Punkt ") }

        // 12.5. oder 12.05.2026 → zwölfter Mai (zweitausendsechsundzwanzig)
        val vorDatum = text
        text = DATUM.replace(text) { treffer ->
            val tag = treffer.groupValues[1].toIntOrNull() ?: return@replace treffer.value
            val monat = treffer.groupValues[2].toIntOrNull() ?: return@replace treffer.value
            if (tag !in 1..31 || monat !in 1..12) return@replace treffer.value
            val jahr = treffer.groupValues[3].ifEmpty { treffer.groupValues[4] }
            // Zweistelliges Jahr: „5.12.26“ ja, „2.1.26“ könnte eine Version sein und braucht ein „am“ oder „vom“ davor.
            if (jahr.length == 2) {
                val stellen = treffer.groupValues[1].length + treffer.groupValues[2].length
                if (stellen < 4 && !(stellen == 3 && jahr.toInt() in 20..35) && !DATUM_VORWORT.containsMatchIn(vorDatum.substring(0, treffer.range.first))) return@replace treffer.value
            }
            // „1.8.1223“ ohne das Wort „Version“: Tag und Monat einstellig und kein Jahr unserer Zeit, also eine Versionsnummer.
            if (jahr.length == 4 && jahr < "1900" && treffer.groupValues[1].length == 1 && treffer.groupValues[2].length == 1) return@replace treffer.value
            buildString {
                append(ordnungszahl(tag))
                append(' ')
                append(MONATE[monat - 1])
                if (jahr.isNotBlank()) {
                    append(' ')
                    append(jahr)
                }
            }
        }

        // 1.500 → 1500; danach bleiben nur noch echte Punktfolgen übrig: 1.8.1223 → 1 Punkt 8 Punkt 1223
        text = IP_ADRESSE.replace(text) { it.value.replace(".", " Punkt ") }
        text = UHRZEIT_SPANNE.replace(text) { it.groupValues[1] + ":" + it.groupValues[2] }
        text = TAUSENDER.replace(text) { it.value.replace(".", "") }
        text = PUNKTFOLGE.replace(text) { it.value.replace(".", " Punkt ") }

        // 14:30, 14:30 Uhr und 14.30 Uhr → vierzehn Uhr dreissig
        text = UHRZEIT.replace(text) { treffer ->
            val stunde = treffer.groupValues[1].toIntOrNull() ?: return@replace treffer.value
            val minute = treffer.groupValues[2].ifEmpty { treffer.groupValues[3] }.toIntOrNull() ?: return@replace treffer.value
            if (stunde !in 0..23 || minute !in 0..59) return@replace treffer.value
            if (minute == 0) "$stunde Uhr" else "$stunde Uhr $minute"
        }

        // 3,5 kg → drei Komma fünf Kilogramm
        // Nur ein ganzes Wort kann die Einheit sein, und nur eine bekannte wird ersetzt: Sonst fehlte „2,5 Stunden“ der Wortanfang.
        text = Regex("""\b(\d+),(\d+)(?:\s*([a-zA-Z°]{1,4})(?!\p{L}))?""").replace(text) { treffer ->
            val ganz = treffer.groupValues[1]
            val teil = treffer.groupValues[2]
            val einheit = EINHEITEN[treffer.groupValues[3]]
            val zahl = "$ganz Komma $teil"
            if (einheit != null) "$zahl $einheit" else zahl + treffer.value.substring(ganz.length + 1 + teil.length)
        }

        // 5 kg → fünf Kilogramm (Einheit hinter ganzer Zahl)
        text = Regex("""\b(\d+)\s*([a-zA-Z°]{1,4})\b""").replace(text) { treffer ->
            val einheit = EINHEITEN[treffer.groupValues[2]] ?: return@replace treffer.value
            "${treffer.groupValues[1]} $einheit"
        }

        return text
    }

    private fun ordnungszahl(zahl: Int): String = when (zahl) {
        1 -> "erster"
        2 -> "zweiter"
        3 -> "dritter"
        4 -> "vierter"
        5 -> "fünfter"
        6 -> "sechster"
        7 -> "siebter"
        8 -> "achter"
        9 -> "neunter"
        10 -> "zehnter"
        11 -> "elfter"
        12 -> "zwölfter"
        13 -> "dreizehnter"
        14 -> "vierzehnter"
        15 -> "fünfzehnter"
        16 -> "sechzehnter"
        17 -> "siebzehnter"
        18 -> "achtzehnter"
        19 -> "neunzehnter"
        20 -> "zwanzigster"
        21 -> "einundzwanzigster"
        22 -> "zweiundzwanzigster"
        23 -> "dreiundzwanzigster"
        24 -> "vierundzwanzigster"
        25 -> "fünfundzwanzigster"
        26 -> "sechsundzwanzigster"
        27 -> "siebenundzwanzigster"
        28 -> "achtundzwanzigster"
        29 -> "neunundzwanzigster"
        30 -> "dreißigster"
        31 -> "einunddreißigster"
        else -> "${zahl}ster"
    }

    /**
     * Zerlegt den Text in Vorlese-Einheiten (Baustein D 4.2): ein Absatz ist eine Einheit,
     * Absätze werden weder zusammengelegt noch mitten drin geteilt. Nur Absätze über
     * [MAX_ZEICHEN] werden an Satzgrenzen geteilt.
     *
     * Bleibt nach der Aufbereitung ein leerer Absatz übrig, wird er übersprungen statt als
     * Stille abgespielt (Kapitel 4.5).
     */
    fun absaetze(text: String, maxZeichen: Int = MAX_ZEICHEN): List<String> {
        val roh = text.split(Regex("\\n\\s*\\n")).map(String::trim).filter { absatz ->
            absatz.isNotBlank() && absatz.any(Char::isLetterOrDigit)
        }
        return roh.flatMap { absatz ->
            if (absatz.length <= maxZeichen) listOf(absatz) else teileAnSatzgrenzen(absatz, maxZeichen)
        }
    }

    /**
     * Wo der erste Absatz hinter seinem ersten Satz geteilt werden darf, damit der erste Ton nicht
     * auf die Erzeugung des ganzen Absatzes wartet. Null, wenn sich das nicht lohnt: Der vordere
     * Teil soll [ERSTER_TEIL_MIN]–[ERSTER_TEIL_MAX] Zeichen haben und der Rest noch spürbar sein.
     */
    fun ersterSatzSchnitt(absatz: String): Int? {
        if (absatz.length < ERSTER_TEIL_MIN + REST_MIN) return null
        val grenze = satzGrenze(absatz) ?: return null
        if (grenze > ERSTER_TEIL_MAX || absatz.length - grenze < REST_MIN) return null
        return grenze
    }

    /** Die erste Satzgrenze ab [ERSTER_TEIL_MIN], die nicht bloß hinter einer Abkürzung liegt („bei Dr. Müller“). */
    private fun satzGrenze(text: String): Int? = SATZGRENZE.findAll(text).map { it.range.first }
        .firstOrNull { it >= ERSTER_TEIL_MIN && !ABKUERZUNG.containsMatchIn(text.substring(maxOf(0, it - 12), it)) }

    /**
     * Der erste fertige Satz einer noch wachsenden Antwort, roh und ungekürzt; null, solange keiner sicher feststeht. Fertig ist
     * er erst, wenn der nächste Satz schon beginnt. Offene Fettschrift oder Tags warten: Daraus könnte noch etwas anderes werden.
     */
    fun ersterSatz(text: String): String? {
        val grenze = satzGrenze(text) ?: return null
        if (grenze > ERSTER_TEIL_MAX) return null
        val satz = text.substring(0, grenze)
        if (satz.contains('\n') || satz.startsWith("#") || satz.startsWith("- ") || satz.contains('<') || satz.contains('{') || satz.contains('`') || satz.contains('|') || satz.split("**").size % 2 == 0) return null
        return satz
    }

    private fun teileAnSatzgrenzen(absatz: String, maxZeichen: Int): List<String> {
        val saetze = Regex("(?<=[.!?])\\s+").split(absatz)
        val teile = mutableListOf<String>()
        val aktuell = StringBuilder()
        saetze.forEach { satz ->
            when {
                satz.length > maxZeichen -> {
                    if (aktuell.isNotEmpty()) {
                        teile += aktuell.toString().trim()
                        aktuell.clear()
                    }
                    // Ein einzelner Satz über der Grenze: hart schneiden ist das kleinere Übel
                    // gegenüber einer abgelehnten Anfrage.
                    satz.chunked(maxZeichen).forEach(teile::add)
                }
                aktuell.length + satz.length + 1 > maxZeichen -> {
                    teile += aktuell.toString().trim()
                    aktuell.clear()
                    aktuell.append(satz)
                }
                else -> {
                    if (aktuell.isNotEmpty()) aktuell.append(' ')
                    aktuell.append(satz)
                }
            }
        }
        if (aktuell.isNotEmpty()) teile += aktuell.toString().trim()
        return teile.filter(String::isNotBlank)
    }

    /** Sicherheitsgrenze der Sprachdienste. */
    const val MAX_ZEICHEN = 1000

    /** Grenzen für den vorgezogenen ersten Satz (siehe [ersterSatzSchnitt]). */
    private const val ERSTER_TEIL_MIN = 40
    private const val ERSTER_TEIL_MAX = 200
    private const val REST_MIN = 40
}
