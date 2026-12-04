package de.frank.jarvis.mentalitaet

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

import java.util.Locale

const val MIN_WIEDERHOLUNGEN = 1
const val MAX_WIEDERHOLUNGEN = 10

const val MIN_PAUSE_SEKUNDEN = 3
const val MAX_PAUSE_SEKUNDEN = 30
const val STANDARD_PAUSE_SEKUNDEN = 5

/** Sleep-Timer der Vorleseschleife: Dauer in Minuten ab Vorlesestart. */
const val MIN_SLEEP_MINUTEN = 1
const val MAX_SLEEP_MINUTEN = 120
const val STANDARD_SLEEP_MINUTEN = 30

/** Vorleselautstärke nur für „Mentalität“ in Prozent (0 = stumm). */
const val STANDARD_MENTAL_LAUTSTAERKE = 50

/** Prozent → Player-Pegel, gehörrichtig (quadratisch): 50 % klingt etwa halb so laut wie 100 %. */
fun mentalitaetPegel(prozent: Int): Float = (prozent.coerceIn(0, 100) / 100f).let { it * it }

/**
 * Parst eine Sprach- oder Textangabe für die Pause zwischen Sätzen (3 bis 30 Sekunden).
 * Akzeptiert ganze Zahlen mit optionaler Einheit („10“, „10 s“, „10 Sekunden“), „standard“/„zurücksetzen“ sowie „minimal“/„maximal“.
 * Wirft [IllegalArgumentException] mit verständlichem Hinweis bei ungültigen Werten oder Bereichen.
 */
fun parseMentalitaetPauseSekunden(eingabe: String): Int {
    val normiert = eingabe.trim().lowercase(Locale.GERMAN)
    when (normiert) {
        "standard", "zuruecksetzen", "zurücksetzen", "default" -> return STANDARD_PAUSE_SEKUNDEN
        "minimal", "minimum", "min" -> return MIN_PAUSE_SEKUNDEN
        "maximal", "maximum", "max", "voll" -> return MAX_PAUSE_SEKUNDEN
    }
    val treffer = Regex("""^(-?\d+)\s*(?:s|sek\.?|sekunden?)?$""").matchEntire(normiert)
        ?: throw IllegalArgumentException(
            "„${eingabe.trim()}“ ist keine gültige Sekundenzahl. Erlaubt: ganze Sekunden von $MIN_PAUSE_SEKUNDEN bis $MAX_PAUSE_SEKUNDEN.",
        )
    val wert = treffer.groupValues[1].toIntOrNull()
        ?: throw IllegalArgumentException(
            "„${eingabe.trim()}“ ist keine gültige Zahl. Erlaubt: $MIN_PAUSE_SEKUNDEN bis $MAX_PAUSE_SEKUNDEN Sekunden.",
        )
    if (wert !in MIN_PAUSE_SEKUNDEN..MAX_PAUSE_SEKUNDEN) {
        throw IllegalArgumentException(
            "$wert liegt außerhalb von $MIN_PAUSE_SEKUNDEN bis $MAX_PAUSE_SEKUNDEN Sekunden.",
        )
    }
    return wert
}

/** Fester Reiter „Allgemein“: seine Sätze liegen wie bisher in `mentalitaet/saetze.json` (verlustfrei, auch für ältere Fassungen lesbar). */
const val ALLGEMEIN_ID = 1L
const val ARBEIT_ID = 2L
const val MENSCHEN_ID = 3L
const val MAX_REITER_NAME = 30

/** Ein Reiter (Kategorie) unter Tools → Mentalität. */
data class MentalReiter(val id: Long, val name: String) {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name)

    companion object {
        fun aus(o: JSONObject): MentalReiter? {
            val id = o.optLong("id", 0L)
            val name = o.optString("name").trim()
            if (id <= 0L || name.isEmpty()) return null
            return MentalReiter(id, name)
        }
    }
}

/** Die drei Reiter, solange Frank nichts daran geändert hat (feste ids, damit Handy und Tablet dieselben haben). */
val STANDARD_REITER = listOf(
    MentalReiter(ALLGEMEIN_ID, "Allgemein"),
    MentalReiter(ARBEIT_ID, "Arbeit"),
    MentalReiter(MENSCHEN_ID, "Menschen"),
)

/** Vergleichsform eines Reiternamens: klein, Umlaute ausgeschrieben, nur Buchstaben und Ziffern. */
fun reiterNormiert(name: String): String = name.trim().lowercase(Locale.GERMAN)
    .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
    .replace(Regex("[^a-z0-9]"), "")

private val ZUFALL_WOERTER = setOf(
    "random", "randomplay", "randommodus", "zufall", "zufaellig", "zufallswiedergabe", "zufallsmodus",
    "zufaelligewiedergabe", "shuffle", "zufallsplay", "allezufaellig", "alle", "allereiter", "allereiterzufaellig",
    "ausallen", "ausallenreitern", "allezufall",
)

