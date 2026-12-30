package de.frank.jarvis.weckwort

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

/**
 * Erkennt eine frei gewählte Weckwort-Phrase mit dem KeywordSpotter von sherpa-onnx (Modell in assets/kws/:
 * `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`, int8, englisch, wie im Windows-VoiceAgent).
 *
 * Das Modell kennt nur englische Laute und erkennt Tokens, keinen Klartext: Die Phrase zerlegt [PhrasenTokens].
 * Bekannte Schwäche (Bug-Almanach android/voice-assistant-trigger §7): Das Gigaspeech-Modell weckt bei manchen
 * Wörtern schwach auf. Deshalb Boost und Schwelle je nach Empfindlichkeit, und „Hey Jarvis“ bleibt wählbar.
 */
class PhrasenErkenner(
    context: Context,
    /** Tokens der Phrase, genau wie eingestellt. */
    private val tokens: String,
    schwelle: Float,
    /** Aussprache-Varianten (Tokens), nur im [breit]en Modus: wenn die Stimmerkennung Fremde aussiebt. */
    private val varianten: List<String> = emptyList(),
    /** Gleichwertige vollständige Phrasen, auch ohne angelerntes Stimmprofil. */
    private val weiterePhrasen: List<String> = emptyList(),
) : AutoCloseable {
    private val spotter = KeywordSpotter(
        context.assets,
        KeywordSpotterConfig().apply {
            featConfig = FeatureConfig().apply { sampleRate = WeckwortErkenner.ABTASTRATE; featureDim = 80 }
            modelConfig = OnlineModelConfig().apply {
                transducer = OnlineTransducerModelConfig().apply {
                    encoder = "kws/encoder.onnx"
                    decoder = "kws/decoder.onnx"
                    joiner = "kws/joiner.onnx"
                }
                this.tokens = "kws/tokens.txt"
                numThreads = 1
                provider = "cpu"
                modelType = "zipformer2"
            }
            // Pflichtangabe; die eigentliche Phrase kommt unten mit dem Strom.
            keywordsFile = "kws/keywords.txt"
            // Die Kotlin-Vorgaben passen nicht zum Weckwort (Almanach android/voice-assistant-trigger §15): Mit 2
            // Leer-Rahmen meldet der Spotter die Phrase erst nach einer Pause, schnell weitergesprochen nie. Die
            // Entprellung übernimmt spotter.reset() nach jedem Treffer. Mehr Pfade halten unsichere Aussprache im Beam.
            numTrailingBlanks = 0
            // 16 statt 8 (20.11.2026): Im Nachspielen von Franks echten Rufen (Anker, Sofa) erkannte der breitere Strahl 12 statt
            // 10 Rufe und löste bei 48 ähnlich klingenden Sätzen nur bei „… Java auf dem Smartphone“ aus. Niedrigere Schwelle,
            // mehr Gewicht und die Varianten „JAVA“/„JA“/„SMART PHONE“ holten kaum mehr, lösten aber bei „Ja, mein Smartphone …“ aus.
            maxActivePaths = 16
            // Gilt nur für Zeilen ohne eigenes „#“/„:“; unsere tragen beides, aber nie auf 0,25 zurückfallen.
            keywordsThreshold = schwelle
            keywordsScore = BOOST
        },
    )
    var schwelle: Float = schwelle
        private set
    /** Breit: Phrase samt Aussprache-Varianten und stärkerem Boost (nur mit Stimmerkennung). */
    var breit = false
        private set
    private var zeile = zeilen()
    private var strom: OnlineStream = spotter.createStream(zeile)
    private val puffer = FloatArray(WeckwortErkenner.BLOCK)

    /** Welche Variante zuletzt gegriffen hat (Tokens), fürs Protokoll. */
    var letzterTreffer: String = ""
        private set

    /**
     * Je Zeile: Tokens, Boost (:), Schwelle (#); mehrere Zeilen mit „/“ getrennt. Ohne „@Original“, das parst
     * sherpa-onnx als Tokens (Almanach #32).
     */
    private fun zeilen(): String {
        val boost = if (breit) BOOST_BREIT else BOOST
        return (listOf(tokens) + weiterePhrasen + if (breit) varianten else emptyList()).distinct().joinToString("/") { "$it :$boost #$schwelle" }
    }

    /** Schwelle und Breite einstellen; eine Änderung gilt ab sofort (neuer Strom). */
    fun einstellen(schwelle: Float, breit: Boolean) {
        if (schwelle == this.schwelle && breit == this.breit) return
        this.schwelle = schwelle
        this.breit = breit
        zeile = zeilen()
        zuruecksetzen()
    }

    /** Nach jeder Pause neu anfangen, damit kein Rest der letzten Aufnahme mitzählt. */
    fun zuruecksetzen() {
        runCatching { strom.release() }
        strom = spotter.createStream(zeile)
        hochpass.zuruecksetzen()
    }

    /**
     * Nimmt im Lärm das tiefe Rollgeräusch (Auto, Klimaanlage, Lüfter) weg, bevor das Modell den Ton hört. Gemessen am 30.12.2026
     * mit künstlichem Fahrgeräusch: bei gleich lautem Lärm 5 bis 7 statt 1 bis 3 von 30 Rufen erkannt, ohne mehr Fehltreffer.
     * Im ruhigen Raum bleibt der Ton unverändert.
     */
    private val hochpass = Hochpass()

    /**
     * Lautstärke der letzten 2 s je Block; ihr Minimum zeigt Lärm sofort. Der Rauschboden des Dienstes steigt absichtlich nur sehr langsam
     * und bliebe nach einem Halt an der Ampel oder einem leeren ersten Block bis zu einer Minute „ruhig“.
     */
    private val pegel = FloatArray(PEGEL_BLOECKE)
    private var pegelPos = 0
    private fun kurzBoden(block: ShortArray): Float {
        var summe = 0.0
        for (w in block) summe += w.toDouble() * w
        pegel[pegelPos] = kotlin.math.sqrt(summe / block.size).toFloat()
        pegelPos = (pegelPos + 1) % PEGEL_BLOECKE
        return pegel.min()
    }

    /** Verstärkung vor dem Spotter: leise und entfernte Rufe in den Pegelbereich bringen, den das Modell kennt. */
    var verstaerkung = 1f
        private set

    /** Zusätzliche Handy-Verstärkung fürs Weckwort (Regler, 1 bis 8): hebt Ziel und Höchstwert der eigenen Verstärkung an. */
    @Volatile var zusatz = 1f
    private val zufall = java.util.Random()

    /** Zielverstärkung für den Rauschboden: im ruhigen Raum bis [MAX_VERSTAERKUNG], im Lärm 1. */
    // Kein Rauschboden (unter 1, etwa die Nullstille des Anker oder der erste leere Block nach dem Start) ist ein ruhiger Raum: volle
    // Verstärkung. Bisher galt er als Lärm (1), und in jeder Anker-Stille fiel die Verstärkung für den nächsten leisen Ruf auf 1.
    // Der Handy-Regler [zusatz] wirkt nur im ruhigen Raum (im Lärm hebt er nur Lärm und Fernseher): Er hebt den Höchstwert um
    // seinen Faktor und das Ziel des Rauschbodens nur um dessen Wurzel, damit das Grundrauschen nicht 8-fach mitwächst.
    private fun ziel(rauschboden: Float): Float {
        val z = if (rauschboden in 0f..LAERM) zusatz else 1f
        return when {
            rauschboden < 0f -> 1f // unbekannt
            rauschboden < 1f -> MAX_VERSTAERKUNG * z
            else -> (BODEN_ZIEL * kotlin.math.sqrt(z) / rauschboden).coerceIn(1f, MAX_VERSTAERKUNG * z)
        }
    }

    /**
     * Ein Block, den der Stille-Filter überspringt: Die Verstärkung erholt sich trotzdem. Sonst blieb sie nach einem lauten
     * Geräusch (Ruf, Tür, Klatschen) über die ganze folgende Stille niedrig, und der nächste leise Ruf kam zu leise beim Modell an.
     */
    fun ruhen(rauschboden: Float) {
        val z = ziel(rauschboden)
        verstaerkung = if (z < verstaerkung) z else verstaerkung + (z - verstaerkung) * ANSTIEG
    }

    /**
     * Nimmt einen Block (16 kHz, 16 Bit) und meldet, ob die Phrase gerade zu Ende gesprochen wurde.
     * [rauschboden]: Effektivwert der Stille (16 Bit) aus dem Dienst. Im ruhigen Raum wird bis zu [MAX_VERSTAERKUNG]fach
     * verstärkt, im Lärm nicht (das hebt nur den Lärm). Laute Rufe senkt der Begrenzer sofort, danach steigt die
     * Verstärkung langsam wieder an, so bleibt sie innerhalb einer Phrase gleich.
     */
    fun erkannt(block: ShortArray, rauschboden: Float = -1f): Boolean {
        val kurz = kurzBoden(block)
        val boden = if (kurz > LAERM) maxOf(kurz, rauschboden) else rauschboden
        val ziel = ziel(boden)
        verstaerkung = if (ziel < verstaerkung) ziel else verstaerkung + (ziel - verstaerkung) * ANSTIEG
        var spitze = 0
        for (w in block) { val a = kotlin.math.abs(w.toInt()); if (a > spitze) spitze = a }
        val spitzeFloat = spitze / 32768f
        if (spitzeFloat * verstaerkung > GRENZE) verstaerkung = maxOf(1f, GRENZE / spitzeFloat)
        // Unhörbares Grundrauschen (etwa -80 dBFS): Der Anker liefert zwischen den Wörtern reine Nullen (eigene Stummschaltung),
        // und auf echter Nullstille verpasste das Modell im Mitschnitt vom 20.11.2026 deutliche Rufe, die es mit Rauschen erkannte.
        val laerm = boden > LAERM
        for (i in block.indices) {
            // Der Filter läuft immer mit, damit beim Umschalten in den Lärm kein Knacken entsteht.
            val tief = hochpass.naechster(block[i] / 32768f)
            puffer[i] = ((if (laerm) tief else block[i] / 32768f) * verstaerkung).coerceIn(-1f, 1f) + (zufall.nextFloat() - zufall.nextFloat()) * RAUSCHEN
        }
        strom.acceptWaveform(if (block.size == puffer.size) puffer else puffer.copyOf(block.size), WeckwortErkenner.ABTASTRATE)
        // Pflicht: so lange dekodieren, wie Daten bereitliegen, nicht nur einmal (Almanach #21).
        while (spotter.isReady(strom)) spotter.decode(strom)
        val treffer = spotter.getResult(strom).keyword
        if (treffer.isEmpty()) return false
        letzterTreffer = treffer
        // Pflicht direkt nach dem Treffer, sonst meldet der Strom ihn immer wieder (Almanach #9).
        spotter.reset(strom)
        return true
    }

    override fun close() {
        runCatching { strom.release() }
        runCatching { spotter.release() }
    }

    companion object {
        private const val BOOST = 2.0f
        /** Spitze des Grundrauschens (dreieckig verteilt, Effektivwert etwa 1e-4, also -80 dBFS). */
        private const val RAUSCHEN = 2.5e-4f
        /** Mit Stimmerkennung: stärkerer Boost, damit auch schnell und verschliffen Gesprochenes greift. */
        private const val BOOST_BREIT = 3.0f

        /** Schwelle des KeywordSpotters je Empfindlichkeit (Vorgabe des Modells 0,25; kleiner = springt leichter an). */
        fun schwelleFuer(empfindlichkeit: String): Float =
            when (empfindlichkeit) { "niedrig" -> 0.35f; "hoch" -> 0.15f; "sehr_hoch" -> 0.10f; else -> 0.25f }

        /** Rauschboden (16 Bit, etwa -47 dBFS), auf den die Verstärkung zielt; Spitzen begrenzt auf [GRENZE]. */
        private const val BODEN_ZIEL = 150f
        private const val MAX_VERSTAERKUNG = 6f
        /** Ab diesem Rauschboden (16 Bit, wie LAERM_BODEN im Dienst) ist es Lärm: dann ohne Handy-Regler. */
        private const val LAERM = 150f
        /** 2 s: so viel Vorlauf bekommt der Erkenner auch nach einem Frischstart nachgereicht. */
        private const val PEGEL_BLOECKE = 25
        private const val GRENZE = 0.9f
        /** Je Block (80 ms) so viel des Wegs zurück zum Ziel: rund 8 s nach einem lauten Ruf wieder voll. */
        private const val ANSTIEG = 0.01f

        /**
         * Mit Stimmerkennung deutlich empfindlicher: Sie siebt Fremde aus, die Phrase soll auch schnell gesprochen und
         * von weitem greifen. (14.10.2026: schnell gesprochenes „Hey Jarvis One“ griff bei 0,18 kaum, langsam schon.)
         */
        const val SPRECHER_BONUS = 0.13f
        const val SCHWELLE_MIN = 0.06f
        /**
         * Beim Anlernen: leicht, mit allen Varianten, damit auch schnelle und leise Proben ankommen, aber nicht so leicht,
         * dass Fernseher oder andere Stimmen nebenbei als Probe ins Profil rutschen.
         */
        const val SCHWELLE_ANLERNEN = 0.10f
    }
}

