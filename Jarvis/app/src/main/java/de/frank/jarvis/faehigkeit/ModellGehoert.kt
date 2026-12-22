package de.frank.jarvis.faehigkeit

import java.util.Locale

/**
 * Franks Antwort auf eine offene Auswahlfrage (Modell, CLI, Review), so wie die Mitschrift sie liefert: Er spricht fast immer ein,
 * deshalb zählt der Klang, nicht die Schreibweise („Oppos 5.5“, „Kimmi“, „Aragon“, „Kodex“, „Open Kot“). Vergleich je Wort über
 * die Kölner Phonetik und kleine Tippabstände, dazu die gesprochene Versionsnummer („… 5.5“ = Opus, „… 6.1“ = Sol).
 *
 * [antwort] ist streng: Als Wahl gilt nur eine reine Antwort aus dem Namen und Füllwörtern („nimm bitte Opus 5.6“). Jedes andere
 * Wort („Wie viele Tokens hat Opus verbraucht?“, „keinen Codex“) macht daraus keine Wahl. [modell] ist locker (für den Weg über das Modell).
 */
object ModellGehoert {
    private const val OPUS = ProgrammiererVorlage.MODELL_OPUS
    private const val SOL = ProgrammiererVorlage.MODELL_SOL
    private const val KIMI = ProgrammiererVorlage.MODELL_KIMI
    private const val NEON = ProgrammiererVorlage.MODELL_NEON
    /** Früherer Knopf; „Argon“ startet weiter Gemini 4 Argon (alte Karten, gesprochene Wahl). */
    private const val ARGON = ProgrammiererVorlage.MODELL_ARGON
    /** Ein anderes Gemini als Neon im Satz („Gemini 4 Hydrogen“, „Gemini Helium“, „Gemini 3.8 Flash“): dann ist „Gemini“ kein Beleg für Neon. */
    private val ANDERES_GEMINI = Regex("hydrogen|helium|carbon|flash|argon|aragon|\\b3\\s*[.,]\\s*8\\b")

    private val WORT = Regex("[a-zäöüß]+|\\d+")
    private val KIMI_K3 = Regex("\\bk\\s*3\\b(?![.,]\\s*1)")
    private val PRO = Regex("\\bpro\\b")
    private val KIMI_32 = Regex("\\bk?\\s*3\\s*[.,]?\\s*2\\b|drei\\s*(punkt|komma)?\\s*zwei")
    // Opus 5.6 (früher 5.5), Sol 6.2 (früher 6.1): die gezeigte und die gewohnte Fassung gelten beide.
    private val OPUS_ZAHL = Regex("\\b5\\s*[.,]\\s*[56]\\b|fünf\\s*(punkt|komma)?\\s*(fünf|sechs)")
    private val SOL_ZAHL = Regex("\\b6\\s*[.,]\\s*[12]\\b|sechs\\s*(punkt|komma)?\\s*(eins|zwei)")
    private val KIMI_ZAHL = Regex("\\b3\\s*[.,]\\s*1\\b|drei\\s*(punkt|komma)?\\s*eins")

    /** Wörter, die eine reine Antwort begleiten dürfen (Höflichkeit, „nimm“, Versionsangaben, Herstellernamen). */
    private val FUELLWOERTER = setOf(
        "ja", "jo", "okay", "ok", "oke", "gut", "bitte", "danke", "gerne", "gern", "nimm", "nehm", "nehme", "nehmen", "mit", "das", "den", "dem",
        "die", "der", "modell", "model", "version", "punkt", "komma", "fünf", "sechs", "eins", "zwei", "drei", "vier", "pro", "k", "claude", "gpt",
        "google", "kimmi", "mach", "machs", "starte", "start", "starten", "los", "wir", "ich", "es", "ist", "jetzt", "einfach", "lieber",
        "dann", "also", "mal", "will", "möchte", "hätte", "für", "auftrag", "jarvis", "hey", "hallo", "und", "im", "in", "cli", "bitteschön",
        "genau", "richtig", "klar", "sicher", "natürlich", "doch", "dafür", "nimmst", "nimmt", "verwende", "verwenden", "benutze", "benutzen",
    )

