package de.frank.jarvis.weckwort

import android.content.Context
import android.util.Log
import de.frank.jarvis.observability.Logbuch
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Franks Stimmprofil für „Hey Jarvis“: Ein zweiter Prüfschritt nach dem Weckwort-Modell, wie die „custom verifier“
 * von openWakeWord, nur ohne Training auf dem PC.
 *
 * Beim Anlernen sagt Frank fünfzehnmal „Hey Jarvis“ (nah bis fünf Meter, schnell, leise, laut, aus allen Richtungen); gespeichert werden jeweils die 16 Einbettungen (1536 Werte), über
 * die das Modell geurteilt hat. Später zählt ein Treffer nur, wenn er einer dieser Proben ähnlich genug ist (Kosinus,
 * vorher um den Hintergrund bereinigt, damit nicht alles gleich ähnlich wirkt) und keinem gelernten Fehlalarm näher
 * liegt. Die Schwelle ergibt sich aus den Proben selbst: so ähnlich, wie sich Franks eigene Proben untereinander sind,
 * mit etwas Spielraum.
 *
 * Trainiert wird in Runden zu je fünfzehn Proben (ab 1.8.1218): Jede weitere Runde, etwa im Auto mit laufender Klimaanlage,
 * kommt zu den vorhandenen Proben hinzu, alle zusammen gelten für die Erkennung. Nur [StimmprofilSpeicher.loeschen] setzt zurück.
 *
 * Fehlalarme lernt Jarvis von allein: Kommt nach dem Piepton nichts, hat ihn wohl niemand gemeint.
 */
object Stimmprofil : StimmprofilSpeicher("weckwort_stimme.json", "jarvis", "Stimmprofil") {
    /** So viele Proben braucht das Anlernen: 1–5 nah, 6–10 aus etwa zwei Metern, 11–15 aus etwa fünf Metern. */
    const val ANLERN_ZIEL = ANLERN_ZIEL_WERT
    /**
     * Darunter fängt CAM++ an, fremde Stimmen durchzulassen (gemessen am Wert zur Mitte, 0,40). Der Wert aus den drei
     * ähnlichsten Einzelproben liegt für Fremde etwas höher, daher 0,45. Darunter nur Einzelrufe bei „Sehr hoch“ und der Nachdruck
     * bei „Hoch“/„Sehr hoch“ ([kurzerRufBoden], [nachdruckBoden]).
     */
    const val STIMM_BODEN = STIMM_BODEN_WERT
    /** Boden für kurze Einzelrufe bei „Sehr hoch“: Im Nachspielen des Protokolls ließ er 7 abgewiesene Rufe von Frank durch, keinen fremden. */
    const val STIMM_BODEN_KURZ = STIMM_BODEN_KURZ_WERT
    /** Bis so viele Sekunden Sprache im Ton gilt ein Ruf als kurzer Einzelruf (Frank meist 0,9 bis 1,6 s, Fernseher über 2 s). */
    const val KURZ_RUF_S = KURZ_RUF_S_WERT
}

/**
 * Eigenes Stimmprofil für das Claude-Weckwort (Einstellungen → Claude), angelernt genau wie das von Jarvis, aber in eigener Datei:
 * Ein Claude-Training darf Franks Jarvis-Profil nie überschreiben. Schlüssel „claude:<PHRASE>“, eine neue Phrase braucht neue Proben.
 */
object ClaudeStimmprofil : StimmprofilSpeicher("weckwort_stimme_claude.json", "claude:HEY CLAUDE", "ClaudeStimmprofil", stimmenJePhrase = true)

private const val ANLERN_ZIEL_WERT = 15
private const val MIN_PROBEN = 3
private const val MIN_STIMMEN = 5
/** So viele Trainingsrunden je Weckwort (300 Proben, rund eine Stunde Einsprechen): Darüber würde die Profildatei zu groß. */
private const val MAX_RUNDEN = 20
private const val MAX_FEHLALARME = 40
/** So viel ähnlicher als Franks Proben darf ein gelernter Fehlalarm sein, ohne Frank selbst auszusperren. */
private const val FEHLALARM_SPIEL = 0.03f
private const val STIMM_BODEN_WERT = 0.45f
private const val STIMM_BODEN_KURZ_WERT = 0.38f
private const val KURZ_RUF_S_WERT = 1.6f

