package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.data.Gespraeche
import de.frank.jarvis.data.GespeicherteNachricht
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Bringt Meldungen eines Programmierauftrags in das Jarvis-Gespräch, aus dem er gestartet wurde.
 *
 * [aktivesGespraech] setzt das Gespräch in der App, solange Jarvis auf eine Frage von Frank antwortet; startet in dieser
 * Zeit ein Programmierauftrag, merkt sich das Auftragsbuch das Gespräch. Aufträge aus ChatGPT bekommen ein eigenes ([neuesGespraech]).
 * Ist das Gespräch gerade in der App offen, fügt die App die Nachricht selbst an ([empfaenger]); sonst wird sie an die
 * gespeicherte Gesprächsdatei gehängt und erscheint beim nächsten Öffnen.
 */
object ProgrammierChat {
    /** Nachrichtenart einer kurzen Statusmeldung der Sitzung (App gefunden, Bau, Push, ✅ Fertig, ❌ Problem): Punkt, keine Leiste. */
    const val ART_STATUS = "programmieren"

    /** Nachrichtenart des ausführlichen Abschlussberichts am Zugende (Stand „info“ vom Hook): volle Aktionsleiste. */
    const val ART_BERICHT = "programmierbericht"

    /** Nachrichtenart eines Bildes, das Jarvis im Gespräch erzeugt hat: groß im Chat, mit „In Ablage verschieben“. */
    const val ART_BILD = "bild"

    /** Modellwahl vor dem Start am Rechner: Karte mit „Opus 5.6“ und „Sol 6.2“, Kontext {wahl_id, app}. */
    const val ART_MODELLWAHL = "modellwahl"

    /** Nachrichtenart des Ergebnisses eines Hintergrund-Agenten, das in sein Gespräch zurückkommt (Bericht samt Bildern). */
    const val ART_AGENT = "agentenergebnis"

    /** Absender einer Meldung im Auftragsgespräch: was die Sitzung meldet oder tut, auch wenn Jarvis es nur weiterleitet. */
    const val VON_PROGRAMMIERER = "Programmierer"

    /** Absender für Jarvis' eigene Aussagen und Aktionen (Start, Nachtrag übergeben, Sitzung arbeitet wieder). */
    const val VON_JARVIS = "Jarvis"

    /** Absender einer Antwort von Frank, die die Sitzung zurückmeldet („Antwort von Frank: …“). */
    const val VON_FRANK = "Frank"

    private const val ANTWORT_VON_FRANK = "Antwort von Frank: "

    /**
     * Das Symbol (Emoji samt Variations-, Verbinde- und Hautton-Zeichen) am Anfang eines Teils, leer = keins. Zählt auch
     * „ℹ️“, „‼️“ oder „#️⃣“, deren Grundzeichen Buchstabe oder Satzzeichen ist: Mit U+FE0F oder U+20E3 dahinter sind sie Emoji.
     */
    private fun symbolVorn(teil: String): String {
        fun zusatz(c: Int) = c == 0xFE0F || c == 0x200D || c == 0x20E3 || c in 0x1F3FB..0x1F3FF || c in 0xE0020..0xE007F
        fun grund(c: Int) = c > 0x7F && Character.getType(c).toByte().let { it == Character.OTHER_SYMBOL || it == Character.MATH_SYMBOL } || c in 0x1F1E6..0x1F1FF
        var i = 0
        while (i < teil.length) {
            val c = teil.codePointAt(i)
            val n = i + Character.charCount(c)
            val emoji = grund(c) || (n < teil.length && teil.codePointAt(n).let { it == 0xFE0F || it == 0x20E3 })
            if (zusatz(c) && i > 0 || emoji && (i == 0 || teil.codePointBefore(i) == 0x200D)) i = n else break
        }
        return teil.substring(0, i)
    }

