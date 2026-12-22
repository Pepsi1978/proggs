package de.frank.stacklabor.werftstudio.bruecke

import de.frank.stacklabor.werftstudio.data.tageslog.LogEintrag
import de.frank.stacklabor.werftstudio.data.tageslog.TagesProtokoll
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Macht aus dem Einnahme-Protokoll die Texte und Daten für Jarvis. */
internal object ProtokollText {
    private val TAG = DateTimeFormatter.ofPattern("EEEE", Locale.GERMAN)
    private val UHR = DateTimeFormatter.ofPattern("HH:mm")

    const val ERKLAERUNG =
        "SELBST ERFASST = Frank hat an dem Tag selbst angehakt: Genau das Genannte hat er genommen, alles andere nicht. " +
            "STANDARD = er hat nichts angehakt: Sein Plan dieses Tages gilt als genommen (Annahme, nicht einzeln bestätigt)."

    fun datum(text: String, heute: LocalDate): LocalDate? = when (val t = text.trim().lowercase(Locale.GERMAN)) {
        "heute" -> heute
        "gestern" -> heute.minusDays(1)
        "vorgestern" -> heute.minusDays(2)
        else -> runCatching { LocalDate.parse(t) }.getOrNull()
            ?: runCatching { LocalDate.parse(t, DateTimeFormatter.ofPattern("d.M.yyyy")) }.getOrNull()
    }

    private fun kopf(p: TagesProtokoll, heute: LocalDate) = "${p.datum} (${p.datum.format(TAG)}${if (p.datum == heute) ", heute" else ""})"

    /** Mehrere Tage, neuester zuerst. Gleiche Standard-Tage stehen nur einmal ausführlich. */
    fun tage(tage: List<TagesProtokoll>, heute: LocalDate, kurz: Boolean): String = buildString {
        var standard: TagesProtokoll? = null
        tage.sortedByDescending { it.datum }.forEach { p ->
            // Kurzform fürs Live-Gedächtnis mit „•“: Zeilen mit „- “ gälten dort bei jedem Haken als neuer Eintrag.
            append(if (kurz) "• " else "- ").append(kopf(p, heute)).append(": ")
            val vorher = standard
            when {
                p.selbst && p.genommen.isEmpty() -> append("SELBST ERFASST, nichts genommen")
                p.selbst -> {
                    append("SELBST ERFASST, ").append(p.genommen.size).append(" genommen")
                    if (p.datum == heute) append(" (bisher, der Tag läuft noch)")
                    append(": ").append(jeStack(p.genommen, kurz))
                    if (p.ausgelassen.isNotEmpty()) {
                        append(if (p.datum == heute) "; im Plan, bisher nicht angehakt (" else "; im Plan, aber NICHT genommen (").append(p.ausgelassen.size).append(")")
                        if (!kurz) append(": ").append(jeStack(p.ausgelassen.map { LogEintrag(it) }, kurz = true))
                    }
                }
                kurz -> append(if (p.datum == heute) "noch nichts angehakt (bleibt es dabei, gilt der Standard)" else "STANDARD")
                vorher != null && vorher.genommen == p.genommen && vorher.nachBedarf == p.nachBedarf -> append("STANDARD, dieselben Mittel wie am ").append(vorher.datum)
                else -> {
                    if (p.datum == heute) append("noch nichts angehakt; bleibt es dabei, gilt der ")
                    append("STANDARD, ").append(p.genommen.size).append(" Mittel: ").append(jeStack(p.genommen, kurz = false))
                    if (p.nachBedarf.isNotEmpty()) append("; nur nach Bedarf, Einnahme unbekannt: ").append(p.nachBedarf.joinToString(", ") { it.mittel })
                    standard = p
                }
            }
            append('\n')
        }
    }.trim()

