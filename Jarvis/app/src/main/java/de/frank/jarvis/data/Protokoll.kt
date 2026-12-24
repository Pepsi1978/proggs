package de.frank.jarvis.data

import android.content.Context
import de.frank.jarvis.observability.Logbuch
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/** Wer etwas ausgelöst hat. */
enum class Quelle(val anzeige: String) { CHATGPT("ChatGPT"), JARVIS("Jarvis"), SYSTEM("System") }

/** [hinweis]: nicht gelungen, aber nichts ist kaputt (Rückfrage an Frank, von ihm abgebrochener Agent): kein Fehler zum Reparieren. */
data class Eintrag(val zeit: Long, val quelle: Quelle, val werkzeug: String, val text: String, val ok: Boolean, val hinweis: Boolean = false) {
    val istFehler: Boolean get() = !ok && !hinweis
}

/**
 * Was Jarvis getan hat — sichtbar im Reiter „Aktivität“, die letzten [MAX] Einträge und [MAX_FEHLER] Fehler überleben einen Neustart.
 * Jeder Eintrag geht zusätzlich ins Logbuch. Geschrieben wird auf einem eigenen Faden, gebündelt (höchstens alle
 * 300 ms der letzte Stand) und atomar: Der Aufrufer wartet nie auf die Platte, ein Abbruch hinterlässt keine halbe Datei.
 */
object Protokoll {
    private const val MAX = 200
    /** Fehler haben ihr eigenes Kontingent: Viele neuere Aktivitäten verdrängen keinen Fehler, den Frank noch bearbeiten will. */
    private const val MAX_FEHLER = 100
    private const val MAX_TEXT = 20_000
    private const val BUENDELN_MS = 300L
    private val _eintraege = MutableStateFlow<List<Eintrag>>(emptyList())
    val eintraege: StateFlow<List<Eintrag>> = _eintraege.asStateFlow()
    @Volatile private var datei: File? = null

