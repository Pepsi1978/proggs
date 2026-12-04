package de.frank.jarvis.govee

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.data.Geraet
import de.frank.jarvis.observability.Logbuch
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch

/**
 * Automatik der Schlafzimmerlampe, nur am Handy (das Tablet plant nie, sonst schaltet es doppelt), aus der Minutenrunde des Wächters:
 * - Timer: täglich zur eingestellten Uhrzeit an bzw. aus (einmal je Tag; „aus“ wird bis 3 Stunden später nachgeholt, „an“ nur 30 Minuten).
 * - Wecklicht: Start = jeder Wecker nach dem Schlaf aus Genialer Wecker (Einstellung „lampe“: Tagschicht, Nachtschicht, Sonnenaufgang,
 *   Schlafzeitwecker oder ausdrücklich gewählt) + Versatz (−30 bis +30 Minuten);
 *   dann Sonnenaufgang von 1 % warm bis 100 % in der eingestellten Dauer. Ändert Frank den Wecker, wandert der Start mit (der Wecker wird
 *   höchstens alle 10 Minuten neu gelesen). Nur wenn Frank zu Hause ist.
 * - Umkreis (eigener Geofence wie beim LED-Licht): beim Verlassen nach 3 Minuten Bestätigung aus, über den Mac (das Handy ist dann außer Reichweite).
 */
object GoveeAutomatik {
    private const val PREFS = "govee_automatik"
    private const val ID = "govee_zuhause"
    private val laeuft = AtomicBoolean(false)

    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun zeit(text: String): LocalTime? = runCatching { LocalTime.parse(text.trim().padStart(5, '0')) }.getOrNull()

    /** Ist Frank laut Umkreis zu Hause? Ohne eingerichteten Umkreis immer ja. */
    fun zuHause(c: Context): Boolean = !Einstellungen.get(c).goveeNurZuhause || eingerichtet.isEmpty() || !p(c).getBoolean("weg", false)

    /**
     * Laufender oder nächster Start des Wecklichts (oder null), für Karte, Sprache und Automatik. Nur Wecker nach dem Schlaf
     * schalten die Lampe (Franks Vorgabe vom 04.12.2026): die Genialer-Wecker-Einstellung „lampe“, automatisch Tagschicht,
     * Frühschicht, Nachtschicht, Sonnenaufgang und Schlafzeitwecker; alle anderen Wecker nie.
     */
    suspend fun wecklichtStart(c: Context): Pair<LocalDateTime, String>? {
        val e = Einstellungen.get(c)
        if (!e.goveeWecklicht) return null
        val jetzt = LocalDateTime.now()
        val starts = lichtWecker(c).map { (w, grund) -> w.plusMinutes(e.goveeWeckVersatz.toLong()) to grund }.sortedBy { it.first }
        return starts.firstOrNull { jetzt >= it.first && jetzt < it.first.plusMinutes(10) }
            ?: starts.firstOrNull { it.first > jetzt }
            ?: starts.lastOrNull { it.first.toLocalDate() == jetzt.toLocalDate() }
    }

    private val LAMPEN_NAMEN = listOf("tagschicht", "frühschicht", "nachtschicht", "sonnenaufgang", "schlafzeit")

