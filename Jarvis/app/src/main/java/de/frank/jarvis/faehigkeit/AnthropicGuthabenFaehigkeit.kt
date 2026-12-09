package de.frank.jarvis.faehigkeit

import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebSettings
import de.frank.jarvis.data.settings.SecureSettings
import de.frank.jarvis.observability.Logbuch
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Franks Anthropic-Guthaben, genau wie es die Claude Console oben rechts zeigt („Organisationscredits“): Rest, monatlich
 * gewährter Betrag (z. B. 100 $ aus dem Max-Abo) und Verfallsdatum. Die Console liest es aus
 * `/api/organizations/<org>/prepaid/credits`; das geht nur mit Franks Console-Anmeldung (Cookie), nicht mit einem
 * API-Schlüssel. Frank meldet sich dafür einmal in Jarvis an ([LOGIN_URL], eingebetteter Browser). Das Sitzungs-Cookie läuft
 * nach sieben Tagen ab, deshalb liegt die Sitzung zusätzlich verschlüsselt in [SecureSettings] und endet nur durch Franks
 * Abmelden. Inoffizielle Schnittstelle: ändert Anthropic sie, kommt ein Hinweis statt einer Zahl.
 * Umgerechnet wird mit dem Tageskurs der EZB (Frankfurter, ohne Schlüssel).
 */
class AnthropicGuthabenFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "anthropic_guthaben"
    override val name = "Anthropic-Guthaben"
    override val beschreibung = "Restguthaben der Anthropic-API (Organisationscredits der Claude Console)."
    override val hinweise =
        "Fragt Frank nach seinem Anthropic- oder Claude-Guthaben, seinem API-Verbrauch oder was von seinen Credits übrig ist, nutze anthropic_guthaben."
    override fun stoerung(): String? = null

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "anthropic_guthaben",
            titel = "Anthropic-Guthaben lesen",
            beschreibung = "Jarvis: Franks Restguthaben der Anthropic-API (Claude Console, Organisationscredits): übrig, gewährt, verbraucht und Verfallsdatum, mit Stand der Abfrage. " +
                "Für „Wie viel Anthropic-Guthaben habe ich noch?“, „Wie viel von meinen Claude-Credits ist verbraucht?“. Holt höchstens alle 15 Minuten frisch.",
            schema = schema("frisch" to schalter("true = jetzt neu bei Anthropic abfragen statt des Stands der letzten 15 Minuten.")),
            nurLesen = true,
        ) { a ->
            val s = stand(context, erzwingen = a.optBoolean("frisch"))
            Ergebnis(s.satz(), fehler = s.restUsd == null)
        },
    )

    /** Ergebnis einer Abfrage. Ohne [restUsd] steht in [hinweis], warum es keine Zahl gibt. */
    class Stand(
        val restUsd: Double?,
        /** Summe der gewährten Credits (z. B. 100 $ im Monat); null = Anthropic nennt keine. */
        val gewaehrtUsd: Double?,
        /** Frühestes Verfallsdatum der Credits, ISO; leer = keins bekannt. */
        val verfaellt: String,
        /** Euro je Dollar; null = Kurs nie abrufbar, dann nur in Dollar. */
        val kurs: Double?,
        val kursDatum: String,
        val geholt: Long,
        val hinweis: String? = null,
        /** Wann das jüngste Abo-Guthaben gewährt wurde, ISO; leer = unbekannt. */
        val gewaehrtAm: String = "",
        /** Selbst gekauftes Guthaben (echtes Geld) in Dollar; null = unbekannt. */
        val eigenesUsd: Double? = null,
        /** Betrag der jüngsten monatlichen Abo-Gewährung (z. B. 100 $); null = unbekannt. */
        val abobetragUsd: Double? = null,
        /** Von der jüngsten, noch gültigen Abo-Gewährung verbraucht; null = keine solche Gewährung bekannt (z. B. abgelaufen). */
        val freiVerbrauchtUsd: Double? = null,
    ) {
        /** Voraussichtlich nächstes Abo-Guthaben: einen Monat nach der letzten Gewährung. */
        val naechstes: java.time.LocalDate? get() = runCatching {
            val start = OffsetDateTime.parse(gewaehrtAm).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate()
            // Immer vom Gewährungstag aus zählen, sonst bleibt ein gekürztes Monatsende (31.01. → 28.02. → 28.03.) hängen.
            var monate = 1L
            while (start.plusMonths(monate).isBefore(java.time.LocalDate.now())) monate++
            start.plusMonths(monate)
        }.getOrNull()

        /** Frühestes Verfallsdatum als Datum; null = keins bekannt. */
        val verfallDatum: java.time.LocalDate? get() = runCatching { OffsetDateTime.parse(verfaellt).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate() }
            .recoverCatching { Instant.parse(verfaellt).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()

        val verbrauchtUsd: Double? get() = gewaehrtUsd?.let { g -> restUsd?.let { (g - it).coerceAtLeast(0.0) } }

        private fun eur(usd: Double): String = kurs?.let { " (≈ ${betrag(usd * it)} €)" } ?: ""

        private fun verfallText(): String = runCatching {
            DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN).format(OffsetDateTime.parse(verfaellt).atZoneSameInstant(ZoneId.systemDefault()))
        }.getOrDefault("")

        /** Die Zeile für die Einstellungen, z. B. „Übrig: 74,00 $ (≈ 63,50 €) von 100,00 $“. */
        fun zeile(): String {
            val rest = restUsd ?: return hinweis ?: "Noch nicht abgefragt."
            return "Übrig: ${betrag(rest)} $${eur(rest)}" + (gewaehrtUsd?.let { " von ${betrag(it)} $" } ?: "")
        }

        /** Zweite Zeile: verbraucht, Verfall, Stand. */
        fun details(): String = listOfNotNull(
            verbrauchtUsd?.let { "Verbraucht ${betrag(it)} $" },
            verfallText().takeIf { it.isNotEmpty() }?.let { "verfällt am $it" },
            standText().takeIf { it.isNotEmpty() },
        ).joinToString(" · ")

        fun standText(): String = if (geholt <= 0) "" else "Stand " + DateTimeFormatter.ofPattern("dd.MM., HH:mm 'Uhr'", Locale.GERMAN)
            .format(Instant.ofEpochMilli(geholt).atZone(ZoneId.systemDefault()))

        /** Für Jarvis im Gespräch: Zahl, Stand und, falls nötig, der Hinweis. */
        fun satz(): String = buildString {
            append(zeile()).append('.')
            if (restUsd != null) {
                append(" ").append(details()).append('.')
                freiVerbrauchtUsd?.let { append(" Vom API-Freikontingent verbraucht: ").append(betrag(it)).append(" $ von 100 $.") }
                kurs?.let { append(" Kurs 1 $ = ").append(String.format(Locale.GERMAN, "%.4f", it)).append(" € (EZB ").append(kursDatum).append(").") }
                hinweis?.let { append(" ").append(it) }
            }
        }
    }

    companion object {
        private const val TAG = "JarvisAnthropicGuthaben"
        private const val FRISCH_MS = 15 * 60_000L
        private const val CONSOLE = "https://platform.claude.com"
        private val BOT_ABWEHR_COOKIES = setOf("cf_clearance", "__cf_bm", "_cfuvid")
        /** Anmeldeseite der Claude Console für den eingebetteten Browser. */
        const val LOGIN_URL = "$CONSOLE/login"
        private val CLIENT = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()
        private val sperre = Mutex()
        private val hintergrund = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
        private val _verbunden = kotlinx.coroutines.flow.MutableStateFlow<Boolean?>(null)
        /** Sitzung vorhanden und nicht abgelehnt; null = noch nicht geprüft. Steuert die Warnung, auch bei Abfragen aus dem Dienst. */
        val verbunden: kotlinx.coroutines.flow.StateFlow<Boolean?> = _verbunden
        private val _frisch = kotlinx.coroutines.flow.MutableStateFlow<Stand?>(null)
        /** Jeder frisch geholte Stand, auch aus dem Dienst (Tagesauswertung): Die Anzeige unten übernimmt ihn sofort. */
        val frisch: kotlinx.coroutines.flow.StateFlow<Stand?> = _frisch

        /**
         * Nach einer Hintergrund-Aufgabe mit einem Anthropic-Modell (Tagesauswertung): Guthaben sofort und nach einer Minute
         * noch einmal holen (die Console bucht verzögert), ohne die Aufgabe aufzuhalten.
         */
        fun nachAufgabeHolen(context: Context) {
            val app = context.applicationContext
            hintergrund.launch {
                // Ohne nutzbares Internet nicht fragen: der letzte Stand bleibt, der nächste Anlass holt nach.
                if (!de.frank.jarvis.observability.Netzlage.nutzbar(app)) return@launch
                stand(app, erzwingen = true)
                kotlinx.coroutines.delay(60_000L)
                if (de.frank.jarvis.observability.Netzlage.nutzbar(app)) stand(app, erzwingen = true)
            }
        }

        /** Hält die Sitzung ohne Aufgabe mit einem Claude-Modell am Leben: Jede Antwort der Console kann sie verlängern. */
        fun frischHalten(context: Context) {
            val app = context.applicationContext
            hintergrund.launch { if (de.frank.jarvis.observability.Netzlage.nutzbar(app)) stand(app) }
        }

        private fun datei(context: Context) = File(context.filesDir, "anthropic_guthaben.json")

        fun betrag(w: Double): String = String.format(Locale.GERMAN, "%,.2f", w)

        private fun cookies(): String = runCatching { CookieManager.getInstance().getCookie(CONSOLE) }.getOrNull().orEmpty()

        private fun browserSitzung(): String? = cookies().split(';').map { it.trim() }
            .firstOrNull { it.startsWith("sessionKey=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }

        /** true, sobald der Anmelde-Browser eine Sitzung hat. */
        fun browserAngemeldet(): Boolean = browserSitzung() != null

        /** Die gültige Sitzung: Das Cookie geht vor und wird gesichert, ohne Cookie zählt die gesicherte. */
        /** Zählt jede Anmeldung: Eine Antwort, die über eine davon läuft, darf weder Cookies setzen noch eine Ablehnung melden. */
        @Volatile private var anmeldungNr = 0
        /** Der Anmelde-Browser ist offen: Ein Cookie darin kommt nur von der neuen Anmeldung. */
        @Volatile private var anmeldungLaeuft = false

        private fun sitzung(context: Context): String? {
            val s = SecureSettings.get(context)
            val browser = browserSitzung()
            if (browser != null && browser != s.anthropicConsoleSitzung) s.anthropicConsoleSitzung = browser
            return browser ?: s.anthropicConsoleSitzung.takeIf { it.isNotEmpty() }
        }

        /** true, wenn Frank in Jarvis bei der Claude Console angemeldet ist. Nur sein Abmelden beendet das. */
        fun angemeldet(context: Context): Boolean = sitzung(context) != null

        /** Ohne Netz: Beim Start zeigt das die Warnung, die letzte Ablehnung zählt weiter. */
        fun verbundenLesen(context: Context): Boolean {
            val ja = angemeldet(context) && !SecureSettings.get(context).anthropicConsoleAbgelehnt
            _verbunden.value = ja
            return angemeldet(context)
        }

        /** Vor einer Anmeldung: alte Cookies und Seitendaten weg, damit nichts Altes sie stört. Sitzung im Tresor und Bot-Abwehr-Cookies bleiben für den Fall eines Abbruchs. */
        fun anmeldungVorbereiten() {
            anmeldungLaeuft = true
            anmeldungNr++
            browserLeeren { it !in BOT_ABWEHR_COOKIES }
            android.webkit.WebStorage.getInstance().deleteOrigin(CONSOLE)
        }

        /** Nach dem Anmelde-Browser: true, wenn eine neue Sitzung da ist; sie ersetzt die gesicherte. */
        fun anmeldungUebernehmen(context: Context): Boolean {
            anmeldungLaeuft = false
            anmeldungNr++
            if (!browserAngemeldet()) return false
            sitzung(context)
            // Das neue Konto kann eine andere Organisation haben.
            runCatching { datei(context).writeText(JSONObject(datei(context).readText()).apply { remove("org") }.toString()) }
            ablehnungSetzen(context, false)
            Logbuch.netz("Bei der Claude Console angemeldet", "")
            return true
        }

        private fun ablehnungSetzen(context: Context, abgelehnt: Boolean) {
            SecureSettings.get(context).anthropicConsoleAbgelehnt = abgelehnt
            _verbunden.value = !abgelehnt
        }

        /** Meldet Jarvis bei der Console ab: alle Cookies weg, gespeicherter Stand weg. Wartet eine laufende Abfrage ab. */
        suspend fun abmelden(context: Context) = withContext(Dispatchers.IO) { sperre.withLock { abmeldenOhneSperre(context.applicationContext) } }

        private fun abmeldenOhneSperre(context: Context) {
            browserLeeren()
            val s = SecureSettings.get(context)
            s.anthropicConsoleSitzung = ""
            s.anthropicConsoleAbgelehnt = false
            _verbunden.value = false
            datei(context).delete()
        }

        private fun browserLeeren(loeschen: (String) -> Boolean = { true }) {
            // Nur die Cookies der Console löschen: Die Google-Anmeldung für das Google-Guthaben bleibt bestehen.
            val cm = CookieManager.getInstance()
            // Mit Secure, sonst lehnt Chromium das Überschreiben der __Secure-/__Host-Cookies ab.
            cookies().split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() && loeschen(it) }.forEach { name ->
                listOf("", "; Domain=.claude.com", "; Domain=claude.com", "; Domain=platform.claude.com").forEach { d ->
                    cm.setCookie(CONSOLE, "$name=; Max-Age=0; Path=/; Secure$d")
                    cm.setCookie(CONSOLE, "$name=; Max-Age=0; Path=/$d")
                }
            }
            CookieManager.getInstance().flush()
        }

        /** Die Console lehnt die Sitzung ab. Sie bleibt gespeichert und wird weiter versucht, die Warnung bietet das Neuanmelden an. */
        private class SitzungAbgelehnt(meldung: String) : IllegalStateException(meldung)

        /** ISO-Zeitpunkt mit „Z“ oder Versatz (auch mit Mikrosekunden) als Instant; null, wenn unlesbar. */
        private fun zeitpunkt(text: String): Instant? =
            runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull() ?: runCatching { Instant.parse(text) }.getOrNull()

        /** Betrag aus einem Objekt `{credits: {amount_minor, exponent}}`, sonst aus dem Cent-Feld [cent]. */
        private fun betragAus(o: JSONObject?, cent: Long): Double =
            o?.optJSONObject("credits")?.takeIf { it.has("amount_minor") }?.let { it.getLong("amount_minor") / Math.pow(10.0, it.optInt("exponent", 2).toDouble()) }
                ?: (cent / 100.0)

        /** Der zuletzt gespeicherte Stand, ohne Netz; null, wenn es keinen gibt. */
        fun gespeichert(context: Context): Stand? = runCatching {
            val j = JSONObject(datei(context).readText())
            if (!j.has("rest")) return null
            val abo = if (j.has("abobetrag")) j.getDouble("abobetrag").takeIf { it > 0 } else null
            // Stand-Dateien älterer Fassungen kennen das Feld noch nicht: bis zur nächsten Abfrage aus dem Gesamtrest genähert.
            val frei = when {
                j.has("aboVerbraucht") -> if (j.isNull("aboVerbraucht")) null else j.getDouble("aboVerbraucht")
                abo != null && j.has("eigenes") -> (abo - (j.getDouble("rest") - j.getDouble("eigenes"))).coerceIn(0.0, abo)
                else -> null
            }
            Stand(j.getDouble("rest"), if (j.has("gewaehrt")) j.getDouble("gewaehrt") else null, j.optString("verfaellt"),
                if (j.has("kurs")) j.getDouble("kurs") else null, j.optString("kursDatum"), j.optLong("geholt"),
                gewaehrtAm = j.optString("gewaehrtAm"), eigenesUsd = if (j.has("eigenes")) j.getDouble("eigenes") else null,
                abobetragUsd = abo, freiVerbrauchtUsd = frei)
        }.getOrNull()

        /**
         * Der aktuelle Stand: der gespeicherte, wenn er jünger als 15 Minuten ist (außer [erzwingen]), sonst frisch abgefragt.
         * Scheitert die Abfrage, kommt der Grund, bei einem älteren Stand dieser mit dem Grund als Hinweis.
         */
        suspend fun stand(context: Context, erzwingen: Boolean = false): Stand = withContext(Dispatchers.IO) {
            val app = context.applicationContext
            if (!angemeldet(app)) {
                _verbunden.value = false
                return@withContext Stand(null, null, "", null, "", 0,
                    "Für das Guthaben bitte unter Einstellungen → Guthaben einmal bei der Claude Console anmelden.")
            }
            _verbunden.value = !SecureSettings.get(app).anthropicConsoleAbgelehnt
            sperre.withLock {
                val nr = anmeldungNr
                val alt = gespeichert(app)
                if (!erzwingen && alt != null && System.currentTimeMillis() - alt.geholt < FRISCH_MS) return@withLock alt
                try {
                    val ua = browserKennung(app)
                    val org = organisation(app, ua)
                    val c = holen(app, "$CONSOLE/api/organizations/$org/prepaid/credits", ua) as JSONObject
                    val rest = betragAus(c.optJSONObject("balance"), c.getLong("amount"))
                    // Nur gültige Tranchen mit Rest zählen; abgelaufene oder aufgebrauchte Vormonate verfälschen sonst
                    // „gewährt“, „verbraucht“ und das Verfallsdatum.
                    val jetztI = Instant.now()
                    var gewaehrt = 0.0
                    var verfaelltI: Instant? = null
                    var gewaehrtAmI: Instant? = null
                    // Selbst gekaufte Credits stehen in „tranches“, das Abo-Guthaben in „promo_tranches“.
                    var eigenes = 0.0
                    var abobetrag = 0.0
                    var aboVerbraucht: Double? = null
                    listOf("tranches", "promo_tranches").forEach { feld ->
                        val t = c.optJSONArray(feld) ?: return@forEach
                        for (i in 0 until t.length()) {
                            val p = t.getJSONObject(i)
                            val ende = p.optString("expires_at").takeIf { it.isNotBlank() && it != "null" }?.let(::zeitpunkt)
                            // Die jüngste Abo-Gewährung zählt auch aufgebraucht: Von ihr aus kommt die nächste.
                            val am = p.optString("granted_at").takeIf { it.isNotBlank() && it != "null" }?.let(::zeitpunkt)
                            if (feld == "promo_tranches" && am != null && (gewaehrtAmI == null || am > gewaehrtAmI)) {
                                gewaehrtAmI = am
                                abobetrag = betragAus(p.optJSONObject("granted"), p.optLong("granted_amount_minor_units"))
                                // Eine abgelaufene Gewährung ist verfallen, nicht verbraucht.
                                aboVerbraucht = if (ende != null && ende <= jetztI) null
                                    else (abobetrag - betragAus(p.optJSONObject("remaining"), p.optLong("remaining_amount_minor_units"))).coerceIn(0.0, abobetrag)
                            }
                            if (ende != null && ende <= jetztI) continue
                            val restTranche = betragAus(p.optJSONObject("remaining"), p.optLong("remaining_amount_minor_units"))
                            if (restTranche <= 0.0) continue
                            if (feld == "tranches") eigenes += restTranche
                            gewaehrt += betragAus(p.optJSONObject("granted"), p.optLong("granted_amount_minor_units"))
                            if (ende != null && (verfaelltI == null || ende < verfaelltI)) verfaelltI = ende
                        }
                    }
                    val verfaellt = verfaelltI?.toString().orEmpty()
                    // Der EZB-Kurs ändert sich nur einmal am Tag: ein höchstens sechs Stunden alter genügt.
                    val (kurs, kursDatum) = alt?.kurs?.takeIf { System.currentTimeMillis() - alt.geholt < 6 * 3_600_000L }
                        ?.let { it to alt.kursDatum } ?: kurs(app)
                    val jetzt = System.currentTimeMillis()
                    ablehnungSetzen(app, false)
                    val j = JSONObject().put("org", org).put("rest", rest).put("verfaellt", verfaellt).put("geholt", jetzt).put("kursDatum", kursDatum)
                    if (gewaehrt > 0) j.put("gewaehrt", gewaehrt)
                    kurs?.let { j.put("kurs", it) }
                    val gewaehrtAm = gewaehrtAmI?.toString().orEmpty()
                    j.put("gewaehrtAm", gewaehrtAm).put("eigenes", eigenes).put("abobetrag", abobetrag).put("aboVerbraucht", aboVerbraucht ?: JSONObject.NULL)
                    datei(app).writeText(j.toString())
                    Stand(rest, gewaehrt.takeIf { it > 0 }, verfaellt, kurs, kursDatum, jetzt, gewaehrtAm = gewaehrtAm, eigenesUsd = eigenes,
                        abobetragUsd = abobetrag.takeIf { it > 0 }, freiVerbrauchtUsd = aboVerbraucht).also { _frisch.value = it }
                } catch (f: SitzungAbgelehnt) {
                    if (nr != anmeldungNr) return@withLock Stand(null, null, "", null, "", 0, "Die Anmeldung wurde gerade geändert; bitte gleich noch einmal abfragen.")
                    Logbuch.fehler("Claude Console lehnt die Anmeldung ab", f, melden = false)
                    ablehnungSetzen(app, true)
                    if (alt != null) Stand(alt.restUsd, alt.gewaehrtUsd, alt.verfaellt, alt.kurs, alt.kursDatum, alt.geholt, "Letzter Stand. ${f.message}", alt.gewaehrtAm, alt.eigenesUsd, alt.abobetragUsd, alt.freiVerbrauchtUsd)
                    else Stand(null, null, "", null, "", 0, f.message)
                } catch (f: Exception) { // no-cancellation-rethrow
                    Log.w(TAG, "Abfrage fehlgeschlagen", f)
                    Logbuch.fehler("Anthropic-Guthaben nicht abrufbar", f, melden = false)
                    val grund = f.message ?: "Abfrage gerade nicht möglich (${f.javaClass.simpleName})."
                    if (alt != null) Stand(alt.restUsd, alt.gewaehrtUsd, alt.verfaellt, alt.kurs, alt.kursDatum, alt.geholt, "Neue Abfrage gescheitert, das ist der letzte Stand: $grund", alt.gewaehrtAm, alt.eigenesUsd, alt.abobetragUsd, alt.freiVerbrauchtUsd)
                    else Stand(null, null, "", null, "", 0, grund)
                }
            }
        }

        /** Die Organisation mit API-Zugang (nicht die Abo-Organisation von claude.ai); gemerkt in der Stand-Datei. */
        private fun organisation(context: Context, ua: String): String {
            runCatching { JSONObject(datei(context).readText()).optString("org") }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
            val liste = holen(context, "$CONSOLE/api/organizations", ua) as JSONArray
            for (i in 0 until liste.length()) {
                val o = liste.getJSONObject(i)
                val kann = o.optJSONArray("capabilities") ?: continue
                if ((0 until kann.length()).any { kann.optString(it) == "api" }) return o.getString("uuid")
            }
            throw IllegalStateException("In der Claude Console gibt es keine Organisation mit API-Zugang.")
        }

        /** Dieselbe Browserkennung wie beim Anmelden: Die Bot-Abwehr bindet ihr Cookie daran. Ohne „; wv“ gehen auch E-Mail-Code und Google. */
        private fun browserKennung(context: Context): String = chromeKennung(runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault("Mozilla/5.0"))

        /** Die Kennung des normalen Chrome statt der eines WebViews; auch die Google-Anmeldung lässt nur die zu. */
        fun chromeKennung(ua: String): String = ua.replace("; wv", "").replace(Regex("Version/\\d+(\\.\\d+)* "), "")

        /** Set-Cookie wie im Browser übernehmen, sonst läuft die Sitzung trotz Abfragen ab. Eine Antwort beendet sie nie von allein. */
        private fun neueCookies(context: Context, a: okhttp3.Response, nr: Int) {
            if (anmeldungLaeuft || nr != anmeldungNr) return
            val cm = CookieManager.getInstance()
            a.headers("Set-Cookie").forEach { kopf ->
                val c = okhttp3.Cookie.parse(a.request.url, kopf) ?: return@forEach
                if (c.name == "sessionKey") {
                    if (!a.isSuccessful || c.value.isEmpty() || c.expiresAt <= System.currentTimeMillis()) return@forEach
                    SecureSettings.get(context).anthropicConsoleSitzung = c.value
                }
                cm.setCookie(CONSOLE, kopf)
            }
            cm.flush()
        }

        private fun holen(context: Context, url: String, ua: String): Any {
            val nr = anmeldungNr
            return CLIENT.newCall(
                Request.Builder().url(url)
                    .header("Cookie", (cookies().split(';').map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("sessionKey=") } + "sessionKey=${sitzung(context).orEmpty()}").joinToString("; "))
                    .header("User-Agent", ua).header("Accept", "application/json").header("Referer", "$CONSOLE/dashboard").build(),
            ).execute().use { a ->
                neueCookies(context, a, nr)
                val text = a.body?.string().orEmpty()
                val json = text.trimStart().let { it.startsWith("{") || it.startsWith("[") }
                // 401 oder ein 403 mit JSON-Antwort kommt von der Console selbst: Sitzung weg. Ein 403 als HTML-Seite ist die
                // Bot-Abwehr (Cloudflare) vor der Console; neu anmelden hilft dort nicht.
                if (a.code == 401 || (a.code == 403 && json)) throw SitzungAbgelehnt(
                    "Die Claude Console lehnt die Anmeldung gerade ab (${a.code}). Sie bleibt gespeichert und Jarvis versucht es weiter; hilft das nicht, unter Einstellungen → Guthaben neu anmelden.")
                if (!a.isSuccessful) throw IllegalStateException(when (a.code) {
                    403 -> "Die Bot-Abwehr der Claude Console lässt die Abfrage vom Handy gerade nicht durch (403); neu anmelden hilft hier nicht."
                    429 -> "Anthropic bremst gerade (429); bitte gleich noch einmal versuchen."
                    else -> "Die Claude Console antwortet mit Fehler ${a.code}."
                })
                runCatching { if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text) }
                    .getOrElse { throw IllegalStateException("Die Claude Console lieferte keine lesbare Antwort (Schnittstelle geändert?).") }
            }
        }

        /** Euro je Dollar und Datum des Kurses; scheitert der Abruf, der zuletzt gespeicherte Kurs, sonst null. */
        private fun kurs(context: Context): Pair<Double?, String> {
            listOf("https://api.frankfurter.dev/v1/latest?base=USD&symbols=EUR", "https://api.frankfurter.app/latest?from=USD&to=EUR").forEach { adresse ->
                runCatching {
                    CLIENT.newCall(Request.Builder().url(adresse).build()).execute().use { a ->
                        check(a.isSuccessful) { "Kurs-Abruf ${a.code}" }
                        val j = JSONObject(a.body?.string().orEmpty())
                        val k = j.getJSONObject("rates").getDouble("EUR")
                        if (k > 0) return k to j.optString("date")
                    }
                }.onFailure { Log.w(TAG, "Kurs von $adresse nicht abrufbar", it) }
            }
            return runCatching { JSONObject(datei(context).readText()) }.getOrNull()
                ?.takeIf { it.has("kurs") }?.let { it.getDouble("kurs") to it.optString("kursDatum") } ?: (null to "")
        }
    }
}