    private fun jeStack(eintraege: List<LogEintrag>, kurz: Boolean): String = eintraege.groupBy { it.zeile.stackId }.values.joinToString(" | ") { gruppe ->
        gruppe.first().zeile.stack + ": " + gruppe.joinToString(", ") { e ->
            if (kurz) e.zeile.mittel
            else e.zeile.mittel + " (" + listOfNotNull(
                e.zeile.dosisText(e.variante).ifBlank { null },
                e.zeile.intervall.ifBlank { null },
                e.angehaktUm?.let { "angehakt " + Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(UHR) },
            ).joinToString("; ") + ")"
        }
    }

    /** Ein Mittel über einen Zeitraum: an welchen Tagen genommen, an welchen nicht, wo es offen ist. Die Tageslisten stehen auch als Daten da. */
    fun mittel(id: String, name: String, tage: List<TagesProtokoll>, heute: LocalDate): JSONObject {
        val selbst = mutableListOf<String>(); val standard = mutableListOf<String>(); val nicht = mutableListOf<String>(); val offen = mutableListOf<String>()
        val dosen = linkedMapOf<String, MutableList<String>>()
        var heuteText = ""
        tage.forEach { p ->
            val treffer = p.genommen.filter { it.zeile.mittelId == id }
            val tag = p.datum.toString()
            if (p.datum == heute) {
                heuteText = when {
                    p.selbst && treffer.isNotEmpty() -> "heute schon angehakt"
                    p.selbst -> "heute bisher nicht angehakt"
                    treffer.isNotEmpty() -> "heute noch nichts angehakt, steht aber im Standard"
                    else -> "heute nicht angehakt"
                }
                return@forEach
            }
            when {
                treffer.isEmpty() && p.nachBedarf.any { it.mittelId == id } -> offen += tag
                treffer.isEmpty() -> nicht += tag
                !p.selbst && treffer.all { it.zeile.nichtTaeglich } -> offen += tag
                p.selbst -> selbst += tag
                else -> standard += tag
            }
            treffer.forEach { dosen.getOrPut(it.zeile.stack + ": " + it.zeile.dosisText(it.variante)) { mutableListOf() } += tag }
        }
        val text = buildString {
            append(name).append(" im Einnahme-Protokoll, ").append(tage.first().datum).append(" bis ").append(tage.last().datum).append(". ").append(ERKLAERUNG).append('\n')
            fun liste(titel: String, l: List<String>) { append("- ").append(titel).append(": ").append(l.size).append(if (l.size == 1) " Tag" else " Tage"); if (l.isNotEmpty()) append(" (").append(bereiche(l)).append(")"); append('\n') }
            liste("Genommen, selbst erfasst", selbst)
            liste("Genommen laut Standard", standard)
            liste("Nicht genommen", nicht)
            if (offen.isNotEmpty()) liste("Offen (nach Bedarf oder nicht täglich, an diesen Tagen nicht selbst erfasst)", offen)
            if (dosen.isNotEmpty()) append("- Dosis: ").append(dosen.entries.joinToString("; ") { (d, t) -> d + if (dosen.size > 1) " [" + bereiche(t.distinct()) + "]" else "" }).append('\n')
            if (heuteText.isNotEmpty()) append("- ").append(heuteText.replaceFirstChar(Char::uppercase)).append('\n')
        }.trim()
        return JSONObject().put("text", text).put("name", name)
            .put("genommen_selbst", JSONArray(selbst)).put("genommen_standard", JSONArray(standard)).put("nicht_genommen", JSONArray(nicht)).put("offen", JSONArray(offen))
    }

    /** „2026-12-01 bis 2026-12-05, 2026-12-09“ statt jedes Datum einzeln. */
    private fun bereiche(tage: List<String>): String {
        val teile = mutableListOf<Pair<LocalDate, LocalDate>>()
        tage.map(LocalDate::parse).sorted().forEach { t ->
            val l = teile.lastOrNull()
            if (l != null && l.second.plusDays(1) == t) teile[teile.lastIndex] = l.first to t else teile += t to t
        }
        return teile.joinToString(", ") { (a, b) -> if (a == b) "$a" else "$a bis $b" }
    }
}
