package de.frank.jarvis.govee

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.data.Geraet
import de.frank.jarvis.govee.GoveeProtokoll.Modus
import de.frank.jarvis.observability.Logbuch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Franks Schlafzimmerlampe (Govee H6022) ohne Govee-App: zuerst direkt vom Handy per Bluetooth, sonst über den Mac zu Hause (Brücke, jarvis_govee.py,
 * POST /geraet/govee). Die Lampe nimmt nur eine Bluetooth-Verbindung gleichzeitig an, deshalb nie Handy und Mac zugleich (anders als die LED-Streifen).
 * Die Govee-App darf dabei nicht verbunden sein.
 *
 * Gemerkter Zustand (prefs „govee“): an, Helligkeit, Modus, Farbe, Kelvin, Szene, Musik; gelesen wird er nach jedem Schalten von der Lampe zurück.
 */
object GoveeLampe {
    const val NAME_VORSATZ = "Govee_H6022"
    const val ANZEIGE_NAME = "Schlafzimmerlampe"
    private const val SUCHE_MS = 6_000L
    private const val LEERLAUF_MS = 15_000L

    val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class Zustand(
        val an: Boolean? = null, val hell: Int = 50, val modus: Modus = Modus.FARBE, val rgb: Int = 0xFFA307, val kelvin: Int = 3000,
        val szene: Int = 0, val szeneName: String = "", val musik: Int = 0x39, val empfindlichkeit: Int = 80,
    ) {
        fun json(): String = JSONObject().put("an", an).put("hell", hell).put("modus", modus.name).put("rgb", rgb).put("kelvin", kelvin)
            .put("szene", szene).put("szeneName", szeneName).put("musik", musik).put("empf", empfindlichkeit).toString()

        fun text(): String {
            val was = when (modus) {
                Modus.FARBE -> "Farbe #%06X".format(rgb)
                Modus.WEISS -> "Weiß $kelvin Kelvin"
                Modus.SZENE -> "Szene ${szeneName.ifBlank { "$szene" }}"
                Modus.MUSIK -> "Musikmodus ${GoveeProtokoll.MUSIK.firstOrNull { it.second == musik }?.first ?: "$musik"}"
                Modus.ANDERS -> "eigener Modus"
            }
            return when (an) { false -> "aus"; else -> "an, $hell Prozent, $was" }
        }

        companion object {
            fun aus(s: String?): Zustand? = runCatching {
                val j = JSONObject(s ?: return null)
                Zustand(if (j.isNull("an")) null else j.getBoolean("an"), j.optInt("hell", 50), runCatching { Modus.valueOf(j.optString("modus")) }.getOrDefault(Modus.FARBE),
                    j.optInt("rgb", 0xFFA307), j.optInt("kelvin", 3000), j.optInt("szene"), j.optString("szeneName"), j.optInt("musik", 0x39), j.optInt("empf", 80))
            }.getOrNull()
        }
    }

    data class Bericht(val ok: Boolean, val text: String, val weg: String = "", val zeit: Long = System.currentTimeMillis())

    var zustand by mutableStateOf<Zustand?>(null)
    var laeuft by mutableStateOf(false)
    var letzterBericht by mutableStateOf<Bericht?>(null)

    private fun p(c: Context) = c.applicationContext.getSharedPreferences("govee", Context.MODE_PRIVATE)
    fun gemerkt(c: Context): Zustand = Zustand.aus(p(c).getString("zustand", null)) ?: Zustand()
    fun laden(c: Context) { if (zustand == null) zustand = gemerkt(c) }
    private fun merken(c: Context, z: Zustand) { zustand = z; p(c).edit().putString("zustand", z.json()).apply() }

