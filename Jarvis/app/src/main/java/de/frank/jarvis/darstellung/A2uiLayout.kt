package de.frank.jarvis.darstellung

import org.json.JSONArray
import org.json.JSONObject

/**
 * Dynamisches Antwortdesign (experimentell) nach Google A2UI: Das Modell beschreibt zusätzlich zur vollständigen Textantwort
 * eine Darstellung als flache Liste von Bausteinen mit Kennungen (A2UI-Nachricht `updateComponents`, Protokoll v0.9). Dieser
 * Prüfer ist die Schranke davor; gespeichert wird nur die geprüfte, kanonische Form ([kanonisch]) an der Nachricht, nie ein
 * Bibliothekstyp. Gezeichnet wird über die offizielle A2UI-Laufzeit (`androidx.a2ui.compose`, siehe A2uiBibliothek.kt).
 *
 * Sicherheit: nur die Bausteine aus [ERLAUBT], reine Anzeige ohne Knöpfe, Aktionen, Datenbindung oder Code. Alles Unbekannte,
 * Zyklen, fehlende Kinder oder überschrittene Grenzen machen das ganze Layout ungültig; die App zeigt dann den bisherigen Text.
 */
object A2uiLayout {
    const val PROTOKOLL = "v0.9"
    const val FLAECHE = "antwort"

    /** Die Bausteine des Jarvis-Katalogs: A2UI-Grundkatalog (nur Anzeige) plus Tabelle, Diagramm, Kennzahl, Merkmale, Hinweis, Quelle. */
    val ERLAUBT = setOf("Text", "Image", "Row", "Column", "List", "Card", "Divider", "Table", "Chart", "Metric", "KeyValue", "Callout", "Source")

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
    data class Karte(val kind: Knoten) : Knoten
    data object Trenner : Knoten
    data class Tabelle(val spalten: List<String>, val zeilen: List<List<String>>) : Knoten
    data class Reihe(val name: String, val werte: List<Double>)
    data class Diagramm(val linie: Boolean, val titel: String, val beschriftungen: List<String>, val reihen: List<Reihe>, val einheit: String) : Knoten
    data class Kennzahl(val wert: String, val bezeichnung: String, val zusatz: String) : Knoten
    data class Merkmale(val eintraege: List<Pair<String, String>>) : Knoten
    enum class Ton { INFO, POSITIV, WARNUNG }
    data class Hinweis(val text: String, val ton: Ton) : Knoten
    data class Quelle(val titel: String, val url: String) : Knoten

    private class Ungueltig(grund: String) : Exception(grund)

