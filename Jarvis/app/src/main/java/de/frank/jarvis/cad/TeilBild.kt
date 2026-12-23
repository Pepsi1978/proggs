package de.frank.jarvis.cad

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Bild eines Teils ohne Fotos (Franks Wunsch vom 23.12.2026): sein 3D-Modell, schräg von der Seite gesehen, auf der am meisten zu
 * erkennen ist. Quelle ist das Modell vom CAD Skill, sonst die heruntergeladene Datei (STL, 3MF, OBJ, auch im ZIP). Gerechnet wird
 * einmal je Datei, danach liegt das PNG im Zwischenspeicher; Windows und Mac bekommen dasselbe Bild (drucker_bild_lesen).
 */
object TeilBild {
    private const val KANTE = 384
    private val LESBAR = listOf("3mf", "stl", "obj")

    private fun quelle(c: Context, e: Entwurf): File? = CadSpeicher.modellDatei(c, e)
        ?: e.dateien.map { CadSpeicher.datei(c, e.id, it) }.filter { it.isFile && it.extension.lowercase() in LESBAR + "zip" }
            .minByOrNull { (LESBAR + "zip").indexOf(it.extension.lowercase()) }

    private fun ziel(c: Context, e: Entwurf, q: File) = File(File(c.cacheDir, "teilbild").apply { mkdirs() }, "${e.id}_${Integer.toHexString((q.name + q.length()).hashCode())}.png")

    /** Ändert sich, sobald das Teil ein anderes Bild bekommt (für den Zwischenspeicher am Rechner); leer = kein Bild möglich. */
    fun kennung(c: Context, e: Entwurf): String = e.fotos.firstOrNull() ?: quelle(c, e)?.let { ziel(c, e, it).nameWithoutExtension }.orEmpty()