    private val NACH_MAXIMAL = setOf("50", "fünfzig", "100", "hundert", "review", "reviews", "code", "bitte", "ausführlich")

    /** Knopfwert, wenn [worte] eine reine Antwort auf die Frage der [stufe] ist (modell, cli, review, review_umfang), sonst leer. */
    fun antwort(worte: String?, stufe: String): String {
        val t = worte?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (t.isEmpty() || t.length > 60) return ""
        val woerter = WORT.findAll(t).map { it.value }.toList()
        if (woerter.isEmpty()) return ""
        val treffer = LinkedHashSet<String>()
        // „soll“ ist meist das Verb („Opus soll es sein“), als Modell zählt es nur allein.
        val soll = (stufe == "modell" || stufe.isEmpty()) && "soll" in woerter
        var i = 0
        var unbekannt = 0
        while (i < woerter.size) {
            val w = woerter[i]
            if (soll && (w == "soll" || w == "sein")) { i++; continue }
            val naechstes = woerter.getOrNull(i + 1)
            val wert = when (stufe) {
                "cli" -> when {
                    // „Open Code“ in zwei Wörtern.
                    naechstes != null && klingtWie(w, "open") && klingtWie(naechstes, "code") -> { i++; ProgrammierFaehigkeit.CLI_OPENCODE }
                    klingtWie(w, "opencode") -> ProgrammierFaehigkeit.CLI_OPENCODE
                    klingtWie(w, "codex") -> ProgrammierFaehigkeit.CLI_CODEX
                    // Gemini 4 Neon: „Antigravity“, auch als „Anti Gravity“ oder „agy“.
                    naechstes != null && klingtWie(w, "anti") && klingtWie(naechstes, "gravity") -> { i++; ProgrammierFaehigkeit.CLI_ANTIGRAVITY }
                    klingtWie(w, "antigravity") || w == "agy" -> ProgrammierFaehigkeit.CLI_ANTIGRAVITY
                    else -> null
                }
                "review" -> when (w) {
                    "ja", "jo", "jawohl", "gerne", "gern", "mit" -> "ja"
                    "nein", "nee", "ne", "kein", "keins", "keines", "keinen", "ohne", "nicht" -> "nein"
                    "standard", "normal" -> "standard"
                    "gründlich", "gründliches", "gründliche", "35", "fünfunddreißig" -> "gruendlich"
                    "ausführlich", "ausführliches", "50", "fünfzig", "100", "hundert" -> "sehr_ausfuehrlich"
                    // „maximal 10“ ist eine Obergrenze, keine Wahl der Stufe.
                    "maximal", "maximales", "maximale", "max" -> if (naechstes == null || naechstes in NACH_MAXIMAL) "sehr_ausfuehrlich" else return ""
                    else -> null
                }
                // Tablet-Frage der Vorabfrage (nur Jarvis, CLIs ohne Rückfrageweg): nur ein klares Ja oder Nein.
                "tablet" -> when (w) {
                    "ja", "jo", "jawohl", "gerne", "gern" -> "ja"
                    "nein", "nee", "ne", "nö", "nicht", "ohne", "nur", "kein", "keins", "keines", "keinen" -> "nein"
                    else -> null
                }
                "review_umfang" -> when (w) {
                    "standard", "normal", "normales" -> "standard"
                    "gründlich", "gründliches", "gründliche", "35", "fünfunddreißig" -> "gruendlich"
                    "ausführlich", "ausführliches", "50", "fünfzig", "100", "hundert" -> "sehr_ausfuehrlich"
                    // „Sehr“ allein meint die höchste Stufe, „sehr gründlich“ die mittlere.
                    "sehr" -> if (naechstes?.startsWith("gründlich") == true) null else "sehr_ausfuehrlich"
                    // „maximal 10“ ist eine Obergrenze, keine Wahl der Stufe.
                    "maximal", "maximales", "maximale", "max" -> if (naechstes == null || naechstes in NACH_MAXIMAL) "sehr_ausfuehrlich" else return ""
                    else -> null
                }
                else -> wortModell(w)
            }
            when {
                wert != null -> treffer += wert
                w in FUELLWOERTER || w.all { it.isDigit() } -> Unit
                stufe == "review" || stufe == "review_umfang" -> if (w !in setOf("review", "reviews", "code", "bitte", "sehr", "machen", "mach")) return ""
                stufe == "tablet" -> if (w !in setOf("tablet", "tablett", "auch", "aufs", "auf", "das", "dem", "installieren", "bitte", "handy")) return ""
                stufe == "modell" || stufe.isEmpty() -> unbekannt++
                else -> return ""
            }
            i++
        }
        // Ein einziges unverständliches Wort neben der Versionsnummer („Hoppers 5.5“) ist noch eine Antwort, sonst nicht.
        if (unbekannt > 0) return if (unbekannt == 1 && treffer.isEmpty()) zahlModell(t).orEmpty() else ""
        if (stufe == "tablet" && treffer.size > 1) return ""
        if (stufe == "review") {
            // „Ja, maximal“: der Umfang zählt; „Ja“ und „Nein“ zugleich ist keine Antwort.
            treffer.remove("ja").let { if (it && treffer.isEmpty()) treffer += "ja" }
            if ("nein" in treffer && treffer.size > 1) return ""
        }
        if (stufe == "modell" || stufe.isEmpty()) {
            if (KIMI in treffer && (kimiFlash(t) || (KIMI_K3.containsMatchIn(t) && !PRO.containsMatchIn(t)))) treffer -= KIMI
            if (NEON in treffer && "neon" !in woerter && ANDERES_GEMINI.containsMatchIn(t)) treffer -= NEON
            if (treffer.isEmpty()) zahlModell(t)?.let { treffer += it }
            if (treffer.isEmpty() && soll) treffer += SOL
        }
        return treffer.singleOrNull().orEmpty()
    }

