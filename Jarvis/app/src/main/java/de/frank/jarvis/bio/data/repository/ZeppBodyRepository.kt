package de.frank.jarvis.bio.data.repository

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import de.frank.jarvis.bio.WaagenRegeln
import de.frank.jarvis.bio.data.diagnostics.DiagnosticArea
import de.frank.jarvis.bio.data.diagnostics.DiagnosticLogger
import de.frank.jarvis.bio.data.local.dao.HealthConnectValueDao
import de.frank.jarvis.bio.data.local.entities.HealthConnectValueEntity
import de.frank.jarvis.bio.data.remote.drive.SyncCoordinator
import de.frank.jarvis.bio.data.settings.AppSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

data class ZeppBodySyncStatus(
    val isLoading: Boolean = false,
    val error: String? = null,
    val lastReadAtMs: Long = 0L,
)

/** Local, read-only Zepp export. Health Connect remains independent for workouts. */
class ZeppBodyRepository constructor(
    private val context: Context,
    private val dao: HealthConnectValueDao,
    private val settings: AppSettings,
    private val diagnostics: DiagnosticLogger,
    private val syncCoordinator: Lazy<SyncCoordinator>,
) {
    private val mutex = Mutex()
    private val mutableStatus = MutableStateFlow(ZeppBodySyncStatus())
    val status: StateFlow<ZeppBodySyncStatus> = mutableStatus.asStateFlow()

    fun isAvailable(): Boolean = try {
        val receiver = context.packageManager.getReceiverInfo(ComponentName(PACKAGE, RECEIVER), 0)
        receiver.enabled && receiver.applicationInfo.enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * Liest die letzte Körpermessung aus Zepp. Ein geglückter Abruf ohne neue Messung ist nie ein Fehler, egal wie alt die
     * Messung ist (Frank wiegt sich nur etwa monatlich). Schnelle Fehlantworten von Zepp („nicht bereit“, leere Antwort) bekommen
     * bis zu [WaagenRegeln.VERSUCHE] Versuche insgesamt, eine Zeitüberschreitung keinen weiteren; erst dann ist es eine echte
     * Störung (wirft, einmal gemeldet).
     */
    suspend fun syncToCache(): Int = mutex.withLock {
        mutableStatus.value = mutableStatus.value.copy(isLoading = true, error = null)
        try {
            check(isAvailable()) { "Zepp ist nicht installiert oder die direkte Schnittstelle fehlt." }
            val hatSchonMessungen = dao.getAll().any { it.metric.startsWith(SOURCE_PREFIX) }
            for (versuch in 1..WaagenRegeln.VERSUCHE) {
                val requestId = UUID.randomUUID().toString()
                val (reply, zeitUeberschritten) = anfragen(requestId)
                val now = System.currentTimeMillis()
                // Never log the profile response: it also contains unrelated personal health data.
                when (val antwort = withContext(Dispatchers.Default) { WaagenRegeln.auswerten(reply, requestId, LocalDate.now(), hatSchonMessungen) }) {
                    is WaagenRegeln.Antwort.Messung -> return@withLock speichern(antwort, now, versuch)
                    is WaagenRegeln.Antwort.OhneMessung -> {
                        settings.setLastZeppBodySync(now)
                        mutableStatus.value = ZeppBodySyncStatus(lastReadAtMs = now)
                        diagnostics.success(DiagnosticArea.BIOMARKER, "Zepp direkt: abgerufen, in Zepp ist noch keine Körpermessung")
                        return@withLock 0
                    }
                    is WaagenRegeln.Antwort.Fehler -> {
                        val grund = antwort.zeppGrund?.let { " (Zepp: $it)" }.orEmpty()
                        if (!WaagenRegeln.nochmal(antwort, versuch, zeitUeberschritten)) {
                            val zeit = if (zeitUeberschritten) " (keine Antwort binnen ${WaagenRegeln.ZEITLIMIT_MS / 1000} s)" else ""
                            throw IllegalStateException(antwort.text + zeit + (if (versuch > 1) " ($versuch Versuche)" else "") + grund)
                        }
                        // Nur ins Android-Log: Ein Zwischenversuch ist keine Störung und löst keine Fehlermeldung aus.
                        diagnostics.info(DiagnosticArea.BIOMARKER, "Zepp direkt: Versuch $versuch gescheitert, wiederhole: ${antwort.text}$grund")
                        delay(WaagenRegeln.WARTEN_VOR_VERSUCH_MS[versuch - 1])
                    }
                }
            }
            // Die Schleife endet immer mit return oder throw; hier ankommen wäre ein Programmfehler.
            throw IllegalStateException("Zepp-Abruf ohne Ergebnis beendet.")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = when (error) {
                is IllegalStateException -> error.message.orEmpty()
                else -> "Zepp-Körperdaten konnten nicht gelesen werden. Zepp öffnen und erneut aktualisieren."
            }
            mutableStatus.value = mutableStatus.value.copy(error = message)
            diagnostics.warn(DiagnosticArea.BIOMARKER, "Zepp direkt: $message")
            throw IllegalStateException(message)
        } finally {
            mutableStatus.value = mutableStatus.value.copy(isLoading = false)
        }
    }

    /** Antwort von Zepp und ob die Zeit überschritten wurde (dann ist die Antwort null). */
    private suspend fun anfragen(requestId: String): Pair<String?, Boolean> {
        val request = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", requestId)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", "getProfile").put("arguments", JSONObject()))
        var fertig = false
        val antwort = withTimeoutOrNull(WaagenRegeln.ZEITLIMIT_MS) {
            suspendCancellableCoroutine<String?> { continuation ->
                val resultReceiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        fertig = true
                        if (continuation.isActive) continuation.resume(resultData)
                    }
                }
                context.sendOrderedBroadcast(
                    // Auch an eine von Android gestoppte Zepp zustellen (Energiesparen, nach Update), sonst kommt nur eine leere Antwort.
                    Intent(ACTION).setComponent(ComponentName(PACKAGE, RECEIVER))
                        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                        .putExtra("mcpRequest", request.toString()),
                    null,
                    resultReceiver,
                    Handler(Looper.getMainLooper()),
                    0,
                    null,
                    null,
                )
            }
        }
        return antwort to (antwort == null && !fertig)
    }

    private suspend fun speichern(messung: WaagenRegeln.Antwort.Messung, now: Long, versuch: Int): Int {
        val timestamp = WaagenRegeln.zeitstempel(messung.datum)
        val rows = messung.werte.map { (metric, value) -> HealthConnectValueEntity(SOURCE_PREFIX + metric, timestamp, value, now) }
        val existing = dao.getAll().associateBy { it.metric to it.timestampMs }
        val changed = rows.filter { existing[it.metric to it.timestampMs]?.value != it.value }
        if (changed.isNotEmpty()) dao.upsertAll(changed)
        settings.setLastZeppBodySync(now)
        mutableStatus.value = ZeppBodySyncStatus(lastReadAtMs = now)
        if (changed.isNotEmpty()) {
            syncCoordinator.value.requestSync(
                "Biomarker: direkte Zepp-Körperwerte aktualisiert",
                SyncCoordinator.BIOMARKER_DEBOUNCE_MS,
            )
        }
        diagnostics.success(
            DiagnosticArea.BIOMARKER,
            "Zepp direkt: ${rows.size} Körperwerte gelesen, ${changed.size} aktualisiert, Messung vom ${messung.datum}" + if (versuch > 1) " (im $versuch. Versuch)" else "",
        )
        return rows.size
    }

    /** Keep the shipped cache/backup format; Zepp rows have their own source-prefixed keys. */
    fun observeHistories(): Flow<Map<String, List<Pair<Long, Double>>>> = dao.observeAll()
        .map { rows ->
            val zone = ZoneId.systemDefault()
            val direct = rows.filter { it.metric.startsWith(SOURCE_PREFIX) }.groupBy { it.metric.removePrefix(SOURCE_PREFIX) }
            val legacy = rows.filterNot { it.metric.startsWith(SOURCE_PREFIX) }.groupBy { it.metric }
            (legacy.keys + direct.keys).associateWith { metric ->
                val zeppDays = direct[metric].orEmpty().associate {
                    Instant.ofEpochMilli(it.timestampMs).atZone(ZoneOffset.UTC).toLocalDate() to it.value
                }
                val oldPoints = legacy[metric].orEmpty().filterNot {
                    Instant.ofEpochMilli(it.timestampMs).atZone(zone).toLocalDate() in zeppDays
                }.map { it.timestampMs to it.value }
                // Zepp provides a DATE, not a measurement time. UTC day keys are portable;
                // local day boundaries are used only to place points on the existing charts.
                (oldPoints + zeppDays.map { (date, value) ->
                    date.atStartOfDay(zone).toInstant().toEpochMilli() to value
                }).sortedBy { it.first }
            }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    companion object {
        const val PACKAGE = "com.huami.watch.hmwatchmanager"
        private const val RECEIVER = "com.huami.health.matrix.context.broadcast.McpBroadcastReceiver"
        private const val ACTION = "com.huami.health.mcp.EXPORT_DATA"
        const val SOURCE_PREFIX = "zepp_"
        const val METRIC_WEIGHT = WaagenRegeln.METRIC_WEIGHT
        const val METRIC_BODY_FAT = WaagenRegeln.METRIC_BODY_FAT
        const val METRIC_LEAN = WaagenRegeln.METRIC_LEAN
        const val METRIC_WATER = WaagenRegeln.METRIC_WATER
        const val METRIC_BONE = WaagenRegeln.METRIC_BONE
        const val METRIC_MUSCLE = WaagenRegeln.METRIC_MUSCLE
        const val METRIC_SKELETAL_MUSCLE = WaagenRegeln.METRIC_SKELETAL_MUSCLE
        const val METRIC_VISCERAL_FAT = WaagenRegeln.METRIC_VISCERAL_FAT
        const val METRIC_PROTEIN = WaagenRegeln.METRIC_PROTEIN
        const val METRIC_WATER_PERCENT = WaagenRegeln.METRIC_WATER_PERCENT
    }
}