    /** Eine Meldung: Symbol, Absender, Inhalt. Ohne eigenes Symbol gilt [ersatz]; „Antwort von Frank“ bekommt Frank als Absender. */
    fun zeile(absender: String, teil: String, ersatz: String): String {
        val eigenes = symbolVorn(teil.trim())
        val symbol = eigenes.ifEmpty { ersatz }
        val inhalt = teil.trim().substring(eigenes.length).trim()
        val (von, rest) = if (absender == VON_PROGRAMMIERER && inhalt.startsWith(ANTWORT_VON_FRANK)) VON_FRANK to "Antwort: " + inhalt.removePrefix(ANTWORT_VON_FRANK)
            else absender to inhalt
        return listOf(symbol, von).filter { it.isNotEmpty() }.joinToString(" ") + if (rest.isEmpty()) "" else " · $rest"
    }

    /**
     * Meldungen im Auftragsgespräch, je Teil eine ([zeile]). Der Hook bündelt Dateiänderungen, Bau, Commit, Push und
     * Installation mit „ · “ zu einer Meldung, jeder Teil mit eigenem Symbol; nur diese Bündel werden getrennt. Texte der
     * Sitzung (💬) und Jarvis' eigene Sätze bleiben ganz, auch wenn darin „ · “ mit einem Emoji steht. Leerer Text ergibt
     * trotzdem eine Zeile (Symbol und Absender), damit ein Ende oder Fehler nie fehlt. Früher stand hier der App-Name vorn,
     * bei Jarvis-Aufträgen also „Jarvis“ auch vor allem, was der Programmierer meldete.
     */
    fun zeilen(absender: String, text: String, ersatz: String): List<String> {
        val ganz = text.trim()
        val buendel = absender == VON_PROGRAMMIERER && !ganz.startsWith("💬")
        val teile = if (!buendel) listOf(ganz) else ganz.split(" · ").fold(mutableListOf<String>()) { liste, teil ->
            // Nur an einem neuen Symbol mit Leerzeichen dahinter trennen; ein „ · “ mitten im Inhalt bleibt stehen.
            val sym = symbolVorn(teil)
            if (liste.isEmpty() || sym.isEmpty() || !teil.startsWith("$sym ")) {
                if (liste.isEmpty()) liste += teil else liste[liste.lastIndex] = liste.last() + " · " + teil
            } else liste += teil
            liste
        }
        return teile.filter { it.isNotBlank() }.ifEmpty { listOf("") }.map { zeile(absender, it, ersatz) }
    }

    @Volatile var aktivesGespraech: String? = null

