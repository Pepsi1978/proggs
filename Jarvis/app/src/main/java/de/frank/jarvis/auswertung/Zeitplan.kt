package de.frank.jarvis.auswertung

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.dienst.JarvisDienst
import de.frank.jarvis.faehigkeit.KalenderFaehigkeit
import de.frank.jarvis.faehigkeit.Register
import de.frank.jarvis.observability.Logbuch
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Die Tagesauswertungs-Synchronisation: Jarvis schreibt die Tagesauswertung im eingestellten Abstand ab der Startzeit neu
 * (18:00 und alle 12 Stunden = 18 und 6 Uhr). Läufe, in die laut Dienstplan Schlaf fällt, entfallen; einen Extra-Lauf nach
 * dem Aufwachen gibt es nicht mehr. Es ist immer genau ein Wecker gestellt: der nächste. Nach jedem Lauf, beim Start der App, nach dem
 * Einschalten des Handys und nach einer Zeit- oder Zeitzonenänderung wird neu gestellt. Der Wecker ist exakt und
 * geht auch im Stromsparmodus des Geräts.
 *
 * Fällt das Modell bei einem Lauf aus, stellt ein zweiter Wecker höchstens zwei Wiederholungen nach je 15 Minuten.
 */
object Zeitplan {
    private const val TAG = "JarvisZeitplan"
    const val AKTION = "de.frank.jarvis.TAGESAUSWERTUNG"
    const val AKTION_WIEDERHOLUNG = "de.frank.jarvis.TAGESAUSWERTUNG_WIEDERHOLUNG"
    /** Anlass der Wiederholung nach einem Modellausfall; daran erkennt [nachModellausfall] den Zähler. */
    const val ANLASS_WIEDERHOLUNG = "neuer Versuch, das Modell war nicht erreichbar"
    private const val WIEDERHOLUNGEN = 2
    private const val WIEDERHOLEN_NACH_MS = 15 * 60_000L

    /** Wählbare Abstände in Stunden. */
    val ABSTAENDE = listOf(1, 2, 3, 4, 6, 12)

    /** Der zuletzt gestellte nächste Lauf: Die Oberfläche liest ihn, statt den Kalender neu abzufragen. */
    private val _naechsterLauf = MutableStateFlow<LocalDateTime?>(null)
    val naechsterLauf: StateFlow<LocalDateTime?> = _naechsterLauf.asStateFlow()

    /** Zwischenspeicher je Minute und Einstellung: Prüfer (Kalender-Abfrage) und nächster Lauf. */
    private data class Schluessel(val minute: Long, val an: Boolean, val abstand: Int, val schlafpause: Boolean, val proTag: Int, val start: Int)
    @Volatile private var prueferSpeicher: Pair<Schluessel, (java.time.LocalDate) -> List<Int>>? = null
    @Volatile private var naechsterSpeicher: Pair<Pair<Schluessel, LocalDateTime>, LocalDateTime?>? = null

    private fun schluessel(context: Context): Schluessel {
        val e = Einstellungen.get(context)
        return Schluessel(System.currentTimeMillis() / 60_000L, e.auswertungAn, e.auswertungAbstand, e.auswertungSchlafpause, e.auswertungProTag, e.auswertungStartMinuten)
    }

    @Volatile private var planGeloggt: java.time.LocalDate? = null

    /** Vergisst die zwischengespeicherten Rechnungen, etwa nach einer Änderung der Einstellungen oder der Uhrzeit. */
    fun vergiss() {
        prueferSpeicher = null
        naechsterSpeicher = null
    }