    /** Ergebnis von [pruefen]: das Layout oder der Grund, warum es nicht gezeichnet wird. */
    data class Pruefung(val wurzel: Knoten?, val grund: String)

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
            Pruefung(Leser(bausteineAus(roh), adresseErlaubt).wurzel(), "")
        } catch (e: Ungueltig) {
            Pruefung(null, e.message.orEmpty())
        } catch (e: Exception) {
            Pruefung(null, "kein gültiges JSON")
        }
    }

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
    private class Leser(liste: JSONArray, private val adresseErlaubt: ((String) -> Boolean)?) {
        private val nachId = LinkedHashMap<String, JSONObject>()
        private var gebaut = 0
        private var zeichen = 0

        init {
            if (liste.length() > MAX_BAUSTEINE) throw Ungueltig("mehr als $MAX_BAUSTEINE Bausteine")
            for (i in 0 until liste.length()) {
                val b = liste.optJSONObject(i) ?: throw Ungueltig("Baustein $i ist kein Objekt")
                val id = b.optString("id").ifEmpty { throw Ungueltig("Baustein $i ohne id") }
                if (nachId.put(id, b) != null) throw Ungueltig("id $id doppelt")
            }
        }

        fun wurzel(): Knoten {
            val start = if (nachId.containsKey("root")) "root" else nachId.keys.firstOrNull() ?: throw Ungueltig("keine Bausteine")
            return knoten(start, 0, HashSet()) ?: throw Ungueltig("nach dem Aussortieren nicht freigegebener Adressen leer")
        }

        /** null = Baustein fällt heraus (Bild oder Quelle mit nicht freigegebener Adresse, danach leerer Container). */
        private fun knoten(id: String, tiefe: Int, pfad: HashSet<String>): Knoten? {
            if (tiefe > MAX_TIEFE) throw Ungueltig("zu tief verschachtelt")
            if (!pfad.add(id)) throw Ungueltig("Zyklus bei $id")
            if (++gebaut > MAX_BAUSTEINE) throw Ungueltig("zu viele Bausteine")
            val b = nachId[id] ?: throw Ungueltig("Baustein $id fehlt")
            val art = art(b)
            if (art !in ERLAUBT) throw Ungueltig("Baustein $art nicht erlaubt")
            // Keine Aktionen, keine Bindung an Daten oder Funktionen: reine Anzeige.
            if (b.has("action") || b.has("actions") || b.has("onClick") || b.has("checks")) throw Ungueltig("Aktionen nicht erlaubt")
            val k = when (art) {
                "Text" -> Text(text(b, "text", pflicht = true), textArt(b.optString("variant")))
                "Image" -> url(b, "url").takeIf { frei(it) }?.let { Bild(it, text(b, "description").ifEmpty { text(b, "alt") }, bildArt(b.optString("variant"))) }
                "Row" -> kinder(b, tiefe, pfad)?.let { Zeile(it) }
                "Column" -> kinder(b, tiefe, pfad)?.let { Spalte(it) }
                "List" -> kinder(b, tiefe, pfad)?.let { Liste(it, b.optString("direction") == "horizontal") }
                "Card" -> b.optString("child").ifEmpty { throw Ungueltig("Card ohne child") }.let { knoten(it, tiefe + 1, pfad) }?.let { Karte(it) }
                "Divider" -> Trenner
                "Table" -> tabelle(b)
                "Chart" -> diagramm(b)
                "Metric" -> Kennzahl(text(b, "value", pflicht = true), text(b, "label"), text(b, "caption"))
                "KeyValue" -> merkmale(b)
                "Callout" -> Hinweis(text(b, "text", pflicht = true), when (b.optString("tone")) { "positive", "success" -> Ton.POSITIV; "warning", "negative" -> Ton.WARNUNG; else -> Ton.INFO })
                "Source" -> url(b, "url").takeIf { frei(it) }?.let { u -> Quelle(text(b, "title").ifEmpty { u }, u) }
                else -> throw Ungueltig("Baustein $art nicht erlaubt")
            }
            pfad.remove(id)
            return k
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
            if (zeichen > MAX_ZEICHEN_GESAMT) throw Ungueltig("zu viel Text")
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
                if (zeichen > MAX_ZEICHEN_GESAMT) throw Ungueltig("zu viel Text")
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
            val linie = when (b.optString("chartType", "bar")) { "bar", "" -> false; "line" -> true; else -> throw Ungueltig("Diagrammart nicht unterstützt") }
            val beschriftungen = zellen(b.optJSONArray("labels"), MAX_PUNKTE, "labels")
            if (beschriftungen.isEmpty()) throw Ungueltig("Diagramm ohne labels")
            val series = b.optJSONArray("series") ?: throw Ungueltig("Diagramm ohne series")
            if (series.length() == 0 || series.length() > MAX_REIHEN) throw Ungueltig("Diagramm: Reihenzahl")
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
            return Diagramm(linie, text(b, "title"), beschriftungen, reihen, text(b, "unit"))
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
            is Diagramm -> { if (k.titel.isNotEmpty()) aus += k.titel; k.reihen.forEach { r -> aus += (if (r.name.isNotEmpty()) r.name + ": " else "") + k.beschriftungen.zip(r.werte).joinToString(", ") { (l, w) -> "$l ${w.toString().removeSuffix(".0")}${if (k.einheit.isEmpty()) "" else " " + k.einheit}" } } }
            is Kennzahl -> aus += listOf(k.bezeichnung, k.wert).filter { it.isNotEmpty() }.joinToString(": ") + (if (k.zusatz.isNotEmpty()) " (${k.zusatz})" else "")
            is Merkmale -> k.eintraege.forEach { (l, w) -> aus += "- $l: $w" }
            is Hinweis -> aus += k.text
            is Quelle -> aus += "Quelle: ${k.titel}"
            is Bild, Trenner -> {}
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
                is Karte -> o.put("component", "Card").put("child", neu(k.kind))
                Trenner -> o.put("component", "Divider")
                is Tabelle -> o.put("component", "Table").put("columns", JSONArray(k.spalten)).put("rows", JSONArray(k.zeilen.map { JSONArray(it) }))
                is Diagramm -> o.put("component", "Chart").put("chartType", if (k.linie) "line" else "bar").put("title", k.titel).put("labels", JSONArray(k.beschriftungen))
                    .put("series", JSONArray(k.reihen.map { r -> JSONObject().put("name", r.name).put("values", JSONArray(r.werte)) })).put("unit", k.einheit)
                is Kennzahl -> o.put("component", "Metric").put("value", k.wert).put("label", k.bezeichnung).put("caption", k.zusatz)
                is Merkmale -> o.put("component", "KeyValue").put("items", JSONArray(k.eintraege.map { (l, w) -> JSONObject().put("label", l).put("value", w) }))
                is Hinweis -> o.put("component", "Callout").put("text", k.text).put("tone", when (k.ton) { Ton.POSITIV -> "positive"; Ton.WARNUNG -> "warning"; Ton.INFO -> "info" })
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
     * Rettet den Antworttext, wenn das JSON der Modellantwort nicht lesbar ist (etwa ein abgeschnittenes Layout hinter einer
     * vollständigen „antwort“). So landet nie Roh-JSON im Chat oder in der Sprachausgabe. null = keine „antwort“ am Anfang.
     */
    fun antwortRetten(roh: String): String? {
        val m = Regex("""^\s*(?:```(?:json)?\s*)?\{\s*"antwort"\s*:\s*"""").find(roh) ?: return null
        val sb = StringBuilder()
        var i = m.range.last + 1
        while (i < roh.length) {
            val c = roh[i]
            // Nur ein echtes Ende zählt (danach Komma oder Klammer): Ein unmaskiertes " mitten im Text ist sonst der häufigste Fehler.
            if (c == '"') return sb.toString().takeIf { it.isNotBlank() && Regex("""^\s*(,|\})""").containsMatchIn(roh.substring(i + 1)) }
            if (c != '\\') { sb.append(c); i++; continue }
            val art = roh.getOrNull(i + 1) ?: return null
            if (art == 'u') {
                val code = roh.substring(i + 2, minOf(i + 6, roh.length)).takeIf { it.length == 4 }?.toIntOrNull(16) ?: return null
                sb.append(code.toChar()); i += 6; continue
            }
            sb.append(when (art) { 'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; 'b' -> '\b'; 'f' -> '\u000C'; else -> art })
            i += 2
        }
        return null
    }

    /**
     * Nachsichtiger als [antwortRetten], nur für die Darstellung: Steht ein unmaskiertes " im Text, endet die Antwort vor
     * `", "darstellung":`. null = auch so nichts Lesbares.
     */
    fun antwortVorDarstellung(roh: String): String? {
        val anfang = Regex("""^\s*(?:```(?:json)?\s*)?\{\s*"antwort"\s*:\s*"""").find(roh) ?: return null
        val ende = Regex(""""\s*,\s*"darstellung"\s*:""").find(roh, anfang.range.last + 1) ?: return null
        val t = roh.substring(anfang.range.last + 1, ende.range.first)
        return t.replace("\\n", "\n").replace("\\t", "\t").replace("\\\"", "\"").replace("\\\\", "\\").trim().takeIf { it.isNotBlank() }
    }

    /**
     * Ein gespeichertes Layout zum Zeichnen: nur die kanonische Form (createSurface mit dem Jarvis-Katalog), die beim Entstehen
     * gefiltert wurde. Frühere, ungefilterte Rohformen (nur 1.8.1036) zeigen wieder den Text.
     */
    fun lesenGespeichert(roh: String): Knoten? = if (istKanonisch(roh)) lesenGemerkt(roh) else null

    private fun istKanonisch(roh: String): Boolean = roh.trimStart().startsWith("[") && roh.contains("\"createSurface\"") && roh.contains(KATALOG.replace("/", "\\/")) ||
        roh.trimStart().startsWith("[") && roh.contains("\"createSurface\"") && roh.contains(KATALOG)

    /**
     * Die Anleitung ans Modell, nur im getippten Chat mit eingeschaltetem dynamischem Design (nie beim Vorlesen, nie für Agenten).
     * Sie steht im wechselnden Teil der Anweisung, damit der gleichbleibende Anfang für den Zwischenspeicher unverändert bleibt.
     */
    val ANLEITUNG = """
DYNAMISCHES ANTWORTDESIGN (Frank hat es eingeschaltet): Die App kann deine Antwort zusätzlich mit nativen Bausteinen zeigen. Das Feld "antwort" bleibt IMMER die vollständige, eigenständige Textantwort nach den FORMAT-Regeln (sie wird vorgelesen, kopiert und ist der Rückfall). Nur wenn eine Darstellung dem Inhalt wirklich hilft (Vergleich mehrerer Dinge, mehrere gleichartige Einträge, Zahlenreihen, Tabellenwerte, Kennzahlen, Bilder, Quellen), hängst du NACH "antwort" ein zweites Feld an:
{"antwort": "…", "darstellung": {"version": "v0.9", "updateComponents": {"surfaceId": "antwort", "components": [ … ]}}}
Kurze Antworten, Rückfragen, Bestätigungen und Werkzeugaufrufe bekommen KEINE darstellung.
components ist eine flache Liste; jeder Baustein hat "id" und "component", der Baustein mit id "root" ist die Wurzel, Kinder nennst du per id. Erlaubt sind nur:
- Text: "text", "variant" (h2, h3, h4, body, caption)
- Column / Row: "children" [ids] (Row = nebeneinander, auf schmalen Displays wischbar; ideal für Vergleiche mit je einer Card)
- List: "children" [ids], "direction" ("vertical" oder "horizontal")
- Card: "child" (eine id, meist eine Column)
- Divider
- Image: "url" (nur https-Adressen, die wörtlich in einem Werkzeug-Ergebnis standen; nie erfinden), "description", "variant" (smallFeature, mediumFeature, largeFeature)
- Table: "columns" [Texte], "rows" [[Texte]] (höchstens 12 Spalten, 80 Zeilen)
- Chart: "chartType" ("bar" oder "line"), "title", "labels" [Texte], "series" [{"name", "values" [Zahlen, so viele wie labels]}], "unit"
- Metric: "value", "label", "caption" (eine Kennzahl groß)
- KeyValue: "items" [{"label", "value"}] (Merkmale, z. B. Preis, Fläche, Zimmer)
- Callout: "text", "tone" ("info", "positive", "warning")
- Source: "title", "url" (https, nur echte Quellen aus Werkzeug-Ergebnissen)
Keine Knöpfe, keine Aktionen, keine Datenbindung, kein Markdown in den Bausteinen. Höchstens 120 Bausteine. Zahlen und Fakten nur aus deiner Antwort bzw. den Werkzeug-Ergebnissen.
Beispiel Vergleich: root=Row mit drei Card; jede Card → Column mit Image, Text (h3), Metric (Preis), KeyValue (Merkmale), Source.
""".trim()
}
