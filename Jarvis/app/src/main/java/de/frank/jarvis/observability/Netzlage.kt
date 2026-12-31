package de.frank.jarvis.observability

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.TelephonyManager
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Die tatsächliche Internetlage für ganz Jarvis (Handy und Tablet): ob gerade nutzbares Internet da ist und wie eine Verbindungsstörung
 * einzuordnen ist, bevor sie als Jarvis-Fehler gemeldet wird.
 *
 * - [nutzbar]: aktives Netz mit Internet, vom System geprüft (VALIDATED) und nicht gesperrt (Schlafmodus). Eingeschaltetes Mobilfunk oder
 *   verbundenes WLAN allein genügt nicht. Vor internetabhängigen Hintergrundaufgaben fragen.
 * - Netzwechsel merkt sich ein passiver Rückruf (kostet weder Akku noch Daten); so fallen auch kurze Abbrüche und Wiederverbindungen auf.
 * - Eine kurze Probe an zwei unabhängige Ziele (Google und Cloudflare, je 204 ohne Inhalt) nur bei einem Transportfehler trotz bestätigtem
 *   Netz, höchstens einmal je Minute und nie während eines Sprachgesprächs.
 * - [einordnen] entscheidet auf eigenem Faden: Netzunterbrechung (Logbuch-Art „netz“, keine Meldung) oder echte Störung (bisheriger Weg:
 *   Logbuch-Fehler mit Meldung, ergänzt um die Netzlage). Ist das Netz in Ordnung, wartet die Entscheidung eine kurze Nachfrist ab, damit
 *   ein schwaches Netz, das mehrere Dienste zugleich trifft, nicht als Störung eines einzelnen Anbieters gemeldet wird.
 */
object Netzlage {
    private const val TAG = "JarvisNetzlage"
    /** So lange vor (und während der Nachfrist nach) einer Störung zählt ein Netzabbruch als ihr Grund. */
    private const val FENSTER_MS = 60_000L
    private const val NACHFRIST_MS = 90_000L
    private const val ANDERE_MS = 5 * 60_000L
    private const val SONDE_GILT_MS = 60_000L
    private const val SONDE_ZEITLIMIT_MS = 4_000
    private val SONDEN = listOf("https://www.gstatic.com/generate_204", "https://cp.cloudflare.com/generate_204")