    private val schreiber = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "jarvis-protokoll").apply { isDaemon = true } }
    private val ausstehend = AtomicBoolean(false)

    /** Liest die gespeicherten Einträge einmal ein. Synchron: Aufrufer lesen danach sofort [eintraege]. */
    @Synchronized
    fun lade(context: Context) {
        if (datei != null) return
        val f = File(context.filesDir, "protokoll.json")
        val geladen = if (!f.isFile) emptyList() else runCatching {
            val array = JSONArray(f.readText())
            (0 until array.length()).map { i ->
                array.getJSONObject(i).let {
                    Eintrag(it.optLong("z"), Quelle.entries.firstOrNull { q -> q.name == it.optString("q") } ?: Quelle.SYSTEM, it.optString("w"), it.optString("t"), it.optBoolean("ok", true), it.optBoolean("h"))
                }
            }
        }.getOrElse { fehler ->
            // Beschädigt: zur Untersuchung beiseitelegen, statt sie beim nächsten Eintrag still zu überschreiben.
            Logbuch.fehler("Protokoll: Datei beschädigt", fehler)
            runCatching { f.renameTo(File(f.parentFile, "protokoll.defekt-${System.currentTimeMillis()}.json")) }
            emptyList()
        }
        // Ein Absturz vor dem Laden liegt in einer eigenen Datei ([fehlerErgaenzen]).
        val absturz = File(context.filesDir, ABSTURZ)
        val nachgereicht = if (!absturz.isFile) emptyList() else runCatching {
            JSONObject(absturz.readText()).let { listOf(Eintrag(it.optLong("z"), Quelle.SYSTEM, it.optString("w"), it.optString("t"), ok = false)) }
        }.getOrDefault(emptyList()).also { absturz.delete() }
        // Was vor dem Laden schon gemeldet wurde, bleibt erhalten.
        _eintraege.update { schon -> begrenzt((schon + nachgereicht + geladen).sortedByDescending { it.zeit }) }
        datei = f
        if (_eintraege.value.size != geladen.size) planeSchreiben()
    }

    /**
     * [ursache]: die Ausnahme hinter einem Fehler; mit ihr ordnet [Logbuch.fehler] Netzunterbrechungen ein (keine Meldung).
     * [melden] = false, wenn derselbe Fehler schon mit Ursache gemeldet wurde (keine zweite Benachrichtigung); [ersetzt] nennt dann dessen
     * Logbuch-Ereignis, damit er nicht zweimal unter Aktivität steht. [hinweis]: siehe [Eintrag], nie eine Fehlermeldung.
     */
    fun melde(quelle: Quelle, werkzeug: String, text: String, ok: Boolean = true, ursache: Throwable? = null, melden: Boolean = true, ersetzt: String? = null, hinweis: Boolean = false) {
        // Ganzer Text für die Vollbildansicht; nur Riesenergebnisse werden begrenzt, damit 200 Einträge die Datei nicht aufblähen.
        val gespeichert = if (text.length <= MAX_TEXT) text else text.take(MAX_TEXT) + "\n\n[Beim Aufzeichnen nach $MAX_TEXT von ${text.length} Zeichen gekürzt]"
        val neu = Eintrag(System.currentTimeMillis(), quelle, werkzeug, gespeichert, ok, hinweis = hinweis && !ok)
        if (ersetzt != null) ersetzte[ersetzt] = neu.zeit
        _eintraege.update { begrenzt(mitErsatz(it, neu, ersetzt)) }
        // Spiegel ins Logbuch, gekürzt: Das Protokoll enthält nur Kurzbeschreibungen, keine Inhalte.
        val ereignis = "${quelle.anzeige}: $werkzeug"
        if (ok) Logbuch.aktion(ereignis, text.take(300)) else Logbuch.fehler(ereignis, ursache, text.take(300), melden = melden && !hinweis)
        planeSchreiben()
    }

    /** Neueste zuerst; behält die letzten [MAX] erfolgreichen und die letzten [MAX_FEHLER] fehlgeschlagenen Einträge. */
    internal fun begrenzt(liste: List<Eintrag>): List<Eintrag> {
        var gut = 0
        var fehler = 0
        return liste.filter { if (it.istFehler) fehler++ < MAX_FEHLER else gut++ < MAX }
    }

    private val ersetzte = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val ERSATZ_MS = 180_000L

    /** [neu] vorn; ein gerade erst ergänzter Eintrag [ersetzt] desselben Fehlers geht samt seinen Einzelheiten darin auf. */
    internal fun mitErsatz(liste: List<Eintrag>, neu: Eintrag, ersetzt: String?): List<Eintrag> {
        val alt = ersetzt?.let { liste.firstOrNull { e -> !e.ok && e.quelle == Quelle.SYSTEM && e.werkzeug == it && neu.zeit - e.zeit in 0..ERSATZ_MS } } ?: return listOf(neu) + liste
        return listOf(neu.copy(text = (neu.text + "\n\n" + alt.text).take(MAX_TEXT))) + liste.filterNot { it === alt }
    }

    /** Steht der Fehler [funktion] (Meldung [fehler], Zeitpunkt [zeit]) schon als eigener Eintrag im Protokoll? */
    internal fun verzeichnet(liste: List<Eintrag>, funktion: String, fehler: String, zeit: Long): Boolean {
        // Kern der Meldung ohne Ausnahmeklasse und Zusätze: Manche Stellen melden ins Logbuch und getrennt ins Protokoll.
        val kern = fehler.substringBefore(" | ").substringAfter(": ").trim().take(80)
        return liste.any { !it.ok && kotlin.math.abs(it.zeit - zeit) < 3_000 &&
            ("${it.quelle.anzeige}: ${it.werkzeug}" == funktion || it.werkzeug == funktion || (kern.length >= 12 && kern in it.text)) }
    }

    /**
     * Ein Fehler, den der FehlerMelder anzeigt, gehört ins Protokoll: Die Benachrichtigung verweist nur noch dorthin. Fehlt er dort, kommt er
     * mit seinem ursprünglichen Zeitpunkt dazu, nach kurzer Frist, weil manche Stellen erst danach selbst eintragen. [sofort] beim Absturz.
     */
    fun fehlerErgaenzen(context: Context, funktion: String, fehler: String, text: String, zeit: Long, sofort: Boolean = false) {
        fun eintragen() = _eintraege.update {
            if (verzeichnet(it, funktion, fehler, zeit) || (ersetzte[funktion] ?: 0L) - zeit in 0..ERSATZ_MS) it
            else begrenzt((it + Eintrag(zeit, Quelle.SYSTEM, funktion, text.take(MAX_TEXT), ok = false)).sortedByDescending { e -> e.zeit })
        }
        if (sofort) {
            // Vor dem Laden ist der Ort des Protokolls noch leer: [lade] übernimmt den Absturz beim nächsten Start.
            if (datei == null) runCatching { File(context.filesDir, ABSTURZ).writeText(JSONObject().put("z", zeit).put("w", funktion).put("t", text.take(MAX_TEXT)).toString()) }
            else { eintragen(); schreibe() }
            return
        }
        runCatching { schreiber.schedule(Runnable { eintragen(); planeSchreiben() }, ERGAENZEN_MS, TimeUnit.MILLISECONDS) }
    }
    private const val ERGAENZEN_MS = 1_500L
    private const val ABSTURZ = "protokoll.absturz.json"

    fun leere() {
        _eintraege.value = emptyList()
        val f = datei ?: return
        runCatching { schreiber.execute(Runnable { runCatching { f.delete() } }) }
    }

    /** Schreibt gebündelt: Mehrere Einträge kurz hintereinander ergeben einen Schreibvorgang mit dem letzten Stand. */
    private fun planeSchreiben() {
        // Vor dem Laden nicht schreiben, sonst überschriebe der leere Anfangsstand die gespeicherten Einträge.
        if (datei == null) return
        if (!ausstehend.compareAndSet(false, true)) return
        runCatching {
            schreiber.schedule(Runnable {
                ausstehend.set(false)
                schreibe()
            }, BUENDELN_MS, TimeUnit.MILLISECONDS)
        }.onFailure { ausstehend.set(false) }
    }

    @Synchronized
    private fun schreibe() {
        val f = datei ?: return
        val stand = _eintraege.value
        if (stand.isEmpty()) { runCatching { f.delete() }; return }
        runCatching {
            val json = JSONArray(stand.map { JSONObject().put("z", it.zeit).put("q", it.quelle.name).put("w", it.werkzeug).put("t", it.text).put("ok", it.ok).put("h", it.hinweis) }).toString()
            val tmp = File(f.parentFile, f.name + ".tmp")
            FileOutputStream(tmp).use { it.write(json.toByteArray()); it.fd.sync() }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }.onFailure { Logbuch.fehler("Protokoll: Schreiben fehlgeschlagen", it) }
    }
}
