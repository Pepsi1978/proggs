package de.frank.jarvis.faehigkeit

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.async

/**
 * Anbindung an den Biomarker-Bereich von „Entropie Reductor“ (de.frank.entropyreducer) über dessen
 * Jarvis-Brücke (Signatur-Erlaubnis, nur lesend): Whoop, Oura, Körperwerte der Waage und Trainings.
 *
 * Gerechnet wird in Entropie Reductor selbst. Die Werkzeuge liefern fertige Kennzahlen (aktueller Wert,
 * Durchschnitte, Abweichung, Einordnung) statt roher Datenmengen — so ist eine Antwort im Sprachmodus
 * sofort da, und das Sprachmodell muss nur noch deuten und formulieren.
 */
class BiomarkerFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "biomarker"
    override val name = "Biomarker"
    override val beschreibung = "Erholung, Schlaf, HRV, Körperwerte und Trainings lesen und mit den letzten Wochen und Monaten vergleichen."
    override val hinweise =
        "Jarvis führt Franks Biomarker selbst (früher in Entropie Reductor, jetzt im Biomarker-Bereich von Jarvis): vom Whoop-Band (Erholung, HRV, Ruhepuls, Schlaf mit Phasen, Hauttemperatur, Belastung), " +
            "vom Oura-Ring (Readiness, Schlafscore, Resilienz), von der Waage über Zepp (Gewicht, Körperfett, Muskelmasse und weitere) und seine Trainings über Health Connect (Läufe mit Pace, Puls, VO2max). " +
            "Für Fragen wie „Wie sind meine Werte heute?“ oder „Vergleiche mit den letzten Wochen“ nimm biomarker_auswertung: Es liefert den aktuellen Wert, " +
            "die Durchschnitte und eine Einordnung fertig gerechnet. Nenne beim Antworten zuerst das Wichtigste (was auffällig besser oder schlechter ist), " +
            "nicht jede Zahl, und leite eine kurze, konkrete Empfehlung ab. Messwerte sind nur lesbar: Du änderst, ergänzt oder erfindest nie Messwerte. Du stellst keine medizinischen Diagnosen. " +
            "WICHTIG: Beginnt eine Antwort dieser Werkzeuge mit „ACHTUNG“, dann ist der Abruf einer Quelle gestört (zum Beispiel eine abgelaufene Whoop-Anmeldung) " +
            "oder eine Quelle liefert seit Tagen nichts Neues. Sag Frank das von dir aus und ZUERST: welche Quelle betroffen ist, seit wann, und was er tun muss. " +
            "Zeilen mit „Hinweis“ (etwa die Waage) nennst du nur, wenn es um diese Werte geht. Eine alte Waagenmessung ist normal (Frank wiegt sich nur etwa monatlich): nenne ihr Datum, ohne Warnung und ohne Aufforderung, sich zu wiegen. " +
            "Gib alte Werte nie als aktuelle aus, sondern nenne ihr Datum; „abgerufen, keine neue Messung“ heißt: der Abruf klappte, aber es gibt nichts Neueres. " +
            "Frische Daten holt Jarvis nur in zwei Fällen: vor jeder Tagesauswertung und auf Franks ausdrücklichen Wunsch (Aktualisieren-Knopf im Biomarker-Bereich oder per Sprache); das Öffnen des Bereichs ruft nichts ab. " +
            "biomarker_aktualisieren also nur, wenn Frank ausdrücklich um frische Daten bittet, nie von dir aus. Belastung und Energie von heute sind Zwischenstände; nenne ihre Uhrzeit. " +
            "Die Einstellungen des Biomarker-Bereichs (Quellen an oder pausiert, Wartezeit vor der Auswertung, Vergleichszeitraum, ausgelassene Messgrößen) liest und ändert das Werkzeug einstellungen, Bereich Biomarker."
    override fun stoerung(): String? = rufeDirekt("katalog", JSONObject()).optString("fehler").takeIf { it.isNotEmpty() }

    /**
     * Biodaten fürs Live-Gedächtnis, ohne Abgleich (Entropie Reductor gleicht selbst ab): der neueste Tag mit allen
     * Werten, die wichtigen Größen gegen den letzten Monat und der Verlauf der letzten 10 Tage.
     */
    suspend fun live(): String {
        // Erst der Tag (scheitert er, ist die Partner-App gestört: keine zwei weiteren hängenden Abfragen), dann Vergleich und Verlauf gleichzeitig.
        val tag = rufe("tag", JSONObject())
        tag.optString("fehler").takeIf { it.isNotEmpty() }?.let { return "NICHT VERFÜGBAR: $it" }
        val (vergleich, verlauf) = kotlinx.coroutines.coroutineScope {
            val v = async { rufe("auswertung", JSONObject().put("tage", 30).put("metriken", org.json.JSONArray(LIVE_METRIKEN))) }
            val l = async { rufe("verlauf", JSONObject().put("von", java.time.LocalDate.now().minusDays(10).toString()).put("aufloesung", "tag")
                .put("metriken", org.json.JSONArray(listOf("schlafdauer", "tiefschlaf_prozent", "erholung", "hrv", "ruhepuls")))) }
            v.await() to l.await()
        }
        return buildString {
            append(standText(tag)).append(runCatching { tagText(tag) }.getOrDefault("Tageswerte nicht lesbar."))
            append("\n\nIM VERGLEICH:\n").append(vergleich.optString("fehler").takeIf { it.isNotEmpty() } ?: runCatching { auswertungText(vergleich) }.getOrDefault("nicht lesbar"))
            append("\n\nVERLAUF DER LETZTEN 10 TAGE:\n").append(verlauf.optString("fehler").takeIf { it.isNotEmpty() } ?: runCatching { verlaufText(verlauf) }.getOrDefault("nicht lesbar"))
        }.trim()
    }

    /** Tageswerte einzelner Messgrößen als Daten (für den Vergleich mit dem Einnahme-Protokoll), ohne neuen Abgleich. */
    internal suspend fun verlaufRoh(von: java.time.LocalDate, bis: java.time.LocalDate, metriken: List<String>): JSONObject =
        rufe("verlauf", JSONObject().put("von", von.toString()).put("bis", bis.toString()).put("aufloesung", "tag").put("metriken", JSONArray(metriken)))

    /** Trainings der letzten [tage] Tage, ohne neuen Abgleich. */
    suspend fun trainingsLive(tage: Int): String {
        val a = rufe("trainings", JSONObject().put("von", java.time.LocalDate.now().minusDays(tage.toLong()).toString()).put("limit", 20))
        return a.optString("fehler").takeIf { it.isNotEmpty() }?.let { "NICHT VERFÜGBAR: $it" } ?: runCatching { trainingsText(a) }.getOrDefault("NICHT VERFÜGBAR: Trainings nicht lesbar")
    }

    /** Alle Messgrößen, für die vollständige Tagesauswertung. */
    val alleMetriken: List<String> get() = metrikListe.split(",").map { it.trim() }

    private val metrikListe =
        "erholung, hrv, ruhepuls, schlafperformance, schlafdauer, tiefschlaf_min, rem_min, leichtschlaf_min, wach_min, tiefschlaf_prozent, rem_prozent, " +
            "leichtschlaf_prozent, wach_prozent, erholsamer_schlaf_prozent, schlafeffizienz, schlafkonsistenz, schlafbedarf, schlafdefizit_min, schlafstoerungen, " +
            "schlafzyklen, atemfrequenz, hauttemperatur, tagesbelastung, energie_kcal, oura_readiness, oura_schlafscore, oura_resilienz, oura_aktivitaet, " +
            "schritte, oura_temperaturabweichung, vo2max, gewicht, koerperfett, muskelmasse, skelettmuskel, magermasse, knochenmasse, viszeralfett, " +
            "koerperwasser, wasseranteil, eiweiss"

    override val werkzeuge: List<Werkzeug> by lazy {
        listOf(
            w("biomarker_auswertung"), w("biomarker_tag"), w("biomarker_aktualisieren"),
            w("biomarker_verlauf").als(
                beschreibung = w("biomarker_verlauf").beschreibung + " Ohne metriken kommt stattdessen der Katalog: alle Messgrößen mit Einheit, Quelle und dem Zeitraum, für den Daten vorliegen.",
                schema = w("biomarker_verlauf").schema.mit(pflicht = emptyList()),
            ) { a -> (if ((a.optJSONArray("metriken")?.length() ?: 0) == 0) w("biomarker_katalog") else w("biomarker_verlauf")).ausfuehren(a) },
            w("trainings_lesen").als(
                beschreibung = w("trainings_lesen").beschreibung + " Mit id kommt ein einzelnes Training mit allen Werten und den Kilometer-Abschnitten.",
                schema = w("trainings_lesen").schema.mit("id" to text("id eines Trainings aus der Liste: dann nur dieses, im Detail.")),
            ) { a -> (if (a.idGesetzt()) w("training_details") else w("trainings_lesen")).ausfuehren(a) },
        )
    }

    private fun w(name: String): Werkzeug = einzeln.first { it.name == name }

    private val einzeln: List<Werkzeug> = listOf(
        Werkzeug(
            name = "biomarker_auswertung",
            titel = "Biomarker auswerten",
            beschreibung = "Jarvis: wertet Franks Biomarker aus dem Biomarker-Bereich von Jarvis aus. Vergleicht den aktuellen Wert jeder Messgröße mit dem Durchschnitt der Tage davor " +
                "(Vorgabe 30 Tage), nennt zusätzlich die Schnitte der letzten 7, 30 und 90 Tage, die Abweichung und eine Einordnung (besser, schlechter oder im üblichen Bereich). " +
                "Das erste Werkzeug für „Wie sind meine Biodaten heute?“, „Vergleiche mit den letzten Wochen oder Monaten“, „Wie ist meine Erholung?“, „Hat sich mein Schlaf verschlechtert?“. " +
                "Antwortet sofort, weil auf dem Handy gerechnet wird.",
            schema = schema(
                "tage" to zahl("Vergleichszeitraum in Tagen vor dem aktuellen Wert: 7 = letzte Woche, 30 = letzter Monat (Vorgabe), 90 = Quartal, 365 = Jahr."),
                "datum" to text("Bezugstag, falls nicht heute: heute, gestern oder JJJJ-MM-TT."),
                "metriken" to textListe("Nur wenn Frank nach bestimmten Werten fragt. Ohne Angabe kommen die wichtigsten. Erlaubte ids: $metrikListe"),
            ),
            nurLesen = true,
        ) { a -> lies("auswertung", a).fehlerOder(::auswertungText) },
        Werkzeug(
            name = "biomarker_tag",
            titel = "Biomarker eines Tages",
            beschreibung = "Jarvis: liest ALLE Biomarker-Werte eines einzelnen Tages (Whoop, Oura, Waage) samt den Trainings dieses Tages. " +
                "Nutze es für „Wie war mein Schlaf heute Nacht?“, „Was waren meine Werte am 3. Oktober?“. Ohne Datum kommt der neueste Tag mit Daten.",
            schema = schema("datum" to text("heute, gestern, vorgestern oder JJJJ-MM-TT. Weglassen = neuester Tag mit Daten.")),
            nurLesen = true,
        ) { a -> lies("tag", a).fehlerOder(::tagText) },
        Werkzeug(
            name = "biomarker_aktualisieren",
            titel = "Biomarker aktualisieren",
            beschreibung = "Jarvis: holt jetzt frische Daten von Whoop, Oura, Waage und Health Connect und meldet den Zustand jeder Quelle: " +
                "ob der Abruf geklappt hat, ob er neue Messwerte brachte oder nichts Neues, welcher Fehler auftrat (zum Beispiel abgelaufene Anmeldung) und bis zu welchem Tag Daten vorliegen. " +
                "Nur wenn Frank ausdrücklich darum bittet („Aktualisiere meine Biodaten“, „Hol frische Werte“), nie von dir aus: " +
                "Jarvis holt sonst nur vor jeder Tagesauswertung, und jeder Abruf belastet die Whoop-Anmeldung. " +
                "Für „Warum sind meine Werte alt?“ oder „Funktioniert der Abruf von Whoop?“ genügt ein Lesewerkzeug, dessen Antwort den Zustand der Quellen enthält. " +
                "Whoop wird dabei nur gefragt, wenn der letzte Versuch mindestens 10 Minuten her ist; sonst bleibt der gespeicherte Stand. Dauert bis zu einer Minute. Ändert keine Messwerte.",
            taetigkeit = "holt frische Biodaten",
            schema = schema(),
            nurLesen = true,
        ) { _ ->
            val antwort = rufe("abgleich", JSONObject().put("warte_ms", 60_000))
            antwort.optString("fehler").takeIf { it.isNotEmpty() }?.let { Ergebnis(it, fehler = true) } ?: Ergebnis(
                buildString {
                    append(standText(antwort))
                    val stand = antwort.optJSONObject("stand")
                    if (!antwort.optBoolean("fertig", false)) append("Der Abgleich läuft noch im Hintergrund (länger als eine Minute). Die Angaben unten sind der Stand davor.\n")
                    else if (stand?.optBoolean("alles_ok", false) == true) append("Abgleich fertig: alle Quellen haben geliefert.\n")
                    stand?.optJSONArray("quellen")?.let { quellen ->
                        for (i in 0 until quellen.length()) {
                            val q = quellen.getJSONObject(i)
                            append("- ").append(q.optString("name")).append(": ")
                            append(quelleZustand(q))
                            append(if (q.isNull("neueste_daten")) ", keine Daten" else ", neueste Daten vom " + q.optString("neueste_daten"))
                            append('\n')
                        }
                    }
                }.trim(),
            )
        },
        Werkzeug(
            name = "biomarker_verlauf",
            titel = "Biomarker-Verlauf",
            beschreibung = "Jarvis: liest den zeitlichen Verlauf einzelner Messgrößen, tageweise oder als Wochen- bzw. Monatsdurchschnitt. " +
                "Nutze es für Entwicklungen über längere Zeit („Wie hat sich mein Gewicht seit Juli entwickelt?“, „HRV der letzten drei Monate“). " +
                "Für lange Zeiträume aufloesung woche oder monat wählen, damit die Antwort kurz bleibt.",
            schema = schema(
                "metriken" to textListe("Ein bis fünf ids aus: $metrikListe"),
                "von" to text("Erster Tag JJJJ-MM-TT (Vorgabe: 30 Tage vor bis)."),
                "bis" to text("Letzter Tag JJJJ-MM-TT (Vorgabe: heute)."),
                "aufloesung" to text("tag = jeder Tag, woche = Wochenschnitte, monat = Monatsschnitte.", listOf("tag", "woche", "monat")),
                pflicht = listOf("metriken"),
            ),
            nurLesen = true,
        ) { a -> lies("verlauf", a).fehlerOder(::verlaufText) },
        Werkzeug(
            name = "trainings_lesen",
            titel = "Trainings lesen",
            beschreibung = "Jarvis: listet Franks Trainings (Läufe und andere Sportarten) mit Datum, Distanz, Dauer, Durchschnitts- und Maximalpace, " +
                "Durchschnitts- und Maximalpuls, Kalorien und VO2max, dazu die Summen des Zeitraums. Vorgabe: die letzten 90 Tage.",
            schema = schema(
                "von" to text("Erster Tag JJJJ-MM-TT."),
                "bis" to text("Letzter Tag JJJJ-MM-TT (Vorgabe: heute)."),
                "sport" to text("Nur eine Sportart, z. B. Laufen."),
                "limit" to zahl("Höchstzahl der Trainings (Vorgabe 30, neueste zuerst)."),
            ),
            nurLesen = true,
        ) { a -> lies("trainings", a).fehlerOder(::trainingsText) },
        Werkzeug(
            name = "training_details",
            titel = "Training im Detail",
            beschreibung = "Jarvis: liest ein einzelnes Training mit allen Werten und den Kilometer-Abschnitten. Die id stammt aus der Trainingsliste.",
            schema = schema("id" to text("id des Trainings aus trainings_lesen."), pflicht = listOf("id")),
            nurLesen = true,
        ) { a ->
            lies("training", a).fehlerOder { antwort ->
                val t = antwort.getJSONObject("training")
                trainingZeile(t) + "\nWeitere Werte: " + t.toString()
            }
        },
        Werkzeug(
            name = "biomarker_katalog",
            titel = "Biomarker-Katalog",
            beschreibung = "Jarvis: nennt alle Messgrößen, die der Biomarker-Bereich führt, mit Einheit, Quelle und dem Zeitraum, für den Daten vorliegen. " +
                "Nutze es, wenn Frank fragt, welche Daten es gibt oder seit wann.",
            schema = schema(),
            nurLesen = true,
        ) { a ->
            lies("katalog", a).fehlerOder { antwort ->
                val liste = antwort.getJSONArray("metriken")
                buildString {
                    append("Heute ist ").append(antwort.optString("heute")).append(". Messgrößen im Biomarker-Bereich:\n")
                    for (i in 0 until liste.length()) {
                        val m = liste.getJSONObject(i)
                        append("- ").append(m.optString("id")).append(": ").append(m.optString("name")).append(" [").append(m.optString("einheit")).append(", ").append(m.optString("quelle")).append("] ")
                        if (m.optInt("tage") == 0) append("keine Daten") else append(m.optInt("tage")).append(" Tage, ").append(m.optString("von")).append(" bis ").append(m.optString("bis"))
                        append('\n')
                    }
                }.trim()
            }
        },
    )

    // ---------------------------------------------------------------- Texte für die Modelle

    private fun auswertungText(antwort: JSONObject): String {
        val liste = antwort.getJSONArray("metriken")
        val nichtGefuehrt = antwort.optString("nicht_gefuehrt")
        // Nur nicht geführte Größen angefragt: allein der Hinweis. Sonst fehlen echte Werte, und das muss das Modell erfahren.
        if (liste.length() == 0) return if (antwort.optBoolean("nur_nicht_gefuehrt")) nichtGefuehrt
            else ("Für diesen Zeitraum liegen keine Biomarker vor.\n" + nichtGefuehrt).trim()
        val alle = (0 until liste.length()).map { liste.getJSONObject(it) }
        fun namen(teil: String) = alle.filter { teil in it.optString("einordnung") }.joinToString(", ") { it.optString("name") }
        return buildString {
            append("Biomarker-Auswertung, Bezugstag ").append(antwort.optString("bezugstag")).append(" (heute ist ").append(antwort.optString("heute"))
            append("), verglichen mit den ").append(antwort.optInt("vergleich_tage")).append(" Tagen davor.\n")
            namen("schlechter").takeIf { it.isNotEmpty() }?.let { append("Schlechter als üblich: ").append(it).append(".\n") }
            namen("besser").takeIf { it.isNotEmpty() }?.let { append("Besser als üblich: ").append(it).append(".\n") }
            alle.forEach { m ->
                val einheit = m.optString("einheit")
                append("- ").append(m.optString("name")).append(" (").append(m.optString("quelle")).append("): ").append(zahlText(m.opt("aktuell"))).append(' ').append(einheit)
                m.optString("aktuell_text").takeIf { it.isNotEmpty() }?.let { append(" = ").append(it) }
                val alter = m.optLong("alter_tage")
                if (alter > 0) append(" (Messung vom ").append(m.optString("datum")).append(", ").append(alter).append(" Tage alt)")
                if (!m.isNull("schnitt_vergleich")) {
                    append("; Schnitt davor ").append(zahlText(m.opt("schnitt_vergleich")))
                    if (!m.isNull("abweichung_prozent")) append(", Abweichung ").append(vorzeichen(m.optDouble("abweichung"))).append(" (").append(vorzeichen(m.optDouble("abweichung_prozent"))).append(" %)")
                    append(" → ").append(m.optString("einordnung"))
                }
                append("; Schnitte 7/30/90 Tage: ").append(zahlText(m.opt("schnitt_7"))).append(" / ").append(zahlText(m.opt("schnitt_30"))).append(" / ").append(zahlText(m.opt("schnitt_90")))
                if (!m.isNull("schnitt_gesamt")) append("; Schnitt über alle ").append(m.optInt("tage_gesamt")).append(" Tage davor: ").append(zahlText(m.opt("schnitt_gesamt")))
                if (!m.isNull("min_vergleich")) append("; Spanne ").append(zahlText(m.opt("min_vergleich"))).append("–").append(zahlText(m.opt("max_vergleich")))
                if (!m.isNull("trend_7_tage")) append("; letzte 7 Tage gegen die 7 davor: ").append(vorzeichen(m.optDouble("trend_7_tage")))
                append(" [höher ist ").append(m.optString("hoeher_ist")).append("]\n")
            }
            if (nichtGefuehrt.isNotEmpty()) append(nichtGefuehrt)
        }.trim()
    }

    private fun tagText(antwort: JSONObject): String {
        val werte = antwort.getJSONArray("werte")
        val trainings = antwort.optJSONArray("trainings") ?: JSONArray()
        if (werte.length() == 0 && trainings.length() == 0) return "Für den ${antwort.optString("datum")} liegen keine Biomarker vor. (Heute ist ${antwort.optString("heute")}.)"
        return buildString {
            append("Biomarker vom ").append(antwort.optString("datum")).append(" (heute ist ").append(antwort.optString("heute")).append("):\n")
            var quelle = ""
            for (i in 0 until werte.length()) {
                val w = werte.getJSONObject(i)
                if (w.optString("quelle") != quelle) { quelle = w.optString("quelle"); append(quelle).append(":\n") }
                append("- ").append(w.optString("name")).append(": ").append(zahlText(w.opt("wert"))).append(' ').append(w.optString("einheit"))
                w.optString("text").takeIf { it.isNotEmpty() }?.let { append(" = ").append(it) }
                append('\n')
            }
            if (trainings.length() > 0) {
                append("Trainings:\n")
                for (i in 0 until trainings.length()) append("- ").append(trainingZeile(trainings.getJSONObject(i))).append('\n')
            }
            antwort.optString("hinweis").takeIf { it.isNotEmpty() }?.let { append("Hinweis: ").append(it) }
        }.trim()
    }

    private fun verlaufText(antwort: JSONObject): String {
        val reihen = antwort.getJSONArray("reihen")
        return buildString {
            append("Verlauf ").append(antwort.optString("von")).append(" bis ").append(antwort.optString("bis")).append(", Auflösung ").append(antwort.optString("aufloesung")).append(":\n")
            for (i in 0 until reihen.length()) {
                val r = reihen.getJSONObject(i)
                val punkte = r.getJSONArray("punkte")
                append(r.optString("name")).append(" [").append(r.optString("einheit")).append(", ").append(r.optString("quelle")).append("], ").append(r.optInt("anzahl_tage")).append(" Tage mit Daten")
                if (punkte.length() == 0) { append(": keine Daten\n"); continue }
                val zahlen = (0 until punkte.length()).map { punkte.getJSONArray(it).optDouble(1) }
                append(", Schnitt ").append(zahlText(Math.round(zahlen.average() * 100) / 100.0)).append(", Spanne ").append(zahlText(zahlen.min())).append("–").append(zahlText(zahlen.max())).append(":\n")
                append((0 until punkte.length()).joinToString("; ") { p -> punkte.getJSONArray(p).let { it.optString(0) + " " + zahlText(it.opt(1)) } }).append('\n')
            }
            antwort.optString("nicht_gefuehrt").takeIf { it.isNotEmpty() }?.let { append(it) }
        }.trim()
    }

    private fun trainingsText(antwort: JSONObject): String {
        val liste = antwort.getJSONArray("trainings")
        if (liste.length() == 0) return "Keine Trainings zwischen ${antwort.optString("von")} und ${antwort.optString("bis")}."
        return buildString {
            append(antwort.optInt("anzahl")).append(" Trainings von ").append(antwort.optString("von")).append(" bis ").append(antwort.optString("bis"))
            append(", zusammen ").append(zahlText(antwort.opt("summe_km"))).append(" km in ").append(zahlText(antwort.opt("summe_stunden"))).append(" Stunden")
            if (liste.length() < antwort.optInt("anzahl")) append(" (gezeigt: die neuesten ").append(liste.length()).append(")")
            append(":\n")
            for (i in 0 until liste.length()) append("- ").append(trainingZeile(liste.getJSONObject(i))).append('\n')
        }.trim()
    }

    private fun trainingZeile(t: JSONObject): String = buildString {
        append(t.optString("datum")).append(' ').append(t.optString("start")).append(' ').append(t.optString("sport"))
        if (!t.isNull("distanz_km")) append(", ").append(zahlText(t.opt("distanz_km"))).append(" km")
        if (!t.isNull("dauer_min")) append(", ").append(t.optLong("dauer_min")).append(" min")
        if (!t.isNull("pace_schnitt")) append(", Pace ").append(t.optString("pace_schnitt")).append(" min/km")
        if (!t.isNull("pace_max")) append(" (schnellste ").append(t.optString("pace_max")).append(")")
        if (!t.isNull("puls_schnitt")) append(", Puls ").append(t.optInt("puls_schnitt"))
        if (!t.isNull("puls_max")) append(" (max ").append(t.optInt("puls_max")).append(")")
        if (!t.isNull("kalorien")) append(", ").append(t.optLong("kalorien")).append(" kcal")
        if (!t.isNull("vo2max")) append(", VO2max ").append(zahlText(t.opt("vo2max")))
        append(" [id ").append(t.optString("id")).append("]")
    }

    /** Zahlen mit deutschem Komma und ohne überflüssige Nullen. */
    private fun zahlText(wert: Any?): String = when (wert) {
        null, JSONObject.NULL -> "–"
        is Int, is Long -> wert.toString()
        is Number -> wert.toDouble().let { if (it == Math.floor(it) && kotlin.math.abs(it) < 1e12) it.toLong().toString() else it.toString().replace('.', ',') }
        else -> wert.toString()
    }

    private fun vorzeichen(wert: Double): String = (if (wert > 0) "+" else "") + zahlText(wert)

    // ---------------------------------------------------------------- Brücke

    private suspend fun rufe(methode: String, anfrage: JSONObject, lesend: Boolean = methode in LESEND): JSONObject =
        if (eigen()) ohneAusgelassene(auswertung.rufe(methode, ohneAusgelassene(anfrage)))
        else AppBruecke.unterbrechbar { ohneAusgelassene(rufeDirekt(methode, ohneAusgelassene(anfrage), lesend)) }

    /**
     * Frank braucht die Sauerstoffsättigung nicht: Sie wird weder angefragt noch weitergegeben, auch nicht in den Tageswerten,
     * im Katalog oder in der Tagesauswertung.
     */
    /** Messgrößen, die Jarvis nie abruft oder auswertet (Einstellung bio_ausgelassen, Vorgabe Sauerstoffsättigung). */
    private val ausgelassen: Set<String> get() = de.frank.jarvis.data.Einstellungen.get(context).bioAusgelasseneMenge

    private fun ohneAusgelassene(o: JSONObject): JSONObject {
        val ausgelassen = ausgelassen   // einmal lesen, nicht je Eintrag
        listOf("metriken", "werte", "reihen").forEach { feld ->
            val liste = o.optJSONArray(feld) ?: return@forEach
            val gefiltert = JSONArray()
            for (i in 0 until liste.length()) {
                val e = liste.opt(i)
                val id = (e as? JSONObject)?.optString("id") ?: e as? String
                if (id !in ausgelassen) gefiltert.put(e)
            }
            o.put(feld, gefiltert)
        }
        return o
    }

    /**
     * Nur lesen (Frank-Wunsch 2026-10-14). Bis dahin klopfte Jarvis vor jedem Lesen an und ließ Entropie Reductor
     * neu abgleichen, wenn der letzte Versuch älter als 30 Minuten war — zusätzlich zu dessen eigenem
     * Hintergrund-Abgleich. Jetzt hält Entropie Reductor die Daten selbst aktuell; wie frisch sie sind und ob
     * eine Quelle hängt, steht unter „stand“ in jeder Antwort und erscheint als „ACHTUNG“.
     */
    private suspend fun lies(methode: String, anfrage: JSONObject): JSONObject = rufe(methode, anfrage)

    /**
     * Macht Störungen beim Datenabruf sichtbar: Steht in der Antwort von Entropie Reductor ein Problem, beginnt der
     * Werkzeugtext mit „ACHTUNG“. Ohne Probleme (oder bei einer älteren App ohne diese Angabe) kommt nichts dazu.
     */
    private fun standText(antwort: JSONObject): String {
        val stand = antwort.optJSONObject("stand") ?: return ""
        val whoop = whoopText(stand) + quellenText(stand) + (stand.optJSONArray("hinweise")?.let { h -> (0 until h.length()).joinToString("") { "Hinweis: " + h.optString(it) + "\n" } } ?: "")
        val probleme = stand.optJSONArray("probleme") ?: return whoop
        if (probleme.length() == 0) return whoop
        // ACHTUNG bleibt der Anfang der Antwort: darauf reagiert das Modell laut Hinweis zuerst.
        return buildString {
            append("ACHTUNG, der Abruf einer Biomarker-Quelle ist gestört. Sag Frank das zuerst und von dir aus:\n")
            for (i in 0 until probleme.length()) append("- ").append(probleme.optString(i)).append('\n')
            if (stand.optBoolean("eingriff_noetig")) append("Das behebt sich nicht von selbst: Frank muss es selbst erledigen (Biomarker-Bereich → Einstellungen).\n")
            if (!stand.isNull("letzter_abgleich")) append("Letzter Abgleich: ").append(stand.optString("letzter_abgleich").replace('T', ' ')).append(" Uhr.\n")
            append(whoop)
            append("Die folgenden Werte sind der letzte bekannte Stand; nenne bei alten Werten ihr Datum.\n\n")
        }
    }

    /** Je Quelle eine kurze Angabe zum letzten Abruf: neue Werte, nichts Neues, nicht gefragt, pausiert, neueste Messung. */
    private fun quellenText(stand: JSONObject): String {
        val quellen = stand.optJSONArray("quellen") ?: return ""
        if (stand.isNull("letzter_abgleich")) return ""
        return "Letzter Abruf " + stand.optString("letzter_abgleich").replace('T', ' ') + " Uhr: " + (0 until quellen.length()).joinToString("; ") { i ->
            val q = quellen.getJSONObject(i)
            q.optString("name") + " " + quelleZustand(q) + (if (q.isNull("neueste_daten")) "" else ", neueste Daten vom " + q.optString("neueste_daten"))
        } + ".\n"
    }

    private fun quelleZustand(q: JSONObject): String = when {
        q.optBoolean("pausiert") -> "pausiert"
        q.isNull("verbunden") -> "Zustand unbekannt"
        !q.optBoolean("verbunden") -> "nicht eingerichtet"
        q.has("gefragt") && !q.isNull("gefragt") && !q.optBoolean("gefragt") -> "diesmal nicht gefragt" + (q.optString("nicht_gefragt_grund").takeIf { it.isNotEmpty() && it != "null" }?.let { " ($it)" } ?: "")
        !q.optBoolean("abruf_ok") -> "Abruf gescheitert (" + q.optString("fehler") + ")"
        q.optBoolean("neue_werte") -> "abgerufen, neue Werte"
        q.has("neue_werte") && !q.isNull("neue_werte") -> "abgerufen, keine neue Messung"
        else -> "Abruf in Ordnung"
    }

    /** Datenalter der Whoop-Werte ehrlich nennen (seit 2026-10-15 liefert die Brücke es unter stand.whoop). */
    private fun whoopText(stand: JSONObject): String {
        val w = stand.optJSONObject("whoop") ?: return ""
        fun zeit(k: String) = if (w.isNull(k)) null else w.optString(k).replace('T', ' ')
        val abruf = zeit("letzter_abruf") ?: return ""
        return buildString {
            append("Whoop-Stand: zuletzt abgerufen ").append(abruf).append(" Uhr")
            zeit("schlaf_ende")?.let { ende ->
                append("; neuester Schlaf endete ").append(ende).append(" Uhr")
                append(if (w.optBoolean("schlaf_vollstaendig")) " und ist fertig berechnet" else ", Erholung noch nicht fertig berechnet")
            }
            append("; Belastung und Energie von heute sind Stand ").append(abruf).append(" Uhr.\n")
        }
    }

    /**
     * Seit der Übernahme (oder auf dem Tablet, das den Stand des Handys spiegelt) rechnet Jarvis selbst ([BioAuswertung]).
     * Bis dahin bleibt Entropie Reductor über seine Brücke der Lesepfad, damit nie zwei Apps zugleich den Whoop-Zugang nutzen.
     */
    private fun eigen(): Boolean = de.frank.jarvis.data.Geraet.istTablet || de.frank.jarvis.data.Einstellungen.get(context).bioUebernommenMs > 0L

    private val auswertung by lazy { de.frank.jarvis.bio.BioAuswertung(context) }

    private fun rufeDirekt(methode: String, anfrage: JSONObject, lesend: Boolean = methode in LESEND): JSONObject =
        if (eigen()) kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { auswertung.rufe(methode, anfrage) }
        else AppBruecke.rufe(context, "Entropie Reductor", BRUECKEN, methode, anfrage, lesend = lesend)

    private fun fehler(text: String) = JSONObject().put("fehler", text)

    private inline fun JSONObject.fehlerOder(gut: (JSONObject) -> String): Ergebnis =
        optString("fehler").takeIf { it.isNotEmpty() }?.let { Ergebnis(it, fehler = true) } ?: Ergebnis(standText(this) + gut(this))

    companion object {
        /** Reine Lesemethoden: Bei einem vorübergehenden Fehler (Partner-App gerade beendet) wird einmal wiederholt. */
        // "abgleich" ist kein Lesen: nie automatisch wiederholen (jede Wiederholung wäre ein weiterer Abruf).
        private val LESEND = setOf("katalog", "tag", "auswertung", "verlauf", "trainings", "training")
        /** Was das Live-Gedächtnis im Vergleich zeigt: Franks vier Kerngrößen und was Schlaf und Erholung einordnet. */
        private val LIVE_METRIKEN = listOf("erholung", "hrv", "ruhepuls", "vo2max", "tiefschlaf_prozent", "tiefschlaf_min", "schlafdauer", "wach_min", "schlafdefizit_min", "oura_temperaturabweichung", "gewicht")
        private val BRUECKEN = listOf(
            Uri.parse("content://de.frank.entropyreducer.debug.jarvis"),
            Uri.parse("content://de.frank.entropyreducer.jarvis"),
        )
    }
}
