package de.frank.jarvis.cad

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory
import kotlin.math.sqrt

/**
 * Liest die 3D-Druckdateien, die der CAD Skill im CLI zurückschickt (dieselben Formate, die PrusaSlicer öffnet): 3MF und STL
 * (binär oder Text). Ergebnis ist ein [Netz] in mm für die 3D-Ansicht; Slicer-Einstellungen in der Datei bleiben unbeachtet.
 */
object NetzLeser {
    /**
     * So viele Dreiecke zeigt das Handy höchstens: Je Dreieck liegen 72 Byte im Netz und noch einmal gut 100 Byte in den Puffern
     * der 3D-Ansicht. Feinere Modelle (Figuren, organische Formen) werden nur für die Anzeige ausgedünnt; die Datei bleibt, wie sie ist.
     */
    const val MAX_DREIECKE = 250_000

    /** Größer liest das Handy nicht mehr ein (Arbeitsspeicher). */
    const val MAX_LESEN = 1_000_000

    /** Das Netz für die Anzeige (bei Bedarf ausgedünnt) und die Zahl der Dreiecke in der Datei. */
    fun lesenMitAnzahl(datei: File): Pair<Netz, Int> {
        require(datei.isFile && datei.length() > 0) { "Die Modelldatei fehlt." }
        val s = when (datei.extension.lowercase()) {
            "3mf" -> dreiMf(datei)
            "stl" -> stl(datei.length()) { datei.inputStream() }
            "obj" -> obj(datei)
            else -> throw IllegalArgumentException("Nur 3MF und STL lassen sich anzeigen, nicht „.${datei.extension}“.")
        }
        return s.netz() to s.n / 9
    }

    fun lesen(datei: File): Netz = lesenMitAnzahl(datei).first