    /**
     * Liefert für einen Kalendertag die geplanten Läufe als Minuten seit Mitternacht, aufsteigend. Die Kalender-Abfrage wird
     * höchstens einmal je Minute gemacht.
     *
     * Raster (Franks Vorgabe vom 11.11.2026): Startzeit + k × Abstand, über Mitternacht weiter (18:00 und alle 12 Stunden =
     * 18 und 6 Uhr; 7:30 und alle 2 Stunden = 7:30, 9:30, …, 5:30). Läufe, in denen Frank laut Dienstplan schläft, fallen weg.
     * Höchstens [Schluessel.proTag] Läufe je Kalendertag (0 = alle), gezählt ab der Startzeit.
     */
    private fun pruefer(context: Context): (java.time.LocalDate) -> List<Int> {
        val k = schluessel(context)
        prueferSpeicher?.let { (alt, p) -> if (alt == k) return p }
        val schlaeft: (LocalDateTime) -> Boolean = (if (k.schlafpause) Register.alle(context).filterIsInstance<KalenderFaehigkeit>().firstOrNull()?.schlafzeiten() else null) ?: { false }
        val schritt = k.abstand.coerceIn(1, 24) * 60L
        // Fester Anker (Ortszeit, ohne Sommerzeitsprung gerechnet): So läuft das Raster auch bei Abständen, die 24 nicht teilen
        // (5, 7 Stunden), lückenlos über Mitternacht weiter. Bei 1, 2, 3, 4, 6 und 12 Stunden liegt es jeden Tag gleich.
        val anker = java.time.LocalDate.of(2026, 1, 1).atTime(k.start / 60, k.start % 60)
        val tage = java.util.concurrent.ConcurrentHashMap<java.time.LocalDate, List<Int>>()
        val p: (java.time.LocalDate) -> List<Int> = { tag ->
            tage.getOrPut(tag) {
                val beginn = tag.atStartOfDay()
                val abAnker = ChronoUnit.MINUTES.between(anker, beginn)
                var t = anker.plusMinutes(Math.floorDiv(abAnker + schritt - 1, schritt) * schritt)
                val raster = mutableListOf<Int>()
                while (t.toLocalDate() == tag) { raster += t.hour * 60 + t.minute; t = t.plusMinutes(schritt) }
                // Für die Höchstzahl in der Reihenfolge ab der Startzeit gezählt (18:00, dann 6:00), danach nach Uhrzeit sortiert.
                val reihe = raster.sortedBy { (it - k.start + 1440) % 1440 }.filter { m -> !schlaeft(tag.atTime(m / 60, m % 60)) }
                (if (k.proTag > 0) reihe.take(k.proTag) else reihe).sorted()
            }
        }
        prueferSpeicher = k to p
        return p
    }

    /** Nächster Lauf nach [ab], oder null, wenn die Synchronisation aus ist. Je Minute zwischengespeichert. */
    fun naechster(context: Context, ab: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
        val k = schluessel(context)
        if (!k.an) return null
        val start = ab.truncatedTo(ChronoUnit.MINUTES)
        naechsterSpeicher?.let { (schl, wert) -> if (schl.first == k && schl.second == start) return wert }
        val plan = pruefer(context)
        // Ohne Treffer in vier Tagen (etwa ein Dienstplan, der durchgehend Schlaf zeigt) kein Lauf außerhalb des Plans; neu gerechnet
        // wird bei jedem Start, nach Änderungen an Dienstplan, Uhrzeit oder Einstellungen.
        val wert = (0L until 4L).asSequence().flatMap { d -> val tag = start.toLocalDate().plusDays(d); plan(tag).asSequence().map { tag.atTime(it / 60, it % 60) } }
            .firstOrNull { it.isAfter(start) }
        naechsterSpeicher = (k to start) to wert
        return wert
    }

    /** Der letzte geplante Lauf, der schon hätte stattfinden sollen (höchstens einen Tag zurück). */
    fun letzterFaelliger(context: Context, jetzt: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
        if (!Einstellungen.get(context).auswertungAn) return null
        val plan = pruefer(context)
        val heute = jetzt.toLocalDate()
        return listOf(heute.minusDays(1), heute).flatMap { tag -> plan(tag).map { tag.atTime(it / 60, it % 60) } }
            .filter { !it.isAfter(jetzt) && it.isAfter(jetzt.minusDays(1)) }.maxOrNull()
    }

    fun stelle(context: Context) {
        val app = context.applicationContext
        // Aufrufer stellen nach Änderungen an Einstellungen, Uhrzeit oder Dienstplan neu: dann frisch rechnen.
        vergiss()
        val wecker = app.getSystemService(AlarmManager::class.java)
        val absicht = PendingIntent.getBroadcast(app, 7, Intent(app, AuswertungsEmpfaenger::class.java).setAction(AKTION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        wecker.cancel(absicht)
        val wann = naechster(app)
        _naechsterLauf.value = wann
        // Für die Prüfung: die geplanten Läufe der nächsten 16 Tage (ein Schichtzyklus), nur im Logcat und höchstens einmal je Tag.
        if (planGeloggt != java.time.LocalDate.now()) runCatching {
            planGeloggt = java.time.LocalDate.now()
            val p = pruefer(app)
            val heute = java.time.LocalDate.now()
            Log.i(TAG, "Plan 16 Tage: " + (0L until 16L).joinToString(" | ") { d -> val tag = heute.plusDays(d); "$tag " + p(tag).joinToString(",") { String.format(java.util.Locale.GERMAN, "%02d:%02d", it / 60, it % 60) } })
        }
        if (wann == null) return
        val millis = wann.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        runCatching {
            if (Build.VERSION.SDK_INT < 31 || wecker.canScheduleExactAlarms()) {
                wecker.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, absicht)
            } else {
                // Ohne Erlaubnis für exakte Wecker: ungefähr zur Zeit, das System darf um Minuten verschieben.
                wecker.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, absicht)
            }
            Log.i(TAG, "Nächste Tagesauswertung: $wann")
        }.onFailure { Log.w(TAG, "Wecker ließ sich nicht stellen", it); Logbuch.fehler("Zeitplan: Wecker ließ sich nicht stellen", it) }
    }

