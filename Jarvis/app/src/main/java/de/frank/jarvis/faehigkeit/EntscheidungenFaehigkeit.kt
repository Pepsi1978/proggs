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
    override val beschreibung = "Tools → Entscheidungen: Franks festgehaltene Entscheidungen (Entscheidungssatz plus Begründung) je Bereich lesen, anlegen, ändern, löschen, in einen anderen Reiter verschieben, umsortieren; Reiter anlegen, umbenennen, löschen."
    override val hinweise =
        "Sagt Frank im Gespräch, dass er sich entschieden hat, auch nebenbei („Jarvis, ich habe mich entschieden, ich möchte X machen, weil Y“, „Ich habe beschlossen, …“), " +
            "rufe sofort entscheidung_anlegen auf: satz = ein knapper, zusammenfassender Entscheidungssatz in Franks Ich-Form („Ich mache X.“), " +
            "begruendung = alles, was er zum Warum, Wieso und zu Hintergründen gesagt hat, in seinem Sinn und vollständig, nur Hörfehler bereinigt. " +
            "Nenne ihm danach den Satz wörtlich und frag, ob er ihn so übernehmen möchte. Sagt er nein, bitte ihn um seinen eigenen Satz und rufe entscheidung_aendern " +
            "mit der id und nur dem neuen satz auf; die Begründung bleibt dann unverändert. Für diese Entscheidungen nicht zusätzlich jarvis_merken (art entscheidung) aufrufen. " +
            "Nachsehen, suchen, vorlesen (selbst vorlesen) → entscheidungen_lesen; Begründung ergänzen, verbessern, leeren, KI-Fassung rückgängig, Satz ändern, " +
            "in einen anderen Reiter verschieben, nach oben oder unten setzen, löschen → entscheidung_aendern; " +
            "neuen Reiter anlegen („Lege einen neuen Reiter Allgemein an“) → entscheidung_reiter_anlegen; umbenennen → entscheidung_reiter_umbenennen; " +
            "Reiter löschen → entscheidung_reiter_loeschen. Bestätige erst, was das Werkzeug als gespeichert meldet."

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
                "begruendung_ergaenzen hängt Neues an, begruendung_verbessert speichert deine verbesserte Fassung wie der Knopf „Mit KI verbessern“ (Rückgängig bleibt möglich), " +
                "rueckgaengig = ja stellt die Begründung vor der KI-Verbesserung wieder her, leeren = satz/begruendung leert das Feld, reiter verschiebt sie in einen anderen Reiter, " +
                "platz setzt sie im Reiter um (1 = oben, „unten“ = ans Ende), loeschen = ja löscht sie ganz (nur auf Franks ausdrücklichen Wunsch). " +
                "Die Entscheidung über id (aus entscheidung_anlegen, entscheidungen_lesen oder dem Live-Gedächtnis) oder suche (Teil des Satzes).",
            schema = schema(
                "id" to text("id der Entscheidung, wenn bekannt."),
                "suche" to text("Teil des Entscheidungssatzes, wenn keine id bekannt ist."),
                "satz" to text("Neuer Entscheidungssatz (ersetzt nur den Satz)."),
                "begruendung" to text("Neue vollständige Begründung (ersetzt die alte)."),
                "begruendung_ergaenzen" to text("Text, der an die Begründung angehängt wird."),
                "begruendung_verbessert" to text("Von dir verbesserte Fassung der bisherigen Begründung (Rechtschreibung, Grammatik, Klarheit, nichts erfunden); das Original bleibt für „Rückgängig“."),
                "rueckgaengig" to text("„ja“ = Begründung vor der letzten KI-Verbesserung wiederherstellen.", listOf("ja")),
                "leeren" to text("„satz“ oder „begruendung“ = dieses Feld ganz leeren (zum Neu-Einsprechen).", listOf("satz", "begruendung")),
                "reiter" to text("Name des Reiters, in den die Entscheidung verschoben wird (kommt dort ans Ende)."),
                "platz" to text("Neuer Platz im Reiter: Zahl ab 1 (1 = ganz oben), „oben“ oder „unten“."),
                "loeschen" to text("„ja“ = ganze Entscheidung löschen.", listOf("ja")),
            ),
            nurLesen = false,
            loeschend = true,
            taetigkeit = "ändert eine Entscheidung",
        ) { a ->
            val (e, fehler) = finde(a)
            if (e == null) return@Werkzeug fehler!!
            if (textAus(a, "loeschen") == "ja") {
                Entscheidungen.loeschen(context, e.id) ?: return@Werkzeug Ergebnis("Das Löschen hat nicht geklappt.", fehler = true)
                return@Werkzeug Ergebnis("Gelöscht: „${e.satz}“. Sag Frank das kurz.")
            }
            val zielReiter = textAus(a, "reiter")?.let {
                Entscheidungen.reiterFinden(it) ?: return@Werkzeug Ergebnis("Einen Reiter „$it“ gibt es unter Entscheidungen nicht; nichts geändert. Vorhanden: ${namen()}. Frag Frank oder lege ihn erst mit entscheidung_reiter_anlegen an.", fehler = true)
            }
            val platz = textAus(a, "platz")?.let { p ->
                when (Entscheidungen.normiert(p)) {
                    "oben", "ganzoben", "anfang", "erste", "erster" -> 1
                    "unten", "ganzunten", "ende", "letzte", "letzter" -> Int.MAX_VALUE
                    else -> p.filter(Char::isDigit).toIntOrNull()?.takeIf { it >= 1 }
                } ?: return@Werkzeug Ergebnis("Nichts geändert: „$p“ ist kein Platz. Gib eine Zahl ab 1, „oben“ oder „unten“ an.", fehler = true)
            }
            val leeren = textAus(a, "leeren")
            if (leeren != null && leeren != "satz" && leeren != "begruendung") return@Werkzeug Ergebnis("Nichts geändert: leeren kennt nur „satz“ oder „begruendung“.", fehler = true)
            val rueck = textAus(a, "rueckgaengig") == "ja"
            val verbessert = textAus(a, "begruendung_verbessert")
            val satzNeu = textAus(a, "satz")
            val grundNeu = textAus(a, "begruendung")
            val grundMehr = textAus(a, "begruendung_ergaenzen")
            // Alle Prüfungen vor dem ersten Schreiben, damit ein Fehler nie eine halb gespeicherte Änderung verschweigt.
            if (listOf(leeren == "begruendung", rueck, verbessert != null, grundNeu != null || grundMehr != null).count { it } > 1)
                return@Werkzeug Ergebnis("Nichts geändert: Leeren, Rückgängig, Verbessern und neue Begründung schließen einander aus. Rufe das Werkzeug je Änderung der Begründung einzeln auf.", fehler = true)
            if (leeren == "satz" && satzNeu != null) return@Werkzeug Ergebnis("Nichts geändert: Den Satz gleichzeitig leeren und neu setzen geht nicht; nimm nur satz.", fehler = true)
            val frisch = Entscheidungen.finde(context, e.id) ?: e
            if (rueck && frisch.begruendungVorKi == null) return@Werkzeug Ergebnis("Es gibt keine KI-Fassung, die sich rückgängig machen ließe; nichts geändert.", fehler = true, keineAenderung = true)
            if (verbessert != null && frisch.begruendung.isBlank()) return@Werkzeug Ergebnis("Nichts geändert: Die Entscheidung hat noch keine Begründung zum Verbessern; nimm dafür begruendung.", fehler = true)

            var neu: Entscheidung = e
            val erledigt = mutableListOf<String>()
            fun abbruch(grund: String) = Ergebnis(grund + (if (erledigt.isEmpty()) " Nichts geändert." else " Bereits gespeichert: ${erledigt.joinToString(", ")}. Sag Frank beides."), fehler = true)
            when (leeren) {
                "satz" -> { neu = Entscheidungen.satzSetzen(context, e.id, "") ?: return@Werkzeug abbruch("Der Satz ließ sich nicht leeren."); erledigt += "Satz geleert" }
                "begruendung" -> { neu = Entscheidungen.begruendungLeeren(context, e.id) ?: return@Werkzeug abbruch("Die Begründung ließ sich nicht leeren."); erledigt += "Begründung geleert" }
            }
            if (rueck) {
                val original = frisch.begruendungVorKi.orEmpty().trim()
                val r = Entscheidungen.kiRueckgaengig(context, e.id) ?: return@Werkzeug abbruch("Das Rückgängigmachen hat nicht geklappt.")
                if (r.begruendungVorKi != null || r.begruendung.trim() != original) return@Werkzeug abbruch("Die Begründung wurde inzwischen auf einem anderen Gerät geändert; Rückgängig wurde nicht ausgeführt. Lies sie mit entscheidungen_lesen neu.")
                neu = r; erledigt += "Begründung vor der KI-Verbesserung wiederhergestellt"
            }
            var hinweis = ""
            verbessert?.let { fassung ->
                if (fassung.trim() == frisch.begruendung.trim()) hinweis += " Die Begründung entsprach schon genau dieser Fassung."
                else {
                    val r = Entscheidungen.kiFassungSetzen(context, e.id, frisch.begruendung, fassung) ?: return@Werkzeug abbruch("Die verbesserte Begründung ließ sich nicht speichern.")
                    if (r.begruendung.trim() != fassung.trim()) return@Werkzeug abbruch("Die Begründung wurde inzwischen geändert; die verbesserte Fassung wurde verworfen. Lies sie mit entscheidungen_lesen neu und verbessere erneut.")
                    neu = r; erledigt += "verbesserte Begründung (Original bleibt für Rückgängig)"
                }
            }
            satzNeu?.let { neu = Entscheidungen.satzSetzen(context, e.id, it) ?: return@Werkzeug abbruch("Der Satz ließ sich nicht speichern."); erledigt += "neuer Satz" }
            grundNeu?.let { neu = Entscheidungen.begruendungSetzen(context, e.id, it) ?: return@Werkzeug abbruch("Die Begründung ließ sich nicht speichern."); erledigt += "neue Begründung" }
            grundMehr?.let { neu = Entscheidungen.begruendungErgaenzen(context, e.id, it) ?: return@Werkzeug abbruch("Die Begründung ließ sich nicht ergänzen."); erledigt += "Begründung ergänzt" }
            zielReiter?.let { r ->
                if (Entscheidungen.effektiverReiter(neu) == r.id) hinweis += " Sie stand schon im Reiter „${r.name}“."
                else {
                    val v = Entscheidungen.verschieben(context, e.id, r.id) ?: return@Werkzeug abbruch("Das Verschieben hat nicht geklappt.")
                    if (Entscheidungen.effektiverReiter(v) != r.id) return@Werkzeug abbruch("Das Verschieben hat nicht geklappt: Den Reiter „${r.name}“ gibt es inzwischen nicht mehr. Vorhanden: ${namen()}.")
                    neu = v; erledigt += "verschoben in den Reiter „${r.name}“ (dort unten angehängt)"
                }
            }
            platz?.let { p ->
                neu = Entscheidungen.anPlatz(context, e.id, p) ?: return@Werkzeug abbruch("Das Umsortieren hat nicht geklappt.")
                val liste = Entscheidungen.imReiter(Entscheidungen.effektiverReiter(neu))
                hinweis += " Jetzt Platz ${liste.indexOfFirst { it.id == e.id } + 1} von ${liste.size} im Reiter."
            }
            if (erledigt.isEmpty() && hinweis.isEmpty() && satzNeu == null && grundNeu == null)
                return@Werkzeug Ergebnis("Nichts geändert: Es fehlte, was geändert werden soll.", fehler = true, keineAenderung = true)
            Ergebnis("Gespeichert: ${zeile(neu)}." + (if (erledigt.isEmpty()) "" else " Geändert: ${erledigt.joinToString(", ")}.") + "$hinweis Bestätige Frank kurz.")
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
            name = "entscheidung_reiter_anlegen",
            titel = "Entscheidungs-Reiter anlegen",
            beschreibung = "Jarvis: legt unter Tools → Entscheidungen einen neuen Reiter (Bereich) hinten an, z. B. „Lege einen neuen Reiter Allgemein an“. " +
                "Bestehende Reiter und ihre Entscheidungen bleiben unverändert.",
            schema = schema(
                "name" to text("Name des neuen Reiters, z. B. „Allgemein“ (höchstens 30 Zeichen)."),
                pflicht = listOf("name"),
            ),
            nurLesen = false,
            taetigkeit = "legt einen Entscheidungs-Reiter an",
        ) { a ->
            Entscheidungen.sicher(context)
            val name = textAus(a, "name")?.let { n ->
                // Gesprochenes „Reiter“ davor oder dahinter gehört nicht zum Namen („Reiter Allgemein“).
                n.replace(Regex("^(den |einen |neuen |reiter )+", RegexOption.IGNORE_CASE), "").replace(Regex(" reiter$", RegexOption.IGNORE_CASE), "").trim().ifEmpty { n }
            } ?: return@Werkzeug Ergebnis("Nichts angelegt: Es fehlt der Name des neuen Reiters.", fehler = true)
            Entscheidungen.reiterFinden(name)?.let { schon ->
                return@Werkzeug Ergebnis("Einen Reiter „${schon.name}“ gibt es schon; nichts angelegt. Vorhanden: ${namen()}. Sag Frank das kurz.", keineAenderung = true)
            }
            Entscheidungen.reiterAnlegen(context, name)?.let { return@Werkzeug Ergebnis("Nichts angelegt: $it", fehler = true) }
            Ergebnis("Angelegt: neuer Reiter „$name“ unter Tools → Entscheidungen. Reiter jetzt: ${namen()}. Bestätige Frank kurz.")
        },
        Werkzeug(
            name = "entscheidung_reiter_loeschen",
            titel = "Entscheidungs-Reiter löschen",
            beschreibung = "Jarvis: löscht einen Reiter unter Tools → Entscheidungen samt allen Entscheidungen darin (nicht wiederherstellbar), nur auf Franks ausdrücklichen Wunsch. " +
                "Enthält er Entscheidungen, meldet der erste Aufruf (ohne bestaetigt) ihre Zahl: Frank das sagen, nachfragen und erst nach seinem Ja mit bestaetigt = ja und genau dieser anzahl erneut aufrufen. " +
                "Einzelne Entscheidungen vorher retten → entscheidung_aendern mit reiter. Der letzte Reiter bleibt immer.",
            schema = schema(
                "reiter" to text("Name des Reiters, der gelöscht werden soll."),
                "bestaetigt" to text("„ja“, nachdem Frank das Löschen samt der genannten Entscheidungen bestätigt hat.", listOf("ja")),
                "anzahl" to text("Die Zahl der Entscheidungen, die der erste Aufruf genannt und Frank bestätigt hat."),
                pflicht = listOf("reiter"),
            ),
            nurLesen = false,
            loeschend = true,
            taetigkeit = "löscht einen Entscheidungs-Reiter",
            // Für die zentrale Rückfrage (LoeschSchutz): wie viele Entscheidungen mit verloren gingen.
            loeschVorschau = { a -> Entscheidungen.sicher(context); textAus(a, "reiter")?.let { Entscheidungen.reiterFinden(it) }?.let { r -> Entscheidungen.imReiter(r.id).size.let { n -> if (n == 0) "der leere Reiter „${r.name}“" else "Reiter „${r.name}“ samt $n Entscheidung(en)" } } },
        ) { a ->
            Entscheidungen.sicher(context)
            val angabe = textAus(a, "reiter") ?: return@Werkzeug Ergebnis("Nichts gelöscht: Es fehlt, welcher Reiter. Vorhanden: ${namen()}.", fehler = true)
            // Wiederholter Aufruf nach verlorener Antwort: der Reiter ist schon weg, das ist kein Fehler.
            val r = Entscheidungen.reiterFinden(angabe)
                ?: return@Werkzeug Ergebnis("Einen Reiter „$angabe“ gibt es unter Entscheidungen nicht (mehr); nichts weiter zu tun. Vorhanden: ${namen()}. Hast du ihn eben gelöscht, ist das erledigt; sonst frag Frank, welchen er meint.", keineAenderung = true)
            if (Entscheidungen.reiter.value.size <= 1) return@Werkzeug Ergebnis("Nichts gelöscht: „${r.name}“ ist der letzte Reiter und bleibt. Umbenennen geht mit entscheidung_reiter_umbenennen.", fehler = true)
            val darin = Entscheidungen.imReiter(r.id)
            val bestaetigteAnzahl = textAus(a, "anzahl")?.filter(Char::isDigit)?.toIntOrNull()
            // Hat Frank über die zentrale Rückfrage (LoeschSchutz, nennt die Zahl) schon ja gesagt, fragt das Werkzeug nicht ein zweites Mal.
            if (darin.isNotEmpty() && !LoeschSchutz.bestaetigt(a) && (textAus(a, "bestaetigt") != "ja" || bestaetigteAnzahl != darin.size)) return@Werkzeug Ergebnis(
                (if (textAus(a, "bestaetigt") == "ja" && bestaetigteAnzahl != null) "Noch nichts gelöscht: Inzwischen stehen ${darin.size} statt $bestaetigteAnzahl Entscheidung(en) im Reiter „${r.name}“. " else "Noch nichts gelöscht: ") +
                    "Im Reiter „${r.name}“ stehen ${darin.size} Entscheidung(en), die mit gelöscht würden und sich nicht wiederherstellen lassen:\n" +
                    darin.take(10).joinToString("\n") { "- " + zeile(it) } +
                    "\nFrag Frank, ob er den Reiter samt diesen ${darin.size} Entscheidungen wirklich löschen will (oder sie vorher verschieben). Erst nach seinem Ja mit bestaetigt = ja und anzahl = ${darin.size} erneut aufrufen.",
                keineAenderung = true,
            )
            if (!Entscheidungen.reiterLoeschen(context, r.id)) return@Werkzeug Ergebnis("Das Löschen des Reiters „${r.name}“ hat nicht geklappt.", fehler = true)
            Ergebnis("Gelöscht: Reiter „${r.name}“" + (if (darin.isEmpty()) "" else " samt ${darin.size} Entscheidung(en)") + ". Reiter jetzt: ${namen()}. Bestätige Frank kurz.")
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
