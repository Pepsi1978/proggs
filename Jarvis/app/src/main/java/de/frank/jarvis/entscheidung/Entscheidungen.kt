package de.frank.jarvis.entscheidung

import android.content.Context
import de.frank.jarvis.observability.Logbuch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.random.Random

/**
 * Eine Entscheidung unter Tools → Entscheidungen: oben der Entscheidungssatz, dazu die eingesprochene Begründung
 * (warum, wieso, Hintergründe). Beide dürfen leer sein (Papierkorb leert sie zum neuen Einsprechen).
 * [begruendungVorKi] hält die Fassung vor der ersten KI-Verbesserung für „Rückgängig“; null = nichts rückgängig zu machen.
 */
data class Entscheidung(
    val id: Long,
    val reiter: Long,
    val satz: String,
    val begruendung: String = "",
    val begruendungVorKi: String? = null,
    val erstellt: Long = System.currentTimeMillis(),
    val geaendert: Long = System.currentTimeMillis(),
    val geloescht: Boolean = false,
    /** Platz innerhalb des Reiters (klein = oben). */
    val rang: Double = erstellt.toDouble(),
)

/** Ein Entscheidungsbereich (Reiter oben in der Ansicht). */
data class EntscheidungsReiter(
    val id: Long,
    val name: String,
    val rang: Double,
    val geloescht: Boolean = false,
    val geaendert: Long = System.currentTimeMillis(),
)

/** Feste ids der Standard-Reiter, damit Handy und Tablet dieselben haben (nicht mit Mentalität verwechselbar). */
const val ENTSCHEIDUNG_ALLGEMEIN_ID = 101L
const val ENTSCHEIDUNG_ARBEIT_ID = 102L
const val ENTSCHEIDUNG_PRIVAT_ID = 103L
const val MAX_ENTSCHEIDUNG_REITER_NAME = 30

/**
 * Franks Entscheidungen: je Eintrag eine kleine JSON-Datei unter `filesDir/entscheidungen/` (`e_<id>.json`), je eigener oder
 * geänderter Reiter `r_<id>.json`; gelöscht wird nur als Grabstein in der Datei. Abgeglichen mit dem Tablet über
 * [de.frank.jarvis.abgleich.GedaechtnisAbgleich] wie die Veränderungen. Die drei Standard-Reiter gibt es auch ohne Datei.
 */
object Entscheidungen {
    const val ORDNER = "entscheidungen"
    private val sperre = Any()
    @Volatile private var geladen = false
    private val alle = HashMap<Long, Entscheidung>()
    private val alleReiter = HashMap<Long, EntscheidungsReiter>()

    private val STANDARD = listOf(
        EntscheidungsReiter(ENTSCHEIDUNG_ALLGEMEIN_ID, "Allgemein", 0.0, geaendert = 0L),
        EntscheidungsReiter(ENTSCHEIDUNG_ARBEIT_ID, "Arbeit", 1.0, geaendert = 0L),
        EntscheidungsReiter(ENTSCHEIDUNG_PRIVAT_ID, "Privat", 2.0, geaendert = 0L),
    )

    private val _stand = MutableStateFlow<List<Entscheidung>>(emptyList())
    /** Nicht gelöschte Entscheidungen, nach Reiter-Reihenfolge und [Entscheidung.rang]. */
    val stand: StateFlow<List<Entscheidung>> = _stand.asStateFlow()
    private val _reiter = MutableStateFlow(STANDARD)
    val reiter: StateFlow<List<EntscheidungsReiter>> = _reiter.asStateFlow()
    /** Der in der Ansicht geöffnete Reiter (bleibt beim Schließen erhalten). */
    val gewaehlterReiter = MutableStateFlow(ENTSCHEIDUNG_ALLGEMEIN_ID)

    private val letzteId = java.util.concurrent.atomic.AtomicLong(0)
    private fun neueId(): Long {
        val vorschlag = System.currentTimeMillis() * 1000 + Random.nextInt(1000)
        return letzteId.updateAndGet { maxOf(it + 1, vorschlag) }
    }

    private fun ordner(app: Context) = File(app.filesDir, ORDNER).apply { mkdirs() }