    @Volatile private var app: Context? = null
    @Volatile private var blockiert = false
    @Volatile private var zuletztNutzbar: Boolean? = null
    @Volatile private var sondeZeit = 0L
    @Volatile private var sondeOk: Boolean? = null
    /** Wechsel der Nutzbarkeit (Wanduhr, nutzbar), höchstens 40. */
    private val wechsel = ArrayDeque<Pair<Long, Boolean>>()
    /** Transportfehler je Funktion (Wanduhr, Funktion), höchstens 60. */
    private val stoerungen = ArrayDeque<Pair<Long, String>>()
    private val faden = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "jarvis-netzlage").apply { isDaemon = true } }

    val bereit: Boolean get() = app != null

    fun starte(context: Context) {
        if (app != null) return
        synchronized(this) {
            if (app != null) return
            val ctx = context.applicationContext
            app = ctx
            runCatching {
                ctx.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        // Internet gemeldet, aber (noch) nicht bestätigt: offen lassen, das entscheidet [nutzbar] per Probe.
                        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) || blockiert) merke(false, ausSystem = true)
                        else if (nutzbar(caps)) merke(true, ausSystem = true)
                    }
                    override fun onLost(network: Network) = merke(false, ausSystem = true)
                    override fun onBlockedStatusChanged(network: Network, gesperrt: Boolean) {
                        blockiert = gesperrt
                        merke(!gesperrt && systemNutzbar(ctx) == true, ausSystem = true)
                    }
                })
            }.onFailure { Log.w(TAG, "Netz-Rückruf nicht möglich", it) }
            zuletztNutzbar = systemNutzbar(ctx) == true
        }
    }

    private fun nutzbar(caps: NetworkCapabilities?): Boolean =
        caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    /** [ausSystem]: Wechsel vom System gemeldet (dann gilt eine alte Probe nicht mehr); sonst aus [nutzbar] beobachtet, etwa nach Ablauf einer gescheiterten Probe. */
    private fun merke(nutzbar: Boolean, ausSystem: Boolean) {
        if (zuletztNutzbar == nutzbar) return
        zuletztNutzbar = nutzbar
        if (ausSystem) sondeZeit = 0L
        synchronized(wechsel) {
            wechsel.addLast(System.currentTimeMillis() to nutzbar)
            while (wechsel.size > 40) wechsel.removeFirst()
        }
        Logbuch.netz(if (nutzbar) "Internet wieder nutzbar" else "Internet nicht nutzbar", zustandText())
    }

    /**
     * Ist gerade nutzbares Internet da? Fragt das System frisch (der Rückruf kann kurz nachhinken). Eine gescheiterte Probe der letzten
     * Minute zählt mit: verbunden ohne Internetzugang. Ohne gestarteten Zustand im Zweifel true, damit nichts grundlos liegen bleibt.
     */
    fun nutzbar(context: Context? = app): Boolean {
        val ctx = context?.applicationContext ?: return true
        val ergebnis = when (systemNutzbar(ctx)) {
            false -> false
            // Internet gemeldet, aber vom System nicht bestätigt (gesperrte Prüfadresse, Privates DNS, manche VPN): die Probe entscheidet.
            // Auf dem Hauptfaden und im Sprachgespräch wird nicht geprobt, dann im Zweifel nutzbar wie bisher.
            null -> if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) true else sonde() != false
            true -> !(sondeOk == false && System.currentTimeMillis() - sondeZeit < SONDE_GILT_MS)
        }
        // Beobachteter Wechsel (etwa Ende einer gescheiterten Probe) zählt fürs Nachholen zurückgestellter Aufgaben.
        if (app != null) merke(ergebnis, ausSystem = false)
        return ergebnis
    }

    /** true = Internet vom System bestätigt, null = Internet gemeldet, aber nicht bestätigt, false = kein Internet oder gesperrt. */
    private fun systemNutzbar(ctx: Context): Boolean? = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        when {
            caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) || blockiert || gesperrtAlt(cm) -> false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> true
            else -> null
        }
    }.getOrDefault(true)

    @Suppress("DEPRECATION")
    private fun gesperrtAlt(cm: ConnectivityManager): Boolean =
        cm.activeNetworkInfo?.detailedState == android.net.NetworkInfo.DetailedState.BLOCKED

    /** Wanduhrzeit, seit der das Internet zuletzt wieder nutzbar wurde (0 = kein Wechsel bekannt). Zum Nachholen zurückgestellter Aufgaben. */
    fun wiederDaSeit(): Long = synchronized(wechsel) { wechsel.lastOrNull { it.second }?.first ?: 0L }

    /** Kurzer Zustand fürs Logbuch, ohne Adressen: Netzart, geprüft, Signal. */
    fun zustandText(context: Context? = app): String {
        val ctx = context ?: return "unbekannt"
        return runCatching {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "kein aktives Netz" + if (blockiert) " (gesperrt)" else ""
            val art = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WLAN"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobilfunk"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Kabel"
                else -> "anderes Netz"
            } + if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) " über VPN" else ""
            val geprueft = if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "Internet bestätigt" else "ohne bestätigtes Internet"
            "$art, $geprueft" + (if (blockiert) ", gesperrt" else "") + (if (signalSchwach(ctx, caps)) ", schwacher Empfang" else "")
        }.getOrDefault("unbekannt")
    }

    private fun signalSchwach(ctx: Context, caps: NetworkCapabilities): Boolean = runCatching {
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                (ctx.getSystemService(TelephonyManager::class.java)?.signalStrength?.level ?: 4) <= 1
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                caps.signalStrength != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED && caps.signalStrength < -82
            else -> false
        }
    }.getOrDefault(false)

    private fun signalSchwach(): Boolean {
        val ctx = app ?: return false
        return runCatching { val cm = ctx.getSystemService(ConnectivityManager::class.java); cm.getNetworkCapabilities(cm.activeNetwork)?.let { signalSchwach(ctx, it) } ?: false }.getOrDefault(false)
    }

    /** Netzlage für eine Störung um [zeit]: Abbruch zwischen [zeit] − Fenster und jetzt, andere gestörte Funktionen im Umkreis. */
    private fun lage(funktion: String, fehler: Throwable, zeit: Long, sonde: Boolean?): NetzEinordnung.Lage {
        val jetzt = System.currentTimeMillis()
        val abbruch = synchronized(wechsel) { wechsel.any { (z, n) -> !n && z in (zeit - FENSTER_MS)..jetzt } }
        val andere = synchronized(stoerungen) { stoerungen.filter { (z, f) -> f != funktion && z in (zeit - ANDERE_MS)..(jetzt) }.map { it.second }.toSet().size }
        return NetzEinordnung.Lage(nutzbar(), abbruch, sonde, andere, signalSchwach(), NetzEinordnung.vomGeraetGetrennt(fehler))
    }

    /** Kurze Internetprobe an zwei unabhängige Ziele; eine Minute gemerkt, nie im Sprachgespräch (dann null). Läuft nur auf [faden]. */
    @Synchronized
    private fun sonde(): Boolean? {
        if (System.currentTimeMillis() - sondeZeit < SONDE_GILT_MS) return sondeOk
        if (de.frank.jarvis.speech.GespraechsFokus.sprachmodus || de.frank.jarvis.speech.GespraechsFokus.aufnahme) return null
        val ok = SONDEN.any { adresse ->
            runCatching {
                val v = URL(adresse).openConnection() as HttpURLConnection
                try {
                    v.connectTimeout = SONDE_ZEITLIMIT_MS; v.readTimeout = SONDE_ZEITLIMIT_MS; v.instanceFollowRedirects = false; v.useCaches = false
                    v.responseCode == 204
                } finally { v.disconnect() }
            }.getOrDefault(false)
        }
        sondeOk = ok
        sondeZeit = System.currentTimeMillis()
        return ok
    }

    /**
     * Ordnet einen Transportfehler ins Internet ein (von [Logbuch.fehler]). Netzbedingt: Logbuch-Eintrag der Art „netz“ ohne Meldung.
     * Sonst über [weiter] der bisherige Fehlerweg, ergänzt um die Netzlage in den Einzelheiten.
     */
    internal fun einordnen(funktion: String, fehler: Throwable, details: String, zeit: Long, weiter: (zusatz: String) -> Unit) {
        synchronized(stoerungen) {
            stoerungen.addLast(zeit to funktion)
            while (stoerungen.size > 60) stoerungen.removeFirst()
        }
        val zustand = zustandText()
        runCatching {
            faden.execute {
                runCatching {
                    val sofort = lage(funktion, fehler, zeit, null)
                    var ursache = NetzEinordnung.einordnen(sofort)
                    if (ursache == NetzEinordnung.Ursache.ANBIETER) ursache = NetzEinordnung.einordnen(sofort.copy(sonde = sonde()))
                    if (ursache.netzbedingt) return@runCatching abschliessen(funktion, fehler, details, zeit, ursache, zustand, weiter)
                    // Netz sieht gut aus: kurze Nachfrist, ob andere Dienste mitbetroffen sind oder das Netz doch wegbricht. Vorläufiger
                    // Eintrag sofort, damit die Störung auch bei einem Prozessende in der Nachfrist im Logbuch steht.
                    Logbuch.schreibe(Logbuch.Art.NETZ, "Verbindungsstörung, Einordnung folgt: $funktion",
                        "${fehler.javaClass.simpleName}: ${fehler.message.orEmpty()}".take(300) + " ($zustand)", zeit = zeit)
                    faden.schedule({
                        runCatching {
                            val spaeter = lage(funktion, fehler, zeit, sondeOk.takeIf { System.currentTimeMillis() - sondeZeit < SONDE_GILT_MS } ?: sonde())
                            abschliessen(funktion, fehler, details, zeit, NetzEinordnung.einordnen(spaeter), zustand, weiter)
                        }.onFailure { Log.w(TAG, "Einordnung nach Nachfrist gescheitert", it); weiter("") }
                    }, NACHFRIST_MS, TimeUnit.MILLISECONDS)
                }.onFailure { Log.w(TAG, "Einordnung gescheitert", it); weiter("") }
            }
        }.onFailure { weiter("") }
    }

    private fun abschliessen(funktion: String, fehler: Throwable, details: String, zeit: Long, ursache: NetzEinordnung.Ursache, zustand: String, weiter: (String) -> Unit) {
        val netzText = "Netzlage: ${ursache.text} ($zustand)"
        if (ursache.netzbedingt) {
            Logbuch.schreibe(Logbuch.Art.NETZ, "Netzunterbrechung: $funktion",
                listOfNotNull(netzText, details.takeIf { it.isNotEmpty() }, "${fehler.javaClass.simpleName}: ${fehler.message.orEmpty()}").joinToString(" | "), zeit = zeit)
        } else weiter(netzText)
    }
}
