package de.frank.jarvis.gedaechtnis

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.provider.CalendarContract
import de.frank.jarvis.faehigkeit.Register
import de.frank.jarvis.faehigkeit.TagebuchFaehigkeit
import de.frank.jarvis.observability.Logbuch
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val AKTION_UPDATE_SIGNAL = "de.frank.updatestation.UPDATE_SIGNAL"
private const val PAKET_UPDATESTATION = "de.frank.updatestation"

/**
 * Der Hintergrund-Agent des Live-Gedächtnisses. Läuft im Dienst von Jarvis, also rund um die Uhr:
 *
 * - **Änderungssignale:** Geniale Aufgaben, Geniale Ideen, Genialer Wecker, Stack-Labor und Entropie Reductor melden jede Änderung
 *   über ihre Jarvis-Brücke (`notifyChange`), der Kalender des Handys ebenso. Der Wächter liest dann genau den
 *   betroffenen Bereich neu, entprellt um 1,5 Sekunden (Kalender-Synchronisierungen kommen in Schüben).
 * - **Sicherheitsnetz:** Er frischt jeden Bereich auf, dessen Abstand abgelaufen ist (die signalfähigen Apps alle
 *   30 Minuten, Lokales alle 10 bis 15). Mehr braucht es nicht: Signale, eigene Schreibaktionen und jede Frage frischen
 *   die Bereiche ohnehin sofort auf. Er schaut jede Minute nach, liest aber nur Fälliges.
 * - **Neuer Tag:** Nach Mitternacht liest er alles neu (heute, morgen und die Rückblicke verschieben sich).
 * - **Lernen:** Ruht ein Gespräch zehn Minuten oder ist die Aktualitätsprüfung fällig (etwa alle sechs Stunden), stößt er
 *   einen Lernlauf an ([Lernlauf.anstossen]). Der läuft in eigenem Rahmen weiter; die Minutenrunde wartet nie darauf.
 */
object Waechter {
    private class Quelle(val name: String, val adresse: Uri, val bereiche: List<Bereich>)

    private val QUELLEN = listOf(
        Quelle("Geniale Aufgaben", Uri.parse("content://de.frank.aufgaben.jarvis"), listOf(Bereich.AUFGABEN)),
        Quelle("Geniale Ideen", Uri.parse("content://de.frank.genialeideen.jarvis"), listOf(Bereich.IDEEN)),
        Quelle("Ziele", Uri.parse("content://de.frank.ziele.jarvis"), listOf(Bereich.ZIELE)),
        Quelle("Genialer Wecker", Uri.parse("content://de.frank.genialerwecker.jarvis"), listOf(Bereich.WECKER)),
        Quelle("Stack-Labor", Uri.parse("content://de.frank.stacklabor.werftstudio.jarvis"), listOf(Bereich.STACKS)),
        Quelle("Entropie Reductor", Uri.parse("content://de.frank.entropyreducer.jarvis"), listOf(Bereich.BIODATEN, Bereich.TRAININGS)),
        Quelle("Entropie Reductor", Uri.parse("content://de.frank.entropyreducer.debug.jarvis"), listOf(Bereich.BIODATEN, Bereich.TRAININGS)),
        Quelle("Kalender", CalendarContract.CONTENT_URI, listOf(Bereich.TERMINE, Bereich.RAHMEN)),
    )

    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var schleife: Job? = null
    private val beobachter = HashMap<Uri, ContentObserver>()
    private val entprellt = HashMap<String, Job>()
    private val handler by lazy { Handler(HandlerThread("jarvis-waechter").apply { start() }.looper) }

    @Synchronized
    fun starte(context: Context) {
        val app = context.applicationContext
        if (schleife?.isActive == true) return
        Lagebild.lade(app)
        registriere(app)
        schleife = bereich.launch { laufe(app) }
        Logbuch.gedaechtnis("Wächter gestartet", "${beobachter.size} von ${QUELLEN.size} Quellen melden Änderungen")
    }

    @Synchronized
    fun stoppe(context: Context) {
        schleife?.cancel()
        schleife = null
        beobachter.values.forEach { runCatching { context.applicationContext.contentResolver.unregisterContentObserver(it) } }
        beobachter.clear()
    }