    fun sicher(context: Context): List<Entscheidung> {
        if (geladen) return _stand.value
        synchronized(sperre) { if (!geladen) { einlesen(context.applicationContext); geladen = true } }
        return _stand.value
    }

    /** Nach dem Abgleich: neu einlesen und das Live-Gedächtnis nachziehen. */
    fun neuLaden(context: Context) {
        val app = context.applicationContext
        synchronized(sperre) { einlesen(app); geladen = true }
        auffrischen(app, "Geräteabgleich")
    }

    fun vonAussen(block: () -> Unit) = synchronized(sperre) { block() }

    private fun einlesen(app: Context) {
        alle.clear()
        alleReiter.clear()
        ordner(app).listFiles { f -> f.isFile && f.name.endsWith(".json") }?.forEach { f ->
            runCatching {
                val j = JSONObject(f.readText())
                when {
                    f.name.startsWith("e_") -> aus(j).let { alle[it.id] = it }
                    f.name.startsWith("r_") -> reiterAus(j).let { alleReiter[it.id] = it }
                }
            }.onFailure { Logbuch.fehler("Entscheidungen", it, "${f.name} unlesbar") }
        }
        veroeffentlichen()
    }

    /** Standard-Reiter ohne eigene Datei zählen mit; eine Datei (auch ein Grabstein) geht vor. */
    private fun reiterListe(): List<EntscheidungsReiter> =
        (STANDARD.filter { it.id !in alleReiter } + alleReiter.values).filter { !it.geloescht }.sortedWith(compareBy<EntscheidungsReiter> { it.rang }.thenBy { it.id })
            .ifEmpty { listOf(STANDARD.first()) }

    private fun veroeffentlichen() {
        val liste = reiterListe()
        val reihe = liste.withIndex().associate { (i, r) -> r.id to i }
        val erster = liste.first().id
        _reiter.value = liste
        _stand.value = alle.values.filter { !it.geloescht }
            .sortedWith(compareBy<Entscheidung> { reihe[it.reiter] ?: reihe.getValue(erster) }.thenBy { it.rang }.thenBy { it.erstellt })
        if (liste.none { it.id == gewaehlterReiter.value }) gewaehlterReiter.value = erster
    }

    /** Reiter, unter dem ein Eintrag erscheint: sein eigener, oder der erste, falls seiner nicht (mehr) existiert. */
    fun effektiverReiter(e: Entscheidung, liste: List<EntscheidungsReiter> = _reiter.value): Long =
        if (liste.any { it.id == e.reiter }) e.reiter else liste.firstOrNull()?.id ?: ENTSCHEIDUNG_ALLGEMEIN_ID

    fun imReiter(reiterId: Long, alleEintraege: List<Entscheidung> = _stand.value, liste: List<EntscheidungsReiter> = _reiter.value): List<Entscheidung> =
        alleEintraege.filter { effektiverReiter(it, liste) == reiterId }

    private fun auffrischen(app: Context, anlass: String) {
        runCatching { de.frank.jarvis.gedaechtnis.Lagebild.anstossen(app, listOf(de.frank.jarvis.gedaechtnis.Bereich.ENTSCHEIDUNGEN), anlass) }
    }

    private fun nachAenderung(app: Context, anlass: String) {
        runCatching { de.frank.jarvis.abgleich.GedaechtnisAbgleich.anstossen() }
        auffrischen(app, anlass)
    }

    private fun ablegen(ziel: File, inhalt: JSONObject): Boolean = try {
        val teil = File(ziel.path + ".teil")
        teil.writeText(inhalt.toString())
        if (!teil.renameTo(ziel)) { ziel.delete(); check(teil.renameTo(ziel)) { "${ziel.name} ließ sich nicht ersetzen" } }
        true
    } catch (e: Exception) {
        Logbuch.fehler("Entscheidungen", e, "Speichern")
        false
    }

