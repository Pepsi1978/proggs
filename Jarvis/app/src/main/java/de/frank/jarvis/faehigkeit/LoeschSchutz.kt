package de.frank.jarvis.faehigkeit

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Löschen per Sprache nur nach Franks ausdrücklichem Ja (Franks Regel vom 19.12.2026, Schutz vor Hörfehlern der Spracherkennung).
 * Sitzt an den beiden Stellen, an denen ein Modell Werkzeuge aufruft: [de.frank.jarvis.agent.JarvisAgent] (Jarvis selbst) und
 * [de.frank.jarvis.mcp.McpServer] (Claude, ChatGPT, Jarvis Mac/Windows). Die Fingerbedienung der App ruft die Daten direkt auf
 * und bleibt davon unberührt.
 *
 * Ablauf: Der erste löschende Aufruf führt nie aus. Er merkt sich Werkzeug und Angaben zehn Minuten lang und bittet das Modell, Frank zu
 * fragen. Im eigenen Gespräch von Jarvis bestätigt Franks nächste Nachricht („ja“) den erneuten Aufruf mit denselben Angaben (der Code reist im
 * Verlauf nicht mit); über das Plugin braucht der zweite Aufruf den Code und mindestens [PLUGIN_MINDESTENS_MS] Abstand. Hintergrund-Agenten
 * löschen nie. Nicht abgedeckt: Werkzeuge, die JarvisMac/JarvisWindows selbst ausführen (ihr AblageAbgleich), erreichen das Handy nicht.
 *
 * Was als Löschen gilt, erkennt die Prüfung ohne Zutun des Werkzeugs (auch für künftige Werkzeuge, im Zweifel als Löschen):
 * ein Werkzeugname mit „loeschen“, „vergessen“, „entfernen“ oder „verdichten“, ein Feld mit einem solchen Namen und echtem Wert
 * („loeschen“: „ja“, „leeren“: „satz“) oder ein Auswahlwert aus dem Schema wie „loeschen“, „ausloesung_entfernen“, „verwerfen“.
 * Ein Werkzeug, bei dem das nicht passt, setzt [Werkzeug.loeschPruefung].
 */
object LoeschSchutz {
    /** Das Feld, mit dem das Modell den Code der Rückfrage zurückgibt; jedes löschfähige Werkzeug bekommt es ins Schema. */
    const val FELD = "loeschen_bestaetigt"

    /** Steht nach Franks Ja in den Angaben, die das Werkzeug bekommt (eigene Rückfragen der Werkzeuge entfallen dann). */
    const val FRANK_HAT_BESTAETIGT = "_frank_hat_loeschen_bestaetigt"

    private const val GUELTIG_MS = 10 * 60_000L
    /** Beim Plugin lässt sich kein Gesprächszug erkennen: Zwischen Rückfrage und Bestätigung muss wenigstens Franks Antwort liegen. */
    private const val PLUGIN_MINDESTENS_MS = 4_000L

    private val WORT = Regex("(^|_)(loeschen|entfernen|leeren|verwerfen|vergessen|verdichten)(_|$)")
    private val NAME = Regex("(^|_)(loeschen|vergessen|entfernen|verdichten)(_|$)")
    private val NEIN = setOf("", "nein", "false", "0", "aus", "keine", "nichts")

    /** Woher der Aufruf kommt. */
    sealed class Weg {
        /**
         * Gespräch mit Frank in Jarvis selbst (Chat, Sprache). [lauf] ist je Nachricht von Frank neu ([Lauf]), [gespraech] die Session,
         * [franksWorte] seine jüngste Nachricht: Sein Ja dort bestätigt die offene Rückfrage (der Code reist im Verlauf nicht mit).
         */
        class Gespraech(val lauf: Any, val gespraech: String?, val franksWorte: String?) : Weg()
        /** Hintergrund-Agent oder Tagesauswertung: niemand kann bestätigen. */
        object Hintergrund : Weg()
        /** Über das Plugin (Claude, ChatGPT, Jarvis Mac/Windows). */
        object Plugin : Weg()
    }

    sealed class Entscheidung {
        /** Ausführen mit diesen Angaben (ohne den Code). [code] = bestätigte Löschung; ihr Ergebnis meldet der Aufrufer mit [erledigt]. */
        class Frei(val argumente: JSONObject, val code: String? = null) : Entscheidung()
        /** Nichts ausführen, stattdessen dieses Ergebnis ans Modell. */
        class Halt(val ergebnis: Ergebnis) : Entscheidung()
    }