    /**
     * Die Kennung des Gesprächs im Koroutinen-Kontext der laufenden Antwort. Arbeiten mehrere Gespräche gleichzeitig, findet
     * ein Programmierauftrag so sein eigenes Gespräch; [aktivesGespraech] bleibt der Ersatz für Aufrufer ohne Kennung.
     */
    class GespraechKennung(val id: String) : kotlin.coroutines.AbstractCoroutineContextElement(GespraechKennung) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<GespraechKennung>
    }

    /**
     * Markiert einen Aufruf, der über das Plugin kommt (ChatGPT, aber auch jeder andere MCP-Client wie Claude; der Relay unterscheidet sie nicht). Ein Programmierauftrag von dort hat kein Jarvis-Gespräch;
     * er bekommt dann ein eigenes neues, wie eine Programmier-Session aus der App (nicht das gerade offene Gespräch).
     */
    class AusChatGpt : kotlin.coroutines.AbstractCoroutineContextElement(AusChatGpt) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<AusChatGpt>
    }

    /**
     * Franks eigene Worte der laufenden Runde im Koroutinen-Kontext: daran prüft programmier_nachtrag, ob Frank einen Nachtrag
     * wirklich ausdrücklich verlangt hat, statt der Deutung des Modells zu folgen. [streng] im Standard-Chat (getippt oder
     * eingesprochen): nur diese Worte zählen. Im Live-Modus ist die Mitschrift unsicher; dort zählen auch die Worte des Modells.
     * [aktuell] = nur Franks Nachricht dieser Runde, [vorher] = seine vorige, [angebot] = Jarvis' letzte Antwort davor
     * (für die Agenten-Prüfung in agent_starten, [SuchRegel.darfStarten]), [vorschlag] = ob Frank gerade einem Programmier-Angebot
     * von Jarvis zustimmt ([VorschlagRegel.stand], aus dem gespeicherten Gespräch).
     */
    class FranksWorte(val text: String, val streng: Boolean, val aktuell: String = text, val vorher: String? = null, val angebot: String? = null,
                      val vorschlag: String = VorschlagRegel.KEIN, val frage: Int = -1) : kotlin.coroutines.AbstractCoroutineContextElement(FranksWorte) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<FranksWorte>
    }

    /** Franks Anhänge dieser Runde: Sie gehen an der Modellantwort vorbei direkt an die Programmier-Sitzung (programmieren, programmier_nachtrag). */
    class AuftragsAnhaenge(val liste: List<de.frank.jarvis.data.Anhang>) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        /** Schon an eine Sitzung gegangen: Ein weiterer Auftrag derselben Runde bekommt sie nicht auch noch. */
        @Volatile var verbraucht = false
        /** Schon mit einem Nachtrag gegangen: Weitere Nachträge derselben Runde („an beide Sessions“) bekommen sie auch, ein neuer Auftrag nicht. */
        @Volatile var anNachtrag = false
        companion object Key : kotlin.coroutines.CoroutineContext.Key<AuftragsAnhaenge>
    }

    /** Pfade, die schon an eine Sitzung gingen: Eine Folgerunde (Jarvis fragte erst zurück) nimmt nur noch die übrigen mit. */
    private val uebertragen = java.util.Collections.synchronizedSet(HashSet<String>())
    fun alsUebertragen(pfade: List<String>) { uebertragen.addAll(pfade) }
    fun nochNichtUebertragen(pfad: String) = pfad !in uebertragen

    /** Anfang der ersten Nachricht eines eigenen Auftrags-Gesprächs: Sie ist der Auftrag, nicht Franks Wort an Jarvis. */
    const val AUFTRAG_VORSPANN = "An den Programmierer ("
    private const val PLUGIN_VORSPANN = "Über das Jarvis-Plugin (ChatGPT/MCP) an den Programmierer ("

    fun istAuftragsVorspann(text: String) = text.startsWith(AUFTRAG_VORSPANN) || text.startsWith(PLUGIN_VORSPANN)

    /**
     * Legt für einen Programmierauftrag ein eigenes Gespräch an: Franks Auftrag als erste Nachricht, fester Titel. Aus ChatGPT
     * immer, in der App für eine ausdrücklich neue Session oder wenn das Gespräch schon einen Auftrag hat ([ueberPlugin] false).
     * Leer = ließ sich nicht anlegen (dann läuft der Auftrag ohne Gespräch, wie bisher). [ausGespraech]: das Gespräch, aus dem
     * der Auftrag kam; gehört es zu einem Projekt, kommt das neue Gespräch in dasselbe Projekt.
     */
    fun neuesGespraech(context: Context, app: String, auftrag: String, ueberPlugin: Boolean = true, ausGespraech: String = ""): String {
        val id = Gespraeche.neueId()
        val erste = GespeicherteNachricht(true, (if (ueberPlugin) PLUGIN_VORSPANN else AUFTRAG_VORSPANN) + "$app):\n\n$auftrag")
        val projekt = if (ausGespraech.isEmpty()) "" else Gespraeche.laden(context, ausGespraech)?.first?.projekt.orEmpty()
        Gespraeche.speichern(context, id, System.currentTimeMillis(), listOf(erste), projekt = projekt, programmierung = true) ?: return ""
        Gespraeche.umbenennen(context, id, "Programmieren: $app" + if (ueberPlugin) " (über ChatGPT/MCP)" else "")
        return id
    }

    /** Titelanfang des Gesprächs einer am PC direkt gestarteten Sitzung; daran erkennt auch die Leiste sie („Gestartet auf dem PC“, lila). */
    const val LOKAL_TITEL = "Gestartet auf dem PC: "

    fun istLokal(titel: String) = titel.startsWith(LOKAL_TITEL)

    /**
     * Gespräch für eine am PC oder Mac direkt gestartete Sitzung (nicht über Jarvis): unter „Programmierung“, Titel
     * „Gestartet auf dem PC: <Name> (<Rechner>)“. Leer = ließ sich nicht anlegen. [start]: erstes Lebenszeichen, auch wenn es erst später ankam.
     */
    fun lokalesGespraech(context: Context, name: String, rechner: String, id: String = Gespraeche.neueId(), start: Long = System.currentTimeMillis()): String {
        if (Gespraeche.vorhanden(context, id)) return id
        val bei = if (rechner.isNotEmpty()) " ($rechner)" else ""
        val erste = GespeicherteNachricht(false, "💻 $VON_JARVIS · Gestartet auf dem PC$bei, nicht über Jarvis. Löschen entfernt die Sitzung nur aus Jarvis, am PC läuft sie weiter.", ART_STATUS)
        Gespraeche.speichern(context, id, start, listOf(erste), programmierung = true, arbeitszeit = start) ?: return ""
        Gespraeche.umbenennen(context, id, LOKAL_TITEL + name + bei)
        return id
    }

    /** Ob die Sitzung eines Auftrags gerade arbeitet, je Gespräch: für die drehende Anzeige unter der letzten Nachricht. [lokal]: am PC gestartet (lila). [wartet]: worauf sie gerade wartet, als Satz für die Leiste (leer = auf nichts), gültig bis [wartetBis]. */
    data class Aktivitaet(val app: String, val arbeitet: Boolean, val zuletzt: Long, val schritt: String, val start: Long = 0L, val lokal: Boolean = false,
                          val lage: String = "", val wartet: String = "", val wartetBis: Long = 0L) {
        /**
         * Arbeitet sie noch? Ohne Lebenszeichen seit [STILL_MS] nicht mehr: eine geschlossene Sitzung meldet kein Zugende. Auch nicht,
         * wenn der Abgleich mit dem Server sie als beendet oder nicht überprüfbar führt ([lage]).
         */
        fun arbeitetJetzt(jetzt: Long = System.currentTimeMillis()) = arbeitet && lage.isEmpty() && jetzt - zuletzt < STILL_MS

        /** Als arbeitend geführt, aber Server oder Rechner gerade nicht erreichbar: weder „läuft“ noch „beendet“ zeigen. */
        fun nichtPruefbar() = arbeitet && lage == ProgrammierFaehigkeit.LAGE_UNKLAR

        /** Steht an einer Rückfrage, einer Anmeldung oder Störung oder ihrem unbestätigten Start und arbeitet danach weiter (siehe Auftragsbuch.warten). */
        fun wartetAufFrank(jetzt: Long = System.currentTimeMillis()) =
            wartet.isNotEmpty() && lage != ProgrammierFaehigkeit.LAGE_BEENDET && jetzt < wartetBis

        /** Noch nicht zu Ende: arbeitet, wartet auf Frank oder ihr Stand ist gerade nicht prüfbar. Diese stehen in der Leiste unten. */
        fun laeuftNoch(jetzt: Long = System.currentTimeMillis()) = arbeitetJetzt(jetzt) || nichtPruefbar() || wartetAufFrank(jetzt)
    }

    /** Hinweis für eine Sitzung, deren Stand der Abgleich gerade nicht prüfen kann. */
    const val NICHT_PRUEFBAR = "Status nicht überprüfbar, Rechner oder Server gerade nicht erreichbar"

    /** Länger als der längste Werkzeugaufruf ohne Puls (Bash bis 10 min). */
    const val STILL_MS = 20 * 60_000L

    private val _aktivitaet = MutableStateFlow<Map<String, Aktivitaet>>(emptyMap())
    val aktivitaet: StateFlow<Map<String, Aktivitaet>> = _aktivitaet

    fun setze(gespraech: String, a: Aktivitaet) {
        if (gespraech.isEmpty()) return
        // Atomar: Puls vom Relay und Meldungen der Werkzeuge kommen auf verschiedenen Fäden.
        _aktivitaet.update { it + (gespraech to a) }
    }

    /** Setzt die offene App: true = sie hat die Nachricht übernommen (Gespräch ist gerade offen). */
    @Volatile var empfaenger: ((gespraech: String, nachricht: GespeicherteNachricht) -> Boolean)? = null

    /** true = die offene App hat die Nachricht übernommen, false = sie ging direkt in die Gesprächsdatei. [zeit]: wann sie entstand (0 = jetzt). */
    fun poste(context: Context, gespraech: String, text: String, art: String, kontext: String = "", anhaenge: List<String> = emptyList(), vonMir: Boolean = false, zeit: Long = 0L): Boolean {
        val nachricht = GespeicherteNachricht(vonMir, text, art, kontext, anhaenge, zeit = zeit)
        if (runCatching { empfaenger?.invoke(gespraech, nachricht) }.getOrNull() == true) return true
        Gespraeche.anhaengen(context, gespraech, nachricht)
        // Der Bericht eines Agenten kommt erst nach seinem Ende (nach dem Mailversand auch deutlich später): Die Leiste ordnet danach neu.
        if (art == ART_AGENT) runCatching { de.frank.jarvis.abgleich.GedaechtnisAbgleich.beiGespraechen?.invoke() }
        return false
    }

    /**
     * Ändert eine Rückfrage im offenen Gespräch der App (Stand, Antwort, Entwurf): null = das Gespräch ist gerade nicht offen,
     * sonst true, wenn die Rückfrage darin steht. [aenderung] bekommt eine Kopie des Kontexts und liefert false für „nichts ändern“.
     */
    @Volatile var aendern: ((gespraech: String, frageId: String, aenderung: (org.json.JSONObject) -> Boolean) -> Boolean?)? = null

    /** Ändert eine Rückfrage, im offenen Gespräch oder in der Datei. true = sie steht im Gespräch. */
    fun rueckfrageAendern(context: Context, gespraech: String, frageId: String, aenderung: (org.json.JSONObject) -> Boolean): Boolean {
        runCatching { aendern?.invoke(gespraech, frageId, aenderung) }.getOrNull()?.let { return it }
        return Gespraeche.rueckfrageAendern(context, gespraech, frageId, aenderung)
    }

    /** Setzt den Stand einer Rückfrage (siehe [RueckfrageStand]) samt Antworttext und Grund. */
    fun rueckfrageStand(context: Context, gespraech: String, frageId: String, stand: String, antwort: String = "", grund: String = ""): Boolean =
        rueckfrageAendern(context, gespraech, frageId) { k ->
            // Ein endgültiger Ausgang wird nie zurückgedreht (spät eintreffende Meldungen, Abgleich mit dem Server).
            if (RueckfrageStand.endgueltig(k.optString("status")) && !RueckfrageStand.endgueltig(stand)) return@rueckfrageAendern false
            if (k.optString("status") == stand && k.optString("antwort") == antwort.ifEmpty { k.optString("antwort") }) return@rueckfrageAendern false
            k.put("status", stand).put("beantwortet", stand in RueckfrageStand.BEANTWORTET_ALLE).put("seit", System.currentTimeMillis() / 1000)
            if (antwort.isNotEmpty()) k.put("antwort", antwort)
            if (grund.isNotEmpty()) k.put("grund", grund) else k.remove("grund")
            true
        }
}

