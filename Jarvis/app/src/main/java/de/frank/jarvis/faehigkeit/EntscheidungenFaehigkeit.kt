package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.entscheidung.Entscheidung
import de.frank.jarvis.entscheidung.Entscheidungen
import org.json.JSONObject

/**
 * Tools → Entscheidungen per Sprache: Sagt Frank im Gespräch „Ich habe mich entschieden, … weil …“, legt Jarvis die Entscheidung an
 * (zusammenfassender Satz plus Begründung), nennt ihm den Satz und fragt, ob er ihn übernimmt; sonst ersetzt Franks eigener Satz nur den Satz.
 */
class EntscheidungenFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "entscheidungen"
    override val name = "Entscheidungen"
    override val beschreibung = "Tools → Entscheidungen: Franks festgehaltene Entscheidungen (Entscheidungssatz plus Begründung) je Bereich lesen, anlegen, ändern, löschen; Reiter umbenennen."
    override val hinweise =
        "Sagt Frank im Gespräch, dass er sich entschieden hat, auch nebenbei („Jarvis, ich habe mich entschieden, ich möchte X machen, weil Y“, „Ich habe beschlossen, …“), " +
            "rufe sofort entscheidung_anlegen auf: satz = ein knapper, zusammenfassender Entscheidungssatz in Franks Ich-Form („Ich mache X.“), " +
            "begruendung = alles, was er zum Warum, Wieso und zu Hintergründen gesagt hat, in seinem Sinn und vollständig, nur Hörfehler bereinigt. " +
            "Nenne ihm danach den Satz wörtlich und frag, ob er ihn so übernehmen möchte. Sagt er nein, bitte ihn um seinen eigenen Satz und rufe entscheidung_aendern " +
            "mit der id und nur dem neuen satz auf; die Begründung bleibt dann unverändert. Für diese Entscheidungen nicht zusätzlich jarvis_merken (art entscheidung) aufrufen. " +
            "Nachsehen, suchen → entscheidungen_lesen; Begründung ergänzen, Satz ändern, löschen → entscheidung_aendern; " +
            "einen Reiter (Bereich) umbenennen („Benenne den Reiter Allgemein in Schlaf um“) → entscheidung_reiter_umbenennen. Bestätige erst, was das Werkzeug als gespeichert meldet."

    override fun stoerung(): String? = null
    /** Nur in Franks eigenem Gespräch: Hintergrund-Agenten lesen fremde Texte (Mails, Web) und dürfen keine Entscheidungen anlegen oder löschen. */
    override val nurImGespraech: Boolean get() = true

    private fun textAus(a: JSONObject, k: String): String? =
        if (a.has(k) && !a.isNull(k)) a.optString(k).trim().takeIf { it.isNotEmpty() } else null

    private fun reiterName(id: Long) = Entscheidungen.reiter.value.firstOrNull { it.id == id }?.name ?: "?"

    private fun zeile(e: Entscheidung) =
        "„${e.satz.ifBlank { "(noch ohne Satz)" }}“ [id ${e.id}, Reiter „${reiterName(Entscheidungen.effektiverReiter(e))}“, ${Entscheidungen.datum(e.erstellt)}]" +
            (if (e.begruendung.isBlank()) " — ohne Begründung" else " — Begründung: ${e.begruendung}")

    private fun namen() = Entscheidungen.reiter.value.joinToString(", ") { "„${it.name}“" }

    /** Die gemeinte Entscheidung über id oder Wortlaut; sonst die Rückfrage als Ergebnis. */
    private fun finde(a: JSONObject): Pair<Entscheidung?, Ergebnis?> {
        val alle = Entscheidungen.sicher(context)
        textAus(a, "id")?.filter(Char::isDigit)?.toLongOrNull()?.let { id ->
            return (alle.firstOrNull { it.id == id } ?: return null to Ergebnis("Eine Entscheidung mit id $id gibt es nicht (mehr); nichts geändert. entscheidungen_lesen zeigt alle.", fehler = true)) to null
        }
        val text = textAus(a, "suche") ?: return null to Ergebnis("Nichts geändert: Es ist unklar, welche Entscheidung gemeint ist. Frag Frank kurz.", fehler = true)
        val t = Entscheidungen.normiert(text)
        if (t.length < 3) return null to Ergebnis("Nichts geändert: „$text“ ist als Suche zu unbestimmt. Frag Frank, welche Entscheidung er meint.", fehler = true)
        val treffer = alle.filter { e -> Entscheidungen.normiert(e.satz).let { it.isNotEmpty() && (it.contains(t) || (it.length >= 12 && t.contains(it))) } }
            .ifEmpty { alle.filter { Entscheidungen.normiert(it.begruendung).contains(t) } }
        return when (treffer.size) {
            1 -> treffer.first() to null
            0 -> null to Ergebnis("Nichts geändert: Keine passende Entscheidung gefunden. entscheidungen_lesen zeigt alle; frag Frank, welche er meint.", fehler = true)
            else -> null to Ergebnis("Nichts geändert: Mehrere passen:\n" + treffer.take(8).joinToString("\n") { "- " + zeile(it) } + "\nFrag Frank, welche er meint, und rufe das Werkzeug mit deren id erneut auf.", fehler = true)
        }
    }

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "entscheidung_anlegen",
            titel = "Entscheidung festhalten",
            beschreibung = "Jarvis: legt unter Tools → Entscheidungen eine neue Entscheidung an, sobald Frank sagt, dass er sich entschieden hat („Ich habe mich entschieden, … weil …“). " +
                "satz = knapper, zusammenfassender Entscheidungssatz in Franks Ich-Form; begruendung = sein Warum, Wieso und die Hintergründe, vollständig in seinem Sinn. " +
                "Danach Frank den Satz wörtlich nennen und fragen, ob er ihn übernehmen möchte; bei Nein seinen eigenen Satz mit entscheidung_aendern speichern.",
            schema = schema(
                "satz" to text("Der zusammenfassende Entscheidungssatz, z. B. „Ich wechsle zum Sommer in die Tagschicht.“"),
                "begruendung" to text("Franks Begründung: warum, wieso, Hintergründe, Abwägungen, so wie er sie gesagt hat (Hörfehler bereinigt). Leer lassen, wenn er keine genannt hat."),
                "reiter" to text("Nur wenn Frank einen Bereich nennt oder er eindeutig passt (vorhandene Reiter siehe Live-Gedächtnis, z. B. „Arbeit“). Sonst weglassen: dann „Allgemein“ bzw. der erste Reiter."),
                pflicht = listOf("satz"),
            ),
            nurLesen = false,
            taetigkeit = "hält deine Entscheidung fest",
        ) { a ->
            val satz = textAus(a, "satz") ?: return@Werkzeug Ergebnis("Ohne Entscheidungssatz lege ich nichts an.", fehler = true)
            Entscheidungen.sicher(context)
            val reiterAngabe = textAus(a, "reiter")
            val reiter = reiterAngabe?.let { Entscheidungen.reiterFinden(it) ?: return@Werkzeug Ergebnis(
                "Einen Bereich „$it“ gibt es unter Entscheidungen nicht; nichts angelegt. Vorhanden: ${namen()}. Lege sie ohne reiter an (Allgemein) oder frag Frank.", fehler = true,
            ) }
            val e = Entscheidungen.anlegen(context, satz, textAus(a, "begruendung").orEmpty(), reiter?.id ?: Entscheidungen.reiter.value.first().id)
                ?: return@Werkzeug Ergebnis("Die Entscheidung ließ sich nicht speichern.", fehler = true)
            Ergebnis(
                "Gespeichert unter Tools → Entscheidungen, Reiter „${reiterName(e.reiter)}“ [id ${e.id}]: „${e.satz}“" +
                    (if (e.begruendung.isBlank()) " (ohne Begründung)." else " mit Begründung.") +
                    " Nenne Frank jetzt genau diesen Entscheidungssatz und frag, ob er ihn so übernehmen möchte. Sagt er nein, bitte ihn um seinen eigenen Satz " +
                    "und rufe entscheidung_aendern mit id ${e.id} und nur satz auf (die Begründung bleibt).",
            )
        },
        Werkzeug(
            name = "entscheidung_aendern",
            titel = "Entscheidung ändern",
            beschreibung = "Jarvis: ändert eine Entscheidung unter Tools → Entscheidungen. satz ersetzt nur den Entscheidungssatz (Begründung bleibt), begruendung ersetzt die Begründung, " +
                "begruendung_ergaenzen hängt Neues an, loeschen = ja löscht sie ganz (nur auf Franks ausdrücklichen Wunsch). Die Entscheidung über id (aus entscheidung_anlegen, " +
                "entscheidungen_lesen oder dem Live-Gedächtnis) oder suche (Teil des Satzes).",
            schema = schema(
                "id" to text("id der Entscheidung, wenn bekannt."),
                "suche" to text("Teil des Entscheidungssatzes, wenn keine id bekannt ist."),
                "satz" to text("Neuer Entscheidungssatz (ersetzt nur den Satz)."),
                "begruendung" to text("Neue vollständige Begründung (ersetzt die alte)."),
                "begruendung_ergaenzen" to text("Text, der an die Begründung angehängt wird."),
                "loeschen" to text("„ja“ = ganze Entscheidung löschen.", listOf("ja")),
            ),
            nurLesen = false,
            taetigkeit = "ändert eine Entscheidung",
        ) { a ->
            val (e, fehler) = finde(a)
            if (e == null) return@Werkzeug fehler!!
            if (textAus(a, "loeschen") == "ja") {
                Entscheidungen.loeschen(context, e.id) ?: return@Werkzeug Ergebnis("Das Löschen hat nicht geklappt.", fehler = true)
                return@Werkzeug Ergebnis("Gelöscht: „${e.satz}“. Sag Frank das kurz.")
            }
            var neu: Entscheidung = e
            textAus(a, "satz")?.let { neu = Entscheidungen.satzSetzen(context, e.id, it) ?: return@Werkzeug Ergebnis("Der Satz ließ sich nicht speichern.", fehler = true) }
            textAus(a, "begruendung")?.let { neu = Entscheidungen.begruendungSetzen(context, e.id, it) ?: return@Werkzeug Ergebnis("Die Begründung ließ sich nicht speichern.", fehler = true) }
            textAus(a, "begruendung_ergaenzen")?.let { mehr ->
                neu = Entscheidungen.begruendungErgaenzen(context, e.id, mehr)
                    ?: return@Werkzeug Ergebnis("Die Begründung ließ sich nicht speichern.", fehler = true)
            }
            if (neu === e) return@Werkzeug Ergebnis("Nichts geändert: Es fehlte, was geändert werden soll.", fehler = true, keineAenderung = true)
            Ergebnis("Gespeichert: ${zeile(neu)}. Bestätige Frank kurz.")
        },
        Werkzeug(
            name = "entscheidung_reiter_umbenennen",
            titel = "Entscheidungs-Reiter umbenennen",
            beschreibung = "Jarvis: benennt einen Reiter (Bereich) unter Tools → Entscheidungen um, z. B. „Benenne den Reiter Allgemein in Schlaf um“. " +
                "Die Entscheidungen darin bleiben unverändert im umbenannten Reiter.",
            schema = schema(
                "reiter" to text("Bisheriger Name des Reiters, z. B. „Allgemein“."),
                "neuer_name" to text("Neuer Name, z. B. „Schlaf“ (höchstens 30 Zeichen)."),
                pflicht = listOf("reiter", "neuer_name"),
            ),
            nurLesen = false,
            taetigkeit = "benennt einen Entscheidungs-Reiter um",
        ) { a ->
            Entscheidungen.sicher(context)
            val alt = textAus(a, "reiter") ?: return@Werkzeug Ergebnis("Nichts geändert: Es fehlt, welcher Reiter umbenannt werden soll. Vorhanden: ${namen()}.", fehler = true)
            val neu = textAus(a, "neuer_name") ?: return@Werkzeug Ergebnis("Nichts geändert: Es fehlt der neue Name.", fehler = true)
            val r = Entscheidungen.reiterFinden(alt) ?: run {
                // Wiederholter Aufruf nach verlorener Antwort: der Reiter heißt schon so.
                Entscheidungen.reiterFinden(neu)?.let { schon -> return@Werkzeug Ergebnis("Der Reiter heißt schon „${schon.name}“; nichts weiter zu tun. Bestätige Frank kurz.", keineAenderung = true) }
                null
            } ?: return@Werkzeug Ergebnis("Einen Reiter „$alt“ gibt es unter Entscheidungen nicht; nichts geändert. Vorhanden: ${namen()}. Frag Frank, welchen er meint.", fehler = true)
            if (r.name == neu) return@Werkzeug Ergebnis("Der Reiter heißt schon „$neu“; nichts geändert.", keineAenderung = true)
            Entscheidungen.reiterUmbenennen(context, r.id, neu)?.let { return@Werkzeug Ergebnis("Nichts geändert: $it", fehler = true) }
            val anzahl = Entscheidungen.imReiter(r.id).size
            Ergebnis("Umbenannt: Reiter „${r.name}“ heißt jetzt „$neu“, seine $anzahl Entscheidung(en) bleiben darin. Bestätige Frank kurz.")
        },
        Werkzeug(
            name = "entscheidungen_lesen",
            titel = "Entscheidungen lesen",
            beschreibung = "Jarvis: liest Franks Entscheidungen unter Tools → Entscheidungen mit Satz, Begründung, Reiter und id; optional nur ein Reiter oder eine Suche.",
            schema = schema(
                "reiter" to text("Nur dieser Bereich (Name)."),
                "suche" to text("Nur Entscheidungen, deren Satz oder Begründung dies enthält."),
            ),
            nurLesen = true,
        ) { a ->
            val alle = Entscheidungen.sicher(context)
            val reiter = textAus(a, "reiter")?.let { Entscheidungen.reiterFinden(it) ?: return@Werkzeug Ergebnis("Einen Bereich „$it“ gibt es nicht. Vorhanden: ${namen()}.", fehler = true) }
            val such = textAus(a, "suche")?.let(Entscheidungen::normiert)
            val liste = alle.filter { reiter == null || Entscheidungen.effektiverReiter(it) == reiter.id }
                .filter { such == null || Entscheidungen.normiert(it.satz + " " + it.begruendung).contains(such) }
            Ergebnis(
                if (liste.isEmpty()) "Keine passenden Entscheidungen. Reiter: ${namen()}."
                else "Reiter: ${namen()}\n" + liste.joinToString("\n") { "- " + zeile(it) },
                keineAenderung = true,
            )
        },
    )
}
