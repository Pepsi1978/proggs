package de.frank.jarvis.faehigkeit

import okhttp3.Headers

/**
 * Hält die Abfragegrenzen von GitHub ein, statt an ihnen zu scheitern. Hintergrund (02.01.2027, 10:24:14): Die Code-Suche hat ein eigenes,
 * enges Kontingent von 10 Abfragen je Minute (alles andere 5000 je Stunde). ChatGPT suchte zehnmal in 32 Sekunden, die elfte Suche kam als
 * Fehler zurück. Jetzt merkt sich Jarvis je Kontingent, wann es wieder frei ist (GitHub nennt es in jeder Antwort), und wartet kurz darauf;
 * nur eine Sperre über [hoechstensMs] (etwa 60 Abfragen je Stunde ohne Schlüssel) bleibt ein Fehler, dann mit der Wartezeit.
 * Ohne Android, [uhr] und [warten] sind im Test ersetzbar. Ein Abbruch unterbricht das Warten (InterruptedException).
 */
class GithubTakt(
    private val uhr: () -> Long = System::currentTimeMillis,
    private val warten: (Long) -> Unit = { Thread.sleep(it) },
    private val hoechstensMs: Long = 65_000L,
) {
    private val gesperrtBis = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Führt [senden] aus, sobald das Kontingent von [topf] frei ist, und wiederholt es nach einer Abfragegrenze mit bekannter Wartezeit.
     * Insgesamt wird höchstens [hoechstensMs] gewartet. [gesperrt] macht aus der Restzeit den Fehler, [beiPause] erfährt jede Wartezeit.
     */
    fun <T> ausfuehren(topf: String, gesperrt: (Long) -> Exception, beiPause: (Long) -> Unit, senden: () -> T): T {
        var rest = hoechstensMs
        while (true) {
            val pause = (gesperrtBis[topf] ?: 0L) - uhr()
            if (pause > 0) {
                if (pause > rest) throw gesperrt(pause)
                beiPause(pause)
                warten(pause)
                rest -= pause
            }
            try {
                return senden()
            } catch (f: GithubAbfrage.GithubFehler) {
                val neu = f.warteMs ?: throw f
                merke(topf, neu)
                if (neu > rest) throw f
            }
        }
    }

    /** [topf] ist noch [warteMs] lang aufgebraucht. */
    fun merke(topf: String, warteMs: Long) { gesperrtBis[topf] = uhr() + warteMs }

    companion object {
        /** Das Kontingent, aus dem GitHub [pfad] bedient, je Schlüssel: Ein neuer Schlüssel hat sein eigenes. */
        fun topf(pfad: String, token: String): String =
            (if (pfad.startsWith("/search/code")) "code_search" else if (pfad.startsWith("/search/")) "search" else "core") + "|" + token.hashCode()

        /**
         * Wie lange das Kontingent laut [kopf] noch leer ist, null = nicht leer oder unbekannt. Retry-After geht vor; x-ratelimit-reset gilt nur
         * bei aufgebrauchtem Kontingent und wird gegen GitHubs eigene Uhr (Date) gerechnet, damit eine falsch gehende Handyuhr nichts verschiebt.
         */
        fun warteMs(kopf: Headers, jetztMs: Long): Long? {
            kopf["retry-after"]?.trim()?.toLongOrNull()?.let { return (it * 1000).coerceAtLeast(MINDEST_MS) }
            if (kopf["x-ratelimit-remaining"]?.trim() != "0") return null
            val frei = kopf["x-ratelimit-reset"]?.trim()?.toLongOrNull() ?: return null
            return (frei * 1000 - (kopf.getDate("Date")?.time ?: jetztMs) + MINDEST_MS).coerceAtLeast(MINDEST_MS)
        }

        /** Mindestpause und Zuschlag: Zurückgesetzt wird zur vollen Sekunde. */
        private const val MINDEST_MS = 1_000L
    }
}
