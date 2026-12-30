package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.auth.CodexModel
import de.frank.jarvis.auth.ReasoningEffort
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.data.settings.SecureSettings
import de.frank.jarvis.tts.TtsCatalog
import de.frank.jarvis.tts.TtsProvider
import de.frank.module.transkriptionsmodul.GroqTranscriber
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Jarvis stellt sich selbst ein: „Schalte die Update-Ansagen aus“, „Lies schneller vor“, „Was hast du beim Vorlesen
 * für Einstellungen?“. Grundlage ist der [EinstellungsKatalog]: Jeder neue Schalter in den Einstellungen gehört dort
 * hinein, dann kann Jarvis ihn beschreiben, lesen und ändern.
 */
class EinstellungenFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "einstellungen"
    override val name = "Einstellungen"
    override val beschreibung = "Die eigenen Einstellungen von Jarvis beschreiben, lesen und ändern."
    override val hinweise =
        "Fragt Frank, was Jarvis für Einstellungen hat (allgemein oder zu einem Bereich wie Vorlesen), nimm einstellungen mit aktion lesen " +
            "und beschreibe die Schalter verständlich mit ihrem Stand, ohne die Kennungen vorzulesen. Will er etwas ein-, aus- oder umstellen, " +
            "nimm aktion aendern mit der Kennung aus der Liste; bist du unsicher, welche gemeint ist, lies erst. Jede gewünschte Änderung rufst du wirklich auf, " +
            "auch mehrere in einem Satz, und bestätigst danach in einem Satz, was jetzt gilt; meldet das Werkzeug, dass es nicht geht, sag klar, warum. " +
            "Stimme und Rückfall-Reihenfolge der Stimme änderst du nur, wenn Frank genau das verlangt."

    override fun stoerung(): String? = null

    private val katalog by lazy { EinstellungsKatalog(context) }

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "einstellungen",
            titel = "Jarvis-Einstellungen",
            beschreibung = "Jarvis: beschreibt, liest und ändert die Einstellungen der Jarvis-App (Benachrichtigungen je Meldung mit Ton, Wecker, Vorlesen, Stimme und Lautstärke, Ruhezeit, Vorlesen, Update-Ansagen, Spracheingabe, Hey Jarvis, " +
                "Wetter-Ort, Losfahr-Meldung, Tagesauswertung, Timer, Atemübungen, Mentalität, Modell, Darstellung, System). aktion lesen ohne bereich = alle Bereiche mit ihren Schaltern, Stand und möglichen Werten; " +
                "mit bereich nur diesen. aktion aendern setzt einen Schalter: kennung aus der Liste, wert wie dort angegeben (an/aus, Zahl oder eine der Auswahlen). " +
                "Mehrere Änderungen auf einmal über aenderungen. Beispiele: „Schalte die Update-Ansagen aus“ → aendern, kennung ansage_vorlesen, wert aus. " +
                "„Schalte die Fehlerbenachrichtigungen aus“ oder „Melde mir Fehler wieder“ → aendern, kennung meldung_fehler_an, wert aus bzw. an. " +
                "„Was hast du beim Vorlesen für Einstellungen?“ → lesen, bereich Vorlesen. „Lies schneller vor“ → aendern, kennung vorlese_tempo_<Anbieter>, wert Zügig. " +
                "„Stelle die Pause bei Mentalität auf 10 Sekunden“ → aendern, kennung mentalitaet_pause_sekunden, wert 10. " +
                "„Sleep-Timer bei Mentalität auf 20 Minuten“ → aenderungen mentalitaet_sleep_timer an und mentalitaet_sleep_minuten 20. " +
                "„Stell die Vorleselautstärke in Mentalität auf 25 Prozent“ → aendern, kennung mentalitaet_lautstaerke, wert 25 (mit „und lies vor“ stattdessen mentalitaet_vorlesen mit lautstaerke). " +
                "„Stelle den Gemini-Schlüssel auf nur bezahlt“ → aendern, kennung gemini_tts_schluessel, wert Nur bezahlt. „Nimm die Stimme Katja“ → aendern, kennung vorlese_stimme, wert Katja. " +
                "Zugangsschlüssel und Passwörter gehen hier bewusst nicht.",
            schema = schema(
                "aktion" to text("lesen oder aendern.", listOf("lesen", "aendern")),
                "bereich" to text("Beim Lesen: nur diesen Bereich, z. B. Vorlesen, Update-Ansagen, Timer. Weglassen = alle."),
                "kennung" to text("Beim Ändern: die Kennung des Schalters aus der Liste, z. B. ansage_vorlesen."),
                "wert" to text("Beim Ändern: der neue Wert, z. B. an, aus, 60 oder Zügig."),
                "aenderungen" to textListe("Mehrere Änderungen auf einmal, je Eintrag „kennung=wert“, z. B. „ansage_lautstaerke=40“."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
        ) { a ->
            when (a.optString("aktion")) {
                "lesen" -> Ergebnis(katalog.beschreibe(a.optString("bereich").trim()))
                "aendern" -> {
                    val paare = buildList {
                        if (a.gesetzt("kennung")) add(a.optString("kennung").trim() to a.optString("wert").trim())
                        a.optJSONArray("aenderungen")?.let { liste ->
                            for (i in 0 until liste.length()) liste.optString(i).split('=', limit = 2).takeIf { it.size == 2 }?.let { add(it[0].trim() to it[1].trim()) }
                        }
                    }
                    if (paare.isEmpty()) Ergebnis("Was soll ich ändern? Nenne kennung und wert.", fehler = true)
                    else {
                        val antworten = paare.map { (k, w) -> katalog.setze(k, w) }
                        Ergebnis(antworten.joinToString("\n") { it.second }, fehler = antworten.all { !it.first })
                    }
                }
                else -> Ergebnis("aktion muss lesen oder aendern sein.", fehler = true)
            }
        },
    )
}

/**
 * Alle Einstellungen, die Jarvis selbst beschreiben und umstellen darf. NEUER SCHALTER IN DER APP → HIER EINTRAGEN,
 * mit verständlicher Beschreibung und denselben Folgeaktionen wie in der Oberfläche (Dienst abgleichen, Zeitplan neu stellen …).
 * Nicht hinein gehören Zugangsschlüssel, Passwörter und Adressen von Servern.
 */
class EinstellungsKatalog(context: Context) {
    private val app = context.applicationContext
    private val e get() = Einstellungen.get(app)
    private val s get() = SecureSettings.get(app)

    class Eintrag(
        val kennung: String,
        val bereich: String,
        val titel: String,
        val beschreibung: String,
        /** Mögliche Werte in Worten, z. B. „an oder aus“. */
        private val werteFest: String,
        val lesen: () -> String,
        /** Statt [werteFest], wenn die möglichen Werte erst beim Lesen feststehen (etwa die Denkstufen des gerade gewählten Modells). */
        private val werteJetzt: (() -> String)? = null,
        /** Wirft [IllegalArgumentException] mit verständlichem Text, wenn der Wert nicht passt. */
        val setzen: (String) -> Unit,
    ) {
        /** Mögliche Werte in Worten, immer zum aktuellen Stand. */
        val werte: String get() = werteJetzt?.invoke() ?: werteFest
    }

    private fun schalter(kennung: String, bereich: String, titel: String, beschreibung: String, lies: () -> Boolean, setze: (Boolean) -> Unit) =
        Eintrag(kennung, bereich, titel, beschreibung, "an oder aus", { if (lies()) "an" else "aus" }) { setze(jaNein(it)) }

    private fun zahl(kennung: String, bereich: String, titel: String, beschreibung: String, min: Int, max: Int, einheit: String, lies: () -> Int, setze: (Int) -> Unit) =
        Eintrag(kennung, bereich, titel, beschreibung, "$min bis $max $einheit", { "${lies()} $einheit" }) { w ->
            val zahl = Regex("-?\\d+").find(w)?.value?.toIntOrNull() ?: when (norm(w)) { "maximal", "max", "voll" -> max; "minimal", "min" -> min; else -> null }
                ?: throw IllegalArgumentException("„$w“ ist keine Zahl. Erlaubt: $min bis $max $einheit.")
            if (zahl !in min..max) throw IllegalArgumentException("$zahl liegt außerhalb von $min bis $max $einheit.")
            setze(zahl)
        }

    /** Gleiche Wahl wie in der Oberfläche; alte Prozentwerte bleiben auch per Sprache gültig. */
    private fun vorleseLautstaerke(kennung: String, bereich: String, titel: String, beschreibung: String, lies: () -> Int, setze: (Int) -> Unit): Eintrag {
        val nummer = zahl(kennung, bereich, titel, beschreibung, 0, 100, "Prozent", lies, setze)
        return Eintrag(kennung, bereich, titel, beschreibung, "Wie Handy (0) oder 0 bis 100 Prozent; Regler in der App: 20 bis 100 Prozent",
            { if (lies() == 0) "Wie Handy" else "${lies()} Prozent" }) { w ->
            if (norm(w) in setOf("wie handy", "wie das handy", "handy", "handylautstärke", "handylautstaerke")) setze(0)
            else nummer.setzen(w)
        }
    }

    /** Stillezeit in Sekunden, auch mit Kommastelle. */
    private fun stillezeit(kennung: String, titel: String, beschreibung: String, maxMs: Int, lies: () -> Int, setze: (Int) -> Unit): Eintrag {
        val werte = "1 bis ${maxMs / 1_000} Sekunden, auch mit Komma, z. B. 2,5" + if (maxMs >= 60_000) " oder 2 Minuten" else ""
        return Eintrag(kennung, "Hey Jarvis: Stillezeit", titel, beschreibung, werte, { Einstellungen.stilleAnzeige(lies()) }) { w ->
            setze(Einstellungen.stilleMsAus(w, maxMs) ?: throw IllegalArgumentException("„$w“ passt nicht. Erlaubt: $werte." + if (maxMs < Einstellungen.STILLE_AUSSEN_MAX_MS) " Bis 2 Minuten geht nur außerhalb der App (weckwort_stille_aussen)." else ""))
        }
    }

    /** Uhrzeit HH:MM; versteht auch „17.10“, „17:10 Uhr“ oder „5“. */
    private fun uhrzeit(kennung: String, bereich: String, titel: String, beschreibung: String, lies: () -> String, setze: (String) -> Unit) =
        Eintrag(kennung, bereich, titel, beschreibung, "eine Uhrzeit HH:MM", { lies() + " Uhr" }) { w ->
            val minuten = Mitdenken.uhrzeitMinuten(w) ?: throw IllegalArgumentException("„$w“ ist keine Uhrzeit. Bitte als HH:MM, z. B. 17:10.")
            setze(String.format(Locale.GERMAN, "%02d:%02d", minuten / 60, minuten % 60))
        }