    /** Das fertige Bild; null, wenn es keine lesbare 3D-Datei gibt. Nur im Hintergrund aufrufen (große Modelle brauchen einige Sekunden). */
    @Synchronized
    fun datei(c: Context, e: Entwurf): File? {
        val q = quelle(c, e) ?: return null
        val z = ziel(c, e, q)
        if (z.isFile) return z
        return runCatching {
            val netz = lesen(c, q)
            val pixel = zeichnen(netz, besteAnsicht(netz), KANTE * 2)
            val gross = Bitmap.createBitmap(pixel, KANTE * 2, KANTE * 2, Bitmap.Config.ARGB_8888)
            val klein = Bitmap.createScaledBitmap(gross, KANTE, KANTE, true)
            z.parentFile?.listFiles()?.filter { it.name.startsWith(e.id + "_") }?.forEach { it.delete() }
            val tmp = File(z.path + ".tmp")
            tmp.outputStream().use { klein.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(z)
            z
        }.onFailure { de.frank.jarvis.observability.Logbuch.system("Drucker-Skill", "Kein Vorschaubild aus ${q.name}: ${it.message ?: it.javaClass.simpleName}") }.getOrNull()
    }

    private fun lesen(c: Context, q: File): Netz = if (q.extension.equals("zip", true)) ZipFile(q).use { zip ->
        val eintrag = zip.entries().asSequence().filter { !it.isDirectory && it.name.substringAfterLast('.').lowercase() in LESBAR && "__MACOSX" !in it.name }
            .minByOrNull { LESBAR.indexOf(it.name.substringAfterLast('.').lowercase()) } ?: throw IllegalArgumentException("Im ZIP liegt keine lesbare 3D-Datei.")
        require(eintrag.size <= 300_000_000) { "Die 3D-Datei im ZIP ist zu groß." }
        val tmp = File(c.cacheDir, "teilbild_zip." + eintrag.name.substringAfterLast('.').lowercase())
        try { zip.getInputStream(eintrag).use { ein -> tmp.outputStream().use { ein.copyTo(it) } }; NetzLeser.lesen(tmp) } finally { tmp.delete() }
    } else NetzLeser.lesen(q)

    /** Sucht unter acht schrägen Blicken den mit der größten sichtbaren Fläche und den meisten Kanten (die Vorderseite einer Figur schlägt so ihren glatten Rücken). */
    private fun besteAnsicht(n: Netz): DoubleArray {
        val g = 72
        return listOf(25.0 to 1.0, 50.0 to 0.92).flatMap { (nick, gewicht) -> listOf(-35.0, 35.0, 145.0, -145.0).map { Raum3D.drehung(it, nick) to gewicht } }
            .maxByOrNull { (r, gewicht) ->
                val nr = tiefenbild(n, r, g, fest = true)
                var flaeche = 0; var kanten = 0
                for (i in nr.indices) if (nr[i] >= 0) {
                    flaeche++
                    val rechts = if (i % g < g - 1) nr[i + 1] else -1
                    val unten = if (i + g < nr.size) nr[i + g] else -1
                    if (rechts >= 0 && knick(n, nr[i], rechts) || unten >= 0 && knick(n, nr[i], unten)) kanten++
                }
                (flaeche + kanten * 0.8) * gewicht
            }!!.first
    }

    private fun knick(n: Netz, a: Int, b: Int) = a != b && n.nor[a * 9] * n.nor[b * 9] + n.nor[a * 9 + 1] * n.nor[b * 9 + 1] + n.nor[a * 9 + 2] * n.nor[b * 9 + 2] < 0.85f

    /**
     * Welches Dreieck je Bildpunkt vorn liegt (-1 = keins), ohne Fluchtung. [fest]: Maßstab nach der Raumdiagonale, damit Blicke
     * vergleichbar sind; sonst füllt das Teil das Bild.
     */
    private fun tiefenbild(n: Netz, r: DoubleArray, g: Int, fest: Boolean): IntArray {
        val p = n.pos
        val m = p.size / 3
        val x = FloatArray(m); val y = FloatArray(m); val z = FloatArray(m)
        var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (i in 0 until m) {
            val a = p[i * 3].toDouble(); val b = p[i * 3 + 1].toDouble(); val c = p[i * 3 + 2].toDouble()
            x[i] = (r[0] * a + r[1] * b + r[2] * c).toFloat(); y[i] = (r[3] * a + r[4] * b + r[5] * c).toFloat(); z[i] = (r[6] * a + r[7] * b + r[8] * c).toFloat()
            x0 = min(x0, x[i]); x1 = max(x1, x[i]); y0 = min(y0, y[i]); y1 = max(y1, y[i])
        }
        val k = n.grenzen()
        val diagonale = sqrt((k[3] - k[0]) * (k[3] - k[0]) + (k[4] - k[1]) * (k[4] - k[1]) + (k[5] - k[2]) * (k[5] - k[2]))
        val s = g * 0.9f / max(if (fest) diagonale else max(x1 - x0, y1 - y0), 1e-6f)
        val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2
        for (i in 0 until m) { x[i] = (x[i] - mx) * s + g / 2f; y[i] = g / 2f - (y[i] - my) * s }
        val tiefe = FloatArray(g * g) { -Float.MAX_VALUE }
        val nr = IntArray(g * g) { -1 }
        for (t in 0 until m / 3) {
            val a = t * 3; val b = a + 1; val c = a + 2
            val f = (x[b] - x[a]) * (y[c] - y[a]) - (x[c] - x[a]) * (y[b] - y[a])
            if (abs(f) < 1e-9f) continue
            val u0 = max(0, min(x[a], min(x[b], x[c])).toInt()); val u1 = min(g - 1, max(x[a], max(x[b], x[c])).toInt())
            val v0 = max(0, min(y[a], min(y[b], y[c])).toInt()); val v1 = min(g - 1, max(y[a], max(y[b], y[c])).toInt())
            for (v in v0..v1) for (u in u0..u1) {
                val qx = u + 0.5f; val qy = v + 0.5f
                val wb = ((qx - x[a]) * (y[c] - y[a]) - (x[c] - x[a]) * (qy - y[a])) / f
                val wc = ((x[b] - x[a]) * (qy - y[a]) - (qx - x[a]) * (y[b] - y[a])) / f
                if (wb < 0 || wc < 0 || wb + wc > 1) continue
                val h = z[a] + wb * (z[b] - z[a]) + wc * (z[c] - z[a])
                val i = v * g + u
                if (h > tiefe[i]) { tiefe[i] = h; nr[i] = t }
            }
        }
        return nr
    }

    /** ARGB-Bild mit durchsichtigem Grund, beleuchtet wie die 3D-Ansicht. */
    private fun zeichnen(n: Netz, r: DoubleArray, g: Int): IntArray {
        val nr = tiefenbild(n, r, g, fest = false)
        return IntArray(g * g) { i ->
            val t = nr[i]
            if (t < 0) return@IntArray 0
            val a = n.nor[t * 9]; val b = n.nor[t * 9 + 1]; val c = n.nor[t * 9 + 2]
            var x = r[0] * a + r[1] * b + r[2] * c; var y = r[3] * a + r[4] * b + r[5] * c; var z = r[6] * a + r[7] * b + r[8] * c
            // Manche Downloads haben verdrehte Flächen: Was man sieht, zeigt immer zum Betrachter.
            if (z < 0) { x = -x; y = -y; z = -z }
            val licht = (0.30 + 0.62 * max(0.0, 0.35 * x + 0.55 * y + 0.75 * z) + 0.10 * z).coerceIn(0.0, 1.0)
            fun farbe(v: Int) = (v * licht).roundToInt().coerceIn(0, 255)
            (0xFF shl 24) or (farbe(255) shl 16) or (farbe(158) shl 8) or farbe(74)
        }
    }
}