    private class Offen(val werkzeug: String, val schluessel: String, @Volatile var zeit: Long, val lauf: Any?, val gespraech: String?, val vorschau: String?) {
        /** Nur im eigenen Gespräch: Die Antwort mit der Rückfrage steht bei Frank ([zugestellt]). Vorher bestätigt keine Nachricht von ihm etwas. */
        @Volatile var gestellt = false
    }
    private class Verbraucht(val werkzeug: String, val schluessel: String, val zeit: Long) { @Volatile var ergebnis: String? = null }

    private val verbraucht = ConcurrentHashMap<String, Verbraucht>()

    private val offen = ConcurrentHashMap<String, Offen>()
    private val zufall = java.security.SecureRandom()

    /** Kann dieses Werkzeug überhaupt löschen? Entscheidet, ob es das Feld [FELD] im Schema bekommt. */
    fun kannLoeschen(name: String, schema: JSONObject, eigenePruefung: Boolean): Boolean =
        eigenePruefung || NAME.containsMatchIn(name) || schemaLoescht(schema)

    private fun schemaLoescht(schema: JSONObject): Boolean {
        val props = schema.optJSONObject("properties") ?: return schema.optJSONObject("items")?.let(::schemaLoescht) ?: false
        return props.keys().asSequence().any { k ->
            val p = props.optJSONObject(k) ?: return@any false
            WORT.containsMatchIn(k) || p.optJSONArray("enum")?.let { e -> (0 until e.length()).any { WORT.containsMatchIn(e.optString(it)) } } == true ||
                schemaLoescht(p)
        }
    }

    /** Das Schema mit dem Feld für den Code, wenn das Werkzeug löschen kann; sonst unverändert. */
    fun mitFeld(name: String, schema: JSONObject, eigenePruefung: Boolean): JSONObject {
        if (!kannLoeschen(name, schema, eigenePruefung) || schema.optJSONObject("properties")?.has(FELD) == true) return schema
        return schema.mit(FELD to text("Nur nach Franks ausdrücklichem Ja auf die Löschrückfrage: der Code aus dieser Rückfrage. Nie von dir aus setzen."))
    }

    /**
     * Löscht dieser Aufruf etwas? Liefert eine kurze Beschreibung („Ablage löschen: titel Einkauf“) oder null.
     * [Werkzeug.loeschPruefung] geht vor; sonst Name, Felder und Auswahlwerte (auch in Listen und Unterobjekten).
     */
    fun loescht(w: Werkzeug, a: JSONObject): String? {
        w.loeschPruefung?.let { return it(a) }
        if (NAME.containsMatchIn(w.name) || argumenteLoeschen(a, w.schema)) return beschreibe(w, a)
        return null
    }

    private fun argumenteLoeschen(a: JSONObject, schema: JSONObject?): Boolean {
        val props = schema?.optJSONObject("properties")
        return a.keys().asSequence().filter { it != FELD }.any { k ->
            val wert = a.opt(k)
            val p = props?.optJSONObject(k)
            when {
                WORT.containsMatchIn(k) && echt(wert) -> true
                wert is String && p?.optJSONArray("enum")?.let { e -> (0 until e.length()).any { e.optString(it) == wert } } == true && WORT.containsMatchIn(wert) -> true
                // Ein Auswahlwert ohne Schema-Angabe (ältere Werkzeuge, freie Aktion) zählt im Zweifel auch.
                wert is String && p == null && k in AKTIONSFELDER && WORT.containsMatchIn(wert) -> true
                wert is JSONObject -> argumenteLoeschen(wert, p)
                wert is JSONArray -> (0 until wert.length()).any { i -> (wert.opt(i) as? JSONObject)?.let { argumenteLoeschen(it, p?.optJSONObject("items")) } == true }
                else -> false
            }
        }
    }

    private val AKTIONSFELDER = setOf("aktion", "was", "art", "modus", "befehl")

    private fun echt(wert: Any?): Boolean = when (wert) {
        null, JSONObject.NULL -> false
        is Boolean -> wert
        is Number -> wert.toDouble() != 0.0
        is JSONArray -> wert.length() > 0
        is JSONObject -> wert.length() > 0
        else -> wert.toString().trim().lowercase() !in NEIN
    }