    /**
     * [optionen]: gespeicherter Wert zu Anzeige. Erkannt wird beides, ohne Groß- und Kleinschreibung. Ein Wert mit Ziffern gilt nur
     * genau („5“ ist nicht „50 Schritte“, „1“ nicht „10“); passt er nicht eindeutig, wird er abgelehnt statt geraten.
     * Die möglichen Werte stehen immer zum aktuellen Stand da (die Denkstufen etwa hängen vom gewählten Modell ab).
     */
    private fun auswahl(kennung: String, bereich: String, titel: String, beschreibung: String, optionen: () -> List<Pair<String, String>>, lies: () -> String,
                        zweitnamen: () -> List<Pair<String, String>> = { emptyList() }, setze: (String) -> Unit) =
        Eintrag(kennung, bereich, titel, beschreibung, "", { val w = lies(); optionen().firstOrNull { it.first == w }?.second ?: w },
            { "eine von: " + optionen().joinToString(", ") { it.second } }) { w ->
            val sichtbar = optionen()
            // Zweitnamen (z. B. „Sehr hoch“ neben „Extra hoch“) werden erkannt, aber nicht als Möglichkeit genannt.
            val o = sichtbar + zweitnamen().filter { z -> sichtbar.any { it.first == z.first } }
            val nw = norm(w)
            // Anfang des Namens („Gemini 3.8“ → „Gemini 3.8 Live“), aber eine Zahl nie als Anfang einer längeren Zahl („5“ → „50 Schritte“).
            fun anfang(name: String) = name.startsWith(nw) && (!nw.last().isDigit() || name.length == nw.length || name[nw.length].isWhitespace() || name[nw.length] == '(')
            val z = zahlIn(nw)
            val ungefaehr = o.firstOrNull { anfang(norm(it.second)) || norm(it.second).substringBefore(" (") == nw }
                // Sonst nur genau dieselbe Zahl wie eine rein numerische Kennung („Schrittlimit 50“ → 50), und nur wenn eindeutig.
                ?: if (z == null) null else o.filter { norm(it.first).all { c -> c.isDigit() || c == '.' } && zahlIn(norm(it.first)) == z }.singleOrNull()
            val treffer = o.firstOrNull { norm(it.first) == nw || norm(it.second) == nw } ?: ungefaehr
                ?: throw IllegalArgumentException("„$w“ gibt es hier nicht eindeutig. Möglich: ${sichtbar.joinToString(", ") { it.second }}.")
            setze(treffer.first)
        }

    /** Freier Text (Adresse, Repo); leer wird abgelehnt, damit eine Spracheingabe nie still eine Angabe löscht. */
    private fun freitext(kennung: String, bereich: String, titel: String, beschreibung: String, werte: String, lies: () -> String, setze: (String) -> Unit) =
        Eintrag(kennung, bereich, titel, beschreibung, werte, lies) { w ->
            if (w.isBlank()) throw IllegalArgumentException("Bitte einen Wert nennen: $werte.")
            setze(w.trim())
        }

    /** Die erste Zahl in einem Text, Komma als Punkt („1,1“ → „1.1“); null ohne Zahl. */
    private fun zahlIn(t: String): String? = Regex("\\d+(?:[.,]\\d+)?").find(t)?.value?.replace(',', '.')

    private fun norm(t: String) = t.trim().lowercase(Locale.GERMAN)

    private fun jaNein(w: String): Boolean = when (norm(w)) {
        "an", "ein", "einschalten", "anschalten", "true", "ja", "1", "on", "aktiv", "aktivieren" -> true
        "aus", "ausschalten", "abschalten", "false", "nein", "0", "off", "inaktiv", "deaktivieren" -> false
        else -> throw IllegalArgumentException("„$w“ verstehe ich nicht, bitte an oder aus.")
    }

    // ---- Stimmen ----
    /**
     * Edge und Azure teilen Namen (Katja, Conrad …): Bei Azure als Jarvis-Anbieter stehen dessen Stimmen vorn,
     * damit „Katja“ allein die Azure-Stimme meint; sonst gewinnt Edge.
     */
    private fun alleStimmen(): List<Pair<String, String>> {
        val liste = alleStimmenRoh()
        return if (s.ttsProvider == TtsProvider.AZURE.id) liste.sortedByDescending { it.first.startsWith("azure:") } else liste
    }

    private fun alleStimmenRoh(): List<Pair<String, String>> =
        TtsCatalog.edgeVoices.map { it.id to "${it.name} (${TtsProvider.EDGE.kurz})" } +
            TtsCatalog.googleVoices.map { it.id to "${it.name} (${TtsProvider.GOOGLE_CLOUD.kurz})" } +
            TtsCatalog.geminiFlashVoices.map { it.id to "${it.name} (${TtsProvider.GEMINI_FLASH.kurz})" } +
            TtsCatalog.geminiLiteVoices.map { it.id to "${it.name} (${TtsProvider.GEMINI_LITE.kurz})" } +
            TtsCatalog.qwenVoices.map { it.id to "${it.name} (${TtsProvider.QWEN.kurz})" } +
            TtsCatalog.azureVoices.map { it.id to "${it.name} (${TtsProvider.AZURE.kurz})" }

    private fun jarvisStimme(): String = when (TtsCatalog.providers.firstOrNull { it.id == s.ttsProvider }) {
        TtsProvider.GOOGLE_CLOUD -> s.googleTtsVoice
        TtsProvider.GEMINI_FLASH -> s.geminiFlashTtsVoice
        TtsProvider.GEMINI_LITE -> s.geminiLiteTtsVoice
        TtsProvider.QWEN -> s.qwenStandardVoice
        TtsProvider.QWEN_CLONE -> "eigene"
        TtsProvider.AZURE -> s.azureTtsVoice
        else -> s.edgeTtsVoice
    }

    private fun setzeJarvisStimme(id: String) {
        when (TtsCatalog.anbieterZu(id)) {
            TtsProvider.EDGE -> { s.edgeTtsVoice = id; s.ttsProvider = TtsProvider.EDGE.id }
            TtsProvider.GOOGLE_CLOUD -> { s.googleTtsVoice = id; s.ttsProvider = TtsProvider.GOOGLE_CLOUD.id }
            TtsProvider.GEMINI_FLASH -> { s.geminiFlashTtsVoice = id; s.ttsProvider = TtsProvider.GEMINI_FLASH.id }
            TtsProvider.GEMINI_LITE -> { s.geminiLiteTtsVoice = id; s.ttsProvider = TtsProvider.GEMINI_LITE.id }
            TtsProvider.QWEN -> { s.qwenStandardVoice = id; s.ttsProvider = TtsProvider.QWEN.id }
            TtsProvider.AZURE -> { s.azureTtsVoice = id; s.ttsProvider = TtsProvider.AZURE.id }
            else -> throw IllegalArgumentException("Diese Stimme kenne ich nicht.")
        }
    }

    private val tempi = listOf("0.9" to "Ruhig", "1.0" to "Normal", "1.1" to "Zügig", "1.2" to "Schnell")
    private fun tempoText(t: Float) = tempi.minByOrNull { kotlin.math.abs(it.first.toFloat() - t) }!!.first

    /** Nach einer Änderung an der Losfahr-Meldung neu planen, wie in der Oberfläche. */
    private fun abfahrtNeu() { e.abfahrtZustand = ""; de.frank.jarvis.fahrt.Abfahrt.stelle(app) }
    /** Dieselben Folgeaktionen wie der An-Schalter der Meldung im Bildschirm (Abfahrt neu stellen, wartendes Vorlesen verwerfen). */
    private fun meldungFolgen(art: de.frank.jarvis.meldung.Meldungsart) = de.frank.jarvis.meldung.Meldungen.folgen(app, art)
    private fun zeitplanNeu() = de.frank.jarvis.auswertung.Zeitplan.stelle(app)

    /**
     * Wie in der Oberfläche: Koordinaten zum Ortsnamen suchen (Open-Meteo), speichern und die Vorhersage neu holen.
     * Die Suche läuft vor dem Speichern: Scheitert sie (kein Netz, unbekannter Ort), bleibt der alte Ort.
     * Werkzeuge laufen nie auf dem Hauptfaden, der Netzaufruf darf hier blockieren.
     */
    private fun setzeWetterOrt(name: String) {
        val gefunden = (try {
            val adresse = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=de&name=" + java.net.URLEncoder.encode(name.trim(), "UTF-8")
            ORTSSUCHE.newCall(okhttp3.Request.Builder().url(adresse).build()).execute().use { a ->
                if (!a.isSuccessful) throw IllegalStateException("Open-Meteo antwortet mit ${a.code}")
                org.json.JSONObject(a.body?.string().orEmpty()).optJSONArray("results")?.optJSONObject(0)
            }
        } catch (f: Exception) { // no-cancellation-rethrow
            throw IllegalArgumentException("Die Ortssuche geht gerade nicht (${f.message ?: f.javaClass.simpleName}); der alte Ort bleibt.")
        }) ?: throw IllegalArgumentException("Den Ort „${name.trim()}“ habe ich nicht gefunden.")
        e.wetterBreite = gefunden.optDouble("latitude")
        e.wetterLaenge = gefunden.optDouble("longitude")
        e.wetterOrt = listOf(gefunden.optString("name"), gefunden.optString("admin1")).filter { it.isNotBlank() }.distinct().joinToString(", ")
        // Folgeaktion im Hintergrund; wetter_lesen holt bei geändertem Ort ohnehin frisch.
        NEBENHER.launch { runCatching { Register.alle(app).filterIsInstance<WetterFaehigkeit>().firstOrNull()?.synchronisiere() } }
    }

