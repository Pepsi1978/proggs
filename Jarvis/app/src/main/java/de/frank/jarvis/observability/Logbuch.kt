package de.frank.jarvis.observability

import android.content.Context
import android.util.Log
import de.frank.jarvis.BuildConfig
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * Das Logbuch von Jarvis: ein Mitschreiber für die ganze App, damit sich Jarvis später gezielt verbessern lässt
 * („schau dir die Logs an und optimiere“). Je Tag eine Datei `filesDir/logbuch/JJJJ-MM-TT.jsonl`, eine JSON-Zeile
 * je Ereignis: `{"z": Zeit, "k": Art, "e": Ereignis, "d": Einzelheiten, "ms": Dauer, "v": Version}`.
 *
 * - Arten: aktion, fehler, dauer, gedaechtnis, netz, sprache, system.
 * - Geschrieben wird auf einem eigenen Faden, nie auf dem Hauptfaden; ein Fehler beim Schreiben bleibt folgenlos.
 * - 14 Tage, höchstens 6 MB je Tag. Abstürze landen mit Stapel noch vor dem Beenden darin.
 * - Nie hinein: Schlüssel, Passwörter, Token, Mail-Inhalte, vollständige Prompts. Statt Inhalt die Länge.
 *
 * Abholen am PC: `Jarvis/werkzeuge/logbuch-holen.ps1` (über adb). In der App: Einstellungen → Logbuch, oder das
 * Werkzeug logbuch_lesen.
 */
object Logbuch {
    private const val TAG = "JarvisLogbuch"
    private const val TAGE = 14L
    private const val HOECHSTENS_BYTES = 6_000_000L

    enum class Art(val kennung: String) { AKTION("aktion"), FEHLER("fehler"), DAUER("dauer"), GEDAECHTNIS("gedaechtnis"), NETZ("netz"), SPRACHE("sprache"), SYSTEM("system") }

    private val schreiber = Executors.newSingleThreadExecutor { r -> Thread(r, "jarvis-logbuch").apply { isDaemon = true } }
    @Volatile private var ordner: File? = null
    @Volatile private var abstuerzeAngemeldet = false

    fun starte(context: Context) {
        if (ordner != null) return
        synchronized(this) {
            if (ordner != null) return
            val o = File(context.applicationContext.filesDir, "logbuch").apply { mkdirs() }
            ordner = o
            FehlerMelder.starte(context)
            Netzlage.starte(context)
            if (!abstuerzeAngemeldet) {
                abstuerzeAngemeldet = true
                val vorher = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler { faden, fehler ->
                    // Synchron schreiben: Nach dem Absturz gibt es keinen Schreibfaden mehr.
                    runCatching { zeile(o, Art.FEHLER, "Absturz in ${faden.name}", Log.getStackTraceString(fehler).take(6_000), null) }
                    runCatching { FehlerMelder.meldeAbsturz(faden.name, fehler) }
                    vorher?.uncaughtException(faden, fehler)
                }
            }
            schreiber.execute {
                runCatching {
                    val grenze = LocalDate.now().minusDays(TAGE)
                    o.listFiles { f -> f.name.endsWith(".jsonl") }?.filter { runCatching { LocalDate.parse(it.name.take(10)).isBefore(grenze) }.getOrDefault(false) }?.forEach { it.delete() }
                }
            }
        }
    }

    fun schreibe(art: Art, ereignis: String, details: String = "", ms: Long? = null, zeit: Long? = null) {
        val o = ordner ?: return
        val z = zeit ?: System.currentTimeMillis()
        runCatching { schreiber.execute { runCatching { zeile(o, art, ereignis, details, ms, z) } } }
    }

    private fun zeile(o: File, art: Art, ereignis: String, details: String, ms: Long?, z: Long = System.currentTimeMillis()) {
        val tag = Instant.ofEpochMilli(z).atZone(ZoneId.systemDefault()).toLocalDate()
        val f = File(o, "$tag.jsonl")
        if (f.length() > HOECHSTENS_BYTES) return
        val json = JSONObject().put("z", ZEIT.format(Instant.ofEpochMilli(z).atZone(ZoneId.systemDefault()))).put("k", art.kennung).put("e", ereignis.take(200))
        if (details.isNotEmpty()) json.put("d", details.take(2_000))
        if (ms != null) json.put("ms", ms)
        json.put("v", BuildConfig.VERSION_NAME)
        f.appendText(json.toString() + "\n")
    }