/**
 * Die Aufgabe der Sitzung über einer Rückfrage (Kontext „aufgabe“): Bei mehreren gleichzeitigen Aufträgen sieht Frank so, zu
 * welchem die Frage gehört. Schon beim Eintreffen gekürzt, denn der Kontext geht mit dem Verlauf an das Modell. Den ganzen Text
 * zum Aufklappen holt die Ansicht über die Auftragskennung ([AuftragsVolltext]), er kommt nie in den Kontext.
 */
object RueckfrageAufgabe {
    private const val GRENZE = 240
    private val LEER = Regex("\\s+")
    private val LEER_IN_ZEILE = Regex("[ \\t]+")
    private val ZIEL = Regex("^[*_\\s]*ziel(?: und ergebnis)?\\s*:[*_\\s]*", RegexOption.IGNORE_CASE)
    // Satzende: mindestens drei Buchstaben davor (kein „z.“, „u.“, „1.8.“), danach ein Großbuchstabe.
    private val SATZENDE = Regex("(?<=[\\p{L}]{3})[.!?](?=\\s+[\\p{Lu}])")
    private val ABKUERZUNGEN = setOf("bzw", "usw", "etc", "ggf", "evtl", "inkl", "vgl", "bspw", "zzgl", "max", "min", "ca")

