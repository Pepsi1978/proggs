package de.frank.jarvis.cad

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.zip.CRC32

/**
 * Abgleich des Drucker-Skills mit dem CAD Skill im CLI (reines Kotlin): Der CAD Skill schickt Modell und Maßdefinitionen,
 * beide Seiten tragen Werte ein. Jarvis ist der gemeinsame Speicher; je Buchstabe gewinnt der neuere Zeitstempel.
 * Zeitstempel der Gegenseite gelten höchstens bis zur Uhr des Handys (eine vorgehende Rechneruhr sperrt nie Franks Eingaben).
 */
object DruckerAbgleich {
    private val BUCHSTABE = Regex("[A-Z]{1,2}")

    private fun JSONObject.wahr(name: String): Boolean? = if (has(name) && !isNull(name)) optBoolean(name) else null

    /** Gleiche Bedeutung trotz anderer Schreibweise („Außen-Durchmesser“ = „Außendurchmesser“). */
    private fun bedeutung(name: String) = name.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    /**
     * Neue Maßdefinitionen vom CAD Skill ([liste]) auf den Entwurf [e]: Die Liste ersetzt die bisherige. Franks Werte bleiben,
     * außer die Gegenseite bringt einen neueren Zeitstempel mit; berechnete Maße übernehmen immer den Wert der Gegenseite.
     * Bekommt ein Buchstabe eine andere Bedeutung (anderer Name), gilt das Maß als neu: Der alte Wert geht nicht auf die neue Bedeutung über.
     * Liefert die neuen Maße und die Maßlinien. Wirft [IllegalArgumentException] mit verständlichem Grund.
     */
    fun definitionen(e: Entwurf, liste: JSONArray, jetzt: Long = System.currentTimeMillis()): Pair<List<Mass>, List<ModellLinie>> {
        require(liste.length() > 0) { "masse ist leer: Bitte alle Maße des Teils mitschicken (die Liste ersetzt die bisherige)." }
        val masse = ArrayList<Mass>()
        val linien = ArrayList<ModellLinie>()
        liste.objekte().forEach { o ->
            val b = o.optString("buchstabe").trim().uppercase(Locale.ROOT)
            require(BUCHSTABE.matches(b)) { "Ungültiger Maßbuchstabe „$b“ (erlaubt: A bis Z, danach AA, AB …)." }
            require(masse.none { it.buchstabe == b }) { "Der Buchstabe $b kommt doppelt vor." }
            val name = o.optString("name").trim()
            val alt = e.mass(b)?.takeIf { name.isEmpty() || bedeutung(it.name) == bedeutung(name) }
            val abgeleitet = o.optBoolean("abgeleitet")
            val geloest = o.wahr("geloest") ?: alt?.geloest ?: false
            val wertNeu = o.zahl("wert")?.takeIf { it >= 0 }
            val zeitNeu = o.optLong("zeit").coerceIn(0, jetzt)
            // Berechnet: Wert der Gegenseite. Sonst: neuerer Stand gewinnt; hat Jarvis noch nichts, gilt der mitgeschickte Wert.
            // Derselbe Wert noch einmal (der CAD Skill schickt bei jeder Änderung die ganze Liste) ändert auch den Zeitstempel nicht.
            val eigener = alt != null && !(abgeleitet && !geloest) && ((!(alt.wert == null && alt.zeit == 0L) && zeitNeu <= alt.zeit) || (wertNeu != null && wertNeu == alt.wert))
            masse += Mass(
                buchstabe = b,
                name = name.ifEmpty { alt?.name ?: "Maß $b" },
                messhinweis = o.optString("hinweis").trim().ifEmpty { o.optString("messhinweis").trim() },
                wert = if (eigener) alt!!.wert else wertNeu,
                schaetzung = o.zahl("schaetzung")?.takeIf { it >= 0 },
                schaetzart = Schaetzart.FOTO,
                festgelegt = if (eigener) alt!!.festgelegt else wertNeu != null && o.optBoolean("festgelegt"),
                zeit = when {
                    eigener -> alt!!.zeit
                    abgeleitet && !geloest -> maxOf(zeitNeu, alt?.zeit ?: 0)
                    else -> zeitNeu
                },
                einheit = o.optString("einheit").trim().ifEmpty { "mm" },
                min = o.zahl("min"), max = o.zahl("max"),
                abgeleitet = abgeleitet, grund = o.optString("grund").trim(), geloest = geloest,
                gruppe = o.optString("gruppe").trim().take(60),
            )
            ModellLinie.aus(JSONObject().put("buchstabe", b).put("von", o.optJSONArray("von")).put("bis", o.optJSONArray("bis"))
                .put("versatz", o.optJSONArray("versatz")).put("durchmesser", o.optBoolean("durchmesser")))?.let { linien += it }
        }
        return masse to linien
    }

    /** Gemessene Werte von [alt], die es in [neu] nicht mehr gibt (Buchstabe fehlt oder hat keinen Wert mehr): Grund, vorher eine Version zu sichern. */
    fun verliertWerte(alt: List<Mass>, neu: List<Mass>): Boolean =
        alt.any { a -> a.wert != null && !a.berechnet && neu.firstOrNull { it.buchstabe == a.buchstabe }?.wert == null }

