package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.ablage.ErinnerungPlaner
import de.frank.jarvis.ablage.ErinnerungStimme
import de.frank.jarvis.ablage.Erinnerung
import de.frank.jarvis.ablage.Erinnerungen
import de.frank.jarvis.ablage.Faellig
import de.frank.jarvis.ablage.OrtBedingung
import de.frank.jarvis.ablage.OrtErinnerungen
import de.frank.jarvis.data.Einstellungen
import org.json.JSONObject
import java.time.LocalDate

/** Der Reiter „Erinnerung“ der Ablage per Sprache: datierte Erinnerungen mit mehreren Auslösungen und allgemeine ohne Termin. */
class ErinnerungenFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "erinnerungen"
    override val name = "Erinnerungen"
    override val beschreibung = "Erinnerungen mit Datum, Standort-Erinnerungen („wenn ich bei Papa bin“) und allgemeine Erinnerungen ohne Termin anlegen, lesen, bearbeiten, Erinnerungszeitpunkte und Form einstellen, bestätigen."
    override val hinweise =
        "„Erinnere mich am 12.8.2027 an …“ und „Erinnere mich später an …“ gehören NUR hierher (erinnerung_speichern, aktion anlegen), nie zusätzlich in Aufgaben, Kalender oder Wecker. " +
            "Aufgaben, Kalender und Wecker nur, wenn Frank das ausdrücklich so sagt („leg eine Aufgabe an“, „trag einen Termin ein“, „stell einen Wecker“). " +
            "Beim Anlegen schreibst du drei Fassungen: text (vollständig in Franks Sinn, jeder Punkt, jeder Name, jede Zahl), kurz (höchstens 35 Wörter, für sich allein verständlich, zum Vorlesen, ohne Anrede) und zeile (etwa sechs Wörter für die Liste). " +
            "Eine nicht genannte Uhrzeit nie erfinden: uhrzeit dann weglassen. Ohne Datum wird sie eine allgemeine Erinnerung; dafür NICHT nach einem Termin fragen, Jarvis entscheidet selbst, wann ein Hinweis passt. " +
            "Form: Beim Anlegen fragst du vor dem Speichern immer ausdrücklich „Benachrichtigung oder Wecker?“ und speicherst Franks Auswahl in form; ohne seine Antwort legst du die Erinnerung nicht an. Vorgelesen wird immer. " +
            "Standort: „Erinnere mich, wenn ich bei Papa bin, daran …“ oder „… wenn ich an der Adresse XY bin …“ → aktion anlegen mit ort (papa, zuhause, arbeit oder die genannte Adresse), ohne datum und uhrzeit. Sie löst minuten_nach_ankunft Minuten nach der erkannten Ankunft aus (0 bis 20; ohne Angabe von Frank weglassen, dann gelten 5 Minuten, nicht danach fragen; „sofort“ = 0), nie zu einer Uhrzeit und nie als allgemeiner Hinweis: nie von dir aus ansprechen. Fehlt der Ort oder meldet das Werkzeug mehrere Treffer oder keinen, frag Frank nach dem genauen Ort. " +
            "Allgemeine offene Erinnerungen sprichst du von dir aus an, wenn sie gerade wirklich passen (Gesprächsthema, freie Zeit), nie mehrfach kurz hintereinander und nicht, wenn zuletzt_erwähnt von heute ist; danach aktion erwaehnt. " +
            "Bestätigen betrifft genau eine Auslösung, die übrigen bleiben geplant; Bearbeiten ist keine Bestätigung. ids nie vorlesen."

    override fun stoerung(): String? = null

    /** Genau eine Erinnerung zum Ändern; bei mehreren Treffern nie raten. */
    private fun finde(a: JSONObject): Pair<Erinnerung?, String?> {
        if (a.gesetzt("id")) return mitId(a).let { e -> e to (if (e == null) GIBT_ES_NICHT else null) }
        val suche = a.optString("suche")
        if (suche.isBlank()) return null to "Es fehlt id oder suche."
        val treffer = ErinnerungSuche.treffer(Erinnerungen.alle(context), suche, System.currentTimeMillis())
        return when (treffer.size) {
            1 -> treffer[0] to null
            0 -> null to ErinnerungSuche.keine(suche)
            else -> null to ErinnerungSuche.rueckfrage(suche, treffer)
        }
    }

    private fun mitId(a: JSONObject): Erinnerung? = Erinnerungen.alle(context).firstOrNull { it.id == a.optString("id") }

    /** Lesen mit Suchwort: Kein oder mehrere Treffer sind eine Auskunft, kein Fehler. */
    private fun suchen(suche: String): Ergebnis {
        val treffer = ErinnerungSuche.treffer(Erinnerungen.alle(context), suche, System.currentTimeMillis())
        return Ergebnis(when (treffer.size) {
            1 -> voll(treffer[0])
            0 -> ErinnerungSuche.keine(suche)
            else -> ErinnerungSuche.auswahl(suche, treffer)
        })
    }

    private fun datumAus(t: String): LocalDate? {
        val s = t.trim()
        runCatching { return LocalDate.parse(s) }
        Regex("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{2,4})").find(s)?.destructured?.let { (d, m, j) ->
            return runCatching { LocalDate.of(if (j.length == 2) 2000 + j.toInt() else j.toInt(), m.toInt(), d.toInt()) }.getOrNull()
        }
        return null
    }

    private fun uhrzeitAus(t: String) = Mitdenken.uhrzeitMinuten(t)?.let { String.format(java.util.Locale.GERMAN, "%02d:%02d", it / 60, it % 60) }

    private fun vorabAus(t: String) = t.split(',', ';').mapNotNull { it.trim().toIntOrNull()?.takeIf { m -> m >= 0 } }.distinct()

    private fun kopf(e: Erinnerung) = ErinnerungSuche.kopf(e)

    private fun stand(f: Faellig, jetzt: Long): String {
        val q = Erinnerungen.quittung(context, f.quittung)
        return "- ${f.anzeige}: ${Erinnerungen.zeitText(f.zeit)} — " + when {
            q != null -> "bestätigt auf ${q.von}"
            f.zeit > jetzt -> "geplant"
            !Erinnerungen.meldbar(f, jetzt) -> "verpasst oder beim Einstellen schon vorbei"
            else -> "fällig, noch nicht bestätigt"
        } + (f.ausloesung?.let { " [ausloesung_id ${it.id}]" } ?: "")
    }

    private fun voll(e: Erinnerung): String {
        val jetzt = System.currentTimeMillis()
        return buildString {
            append(kopf(e)).append('\n')
            append("Kurzfassung: ").append(e.kurz).append("\n\n").append(e.text)
            e.ort?.let { o ->
                append("\n\nStandort-Erinnerung: löst ${de.frank.jarvis.ui.verzoegerungText(o.verzoegerung)} bei ${o.name} aus (${o.adresse}). ")
                append(when { e.erledigt != 0L -> "Erledigt, löst nicht mehr aus."; e.ortAusgeloest > 0 -> "Zuletzt ausgelöst ${Erinnerungen.zeitText(e.ortAusgeloest)}; löst bei der nächsten Ankunft wieder aus, bis sie erledigt ist."; else -> "Wartet auf die Ankunft." })
                if (!de.frank.jarvis.data.Geraet.istTablet) OrtErinnerungen.fehlendeFreigabe(context)?.let { append(" ACHTUNG: ").append(it) }
            }
            if (e.allgemein) {
                append("\n\nAllgemeine Erinnerung ohne Termin.")
                if (e.zuletztErwaehnt > 0) append(" Zuletzt erwähnt: ").append(Erinnerungen.zeitText(e.zuletztErwaehnt)).append('.')
            }
            val t = e.termine()
            if (t.isNotEmpty()) append("\n\nZeitpunkte:\n").append(t.joinToString("\n") { stand(it, jetzt) })
            append("\nSprachausgabe offline: ").append(if (ErinnerungStimme.bereit(context, e.kurz, e.wecker, e.ortsgebunden && !e.wecker)) "bereit" else "noch nicht erzeugt")
        }
    }

    /** Für Live-Gedächtnis: bevorstehende und offene Erinnerungen, je eine Zeile. */
    fun gedaechtnis(): String {
        val jetzt = System.currentTimeMillis()
        val faellig = Erinnerungen.faellig(context, jetzt)
        val kommend = Erinnerungen.naechste(context, jetzt)
        val datiert = Erinnerungen.datiert(context, jetzt).filter { it.erledigt == 0L && (it.termin() ?: 0L) >= jetzt }
        val allgemein = Erinnerungen.allgemeine(context).filter { it.erledigt == 0L }
        val orte = Erinnerungen.ortsgebundene(context).filter { e -> e.erledigt == 0L && faellig.none { it.erinnerung.id == e.id } }
        if (faellig.isEmpty() && datiert.isEmpty() && allgemein.isEmpty() && orte.isEmpty()) return "Keine offenen Erinnerungen."
        return buildString {
            if (faellig.isNotEmpty()) append("Fällig und noch nicht bestätigt:\n").append(faellig.joinToString("\n") { "- ${it.erinnerung.zeile}: ${it.erinnerung.kurz} [id ${it.erinnerung.id}]" }).append('\n')
            if (datiert.isNotEmpty()) append("Mit Datum:\n").append(datiert.take(40).joinToString("\n") { e ->
                "- ${e.datumAnzeige()}: ${e.kurz}" + (kommend.firstOrNull { it.erinnerung.id == e.id }?.let { " (nächste Erinnerung ${Erinnerungen.zeitText(it.zeit)})" } ?: "") + (if (e.wecker) " (Wecker)" else "") + " [id ${e.id}]"
            }).append('\n')
            if (orte.isNotEmpty()) append("An einen Ort gebunden (lösen nur bei Ankunft aus, nicht von dir aus ansprechen):\n").append(orte.take(40).joinToString("\n") { e ->
                "- ${e.datumAnzeige()}: ${e.kurz}" + (if (e.wecker) " (Wecker)" else "") + " [id ${e.id}]"
            }).append('\n')
            if (allgemein.isNotEmpty()) append("Allgemein, ohne Termin (ansprechen, wenn es passt):\n").append(allgemein.take(40).joinToString("\n") { e ->
                "- ${e.kurz}" + (if (e.zuletztErwaehnt > 0) " (zuletzt erwähnt ${Erinnerungen.zeitText(e.zuletztErwaehnt)})" else "") + " [id ${e.id}]"
            }).append('\n')
        }.trim()
    }

    /** Für die Tagesauswertung: Fälliges, die nächsten 14 Tage und die allgemeinen. */
    fun ueberblick(): String {
        val jetzt = System.currentTimeMillis()
        val grenze = jetzt + 14 * 86_400_000L
        val faellig = Erinnerungen.faellig(context, jetzt)
        val bald = Erinnerungen.datiert(context, jetzt).filter { it.erledigt == 0L && (it.termin() ?: 0L) in jetzt..grenze }
        val spaeter = Erinnerungen.datiert(context, jetzt).count { it.erledigt == 0L && (it.termin() ?: 0L) > grenze }
        val allgemein = Erinnerungen.allgemeine(context).filter { it.erledigt == 0L }
        return buildString {
            faellig.forEach { append("- FÄLLIG, unbestätigt: ").append(it.erinnerung.datumAnzeige()).append(": ").append(it.erinnerung.kurz).append('\n') }
            bald.forEach { append("- ").append(it.datumAnzeige()).append(": ").append(it.kurz).append('\n') }
            if (spaeter > 0) append("- Später als 14 Tage: ").append(spaeter).append(" weitere\n")
            Erinnerungen.ortsgebundene(context).filter { it.erledigt == 0L }.forEach { append("- ").append(it.datumAnzeige()).append(" (bei Ankunft, nicht ansprechen): ").append(it.kurz).append('\n') }
            allgemein.forEach { append("- Allgemein, ohne Termin: ").append(it.kurz).append('\n') }
        }.trim().ifEmpty { "Keine offenen Erinnerungen." }
    }

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "erinnerung_speichern",
            titel = "Erinnerung speichern",
            beschreibung = "Jarvis: Reiter „Erinnerung“ der Ablage. „Erinnere mich am 12.8.2027 daran, mein Abo zu kündigen“ → aktion anlegen mit datum (Uhrzeit nur, wenn genannt). „Erinnere mich später an …“ → aktion anlegen ohne datum: allgemeine Erinnerung. „Erinnere mich, wenn ich bei Papa bin, an …“ → aktion anlegen mit ort, ohne datum: Standort-Erinnerung. " +
                "Nicht zusätzlich als Aufgabe oder Termin anlegen. Beim Anlegen immer ausdrücklich „Benachrichtigung oder Wecker?“ fragen und erst nach Franks Antwort mit seiner Auswahl in form speichern. aendern: nur die genannten Felder. ausloesung_hinzufuegen: „erinnere mich zusätzlich zwei Tage vorher“ (minuten, hier 2880). ausloesung_entfernen mit ausloesung_id. " +
                "form: meldung oder wecker. bestaetigen: genau eine Auslösung (mit ausloesung_id oder die älteste fällige), die übrigen bleiben. erledigt: die ganze Erinnerung ist erledigt, wieder_offen macht das rückgängig. erwaehnt: du hast eine allgemeine Erinnerung gerade angesprochen. loeschen: nur auf Franks ausdrücklichen Wunsch.",
            schema = schema(
                "aktion" to text("Was geschehen soll.", listOf("anlegen", "aendern", "loeschen", "ausloesung_hinzufuegen", "ausloesung_entfernen", "bestaetigen", "erledigt", "wieder_offen", "erwaehnt")),
                "id" to text("Kennung aus erinnerungen_lesen ([id …]); sonst suche."),
                "suche" to text("Eindeutiger Wortteil aus der Erinnerung, statt id."),
                "text" to text("Der vollständige ausführliche Inhalt."),
                "kurz" to text("Kurzfassung zum Vorlesen: höchstens 35 Wörter, für sich allein gut verständlich."),
                "zeile" to text("Listenzeile: etwa sechs Wörter."),
                "datum" to text("Termin als JJJJ-MM-TT. Weglassen = allgemeine Erinnerung ohne Termin (oder Standort-Erinnerung mit ort)."),
                "ort" to text("Nur für Standort-Erinnerungen, statt datum: papa, zuhause, arbeit oder die genannte Adresse. Beim Ändern: neuer Ort."),
                "minuten_nach_ankunft" to zahl("Nur für Standort-Erinnerungen: ganze Minuten nach der erkannten Ankunft, 0 bis 20 (0 = sofort). Nur wenn Frank eine Verzögerung nennt; weglassen = 5 Minuten beim Anlegen, unverändert beim Ändern. Nie danach fragen."),
                "uhrzeit" to text("Nur wenn Frank eine Uhrzeit ausdrücklich nennt, HH:MM. Beim Ändern: „keine“ entfernt sie."),
                "form" to text("Pflicht beim Anlegen nach ausdrücklicher Rückfrage: meldung (Benachrichtigung) oder wecker (klingelt, bis ausgeschaltet).", listOf("meldung", "wecker")),
                "vorab_minuten" to text("Beim Anlegen, optional: Zeitpunkte als Minuten vor dem Termin, mit Komma getrennt, 0 = zum Termin; 1 Stunde = 60, 1 Tag = 1440. Vorgabe: 0."),
                "minuten" to zahl("Bei ausloesung_hinzufuegen: so viele Minuten vor dem Termin."),
                "ausloesung_uhrzeit" to text("Bei ausloesung_hinzufuegen, nur für Termine ohne Uhrzeit: um diese Zeit, HH:MM."),
                "ausloesung_id" to text("Kennung der Auslösung aus erinnerungen_lesen."),
                pflicht = listOf("aktion"),
            ),
            nurLesen = false,
        ) { a -> ausfuehren(a) },
        Werkzeug(
            name = "erinnerungen_lesen",
            titel = "Erinnerungen lesen",
            beschreibung = "Jarvis: liest den Reiter „Erinnerung“. Ohne id und suche die Liste (nächste zuerst). Mit id oder suche eine vollständig, mit Kurzfassung und jedem Zeitpunkt samt Bestätigungsstand; passen zur suche mehrere, alle Treffer mit Datum und id. [id …] nicht vorlesen.",
            schema = schema(
                "id" to text("Kennung."),
                "suche" to text("Wortteil."),
                "art" to text("Nur diese Liste, Vorgabe alle.", listOf("alle", "datiert", "ort", "allgemein")),
                "mit_erledigten" to schalter("Auch erledigte und vergangene zeigen."),
            ),
            nurLesen = true,
        ) { a ->
            if (Erinnerungen.defekt(context)) return@Werkzeug Ergebnis("Die Erinnerungsdatei ist beschädigt und wurde gesichert; Details unter Aktivität.", fehler = true)
            if (a.gesetzt("id")) return@Werkzeug mitId(a)?.let { Ergebnis(voll(it)) } ?: Ergebnis(GIBT_ES_NICHT, fehler = true)
            if (a.gesetzt("suche")) return@Werkzeug suchen(a.optString("suche"))
            val art = a.optString("art", "alle")
            val jetzt = System.currentTimeMillis()
            val mit = a.optBoolean("mit_erledigten")
            val orte = if (art == "alle" || art == "ort") Erinnerungen.ortsgebundene(context).filter { mit || it.erledigt == 0L } else emptyList()
            val datiert = if (art == "allgemein" || art == "ort") emptyList() else Erinnerungen.datiert(context, jetzt).filter { mit || (it.erledigt == 0L && (it.termin() ?: 0L) >= jetzt) || it.termine().any { t -> Erinnerungen.quittung(context, t.quittung) == null && t.zeit <= jetzt && Erinnerungen.meldbar(t, jetzt) } }
            val allgemein = if (art == "datiert" || art == "ort") emptyList() else Erinnerungen.allgemeine(context).filter { mit || it.erledigt == 0L }
            if (datiert.isEmpty() && allgemein.isEmpty() && orte.isEmpty()) Ergebnis("Keine Erinnerungen.")
            else Ergebnis(buildString {
                if (datiert.isNotEmpty()) append("Mit Datum:\n").append(datiert.joinToString("\n") { "- " + kopf(it) }).append('\n')
                if (orte.isNotEmpty()) append("Standort:\n").append(orte.joinToString("\n") { "- " + kopf(it) }).append('\n')
                if (allgemein.isNotEmpty()) append("Allgemein:\n").append(allgemein.joinToString("\n") { "- " + it.zeile + " [id ${it.id}]" + (if (it.erledigt != 0L) " (erledigt)" else "") })
            }.trim())
        },
    )

    private fun vorbeiHinweis(e: Erinnerung) = if (Erinnerungen.meldetSichNoch(e)) "" else " ACHTUNG: Alle Zeitpunkte sind schon vorbei, von selbst meldet sie sich nicht. Sag das Frank und frag nach einer Uhrzeit."

    /** Minuten nach Ankunft: ohne Angabe 5, eine genannte ganze Zahl von 0 bis 20 gilt; sonst null (nicht speichern). */
    private fun verzoegerungAus(a: JSONObject): Int? {
        if (!a.gesetzt("minuten_nach_ankunft")) return OrtErinnerungen.VERZOEGERUNG_STANDARD
        val d = a.optString("minuten_nach_ankunft").trim().replace(',', '.').toDoubleOrNull() ?: return null
        val m = Math.round(d).toInt()
        return m.takeIf { d == m.toDouble() && m in 0..OrtErinnerungen.VERZOEGERUNG_MAX }
    }

    /** Ort aus Franks Worten; ein Ergebnis statt eines Orts heißt: nachfragen. */
    private suspend fun ortAus(text: String): Pair<OrtBedingung?, Ergebnis?> = when (val r = OrtErinnerungen.aufloesen(context, text)) {
        is OrtErinnerungen.Aufloesung.Ok -> r.ort to null
        is OrtErinnerungen.Aufloesung.Mehrdeutig -> null to Ergebnis("Nicht eindeutig, nichts gespeichert. Mehrere Orte passen: ${r.vorschlaege.joinToString("; ")}. Frag Frank, welcher gemeint ist, und übergib ihn genauer in ort.", fehler = true)
        is OrtErinnerungen.Aufloesung.Fehlt -> null to Ergebnis(r.grund, fehler = true)
    }

    private fun freigabeHinweis() = if (de.frank.jarvis.data.Geraet.istTablet) " Ausgelöst wird am Handy, das Frank dabeihat."
        else OrtErinnerungen.fehlendeFreigabe(context)?.let { " ACHTUNG, sag Frank: $it" } ?: ""

    private suspend fun ausfuehren(a: JSONObject): Ergebnis {
        if (Erinnerungen.defekt(context)) return Ergebnis("Die Erinnerungsdatei ist beschädigt und wurde gesichert; nichts gespeichert.", fehler = true)
        val aktion = a.optString("aktion")
        if (aktion == "anlegen") {
            val text = a.optString("text").trim()
            if (text.isEmpty()) return Ergebnis("Der Inhalt fehlt.", fehler = true)
            val form = when (a.optString("form")) {
                Erinnerung.FORM_MELDUNG -> Erinnerung.FORM_MELDUNG
                Erinnerung.FORM_WECKER -> Erinnerung.FORM_WECKER
                else -> return Ergebnis("Frag Frank ausdrücklich „Benachrichtigung oder Wecker?“ und übergib seine Auswahl in form.", fehler = true)
            }
            if (a.gesetzt("ort")) {
                if (a.gesetzt("datum")) return Ergebnis("Entweder ort oder datum: Eine Standort-Erinnerung hat keinen Termin. Frag Frank, was er meint.", fehler = true)
                val minuten = verzoegerungAus(a) ?: return Ergebnis("minuten_nach_ankunft geht nur in ganzen Minuten von 0 bis 20; nichts gespeichert. Frag Frank nach einem Wert in diesem Bereich.", fehler = true)
                val (gefunden, fehler) = ortAus(a.optString("ort"))
                if (gefunden == null) return fehler!!
                val ort = gefunden.copy(verzoegerung = minuten)
                val e = Erinnerungen.anlegen(context, text, a.optString("zeile"), a.optString("kurz"), null, null, form, emptyList(), Einstellungen.get(context).erinnerungOhneUhrzeit, ort)
                    ?: return Ergebnis("Die Erinnerung ließ sich nicht speichern.", fehler = true)
                OrtErinnerungen.abgleichen(context)
                return Ergebnis("Als Standort-Erinnerung gespeichert: ${e.zeile}. Sie löst ${de.frank.jarvis.ui.verzoegerungText(minuten)} bei ${ort.name} aus (${ort.adresse}). Form: ${if (e.wecker) "Wecker" else "Benachrichtigung"}." + freigabeHinweis())
            }
            if (a.gesetzt("minuten_nach_ankunft")) return Ergebnis("minuten_nach_ankunft gilt nur für Standort-Erinnerungen (mit ort); nichts gespeichert.", fehler = true)
            val datum = if (a.gesetzt("datum")) datumAus(a.optString("datum")) ?: return Ergebnis("„${a.optString("datum")}“ ist kein Datum.", fehler = true) else null
            val uhrzeit = if (datum != null && a.gesetzt("uhrzeit")) uhrzeitAus(a.optString("uhrzeit")) ?: return Ergebnis("„${a.optString("uhrzeit")}“ ist keine Uhrzeit.", fehler = true) else null
            val vorab = vorabAus(a.optString("vorab_minuten")).map { Erinnerungen.neueAusloesung(it) }
            val e = Erinnerungen.anlegen(context, text, a.optString("zeile"), a.optString("kurz"), datum?.toString(), uhrzeit, form, vorab, Einstellungen.get(context).erinnerungOhneUhrzeit)
                ?: return Ergebnis("Die Erinnerung ließ sich nicht speichern.", fehler = true)
            return Ergebnis(if (e.allgemein) "Als allgemeine Erinnerung gespeichert: ${e.zeile}. Jarvis meldet sich, wenn es passt." else "Gespeichert für ${e.datumAnzeige()}: ${e.zeile}. Form: ${if (e.wecker) "Wecker" else "Benachrichtigung"}. Zeitpunkte: " + e.ausloesungen.joinToString { e.vorlaufText(it) } + "." + vorbeiHinweis(e))
        }
        val (e, f) = finde(a)
        if (e == null) return Ergebnis(f.orEmpty(), fehler = true)
        return when (aktion) {
            "aendern" -> {
                if (a.gesetzt("ort") && a.gesetzt("datum")) return Ergebnis("Entweder ort oder datum.", fehler = true)
                val minuten = if (a.gesetzt("minuten_nach_ankunft")) verzoegerungAus(a) ?: return Ergebnis("minuten_nach_ankunft geht nur in ganzen Minuten von 0 bis 20; nichts geändert.", fehler = true) else null
                val neuOrt: OrtBedingung? = (if (a.gesetzt("ort")) ortAus(a.optString("ort")).let { (o, f) -> o ?: return f!! } else if (a.gesetzt("datum")) null else e.ort)
                    ?.let { o -> o.copy(verzoegerung = minuten ?: e.ort?.verzoegerung ?: OrtErinnerungen.VERZOEGERUNG_STANDARD) }
                if (minuten != null && neuOrt == null) return Ergebnis("minuten_nach_ankunft gilt nur für Standort-Erinnerungen; diese hat keinen Ort. Nichts geändert.", fehler = true)
                val ortNeu = a.gesetzt("ort")
                val datum = if (neuOrt != null) null else if (a.gesetzt("datum")) datumAus(a.optString("datum")) ?: return Ergebnis("„${a.optString("datum")}“ ist kein Datum.", fehler = true) else e.tag()
                val uhrzeit = when {
                    !a.gesetzt("uhrzeit") -> e.uhrzeit
                    a.optString("uhrzeit").trim().lowercase() == "keine" -> null
                    else -> uhrzeitAus(a.optString("uhrzeit")) ?: return Ergebnis("„${a.optString("uhrzeit")}“ ist keine Uhrzeit.", fehler = true)
                }
                val form = when (a.optString("form")) { Erinnerung.FORM_WECKER -> Erinnerung.FORM_WECKER; Erinnerung.FORM_MELDUNG -> Erinnerung.FORM_MELDUNG; else -> e.form }
                val neu = Erinnerungen.aendere(context, e.id) { alt ->
                    alt.copy(text = a.optString("text").trim().ifEmpty { alt.text }, kurz = a.optString("kurz").trim().ifEmpty { alt.kurz }, zeile = a.optString("zeile").trim().ifEmpty { alt.zeile },
                        datum = datum?.toString(), uhrzeit = if (neuOrt != null) null else uhrzeit, form = form, allgemein = datum == null && neuOrt == null,
                        // Gleicher Ort: den aktuellen Stand nehmen (Scharfstellung nach einer Auslösung), nicht die vorab gelesene Kopie; nur die Minuten setzen.
                        ort = if (neuOrt != null && !ortNeu && alt.ort != null) alt.ort.copy(verzoegerung = neuOrt.verzoegerung) else neuOrt,
                        // Nur beim Wechsel von allgemein oder Ort zu datiert: Bewusst entfernte Zeitpunkte bleiben entfernt.
                        ausloesungen = if (datum != null && (alt.allgemein || alt.ort != null)) listOf(Erinnerungen.neueAusloesung(0)) else alt.ausloesungen)
                } ?: return Ergebnis("Nicht gespeichert.", fehler = true)
                Ergebnis("Geändert: ${neu.datumAnzeige()}, ${neu.zeile}, Form ${if (neu.wecker) "Wecker" else "Benachrichtigung"}. Das ist keine Bestätigung." + (neu.ort?.let { " Ort: ${it.adresse}, ${de.frank.jarvis.ui.verzoegerungText(it.verzoegerung)}." + freigabeHinweis() } ?: if (neu.ausloesungen.isNotEmpty()) vorbeiHinweis(neu) else ""))
            }
            "loeschen" -> if (Erinnerungen.loesche(context, e.id)) Ergebnis("Gelöscht: ${e.zeile}.") else Ergebnis("Nicht gelöscht.", fehler = true)
            "ausloesung_hinzufuegen" -> {
                if (e.ort != null) return Ergebnis("Das ist eine Standort-Erinnerung: Sie löst bei Ankunft am Ort aus, nie zu einer Uhrzeit. Für einen Zeitpunkt gib ihr ein Datum (aendern).", fehler = true)
                if (e.allgemein) return Ergebnis("Das ist eine allgemeine Erinnerung ohne Termin; dafür gibt es keine Zeitpunkte. Gib ihr erst ein Datum (aendern).", fehler = true)
                val u = if (a.gesetzt("ausloesung_uhrzeit")) uhrzeitAus(a.optString("ausloesung_uhrzeit")) ?: return Ergebnis("Keine Uhrzeit: ${a.optString("ausloesung_uhrzeit")}", fehler = true) else null
                if (!a.has("minuten")) return Ergebnis("Es fehlt minuten: wie lange vor dem Termin.", fehler = true)
                val neu = Erinnerungen.neueAusloesung(a.optInt("minuten", 0).coerceAtLeast(0), u)
                val z = e.zeitVon(neu) ?: return Ergebnis("Der Termin ist nicht lesbar.", fehler = true)
                if (z <= System.currentTimeMillis()) return Ergebnis("Dieser Zeitpunkt (${Erinnerungen.zeitText(z)}) ist schon vorbei, nichts eingestellt.", fehler = true)
                if (Erinnerungen.doppelt(e, neu)) return Ergebnis("Dieser Zeitpunkt (${Erinnerungen.zeitText(z)}) ist schon eingestellt.")
                Erinnerungen.aendere(context, e.id) { it.copy(ausloesungen = it.ausloesungen + neu) } ?: return Ergebnis("Nicht gespeichert.", fehler = true)
                Ergebnis("Zusätzlich erinnere ich dich ${e.vorlaufText(neu)}: ${Erinnerungen.zeitText(z)}.")
            }
            "ausloesung_entfernen" -> {
                val id = a.optString("ausloesung_id")
                if (e.ausloesungen.none { it.id == id }) return Ergebnis("Diesen Zeitpunkt gibt es nicht.", fehler = true)
                Erinnerungen.aendere(context, e.id) { alt -> alt.copy(ausloesungen = alt.ausloesungen.filter { it.id != id }) } ?: return Ergebnis("Nicht gespeichert.", fehler = true)
                Ergebnis("Zeitpunkt entfernt.")
            }
            "bestaetigen" -> {
                val jetzt = System.currentTimeMillis()
                val offen = e.termine().filter { Erinnerungen.quittung(context, it.quittung) == null }
                // Ohne Angabe nur, was gerade wirklich fällig ist: Nie eine tote oder eine künftige Auslösung statt des klingelnden Weckers.
                val ziel = if (a.gesetzt("ausloesung_id")) offen.firstOrNull { it.ausloesung?.id == a.optString("ausloesung_id") } ?: return Ergebnis("Dieser Zeitpunkt ist nicht offen.", fehler = true)
                    else offen.firstOrNull { it.zeit <= jetzt && Erinnerungen.meldbar(it, jetzt) } ?: return Ergebnis("Bei dieser Erinnerung ist gerade nichts fällig. Einen künftigen Zeitpunkt bestätigst du nur mit ausloesung_id.")
                if (!ErinnerungPlaner.bestaetige(context, ziel)) return Ergebnis("Die Bestätigung ließ sich nicht speichern.", fehler = true)
                val rest = offen.count { it.zeit > jetzt }
                Ergebnis("Bestätigt: ${ziel.anzeige}. " + if (rest > 0) "$rest weitere Zeitpunkte bleiben geplant." else "Weitere Zeitpunkte sind nicht geplant.")
            }
            "erledigt" -> if (Erinnerungen.aendere(context, e.id) { it.copy(erledigt = System.currentTimeMillis()) } != null) Ergebnis("Als erledigt markiert: ${e.zeile}.") else Ergebnis("Nicht gespeichert.", fehler = true)
            "wieder_offen" -> if (Erinnerungen.aendere(context, e.id) { it.copy(erledigt = 0L) } != null) Ergebnis("Wieder offen: ${e.zeile}. Schon vergangene Zeitpunkte melden sich nicht nachträglich.") else Ergebnis("Nicht gespeichert.", fehler = true)
            "erwaehnt" -> if (Erinnerungen.aendere(context, e.id) { it.copy(zuletztErwaehnt = System.currentTimeMillis()) } != null) Ergebnis("Vermerkt.") else Ergebnis("Nicht gespeichert.", fehler = true)
            else -> Ergebnis("Unbekannte aktion „$aktion“.", fehler = true)
        }
    }

    private companion object {
        const val GIBT_ES_NICHT = "Diese Erinnerung gibt es nicht."
    }
}
