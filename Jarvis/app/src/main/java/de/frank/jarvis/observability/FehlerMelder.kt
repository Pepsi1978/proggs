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
import java.util.concurrent.Executors

/**
 * Zeigt Frank jeden Fehler von Jarvis als sichtbare, stille Benachrichtigung (Kanal „Jarvis-Fehler“), dauerhaft auf Handy und
 * Tablet: welche Funktion, welcher Fehler, bekannte Ursache, ob eine Rückfallebene gegriffen hat. Gespeist aus [Logbuch.fehler]
 * und gezielt aus der Sprachausgabe (auch wenn der Rückfall gelang). Bewusst ohne Ton und ohne Vorlesen: Eine Fehlermeldung
 * erzeugt so nie selbst eine Sprachausgabe, und Ruhezeiten und Lautstärken bleiben unberührt.
 * Schutz vor Schleifen und Flut: läuft auf eigenem Faden, eigene Fehler gehen nur ins Android-Log (nie zurück ins Logbuch);
 * je Funktion, Fehlerart und Ausgang höchstens eine Meldung in [SPERRE_MS]; je Stunde höchstens [HOECHSTENS_JE_STUNDE],
 * mit eigenem Kontingent für Vorrang-Meldungen (Sprachausgabe), damit häufige andere Fehler sie nicht verdrängen.
 */
object FehlerMelder {
    private const val TAG = "JarvisFehlerMelder"
    private const val KANAL = "jarvis_fehler"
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
    private fun faellig(schluessel: String, vorrang: Boolean): Boolean {
        val jetzt = SystemClock.elapsedRealtime()
        zuletzt.entries.removeAll { it.value <= jetzt - SPERRE_MS }
        if (zuletzt.containsKey(schluessel)) return false
        val liste = stunde.getOrPut(vorrang) { ArrayDeque() }
        while (liste.isNotEmpty() && liste.first() <= jetzt - STUNDE_MS) liste.removeFirst()
        if (liste.size >= HOECHSTENS_JE_STUNDE) return false
        liste.addLast(jetzt)
        zuletzt[schluessel] = jetzt
        return true
    }

    /** [gruendlich] = false beim Absturz: kein Logbuch-Lesen und kein Entschlüsseln der Helfer-Zugänge auf dem abstürzenden Faden. */
    private fun zeigeWennFaellig(
        ctx: Context, funktion: String, fehler: String, rueckfall: String?, stimme: String?, vorrang: Boolean,
        stelle: String? = null, zeit: Long = System.currentTimeMillis(), gruendlich: Boolean = true,
    ) {
        try {
            val schluessel = funktion.take(60) + "|" + art(fehler) + "|" + art(rueckfall.orEmpty())
            if (!faellig(schluessel, vorrang)) return
            val text = buildString {
                if (stimme != null) append("Stimme: ").append(stimme).append('\n')
                append("Fehler: ").append(fehler.replace('\n', ' ').take(300)).append('\n')
                append("Ursache: ").append(ursache(fehler)).append('\n')
                append("Rückfallebene: ").append(rueckfall ?: "nicht beteiligt oder unbekannt").append('\n')
                append("Einzelheiten: Einstellungen → Logbuch.")
            }
            // Ohne Erlaubnis erscheint keine Meldung: dann auch keinen Auftrag bauen.
            val kennung = if (!erlaubt(ctx)) null else runCatching {
                val auftrag = reparaturAuftrag(ctx, funktion, fehler, rueckfall, stimme, stelle, zeit, gruendlich)
                java.util.UUID.randomUUID().toString().also { FehlerAuftrag.ablegen(ctx, it, auftrag) }
            }.onFailure { Log.w(TAG, "Reparaturauftrag nicht möglich", it) }.getOrNull()
            // Scheitert der Auftrag, bleibt die Meldung wie bisher (Tipp öffnet nur Jarvis).
            zeige(ctx, schluessel.hashCode(), "Jarvis-Fehler: $funktion", text, kennung)
            Logbuch.system("Fehlermeldung angezeigt", "$funktion | ${fehler.take(120)} | ${rueckfall ?: "-"}")
        } catch (t: Throwable) {
            Log.w(TAG, "Fehlermeldung nicht möglich", t)
        }
    }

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
        val roh = FehlerAuftrag.text(FehlerAuftrag.Diagnose(funktion, fehler, ursache(fehler), rueckfall, stimme, uhr, version, geraet, stelle, verlauf))
        return if (!gruendlich) roh else runCatching { de.frank.jarvis.helfer.KontenRegister.schwaerzen(ctx, roh) }.getOrDefault(roh)
    }

    private fun zeige(ctx: Context, id: Int, titel: String, text: String, kennung: String? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Benachrichtigungen nicht erlaubt: $titel")
            return
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(KANAL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(KANAL, "Jarvis-Fehler", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Zeigt jeden Fehler von Jarvis mit Ursache und ob eine Rückfallebene gegriffen hat."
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
        // Auf dem Sperrbildschirm nur der Titel: Fehlertexte können Inhalte aus Werkzeugen oder Antworten der Anbieter enthalten.
        val oeffentlich = NotificationCompat.Builder(ctx, KANAL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(titel.take(80))
            .build()
        val meldung = NotificationCompat.Builder(ctx, KANAL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(titel.take(80))
            .setContentText(text.substringAfter("Fehler: ").substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(oeffentlich)
            .setGroup(GRUPPE)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(tippen)
            .build()
        NotificationManagerCompat.from(ctx).notify(MELDE_TAG, id, meldung)
    }
}
