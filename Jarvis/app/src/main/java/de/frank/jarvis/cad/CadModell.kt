package de.frank.jarvis.cad

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Datenmodell des CAD Skills (reines Kotlin, ohne Android): ein Entwurf mit Fotos, einem parametrischen
 * Bauplan und der Maßliste. Jedes Maß trägt einen festen Buchstaben, der sich nach der Vergabe nie mehr ändert.
 * Messwerte ([Mass.wert]) sind verbindlich; Schätzungen aus Fotos und Annahmen stehen getrennt und gekennzeichnet daneben.
 */

enum class Schaetzart(val kennung: String, val titel: String) {
    FOTO("foto", "aus Fotos geschätzt"),
    ANNAHME("annahme", "Annahme, auf den Fotos nicht sichtbar"),
    /** Bei einer beschriebenen Objektidee: Astras Vorschlag, nie gemessen. */
    VORSCHLAG("vorschlag", "Vorschlag (Entwurf)"),
    UNBEKANNT("unbekannt", "unbekannt");

    companion object {
        fun aus(s: String?): Schaetzart = entries.firstOrNull { it.kennung == s?.trim()?.lowercase() } ?: UNBEKANNT
    }
}

enum class MassStatus { GEMESSEN, GESCHAETZT, FEHLT }

data class Mass(
    val buchstabe: String,
    val name: String,
    /** Zwischen welchen Punkten gemessen wird, in einem Satz. */
    val messhinweis: String = "",
    /** Franks Messwert in mm, verbindlich. */
    val wert: Double? = null,
    /** Schätzung von Astra in mm; nur Vorschau, nie verbindlich. */
    val schaetzung: Double? = null,
    val schaetzart: Schaetzart = Schaetzart.UNBEKANNT,
    /** Der Wert ist von Frank festgelegt (Objektidee oder übernommener Vorschlag), nicht nachgemessen. */
    val festgelegt: Boolean = false,
) {
    val wirksam: Double? get() = wert ?: schaetzung
    val status: MassStatus get() = when {
        wert != null -> MassStatus.GEMESSEN
        schaetzung != null -> MassStatus.GESCHAETZT
        else -> MassStatus.FEHLT
    }

    fun json(): JSONObject = JSONObject()
        .put("buchstabe", buchstabe).put("name", name).put("messhinweis", messhinweis)
        .put("wert", wert ?: JSONObject.NULL).put("schaetzung", schaetzung ?: JSONObject.NULL)
        .put("schaetzart", schaetzart.kennung).put("festgelegt", festgelegt)

    companion object {
        fun aus(o: JSONObject) = Mass(
            buchstabe = o.optString("buchstabe").trim().uppercase(Locale.ROOT),
            name = o.optString("name"),
            messhinweis = o.optString("messhinweis"),
            wert = o.zahl("wert"),
            schaetzung = o.zahl("schaetzung"),
            schaetzart = Schaetzart.aus(o.optString("schaetzart")),
            festgelegt = o.optBoolean("festgelegt"),
        )
    }
}

/** Verweis auf ein Maß: ein Buchstabe oder „mitte“ (nur bei Lochpositionen: mittig zwischen den Kanten). */
const val MITTE = "mitte"

/** Ein Abschnitt eines Drehteils: Außendurchmesser [d] über die Höhe [h], von unten nach oben gestapelt. */
data class Stufe(val d: String, val h: String)

/** Eine Bohrung entlang der Achse: Durchmesser [d], Tiefe [t] ab der vorigen Bohrungsstufe; [t] = „durch“ geht durch das ganze Teil. */
data class Bohrung(val d: String, val t: String)

/** Ein senkrechtes Durchgangsloch in einer Platte: Durchmesser und Mittelpunkt ab linker ([x]) und vorderer ([y]) Kante. */
data class Loch(val d: String, val x: String, val y: String)

const val DURCH = "durch"

sealed class Bauplan {
    abstract val typ: String
    abstract fun buchstaben(): List<String>
    abstract fun json(): JSONObject

