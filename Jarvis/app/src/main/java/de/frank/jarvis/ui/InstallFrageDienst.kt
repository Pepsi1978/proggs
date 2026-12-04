package de.frank.jarvis.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.meldung.Meldungen
import de.frank.jarvis.meldung.Meldungsarten
import de.frank.jarvis.observability.Logbuch
import de.frank.jarvis.speech.Ansage
import de.frank.jarvis.speech.GespraechsFokus
import de.frank.jarvis.ui.theme.JarvisTheme
import de.frank.jarvis.ui.theme.LocalFarben
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Fragt vor einer adb-Installation, wann sie starten soll, damit sie keine laufende Aufnahme abbricht: als Overlay über
 * jeder App, ohne den Fokus zu nehmen, sodass die App darunter bedienbar bleibt. Werkzeuge/jarvis-install startet den
 * Dienst, liest aus [DATEI] erst „offen“ oder „fehler“ und dann die Antwort und installiert selbst, ohne Antwort nach
 * [FRIST_S] Sekunden; Warten und Installieren laufen am Rechner, weil Jarvis dabei beendet wird.
 */
class InstallFrageDienst : Service(), SavedStateRegistryOwner {

    private val lebenszyklus = LifecycleRegistry(this)
    private val speicher = SavedStateRegistryController.create(this)
    private var ansicht: ComposeView? = null
    private var kennung by mutableStateOf("")
    /** Name der App, die installiert werden soll (vom Skript aus der APK gelesen); ältere Skripte schicken keinen: dann Jarvis. */
    private var appName by mutableStateOf("Jarvis")
    /** true = die App ist auf diesem Gerät noch nicht installiert. */
    private var erstinstallation by mutableStateOf(false)
    /**
     * Sammelfrage (ab 1.8.979): mehrere APKs desselben Laufs, je Name mit true = Erstinstallation. Leer = Einzelfrage mit
     * [appName] und den bisherigen Sätzen. Eine Antwort gilt für alle Apps dieses Laufs.
     */
    private var sammlung by mutableStateOf(emptyList<Pair<String, Boolean>>())
    private var ansage: Job? = null
    /** Ende der Frist auf der Uhr, die auch im Tiefschlaf weiterläuft; eine neue Anfrage (andere Kennung) beginnt von vorn. */
    private var fristEnde = 0L

    override val lifecycle: Lifecycle get() = lebenszyklus
    override val savedStateRegistry: SavedStateRegistry get() = speicher.savedStateRegistry

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        speicher.performRestore(null)
        lebenszyklus.currentState = Lifecycle.State.RESUMED
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val neueKennung = intent?.getStringExtra(EXTRA_KENNUNG).orEmpty()
        // Doppelt zugestellt, nachdem schon geantwortet wurde: nicht erneut fragen, sonst überschriebe „offen“ die Antwort.
        // Beendet wird erst nach startForeground: Ein per startForegroundService gestarteter Dienst ohne diesen Aufruf
        // riss sonst den ganzen Jarvis-Prozess samt laufender Aufnahme mit.
        val schonBeantwortet = beantwortet(neueKennung)
        val neueFrage = ansicht == null || neueKennung != kennung
        kennung = neueKennung
        appName = intent?.getStringExtra(EXTRA_APP)?.trim()?.takeIf { it.isNotEmpty() } ?: "Jarvis"
        erstinstallation = intent?.getBooleanExtra(EXTRA_ERST, false) ?: false
        val namen = intent?.getStringExtra(EXTRA_APPS).orEmpty().split('|').map { it.trim() }
        val erste = intent?.getStringExtra(EXTRA_ERST_JE).orEmpty()
        sammlung = if (namen.count { it.isNotEmpty() } > 1) {
            namen.mapIndexedNotNull { i, n -> n.takeIf { it.isNotEmpty() }?.let { it to (erste.getOrNull(i) == '1') } }
        } else emptyList()
        if (neueFrage) fristEnde = SystemClock.elapsedRealtime() + FRIST_S * 1_000L
        // Ein abgelehnter Vordergrundstart darf nie den Prozess und damit eine laufende Aufnahme mitreißen. Ein per
        // startForegroundService gestarteter Dienst, der ohne startForeground endet, bringt Android zum Absturz des ganzen
        // Prozesses; deshalb ein zweiter Versuch mit schlichter Benachrichtigung und den Typen aus dem Manifest.
        val gestartet = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(BENACHRICHTIGUNG, hinweis(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
            } else {
                startForeground(BENACHRICHTIGUNG, hinweis())
            }
        }.recoverCatching { erster ->
            Logbuch.fehler("Installationsfrage: Vordergrundstart abgelehnt, zweiter Versuch", erster, melden = false)
            startForeground(BENACHRICHTIGUNG, Notification.Builder(this, KANAL).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Installationsfrage").build())
        }.onFailure { Logbuch.fehler("Installationsfrage: Vordergrundstart abgelehnt", it) }.isSuccess
        when {
            schonBeantwortet -> stopSelf()
            !gestartet -> scheitere()
            !SprachBlase.darf(this) -> {
                Logbuch.fehler("Installationsfrage: Overlay-Recht fehlt", null)
                scheitere()
            }
            ansicht != null || zeige() -> {
                if (neueFrage) kuendigeAn()
                schreibe("offen")
            }
            else -> scheitere()
        }
        return START_NOT_STICKY
    }