    /** Meldet sich bei allen Quellen an, die noch fehlen. Fehlt eine App oder die Kalender-Erlaubnis, folgt der nächste Versuch später. */
    @Synchronized
    private fun registriere(app: Context) {
        QUELLEN.filter { it.adresse !in beobachter }.forEach { q ->
            val b = object : ContentObserver(handler) {
                override fun onChange(selbst: Boolean) = signal(app, q)
                override fun onChange(selbst: Boolean, uri: Uri?) = signal(app, q)
            }
            runCatching { app.contentResolver.registerContentObserver(q.adresse, true, b); beobachter[q.adresse] = b }
        }
    }

    private fun signal(app: Context, q: Quelle) {
        synchronized(entprellt) {
            entprellt[q.name]?.cancel()
            entprellt[q.name] = bereich.launch {
                delay(1_500)
                val beginn = System.currentTimeMillis()
                // Immer neu lesen: Das Entprellen bündelt die Signale schon, und eine gerade endende ältere Lesung darf die Änderung nicht verdecken.
                val neu = runCatching { Lagebild.auffrischen(app, q.bereiche, "Änderung in ${q.name}") }.getOrDefault(false)
                Logbuch.gedaechtnis("Änderungssignal ${q.name}", if (neu) "Gedächtnis aktualisiert" else "ohne inhaltliche Änderung", System.currentTimeMillis() - beginn)
                // Dienstplan geändert: Abfahrtsprüfung und Auswertungslauf hängen an Schichten und Schlafzeiten, also neu planen.
                // Sonst bliebe etwa ein nachts eingetragener Tagdienst ohne Losfahr-Meldung, weil im Schlaf kein Dienststart neu plant.
                if (Bereich.RAHMEN in q.bereiche) {
                    runCatching { de.frank.jarvis.fahrt.Abfahrt.stelle(app) }.onFailure { Logbuch.fehler("Wächter: Abfahrt neu planen", it) }
                    runCatching { de.frank.jarvis.auswertung.Zeitplan.stelle(app) }.onFailure { Logbuch.fehler("Wächter: Zeitplan neu planen", it) }
                }
            }
        }
    }