    /** Wächst mit; Dreiecke ohne Fläche fallen weg. Die Normale gilt je Fläche (flach schattiert). */
    private class Sammler {
        var pos = FloatArray(9 * 4096)
        var n = 0
        fun tri(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float) {
            require(n / 9 < MAX_LESEN) { "Das Modell hat mehr als $MAX_LESEN Dreiecke; so fein kann das Handy es nicht einlesen." }
            if (n + 9 > pos.size) pos = pos.copyOf(minOf(pos.size.toLong() * 2, MAX_LESEN * 9L).toInt())
            pos[n++] = ax; pos[n++] = ay; pos[n++] = az; pos[n++] = bx; pos[n++] = by; pos[n++] = bz; pos[n++] = cx; pos[n++] = cy; pos[n++] = cz
        }
        fun netz(): Netz {
            require(n > 0) { "Die Datei enthält kein Dreiecksnetz." }
            for (i in 0 until n) require(pos[i].isFinite()) { "Die Datei enthält ungültige Koordinaten." }
            val p = ausduennen(pos, n, MAX_DREIECKE)
            pos = FloatArray(0)
            val m = p.size
            val nor = FloatArray(m)
            var i = 0
            while (i < m) {
                val ux = p[i + 3] - p[i]; val uy = p[i + 4] - p[i + 1]; val uz = p[i + 5] - p[i + 2]
                val vx = p[i + 6] - p[i]; val vy = p[i + 7] - p[i + 1]; val vz = p[i + 8] - p[i + 2]
                var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
                val l = sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0f } ?: 1f
                nx /= l; ny /= l; nz /= l
                for (k in 0..2) { nor[i + 3 * k] = nx; nor[i + 3 * k + 1] = ny; nor[i + 3 * k + 2] = nz }
                i += 9
            }
            return Netz(p, nor)
        }
    }

    /** Offene Tafel Zelle → laufende Nummer, ohne Objekte je Eintrag (Millionen Ecken); -1, wenn sie zu voll wird. */
    private class ZellenTafel(bits: Int) {
        private val maske = (1 shl bits) - 1
        private val schluessel = LongArray(1 shl bits)
        private val wert = IntArray(1 shl bits)
        val platz = maske / 10 * 6
        var anzahl = 0
        fun leeren() { java.util.Arrays.fill(schluessel, -1L); anzahl = 0 }
        fun nummer(k: Long): Int {
            var i = ((k * -7046029254386353131L) ushr 40).toInt() and maske
            while (true) {
                val s = schluessel[i]
                if (s == k) return wert[i]
                if (s == -1L) { if (anzahl >= platz) return -1; schluessel[i] = k; wert[i] = anzahl; return anzahl++ }
                i = (i + 1) and maske
            }
        }
    }

    /**
     * Dünnt ein Netz ([n] Zahlen in [pos]) für die Anzeige auf höchstens [ziel] Dreiecke aus: Ecken, die in dieselbe Zelle eines
     * Rasters fallen, werden zu ihrem Mittelpunkt zusammengelegt, zusammengefallene Dreiecke entfallen. Das Raster wird so lange
     * gröber, bis es passt. Form und Größe bleiben erhalten, nur feine Einzelheiten werden glatter.
     */
    internal fun ausduennen(pos: FloatArray, n: Int, ziel: Int): FloatArray {
        val tris = n / 9
        if (tris <= ziel) return if (pos.size == n) pos else pos.copyOf(n)
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var z0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE; var z1 = -Float.MAX_VALUE
        var i = 0
        while (i < n) {
            x0 = minOf(x0, pos[i]); x1 = maxOf(x1, pos[i]); y0 = minOf(y0, pos[i + 1]); y1 = maxOf(y1, pos[i + 1]); z0 = minOf(z0, pos[i + 2]); z1 = maxOf(z1, pos[i + 2])
            i += 3
        }
        val groesste = maxOf(x1 - x0, y1 - y0, z1 - z0).coerceAtLeast(1e-6f)
        val ecken = n / 3
        val zelle = IntArray(ecken)
        val tafel = ZellenTafel(20)
        // Zellen entlang der längsten Seite; ab hier schrittweise gröber.
        var r = sqrt(ziel / 2.0)
        repeat(16) {
            tafel.leeren()
            val f = (r / groesste).toFloat()
            var voll = false
            var v = 0
            while (v < ecken) {
                val k = (((pos[v * 3] - x0) * f).toLong() shl 42) or (((pos[v * 3 + 1] - y0) * f).toLong() shl 21) or ((pos[v * 3 + 2] - z0) * f).toLong()
                val nr = tafel.nummer(k)
                if (nr < 0) { voll = true; break }
                zelle[v] = nr
                v++
            }
            var bleibt = 0
            if (!voll) for (t in 0 until tris) { val a = zelle[t * 3]; val b = zelle[t * 3 + 1]; val c = zelle[t * 3 + 2]; if (a != b && b != c && a != c) bleibt++ }
            if (!voll && bleibt in 1..ziel) {
                val summe = FloatArray(tafel.anzahl * 3)
                val zahl = IntArray(tafel.anzahl)
                for (e in 0 until ecken) { val z = zelle[e]; summe[z * 3] += pos[e * 3]; summe[z * 3 + 1] += pos[e * 3 + 1]; summe[z * 3 + 2] += pos[e * 3 + 2]; zahl[z]++ }
                val aus = FloatArray(bleibt * 9)
                var o = 0
                for (t in 0 until tris) {
                    val a = zelle[t * 3]; val b = zelle[t * 3 + 1]; val c = zelle[t * 3 + 2]
                    if (a == b || b == c || a == c) continue
                    for (z in intArrayOf(a, b, c)) { aus[o++] = summe[z * 3] / zahl[z]; aus[o++] = summe[z * 3 + 1] / zahl[z]; aus[o++] = summe[z * 3 + 2] / zahl[z] }
                }
                return aus
            }
            r *= when {
                voll -> 0.6
                bleibt == 0 -> 2.0
                else -> (sqrt(ziel.toDouble() / bleibt) * 0.92).coerceAtMost(0.9)
            }
        }
        // Findet das Raster keine passende Feinheit (entartetes Netz): die ersten Dreiecke statt gar keiner Anzeige.
        return pos.copyOf(ziel * 9)
    }

    /** OBJ: Ecken („v x y z“) und Flächen („f 1 2 3 …“, auch 1/2/3 und von hinten gezählt); Vielecke werden als Fächer zerlegt. */
    private fun obj(datei: File): Sammler {
        val s = Sammler()
        var e = FloatArray(3 * 4096)
        var n = 0
        datei.bufferedReader().useLines { zeilen ->
            zeilen.forEach { zeile ->
                if (zeile.startsWith("v ")) {
                    val t = zeile.trim().split(Regex("\\s+"))
                    require(t.size >= 4 && n < MAX_LESEN * 9) { "Die OBJ-Datei ist beschädigt oder zu groß." }
                    if (n + 3 > e.size) e = e.copyOf(e.size * 2)
                    for (j in 1..3) e[n++] = t[j].toFloatOrNull() ?: throw IllegalArgumentException("Die OBJ-Datei ist beschädigt.")
                } else if (zeile.startsWith("f ")) {
                    val i = zeile.trim().split(Regex("\\s+")).drop(1).map { w ->
                        val k = w.substringBefore('/').toIntOrNull() ?: throw IllegalArgumentException("Die OBJ-Datei ist beschädigt.")
                        ((if (k < 0) n / 3 + k else k - 1) * 3).also { require(it in 0..n - 3) { "Die OBJ-Datei ist beschädigt." } }
                    }
                    for (k in 1 until i.size - 1) s.tri(e[i[0]], e[i[0] + 1], e[i[0] + 2], e[i[k]], e[i[k] + 1], e[i[k] + 2], e[i[k + 1]], e[i[k + 1] + 1], e[i[k + 1] + 2])
                }
            }
        }
        return s
    }

    /** STL aus einem Strom: binär (Kopf nennt die Zahl der Dreiecke, sie passt zur Länge) oder als Text. */
    private fun stl(laenge: Long, oeffnen: () -> java.io.InputStream): Sammler {
        val s = Sammler()
        val kopf = ByteArray(84)
        val gelesen = oeffnen().use { strom -> var g = 0; while (g < 84) { val r = strom.read(kopf, g, 84 - g); if (r < 0) break; g += r }; g }
        val anzahl = if (gelesen == 84) ByteBuffer.wrap(kopf, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() else 0L
        if (anzahl > 0 && 84 + 50 * anzahl == laenge) {
            java.io.DataInputStream(java.io.BufferedInputStream(oeffnen(), 1 shl 16)).use { strom ->
                strom.readFully(kopf)
                val satz = ByteArray(50)
                val b = ByteBuffer.wrap(satz).order(ByteOrder.LITTLE_ENDIAN)
                for (t in 0 until anzahl) {
                    strom.readFully(satz)
                    s.tri(b.getFloat(12), b.getFloat(16), b.getFloat(20), b.getFloat(24), b.getFloat(28), b.getFloat(32), b.getFloat(36), b.getFloat(40), b.getFloat(44))
                }
            }
        } else {
            // Text-STL: nur die Zeilen „vertex x y z“ zählen, je drei ergeben ein Dreieck.
            val ecke = FloatArray(9)
            var k = 0
            oeffnen().bufferedReader(Charsets.ISO_8859_1).useLines { zeilen ->
                zeilen.forEach { zeile ->
                    val t = zeile.trim()
                    if (!t.startsWith("vertex", ignoreCase = true)) return@forEach
                    val teile = t.split(Regex("\\s+"))
                    if (teile.size < 4) return@forEach
                    for (j in 0..2) ecke[k++] = teile[j + 1].toFloatOrNull() ?: throw IllegalArgumentException("Die STL-Datei ist beschädigt.")
                    if (k == 9) { s.tri(ecke[0], ecke[1], ecke[2], ecke[3], ecke[4], ecke[5], ecke[6], ecke[7], ecke[8]); k = 0 }
                }
            }
        }
        return s
    }

    fun stl(bytes: ByteArray): Netz = stl(bytes.size.toLong()) { java.io.ByteArrayInputStream(bytes) }.netz()

    private class Objekt(val faktor: Double) {
        var ecken = FloatArray(3 * 1024); var eckenN = 0
        var tris = IntArray(3 * 1024); var trisN = 0
        /** Bauteile aus anderen Objekten: Schlüssel (Datei und Kennung) und Lage (12 Zahlen) oder null. */
        val teile = ArrayList<Pair<String, DoubleArray?>>()
        fun ecke(x: Float, y: Float, z: Float) {
            require(eckenN / 3 < 3 * MAX_LESEN) { "Das Modell ist zu fein, das Handy kann es nicht einlesen." }
            if (eckenN + 3 > ecken.size) ecken = ecken.copyOf(ecken.size * 2)
            ecken[eckenN++] = x; ecken[eckenN++] = y; ecken[eckenN++] = z
        }
        fun tri(a: Int, b: Int, c: Int) {
            require(trisN / 3 < MAX_LESEN) { "Das Modell hat mehr als $MAX_LESEN Dreiecke; so fein kann das Handy es nicht einlesen." }
            if (trisN + 3 > tris.size) tris = tris.copyOf(tris.size * 2)
            tris[trisN++] = a; tris[trisN++] = b; tris[trisN++] = c
        }
    }

    /** Lage aus dem 3MF-Attribut „transform“: zwölf Zahlen, zeilenweise 4×3. */
    private fun lage(s: String?): DoubleArray? = s?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 12 }?.toDoubleArray()

    /** Pfad einer Modell-Datei im Paket, immer mit „/“ vorn und klein (3MF-Pfade unterscheiden die Schreibweise nicht). */
    private fun pfad(p: String) = "/" + p.trim().trimStart('/').lowercase()

    /**
     * 3MF: Die Bauliste („build“) der Hauptdatei bestimmt, welche Objekte wo liegen; ohne Bauliste alle Objekte. Mehrteilige Pakete
     * (Objekte in eigenen Modell-Dateien, Verweis über „p:path“) werden je Datei geführt: Gleiche Kennungen in verschiedenen Dateien
     * kommen sich nicht in die Quere, jede Datei rechnet mit ihrer eigenen Einheit.
     */
    private fun dreiMf(datei: File): Sammler {
        val objekte = LinkedHashMap<String, Objekt>()
        /** Bauliste je Datei: Schlüssel des Objekts, Lage und Einheit der Datei, die die Lage nennt. */
        val bau = LinkedHashMap<String, MutableList<Triple<String, DoubleArray?, Double>>>()
        ZipFile(datei).use { zip ->
            val modelle = zip.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".model", ignoreCase = true) }.toList()
            require(modelle.isNotEmpty()) { "Die 3MF-Datei enthält kein Modell." }
            val fabrik = SAXParserFactory.newInstance()
            runCatching { fabrik.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { fabrik.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            modelle.forEach { eintrag ->
                val hier = pfad(eintrag.name)
                var akt: Objekt? = null
                var faktor = 1.0
                zip.getInputStream(eintrag).use { strom ->
                    fabrik.newSAXParser().parse(strom, object : DefaultHandler() {
                        // Die Datei kommt von außen: fremde Bezüge nie auflösen, egal was der Parser des Geräts sonst täte.
                        override fun resolveEntity(publicId: String?, systemId: String?) = org.xml.sax.InputSource(java.io.StringReader(""))
                        override fun startElement(uri: String?, localName: String?, qName: String?, a: Attributes) {
                            fun ziel(): String? = a.getValue("objectid")?.let { id -> pfad(a.getValue("p:path") ?: a.getValue("path") ?: hier) + "#" + id }
                            when ((qName ?: localName).orEmpty().substringAfter(':')) {
                                "model" -> faktor = when (a.getValue("unit")?.lowercase()) {
                                    "micron" -> 0.001; "centimeter" -> 10.0; "inch" -> 25.4; "foot" -> 304.8; "meter" -> 1000.0; else -> 1.0
                                }
                                "object" -> akt = Objekt(faktor).also { o -> a.getValue("id")?.let { objekte["$hier#$it"] = o } }
                                "vertex" -> akt?.ecke(zahl(a, "x"), zahl(a, "y"), zahl(a, "z"))
                                "triangle" -> akt?.tri(index(a, "v1"), index(a, "v2"), index(a, "v3"))
                                "component" -> ziel()?.let { z -> akt?.teile?.add(z to lage(a.getValue("transform"))) }
                                "item" -> ziel()?.let { z -> bau.getOrPut(hier) { ArrayList() } += Triple(z, lage(a.getValue("transform")), faktor) }
                            }
                        }
                        override fun endElement(uri: String?, localName: String?, qName: String?) {
                            if ((qName ?: localName).orEmpty().substringAfter(':') == "object") akt = null
                        }
                    })
                }
            }
        }
        val s = Sammler()
        /** [kette]: Lagen von innen nach außen, je mit der Einheit der Datei, die sie nennt (für den Verschiebeanteil). */
        fun ausgeben(schluessel: String, kette: List<Pair<DoubleArray, Double>>, tiefe: Int) {
            val o = objekte[schluessel] ?: return
            require(tiefe < 8) { "Die 3MF-Datei ist zu tief verschachtelt." }
            fun punkt(i: Int, ziel: FloatArray, ab: Int) {
                require(i >= 0 && i * 3 + 2 < o.eckenN) { "Die 3MF-Datei ist beschädigt (Dreieck ohne Ecke)." }
                var x = o.ecken[i * 3] * o.faktor; var y = o.ecken[i * 3 + 1] * o.faktor; var z = o.ecken[i * 3 + 2] * o.faktor
                for ((m, f) in kette) {
                    val nx = x * m[0] + y * m[3] + z * m[6] + m[9] * f
                    val ny = x * m[1] + y * m[4] + z * m[7] + m[10] * f
                    val nz = x * m[2] + y * m[5] + z * m[8] + m[11] * f
                    x = nx; y = ny; z = nz
                }
                ziel[ab] = x.toFloat(); ziel[ab + 1] = y.toFloat(); ziel[ab + 2] = z.toFloat()
            }
            val t = FloatArray(9)
            var i = 0
            while (i < o.trisN) {
                punkt(o.tris[i], t, 0); punkt(o.tris[i + 1], t, 3); punkt(o.tris[i + 2], t, 6)
                s.tri(t[0], t[1], t[2], t[3], t[4], t[5], t[6], t[7], t[8])
                i += 3
            }
            // Die Lage eines Bauteils steht in der Datei dieses Objekts.
            o.teile.forEach { (kind, m) -> ausgeben(kind, (if (m != null) listOf(m to o.faktor) else emptyList()) + kette, tiefe + 1) }
        }
        // Die Bauliste der Hauptdatei gilt; fehlt sie dort, die erste vorhandene.
        val liste = bau["/3d/3dmodel.model"] ?: bau.values.firstOrNull()
        if (!liste.isNullOrEmpty()) liste.forEach { (z, m, f) -> ausgeben(z, if (m != null) listOf(m to f) else emptyList(), 0) }
        else {
            // Ohne Bauliste: alle Objekte, die nicht nur Bauteil eines anderen sind.
            val kinder = objekte.values.flatMap { o -> o.teile.map { it.first } }.toSet()
            objekte.keys.filter { it !in kinder }.forEach { ausgeben(it, emptyList(), 0) }
        }
        return s
    }

    private fun zahl(a: Attributes, name: String): Float = a.getValue(name)?.toFloatOrNull() ?: throw IllegalArgumentException("Die 3MF-Datei ist beschädigt (Ecke ohne $name).")
    private fun index(a: Attributes, name: String): Int = a.getValue(name)?.toIntOrNull() ?: throw IllegalArgumentException("Die 3MF-Datei ist beschädigt (Dreieck ohne $name).")
}
