package de.frank.jarvis.cad

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import de.frank.jarvis.auth.ChatTurn
import de.frank.jarvis.auth.CodexAuthManager
import de.frank.jarvis.auth.CodexModel
import de.frank.jarvis.auth.ReasoningEffort
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max

/** Öffnet und schließt den Drucker-Skill (früher „CAD Skill“; Vollbild über den Reitern). */
object CadAnsicht {
    var offen by mutableStateOf(false)
    /** Geöffneter Entwurf; null = Übersicht. */
    var entwurfId by mutableStateOf<String?>(null)
    /** Per Sprache gewünschte feste Ansicht des 3D-Modells (Name aus [Raum3D.ANSICHTEN]); der geöffnete Entwurf dreht sich dorthin und leert sie. */
    var ansicht by mutableStateOf<String?>(null)
    /** Per Sprache gewünschtes Maß, das allein am Modell stehen soll (Buchstabe; "" = wieder alle). */
    var mass by mutableStateOf<String?>(null)
    /** Entwurf und Buchstabe, damit der Wunsch nie bei einem anderen Teil oder Maß wirkt. */
    var heranholen by mutableStateOf<Pair<String, String>?>(null)
    var vollbild by mutableStateOf<Boolean?>(null)
    /** Fotos, die beim Start aus der Eingabeblase übernommen werden sollen (nur auf ausdrücklichen Aufruf). */
    var startFotos: List<Uri> = emptyList()

    fun oeffnen(fotos: List<Uri> = emptyList()) { startFotos = fotos; entwurfId = null; offen = true }
    /** Zusatz am Intent der Meldung „3D-Modell da“: das Teil, das sich beim Antippen öffnet. */
    const val EXTRA_TEIL = "drucker_teil"
    fun zeigen(id: String) { startFotos = emptyList(); entwurfId = id; offen = true }
    fun schliessen() { offen = false; entwurfId = null; startFotos = emptyList(); mass = null; heranholen = null; vollbild = null }
}

/** Speicher der Entwürfe: files/cad/<id>/entwurf.json, Fotos in fotos/, erzeugte Dateien je Version in v<n>/. */
object CadSpeicher {
    fun wurzel(c: Context) = File(c.filesDir, "cad").apply { mkdirs() }
    fun ordner(c: Context, id: String) = File(wurzel(c), id)
    fun fotoOrdner(c: Context, id: String) = File(ordner(c, id), "fotos").apply { mkdirs() }
    fun foto(c: Context, id: String, name: String) = File(fotoOrdner(c, id), name)
    /** Außerhalb der Datensicherung (noBackupFilesDir): Downloads wie Printables-ZIPs sind oft Hunderte MB, Android sichert ab 25 MB gar nichts mehr. */
    fun dateiOrdner(c: Context, id: String) = File(c.noBackupFilesDir, "cad/$id/dateien").apply { mkdirs() }
    fun datei(c: Context, id: String, name: String) = File(dateiOrdner(c, id), name)

    /** Fertige 3D-Dateien, die der CAD Skill übernimmt (3MF, STEP und AMF wandelt er über PrusaSlicer, ZIP packt er aus). */
    val DREI_D = setOf("stl", "3mf", "obj", "step", "stp", "amf", "zip")

    fun alle(c: Context): List<Entwurf> = wurzel(c).listFiles()?.mapNotNull { laden(c, it.name) }?.sortedByDescending { it.geaendert }.orEmpty()

    fun laden(c: Context, id: String): Entwurf? = runCatching {
        Entwurf.aus(JSONObject(File(ordner(c, id), "entwurf.json").readText()))
    }.getOrNull()

