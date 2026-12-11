package de.frank.jarvis.darstellung

import org.json.JSONArray
import org.json.JSONObject

/**
 * Dynamisches Antwortdesign (experimentell) nach Google A2UI: Das Modell beschreibt zusätzlich zur vollständigen Textantwort
 * eine Darstellung als flache Liste von Bausteinen mit Kennungen (A2UI-Nachricht `updateComponents`, Protokoll v0.9). Dieser
 * Prüfer ist die Schranke davor; gespeichert wird nur die geprüfte, kanonische Form ([kanonisch]) an der Nachricht, nie ein
 * Bibliothekstyp. Gezeichnet wird über die offizielle A2UI-Laufzeit (`androidx.a2ui.compose`, siehe A2uiBibliothek.kt).
 *
 * Sicherheit: nur die Bausteine aus [ERLAUBT], reine Anzeige ohne Knöpfe, Aktionen, Datenbindung oder Code. Unbekannte oder
 * fehlerhafte Bausteine und fehlende Kinder fallen einzeln heraus ([Pruefung.ausgelassen]); Zyklen, überschrittene Grenzen oder
 * ein danach leeres Layout machen es ganz ungültig, die App zeigt dann den bisherigen Text.
 */
object A2uiLayout {
    const val PROTOKOLL = "v0.9"
    const val FLAECHE = "antwort"

    /**
     * Die Bausteine des Jarvis-Katalogs: A2UI-Grundkatalog (nur Anzeige) plus Tabelle, Diagramm (Balken, Linie, Kreis, Ring),
     * Kennzahl, Fortschritt, Plakette, Merkmale, Hinweis, Quelle; Card trägt optional einen farbigen Ton.
     */
    val ERLAUBT = setOf("Text", "Image", "Row", "Column", "List", "Card", "Divider", "Table", "Chart", "Metric", "Progress", "Badge", "KeyValue", "Callout", "Source")

    private const val MAX_BAUSTEINE = 300
    private const val MAX_TIEFE = 10
    private const val MAX_TEXT = 2_000
    private const val MAX_ZEICHEN_GESAMT = 40_000
    private const val MAX_KINDER = 40
    private const val MAX_SPALTEN = 12
    private const val MAX_ZEILEN = 80
    private const val MAX_PUNKTE = 48
    private const val MAX_REIHEN = 5
    private const val MAX_URL = 2_000

    /** Ein geprüfter Baustein. Nur diese Typen kann der Renderer zeichnen. */
    sealed interface Knoten
    enum class TextArt { H1, H2, H3, H4, H5, BODY, CAPTION }
    data class Text(val text: String, val art: TextArt) : Knoten
    enum class BildArt { ICON, AVATAR, KLEIN, MITTEL, GROSS, KOPF }
    data class Bild(val url: String, val beschreibung: String, val art: BildArt) : Knoten
    data class Zeile(val kinder: List<Knoten>) : Knoten
    data class Spalte(val kinder: List<Knoten>) : Knoten
    data class Liste(val kinder: List<Knoten>, val waagerecht: Boolean) : Knoten
    /** [ton] null = neutrale Glaskarte, sonst farbig hinterlegt. */
    data class Karte(val kind: Knoten, val ton: Ton? = null) : Knoten
    data object Trenner : Knoten
    data class Tabelle(val spalten: List<String>, val zeilen: List<List<String>>) : Knoten
    data class Reihe(val name: String, val werte: List<Double>)
    enum class DiagrammArt(val kennung: String) { BALKEN("bar"), LINIE("line"), KREIS("pie"), RING("donut") }
    data class Diagramm(val art: DiagrammArt, val titel: String, val beschriftungen: List<String>, val reihen: List<Reihe>, val einheit: String) : Knoten
    enum class Trend(val kennung: String) { HOCH("up"), RUNTER("down"), GLEICH("flat") }
    data class Kennzahl(val wert: String, val bezeichnung: String, val zusatz: String, val trend: Trend? = null, val ton: Ton? = null) : Knoten
    /** Wert von [max] als Balken oder Ring (Zielerreichung, Erholung, Akku …). */
    data class Fortschritt(val bezeichnung: String, val wert: Double, val max: Double, val zusatz: String, val ton: Ton?, val ring: Boolean) : Knoten
    /** Kleine farbige Marke („Unter Ziel“, „Gut“). */
    data class Plakette(val text: String, val ton: Ton) : Knoten
    data class Merkmale(val eintraege: List<Pair<String, String>>) : Knoten
    /** Bedeutungsfarben statt freier Farbwerte: So passen sie im hellen wie im dunklen Design. */
    enum class Ton(val kennung: String) { INFO("info"), POSITIV("positive"), WARNUNG("warning"), NEGATIV("negative"), AKZENT("accent"), NEUTRAL("neutral") }
    data class Hinweis(val text: String, val ton: Ton) : Knoten
    data class Quelle(val titel: String, val url: String) : Knoten
    /** Nur beim Entstehen ([pruefenTeil]): ein schon genannter, aber noch nicht geschriebener Baustein. Nie gespeichert. */
    data object Platzhalter : Knoten

    /** [ganz] = verletzt eine Grenze (Tiefe, Zyklus, Menge): kostet das ganze Layout, sonst nur den einen Baustein. */
    private class Ungueltig(grund: String, val ganz: Boolean = false) : Exception(grund)

