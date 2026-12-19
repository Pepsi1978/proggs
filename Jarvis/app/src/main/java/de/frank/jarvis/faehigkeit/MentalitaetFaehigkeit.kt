package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.mentalitaet.MAX_SLEEP_MINUTEN
import de.frank.jarvis.mentalitaet.MAX_WIEDERHOLUNGEN
import de.frank.jarvis.mentalitaet.MIN_SLEEP_MINUTEN
import de.frank.jarvis.mentalitaet.MIN_WIEDERHOLUNGEN
import de.frank.jarvis.mentalitaet.MentalModus
import de.frank.jarvis.mentalitaet.MentalReiter
import de.frank.jarvis.mentalitaet.MentalSatz
import de.frank.jarvis.mentalitaet.SatzSuche
import de.frank.jarvis.mentalitaet.effektiverReiter
import de.frank.jarvis.mentalitaet.satzFinden
import de.frank.jarvis.mentalitaet.satzNormiert
import de.frank.jarvis.mentalitaet.zielReiterWaehlen
import de.frank.jarvis.mentalitaet.zielStelle
import org.json.JSONObject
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
    override val beschreibung = "Tools → Mentalität per Sprache: mentale Sätze und Reiter lesen, anlegen, ändern, löschen, kopieren, verschieben, sortieren; Vorlesen starten, pausieren, fortsetzen, stoppen; Hörprobe."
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
            "Nennt Frank eine Dauer („… und beende nach 20 Minuten“), gib sie als sleep_minuten mit (schaltet den Sleep-Timer an und speichert die Dauer). " +
            "Pausieren, Fortsetzen, Stoppen → mentalitaet_wiedergabe. Pause zwischen Sätzen, Sleep-Timer an/aus/Dauer → einstellungen (mentalitaet_pause_sekunden, mentalitaet_sleep_timer, mentalitaet_sleep_minuten). " +
            "SÄTZE UND REITER verwalten, auch frei formuliert ohne das Wort Mentalität („Verschiebe ‚Ich mache das, was mir gut tut‘ in Persönliches“, „Kopiere ihn jetzt auch in Arbeit“, " +
            "„Lass diesen Satz fünfmal wiederholen“, „Ganz nach oben damit“, „Lege einen Reiter Persönliches an“) → mentalitaet_satz bzw. mentalitaet_reiter; " +
            "nachsehen, suchen, „welche Sätze habe ich in Arbeit?“ → mentalitaet_lesen. Den Satz gibst du als satz (Wortlaut oder eindeutiger Teil) und, wenn bekannt, satz_id aus einem früheren Ergebnis " +
            "oder dem Live-Gedächtnis; „dieser Satz“ ohne Vorgeschichte = satz „aktuell“ (gerade vorgelesener). Meldet ein Werkzeug Mehrdeutigkeit oder einen unbekannten Reiter, " +
            "frag Frank gezielt nach und rate nie; einen fehlenden Zielreiter erfragst du. " +
            "Bestätige erst, was das Werkzeug als gespeichert meldet, nur kurz in einem Satz."

    override fun stoerung(): String? = null
    override val imPlugin: Boolean get() = false
    override val nurImGespraech: Boolean get() = true

    /** Nach der Antwort das Mikrofon zu lassen (sonst nähme es das Vorlesen auf), ohne das Gespräch als bewusst beendet zu werten. */
    private fun mikrofonZuLassen() {
        runCatching { Sprachsession.mikrofonNichtWiederOeffnen?.invoke() }
    }

    private fun lautstaerkeAus(a: org.json.JSONObject): Int? =
        if (a.has("lautstaerke") && !a.isNull("lautstaerke")) a.optInt("lautstaerke", -1) else null

    /** Zahl aus einer Angabe („5“, „5 mal“, „fünfmal“, „zwanzig Minuten“); [UNVERSTANDEN], wenn keine erkennbar ist, null ohne Angabe. */
    private fun zahlAus(a: JSONObject, k: String): Int? {
        if (!a.has(k) || a.isNull(k)) return null
        val t = a.optString(k).trim()
        t.toIntOrNull()?.let { return it }
        t.toDoubleOrNull()?.let { return it.toInt() }
        val n = satzNormiert(t)
        Regex("\\d+").find(n)?.let { return it.value.toInt() }
        return WORT_ZAHLEN[n] ?: n.split(' ').firstNotNullOfOrNull { WORT_ZAHLEN[it] ?: WORT_ZAHLEN[it.removeSuffix("mal")] } ?: UNVERSTANDEN
    }

    private fun textAus(a: JSONObject, k: String): String? =
        if (a.has(k) && !a.isNull(k)) a.optString(k).trim().takeIf { it.isNotEmpty() } else null

    private fun reiterName(id: Long, liste: List<MentalReiter>) = liste.firstOrNull { it.id == id }?.name ?: "?"

    private fun namen(liste: List<MentalReiter>) = liste.joinToString(", ") { "„${it.name}“" }

    /** Eine Zeile je Satz mit allem, was ein Folgeauftrag braucht (id, Reiter, Stelle, Wiederholungen). */
    private fun zeile(s: MentalSatz, alle: List<MentalSatz>, liste: List<MentalReiter>): String {
        val rid = effektiverReiter(s, liste)
        val stelle = saetzeImReiter(alle, liste, rid).indexOfFirst { it.id == s.id } + 1
        return "„${s.text}“ [satz_id ${s.id}, Reiter „${reiterName(rid, liste)}“, Stelle $stelle, ${s.wiederholungen}× wiederholen]"
    }

    private fun unbekannterReiter(angabe: String, liste: List<MentalReiter>) = Ergebnis(
        "Einen Reiter „$angabe“ gibt es unter Mentalität nicht; nichts geändert. Vorhanden: ${namen(liste)}. " +
            "Sag Frank das und frag, welchen er meint (oder ob du ihn anlegen sollst); nimm nie eigenmächtig einen anderen.",
        fehler = true,
    )

    /** Findet den gemeinten Satz oder liefert die Rückfrage als Ergebnis. */
    private suspend fun satzAus(a: JSONObject): Pair<MentalSatz?, Ergebnis?> {
        MentalitaetSpeicher.sicher(context)
        val alle = MentalitaetSpeicher.stand.value
        val liste = MentalitaetSpeicher.reiter.value
        val quelle = textAus(a, "reiter")?.let { angabe -> zielReiterWaehlen(angabe, liste) ?: return null to unbekannterReiter(angabe, liste) }
        val id = textAus(a, "satz_id")?.filter(Char::isDigit)?.toLongOrNull()
        val text = textAus(a, "satz")
        // „dieser Satz“ während (oder nach angehaltenem) Vorlesen: der gerade vorgelesene.
        if (id == null && text != null && satzNormiert(text) in AKTUELL_WOERTER) {
            val aktiv = MentalitaetSpieler.gemeinterSatzId()?.let { aid -> alle.firstOrNull { it.id == aid } }
            return if (aktiv != null) aktiv to null else null to Ergebnis(
                "Gerade wird kein mentaler Satz vorgelesen, „dieser Satz“ ist also nicht eindeutig; nichts geändert. Frag Frank, welchen Satz er meint.",
                fehler = true,
            )
        }
        if (id == null && text == null) {
            return null to Ergebnis("Nichts geändert: Es ist unklar, welcher Satz gemeint ist. Frag Frank kurz, welchen mentalen Satz er meint.", fehler = true)
        }
        return when (val r = satzFinden(text, id, quelle?.id, alle, liste)) {
            is SatzSuche.Gefunden -> r.satz to null
            is SatzSuche.Mehrdeutig -> null to Ergebnis(
                "Nichts geändert: Mehrere Sätze passen:\n" + r.kandidaten.take(8).joinToString("\n") { "- " + zeile(it, alle, liste) } +
                    "\nFrag Frank gezielt, welchen er meint (etwa nach dem Reiter), und rufe das Werkzeug dann mit dessen satz_id erneut auf.",
                fehler = true,
            )
            is SatzSuche.Keiner -> null to Ergebnis(
                "Nichts geändert: Keinen passenden mentalen Satz gefunden" + (quelle?.let { " im Reiter „${it.name}“" } ?: "") + "." +
                    (if (r.aehnlich.isEmpty()) "" else " Ähnlich:\n" + r.aehnlich.joinToString("\n") { "- " + zeile(it, alle, liste) }) +
                    " Frag Frank, welchen Satz er meint; mentalitaet_lesen zeigt alle.",
                fehler = true,
            )
        }
    }

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "mentalitaet_vorlesen",
            titel = "Mentalität vorlesen",
            beschreibung = "Jarvis: startet unter Tools → Mentalität das Vorlesen der gespeicherten mentalen Sätze, wie ein Tipp auf den Lautsprecher: " +
                "mit reiter = Name eines Reiters nur dessen Sätze in ihrer Reihenfolge, mit reiter = Zufall alle Sätze aller Reiter zufällig " +
                "(jeder Satz einmal je Durchlauf, mit seiner Wiederholungszahl). Ohne reiter startet nichts, du musst Frank erst nach dem Reiter fragen " +
                "(Endlosschleife mit der eingestellten Pause; ist der Sleep-Timer an, endet sie nach der eingestellten Dauer still); eine angehaltene Session läuft weiter. " +
                "Die Wiedergabe beginnt, sobald deine Antwort zu Ende gesprochen ist; das Mikrofon öffnet danach nicht wieder. " +
                "Ändert keine Einstellungen außer einer ausdrücklich genannten Lautstärke oder Sleep-Dauer.",
            schema = schema(
                "reiter" to text("Nur der Name des Reiters, aus dem vorgelesen wird, wie Frank ihn nennt (z. B. „Arbeit“, nicht „aus Arbeit“), oder „Zufall“ für Random Play über alle Reiter. Weglassen, wenn Frank keinen genannt hat."),
                "lautstaerke" to zahl("Nur wenn Frank ausdrücklich eine Lautstärke nennt: 0 bis 100 Prozent. Wird gespeichert und gilt ab dem ersten Satz. Sonst weglassen."),
                "sleep_minuten" to zahl("Nur wenn Frank sagt, nach wie vielen Minuten die Wiedergabe enden soll ($MIN_SLEEP_MINUTEN bis $MAX_SLEEP_MINUTEN): schaltet den Sleep-Timer an und speichert die Dauer. Sonst weglassen."),
            ),
            nurLesen = false,
            taetigkeit = "startet das Vorlesen deiner mentalen Sätze",
        ) { a ->
            val lautstaerke = lautstaerkeAus(a)
            if (lautstaerke != null && lautstaerke !in 0..100) return@Werkzeug Ergebnis("Die Lautstärke muss zwischen 0 und 100 Prozent liegen.", fehler = true)
            val sleepMinuten = zahlAus(a, "sleep_minuten")
            if (sleepMinuten == UNVERSTANDEN) return@Werkzeug Ergebnis("Nichts gestartet: Die Dauer für den Sleep-Timer war nicht verständlich. Frag Frank nach der Minutenzahl.", fehler = true)
            if (sleepMinuten != null && sleepMinuten !in MIN_SLEEP_MINUTEN..MAX_SLEEP_MINUTEN) {
                return@Werkzeug Ergebnis(
                    "Der Sleep-Timer geht von $MIN_SLEEP_MINUTEN bis $MAX_SLEEP_MINUTEN Minuten; nichts gestartet (ausschalten: einstellungen, mentalitaet_sleep_timer aus). Sag Frank das kurz.",
                    fehler = true,
                )
            }
            fun sleepSpeichern() {
                if (sleepMinuten == null) return
                val e = Einstellungen.get(context)
                e.mentalitaetSleepMinuten = sleepMinuten
                e.mentalitaetSleepTimer = true
                // Läuft (oder ruht) schon eine Session, zählen die genannten Minuten ab jetzt, nicht ab ihrem alten Start.
                MentalitaetSpieler.sleepAbJetzt()
            }
            MentalitaetSpeicher.sicher(context)
            val alle = MentalitaetSpeicher.stand.value
            val reiterListe = MentalitaetSpeicher.reiter.value
            val namen = reiterListe.joinToString(", ") { it.name } + " oder Zufallswiedergabe"
            val reiterAngabe = a.optString("reiter").trim().takeIf { a.has("reiter") && !a.isNull("reiter") && it.isNotEmpty() }
            // Eine fremde Wiedergabe (z. B. Entscheidungen) über denselben Spieler zählt hier nicht als Mentalität-Session; ein Start ersetzt sie.
            var laufend = MentalitaetSpieler.stand.value.let { if (it.fremd != null) de.frank.jarvis.mentalitaet.MentalSpielStand() else it }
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
                    sleepSpeichern()
                    return@Werkzeug Ergebnis("Das Vorlesen der mentalen Sätze läuft bereits" + (lautstaerke?.let { ", Lautstärke jetzt $it Prozent" } ?: "") +
                        (sleepMinuten?.let { ", Sleep-Timer jetzt $it Minuten" } ?: "") + ". Sag Frank das kurz.")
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
                            (lautstaerke?.let { " und mit lautstaerke $it" } ?: "") + (sleepMinuten?.let { " und mit sleep_minuten $it" } ?: "") + ".",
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
            sleepSpeichern()
            val stand = MentalitaetSpieler.stand.value
            val gleicherModus = stand.laeuft && stand.fremd == null && stand.modus == modus
            if (gleicherModus && !stand.pausiert) {
                return@Werkzeug Ergebnis("Das Vorlesen der mentalen Sätze $was läuft bereits" + (lautstaerke?.let { ", Lautstärke jetzt $it Prozent" } ?: "") +
                    (sleepMinuten?.let { ", Sleep-Timer jetzt $it Minuten" } ?: "") + ". Sag Frank das kurz.")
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
        Werkzeug(
            name = "mentalitaet_lesen",
            titel = "Mentalität: Sätze und Reiter lesen",
            beschreibung = "Jarvis: zeigt unter Tools → Mentalität alle Reiter (mit Anzahl), den geöffneten Reiter, den Wiedergabestand (mit gerade vorgelesenem Satz), " +
                "Pause, Lautstärke, Sleep-Timer und die Sätze je Reiter mit satz_id, Stelle und Wiederholungszahl. Mit reiter nur dieser Reiter, mit suche nur passende Sätze.",
            schema = schema(
                "reiter" to text("Optional: nur dieser Reiter."),
                "suche" to text("Optional: Wörter oder Teil eines Satzes, nach dem gesucht wird."),
            ),
            nurLesen = true,
            taetigkeit = "schaut in deine mentalen Sätze",
        ) { a ->
            MentalitaetSpeicher.sicher(context)
            val alle = MentalitaetSpeicher.stand.value
            val liste = MentalitaetSpeicher.reiter.value
            val filter = textAus(a, "reiter")?.let { angabe -> zielReiterWaehlen(angabe, liste) ?: return@Werkzeug unbekannterReiter(angabe, liste) }
            val suche = textAus(a, "suche")
            val e = Einstellungen.get(context)
            val sp = MentalitaetSpieler.stand.value
            val wiedergabe = if (!sp.laeuft) "aus" else if (sp.fremd != null) "aus (der Spieler liest gerade „${sp.fremd}“ vor)" else {
                val m = sp.modus
                val was = when (m) {
                    is MentalModus.Reiter -> "Reiter „${reiterName(m.id, liste)}“"
                    MentalModus.Zufall -> "Zufall über alle Reiter"
                    null -> "?"
                }
                (if (sp.pausiert) "angehalten" else "läuft") + ", $was" +
                    (MentalitaetSpieler.gemeinterSatzId()?.let { aid -> alle.firstOrNull { it.id == aid } }?.let { ", zuletzt gehört: „${it.text}“ [satz_id ${it.id}]" } ?: "")
            }
            val kopf = "Reiter: " + liste.joinToString(", ") { r -> "${r.name} (${saetzeImReiter(alle, liste, r.id).size})" } +
                ". Geöffnet: ${reiterName(MentalitaetSpeicher.gewaehlterReiter.value, liste)}. Wiedergabe: $wiedergabe. " +
                "Pause ${e.mentalitaetPauseSekunden} s, Lautstärke ${e.mentalitaetLautstaerke} %, Sleep-Timer " +
                (if (e.mentalitaetSleepTimer) "an (${e.mentalitaetSleepMinuten} min)" else "aus (Dauer ${e.mentalitaetSleepMinuten} min)") + "."
            val gezeigt = (if (filter != null) saetzeImReiter(alle, liste, filter.id) else liste.flatMap { saetzeImReiter(alle, liste, it.id) })
                .let { pool ->
                    if (suche == null) pool else {
                        val n = satzNormiert(suche)
                        val woerter = n.split(' ').filter { it.length > 2 }
                        pool.filter { s -> satzNormiert(s.text).let { t -> t.contains(n) || (woerter.isNotEmpty() && woerter.all { w -> t.contains(w) }) } }
                            .ifEmpty {
                                when (val r = satzFinden(suche, null, filter?.id, alle, liste)) {
                                    is SatzSuche.Gefunden -> listOf(r.satz)
                                    is SatzSuche.Mehrdeutig -> r.kandidaten
                                    is SatzSuche.Keiner -> r.aehnlich
                                }
                            }
                    }
                }
            val rumpf = if (gezeigt.isEmpty()) "Keine passenden Sätze." else gezeigt.joinToString("\n") { "- " + zeile(it, alle, liste) }
            Ergebnis("$kopf\n$rumpf")
        },
        Werkzeug(
            name = "mentalitaet_satz",
            titel = "Mentalität: Satz ändern",
            beschreibung = "Jarvis: ändert einen mentalen Satz unter Tools → Mentalität und speichert sofort (Oberfläche, laufende Wiedergabe ohne Neustart, Abgleich und Live-Gedächtnis folgen). " +
                "aktion: anlegen (text, ziel_reiter, optional wiederholungen), aendern (neuer text), loeschen, kopieren (ziel_reiter; neuer, unabhängiger Eintrag, Original bleibt), " +
                "verschieben (ziel_reiter; danach nur noch dort), position (oben, unten, hoch, runter, „zwei nach oben“ oder Stelle als Zahl), wiederholungen (1 bis 10). " +
                "Den Satz über satz (Wortlaut oder eindeutiger Teil, „aktuell“ = gerade vorgelesener) und/oder satz_id; reiter grenzt die Suche auf den Quellreiter ein. " +
                "Kopieren/Verschieben/Wiederholungen behalten Text, Wiederholungszahl und alle Eigenschaften. Bei Mehrdeutigkeit oder unbekanntem Reiter ändert es nichts und sagt, was du fragen musst.",
            schema = schema(
                "aktion" to text("Was geschehen soll.", listOf("anlegen", "aendern", "loeschen", "kopieren", "verschieben", "position", "wiederholungen")),
                "satz" to text("Der gemeinte Satz im Wortlaut oder ein eindeutiger Teil davon; „aktuell“ für den gerade vorgelesenen. Bei anlegen weglassen."),
                "satz_id" to text("satz_id aus einem früheren Ergebnis oder dem Live-Gedächtnis, wenn bekannt (zusätzlich zu satz)."),
                "reiter" to text("Optional: Reiter, in dem der Satz jetzt liegt (bei gleichlautenden Sätzen in mehreren Reitern)."),
                "ziel_reiter" to text("Bei anlegen, kopieren, verschieben: Name des Zielreiters, wie Frank ihn nennt. Fehlt er, frag Frank."),
                "text" to text("Bei anlegen und aendern: der vollständige neue Satz."),
                "wiederholungen" to zahl("Bei wiederholungen (und optional anlegen): $MIN_WIEDERHOLUNGEN bis $MAX_WIEDERHOLUNGEN."),
                "position" to text("Bei position: oben, unten, hoch, runter, „zwei nach oben“ oder die Stelle als Zahl (1 = ganz oben)."),
                "trotzdem" to schalter("Nur true, wenn Frank ausdrücklich ein zweites gleichlautendes Exemplar im selben Reiter will."),
                "bestaetigt" to schalter("Nur bei loeschen, nachdem Frank auf die Rückfrage des Werkzeugs ausdrücklich Ja gesagt hat."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            loeschend = true,
            taetigkeit = "ändert deine mentalen Sätze",
            // Für die zentrale Rückfrage (LoeschSchutz): der Wortlaut des Satzes, der gelöscht würde.
            loeschVorschau = { a -> satzAus(a).first?.let { "der Satz „${it.text}“" } },
        ) { a ->
            MentalitaetSpeicher.sicher(context)
            val liste = MentalitaetSpeicher.reiter.value
            val aktion = textAus(a, "aktion")?.lowercase().orEmpty()
            val trotzdem = a.optBoolean("trotzdem", false)
            fun ziel(): Pair<MentalReiter?, Ergebnis?> {
                val angabe = textAus(a, "ziel_reiter") ?: (if (aktion == "anlegen") textAus(a, "reiter") else null)
                    ?: return null to Ergebnis(
                        "Nichts geändert: Der Zielreiter fehlt. Frag Frank, in welchen Reiter (vorhanden: ${namen(liste)}).",
                        fehler = true,
                    )
                return (zielReiterWaehlen(angabe, liste) ?: return null to unbekannterReiter(angabe, liste)) to null
            }
            fun wdh(): Pair<Int?, Ergebnis?> {
                val w = zahlAus(a, "wiederholungen") ?: return null to null
                if (w == UNVERSTANDEN) return null to Ergebnis("Nichts geändert: Die Zahl der Wiederholungen war nicht verständlich. Frag Frank, wie oft ($MIN_WIEDERHOLUNGEN bis $MAX_WIEDERHOLUNGEN).", fehler = true)
                return if (w in MIN_WIEDERHOLUNGEN..MAX_WIEDERHOLUNGEN) w to null
                else null to Ergebnis("Nichts geändert: Wiederholungen gehen von $MIN_WIEDERHOLUNGEN bis $MAX_WIEDERHOLUNGEN. Sag Frank das kurz.", fehler = true)
            }
            fun gespeichert(wie: String, id: Long): Ergebnis {
                val alle = MentalitaetSpeicher.stand.value
                val s = alle.firstOrNull { it.id == id }
                return Ergebnis("Gespeichert: $wie" + (s?.let { " " + zeile(it, alle, MentalitaetSpeicher.reiter.value) } ?: "") + ". Bestätige Frank das kurz.")
            }
            if (aktion == "anlegen") {
                val text = textAus(a, "text") ?: textAus(a, "satz")
                    ?: return@Werkzeug Ergebnis("Nichts angelegt: Der Satz fehlt. Frag Frank, wie der neue Satz lauten soll.", fehler = true)
                val (zielReiter, zFehler) = ziel()
                if (zielReiter == null) return@Werkzeug zFehler!!
                val (w, wFehler) = wdh()
                if (wFehler != null) return@Werkzeug wFehler
                val alle = MentalitaetSpeicher.stand.value
                val doppelt = saetzeImReiter(alle, liste, zielReiter.id).firstOrNull { satzNormiert(it.text) == satzNormiert(text) }
                if (doppelt != null && !trotzdem) {
                    return@Werkzeug Ergebnis("Nichts angelegt: Diesen Satz gibt es im Reiter schon: ${zeile(doppelt, alle, liste)}. Sag Frank das kurz.")
                }
                val neu = MentalitaetSpeicher.hinzufuegen(context, text, w ?: MIN_WIEDERHOLUNGEN, zielReiter.id)
                    ?: return@Werkzeug Ergebnis("Der Satz ließ sich nicht speichern (Speicher voll?). Sag Frank das.", fehler = true)
                return@Werkzeug gespeichert("neuer Satz", neu.id)
            }
            if (aktion !in setOf("aendern", "loeschen", "kopieren", "verschieben", "position", "wiederholungen")) {
                return@Werkzeug Ergebnis("Unbekannte aktion „$aktion“. Erlaubt: anlegen, aendern, loeschen, kopieren, verschieben, position, wiederholungen.", fehler = true)
            }
            val (satz, sFehler) = satzAus(a)
            if (satz == null) return@Werkzeug sFehler!!
            val alle = MentalitaetSpeicher.stand.value
            val quelleId = effektiverReiter(satz, liste)
            when (aktion) {
                "aendern" -> {
                    val text = textAus(a, "text") ?: return@Werkzeug Ergebnis("Nichts geändert: Der neue Wortlaut fehlt. Frag Frank, wie der Satz lauten soll.", fehler = true)
                    MentalitaetSpeicher.textAendern(context, satz.id, text)?.let { return@Werkzeug Ergebnis("$it Sag Frank das.", fehler = true) }
                    gespeichert("geänderter Satz", satz.id)
                }
                "loeschen" -> {
                    // Nur ohne Rückfrage, wenn der Satz zweifelsfrei benannt ist (satz_id oder vollständiger Wortlaut); sonst erst nachfragen.
                    val angegebeneId = textAus(a, "satz_id")?.filter(Char::isDigit)?.toLongOrNull()
                    val wortlaut = textAus(a, "satz")?.let(::satzNormiert)
                    val eindeutig = angegebeneId == satz.id || (wortlaut != null && wortlaut == satzNormiert(satz.text))
                    if (!eindeutig && !a.optBoolean("bestaetigt", false)) {
                        return@Werkzeug Ergebnis(
                            "Noch nichts gelöscht. Frag Frank: „Soll ich den Satz ‚${satz.text}‘ aus ${reiterName(quelleId, liste)} löschen?“ " +
                                "Nur nach seinem Ja erneut mit satz_id ${satz.id} und bestaetigt=true.",
                        )
                    }
                    MentalitaetSpeicher.loeschen(context, satz.id)?.let { return@Werkzeug Ergebnis("$it Sag Frank das.", fehler = true) }
                    Ergebnis("Gelöscht: „${satz.text}“ aus Reiter „${reiterName(quelleId, liste)}“. Bestätige Frank das kurz.")
                }
                "wiederholungen" -> {
                    val (w, wFehler) = wdh()
                    if (wFehler != null) return@Werkzeug wFehler
                    if (w == null) return@Werkzeug Ergebnis("Nichts geändert: Die Zahl fehlt. Frag Frank, wie oft der Satz wiederholt werden soll ($MIN_WIEDERHOLUNGEN bis $MAX_WIEDERHOLUNGEN).", fehler = true)
                    MentalitaetSpeicher.wiederholungenSetzen(context, satz.id, w)?.let { return@Werkzeug Ergebnis("$it Sag Frank das.", fehler = true) }
                    gespeichert("Wiederholungszahl $w", satz.id)
                }
                "position" -> {
                    val angabe = textAus(a, "position") ?: return@Werkzeug Ergebnis("Nichts geändert: Die Stelle fehlt. Frag Frank, wohin der Satz soll.", fehler = true)
                    val imReiter = saetzeImReiter(alle, liste, quelleId)
                    val stelle = zielStelle(angabe, imReiter.indexOfFirst { it.id == satz.id }, imReiter.size)
                        ?: return@Werkzeug Ergebnis("Nichts geändert: „$angabe“ als Stelle nicht verstanden. Frag Frank, wohin genau (ganz oben, ganz unten, eins hoch/runter oder eine Nummer).", fehler = true)
                    MentalitaetSpeicher.positionSetzen(context, satz.id, stelle).fold(
                        { gespeichert("neue Stelle", satz.id) },
                        { Ergebnis("${it.message} Sag Frank das.", fehler = true) },
                    )
                }
                else -> {
                    val kopieren = aktion == "kopieren"
                    val (zielReiter, zFehler) = ziel()
                    if (zielReiter == null) return@Werkzeug zFehler!!
                    if (!kopieren && zielReiter.id == quelleId) {
                        return@Werkzeug Ergebnis("Nichts geändert: „${satz.text}“ liegt schon im Reiter „${zielReiter.name}“. Sag Frank das kurz.")
                    }
                    // Beim Kopieren zählt auch das Original selbst (Kopie in den eigenen Reiter = Duplikat), beim Verschieben nur andere Sätze.
                    val schonDa = saetzeImReiter(alle, liste, zielReiter.id).firstOrNull { (kopieren || it.id != satz.id) && satzNormiert(it.text) == satzNormiert(satz.text) }
                    if (schonDa != null && !trotzdem) {
                        return@Werkzeug Ergebnis(
                            "Nichts geändert: Im Reiter „${zielReiter.name}“ steht dieser Satz schon: ${zeile(schonDa, alle, liste)}. " +
                                "Sag Frank das; nur wenn er ausdrücklich trotzdem ein weiteres Exemplar will, erneut mit trotzdem=true.",
                        )
                    }
                    val r = if (kopieren) MentalitaetSpeicher.kopieren(context, satz.id, zielReiter.id) else MentalitaetSpeicher.verschieben(context, satz.id, zielReiter.id)
                    r.fold(
                        { neu -> gespeichert(if (kopieren) "Kopie in „${zielReiter.name}“ (Original bleibt in „${reiterName(quelleId, liste)}“)" else "verschoben aus „${reiterName(quelleId, liste)}“", neu.id) },
                        { Ergebnis("${it.message} Nichts geändert. Sag Frank das.", fehler = true) },
                    )
                }
            }
        },
        Werkzeug(
            name = "mentalitaet_reiter",
            titel = "Mentalität: Reiter verwalten",
            beschreibung = "Jarvis: Reiter unter Tools → Mentalität. aktion anlegen (name; hinten angehängt und geöffnet), oeffnen (zeigt ihn in der Ansicht), " +
                "loeschen (samt seiner Sätze; enthält er Sätze, erst nach Franks ausdrücklichem Ja mit bestaetigt=true; der letzte Reiter bleibt).",
            schema = schema(
                "aktion" to text("Was geschehen soll.", listOf("anlegen", "oeffnen", "loeschen")),
                "name" to text("Name des Reiters, wie Frank ihn nennt."),
                "bestaetigt" to schalter("Nur bei loeschen und erst, nachdem Frank das Löschen samt Sätzen ausdrücklich bestätigt hat."),
                pflicht = listOf("aktion", "name"),
            ),
            nurLesen = false,
            loeschend = true,
            taetigkeit = "verwaltet deine Mentalität-Reiter",
            // Für die zentrale Rückfrage (LoeschSchutz): wie viele Sätze mit dem Reiter verloren gingen.
            loeschVorschau = { a ->
                MentalitaetSpeicher.sicher(context)
                textAus(a, "name")?.let { zielReiterWaehlen(it, MentalitaetSpeicher.reiter.value) }?.let { r ->
                    val n = MentalitaetSpeicher.stand.value.count { it.reiter == r.id }
                    "Reiter „${r.name}“" + if (n == 0) " (leer)" else " samt $n Satz/Sätzen, die endgültig verloren gehen"
                }
            },
        ) { a ->
            MentalitaetSpeicher.sicher(context)
            val liste = MentalitaetSpeicher.reiter.value
            val name = textAus(a, "name") ?: return@Werkzeug Ergebnis("Der Name des Reiters fehlt. Frag Frank danach.", fehler = true)
            when (textAus(a, "aktion")?.lowercase()) {
                "anlegen" -> {
                    MentalitaetSpeicher.reiterAnlegen(context, name)?.let { return@Werkzeug Ergebnis("Nichts angelegt: $it Sag Frank das kurz.", fehler = true) }
                    Ergebnis("Gespeichert: Reiter „${name.trim()}“ angelegt und geöffnet. Reiter jetzt: ${namen(MentalitaetSpeicher.reiter.value)}. Bestätige Frank das kurz.")
                }
                "oeffnen" -> {
                    val r = zielReiterWaehlen(name, liste) ?: return@Werkzeug unbekannterReiter(name, liste)
                    MentalitaetSpeicher.reiterOeffnen(r.id)
                    Ergebnis("Reiter „${r.name}“ ist in Mentalität geöffnet. Bestätige kurz.")
                }
                "loeschen" -> {
                    val r = zielReiterWaehlen(name, liste) ?: return@Werkzeug unbekannterReiter(name, liste)
                    if (liste.size <= 1) return@Werkzeug Ergebnis("Nichts gelöscht: Der letzte Reiter bleibt erhalten. Sag Frank das kurz.", fehler = true)
                    val anzahl = MentalitaetSpeicher.stand.value.count { it.reiter == r.id }
                    if (anzahl > 0 && !a.optBoolean("bestaetigt", false)) {
                        return@Werkzeug Ergebnis(
                            "Noch nichts gelöscht. Frag Frank genau: „Möchtest du den Reiter ${r.name} wirklich löschen? Darin " +
                                (if (anzahl == 1) "ist 1 Satz, er geht" else "sind $anzahl Sätze, sie gehen") + " endgültig verloren.“ Nur nach seinem Ja erneut mit bestaetigt=true.",
                        )
                    }
                    if (!MentalitaetSpeicher.reiterLoeschen(context, r.id)) {
                        return@Werkzeug Ergebnis("Der Reiter „${r.name}“ ließ sich nicht löschen. Sag Frank das.", fehler = true)
                    }
                    Ergebnis("Gelöscht: Reiter „${r.name}“" + (if (anzahl > 0) " mit $anzahl Sätzen" else "") + ". Reiter jetzt: ${namen(MentalitaetSpeicher.reiter.value)}. Bestätige kurz.")
                }
                else -> Ergebnis("Unbekannte aktion. Erlaubt: anlegen, oeffnen, loeschen.", fehler = true)
            }
        },
        Werkzeug(
            name = "mentalitaet_wiedergabe",
            titel = "Mentalität: Wiedergabe steuern",
            beschreibung = "Jarvis: pausiert, setzt fort oder stoppt das Vorlesen der mentalen Sätze (wie Pause/Weiter und Stopp in der Ansicht). " +
                "Fortsetzen läuft an der angehaltenen Stelle weiter, sobald deine Antwort zu Ende gesprochen ist. Zum Neustart mit einem Reiter: mentalitaet_vorlesen.",
            schema = schema(
                "aktion" to text("Was geschehen soll.", listOf("pausieren", "fortsetzen", "stoppen")),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            taetigkeit = "steuert das Vorlesen deiner mentalen Sätze",
        ) { a ->
            val sp = MentalitaetSpieler.stand.value
            when (textAus(a, "aktion")?.lowercase()) {
                "pausieren" -> when {
                    !sp.laeuft -> Ergebnis("Es läuft gerade kein Vorlesen der mentalen Sätze. Sag Frank das kurz.")
                    sp.pausiert -> Ergebnis("Das Vorlesen ist angehalten und bleibt es, bis Frank weiter sagt. Bestätige kurz.")
                    else -> {
                        withContext(Dispatchers.Main) { MentalitaetSpieler.pausieren() }
                        Ergebnis("Das Vorlesen ist angehalten. Bestätige kurz.")
                    }
                }
                "fortsetzen" -> {
                    val m = sp.modus
                    when {
                        !sp.laeuft || m == null -> Ergebnis("Es gibt keine angehaltene Wiedergabe. Frag Frank, aus welchem Reiter (oder zufällig) du vorlesen sollst, und nimm dann mentalitaet_vorlesen.", fehler = true)
                        !sp.pausiert -> Ergebnis("Das Vorlesen läuft bereits. Sag Frank das kurz.")
                        MentalitaetSpieler.sleepSchonAbgelaufen(context) -> {
                            withContext(Dispatchers.Main) { MentalitaetSpieler.stopp() }
                            Ergebnis("Der Sleep-Timer ist während der Pause abgelaufen, die Wiedergabe ist damit beendet. Sag Frank das und frag, ob du neu starten sollst (mentalitaet_vorlesen).")
                        }
                        run {
                            MentalitaetSpeicher.sicher(context)
                            val alle = MentalitaetSpeicher.stand.value
                            val liste = MentalitaetSpeicher.reiter.value
                            val quelle = if (m is MentalModus.Reiter) {
                                if (liste.none { it.id == m.id }) emptyList() else saetzeImReiter(alle, liste, m.id)
                            } else alle
                            mentalitaetPlan(quelle).isEmpty()
                        } -> {
                            withContext(Dispatchers.Main) { MentalitaetSpieler.stopp() }
                            Ergebnis("Die angehaltene Wiedergabe hat keine Sätze mehr (Reiter gelöscht oder leer) und ist beendet. Sag Frank das und frag, was du vorlesen sollst.", fehler = true)
                        }
                        else -> {
                            mikrofonZuLassen()
                            withContext(Dispatchers.Main) { MentalitaetSpieler.startenNachAntwort(context, m) }
                            Ergebnis("Das Vorlesen läuft direkt nach deiner Antwort an der angehaltenen Stelle weiter. Bestätige nur kurz in einem Satz.")
                        }
                    }
                }
                "stoppen" -> {
                    withContext(Dispatchers.Main) { MentalitaetSpieler.stopp() }
                    Ergebnis(if (sp.laeuft) "Das Vorlesen der mentalen Sätze ist beendet. Bestätige kurz." else "Es lief kein Vorlesen; ein wartender Start ist abgebrochen. Sag Frank das kurz.")
                }
                else -> Ergebnis("Unbekannte aktion. Erlaubt: pausieren, fortsetzen, stoppen.", fehler = true)
            }
        },
    )

    private companion object {
        const val UNVERSTANDEN = Int.MIN_VALUE
        val AKTUELL_WOERTER = setOf("aktuell", "aktueller", "aktueller satz", "dieser", "dieser satz", "diesen satz", "diesen", "der satz", "gerade", "jetzt")
        val WORT_ZAHLEN = mapOf("eins" to 1, "ein" to 1, "einmal" to 1, "zwei" to 2, "zweimal" to 2, "drei" to 3, "dreimal" to 3, "vier" to 4, "viermal" to 4,
            "fuenf" to 5, "fuenfmal" to 5, "sechs" to 6, "sechsmal" to 6, "sieben" to 7, "siebenmal" to 7, "acht" to 8, "achtmal" to 8,
            "neun" to 9, "neunmal" to 9, "zehn" to 10, "zehnmal" to 10, "zwanzig" to 20, "dreissig" to 30)
    }
}
