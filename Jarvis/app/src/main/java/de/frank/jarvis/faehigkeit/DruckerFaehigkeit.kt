package de.frank.jarvis.faehigkeit

import android.content.Context
import android.util.Base64
import de.frank.jarvis.cad.CadAuswertung
import de.frank.jarvis.cad.CadSpeicher
import de.frank.jarvis.cad.DruckModell
import de.frank.jarvis.cad.DruckerAbgleich
import de.frank.jarvis.cad.Entwurf
import de.frank.jarvis.cad.NetzLeser
import de.frank.jarvis.observability.Logbuch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Rückweg des Drucker-Skills: Der CAD Skill im CLI (Claude Code, Codex) liest hier den Auftrag, schickt das 3D-Modell samt
 * Maßlinien zurück und gleicht die Maße A, B, C … ab. Jarvis ist der gemeinsame Speicher der Werte; die Seite des CAD Skills
 * ruft die Werkzeuge auch ohne laufende CLI-Sitzung auf (zustandsloses MCP), je Buchstabe gewinnt der neuere Zeitstempel.
 */
class DruckerFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = ID
    override val name = "Drucker-Skill (Abgleich mit dem CAD Skill)"
    override val beschreibung = "Der CAD Skill im CLI liest Franks Auftrag aus dem Drucker-Skill, schickt das 3D-Modell zurück und gleicht die Maße ab."
    override val hinweise =
        "Die drucker_-Werkzeuge sind für den CAD Skill im CLI und seine Seite: nur mit der DRUCKER-ID aus dem Auftrag benutzen. " +
            "Werte, die Frank im Handy eingetragen hat, sind gemessen und verbindlich; nie mit Schätzungen überschreiben."

    override fun stoerung(): String? = null

    private val idFeld = "drucker_id" to text("Die DRUCKER-ID aus dem Auftrag (16 Zeichen).")

    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "drucker_auftrag_lesen",
            titel = "Auftrag aus dem Drucker-Skill lesen",
            beschreibung = "Jarvis: liefert zu einer DRUCKER-ID den Auftrag aus dem Drucker-Skill im Handy als JSON: Name des Teils, Franks Beschreibungen in Reihenfolge " +
                "(auch spätere Ergänzungen), Anzahl der Fotos, die aktuelle Maßliste mit Zeitstempeln und ob schon ein Modell zurückgeschickt wurde. " +
                "Ohne drucker_id: die zuletzt bearbeiteten Teile mit ihrer DRUCKER-ID. Die Fotos selbst hängen am Programmierauftrag.",
            schema = schema("drucker_id" to text("Die DRUCKER-ID aus dem Auftrag. Weglassen = Liste der letzten Teile.")),
            nurLesen = true,
            taetigkeit = "liest den Auftrag im Drucker-Skill",
        ) { a -> io { auftrag(a) } },
        Werkzeug(
            name = "drucker_modell_senden",
            titel = "3D-Modell an den Drucker-Skill zurückschicken",
            beschreibung = "Jarvis: nimmt vom CAD Skill das 3D-Modell eines Teils entgegen und zeigt es Frank im Handy mit den beschrifteten Maßen A, B, C … " +
                "Datei: 3MF (Modell in Millimetern) oder STL (binär oder Text), als inhalt_base64. Größer als etwa 500 kB: in Stücken senden (teil 1 bis teile, gleicher dateiname; " +
                "masse und die übrigen Angaben beim letzten Stück). Netz und Maßlinien müssen im selben, unverschobenen Modell-Koordinatensystem liegen (mm, Z nach oben). " +
                "masse ersetzt die bisherigen Maßdefinitionen; Werte, die Frank inzwischen eingetragen hat, bleiben (je Buchstabe gewinnt der neuere Zeitstempel). " +
                "Ohne Datei, nur mit masse: aktualisiert die Maße zum vorhandenen Modell. Die Antwort ist die Maßliste wie bei drucker_masse_lesen.",
            schema = schema(
                idFeld,
                "dateiname" to text("Dateiname mit Endung .3mf oder .stl."),
                "inhalt_base64" to text("Die Datei bzw. dieses Stück als Base64."),
                "teil" to zahl("Nur bei Stücken: Nummer dieses Stücks, ab 1."),
                "teile" to zahl("Nur bei Stücken: Anzahl aller Stücke."),
                "masse" to JSONObject().put("type", "array").put("description", "Die Maße des Teils, je Buchstabe eines.")
                    .put("items", JSONObject().put("type", "object").put("properties", JSONObject()
                        .put("buchstabe", text("A bis Z, danach AA, AB …"))
                        .put("name", text("Was das Maß ist, etwa „Außendurchmesser“."))
                        .put("hinweis", text("Wo Frank misst, in einem Satz."))
                        .put("einheit", text("mm (Vorgabe), sonst etwa ° oder Stück."))
                        .put("wert", zahlFrei("Franks gemessener Wert; null, solange er nicht gemessen hat. Bei abgeleiteten Maßen der berechnete Wert."))
                        .put("schaetzung", zahlFrei("Startwert aus den Fotos (nur Vorschau, nie verbindlich)."))
                        .put("zeit", zahl("Zeitstempel des Werts in Millisekunden seit 1970; ohne Angabe gilt ein schon in Jarvis eingetragener Wert weiter."))
                        .put("min", zahlFrei("Optional: kleinster sinnvoller Wert.")).put("max", zahlFrei("Optional: größter sinnvoller Wert."))
                        .put("abgeleitet", schalter("true = aus anderen Maßen berechnet; im Handy nur Anzeige."))
                        .put("grund", text("Bei abgeleitet: woraus, etwa „Symmetrie zu E“."))
                        .put("geloest", schalter("true = Frank hat das abgeleitete Maß gelöst und trägt es selbst ein."))
                        .put("von", punkt("Anfang der Maßlinie [x, y, z] in mm; null bei Maßen ohne Linie."))
                        .put("bis", punkt("Ende der Maßlinie [x, y, z] in mm."))
                        .put("versatz", punkt("Optional: schiebt die Maßlinie vom Körper weg [x, y, z]."))
                        .put("durchmesser", schalter("Optional: true = Durchmesser (Beschriftung mit Ø)."))
                    ).put("required", JSONArray().put("buchstabe").put("name"))),
                "seite_url" to text("Optional: Adresse der Seite des CAD Skills (Artefakt), nur am Rechner erreichbar."),
                "hinweis" to text("Optional: ein Satz für Frank zum Modell (etwa was noch zu messen ist)."),
                pflicht = listOf("drucker_id"),
            ),
            nurLesen = false,
            taetigkeit = "nimmt das 3D-Modell vom CAD Skill entgegen",
        ) { a -> io { modell(a) } },
        Werkzeug(
            name = "drucker_masse_lesen",
            titel = "Maße des Drucker-Skills lesen",
            beschreibung = "Jarvis: liefert die ganze Maßliste eines Teils als JSON (buchstabe, name, einheit, wert, schaetzung, zeit, abgeleitet, geloest) und „stand“ " +
                "(höchster Zeitstempel). Für den Abgleich der Seite des CAD Skills: etwa alle zehn Sekunden aufrufen, solange sie offen ist; mit seit kommt nur „unveraendert“, wenn sich nichts getan hat.",
            schema = schema(idFeld, "seit" to zahl("Optional: der zuletzt gesehene stand; ist er noch aktuell, kommt nur {\"unveraendert\": true}."), pflicht = listOf("drucker_id")),
            nurLesen = true,
            taetigkeit = "liest die Maße im Drucker-Skill",
        ) { a -> io { mitEntwurf(a) { e ->
            if (a.has("seit") && a.optLong("seit") == e.massStand) Ergebnis(JSONObject().put("unveraendert", true).put("stand", e.massStand).toString(), keineAenderung = true)
            else Ergebnis(DruckerAbgleich.masseJson(e).toString(), keineAenderung = true)
        } } },
        Werkzeug(
            name = "drucker_masse_setzen",
            titel = "Maße im Drucker-Skill setzen",
            beschreibung = "Jarvis: trägt Werte ein, die Frank auf der Seite des CAD Skills getippt hat (oder berechnete Werte abgeleiteter Maße), damit Jarvis und die Seite " +
                "denselben Stand haben. Je Buchstabe gewinnt der neuere Zeitstempel; ein älterer Wert ändert nichts. Die Antwort ist die ganze Maßliste nach dem Abgleich " +
                "(wie drucker_masse_lesen): Werte daraus, die neuer sind als die eigenen, übernimmt die Seite.",
            schema = schema(
                idFeld,
                "setzen" to JSONObject().put("type", "array").put("description", "Die zu setzenden Werte.")
                    .put("items", JSONObject().put("type", "object").put("properties", JSONObject()
                        .put("buchstabe", text("Der Maßbuchstabe."))
                        .put("wert", zahlFrei("Der Wert in der Einheit des Maßes; null löscht ihn."))
                        .put("zeit", zahl("Wann Frank den Wert eingetragen hat, Millisekunden seit 1970; Vorgabe jetzt."))
                        .put("geloest", schalter("Optional: abgeleitetes Maß gelöst (true) oder wieder berechnet (false)."))
                    ).put("required", JSONArray().put("buchstabe"))),
                pflicht = listOf("drucker_id", "setzen"),
            ),
            nurLesen = false,
            taetigkeit = "gleicht die Maße mit dem CAD Skill ab",
        ) { a -> io { setzen(a) } },
    )

    private fun zahlFrei(beschreibung: String) = JSONObject().put("type", JSONArray().put("number").put("null")).put("description", beschreibung)
    private fun punkt(beschreibung: String) = JSONObject().put("type", JSONArray().put("array").put("null")).put("description", beschreibung).put("items", JSONObject().put("type", "number"))

    private suspend fun io(arbeit: () -> Ergebnis): Ergebnis = withContext(Dispatchers.IO) {
        try { arbeit() } catch (t: IllegalArgumentException) { Ergebnis(t.message ?: "Ungültige Angaben.", fehler = true) }
    }

    private fun mitEntwurf(a: JSONObject, arbeit: (Entwurf) -> Ergebnis): Ergebnis {
        val id = a.optString("drucker_id").trim()
        if (!Regex("[A-Za-z0-9]{6,40}").matches(id)) return Ergebnis("Bitte die DRUCKER-ID aus dem Auftrag angeben.", fehler = true)
        val e = CadSpeicher.laden(context, id) ?: return Ergebnis("Im Drucker-Skill gibt es kein Teil mit der DRUCKER-ID $id (gelöscht oder falsch abgeschrieben).", fehler = true)
        return arbeit(e)
    }

    private fun zeit(ms: Long) = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(ms))

    private fun auftrag(a: JSONObject): Ergebnis {
        if (a.optString("drucker_id").isBlank()) {
            val liste = CadSpeicher.alle(context).take(8)
            return Ergebnis(JSONObject().put("teile", JSONArray(liste.map { JSONObject().put("drucker_id", it.id).put("name", it.name).put("geaendert", zeit(it.geaendert)).put("fotos", it.fotos.size) })).toString(), keineAenderung = true)
        }
        return mitEntwurf(a) { e ->
            val o = DruckerAbgleich.masseJson(e)
                .put("fotos", e.fotos.size)
                .put("beschreibungen", JSONArray((e.sendungen.map { JSONObject().put("art", it.rolle).put("zeit", zeit(it.zeit)).put("text", it.text) }) +
                    listOfNotNull(e.beschreibung.trim().takeIf { it.isNotEmpty() }?.let { JSONObject().put("art", "noch nicht abgeschickt").put("text", it) })))
                .put("modell", e.modell?.let { JSONObject().put("datei", it.datei).put("gesendet", zeit(it.zeit)).put("dreiecke", it.dreiecke) } ?: JSONObject.NULL)
            Ergebnis(o.toString(), keineAenderung = true)
        }
    }

    private fun setzen(a: JSONObject): Ergebnis = mitEntwurf(a) { e ->
        val liste = a.optJSONArray("setzen") ?: return@mitEntwurf Ergebnis("Bitte setzen als Liste angeben.", fehler = true)
        var betroffen = emptyList<String>()
        val neu = CadSpeicher.aendern(context, e.id) { akt -> DruckerAbgleich.setzen(akt, liste).also { betroffen = it.second }.first } ?: return@mitEntwurf Ergebnis("Das Teil gibt es nicht mehr.", fehler = true)
        if (betroffen.isNotEmpty()) { CadAuswertung.geaendert(); Logbuch.aktion("Drucker-Skill", "Maße vom CAD Skill abgeglichen: " + betroffen.joinToString(", ")) }
        Ergebnis(DruckerAbgleich.masseJson(neu).toString(), keineAenderung = betroffen.isEmpty())
    }

    private fun modell(a: JSONObject): Ergebnis = mitEntwurf(a) { e ->
        val masse = a.optJSONArray("masse")
        val base = a.optString("inhalt_base64")
        if (base.isEmpty() && masse == null) return@mitEntwurf Ergebnis("Bitte eine Datei (dateiname, inhalt_base64) oder masse angeben.", fehler = true)
        val ordner = CadSpeicher.modellOrdner(context, e.id)
        var datei: File? = null
        var dreiecke = 0
        if (base.isNotEmpty()) {
            val name = a.optString("dateiname").trim().substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(80)
            val endung = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (endung != "3mf" && endung != "stl") return@mitEntwurf Ergebnis("Bitte einen dateinamen mit der Endung .3mf oder .stl angeben.", fehler = true)
            val bytes = runCatching { Base64.decode(base, Base64.DEFAULT) }.getOrNull() ?: return@mitEntwurf Ergebnis("inhalt_base64 ist kein gültiges Base64.", fehler = true)
            val teile = a.optInt("teile", 1).coerceAtLeast(1)
            val teil = a.optInt("teil", 1)
            if (teile > 200 || teil !in 1..teile) return@mitEntwurf Ergebnis("teil muss zwischen 1 und teile liegen (höchstens 200 Stücke).", fehler = true)
            val eingang = File(ordner, "eingang").apply { mkdirs() }
            if (teile > 1) {
                // Ein neuer Anlauf (Stück 1) verwirft liegengebliebene Stücke.
                if (teil == 1) eingang.listFiles()?.forEach { it.delete() }
                File(eingang, "$name.$teil").writeBytes(bytes)
                val da = (1..teile).map { File(eingang, "$name.$it") }
                if (da.any { !it.isFile }) return@mitEntwurf Ergebnis("Stück $teil von $teile angenommen; es fehlen noch: " + da.withIndex().filter { !it.value.isFile }.joinToString(", ") { (it.index + 1).toString() } + ".")
                if (da.sumOf { it.length() } > MAX_BYTES) { da.forEach { it.delete() }; return@mitEntwurf Ergebnis("Die Datei ist größer als ${MAX_BYTES / 1_000_000} MB.", fehler = true) }
            }
            // Erst prüfen, dann ersetzen: Eine kaputte Datei verdrängt nie das Modell, das Frank gerade sieht.
            val probe = File(eingang, "pruefung.$endung")
            if (teile > 1) probe.outputStream().use { aus -> (1..teile).forEach { n -> File(eingang, "$name.$n").let { aus.write(it.readBytes()); it.delete() } } } else probe.writeBytes(bytes)
            dreiecke = try { NetzLeser.lesen(probe).dreiecke } catch (t: Throwable) {
                probe.delete()
                return@mitEntwurf Ergebnis("Die Datei „$name“ lässt sich nicht als ${endung.uppercase()} lesen: " + (t.message ?: t.javaClass.simpleName), fehler = true)
            }
            // Neuer Dateiname je Sendung: Die Ansicht lädt sicher neu, die alte Datei verschwindet erst danach.
            val ziel = File(ordner, "${System.currentTimeMillis()}_$name")
            if (!probe.renameTo(ziel)) { probe.copyTo(ziel, true); probe.delete() }
            datei = ziel
        }
        val jetzt = System.currentTimeMillis()
        val neu = CadSpeicher.aendern(context, e.id) { akt ->
            val (m, linien) = if (masse != null) DruckerAbgleich.definitionen(akt, masse) else akt.masse to akt.modell?.linien.orEmpty()
            val altesModell = akt.modell
            if (datei == null && altesModell == null) throw IllegalArgumentException("Zu diesem Teil gibt es noch kein Modell: Bitte die Datei mitschicken.")
            val modell = DruckModell(
                datei = datei?.name ?: altesModell!!.datei, zeit = jetzt, dreiecke = if (datei != null) dreiecke else altesModell!!.dreiecke,
                seiteUrl = a.optString("seite_url").trim().ifEmpty { altesModell?.seiteUrl.orEmpty() }, hinweis = if (a.has("hinweis")) a.optString("hinweis").trim() else altesModell?.hinweis.orEmpty(), linien = linien,
            )
            // Ein Astra-Entwurf aus dem Handy bleibt als Version erhalten; ab jetzt gilt das Modell vom CAD Skill.
            val basis = if (akt.bauplan != null) akt.versionSichern("vor dem Modell vom CAD Skill", jetzt).first else akt
            basis.copy(bauplan = null, masse = m, vergeben = basis.vergeben + m.map { it.buchstabe }, modell = modell, fragen = emptyList(), geaendert = jetzt)
        } ?: return@mitEntwurf Ergebnis("Das Teil gibt es nicht mehr.", fehler = true)
        // Alte Modelldateien aufräumen (nur die aktuelle bleibt).
        if (datei != null) ordner.listFiles()?.filter { it.isFile && it.name != neu.modell?.datei }?.forEach { it.delete() }
        CadAuswertung.geaendert()
        Logbuch.aktion("Drucker-Skill", "Modell vom CAD Skill für „${neu.name}“" + (if (datei != null) ", $dreiecke Dreiecke" else " (nur Maße)") + ", ${neu.masse.size} Maße")
        Ergebnis("Angekommen: Frank sieht das Modell von „${neu.name}“ jetzt im Drucker-Skill von Jarvis" + (if (datei != null) " ($dreiecke Dreiecke)" else "") +
            " mit ${neu.modell?.linien?.size ?: 0} beschrifteten Maßlinien. Sag ihm das in deiner Abschlussmeldung. Maßliste nach dem Abgleich:\n" + DruckerAbgleich.masseJson(neu).toString())
    }

    companion object {
        /** Kennung der Fähigkeit: Jarvis' eigenes Modell und seine Agenten bekommen diese Werkzeuge nicht (nur Plugin/MCP). */
        const val ID = "drucker_abgleich"
        private const val MAX_BYTES = 40_000_000L
    }
}
