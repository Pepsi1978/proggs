package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.mentalitaet.MentalitaetSpeicher
import de.frank.jarvis.mentalitaet.MentalitaetSpieler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tools → Mentalität per Sprache: „Lies mir meine mentalen Sätze vor“ startet dieselbe Vorleseschleife wie der Lautsprecher-Knopf,
 * mit den gespeicherten Einstellungen (Pause, Sleep-Timer), erst nachdem Jarvis' Antwort zu Ende gesprochen ist.
 */
class MentalitaetFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "mentalitaet"
    override val name = "Mentalität"
    override val beschreibung = "Startet das Vorlesen von Franks gespeicherten mentalen Sätzen (Tools → Mentalität)."
    override val hinweise =
        "Will Frank seine mentalen Sätze hören oder die Vorlesung/Wiedergabe in Mentalität starten, auch frei formuliert " +
            "(„Starte die Vorlesung in Mentalität“, „Lies mir meine mentalen Sätze vor“, „Spiel meine Mentalität ab“), rufe mentalitaet_vorlesen auf. " +
            "Lies die Sätze nie selbst vor und ändere dafür keine Einstellungen; Pause und Sleep-Timer gelten wie gespeichert. " +
            "Bestätige danach nur kurz in einem Satz."

    override fun stoerung(): String? = null

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "mentalitaet_vorlesen",
            titel = "Mentalität vorlesen",
            beschreibung = "Jarvis: startet unter Tools → Mentalität das Vorlesen der gespeicherten mentalen Sätze, wie ein Tipp auf den Lautsprecher " +
                "(Endlosschleife mit der eingestellten Pause; ist der Sleep-Timer an, endet sie nach der eingestellten Dauer still). " +
                "Die Wiedergabe beginnt, sobald deine Antwort zu Ende gesprochen ist; die Sprachsession endet dafür. Ändert keine Einstellungen.",
            schema = schema(),
            // Ändert keine Daten: kein Eintrag im Live-Gedächtnis, keine „Erledigt“-Notiz.
            nurLesen = true,
            taetigkeit = "startet das Vorlesen deiner mentalen Sätze",
        ) {
            MentalitaetSpeicher.sicher(context)
            val anzahl = MentalitaetSpeicher.stand.value.size
            when {
                anzahl == 0 -> Ergebnis("Unter Tools → Mentalität sind noch keine Sätze gespeichert, es gibt nichts vorzulesen. Sag Frank das kurz.", fehler = true)
                MentalitaetSpieler.aktiv -> Ergebnis("Das Vorlesen der mentalen Sätze läuft bereits (Stopp über den Lautsprecher-Knopf in Mentalität). Sag Frank das kurz.")
                else -> {
                    // Sonst öffnet die Sprachschleife nach der Antwort wieder das Mikrofon und hält das Vorlesen an.
                    runCatching { Sprachsession.beenden?.invoke() }
                    withContext(Dispatchers.Main) { MentalitaetSpieler.startenNachAntwort(context) }
                    val e = Einstellungen.get(context)
                    val ende = if (e.mentalitaetSleepTimer) "endet nach ${e.mentalitaetSleepMinuten} Minuten still (Sleep-Timer)" else "läuft als Endlosschleife (Sleep-Timer aus)"
                    Ergebnis(
                        "Vorlesen von $anzahl mentalen Sätzen startet direkt nach deiner Antwort mit ${e.mentalitaetPauseSekunden} s Pause und $ende. " +
                            "Bestätige nur kurz in einem Satz, etwa „Ich lese dir jetzt deine mentalen Sätze vor.“",
                    )
                }
            }
        },
    )
}
