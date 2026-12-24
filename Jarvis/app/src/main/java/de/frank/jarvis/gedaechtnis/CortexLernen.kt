package de.frank.jarvis.gedaechtnis

import android.content.Context
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.data.Geraet
import de.frank.jarvis.data.GespeicherteNachricht
import de.frank.jarvis.data.Gespraeche
import de.frank.jarvis.observability.Logbuch
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Was Frank mit Jarvis bespricht, landet von selbst im Langzeitgedächtnis: Ruht ein Gespräch [RUHE_MS], geht der neue Teil an den Server.
 * Dort zieht Cortex heraus, was dauerhaft über Frank gilt, und ersetzt Überholtes, statt es doppelt zu speichern
 * (`second-brain-server/librarian/gedaechtnis.py`). Das Handy schickt nur Text, das Denken übernimmt der Server.
 *
 * Nie dabei: Programmier-Sessions, Meldungen und Fehlertexte. Jedes Gerät schickt nur, was auf ihm gesprochen wurde; über den
 * Geräteabgleich Angekommenes läuft nicht durch [Gespraeche.speichern] und geht deshalb nicht doppelt raus.
 */
object CortexLernen {
    private const val RUHE_MS = 3 * 60_000L
    /** Spätestens so oft geht auch ein pausenloses Gespräch in Teilen raus. */
    private const val TEIL_ZEICHEN = 12_000
    private const val ANTWORT_ZEICHEN = 500
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wartend = ConcurrentHashMap<String, Job>()

    private fun merker(c: Context) = c.applicationContext.getSharedPreferences("cortex_lernen", Context.MODE_PRIVATE)

    /** Nach jedem Speichern eines Gesprächs: die Pause beginnt von vorn. Kostet nichts, wenn das Lernen aus ist. */
    fun gespeichert(context: Context, id: String, nachrichten: List<GespeicherteNachricht>, neuesGespraech: Boolean, programmierung: Boolean) {
        val app = context.applicationContext
        val e = Einstellungen.vorhanden() ?: return
        // Ausgeschaltet: Was jetzt gesprochen wird, geht auch nach dem Wiedereinschalten nicht raus.
        if (!e.cortexLernen) { if (!programmierung) merker(app).edit().putInt(id, nachrichten.size).apply(); wartend.remove(id)?.cancel(); return }
        if (programmierung || e.serverHost.isBlank() || nachrichten.lastOrNull()?.let { it.vonMir || it.art == "antwort" } != true) return
        val m = merker(app)
        // Ein Gespräch aus der Zeit davor: nur die letzte Runde zählt, nicht der ganze alte Verlauf.
        if (!m.contains(id)) m.edit().putInt(id, if (neuesGespraech) 0 else (nachrichten.size - 2).coerceAtLeast(0)).apply()
        val offen = nachrichten.drop(m.getInt(id, 0)).sumOf { minOf(it.text.length, TEIL_ZEICHEN) }
        wartend.put(id, bereich.launch {
            delay(if (offen >= TEIL_ZEICHEN && nachrichten.last().vonMir.not()) 2_000L else RUHE_MS)
            sende(app, id)
        })?.cancel()
    }

    /** Beim Start der App: Was vor einem Neustart nicht mehr rausging, jetzt nachholen. */
    fun nachholen(context: Context) {
        val app = context.applicationContext
        if (Einstellungen.vorhanden()?.cortexLernen != true) return
        bereich.launch {
            delay(20_000L)
            val grenze = System.currentTimeMillis() - 3 * 86_400_000L
            val alle = Gespraeche.alle(app)
            alle.filter { it.geaendert > grenze && !it.programmierung && merker(app).contains(it.id) && merker(app).getInt(it.id, 0) < it.anzahl && wartend[it.id]?.isActive != true }
                .take(10).forEach { sende(app, it.id) }
            // Merker gelöschter Gespräche wegräumen; geprüft an der Datei, nicht an der Liste von vorhin (inzwischen kann ein neues Gespräch laufen).
            merker(app).all.keys.filter { !Gespraeche.vorhanden(app, it) && wartend[it]?.isActive != true }.takeIf { it.isNotEmpty() }?.let { weg -> merker(app).edit().apply { weg.forEach { remove(it) } }.apply() }
        }
    }

    private suspend fun sende(app: Context, id: String) {
        val (sitzung, nachrichten) = Gespraeche.laden(app, id) ?: return
        if (sitzung.programmierung || Einstellungen.vorhanden()?.cortexLernen != true) return
        val ab = merker(app).getInt(id, 0).coerceAtMost(nachrichten.size)
        val neu = nachrichten.drop(ab).filter { it.text.isNotBlank() && (it.vonMir || it.art == "antwort") }
        // Eine Runde davor als Zusammenhang („Ja, genau“ versteht sonst niemand), gekennzeichnet, damit sie nicht zweimal zählt.
        val davor = nachrichten.take(ab).filter { it.text.isNotBlank() && (it.vonMir || it.art == "antwort") }.takeLast(2)
        fun zeile(n: GespeicherteNachricht) = if (n.vonMir) "FRANK: " + n.text.trim().take(TEIL_ZEICHEN) else "JARVIS: " + n.text.trim().let { if (it.length > ANTWORT_ZEICHEN) it.take(ANTWORT_ZEICHEN) + " …" else it }
        if (neu.none { it.vonMir && it.text.trim().length >= 12 }) { merker(app).edit().putInt(id, nachrichten.size).apply(); return }
        val text = (if (davor.isEmpty()) "" else "(Schon verarbeitet, nur zum Verständnis:)\n" + davor.joinToString("\n") { zeile(it) } + "\n(Neu:)\n") + neu.joinToString("\n") { zeile(it) }
        try {
            Cortex.gespraech(app, id, if (Geraet.istTablet) "Jarvis Tablet" else "Jarvis Handy", text, sitzung.geaendert, sitzung.titel)
            merker(app).edit().putInt(id, nachrichten.size).apply()
            Logbuch.gedaechtnis("Gespräch ans Langzeitgedächtnis übergeben", "${neu.size} Nachrichten, ${text.length} Zeichen")
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // Kein Netz oder Server weg: Der Merker bleibt stehen, die nächste Runde oder der nächste Start holt es nach.
            Logbuch.gedaechtnis("Gespräch noch nicht übergeben", e.message ?: e.javaClass.simpleName)
        }
    }
}