    private fun goveeEintraege(): List<Eintrag> = listOf(
        schalter("govee_wecklicht", "Schlafzimmerlampe", "Wecklicht", "Die Schlafzimmerlampe geht mit jedem Wecker nach dem Schlaf aus Genialer Wecker sanft an (Tagschicht und Nachtschicht passend zum Dienst, Sonnenaufgang, Schlafzeitwecker oder ausdrücklich mit Lampe gestellte Wecker) und wird bis zur vollen Helligkeit heller; ändert sich der Wecker, wandert sie mit.", { e.goveeWecklicht }) { e.goveeWecklicht = it; if (!it) de.frank.jarvis.govee.GoveeLampe.rampeAbbrechen() },
        zahl("govee_weck_versatz", "Schlafzimmerlampe", "Wecklicht-Beginn zum Wecker", "Minuten vor (negativ) oder nach (positiv) dem Wecker, zu denen das Wecklicht beginnt; 0 = gleichzeitig mit dem Wecker.", -30, 30, "Minuten", { e.goveeWeckVersatz }) { e.goveeWeckVersatz = it }
            .let { roh -> Eintrag(roh.kennung, roh.bereich, roh.titel, roh.beschreibung, roh.werte, roh.lesen) { w ->
                // „15 Minuten vor dem Wecker“ = −15, „10 danach“ = +10; eine Zahl mit Vorzeichen gilt wie angegeben.
                val t = norm(w).replace('\u2212', '-')
                val mitVorzeichen = Regex("[-+]\\s*\\d").containsMatchIn(t)
                val vorher = !mitVorzeichen && Regex("\\b(vor|vorher|vorm|bevor|zuvor|davor|eher|früher|frueher)\\b").containsMatchIn(t)
                roh.setzen(if (vorher) "-" + (Regex("\\d+").find(t)?.value ?: t) else t)
            } },
        zahl("govee_weck_dauer", "Schlafzimmerlampe", "Dauer des Sonnenaufgangs", "So viele Minuten dauert es von ganz schwach warm bis zur vollen Helligkeit.", 1, 60, "Minuten", { e.goveeWeckDauer }) { e.goveeWeckDauer = it },
        schalter("govee_weck_aus_aktiv", "Schlafzimmerlampe", "Wecklicht automatisch aus", "Die Schlafzimmerlampe geht nach der eingestellten Leuchtdauer (gezählt ab Beginn des Wecklichts) von selbst wieder aus, auch wenn Jarvis im Hintergrund ist.", { e.goveeWeckAusAktiv }) { e.goveeWeckAusAktiv = it; de.frank.jarvis.govee.GoveeAutomatik.ausPlanen(app) },
        zahl("govee_weck_aus_minuten", "Schlafzimmerlampe", "Leuchtdauer bis zur Ausschaltung", "Nach so vielen Minuten ab Beginn des Wecklichts geht die Schlafzimmerlampe automatisch aus, frühestens nach dem Sonnenaufgang; schaltest du die Lampe vorher selbst, bleibt sie an.", 5, 240, "Minuten", { e.goveeWeckAusMinuten }) { e.goveeWeckAusMinuten = it; de.frank.jarvis.govee.GoveeAutomatik.ausPlanen(app) },
        schalter("govee_timer_an_aktiv", "Schlafzimmerlampe", "Timer: täglich an", "Die Schlafzimmerlampe geht jeden Tag zur eingestellten Uhrzeit an, wenn du zu Hause bist.", { e.goveeTimerAnAktiv }) { e.goveeTimerAnAktiv = it },
        uhrzeit("govee_timer_an", "Schlafzimmerlampe", "Timer: an um", "Uhrzeit, zu der die Schlafzimmerlampe täglich angeht.", { e.goveeTimerAn }) { e.goveeTimerAn = it },
        schalter("govee_timer_aus_aktiv", "Schlafzimmerlampe", "Timer: täglich aus", "Die Schlafzimmerlampe geht jeden Tag zur eingestellten Uhrzeit aus.", { e.goveeTimerAusAktiv }) { e.goveeTimerAusAktiv = it },
        uhrzeit("govee_timer_aus", "Schlafzimmerlampe", "Timer: aus um", "Uhrzeit, zu der die Schlafzimmerlampe täglich ausgeht.", { e.goveeTimerAus }) { e.goveeTimerAus = it },
        schalter("govee_nur_zuhause", "Schlafzimmerlampe", "Lampe aus, wenn ich weg bin", "Verlässt du den Umkreis um dein Zuhause, geht die Schlafzimmerlampe aus (über den Mac); Timer und Wecklicht schalten nur ein, wenn du zu Hause bist.", { e.goveeNurZuhause }) { e.goveeNurZuhause = it },
        zahl("govee_radius", "Schlafzimmerlampe", "Umkreis um Zuhause für die Lampe", "Ab diesem Abstand vom Zuhause gilt: Du bist weg, die Schlafzimmerlampe geht aus.", 100, 500, "Meter", { e.goveeRadius }) { e.goveeRadius = it },
    )

    private fun lichtEintraege(): List<Eintrag> = listOf(
        schalter("licht_automatik", "LED-Licht", "Licht-Automatik", "Jarvis schaltet die LED-Streifen abends von selbst an und zur Ausschaltzeit aus; mit dem Umkreis auch aus, wenn du das Haus verlässt.", { e.lichtAutomatik }) { e.lichtAutomatik = it },
        schalter("licht_auto_frei", "LED-Licht", "Automatik an freien Tagen", "An freien Tagen (frei, krank, Urlaub, Freischicht) geht das Licht abends an und um die Ausschaltzeit für freie Tage aus.", { e.lichtAutoFrei }) { e.lichtAutoFrei = it },
        schalter("licht_auto_tag", "LED-Licht", "Automatik bei Tagdienst", "An Tagdienst-Tagen geht das Licht abends an und um die Ausschaltzeit für Tagdienst aus; bei Nachtdienst nie.", { e.lichtAutoTag }) { e.lichtAutoTag = it },
        auswahl("licht_an_bei", "LED-Licht", "Einschalten bei", "Wann das Licht abends angeht (Zeitzone Berlin): schon bei Sonnenuntergang, wenn die Dämmerung beginnt, oder erst, wenn es dunkel ist.",
            { listOf("daemmerung" to "Beginn der Dämmerung", "dunkel" to "Dunkelheit") }, { e.lichtAnBei },
            { listOf("daemmerung" to "Sonnenuntergang", "dunkel" to "dunkel") }) { e.lichtAnBei = it },
        zahl("licht_aus_frei", "LED-Licht", "Aus an freien Tagen um", "Spätestens zu dieser vollen Stunde schaltet Jarvis das Licht an freien Tagen aus.", 17, 23, "Uhr", { e.lichtAusFrei }) { e.lichtAusFrei = it },
        zahl("licht_aus_tag", "LED-Licht", "Aus bei Tagdienst um", "Spätestens zu dieser vollen Stunde schaltet Jarvis das Licht an Tagdienst-Tagen aus.", 17, 23, "Uhr", { e.lichtAusTag }) { e.lichtAusTag = it },
        schalter("licht_nur_zuhause", "LED-Licht", "Licht aus, wenn ich weg bin", "Verlässt du den Umkreis um dein Zuhause, geht das Licht aus; die Automatik schaltet nur ein, wenn du zu Hause bist, und beim Heimkommen im Zeitfenster an.", { e.lichtNurZuhause }) { e.lichtNurZuhause = it },
        zahl("licht_radius", "LED-Licht", "Umkreis um Zuhause fürs Licht", "Ab diesem Abstand vom Zuhause gilt: Du bist weg, das Licht geht aus.", 100, 500, "Meter", { e.lichtRadius }) { e.lichtRadius = it },
    )

    private fun kaffeeEintraege(): List<Eintrag> = listOf(
        schalter("kaffee_wach_halten", "Kaffeemaschine", "Kaffeemaschine wach halten", "Jarvis hält die PrimaDonna Soul im Zeitfenster an, damit ein Kaffee ohne Aufwach-Spülung kommt; zu Beginn weckt er sie einmal.", { e.kaffeeWachHalten }) { e.kaffeeWachHalten = it },
        schalter("kaffee_wach_nach_wecker", "Kaffeemaschine", "Wach halten ab dem Wecker", "Die Kaffeemaschine geht mit deinem heutigen Wecker an (Tagschicht-, Nachtschicht- oder sonst der eingeschaltete Wecker) statt zur festen Stunde.", { e.kaffeeWachNachWecker }) { e.kaffeeWachNachWecker = it },
        schalter("kaffee_nur_zuhause", "Kaffeemaschine", "Kaffeemaschine aus, wenn ich weg bin", "Verlässt du den Umkreis um dein Zuhause, schaltet Jarvis die Kaffeemaschine aus; kommst du an einem freien Tag im Zeitfenster zurück, weckt er sie wieder.", { e.kaffeeNurZuhause }) { e.kaffeeNurZuhause = it },
        zahl("kaffee_radius", "Kaffeemaschine", "Umkreis um Zuhause", "Ab diesem Abstand vom Zuhause gilt: Du bist weg, die Kaffeemaschine geht aus.", 150, 500, "Meter", { e.kaffeeRadius }) { e.kaffeeRadius = it },
        zahl("kaffee_wach_von", "Kaffeemaschine", "Wach halten ab", "Ab dieser vollen Stunde hält Jarvis die Kaffeemaschine wach.", 0, 23, "Uhr", { e.kaffeeWachVon }) { e.kaffeeWachVon = it },
        zahl("kaffee_wach_bis", "Kaffeemaschine", "Wach halten bis", "Bis zu dieser vollen Stunde hält Jarvis die Kaffeemaschine wach; danach schaltet sie sich selbst ab.", 0, 23, "Uhr", { e.kaffeeWachBis }) { e.kaffeeWachBis = it },
    )

    private fun helferEintraege(): List<Eintrag> = listOf(
        schalter("helfer_automatik", "Eigene Tools", "Helfer selbst bauen lassen", "Aus = pausiert: Jarvis baut nichts Neues, fertige Helfer bleiben nutzbar.", { e.helferAutomatik }) {
            e.helferAutomatik = it
            if (it) de.frank.jarvis.helfer.HelferAblauf.nachPause(app)
        },
        zahl("helfer_parallel", "Eigene Tools", "Werkzeugbauten gleichzeitig", "So viele Helfer entstehen höchstens zur selben Zeit.", 1, 5, "", { e.helferParallel }) { e.helferParallel = it },
        zahl("helfer_pro_tag", "Eigene Tools", "Werkzeugbauten je Tag", "So viele Helfer darf Jarvis höchstens je Tag beauftragen.", 1, 50, "", { e.helferProTag }) { e.helferProTag = it },
        auswahl("recherche_modell", "Eigene Tools", "Modell der Recherche", "Modell für gründliche Recherchen im Werkzeugbau; kleine Modelle stehen nicht zur Wahl.",
            { de.frank.jarvis.helfer.RechercheModelle.ERLAUBT.map { it.apiId to it.label } }, { e.rechercheModell }) {
            e.rechercheModell = it
            e.rechercheEffort = de.frank.jarvis.helfer.RechercheModelle.aus(it).normalizeEffort(de.frank.jarvis.auth.ReasoningEffort.fromLabel(e.rechercheEffort)).apiValue
        },
        auswahl("recherche_effort", "Eigene Tools", "Denkstufe der Recherche", "Denkstufe für diese Recherchen.",
            { de.frank.jarvis.helfer.RechercheModelle.aus(e.rechercheModell).supportedEfforts.map { it.apiValue to it.titel(de.frank.jarvis.helfer.RechercheModelle.aus(e.rechercheModell)) } }, { e.rechercheEffort }) { e.rechercheEffort = it },
        zahl("recherche_parallel", "Eigene Tools", "Parallele Rechercheagenten", "So viele Rechercheagenten laufen je Werkzeugbau höchstens gleichzeitig.", 1, 7, "", { e.rechercheParallel }) { e.rechercheParallel = it },
    )

