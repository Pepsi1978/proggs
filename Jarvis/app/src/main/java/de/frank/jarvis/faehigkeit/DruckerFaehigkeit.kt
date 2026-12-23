package de.frank.jarvis.faehigkeit

import android.content.Context
import android.util.Base64
import de.frank.jarvis.cad.CadAuswertung
import de.frank.jarvis.cad.CadSpeicher
import de.frank.jarvis.cad.DruckModell
import de.frank.jarvis.cad.DruckerAbgleich
import de.frank.jarvis.cad.Entwurf
import de.frank.jarvis.cad.NetzLeser
import de.frank.jarvis.cad.Verlaufseintrag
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
            schema = schema("drucker_id" to text("Die DRUCKER-ID aus dem Auftrag. Weglassen = Liste der letzten Teile."),
                "alle" to schalter("Nur ohne drucker_id, für Jarvis am Rechner: true = alle Teile (auch die vom Tablet) mit Stand, Bildkennung und Adresse des Artefakts.")),
            nurLesen = true,
            taetigkeit = "liest den Auftrag im Drucker-Skill",
        ) { a -> io { auftrag(a) } },
        Werkzeug(
            name = "drucker_teil_anlegen",
            titel = "Teil vom Rechner im Drucker-Skill anlegen",
            beschreibung = "Jarvis: legt für ein Projekt, das der CAD Skill am Rechner begonnen hat (ohne Auftrag aus dem Handy, etwa eine fertige heruntergeladene Datei), " +
                "ein neues Teil im Drucker-Skill an und liefert seine DRUCKER-ID als drucker_id. Danach geht alles wie bei einem Auftrag aus dem Handy: " +
                "Modell und Maße kommen über drucker_modell_senden, Frank sieht das Teil im Handy in 3D. Nur einmal je Projekt aufrufen und die Kennung im Projekt merken.",
            schema = schema(
                "name" to text("Name des Teils, etwa „Elefant Brillenhalter“."),
                "beschreibung" to text("Optional: ein Satz, woher das Teil kommt, etwa „Fertige Datei elefant.stl, am Rechner begonnen“."),
                "projekt" to text("Eindeutiger Schlüssel des Projekts (etwa eine UUID). Gibt es schon ein Teil mit diesem Schlüssel, kommt dessen DRUCKER-ID zurück statt eines neuen Teils."),
                "ordner" to text("Optional: Projektordner am Rechner; Ergänzungen aus dem Handy arbeiten dann dort weiter statt ein neues Projekt anzulegen."),
                pflicht = listOf("name", "projekt"),
            ),
            nurLesen = false,
            taetigkeit = "legt ein Teil vom Rechner im Drucker-Skill an",
        ) { a -> io { anlegen(a) } },
        Werkzeug(
            name = "drucker_modell_senden",
            titel = "3D-Modell an den Drucker-Skill zurückschicken",
            beschreibung = "Jarvis: nimmt vom CAD Skill das 3D-Modell eines Teils entgegen und zeigt es Frank im Handy mit den beschrifteten Maßen A, B, C … " +
                "Datei: am besten genau die 3MF-Datei, die auch an PrusaSlicer geht (Slicer-Einstellungen darin stören nicht, die Lage der Objekte wird beachtet), sonst STL (binär oder Text), als inhalt_base64. Die Datei nie als Modell von Hand ausgeben: Ein Skript schickt sie per HTTP-POST " +
                "(JSON-RPC tools/call) an die Adresse dieses MCP-Servers. Größer als etwa 500 kB: in Stücken senden (teil 1 bis teile, gleicher dateiname, gleiche kennung; " +
                "masse und die übrigen Angaben bei jedem oder beim letzten Stück). Netz und Maßlinien müssen im selben Koordinatensystem liegen (mm, Z nach oben). " +
                "Jede Form geht, kantig, rund oder Figur, bis ${NetzLeser.MAX_LESEN} Dreiecke; über ${NetzLeser.MAX_DREIECKE} dünnt Jarvis nur die Anzeige aus. " +
                "Beliebig viele Maße (auch 50 und mehr): Berechnete als abgeleitet kennzeichnen, dann zeigt das Handy zuerst nur die zu messenden. " +
                "masse ersetzt die bisherigen Maßdefinitionen und nennt immer alle Maße; Werte, die Frank inzwischen eingetragen hat, bleiben (je Buchstabe gewinnt der neuere Zeitstempel). " +
                "Ein Buchstabe behält seine Bedeutung: Für ein anderes Maß einen neuen Buchstaben nehmen (bei geändertem Namen gilt das Maß als neu, der alte Wert geht nicht mit). " +
                "Ohne Datei, nur mit masse: aktualisiert die Maße zum vorhandenen Modell. Die Antwort ist die Maßliste wie bei drucker_masse_lesen.",
            schema = schema(
                idFeld,
                "dateiname" to text("Dateiname mit Endung .3mf oder .stl."),
                "inhalt_base64" to text("Die Datei bzw. dieses Stück als Base64."),
                "teil" to zahl("Nur bei Stücken: Nummer dieses Stücks, ab 1."),
                "teile" to zahl("Nur bei Stücken: Anzahl aller Stücke."),
                "kennung" to text("Bei Stücken: frei gewählte Kennung dieser Übertragung (Buchstaben und Ziffern), bei allen Stücken gleich."),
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
                        .put("festgelegt", schalter("Optional: true = Frank hat die Schätzung übernommen („passt“), nicht nachgemessen."))
                        .put("gruppe", text("Optional: Überschrift, unter der das Maß steht, etwa „Bohrung 3“."))
                    ).put("required", JSONArray().put("buchstabe").put("name"))),
                "linien_verschiebung" to punkt("Optional: [x, y, z] in mm, um die alle Maßlinien verschoben werden. Damit geht genau die Datei, die auch an PrusaSlicer geht " +
                    "(Modell mittig auf dem Druckbett), während von/bis im Koordinatensystem des Modells bleiben."),
                "seite_url" to text("Optional: Adresse der Maß-Seite (Artefakt); mit https öffnet Frank sie auch am Handy."),
                "hinweis" to text("Optional: ein Satz für Frank zum Modell (etwa was noch zu messen ist)."),
                "still" to schalter("Optional: true = unveränderte Form (Seite auf einem anderen Rechner geöffnet), keine Meldung an Frank."),
                "druck" to JSONObject().put("type", "array").put("description", "Optional: Zeilen der Karte „Druck“ im Handy, etwa Filament, Druckzeit, Verbrauch.")
                    .put("items", JSONObject().put("type", "object").put("properties", JSONObject().put("name", text("Bezeichnung.")).put("wert", text("Wert als fertiger Text.")))
                        .put("required", JSONArray().put("name").put("wert"))),
                pflicht = listOf("drucker_id"),
            ),
            nurLesen = false,
            taetigkeit = "nimmt das 3D-Modell vom CAD Skill entgegen",
        ) { a -> io { modell(a) } },
        Werkzeug(
            name = "drucker_masse_lesen",
            titel = "Maße des Drucker-Skills lesen",
            beschreibung = "Jarvis: liefert die ganze Maßliste eines Teils als reines JSON (buchstabe, name, hinweis, einheit, wert, schaetzung, zeit, abgeleitet, geloest, festgelegt) und „stand“ " +
                "(Prüfwert, ändert sich bei jeder Änderung; nur auf Gleichheit vergleichen). Ohne drucker_id: alle abgeschickten Teile mit drucker_id, name und stand in einem Aufruf " +
                "(für einen Dauerabgleich am Rechner, der ohne offene Seite und ohne CLI-Sitzung läuft: ändert sich ein stand, die Maße dieses Teils holen, das Modell neu rechnen und zurückschicken). Für den Abgleich der Seite des CAD Skills: etwa alle zehn Sekunden aufrufen, solange sie offen ist; mit seit kommt nur „unveraendert“, wenn sich nichts getan hat.",
            schema = schema("drucker_id" to text("Die DRUCKER-ID aus dem Auftrag. Weglassen = Stände aller abgeschickten Teile."),
                "seit" to zahl("Optional, nur mit drucker_id: der zuletzt erhaltene stand; ist er noch aktuell, kommt nur {\"unveraendert\": true}.")),
            nurLesen = true,
            taetigkeit = "liest die Maße im Drucker-Skill",
        ) { a -> io { if (a.optString("drucker_id").isBlank()) alleStaende() else mitEntwurf(a) { e ->
            val stand = DruckerAbgleich.stand(e)
            if (a.has("seit") && a.optLong("seit") == stand) JSONObject().put("unveraendert", true).put("stand", stand).put("offen", siehtGerade(e.id)).let { Ergebnis(it.toString(), struktur = it, keineAenderung = true) }
            else masseErgebnis(e, keineAenderung = true)
        } } },
        Werkzeug(
            name = "drucker_masse_setzen",
            titel = "Maße im Drucker-Skill setzen",
            beschreibung = "Jarvis: trägt Werte ein, die Frank auf der Seite des CAD Skills getippt hat (oder berechnete Werte abgeleiteter Maße), damit Jarvis und die Seite " +
                "denselben Stand haben. Je Buchstabe gewinnt der neuere Zeitstempel; ein älterer Wert ändert nichts. Immer zeit mitgeben: Ohne zeit überschreibt ein Wert keinen Stand, " +
                "den Frank mit Zeitstempel eingetragen hat. Ohne wert bleibt der Wert, wie er ist (etwa nur geloest ändern); nur wert: null löscht ihn. Die Antwort ist die ganze Maßliste nach dem Abgleich " +
                "(wie drucker_masse_lesen): Werte daraus, die neuer sind als die eigenen, übernimmt die Seite.",
            schema = schema(
                idFeld,
                "setzen" to JSONObject().put("type", "array").put("description", "Die zu setzenden Werte.")
                    .put("items", JSONObject().put("type", "object").put("properties", JSONObject()
                        .put("buchstabe", text("Der Maßbuchstabe."))
                        .put("wert", zahlFrei("Der Wert in der Einheit des Maßes; null löscht ihn."))
                        .put("zeit", zahl("Wann Frank den Wert eingetragen hat, Millisekunden seit 1970; Vorgabe jetzt."))
                        .put("geloest", schalter("Optional: abgeleitetes Maß gelöst (true) oder wieder berechnet (false)."))
                        .put("festgelegt", schalter("Optional: true = Schätzung übernommen („passt“), nicht gemessen."))
                    ).put("required", JSONArray().put("buchstabe"))),
                "geoeffnet" to zahl("Nur der Helfer des CAD Skills: Zeitstempel „oeffnen“ aus der Maßliste, den er gerade ausgeführt hat (PrusaSlicer am Rechner geöffnet)."),
                "geoeffnet_meldung" to text("Zu geoeffnet: ein Satz für Frank, ob es geklappt hat."),
                "seite_url" to text("Nur der Seiten-Dienst auf dem Server: https-Adresse der Maß-Seite (Artefakt)."),
                "ohne_rechner" to schalter("Nur der Seiten-Dienst: true = Der Aufruf kommt nicht vom Helfer am Rechner."),
                pflicht = listOf("drucker_id", "setzen"),
            ),
            nurLesen = false,
            taetigkeit = "gleicht die Maße mit dem CAD Skill ab",
        ) { a -> io { setzen(a) } },
        Werkzeug(
            name = "drucker_bild_lesen",
            titel = "Bild eines Teils aus dem Drucker-Skill lesen",
            beschreibung = "Jarvis: liefert ein Foto eines Teils als Base64, ohne foto sein Titelbild (erstes Foto, sonst ein Bild des 3D-Modells). Für Jarvis am Rechner und den CAD Skill.",
            schema = schema(idFeld, "foto" to text("Dateiname aus foto_namen; weglassen = Titelbild."), "kante" to zahl("Längste Seite in Bildpunkten, 64 bis 1600 (Vorgabe 384)."), pflicht = listOf("drucker_id")),
            nurLesen = true,
            taetigkeit = "liest ein Bild im Drucker-Skill",
        ) { a -> io { bild(a) } },
        Werkzeug(
            name = "drucker_abschicken",
            titel = "Teil an den CAD Skill abschicken",
            beschreibung = "Jarvis: schickt ein Teil aus dem Drucker-Skill an den CAD Skill, wie die Knöpfe am Handy. art ergaenzung: text und noch nicht gesendete Fotos in dieselbe Sitzung. " +
                "art neu_einlesen: alle Fotos und bisherigen Beschreibungen noch einmal, die neue Form ersetzt die alte („Lies den Halter komplett neu ein“). Nur auf Franks Wunsch. Sind mehrere Rechner online, kommt eine Rückfrage mit rechner_wahl: Frag Frank, welcher es sein soll, und ruf mit rechner erneut auf; wähle nie selbst.",
            schema = schema(idFeld, "art" to text("ergaenzung oder neu_einlesen.", listOf("ergaenzung", "neu_einlesen")), "text" to text("Franks Ergänzung, möglichst wörtlich."),
                "rechner" to text("Nur wenn Frank einen Rechner nennt oder auf die Rückfrage geantwortet hat: mac, windows (HP-Laptop) oder power (Power-PC). Weglassen: Ist nur einer online, geht es dorthin, sonst kommt die Rückfrage.", listOf("mac", "windows", "power")),
                "trotzdem" to schalter("Nur nachdem Frank gewarnt wurde: true = auch, wenn noch eine Sitzung an dem Teil arbeitet."), pflicht = listOf("drucker_id", "art")),
            nurLesen = false,
            taetigkeit = "schickt ein Druckteil an den CAD Skill",
        ) { a ->
            val e = CadSpeicher.laden(context, a.optString("drucker_id").trim())
            if (e == null) Ergebnis("Im Drucker-Skill gibt es kein Teil mit der DRUCKER-ID ${a.optString("drucker_id")} (gelöscht oder falsch abgeschrieben).", fehler = true)
            else abschicken(context, e, a.optString("text"), neu = a.optString("art") == "neu_einlesen", trotzdem = a.optBoolean("trotzdem"), rechner = a.optString("rechner"))
        },
    )

    private fun bild(a: JSONObject): Ergebnis = mitEntwurf(a, helfer = false) { e ->
        val foto = a.optString("foto").trim()
        val kante = a.optInt("kante", 384).coerceIn(64, 1600)
        val datei = when {
            foto.isEmpty() -> e.fotos.firstOrNull()?.let { CadSpeicher.foto(context, e.id, it) } ?: de.frank.jarvis.cad.TeilBild.datei(context, e)
            foto in e.fotos -> CadSpeicher.foto(context, e.id, foto)
            else -> null
        }?.takeIf { it.isFile } ?: return@mitEntwurf Ergebnis("Zu diesem Teil gibt es dieses Bild nicht.", fehler = true)
        val png = datei.extension.equals("png", true)
        val masse = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { android.graphics.BitmapFactory.decodeFile(datei.path, it) }
        val gross = maxOf(masse.outWidth, masse.outHeight)
        val bytes = if (gross <= kante) datei.readBytes() else {
            val roh = android.graphics.BitmapFactory.decodeFile(datei.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((gross / kante).coerceAtLeast(1)) })
                ?: return@mitEntwurf Ergebnis("Das Bild lässt sich nicht lesen.", fehler = true)
            val f = kante.toFloat() / maxOf(roh.width, roh.height)
            val klein = if (f < 1) android.graphics.Bitmap.createScaledBitmap(roh, (roh.width * f).toInt().coerceAtLeast(1), (roh.height * f).toInt().coerceAtLeast(1), true) else roh
            java.io.ByteArrayOutputStream().also { klein.compress(if (png) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
        }
        if (bytes.size > 700_000) return@mitEntwurf Ergebnis("Das Bild ist zu groß. Bitte eine kleinere kante angeben.", fehler = true)
        Ergebnis("Bild von „${e.name}“, ${bytes.size / 1024} kB.", keineAenderung = true,
            struktur = JSONObject().put("typ", if (png) "image/png" else "image/jpeg").put("inhalt_base64", Base64.encodeToString(bytes, Base64.NO_WRAP)))
    }

    private fun zahlFrei(beschreibung: String) = JSONObject().put("type", JSONArray().put("number").put("null")).put("description", beschreibung)
    private fun punkt(beschreibung: String) = JSONObject().put("type", JSONArray().put("array").put("null")).put("description", beschreibung).put("items", JSONObject().put("type", "number"))

    private suspend fun io(arbeit: () -> Ergebnis): Ergebnis = withContext(Dispatchers.IO) {
        try { arbeit() } catch (t: IllegalArgumentException) { Ergebnis(t.message ?: "Ungültige Angaben.", fehler = true) }
    }

    private fun mitEntwurf(a: JSONObject, helfer: Boolean = true, arbeit: (Entwurf) -> Ergebnis): Ergebnis {
        val id = a.optString("drucker_id").trim()
        if (!Regex("[A-Za-z0-9]{6,40}").matches(id)) return Ergebnis("Bitte die DRUCKER-ID aus dem Auftrag angeben.", fehler = true)
        val e = CadSpeicher.laden(context, id) ?: return Ergebnis("Im Drucker-Skill gibt es kein Teil mit der DRUCKER-ID $id (gelöscht oder falsch abgeschrieben).", fehler = true)
        // Der Drucker-Skill zeigt daran, dass der Abgleich mit dem CAD Skill gerade läuft: nur, wenn wirklich dessen Helfer am Rechner fragt
        // (nicht die Seite auf dem Server und nicht die Liste oder ein Bild für Jarvis am Rechner).
        if (helfer && !a.optBoolean("ohne_rechner")) de.frank.jarvis.cad.DruckerKontakt.melden(listOf(id))
        return arbeit(e)
    }

    /** Stände aller Teile, die an den CAD Skill gingen oder ein Modell von ihm haben: ein Aufruf für den Dauerabgleich am Rechner. */
    private fun alleStaende(): Ergebnis {
        val teile = CadSpeicher.alle(context).filter { it.sendungen.isNotEmpty() || it.modell != null }.take(60)
        de.frank.jarvis.cad.DruckerKontakt.melden(teile.map { it.id })
        val o = JSONObject().put("teile", JSONArray(teile.map { JSONObject().put("drucker_id", it.id).put("name", it.name).put("stand", DruckerAbgleich.stand(it)).put("modell", it.modell != null) }))
        return Ergebnis(o.toString(), struktur = o, keineAenderung = true)
    }

    private fun zeit(ms: Long) = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(ms))

    private val anlegenSperre = Any()

    /** Neues Teil für ein am Rechner begonnenes Projekt. Der Eintrag in sendungen sorgt dafür, dass der Dauerabgleich es mitzählt. */
    private fun anlegen(a: JSONObject): Ergebnis {
        val name = a.optString("name").trim().take(80)
        if (name.isEmpty()) return Ergebnis("Bitte einen Namen für das Teil angeben.", fehler = true)
        val schluessel = a.optString("projekt").trim().take(80)
        if (!Regex("[A-Za-z0-9-]{8,80}").matches(schluessel)) return Ergebnis("Bitte einen eindeutigen Projektschlüssel (projekt) angeben.", fehler = true)
        val text = a.optString("beschreibung").trim().take(500).ifEmpty { "Am Rechner mit dem CAD Skill begonnen." }
        val ordner = a.optString("ordner").trim().take(400)
        val fertig = synchronized(anlegenSperre) {
            // Derselbe Schlüssel ein zweites Mal (Antwort ging verloren, zwei Aufrufe gleichzeitig): dasselbe Teil zurückgeben.
            CadSpeicher.alle(context).firstOrNull { it.projektSchluessel == schluessel } ?: run {
                val jetzt = System.currentTimeMillis()
                val e = CadSpeicher.neu(context)
                CadSpeicher.aendern(context, e.id) { it.copy(name = name, geaendert = jetzt, projektSchluessel = schluessel, projektOrdner = ordner, sendungen = listOf(Verlaufseintrag("rechner", text, jetzt))) }
            }
        } ?: return Ergebnis("Das Teil ließ sich nicht anlegen.", fehler = true)
        de.frank.jarvis.cad.DruckerKontakt.melden(listOf(fertig.id))
        val o = JSONObject().put("drucker_id", fertig.id).put("name", fertig.name)
        return Ergebnis(o.toString(), struktur = o)
    }

    private fun auftrag(a: JSONObject): Ergebnis {
        if (a.optString("drucker_id").isBlank() && a.optBoolean("alle")) {
            val o = JSONObject().put("teile", JSONArray(CadSpeicher.alle(context).take(200).map { e ->
                JSONObject().put("drucker_id", e.id).put("name", e.name).put("geaendert", e.geaendert).put("stand", DruckerAbgleich.standText(e))
                    .put("fotos", e.fotos.size).put("dateien", e.dateien.size).put("abgeschickt", e.sendungen.isNotEmpty()).put("modell", e.modell != null && e.bauplan == null)
                    .put("bild", de.frank.jarvis.cad.TeilBild.kennung(context, e))
                    .put("artefakt", e.artefakt)
            }))
            return Ergebnis(o.toString(), struktur = o, keineAenderung = true)
        }
        if (a.optString("drucker_id").isBlank()) {
            val liste = CadSpeicher.alle(context).take(8)
            return Ergebnis(JSONObject().put("teile", JSONArray(liste.map { JSONObject().put("drucker_id", it.id).put("name", it.name).put("geaendert", zeit(it.geaendert)).put("fotos", it.fotos.size).put("dateien", it.dateien.size) })).toString(), keineAenderung = true)
        }
        return mitEntwurf(a, helfer = false) { e ->
            val o = DruckerAbgleich.masseJson(e)
                .put("fotos", e.fotos.size).put("foto_namen", JSONArray(e.fotos))
                .put("artefakt", e.artefakt).put("standtext", DruckerAbgleich.standText(e)).put("druck", JSONArray(e.modell?.druck.orEmpty().map { JSONObject().put("name", it.first).put("wert", it.second) }))
                .put("dateien", JSONArray(e.dateien))
                .put("beschreibungen", JSONArray((e.sendungen.map { JSONObject().put("art", it.rolle).put("zeit", zeit(it.zeit)).put("text", it.text) }) +
                    listOfNotNull(e.beschreibung.trim().takeIf { it.isNotEmpty() }?.let { JSONObject().put("art", "noch nicht abgeschickt").put("text", it) })))
                .put("modell", e.modell?.let { JSONObject().put("datei", it.datei).put("gesendet", zeit(it.zeit)).put("dreiecke", it.dreiecke) } ?: JSONObject.NULL)
            Ergebnis(o.toString(), struktur = o, keineAenderung = true)
        }
    }

    /** Je Teil nacheinander: Stücke, Zusammenbau, Aufräumen und Maßabgleich kommen sich bei gleichzeitigen Aufrufen nicht in die Quere. */
    private val sperren = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private fun <T> jeTeil(id: String, arbeit: () -> T): T = synchronized(sperren.getOrPut(id) { Any() }) { arbeit() }

    /** Hat Frank genau dieses Teil gerade vor sich? Dann fragt der Helfer am Rechner im Sekundentakt nach, sonst selten (Akku). */
    private fun siehtGerade(id: String) = de.frank.jarvis.MainActivity.sichtbar && de.frank.jarvis.cad.CadAnsicht.offen && de.frank.jarvis.cad.CadAnsicht.entwurfId == id

    /** Die Maßliste als Text (reines JSON) und zusätzlich als Struktur. */
    private fun masseErgebnis(e: Entwurf, davor: String = "", keineAenderung: Boolean = false): Ergebnis {
        val o = DruckerAbgleich.masseJson(e).put("offen", siehtGerade(e.id))
        return Ergebnis(davor + o.toString(), struktur = o, keineAenderung = keineAenderung)
    }

    private fun setzen(a: JSONObject): Ergebnis = mitEntwurf(a) { e ->
        val liste = a.optJSONArray("setzen") ?: return@mitEntwurf Ergebnis("Bitte setzen als Liste angeben.", fehler = true)
        jeTeil(e.id) {
            var betroffen = emptyList<String>()
            val geoeffnet = a.optLong("geoeffnet")
            val seite = a.optString("seite_url").trim().takeIf { it.startsWith("https://") }
            if (seite != null && e.modell == null) return@jeTeil Ergebnis("Zu diesem Teil gibt es noch kein Modell, die Adresse kommt später.", fehler = true)
            val neu = CadSpeicher.aendern(context, e.id) { akt ->
                val n = DruckerAbgleich.setzen(akt, liste).also { betroffen = it.second }.first
                n.oeffnen?.takeIf { geoeffnet > 0 }?.let { n.copy(oeffnen = it.copy(erledigt = geoeffnet, meldung = a.optString("geoeffnet_meldung").trim().take(300))) } ?: n
            }?.let { n -> if (seite == null || n.modell?.seiteUrl == seite) n else CadSpeicher.aendern(context, e.id) { it.copy(modell = it.modell?.copy(seiteUrl = seite)) }.also { CadAuswertung.geaendert() } } ?: return@jeTeil Ergebnis("Das Teil gibt es nicht mehr.", fehler = true)
            if (geoeffnet > 0) { CadAuswertung.geaendert(); Logbuch.aktion("Drucker-Skill", "In PrusaSlicer öffnen: " + a.optString("geoeffnet_meldung").take(200)) }
            if (betroffen.isNotEmpty()) { CadAuswertung.geaendert(); Logbuch.aktion("Drucker-Skill", "Maße vom CAD Skill abgeglichen: " + betroffen.joinToString(", ")) }
            masseErgebnis(neu, keineAenderung = betroffen.isEmpty())
        }
    }

    private fun modell(a: JSONObject): Ergebnis = mitEntwurf(a) { e -> jeTeil(e.id) { modellAnnehmen(a, e) } }

    private fun modellAnnehmen(a: JSONObject, e: Entwurf): Ergebnis {
        val masse = a.optJSONArray("masse")
        val base = a.optString("inhalt_base64")
        if (base.isEmpty() && masse == null) return Ergebnis("Bitte eine Datei (dateiname, inhalt_base64) oder masse angeben.", fehler = true)
        val jetzt = System.currentTimeMillis()
        // Die Maße zuerst prüfen: Ein Fehler darin kostet nie die schon übertragene Datei (IllegalArgumentException geht als Fehler zurück).
        if (masse != null) DruckerAbgleich.definitionen(e, masse, jetzt)
        val ordner = CadSpeicher.modellOrdner(context, e.id)
        val eingang = File(ordner, "eingang").apply { mkdirs() }
        // Liegengebliebene Stücke abgebrochener Übertragungen nach einer halben Stunde wegräumen.
        eingang.listFiles()?.filter { jetzt - it.lastModified() > 30 * 60_000L }?.forEach { it.delete() }
        var datei: File? = null
        var dreiecke = 0
        if (base.isNotEmpty()) {
            val name = a.optString("dateiname").trim().substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(80)
            val endung = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (endung != "3mf" && endung != "stl") return Ergebnis("Bitte einen dateinamen mit der Endung .3mf oder .stl angeben.", fehler = true)
            // Vor dem Entschlüsseln begrenzen: Base64 ist ein Drittel größer als die Datei.
            if (base.length > MAX_STUECK * 4 / 3 + 1024) return Ergebnis("Dieses Stück ist größer als ${MAX_STUECK / 1_000_000} MB. Bitte in Stücken bis etwa 500 kB senden (teil, teile).", fehler = true)
            val bytes = runCatching { Base64.decode(base, Base64.DEFAULT) }.getOrNull() ?: return Ergebnis("inhalt_base64 ist kein gültiges Base64.", fehler = true)
            val teile = a.optInt("teile", 1).coerceAtLeast(1)
            val teil = a.optInt("teil", 1)
            if (teile > 200 || teil !in 1..teile) return Ergebnis("teil muss zwischen 1 und teile liegen (höchstens 200 Stücke).", fehler = true)
            // Je Übertragung eigene Stücke (kennung): Ein neuer Anlauf mischt sich nie mit Resten eines alten, auch nicht bei vertauschter Reihenfolge.
            val kennung = a.optString("kennung").filter { it.isLetterOrDigit() }.take(40)
            fun stueck(n: Int) = File(eingang, "${kennung}_$name.$teile.$n")
            val probe = File(eingang, "pruefung_${kennung}_${teil}_$jetzt.$endung")
            if (teile > 1) {
                stueck(teil).writeBytes(bytes)
                val da = (1..teile).map { stueck(it) }
                if (da.filter { it.isFile }.sumOf { it.length() } > MAX_BYTES) { da.forEach { it.delete() }; return Ergebnis("Die Datei ist größer als ${MAX_BYTES / 1_000_000} MB.", fehler = true) }
                if (da.any { !it.isFile }) return Ergebnis("Stück $teil von $teile angenommen; es fehlen noch: " + da.withIndex().filter { !it.value.isFile }.joinToString(", ") { (it.index + 1).toString() } + ".")
                probe.outputStream().use { aus -> da.forEach { aus.write(it.readBytes()) } }
            } else probe.writeBytes(bytes)
            // Erst prüfen, dann ersetzen: Eine kaputte Datei verdrängt nie das Modell, das Frank gerade sieht. Die Stücke bleiben bis zum Erfolg.
            dreiecke = try { NetzLeser.lesenMitAnzahl(probe).second } catch (t: Throwable) {
                probe.delete()
                return Ergebnis("Die Datei „$name“ lässt sich nicht als ${endung.uppercase()} lesen: " + (t.message ?: t.javaClass.simpleName), fehler = true)
            }
            // Neuer Dateiname je Sendung: Die Ansicht lädt sicher neu, die alte Datei verschwindet erst danach.
            val ziel = File(ordner, "${jetzt}_$name")
            if (!probe.renameTo(ziel)) { probe.copyTo(ziel, true); probe.delete() }
            if (teile > 1) (1..teile).forEach { stueck(it).delete() }
            datei = ziel
        }
        val neu = try {
            CadSpeicher.aendern(context, e.id) { akt ->
                val (m, roh) = if (masse != null) DruckerAbgleich.definitionen(akt, masse, jetzt) else akt.masse to akt.modell?.linien.orEmpty()
                // Die Datei für PrusaSlicer liegt mittig auf dem Druckbett: Die Linien wandern um dieselbe Strecke mit.
                val schub = if (masse != null) de.frank.jarvis.cad.ModellLinie.punkt(a.optJSONArray("linien_verschiebung")) else null
                val linien = if (schub == null) roh else roh.map { l -> l.copy(von = l.von.mapIndexed { i, v -> v + schub[i] }, bis = l.bis.mapIndexed { i, v -> v + schub[i] }) }
                val altesModell = akt.modell
                if (datei == null && altesModell == null) throw IllegalArgumentException("Zu diesem Teil gibt es noch kein Modell: Bitte die Datei mitschicken.")
                val modell = DruckModell(
                    datei = datei?.name ?: altesModell!!.datei, zeit = jetzt, dreiecke = if (datei != null) dreiecke else altesModell!!.dreiecke,
                    // Eine örtliche Adresse (127.0.0.1) verdrängt nie die auf dem Server.
                    seiteUrl = a.optString("seite_url").trim().let { neu -> val alt = altesModell?.seiteUrl.orEmpty(); if (neu.isEmpty() || (alt.startsWith("https://") && !neu.startsWith("https://"))) alt else neu }, hinweis = if (a.has("hinweis")) a.optString("hinweis").trim() else altesModell?.hinweis.orEmpty(), linien = linien,
                    druck = if (a.has("druck")) DruckModell.druckZeilen(a.optJSONArray("druck")) else altesModell?.druck.orEmpty(),
                )
                // Nichts geht still verloren: Ein Astra-Entwurf aus dem Handy und gemessene Werte, die die neue Liste nicht mehr führt, bleiben als Version.
                val basis = when {
                    akt.bauplan != null -> akt.versionSichern("vor dem Modell vom CAD Skill", jetzt).first
                    DruckerAbgleich.verliertWerte(akt.masse, m) -> akt.versionSichern("vor neuen Maßen vom CAD Skill", jetzt).first
                    else -> akt
                }
                basis.copy(bauplan = null, masse = m, vergeben = basis.vergeben + m.map { it.buchstabe }, modell = modell, fragen = emptyList(), geaendert = jetzt)
            }
        } catch (t: IllegalArgumentException) {
            // Die eben abgelegte Datei gehört zu keinem Modell: nicht verwaist liegen lassen.
            datei?.delete()
            throw t
        } ?: run { datei?.delete(); return Ergebnis("Das Teil gibt es nicht mehr.", fehler = true) }
        // Alte Modelldateien aufräumen (nur die aktuelle bleibt).
        if (datei != null) ordner.listFiles()?.filter { it.isFile && it.name != neu.modell?.datei }?.forEach { it.delete() }
        CadAuswertung.geaendert()
        // Ein neues Modell meldet sich von selbst (außer Frank sieht das Teil gerade an). Rechnet der CAD Skill es nach jedem Maß neu,
        // bleibt es still: Erst nach zehn Minuten Ruhe gilt ein geändertes Modell wieder als Neuigkeit.
        if (datei != null && !a.optBoolean("still") && jetzt - (e.modell?.zeit ?: 0) > 10 * 60_000L && !(de.frank.jarvis.cad.CadAnsicht.offen && de.frank.jarvis.cad.CadAnsicht.entwurfId == neu.id)) runCatching {
            val offen = neu.masse.filter { it.wert == null && !it.berechnet }.map { it.buchstabe }
            de.frank.jarvis.meldung.Meldungen.ereignis(context, de.frank.jarvis.meldung.Meldungsarten.ABLAGE, 0x44520000 or (neu.id.hashCode() and 0xFFFF),
                "3D-Modell da: ${neu.name}", // Wird auch vorgelesen: Der Satz muss ohne Blick auf den Bildschirm verständlich sein (Teil beim Namen, Anzahl statt Buchstabenliste).
                "Das 3D-Modell für dein Druckteil „${neu.name}“ ist fertig und liegt im Drucker-Skill." + (when (offen.size) { 0 -> ""; 1 -> " Ein Maß fehlt noch."; else -> " ${offen.size} Maße fehlen noch." }) + " Tippe auf die Meldung, um es zu öffnen.") { putExtra(de.frank.jarvis.cad.CadAnsicht.EXTRA_TEIL, neu.id) }
        }
        Logbuch.aktion("Drucker-Skill", "Modell vom CAD Skill für „${neu.name}“" + (if (datei != null) ", $dreiecke Dreiecke" else " (nur Maße)") + ", ${neu.masse.size} Maße")
        return masseErgebnis(neu, "Angekommen: Frank sieht das Modell von „${neu.name}“ jetzt im Drucker-Skill von Jarvis" + (if (datei != null) " ($dreiecke Dreiecke)" else "") +
            " mit ${neu.modell?.linien?.size ?: 0} beschrifteten Maßlinien. Sag ihm das in deiner Abschlussmeldung. Maßliste nach dem Abgleich:\n")
    }

    companion object {
        /** Kennung der Fähigkeit: Jarvis' eigenes Modell und seine Agenten bekommen diese Werkzeuge nicht (nur Plugin/MCP). */
        const val ID = "drucker_abgleich"
        private const val MAX_BYTES = 40_000_000L
        /** Größte Datei bzw. größtes Stück je Aufruf. */
        private const val MAX_STUECK = 4_000_000
        /** Schickt ein Teil an den CAD Skill, für Sprache und Rechner: derselbe Weg wie die Knöpfe ([de.frank.jarvis.ui.AppViewModel.druckerSenden]). */
        suspend fun abschicken(context: Context, e: Entwurf, text: String, neu: Boolean, trotzdem: Boolean = false, rechner: String = ""): Ergebnis {
            val t = text.trim()
            if (e.fotos.isEmpty() && e.dateien.isEmpty() && t.isEmpty() && e.beschreibung.isBlank() && e.sendungen.isEmpty()) return Ergebnis("„${e.name}“ hat weder Fotos noch Dateien noch eine Beschreibung.", fehler = true)
            if (!neu && t.isEmpty() && e.beschreibung.isBlank() && (e.fotos + e.dateien).all { it in e.fotosGesendet }) return Ergebnis("Es gibt nichts Neues zu schicken: Bitte die Ergänzung nennen.", fehler = true)
            val vm = withContext(Dispatchers.Main) { de.frank.jarvis.ui.AppViewModel.hole(context) }
            // Erst prüfen, welche Rechner an sind; bei mehreren entscheidet Frank, wie im Dialog am Handy.
            val ergaenzung = !neu && e.sendungen.isNotEmpty() && e.gespraech.isNotEmpty()
            val lage = vm.druckerLage(e.gespraech, ergaenzung = ergaenzung)
                ?: return Ergebnis("Nichts wurde geschickt: Der Jarvis-Server antwortet nicht, deshalb ist unklar, welcher Rechner an ist. Bitte gleich noch einmal.", fehler = true)
            if (lage.da.isEmpty()) return Ergebnis("Nichts wurde geschickt: Weder Mac noch Windows-PC noch Power-PC ist gerade online.", fehler = true)
            // Rechner, auf denen die Sitzung das Projekt nicht fände (es liegt noch nicht auf dem Server), stehen nicht zur Wahl.
            val moeglich = lage.da.filter { !lage.projektFehlt(e, it.kennung) }
            if (moeglich.isEmpty()) return Ergebnis("Nichts wurde geschickt: Das Projekt zu „${e.name}“ liegt bisher nur auf dem bisherigen Rechner (${lage.heimatTitel}), und der ist nicht online. Bitte ihn einschalten.",
                fehler = true, struktur = JSONObject().put("projekt_fehlt", true))
            val online = moeglich.joinToString(", ") { it.titel }
            val wunsch = rechner.trim().lowercase(Locale.ROOT)
            val ziel = if (wunsch.isEmpty()) moeglich.singleOrNull() else moeglich.firstOrNull { it.kennung == wunsch }
            if (ziel == null) return Ergebnis((if (wunsch.isEmpty()) "" else "Der ${de.frank.jarvis.data.RECHNER_NAMEN[wunsch] ?: wunsch} ist gerade nicht online oder hat das Projekt noch nicht. ") +
                "An welchen Rechner soll „${e.name}“ gehen? Möglich: $online. Nichts wurde geschickt; frag Frank und ruf dann mit rechner = ${moeglich.joinToString(" oder ") { it.kennung }} erneut auf.", fehler = true,
                struktur = JSONObject().put("rechner_wahl", org.json.JSONArray().apply { moeglich.forEach { put(JSONObject().put("kennung", it.kennung).put("titel", it.titel)) } }))
            // Liegt die bisherige Sitzung auf einem anderen Rechner, startet dort eine neue; das Projekt kommt vom Server.
            val neueSitzung = ergaenzung && lage.neueSitzung(ziel.kennung)
            // Zwei Sitzungen am selben Teil überschrieben sich gegenseitig: erst warnen, wie der Dialog am Handy.
            if ((neu || neueSitzung) && !trotzdem && vm.druckerSitzungLaeuft(e.gespraech)) return Ergebnis("An „${e.name}“ arbeitet gerade noch eine Sitzung, oder sie wartet auf Franks Antwort. Nichts wurde geschickt. " +
                "Besser erst fertig werden lassen; will Frank es trotzdem jetzt, noch einmal mit trotzdem = true.", fehler = true, struktur = JSONObject().put("sitzung_laeuft", true))
            // Franks Text zuerst am Teil sichern: Scheitert das Senden, steht er dort im Feld. Ein zweiter Versuch hängt ihn nicht noch einmal an.
            val stand = withContext(CadSpeicher.schreiber) {
                CadSpeicher.aendern(context, e.id) { a -> if (t.isEmpty() || a.beschreibung.trim().endsWith(t)) a else a.copy(beschreibung = listOf(a.beschreibung.trim(), t).filter { it.isNotEmpty() }.joinToString("\n")) }
            } ?: return Ergebnis("Das Teil gibt es nicht mehr.", fehler = true)
            CadAuswertung.geaendert()
            // Ein neuer Auftrag wechselt das Gespräch und geht deshalb nie mitten im Sprachgespräch raus: vormerken, er startet gleich danach von selbst.
            if (withContext(Dispatchers.Main) { vm.druckerVormerken(stand, neu, ziel.kennung, neueSitzung, trotzdem) }) return Ergebnis("„${e.name}“ geht an den CAD Skill (${ziel.titel}), sobald dieses Sprachgespräch zu Ende ist." + if (neu) " Er liest dann alles neu ein; die neue Form ersetzt die alte." else "")
            val antwort = kotlinx.coroutines.CompletableDeferred<String?>()
            withContext(Dispatchers.Main) { vm.druckerSenden(stand, neuEinlesen = neu, ziel = ziel.kennung, neueSitzung = neueSitzung) { antwort.complete(it) } }
            var da = false
            val grund = kotlinx.coroutines.withTimeoutOrNull(30_000) { antwort.await().also { da = true } }
            return when {
                !da -> Ergebnis("„${e.name}“ wird gerade an den CAD Skill geschickt. Der Stand steht gleich im Drucker-Skill.")
                grund == null -> Ergebnis("„${e.name}“ ist beim CAD Skill (Opus, ${ziel.titel}). " + if (neu) "Er liest alles neu ein; die neue Form ersetzt die alte." else "Die geänderte Form ersetzt danach die bisherige.")
                else -> Ergebnis("Nicht abgeschickt: $grund Der Text steht am Handy beim Teil.", fehler = true)
            }
        }
    }
}