    /** Gelöschte Entwürfe: Ein noch ausstehendes Speichern legt sie nicht wieder an. */
    private val geloescht = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Ein einziger Schreiber in Aufrufreihenfolge: Bei schnellem Tippen gewinnt immer der neueste Stand. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val schreiber = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)

    /** Schreibt in Aufrufreihenfolge weiter, auch wenn die Ansicht inzwischen zu ist (Abschicken wechselt ins Gespräch). */
    val hintergrund = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + schreiber)

    @Synchronized
    fun speichern(c: Context, e: Entwurf) {
        if (e.id in geloescht) return
        val o = ordner(c, e.id).apply { mkdirs() }
        val tmp = File(o, "entwurf.json.tmp")
        tmp.writeText(e.json().toString())
        tmp.renameTo(File(o, "entwurf.json"))
    }

    /**
     * Lädt, ändert und speichert in einem Zug: So überschreibt weder die Oberfläche einen Stand, den gerade ein Werkzeug
     * geschrieben hat (Modell oder Maße vom CAD Skill), noch umgekehrt. Liefert den neuen Stand; null, wenn es den Entwurf nicht mehr gibt.
     */
    @Synchronized
    fun aendern(c: Context, id: String, wie: (Entwurf) -> Entwurf): Entwurf? {
        val alt = laden(c, id) ?: return null
        val neu = wie(alt)
        if (neu != alt) speichern(c, neu)
        return neu
    }

    /**
     * Nimmt Fotos (Kamera, Galerie) ins Teil [id] auf. Im Hintergrund und ohne offene Ansicht: Bei Serienfotos ist die Kamera schon
     * wieder offen, und nach einem Neustart hinter der Kamera gibt es die Ansicht noch gar nicht. [unvollstaendig] läuft auf dem Hauptfaden.
     */
    fun fotosDazu(c: Context, id: String, uris: List<Uri>, unvollstaendig: () -> Unit = {}) {
        hintergrund.launch {
            // Bilder werden Fotos, fertige 3D-Dateien (Dateiauswahl, etwa ein Download von Printables) kommen zu den Dateien.
            val fotos = mutableListOf<String>()
            val dateien = mutableListOf<String>()
            uris.forEach { u -> uebernehmen(c, id, u)?.let { (istFoto, name) -> if (istFoto) fotos += name else dateien += name } }
            if (fotos.isNotEmpty() || dateien.isNotEmpty())
                aendern(c, id) { it.copy(fotos = it.fotos + fotos, dateien = it.dateien + dateien, geaendert = System.currentTimeMillis()) }
            CadAuswertung.geaendert()
            if (fotos.size + dateien.size < uris.size) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { unvollstaendig() }
        }
    }

    /** Wunsch „In PrusaSlicer öffnen“ vermerken; der Helfer des CAD Skills am Rechner holt ihn beim nächsten Abgleich. */
    fun inPrusaSlicerOeffnen(c: Context, id: String): Entwurf? =
        aendern(c, id) { it.copy(oeffnen = OeffnenWunsch(System.currentTimeMillis())) }.also { CadAuswertung.geaendert() }

    /** Übernimmt Schätzungen als festgelegt („passt“): [buchstaben] oder alle offenen. Berechnete Maße bleiben beim CAD Skill. Liefert den neuen Stand und die übernommenen Maße. */
    fun schaetzungUebernehmen(c: Context, id: String, buchstaben: Set<String>? = null): Pair<Entwurf, List<Mass>>? {
        var betroffen = emptyList<Mass>()
        val jetzt = System.currentTimeMillis()
        val neu = aendern(c, id) { akt ->
            betroffen = akt.masse.filter { it.wert == null && it.schaetzung != null && !it.berechnet && (buchstaben == null || it.buchstabe in buchstaben) }
            val ids = betroffen.map { it.buchstabe }.toSet()
            if (ids.isEmpty()) akt else akt.copy(masse = akt.masse.map { if (it.buchstabe in ids) it.copy(wert = it.schaetzung, festgelegt = true, zeit = jetzt) else it }, geaendert = jetzt)
        } ?: return null
        CadAuswertung.geaendert()
        return neu to betroffen
    }

    /** Ordner des vom CAD Skill zurückgeschickten 3D-Modells. */
    fun modellOrdner(c: Context, id: String) = File(ordner(c, id), "modell").apply { mkdirs() }
    fun modellDatei(c: Context, e: Entwurf): File? = e.modell?.let { File(modellOrdner(c, e.id), it.datei) }?.takeIf { it.isFile }

    fun neu(c: Context): Entwurf = Entwurf(id = UUID.randomUUID().toString().replace("-", "").take(16)).also { speichern(c, it) }

    @Synchronized
    fun loeschen(c: Context, id: String) { geloescht += id; ordner(c, id).deleteRecursively(); File(c.noBackupFilesDir, "cad/$id").deleteRecursively(); ArtefaktServer.loeschen(c, id) }

    /** Übernimmt ein Foto (aufrecht gedreht, verkleinert wie Chat-Anhänge) in den Fotoordner des Entwurfs; liefert den Dateinamen. */
    fun fotoUebernehmen(c: Context, id: String, uri: Uri): String? = uebernehmen(c, id, uri)?.takeIf { it.first }?.second

    /**
     * Übernimmt ein Foto oder eine fertige 3D-Datei ([DREI_D]) in den Entwurf; liefert (istFoto, Dateiname), null bei anderen Dateien.
     * Die 3D-Datei behält ihren Originalnamen (ohne den Zeitstempel davor), damit der CAD Skill und Frank sie wiedererkennen.
     */
    fun uebernehmen(c: Context, id: String, uri: Uri): Pair<Boolean, String>? {
        val a = de.frank.jarvis.data.Anhaenge.uebernehmen(c, uri) ?: return null
        if (!a.istBild) {
            val endung = a.datei.extension.lowercase()
            if (endung !in DREI_D) { a.datei.delete(); return null }
            val roh = a.datei.name.replaceFirst(Regex("^\\d+_"), "")
            // Nie ein Name, der schon einmal gesendet wurde: Sonst gälte eine neue, gleichnamige Datei als „abgeschickt“.
            val belegt = laden(c, id)?.let { it.fotosGesendet + it.dateien }.orEmpty()
            val name = generateSequence(1) { it + 1 }.map { n -> if (n == 1) roh else roh.substringBeforeLast('.') + "_$n.$endung" }
                .first { it !in belegt && !datei(c, id, it).exists() }
            val ziel = datei(c, id, name)
            if (!a.datei.renameTo(ziel)) { a.datei.copyTo(ziel, true); a.datei.delete() }
            return false to name
        }
        val name = "foto_${System.currentTimeMillis()}_${(100..999).random()}.jpg"
        val ziel = foto(c, id, name)
        if (!a.datei.renameTo(ziel)) { a.datei.copyTo(ziel, true); a.datei.delete() }
        return true to name
    }
}

