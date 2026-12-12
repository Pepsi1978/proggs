package de.frank.jarvis.video

import android.content.Context
import android.net.Uri
import de.frank.jarvis.auth.ChatTurn
import de.frank.jarvis.auth.CodexAuthException
import de.frank.jarvis.auth.CodexAuthManager
import de.frank.jarvis.auth.CodexModel
import de.frank.jarvis.auth.ReasoningEffort
import de.frank.jarvis.auth.codexChatPayload
import de.frank.jarvis.data.Anhang
import de.frank.jarvis.observability.Logbuch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import de.frank.jarvis.auth.TokenZaehler
import de.frank.jarvis.auth.ModellPflicht
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Ein angehängtes Video: nur ein Verweis (content://-Adresse) samt Eckdaten, die Datei selbst bleibt, wo sie ist. */
data class VideoVerweis(val uri: Uri, val name: String, val groesse: Long, val info: VideoInfo) {
    fun json(): JSONObject = JSONObject().put("uri", uri.toString()).put("name", name).put("groesse", groesse)
        .put("dauer_ms", info.dauerMs).put("breite", info.breite).put("hoehe", info.hoehe).put("fps", info.fps ?: JSONObject.NULL)
        .put("ton", info.hatTon).put("mime", info.mime)

    companion object {
        const val ENDUNG = ".jvideo"

        fun lesen(datei: File): VideoVerweis? = runCatching {
            val o = JSONObject(datei.readText())
            // Nur fremde content://-Adressen: nie file:// und nie Jarvis' eigener FileProvider (abgeglichene Verweise könnten sonst
            // App-private Dateien als „Video“ lesen und an den Programmierer hochladen).
            val uri = Uri.parse(o.getString("uri"))
            if (uri.scheme != "content" || uri.authority.orEmpty().startsWith("de.frank.jarvis")) return@runCatching null
            VideoVerweis(uri, o.optString("name", "Video").replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "Video" }, o.optLong("groesse"),
                VideoInfo(o.getLong("dauer_ms"), o.optInt("breite"), o.optInt("hoehe"), o.optDouble("fps").takeUnless { it.isNaN() }, o.optBoolean("ton"), o.optString("mime")))
        }.getOrNull()

        fun von(a: Anhang): VideoVerweis? = if (a.istVideo) lesen(a.datei) else null
    }
}

/**
 * Videoanalyse im normalen Chat mit GPT-6.3 Astra über den ChatGPT-Zugang von Jarvis (Codex-Backend).
 *
 * Warum kein natives `video_read`: Das Codex-Backend lehnt den Werkzeugtyp ab („Unsupported tool type: video_read“, geprüft am
 * 12.12.2026); es geht nur über einen separat abgerechneten API-Schlüssel. Über das Abo nimmt Astra aber Bilder und Ton
 * (`input_audio` mit data-URL) an. Deshalb bildet Jarvis den Client-Modus von `video_read` mit einem eigenen Funktionswerkzeug nach:
 * Astra fordert Abschnitte an, das Handy liefert genau deren Einzelbilder und Ton mit den Originalzeiten. Die Datei wird nie
 * hochgeladen; im Speicher liegt nur der jeweilige Abschnitt. Welche Teile tatsächlich angesehen und angehört wurden, hängt
 * die App selbst unter die Antwort, damit eine Teilprüfung nie als vollständige Analyse durchgeht.
 */
object VideoAnalyse {
    const val KEIN_BEZUG = "KEIN_VIDEOBEZUG"
    const val MAX_BILDER_JE_LESEN = 60
    const val MAX_TON_JE_LESEN = 120.0
    const val MAX_BILDER_GESAMT = 400
    const val MAX_TON_GESAMT = 600.0
    const val MAX_LESEN = 16
    private const val MAX_BILDRATE = 4.0
    private const val STANDARD_KANTE = 640
    /** So viele der letzten Leseergebnisse behalten Bilder und Ton im Verlauf; ältere schrumpfen auf Astras Notiz. */
    private const val MEDIEN_FENSTER = 1
    /** Obergrenze für eine ganze Analyse; danach Abbruch mit Meldung statt endlosem Warten. */
    private const val ZEITLIMIT_MS = 30 * 60_000L

