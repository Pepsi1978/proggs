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
     * Mehr Dreiecke zeigt das Handy nicht: Je Dreieck liegen 72 Byte im Netz und noch einmal gut 100 Byte in den Puffern der
     * 3D-Ansicht. Die Datei selbst bleibt unverändert erhalten.
     */
    const val MAX_DREIECKE = 250_000

    fun lesen(datei: File): Netz {
        require(datei.isFile && datei.length() > 0) { "Die Modelldatei fehlt." }
        return when (datei.extension.lowercase()) {
            "3mf" -> dreiMf(datei)
            "stl" -> stl(datei.readBytes())
            else -> throw IllegalArgumentException("Nur 3MF und STL lassen sich anzeigen, nicht „.${datei.extension}“.")
        }
    }

    /** Wächst mit; Dreiecke ohne Fläche fallen weg. Die Normale gilt je Fläche (flach schattiert). */
    private class Sammler {
        var pos = FloatArray(9 * 4096)
        var n = 0
        fun tri(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float) {
            require(n / 9 < MAX_DREIECKE) { "Das Modell hat mehr als $MAX_DREIECKE Dreiecke; so fein kann das Handy es nicht anzeigen." }
            if (n + 9 > pos.size) pos = pos.copyOf(pos.size * 2)
            pos[n++] = ax; pos[n++] = ay; pos[n++] = az; pos[n++] = bx; pos[n++] = by; pos[n++] = bz; pos[n++] = cx; pos[n++] = cy; pos[n++] = cz
        }
        fun netz(): Netz {
            require(n > 0) { "Die Datei enthält kein Dreiecksnetz." }
            val p = pos.copyOf(n)
            require(p.all { it.isFinite() }) { "Die Datei enthält ungültige Koordinaten." }
            val nor = FloatArray(n)
            var i = 0
            while (i < n) {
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

    fun stl(bytes: ByteArray): Netz {
        val s = Sammler()
        val binaer = bytes.size >= 84 && ByteBuffer.wrap(bytes, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong().let { it > 0 && 84 + 50 * it == bytes.size.toLong() }
        if (binaer) {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val anzahl = b.getInt(80)
            b.position(84)
            repeat(anzahl) {
                b.position(b.position() + 12)
                s.tri(b.float, b.float, b.float, b.float, b.float, b.float, b.float, b.float, b.float)
                b.position(b.position() + 2)
            }
        } else {
            // Text-STL: nur die Zeilen „vertex x y z“ zählen, je drei ergeben ein Dreieck.
            val ecke = FloatArray(9)
            var k = 0
            String(bytes, Charsets.ISO_8859_1).lineSequence().forEach { zeile ->
                val t = zeile.trim()
                if (!t.startsWith("vertex", ignoreCase = true)) return@forEach
                val teile = t.split(Regex("\\s+"))
                if (teile.size < 4) return@forEach
                for (j in 0..2) ecke[k++] = teile[j + 1].toFloatOrNull() ?: throw IllegalArgumentException("Die STL-Datei ist beschädigt.")
                if (k == 9) { s.tri(ecke[0], ecke[1], ecke[2], ecke[3], ecke[4], ecke[5], ecke[6], ecke[7], ecke[8]); k = 0 }
            }
        }
        return s.netz()
    }

    /** Ein Objekt einer Modell-Datei; [faktor] rechnet die Einheit dieser Datei in mm um. */
    private class Objekt(val faktor: Double) {
        var ecken = FloatArray(3 * 1024); var eckenN = 0
        var tris = IntArray(3 * 1024); var trisN = 0
        /** Bauteile aus anderen Objekten: Schlüssel (Datei und Kennung) und Lage (12 Zahlen) oder null. */
        val teile = ArrayList<Pair<String, DoubleArray?>>()
        fun ecke(x: Float, y: Float, z: Float) {
            require(eckenN / 3 < 3 * MAX_DREIECKE) { "Das Modell ist zu fein für die Anzeige im Handy." }
            if (eckenN + 3 > ecken.size) ecken = ecken.copyOf(ecken.size * 2)
            ecken[eckenN++] = x; ecken[eckenN++] = y; ecken[eckenN++] = z
        }
        fun tri(a: Int, b: Int, c: Int) {
            require(trisN / 3 < MAX_DREIECKE) { "Das Modell hat mehr als $MAX_DREIECKE Dreiecke; so fein kann das Handy es nicht anzeigen." }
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
    fun dreiMf(datei: File): Netz {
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
        return s.netz()
    }

    private fun zahl(a: Attributes, name: String): Float = a.getValue(name)?.toFloatOrNull() ?: throw IllegalArgumentException("Die 3MF-Datei ist beschädigt (Ecke ohne $name).")
    private fun index(a: Attributes, name: String): Int = a.getValue(name)?.toIntOrNull() ?: throw IllegalArgumentException("Die 3MF-Datei ist beschädigt (Dreieck ohne $name).")
}
