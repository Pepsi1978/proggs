package de.frank.jarvis.faehigkeit

import java.util.Locale

/**
 * Franks Regel vom 11.12.2026: Schlägt Jarvis selbst die Übergabe an den Programmierer vor und stimmt Frank zu, startet der Auftrag
 * ohne Modellwahl mit Claude Opus und den Standardvorgaben. Direkte Aufträge von Frank behalten in der App die Knöpfe; über das Plugin
 * (Claude, ChatGPT) starten sie seit 19.12.2026 ohne genanntes Modell mit dem neuesten Opus (standardOpus in [ProgrammierFaehigkeit]).
 * Entschieden wird am gespeicherten Gespräch (übersteht Neustart und Gesprächsmodell-Wechsel), nicht an der Deutung des Modells.
 * Im Zweifel KEIN: Dann kommt wie bisher die Karte, nie ein ungewollter Opus-Start.
 */
object VorschlagRegel {
    /** Kein Angebot von Jarvis im Blick. */
    const val KEIN = "kein"
    /** Jarvis hat angeboten, Franks Antwort ist aber keine eindeutige Zustimmung: Dann entscheidet die Angabe vorschlag des Modells. */
    const val OFFEN = "offen"
    /** Jarvis hat angeboten und Frank hat knapp zugestimmt. */
    const val ZUGESTIMMT = "zugestimmt"

    data class Zug(val vonMir: Boolean, val art: String, val text: String)

    private fun normiert(text: String) = text.lowercase(Locale.GERMAN).replace(Regex("\\s+"), " ").trim()
    private fun woerter(text: String) = normiert(text).split(Regex("[\\s,.!?;:]+")).filter { it.isNotEmpty() }

    /** Worum es im Angebot geht: Übergabe eines Auftrags, nicht Nachtrag, Rückfrage oder Stand einer laufenden Sitzung. */
    private val uebergabeWort = Regex("programmier|auftrag|umsetzen lassen|übergeb|claude code|\\bopus\\b")
    private val keinNeuerAuftrag = Regex("nachtrag|nachfrag|bescheid|\\bstatus|wie weit|\\bstand\\b|fragen, (wie|ob|was|warum)")
    private val angebotsFrage = Regex("\\b(soll ich|möchtest du|willst du|darf ich|sollen wir|wollen wir)\\b")

    /** Bietet Jarvis' Antwort die Übergabe an den Programmierer an („Soll ich das an den Programmierer übergeben als Auftrag?“)? */
    fun angebot(text: String): Boolean {
        val t = normiert(text)
        return t.split(Regex("(?<=[?.!])\\s")).any { satz ->
            uebergabeWort.containsMatchIn(satz) && !keinNeuerAuftrag.containsMatchIn(satz) &&
                (satz.trimEnd().endsWith("?") || angebotsFrage.containsMatchIn(satz))
        }
    }

    private val jaAnfang = setOf("ja", "jo", "jep", "jawohl", "gern", "gerne", "okay", "ok", "klar", "genau", "bitte", "mach", "machs", "mach's",
        "übergib", "übergebe", "übergeben", "schick", "schicke", "los", "super", "prima", "gut", "einverstanden", "sicher", "unbedingt", "lass")
    private val vorbehalt = setOf("nein", "nee", "nö", "nicht", "kein", "keine", "keinen", "aber", "erst", "später", "warte", "stopp", "stop", "lieber",
        "sein", "stattdessen", "statt", "anders", "außerdem", "zusätzlich")
    private val absage = setOf("nein", "nee", "nö", "stopp", "stop", "vergiss", "abbrechen", "nicht")

    /** Knappe, vorbehaltlose Zustimmung („Ja“, „Ja, übergib das bitte“, „Lass das den Programmierer machen“). */
    fun zustimmung(zeile: String): Boolean {
        val t = normiert(zeile)
        val w = woerter(t)
        if (w.isEmpty() || w.size > 12 || '?' in t) return false
        if (w.first() !in jaAnfang && !t.startsWith("auf jeden fall")) return false
        return w.none { it in vorbehalt } && !eigeneVorgabe(t) && !eigenerInhalt(t)
    }

    /**
     * Zustimmung auch mit Zusätzen: Ist der erste Satz eine knappe Zustimmung („Ja, das kannst du bitte übergeben. Außerdem fehlt …“),
     * gilt das Ganze als Ja zum Angebot; die Zusätze gehören in den Auftrag.
     */
    fun zustimmungMitZusatz(zeile: String): Boolean =
        zustimmung(zeile) || zustimmung(normiert(zeile).split(Regex("(?<=[.!])\\s")).first())

    /** Absage auf das Angebot („Nein“, „Vergiss es“, „Lass es sein“). */
    fun absage(zeile: String): Boolean {
        val t = normiert(zeile)
        return woerter(t).firstOrNull() in absage || Regex("\\blass (es|das|mal)\\b.*\\bsein\\b|\\bnicht nötig\\b").containsMatchIn(t)
    }

    /**
     * Nennt Frank selbst ein anderes Modell, ein CLI, einen Effort, ein Profil, einen Modus oder einen Rechner? Dann gilt seine Angabe
     * (bisheriger Weg), nicht der Opus-Automatismus. „Opus“ oder „Claude“ zählt nicht: Das ist ja gerade der Standard.
     */
    fun eigeneVorgabe(zeile: String): Boolean = Regex(
        "\\b(sol|gpt|astra|terra|luna|kimi|k3|flash|gemini|neon|helium|argon|hydrogen|fable|sonnet|haiku|codex|opencode|open code|antigravity|effort|profil|modus|" +
            "minimal|strikt|gründlich|schnellmodus|cloud|server|windows|power-?pc|laptop)\\b"
    ).containsMatchIn(normiert(zeile))

