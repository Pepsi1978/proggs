package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.mentalitaet.MentalitaetSpeicher
import de.frank.jarvis.mentalitaet.MentalitaetSpieler
import de.frank.jarvis.mentalitaet.mentalitaetPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tools → Mentalität per Sprache: „Lies mir meine mentalen Sätze vor“ startet dieselbe Vorleseschleife wie der Lautsprecher-Knopf,
 * mit den gespeicherten Einstellungen (Pause, Sleep-Timer, Lautstärke), erst nachdem Jarvis' Antwort zu Ende gesprochen ist.
 * Nur für Jarvis' eigenes Gespräch: Aus ChatGPT oder einem Hintergrund-Agenten wüsste die App nicht, wann die Antwort endet.
 */
class MentalitaetFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "mentalitaet"
    override val name = "Mentalität"
    override val beschreibung = "Startet das Vorlesen von Franks gespeicherten mentalen Sätzen (Tools → Mentalität) und spielt Hörproben der Vorleselautstärke."
    override val hinweise =
        "Will Frank seine mentalen Sätze hören oder die Vorlesung/Wiedergabe in Mentalität starten, auch frei formuliert " +
            "(„Starte die Vorlesung in Mentalität“, „Lies mir meine mentalen Sätze vor“, „Spiel meine Mentalität ab“), rufe mentalitaet_vorlesen auf. " +
            "Lies die Sätze nie selbst vor; Pause, Sleep-Timer und Lautstärke gelten wie gespeichert. " +
            "Nennt Frank dabei eine Lautstärke („Stell sie auf 30 Prozent und lies meine mentalen Sätze vor“), gib sie als lautstaerke mit (nur dann wird sie gespeichert, schon vor dem ersten Satz). " +
            "Nur die Lautstärke ändern („Stell die Vorleselautstärke in Mentalität auf 25 Prozent“, „Ändere sie auf 70 Prozent“) → einstellungen, kennung mentalitaet_lautstaerke. " +
            "Will Frank hören, wie ein Wert klingt („Wie klingen 40 Prozent in Mentalität?“, „Teste die Lautstärke“), rufe mentalitaet_hoerprobe auf; eine Hörprobe speichert nichts. " +
            "Bestätige danach nur kurz in einem Satz."

    override fun stoerung(): String? = null
    override val imPlugin: Boolean get() = false
    override val nurImGespraech: Boolean get() = true

    /** Nach der Antwort das Mikrofon zu lassen (sonst nähme es das Vorlesen auf), ohne das Gespräch als bewusst beendet zu werten. */
    private fun mikrofonZuLassen() {
        runCatching { Sprachsession.mikrofonNichtWiederOeffnen?.invoke() }
    }

    private fun lautstaerkeAus(a: org.json.JSONObject): Int? =
        if (a.has("lautstaerke") && !a.isNull("lautstaerke")) a.optInt("lautstaerke", -1) else null

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "mentalitaet_vorlesen",
            titel = "Mentalität vorlesen",
            beschreibung = "Jarvis: startet unter Tools → Mentalität das Vorlesen der gespeicherten mentalen Sätze, wie ein Tipp auf den Lautsprecher " +
                "(Endlosschleife mit der eingestellten Pause; ist der Sleep-Timer an, endet sie nach der eingestellten Dauer still); eine angehaltene Session läuft weiter. " +
                "Die Wiedergabe beginnt, sobald deine Antwort zu Ende gesprochen ist; das Mikrofon öffnet danach nicht wieder. " +
                "Ändert keine Einstellungen außer einer ausdrücklich genannten Lautstärke.",
            schema = schema(
                "lautstaerke" to zahl("Nur wenn Frank ausdrücklich eine Lautstärke nennt: 0 bis 100 Prozent. Wird gespeichert und gilt ab dem ersten Satz. Sonst weglassen."),
            ),
            nurLesen = false,
            taetigkeit = "startet das Vorlesen deiner mentalen Sätze",
        ) { a ->
            val lautstaerke = lautstaerkeAus(a)
            if (lautstaerke != null && lautstaerke !in 0..100) return@Werkzeug Ergebnis("Die Lautstärke muss zwischen 0 und 100 Prozent liegen.", fehler = true)
            MentalitaetSpeicher.sicher(context)
            val anzahl = MentalitaetSpeicher.stand.value.count { it.text.isNotBlank() }
            if (mentalitaetPlan(MentalitaetSpeicher.stand.value).isEmpty()) {
                return@Werkzeug Ergebnis("Unter Tools → Mentalität sind noch keine Sätze gespeichert, es gibt nichts vorzulesen. Sag Frank das kurz.", fehler = true)
            }
            // Vor dem Start speichern: Die Schleife liest die Lautstärke für jeden Satz, also auch den ersten.
            val e = Einstellungen.get(context)
            if (lautstaerke != null) {
                e.mentalitaetLautstaerke = lautstaerke
                MentalitaetSpieler.lautstaerkeAnwenden(lautstaerke)
            }
            val stand = MentalitaetSpieler.stand.value
            if (stand.laeuft && !stand.pausiert) {
                return@Werkzeug Ergebnis("Das Vorlesen der mentalen Sätze läuft bereits" + (lautstaerke?.let { ", Lautstärke jetzt $it Prozent" } ?: "") + ". Sag Frank das kurz.")
            }
            mikrofonZuLassen()
            withContext(Dispatchers.Main) { MentalitaetSpieler.startenNachAntwort(context) }
            val ende = if (e.mentalitaetSleepTimer) "endet nach ${e.mentalitaetSleepMinuten} Minuten still (Sleep-Timer)" else "läuft als Endlosschleife (Sleep-Timer aus)"
            val wie = if (stand.laeuft) "Die angehaltene Session läuft direkt nach deiner Antwort an ihrer Stelle weiter" else "Vorlesen von $anzahl mentalen Sätzen startet direkt nach deiner Antwort"
            Ergebnis(
                "$wie, mit ${e.mentalitaetLautstaerke} Prozent Lautstärke, ${e.mentalitaetPauseSekunden} s Pause, und $ende. " +
                    "Bestätige nur kurz in einem Satz, etwa „Ich lese dir jetzt deine mentalen Sätze vor.“",
            )
        },
        Werkzeug(
            name = "mentalitaet_hoerprobe",
            titel = "Mentalität: Hörprobe der Lautstärke",
            beschreibung = "Jarvis: liest einmal kurz einen Standardsatz mit der Vorleselautstärke von Mentalität vor, nach deiner Antwort. " +
                "„Wie klingen 40 Prozent in Mentalität?“ → lautstaerke 40; „Teste die Lautstärke in Mentalität“ → ohne lautstaerke (gespeicherter Wert). Speichert nichts.",
            schema = schema(
                "lautstaerke" to zahl("Zu probierende Lautstärke 0 bis 100 Prozent; weglassen = gespeicherter Wert."),
            ),
            nurLesen = false,
            taetigkeit = "spielt eine Hörprobe der Mentalität-Lautstärke",
        ) { a ->
            val gespeichert = Einstellungen.get(context).mentalitaetLautstaerke
            val prozent = lautstaerkeAus(a) ?: gespeichert
            val stand = MentalitaetSpieler.stand.value
            when {
                prozent !in 0..100 -> Ergebnis("Die Lautstärke muss zwischen 0 und 100 Prozent liegen.", fehler = true)
                stand.laeuft && !stand.pausiert -> Ergebnis("Gerade läuft das Vorlesen der mentalen Sätze; die Hörprobe geht erst, wenn es angehalten oder gestoppt ist. Sag Frank das kurz.")
                else -> {
                    mikrofonZuLassen()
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
