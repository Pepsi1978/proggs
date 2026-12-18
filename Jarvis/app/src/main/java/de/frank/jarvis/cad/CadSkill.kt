package de.frank.jarvis.cad

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import de.frank.jarvis.auth.CodexAuthManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Astra-Auswertungen des CAD Skills, unabhängig davon, ob sie aus der Oberfläche oder aus dem Gespräch kommen. Läuft weiter, wenn
 * der Bildschirm zugeht; das Ergebnis landet im Speicher und [stand] zählt hoch, damit offene Ansichten neu laden.
 */
object CadAuswertung {
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** Entwurf-ID → Startzeit der laufenden Auswertung. */
    val laeuft = mutableStateMapOf<String, Long>()
    val fehler = mutableStateMapOf<String, String>()
    /** Zählt bei jeder Änderung von außen (Auswertung fertig, Maß aus dem Gespräch) hoch. */
    var stand by mutableIntStateOf(0)
    private val auftraege = ConcurrentHashMap<String, Deferred<Result<Entwurf>>>()

    fun geaendert() { bereich.async { stand++ } }

    /** Startet eine Auswertung (oder liefert die schon laufende) für Entwurf [id] mit Franks [nachricht]. */
    fun starten(app: Context, auth: CodexAuthManager, id: String, nachricht: String): Deferred<Result<Entwurf>> {
        auftraege[id]?.takeIf { it.isActive }?.let { return it }
        val d = bereich.async {
            laeuft[id] = System.currentTimeMillis()
            fehler.remove(id)
            try {
                val vorher = withContext(Dispatchers.IO) { CadSpeicher.laden(app, id) } ?: error("Den Entwurf gibt es nicht mehr.")
                val jetzt = System.currentTimeMillis()
                fun mitNachricht(e: Entwurf) = if (nachricht.isBlank()) e else e.copy(verlauf = e.verlauf + Verlaufseintrag("frank", nachricht, jetzt))
                val antwort = CadExport.astraFragen(app, auth, mitNachricht(vorher), nachricht)
                // Auf den neuesten Stand anwenden: Werte, die Frank währenddessen eingetragen hat, bleiben.
                val neu = withContext(Dispatchers.IO) {
                    // In einem Zug laden, anwenden, speichern: Ein gleichzeitig angekommener Abgleich geht nicht verloren.
                    CadSpeicher.aendern(app, id) { akt ->
                        // Liegt ein Modell vom CAD Skill vor, bleibt dessen Stand als Version erhalten, bevor Astra Bauplan und Maße ersetzt.
                        val basis = if (akt.modell != null && akt.bauplan == null) akt.versionSichern("Modell vom CAD Skill, vor der Astra-Auswertung").first else akt
                        val erg = CadAstra.uebernehmen(mitNachricht(basis), antwort)
                        if (erg.planNeu && erg.entwurf.nichtAbbildbar.isBlank()) erg.entwurf.versionSichern("Astra-Auswertung").first else erg.entwurf
                    } ?: error("Den Entwurf gibt es nicht mehr.")
                }
                de.frank.jarvis.observability.Logbuch.aktion("Drucker-Skill", "Astra-Auswertung fertig")
                Result.success(neu)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                val text = "Auswertung fehlgeschlagen: " + (t.message ?: t.javaClass.simpleName)
                fehler[id] = text
                de.frank.jarvis.observability.Logbuch.fehler("Drucker-Skill", t)
                Result.failure(IllegalStateException(text, t))
            } finally {
                laeuft.remove(id)
                stand++
                auftraege.remove(id)
            }
        }
        auftraege[id] = d
        return d
    }
}

/**
 * Was der CAD Skill aus dem laufenden Gespräch braucht: die Fotos der letzten Nachrichten je Gespräch, die Fotos, die noch in der
 * Eingabeblase liegen, und den Entwurf, an dem gerade gearbeitet wird.
 */
/**
 * Wann der CAD Skill am Rechner (seine Seite oder sein Abgleich-Dienst) zuletzt die Maße eines Teils geholt oder geschickt hat.
 * Daran zeigt der Drucker-Skill, ob der automatische Abgleich gerade läuft. Nur im Speicher: Nach einem App-Start gilt „noch nichts gehört“.
 */
object DruckerKontakt {
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val zuletzt = mutableStateMapOf<String, Long>()
    /** Innerhalb dieser Zeit seit dem letzten Abruf gilt der Abgleich als laufend (die Gegenseite fragt alle zehn Sekunden, in Ruhe bis alle zwei Minuten). */
    const val FRISCH_MS = 150_000L

    fun melden(ids: Collection<String>) { val jetzt = System.currentTimeMillis(); bereich.async { ids.forEach { zuletzt[it] = jetzt } } }
    fun laeuft(id: String, jetzt: Long = System.currentTimeMillis()): Boolean = zuletzt[id]?.let { jetzt - it < FRISCH_MS } == true
}

object CadSitzung {
    private val bilder = ConcurrentHashMap<String, List<String>>()
    @Volatile var letzteSitzung: String? = null
    /** Bilder, die in der Eingabeblase liegen (noch nicht gesendet), und wie sie dort entfernt werden. */
    @Volatile var offeneBilder: () -> List<File> = { emptyList() }
    @Volatile var offeneEntfernen: (List<File>) -> Unit = {}

    /** Merkt sich die Bilder einer gesendeten Nachricht im Gespräch [sitzung] (höchstens die letzten 12). */
    fun runde(sitzung: String?, anhaenge: List<File>) {
        if (sitzung == null) return
        letzteSitzung = sitzung
        if (anhaenge.isEmpty()) return
        bilder[sitzung] = ((bilder[sitzung] ?: emptyList()) + anhaenge.map { it.path }).distinct().takeLast(12)
    }

    fun bilderImGespraech(): List<File> = letzteSitzung?.let { bilder[it] }.orEmpty().map { File(it) }.filter { it.isFile }

    fun aktuell(c: Context): String? = c.getSharedPreferences("cad_skill", Context.MODE_PRIVATE).getString("aktuell", null)
        ?.takeIf { CadSpeicher.ordner(c, it).isDirectory }

    fun setzeAktuell(c: Context, id: String) { c.getSharedPreferences("cad_skill", Context.MODE_PRIVATE).edit().putString("aktuell", id).apply() }
}
