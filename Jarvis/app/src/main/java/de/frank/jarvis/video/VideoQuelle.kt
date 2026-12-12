package de.frank.jarvis.video

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.roundToInt

/** Was ein Video ist, ohne es zu laden: Dauer, Bildgröße (aufrecht), Bildrate, Tonspur. */
data class VideoInfo(val dauerMs: Long, val breite: Int, val hoehe: Int, val fps: Double?, val hatTon: Boolean, val mime: String)

/** Ein Einzelbild mit seiner Zeit in Sekunden ab Videobeginn (die tatsächlich dekodierte Stelle). */
class VideoBild(val sekunde: Double, val dataUrl: String, val bytes: Int)

/** Ein Tonabschnitt als WAV (mono, 16 kHz) ab [start] Sekunden. */
class VideoTon(val start: Double, val ende: Double, val dataUrl: String, val bytes: Int)

open class VideoFehler(meldung: String) : Exception(meldung)

/** Astra war schon für den ersten Schritt nicht erreichbar oder nicht bestätigt: Am Video wurde noch nichts gelesen. */
class AstraNichtVerfuegbar(meldung: String) : VideoFehler(meldung)

/**
 * Liest ein Video direkt aus seiner Quelle (content://-Adresse), abschnittsweise: Einzelbilder über MediaMetadataRetriever,
 * Ton über MediaExtractor und MediaCodec. Die Datei wird nie ganz geladen oder kopiert; im Speicher liegt nur der angefragte Abschnitt.
 */
object VideoQuelle {
    const val TON_RATE = 16_000
    private const val BILD_KANTE_MAX = 1024
    private const val JPEG_QUALITAET = 70

    fun info(context: Context, uri: Uri): VideoInfo {
        val r = MediaMetadataRetriever()
        try {
            try { r.setDataSource(context, uri) } catch (e: Exception) { throw VideoFehler("Das Video lässt sich nicht öffnen (Datei nicht mehr erreichbar oder Format unbekannt).") }
            if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") throw VideoFehler("Die Datei enthält keine Videospur.")
            val dauer = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
                ?: throw VideoFehler("Die Länge des Videos lässt sich nicht lesen.")
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val drehung = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val ton = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val mime = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
            val bilder = if (Build.VERSION.SDK_INT >= 28) r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() else null
            val fps = bilder?.takeIf { it > 0 }?.let { it * 1000.0 / dauer } ?: extractorFps(context, uri)
            // Probebild: Kann das Gerät die Videospur nicht dekodieren (etwa ProRes), merkt Frank das gleich beim Anhängen.
            r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.recycle()
                ?: throw VideoFehler("Dieses Videoformat kann das Handy nicht dekodieren.")
            val aufrecht = drehung == 90 || drehung == 270
            return VideoInfo(dauer, if (aufrecht) h else w, if (aufrecht) w else h, fps, ton, mime)
        } finally {
            runCatching { r.release() }
        }
    }