    /** Die Restzeit zählt hier das System selbst herunter: Sie bleibt auch sichtbar, wo das Overlay nicht erscheint, etwa auf dem Sperrbildschirm. */
    private fun hinweis(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(KANAL, "Installationsfrage", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, KANAL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(
                when {
                    sammlung.isNotEmpty() -> "${sammlung.size} Apps warten auf deine Antwort zur Installation"
                    erstinstallation -> "$appName wartet auf deine Antwort zur Installation"
                    else -> "Neue $appName-Version wartet auf deine Antwort"
                },
            )
            .setContentText("Ohne Antwort startet die Installation, wenn die Zeit abgelaufen ist.")
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setWhen(System.currentTimeMillis() + (fristEnde - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .build()
    }

    /** Meldet dem Skript, dass keine Frage erscheint: Es installiert dann nicht. */
    private fun scheitere() {
        schreibe("fehler")
        stopSelf()
    }

    private fun zeige(): Boolean {
        val einst = Einstellungen.get(this)
        val neu = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@InstallFrageDienst)
            setViewTreeSavedStateRegistryOwner(this@InstallFrageDienst)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(this@InstallFrageDienst))
            setContent {
                JarvisTheme(einst.modus, einst.design) {
                    Frage(kennung, onWahl = ::antworte, onFristAbgelaufen = { erledigt(kennung); stopSelf() })
                }
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            title = "Jarvis-Installationsfrage"
        }
        return runCatching { getSystemService(WindowManager::class.java).addView(neu, lp) }
            .onSuccess { ansicht = neu }
            .onFailure { Logbuch.fehler("Installationsfrage ließ sich nicht einblenden", it) }
            .isSuccess
    }

    /**
     * Stimme, Lautstärke und Satz wie unter Einstellungen → Benachrichtigungen. Bei laufender Aufnahme oder laufendem Gespräch
     * bleibt es beim Fenster: Die Stimme landete sonst in der Mitschrift, und genau die soll die Frage schützen. Beginnt so etwas
     * während der Ansage oder wird sie abgeschaltet, verstummt sie. Sie unterbricht ein laufendes Vorlesen: Ohne Antwort beendete
     * die Installation es ohnehin. Ein Fehler hier darf nie die Frage oder eine laufende Aufnahme mitreißen.
     */
    private fun kuendigeAn() {
        runCatching {
            val art = Meldungsarten.INSTALLFRAGE
            if (!Meldungen.an(this, art) || GespraechsFokus.aufnahme || GespraechsFokus.stilleHinweise || Meldungen.inRuhe(this, art) || ansage?.isActive == true) return
            val profil = Meldungen.profil(this, art)
            // Derselbe Satz wie bisher bei Jarvis, nur mit dem Namen der App statt „Jarvis“ (Franks Vorgabe, wörtlich).
            // Die Sammelfrage hat eigene Sätze in der Mehrzahl; ein eigener Einzeltext mit „{name}“ passt dort grammatisch nicht.
            val satz = if (sammlung.isNotEmpty()) {
                "${sammelTeil(gross = true)} sind für das ${de.frank.jarvis.data.Geraet.wort} " +
                    (if (sammlung.all { it.second }) "zur Installation verfügbar" else "verfügbar") +
                    ". Bitte wähle im Jarvis-Fenster, wann sie installiert werden sollen. Ohne Antwort startet die Installation gleich von selbst."
            } else if (erstinstallation) {
                "$appName ist für das ${de.frank.jarvis.data.Geraet.wort} zur Installation verfügbar. Bitte wähle im Jarvis-Fenster, wann sie installiert werden soll. Ohne Antwort startet sie gleich von selbst."
            } else {
                profil.sprechtext(appName).replace("Jarvis-Version", "$appName-Version")
            }
            val titel = when {
                sammlung.isNotEmpty() -> "${sammlung.size} Apps installieren"
                erstinstallation -> "$appName installieren"
                else -> "$appName-Update"
            }
            Meldungen.ereignis(this, art, ANSAGE_NUMMER, titel, satz, vorlesen = false)
            ansage = lifecycleScope.launch {
                val stimme = launch {
                    while (de.frank.jarvis.meldung.WeckerTon.klingelt(ANSAGE_NUMMER)) delay(200L)
                    if (!sollSprechen()) return@launch
                    runCatching { Ansage.sprichUndWarte(this@InstallFrageDienst, "ansage", titel, satz, profil.lautstaerke, profil.stimmWahl) }
                        .onFailure { if (it !is CancellationException) Logbuch.fehler("Installationsfrage: Ansage gescheitert", it) }
                }
                while (stimme.isActive) {
                    if (!sollSprechen()) stimme.cancel()
                    delay(200)
                }
            }
        }.onFailure { Logbuch.fehler("Installationsfrage: Ansage gescheitert", it) }
    }

    /** Frage im Fenster: wörtlich wie bisher bei Jarvis, nur mit dem echten App-Namen; mehrere Apps in einer Sammelfrage. */
    private fun frageSatz() = when {
        sammlung.isNotEmpty() ->
            if (sammlung.all { it.second }) "${aufzaehlung(sammlung.map { it.first })} können neu installiert werden. Jetzt installieren?"
            else "${sammelTeil(gross = true)} können installiert werden. Jetzt installieren?"
        erstinstallation -> "$appName kann neu installiert werden. Jetzt installieren?"
        else -> "Eine neue $appName-Version kann installiert werden. Jetzt installieren?"
    }

    /**
     * „Neue Versionen von A und B“, nur Erstinstallationen „A und B“, gemischt „Neue Versionen von A und die neue App C“.
     */
    private fun sammelTeil(gross: Boolean): String {
        val updates = sammlung.filter { !it.second }.map { it.first }
        val neue = sammlung.filter { it.second }.map { it.first }
        if (updates.isEmpty()) return aufzaehlung(neue)
        val teil = "${if (gross) "Neue" else "neue"} Versionen von ${aufzaehlung(updates)}"
        if (neue.isEmpty()) return teil
        return "$teil und ${if (neue.size == 1) "die neue App" else "die neuen Apps"} ${aufzaehlung(neue)}"
    }

    private fun aufzaehlung(namen: List<String>) =
        if (namen.size <= 1) namen.joinToString() else namen.dropLast(1).joinToString(", ") + " und " + namen.last()

    /**
     * Ist diese Frage schon erledigt (beantwortet oder abgelaufen)? Im Speicher, solange der Prozess lebt (das Skript löscht die
     * Datei am Ende), sonst an einer Minuten-Antwort in der Datei.
     */
    private fun beantwortet(k: String): Boolean = k.isNotEmpty() && (k in ERLEDIGT || runCatching {
        val zeile = File(checkNotNull(getExternalFilesDir(null)), DATEI).takeIf { it.exists() }?.readText()?.trim().orEmpty()
        zeile.startsWith("$k ") && zeile.removePrefix("$k ").toIntOrNull() != null
    }.getOrDefault(false))

    private fun erledigt(k: String) {
        if (k.isEmpty()) return
        ERLEDIGT.add(k)
        while (ERLEDIGT.size > 20) ERLEDIGT.remove(ERLEDIGT.first())
    }

    private fun sollSprechen() = Meldungen.vorlesenAn(this, Meldungsarten.INSTALLFRAGE) && !GespraechsFokus.aufnahme && !GespraechsFokus.stilleHinweise

    /**
     * Das Fenster bleibt offen, wenn die Antwort nicht ankäme: Sonst installierte das Skript trotz gewählter Verzögerung.
     * Nach Ablauf der Frist zählt kein Tipp mehr (etwa wenn das Fenster im Tiefschlaf zu spät schließt): Das Skript hat dann
     * schon „keine Antwort“ gewertet und installiert, eine noch geschriebene Wahl würde nur scheinbar gelten.
     */
    private fun antworte(minuten: Int) {
        if (SystemClock.elapsedRealtime() >= fristEnde) {
            erledigt(kennung)
            stopSelf()
            return
        }
        // Vor dem Schreiben als erledigt merken: Ein doppelt zugestellter Start bis zum onDestroy schriebe sonst „offen“ über die Wahl.
        erledigt(kennung)
        if (schreibe("$minuten")) stopSelf() else ERLEDIGT.remove(kennung)
    }

    /** Erst vollständig schreiben, dann umbenennen: Das Skript fragt laufend ab und darf nie eine halbe Zeile lesen. */
    private fun schreibe(wert: String): Boolean = runCatching {
        val ordner = checkNotNull(getExternalFilesDir(null)) { "kein externer Speicher" }
        val teil = File(ordner, "$DATEI.teil")
        teil.writeText("$kennung $wert")
        check(teil.renameTo(File(ordner, DATEI))) { "Umbenennen gescheitert" }
    }.onFailure { Logbuch.fehler("Installationsfrage: Datei nicht geschrieben", it) }.isSuccess

    override fun onDestroy() {
        de.frank.jarvis.meldung.WeckerTon.stopp(ANSAGE_NUMMER)
        getSystemService(NotificationManager::class.java).cancel(ANSAGE_NUMMER)
        ansicht?.let { v -> runCatching { getSystemService(WindowManager::class.java).removeViewImmediate(v) } }
        ansicht = null
        // Bricht auch die Ansage ab: Nach der Antwort ist sie überholt, sie verstummt, und die Lautstärke geht zurück.
        lebenszyklus.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private companion object {
        const val EXTRA_KENNUNG = "kennung"
        const val EXTRA_APP = "app"
        const val EXTRA_ERST = "erst"
        const val EXTRA_APPS = "apps"
        const val EXTRA_ERST_JE = "erst_je"
        const val DATEI = "install-antwort.txt"
        const val KANAL = "jarvis_installationsfrage"
        const val BENACHRICHTIGUNG = 4310
        const val ANSAGE_NUMMER = 4492
        const val FRIST_S = 30
        /** Zuletzt erledigte Kennungen (älteste zuerst); nur im Hauptthread benutzt. */
        val ERLEDIGT = LinkedHashSet<String>()
    }

    @Composable
    private fun Frage(kennung: String, onWahl: (Int) -> Unit, onFristAbgelaufen: () -> Unit) {
        val f = LocalFarben.current
        val form = RoundedCornerShape(f.radius)
        var rest by remember { mutableIntStateOf(FRIST_S) }
        // Die Restzeit kommt aus der Uhr statt aus gezählten Schritten: Ein verspäteter Schritt, etwa bei gesperrtem Handy, verfälscht sie sonst dauerhaft.
        LaunchedEffect(kennung) {
            while (true) {
                val bleibt = fristEnde - SystemClock.elapsedRealtime()
                rest = ((bleibt + 999) / 1_000).toInt().coerceAtLeast(0)
                if (bleibt <= 0) break
                delay((bleibt % 1_000).takeIf { it > 0 } ?: 1_000L)
            }
            onFristAbgelaufen()
        }
        // Der Rand um die Karte gibt dem Schatten Platz; das Fenster schneidet sonst ab.
        Box(Modifier.padding(16.dp)) {
            Column(
                Modifier
                    .widthIn(max = 360.dp)
                    .shadow(16.dp, form)
                    .background(f.hgUnten, form)
                    .border(1.5.dp, f.primaer, form)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(frageSatz(), color = f.text)
                Text("Ohne Antwort startet die Installation in $rest Sekunden.", color = f.textLeise)
                (0..5).chunked(2).forEach { reihe ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        reihe.forEach { minuten ->
                            val breite = Modifier.weight(1f)
                            val rand = PaddingValues(horizontal = 4.dp)
                            val text = when (minuten) {
                                0 -> "Sofort"
                                1 -> "In 1 Minute"
                                else -> "In $minuten Minuten"
                            }
                            if (minuten == 0) {
                                Button(
                                    { onWahl(0) }, breite, contentPadding = rand,
                                    colors = ButtonDefaults.buttonColors(containerColor = f.primaer, contentColor = f.aufPrimaer),
                                ) { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            } else {
                                OutlinedButton(
                                    { onWahl(minuten) }, breite, contentPadding = rand,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = f.text),
                                ) { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                }
            }
        }
    }
}
