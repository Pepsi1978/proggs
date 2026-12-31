package de.frank.jarvis.speech

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.PowerManager
import de.frank.jarvis.data.settings.SecureSettings
import de.frank.jarvis.meldung.Meldungsarten
import de.frank.jarvis.observability.IdeenLog
import de.frank.jarvis.observability.Logbuch
import de.frank.jarvis.tts.SpeechLoudness
import de.frank.jarvis.tts.TtsManager
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Was der Lautsprecher-Knopf gerade anzeigt (Baustein D 4.4). */
enum class VorleseZustand { AUS, LAEDT, SPRICHT, PAUSIERT }

data class VorleseStand(
    val zustand: VorleseZustand = VorleseZustand.AUS,
    /** Kennung dessen, was gerade gelesen wird — damit nur der richtige Knopf leuchtet. */
    val quelle: String? = null,
    val titel: String = "",
    val absatzNummer: Int = 0,
    val absaetzeGesamt: Int = 0,
    /** Der Wortlaut des laufenden Absatzes — die Anzeige hebt ihn hervor (N.7). */
    val absatzText: String = "",
    val fehler: String? = null,
)

/**
 * Die Absatz-Pipeline aus Baustein D 4.2.
 *
 * Ein Absatz ist eine Vorlese-Einheit. Während Absatz *n* läuft, sind *n+1* und *n+2* bereits
 * beim Sprachdienst in Arbeit, sodass der nächste Ton ohne Loch anschliesst. Zwischen zwei
 * Absätzen liegt bei langen Texten rund eine Sekunde Atem, bei Gesprächsantworten weniger.
 * Der erste Absatz wird nach seinem ersten Satz geteilt, damit der erste Ton früh kommt.
 */
