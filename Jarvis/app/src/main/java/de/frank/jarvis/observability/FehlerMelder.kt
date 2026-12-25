package de.frank.jarvis.observability

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.frank.jarvis.data.Protokoll
import de.frank.jarvis.meldung.Meldungen
import de.frank.jarvis.meldung.Meldungsarten
import java.util.concurrent.Executors

/**
 * Meldet Frank jeden Fehler von Jarvis auf Handy und Tablet, abschaltbar unter Einstellungen → Benachrichtigungen (dann nur Logbuch und Aktivität), seit 24.12.2026 (Nachtrag NL6R59) nur noch mit dem allgemeinen
 * Hinweis, dass ein Fehler auftrat: als Benachrichtigung ohne Ton (Kanal „Jarvis-Fehler“) und vorgelesen ([Meldungsarten.FEHLER], mit Ruhezeit).
 * Funktion, Fehler, Ursache und Rückfallebene stehen unter Aktivität ([Protokoll.fehlerErgaenzen]). Gespeist aus [Logbuch.fehler] und gezielt
 * aus der Sprachausgabe (auch wenn der Rückfall gelang). Vorgelesen wird höchstens alle [ANSAGE_ABSTAND_MS], damit ein Fehler der
 * Sprachausgabe beim Vorlesen keine Schleife auslöst.
 * Schutz vor Schleifen und Flut: läuft auf eigenem Faden, eigene Fehler gehen nur ins Android-Log (nie zurück ins Logbuch);
 * je Funktion, Fehlerart und Ausgang höchstens eine Meldung in [SPERRE_MS]; je Stunde höchstens [HOECHSTENS_JE_STUNDE],
 * mit eigenem Kontingent für Vorrang-Meldungen (Sprachausgabe), damit häufige andere Fehler sie nicht verdrängen.
 */
object FehlerMelder {
    private const val TAG = "JarvisFehlerMelder"
    private const val KANAL = "jarvis_fehler"
    private const val TITEL = "Fehler in Jarvis"
    private const val GRUPPE = "jarvis_fehler"
    /** Eigenes Tag: Die Nummern stoßen so nie mit Timer-, Stoppuhr- oder Dienst-Meldungen zusammen. */
    private const val MELDE_TAG = "jarvis_fehler"
    private const val SPERRE_MS = 30 * 60_000L
    private const val STUNDE_MS = 3_600_000L
    private const val HOECHSTENS_JE_STUNDE = 12

    @Volatile private var app: Context? = null
    private val faden = Executors.newSingleThreadExecutor { r -> Thread(r, "jarvis-fehlermelder").apply { isDaemon = true } }
    // Auf [faden] benutzt (beim Absturz einmalig vom abstürzenden Faden), darum synchronisiert.
    private val zuletzt = HashMap<String, Long>()
    private val stunde = HashMap<Boolean, ArrayDeque<Long>>()
    /** Bei erschöpftem Kontingent oder ausgeschalteter Meldung ohne Anzeige, aber unter Aktivität eingetragen (je Fehlerart wieder nach [SPERRE_MS]). */
    private val nurEingetragen = HashMap<String, Long>()
    private enum class Faellig { NEIN, NUR_EINTRAG, JA }

    fun starte(context: Context) { if (app == null) app = context.applicationContext }

    /**
     * [funktion]: betroffene Funktion für Menschen („Sprachausgabe“). [fehler]: was passiert ist. [rueckfall]: null = keine
     * Rückfallebene beteiligt oder unbekannt, sonst ein Satz, ob und womit sie gegriffen hat. [stimme]: bei der Sprachausgabe der
     * Anbieter der gescheiterten Stimme. [vorrang]: eigenes Stundenkontingent.
     */
    fun melde(funktion: String, fehler: String, rueckfall: String? = null, stimme: String? = null, vorrang: Boolean = false, stelle: String? = null, zeit: Long = System.currentTimeMillis()) {
        // Ein Fehler beim Melden selbst (etwa über das Logbuch) löst nie eine weitere Meldung aus.
        if (Thread.currentThread().name == "jarvis-fehlermelder") return
        val ctx = app ?: return
        // [zeit]: Zeitpunkt des Fehlers, nicht der Anzeige (auch nach der Nachfrist der Netzeinordnung); er steht im Reparaturauftrag.
        runCatching { faden.execute { zeigeWennFaellig(ctx, funktion, fehler, rueckfall, stimme, vorrang, stelle, zeit) } }
    }

