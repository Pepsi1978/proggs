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
            "Lies die Sätze nie selbst vor und ändere dafür keine Einstellungen; Pause, Sleep-Timer und Lautstärke gelten wie gespeichert. " +
            "Nennt Frank dabei eine Lautstärke („Stell sie auf 30 Prozent und lies meine mentalen Sätze vor“), gib sie als lautstaerke mit; sie wird gespeichert und gilt schon für den ersten Satz. " +
            "Nur die Lautstärke ändern („Stell die Vorleselautstärke in Mentalität auf 25 Prozent“, „Ändere sie auf 70 Prozent“) → einstellungen, kennung mentalitaet_lautstaerke. " +
            "Will Frank hören, wie ein Wert klingt („Wie klingen 40 Prozent in Mentalität?“, „Teste die Lautstärke“), rufe mentalitaet_hoerprobe auf; eine Hörprobe speichert nichts. " +
            "Bestätige danach nur kurz in einem Satz."

    override fun stoerung(): String? = null

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "mentalitaet_vorlesen",
            titel = "Mentalität vorlesen",
            beschreibung = "Jarvis: startet unter Tools → Mentalität das Vorlesen der gespeicherten mentalen Sätze, wie ein Tipp auf den Lautsprecher " +
                "(Endlosschleife mit der eingestellten Pause; ist der Sleep-Timer an, endet sie nach der eingestellten Dauer still). " +
                "Die Wiedergabe beginnt, sobald deine Antwort zu Ende gesprochen ist; die Sprachsession endet dafür. Ändert keine Einstellungen.",
            schema = schema(
                "lautstaerke" to zahl("Nur wenn Frank ausdrücklich eine Lautstärke nennt: 0 bis 100 Prozent. Wird gespeichert und gilt ab dem ersten Satz. Sonst weglassen."),
            ),
            // Ändert höchstens die Lautstärke-Einstellung: kein Eintrag im Live-Gedächtnis, keine „Erledigt“-Notiz.
            nurLesen = true,
            taetigkeit = "startet das Vorlesen deiner mentalen Sätze",
        ) { a ->
            val lautstaerke = if (a.has("lautstaerke") && !a.isNull("lautstaerke")) a.optInt("lautstaerke", -1) else null
            if (lautstaerke != null && lautstaerke !in 0..100) return@Werkzeug Ergebnis("Die Lautstärke muss zwischen 0 und 100 Prozent liegen.", fehler = true)
            MentalitaetSpeicher.sicher(context)
            val anzahl = MentalitaetSpeicher.stand.value.size
            when {
                anzahl == 0 -> Ergebnis("Unter Tools → Mentalität sind noch keine Sätze gespeichert, es gibt nichts vorzulesen. Sag Frank das kurz.", fehler = true)
                MentalitaetSpieler.aktiv -> {
                    if (lautstaerke != null) {
                        Einstellungen.get(context).mentalitaetLautstaerke = lautstaerke
                        withContext(Dispatchers.Main) { MentalitaetSpieler.lautstaerkeAnwenden(lautstaerke) }
                    }
                    Ergebnis("Das Vorlesen der mentalen Sätze läuft bereits" + (lautstaerke?.let { ", Lautstärke jetzt $it Prozent" } ?: "") + ". Sag Frank das kurz.")
                }
                else -> {
                    // Vor dem Start speichern: Die Schleife liest die Lautstärke für jeden Satz, also auch den ersten.
                    if (lautstaerke != null) Einstellungen.get(context).mentalitaetLautstaerke = lautstaerke
                    // Sonst öffnet die Sprachschleife nach der Antwort wieder das Mikrofon und hält das Vorlesen an.
                    runCatching { Sprachsession.beenden?.invoke() }
                    withContext(Dispatchers.Main) { MentalitaetSpieler.startenNachAntwort(context) }
                    val e = Einstellungen.get(context)
                    val ende = if (e.mentalitaetSleepTimer) "endet nach ${e.mentalitaetSleepMinuten} Minuten still (Sleep-Timer)" else "läuft als Endlosschleife (Sleep-Timer aus)"
                    Ergebnis(
                        "Vorlesen von $anzahl mentalen Sätzen startet direkt nach deiner Antwort mit ${e.mentalitaetLautstaerke} Prozent Lautstärke, ${e.mentalitaetPauseSekunden} s Pause und $ende. " +
                            "Bestätige nur kurz in einem Satz, etwa „Ich lese dir jetzt deine mentalen Sätze vor.“",
                    )
                }
            }
        },
        Werkzeug(
            name = "mentalitaet_hoerprobe",
            titel = "Mentalität: Hörprobe der Lautstärke",
            beschreibung = "Jarvis: liest einmal kurz einen Standardsatz mit der Vorleselautstärke von Mentalität vor, nach deiner Antwort. " +
                "„Wie klingen 40 Prozent in Mentalität?“ → lautstaerke 40; „Teste die Lautstärke in Mentalität“ → ohne lautstaerke (gespeicherter Wert). Speichert nichts.",
            schema = schema(
                "lautstaerke" to zahl("Zu probierende Lautstärke 0 bis 100 Prozent; weglassen = gespeicherter Wert."),
            ),
            nurLesen = true,
            taetigkeit = "spielt eine Hörprobe der Mentalität-Lautstärke",
        ) { a ->
            val gespeichert = Einstellungen.get(context).mentalitaetLautstaerke
            val prozent = if (a.has("lautstaerke") && !a.isNull("lautstaerke")) a.optInt("lautstaerke", -1) else gespeichert
            when {
                prozent !in 0..100 -> Ergebnis("Die Lautstärke muss zwischen 0 und 100 Prozent liegen.", fehler = true)
                MentalitaetSpieler.aktiv -> Ergebnis("Gerade läuft das Vorlesen der mentalen Sätze; die Hörprobe geht erst, wenn es gestoppt ist. Sag Frank das kurz.")
                else -> {
                    runCatching { Sprachsession.beenden?.invoke() }
                    withContext(Dispatchers.Main) { MentalitaetSpieler.hoerprobe(context, prozent, nachAntwort = true) }
                    Ergebnis(
                        "Hörprobe mit $prozent Prozent folgt direkt nach deiner Antwort (gespeichert bleiben $gespeichert Prozent). " +
                            "Kündige sie nur in einem kurzen Satz an, etwa „Hör mal, so klingen $prozent Prozent.“",
                    )
                }
            }
        },
    )
}