/** Füllwörter einer gesprochenen Antwort („Aus Arbeit“, „Die Arbeit bitte“), die nicht zum Reiternamen gehören. */
private val FUELLWOERTER = setOf("aus", "dem", "der", "die", "das", "den", "von", "im", "in", "bitte", "reiter", "kategorie", "mit", "mal")

/** Ergebnis der Reiterwahl per Sprache. */
sealed class ReiterWahl {
    data object Zufall : ReiterWahl()
    data class Gefunden(val reiter: MentalReiter) : ReiterWahl()
    data object Unbekannt : ReiterWahl()
}

/**
 * Ordnet eine gesprochene Angabe einem Reiter oder der Zufallswiedergabe zu: nur bei genau gleichem Namen
 * (Groß-/Kleinschreibung, Umlautschreibweise und Satzzeichen egal, „Reiter“/„Kategorie“ davor oder danach erlaubt),
 * nie ein ähnlicher Reiter als Ersatz.
 */
fun reiterWaehlen(eingabe: String, liste: List<MentalReiter>): ReiterWahl {
    val roh = reiterNormiert(eingabe)
    val woerter = eingabe.trim().split(Regex("[\\s,.!?;:]+")).filter { it.isNotEmpty() }
    // Füllwörter nur am Anfang und Ende abstreifen; ein Reitername darf sie in der Mitte enthalten.
    val ohneFuell = woerter.dropWhile { reiterNormiert(it) in FUELLWOERTER }.dropLastWhile { reiterNormiert(it) in FUELLWOERTER }
        .joinToString(" ").let(::reiterNormiert)
    val kandidaten = listOf(
        roh,
        roh.removePrefix("reiter").removePrefix("kategorie"),
        roh.removeSuffix("reiter").removeSuffix("kategorie"),
        ohneFuell,
    ).filter { it.isNotEmpty() }.distinct()
    for (k in kandidaten) liste.firstOrNull { reiterNormiert(it.name) == k }?.let { return ReiterWahl.Gefunden(it) }
    if (kandidaten.any { it in ZUFALL_WOERTER }) return ReiterWahl.Zufall
    return ReiterWahl.Unbekannt
}

/** Prüft einen neuen Reiternamen; liefert den Grund, wenn er nicht geht, sonst null. */
fun reiterNamePruefen(name: String, liste: List<MentalReiter>): String? {
    val sauber = name.trim()
    val norm = reiterNormiert(sauber)
    return when {
        norm.isEmpty() -> "Der Name braucht mindestens einen Buchstaben oder eine Ziffer."
        sauber.length > MAX_REITER_NAME -> "Der Name darf höchstens $MAX_REITER_NAME Zeichen haben."
        norm in ZUFALL_WOERTER -> "„$sauber“ ist für die Zufallswiedergabe reserviert."
        liste.any { reiterNormiert(it.name) == norm } -> "Einen Reiter „$sauber“ gibt es schon."
        else -> null
    }
}

/** Reiter, unter dem ein Satz erscheint: sein eigener, oder der erste, falls seiner nicht (mehr) existiert. */
fun effektiverReiter(satz: MentalSatz, liste: List<MentalReiter>): Long =
    if (liste.any { it.id == satz.reiter }) satz.reiter else liste.firstOrNull()?.id ?: ALLGEMEIN_ID

/** Sätze eines Reiters in ihrer Reihenfolge. */
fun saetzeImReiter(saetze: List<MentalSatz>, liste: List<MentalReiter>, reiterId: Long): List<MentalSatz> =
    saetze.filter { effektiverReiter(it, liste) == reiterId }

/**
 * Ein persönlicher mentaler Satz mit seiner Wiederholungszahl (1 bis 10) und seinem Reiter.
 * Die [id] ist ein stabiler positiver Long-Wert, eindeutig über alle Reiter (direkt passend für Drag-and-Drop und Abgleich).
 */
data class MentalSatz(
    val id: Long,
    val text: String,
    val wiederholungen: Int = MIN_WIEDERHOLUNGEN,
    val reiter: Long = ALLGEMEIN_ID,
) {
    fun bereinigt(): MentalSatz = copy(
        text = text.trim(),
        wiederholungen = wiederholungen.coerceIn(MIN_WIEDERHOLUNGEN, MAX_WIEDERHOLUNGEN),
    )

    fun json(mitReiter: Boolean = false): JSONObject = JSONObject()
        .put("id", id)
        .put("text", text)
        .put("wiederholungen", wiederholungen.coerceIn(MIN_WIEDERHOLUNGEN, MAX_WIEDERHOLUNGEN))
        .apply { if (mitReiter) put("reiter", reiter) }

    companion object {
        fun aus(o: JSONObject): MentalSatz? {
            val id = o.optLong("id", 0L)
            val text = o.optString("text").trim()
            if (id <= 0L || text.isEmpty()) return null
            val wiederholungen = o.optInt("wiederholungen", MIN_WIEDERHOLUNGEN)
                .coerceIn(MIN_WIEDERHOLUNGEN, MAX_WIEDERHOLUNGEN)
            val reiter = o.optLong("reiter", ALLGEMEIN_ID).takeIf { it > 0L } ?: ALLGEMEIN_ID
            return MentalSatz(id = id, text = text, wiederholungen = wiederholungen, reiter = reiter)
        }
    }
}

