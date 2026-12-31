package de.frank.jarvis.weckwort

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.annotation.RequiresApi
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.observability.Logbuch
import de.frank.module.transkriptionsmodul.EigeneAufnahmen
import de.frank.jarvis.staubsauger.ProscenicBedienung
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Nur die normale Claude-App. Die Assistenten-Geste würde ein flüchtiges Fenster öffnen. */
internal object ClaudeSprachchat {
    private const val PAKET = "com.anthropic.claude"
    val status = MutableStateFlow("")
    private val tasten = listOf("Sprachmodus", "Sprachchat starten", "Voice Mode", "Start voice chat", "Talk with Claude")
    private val neu = listOf("Mit Claude chatten", "Beliebige Frage stellen", "Wie kann ich dir heute helfen?",
        "Chat with Claude", "Ask anything", "How can I help you today?")
    private val fragen = listOf("Claude fragen", "Ask Claude")
    private val inkognito = listOf("Inkognito-Chat", "Incognito chat")
    /** Spricht für einen Chat mit Verlauf. Kann auch in der Seitenleiste stehen, zählt darum nie gegen den Inkognito-Schalter. */
    private val verlauf = listOf("Weitere Optionen", "More options", "Nachricht kopieren", "Copy message")
    private val antwort = listOf("Claude antworten", "Reply to Claude")

    private fun absicht() = Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new"))
        .setPackage(PAKET).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun verfuegbar(context: Context) = absicht().resolveActivity(context.packageManager)?.packageName == PAKET

    /** Was der Fensterbaum über den Claude-Bildschirm verrät. [knopf] nur, wenn die Beschriftung passt. */
    private class Ansicht(
        val knopf: AccessibilityNodeInfo?, val neuerChat: Boolean, val frageFeld: Boolean, val antwortFeld: Boolean, val alterChat: Boolean,
        /** Lage des Eingabefelds, nur solange es leer ist: Mit Text sitzt neben ihm der Senden-Knopf. */
        val leeresFeld: Rect?,
    )

