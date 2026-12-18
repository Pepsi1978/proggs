package de.frank.jarvis.cad

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

/**
 * Anweisung an GPT-6.3 Astra und Übernahme seiner Antwort. Astra schlägt nur vor (Bauplan, Maßliste, Schätzungen, Fragen);
 * Franks Messwerte und die vergebenen Buchstaben bleiben in der App verbindlich.
 */
object CadAstra {

    const val ANWEISUNG = """Du bist der Konstruktions-Assistent im Jarvis-Plugin „CAD Skill“. Entweder fotografiert Frank ein einfaches Haushaltsteil (etwa eine Abdeckkappe, einen Abstandshalter, eine Hülse, eine Lochplatte) aus mehreren Blickwinkeln – dann werte ALLE Fotos gemeinsam aus –, oder er beschreibt nur eine Objektidee ohne Foto – dann entwirfst du das Teil aus seiner Beschreibung. Beschreibe das Teil als parametrischen Bauplan aus genau einer der drei Familien:

1. "drehteil": rotationssymmetrisch um eine senkrechte Achse. "stufen" = Außenabschnitte von unten nach oben, je {"d": Durchmesser, "h": Höhe}. "bohrung_unten" = Bohrungsstufen von der Unterseite nach innen, je {"d", "t" (Tiefe dieser Stufe)}; "t": "durch" nur als einzige/letzte Bohrung von unten, wenn sie durch das ganze Teil geht. "bohrung_oben" = dasselbe von der Oberseite. Kappe = Bohrung von unten, deren Tiefe kleiner als die Höhe ist.
2. "platte": quaderförmig mit "l" (Länge, x), "b" (Breite, y), "h" (Höhe, z) und senkrechten Durchgangslöchern "loecher" je {"d", "x", "y"}; x/y = Lochmitte ab linker bzw. vorderer Kante oder "mitte".
3. "freiform": runde, organische oder asymmetrische Außenform ohne gerade Kanten (Computermaus, Griff, Knauf, Spielfigur). Die Form wird aus drei Silhouetten rekonstruiert: "l", "b", "h" = Buchstaben für Gesamtlänge (x), Gesamtbreite (y) und Gesamthöhe (z), die Frank mit dem Messschieber misst; "umriss" = Umriss genau von oben als geschlossener Punktzug [[x, y], …] gegen den Uhrzeigersinn (16–40 Punkte, relativ 0–1 oder mm; wird auf l × b skaliert; vom Mittelpunkt aus ohne tiefe Einbuchtungen); "seite" = Oberkante genau von der Seite [[x, z], …] von x = 0 bis 1 (12–30 Punkte, z relativ, höchster Punkt = h); "front" = Oberkante genau von vorn [[y, z], …] von y = 0 bis 1. Der Boden ist eben (Auflagefläche). Die Konturen sind immer Schätzungen aus den Fotos; nur l, b, h werden gemessen. Gib für l, b, h trotzdem eine "schaetzung" aus den Fotos ("art": "foto"), damit die Vorschau die richtigen Proportionen hat; verbindlich werden erst Franks Messwerte. Fehlt eine Ansicht genau von oben, von der Seite oder von vorn, frage gezielt nach diesem Foto ("art": "foto"); fehlen l, b, h, frage nach dem Messwert ("art": "mass"). Hohlräume, Tasten, Rad, Kabel, Gravuren nicht modellieren, sondern in "annahmen" nennen.

Jedes Maß im Bauplan ist ein Buchstabe, der in "masse" erklärt wird. Keine Zahlen im Bauplan.

Regeln:
- Bereits vorhandene Buchstaben behalten ihre Bedeutung: dasselbe Maß bekommt wieder denselben Buchstaben. Neue Maße bekommen nur die Buchstaben, die dir als frei genannt werden, in dieser Reihenfolge.
- Gemessene oder festgelegte Werte (MESSWERT, FESTGELEGT) sind verbindlich: nie ändern, nie anzweifeln ohne Grund. Passt ein Foto deutlich nicht dazu, stelle eine Frage.
- Ohne Fotos (Objektidee): Jede Zahl ist ein Vorschlag, "art": "vorschlag"; nichts davon ist gemessen. Frage gezielt nach den Maßen, die für den Zweck entscheiden (etwa Schraubendurchmesser, Abstand, Wandstärke), und nach offenen geometrischen Details. Halte den Entwurf einfach und druckbar.
- "schaetzung" in mm nur, wenn du sie aus den Fotos ableiten kannst (Bezugsgröße wie Lineal, Münze, Hand, bekannte Gewinde oder Verhältnisse zu bekannten Maßen); dann "art": "foto". Ist ein Detail verdeckt oder nicht sichtbar und du nimmst etwas an, "art": "annahme" und die Annahme zusätzlich in "annahmen" nennen. Ohne jede Grundlage "schaetzung": null, "art": "unbekannt".
- Erfinde keine verdeckte Geometrie. Ist unklar, ob etwas existiert (Bohrung durchgehend? Innenstufe? Boden geschlossen?), frage gezielt nach einem bestimmten weiteren Foto oder Maß ("fragen", "art": "foto" oder "mass").
- "messhinweis": in einem kurzen Satz, zwischen welchen zwei Punkten oder Kanten Frank mit welchem Werkzeug misst (Messschieber außen/innen/Tiefe).
- Fasen, Rundungen, Gewinde, Rippen, Schriften: nicht modellieren, aber in "annahmen" erwähnen, dass sie weggelassen sind.
- Runde, organische oder asymmetrische Formen sind KEIN Grund zur Ablehnung: dafür gibt es "freiform". "nicht_abbildbar" (mit Grund und "bauplan": null) nur, wenn das Teil aus mehreren beweglichen Teilen besteht, wesentlich hohl oder durchbrochen ist, sich von oben gesehen stark einbuchtet oder auf den Fotos nicht zu erkennen ist. Versprich nie eine exakte Rekonstruktion.

Antworte ausschließlich mit einem JSON-Objekt, ohne Erklärtext davor oder danach:
{"name": "kurzer Teilename", "erkannt": "1–3 Sätze, was du auf den Fotos siehst", "bauplan": {…} oder null,
 "masse": [{"buchstabe": "A", "name": "Außendurchmesser", "messhinweis": "…", "schaetzung": 24.0, "art": "foto"}],
 "annahmen": ["…"], "fragen": [{"text": "…", "art": "foto|mass|info"}], "nicht_abbildbar": ""}"""

