package de.frank.jarvis.mentalitaet

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import de.frank.jarvis.atem.AtemSitzung
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.data.settings.SecureSettings
import de.frank.jarvis.observability.Logbuch
import de.frank.jarvis.speech.SprechText
import de.frank.jarvis.speech.Synthese
import de.frank.jarvis.speech.SyntheseAbbruch
import de.frank.jarvis.speech.SyntheseZeitlimit
import de.frank.jarvis.speech.VorleseDienst
import de.frank.jarvis.speech.VorleseZustand
import de.frank.jarvis.speech.Vorleser
import de.frank.jarvis.tts.SpeechLoudness
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/** Aktuelle Phase der Mentalität-Vorleseschleife. */
enum class MentalPhase { AUS, LAEDT, SPRICHT, PAUSE }

/** Ein einzelner Sprechschritt im Durchlauf (z. B. Satz B, Wiederholung 2 von 3). */
data class MentalSchritt(
    val satzId: Long,
    val text: String,
    val wiederholung: Int,
    val wiederholungenGesamt: Int,
)

/** Was vorgelesen wird: die Sätze eines Reiters in Reihenfolge oder alle Reiter zufällig. */
sealed class MentalModus {
    data class Reiter(val id: Long) : MentalModus()
    data object Zufall : MentalModus()
}

/** Beobachtbarer Zustand für die Oberfläche. */
data class MentalSpielStand(
    val phase: MentalPhase = MentalPhase.AUS,
    /** Modus der laufenden Session (null = keine). */
    val modus: MentalModus? = null,
    val aktiverSatzId: Long? = null,
    val wiederholung: Int = 0,
    val wiederholungenGesamt: Int = 0,
    val durchlauf: Int = 0,
    val pauseSekunden: Int = STANDARD_PAUSE_SEKUNDEN,
    val fehler: String? = null,
    /** Vom Pause-/Weiter-Knopf angehalten; die Phase bleibt dabei erhalten. */
    val pausiert: Boolean = false,
    /** Die Stimme kommt wegen Netzproblemen nicht oder nur langsam; der Satz wird wiederholt angefragt. */
    val internetProbleme: Boolean = false,
    /** Titel einer fremden Quelle (z. B. „Entscheidungen“), die über denselben Spieler vorliest; null = Mentalität selbst. */
    val fremd: String? = null,
) {
    val laeuft: Boolean get() = phase != MentalPhase.AUS
}

/**
 * Baut den geordneten Durchlaufplan von oben nach unten:
 * Zwei Sätze A (2) und B (3) ergeben [A 1/2, A 2/2, B 1/3, B 2/3, B 3/3].
 * Leere Sätze werden übersprungen; Wiederholungen liegen stets in 1..10.
 */
fun mentalitaetPlan(saetze: List<MentalSatz>): List<MentalSchritt> = buildList {
    for (satz in saetze) {
        val text = satz.text.trim()
        if (text.isEmpty()) continue
        val anzahl = satz.wiederholungen.coerceIn(MIN_WIEDERHOLUNGEN, MAX_WIEDERHOLUNGEN)
        for (w in 1..anzahl) {
            add(MentalSchritt(satz.id, text, w, anzahl))
        }
    }
}

/**
 * Zufallswiedergabe über alle Reiter: Jeder Durchlauf ist eine neue zufällige Folge aller Sätze, jeder Satz genau einmal
 * (mit seiner eigenen Wiederholungszahl direkt hintereinander). Die Folge des nächsten Durchlaufs steht schon fest, bevor
 * der aktuelle endet (damit die Vorbereitung des nächsten Satzes stimmt), und beginnt bei zwei oder mehr Sätzen nie mit
 * dem Satz, der den aktuellen beendet. Während eines Durchlaufs neu angelegte Sätze kommen hinten an, gelöschte fallen weg.
 */
internal class MentalZufall(private val zufall: java.util.Random = java.security.SecureRandom()) {
    private var folge: MutableList<Long>? = null
    private var naechste: List<Long>? = null

    private fun verfuegbar(saetze: List<MentalSatz>) = saetze.filter { it.text.isNotBlank() }

    /** Plan des laufenden Durchlaufs. */
    fun plan(saetze: List<MentalSatz>): List<MentalSchritt> {
        val da = verfuegbar(saetze)
        val nachId = da.associateBy { it.id }
        val f = folge ?: da.map { it.id }.shuffled(zufall).toMutableList().also { folge = it }
        f.retainAll { it in nachId }
        val drin = f.toHashSet()
        f.addAll(da.map { it.id }.filter { it !in drin }.shuffled(zufall))
        return mentalitaetPlan(f.map { nachId.getValue(it) })
    }

    /** Plan des nächsten Durchlaufs (bleibt gleich, solange sich die Satzmenge nicht ändert). */
    fun naechsterPlan(saetze: List<MentalSatz>): List<MentalSchritt> {
        plan(saetze)
        val da = verfuegbar(saetze)
        val nachId = da.associateBy { it.id }
        val letzte = folge?.lastOrNull()
        val n = naechste
        val gueltig = n != null && n.size == nachId.size && n.all { it in nachId } && (n.size < 2 || n.first() != letzte)
        val neu = if (gueltig) n!! else da.map { it.id }.shuffled(zufall).toMutableList().also { l ->
            if (l.size >= 2 && l[0] == letzte) {
                val j = 1 + zufall.nextInt(l.size - 1)
                l[0] = l[j].also { l[j] = l[0] }
            }
        }
        naechste = neu
        return mentalitaetPlan(neu.map { nachId.getValue(it) })
    }

    /** Der nächste Durchlauf beginnt wirklich (mit [erste] vorn, so wie er vorbereitet und gesprochen wurde). */
    fun durchlaufBeginnt(saetze: List<MentalSatz>, erste: Long) {
        naechsterPlan(saetze)
        val neu = naechste!!.toMutableList()
        if (neu.remove(erste)) neu.add(0, erste)
        folge = neu
        naechste = null
    }
}

/** Eine im Hintergrund frisch erzeugte (oder noch laufende) Ausgabe für genau einen Schritt. */
private class Vorab(val schritt: MentalSchritt) {
    /** Die erzeugte Datei, bis sie abgespielt oder beim Verwerfen gelöscht wird (auch wenn der Abbruch sie überholt). */
    val datei = AtomicReference<File?>(null)
    lateinit var ergebnis: Deferred<Result<File>>
}

/** Gleiche Ausgabe? Die Gesamtzahl der Wiederholungen ändert den gesprochenen Text nicht. */
private fun gleicheAusgabe(a: MentalSchritt, b: MentalSchritt): Boolean =
    a.satzId == b.satzId && a.wiederholung == b.wiederholung && a.text == b.text

/**
 * Bestimmt den nächsten Schritt im AKTUELLEN Plan nach dem zuletzt ausgegebenen Schritt [letzter]:
 * - Hat derselbe Satz (nach aktueller Wiederholungszahl) noch eine Wiederholung, folgt diese.
 * - Sonst folgt der Satz, der in der aktuellen Reihenfolge direkt danach steht; nach dem letzten Satz beginnt
 *   ein neuer Durchlauf.
 * - Wurde der Satz gelöscht, geht es beim nächsten noch vorhandenen Satz aus der vorherigen Reihenfolge weiter.
 * Liefert den Index im aktuellen Plan und ob dabei ein neuer Durchlauf beginnt.
 */