class Vorleser(
    context: Context,
    private val settings: SecureSettings,
) {
    private val appContext = context.applicationContext
    private val synthese = Synthese(appContext, settings)
    private val ttsManager = TtsManager(appContext)
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _stand = MutableStateFlow(VorleseStand())
    val stand: StateFlow<VorleseStand> = _stand.asStateFlow()

    /** Ein Einschub spricht oder kommt gleich: Dann ist Jarvis zu hören, obwohl der Stand „pausiert“ zeigt. */
    private val _einschubLaeuft = MutableStateFlow(false)

    /** Jarvis' Stimme ist zu hören oder kommt gleich. Angehaltenes Vorlesen ist still und kann das Weckwort nicht selbst auslösen. */
    val hoerbar: Flow<Boolean> = combine(_stand, _einschubLaeuft) { s, einschub -> istHoerbar(s.zustand, einschub) }
    val istHoerbar: Boolean get() = istHoerbar(_stand.value.zustand, _einschubLaeuft.value)
    /** Von Hand pausiert und wirklich still (kein Telefonat, keine Rückfrage): Es darf einer späten Antwort Platz machen ([weichen]). */
    val stillPausiert: Boolean get() = _stand.value.zustand == VorleseZustand.PAUSIERT && pausiert && !unterbrochen && !pausiertDurchFokus && !_einschubLaeuft.value

    private fun istHoerbar(zustand: VorleseZustand, einschub: Boolean) = when (zustand) {
        VorleseZustand.AUS -> false
        VorleseZustand.PAUSIERT -> einschub
        VorleseZustand.LAEDT, VorleseZustand.SPRICHT -> true
    }

    private var laufenderJob: Job? = null

    /**
     * Zaehlt jeden Vorlese-Auftrag durch. Beim Wechsel auf eine andere Idee laeuft das
     * Aufraeumen des alten Auftrags erst, wenn der neue schon spricht — ohne diese Nummer
     * riss es dem neuen Lauf den Tonfokus, die Zwischendateien und den Dienst wieder weg.
     */
    private val laufNummer = java.util.concurrent.atomic.AtomicLong(0)
    private var spieler: MediaPlayer? = null
    private var fokusAnfrage: AudioFocusRequest? = null
    /** Kennzeichen der gültigen Anfrage: Meldungen an eine abgelöste zählen nicht. */
    private var fokusKennung: Any? = null
    /** Den gehaltenen Fokus hat ein Einschub geholt, nicht das Vorlesen. Nur auf dem Hauptfaden. */
    private var fokusVomEinschub = false

    /** Wurde wegen eines Anrufs pausiert — danach wird von allein fortgesetzt. */
    private var pausiertDurchFokus = false

    /** Angehalten — gilt auch für den nächsten Absatz, nicht nur für den laufenden Player. */
    @Volatile private var pausiert = false
    private var zustandVorPause = VorleseZustand.SPRICHT

    /**
     * Rückfragen, für die das Vorlesen gerade steht, je mit ihrer Ablauf-Frist. Der Spieler bleibt dabei angehalten stehen und
     * die Absatz-Pipeline wartet: So geht es nach der letzten Antwort an genau derselben Stelle weiter. Nur auf dem Hauptfaden.
     */
    private val rueckfrageHalt = HashMap<String, android.app.AlarmManager.OnAlarmListener>()
    /** Ablauf jedes Halts nach der Wanduhr, damit er ein Gespräch dazwischen übersteht ([weichen]). */
    private val haltBis = HashMap<String, Long>()

    /** Die Frist nach der Wanduhr: Ein Handler bliebe im Tiefschlaf stehen, und während des Halts hält kein Player das Gerät wach. */
    private val fristWecker = appContext.getSystemService(android.app.AlarmManager::class.java)

    /** Laufende oder wartende Einschübe; solange einer spricht, läuft das Vorlesen nicht weiter. Nur auf dem Hauptfaden. */
    private var einschuebe = 0
    private val einschubLaeufe = HashSet<Job>()
    private val einschubReihe = kotlinx.coroutines.sync.Mutex()
    private val haupt = android.os.Handler(android.os.Looper.getMainLooper())

    /** Beginn der Quelle einer Rückfrage-Ansage (siehe [Ansage]). */
    private val rueckfrageQuelle = "${Meldungsarten.RUECKFRAGE.id}:"

    /** Das Vorlesen steht wegen einer Rückfrage: Ansagen laufen dann als Einschub ([einschub]) und lassen es unberührt. */
    @Volatile var unterbrochen = false
        private set

    /** Wann zuletzt ein Halt endete: Wer auf das Ende eines Vorlesens wartet, rechnet die Haltezeit nicht gegen seine Frist ([warteAufEnde]). */
    @Volatile private var letzterHaltEnde = 0L

    /** Fertig gesprochene Antworten, die während des Halts kamen: Sie folgen dem angehaltenen Text, ohne ihm Quelle und Stelle zu nehmen. */
    private class Danach(val quelle: String, val titel: String, val text: String)
    private val nachDemHalt = ArrayDeque<Danach>()

    /** Was gerade gelesen wird und bis wohin; [davor]: der noch sprechende Vorgänger, an den es sich anschließt. Nur auf dem Hauptfaden. */
    private class Lesung(val quelle: String, val titel: String, val absaetze: List<String>, val pauseMs: Long, val wahl: StimmWahl?, var davor: Lesung? = null) {
        private var absatz = 0
        fun beginnt(index: Int) { absatz = index; davor = null }
        fun rest(): List<String> = davor?.rest().orEmpty() + absaetze.drop(absatz)
    }
    private var lesung: Lesung? = null

    /** Angehaltenes Vorlesen, das einem Gespräch gewichen ist. [vonHand]: Frank hat es pausiert; sonst stand es nur wegen einer Rückfrage. */
    private class Gemerkt(val quelle: String, val lesung: Lesung, val absaetze: List<String>, val vonHand: Boolean, val fristen: HashMap<String, Long>, val danach: List<Danach>)
    private var gemerkt: Gemerkt? = null
    private var rueckkehr: Job? = null

    /** Quelle einer stehenden Ansage, die inzwischen erledigt ist ([beende]): Nach dem Halt endet sie, statt weiterzusprechen. Nur auf dem Hauptfaden. */
    private var verworfen: String? = null

    /** Der Lauf des zuletzt begonnenen Vorlesens; wer ihn sich merkt, erkennt sein wirkliches Ende, auch wenn der Stand schon etwas Angehängtem gehört ([sprichDanach]). */
    val lauf: Job? get() = laufenderJob

    /**
     * Kurzes holt den Tonfokus nur vorübergehend: Musik anderer Apps pausiert und läuft danach von selbst weiter.
     * Gesprächsantworten exklusiv (keine Hinweistöne währenddessen), lange Ablage-Texte dauerhaft.
     */
    private var fokusArt = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT

    /** Für die Messung, wie lange es bis zum ersten Ton dauert. */
    @Volatile private var laufBeginn = 0L
    @Volatile private var ersterTonGemessen = true

    /** [wahl]: eigene Stimme und eigenes Tempo nur für diesen Auftrag (Update-Ansagen), sonst wie eingestellt. */
    fun sprich(quelle: String, titel: String, rohText: String, wiederholen: Boolean = false, wahl: StimmWahl? = null) {
        if (_stand.value.quelle == quelle && _stand.value.zustand != VorleseZustand.AUS) {
            stopp()
            return
        }
        // Dasselbe noch einmal ausdrücklich gestartet: Die gemerkte alte Stelle ist damit überholt.
        if (gemerkt?.quelle == quelle) gemerkt = null
        // Beim Wechsel auf eine andere Idee bleibt der Dienst stehen und wird gleich darauf
        // nur aktualisiert. Ihn zu beenden und im selben Atemzug neu zu starten, brachte die
        // App zum Absturz (ForegroundServiceDidNotStartInTimeException).
        if (vorabQuelle != null) vorabVerdraengt = vorabQuelle
        stopp(dienstBeenden = false)
        val text = SprechText.fuerStimme(rohText)
        val absaetze = SprechText.absaetze(text)
        if (absaetze.isEmpty()) {
            _stand.value = VorleseStand(fehler = "Hier gibt es nichts zum Vorlesen.")
            return
        }
        // Eine laufende Mentalität nur anhalten, nie beenden: Sie bleibt samt Stelle erhalten.
        de.frank.jarvis.mentalitaet.MentalitaetSpieler.zurueckstellen()
        _stand.value = VorleseStand(
            zustand = VorleseZustand.LAEDT,
            quelle = quelle,
            titel = titel,
            absatzNummer = 0,
            absaetzeGesamt = absaetze.size,
        )
        // Gesprächsantworten und Ansagen: kurzer Atem und nur vorübergehender Tonfokus.
        val kurz = quelle.startsWith("gespraech:") || quelle.startsWith("abfahrt:") || quelle.startsWith("ansage:") || quelle.startsWith("agent:") || quelle == "probe"
        val pauseMs = if (kurz) KURZE_PAUSE_MS else ABSATZ_PAUSE_MS
        fokusArt = fokusArtFuer(quelle)
        val meineLesung = Lesung(quelle, titel, absaetze, pauseMs, wahl)
        lesung = meineLesung
        VorleseDienst.starten(appContext)
        IdeenLog.info(
            "Vorleser",
            "sprich",
            "Vorlesen beginnt",
            mapOf("absaetze" to absaetze.size, "chars" to text.length, "quelle" to quelle.substringBefore(':')),
        )
        laufBeginn = System.currentTimeMillis()
        ersterTonGemessen = false
        val meinLauf = laufNummer.incrementAndGet()
        starteLauf(meinLauf, text.length, absaetze.size) {
            do {
                if (synthese.kannVorausschauen(wahl)) pipelineMitVorausschau(absaetze, pauseMs, wahl, lesung = meineLesung) else reihum(absaetze, pauseMs, meineLesung)
                // Derselbe abbrechbare Auftrag bleibt samt Dienst über alle Runden aktiv.
                if (wiederholen) delay(ABSATZ_PAUSE_MS)
            } while (wiederholen)
        }
    }

    /**
     * Exklusiv nur bei Gesprächsantworten: Solange Jarvis antwortet, spielt Android keine Hinweistöne (etwa die Claude-App beim
     * Start eines Programmierauftrags); die Meldungen erscheinen trotzdem, nur stumm. Längeres (Auswertung, Agent, Ablage) nicht,
     * es soll nicht minutenlang jeden Hinweiston schlucken. Ein ablaufender Timer beendet die Antwort (Timer.abgelaufen).
     */
    private fun fokusArtFuer(quelle: String): Int = when {
        quelle.startsWith("ablage:") -> AudioManager.AUDIOFOCUS_GAIN
        quelle.startsWith("gespraech:") -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
        else -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
    }

    /**
     * Ein Gespräch beginnt und braucht Stimme und Mikrofon. Angehaltenes Vorlesen geht dabei nicht verloren: [zurueckholen] stellt
     * es danach am Anfang des angehaltenen Absatzes wieder hin. Laufendes Vorlesen endet wie bisher. Nur auf dem Hauptfaden.
     */
    fun weichen() {
        rueckkehr?.cancel()
        val l = lesung
        if (_stand.value.zustand == VorleseZustand.PAUSIERT && l != null && verworfen == null && NUR_FUER_DEN_MOMENT.none(l.quelle::startsWith)) {
            val rest = l.rest()
            if (rest.isNotEmpty()) gemerkt = Gemerkt(
                ohneNummer(l.quelle), l, rest, pausiert, HashMap(haltBis), nachDemHalt.map { Danach(ohneNummer(it.quelle), it.titel, it.text) },
            )
        }
        stopp()
    }

    /** „gespraech:3“ meint die dritte Nachricht des offenen Gesprächs; im nächsten Gespräch ist das eine andere. */
    private fun ohneNummer(quelle: String) = if (GESPRAECH_NUMMER.matches(quelle)) "gespraech:alt:${System.nanoTime()}" else quelle

    /**
     * Das Gespräch ist vorbei: Ein dafür gewichenes Vorlesen steht wieder angehalten da, sobald nichts anderes mehr spricht oder
     * zuhört. Darf jederzeit gerufen werden; ist nichts gemerkt oder läuft schon das nächste Gespräch, geschieht nichts bzw. wird gewartet.
     */
    fun zurueckholen() {
        haupt.post {
            if (gemerkt == null) return@post
            rueckkehr?.cancel()
            rueckkehr = bereich.launch {
                var andereAusgabe = false
                while (true) {
                    _stand.first { it.zustand == VorleseZustand.AUS }
                    val uebung = de.frank.jarvis.atem.AtemSitzung.offen ||
                        de.frank.jarvis.mentalitaet.MentalitaetSpieler.let { it.aktiv && !it.stand.value.pausiert }
                    if (uebung) andereAusgabe = true
                    // Zwischen dem ersten Satz einer Antwort und ihrem Rest steht der Zustand kurz auf „aus“ ([vorabQuelle]). In der
                    // Denkpause eines Gesprächs ist das Mikrofon frei, das Gespräch läuft aber noch.
                    val gespraech = de.frank.jarvis.weckwort.Weckwort.belegt.value || GespraechsFokus.sprachmodus || GespraechsFokus.aufnahme
                    if (vorabQuelle == null && !gespraech && !uebung) break
                    delay(RUECKKEHR_PRUEF_MS)
                }
                val g = gemerkt ?: return@launch
                gemerkt = null
                // Nach einer Atemübung oder Mentalität nie von selbst weitersprechen: Frank könnte längst schlafen.
                stelleWiederHin(g, vonHand = g.vonHand || andereAusgabe)
            }
        }
    }

    private fun stelleWiederHin(g: Gemerkt, vonHand: Boolean) {
        val l = Lesung(g.quelle, g.lesung.titel, g.absaetze, g.lesung.pauseMs, g.lesung.wahl)
        lesung = l
        pausiert = vonHand
        unterbrochen = !vonHand
        zustandVorPause = VorleseZustand.LAEDT
        _stand.value = VorleseStand(
            zustand = VorleseZustand.PAUSIERT, quelle = l.quelle, titel = l.titel, absatzNummer = 1,
            absaetzeGesamt = l.absaetze.size, absatzText = l.absaetze.first(), fehler = _stand.value.fehler,
        )
        fokusArt = fokusArtFuer(l.quelle)
        nachDemHalt.addAll(g.danach)
        VorleseDienst.starten(appContext)
        VorleseDienst.aktualisiere(appContext, l.titel, 1, l.absaetze.size, pausiert = true)
        laufBeginn = System.currentTimeMillis()
        ersterTonGemessen = true
        Logbuch.sprache("Angehaltenes Vorlesen wieder da", "absaetze=${l.absaetze.size} ${if (vonHand) "pausiert" else "nach Rückfrage"}")
        starteLauf(laufNummer.incrementAndGet(), l.absaetze.sumOf { it.length }, l.absaetze.size) {
            // Erst beim Weiterlesen erzeugen: Solange es steht, wird keine Stimme auf Vorrat verbraucht.
            warteSolangePausiert()
            if (synthese.kannVorausschauen(l.wahl)) pipelineMitVorausschau(l.absaetze, l.pauseMs, l.wahl, lesung = l) else reihum(l.absaetze, l.pauseMs, l)
        }
        // Noch offene Rückfragen halten es weiter an; ist inzwischen alles beantwortet, läuft es wie nach jeder Rückfrage von selbst weiter.
        val jetzt = System.currentTimeMillis()
        g.fristen.filterValues { it > jetzt }.forEach { (kennung, bis) -> anhalten(kennung, bis / 1000) }
        haupt.post { haltNeuBewerten() }
    }

    /** Der Rahmen eines Vorlese-Laufs: Nur der jeweils jüngste Lauf setzt den Zustand und räumt auf. */
    private fun starteLauf(meinLauf: Long, zeichen: Int, absaetze: Int, arbeit: suspend () -> Unit) {
        fun meiner() = laufNummer.get() == meinLauf
        nachholenVergeblich = false
        laufenderJob = bereich.launch {
            try {
                arbeit()
                val danach = if (meiner()) nachDemHalt.removeFirstOrNull() else null
                if (danach != null) fortsetzen(danach.quelle, danach.titel, danach.text)
                // Läuft schon die Fortsetzung (fortsetzen), gehört ihr der Zustand: Ein kurzes „aus“ öffnete sonst das Mikrofon.
                else if (meiner()) _stand.value = _stand.value.copy(zustand = VorleseZustand.AUS, quelle = null)
                Logbuch.dauer("Vorlesen fertig", System.currentTimeMillis() - laufBeginn, "absaetze=$absaetze zeichen=$zeichen")
            } catch (abbruch: CancellationException) {
                throw abbruch
            } catch (fehler: SyntheseAbbruch) {
                IdeenLog.error("Vorleser", "sprich", "Pipeline angehalten", mapOf("grund" to fehler.javaClass.simpleName))
                Logbuch.fehler("Vorlesen angehalten", fehler)
                if (meiner()) _stand.value = VorleseStand(fehler = fehler.message)
            } catch (fehler: Exception) {
                IdeenLog.error("Vorleser", "sprich", "Vorlesen fehlgeschlagen", mapOf("art" to fehler.javaClass.simpleName))
                Logbuch.fehler("Vorlesen fehlgeschlagen", fehler)
                if (meiner()) _stand.value = VorleseStand(
                    fehler = fehler.message ?: "Das Vorlesen ist unterwegs abgebrochen.",
                )
            } finally {
                // Nur der jeweils juengste Lauf raeumt auf. Sonst nimmt der beendete Vorgaenger
                // dem neuen Vorlesen Tonfokus, Zwischendateien und Dienst wieder weg.
                // Kommt nach einem Vorab-Satz noch der Rest, bleiben Dienst und Fokus: Musik liefe sonst dazwischen kurz wieder an.
                if (meiner() && vorabQuelle == null) raeumeLaufAuf()
            }
        }
    }

    private fun raeumeLaufAuf() {
        gibFokusFrei()
        VorleseDienst.beenden(appContext)
        // Ein Einschub nutzt dieselbe Stimme: Seine Datei darf das Ende des Vorlesens nicht mitnehmen.
        if (einschuebe == 0) synthese.raeumeAuf()
    }

    /** Quelle und gesprochener Text des vorab gelesenen ersten Satzes; ein Stopp oder neues Vorlesen löscht die Quelle. */
    private var vorabQuelle: String? = null
    private var vorabText = ""
    /** Erst wenn der Satz wirklich zu hören war, darf er aus der ganzen Antwort wegfallen. */
    private var vorabGesprochen = false
    /** Je Vorab-Satz ein eigenes Zeichen: Eine später angehängte Meldung darf es dem wartenden Lauf nicht überschreiben. */
    @Volatile private var vorabGehoert: java.util.concurrent.atomic.AtomicBoolean? = null
    /** Fremdes Vorlesen oder eine andere App hat den Satz abgelöst, nicht Frank: Die Antwort kommt dann trotzdem. */
    private var vorabVerdraengt: String? = null
    /** Die noch sprechenden Vorgänger, während die Fortsetzung schon läuft: Ein Stopp muss alle beenden. */
    private val vorgaenger = ArrayList<Job>()

    /** Liest den ersten Satz, während das Modell noch schreibt. Nur, wenn gerade nichts anderes läuft. */
    fun sprichVorab(quelle: String, titel: String, satz: String): Boolean {
        if (_stand.value.zustand != VorleseZustand.AUS || !synthese.kannVorausschauen()) return false
        sprich(quelle, titel, satz)
        if (_stand.value.quelle != quelle) return false
        vorabQuelle = quelle
        vorabText = SprechText.fuerStimme(satz)
        vorabGesprochen = false
        vorabGehoert = java.util.concurrent.atomic.AtomicBoolean(false)
        vorabVerdraengt = null
        return true
    }

    /**
     * Die ganze Antwort ist da: liest hinter dem vorab gesprochenen Satz den Rest, ohne das Mikrofon zu öffnen. Hat Frank das
     * Vorlesen selbst beendet, bleibt es still. War der Satz noch nicht zu hören oder weicht der Text ab, kommt alles.
     */
    fun sprichNachVorab(vorab: String, quelle: String, titel: String, rohText: String) {
        if (vorabQuelle != vorab) {
            if (vorabVerdraengt == vorab) { vorabVerdraengt = null; sprich(quelle, titel, rohText) }
            return
        }
        vorabQuelle = null
        val text = SprechText.fuerStimme(rohText)
        val rest = nachVorab(text, vorabText)
        // Beginnt die Antwort wirklich mit dem Satz, läuft seine Erzeugung weiter: Abbrechen und neu anfordern kostete bis zu
        // 1,2 Sekunden bis zum ersten Ton. Kam er am Ende doch nicht zu Gehör, liest die Fortsetzung ihn nach ([fortsetzen]).
        if (rest != null && (vorabGesprochen || laufenderJob?.isActive == true)) {
            fortsetzen(quelle, titel, rest, nachholen = if (vorabGesprochen) null else vorabText, gehoert = vorabGehoert)
            return
        }
        if (!vorabGesprochen) laufenderJob?.cancel()
        fortsetzen(quelle, titel, text)
    }

    /** Für die angesagte Zustellung: der Text ohne den schon gesprochenen Satz. */
    fun ohneVorab(vorab: String, rohText: String): String {
        if (vorabQuelle != vorab) return rohText
        val rest = if (vorabGesprochen) nachVorab(SprechText.fuerStimme(rohText), vorabText)?.takeIf { it.isNotBlank() } else null
        vorabAufgeben(vorab)
        return rest ?: rohText
    }

    /** Es kommt keine Fortsetzung mehr: Dienst und Fokus nicht länger halten. */
    fun vorabAufgeben(vorab: String) {
        if (vorabQuelle != vorab) return
        vorabQuelle = null
        if (laufenderJob?.isActive != true) raeumeLaufAuf()
    }

    /** Frank hat die Frage abgebrochen: Auch der schon laufende erste Satz endet. */
    fun vorabAbbrechen(vorab: String) { if (vorabQuelle == vorab) stopp() }

    /** Liest [rohText] im Anschluss an das, was gerade läuft, ohne Lücke im Zustand und ohne es abzuschneiden. */
    fun sprichDanach(quelle: String, titel: String, rohText: String) {
        val text = SprechText.fuerStimme(rohText)
        if (unterbrochen) nachDemHalt.addLast(Danach(quelle, titel, text)) else fortsetzen(quelle, titel, text)
    }

    /** [nachholen]: Der vorab begonnene Satz, falls er beim Start noch nicht zu hören war; scheitert er, kommt er vor dem Rest noch einmal. */
    private fun fortsetzen(quelle: String, titel: String, text: String, nachholen: String? = null, gehoert: java.util.concurrent.atomic.AtomicBoolean? = null) {
        val absaetze = SprechText.absaetze(text)
        // Ohne Rest und ohne etwas nachzuholen ist nichts zu tun. Ist die Antwort nur der vorab begonnene Satz, wartet dieser Lauf trotzdem auf ihn.
        if (absaetze.isEmpty() && nachholen == null) {
            if (laufenderJob?.isActive != true) raeumeLaufAuf()
            return
        }
        val vorher = laufenderJob?.takeIf { it.isActive }
        vorgaenger.removeAll { !it.isActive }
        vorher?.let { vorgaenger += it }
        val meineLesung = Lesung(quelle, titel, absaetze, KURZE_PAUSE_MS, null, davor = lesung.takeIf { vorher != null })
        lesung = meineLesung
        val zustand = when {
            pausiert -> VorleseZustand.PAUSIERT
            unterbrochen -> VorleseZustand.PAUSIERT
            vorher != null && _stand.value.zustand == VorleseZustand.SPRICHT -> VorleseZustand.SPRICHT
            else -> VorleseZustand.LAEDT
        }
        _stand.value = _stand.value.copy(zustand = zustand, quelle = quelle, titel = titel, absaetzeGesamt = absaetze.size)
        VorleseDienst.starten(appContext)
        val meinLauf = laufNummer.incrementAndGet()
        starteLauf(meinLauf, text.length, absaetze.size) {
            // Der neue Text wird schon erzeugt, während der Vorgänger noch spricht; abgespielt wird erst danach.
            val nachholenWennNoetig: suspend () -> Unit = {
                if (nachholen != null && gehoert?.get() != true) {
                    Logbuch.sprache("Erster Satz nachgeholt", "${nachholen.length} Zeichen")
                    // Scheitert er noch einmal, kommt wenigstens der fertige Rest; nur ohne Rest bleibt der Fehler sichtbar.
                    try {
                        pipelineMitVorausschau(SprechText.absaetze(nachholen), KURZE_PAUSE_MS, null)
                    } catch (abbruch: CancellationException) {
                        throw abbruch
                    } catch (fehler: Exception) {
                        Logbuch.fehler("Erster Satz nicht nachholbar", fehler)
                        if (absaetze.isEmpty()) throw fehler
                    }
                }
            }
            when {
                absaetze.isEmpty() -> { vorher?.join(); nachholenWennNoetig() }
                synthese.kannVorausschauen(null) -> pipelineMitVorausschau(absaetze, KURZE_PAUSE_MS, null, vorher, nachholenWennNoetig, meineLesung)
                else -> { vorher?.join(); nachholenWennNoetig(); reihum(absaetze, KURZE_PAUSE_MS, meineLesung) }
            }
        }
    }

    /** Der Text hinter [anfang]; verglichen werden nur Buchstaben und Ziffern, Satzzeichen dürfen abweichen. Null, wenn er anders beginnt. */
    private fun nachVorab(text: String, anfang: String): String? {
        var i = 0
        anfang.filter(Char::isLetterOrDigit).forEach { c ->
            while (i < text.length && !text[i].isLetterOrDigit()) i++
            if (i >= text.length || text[i] != c) return null
            i++
        }
        return text.substring(i).trimStart { !it.isLetterOrDigit() && it != '"' && it != '„' }
    }

    /** Baut die Verbindung zum Sprachdienst schon während der Aufnahme auf. */
    fun vorwaermen() = synthese.vorwaermen()

    /** Ein vorausgeschickter Erzeugungsauftrag samt Text — für den Wiederholversuch. */
    private class Auftrag(val text: String, val ergebnis: Deferred<Result<List<File>>>)

    /** Alle Anbieter erzeugen vorab (Edge inzwischen auch) — hier greift die Vorausschau. */
    private suspend fun pipelineMitVorausschau(absaetze: List<String>, pauseMs: Long, wahl: StimmWahl?, vorlauf: Job? = null, nachVorlauf: (suspend () -> Unit)? = null, lesung: Lesung? = null) = coroutineScope {
        // Je Absatz ein oder (beim ersten) zwei Teile, die ohne Pause hintereinander laufen.
        val inArbeit = HashMap<Int, List<Auftrag>>()

        // Bewusst aus diesem Bereich, nicht aus dem langlebigen: So brechen die vorausgeschickten
        // Auftraege mit ab, sobald auf eine andere Idee gewechselt wird. Aus dem App-Bereich
        // heraus liefen sie weiter und schrieben in einen Ordner, den niemand mehr las.
        // Das Ergebnis kommt als Result: Ein gescheiterter Vorab-Auftrag darf den Bereich nicht
        // abbrechen und damit den gerade gesprochenen Absatz mitten im Satz abwürgen.
        fun erzeuge(teil: String): Auftrag = Auftrag(
            teil,
            // Sofort auf diesem Faden gestartet: So stellen sich die Teile in Lesereihenfolge an, und der erste Satz wartet nie hinter dem Rest.
            async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                try {
                    Result.success(synthetisiereMitTeilung(teil, wahl))
                } catch (abbruch: CancellationException) {
                    throw abbruch
                } catch (fehler: Exception) {
                    Result.failure(fehler)
                }
            },
        )

        fun beauftrage(index: Int) {
            if (index !in absaetze.indices || index in inArbeit) return
            val absatz = absaetze[index]
            // Der erste Satz geht allein voraus, damit der erste Ton nicht auf den ganzen Absatz wartet.
            val schnitt = if (index == 0) SprechText.ersterSatzSchnitt(absatz) else null
            inArbeit[index] = if (schnitt != null) {
                listOf(erzeuge(absatz.substring(0, schnitt).trim()), erzeuge(absatz.substring(schnitt).trim()))
            } else {
                listOf(erzeuge(absatz))
            }
        }
        // Absatz 0 sowie die beiden folgenden gehen sofort in Arbeit.
        (0..VORAUSSCHAU).forEach(::beauftrage)

        vorlauf?.join()
        nachVorlauf?.invoke()
        var fehlgeschlagen = 0
        absaetze.indices.forEach { index ->
            val teile = inArbeit.remove(index) ?: listOf(erzeuge(absaetze[index]))
            var angekuendigt = false
            var gesprochen = false
            teile.forEach { auftrag ->
                val dateien = hole(auftrag, wahl)
                if (!angekuendigt) {
                    angekuendigt = true
                    beauftrage(index + VORAUSSCHAU + 1)
                    lesung?.beginnt(index)
                    warteSolangePausiert()
                    _stand.value = _stand.value.copy(
                        zustand = VorleseZustand.SPRICHT,
                        absatzNummer = index + 1,
                        absatzText = absaetze[index],
                    )
                    VorleseDienst.aktualisiere(
                        appContext,
                        _stand.value.titel,
                        index + 1,
                        absaetze.size,
                        pausiert = false,
                    )
                }
                dateien.forEach { datei ->
                    warteSolangePausiert()
                    spieleDatei(datei)
                    datei.delete()
                    gesprochen = true
                }
            }
            if (!gesprochen) fehlgeschlagen++
            if (index < absaetze.lastIndex) delay(pauseMs)
        }
        // Kam kein einziger Absatz durch, darf das nicht als stilles „fertig“ enden.
        if (fehlgeschlagen == absaetze.size) {
            // Mit Ursache: Die zentrale Einordnung erkennt so einen Netzausfall (keine Fehlermeldung) und meldet echte Stimmenfehler.
            throw IllegalStateException("Das Vorlesen kam nicht durch. Prüf die Internetverbindung.", letzterGrund)
        }
    }

    /**
     * Wartet auf einen Vorab-Auftrag. Ist er gescheitert, etwa in einem Funkloch lange vor seiner
     * Zeit, wird er jetzt einmal direkt neu versucht; scheitert auch das, wird der Teil
     * übersprungen. Nur ein Abbruch der ganzen Sitzung (Schlüssel fehlt) hält alles an.
     */
    private suspend fun hole(auftrag: Auftrag, wahl: StimmWahl?): List<File> {
        val laengstFertig = auftrag.ergebnis.isCompleted
        val erstes = auftrag.ergebnis.await()
        erstes.getOrNull()?.let { return it }
        val grund = erstes.exceptionOrNull()
        letzterGrund = grund
        if (grund is SyntheseAbbruch) throw grund
        // Ein Zeitlimit hat schon seine volle Frist gewartet: kein zweiter Versuch, sonst stünde das
        // Vorlesen (und mit ihm das Weckwort) noch einmal so lange still.
        if (grund is SyntheseZeitlimit) {
            // Die Frist lief schon in der Vorausschau ab (Funkloch), und das Netz ist wieder da: einmal kurz nachholen. Gelingt das
            // nicht, bleibt es für dieses Vorlesen dabei, sonst wartete jeder weitere Absatz erneut.
            if (laengstFertig && grund.vomNetz && !nachholenVergeblich && de.frank.jarvis.observability.Netzlage.nutzbar()) {
                val nachgeholt = try {
                    withTimeoutOrNull(NACHHOL_FRIST_MS) { withContext(Dispatchers.IO) { synthetisiereMitTeilung(auftrag.text, wahl) } }
                } catch (abbruch: CancellationException) {
                    throw abbruch
                } catch (abbruch: SyntheseAbbruch) {
                    throw abbruch
                } catch (zweiter: Exception) {
                    letzterGrund = zweiter
                    null
                }
                if (nachgeholt != null) return nachgeholt
                nachholenVergeblich = true
            }
            IdeenLog.warn("Vorleser", "hole", "Absatz übersprungen (Zeitlimit)", mapOf("chars" to auftrag.text.length))
            Logbuch.fehler("Vorlese-Absatz übersprungen", grund, "zeichen=${auftrag.text.length}")
            return emptyList()
        }
        return try {
            withContext(Dispatchers.IO) { synthetisiereMitTeilung(auftrag.text, wahl) }
        } catch (abbruch: CancellationException) {
            throw abbruch
        } catch (abbruch: SyntheseAbbruch) {
            throw abbruch
        } catch (zweiter: Exception) {
            IdeenLog.warn(
                "Vorleser",
                "hole",
                "Absatz übersprungen",
                mapOf("art" to zweiter.javaClass.simpleName, "chars" to auftrag.text.length),
            )
            letzterGrund = zweiter
            Logbuch.fehler("Vorlese-Absatz übersprungen", zweiter, "zeichen=${auftrag.text.length}")
            emptyList()
        }
    }

    /**
     * Fällt ein Absatz beim Dienst durch, wird er halbiert und erneut geschickt
     * (Retry-Split, Baustein D 4.4). Ein reiner Netzfehler (Zeitlimit, Verbindungsabbruch) wird
     * einmal ungeteilt wiederholt. Hier wird nur erzeugt, nie abgespielt — die Vorausschau
     * läuft nebenher, und ein Abspielen von hier spräche mitten in den laufenden Absatz.
     */
    private suspend fun synthetisiereMitTeilung(absatz: String, wahl: StimmWahl?): List<File> = try {
        listOf(synthese.synthetisiere(absatz, wahl))
    } catch (zeitlimit: SyntheseZeitlimit) {
        // Weder halbieren noch wiederholen: Jeder weitere Versuch wartete erneut die volle Frist.
        throw zeitlimit
    } catch (netz: IOException) {
        IdeenLog.warn("Vorleser", "synthetisiereMitTeilung", "Netzfehler, neuer Versuch", mapOf("art" to netz.javaClass.simpleName))
        delay(NETZ_WIEDERHOLUNG_MS)
        listOf(synthese.synthetisiere(absatz, wahl))
    } catch (fehler: SyntheseFehler) {
        val mitte = absatz.length / 2
        val schnitt = absatz.lastIndexOf(' ', mitte).takeIf { it > 0 } ?: mitte
        IdeenLog.warn("Vorleser", "synthetisiereMitTeilung", "Absatz halbiert", mapOf("chars" to absatz.length))
        val ersteHaelfte = synthese.synthetisiere(absatz.substring(0, schnitt).trim(), wahl)
        // Die zweite Hälfte wird nach der ersten geholt; ein zweiter Fehlschlag zählt als echt.
        val zweiteHaelfte = try {
            synthese.synthetisiere(absatz.substring(schnitt).trim(), wahl)
        } catch (zweiter: Exception) {
            ersteHaelfte.delete()
            throw zweiter
        }
        listOf(ersteHaelfte, zweiteHaelfte)
    }

    /** Zwischen den Absätzen hält eine Pause an, bevor der nächste beginnt. */
    private suspend fun warteSolangePausiert() {
        while (pausiert || unterbrochen) delay(PAUSE_PRUEF_MS)
    }

    /** Letzte Ursache eines übersprungenen Absatzes: Ursache der Meldung, wenn gar nichts durchkam. */
    @Volatile private var letzterGrund: Throwable? = null

    /** In diesem Vorlesen scheiterte schon ein Nachholen nach einer Netzfrist ([hole]). */
    private var nachholenVergeblich = false

    /** Rückfall für Stimmen ohne Vorab-Erzeugung: Absatz für Absatz über den vorhandenen Player. */
    private suspend fun reihum(absaetze: List<String>, pauseMs: Long, lesung: Lesung) {
        // Auch hier den Tonfokus holen — sonst liest die Stimme während eines Anrufs einfach weiter.
        holeFokus()
        var fehlgeschlagen = 0
        absaetze.forEachIndexed { index, absatz ->
            lesung.beginnt(index)
            warteSolangePausiert()
            _stand.value = _stand.value.copy(
                zustand = VorleseZustand.SPRICHT,
                absatzNummer = index + 1,
                absatzText = absatz,
            )
            VorleseDienst.aktualisiere(appContext, _stand.value.titel, index + 1, absaetze.size, pausiert = false)
            suspendCancellableCoroutine { fortsetzung ->
                fortsetzung.invokeOnCancellation { ttsManager.stop() }
                ttsManager.speak(
                    text = absatz,
                    onStart = {},
                    onComplete = { if (fortsetzung.isActive) fortsetzung.resume(Unit) },
                    onError = { fehler ->
                        if (fortsetzung.isActive) {
                            (fehler as? Throwable)?.let { letzterGrund = it }
                            fehlgeschlagen++
                            fortsetzung.resume(Unit)
                            IdeenLog.warn("Vorleser", "reihum", "Absatz übersprungen", mapOf("art" to fehler.javaClass.simpleName))
                        }
                    },
                )
            }
            if (index < absaetze.lastIndex) delay(pauseMs)
        }
        // Kam kein einziger Absatz durch, darf das nicht als stilles „fertig“ enden.
        if (fehlgeschlagen == absaetze.size) {
            // Mit Ursache: Die zentrale Einordnung erkennt so einen Netzausfall (keine Fehlermeldung) und meldet echte Stimmenfehler.
            throw IllegalStateException("Das Vorlesen kam nicht durch. Prüf die Internetverbindung.", letzterGrund)
        }
    }

    private suspend fun spieleDatei(datei: File) {
        holeFokus()
        if (vorabQuelle != null) vorabGesprochen = true
        vorabGehoert?.set(true)
        if (!ersterTonGemessen) {
            ersterTonGemessen = true
            Logbuch.sprache("Erster Ton", "anbieter=${settings.ttsProvider}", System.currentTimeMillis() - laufBeginn)
            if (_stand.value.quelle?.startsWith("gespraech:") == true) de.frank.jarvis.observability.Antwortkette.ende()
        }
        spiele(datei, einschub = false)
    }

    /** [einschub]: eigener Player, der den angehaltenen des Vorlesens nicht anrührt und nicht auf dessen Pause achtet. */
    private suspend fun spiele(datei: File, einschub: Boolean) {
        // Zuerst anlegen und merken — wirft prepare(), wird der Player trotzdem freigegeben.
        val neuerPlayer = MediaPlayer()
        if (!einschub) spieler = neuerPlayer
        try {
            suspendCancellableCoroutine { fortsetzung ->
                neuerPlayer.apply {
                    setAudioAttributes(SpeechLoudness.attributes)
                    // Hält die CPU wach, solange der Ton läuft — sonst stockt es bei dunklem Bildschirm.
                    setWakeMode(appContext, PowerManager.PARTIAL_WAKE_LOCK)
                    setOnCompletionListener { if (fortsetzung.isActive) fortsetzung.resume(Unit) }
                    setOnErrorListener { _, was, extra ->
                        IdeenLog.warn(
                            "Vorleser",
                            "spieleDatei",
                            "Wiedergabefehler",
                            mapOf("was" to was, "extra" to extra),
                        )
                        if (fortsetzung.isActive) fortsetzung.resume(Unit)
                        true
                    }
                    setDataSource(datei.absolutePath)
                    prepare()
                    // Dieselbe Lautstärke wie in den Playern der Anbieter.
                    SpeechLoudness.boost(this)
                    if (einschub || (!pausiert && !unterbrochen)) start()
                }
                fortsetzung.invokeOnCancellation { runCatching { neuerPlayer.stop() } }
            }
        } finally {
            SpeechLoudness.release(neuerPlayer)
            runCatching { neuerPlayer.release() }
            if (spieler === neuerPlayer) spieler = null
        }
    }

    /**
     * Wirkt auch zwischen zwei Absätzen und im Edge-Weg, wo gerade kein eigener Player läuft:
     * Das Merkzeichen hält den nächsten Absatz an.
     */
    fun pause() {
        if (pausiert || _stand.value.zustand == VorleseZustand.AUS) return
        pausiert = true
        // Steht es schon wegen einer Rückfrage, bleibt es danach einfach angehalten.
        if (!unterbrochen) tonAnhalten()
    }

    private fun tonAnhalten() {
        zustandVorPause = _stand.value.zustand
        spieler?.let { runCatching { it.pause() } }
        ttsManager.pause()
        _stand.value = _stand.value.copy(zustand = VorleseZustand.PAUSIERT)
        VorleseDienst.aktualisiere(
            appContext,
            _stand.value.titel,
            _stand.value.absatzNummer,
            _stand.value.absaetzeGesamt,
            pausiert = true,
        )
    }

    /** Frank tippt selbst auf Weiter: Das gilt auch während einer offenen Rückfrage. */
    fun weiter() {
        if (!pausiert && !unterbrochen) return
        haltLeeren()
        if (unterbrochen || verworfen != null) pausiert = false
        if (!unterbrochen && !verworfenesBeenden()) tonFortsetzen()
    }

    private fun tonFortsetzen() {
        // War der Tonfokus verweigert (Telefonat), jetzt erneut fragen — sonst bleibt es angehalten.
        if (fokusAnfrage == null && _stand.value.zustand != VorleseZustand.AUS && !fordereFokusAn()) {
            pausiert = true
            return
        }
        pausiert = false
        spieler?.let { runCatching { it.start() } }
        ttsManager.resume()
        _stand.value = _stand.value.copy(zustand = zustandVorPause)
        VorleseDienst.aktualisiere(
            appContext,
            _stand.value.titel,
            _stand.value.absatzNummer,
            _stand.value.absaetzeGesamt,
            pausiert = false,
        )
    }

    /**
     * Eine Rückfrage ist da: Das Vorlesen steht sofort und bleibt an dieser Stelle stehen, bis alle Rückfragen, für die es
     * steht, erledigt sind ([freigeben]). [bisSekunden] = Ablauf der Rückfrage; danach läuft es von selbst weiter, damit es nie
     * ewig steht, falls ihr Ausgang nicht ankommt. Ein Live-Gespräch und die Ansage einer Rückfrage bleiben unberührt.
     */
    fun anhalten(kennung: String, bisSekunden: Long = 0L) = haupt.post {
        val stand = _stand.value
        if (stand.zustand == VorleseZustand.AUS || stand.quelle?.startsWith(rueckfrageQuelle) == true) return@post
        rueckfrageHalt.remove(kennung)?.let { fristWecker?.cancel(it) }
        val ablauf = android.app.AlarmManager.OnAlarmListener { freigeben(kennung) }
        rueckfrageHalt[kennung] = ablauf
        val rest = if (bisSekunden > 0) bisSekunden * 1000 - System.currentTimeMillis() else HALT_HOECHSTENS_MS
        val endet = System.currentTimeMillis() + rest.coerceIn(HALT_MINDESTENS_MS, HALT_HOECHSTENS_MS)
        haltBis[kennung] = endet
        fristWecker?.set(
            android.app.AlarmManager.RTC_WAKEUP,
            endet,
            "jarvis:vorlesen-halt",
            ablauf,
            haupt,
        )
        if (!unterbrochen) {
            unterbrochen = true
            if (!pausiert) tonAnhalten()
            Logbuch.sprache("Vorlesen wegen Rückfrage angehalten", "absatz=${stand.absatzNummer}/${stand.absaetzeGesamt}")
        }
    }

    /** Diese Rückfrage ist erledigt: War sie die letzte, läuft das Vorlesen an derselben Stelle weiter. */
    fun freigeben(kennung: String) = haupt.post {
        haltBis.remove(kennung)
        // Während eines Gesprächs beantwortet: Das gewichene Vorlesen muss danach nicht mehr darauf warten.
        gemerkt?.fristen?.remove(kennung)
        val frist = rueckfrageHalt.remove(kennung) ?: return@post
        fristWecker?.cancel(frist)
        haltNeuBewerten()
    }

    /** Frank hat das Rückfragen-Fenster geschlossen, ohne zu antworten: Er will jetzt nicht, das Vorlesen läuft weiter. */
    fun alleFreigeben() = haupt.post {
        gemerkt?.fristen?.clear()
        if (rueckfrageHalt.isEmpty()) return@post
        haltLeeren()
        haltNeuBewerten()
    }

    private fun haltLeeren() {
        rueckfrageHalt.values.forEach { fristWecker?.cancel(it) }
        rueckfrageHalt.clear()
        haltBis.clear()
        if (unterbrochen) letzterHaltEnde = System.currentTimeMillis()
        unterbrochen = einschuebe > 0
    }

    private fun haltNeuBewerten() {
        if (rueckfrageHalt.isNotEmpty() || einschuebe > 0) return
        val mussWeiter = !pausiert && _stand.value.zustand == VorleseZustand.PAUSIERT
        // Läuft gerade eine Aufnahme (diktierte Antwort), wartet das Vorlesen ihr Ende ab, sonst landete die Stimme in der Mitschrift.
        if (mussWeiter && GespraechsFokus.aufnahme) {
            haupt.postDelayed({ haltNeuBewerten() }, AUFNAHME_PRUEF_MS)
            return
        }
        if (unterbrochen) letzterHaltEnde = System.currentTimeMillis()
        unterbrochen = false
        if (verworfenesBeenden()) return
        // Hat Frank selbst pausiert, bleibt es pausiert. Nur ein vom Halt angehaltenes Vorlesen läuft von selbst weiter.
        if (!mussWeiter) return
        if (pausiertDurchFokus) pausiert = true else tonFortsetzen()
        if (!pausiert) Logbuch.sprache("Vorlesen nach Rückfrage fortgesetzt", "absatz=${_stand.value.absatzNummer}/${_stand.value.absaetzeGesamt}")
    }

    /**
     * Beendet nur das Vorlesen [quelle] mit seinem [lauf], etwa eine beantwortete Ansage. Unberührt bleibt, was darüber spricht (eine
     * Rückfrage, eine andere Ansage als Einschub), was nach dem Halt noch kommt und was sich dahinter angehängt hat. [stopp] beendet dagegen alles.
     */
    fun beende(quelle: String, lauf: Job?) {
        if (_stand.value.quelle != quelle) {
            // Der Stand gehört schon einer angehängten Antwort ([fortsetzen]): Nur der eigene Lauf endet, die Antwort folgt sofort.
            if (lauf != null && lauf in vorgaenger) lauf.cancel()
            return
        }
        verworfen = quelle
        // Steht es gerade, ist es nicht zu hören: Es endet mit dem Halt, sonst bräche mit ihm auch die Ansage der Rückfrage ab.
        if (!unterbrochen) verworfenesBeenden()
    }

    /** Beendet die erledigte Ansage ([beende]), statt sie fortzusetzen; wartende Antworten rücken nach. true = es gab eine. */
    private fun verworfenesBeenden(): Boolean {
        val quelle = verworfen ?: return false
        verworfen = null
        if (_stand.value.quelle != quelle) return false
        val danach = nachDemHalt.removeFirstOrNull()
        if (danach == null) {
            stopp()
            return true
        }
        laufenderJob?.cancel()
        // Der Tonfokus ist gerade weg (Telefonat): Die Antwort beginnt angehalten und läuft mit ihm von selbst los.
        if (pausiertDurchFokus) pausiert = true
        fortsetzen(danach.quelle, danach.titel, danach.text)
        return true
    }

    /** Spricht gerade eine Ansage einer dieser [arten], die eine neue abschneiden würde? Steht sie wegen einer Rückfrage, nicht: Dann läuft die neue als Einschub ([einschieben]). */
    fun sagtAn(arten: List<String>): Boolean {
        val stand = _stand.value
        return !unterbrochen && stand.zustand != VorleseZustand.AUS && arten.any { stand.quelle?.startsWith("$it:") == true }
    }

    /** Soll eine Ansage dieser [art] als Einschub laufen? Beim Halt immer; eine Rückfrage-Ansage auch nach aufgehobenem Halt, damit sie das fortgesetzte Vorlesen nicht beendet. */
    fun einschieben(art: String): Boolean {
        val stand = _stand.value
        return unterbrochen || (art == Meldungsarten.RUECKFRAGE.id && stand.zustand != VorleseZustand.AUS && stand.quelle?.startsWith(rueckfrageQuelle) != true)
    }

    /**
     * Spricht [rohText] neben dem angehaltenen Vorlesen, ohne es anzurühren: eigener Player, keine Änderung am Stand. Die Stimme
     * wird an der Warteschlange der Vorausschau vorbei erzeugt, damit die Ansage ohne Verzögerung kommt. Kehrt zurück, wenn sie
     * zu Ende oder abgebrochen ist. Mehrere Einschübe laufen nacheinander.
     */
    suspend fun einschub(rohText: String, wahl: StimmWahl? = null) {
        val lauf = withContext(Dispatchers.Main) {
            _einschubLaeuft.value = true
            // Kein Halt mehr (Frank hat das Fenster geschlossen), aber es läuft etwas: Es steht nur für diese Ansage.
            if (!unterbrochen && !pausiert && _stand.value.zustand != VorleseZustand.AUS) tonAnhalten()
            einschuebe++
            unterbrochen = true
            // Sofort gestartet: Ein Abbruch vor dem ersten Schritt ließe sonst den Zähler stehen.
            bereich.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    einschubReihe.withLock {
                        if (fokusAnfrage == null) {
                            fokusArt = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                            fokusVomEinschub = true
                        }
                        // Nur mit Tonfokus: Während eines Telefonats bleibt es still, das Vollbild der Rückfrage steht trotzdem.
                        if (!fordereFokusAn()) return@withLock
                        SprechText.absaetze(SprechText.fuerStimme(rohText)).forEach { absatz ->
                            val datei = erzeugeEinschub(absatz, wahl)
                            try { spiele(datei, einschub = true) } finally { datei.delete() }
                        }
                    }
                } catch (abbruch: CancellationException) {
                    throw abbruch
                } catch (fehler: Exception) {
                    Logbuch.fehler("Einschub beim Vorlesen", fehler)
                } finally {
                    einschubLaeufe.remove(coroutineContext[Job])
                    einschuebe--
                    haltNeuBewerten()
                    // Der Einschub hat den Fokus selbst geholt, wenn kein Vorlesen mehr da ist oder ein pausiertes keinen hielt: Sonst
                    // bliebe fremde Musik still. Weiter holt ihn neu, dann wieder in der Art des Vorlesens.
                    if (einschuebe == 0) {
                        val zustand = _stand.value.zustand
                        if (zustand == VorleseZustand.AUS || (zustand == VorleseZustand.PAUSIERT && fokusVomEinschub)) gibFokusFrei()
                        fokusVomEinschub = false
                        lesung?.let { fokusArt = fokusArtFuer(it.quelle) }
                    }
                    // Zuletzt: Läuft das Vorlesen gleich weiter, bleibt es ohne Lücke hörbar und das Weckwort springt nicht kurz an.
                    _einschubLaeuft.value = einschuebe > 0
                }
            }.also { if (it.isActive) einschubLaeufe += it }
        }
        try {
            lauf.join()
        } catch (abbruch: CancellationException) {
            // Der Einschub läuft in einem eigenen Bereich. Erst Player/Fokus aufräumen, danach darf Ansage die Lautstärke zurückstellen.
            withContext(kotlinx.coroutines.NonCancellable) { lauf.cancel(); lauf.join() }
            throw abbruch
        }
    }

    /** Ein reiner Netzfehler wird wie beim Vorlesen einmal wiederholt, sonst fehlte die Ansage still. */
    private suspend fun erzeugeEinschub(absatz: String, wahl: StimmWahl?): File = try {
        synthese.synthetisiereSofort(absatz, wahl)
    } catch (zeitlimit: SyntheseZeitlimit) {
        throw zeitlimit
    } catch (netz: IOException) {
        delay(NETZ_WIEDERHOLUNG_MS)
        synthese.synthetisiereSofort(absatz, wahl)
    }

    /** Beendet laufende Einschübe, das angehaltene Vorlesen bleibt stehen (Aufnahme beginnt, Telefonat). */
    fun einschuebeAbbrechen() = einschubLaeufe.toList().forEach { it.cancel() }

    /**
     * Wartet, bis [quelle] zu Ende gelesen oder abgelöst ist. Die Zeit eines Halts zählt nicht: Lief in der Frist einer, beginnt
     * sie neu. [jeRunde] läuft vor jeder neuen Frist. null = Frist abgelaufen.
     */
    suspend fun warteAufEnde(quelle: String, fristMs: Long, jeRunde: () -> Unit = {}): VorleseStand? {
        while (true) {
            kotlinx.coroutines.withTimeoutOrNull(fristMs) { stand.first { it.quelle != quelle || it.zustand == VorleseZustand.AUS } }?.let { return it }
            if (!unterbrochen && System.currentTimeMillis() - letzterHaltEnde >= fristMs) return null
            jeRunde()
        }
    }

    /**
     * @param dienstBeenden false, wenn gleich darauf weitergelesen wird — der Dienst laeuft dann
     *   durch und wird nur neu beschriftet, statt beendet und sofort wieder gestartet zu werden.
     */
    @JvmOverloads
    fun stopp(dienstBeenden: Boolean = true) {
        // Zuerst hochzaehlen: Damit weiss das finally des abgebrochenen Laufs, dass es nichts
        // mehr aufzuraeumen hat.
        laufNummer.incrementAndGet()
        vorabQuelle = null
        vorgaenger.forEach { it.cancel() }
        vorgaenger.clear()
        laufenderJob?.cancel()
        laufenderJob = null
        lesung = null
        pausiert = false
        verworfen = null
        nachDemHalt.clear()
        einschuebeAbbrechen()
        haltLeeren()
        ttsManager.stop()
        spieler?.let { player ->
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        spieler = null
        if (dienstBeenden) {
            gibFokusFrei()
            VorleseDienst.beenden(appContext)
        }
        // Von den eigenen Zwischendateien gibt es hier nur die des abgebrochenen Laufs —
        // der neue Lauf legt seine erst danach an.
        synthese.raeumeAuf()
        _stand.value = VorleseStand()
    }

    fun fehlerGelesen() {
        _stand.value = _stand.value.copy(fehler = null)
    }

    /** Holt den Tonfokus; bekommt das Vorlesen ihn nicht sofort, hält es an. */
    private fun holeFokus() {
        if (!fordereFokusAn()) pause()
    }

    /**
     * @return true, wenn sofort gesprochen werden darf. Bei verzögertem Fokus kommt das
     *   Weitersprechen später über den Zuhörer; bei verweigertem (Telefonat) bleibt es angehalten,
     *   bis Frank auf Weiter tippt.
     */
    private fun fordereFokusAn(): Boolean {
        val bisher = fokusAnfrage
        // Wechselt nur der Inhalt (Ansage → Gesprächsantwort), bleibt der Fokus; braucht der neue eine andere Art, wird er neu angefragt.
        if (bisher != null && bisher.focusGain == fokusArt) return true
        val kennung = Any()
        val zuhoerer = AudioManager.OnAudioFocusChangeListener { aenderung ->
            // Von einer eigenen neueren Anfrage abgelöst: Android meldet das der alten als Verlust, es ist aber kein fremder Ton.
            if (fokusKennung !== kennung) return@OnAudioFocusChangeListener
            when (aenderung) {
                // Ein kurzer Ton einer anderen App (Hinweiston, der den Fokus mit Leiserstellen will): nicht anhalten, Android stellt
                // die Stimme dafür selbst kurz leiser. Sonst brach jeder fremde Piepton das Vorlesen ab.
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {}
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                -> if (_stand.value.zustand == VorleseZustand.SPRICHT ||
                    _stand.value.zustand == VorleseZustand.LAEDT
                ) {
                    pausiertDurchFokus = true
                    pause()
                } else if (unterbrochen && !pausiert) {
                    // Ein Telefonat während der Rückfrage: Die Antwort darf das Vorlesen dann nicht ins Gespräch hinein fortsetzen.
                    pausiertDurchFokus = true
                    pausiert = true
                    einschuebeAbbrechen()
                } else if (unterbrochen) {
                    einschuebeAbbrechen()
                }
                AudioManager.AUDIOFOCUS_GAIN -> if (pausiertDurchFokus) {
                    pausiertDurchFokus = false
                    // Der Fokus ist zurück, die Rückfrage aber noch offen: Es bleibt stehen, bis sie erledigt ist.
                    if (unterbrochen) pausiert = false else if (pausiert) tonFortsetzen()
                }
                AudioManager.AUDIOFOCUS_LOSS -> { vorabVerdraengt = vorabQuelle; stopp() }
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val anfrage = AudioFocusRequest.Builder(fokusArt)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(zuhoerer)
            .build()
        // Vor der Anfrage merken, damit gibFokusFrei sie in jedem Fall wieder abmeldet.
        fokusAnfrage = anfrage
        fokusKennung = kennung
        val ergebnis = audioManager?.requestAudioFocus(anfrage)
        // Erst nach der neuen Anfrage abmelden: So läuft fremde Musik dazwischen nicht kurz an.
        bisher?.let { audioManager?.abandonAudioFocusRequest(it) }
        return when (ergebnis) {
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                // Das System meldet AUDIOFOCUS_GAIN später, der Zuhörer setzt dann fort.
                IdeenLog.info("Vorleser", "fordereFokusAn", "Tonfokus verzögert")
                pausiertDurchFokus = true
                false
            }
            AudioManager.AUDIOFOCUS_REQUEST_FAILED -> {
                // Ohne Fokus kommt kein Zuhörer-Ruf — die Anfrage gilt als nicht gestellt.
                IdeenLog.warn("Vorleser", "fordereFokusAn", "Tonfokus verweigert")
                fokusAnfrage = null
                false
            }
            else -> true
        }
    }

    private fun gibFokusFrei() {
        val anfrage = fokusAnfrage ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audioManager?.abandonAudioFocusRequest(anfrage)
        fokusAnfrage = null
        pausiertDurchFokus = false
    }

    fun herunterfahren() {
        stopp()
        ttsManager.shutdown()
    }

    companion object {
        /** Während Absatz n läuft, sind n+1 und n+2 schon in Arbeit. */
        const val VORAUSSCHAU = 2

        /** Hörbarer Atem zwischen zwei Absätzen, kein Loch. */
        const val ABSATZ_PAUSE_MS = 1000L

        /** Kürzerer Atem bei Gesprächsantworten und Ansagen — sonst wirkt Jarvis träge. */
        const val KURZE_PAUSE_MS = 400L

        /** Wartezeit vor dem Wiederholversuch nach einem Netzfehler. */
        private const val NETZ_WIEDERHOLUNG_MS = 500L

        /**
         * Ansagen jeder Meldungsart ([Ansage]) und Hörproben: nach einem Gespräch veraltet, sie kehren nicht zurück ([weichen]).
         * Agentenberichte und Ablage-Texte tragen dieselben Kennungen, sind aber Inhalt und bleiben.
         */
        private val NUR_FUER_DEN_MOMENT by lazy { de.frank.jarvis.meldung.Meldungsarten.alle.map { it.id }.filter { it != "agent" && it != "ablage" }.map { "$it:" } + listOf("modellwahl:", "probe") }

        private val GESPRAECH_NUMMER = Regex("gespraech:\\d+")

        /** Wie oft nachgesehen wird, ob ein gewichenes Vorlesen zurückkehren kann. */
        private const val RUECKKEHR_PRUEF_MS = 1_000L

        /** Höchstens so lange dauert ein nachgeholter Absatz, dessen Frist schon in der Vorausschau ablief. */
        private const val NACHHOL_FRIST_MS = 20_000L

        /** Wie oft nachgesehen wird, ob die Aufnahme zu Ende ist, auf die das Vorlesen wartet. */
        private const val AUFNAHME_PRUEF_MS = 500L

        /** Solange steht das Vorlesen höchstens für eine Rückfrage, deren Ausgang nie ankommt. */
        private const val HALT_HOECHSTENS_MS = 30 * 60_000L
        private const val HALT_MINDESTENS_MS = 5_000L

        /** Wie oft während einer Pause nachgesehen wird, ob es weitergeht. */
        private const val PAUSE_PRUEF_MS = 150L

        /** Der Vorleser lebt so lange wie die App — der Dienst hält ihn am Leben. */
        @Volatile private var geteilt: Vorleser? = null

        fun hole(context: Context, settings: SecureSettings): Vorleser =
            geteilt ?: synchronized(this) {
                geteilt ?: Vorleser(context, settings).also { geteilt = it }
            }

        internal fun aktuell(): Vorleser? = geteilt
    }
}

/** Der Intent, mit dem die Benachrichtigungsknöpfe zurück in die App sprechen. */
internal object VorleseAktion {
    const val PAUSE = "de.frank.jarvis.VORLESEN_PAUSE"
    const val WEITER = "de.frank.jarvis.VORLESEN_WEITER"
    const val STOPP = "de.frank.jarvis.VORLESEN_STOPP"

    /** Räumt nur den Dienst ab, ohne das Vorlesen noch einmal zu stoppen. */
    const val SCHLIESSEN = "de.frank.jarvis.VORLESEN_SCHLIESSEN"

    fun intent(context: Context, aktion: String): Intent =
        Intent(context, VorleseDienst::class.java).setAction(aktion)
}
