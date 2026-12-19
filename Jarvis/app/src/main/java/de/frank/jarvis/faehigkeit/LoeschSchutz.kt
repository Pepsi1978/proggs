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
 * Ablauf: Der erste löschende Aufruf führt nie aus. Er merkt sich Werkzeug und Angaben zehn Minuten lang unter einem Code und
 * bittet das Modell, Frank zu fragen. Erst ein zweiter Aufruf mit genau denselben Angaben und diesem Code löscht; im eigenen
 * Gespräch von Jarvis zusätzlich erst nach einer neuen Nachricht von Frank. Hintergrund-Agenten löschen nie.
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
    private const val PLUGIN_MINDESTENS_MS = 3_000L

    private val WORT = Regex("(^|_)(loeschen|entfernen|leeren|verwerfen|vergessen|verdichten)(_|$)")
    private val NAME = Regex("(^|_)(loeschen|vergessen|entfernen|verdichten)(_|$)")
    private val NEIN = setOf("", "nein", "false", "0", "aus", "keine", "nichts")

    /** Woher der Aufruf kommt. */
    sealed class Weg {
        /** Gespräch mit Frank in Jarvis selbst (Chat, Sprache); [lauf] ist je Nachricht von Frank neu. */
        class Gespraech(val lauf: Any) : Weg()
        /** Hintergrund-Agent oder Tagesauswertung: niemand kann bestätigen. */
        object Hintergrund : Weg()
        /** Über das Plugin (Claude, ChatGPT, Jarvis Mac/Windows). */
        object Plugin : Weg()
    }

    sealed class Entscheidung {
        /** Ausführen mit diesen Angaben (ohne den Code). */
        class Frei(val argumente: JSONObject) : Entscheidung()
        /** Nichts ausführen, stattdessen dieses Ergebnis ans Modell. */
        class Halt(val ergebnis: Ergebnis) : Entscheidung()
    }

    private class Offen(val werkzeug: String, val schluessel: String, val zeit: Long, val lauf: Any?)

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
            is JSONObject -> v.keys().asSequence().filter { it != FELD && it != "bestaetigt" && it != "anzahl" && !it.startsWith("_") }.sorted()
                .joinToString(",", "{", "}") { "$it=${norm(v.opt(it))}" }
            is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { norm(v.opt(it)).toString() }
            is String -> v.trim().lowercase()
            else -> v
        }
        return norm(a).toString()
    }

    /** Die eigentliche Prüfung vor jedem Werkzeugaufruf eines Modells. */
    suspend fun pruefe(w: Werkzeug, a: JSONObject, weg: Weg): Entscheidung {
        val code = a.optString(FELD).trim()
        val sauber = JSONObject(a.toString()).apply { remove(FELD); remove(FRANK_HAT_BESTAETIGT) }
        val was = loescht(w, sauber) ?: return Entscheidung.Frei(sauber)
        if (weg is Weg.Hintergrund) return Entscheidung.Halt(Ergebnis(
            "NICHT GELÖSCHT: Löschen geht nur im Gespräch mit Frank nach seinem ausdrücklichen Ja, nie in einem Hintergrundlauf. Nenne es Frank als Vorschlag.",
            fehler = true, keineAenderung = true))
        val jetzt = System.currentTimeMillis()
        offen.entries.removeIf { jetzt - it.value.zeit > GUELTIG_MS }
        val schluessel = schluessel(sauber)
        val lauf = (weg as? Weg.Gespraech)?.lauf
        val gemerkt = if (code.isEmpty()) null else offen[code.uppercase()]
        if (gemerkt != null && gemerkt.werkzeug == w.name && gemerkt.schluessel == schluessel) {
            val zuFrueh = (lauf != null && gemerkt.lauf === lauf) || (weg is Weg.Plugin && jetzt - gemerkt.zeit < PLUGIN_MINDESTENS_MS)
            if (zuFrueh) return Entscheidung.Halt(Ergebnis(
                "NOCH NICHT GELÖSCHT: Erst Frank fragen und seine Antwort abwarten. Den Code erst nach seinem ausdrücklichen Ja mitschicken.",
                fehler = true, keineAenderung = true))
            offen.remove(code.uppercase())
            return Entscheidung.Frei(sauber.apply {
                put(FRANK_HAT_BESTAETIGT, true)
                // Werkzeuge mit eigener Rückfrage: Franks Ja gilt auch dort, damit er nicht zweimal gefragt wird.
                w.schema.optJSONObject("properties")?.optJSONObject("bestaetigt")?.let { p -> put("bestaetigt", if (p.optString("type") == "boolean") true else "ja") }
            })
        }
        val neu = (1..6).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[zufall.nextInt(32)] }.joinToString("")
        // Ein früherer offener Wunsch mit denselben Angaben fällt weg: Es gilt immer nur der jüngste Code.
        offen.entries.removeIf { it.value.werkzeug == w.name && it.value.schluessel == schluessel }
        offen[neu] = Offen(w.name, schluessel, jetzt, lauf)
        val vorschau = w.loeschVorschau?.let { v -> runCatching { v(sauber) }.getOrNull() }
        val falsch = if (code.isNotEmpty()) "Der mitgeschickte Code passt nicht (abgelaufen, schon benutzt oder andere Angaben). " else ""
        return Entscheidung.Halt(Ergebnis(
            "RÜCKFRAGE NÖTIG, NICHTS GELÖSCHT. ${falsch}Löschen geht nur nach Franks ausdrücklichem Ja (Schutz vor Hörfehlern). " +
                "Frag Frank jetzt kurz und klar, ob er wirklich löschen will: $was." + (vorschau?.let { " Dabei ginge verloren: $it." } ?: "") +
                " Sagt er ausdrücklich ja, ruf ${w.name} mit genau denselben Angaben und zusätzlich $FELD: \"$neu\" erneut auf (gilt zehn Minuten, einmal). " +
                "Sagt er nein, etwas anderes oder ist die Antwort unklar: nichts löschen. Den Code nicht vorlesen.",
            keineAenderung = true))
    }

    /** Für Werkzeuge mit eigenen Zusatzprüfungen: Hat Frank dieses Löschen schon über die zentrale Rückfrage bestätigt? */
    fun bestaetigt(a: JSONObject): Boolean = a.optBoolean(FRANK_HAT_BESTAETIGT, false)

    /** Kennzeichnet einen Lauf von Jarvis (eine Nachricht von Frank) für [Weg.Gespraech]. */
    class Lauf(val kennung: Any = Any()) : AbstractCoroutineContextElement(Lauf) {
        companion object Key : CoroutineContext.Key<Lauf>
    }

    /** Kurzregel für die Anweisung an die Modelle (Jarvis selbst und Plugin-Anleitung). */
    const val REGEL = "LÖSCHEN NUR NACH JA: Jede Löschung per Sprache (Einträge, Dateien, Ordner, Reiter, Entscheidungen, Sätze, Gespräche, Profile …) " +
        "fragt vorher kurz nach und geschieht erst nach Franks ausdrücklichem Ja; das Werkzeug meldet dazu „RÜCKFRAGE NÖTIG“ mit einem Code. " +
        "Alles andere führst du direkt aus, ohne Rückfrage."
}