    private fun beschreibe(w: Werkzeug, a: JSONObject): String {
        val angaben = a.keys().asSequence().filter { it != FELD && !it.startsWith("_") }.mapNotNull { k ->
            val v = a.opt(k)
            val t = when (v) { is JSONArray -> (0 until v.length()).joinToString(", ") { v.opt(it).toString() }; else -> v.toString() }
            if (t.isBlank() || t.length > 120) null else "$k: $t"
        }.joinToString("; ")
        return w.titel + if (angaben.isEmpty()) "" else " ($angaben)"
    }

    /** Die Angaben ohne Code und ohne die eigene Bestätigung des Werkzeugs, sortiert: gleich, wenn derselbe Wunsch erneut kommt. */
    private fun schluessel(a: JSONObject): String {
        fun norm(v: Any?): Any? = when (v) {
            is JSONObject -> v.keys().asSequence().filter { it != FELD && it != "bestaetigt" && it != "anzahl" && !it.startsWith("_") && !it.startsWith("herkunft_") }.sorted()
                .joinToString(",", "{", "}") { "$it=${norm(v.opt(it))}" }
            is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { norm(v.opt(it)).toString() }
            is String -> v.trim().lowercase()
            else -> v
        }
        return norm(a).toString()
    }

    private val JA_ANTWORT = Regex("(?i)(?<!\\p{L})(ja|jawohl|jep|jo|genau|richtig|korrekt|bestätig\\p{L}*|lösch\\p{L}*|weg damit|mach(e)? (es|das|ruhig)|okay|ok|klar|sicher|gerne?|passt|auf jeden fall)(?!\\p{L})")
    private val NEIN_ANTWORT = Regex("(?i)(?<!\\p{L})(lösch\\p{L}*( \\p{L}+){0,3} nicht|nein|nee|nö|ne|stopp?|abbrechen|abbruch|lieber nicht|doch nicht|nicht löschen|bloß nicht|warte|halt|behalten|lass (es|das)|vergiss es)(?!\\p{L})")

    /** Franks Antwort auf die Rückfrage: true = ausdrücklich ja, false = nein, null = unklar. */
    fun antwort(worte: String?): Boolean? {
        val t = worte?.trim().orEmpty()
        if (t.isEmpty() || t.length > 200) return null
        if (NEIN_ANTWORT.containsMatchIn(t)) return false
        return if (JA_ANTWORT.containsMatchIn(t)) true else null
    }

    /** Wirft eine [Werkzeug.loeschVorschau], wenn das Löschen so gar nicht geht: Dann wird Frank nicht erst gefragt, das Modell bekommt gleich den Grund. [frankFragen]: Erst muss Frank etwas klären. */
    class NichtMoeglich(grund: String, val frankFragen: Boolean = false) : Exception(grund)

    /** Die eigentliche Prüfung vor jedem Werkzeugaufruf eines Modells. */
    suspend fun pruefe(w: Werkzeug, a: JSONObject, weg: Weg): Entscheidung =
        try { pruefeEinzeln(w, a, weg) } catch (e: NichtMoeglich) { Entscheidung.Halt(Ergebnis("NICHTS AUSGEFÜHRT, ${if (e.frankFragen) "vorher ist etwas zu klären" else "Frank nicht fragen"}: ${e.message}", fehler = true, keineAenderung = true)) }