internal fun mentalitaetNaechster(
    plan: List<MentalSchritt>,
    letzterPlan: List<MentalSchritt>,
    letzter: MentalSchritt?,
): Pair<Int, Boolean> {
    if (letzter == null || plan.isEmpty()) return 0 to false
    val weiter = plan.indexOfFirst { it.satzId == letzter.satzId && it.wiederholung == letzter.wiederholung + 1 }
    if (weiter >= 0) return weiter to false
    val letzteStelle = plan.indexOfLast { it.satzId == letzter.satzId }
    if (letzteStelle >= 0) {
        val n = letzteStelle + 1
        return if (n >= plan.size) 0 to true else n to false
    }
    val vorhanden = plan.mapTo(HashSet()) { it.satzId }
    val alteStelle = letzterPlan.indexOfLast { it.satzId == letzter.satzId }
    for (s in letzterPlan.drop(alteStelle + 1)) {
        if (s.satzId in vorhanden) return plan.indexOfFirst { it.satzId == s.satzId } to false
    }
    return 0 to true
}

/**
 * Kern der Endlosschleife nach dem Vorbild von CortexAndroid (`startStreamingSpeech`), mit Live-Übernahme:
 * - Während ein Satz vorgelesen wird, wird die nächste Ausgabe bereits frisch im Hintergrund erzeugt.
 * - Welcher Schritt der nächste ist, wird vor jedem Schritt, während „Lädt“ und in jedem Pausentakt aus dem AKTUELLEN
 *   Plan ([planAbrufen]) neu bestimmt: neue Reihenfolge, geänderte Wiederholungszahl, geänderter oder gelöschter Satz
 *   greifen ab dem nächsten möglichen Schritt. Eine nicht mehr passende Vorbereitung wird erst verworfen, wenn die
 *   Änderung [stabilMs] lang besteht (schnelles Hin- und Herschieben am Regler kostet keine TTS-Anfragen); vor dem
 *   Abspielen entscheidet immer der aktuelle Plan.
 * - Die Pause ([pauseMsAbrufen]) wird in Takten von [pausenTaktMs] gewartet und jedes Mal neu gelesen, sodass eine
 *   verkürzte oder verlängerte Pause auch eine laufende Pause sofort anpasst. Der laufende Satz wird nie abgebrochen.
 * - Jede Datei wird genau einmal gespielt und erst DANACH (oder bei Abbruch/Verwerfen) gelöscht.
 */
