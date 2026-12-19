package de.frank.jarvis.bio.data.repository

import retrofit2.HttpException

/**
 * Open-Meteo antwortet gelegentlich genau zur vollen Stunde einige Sekunden lang mit HTTP 503 (Logbuch 18.12.2026 21:00:00 und
 * 21:00:02, 19.12.2026 09:00:00; derselbe Abruf gelang 25 Sekunden später). Vorübergehende Antworten (408, 425, 429, 500, 502,
 * 503, 504) werden darum nach einer Pause wiederholt, mit Retry-After, falls der Anbieter eines nennt. Alles andere
 * (andere 4xx, Transportfehler, Abbruch) geht sofort unverändert weiter. Ohne Android, darum per Unit-Test prüfbar.
 */
object OpenMeteoWiederholung {
    /**
     * Pausen vor dem zweiten und dritten Versuch: zusammen 25 Sekunden, so lang wie die beobachtete Störung zur vollen Stunde.
     * [BUDGET_MS] deckelt die Summe auch mit Retry-After, denn der Trainings-Abgleich hat insgesamt nur 75 Sekunden
     * (ForegroundSyncManager.QUELLEN_ZEITLIMIT_MS) und muss Health Connect und die übrigen Trainings mit schaffen.
     */
    val PAUSEN_MS = longArrayOf(8_000L, 17_000L)
    const val BUDGET_MS = 25_000L
    private const val RETRY_AFTER_MAX_MS = 15_000L
    private val VORUEBERGEHEND = setOf(408, 425, 429, 500, 502, 503, 504)

    /** HTTP-Code, wenn [t] eine vorübergehende Antwort des Anbieters ist, sonst null. */
    fun voruebergehenderCode(t: Throwable): Int? = (t as? HttpException)?.code()?.takeIf { it in VORUEBERGEHEND }

    /** Pause vor dem nächsten Versuch: Retry-After in Sekunden (1 bis 15 s), sonst die feste Staffel. */
    fun pauseMs(t: Throwable, versuch: Int): Long {
        val retryAfter = (t as? HttpException)?.response()?.headers()?.get("Retry-After")?.trim()?.toLongOrNull()
        return retryAfter?.let { (it * 1000).coerceIn(1_000L, RETRY_AFTER_MAX_MS) } ?: PAUSEN_MS[minOf(versuch, PAUSEN_MS.size - 1)]
    }

    /**
     * Führt [abruf] aus und wiederholt ihn bei vorübergehenden Antworten bis zu [PAUSEN_MS].size Mal, solange die Pausen
     * zusammen [BUDGET_MS] nicht überschreiten; [wiederholen] = false ruft genau einmal ab. [vermerk] bekommt jeden
     * Zwischenversuch als Text (kein Fehler). Scheitert auch der letzte Versuch, geht dessen Ausnahme unverändert weiter.
     */
    suspend fun <T> abrufen(warten: suspend (Long) -> Unit, vermerk: (String) -> Unit, wiederholen: Boolean = true, abruf: suspend () -> T): T {
        var versuch = 0
        var gewartet = 0L
        while (true) {
            try {
                return abruf()
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                val code = voruebergehenderCode(t)
                if (!wiederholen || code == null || versuch >= PAUSEN_MS.size) throw t
                val pause = pauseMs(t, versuch)
                if (gewartet + pause > BUDGET_MS) throw t
                gewartet += pause
                vermerk("Open-Meteo antwortet mit HTTP $code, Versuch ${versuch + 2} von ${PAUSEN_MS.size + 1} in ${pause / 1000} s")
                warten(pause)
                versuch++
            }
        }
    }
}

/**
 * Open-Meteo war auch nach allen Wiederholungen nur vorübergehend gestört (HTTP [code]). Der Fehler ist bereits gemeldet; der
 * Aufrufer lässt das Training offen, damit der nächste Abgleich das Wetter nachholt, statt es als abgerufen zu markieren.
 */
class OpenMeteoVoruebergehendGestoert(val code: Int, ursache: Throwable) : Exception("Open-Meteo vorübergehend gestört (HTTP $code)", ursache)