/**
 * Zerlegt eine Phrase in die Tokens des Weckwort-Modells (SentencePiece UNIGRAM, 500 Stück), Viterbi über die
 * Log-Werte wie sentencepiece selbst. Kotlin-Fassung von `VoiceAgent/Core/SentencePieceUnigram.cs`, dort gegen
 * Python-sentencepiece geprüft. Das Modell kennt nur GROSSBUCHSTABEN (A–Z, Apostroph); Umlaute gehen nicht.
 */
object PhrasenTokens {
    private const val TRENNER = '▁'
    @Volatile private var werte: Map<String, Float>? = null
    private var laengstes = 1

    private fun laden(context: Context): Map<String, Float> = werte ?: synchronized(this) {
        werte ?: context.assets.open("kws/unigram-vocab.txt").bufferedReader(Charsets.UTF_8).useLines { zeilen ->
            val m = HashMap<String, Float>()
            zeilen.forEach { z ->
                if (z.isEmpty() || z[0] == '#') return@forEach
                val teile = z.split('\t')
                // Nur normale Stücke (Typ 1) zum Zerlegen.
                if (teile.size < 3 || teile[2] != "1" || teile[0].isEmpty()) return@forEach
                teile[1].toFloatOrNull()?.let { m[teile[0]] = it; if (teile[0].length > laengstes) laengstes = teile[0].length }
            }
            m
        }.also { werte = it }
    }

