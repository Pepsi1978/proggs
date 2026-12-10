package de.frank.jarvis.bio

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * Regeln der Waage (Zepp), ohne Android, damit sie Unit-Tests direkt prüfen (2026-12-05).
 *
 * Frank wiegt sich nur etwa einmal im Monat, oft seltener. Darum gilt für die Waage anders als für Whoop und Oura:
 *  - Ein geglückter Abruf ohne neue Messung ist nie eine Störung, egal wie alt die letzte Messung ist. Es gibt keine
 *    Alters-Warnung, nur das tatsächliche Messdatum.
 *  - Eine Störung ist nur, was technisch scheitert: Zepp fehlt, antwortet nicht, liefert eine Fehlerantwort oder Unbrauchbares.
 *    Vorübergehende Fehlantworten („Schnittstelle nicht bereit“) werden vorher kurz wiederholt ([wiederholbar]).
 *  - „callTool was null“ (2026-12-10): Zepp hat seinen internen Export-Client abgebaut (nach einem Abmelde-Ereignis wie einer
 *    abgelaufenen Anmeldung, oder Zepp wurde nur im Hintergrund gestartet). Er kommt erst wieder, wenn Zepp selbst geöffnet wird;
 *    Warten und Wiederholen helfen nicht (am Gerät gemessen: 50 s ohne Besserung, nach dem Öffnen sofort bereit). Darum
 *    [Antwort.Fehler.zeppOeffnen]: Jarvis öffnet Zepp einmal kurz und fragt dann neu ([oeffnenErlaubt]).
 */
object WaagenRegeln {

    /** Ergebnis einer Zepp-Antwort. */
    sealed class Antwort {
        /** Letzte Körpermessung mit ihrem Datum und den gültigen Werten (Kennung ohne Präfix → Wert). */
        data class Messung(val datum: LocalDate, val werte: Map<String, Double>) : Antwort()

        /** Zepp hat sauber geantwortet, kennt aber noch keine Körpermessung: kein Fehler. */
        object OhneMessung : Antwort()

        /**
         * Technischer Fehler. [wiederholbar] = kann beim nächsten Versuch von selbst weg sein. [zeppGrund] = Zepps eigene Angabe, gekürzt.
         * [zeppOeffnen] = Zepps Export-Client fehlt, nur Öffnen hilft. [frischGestartet] = kann direkt nach dem Öffnen von Zepp noch
         * vorläufig sein (Profil noch nicht geladen), dort also weiter abwarten.
         */
        data class Fehler(
            val text: String,
            val wiederholbar: Boolean,
            val zeppGrund: String? = null,
            val zeppOeffnen: Boolean = false,
            val frischGestartet: Boolean = false,
        ) : Antwort()
    }

    const val ZEITLIMIT_MS = 20_000L
    /** Wartezeit vor dem 2. und 3. Versuch. Alles zusammen bleibt unter dem Quellenlimit des Abgleichs (75 s). */
    val WARTEN_VOR_VERSUCH_MS = listOf(3_000L, 6_000L)
    val VERSUCHE = WARTEN_VOR_VERSUCH_MS.size + 1

    /** Nach dem Öffnen von Zepp: so lange (und in diesem Takt) neu fragen, bis Zepps Export-Client wieder steht. */
    const val NACH_OEFFNEN_FRIST_MS = 15_000L
    const val NACH_OEFFNEN_TAKT_MS = 1_000L

    /** Zepps eigener Text, wenn sein Export-Client fehlt (Zepp 10.11.2, McpBroadcastReceiver). */
    private const val CLIENT_FEHLT = "callTool was null"

    const val METRIC_WEIGHT = "weight"
    const val METRIC_BODY_FAT = "body_fat"
    const val METRIC_LEAN = "lean_body_mass"
    const val METRIC_WATER = "body_water"
    const val METRIC_BONE = "bone_mass"
    const val METRIC_MUSCLE = "muscle_mass"
    const val METRIC_SKELETAL_MUSCLE = "skeletal_muscle_mass"
    const val METRIC_VISCERAL_FAT = "visceral_fat"
    const val METRIC_PROTEIN = "protein_percent"
    const val METRIC_WATER_PERCENT = "body_water_percent"