    private val WERKZEUG = JSONObject("""{"type":"function","name":"video_lesen","strict":false,
        "description":"Liest einen Abschnitt eines angehängten Videos direkt vom Handy: Einzelbilder (jeweils mit ihrer genauen Zeit im Video) und/oder den Ton als WAV, mit den Originalzeiten. Zeiten in Sekunden ab Videobeginn.",
        "parameters":{"type":"object","properties":{
          "video":{"type":"integer","description":"Nummer des Videos (1 = erstes), nur bei mehreren nötig."},
          "start_sekunden":{"type":"number"},
          "ende_sekunden":{"type":"number","description":"exklusiv"},
          "bilder_pro_sekunde":{"type":"number","description":"0 = keine Bilder (nur Ton); 0.05 = ein Bild alle 20 s; höchstens 4."},
          "bildkante":{"type":"integer","description":"Längste Bildkante in Pixeln, 256 bis 1024, Standard 640. Größer nur für Text oder kleine Details."},
          "ton":{"type":"boolean","description":"true = Ton dieses Abschnitts mitliefern (höchstens 120 s je Aufruf)."},
          "notiz":{"type":"string","description":"Was du im vorigen Abschnitt gesehen und gehört hast, mit Zeitmarken (ältere Bilder und Töne werden aus dem Verlauf entfernt)."}
        },"required":["start_sekunden","ende_sekunden","bilder_pro_sekunde","ton"]}}""")

    private fun anweisung(nachfrage: Boolean) = """Du bist die Videoanalyse von Jarvis (GPT-6.3 Astra). Frank hat ein lokales Video im Chat angehängt. Du siehst und hörst es nur über das Werkzeug video_lesen: Es liefert Einzelbilder (mit ihrer genauen Zeit) und/oder den Ton eines Abschnitts mit den Originalzeiten des Videos.

Vorgehen:
- Kurze Videos (bis etwa 2 Minuten): ganz lesen, 1–2 Bilder pro Sekunde (bei schneller Bewegung bis 4) und den Ton.
- Lange Videos: zuerst eine Übersicht mit wenigen Bildern (etwa alle 10–60 Sekunden), dann gezielt die für die Frage relevanten Abschnitte mit mehr Bildern und Ton. Fragt Frank nach einer bestimmten Stelle, lies genau dort.
- Grenzen je Aufruf: höchstens $MAX_BILDER_JE_LESEN Bilder und ${MAX_TON_JE_LESEN.toInt()} s Ton. Insgesamt höchstens $MAX_BILDER_GESAMT Bilder, ${MAX_TON_GESAMT.toInt()} s Ton und $MAX_LESEN Aufrufe. Lies nichts doppelt.
- Ältere Bilder und Töne entfernt die App aus dem Verlauf: Halte deshalb in „notiz“ jedes Aufrufs fest, was du im vorigen Abschnitt gesehen und gehört hast, mit Zeitmarken.

Antwort: Deutsch, knapp und konkret. Zeitmarken immer als m:ss bzw. h:mm:ss in Originalzeit des Videos. Trenne klar:
„Gesehen:“ was auf den Bildern zu sehen ist, „Gehört:“ was im Ton zu hören ist, „Geschätzt:“ Schlussfolgerungen, Vermutungen und Unsicheres.
Zwischen zwei Bildern kann etwas passiert sein, das du nicht gesehen hast; sag das, wenn es für die Frage zählt. Behaupte nie, etwas angesehen oder angehört zu haben, das du nicht gelesen hast, und nenne ungeprüfte Teile, wenn sie für die Frage zählen. Die Liste der gelesenen Abschnitte hängt die App selbst an; wiederhole sie nicht.""" +
        (if (!nachfrage) "" else "\n\nDies ist eine Anschlussfrage im selben Gespräch. Der bisherige Austausch steht in der Nachricht; deine früheren Antworten beruhen auf damals gelesenen Abschnitten, deren Bilder und Ton du nicht mehr hast. Lies erneut, was du für die neue Frage brauchst. Antworte nur genau $KEIN_BEZUG, wenn Franks neue Nachricht nicht nach dem Inhalt des Videos fragt oder wenn sie eine Aktion verlangt (Aufgabe, Erinnerung, Termin, Ablage, Notiz, Nachricht, Programmieren o. Ä.): Dafür hat nur der normale Chat die Werkzeuge.")

    /** Ist die Datei noch lesbar (nicht gelöscht, Zugriff nicht abgelaufen, nicht von einem anderen Gerät abgeglichen)? */
    fun erreichbar(context: Context, v: VideoVerweis): Boolean =
        runCatching { context.contentResolver.openFileDescriptor(v.uri, "r")?.use { true } ?: false }.getOrDefault(false)