    /** Locker: opus, sol, kimi, neon oder argon, wenn die kurze Antwort genau ein Modell nennt (auch zwischen anderen Wörtern), sonst leer. */
    fun modell(worte: String?): String {
        val t = worte?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (t.isEmpty() || t.length > 60) return ""
        val woerter = WORT.findAll(t).map { it.value }.toList()
        val treffer = woerter.mapNotNull { if (it == "soll") null else wortModell(it) }.toMutableSet()
        if (treffer.isEmpty() && "soll" in woerter) treffer += SOL
        if (KIMI in treffer && (kimiFlash(t) || (KIMI_K3.containsMatchIn(t) && !PRO.containsMatchIn(t)))) treffer -= KIMI
        if (NEON in treffer && "neon" !in woerter && ANDERES_GEMINI.containsMatchIn(t)) treffer -= NEON
        if (treffer.isEmpty()) zahlModell(t)?.let { treffer += it }
        return treffer.singleOrNull().orEmpty()
    }

    /** Kimi K3.2 Flash im Satz, auch verhört („Kimi Flasch“, „Kimi 3 2“): dann ist „Kimi“ kein Beleg für den Knopf Kimi K3.1 Pro. */
    private fun kimiFlash(t: String) = KIMI_32.containsMatchIn(t) || WORT.findAll(t).any { it.value[0] == 'f' && koelner(it.value) == FLASH }
    private val FLASH = koelner("flash")

