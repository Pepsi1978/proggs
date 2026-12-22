package de.frank.jarvis.faehigkeit

import android.content.Context
import android.net.Uri
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/**
 * Anbindung an „Stack-Labor“ (de.frank.stacklabor.werftstudio) über dessen Jarvis-Brücke (Signaturprüfung im Code): Franks
 * Nahrungsergänzungs-Stacks lesen und bearbeiten. Die Fachlogik (Namen auflösen, Dosis prüfen, Doppel-Schutz, Sperre,
 * Bestätigung beim Löschen, Nachlesen nach jeder Änderung) liegt in der App (`bruecke/JarvisStackDienst.kt`); die Brücke
 * liefert fertige Texte. Lesende und schreibende Werkzeuge sind getrennt, Löschen hat ein eigenes Werkzeug.
 */
class StackLaborFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "stacklabor"
    override val name = "Stack-Labor"
    override val beschreibung = "Stacks mit Nahrungsergänzungsmitteln lesen und vorlesen, Mittel und Stacks anlegen und ändern, Mittel aktivieren oder deaktivieren. Einnahme-Protokoll je Tag lesen, Einnahmen abhaken und mit Biomarkern vergleichen."
    override val hinweise =
        "Stack-Labor ist Franks App für seine Nahrungsergänzungs-Stacks. Ein Stack ist eine geplante Einnahme zu einem Zeitpunkt (etwa „Nach Aufstehen 1“, „Sport 2“, " +
            "„Vor dem Schlafen 1“) mit Mitteln in fester Reihenfolge, Dosis (Menge, Einheit, Kapselanzahl) und Haken (aktiv oder inaktiv). Regeln: " +
            "Franks tatsächliche Stacks und Einnahmeplanung stehen in Stack-Labor; die App Epigenetik hat einen eigenen Recherche-Stack. Bei „meine Stacks“, " +
            "„Sport 2“ oder „was nehme ich nach dem Aufstehen“ gilt Stack-Labor. " +
            "(1) Nur aktive Mittel gehören zu Franks geplanter Einnahmeroutine; inaktive nennst du beim vollständigen Vorlesen mit, klar als ausgeschaltet. " +
            "(2) Der Plan (stacks_lesen) belegt KEINE Einnahme. Was Frank an einem Tag genommen hat, steht nur im Einnahme-Protokoll (stack_protokoll_lesen): " +
            "SELBST ERFASST = genau das Angehakte hat er genommen, alles andere an dem Tag nicht; STANDARD = er hat nichts angehakt, dann gilt sein damaliger Plan als genommen " +
            "(seine Vorgabe, aber eine Annahme: bei Schlüssen dazusagen). Der heutige Tag ist bis Mitternacht vorläufig. Sagt Frank „ich habe heute X genommen“, hake es mit stack_einnahme_setzen ab; " +
            "das ändert nie den Plan. Fragt er, wie ein Mittel wirkt oder was hinter guten oder schlechten Werten steckt, nimm stack_wirkung (Biomarker an Tagen mit und ohne das Mittel) " +
            "oder stelle stack_protokoll_lesen und biomarker_verlauf für denselben Zeitraum nebeneinander: Schlaf, HRV und Erholung stehen beim Aufwachtag, gehören also zur Einnahme am Tag DAVOR. " +
            "Unterschiede sind Hinweise, kein Beweis: Dienst, Training, Schlafdauer und mehrere gleichzeitig weggelassene Mittel mitdenken, bei wenigen Tagen das deutlich sagen. " +
            "(3) Nach-Aufstehen-Stacks gehören nach dem Aufstehen, Sport-Stacks zum Sport, Vor-dem-Schlafen-Stacks vor das Schlafen; bei gleichem Namen mit Nummer " +
            "kommt 1 vor 2 vor 3. Zeitpunkt und Einnahmehinweis jedes Stacks sind verbindlich und gehen vor. " +
            "(4) Dosis und Kapselanzahl nur übernehmen, wenn Frank sie ausdrücklich nennt, nie medizinisch ableiten oder ergänzen; fehlt eine nötige Angabe, nachfragen. " +
            "Gramm und Milligramm genau so übergeben, wie Frank sie sagt. (5) Meldet das Werkzeug mehrere passende Stacks oder Mittel, nachfragen statt raten. " +
            "(6) Löschen nur nach Franks ausdrücklichem Ja (bestaetigt erst danach setzen). (7) Eine Änderung erst bestätigen, wenn das Werkzeug „Gespeichert und nachgelesen“ " +
            "meldet; Fehler oder eine nicht erreichbare App offen sagen. (8) Ein gesperrter Stack lässt sich nur in der App entsperren. Beim Vorlesen keine ids nennen."

    override fun stoerung(): String? = rufeDirekt("status", JSONObject()).optString("fehler").takeIf { it.isNotEmpty() }

    /** Alle Stacks vollständig, fürs Live-Gedächtnis (Zeilen mit `[id …]`, damit Änderungen am selben Eintrag erkannt werden). */
    suspend fun gedaechtnis(): String = rufe("stacks", JSONObject().put("voll", true)).let { a ->
        a.optString("fehler").takeIf { it.isNotEmpty() }?.let { "NICHT VERFÜGBAR: $it" }
            ?: (protokollKurz() + a.optString("text"))
    }

    /** Die letzten sieben Tage des Einnahme-Protokolls in Kurzform; leer, wenn Stack-Labor es (noch) nicht liefert. */
    private suspend fun protokollKurz(): String = rufe("protokoll", JSONObject().put("kurz", true)).let { p ->
        if (p.optString("fehler").isNotEmpty() || p.optString("text").isEmpty()) ""
        else "PROTOKOLL (tatsächlich genommen, letzte 7 Tage; STANDARD = nichts angehakt, Plan gilt als genommen; Einzelheiten: stack_protokoll_lesen)\n" + p.optString("text") + "\n\nPLAN\n"
    }

    /** Nur die lesenden Werkzeuge: für Agenten und die Tagesauswertung, die Franks Einnahmeplan nie ändern sollen. */
    fun nurLesend(): Faehigkeit = object : Faehigkeit by this@StackLaborFaehigkeit {
        override val id = "stacklabor-lesen"
        override val werkzeuge = this@StackLaborFaehigkeit.werkzeuge.filter { it.nurLesen }
        override val hinweise = this@StackLaborFaehigkeit.hinweise + " Du darfst Stack-Labor hier nur lesen."
    }

    override val werkzeuge: List<Werkzeug> by lazy {
        listOf(
            Werkzeug(
                name = "stacks_lesen",
                titel = "Stacks lesen",
                beschreibung = "Jarvis: liest Franks Stacks aus Stack-Labor frisch aus der App. Ohne Angabe: alle Stacks im Überblick (Reihenfolge, Zeitpunkt, Einnahmehinweis, " +
                    "Zahl der aktiven Mittel). Mit stack: ein Stack vollständig mit Beschreibung, Zielen, allen Mitteln in Einnahme-Reihenfolge, Dosis, Einheit, Kapselanzahl " +
                    "(soweit hinterlegt), Frequenz, Notizen und aktiv/INAKTIV. Mit vollstaendig: alle Stacks mit allen Mitteln. Mit mittel: ein Mittel aus dem Katalog mit " +
                    "allen Stacks, in denen es steht; mit katalog: alle Mittel. Nutze es für „Was ist in Sport 2?“, „Lies mir meine Stacks vor“, „Wo nehme ich Magnesium?“. " +
                    "Stack-Namen darf Frank frei sprechen („Sportmodus 2“, „zweiter Sport-Stack“); die App löst sie auf oder meldet Mehrdeutigkeit.",
                schema = schema(
                    "stack" to text("Name des Stacks, so wie Frank ihn sagt. Dann nur dieser Stack, vollständig."),
                    "mittel" to text("Name eines Mittels: dessen Angaben und alle Stacks, in denen es steht."),
                    "vollstaendig" to schalter("Alle Stacks mit allen Mitteln vollständig."),
                    "katalog" to schalter("Alle Mittel des Katalogs mit ihren Stacks."),
                    "ziele" to schalter("Den Ziel-Katalog mit Rängen je Stack."),
                    "auswertung" to schalter("Nur mit stack: zusätzlich die letzte in Stack-Labor gespeicherte Auswertung."),
                ),
                nurLesen = true,
            ) { a -> leseAufruf(a).let { (methode, anfrage) -> alsErgebnis(rufe(methode, anfrage)) } },
            Werkzeug(
                name = "stack_protokoll_lesen",
                titel = "Einnahme-Protokoll lesen",
                beschreibung = "Jarvis: liest aus Stack-Labor, was Frank an welchem Tag wirklich genommen hat (Einnahme-Protokoll). Jeder Tag trägt seine Herkunft: selbst erfasst (genau das " +
                    "Angehakte wurde genommen, der Rest nicht) oder Standard (nichts angehakt, der damalige Plan gilt als genommen). Ohne Angabe die letzten 7 Tage; mit datum ein Tag; mit von und bis " +
                    "ein Zeitraum; mit mittel die Tage, an denen er dieses Mittel genommen oder ausgelassen hat. Nutze es für „Was habe ich gestern genommen?“, „Was habe ich heute noch nicht genommen?“, " +
                    "„An welchen Tagen habe ich Magnesium weggelassen?“ und als Grundlage, wenn Biomarker eines Tages erklärt werden sollen.",
                schema = schema(
                    "datum" to text("Nur ein Tag: heute, gestern, vorgestern oder JJJJ-MM-TT."),
                    "von" to text("Erster Tag JJJJ-MM-TT."),
                    "bis" to text("Letzter Tag JJJJ-MM-TT (Vorgabe: heute)."),
                    "mittel" to text("Nur dieses Mittel, wie Frank es nennt; dann höchstens das letzte Jahr als Vorgabe."),
                ),
                nurLesen = true,
                taetigkeit = "schaut ins Einnahme-Protokoll",
            ) { a -> alsErgebnis(rufe("protokoll", a)) },
            Werkzeug(
                name = "stack_wirkung",
                titel = "Wirkung eines Mittels vergleichen",
                beschreibung = "Jarvis: vergleicht Franks Biomarker an Tagen MIT und OHNE ein Nahrungsergänzungsmittel (Einnahme-Protokoll aus Stack-Labor gegen Whoop, Oura und Waage) und rechnet " +
                    "Durchschnitte, Unterschied und Zahl der Tage aus. Schlaf, HRV und Erholung nimmt es vom Morgen nach der Einnahme, Belastung und Aktivität vom selben Tag. " +
                    "Nutze es für „Wirkt Ashwagandha bei mir?“, „Schlafe ich mit Magnesium besser?“, „Was macht Kreatin mit meiner HRV?“. Das Ergebnis ist ein Hinweis, kein Beweis.",
                schema = schema(
                    "mittel" to text("Name des Mittels, wie Frank ihn sagt."),
                    "von" to text("Erster Tag JJJJ-MM-TT (Vorgabe: ein Jahr zurück, frühestens Beginn des Protokolls)."),
                    "bis" to text("Letzter Tag JJJJ-MM-TT (Vorgabe: heute)."),
                    "metriken" to textListe("Nur bestimmte Messgrößen, ids wie bei biomarker_verlauf. Vorgabe: ${WIRKUNG_METRIKEN.joinToString(", ")}."),
                    pflicht = listOf("mittel"),
                ),
                nurLesen = true,
                taetigkeit = "vergleicht Biodaten mit und ohne ein Mittel",
            ) { a -> wirkung(a) },
            Werkzeug(
                name = "stack_einnahme_setzen",
                titel = "Einnahme abhaken",
                beschreibung = "Jarvis: hakt in Stack-Labor für HEUTE ab, was Frank wirklich genommen hat, oder nimmt es zurück. Der Plan (aktiv, Dosis) bleibt unverändert, auch gesperrte Stacks gehen. " +
                    "Sobald heute etwas angehakt ist, zählt für heute nur noch das Angehakte. „Ich habe gerade NMN und Kreatin genommen“ → mittel [NMN, Kreatin]. " +
                    "„Sport 1 habe ich komplett genommen“ → nur stack. „Heute alles außer Magnesium“ → mittel [Magnesium], genommen false (an einem Tag ohne Haken gilt dann der ganze übrige Plan als genommen). " +
                    "Nur auf Franks ausdrückliche Aussage, nie aus dem Plan ableiten. Steht ein Mittel in mehreren Stacks, fragt die App nach.",
                schema = schema(
                    "mittel" to textListe("Die Mittel, wie Frank sie nennt. Weglassen, wenn er einen ganzen Stack meint."),
                    "stack" to text("Der Stack, wenn Frank ihn nennt; ohne mittel gilt er ganz (alle aktiven Mittel)."),
                    "genommen" to schalter("true = genommen (Vorgabe), false = doch nicht genommen."),
                    "gar_nichts" to schalter("Nur wenn Frank sagt, dass er heute gar nichts genommen hat: hält den Tag ohne Einnahme fest und nimmt alle Haken weg."),
                ),
                nurLesen = false,
                taetigkeit = "hakt eine Einnahme ab",
            ) { a -> schreibe("einnahme", a) },
            Werkzeug(
                name = "stack_mittel_setzen",
                titel = "Mittel in einem Stack setzen",
                beschreibung = "Jarvis: fügt in Stack-Labor ein Mittel zu einem Stack hinzu, ändert Dosis, Frequenz, Notiz oder Position, schaltet es aktiv oder inaktiv, " +
                    "oder kopiert/verschiebt es in einen anderen Stack. Beispiel „Füge Ashwagandha in Sport 2 hinzu, 2 Gramm, zwei Kapseln“: stack „Sport 2“, mittel „Ashwagandha“, " +
                    "aktion hinzufuegen, menge „2“, einheit „g“, stueckzahl „2“. „Füge Glycin in Sport 2 hinzu, 6 Gramm“: menge „6“, einheit „g“. menge ist die Gesamtmenge je Einnahme; " +
                    "die App teilt sie selbst auf die Kapseln auf. Nur ausdrücklich genannte Angaben übergeben, nichts ergänzen. Fehlt die Dosis, frag Frank. Steht ein Mittel noch " +
                    "nicht im Katalog, meldet die App das mit ähnlichen Namen: Frag Frank und setze neues_mittel erst nach seiner Antwort. Ein wiederholter Aufruf legt nichts doppelt an. " +
                    "Zum Entfernen gibt es stacklabor_loeschen.",
                schema = schema(
                    "stack" to text("Name des Stacks, wie Frank ihn sagt."),
                    "mittel" to text("Name des Mittels, wie Frank ihn sagt."),
                    "aktion" to text("hinzufuegen (Vorgabe), aendern, aktivieren, deaktivieren, kopieren oder verschieben.", listOf("hinzufuegen", "aendern", "aktivieren", "deaktivieren", "kopieren", "verschieben")),
                    "menge" to text("Gesamtmenge je Einnahme als Zahl, z. B. „2“ oder „1,5“. Nur wenn Frank sie nennt."),
                    "einheit" to text("Einheit zur Menge, genau wie gesagt: g für Gramm, mg für Milligramm, µg für Mikrogramm, ml, IE, Stück, Tasse.", listOf("g", "mg", "µg", "ml", "IE", "Stück", "Tasse")),
                    "stueckzahl" to text("Anzahl Kapseln, Tabletten oder Stück je Einnahme, nur wenn Frank sie nennt."),
                    "menge_je_stueck" to text("Nur wenn Frank ausdrücklich „je Kapsel“ oder „pro Tablette“ sagt: Menge je Stück (statt menge)."),
                    "menge_je_stueck_beibehalten" to schalter("Nur bei aendern mit neuer Stückzahl: die bisherige Menge je Stück bleibt (Frank hat das bestätigt)."),
                    "variante" to text("Dosis für freie Tage (frei, Vorgabe), für Diensttage (dienst) oder beide.", listOf("frei", "dienst", "beide")),
                    "frequenz" to text("Nur wenn Frank es sagt: „täglich“ oder „alle N Tage“."),
                    "notiz" to text("Notiz zum Eintrag, nur wenn Frank sie diktiert; „leer“ löscht sie."),
                    "position" to zahl("Position im Stack (1 = zuerst), nur wenn Frank die Reihenfolge nennt."),
                    "ziel_stack" to text("Nur bei kopieren oder verschieben: der andere Stack."),
                    "neues_mittel" to schalter("Das Mittel neu im Katalog anlegen; erst nachdem Frank das bestätigt hat."),
                    "trotzdem_neu" to schalter("Neu anlegen, obwohl ein sehr ähnlicher Name existiert; nur nach Franks Bestätigung."),
                    "darreichungsform" to text("Nur beim Neuanlegen und nur wenn bekannt: Kapsel, Tablette, Pulver, Tropfen, Löffel, Tasse oder eigene Angabe."),
                    "ohne_dosis" to schalter("Nur wenn Frank ausdrücklich ohne Dosis eintragen will."),
                    pflicht = listOf("stack", "mittel"),
                ),
                nurLesen = false,
            ) { a -> schreibe("eintrag", a) },
            Werkzeug(
                name = "stack_speichern",
                titel = "Stack anlegen oder ändern",
                beschreibung = "Jarvis: legt in Stack-Labor einen neuen Stack an (neu: true) oder ändert einen vorhandenen: Name, Zeitpunkt, Einnahmehinweis (die verbindliche " +
                    "Beschreibung), Position unter den Stacks, Reihenfolge der Mittel, ein Ziel oder eine eigene Frage hinzufügen. Nur genannte Felder übergeben; leere Felder " +
                    "ändern nichts. Ein gleichnamiger Stack wird nicht doppelt angelegt.",
                schema = schema(
                    "stack" to text("Name des Stacks (beim Anlegen der neue Name)."),
                    "neu" to schalter("Einen neuen Stack anlegen."),
                    "trotzdem_neu" to schalter("Neu anlegen, obwohl ein sehr ähnlicher Name existiert; nur nach Franks Bestätigung."),
                    "neuer_name" to text("Neuer Name für einen vorhandenen Stack."),
                    "zeitpunkt" to text("Wann der Stack genommen wird, z. B. „45 Minuten vor dem Sport“ (höchstens 120 Zeichen); „leer“ löscht."),
                    "einnahme_hinweis" to text("Wie er genommen wird, z. B. „mit Olivenöl und Wasser“ (höchstens 120 Zeichen); „leer“ löscht."),
                    "position" to zahl("Position unter allen Stacks (1 = erster)."),
                    "mittel_reihenfolge" to textListe("Neue Einnahme-Reihenfolge: Mittelnamen von zuerst bis zuletzt; nicht genannte bleiben dahinter in bisheriger Folge."),
                    "ziel_hinzufuegen" to text("Ein Ziel für diesen Stack (wird im Ziel-Katalog angelegt, wenn neu)."),
                    "ziel_rang" to zahl("Rang dieses Ziels (1 = wichtigstes)."),
                    "frage_hinzufuegen" to text("Eine eigene Frage für die Auswertung dieses Stacks."),
                    pflicht = listOf("stack"),
                ),
                nurLesen = false,
            ) { a -> schreibe("stack_speichern", a) },
            Werkzeug(
                name = "mittel_speichern",
                titel = "Mittel im Katalog anlegen oder ändern",
                beschreibung = "Jarvis: legt ein Nahrungsergänzungsmittel im Katalog von Stack-Labor an (neu: true) oder ändert dessen Stammdaten (Name, Darreichungsform, " +
                    "Löslichkeit, Hersteller, Beistoffe, Durchfallrisiko). Dosis gehört nicht hierher, sondern zu stack_mittel_setzen. Gleicher Name = kein Doppel; " +
                    "bei sehr ähnlichem Namen fragt die App nach. Ohne Löslichkeit bestimmt Stack-Labor sie mit seiner KI.",
                schema = schema(
                    "mittel" to text("Name des Mittels (beim Anlegen der neue Name)."),
                    "neu" to schalter("Neu im Katalog anlegen."),
                    "trotzdem_neu" to schalter("Neu anlegen, obwohl ein sehr ähnlicher Name existiert; nur nach Franks Bestätigung."),
                    "neuer_name" to text("Neuer Name für ein vorhandenes Mittel."),
                    "darreichungsform" to text("Kapsel, Tablette, Pulver, Tropfen, Löffel, Tasse oder eigene Angabe."),
                    "loeslichkeit" to text("wasser, fett oder beides.", listOf("wasser", "fett", "beides")),
                    "hersteller" to text("Hersteller; „leer“ löscht."),
                    "beistoffe" to text("Beistoffe; „leer“ löscht."),
                    "durchfallrisiko" to schalter("Durchfallrisiko ja oder nein, nur wenn Frank es sagt."),
                    pflicht = listOf("mittel"),
                ),
                nurLesen = false,
            ) { a -> schreibe("mittel_speichern", a) },
            Werkzeug(
                name = "stacklabor_loeschen",
                titel = "In Stack-Labor löschen",
                beschreibung = "Jarvis: entfernt in Stack-Labor ein Mittel aus einem Stack, löscht einen Stack, ein Mittel aus dem Katalog, ein Ziel aus einem Stack oder eine " +
                    "eigene Frage, oder führt zwei doppelte Mittel zusammen. Erst ohne bestaetigt aufrufen: Die App nennt, was verloren ginge. Lies das Frank vor und rufe erst " +
                    "nach seinem ausdrücklichen Ja mit bestaetigt: true auf. Ist unklar, was gelöscht werden soll, frag nach. Zum bloßen Ausschalten nimm stack_mittel_setzen mit deaktivieren.",
                schema = schema(
                    "was" to text("Was gelöscht wird.", listOf("mittel_aus_stack", "stack", "mittel_aus_katalog", "mittel_zusammenfuehren", "ziel_aus_stack", "frage")),
                    "stack" to text("Der Stack (bei mittel_aus_stack, stack, ziel_aus_stack, frage)."),
                    "mittel" to text("Das Mittel (bei mittel_aus_stack, mittel_aus_katalog; bei mittel_zusammenfuehren das Mittel, das verschwindet)."),
                    "behalten" to text("Nur bei mittel_zusammenfuehren: das Mittel, das bleibt."),
                    "ziel" to text("Nur bei ziel_aus_stack: das Ziel."),
                    "frage" to text("Nur bei frage: Wortlaut oder Teil der Frage."),
                    "bestaetigt" to schalter("Erst true, nachdem Frank das Löschen ausdrücklich bestätigt hat."),
                    pflicht = listOf("was"),
                ),
                nurLesen = false,
                loeschend = true,
                // Für die zentrale Rückfrage (LoeschSchutz): Stack-Labor nennt ohne bestaetigt nur, was verloren ginge, und ändert nichts.
                // Ihre Rückfrage kommt als Fehler mit Rückfrage-Kennzeichen: der Text ist die Vorschau.
                loeschVorschau = { a -> schreibe("loeschen", JSONObject(a.toString()).apply { remove("bestaetigt"); remove(LoeschSchutz.FRANK_HAT_BESTAETIGT) }).text.take(600) },
            ) { a -> schreibe("loeschen", JSONObject(a.toString()).apply { remove(LoeschSchutz.FRANK_HAT_BESTAETIGT) }) },
        )
    }

    /** Biomarker an Tagen mit und ohne ein Mittel: Stack-Labor liefert die Tage, der Biomarker-Bereich die Werte, gerechnet wird hier. */
    private suspend fun wirkung(a: JSONObject): Ergebnis {
        val protokoll = rufe("protokoll", JSONObject().put("mittel", a.optString("mittel")).apply { listOf("von", "bis").forEach { if (a.gesetzt(it)) put(it, a.optString(it)) } })
        if (protokoll.optString("fehler").isNotEmpty()) return alsErgebnis(protokoll)
        fun tage(feld: String): List<LocalDate> = protokoll.optJSONArray(feld)?.let { l -> (0 until l.length()).map { LocalDate.parse(l.getString(it)) } }.orEmpty()
        val mit = tage("genommen_selbst") + tage("genommen_standard")
        val ohne = tage("nicht_genommen")
        val kopf = protokoll.optString("text")
        if (mit.isEmpty() || ohne.isEmpty()) return Ergebnis(
            kopf + "\n\nKEIN VERGLEICH MÖGLICH: Es gibt bisher nur Tage ${if (ohne.isEmpty()) "mit" else "ohne"} dieses Mittel. Erst wenn Frank es an einigen Tagen anders macht und die Tage in Stack-Labor abhakt, lässt sich ein Unterschied rechnen.",
        )
        val metriken = a.optJSONArray("metriken")?.let { l -> (0 until l.length()).map { l.optString(it).trim() }.filter { it.isNotEmpty() } }?.takeIf { it.isNotEmpty() } ?: WIRKUNG_METRIKEN
        val alle = mit + ohne
        val bio = BiomarkerFaehigkeit(context).verlaufRoh(alle.min(), alle.max().plusDays(1), metriken)
        bio.optString("fehler").takeIf { it.isNotEmpty() }?.let { return Ergebnis("$kopf\n\nBiomarker nicht lesbar: $it", fehler = true) }
        return Ergebnis(kopf + "\n\n" + vergleich(mit.toSet(), ohne.toSet(), bio.getJSONArray("reihen")))
    }

    private suspend fun schreibe(methode: String, a: JSONObject): Ergebnis {
        val antwort = rufe(methode, a)
        // Zeitlimit: Die Änderung kam womöglich trotzdem an. Die Brücke legt nichts doppelt an, trotzdem erst nachlesen.
        if (antwort.optBoolean(AppBruecke.ZEITLIMIT)) return Ergebnis(antwort.optString("fehler") + " Vor einem neuen Versuch mit stacks_lesen nachlesen.", fehler = true)
        return alsErgebnis(antwort)
    }

    private suspend fun rufe(methode: String, anfrage: JSONObject): JSONObject = AppBruecke.unterbrechbar { rufeDirekt(methode, anfrage) }

    private fun rufeDirekt(methode: String, anfrage: JSONObject): JSONObject =
        AppBruecke.rufe(context, "Stack-Labor", BRUECKE, methode, anfrage, lesend = lesend(methode))

    companion object {
        private val BRUECKE: Uri by lazy { Uri.parse("content://de.frank.stacklabor.werftstudio.jarvis") }
        private val LESEND = setOf("status", "stacks", "stack", "mittel", "ziele", "protokoll")

        private val WIRKUNG_METRIKEN = listOf("erholung", "hrv", "ruhepuls", "schlafperformance", "schlafdauer", "tiefschlaf_prozent", "rem_prozent", "schlafstoerungen")
        /** Diese Größen gehören zum Einnahmetag selbst; alles andere (Schlaf, Erholung, Körper) wird am Morgen danach gemessen. */
        private val SELBER_TAG = setOf("tagesbelastung", "energie_kcal", "schritte", "oura_aktivitaet", "vo2max")
        /** Unter so vielen Tagen je Gruppe ist ein Unterschied kaum mehr als Zufall. */
        private const val GENUG_TAGE = 7

        /** Durchschnitte je Messgröße an Tagen [mit] und [ohne] das Mittel; [reihen] wie in der Antwort von `verlauf`. */
        internal fun vergleich(mit: Set<LocalDate>, ohne: Set<LocalDate>, reihen: JSONArray): String = buildString {
            fun zahl(w: Double): String = (Math.round(w * 100) / 100.0).let { if (it == Math.floor(it)) it.toLong().toString() else it.toString().replace('.', ',') }
            append("BIOMARKER MIT UND OHNE (Durchschnitt; Schlaf, Erholung und Körperwerte vom Morgen nach der Einnahme):\n")
            var wenig = false
            for (i in 0 until reihen.length()) {
                val r = reihen.getJSONObject(i)
                val versatz = if (r.optString("id") in SELBER_TAG) 0L else 1L
                val punkte = r.getJSONArray("punkte")
                val werte = (0 until punkte.length()).associate { n -> punkte.getJSONArray(n).let { LocalDate.parse(it.getString(0)).minusDays(versatz) to it.getDouble(1) } }
                val m = werte.filterKeys { it in mit }.values
                val o = werte.filterKeys { it in ohne }.values
                append("- ").append(r.optString("name")).append(" [").append(r.optString("einheit")).append("]: ")
                if (m.isEmpty() || o.isEmpty()) { append("kein Vergleich, Messwerte fehlen (mit: ").append(m.size).append(", ohne: ").append(o.size).append(" Tage)\n"); continue }
                if (m.size < GENUG_TAGE || o.size < GENUG_TAGE) wenig = true
                val d = m.average() - o.average()
                append("mit ").append(zahl(m.average())).append(" (").append(m.size).append(" Tage), ohne ").append(zahl(o.average())).append(" (").append(o.size).append(" Tage), Unterschied ")
                    .append(if (d > 0) "+" else "").append(zahl(d)).append('\n')
            }
            if (wenig) append("VORSICHT: weniger als ").append(GENUG_TAGE).append(" Tage in einer Gruppe, der Unterschied kann Zufall sein.\n")
            append("Nur ein Zusammenhang, kein Beweis: Dienst, Training, Schlafdauer und andere an denselben Tagen weggelassene Mittel wirken mit.")
        }

        /** Welche lesende Methode der Brücke `stacks_lesen` aufruft, und mit welcher Anfrage. */
        internal fun leseAufruf(a: JSONObject): Pair<String, JSONObject> = when {
            a.gesetzt("mittel") -> "mittel" to JSONObject().put("mittel", a.optString("mittel"))
            a.gesetzt("stack") -> "stack" to JSONObject().put("stack", a.optString("stack")).put("auswertung", a.optBoolean("auswertung", false))
            a.optBoolean("katalog", false) -> "mittel" to JSONObject()
            a.optBoolean("ziele", false) -> "ziele" to JSONObject()
            else -> "stacks" to JSONObject().put("voll", a.optBoolean("vollstaendig", false))
        }

        /** Antwort der Brücke als Werkzeug-Ergebnis: ein Fehler oder eine Rückfrage zählt nie als ausgeführte Änderung. */
        internal fun alsErgebnis(antwort: JSONObject): Ergebnis =
            antwort.optString("fehler").takeIf { it.isNotEmpty() }?.let { Ergebnis(it, fehler = true) }
                ?: Ergebnis(antwort.optString("text").ifEmpty { "Stack-Labor hat leer geantwortet." })

        /** Methoden der Brücke, die nur lesen (kurzes Zeitlimit, ein zweiter Versuch). */
        internal fun lesend(methode: String): Boolean = methode in LESEND
    }
}