    /** Ein Signal des Servers über die Verbindung. „tagebuch“: In Drive kam ein Eintrag dazu oder wurde geändert. */
    fun serverSignal(context: Context, nachricht: JSONObject) {
        val app = context.applicationContext
        val art = nachricht.optString("signal")
        if (art == "update") {
            // Neue APK im Update-Ordner (apk-update am PC): UpdateStation sofort wecken, sie prüft und lädt vor.
            val wecken = Intent(AKTION_UPDATE_SIGNAL).setPackage(PAKET_UPDATESTATION)
                .putExtra("projekt", nachricht.optString("projekt"))
                .putExtra("paket", nachricht.optString("paket"))
                .putExtra("versionCode", nachricht.optLong("versionCode"))
            // Mit Absender-Kennung: UpdateStation prüft daran Franks Schlüssel (statt über die geteilte Erlaubnis BRUECKE).
            runCatching {
                if (android.os.Build.VERSION.SDK_INT >= 34)
                    app.sendBroadcast(wecken, null, android.app.BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle())
                else app.sendBroadcast(wecken)
            }.onFailure { Logbuch.fehler("Signal Update an UpdateStation", it) }
            Logbuch.netz("Signal Update", "${nachricht.optString("projekt")} vc ${nachricht.optLong("versionCode")} an UpdateStation")
            return
        }
        if (art == "ablage") {
            // Eine andere Jarvis-Version hat etwas in die gemeinsame Ablage gelegt.
            de.frank.jarvis.ablage.AblageSync.anstossen()
            return
        }
        if (art == "geraeteabgleich") {
            // Das andere Gerät (Handy bzw. Tablet) hat einen neuen Stand einer angebundenen App hochgeladen.
            // Das Signal nennt die Art des Dokuments: Nur die betroffene Schleife läuft an (ohne Art, älterer Server: beide).
            val dokument = nachricht.optString("art")
            if (dokument.isEmpty() || dokument == "appdaten") de.frank.jarvis.abgleich.GeraeteAbgleich.anstossen()
            if (dokument != "appdaten") de.frank.jarvis.abgleich.GedaechtnisAbgleich.anstossen()
            return
        }
        if (art == "programmieren" || art == "programmier_spiegel") {
            // Fortschritt oder Rückfrage einer Programmier-Sitzung am PC (Hook über den Relay): Benachrichtigung und Gespräch.
            runCatching { Register.alle(app).filterIsInstance<de.frank.jarvis.faehigkeit.ProgrammierFaehigkeit>().firstOrNull()?.meldungVomServer(nachricht) }
                .onFailure { Logbuch.fehler("Signal Programmieren", it) }
            return
        }
        if (art == "rechnerdialoge") {
            // Stand der Bestätigungsdialoge auf Franks Rechnern (Dialogwächter über den Relay): Meldung, Vollbild, Vorlesen.
            runCatching { de.frank.jarvis.fernsteuerung.RechnerDialoge.empfangen(app, nachricht) }.onFailure { Logbuch.fehler("Signal Rechnerdialoge", it) }
            return
        }
        if (art == "rechnerdialog_still") {
            // Frank hat die Fernwartungsfrage am anderen Gerät mit Ja beantwortet: hier nicht weiter vorlesen.
            de.frank.jarvis.fernsteuerung.RechnerDialoge.stillVomAnderen(nachricht)
            return
        }
        if (art == "agentenkanal") {
            // Post von Jarvis Mac OS, Jarvis Windows HP, Jarvis Windows Power-PC oder Jarvis Windows ROG Strix (Feld geraet): kann beim Neuverbinden wiederkommen, die Fähigkeit erkennt das an der id.
            runCatching {
                val alle = Register.alle(app)
                val ziel = when (nachricht.optString("geraet")) {
                    "hp" -> alle.filterIsInstance<de.frank.jarvis.faehigkeit.WindowsHpJarvisFaehigkeit>().firstOrNull()
                    "power" -> alle.filterIsInstance<de.frank.jarvis.faehigkeit.WindowsPowerJarvisFaehigkeit>().firstOrNull()
                    "strix" -> alle.filterIsInstance<de.frank.jarvis.faehigkeit.WindowsStrixJarvisFaehigkeit>().firstOrNull()
                    else -> alle.filterIsInstance<de.frank.jarvis.faehigkeit.MacJarvisFaehigkeit>().firstOrNull()
                }
                ziel?.empfangen(nachricht.optJSONObject("nachricht"))
            }
                .onFailure { Logbuch.fehler("Signal Agentenkanal", it) }
            return
        }
        if (art != "tagebuch") return
        bereich.launch {
            val beginn = System.currentTimeMillis()
            // Nur die letzten Wochen holen (schnell, löscht nichts); der volle Abgleich bleibt dem regelmäßigen Lauf.
            runCatching { Register.alle(app).filterIsInstance<TagebuchFaehigkeit>().firstOrNull()?.synchronisiere(tage = 40) }
            val neu = runCatching { Lagebild.auffrischen(app, listOf(Bereich.TAGEBUCH), "neuer Tagebucheintrag") }.getOrDefault(false)
            Logbuch.gedaechtnis("Signal Tagebuch", if (neu) "Gedächtnis aktualisiert" else "ohne inhaltliche Änderung", System.currentTimeMillis() - beginn)
        }
    }