    /** Aus dem Auftrag des Auftragsbuchs; ist schon ein Nachtrag in der Sitzung (zugestellt oder bearbeitet), der jüngste davon. */
    fun aus(eintrag: org.json.JSONObject): String {
        val l = eintrag.optJSONArray("nachtraege")
        val nachtrag = l?.let { (l.length() - 1 downTo 0).mapNotNull { l.optJSONObject(it) }.firstOrNull { it.optString("stand") in setOf("zugestellt", "bearbeitet") } }
        return nachtrag?.let { "Nachtrag: " + kurz(it.optString("text")) } ?: kurz(eintrag.optString("auftrag"))
    }

    /** Der ganze Text zu [angezeigt] (Ergebnis von [aus]); [auftrag] ist der ungekürzte Auftrag. Leer, wenn er nicht mehr vorliegt. */
    fun vollZu(eintrag: org.json.JSONObject?, auftrag: String, angezeigt: String): String {
        if (!angezeigt.startsWith("Nachtrag: ")) return voll(auftrag)
        val l = eintrag?.optJSONArray("nachtraege") ?: return ""
        val text = (l.length() - 1 downTo 0).mapNotNull { l.optJSONObject(it)?.optString("text") }.firstOrNull { "Nachtrag: " + kurz(it) == angezeigt } ?: return ""
        return voll(text).let { if (it.isEmpty()) "" else "Nachtrag: $it" }
    }