    /**
     * Liest das Claude-Fenster. Der Knopf „Neuer Chat“ sagt nichts aus: Aufgeklappt steht er dauerhaft in der Seitenleiste (bis
     * 1.8.1228 brach die Suche daran immer ab). Einen neuen Chat beweist der Inkognito-Schalter, er fehlt nach der ersten Nachricht.
     */
    private fun lies(root: AccessibilityNodeInfo): Ansicht {
        val offen = ArrayDeque<AccessibilityNodeInfo>()
        offen.add(root)
        var neuerChat = false
        var frageFeld = false
        var antwortFeld = false
        var alterChat = false
        var feld: Rect? = null
        var text = false
        val knoepfe = ArrayList<AccessibilityNodeInfo>()
        var anzahl = 0
        while (offen.isNotEmpty() && ++anzahl <= KNOTEN_MAX) {
            val n = offen.removeFirst()
            if (n.packageName != PAKET) continue
            if (n.isVisibleToUser) {
                val beschreibung = n.contentDescription?.toString()?.trim()
                val hinweis = n.hintText?.toString()?.trim()
                val inhalt = n.text?.toString()?.trim()
                if (n.isEditable && n.isEnabled) {
                    rahmen(n).let { if (feld == null || it.bottom > feld!!.bottom) feld = it }
                    if (!inhalt.isNullOrEmpty() && !n.isShowingHintText) text = true
                }
                // Text aus dem Chat zählt nie, nur Beschriftungen und der Platzhalter des Eingabefelds.
                fun beschriftet(woerter: List<String>) = woerter.any {
                    it.equals(beschreibung, true) || it.equals(hinweis, true) || (n.isShowingHintText && it.equals(inhalt, true))
                }
                if (beschriftet(antwort)) antwortFeld = true
                if (n.isClickable && beschriftet(verlauf)) alterChat = true
                if (beschriftet(fragen)) frageFeld = true
                if (beschriftet(neu)) neuerChat = true
                if (n.isClickable && n.isEnabled && beschriftet(inkognito)) neuerChat = true
                if (tasten.any { it.equals(beschreibung, true) || (n.className == "android.widget.Button" && it.equals(inhalt, true)) }) {
                    klickbar(n)?.let { if (it !in knoepfe) knoepfe.add(it) }
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { offen.add(it) }
        }
        // Bei mehreren gilt der unterste, dann der rechte: Dort sitzt der Knopf am Eingabefeld.
        val knopf = knoepfe.maxWithOrNull(compareBy({ rahmen(it).centerY() }, { rahmen(it).centerX() }))
        return Ansicht(knopf, neuerChat, frageFeld, antwortFeld, alterChat, feld.takeIf { !text })
    }

    private fun klickbar(knoten: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var ziel = knoten
        repeat(2) { if (!ziel.isClickable) ziel = ziel.parent ?: return null }
        return ziel.takeIf { it.isClickable && it.isEnabled && it.isVisibleToUser && it.packageName == PAKET }
    }

    private fun rahmen(n: AccessibilityNodeInfo) = Rect().also { n.getBoundsInScreen(it) }

    /** Das sichtbare Fenster der Claude-App, auch wenn gerade die Tastatur oder eine Einblendung den Fokus hat. */
    private fun claudeFenster(dienst: AccessibilityService): AccessibilityWindowInfo? = runCatching {
        dienst.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root?.packageName == PAKET }
            .maxByOrNull { (if (it.isActive || it.isFocused) 10_000 else 0) + it.layer }
    }.getOrNull()

    private class Blick(val fenster: AccessibilityWindowInfo, val root: AccessibilityNodeInfo, val ansicht: Ansicht)

    /** Frisch gelesen und nie auf dem Hauptthread: Beim Kaltstart antwortet Claude auf solche Abfragen erst nach Sekunden. */
    private suspend fun blick(dienst: AccessibilityService): Blick? = withContext(Dispatchers.Default) {
        if (Build.VERSION.SDK_INT >= 33) dienst.clearCache()
        val fenster = claudeFenster(dienst) ?: return@withContext null
        val root = fenster.root ?: return@withContext null
        Blick(fenster, root, lies(root))
    }

    /**
     * Sucht den Knopf auf einem Foto nur des Claude-Fensters (ohne Tastatur und Einblendungen), rechts neben oder unter dem
     * Eingabefeld [feld]. Rückgabe: Punkt auf dem Bildschirm. Das Bild bleibt im Speicher.
     */
    private suspend fun knopfImBild(dienst: AccessibilityService, fenster: AccessibilityWindowInfo, feld: Rect): Point? {
        if (Build.VERSION.SDK_INT < 34) return null
        val foto = withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine<AccessibilityService.ScreenshotResult?> { weiter ->
                runCatching {
                    dienst.takeScreenshotOfWindow(fenster.id, Dispatchers.Default.asExecutor(), object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(ergebnis: AccessibilityService.ScreenshotResult) =
                            weiter.resume(ergebnis) { _, _, _ -> ergebnis.hardwareBuffer.close() }
                        override fun onFailure(code: Int) = weiter.resume(null) { _, _, _ -> }
                    })
                }.onFailure { if (weiter.isActive) weiter.resume(null) { _, _, _ -> } }
            }
        } ?: return null
        return try {
            withContext(Dispatchers.Default) { auswerten(dienst, foto, Rect().also { fenster.getBoundsInScreen(it) }, feld) }
        } catch (abbruch: CancellationException) {
            throw abbruch
        } catch (fehler: Exception) {
            Logbuch.fehler("Hey Claude Bildschirmfoto", fehler, melden = false)
            null
        } finally {
            foto.hardwareBuffer.close()
        }
    }

    @RequiresApi(30)
    private fun auswerten(dienst: AccessibilityService, foto: AccessibilityService.ScreenshotResult, lage: Rect, feld: Rect): Point? {
        val roh = Bitmap.wrapHardwareBuffer(foto.hardwareBuffer, foto.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        // Zwei Bildpunkte je dp genügen und halten die Suche kurz.
        val dichte = dienst.resources.configuration.densityDpi.coerceAtLeast(160) / 160f
        val faktor = (2f / dichte).coerceAtMost(1f)
        val bild = Bitmap.createScaledBitmap(roh, (roh.width * faktor).toInt().coerceAtLeast(1), (roh.height * faktor).toInt().coerceAtLeast(1), true)
        val pixel = IntArray(bild.width * bild.height)
        bild.getPixels(pixel, 0, bild.width, 0, 0, bild.width, bild.height)
        val breite = bild.width
        val hoehe = bild.height
        if (bild !== roh) bild.recycle()
        roh.recycle()
        fun schirmX(x: Int) = lage.left + x * lage.width() / breite
        fun schirmY(y: Int) = lage.top + y * lage.height() / hoehe
        val treffer = LiveKnopfBild.suche(pixel, breite, hoehe, dichte * faktor) { x, y ->
            schirmX(x) >= feld.centerX() && schirmY(y) >= feld.top && schirmY(y) <= feld.bottom + UNTER_FELD_DP * dichte
        } ?: return null
        return Point(schirmX(treffer.x), schirmY(treffer.y))
    }

    /** Der kleinste anklickbare Knoten unter dem Punkt; so trifft der Klick auch unter der Tastatur oder einer Einblendung. */
    private fun knotenBei(root: AccessibilityNodeInfo, punkt: Point): AccessibilityNodeInfo? {
        val offen = ArrayDeque<AccessibilityNodeInfo>()
        offen.add(root)
        var bester: AccessibilityNodeInfo? = null
        var klein = Long.MAX_VALUE
        var anzahl = 0
        while (offen.isNotEmpty() && ++anzahl <= KNOTEN_MAX) {
            val n = offen.removeFirst()
            val r = rahmen(n)
            if (n.isClickable && n.isEnabled && n.packageName == PAKET && r.contains(punkt.x, punkt.y)) {
                val flaeche = r.width().toLong() * r.height()
                if (flaeche < klein) { klein = flaeche; bester = n }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { offen.add(it) }
        }
        // Ein großer Treffer ist eine Fläche hinter dem Knopf, nicht der Knopf selbst.
        val grenze = 96 * Resources.getSystem().displayMetrics.density
        return bester?.takeIf { rahmen(it).height() <= grenze && rahmen(it).width() <= grenze }
    }

    /** Tippt nur, wenn an dieser Stelle wirklich das Claude-Fenster obenauf liegt, nie auf Tastatur oder andere Apps. */
    private fun tippen(dienst: AccessibilityService, fenster: AccessibilityWindowInfo, punkt: Point): Boolean {
        val oben = runCatching { dienst.windows }.getOrNull().orEmpty().sortedByDescending { it.layer }
            .firstOrNull { w -> Rect().also { w.getBoundsInScreen(it) }.contains(punkt.x, punkt.y) }
        if (oben?.id != fenster.id) return false
        val pfad = Path().apply { moveTo(punkt.x.toFloat(), punkt.y.toFloat()) }
        return dienst.dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(pfad, 0, 60)).build(), null, null,
        )
    }

    fun fehler(context: Context, grund: String) {
        status.value = grund
        Logbuch.system("Hey Claude nicht gestartet", grund)
        Toast.makeText(context, grund, Toast.LENGTH_LONG).show()
    }

    /**
     * Nach der Mikrofonfreigabe. Kein Rückfall auf Diktat oder ASSIST.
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
        // Die Tastatur springt sonst beim Öffnen hoch und verschiebt oder verdeckt den Knopf. Nur für die Dauer der Suche.
        val tastatur = dienst.softKeyboardController
        val tastaturAus = runCatching { tastatur.setShowMode(AccessibilityService.SHOW_MODE_HIDDEN) }.getOrDefault(false)
        val gestartet = try {
            dienst.startActivity(absicht())
            liveStarten(dienst, audio, ::erlaubt)
        } finally {
            if (tastaturAus) runCatching { tastatur.setShowMode(AccessibilityService.SHOW_MODE_AUTO) }
        }
        if (gestartet != null) return fehler(context, gestartet)
        status.value = "Claude-Gespräch läuft – Weckwörter pausieren"
        gespraechAbwarten(context, audio)
        status.value = ""
    }

    private fun telefoniert(audio: AudioManager) =
        audio.mode == AudioManager.MODE_RINGTONE || audio.mode == AudioManager.MODE_IN_CALL

    /**
     * Sucht den Live-Knopf und drückt ihn, bis Claude das Mikrofon hat. Weg 1: Beschriftung im Fensterbaum. Weg 2, wenn sie
     * fehlt oder sich geändert hat: Bildschirmfoto des Claude-Fensters. Ein Klick ohne Wirkung wird wiederholt, dann als Tipp auf
     * die Stelle. Rückgabe: null = Gespräch läuft, sonst der Grund.
     */
    private suspend fun liveStarten(dienst: AccessibilityService, audio: AudioManager, erlaubt: () -> Boolean): String? {
        fun jetzt() = SystemClock.elapsedRealtime()
        val beginn = jetzt()
        var ende = beginn + SUCHE_MS
        var sichtbarSeit = 0L
        var wegSeit = 0L
        var erneutGeoeffnet = false
        var ruheBis = 0L
        var letztesFoto = 0L
        var vorherOrt: Rect? = null
        var klicks = 0
        var letzterKlick = 0L
        var stand = "Claude ist nicht im Vordergrund erschienen."
        while (jetzt() < ende || (klicks > 0 && jetzt() - letzterKlick < MIKROFON_MS)) {
            if (!erlaubt()) return "Abgebrochen: Bildschirm gesperrt, Jarvis im Gespräch oder Bedienungshilfe aus."
            if (telefoniert(audio)) return "Abgebrochen: Das Telefon klingelt oder ein Anruf läuft."
            if (belegt(audio)) {
                // Frank hat selbst gedrückt oder eine andere App nimmt auf: nie dazwischenklicken, nur abwarten.
                if (klicks == 0) Logbuch.system("Hey Claude", "Mikrofon schon ohne Klick von Jarvis vergeben")
                return null
            }
            val blick = blick(dienst)
            if (blick == null) {
                vorherOrt = null
                // Claude war schon da und ist wieder weg: Frank hat die App gewechselt. Aufhören, die Tastatur gehört wieder ihm.
                if (sichtbarSeit != 0L) {
                    if (wegSeit == 0L) wegSeit = jetzt()
                    if (jetzt() - wegSeit >= WEG_MS) return "Abgebrochen: Claude ist nicht mehr vorn."
                }
                delay(80)
                continue
            }
            wegSeit = 0L
            if (sichtbarSeit == 0L) sichtbarSeit = jetzt()
            val sichtbar = jetzt() - sichtbarSeit
            // Nach einem Klick baut Claude das Gespräch auf. Steht derselbe leere neue Chat nach der Frist noch da, war er wirkungslos.
            if (klicks > 0 && (jetzt() - letzterKlick < WIRKUNG_MS || klicks >= KLICKS_MAX || !blick.ansicht.neuerChat)) {
                vorherOrt = null
                delay(200)
                continue
            }
            if (!chatPasst(blick.ansicht, sichtbar)) {
                stand = "Claude hat keinen neuen Chat geöffnet."
                vorherOrt = null
                // Der Link kam nicht an, etwa weil Claude noch startete: einmal erneut öffnen, nie nach einem Klick. Danach kurz
                // nicht klicken, sonst beendet der verspätete zweite Link das eben gestartete Gespräch.
                if (klicks == 0 && !erneutGeoeffnet && sichtbar >= ERNEUT_OEFFNEN_MS) {
                    erneutGeoeffnet = true
                    dienst.startActivity(absicht())
                    ruheBis = jetzt() + RUHE_MS
                    sichtbarSeit = 0L
                }
                delay(80)
                continue
            }
            if (klicks == 0) stand = "Live-Knopf im neuen Claude-Chat nicht gefunden."
            if (jetzt() < ruheBis) { delay(80); continue }
            var knopf = blick.ansicht.knopf
            val punkt: Point
            val weg: String
            if (knopf != null) {
                // Zwei gleiche Lagen nacheinander: Die Ansicht steht, nichts rutscht mehr weg.
                val ort = rahmen(knopf)
                if (ort != vorherOrt) { vorherOrt = ort; delay(60); continue }
                punkt = Point(ort.centerX(), ort.centerY())
                weg = "Beschriftung"
            } else {
                vorherOrt = null
                val feld = blick.ansicht.leeresFeld
                if (feld == null || sichtbar < FOTO_AB_MS || jetzt() - letztesFoto < FOTO_ABSTAND_MS) { delay(80); continue }
                letztesFoto = jetzt()
                val gefunden = knopfImBild(dienst, blick.fenster, feld)
                // Das Foto dauert: Nur wenn sich seither nichts verschoben hat und das Feld leer blieb, gilt die Stelle noch.
                val danach = gefunden?.let { blick(dienst) }
                if (gefunden == null || danach == null || danach.fenster.id != blick.fenster.id || danach.ansicht.leeresFeld != feld ||
                    !chatPasst(danach.ansicht, sichtbar)) { delay(80); continue }
                punkt = gefunden
                knopf = withContext(Dispatchers.Default) { knotenBei(danach.root, punkt) }
                weg = "Bildschirmfoto"
            }
            currentCoroutineContext().ensureActive()
            if (!erlaubt() || belegt(audio)) continue
            // Der zweite Versuch tippt auf die Stelle: Manche Ansichten melden den Klick als erledigt, ohne etwas zu tun.
            val ziel = knopf
            val nummer = klicks
            val ok = withContext(Dispatchers.Default) {
                if (ziel == null || nummer % 2 == 1) tippen(dienst, blick.fenster, punkt)
                else ziel.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            vorherOrt = null
            if (!ok) { delay(120); continue }
            klicks++
            letzterKlick = jetzt()
            ende = maxOf(ende, letzterKlick + MIKROFON_MS)
            status.value = "Warte auf Claudes Mikrofon …"
            stand = "Claude hat das Mikrofon nicht übernommen. Bitte die App prüfen."
            Logbuch.system("Hey Claude Live-Knopf", "Klick $klicks über $weg nach ${letzterKlick - beginn} ms")
            if (klicks >= KLICKS_MAX) ende = letzterKlick
        }
        return stand
    }

    /**
     * Neuer Chat: Inkognito-Schalter oder Begrüßung. Nach der Frist reicht „Claude fragen“ ohne jedes Zeichen eines Verlaufs, etwa wenn
     * Claude den Schalter umbenennt. Nie ohne dieses Feld: Eine Claude-Code-Sitzung hat unten rechts denselben Live-Knopf.
     */
    private fun chatPasst(ansicht: Ansicht, sichtbar: Long) =
        !ansicht.antwortFeld && (ansicht.neuerChat || (ansicht.frageFeld && !ansicht.alterChat && sichtbar >= OHNE_NACHWEIS_MS))

    private const val KNOTEN_MAX = 1_500
    private const val SUCHE_MS = 20_000L
    private const val ERNEUT_OEFFNEN_MS = 3_000L
    private const val OHNE_NACHWEIS_MS = 5_000L
    private const val RUHE_MS = 1_500L
    /** So lange darf das Claude-Fenster fehlen, etwa beim Auf- und Zuklappen. */
    private const val WEG_MS = 2_000L
    private const val UNTER_FELD_DP = 96
    private const val FOTO_AB_MS = 1_500L
    /** Android weist Fotos in kürzerem Abstand als 333 ms ab. */
    private const val FOTO_ABSTAND_MS = 700L
    private const val WIRKUNG_MS = 4_000L
    private const val MIKROFON_MS = 10_000L
    private const val KLICKS_MAX = 3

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
