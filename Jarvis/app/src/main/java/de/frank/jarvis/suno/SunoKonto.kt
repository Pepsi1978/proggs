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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Franks Suno-Konto am offiziellen Suno-MCP (`https://api.suno.com/mcp`, Beta seit 28.10.2026).
 *
 * Anmeldung nach OAuth 2.1 für native Apps (RFC 8252): Jarvis registriert sich einmal selbst als öffentlicher Client
 * (Dynamic Client Registration, kein Geheimnis), öffnet die Suno-Anmeldung im Browser und nimmt den Code über eine
 * Loopback-Adresse an (`http://127.0.0.1:<PORT>/callback`). Suno lehnt eigene App-Schemata als Rücksprung ab (geprüft
 * 09.12.2026), Loopback nimmt es an. Code-Tausch mit PKCE (S256), Erneuerung über das Refresh-Token (`offline_access`).
 * Alle Schlüssel liegen nur verschlüsselt auf dem Handy ([EncryptedSharedPreferences]), nie im Plugin oder im Gedächtnis.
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

    internal val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()

    private val tokenSperre = Mutex()
    @Volatile private var offen: SharedPreferences? = null
    private fun speicher(c: Context): SharedPreferences = offen ?: synchronized(this) {
        offen ?: EncryptedSharedPreferences.create(
            "jarvis_suno", MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC), c.applicationContext,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        ).also { offen = it }
    }

    fun verbunden(c: Context): Boolean = runCatching { speicher(c).getString("refresh", null) != null || speicher(c).getString("access", null) != null }.getOrDefault(false)
    fun gewaehrteScopes(c: Context): String = runCatching { speicher(c).getString("scope", "") ?: "" }.getOrDefault("")
    fun verbundenSeit(c: Context): Long = runCatching { speicher(c).getLong("seit", 0L) }.getOrDefault(0L)

    // ------------------------------------------------------------------ Für die Oberfläche

    /** Letzte Meldung für den Suno-Bereich der Einstellungen. */
    val meldung = MutableStateFlow<String?>(null)
    /** Läuft unabhängig vom Bildschirm weiter, während Frank im Browser ist. */
    private val ablauf = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)

    fun anmeldungStarten(c: Context) {
        val app = c.applicationContext
        meldung.value = "Die Suno-Anmeldung ist im Browser geöffnet. Melde dich dort an und erlaube Jarvis den Zugriff."
        ablauf.launch {
            val grund = anmelden(app)
            meldung.value = grund ?: "Suno ist verbunden. ${SunoMcp.beschreibung(app)}."
        }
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
        ablauf.launch { trennen(app); meldung.value = "Suno ist getrennt. Jarvis hat die Anmeldung bei Suno widerrufen und gelöscht." }
    }

    // ------------------------------------------------------------------ Anmeldung

    /**
     * Ganze Anmeldung: Client sicherstellen, Browser öffnen, auf den Rücksprung warten, Code tauschen.
     * Gibt null zurück, wenn es geklappt hat, sonst den Grund in einem Satz.
     */
    suspend fun anmelden(c: Context): String? {
        if (!anmeldungLaeuft.compareAndSet(false, true)) return "Die Suno-Anmeldung läuft schon im Browser."
        try {
            val app = c.applicationContext
            val clientId = withContext(Dispatchers.IO) { clientSicherstellen(app) }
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
            val code = try {
                withContext(Dispatchers.Main) {
                    app.startActivity(Intent(Intent.ACTION_VIEW, adresse).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                warteAufRuecksprung(server, zustand)
            } finally { runCatching { server.close() } }
            withContext(Dispatchers.IO) { codeTauschen(app, clientId, code, verifier) }
            Logbuch.aktion("Suno", "Konto verbunden (Berechtigungen: ${gewaehrteScopes(app)})")
            // Gleich danach das tatsächliche Werkzeugangebot holen: erst dann weiß Jarvis, was dieses Konto kann.
            runCatching { SunoMcp.werkzeugeAktualisieren(app) }.onFailure { if (it is CancellationException) throw it; Logbuch.fehler("Suno Werkzeugliste", it) }
            zurueckZuJarvis(app)
            return null
        } catch (e: CancellationException) { throw e
        } catch (e: java.net.BindException) { return "Der Anmelde-Empfänger auf diesem Handy ist belegt (Port $PORT). Bitte gleich noch einmal versuchen."
        } catch (e: SocketTimeoutException) { return "Die Suno-Anmeldung wurde nicht innerhalb von fünf Minuten abgeschlossen."
        } catch (e: Exception) { Logbuch.fehler("Suno Anmeldung", e); return e.message ?: "Die Suno-Anmeldung ist gescheitert."
        } finally { anmeldungLaeuft.value = false; stand.value++ }
    }

    /** Einmalige Selbstregistrierung bei Suno; die Client-Kennung bleibt danach gespeichert. */
    private fun clientSicherstellen(c: Context): String {
        speicher(c).getString("client_id", null)?.takeIf { speicher(c).getString("client_ruecksprung", null) == RUECKSPRUNG }?.let { return it }
        val koerper = JSONObject()
            .put("client_name", "Jarvis")
            .put("redirect_uris", JSONArray(listOf(RUECKSPRUNG)))
            .put("grant_types", JSONArray(listOf("authorization_code", "refresh_token")))
            .put("response_types", JSONArray(listOf("code")))
            .put("token_endpoint_auth_method", "none")
            .put("scope", SCOPES)
        val antwort = http.newCall(Request.Builder().url(REGISTRIERUNG).post(koerper.toString().toRequestBody("application/json".toMediaType())).build()).execute()
        val text = antwort.use { it.body?.string().orEmpty() }
        val j = runCatching { JSONObject(text) }.getOrNull()
        val id = j?.optString("client_id").orEmpty()
        if (!antwort.isSuccessful || id.isBlank()) throw IllegalStateException("Suno hat Jarvis nicht als Anwendung registriert (${antwort.code}: ${j?.optString("error_description")?.ifBlank { null } ?: text.take(120)}).")
        speicher(c).edit().putString("client_id", id).putString("client_ruecksprung", RUECKSPRUNG).apply()
        return id
    }

    /**
     * Nimmt den Rücksprung des Browsers an, antwortet mit einer kleinen Seite und liefert den Code. Fremde oder leere
     * Verbindungen (Browser öffnen gern Sockets auf Vorrat) werden übergangen; nur die Gesamtfrist beendet das Warten.
     */
    private suspend fun warteAufRuecksprung(server: ServerSocket, zustand: String): String = runInterruptible(Dispatchers.IO) {
        val ende = System.currentTimeMillis() + ANMELDE_ZEIT_MS
        var ergebnis: Result<String>? = null
        while (ergebnis == null) {
            val rest = ende - System.currentTimeMillis()
            if (rest <= 0) throw SocketTimeoutException()
            server.soTimeout = rest.toInt()
            val verbindung = server.accept()
            try { verbindung.use { ergebnis = bearbeite(it, zustand) } } catch (_: java.io.IOException) { /* abgebrochene oder leere Verbindung */ }
        }
        ergebnis!!.getOrThrow()
    }

    /** Eine Verbindung: null = nicht unsere Antwort, weiter warten. */
    private fun bearbeite(s: java.net.Socket, zustand: String): Result<String>? {
        s.soTimeout = 3_000
        val leser = s.getInputStream().bufferedReader(Charsets.UTF_8)
        val zeile = leser.readLine() ?: return null
        // Kopfzeilen bis zur Leerzeile lesen, sonst setzt das Schließen die Verbindung zurück, bevor die Seite ankommt.
        var n = 0
        while (n++ < 100) { val kopf = leser.readLine() ?: break; if (kopf.isEmpty()) break }
        val pfad = zeile.split(' ').getOrNull(1).orEmpty()
        if (!pfad.startsWith("/callback")) { seite(s, 404, "Nicht gefunden."); return null }
        val werte = pfad.substringAfter('?', "").split('&').filter { it.contains('=') }
            .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val fehler = werte["error"]
        return when {
            werte["state"] != zustand -> { seite(s, 400, "Diese Anmeldung gehört nicht zu Jarvis. Bitte in Jarvis neu starten."); null }
            fehler != null -> {
                seite(s, 400, "Suno hat die Anmeldung abgelehnt: ${werte["error_description"] ?: fehler}. Du kannst dieses Fenster schließen.")
                Result.failure(IllegalStateException("Suno hat die Anmeldung abgelehnt (${werte["error_description"] ?: fehler})."))
            }
            werte["code"].isNullOrBlank() -> { seite(s, 400, "Suno hat keinen Anmeldecode geschickt."); null }
            else -> { seite(s, 200, "Suno ist jetzt mit Jarvis verbunden. Du kannst dieses Fenster schließen und zu Jarvis zurückkehren."); Result.success(werte.getValue("code")) }
        }
    }

    private fun seite(s: java.net.Socket, code: Int, text: String) {
        val html = "<!doctype html><html lang=\"de\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Jarvis · Suno</title></head>" +
            "<body style=\"font-family:sans-serif;padding:32px;font-size:18px;line-height:1.5\"><h2>Jarvis · Suno</h2><p>${text.replace("<", "&lt;")}</p></body></html>"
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

    private fun codeTauschen(c: Context, clientId: String, code: String, verifier: String) {
        val koerper = FormBody.Builder()
            .add("grant_type", "authorization_code").add("code", code).add("redirect_uri", RUECKSPRUNG)
            .add("client_id", clientId).add("code_verifier", verifier).add("resource", MCP_URL).build()
        speichereTokens(c, tokenAnfrage(koerper), neu = true)
    }

    private fun tokenAnfrage(koerper: FormBody): JSONObject {
        val antwort = http.newCall(Request.Builder().url(TOKEN).post(koerper).header("Accept", "application/json").build()).execute()
        val text = antwort.use { it.body?.string().orEmpty() }
        val j = runCatching { JSONObject(text) }.getOrNull()
        if (!antwort.isSuccessful || j == null || j.optString("access_token").isBlank()) {
            val grund = j?.optString("error_description")?.ifBlank { null } ?: j?.optString("error")?.ifBlank { null } ?: "HTTP ${antwort.code}"
            throw TokenFehler(j?.optString("error") == "invalid_grant", "Suno hat die Anmeldung nicht angenommen ($grund).")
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
            j.optString("scope").takeIf { it.isNotBlank() }?.let { putString("scope", it) } ?: if (neu) putString("scope", SCOPES) else Unit
            if (neu) putLong("seit", System.currentTimeMillis())
        }.commit()
    }

    /**
     * Ein gültiges Zugangstoken, bei Bedarf erneuert. [erzwingen] nach einer 401-Antwort des Servers.
     * Null = nicht verbunden; eine abgelaufene, nicht erneuerbare Anmeldung wird gelöscht und meldet [NichtVerbunden].
     */
    suspend fun zugang(c: Context, erzwingen: Boolean = false): String = tokenSperre.withLock {
        withContext(Dispatchers.IO) {
            val sp = speicher(c)
            val access = sp.getString("access", null)
            if (!erzwingen && access != null && sp.getLong("ablauf", 0L) - 60_000L > System.currentTimeMillis()) return@withContext access
            val refresh = sp.getString("refresh", null) ?: throw NichtVerbunden(if (access == null) "Suno ist nicht verbunden." else "Die Suno-Anmeldung ist abgelaufen.")
            val clientId = sp.getString("client_id", null) ?: throw NichtVerbunden("Suno ist nicht verbunden.")
            try {
                speichereTokens(c, tokenAnfrage(FormBody.Builder().add("grant_type", "refresh_token").add("refresh_token", refresh).add("client_id", clientId).add("resource", MCP_URL).build()), neu = false)
            } catch (e: TokenFehler) {
                if (e.ungueltig) { loeschen(c); throw NichtVerbunden("Die Suno-Anmeldung ist abgelaufen oder wurde widerrufen.") }
                throw e
            }
            stand.value++
            sp.getString("access", null) ?: throw NichtVerbunden("Suno ist nicht verbunden.")
        }
    }

    class NichtVerbunden(text: String) : Exception("$text Frank kann Suno in Jarvis unter Einstellungen, Reiter Konten, Bereich Suno verbinden.")

    /** Trennen: Token bei Suno widerrufen (soweit erreichbar) und alles Gespeicherte löschen. */
    suspend fun trennen(c: Context) = withContext(Dispatchers.IO) {
        val sp = speicher(c)
        val clientId = sp.getString("client_id", null)
        listOfNotNull(sp.getString("refresh", null)?.let { it to "refresh_token" }, sp.getString("access", null)?.let { it to "access_token" }).forEach { (token, art) ->
            runCatching {
                val koerper = FormBody.Builder().add("token", token).add("token_type_hint", art).apply { clientId?.let { add("client_id", it) } }.build()
                http.newCall(Request.Builder().url(WIDERRUF).post(koerper).build()).execute().close()
            }
        }
        loeschen(c)
        SunoMcp.vergessen(c)
        Logbuch.aktion("Suno", "Konto getrennt")
    }

    private fun loeschen(c: Context) {
        speicher(c).edit().remove("access").remove("refresh").remove("ablauf").remove("scope").remove("seit").commit()
        stand.value++
    }

    private val zufallsQuelle = SecureRandom()
    private fun zufall(bytes: Int): String = ByteArray(bytes).also { zufallsQuelle.nextBytes(it) }.let(::b64)
    private fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
