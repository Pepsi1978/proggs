package de.frank.jarvis.cad

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.round

/** Druck- und Quelldateien aus derselben Geometrie wie Zeichnung und STEP (reines Kotlin). */
object CadDateien {

    /** 3MF mit Einheit Millimeter; gemeinsame Ecken, damit Slicer eine geschlossene Hülle sehen. */
    fun dreiMf(netz: Netz, name: String): ByteArray {
        val (ecken, dreiecke) = indiziert(netz)
        val xml = StringBuilder()
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        xml.append("<model unit=\"millimeter\" xml:lang=\"de-DE\" xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">\n")
        xml.append(" <metadata name=\"Title\">").append(xmlText(name)).append("</metadata>\n")
        xml.append(" <metadata name=\"Application\">Jarvis CAD Skill</metadata>\n")
        xml.append(" <resources>\n  <object id=\"1\" type=\"model\" name=\"").append(xmlText(name)).append("\">\n   <mesh>\n    <vertices>\n")
        for (i in ecken.indices step 3) xml.append("     <vertex x=\"").append(z(ecken[i])).append("\" y=\"").append(z(ecken[i + 1])).append("\" z=\"").append(z(ecken[i + 2])).append("\"/>\n")
        xml.append("    </vertices>\n    <triangles>\n")
        for (i in dreiecke.indices step 3) xml.append("     <triangle v1=\"").append(dreiecke[i]).append("\" v2=\"").append(dreiecke[i + 1]).append("\" v3=\"").append(dreiecke[i + 2]).append("\"/>\n")
        xml.append("    </triangles>\n   </mesh>\n  </object>\n </resources>\n <build>\n  <item objectid=\"1\"/>\n </build>\n</model>\n")
        val aus = ByteArrayOutputStream()
        ZipOutputStream(aus).use { zip ->
            fun eintrag(pfad: String, inhalt: String) { zip.putNextEntry(ZipEntry(pfad)); zip.write(inhalt.toByteArray(Charsets.UTF_8)); zip.closeEntry() }
            eintrag("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"model\" ContentType=\"application/vnd.ms-package.3dmanufacturing-3dmodel+xml\"/></Types>\n")
            eintrag("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Target=\"/3D/3dmodel.model\" Id=\"rel0\" Type=\"http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel\"/></Relationships>\n")
            eintrag("3D/3dmodel.model", xml.toString())
        }
        return aus.toByteArray()
    }

    /** Binäres STL (Einheit laut Kopfzeile mm; STL selbst kennt keine Einheit). */
    fun stl(netz: Netz, name: String): ByteArray {
        val n = netz.dreiecke
        val buf = ByteBuffer.allocate(84 + 50 * n).order(ByteOrder.LITTLE_ENDIAN)
        val kopf = "Jarvis CAD Skill: ${name.filter { it.code in 32..126 }} - Einheit mm".toByteArray(Charsets.US_ASCII).copyOf(80)
        buf.put(kopf).putInt(n)
        val p = netz.pos
        for (t in 0 until n) {
            val o = t * 9
            val ux = p[o + 3] - p[o]; val uy = p[o + 4] - p[o + 1]; val uz = p[o + 5] - p[o + 2]
            val vx = p[o + 6] - p[o]; val vy = p[o + 7] - p[o + 1]; val vz = p[o + 8] - p[o + 2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val l = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0f } ?: 1f
            nx /= l; ny /= l; nz /= l
            buf.putFloat(nx).putFloat(ny).putFloat(nz)
            for (k in 0 until 9) buf.putFloat(p[o + k])
            buf.putShort(0)
        }
        return buf.array()
    }

    /** Gemeinsame Ecken (auf 0,1 µm gerundet) und Dreiecke als Indizes. */
    fun indiziert(netz: Netz): Pair<DoubleArray, IntArray> {
        val index = HashMap<Triple<Long, Long, Long>, Int>()
        val ecken = ArrayList<Double>()
        val tris = IntArray(netz.dreiecke * 3)
        for (i in 0 until netz.dreiecke * 3) {
            val x = netz.pos[i * 3].toDouble(); val y = netz.pos[i * 3 + 1].toDouble(); val zz = netz.pos[i * 3 + 2].toDouble()
            val key = Triple(round(x * 1e4).toLong(), round(y * 1e4).toLong(), round(zz * 1e4).toLong())
            tris[i] = index.getOrPut(key) { ecken += x; ecken += y; ecken += zz; ecken.size / 3 - 1 }
        }
        return ecken.toDoubleArray() to tris
    }

    /** OpenSCAD-Quelle: Maße als Variablen, Geometrie als Formel daraus (parametrisch weiterbearbeitbar). */
    fun scad(e: Entwurf, g: Geometrie): String {
        val b = StringBuilder()
        b.append("// CAD Skill (Jarvis): ").append(e.name).append("\n// Alle Maße in mm. Werte hier ändern, die Geometrie folgt.\n")
        g.plan.buchstaben().forEach { bu ->
            val m = e.mass(bu)
            b.append(bu).append(" = ").append(zahl(g.werte.getValue(bu))).append(";  // ").append(m?.name.orEmpty())
                .append(" (").append(statusText(e, m)).append(")\n")
        }
        b.append("\$fn = 128;\n\n")
        when (val p = g.plan) {
            is Bauplan.Drehteil -> {
                val prof = drehprofil(p, g.werte)
                b.append("rotate_extrude()\n  polygon([\n")
                prof.forEach { s -> b.append("    [").append(s.a.r.s).append(", ").append(s.a.z.s).append("],\n") }
                b.append("  ]);\n")
            }
            is Bauplan.Platte -> {
                b.append("difference() {\n  cube([").append(p.l).append(", ").append(p.b).append(", ").append(p.h).append("]);\n")
                p.loecher.forEach { lo ->
                    val x = if (lo.x == MITTE) "${p.l} / 2" else lo.x
                    val y = if (lo.y == MITTE) "${p.b} / 2" else lo.y
                    b.append("  translate([").append(x).append(", ").append(y).append(", -1]) cylinder(d = ").append(lo.d).append(", h = ").append(p.h).append(" + 2);\n")
                }
                b.append("}\n")
            }
            is Bauplan.Freiform -> {
                // Feste Hülle aus der Rekonstruktion (nicht parametrisch); OpenSCAD erwartet Flächen im Uhrzeigersinn von außen.
                val (ecken, tris) = indiziert(netz(g))
                b.append("// Freiform: Konturen aus Fotos geschätzt, Gesamtmaße ").append(p.l).append(" × ").append(p.b).append(" × ").append(p.h).append(" verbindlich.\npolyhedron(points = [\n")
                for (i in ecken.indices step 3) b.append("  [").append(zahl(ecken[i])).append(", ").append(zahl(ecken[i + 1])).append(", ").append(zahl(ecken[i + 2])).append("],\n")
                b.append("], faces = [\n")
                for (i in tris.indices step 3) b.append("  [").append(tris[i]).append(", ").append(tris[i + 2]).append(", ").append(tris[i + 1]).append("],\n")
                b.append("]);\n")
            }
        }
        return b.toString()
    }

    fun statusText(e: Entwurf, m: Mass?): String = when (m?.status) {
        MassStatus.GEMESSEN -> e.wertWort(m)
        MassStatus.GESCHAETZT -> (if (m.schaetzart == Schaetzart.VORSCHLAG) "VORSCHLAG (Entwurf)" else "GESCHÄTZT, " + m.schaetzart.titel) + ", nicht gemessen"
        else -> "OFFEN, Platzhalter ${zahl(PLATZHALTER)} mm"
    }

    /** Buchstaben-Maßtabelle (Markdown), offene und geschätzte Maße eindeutig gekennzeichnet. */
    fun masstabelle(e: Entwurf, version: Int?): String {
        val b = StringBuilder()
        b.append("# ").append(e.name).append(if (version != null) " – Version $version" else "").append("\n\n")
        b.append("Alle Maße in Millimeter (mm). Gemessene oder festgelegte Werte sind verbindlich; GESCHÄTZT, VORSCHLAG und OFFEN sind nicht gemessen.\n\n")
        b.append("| Maß | Bedeutung | Wert (mm) | Status | Messpunkte |\n|---|---|---|---|---|\n")
        val benutzt = e.benutzt
        e.masse.filter { it.buchstabe in benutzt }.forEach { m ->
            val wert = when (m.status) { MassStatus.GEMESSEN -> mm(m.wert!!); MassStatus.GESCHAETZT -> "≈ " + mm(m.schaetzung!!); else -> "?" }
            b.append("| ").append(m.buchstabe).append(" | ").append(m.name.zelle()).append(" | ").append(wert).append(" | ")
                .append(statusText(e, m).zelle()).append(" | ").append(m.messhinweis.zelle()).append(" |\n")
        }
        if (e.bauplan is Bauplan.Freiform) b.append("\n").append(FREIFORM_HINWEIS).append('\n')
        val pr = pruefen(e)
        if (pr.widersprueche.isNotEmpty()) { b.append("\nWidersprüche:\n"); pr.widersprueche.forEach { b.append("- ").append(it.text).append('\n') } }
        if (e.annahmen.isNotEmpty()) { b.append("\nAnnahmen (nicht gemessen):\n"); e.annahmen.forEach { b.append("- ").append(it).append('\n') } }
        return b.toString()
    }

    /** Parametrische Quelle als JSON: Bauplan, Maße mit Status, Annahmen. */
    fun quelle(e: Entwurf, version: Int?): String = JSONObject()
        .put("format", "jarvis-cad-skill/1").put("einheit", "mm").put("name", e.name).put("version", version ?: JSONObject.NULL)
        .put("bauplan", e.bauplan?.json() ?: JSONObject.NULL)
        .put("masse", org.json.JSONArray(e.masse.filter { it.buchstabe in e.benutzt }.map { it.json().put("status", it.status.name.lowercase(Locale.ROOT)) }))
        .put("annahmen", org.json.JSONArray(e.annahmen))
        .toString(2)

    private fun String.zelle() = replace('|', '/').replace('\n', ' ')
    fun zahl(v: Double): String = String.format(Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.')
    private fun z(v: Double) = zahl(v)
    private fun xmlText(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