    /**
     * Prüft die Antwort von Zepps Export-Schnittstelle. Loggt nie die Profilantwort (enthält weitere Gesundheitsdaten).
     * [hatSchonMessungen] = Jarvis hat schon Körperwerte aus Zepp. Meldet Zepp dann plötzlich gar keine Messung mehr (abgemeldet,
     * anderes Konto, Waage entkoppelt), ist das eine Störung und kein „ohne neue Messung“.
     */
    fun auswerten(reply: String?, requestId: String, heute: LocalDate, hatSchonMessungen: Boolean = false): Antwort {
        if (reply.isNullOrBlank()) return Antwort.Fehler("Zepp antwortet nicht. Zepp öffnen und erneut aktualisieren.", wiederholbar = true)
        val response = runCatching { org.json.JSONObject(reply) }.getOrNull()
            ?: return Antwort.Fehler("Zepp ist noch nicht bereit. Zepp öffnen und erneut aktualisieren.", wiederholbar = true)
        if (response.optString("id") != requestId || response.optString("jsonrpc") != "2.0") {
            return Antwort.Fehler("Zepp hat keine passende Exportantwort geliefert. Zepp öffnen und erneut aktualisieren.", wiederholbar = true)
        }
        response.optJSONObject("error")?.let { e ->
            val code = e.optInt("code", 0)
            // Zepps Text nur gesäubert und kurz: Er landet in Benachrichtigung, Reparaturauftrag und Modellkontext.
            val meldung = e.optString("message").replace(Regex("[^\\p{L}\\p{N} .,:_-]"), " ").replace(Regex("\\s+"), " ").trim().take(60)
            val grund = listOfNotNull(code.takeIf { it != 0 }?.toString(), meldung.ifBlank { null }).joinToString(" ").ifBlank { null }
            // Export-Client abgebaut: nur Öffnen von Zepp hilft, kein Warten. Text bleibt wie bisher, Zusatz in [zeppOeffnen].
            if (CLIENT_FEHLT in e.optString("message")) {
                return Antwort.Fehler("Die Zepp-Schnittstelle ist nicht bereit. Zepp öffnen und erneut aktualisieren.", wiederholbar = false, zeppGrund = grund, zeppOeffnen = true)
            }
            // Methode oder Parameter unbekannt (etwa nach einem Zepp-Update): dauerhaft, Wiederholen und Zepp-Öffnen helfen nicht.
            if (code == -32601 || code == -32602) {
                return Antwort.Fehler("Zepp kennt die Export-Abfrage nicht (mehr), vermutlich nach einem Zepp-Update. Jarvis muss angepasst werden.", wiederholbar = false, zeppGrund = grund)
            }
            return Antwort.Fehler("Die Zepp-Schnittstelle ist nicht bereit. Zepp öffnen und erneut aktualisieren.", wiederholbar = true, zeppGrund = grund)
        }
        val result = response.optJSONObject("result")
        if (result == null || result.optBoolean("isError")) return Antwort.Fehler("Zepp hat den Körperdaten-Export abgelehnt.", wiederholbar = false)
        val text = result.optJSONArray("content")?.optJSONObject(0)?.optString("text")
        if (text.isNullOrBlank()) return Antwort.Fehler("Zepp hat keine Körperdaten geliefert.", wiederholbar = true)
        val profil = runCatching { org.json.JSONObject(text) }.getOrNull()
            ?: return Antwort.Fehler("Zepp hat unlesbare Körperdaten geliefert.", wiederholbar = true)
        // Noch nie gewogen: sauberer Abruf ohne Messung, kein Fehler. Waren schon Messungen da, ist Zepp abgemeldet oder entkoppelt.
        val body = profil.optJSONObject("lastBodyMeasurement") ?: return if (hatSchonMessungen) {
            Antwort.Fehler("Zepp meldet keine Körpermessung mehr. In Zepp prüfen, ob du angemeldet und die Waage gekoppelt ist.", wiederholbar = false, frischGestartet = true)
        } else {
            Antwort.OhneMessung
        }
        val datum = runCatching { LocalDate.parse(body.optString("date")) }.getOrNull()
            ?: return Antwort.Fehler("Der Zepp-Messung fehlt ein gültiges Datum.", wiederholbar = false)
        if (datum.isAfter(heute.plusDays(1))) return Antwort.Fehler("Das Zepp-Messdatum liegt in der Zukunft.", wiederholbar = false)
        val werte = linkedMapOf<String, Double>()
        fun read(field: String, key: String, range: ClosedFloatingPointRange<Double>, mass: Boolean = false): Double? {
            val value = zahl(body.opt(field), mass)?.takeIf { it.isFinite() && it in range }
            if (value != null) werte[key] = value
            return value
        }
        val weight = read("weight", METRIC_WEIGHT, 1.0..700.0, mass = true)
            ?: return Antwort.Fehler("Zepp hat kein gültiges Messgewicht geliefert.", wiederholbar = false)
        val lean = read("leanBodyMass", METRIC_LEAN, 0.1..weight, mass = true)
        if (lean != null) werte[METRIC_BODY_FAT] = kotlin.math.round((1.0 - lean / weight) * 1000.0) / 10.0
        read("muscle", METRIC_MUSCLE, 0.1..weight, mass = true)
        read("skeletalMuscle", METRIC_SKELETAL_MUSCLE, 0.1..weight, mass = true)
        read("boneMass", METRIC_BONE, 0.1..weight, mass = true)
        read("visceralFat", METRIC_VISCERAL_FAT, 0.0..100.0)
        read("proteinRate", METRIC_PROTEIN, 0.0..100.0)
        read("moisture", METRIC_WATER_PERCENT, 0.0..100.0)?.let { werte[METRIC_WATER] = kotlin.math.round(weight * it) / 100.0 }
        return Antwort.Messung(datum, werte)
    }

