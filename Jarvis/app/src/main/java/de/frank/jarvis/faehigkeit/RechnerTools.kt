package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.atem.AtemProfile
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.mentalitaet.MentalitaetSpeicher
import de.frank.jarvis.mentalitaet.effektiverReiter
import org.json.JSONArray
import org.json.JSONObject

/**
 * Was Jarvis am Mac und unter Windows für seinen Bereich „Tools“ braucht und das Plugin sonst nicht zeigt: Diese Werkzeuge stehen in keiner
 * Liste, der MCP-Server nimmt sie aber an ([fuer]). Vorlesen und Steuern der Wiedergabe gehören nicht dazu, das macht jeder Rechner mit seiner
 * eigenen Stimme; ändern lassen sich Sätze und Reiter über dieselben Werkzeuge wie im Gespräch am Handy, samt Löschschutz.
 */
object RechnerTools {
    private val AUS_MENTALITAET = setOf("mentalitaet_satz", "mentalitaet_reiter")

    fun fuer(context: Context): List<Werkzeug> = listOf(daten(context.applicationContext)) + MentalitaetFaehigkeit(context).werkzeuge.filter { it.name in AUS_MENTALITAET }

    private fun daten(app: Context) = Werkzeug(
        name = "rechner_tools",
        titel = "Daten der Tools für den Rechner",
        beschreibung = "Nur für Jarvis am Mac und unter Windows: Atemprofile und mentale Sätze vollständig als JSON.",
        schema = schema(),
        nurLesen = true,
    ) { _ ->
        MentalitaetSpeicher.sicher(app)
        AtemProfile.sicher(app)
        val e = Einstellungen.get(app)
        val reiter = MentalitaetSpeicher.reiter.value
        val daten = JSONObject()
            .put("atem", JSONArray(AtemProfile.stand.value.map { it.json() }))
            .put("mentalitaet", JSONObject()
                .put("reiter", JSONArray(reiter.map { it.json() }))
                .put("saetze", JSONArray(MentalitaetSpeicher.stand.value.map { s -> JSONObject().put("id", s.id).put("text", s.text).put("wiederholungen", s.wiederholungen).put("reiter", effektiverReiter(s, reiter)) }))
                .put("pause_sekunden", e.mentalitaetPauseSekunden).put("lautstaerke", e.mentalitaetLautstaerke)
                .put("sleep_timer", e.mentalitaetSleepTimer).put("sleep_minuten", e.mentalitaetSleepMinuten))
        Ergebnis(daten.toString(), struktur = daten)
    }
}