internal suspend fun mentalitaetSchleife(
    plan: List<MentalSchritt> = emptyList(),
    planAbrufen: () -> List<MentalSchritt> = { plan },
    /** Plan des nächsten Durchlaufs (Zufall: neue Folge); Vorgabe = derselbe Plan wie bisher. */
    naechsterPlanAbrufen: () -> List<MentalSchritt> = planAbrufen,
    /** Ein neuer Durchlauf beginnt wirklich mit diesem Schritt (Zufall: neue Folge festschreiben). */
    durchlaufBeginnt: (MentalSchritt) -> Unit = {},
    pauseMs: Long = MentalitaetSpieler.PAUSE_MS,
    pauseMsAbrufen: () -> Long = { pauseMs },
    pausenTaktMs: Long = Long.MAX_VALUE,
    stabilMs: Long = 1_000L,
    maxFehlerInFolge: Int = 3,
    maxVersucheJeSchritt: Int = 3,
    langsamMs: Long = 8_000L,
    wiederholungMs: (Int) -> Long = { versuch -> if (versuch <= 1) 500L else minOf(8_000L, 1_000L shl (versuch - 2).coerceIn(0, 3)) },
    istNetzFehler: (Throwable) -> Boolean = { it is IOException },
    sofortUeberspringen: (Throwable) -> Boolean = { false },
    beiInternet: (Boolean) -> Unit = {},
    vorSchritt: suspend () -> Unit = {},
    vorAbspielen: suspend () -> Unit = {},
    warteWennAngehalten: suspend () -> Unit = {},
    erzeuge: suspend (String) -> File,
    spiele: suspend (File) -> Unit,
    loesche: (File) -> Unit,
    pause: suspend (Long) -> Unit = { delay(it) },
    beiStand: (MentalPhase, MentalSchritt, Int, Int, Int) -> Unit = { _, _, _, _, _ -> },
    beiFehler: (Throwable) -> Unit = {},
) {
    if (planAbrufen().isEmpty()) return
    val takt = pausenTaktMs.coerceAtLeast(1L)

    coroutineScope {
        fun starteVorab(schritt: MentalSchritt): Vorab = Vorab(schritt).also { v ->
            v.ergebnis = async(Dispatchers.IO) {
                try {
                    val datei = erzeuge(schritt.text)
                    v.datei.set(datei)
                    Result.success(datei)
                } catch (abbruch: CancellationException) {
                    throw abbruch
                } catch (fehler: Exception) {
                    Result.failure(fehler)
                }
            }
        }

        fun verwerfe(v: Vorab) {
            v.ergebnis.cancel()
            v.ergebnis.invokeOnCompletion {
                v.datei.getAndSet(null)?.let { runCatching { loesche(it) } }
            }
        }

        var letzter: MentalSchritt? = null
        var letzterPlan: List<MentalSchritt> = emptyList()
        var vorab: Vorab? = null

        // Entprellung: ein abweichendes Ziel muss [stabilMs] lang gleich bleiben, bevor neu erzeugt wird.
        var kandidat: MentalSchritt? = null
        var kandidatMs = 0L
        fun stabilGeaendert(soll: MentalSchritt, vorbereitet: MentalSchritt, vergangenMs: Long): Boolean {
            if (gleicheAusgabe(soll, vorbereitet)) {
                kandidat = null
                kandidatMs = 0L
                return false
            }
            val k = kandidat
            if (k != null && gleicheAusgabe(k, soll)) kandidatMs += vergangenMs else {
                kandidat = soll
                kandidatMs = 0L
            }
            return kandidatMs >= stabilMs
        }

        /** Nächster Schritt: Plan, Index darin und ob dabei ein neuer Durchlauf (mit dessen eigenem Plan) beginnt. */
        fun ziel(plan: List<MentalSchritt>): Triple<List<MentalSchritt>, Int, Boolean> {
            val (i, neu) = mentalitaetNaechster(plan, letzterPlan, letzter)
            if (!neu) return Triple(plan, i, false)
            val naechster = naechsterPlanAbrufen().ifEmpty { plan }
            return Triple(naechster, 0, true)
        }

        /** Hält die Vorbereitung passend zum aktuellen Plan (nach Drag-and-drop, Zahl- oder Textänderung). */
        fun vorabAbgleichen(vergangenMs: Long) {
            val aktuell = planAbrufen()
            if (aktuell.isEmpty()) return
            val soll = ziel(aktuell).let { (p, i, _) -> p[i] }
            val v = vorab
            if (v != null && !stabilGeaendert(soll, v.schritt, vergangenMs)) return
            v?.let(::verwerfe)
            vorab = starteVorab(soll)
            kandidat = null
            kandidatMs = 0L
        }

        try {
            var fehlerInFolge = 0
            var versuche = 0
            var schrittFehler = 0
            var netzInFolge = 0
            var versuchSchritt: MentalSchritt? = null
            var durchlauf = 1
            while (isActive) {
                vorSchritt()
                val erstPlan = planAbrufen()
                if (erstPlan.isEmpty()) break
                var (aktPlan, index, neuerDurchlauf) = ziel(erstPlan)
                var schritt = aktPlan[index]

                var v = vorab
                vorab = null
                if (v != null && !gleicheAusgabe(v.schritt, schritt)) {
                    verwerfe(v)
                    v = null
                }
                if (v == null) v = starteVorab(schritt)
                // Bis zum Abholen als Vorbereitung vermerkt, damit ein Stopp beim Laden die Datei sicher aufräumt.
                vorab = v
                kandidat = null
                kandidatMs = 0L
                // „Lädt“ nur, solange die Ausgabe noch nicht fertig bereitliegt; Änderungen greifen auch hier noch.
                var ladenGezeigt = false
                var geladenMs = 0L
                while (!v!!.ergebnis.isCompleted) {
                    // Angehalten zählt nicht als langsames Netz.
                    warteWennAngehalten()
                    if (!ladenGezeigt) {
                        ladenGezeigt = true
                        val dl = if (neuerDurchlauf) durchlauf + 1 else durchlauf
                        beiStand(MentalPhase.LAEDT, schritt, dl, index, aktPlan.size)
                    }
                    withTimeoutOrNull(takt) { v!!.ergebnis.join() }
                    if (v!!.ergebnis.isCompleted) break
                    geladenMs += takt
                    // Dauert die Vorbereitung ungewöhnlich lange, ist meist das Netz schuld: sichtbar machen, weiter warten.
                    if (geladenMs >= langsamMs) beiInternet(true)
                    val neuPlan = planAbrufen()
                    if (neuPlan.isEmpty()) continue
                    val (p2, i2, n2) = ziel(neuPlan)
                    if (stabilGeaendert(p2[i2], v!!.schritt, takt)) {
                        verwerfe(v!!)
                        aktPlan = p2
                        index = i2
                        neuerDurchlauf = n2
                        schritt = p2[i2]
                        v = starteVorab(schritt)
                        vorab = v
                        kandidat = null
                        kandidatMs = 0L
                        ladenGezeigt = false
                        geladenMs = 0L
                    }
                }
                val ergebnis = v!!.ergebnis.await()
                vorab = null

                val datei = ergebnis.getOrNull()
                if (versuchSchritt == null || !gleicheAusgabe(versuchSchritt!!, schritt)) {
                    versuchSchritt = schritt
                    versuche = 0
                    schrittFehler = 0
                    netzInFolge = 0
                }
                if (datei == null) {
                    // Nicht erzeugt: denselben Schritt erneut anfragen statt ihn zu überspringen. Die Pause verlängert sich
                    // dadurch von selbst (die eingestellte Grundpause bleibt unverändert). Netzfehler werden ohne Grenze
                    // wiederholt; andere Fehler höchstens [maxVersucheJeSchritt]-mal, dann wird nur dieser Schritt übersprungen.
                    val grund = ergebnis.exceptionOrNull()
                    if (grund is CancellationException) throw grund
                    if (grund is SyntheseAbbruch) throw grund
                    if (grund != null) beiFehler(grund)
                    val netz = grund != null && istNetzFehler(grund)
                    if (netz) {
                        netzInFolge++
                        // Ein einzelner Aussetzer wird still wiederholt; erst ab dem zweiten in Folge gibt es den Hinweis.
                        if (netzInFolge >= 2) beiInternet(true)
                    } else {
                        netzInFolge = 0
                        schrittFehler++
                    }
                    if (!netz && (schrittFehler >= maxVersucheJeSchritt || (grund != null && sofortUeberspringen(grund)))) {
                        fehlerInFolge++
                        if (fehlerInFolge >= maxFehlerInFolge) {
                            throw IllegalStateException(
                                grund?.message ?: "Die Stimme konnte nicht erzeugt werden. Prüf die Internetverbindung.", grund,
                            )
                        }
                        // Nur diesen Schritt auslassen, die Session läuft mit dem nächsten weiter.
                        if (neuerDurchlauf) {
                            durchlauf++
                            durchlaufBeginnt(schritt)
                        }
                        letzter = schritt
                        letzterPlan = aktPlan
                        versuchSchritt = null
                        continue
                    }
                    versuche++
                    beiStand(MentalPhase.LAEDT, schritt, if (neuerDurchlauf) durchlauf + 1 else durchlauf, index, aktPlan.size)
                    pause(wiederholungMs(versuche))
                    continue
                }
                versuchSchritt = null
                // Vor dem Abspielen warten (Pause-Knopf, Tonfokus); danach entscheidet erneut der aktuelle Plan,
                // damit ein während der Pause geänderter oder gelöschter Satz nicht mehr gesprochen wird.
                try {
                    vorAbspielen()
                } catch (abbruch: Throwable) {
                    runCatching { loesche(datei) }
                    throw abbruch
                }
                val nachWarten = planAbrufen()
                if (nachWarten.isNotEmpty() &&
                    !gleicheAusgabe(ziel(nachWarten).let { (p, i, _) -> p[i] }, schritt)
                ) {
                    runCatching { loesche(datei) }
                    continue
                }
                fehlerInFolge = 0
                if (neuerDurchlauf) {
                    durchlauf++
                    durchlaufBeginnt(schritt)
                }
                letzter = schritt
                letzterPlan = aktPlan
                try {
                    // Nächste Ausgabe schon während dieses Satzes frisch vorbereiten.
                    vorabAbgleichen(0L)

                    currentCoroutineContext().ensureActive()
                    beiInternet(false)
                    beiStand(MentalPhase.SPRICHT, schritt, durchlauf, index, aktPlan.size)
                    spiele(datei)
                } finally {
                    // Einmal gespielt → sofort löschen, nie erneut abspielen.
                    runCatching { loesche(datei) }
                }

                // Eingestellte Pause zwischen je zwei Ausgaben, live nachgeführt: jede Änderung der Dauer gilt sofort,
                // auch für die gerade laufende Pause (bereits gewartete Zeit zählt mit).
                vorabAbgleichen(0L)
                var gewartet = 0L
                var gezeigtMs = -1L
                while (true) {
                    val ziel = pauseMsAbrufen().coerceAtLeast(0L)
                    if (ziel != gezeigtMs) {
                        gezeigtMs = ziel
                        beiStand(MentalPhase.PAUSE, schritt, durchlauf, index, aktPlan.size)
                    }
                    val rest = ziel - gewartet
                    if (rest <= 0L) break
                    val stueck = minOf(rest, takt)
                    pause(stueck)
                    gewartet += stueck
                    vorabAbgleichen(stueck)
                }
            }
        } finally {
            vorab?.let(::verwerfe)
            vorab = null
        }
    }
}

/**
 * Vorleseschleife für „Mentalität“:
 * - Nutzt das in Jarvis standardmäßig eingestellte Vorlesemodell samt Stimme ([Synthese] ohne Sonderwahl).
 * - Liest die Sätze von oben nach unten; jeder Satz wird gemäß seiner Zahl direkt hintereinander wiederholt.
 * - Bereitet die jeweils nächste Ausgabe schon während des laufenden Satzes frisch im Hintergrund vor,
 *   hält die eingestellte Pause (Standard [PAUSE_MS], 5 Sekunden) zwischen zwei Ausgaben und spielt jede Aufnahme genau einmal.
 * - Läuft in Endlosschleife, bis [stopp] aufgerufen wird (sofortiger Abbruch in Ansage, Laden oder Pause).
 */
/**
 * Eine andere Liste (z. B. Tools → Entscheidungen), die genau wie Mentalität vorgelesen wird: gleiche Schleife, Pause, Sleep-Timer und Lautstärke.
 * [alle] liefert alle Einträge (für Zufall), [imReiter] die Einträge eines Reiters in Reihenfolge; beides live bei jedem Schritt.
 */
class Fremdquelle(val titel: String, val alle: () -> List<MentalSatz>, val imReiter: (Long) -> List<MentalSatz>)

object MentalitaetSpieler {
    const val PAUSE_MS = 5_000L
    private const val PAUSE_STUECK_MS = 50L
    private const val PAUSEN_TAKT_MS = 200L
    private const val FOKUS_PRUEF_MS = 150L
    private const val WACH_MS = 5 * 60_000L
    private const val SLEEP_TAKT_MS = 1_000L
    private const val SLEEP_TAKT_AUS_MS = 5_000L
    private const val SLEEP_AKTION = "de.frank.jarvis.MENTALITAET_SLEEP_ENDE"

