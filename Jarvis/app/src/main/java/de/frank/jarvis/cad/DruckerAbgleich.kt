package de.frank.jarvis.cad

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Abgleich des Drucker-Skills mit dem CAD Skill im CLI (reines Kotlin): Der CAD Skill schickt Modell und Maßdefinitionen,
 * beide Seiten tragen Werte ein. Jarvis ist der gemeinsame Speicher; je Buchstabe gewinnt der neuere Zeitstempel.
 */
object DruckerAbgleich {
    private val BUCHSTABE = Regex("[A-Z]{1,2}")

    private fun JSONObject.wahr(name: String): Boolean? = if (has(name) && !isNull(name)) optBoolean(name) else null

    /**
     * Neue Maßdefinitionen vom CAD Skill ([liste]) auf den Entwurf [e]: Die Liste ersetzt die bisherige. Franks Werte bleiben,
     * außer die Gegenseite bringt einen neueren Zeitstempel mit; berechnete Maße übernehmen immer den Wert der Gegenseite.
     * Liefert die neuen Maße und die Maßlinien. Wirft [IllegalArgumentException] mit verständlichem Grund.
     */
    fun definitionen(e: Entwurf, liste: JSONArray): Pair<List<Mass>, List<ModellLinie>> {
        val masse = ArrayList<Mass>()
        val linien = ArrayList<ModellLinie>()
        liste.objekte().forEach { o ->
            val b = o.optString("buchstabe").trim().uppercase(Locale.ROOT)
            require(BUCHSTABE.matches(b)) { "Ungültiger Maßbuchstabe „$b“ (erlaubt: A bis Z, danach AA, AB …)." }
            require(masse.none { it.buchstabe == b }) { "Der Buchstabe $b kommt doppelt vor." }
            val alt = e.mass(b)
            val abgeleitet = o.optBoolean("abgeleitet")
            val geloest = o.optBoolean("geloest")
            val wertNeu = o.zahl("wert")?.takeIf { it >= 0 }
            val zeitNeu = o.optLong("zeit")
            // Berechnet: Wert der Gegenseite. Sonst: neuerer Stand gewinnt; hat Jarvis noch nichts, gilt der mitgeschickte Wert.
            val (wert, zeit) = when {
                abgeleitet && !geloest -> wertNeu to maxOf(zeitNeu, alt?.zeit ?: 0)
                alt == null || (alt.wert == null && alt.zeit == 0L) -> wertNeu to zeitNeu
                zeitNeu > alt.zeit -> wertNeu to zeitNeu
                else -> alt.wert to alt.zeit
            }
            masse += Mass(
                buchstabe = b,
                name = o.optString("name").trim().ifEmpty { alt?.name ?: "Maß $b" },
                messhinweis = o.optString("hinweis").trim().ifEmpty { o.optString("messhinweis").trim() },
                wert = wert,
                schaetzung = o.zahl("schaetzung")?.takeIf { it >= 0 },
                schaetzart = Schaetzart.FOTO,
                festgelegt = alt?.festgelegt ?: false,
                zeit = zeit,
                einheit = o.optString("einheit").trim().ifEmpty { "mm" },
                min = o.zahl("min"), max = o.zahl("max"),
                abgeleitet = abgeleitet, grund = o.optString("grund").trim(), geloest = geloest,
            )
            ModellLinie.aus(JSONObject().put("buchstabe", b).put("von", o.optJSONArray("von")).put("bis", o.optJSONArray("bis"))
                .put("versatz", o.optJSONArray("versatz")).put("durchmesser", o.optBoolean("durchmesser")))?.let { linien += it }
        }
        return masse to linien
    }

    /**
     * Werte setzen ([liste] aus buchstabe, wert, optional zeit und geloest): je Buchstabe gewinnt der neuere Zeitstempel,
     * bei Gleichstand der ankommende. Liefert den neuen Entwurf und die Buchstaben, deren Stand sich geändert hat.
     */
    fun setzen(e: Entwurf, liste: JSONArray, jetzt: Long = System.currentTimeMillis()): Pair<Entwurf, List<String>> {
        val geaendert = ArrayList<String>()
        var masse = e.masse
        liste.objekte().forEach { o ->
            val b = o.optString("buchstabe").trim().uppercase(Locale.ROOT)
            val alt = masse.firstOrNull { it.buchstabe == b } ?: throw IllegalArgumentException("Ein Maß $b gibt es bei „${e.name}“ nicht. Vorhanden: " + masse.joinToString(", ") { it.buchstabe }.ifEmpty { "keins" })
            val zeit = o.optLong("zeit").takeIf { it > 0 }?.coerceAtMost(jetzt + 60_000) ?: jetzt
            val geloest = o.wahr("geloest") ?: alt.geloest
            val wert = if (o.has("wert") && !o.isNull("wert")) (o.zahl("wert")?.takeIf { it >= 0 } ?: throw IllegalArgumentException("Der Wert für $b ist keine gültige Zahl.")) else null
            val neu = when {
                // Berechnete Maße kommen immer von der Gegenseite.
                alt.abgeleitet && !geloest -> alt.copy(wert = wert ?: alt.wert, zeit = maxOf(alt.zeit, zeit), geloest = geloest)
                zeit >= alt.zeit -> alt.copy(wert = wert, zeit = zeit, geloest = geloest)
                else -> alt
            }
            if (neu != alt) { geaendert += b; masse = masse.map { if (it.buchstabe == b) neu else it } }
        }
        return (if (geaendert.isEmpty()) e else e.copy(masse = masse, geaendert = jetzt)) to geaendert
    }

    /** Die ganze Maßliste mit Stand, wie sie beide Seiten lesen. */
    fun masseJson(e: Entwurf): JSONObject = JSONObject()
        .put("drucker_id", e.id).put("name", e.name).put("stand", e.massStand)
        .put("masse", JSONArray(e.masse.map { m ->
            JSONObject().put("buchstabe", m.buchstabe).put("name", m.name).put("hinweis", m.messhinweis).put("einheit", m.einheit)
                .put("wert", m.wert ?: JSONObject.NULL).put("schaetzung", m.schaetzung ?: JSONObject.NULL).put("zeit", m.zeit)
                .put("abgeleitet", m.abgeleitet).put("geloest", m.geloest)
        }))
}
