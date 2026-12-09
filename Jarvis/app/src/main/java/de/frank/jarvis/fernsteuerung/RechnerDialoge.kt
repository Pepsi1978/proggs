package de.frank.jarvis.fernsteuerung

import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import de.frank.jarvis.R
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.data.Geraet
import de.frank.jarvis.meldung.Meldungen
import de.frank.jarvis.meldung.Meldungsarten
import de.frank.jarvis.observability.Logbuch
import de.frank.jarvis.speech.GespraechsFokus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** Öffnet die bestehende Fernwartung zu genau diesem Rechner (Bildschirm bzw. Server-Konsole), wie der seitliche Fernwartungsknopf. */
object Fernwartung {
    fun oeffnen(context: Context, z: Fernziel) {
        val absicht = if (z.konsole) Intent(context, ServerKonsoleActivity::class.java)
            else Intent(context, FernsteuerungActivity::class.java).putExtra(FernsteuerungActivity.EXTRA_ZIEL, z.name)
        if (context !is Activity) absicht.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(absicht)
    }
}

/** Ein Dialog, der auf einem Rechner auf Franks Bestätigung wartet (gemeldet vom Dialogwächter des Rechners über den Relay). */
data class RechnerDialog(
    val id: String, val programm: String, val titel: String, val hinweis: String, val beschreibung: String,
    /** "" = über die Fernwartung bedienbar; kennwort, system, uac = geschützte Abfrage des Betriebssystems; kennwort_app = ein Programm will ein Kennwort. */
    val schutz: String,
    /** "" = offen; "ja" oder "nein" = Frank hat auf Handy oder Tablet schon geantwortet. */
    val antwort: String,
)

data class RechnerLage(
    val ziel: Fernziel, val name: String, val gesperrt: Boolean, val erreichbar: Boolean, val alterS: Long,
    /** false = dem Wächter fehlen die Bedienungshilfen (Mac): Er sieht dann nur geschützte Systemdialoge. */
    val ax: Boolean, val dialoge: List<RechnerDialog>,
) {
    val offen: List<RechnerDialog> get() = dialoge.filter { it.antwort.isEmpty() }
}

/**
 * Bestätigungsdialoge auf Franks Rechnern (Mac, Windows-PC = HP-Laptop, Power-PC, Hostinger-Server): Die Dialogwächter der Rechner melden
 * ihren vollständigen Stand an den Relay; der schickt ihn bei jeder Änderung und beim Verbinden als Signal „rechnerdialoge“.
 * Je Rechner eine Meldung (Meldungsart [Meldungsarten.RECHNERDIALOG]: Ton, Vorlesen, Ruhezeit wie eingestellt) und das Vollbild
 * [RechnerDialogActivity] mit Ja und Nein. Ja öffnet nur die Fernwartung zu diesem Rechner, Nein schließt die Rückfrage; den Dialog am
 * Rechner verändert Jarvis nie. Angesagt wird nur ein neuer Dialog; schon gemeldete (auch nach einem Neustart, [DATEI]) bleiben still.
 * Geschlossene Dialoge nehmen Meldung, Vollbild und noch wartendes Vorlesen sofort zurück. Meldet sich ein Rechner nicht mehr, sagt die
 * Meldung das, statt einen Stand zu behaupten. Rechner werden über ihre Tunnel-Adresse dem [Fernziel] zugeordnet, nie über den Namen.
 */
object RechnerDialoge {
    val lage = MutableStateFlow<Map<Fernziel, RechnerLage>>(emptyMap())

    private const val DATEI = "rechnerdialoge-gemeldet.json"
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val NETZ = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val sperre = Any()

    fun nummer(z: Fernziel) = 410_000 + z.ordinal

    /** So heißt der Rechner in Ansage und Fenster: „Auf deinem Mac …“. */
    fun rechnerWort(z: Fernziel) = when (z) {
        Fernziel.MAC -> "Mac"
        Fernziel.WINDOWS -> "HP-Laptop"
        Fernziel.POWER_PC -> "Power-PC"
        Fernziel.SERVER -> "Hostinger-Server"
    }

    /** Signal „rechnerdialoge“ vom Relay (Waechter.serverSignal). */
    fun empfangen(context: Context, nachricht: JSONObject) {
        val app = context.applicationContext
        val neu = mutableMapOf<Fernziel, RechnerLage>()
        val liste = nachricht.optJSONArray("rechner") ?: JSONArray()
        for (i in 0 until liste.length()) {
            val r = liste.optJSONObject(i) ?: continue
            val ziel = Fernziel.entries.firstOrNull { it.adresse == r.optString("adresse") } ?: continue
            val d = r.optJSONArray("dialoge") ?: JSONArray()
            val dialoge = (0 until d.length()).mapNotNull { d.optJSONObject(it) }.map {
                RechnerDialog(it.optString("id"), it.optString("programm"), it.optString("titel"), it.optString("hinweis"),
                    it.optString("beschreibung"), it.optString("schutz"), it.optString("antwort"))
            }
            neu[ziel] = RechnerLage(ziel, r.optString("name"), r.optBoolean("gesperrt"), r.optBoolean("erreichbar", true), r.optLong("alter_s"), r.optBoolean("ax", true), dialoge)
        }
        synchronized(sperre) {
            val alt = lage.value
            lage.value = neu
            val gemeldet = gemeldetLesen(app)
            for (ziel in (alt.keys + neu.keys).distinct()) abgleichen(app, ziel, neu[ziel], gemeldet)
            gemeldetSchreiben(app, gemeldet)
        }
    }