    /** Schützt einen MediaPlayer vor doppeltem Freigeben bei gleichzeitigem Stopp und Abschluss. */
    private class AktiverSpieler(val mp: MediaPlayer) {
        private val geschlossen = AtomicBoolean(false)
        /** Fertig abgespielt: Ein Weiter darf ihn dann nicht noch einmal starten. */
        @Volatile var fertig = false
        fun schliessen() {
            if (!geschlossen.compareAndSet(false, true)) return
            SpeechLoudness.release(mp)
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
    }

    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val haupt = Handler(Looper.getMainLooper())
    private val laufNummer = AtomicLong(0)

    private val _stand = MutableStateFlow(MentalSpielStand())
    val stand: StateFlow<MentalSpielStand> = _stand.asStateFlow()

    val aktiv: Boolean get() = _stand.value.laeuft

    private var job: Job? = null
    /** Wacht über den Sleep-Timer der laufenden Session (eigener Takt, unabhängig von Pause und Tonfokus). */
    private var sleepJob: Job? = null

    /** Vorlesestart der laufenden Session (elapsedRealtime, zählt auch im Tiefschlaf); null = keine Session. */
    private val _startZeit = MutableStateFlow<Long?>(null)

    /** Zuletzt wirklich gesprochener Satz (ab SPRICHT); beim Laden des nächsten zeigt [MentalSpielStand.aktiverSatzId] schon auf diesen. */
    @Volatile private var zuletztGesprochenId: Long? = null

    /**
     * Satz, den Frank mit „dieser Satz“ meint: der gerade gesprochene, in der Pause danach derselbe;
     * während der nächste lädt, der zuletzt gehörte. null, wenn nichts läuft oder noch keiner gesprochen wurde.
     */
    fun gemeinterSatzId(): Long? {
        val s = _stand.value
        if (!s.laeuft) return null
        return if (s.phase == MentalPhase.LAEDT) zuletztGesprochenId else s.aktiverSatzId
    }

    /** Sleep-Dauer neu ab jetzt zählen (per Sprache „… beende nach 20 Minuten“ bei laufender oder angehaltener Session). */
    fun sleepAbJetzt() {
        if (_stand.value.laeuft) _startZeit.value = SystemClock.elapsedRealtime()
    }

    /** Ist der Sleep-Timer einer angehaltenen Session schon abgelaufen (Weiter würde sie sofort beenden)? */
    fun sleepSchonAbgelaufen(context: Context): Boolean = sleepAbgelaufen(context.applicationContext)
    val startZeit: StateFlow<Long?> = _startZeit.asStateFlow()
    private var appContext: Context? = null
    @Volatile private var syntheseInstanz: Synthese? = null
    private var aktiverSpieler: AktiverSpieler? = null

    private var fokusAnfrage: AudioFocusRequest? = null
    private var audioManager: AudioManager? = null
    private var wach: PowerManager.WakeLock? = null
    private var pausiertDurchFokus = false

    /** Vom Pause-/Weiter-Knopf angehalten (unabhängig von einer Pause durch den Tonfokus). */
    private val manuellPausiert = MutableStateFlow(false)
    @Volatile private var internetProbleme = false
    private var letzteNummer = 1
    private var letzteGesamt = 1

    /** Von der App gesetzt: läuft gerade eine Aufnahme oder ein Gespräch? Dann setzt Weiter nicht fort. */
    @Volatile var mikrofonBelegt: () -> Boolean = { false }

    /** Von der App gesetzt: denkt Jarvis gerade (Antwort entsteht)? Ein Start per Sprache wartet dann. */
    @Volatile var jarvisBeschaeftigt: () -> Boolean = { false }
    private var sprachStartJob: Job? = null
    private const val SPRACHSTART_TAKT_MS = 250L
    private const val SPRACHSTART_STILL_MS = 2_000L
    private const val SPRACHSTART_MAX_MS = 120_000L

    /**
     * Start per Sprache (Werkzeug `mentalitaet_vorlesen`): dieselbe Schleife wie der Lautsprecher-Knopf mit den gespeicherten
     * Einstellungen, aber erst wenn Jarvis' Antwort zu Ende gesprochen und das Mikrofon frei ist (2 s Ruhe, höchstens 2 Minuten warten).
     */
    fun startenNachAntwort(context: Context, modus: MentalModus) {
        val app = context.applicationContext
        sprachStartJob?.cancel()
        sprachStartJob = bereich.launch {
            val gewartet = warteBisJarvisStill()
            if (gewartet == null) {
                Logbuch.sprache("Mentalität: Start per Sprache abgebrochen", "Jarvis war nach 2 min noch nicht still")
                return@launch
            }
            // Eine (etwa vom Weckwort) angehaltene Session desselben Modus läuft an ihrer Stelle weiter, statt neu zu beginnen.
            if (aktiv && _stand.value.fremd == null && _stand.value.modus == modus) {
                if (_stand.value.pausiert) {
                    Logbuch.sprache("Mentalität: per Sprache fortgesetzt", "nach ${gewartet / 1000} s Warten")
                    fortsetzen()
                }
                return@launch
            }
            MentalitaetSpeicher.sicher(app)
            Logbuch.sprache("Mentalität: Start per Sprache", "nach ${gewartet / 1000} s Warten, modus=$modus, lautstärke=${Einstellungen.get(app).mentalitaetLautstaerke}%")
            starten(app, modus)
        }
    }

    private fun jarvisLaut(): Boolean =
        // Pausiertes Vorlesen ist still und hält den Start nicht auf.
        Vorleser.aktuell()?.istHoerbar == true || runCatching { jarvisBeschaeftigt() }.getOrDefault(true) || runCatching { mikrofonBelegt() }.getOrDefault(true)

    /**
     * Wartet, bis Jarvis' Antwort zu Ende gesprochen und das Mikrofon frei ist (2 s Ruhe); liefert die Wartezeit in ms,
     * oder null, wenn nach 2 Minuten noch gesprochen oder aufgenommen wird (dann nichts dazwischen abspielen).
     */
    private suspend fun warteBisJarvisStill(): Long? {
        val beginn = SystemClock.elapsedRealtime()
        var stillSeit = 0L
        while (SystemClock.elapsedRealtime() - beginn < SPRACHSTART_MAX_MS) {
            delay(SPRACHSTART_TAKT_MS)
            val jetzt = SystemClock.elapsedRealtime()
            if (jarvisLaut()) {
                stillSeit = 0L
            } else {
                if (stillSeit == 0L) stillSeit = jetzt
                if (jetzt - stillSeit >= SPRACHSTART_STILL_MS) return jetzt - beginn
            }
        }
        return null
    }

    /** Standardsatz der Hörprobe (Knopf „Lautstärke testen“ und Sprachbefehl). */
    const val PROBE_SATZ = "So klingt das Vorlesen deiner mentalen Sätze bei dieser Lautstärke."
    private var probeJob: Job? = null
    private var probeSpieler: AktiverSpieler? = null
    private val _probeLaeuft = MutableStateFlow(false)
    val probeLaeuft: StateFlow<Boolean> = _probeLaeuft.asStateFlow()

    private fun pegelSetzen(mp: MediaPlayer, prozent: Int) {
        val pegel = mentalitaetPegel(prozent)
        runCatching { mp.setVolume(pegel, pegel) }
    }

    /** Regler bewegt: neue Lautstärke sofort auch am gerade gespielten Satz (und an einer laufenden Hörprobe). */
    fun lautstaerkeAnwenden(prozent: Int) {
        if (Looper.myLooper() != Looper.getMainLooper()) { haupt.post { lautstaerkeAnwenden(prozent) }; return }
        aktiverSpieler?.mp?.let { pegelSetzen(it, prozent) }
        probeSpieler?.mp?.let { pegelSetzen(it, prozent) }
    }

