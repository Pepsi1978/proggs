package de.frank.jarvis.weckwort

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.observability.Logbuch
import de.frank.module.transkriptionsmodul.EigeneAufnahmen
import de.frank.jarvis.staubsauger.ProscenicBedienung
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** Nur die normale Claude-App. Die Assistenten-Geste würde ein flüchtiges Fenster öffnen. */
internal object ClaudeSprachchat {
    private const val PAKET = "com.anthropic.claude"
    val status = MutableStateFlow("")
    private val tasten = listOf("Sprachmodus", "Sprachchat starten", "Voice Mode", "Start voice chat", "Talk with Claude")
    private val neu = listOf("Mit Claude chatten", "Beliebige Frage stellen", "Wie kann ich dir heute helfen?",
        "Chat with Claude", "Ask anything", "How can I help you today?")
    private val fragen = listOf("Claude fragen", "Ask Claude")
    private val inkognito = listOf("Inkognito-Chat", "Incognito chat")
    private val andererChat = listOf("Neuer Chat", "New chat")
    private val antwort = listOf("Claude antworten", "Reply to Claude")

    private fun absicht() = Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new"))
        .setPackage(PAKET).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun verfuegbar(context: Context) = absicht().resolveActivity(context.packageManager)?.packageName == PAKET

    private fun taste(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        // Compose liefert Beschriftungen auch als Kind oder Hinweis des Eingabefelds.
        // Chattext darf weder ein Steuerelement noch ein Nachweis für einen neuen Chat sein.
        val offen = ArrayDeque<AccessibilityNodeInfo>()
        offen.add(root)
        var neuerChat = false
        var frageHinweis = false
        var inkognitoVerfuegbar = false
        var eingabe = false
        var knopf: AccessibilityNodeInfo? = null
        var anzahl = 0
        while (offen.isNotEmpty() && ++anzahl <= 240) {
            val n = offen.removeFirst()
            if (n.packageName != PAKET) continue
            if (n.isVisibleToUser) {
                val beschreibung = n.contentDescription?.toString()?.trim()
                val hinweis = n.hintText?.toString()?.trim()
                val text = n.text?.toString()?.trim()
                if (n.isEditable) {
                    if (eingabe || !n.isEnabled || (!n.text.isNullOrEmpty() && !n.isShowingHintText)) return null
                    eingabe = true
                }
                fun passt(woerter: List<String>) = woerter.any {
                    it.equals(beschreibung, true) || it.equals(hinweis, true) || it.equals(text, true)
                }
                if (passt(antwort) || n.isPassword) return null
                // „Claude fragen“ steht auch im alten Chat. Nur vor der ersten Nachricht ist
                // der Inkognito-Schalter bedienbar und „Neuer Chat“ fehlt in der Kopfzeile.
                if (n.isClickable && passt(andererChat)) return null
                if (inkognito.any { it.equals(beschreibung, true) }) {
                    if (!n.isEnabled) return null
                    if (n.isClickable) inkognitoVerfuegbar = true
                }
                fun istHinweis(woerter: List<String>) = woerter.any {
                    it.equals(beschreibung, true) || it.equals(hinweis, true) ||
                        (n.isShowingHintText && it.equals(text, true))
                }
                if (istHinweis(fragen)) frageHinweis = true
                if (istHinweis(neu)) neuerChat = true
                if (tasten.any { it.equals(beschreibung, true) || (n.className == "android.widget.Button" && it.equals(text, true)) }) {
                    var ziel = n
                    repeat(2) { if (!ziel.isClickable) ziel = ziel.parent ?: return null }
                    if (ziel.isClickable && ziel.isEnabled && ziel.isVisibleToUser && ziel.packageName == PAKET) {
                        if (knopf != null && knopf != ziel) return null
                        knopf = ziel
                    }
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { offen.add(it) }
        }
        return knopf.takeIf { eingabe && offen.isEmpty() && (neuerChat || (frageHinweis && inkognitoVerfuegbar)) }
    }

    fun fehler(context: Context, grund: String) {
        status.value = grund
        Toast.makeText(context, grund, Toast.LENGTH_LONG).show()
    }

    /**
     * Nach der Mikrofonfreigabe. Keine Koordinaten, kein Rückfall auf Diktat oder ASSIST.
     * [perWort]: vom Weckwort ausgelöst. Läuft dann schon ein Gespräch, bleibt „Hey Claude“ ohne jede Wirkung.
     * [vorOeffnen] läuft erst, wenn Claude wirklich geöffnet wird.
     */
    suspend fun starten(context: Context, perWort: Boolean = true, vorOeffnen: () -> Unit = {}) {
        val audio = context.getSystemService(AudioManager::class.java)
        fun belegt() = belegt(audio)
        // Bluetooth und der Audiotreiber können die Freigabe verzögert melden.
        val freigabe = SystemClock.elapsedRealtime()
        while (belegt() && SystemClock.elapsedRealtime() - freigabe < 1_500) delay(40)
        // Claude-Gespräch vorn oder im Hintergrund (auch wenn Claude selbst „Hey Claude“ sagt): kein Öffnen von
        // claude.ai/new (das beendet das laufende Gespräch), kein Klick, keine Meldung, kein Warten.
        if (perWort && gespraechLaeuft(audio)) {
            Logbuch.system("Hey Claude", "ohne Wirkung: ein Claude-Gespräch läuft")
            return
        }
        if (belegt()) return fehler(context, "Das Mikrofon ist noch belegt.")
        val dienst = ProscenicBedienung.instanz ?: return fehler(context, "Bitte die Bedienungshilfe „Jarvis Staubsauger“ einschalten.")
        val sperre = context.getSystemService(KeyguardManager::class.java)
        if (sperre.isKeyguardLocked) return fehler(context, "Für „${Einstellungen.get(context).claudeWort}“ bitte zuerst entsperren.")
        fun erlaubt() = !sperre.isKeyguardLocked && Einstellungen.get(context).claudeAktiviert &&
            !Weckwort.belegt.value && dienst === ProscenicBedienung.instanz
        if (!erlaubt()) return
        if (!verfuegbar(context)) return fehler(context, "Die Claude-App kann den neuen Chat nicht öffnen.")
        status.value = "Öffne neuen Claude-Chat …"
        vorOeffnen()
        dienst.startActivity(absicht())
        val beginn = SystemClock.elapsedRealtime()
        var geklickt = false
        var fenster: Int? = null
        var vorher: AccessibilityNodeInfo? = null
        var versuche = 0
        while (SystemClock.elapsedRealtime() - beginn < 10_000 && erlaubt()) {
            // Der Tastaturaufbau kann kurz den Fensterbaum entfernen. Bei einem
            // echten App-Wechsel dagegen nie später in ein anderes Fenster klicken.
            if (Build.VERSION.SDK_INT >= 33) dienst.clearCache()
            val root = dienst.rootInActiveWindow
            if (fenster != null && root != null && (root.windowId != fenster || root.packageName != PAKET)) break
            val knopf = if (root?.packageName == PAKET) {
                withContext(Dispatchers.Default) { if (root.refresh()) taste(root) else null }
            } else null
            if (knopf != null) {
                fenster = knopf.windowId
                // Zwei frische Befunde im selben leeren Chat, unabhängig von Hell/Dunkel.
                if (vorher == knopf && knopf.refresh() && knopf.isClickable && knopf.isEnabled && knopf.isVisibleToUser) {
                    currentCoroutineContext().ensureActive()
                    if (!erlaubt() || belegt() || dienst.rootInActiveWindow?.windowId != fenster ||
                        SystemClock.elapsedRealtime() - beginn >= 10_000) break
                    geklickt = knopf.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    // Nur einen ausdrücklich abgewiesenen Klick nach erneuter Prüfung wiederholen.
                    if (geklickt || ++versuche >= 3) break
                    vorher = null
                    delay(80)
                    continue
                }
            }
            vorher = knopf
            delay(if (knopf != null) 40L else 80L)
        }
        if (!geklickt) return fehler(context, "Keine eindeutige Sprachtaste im neuen Claude-Chat gefunden.")
        status.value = "Warte auf Claudes Mikrofon …"
        val klick = SystemClock.elapsedRealtime()
        while (!belegt() && SystemClock.elapsedRealtime() - klick < 10_000) delay(250)
        if (!belegt()) return fehler(context, "Claude hat das Mikrofon nicht übernommen. Bitte die App prüfen.")
        status.value = "Claude-Gespräch läuft – Weckwörter pausieren"
        gespraechAbwarten(context, audio)
        status.value = ""
    }

    /** Ende der letzten fremden Aufnahme (Claude hört zu); „nie“ darf nicht als kürzlich gelten. */
    @Volatile private var fremdZuletzt = Long.MIN_VALUE / 2
    @Volatile private var fremdVorher = false
    /**
     * Lief zur letzten fremden Aufnahme Androids Gesprächsmodus? Claude hält ihn vom Anfang bis zum Ende eines Sprachgesprächs (am
     * 31.12.2026 am Fold im Audio-Protokoll nachgesehen). Dann zeigt er das Ende sicher an, auch wenn danach Musik anläuft.
     */
    @Volatile private var imGespraechsmodus = false
    @Volatile private var audioDienst: AudioManager? = null
    private val beobachter = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            val fremd = configs.any { !EigeneAufnahmen.eigen(it.clientAudioSessionId) }
            // Nimmt Jarvis selbst auf (auch über Androids Spracherkennung), ist die Zuordnung unsicher: nicht stempeln.
            if ((fremd || fremdVorher) && !Weckwort.belegt.value) {
                fremdZuletzt = SystemClock.elapsedRealtime()
                // Claude schaltet den Modus kurz nach Beginn der Aufnahme ein: Nur ein neuer Beginn setzt das Zeichen zurück.
                if (audioDienst?.mode.let { it != null && it != AudioManager.MODE_NORMAL }) imGespraechsmodus = true
                else if (fremd && !fremdVorher) imGespraechsmodus = false
            }
            fremdVorher = fremd
        }
    }
    @Volatile private var beobachtet = false

