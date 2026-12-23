package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.cad.CadAnsicht
import de.frank.jarvis.cad.CadAuswertung
import de.frank.jarvis.cad.CadSitzung
import de.frank.jarvis.cad.CadSpeicher
import de.frank.jarvis.cad.Entwurf
import de.frank.jarvis.cad.MassStatus
import de.frank.jarvis.cad.Schaetzart
import de.frank.jarvis.cad.mm
import de.frank.jarvis.cad.pruefen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.Locale

/**
 * Drucker-Skill im Gespräch (früher „CAD Skill“; Text und Sprache): starten mit Fotos oder einer Objektidee, Maße per Buchstabe setzen, Astra antworten,
 * Stand lesen, in der App zeigen. Nur im Gespräch mit Frank und nur auf ausdrücklichen Wunsch; nicht für ChatGPT und Agenten.
 */
class CadSkillFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "cad_skill"
    override val name = "Drucker-Skill"
    override val beschreibung = "Teile für den 3D-Druck: Fotos und Beschreibung im Handy, konstruiert vom CAD Skill im CLI; hier die Maße A, B, C … setzen und den Stand lesen, auf Wunsch ein Entwurf mit Astra im Handy."
    override val hinweise =
        "Drucker-Skill (so heißt der frühere „CAD Skill“ im Handy) nur, wenn Frank ihn nennt (sinngemäß, auch „Druckerskill“, „Drucker Skill“) " +
            "oder ein laufendes Drucker-Skill-Gespräch fortsetzt (Maß mit Buchstabe wie „A ist 42 Millimeter“, Antwort auf Fragen zum Entwurf). " +
            "Nennt Frank den „CAD Skill“, meint er den Skill im CLI am Rechner, nicht dieses Werkzeug. " +
            "Gewöhnliche Fotos oder Fragen nie damit bearbeiten. Geschätzte oder vorgeschlagene Maße nie als gemessen bezeichnen; Rückfragen des Skills an Frank weitergeben."
    override val imPlugin = false
    override val nurImGespraech = true

    override fun stoerung(): String? = null

    private val auth by lazy { de.frank.jarvis.auth.CodexAuthManager(context) }

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "drucker_skill",
            titel = "Drucker-Skill",
            beschreibung = "Jarvis: Drucker-Skill im Handy (früher „CAD Skill“). aktion starten: neuer Entwurf mit Astra im Handy; fotos=true nimmt die Fotos aus diesem Gespräch bzw. der Eingabe " +
                "(„Wir nutzen den Drucker-Skill für diese Fotos“), sonst idee = Franks Beschreibung („Mach mit dem Drucker-Skill einen Entwurf für einen Abstandshalter …“). " +
                "aktion mass: buchstabe, wert, einheit (Standard mm) setzt Franks Wert („A ist 42 Millimeter“, „B auf 3,5 cm“), auch bei einem Modell vom CAD Skill im CLI (gleicht sich mit dessen Seite ab). " +
                "aktion antwort: text an den Konstrukteur (Astra), etwa Antworten auf seine Fragen oder Geometrie-Wünsche. " +
                "aktion vorschlag_uebernehmen: buchstaben, nur wenn Frank Vorschläge oder Schätzungen ausdrücklich übernehmen will („C passt so“, „die Schätzungen stimmen alle“). aktion stand: Maßtabelle, Druckzeit, Fragen, Prüfung. " +
                "aktion in_prusaslicer_oeffnen: öffnet das Teil vom CAD Skill am Rechner in PrusaSlicer, druckt nichts („Öffne den Halter am PC in PrusaSlicer“, „schick das Teil an den Slicer“). " +
                "aktion ergaenzung: text als Ergänzung an den CAD Skill schicken („Sag dem CAD Skill, der Halter soll zwei Zentimeter breiter werden“). " +
                "aktion neu_einlesen: alle Fotos und Beschreibungen des Teils noch einmal schicken, die neue Form ersetzt die alte („Lies den Kammaufsatz komplett neu ein“), optional mit text; beides nur auf Franks ausdrücklichen Wunsch. Sind mehrere Rechner online, fragt das Werkzeug zurück: Frag Frank, an welchen, und ruf mit rechner erneut auf; wähle nie selbst. " +
                "aktion artefakt_oeffnen: öffnet das Artefakt, also die Maß-Seite des CAD Skills zu diesem Teil („Öffne das Artefakt vom Elefanten“). " +
                "aktion oeffnen: Entwurf in der App zeigen (Ansichten, 3D), mit ansicht gleich aus dieser Richtung („Zeig mir den Halter von hinten“, „und jetzt von unten“), mit buchstabe nur dieses eine Maß am Modell („Zeig mir nur Maß F“; alle = wieder alle Maße), " +
                "heranholen=true holt es groß ins Bild, vollbild=true oder false schaltet das Vollbild. Ohne entwurf gilt der aktuelle Entwurf.",
            schema = schema(
                "aktion" to text("starten, mass, antwort, vorschlag_uebernehmen, in_prusaslicer_oeffnen, ergaenzung, neu_einlesen, artefakt_oeffnen, stand oder oeffnen.", listOf("starten", "mass", "antwort", "vorschlag_uebernehmen", "in_prusaslicer_oeffnen", "ergaenzung", "neu_einlesen", "artefakt_oeffnen", "stand", "oeffnen")),
                "fotos" to schalter("Bei starten: true = Fotos aus diesem Gespräch und der Eingabe übernehmen."),
                "idee" to text("Bei starten ohne Fotos: Franks Beschreibung des Objekts, möglichst wörtlich."),
                "name" to text("Optional: kurzer Name des Teils."),
                "buchstabe" to text("Bei mass: der Maßbuchstabe, etwa A. Bei oeffnen: nur dieses Maß am Modell zeigen, oder alle."),
                "wert" to JSONObject().put("type", "number").put("description", "Bei mass: der Zahlenwert."),
                "einheit" to text("Bei mass: mm (Standard), cm, m oder zoll.", listOf("mm", "cm", "m", "zoll")),
                "text" to text("Bei antwort, ergaenzung und neu_einlesen: Franks Antwort oder Wunsch, möglichst wörtlich."),
                "buchstaben" to textListe("Bei vorschlag_uebernehmen: Buchstaben oder [\"alle\"]."),
                "ansicht" to text("Optional bei oeffnen: feste Ansicht des 3D-Modells.", de.frank.jarvis.cad.Raum3D.ANSICHTEN.map { it.first }),
                "heranholen" to schalter("Bei oeffnen mit buchstabe: true = das Maß groß ins Bild holen."),
                "vollbild" to schalter("Bei oeffnen: true = 3D-Modell im Vollbild, false = Vollbild verlassen."),
                "entwurf" to text("Optional: Name eines anderen gespeicherten Entwurfs."),
                "rechner" to text("Nur wenn Frank einen Rechner nennt oder auf die Rückfrage geantwortet hat: mac, windows (HP-Laptop) oder power (Power-PC). Weglassen: Ist nur einer online, geht es dorthin, sonst kommt die Rückfrage.", listOf("mac", "windows", "power")),
                "trotzdem" to schalter("Nur bei neu_einlesen und ergaenzung, wenn Frank nach der Warnung vor einer noch laufenden Sitzung ausdrücklich zustimmt."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            taetigkeit = "arbeitet am Entwurf im Drucker-Skill",
        // Astra nur fürs Entwerfen im Handy; Maße setzen, Stand lesen und Öffnen gehen mit jedem Modell (auch für Teile vom CAD Skill im CLI).
        ) { a -> (if (a.optString("aktion") in ASTRA_AKTIONEN) AstraPflicht.pruefen("Das Entwerfen im Drucker-Skill") else null) ?: ausfuehren(a) },
    )

    private suspend fun ausfuehren(a: JSONObject): Ergebnis = withContext(Dispatchers.IO) {
        when (a.optString("aktion")) {
            "starten" -> starten(a)
            "mass" -> mitEntwurf(a) { masseSetzen(it, a) }
            "antwort" -> mitEntwurf(a) { e ->
                val t = a.optString("text").trim()
                if (t.isEmpty()) Ergebnis("Bitte den Text für den Konstrukteur angeben.", fehler = true) else auswerten(e, t)
            }
            "vorschlag_uebernehmen" -> mitEntwurf(a) { vorschlaege(it, a) }
            "artefakt_oeffnen" -> mitEntwurf(a) { e ->
                if (e.artefakt.isEmpty()) Ergebnis("Zu „${e.name}“ liegt noch kein Artefakt auf dem Server.", fehler = true)
                else withContext(Dispatchers.Main) { if (de.frank.jarvis.ui.ArtefaktSeite.oeffnen(context, e.artefakt)) Ergebnis("Das Artefakt von „${e.name}“ ist geöffnet.", keineAenderung = true) else Ergebnis("Das Artefakt ließ sich nicht öffnen.", fehler = true) }
            }
            "ergaenzung", "neu_einlesen" -> mitEntwurf(a) { DruckerFaehigkeit.abschicken(context, it, a.optString("text"), neu = a.optString("aktion") == "neu_einlesen", trotzdem = a.optBoolean("trotzdem"), rechner = a.optString("rechner")) }
            "in_prusaslicer_oeffnen" -> mitEntwurf(a) { e ->
                if (e.modell == null || e.bauplan != null) return@mitEntwurf Ergebnis("Zu „${e.name}“ gibt es noch kein Modell vom CAD Skill, das PrusaSlicer öffnen könnte.", fehler = true)
                CadSpeicher.inPrusaSlicerOeffnen(context, e.id)
                val laeuft = de.frank.jarvis.cad.DruckerKontakt.laeuft(e.id)
                Ergebnis("Der Wunsch für „${e.name}“ ist vermerkt. " + if (laeuft) "Der CAD Skill am Rechner öffnet PrusaSlicer innerhalb einer Minute; gedruckt wird nichts."
                    else "Der CAD Skill am Rechner meldet sich gerade nicht: Der Rechner muss an sein und die Maß-Seite dieses Teils gestartet.")
            }
            "oeffnen" -> mitEntwurf(a) { e ->
                val ansicht = a.optString("ansicht").trim().takeIf { w -> de.frank.jarvis.cad.Raum3D.ANSICHTEN.any { it.first == w } }
                val wunsch = a.optString("buchstabe").trim()
                if (wunsch.isEmpty() && a.optBoolean("heranholen")) return@mitEntwurf Ergebnis("Welches Maß soll groß ins Bild? Bitte den Buchstaben angeben.", fehler = true)
                val mass = when {
                    wunsch.isEmpty() -> null
                    wunsch.equals("alle", ignoreCase = true) -> ""
                    else -> e.masse.firstOrNull { it.buchstabe.equals(wunsch, ignoreCase = true) }?.buchstabe
                        ?: return@mitEntwurf Ergebnis("Ein Maß „$wunsch“ gibt es bei „${e.name}“ nicht. Vorhanden: " + e.masse.joinToString { it.buchstabe }.ifEmpty { "keine" }, fehler = true)
                }
                // Allein am 3D-Modell steht ein Maß nur beim Modell vom CAD Skill, und nur wenn es dort eine Linie hat.
                val allein = !mass.isNullOrEmpty() && e.bauplan == null && e.modell?.linien?.any { it.buchstabe == mass } == true
                withContext(Dispatchers.Main) {
                    CadAnsicht.offen = true; CadAnsicht.entwurfId = e.id; CadAnsicht.ansicht = ansicht
                    CadAnsicht.mass = mass
                    CadAnsicht.heranholen = if (allein && a.optBoolean("heranholen")) e.id to mass!! else null
                    CadAnsicht.vollbild = if (a.has("vollbild")) a.optBoolean("vollbild") else null
                }
                Ergebnis("Der Entwurf „${e.name}“ ist in Jarvis geöffnet (Ansichten, Maße, 3D-Vorschau, Übergabe)." + when {
                    allein -> " Am Modell steht nur Maß $mass."
                    !mass.isNullOrEmpty() -> " Maß $mass ist ausgewählt, lässt sich am 3D-Modell aber nicht allein zeigen (keine eigene Linie vom CAD Skill)."
                    else -> ""
                }, keineAenderung = true)
            }
            else -> mitEntwurf(a) { Ergebnis(zusammenfassung(it), keineAenderung = true) }
        }
    }

    private suspend fun mitEntwurf(a: JSONObject, arbeit: suspend (Entwurf) -> Ergebnis): Ergebnis {
        val gesucht = a.optString("entwurf").trim()
        val alle = if (gesucht.isEmpty()) emptyList() else CadSpeicher.alle(context)
        // Der genaue Name geht vor: „Halter“ meint nie den neueren „Kabelhalter“. Passen mehrere, wird nur beim Ansehen das neueste genommen, sonst gefragt.
        val treffer = alle.filter { it.name.trim().equals(gesucht, ignoreCase = true) }.ifEmpty { alle.filter { it.name.contains(gesucht, ignoreCase = true) } }
        if (treffer.size > 1 && a.optString("aktion") !in listOf("stand", "oeffnen", "artefakt_oeffnen"))
            return Ergebnis("Mehrere Teile passen zu „$gesucht“: " + treffer.take(8).joinToString { "„${it.name}“ (${de.frank.jarvis.cad.DruckerAbgleich.standText(it)})" } + ". Frag Frank, welches er meint. Nichts ist geändert.", fehler = true, keineAenderung = true)
        val e = if (gesucht.isNotEmpty()) treffer.firstOrNull()
            ?: return Ergebnis("Einen Entwurf „$gesucht“ gibt es nicht. Vorhanden: " + CadSpeicher.alle(context).take(8).joinToString { "„${it.name}“" }.ifEmpty { "keiner" }, fehler = true)
        else CadSitzung.aktuell(context)?.let { CadSpeicher.laden(context, it) }
            ?: return Ergebnis("Es gibt noch keinen aktuellen Entwurf im Drucker-Skill. Starte ihn mit Fotos oder einer Objektidee (aktion starten).", fehler = true)
        CadSitzung.setzeAktuell(context, e.id)
        return arbeit(e)
    }

    private suspend fun starten(a: JSONObject): Ergebnis {
        val idee = a.optString("idee").trim()
        val mitFotos = a.optBoolean("fotos")
        val offen = if (mitFotos) CadSitzung.offeneBilder() else emptyList()
        val quellen = if (mitFotos) (CadSitzung.bilderImGespraech() + offen).distinctBy { it.path } else emptyList()
        if (mitFotos && quellen.isEmpty() && idee.isEmpty())
            return Ergebnis("In diesem Gespräch und in der Eingabe liegen keine Fotos. Frank soll Fotos anhängen (Kamera oder Galerie) oder die Objektidee beschreiben.", fehler = true)
        if (!mitFotos && idee.isEmpty()) return Ergebnis("Bitte Fotos (fotos=true) oder eine Objektidee (idee) angeben.", fehler = true)
        var e = CadSpeicher.neu(context)
        val namen = quellen.mapNotNull { f -> CadSpeicher.fotoUebernehmen(context, e.id, android.net.Uri.fromFile(f)) }
        if (offen.isNotEmpty()) withContext(Dispatchers.Main) { CadSitzung.offeneEntfernen(offen) }
        e = e.copy(
            name = a.optString("name").trim().take(60).ifEmpty { e.name },
            fotos = namen, ausIdee = namen.isEmpty(), idee = idee,
        )
        CadSpeicher.speichern(context, e)
        CadSitzung.setzeAktuell(context, e.id)
        CadAuswertung.geaendert()
        de.frank.jarvis.observability.Logbuch.aktion("Drucker-Skill", "im Gespräch gestartet, ${namen.size} Foto(s)" + if (namen.isEmpty()) ", aus Objektidee" else "")
        return auswerten(e, idee)
    }

    private suspend fun auswerten(e: Entwurf, nachricht: String): Ergebnis {
        // Ein Teil mit Modell vom CAD Skill bearbeitet nur dieser weiter: Astra würde Modell und Maße durch einen eigenen Bauplan ersetzen.
        if (e.modell != null && e.bauplan == null) return Ergebnis("„${e.name}“ bearbeitet der CAD Skill im CLI. Änderungen gehen dorthin: " +
            "Nimm aktion ergaenzung mit Franks Text. Hier ist nichts geändert.", fehler = true, keineAenderung = true)
        if (e.fotos.isEmpty() && e.idee.isBlank() && nachricht.isBlank()) return Ergebnis("Der Entwurf hat weder Fotos noch eine Beschreibung.", fehler = true)
        val lauf = withContext(Dispatchers.Main) { CadAuswertung.starten(context, auth, e.id, nachricht) }
        val erg = withTimeoutOrNull(100_000) { lauf.await() }
            ?: return Ergebnis("Der Konstrukteur (GPT-6.3 Astra) arbeitet noch an „${e.name}“. Das Ergebnis kommt in den Entwurf; frag gleich mit aktion stand nach.")
        return erg.fold(
            { Ergebnis(zusammenfassung(it)) },
            { Ergebnis(it.message ?: "Auswertung fehlgeschlagen.", fehler = true, ursache = it) },
        )
    }

    private fun masseSetzen(e: Entwurf, a: JSONObject): Ergebnis {
        val b = a.optString("buchstabe").trim().uppercase(Locale.ROOT)
        val m = e.mass(b) ?: return Ergebnis("Im Entwurf „${e.name}“ gibt es kein Maß $b. Vorhanden: " + e.masse.joinToString { it.buchstabe + " (" + it.name + ")" }, fehler = true)
        if (m.berechnet) return Ergebnis("$b (${m.name}) wird vom CAD Skill berechnet (${m.grund.ifBlank { "abgeleitet" }}) und lässt sich hier nicht setzen.", fehler = true)
        val roh = a.optDouble("wert")
        if (roh.isNaN() || roh <= 0) return Ergebnis("Bitte einen Wert größer als 0 angeben.", fehler = true)
        val faktor = when (a.optString("einheit").lowercase(Locale.ROOT)) { "cm" -> 10.0; "m" -> 1000.0; "zoll", "inch", "in" -> 25.4; else -> 1.0 }
        val wert = roh * faktor
        val neu = CadSpeicher.aendern(context, e.id) { it.mitWert(b, wert).copy(geaendert = System.currentTimeMillis()) } ?: return Ergebnis("Den Entwurf gibt es nicht mehr.", fehler = true)
        CadAuswertung.geaendert()
        return Ergebnis("$b (${m.name}) = ${mm(wert)} mm übernommen" + (m.wert?.let { " (vorher ${mm(it)} mm)" } ?: "") + ". Maßtabelle, Ansichten und 3D-Vorschau sind aktualisiert.\n\n" + zusammenfassung(neu))
    }

    private fun vorschlaege(e: Entwurf, a: JSONObject): Ergebnis {
        val liste = (0 until (a.optJSONArray("buchstaben")?.length() ?: 0)).map { a.optJSONArray("buchstaben")!!.optString(it).trim().uppercase(Locale.ROOT) }
        val alle = liste.isEmpty() || "ALLE" in liste
        val (neu, betroffen) = CadSpeicher.schaetzungUebernehmen(context, e.id, if (alle) null else liste.toSet()) ?: return Ergebnis("Den Entwurf gibt es nicht mehr.", fehler = true)
        if (betroffen.isEmpty()) return Ergebnis("Es gibt keine offenen Vorschläge oder Schätzungen zu übernehmen.", keineAenderung = true)
        return Ergebnis("Als festgelegt übernommen (nicht gemessen): " + betroffen.joinToString { "${it.buchstabe} = ${mm(it.schaetzung!!)} mm" } + ".\n\n" + zusammenfassung(neu))
    }

    private companion object {
        val ASTRA_AKTIONEN = setOf("starten", "antwort")
    }

    /** Stand für das Modell: Maße mit Status (nie geschätzt als gemessen), Fragen, Prüfung. */
    private fun zusammenfassung(e: Entwurf): String {
        val p = pruefen(e)
        val b = StringBuilder()
        b.append("Drucker-Skill – Entwurf „").append(e.name).append("“ (").append(if (e.ausIdee) "aus Objektidee, Werte sind Vorschläge bis Frank sie festlegt" else "aus ${e.fotos.size} Foto(s)").append(")")
        e.versionen.lastOrNull()?.let { b.append(", Version ").append(it.nr) }
        b.append(".\n")
        if (e.erkannt.isNotBlank()) b.append(e.erkannt).append('\n')
        if (e.nichtAbbildbar.isNotBlank()) b.append("Nicht abbildbar: ").append(e.nichtAbbildbar).append('\n')
        e.modell?.let { m ->
            b.append("3D-Modell vom CAD Skill im CLI liegt vor").append(if (m.hinweis.isNotBlank()) ": " + m.hinweis else ".").append('\n')
            if (m.druck.isNotEmpty()) b.append("Druck: ").append(m.druck.joinToString("; ") { it.first + " " + it.second }).append('\n')
        }
        e.oeffnen?.takeIf { System.currentTimeMillis() - it.gewuenscht < 3_600_000 }?.let { b.append("In PrusaSlicer öffnen: ").append(if (it.offen) "gewünscht, der Rechner hat noch nicht geantwortet" else it.meldung).append('\n') }
        if (e.bauplan == null && e.modell == null && e.sendungen.isNotEmpty()) b.append("An den CAD Skill im CLI abgeschickt; das Modell ist noch nicht zurück.\n")
        if (e.bauplan != null || e.modell != null) {
            b.append("Maße (mm):\n")
            e.masse.filter { it.buchstabe in e.benutzt }.forEach { m ->
                b.append("- ").append(m.buchstabe).append(" ").append(m.name).append(": ")
                when (m.status) {
                    MassStatus.GEMESSEN -> b.append(mm(m.wert!!)).append(" ").append(m.einheit).append(", ").append(if (m.berechnet) "berechnet" else e.wertWort(m))
                    MassStatus.GESCHAETZT -> b.append("≈ ").append(mm(m.schaetzung!!)).append(" mm, ")
                        .append(if (m.schaetzart == Schaetzart.VORSCHLAG) "nur Vorschlag" else "nur geschätzt").append(", NICHT gemessen")
                    MassStatus.FEHLT -> b.append("offen")
                }
                if (m.messhinweis.isNotBlank()) b.append(" (").append(m.messhinweis).append(")")
                b.append('\n')
            }
        }
        if (e.fragen.isNotEmpty()) { b.append("Offene Fragen des Konstrukteurs an Frank:\n"); e.fragen.forEach { b.append("- ").append(it.text).append('\n') } }
        if (e.annahmen.isNotEmpty()) b.append("Annahmen: ").append(e.annahmen.joinToString("; ")).append('\n')
        p.widersprueche.forEach { b.append("Widerspruch: ").append(it.text).append('\n') }
        when {
            e.bauplan == null -> Unit
            p.exportbereit -> b.append("Alle Maße stehen fest; STEP, 3MF und STL sind in der App unter Übergabe und Export erhältlich.\n")
            else -> b.append("Noch nicht festgelegt: ").append(p.ungemessen.joinToString(", ")).append(". CAD-Dateien gibt es erst danach.\n")
        }
        b.append("Ansichten und 3D-Vorschau zeigt Jarvis in der App (aktion oeffnen).")
        return b.toString()
    }
}