    /** Wartet kurz, bis alles bisher Gemeldete geschrieben ist (vor einem gewollten Prozessende). */
    fun leeren(ms: Long = 1_500) {
        runCatching { schreiber.submit {}.get(ms, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    fun aktion(ereignis: String, details: String = "") = schreibe(Art.AKTION, ereignis, details)
    fun dauer(ereignis: String, ms: Long, details: String = "") = schreibe(Art.DAUER, ereignis, details, ms)
    fun gedaechtnis(ereignis: String, details: String = "", ms: Long? = null) = schreibe(Art.GEDAECHTNIS, ereignis, details, ms)
    fun netz(ereignis: String, details: String = "") = schreibe(Art.NETZ, ereignis, details)
    fun sprache(ereignis: String, details: String = "", ms: Long? = null) = schreibe(Art.SPRACHE, ereignis, details, ms)
    fun system(ereignis: String, details: String = "") = schreibe(Art.SYSTEM, ereignis, details)
    /**
     * Schreibt den Fehler und zeigt ihn Frank zusätzlich als sichtbare Benachrichtigung ([FehlerMelder]).
     * [melden] = false nur für erwartete, sofort selbst behobene Fälle (etwa ein gelungener Wiederholversuch).
     */
    fun fehler(ereignis: String, fehler: Throwable? = null, details: String = "", melden: Boolean = true) {
        val z = System.currentTimeMillis()
        // Zeitüberschreitung, Namensauflösung oder Verbindungsabbruch ins Internet: erst anhand der Netzlage einordnen ([Netzlage]).
        // Fehlt das Internet oder ist es instabil, ist das eine Netzunterbrechung (Art „netz“, keine Meldung), kein Jarvis-Fehler.
        // Anmelde-, Rechte-, Programm- und Heimnetzfehler gehen unverändert den bisherigen Weg.
        if (fehler != null && Netzlage.bereit && runCatching { NetzEinordnung.internetTransport(fehler) }.getOrDefault(false)) {
            Netzlage.einordnen(ereignis, fehler, details, z) { zusatz -> fehlerEintragen(ereignis, fehler, listOf(details, zusatz).filter { it.isNotEmpty() }.joinToString(" | "), melden, z) }
            return
        }
        fehlerEintragen(ereignis, fehler, details, melden, z)
    }

    /**
     * Wie [fehler], aber die Benachrichtigung baut der Aufrufer selbst ([melde] mit dem Netzlage-Zusatz, etwa mit Vorrang und Stimme).
     * Ein Transportfehler ins Internet wird vorher eingeordnet: Netzunterbrechung = nur Logbuch, sonst Eintrag und [melde].
     */
    fun fehlerEingeordnet(ereignis: String, fehler: Throwable, details: String = "", melde: (zusatz: String) -> Unit) {
        val z = System.currentTimeMillis()
        val weiter = { zusatz: String ->
            fehlerEintragen(ereignis, fehler, listOf(details, zusatz).filter { it.isNotEmpty() }.joinToString(" | "), melden = false, z = z)
            melde(zusatz)
        }
        if (Netzlage.bereit && runCatching { NetzEinordnung.internetTransport(fehler) }.getOrDefault(false)) Netzlage.einordnen(ereignis, fehler, details, z, weiter)
        else weiter("")
    }

    private fun fehlerEintragen(ereignis: String, fehler: Throwable?, details: String, melden: Boolean, z: Long) {
        schreibe(Art.FEHLER, ereignis, listOfNotNull(details.takeIf { it.isNotEmpty() }, fehler?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" + (it.stackTrace.firstOrNull()?.let { s -> " @ $s" } ?: "") }).joinToString(" | "), zeit = z)
        if (melden) FehlerMelder.melde(ereignis, listOfNotNull(fehler?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }, details.takeIf { it.isNotEmpty() }).joinToString(" | ").ifEmpty { ereignis },
            stelle = fehler?.let { runCatching { FehlerAuftrag.stelle(it) }.getOrNull() }, zeit = z)
    }

    /** Misst die Dauer eines Blocks und schreibt sie als Art „dauer“. */
    inline fun <T> messe(ereignis: String, details: String = "", block: () -> T): T {
        val beginn = System.currentTimeMillis()
        try { return block() } finally { dauer(ereignis, System.currentTimeMillis() - beginn, details) }
    }

    /**
     * Die letzten [hoechstens] Fehler mit genau dem Ereignis [ereignis] aus heute und gestern (für den Reparaturauftrag), älteste zuerst.
     * [praefix] = true: jedes Ereignis, das mit [ereignis] beginnt (etwa alle „Brücke Geniale Ideen…“ für die Einrichtungsreparatur).
     */
    fun letzteFehler(ereignis: String, hoechstens: Int, praefix: Boolean = false): List<String> {
        val treffer = ArrayDeque<String>()
        val ab = LocalDate.now().minusDays(1)
        dateien().filter { runCatching { !LocalDate.parse(it.name.take(10)).isBefore(ab) }.getOrDefault(false) }.take(2).reversed().forEach { f ->
            runCatching {
                f.useLines { zeilen ->
                    zeilen.forEach { roh ->
                        if (!roh.contains("\"fehler\"")) return@forEach
                        val j = runCatching { JSONObject(roh) }.getOrNull() ?: return@forEach
                        if (j.optString("k") != "fehler" || (if (praefix) !j.optString("e").startsWith(ereignis) else j.optString("e") != ereignis.take(200))) return@forEach
                        treffer.addLast(j.optString("z") + " " + j.optString("e") + j.optString("d").takeIf { it.isNotEmpty() }?.let { ": $it" }.orEmpty())
                        if (treffer.size > hoechstens) treffer.removeFirst()
                    }
                }
            }
        }
        return treffer.toList()
    }

    /**
     * Was das Logbuch rund um [zeit] weiß (für den Reparaturauftrag aus dem Aktivitätsprotokoll): die Zeile des Fehlers selbst (eins der [ereignisse]), die
     * Jarvis-Version von damals und die Einträge zwei Minuten davor bis 30 Sekunden danach. Leer, wenn der Tag nicht mehr aufbewahrt ist.
     */
    data class Umfeld(val version: String?, val fehlerzeile: String?, val zeilen: List<String>)

    fun umfeld(zeit: Long, ereignisse: Set<String>, hoechstens: Int = 25): Umfeld {
        fun text(ms: Long) = ZEIT.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
        val von = text(zeit - 120_000); val bis = text(zeit + 30_000)
        val fehlerVon = text(zeit - 1_000); val fehlerBis = text(zeit + 5_000)
        var version: String? = null
        var fehlerzeile: String? = null
        val davor = ArrayDeque<String>()
        val danach = ArrayList<String>()
        val mitte = text(zeit)
        dateien().filter { it.name.take(10) in setOf(von.take(10), bis.take(10)) }.sortedBy { it.name }.forEach { f ->
            runCatching {
                f.useLines { zeilen ->
                    zeilen.forEach { roh ->
                        // Erst die Zeit als Text vergleichen (gleiches Format sortiert richtig): Nur wenige Zeilen eines großen Tages werden zerlegt.
                        val z = roh.substringAfter("\"z\":\"", "").take(von.length)
                        if (z < von || z > bis) return@forEach
                        val j = runCatching { JSONObject(roh) }.getOrNull() ?: return@forEach
                        val zeile = z + " [" + j.optString("k") + "] " + j.optString("e") + j.optString("d").takeIf { it.isNotEmpty() }?.let { ": $it" }.orEmpty()
                        if (z <= mitte || version == null) version = j.optString("v").takeIf { it.isNotEmpty() } ?: version
                        if (fehlerzeile == null && j.optString("k") == "fehler" && ereignisse.any { it.take(200) == j.optString("e") } && z in fehlerVon..fehlerBis) { fehlerzeile = zeile; return@forEach }
                        if (z <= mitte) { davor.addLast(zeile); if (davor.size > hoechstens) davor.removeFirst() } else if (danach.size < hoechstens / 3) danach += zeile
                    }
                }
            }
        }
        return Umfeld(version, fehlerzeile, davor + danach)
    }

    /** Alle Tagesdateien, neueste zuerst. */
    fun dateien(): List<File> = ordner?.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().sortedByDescending { it.name }

    /**
     * Ein lesbarer Auszug für das Werkzeug logbuch_lesen und die Oberfläche: Zusammenfassung (Anzahl je Art, häufigste
     * Fehler, langsamste Abläufe im Schnitt) und die neuesten passenden Einträge.
     */
    fun auszug(tage: Int = 2, art: String? = null, suche: String? = null, hoechstens: Int = 80): String {
        val grenze = LocalDate.now().minusDays((tage - 1).coerceAtLeast(0).toLong())
        // Speicherschonend gestreamt: Jede Zeile wird gelesen, gezählt und gleich wieder vergessen. Im Speicher bleiben nur
        // die Zählungen und höchstens [hoechstens] passende Einträge, auch bei 14 Tagen zu je bis zu 6 MB.
        var anzahl = 0
        val jeArt = HashMap<String, Int>()
        val fehlerZahl = HashMap<String, Int>()
        val dauern = HashMap<String, LongArray>() // Summe, höchster Wert, Anzahl
        val treffer = ArrayDeque<JSONObject>()
        // Älteste Tage zuerst, damit am Ende die neuesten Treffer übrig bleiben.
        dateien().filter { runCatching { !LocalDate.parse(it.name.take(10)).isBefore(grenze) }.getOrDefault(false) }.reversed().forEach { f ->
            runCatching {
                f.useLines { zeilen ->
                    zeilen.forEach { roh ->
                        val j = runCatching { JSONObject(roh) }.getOrNull() ?: return@forEach
                        anzahl++
                        val k = j.optString("k")
                        val e = j.optString("e")
                        jeArt[k] = (jeArt[k] ?: 0) + 1
                        if (k == "fehler") fehlerZahl[e] = (fehlerZahl[e] ?: 0) + 1
                        if (j.has("ms")) dauern.getOrPut(e) { LongArray(3) }.let { d -> val ms = j.optLong("ms"); d[0] += ms; if (ms > d[1]) d[1] = ms; d[2]++ }
                        if (hoechstens > 0 && (art.isNullOrBlank() || k == art) && (suche.isNullOrBlank() || roh.contains(suche, ignoreCase = true))) {
                            treffer.addLast(j)
                            if (treffer.size > hoechstens) treffer.removeFirst()
                        }
                    }
                }
            }
        }
        if (anzahl == 0) return "Das Logbuch der letzten $tage Tage ist leer."
        return buildString {
            append("LOGBUCH der letzten ").append(tage).append(" Tage: ").append(anzahl).append(" Einträge (")
            append(jeArt.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key} ${it.value}" }).append(").\n")
            val fehler = fehlerZahl.entries.sortedByDescending { it.value }.take(8)
            if (fehler.isNotEmpty()) append("Häufigste Fehler: ").append(fehler.joinToString("; ") { "${it.key} (${it.value}×)" }).append(".\n")
            val langsam = dauern.entries.sortedByDescending { it.value[0].toDouble() / it.value[2] }.take(10)
            if (langsam.isNotEmpty()) append("Langsamste Abläufe (Schnitt / höchster Wert / Anzahl): ")
                .append(langsam.joinToString("; ") { (e, d) -> "$e ${d[0] / d[2]} ms / ${d[1]} ms / ${d[2]}×" }).append(".\n")
            append("\nNeueste Einträge").append(if (!art.isNullOrBlank()) " der Art $art" else "").append(if (!suche.isNullOrBlank()) " mit „$suche“" else "").append(":\n")
            treffer.reversed().forEach { j ->
                append(j.optString("z")).append(" [").append(j.optString("k")).append("] ").append(j.optString("e"))
                if (j.has("ms")) append(" (").append(j.optLong("ms")).append(" ms)")
                j.optString("d").takeIf { it.isNotEmpty() }?.let { append(": ").append(it.replace('\n', ' ').take(300)) }
                append('\n')
            }
        }.trim()
    }

    /** Alle Tage zu einer Datei zusammengefasst, zum Teilen oder Herunterladen. */
    fun export(context: Context): File {
        val ziel = File(context.cacheDir, "jarvis-logbuch-${LocalDate.now()}.jsonl")
        ziel.writeText("")
        dateien().reversed().forEach { f -> runCatching { ziel.appendText(f.readText()) } }
        return ziel
    }

    private val ZEIT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS")

    /** Für Stellen, die nur eine Zeile ins Android-Log schreiben wollen und zugleich ins Logbuch. */
    fun warnung(tag: String, ereignis: String, fehler: Throwable? = null) {
        Log.w(tag, ereignis, fehler)
        fehler(ereignis, fehler)
    }

    init { Log.d(TAG, "Logbuch bereit") }
}