    /** Was gelesen wurde, für die Liste unter der Antwort. */
    private class Gelesen(val video: Int, val start: Double, val ende: Double, val bilder: Int, val rate: Double, val ton: Boolean)

    /**
     * Beantwortet [frage] zu [videos]. [bisher] = bisheriger Austausch im Gespräch seit dem Video (bei Anschlussfragen).
     * [zeige] bekommt den Fortschritt als kurzen Satz. Rückgabe null nur bei einer Anschlussfrage ohne Videobezug.
     */
    suspend fun beantworten(
        context: Context, auth: CodexAuthManager, videos: List<VideoVerweis>, frage: String, bisher: String?,
        /** Weitere Anhänge derselben Nachricht (Fotos, PDF-Seiten, Text), damit Astra sie mit dem Video zusammen sieht. */
        beilage: de.frank.jarvis.data.ModellAnhaenge? = null,
        /** Franks Tokenlimit je Durchgang (0 = keins) und die Frage, ob weitergemacht wird (true = noch ein Durchgang). */
        tokenGrenze: Int = 0,
        beiTokenlimit: suspend (verbraucht: Int, lesen: Int) -> Boolean = { _, _ -> false },
        zeige: (String) -> Unit,
    ): String? = withContext(Dispatchers.IO) {
        // Modellpflicht: Jede Anfrage gilt erst, wenn der Server GPT-6.3 Astra bestätigt; sonst Abbruch statt anderem Modell.
        // null heißt „kein Videobezug“ (Anschlussfrage); der Zeitablauf ist eine eigene Ausnahme, nicht ebenfalls null.
        try {
            withTimeout(ZEITLIMIT_MS) { withContext(ModellPflicht(CodexModel.ASTRA)) { analyse(context, auth, videos, frage, bisher, beilage, tokenGrenze, beiTokenlimit, zeige) } }
        } catch (e: TimeoutCancellationException) {
            throw VideoFehler("Die Videoanalyse hat nach ${ZEITLIMIT_MS / 60_000} Minuten abgebrochen. Bitte die Frage enger fassen (etwa mit Zeitangabe).")
        }
    }

