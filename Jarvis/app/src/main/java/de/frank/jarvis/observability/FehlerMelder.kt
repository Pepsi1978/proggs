package de.frank.jarvis.observability

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

/**
 * Zeigt Frank jeden Fehler von Jarvis als sichtbare, stille Benachrichtigung (Kanal „Jarvis-Fehler“), dauerhaft auf Handy und
 * Tablet: welche Funktion, welcher Fehler, bekannte Ursache, ob eine Rückfallebene gegriffen hat. Gespeist aus [Logbuch.fehler]
 * und gezielt aus der Sprachausgabe (auch wenn der Rückfall gelang). Bewusst ohne Ton und ohne Vorlesen: Eine Fehlermeldung
 * erzeugt so nie selbst eine Sprachausgabe, und Ruhezeiten und Lautstärken bleiben unberührt.
 * Schutz vor Schleifen: Eigene Fehler gehen nur ins Android-Log, nie zurück ins Logbuch; je Fehlerart höchstens eine Meldung
 * in [SPERRE_MS], insgesamt höchstens [HOECHSTENS_JE_STUNDE] je Stunde.
 */
object FehlerMelder {
    private const val TAG = "JarvisFehlerMelder"
    private const val KANAL = "jarvis_fehler"
    private const val ID_BASIS = 7_400
    private const val SPERRE_MS = 30 * 60_000L
    private const val HOECHSTENS_JE_STUNDE = 12

    @Volatile private var app: Context? = null
    private val zuletzt = ConcurrentHashMap<String, Long>()
    private val stunde = ArrayDeque<Long>()
    private val aktiv = ThreadLocal<Boolean>()

    fun starte(context: Context) { if (app == null) app = context.applicationContext }

    /**
     * [funktion]: betroffene Funktion für Menschen („Sprachausgabe“). [fehler]: was passiert ist. [rueckfall]: null = keine
     * Rückfallebene beteiligt, sonst ein Satz, ob und womit sie gegriffen hat.
     */
    fun melde(funktion: String, fehler: String, rueckfall: String? = null) {
        if (aktiv.get() == true) return
        aktiv.set(true)
        try {
            val ctx = app ?: return
            val schluessel = funktion.take(60) + "|" + art(fehler) + "|" + (rueckfall != null)
            val jetzt = System.currentTimeMillis()
            synchronized(stunde) {
                if ((zuletzt[schluessel] ?: 0L) > jetzt - SPERRE_MS) return
                while (stunde.isNotEmpty() && stunde.first() < jetzt - 3_600_000L) stunde.removeFirst()
                if (stunde.size >= HOECHSTENS_JE_STUNDE) return
                stunde.addLast(jetzt)
                zuletzt[schluessel] = jetzt
            }
            val text = buildString {
                append("Fehler: ").append(fehler.replace('\n', ' ').take(300)).append('\n')
                append("Ursache: ").append(ursache(fehler)).append('\n')
                append("Rückfallebene: ").append(rueckfall ?: "keine für diese Funktion")
            }
            zeige(ctx, schluessel.hashCode(), "Jarvis-Fehler: $funktion", text)
            Logbuch.system("Fehlermeldung angezeigt", "$funktion | ${fehler.take(120)} | ${rueckfall ?: "-"}")
        } catch (t: Throwable) {
            Log.w(TAG, "Fehlermeldung nicht möglich", t)
        } finally {
            aktiv.remove()
        }
    }

    /** Grobe Fehlerart, damit dieselbe Störung nicht bei jeder Wiederholung neu meldet, verschiedene aber schon. */
    private fun art(fehler: String): String = fehler.replace(Regex("[0-9]+"), "#").take(80)

    /** Bekannte Ursache in Worten; sonst ein Hinweis aufs Logbuch. */
    fun ursache(fehler: String): String {
        val f = fehler.lowercase()
        return when {
            "schlüssel" in f || "api key" in f || "api_key" in f || "apikey" in f -> "API-Schlüssel fehlt oder ist ungültig."
            "401" in f || "403" in f || "abgelehnt" in f -> "Der Anbieter hat den Zugang abgelehnt (Schlüssel, Rechte oder Region prüfen)."
            "429" in f || "kontingent" in f || "quota" in f || "ratenlimit" in f -> "Kontingent oder Ratenlimit des Anbieters erschöpft."
            "timeout" in f || "zeitlimit" in f || "zeitüberschreitung" in f || "nicht rechtzeitig" in f -> "Zeitüberschreitung: Der Dienst hat nicht rechtzeitig geantwortet."
            "unknownhost" in f || "unable to resolve" in f || "connect" in f || "netz" in f -> "Keine oder gestörte Netzverbindung."
            Regex("\\b5[0-9][0-9]\\b").containsMatchIn(f) -> "Störung beim Anbieter (Serverfehler)."
            "stimme" in f || "voice" in f -> "Die gewählte Stimme ist nicht verfügbar oder falsch eingestellt."
            else -> "Nicht eindeutig; Einzelheiten stehen im Logbuch."
        }
    }

    private fun zeige(ctx: Context, id: Int, titel: String, text: String) {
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
        val oeffnen = Intent(ctx, de.frank.jarvis.MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP }
        val meldung = NotificationCompat.Builder(ctx, KANAL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(titel.take(80))
            .setContentText(text.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, ID_BASIS, oeffnen, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
        NotificationManagerCompat.from(ctx).notify(ID_BASIS + (id and 0x3FF), meldung)
    }
}
