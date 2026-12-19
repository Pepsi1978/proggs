package de.frank.jarvis.bio

import de.frank.jarvis.bio.data.local.entities.AmazfitWorkoutEntity
import de.frank.jarvis.bio.presentation.amazfit.sourceLabel
import de.frank.jarvis.bio.presentation.dashboard4.vo2MaxFehlgrund

/**
 * Prüft nach jedem Trainings-Abgleich, ob die Läufe der letzten [FENSTER_MS] vollständig vorliegen (Franks Auftrag vom
 * 19.12.2026, Anlass: Lauf vom 18.12.2026 ohne Polar-Daten, nur Teildaten aus Zepp, keine Meldung).
 *
 * Ein Lauf gilt als unvollständig, wenn ein Pflichtwert fehlt ([fehlendeWerte]) oder Polar die führende Quelle ist, der Lauf
 * aber nur aus einer anderen App stammt. Teildaten anderer Anbieter verdecken einen fehlenden Polar-Abgleich so nicht mehr.
 * Reine Funktion ohne Android: dieselbe Rechnung für Abgleich, Meldung und Detailansicht. Werte werden nie erfunden; was
 * nachträglich in Health Connect ankommt, ergänzt den vorhandenen Lauf ([AmazfitRepository.mergeFromHealthConnect]).
 */
object LaufVollstaendigkeit {
    /** Nur jüngere Läufe: Health Connect wird ohnehin nur 30 Tage zurück abgeglichen, ältere Lücken heilen nicht mehr. */
    const val FENSTER_MS = 14L * 86_400_000L
    /** Normale Übertragungsverzögerung (Uhr → Polar Flow → Health Connect): so lange nach Laufende gilt eine Lücke als „wartet noch“. */
    const val NACHFRIST_MS = 3L * 3_600_000L
    /** Polar gilt als erwartete Quelle, wenn in diesem Zeitraum mindestens ein Training aus Polar kam. */
    const val POLAR_ERWARTET_MS = 60L * 86_400_000L

    enum class Zustand { WARTET, NETZ, FEHLER }

    data class Luecke(
        val trackId: String,
        val startMs: Long,
        val sportName: String,
        val fehlt: List<String>,
        val polarFehlt: Boolean,
        /** Klarname der Quelle, aus der die vorhandenen Werte stammen (z. B. „Zepp“). */
        val quelle: String,
        val vo2Grund: String?,
        val zustand: Zustand,
    ) {
        /** Gleiche Lücke = gleicher Schlüssel: dieselbe ungelöste Störung wird nur einmal gemeldet. */
        val schluessel: String get() = "$trackId|${fehlt.sorted().joinToString(",")}|$polarFehlt"
    }

    fun istLauf(sportName: String?): Boolean {
        val s = sportName?.lowercase() ?: return false
        if ("walk" in s || "wander" in s || "gehen" in s) return false
        return "lauf" in s || "trail" in s || "run" in s
    }

    fun istPolar(w: AmazfitWorkoutEntity): Boolean {
        val s = w.source?.lowercase().orEmpty()
        return s.startsWith("polar") || s.startsWith("health_connect:fi.polar")
    }

    /** Polar ist Franks führende Quelle, sobald in den letzten 60 Tagen ein Training aus Polar kam. */
    fun polarErwartet(alle: List<AmazfitWorkoutEntity>, jetztMs: Long): Boolean =
        alle.any { istPolar(it) && it.startMs >= jetztMs - POLAR_ERWARTET_MS }

    /** Pflichtwerte eines Laufs, die fehlen (lesbare Namen). Höhe, Route und Trainingseffekt fehlen auch bei vollständigen Läufen. */
    fun fehlendeWerte(w: AmazfitWorkoutEntity): List<String> = buildList {
        if ((w.durationSeconds ?: 0L) <= 0L) add("Dauer")
        if ((w.distanceMeters ?: 0.0) <= 0.0) add("Distanz")
        if (w.avgHeartRate == null) add("Durchschnittspuls")
        if (w.maxHeartRate == null) add("Maximalpuls")
        if (w.heartRateSeriesJson.isNullOrBlank() || w.heartRateSeriesJson.length <= 2) add("Pulsverlauf")
        if (w.avgPaceSecPerKm == null) add("Pace")
        if (w.calories == null) add("Kalorien")
    }

