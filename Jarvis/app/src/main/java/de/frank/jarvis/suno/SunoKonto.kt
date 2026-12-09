package de.frank.jarvis.suno

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import de.frank.jarvis.observability.Logbuch
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/**
 * Franks Suno-Konto am offiziellen Suno-MCP (`https://api.suno.com/mcp`, Beta seit 28.10.2026).
 *
 * Anmeldung nach OAuth 2.1 für native Apps (RFC 8252): Jarvis registriert sich bei jeder Anmeldung frisch als öffentlicher
 * Client (Dynamic Client Registration, kein Geheimnis), öffnet die Suno-Anmeldung im Browser und nimmt den Code über eine
 * Loopback-Adresse an (`http://127.0.0.1:<PORT>/callback`). Suno lehnt eigene App-Schemata als Rücksprung ab (geprüft
 * 09.12.2026), Loopback nimmt es an. Code-Tausch mit PKCE (S256), Erneuerung über das Refresh-Token (`offline_access`).
 * Alle Schlüssel liegen nur verschlüsselt auf dem Handy ([EncryptedSharedPreferences]), nie im Plugin, im Gedächtnis oder
 * in der Cloud-Sicherung.
 */
object SunoKonto {
    const val MCP_URL = "https://api.suno.com/mcp"
    private const val AUTH_BASIS = "https://studio-api-prod.suno.com/api/v2/external/oauth"
    private const val AUTHORIZE = "$AUTH_BASIS/authorize/"
    private const val TOKEN = "$AUTH_BASIS/token/"
    private const val REGISTRIERUNG = "$AUTH_BASIS/register/"
    private const val WIDERRUF = "$AUTH_BASIS/revoke_token/"
    /** Fester Loopback-Port: Die Rücksprungadresse ist bei Suno genau so registriert. */
    private const val PORT = 38_765
    private const val RUECKSPRUNG = "http://127.0.0.1:$PORT/callback"
    /** Alle Berechtigungen, die der Suno-MCP laut seinen öffentlichen Metadaten anbietet: Jarvis soll alles können, was das Konto darf. */
    const val SCOPES = "api:v0 credits:spend download library:read library:search library:write offline_access profile:read"
    private const val ANMELDE_ZEIT_MS = 5 * 60_000

    /** Für die Oberfläche: zählt bei jeder Änderung von Anmeldung oder Werkzeugliste hoch. */
    val stand = MutableStateFlow(0)
    /** Laufende Anmeldung im Browser (für den Knopf). */
    val anmeldungLaeuft = MutableStateFlow(false)
    /** Letzte Meldung für den Suno-Bereich der Einstellungen. */
    val meldung = MutableStateFlow<String?>(null)

    internal val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()

