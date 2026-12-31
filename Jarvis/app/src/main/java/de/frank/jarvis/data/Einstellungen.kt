package de.frank.jarvis.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import de.frank.jarvis.BuildConfig
import de.frank.jarvis.auth.CodexModel
import de.frank.jarvis.auth.KiAnbieter
import de.frank.jarvis.auth.ReasoningEffort
import de.frank.jarvis.observability.Logbuch
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException

/** Gültige Uhrzeit HH:MM (00:00 bis 23:59). */
private val UHRZEIT_HHMM = Regex("""([01]\d|2[0-3]):[0-5]\d""")

/**
 * Die Rechner, die Programmieraufträge holen können (Kennungen für [Einstellungen.rechnerReihenfolge]) mit ihren Anzeigenamen.
 * windows = HP-Laptop (Relay-Platz haupt), mac = ersatz, power = Franks großer Windows-Rechner zu Hause (Platz power), server = Hostinger.
 */
val RECHNER_NAMEN: Map<String, String> = linkedMapOf("mac" to "Mac", "windows" to "Windows-PC", "power" to "Power-PC", "server" to "Hostinger-Server")
private val RECHNER = RECHNER_NAMEN.keys.toList()

/**
 * Die großen Bereiche des Startbildschirms in ihrer Grundreihenfolge (Kennungen für [Einstellungen.startReihenfolge]).
 * Ein neuer Bereich kommt hier hinten dazu und bekommt in StartBildschirm seinen Zweig; er erscheint dann von selbst
 * und lässt sich wie die anderen verschieben.
 */
val START_BEREICHE = listOf("heute_aufgaben", "auswertung", "schnellstart", "biomarker", "raumklima", "victron", "staubsauger", "kaffee", "licht", "govee", "tenda", "wichtige_mails", "mac_update")

/** Anzeigenamen der Startbereiche, etwa für die Sprachsteuerung der Reihenfolge. */
val START_BEREICH_NAMEN = mapOf("auswertung" to "Tagesauswertung", "schnellstart" to "Schnellstart", "heute_aufgaben" to "Heutige Aufgaben", "biomarker" to "Biomarker", "raumklima" to "Raumklima", "victron" to "Solarbatterie", "staubsauger" to "Staubsauger", "kaffee" to "Kaffeemaschine", "licht" to "LED-Licht", "govee" to "Schlafzimmerlampe", "tenda" to "Tenda Internet", "wichtige_mails" to "Wichtige E-Mails", "mac_update" to "Mac-Zentrale")

/** Die eingebauten Werkzeuge im Reiter „Tools“ in ihrer Grundreihenfolge (Kennungen für [Einstellungen.toolsReihenfolge]). */
val TOOLS_REIHENFOLGE = listOf("atem", "mentalitaet", "listen", "veraenderungen", "entscheidungen", "langzeitgedaechtnis")

/** Anzeigenamen der Werkzeuge im Reiter „Tools“, etwa für die Sprachsteuerung der Reihenfolge. */
val TOOL_NAMEN = mapOf("atem" to "Atemübungen", "mentalitaet" to "Mentalität", "listen" to "Listen", "veraenderungen" to "Veränderungen", "entscheidungen" to "Entscheidungen", "langzeitgedaechtnis" to "Langzeitgedächtnis")

/** Alle Einstellungen und Schlüssel, verschlüsselt abgelegt. */
class Einstellungen private constructor(context: Context) {
    /**
     * true = der verschlüsselte Speicher ließ sich nicht öffnen (Keystore gestört). Dann gelten Schlüssel und Passwörter
     * nur bis zum Neustart (sie liegen nur im Speicher, nie im Klartext), und es entsteht kein neues dauerhaftes
     * Plugin-Geheimnis. Die übrigen Einstellungen bleiben im Ersatzspeicher. Die Oberfläche kann darauf hinweisen.
     */
    @Volatile var gestoert: Boolean = false
        private set

    private val roh: SharedPreferences = oeffne(context.applicationContext)