    /** Für den Absturz: sofort auf dem abstürzenden Faden, denn danach läuft kein Melde-Faden mehr. */
    fun meldeAbsturz(faden: String, fehler: Throwable) {
        val ctx = app ?: return
        runCatching {
            zeigeWennFaellig(ctx, "Absturz von Jarvis ($faden)", "${fehler.javaClass.simpleName}: ${fehler.message.orEmpty()}", null, null, vorrang = true,
                stelle = runCatching { FehlerAuftrag.stelle(fehler) }.getOrNull(), zeit = System.currentTimeMillis(), gruendlich = false)
        }
    }

    /**
     * Extra der Fehlerbenachrichtigung: nur die einmalige Kennung ihres Reparaturauftrags. Der Text liegt app-privat ([FehlerAuftrag.ablegen]);
     * eine fremde App kann so keinen eigenen Auftrag einschleusen, und ein Tipp bereitet ihn genau einmal vor.
     */
    const val EXTRA_KENNUNG = "de.frank.jarvis.fehler_auftrag_kennung"

    /** Sperre und Stundenkontingent; nur dieser kurze Teil ist synchronisiert (der Absturz wartet so nie auf das Lesen des Logbuchs). */
    @Synchronized
    private fun faellig(schluessel: String, vorrang: Boolean, an: Boolean): Faellig {
        val jetzt = SystemClock.elapsedRealtime()
        zuletzt.entries.removeAll { it.value <= jetzt - SPERRE_MS }
        if (zuletzt.containsKey(schluessel)) return Faellig.NEIN
        val liste = stunde.getOrPut(vorrang) { ArrayDeque() }
        while (liste.isNotEmpty() && liste.first() <= jetzt - STUNDE_MS) liste.removeFirst()
        // Ausgeschaltet: weder Sperre noch Kontingent verbrauchen, damit nach dem Einschalten der nächste Fehler sofort meldet.
        if (!an || liste.size >= HOECHSTENS_JE_STUNDE) {
            nurEingetragen.entries.removeAll { it.value <= jetzt - SPERRE_MS }
            return if (nurEingetragen.put(schluessel, nurEingetragen[schluessel] ?: jetzt) != null) Faellig.NEIN else Faellig.NUR_EINTRAG
        }
        liste.addLast(jetzt)
        zuletzt[schluessel] = jetzt
        return Faellig.JA
    }