    private suspend fun laufe(app: Context) {
        var tag = LocalDate.now()
        var letzteAnmeldung = System.currentTimeMillis()
        var sprachSeit = 0L
        // Kurz warten: Beim Start des Dienstes haben Verbindung und Auswertung Vorrang.
        delay(4_000)
        while (bereich.isActive) {
            val jetzt = System.currentTimeMillis()
            if (jetzt - letzteAnmeldung > 10 * 60_000L) { registriere(app); letzteAnmeldung = jetzt }
            val neuerTag = LocalDate.now() != tag
            val abschnitte = Lagebild.stand.value.abschnitte
            // Während eines Sprachgesprächs liest der Wächter keine Apps nach (Regel: Sprachmodus vor Hintergrundarbeit), höchstens 10 Minuten lang
            // und nie über einen Tageswechsel: Sonst stützten sich die Antworten eines langen Gesprächs auf veraltete Live-Bereiche.
            if (!de.frank.jarvis.speech.GespraechsFokus.sprachmodus) sprachSeit = 0L else if (sprachSeit == 0L) sprachSeit = jetzt
            val sprachePlatz = sprachSeit != 0L && !neuerTag && jetzt - sprachSeit < 10 * 60_000L
            // Internet-Bereiche ohne nutzbares Internet auslassen (kein aussichtsloses Warten bis zum Zeitlimit, alter Stand bleibt) und nach der
            // Wiederkehr sofort nachholen, wenn ihr letzter Versuch während der Unterbrechung scheiterte.
            val internet = de.frank.jarvis.observability.Netzlage.nutzbar(app)
            val wiederDa = de.frank.jarvis.observability.Netzlage.wiederDaSeit()
            val faellig = (if (sprachePlatz) emptyList() else if (neuerTag) Bereich.entries.toList() else Bereich.entries.filter { b ->
                abschnitte[b]?.let { jetzt - it.zuletzt >= b.abstandMs || (b in Bereich.INTERNET && it.fehler.isNotEmpty() && it.versucht in 1 until wiederDa) } ?: true
            }).filter { internet || it !in Bereich.INTERNET }
            if (faellig.isNotEmpty()) {
                val beginn = System.currentTimeMillis()
                runCatching { Lagebild.auffrischen(app, faellig, if (neuerTag) "neuer Tag" else "regelmäßig") }
                    .onFailure { Logbuch.fehler("Wächter: Auffrischen", it) }
                val ms = System.currentTimeMillis() - beginn
                if (ms > 5_000 || neuerTag) Logbuch.gedaechtnis("Wächter-Runde", faellig.joinToString(",") { it.kennung }, ms)
            }
            tag = LocalDate.now()
            runCatching { Lernlauf.anstossen(app) }.onFailure { Logbuch.fehler("Lernlauf anstoßen", it) }
            // Im eigenen Rahmen: Die Minutenrunde wartet nie auf das Modell.
            bereich.launch { runCatching { de.frank.jarvis.ablage.ErinnerungHinweis.pruefen(app) }.onFailure { Logbuch.fehler("Erinnerungshinweis", it) } }
            // Wichtige E-Mails: alle drei Stunden still im Hintergrund, nie während eines Sprachgesprächs.
            bereich.launch { runCatching { de.frank.jarvis.faehigkeit.WichtigeMails.automatisch(app) }.onFailure { Logbuch.fehler("Wichtige E-Mails", it) } }
            // Tagesauswertung: eine wegen fehlenden Internets zurückgestellte Deutung nachholen, sobald es wieder da ist.
            runCatching { de.frank.jarvis.auswertung.Zeitplan.beiNetzNachholen(app) }.onFailure { Logbuch.fehler("Zeitplan: Nachholen", it) }
            bereich.launch { runCatching { de.frank.jarvis.ablage.HausmuellPlaner.pruefen(app) }.onFailure { Logbuch.fehler("Hausmüll-Erinnerungen", it) } }
            // Kaffeemaschine wach halten: Signal höchstens alle 10 Minuten, nur am Handy und nur, wenn der Schalter an ist.
            bereich.launch { runCatching { de.frank.jarvis.kaffee.Kaffeemaschine.wachHalten(app) }.onFailure { Logbuch.fehler("Kaffeemaschine wach halten", it) } }
            // LED-Licht: abends an, zur Ausschaltzeit aus, Umkreis um Zuhause; nur am Handy.
            bereich.launch { runCatching { de.frank.jarvis.licht.LichtAutomatik.pruefen(app) }.onFailure { Logbuch.fehler("Licht-Automatik", it) } }
            // Schlafzimmerlampe (Govee): Timer, Wecklicht mit Genialer Wecker, aus beim Verlassen; nur am Handy.
            bereich.launch { runCatching { de.frank.jarvis.govee.GoveeAutomatik.pruefen(app) }.onFailure { Logbuch.fehler("Govee-Automatik", it) } }
            // Anker PowerConf: Umkreis pflegen und, solange er nicht verbunden ist, weiter suchen.
            bereich.launch { runCatching { de.frank.jarvis.audio.AnkerVerbindung.pruefen(app) }.onFailure { Logbuch.fehler("Anker-Verbindung", it) } }
            // Ein fester Minutentakt: Die Runde selbst kostet nichts, wenn nichts fällig ist. Kürzer zu schlafen brächte nichts
            // (die Abstände sind lang) und ließe einen gestörten Bereich, dessen Stand stehen bleibt, im Sekundentakt neu lesen.
            delay(60_000L)
        }
    }
}