    /**
     * Weckzeiten der Lampen-Wecker (Klingelzeit, Grund). Neu gelesen jede Minute, wenn ein Termin in den nächsten 45 Minuten
     * liegt oder gerade war, sonst alle 5 Minuten. Ein schon geklingelter Termin bleibt 2 Stunden gemerkt (der Wecker zeigt danach
     * auf den nächsten, der Versatz reicht bis +30 Minuten), aber nur, solange die frische Liste dazu passt: gelöscht,
     * ausgeschaltete Wiederholung oder ausgelassen = kein Wecklicht. Schichtwecker nur passend zum Dienst des Tages (wie bisher).
     */
    private suspend fun lichtWecker(c: Context): List<Pair<LocalDateTime, String>> {
        val pr = p(c)
        val jetzt = LocalDateTime.now()
        data class E(val id: String, val w: LocalDateTime, val g: String)
        val gemerkt = runCatching {
            val a = org.json.JSONArray(pr.getString("lichtWecker", "[]"))
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { o ->
                runCatching { E(o.optString("id"), LocalDateTime.parse(o.getString("w")), o.optString("g")) }.getOrNull() } }
        }.getOrDefault(emptyList())
        val nah = gemerkt.any { it.w > jetzt.minusMinutes(40) && it.w < jetzt.plusMinutes(45) }
        val takt = if (nah) 60_000L else 5 * 60_000L
        if (System.currentTimeMillis() - pr.getLong("lichtGelesen", 0L) < takt) return gemerkt.map { it.w to it.g }
        val liste = de.frank.jarvis.faehigkeit.Register.alle(c).filterIsInstance<de.frank.jarvis.faehigkeit.WeckerFaehigkeit>().firstOrNull()?.weckerRoh()
            ?: return gemerkt.map { it.w to it.g }
        val alle = (0 until liste.length()).mapNotNull { liste.optJSONObject(it) }
        val dienste = HashMap<java.time.LocalDate, String?>()
        fun dienst(tag: java.time.LocalDate) = dienste.getOrPut(tag) { de.frank.jarvis.kaffee.Kaffeemaschine.dienstArt(c.applicationContext, tag) }
        val frisch = alle.mapNotNull { w ->
            if (!w.optBoolean("aktiv") || w.isNull("naechstes_klingeln")) return@mapNotNull null
            val name = w.optString("name")
            val klein = name.lowercase(java.util.Locale.GERMANY)
            val lampe = if (w.has("lampe")) w.optBoolean("lampe") else LAMPEN_NAMEN.any { klein.contains(it) }
            if (!lampe) return@mapNotNull null
            val z = runCatching { LocalDateTime.parse(w.optString("naechstes_klingeln").take(16)) }.getOrNull() ?: return@mapNotNull null
            // Tag- und Nachtschicht-Wecker nur am passenden Diensttag; unbekannter oder freier Tag: der Wecker klingelt, also Licht.
            val d = if (klein.contains("schicht")) dienst(z.toLocalDate()) else null
            if (d == "tag" && klein.contains("nachtschicht")) return@mapNotNull null
            if (d == "nacht" && (klein.contains("tagschicht") || klein.contains("frühschicht"))) return@mapNotNull null
            E(w.optString("id"), z, "Wecker „$name“")
        }
        val behalten = gemerkt.filter { m ->
            if (m.w > jetzt || m.w <= jetzt.minusHours(2)) return@filter false
            val w = alle.firstOrNull { it.optString("id") == m.id } ?: return@filter false
            val wiederholt = !w.optString("wiederholung").startsWith("einmalig")
            if (wiederholt && !w.optBoolean("aktiv")) return@filter false
            val ausgelassen = w.optString("ausgelassen_bis")
            ausgelassen.isBlank() || ausgelassen < m.w.toLocalDate().toString()
        }
        val neu = (behalten + frisch.filter { it.w > jetzt }).distinctBy { it.id to it.w }
        pr.edit().putString("lichtWecker", org.json.JSONArray(neu.map { org.json.JSONObject().put("id", it.id).put("w", it.w.toString()).put("g", it.g) }).toString())
            .putLong("lichtGelesen", System.currentTimeMillis()).apply()
        return neu.map { it.w to it.g }
    }

    suspend fun pruefen(context: Context) {
        if (Geraet.istTablet) return
        val c = context.applicationContext
        runCatching { umkreisAbgleichen(c) }
        if (!laeuft.compareAndSet(false, true)) return
        try {
            val e = Einstellungen.get(c)
            val pr = p(c)
            val jetzt = LocalDateTime.now()
            val heute = jetzt.toLocalDate().toString()

            // Umkreis: Aus nach bestätigtem Verlassen.
            val faellig = pr.getLong("wegAusFaellig", 0L)
            if (faellig > 0L && System.currentTimeMillis() >= faellig) {
                pr.edit().putLong("wegAusFaellig", 0L).apply()
                if (pr.getBoolean("weg", false)) {
                    val b = GoveeLampe.aus(c, nurMac = true)
                    Logbuch.system("Govee Umkreis", "Frank ist weg: ${b.text}")
                }
            }

            // Timer aus (bis 3 Stunden nachholen, auch über Mitternacht).
            if (e.goveeTimerAusAktiv) zeit(e.goveeTimerAus)?.let { t ->
                for (tag in listOf(jetzt.toLocalDate().minusDays(1), jetzt.toLocalDate())) {
                    val ziel = tag.atTime(t)
                    if (jetzt >= ziel && jetzt < ziel.plusHours(3) && pr.getString("ausTag", "") != tag.toString()) {
                        pr.edit().putString("ausTag", tag.toString()).apply()
                        Logbuch.system("Govee Timer", "Aus um ${e.goveeTimerAus}: ${GoveeLampe.aus(c).text}")
                    }
                }
            }
            // Timer an (nur innerhalb von 30 Minuten, nur zu Hause; auch über Mitternacht, etwa 23:50 erst um 00:05 erreicht).
            if (e.goveeTimerAnAktiv) zeit(e.goveeTimerAn)?.let { t ->
                for (tag in listOf(jetzt.toLocalDate().minusDays(1), jetzt.toLocalDate())) {
                val ziel = tag.atTime(t)
                if (jetzt >= ziel && jetzt < ziel.plusMinutes(30) && pr.getString("anTag", "") != tag.toString()) {
                    pr.edit().putString("anTag", tag.toString()).apply()
                    if (zuHause(c)) Logbuch.system("Govee Timer", "An um ${e.goveeTimerAn}: ${GoveeLampe.an(c).text}")
                    else Logbuch.system("Govee Timer", "An um ${e.goveeTimerAn}: Frank ist nicht zu Hause, Lampe bleibt aus")
                }
                }
            }
            // Wecklicht automatisch aus (Rückfall zum Systemwecker, etwa nach einem Neustart; bis 6 Stunden nachholen).
            ausFaelligPruefen(c)
            // Wecklicht.
            wecklichtStart(c)?.let { (start, grund) ->
                // Je Weckzeit einmal (mehrere Lampen-Wecker am Tag möglich, etwa Schlafzeitwecker und Nachtschicht).
                if (jetzt >= start && jetzt < start.plusMinutes(10) && pr.getString("weckStart", "") != start.toString()) {
                    pr.edit().putString("weckStart", start.toString()).putString("weckGrund", grund).apply()
                    if (zuHause(c)) {
                        if (GoveeLampe.sonnenaufgang(c, e.goveeWeckDauer, grund)) {
                            pr.edit().putLong("weckStartMs", System.currentTimeMillis()).putLong("ausNaechsterVersuch", 0L).apply()
                            ausPlanen(c)
                        }
                    }
                    else Logbuch.system("Govee Wecklicht", "$grund: Frank ist nicht zu Hause, kein Wecklicht")
                }
            }
        } catch (x: Exception) {
            Logbuch.fehler("Govee-Automatik", x)
        } finally { laeuft.set(false) }
    }

    // ------------------------------------------------------------------ Wecklicht automatisch aus

    private fun ausAbsicht(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 4714, Intent(c, GoveeAusEmpfaenger::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private val ausLaeuft = AtomicBoolean(false)

    /** Leuchtdauer in Minuten, nie kürzer als der Sonnenaufgang (sonst ginge die Lampe vor der vollen Helligkeit aus). */
    fun ausMinuten(c: Context): Int = Einstellungen.get(c).let { maxOf(it.goveeWeckAusMinuten, it.goveeWeckDauer) }

    /** Zeitpunkt (ms) der automatischen Ausschaltung des laufenden Wecklichts (nach einem Fehlversuch der nächste Versuch), 0 = keine. */
    fun ausFaellig(c: Context): Long {
        val start = p(c).getLong("weckStartMs", 0L)
        if (!Einstellungen.get(c).goveeWeckAusAktiv || start <= 0L) return 0L
        return maxOf(start + ausMinuten(c) * 60_000L, p(c).getLong("ausNaechsterVersuch", 0L))
    }

    /** Frank (oder Timer, Umkreis) hat die Lampe selbst geschaltet: keine automatische Ausschaltung mehr für dieses Wecklicht. */
    fun ausVerwerfen(context: Context) {
        val c = context.applicationContext
        if (p(c).getLong("weckStartMs", 0L) <= 0L) return
        p(c).edit().putLong("weckStartMs", 0L).putLong("ausNaechsterVersuch", 0L).apply()
        ausPlanen(c)
    }

    /** Stellt den Systemwecker für die Ausschaltung neu (nach Start des Wecklichts und bei jeder Änderung der Einstellung); er weckt die App auch im Ruhemodus. */
    fun ausPlanen(context: Context) {
        val c = context.applicationContext
        if (Geraet.istTablet) return
        runCatching {
            val wecker = c.getSystemService(android.app.AlarmManager::class.java)
            val ms = ausFaellig(c)
            if (ms <= 0L) { wecker.cancel(ausAbsicht(c)); return }
            if (android.os.Build.VERSION.SDK_INT < 31 || wecker.canScheduleExactAlarms()) wecker.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, ms, ausAbsicht(c))
            else wecker.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, ms, ausAbsicht(c))
        }.onFailure { Logbuch.fehler("Govee: Ausschaltung planen", it) }
    }

    /**
     * Schaltet aus, wenn die Leuchtdauer abgelaufen ist (vom Systemwecker und aus der Minutenrunde, nie doppelt).
     * Erst ein bestätigtes Aus beendet die Aufgabe; scheitert es, folgt alle 5 Minuten ein neuer Versuch, längstens 6 Stunden.
     */
    suspend fun ausFaelligPruefen(context: Context) {
        val c = context.applicationContext
        if (Geraet.istTablet) return
        if (!ausLaeuft.compareAndSet(false, true)) return
        try {
            val pr = p(c)
            val start = pr.getLong("weckStartMs", 0L)
            if (start <= 0L) return
            val soll = start + ausMinuten(c) * 60_000L
            val jetzt = System.currentTimeMillis()
            if (jetzt > soll + 6 * 3_600_000L || (!Einstellungen.get(c).goveeWeckAusAktiv && jetzt >= soll)) {
                // Zu spät oder zum Fälligkeitszeitpunkt abgeschaltet: verwerfen, damit späteres Einschalten nicht sofort ausschaltet.
                pr.edit().putLong("weckStartMs", 0L).putLong("ausNaechsterVersuch", 0L).apply(); ausPlanen(c); return
            }
            if (jetzt < ausFaellig(c) || !Einstellungen.get(c).goveeWeckAusAktiv) return
            val b = GoveeLampe.aus(c, vonAusschaltung = true)
            if (b.ok) {
                pr.edit().putLong("weckStartMs", 0L).putLong("ausNaechsterVersuch", 0L).apply()
                Logbuch.system("Govee Wecklicht", "Nach ${ausMinuten(c)} Minuten Leuchtdauer automatisch aus: ${b.text}")
            } else {
                pr.edit().putLong("ausNaechsterVersuch", System.currentTimeMillis() + 5 * 60_000L).apply()
                Logbuch.system("Govee Wecklicht", "Automatisch aus gescheitert, neuer Versuch in 5 Minuten: ${b.text}")
            }
            ausPlanen(c)
        } finally { ausLaeuft.set(false) }
    }

    // ------------------------------------------------------------------ Umkreis

    private fun absicht(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 4713, Intent(c, GoveeUmkreisEmpfaenger::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    @Volatile private var eingerichtet = ""
    @Volatile private var entferntInDiesemLauf = false
    @Volatile private var zuhauseFehlerBis = 0L

    @SuppressLint("MissingPermission")
    private suspend fun umkreisAbgleichen(c: Context) {
        val e = Einstellungen.get(c)
        val gewuenscht = e.goveeNurZuhause && de.frank.jarvis.fahrt.Standort.immerErlaubt(c)
        if (!gewuenscht) {
            if (eingerichtet.isNotEmpty() || !entferntInDiesemLauf) {
                runCatching { LocationServices.getGeofencingClient(c).removeGeofences(absicht(c)) }
                eingerichtet = ""; entferntInDiesemLauf = true
            }
            return
        }
        entferntInDiesemLauf = false
        if (System.currentTimeMillis() < zuhauseFehlerBis) return
        val heim = de.frank.jarvis.kaffee.Kaffeemaschine.zuhause(c) ?: run { zuhauseFehlerBis = System.currentTimeMillis() + 3_600_000L; return }
        val kennung = "${heim.first},${heim.second},${e.goveeRadius}"
        if (eingerichtet == kennung) return
        eingerichtet = kennung
        val anfrage = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER or GeofencingRequest.INITIAL_TRIGGER_EXIT)
            .addGeofence(
                Geofence.Builder().setRequestId(ID).setCircularRegion(heim.first, heim.second, e.goveeRadius.toFloat())
                    .setExpirationDuration(Geofence.NEVER_EXPIRE).setNotificationResponsiveness(60_000)
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT).build(),
            ).build()
        runCatching {
            LocationServices.getGeofencingClient(c).addGeofences(anfrage, absicht(c))
                .addOnSuccessListener { Logbuch.system("Govee Umkreis", "eingerichtet (${e.goveeRadius} m)") }
                .addOnFailureListener { f -> eingerichtet = ""; Logbuch.system("Govee Umkreis", "nicht eingerichtet: ${f.message}") }
        }.onFailure { eingerichtet = "" }
    }

    fun verlassen(c: Context) {
        // Auch wenn „weg“ schon steht (ein Heimkommen kann Android verschlucken): jedes Verlassen plant das Ausschalten neu.
        val faellig = if (Einstellungen.get(c).goveeNurZuhause) System.currentTimeMillis() + 3 * 60_000L else 0L
        p(c).edit().putBoolean("weg", true).putLong("wegAusFaellig", faellig).apply()
        if (faellig > 0L) Logbuch.system("Govee Umkreis", "Frank verlässt das Haus: Lampe geht in 3 Minuten aus, falls er nicht zurückkommt")
    }

    fun betreten(c: Context) { p(c).edit().putBoolean("weg", false).putLong("wegAusFaellig", 0L).apply() }

    /** Für die Karte: heutiger Stand des Wecklichts als Satz. */
    suspend fun wecklichtText(c: Context): String {
        val e = Einstellungen.get(c)
        if (!e.goveeWecklicht) return "Wecklicht ist aus."
        // Läuft gerade ein Wecklicht, gehört die Ausschaltzeit zu ihm: dann dieses zeigen, nicht schon den nächsten Termin.
        val laufend = p(c).takeIf { it.getLong("weckStartMs", 0L) > 0L }?.let { pr ->
            runCatching { LocalDateTime.parse(pr.getString("weckStart", "")) to pr.getString("weckGrund", "Wecker").orEmpty() }.getOrNull() }
        val s = laufend ?: wecklichtStart(c) ?: return "Kein Wecker nach dem Schlaf geplant, deshalb kein Wecklicht."
        val uhr = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
        val ende = s.first.plusMinutes(e.goveeWeckDauer.toLong())
        val vorbei = LocalDateTime.now() > ende
        val geplant = ausFaellig(c)
        val ausUm = if (geplant > 0L) java.time.Instant.ofEpochMilli(geplant).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime() else s.first.plusMinutes(ausMinuten(c).toLong())
        val aus = if (e.goveeWeckAusAktiv) " Automatisch aus um ${ausUm.format(uhr)} Uhr." else " Bleibt an, bis du sie ausschaltest."
        return if (vorbei) "Heute schon vorbei (${s.first.format(uhr)} Uhr, ${s.second})." + (if (geplant > System.currentTimeMillis()) aus else "")
        else (if (s.first.toLocalDate() == LocalDateTime.now().toLocalDate()) "Heute" else if (s.first.toLocalDate() == LocalDateTime.now().toLocalDate().plusDays(1)) "Morgen" else "Am ${s.first.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM."))}") + " ab ${s.first.format(uhr)} Uhr heller, volle Helligkeit um ${ende.format(uhr)} Uhr (${s.second})." + aus
    }

}

