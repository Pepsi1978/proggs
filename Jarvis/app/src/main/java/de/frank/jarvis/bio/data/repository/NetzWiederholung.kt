package de.frank.jarvis.bio.data.repository

import java.io.IOException

/**
 * Ein reiner Leseabruf, der an der Verbindung scheitert (Zeitüberschreitung, Abriss), wird genau einmal wiederholt. Hintergrund
 * (26.12.2026, 14:52:46 bis 14:54:01): Ein einziger Whoop-Abruf blieb ohne Antwort hängen, sonst dauern alle zusammen ein bis zwei
 * Sekunden. Er durfte bis zu 90 Sekunden warten, das Zeitlimit der Quelle (75 s) kam zuerst, und für einen zweiten Versuch blieb keine Zeit.
 * Nie für den Token-Refresh: Der tauscht den Refresh-Token und hat seine eigenen Regeln (OAuthService).
 */
object NetzWiederholung {
    /** Kurze Pause: In dieser Zeit erkennt OkHttp die tote Verbindung und öffnet für den zweiten Versuch eine neue. */
    const val PAUSE_MS = 1_500L

    suspend fun <T> lesen(warten: suspend (Long) -> Unit, vermerk: (IOException) -> Unit, abruf: suspend () -> T): T =
        try {
            abruf()
        } catch (e: IOException) {
            vermerk(e)
            warten(PAUSE_MS)
            abruf()
        }
}