    /**
     * Wie Frank die Phrase schnell oder mit deutschem Akzent tatsächlich ausspricht, in englischer Schreibung: Das
     * Modell hört Laute, und „One“ klingt oft wie „Wan“, „Hey“ wie „Hi“ oder verschmilzt ganz mit dem nächsten Wort.
     * Je Wort die Schreibweisen, die gleich klingen.
     */
    private val gleichKlingend = mapOf(
        "HEY" to listOf("HI", "HAY", "A"),
        "HI" to listOf("HEY"),
        "ONE" to listOf("WON", "WAN", "WHAN"),
        // Nicht „JAVA“ oder „JA“: Im Test lösten sie bei „Ja, mein Smartphone …“ und „Java … Smartphone“ aus.
        "JARVIS" to listOf("JARVES", "JAVIS"),
        // Claude-Weckwort: „Claude“ wie „Cloud“ gesprochen (bis 1.8.x fest als zweite Phrase „Hey Cloud“).
        "CLAUDE" to listOf("CLOUD", "CLOD"),
        // Deutsches „Handy“ klingt wie „Hendi“.
        "HANDY" to listOf("HENDY", "HENDI", "HANDI"),
        "OKAY" to listOf("OK", "OKEY"),
        "TWO" to listOf("TOO", "TU"),
        "WAKE" to listOf("WEAK"),
    )
    private val auftakt = setOf("HEY", "HI", "HELLO", "OKAY", "OK")
    /** Konsonanten, die an der Wortgrenze schnell gesprochen zu einem Laut werden („Jarvis Smartphone“). */
    private const val VERSCHMELZEND = "BDFGKLMNPRSTVZ"