/**
 * Dauerhafter Speicher für Franks mentale Sätze und Reiter:
 * - `files/mentalitaet/saetze.json`: Sätze des Reiters „Allgemein“ (unverändertes Format wie vor den Reitern).
 * - `files/mentalitaet/reiter.json`: Reiter samt Reihenfolge (fehlt sie, gelten [STANDARD_REITER]).
 * - `files/mentalitaet/reiter-saetze.json`: Sätze aller anderen Reiter (mit Feld `reiter`).
 * Text, Reihenfolge und Wiederholungszahl überleben Schließen der Ansicht und Neustart der App
 * und werden über [de.frank.jarvis.abgleich.GedaechtnisAbgleich] zwischen Handy und Tablet abgeglichen.
 */
object MentalitaetSpeicher {
    const val DATEI = "mentalitaet/saetze.json"
    const val REITER_DATEI = "mentalitaet/reiter.json"
    const val REITER_SAETZE_DATEI = "mentalitaet/reiter-saetze.json"
    val DATEIEN = listOf(DATEI, REITER_DATEI, REITER_SAETZE_DATEI)

    /** Alle Sätze: zuerst „Allgemein“, dann die übrigen; innerhalb eines Reiters in Franks Reihenfolge. */
    private val _stand = MutableStateFlow<List<MentalSatz>>(emptyList())
    val stand: StateFlow<List<MentalSatz>> = _stand

    private val _reiter = MutableStateFlow(STANDARD_REITER)
    val reiter: StateFlow<List<MentalReiter>> = _reiter

    /** Der in der Ansicht geöffnete Reiter (bleibt beim Schließen und Wiederöffnen erhalten). */
    val gewaehlterReiter = MutableStateFlow(ALLGEMEIN_ID)

    private val _hinweis = MutableStateFlow<String?>(null)
    val hinweis: StateFlow<String?> = _hinweis

    @Volatile private var geladen = false

    /** Steht eine id in saetze.json UND reiter-saetze.json (abgebrochener Umzug, Abgleich): beim nächsten Speichern beide Dateien neu schreiben. */
    @Volatile private var dateienDoppelt = false
    private val sperre = Mutex()
    private val zufall = SecureRandom()

    const val SATZ_FEHLT = "Diesen mentalen Satz gibt es nicht mehr (gerade gelöscht oder per Abgleich geändert)."
    const val REITER_FEHLT = "Diesen Reiter gibt es nicht (mehr)."

    private fun datei(context: Context, pfad: String = DATEI) = File(context.filesDir, pfad)

    /** Für den Abgleich: Schreiben von außen unter derselben Sperre wie eigene Änderungen. */
    fun vonAussen(block: () -> Unit) = runBlocking {
        sperre.withLock {
            try {
                block()
            } finally {
                geladen = false
            }
        }
    }

    /** Nach dem Abgleich: neu einlesen, damit die Ansicht sofort den aktuellen Stand zeigt. */
    fun neuLaden(context: Context) = runBlocking {
        sperre.withLock {
            geladen = false
            laden(context.applicationContext)
        }
        liveAuffrischen(context, "Abgleich Mentalität")
    }

    /** Für das Live-Gedächtnis: die aktuell hinterlegten Sätze je Reiter, frisch aus den Dateien, in ihrer Reihenfolge. */
    fun gedaechtnis(context: Context): String {
        // Geladen gilt der Stand im Speicher (kein Lesen mitten im Ersetzen der Datei); nach einem Abgleich frisch aus den Dateien.
        val (liste, reiterListe) = if (geladen) _stand.value to _reiter.value else {
            val app = context.applicationContext
            val d = datei(app)
            if (DATEIEN.any { File(app.filesDir, "$it.tmp").exists() }) {
                return "NICHT VERFÜGBAR: Mentalität wird gerade gespeichert"
            }
            runCatching { liesDateien(app) }.getOrElse { return "NICHT VERFÜGBAR: Mentalität-Datei nicht lesbar" }
        }
        val namen = reiterListe.joinToString(", ") { it.name }
        if (liste.isEmpty()) return "Frank hat noch keine mentalen Sätze hinterlegt (Reiter: $namen)."
        // Die id hält einen Satz beim Bearbeiten als dasselbe Element (keine Meldung „entfernt“ und „neu“).
        val leer = reiterListe.filter { r -> saetzeImReiter(liste, reiterListe, r.id).isEmpty() }
        return reiterListe.filter { it !in leer }.joinToString("\n") { r ->
            "Reiter „${r.name}“:\n" + saetzeImReiter(liste, reiterListe, r.id)
                .joinToString("\n") { "- " + it.text.replace(Regex("\\s+"), " ") + " [id ${it.id}]" }
        } + if (leer.isEmpty()) "" else "\nLeere Reiter: " + leer.joinToString(", ") { it.name }
    }