    private fun verschluesselt(app: Context): SharedPreferences = EncryptedSharedPreferences.create(
        NAME,
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        app,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    /**
     * Öffnet den verschlüsselten Speicher. Keystore-Fehler sind oft vorübergehend: einmal kurz warten und erneut
     * versuchen. Passt der Schlüssel nicht mehr zu den Daten (AEADBadTag, etwa nach einer Wiederherstellung auf einem
     * neuen Gerät), sind die Daten ohnehin unlesbar: dann neu anlegen und das melden, statt still umzuschalten.
     */
    private fun oeffne(app: Context): SharedPreferences {
        try { return verschluesselt(app) } catch (e: Exception) { Log.w(TAG, "Verschlüsselter Speicher: erster Versuch fehlgeschlagen", e) }
        SystemClock.sleep(200)
        val fehler = try { return verschluesselt(app) } catch (e: Exception) { e }
        if (generateSequence<Throwable>(fehler) { it.cause }.any { it is AEADBadTagException }) {
            runCatching { app.deleteSharedPreferences(NAME) }
            try {
                val neu = verschluesselt(app)
                meldeStoerung("Verschlüsselter Speicher war unlesbar und wurde neu angelegt. Zugangsdaten bitte neu eintragen.", fehler)
                return neu
            } catch (e: Exception) {
                Log.w(TAG, "Verschlüsselter Speicher ließ sich nicht neu anlegen", e)
            }
        }
        gestoert = true
        meldeStoerung("Verschlüsselter Speicher gestört: Zugangsdaten gelten nur bis zum Neustart, die Plugin-Adresse ist bis dahin eine vorläufige und muss nach Behebung nicht neu eingetragen werden.", fehler)
        return app.getSharedPreferences("jarvis_prefs_fallback", Context.MODE_PRIVATE)
    }

    private fun meldeStoerung(text: String, fehler: Throwable) {
        Log.e(TAG, text, fehler)
        Logbuch.fehler("Einstellungen: Speicher", fehler, text)
        runCatching { Protokoll.melde(Quelle.SYSTEM, "Einstellungen", text, ok = false) }
    }

    /** Jeder Lesezugriff liest diesen Zähler mit — so zeichnet Compose nach jeder Änderung neu. */
    private val version = mutableIntStateOf(0)
    private val prefs get() = version.intValue.let { roh }

    /**
     * Im gestörten Zustand: Schlüssel und Passwörter nur für diese Sitzung im Speicher, statt sie im unverschlüsselten
     * Ersatzspeicher abzulegen oder still zu verwerfen.
     */
    private val sitzung = ConcurrentHashMap<String, String>()

    /** Neue Zugangsdaten, abgelegt vom adb-Skript per run-as (siehe [zugangPruefen]). */
    private val zugangDatei = java.io.File(context.applicationContext.filesDir, "zugang.json")
    /** Gestört: Stand (Änderungszeit) der zuletzt übernommenen zugang.json, damit jedes Wiederverbinden sie nicht neu einliest. */
    private var zugangStand = 0L

    private fun s(key: String, def: String): String {
        val p = prefs
        if (gestoert && key in GEHEIM) return sitzung[key] ?: def
        return p.getString(key, def) ?: def
    }
    private fun put(block: SharedPreferences.Editor.() -> Unit) {
        roh.edit().apply(block).apply()
        version.intValue++
    }
    /** Schreibt einen geheimen Wert: verschlüsselt, oder im gestörten Zustand nur in den Sitzungsspeicher. */
    private fun putGeheim(key: String, wert: String) {
        if (gestoert) { sitzung[key] = wert; version.intValue++ } else put { putString(key, wert) }
    }

    init {
        // Einmalige Kopie statt dynamischem Rückgriff: Die beiden Erinnerungsformen überschreiben einander nie.
        if (!roh.getBoolean("erinnerung_profile_getrennt", false)) roh.edit().apply {
            listOf("stimme", "tempo", "lautstaerke").forEach { feld ->
                val alt = "meldung_erinnerung_$feld"
                val neu = "meldung_erinnerung_wecker_$feld"
                if (!roh.contains(neu)) when (val wert = roh.all[alt]) {
                    is String -> putString(neu, wert)
                    is Float -> putFloat(neu, wert)
                    is Int -> putInt(neu, wert)
                }
            }
            putBoolean("erinnerung_profile_getrennt", true)
        }.apply()
        // Franks Wunsch ab 1.8.596: „Heute“ einmalig ganz nach oben, auch über einer früher gezogenen Reihe; danach gilt wieder seine.
        if (!roh.getBoolean("start_heute_zuerst_umgestellt", false)) roh.edit().remove("start_reihenfolge").putBoolean("start_heute_zuerst_umgestellt", true).apply()
        // Franks Wunsch ab 1.8.965 (Auftrag MS7YZ): beide Stillezeiten einmalig auf 4 s, auf Handy und Tablet; danach gilt wieder seine Wahl.
        if (!roh.getBoolean("stille_4s_umgestellt", false)) roh.edit().putInt("weckwort_stille_app_ms", 4_000).putInt("weckwort_stille_aussen_ms", 4_000).putBoolean("stille_4s_umgestellt", true).apply()
        // Freibetrag der früheren Guthaben-Abfrage (bis 1.8.221); den gewährten Betrag nennt jetzt Anthropic selbst.
        if (roh.contains("anthropic_freibetrag")) roh.edit().remove("anthropic_freibetrag").apply()
        // Gestört: Zugangsdaten, die eine ältere Fassung im Klartext-Ersatz abgelegt hat, für diese Sitzung übernehmen und
        // dort entfernen. Das Plugin-Geheimnis bleibt liegen und gilt weiter, damit die eingetragene Adresse nicht wechselt.
        if (gestoert) {
            val alt = GEHEIM.mapNotNull { k -> roh.getString(k, null)?.takeIf { it.isNotEmpty() }?.let { k to it } }
            alt.forEach { (k, v) -> sitzung[k] = v }
            val weg = alt.map { it.first }.filter { it != "geheimnis" }
            if (weg.isNotEmpty()) roh.edit().apply { weg.forEach { remove(it) } }.apply()
        }
        // Adressen, die ein Bau am PC aus ~/SK mitbringt, dauerhaft übernehmen. Ein späteres Update aus dem Cloud-Bau
        // (ohne ~/SK) verliert sie dann nicht mehr. Schlüssel und Tokens kommen bewusst nicht mehr aus dem Bau: In der APK
        // stünden sie im Klartext, und wer die APK hat, hätte den Server-Zugang (siehe zugang.json unten).
        val eingebaut = mapOf(
            "server_host" to BuildConfig.RELAY_HOST, "drive_client_id" to BuildConfig.DRIVE_CLIENT_ID, "routine_url" to BuildConfig.ROUTINE_URL,
            "adresse_zuhause" to BuildConfig.ADRESSE_ZUHAUSE, "adresse_arbeit" to BuildConfig.ADRESSE_ARBEIT, "adresse_papa" to BuildConfig.ADRESSE_PAPA,
        ).filter { (k, v) -> v.isNotBlank() && roh.getString(k, "").isNullOrEmpty() }
        // Gestört: nichts davon in den Klartext-Ersatz schreiben; die Getter greifen ohnehin auf die Werte aus dem Bau zurück.
        if (eingebaut.isNotEmpty() && !gestoert) roh.edit().apply { eingebaut.forEach { (k, v) -> putString(k, v) } }.apply()
        zugangPruefen()
    }

    /**
     * Neue Zugangsdaten kommen über `files/zugang.json`, die ein adb-Skript per run-as ablegt
     * ({"server_token": …, "routine_token": …, "such_schluessel": …, "maps_schluessel": …, "drive_client_secret": …, "server_host"?: …}).
     * Jeder nicht leere Wert ersetzt den gespeicherten. Geprüft wird beim Start und vor jedem Verbindungsversuch des Tunnels
     * (nur ein exists, solange keine Datei da ist): Der Vordergrunddienst hält den Prozess, das Skript startet nichts neu.
     * - Ungestört: verschlüsselt und synchron gespeichert; erst danach wird die Datei gelöscht.
     * - Gestört: Die Werte gelten nur für diese Sitzung. Die Datei bleibt deshalb liegen (sie ist app-privat) und wird bei
     *   jedem Start erneut gelesen; im selben Prozess nur, wenn sie sich geändert hat.
     * Eine unlesbare Datei wird gelöscht (sie würde nie lesbar). Protokolliert wird nie ein Wert.
     * Rückgabe: true, wenn etwas übernommen wurde (der Tunnel verbindet dann mit den neuen Daten).
     */
    @Synchronized
    fun zugangPruefen(): Boolean {
        val datei = zugangDatei
        if (!datei.exists()) return false
        val stand = datei.lastModified()
        if (gestoert && stand == zugangStand) return false
        val j = try {
            org.json.JSONObject(datei.readText())
        } catch (e: Exception) {
            // Nur die Art des Fehlers: Die Meldung einer JSONException enthielte Teile der Datei, also Schlüssel.
            Log.w(TAG, "zugang.json unlesbar (${e.javaClass.simpleName})")
            Logbuch.fehler("Einstellungen: zugang.json unlesbar", null, e.javaClass.simpleName)
            if (!datei.delete()) Log.w(TAG, "zugang.json ließ sich nicht löschen")
            return false
        }
        val werte = ZUGANG.mapNotNull { k -> j.optString(k).trim().takeIf { it.isNotEmpty() }?.let { k to it } }
            .map { (k, v) -> k to if (k == "server_host") v.removePrefix("https://").removePrefix("wss://").trimEnd('/') else v }
        // Ein anderer Maps-Schlüssel: Die Planung der Losfahr-Meldung beginnt damit von vorn (wie früher beim Bau-Schlüssel).
        val mapsNeu = werte.any { (k, v) -> k == "maps_schluessel" && v != s(k, "") }
        val gespeichert = if (gestoert) {
            werte.forEach { (k, v) -> if (k in GEHEIM) sitzung[k] = v }
            // Die Adresse ist kein Geheimnis: Sie darf in den Ersatzspeicher.
            roh.edit().apply { werte.filter { it.first !in GEHEIM }.forEach { (k, v) -> putString(k, v) }; if (mapsNeu) remove("abfahrt_zustand") }.apply()
            zugangStand = stand
            true
        } else {
            // commit statt apply: Die Datei wird gleich gelöscht, die Werte müssen vorher sicher auf der Platte stehen.
            roh.edit().apply { werte.forEach { (k, v) -> putString(k, v) }; if (mapsNeu) remove("abfahrt_zustand") }.commit()
        }
        version.intValue++
        val namen = werte.joinToString { it.first }
        if (!gespeichert) {
            Log.w(TAG, "zugang.json nicht gespeichert; sie bleibt für den nächsten Versuch liegen")
            Logbuch.fehler("Einstellungen: zugang.json nicht gespeichert", null, namen)
            return false
        }
        if (!gestoert && !datei.delete()) Log.w(TAG, "zugang.json ließ sich nicht löschen")
        Log.i(TAG, "Zugangsdaten aus zugang.json übernommen: $namen")
        runCatching { Protokoll.melde(Quelle.SYSTEM, "Einstellungen", "Zugangsdaten übernommen: $namen" + if (gestoert) " (nur bis zum Neustart; die Datei bleibt liegen)" else "") }
        return werte.isNotEmpty()
    }

    // ---- Das eigene Modell von Jarvis ----
    var modell: CodexModel
        get() = CodexModel.entries.firstOrNull { it.name == s("model", "") } ?: CodexModel.ASTRA
        set(v) {
            // Beim Anbieterwechsel das bisherige Modell festhalten (vor 1.8.212 stand es nur unter „model“).
            val alt = modell
            // Denkstufe je Modell merken: beim Wechsel die zuletzt für das neue Modell gewählte Stufe wieder einstellen.
            val altStufe = denkstufe
            val neueStufe = if (alt == v) null
                else v.normalizeEffort(ReasoningEffort.entries.firstOrNull { it.name == s("reasoning_${v.name}", "") } ?: altStufe)
            put {
                if (alt.anbieter != v.anbieter) putString(if (alt.istAnthropic) "model_anthropic" else "model_openai", alt.name)
                putString("model", v.name); putString(if (v.istAnthropic) "model_anthropic" else "model_openai", v.name)
                if (neueStufe != null) {
                    putString("reasoning_${alt.name}", altStufe.name)
                    putString("reasoning", neueStufe.name)
                }
            }
        }
    /** Zuletzt gewähltes OpenAI-Modell: Bildwerkzeug und Websuche laufen immer über das ChatGPT-Konto, auch wenn Jarvis mit Claude denkt. */
    val openAiModell: CodexModel
        get() = letztesModell(KiAnbieter.OPENAI)
    /** Zuletzt gewähltes Modell je Anbieter, für den Wechsel zwischen OpenAI und Anthropic. */
    fun letztesModell(anbieter: KiAnbieter): CodexModel =
        if (modell.anbieter == anbieter) modell
        // „ASTRA_62“ (1.8.1054/1055) ist durch GPT-6.3 Astra ersetzt und zählt als ASTRA.
        else CodexModel.von(anbieter).firstOrNull { it.name == s(if (anbieter == KiAnbieter.ANTHROPIC) "model_anthropic" else "model_openai", "").replace("ASTRA_62", "ASTRA") }
            ?: if (anbieter == KiAnbieter.ANTHROPIC) CodexModel.OPUS else CodexModel.TERRA
    var denkstufe: ReasoningEffort
        get() = ReasoningEffort.entries.firstOrNull { it.name == s("reasoning", "") } ?: ReasoningEffort.LOW
        set(v) = put { putString("reasoning", v.name); putString("reasoning_${modell.name}", v.name) }
    /** Höchstens so viele Bearbeitungsrunden (Modellschritt samt Werkzeugaufrufen) je Anfrage im Gespräch; 0 = unbegrenzt. */
    var schrittlimit: Int
        get() = prefs.getInt("schrittlimit", STANDARD_SCHRITTLIMIT).takeIf { it in SCHRITTLIMITS } ?: STANDARD_SCHRITTLIMIT
        set(v) {
            // Ein ungültiger Wert ist ein Fehler des Aufrufers (Oberfläche, Sprachbefehl): laut ablehnen statt still auf 10 zu setzen.
            require(v in SCHRITTLIMITS) { "Ungültiges Schrittlimit $v; erlaubt: ${SCHRITTLIMITS.joinToString { schrittlimitLabel(it) }}" }
            put { putInt("schrittlimit", v) }
        }
    /** So viele Ausgabe-Token (Denken samt Text) darf eine Aufgabe im Chat oder ein Agent verbrauchen, bevor Jarvis fragt, ob er weitermachen soll. */
    var tokenlimit: Int
        get() = prefs.getInt("tokenlimit", STANDARD_TOKENLIMIT).takeIf { it in TOKENLIMITS } ?: STANDARD_TOKENLIMIT
        set(v) {
            require(v in TOKENLIMITS) { "Ungültiges Tokenlimit $v; erlaubt: ${TOKENLIMITS.joinToString { tokenlimitLabel(it) }}" }
            put { putInt("tokenlimit", v) }
        }

    // ---- Langzeitgedächtnis (Cortex) ----
    /** Bei jeder Frage nebenher in Cortex nach Passendem suchen ([de.frank.jarvis.gedaechtnis.Cortex]). */
    var cortexAn: Boolean get() = prefs.getBoolean("cortex_an", true); set(v) = put { putBoolean("cortex_an", v) }
    /** Gespräche von selbst auswerten: Dauerhaftes über Frank landet im Langzeitgedächtnis ([de.frank.jarvis.gedaechtnis.CortexLernen]). */
    var cortexLernen: Boolean get() = prefs.getBoolean("cortex_lernen", true); set(v) = put { putBoolean("cortex_lernen", v) }
    /** Auch Hintergrund-Agenten bekommen Passendes zu ihrem Auftrag. */
    var cortexAgenten: Boolean get() = prefs.getBoolean("cortex_agenten", true); set(v) = put { putBoolean("cortex_agenten", v) }
    /** Auch Programmier-Almanache und Cortex-Interna (gut zwei Drittel des Bestands), im Alltag nur Ballast. */
    var cortexTechnik: Boolean get() = prefs.getBoolean("cortex_technik", false); set(v) = put { putBoolean("cortex_technik", v) }
    var cortexStrenge: String get() = s("cortex_strenge", "normal").takeIf { w -> CORTEX_STRENGE.any { it.first == w } } ?: "normal"; set(v) = put { putString("cortex_strenge", v) }
    var cortexAnzahl: Int get() = prefs.getInt("cortex_anzahl", 5).coerceIn(1, 30); set(v) = put { putInt("cortex_anzahl", v.coerceIn(1, 30)) }
    /** So lange (ms ab der Frage) wartet eine Antwort höchstens auf die Suche. */
    var cortexWarten: Int get() = prefs.getInt("cortex_warten", 1_000).coerceIn(300, 5_000); set(v) = put { putInt("cortex_warten", v.coerceIn(300, 5_000)) }

    // ---- Plugin und Server ----
    /** Adresse des eigenen Servers (Jarvis-Relay). Vorgabe aus dem Bau oder zugang.json, hier nur zum Überschreiben. */
    var serverHost: String
        get() = s("server_host", "").ifEmpty { BuildConfig.RELAY_HOST }.ifEmpty { STANDARD_SERVER }
        set(v) = put { putString("server_host", v.trim().removePrefix("https://").removePrefix("wss://").trimEnd('/')) }
    /** Schlüssel, mit dem sich dieses Handy am Server ausweist (Rolle „Handy“). Kommt über zugang.json oder die Einstellungen, nie aus dem Bau. */
    var serverToken: String
        get() = s("server_token", "")
        set(v) = putGeheim("server_token", v.trim())
    // ---- Eigene Tools ----
    /** Kaffeemaschine im Zeitfenster wach halten (Signal alle 10 Minuten), damit ein Kaffee ohne Aufwach-Spülung kommt. */
    var kaffeeWachHalten: Boolean get() = prefs.getBoolean("kaffee_wach_halten", false); set(v) = put { putBoolean("kaffee_wach_halten", v) }
    /** Wachfenster beginnt mit dem heutigen Wecker (nach Dienst gewählt) statt zur festen Stunde. */
    var kaffeeWachNachWecker: Boolean get() = prefs.getBoolean("kaffee_wach_nach_wecker", false); set(v) = put { putBoolean("kaffee_wach_nach_wecker", v) }
    /** Kaffeemaschine nur wach halten, solange Franks Handy zu Hause ist; beim Verlassen des Umkreises geht sie aus. */
    var kaffeeNurZuhause: Boolean get() = prefs.getBoolean("kaffee_nur_zuhause", true); set(v) = put { putBoolean("kaffee_nur_zuhause", v) }
    var kaffeeRadius: Int get() = prefs.getInt("kaffee_radius", 150).coerceIn(150, 500); set(v) = put { putInt("kaffee_radius", v.coerceIn(150, 500)) }
    var kaffeeWachVon: Int get() = prefs.getInt("kaffee_wach_von", 6).coerceIn(0, 23); set(v) = put { putInt("kaffee_wach_von", v.coerceIn(0, 23)) }
    var kaffeeWachBis: Int get() = prefs.getInt("kaffee_wach_bis", 22).coerceIn(0, 23); set(v) = put { putInt("kaffee_wach_bis", v.coerceIn(0, 23)) }
    // ---- LED-Licht (KS Lite) ----
    /** Licht-Automatik insgesamt: abends an, zur Ausschaltzeit aus, beim Verlassen des Hauses aus. */
    var lichtAutomatik: Boolean get() = prefs.getBoolean("licht_automatik", true); set(v) = put { putBoolean("licht_automatik", v) }
    /** Automatik an freien Tagen (frei, krank, Urlaub, Freischicht). */
    var lichtAutoFrei: Boolean get() = prefs.getBoolean("licht_auto_frei", true); set(v) = put { putBoolean("licht_auto_frei", v) }
    /** Automatik an Tagdienst-Tagen (an Nachtdienst-Tagen nie). */
    var lichtAutoTag: Boolean get() = prefs.getBoolean("licht_auto_tag", true); set(v) = put { putBoolean("licht_auto_tag", v) }
    /** Einschalten bei „daemmerung“ (Sonnenuntergang, Beginn der Dämmerung) oder „dunkel“ (Ende der bürgerlichen Dämmerung). */
    var lichtAnBei: String get() = prefs.getString("licht_an_bei", "dunkel").takeIf { it == "daemmerung" || it == "dunkel" } ?: "dunkel"; set(v) = put { putString("licht_an_bei", if (v == "daemmerung") v else "dunkel") }
    var lichtAusFrei: Int get() = prefs.getInt("licht_aus_frei", 22).coerceIn(17, 23); set(v) = put { putInt("licht_aus_frei", v.coerceIn(17, 23)) }
    var lichtAusTag: Int get() = prefs.getInt("licht_aus_tag", 19).coerceIn(17, 23); set(v) = put { putInt("licht_aus_tag", v.coerceIn(17, 23)) }
    /** Licht aus, wenn Frank das Haus verlässt; die Automatik schaltet nur ein, wenn er zu Hause ist. */
    var lichtNurZuhause: Boolean get() = prefs.getBoolean("licht_nur_zuhause", true); set(v) = put { putBoolean("licht_nur_zuhause", v) }
    var lichtRadius: Int get() = prefs.getInt("licht_radius", 150).coerceIn(100, 500); set(v) = put { putInt("licht_radius", v.coerceIn(100, 500)) }
    // ---- Schlafzimmerlampe (Govee H6022) ----
    /** Täglicher Timer: Lampe zur Uhrzeit an bzw. aus (Zeitzone des Handys). */
    var goveeTimerAnAktiv: Boolean get() = prefs.getBoolean("govee_timer_an_aktiv", false); set(v) = put { putBoolean("govee_timer_an_aktiv", v) }
    var goveeTimerAn: String get() = s("govee_timer_an", "18:00"); set(v) = put { putString("govee_timer_an", v) }
    var goveeTimerAusAktiv: Boolean get() = prefs.getBoolean("govee_timer_aus_aktiv", false); set(v) = put { putBoolean("govee_timer_aus_aktiv", v) }
    var goveeTimerAus: String get() = s("govee_timer_aus", "23:00"); set(v) = put { putString("govee_timer_aus", v) }
    /** Lampe aus, wenn Frank den Umkreis um Zuhause verlässt (wie LED-Licht und Kaffeemaschine). */
    var goveeNurZuhause: Boolean get() = prefs.getBoolean("govee_nur_zuhause", true); set(v) = put { putBoolean("govee_nur_zuhause", v) }
    var goveeRadius: Int get() = prefs.getInt("govee_radius", 150).coerceIn(100, 500); set(v) = put { putInt("govee_radius", v.coerceIn(100, 500)) }
    /** Wecklicht: mit dem Wecker aus Genialer Wecker sanft heller werden (Sonnenaufgang). */
    var goveeWecklicht: Boolean get() = prefs.getBoolean("govee_wecklicht", true); set(v) = put { putBoolean("govee_wecklicht", v) }
    /** Beginn relativ zum Wecker in Minuten: −30 = eine halbe Stunde vorher, +30 = danach. */
    var goveeWeckVersatz: Int get() = prefs.getInt("govee_weck_versatz", 0).coerceIn(-30, 30); set(v) = put { putInt("govee_weck_versatz", v.coerceIn(-30, 30)) }
    /** Dauer des Sonnenaufgangs bis zur vollen Helligkeit, in Minuten. */
    var goveeWeckDauer: Int get() = prefs.getInt("govee_weck_dauer", 15).coerceIn(1, 60); set(v) = put { putInt("govee_weck_dauer", v.coerceIn(1, 60)) }
    /** Wecklicht automatisch aus: so viele Minuten nach dem Beginn des Wecklichts geht die Lampe von selbst wieder aus (5 bis 240). */
    var goveeWeckAusAktiv: Boolean get() = prefs.getBoolean("govee_weck_aus_aktiv", true); set(v) = put { putBoolean("govee_weck_aus_aktiv", v) }
    var goveeWeckAusMinuten: Int get() = prefs.getInt("govee_weck_aus_minuten", 60).coerceIn(5, 240); set(v) = put { putInt("govee_weck_aus_minuten", v.coerceIn(5, 240)) }
    /** Darf Jarvis fehlende Helfer selbst bauen lassen? Aus = pausiert; fertige Helfer bleiben nutzbar. */
    var helferAutomatik: Boolean get() = prefs.getBoolean("helfer_automatik", true); set(v) = put { putBoolean("helfer_automatik", v) }
    var helferParallel: Int get() = prefs.getInt("helfer_parallel", 2).coerceIn(1, 5); set(v) = put { putInt("helfer_parallel", v.coerceIn(1, 5)) }
    var helferProTag: Int get() = prefs.getInt("helfer_pro_tag", 10).coerceIn(1, 50); set(v) = put { putInt("helfer_pro_tag", v.coerceIn(1, 50)) }
    /** Modell der gründlichen Recherche im Werkzeugbau (apiId), Vorgabe Sol 6.2 mit High. Kleine Modelle stehen nicht zur Wahl. */
    var rechercheModell: String get() = CodexModel.aktuelleId(s("recherche_modell", "gpt-6.2-sol")); set(v) = put { putString("recherche_modell", v) }
    var rechercheEffort: String get() = s("recherche_effort", "high"); set(v) = put { putString("recherche_effort", v) }
    var rechercheParallel: Int get() = prefs.getInt("recherche_parallel", 3).coerceIn(1, 7); set(v) = put { putInt("recherche_parallel", v.coerceIn(1, 7)) }

    /** Hält die Daten der angebundenen Apps zwischen Handy und Tablet gleich (siehe abgleich/GeraeteAbgleich.kt). */
    var geraeteAbgleichAn: Boolean get() = prefs.getBoolean("geraeteabgleich_an", true); set(v) { put { putBoolean("geraeteabgleich_an", v) }; if (v) { de.frank.jarvis.abgleich.GeraeteAbgleich.anstossen(); de.frank.jarvis.abgleich.GedaechtnisAbgleich.anstossen() } }

    /** Der Dienst läuft, sobald die App einmal geöffnet wurde; hier lässt er sich abschalten. */
    var dienstAn: Boolean get() = prefs.getBoolean("dienst_an", true); set(v) = put { putBoolean("dienst_an", v) }

    /**
     * Geheimer Teil der Plugin-Adresse. Wer ihn kennt, darf die Werkzeuge aufrufen — deshalb lang, zufällig
     * und nur auf Wunsch erneuerbar (dann muss die Adresse in ChatGPT neu eingetragen werden).
     */
    val geheimnis: String
        // Gestört: das schon gespeicherte Geheimnis aus dem Ersatzspeicher (siehe init), sonst eines nur für diese Sitzung.
        // Gesperrt und unter der Sperre erneut gelesen: Lesen Dienst und Oberfläche beim allerersten Start gleichzeitig,
        // entstünden sonst zwei Geheimnisse, und der Tunnel meldete ein anderes, als die App als Plugin-Adresse zeigt.
        get() = s("geheimnis", "").ifEmpty { synchronized(this) { s("geheimnis", "").ifEmpty { neuesGeheimnis() } } }

    fun neuesGeheimnis(): String {
        val zeichen = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val zufall = SecureRandom()
        val neu = (1..40).map { zeichen[zufall.nextInt(zeichen.length)] }.joinToString("")
        putGeheim("geheimnis", neu)
        return neu
    }

    // ---- E-Mail (Gmail mit App-Passwort) ----
    var mailAdresse: String get() = s("mail_adresse", "barwandt@gmail.com"); set(v) = put { putString("mail_adresse", v.trim()) }
    var mailPasswort: String get() = s("mail_passwort", ""); set(v) = putGeheim("mail_passwort", v.trim())
    /** Weitere Adressen, an die Jarvis senden darf (durch Komma getrennt). Die eigene ist immer erlaubt. */
    var mailEmpfaenger: String get() = s("mail_empfaenger", ""); set(v) = put { putString("mail_empfaenger", v.trim()) }

    // ---- Internet-Recherche der Agenten ----
    var suchSchluessel: String
        get() = s("such_schluessel", "")
        set(v) = putGeheim("such_schluessel", v.trim())

    // ---- Repo auf GitHub ----
    var repoName: String get() = s("repo_name", "").ifEmpty { "Pepsi1978/proggs" }; set(v) = put { putString("repo_name", v.trim().removePrefix("https://github.com/").trim('/')) }
    /** Zugriffsschlüssel für GitHub. Lesen geht beim öffentlichen Repo auch ohne; er erlaubt die Code-Suche und mehr Abfragen. Jarvis schreibt nie. */
    /** Bereinigt beim Lesen und Speichern ([GithubSchluessel.bereinigt]): auch ein früher mit Beiwerk gespeicherter Wert gilt sofort. */
    var githubToken: String get() = GithubSchluessel.bereinigt(s("github_token", "")); set(v) = putGeheim("github_token", GithubSchluessel.bereinigt(v))

    // ---- Programmieren in der Cloud (Claude-Code-Routine mit API-Trigger) ----
    /** Auslöse-Adresse der Routine (…/routines/trig_…/fire). Vorgabe aus dem Bau (~/SK/Jarvis/routine.properties). */
    var routineUrl: String get() = s("routine_url", "").ifEmpty { BuildConfig.ROUTINE_URL }.ifEmpty { STANDARD_ROUTINE }; set(v) = put { putString("routine_url", v.trim()) }
    /** Token des API-Triggers dieser Routine; claude.ai zeigt ihn nur einmal an. Kommt über zugang.json oder die Einstellungen, nie aus dem Bau. */
    var routineToken: String get() = s("routine_token", ""); set(v) = putGeheim("routine_token", v.trim())

    // ---- Google-Zugang für „Berechtigung erneuern“ (Tagebuch) ----
    var driveClientId: String
        get() = s("drive_client_id", "").ifEmpty { BuildConfig.DRIVE_CLIENT_ID }
        set(v) = putGeheim("drive_client_id", v.trim())
    var driveClientSecret: String
        get() = s("drive_client_secret", "")
        set(v) = putGeheim("drive_client_secret", v.trim())

    // ---- Wetter ----
    /** Ort der Wettervorhersage, mit seinen Koordinaten. */
    var wetterOrt: String get() = s("wetter_ort", "Neuenhagen bei Berlin"); set(v) = put { putString("wetter_ort", v.trim()) }
    var wetterBreite: Double get() = s("wetter_breite", "52.529").toDoubleOrNull() ?: 52.529; set(v) = put { putString("wetter_breite", v.toString()) }
    var wetterLaenge: Double get() = s("wetter_laenge", "13.689").toDoubleOrNull() ?: 13.689; set(v) = put { putString("wetter_laenge", v.toString()) }

    // ---- Pünktlich losfahren (Google Routes API) ----
    var mapsSchluessel: String
        get() = s("maps_schluessel", "")
        set(v) = putGeheim("maps_schluessel", v.trim())
    /** An Arbeitstagen rechtzeitig vor der nötigen Abfahrt melden. */
    var abfahrtAn: Boolean get() = prefs.getBoolean("abfahrt_an", !Geraet.istTablet); set(v) = put { putBoolean("abfahrt_an", v) }
    var abfahrtVorlesen: Boolean get() = prefs.getBoolean("abfahrt_vorlesen", true); set(v) = put { putBoolean("abfahrt_vorlesen", v) }
    /** Lautstärke der vorgelesenen Losfahr-Meldung in Prozent der höchsten Medienlautstärke. */
    var abfahrtLautstaerke: Int get() = prefs.getInt("abfahrt_lautstaerke", 100).coerceIn(0, 100); set(v) = put { putInt("abfahrt_lautstaerke", v.coerceIn(0, 100)) }

    // ---- Ansagen anderer eigener Apps (UpdateStation: „Ein Update von … ist bereit“) ----
    var ansageVorlesen: Boolean get() = prefs.getBoolean("ansage_vorlesen", true); set(v) = put { putBoolean("ansage_vorlesen", v) }
    /** Stimm-Kennung aus dem TtsCatalog; leer = dieselbe Stimme wie Jarvis. */
    var ansageStimme: String get() = s("ansage_stimme", ""); set(v) = put { putString("ansage_stimme", v) }
    /** Sprechtempo der Ansage; 0 = wie Jarvis. */
    var ansageTempo: Float get() = prefs.getFloat("ansage_tempo", 0f); set(v) = put { putFloat("ansage_tempo", v) }
    /** Lautstärke der Ansage in Prozent der höchsten Medienlautstärke. */
    var ansageLautstaerke: Int get() = prefs.getInt("ansage_lautstaerke", 100).coerceIn(0, 100); set(v) = put { putInt("ansage_lautstaerke", v.coerceIn(0, 100)) }
    // Franks Adressen stehen nie im Code (das Repo ist öffentlich): Der Bau bringt sie aus ~/SK/Jarvis/adressen.properties mit, der init-Block oben speichert sie dauerhaft.
    var adresseZuhause: String get() = s("adresse_zuhause", "").ifEmpty { BuildConfig.ADRESSE_ZUHAUSE }; set(v) = put { putString("adresse_zuhause", v.trim()) }
    var adresseArbeit: String get() = s("adresse_arbeit", "").ifEmpty { BuildConfig.ADRESSE_ARBEIT }; set(v) = put { putString("adresse_arbeit", v.trim()) }
    var adressePapa: String get() = s("adresse_papa", "").ifEmpty { BuildConfig.ADRESSE_PAPA }; set(v) = put { putString("adresse_papa", v.trim()) }
    /** Gewünschte Ankunft auf Arbeit als HH:MM, je Dienstart. */
    var ankunftNacht: String get() = s("ankunft_nacht", "17:00"); set(v) = put { putString("ankunft_nacht", v) }
    var ankunftTag: String get() = s("ankunft_tag", "05:00"); set(v) = put { putString("ankunft_tag", v) }
    /** So viele Minuten vor der nötigen Abfahrt kommt die Meldung. */
    var abfahrtVorlauf: Int get() = prefs.getInt("abfahrt_vorlauf", 10).coerceIn(0, 60); set(v) = put { putInt("abfahrt_vorlauf", v) }
    /** Stand der laufenden Planung (JSON), siehe fahrt/Abfahrt.kt. */
    var abfahrtZustand: String get() = s("abfahrt_zustand", ""); set(v) = put { putString("abfahrt_zustand", v) }
    /** Zähler der Routen-Abfragen im laufenden Monat (JJJJ-MM), damit Jarvis im kostenlosen Kontingent bleibt. */
    var routenMonat: String get() = s("routen_monat", ""); set(v) = put { putString("routen_monat", v) }
    var routenZaehler: Int get() = prefs.getInt("routen_zaehler", 0); set(v) = put { putInt("routen_zaehler", v) }

    // ---- Tagesauswertung ----
    var auswertungAn: Boolean get() = prefs.getBoolean("auswertung_an", !Geraet.istTablet); set(v) = put { putBoolean("auswertung_an", v) }
    /** Abstand der Läufe in Stunden (1 = jede volle Stunde). */
    var auswertungAbstand: Int get() = prefs.getInt("auswertung_abstand", 1).coerceIn(1, 12); set(v) = put { putInt("auswertung_abstand", v) }
    /** Ruhen, solange Frank laut Dienstplan schläft (vor Tagdienst 20 bis 4 Uhr, nach Nachtdienst 6 bis 15 Uhr). */
    var auswertungSchlafpause: Boolean get() = prefs.getBoolean("auswertung_schlafpause", true); set(v) = put { putBoolean("auswertung_schlafpause", v) }
    /** Nach der Auswertung aus dem Tagebuch lernen: alte Monate verdichten, neue Tatsachen über Frank notieren. */
    var auswertungLernen: Boolean get() = prefs.getBoolean("auswertung_lernen", !Geraet.istTablet); set(v) = put { putBoolean("auswertung_lernen", v) }
    /** Tag (JJJJ-MM-TT), an dem Jarvis zuletzt Tatsachen aus dem Tagebuch gelernt hat. */
    var lernlaufTag: String get() = s("lernlauf_tag", ""); set(v) = put { putString("lernlauf_tag", v) }
    /** Der neueste Tagebuchtag, den der Lernlauf schon gelesen hat (ISO); der nächste Lauf beginnt einen Tag davor. */
    var lernlaufBis: String get() = s("lernlauf_bis", ""); set(v) = put { putString("lernlauf_bis", v) }
    /** Wiederholungen nach einem Modellausfall der Tagesauswertung, siehe Zeitplan.nachModellausfall. */
    var auswertungWiederholungen: Int get() = prefs.getInt("auswertung_wiederholungen", 0); set(v) = put { putInt("auswertung_wiederholungen", v) }
    /** Das Modell schreibt die Deutung. Aus = nur die Daten synchronisieren. */
    var auswertungDeutung: Boolean get() = prefs.getBoolean("auswertung_deutung", true); set(v) = put { putBoolean("auswertung_deutung", v) }
    /** Ausführlichkeit der Deutung: kurz, normal oder gruendlich (der bisherige Umfang, Vorgabe). Gilt ab der nächsten Auswertung. */
    var auswertungProfil: String
        get() = prefs.getString("auswertung_profil", AUSWERTUNG_GRUENDLICH)?.takeIf { it in AUSWERTUNG_PROFILE.map { p -> p.first } } ?: AUSWERTUNG_GRUENDLICH
        set(v) = put { putString("auswertung_profil", v) }
    /**
     * Höchstens so viele automatische Tagesauswertungen je Kalendertag (Franks Vorgabe vom 11.11.2026: zwei), 0 = unbegrenzt.
     * Zwischen zwei Läufen liegt mindestens der eingestellte Abstand. Ausdrücklich angestoßene Auswertungen zählen nicht mit.
     */
    var auswertungProTag: Int get() = prefs.getInt("auswertung_pro_tag", 2).coerceIn(0, 12); set(v) = put { putInt("auswertung_pro_tag", v) }
    /** Erste Stunde des Tages für den ersten automatischen Lauf, wenn der Dienstplan keine Schlafzeit nennt (freier Tag). */
    var auswertungFrueheste: Int get() = prefs.getInt("auswertung_frueheste", 10).coerceIn(0, 23); set(v) = put { putInt("auswertung_frueheste", v) }
    /**
     * Startzeit des Rasters als HH:MM: Die automatischen Läufe liegen auf Startzeit + k × Abstand (18:00 und alle 12 Stunden
     * = 6 und 18 Uhr). Ohne gespeicherten Wert gilt die bisherige früheste Stunde.
     */
    var auswertungStart: String
        get() = prefs.getString("auswertung_start", null)?.takeIf { UHRZEIT_HHMM.matches(it) } ?: String.format(java.util.Locale.GERMAN, "%02d:00", auswertungFrueheste)
        set(v) { require(UHRZEIT_HHMM.matches(v)) { "Startzeit „$v“ ist keine Uhrzeit HH:MM." }; put { putString("auswertung_start", v) } }
    /** [auswertungStart] als Minuten seit Mitternacht (der Getter liefert immer eine gültige Uhrzeit). */
    val auswertungStartMinuten: Int get() = auswertungStart.let { it.substring(0, 2).toInt() * 60 + it.substring(3, 5).toInt() }

    // ---- Biomarker (in Jarvis integriert, früher Entropie Reductor) ----
    /** Quelle abrufen: whoop, oura, waage, training. Pausiert = nicht gefragt, keine Störungsmeldung. */
    fun bioQuelleAn(quelle: String): Boolean = prefs.getBoolean("bio_${quelle}_an", true)
    fun setzeBioQuelleAn(quelle: String, an: Boolean) = put { putBoolean("bio_${quelle}_an", an) }
    /** Beim Öffnen des Biomarker-Bereichs einmal frische Daten holen. */
    var bioAbrufBeimOeffnen: Boolean get() = prefs.getBoolean("bio_abruf_oeffnen", true); set(v) = put { putBoolean("bio_abruf_oeffnen", v) }
    /** Vor jeder Tagesauswertung erst alle Quellen abrufen. */
    var bioAbrufVorAuswertung: Boolean get() = prefs.getBoolean("bio_abruf_auswertung", true); set(v) = put { putBoolean("bio_abruf_auswertung", v) }
    /** Höchstens so lange (Sekunden) wartet die Tagesauswertung auf den Abruf; danach beginnt sie mit dem gekennzeichneten Stand. */
    var bioWartezeit: Int get() = prefs.getInt("bio_wartezeit", 150).coerceIn(30, 300); set(v) = put { putInt("bio_wartezeit", v) }
    /** Ist der neueste Whoop-Schlaf noch nicht fertig berechnet, innerhalb der Wartezeit noch einmal nachfragen. */
    var bioSchlafAbwarten: Boolean get() = prefs.getBoolean("bio_schlaf_abwarten", true); set(v) = put { putBoolean("bio_schlaf_abwarten", v) }
    /** Vergleichszeitraum der Auswertung in Tagen, wenn nichts anderes verlangt wird. */
    var bioVergleichTage: Int get() = prefs.getInt("bio_vergleich_tage", 30).coerceIn(7, 365); set(v) = put { putInt("bio_vergleich_tage", v) }
    /** Ab so vielen Tagen ohne neue Werte gilt Band oder Ring als nicht abgeglichen (Hinweis an Frank). */
    var bioVeraltetTage: Int get() = prefs.getInt("bio_veraltet_tage", 2).coerceIn(1, 14); set(v) = put { putInt("bio_veraltet_tage", v) }
    /** Messgrößen, die Jarvis nie abruft, nennt oder auswertet (Kennungen mit Komma; Vorgabe: Sauerstoffsättigung). */
    var bioAusgelassen: String get() = s("bio_ausgelassen", "spo2"); set(v) = put { putString("bio_ausgelassen", v) }
    val bioAusgelasseneMenge: Set<String> get() = bioAusgelassen.split(',', ';', ' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    /** Übernahme aus Entropie Reductor: 0 = noch nicht, sonst Zeitpunkt (ms) der abgeschlossenen Übernahme. */
    var bioUebernommenMs: Long get() = prefs.getLong("bio_uebernommen_ms", 0L); set(v) = put { putLong("bio_uebernommen_ms", v) }

    // ---- Sperre und Vorlesen ----
    /** App nur nach Fingerabdruck (oder Gerätesperre) öffnen. Das Plugin arbeitet unabhängig davon. */
    var appSperre: Boolean get() = prefs.getBoolean("app_sperre", true); set(v) = put { putBoolean("app_sperre", v) }
    /** Antworten vorlesen, wenn die Frage gesprochen wurde. */
    var antwortenVorlesen: Boolean get() = prefs.getBoolean("antworten_vorlesen", true); set(v) = put { putBoolean("antworten_vorlesen", v) }
    /** Die erste Antwort vorlesen, wenn die Frage mit dem Diktier-Mikrofon eingesprochen und dann von Hand gesendet wurde. */
    var diktatAntwortVorlesen: Boolean get() = prefs.getBoolean("diktat_antwort_vorlesen", true); set(v) = put { putBoolean("diktat_antwort_vorlesen", v) }
    /** Fertige Agenten-Ergebnisse von selbst vorlesen, als kurze Zusammenfassung (Vorlesefassung), nicht den ganzen Bericht. */
    var ergebnisseVorlesen: Boolean get() = prefs.getBoolean("ergebnisse_vorlesen", false); set(v) = put { putBoolean("ergebnisse_vorlesen", v) }

    // ---- Hey Jarvis ----
    /** Stille nach dem letzten Wort in ms, bis das Mikrofon schließt: Weckwort in der geöffneten App. */
    var stilleInAppMs: Int get() = prefs.getInt("weckwort_stille_app_ms", STILLE_STANDARD_MS).coerceIn(STILLE_MIN_MS, STILLE_MAX_MS); set(v) = put { putInt("weckwort_stille_app_ms", v) }
    /** Dasselbe für das Weckwort außerhalb der App (App im Hintergrund oder Bildschirm aus). */
    var stilleAussenMs: Int get() = prefs.getInt("weckwort_stille_aussen_ms", STILLE_STANDARD_MS).coerceIn(STILLE_MIN_MS, STILLE_AUSSEN_MAX_MS); set(v) = put { putInt("weckwort_stille_aussen_ms", v) }
    /** Im Gespräch nach dem Weckwort und im Live-Modus über die Mikrofone des Konferenz-Lautsprechers (Anker PowerConf) zuhören, wenn er verbunden ist. */
    var konferenzMikrofonAn: Boolean get() = prefs.getBoolean("konferenz_mikrofon_an", true); set(v) = put { putBoolean("konferenz_mikrofon_an", v) }
    /** Anker PowerConf zu Hause selbst verbinden und verbunden halten (siehe audio/AnkerVerbindung.kt); Vorgabe nur am Handy. */
    var ankerAutoVerbinden: Boolean get() = prefs.getBoolean("anker_auto_verbinden", !Geraet.istTablet); set(v) = put { putBoolean("anker_auto_verbinden", v) }
    /** Das Weckwort über die Mikrofone des Anker hören (Telefon-Profil), nach dem Treffer zurück ins Medien-Profil; Vorgabe nur am Handy. */
    /** Umkreis um Zuhause in Metern, in dem Jarvis den Anker verbindet (100 bis 1000). */
    var ankerRadius: Int get() = prefs.getInt("anker_radius", 150).coerceIn(100, 1000); set(v) = put { putInt("anker_radius", v.coerceIn(100, 1000)) }
    /** Verstärkung der Anker-Mikrofone fürs Weckwort (1- bis 8-fach), damit auch leise Rufe ankommen; Vorgabe Maximum. */
    var ankerVerstaerkung: Int get() = prefs.getInt("anker_verstaerkung", 8).coerceIn(1, 8); set(v) = put { putInt("anker_verstaerkung", v.coerceIn(1, 8)) }
    /** Verstärkung des eingebauten Mikrofons nur beim Lauschen aufs Weckwort (1 = normal, bis 8-fach, etwa für geflüsterte Rufe). */
    var handyVerstaerkung: Int get() = prefs.getInt("handy_verstaerkung", 1).coerceIn(1, 8); set(v) = put { putInt("handy_verstaerkung", v.coerceIn(1, 8)) }
    var ankerWeckwort: Boolean get() = prefs.getBoolean("anker_weckwort", !Geraet.istTablet); set(v) = put { putBoolean("anker_weckwort", v) }
    var claudeWeckwort: Boolean get() = prefs.getBoolean("claude_weckwort", false); set(v) = put { putBoolean("claude_weckwort", v) }
    /** Auch bei Sprachsteuerung, Wiederherstellung und Wechsel zur gespeicherten Phrase hat Jarvis Vorrang. */
    /** Das selbst festgelegte Claude-Weckwort (Einstellungen → Claude), englisch ausgesprochen, erkannt wie Jarvis' eigene Phrase. */
    var claudePhrase: String get() = s("claude_phrase", CLAUDE_PHRASE_STANDARD); set(v) = put { putString("claude_phrase", v) }
    /** Für Texte: die Vorgabe als „Hey Claude“, eine eigene Phrase so, wie sie eingestellt ist. */
    val claudeWort: String get() = claudePhrase.let { if (it == CLAUDE_PHRASE_STANDARD) "Hey Claude" else it }
    /** Jarvis nutzt dieselbe Phrase: Dann bleibt das Claude-Weckwort aus (sonst startete ein Ruf beide). */
    val claudeKonflikt: Boolean get() = weckwortAn && (de.frank.jarvis.weckwort.PhrasenTokens.ueberschneidet(claudePhrase, weckwortArt, weckwortPhrase) ||
        (weckwortArt == "phrase" && claudePhrase == CLAUDE_PHRASE_STANDARD && de.frank.jarvis.weckwort.PhrasenTokens.normiert(weckwortPhrase) == "HEY CLOUD"))
    val claudeAktiviert: Boolean get() = claudeWeckwort && !claudeKonflikt
    val weckdienstAn: Boolean get() = weckwortAn || claudeWeckwort
    /** Dauerhaft auf „Hey Jarvis“ lauschen, auch bei gesperrtem Handy. */
    var weckwortAn: Boolean get() = prefs.getBoolean("weckwort_an", !Geraet.istTablet); set(v) = put { putBoolean("weckwort_an", v) }
    /** niedrig | normal | hoch | sehr_hoch: wie leicht „Hey Jarvis“ anspringt und wie großzügig die Stimmerkennung urteilt. */
    var weckwortEmpfindlichkeit: String get() = s("weckwort_empfindlichkeit", "normal"); set(v) = put { putString("weckwort_empfindlichkeit", v) }
    /** Ab diesem Wert (0 bis 1) gilt „Hey Jarvis“ als erkannt. */
    val weckwortSchwelle: Float get() = when (weckwortEmpfindlichkeit) { "niedrig" -> 0.7f; "hoch" -> 0.3f; "sehr_hoch" -> 0.2f; else -> 0.5f }
    /** So viel tiefer liegt die Schwelle der Stimmerkennung je Empfindlichkeit (Stimmprofil.schwellenAbzug). */
    val weckwortStimmAbzug: Float get() = stimmAbzug(weckwortEmpfindlichkeit)
    /** Eigene Empfindlichkeit des Claude-Weckworts, dieselben Stufen; solange Frank dort keine wählt, gilt die von Jarvis. */
    var claudeEmpfindlichkeit: String get() = s("claude_empfindlichkeit", weckwortEmpfindlichkeit); set(v) = put { putString("claude_empfindlichkeit", v) }
    val claudeStimmAbzug: Float get() = stimmAbzug(claudeEmpfindlichkeit)
    private fun stimmAbzug(stufe: String): Float = when (stufe) { "niedrig" -> 0f; "hoch" -> 0.07f; "sehr_hoch" -> 0.10f; else -> 0.03f }
    /** jarvis = „Hey Jarvis“ (openWakeWord) | phrase = eigene Phrase (sherpa-onnx, englische Lautung). */
    var weckwortArt: String get() = s("weckwort_art", "jarvis"); set(v) = put { putString("weckwort_art", v) }
    /** Die eigene Weckwort-Phrase in Großbuchstaben, z. B. „OKAY COMPUTER JARVIS“. */
    var weckwortPhrase: String get() = s("weckwort_phrase", "OKAY COMPUTER JARVIS"); set(v) = put { putString("weckwort_phrase", v) }

    /** system (Name aus alter Zeit, heißt Automatisch: dunkel von Sonnenuntergang bis Beginn der Morgendämmerung in Berlin) | hell | dunkel */
    var modus: String get() = s("modus", "system"); set(v) = put { putString("modus", v) }
    /** Wie viel Wischen die Gesprächsleiste zum Öffnen braucht: 0 = leicht (kurzer Wisch), 100 = schwer (langer Wisch). */
    var leistenWischen: Int get() = prefs.getInt("leiste_wischen", 35).coerceIn(0, 100); set(v) = put { putInt("leiste_wischen", v.coerceIn(0, 100)) }
    /** Von Frank per Ziehen gewählte Reihenfolge der Startbildschirm-Bereiche; neue Bereiche hängen sich hinten an. */
    var startReihenfolge: List<String>
        get() {
            val gespeichert = (prefs.getString("start_reihenfolge", null)?.split(',') ?: emptyList()).filter { it in START_BEREICHE }
            // Raumklima (ab 1.8.649) kommt in einer schon gespeicherten Reihenfolge direkt über die Solarbatterie (Franks Wunsch), nicht ans Ende.
            val mitRaumklima = if ("raumklima" in gespeichert) gespeichert else gespeichert.flatMap { if (it == "victron") listOf("raumklima", it) else listOf(it) }
            // Schlafzimmerlampe (Govee, ab 02.12.2026) kommt direkt unter das LED-Licht.
            val mitGovee = if ("govee" in mitRaumklima) mitRaumklima else mitRaumklima.flatMap { if (it == "licht") listOf(it, "govee") else listOf(it) }
            return (mitGovee + START_BEREICHE).distinct()
        }
        set(v) = put { putString("start_reihenfolge", (v.filter { it in START_BEREICHE } + START_BEREICHE).distinct().joinToString(",")) }
    /** Von Frank per Drag-and-drop gewählte Reihenfolge der Werkzeuge im Reiter „Tools“; neue Werkzeuge hängen sich hinten an. */
    var toolsReihenfolge: List<String>
        get() {
            val gespeichert = (prefs.getString("tools_reihenfolge", null)?.split(',') ?: emptyList()).filter { it in TOOLS_REIHENFOLGE }
            return (gespeichert + TOOLS_REIHENFOLGE).distinct()
        }
        set(v) = put { putString("tools_reihenfolge", (v.filter { it in TOOLS_REIHENFOLGE } + TOOLS_REIHENFOLGE).distinct().joinToString(",")) }
    // ---- Programmieren am Rechner ----
    /**
     * Reihenfolge der Rechner für Programmieraufträge („mac“, „windows“, „power“, „server“): Der erste hat Vorrang, Standard Mac (Franks Wahl vom 25.10.2026).
     * Eine Reihenfolge von vor dem Power-PC (19.11.2026) bekommt ihn direkt hinter den Windows-PC, nicht ans Ende hinter den Server.
     */
    var rechnerReihenfolge: List<String>
        get() {
            val gespeichert = (prefs.getString("rechner_reihenfolge", null)?.split(',') ?: emptyList()).filter { it in RECHNER }.distinct()
            // Der Setter speichert immer alle Rechner, eine alte Reihenfolge enthält also windows; fehlt es doch, hängt RECHNER power hinten an.
            val windows = gespeichert.indexOf("windows")
            val mitPower = if ("power" in gespeichert || windows < 0) gespeichert else gespeichert.toMutableList().apply { add(windows + 1, "power") }
            return (mitPower + RECHNER).distinct()
        }
        set(v) = put { putString("rechner_reihenfolge", (v.filter { it in RECHNER } + RECHNER).distinct().joinToString(",")) }
    /** Für alte Relays (ohne Feld reihenfolge): Mac oder Windows-PC zuerst, je nachdem, wer von beiden weiter oben steht. */
    val macZuerst: Boolean get() = rechnerReihenfolge.first { it == "mac" || it == "windows" } == "mac"
    /** Wo der Hostinger-Server in der Reihenfolge steht, für alte Relays: zuerst, mitte oder zuletzt (unter Mac und Windows-PC, ohne Power-PC gezählt). */
    val serverPlatz: String get() = when (rechnerReihenfolge.filter { it != "power" }.indexOf("server")) { 0 -> "zuerst"; 1 -> "mitte"; else -> "zuletzt" }
    // ---- Timer ----
    /** true = ein abgelaufener Timer klingelt wie ein Wecker, bis Frank ihn ausschaltet; false = kurze Meldung mit Ton. */
    var timerWecker: Boolean get() = prefs.getBoolean("timer_wecker", true); set(v) = put { putBoolean("timer_wecker", v) }
    var timerVibration: Boolean get() = prefs.getBoolean("timer_vibration", true); set(v) = put { putBoolean("timer_vibration", v) }
    /** Lautstärke des Wecktons in Prozent der Wecker-Lautstärke des Handys. */
    var timerLautstaerke: Int get() = prefs.getInt("timer_lautstaerke", 100).coerceIn(10, 100); set(v) = put { putInt("timer_lautstaerke", v.coerceIn(10, 100)) }
    /** Höchstens so viele Minuten klingeln, danach bleibt eine stille Meldung; 0 = bis zum Ausschalten. */
    var timerKlingelMax: Int get() = prefs.getInt("timer_klingel_max", 0).coerceIn(0, 60); set(v) = put { putInt("timer_klingel_max", v.coerceIn(0, 60)) }
    /** Minuten für „Schlummern“ in der Meldung. */
    var timerSchlummern: Int get() = prefs.getInt("timer_schlummern", 5).coerceIn(1, 30); set(v) = put { putInt("timer_schlummern", v.coerceIn(1, 30)) }

    // ---- Benachrichtigungen (je Meldungsart über meldung/Meldungen.kt) ----
    fun wahr(key: String, def: Boolean) = prefs.getBoolean(key, def)
    fun setzeWahr(key: String, v: Boolean) = put { putBoolean(key, v) }
    fun ganz(key: String, def: Int) = prefs.getInt(key, def)
    fun setzeGanz(key: String, v: Int) = put { putInt(key, v) }
    fun komma(key: String, def: Float) = prefs.getFloat(key, def)
    fun setzeKomma(key: String, v: Float) = put { putFloat(key, v) }
    fun wort(key: String, def: String) = s(key, def)
    fun setzeWort(key: String, v: String) = put { putString(key, v) }
    /** Ruhezeit: Ergebnis-Meldungen und Update-Ansagen kommen dann lautlos, ohne Vorlesen und Wecker. */
    var meldungRuheAn: Boolean get() = prefs.getBoolean("meldung_ruhe_an", false); set(v) = put { putBoolean("meldung_ruhe_an", v) }
    var meldungRuheVon: String get() = s("meldung_ruhe_von", "21:00"); set(v) = put { putString("meldung_ruhe_von", v) }
    /** Um diese Uhrzeit meldet sich eine Erinnerung, die nur ein Datum hat; steht beim Anlegen fest in der Erinnerung, damit alle Geräte gleich rechnen. */
    var erinnerungOhneUhrzeit: String get() = s("erinnerung_ohne_uhrzeit", "10:00"); set(v) { put { putString("erinnerung_ohne_uhrzeit", v); putLong("erinnerung_ohne_uhrzeit_zeit", System.currentTimeMillis()) }; de.frank.jarvis.ablage.AblageSync.anstossen() }
    /** Wann sie zuletzt geändert wurde; 0 = nie, dann gibt es nichts abzugleichen. */
    val erinnerungOhneUhrzeitZeit: Long get() = prefs.getLong("erinnerung_ohne_uhrzeit_zeit", 0L)
    fun erinnerungOhneUhrzeitFern(wert: String, zeit: Long) = put { putString("erinnerung_ohne_uhrzeit", wert); putLong("erinnerung_ohne_uhrzeit_zeit", zeit) }
    var meldungRuheBis: String get() = s("meldung_ruhe_bis", "06:00"); set(v) = put { putString("meldung_ruhe_bis", v) }
    /** Auf dem Sperrbildschirm nur „Jarvis“ zeigen, nicht den Inhalt. */
    var meldungInhaltVerbergen: Boolean get() = prefs.getBoolean("meldung_inhalt_verbergen", false); set(v) = put { putBoolean("meldung_inhalt_verbergen", v) }

    /** Farbdesign: blau (Jarvis) oder gold (wie Geniale Ideen); hell oder dunkel regelt [modus]. */
    var design: String get() = s("design", "blau"); set(v) = put { putString("design", v) }
    /** Antwortdesign im Chat (Reiter UI): „klassisch“ (Text wie bisher, Vorgabe) oder „dynamisch“ (Google A2UI, Layout vom Gestalter nach der Antwort). */
    var antwortDesign: String get() = s("antwort_design", "klassisch"); set(v) = put { putString("antwort_design", v) }
    val dynamischesDesign: Boolean get() = antwortDesign == "dynamisch"
    /** Ansicht der Ablage wie im Windows-Explorer: gross, mittel, klein (Kacheln), details oder liste. */
    var ablageAnsicht: String get() = s("ablage_ansicht", "mittel"); set(v) = put { putString("ablage_ansicht", v) }
    /** Sortierung der Ablage: neueste, aelteste, name, groesse oder quelle. */
    var ablageSortierung: String get() = s("ablage_sortierung", "neueste"); set(v) = put { putString("ablage_sortierung", v) }
    /** Regler des Atemgeräuschs in den Atemübungen, 0–100 (0 = aus, 50 = leises Nebengeräusch, 100 = so laut wie die Stimme). */
    var atemGeraeuschLautstaerke: Int get() = prefs.getInt("atem_geraeusch_regler", 50).coerceIn(0, 100); set(v) = put { putInt("atem_geraeusch_regler", v.coerceIn(0, 100)) }
    /** Pause in Sekunden nach dem Vorlesen eines Satzes im Bereich „Mentalität“ (3 bis 30, Standard 5). */
    var mentalitaetPauseSekunden: Int
        get() = prefs.getInt("mentalitaet_pause_sekunden", de.frank.jarvis.mentalitaet.STANDARD_PAUSE_SEKUNDEN)
            .coerceIn(de.frank.jarvis.mentalitaet.MIN_PAUSE_SEKUNDEN, de.frank.jarvis.mentalitaet.MAX_PAUSE_SEKUNDEN)
        set(v) = put {
            putInt(
                "mentalitaet_pause_sekunden",
                v.coerceIn(de.frank.jarvis.mentalitaet.MIN_PAUSE_SEKUNDEN, de.frank.jarvis.mentalitaet.MAX_PAUSE_SEKUNDEN),
            )
        }
    /** Vorleselautstärke nur für das Vorlesen bei „Mentalität“ (0 bis 100 Prozent, Standard 50); nicht System- oder andere Ansagen. */
    var mentalitaetLautstaerke: Int
        get() = prefs.getInt("mentalitaet_lautstaerke", de.frank.jarvis.mentalitaet.STANDARD_MENTAL_LAUTSTAERKE).coerceIn(0, 100)
        set(v) = put { putInt("mentalitaet_lautstaerke", v.coerceIn(0, 100)) }
    /** Sleep-Timer für das Vorlesen bei „Mentalität“: beendet die Endlosschleife nach [mentalitaetSleepMinuten] ab Vorlesestart. */
    var mentalitaetSleepTimer: Boolean get() = prefs.getBoolean("mentalitaet_sleep_timer", false); set(v) = put { putBoolean("mentalitaet_sleep_timer", v) }
    /** Dauer des Sleep-Timers in Minuten (1 bis 120, Standard 30). */
    var mentalitaetSleepMinuten: Int
        get() = prefs.getInt("mentalitaet_sleep_minuten", de.frank.jarvis.mentalitaet.STANDARD_SLEEP_MINUTEN)
            .coerceIn(de.frank.jarvis.mentalitaet.MIN_SLEEP_MINUTEN, de.frank.jarvis.mentalitaet.MAX_SLEEP_MINUTEN)
        set(v) = put {
            putInt(
                "mentalitaet_sleep_minuten",
                v.coerceIn(de.frank.jarvis.mentalitaet.MIN_SLEEP_MINUTEN, de.frank.jarvis.mentalitaet.MAX_SLEEP_MINUTEN),
            )
        }
    /** Reihenfolge der Jarvis-Versionen beim Sortieren nach Quelle, zum Beispiel „handy,mac,windows“. */
    var ablageQuellen: String get() = s("ablage_quellen", "handy,mac,windows"); set(v) = put { putString("ablage_quellen", v) }
    /** Prompts nach Quelle sortiert statt in der eigenen, gezogenen Reihenfolge. */
    var promptsNachQuelle: Boolean get() = prefs.getBoolean("prompts_nach_quelle", false); set(v) = put { putBoolean("prompts_nach_quelle", v) }

    companion object {
        const val CLAUDE_PHRASE_STANDARD = "HEY CLAUDE"
        const val STILLE_STANDARD_MS = 4_000
        const val STILLE_MIN_MS = 1_000
        const val STILLE_MAX_MS = 15_000
        const val STILLE_AUSSEN_MAX_MS = 120_000
        /**
         * Sekunden aus Text („2,5“, „2.5 Sekunden“, „2 Minuten“, „Maximum“) in ms, auf eine Kommastelle gerundet. null bei allem
         * anderen und über [maxMs]: „2 Minuten“ darf in der App nie still 2 Sekunden werden.
         */
        fun stilleMsAus(text: String, maxMs: Int = STILLE_MAX_MS): Int? {
            val t = text.trim().lowercase(java.util.Locale.GERMAN)
            when (t) { "maximal", "maximum", "max", "voll" -> return maxMs; "minimal", "minimum", "min" -> return STILLE_MIN_MS }
            val gemischt = Regex("(\\d+)\\s*(?:min\\.?|minuten?)\\s*(?:und\\s*)?(\\d+(?:[.,]\\d+)?)\\s*(?:s|sek\\.?|sekunden?)?").matchEntire(t)?.groupValues
            val sekunden = if (gemischt != null) {
                gemischt[1].toInt() * 60 + (gemischt[2].replace(',', '.').toDoubleOrNull() ?: return null)
            } else {
                val treffer = Regex("(\\d+(?:[.,]\\d+)?)\\s*(s|sek\\.?|sekunden?|min\\.?|minuten?)?").matchEntire(t)?.groupValues ?: return null
                val zahl = treffer[1].replace(',', '.').toDoubleOrNull() ?: return null
                if (treffer[2].startsWith("min")) zahl * 60 else zahl
            }
            if (sekunden > maxMs / 1_000.0 + 0.05) return null
            return (Math.round(sekunden * 10) * 100).toInt().takeIf { it in STILLE_MIN_MS..maxMs }
        }
        /** Die Rasten des Reglers: bis 15 s in halben Sekunden (4,5 bleibt treffbar), bis 30 s in ganzen, darüber in fünfen. */
        fun stilleStufen(maxMs: Int): List<Int> =
            ((1_000..15_000 step 500) + (16_000..30_000 step 1_000) + (35_000..STILLE_AUSSEN_MAX_MS step 5_000)).filter { it <= maxMs }
        /** Knapp unter den 10 Minuten, die der Aufnahmepuffer von MicRecorder fasst. */
        private const val FRAGE_HOECHST_MS = 590_000L
        /** Höchstdauer einer Frage: das Fünffache der Stillezeit, damit die Nachdenkpause nicht abgeschnitten wird; bis 24 s bleiben es 2 Minuten. */
        fun frageHoechstMs(stilleMs: Int): Long = (stilleMs * 5L).coerceIn(120_000L, FRAGE_HOECHST_MS)
        /**
         * Nimmt die Schlusspause aus der Aufnahme, wenn sie länger als die Stillezeit der App war: Sie würde sonst mit transkribiert
         * (Parakeet stückelt und verstärkt sie). [schlussMs] ist die Zeit seit dem letzten Wort; ein kurzer Rand bleibt stehen.
         */
        fun ohneSchlussstille(wav: ByteArray?, schlussMs: Long): ByteArray? {
            if (wav == null || wav.size <= 44 || schlussMs <= STILLE_MAX_MS) return wav
            val kopf = java.nio.ByteBuffer.wrap(wav).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val weg = (schlussMs - 1_500L) * kopf.getInt(24) / 1_000L * 2L
            val laenge = (wav.size - 44 - weg).coerceAtLeast(0L).toInt().let { it - it % 2 }
            val ergebnis = wav.copyOf(44 + laenge)
            java.nio.ByteBuffer.wrap(ergebnis).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(4, ergebnis.size - 8).putInt(40, laenge)
            return ergebnis
        }
        /** „2,5“ oder „2“: die Sekunden als Zahl, mit Komma nur, wenn nötig. */
        fun stilleZahl(ms: Int): String = if (ms % 1_000 == 0) "${ms / 1_000}" else "${ms / 1_000},${ms % 1_000 / 100}"
        fun stilleText(ms: Int): String = stilleZahl(ms) + if (ms == 1_000) " Sekunde" else " Sekunden"
        /** [stilleText], ab einer Minute zusätzlich in Minuten: „90 Sekunden (1 Min. 30 s)“. */
        fun stilleAnzeige(ms: Int): String = when {
            ms < 60_000 -> stilleText(ms)
            ms % 60_000 == 0 -> stilleText(ms) + " (" + ms / 60_000 + if (ms == 60_000) " Minute)" else " Minuten)"
            else -> stilleText(ms) + " (" + ms / 60_000 + " Min. " + stilleZahl(ms % 60_000) + " s)"
        }
        const val NAME = "jarvis_secure_prefs"
        const val AUSWERTUNG_KURZ = "kurz"
        const val AUSWERTUNG_NORMAL = "normal"
        const val AUSWERTUNG_GRUENDLICH = "gruendlich"
        /** Die Ausführlichkeitsprofile der Tagesauswertung in der Reihenfolge der Auswahl: Kennung, Name, Beschreibung. */
        val AUSWERTUNG_PROFILE = listOf(
            Triple(AUSWERTUNG_KURZ, "Kurz", "Schneller Überblick mit allen Warnungen, etwa ein Viertel der gründlichen Fassung, vorgelesen rund anderthalb Minuten."),
            Triple(AUSWERTUNG_NORMAL, "Normal", "Dieselben Informationen sprachlich verdichtet, etwa halb so lang wie gründlich, vorgelesen rund drei Minuten."),
            Triple(AUSWERTUNG_GRUENDLICH, "Gründlich", "Die ausführliche Fassung wie bisher, vorgelesen rund sechs bis sieben Minuten."),
        )
        fun auswertungProfilName(id: String): String = AUSWERTUNG_PROFILE.firstOrNull { it.first == id }?.second ?: "Gründlich"
        /** Wählbare Schrittlimits pro Anfrage; 0 = unbegrenzt. */
        val SCHRITTLIMITS = (10..100 step 10).toList() + 0
        const val STANDARD_SCHRITTLIMIT = 10
        /** So heißt ein Schrittlimit in Oberfläche und Sprachantworten. */
        fun schrittlimitLabel(n: Int): String = if (n == 0) "Unbegrenzt" else "$n Schritte"
        val TOKENLIMITS = (50_000..500_000 step 50_000).toList()
        const val STANDARD_TOKENLIMIT = 150_000
        /** So heißt ein Tokenlimit in Oberfläche und Sprachantworten. */
        fun tokenlimitLabel(n: Int): String = tokenText(n) + " Token"
        /** Eine Tokenzahl mit deutschem Tausenderpunkt; überall dieselbe Schreibweise. */
        fun tokenText(n: Int): String = String.format(java.util.Locale.GERMANY, "%,d", n)
        private const val TAG = "JarvisEinstellungen"
        /** Die Schlüssel, die zugang.json setzen darf (siehe zugangPruefen). */
        private val ZUGANG = listOf("server_token", "routine_token", "such_schluessel", "maps_schluessel", "drive_client_secret", "server_host")
        /** Schlüssel, die nie unverschlüsselt abgelegt werden dürfen. */
        internal val GEHEIM = listOf(
            "geheimnis", "server_token", "mail_passwort", "github_token", "such_schluessel", "drive_client_id", "drive_client_secret",
            "maps_schluessel", "maps_schluessel_bau", "routine_token",
        )
        /** Der eigene Jarvis-Relay (öffentlich bekannte Adresse, siehe README). Der Schlüssel bleibt geheim. */
        const val STANDARD_SERVER = "srv1774016.hstgr.cloud"
        /** Auslöse-Adresse der Routine „Jarvis: Programmieren“ (claude.ai/code/routines). Kein Geheimnis; ohne Token wirkungslos. */
        const val STANDARD_ROUTINE = "https://api.anthropic.com/v1/claude_code/routines/trig_01HkrhPAiYAJ7msGLn5UUcyo/fire"
        @Volatile private var instanz: Einstellungen? = null
        /** Die Instanz, falls schon angelegt (für Stellen ohne Context wie den Tunnel). */
        /** Wie gut ein Eintrag aus dem Langzeitgedächtnis zur Frage passen muss: Kennung (auch für den Server) und Anzeige. */
        val CORTEX_STRENGE = listOf("streng" to "Streng", "normal" to "Normal", "grosszuegig" to "Großzügig")
        fun vorhanden(): Einstellungen? = instanz
        fun get(context: Context): Einstellungen = instanz ?: synchronized(this) {
            instanz ?: Einstellungen(context).also { instanz = it }
        }
    }
}
