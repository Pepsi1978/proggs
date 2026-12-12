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
 * CAD Skill im Gespräch (Text und Sprache): starten mit Fotos oder einer Objektidee, Maße per Buchstabe setzen, Astra antworten,
 * Stand lesen, in der App zeigen. Nur im Gespräch mit Frank und nur auf ausdrücklichen Wunsch; nicht für ChatGPT und Agenten.
 */
class CadSkillFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "cad_skill"
    override val name = "CAD Skill"
    override val beschreibung = "Einfache Teile konstruieren: aus Fotos oder einer Idee ein bemaßter Entwurf mit Buchstaben-Maßen, 3D-Vorschau, STEP und Druckdatei."
    override val hinweise =
        "CAD Skill nur, wenn Frank ihn nennt (sinngemäß, auch „CAD-Skill“, von der Spracherkennung oft „Cat Skill“, „Kat Skill“, „Kett Skill“) " +
            "oder ein laufendes CAD-Skill-Gespräch fortsetzt (Maß mit Buchstabe wie „A ist 42 Millimeter“, Antwort auf Fragen zum Entwurf). " +
            "Gewöhnliche Fotos oder Fragen nie damit bearbeiten. Geschätzte oder vorgeschlagene Maße nie als gemessen bezeichnen; Rückfragen des Skills an Frank weitergeben."
    override val imPlugin = false
    override val nurImGespraech = true

    override fun stoerung(): String? = null

    private val auth by lazy { de.frank.jarvis.auth.CodexAuthManager(context) }

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "cad_skill",
            titel = "CAD Skill",
            beschreibung = "Jarvis: CAD Skill. aktion starten: neuer Entwurf; fotos=true nimmt die Fotos aus diesem Gespräch bzw. der Eingabe " +
                "(„Wir nutzen den CAD Skill für diese Fotos“), sonst idee = Franks Beschreibung („Mach mit dem CAD Skill einen Entwurf für einen Abstandshalter …“). " +
                "aktion mass: buchstabe, wert, einheit (Standard mm) setzt Franks Wert („A ist 42 Millimeter“, „B auf 3,5 cm“). " +
                "aktion antwort: text an den Konstrukteur (Astra), etwa Antworten auf seine Fragen oder Geometrie-Wünsche. " +
                "aktion vorschlag_uebernehmen: buchstaben, nur wenn Frank Vorschläge ausdrücklich übernehmen will. aktion stand: Maßtabelle, Fragen, Prüfung. " +
                "aktion oeffnen: Entwurf in der App zeigen (Ansichten, 3D). Ohne entwurf gilt der aktuelle Entwurf.",
            schema = schema(
                "aktion" to text("starten, mass, antwort, vorschlag_uebernehmen, stand oder oeffnen.", listOf("starten", "mass", "antwort", "vorschlag_uebernehmen", "stand", "oeffnen")),
                "fotos" to schalter("Bei starten: true = Fotos aus diesem Gespräch und der Eingabe übernehmen."),
                "idee" to text("Bei starten ohne Fotos: Franks Beschreibung des Objekts, möglichst wörtlich."),
                "name" to text("Optional: kurzer Name des Teils."),
                "buchstabe" to text("Bei mass: der Maßbuchstabe, etwa A."),
                "wert" to JSONObject().put("type", "number").put("description", "Bei mass: der Zahlenwert."),
                "einheit" to text("Bei mass: mm (Standard), cm, m oder zoll.", listOf("mm", "cm", "m", "zoll")),
                "text" to text("Bei antwort: Franks Antwort oder Wunsch, möglichst wörtlich."),
                "buchstaben" to textListe("Bei vorschlag_uebernehmen: Buchstaben oder [\"alle\"]."),
                "entwurf" to text("Optional: Name eines anderen gespeicherten Entwurfs."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
            taetigkeit = "arbeitet am CAD-Entwurf",
        ) { a -> AstraPflicht.pruefen("Der CAD Skill") ?: ausfuehren(a) },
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
            "oeffnen" -> mitEntwurf(a) { e ->
                withContext(Dispatchers.Main) { CadAnsicht.offen = true; CadAnsicht.entwurfId = e.id }
                Ergebnis("Der Entwurf „${e.name}“ ist in Jarvis geöffnet (Ansichten, Maße, 3D-Vorschau, Übergabe).", keineAenderung = true)
            }
            else -> mitEntwurf(a) { Ergebnis(zusammenfassung(it), keineAenderung = true) }
        }
    }

    private suspend fun mitEntwurf(a: JSONObject, arbeit: suspend (Entwurf) -> Ergebnis): Ergebnis {
        val gesucht = a.optString("entwurf").trim()
        val e = if (gesucht.isNotEmpty()) CadSpeicher.alle(context).firstOrNull { it.name.contains(gesucht, ignoreCase = true) }
            ?: return Ergebnis("Einen Entwurf „$gesucht“ gibt es nicht. Vorhanden: " + CadSpeicher.alle(context).take(8).joinToString { "„${it.name}“" }.ifEmpty { "keiner" }, fehler = true)
        else CadSitzung.aktuell(context)?.let { CadSpeicher.laden(context, it) }
            ?: return Ergebnis("Es gibt noch keinen aktuellen CAD-Entwurf. Starte ihn mit Fotos oder einer Objektidee (aktion starten).", fehler = true)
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
        de.frank.jarvis.observability.Logbuch.aktion("CAD Skill", "im Gespräch gestartet, ${namen.size} Foto(s)" + if (namen.isEmpty()) ", aus Objektidee" else "")
        return auswerten(e, idee)
    }

    private suspend fun auswerten(e: Entwurf, nachricht: String): Ergebnis {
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
        val roh = a.optDouble("wert")
        if (roh.isNaN() || roh <= 0) return Ergebnis("Bitte einen Wert größer als 0 angeben.", fehler = true)
        val faktor = when (a.optString("einheit").lowercase(Locale.ROOT)) { "cm" -> 10.0; "m" -> 1000.0; "zoll", "inch", "in" -> 25.4; else -> 1.0 }
        val wert = roh * faktor
        val neu = e.copy(masse = e.masse.map { if (it.buchstabe == b) it.copy(wert = wert) else it }, geaendert = System.currentTimeMillis())
        CadSpeicher.speichern(context, neu)
        CadAuswertung.geaendert()
        return Ergebnis("$b (${m.name}) = ${mm(wert)} mm übernommen" + (m.wert?.let { " (vorher ${mm(it)} mm)" } ?: "") + ". Maßtabelle, Ansichten und 3D-Vorschau sind aktualisiert.\n\n" + zusammenfassung(neu))
    }

    private fun vorschlaege(e: Entwurf, a: JSONObject): Ergebnis {
        val liste = (0 until (a.optJSONArray("buchstaben")?.length() ?: 0)).map { a.optJSONArray("buchstaben")!!.optString(it).trim().uppercase(Locale.ROOT) }
        val alle = liste.isEmpty() || "ALLE" in liste
        val betroffen = e.masse.filter { it.wert == null && it.schaetzung != null && (alle || it.buchstabe in liste) }
        if (betroffen.isEmpty()) return Ergebnis("Es gibt keine offenen Vorschläge oder Schätzungen zu übernehmen.", keineAenderung = true)
        val neu = e.copy(masse = e.masse.map { m -> if (m in betroffen) m.copy(wert = m.schaetzung, festgelegt = true) else m }, geaendert = System.currentTimeMillis())
        CadSpeicher.speichern(context, neu)
        CadAuswertung.geaendert()
        return Ergebnis("Als festgelegt übernommen (nicht gemessen): " + betroffen.joinToString { "${it.buchstabe} = ${mm(it.schaetzung!!)} mm" } + ".\n\n" + zusammenfassung(neu))
    }

    /** Stand für das Modell: Maße mit Status (nie geschätzt als gemessen), Fragen, Prüfung. */
    private fun zusammenfassung(e: Entwurf): String {
        val p = pruefen(e)
        val b = StringBuilder()
        b.append("CAD Skill – Entwurf „").append(e.name).append("“ (").append(if (e.ausIdee) "aus Objektidee, Werte sind Vorschläge bis Frank sie festlegt" else "aus ${e.fotos.size} Foto(s)").append(")")
        e.versionen.lastOrNull()?.let { b.append(", Version ").append(it.nr) }
        b.append(".\n")
        if (e.erkannt.isNotBlank()) b.append(e.erkannt).append('\n')
        if (e.nichtAbbildbar.isNotBlank()) b.append("Nicht abbildbar: ").append(e.nichtAbbildbar).append('\n')
        if (e.bauplan != null) {
            b.append("Maße (mm):\n")
            e.masse.filter { it.buchstabe in e.benutzt }.forEach { m ->
                b.append("- ").append(m.buchstabe).append(" ").append(m.name).append(": ")
                when (m.status) {
                    MassStatus.GEMESSEN -> b.append(mm(m.wert!!)).append(" mm, ").append(e.wertWort(m))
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