    /** Je Meldungsart die Schalter, die sie kann; Felder mit alter Kennung (ansage_…, abfahrt_…, ergebnisse_vorlesen) stehen schon einzeln da. */
    private fun meldungsEintraege(): List<Eintrag> = de.frank.jarvis.meldung.Meldungsarten.alle.flatMap { art ->
        val p = de.frank.jarvis.meldung.MeldungsProfil(e, art)
        val b = "Benachrichtigungen: " + (if (art.formFest) "Erinnerungen – " else "") + art.titel
        fun neu(feld: String) = feld !in art.alt
        buildList {
            if (art.schaltbar && neu("an")) add(schalter(art.schluessel("an"), b, "${art.titel} anzeigen", art.wozu, { p.an }) {
                p.an = it
                de.frank.jarvis.meldung.Meldungen.folgen(app, art)
            })
            if (art.minimierbar) add(schalter(art.schluessel("minimiert"), b, "${art.titel} wegwischbar", "Die Daueranzeige lässt sich wegwischen, Jarvis läuft trotzdem weiter.", { p.minimiert }) {
                p.minimiert = it
                de.frank.jarvis.meldung.Meldungen.folgen(app, art)
            })
            if (art.ton) add(schalter(art.schluessel("ton"), b, "${art.titel} mit Ton", "Aus = die Meldung kommt lautlos.", { p.ton }) { p.ton = it })
            if (art.wecker && !art.formFest && neu("wecker")) add(schalter(art.schluessel("wecker"), b, "${art.titel} wie ein Wecker", "Ausgabeform: normale Benachrichtigung oder Wecker. Lautlos schaltet nur den Ton aus; Vorlesen ist unabhängig davon.", { p.wecker }) { p.wecker = it })
            if (art.wecker && art != de.frank.jarvis.meldung.Meldungsarten.ERINNERUNG) add(auswahl(art.schluessel("weckton"), b, "Weckton für ${art.titel}", "Der Ton, mit dem die Meldung wie ein Wecker klingelt.",
                { listOf("" to "Standard-Weckton") + de.frank.jarvis.meldung.WeckerTon.toene(app) }, { p.weckton }) { p.weckton = it })
            if (art.wecker && art != de.frank.jarvis.meldung.Meldungsarten.ERINNERUNG && art != de.frank.jarvis.meldung.Meldungsarten.TIMER) add(zahl(art.schluessel("weckton_sekunden"), b, "Dauer des Wecktons für ${art.titel}", if (art.formFest) "Dauer des Tons vor dem Text; 0 = 10 Sekunden. Wiederholung bis zur Bestätigung." else "So viele Sekunden klingelt der Weckton, danach auf Wunsch Vorlesen; 0 = bis zum Antippen oder Wegwischen.", 0, 300, "Sekunden", { p.wecktonSekunden }) { p.wecktonSekunden = it })
            if (art.vorlesen && neu("vorlesen")) add(schalter(art.schluessel("vorlesen"), b, "${art.titel} vorlesen", "Liest die Meldung zusätzlich vor; ein Live-Gespräch wartet sie ab.", { p.vorlesen }) { p.vorlesen = it })
            art.eigenerTextStandard?.let { standard -> add(Eintrag(art.schluessel("vorlesetext"), b, "Vorgelesener Text für ${art.titel}",
                "Was Jarvis bei dieser Meldung vorliest; " + (if (art == de.frank.jarvis.meldung.Meldungsarten.INSTALLFRAGE) "„{name}“ setzt den App-Namen ein, „{geraet}“ Handy oder Tablet (nie fest „Handy“ schreiben)." else "„{name}“ setzt den Namen ein, „{geraet}“ Handy oder Tablet.") + " „standard“ stellt den Standardsatz „$standard“ wieder her.",
                "freier Text oder „standard“", { p.vorlesetext.ifBlank { "standard ($standard)" } }) {
                p.vorlesetext = if (norm(it) in setOf("standard", "standardsatz", "leer", "zuruecksetzen", "zurücksetzen")) "" else it.trim()
            }) }
            if ((art.vorlesen || art.sprichtImmer) && neu("stimme")) add(auswahl(art.schluessel("stimme"), b, "Stimme für ${art.titel}", "Eigene Vorlese-Stimme nur für diese Meldung.",
                { listOf("" to "Wie Jarvis") + alleStimmen() }, { p.stimme }) { p.stimme = it })
            if ((art.vorlesen || art.sprichtImmer) && neu("tempo")) add(auswahl(art.schluessel("tempo"), b, "Tempo für ${art.titel}", "Sprechtempo nur für diese Meldung.",
                { listOf("0" to "Wie Jarvis") + tempi }, { if (p.tempo <= 0f) "0" else tempoText(p.tempo) }) { p.tempo = it.toFloat() })
            if ((art.vorlesen || art.sprichtImmer) && neu("lautstaerke")) add(vorleseLautstaerke(art.schluessel("lautstaerke"), b, "Lautstärke für ${art.titel}", "Lautstärke beim Vorlesen: Regler von 20 bis 100 Prozent; 0 = Wie Handy. Bestehende Werte bleiben erhalten.", { p.lautstaerke }) { p.lautstaerke = it })
        }
    }

