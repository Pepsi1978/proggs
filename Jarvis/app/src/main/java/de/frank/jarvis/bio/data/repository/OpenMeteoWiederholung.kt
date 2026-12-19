package de.frank.jarvis.bio.data.repository

import retrofit2.HttpException

/**
 * Open-Meteo antwortet gelegentlich genau zur vollen Stunde einige Sekunden lang mit HTTP 503 (Logbuch 18.12.2026 21:00:00 und
 * 21:00:02, 19.12.2026 09:00:00; derselbe Abruf gelang 25 Sekunden später). Vorübergehende Antworten (408, 425, 429, 500, 502,
 * 503, 504) werden darum nach einer Pause wiederholt, mit Retry-After, falls der Anbieter eines nennt. Alles andere
 * (andere 4xx, Transportfehler, Abbruch) geht sofort unverändert weiter. Ohne Android, darum per Unit-Test prüfbar.
 */
object OpenMeteoWiederholung {
    /** Pausen vor dem zweiten und dritten Versuch: zusammen 30 Sekunden, länger als die beobachtete Störung zur vollen Stunde. */
    val PAUSEN_MS = longArrayOf(10_000L, 20_000L)
    private const val RETRY_AFTER_MAX_MS = 60_000L
    private val VORUEBERGEHEND = setOf(408, 425, 429, 500, 502, 503, 504)

    /** HTTP-Code, wenn [t] eine vorübergehende Antwort des Anbieters ist, sonst null. */
    fun voruebergehenderCode(t: Throwable): Int? = (t as? HttpException)?.code()?.takeIf { it in VORUEBERGEHEND }

    /** Pause vor dem nächsten Versuch: Retry-After in Sekunden (1 bis 60 s), sonst die feste Staffel. */
    fun pauseMs(t: Throwable, versuch: Int): Long {
        val retryAfter = (t as? HttpException)?.response()?.headers()?.get("Retry-After")?.trim()?.toLongOrNull()
        return retryAfter?.let { (it * 1000).coerceIn(1_000L, RETRY_AFTER_MAX_MS) } ?: PAUSEN_MS[minOf(versuch, PAUSEN_MS.size - 1)]
    }

    /**
     * Führt [abruf] aus und wiederholt ihn bei vorübergehenden Antworten bis zu [PAUSEN_MS].size Mal. [vermerk] bekommt jeden
     * Zwischenversuch als Text (kein Fehler). Scheitert auch der letzte Versuch, geht dessen Ausnahme unverändert weiter.
     */
    suspend fun <T> abrufen(warten: suspend (Long) -> Unit, vermerk: (String) -> Unit, abruf: suspend () -> T): T {
        var versuch = 0
        while (true) {
            try {
                return abruf()
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                val code = voruebergehenderCode(t)
                if (code == null || versuch >= PAUSEN_MS.size) throw t
                val pause = pauseMs(t, versuch)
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