    private fun zusammen(auftrag: String, einzeilig: Boolean): String {
        val leer = if (einzeilig) LEER else LEER_IN_ZEILE
        val teile = auftrag.split(" ; ").map { it.replace(leer, " ").trim().replace(ZIEL, "") }.filter { it.isNotEmpty() }
        return if (teile.size > 1) teile.mapIndexed { i, t -> "${i + 1}) $t" }.joinToString(if (einzeilig) " " else "\n") else teile.firstOrNull().orEmpty()
    }

    /** Der ungekürzte Auftrag zum Lesen, mit Zeilenumbrüchen; leer, wenn er in die Kurzfassung ganz hineinpasst. */
    fun voll(auftrag: String): String =
        if (zusammen(auftrag, einzeilig = true).length <= GRENZE) "" else zusammen(auftrag, einzeilig = false).replace("\r", "").replace("**", "")

    /** Ganze Sätze bis etwa [GRENZE] Zeichen, ohne „Ziel:“ davor; mehrere Aufgaben („ ; “) als „1) … 2) …“; gekürzt mit „ …“. */
    fun kurz(auftrag: String): String {
        val text = zusammen(auftrag, einzeilig = true)
        if (text.length <= GRENZE) return text
        val ende = SATZENDE.findAll(text).map { it.range.last }
            .filter { it < GRENZE && text.substring(0, it).substringAfterLast(' ').lowercase() !in ABKUERZUNGEN }.lastOrNull() ?: -1
        return (if (ende >= 80) text.substring(0, ende + 1) else text.take(GRENZE).substringBeforeLast(' ')) + " …"
    }
}