    /** Meint die kurze Antwort eindeutig Kimi K3.2 Flash (das keinen eigenen Knopf hat)? */
    fun nurKimiFlash(worte: String?): Boolean {
        val t = OpenLauncherKatalog.gesprochen(worte?.trim().orEmpty()).lowercase(Locale.ROOT)
        return t.length <= 60 && kimiFlash(t) && !PRO.containsMatchIn(t) && !KIMI_ZAHL.containsMatchIn(t) &&
            WORT.findAll(t).mapNotNull { wortModell(it.value) }.toSet() == setOf(KIMI)
    }

    private fun zahlModell(t: String): String? = when {
        OPUS_ZAHL.containsMatchIn(t) -> OPUS
        SOL_ZAHL.containsMatchIn(t) -> SOL
        KIMI_ZAHL.containsMatchIn(t) -> KIMI
        else -> null
    }

    /** Das Modell, nach dem ein einzelnes Wort klingt, sonst null. */
    private fun wortModell(w: String): String? {
        if (w.length < 3 || w.all { it.isDigit() }) return null
        val code = koelner(w)
        return when {
            // „neon“ nur genau: „nein“ und „neun“ liegen eine Änderung daneben und kommen in Ja/Nein-Fragen vor.
            aehnlich(w, "gemini", 2) || w == "neon" -> NEON
            aehnlich(w, "argon", 1) || (code == "0746" && w[0] in "aeo") -> ARGON
            code == "018" && w.length <= 7 && (w[0] == 'o' || w.startsWith("ho")) -> OPUS
            code == "85" && w.length <= 4 && w[0] in "sz" -> SOL
            code == "46" && w.length <= 5 && w[0] in "kcgq" -> KIMI
            else -> null
        }
    }

    private fun klingtWie(w: String, ziel: String) = w == ziel || koelner(w) == koelner(ziel) || (w.length >= 4 && aehnlich(w, ziel, 1))

    /** Höchstens [grenze] Änderungen (Levenshtein) zwischen [a] und [b]. */
    private fun aehnlich(a: String, b: String, grenze: Int): Boolean {
        if (kotlin.math.abs(a.length - b.length) > grenze) return false
        var vorher = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val jetzt = IntArray(b.length + 1)
            jetzt[0] = i
            for (j in 1..b.length) jetzt[j] = minOf(vorher[j] + 1, jetzt[j - 1] + 1, vorher[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            vorher = jetzt
        }
        return vorher[b.length] <= grenze
    }

    /** Kölner Phonetik eines Worts (Ziffernfolge, gleiche Nachbarn zusammengefasst, Nullen außer am Anfang entfernt). */
    internal fun koelner(wort: String): String {
        val w = wort.lowercase(Locale.ROOT).replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "s").filter { it in 'a'..'z' }
        val roh = StringBuilder()
        for (i in w.indices) {
            val c = w[i]
            val vor = w.getOrNull(i - 1)
            val nach = w.getOrNull(i + 1)
            roh.append(when (c) {
                'a', 'e', 'i', 'j', 'o', 'u', 'y' -> "0"
                'h' -> ""
                'b' -> "1"
                'p' -> if (nach == 'h') "3" else "1"
                'd', 't' -> if (nach != null && nach in "csz") "8" else "2"
                'f', 'v', 'w' -> "3"
                'g', 'k', 'q' -> "4"
                'c' -> when {
                    i == 0 -> if (nach != null && nach in "ahkloqrux") "4" else "8"
                    vor != null && vor in "sz" -> "8"
                    nach != null && nach in "ahkoqux" -> "4"
                    else -> "8"
                }
                'x' -> if (vor != null && vor in "ckq") "8" else "48"
                'l' -> "5"
                'm', 'n' -> "6"
                'r' -> "7"
                's', 'z' -> "8"
                else -> ""
            })
        }
        val ohneDoppelte = StringBuilder()
        for (ch in roh) if (ohneDoppelte.isEmpty() || ohneDoppelte.last() != ch) ohneDoppelte.append(ch)
        if (ohneDoppelte.isEmpty()) return ""
        return ohneDoppelte.first().toString() + ohneDoppelte.substring(1).replace("0", "")
    }
}
