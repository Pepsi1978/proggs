package de.frank.jarvis.faehigkeit

import de.frank.jarvis.auth.AstraAnforderung
import de.frank.jarvis.auth.CodexModel
import de.frank.jarvis.auth.ModellPflicht
import kotlinx.coroutines.currentCoroutineContext

/**
 * Suno, Drucker-Skill und Videoanalyse laufen in Jarvis nur mit GPT-6.3 Astra (Franks Nachträge vom 12.12.2026). Läuft eine Runde mit
 * einem anderen Chat-Modell (Jarvis hat die Aufgabe vorab nicht erkannt), lehnt das Werkzeug ab, bevor es etwas tut; die Runde
 * läuft danach automatisch noch einmal mit Astra. Nie still mit einem anderen Modell weiterarbeiten.
 */
object AstraPflicht {
    const val HINWEIS = "Ich habe das Modell auf GPT‑6.3 Astra geändert."
    /** Art der Hinweis-Nachricht im Chat: nie im Verlauf fürs Modell, nie vorgelesen. */
    const val ART = "modellwechsel"

    /** null = die Runde läuft nachweislich mit Astra (Modellpflicht); sonst die Ablehnung für das Modell. */
    suspend fun pruefen(bereich: String): Ergebnis? {
        val ctx = currentCoroutineContext()
        if (ctx[ModellPflicht]?.modell == CodexModel.ASTRA) return null
        val anforderung = ctx[AstraAnforderung]
            ?: return Ergebnis("Abgelehnt: $bereich läuft in Jarvis nur mit GPT-6.3 Astra, und das ließ sich hier nicht sicherstellen. Sag Frank, er möge es im Jarvis-Chat erneut versuchen.", fehler = true, keineAenderung = true)
        anforderung.anfordern()
        return Ergebnis("Abgelehnt, nichts ausgeführt: $bereich läuft in Jarvis nur mit GPT-6.3 Astra. Jarvis wiederholt Franks Nachricht gleich automatisch mit GPT-6.3 Astra. " +
            "Rufe keine weiteren Werkzeuge auf und antworte nur: „Einen Moment, ich wechsle zu GPT-6.3 Astra.“", fehler = true, keineAenderung = true)
    }

    /** Erkennt am Wortlaut Arbeit mit Suno („Zuno“) oder dem Drucker-Skill im Handy (früher „CAD Skill“; der heißt jetzt so nur noch im CLI), damit die Runde gleich mit Astra beginnt. */
    private val STICHWORTE = Regex("""\b(suno|zuno|suhno|sunoh)\b|\bdrucker[ -]?skills?\b""", RegexOption.IGNORE_CASE)
    fun stichwort(text: String): Boolean = STICHWORTE.containsMatchIn(text)
}