    private val fuellwort = setOf("das", "es", "ihn", "bitte", "mal", "so", "jetzt", "gleich", "doch", "ruhig", "dann", "auch", "gerne", "gern", "jarvis",
        "an", "den", "dem", "programmierer", "weiter", "machen", "lassen", "ab", "damit")

    /** Verlangt [zeile] (nach einem führenden „Ja“/„Okay“) selbst einen Inhalt („Okay, programmiere stattdessen in Aufgaben einen Filter“)? */
    fun eigenerInhalt(zeile: String): Boolean {
        val t = normiert(zeile).replace(Regex("^((ja|jo|okay|ok|gut|gerne|gern|klar|super|genau|hey|jarvis)[ ,.!]+)+"), "")
        val m = Regex("^(bitte\\s+)?(programmier(e|t)?|bau(e|t)?|änder(e|t)?|mach(e|t)?|füg(e|t)?|erstell(e|t)?|entfern(e|t)?|ergänz(e|t)?|implementier(e|t)?|" +
            "korrigier(e|t)?|reparier(e|t)?)\\b").find(t) ?: return false
        // Was nach dem Verb kommt, ohne Füllwörter und ohne bloße Ortsangabe („in Jarvis“): Bleibt Inhalt, ist es ein eigener Auftrag.
        val rest = t.substring(m.range.last + 1).replace(Regex("\\b(in|für|bei) [^\\s,.;:!?]+"), " ")
        return woerter(rest).count { it !in fuellwort } >= 2
    }

    /** Ein eigener, direkter Programmierauftrag von Frank („Programmiere in Jarvis …“, „Mach in Jarvis einen Knopf“, „Schick das an den Programmierer“). */
    fun direkterAuftrag(zeile: String): Boolean {
        if (ProgrammiererVorlage.aktiv(zeile)) return true
        val t = normiert(zeile).replace(Regex("^(hey |ok |okay )?jarvis[,:]?\\s*"), "").replace(Regex("^bitte\\s+"), "")
        if (Regex("^(schick(e)?|übergib|gib|lass)\\b").containsMatchIn(t) && t.contains("programmier")) return true
        if (Regex("\\b(kannst du|könntest du|ich (hätte gern|will|möchte|wünsche mir))\\b.{0,80}(programmier|einbau|\\bbau|änder|hinzufüg|implementier|ergänz)")
                .containsMatchIn(t)) return true
        return eigenerInhalt(t)
    }

    private val verbrauchend = listOf(ProgrammierChat.ART_STATUS, ProgrammierChat.ART_MODELLWAHL, ProgrammierChat.ART_BERICHT)

    /**
     * Stand für Franks aktuelle Nachricht (letzter Zug von [zuege], das gespeicherte Gespräch bis dahin): Zählt nur, wenn Jarvis'
     * letzte Antwort davor (oder, falls Jarvis erst eine kurze Rückfrage stellte, die Antwort davor) das Angebot war, Frank nicht selbst
     * den Auftrag erteilt hatte und seither weder ein Auftrag startete noch eine Modellkarte kam (dann ist das Angebot verbraucht).
     */
    fun stand(zuege: List<Zug>): String {
        val aktuell = zuege.lastOrNull()?.takeIf { it.vonMir } ?: return KEIN
        if (ProgrammiererVorlage.aktiv(aktuell.text) || absage(aktuell.text) || eigeneVorgabe(aktuell.text)) return KEIN
        val davor = zuege.dropLast(1)
        val antworten = davor.withIndex().filter { !it.value.vonMir && it.value.art == "antwort" && !it.value.text.startsWith("🔊") }
        val letzte = antworten.lastOrNull() ?: return KEIN
        // Fall 1: Die letzte Antwort ist das Angebot, Franks Nachricht antwortet darauf.
        // Fall 2: Frank stimmte zu, Jarvis fragte kurz zurück (etwa „Für welche App?“), Frank antwortet darauf.
        val (angebotIndex, zustimmungsText) = when {
            angebot(letzte.value.text) -> letzte.index to aktuell.text
            letzte.value.text.trimEnd().endsWith("?") -> {
                val vorige = antworten.dropLast(1).lastOrNull() ?: return KEIN
                if (!angebot(vorige.value.text)) return KEIN
                val antwort = davor.subList(vorige.index + 1, letzte.index).lastOrNull { it.vonMir } ?: return KEIN
                if (!zustimmungMitZusatz(antwort.text) || direkterAuftrag(aktuell.text) || absage(aktuell.text)) return KEIN
                vorige.index to antwort.text
            }
            else -> return KEIN
        }
        // Seit dem Angebot ein Start, eine Modellkarte oder ein Bericht: verbraucht.
        if (davor.drop(angebotIndex + 1).any { !it.vonMir && it.art in verbrauchend }) return KEIN
        // Hat Frank den Auftrag vor dem Angebot selbst erteilt (auch mit Rückfragen dazwischen), ist das Angebot nur die Bestätigung
        // seines eigenen Auftrags. Geprüft werden seine Nachrichten seit dem letzten Start bzw. der letzten Karte, höchstens vier.
        val seitStart = davor.take(angebotIndex).let { l -> l.drop(l.indexOfLast { !it.vonMir && it.art in verbrauchend } + 1) }
        if (seitStart.filter { it.vonMir }.takeLast(4).any { direkterAuftrag(it.text) }) return KEIN
        if (absage(zustimmungsText) || eigeneVorgabe(zustimmungsText) || eigenerInhalt(zustimmungsText)) return KEIN
        if (Regex("\\b(stattdessen|statt)\\b").containsMatchIn(normiert(zustimmungsText))) return KEIN
        return if (zustimmungMitZusatz(zustimmungsText)) ZUGESTIMMT else OFFEN
    }
}
