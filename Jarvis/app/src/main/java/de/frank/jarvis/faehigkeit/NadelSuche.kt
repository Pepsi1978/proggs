package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.auth.CodexModel
import de.frank.jarvis.auth.ModellMeldung
import de.frank.jarvis.auth.ModellPflicht
import kotlinx.coroutines.currentCoroutineContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * „Nadel im Heuhaufen“ (Franks Auftrag vom 12.12.2026): Verlangt Frank, in einem großen Bestand etwas ganz Bestimmtes zu finden,
 * führt Claude Opus 5.5 die Suche, nur für diese eine Runde (die Modellwahl in den Einstellungen bleibt). Das Chat-Modell erkennt
 * den Wunsch in natürlicher Sprache und ruft [WERKZEUG] vor jedem Suchzugriff auf; läuft die Runde nicht nachweislich mit Opus,
 * sucht es nicht, und Jarvis wiederholt die Frage mit Opus (vom Server bestätigt, ohne Ersatzmodell). Fehlt Opus oder das nötige
 * Suchwerkzeug, meldet Jarvis das, statt still mit einem anderen Modell zu suchen. Astra-Pflicht (Video, Suno, CAD) geht vor.
 */
object NadelSuche {
    const val WERKZEUG = "gezielte_suche"
    const val HINWEIS = "Für diese Suche wähle ich Claude Opus 5.5, weil es besonders gut darin ist, die Nadel im Heuhaufen zu finden."

    /** Wie Opus sucht und antwortet (geht mit dem Neustart und mit der Bestätigung des Werkzeugs an Opus). */
    const val REGELN = "Führe die Suche selbst mit den vorhandenen Jarvis-Werkzeugen (web_suche, web_seite_lesen, repo_lesen, ablage_lesen, mail_lesen, gedaechtnis_suchen …). " +
        "Hol nur die nötigen Treffer, lade keine ganzen Bestände und gib nichts an neue Dienste weiter. Prüfe jede Fundstelle nach (Seite lesen, Datei oder Eintrag öffnen). " +
        "Frank verlangt hier ausdrücklich überprüfbare Fundstellen: Antworte getrennt nach „Gefunden“ (mit Link, Dokument und Seite oder Repo-Pfad), " +
        "„Vermutung“ (als solche gekennzeichnet) und „Nicht gefunden“ (was du durchsucht hast). Erfinde keine Fundstelle."

    private const val BESTAETIGT = "Bestätigt: Diese gezielte Suche läuft mit Claude Opus 5.5, Frank sieht den Hinweis schon. Suche jetzt. "

    /**
     * Die Runde im Jarvis-Chat oder Sprachgespräch. [pflicht] = Neustart mit Opus (ModellPflicht, Suche aktiv von Anfang an);
     * [bereitsOpus] = Frank hat Opus ohnehin gewählt (dann zählt die Modellangabe des Servers, kein Neustart nötig).
     */
    class Lauf(
        val pflicht: Boolean,
        val bereitsOpus: Boolean,
        /** Neustart mit Opus vormerken: Ziel und Bestand für den Hinweis an Opus. */
        val anfordern: (ziel: String, bestand: String) -> Unit,
        /** Opus oder das Suchwerkzeug fehlt: Jarvis antwortet mit genau diesem Text. */
        val fehlt: (String) -> Unit,
        /** Den Hinweis einmal in den Chat schreiben, bevor gesucht wird. */
        val ansagen: suspend () -> Unit,
    ) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<Lauf>

        /** Die Suche läuft nachweislich mit Opus: Websuche ohne fremdes Modell, Hinweis vor dem ersten Werkzeug. */
        @Volatile var aktiv = pflicht
        /** Neustart verlangt oder nicht verfügbar: In dieser Runde sucht kein anderes Modell mehr. */
        @Volatile var gesperrt = false
        private val angesagt = AtomicBoolean(false)

        suspend fun ansagenEinmal() { if (angesagt.compareAndSet(false, true)) ansagen() }