/** Android-Canvas als Zeichenfläche (Bildschirm und PDF). */
class CanvasFlaeche(private val c: Canvas) : Zeichenflaeche {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun linie(x1: Float, y1: Float, x2: Float, y2: Float, farbe: Int, breite: Float, strich: FloatArray?) {
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.color = farbe; p.strokeWidth = breite; p.strokeCap = Paint.Cap.ROUND
        p.pathEffect = strich?.let { DashPathEffect(it, 0f) }
        if (strich != null) c.drawPath(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, p) else c.drawLine(x1, y1, x2, y2, p)
    }
    override fun kreis(cx: Float, cy: Float, r: Float, farbe: Int, breite: Float, strich: FloatArray?) {
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.color = farbe; p.strokeWidth = breite
        p.pathEffect = strich?.let { DashPathEffect(it, 0f) }
        c.drawCircle(cx, cy, r, p)
    }
    override fun schraffur(punkte: List<Pair<Float, Float>>, farbe: Int, abstand: Float) {
        if (punkte.size < 3) return
        val pfad = Path().apply { moveTo(punkte[0].first, punkte[0].second); punkte.drop(1).forEach { lineTo(it.first, it.second) }; close() }
        c.save(); c.clipPath(pfad)
        val minX = punkte.minOf { it.first }; val maxX = punkte.maxOf { it.first }
        val minY = punkte.minOf { it.second }; val maxY = punkte.maxOf { it.second }
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.color = farbe; p.strokeWidth = max(0.8f, abstand / 8)
        var x = minX - (maxY - minY)
        while (x < maxX) { c.drawLine(x, maxY, x + (maxY - minY), minY, p); x += abstand }
        c.restore()
    }
    override fun flaeche(x: Float, y: Float, w: Float, h: Float, farbe: Int) {
        p.reset(); p.style = Paint.Style.FILL; p.color = farbe
        c.drawRect(x, y, x + w, y + h, p)
    }
    override fun text(x: Float, y: Float, text: String, groesse: Float, fett: Boolean, farbe: Int) {
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.FILL; p.color = farbe; p.textSize = groesse
        p.typeface = if (fett) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(text, x, y, p)
    }
    override fun textBreite(text: String, groesse: Float, fett: Boolean): Float {
        p.reset(); p.textSize = groesse; p.typeface = if (fett) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        return p.measureText(text)
    }
}