    /** Die Nutzerzeile für Astra: aktueller Stand, freie Buchstaben, Franks Nachricht. */
    fun anfrage(e: Entwurf, nachricht: String): String {
        val b = StringBuilder()
        b.append("Anzahl Fotos: ").append(e.fotos.size).append(".\n")
        if (e.fotos.isEmpty()) b.append("Keine Fotos: Entwurf aus Franks Objektidee, alle Zahlen sind Vorschläge.\n")
        if (e.idee.isNotBlank()) b.append("Franks Objektidee: ").append(e.idee).append('\n')
        if (e.bauplan != null) b.append("Bisheriger Bauplan: ").append(e.bauplan.json()).append('\n')
        if (e.masse.isNotEmpty()) {
            b.append("Bisherige Maße:\n")
            e.masse.forEach { m ->
                b.append("- ").append(m.buchstabe).append(": ").append(m.name)
                when {
                    m.wert != null -> b.append(if (e.wertWort(m) == "festgelegt") " = FESTGELEGT " else " = MESSWERT ").append(CadDateien.zahl(m.wert)).append(" mm (verbindlich)")
                    m.schaetzung != null -> b.append(" ≈ ").append(CadDateien.zahl(m.schaetzung)).append(" mm (Schätzung, ").append(m.schaetzart.kennung).append(")")
                    else -> b.append(" (offen)")
                }
                b.append('\n')
            }
        }
        val vergeben = e.vergeben + e.masse.map { it.buchstabe }
        b.append("Freie Buchstaben für neue Maße, in dieser Reihenfolge: ").append(freieBuchstaben(vergeben, 8).joinToString(", ")).append('\n')
        val verlauf = e.verlauf.takeLast(8)
        if (verlauf.isNotEmpty()) {
            b.append("Bisheriger Austausch:\n")
            verlauf.forEach { b.append(if (it.rolle == "frank") "Frank: " else "Du: ").append(it.text.take(600)).append('\n') }
        }
        if (nachricht.isNotBlank()) b.append("Franks neue Nachricht: ").append(nachricht.trim()).append('\n')
        return b.toString()
    }