    /**
     * Werte setzen ([liste] aus buchstabe, wert, optional zeit und geloest): je Buchstabe gewinnt der neuere Zeitstempel, bei
     * Gleichstand der ankommende. Ohne „wert“ bleibt der Wert, wie er ist (nur ausdrückliches null löscht); ohne „zeit“ überschreibt
     * ein Wert keinen Stand, den Frank mit Zeitstempel eingetragen hat. Ein gleicher Wert ändert nichts.
     * Liefert den neuen Entwurf und die Buchstaben, deren Stand sich geändert hat.
     */
    fun setzen(e: Entwurf, liste: JSONArray, jetzt: Long = System.currentTimeMillis()): Pair<Entwurf, List<String>> {
        val geaendert = ArrayList<String>()
        var masse = e.masse
        liste.objekte().forEach { o ->
            val b = o.optString("buchstabe").trim().uppercase(Locale.ROOT)
            val alt = masse.firstOrNull { it.buchstabe == b } ?: throw IllegalArgumentException("Ein Maß $b gibt es bei „${e.name}“ nicht. Vorhanden: " + masse.joinToString(", ") { it.buchstabe }.ifEmpty { "keins" })
            val zeit = o.optLong("zeit").takeIf { it > 0 }?.coerceAtMost(jetzt)
            val geloest = o.wahr("geloest") ?: alt.geloest
            val hatWert = o.has("wert")
            val wert = if (hatWert && !o.isNull("wert")) (o.zahl("wert")?.takeIf { it >= 0 } ?: throw IllegalArgumentException("Der Wert für $b ist keine gültige Zahl.")) else null
            val neu = when {
                // Nur lösen oder wieder berechnen lassen: Der Wert bleibt.
                !hatWert -> alt.copy(geloest = geloest)
                // Berechnete Maße kommen immer von der Gegenseite.
                alt.abgeleitet && !geloest -> alt.copy(wert = wert, zeit = maxOf(alt.zeit, zeit ?: 0), geloest = geloest)
                // Gleicher Wert: Der Zeitstempel bleibt, nur „gemessen“ oder „festgelegt“ zieht nach, wenn die Gegenseite es neuer weiß.
                wert == alt.wert -> alt.copy(geloest = geloest, festgelegt = o.wahr("festgelegt")?.takeIf { wert != null && zeit != null && zeit >= alt.zeit } ?: alt.festgelegt)
                zeit == null -> if (alt.zeit == 0L) alt.copy(wert = wert, zeit = jetzt, festgelegt = false, geloest = geloest) else alt.copy(geloest = geloest)
                // „passt“ auf der Seite: übernommen, nicht gemessen.
                zeit >= alt.zeit -> alt.copy(wert = wert, zeit = zeit, festgelegt = wert != null && o.wahr("festgelegt") == true, geloest = geloest)
                else -> alt.copy(geloest = geloest)
            }
            if (neu != alt) { geaendert += b; masse = masse.map { if (it.buchstabe == b) neu else it } }
        }
        return (if (geaendert.isEmpty()) e else e.copy(masse = masse, geaendert = jetzt)) to geaendert
    }

    /**
     * Prüfwert über alle Maße: Er ändert sich mit jeder Änderung (auch wenn ein älterer Zeitstempel dazukommt) und wird nur auf
     * Gleichheit verglichen (drucker_masse_lesen mit „seit“).
     */
    fun stand(e: Entwurf): Long = CRC32().apply {
        update(e.masse.joinToString("|") { m -> listOf(m.buchstabe, m.name, m.messhinweis, m.einheit, m.wert, m.schaetzung, m.zeit, m.abgeleitet, m.geloest, m.festgelegt, m.grund, m.min, m.max, m.gruppe).joinToString(";") }.toByteArray())
        update("|${e.oeffnen?.gewuenscht ?: 0}".toByteArray())
    }.value

    /** Der Stand eines Teils in einem Satz, gleich in der Übersicht am Handy und am Rechner. */
    fun standText(e: Entwurf, pr: Pruefung = pruefen(e)): String {
        val offen = e.masse.filter { it.wert == null && !it.berechnet }.map { it.buchstabe }
        return when {
            e.bauplan != null && pr.widersprueche.isNotEmpty() -> "Widerspruch in den Maßen"
            e.bauplan != null && pr.exportbereit -> "Alle Maße gemessen · ${e.versionen.size} Version(en)"
            e.bauplan != null -> "Noch zu messen: " + pr.ungemessen.joinToString(", ")
            e.modell != null && offen.isEmpty() -> "3D-Modell da · alle Maße eingetragen"
            e.modell != null -> "3D-Modell da · noch zu messen: " + offen.joinToString(", ")
            e.sendungen.isNotEmpty() -> "Abgeschickt · wartet auf das Modell vom CAD Skill"
            else -> "${e.fotos.size} Foto(s), noch nicht abgeschickt"
        }
    }

    /** Die ganze Maßliste mit Stand, wie sie beide Seiten lesen. */
    fun masseJson(e: Entwurf): JSONObject = JSONObject()
        .put("drucker_id", e.id).put("name", e.name).put("stand", stand(e))
        // Offener Wunsch „In PrusaSlicer öffnen“ (Zeitstempel); 0 = keiner.
        .put("oeffnen", e.oeffnen?.takeIf { it.offen }?.gewuenscht ?: 0L)
        .put("masse", JSONArray(e.masse.map { m ->
            JSONObject().put("buchstabe", m.buchstabe).put("name", m.name).put("hinweis", m.messhinweis).put("einheit", m.einheit)
                .put("wert", m.wert ?: JSONObject.NULL).put("schaetzung", m.schaetzung ?: JSONObject.NULL).put("zeit", m.zeit)
                .put("abgeleitet", m.abgeleitet).put("geloest", m.geloest)
                // true = von Frank nur festgelegt (übernommene Schätzung), nicht nachgemessen.
                .put("festgelegt", m.festgelegt)
        }))
}