    /** Merkt sich fortlaufend, wann eine fremde App zuletzt aufgenommen hat, auch bei einem Claude-Gespräch ohne „Hey Claude“. */
    fun beobachten(context: Context) {
        if (beobachtet) return
        beobachtet = true
        audioDienst = context.getSystemService(AudioManager::class.java)
        runCatching { requireNotNull(audioDienst).registerAudioRecordingCallback(beobachter, null) }
            .onFailure { beobachtet = false }
    }

    private fun belegt(audio: AudioManager) =
        audio.mode != AudioManager.MODE_NORMAL || audio.activeRecordingConfigurations.isNotEmpty()

    /** Eine andere App nimmt gerade auf; Jarvis' eigene Aufnahmen sind über ihre Sitzungsnummer ausgenommen. */
    private fun fremdeAufnahme(audio: AudioManager) =
        audio.activeRecordingConfigurations.any { !EigeneAufnahmen.eigen(it.clientAudioSessionId) }

    /**
     * Claude hat eben noch zugehört und spricht jetzt: Das Mikrofon ist kurz frei, die Antwort läuft als Wiedergabe. Im Gesprächsmodus
     * entscheidet allein er; nur ohne ihn zählt jede Wiedergabe, sonst hielte Musik nach dem Gespräch die Weckwörter bis zu 60 s taub.
     */
    private fun antwortet(audio: AudioManager) = SystemClock.elapsedRealtime() - fremdZuletzt < ANTWORT_MS &&
        (if (imGespraechsmodus) audio.mode != AudioManager.MODE_NORMAL else audio.activePlaybackConfigurations.any { spielt(it) })

