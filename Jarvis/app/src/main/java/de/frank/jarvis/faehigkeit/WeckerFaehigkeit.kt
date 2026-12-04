package de.frank.jarvis.faehigkeit

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Anbindung an „Genialer Wecker“ (de.frank.genialerwecker) über dessen Jarvis-Brücke (Signaturprüfung im Code):
 * Wecker lesen, stellen, ändern, schalten, den nächsten Termin auslassen und löschen.
 */
class WeckerFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "wecker"
    override val name = "Genialer Wecker"
    override val beschreibung = "Wecker lesen, stellen, ändern, aus- und einschalten und löschen."
    override val hinweise =
        "Genialer Wecker ist Franks Wecker-App. Ein Wecker hat einen Namen, eine Uhrzeit, eine Wiederholung (einmalig, täglich, Wochentage, alle X Tage, monatlich, jährlich) " +
            "und einen Weckablauf aus Schritten in fester Reihenfolge: ton (kurzes Klingelzeichen, der Standard-Piepton), aufgaben (liest die Aufgaben des Tages vor), " +
            "ideen (liest offene Ideen vor), text (liest einen eigenen Text vor), musik (Weckton oder die in der App gewählte MP3). " +
            "„In X Stunden wecken“: in_minuten statt uhrzeit, dann nicht nach dem Weckablauf fragen (Standard-MP3). Nennt Frank sonst beim Stellen keinen Weckablauf, frage kurz nach und schlage seine Standard-MP3 (ablauf musik) vor; fragt er nach den Möglichkeiten, zähle die fünf Schritte auf. " +
            "Eine MP3 wählt Frank in der App selbst aus. Wecker sind etwas anderes als Aufgaben-Erinnerungen: Sagt Frank „Wecker“, gehört es hierher."

    override fun stoerung(): String? = rufeDirekt("optionen", JSONObject()).optString("fehler").takeIf { it.isNotEmpty() }

    /** Schützt vor doppelt gestellten Weckern, wenn ChatGPT einen Aufruf nach einer Zeitüberschreitung wiederholt. */
    private var letzteAnlage: Triple<String, Long, String>? = null
    /** Antwort, wenn ein neuer Wecker ins Zeitlimit lief und unklar ist, ob er angekommen ist. */
    private val UNKLAR = "Womöglich trotzdem gestellt. Vor einem neuen Versuch mit wecker_lesen prüfen, nicht noch einmal stellen."
    private val anlageSperre = Mutex()

    /** Alle Wecker als kurzer Text, für Tagesdatenbank und Live-Gedächtnis. [mitJetzt] = false lässt die Uhrzeit weg, damit gleiche Wecker gleich aussehen. */
    suspend fun ueberblick(mitJetzt: Boolean = true): String = rufe("lesen", JSONObject()).let { a -> a.optString("fehler").takeIf { it.isNotEmpty() }?.let { "NICHT VERFÜGBAR: $it" } ?: liste(a, mitJetzt) }

    /** Rohliste der Wecker aus Genialer Wecker (id, name, uhrzeit, aktiv, naechstes_klingeln …); null, wenn die App nicht erreichbar ist. */
    suspend fun weckerRoh(): JSONArray? = rufe("lesen", JSONObject()).let { if (it.optString("fehler").isNotEmpty()) null else it.optJSONArray("wecker") }

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "wecker_lesen",
            titel = "Wecker lesen",
            beschreibung = "Jarvis: liest alle Wecker aus Franks App Genialer Wecker: Name, Uhrzeit, ob eingeschaltet, wann er das nächste Mal klingelt, Wiederholung und Weckablauf. " +
                "Nutze es für „Welche Wecker sind gestellt?“, „Wann klingelt mein Wecker?“ und um vor dem Ändern die id zu finden. Mit optionen=true kommen stattdessen die möglichen Einstellungen.",
            schema = schema("optionen" to schalter("true = die möglichen Weckschritte, Töne und Wiederholungen zeigen statt der Wecker.")),
            nurLesen = true,
        ) { a ->
            if (a.optBoolean("optionen")) rufe("optionen", JSONObject()).fehlerOder { o ->
                val schritte = o.getJSONArray("ablauf")
                "Mögliche Schritte im Weckablauf (in beliebiger Reihenfolge kombinierbar):\n" +
                    (0 until schritte.length()).joinToString("\n") { n -> schritte.getJSONObject(n).let { "- ${it.optString("id")}: ${it.optString("name")} – ${it.optString("beschreibung")}" } } +
                    "\nWiederholungen: einmalig (auch an einem bestimmten Datum), täglich, werktags, bestimmte Wochentage, alle X Tage, monatlich, jährlich." +
                    "\nÜblicher Ablauf: Franks Standard-MP3 (musik)." + (o.optString("standard_musik").takeIf { it.isNotBlank() && it != "null" }?.let { " Datei: $it." } ?: "")
            } else rufe("lesen", JSONObject()).fehlerOder(::liste)
        },
        Werkzeug(
            name = "wecker_stellen",
            titel = "Wecker stellen oder ändern",
            beschreibung = "Jarvis: stellt einen neuen Wecker in Genialer Wecker oder ändert einen vorhandenen (dann mit id oder suche; nur die genannten Felder ändern sich). " +
                "Beispiele: „Stelle einen Wecker ‚Erinnerung an Manu‘ für morgen 8:30 Uhr“ → name, uhrzeit 08:30, datum morgen. „Jeden Tag um 7:30 Uhr“ → wiederholung taeglich. " +
                "„Weck mich in 10 Stunden“ oder „Wecker in 9 Stunden 30“ → nur in_minuten (600 bzw. 570), keine uhrzeit: Die App rechnet ab genau jetzt und stellt einen einmaligen Schlafzeitwecker mit Franks Standard-MP3; dafür NICHT nach dem Weckablauf fragen. " +
                "Zum Aus- oder Einschalten nur aktiv angeben, zum Auslassen des nächsten Termins naechsten_auslassen. " +
                "WICHTIG bei einem NEUEN Wecker mit uhrzeit: Nennt Frank keinen Weckablauf, frage zuerst nach („Wie soll der Wecker dich wecken? Üblich ist deine Standard-MP3.“ → ablauf [\"musik\"]) und rufe erst dann auf.",
            schema = schema(
                "id" to text("Nur beim Ändern: id des Weckers aus wecker_lesen."),
                "suche" to text("Nur beim Ändern, statt id: Wort aus dem Namen des Weckers."),
                "name" to text("Name des Weckers, zum Beispiel „Erinnerung an Manu“."),
                "uhrzeit" to text("Weckzeit als HH:MM (24 Stunden). Pflicht bei einem neuen Wecker, außer mit in_minuten."),
                "in_minuten" to zahl("Für „in X Stunden/Minuten wecken“: Dauer ab jetzt in Minuten (zum Beispiel 10 Stunden = 600). Statt uhrzeit; die App berechnet die Weckzeit selbst."),
                "datum" to text("Für einen einmaligen Wecker an einem bestimmten Tag: heute, morgen, uebermorgen oder JJJJ-MM-TT. Auch Startdatum bei intervall, monatlich, jaehrlich."),
                "wiederholung" to text("einmalig (Vorgabe), taeglich, werktags, wochenende, wochentage, intervall, monatlich, jaehrlich.", listOf("einmalig", "taeglich", "werktags", "wochenende", "wochentage", "intervall", "monatlich", "jaehrlich")),
                "wochentage" to textListe("Bei wiederholung=wochentage: Montag, Dienstag, … (oder 1 bis 7, 1 = Montag)."),
                "intervall_tage" to zahl("Bei wiederholung=intervall: alle wie viele Tage."),
                "ablauf" to textListe("Weckablauf in der gewünschten Reihenfolge aus: ton, aufgaben, ideen, text, musik. Beispiel: [\"ton\", \"aufgaben\"]."),
                "text" to text("Nur für den Schritt text: was der Wecker vorlesen soll."),
                "lampe" to schalter("true = beim Klingeln geht die Schlafzimmerlampe mit dem Wecklicht an, false = nie. Nur wenn Frank es ausdrücklich sagt; Tagschicht, Nachtschicht, Sonnenaufgang und Schlafzeitwecker haben es automatisch, andere Wecker nicht."),
                "lautstaerke" to zahl("Lautstärke 1 bis 100, nur wenn genannt."),
                "schlummer_minuten" to zahl("Länge der Schlummerpause in Minuten, nur wenn genannt."),
                "aktiv" to schalter("false = ausschalten, true = einschalten. Beim Stellen ist er an."),
                "naechsten_auslassen" to schalter("true = nur den nächsten Termin eines wiederholenden Weckers auslassen."),
            ),
            nurLesen = false,
        ) { a ->
            // id 0 oder leer heißt bei vielen Modellen „nicht angegeben“: dann ein neuer Wecker.
            val aendert = a.idGesetzt() || a.optString("suche").isNotBlank()
            if (!aendert) {
                val schluessel = listOf(a.optString("name").trim().lowercase(), a.optString("uhrzeit"), a.optString("datum"), a.optString("wiederholung"), a.optJSONArray("wochentage")?.toString().orEmpty(), a.optInt("in_minuten", 0).toString()).joinToString("|")
                // Gesperrt, weil der Tunnel Aufrufe parallel abarbeitet: Ein wiederholter Aufruf wartet, bis der erste fertig ist.
                return@Werkzeug anlageSperre.withLock {
                    letzteAnlage?.let { (alt, zeit, antwort) ->
                        if (alt == schluessel && System.currentTimeMillis() - zeit < 90_000)
                            return@Werkzeug if (antwort == UNKLAR) Ergebnis(antwort, fehler = true) else Ergebnis("$antwort (War bereits gestellt, nicht doppelt angelegt.)")
                    }
                    // Ohne die leere id (0, „“), sonst hielte die Wecker-App den neuen Wecker womöglich für eine Änderung.
                    val antwort = rufe("stellen", JSONObject(a.toString()).apply { remove("id") })
                    // Zeitlimit: Der Wecker kam womöglich trotzdem an. Schlüssel merken, damit ein Wiederholungsversuch nicht doppelt stellt.
                    if (antwort.optBoolean(AppBruecke.ZEITLIMIT)) {
                        letzteAnlage = Triple(schluessel, System.currentTimeMillis(), UNKLAR)
                        return@Werkzeug Ergebnis(antwort.optString("fehler") + " " + UNKLAR, fehler = true)
                    }
                    pruefe(antwort, a, neu = true, lesen = null) { "Wecker gestellt: " + satz(it) + planung(antwort, it) }.also {
                        // Angenommen, aber nicht bestätigt: wie beim Zeitlimit sperren, damit ein Wiederholungsversuch nicht doppelt stellt.
                        // Gemeldet (auch mit Abweichung) = sicher gespeichert; ohne Meldung unklar.
                        if (!it.fehler || antwort.optJSONObject("wecker") != null) letzteAnlage = Triple(schluessel, System.currentTimeMillis(), it.text)
                        else if (antwort.optString("fehler").isEmpty()) letzteAnlage = Triple(schluessel, System.currentTimeMillis(), UNKLAR)
                    }
                }
            }
            mitWecker(a) { id ->
                val felder = JSONObject(a.toString()).apply { remove("suche"); remove("naechsten_auslassen"); put("id", id) }
                when {
                    a.optBoolean("naechsten_auslassen") -> rufe("auslassen", JSONObject().put("id", id)).let { antwort ->
                        pruefe(antwort, JSONObject(), neu = false, lesen = id, extra = { w -> if (w.optString("ausgelassen_bis").isBlank()) "nächster Termin: nicht als ausgelassen gemeldet" else null }) { "Nächster Termin ausgelassen: " + satz(it) }
                    }
                    // Nur an oder aus: der schlanke Weg, der den Rest unberührt lässt.
                    a.has("aktiv") && felder.length() == 2 -> rufe("schalten", felder).let { antwort ->
                        pruefe(antwort, a, neu = false, lesen = id) { (if (a.optBoolean("aktiv")) "Eingeschaltet: " else "Ausgeschaltet: ") + satz(it) }
                    }
                    else -> rufe("stellen", felder).let { antwort -> pruefe(antwort, a, neu = false, lesen = id) { "Wecker geändert: " + satz(it) + planung(antwort, it) } }
                }
            }
        },
        Werkzeug(
            name = "wecker_loeschen",
            titel = "Wecker löschen",
            beschreibung = "Jarvis: löscht einen Wecker endgültig aus Genialer Wecker. Nur wenn Frank das Löschen eindeutig verlangt; zum Pausieren reicht wecker_stellen mit aktiv=false.",
            schema = schema("id" to text("id des Weckers aus wecker_lesen."), "suche" to text("Statt id: Wort aus dem Namen des Weckers.")),
            nurLesen = false,
            loeschend = true,
        ) { a ->
            mitWecker(a) { id ->
                Ergebnispruefung.pruefe(rufe("loeschen", JSONObject().put("id", id)), "geloescht", emptyList(), "wecker_lesen") { "Gelöscht: Wecker „${it.optString("name")}“." }
            }
        },
    )

    /** Der Dienst an dem Tag, an dem der Wecker als Nächstes klingelt – damit auffällt, wenn Wecker und Dienst nicht zusammenpassen. */
    private fun dienstDazu(antwort: JSONObject): String {
        val wann = antwort.optJSONObject("wecker")?.takeIf { !it.isNull("naechstes_klingeln") }?.optString("naechstes_klingeln") ?: return ""
        val tag = runCatching { java.time.LocalDate.parse(wann.take(10)) }.getOrNull() ?: return ""
        val lage = runCatching { Register.alle(context).filterIsInstance<KalenderFaehigkeit>().firstOrNull()?.lage(tag) }.getOrNull() ?: return ""
        return "\nMITGEDACHT (nur erwähnen, wenn Wecker und Tag nicht zusammenpassen): Am Tag des nächsten Klingelns gilt: ${lage.dienstText}."
    }

    /** Dienst am Tag des nächsten Klingelns und der Hinweis der App. Ob der Wecker geplant ist, prüft [pruefe]. */
    private fun planung(antwort: JSONObject, wecker: JSONObject): String = dienstDazu(JSONObject().put("wecker", wecker)) +
        antwort.optString("hinweis").takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()

    /**
     * Ergebnisprüfung ([Ergebnispruefung]): bestätigt nur, was die App mit dem gemeldeten Wecker zurückgibt (Uhrzeit, Name, an/aus,
     * eingeschaltet auch wirklich geplant). [lesen] = id zum gezielten Nachlesen bei unklarer Antwort; null = kein Nachlesen (neuer Wecker
     * ohne id, dort sperrt [letzteAnlage] Wiederholungen).
     */
    private suspend fun pruefe(antwort: JSONObject, a: JSONObject, neu: Boolean, lesen: String?, extra: (JSONObject) -> String? = { null }, gut: (JSONObject) -> String): Ergebnis {
        val soll = listOf(
            Ergebnispruefung.Soll("uhrzeit", if (a.gesetzt("uhrzeit")) Ergebnispruefung.uhrzeit(a.optString("uhrzeit")) else null, "Uhrzeit"),
            // Die App kürzt Namen auf 60 Zeichen.
            Ergebnispruefung.Soll("name", a.optString("name").trim().take(60).takeIf { a.gesetzt("name") }, "Name"),
            // Ein neuer Wecker ist eingeschaltet, wenn nichts anderes verlangt ist.
            Ergebnispruefung.Soll("aktiv", if (a.has("aktiv")) a.optBoolean("aktiv").toString() else if (neu) "true" else null, "Eingeschaltet"),
        )
        val nachlesen: (suspend () -> JSONObject?)? = lesen?.let { id -> suspend { Ergebnispruefung.nachId(rufe("lesen", JSONObject()).optJSONArray("wecker"), id) } }
        return Ergebnispruefung.pruefe(antwort, "wecker", soll, "wecker_lesen", nachlesen, extra = { w ->
            extra(w) ?: if (w.optBoolean("aktiv") && !antwort.optBoolean("geplant", true)) "eingeschaltet, aber nicht im System geplant (klingelt womöglich nicht; in der Wecker-App nachsehen)" else null
        }, neu = neu, gut = gut)
    }

    private suspend fun mitWecker(a: JSONObject, dann: suspend (String) -> Ergebnis): Ergebnis {
        if (a.idGesetzt()) return dann(a.optString("id").trim())
        val suche = a.optString("suche").trim().lowercase()
        if (suche.isEmpty()) return Ergebnis("Es fehlt die id oder ein Suchwort für den Wecker.", fehler = true)
        val alle = rufe("lesen", JSONObject())
        alle.optString("fehler").takeIf { it.isNotEmpty() }?.let { return Ergebnis(it, fehler = true) }
        val wecker = alle.optJSONArray("wecker") ?: JSONArray()
        val treffer = (0 until wecker.length()).map { wecker.getJSONObject(it) }.filter { suche in it.optString("name").lowercase() || suche in it.optString("uhrzeit") }
        return when (treffer.size) {
            0 -> Ergebnis("Kein Wecker passt zu „$suche“.\n" + liste(alle), fehler = true)
            1 -> dann(treffer.first().getString("id"))
            else -> Ergebnis("Mehrere Wecker passen zu „$suche“. Frage Frank, welcher gemeint ist, und rufe dann mit der id auf:\n" + treffer.joinToString("\n") { "- " + satz(it) }, fehler = true)
        }
    }

    private fun satz(w: JSONObject): String = buildString {
        append("„").append(w.optString("name")).append("“ um ").append(w.optString("uhrzeit")).append(" Uhr, ").append(w.optString("wiederholung"))
        append(if (w.optBoolean("aktiv")) ", eingeschaltet" else ", AUSGESCHALTET")
        if (w.optBoolean("lampe")) append(", mit Schlafzimmerlampe")
        if (!w.isNull("naechstes_klingeln")) append(", klingelt als Nächstes ").append(w.optString("naechstes_klingeln").replace('T', ' '))
        val ablauf = w.optJSONArray("ablauf")
        if (ablauf != null && ablauf.length() > 0) append(", Ablauf: ").append((0 until ablauf.length()).joinToString(" → ") { ablauf.optString(it) })
        if (w.optString("text").isNotBlank()) append(", Text: „").append(w.optString("text").take(120)).append("“")
        if (w.optString("ausgelassen_bis").isNotBlank()) append(", ausgelassen bis ").append(w.optString("ausgelassen_bis"))
        if (w.optString("hinweis").isNotBlank()) append(", Hinweis: ").append(w.optString("hinweis"))
        append(" [id ").append(w.optString("id")).append("]")
    }

    private fun liste(antwort: JSONObject, mitJetzt: Boolean = true): String {
        val wecker = antwort.optJSONArray("wecker") ?: JSONArray()
        if (wecker.length() == 0) return "Es ist kein Wecker angelegt."
        return (if (mitJetzt) "Jetzt ist ${antwort.optString("jetzt").replace('T', ' ')}. " else "") + "${wecker.length()} Wecker:\n" + (0 until wecker.length()).joinToString("\n") { "- " + satz(wecker.getJSONObject(it)) }
    }

    private suspend fun rufe(methode: String, anfrage: JSONObject): JSONObject = AppBruecke.unterbrechbar { rufeDirekt(methode, anfrage) }

    private fun rufeDirekt(methode: String, anfrage: JSONObject): JSONObject =
        AppBruecke.rufe(context, "Genialer Wecker", BRUECKE, methode, anfrage, lesend = methode in LESEND)

    private fun fehler(text: String) = JSONObject().put("fehler", text)

    private inline fun JSONObject.fehlerOder(gut: (JSONObject) -> String): Ergebnis =
        optString("fehler").takeIf { it.isNotEmpty() }?.let { Ergebnis(it, fehler = true) } ?: Ergebnis(gut(this))

    companion object {
        private val LESEND = setOf("lesen", "optionen")
        private val BRUECKE: Uri = Uri.parse("content://de.frank.genialerwecker.jarvis")
    }
}