    private fun liveAuffrischen(context: Context, anlass: String) {
        runCatching { de.frank.jarvis.gedaechtnis.Lagebild.anstossen(context.applicationContext, listOf(de.frank.jarvis.gedaechtnis.Bereich.MENTALITAET), anlass) }
    }

    /**
     * Drei-Wege-Zusammenführung für den Abgleich bei gleichzeitiger Änderung auf Handy und Tablet (für alle drei Dateien;
     * [pfad] wählt Pflichtfeld und verglichene Felder).
     * Je Eintrag (nach id): nur eine Seite geändert → deren Fassung; beide geändert → jüngere;
     * auf einer Seite gelöscht und auf der anderen unverändert → weg; neu auf einer Seite → bleibt.
     * Reihenfolge: hat nur eine Seite umsortiert, gilt deren Reihenfolge, sonst die der jüngeren.
     */
    fun fuehreZusammen(basisText: String, lokalText: String, fernText: String, fernGewinnt: Boolean, pfad: String = DATEI): String {
        val pflicht = if (pfad == REITER_DATEI) "name" else "text"
        val felder = when (pfad) {
            REITER_DATEI -> listOf("name")
            REITER_SAETZE_DATEI -> listOf("text", "wiederholungen", "reiter")
            else -> listOf("text", "wiederholungen")
        }
        fun liste(t: String): List<JSONObject> = JSONArray(t).let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                .filter { it.optLong("id", 0L) > 0L && it.optString(pflicht).isNotBlank() }
        }
        fun wert(o: JSONObject?, k: String): String? = o?.let {
            when (k) {
                "wiederholungen" -> it.optInt(k, 1).toString()
                "reiter" -> it.optLong(k, ALLGEMEIN_ID).toString()
                else -> it.optString(k)
            }
        }
        val b = liste(basisText).associateBy { it.optLong("id") }
        val l = liste(lokalText)
        val f = liste(fernText)
        val lm = l.associateBy { it.optLong("id") }
        val fm = f.associateBy { it.optLong("id") }
        fun gleich(x: JSONObject?, y: JSONObject?) = felder.all { wert(x, it) == wert(y, it) }

        val ergebnis = LinkedHashMap<Long, JSONObject>()
        for (id in (lm.keys + fm.keys)) {
            val le = lm[id]
            val fe = fm[id]
            val be = b[id]
            val wahl = if (be == null) {
                if (fernGewinnt) fe ?: le else le ?: fe
            } else when {
                le == null -> fe?.takeIf { !gleich(it, be) }
                fe == null -> le.takeIf { !gleich(it, be) }
                gleich(le, be) -> fe
                gleich(fe, be) -> le
                else -> if (fernGewinnt) fe else le
            }
            if (wahl != null) ergebnis[id] = wahl
        }