    private suspend fun analyse(
        context: Context, auth: CodexAuthManager, videos: List<VideoVerweis>, frage: String, bisher: String?,
        beilage: de.frank.jarvis.data.ModellAnhaenge?, tokenGrenze: Int, beiTokenlimit: suspend (Int, Int) -> Boolean, zeige: (String) -> Unit,
    ): String? {
        if (videos.isEmpty()) throw VideoFehler("Kein Video gefunden.")
        if (!auth.isConnected) throw VideoFehler("Die Videoanalyse läuft mit GPT-6.3 Astra über die ChatGPT-Anmeldung. Bitte zuerst in den Einstellungen mit ChatGPT verbinden.")
        val nachfrage = bisher != null
        val input = JSONArray()
        val erste = JSONArray().put(JSONObject().put("type", "input_text").put("text", auftrag(videos, frage, bisher) + beilage?.text.orEmpty()))
        beilage?.bilder?.forEach { erste.put(JSONObject().put("type", "input_image").put("image_url", it)) }
        input.put(JSONObject().put("role", "user").put("content", erste))
        val zaehler = currentCoroutineContext()[TokenZaehler]
        // Wie im normalen Chat zählt für Franks Tokenlimit die Ausgabe des Modells (Denken und Antwort), nicht die Bild- und Ton-Eingabe.
        val tokenStart = zaehler?.ausgabe ?: 0L
        var tokenSchwelle = if (tokenGrenze > 0) tokenStart + tokenGrenze else Long.MAX_VALUE
        var schluss = false
        val gelesen = mutableListOf<Gelesen>()
        val medienStellen = mutableListOf<Pair<Int, String>>()
        var bilderGesamt = 0
        var tonGesamt = 0.0
        var aufrufe = 0
        zeige("Astra sieht sich das Video an")
        for (zug in 0 until MAX_LESEN + 3) {
            val letzter = schluss || zug >= MAX_LESEN + 2
            val payload = codexChatPayload(anweisung(nachfrage), listOf(ChatTurn("user", "-")), CodexModel.ASTRA, ReasoningEffort.MEDIUM, "jarvis-video")
                .put("input", input)
                .put("tools", JSONArray().put(WERKZEUG))
                .put("tool_choice", if (letzter) "none" else "auto")
                .put("parallel_tool_calls", false)
                .put("include", JSONArray().put("reasoning.encrypted_content"))
            val (items, _) = try { auth.responsesZug(payload) } catch (e: CodexAuthException) {
                if (zug == 0) throw AstraNichtVerfuegbar("GPT-6.3 Astra ist gerade nicht verfügbar: ${e.message}")
                throw VideoFehler("Videoanalyse unterbrochen: ${e.message}")
            }
            val aufrufeJetzt = items.filter { it.optString("type") == "function_call" }
            items.forEach { input.put(it) }
            if (aufrufeJetzt.isEmpty()) {
                val text = items.filter { it.optString("type") == "message" }.joinToString("\n") { m ->
                    val c = m.optJSONArray("content") ?: JSONArray()
                    (0 until c.length()).joinToString("") { c.optJSONObject(it)?.optString("text").orEmpty() }
                }.trim()
                if (text.isEmpty()) throw VideoFehler("Astra hat keine Antwort zum Video geliefert. Bitte erneut senden.")
                if (nachfrage && text.trim().trim('.', '"', '„', '“') == KEIN_BEZUG) return null
                Logbuch.aktion("Videoanalyse", "${gelesen.size} Abschnitt(e), $bilderGesamt Bilder, ${tonGesamt.roundToInt()} s Ton")
                return text.replace(KEIN_BEZUG, "").trim() + "\n\n" + uebersicht(videos, gelesen)
            }
            // Franks Tokenlimit: wie im normalen Chat fragen; ohne Weiter antwortet Astra jetzt mit dem bisher Gelesenen.
            val verbraucht = (zaehler?.ausgabe ?: 0L)
            if (!schluss && verbraucht >= tokenSchwelle) {
                if (beiTokenlimit((verbraucht - tokenStart).toInt(), aufrufe)) tokenSchwelle = verbraucht + tokenGrenze else schluss = true
            }
            for (aufruf in aufrufeJetzt) {
                val callId = aufruf.optString("call_id")
                val args = runCatching { JSONObject(aufruf.optString("arguments")) }.getOrDefault(JSONObject())
                val ausgabe: Any = try {
                    if (schluss) throw VideoFehler("Abgelehnt: Franks Tokenlimit ist erreicht. Antworte jetzt mit dem bisher Gelesenen und nenne, was ungeprüft blieb.")
                    // Nur echte Lesevorgänge zählen gegen das Leselimit; Ablehnungen begrenzt die Zahl der Züge.
                    lesen(context, videos, args, aufrufe + 1, bilderGesamt, tonGesamt, zeige).also { (g, _) ->
                        aufrufe++; gelesen += g; bilderGesamt += g.bilder; if (g.ton) tonGesamt += g.ende - g.start
                    }.second
                } catch (e: CancellationException) { throw e }
                catch (e: VideoFehler) { e.message.orEmpty() }
                catch (e: Exception) { Logbuch.fehler("Videoanalyse: Lesen", e); "Dieser Abschnitt ließ sich nicht lesen (Dekodierfehler). Versuche einen anderen Abschnitt oder antworte mit dem bisher Gelesenen." }
                val notiz = args.optString("notiz").trim()
                // Ältere Medien schrumpfen auf Astras eigene Notiz: Die Anfrage bleibt klein, auch bei langen Analysen.
                while (medienStellen.size >= MEDIEN_FENSTER) {
                    val (stelle, beschrieb) = medienStellen.removeAt(0)
                    input.optJSONObject(stelle)?.put("output", "[$beschrieb – Bilder und Ton aus dem Verlauf entfernt; deine Beobachtungen dazu stehen in deinen Notizen.]")
                }
                input.put(JSONObject().put("type", "function_call_output").put("call_id", callId).put("output", ausgabe))
                if (ausgabe is JSONArray) medienStellen += (input.length() - 1) to (ausgabe.optJSONObject(0)?.optString("text")?.substringBefore(':') ?: "Abschnitt")
                if (notiz.isNotEmpty()) Logbuch.aktion("Videoanalyse: Notiz", notiz.take(300))
            }
        }
        throw VideoFehler("Die Videoanalyse hat ihr Leselimit erreicht, ohne zu antworten. Bitte die Frage enger fassen (etwa mit Zeitangabe).")
    }