    /**
     * Lesen, Ändern und Schreiben in einem Zug unter der Sperre: der Stand kommt aus der Datei (der Abgleich kann sie eben ersetzt
     * haben), sonst aus dem Speicher. Unverändert wird nichts geschrieben, sonst schlüge eine neue Zeit jüngere Änderungen des anderen Geräts.
     */
    private fun schreibe(context: Context, id: Long, neuAnlegen: Entscheidung? = null, aendern: (Entscheidung) -> Entscheidung): Entscheidung? {
        val app = context.applicationContext
        sicher(app)
        val ergebnis: Entscheidung
        synchronized(sperre) {
            val ziel = File(ordner(app), "e_$id.json")
            val alt = neuAnlegen ?: (runCatching { aus(JSONObject(ziel.readText())) }.getOrNull() ?: alle[id])?.takeIf { !it.geloescht } ?: return null
            val neu = aendern(alt)
            if (neuAnlegen == null && neu.copy(geaendert = 0) == alt.copy(geaendert = 0)) { alle[id] = alt; veroeffentlichen(); return alt }
            val n = neu.copy(geaendert = System.currentTimeMillis())
            if (!ablegen(ziel, json(n))) return null
            alle[n.id] = n
            veroeffentlichen()
            ergebnis = n
        }
        nachAenderung(app, "Entscheidungen geändert")
        return ergebnis
    }

    fun finde(context: Context, id: Long): Entscheidung? = sicher(context).firstOrNull { it.id == id }

    /** Neue Entscheidung unten im Reiter [reiterId] (unbekannt = erster Reiter). */
    fun anlegen(context: Context, satz: String, begruendung: String = "", reiterId: Long = gewaehlterReiter.value): Entscheidung? {
        sicher(context)
        val ziel = reiterId.takeIf { id -> _reiter.value.any { it.id == id } } ?: _reiter.value.first().id
        val rang = (imReiter(ziel).maxOfOrNull { it.rang } ?: 0.0) + 1.0
        val e = Entscheidung(neueId(), ziel, satz.trim(), begruendung.trim(), rang = rang)
        return schreibe(context, e.id, neuAnlegen = e) { it }
    }

    fun satzSetzen(context: Context, id: Long, satz: String): Entscheidung? = schreibe(context, id) { it.copy(satz = satz.trim()) }

    /** Begründung von Hand, per Diktat oder per Sprache geändert: „Rückgängig“ gilt danach nicht mehr (es nähme die neue Änderung mit weg). */
    fun begruendungSetzen(context: Context, id: Long, text: String): Entscheidung? =
        schreibe(context, id) { if (it.begruendung == text.trim()) it else it.copy(begruendung = text.trim(), begruendungVorKi = null) }

    /** Hängt [mehr] unter der Sperre an den frischen Stand der Begründung an. */
    fun begruendungErgaenzen(context: Context, id: Long, mehr: String): Entscheidung? =
        schreibe(context, id) { it.copy(begruendung = listOf(it.begruendung.trim(), mehr.trim()).filter { t -> t.isNotEmpty() }.joinToString(" "), begruendungVorKi = null) }

    /** KI-Kurzsatz nach dem Einsprechen: nur, solange Frank den Satz nicht inzwischen selbst getippt oder eingesprochen hat. */
    fun satzWennLeer(context: Context, id: Long, satz: String): Entscheidung? =
        schreibe(context, id) { if (it.satz.isBlank()) it.copy(satz = satz.trim()) else it }

    /**
     * KI-Fassung übernehmen, nur wenn die Begründung noch genau [vorher] ist (sonst bleibt alles, wie es ist, und der Aufrufer meldet es).
     * [vorher] wird als Stand vor dieser letzten KI-Verbesserung für „Rückgängig“ gemerkt.
     */
    fun kiFassungSetzen(context: Context, id: Long, vorher: String, fassung: String): Entscheidung? =
        schreibe(context, id) { if (it.begruendung.trim() != vorher.trim()) it else it.copy(begruendung = fassung.trim(), begruendungVorKi = vorher.trim()) }

    /** Stellt die Begründung vor der ersten KI-Verbesserung wieder her. */
    fun kiRueckgaengig(context: Context, id: Long): Entscheidung? =
        schreibe(context, id) { e -> e.begruendungVorKi?.let { e.copy(begruendung = it, begruendungVorKi = null) } ?: e }

