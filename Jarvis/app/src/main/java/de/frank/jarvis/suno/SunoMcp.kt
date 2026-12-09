package de.frank.jarvis.suno

import android.content.Context
import de.frank.jarvis.observability.Logbuch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/**
 * MCP-Client für den offiziellen Suno-Server (Streamable HTTP, JSON-RPC 2.0). Jarvis kennt die Suno-Werkzeuge nicht fest,
 * sondern liest nach der Anmeldung das tatsächliche Angebot des Kontos (`tools/list`, alle Seiten) und ruft sie über
 * `tools/call` auf. So kommen neue oder geänderte Werkzeuge von Suno ohne App-Update an.
 */
object SunoMcp {
    private const val PROTOKOLL = "2025-06-18"
    private const val DATEI = "suno_werkzeuge.json"
    /** Nach dieser Zeit liest Jarvis das Werkzeugangebot im Hintergrund neu. */
    private const val FRISCH_MS = 12 * 3_600_000L
    /** Nach einem gescheiterten Hintergrundabruf so lange nicht erneut versuchen. */
    private const val PAUSE_NACH_FEHLER_MS = 30 * 60_000L

    private val sitzungsSperre = Mutex()
    @Volatile private var sitzung: String? = null
    @Volatile private var protokoll: String = PROTOKOLL
    @Volatile private var initialisiert = false
    @Volatile private var naechsteId = 1L
    @Volatile private var zwischenspeicher: Liste? = null
    @Volatile private var anleitung: String = ""
    @Volatile private var serverName: String = ""
    @Volatile private var letzteSitzungsAngabe: String = ""
    private val hintergrundLaeuft = AtomicBoolean(false)
    @Volatile private var letzterFehlschlag = 0L

    /** Das zuletzt gelesene Werkzeugangebot samt Server-Hinweisen. */
    class Liste(val werkzeuge: List<JSONObject>, val anleitung: String, val server: String, val stand: Long) {
        /** Ändert sich mit Namen, Beschreibungen, Schemas und Hinweisen: Dann baut die feste Anweisung neu. */
        val fassung: Int by lazy { (werkzeuge.joinToString("\u0001") { it.toString() } + "\u0002" + anleitung).hashCode() }
    }

    class Fehler(text: String) : Exception(text)

    // ------------------------------------------------------------------ Werkzeugangebot

    /** Gespeichertes Angebot (ohne Netz), null = noch nie gelesen. */
    fun liste(c: Context): Liste? = zwischenspeicher ?: runCatching {
        val f = File(c.filesDir, DATEI)
        if (!f.exists()) return null
        val j = JSONObject(f.readText())
        val a = j.getJSONArray("werkzeuge")
        Liste((0 until a.length()).map { a.getJSONObject(it) }, j.optString("anleitung"), j.optString("server"), j.optLong("stand"))
    }.getOrNull()?.also { zwischenspeicher = it }

    fun veraltet(c: Context): Boolean = liste(c)?.let { System.currentTimeMillis() - it.stand > FRISCH_MS } ?: true

    /** Liest das vollständige Angebot frisch (alle Seiten von `tools/list`) und speichert es. */
    suspend fun werkzeugeAktualisieren(c: Context): Liste = withContext(Dispatchers.IO) {
        val app = c.applicationContext
        sicherInitialisiert(app)
        val alle = mutableListOf<JSONObject>()
        var cursor: String? = null
        var seiten = 0
        do {
            val ergebnis = anfrage(app, "tools/list", JSONObject().apply { cursor?.let { put("cursor", it) } })
            val a = ergebnis.optJSONArray("tools") ?: JSONArray()
            for (i in 0 until a.length()) alle += a.getJSONObject(i)
            cursor = ergebnis.optString("nextCursor").takeIf { it.isNotBlank() && it != "null" }
        } while (cursor != null && ++seiten < 50)
        // Zwischendurch getrennt: nichts mehr speichern.
        if (!SunoKonto.verbunden(app)) throw SunoKonto.NichtVerbunden("Suno ist nicht verbunden.")
        val neu = Liste(alle, anleitung, serverName, System.currentTimeMillis())
        val j = JSONObject().put("werkzeuge", JSONArray(alle)).put("anleitung", neu.anleitung).put("server", neu.server).put("stand", neu.stand)
        // Atomar: erst eine neue Datei, dann umbenennen, damit ein abgebrochener Lauf nie eine halbe Liste hinterlässt.
        val ziel = File(app.filesDir, DATEI)
        val tmp = File(app.filesDir, "$DATEI.neu")
        tmp.writeText(j.toString())
        if (!tmp.renameTo(ziel)) { ziel.delete(); tmp.renameTo(ziel) }
        zwischenspeicher = neu
        SunoKonto.stand.value++
        Logbuch.aktion("Suno Werkzeuge", "${alle.size} Werkzeuge: ${alle.joinToString(", ") { it.optString("name") }}")
        neu
    }

