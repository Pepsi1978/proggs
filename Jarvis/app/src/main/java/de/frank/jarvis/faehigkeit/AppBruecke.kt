package de.frank.jarvis.faehigkeit

import android.content.Context
import android.net.Uri
import android.os.Bundle
import de.frank.jarvis.observability.Logbuch
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONObject

/**
 * Gemeinsamer Aufruf der Jarvis-Brücken in Franks Apps (`ContentResolver.call` mit Bundle "json" hin und zurück).
 *
 * - Unstabiler Client: Stürzt die Partner-App mitten im Aufruf ab, beendet Android nicht auch Jarvis.
 * - Ein zweiter Versuch fängt den Moment ab, in dem Android die Partner-App gerade beendet oder kalt startet.
 *   Schreibende Methoden nur, wenn die App sicher noch nichts getan hat („App nicht bereit.“ oder kein Client trotz installierter
 *   Brücke, etwa weil Samsung die App eingefroren hat) — sonst entstünde ein Doppel.
 * - „Nicht installiert“ nur, wenn das System die Brücke wirklich nicht kennt (`resolveContentProvider`).
 * - Mehrere Adressen: Ist eine Variante nicht installiert, kommt die nächste dran.
 * - Zeitlimit: Der Aufruf läuft auf einem eigenen Faden (lesend 6 s, schreibend 25 s, bei `warte_ms` entsprechend länger).
 *   Hängt die Partner-App, kommt der Aufrufer trotzdem frei; der hängende Binder-Aufruf läuft im Hintergrund aus.
 *   Lesende Aufrufe werden danach einmal wiederholt (nicht mit `warte_ms`); schreibende tragen [ZEITLIMIT], weil sie womöglich doch ankamen.
 * - Abbruch: Der Aufruf blockiert. Aus Coroutinen deshalb über [unterbrechbar], dann beendet ein Abbruch der Coroutine das
 *   Warten sofort (InterruptedException), statt bis zum Zeitlimit zu blockieren.
 */
object AppBruecke {
    private const val NICHT_BEREIT = "App nicht bereit."
    private const val LESEND_MS = 6_000L
    private const val SCHREIBEND_MS = 25_000L

    /** Eigene Fäden je Aufruf: Ein hängender Binder-Aufruf darf den nächsten nicht blockieren. */
    private val ausfuehrer = Executors.newCachedThreadPool { r -> Thread(r, "jarvis-bruecke").apply { isDaemon = true } }

    /** Unter dieser Adresse ist keine Brücke installiert. */
    private class KeineBruecke : Exception()

    fun rufe(context: Context, app: String, adressen: List<Uri>, methode: String, anfrage: JSONObject, lesend: Boolean): JSONObject {
        // Wartet die Partner-App selbst (warte_ms, etwa beim Biodaten-Abgleich), bekommt sie diese Zeit plus Reserve.
        val grenze = maxOf(if (lesend) LESEND_MS else SCHREIBEND_MS, anfrage.optLong("warte_ms", 0L) + 5_000L)
        val beginn = System.currentTimeMillis()
        val erste = rufeEinmal(context, app, adressen, methode, anfrage, grenze, lesend)
        // Nicht bei warte_ms: Die Partner-App hat womöglich schon lange gearbeitet oder etwas angestoßen (etwa eine bezahlte
        // Recherche bei epigenetik_lesen); ein zweiter Durchgang stieße es noch einmal an.
        // NICHT_GESTARTET auch schreibend: Ohne Client hat die Partner-App sicher noch nichts getan. Nicht bei warte_ms und nur,
        // wenn der erste Versuch schnell scheiterte: Ein gescheiterter Kaltstart kann ~20 s dauern, zweimal sprengte das die Relay-Grenze.
        val schnell = System.currentTimeMillis() - beginn < 2_000
        val nochmal = erste.optString("fehler") == NICHT_BEREIT ||
            (erste.optBoolean(NICHT_GESTARTET) && schnell && anfrage.optLong("warte_ms", 0L) <= 0L) ||
            (lesend && anfrage.optLong("warte_ms", 0L) <= 0L && erste.optBoolean(VORUEBERGEHEND))
        if (!nochmal) return erste.ohneMarken().also { gemessen(app, methode, beginn) }
        Thread.sleep(1_500)
        val zweite = rufeEinmal(context, app, adressen, methode, anfrage, grenze, lesend)
        // Auch der zweite Versuch ohne Client: Das ist kein kurzer Moment mehr, Frank soll es sehen.
        if (zweite.optBoolean(NICHT_GESTARTET)) Logbuch.fehler("Brücke $app.$methode", null, "installiert, startet aber auch beim zweiten Versuch nicht")
        return zweite.ohneMarken().also { gemessen(app, methode, beginn) }
    }

