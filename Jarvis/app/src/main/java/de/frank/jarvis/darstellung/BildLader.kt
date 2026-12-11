package de.frank.jarvis.darstellung

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Lädt Bilder des dynamischen Antwortdesigns: nur https, nur image/…, höchstens 8 MB, verkleinert auf Anzeigegröße.
 * Fehlschläge merkt er sich für die Sitzung (das Element verschwindet dann einfach), Erfolge in einem kleinen Speicher.
 */
object BildLader {
    private const val MAX_BYTES = 8L * 1024 * 1024
    private const val ZIEL_PX = 1280

    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(false).build()
    }
    private val speicher = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val fehlgeschlagen = java.util.Collections.synchronizedSet(HashSet<String>())

    fun ausSpeicher(url: String): ImageBitmap? = speicher.get(url)
    fun scheitert(url: String): Boolean = url in fehlgeschlagen

    suspend fun laden(url: String): ImageBitmap? {
        speicher.get(url)?.let { return it }
        if (url in fehlgeschlagen) return null
        val bild = withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(Request.Builder().url(url).header("Accept", "image/*").build()).execute().use { r ->
                    val body = r.body
                    val typ = body?.contentType()
                    if (!r.isSuccessful || body == null || typ?.type != "image" || !r.request.url.isHttps) return@use null
                    if (body.contentLength() > MAX_BYTES) return@use null
                    val bytes = body.source().let { s -> s.request(MAX_BYTES + 1); if (s.buffer.size > MAX_BYTES) null else s.readByteArray() } ?: return@use null
                    val masse = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, masse)
                    if (masse.outWidth <= 0 || masse.outHeight <= 0) return@use null
                    var stufe = 1
                    while (maxOf(masse.outWidth, masse.outHeight) / (stufe * 2) >= ZIEL_PX) stufe *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = stufe })?.asImageBitmap()
                }
            }.getOrNull()
        }
        if (bild == null) fehlgeschlagen += url else speicher.put(url, bild)
        return bild
    }
}