    /** [gruendlich] = false beim Absturz: kein Logbuch-Lesen und kein Entschlüsseln der Helfer-Zugänge auf dem abstürzenden Faden. */
    private fun zeigeWennFaellig(
        ctx: Context, funktion: String, fehler: String, rueckfall: String?, stimme: String?, vorrang: Boolean,
        stelle: String? = null, zeit: Long = System.currentTimeMillis(), gruendlich: Boolean = true,
    ) {
        try {
            val schluessel = funktion.take(60) + "|" + art(fehler) + "|" + art(rueckfall.orEmpty())
            val faellig = faellig(schluessel, vorrang, eingeschaltet(ctx, gruendlich))
            if (faellig == Faellig.NEIN) return
            // Vor der Meldung: Sie schickt Frank zur Aktivität, dort muss der Fehler stehen.
            Protokoll.fehlerErgaenzen(ctx, funktion, fehler, buildString {
                if (stimme != null) append("Stimme: ").append(stimme).append('\n')
                append(fehler).append("\nUrsache: ").append(ursache(fehler))
                if (rueckfall != null) append("\nRückfallebene: ").append(rueckfall)
                if (stelle != null) append("\nStelle im Code:\n").append(stelle)
            }, zeit, sofort = !gruendlich)
            if (faellig == Faellig.NUR_EINTRAG) return
            // Ohne Erlaubnis erscheint keine Meldung: dann auch keinen Auftrag bauen.
            val kennung = if (!erlaubt(ctx)) null else runCatching {
                val auftrag = reparaturAuftrag(ctx, funktion, fehler, rueckfall, stimme, stelle, zeit, gruendlich)
                java.util.UUID.randomUUID().toString().also { FehlerAuftrag.ablegen(ctx, it, auftrag) }
            }.onFailure { Log.w(TAG, "Reparaturauftrag nicht möglich", it) }.getOrNull()
            // Der Auftrag liest das Logbuch und dauert: Hat Frank inzwischen ausgeschaltet, erscheint nichts mehr.
            if (gruendlich && !eingeschaltet(ctx, true)) return
            // Scheitert der Auftrag, bleibt die Meldung wie bisher (Tipp öffnet nur Jarvis).
            zeige(ctx, schluessel.hashCode(), kennung)
            // Beim Absturz endet der Prozess gleich: keine Stimme mehr.
            if (gruendlich) vorlesen(ctx)
            Logbuch.system("Fehlermeldung angezeigt", "$funktion | ${fehler.take(120)} | ${rueckfall ?: "-"}")
        } catch (t: Throwable) {
            Log.w(TAG, "Fehlermeldung nicht möglich", t)
        }
    }

    /**
     * Franks Schalter. Der Absturz ([gruendlich] = false) liest nur die Merkdatei: Die Einstellungen zu öffnen hieße Keystore, Sperre und
     * Schreibzugriffe auf dem abstürzenden Faden, womöglich mitten in einer Wiederherstellung. Nicht lesbar heißt an, wie die Vorgabe.
     */
    private fun eingeschaltet(ctx: Context, gruendlich: Boolean): Boolean =
        runCatching { if (gruendlich) Meldungen.an(ctx, Meldungsarten.FEHLER) else !ausDatei(ctx).exists() }.getOrDefault(true)

    private fun ausDatei(ctx: Context) = java.io.File(ctx.noBackupFilesDir, "fehlermeldungen_aus")

    /**
     * Nach dem Umschalten und beim Start (Wiederherstellung, Umzug): zieht die Merkdatei nach. Ausgeschaltet verschwinden auch schon
     * angezeigte Meldungen, und eine laufende Ansage verstummt; die Fehler stehen weiter unter Aktivität. Auf [faden], also nach einer gerade entstehenden Meldung.
     */
    fun schalterNachziehen(context: Context) {
        val ctx = context.applicationContext
        runCatching {
            faden.execute {
                runCatching {
                    if (Meldungen.an(ctx, Meldungsarten.FEHLER)) { ausDatei(ctx).delete(); return@execute }
                    ausDatei(ctx).createNewFile()
                    ctx.getSystemService(NotificationManager::class.java).activeNotifications.filter { it.tag == MELDE_TAG }.forEach { entfernen(ctx, it.id) }
                    android.os.Handler(android.os.Looper.getMainLooper()).post { verstummen() }
                }.onFailure { Log.w(TAG, "Schalter der Fehlermeldungen nicht nachgezogen", it) }
            }
        }
    }

    /** Der allgemeine Hinweis; mit Franks eigenem Vorlesetext nur für die Stimme. */
    private fun hinweis() = Meldungsarten.FEHLER.eigenerTextStandard.orEmpty().replace("{geraet}", de.frank.jarvis.data.Geraet.wort)

    private const val ANSAGE_ABSTAND_MS = 5 * 60_000L
    private var angesagt = 0L

