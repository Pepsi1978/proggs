package de.frank.jarvis.weckwort

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import de.frank.jarvis.data.Einstellungen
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

    /** Nach der Mikrofonfreigabe. Keine Koordinaten, kein Rückfall auf Diktat oder ASSIST. */
    suspend fun starten(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java)
        fun belegt() = belegt(audio)
        // Bluetooth und der Audiotreiber können die Freigabe verzögert melden.
        val freigabe = SystemClock.elapsedRealtime()
        while (belegt() && SystemClock.elapsedRealtime() - freigabe < 1_500) delay(40)
        // Läuft schon ein Gespräch (Claude vorn oder im Hintergrund): kein Öffnen, kein Klick, keine Meldung.
        // Bis zu seinem Ende bleibt das Weckwort aus, damit kein zweiter Aufnehmer Claudes Mikrofon stört.
        if (belegt() || sprachausgabe(audio) || antwortet(audio)) return gespraechAbwarten(context, audio)
        val dienst = ProscenicBedienung.instanz ?: return fehler(context, "Bitte die Bedienungshilfe „Jarvis Staubsauger“ einschalten.")
        val sperre = context.getSystemService(KeyguardManager::class.java)
        if (sperre.isKeyguardLocked) return fehler(context, "Für „Hey Claude“ bitte zuerst entsperren.")
        fun erlaubt() = !sperre.isKeyguardLocked && Einstellungen.get(context).claudeAktiviert &&
            !Weckwort.belegt.value && dienst === ProscenicBedienung.instanz
        if (!erlaubt()) return
        if (!verfuegbar(context)) return fehler(context, "Die Claude-App kann den neuen Chat nicht öffnen.")
        status.value = "Öffne neuen Claude-Chat …"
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

    /** Sitzungen der eigenen Weckwort-Aufnahme; jede andere Aufnahme gehört einer fremden App (etwa Claude). */
    private val eigene = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var fremdAktiv = false
    @Volatile private var fremdZuletzt = 0L
    private val beobachter = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            // Nimmt Jarvis selbst auf, ist die Zuordnung unsicher: dann nichts ändern.
            if (Weckwort.belegt.value) return
            val fremd = configs.any { it.clientAudioSessionId !in eigene }
            if (fremd || fremdAktiv) fremdZuletzt = SystemClock.elapsedRealtime()
            fremdAktiv = fremd
        }
    }
    @Volatile private var beobachtet = false

    /** Merkt sich fortlaufend, wann eine fremde App (Claude) zuletzt aufgenommen hat, auch wenn Claude gestartet wurde, ohne „Hey Claude“. */
    fun beobachten(context: Context) {
        if (beobachtet) return
        beobachtet = true
        runCatching { context.getSystemService(AudioManager::class.java).registerAudioRecordingCallback(beobachter, null) }
            .onFailure { beobachtet = false }
    }

    fun eigeneAufnahme(sitzung: Int, aktiv: Boolean) {
        if (aktiv) eigene.add(sitzung) else eigene.remove(sitzung)
    }

    /** Claude hat eben noch zugehört und spricht jetzt (Wiedergabe beliebiger Art): Das Gespräch läuft. */
    private fun antwortet(audio: AudioManager) =
        (fremdAktiv || SystemClock.elapsedRealtime() - fremdZuletzt < ANTWORT_MS) && audio.activePlaybackConfigurations.isNotEmpty()

    private fun belegt(audio: AudioManager) =
        audio.mode != AudioManager.MODE_NORMAL || audio.activeRecordingConfigurations.isNotEmpty()

    /** Sprachausgabe eines Gesprächs oder Assistenten; Musik zählt hier nicht, sonst bliebe „Hey Claude“ dabei taub. */
    private fun sprachausgabe(audio: AudioManager) = audio.activePlaybackConfigurations.any {
        it.audioAttributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION ||
            it.audioAttributes.usage == AudioAttributes.USAGE_ASSISTANT
    }

    /**
     * Hält das Weckwort aus, solange das Gespräch läuft: auch über Denk- und Sprechpausen und beim App-Wechsel.
     * Zu Ende ist es erst nach [HALTEN_MS] ohne Aufnahme, Gesprächsmodus und Wiedergabe. Wiedergabe jeder Art
     * (Claudes Antwort) zählt nur bis [ANTWORT_MS] nach dem letzten belegten Mikrofon, damit Musik danach
     * das Weckwort nicht dauerhaft stilllegt.
     */
    private suspend fun gespraechAbwarten(context: Context, audio: AudioManager) {
        val beginn = SystemClock.elapsedRealtime()
        var mikrofon = beginn
        var spur = beginn
        while (Einstellungen.get(context).claudeAktiviert) {
            val jetzt = SystemClock.elapsedRealtime()
            if (belegt(audio)) {
                mikrofon = jetzt
                spur = jetzt
            } else if (sprachausgabe(audio) || antwortet(audio) ||
                (jetzt - mikrofon < ANTWORT_MS && audio.activePlaybackConfigurations.isNotEmpty())
            ) {
                spur = jetzt
            }
            // Sicherer Ausgang: ein hängender Zustand ließe sonst auch „Hey Jarvis“ taub.
            if (jetzt - spur >= HALTEN_MS || jetzt - beginn >= HOECHSTENS_MS) break
            delay(500)
        }
    }

    private const val HALTEN_MS = 12_000L
    private const val ANTWORT_MS = 120_000L
    private const val HOECHSTENS_MS = 60 * 60_000L
}