    /**
     * Hörprobe: liest [PROBE_SATZ] einmal mit [prozent] vor, ohne den gespeicherten Wert zu ändern.
     * [nachAntwort] = per Sprache, erst nach Jarvis' Antwort. Läuft gerade das Vorlesen, gibt es keine Probe (der Regler wirkt dort direkt).
     */
    fun hoerprobe(context: Context, prozent: Int, nachAntwort: Boolean = false) {
        val app = context.applicationContext
        probeJob?.cancel()
        probeJob = bereich.launch {
            val eigen = coroutineContext[Job]
            val spieler = AktiverSpieler(MediaPlayer())
            try {
                if (nachAntwort && warteBisJarvisStill() == null) return@launch
                // Nichts über eine laufende Ansage oder Wiedergabe legen; eine pausierte Session stört nicht.
                if ((aktiv && !_stand.value.pausiert) || jarvisLaut()) {
                    Logbuch.sprache("Mentalität: Hörprobe ausgelassen", "gerade läuft eine andere Ausgabe")
                    return@launch
                }
                _probeLaeuft.value = true
                Logbuch.sprache("Mentalität: Hörprobe", "lautstärke=$prozent%")
                val datei = synthese(app).synthetisiere(PROBE_SATZ)
                withContext(Dispatchers.IO) {
                    spieler.mp.setAudioAttributes(SpeechLoudness.attributes)
                    spieler.mp.setDataSource(datei.absolutePath)
                    spieler.mp.prepare()
                }
                probeSpieler = spieler
                suspendCancellableCoroutine { fortsetzung ->
                    spieler.mp.setOnCompletionListener { if (fortsetzung.isActive) fortsetzung.resume(Unit) }
                    spieler.mp.setOnErrorListener { _, _, _ -> if (fortsetzung.isActive) fortsetzung.resume(Unit); true }
                    SpeechLoudness.boost(spieler.mp)
                    pegelSetzen(spieler.mp, prozent)
                    runCatching { spieler.mp.start() }.onFailure { if (fortsetzung.isActive) fortsetzung.resume(Unit) }
                    fortsetzung.invokeOnCancellation { spieler.schliessen() }
                }
            } catch (abbruch: CancellationException) {
                throw abbruch
            } catch (fehler: Exception) {
                Logbuch.fehler("Mentalität: Hörprobe gescheitert", fehler)
            } finally {
                spieler.schliessen()
                if (probeSpieler === spieler) probeSpieler = null
                if (probeJob === eigen) _probeLaeuft.value = false
            }
        }
    }

    private fun vorleserAktiv(): Boolean =
        Vorleser.aktuell()?.stand?.value?.zustand.let { it != null && it != VorleseZustand.AUS }

    /** Darf der Ton gerade laufen? Gemeinsames Tor für Pause-Knopf und Tonfokus. */
    private fun darfSpielen() = !pausiertDurchFokus && !manuellPausiert.value

    private fun synthese(app: Context): Synthese =
        syntheseInstanz ?: synchronized(this) {
            syntheseInstanz ?: Synthese(app, SecureSettings.get(app)).also { syntheseInstanz = it }
        }

    /**
     * Startet die Vorleseschleife: [MentalModus.Reiter] liest nur die Sätze dieses Reiters in ihrer Reihenfolge,
     * [MentalModus.Zufall] alle Sätze aller Reiter in zufälligen Durchläufen ([MentalZufall]).
     * Ohne Sätze startet keine Wiedergabe.
     */
    fun starten(context: Context, modus: MentalModus, fremd: Fremdquelle? = null) {
        // Die Schleife liest live aus dem Speicher: Änderungen greifen ab dem nächsten Schritt, nie Sätze anderer Reiter.
        val zufall = MentalZufall()
        var planQuelle: List<MentalSatz>? = null
        var reiterQuelle: List<MentalReiter>? = null
        var planCache: List<MentalSchritt> = emptyList()
        fun alleSaetze(): List<MentalSatz> = fremd?.alle?.invoke() ?: MentalitaetSpeicher.stand.value
        fun saetzeFuerModus(): List<MentalSatz> = when (modus) {
            is MentalModus.Reiter -> fremd?.imReiter?.invoke(modus.id) ?: saetzeImReiter(MentalitaetSpeicher.stand.value, MentalitaetSpeicher.reiter.value, modus.id)
            MentalModus.Zufall -> alleSaetze()
        }
        val titel = fremd?.titel ?: "Mentalität"
        fun planJetzt(): List<MentalSchritt> {
            val quelle = alleSaetze()
            val reiter = MentalitaetSpeicher.reiter.value
            // Reihenfolge-Modus: nur neu bauen, wenn sich Liste oder Reiter wirklich geändert haben (Pausentakt alle 200 ms).
            if (fremd == null && modus is MentalModus.Reiter && quelle === planQuelle && reiter === reiterQuelle) return planCache
            planQuelle = quelle
            reiterQuelle = reiter
            planCache = if (modus == MentalModus.Zufall) zufall.plan(quelle) else mentalitaetPlan(saetzeFuerModus())
            return planCache
        }
        val plan = planJetzt()
        if (plan.isEmpty()) return

        val app = context.applicationContext
        appContext = app
        probeJob?.cancel()
        stoppIntern(fehler = null, dienstBeenden = false)
        manuellPausiert.value = false
        internetProbleme = false
        letzteNummer = 1
        letzteGesamt = plan.size

        // Andere laufende Sprachausgaben in Jarvis beenden, damit sich nichts überlagert.
        runCatching { Vorleser.aktuell()?.stopp(dienstBeenden = false) }
        if (AtemSitzung.offen) runCatching { AtemSitzung.beenden() }

        val einstellungen = Einstellungen.get(app)
        var aktuellePauseSekunden = einstellungen.mentalitaetPauseSekunden
        val meinLauf = laufNummer.incrementAndGet()
        val erster = plan.first()
        _stand.value = MentalSpielStand(
            phase = MentalPhase.LAEDT,
            modus = modus,
            aktiverSatzId = erster.satzId,
            wiederholung = erster.wiederholung,
            wiederholungenGesamt = erster.wiederholungenGesamt,
            durchlauf = 1,
            pauseSekunden = aktuellePauseSekunden,
            fremd = fremd?.titel,
        )

        if (!fokusHolen(app)) {
            _stand.value = MentalSpielStand(fehler = "Tonfokus wurde verweigert (läuft gerade ein Anruf?).")
            dienstBeendenWennFrei(app)
            return
        }
        VorleseDienst.starten(app)
        VorleseDienst.aktualisiere(app, titel, 1, plan.size, pausiert = false)
        wachErneuern(app)
        val syn = synthese(app)
        Logbuch.sprache(
            "$titel gestartet",
            "modus=$modus, schritte=${plan.size}, pause=${aktuellePauseSekunden}s, sleep=" +
                if (einstellungen.mentalitaetSleepTimer) "${einstellungen.mentalitaetSleepMinuten}min" else "aus",
        )
        val startMs = SystemClock.elapsedRealtime()
        _startZeit.value = startMs
        sleepJob = bereich.launch { sleepWachen(app, meinLauf) }

        job = bereich.launch {
            try {
                mentalitaetSchleife(
                    // Live: jede Änderung an Liste, Reihenfolge oder Wiederholungszahl greift ab dem nächsten Schritt.
                    planAbrufen = { planJetzt() },
                    naechsterPlanAbrufen = {
                        if (modus == MentalModus.Zufall) zufall.naechsterPlan(alleSaetze()) else planJetzt()
                    },
                    durchlaufBeginnt = { schritt ->
                        if (modus == MentalModus.Zufall) {
                            zufall.durchlaufBeginnt(alleSaetze(), schritt.satzId)
                            planQuelle = null
                        }
                    },
                    pauseMsAbrufen = {
                        val sek = einstellungen.mentalitaetPauseSekunden
                        aktuellePauseSekunden = sek
                        sek * 1_000L
                    },
                    pausenTaktMs = PAUSEN_TAKT_MS,
                    vorSchritt = { wachErneuern(app) },
                    vorAbspielen = {
                        warteWennPausiert()
                        warteBeiFokusPause(meinLauf)
                    },
                    warteWennAngehalten = { warteWennPausiert() },
                    // Nur echte Verbindungsfehler gelten als Internetprobleme; ein Speicher- oder Dateifehler nicht.
                    istNetzFehler = ::istNetzFehler,
                    // Eine Stimme, die ihre Frist überschritten hat, wird nicht erneut abgewartet: nur diesen Satz auslassen.
                    sofortUeberspringen = { it is SyntheseZeitlimit },
                    erzeuge = { text -> erzeugeFrischFuerLauf(syn, bereiteTextAuf(text), meinLauf) },
                    spiele = { datei -> spieleDatei(app, datei, meinLauf) },
                    loesche = { datei -> datei.delete() },
                    // Satzpause in kleinen Stücken; angehalten zählt keine Zeit, sodass sie genau dort weiterläuft.
                    pause = { ms ->
                        var rest = ms
                        while (rest > 0L) {
                            warteWennPausiert()
                            val stueck = minOf(rest, PAUSE_STUECK_MS)
                            delay(stueck)
                            rest -= stueck
                        }
                    },
                    beiInternet = { problem ->
                        if (laufNummer.get() == meinLauf && internetProbleme != problem) {
                            internetProbleme = problem
                            if (problem) Logbuch.netz("Mentalität: Internetprobleme", "Stimme kommt nicht oder langsam, Satz wird erneut angefragt")
                            val s = _stand.value
                            if (s.laeuft) _stand.value = s.copy(internetProbleme = problem)
                        }
                    },
                    beiStand = { phase, schritt, durchlauf, schrittIndex, planGroesse ->
                        if (laufNummer.get() == meinLauf) {
                            _stand.value = MentalSpielStand(
                                phase = phase,
                                modus = modus,
                                aktiverSatzId = schritt.satzId,
                                wiederholung = schritt.wiederholung,
                                wiederholungenGesamt = schritt.wiederholungenGesamt,
                                durchlauf = durchlauf,
                                pauseSekunden = aktuellePauseSekunden,
                                pausiert = manuellPausiert.value,
                                internetProbleme = internetProbleme,
                                fremd = fremd?.titel,
                            )
                            if (phase == MentalPhase.SPRICHT) {
                                zuletztGesprochenId = schritt.satzId
                                letzteNummer = schrittIndex + 1
                                letzteGesamt = planGroesse.coerceAtLeast(schrittIndex + 1)
                                VorleseDienst.aktualisiere(
                                    app, titel, letzteNummer, letzteGesamt, pausiert = manuellPausiert.value,
                                )
                            }
                        }
                    },
                    beiFehler = { fehler -> Logbuch.fehler("Mentalität-Ausgabe wird erneut angefragt", fehler, melden = false) },
                )
            } catch (abbruch: CancellationException) {
                throw abbruch
            } catch (abbruch: SyntheseAbbruch) {
                Logbuch.fehler("Mentalität angehalten", abbruch)
                if (laufNummer.get() == meinLauf) {
                    _stand.value = MentalSpielStand(fehler = abbruch.message)
                }
            } catch (fehler: Exception) {
                Logbuch.fehler("Mentalität fehlgeschlagen", fehler)
                if (laufNummer.get() == meinLauf) {
                    _stand.value = MentalSpielStand(
                        fehler = fehler.message ?: "Das Vorlesen wurde unerwartet beendet.",
                    )
                }
            } finally {
                if (laufNummer.get() == meinLauf) {
                    sleepJob?.cancel()
                    sleepJob = null
                    _startZeit.value = null
                    sleepWeckerAbbrechen()
                    spielerBeenden()
                    fokusAbgeben()
                    wachLos()
                    if (_stand.value.laeuft) _stand.value = MentalSpielStand()
                    dienstBeendenWennFrei(app)
                }
            }
        }
    }