    private fun abgleichen(app: Context, ziel: Fernziel, l: RechnerLage?, gemeldet: MutableMap<String, Set<String>>) {
        val offen = l?.offen.orEmpty()
        val bisher = gemeldet[ziel.name].orEmpty()
        val ids = offen.map { it.id }.toSet()
        if (l == null || offen.isEmpty()) {
            if (bisher.isNotEmpty()) Logbuch.netz("Rechnerdialog: ${ziel.name} erledigt", if (l == null) "Rechner nicht mehr im Stand" else "keiner mehr offen")
            zuruecknehmen(app, ziel)
            gemeldet.remove(ziel.name)
            return
        }
        val neuGemeldet = ids - bisher
        // Ein nicht erreichbarer Rechner: nichts Neues ansagen, die vorhandene Meldung sagt nur, dass der Stand unklar ist.
        if (!l.erreichbar) {
            if (bisher.isNotEmpty()) zeigen(app, l, laut = false)
            return
        }
        if (neuGemeldet.isNotEmpty()) {
            Logbuch.netz("Rechnerdialog: ${ziel.name} meldet", offen.joinToString { "${it.programm} [${it.schutz.ifEmpty { "frei" }}]" })
            zeigen(app, l, laut = true)
        } else {
            // Nur weniger oder unveränderte Dialoge: still aktualisieren; ein noch wartendes Vorlesen wäre jetzt veraltet.
            if (ids != bisher) Meldungen.vorlesenAbbrechen(Meldungsarten.RECHNERDIALOG, nummer(ziel).toString())
            zeigen(app, l, laut = false)
        }
        gemeldet[ziel.name] = ids
    }

    private fun zuruecknehmen(app: Context, ziel: Fernziel) {
        Meldungen.vorlesenAbbrechen(Meldungsarten.RECHNERDIALOG, nummer(ziel).toString())
        de.frank.jarvis.meldung.WeckerTon.stopp(nummer(ziel))
        runCatching { app.getSystemService(NotificationManager::class.java).cancel(nummer(ziel)) }
    }

    /** Der vorgelesene und angezeigte Satz, ohne Markdown. */
    fun satz(l: RechnerLage): String {
        val wort = rechnerWort(l.ziel)
        val offen = l.offen
        val kern = if (offen.size == 1) {
            val d = offen.first()
            val worum = d.titel.takeIf { it.isNotBlank() && !d.beschreibung.contains(it) }?.let { " Es geht um: „$it“." }.orEmpty()
            "Auf deinem $wort wartet ${d.beschreibung.ifBlank { "ein Dialog" }} auf deine Bestätigung.$worum"
        } else {
            val teile = offen.map { it.beschreibung.ifBlank { "ein Dialog" } }
            "Auf deinem $wort warten ${offen.size} Dialoge auf deine Bestätigung: ${teile.dropLast(1).joinToString(", ")} und ${teile.last()}."
        }
        return kern + schutzSatz(l) + (if (offen.all { it.schutz == "uac" }) " Möchtest du trotzdem die Fernwartung starten, um nachzusehen?" else " Möchtest du jetzt die Fernwartung starten?")
    }

    /** Was nur direkt am Rechner geht, sagt Jarvis ausdrücklich; ein Kennwort überträgt Jarvis nie. */
    fun schutzSatz(l: RechnerLage): String {
        val arten = l.offen.map { it.schutz }.toSet()
        val wort = rechnerWort(l.ziel)
        return buildString {
            if ("uac" in arten) append(" Die Abfrage der Benutzerkontensteuerung lässt sich nur direkt am $wort bestätigen, nicht über die Fernwartung.")
            if ("kennwort" in arten) append(" Das ist eine Kennwortabfrage des Systems; sicher bestätigen kannst du sie nur direkt am $wort.")
            if ("system" in arten) append(" Das ist ein geschützter Systemdialog; den lässt das System womöglich nur direkt am $wort bestätigen.")
            if ("kennwort_app" in arten) append(" Dort wird ein Kennwort verlangt; das gibst du selbst ein, Jarvis überträgt es nie.")
            if (l.gesperrt) append(" Der $wort ist gesperrt; entsperren musst du ihn womöglich direkt am Rechner.")
        }
    }

    fun unklarSatz(l: RechnerLage): String? = if (l.erreichbar) null
        else "Der ${rechnerWort(l.ziel)} meldet sich seit ${maxOf(1, l.alterS / 60)} Minuten nicht mehr; ob dort noch etwas wartet, ist unklar."

