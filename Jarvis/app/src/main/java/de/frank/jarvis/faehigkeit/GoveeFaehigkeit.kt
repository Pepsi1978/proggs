package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.govee.GoveeAutomatik
import de.frank.jarvis.govee.GoveeLampe
import de.frank.jarvis.govee.GoveeProtokoll
import de.frank.jarvis.licht.LedStreifen
import org.json.JSONObject

/**
 * Franks Govee-Geräte per Sprache, zuerst die Schlafzimmerlampe (Govee H6022), ohne Govee-App: Bluetooth direkt vom Handy, sonst über den Mac.
 * Die Arbeit macht [GoveeLampe], die Automatik (Timer, Wecklicht, Umkreis) [GoveeAutomatik]; ihre Schalter stehen im Einstellungskatalog (Bereich „Schlafzimmerlampe“).
 */
class GoveeFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "govee"
    override val name = "Schlafzimmerlampe"
    override val beschreibung = "Franks Govee-Schlafzimmerlampe (Bluetooth, ohne Govee-App): an, aus, Helligkeit, Farbe, Weißton, Szenen, Musikmodus, Wecklicht und Timer."
    override val hinweise =
        "Sagt Frank „Schlafzimmerlampe an/aus“, „mach die Lampe im Schlafzimmer an“, „Nachttischlampe“ oder „Govee-Lampe“, nimm schlafzimmerlampe (nicht licht: das sind die LED-Streifen). " +
            "„Schlafzimmerlampe rot“ → aktion farbe; „warmweiß“, „kaltweiß“, „3000 Kelvin“ → aktion weiss mit kelvin (2700 bis 6500); „auf 30 Prozent“ → aktion helligkeit; " +
            "„Szene Sonnenaufgang/Kerzenlicht/Sternenhimmel“ → aktion szene mit szene (Name aus dem Govee-Katalog, auch englisch); „Lampe nach Musik“ → aktion musik mit modus; " +
            "„Ist die Schlafzimmerlampe an?“ → aktion zustand. Wecklicht (geht nur mit Weckern nach dem Schlaf aus Genialer Wecker sanft an: Schicht, Sonnenaufgang, Schlafzeitwecker oder Wecker mit lampe; „nach 45 Minuten automatisch aus“ → govee_weck_aus_minuten, „nicht mehr automatisch ausschalten“ → govee_weck_aus_aktiv aus), Timer (täglich an/aus) und „aus, wenn ich weg bin“ " +
            "stellst du über das Werkzeug einstellungen, Bereich Schlafzimmerlampe; aktion zustand nennt den heutigen Stand. Melde danach kurz das Ergebnis; nennt es einen Grund, sag ihn genau so."

    override fun stoerung(): String? = if (!GoveeLampe.erlaubt(context)) "Für die Schlafzimmerlampe fehlt Jarvis am Handy das Recht „Geräte in der Nähe“ (der Mac kann sie trotzdem schalten)." else null

    private val aktionen = listOf("an", "aus", "helligkeit", "farbe", "weiss", "szene", "musik", "zustand", "szenen")

    override val werkzeuge = listOf(
        Werkzeug(
            name = "schlafzimmerlampe",
            titel = "Schlafzimmerlampe",
            beschreibung = "Jarvis: schaltet Franks Govee-Schlafzimmerlampe (H6022) per Bluetooth direkt, ohne Govee-App (Handy, sonst Mac zu Hause). " +
                "Aktionen: an, aus, helligkeit (1 bis 100), farbe, weiss (kelvin 2700 bis 6500), szene (Name aus dem Govee-Katalog), musik (Modus nach Geräusch), " +
                "zustand (lesen, mit Wecklicht und Timer), szenen (Liste der Szenen).",
            schema = schema(
                "aktion" to text(aktionen.joinToString(", ") + ".", aktionen),
                "helligkeit" to text("1 bis 100 Prozent, oder heller/dunkler."),
                "farbe" to text("Nur farbe: " + LedStreifen.FARBEN.keys.joinToString(", ") + " oder #RRGGBB."),
                "kelvin" to text("Nur weiss: 2700 (warm) bis 6500 (kalt), oder warm/neutral/kalt."),
                "szene" to text("Nur szene: Name, z. B. Sonnenaufgang, Sunset, Reading, Candlelight, Starry Sky, Aurora."),
                "modus" to text("Nur musik: " + GoveeProtokoll.MUSIK.joinToString(", ") { it.first } + "."),
                "empfindlichkeit" to text("Nur musik: 0 bis 100."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            taetigkeit = "schaltet die Schlafzimmerlampe",
        ) { a -> ausfuehren(a) },
    )

    private fun zahl(t: String) = Regex("\\d+").find(t)?.value?.toIntOrNull()

    private suspend fun ausfuehren(a: JSONObject): Ergebnis {
        val aktion = a.optString("aktion").trim().lowercase()
        val z = GoveeLampe.gemerkt(context)
        val hText = a.optString("helligkeit").trim().lowercase()
        fun hell(): Int? = when {
            hText.isEmpty() -> null
            "heller" in hText || "mehr" in hText -> z.hell + (zahl(hText) ?: 25)
            "dunkler" in hText || "weniger" in hText -> z.hell - (zahl(hText) ?: 25)
            "max" in hText || "voll" in hText -> 100
            else -> zahl(hText)
        }?.coerceIn(1, 100)
        val b = when (aktion) {
            "an", "ein", "einschalten", "on" -> GoveeLampe.an(context, hell())
            "aus", "ausschalten", "off" -> GoveeLampe.aus(context)
            "helligkeit" -> GoveeLampe.helligkeit(context, hell() ?: return Ergebnis("RÜCKFRAGE: Welche Helligkeit, 1 bis 100 Prozent?", true))
            "farbe" -> {
                val f = a.optString("farbe").trim().lowercase()
                if (f.contains("weiß") || f.contains("weiss")) return ausfuehren(JSONObject(a.toString()).put("aktion", "weiss").put("kelvin", f))
                val rgb = LedStreifen.farbe(f)?.toIntOrNull(16) ?: return Ergebnis("RÜCKFRAGE: Welche Farbe? Möglich: ${LedStreifen.FARBEN.keys.joinToString(", ")} oder #RRGGBB.", true)
                GoveeLampe.farbe(context, rgb, hell())
            }
            "weiss", "weiß" -> {
                val k = a.optString("kelvin").trim().lowercase().let { t ->
                    zahl(t) ?: when { "kalt" in t -> 6500; "neutral" in t || "tages" in t -> 4500; else -> 2700 }
                }
                GoveeLampe.weiss(context, k, hell())
            }
            "szene" -> {
                val s = GoveeProtokoll.szeneSuchen(context, a.optString("szene"))
                    ?: return Ergebnis("RÜCKFRAGE: Welche Szene? Zum Beispiel: ${GoveeProtokoll.szenen(context).take(25).joinToString(", ") { it.name }}.", true)
                GoveeLampe.szene(context, s)
            }
            "musik" -> {
                val m = a.optString("modus").trim().lowercase()
                val modus = GoveeProtokoll.MUSIK.firstOrNull { it.first.lowercase() == m || m.contains(it.first.lowercase()) }?.second ?: z.musik
                GoveeLampe.musik(context, modus, zahl(a.optString("empfindlichkeit"))?.coerceIn(0, 100) ?: z.empfindlichkeit)
            }
            "szenen" -> return Ergebnis(GoveeProtokoll.szenen(context).groupBy { it.kategorie }.entries.joinToString("; ") { (k, l) ->
                "${GoveeProtokoll.KATEGORIEN[k] ?: k}: ${l.joinToString(", ") { it.name }}" }.ifBlank { "Der Szenen-Katalog ist gerade nicht ladbar (Internet?)." })
            "zustand" -> {
                val e = Einstellungen.get(context)
                val gelesen = GoveeLampe.lesen(context)
                val timer = listOfNotNull(e.goveeTimerAn.takeIf { e.goveeTimerAnAktiv }?.let { "an um $it Uhr" }, e.goveeTimerAus.takeIf { e.goveeTimerAusAktiv }?.let { "aus um $it Uhr" })
                return Ergebnis(gelesen.text + " " + GoveeAutomatik.wecklichtText(context) +
                    (if (timer.isEmpty()) " Kein Timer." else " Timer: ${timer.joinToString(", ")}.") +
                    (if (e.goveeNurZuhause) " Beim Verlassen des Hauses geht sie aus." else ""), !gelesen.ok)
            }
            else -> return Ergebnis("RÜCKFRAGE: Schlafzimmerlampe an, aus, Helligkeit, Farbe, Weißton, Szene oder Musikmodus?", true)
        }
        return Ergebnis(b.text, !b.ok)
    }
}