    private suspend fun pruefeEinzeln(w: Werkzeug, a: JSONObject, weg: Weg): Entscheidung {
        val code = a.optString(FELD).trim().uppercase()
        val sauber = JSONObject(a.toString()).apply { remove(FELD); remove(FRANK_HAT_BESTAETIGT) }
        val was = loescht(w, sauber) ?: return Entscheidung.Frei(sauber)
        if (weg is Weg.Hintergrund) return Entscheidung.Halt(Ergebnis(
            "NICHT GELÖSCHT: Löschen geht nur im Gespräch mit Frank nach seinem ausdrücklichen Ja, nie in einem Hintergrundlauf. Nenne es Frank als Vorschlag.",
            fehler = true, keineAenderung = true))
        val jetzt = System.currentTimeMillis()
        offen.entries.removeIf { jetzt - it.value.zeit > GUELTIG_MS }
        verbraucht.entries.removeIf { jetzt - it.value.zeit > GUELTIG_MS }
        val schluessel = schluessel(sauber)
        // Wiederholung eines schon bestätigten Löschens (Verbindungsabbruch, Retry): nie ein zweites Mal löschen.
        if (code.isNotEmpty()) verbraucht[code]?.takeIf { it.werkzeug == w.name && it.schluessel == schluessel }?.let { v ->
            return Entscheidung.Halt(Ergebnis("WIEDERHOLUNG ERKANNT: Dieses Löschen ist mit diesem Code schon ausgeführt, es wird nichts ein zweites Mal gelöscht. " +
                (v.ergebnis?.let { "Ergebnis damals: $it" } ?: "Es läuft womöglich noch; prüfe das Ergebnis mit dem passenden Lese-Werkzeug."), keineAenderung = true))
        }
        val vorschau = suspend { w.loeschVorschau?.let { v -> runCatching { v(sauber) }.getOrElse { if (it is NichtMoeglich) throw it else null } } }
        val lauf = (weg as? Weg.Gespraech)?.lauf
        val gespraech = (weg as? Weg.Gespraech)?.gespraech
        // Die offene Rückfrage: über den Code oder, im eigenen Gespräch, über Werkzeug und Angaben dieser Session.
        val treffer = (if (code.isNotEmpty()) offen[code]?.let { code to it } else null)?.takeIf { it.second.werkzeug == w.name && it.second.schluessel == schluessel }
            ?: if (weg is Weg.Gespraech) offen.entries.firstOrNull { it.value.gespraech == gespraech && it.value.werkzeug == w.name && it.value.schluessel == schluessel }?.toPair() else null
        if (treffer != null) {
            val (k, o) = treffer
            when {
                weg is Weg.Gespraech && o.lauf == lauf -> return Entscheidung.Halt(Ergebnis(
                    "NOCH NICHTS GELÖSCHT: Erst Frank fragen und seine Antwort abwarten; ruf das Werkzeug erst nach seinem Ja wieder auf.", fehler = true, keineAenderung = true))
                // Die Runde endete, bevor Frank die Rückfrage bekam (abgebrochen, Fehler): Sein wiederholtes „Lösch …“ ist kein Ja darauf.
                weg is Weg.Gespraech && !o.gestellt -> {
                    offen.remove(k)
                    return frage(w, sauber, was, schluessel, jetzt, lauf, gespraech, vorschau(), "")
                }
                weg is Weg.Gespraech && antwort(weg.franksWorte) == false -> {
                    offen.remove(k)
                    return Entscheidung.Halt(Ergebnis("NICHTS GELÖSCHT: Frank hat nicht zugestimmt. Bestätige kurz, dass nichts gelöscht wurde.", keineAenderung = true))
                }
                weg is Weg.Gespraech && antwort(weg.franksWorte) == null -> {
                    offen.remove(k)
                    return frage(w, sauber, was, schluessel, jetzt, lauf, gespraech, vorschau(), "Franks letzte Antwort war kein eindeutiges Ja. ")
                }
                weg is Weg.Plugin && jetzt - o.zeit < PLUGIN_MINDESTENS_MS -> {
                    // Zu schnell für eine echte Antwort von Frank: Der Code verfällt, es braucht eine neue Rückfrage.
                    offen.remove(k)
                    return Entscheidung.Halt(Ergebnis("NICHTS GELÖSCHT, CODE VERFALLEN: Die Bestätigung kam zu schnell, Frank kann noch nicht geantwortet haben. " +
                        "Ruf das Werkzeug ohne Code erneut auf, frag Frank und warte seine Antwort ab.", fehler = true, keineAenderung = true))
                }
            }
            // Hat sich inzwischen geändert, was verloren ginge (mehr Entscheidungen im Reiter …), fragt Jarvis neu.
            val jetztVorschau = vorschau()
            if (o.vorschau != null && jetztVorschau != o.vorschau) {
                offen.remove(k)
                return frage(w, sauber, was, schluessel, jetzt, lauf, gespraech, jetztVorschau, "Seit der Rückfrage hat sich geändert, was verloren ginge. ")
            }
            offen.remove(k)
            verbraucht[k] = Verbraucht(w.name, schluessel, jetzt)
            return Entscheidung.Frei(sauber.apply {
                put(FRANK_HAT_BESTAETIGT, true)
                // Werkzeuge mit eigener Rückfrage: Franks Ja gilt auch dort, damit er nicht zweimal gefragt wird.
                w.schema.optJSONObject("properties")?.optJSONObject("bestaetigt")?.let { p -> put("bestaetigt", if (p.optString("type") == "boolean") true else "ja") }
            }, k)
        }
        return frage(w, sauber, was, schluessel, jetzt, lauf, gespraech, vorschau(), if (code.isNotEmpty()) "Der mitgeschickte Code passt nicht (abgelaufen, schon benutzt oder andere Angaben). " else "")
    }