    /**
     * Aussprache-Varianten der Phrase (als Tokens, ohne die Phrase selbst): je Wort die gleich klingenden
     * Schreibweisen, dazu die Phrase ohne Auftakt („Hey“ verschluckt). Höchstens 16, damit der Spotter schnell bleibt.
     */
    fun varianten(context: Context, text: String): List<String> {
        val woerter = normiert(text).split(' ').filter { it.isNotEmpty() }
        if (woerter.isEmpty()) return emptyList()
        var formen = listOf(emptyList<String>())
        for (w in woerter) formen = formen.flatMap { f -> (listOf(w) + gleichKlingend[w].orEmpty()).map { f + it } }
        val alle = formen.map { it.joinToString(" ") }.toMutableList()
        // Schnell gesprochen verschmelzen gleiche Laute an der Wortgrenze („Jarvis Smartphone“ → „Jarvismartphone“): Variante mit
        // nur einem davon, damit zwei oder drei Wörter auch in einem Zug erkannt werden.
        for (i in 0 until woerter.size - 1) {
            val a = woerter[i]; val b = woerter[i + 1]
            // Nur bei gleichen Konsonanten, die wirklich zu einem Laut verschmelzen (nicht Vokale, H, W, Y).
            if (a.length > 2 && b.isNotEmpty() && a.last() == b.first() && a.last() in VERSCHMELZEND) {
                alle += woerter.toMutableList().also { it[i] = a.dropLast(1) }.joinToString(" ")
            }
        }
        if (woerter.size >= 3 && woerter.first() in auftakt) alle += woerter.drop(1).joinToString(" ")
        // Bei nur zwei Wörtern kein bloßes „A“ als Auftakt: „A CLOUD“ löste im Test am 30.12.2026 gut die Hälfte aller Fehltreffer in
        // deutscher Sprache aus und holte kaum einen Ruf zurück. Drei Wörter („A SMARTPHONE JARVIS“) sind eindeutig genug.
        val ohneSelbst = alle.distinct().filter { it != woerter.joinToString(" ") && !(woerter.size == 2 && it.startsWith("A ")) }
        // Erst die ohne Auftakt und die mit nur einer Abweichung, dann der Rest.
        val sortiert = ohneSelbst.sortedBy { v ->
            val teile = v.split(' ')
            if (teile.size != woerter.size) 0 else teile.zip(woerter).count { (a, b) -> a != b }
        }
        return sortiert.take(16).mapNotNull { zerlege(context, it) }
    }