    /** Papierkorb an der Begründung: leert sie ganz (auch das KI-Original). */
    fun begruendungLeeren(context: Context, id: Long): Entscheidung? = schreibe(context, id) { it.copy(begruendung = "", begruendungVorKi = null) }

    fun loeschen(context: Context, id: Long): Entscheidung? = schreibe(context, id) { it.copy(geloescht = true) }

    /** Verschiebt eine Entscheidung ans Ende des Reiters [reiterId]; steht sie schon dort, bleibt alles, wie es ist. */
    fun verschieben(context: Context, id: Long, reiterId: Long): Entscheidung? =
        schreibe(context, id) { e ->
            if (_reiter.value.none { it.id == reiterId } || effektiverReiter(e) == reiterId) e
            else e.copy(reiter = reiterId, rang = (imReiter(reiterId).filter { it.id != e.id }.maxOfOrNull { it.rang } ?: 0.0) + 1.0)
        }

    /** Setzt eine Entscheidung innerhalb ihres Reiters an Platz [platz] (1 = oben, größer als die Anzahl = unten), wie das Ziehen in der Ansicht. */
    fun anPlatz(context: Context, id: Long, platz: Int): Entscheidung? {
        val e = finde(context, id) ?: return null
        val ids = imReiter(effektiverReiter(e)).map { it.id }.filter { it != id }.toMutableList()
        ids.add((platz - 1).coerceIn(0, ids.size), id)
        reihenfolge(context, ids)
        return finde(context, id)
    }

    /**
     * Neue Reihenfolge eines Reiters nach Ziehen: [ids] von oben nach unten. Wurde genau ein Eintrag verschoben (Drag-and-Drop),
     * bekommt nur er einen Rang zwischen seinen neuen Nachbarn; die übrigen Dateien bleiben unberührt, damit der Abgleich
     * keine gleichzeitigen Textänderungen des anderen Geräts an ihnen überschreibt. Sonst werden die Plätze neu durchnummeriert.
     */
    fun reihenfolge(context: Context, ids: List<Long>) {
        val app = context.applicationContext
        sicher(app)
        var geschrieben = false
        synchronized(sperre) {
            val stand = ids.mapNotNull { id -> alle[id]?.takeIf { !it.geloescht } }
            val alt = stand.sortedWith(compareBy<Entscheidung> { it.rang }.thenBy { it.erstellt }).map { it.id }
            val neu = stand.map { it.id }
            fun schreibeRang(id: Long, rang: Double) {
                val ziel = File(ordner(app), "e_$id.json")
                val e = (runCatching { aus(JSONObject(ziel.readText())) }.getOrNull() ?: alle[id])?.takeIf { !it.geloescht } ?: return
                if (e.rang == rang) { alle[id] = e; return }
                val n = e.copy(rang = rang, geaendert = System.currentTimeMillis())
                if (ablegen(ziel, json(n))) { alle[id] = n; geschrieben = true }
            }
            if (alt != neu) {
                val i = neu.indices.first { neu[it] != alt[it] }
                val j = neu.indices.last { neu[it] != alt[it] }
                val bewegt = when {
                    neu[i] == alt[j] && neu.subList(i + 1, j + 1) == alt.subList(i, j) -> neu[i]
                    neu[j] == alt[i] && neu.subList(i, j) == alt.subList(i + 1, j + 1) -> neu[j]
                    else -> null
                }
                if (bewegt != null) {
                    val k = neu.indexOf(bewegt)
                    val vor = neu.getOrNull(k - 1)?.let { alle[it]?.rang }
                    val nach = neu.getOrNull(k + 1)?.let { alle[it]?.rang }
                    val rang = when {
                        vor != null && nach != null -> (vor + nach) / 2.0
                        vor != null -> vor + 1.0
                        nach != null -> nach - 1.0
                        else -> 0.0
                    }
                    if ((vor == null || rang > vor) && (nach == null || rang < nach)) schreibeRang(bewegt, rang)
                    else neu.forEachIndexed { n, id -> schreibeRang(id, n.toDouble()) }
                } else neu.forEachIndexed { n, id -> schreibeRang(id, n.toDouble()) }
            }
            veroeffentlichen()
        }
        if (geschrieben) nachAenderung(app, "Reihenfolge der Entscheidungen geändert")
    }