    private fun wiederholungsAbsicht(app: Context): PendingIntent =
        PendingIntent.getBroadcast(app, 8, Intent(app, AuswertungsEmpfaenger::class.java).setAction(AKTION_WIEDERHOLUNG), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /**
     * Das Modell war bei einem Lauf nicht erreichbar: in 15 Minuten erneut versuchen, höchstens [WIEDERHOLUNGEN]-mal je
     * ausgefallenem Lauf. Ein Lauf mit anderem Anlass beginnt die Zählung von vorn.
     */
    fun nachModellausfall(context: Context, anlass: String) {
        val app = context.applicationContext
        val e = Einstellungen.get(app)
        // Kein nutzbares Internet: keine Wiederholung verbrauchen, sondern nachholen, sobald es wieder da ist ([beiNetzNachholen]).
        if (!de.frank.jarvis.observability.Netzlage.nutzbar(app)) {
            app.getSharedPreferences(NETZ_PREFS, Context.MODE_PRIVATE).edit().putLong("seit", System.currentTimeMillis()).apply()
            Logbuch.netz("Zeitplan: Deutung wartet auf Internet", "Wird nachgeholt, sobald das Netz wieder da ist")
            return
        }
        val bisher = if (anlass == ANLASS_WIEDERHOLUNG) e.auswertungWiederholungen else 0
        if (bisher >= WIEDERHOLUNGEN) {
            if (e.auswertungWiederholungen != bisher) e.auswertungWiederholungen = bisher
            Logbuch.system("Zeitplan: keine weitere Wiederholung", "Modell nach $bisher Versuchen weiter nicht erreichbar")
            return
        }
        e.auswertungWiederholungen = bisher + 1
        val wecker = app.getSystemService(AlarmManager::class.java)
        val millis = System.currentTimeMillis() + WIEDERHOLEN_NACH_MS
        runCatching {
            if (Build.VERSION.SDK_INT < 31 || wecker.canScheduleExactAlarms()) wecker.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, wiederholungsAbsicht(app))
            else wecker.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, wiederholungsAbsicht(app))
            Logbuch.system("Zeitplan: Wiederholung gestellt", "Versuch ${bisher + 1} von $WIEDERHOLUNGEN in 15 Minuten")
        }.onFailure { Logbuch.fehler("Zeitplan: Wiederholung ließ sich nicht stellen", it) }
    }

    private const val NETZ_PREFS = "zeitplan_netz"
    /** Länger als das wartet eine Deutung nicht auf das Netz: Danach übernimmt der nächste reguläre Lauf. */
    private const val NETZ_HOECHSTENS_MS = 6 * 3_600_000L

    /**
     * Aus der Minutenrunde des Wächters: Wartet eine Deutung auf das Internet und ist es wieder nutzbar, einmal nachholen (wie eine
     * Wiederholung). Kostet nichts, solange nichts wartet.
     */
    fun beiNetzNachholen(context: Context) {
        val app = context.applicationContext
        val p = app.getSharedPreferences(NETZ_PREFS, Context.MODE_PRIVATE)
        val seit = p.getLong("seit", 0L)
        if (seit == 0L) return
        if (System.currentTimeMillis() - seit > NETZ_HOECHSTENS_MS) { p.edit().remove("seit").apply(); return }
        if (!de.frank.jarvis.observability.Netzlage.nutzbar(app) || de.frank.jarvis.speech.GespraechsFokus.sprachmodus) return
        p.edit().remove("seit").apply()
        Logbuch.netz("Zeitplan: Deutung nachgeholt", "Internet wieder nutzbar")
        runCatching { wiederholungsAbsicht(app).send() }.onFailure { Logbuch.fehler("Zeitplan: Nachholen ließ sich nicht starten", it) }
    }

    /** Eine Deutung ist gelungen: offene Wiederholung absagen und den Zähler zurücksetzen. */
    fun deutungGelungen(context: Context) {
        val app = context.applicationContext
        app.getSharedPreferences(NETZ_PREFS, Context.MODE_PRIVATE).edit().remove("seit").apply()
        val e = Einstellungen.get(app)
        if (e.auswertungWiederholungen == 0) return
        e.auswertungWiederholungen = 0
        runCatching { app.getSystemService(AlarmManager::class.java).cancel(wiederholungsAbsicht(app)) }
    }
}

/** Der Wecker ist da: den Dienst mit der Auswertung beauftragen. Der Dienst stellt danach den nächsten Wecker. */
class AuswertungsEmpfaenger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Zeitplan.AKTION -> JarvisDienst.auswerten(context, "automatische Synchronisation")
            Zeitplan.AKTION_WIEDERHOLUNG -> JarvisDienst.auswerten(context, Zeitplan.ANLASS_WIEDERHOLUNG)
        }
    }
}