    fun erlaubt(c: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        (c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            c.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED)

    private val sperre = Mutex()

    // ------------------------------------------------------------------ Öffentliche Befehle

    suspend fun an(c: Context, hell: Int? = null): Bericht {
        val rahmen = listOf(GoveeProtokoll.an(true)) + (hell?.let { listOf(GoveeProtokoll.helligkeit(it)) } ?: emptyList())
        return schalten(c, rahmen, "an") { it.copy(an = true, hell = hell ?: it.hell) }
    }

    /** [nurMac]: Frank ist weg (Umkreis), das Handy erreicht die Lampe sicher nicht; gleich den Mac nehmen statt 10 s zu warten. */
    /** [vonAusschaltung]: die automatische Ausschaltung nach dem Wecklicht selbst; jeder andere Befehl hebt diese auf. */
    suspend fun aus(c: Context, nurMac: Boolean = false, vonAusschaltung: Boolean = false): Bericht =
        schalten(c, listOf(GoveeProtokoll.an(false)), "aus", nurMac, vonAusschaltung) { it.copy(an = false) }

    suspend fun helligkeit(c: Context, prozent: Int): Bericht {
        val h = prozent.coerceIn(1, 100)
        return schalten(c, listOf(GoveeProtokoll.an(true), GoveeProtokoll.helligkeit(h)), "auf $h Prozent") { it.copy(an = true, hell = h) }
    }

    suspend fun farbe(c: Context, rgb: Int, hell: Int? = null): Bericht =
        schalten(c, listOf(GoveeProtokoll.an(true), GoveeProtokoll.farbe(rgb)) + (hell?.let { listOf(GoveeProtokoll.helligkeit(it)) } ?: emptyList()), "auf %06X".format(rgb)) {
            it.copy(an = true, modus = Modus.FARBE, rgb = rgb, hell = hell ?: it.hell)
        }

    suspend fun weiss(c: Context, kelvin: Int, hell: Int? = null): Bericht {
        val k = kelvin.coerceIn(GoveeProtokoll.KELVIN_MIN, GoveeProtokoll.KELVIN_MAX)
        return schalten(c, listOf(GoveeProtokoll.an(true), GoveeProtokoll.weiss(k)) + (hell?.let { listOf(GoveeProtokoll.helligkeit(it)) } ?: emptyList()), "auf Weiß $k Kelvin") {
            it.copy(an = true, modus = Modus.WEISS, kelvin = k, hell = hell ?: it.hell)
        }
    }

    suspend fun szene(c: Context, s: GoveeProtokoll.Szene): Bericht =
        schalten(c, listOf(GoveeProtokoll.an(true)) + GoveeProtokoll.szene(s), "auf Szene ${s.name}") { it.copy(an = true, modus = Modus.SZENE, szene = s.code, szeneName = s.name) }

    suspend fun musik(c: Context, modus: Int, empfindlichkeit: Int): Bericht {
        val name = GoveeProtokoll.MUSIK.firstOrNull { it.second == modus }?.first ?: "$modus"
        return schalten(c, listOf(GoveeProtokoll.an(true), GoveeProtokoll.musik(modus, empfindlichkeit)), "im Musikmodus $name") {
            it.copy(an = true, modus = Modus.MUSIK, musik = modus, empfindlichkeit = empfindlichkeit)
        }
    }

    /** Nur lesen (Karte, Sprache „Ist die Lampe an?“). */
    suspend fun lesen(c: Context): Bericht = schalten(c, emptyList(), "gelesen") { it }

    // ------------------------------------------------------------------ Kern: Handy zuerst, sonst Mac

    private suspend fun schalten(c: Context, rahmen: List<ByteArray>, wort: String, nurMac: Boolean = false, vonAusschaltung: Boolean = false, neu: (Zustand) -> Zustand): Bericht {
        // Ein echter Befehl (Frank, Timer, Umkreis) übernimmt die Lampe: die geplante Ausschaltung nach dem Wecklicht entfällt.
        if (rahmen.isNotEmpty() && !vonAusschaltung) GoveeAutomatik.ausVerwerfen(c)
        // Läuft das Wecklicht, hält es die einzige Verbindung: Lesen zeigt den Stand der Rampe ohne Verbindung, jeder echte Befehl beendet erst die Rampe.
        if (rampeLaeuft) {
            if (rahmen.isEmpty()) return Bericht(true, "Die $ANZEIGE_NAME ist an, das Wecklicht läuft gerade (etwa ${rampeHell} Prozent).").also { letzterBericht = it }
            val amMac = macRampeAktiv()
            rampeBeenden(c, macAbbrechen = false)
            // Läuft die Rampe am Mac, beendet dessen Brücke sie mit dem neuen Auftrag; das Handy käme ohnehin nicht an die Lampe.
            return schaltenGesperrt(c, rahmen, wort, nurMac || amMac, neu)
        }
        return schaltenGesperrt(c, rahmen, wort, nurMac, neu)
    }

    private suspend fun schaltenGesperrt(c: Context, rahmen: List<ByteArray>, wort: String, nurMac: Boolean, neu: (Zustand) -> Zustand): Bericht = sperre.withLock {
        val app = c.applicationContext
        liveBeenden()
        laeuft = true
        try {
            val vorher = gemerkt(app)
            val handy = if (!nurMac && erlaubt(app) && !Geraet.istTablet) runCatching { handyAusfuehren(app, rahmen) }.onFailure { Logbuch.fehler("Govee: Handy-Weg", it) }.getOrNull() else null
            val ergebnis = handy ?: macAusfuehren(app, rahmen.map { hex(it) }, emptyList())
            val bericht = if (ergebnis.ok) {
                var z = neu(vorher)
                ergebnis.an?.let { z = z.copy(an = it) }
                ergebnis.hell?.let { z = z.copy(hell = it) }
                ergebnis.modus?.let { m ->
                    z = when (m.modus) {
                        Modus.FARBE -> z.copy(modus = m.modus, rgb = m.rgb)
                        Modus.WEISS -> z.copy(modus = m.modus, kelvin = m.kelvin)
                        Modus.SZENE -> z.copy(modus = m.modus, szene = m.szene, szeneName = if (m.szene == z.szene) z.szeneName else GoveeProtokoll.szenen(app, ohneNetz = true).firstOrNull { it.code == m.szene }?.name.orEmpty())
                        Modus.MUSIK -> z.copy(modus = m.modus, musik = m.musik)
                        Modus.ANDERS -> z.copy(modus = m.modus)
                    }
                }
                merken(app, z)
                Bericht(true, if (rahmen.isEmpty()) "Die $ANZEIGE_NAME ist ${z.text()}." else "Die $ANZEIGE_NAME ist $wort.", ergebnis.weg)
            } else Bericht(false, "Ich habe die $ANZEIGE_NAME nicht erreicht: ${ergebnis.grund}.", ergebnis.weg)
            Logbuch.netz("Govee $wort", "${ergebnis.weg}: ${if (ergebnis.ok) "ok" else ergebnis.grund}")
            letzterBericht = bericht
            bericht
        } finally { laeuft = false }
    }

    private class Ergebnis(val ok: Boolean, val weg: String, val grund: String = "", val an: Boolean? = null, val hell: Int? = null, val modus: GoveeProtokoll.ModusInfo? = null)

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /** null = Lampe nicht in Reichweite des Handys (dann der Mac). */
    private suspend fun handyAusfuehren(c: Context, rahmen: List<ByteArray>): Ergebnis? {
        val s = sitzungOeffnen(c) ?: return null
        try {
            for (r in rahmen) { if (!s.senden(r)) return Ergebnis(false, "Handy", "Bluetooth-Schreiben gescheitert"); delay(60) }
            if (rahmen.isNotEmpty()) delay(300)
            val an = s.fragen(0xAA, 0x01)?.let { (it[2].toInt() and 0xFF) == 1 }
            val hell = s.fragen(0xAA, 0x04)?.let { it[2].toInt() and 0xFF }
            val modus = s.fragen(0xAA, 0x05, 0x01)?.let { GoveeProtokoll.modusLesen(it) }
            return Ergebnis(true, "Handy", an = an, hell = hell, modus = modus)
        } finally { s.schliessen() }
    }

    // ------------------------------------------------------------------ Live (Regler) und Rampe

    @Volatile private var live: Sitzung? = null
    @Volatile private var liveJob: Job? = null
    private val liveWunsch = Channel<List<ByteArray>>(Channel.CONFLATED)

    /** Während ein Regler gezogen wird: Verbindung halten und nur den jüngsten Wunsch senden. Kein Mac-Weg (zu träge), am Ende [liveEnde]. */
    fun live(c: Context, rahmen: List<ByteArray>) {
        val app = c.applicationContext
        if (!erlaubt(app) || Geraet.istTablet || rampeLaeuft) return
        liveWunsch.trySend(rahmen)
        if (liveJob?.isActive == true) return
        liveJob = bereich.launch {
            val s = (if (sperre.tryLock()) try { sitzungOeffnen(app) } finally { sperre.unlock() } else null) ?: return@launch
            live = s
            try {
                var zuletzt = System.currentTimeMillis()
                while (isActive) {
                    val w = withTimeoutOrNull(2_000) { liveWunsch.receive() }
                    if (w != null) { w.forEach { s.senden(it); delay(30) }; zuletzt = System.currentTimeMillis() }
                    else { if (!s.senden(GoveeProtokoll.keepalive())) break; if (System.currentTimeMillis() - zuletzt > LEERLAUF_MS) break }
                }
            } finally { s.schliessen(); live = null }
        }
    }

    private fun liveBeenden() { liveJob?.cancel(); liveJob = null; live?.schliessen(); live = null }

    /** Regler losgelassen: endgültig setzen (auch über den Mac) und merken. */
    fun liveEnde(c: Context, arbeit: suspend () -> Bericht) { bereich.launch { delay(120); runCatching { arbeit() } } }

    /** Für Karte und Lesen: läuft gerade ein Wecklicht (am Handy oder am Mac)? */
    var rampeLaeuft by mutableStateOf(false)
    /** Ungefähre Helligkeit der laufenden Rampe in Prozent. */
    @Volatile var rampeHell = 1
    @Volatile private var rampeJob: Job? = null
    @Volatile private var macRampeBis = 0L
    @Volatile private var app: Context? = null

    private fun macRampeAktiv() = System.currentTimeMillis() < macRampeBis

    /**
     * Sonnenaufgang: von 1 % warm (2700 K) in [minuten] gleichmäßig wahrgenommen heller bis 100 % und neutralweiß (4500 K). Ein Schritt etwa alle 10 s.
     * Läuft am Handy über eine gehaltene Verbindung (mit WakeLock, damit Doze die Schritte nicht verschluckt). Ist die Lampe nicht erreichbar oder reißt
     * die Verbindung ab, bekommt der Mac den Rest der Rampe ab der erreichten Stufe auf einmal; bis zu ihrem Ende gilt das Wecklicht als laufend.
     */
    /** true = gestartet; false = es läuft schon ein Wecklicht (etwa ein Test). */
    fun sonnenaufgang(c: Context, minuten: Int, grund: String): Boolean {
        val a = c.applicationContext.also { app = it }
        if (rampeJob?.isActive == true || macRampeAktiv()) return false
        val job = bereich.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val ich = kotlin.coroutines.coroutineContext[Job]
            rampeLaeuft = true
            rampeHell = 1
            val dauerS = minuten.coerceIn(1, 60) * 60
            val schritte = (dauerS / 10).coerceAtLeast(6)
            val wach = a.getSystemService(android.os.PowerManager::class.java)
                ?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jarvis:wecklicht")?.apply { setReferenceCounted(false); acquire((dauerS + 300) * 1000L) }
            fun hellBei(i: Int) = (1 + 99 * (i / schritte.toDouble()) * (i / schritte.toDouble())).toInt().coerceIn(1, 100)
            fun stufe(i: Int): List<ByteArray> = listOf(GoveeProtokoll.weiss((2700 + (4500 - 2700) * i / schritte) / 100 * 100), GoveeProtokoll.helligkeit(hellBei(i)))
            var erreicht = 0
            val start = System.currentTimeMillis()
            try {
                Logbuch.system("Govee Wecklicht", "$grund: Sonnenaufgang über $minuten Minuten")
                merken(a, gemerkt(a).copy(an = true, hell = 1, modus = Modus.WEISS, kelvin = 2700))
                val handy = if (erlaubt(a) && !Geraet.istTablet) sperre.withLock { sitzungOeffnen(a) } else null
                if (handy != null) {
                    try {
                        for (r in startRahmen()) { handy.senden(r); delay(60) }
                        for (i in 1..schritte) {
                            val ziel = start + i * dauerS * 1000L / schritte
                            while (System.currentTimeMillis() < ziel) {
                                delay(minOf(2_000L, ziel - System.currentTimeMillis()).coerceAtLeast(10))
                                if (System.currentTimeMillis() < ziel && !handy.senden(GoveeProtokoll.keepalive())) error("Verbindung verloren")
                            }
                            stufe(i).forEach { if (!handy.senden(it)) error("Verbindung verloren"); delay(60) }
                            erreicht = i; rampeHell = hellBei(i)
                        }
                        merken(a, gemerkt(a).copy(an = true, hell = 100, modus = Modus.WEISS, kelvin = 4500))
                        Logbuch.system("Govee Wecklicht", "fertig (Handy)")
                        return@launch
                    } catch (x: kotlinx.coroutines.CancellationException) {
                        throw x
                    } catch (x: Exception) {
                        Logbuch.fehler("Govee Wecklicht: Handy", x)
                    } finally { handy.schliessen() }
                }
                // Mac: der Rest der Rampe ab der erreichten Stufe (er hält die Verbindung selbst); die Zeiten zählen ab jetzt.
                val vergangen = (System.currentTimeMillis() - start) / 1000.0
                val rampe = ((erreicht + 1)..schritte).map { i ->
                    JSONObject().put("nach", (i * dauerS.toDouble() / schritte - vergangen).coerceAtLeast(0.0)).put("frames", JSONArray(stufe(i).map { hex(it) }))
                }
                if (rampe.isEmpty()) return@launch
                val anfang = if (erreicht == 0) startRahmen() else listOf(GoveeProtokoll.an(true)) + stufe(erreicht)
                val e = macAusfuehren(a, anfang.map { hex(it) }, rampe)
                Logbuch.system("Govee Wecklicht", if (e.ok) "an den Mac übergeben (ab Stufe $erreicht von $schritte)" else "gescheitert: ${e.grund}")
                if (e.ok) {
                    val restMs = ((dauerS - vergangen) * 1000).toLong().coerceAtLeast(0)
                    macRampeBis = System.currentTimeMillis() + restMs + 30_000L
                    // Anzeige mitführen, bis der Mac fertig ist (die Brücke meldet das Ende nicht).
                    while (System.currentTimeMillis() < macRampeBis && isActive) {
                        val i = (schritte * ((System.currentTimeMillis() - start) / 1000.0) / dauerS).toInt().coerceIn(0, schritte)
                        rampeHell = hellBei(i)
                        delay(10_000)
                    }
                    if (isActive) merken(a, gemerkt(a).copy(an = true, hell = 100, modus = Modus.WEISS, kelvin = 4500))
                }
            } finally {
                runCatching { if (wach?.isHeld == true) wach.release() }
                // Nur den eigenen Lauf zurücksetzen: ein neu gestarteter darf nicht vom alten Ende überschrieben werden.
                if (rampeJob === ich) { rampeLaeuft = false; rampeJob = null; macRampeBis = 0L }
            }
        }
        rampeJob = job
        job.start()
        return true
    }