    fun rufe(context: Context, app: String, adresse: Uri, methode: String, anfrage: JSONObject, lesend: Boolean): JSONObject =
        rufe(context, app, listOf(adresse), methode, anfrage, lesend)

    /**
     * Ein Brücken-Aufruf ([rufe], gern samt Auf- und Nachbereitung) aus einer Coroutine: auf dem IO-Dispatcher und unterbrechbar.
     * Ein Abbruch der Coroutine beendet das Warten sofort (InterruptedException), statt bis zum Zeitlimit zu blockieren.
     */
    suspend fun <T> unterbrechbar(aufruf: () -> T): T = runInterruptible(Dispatchers.IO, aufruf)

    /** Langsame Aufrufe ins Logbuch, damit sich hängende Partner-Apps später finden lassen. */
    private fun gemessen(app: String, methode: String, beginn: Long) {
        val ms = System.currentTimeMillis() - beginn
        if (ms >= 2_000) Logbuch.dauer("Brücke $app.$methode", ms)
    }

    /**
     * Sagt, warum eine Brücke den Zugriff verweigert, statt pauschal den Schlüssel zu verdächtigen. Häufigste Ursache war
     * nicht der Schlüssel: Die geteilte Erlaubnis `de.frank.jarvis.permission.BRUECKE` gehört im System der App, die sie
     * zuerst deklariert hat, und verschwindet mit deren Deinstallation (11.11.2026: Entropy Reducer). Neuere Brücken
     * prüfen die Signatur deshalb selbst im Code; ältere Fassungen hängen noch an der Erlaubnis.
     */
    private fun verweigert(context: Context, app: String, adresse: Uri, grund: String): String {
        val pm = context.packageManager
        val paket = runCatching { pm.resolveContentProvider(adresse.authority.orEmpty(), 0)?.packageName }.getOrNull()
        val fremd = grund == BrueckenSchutz.FREMDER_SCHLUESSEL ||
            (paket != null && pm.checkSignatures(context.packageName, paket) != android.content.pm.PackageManager.SIGNATURE_MATCH)
        if (fremd)
            return "$app verweigert den Zugriff: $app ist mit einem anderen Schlüssel signiert als Jarvis. $app mit dem gemeinsamen Schlüssel neu installieren (nicht deinstallieren)."
        // Nur das System meldet „Permission Denial“: Dann hängt eine ältere Fassung von $app noch an der geteilten Erlaubnis.
        val erlaubnisWeg = runCatching { pm.getPermissionInfo("de.frank.jarvis.permission.BRUECKE", 0) }.isFailure
        if (grund.startsWith("Permission Denial") && erlaubnisWeg)
            return "$app verweigert den Zugriff: Die Brücken-Erlaubnis fehlt im System, weil die App deinstalliert wurde, der sie gehörte. Jarvis einmal neu installieren, dann geht es wieder; ein Update von $app beseitigt die Abhängigkeit dauerhaft."
        return "$app verweigert den Zugriff: ${grund.ifBlank { "ohne Begründung" }.take(200)}"
    }

    /**
     * Samsung schaltet selten geöffnete Apps selbst ab („auto_disabler“, Zustand DISABLED_UNTIL_USED; 14.12.2026: Geniale Ideen).
     * Dann findet Android die Brücke nicht mehr, obwohl die App installiert ist. Brückenaufrufe zählen nicht als Nutzung;
     * nur das Öffnen der App schaltet sie wieder ein. Merkt sich je App-Namen das Paket, damit die Einrichtung es öffnen kann.
     */
    private val abgeschaltet = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Paket der abgeschalteten App, deren Meldung [fehler] ist (oder null). */
    fun abgeschaltetesPaket(fehler: String?): String? =
        if (fehler == null || ABGESCHALTET !in fehler) null else abgeschaltet.entries.firstOrNull { fehler.startsWith(it.key + " ") }?.value

