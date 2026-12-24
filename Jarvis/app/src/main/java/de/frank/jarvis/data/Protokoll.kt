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

data class Eintrag(val zeit: Long, val quelle: Quelle, val werkzeug: String, val text: String, val ok: Boolean)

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
                    Eintrag(it.optLong("z"), Quelle.entries.firstOrNull { q -> q.name == it.optString("q") } ?: Quelle.SYSTEM, it.optString("w"), it.optString("t"), it.optBoolean("ok", true))
                }
            }
        }.getOrElse { fehler ->
            // Beschädigt: zur Untersuchung beiseitelegen, statt sie beim nächsten Eintrag still zu überschreiben.
            Logbuch.fehler("Protokoll: Datei beschädigt", fehler)
            runCatching { f.renameTo(File(f.parentFile, "protokoll.defekt-${System.currentTimeMillis()}.json")) }
            emptyList()
        }
        // Was vor dem Laden schon gemeldet wurde, bleibt erhalten.
        _eintraege.update { schon -> begrenzt((schon + geladen).sortedByDescending { it.zeit }) }
        datei = f
        if (_eintraege.value.size != geladen.size) planeSchreiben()
    }

    /**
     * [ursache]: die Ausnahme hinter einem Fehler; mit ihr ordnet [Logbuch.fehler] Netzunterbrechungen ein (keine Meldung).
     * [melden] = false, wenn derselbe Fehler schon mit Ursache gemeldet wurde (keine zweite Benachrichtigung).
     */
    fun melde(quelle: Quelle, werkzeug: String, text: String, ok: Boolean = true, ursache: Throwable? = null, melden: Boolean = true) {
        // Ganzer Text für die Vollbildansicht; nur Riesenergebnisse werden begrenzt, damit 200 Einträge die Datei nicht aufblähen.
        val gespeichert = if (text.length <= MAX_TEXT) text else text.take(MAX_TEXT) + "\n\n[Beim Aufzeichnen nach $MAX_TEXT von ${text.length} Zeichen gekürzt]"
        val neu = Eintrag(System.currentTimeMillis(), quelle, werkzeug, gespeichert, ok)
        _eintraege.update { begrenzt(listOf(neu) + it) }
        // Spiegel ins Logbuch, gekürzt: Das Protokoll enthält nur Kurzbeschreibungen, keine Inhalte.
        val ereignis = "${quelle.anzeige}: $werkzeug"
        if (ok) Logbuch.aktion(ereignis, text.take(300)) else Logbuch.fehler(ereignis, ursache, text.take(300), melden = melden)
        planeSchreiben()
    }

    /** Neueste zuerst; behält die letzten [MAX] erfolgreichen und die letzten [MAX_FEHLER] fehlgeschlagenen Einträge. */
    internal fun begrenzt(liste: List<Eintrag>): List<Eintrag> {
        var gut = 0
        var fehler = 0
        return liste.filter { if (it.ok) gut++ < MAX else fehler++ < MAX_FEHLER }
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
    fun fehlerErgaenzen(funktion: String, fehler: String, text: String, zeit: Long, sofort: Boolean = false) {
        fun eintragen() = _eintraege.update {
            if (verzeichnet(it, funktion, fehler, zeit)) it
            else begrenzt((it + Eintrag(zeit, Quelle.SYSTEM, funktion, text.take(MAX_TEXT), ok = false)).sortedByDescending { e -> e.zeit })
        }
        if (sofort) { eintragen(); schreibe(); return }
        runCatching { schreiber.schedule(Runnable { eintragen(); planeSchreiben() }, ERGAENZEN_MS, TimeUnit.MILLISECONDS) }
    }
    private const val ERGAENZEN_MS = 1_500L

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
            val json = JSONArray(stand.map { JSONObject().put("z", it.zeit).put("q", it.quelle.name).put("w", it.werkzeug).put("t", it.text).put("ok", it.ok) }).toString()
            val tmp = File(f.parentFile, f.name + ".tmp")
            FileOutputStream(tmp).use { it.write(json.toByteArray()); it.fd.sync() }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }.onFailure { Logbuch.fehler("Protokoll: Schreiben fehlgeschlagen", it) }
    }
}
