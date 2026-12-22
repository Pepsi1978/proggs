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
import kotlinx.coroutines.sync.withLock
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
    /** [neueAufgabe]: aus dem Rückfragefenster (eigene Aufgabe, nicht in den letzten Apps) in die normale Jarvis-Aufgabe. */
    fun oeffnen(context: Context, z: Fernziel, neueAufgabe: Boolean = context !is Activity) {
        val absicht = if (z.konsole) Intent(context, ServerKonsoleActivity::class.java)
            else Intent(context, FernsteuerungActivity::class.java).putExtra(FernsteuerungActivity.EXTRA_ZIEL, z.name)
        if (neueAufgabe) absicht.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
 * Ist an einem Rechner kein Dialog mehr offen, nimmt das Meldung, Vollbild und wartendes oder laufendes Vorlesen sofort zurück; schließt sich
 * nur einer von mehreren, spricht eine laufende Ansage zu Ende. Mehrere Rechner werden nacheinander angesagt. Meldet sich ein Rechner nicht mehr, sagt die
 * Meldung das, statt einen Stand zu behaupten. Rechner werden über ihre Tunnel-Adresse dem [Fernziel] zugeordnet, nie über den Namen.
 * Signale kommen parallel an: Ein Stand mit kleinerer „folge“ als der zuletzt verarbeitete wird verworfen. Franks Antworten bleiben in
 * [ANTWORTEN] gesichert und werden bei jedem Stand erneut gesendet, bis der Relay sie trägt; bis dahin gelten sie hier schon.
 * Während die Fernwartung zu genau diesem Rechner vorn oder nach einem Ja unterwegs ist ([jaUnterwegs]), und in der Ruhezeit kommt kein
 * Vollbild und keine Ansage.
 */
object RechnerDialoge {
    val lage = MutableStateFlow<Map<Fernziel, RechnerLage>>(emptyMap())

    private const val DATEI = "rechnerdialoge-gemeldet.json"
    private const val ANTWORTEN = "rechnerdialoge-antworten.json"
    @Volatile private var letzteFolge = 0L
    /** Rechner, dessen Fernwartung bzw. Server-Konsole gerade vorn ist (FernsteuerungActivity, ServerKonsoleActivity). */
    @Volatile var fernwartungVorn: Fernziel? = null
    /** Rechner, zu dem Frank gerade Ja gesagt hat, bis seine Fernwartung vorn ist (Entsperren, Erreichbarkeit prüfen; setzt [RechnerDialogActivity]). */
    @Volatile var jaUnterwegs: Fernziel? = null
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val NETZ = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val sperre = Any()

    /** Benachrichtigungen 440_000 + Fernziel (Belegung siehe RechnerArt in RechnerKanalFaehigkeit.kt), der Hinweis zu fehlenden Rechten + 100. */
    fun nummer(z: Fernziel) = 440_000 + z.ordinal

    /** So heißt der Rechner in Ansage und Fenster: „Auf deinem Mac …“. */
    fun rechnerWort(z: Fernziel) = when (z) {
        Fernziel.MAC -> "Mac"
        Fernziel.WINDOWS -> "HP-Laptop"
        Fernziel.POWER_PC -> "Power-PC"
        Fernziel.SERVER -> "Hostinger-Server"
        Fernziel.STRIX -> "ROG Strix"
    }

    /** Signal „rechnerdialoge“ vom Relay (Waechter.serverSignal). */
    fun empfangen(context: Context, nachricht: JSONObject) {
        val app = context.applicationContext
        val folge = nachricht.optLong("folge")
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
        var nachsenden = false
        synchronized(sperre) {
            if (folge > 0 && folge < letzteFolge) { Logbuch.netz("Rechnerdialog: älterer Stand verworfen", "$folge < $letzteFolge"); return }
            if (folge > 0) letzteFolge = folge
            // Noch nicht beim Relay angekommene Antworten gelten hier schon; erledigte fallen aus der Liste.
            val offeneAntworten = antwortenLesen(app).filter { a ->
                val l = neu[a.ziel] ?: return@filter false
                a.ids.any { id -> l.dialoge.any { it.id == id && it.antwort.isEmpty() } }
            }
            for (a in offeneAntworten) neu[a.ziel]?.let { l -> neu[a.ziel] = l.copy(dialoge = l.dialoge.map { if (it.id in a.ids && it.antwort.isEmpty()) it.copy(antwort = a.wahl) else it }) }
            antwortenSchreiben(app, offeneAntworten)
            nachsenden = offeneAntworten.isNotEmpty()
            val alt = lage.value
            lage.value = neu
            val gemeldet = gemeldetLesen(app)
            for (ziel in (alt.keys + neu.keys).distinct()) abgleichen(app, ziel, neu[ziel], gemeldet)
            for ((ziel, l) in neu) rechteHinweis(app, ziel, l, gemeldet)
            gemeldetSchreiben(app, gemeldet)
        }
        if (nachsenden) bereich.launch { ausstehendSenden(app) }
    }

    /** Fehlen dem Wächter die Bedienungshilfen, sieht er nur Systemdialoge: einmal je Wechsel melden, nicht vorlesen. */
    private fun rechteHinweis(app: Context, ziel: Fernziel, l: RechnerLage, gemeldet: MutableMap<String, Set<String>>) {
        val schluessel = "ax:${ziel.name}"
        if (l.ax) { gemeldet.remove(schluessel); return }
        if (gemeldet.containsKey(schluessel)) return
        gemeldet[schluessel] = setOf("aus")
        Logbuch.system("Rechnerdialog: ${ziel.name} ohne Bedienungshilfen", "der Wächter sieht nur Systemdialoge")
        Meldungen.ereignis(app, Meldungsarten.RECHNERDIALOG, nummer(ziel) + 100, "Dialogwächter am ${rechnerWort(ziel)} eingeschränkt",
            "Der Wächter am ${rechnerWort(ziel)} sieht nur Systemdialoge: Terminal fehlt dort die Freigabe für die Bedienungshilfen.", vorlesen = false)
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
            if (bisher.isNotEmpty()) zeigen(app, l, lautGewuenscht = false)
            return
        }
        if (neuGemeldet.isNotEmpty()) {
            Logbuch.netz("Rechnerdialog: ${ziel.name} meldet", offen.joinToString { "${it.programm} [${it.schutz.ifEmpty { "frei" }}]" })
            zeigen(app, l, lautGewuenscht = true)
        } else {
            // Nur weniger oder unveränderte Dialoge: still aktualisieren. Wartet die Ansage noch, kommt sie mit dem neuen Stand; spricht sie
            // schon, spricht sie zu Ende (je Fenster nur eine Ansage). Ist die Fernwartung zu diesem Rechner schon vorn, entfällt die wartende.
            val schluessel = nummer(ziel).toString()
            if (ids != bisher && Meldungen.vorlesenWartet(Meldungsarten.RECHNERDIALOG, schluessel)) {
                if (siehtSelbst(ziel)) Meldungen.vorlesenAbbrechen(Meldungsarten.RECHNERDIALOG, schluessel)
                else Meldungen.vorlesenSpaeter(app, Meldungsarten.RECHNERDIALOG, "Bestätigung am ${rechnerWort(ziel)}", satz(l), schluessel)
            }
            zeigen(app, l, lautGewuenscht = false)
        }
        gemeldet[ziel.name] = ids
    }

    /** Frank hat entschieden: wartende oder laufende Ansage (und Weckton) zu diesem Rechner sofort beenden; Meldung und Rückfrage bleiben. */
    fun verstummen(ziel: Fernziel) {
        Meldungen.vorlesenAbbrechen(Meldungsarten.RECHNERDIALOG, nummer(ziel).toString())
        de.frank.jarvis.meldung.WeckerTon.stopp(nummer(ziel))
    }

    /** Frank hat diesen Rechner in der Fernwartung vor sich oder ist nach einem Ja gerade dorthin unterwegs: Er sieht den Dialog selbst. */
    private fun siehtSelbst(ziel: Fernziel) = fernwartungVorn == ziel || jaUnterwegs == ziel

    /**
     * Ja auf diesem Gerät: Das andere liest dieselbe Frage nicht weiter vor. Offen bleibt sie dort, bis die Fernwartung wirklich aufgeht
     * ([antworten]). Kommt das nicht an, spricht das andere Gerät nur seinen Satz zu Ende; deshalb kein zweiter Versuch und kein Fehler.
     */
    fun andereVerstummen(context: Context, ziel: Fernziel) {
        val app = context.applicationContext
        bereich.launch {
            runCatching { senden(Einstellungen.get(app), "dialog-still", JSONObject().put("adresse", ziel.adresse)) }
                .onFailure { Logbuch.netz("Rechnerdialog: ${ziel.name}, anderes Gerät nicht verstummt", it.message.orEmpty()) }
        }
    }

    /** Signal „rechnerdialog_still“: Frank hat am anderen Gerät Ja getippt (siehe [andereVerstummen]). */
    fun stillVomAnderen(nachricht: JSONObject) {
        Fernziel.entries.firstOrNull { it.adresse == nachricht.optString("adresse") }?.let { verstummen(it) }
    }

    /** Kennungen der Dialoge, die an diesem Rechner gerade auf Franks Antwort warten. */
    fun offeneIds(ziel: Fernziel): Set<String> = lage.value[ziel]?.offen?.map { it.id }.orEmpty().toSet()

    /** Hat Frank einen dieser Dialoge inzwischen mit Nein beantwortet (hier, in der Benachrichtigung oder am anderen Gerät)? */
    fun verneint(ziel: Fernziel, ids: Set<String>): Boolean = lage.value[ziel]?.dialoge?.any { it.id in ids && it.antwort == "nein" } == true

    private fun zuruecknehmen(app: Context, ziel: Fernziel) {
        verstummen(ziel)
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
        else "Der ${rechnerWort(l.ziel)} meldet sich seit ${(l.alterS / 60).let { if (it <= 1) "einer Minute" else "$it Minuten" }} nicht mehr; ob dort noch etwas wartet, ist unklar."

    private fun zeigen(app: Context, l: RechnerLage, lautGewuenscht: Boolean) {
        val ziel = l.ziel
        // Sieht Frank den Dialog gleich oder schon selbst, nur still melden.
        val laut = lautGewuenscht && !siehtSelbst(ziel)
        val nr = nummer(ziel)
        val titel = "Bestätigung am ${rechnerWort(ziel)}"
        val text = (unklarSatz(l)?.let { "$it " }.orEmpty()) + satz(l)
        val vollbild = Intent(app, RechnerDialogActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(RechnerDialogActivity.EXTRA_ZIEL, ziel.name)
        val tippen = PendingIntent.getActivity(app, nr, vollbild, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val ja = PendingIntent.getActivity(app, nr + 1000, Intent(vollbild).putExtra(RechnerDialogActivity.EXTRA_WAHL, "ja"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val nein = PendingIntent.getBroadcast(app, nr + 2000, Intent(app, RechnerDialogEmpfaenger::class.java).putExtra(RechnerDialogActivity.EXTRA_ZIEL, ziel.name)
            .putExtra(RechnerDialogActivity.EXTRA_IDS, l.offen.map { it.id }.toTypedArray()), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Während eines Sprachgesprächs oder einer Aufnahme kein Vollbild: Es nähme der Spracherkennung den Vordergrund. Meldung und Ansage
        // folgen dann den Regeln der Meldungsart (lautlos, Vorlesen wartet das Gespräch ab).
        // In der Ruhezeit (oder abgeschaltet) auch kein Vollbild: Es schaltete nachts den Bildschirm ein.
        val ruhig = GespraechsFokus.sprachmodus || GespraechsFokus.aufnahme || GespraechsFokus.stilleHinweise ||
            Meldungen.inRuhe(app, Meldungsarten.RECHNERDIALOG) || !Meldungen.an(app, Meldungsarten.RECHNERDIALOG)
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
     * Gerät; der Dialog am Rechner bleibt unverändert. Die Antwort wird gesichert und bis zum Erfolg erneut gesendet. Fehlt der Stand
     * (Jarvis wurde neu gestartet, die Benachrichtigung stand noch), holt Jarvis ihn zuerst vom Relay.
     * [gezeigt]: die Dialoge, nach denen Frank gefragt wurde. Ein inzwischen neu aufgegangener bleibt offen und gemeldet, statt ungesehen
     * mit beantwortet zu werden. null = alle offenen (Ja: Die sieht er gleich selbst in der Fernwartung).
     */
    fun antworten(context: Context, ziel: Fernziel, wahl: String, gezeigt: Set<String>? = null) {
        val app = context.applicationContext
        zuruecknehmen(app, ziel)
        bereich.launch {
            if (lage.value[ziel] == null) laden(app)
            var anzahl = 0
            synchronized(sperre) {
                val offen = offeneIds(ziel)
                val ids = if (gezeigt == null) offen else offen intersect gezeigt
                anzahl = ids.size
                if (ids.isNotEmpty()) {
                    lage.update { m -> m[ziel]?.let { l -> m + (ziel to l.copy(dialoge = l.dialoge.map { if (it.id in ids) it.copy(antwort = wahl) else it })) } ?: m }
                    // Eine ältere, noch nicht angekommene Antwort zu anderen Dialogen dieses Rechners bleibt gesichert.
                    val uebrige = antwortenLesen(app).map { if (it.ziel == ziel) it.copy(ids = it.ids - ids) else it }.filter { it.ids.isNotEmpty() }
                    antwortenSchreiben(app, uebrige + Antwort(ziel, ids.toList(), wahl))
                }
                // Was nicht zur Frage gehörte, bleibt gemeldet; nur wenn nichts mehr offen ist, geht die Meldung ganz weg.
                val l = lage.value[ziel]
                if (l == null || l.offen.isEmpty()) zuruecknehmen(app, ziel) else if (ids.isNotEmpty()) zeigen(app, l, lautGewuenscht = false)
            }
            if (anzahl == 0) return@launch
            Logbuch.netz("Rechnerdialog: ${ziel.name} $wahl", "$anzahl Dialog(e)")
            ausstehendSenden(app)
        }
    }

    /**
     * „Ja“ per Sprache: derselbe Weg wie „Ja, Fernwartung“ in der Benachrichtigung (Entsperren, prüfen, öffnen). false = Jarvis darf sich
     * gerade nicht nach vorn holen.
     */
    fun jaOeffnen(context: Context, ziel: Fernziel): Boolean {
        val app = context.applicationContext
        if (!de.frank.jarvis.Hintergrundstart.darf(app)) return false
        return runCatching {
            app.startActivity(Intent(app, RechnerDialogActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(RechnerDialogActivity.EXTRA_ZIEL, ziel.name).putExtra(RechnerDialogActivity.EXTRA_WAHL, "ja"))
        }.onFailure { Logbuch.fehler("Rechnerdialog: Ja per Sprache", it) }.isSuccess
    }

    /** Holt den Stand vom Relay (GET /geraet/dialoge), etwa wenn das Vollbild nach einem Neustart von Jarvis ohne Stand öffnet. */
    suspend fun laden(context: Context) = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val e = Einstellungen.get(app)
        if (e.serverToken.isBlank()) return@withContext
        runCatching {
            val anfrage = Request.Builder().url("https://${e.serverHost}/geraet/dialoge").header("X-Jarvis-Token", e.serverToken)
                .header(Geraet.KOPFZEILE, Geraet.kennung).build()
            NETZ.newCall(anfrage).execute().use { a ->
                check(a.isSuccessful) { "HTTP ${a.code}" }
                empfangen(app, JSONObject(a.body?.string().orEmpty()))
            }
        }.onFailure { Logbuch.fehler("Rechnerdialog: Stand holen", it) }
    }

    private data class Antwort(val ziel: Fernziel, val ids: List<String>, val wahl: String)
    private val sendeSperre = kotlinx.coroutines.sync.Mutex()

    /** Sendet alle gesicherten Antworten; was der Relay annimmt, fällt aus der Liste, der Rest folgt beim nächsten Stand. */
    private suspend fun ausstehendSenden(app: Context) = sendeSperre.withLock {
        val e = Einstellungen.get(app)
        if (e.serverToken.isBlank()) return@withLock
        for (a in synchronized(sperre) { antwortenLesen(app) }) {
            val ok = runCatching {
                senden(e, "dialog-antwort", JSONObject().put("adresse", a.ziel.adresse).put("ids", JSONArray(a.ids)).put("wahl", a.wahl))
            }.onFailure { Logbuch.fehler("Rechnerdialog: Antwort an den Server", it) }.isSuccess
            if (ok) synchronized(sperre) { antwortenSchreiben(app, antwortenLesen(app).filter { it != a }) }
        }
    }

    /** POST an den Relay; wirft, wenn er nicht annimmt. */
    private fun senden(e: Einstellungen, weg: String, rumpf: JSONObject) {
        check(e.serverToken.isNotBlank()) { "kein Server-Zugang" }
        val anfrage = Request.Builder().url("https://${e.serverHost}/geraet/$weg").header("X-Jarvis-Token", e.serverToken)
            .header(Geraet.KOPFZEILE, Geraet.kennung).post(rumpf.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())).build()
        NETZ.newCall(anfrage).execute().use { check(it.isSuccessful) { "HTTP ${it.code}" } }
    }

    private fun antwortenLesen(app: Context): List<Antwort> = runCatching {
        val liste = JSONArray(File(app.filesDir, ANTWORTEN).readText())
        (0 until liste.length()).mapNotNull { liste.optJSONObject(it) }.mapNotNull { j ->
            val ziel = Fernziel.entries.firstOrNull { it.name == j.optString("ziel") } ?: return@mapNotNull null
            val ids = j.optJSONArray("ids")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            Antwort(ziel, ids, j.optString("wahl"))
        }
    }.getOrDefault(emptyList())

    private fun antwortenSchreiben(app: Context, liste: List<Antwort>) {
        runCatching {
            val a = JSONArray()
            liste.forEach { a.put(JSONObject().put("ziel", it.ziel.name).put("ids", JSONArray(it.ids)).put("wahl", it.wahl)) }
            File(app.filesDir, ANTWORTEN).writeText(a.toString())
        }.onFailure { Logbuch.fehler("Rechnerdialog: Antworten sichern", it) }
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
        RechnerDialoge.antworten(context, ziel, "nein", intent.getStringArrayExtra(RechnerDialogActivity.EXTRA_IDS)?.toSet())
    }
}
