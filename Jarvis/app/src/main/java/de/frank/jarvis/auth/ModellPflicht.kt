package de.frank.jarvis.auth

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Diese Arbeit darf nur mit [modell] laufen (Videoanalyse, Suno, CAD Skill: GPT-6.3 Astra, Franks Nachträge vom 12.12.2026).
 * Jede Codex-Anfrage für dieses Modell gilt erst als ausgeführt, wenn der Server in `response.model` genau dieses Modell meldet;
 * sonst bricht sie ab, statt still mit einem anderen Modell weiterzumachen.
 */
class ModellPflicht(val modell: CodexModel) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ModellPflicht>

    /** Stimmt die Modellangabe des Servers mit dem verlangten Modell überein? Nur genau die Kennung oder mit Datum (…-JJJJ-MM-TT), nie „-mini“ o. Ä. */
    fun bestaetigt(gemeldet: String?): Boolean = !gemeldet.isNullOrBlank() &&
        Regex(Regex.escape(modell.apiId) + "(-\\d{4}-\\d{2}-\\d{2})?").matches(gemeldet)

    fun fehler(gemeldet: String?): CodexAuthException = CodexAuthException(
        AuthErrorKind.NETWORK,
        if (gemeldet.isNullOrBlank()) "${modell.anbieter.label} hat nicht bestätigt, dass ${modell.label} antwortet. Die Aufgabe wurde deshalb nicht mit einem anderen Modell ausgeführt; bitte gleich noch einmal versuchen."
        else "${modell.anbieter.label} hat statt ${modell.label} das Modell „$gemeldet“ geliefert. Die Aufgabe wurde deshalb nicht ausgeführt.",
    )
}

/**
 * Ein Werkzeug (Suno, CAD Skill) verlangt GPT-6.3 Astra, die Runde läuft aber mit einem anderen Modell: [anfordern] merkt das für
 * die Runde vor; sie läuft danach automatisch noch einmal mit Astra.
 */
class AstraAnforderung(val anfordern: () -> Unit) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<AstraAnforderung>
}

/**
 * Welches Modell der Server zuletzt in dieser Runde gemeldet hat (Anthropic: `message_start.message.model`). Die gezielte Suche
 * prüft daran, ob eine Runde mit Franks Wahl Claude Opus 5.5 wirklich mit Opus lief und nicht mit einem Ersatzmodell.
 */
class ModellMeldung : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ModellMeldung>
    @Volatile var modell: String? = null
}
