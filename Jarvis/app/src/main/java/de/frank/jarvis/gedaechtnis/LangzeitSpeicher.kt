package de.frank.jarvis.gedaechtnis

import android.content.Context
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.observability.Logbuch
import de.frank.jarvis.speech.GespraechsFokus
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Der ganze Bestand des Langzeitgedächtnisses auf dem Gerät: Die Ansicht „Einträge“ ist damit sofort da, sucht und filtert ohne Netz und
 * zeigt ihn auch, wenn der Server gerade nicht antwortet (dann mit seinem Stand). Quelle bleibt Cortex, hier ändert niemand etwas.
 *
 * Aufgefrischt wird im Hintergrund nach dem Start, beim Öffnen, alle paar Sekunden bei offener Ansicht und nach jeder Änderung. Hat sich nichts
 * geändert, kostet das eine Anfrage von wenigen Millisekunden (Marke). Während eines Sprachgesprächs ruht der Hintergrund.
 */
object LangzeitSpeicher {
    /** Ein Eintrag. [angelegt] und [geaendert] (letzte inhaltliche Änderung) in Millisekunden, [klein]: Titel, Kategorien und Text klein geschrieben, für die Suche. */
    data class Zeile(val id: String, val titel: String, val kategorien: List<String>, val angelegt: Long, val geaendert: Long, val aenderungen: Int, val text: String, val klein: String) {
        val auszug: String get() = text.take(260).replace(LEER, " ")
    }

    /** [zeit]: wann der Server das zuletzt bestätigt hat. */
    data class Bestand(val marke: String, val zeilen: List<Zeile>, val zeit: Long)

    private val LEER = Regex("\\s+")
    private val _bestand = MutableStateFlow<Bestand?>(null)
    val bestand: StateFlow<Bestand?> = _bestand.asStateFlow()
    private val _fehler = MutableStateFlow("")
    /** Warum der letzte Abruf scheiterte; leer = er gelang. */
    val fehler: StateFlow<String> = _fehler.asStateFlow()

    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sperre = Mutex()

    private fun datei(c: Context) = File(c.applicationContext.filesDir, "cortex_bestand.json")

    private fun ms(iso: String): Long = runCatching { java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrDefault(0L)

    private fun aus(j: JSONObject, zeit: Long): Bestand {
        val a = j.getJSONArray("eintraege")
        val zeilen = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { e ->
            val k = e.optJSONArray("kategorien")?.let { l -> (0 until l.length()).map { l.optString(it) } }.orEmpty()
            val titel = e.optString("titel"); val text = e.optString("text")
            Zeile(e.optString("id"), titel, k, ms(e.optString("angelegt")), ms(e.optString("geaendert")), e.optInt("aenderungen"), text, "$titel ${k.joinToString(" ")} $text".lowercase())
        }.distinctBy { it.id }.sortedByDescending { it.geaendert }
        return Bestand(j.optString("marke"), zeilen, zeit)
    }

    /** Beim Start der App: erst die gespeicherte Fassung in den Speicher, dann mit etwas Abstand und nie in ein Sprachgespräch hinein auffrischen. */
    fun starten(context: Context) {
        val app = context.applicationContext
        bereich.launch {
            laden(app)
            delay(20_000)
            while (GespraechsFokus.sprachmodus || GespraechsFokus.aufnahme) delay(5_000)
            val e = Einstellungen.vorhanden() ?: return@launch
            if (e.cortexAn && e.serverHost.isNotBlank()) runCatching { auffrischen(app) }
        }
    }

    private suspend fun laden(app: Context) = sperre.withLock {
        if (_bestand.value != null) return@withLock
        val f = datei(app).takeIf { it.isFile } ?: return@withLock
        runCatching { _bestand.value = aus(JSONObject(f.readText()), f.lastModified()) }.onFailure { f.delete() }
    }

    /** Holt den Bestand, wenn er sich geändert hat. true = die Anzeige stimmt mit dem Server überein. */
    suspend fun auffrischen(context: Context): Boolean = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        laden(app)
        sperre.withLock {
            try {
                val alt = _bestand.value
                val j = Cortex.bestand(app, alt?.marke.orEmpty())
                val jetzt = System.currentTimeMillis()
                if (j == null) _bestand.value = alt?.copy(zeit = jetzt)
                else {
                    _bestand.value = aus(j, jetzt)
                    val f = datei(app); val neu = File(f.path + ".neu")
                    runCatching { neu.writeText(j.toString()); if (!neu.renameTo(f)) neu.delete() }
                    Logbuch.gedaechtnis("Langzeitgedächtnis aufgefrischt", "${_bestand.value?.zeilen?.size} Einträge")
                }
                _fehler.value = ""
                true
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _fehler.value = if (e is Cortex.AusgangOffen) "Der Server antwortet nicht rechtzeitig" else e.message ?: "keine Verbindung"
                false
            }
        }
    }

    /** Die Ansicht ist gerade zu sehen; dann erscheinen Änderungen auch während eines Sprachgesprächs sofort. */
    @Volatile var ansichtOffen = false

    /** Nach einer Änderung von diesem Gerät oder über das Plugin: ohne zu warten auffrischen. Im Sprachgespräch holt es erst das nächste Öffnen nach. */
    fun geaendert(context: Context) {
        if (!ansichtOffen && (GespraechsFokus.sprachmodus || GespraechsFokus.aufnahme)) return
        bereich.launch { auffrischen(context) }
    }
}
