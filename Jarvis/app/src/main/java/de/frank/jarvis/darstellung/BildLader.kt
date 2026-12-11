package de.frank.jarvis.darstellung

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Lädt Bilder des dynamischen Antwortdesigns: nur https, nur image/…, höchstens 8 MB, verkleinert auf Anzeigegröße.
 * Ein Download läuft je Adresse nur einmal und zu Ende, auch wenn das Bild schon wieder aus dem Bild gescrollt ist; das
 * Ergebnis bleibt im Speicher. Dauerhafte Fehler (4xx, kein Bild) merkt er sich, Netzfehler nur zwei Minuten.
 */
object BildLader {
    private const val MAX_BYTES = 8L * 1024 * 1024
    /** Längste Seite nach dem Verkleinern höchstens etwa doppelt so viel; Karten sind höchstens rund 340 dp breit. */
    private const val ZIEL_PX = 720
    private const val NETZFEHLER_MS = 120_000L

    sealed interface Stand {
        data object Laedt : Stand
        class Fertig(val bild: ImageBitmap) : Stand
        data object Fehler : Stand
    }

    private val client by lazy {
        // Weiterleitungen nur selbst geprüft (siehe holen) und nur zu öffentlichen Adressen: Auch ein Name, der auf eine Adresse im
        // Heim-, VPN- oder Mobilfunknetz zeigt, wird nicht angefragt.
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false)
            .dns(NurOeffentlich)
            .build()
    }
    private val raum = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val laufend = ConcurrentHashMap<String, Deferred<Ergebnis>>()
    private val speicher = object : LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    /** Adresse → bis wann sie als gescheitert gilt (Long.MAX_VALUE = dauerhaft). */
    private val gescheitert = ConcurrentHashMap<String, Long>()

    private class Ergebnis(val bild: ImageBitmap?, val dauerhaft: Boolean)

    /** Sofort bekannter Stand, ohne zu laden (für den ersten Frame). */
    fun stand(url: String): Stand = speicher.get(url)?.let { Stand.Fertig(it) }
        ?: if ((gescheitert[url] ?: 0L) > System.currentTimeMillis()) Stand.Fehler else Stand.Laedt

    suspend fun laden(url: String): Stand {
        stand(url).let { if (it != Stand.Laedt) return it }
        // Erst eintragen, dann starten: Ein sofort fertiger Download räumt so nie mitten in computeIfAbsent auf.
        val auftrag = laufend.computeIfAbsent(url) { raum.async(start = kotlinx.coroutines.CoroutineStart.LAZY) { holen(url) } }
        auftrag.start()
        val e = try { auftrag.await() } finally { if (auftrag.isCompleted) laufend.remove(url, auftrag) }
        val bild = e.bild
        if (bild != null) { speicher.put(url, bild); gescheitert.remove(url); return Stand.Fertig(bild) }
        gescheitert[url] = if (e.dauerhaft) Long.MAX_VALUE else System.currentTimeMillis() + NETZFEHLER_MS
        return Stand.Fehler
    }

    /** Folgt höchstens drei Weiterleitungen, jede nur zu https auf einem öffentlichen Host. */
    private fun holen(url: String): Ergebnis {
        var ziel = url
        repeat(4) {
            val r = holenEinmal(ziel)
            if (r is Ergebnis) return r
            val weiter = r as? String ?: return Ergebnis(null, dauerhaft = true)
            val u = weiter.toHttpUrlOrNull()
            if (u == null || !u.isHttps || !A2uiLayout.oeffentlich(u.host)) return Ergebnis(null, dauerhaft = true)
            ziel = u.toString()
        }
        return Ergebnis(null, dauerhaft = true)
    }

    /** Ein Abruf: das Ergebnis oder (als String) die Adresse einer Weiterleitung. */
    private fun holenEinmal(url: String): Any = try {
        client.newCall(Request.Builder().url(url).header("Accept", "image/*").build()).execute().use { r ->
            if (r.isRedirect) return@use r.header("Location")?.let { r.request.url.resolve(it)?.toString() } ?: Ergebnis(null, dauerhaft = true)
            val body = r.body
            when {
                r.code >= 500 -> Ergebnis(null, dauerhaft = false)
                !r.isSuccessful || body == null || body.contentType()?.type != "image" || !r.request.url.isHttps -> Ergebnis(null, dauerhaft = true)
                body.contentLength() > MAX_BYTES -> Ergebnis(null, dauerhaft = true)
                else -> {
                    val quelle = body.source()
                    quelle.request(MAX_BYTES + 1)
                    if (quelle.buffer.size > MAX_BYTES) Ergebnis(null, dauerhaft = true) else Ergebnis(dekodieren(quelle.readByteArray()), dauerhaft = true)
                }
            }
        }
    } catch (e: java.io.IOException) {
        Ergebnis(null, dauerhaft = false)
    } catch (e: Exception) {
        Ergebnis(null, dauerhaft = true)
    } catch (e: OutOfMemoryError) {
        Ergebnis(null, dauerhaft = true)
    }

    private object NurOeffentlich : okhttp3.Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> =
            okhttp3.Dns.SYSTEM.lookup(hostname).filter { oeffentlicheAdresse(it) }.ifEmpty { throw java.net.UnknownHostException("$hostname ist nicht öffentlich") }
    }

    /** Keine Adressen aus Loopback, privaten, link-lokalen, CGNAT- (100.64/10) oder ULA-Netzen (fc00::/7). */
    private fun oeffentlicheAdresse(a: java.net.InetAddress): Boolean {
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress || a.isMulticastAddress) return false
        val b = a.address
        if (b.size == 4 && (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64) return false
        if (b.size == 16 && (b[0].toInt() and 0xFE) == 0xFC) return false
        return true
    }

    private fun dekodieren(bytes: ByteArray): ImageBitmap? {
        val masse = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, masse)
        if (masse.outWidth <= 0 || masse.outHeight <= 0) return null
        var stufe = 1
        while (maxOf(masse.outWidth, masse.outHeight) / (stufe * 2) >= ZIEL_PX) stufe *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = stufe })?.asImageBitmap()
    }
}