/** Die Dateien genau einer Version: Zeichnung, Maßtabelle, Quellen und – wenn alle Maße gemessen sind – CAD- und Druckdateien. */
class CadPaket(val version: CadVersion, val entwurf: Entwurf, val dateien: List<File>, val cadDateien: Boolean, val pruefung: Pruefung) {
    fun datei(endung: String) = dateien.firstOrNull { it.name.endsWith(endung) }
}

object CadExport {
    private fun stand(ms: Long) = SimpleDateFormat("dd.MM.yyyy, HH:mm 'Uhr'", Locale.GERMANY).format(Date(ms))

    fun dateiname(e: Entwurf, v: CadVersion) =
        (e.name.ifBlank { "Teil" }.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().replace(' ', '_').take(40).ifBlank { "Teil" }) + "_V${v.nr}"

    /** Erzeugt (oder nimmt vorhandene) Dateien der Version [v] aus [basis]; alle Inhalte stammen aus genau dieser Version. */
    fun paket(c: Context, basis: Entwurf, v: CadVersion): CadPaket {
        val e = basis.mitVersion(v)
        val ordner = File(CadSpeicher.ordner(c, e.id), "v${v.nr}").apply { deleteRecursively(); mkdirs() }
        val name = dateiname(e, v)
        val pr = pruefen(e)
        val g = geometrie(e)
        val liste = mutableListOf<File>()
        fun schreib(endung: String, bytes: ByteArray) = File(ordner, name + endung).apply { writeBytes(bytes) }.also { liste += it }
        schreib("_Masstabelle.md", CadDateien.masstabelle(e, v.nr).toByteArray())
        schreib("_Quelle.json", CadDateien.quelle(e, v.nr).toByteArray())
        if (g != null) {
            schreib("_Zeichnung.pdf", pdf(e, g, v))
            schreib("_Zeichnung.svg", ZeichnungsBlatt.svg(e, g, v.nr, stand(v.zeit)).toByteArray())
        }
        val cad = g != null && pr.exportbereit
        if (cad) {
            val n = netz(g!!)
            val zeit = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).format(Date(v.zeit))
            // STEP nur mit echten Flächen (Ebenen, Zylinder); Freiformen gehen als 3MF/STL.
            if (g.plan !is Bauplan.Freiform) schreib(".step", StepExport.schreiben(g, "${e.name} V${v.nr}", zeit).toByteArray(Charsets.ISO_8859_1))
            schreib(".3mf", CadDateien.dreiMf(n, "${e.name} V${v.nr}"))
            schreib(".stl", CadDateien.stl(n, "${e.name} V${v.nr}"))
            schreib(".scad", CadDateien.scad(e, g).toByteArray())
        }
        return CadPaket(v, e, liste, cad, pr)
    }

    /** PDF (A4 quer): alle Ansichten mit Maßlinien, darunter die Buchstaben-Maßtabelle mit Status. */
    fun pdf(e: Entwurf, g: Geometrie, v: CadVersion): ByteArray {
        val doc = PdfDocument()
        val ansichten = ansichten(g)
        val bw = 842; val bh = 595
        val seite = doc.startPage(PdfDocument.PageInfo.Builder(bw, bh, 1).create())
        val f = CanvasFlaeche(seite.canvas)
        f.flaeche(0f, 0f, bw.toFloat(), bh.toFloat(), ZeichnungMaler.PAPIER)
        f.text(24f, 30f, "${e.name} – Version ${v.nr}", 16f, true, ZeichnungMaler.KANTE)
        f.text(24f, 46f, "Maße in mm · Stand ${stand(v.zeit)} · " + ZeichnungMaler.LEGENDE, 9f, false, ZeichnungMaler.VERDECKT)
        val tabB = 230f
        val spalten = if (ansichten.size > 2) 2 else ansichten.size.coerceAtLeast(1)
        val zeilen = (ansichten.size + spalten - 1) / spalten
        val zw = (bw - 48f - tabB - 12f - (spalten - 1) * 8f) / spalten
        val zh = (bh - 64f - 20f - (zeilen - 1) * 8f) / max(1, zeilen)
        ansichten.forEachIndexed { i, a ->
            ZeichnungMaler.male(a, e, f, 24f + (i % spalten) * (zw + 8f), 60f + (i / spalten) * (zh + 8f), zw, zh, 0.8f)
        }
        var y = 72f
        val x = bw - 24f - tabB
        f.text(x, y, "Maßtabelle (mm)", 11f, true, ZeichnungMaler.KANTE)
        e.masse.filter { it.buchstabe in e.benutzt }.forEach { m ->
            y += 15f
            val wert = when (m.status) { MassStatus.GEMESSEN -> mm(m.wert!!) + " mm"; MassStatus.GESCHAETZT -> "≈ " + mm(m.schaetzung!!) + if (m.schaetzart == Schaetzart.VORSCHLAG) " mm VORSCHLAG" else " mm GESCHÄTZT"; else -> "? OFFEN" }
            f.text(x, y, "${m.buchstabe}  $wert", 9.5f, true, ZeichnungMaler.farbe(m.status))
            y += 11f
            f.text(x + 14f, y, m.name.take(42), 8f, false, ZeichnungMaler.VERDECKT)
        }
        if (e.annahmen.isNotEmpty()) {
            y += 18f; f.text(x, y, "Annahmen", 10f, true, ZeichnungMaler.GESCHAETZT)
            e.annahmen.take(8).forEach { t -> zeilen(t, 46).forEach { z -> y += 11f; if (y < bh - 12) f.text(x, y, z, 8f, false, ZeichnungMaler.GESCHAETZT) } }
        }
        doc.finishPage(seite)
        val aus = java.io.ByteArrayOutputStream()
        doc.writeTo(aus); doc.close()
        return aus.toByteArray()
    }

    private fun zeilen(t: String, breite: Int): List<String> {
        val z = mutableListOf<String>(); var akt = ""
        t.split(' ').forEach { w -> if ((akt + " " + w).trim().length > breite) { z += akt; akt = w } else akt = (akt + " " + w).trim() }
        if (akt.isNotEmpty()) z += akt
        return z
    }

    fun uri(c: Context, f: File): Uri = FileProvider.getUriForFile(c, "de.frank.jarvis.dateien", f)

    fun mime(f: File) = when (f.extension.lowercase()) {
        "step", "stp" -> "model/step"
        "3mf" -> "model/3mf"
        "stl" -> "model/stl"
        "pdf" -> "application/pdf"
        "svg" -> "image/svg+xml"
        "json" -> "application/json"
        "md" -> "text/markdown"
        "jpg", "jpeg" -> "image/jpeg"
        else -> "text/plain"
    }

    /** Legt die Dateien in der Ablage unter „CAD: <Name> V<n>“ ab; sie gleichen sich mit Mac und Windows ab. */
    fun inAblage(c: Context, p: CadPaket, fotos: List<File> = emptyList()): String {
        // Mit Kurzkennung des Entwurfs: Zwei Teile gleichen Namens landen nie im selben Ablage-Eintrag.
        val titel = "CAD: ${p.entwurf.name} V${p.version.nr} (${p.entwurf.id.take(4)})"
        val speicher = de.frank.jarvis.ablage.AblageZentrale.speicher(c)
        (p.dateien + fotos).forEach { f ->
            speicher.uebernimmBytes(titel, f.readBytes(), f.name, mime(f), herkunft = "Drucker-Skill", beschreibung = "Version ${p.version.nr}, Maße in mm")
        }
        de.frank.jarvis.ablage.AblageSync.anstossen()
        return titel
    }

    /** Apps, die STEP (oder ersatzweise 3MF) öffnen können. */
    fun cadApps(c: Context, p: CadPaket): List<String> {
        val pm = c.packageManager
        return listOfNotNull(p.datei(".step"), p.datei(".3mf")).flatMap { f ->
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(c, f), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            pm.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }
        }.distinct().filter { it != c.packageName }
    }

    /** Öffnet die STEP-Datei (sonst 3MF) der Version in einer CAD-App; false, wenn keine passende App da ist. */
    fun inCadOeffnen(c: Context, p: CadPaket): Boolean {
        val f = p.datei(".step")
        val datei = if (f != null && queryOk(c, f)) f else p.datei(".3mf")?.takeIf { queryOk(c, it) } ?: return false
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(c, datei), mime(datei)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { c.startActivity(Intent.createChooser(i, "In CAD öffnen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: ActivityNotFoundException) { false }
    }

    private fun queryOk(c: Context, f: File): Boolean {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(c, f), mime(f))
        return c.packageManager.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY).any { it.activityInfo.packageName != c.packageName }
    }

    /** Teilen-Dialog mit allen Dateien der Version (an CAD-Apps, Drive, Mail …); löst nie einen Druck aus. */
    fun teilen(c: Context, p: CadPaket, fotos: List<File> = emptyList()) {
        val dateien = p.dateien + fotos
        val uris = ArrayList(dateien.map { uri(c, it) })
        val i = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .putExtra(Intent.EXTRA_SUBJECT, "${p.entwurf.name} – Version ${p.version.nr} (Maße in mm)")
            .putExtra(Intent.EXTRA_TEXT, CadDateien.masstabelle(p.entwurf, p.version.nr))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri("", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        c.startActivity(Intent.createChooser(i, "An CAD übergeben").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Auftragstext für den Jarvis-Programmierer zu genau dieser Version. */
    fun programmiererAuftrag(p: CadPaket, mitFotos: Int): String {
        val e = p.entwurf
        val b = StringBuilder()
        b.append("Weiterbearbeitung eines Teils aus dem Jarvis-Plugin „Drucker-Skill“: ${e.name}, Version ${p.version.nr} (${stand(p.version.zeit)}).\n")
        b.append("Angehängt sind ausschließlich Dateien dieser Version: ").append(p.dateien.joinToString(", ") { it.name })
        if (mitFotos > 0) b.append(" sowie $mitFotos von mir ausgewählte Referenzfoto(s)")
        b.append(".\n")
        if (!p.cadDateien) b.append("STEP, 3MF und STL fehlen, weil noch nicht alle Maße gemessen bzw. widerspruchsfrei sind; die parametrische Quelle (JSON) und die Zeichnung sind dabei.\n")
        b.append("Alle Maße in mm. Gemessene oder festgelegte Werte sind verbindlich; GESCHÄTZT, VORSCHLAG und OFFEN sind nicht gemessen und dürfen nicht als Messwert gelten.\n\n")
        b.append(CadDateien.masstabelle(e, p.version.nr).lines().drop(4).joinToString("\n").trim()).append("\n\n")
        b.append("Bitte bearbeite das Teil so weiter, wie ich es dir unten sage, und bereite die Druckdatei (3MF) für den vorhandenen Slicer- und Druckweg vor. ")
        b.append("Starte keinen Druck automatisch; der Druckstart bleibt bei mir.\n\nWas geändert werden soll: ")
        return b.toString()
    }

    /**
     * Auftragstext für den CAD Skill im CLI (Claude Code oder Codex): Fotos hängen am Auftrag, die Beschreibung steht darin.
     * Die DRUCKER-ID verbindet die Sitzung mit diesem Entwurf: Über sie kommen Modell und Maße zurück.
     */
    fun cadSkillAuftrag(e: Entwurf, beschreibung: String, fotos: Int, dateien: List<String> = emptyList(), neuEinlesen: Boolean = false, ziel: String = ""): String {
        val b = StringBuilder()
        b.append("Das ist keine App-Änderung, sondern eine Arbeit am Rechner mit PrusaSlicer: Nutze den Skill „cad-skill“ (CAD Skill) und konstruiere daraus ein druckfertiges, maßgenaues Teil.\n")
        b.append("Teil: ").append(e.name).append("\nDRUCKER-ID: ").append(e.id).append("\n")
        // Franks Wahl vor dem Abschicken; HandyUse.zielrechner liest sie wieder aus.
        if (ziel.isNotEmpty()) b.append("ZIELRECHNER: ").append(ziel).append("\n")
        if (e.projektOrdner.isNotBlank() || e.modell != null || e.sendungen.isNotEmpty())
            b.append("BESTEHENDES PROJEKT: Ruf zuerst scripts/holen.mjs ").append(e.id).append(" --nur-holen auf. Nennt es einen ORDNER, dort weiterarbeiten (nicht neu.mjs, drucker_id behalten), danach pruefen.mjs und seite.mjs mit diesem Ordner. ")
                // Ein neues Projekt neben dem echten wäre jünger und ersetzte es später überall.
                .append(if (e.modell != null || e.projektOrdner.isNotBlank()) "Findet es keins, liegt das Projekt nur auf einem anderen Rechner" + e.projektOrdner.let { if (it.isBlank()) "" else " ($it)" } +
                    ": Melde das als Fehler und bitte Frank, dort einmal den Drucker-Skill in Jarvis zu öffnen; leg nie ein neues an.\n" else "Findet es keins, leg es mit neu.mjs an.\n")
        if (neuEinlesen) b.append("NEU EINLESEN: Lies alle angehängten Fotos und alle Angaben unten noch einmal ganz neu und konstruiere die Form von Grund auf neu, ohne die alte modell.mjs als Vorlage. ")
            .append("Die neue Form ersetzt die alte vollständig: derselbe Projektordner, dieselbe DRUCKER-ID, dieselbe Seite; nie ein zweites Projekt oder Artefakt daneben.\n")
        b.append(if (fotos > 0) "Angehängt: $fotos Foto(s) des Teils aus dem Drucker-Skill von Jarvis.\n" else if (dateien.isEmpty()) "Ohne Fotos, nur nach Beschreibung.\n" else "")
        if (dateien.isNotEmpty()) b.append(when {
            neuEinlesen -> NEU_DATEI.format(dateien.joinToString(", "))
            e.modell != null -> NACHTRAG_DATEI.format(dateien.joinToString(", ")) + ".\n"
            else -> FERTIGE_DATEI.format(dateien.joinToString(", "))
        })
        b.append("Rechner: nur einer mit PrusaSlicer (Mac, Windows-PC, Power-PC). Fehlt PrusaSlicer hier, melde das als Fehler, statt ohne ihn weiterzumachen.\n")
        b.append("Beschreibung von Frank: ").append(beschreibung.trim().ifEmpty { "(keine, siehe Fotos)" }).append("\n")
        val alt = e.sendungen.filter { it.text.isNotBlank() }
        if (alt.isNotEmpty()) { b.append("Frühere Angaben zu diesem Teil:\n"); alt.forEach { b.append("- ").append(it.text.trim()).append('\n') } }
        val fest = e.masse.filter { it.wert != null && !it.berechnet }
        if (fest.isNotEmpty()) b.append("Schon gemessen (verbindlich, mm): ").append(fest.joinToString(", ") { "${it.buchstabe} ${it.name} = ${mm(it.wert!!)}" }).append("\n")
        b.append(RUECKWEG)
        return b.toString()
    }

    /** Ergänzung zu einem schon abgeschickten Teil, als Nachtrag in dieselbe Sitzung. */
    fun cadSkillNachtrag(e: Entwurf, beschreibung: String, fotos: Int, dateien: List<String> = emptyList()): String =
        "Ergänzung aus dem Drucker-Skill von Jarvis zum Teil „${e.name}“ (DRUCKER-ID: ${e.id}), weiter mit dem Skill „cad-skill“: " +
            beschreibung.trim().ifEmpty { if (dateien.isNotEmpty()) "siehe die angehängte(n) Datei(en)" else "siehe die neuen Fotos" } +
            (if (fotos > 0) " ($fotos neue(s) Foto(s) angehängt)" else "") +
            (if (dateien.isNotEmpty()) ". " + NACHTRAG_DATEI.format(dateien.joinToString(", ")) else "") +
            ". Die geänderte Form ersetzt die bisherige im selben Projekt (kein zweites Artefakt). Danach pruefen.mjs und seite.mjs mit --kein-browser für das Projekt aufrufen: Der Helfer schickt das geänderte Modell von selbst an Jarvis."

    /** Neue 3D-Datei als Nachtrag: ins bestehende Projekt, nie ein zweites (zwei Helfer mit derselben DRUCKER-ID überschrieben sich). */
    private const val NACHTRAG_DATEI = "Neu angehängt als fertige 3D-Datei: %s. Nimm sie ins BESTEHENDE Projekt dieses Teils auf (dorthin kopieren, 3MF, STEP und AMF " +
        "über PrusaSlicer als STL, ZIP auspacken, netzDatei in modell.mjs darauf umstellen); kein neues Projekt mit neu.mjs und kein zweiter Helfer"

    /** 3D-Datei bei „Alles neu einlesen“: Grundlage der neuen Form, aber im bestehenden Projekt. */
    private const val NEU_DATEI = "Angehängt als fertige 3D-Datei: %s. Sie ist die Grundlage der neuen Form: Leg sie ins bestehende Projekt (3MF, STEP und AMF über PrusaSlicer als STL, ZIP auspacken), " +
        "schreib modell.mjs dafür neu mit netzDatei und arbeite ein, was Fotos und Angaben verlangen. neu.mjs nur, wenn es noch kein Projekt gibt.\n"

    /** Hinweis für den CAD Skill zu angehängten fertigen 3D-Dateien (%s = Dateinamen). */
    private const val FERTIGE_DATEI = "Angehängt als fertige 3D-Datei (heruntergeladen, etwa von Printables): %s. Übernimm sie mit scripts/neu.mjs als fertige Datei " +
        "(STL und OBJ direkt, 3MF, STEP und AMF über PrusaSlicer als STL, ZIP auspacken); konstruiere das Teil nicht neu, außer die Beschreibung verlangt Änderungen.\n"

    /** Modell und Maße gleicht allein der Helfer des Skills ab: Ein zweiter Absender brächte die Zeitstempel durcheinander. */
    private const val RUECKWEG = "Rückweg: Trag die DRUCKER-ID als drucker_id in auftrag.json ein, bevor du seite.mjs zum ersten Mal startest. Der Helfer von seite.mjs schickt Modell, Druckangaben " +
        "und Maße dann von selbst an Jarvis und gleicht sie laufend ab; ruf drucker_modell_senden, drucker_masse_lesen und drucker_masse_setzen nie selbst auf. " +
        "drucker_auftrag_lesen liefert Beschreibung und Maße erneut. Starte keinen Druck automatisch.\n"

    /** Fragt Astra mit allen Fotos des Entwurfs; Rückgabe: Astras rohe Antwort. */
    suspend fun astraFragen(c: Context, auth: CodexAuthManager, e: Entwurf, nachricht: String): String {
        val bilder = e.fotos.takeLast(8).mapNotNull { n ->
            CadSpeicher.foto(c, e.id, n).takeIf { it.isFile }?.let { "data:image/jpeg;base64," + Base64.encodeToString(it.readBytes(), Base64.NO_WRAP) }
        }
        // Modellpflicht: Die Antwort gilt nur, wenn der Server GPT-6.3 Astra bestätigt (nie still ein anderes Modell).
        return kotlinx.coroutines.withContext(de.frank.jarvis.auth.ModellPflicht(CodexModel.ASTRA)) {
            auth.streamChat(CadAstra.ANWEISUNG, listOf(ChatTurn("user", CadAstra.anfrage(e, nachricht), bilder)), CodexModel.ASTRA, ReasoningEffort.HIGH)
        }
    }
}