    /** Liest den Hinweis vor, wenn eingeschaltet und keine Ruhezeit; wartet Gespräch, Aufnahme und laufendes Vorlesen ab. */
    private fun vorlesen(ctx: Context, probe: Boolean = false) {
        if (!probe) {
            if (!Meldungen.vorlesenAn(ctx, Meldungsarten.FEHLER)) return
            val jetzt = SystemClock.elapsedRealtime()
            if (angesagt > 0 && jetzt - angesagt < ANSAGE_ABSTAND_MS) return
            angesagt = jetzt
        }
        Meldungen.vorlesenSpaeter(ctx, Meldungsarten.FEHLER, TITEL, Meldungen.profil(ctx, Meldungsarten.FEHLER).sprechtext(""), "hinweis", ausdruecklich = probe, solange = ::vorleserBelegt)
    }

    /** Läuft oder pausiert gerade ein Vorlesen? */
    fun vorleserBelegt(): Boolean = de.frank.jarvis.speech.Vorleser.aktuell()?.stand?.value?.zustand.let { it != null && it != de.frank.jarvis.speech.VorleseZustand.AUS }

    /** Frank hat auf die Meldung getippt: Ihre Ansage ist erledigt und hält die Vorbereitung des Reparaturauftrags nicht auf. Nur auf dem Hauptfaden. */
    fun verstummen() {
        Meldungen.vorlesenAbbrechen(Meldungsarten.FEHLER)
        de.frank.jarvis.speech.Vorleser.aktuell()?.let { if (it.stand.value.quelle?.startsWith("${Meldungsarten.FEHLER.id}:") == true) it.stopp() }
    }

    /** Probe aus Einstellungen → Benachrichtigungen: der Hinweis ohne Reparaturauftrag. */
    fun probe(ctx: Context) { zeige(ctx, PROBE_ID, null); vorlesen(ctx, probe = true) }
    private const val PROBE_ID = 1

    /** Knopf „Aktivitäten öffnen“ der Meldung: ihre Nummer, damit sie danach verschwindet. */
    const val EXTRA_AKTIVITAET = "de.frank.jarvis.fehler_aktivitaet"
    fun entfernen(ctx: Context, id: Int) = NotificationManagerCompat.from(ctx).cancel(MELDE_TAG, id)