/** Ein angelerntes Weckwort-Profil mit eigener Datei ([Stimmprofil] für Jarvis, [ClaudeStimmprofil] für Claude). */
open class StimmprofilSpeicher(
    private val dateiname: String, private val standardSchluessel: String, private val TAG: String,
    /** Die Stimm-Fingerabdrücke gelten nur für die angelernte Phrase (Claude: sie entscheiden dort allein, mit strengen Schwellen). */
    private val stimmenJePhrase: Boolean = false,
) {
    data class Stand(
        val proben: Int, val fehlalarme: Int, val anlernen: Int?, val letzteAehnlichkeit: Float?, val letzteSchwelle: Float?,
        /** Angelernte Stimm-Fingerabdrücke (echte Stimmerkennung); ab fünf entscheidet sie allein. */
        val stimmen: Int = 0,
        val letzteStimme: Float? = null,
        val stimmSchwelle: Float? = null,
        /** Abgeschlossene Trainingsrunden; ihre Proben gelten alle zusammen. */
        val runden: Int = 0,
        /** Genug Stimm-Fingerabdrücke: Die Stimmerkennung entscheidet. */
        val stimmeAktiv: Boolean = false,
        /** Training einer anderen Phrase (Proben, Runden, Name): Es ruht und bleibt, bis Frank es zurücksetzt. */
        val andereProben: Int = 0, val andereRunden: Int = 0, val anderePhrase: String = "",
    )

    private val _stand = MutableStateFlow(Stand(0, 0, null, null, null))
    val stand: StateFlow<Stand> = _stand.asStateFlow()

    /** Stimm-Fingerabdrücke ([SprecherErkenner]); gelten unabhängig von der Phrase, denn sie erkennen die Person. */
    @Volatile private var stimmen: List<FloatArray> = emptyList()
    /** Zu jeder Stimme in [stimmen] die Trainingsrunde (ab 1), aus der sie stammt: Jede Runde hat ihre eigene Mitte ([stimmWert]). */
    @Volatile private var stimmRunden: List<Int> = emptyList()
    @Volatile private var runden = 0
    @Volatile private var neueStimmen: MutableList<FloatArray>? = null

    /** Echte Stimmerkennung angelernt: Sie entscheidet, ob Frank spricht. */
    val stimmeAktiv: Boolean get() = stimmen.size >= MIN_STIMMEN && (!stimmenJePhrase || gespeicherterSchluessel == schluessel)

    /** Ergebnis der Stimmerkennung, auch fürs Protokoll. [dauer]: Sekunden Sprache im Fingerabdruck. */
    data class StimmPruefung(val ok: Boolean, val aehnlich: Float, val schwelle: Float, val dauer: Float? = null, val einzelruf: Boolean = false)

    /**
     * So viel tiefer liegt die Stimm-Schwelle je Empfindlichkeit (aus den Einstellungen). Bis 17.10.2026 wirkte die
     * Empfindlichkeit nur aufs Weckwort-Modell, Franks schnelle Rufe scheiterten aber an der Stimmerkennung.
     */
    @Volatile var schwellenAbzug = 0f

    /**
     * Boden der Stimm-Schwelle für Einzelrufe (kurz und mit ruhigem Vorlauf, siehe WeckwortDienst), bei Empfindlichkeit „Sehr hoch“
     * [STIMM_BODEN_KURZ], sonst [STIMM_BODEN]. Im Protokoll (14.10. bis 22.11.2026) lagen Franks leise und schnelle Rufe bei
     * 0,26 bis 0,44 und kurzer Sprache, Fernseher und Fremde bei 0,11 bis 0,24 mit meist über 2 s durchgehender Sprache.
     */
    @Volatile var kurzerRufBoden = STIMM_BODEN_WERT
        private set
    /**
     * Ab hier zählt ein abgewiesener Einzelruf als knapp (Nachdruck): „Sehr hoch“ 0,25 (Franks wiederholte leise Rufe ab 0,26),
     * „Hoch“ 0,33, sonst [STIMM_BODEN] (dann greift der Nachdruck praktisch nicht, wie bis 1.8.902).
     */
    @Volatile var nachdruckBoden = STIMM_BODEN_WERT
        private set

    /** Übernimmt die Empfindlichkeit aus den Einstellungen für Einzelruf-Boden und Nachdruck. */
    fun empfindlichkeitSetzen(empfindlichkeit: String) {
        kurzerRufBoden = if (empfindlichkeit == "sehr_hoch") STIMM_BODEN_KURZ_WERT else STIMM_BODEN_WERT
        nachdruckBoden = when (empfindlichkeit) { "sehr_hoch" -> 0.25f; "hoch" -> 0.33f; else -> STIMM_BODEN_WERT }
    }

    /** Ist das Franks Stimme? null = keine Stimmerkennung angelernt oder zu wenig Sprache in der Aufnahme. */
    fun pruefeStimme(fingerabdruck: FloatArray?, dauer: Float? = null, einzelruf: Boolean = false): StimmPruefung? {
        if (!stimmeAktiv || fingerabdruck == null) return null
        val (s, r) = synchronized(this) { stimmen to stimmRunden }
        if (s.isEmpty()) return null
        val aehnlich = StimmVergleich.wert(fingerabdruck, s, r)
        // Kurze Rufe (schnell gesprochen, unter 1,2 s Sprache) geben CAM++ wenig Stimme: bis zu 0,04 Spielraum.
        val kurz = dauer?.let { (1.2f - it).coerceIn(0f, 0.4f) * 0.1f } ?: 0f
        val boden = if (einzelruf) kurzerRufBoden else STIMM_BODEN_WERT
        val schwelle = maxOf(stimmSchwelle(s, r) - schwellenAbzug - kurz, boden)
        val ok = aehnlich >= schwelle
        _stand.value = _stand.value.copy(letzteStimme = aehnlich, stimmSchwelle = schwelle)
        Log.i(TAG, "Stimme ${"%.3f".format(aehnlich)}, Schwelle ${"%.3f".format(schwelle)}, Sprache ${dauer?.let { "%.2f s".format(it) }} → ${if (ok) "Frank" else "fremde Stimme"}")
        return StimmPruefung(ok, aehnlich, schwelle, dauer, einzelruf)
    }

    /**
     * Schwelle der Stimmerkennung aus Franks eigenen Proben: Wie ähnlich ist jede Probe den übrigen? Die geringste
     * davon (meist eine aus fünf Metern), mit etwas Spielraum. Nie über 0,55: Schnell gesprochen lag Frank am 15. bis
     * 17.10.2026 oft bei 0,53 bis 0,60 und scheiterte an der alten Grenze 0,60. Nie unter [STIMM_BODEN].
     */
    private fun stimmSchwelle(s: List<FloatArray>, runden: List<Int>): Float {
        // Hängt nur an den Proben: einmal je Profil rechnen, nicht bei jedem Treffer (n² Kosinusse).
        schwellenMerker?.let { (liste, wert) -> if (liste === s) return wert }
        val min = StimmVergleich.geringsterEigener(s, runden)
        return (min - 0.10f).coerceIn(STIMM_BODEN_WERT, 0.55f).also { schwellenMerker = s to it }
    }
    @Volatile private var schwellenMerker: Pair<List<FloatArray>, Float>? = null

    @Volatile private var proben: List<FloatArray> = emptyList()
    @Volatile private var fehl: List<FloatArray> = emptyList()
    /** Langsam gleitender Mittelwert der Einbettungen ohne Weckwort: der „Hintergrund“. */
    @Volatile private var hintergrund: FloatArray? = null
    private var hintergrundSeitSpeichern = 0
    /** Beim Anlernen gesammelte Proben; null = es wird nicht angelernt. */
    @Volatile private var neu: MutableList<FloatArray>? = null
    /** Erst gesetzt, wenn das Laden fertig ist: Vorher würde [speichern] ein leeres Profil über die Datei schreiben. */
    @Volatile private var datei: File? = null
    @Volatile private var ladeStart = false
    /** Vor dem Ende des Ladens geändert (Anlernen, Löschen): Dann gilt die Änderung, nicht die alte Datei. */
    @Volatile private var geaendert = false
    /** Lesen und Schreiben der Profildatei laufen hier, nie auf dem Hauptfaden oder im Audiofaden. */
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "jarvis-$TAG").apply { isDaemon = true } }

    /** Für welches Weckwort das Profil gilt („jarvis“ oder „phrase:OKAY COMPUTER JARVIS“): Eine neue Phrase braucht neue Proben. */
    @Volatile private var gespeicherterSchluessel = standardSchluessel
    @Volatile var schluessel = standardSchluessel
        private set

    val aktiv: Boolean get() = proben.size >= MIN_PROBEN && gespeicherterSchluessel == schluessel
    val lerntAn: Boolean get() = neu != null
    /** Das gespeicherte Training gehört zu einer anderen Phrase: Vor einer Runde für die neue muss Frank es ausdrücklich zurücksetzen. */
    val andererPhrase: Boolean get() = proben.isNotEmpty() && gespeicherterSchluessel != schluessel
    /** Höchstzahl der Runden erreicht: Erst nach dem Zurücksetzen passt wieder eine hinein. */
    val voll: Boolean get() = runden >= MAX_RUNDEN && gespeicherterSchluessel == schluessel

    /** Lädt das Profil im Hintergrund (einige hundert Millisekunden bei großem Profil). Bis dahin gilt „kein Profil“. */
    fun laden(context: Context) {
        synchronized(this) { if (ladeStart) return; ladeStart = true }
        val d = File(context.applicationContext.filesDir, dateiname)
        io.execute {
            val beginn = System.currentTimeMillis()
            synchronized(this) {
                runCatching {
                    if (!d.exists() || geaendert) return@runCatching
                    val json = JSONObject(d.readText())
                    proben = liste(json.optJSONArray("proben"))
                    fehl = liste(json.optJSONArray("fehlalarme"))
                    hintergrund = json.optJSONArray("hintergrund")?.let { feld(it) }
                    gespeicherterSchluessel = json.optString("schluessel", standardSchluessel)
                    stimmen = liste(json.optJSONArray("stimmen"))
                    // Profile vor 1.8.1218 kennen keine Runden: Ihre Proben sind die erste.
                    runden = json.optInt("runden", if (proben.isEmpty() && stimmen.isEmpty()) 0 else 1)
                    val r = json.optJSONArray("stimmRunden")
                    stimmRunden = List(stimmen.size) { i -> r?.optInt(i, 1) ?: 1 }
                }.onFailure { Log.w(TAG, "Stimmprofil nicht lesbar", it); Logbuch.fehler("Stimmprofil nicht lesbar", it) }
                datei = d
            }
            // Was vor dem Ende des Ladens geändert wurde, jetzt sichern.
            if (geaendert) speichern()
            Logbuch.dauer("Stimmprofil geladen", System.currentTimeMillis() - beginn, "${proben.size} Proben, ${stimmen.size} Stimmen, $runden Runden")
            melden()
        }
    }

    /** Lädt das Profil bei Bedarf und wartet kurz darauf: für Abfragen, wenn weder Dienst noch Oberfläche laufen. Nicht im Audiofaden. */
    fun ladenUndWarten(context: Context) {
        if (datei != null) return
        laden(context)
        runCatching { io.submit {}.get(3, java.util.concurrent.TimeUnit.SECONDS) }
    }

    /** Das gerade eingestellte Weckwort; passt das Profil nicht dazu, ruht es, bis neu angelernt ist. */
    fun schluesselSetzen(neuerSchluessel: String) {
        if (schluessel == neuerSchluessel) return
        schluessel = neuerSchluessel
        neu = null
        melden()
    }

    /** Ergebnis einer Prüfung, auch fürs Protokoll. */
    data class Pruefung(val ok: Boolean, val aehnlich: Float, val schwelle: Float, val fremd: Float)

    /** Urteil über einen Treffer des Weckwort-Modells. Ohne Profil zählt jeder Treffer. */
    fun passt(merkmale: FloatArray?): Boolean = pruefe(merkmale)?.ok ?: true

    /** Wie [passt], mit allen Werten; null = kein Profil für dieses Weckwort, der Treffer zählt. */
    fun pruefe(merkmale: FloatArray?): Pruefung? {
        val p = proben
        if (!aktiv || merkmale == null) return null
        val bg = hintergrund
        val v = bereinigt(merkmale, bg)
        // Auf Länge 1 gebracht, damit der Vergleich aller Proben untereinander auch bei vielen Runden schnell bleibt.
        val bereinigteProben = p.map { SprecherErkenner.normiert(bereinigt(it, bg)) }
        val vNormiert = SprecherErkenner.normiert(v)
        val aehnlich = bereinigteProben.maxOf { SprecherErkenner.kosinus(vNormiert, it) }
        val fremd = fehl.maxOfOrNull { aehnlichkeit(v, bereinigt(it, bg)) } ?: -1f
        val schwelle = schwelle(bereinigteProben)
        _stand.value = _stand.value.copy(letzteAehnlichkeit = aehnlich, letzteSchwelle = schwelle)
        // Etwas Spielraum zum Fehlalarm: Ein einzelner falsch gelernter Eintrag soll Frank nicht aussperren.
        val ok = aehnlich >= schwelle && aehnlich >= fremd - FEHLALARM_SPIEL
        Log.i(TAG, "Ähnlichkeit ${"%.3f".format(aehnlich)}, Schwelle ${"%.3f".format(schwelle)}, Fehlalarm ${"%.3f".format(fremd)} → ${if (ok) "Frank" else "abgewiesen"}")
        return Pruefung(ok, aehnlich, schwelle, fremd)
    }

    /**
     * Schwelle aus den Proben selbst: Für jede Probe die Ähnlichkeit zur nächsten anderen; die geringste davon,
     * mit Spielraum nach unten, damit Frank auch heiser, müde oder im Auto zuverlässig durchkommt.
     */
    private fun schwelle(p: List<FloatArray>): Float {
        val naechste = FloatArray(p.size) { -1f }
        for (i in p.indices) for (j in 0 until i) {
            val a = SprecherErkenner.kosinus(p[i], p[j])
            if (a > naechste[i]) naechste[i] = a
            if (a > naechste[j]) naechste[j] = a
        }
        val min = naechste.min()
        return min - 0.5f * (1f - min)
    }

    /** Läuft bei jedem Block ohne Weckwort: hält den Hintergrund aktuell. */
    fun hintergrundLernen(merkmale: FloatArray) {
        val bg = hintergrund
        hintergrund = if (bg == null || bg.size != merkmale.size) merkmale.copyOf()
        else FloatArray(bg.size) { bg[it] + (merkmale[it] - bg[it]) * 0.002f }
        // Etwa alle zehn Minuten sichern, damit der Hintergrund einen Neustart übersteht.
        if (++hintergrundSeitSpeichern >= 7_500) { hintergrundSeitSpeichern = 0; spaeterSpeichern() }
    }

    // ---- Anlernen ----

    /** Beginnt eine Trainingsrunde. Vorhandene Proben dieses Weckworts bleiben und gelten weiter, auch wenn die Runde abgebrochen wird. */
    fun anlernenStarten() {
        neu = mutableListOf()
        neueStimmen = mutableListOf()
        melden()
    }

    fun anlernenAbbrechen() {
        neu = null
        neueStimmen = null
        melden()
    }

    /**
     * Eine Probe beim Anlernen: Lautmerkmale des Weckworts und, wenn genug Sprache darin war, der Stimm-Fingerabdruck.
     * true = genug Proben, das Profil ist gespeichert.
     */
    fun probe(merkmale: FloatArray, fingerabdruck: FloatArray?): Boolean {
        val liste = neu ?: return false
        liste += merkmale.copyOf()
        fingerabdruck?.let { neueStimmen?.add(it.copyOf()) }
        if (liste.size < ANLERN_ZIEL_WERT) { melden(); return false }
        val dazu = neueStimmen?.toList().orEmpty()
        synchronized(this) {
            // Nur wenn noch nichts trainiert ist: Das Training einer anderen Phrase schützt [andererPhrase] schon vor dem Start der Runde.
            if (gespeicherterSchluessel != schluessel) { proben = emptyList(); fehl = emptyList(); stimmen = emptyList(); stimmRunden = emptyList(); runden = 0 }
            runden++
            proben = proben + liste
            // Auch wenige Fingerabdrücke zählen mit: Mehrere schwache Runden ergeben zusammen eine Stimmerkennung (ab [MIN_STIMMEN]).
            stimmen = stimmen + dazu
            stimmRunden = stimmRunden + dazu.map { runden }
            gespeicherterSchluessel = schluessel
        }
        Log.i(TAG, "Runde $runden angelernt: ${liste.size} Proben, ${dazu.size} Stimm-Fingerabdrücke; zusammen ${proben.size} und ${stimmen.size}")
        Logbuch.system("$TAG: Trainingsrunde $runden fertig", "${proben.size} Proben, ${stimmen.size} Stimm-Fingerabdrücke zusammen")
        neu = null
        neueStimmen = null
        geaendert = true
        spaeterSpeichern()
        melden()
        return true
    }

    /** Nach „Hey Jarvis“ kam nichts: Dieser Klang war wohl nicht für Jarvis gemeint. */
    fun fehlalarm(merkmale: FloatArray?) {
        if (merkmale == null || !aktiv) return
        fehl = (fehl + merkmale.copyOf()).takeLast(MAX_FEHLALARME)
        spaeterSpeichern()
        melden()
    }

    /** Setzt das ganze Training dieses Weckworts zurück (alle Runden). */
    fun loeschen() {
        synchronized(this) {
            proben = emptyList()
            fehl = emptyList()
            stimmen = emptyList()
            stimmRunden = emptyList()
            runden = 0
        }
        neu = null
        neueStimmen = null
        geaendert = true
        spaeterSpeichern()
        _stand.value = Stand(0, 0, null, null, null)
    }

    // ---- Hilfen ----

    private fun melden() {
        val passend = gespeicherterSchluessel == schluessel
        _stand.value = _stand.value.copy(proben = if (passend) proben.size else 0, fehlalarme = if (passend) fehl.size else 0, anlernen = neu?.size, stimmen = if (stimmenJePhrase && !passend) 0 else stimmen.size, runden = if (passend) runden else 0,
            stimmeAktiv = stimmeAktiv, andereProben = if (passend) 0 else proben.size, andereRunden = if (passend) 0 else runden,
            anderePhrase = if (passend) "" else gespeicherterSchluessel.substringAfter(':').let { if (it == "jarvis") "Hey Jarvis" else it })
    }

    /** Nur auf dem eigenen Faden [io]. Den Stand kurz unter der Sperre greifen, das große JSON ohne sie bauen: Der Audiofaden wartet nie darauf. */
    private fun speichern() {
        val d = datei ?: return
        runCatching {
            val json = JSONObject()
            val (p, f, s) = synchronized(this) {
                json.put("schluessel", gespeicherterSchluessel).put("runden", runden).put("stimmRunden", JSONArray(stimmRunden))
                Triple(proben, fehl, stimmen)
            }
            json.put("proben", JSONArray().apply { p.forEach { put(alsJson(it)) } })
                .put("fehlalarme", JSONArray().apply { f.forEach { put(alsJson(it)) } })
                .put("stimmen", JSONArray().apply { s.forEach { put(alsJson(it)) } })
            hintergrund?.let { json.put("hintergrund", alsJson(it)) }
            val tmp = File(d.parentFile, d.name + ".tmp")
            tmp.writeText(json.toString())
            tmp.renameTo(d)
        }.onFailure { Log.w(TAG, "Stimmprofil nicht gespeichert", it); Logbuch.fehler("Stimmprofil nicht gespeichert", it) }
    }

    /** Speichert auf dem eigenen Faden: Das ganze Profil ist groß, Hauptfaden und Mikrofon sollen nicht warten. */
    private fun spaeterSpeichern() {
        runCatching { io.execute { speichern() } }
    }

    private fun alsJson(v: FloatArray) = JSONArray().apply { v.forEach { put(it.toDouble()) } }
    private fun feld(a: JSONArray) = FloatArray(a.length()) { a.optDouble(it).toFloat() }
    private fun liste(a: JSONArray?): List<FloatArray> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONArray(it)?.let(::feld) }

    private fun bereinigt(v: FloatArray, bg: FloatArray?): FloatArray =
        if (bg == null || bg.size != v.size) v else FloatArray(v.size) { v[it] - bg[it] }

    private fun aehnlichkeit(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return -1f
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) { ab += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i] }
        return if (aa == 0.0 || bb == 0.0) 0f else (ab / sqrt(aa * bb)).toFloat()
    }
}