    /** Prüft einen neuen Reiternamen ([ausser] = der Reiter, der umbenannt wird); liefert den Grund, wenn er nicht geht, sonst null. */
    fun reiterNamePruefen(name: String, ausser: Long? = null): String? {
        val sauber = name.trim()
        val norm = normiert(sauber)
        return when {
            norm.isEmpty() -> "Der Name braucht mindestens einen Buchstaben oder eine Ziffer."
            sauber.length > MAX_ENTSCHEIDUNG_REITER_NAME -> "Der Name darf höchstens $MAX_ENTSCHEIDUNG_REITER_NAME Zeichen haben."
            _reiter.value.any { it.id != ausser && normiert(it.name) == norm } -> "Einen Reiter „$sauber“ gibt es schon."
            else -> null
        }
    }

    /** Legt einen Reiter hinten an und öffnet ihn. Liefert null bei Erfolg, sonst den Grund. */
    fun reiterAnlegen(context: Context, name: String): String? {
        val app = context.applicationContext
        sicher(app)
        reiterNamePruefen(name)?.let { return it }
        val r: EntscheidungsReiter
        synchronized(sperre) {
            reiterNamePruefen(name)?.let { return it }
            r = EntscheidungsReiter(neueId(), name.trim(), (_reiter.value.maxOfOrNull { it.rang } ?: 0.0) + 1.0)
            if (!ablegen(File(ordner(app), "r_${r.id}.json"), reiterJson(r))) return "Der Reiter ließ sich nicht speichern (Speicher voll?)."
            alleReiter[r.id] = r
            veroeffentlichen()
            gewaehlterReiter.value = r.id
        }
        nachAenderung(app, "Entscheidungs-Reiter angelegt")
        return null
    }

    /**
     * Benennt einen Reiter um; seine Entscheidungen bleiben (sie hängen an der id). Ein Standard-Reiter bekommt dabei seine eigene Datei.
     * Liefert null bei Erfolg, sonst den Grund.
     */
    fun reiterUmbenennen(context: Context, id: Long, name: String): String? {
        val app = context.applicationContext
        sicher(app)
        reiterNamePruefen(name, ausser = id)?.let { return it }
        synchronized(sperre) {
            // Frisch aus der Datei: der Abgleich kann sie eben ersetzt haben (etwa durch einen Grabstein vom Tablet).
            val datei = File(ordner(app), "r_$id.json")
            val gelesen = runCatching { reiterAus(JSONObject(datei.readText())) }.getOrNull()
            if (gelesen?.geloescht == true) { alleReiter[id] = gelesen; veroeffentlichen(); return "Diesen Reiter gibt es nicht mehr." }
            val r = gelesen ?: alleReiter[id]?.takeIf { !it.geloescht } ?: STANDARD.firstOrNull { it.id == id && id !in alleReiter }
                ?: return "Diesen Reiter gibt es nicht mehr."
            reiterNamePruefen(name, ausser = id)?.let { return it }
            if (r.name == name.trim()) return null
            val n = r.copy(name = name.trim(), geaendert = System.currentTimeMillis())
            if (!ablegen(datei, reiterJson(n))) return "Der Reiter ließ sich nicht speichern (Speicher voll?)."
            alleReiter[id] = n
            veroeffentlichen()
        }
        nachAenderung(app, "Entscheidungs-Reiter umbenannt")
        return null
    }

    /** Löscht einen Reiter samt seiner Entscheidungen (als Grabsteine). Der letzte Reiter bleibt. */
    fun reiterLoeschen(context: Context, id: Long): Boolean {
        val app = context.applicationContext
        sicher(app)
        synchronized(sperre) {
            val liste = _reiter.value
            if (liste.size <= 1) return false
            val r = liste.firstOrNull { it.id == id } ?: return false
            val jetzt = System.currentTimeMillis()
            alle.values.filter { !it.geloescht && it.reiter == id }.forEach { e ->
                val n = e.copy(geloescht = true, geaendert = jetzt)
                if (ablegen(File(ordner(app), "e_${e.id}.json"), json(n))) alle[e.id] = n
            }
            val grab = r.copy(geloescht = true, geaendert = jetzt)
            if (!ablegen(File(ordner(app), "r_$id.json"), reiterJson(grab))) return false
            alleReiter[id] = grab
            val i = liste.indexOfFirst { it.id == id }
            veroeffentlichen()
            if (gewaehlterReiter.value == id) {
                val rest = _reiter.value
                gewaehlterReiter.value = rest[(i - 1).coerceIn(0, rest.lastIndex)].id
            }
        }
        nachAenderung(app, "Entscheidungs-Reiter gelöscht")
        return true
    }