    private fun erlaubt(ctx: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Grobe Fehlerart: ohne Zahlen und Anführungen, damit dieselbe Störung nicht bei jeder Wiederholung neu meldet. */
    private fun art(text: String): String =
        text.replace(Regex("„[^“]*“|\"[^\"]*\"|'[^']*'"), "…").replace(Regex("[0-9]+"), "#").take(60)

    /** Bekannte Ursache in Worten; sonst ein Hinweis aufs Logbuch. */
    fun ursache(fehler: String): String {
        val f = fehler.lowercase()
        if ("netzlage: internet zum störungszeitpunkt erreichbar" in f) return "Der Dienst war nicht erreichbar, obwohl das Internet zu diesem Zeitpunkt funktionierte (Störung beim Anbieter oder auf dem Weg dorthin)."
        fun code(vararg c: Int) = c.any { Regex("(fehler|code|http|status)\\s*:?\\s*$it\\b").containsMatchIn(f) || Regex("\\b$it\\b(?=\\s*\\))").containsMatchIn(f) }
        return when {
            "pausiert" in f || code(429) || "kontingent" in f || "quota" in f || "ratenlimit" in f || "rate limit" in f -> "Kontingent oder Ratenlimit des Anbieters erschöpft."
            ("schlüssel" in f || "api key" in f || "api_key" in f || "apikey" in f) && ("fehlt" in f || "kein" in f || "missing" in f) -> "API-Schlüssel fehlt."
            code(401, 403) || ("abgelehnt" in f && ("schlüssel" in f || "zugang" in f || "region" in f)) || "invalid api key" in f -> "Der Anbieter hat Schlüssel oder Zugang abgelehnt (Schlüssel, Rechte oder Region prüfen)."
            "zeitlimit" in f || "timeout" in f || "zeitüberschreitung" in f || "nicht rechtzeitig" in f || "nicht binnen" in f -> "Zeitüberschreitung: Der Dienst hat nicht rechtzeitig geantwortet."
            "unknownhost" in f || "unable to resolve" in f || "connectexception" in f || "kein netz" in f || "no route" in f -> "Keine oder gestörte Netzverbindung."
            Regex("(fehler|code|http|status)\\s*:?\\s*5[0-9][0-9]\\b").containsMatchIn(f) -> "Störung beim Anbieter (Serverfehler)."
            ("stimme" in f || "voice" in f) && ("unbekannt" in f || "nicht verfügbar" in f || "not found" in f || "invalid" in f) -> "Die gewählte Stimme ist nicht verfügbar oder falsch eingestellt."
            else -> "Nicht eindeutig; Einzelheiten stehen im Logbuch."
        }
    }

    /** Der Reparaturauftrag für den Tipp auf die Meldung: alles Bekannte, geschwärzt (auch hinterlegte Zugangswerte der Helfer). */
    private fun reparaturAuftrag(ctx: Context, funktion: String, fehler: String, rueckfall: String?, stimme: String?, stelle: String?, zeit: Long, gruendlich: Boolean): String {
        val version = runCatching { "${de.frank.jarvis.BuildConfig.VERSION_NAME} (versionCode ${de.frank.jarvis.BuildConfig.VERSION_CODE})" }.getOrDefault("unbekannt")
        val breite = ctx.resources.configuration.smallestScreenWidthDp
        val geraet = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), " +
            (if (breite >= 600) "Tablet bzw. aufgeklappt" else "Handy") + " ($breite dp)"
        val uhr = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm:ss 'Uhr'")
            .format(java.time.Instant.ofEpochMilli(zeit).atZone(java.time.ZoneId.systemDefault()))
        // Nur die letzten Fehler dieses Funktionsbereichs; der Absturz liest keine Dateien.
        val verlauf = if (gruendlich) runCatching { Logbuch.letzteFehler(funktion, 8) }.getOrDefault(emptyList()) else emptyList()
        val roh = FehlerAuftrag.text(FehlerAuftrag.Diagnose(funktion, fehler, ursache(fehler), rueckfall, stimme, uhr, version, geraet, stelle, verlauf, "F$zeit"))
        return if (!gruendlich) roh else runCatching { de.frank.jarvis.helfer.KontenRegister.schwaerzen(ctx, roh) }.getOrDefault(roh)
    }

    private fun zeige(ctx: Context, id: Int, kennung: String?) {
        val text = hinweis()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Benachrichtigungen nicht erlaubt")
            return
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(KANAL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(KANAL, "Jarvis-Fehler", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Meldet, dass in Jarvis ein Fehler aufgetreten ist; Einzelheiten stehen unter Aktivität."
                    setSound(null, null)
                },
            )
        }
        // Tipp: Jarvis öffnet den Startbildschirm mit genau diesem Reparaturauftrag in der Eingabeblase (gesendet wird nur mit dem Pfeil).
        // Eigener requestCode je Meldung, sonst öffnete jede Meldung den Auftrag der zuletzt gezeigten.
        val oeffnen = Intent(ctx, de.frank.jarvis.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            // Eigene Adresse je Meldung: Kein anderer PendingIntent auf MainActivity mit zufällig gleichem requestCode überschreibt sie.
            data = android.net.Uri.parse("jarvis-fehler://meldung/$id")
            if (kennung != null) putExtra(EXTRA_KENNUNG, kennung)
        }
        val tippen = PendingIntent.getActivity(ctx, id, oeffnen, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val aktivitaet = Intent(ctx, de.frank.jarvis.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = android.net.Uri.parse("jarvis-fehler://aktivitaet/$id")
            putExtra(EXTRA_AKTIVITAET, id)
        }
        val meldung = NotificationCompat.Builder(ctx, KANAL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(TITEL)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            // Der Hinweis nennt nichts Vertrauliches mehr und darf auf dem Sperrbildschirm ganz stehen.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, "Aktivitäten öffnen", PendingIntent.getActivity(ctx, id, aktivitaet, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setGroup(GRUPPE)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(tippen)
            .build()
        NotificationManagerCompat.from(ctx).notify(MELDE_TAG, id, meldung)
    }
}