    /** Öffnet die abgeschaltete App [paket]; Android schaltet sie damit wieder ein. true = Start ging raus. */
    fun wecken(context: Context, paket: String): Boolean {
        val flags = android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS or android.content.pm.PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS
        val suche = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER).setPackage(paket)
        val info = runCatching { context.packageManager.queryIntentActivities(suche, flags).firstOrNull()?.activityInfo }.getOrNull() ?: return false
        return runCatching {
            context.startActivity(android.content.Intent(suche).setComponent(android.content.ComponentName(info.packageName, info.name))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Logbuch.fehler("App wecken $paket", it) }.isSuccess
    }

    /** Ist [paket] (wieder) eingeschaltet? */
    fun eingeschaltet(context: Context, paket: String): Boolean =
        runCatching { context.packageManager.getApplicationEnabledSetting(paket) }.getOrNull().let {
            it == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT || it == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }

    /** Die Brücke ist installiert, die App aber abgeschaltet: genaue Meldung mit dem Schritt, den nur Frank tun kann. */
    private fun abgeschaltetMeldung(context: Context, app: String, adresse: Uri): String? {
        val pm = context.packageManager
        val flags = android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS or android.content.pm.PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS
        val paket = runCatching { pm.resolveContentProvider(adresse.authority.orEmpty(), flags)?.packageName }.getOrNull() ?: return null
        val zustand = runCatching { pm.getApplicationEnabledSetting(paket) }.getOrNull()
        return when (zustand) {
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> {
                abgeschaltet[app] = paket
                "$app $ABGESCHALTET (Samsung schaltet selten geöffnete Apps ab). $app einmal öffnen, dann ist die Verbindung wieder da. " +
                    "Damit es nicht wieder passiert: in den Akku-Einstellungen $app zu den Apps nehmen, die nie in den Standby gehen."
            }
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED ->
                "$app ist in den Android-Einstellungen deaktiviert. Unter Einstellungen, Apps, $app auf „Aktivieren“ tippen."
            else -> null
        }
    }

    /** Ist unter dieser Adresse eine Brücke installiert? (Paket sichtbar über `<queries>` im Manifest.) */
    private fun installiert(context: Context, adresse: Uri): Boolean =
        runCatching { context.packageManager.resolveContentProvider(adresse.authority.orEmpty(), 0) != null }.getOrDefault(false)