    /**
     * Überschneidet sich das Claude-Weckwort mit dem von Jarvis? Dann fängt der Claude-Spotter (er läuft je Block zuerst) Jarvis-Rufe ab
     * oder umgekehrt. Verboten: „Jarvis“ (samt gleich klingender Schreibweisen) im Claude-Wort, und eine Phrase, die in der anderen
     * steckt (wortweise) oder einer ihrer Aussprache-Varianten gleicht.
     */
    fun ueberschneidet(claude: String, jarvisArt: String, jarvisPhrase: String): Boolean {
        val c = normiert(claude)
        val woerter = c.split(' ')
        if (woerter.any { it == "JARVIS" || it in gleichKlingend["JARVIS"].orEmpty() }) return true
        if (jarvisArt != "phrase") return false
        val j = normiert(jarvisPhrase)
        fun steckt(a: String, b: String) = " $b ".contains(" $a ")
        if (steckt(c, j) || steckt(j, c)) return true
        // Varianten als Klartext: dieselben Schreibweisen wie in [varianten], ohne Tokenisierung.
        var formen = listOf(emptyList<String>())
        for (w in j.split(' ')) formen = formen.flatMap { f -> (listOf(w) + gleichKlingend[w].orEmpty()).map { f + it } }
        return formen.any { it.joinToString(" ") == c }
    }

    /** Die Phrase so, wie das Modell sie erwartet: Großbuchstaben, einfache Leerzeichen. */
    fun normiert(text: String): String = text.trim().uppercase().replace(Regex("\\s+"), " ")

    /** Tokens, durch Leerzeichen getrennt („▁OKAY ▁COMP U TER“), oder null, wenn ein Zeichen nicht geht. */
    fun zerlege(context: Context, text: String): String? {
        val woerter = normiert(text)
        if (woerter.isEmpty() || woerter.length > 60) return null
        val s = TRENNER + woerter.replace(' ', TRENNER)
        val m = laden(context)
        val n = s.length
        val besten = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val von = IntArray(n + 1) { -1 }
        besten[0] = 0.0
        for (i in 0 until n) {
            if (besten[i] == Double.NEGATIVE_INFINITY) continue
            for (len in 1..minOf(laengstes, n - i)) {
                val wert = m[s.substring(i, i + len)] ?: continue
                if (besten[i] + wert > besten[i + len]) { besten[i + len] = besten[i] + wert; von[i + len] = i }
            }
        }
        if (besten[n] == Double.NEGATIVE_INFINITY) return null
        val stuecke = ArrayList<String>()
        var i = n
        while (i > 0) {
            val j = von[i]
            if (j < 0) return null
            stuecke += s.substring(j, i)
            i = j
        }
        return stuecke.asReversed().joinToString(" ")
    }
}

/** Hochpass zweiter Ordnung (Butterworth, 140 Hz bei 16 kHz) mit durchlaufendem Zustand. */
internal class Hochpass {
    private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f

    fun naechster(x: Float): Float {
        val y = B0 * x + B1 * x1 + B0 * x2 - A1 * y1 - A2 * y2
        x2 = x1; x1 = x
        y2 = y1; y1 = y
        return y
    }

    fun zuruecksetzen() { x1 = 0f; x2 = 0f; y1 = 0f; y2 = 0f }

    private companion object {
        private const val GRENZE_HZ = 140.0
        private val w = 2 * Math.PI * GRENZE_HZ / WeckwortErkenner.ABTASTRATE
        private val alpha = Math.sin(w) / Math.sqrt(2.0)
        private val a0 = 1 + alpha
        val B0 = ((1 + Math.cos(w)) / 2 / a0).toFloat()
        val B1 = (-(1 + Math.cos(w)) / a0).toFloat()
        val A1 = (-2 * Math.cos(w) / a0).toFloat()
        val A2 = ((1 - alpha) / a0).toFloat()
    }
}