    /** Erst dimmen, dann an, dann noch einmal dimmen: ob die Lampe die Helligkeit im ausgeschalteten Zustand übernimmt, ist nicht gemessen. */
    private fun startRahmen() = listOf(GoveeProtokoll.helligkeit(1), GoveeProtokoll.weiss(2700), GoveeProtokoll.an(true), GoveeProtokoll.helligkeit(1), GoveeProtokoll.weiss(2700))

    /** Wecklicht beenden und warten, bis die Verbindung frei ist; läuft es am Mac und [macAbbrechen], dort mit einem leeren Auftrag beenden. */
    suspend fun rampeBeenden(c: Context, macAbbrechen: Boolean = true) {
        val amMac = macRampeAktiv()
        rampeJob?.let { runCatching { it.cancelAndJoin() } }
        rampeJob = null; rampeLaeuft = false; macRampeBis = 0L
        if (amMac && macAbbrechen) runCatching { macAusfuehren(c.applicationContext, emptyList(), emptyList(), lesen = false) }
        // Android trennt asynchron; kurz warten, damit die Lampe wieder für eine neue Verbindung frei ist.
        delay(1_500)
    }

    /** Für Oberfläche und Einstellungen (ohne Warten). */
    fun rampeAbbrechen(c: Context? = null) {
        val ctx = c ?: app ?: return
        if (rampeJob?.isActive == true || macRampeAktiv()) bereich.launch { rampeBeenden(ctx) }
    }

