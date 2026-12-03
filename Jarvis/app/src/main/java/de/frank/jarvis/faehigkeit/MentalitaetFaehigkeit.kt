package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.mentalitaet.MentalModus
import de.frank.jarvis.mentalitaet.MentalitaetSpeicher
import de.frank.jarvis.mentalitaet.MentalitaetSpieler
import de.frank.jarvis.mentalitaet.ReiterWahl
import de.frank.jarvis.mentalitaet.mentalitaetPlan
import de.frank.jarvis.mentalitaet.reiterWaehlen
import de.frank.jarvis.mentalitaet.saetzeImReiter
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
            "Die Sätze liegen in Reitern (Standard Allgemein, Arbeit, Menschen, dazu Franks eigene). Nennt Frank einen Reiter („Lies mir die Sätze aus Arbeit vor“) " +
            "oder Zufall („Random“, „Random Play“, „Zufallswiedergabe“), gib ihn als reiter mit. Nennt er keinen, rufe das Werkzeug ohne reiter auf: " +
            "Es sagt dir, dass du zuerst fragen musst; frag dann genau „Aus welchem Reiter möchtest du deine mentalen Sätze vorgelesen haben?“ " +
            "und rufe es nach seiner Antwort mit dieser Antwort als reiter auf. Ersetze einen unbekannten Reiter nie durch einen anderen. " +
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
            beschreibung = "Jarvis: startet unter Tools → Mentalität das Vorlesen der gespeicherten mentalen Sätze, wie ein Tipp auf den Lautsprecher: " +
                "mit reiter = Name eines Reiters nur dessen Sätze in ihrer Reihenfolge, mit reiter = Zufall alle Sätze aller Reiter zufällig " +
                "(jeder Satz einmal je Durchlauf, mit seiner Wiederholungszahl). Ohne reiter startet nichts, du musst Frank erst nach dem Reiter fragen " +
                "(Endlosschleife mit der eingestellten Pause; ist der Sleep-Timer an, endet sie nach der eingestellten Dauer still); eine angehaltene Session läuft weiter. " +
                "Die Wiedergabe beginnt, sobald deine Antwort zu Ende gesprochen ist; das Mikrofon öffnet danach nicht wieder. " +
                "Ändert keine Einstellungen außer einer ausdrücklich genannten Lautstärke.",
            schema = schema(
                "reiter" to text("Nur der Name des Reiters, aus dem vorgelesen wird, wie Frank ihn nennt (z. B. „Arbeit“, nicht „aus Arbeit“), oder „Zufall“ für Random Play über alle Reiter. Weglassen, wenn Frank keinen genannt hat."),
                "lautstaerke" to zahl("Nur wenn Frank ausdrücklich eine Lautstärke nennt: 0 bis 100 Prozent. Wird gespeichert und gilt ab dem ersten Satz. Sonst weglassen."),
            ),
            nurLesen = false,
            taetigkeit = "startet das Vorlesen deiner mentalen Sätze",
        ) { a ->
            val lautstaerke = lautstaerkeAus(a)
            if (lautstaerke != null && lautstaerke !in 0..100) return@Werkzeug Ergebnis("Die Lautstärke muss zwischen 0 und 100 Prozent liegen.", fehler = true)
            MentalitaetSpeicher.sicher(context)
            val alle = MentalitaetSpeicher.stand.value
            val reiterListe = MentalitaetSpeicher.reiter.value
            val namen = reiterListe.joinToString(", ") { it.name } + " oder Zufallswiedergabe"
            val reiterAngabe = a.optString("reiter").trim().takeIf { a.has("reiter") && !a.isNull("reiter") && it.isNotEmpty() }
            var laufend = MentalitaetSpieler.stand.value
            // Eine angehaltene Session, deren Reiter es nicht mehr gibt (gelöscht, auch per Abgleich), läuft nicht weiter: beenden, neu fragen.
            val laufModus = laufend.modus
            if (laufend.laeuft && laufModus is MentalModus.Reiter && reiterListe.none { it.id == laufModus.id }) {
                withContext(Dispatchers.Main) { MentalitaetSpieler.stopp() }
                laufend = de.frank.jarvis.mentalitaet.MentalSpielStand()
            }
            if (reiterAngabe == null) {
                if (laufend.laeuft && !laufend.pausiert) {
                    // Läuft schon: eine genannte Lautstärke gilt sofort (gespeichert und auf die laufende Ansage angewandt).
                    if (lautstaerke != null) {
                        Einstellungen.get(context).mentalitaetLautstaerke = lautstaerke
                        MentalitaetSpieler.lautstaerkeAnwenden(lautstaerke)
                    }
                    return@Werkzeug Ergebnis("Das Vorlesen der mentalen Sätze läuft bereits" + (lautstaerke?.let { ", Lautstärke jetzt $it Prozent" } ?: "") + ". Sag Frank das kurz.")
                }
                // Eine angehaltene Session läuft wie bisher an ihrer Stelle weiter; ein neuer Start braucht den Reiter.
                if (!(laufend.laeuft && laufend.pausiert && laufend.modus != null)) {
                    if (mentalitaetPlan(alle).isEmpty()) {
                        return@Werkzeug Ergebnis("Unter Tools → Mentalität sind noch keine Sätze gespeichert, es gibt nichts vorzulesen. Sag Frank das kurz.", fehler = true)
                    }
                    // Nichts speichern, solange nichts startet; die Lautstärke kommt mit dem zweiten Aufruf.
                    return@Werkzeug Ergebnis(
                        "Noch nichts gestartet: Frank hat keinen Reiter genannt. Frag ihn jetzt genau: „Aus welchem Reiter möchtest du deine mentalen Sätze vorgelesen haben?“ " +
                            "(Reiter: $namen). Rufe mentalitaet_vorlesen nach seiner Antwort erneut auf, mit nur dem Reiternamen aus seiner Antwort als reiter " +
                            "(oder „Zufall“, wenn er Random, Random Play, Zufall oder alle meint)" +
                            (lautstaerke?.let { " und mit lautstaerke $it" } ?: "") + ".",
                    )
                }
            }
            val modus: MentalModus = when {
                reiterAngabe == null -> laufend.modus!!
                else -> when (val wahl = reiterWaehlen(reiterAngabe, reiterListe)) {
                    ReiterWahl.Zufall -> MentalModus.Zufall
                    is ReiterWahl.Gefunden -> MentalModus.Reiter(wahl.reiter.id)
                    ReiterWahl.Unbekannt -> return@Werkzeug Ergebnis(
                        "Einen Reiter „$reiterAngabe“ gibt es unter Mentalität nicht; nichts gestartet. Vorhanden: $namen. " +
                            "Sag Frank das und frag, welchen davon er meint; nimm nie eigenmächtig einen anderen.",
                        fehler = true,
                    )
                }
            }
            val reiterName = (modus as? MentalModus.Reiter)?.let { m -> reiterListe.firstOrNull { it.id == m.id }?.name }
            val quelle = if (modus is MentalModus.Reiter) saetzeImReiter(alle, reiterListe, modus.id) else alle
            val anzahl = quelle.count { it.text.isNotBlank() }
            if (mentalitaetPlan(quelle).isEmpty()) {
                return@Werkzeug Ergebnis(
                    if (reiterName != null) "Der Reiter „$reiterName“ ist leer, es gibt nichts vorzulesen; nichts gestartet. Sag Frank das kurz."
                    else "Unter Tools → Mentalität sind noch keine Sätze gespeichert, es gibt nichts vorzulesen. Sag Frank das kurz.",
                    fehler = true,
                )
            }
            val was = if (reiterName != null) "aus dem Reiter „$reiterName“" else "zufällig aus allen Reitern"
            // Vor dem Start speichern: Die Schleife liest die Lautstärke für jeden Satz, also auch den ersten.
            val e = Einstellungen.get(context)
            if (lautstaerke != null) {
                e.mentalitaetLautstaerke = lautstaerke
                MentalitaetSpieler.lautstaerkeAnwenden(lautstaerke)
            }
            val stand = MentalitaetSpieler.stand.value
            val gleicherModus = stand.laeuft && stand.modus == modus
            if (gleicherModus && !stand.pausiert) {
                return@Werkzeug Ergebnis("Das Vorlesen der mentalen Sätze $was läuft bereits" + (lautstaerke?.let { ", Lautstärke jetzt $it Prozent" } ?: "") + ". Sag Frank das kurz.")
            }
            mikrofonZuLassen()
            withContext(Dispatchers.Main) { MentalitaetSpieler.startenNachAntwort(context, modus) }
            val ende = if (e.mentalitaetSleepTimer) "endet nach ${e.mentalitaetSleepMinuten} Minuten still (Sleep-Timer)" else "läuft als Endlosschleife (Sleep-Timer aus)"
            val wie = if (gleicherModus) "Die angehaltene Session $was läuft direkt nach deiner Antwort an ihrer Stelle weiter"
            else "Vorlesen von $anzahl mentalen Sätzen $was startet direkt nach deiner Antwort" + if (stand.laeuft) " (die bisherige Session endet dabei)" else ""
            Ergebnis(
                "$wie, mit ${e.mentalitaetLautstaerke} Prozent Lautstärke, ${e.mentalitaetPauseSekunden} s Pause, und $ende. " +
                    "Bestätige nur kurz in einem Satz, etwa „Ich lese dir jetzt deine mentalen Sätze $was vor.“",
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
