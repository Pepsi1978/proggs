package de.frank.jarvis.weckwort

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.staubsauger.ProscenicBedienung
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** Nur die normale Claude-App. Die Assistenten-Geste würde ein flüchtiges Fenster öffnen. */
internal object ClaudeSprachchat {
    private const val PAKET = "com.anthropic.claude"
    val status = MutableStateFlow("")
    private val tasten = listOf("Sprachmodus", "Sprachchat starten", "Voice Mode", "Start voice chat", "Talk with Claude")
    private val neu = listOf("Mit Claude chatten", "Beliebige Frage stellen", "Wie kann ich dir heute helfen?",
        "Chat with Claude", "Ask anything", "How can I help you today?")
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
        var knopf: AccessibilityNodeInfo? = null
        var anzahl = 0
        while (offen.isNotEmpty() && ++anzahl <= 240) {
            val n = offen.removeFirst()
            if (n.packageName != PAKET) continue
            if (n.isVisibleToUser) {
                val beschreibung = n.contentDescription?.toString()?.trim()
                val hinweis = n.hintText?.toString()?.trim()
                val text = if (n.isEditable && !n.isShowingHintText) null else n.text?.toString()?.trim()
                fun passt(woerter: List<String>) = woerter.any {
                    it.equals(beschreibung, true) || it.equals(hinweis, true) || it.equals(text, true)
                }
                if (passt(antwort)) return null
                if (passt(neu)) neuerChat = true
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
        return knopf.takeIf { neuerChat && offen.isEmpty() }
    }

    private fun fehler(context: Context, grund: String) {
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
        if (belegt()) return fehler(context, "Das Mikrofon ist noch belegt.")
        if (!verfuegbar(context)) return fehler(context, "Die Claude-App kann den neuen Chat nicht öffnen.")
        status.value = "Öffne neuen Claude-Chat …"
        dienst.startActivity(absicht())
        val beginn = SystemClock.elapsedRealtime()
        delay(600)
        var geklickt = false
        while (SystemClock.elapsedRealtime() - beginn < 10_000) {
            if (sperre.isKeyguardLocked || !Einstellungen.get(context).claudeWeckwort ||
                Weckwort.belegt.value || dienst !== ProscenicBedienung.instanz) break
            geklickt = withContext(Dispatchers.Default) {
                val root = dienst.rootInActiveWindow
                val knopf = if (root?.packageName == PAKET) taste(root) else null
                knopf != null && knopf.refresh() && knopf.isVisibleToUser &&
                    dienst.rootInActiveWindow?.windowId == root?.windowId &&
                    knopf.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            if (geklickt) break
            delay(220)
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