        /** Vor jedem Werkzeugaufruf der Runde: null = ausführen, sonst der Grund der Ablehnung. */
        suspend fun vorWerkzeug(name: String): String? {
            if (name == WERKZEUG) return null
            if (gesperrt) return "Abgelehnt, nichts ausgeführt: Diese gezielte Suche führt nur Claude Opus 5.5. Rufe keine weiteren Werkzeuge auf."
            if (aktiv) ansagenEinmal()
            return null
        }
    }

    /** Was für [bestand] fehlt, für Frank in einem Satz; null = Opus und das Suchwerkzeug sind da. Rein, damit es als Unit-Test läuft. */
    fun fehlendes(bestand: String, anthropicSchluessel: Boolean, tavily: Boolean): String? = when {
        !anthropicSchluessel -> "Für diese gezielte Suche bräuchte ich Claude Opus 5.5, aber in Jarvis ist kein Anthropic-API-Schlüssel eingetragen (Einstellungen → Jarvis' Kopf). Ich habe deshalb nicht gesucht und kein anderes Modell genommen."
        istWeb(bestand) && !tavily -> "Für die gezielte Websuche mit Claude Opus 5.5 fehlt die Tavily-Suche (kein Schlüssel hinterlegt); die ChatGPT-Websuche würde mit einem anderen Modell suchen. Ich habe deshalb nicht gesucht."
        else -> null
    }

    fun istWeb(bestand: String): Boolean = bestand.trim().lowercase().let { it == "web" || it == "internet" }

    /** Hinweis an Opus beim Neustart. */
    fun auftrag(ziel: String, bestand: String): String =
        "\n\n(Gezielte Suche, Nadel im Heuhaufen: Jarvis hat dich, Claude Opus 5.5, für diese Suche gewählt; Frank sieht das schon. " +
            "Suchziel laut erster Einschätzung: ${ziel.trim().take(400)}. Bestand: ${bestand.trim().ifBlank { "nicht genannt" }.take(60)}. $REGELN)"

    /** Das Werkzeug: Annahme, Bestätigung oder ehrliche Absage. */
    suspend fun pruefen(context: Context, ziel: String, bestand: String): Ergebnis {
        val ctx = currentCoroutineContext()
        val lauf = ctx[Lauf] ?: return Ergebnis("Die gezielte Suche mit Claude Opus 5.5 gibt es nur im Jarvis-Chat und Sprachgespräch.", fehler = true, keineAenderung = true)
        if (ziel.isBlank()) return Ergebnis("Kein Suchziel: Frag Frank gezielt, was genau gefunden werden soll, statt zu suchen.", fehler = true, keineAenderung = true)
        if (lauf.gesperrt) return Ergebnis("Schon angenommen: Rufe keine weiteren Werkzeuge auf.", keineAenderung = true)
        val schluessel = de.frank.jarvis.data.settings.SecureSettings.get(context).anthropicApiKey.isNotBlank()
        val tavily = de.frank.jarvis.data.Einstellungen.get(context).suchSchluessel.isNotBlank()
        fehlendes(bestand, schluessel, tavily)?.let { grund ->
            lauf.gesperrt = true
            lauf.fehlt(grund)
            return Ergebnis("Nicht verfügbar, nichts gesucht: $grund Suche nicht mit einem anderen Modell oder Werkzeug weiter; antworte nur mit diesem Hinweis.", fehler = true, keineAenderung = true)
        }
        // Läuft die Runde schon mit Opus (Neustart oder Franks Wahl, vom Server gemeldet): Hinweis jetzt, dann sucht Opus selbst.
        if (lauf.aktiv || (lauf.bereitsOpus && ModellPflicht(CodexModel.OPUS).bestaetigt(ctx[ModellMeldung]?.modell))) {
            lauf.aktiv = true
            lauf.ansagenEinmal()
            return Ergebnis(BESTAETIGT + REGELN, keineAenderung = true)
        }
        lauf.gesperrt = true
        lauf.anfordern(ziel, bestand)
        return Ergebnis("Angenommen, noch nichts gesucht: Jarvis führt diese Suche gleich automatisch mit Claude Opus 5.5. " +
            "Rufe keine weiteren Werkzeuge auf und antworte nur: „Einen Moment, ich wechsle zu Claude Opus 5.5.“", keineAenderung = true)
    }
}

/** Das Werkzeug im Jarvis-Chat und Sprachgespräch (nicht im ChatGPT-Plugin, nicht bei Agenten). */
class NadelSucheFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "nadelsuche"
    override val name = "Gezielte Suche"
    override val beschreibung = "Nadel im Heuhaufen: gezielte Suche in großen Beständen mit Claude Opus 5.5."
    override val imPlugin: Boolean get() = false
    override val nurImGespraech: Boolean get() = true
    override val hinweise =
        "Verlangt Frank, in einem großen Bestand etwas ganz Bestimmtes zu finden (exakter Originalbeleg im Web, eine bestimmte Passage in vielen oder langen Dokumenten, " +
            "ein konkreter Eintrag in einer umfangreichen Ablage, eine bestimmte Stelle im Repository), rufst du ${NadelSuche.WERKZEUG} zuerst und allein auf, vor jedem Suchwerkzeug. " +
            "Nicht bei einem bloßen „such mal“, gewöhnlichen Webfragen, Zusammenfassungen oder kleinem Nachschlagen. Fehlt das konkrete Suchziel, frag Frank gezielt danach, statt zu suchen."

    override fun stoerung(): String? = null

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = NadelSuche.WERKZEUG,
            titel = "Gezielte Suche mit Claude Opus 5.5",
            beschreibung = "Jarvis: Vor einer gezielten Suche nach etwas ganz Bestimmtem in einem großen Bestand (Nadel im Heuhaufen) zuerst und allein aufrufen, vor jedem Suchzugriff. " +
                "Jarvis führt die Suche dann mit Claude Opus 5.5 (nur für diese Suche). Nicht für gewöhnliche Webfragen, Zusammenfassungen oder kleines Nachschlagen. " +
                "Ohne konkretes Suchziel nicht aufrufen, sondern Frank gezielt fragen.",
            schema = schema(
                "ziel" to text("Was genau gefunden werden soll, in Franks Sinn (z. B. „der Originalwortlaut des Zitats … mit Quelle“)."),
                "bestand" to text("Wo gesucht wird: web, dokumente, ablage, repo, mails, gedaechtnis oder sonstiges."),
                pflicht = listOf("ziel", "bestand"),
            ),
            // Nicht nurLesen: läuft nie gleichzeitig mit einem Suchwerkzeug desselben Schritts.
            nurLesen = false,
            taetigkeit = "wählt das Modell für die gezielte Suche",
        ) { a -> NadelSuche.pruefen(context, a.optString("ziel"), a.optString("bestand")) },
    )
}