    val eintraege: List<Eintrag> by lazy {
        listOf(
            // ---- Vorlesen ----
            auswahl("vorlese_anbieter", "Vorlesen", "Anbieter der Stimme", "Welcher Dienst Jarvis' Stimme erzeugt.",
                { TtsCatalog.providers.map { it.id to it.label } }, { s.ttsProvider }) { s.ttsProvider = it },
            auswahl("vorlese_stimme", "Vorlesen", "Stimme", "Jarvis' Vorlese-Stimme; stellt den passenden Anbieter mit um.",
                { alleStimmen() + ("eigene" to "Meine Stimme (geklont)") }, { jarvisStimme() }) { if (it == "eigene") s.ttsProvider = TtsProvider.QWEN_CLONE.id else setzeJarvisStimme(it) },
            *TtsProvider.entries.filter { it.kenntTempo }.map { p ->
                auswahl("vorlese_tempo_${p.id}", "Vorlesen", "Sprechtempo ${p.label}",
                    "Wie schnell ${p.label} vorliest, als Hauptstimme und als Rückfallstufe. Alibaba spricht im eigenen Tempo.",
                    { tempi }, { tempoText(s.ttsTempo(p.id)) }) { s.setzeTtsTempo(p.id, it.toFloat()) }
            }.toTypedArray(),
            auswahl("gemini_tts_schluessel", "Vorlesen", "Gemini-Stimme: welcher Schlüssel", "Ob die Gemini-3.8-Stimme erst den kostenlosen und dann den bezahlten Schlüssel nutzt oder nur einen davon.",
                { de.frank.jarvis.data.settings.SecureSettings.GEMINI_TTS_SCHLUESSEL_WAHLEN }, { s.geminiTtsSchluesselWahl }) { s.geminiTtsSchluesselWahl = it },
            Eintrag("vorlese_rueckfall", "Vorlesen", "Rückfall-Reihenfolge der Stimme",
                "Scheitert die Vorlese-Stimme, probiert Jarvis diese Stufen der Reihe nach, jede mit der bei ihrem Anbieter eingestellten Stimme; ersetzt die ganze Reihenfolge.",
                "Stufen mit Komma getrennt aus: " + TtsCatalog.rueckfallStufen.joinToString(", ") { it.titel } + "; oder „keine“",
                { s.ttsRueckfallKette.mapNotNull { TtsCatalog.rueckfallStufe(it)?.titel }.joinToString(", ").ifEmpty { "keine" } }) { w ->
                if (norm(w) in setOf("keine", "kein", "aus", "leer")) { s.ttsRueckfallKette = emptyList(); return@Eintrag }
                s.ttsRueckfallKette = w.split(',', ';').map(::norm).filter(String::isNotEmpty).map { teil ->
                    TtsCatalog.rueckfallStufen.firstOrNull { norm(it.titel) == teil || norm(it.id) == teil }?.id
                        ?: TtsCatalog.rueckfallStufen.filter { norm(it.titel).startsWith(teil) }.singleOrNull()?.id
                        ?: throw IllegalArgumentException("„$teil“ gibt es als Stufe nicht eindeutig. Möglich: ${TtsCatalog.rueckfallStufen.joinToString(", ") { it.titel }}.")
                }
            },
            schalter("immer_deutsch", "Vorlesen", "Immer deutsch aussprechen", "Englisch aussehende Wörter trotzdem deutsch aussprechen.", { s.immerDeutschVorlesen }) { s.immerDeutschVorlesen = it },
            schalter("antworten_vorlesen", "Vorlesen", "Antworten auf Gesprochenes vorlesen", "Liest die Antwort vor, wenn die Frage gesprochen wurde.", { e.antwortenVorlesen }) { e.antwortenVorlesen = it },
            schalter("diktat_antwort_vorlesen", "Vorlesen", "Antwort nach Diktat vorlesen", "Liest die erste Antwort vor, wenn die Frage mit dem Mikrofon in der Eingabeblase eingesprochen und dann mit dem Pfeil gesendet wurde.", { e.diktatAntwortVorlesen }) { e.diktatAntwortVorlesen = it },
            schalter("ergebnisse_vorlesen", "Benachrichtigungen: Agent fertig", "Fertige Agenten-Ergebnisse vorlesen", "Liest eine kurze, vorlesetaugliche Zusammenfassung des Agenten-Ergebnisses von selbst vor, sobald er fertig ist; der ganze Bericht bleibt in der Ablage.", { e.ergebnisseVorlesen }) { e.ergebnisseVorlesen = it },

            // ---- Update-Ansagen ----
            schalter("ansage_vorlesen", "Benachrichtigungen: Update-Ansagen", "Update-Ansagen vorlesen", "Sagt an, wenn in UpdateStation ein neues Update bereitliegt. Aus = nur die stille Benachrichtigung.", { e.ansageVorlesen }) { e.ansageVorlesen = it; meldungFolgen(de.frank.jarvis.meldung.Meldungsarten.ANSAGE) },
            auswahl("ansage_stimme", "Benachrichtigungen: Update-Ansagen", "Stimme der Ansagen", "Eigene Stimme nur für die Update-Ansagen.",
                { listOf("" to "Wie Jarvis") + alleStimmen() }, { e.ansageStimme }) { e.ansageStimme = it },
            auswahl("ansage_tempo", "Benachrichtigungen: Update-Ansagen", "Tempo der Ansagen", "Sprechtempo nur für die Update-Ansagen.",
                { listOf("0" to "Wie Jarvis") + tempi }, { if (e.ansageTempo <= 0f) "0" else tempoText(e.ansageTempo) }) { e.ansageTempo = it.toFloat() },
            vorleseLautstaerke("ansage_lautstaerke", "Benachrichtigungen: Update-Ansagen", "Lautstärke der Ansagen", "Regler von 20 bis 100 Prozent nur für die Ansage, danach gilt wieder die alte; 0 = Wie Handy. Bestehende Werte bleiben erhalten.", { e.ansageLautstaerke }) { e.ansageLautstaerke = it },

            // ---- Spracheingabe ----
            // Wie die Chips in der Oberfläche: offline lädt das Modell vor, online gibt es den Speicher frei.
            auswahl("transkription", "Spracheingabe", "Transkription", "Womit die Spracheingabe umschreibt: Groq Whisper online oder Parakeet primeline offline auf dem Handy (Modell einmal in den Einstellungen herunterladen).",
                { listOf("groq" to "Groq Whisper (online)", "parakeet" to "Parakeet primeline (offline)") },
                { if (s.transkriptionLokal) "parakeet" else "groq" }) {
                val an = it == "parakeet"
                s.transkriptionLokal = an
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                    if (an) de.frank.jarvis.speech.ParakeetLokal.vorwaermen(app) else de.frank.jarvis.speech.ParakeetLokal.freigeben()
                }
            },
            schalter("filter_stille", "Spracheingabe", "Filter: Stille vorab", "Wirft Aufnahmen ohne Sprache weg, bevor sie umgeschrieben werden.", { s.filterStilleVorabAn }) { s.filterStilleVorabAn = it },
            schalter("filter_segmente", "Spracheingabe", "Filter: Segment-Werte", "Verwirft Textstücke, die das Erkennungsmodell selbst für unsicher hält.", { s.filterSegmentmetrikenAn }) { s.filterSegmentmetrikenAn = it },
            schalter("filter_zeitstempel", "Spracheingabe", "Filter: Zeitstempel", "Verwirft Text, der außerhalb der gesprochenen Zeit liegt.", { s.filterZeitstempelAn }) { s.filterZeitstempelAn = it },
            schalter("filter_floskeln", "Spracheingabe", "Filter: Floskeln", "Entfernt typische erfundene Floskeln wie „Untertitel von …“.", { s.filterFloskelnAn }) { s.filterFloskelnAn = it },
            // Wie die Modell-Chips in der Oberfläche: Wahl hebt die large-v3-Sperre auf; bei aktiver Sperre nennt der Wert den Turbo-Rückfall.
            auswahl("whisper_modell", "Spracheingabe", "Whisper-Modell", "Welches Groq-Modell die Spracheingabe umschreibt: Turbo ist schneller, Large V3 genauer.",
                { listOf(GroqTranscriber.MODELL_TURBO to "Large V3 Turbo (schnell)", GroqTranscriber.MODELL_LARGE_V3 to "Large V3 (genauer)") },
                { val m = s.whisperModell; if (m == GroqTranscriber.MODELL_LARGE_V3 && GroqTranscriber.largeV3Gesperrt()) "Large V3 (genauer), derzeit Turbo (Large V3 gesperrt)" else m }) { s.whisperModell = it; GroqTranscriber.sperreAufheben() },
            schalter("woerterbuch_an", "Spracheingabe", "Persönliches Wörterbuch mitsenden", "Nutzt die Wörterbuch-Begriffe bei Groq und offline, damit Eigennamen und Fachwörter richtig geschrieben werden. Bei zu vielen Fehlern ausschalten.", { s.woerterbuchAn }) { s.woerterbuchAn = it },
            freitext("woerterbuch_begriffe", "Spracheingabe", "Wörterbuch-Begriffe", "Die Begriffe des persönlichen Wörterbuchs; ersetzt die ganze Liste.",
                "Begriffe, durch Komma getrennt", { s.woerterbuchBegriffe }) { s.woerterbuchBegriffe = it },

            // ---- Hey Jarvis ----
            schalter("weckwort_an", "Hey Jarvis", "Auf „Hey Jarvis“ lauschen", "Dauerhaft auf das Weckwort hören, auch bei gesperrtem Handy.", { e.weckwortAn }) {
                e.weckwortAn = it; de.frank.jarvis.weckwort.WeckwortDienst.abgleichen(app)
            },
            // ---- Anker (Konferenz-Lautsprecher Anker PowerConf) ----
            Eintrag("anker_auto_verbinden", "Anker", "Zu Hause automatisch verbinden",
                "Ist Bluetooth an und Frank zu Hause (Umkreis), verbindet Jarvis den Anker PowerConf selbst und hält die Verbindung, auch bei gesperrtem Handy: erst alle paar Sekunden, dann seltener; nach 15 Minuten ohne Erfolg kommt eine Meldung mit „Erneut versuchen“. Sind Kopfhörer verbunden, laufen Ton und Mikrofon über sie und der Anker wird getrennt. Der Wert nennt auch den Verbindungsstand.",
                "an oder aus", { (if (e.ankerAutoVerbinden) "an" else "aus") + ", Stand: " + de.frank.jarvis.audio.AnkerVerbindung.zustand.value.text }) {
                e.ankerAutoVerbinden = jaNein(it)
                de.frank.jarvis.audio.AnkerVerbindung.anstossen(app, "Schalter")
                de.frank.jarvis.audio.AnkerVerbindung.zustandAktualisieren(app)
            },
            zahl("anker_radius", "Anker", "Umkreis um Zuhause für den Anker", "In diesem Abstand vom Zuhause gilt Frank als zu Hause, dann verbindet Jarvis den Anker.", 100, 1000, "Meter", { e.ankerRadius }) {
                e.ankerRadius = it; de.frank.jarvis.audio.AnkerVerbindung.umkreisNeu(app)
            },
            schalter("anker_weckwort", "Anker", "Weckwort über den Anker", "Ist der Anker verbunden, hört Jarvis das Weckwort über dessen Mikrofone (Telefon-Profil); im Gespräch kommen die Antworten im Medien-Profil in voller Tonqualität, danach zurück. Ist „Mikrofone des Anker im Gespräch“ aus, schaltet er gleich nach dem Weckwort ins Medien-Profil. Ohne Anker hört weiter das Handy.", { e.ankerWeckwort }) {
                e.ankerWeckwort = it; de.frank.jarvis.weckwort.WeckwortDienst.neuLaden(app)
            },
            zahl("anker_verstaerkung", "Anker", "Mikrofon-Verstärkung fürs Weckwort", "Wie stark Jarvis die Anker-Mikrofone beim Lauschen auf das Weckwort verstärkt, damit auch leise Rufe ankommen; 8 ist das Maximum, laute Rufe werden dabei weich begrenzt. Gilt sofort.", 1, 8, "fach", { e.ankerVerstaerkung }) {
                e.ankerVerstaerkung = it
            },
            zahl("handy_verstaerkung", "Anker", "Handy-Mikrofon-Verstärkung fürs Weckwort", "Wie stark Jarvis das eingebaute Mikrofon von Handy oder Tablet nur beim Lauschen auf das Weckwort verstärkt, etwa damit auch ein geflüstertes Weckwort ankommt; 1 ist normal, 8 das Maximum, laute Rufe werden weich begrenzt. Gilt nicht für die Spracheingabe danach, das Diktat, den Live-Modus und die Anker-Mikrofone. Gilt sofort.", 1, 8, "fach", { e.handyVerstaerkung }) {
                e.handyVerstaerkung = it
            },
            schalter("konferenz_mikrofon_an", "Anker", "Mikrofone des Anker im Gespräch", "Ist der Anker PowerConf verbunden, hört Jarvis im Gespräch nach dem Weckwort und im Live-Modus über dessen Mikrofone zu; die Antworten bleiben in voller Qualität.", { e.konferenzMikrofonAn }) {
                e.konferenzMikrofonAn = it
            },
            stillezeit("weckwort_stille_app", "Stillezeit in der App", "Nach so viel Stille seit Franks letztem Wort schließt das Mikrofon, wenn das Weckwort in der geöffneten App fiel; nicht im Live-Modus. Sagt Frank nur „die Stillezeit“, ist diese gemeint.",
                Einstellungen.STILLE_MAX_MS, { e.stilleInAppMs }) { e.stilleInAppMs = it },
            stillezeit("weckwort_stille_aussen", "Stillezeit außerhalb der App", "Nach so viel Stille seit Franks letztem Wort schließt das Mikrofon, wenn das Weckwort außerhalb der App fiel (App im Hintergrund oder Bildschirm aus); nicht im Live-Modus. Eine Frage darf das Fünffache der Stillezeit dauern, mindestens 2 Minuten, höchstens knapp 10.",
                Einstellungen.STILLE_AUSSEN_MAX_MS, { e.stilleAussenMs }) { e.stilleAussenMs = it },
            auswahl("weckwort_empfindlichkeit", "Hey Jarvis", "Empfindlichkeit", "Wie leicht das Weckwort anspringt und wie großzügig die Stimmerkennung urteilt.",
                { listOf("niedrig" to "Niedrig", "normal" to "Normal", "hoch" to "Hoch", "sehr_hoch" to "Sehr hoch") }, { e.weckwortEmpfindlichkeit }) {
                e.weckwortEmpfindlichkeit = it
                de.frank.jarvis.weckwort.WeckwortDienst.empfindlichkeitUebernehmen(app)
            },
            auswahl("weckwort_art", "Hey Jarvis", "Weckwort", "„Hey Jarvis“ oder die eigene Phrase „${e.weckwortPhrase}“.",
                { listOf("jarvis" to "Hey Jarvis", "phrase" to "Eigene Phrase") }, { e.weckwortArt }) {
                if (e.weckwortArt != it) { e.weckwortArt = it; de.frank.jarvis.weckwort.WeckwortDienst.neuLaden(app) }
            },
            // Wie „Übernehmen“ in der Oberfläche: prüfen, speichern, auf die eigene Phrase umschalten, Weckwort neu laden.
            Eintrag("weckwort_phrase", "Hey Jarvis", "Eigene Phrase", "Das eigene Weckwort, englisch ausgesprochen; drei Wörter mit verschiedenen Anfangslauten erkennt es am sichersten. Setzen schaltet auf die eigene Phrase um.",
                "zwei bis drei englische Wörter, nur A bis Z, z. B. OKAY COMPUTER JARVIS", { e.weckwortPhrase }) { w ->
                val phrase = de.frank.jarvis.weckwort.PhrasenTokens.normiert(w)
                if (phrase.split(' ').size < 2) throw IllegalArgumentException("Bitte mindestens zwei Wörter, besser drei.")
                val zerlegt = try {
                    de.frank.jarvis.weckwort.PhrasenTokens.zerlege(app, phrase)
                } catch (f: Exception) { // no-cancellation-rethrow
                    throw IllegalArgumentException("Das Phrasen-Modell ließ sich nicht laden (${f.message ?: f.javaClass.simpleName}); die alte Phrase bleibt.")
                }
                if (zerlegt == null) throw IllegalArgumentException("Das Modell kennt nur englische Buchstaben A bis Z, ohne Umlaute und Ziffern.")
                e.weckwortPhrase = phrase
                e.weckwortArt = "phrase"
                de.frank.jarvis.weckwort.WeckwortDienst.neuLaden(app)
            },
            // ---- Claude-Weckwort (Einstellungen → Stimme → Claude) ----
            schalter("claude_weckwort", "Claude-Weckwort", "Auf das Claude-Weckwort hören", "Startet bei entsperrtem Handy auf das eigene Claude-Aktivierungswort einen neuen Claude-Chat im Sprachmodus; läuft neben dem Jarvis-Weckwort mit demselben Erkennungsmodell.", { e.claudeWeckwort }) {
                if (it && e.claudeKonflikt) throw IllegalArgumentException("Jarvis nutzt dieselbe Phrase; bitte zuerst ein anderes Claude-Aktivierungswort festlegen.")
                e.claudeWeckwort = it
                if (!it) de.frank.jarvis.weckwort.ClaudeStimmprofil.takeIf { p -> p.lerntAn }?.anlernenAbbrechen()
                de.frank.jarvis.weckwort.ClaudeSprachchat.status.value = ""
                de.frank.jarvis.weckwort.WeckwortDienst.abgleichen(app)
            },
            auswahl("claude_empfindlichkeit", "Claude-Weckwort", "Empfindlichkeit des Claude-Weckworts", "Wie leicht das Claude-Weckwort anspringt und wie großzügig seine Stimmerkennung urteilt, unabhängig von Jarvis; solange nichts gewählt ist, gilt die Stufe von Jarvis.",
                { listOf("niedrig" to "Niedrig", "normal" to "Normal", "hoch" to "Hoch", "sehr_hoch" to "Sehr hoch") }, { e.claudeEmpfindlichkeit }) {
                e.claudeEmpfindlichkeit = it
                de.frank.jarvis.weckwort.WeckwortDienst.empfindlichkeitUebernehmen(app)
            },
            // Wie „Übernehmen“ im Claude-Bereich: prüfen, speichern, Weckwort neu laden.
            Eintrag("claude_phrase", "Claude-Weckwort", "Claude-Aktivierungswort", "Das Wort, auf das Jarvis einen Claude-Sprachchat öffnet, englisch ausgesprochen; drei Wörter mit verschiedenen Anfangslauten erkennt es am sichersten. Eine neue Phrase braucht ein neues Stimm-Anlernen.",
                "zwei bis drei englische Wörter, nur A bis Z, z. B. HEY CLAUDE", { e.claudePhrase }) { w ->
                val phrase = de.frank.jarvis.weckwort.PhrasenTokens.normiert(w)
                if (phrase.split(' ').size < 2) throw IllegalArgumentException("Bitte mindestens zwei Wörter, besser drei.")
                val zerlegt = try {
                    de.frank.jarvis.weckwort.PhrasenTokens.zerlege(app, phrase)
                } catch (f: Exception) { // no-cancellation-rethrow
                    throw IllegalArgumentException("Das Phrasen-Modell ließ sich nicht laden (${f.message ?: f.javaClass.simpleName}); die alte Phrase bleibt.")
                }
                if (zerlegt == null) throw IllegalArgumentException("Das Modell kennt nur englische Buchstaben A bis Z, ohne Umlaute und Ziffern.")
                if (de.frank.jarvis.weckwort.PhrasenTokens.ueberschneidet(phrase, e.weckwortArt, e.weckwortPhrase))
                    throw IllegalArgumentException("Das überschneidet sich mit dem Jarvis-Weckwort. Bitte ein anderes Wort für Claude, ohne „Jarvis“.")
                e.claudePhrase = phrase
                de.frank.jarvis.weckwort.WeckwortDienst.neuLaden(app)
            },

            // ---- Kalender und Wetter ----
            Eintrag("wetter_ort", "Kalender und Wetter", "Ort für die Wettervorhersage", "Für welchen Ort Jarvis das Wetter vorhersagt; der Name wird gesucht wie in der App.",
                "ein Ortsname, z. B. Potsdam", { e.wetterOrt }) { setzeWetterOrt(it) },

            // ---- Losfahr-Meldung ----
            schalter("abfahrt_an", "Benachrichtigungen: Losfahren", "Losfahr-Meldung", "Meldet an Arbeitstagen rechtzeitig vor der nötigen Abfahrt.", { e.abfahrtAn }) { e.abfahrtAn = it; meldungFolgen(de.frank.jarvis.meldung.Meldungsarten.ABFAHRT) },
            schalter("abfahrt_vorlesen", "Benachrichtigungen: Losfahren", "Losfahr-Meldung vorlesen", "Liest die Meldung zusätzlich vor.", { e.abfahrtVorlesen }) { e.abfahrtVorlesen = it },
            vorleseLautstaerke("abfahrt_lautstaerke", "Benachrichtigungen: Losfahren", "Lautstärke der Losfahr-Meldung", "Regler von 20 bis 100 Prozent für die vorgelesene Meldung; 0 = Wie Handy. Bestehende Werte bleiben erhalten.", { e.abfahrtLautstaerke }) { e.abfahrtLautstaerke = it },
            zahl("abfahrt_vorlauf", "Benachrichtigungen: Losfahren", "Vorlauf", "So viele Minuten vor der nötigen Abfahrt kommt die Meldung.", 0, 60, "Minuten", { e.abfahrtVorlauf }) { e.abfahrtVorlauf = it; abfahrtNeu() },
            uhrzeit("erinnerung_ohne_uhrzeit", "Erinnerungen", "Uhrzeit für Erinnerungen ohne Uhrzeit", "Um diese Zeit meldet sich eine neue Erinnerung, die nur ein Datum hat; angezeigt wird trotzdem nur das Datum.", { e.erinnerungOhneUhrzeit }) { e.erinnerungOhneUhrzeit = it },
            uhrzeit("ankunft_nacht", "Losfahr-Meldung", "Ankunft vor dem Nachtdienst", "Wann Frank vor dem Nachtdienst auf Arbeit sein will; danach richtet sich die Losfahr-Meldung.", { e.ankunftNacht }) { e.ankunftNacht = it; abfahrtNeu() },
            uhrzeit("ankunft_tag", "Losfahr-Meldung", "Ankunft vor dem Tagdienst", "Wann Frank vor dem Tagdienst auf Arbeit sein will; danach richtet sich die Losfahr-Meldung.", { e.ankunftTag }) { e.ankunftTag = it; abfahrtNeu() },
            // Wie „Adressen speichern“ in der Oberfläche: speichern und die Losfahr-Meldung neu planen.
            freitext("adresse_zuhause","Losfahr-Meldung", "Adresse Zuhause", "Franks Zuhause: Start der Fahrzeit, wenn der Standort fehlt, und Ziel für „nach Hause“.",
                "eine Adresse, z. B. Straße Hausnummer, PLZ Ort", { e.adresseZuhause }) { e.adresseZuhause = it; abfahrtNeu() },
            freitext("adresse_arbeit","Losfahr-Meldung", "Adresse Arbeit", "Wohin die Losfahr-Meldung vor dem Dienst rechnet.",
                "eine Adresse, z. B. Straße Hausnummer, PLZ Ort", { e.adresseArbeit }) { e.adresseArbeit = it; abfahrtNeu() },
            freitext("adresse_papa","Losfahr-Meldung", "Adresse Papa", "Ziel für „zu Papa“ bei Navigation und Fahrzeit.",
                "eine Adresse, z. B. Straße Hausnummer, PLZ Ort", { e.adressePapa }) { e.adressePapa = it },

            // ---- Programmieren am Rechner ----
            auswahl("rechner_reihenfolge", "Programmieren am Rechner", "Welcher Rechner zuerst",
                "An welchen Rechner Programmieraufträge zuerst gehen; ist er nicht erreichbar, springt der nächste ein (Mac, Windows-PC, Power-PC, Hostinger-Server), sind alle aus oder belegt, die Cloud. Sol 6.2 läuft am Windows-PC, am Power-PC, an einem Sol-fähigen Mac oder auf dem Hostinger-Server.",
                { listOf("mac" to "Mac zuerst", "windows" to "Windows-PC zuerst", "power" to "Power-PC zuerst", "server" to "Hostinger-Server zuerst") }, { e.rechnerReihenfolge.first() }) { e.rechnerReihenfolge = listOf(it) + e.rechnerReihenfolge },
            // ---- E-Mail und GitHub ----
            Eintrag("mail_adresse", "E-Mail (Gmail)", "Gmail-Adresse", "Das Gmail-Konto, über das Jarvis Mails sendet und liest; das App-Passwort gehört zu ihm und wird nur in der App eingetragen.",
                "eine E-Mail-Adresse", { e.mailAdresse }) { w ->
                val adresse = w.trim()
                if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(adresse)) throw IllegalArgumentException("„$w“ ist keine E-Mail-Adresse.")
                e.mailAdresse = adresse
            },
            freitext("repo_name","GitHub-Repo", "Repo", "Welches GitHub-Repo Jarvis mit repo_lesen liest, als Besitzer/Name.",
                "Besitzer/Name, z. B. Pepsi1978/proggs", { e.repoName }) { w ->
                if (!Regex("^[\\w.-]+/[\\w.-]+$").matches(w.trim().removePrefix("https://github.com/").trim('/'))) throw IllegalArgumentException("„$w“ ist kein Repo der Form Besitzer/Name.")
                e.repoName = w
            },