    /** Drehteil (Abdeckkappe, Abstandshalter, Hülse, Stopfen): koaxiale Stufen außen, Bohrungen von unten und oben. */
    data class Drehteil(val stufen: List<Stufe>, val bohrungUnten: List<Bohrung>, val bohrungOben: List<Bohrung>) : Bauplan() {
        override val typ = "drehteil"
        override fun buchstaben() = (stufen.flatMap { listOf(it.d, it.h) } +
            (bohrungUnten + bohrungOben).flatMap { listOf(it.d, it.t) }).filter { it != DURCH && it != MITTE }.distinct()
        override fun json() = JSONObject().put("typ", typ)
            .put("stufen", JSONArray(stufen.map { JSONObject().put("d", it.d).put("h", it.h) }))
            .put("bohrung_unten", JSONArray(bohrungUnten.map { JSONObject().put("d", it.d).put("t", it.t) }))
            .put("bohrung_oben", JSONArray(bohrungOben.map { JSONObject().put("d", it.d).put("t", it.t) }))
    }

    /** Quaderförmige Platte oder Klotz (Länge x, Breite y, Höhe z) mit senkrechten Durchgangslöchern. */
    data class Platte(val l: String, val b: String, val h: String, val loecher: List<Loch>) : Bauplan() {
        override val typ = "platte"
        override fun buchstaben() = (listOf(l, b, h) + loecher.flatMap { listOf(it.d, it.x, it.y) }).filter { it != MITTE && it != DURCH }.distinct()
        override fun json() = JSONObject().put("typ", typ).put("l", l).put("b", b).put("h", h)
            .put("loecher", JSONArray(loecher.map { JSONObject().put("d", it.d).put("x", it.x).put("y", it.y) }))
    }

    /**
     * Freiform (Maus, Griff, organische Teile): aus mehreren Perspektiven rekonstruierte Außenform. [l], [b], [h] sind Franks
     * Gesamtmaße (Länge x, Breite y, Höhe z) und verbindlich; [umriss] (Draufsicht), [seite] (Oberkante von der Seite, x→z) und
     * [front] (Oberkante von vorn, y→z) sind aus Fotos geschätzte Konturen, relativ (werden auf die Gesamtmaße skaliert).
     * Der Körper ist die Schnittmenge der drei Silhouetten (Sichtkörper) mit ebenem Boden.
     */
    data class Freiform(val l: String, val b: String, val h: String,
                        val umriss: List<Pair<Double, Double>>, val seite: List<Pair<Double, Double>>, val front: List<Pair<Double, Double>>) : Bauplan() {
        override val typ = "freiform"
        override fun buchstaben() = listOf(l, b, h).filter { it != MITTE && it != DURCH }.distinct()
        override fun json() = JSONObject().put("typ", typ).put("l", l).put("b", b).put("h", h)
            .put("umriss", punkteJson(umriss)).put("seite", punkteJson(seite)).put("front", punkteJson(front))
    }

    companion object {
        private fun punkteJson(p: List<Pair<Double, Double>>) = JSONArray(p.map { JSONArray().put(it.first).put(it.second) })
        private fun punkte(a: JSONArray?): List<Pair<Double, Double>> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
            val e = a!!.optJSONArray(i) ?: a.optJSONObject(i)?.let { o -> JSONArray().put(o.opt("x") ?: o.opt("y")).put(o.opt("z") ?: o.opt("y")) } ?: return@mapNotNull null
            val x = e.optDouble(0); val y = e.optDouble(1)
            if (x.isFinite() && y.isFinite()) x to y else null
        }

        /** Liest einen Bauplan; wirft [IllegalArgumentException] mit einem verständlichen Grund, wenn er nicht passt. */
        fun aus(o: JSONObject): Bauplan {
            fun ref(v: Any?): String = v?.toString()?.trim()?.let { if (it.equals(MITTE, true)) MITTE else if (it.equals(DURCH, true)) DURCH else it.uppercase(Locale.ROOT) }.orEmpty()
            fun liste(name: String) = o.optJSONArray(name) ?: JSONArray()
            return when (o.optString("typ").lowercase(Locale.ROOT)) {
                "drehteil", "rotation" -> {
                    val stufen = liste("stufen").objekte().map { Stufe(ref(it.opt("d")), ref(it.opt("h"))) }
                    require(stufen.isNotEmpty()) { "Der Bauplan nennt keine Außenstufe." }
                    Drehteil(
                        stufen,
                        liste("bohrung_unten").objekte().map { Bohrung(ref(it.opt("d")), ref(it.opt("t"))) },
                        liste("bohrung_oben").objekte().map { Bohrung(ref(it.opt("d")), ref(it.opt("t"))) },
                    )
                }
                "platte", "quader" -> Platte(ref(o.opt("l")), ref(o.opt("b")), ref(o.opt("h")),
                    liste("loecher").objekte().map { Loch(ref(it.opt("d")), ref(it.opt("x")), ref(it.opt("y"))) })
                "freiform", "frei" -> Freiform(ref(o.opt("l")), ref(o.opt("b")), ref(o.opt("h")),
                    punkte(o.optJSONArray("umriss")), punkte(o.optJSONArray("seite")), punkte(o.optJSONArray("front")))
                else -> throw IllegalArgumentException("Unbekannter Bauplan-Typ „${o.optString("typ")}“.")
            }
        }
    }
}