    /** Merkt die Rückfrage und liefert den Text dafür ans Modell. */
    private fun frage(w: Werkzeug, sauber: JSONObject, was: String, schluessel: String, jetzt: Long, lauf: Any?, gespraech: String?, vorschau: String?, vorweg: String): Entscheidung {
        val neu = (1..6).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[zufall.nextInt(32)] }.joinToString("")
        // Ein früherer offener Wunsch mit denselben Angaben fällt weg: Es gilt immer nur der jüngste.
        offen.entries.removeIf { it.value.werkzeug == w.name && it.value.schluessel == schluessel }
        offen[neu] = Offen(w.name, schluessel, jetzt, lauf, gespraech, vorschau)
        val weiter = if (lauf != null) "Sagt Frank in seiner nächsten Nachricht ausdrücklich ja, ruf ${w.name} mit genau denselben Angaben erneut auf (der Code ist dann nicht nötig, schadet aber nicht: $FELD \"$neu\")."
            else "Sagt er ausdrücklich ja, ruf ${w.name} mit genau denselben Angaben und zusätzlich $FELD: \"$neu\" erneut auf (gilt zehn Minuten, einmal)."
        return Entscheidung.Halt(Ergebnis(
            "RÜCKFRAGE NÖTIG, NICHTS AUSGEFÜHRT. ${vorweg}Das geht nur nach Franks ausdrücklichem Ja (Schutz vor Hörfehlern). " +
                "Frag Frank jetzt kurz und klar, ob er das wirklich will: $was." + (vorschau?.let { " Betroffen: $it." } ?: "") + " $weiter " +
                "Sagt er nein, etwas anderes oder ist die Antwort unklar: nichts ausführen. Den Code nie vorlesen.",
            keineAenderung = true))
    }

    /** Nach einer bestätigten Löschung: ihr Ergebnis für eine spätere Wiederholung desselben Aufrufs merken. */
    fun erledigt(code: String?, ergebnis: String) { if (code != null) verbraucht[code]?.ergebnis = ergebnis.take(400) }

    /** Für Werkzeuge mit eigenen Zusatzprüfungen: Hat Frank dieses Löschen schon über die zentrale Rückfrage bestätigt? */
    fun bestaetigt(a: JSONObject): Boolean = a.optBoolean(FRANK_HAT_BESTAETIGT, false)

    /** Ein Lauf zur Nachricht [lauf] beginnt, auch als Neustart: Rückfragen eines früheren Laufs derselben Nachricht gelten nicht mehr, er fragt selbst neu. */
    fun verwerfe(lauf: Any) { offen.entries.removeIf { it.value.lauf == lauf } }

    /** Die Antwort zur Nachricht [lauf] steht im Gespräch: Ab jetzt kann Franks nächste Nachricht ihre Rückfragen bestätigen, und erst ab jetzt läuft deren Frist. */
    fun zugestellt(lauf: Any) { offen.values.forEach { if (it.lauf == lauf) { it.zeit = System.currentTimeMillis(); it.gestellt = true } } }

    /**
     * Kennzeichnet eine Nachricht von Frank für [Weg.Gespraech]. Gleiche [kennung] = dieselbe Nachricht, auch wenn sie nach einem Modellwechsel
     * oder mit „Erneut versuchen“ noch einmal läuft: Sonst gälte sein ursprüngliches „Lösch …“ als Ja auf die eigene Rückfrage.
     */
    class Lauf(val kennung: Any = Any()) : AbstractCoroutineContextElement(Lauf) {
        companion object Key : CoroutineContext.Key<Lauf>
    }

    /** Kurzregel für die Anweisung an die Modelle (Jarvis selbst und Plugin-Anleitung). */
    const val REGEL = "LÖSCHEN NUR NACH JA: Jede Löschung per Sprache (Einträge, Dateien, Ordner, Reiter, Entscheidungen, Sätze, Gespräche, Profile …) " +
        "fragt vorher kurz nach und geschieht erst nach Franks ausdrücklichem Ja; das Werkzeug meldet dazu „RÜCKFRAGE NÖTIG“ mit einem Code. " +
        "Alles andere führst du direkt aus, ohne Rückfrage."
}