    /** Reiter nach Namen (Groß-/Kleinschreibung, Umlautschreibweise und Satzzeichen egal), nie ein ähnlicher als Ersatz. */
    fun reiterFinden(angabe: String): EntscheidungsReiter? {
        val roh = normiert(angabe)
        val n = roh.removePrefix("reiter").removeSuffix("reiter")
        // Erst wörtlich (Namen wie „Reiterhof“ oder „Reiter“), dann ohne das gesprochene „Reiter“ davor oder dahinter.
        return _reiter.value.firstOrNull { normiert(it.name) == roh } ?: _reiter.value.firstOrNull { normiert(it.name) == n }
    }

    fun normiert(name: String): String = name.trim().lowercase(Locale.GERMAN)
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        .replace(Regex("[^a-z0-9]"), "")

    /** Für das Live-Gedächtnis: jede Entscheidung mit Satz und vollständiger Begründung, je Reiter. */
    fun gedaechtnis(context: Context): String {
        val alleEintraege = sicher(context)
        val liste = _reiter.value
        if (alleEintraege.isEmpty()) return "Frank hat noch keine Entscheidungen festgehalten (Reiter: ${liste.joinToString(", ") { it.name }})."
        return liste.mapNotNull { r ->
            val eintraege = imReiter(r.id, alleEintraege, liste)
            if (eintraege.isEmpty()) null
            else "Reiter „${r.name}“:\n" + eintraege.joinToString("\n") { e ->
                "- " + (e.satz.ifBlank { "(noch ohne Entscheidungssatz)" }).replace(Regex("\\s+"), " ") +
                    (if (e.begruendung.isBlank()) "" else " — Begründung: " + e.begruendung.replace(Regex("\\s+"), " ")) +
                    " [id ${e.id}, ${datum(e.erstellt)}]"
            }
        }.joinToString("\n")
    }

    fun datum(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.of("Europe/Berlin")).toLocalDate()
        .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))

    private fun json(e: Entscheidung) = JSONObject()
        .put("id", e.id).put("reiter", e.reiter).put("satz", e.satz).put("begruendung", e.begruendung)
        .apply { e.begruendungVorKi?.let { put("begruendungVorKi", it) } }
        .put("erstellt", e.erstellt).put("geaendert", e.geaendert).put("geloescht", e.geloescht).put("rang", e.rang)

    private fun aus(j: JSONObject): Entscheidung {
        val erstellt = j.optLong("erstellt")
        return Entscheidung(
            id = j.getLong("id"),
            reiter = j.optLong("reiter", ENTSCHEIDUNG_ALLGEMEIN_ID),
            satz = j.optString("satz"),
            begruendung = j.optString("begruendung"),
            begruendungVorKi = if (j.has("begruendungVorKi") && !j.isNull("begruendungVorKi")) j.optString("begruendungVorKi") else null,
            erstellt = erstellt,
            geaendert = j.optLong("geaendert"),
            geloescht = j.optBoolean("geloescht"),
            rang = if (j.has("rang")) j.optDouble("rang") else erstellt.toDouble(),
        )
    }

    private fun reiterJson(r: EntscheidungsReiter) = JSONObject()
        .put("id", r.id).put("name", r.name).put("rang", r.rang).put("geloescht", r.geloescht).put("geaendert", r.geaendert)

    private fun reiterAus(j: JSONObject) = EntscheidungsReiter(
        j.getLong("id"), j.optString("name").ifBlank { "Reiter" }, j.optDouble("rang", 0.0), j.optBoolean("geloescht"), j.optLong("geaendert"),
    )
}