data class AstraFrage(val text: String, val art: String = "info")

data class Verlaufseintrag(val rolle: String, val text: String, val zeit: Long)

/** Fester Stand eines Entwurfs: alles, was Zeichnung, Maßtabelle und Dateien bestimmt. */
data class CadVersion(val nr: Int, val zeit: Long, val anlass: String, val bauplan: Bauplan?, val masse: List<Mass>, val annahmen: List<String>) {
    fun json(): JSONObject = JSONObject().put("nr", nr).put("zeit", zeit).put("anlass", anlass)
        .put("bauplan", bauplan?.json() ?: JSONObject.NULL).put("masse", JSONArray(masse.map { it.json() })).put("annahmen", JSONArray(annahmen))

    companion object {
        fun aus(o: JSONObject) = CadVersion(o.optInt("nr"), o.optLong("zeit"), o.optString("anlass"),
            o.optJSONObject("bauplan")?.let { runCatching { Bauplan.aus(it) }.getOrNull() },
            (o.optJSONArray("masse") ?: JSONArray()).objekte().map { Mass.aus(it) },
            (o.optJSONArray("annahmen") ?: JSONArray()).strings())
    }
}

data class Entwurf(
    val id: String,
    val name: String = "Neues Teil",
    val erstellt: Long = System.currentTimeMillis(),
    val geaendert: Long = erstellt,
    /** Dateinamen im Fotoordner des Entwurfs, in Aufnahmereihenfolge. */
    val fotos: List<String> = emptyList(),
    val bauplan: Bauplan? = null,
    val masse: List<Mass> = emptyList(),
    val erkannt: String = "",
    val annahmen: List<String> = emptyList(),
    val fragen: List<AstraFrage> = emptyList(),
    /** Was Astra nicht abbilden kann (organische Form o. Ä.); leer, wenn der Bauplan passt. */
    val nichtAbbildbar: String = "",
    /** Buchstaben, die einmal vergeben waren: werden nie für ein anderes Maß wiederverwendet. */
    val vergeben: Set<String> = emptySet(),
    val verlauf: List<Verlaufseintrag> = emptyList(),
    val versionen: List<CadVersion> = emptyList(),
    /** Entwurf aus einer beschriebenen Objektidee (ohne Fotos begonnen): Werte sind festgelegt, nicht gemessen. */
    val ausIdee: Boolean = false,
    val idee: String = "",
) {
    /** Wie ein von Frank eingetragener Wert heißt: „gemessen“ bei Fotos, „festgelegt“ bei Idee oder übernommenem Vorschlag. */
    fun wertWort(m: Mass) = if (ausIdee || m.festgelegt) "festgelegt" else "gemessen"

    /** Dieser Entwurf mit dem Stand einer Version (für Anzeige, Export und Übergabe genau dieser Version). */
    fun mitVersion(v: CadVersion) = copy(bauplan = v.bauplan, masse = v.masse, annahmen = v.annahmen)

    /** Gleicht der Arbeitsstand der letzten Version? */
    fun letzteVersionGleich(): CadVersion? = versionen.lastOrNull()?.takeIf { it.bauplan == bauplan && it.masse == masse && it.annahmen == annahmen }

    /** Sichert den Arbeitsstand als neue Version, sofern er sich von der letzten unterscheidet; liefert Entwurf und Version. */
    fun versionSichern(anlass: String, jetzt: Long = System.currentTimeMillis()): Pair<Entwurf, CadVersion> {
        letzteVersionGleich()?.let { return this to it }
        val v = CadVersion((versionen.maxOfOrNull { it.nr } ?: 0) + 1, jetzt, anlass, bauplan, masse, annahmen)
        return copy(versionen = versionen + v, geaendert = jetzt) to v
    }

    fun mass(b: String): Mass? = masse.firstOrNull { it.buchstabe == b }
    val werte: Map<String, Double> get() = masse.mapNotNull { m -> m.wirksam?.let { m.buchstabe to it } }.toMap()
    val benutzt: List<String> get() = bauplan?.buchstaben().orEmpty()

    fun json(): JSONObject = JSONObject()
        .put("format", 1).put("id", id).put("name", name).put("erstellt", erstellt).put("geaendert", geaendert)
        .put("fotos", JSONArray(fotos))
        .put("bauplan", bauplan?.json() ?: JSONObject.NULL)
        .put("masse", JSONArray(masse.map { it.json() }))
        .put("erkannt", erkannt)
        .put("annahmen", JSONArray(annahmen))
        .put("fragen", JSONArray(fragen.map { JSONObject().put("text", it.text).put("art", it.art) }))
        .put("nicht_abbildbar", nichtAbbildbar)
        .put("vergeben", JSONArray(vergeben.sorted()))
        .put("verlauf", JSONArray(verlauf.map { JSONObject().put("rolle", it.rolle).put("text", it.text).put("zeit", it.zeit) }))
        .put("versionen", JSONArray(versionen.map { it.json() }))
        .put("aus_idee", ausIdee).put("idee", idee)

    companion object {
        fun aus(o: JSONObject) = Entwurf(
            id = o.getString("id"),
            name = o.optString("name", "Teil"),
            erstellt = o.optLong("erstellt"),
            geaendert = o.optLong("geaendert"),
            fotos = (o.optJSONArray("fotos") ?: JSONArray()).strings(),
            bauplan = o.optJSONObject("bauplan")?.let { runCatching { Bauplan.aus(it) }.getOrNull() },
            masse = (o.optJSONArray("masse") ?: JSONArray()).objekte().map { Mass.aus(it) },
            erkannt = o.optString("erkannt"),
            annahmen = (o.optJSONArray("annahmen") ?: JSONArray()).strings(),
            fragen = (o.optJSONArray("fragen") ?: JSONArray()).objekte().map { AstraFrage(it.optString("text"), it.optString("art", "info")) },
            nichtAbbildbar = o.optString("nicht_abbildbar"),
            vergeben = (o.optJSONArray("vergeben") ?: JSONArray()).strings().toSet(),
            verlauf = (o.optJSONArray("verlauf") ?: JSONArray()).objekte().map { Verlaufseintrag(it.optString("rolle"), it.optString("text"), it.optLong("zeit")) },
            versionen = (o.optJSONArray("versionen") ?: JSONArray()).objekte().map { CadVersion.aus(it) },
            ausIdee = o.optBoolean("aus_idee"),
            idee = o.optString("idee"),
        )
    }
}