            // ---- Langzeitgedächtnis (Cortex) ----
            schalter("cortex_an", "Langzeitgedächtnis", "Bei jeder Frage mitsuchen", "Jarvis sieht bei jeder Frage nebenher in Franks Vektordatenbank Cortex (Second Brain) nach Passendem; aus = nur auf Verlangen.", { e.cortexAn }) { e.cortexAn = it },
            schalter("cortex_lernen", "Langzeitgedächtnis", "Aus Gesprächen merken", "Was Frank mit Jarvis bespricht und dauerhaft über ihn gilt, landet von selbst in Cortex; Überholtes wird dabei ersetzt.", { e.cortexLernen }) { e.cortexLernen = it },
            schalter("cortex_agenten", "Langzeitgedächtnis", "Auch für Agenten", "Hintergrund-Agenten bekommen Passendes aus Cortex zu ihrem Auftrag.", { e.cortexAgenten }) { e.cortexAgenten = it },
            schalter("cortex_technik", "Langzeitgedächtnis", "Programmierwissen einbeziehen", "Auch Programmier-Almanache und Best Practices aus Cortex, im Alltag meist unnötig.", { e.cortexTechnik }) { e.cortexTechnik = it },
            auswahl("cortex_strenge", "Langzeitgedächtnis", "Wie genau es passen muss", "Streng = nur klare Treffer, Großzügig = auch entfernt Verwandtes.", { Einstellungen.CORTEX_STRENGE }, { e.cortexStrenge }) { e.cortexStrenge = it },
            zahl("cortex_anzahl", "Langzeitgedächtnis", "Einträge je Frage", "So viele Einträge aus Cortex fließen höchstens in eine Antwort ein.", 1, 30, "Einträge", { e.cortexAnzahl }) { e.cortexAnzahl = it },
            zahl("cortex_warten", "Langzeitgedächtnis", "Höchste Wartezeit", "So lange wartet eine Antwort höchstens auf die Suche in Cortex, danach geht es ohne sie weiter.", 300, 5_000, "Millisekunden", { e.cortexWarten }) { e.cortexWarten = it },

            // ---- Tagesauswertung ----
            schalter("auswertung_an", "Tagesauswertung", "Tagesauswertung", "Erstellt regelmäßig die Tagesauswertung.", { e.auswertungAn }) { e.auswertungAn = it; zeitplanNeu() },
            zahl("auswertung_abstand", "Tagesauswertung", "Abstand", "Alle wie viele Stunden die Auswertung läuft.", 1, 12, "Stunden", { e.auswertungAbstand }) { e.auswertungAbstand = it; zeitplanNeu() },
            schalter("auswertung_schlafpause", "Tagesauswertung", "Schlafpause", "Ruht, solange Frank laut Dienstplan schläft.", { e.auswertungSchlafpause }) { e.auswertungSchlafpause = it; zeitplanNeu() },
            schalter("auswertung_deutung", "Tagesauswertung", "Deutung schreiben", "Das Modell schreibt eine Deutung; aus = nur Daten abgleichen.", { e.auswertungDeutung }) { e.auswertungDeutung = it },
            auswahl("auswertung_profil", "Tagesauswertung", "Ausführlichkeit", "Wie ausführlich die Tagesauswertung geschrieben wird (Kurz, auch Schnellprofil genannt, Normal oder Gründlich); gilt ab der nächsten Auswertung.",
                { Einstellungen.AUSWERTUNG_PROFILE.map { it.first to it.second } }, { e.auswertungProfil },
                zweitnamen = { listOf(Einstellungen.AUSWERTUNG_KURZ to "Schnell", Einstellungen.AUSWERTUNG_KURZ to "Schnellprofil") }) { e.auswertungProfil = it },
            schalter("auswertung_lernen", "Tagesauswertung", "Aus Tagebuch und Gesprächen lernen", "Verdichtet alte Monate, notiert neue Tatsachen über Frank aus Tagebuch und Gesprächen und prüft und räumt das Gelernte etwa alle sechs Stunden auf (Bericht unter Live-Gedächtnis).", { e.auswertungLernen }) { e.auswertungLernen = it; de.frank.jarvis.gedaechtnis.Lernlauf.stelleWecker(context) },
            zahl("auswertung_pro_tag", "Tagesauswertung", "Automatische Auswertungen pro Tag", "Höchstens so viele automatische Tagesauswertungen je Tag, gezählt ab der Startzeit im eingestellten Abstand; 0 = alle Läufe des Rasters. Von Hand oder per Sprache angestoßene zählen nicht mit.", 0, 12, "pro Tag", { e.auswertungProTag }) { e.auswertungProTag = it; zeitplanNeu() },
            uhrzeit("auswertung_start", "Tagesauswertung", "Startzeit", "Ab dieser Uhrzeit rechnet Jarvis den Abstand: 18:00 und alle 12 Stunden ergibt 18 und 6 Uhr.", { e.auswertungStart }) { e.auswertungStart = it; zeitplanNeu() },

