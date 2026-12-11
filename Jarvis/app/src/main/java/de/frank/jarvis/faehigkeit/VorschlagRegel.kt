package de.frank.jarvis.faehigkeit

import java.util.Locale

/**
 * Franks Regel vom 11.12.2026: Schlägt Jarvis selbst die Übergabe an den Programmierer vor und stimmt Frank zu, startet der Auftrag
 * ohne Modellwahl mit Claude Opus 5.5 und den Standardvorgaben. Direkte Aufträge von Frank behalten die Knöpfe.
 * Entschieden wird am gespeicherten Gespräch (übersteht Neustart und Gesprächsmodell-Wechsel), nicht an der Deutung des Modells.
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

    /** Bietet Jarvis' Antwort die Übergabe an den Programmierer an („Soll ich das an den Programmierer übergeben als Auftrag?“)? */
    fun angebot(text: String): Boolean {
        val t = normiert(text)
        // Die Frage selbst muss den Programmierer nennen; ein bloßer Bericht über einen Auftrag ist kein Angebot.
        return t.split(Regex("(?<=[?.!])\\s|\\n")).any { satz ->
            Regex("programmier").containsMatchIn(satz) &&
                (satz.trimEnd().endsWith("?") || Regex("\\b(soll ich|möchtest du|willst du|darf ich|sollen wir)\\b").containsMatchIn(satz))
        }
    }

    private val jaAnfang = setOf("ja", "jo", "jep", "jawohl", "gern", "gerne", "okay", "ok", "klar", "genau", "bitte", "mach", "machs", "mach's",
        "übergib", "übergebe", "übergeben", "schick", "schicke", "los", "super", "prima", "gut", "einverstanden", "sicher", "unbedingt", "auf jeden fall")
    private val vorbehalt = setOf("nein", "nee", "nö", "nicht", "kein", "keine", "keinen", "aber", "erst", "später", "warte", "stopp", "stop", "noch nicht", "lieber")

    /** Knappe, vorbehaltlose Zustimmung („Ja“, „Ja, übergib das bitte“, „Gerne, schick es an den Programmierer“). */
    fun zustimmung(zeile: String): Boolean {
        val t = normiert(zeile)
        val w = woerter(t)
        if (w.isEmpty() || w.size > 12 || '?' in t) return false
        if (w.first() !in jaAnfang && !t.startsWith("auf jeden fall")) return false
        return w.none { it in vorbehalt } && !t.contains("noch nicht")
    }

    /** Ein eigener, direkter Programmierauftrag von Frank („Programmiere in Jarvis …“, „Schick das an den Programmierer“). */
    fun direkterAuftrag(zeile: String): Boolean {
        if (ProgrammiererVorlage.aktiv(zeile)) return true
        val t = normiert(zeile).replace(Regex("^(hey |ok |okay )?jarvis[,:]?\\s*"), "").replace(Regex("^bitte\\s+"), "")
        return Regex("^(programmier(e)?|bau(e)?|änder(e)?|schick(e)?|übergib|gib|lass)\\b").containsMatchIn(t) &&
            Regex("programmier|\\bbau|änder|\\bein\\b").containsMatchIn(t)
    }

    /**
     * Stand für Franks aktuelle Nachricht (letzter Zug von [zuege], das gespeicherte Gespräch bis dahin): Zählt nur, wenn Jarvis'
     * letzte Antwort davor (oder, falls Jarvis erst eine kurze Rückfrage stellte, die Antwort davor) das Angebot war, Frank nicht selbst
     * den Auftrag erteilt hatte und seither weder ein Auftrag startete noch eine Modellkarte kam (dann ist das Angebot verbraucht).
     */
    fun stand(zuege: List<Zug>): String {
        val aktuell = zuege.lastOrNull()?.takeIf { it.vonMir } ?: return KEIN
        if (ProgrammiererVorlage.aktiv(aktuell.text)) return KEIN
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
                if (!zustimmung(antwort.text) || direkterAuftrag(aktuell.text)) return KEIN
                vorige.index to antwort.text
            }
            else -> return KEIN
        }
        // Seit dem Angebot ein Start, eine Modellkarte oder ein Bericht: verbraucht.
        val seither = davor.drop(angebotIndex + 1)
        if (seither.any { !it.vonMir && it.art in listOf(ProgrammierChat.ART_STATUS, ProgrammierChat.ART_MODELLWAHL, ProgrammierChat.ART_BERICHT) }) return KEIN
        // Hat Frank den Auftrag vor dem Angebot selbst erteilt, ist das Angebot nur die Bestätigung seines eigenen Auftrags.
        davor.take(angebotIndex).lastOrNull { it.vonMir }?.let { if (direkterAuftrag(it.text)) return KEIN }
        if (direkterAuftrag(zustimmungsText) && !zustimmung(zustimmungsText)) return KEIN
        // Eine Absage („Nein, …“, „Stopp“) gibt nie den Opus-Start frei, auch nicht mit vorschlag=true.
        if (woerter(zustimmungsText).firstOrNull() in setOf("nein", "nee", "nö", "stopp", "stop", "lass", "vergiss", "abbrechen")) return KEIN
        return if (zustimmung(zustimmungsText)) ZUGESTIMMT else OFFEN
    }
}
