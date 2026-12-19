package de.frank.module.transkriptionsmodul

import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/**
 * Sitzungsnummern der Aufnahmen dieses Prozesses. Android meldet Aufnahmen anderer Apps nur anonym; über die
 * Sitzungsnummer lässt sich eine eigene Aufnahme trotzdem von einer fremden (etwa Claudes Sprachchat) unterscheiden.
 * Nach dem Freigeben gilt eine Sitzung noch [NACHLAUF_MS] als eigen: Das Audiosystem meldet ihr Ende verzögert.
 */
object EigeneAufnahmen {
    private const val NACHLAUF_MS = 5_000L
    private val sitzungen = ConcurrentHashMap<Int, Long>()

    fun beginnt(sitzung: Int) {
        sitzungen[sitzung] = Long.MAX_VALUE
    }

    fun endet(sitzung: Int) {
        val jetzt = SystemClock.elapsedRealtime()
        sitzungen[sitzung] = jetzt
        sitzungen.entries.removeIf { it.value != Long.MAX_VALUE && jetzt - it.value > 60_000L }
    }

    fun eigen(sitzung: Int): Boolean {
        val ende = sitzungen[sitzung] ?: return false
        return ende == Long.MAX_VALUE || SystemClock.elapsedRealtime() - ende < NACHLAUF_MS
    }
}