    /** Beim Trennen: Angebot und Sitzung vergessen. */
    fun vergessen(c: Context) {
        runCatching { File(c.filesDir, DATEI).delete() }
        zwischenspeicher = null
        sitzungZuruecksetzen()
        SunoKonto.stand.value++
    }

    /** Nach neuer oder verlorener Anmeldung: nächste Anfrage baut die MCP-Sitzung neu auf. */
    fun sitzungZuruecksetzen() { sitzung = null; initialisiert = false }

    /** Liest das Angebot neu, wenn es älter als 12 Stunden ist: höchstens ein Lauf gleichzeitig, nach Fehlern 30 Minuten Pause. */
    suspend fun beiBedarfAktualisieren(c: Context) {
        if (!SunoKonto.verbunden(c) || !veraltet(c)) return
        if (System.currentTimeMillis() - letzterFehlschlag < PAUSE_NACH_FEHLER_MS) return
        if (!hintergrundLaeuft.compareAndSet(false, true)) return
        try { werkzeugeAktualisieren(c) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { letzterFehlschlag = System.currentTimeMillis(); Logbuch.fehler("Suno Werkzeugliste", e, melden = false) }
        finally { hintergrundLaeuft.set(false) }
    }

    // ------------------------------------------------------------------ Aufruf

    /** Ruft ein Suno-Werkzeug auf und liefert das rohe MCP-Ergebnis (`content`, `structuredContent`, `isError`). */
    suspend fun aufrufen(c: Context, name: String, argumente: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val app = c.applicationContext
        sicherInitialisiert(app)
        anfrage(app, "tools/call", JSONObject().put("name", name).put("arguments", argumente))
    }

    // ------------------------------------------------------------------ Sitzung

    private suspend fun sicherInitialisiert(c: Context) {
        if (initialisiert) return
        sitzungsSperre.withLock {
            if (initialisiert) return
            sitzung = null
            val antwort = senden(c, "initialize", JSONObject()
                .put("protocolVersion", PROTOKOLL)
                .put("capabilities", JSONObject())
                .put("clientInfo", JSONObject().put("name", "Jarvis").put("version", de.frank.jarvis.BuildConfig.VERSION_NAME)), mitId = true, imInit = true)
            val r = antwort ?: throw Fehler("Der Suno-Server hat die Verbindung nicht bestätigt.")
            protokoll = r.optString("protocolVersion").ifBlank { PROTOKOLL }
            anleitung = r.optString("instructions")
            serverName = r.optJSONObject("serverInfo")?.let { "${it.optString("name")} ${it.optString("version")}".trim() }.orEmpty()
            val angabe = "Server $serverName, Protokoll $protokoll, Fähigkeiten ${r.optJSONObject("capabilities")}"
            // Nur wenn sich Server, Protokoll oder Fähigkeiten ändern: sonst stünde es bei jedem Prozessstart im Logbuch.
            if (angabe != letzteSitzungsAngabe) { letzteSitzungsAngabe = angabe; Logbuch.aktion("Suno-Sitzung", angabe) }
            senden(c, "notifications/initialized", null, mitId = false, imInit = true)
            initialisiert = true
        }
    }

    /** Eine Anfrage mit einer Erneuerung der Anmeldung (401) und einem Neuaufbau der Sitzung (404) als Wiederholung. */
    private suspend fun anfrage(c: Context, methode: String, params: JSONObject): JSONObject {
        return try {
            senden(c, methode, params, mitId = true, imInit = false) ?: JSONObject()
        } catch (e: SitzungWeg) {
            initialisiert = false
            sicherInitialisiert(c)
            senden(c, methode, params, mitId = true, imInit = false) ?: JSONObject()
        }
    }

    private class SitzungWeg : Exception()

    private suspend fun senden(c: Context, methode: String, params: JSONObject?, mitId: Boolean, imInit: Boolean): JSONObject? {
        var erneuert = false
        while (true) {
            val token = SunoKonto.zugang(c, erzwingen = erneuert)
            val id = if (mitId) synchronized(this) { naechsteId++ } else null
            val koerper = JSONObject().put("jsonrpc", "2.0").put("method", methode).apply {
                id?.let { put("id", it) }
                params?.let { put("params", it) }
            }
            val anfrage = Request.Builder().url(SunoKonto.MCP_URL)
                .post(koerper.toString().toRequestBody("application/json".toMediaType()))
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json, text/event-stream")
                .apply {
                    sitzung?.let { header("Mcp-Session-Id", it) }
                    if (methode != "initialize") header("MCP-Protocol-Version", protokoll)
                }.build()
            val antwort = SunoKonto.ausfuehren(anfrage)
            // Bricht die Koroutine während des Lesens ab (Zeitgrenze, neue Frage), schließt das die Antwort und beendet das Lesen.
            val abbruch = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) runCatching { antwort.close() } }
            try {
                antwort.use { r ->
                    if (r.code == 401 && !erneuert) { erneuert = true; return@use }
                    if (r.code == 404 && sitzung != null && !imInit) throw SitzungWeg()
                    if (methode == "initialize") r.header("Mcp-Session-Id")?.let { sitzung = it }
                    if (r.code == 401) throw SunoKonto.NichtVerbunden("Suno nimmt die Anmeldung nicht mehr an.")
                    if (r.code == 403) throw Fehler("Suno verweigert diesen Zugriff (403). Vermutlich fehlt dem Konto die Berechtigung oder der Tarif.")
                    if (r.code == 202 || id == null) return null
                    if (!r.isSuccessful) throw Fehler("Der Suno-Server antwortet mit HTTP ${r.code}: ${r.body?.string().orEmpty().take(300)}")
                    val nachricht = lies(r, id) ?: throw Fehler("Der Suno-Server hat auf $methode keine Antwort geschickt.")
                    nachricht.optJSONObject("error")?.let { f ->
                        throw Fehler("Suno meldet einen Fehler (${f.optInt("code")}): ${f.optString("message")}${f.opt("data")?.let { " · $it" }.orEmpty()}")
                    }
                    return nachricht.optJSONObject("result") ?: JSONObject()
                }
            } finally { abbruch?.dispose() }
        }
    }

    /** Antwort als JSON oder als Server-Sent-Events: die Nachricht mit unserer Kennung. */
    private fun lies(r: Response, id: Long): JSONObject? {
        val art = r.header("Content-Type").orEmpty()
        val quelle = r.body?.source() ?: return null
        if (!art.contains("text/event-stream")) {
            val text = quelle.readUtf8()
            if (text.isBlank()) return null
            val roh = text.trim()
            return if (roh.startsWith("[")) JSONArray(roh).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optLong("id", -1) == id } }
            else JSONObject(roh)
        }
        val daten = StringBuilder()
        while (true) {
            val zeile = quelle.readUtf8Line() ?: break
            when {
                zeile.startsWith("data:") -> daten.append(zeile.removePrefix("data:").trimStart()).append('\n')
                zeile.isEmpty() && daten.isNotEmpty() -> {
                    val j = runCatching { JSONObject(daten.toString().trim()) }.getOrNull()
                    daten.setLength(0)
                    if (j != null && j.has("id") && !j.has("method") && j.optLong("id", -1) == id) return j
                    // Anfragen des Servers an den Client (Rückfragen, Sampling) unterstützt Jarvis nicht; Hinweise und Fortschritt überspringen.
                }
            }
        }
        return runCatching { JSONObject(daten.toString().trim()) }.getOrNull()?.takeIf { it.optLong("id", -1) == id }
    }

    /** Kurzer Status für die Oberfläche. */
    fun beschreibung(c: Context): String {
        val l = liste(c) ?: return "Werkzeugangebot noch nicht gelesen"
        return "${l.werkzeuge.size} Suno-Werkzeuge" + (if (l.server.isNotBlank()) " · ${l.server}" else "")
    }
}