        fun folge(x: List<JSONObject>) = x.map { it.optLong("id") }.filter { it in ergebnis }
        val basisFolge = b.keys.filter { it in ergebnis }
        fun gemeinsam(x: List<Long>, y: List<Long>) = x.filter { it in y } == y.filter { it in x }
        val (erst, zweit) = when {
            gemeinsam(folge(l), basisFolge) -> folge(f) to folge(l)
            gemeinsam(folge(f), basisFolge) -> folge(l) to folge(f)
            fernGewinnt -> folge(f) to folge(l)
            else -> folge(l) to folge(f)
        }
        val reihe = erst.toMutableList()
        zweit.forEachIndexed { i, id ->
            if (id in reihe) return@forEachIndexed
            val vor = zweit.take(i).lastOrNull { it in reihe }
            reihe.add(if (vor == null) 0 else reihe.indexOf(vor) + 1, id)
        }
        return JSONArray().apply { reihe.forEach { put(ergebnis.getValue(it)) } }.toString(2)
    }

    suspend fun sicher(context: Context) {
        if (geladen) return
        sperre.withLock { laden(context.applicationContext) }
    }

    /** Liest alle drei Dateien (wirft bei beschädigtem Inhalt). */
    private fun liesDateien(context: Context): Pair<List<MentalSatz>, List<MentalReiter>> {
        val allgemein = datei(context).takeIf { it.exists() }?.let { parseListe(it.readText()) }.orEmpty()
            .map { it.copy(reiter = ALLGEMEIN_ID) }
        val andere = datei(context, REITER_SAETZE_DATEI).takeIf { it.exists() }?.let { parseListe(it.readText()) }.orEmpty()
        val reiterListe = datei(context, REITER_DATEI).takeIf { it.exists() }?.let { parseReiter(it.readText()) } ?: STANDARD_REITER
        val gesehen = HashSet<Long>()
        return vereinigeGleichnamige((allgemein + andere).filter { gesehen.add(it.id) }, reiterListe)
    }

    /**
     * Legten Handy und Tablet ohne Abgleich je einen Reiter mit gleichem Namen an, bleiben nach dem Zusammenführen beide stehen:
     * Hier zählt der erste, die Sätze des zweiten gehören ab dann zu ihm (gleich auf beiden Geräten, da dieselbe Reihenfolge).
     */
    internal fun vereinigeGleichnamige(saetze: List<MentalSatz>, reiterListe: List<MentalReiter>): Pair<List<MentalSatz>, List<MentalReiter>> {
        val erster = HashMap<String, Long>()
        val umzug = HashMap<Long, Long>()
        val rest = reiterListe.filter { r ->
            val behalten = erster.getOrPut(reiterNormiert(r.name)) { r.id }
            if (behalten != r.id) umzug[r.id] = behalten
            behalten == r.id
        }
        if (umzug.isEmpty()) return saetze to reiterListe
        return saetze.map { s -> umzug[s.reiter]?.let { s.copy(reiter = it) } ?: s } to rest
    }

    private suspend fun laden(context: Context) {
        if (geladen) return
        withContext(Dispatchers.IO) {
            fun <T> lies(pfad: String, leer: T, parse: (String) -> T): T {
                val d = datei(context, pfad)
                if (!d.exists()) return leer
                return runCatching { parse(d.readText()) }.getOrElse {
                    val name = pfad.substringAfterLast('/').removeSuffix(".json")
                    val sicherung = File(d.parentFile, "$name.defekt-${System.currentTimeMillis()}.json")
                    d.renameTo(sicherung)
                    _hinweis.value = "Eine Mentalität-Datei war beschädigt und liegt als ${sicherung.name} beiseite. Neue Sätze werden frisch gespeichert."
                    leer
                }
            }
            val allgemein = lies(DATEI, emptyList()) { parseListe(it) }.map { it.copy(reiter = ALLGEMEIN_ID) }
            val andere = lies(REITER_SAETZE_DATEI, emptyList()) { parseListe(it) }
            val allgemeinIds = allgemein.map { it.id }.toHashSet()
            dateienDoppelt = andere.any { it.id in allgemeinIds }
            val reiterListe = lies(REITER_DATEI, STANDARD_REITER) { parseReiter(it) }
            val gesehen = HashSet<Long>()
            val (saetze, reiterVereint) = vereinigeGleichnamige((allgemein + andere).filter { gesehen.add(it.id) }, reiterListe)
            _reiter.value = reiterVereint
            _stand.value = saetze
            if (reiterVereint.none { it.id == gewaehlterReiter.value }) gewaehlterReiter.value = reiterVereint.first().id
            geladen = true
        }
    }

    internal fun parseListe(jsonText: String): List<MentalSatz> {
        val a = JSONArray(jsonText)
        val gesehen = HashSet<Long>()
        val aus = ArrayList<MentalSatz>(a.length())
        for (i in 0 until a.length()) {
            val satz = a.optJSONObject(i)?.let(MentalSatz::aus) ?: continue
            if (gesehen.add(satz.id)) aus += satz
        }
        return aus
    }

    /** Reiterliste; leer oder unlesbar ergibt mindestens „Allgemein“. */
    internal fun parseReiter(jsonText: String): List<MentalReiter> {
        val a = JSONArray(jsonText)
        val gesehen = HashSet<Long>()
        val aus = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(MentalReiter::aus) }.filter { gesehen.add(it.id) }
        return aus.ifEmpty { listOf(STANDARD_REITER.first()) }
    }

    /** Format von saetze.json (ohne Reiterfeld, wie vor den Reitern). */
    internal fun serialisiereListe(liste: List<MentalSatz>, mitReiter: Boolean = false): String =
        JSONArray().apply { liste.forEach { put(it.bereinigt().json(mitReiter)) } }.toString(2)

    internal fun serialisiereReiter(liste: List<MentalReiter>): String =
        JSONArray().apply { liste.forEach { put(it.json()) } }.toString(2)

    private fun neueId(bestehend: Set<Long>): Long {
        while (true) {
            val kandidat = (zufall.nextLong() and Long.MAX_VALUE).coerceAtLeast(1_000L)
            if (kandidat !in bestehend) return kandidat
        }
    }

    private fun schreibeDatei(context: Context, pfad: String, text: String) {
        val d = datei(context, pfad).apply { parentFile?.mkdirs() }
        val tmp = File(d.parentFile, d.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(d)) {
            d.delete()
            check(tmp.renameTo(d)) { "Mentalität-Datei ließ sich nicht ersetzen" }
        }
    }

    /** Schreibt nur die Dateien, deren Inhalt sich wirklich ändert (sonst gäbe es unnötige Abgleiche). */
    private fun schreibe(context: Context, liste: List<MentalSatz>, reiterListe: List<MentalReiter> = _reiter.value) {
        val alt = _stand.value
        val allgemeinNeu = liste.filter { it.reiter == ALLGEMEIN_ID }
        val andereNeu = liste.filter { it.reiter != ALLGEMEIN_ID }
        try {
            // Reiter zuerst: Scheitert danach ein Satz-Schreiben, bleiben Sätze schlimmstenfalls ohne Reiter (sichtbar im ersten), nie weg.
            if (reiterListe != _reiter.value) {
                schreibeDatei(context, REITER_DATEI, serialisiereReiter(reiterListe))
            }
            // Lag eine id in beiden Dateien, sieht der Speicher nur eine davon: beide neu schreiben, sonst lebt die verborgene Kopie weiter.
            val doppelt = dateienDoppelt
            val allgemeinSchreiben = doppelt || allgemeinNeu != alt.filter { it.reiter == ALLGEMEIN_ID } || !datei(context).exists()
            val andereSchreiben = doppelt || andereNeu != alt.filter { it.reiter != ALLGEMEIN_ID }
            fun allgemeinDatei() { if (allgemeinSchreiben) schreibeDatei(context, DATEI, serialisiereListe(allgemeinNeu)) }
            fun andereDatei() { if (andereSchreiben) schreibeDatei(context, REITER_SAETZE_DATEI, serialisiereListe(andereNeu, mitReiter = true)) }
            // Wandert ein Satz zwischen „Allgemein“ und einem anderen Reiter, zuerst die Datei schreiben, die ihn bekommt:
            // Bricht es dazwischen ab, steht er in beiden Dateien (beim Lesen nach id zusammengefasst, beim nächsten Speichern bereinigt), geht aber nie verloren.
            val altAllgemein = alt.filter { it.reiter == ALLGEMEIN_ID }.map { it.id }.toHashSet()
            if (allgemeinNeu.any { it.id !in altAllgemein }) { allgemeinDatei(); andereDatei() } else { andereDatei(); allgemeinDatei() }
            dateienDoppelt = false
        } catch (fehler: Exception) {
            dateienDoppelt = true
            // Teilweise geschrieben: Speicher und Ansicht auf den wirklichen Stand der Dateien bringen, damit kein Vergleich danach daneben liegt.
            runCatching { liesDateien(context) }.onSuccess { (saetze, reiter) ->
                _stand.value = saetze
                _reiter.value = reiter
            }
            runCatching { de.frank.jarvis.abgleich.GedaechtnisAbgleich.anstossen() }
            throw fehler
        }
        _stand.value = allgemeinNeu + andereNeu
        _reiter.value = reiterListe
        _hinweis.value = null
        runCatching { de.frank.jarvis.abgleich.GedaechtnisAbgleich.anstossen() }
        liveAuffrischen(context, "Mentalität geändert")
    }

    suspend fun hinzufuegen(
        context: Context,
        text: String,
        wiederholungen: Int = MIN_WIEDERHOLUNGEN,
        reiterId: Long = gewaehlterReiter.value,
    ): MentalSatz? {
        val sauber = text.trim()
        if (sauber.isEmpty()) return null
        val app = context.applicationContext
        return sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _stand.value
                val ziel = reiterId.takeIf { id -> _reiter.value.any { it.id == id } } ?: _reiter.value.first().id
                val neuSatz = MentalSatz(
                    id = neueId(alt.map { it.id }.toSet()),
                    text = sauber,
                    wiederholungen = wiederholungen.coerceIn(MIN_WIEDERHOLUNGEN, MAX_WIEDERHOLUNGEN),
                    reiter = ziel,
                )
                runCatching {
                    schreibe(app, alt + neuSatz)
                    neuSatz
                }.onFailure {
                    _hinweis.value = "Der Satz ließ sich nicht speichern (Speicher voll?)."
                }.getOrNull()
            }
        }
    }

    /** Liefert null bei Erfolg (auch wenn sich nichts ändern musste), sonst den Grund. */
    suspend fun wiederholungenSetzen(context: Context, id: Long, wert: Int): String? {
        val clamped = wert.coerceIn(MIN_WIEDERHOLUNGEN, MAX_WIEDERHOLUNGEN)
        val app = context.applicationContext
        return sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _stand.value
                val vorhanden = alt.firstOrNull { it.id == id } ?: return@withContext SATZ_FEHLT
                if (vorhanden.wiederholungen == clamped) return@withContext null
                val neu = alt.map { if (it.id == id) it.copy(wiederholungen = clamped) else it }
                runCatching { schreibe(app, neu); null }
                    .getOrElse { "Die Wiederholungszahl ließ sich nicht speichern (Speicher voll?).".also { g -> _hinweis.value = g } }
            }
        }
    }

    suspend fun textAendern(context: Context, id: Long, neuerText: String): String? {
        val sauber = neuerText.trim()
        if (sauber.isEmpty()) return "Der Satz darf nicht leer sein."
        val app = context.applicationContext
        return sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _stand.value
                val vorhanden = alt.firstOrNull { it.id == id } ?: return@withContext SATZ_FEHLT
                if (vorhanden.text == sauber) return@withContext null
                val neu = alt.map { if (it.id == id) it.copy(text = sauber) else it }
                runCatching { schreibe(app, neu); null }
                    .getOrElse { "Die Änderung ließ sich nicht speichern (Speicher voll?).".also { g -> _hinweis.value = g } }
            }
        }
    }

    suspend fun loeschen(context: Context, id: Long): String? {
        val app = context.applicationContext
        return sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _stand.value
                if (alt.none { it.id == id }) return@withContext SATZ_FEHLT
                val neu = alt.filterNot { it.id == id }
                runCatching { schreibe(app, neu); null }
                    .getOrElse { "Der Satz ließ sich nicht löschen (Speicher voll?).".also { g -> _hinweis.value = g } }
            }
        }
    }

    /**
     * Kopiert einen Satz ans Ende von Reiter [zielId]: neuer Eintrag mit eigener id, gleichem Text und gleicher Wiederholungszahl;
     * das Original bleibt unverändert. Ein unbekannter Zielreiter ist ein Fehler (nie Ersatz durch einen anderen).
     */
    suspend fun kopieren(context: Context, id: Long, zielId: Long): Result<MentalSatz> {
        val app = context.applicationContext
        return sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _stand.value
                if (_reiter.value.none { it.id == zielId }) return@withContext Result.failure(IllegalStateException(REITER_FEHLT))
                if (alt.none { it.id == id }) return@withContext Result.failure(IllegalStateException(SATZ_FEHLT))
                val neu = kopiereSatz(alt, id, zielId, neueId(alt.map { it.id }.toSet() + _reiter.value.map { it.id }))
                runCatching {
                    schreibe(app, neu)
                    neu.last()
                }.onFailure { _hinweis.value = "Der Satz ließ sich nicht kopieren (Speicher voll?)." }
            }
        }
    }

    /**
     * Verschiebt einen Satz ans Ende von Reiter [zielId]: dieselbe id, derselbe Text, dieselbe Wiederholungszahl,
     * danach nicht mehr im bisherigen Reiter. Liegt er schon dort, ändert sich nichts.
     */
    suspend fun verschieben(context: Context, id: Long, zielId: Long): Result<MentalSatz> {
        val app = context.applicationContext
        return sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _stand.value
                val reiterListe = _reiter.value
                if (reiterListe.none { it.id == zielId }) return@withContext Result.failure(IllegalStateException(REITER_FEHLT))
                val satz = alt.firstOrNull { it.id == id } ?: return@withContext Result.failure(IllegalStateException(SATZ_FEHLT))
                if (effektiverReiter(satz, reiterListe) == zielId) return@withContext Result.success(satz)
                val neu = verschiebeSatz(alt, id, zielId)
                runCatching {
                    schreibe(app, neu)
                    neu.first { it.id == id }
                }.onFailure { _hinweis.value = "Der Satz ließ sich nicht verschieben (Speicher voll?)." }
            }
        }
    }

    /** Setzt einen Satz innerhalb seines Reiters an Stelle [ziel] (0 = ganz oben, über das Ende hinaus = ganz unten); liefert die neue Stelle. */
    suspend fun positionSetzen(context: Context, id: Long, ziel: Int): Result<Int> {
        val app = context.applicationContext
        return sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _stand.value
                val reiterListe = _reiter.value
                val satz = alt.firstOrNull { it.id == id } ?: return@withContext Result.failure(IllegalStateException(SATZ_FEHLT))
                val ids = saetzeImReiter(alt, reiterListe, effektiverReiter(satz, reiterListe)).map { it.id }.toMutableList()
                val stelle = ziel.coerceIn(0, ids.lastIndex)
                ids.remove(id)
                ids.add(stelle, id)
                val neu = ordneInReiter(alt, ids)
                if (neu.map { it.id } == alt.map { it.id }) return@withContext Result.success(stelle)
                runCatching {
                    schreibe(app, neu)
                    stelle
                }.onFailure { _hinweis.value = "Die neue Reihenfolge ließ sich nicht speichern (Speicher voll?)." }
            }
        }
    }

    /** Öffnet einen Reiter in der Ansicht (wie ein Tipp auf ihn). */
    fun reiterOeffnen(id: Long): Boolean {
        if (_reiter.value.none { it.id == id }) return false
        gewaehlterReiter.value = id
        return true
    }

    /**
     * Neue Reihenfolge nach Drag-and-Drop innerhalb eines Reiters: [ids] sind die Sätze dieses Reiters;
     * Sätze anderer Reiter bleiben unberührt, nicht genannte Sätze des Reiters hinten in alter Reihenfolge.
     */
    suspend fun reihenfolge(context: Context, ids: List<Long>) {
        val app = context.applicationContext
        sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _stand.value
                val neu = ordneInReiter(alt, ids)
                if (neu.map { it.id } != alt.map { it.id }) {
                    runCatching { schreibe(app, neu) }
                        .onFailure { _hinweis.value = "Die neue Reihenfolge ließ sich nicht speichern (Speicher voll?)." }
                }
            }
        }
    }

    /** Legt einen Reiter hinten an und öffnet ihn. Liefert null bei Erfolg, sonst den Grund. */
    suspend fun reiterAnlegen(context: Context, name: String): String? {
        val app = context.applicationContext
        return sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _reiter.value
                reiterNamePruefen(name, alt)?.let { return@withContext it }
                val neu = MentalReiter(neueId(alt.map { it.id }.toSet() + _stand.value.map { it.id }), name.trim())
                runCatching {
                    schreibe(app, _stand.value, alt + neu)
                    gewaehlterReiter.value = neu.id
                    null
                }.getOrElse { "Der Reiter ließ sich nicht speichern (Speicher voll?)." }
            }
        }
    }

    /** Löscht einen Reiter samt aller seiner Sätze. Der letzte verbleibende Reiter bleibt erhalten. */
    suspend fun reiterLoeschen(context: Context, id: Long): Boolean {
        val app = context.applicationContext
        return sperre.withLock {
            laden(app)
            withContext(Dispatchers.IO + NonCancellable) {
                val alt = _reiter.value
                if (alt.size <= 1 || alt.none { it.id == id }) return@withContext false
                // Nur die eigenen Sätze; Sätze ohne gültigen Reiter (nach einem Abgleich) wandern in den nächsten ersten Reiter statt mit zu verschwinden.
                val saetze = _stand.value.filterNot { it.reiter == id }
                val rest = alt.filterNot { it.id == id }
                runCatching {
                    schreibe(app, saetze, rest)
                    if (gewaehlterReiter.value == id) {
                        val i = alt.indexOfFirst { it.id == id }
                        gewaehlterReiter.value = rest[(i - 1).coerceIn(0, rest.lastIndex)].id
                    }
                    true
                }.onFailure { _hinweis.value = "Der Reiter ließ sich nicht löschen (Speicher voll?)." }.getOrDefault(false)
            }
        }
    }
}