    /** Stoppt jede laufende Ansage, Erzeugung oder Pause sofort. */
    @JvmOverloads
    fun stopp(dienstBeenden: Boolean = true) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            stoppIntern(fehler = null, dienstBeenden = dienstBeenden)
        } else {
            haupt.post { stoppIntern(fehler = null, dienstBeenden = dienstBeenden) }
        }
    }

    /**
     * Hält die laufende Session genau an der aktuellen Stelle an: mitten im Satz (der Player pausiert),
     * in der Satzpause (die Restzeit bleibt) oder beim Laden (der fertige Satz startet erst nach Weiter).
     */
    fun pausieren() {
        if (Looper.myLooper() != Looper.getMainLooper()) { haupt.post { pausieren() }; return }
        if (!aktiv || manuellPausiert.value) return
        manuellPausiert.value = true
        aktiverSpieler?.mp?.let { runCatching { if (it.isPlaying) it.pause() } }
        // Angehalten braucht die CPU nicht wach zu bleiben; Weiter holt die Sperre wieder.
        wachLos()
        _stand.value = _stand.value.copy(pausiert = true)
        // Übernimmt gerade ein anderes Vorlesen, gehört die Meldung ihm; die der Mentalität kommt nach dessen Ende zurück.
        if (!vorleserAktiv()) appContext?.let { VorleseDienst.aktualisiere(it, _stand.value.fremd ?: "Mentalität", letzteNummer, letzteGesamt, pausiert = true) }
        Logbuch.sprache("Mentalität pausiert", "phase=${_stand.value.phase}")
    }

    /** Setzt dieselbe Session an der pausierten Stelle fort. */
    fun fortsetzen() {
        if (Looper.myLooper() != Looper.getMainLooper()) { haupt.post { fortsetzen() }; return }
        if (!aktiv || !manuellPausiert.value) return
        val app = appContext
        // Ist der Sleep-Timer in der Pause abgelaufen, endet die Session statt kurz weiterzulaufen.
        if (app != null && sleepAbgelaufen(app)) {
            Logbuch.sprache("Mentalität: Sleep-Timer abgelaufen", "beim Weiter")
            stoppIntern(fehler = null, dienstBeenden = true)
            return
        }
        // Läuft eine Aufnahme oder ein Gespräch, spräche die Mentalität ins Mikrofon: erst danach weiter.
        if (runCatching { mikrofonBelegt() }.getOrDefault(false)) {
            _stand.value = _stand.value.copy(fehler = "Erst die Aufnahme beenden, dann geht es weiter.")
            return
        }
        // Hat in der Pause eine andere Ausgabe den Tonfokus übernommen, wird er zuerst neu geholt; erst wenn das klappt,
        // weichen die anderen Ausgaben (sonst wäre z. B. die Atemübung umsonst beendet).
        if (app != null && (fokusAnfrage == null || pausiertDurchFokus)) {
            pausiertDurchFokus = false
            if (!fokusHolen(app)) {
                _stand.value = _stand.value.copy(fehler = "Tonfokus wurde verweigert (läuft gerade ein Anruf?).")
                return
            }
        }
        // Während der Pause gestartete Ausgaben anderer Funktionen beenden (samt ihrem Tonfokus), damit sich nichts überlagert.
        runCatching { Vorleser.aktuell()?.takeIf { it.stand.value.zustand != VorleseZustand.AUS }?.stopp() }
        if (AtemSitzung.offen) runCatching { AtemSitzung.beenden() }
        manuellPausiert.value = false
        app?.let { wachErneuern(it) }
        if (!pausiertDurchFokus) {
            aktiverSpieler?.takeIf { !it.fertig }?.mp?.let { runCatching { if (!it.isPlaying) it.start() } }
        }
        _stand.value = _stand.value.copy(pausiert = false)
        app?.let { VorleseDienst.aktualisiere(it, _stand.value.fremd ?: "Mentalität", letzteNummer, letzteGesamt, pausiert = false) }
        Logbuch.sprache("Mentalität fortgesetzt", "phase=${_stand.value.phase}")
    }

    /**
     * Eine andere Jarvis-Funktion (Diktat, Vorlesen, Atemübung, Gespräch) braucht Ton oder Mikrofon:
     * Die Mentalität wird nur angehalten, nie beendet. Dieselbe Session bleibt mit ihrer Stelle erhalten
     * und läuft erst nach Weiter dort fort.
     */
    fun zurueckstellen() {
        if (Looper.myLooper() != Looper.getMainLooper()) { haupt.post { zurueckstellen() }; return }
        probeJob?.cancel()
        if (aktiv) pausieren()
    }

    /** Zeigt die Meldung der pausierten Session wieder, nachdem ein anderes Vorlesen den gemeinsamen Dienst räumen wollte. */
    fun meldungZeigen() {
        val app = appContext ?: return
        if (aktiv) VorleseDienst.aktualisiere(app, _stand.value.fremd ?: "Mentalität", letzteNummer, letzteGesamt, pausiert = manuellPausiert.value)
    }

    fun pauseUmschalten() {
        if (manuellPausiert.value) fortsetzen() else pausieren()
    }

    /** Netzfehler auch in der Ursachenkette (verpackt oder als Stimmen-Zeitlimit), dazu die bisherigen Arten. */
    private fun istNetzFehler(fehler: Throwable): Boolean =
        // Ein Stimmen-Zeitlimit nur ohne nutzbares Internet: Bei gutem Netz bleibt es ein Stimmenfehler (übersprungen, nicht endlos wiederholt).
        // Lief die Verbindung selbst in ihre Frist, wird der Satz wie bisher geduldig wiederholt.
        (fehler is SyntheseZeitlimit && (fehler.vomNetz || !de.frank.jarvis.observability.Netzlage.nutzbar())) ||
        // Verpackte Transportfehler nur ohne nutzbares Internet: Bei gutem Netz ist der Anbieter gestört (überspringen, nicht endlos warten).
        (fehler !is SyntheseZeitlimit && de.frank.jarvis.observability.NetzEinordnung.internetTransport(fehler) && !de.frank.jarvis.observability.Netzlage.nutzbar()) ||
        fehler is java.net.SocketException || fehler is java.net.UnknownHostException ||
            fehler is java.io.InterruptedIOException || fehler is javax.net.ssl.SSLException ||
            fehler is java.io.EOFException || fehler.javaClass.name.startsWith("okhttp3.")

    private suspend fun warteWennPausiert() {
        if (manuellPausiert.value) manuellPausiert.first { !it }
    }

    fun fehlerGelesen() {
        if (_stand.value.fehler != null) {
            _stand.value = _stand.value.copy(fehler = null)
        }
    }

    private fun stoppIntern(fehler: String?, dienstBeenden: Boolean) {
        val warAktiv = aktiv || job != null || aktiverSpieler != null || fokusAnfrage != null
        // Ein noch wartender Start per Sprache darf eine gestoppte Session nicht wieder anwerfen.
        sprachStartJob?.cancel()
        probeJob?.cancel()
        laufNummer.incrementAndGet()
        job?.cancel()
        job = null
        sleepJob?.cancel()
        sleepJob = null
        _startZeit.value = null
        zuletztGesprochenId = null
        sleepWeckerAbbrechen()
        pausiertDurchFokus = false
        manuellPausiert.value = false
        internetProbleme = false
        spielerBeenden()
        fokusAbgeben()
        wachLos()
        _stand.value = MentalSpielStand(fehler = fehler)
        if (dienstBeenden && warAktiv) {
            appContext?.let { dienstBeendenWennFrei(it) }
        }
    }

    /** Restzeit des Sleep-Timers in ms ab [startMs]; null = Timer aus. Liest Schalter und Dauer live. */
    private fun sleepRestMs(app: Context, startMs: Long): Long? {
        val e = Einstellungen.get(app)
        if (!e.mentalitaetSleepTimer) return null
        return startMs + e.mentalitaetSleepMinuten * 60_000L - SystemClock.elapsedRealtime()
    }

    private fun sleepAbgelaufen(app: Context): Boolean {
        val start = _startZeit.value ?: return false
        return (sleepRestMs(app, start) ?: return false) <= 0L
    }

    /**
     * Sleep-Timer: beendet die Session nach der eingestellten Dauer ab Vorlesestart, still (ohne Ton, ohne Fehlermeldung).
     * Prüft gegen die Echtzeit (elapsedRealtime) und stellt zusätzlich einen weckenden Alarm aufs Ende, damit die Session
     * auch endet, wenn das Handy in einer Pause gesperrt im Tiefschlaf liegt. Schalter und Dauer gelten live.
     * Wird der Timer während einer Session eingeschaltet, deren Dauer schon überschritten ist, zählt er ab dem Einschalten.
     */
    private suspend fun sleepWachen(app: Context, meinLauf: Long) {
        var warAn = Einstellungen.get(app).mentalitaetSleepTimer
        var gestelltFuer: Long? = null
        while (laufNummer.get() == meinLauf) {
            val e = Einstellungen.get(app)
            val an = e.mentalitaetSleepTimer
            val jetzt = SystemClock.elapsedRealtime()
            if (an && !warAn) {
                val bisher = _startZeit.value ?: jetzt
                if (bisher + e.mentalitaetSleepMinuten * 60_000L <= jetzt) {
                    _startZeit.value = jetzt
                    Logbuch.sprache("Mentalität: Sleep-Timer eingeschaltet", "zählt ab jetzt, ${e.mentalitaetSleepMinuten} min")
                }
            }
            warAn = an
            val start = _startZeit.value ?: return
            val ende = if (an) start + e.mentalitaetSleepMinuten * 60_000L else null
            if (ende != null && ende <= jetzt) {
                Logbuch.sprache("Mentalität: Sleep-Timer abgelaufen", "nach ${(jetzt - start) / 60_000L} min")
                stoppIntern(fehler = null, dienstBeenden = true)
                return
            }
            if (ende != gestelltFuer) {
                if (ende != null) sleepWeckerStellen(app, ende) else sleepWeckerAbbrechen()
                gestelltFuer = ende
            }
            // Aus: seltener nachsehen; an: im Sekundentakt bis zum Ende.
            delay(if (ende == null) SLEEP_TAKT_AUS_MS else minOf(ende - jetzt, SLEEP_TAKT_MS).coerceAtLeast(50L))
        }
    }

    private var sleepWecker: PendingIntent? = null
    private var sleepEmpfaenger: BroadcastReceiver? = null

    /** Weckender Alarm aufs Ende des Sleep-Timers (auch im Doze); löst denselben stillen Stopp aus. */
    private fun sleepWeckerStellen(app: Context, endeMs: Long) {
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        if (sleepEmpfaenger == null) {
            val empfaenger = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    haupt.post {
                        if (aktiv && sleepAbgelaufen(context.applicationContext)) {
                            Logbuch.sprache("Mentalität: Sleep-Timer abgelaufen", "per Alarm")
                            stoppIntern(fehler = null, dienstBeenden = true)
                        }
                    }
                }
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    app.registerReceiver(empfaenger, IntentFilter(SLEEP_AKTION), Context.RECEIVER_NOT_EXPORTED)
                } else {
                    app.registerReceiver(empfaenger, IntentFilter(SLEEP_AKTION))
                }
                sleepEmpfaenger = empfaenger
            }.onFailure { Logbuch.fehler("Mentalität: Sleep-Alarm nicht registriert", it) }
        }
        sleepWeckerAbbrechen()
        val pi = PendingIntent.getBroadcast(
            app, 0, Intent(SLEEP_AKTION).setPackage(app.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching { am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endeMs, pi) }
            .recoverCatching { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endeMs, pi) }
            .onSuccess { sleepWecker = pi }
            .onFailure { Logbuch.fehler("Mentalität: Sleep-Alarm nicht gestellt", it) }
    }

    private fun sleepWeckerAbbrechen() {
        val pi = sleepWecker ?: return
        sleepWecker = null
        runCatching { appContext?.getSystemService(AlarmManager::class.java)?.cancel(pi) }
    }

    private fun dienstBeendenWennFrei(app: Context) {
        val vorleserAktiv = Vorleser.aktuell()?.stand?.value?.zustand.let { it != null && it != VorleseZustand.AUS }
        if (!vorleserAktiv && !aktiv) VorleseDienst.beenden(app)
    }

    private fun bereiteTextAuf(roh: String): String =
        SprechText.fuerStimme(roh).ifBlank { roh.trim() }

    /** Erzeugt genau eine frische Audiodatei; verwirft sie sofort, falls der Lauf inzwischen gestoppt wurde. */
    private suspend fun erzeugeFrischFuerLauf(syn: Synthese, text: String, meinLauf: Long): File {
        // Netzfehler und abgeschnittene Antworten wiederholt die Schleife selbst (gleicher Schritt, mit Anzeige).
        val datei = syn.synthetisiere(text, wahl = null, frisch = true)
        if (laufNummer.get() != meinLauf || !currentCoroutineContext().isActive) {
            runCatching { datei.delete() }
            throw CancellationException("Mentalität-Lauf beendet")
        }
        return datei
    }

    private suspend fun warteBeiFokusPause(meinLauf: Long) {
        while (pausiertDurchFokus && laufNummer.get() == meinLauf) {
            delay(FOKUS_PRUEF_MS)
        }
    }

    /**
     * Bereitet den Player abseits des Hauptfadens vor und startet ihn anschließend atomar auf dem Hauptfaden,
     * sodass Fokus-Wechsel und Stopp nie mit `prepare()` kollidieren.
     */
    private suspend fun spieleDatei(app: Context, datei: File, meinLauf: Long) {
        // Bricht die Wiedergabe mit einem Fehler ab, wird dieselbe Datei noch einmal ganz abgespielt (sie wird erst danach gelöscht).
        for (versuch in 1..2) {
            if (spieleDateiEinmal(app, datei, meinLauf) || laufNummer.get() != meinLauf) return
            Logbuch.sprache("Mentalität-Wiedergabe wiederholt", "versuch=$versuch")
        }
    }

    /** true = vollständig abgespielt oder bewusst beendet; false = Wiedergabe vorzeitig gescheitert. */
    private suspend fun spieleDateiEinmal(app: Context, datei: File, meinLauf: Long): Boolean {
        val lokal = AktiverSpieler(MediaPlayer())
        try {
            val vorbereitet = withContext(Dispatchers.IO) {
                try {
                    lokal.mp.setAudioAttributes(SpeechLoudness.attributes)
                    lokal.mp.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK)
                    lokal.mp.setDataSource(datei.absolutePath)
                    lokal.mp.prepare()
                    true
                } catch (fehler: Exception) {
                    Logbuch.fehler("Mentalität-Wiedergabefehler", fehler)
                    false
                }
            }
            if (!vorbereitet) return false
            if (laufNummer.get() != meinLauf) return true
            warteWennPausiert()
            warteBeiFokusPause(meinLauf)
            if (laufNummer.get() != meinLauf) return true

            val dauerMs = runCatching { lokal.mp.duration }.getOrDefault(-1)
            aktiverSpieler = lokal
            return suspendCancellableCoroutine { fortsetzung ->
                lokal.mp.setOnCompletionListener {
                    lokal.fertig = true
                    val position = runCatching { it.currentPosition }.getOrDefault(-1)
                    // Manche Geräte melden nach dem Ende Position 0: das gilt nicht als vorzeitiges Ende.
                    val frueh = dauerMs > 1_000 && position in 1 until dauerMs - 500
                    if (frueh) Logbuch.sprache("Mentalität-Wiedergabe endete früh", "position=${position}ms dauer=${dauerMs}ms")
                    if (fortsetzung.isActive) fortsetzung.resume(!frueh)
                }
                lokal.mp.setOnErrorListener { _, was, extra ->
                    lokal.fertig = true
                    Logbuch.fehler("Mentalität-Wiedergabefehler", IllegalStateException("MediaPlayer what=$was extra=$extra"))
                    if (fortsetzung.isActive) fortsetzung.resume(false)
                    true
                }
                SpeechLoudness.boost(lokal.mp)
                pegelSetzen(lokal.mp, Einstellungen.get(app).mentalitaetLautstaerke)
                if (laufNummer.get() != meinLauf) {
                    if (fortsetzung.isActive) fortsetzung.resume(true)
                } else if (darfSpielen()) {
                    runCatching { lokal.mp.start() }.onFailure { fehler ->
                        Logbuch.fehler("Mentalität-Wiedergabefehler", fehler)
                        if (fortsetzung.isActive) fortsetzung.resume(false)
                    }
                }
                fortsetzung.invokeOnCancellation { lokal.schliessen() }
            }
        } finally {
            lokal.schliessen()
            if (aktiverSpieler === lokal) aktiverSpieler = null
        }
    }

    private fun spielerBeenden() {
        val s = aktiverSpieler ?: return
        aktiverSpieler = null
        s.schliessen()
    }

    private fun fokusHolen(app: Context): Boolean {
        val am = app.getSystemService(AudioManager::class.java) ?: return true
        fokusAbgeben()
        audioManager = am
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val anfrage = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(SpeechLoudness.attributes)
            .setOnAudioFocusChangeListener({ aenderung ->
                when (aenderung) {
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Unit
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        pausiertDurchFokus = true
                        aktiverSpieler?.mp?.let { runCatching { if (it.isPlaying) it.pause() } }
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        if (pausiertDurchFokus) {
                            pausiertDurchFokus = false
                            // Vom Pause-Knopf Angehaltenes bleibt angehalten.
                            if (darfSpielen()) {
                                aktiverSpieler?.takeIf { !it.fertig }?.mp?.let { runCatching { if (!it.isPlaying) it.start() } }
                            }
                        }
                    }
                    // Dauerhaft verloren (andere Ausgabe übernimmt): anhalten statt beenden; Weiter holt den Fokus neu.
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        fokusAbgeben()
                        pausiertDurchFokus = false
                        pausieren()
                    }
                }
            }, haupt)
            .build()
        fokusAnfrage = anfrage
        return when (runCatching { am.requestAudioFocus(anfrage) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)) {
            AudioManager.AUDIOFOCUS_REQUEST_FAILED -> {
                fokusAnfrage = null
                false
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                pausiertDurchFokus = true
                true
            }
            else -> true
        }
    }

    private fun fokusAbgeben() {
        val anfrage = fokusAnfrage ?: return
        fokusAnfrage = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { audioManager?.abandonAudioFocusRequest(anfrage) }
        }
    }

    private fun wachErneuern(app: Context) {
        val w = wach ?: runCatching {
            app.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:mentalitaet")
                .apply { setReferenceCounted(false) }
        }.getOrNull().also { wach = it }
        runCatching { w?.acquire(WACH_MS) }
    }

    private fun wachLos() {
        val w = wach ?: return
        wach = null
        runCatching { if (w.isHeld) w.release() }
    }
}