    /**
     * Noch ein Versuch? Nein = echte technische Störung, die gemeldet wird. Nach einer Zeitüberschreitung nie: sonst hielte eine
     * hängende Zepp den ganzen Abgleich (und Whoop/Oura) bis zu einer Minute fest. Nur schnelle Fehlantworten werden wiederholt.
     */
    fun nochmal(fehler: Antwort.Fehler, versuch: Int, zeitUeberschritten: Boolean = false): Boolean =
        fehler.wiederholbar && !zeitUeberschritten && versuch < VERSUCHE

    /** Nach einem vergeblichen Öffnen öffnet Jarvis Zepp so lange nicht wieder von selbst (etwa bei abgelaufener Zepp-Anmeldung). */
    const val VERGEBLICH_PAUSE_MS = 6 * 60 * 60_000L

    /** Lage auf dem Gerät, wenn Jarvis Zepp öffnen will. */
    data class Lage(
        val gespraech: Boolean,
        val telefonat: Boolean,
        /** Bildschirm aus: niemand sieht Zepp kurz aufgehen (am Gerät geprüft: Zepp baut den Client auch dann auf). */
        val bildschirmAus: Boolean,
        /** Bildschirm an, aber gesperrt: Zepp liefe hinter der Sperre und Frank sähe beim Entsperren eine fremde App. */
        val gesperrt: Boolean,
        val jarvisVorn: Boolean,
        /** Jarvis im geteilten Bildschirm oder als Pop-up: Zepp ersetzte die andere Hälfte. */
        val geteilt: Boolean,
        /** Darf Jarvis aus dem Hintergrund eine App starten (Overlay-Recht oder Bedienungshilfe)? Sonst blockt Android still. */
        val startErlaubt: Boolean,
    )

    /**
     * Darf Jarvis Zepp jetzt kurz öffnen, um den Export-Client wieder aufzubauen? Nur einmal je Abruf, nie während eines Gesprächs
     * (Live- oder Gesprächsmodus, Sprachaufnahme) oder Telefonats (der Sprachmodus hat Vorrang, Franks Regel) und nie über eine
     * andere App, die Frank gerade nutzt: nur bei ausgeschaltetem Bildschirm oder wenn Jarvis allein vorn ist. Nach einem
     * vergeblichen Öffnen ([zuletztVergeblichMs]) für [VERGEBLICH_PAUSE_MS] nicht wieder. null = ja, sonst der Grund.
     */
    fun oeffnenErlaubt(schonGeoeffnet: Boolean, lage: Lage, zuletztVergeblichMs: Long, jetztMs: Long): String? = when {
        schonGeoeffnet -> "Zepp wurde schon geöffnet, half aber nicht"
        lage.gespraech -> "Zepp nicht automatisch geöffnet, weil ein Gespräch mit Jarvis läuft"
        lage.telefonat -> "Zepp nicht automatisch geöffnet, weil ein Telefonat oder Sprachanruf läuft"
        zuletztVergeblichMs > 0L && jetztMs - zuletztVergeblichMs in 0 until VERGEBLICH_PAUSE_MS ->
            "Zepp nicht erneut automatisch geöffnet, das half vorhin schon nicht; Zepp selbst öffnen und prüfen, ob du angemeldet bist"
        !lage.startErlaubt -> "Zepp nicht automatisch geöffnet, weil Jarvis das Recht „Über anderen Apps anzeigen“ fehlt"
        lage.bildschirmAus -> null
        lage.gesperrt -> "Zepp nicht automatisch geöffnet, weil das Gerät gesperrt ist"
        !lage.jarvisVorn -> "Zepp nicht automatisch geöffnet, weil gerade eine andere App vorn ist"
        lage.geteilt -> "Zepp nicht automatisch geöffnet, weil Jarvis im geteilten Bildschirm läuft"
        else -> null
    }

