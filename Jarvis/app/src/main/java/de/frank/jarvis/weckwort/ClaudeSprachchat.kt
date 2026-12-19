package de.frank.jarvis.weckwort

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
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
        val dienst = ProscenicBedienung.instanz ?: return fehler(context, "Bitte die Bedienungshilfe „Jarvis Staubsauger“ einschalten.")
        val sperre = context.getSystemService(KeyguardManager::class.java)
        if (sperre.isKeyguardLocked) return fehler(context, "Für „Hey Claude“ bitte zuerst entsperren.")
        val audio = context.getSystemService(AudioManager::class.java)
        fun belegt() = audio.mode != AudioManager.MODE_NORMAL || audio.activeRecordingConfigurations.isNotEmpty()
        // Bluetooth und der Audiotreiber können die Freigabe verzögert melden.
        val freigabe = SystemClock.elapsedRealtime()
        while (belegt() && SystemClock.elapsedRealtime() - freigabe < 1_500) delay(40)
        if (belegt()) return fehler(context, "Das Mikrofon ist noch belegt.")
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
        status.value = "Mikrofon belegt – Weckwörter pausieren"
        // Auch beim App-Wechsel und bei kurzen Unterbrechungen der Aufnahme pausiert bleiben.
        var frei = 0
        while (frei < 5) {
            delay(500)
            frei = if (belegt()) 0 else frei + 1
        }
        status.value = ""
    }
}