    private fun rufeEinmal(context: Context, app: String, adressen: List<Uri>, methode: String, anfrage: JSONObject, grenze: Long, lesend: Boolean): JSONObject {
        var letzter = fehler("$app ist nicht installiert oder zu alt (die Jarvis-Brücke fehlt).")
        // Vorrang der Meldungen: „nicht gestartet“ und „kennt den Aufruf nicht“ schlagen das pauschale „nicht installiert“.
        var genauer: JSONObject? = null
        for (adresse in adressen) {
            try {
                // Auch das Holen des Clients gehört in den Faden: Beim Kaltstart der Partner-App blockiert schon das.
                val auftrag = ausfuehrer.submit(Callable<Bundle?> {
                    val client = context.contentResolver.acquireUnstableContentProviderClient(adresse) ?: throw KeineBruecke()
                    try {
                        client.call(methode, null, Bundle().apply { putString("json", anfrage.toString()) })
                    } finally {
                        client.close()
                    }
                })
                val antwort = try {
                    auftrag.get(grenze, TimeUnit.MILLISECONDS)
                } catch (_: TimeoutException) {
                    Logbuch.fehler("Brücke Zeitlimit", null, "$app.$methode nach $grenze ms")
                    // Lesend: einmal wiederholen (meist ein Kaltstart, der zweite Aufruf trifft den warmen Prozess).
                    // Nicht bei warte_ms: Die Partner-App hat schon lange gearbeitet (ein zweiter Durchgang überschritte die Relay-Grenze
                    // von 75 s und stieße womöglich eine zweite, bezahlte Recherche an).
                    if (lesend && anfrage.optLong("warte_ms", 0L) > 0L) return fehler("$app antwortet nicht (Zeitlimit).")
                    if (lesend) return fehler("$app antwortet nicht (Zeitlimit).").put(VORUEBERGEHEND, true)
                    // Schreibend kein zweiter Versuch: Der Binder-Aufruf läuft weiter und kommt womöglich doch an.
                    // [ZEITLIMIT] bleibt in der Antwort, damit der Doppel-Schutz der Aufrufer greift.
                    return fehler("$app antwortet nicht rechtzeitig (Zeitlimit). Der Auftrag wurde womöglich trotzdem ausgeführt; erst nachlesen, nicht neu anlegen.").put(ZEITLIMIT, true)
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                }
                return antwort?.getString("json")?.let(::JSONObject) ?: fehler("$app hat nicht geantwortet.").put(VORUEBERGEHEND, true)
            } catch (_: KeineBruecke) {
                // null: Entweder ist hier keine Brücke installiert, oder Android hat den Prozess der Partner-App gerade nicht
                // gestartet (Samsung friert Apps im Hintergrund ein, Prozess stirbt gerade, Paket wird ersetzt). Früher hieß
                // beides „nicht installiert“ ohne zweiten Versuch (05.12.2026: Ziele lesen, 3 ms, Ziele war installiert).
                if (installiert(context, adresse)) {
                    Logbuch.fehler("Brücke $app.$methode", null, "installiert, aber kein Client (${adresse.authority})", melden = false)
                    if (genauer?.optBoolean(NICHT_GESTARTET) != true) genauer = fehler("$app ist installiert, aber Android startet die App gerade nicht. Hält das an: $app einmal öffnen und in den Akku-Einstellungen aus „Apps im Tiefschlaf“ nehmen.")
                        .put(VORUEBERGEHEND, true).put(NICHT_GESTARTET, true)
                } else if (genauer == null) {
                    abgeschaltetMeldung(context, app, adresse)?.let { genauer = fehler(it) }
                }
            } catch (e: SecurityException) {
                // Die Brücke hatte noch keinen Kontext: wie „App nicht bereit.“ behandeln, dann greift der zweite Versuch.
                if (e.message == NICHT_BEREIT) return fehler(NICHT_BEREIT)
                Logbuch.fehler("Brücke $app.$methode verweigert", e)
                return fehler(verweigert(context, app, adresse, e.message.orEmpty()))
            } catch (e: IllegalArgumentException) {
                // Diese Variante kennt die Brücke nicht: nächste Adresse versuchen. Nie wiederholen, der Aufruf lief womöglich an.
                // „Nicht gestartet“ behält Vorrang (dort folgt der zweite Versuch). Keine Benachrichtigung je Aufruf.
                if (installiert(context, adresse) && genauer?.optBoolean(NICHT_GESTARTET) != true) {
                    Logbuch.fehler("Brücke $app.$methode abgelehnt", e, melden = false)
                    val grund = e.message.orEmpty()
                    genauer = fehler(if (grund.isBlank() || Regex("unknown|unbekannt|method", RegexOption.IGNORE_CASE).containsMatchIn(grund))
                        "$app ist installiert, kennt „$methode“ aber nicht. $app aktualisieren."
                    else "$app lehnt „$methode“ ab: ${grund.take(200)}")
                }
            } catch (_: InterruptedException) {
                // Der Aufrufer wurde abgebrochen: nicht weiter warten.
                Thread.currentThread().interrupt()
                return fehler("$app: Aufruf abgebrochen.")
            } catch (e: Exception) {
                // Meist DeadObjectException: Die Partner-App wurde mitten im Aufruf beendet.
                Logbuch.fehler("Brücke $app.$methode", e)
                letzter = fehler("$app ist nicht erreichbar: ${e.message ?: e.javaClass.simpleName}").put(VORUEBERGEHEND, true)
            }
        }
        // Ein echter Verbindungsfehler (letzter mit VORUEBERGEHEND) wiegt schwerer als ein fehlender Client unter einer anderen Adresse.
        return if (letzter.optBoolean(VORUEBERGEHEND)) letzter else genauer ?: letzter
    }

    private fun JSONObject.ohneMarken() = apply { remove(VORUEBERGEHEND); remove(NICHT_GESTARTET) }

    private const val VORUEBERGEHEND = "_voruebergehend"

    /** Kern der Meldung für eine von Samsung abgeschaltete App (daran erkennt die Einrichtung den Knopf „Öffnen“). */
    private const val ABGESCHALTET = "ist auf dem Handy abgeschaltet"

    /** Kein Client trotz installierter Brücke: Es lief sicher nichts, ein zweiter Versuch ist auch schreibend unbedenklich. */
    private const val NICHT_GESTARTET = "_nicht_gestartet"

    /** Schreibender Aufruf lief ins Zeitlimit: Er kam womöglich trotzdem an (bleibt in der Antwort stehen). */
    const val ZEITLIMIT = "_zeitlimit"

    private fun fehler(text: String) = JSONObject().put("fehler", text)
}