    fun freieBuchstaben(vergeben: Set<String>, anzahl: Int): List<String> {
        val v = vergeben.toMutableSet()
        return List(anzahl) { naechsterBuchstabe(v).also { v += it } }
    }

    /** [planNeu]: Astras Bauplan wurde übernommen (nur dann entsteht eine neue Version). */
    class Ergebnis(val entwurf: Entwurf, val hinweise: List<String>, val planNeu: Boolean = false)

    /**
     * Übernimmt Astras Antwort in den Entwurf. Messwerte bleiben, vergebene Buchstaben behalten ihre Bedeutung; Buchstaben eines
     * früher entfernten Maßes werden auf einen freien umgelegt. Ein ungültiger Bauplan ändert die Geometrie nicht.
     */
    fun uebernehmen(alt: Entwurf, antwort: String, jetzt: Long = System.currentTimeMillis()): Ergebnis {
        val hinweise = mutableListOf<String>()
        val o = runCatching {
            val a = antwort.indexOf('{'); val z = antwort.lastIndexOf('}')
            JSONObject(antwort.substring(a, z + 1))
        }.getOrElse { throw IllegalArgumentException("Astra hat kein lesbares Ergebnis geliefert.") }

        val vergebenVorher = alt.vergeben + alt.masse.map { it.buchstabe }
        val aktiv = alt.masse.map { it.buchstabe }.toSet()
        // Buchstaben, die früher vergeben, jetzt aber nicht mehr in der Liste sind, dürfen nichts Neues bezeichnen.
        val umlegen = HashMap<String, String>()
        val rohMasse = (o.optJSONArray("masse") ?: JSONArray()).objekte()
        // Erst alle Buchstaben, die Astra gültig selbst nutzt, als belegt merken: Ein umgelegter Buchstabe darf mit keinem davon kollidieren.
        val belegt = (vergebenVorher + rohMasse.map { it.optString("buchstabe").trim().uppercase() }
            .filter { it.isNotEmpty() && !(it in vergebenVorher && it !in aktiv) }).toMutableSet()
        val neueMasse = rohMasse.map { m ->
            var b = m.optString("buchstabe").trim().uppercase()
            if (b.isEmpty() || (b in vergebenVorher && b !in aktiv)) {
                val neu = naechsterBuchstabe(belegt); belegt += neu
                if (b.isNotEmpty()) umlegen[b] = neu
                b = neu
            } else belegt += b
            // Ohne Fotos gibt es nichts zu schätzen: Jede Zahl bleibt ein Vorschlag.
            val art = if (alt.fotos.isEmpty()) Schaetzart.VORSCHLAG else Schaetzart.aus(m.optString("art"))
            Mass(b, m.optString("name").ifBlank { "Maß $b" }, m.optString("messhinweis"), null, m.zahl("schaetzung"), art)
        }.distinctBy { it.buchstabe }

        val planRoh = o.optJSONObject("bauplan")
        var plan = alt.bauplan
        var planNeu = false
        if (planRoh != null) {
            runCatching { Bauplan.aus(JSONObject(umgelegt(planRoh.toString(), umlegen))) }
                .onSuccess { neu ->
                    val fehlen = neu.buchstaben().filter { b -> neueMasse.none { it.buchstabe == b } && alt.mass(b) == null }
                    if (fehlen.isEmpty()) { plan = neu; planNeu = true } else hinweise += "Astras Bauplan nutzt ${fehlen.joinToString()} ohne Erklärung; die Geometrie bleibt unverändert."
                }
                .onFailure { hinweise += "Astras Bauplan war unvollständig (${it.message}); die Geometrie bleibt unverändert." }
        }

        // Ohne übernommenen Bauplan bleiben die Maße zum bisherigen Bauplan: Astras neue Bedeutungen passen nicht dazu.
        val masseBleiben = !planNeu && alt.bauplan != null
        if (masseBleiben && neueMasse.isNotEmpty()) hinweise += "Maße und Ansichten bleiben beim bisherigen Bauplan; bitte die Frage beantworten oder erneut auswerten."
        // Zusammenführen: Messwerte bleiben, Bedeutung und Schätzung kommen von Astra.
        val masse = mutableListOf<Mass>()
        val benutzt = plan?.buchstaben().orEmpty()
        if (masseBleiben) masse += alt.masse else neueMasse.forEach { n ->
            val a = alt.mass(n.buchstabe)
            masse += n.copy(wert = a?.wert, festgelegt = a?.festgelegt ?: false, zeit = a?.zeit ?: 0, name = n.name.ifBlank { a?.name.orEmpty() }, messhinweis = n.messhinweis.ifBlank { a?.messhinweis.orEmpty() })
            if (a?.wert != null && n.schaetzung != null) {
                val abw = abs(a.wert - n.schaetzung)
                if (abw > 2.0 && abw > 0.25 * max(a.wert, n.schaetzung))
                    hinweise += "${n.buchstabe}: gemessen ${mm(a.wert)} mm, auf den Fotos eher ${mm(n.schaetzung)} mm. Bitte nachmessen oder bestätigen."
            }
        }
        // Gemessene Maße, die Astra nicht mehr nennt, gehen nicht verloren; ungemessene ohne Verwendung fallen weg.
        alt.masse.filter { a -> masse.none { it.buchstabe == a.buchstabe } && (a.wert != null || a.buchstabe in benutzt) }.forEach { masse += it }

        val fragen = (o.optJSONArray("fragen") ?: JSONArray()).objekte().mapNotNull { f ->
            f.optString("text").takeIf { it.isNotBlank() }?.let { AstraFrage(it, f.optString("art", "info")) }
        } + hinweise.map { AstraFrage(it, "mass") }
        val name = o.optString("name").takeIf { it.isNotBlank() && (alt.name == "Neues Teil" || alt.name.isBlank()) } ?: alt.name
        val erkannt = o.optString("erkannt")
        return Ergebnis(
            alt.copy(
                name = name,
                bauplan = plan,
                masse = masse.sortedWith(compareBy({ it.buchstabe.length }, { it.buchstabe })),
                erkannt = erkannt,
                annahmen = if (masseBleiben) alt.annahmen else (o.optJSONArray("annahmen") ?: JSONArray()).strings(),
                fragen = fragen,
                nichtAbbildbar = o.optString("nicht_abbildbar"),
                vergeben = belegt + masse.map { it.buchstabe },
                verlauf = alt.verlauf + Verlaufseintrag("astra", listOf(erkannt, fragen.joinToString(" ") { it.text }).filter { it.isNotBlank() }.joinToString(" "), jetzt),
                geaendert = jetzt,
            ),
            hinweise,
            planNeu,
        )
    }

    private fun umgelegt(json: String, umlegen: Map<String, String>): String {
        var s = json
        umlegen.forEach { (alt, neu) -> s = s.replace("\"$alt\"", "\"$neu\"") }
        return s
    }
}