    private fun auftrag(videos: List<VideoVerweis>, frage: String, bisher: String?): String = buildString {
        append(if (videos.size == 1) "Angehängtes Video:\n" else "Angehängte Videos:\n")
        videos.forEachIndexed { i, v ->
            val inf = v.info
            append("${i + 1}. „${v.name}“: Länge ${VideoQuelle.zeit(inf.dauerMs / 1000.0, genau = true)} (${"%.1f".format(inf.dauerMs / 1000.0)} s), ${inf.breite}×${inf.hoehe}")
            inf.fps?.let { append(", etwa ${"%.0f".format(it)} Bilder/s") }
            append(if (inf.hatTon) ", mit Tonspur" else ", OHNE Tonspur").append('\n')
        }
        // Zu lang: die erste Nachricht (Franks ursprüngliche Frage) bleibt, gekürzt wird in der Mitte.
        if (bisher != null) append("\nBisheriger Austausch zu diesem Video:\n")
            .append(if (bisher.length <= 8000) bisher else bisher.substringBefore('\n').take(1000) + "\n[…]\n" + bisher.takeLast(7000)).append('\n')
        append("\nFranks ").append(if (bisher != null) "neue Nachricht" else "Frage").append(": ").append(frage.trim().ifEmpty { "Was passiert in diesem Video? Fasse es zusammen." })
    }

    /** Führt einen Leseaufruf aus. Rückgabe: was gelesen wurde und die Werkzeugausgabe (Text bei Ablehnung, sonst Bilder und Ton). */
    private suspend fun lesen(
        context: Context, videos: List<VideoVerweis>, a: JSONObject, nr: Int, bilderBisher: Int, tonBisher: Double, zeige: (String) -> Unit,
    ): Pair<Gelesen, JSONArray> {
        if (nr > MAX_LESEN) throw VideoFehler("Abgelehnt: Leselimit von $MAX_LESEN Aufrufen erreicht. Antworte jetzt mit dem bisher Gelesenen und nenne, was ungeprüft blieb.")
        val index = (a.optInt("video", 1) - 1).coerceIn(0, videos.size - 1)
        val v = videos[index]
        val dauer = v.info.dauerMs / 1000.0
        val start = a.optDouble("start_sekunden", 0.0).takeUnless { it.isNaN() }?.coerceIn(0.0, dauer) ?: 0.0
        val ende = a.optDouble("ende_sekunden", dauer).takeUnless { it.isNaN() }?.coerceIn(0.0, dauer) ?: dauer
        if (ende - start < 0.05) throw VideoFehler("Abgelehnt: Der Abschnitt ist leer. Das Video ist ${"%.1f".format(dauer)} s lang.")
        val rate = a.optDouble("bilder_pro_sekunde", 0.0).takeUnless { it.isNaN() }?.coerceIn(0.0, MAX_BILDRATE) ?: 0.0
        val tonGewuenscht = a.optBoolean("ton", false)
        val anzahl = if (rate <= 0) 0 else ceil((ende - start) * rate - 1e-6).toInt()
        if (anzahl == 0 && !tonGewuenscht) throw VideoFehler("Abgelehnt: Weder Bilder noch Ton angefordert.")
        if (anzahl > MAX_BILDER_JE_LESEN) throw VideoFehler("Abgelehnt: $anzahl Bilder sind mehr als $MAX_BILDER_JE_LESEN je Aufruf. Teile den Abschnitt oder senke bilder_pro_sekunde.")
        if (bilderBisher + anzahl > MAX_BILDER_GESAMT) throw VideoFehler("Abgelehnt: Das Bildbudget ($MAX_BILDER_GESAMT) reicht nur noch für ${MAX_BILDER_GESAMT - bilderBisher} Bilder.")
        val tonDauer = ende - start
        if (tonGewuenscht && v.info.hatTon && tonDauer > MAX_TON_JE_LESEN + 0.01) throw VideoFehler("Abgelehnt: Ton höchstens ${MAX_TON_JE_LESEN.toInt()} s je Aufruf. Teile den Abschnitt.")
        if (tonGewuenscht && v.info.hatTon && tonBisher + tonDauer > MAX_TON_GESAMT + 0.01) throw VideoFehler("Abgelehnt: Das Tonbudget (${MAX_TON_GESAMT.toInt()} s) reicht nur noch für ${(MAX_TON_GESAMT - tonBisher).toInt()} s.")
        val kante = a.optInt("bildkante", STANDARD_KANTE).coerceIn(256, 1024)
        val bereich = "${VideoQuelle.zeit(start)}–${VideoQuelle.zeit(ende)}"
        val aus = JSONArray()
        val bilder = if (anzahl == 0) emptyList() else VideoQuelle.bilder(context, v.uri, start, ende, rate, kante) { fertig, gesamt ->
            zeige("Astra liest das Video: Bilder $bereich ($fertig/$gesamt)")
        }
        var tonGelesen = false
        val tonText = when {
            !tonGewuenscht -> ""
            !v.info.hatTon -> " Ton: Das Video hat keine Tonspur."
            else -> {
                zeige("Astra liest das Video: Ton $bereich")
                val ton = VideoQuelle.ton(context, v.uri, start, ende)
                if (ton == null) " Ton: Das Video hat keine Tonspur." else { tonGelesen = true; aus.put(JSONObject().put("type", "input_text").put("text", "Ton ab ${VideoQuelle.zeit(start, true)} (${"%.1f".format(start)} s) bis ${VideoQuelle.zeit(ende, true)}:")); aus.put(JSONObject().put("type", "input_audio").put("audio_url", ton.dataUrl)); "" }
            }
        }
        val kopf = "Video ${index + 1}, Abschnitt $bereich: ${bilder.size} Bild(er)" + (if (tonGelesen) " und Ton" else "") + "." + tonText +
            (if (anzahl > 0 && bilder.size < anzahl) " ${anzahl - bilder.size} Bild(er) ließen sich nicht dekodieren." else "")
        val liste = JSONArray().put(JSONObject().put("type", "input_text").put("text", kopf))
        bilder.forEach { b ->
            liste.put(JSONObject().put("type", "input_text").put("text", "Bild bei ${VideoQuelle.zeit(b.sekunde, true)} (${"%.2f".format(b.sekunde)} s)"))
            liste.put(JSONObject().put("type", "input_image").put("image_url", b.dataUrl))
        }
        for (i in 0 until aus.length()) liste.put(aus.get(i))
        return Gelesen(index, start, ende, bilder.size, rate, tonGelesen) to liste
    }