    // ------------------------------------------------------------------ Mac

    // Der Relay wartet bis 80 s auf die Brücke (Suche, zwei Verbindungsversuche, Lesen); das Handy etwas länger.
    private val CLIENT = OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).callTimeout(95, TimeUnit.SECONDS).build()

    private suspend fun macAusfuehren(c: Context, frames: List<String>, rampe: List<JSONObject>, lesen: Boolean = rampe.isEmpty()): Ergebnis = withContext(Dispatchers.IO) {
        val e = Einstellungen.get(c)
        if (e.serverToken.isBlank()) return@withContext Ergebnis(false, "Mac", "der Mac-Weg ist nicht eingerichtet und das Handy ist nicht in Reichweite")
        val auftrag = JSONObject().put("name", NAME_VORSATZ).put("frames", JSONArray(frames)).put("lesen", lesen)
        if (rampe.isNotEmpty()) auftrag.put("rampe", JSONArray(rampe))
        val anfrage = Request.Builder().url("https://${e.serverHost}/geraet/govee").header("X-Jarvis-Token", e.serverToken).header(Geraet.KOPFZEILE, Geraet.kennung)
            .post(JSONObject().put("auftrag", auftrag).toString().toRequestBody("application/json".toMediaType())).build()
        runCatching {
            CLIENT.newCall(anfrage).execute().use { a ->
                if (!a.isSuccessful) return@use Ergebnis(false, "Mac", "der Relay antwortet nicht (${a.code})")
                val j = JSONObject(a.body?.string().orEmpty())
                when (j.optString("ergebnis")) {
                    "fertig" -> if (j.optBoolean("ok")) Ergebnis(true, "Mac", an = if (j.has("an")) j.optBoolean("an") else null, hell = if (j.has("hell")) j.optInt("hell") else null,
                        modus = j.optString("modus").takeIf { it.length >= 8 }?.let { m -> GoveeProtokoll.modusLesen(byteArrayOf(0xAA.toByte(), 0x05) + m.chunked(2).map { it.toInt(16).toByte() }.toByteArray() + ByteArray(12)) })
                        else Ergebnis(false, "Mac", if (j.optBoolean("gesehen", true)) "der Mac sieht sie, die Verbindung scheiterte (${j.optString("fehler").take(80)})" else "weder Handy noch Mac haben sie in Reichweite")
                    "angenommen" -> Ergebnis(true, "Mac")
                    "mac_nicht_verbunden" -> Ergebnis(false, "Mac", "das Handy ist nicht in Reichweite und der Mac ist nicht verbunden")
                    else -> Ergebnis(false, "Mac", "der Mac hat nicht geantwortet")
                }
            }
        }.getOrElse { Ergebnis(false, "Mac", "der Relay ist nicht erreichbar") }
    }

    // ------------------------------------------------------------------ Handy-Bluetooth

    @SuppressLint("MissingPermission")
    private suspend fun suchen(c: Context, adapter: BluetoothAdapter): BluetoothDevice? {
        p(c).getString("adresse", null)?.let { adr -> runCatching { return adapter.getRemoteDevice(adr) } }
        val scanner = adapter.bluetoothLeScanner ?: return null
        val treffer = CompletableDeferred<BluetoothDevice>()
        val rueckruf = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val n = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull() ?: return
                if (n.startsWith(NAME_VORSATZ)) treffer.complete(result.device)
            }
        }
        val filter = listOf(ScanFilter.Builder().setManufacturerData(0x8843, byteArrayOf()).build())
        if (runCatching { scanner.startScan(filter, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), rueckruf) }.isFailure) return null
        return try { withTimeoutOrNull(SUCHE_MS) { treffer.await() } } finally { runCatching { scanner.stopScan(rueckruf) } }
            ?.also { p(c).edit().putString("adresse", it.address).apply() }
    }

    /** Verbinden, Meldungen einschalten, Handshake. null = nicht erreichbar. */
    @SuppressLint("MissingPermission")
    private suspend fun sitzungOeffnen(c: Context): Sitzung? {
        val adapter = c.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled } ?: return null
        val geraet = suchen(c, adapter) ?: return null
        val s = Sitzung()
        val ok = try { withTimeoutOrNull(10_000) { s.oeffnen(c, geraet) } == true }
            catch (x: kotlinx.coroutines.CancellationException) { s.schliessen(); throw x }
            catch (x: Exception) { Logbuch.fehler("Govee: Verbindung", x); false }
        if (!ok) {
            // Die Adresse bleibt: Ein Zeitlimit heißt meist nur „außer Reichweite“ oder „gerade belegt“ (Govee-App, Mac, Wecklicht).
            s.schliessen()
            return null
        }
        return s
    }

    @SuppressLint("MissingPermission")
    private class Sitzung {
        var gatt: BluetoothGatt? = null
        var schreib: BluetoothGattCharacteristic? = null
        val bereit = CompletableDeferred<Boolean>()
        @Volatile var beschrieben = CompletableDeferred<Boolean>()
        val eingang = Channel<ByteArray>(Channel.UNLIMITED)
        @Volatile var schluessel: ByteArray? = null
        private val schreibSperre = Mutex()

        val rueckruf = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) { bereit.complete(false); beschrieben.complete(false); eingang.close() }
                else if (newState == BluetoothProfile.STATE_CONNECTED) { if (!g.discoverServices()) bereit.complete(false) }
            }
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { bereit.complete(status == BluetoothGatt.GATT_SUCCESS) }
            override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { beschrieben.complete(status == BluetoothGatt.GATT_SUCCESS) }
            override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) { melde(value) }
            @Deprecated("Vor Android 13")
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) ch.value?.let { melde(it) }
            }
        }

        fun melde(roh: ByteArray) {
            val klar = runCatching { schluessel?.let { GoveeProtokoll.entschluesseln(roh, it) } ?: GoveeProtokoll.entschluesseln(roh) }.getOrNull() ?: return
            eingang.trySend(klar)
        }

        suspend fun oeffnen(c: Context, geraet: BluetoothDevice): Boolean {
            gatt = geraet.connectGatt(c, false, rueckruf, BluetoothDevice.TRANSPORT_LE)
            if (!bereit.await()) return false
            val g = gatt ?: return false
            val dienst = g.getService(GoveeProtokoll.DIENST) ?: return false
            schreib = dienst.getCharacteristic(GoveeProtokoll.SCHREIB) ?: return false
            val melder = dienst.getCharacteristic(GoveeProtokoll.MELDE) ?: return false
            if (!g.setCharacteristicNotification(melder, true)) return false
            melder.getDescriptor(GoveeProtokoll.CCCD)?.let { d ->
                beschrieben = CompletableDeferred()
                val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
                    else @Suppress("DEPRECATION") run { d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE; g.writeDescriptor(d) }
                if (ok) withTimeoutOrNull(2_000) { beschrieben.await() }
            }
            // Handshake mit dem App-Schlüssel; die Antwort trägt den Sitzungsschlüssel.
            if (!rohSenden(GoveeProtokoll.handshake1())) return false
            val a1 = withTimeoutOrNull(4_000) { warte { it[0] == 0xE7.toByte() && it[1] == 0x01.toByte() } } ?: return false
            val neu = a1.copyOfRange(2, 18)
            if (!rohSenden(GoveeProtokoll.handshake2())) return false
            withTimeoutOrNull(2_000) { warte { it[0] == 0xE7.toByte() && it[1] == 0x02.toByte() } }
            schluessel = neu
            return true
        }

        private suspend fun warte(passt: (ByteArray) -> Boolean): ByteArray {
            while (true) { val a = eingang.receive(); if (a.size >= 3 && passt(a)) return a }
        }

        private suspend fun rohSenden(wert: ByteArray): Boolean = schreibSperre.withLock {
            val g = gatt ?: return@withLock false
            val k = schreib ?: return@withLock false
            val art = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) g.writeCharacteristic(k, wert, art) == BluetoothGatt.GATT_SUCCESS
                else @Suppress("DEPRECATION") run { k.writeType = art; k.value = wert; g.writeCharacteristic(k) }
            if (!ok) { delay(80); return@withLock (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) g.writeCharacteristic(k, wert, art) == BluetoothGatt.GATT_SUCCESS else false) }
            delay(20)
            true
        }

        suspend fun senden(klar: ByteArray): Boolean {
            val k = schluessel ?: return false
            return rohSenden(GoveeProtokoll.verschluesseln(klar, k))
        }

        suspend fun fragen(vararg werte: Int): ByteArray? {
            while (eingang.tryReceive().isSuccess) Unit
            if (!senden(GoveeProtokoll.rahmen(*werte))) return null
            return withTimeoutOrNull(1_500) { warte { (it[0].toInt() and 0xFF) == 0xAA && (it[1].toInt() and 0xFF) == werte[1] } }
        }

        fun schliessen() { gatt?.let { g -> runCatching { g.disconnect() }; runCatching { g.close() } }; gatt = null; eingang.close() }
    }
}