/** Nächster freie Buchstabe: A … Z, danach AA, AB …; nie einer aus [vergeben]. */
fun naechsterBuchstabe(vergeben: Set<String>): String {
    var i = 0
    while (true) {
        val b = buchstabeNr(i)
        if (b !in vergeben) return b
        i++
    }
}

private fun buchstabeNr(i: Int): String = if (i < 26) ('A' + i).toString() else buchstabeNr(i / 26 - 1) + ('A' + i % 26)

/** mm-Zahl in deutscher Schreibweise: höchstens zwei Nachkommastellen, ohne überflüssige Nullen. */
fun mm(v: Double): String {
    val s = String.format(Locale.ROOT, "%.2f", v).trimEnd('0').trimEnd('.')
    return (if (s == "-0") "0" else s).replace('.', ',')
}

/** Liest eine mm-Eingabe („24,5“, „24.5 mm“); null bei leer oder ungültig. */
fun mmLesen(text: String): Double? {
    val t = text.trim().lowercase(Locale.ROOT).removeSuffix("mm").trim().replace(',', '.')
    if (t.isEmpty()) return null
    return t.toDoubleOrNull()?.takeIf { it.isFinite() }
}

internal fun JSONObject.zahl(name: String): Double? =
    if (isNull(name) || !has(name)) null else optDouble(name).takeIf { it.isFinite() } ?: optString(name).let { mmLesen(it) }

internal fun JSONArray.objekte(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }.filter { it.isNotBlank() }