    private val tokenSperre = Mutex()
    @Volatile private var empfaenger: ServerSocket? = null
    @Volatile private var abgebrochen = false
    /** Läuft unabhängig vom Bildschirm weiter, während Frank im Browser ist. */
    private val ablauf = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile private var offen: SharedPreferences? = null
    private fun speicher(c: Context): SharedPreferences = offen ?: synchronized(this) {
        offen ?: EncryptedSharedPreferences.create(
            "jarvis_suno", MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC), c.applicationContext,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        ).also { offen = it }
    }

    /** Verbunden = erneuerbar (Refresh-Token) oder ein noch gültiges Zugangstoken. */
    fun verbunden(c: Context): Boolean = runCatching {
        val sp = speicher(c)
        sp.getString("refresh", null) != null || (sp.getString("access", null) != null && sp.getLong("ablauf", 0L) > System.currentTimeMillis())
    }.getOrDefault(false)
    fun gewaehrteScopes(c: Context): String = runCatching { speicher(c).getString("scope", "") ?: "" }.getOrDefault("")
    fun verbundenSeit(c: Context): Long = runCatching { speicher(c).getLong("seit", 0L) }.getOrDefault(0L)

    // ------------------------------------------------------------------ Für die Oberfläche

    fun anmeldungStarten(c: Context) {
        val app = c.applicationContext
        meldung.value = "Die Suno-Anmeldung ist im Browser geöffnet. Melde dich dort an und erlaube Jarvis den Zugriff (höchstens fünf Minuten)."
        ablauf.launch {
            val grund = anmelden(app)
            meldung.value = grund ?: "Suno ist verbunden. ${SunoMcp.beschreibung(app)}."
        }
    }

    /** Bricht eine wartende Anmeldung ab (Browser geschlossen, Fehlerseite ohne Rücksprung). */
    fun anmeldungAbbrechen() {
        abgebrochen = true
        runCatching { empfaenger?.close() }
    }

    fun aktualisierenStarten(c: Context) {
        val app = c.applicationContext
        meldung.value = "Lese das Werkzeugangebot bei Suno …"
        ablauf.launch {
            meldung.value = try { "Aktuell: ${SunoMcp.werkzeugeAktualisieren(app).werkzeuge.size} Suno-Werkzeuge." }
            catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "Das Werkzeugangebot ließ sich nicht lesen." }
        }
    }

    fun trennenStarten(c: Context) {
        val app = c.applicationContext
        ablauf.launch {
            val widerrufen = trennen(app)
            meldung.value = if (widerrufen) "Suno ist getrennt. Jarvis hat die Anmeldung bei Suno widerrufen und auf dem Handy gelöscht."
            else "Suno ist auf diesem Handy getrennt und die Anmeldung gelöscht. Den Widerruf bei Suno konnte Jarvis nicht bestätigen (Netz oder Suno nicht erreichbar)."
        }
    }

    // ------------------------------------------------------------------ Anmeldung

    /**
     * Ganze Anmeldung: Client registrieren, Browser öffnen, auf den Rücksprung warten, Code tauschen.
     * Gibt null zurück, wenn es geklappt hat, sonst den Grund in einem Satz.
     */
    suspend fun anmelden(c: Context): String? {
        if (!anmeldungLaeuft.compareAndSet(false, true)) return "Die Suno-Anmeldung läuft schon im Browser."
        abgebrochen = false
        try {
            val app = c.applicationContext
            // Bei jeder Anmeldung frisch registrieren: Ein von Suno abgeräumter alter Client führte sonst ins Leere.
            val clientId = clientRegistrieren()
            val verifier = zufall(48)
            val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
            val zustand = zufall(24)
            val adresse = Uri.parse(AUTHORIZE).buildUpon()
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("client_id", clientId)
                .appendQueryParameter("redirect_uri", RUECKSPRUNG)
                .appendQueryParameter("scope", SCOPES)
                .appendQueryParameter("state", zustand)
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("resource", MCP_URL)
                .build()
            // Erst lauschen, dann den Browser öffnen: Sonst könnte ein schneller Rücksprung (schon angemeldet) ins Leere gehen.
            val server = withContext(Dispatchers.IO) { ServerSocket(PORT, 4, InetAddress.getByName("127.0.0.1")) }
            empfaenger = server
            val code = try {
                withContext(Dispatchers.Main) {
                    app.startActivity(Intent(Intent.ACTION_VIEW, adresse).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                warteAufRuecksprung(server, zustand)
            } finally { empfaenger = null; runCatching { server.close() } }
            codeTauschen(app, clientId, code, verifier)
            Logbuch.aktion("Suno", "Konto verbunden (Berechtigungen: ${gewaehrteScopes(app)})")
            // Neue Anmeldung, neue Sitzung; gleich danach das tatsächliche Werkzeugangebot holen: erst dann weiß Jarvis, was dieses Konto kann.
            SunoMcp.sitzungZuruecksetzen()
            runCatching { SunoMcp.werkzeugeAktualisieren(app) }.onFailure { if (it is CancellationException) throw it; Logbuch.fehler("Suno Werkzeugliste", it) }
            zurueckZuJarvis(app)
            return null
        } catch (e: CancellationException) { throw e
        } catch (e: java.net.BindException) { return "Der Anmelde-Empfänger auf diesem Handy ist belegt (Port $PORT). Bitte gleich noch einmal versuchen."
        } catch (e: SocketTimeoutException) { return "Die Suno-Anmeldung wurde nicht innerhalb von fünf Minuten abgeschlossen."
        } catch (e: Exception) {
            if (abgebrochen) return "Die Suno-Anmeldung ist abgebrochen."
            Logbuch.fehler("Suno Anmeldung", e)
            return e.message ?: "Die Suno-Anmeldung ist gescheitert."
        } finally { anmeldungLaeuft.value = false; stand.value++ }
    }

    /** Selbstregistrierung bei Suno als öffentlicher Client mit Loopback-Rücksprung. */
    private suspend fun clientRegistrieren(): String {
        val koerper = JSONObject()
            .put("client_name", "Jarvis")
            .put("redirect_uris", JSONArray(listOf(RUECKSPRUNG)))
            .put("grant_types", JSONArray(listOf("authorization_code", "refresh_token")))
            .put("response_types", JSONArray(listOf("code")))
            .put("token_endpoint_auth_method", "none")
            .put("scope", SCOPES)
        val (code, text) = ausfuehren(Request.Builder().url(REGISTRIERUNG).post(koerper.toString().toRequestBody("application/json".toMediaType())).build())
            .use { it.code to it.body?.string().orEmpty() }
        val j = runCatching { JSONObject(text) }.getOrNull()
        val id = j?.optString("client_id").orEmpty()
        if (code !in 200..299 || id.isBlank()) throw IllegalStateException("Suno hat Jarvis nicht als Anwendung registriert ($code: ${j?.optString("error_description")?.ifBlank { null } ?: text.take(120)}).")
        return id
    }

    /**
     * Nimmt den Rücksprung des Browsers an, antwortet mit einer kleinen Seite und liefert den Code. Fremde, leere oder
     * kaputte Verbindungen (Browser öffnen gern Sockets auf Vorrat) werden übergangen; nur die Gesamtfrist oder Franks
     * Abbrechen (schließt den Empfänger) beenden das Warten.
     */
    private suspend fun warteAufRuecksprung(server: ServerSocket, zustand: String): String = runInterruptible(Dispatchers.IO) {
        val ende = System.currentTimeMillis() + ANMELDE_ZEIT_MS
        var ergebnis: Result<String>? = null
        while (ergebnis == null) {
            val rest = ende - System.currentTimeMillis()
            if (rest <= 0) throw SocketTimeoutException()
            server.soTimeout = rest.toInt()
            val verbindung = server.accept()
            try { verbindung.use { ergebnis = bearbeite(it, zustand) } }
            catch (_: java.io.IOException) { /* abgebrochene oder leere Verbindung */ }
            catch (_: IllegalArgumentException) { /* kaputte Anfrage */ }
        }
        ergebnis!!.getOrThrow()
    }

    /** Eine Verbindung: null = nicht unsere Antwort, weiter warten. Das Ergebnis steht fest, bevor die Seite geschrieben wird. */
    private fun bearbeite(s: java.net.Socket, zustand: String): Result<String>? {
        s.soTimeout = 3_000
        val leser = s.getInputStream().bufferedReader(Charsets.UTF_8)
        val zeile = leser.readLine() ?: return null
        // Kopfzeilen bis zur Leerzeile lesen, sonst setzt das Schließen die Verbindung zurück, bevor die Seite ankommt.
        var n = 0
        while (n++ < 100) { val kopf = leser.readLine() ?: break; if (kopf.isEmpty()) break }
        val pfad = zeile.split(' ').getOrNull(1).orEmpty()
        if (!pfad.startsWith("/callback")) { runCatching { seite(s, 404, "Nicht gefunden.") }; return null }
        val werte = runCatching {
            pfad.substringAfter('?', "").split('&').filter { it.contains('=') }
                .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        }.getOrNull()
        if (werte == null) { runCatching { seite(s, 400, "Ungültige Anfrage.") }; return null }
        val fehler = werte["error"]
        val state = werte["state"]
        val ergebnis: Result<String>?
        val status: Int
        val text: String
        when {
            // Eine Ablehnung ohne state übernimmt keinen Code und ist deshalb ungefährlich; mit fremdem state gehört sie nicht zu uns.
            fehler != null && (state == null || state == zustand) -> {
                ergebnis = Result.failure(IllegalStateException("Suno hat die Anmeldung abgelehnt (${werte["error_description"] ?: fehler})."))
                status = 400; text = "Suno hat die Anmeldung abgelehnt: ${werte["error_description"] ?: fehler}. Du kannst dieses Fenster schließen."
            }
            state != zustand -> { ergebnis = null; status = 400; text = "Diese Anmeldung gehört nicht zu Jarvis. Bitte in Jarvis neu starten." }
            werte["code"].isNullOrBlank() -> { ergebnis = null; status = 400; text = "Suno hat keinen Anmeldecode geschickt." }
            else -> { ergebnis = Result.success(werte.getValue("code")); status = 200; text = "Suno ist jetzt mit Jarvis verbunden. Du kannst dieses Fenster schließen und zu Jarvis zurückkehren." }
        }
        runCatching { seite(s, status, text) }
        return ergebnis
    }

    private fun seite(s: java.net.Socket, code: Int, text: String) {
        val html = "<!doctype html><html lang=\"de\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Jarvis · Suno</title></head>" +
            "<body style=\"font-family:sans-serif;padding:32px;font-size:18px;line-height:1.5\"><h2>Jarvis · Suno</h2><p>${text.replace("&", "&amp;").replace("<", "&lt;")}</p></body></html>"
        val bytes = html.toByteArray(Charsets.UTF_8)
        val status = when (code) { 200 -> "200 OK"; 404 -> "404 Not Found"; else -> "400 Bad Request" }
        s.getOutputStream().apply {
            write("HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            write(bytes); flush()
        }
    }

    private fun zurueckZuJarvis(c: Context) {
        runCatching {
            c.packageManager.getLaunchIntentForPackage(c.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)?.let { c.startActivity(it) }
        }
    }

    private suspend fun codeTauschen(c: Context, clientId: String, code: String, verifier: String) {
        val koerper = FormBody.Builder()
            .add("grant_type", "authorization_code").add("code", code).add("redirect_uri", RUECKSPRUNG)
            .add("client_id", clientId).add("code_verifier", verifier).add("resource", MCP_URL).build()
        val j = tokenAnfrage(koerper)
        tokenSperre.withLock {
            withContext(Dispatchers.IO) {
                speicher(c).edit().clear().putString("client_id", clientId).commit()
                speichereTokens(c, j, neu = true)
            }
        }
    }

    private suspend fun tokenAnfrage(koerper: FormBody): JSONObject {
        val (code, text) = ausfuehren(Request.Builder().url(TOKEN).post(koerper).header("Accept", "application/json").build()).use { it.code to it.body?.string().orEmpty() }
        val j = runCatching { JSONObject(text) }.getOrNull()
        if (code !in 200..299 || j == null || j.optString("access_token").isBlank()) {
            val art = j?.optString("error").orEmpty()
            val grund = j?.optString("error_description")?.ifBlank { null } ?: art.ifBlank { null } ?: "HTTP $code"
            // invalid_grant (Token widerrufen) und invalid_client/unauthorized_client (Client von Suno abgeräumt): neu anmelden.
            throw TokenFehler(art == "invalid_grant" || art == "invalid_client" || art == "unauthorized_client", "Suno hat die Anmeldung nicht angenommen ($grund).")
        }
        return j
    }

    private class TokenFehler(val ungueltig: Boolean, text: String) : Exception(text)

    private fun speichereTokens(c: Context, j: JSONObject, neu: Boolean) {
        val ablauf = System.currentTimeMillis() + j.optLong("expires_in", 3600L).coerceAtLeast(60L) * 1000L
        speicher(c).edit().apply {
            putString("access", j.getString("access_token"))
            putLong("ablauf", ablauf)
            // Manche Server drehen das Refresh-Token bei jeder Erneuerung; ohne neues bleibt das alte gültig.
            j.optString("refresh_token").takeIf { it.isNotBlank() }?.let { putString("refresh", it) }
            val scope = j.optString("scope").takeIf { it.isNotBlank() } ?: if (neu) SCOPES else null
            scope?.let { putString("scope", it) }
            if (neu) putLong("seit", System.currentTimeMillis())
        }.commit()
    }

    /**
     * Ein gültiges Zugangstoken, bei Bedarf erneuert. [erzwingen] nach einer 401-Antwort des Servers.
     * Eine abgelaufene, nicht erneuerbare Anmeldung wird gelöscht und meldet [NichtVerbunden].
     */
    suspend fun zugang(c: Context, erzwingen: Boolean = false): String = tokenSperre.withLock {
        val sp = withContext(Dispatchers.IO) { speicher(c) }
        val access = sp.getString("access", null)
        if (!erzwingen && access != null && sp.getLong("ablauf", 0L) - 60_000L > System.currentTimeMillis()) return@withLock access
        val refresh = sp.getString("refresh", null)
        val clientId = sp.getString("client_id", null)
        if (refresh == null || clientId == null) {
            if (access != null) withContext(Dispatchers.IO) { loeschen(c) }
            throw NichtVerbunden(if (access == null) "Suno ist nicht verbunden." else "Die Suno-Anmeldung ist abgelaufen.")
        }
        val j = try {
            tokenAnfrage(FormBody.Builder().add("grant_type", "refresh_token").add("refresh_token", refresh).add("client_id", clientId).add("resource", MCP_URL).build())
        } catch (e: TokenFehler) {
            if (e.ungueltig) { withContext(Dispatchers.IO) { loeschen(c) }; throw NichtVerbunden("Die Suno-Anmeldung ist abgelaufen oder wurde widerrufen.") }
            throw e
        }
        withContext(Dispatchers.IO) { speichereTokens(c, j, neu = false) }
        stand.value++
        sp.getString("access", null) ?: throw NichtVerbunden("Suno ist nicht verbunden.")
    }

    class NichtVerbunden(text: String) : Exception("$text Frank kann Suno in Jarvis unter Einstellungen, Reiter Konten, Bereich Suno verbinden.")

    /**
     * Trennen: Token bei Suno widerrufen (soweit erreichbar) und alles Gespeicherte löschen, unter der Token-Sperre, damit
     * keine gleichzeitige Erneuerung danach wieder Schlüssel schreibt. true = Suno hat den Widerruf bestätigt.
     */
    suspend fun trennen(c: Context): Boolean = tokenSperre.withLock {
        val sp = withContext(Dispatchers.IO) { speicher(c) }
        val clientId = sp.getString("client_id", null)
        val tokens = listOfNotNull(sp.getString("refresh", null)?.let { it to "refresh_token" }, sp.getString("access", null)?.let { it to "access_token" })
        var bestaetigt = tokens.isNotEmpty()
        for ((token, art) in tokens) {
            val ok = try {
                val koerper = FormBody.Builder().add("token", token).add("token_type_hint", art).apply { clientId?.let { add("client_id", it) } }.build()
                ausfuehren(Request.Builder().url(WIDERRUF).post(koerper).build()).use { it.isSuccessful }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
            bestaetigt = bestaetigt && ok
        }
        withContext(Dispatchers.IO) { sp.edit().clear().commit(); SunoMcp.vergessen(c) }
        stand.value++
        Logbuch.aktion("Suno", "Konto getrennt" + if (bestaetigt) "" else " (Widerruf bei Suno nicht bestätigt)")
        bestaetigt
    }

    private fun loeschen(c: Context) {
        speicher(c).edit().remove("access").remove("refresh").remove("ablauf").remove("scope").remove("seit").commit()
        SunoMcp.sitzungZuruecksetzen()
        stand.value++
    }

    /** OkHttp-Aufruf, der bei Abbruch der Koroutine (Zeitgrenze, Frank bricht ab) wirklich abgebrochen wird. */
    internal suspend fun ausfuehren(anfrage: Request, client: OkHttpClient = http): Response = suspendCancellableCoroutine { k ->
        val aufruf = client.newCall(anfrage)
        k.invokeOnCancellation { aufruf.cancel() }
        aufruf.enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) { if (k.isActive) k.resume(response) else response.close() }
            override fun onFailure(call: Call, e: java.io.IOException) { if (k.isActive) k.resumeWithException(e) }
        })
    }

    private val zufallsQuelle = SecureRandom()
    private fun zufall(bytes: Int): String = ByteArray(bytes).also { zufallsQuelle.nextBytes(it) }.let(::b64)
    private fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
