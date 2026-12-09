package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.observability.Logbuch
import de.frank.jarvis.suno.SunoKonto
import de.frank.jarvis.suno.SunoMcp
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Franks Suno-Konto über den offiziellen Suno-MCP. Jarvis bietet ALLE Werkzeuge an, die der Server für dieses Konto
 * meldet (Bibliothek, Suche, Analyse, Downloads, Musik erzeugen und bearbeiten, Credits, Verwaltung), ohne sie fest zu
 * kennen: Das Verzeichnis steht kompakt in den Hinweisen, die Einzelheiten liefert [suno_werkzeuge], ausgeführt wird
 * über [suno_ausfuehren]. Zwei Werkzeuge statt sechzig halten die Anweisung jedes Gesprächs klein.
 *
 * Schutz: Lesen läuft sofort. Alles, was Credits oder das Download-Kontingent verbraucht oder etwas löscht, braucht
 * einen ersten Aufruf (Jarvis nennt Frank Kosten und Credit-Stand) und danach Franks ausdrückliches Ja mit denselben
 * Argumenten. Nur im Gespräch mit Frank, nie in Hintergrund-Agenten und nicht im ChatGPT-Plugin.
 */
class SunoFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "suno"
    override val name = "Suno"
    override val beschreibung = "Franks Suno-Musikkonto über den offiziellen Suno-MCP: Bibliothek, Suche, Analyse, Downloads, Musik erzeugen, Credits."
    override val imPlugin: Boolean get() = false
    override val nurImGespraech: Boolean get() = true

    private val hintergrund = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun stoerung(): String? {
        // Nicht verbunden ist keine Störung: Die Hinweise sagen dem Modell, wie Frank Suno verbindet.
        if (!SunoKonto.verbunden(context)) return null
        if (SunoMcp.veraltet(context)) hintergrund.launch { SunoMcp.beiBedarfAktualisieren(context) }
        return null
    }

    /** Ändert sich, sobald Suno ein anderes Werkzeugangebot meldet oder die Verbindung wechselt: Die feste Anweisung baut dann neu. */
    val fassung: Int get() = (SunoMcp.liste(context)?.werkzeuge?.joinToString { it.optString("name") }?.hashCode() ?: 0) * 31 + (if (SunoKonto.verbunden(context)) 1 else 0)

    override val hinweise: String get() = buildString {
        if (!SunoKonto.verbunden(context)) {
            append("Suno ist noch nicht verbunden. Bittet Frank um etwas mit Suno, sag ihm, dass er sein Konto in Jarvis unter Einstellungen, Reiter Konten, Bereich Suno verbindet.")
            return@buildString
        }
        append("Franks Suno-Konto (Musik). Für alles rund um seine Suno-Songs, Playlists, Bibliothek, Songanalyse, Downloads, neue Musik, Credits und sein Konto nutzt du suno_ausfuehren mit dem passenden Suno-Werkzeug. ")
        append("Kennst du die Eingaben eines Werkzeugs nicht genau, lies sie zuerst mit suno_werkzeuge (werkzeug=<name>). ")
        append("Lesen [lesen] führst du sofort aus. [ändert] ändert die Bibliothek ohne Kosten: ausführen, wenn Frank es verlangt. ")
        append("[kostet] verbraucht Credits oder das Download-Kontingent (Free 7 Downloads insgesamt, Pro 20, Premier 60 im Monat; eine Generierung kostet meist 10 Credits für zwei Songs), [löscht] entfernt etwas: ")
        append("Diese rufst du zuerst ohne bestaetigt auf, nennst Frank dann Kosten und Credit-Stand aus der Antwort und rufst erst nach seinem ausdrücklichen Ja mit denselben Argumenten und bestaetigt=true auf. ")
        append("Erzeugte Songs brauchen oft etwas Zeit: Meldet Suno einen laufenden Auftrag, frag später mit dem passenden Lese-Werkzeug nach. Links aus Suno gibst du als Link weiter.\n")
        val liste = SunoMcp.liste(context)
        if (liste == null || liste.werkzeuge.isEmpty()) {
            append("Das Werkzeugangebot ist noch nicht gelesen: rufe suno_werkzeuge mit frisch=true auf.")
            return@buildString
        }
        append("Suno-Werkzeuge dieses Kontos:\n")
        liste.werkzeuge.forEach { t ->
            append("- ").append(t.optString("name")).append(" [").append(klasse(t).wort).append("]: ").append(kurz(t.optString("description").ifBlank { t.optString("title") }, 170)).append('\n')
        }
        liste.anleitung.takeIf { it.isNotBlank() }?.let { append("Hinweise des Suno-Servers: ").append(kurz(it, 900)).append('\n') }
    }

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "suno_werkzeuge",
            titel = "Suno-Werkzeuge anzeigen",
            beschreibung = "Jarvis: Was Franks Suno-Konto über den offiziellen Suno-MCP kann. Ohne werkzeug: alle Suno-Werkzeuge mit Art (lesen, ändert, kostet, löscht) und Beschreibung. " +
                "Mit werkzeug: dessen vollständige Beschreibung und Eingabe-Schema für suno_ausfuehren. frisch=true liest das Angebot neu bei Suno (nach der Anmeldung oder wenn ein Werkzeug fehlt).",
            schema = schema(
                "werkzeug" to text("Optional: Name eines Suno-Werkzeugs für dessen Einzelheiten."),
                "frisch" to schalter("true = Angebot jetzt neu bei Suno lesen."),
            ),
            nurLesen = true,
            taetigkeit = "schaut nach, was Suno kann",
        ) { a -> werkzeugeZeigen(a) },
        Werkzeug(
            name = "suno_ausfuehren",
            titel = "Suno-Werkzeug ausführen",
            beschreibung = "Jarvis: Führt ein Werkzeug von Franks Suno-Konto aus (Bibliothek lesen und suchen, Songs und Playlists verwalten, Songs analysieren, herunterladen, " +
                "Musik erzeugen, verlängern, covern, remixen, Stems, Credits und Konto). werkzeug = exakter Name aus der Liste, argumente = Eingaben nach dessen Schema. " +
                "Werkzeuge mit Kosten oder Löschen: erst ohne bestaetigt aufrufen, Frank Kosten und Credit-Stand nennen, nach seinem ausdrücklichen Ja mit denselben Argumenten und bestaetigt=true.",
            schema = JSONObject()
                .put("type", "object")
                .put("properties", JSONObject()
                    .put("werkzeug", text("Exakter Name des Suno-Werkzeugs."))
                    .put("argumente", JSONObject().put("type", "object").put("description", "Eingaben für das Suno-Werkzeug nach seinem Schema; leer, wenn es keine braucht.").put("additionalProperties", true))
                    .put("bestaetigt", schalter("Nur bei Werkzeugen mit Kosten oder Löschen: true erst, nachdem Frank nach der Kostenfrage ausdrücklich Ja gesagt hat.")))
                .put("required", JSONArray(listOf("werkzeug")))
                .put("additionalProperties", false),
            nurLesen = false,
            taetigkeit = "arbeitet in Suno",
        ) { a -> ausfuehren(a) },
    )

    // ------------------------------------------------------------------ Einordnung

    enum class Klasse(val wort: String, val schutz: Boolean) { LESEN("lesen", false), AENDERN("ändert", false), KOSTEN("kostet", true), LOESCHEN("löscht", true) }

    companion object {
        private val LESEN_WORTE = setOf("list", "get", "search", "find", "read", "retrieve", "fetch", "show", "describe", "lookup", "query", "info", "status",
            "check", "view", "browse", "whoami", "listen", "play", "playback", "details", "detail", "balance", "credits", "credit", "usage", "quota", "me", "profile", "liked")
        /** Verben, die immer Credits oder Kontingent kosten können. */
        private val KOSTEN_STARK = setOf("generate", "generation", "create", "compose", "make", "extend", "remix", "mashup", "upload", "remaster", "replace", "render",
            "export", "download", "separate", "split", "continue", "buy", "purchase", "subscribe", "upgrade", "spend", "inspire", "regenerate", "redo", "retry")
        /** Mehrdeutig (Cover-Song oder Cover-Bild, Stems lesen oder erzeugen): nur ohne Leseverb kostend. */
        private val KOSTEN_SCHWACH = setOf("cover", "stem", "stems", "sample", "persona", "voice", "video", "image", "artwork", "midi", "speech", "sound", "sounds", "visual", "visuals")
        private val LOESCHEN_WORTE = setOf("delete", "remove", "trash", "destroy", "purge", "unpublish", "clear", "erase")
        private val ORDNEN_WORTE = setOf("playlist", "playlists", "workspace", "workspaces", "folder", "folders", "tag", "tags", "like", "likes", "unlike", "favorite",
            "favourite", "rename", "title", "visibility", "pin", "unpin", "move", "reorder", "metadata")

        /** Wortteile eines Werkzeugnamens (snake_case, Punkte, Bindestriche, camelCase). */
        private fun woerter(name: String): List<String> =
            name.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() && it != "suno" && it != "mcp" }

        /**
         * Lesend, ändernd, kostend oder löschend: zuerst nach den Angaben des Servers, sonst nach den Wortteilen des Namens.
         * Was sich nicht sicher einordnen lässt, gilt als kostend und braucht Franks Ja.
         */
        fun klasse(t: JSONObject): Klasse {
            val w = woerter(t.optString("name")).toSet()
            val ann = t.optJSONObject("annotations")
            val nurLesen = ann?.optBoolean("readOnlyHint", false) == true
            val zerstoerend = ann?.optBoolean("destructiveHint", false) == true
            if ("download" in w || "downloads" in w) return Klasse.KOSTEN // zählt gegen das Download-Kontingent, auch wenn der Server es als lesend markiert
            if (nurLesen) return Klasse.LESEN
            val lesend = w.any { it in LESEN_WORTE }
            val kostet = w.any { it in KOSTEN_STARK } || (!lesend && w.any { it in KOSTEN_SCHWACH })
            if (w.any { it in LOESCHEN_WORTE }) return Klasse.LOESCHEN
            if (kostet) {
                // Eine Playlist oder einen Workspace anlegen kostet nichts.
                if (w.any { it in setOf("create", "make") } && w.any { it in setOf("playlist", "playlists", "workspace", "workspaces", "folder", "folders") } && w.none { it in KOSTEN_STARK - setOf("create", "make") }) return Klasse.AENDERN
                return Klasse.KOSTEN
            }
            if (zerstoerend) return Klasse.LOESCHEN
            if (lesend) return Klasse.LESEN
            if (w.any { it in ORDNEN_WORTE }) return Klasse.AENDERN
            return Klasse.KOSTEN
        }

        fun kurz(s: String, max: Int): String = s.replace(Regex("\\s+"), " ").trim().let { if (it.length <= max) it else it.take(max - 1).trimEnd() + "…" }

        /** Gleiche Argumente unabhängig von der Reihenfolge der Felder. */
        fun normiert(v: Any?): String = when (v) {
            is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { k -> JSONObject.quote(k) + ":" + normiert(v.opt(k)) }
            is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { normiert(v.opt(it)) }
            is String -> JSONObject.quote(v)
            null, JSONObject.NULL -> "null"
            is Number -> v.toDouble().let { d -> if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString() }
            else -> v.toString()
        }
    }

    // ------------------------------------------------------------------ Werkzeuge

    private suspend fun werkzeugeZeigen(a: JSONObject): Ergebnis {
        if (!SunoKonto.verbunden(context)) return Ergebnis(nichtVerbunden(), fehler = true)
        val liste = try {
            if (a.optBoolean("frisch") || SunoMcp.liste(context) == null) SunoMcp.werkzeugeAktualisieren(context) else SunoMcp.liste(context)!!
        } catch (e: CancellationException) { throw e } catch (e: Exception) { return fehler("Das Suno-Werkzeugangebot ließ sich nicht lesen", e) }
        val gesucht = a.optString("werkzeug").trim()
        if (gesucht.isNotEmpty()) {
            val t = finde(liste.werkzeuge, gesucht) ?: return Ergebnis("Suno hat kein Werkzeug „$gesucht“. Vorhanden: ${liste.werkzeuge.joinToString { it.optString("name") }}.", fehler = true)
            return Ergebnis(buildString {
                append(t.optString("name")).append(" [").append(klasse(t).wort).append("]")
                t.optString("title").takeIf { it.isNotBlank() }?.let { append(" – ").append(it) }
                append("\n").append(t.optString("description")).append("\nEingabe-Schema: ").append(t.optJSONObject("inputSchema")?.toString() ?: "{}")
                t.optJSONObject("annotations")?.let { append("\nServer-Angaben: ").append(it.toString()) }
            })
        }
        return Ergebnis(buildString {
            append("${liste.werkzeuge.size} Suno-Werkzeuge").append(if (liste.server.isNotBlank()) " (${liste.server})" else "").append(":\n")
            liste.werkzeuge.forEach { t -> append("- ").append(t.optString("name")).append(" [").append(klasse(t).wort).append("]: ").append(kurz(t.optString("description"), 300)).append('\n') }
        })
    }

    /**
     * Ausstehende Kosten- und Löschaufrufe: Ein Ja gilt erst nach einem ersten Aufruf mit denselben Argumenten und, wo bekannt,
     * erst in einer späteren Nachricht von Frank ([ProgrammierChat.FranksWorte] ist je Nachricht neu): Das Modell kann sich
     * nicht im selben Zug selbst bestätigen.
     */
    private class Vormerkung(val zeit: Long, val worte: ProgrammierChat.FranksWorte?)
    private val ausstehend = ConcurrentHashMap<String, Vormerkung>()
    /** Bestätigungsfelder des Suno-Servers selbst: zählen nicht zum Vergleich und werden nach Franks Ja gesetzt. */
    private val SUNO_BESTAETIGUNG = setOf("confirm", "confirmed", "confirmation")

    private suspend fun ausfuehren(a: JSONObject): Ergebnis {
        if (!SunoKonto.verbunden(context)) return Ergebnis(nichtVerbunden(), fehler = true)
        val name = a.optString("werkzeug").trim()
        if (name.isEmpty()) return Ergebnis("Welches Suno-Werkzeug? Gib werkzeug an.", fehler = true)
        val argumente = a.optJSONObject("argumente") ?: runCatching { JSONObject(a.optString("argumente")) }.getOrNull() ?: JSONObject()
        val liste = try {
            SunoMcp.liste(context)?.takeIf { finde(it.werkzeuge, name) != null } ?: SunoMcp.werkzeugeAktualisieren(context)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { return fehler("Das Suno-Werkzeugangebot ließ sich nicht lesen", e) }
        val t = finde(liste.werkzeuge, name) ?: return Ergebnis("Suno hat kein Werkzeug „$name“. Vorhanden: ${liste.werkzeuge.joinToString { it.optString("name") }}.", fehler = true)
        val echterName = t.optString("name")
        val klasse = klasse(t)
        var senden = argumente
        if (klasse.schutz) {
            val ohneBestaetigung = JSONObject(argumente.toString()).apply { SUNO_BESTAETIGUNG.forEach { remove(it) } }
            val schluessel = echterName + "|" + normiert(ohneBestaetigung)
            val jetzt = System.currentTimeMillis()
            val worte = currentCoroutineContext()[ProgrammierChat.FranksWorte]
            ausstehend.entries.removeIf { jetzt - it.value.zeit > 20 * 60_000L }
            val vorgemerkt = ausstehend[schluessel]
            val spaetereNachricht = vorgemerkt != null && (worte == null || vorgemerkt.worte == null || vorgemerkt.worte !== worte)
            if (!a.optBoolean("bestaetigt") || !spaetereNachricht) {
                if (vorgemerkt == null || vorgemerkt.worte !== worte) ausstehend[schluessel] = Vormerkung(jetzt, worte)
                return Ergebnis(buildString {
                    append("Noch nicht ausgeführt: ").append(echterName).append(if (klasse == Klasse.LOESCHEN) " löscht etwas in Franks Suno-Konto. " else " verbraucht Suno-Credits oder das Download-Kontingent. ")
                    append("Beschreibung: ").append(kurz(t.optString("description"), 400)).append(' ')
                    kontostand()?.let { append("Aktueller Stand des Kontos: ").append(it).append(' ') }
                    append("Frag Frank jetzt in einem Satz, ob du das wirklich tun sollst (mit den Kosten, soweit bekannt), beende damit deine Antwort und ruf erst nach seinem ausdrücklichen Ja in seiner nächsten Nachricht suno_ausfuehren mit denselben Argumenten und bestaetigt=true auf.")
                    if (a.optBoolean("bestaetigt")) append(" (Die Bestätigung gilt noch nicht: Sie muss aus Franks nächster Nachricht nach dieser Rückfrage kommen.)")
                })
            }
            ausstehend.remove(schluessel)
            // Frank hat ja gesagt: Verlangt das Suno-Werkzeug selbst eine Bestätigung, ist sie damit gegeben (keine zweite Rückfrage).
            val felder = t.optJSONObject("inputSchema")?.optJSONObject("properties")
            senden = JSONObject(argumente.toString()).apply {
                SUNO_BESTAETIGUNG.forEach { f -> if (felder?.optJSONObject(f)?.optString("type") == "boolean") put(f, true) }
            }
        }
        return try {
            val r = SunoMcp.aufrufen(context, echterName, senden)
            Logbuch.aktion("Suno", "$echterName (${klasse.wort})${if (r.optBoolean("isError")) " meldet Fehler" else ""}")
            Ergebnis(ergebnisText(r), fehler = r.optBoolean("isError"))
        } catch (e: CancellationException) { throw e } catch (e: Exception) { fehler("Suno-Werkzeug $echterName gescheitert", e) }
    }

    /** Credit- und Kontingentstand über ein lesendes Konto-Werkzeug ohne Pflichtangaben, falls Suno eins anbietet. */
    private suspend fun kontostand(): String? {
        val t = SunoMcp.liste(context)?.werkzeuge?.firstOrNull { w ->
            val n = w.optString("name").lowercase()
            klasse(w) == Klasse.LESEN && Regex("credit|usage|balance|billing|quota|account|subscription|plan").containsMatchIn(n) &&
                (w.optJSONObject("inputSchema")?.optJSONArray("required")?.length() ?: 0) == 0
        } ?: return null
        return try {
            withTimeoutOrNull(15_000) { SunoMcp.aufrufen(context, t.optString("name"), JSONObject()) }?.let { kurz(ergebnisText(it), 600) }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    private fun finde(werkzeuge: List<JSONObject>, name: String): JSONObject? =
        werkzeuge.firstOrNull { it.optString("name") == name } ?: werkzeuge.firstOrNull { it.optString("name").equals(name, ignoreCase = true) }

    /** Das MCP-Ergebnis als Text fürs Modell: Texte, Links, eingebettete Ressourcen, sonst die strukturierte Antwort. */
    private fun ergebnisText(r: JSONObject): String {
        val teile = mutableListOf<String>()
        val inhalt = r.optJSONArray("content") ?: JSONArray()
        for (i in 0 until inhalt.length()) {
            val c = inhalt.optJSONObject(i) ?: continue
            when (c.optString("type")) {
                "text" -> c.optString("text").takeIf { it.isNotBlank() }?.let { teile += it }
                "resource_link" -> teile += "Link: ${c.optString("name").ifBlank { c.optString("title") }} ${c.optString("uri")}".trim() + (c.optString("mimeType").takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                "resource" -> c.optJSONObject("resource")?.let { res -> teile += res.optString("text").ifBlank { "Datei: ${res.optString("uri")} (${res.optString("mimeType")})" } }
                "image" -> teile += "(Bild ${c.optString("mimeType")}, hier nicht angezeigt)"
                "audio" -> teile += "(Audio ${c.optString("mimeType")}, hier nicht abspielbar)"
            }
        }
        val struktur = r.optJSONObject("structuredContent")
        if (struktur != null && teile.joinToString("").length < 40) teile += struktur.toString()
        val text = teile.joinToString("\n").ifBlank { if (r.optBoolean("isError")) "Suno meldet einen Fehler ohne Text." else "Suno hat ohne Inhalt geantwortet (erledigt)." }
        return if (text.length > 24_000) text.take(24_000) + "\n… (gekürzt)" else text
    }

    private fun nichtVerbunden() = "Suno ist nicht verbunden. Frank verbindet sein Konto in Jarvis unter Einstellungen, Reiter Konten, Bereich Suno."

    private fun fehler(was: String, e: Exception): Ergebnis {
        if (e is SunoKonto.NichtVerbunden) return Ergebnis(e.message ?: nichtVerbunden(), fehler = true, ursache = e)
        Logbuch.fehler("Suno", e, melden = false)
        return Ergebnis("$was: ${e.message ?: e.javaClass.simpleName}", fehler = true, ursache = e)
    }
}