            // ---- Biomarker ----
            schalter("bio_whoop_an", "Biomarker", "Whoop abrufen", "Holt Erholung, HRV, Ruhepuls, Schlaf und Belastung vom Whoop-Band. Aus = pausiert: nicht gefragt, keine Störungsmeldung, die gespeicherten Werte bleiben.", { e.bioQuelleAn("whoop") }) { e.setzeBioQuelleAn("whoop", it) },
            schalter("bio_oura_an", "Biomarker", "Oura abrufen", "Holt Readiness, Schlafscore, Resilienz und Aktivität vom Oura-Ring. Aus = pausiert.", { e.bioQuelleAn("oura") }) { e.setzeBioQuelleAn("oura", it) },
            schalter("bio_waage_an", "Biomarker", "Waage abrufen", "Liest die letzte Körpermessung der Waage aus der Zepp-App. Ohne WLAN zu Hause liefert sie nichts Neues; das ist nur ein Hinweis und hält nichts auf. Aus = pausiert.", { e.bioQuelleAn("waage") }) { e.setzeBioQuelleAn("waage", it) },
            schalter("bio_training_an", "Biomarker", "Trainings abrufen", "Liest Trainings aus Health Connect (Amazfit, Polar). Aus = pausiert.", { e.bioQuelleAn("training") }) { e.setzeBioQuelleAn("training", it) },

            schalter("bio_abruf_auswertung", "Biomarker", "Vor der Tagesauswertung aktualisieren", "Holt vor jeder Tagesauswertung erst alle Quellen ab und wartet auf frisch berechnete Werte.", { e.bioAbrufVorAuswertung }) { e.bioAbrufVorAuswertung = it },
            zahl("bio_wartezeit", "Biomarker", "Höchste Wartezeit vor der Auswertung", "So lange wartet die Tagesauswertung höchstens auf den Abruf; danach beginnt sie mit dem gekennzeichneten bisherigen Stand.", 30, 300, "Sekunden", { e.bioWartezeit }) { e.bioWartezeit = it },
            schalter("bio_schlaf_abwarten", "Biomarker", "Auf berechneten Schlaf warten", "Ist der neueste Whoop-Schlaf noch nicht fertig berechnet, fragt Jarvis innerhalb der Wartezeit noch einmal nach.", { e.bioSchlafAbwarten }) { e.bioSchlafAbwarten = it },
            zahl("bio_vergleich_tage", "Biomarker", "Vergleichszeitraum", "Mit wie vielen Tagen davor Jarvis die aktuellen Werte vergleicht, wenn nichts anderes gefragt ist.", 7, 365, "Tage", { e.bioVergleichTage }) { e.bioVergleichTage = it },
            zahl("bio_veraltet_tage", "Biomarker", "Warnung bei alten Werten", "Ab so vielen Tagen ohne neue Werte von Band oder Ring meldet Jarvis, dass die Hersteller-App nicht abgeglichen hat.", 1, 14, "Tage", { e.bioVeraltetTage }) { e.bioVeraltetTage = it },
            freitext("bio_ausgelassen", "Biomarker", "Ausgelassene Messgrößen", "Messgrößen, die Jarvis nie nennt oder auswertet, mit Komma getrennt (Kennungen aus dem Biomarker-Katalog, z. B. spo2). „keine“ = alle zeigen.", "Kennungen mit Komma oder keine", { e.bioAusgelassen.ifEmpty { "keine" } }) { e.bioAusgelassen = if (norm(it) == "keine") "" else it },

            // ---- Geräte ----
            schalter("geraeteabgleich_an", "Geräte", "Abgleich zwischen Handy und Tablet", "Hält Aufgaben, Ziele, Ideen, Epigenetik-Recherchen und Stack-Labor sowie Jarvis' Gedächtnis und Gespräche auf Handy und Tablet gleich: Der jüngere Stand gilt auf beiden Geräten. Aus = jedes Gerät behält seinen eigenen Stand.", { e.geraeteAbgleichAn }) { e.geraeteAbgleichAn = it },

            // ---- Timer ----
            schalter("timer_wecker", "Benachrichtigungen: Timer", "Timer klingelt wie ein Wecker", "An = Wecker bis zum Ausschalten, aus = normale Benachrichtigung. Ton und Vorlesen sind unabhängig davon einstellbar.", { e.timerWecker }) { e.timerWecker = it },
            schalter("timer_vibration", "Benachrichtigungen: Timer", "Vibration", "Vibriert beim Klingeln.", { e.timerVibration }) { e.timerVibration = it },
            zahl("timer_lautstaerke", "Benachrichtigungen: Timer", "Lautstärke des Wecktons", "In Prozent der Wecker-Lautstärke des Handys.", 10, 100, "Prozent", { e.timerLautstaerke }) { e.timerLautstaerke = it },
            zahl("timer_schlummern", "Benachrichtigungen: Timer", "Schlummern", "Minuten für „Schlummern“.", 1, 30, "Minuten", { e.timerSchlummern }) { e.timerSchlummern = it },
            zahl("timer_klingel_max", "Benachrichtigungen: Timer", "Höchstens klingeln", "Danach bleibt eine stille Meldung; 0 = bis zum Ausschalten.", 0, 60, "Minuten", { e.timerKlingelMax }) { e.timerKlingelMax = it },

            // ---- Benachrichtigungen: je Meldungsart aus derselben Liste wie der Bildschirm; Felder mit alten Kennungen stehen oben ----
            *meldungsEintraege().toTypedArray(),
            *helferEintraege().toTypedArray(),
            *kaffeeEintraege().toTypedArray(),
            *lichtEintraege().toTypedArray(),
            *goveeEintraege().toTypedArray(),
            schalter("meldung_ruhe_an", "Benachrichtigungen", "Ruhezeit", "In der Ruhezeit kommen Agenten, Ablage, Programmieraufträge und Update-Ansagen lautlos, ohne Vorlesen und Wecker.", { e.meldungRuheAn }) { e.meldungRuheAn = it },
            uhrzeit("meldung_ruhe_von", "Benachrichtigungen", "Ruhezeit beginnt", "Ab dieser Uhrzeit gilt die Ruhezeit.", { e.meldungRuheVon }) { e.meldungRuheVon = it },
            uhrzeit("meldung_ruhe_bis", "Benachrichtigungen", "Ruhezeit endet", "Bis zu dieser Uhrzeit gilt die Ruhezeit.", { e.meldungRuheBis }) { e.meldungRuheBis = it },
            schalter("meldung_inhalt_verbergen", "Benachrichtigungen", "Auf dem Sperrbildschirm ausblenden", "Agenten, Ablage, Programmieraufträge und Losfahren erscheinen erst nach dem Entsperren.", { e.meldungInhaltVerbergen }) { e.meldungInhaltVerbergen = it },

            // ---- Modell ----
            auswahl("anbieter", "Modell", "Anbieter", "OpenAI (über das ChatGPT-Konto) oder Anthropic (Claude, über den Anthropic-API-Schlüssel); nimmt dort das zuletzt gewählte Modell.",
                { de.frank.jarvis.auth.KiAnbieter.entries.map { it.name to it.label } }, { e.modell.anbieter.name }) { w ->
                val m = e.letztesModell(de.frank.jarvis.auth.KiAnbieter.valueOf(w)); e.modell = m; e.denkstufe = m.normalizeEffort(e.denkstufe)
            },
            auswahl("modell", "Modell", "Modell", "Das Sprachmodell, mit dem Jarvis denkt: GPT-Modelle von OpenAI oder Claude-Modelle von Anthropic.",
                { CodexModel.entries.map { it.name to it.label } }, { e.modell.name }) { w ->
                val m = CodexModel.valueOf(w); e.modell = m; e.denkstufe = m.normalizeEffort(e.denkstufe)
            },
            auswahl("denkstufe", "Modell", "Denkstufe", "Wie gründlich das Modell nachdenkt.",
                { e.modell.supportedEfforts.map { it.name to it.titel(e.modell) } }, { e.denkstufe.name },
                { ReasoningEffort.entries.flatMap { st -> listOf(st.name to st.label, st.name to st.anthropicLabel) } }) { e.denkstufe = ReasoningEffort.valueOf(it) },
            auswahl("schrittlimit", "Modell", "Schrittlimit pro Anfrage", "Höchstens so viele Bearbeitungsrunden samt Werkzeugaufrufen je Anfrage, im Chat und bei allen Agenten; Unbegrenzt hebt nur dieses Limit auf (Zeitlimit und Abbrechen gelten weiter) und kann mehr kosten und länger dauern.",
                { Einstellungen.SCHRITTLIMITS.map { it.toString() to Einstellungen.schrittlimitLabel(it) } }, { e.schrittlimit.toString() }) { e.schrittlimit = it.toInt() },
            auswahl("tokenlimit", "Modell", "Tokenlimit pro Aufgabe", "So viele Token (Denken samt Text) darf eine Aufgabe im Chat oder ein Agent verbrauchen, bei allen Modellen. Ist es erreicht, fragt Jarvis, ob er weitermachen soll: Weiter gibt noch einmal so viele Token, Abbrechen schreibt einen Zwischenstand. Die Tagesauswertung ist ausgenommen.",
                { Einstellungen.TOKENLIMITS.map { it.toString() to Einstellungen.tokenlimitLabel(it) } }, { e.tokenlimit.toString() }) { e.tokenlimit = it.toInt() },