    /**
     * Android führt in dieser Liste auch ruhende Player (Tastentöne, SoundPools „idle“, gestoppte MediaPlayer). Bis 1.8.1133 galt
     * die Liste darum nie als leer: Nach jedem Claude-Chat blieben die Weckwörter bis 72 s stumm. Der Zustand ist nicht
     * öffentlich, steht aber in toString() („state:started“); fehlt er dort ganz, vorsichtshalber als spielend werten.
     */
    private fun spielt(c: android.media.AudioPlaybackConfiguration): Boolean {
        val text = c.toString()
        return !text.contains("state:") || text.contains("state:started")
    }

    private fun gespraechLaeuft(audio: AudioManager) = fremdeAufnahme(audio) || antwortet(audio)

    /**
     * Nach einem per „Hey Claude“ gestarteten Gespräch: Das Weckwort bleibt aus, solange es läuft, auch über Denk- und
     * Sprechpausen und beim App-Wechsel, damit kein zweiter Aufnehmer Claudes Mikrofon stört und Claudes eigene Stimme
     * nichts auslöst. Zu Ende nach [HALTEN_MS] ohne fremde Aufnahme, Gesprächsmodus und Antwort.
     */
    private suspend fun gespraechAbwarten(context: Context, audio: AudioManager) {
        val beginn = SystemClock.elapsedRealtime()
        var spur = beginn
        while (Einstellungen.get(context).claudeAktiviert) {
            // Holt Jarvis selbst das Mikrofon (Gespräch per Taste), gehört das Lauschen danach wieder Jarvis.
            if (Weckwort.belegt.value) break
            val jetzt = SystemClock.elapsedRealtime()
            if (audio.mode != AudioManager.MODE_NORMAL && fremdeAufnahme(audio)) imGespraechsmodus = true
            if (fremdeAufnahme(audio) || audio.mode != AudioManager.MODE_NORMAL || antwortet(audio)) spur = jetzt
            // Sicherer Ausgang: ein hängender Zustand ließe sonst auch „Hey Jarvis“ taub.
            if (jetzt - spur >= HALTEN_MS || jetzt - beginn >= HOECHSTENS_MS) break
            delay(200)
        }
    }

    // Claudes Mikrofon läuft im Gespräch durchgehend (am 19.12.2026 gemessen: Lücken um 0,12 s), seine Antwort deckt
    // [antwortet] ab. 12 s hielten das Weckwort nach dem Beenden unnötig taub; 1,5 s reichen für die Lücken.
    private const val HALTEN_MS = 1_500L
    private const val ANTWORT_MS = 60_000L
    private const val HOECHSTENS_MS = 60 * 60_000L
}