    private fun zeigen(app: Context, l: RechnerLage, laut: Boolean) {
        val ziel = l.ziel
        val nr = nummer(ziel)
        val titel = "Bestätigung am ${rechnerWort(ziel)}"
        val text = (unklarSatz(l)?.let { "$it " }.orEmpty()) + satz(l)
        val vollbild = Intent(app, RechnerDialogActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(RechnerDialogActivity.EXTRA_ZIEL, ziel.name)
        val tippen = PendingIntent.getActivity(app, nr, vollbild, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val ja = PendingIntent.getActivity(app, nr + 1000, Intent(vollbild).putExtra(RechnerDialogActivity.EXTRA_WAHL, "ja"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val nein = PendingIntent.getBroadcast(app, nr + 2000, Intent(app, RechnerDialogEmpfaenger::class.java).putExtra(RechnerDialogActivity.EXTRA_ZIEL, ziel.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Während eines Sprachgesprächs oder einer Aufnahme kein Vollbild: Es nähme der Spracherkennung den Vordergrund. Meldung und Ansage
        // folgen dann den Regeln der Meldungsart (lautlos, Vorlesen wartet das Gespräch ab).
        val ruhig = GespraechsFokus.sprachmodus || GespraechsFokus.aufnahme || GespraechsFokus.stilleHinweise
        val bauer = NotificationCompat.Builder(app, "jarvis_ergebnisse").setSmallIcon(R.drawable.ic_stat_jarvis)
            .setContentTitle(titel).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(!laut).setAutoCancel(false).setOngoing(false)
            .setContentIntent(tippen)
            .addAction(0, "Ja, Fernwartung", ja)
            .addAction(0, "Nein", nein)
            .apply { if (laut && !ruhig) setFullScreenIntent(tippen, true) }
        val gezeigt = Meldungen.zeige(app, Meldungsarten.RECHNERDIALOG, nr, bauer, titel, if (laut) satz(l) else null, laut = laut)
        if (laut && !ruhig && gezeigt && de.frank.jarvis.Hintergrundstart.darf(app))
            runCatching { app.startActivity(vollbild) }.onFailure { Logbuch.fehler("Rechnerdialog: Vollbild", it) }
    }

    /**
     * Franks Antwort: „ja“ (Fernwartung geöffnet) oder „nein“. Schließt die Rückfrage sofort hier und über den Relay auch auf dem anderen
     * Gerät; der Dialog am Rechner bleibt unverändert.
     */
    fun antworten(context: Context, ziel: Fernziel, wahl: String) {
        val app = context.applicationContext
        val ids = lage.value[ziel]?.offen?.map { it.id }.orEmpty()
        if (ids.isEmpty()) { zuruecknehmen(app, ziel); return }
        synchronized(sperre) {
            lage.update { m -> m[ziel]?.let { l -> m + (ziel to l.copy(dialoge = l.dialoge.map { if (it.id in ids) it.copy(antwort = wahl) else it })) } ?: m }
            zuruecknehmen(app, ziel)
        }
        Logbuch.netz("Rechnerdialog: ${ziel.name} $wahl", "${ids.size} Dialog(e)")
        bereich.launch {
            val e = Einstellungen.get(app)
            if (e.serverToken.isBlank()) return@launch
            runCatching {
                val rumpf = JSONObject().put("adresse", ziel.adresse).put("ids", JSONArray(ids)).put("wahl", wahl).toString()
                    .toRequestBody("application/json; charset=UTF-8".toMediaType())
                val anfrage = Request.Builder().url("https://${e.serverHost}/geraet/dialog-antwort").header("X-Jarvis-Token", e.serverToken)
                    .header(Geraet.KOPFZEILE, Geraet.kennung).post(rumpf).build()
                NETZ.newCall(anfrage).execute().use { check(it.isSuccessful) { "HTTP ${it.code}" } }
            }.onFailure { Logbuch.fehler("Rechnerdialog: Antwort an den Server", it) }
        }
    }

    private fun gemeldetLesen(app: Context): MutableMap<String, Set<String>> = runCatching {
        val j = JSONObject(File(app.filesDir, DATEI).readText())
        j.keys().asSequence().associateWith { k -> j.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty() }.toMutableMap()
    }.getOrDefault(mutableMapOf())

    private fun gemeldetSchreiben(app: Context, gemeldet: Map<String, Set<String>>) {
        runCatching {
            val j = JSONObject()
            gemeldet.forEach { (k, v) -> j.put(k, JSONArray(v.toList())) }
            File(app.filesDir, DATEI).writeText(j.toString())
        }.onFailure { Logbuch.fehler("Rechnerdialog: gemeldete merken", it) }
    }
}

/** „Nein“ in der Benachrichtigung: schließt die Rückfrage, ohne Jarvis zu öffnen. */
class RechnerDialogEmpfaenger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ziel = Fernziel.entries.firstOrNull { it.name == intent.getStringExtra(RechnerDialogActivity.EXTRA_ZIEL) } ?: return
        RechnerDialoge.antworten(context, ziel, "nein")
    }
}