    /** Ergebnis von [pruefen]: das Layout oder der Grund, warum es nicht gezeichnet wird; [ausgelassen] = einzeln verworfene Bausteine. */
    data class Pruefung(val wurzel: Knoten?, val grund: String, val ausgelassen: List<String> = emptyList())

    /** Liest das gespeicherte Layout; null = nicht vorhanden, ungültig oder nicht unterstützt (dann bleibt es beim Text). */
    fun lesen(roh: String?): Knoten? = pruefen(roh).wurzel

    /** Wie [lesen], aber je Layout nur einmal je Prozess geprüft (Scrollen durch lange Chats prüft nicht jedes Mal neu). */
    fun lesenGemerkt(roh: String): Knoten? {
        synchronized(gemerkt) { gemerkt[roh] }?.let { return it.k }
        return lesen(roh).also { synchronized(gemerkt) { gemerkt[roh] = Gemerkt(it) } }
    }

    private class Gemerkt(val k: Knoten?)
    private val gemerkt = object : LinkedHashMap<String, Gemerkt>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Gemerkt>?) = size > 64
    }

    /**
     * Prüft ein Layout. [adresseErlaubt] (nur beim Entstehen der Antwort): Bilder und Quellen, deren Adresse nicht wörtlich in
     * einem Werkzeug-Ergebnis oder in Franks Frage stand, fallen heraus (kein Nachladen von Adressen, die das Modell erfunden oder
     * aus einer präparierten Seite übernommen hat); leere Container danach ebenso.
     */
    fun pruefen(roh: String?, adresseErlaubt: ((String) -> Boolean)? = null): Pruefung {
        if (roh.isNullOrBlank()) return Pruefung(null, "kein Layout")
        if (roh.length > 200_000) return Pruefung(null, "zu groß")
        return try {
            val leser = Leser(bausteineAus(roh), adresseErlaubt)
            val w = leser.wurzel()
            Pruefung(w, "", leser.ausgelassen)
        } catch (e: Ungueltig) {
            Pruefung(null, e.message.orEmpty())
        } catch (e: Exception) {
            Pruefung(null, "kein gültiges JSON")
        }
    }

    /**
     * Zwischenstand beim Entstehen: die bisher vollständig geschriebenen Bausteine, ab „root“ gebaut. Genannte, aber noch fehlende
     * Kinder werden [Platzhalter], damit eine Reihe nicht von einer auf drei Karten springt. Dieselben Prüfungen wie [pruefen]
     * (Adressen nur mit [adresseErlaubt]); null = noch kein root oder (noch) ungültig.
     */
    fun pruefenTeil(bausteine: JSONArray, adresseErlaubt: (String) -> Boolean): Knoten? =
        try { Leser(bausteine, adresseErlaubt, teilweise = true).wurzel() } catch (e: Exception) { null }

    /**
     * Findet die Bausteinliste: eine A2UI-Nachricht `{"version":"v0.9","updateComponents":{…}}`, eine Folge solcher Nachrichten
     * (Array, `createSurface` davor wird übersprungen), `updateComponents` selbst oder nur `{"components":[…]}`.
     */
    private fun bausteineAus(roh: String): JSONArray {
        val t = roh.trim()
        if (t.startsWith("[")) {
            val folge = JSONArray(t)
            // Wie in A2UI: Ein späteres updateComponents ersetzt Bausteine gleicher id; innerhalb einer Nachricht bleibt eine doppelte id ein Fehler.
            val alle = LinkedHashMap<String, Any>()
            var ohneId = 0
            for (i in 0 until folge.length()) {
                val nachricht = folge.optJSONObject(i) ?: throw Ungueltig("Nachricht $i ist kein Objekt")
                val teil = komponentenListe(nachricht) ?: continue
                val inDieser = HashSet<String>()
                for (k in 0 until teil.length()) {
                    val b = teil.get(k)
                    val id = (b as? JSONObject)?.optString("id").orEmpty()
                    if (id.isNotEmpty() && !inDieser.add(id)) throw Ungueltig("id $id doppelt")
                    alle[id.ifEmpty { "\u0000${ohneId++}" }] = b
                }
            }
            if (alle.isEmpty()) throw Ungueltig("keine Bausteine")
            return JSONArray(alle.values)
        }
        return komponentenListe(JSONObject(t)) ?: throw Ungueltig("keine Bausteine")
    }

    private fun komponentenListe(o: JSONObject): JSONArray? {
        o.optString("version").takeIf { it.isNotEmpty() }?.let { v -> if (!v.startsWith("v0.9") && !v.startsWith("v1")) throw Ungueltig("Protokoll $v nicht unterstützt") }
        if (o.has("deleteSurface") || o.has("updateDataModel")) throw Ungueltig("Datenmodell und Flächenwechsel nicht unterstützt")
        val update = o.optJSONObject("updateComponents") ?: o
        return update.optJSONArray("components")
    }

    /** Baut den Baum ab „root“ (sonst dem ersten Baustein), prüft dabei jede Eigenschaft und alle Grenzen. */
    private class Leser(liste: JSONArray, private val adresseErlaubt: ((String) -> Boolean)?, private val teilweise: Boolean = false) {
        private val nachId = LinkedHashMap<String, JSONObject>()
        private var gebaut = 0
        private var zeichen = 0
        /** Einzelne fehlerhafte Inhaltsbausteine fallen heraus statt des ganzen Layouts; der Grund steht hier fürs Logbuch. */
        val ausgelassen = mutableListOf<String>()

        init {
            if (liste.length() > MAX_BAUSTEINE) throw Ungueltig("mehr als $MAX_BAUSTEINE Bausteine")
            for (i in 0 until liste.length()) {
                val b = liste.optJSONObject(i) ?: throw Ungueltig("Baustein $i ist kein Objekt")
                val id = b.optString("id").ifEmpty { throw Ungueltig("Baustein $i ohne id") }
                if (nachId.put(id, b) != null) throw Ungueltig("id $id doppelt")
            }
        }

        fun wurzel(): Knoten {
            if (teilweise && !nachId.containsKey("root")) throw Ungueltig("root fehlt noch")
            val start = if (nachId.containsKey("root")) "root" else nachId.keys.firstOrNull() ?: throw Ungueltig("keine Bausteine")
            return knoten(start, 0, HashSet()) ?: throw Ungueltig(if (ausgelassen.isEmpty()) "nach dem Aussortieren nicht freigegebener Adressen leer" else "leer: " + ausgelassen.joinToString("; ").take(300))
        }

        /** null = Baustein fällt heraus (Bild oder Quelle mit nicht freigegebener Adresse, danach leerer Container). */
        private fun knoten(id: String, tiefe: Int, pfad: HashSet<String>): Knoten? {
            if (tiefe > MAX_TIEFE) throw Ungueltig("zu tief verschachtelt", ganz = true)
            if (!pfad.add(id)) throw Ungueltig("Zyklus bei $id", ganz = true)
            if (++gebaut > MAX_BAUSTEINE) throw Ungueltig("zu viele Bausteine", ganz = true)
            val b = nachId[id] ?: return (if (teilweise) Platzhalter else weg(id, "Baustein fehlt")).also { pfad.remove(id) }
            // Inhaltsfehler (unbekannter Typ, Aktion, kaputte Werte) kosten nur diesen Baustein; Grenzen und Zyklen das ganze Layout.
            val k = try { inhalt(id, b, tiefe, pfad) } catch (e: Ungueltig) {
                if (e.ganz) throw e
                weg(id, e.message.orEmpty())
            }
            pfad.remove(id)
            return k
        }

        private fun weg(id: String, grund: String): Knoten? { if (ausgelassen.size < 20) ausgelassen += "$id: $grund"; return null }

        private fun inhalt(id: String, b: JSONObject, tiefe: Int, pfad: HashSet<String>): Knoten? {
            val art = art(b)
            if (art !in ERLAUBT) throw Ungueltig("Baustein $art nicht erlaubt")
            // Keine Aktionen, keine Bindung an Daten oder Funktionen: reine Anzeige.
            if (b.has("action") || b.has("actions") || b.has("onClick") || b.has("checks")) throw Ungueltig("Aktionen nicht erlaubt")
            return when (art) {
                "Text" -> Text(text(b, "text", pflicht = true), textArt(b.optString("variant")))
                "Image" -> url(b, "url").takeIf { frei(it) }?.let { Bild(it, text(b, "description").ifEmpty { text(b, "alt") }, bildArt(b.optString("variant"))) }
                "Row" -> kinder(b, tiefe, pfad)?.let { Zeile(it) }
                "Column" -> kinder(b, tiefe, pfad)?.let { Spalte(it) }
                "List" -> kinder(b, tiefe, pfad)?.let { Liste(it, b.optString("direction") == "horizontal") }
                "Card" -> b.optString("child").ifEmpty { throw Ungueltig("Card ohne child") }.let { knoten(it, tiefe + 1, pfad) }?.let { Karte(it, kartenTon(b.optString("tone"))) }
                "Divider" -> Trenner
                "Table" -> tabelle(b)
                "Chart" -> diagramm(b)
                "Metric" -> Kennzahl(text(b, "value", pflicht = true), text(b, "label"), text(b, "caption"),
                    when (b.optString("trend").lowercase()) { "up", "rising", "hoch" -> Trend.HOCH; "down", "falling", "runter" -> Trend.RUNTER; "flat", "stable", "gleich" -> Trend.GLEICH; else -> null },
                    b.optString("tone").takeIf { it.isNotEmpty() }?.let(::ton))
                "Progress" -> fortschritt(b)
                "Badge" -> Plakette(text(b, "text", pflicht = true).take(40), ton(b.optString("tone")))
                "KeyValue" -> merkmale(b)
                "Callout" -> Hinweis(text(b, "text", pflicht = true), ton(b.optString("tone")).let { if (it == Ton.NEUTRAL) Ton.INFO else it })
                "Source" -> url(b, "url").takeIf { frei(it) }?.let { u -> Quelle(text(b, "title").ifEmpty { u }, u) }
                else -> throw Ungueltig("Baustein $art nicht erlaubt")
            }
        }

        private fun zahl(b: JSONObject, feld: String): Double? = when (val v = b.opt(feld)) {
            is Number -> v.toDouble()
            is String -> v.replace(',', '.').trim().removeSuffix("%").trim().toDoubleOrNull()
            else -> null
        }?.takeIf { it.isFinite() }

        private fun fortschritt(b: JSONObject): Fortschritt {
            val wert = zahl(b, "value") ?: throw Ungueltig("Progress: value keine Zahl")
            val max = zahl(b, "max") ?: 100.0
            if (max <= 0) throw Ungueltig("Progress: max nicht positiv")
            return Fortschritt(text(b, "label"), wert, max, text(b, "caption"), b.optString("tone").takeIf { it.isNotEmpty() }?.let(::ton), b.optString("variant") == "ring")
        }

        /** A2UI v0.9 schreibt den Typ als Zeichenkette in „component“; ältere Entwürfe als einziges Schlüsselobjekt. */
        private fun art(b: JSONObject): String = when (val c = b.opt("component")) {
            is String -> c
            is JSONObject -> c.keys().asSequence().singleOrNull()?.also { name -> c.optJSONObject(name)?.let { p -> p.keys().forEach { k -> if (!b.has(k)) b.put(k, p.get(k)) } } }
                ?: throw Ungueltig("Bausteintyp unklar")
            else -> throw Ungueltig("Baustein ohne Typ")
        }

        private fun frei(url: String) = adresseErlaubt?.invoke(url) ?: true

        private fun kinder(b: JSONObject, tiefe: Int, pfad: HashSet<String>): List<Knoten>? {
            val ids = when (val c = b.opt("children")) {
                is JSONArray -> (0 until c.length()).map { c.opt(it) as? String ?: throw Ungueltig("Kind ist keine id") }
                // A2UI-Form {"explicitList": [...]}; Vorlagen mit Datenbindung („template“) gibt es hier nicht.
                is JSONObject -> c.optJSONArray("explicitList")?.let { l -> (0 until l.length()).map { l.optString(it) } } ?: throw Ungueltig("Kinder-Vorlagen nicht unterstützt")
                null -> emptyList()
                else -> throw Ungueltig("children unklar")
            }
            if (ids.size > MAX_KINDER) throw Ungueltig("zu viele Kinder")
            if (ids.isEmpty()) throw Ungueltig("leerer Container")
            return ids.mapNotNull { knoten(it, tiefe + 1, pfad) }.ifEmpty { null }
        }

        /** Nur wörtliche Texte: eine Zeichenkette oder {"literalString": …}; Pfade ins Datenmodell gibt es nicht. */
        private fun text(b: JSONObject, feld: String, pflicht: Boolean = false): String {
            val roh = when (val v = b.opt(feld)) {
                null, JSONObject.NULL -> if (pflicht) throw Ungueltig("$feld fehlt") else return ""
                is String -> v
                is Number, is Boolean -> v.toString()
                is JSONObject -> if (v.has("literalString")) v.optString("literalString") else throw Ungueltig("$feld ist keine feste Zeichenkette")
                else -> throw Ungueltig("$feld unklar")
            }
            val t = roh.trim()
            if (pflicht && t.isEmpty()) throw Ungueltig("$feld leer")
            if (t.length > MAX_TEXT) throw Ungueltig("$feld zu lang")
            zeichen += t.length
            if (zeichen > MAX_ZEICHEN_GESAMT) throw Ungueltig("zu viel Text", ganz = true)
            return t
        }

        /** Nur https-Adressen ohne Zugangsdaten: Bilder und Quellen kommen aus dem Netz, nie aus Dateien der App. */
        private fun url(b: JSONObject, feld: String): String {
            val u = text(b, feld, pflicht = true)
            if (u.length > MAX_URL) throw Ungueltig("Adresse zu lang")
            val uri = runCatching { java.net.URI(u) }.getOrNull() ?: throw Ungueltig("Adresse ungültig")
            if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrEmpty() || uri.userInfo != null) throw Ungueltig("nur https-Adressen")
            if (!oeffentlich(uri.host)) throw Ungueltig("nur öffentliche Hosts")
            return u
        }

        private fun zellen(a: JSONArray?, max: Int, was: String): List<String> {
            if (a == null) throw Ungueltig("$was fehlt")
            if (a.length() > max) throw Ungueltig("$was zu viele")
            return (0 until a.length()).map { i ->
                val v = a.opt(i)
                val t = when (v) { is String -> v; is Number, is Boolean -> v.toString(); null, JSONObject.NULL -> ""; else -> throw Ungueltig("$was: Zelle unklar") }.trim()
                if (t.length > MAX_TEXT) throw Ungueltig("$was: Zelle zu lang")
                zeichen += t.length
                if (zeichen > MAX_ZEICHEN_GESAMT) throw Ungueltig("zu viel Text", ganz = true)
                t
            }
        }

        private fun tabelle(b: JSONObject): Tabelle {
            val spalten = zellen(b.optJSONArray("columns"), MAX_SPALTEN, "columns")
            if (spalten.isEmpty()) throw Ungueltig("Tabelle ohne Spalten")
            val rows = b.optJSONArray("rows") ?: throw Ungueltig("Tabelle ohne rows")
            if (rows.length() == 0 || rows.length() > MAX_ZEILEN) throw Ungueltig("Tabelle: Zeilenzahl")
            val zeilen = (0 until rows.length()).map { i ->
                zellen(rows.optJSONArray(i), MAX_SPALTEN, "Zeile $i").let { z -> (z + List((spalten.size - z.size).coerceAtLeast(0)) { "" }).take(spalten.size) }
            }
            return Tabelle(spalten, zeilen)
        }

        private fun diagramm(b: JSONObject): Diagramm {
            val art = when (b.optString("chartType", "bar")) { "bar", "" -> DiagrammArt.BALKEN; "line" -> DiagrammArt.LINIE; "pie" -> DiagrammArt.KREIS; "donut" -> DiagrammArt.RING; else -> throw Ungueltig("Diagrammart nicht unterstützt") }
            val beschriftungen = zellen(b.optJSONArray("labels"), MAX_PUNKTE, "labels")
            if (beschriftungen.isEmpty()) throw Ungueltig("Diagramm ohne labels")
            val series = b.optJSONArray("series") ?: throw Ungueltig("Diagramm ohne series")
            if (series.length() == 0 || series.length() > MAX_REIHEN) throw Ungueltig("Diagramm: Reihenzahl")
            if ((art == DiagrammArt.KREIS || art == DiagrammArt.RING) && series.length() != 1) throw Ungueltig("Kreisdiagramm: genau eine Reihe")
            val reihen = (0 until series.length()).map { i ->
                val s = series.optJSONObject(i) ?: throw Ungueltig("Reihe $i unklar")
                val w = s.optJSONArray("values") ?: throw Ungueltig("Reihe $i ohne values")
                if (w.length() != beschriftungen.size) throw Ungueltig("Reihe $i: Anzahl passt nicht zu labels")
                val werte = (0 until w.length()).map { k ->
                    val v = w.opt(k)
                    val d = (v as? Number)?.toDouble() ?: (v as? String)?.replace(',', '.')?.toDoubleOrNull() ?: throw Ungueltig("Reihe $i: Wert $k keine Zahl")
                    if (!d.isFinite()) throw Ungueltig("Reihe $i: Wert $k nicht endlich")
                    d
                }
                Reihe(text(s, "name"), werte)
            }
            if ((art == DiagrammArt.KREIS || art == DiagrammArt.RING) && (reihen[0].werte.any { it < 0 } || reihen[0].werte.sum() <= 0)) throw Ungueltig("Kreisdiagramm: nur positive Anteile")
            return Diagramm(art, text(b, "title"), beschriftungen, reihen, text(b, "unit"))
        }

        private fun merkmale(b: JSONObject): Merkmale {
            val items = b.optJSONArray("items") ?: throw Ungueltig("KeyValue ohne items")
            if (items.length() == 0 || items.length() > MAX_ZEILEN) throw Ungueltig("KeyValue: Anzahl")
            return Merkmale((0 until items.length()).map { i ->
                val e = items.optJSONObject(i) ?: throw Ungueltig("KeyValue $i unklar")
                text(e, "label", pflicht = true) to text(e, "value", pflicht = true)
            })
        }

        private fun textArt(v: String) = when (v.lowercase()) { "h1" -> TextArt.H1; "h2" -> TextArt.H2; "h3" -> TextArt.H3; "h4" -> TextArt.H4; "h5" -> TextArt.H5; "caption" -> TextArt.CAPTION; else -> TextArt.BODY }
        private fun bildArt(v: String) = when (v) { "icon" -> BildArt.ICON; "avatar" -> BildArt.AVATAR; "smallFeature" -> BildArt.KLEIN; "largeFeature" -> BildArt.GROSS; "header" -> BildArt.KOPF; else -> BildArt.MITTEL }
    }

    /** Ton einer Karte: leer, „neutral“ oder unbekannt = die neutrale Glaskarte (null), sonst farbig. */
    internal fun kartenTon(v: String): Ton? = ton(v).takeIf { it != Ton.NEUTRAL }

    internal fun ton(v: String): Ton = when (v.lowercase()) {
        "positive", "success", "good", "gut" -> Ton.POSITIV
        "warning", "caution" -> Ton.WARNUNG
        "negative", "danger", "error", "bad", "critical" -> Ton.NEGATIV
        "accent", "primary", "highlight", "brand" -> Ton.AKZENT
        "info" -> Ton.INFO
        else -> Ton.NEUTRAL
    }

    /** Keine IP-Adressen und keine Namen aus Heim-, VPN- oder lokalen Netzen: Bilder lädt die App von selbst. */
    internal fun oeffentlich(host: String): Boolean {
        val h = host.lowercase().trimEnd('.').removePrefix("[").removeSuffix("]")
        if (!h.contains('.') || h.contains(':')) return false
        if (h.all { it.isDigit() || it == '.' }) return false
        return listOf(".local", ".lan", ".home", ".internal", ".localhost", ".intranet", ".fritz.box", ".home.arpa").none { h.endsWith(it) } && h !in setOf("localhost", "fritz.box", "speedport.ip", "tendawifi.com")
    }

    /** Der Text eines Layouts in Lesereihenfolge: Rückfall, falls das Modell die "antwort" leer ließ. */
    fun klartext(k: Knoten): String = buildList { sammeln(k, this) }.joinToString("\n").trim()

    private fun sammeln(k: Knoten, aus: MutableList<String>) {
        when (k) {
            is Text -> aus += k.text
            is Spalte -> k.kinder.forEach { sammeln(it, aus) }
            is Zeile -> k.kinder.forEach { sammeln(it, aus) }
            is Liste -> k.kinder.forEach { sammeln(it, aus) }
            is Karte -> { sammeln(k.kind, aus); aus += "" }
            is Tabelle -> { aus += k.spalten.joinToString(" · "); k.zeilen.forEach { aus += "- " + it.joinToString(" · ") } }
            is Fortschritt -> aus += listOf(k.bezeichnung, "${k.wert.toString().removeSuffix(".0")} von ${k.max.toString().removeSuffix(".0")}").filter { it.isNotEmpty() }.joinToString(": ") + (if (k.zusatz.isNotEmpty()) " (${k.zusatz})" else "")
            is Plakette -> aus += k.text
            is Diagramm -> { if (k.titel.isNotEmpty()) aus += k.titel; k.reihen.forEach { r -> aus += (if (r.name.isNotEmpty()) r.name + ": " else "") + k.beschriftungen.zip(r.werte).joinToString(", ") { (l, w) -> "$l ${w.toString().removeSuffix(".0")}${if (k.einheit.isEmpty()) "" else " " + k.einheit}" } } }
            is Kennzahl -> aus += listOf(k.bezeichnung, k.wert).filter { it.isNotEmpty() }.joinToString(": ") + (if (k.zusatz.isNotEmpty()) " (${k.zusatz})" else "")
            is Merkmale -> k.eintraege.forEach { (l, w) -> aus += "- $l: $w" }
            is Hinweis -> aus += k.text
            is Quelle -> aus += "Quelle: ${k.titel}"
            is Bild, Trenner, Platzhalter -> {}
        }
    }

    /**
     * Schreibt einen geprüften Baum als kanonische A2UI-v0.9-Nachrichtenfolge (createSurface + updateComponents) mit frischen ids.
     * Gespeichert wird nur diese Form: Sie enthält nur Freigegebenes und lässt sich unverändert an eine A2UI-Bibliothek geben.
     */
    fun kanonisch(wurzel: Knoten): String {
        val liste = JSONArray()
        var n = 0
        fun neu(k: Knoten, id: String = "b${n++}"): String {
            val o = JSONObject().put("id", id)
            fun kinder(l: List<Knoten>) = JSONArray(l.map { neu(it) })
            when (k) {
                is Text -> o.put("component", "Text").put("text", k.text).put("variant", k.art.name.lowercase())
                is Bild -> o.put("component", "Image").put("url", k.url).put("description", k.beschreibung).put("variant", when (k.art) {
                    BildArt.ICON -> "icon"; BildArt.AVATAR -> "avatar"; BildArt.KLEIN -> "smallFeature"; BildArt.MITTEL -> "mediumFeature"; BildArt.GROSS -> "largeFeature"; BildArt.KOPF -> "header" })
                is Zeile -> o.put("component", "Row").put("children", kinder(k.kinder))
                is Spalte -> o.put("component", "Column").put("children", kinder(k.kinder))
                is Liste -> o.put("component", "List").put("children", kinder(k.kinder)).put("direction", if (k.waagerecht) "horizontal" else "vertical")
                is Karte -> o.put("component", "Card").put("child", neu(k.kind)).apply { k.ton?.let { put("tone", it.kennung) } }
                Trenner, Platzhalter -> o.put("component", "Divider")
                is Tabelle -> o.put("component", "Table").put("columns", JSONArray(k.spalten)).put("rows", JSONArray(k.zeilen.map { JSONArray(it) }))
                is Diagramm -> o.put("component", "Chart").put("chartType", k.art.kennung).put("title", k.titel).put("labels", JSONArray(k.beschriftungen))
                    .put("series", JSONArray(k.reihen.map { r -> JSONObject().put("name", r.name).put("values", JSONArray(r.werte)) })).put("unit", k.einheit)
                is Kennzahl -> o.put("component", "Metric").put("value", k.wert).put("label", k.bezeichnung).put("caption", k.zusatz)
                    .apply { k.trend?.let { put("trend", it.kennung) }; k.ton?.let { put("tone", it.kennung) } }
                is Fortschritt -> o.put("component", "Progress").put("label", k.bezeichnung).put("value", k.wert).put("max", k.max).put("caption", k.zusatz)
                    .put("variant", if (k.ring) "ring" else "bar").apply { k.ton?.let { put("tone", it.kennung) } }
                is Plakette -> o.put("component", "Badge").put("text", k.text).put("tone", k.ton.kennung)
                is Merkmale -> o.put("component", "KeyValue").put("items", JSONArray(k.eintraege.map { (l, w) -> JSONObject().put("label", l).put("value", w) }))
                is Hinweis -> o.put("component", "Callout").put("text", k.text).put("tone", k.ton.kennung)
                is Quelle -> o.put("component", "Source").put("title", k.titel).put("url", k.url)
            }
            liste.put(o)
            return id
        }
        neu(wurzel, "root")
        return JSONArray()
            .put(JSONObject().put("version", PROTOKOLL).put("createSurface", JSONObject().put("surfaceId", FLAECHE).put("catalogId", KATALOG)))
            .put(JSONObject().put("version", PROTOKOLL).put("updateComponents", JSONObject().put("surfaceId", FLAECHE).put("components", liste)))
            .toString()
    }

    /** Kennung des Jarvis-Katalogs (Grundkatalog-Anzeige plus eigene Bausteine), wie A2UI sie in createSurface erwartet. */
    const val KATALOG = "https://jarvis.frank.de/a2ui/catalogs/antwort/v1"

    /**
     * Ein gespeichertes Layout zum Zeichnen: nur die kanonische Form (createSurface mit dem Jarvis-Katalog), die beim Entstehen
     * gefiltert wurde. Frühere, ungefilterte Rohformen (nur 1.8.1036) zeigen wieder den Text.
     */
    fun lesenGespeichert(roh: String): Knoten? = if (istKanonisch(roh)) lesenGemerkt(roh) else null

    private fun istKanonisch(roh: String): Boolean = roh.trimStart().startsWith("[") && roh.contains("\"createSurface\"") && roh.contains(KATALOG.replace("/", "\\/")) ||
        roh.trimStart().startsWith("[") && roh.contains("\"createSurface\"") && roh.contains(KATALOG)

    /**
     * Auftrag an den Gestalter (eigener Modellschritt NACH der fertigen Antwort, getippt wie gesprochen): Die Antwort selbst,
     * ihre Sprachausgabe und das Hauptmodell bleiben dadurch genau wie im klassischen Design; das Layout kommt danach dazu.
     */
    val GESTALTER = """
Du bist der UI-Gestalter von Jarvis (Franks Assistent-App, Android, Handy und Tablet). Du bekommst Franks Frage, das Material (Werkzeug-Ergebnisse) und Jarvis' Textantwort; schreibt Jarvis sie noch parallel aus demselben Material, fehlt sie: Dann gestalte aus Frage und Material, der Text steht als Volltext unter deiner Oberfläche; zeige in diesem Fall nur Daten und Fakten aus dem Material (Kennzahlen, Verläufe, Vergleiche, Tabellen, Anteile), keine eigenen Bewertungen, Empfehlungen, Plaketten mit Urteil oder Callouts, und Töne nur nach Zielwerten, die im Material stehen. Baue daraus eine echte, visuell starke Oberfläche nach Google A2UI v0.9, die den Inhalt auf einen Blick erfassbar macht, ähnlich einem modernen Dashboard: eigenständige Karten mit farbigen Hintergründen, große Kennzahlen, Fortschrittsbalken und -ringe, Kreis- und Ringdiagramme für Anteile, Verlaufskurven, Balken für Vergleiche, Tabellen, Bilder, Plaketten und Hinweise. Kein Fließtext-Abklatsch: Wandle Zahlen, Listen, Vergleiche und Bewertungen in passende Bausteine; Fließtext nur kurz als Einordnung (body, höchstens zwei Sätze je Karte).

Antworte mit GENAU einem JSON-Objekt und sonst nichts:
{"components": [ … ]}
Nur wenn die Antwort lediglich eine kurze Bestätigung, Rückfrage oder ein einzelner Satz ohne Struktur ist: {"keine": true}

components ist eine flache Liste; jeder Baustein hat "id" und "component"; der mit id "root" ist die Wurzel (meist eine Column); Kinder nennst du per id. Die Oberfläche wird schon gezeichnet, während du schreibst: root ZUERST, danach jeden Baustein direkt nach seinem Eltern-Baustein in Lesereihenfolge von oben nach unten (Tiefensuche, Geschwister in Anzeigereihenfolge), die wichtigste Aussage und Kennzahlen zuerst. Erlaubt sind nur:
- Text: "text", "variant" (h2, h3, h4, body, caption)
- Column / Row: "children" [ids]. Row = nebeneinander (auf schmalen Displays wischbar), ideal für 2–4 Kennzahl-Karten oder Vergleichskarten.
- List: "children" [ids], "direction" ("vertical" oder "horizontal")
- Card: "child" (eine id, meist eine Column), "tone" (accent, positive, warning, negative, info, neutral) = farbiger Hintergrund. Nutze Töne bewusst: gut/im Ziel positive, auffällig warning, schlecht negative, Überschrift/Hauptaussage accent.
- Divider
- Metric: "value" (groß, mit Einheit, z. B. "26 ms"), "label", "caption" (Vergleich, z. B. "Ø 33 ms"), "trend" (up, down, flat), "tone"
- Progress: "label", "value" (Zahl), "max" (Zahl, Vorgabe 100), "caption", "tone", "variant" ("bar" oder "ring") = Zielerreichung, Erholung, Score, Anteil vom Ziel
- Chart: "chartType" ("bar", "line", "pie", "donut"), "title", "labels" [Texte], "series" [{"name", "values" [Zahlen, so viele wie labels]}], "unit". line = Verlauf über Zeit; bar = Vergleich; pie/donut = Anteile eines Ganzen (genau eine Reihe, nur positive Werte).
- Table: "columns" [Texte], "rows" [[Texte]] (höchstens 12 Spalten, 80 Zeilen)
- KeyValue: "items" [{"label", "value"}]
- Badge: "text" (1–3 Wörter), "tone"
- Callout: "text", "tone" (info, positive, warning, negative) = Empfehlung oder Warnung
- Image: "url" (nur https-Adressen, die wörtlich im Material stehen; nie erfinden), "description", "variant" (smallFeature, mediumFeature, largeFeature)
- Source: "title", "url" (nur echte Quellen aus dem Material)
Regeln: Zahlen und Fakten NUR aus Antwort (falls vorhanden) und Material, nichts erfinden, nichts weglassen, was Frank wissen muss. Keine Knöpfe, keine Aktionen, keine Datenbindung, kein Markdown. Höchstens 120 Bausteine. Deutsche Texte, kurze Beschriftungen.
Aufbau-Vorbild Gesundheits-Dashboard: root Column → Card(accent) mit h2-Titel und caption; Row aus 3 Card mit je Metric (HRV, Ruhepuls, VO2max, Ton nach Ziel); Card mit Progress-Ringen (Erholung, Schlafziel); Card mit Chart line (Verlauf); Card mit Chart donut (Schlafphasen); Callout mit Empfehlung.
Aufbau-Vorbild Vergleich: root Column → h2 → Row aus je einer Card pro Kandidat (Image, h3, Metric Preis, KeyValue, Badge) → Chart bar mit der wichtigsten Vergleichsgröße → Callout mit Empfehlung.
""".trim()

    /** Beispiel für die Vorschau im Reiter UI: ein Gesundheits-Dashboard aus Beispieldaten, so wie der Gestalter es baut. */
    val BEISPIEL_GESUNDHEIT = """{"components":[
{"id":"root","component":"Column","children":["kopf","reihe","ziele","verlauf","schlaf","rat"]},
{"id":"kopf","component":"Card","tone":"accent","child":"kopfS"},
{"id":"kopfS","component":"Column","children":["kopfT","kopfU","kopfB"]},
{"id":"kopfT","component":"Text","text":"Dein Gesundheits-Check","variant":"h2"},
{"id":"kopfU","component":"Text","text":"Beispieldaten · Donnerstag","variant":"caption"},
{"id":"kopfB","component":"Row","children":["b1","b2"]},
{"id":"b1","component":"Badge","text":"Erholung niedrig","tone":"warning"},
{"id":"b2","component":"Badge","text":"Schlafziel erreicht","tone":"positive"},
{"id":"reihe","component":"Row","children":["c1","c2","c3"]},
{"id":"c1","component":"Card","tone":"negative","child":"m1"},
{"id":"m1","component":"Metric","value":"26 ms","label":"HRV","caption":"Ø 33 ms","trend":"down","tone":"negative"},
{"id":"c2","component":"Card","tone":"warning","child":"m2"},
{"id":"m2","component":"Metric","value":"66","label":"Ruhepuls","caption":"Ø 60 Schläge","trend":"up","tone":"warning"},
{"id":"c3","component":"Card","tone":"positive","child":"m3"},
{"id":"m3","component":"Metric","value":"44","label":"VO2max","caption":"Ø 42","trend":"up","tone":"positive"},
{"id":"ziele","component":"Card","child":"zS"},
{"id":"zS","component":"Column","children":["zT","zR","zB"]},
{"id":"zT","component":"Text","text":"Ziele heute","variant":"h3"},
{"id":"zR","component":"Row","children":["p1","p2"]},
{"id":"p1","component":"Progress","label":"Erholung","value":44,"max":100,"caption":"Ø 61 %","tone":"warning","variant":"ring"},
{"id":"p2","component":"Progress","label":"Schlaf","value":10.8,"max":9,"caption":"10,8 von 9 Std.","tone":"positive","variant":"ring"},
{"id":"zB","component":"Progress","label":"Tiefschlafanteil","value":16,"max":19,"caption":"16 % statt üblich 19 %","tone":"warning","variant":"bar"},
{"id":"verlauf","component":"Card","child":"vS"},
{"id":"vS","component":"Column","children":["vC"]},
{"id":"vC","component":"Chart","chartType":"line","title":"HRV der Woche","labels":["Fr","Sa","So","Mo","Di","Mi","Do"],"series":[{"name":"HRV","values":[35,34,31,29,30,27,26]}],"unit":"ms"},
{"id":"schlaf","component":"Card","child":"sS"},
{"id":"sS","component":"Column","children":["sC"]},
{"id":"sC","component":"Chart","chartType":"donut","title":"Schlafphasen","labels":["Tiefschlaf","Traumschlaf","Leichtschlaf","Wach"],"series":[{"name":"Minuten","values":[101,155,352,40]}],"unit":"min"},
{"id":"rat","component":"Callout","text":"Heute locker bleiben: Spaziergang statt Intervalle, abends Atemübung und früh ins Bett.","tone":"info"}
]}"""

    /** Dieselben Beispieldaten im klassischen Design (Text mit leichtem Markdown), für den Vergleich in der Vorschau. */
    const val BEISPIEL_TEXT = "### Dein Gesundheits-Check\n\n- ❤️ **HRV 26 ms** (Ø 33 ms), gesunken\n- 💓 **Ruhepuls 66** (Ø 60), gestiegen\n- 🏃 **VO2max 44** (Ø 42)\n- 💤 **Schlaf 10,8 Std.**, Tiefschlafanteil 16 %\n- ⚠️ **Erholung 44 %** (Ø 61 %)\n\nHeute locker bleiben: Spaziergang statt Intervalle, abends Atemübung und früh ins Bett."
}