/** Ordnet [liste] nach der Reihenfolge in [ids]; nicht genannte Sätze bleiben hinten in alter Folge. */
fun ordneNachIds(liste: List<MentalSatz>, ids: List<Long>): List<MentalSatz> {
    val rang = ids.withIndex().associate { (i, id) -> id to i }
    return liste.withIndex().sortedBy { (i, s) -> rang[s.id] ?: (ids.size + i) }.map { it.value }
}

/** Ordnet nur die in [ids] genannten Sätze an ihren bisherigen Plätzen um; alle anderen bleiben, wo sie sind. */
fun ordneInReiter(liste: List<MentalSatz>, ids: List<Long>): List<MentalSatz> {
    val menge = ids.toHashSet()
    val geordnet = ordneNachIds(liste.filter { it.id in menge }, ids).iterator()
    return liste.map { if (it.id in menge) geordnet.next() else it }
}

/** Hängt eine Kopie von Satz [id] mit der id [neueId] ans Ende von Reiter [zielId]; alles andere bleibt unverändert. */
fun kopiereSatz(liste: List<MentalSatz>, id: Long, zielId: Long, neueId: Long): List<MentalSatz> {
    val satz = liste.first { it.id == id }
    return liste + satz.copy(id = neueId, reiter = zielId)
}

/** Nimmt Satz [id] aus seiner Stelle und hängt ihn mit Reiter [zielId] ans Ende (dieselbe id, Text und Wiederholungszahl). */
fun verschiebeSatz(liste: List<MentalSatz>, id: Long, zielId: Long): List<MentalSatz> {
    val satz = liste.first { it.id == id }
    return liste.filterNot { it.id == id } + satz.copy(reiter = zielId)
}