    /**
     * Nach dem Öffnen von Zepp: Ist diese Antwort endgültig, oder weiter abwarten? Weiter bei fehlendem Client, bei schnellen
     * Fehlantworten einer noch startenden Zepp (leer, kein JSON, „nicht bereit“) und bei einem noch nicht geladenen Profil.
     */
    fun nachOeffnenFertig(antwort: Antwort): Boolean = when (antwort) {
        is Antwort.Messung, Antwort.OhneMessung -> true
        is Antwort.Fehler -> !(antwort.zeppOeffnen || antwort.wiederholbar || antwort.frischGestartet)
    }

    /** Zepp schreibt das Messdatum als Tag; gespeichert wird Mitternacht UTC dieses Tags. */
    fun zeitstempel(datum: LocalDate): Long = datum.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    /** Messdatum aus dem gespeicherten Zeitstempel, als „TT.MM.JJJJ“ (ohne erfundene Uhrzeit). */
    fun messdatum(zeitstempelMs: Long): String {
        val d = Instant.ofEpochMilli(zeitstempelMs).atZone(ZoneOffset.UTC).toLocalDate()
        return "%02d.%02d.%04d".format(d.dayOfMonth, d.monthValue, d.year)
    }

    /**
     * Knappe Angabe zur letzten Messung für Jarvis' Antworten: das Datum. Nach geglücktem Abruf ([abrufOk]) mit „normal“, damit
     * kein Modell Alter für eine Störung hält; nach einer Störung nur das Datum (die Störung steht in ihrer eigenen Zeile).
     * Wie mit alten Werten umzugehen ist, steht in der Werkzeugbeschreibung, nicht hier. null = heute gemessen oder keine Messung.
     */
    fun hinweisLetzteMessung(letzterTag: LocalDate?, heute: LocalDate, abrufOk: Boolean): String? {
        if (letzterTag == null) return null
        val tage = ChronoUnit.DAYS.between(letzterTag, heute)
        if (tage <= 0) return null
        val alter = if (tage == 1L) "1 Tag" else "$tage Tage"
        return "Waage: letzte Messung vom $letzterTag ($alter her)" + if (abrufOk) ", normal, keine Störung." else "."
    }

    /**
     * Störung „liefert seit Tagen nichts Neues“ trotz geglücktem Abruf: nur für Whoop und Oura (messen täglich), nie für
     * die Waage oder Trainings. Text für Whoop und Oura unverändert gegenüber vorher.
     */
    fun veraltetProblem(id: String, quelle: String, abrufOk: Boolean, letzterTag: LocalDate?, heute: LocalDate, veraltetTage: Int): String? {
        if (id != "whoop" && id != "oura") return null
        if (!abrufOk || letzterTag == null) return null
        val tageAlt = ChronoUnit.DAYS.between(letzterTag, heute)
        if (tageAlt < veraltetTage) return null
        return "$quelle: Der Abruf klappt, aber $quelle hat seit dem $letzterTag ($tageAlt Tage) keine neuen Werte geliefert. " +
            "Vermutlich wurde ${if (id == "oura") "der Ring" else "das Band"} nicht mit der $quelle-App abgeglichen: $quelle-App öffnen."
    }

    private fun zahl(raw: Any?, mass: Boolean): Double? {
        if (raw is Number) return raw.toDouble()
        if (raw !is String) return null
        val normalized = buildString {
            raw.trim().lowercase(java.util.Locale.ROOT).forEach { ch ->
                when {
                    Character.digit(ch, 10) >= 0 -> append(Character.digit(ch, 10))
                    ch == ',' || ch == '٫' -> append('.')
                    ch == '٪' -> append('%')
                    else -> append(ch)
                }
            }
        }
        val match = Regex("^([+-]?[0-9]+(?:\\.[0-9]+)?)\\s*(kg|lbs?|%)?$").matchEntire(normalized) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        return when (match.groupValues[2]) {
            "" -> value // Zepp 10.8.1 serializes Mass in kilograms without a unit suffix.
            "kg" -> if (mass) value else null
            "lb", "lbs" -> if (mass) value * 0.45359237 else null
            "%" -> if (!mass) value else null
            else -> null
        }
    }
}