/**
 * Der ungekürzte Auftragstext je Auftrag, nur zum Lesen in der App: Im Auftragsbuch steht er höchstens 1.500 Zeichen lang, und
 * das Buch wird bei jeder Meldung neu geschrieben. Eigene kleine Dateien, die neuesten 60 bleiben (wie im Auftragsbuch).
 */
object AuftragsVolltext {
    private const val BEHALTEN = 60

    private fun ordner(context: Context) = java.io.File(context.filesDir, "auftragstexte")

    fun speichern(context: Context, id: String, text: String) {
        runCatching {
            val o = ordner(context).apply { mkdirs() }
            java.io.File(o, id).writeText(text)
            o.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(BEHALTEN).forEach { it.delete() }
        }.onFailure { de.frank.jarvis.observability.Logbuch.fehler("Auftragstext nicht gespeichert", it) }
    }

    fun lesen(context: Context, id: String): String? = runCatching { java.io.File(ordner(context), id).takeIf { id.isNotEmpty() && it.isFile }?.readText() }.getOrNull()
}

/**
 * Stände einer Rückfrage im Gespräch (Kontext „status“). Offen: in Jarvis beantwortbar. Sendet/Fehler: Franks Antwort ist
 * unterwegs bzw. nicht angekommen. Angenommen: der Server hat sie, die Sitzung holt sie ab. Beantwortet: in der Sitzung
 * angekommen (über Jarvis), beantwortet_am_pc: am Rechner oder in der Claude-App. am_pc: Jarvis gab die Frage an den Rechner
 * weiter (Frist um oder „In der Claude-App beantworten“). Erledigt: die Sitzung arbeitete ohne Antwort weiter. Verwaist: die
 * Sitzung wartet nicht mehr.
 */
object RueckfrageStand {
    const val OFFEN = "offen"
    const val SENDET = "sendet"
    const val FEHLER = "fehler"
    const val ANGENOMMEN = "angenommen"
    const val BEANTWORTET = "beantwortet"
    const val AM_PC_BEANTWORTET = "beantwortet_am_pc"
    const val AM_PC = "am_pc"
    const val ERLEDIGT = "erledigt"
    const val VERWAIST = "verwaist"

    val BEANTWORTET_ALLE = setOf(ANGENOMMEN, BEANTWORTET, AM_PC_BEANTWORTET)

    /** Danach ist die Frage in Jarvis nicht mehr beantwortbar. */
    fun endgueltig(stand: String) = stand in setOf(BEANTWORTET, AM_PC_BEANTWORTET, AM_PC, ERLEDIGT, VERWAIST)

    /** In Jarvis noch zu beantworten (auch nach einem Fehler beim Senden). */
    fun beantwortbar(stand: String) = stand.isEmpty() || stand == OFFEN || stand == FEHLER

    /**
     * Stand eines Kontexts; ältere Rückfragen kannten nur „beantwortet“. Ein „sendet“, das länger als 90 Sekunden steht (App
     * beim Senden beendet), gilt als Fehler: Frank kann erneut senden, die gleiche Antwort zählt beim Server nie doppelt.
     */
    fun von(k: org.json.JSONObject): String {
        val stand = k.optString("status").ifEmpty { if (k.optBoolean("beantwortet")) BEANTWORTET else OFFEN }
        return if (stand == SENDET && System.currentTimeMillis() / 1000 - k.optLong("seit") > 90) FEHLER else stand
    }
}