/** Die Rechenregeln der Stimmerkennung, ohne Android (prüfbar im Test). Alle Fingerabdrücke haben Länge 1. */
internal object StimmVergleich {
    /** Ab so vielen Stimmen hat eine Runde eine eigene Mitte; darunter wäre sie zu zufällig. */
    private const val MIN_JE_RUNDE = 3

    /**
     * Ähnlichkeit zu Franks Proben: zur Mitte einer Trainingsrunde oder zu den drei ähnlichsten einzelnen Proben aller Runden, was
     * höher ist. So passt ein schneller, leiser Ruf auch zu den schnellen, leisen Proben. Eine Mitte je Runde statt einer über alles:
     * Proben aus dem Auto klingen anders als die aus dem ruhigen Zimmer, eine gemeinsame Mitte läge dazwischen und passte zu keinem.
     * Deshalb macht eine weitere Runde den Wert nie schlechter. Derselbe Wert bestimmt die Schwelle ([geringsterEigener]).
     */
    fun wert(f: FloatArray, stimmen: List<FloatArray>, runden: List<Int>, ohne: Int = -1): Float {
        val gruppen = stimmen.indices.filter { it != ohne }.groupBy { runden.getOrElse(it) { 1 } }.values
        val gross = gruppen.filter { it.size >= MIN_JE_RUNDE }.ifEmpty { listOf(gruppen.flatten()) }
        val mitte = gross.maxOf { g -> SprecherErkenner.kosinus(f, SprecherErkenner.normiert(mittel(g.map { stimmen[it] }))) }
        val besteDrei = stimmen.indices.filter { it != ohne }.map { SprecherErkenner.kosinus(f, stimmen[it]) }.sortedDescending().take(3).average().toFloat()
        return maxOf(mitte, besteDrei)
    }

    /** Wie ähnlich ist jede Probe den übrigen? Der geringste Wert davon. */
    fun geringsterEigener(stimmen: List<FloatArray>, runden: List<Int>): Float = stimmen.indices.minOf { wert(stimmen[it], stimmen, runden, ohne = it) }

    private fun mittel(s: List<FloatArray>): FloatArray = FloatArray(s.first().size) { k -> var x = 0.0; for (v in s) x += v[k]; (x / s.size).toFloat() }
}