/** Empfängt Betreten und Verlassen des Umkreises der Schlafzimmerlampe. */
class GoveeUmkreisEmpfaenger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ereignis = GeofencingEvent.fromIntent(intent) ?: return
        if (ereignis.hasError()) return
        val app = context.applicationContext
        val uebergang = ereignis.geofenceTransition
        GoveeLampe.bereich.launch {
            runCatching {
                when (uebergang) {
                    Geofence.GEOFENCE_TRANSITION_EXIT -> GoveeAutomatik.verlassen(app)
                    Geofence.GEOFENCE_TRANSITION_ENTER -> GoveeAutomatik.betreten(app)
                }
            }.onFailure { Logbuch.fehler("Govee Umkreis", it) }
        }
    }
}

/** Systemwecker: schaltet die Schlafzimmerlampe nach der eingestellten Leuchtdauer des Wecklichts aus, auch wenn Jarvis im Hintergrund schläft. */
class GoveeAusEmpfaenger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val fertig = goAsync()
        // Die Arbeit läuft im eigenen Rahmen weiter; der Empfänger gibt nach höchstens 50 s frei (Android-Frist), damit kein ANR den Befehl abwürgt.
        val arbeit = GoveeLampe.bereich.launch {
            runCatching { GoveeAutomatik.ausFaelligPruefen(app) }.onFailure { Logbuch.fehler("Govee: automatisch aus", it) }
        }
        GoveeLampe.bereich.launch {
            try { kotlinx.coroutines.withTimeoutOrNull(50_000L) { arbeit.join() } } finally { fertig.finish() }
        }
    }
}