    private fun extractorFps(context: Context, uri: Uri): Double? = runCatching {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            (0 until ex.trackCount).map { ex.getTrackFormat(it) }.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.takeIf { it.containsKey(MediaFormat.KEY_FRAME_RATE) }?.getInteger(MediaFormat.KEY_FRAME_RATE)?.toDouble()
        } finally { ex.release() }
    }.getOrNull()

    /** Ein kleines Vorschaubild für die Anhangkachel (null, wenn es nicht geht). */
    fun vorschau(context: Context, uri: Uri, kante: Int): Bitmap? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val b = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@runCatching null
            skaliert(b, kante)
        } finally { runCatching { r.release() } }
    }.getOrNull()

    /**
     * Einzelbilder von [start] bis ausschließlich [ende] (Sekunden) mit [proSekunde] Bildern je Sekunde, längste Kante [kante].
     * Jedes Bild ist die genaue Stelle (OPTION_CLOSEST), nicht das nächste Schlüsselbild. [fortschritt] bekommt (fertig, gesamt).
     */
    suspend fun bilder(context: Context, uri: Uri, start: Double, ende: Double, proSekunde: Double, kante: Int, fortschritt: (Int, Int) -> Unit = { _, _ -> }): List<VideoBild> {
        val zeiten = generateSequence(0) { it + 1 }.map { start + it / proSekunde }.takeWhile { it < ende - 1e-6 }.toList()
        if (zeiten.isEmpty()) return emptyList()
        val r = MediaMetadataRetriever()
        try {
            try { r.setDataSource(context, uri) } catch (e: Exception) { throw VideoFehler("Das Video ist nicht mehr erreichbar (gelöscht, verschoben oder Zugriff abgelaufen). Bitte erneut anhängen.") }
            val k = kante.coerceIn(160, BILD_KANTE_MAX)
            val aus = ArrayList<VideoBild>(zeiten.size)
            zeiten.forEachIndexed { i, t ->
                currentCoroutineContext().ensureActive()
                val us = (t * 1_000_000).toLong()
                val bild = if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, k, k)
                    else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)?.let { skaliert(it, k) }
                if (bild != null) {
                    val klein = skaliert(bild, k)
                    val puffer = ByteArrayOutputStream()
                    klein.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITAET, puffer)
                    if (klein !== bild) klein.recycle()
                    bild.recycle()
                    val roh = puffer.toByteArray()
                    aus += VideoBild(t, "data:image/jpeg;base64," + Base64.encodeToString(roh, Base64.NO_WRAP), roh.size)
                }
                fortschritt(i + 1, zeiten.size)
            }
            return aus
        } finally {
            runCatching { r.release() }
        }
    }

    private fun skaliert(b: Bitmap, kante: Int): Bitmap {
        val f = kante.toFloat() / max(b.width, b.height)
        if (f >= 1f) return b
        return Bitmap.createScaledBitmap(b, max(1, (b.width * f).roundToInt()), max(1, (b.height * f).roundToInt()), true)
    }

    /**
     * Der Ton von [start] bis [ende] (Sekunden) als WAV, mono, 16 kHz, 16 Bit. Dekodiert nur diesen Abschnitt (ab dem
     * Schlüsselbild kurz davor); Lücken bleiben still. null, wenn das Video keine Tonspur hat.
     */
    suspend fun ton(context: Context, uri: Uri, start: Double, ende: Double): VideoTon? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            try { ex.setDataSource(context, uri, null) } catch (e: Exception) { throw VideoFehler("Das Video ist nicht mehr erreichbar. Bitte erneut anhängen.") }
            val spur = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            val format = ex.getTrackFormat(spur)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            ex.selectTrack(spur)
            val startUs = (start * 1_000_000).toLong()
            val endeUs = (ende * 1_000_000).toLong()
            ex.seekTo(max(0L, startUs - 200_000), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            try {
                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(format, null, null, 0)
                codec.start()
            } catch (e: Exception) { throw VideoFehler("Die Tonspur ($mime) kann das Handy nicht dekodieren.") }
            val codec = codec!!
            val anzahl = ((ende - start) * TON_RATE).toInt().coerceAtLeast(1)
            val summe = FloatArray(anzahl)
            val zaehl = ShortArray(anzahl)
            var rate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44_100
            var kanaele = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
            var gleitkomma = false
            val info = MediaCodec.BufferInfo()
            var eingabeZu = false
            var fertig = false
            var leerlauf = 0
            while (!fertig) {
                currentCoroutineContext().ensureActive()
                if (!eingabeZu) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0 || ex.sampleTime > endeUs + 200_000) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eingabeZu = true
                        } else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> codec.outputFormat.let { f ->
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); kanaele = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        gleitkomma = Build.VERSION.SDK_INT >= 24 && f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    o >= 0 -> {
                        leerlauf = 0
                        val puf = codec.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }.slice().order(ByteOrder.LITTLE_ENDIAN)
                        einsortieren(puf, gleitkomma, kanaele, rate, info.presentationTimeUs - startUs, summe, zaehl)
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || info.presentationTimeUs > endeUs + 100_000) fertig = true
                    }
                    else -> if (eingabeZu && ++leerlauf > 300) fertig = true
                }
            }
            // Leere Stellen (Quelle unter 16 kHz oder Lücke) mit dem vorigen Wert füllen, damit kein Knacken entsteht.
            val pcm = ShortArray(anzahl)
            var letzter = 0f
            for (k in 0 until anzahl) {
                if (zaehl[k] > 0) letzter = summe[k] / zaehl[k]
                pcm[k] = (letzter.coerceIn(-1f, 1f) * 32767).roundToInt().toShort()
            }
            val wav = wav(pcm)
            return VideoTon(start, ende, "data:audio/wav;base64," + Base64.encodeToString(wav, Base64.NO_WRAP), wav.size)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { ex.release() }
        }
    }

    /** Ordnet jeden dekodierten Abtastwert (gemischt zu mono) seiner 16-kHz-Stelle zu; was außerhalb des Abschnitts liegt, fällt weg. */
    private fun einsortieren(puf: ByteBuffer, gleitkomma: Boolean, kanaele: Int, rate: Int, versatzUs: Long, summe: FloatArray, zaehl: ShortArray) {
        val bytesJe = if (gleitkomma) 4 else 2
        val rahmen = puf.remaining() / (bytesJe * max(1, kanaele))
        for (j in 0 until rahmen) {
            var wert = 0f
            for (c in 0 until kanaele) wert += if (gleitkomma) puf.getFloat() else puf.getShort() / 32768f
            wert /= kanaele
            val us = versatzUs + j * 1_000_000L / rate
            if (us < 0) continue
            val k = (us * TON_RATE / 1_000_000L).toInt()
            if (k >= summe.size) break
            summe[k] += wert
            if (zaehl[k] < Short.MAX_VALUE) zaehl[k] = (zaehl[k] + 1).toShort()
        }
    }

    private fun wav(pcm: ShortArray): ByteArray {
        val daten = pcm.size * 2
        val b = ByteBuffer.allocate(44 + daten).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + daten).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(TON_RATE).putInt(TON_RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(daten)
        pcm.forEach { b.putShort(it) }
        return b.array()
    }

    /** Sekunden als „m:ss“ bzw. „h:mm:ss“, mit Zehnteln, wenn [genau]. */
    fun zeit(s: Double, genau: Boolean = false): String {
        val ganz = s.coerceAtLeast(0.0)
        val sek = ganz.toLong()
        val h = sek / 3600; val m = (sek % 3600) / 60; val rest = sek % 60
        val zehntel = if (genau) "," + ((ganz - sek) * 10).toInt().coerceIn(0, 9) else ""
        return if (h > 0) "%d:%02d:%02d%s".format(h, m, rest, zehntel) else "%d:%02d%s".format(m, rest, zehntel)
    }

}