    /** Lücke eines einzelnen Laufs oder null (vollständig, kein Lauf, zu alt, bewusst geschützt). */
    fun pruefe(w: AmazfitWorkoutEntity, polarErwartet: Boolean, jetztMs: Long, internet: Boolean): Luecke? {
        if (!istLauf(w.sportName)) return null
        if (w.startMs < jetztMs - FENSTER_MS) return null
        // Strava und von Frank selbst korrigierte Läufe werden beim Abgleich bewusst nicht überschrieben, also auch nicht bemängelt.
        if (w.source == "strava" || w.manualOverridesMs != null) return null
        val fehlt = fehlendeWerte(w)
        val polarFehlt = polarErwartet && !istPolar(w)
        if (fehlt.isEmpty() && !polarFehlt) return null
        val ende = w.endMs.takeIf { it > w.startMs } ?: (w.startMs + (w.durationSeconds ?: 0L) * 1000L)
        val zustand = when {
            jetztMs - ende < NACHFRIST_MS -> Zustand.WARTET
            !internet -> Zustand.NETZ
            else -> Zustand.FEHLER
        }
        return Luecke(
            trackId = w.trackId, startMs = w.startMs, sportName = w.sportName ?: "Lauf", fehlt = fehlt, polarFehlt = polarFehlt,
            quelle = sourceLabel(w.source), vo2Grund = vo2MaxFehlgrund(w), zustand = zustand,
        )
    }

    /** Alle Lücken der jüngsten Läufe, neueste zuerst. */
    fun pruefe(alle: List<AmazfitWorkoutEntity>, jetztMs: Long, internet: Boolean): List<Luecke> {
        val polar = polarErwartet(alle, jetztMs)
        return alle.mapNotNull { pruefe(it, polar, jetztMs, internet) }.sortedByDescending { it.startMs }
    }

    private fun wann(ms: Long): String {
        val z = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
        return "%02d.%02d. um %02d:%02d Uhr".format(z.dayOfMonth, z.monthValue, z.hour, z.minute)
    }

    /** Was fehlt, in einem Satz (ohne Ursache und Handlung). */
    fun wasFehlt(l: Luecke): String = buildString {
        append(l.sportName).append(" vom ").append(wann(l.startMs)).append(": ")
        val teile = buildList {
            if (l.polarFehlt) add("keine Polar-Daten, vorhanden sind nur Teildaten aus ${l.quelle}")
            if (l.fehlt.isNotEmpty()) add("es fehlen " + l.fehlt.joinToString(", "))
            if (l.vo2Grund != null) add("VO2max nicht berechenbar (${l.vo2Grund})")
        }
        append(teile.joinToString("; ")).append('.')
    }

    /**
     * Vollständige Fehlermeldung: was fehlt, welche Quelle, was Frank tun kann. Eine Ursache wird nur als gesichert genannt, wenn
     * Jarvis sie feststellen kann ([fehlendeRechte] aus Health Connect); die Polar-Anmeldung kann Jarvis nicht sehen.
     */
    fun meldung(l: Luecke, fehlendeRechte: List<String>): String = buildString {
        append(wasFehlt(l))
        when {
            fehlendeRechte.isNotEmpty() ->
                append(" Gesicherte Ursache: Jarvis fehlt in Health Connect die Leseberechtigung für ")
                    .append(fehlendeRechte.joinToString(", ")).append(". Bitte in Health Connect für Jarvis erlauben.")
            l.polarFehlt ->
                append(" Polar Flow hat diesen Lauf nicht an Health Connect übertragen. Mögliche Ursachen: Abmeldung in Polar Flow, ")
                    .append("Uhr nicht synchronisiert oder Health-Connect-Freigabe in Polar Flow aus. Bitte Polar Flow öffnen, Anmeldung ")
                    .append("und Synchronisierung prüfen und danach unter Biomarker aktualisieren; Jarvis ergänzt den Lauf dann selbst.")
            else ->
                append(" ${l.quelle} hat diese Werte nicht an Health Connect übertragen. Bitte die Synchronisierung in ${l.quelle} ")
                    .append("prüfen und danach unter Biomarker aktualisieren; Jarvis ergänzt den Lauf dann selbst.")
        }
    }

    /** Kurzer Hinweis für die Quellenzeile, solange die Lücke noch als normale Verzögerung oder Netzunterbrechung gilt. */
    fun hinweis(l: Luecke): String = when (l.zustand) {
        Zustand.WARTET -> wasFehlt(l).removeSuffix(".") + " – wartet noch auf die Übertragung (normal bis 3 Stunden nach dem Lauf)"
        Zustand.NETZ -> wasFehlt(l).removeSuffix(".") + " – kein nutzbares Internet, wird beim nächsten Abgleich mit Netz nachgeholt"
        Zustand.FEHLER -> wasFehlt(l)
    }
}