            // ---- Darstellung ----
            auswahl("modus", "Darstellung", "Hell oder dunkel", "Helles oder dunkles Design. Automatisch wechselt abends bei Sonnenuntergang (Beginn der Dämmerung) auf dunkel und morgens mit Beginn der Morgendämmerung auf hell, für Berlin.",
                { listOf("system" to "Automatisch", "hell" to "Hell", "dunkel" to "Dunkel") }, { e.modus }) { e.modus = it },
            zahl("leiste_wischen", "System", "Wischempfindlichkeit der Seitenleiste", "Wie weit man von links nach rechts wischen muss, damit sich die Gesprächsleiste öffnet; 0 = leicht (kurzer Wisch), 100 = schwer (langer Wisch).", 0, 100, "Prozent", { e.leistenWischen }) { e.leistenWischen = it },
            auswahl("design", "Darstellung", "Farbdesign", "Blau (Jarvis) oder Gold (wie Geniale Ideen).",
                { listOf("blau" to "Blau", "gold" to "Gold") }, { e.design }) { e.design = it },
            auswahl("antwort_design", "UI", "Antwortdesign",
                "Klassisch zeigt Antworten im Chat als Text wie bisher. Dynamisch (Google A2UI) baut nach jeder längeren Antwort, getippt wie gesprochen, eine eigene Oberfläche mit farbigen Karten, großen Kennzahlen, Fortschrittsbalken und -ringen, Kreis- und Verlaufsdiagrammen, Tabellen, Bildern und Vergleichen; der vollständige Text bleibt aufklappbar. Die Sprachausgabe bleibt in beiden Designs gleich. Umschalten wirkt sofort, auch auf alte Antworten mit Layout.",
                { listOf("klassisch" to "Klassisch", "dynamisch" to "Dynamisch") }, { e.antwortDesign },
                { listOf("dynamisch" to "Dynamisch (Google A2UI)", "dynamisch" to "A2UI", "dynamisch" to "Google A2UI", "dynamisch" to "Dynamisches Design", "klassisch" to "Klassisches Design", "klassisch" to "Text", "klassisch" to "Jarvis klassisch") }) { e.antwortDesign = it },
            auswahl("start_reihenfolge", "Darstellung", "Oberster Bereich auf dem Startbildschirm",
                "Welcher Bereich auf dem Startbildschirm ganz oben steht; die übrigen behalten ihre Reihenfolge darunter. Frei umordnen lassen sie sich auch per langem Druck auf ihren Titel.",
                { de.frank.jarvis.data.START_BEREICHE.map { it to (de.frank.jarvis.data.START_BEREICH_NAMEN[it] ?: it) } }, { e.startReihenfolge.first() }) { e.startReihenfolge = listOf(it) + e.startReihenfolge },
            auswahl("tools_reihenfolge", "Tools", "Erstes Werkzeug im Bereich Tools",
                "Welches Werkzeug im Reiter „Tools“ ganz vorn steht; die übrigen behalten ihre Reihenfolge dahinter. Frei umordnen lassen sie sich dort per Drag-and-drop.",
                { de.frank.jarvis.data.TOOLS_REIHENFOLGE.map { it to (de.frank.jarvis.data.TOOL_NAMEN[it] ?: it) } }, { e.toolsReihenfolge.first() }) { e.toolsReihenfolge = listOf(it) + e.toolsReihenfolge },
            auswahl("ablage_ansicht", "Darstellung", "Ansicht der Ablage", "Wie die Ablage ihre Dateien zeigt.",
                { listOf("gross" to "Große Kacheln", "mittel" to "Mittlere Kacheln", "klein" to "Kleine Kacheln", "details" to "Details", "liste" to "Liste") }, { e.ablageAnsicht }) { e.ablageAnsicht = it },
            auswahl("ablage_sortierung", "Ablage", "Sortierung der Ablage", "Wonach die Ablage ihre Einträge ordnet; nach Quelle heißt nach der Jarvis-Version, von der sie stammen.",
                { listOf("neueste" to "Neueste zuerst", "aelteste" to "Älteste zuerst", "name" to "Name A–Z", "groesse" to "Größte zuerst", "quelle" to "Nach Quelle") }, { e.ablageSortierung }) { e.ablageSortierung = it },
            auswahl("ablage_quellen", "Ablage", "Welche Quelle zuerst", "Welche Jarvis-Version (Handy, Tablet, Mac, Windows HP, Power-PC) beim Sortieren nach Quelle zuerst steht; die übrigen behalten ihre Reihenfolge dahinter. Frei umordnen lassen sie sich in der App.",
                { de.frank.jarvis.ablage.AblageQuellen.zuerstOptionen }, { de.frank.jarvis.ablage.AblageQuellen.erste(e.ablageQuellen) }) { e.ablageQuellen = de.frank.jarvis.ablage.AblageQuellen.mitZuerst(e.ablageQuellen, it) },
            zahl("atem_geraeusch_lautstaerke", "Atemübungen", "Lautstärke des Atemgeräuschs", "Regler für das Ein- und Ausatemgeräusch in den Atemübungen: 0 = aus, 50 = leises Nebengeräusch (Standard), 100 = so laut wie die Stimme.", 0, 100, "Prozent", { e.atemGeraeuschLautstaerke }) { e.atemGeraeuschLautstaerke = it; de.frank.jarvis.atem.AtemSitzung.pegelSetzen(it / 100f, speichern = false) },
            Eintrag(
                "mentalitaet_pause_sekunden",
                "Mentalität",
                "Pause zwischen Sätzen",
                "Nach dem Vorlesen eines Satzes im Bereich „Mentalität“ bleibt diese Zeit zum eigenen Lesen, bevor die Wiedergabe fortgesetzt wird (Standard: ${de.frank.jarvis.mentalitaet.STANDARD_PAUSE_SEKUNDEN} Sekunden, gilt ab der nächsten Pause sofort).",
                "${de.frank.jarvis.mentalitaet.MIN_PAUSE_SEKUNDEN} bis ${de.frank.jarvis.mentalitaet.MAX_PAUSE_SEKUNDEN} Sekunden (oder „standard“)",
                { "${e.mentalitaetPauseSekunden} Sekunden" },
            ) { w ->
                e.mentalitaetPauseSekunden = de.frank.jarvis.mentalitaet.parseMentalitaetPauseSekunden(w)
            },
            zahl("mentalitaet_lautstaerke", "Mentalität", "Vorleselautstärke", "Lautstärke nur für das Vorlesen der mentalen Sätze in „Mentalität“ (Standard: ${de.frank.jarvis.mentalitaet.STANDARD_MENTAL_LAUTSTAERKE} Prozent, 0 = stumm); ändert weder die Systemlautstärke noch andere Ansagen und gilt ab dem nächsten Satz.", 0, 100, "Prozent", { e.mentalitaetLautstaerke }) { e.mentalitaetLautstaerke = it; de.frank.jarvis.mentalitaet.MentalitaetSpieler.lautstaerkeAnwenden(it) },
            schalter("mentalitaet_sleep_timer", "Mentalität", "Sleep-Timer", "Beendet das kontinuierliche Vorlesen der mentalen Sätze nach der eingestellten Dauer ab Vorlesestart automatisch und ohne Ton, auch im Hintergrund und bei gesperrtem Bildschirm; aus = Endlosschleife wie bisher.", { e.mentalitaetSleepTimer }) { e.mentalitaetSleepTimer = it },
            zahl("mentalitaet_sleep_minuten", "Mentalität", "Dauer des Sleep-Timers", "Nach so vielen Minuten ab Vorlesestart endet das Vorlesen bei „Mentalität“, wenn der Sleep-Timer an ist (Standard: ${de.frank.jarvis.mentalitaet.STANDARD_SLEEP_MINUTEN} Minuten, gilt auch für eine laufende Session).", de.frank.jarvis.mentalitaet.MIN_SLEEP_MINUTEN, de.frank.jarvis.mentalitaet.MAX_SLEEP_MINUTEN, "Minuten", { e.mentalitaetSleepMinuten }) { e.mentalitaetSleepMinuten = it },
            schalter("prompts_nach_quelle", "Ablage", "Prompts nach Quelle sortieren", "Zeigt die Prompts nach ihrer Jarvis-Version sortiert statt in der eigenen Reihenfolge.", { e.promptsNachQuelle }) { e.promptsNachQuelle = it },

            // ---- System ----
            schalter("dienst_an", "System", "Bereitschaft im Hintergrund", "Jarvis läuft im Hintergrund (Plugin, Signale, Weckwort). Ausschalten nur in der App, sonst wäre Jarvis danach nicht mehr erreichbar.", { e.dienstAn }) {
                if (!it) throw IllegalArgumentException("Die Bereitschaft schalte ich nicht selbst ab, sonst wäre ich danach nicht mehr erreichbar. Das geht in der App unter Einstellungen → System.")
                e.dienstAn = true; de.frank.jarvis.dienst.JarvisDienst.abgleichen(app)
            },
            schalter("app_sperre", "System", "App-Sperre", "App nur mit Fingerabdruck öffnen. Ausschalten nur in der App selbst.", { e.appSperre }) {
                if (!it) throw IllegalArgumentException("Die App-Sperre schalte ich aus Sicherheitsgründen nicht per Zuruf ab. Das geht in der App unter Einstellungen → System.")
                e.appSperre = true
            },
        )
    }

    fun bereiche(): List<String> = eintraege.map { it.bereich }.distinct()

    fun beschreibe(bereich: String): String {
        val auswahl = if (bereich.isBlank()) eintraege else eintraege.filter { norm(it.bereich) == norm(bereich) || norm(it.bereich).contains(norm(bereich)) || norm(bereich).contains(norm(it.bereich)) }
        if (auswahl.isEmpty()) return "Den Bereich „$bereich“ kenne ich nicht. Es gibt: ${bereiche().joinToString(", ")}."
        return auswahl.groupBy { it.bereich }.entries.joinToString("\n\n") { (b, liste) ->
            "## $b\n" + liste.joinToString("\n") { "- ${it.titel} [${it.kennung}]: ${runCatching { it.lesen() }.getOrDefault("?")} — ${it.beschreibung} Werte: ${it.werte}." }
        }
    }

    private companion object {
        val ORTSSUCHE: okhttp3.OkHttpClient = okhttp3.OkHttpClient.Builder().connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS).readTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build()
        /** Für Folgeaktionen, auf die die Antwort nicht warten muss. */
        val NEBENHER = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    }

    /** first = geklappt, second = Antwort in einem Satz. */
    fun setze(kennung: String, wert: String): Pair<Boolean, String> {
        val k = norm(kennung)
        // Genau, dann mit Leerzeichen oder Bindestrich statt Unterstrich, dann eindeutig als Anfang der Kennung (ab 6 Zeichen) oder als Teil des Titels (ab 4).
        val k2 = k.replace(Regex("[\\s-]+"), "_")
        val eintrag = eintraege.firstOrNull { it.kennung == k || it.kennung == k2 } ?: eintraege.firstOrNull { norm(it.titel) == k }
            ?: eintraege.filter { k2.length >= 6 && it.kennung.startsWith(k2) }.singleOrNull()
            ?: eintraege.filter { k.length >= 4 && norm(it.titel).contains(k) }.singleOrNull()
            ?: return false to "Eine Einstellung „$kennung“ gibt es nicht. Lies erst die Liste mit aktion lesen."
        if (wert.isBlank()) return false to "Für „${eintrag.titel}“ fehlt der Wert. Möglich: ${eintrag.werte}."
        return try {
            eintrag.setzen(wert)
            true to "${eintrag.titel}: jetzt ${eintrag.lesen()}."
        } catch (f: IllegalArgumentException) {
            false to "${eintrag.titel}: ${f.message}"
        } catch (f: Exception) { // no-cancellation-rethrow
            // Wert geprüft und gespeichert, aber die Folgeaktion (Dienst, Zeitplan, Weckwort …) scheiterte: das melden,
            // statt die Änderung als fehlgeschlagen auszugeben und die weiteren Änderungen abzubrechen.
            de.frank.jarvis.observability.Logbuch.fehler("Einstellung $k", f)
            true to "${eintrag.titel}: gesetzt (jetzt ${runCatching { eintrag.lesen() }.getOrDefault("?")}), Folgeaktion fehlgeschlagen: ${f.message ?: f.javaClass.simpleName}"
        }
    }
}