    /** Die Liste unter der Antwort: welche Abschnitte Astra wirklich angesehen bzw. angehört hat. Von der App, nicht vom Modell. */
    private fun uebersicht(videos: List<VideoVerweis>, gelesen: List<Gelesen>): String = buildString {
        append("—\nGeprüft mit GPT-6.3 Astra, abschnittsweise aus Einzelbildern und Ton")
        videos.forEachIndexed { i, v ->
            val g = gelesen.filter { it.video == i }
            append("\n").append(if (videos.size > 1) "${i + 1}. „${v.name}“ " else "").append("(Länge ${VideoQuelle.zeit(v.info.dauerMs / 1000.0)}): ")
            if (g.isEmpty()) { append("nicht gelesen."); return@forEachIndexed }
            val bilder = g.filter { it.bilder > 0 }.sortedBy { it.start }.joinToString(", ") { "${VideoQuelle.zeit(it.start)}–${VideoQuelle.zeit(it.ende)} ${rate(it.rate)}" }
            append("Bilder ").append(bilder.ifEmpty { "keine" })
            append(" · Ton ")
            if (!v.info.hatTon) append("keine Tonspur")
            else {
                val ton = zusammen(g.filter { it.ton }.map { it.start to it.ende })
                append(if (ton.isEmpty()) "nicht angehört" else ton.joinToString(", ") { "${VideoQuelle.zeit(it.first)}–${VideoQuelle.zeit(it.second)}" })
                val gehoert = ton.sumOf { it.second - it.first }
                if (gehoert < v.info.dauerMs / 1000.0 - 1) append(" (Rest nicht angehört)")
            }
            append('.')
        }
    }

    private fun rate(r: Double): String = if (r >= 1) "${if (r % 1.0 == 0.0) r.toInt().toString() else "%.1f".format(r)}/s" else "alle ${(1 / r).roundToInt()} s"

    private fun zusammen(teile: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        val aus = mutableListOf<Pair<Double, Double>>()
        teile.sortedBy { it.first }.forEach { t ->
            val l = aus.lastOrNull()
            if (l != null && t.first <= l.second + 0.5) aus[aus.size - 1] = l.first to maxOf(l.second, t.second) else aus += t
        }
        return aus
    }
}
