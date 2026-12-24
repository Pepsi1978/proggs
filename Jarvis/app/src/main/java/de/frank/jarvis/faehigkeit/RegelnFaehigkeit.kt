package de.frank.jarvis.faehigkeit

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import de.frank.jarvis.gedaechtnis.Langzeitkontext
import android.util.AtomicFile
import de.frank.jarvis.observability.Logbuch
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ein Eintrag einer Merkdatei: eine Regel, ein Ziel oder eine Notiz über Frank. [quelle] = woher er kam: leer = von Frank
 * selbst (Einstellungen, jarvis_merken) oder aus der Zeit vor der Herkunftskennung; „Gespräch“ oder „Tagebuch“ = von einem
 * Lernlauf angelegt. Nur gelernte Einträge darf ein Lernlauf von sich aus wieder entfernen.
 */
data class Regel(
    val id: Int, val text: String, val stand: String, val quelle: String = "",
    /** Belegter Geltungsbereich (App, Aufgabe, Situation); leer = allgemeine Arbeitsweise, nie eine Handlungsfreigabe. */
    val geltung: String = "",
    /** Letzter Gültigkeitstag (TT.MM.JJJJ); leer = unbefristet. Abgelaufene Einträge stehen nicht mehr im Kontext. */
    val bis: String = "",
    /** Wo und wobei Frank es gesagt hat (z. B. „Programmierauftrag Jarvis“). */
    val anlass: String = "",
) {
    val gelernt: Boolean get() = quelle.isNotEmpty()

    /** Klingt nach einer Erlaubnis, etwas ohne Rückfrage zu tun. */
    val erlaubnis: Boolean get() = Merkdatei.istErlaubnis(text)

    /** true = [bis] liegt vor [heute]. */
    fun abgelaufen(heute: LocalDate = LocalDate.now()): Boolean = Merkdatei.tag(bis)?.isBefore(heute) == true

    /** Geltung, Frist und Herkunft als Zusatz hinter dem Text; leer, wenn nichts davon gesetzt ist. */
    fun zusatz(mitErlaubnisPruefung: Boolean = true, mitHerkunft: Boolean = true): String {
        val teile = buildList {
            if (mitErlaubnisPruefung && erlaubnis) add(
                if (geltung.isNotEmpty()) "ERLAUBNIS nur hierfür: $geltung"
                else "Erlaubnis mit unklarem Geltungsbereich: keine pauschale Freigabe, außerhalb des ursprünglichen Falls vorher kurz fragen",
            ) else if (geltung.isNotEmpty()) add("gilt nur: $geltung")
            if (bis.isNotEmpty()) add(if (abgelaufen()) "abgelaufen seit $bis, gilt nicht mehr" else "bis $bis")
            // Der Anlass steht nur beim Lesen und Pflegen (jarvis_gemerktes_lesen). Gelerntes bleibt auch im Kontext erkennbar, knapp als „gelernt“:
            // Es ist nicht Franks ausdrückliche Vorgabe und begründet keine Rechte.
            if (mitHerkunft && anlass.isNotEmpty()) add("Anlass: $anlass")
            if (gelernt) add(if (mitHerkunft) "gelernt aus $quelle" else "gelernt")
        }
        return if (teile.isEmpty()) "" else " (" + teile.joinToString("; ") + ")"
    }
}

/**
 * Eine Datei, die Jarvis selbst pflegt und jedem Modell als Kontext beilegt: dem Plugin (Anleitung und
 * Werkzeug-Ergebnisse), dem eigenen Chat, den Agenten und der Tagesauswertung. Es gibt vier davon:
 * [Regeln] (wie Jarvis arbeiten soll), [Ziele] (was Frank erreichen will), [UeberFrank] (was Jarvis über Frank weiß) und
 * [Programmierregeln] (wie Jarvis Programmieraufträge steuert und den Programmierer instruiert; reiner Jarvis-Kontext, geht nie an Programmier-Sitzungen).
 * Im Code stehen deshalb keine einzelnen Regeln, Ziele oder Angaben über Frank, nur dieser Speicher.
 *
 * - ids werden nie wiederverwendet (Zähler `naechsteId` in der Datei): Eine veraltete id trifft nie einen fremden Eintrag.
 * - Geschrieben wird atomar über [AtomicFile] (mit fsync und Sicherung).
 * - Ist die Datei vorhanden, aber unlesbar, wird sie als `<name>.defekt-<zeit>` gesichert, weggeräumt, und Jarvis beginnt
 *   leer neu (Hinweis in [alsKontext] und [neuBegonnen]). Nur wenn das Sichern scheitert, bleibt die Datei gesperrt;
 *   sonst würde das nächste Merken alle Einträge unwiederbringlich überschreiben.
 */
open class Merkdatei(
    private val dateiname: String,
    /** Sicherung gegen ungebremstes Wachstum, kein Alltagslimit: Sie muss weit über dem liegen, was Frank wirklich sammelt. */
    internal val hoechstens: Int,
    private val kopf: String,
    /** Einträge, mit denen die Datei beim allerersten Lesen angelegt wird. Eine vorhandene (auch leere) Datei bleibt unberührt. */
    private val vorgabe: List<String> = emptyList(),
) {
    private fun datei(context: Context) = File(context.applicationContext.filesDir, dateiname)

    /** Name der Datei unter filesDir (für den Geräteabgleich). */
    val name: String get() = dateiname

    /**
     * Für den Geräteabgleich: [block] setzt die Fassung des anderen Geräts an den Platz der Datei, unter derselben Sperre wie
     * jedes eigene Lesen und Schreiben. Danach gilt sie wie selbst geschrieben: Plugin und Oberfläche lesen neu.
     */
    @Synchronized
    fun vonAussen(block: () -> Unit) {
        block()
        zwischen = null
        zuletztGeaendert = System.currentTimeMillis()
        _stand.update { it + 1 }
    }

    /** Inhalt der Datei. [defekt] = vorhanden, aber nicht lesbar (Grund), dann wird nichts geschrieben. */
    private class Stand(val eintraege: List<Regel>, val naechsteId: Int, val defekt: String? = null)

    /** Zuletzt gelesener oder geschriebener Stand samt Änderungszeit und Größe der Datei. */
    @Volatile private var zwischen: Triple<Long, Long, Stand>? = null
    /** Änderungszeit der defekten Datei, die schon gesichert ist (nicht bei jedem Lesen erneut kopieren). */
    @Volatile private var gesichert = 0L

    /**
     * Gesetzt, wenn eine beschädigte Datei gesichert und leer neu begonnen wurde (Text für Frank).
     * Steht im Kontext der Modelle, bis wieder etwas geschrieben wurde; die Oberfläche kann ihn anzeigen.
     */
    @Volatile var neuBegonnen: String? = null
        private set

    @Synchronized
    private fun lies(context: Context): Stand {
        val f = datei(context)
        zwischen?.let { (zeit, laenge, s) -> if (f.lastModified() == zeit && f.length() == laenge) return s }
        val text = try {
            String(AtomicFile(f).readFully(), Charsets.UTF_8)
        } catch (_: FileNotFoundException) {
            // Wurde die Datei nach einem Defekt weggeräumt, nie still die Vorgabe darüberlegen: Franks Fassung liegt in der
            // Sicherung, und die Warnung (neuBegonnen) soll bleiben, bis er selbst etwas schreibt.
            val gesichert = f.parentFile?.listFiles { d -> d.name.startsWith("$dateiname.defekt-") }?.isNotEmpty() == true
            // Nach einem Defekt zählen die ids hinter denen der Sicherung weiter: Eine alte id (etwa noch im Kontext von ChatGPT)
            // träfe sonst einen neuen, fremden Eintrag.
            // Zwischengespeichert wie bei der Vorgabe (fehlende Datei: Zeit und Länge 0), sonst läse jedes Lesen die Sicherungen neu.
            if (gesichert) return Stand(emptyList(), naechsteAusSicherungen(f)).also { zwischen = Triple(0L, 0L, it) }
            if (vorgabe.isEmpty()) return Stand(emptyList(), 1)
            // Erste Nutzung: mit der Vorgabe anlegen (ids 1 bis n in ihrer Reihenfolge). Klappt das Schreiben nicht, gilt sie für
            // diesen Lauf trotzdem, ohne es bei jedem Lesen erneut zu versuchen (fehlende Datei: Zeit und Länge 0).
            val eintraege = vorgabe.mapIndexed { i, t -> Regel(i + 1, saeubere(t), heute()) }
            val stand = Stand(eintraege, eintraege.size + 1)
            if (!schreibe(context, Stand(emptyList(), 1), eintraege)) {
                Logbuch.gedaechtnis("Merkdatei-Vorgabe nicht geschrieben", dateiname)
                zwischen = Triple(0L, 0L, stand)
            }
            return stand
        } catch (e: Exception) {
            return defekt(f, e)
        }
        val stand = if (text.isBlank()) {
            // Leer: Es gibt nichts zu retten, also nicht sperren, aber festhalten.
            Logbuch.gedaechtnis("Merkdatei leer", dateiname)
            Stand(emptyList(), 1)
        } else try {
            val json = JSONObject(text)
            val liste = json.getJSONArray("regeln")
            // Ein einzelner kaputter Eintrag kostet nur sich selbst, nicht die ganze Datei.
            val eintraege = (0 until liste.length()).mapNotNull { i ->
                liste.optJSONObject(i)?.let { r -> Regel(r.optInt("id", 0), r.optString("text").trim(), r.optString("stand"), r.optString("quelle"), r.optString("geltung"), r.optString("bis"), r.optString("anlass")) }?.takeIf { it.id > 0 && it.text.isNotEmpty() }
            }
            Stand(eintraege, maxOf(json.optInt("naechsteId", 0), (eintraege.maxOfOrNull { it.id } ?: 0) + 1))
        } catch (e: Exception) {
            return defekt(f, e)
        }
        zwischen = Triple(f.lastModified(), f.length(), stand)
        return stand
    }

    /**
     * Die erste freie id nach allen gesicherten (defekten) Fassungen dieser Datei. Gelesen wird roh mit einem Muster, weil die
     * Sicherungen ja gerade kein gültiges JSON sein müssen. Mindestens 1.
     */
    private fun naechsteAusSicherungen(f: File): Int {
        val muster = Regex("\"(?:id|naechsteId)\"\\s*:\\s*(\\d{1,9})")
        val hoechste = f.parentFile?.listFiles { d -> d.name.startsWith("$dateiname.defekt-") }.orEmpty().maxOfOrNull { s ->
            runCatching { muster.findAll(s.readText()).maxOfOrNull { it.groupValues[1].toInt() } }.getOrNull() ?: 0
        } ?: 0
        return hoechste + 1
    }

    private fun defekt(f: File, e: Exception): Stand {
        val kopie = File(f.path + ".defekt-" + f.lastModified())
        // Gesichert (oder schon da): die kaputte Datei wegräumen und leer neu beginnen; die Daten liegen in der Kopie.
        val sicher = kopie.exists() || runCatching { f.copyTo(kopie); true }.getOrElse { Logbuch.fehler("Merkdatei sichern", it, dateiname); false }
        if (sicher && runCatching { AtomicFile(f).delete() }.isSuccess && !f.exists()) {
            zwischen = null
            gesichert = 0L
            neuBegonnen = "$dateiname war beschädigt, gesichert als ${kopie.name}; neu begonnen."
            Logbuch.fehler("Merkdatei defekt", e, "$dateiname gesichert als ${kopie.name}; neu begonnen")
            return Stand(emptyList(), naechsteAusSicherungen(f))
        }
        if (gesichert != f.lastModified()) {
            runCatching { if (!kopie.exists()) f.copyTo(kopie) }.onFailure { Logbuch.fehler("Merkdatei sichern", it, dateiname) }
            gesichert = f.lastModified()
            Logbuch.fehler("Merkdatei defekt", e, "$dateiname gesichert als ${kopie.name}")
        }
        return Stand(emptyList(), 1, defekt = "Die Datei $dateiname ist beschädigt und wurde als ${kopie.name} gesichert. Jarvis speichert dort nichts Neues, bis sie repariert ist.")
    }

    @Synchronized
    fun alle(context: Context): List<Regel> = lies(context).eintraege

    /** null = in Ordnung, sonst der Grund, warum diese Datei gerade nicht beschrieben wird. */
    fun defekt(context: Context): String? = lies(context).defekt

    /** true = die Datei hat die Höchstzahl an Einträgen erreicht; nur dann ist „voll“ der Grund für ein gescheitertes Anlegen. */
    fun voll(context: Context): Boolean = istVoll(lies(context).eintraege)

    /** Abgelaufene Einträge zählen nicht mit: Sie gelten nicht mehr und dürfen Neues nicht blockieren. Rein, ohne Dateizugriff. */
    internal fun istVoll(eintraege: List<Regel>, heute: LocalDate = LocalDate.now()): Boolean = eintraege.count { !it.abgelaufen(heute) } >= hoechstens

    /** Schreibt atomar. false = nicht geschrieben (Grund im Logbuch). */
    private fun schreibe(context: Context, vorher: Stand, eintraege: List<Regel>): Boolean {
        if (vorher.defekt != null) return false
        val naechste = maxOf(vorher.naechsteId, (eintraege.maxOfOrNull { it.id } ?: 0) + 1)
        val inhalt = JSONObject().put("format", 1).put("naechsteId", naechste)
            .put("regeln", JSONArray(eintraege.map { JSONObject().put("id", it.id).put("text", it.text).put("stand", it.stand).apply {
                if (it.quelle.isNotEmpty()) put("quelle", it.quelle)
                if (it.geltung.isNotEmpty()) put("geltung", it.geltung)
                if (it.bis.isNotEmpty()) put("bis", it.bis)
                if (it.anlass.isNotEmpty()) put("anlass", it.anlass)
            } })).toString(2)
        val f = datei(context)
        val atomar = AtomicFile(f)
        val aus = try { atomar.startWrite() } catch (e: Exception) { Logbuch.fehler("Merkdatei schreiben", e, dateiname); return false }
        try {
            aus.write(inhalt.toByteArray(Charsets.UTF_8))
            atomar.finishWrite(aus)
        } catch (e: Exception) {
            atomar.failWrite(aus)
            Logbuch.fehler("Merkdatei schreiben", e, dateiname)
            return false
        }
        zwischen = Triple(f.lastModified(), f.length(), Stand(eintraege, naechste))
        neuBegonnen = null
        // Erst nach dem gelungenen Schreiben: Daran erkennen Plugin und Oberfläche den neuen Stand.
        zuletztGeaendert = System.currentTimeMillis()
        _stand.update { it + 1 }
        return true
    }

    /**
     * Hält eine ersetzte oder zusammengelegte Fassung ([neu] null = weggefallen) in `merk_verlauf.jsonl` fest. Nur aus den gesperrten
     * Schreibwegen nach dem gelungenen Schreiben und ohne Abbruchpunkt, damit genau die wirklich ersetzte Fassung dort steht.
     */
    private fun inVerlauf(context: Context, alt: Regel, neu: Regel?, schreiber: String) {
        if (neu != null && !inhaltGeaendert(alt, neu)) return
        de.frank.jarvis.gedaechtnis.Gespraechsgedaechtnis.haengeAn(File(context.applicationContext.filesDir, VERLAUF), verlaufsEintrag(dateiname, alt, neu, schreiber).toString())
            .onFailure { Logbuch.gedaechtnis("Merkverlauf nicht geschrieben", "$dateiname [${alt.id}]: ${it.message}") }
    }

    private fun heute(): String = LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))

    /** Leerraum glätten; nur über der harten Grenze an der letzten Satzgrenze kürzen (und das festhalten). */
    private fun saeubere(text: String): String {
        val sauber = text.replace(Regex("\\s+"), " ").trim()
        if (sauber.length <= HARTE_GRENZE) return sauber
        Logbuch.gedaechtnis("Merkeintrag gekürzt", "$dateiname: ${sauber.length} Zeichen")
        val stueck = sauber.take(HARTE_GRENZE)
        val satzEnde = stueck.lastIndexOfAny(charArrayOf('.', '!', '?'))
        return if (satzEnde > HARTE_GRENZE / 2) stueck.take(satzEnde + 1) else "$stueck …"
    }

    /**
     * Legt einen Eintrag an oder ersetzt mit [id] den Text eines vorhandenen. id 0 oder kleiner = neu anlegen.
     * [quelle] = Lernlauf, der ihn anlegt („Gespräch“, „Tagebuch“); leer = Frank selbst. Ersetzt ein Lernlauf einen Eintrag
     * von Frank, bleibt er Franks Eintrag; ersetzt Frank einen gelernten, gilt er als von Frank bestätigt.
     * [geltung], [bis] und [anlass]: null = beim Ersetzen die bisherigen behalten (bei neuen leer), sonst setzen.
     * [verlauf] = wer ersetzt: Dann kommt die ersetzte Fassung in den Verlauf ([inVerlauf]); null = der Aufrufer führt ihn selbst.
     * null = diese id gibt es nicht, die Datei ist voll oder defekt (siehe [defekt]).
     */
    @Synchronized
    fun speichere(context: Context, text: String, id: Int? = null, quelle: String = "", geltung: String? = null, bis: String? = null, anlass: String? = null, verlauf: String? = null): Regel? {
        val vorher = lies(context)
        if (vorher.defekt != null) return null
        val bisher = vorher.eintraege
        // Eingesprochenes darf länger sein als die Vorgabe an die Modelle; die KI-Korrektur strafft es danach.
        val sauber = saeubere(text)
        val nummer = id?.takeIf { it > 0 }
        val eintrag = if (nummer != null) {
            val alt = bisher.firstOrNull { it.id == nummer } ?: return null
            Regel(nummer, sauber, heute(), if (alt.gelernt) quelle else "", geltung?.trim() ?: alt.geltung, bis?.trim() ?: alt.bis, anlass?.trim() ?: alt.anlass)
        } else {
            if (istVoll(bisher)) return null
            Regel(vorher.naechsteId, sauber, heute(), quelle, geltung?.trim().orEmpty(), bis?.trim().orEmpty(), anlass?.trim().orEmpty())
        }
        val neu = if (nummer != null) bisher.map { if (it.id == nummer) eintrag else it } else bisher + eintrag
        if (!schreibe(context, vorher, neu)) return null
        if (verlauf != null && nummer != null) bisher.firstOrNull { it.id == nummer }?.let { inVerlauf(context, it, eintrag, verlauf) }
        return eintrag
    }

    /**
     * Ersetzt den Text von [id] nur, wenn dort noch [erwartet] steht (etwa nach einer KI-Korrektur, die eine Weile lief).
     * null = Eintrag weg, inzwischen geändert, Datei defekt oder nicht geschrieben.
     */
    @Synchronized
    fun ersetzeWenn(context: Context, id: Int, erwartet: String, neu: String): Regel? {
        val vorher = lies(context)
        if (vorher.defekt != null) return null
        val alt = vorher.eintraege.firstOrNull { it.id == id } ?: return null
        if (alt.text != saeubere(erwartet)) return null
        val eintrag = alt.copy(text = saeubere(neu), stand = heute())
        return if (schreibe(context, vorher, vorher.eintraege.map { if (it.id == id) eintrag else it })) eintrag else null
    }

    /**
     * Stellt einen einzelnen Eintrag mit seiner alten id wieder her (Rückgängig): Steht unter der id noch derselbe Eintrag (gleicher
     * Text), wird er ersetzt; ist sie frei, kommt er zurück. Ist sie inzwischen mit einem anderen Eintrag belegt (Geräteabgleich,
     * alte Fassung), kommt er unter einer neuen id zurück: Ein fremder Eintrag wird nie überschrieben. Andere Einträge bleiben
     * unberührt. Liefert den Eintrag mit seiner tatsächlichen id; null = Datei voll, defekt oder nicht geschrieben.
     */
    @Synchronized
    fun stelleWiederHer(context: Context, regel: Regel): Regel? {
        if (regel.id <= 0) return null
        val vorher = lies(context)
        if (vorher.defekt != null) return null
        // Steht derselbe Text schon unter einer anderen id (später neu gelernt), nicht doppelt anlegen: der vorhandene Eintrag gilt.
        vorher.eintraege.firstOrNull { it.id != regel.id && it.text.equals(regel.text, ignoreCase = true) }?.let { return it }
        val belegt = vorher.eintraege.firstOrNull { it.id == regel.id }
        val gleich = belegt != null && belegt.text == regel.text
        if (!gleich && istVoll(vorher.eintraege)) return null
        val eintrag = if (belegt != null && !gleich) regel.copy(id = vorher.naechsteId) else regel
        val neu = if (gleich) vorher.eintraege.map { if (it.id == regel.id) regel else it } else vorher.eintraege + eintrag
        return if (schreibe(context, vorher, neu)) eintrag else null
    }

    /** Setzt die Herkunft eines vorhandenen Eintrags (Nachtrag aus dem Aktivitätsprotokoll); Text und Stand bleiben. */
    @Synchronized
    fun setzeQuelle(context: Context, id: Int, quelle: String): Boolean {
        val vorher = lies(context)
        val alt = vorher.eintraege.firstOrNull { it.id == id } ?: return false
        if (alt.quelle == quelle) return true
        return schreibe(context, vorher, vorher.eintraege.map { if (it.id == id) it.copy(quelle = quelle) else it })
    }

    @Synchronized
    fun loesche(context: Context, id: Int): Regel? {
        val vorher = lies(context)
        val weg = vorher.eintraege.firstOrNull { it.id == id } ?: return null
        return if (schreibe(context, vorher, vorher.eintraege - weg)) weg else null
    }

    /**
     * Verdichtet mehrere Einträge in einem Schreibvorgang: [texte] ersetzt den Text (Herkunft, Stand, Geltung, Frist und Anlass bleiben),
     * [weg] löscht zusammengelegte Dubletten. Liefert die Zahl der geänderten Einträge; null = unbekannte id, Datei defekt oder nicht geschrieben.
     */
    @Synchronized
    fun verdichte(context: Context, texte: Map<Int, String>, weg: Map<Int, Int>): String? {
        val vorher = lies(context)
        if (vorher.defekt != null) return "Datei defekt: ${vorher.defekt}"
        val alle = vorher.eintraege.associateBy { it.id }
        (texte.keys + weg.keys + weg.values).firstOrNull { it !in alle }?.let { return "Die id $it gibt es nicht." }
        val vonFrank = mutableSetOf<Int>()
        for ((quelle, ziel) in weg) {
            val a = alle.getValue(quelle)
            val z = alle.getValue(ziel)
            if (ziel in weg) return "id $ziel wird selbst zusammengelegt und kann kein Ziel sein."
            if (ziel !in texte) return "id $ziel braucht eine Neufassung in eintraege, die den Inhalt von $quelle enthält."
            // Geltung und Frist dürfen beim Zusammenlegen nicht verloren gehen oder sich ändern.
            if (a.geltung != z.geltung || a.bis != z.bis) return "id $quelle und $ziel haben verschiedene Geltung oder Frist; nicht zusammenlegen."
            // Franks eigener Inhalt macht das Ziel zu Franks Eintrag, sonst gälte er als gelernt und der Lernlauf dürfte ihn entfernen.
            if (!a.gelernt) vonFrank += ziel
        }
        val neu = vorher.eintraege.filter { it.id !in weg }.map { r ->
            val t = texte[r.id] ?: return@map r
            r.copy(text = saeubere(t), stand = heute(), quelle = if (r.id in vonFrank) "" else r.quelle)
        }
        if (!schreibe(context, vorher, neu)) return "Die Datei ließ sich nicht schreiben."
        val danach = neu.associateBy { it.id }
        vorher.eintraege.filter { it.id in texte || it.id in weg }.forEach { inVerlauf(context, it, danach[it.id], "jarvis_gemerktes_verdichten") }
        return null
    }

    /** Stellt einen früheren Stand wieder her (Rückgängig in der App). Der id-Zähler sinkt dabei nie. */
    @Synchronized
    fun setze(context: Context, eintraege: List<Regel>): Boolean = schreibe(context, lies(context), eintraege)

    fun suche(context: Context, wort: String): List<Regel> = wort.trim().lowercase(Locale.GERMAN).let { w -> alle(context).filter { w in it.text.lowercase(Locale.GERMAN) } }

    fun liste(eintraege: List<Regel>, mitHerkunft: Boolean = true): String =
        eintraege.sortedBy { it.id }.joinToString("\n") { "[$kennzeichen${it.id}] ${it.text}${it.zusatz(pruefeErlaubnis, mitHerkunft)}" }

    /** Nur id und Text, ohne Zusatz: für Lern-Modelle, die neue Sätze schreiben und den Zusatz sonst mit abschrieben. */
    fun listeRoh(eintraege: List<Regel>): String = eintraege.sortedBy { it.id }.joinToString("\n") { "[$kennzeichen${it.id}] ${it.text}" }

    /** Vorsatz vor den ids im Kontext; leer bei den Dateien, die über jarvis_merken mit ihrer id bearbeitet werden. */
    protected open val kennzeichen: String = ""

    /** false nur bei der Symbiose: Ihr Text ist 1:1 bei ChatGPT hinterlegt und darf durch keinen Zusatz von der Kopie abweichen. */
    protected open val pruefeErlaubnis: Boolean = true

    /** Die Überschrift des Blocks; eine Datei kann sie aus ihren Einträgen ableiten (Stand, Fassung). */
    protected open fun kopfText(eintraege: List<Regel>): String = kopf

    /** Der Block, der jedem Modell beiliegt. Leer, solange nichts drinsteht; bei einer defekten Datei die Warnung. */
    fun alsKontext(context: Context): String {
        val s = lies(context)
        val kopf = kopfText(s.eintraege)
        s.defekt?.let { return "$kopf\nGEDÄCHTNIS-DATEI DEFEKT: $it Sag Frank das.\n" }
        val hinweis = neuBegonnen?.let { "GEDÄCHTNIS-DATEI ZURÜCKGESETZT: $it Frühere Einträge stehen nur noch in der Sicherung. Sag Frank das.\n" }.orEmpty()
        // Abgelaufene Einträge gelten nicht mehr und stehen deshalb nicht im Kontext (in jarvis_gemerktes_lesen schon, als abgelaufen).
        val eintraege = s.eintraege.filter { !it.abgelaufen() }.takeIf { it.isNotEmpty() }?.let { liste(it, mitHerkunft = false) + "\n" }.orEmpty()
        return if (hinweis.isEmpty() && eintraege.isEmpty()) "" else "$kopf\n$hinweis$eintraege"
    }

    companion object {
        /** Verlauf ersetzter Fassungen unter filesDir (nur Anhängen); `gedaechtnis_suchen` findet sie unter „gemerkt“. */
        internal const val VERLAUF = "merk_verlauf.jsonl"

        /** true = mehr als nur der Tag der letzten Änderung ist anders (auch Geltung, Frist, Anlass oder Herkunft). */
        internal fun inhaltGeaendert(alt: Regel, neu: Regel): Boolean = alt.copy(stand = "") != neu.copy(stand = "")

        /** Eine Verlaufszeile mit allen Angaben der alten Fassung; `quelle` = wer ersetzt hat, `alt_quelle` = Herkunft des alten Eintrags. */
        internal fun verlaufsEintrag(dateiname: String, alt: Regel, neu: Regel?, schreiber: String, zeit: Long = System.currentTimeMillis()): JSONObject =
            JSONObject().put("zeit", zeit).put("datei", dateiname.removeSuffix(".json")).put("id", alt.id).put("alt", alt.text).put("neu", neu?.text.orEmpty())
                .put("quelle", schreiber).put("alt_stand", alt.stand).apply {
                    if (alt.quelle.isNotEmpty()) put("alt_quelle", alt.quelle)
                    if (alt.geltung.isNotEmpty()) put("alt_geltung", alt.geltung)
                    if (alt.bis.isNotEmpty()) put("alt_bis", alt.bis)
                    if (alt.anlass.isNotEmpty()) put("alt_anlass", alt.anlass)
                }

        /** Eine Verlaufszeile als Suchtreffer; null = unlesbar. */
        internal fun verlaufsTreffer(zeile: String): Pair<Long, String>? = runCatching {
            val j = JSONObject(zeile)
            val zusatz = listOf("alt_geltung" to "galt nur", "alt_bis" to "bis").mapNotNull { (feld, wort) -> j.optString(feld).takeIf { it.isNotEmpty() }?.let { "$wort: $it" } }
            j.getLong("zeit") to "${j.getString("datei")} [${j.getInt("id")}] früher: „${j.getString("alt")}“" + (if (zusatz.isEmpty()) "" else zusatz.joinToString("; ", " (", ")")) +
                (j.optString("neu").takeIf { it.isNotEmpty() }?.let { " → danach: „$it“" } ?: " → entfernt oder zusammengelegt")
        }.getOrNull()

        /** Höchstlänge über das Werkzeug; längere Texte meldet jarvis_merken zurück, statt sie still zu kürzen. */
        const val LAENGSTENS = 600

        /**
         * DIE Schreibregel für alles, was ins Live-Gedächtnis fließt (Merkdateien, Lernläufe, KI-Korrektur, Tagebuch-Verdichtung).
         * Jeder Schreib-Prompt setzt genau diese Konstante ein, nie eine eigene Formulierung (Jarvis/CLAUDE.md).
         */
        const val KNAPP_TEXT = "So knapp wie möglich, so vollständig wie nötig: Ein fremdes Modell muss den Text ohne Vorwissen richtig verstehen. " +
            "Behalte Namen, Zahlen, Daten, Fristen, Geltung, Auslöser, Ausnahmen und Vorbehalte („laut Frank“, „nicht verifiziert“). " +
            "Streiche Füllwörter, Wiederholungen, Beispiele, Begründungen ohne Einfluss auf das Verhalten und alles, was schon anderswo steht."

        /** [KNAPP_TEXT] für einzelne Gedächtniseinträge; Zusammenfassungen mehrerer Punkte (Tagebuch) nehmen [KNAPP_TEXT]. */
        const val KNAPP = "$KNAPP_TEXT Ein Thema je Eintrag."
        /** Sicherung gegen ausufernde Diktate; erst darüber wird (an einer Satzgrenze) gekürzt. */
        private const val HARTE_GRENZE = 4000
        /** Ab diesem Anteil gemeinsamer Wörter gilt ein neuer Eintrag als mögliche Dublette oder Korrektur eines alten. */
        const val AEHNLICH = 0.6
        private val FUELL = setOf(
            "frank", "franks", "jarvis", "der", "die", "das", "den", "dem", "des", "und", "oder", "ist", "sind", "ein", "eine", "einen", "einem", "einer",
            "mit", "bei", "für", "von", "vom", "zum", "zur", "auf", "aus", "nicht", "immer", "soll", "sollen", "wenn", "dann", "auch", "noch", "nur", "dass",
            "hat", "haben", "wird", "werden", "sich", "ihm", "ihn", "sein", "seine", "seinen", "seiner", "will", "ich", "mir", "mich", "wie", "was", "als", "über", "nach", "vor", "bis",
        )

        /** Die tragenden Wörter eines Eintrags (ohne Füllwörter und sehr kurze Wörter) für den Dublettenvergleich. */
        fun woerter(text: String): Set<String> = text.lowercase(Locale.GERMAN).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in FUELL }.toSet()

        /** Anteil gemeinsamer tragender Wörter (0 bis 1). */
        fun aehnlichkeit(a: String, b: String): Double {
            val x = woerter(a)
            val y = woerter(b)
            if (x.isEmpty() || y.isEmpty()) return 0.0
            return (x intersect y).size.toDouble() / (x union y).size
        }

        /**
         * Formulierungen, mit denen ein Eintrag Jarvis erlaubt, etwas ohne Rückfrage zu tun. Eine Verneinung kurz davor oder danach
         * („nie ohne Rückfrage löschen“, „du darfst nie …“) macht daraus eine Schutzregel, keine Erlaubnis ([VERBOT]).
         */
        private val ERLAUBNIS = Regex(
            "ohne (vorherige |weitere |jede |meine )?(rückfrage|nachfrage|bestätigung|freigabe|rücksprache|erlaubnis|zustimmung)|ohne (zu |nachzu|mich zu )fragen|" +
                "\\bdu darfst\\b|\\bdarfst du\\b|freigegeben|pauschal erlaubt|einfach (machen|ausführen|löschen|senden|schicken)",
        )

        /** „Frag nicht nach“, „nicht nachfragen“: tragen die Verneinung selbst und erlauben immer, nicht zu fragen. */
        private val NICHT_FRAGEN = Regex("\\bnicht (mehr |erst |vorher )?(nach|rück)?(zu)?fragen|\\bfrag(e|st)? (mich |du )?(nicht|nie) (mehr |erst |vorher )?")

        /** Verneinung im selben Satzteil wie ein [ERLAUBNIS]-Treffer: dann ist es ein Verbot. */
        private val VERBOT = Regex("\\b(nie|niemals|nicht|nimmer|keine?n?|keinesfalls)\\b")

        /** Zeichen, dass eine Aussage trotz Situationswort dauerhaft gemeint ist („immer“, „wenn …“, „künftig“). */
        private val DAUER_SIGNAL = Regex("\\b(immer|stets|jedes ?mal|grundsätzlich|generell|künftig|zukünftig|in zukunft|von nun an|wenn|sobald|jeden|jede)\\b")

        /** Wörter, die eine Aussage an die Situation binden („hier“, „jetzt“, „diesmal“). */
        private val SITUATIV = Regex("\\b(hier|jetzt|heute|diesmal|dieses mal|gerade|momentan|vorerst|vorläufig|fürs erste|in diesem (fall|auftrag|gespräch|chat)|bei diesem auftrag|bei dieser aufgabe)\\b")

        /** Dauerhafte Festlegungen, die ein Situationswort enthalten („ab jetzt“), zählen nicht als situativ. */
        private val DAUERHAFT = Regex("\\b(ab jetzt|ab sofort|ab heute|von jetzt an|von heute an|bis jetzt|bis heute)\\b")

        fun istErlaubnis(text: String): Boolean {
            val t = text.lowercase(Locale.GERMAN)
            if (NICHT_FRAGEN.containsMatchIn(t)) return true
            // Ein Treffer zählt nur ohne Verneinung im selben Satzteil kurz davor oder danach.
            return ERLAUBNIS.findAll(t).any { m ->
                val vor = t.substring(maxOf(0, m.range.first - 30), m.range.first).substringAfterLast(',').substringAfterLast('.')
                val nach = t.substring(m.range.last + 1, minOf(t.length, m.range.last + 21)).substringBefore(',').substringBefore('.')
                !VERBOT.containsMatchIn(vor) && !VERBOT.containsMatchIn(nach)
            }
        }

        /** Das Situationswort, das [text] an den Moment bindet, oder null (auch, wenn [DAUER_SIGNAL] es dauerhaft macht). */
        fun situativ(text: String): String? {
            val t = DAUERHAFT.replace(text.lowercase(Locale.GERMAN), " ")
            if (DAUER_SIGNAL.containsMatchIn(t)) return null
            return SITUATIV.find(t)?.value
        }

        /** Datum aus TT.MM.JJJJ oder JJJJ-MM-TT; null bei leer oder unlesbar. */
        fun tag(text: String): LocalDate? = text.trim().takeIf { it.isNotEmpty() }?.let { t ->
            runCatching { LocalDate.parse(t, DateTimeFormatter.ofPattern("dd.MM.yyyy")) }.getOrNull() ?: runCatching { LocalDate.parse(t) }.getOrNull()
        }

        /** Gleich bis auf Leerraum, Groß/Klein und Satzzeichen am Ende: eine Wiederholung desselben Eintrags. */
        fun gleich(a: String, b: String): Boolean {
            fun n(t: String) = t.lowercase(Locale.GERMAN).replace(Regex("\\s+"), " ").trim().trimEnd('.', '!', '?', ' ')
            return n(a) == n(b)
        }

        /** Wann zuletzt eine der Dateien geschrieben wurde; daran erkennt das Plugin, ob ein Programm den neuen Stand schon hat. */
        @Volatile var zuletztGeaendert = 0L
        private val _stand = MutableStateFlow(0L)
        /** Zählt jedes gelungene Schreiben einer der Dateien; die Oberfläche lädt darauf neu. */
        val stand: StateFlow<Long> = _stand.asStateFlow()
    }
}

/** Alle Merkdateien, für den Geräteabgleich zwischen Handy und Tablet. */
fun merkdateien(): List<Merkdatei> = listOf(Regeln, Ziele, UeberFrank, Programmierregeln, StilRegeln, Entscheidungen, Symbiose)

/** Die Regeldatei: was Frank dauerhaft vorgibt („in Zukunft immer …“). */
object Regeln : Merkdatei(
    "regeln.json", 150,
    "FRANKS REGELN (von Frank; einhalten, nicht vorlesen; gehen allgemeinen Vorgaben vor; „gilt nur“/„bis“ begrenzt eine Regel; " +
        "Erlaubnis ohne Rückfrage nur im genannten Geltungsbereich, nie pauschal oder für andere Apps):",
)

/** Hängt an die Überschriften der Dateien, die Wissen statt Anweisungen tragen. */
private const val KEINE_RECHTE = "; keine Erlaubnis daraus ableiten"

/** Die Ziele-Datei: was Frank erreichen will. Eigener Bereich, damit Jarvis Vorschläge und Deutungen daran messen kann. */
object Ziele : Merkdatei(
    "ziele.json", 150,
    "FRANKS ZIELE (Vorschläge daran messen; nicht ungefragt aufzählen$KEINE_RECHTE):",
)

/** Die Datei über Frank: was Jarvis über ihn erfahren hat (Vorlieben, Besitz, Daten, was ihm wichtig ist). */
object UeberFrank : Merkdatei(
    "ueber_frank.json", 300,
    "WAS JARVIS ÜBER FRANK WEISS (Franks Angaben; von dir aus einbeziehen, wo es passt; nicht ungefragt aufzählen$KEINE_RECHTE):",
)

/**
 * Franks Programmierregeln: ausschließlich Kontext für Jarvis selbst, damit er Programmieraufgaben richtig steuert und den
 * Programmierer passend instruiert. Sie gehen nie automatisch an eine Programmier-Session (PC, Mac, Cloud): nicht im Auftrag
 * ([ProgrammierFaehigkeit]), nicht in der Plugin-Anleitung, nicht in nachgereichten Gedächtnis-Blöcken und nicht im
 * Live-Gedächtnis (jarvis_kontext), weil all das auch die Programmier-Sitzungen über MCP lesen. Jarvis' eigene Modelle
 * bekommen sie dazu ([merkKontext], [JarvisAgent]); ChatGPT liest sie bei Bedarf mit jarvis_gemerktes_lesen.
 * Kein Lernlauf legt hier etwas an; Einträge kommen nur von Frank (Einstellungen oder jarvis_merken).
 */
object Programmierregeln : Merkdatei(
    "programmierregeln.json", 150,
    "FRANKS PROGRAMMIERREGELN (nur für dich: so steuerst und formulierst du Programmieraufträge; Regeltext nie an Programmierer, " +
        "Programmier-Sitzungen oder PC/Mac mitschicken; nicht vorlesen):",
)

/**
 * Franks Antwort-Stil: wie Jarvis' Antworten aussehen sollen (Länge, Gliederung, Ton, Symbole). Entsteht aus Franks
 * Daumen-Bewertungen ([de.frank.jarvis.data.Stil]) und aus seinen eigenen Angaben; Frank bearbeitet ihn in den Einstellungen.
 */
object StilRegeln : Merkdatei(
    "stil.json", 150,
    "FRANKS ANTWORT-STIL (teils aus Daumen-Bewertungen gelernt; Form, Länge, Gliederung, Ton deiner Antworten; geht allgemeinen Formatvorgaben vor; nicht vorlesen$KEINE_RECHTE):",
)

/**
 * Franks ausdrückliche Entscheidungen („wir machen es so“, „ich habe mich für … entschieden“), damit ein neues Gespräch
 * nicht wieder bei null anfängt. Nur was Frank selbst beschlossen hat; Vorschläge und offene Überlegungen gehören nicht hierher.
 */
object Entscheidungen : Merkdatei(
    "entscheidungen.json", 300,
    "FRANKS ENTSCHEIDUNGEN (gelten, bis Frank sie ändert; Ältere mit gedaechtnis_suchen; nicht ungefragt aufzählen$KEINE_RECHTE):",
)

/** Die Arten von Gemerktem, mit Datei, Wort und dem, was die Modelle dazu wissen müssen. */
enum class Merkart(val kennung: String, val datei: Merkdatei, val wort: String, val textHinweis: String, val bestaetigung: String, val zeichen: Int) {
    REGEL(
        "regel", Regeln, "Regel",
        "Anweisung an Jarvis, für sich verständlich: wann sie gilt, was zu tun ist („Bei Schlaffragen immer HRV, Ruhepuls und Schlafdauer nennen.“)",
        "Sag ihm in ein bis zwei Sätzen, was du dir gemerkt hast und wie du es künftig machst (zum Beispiel „Okay, ich habe mir gemerkt: … In Zukunft mache ich das so.“).",
        300,
    ),
    ZIEL(
        "ziel", Ziele, "Ziel",
        "„Frank will …“ mit seinen Zahlen und Fristen („Frank will seine VO2max steigern.“)",
        "Sag ihm in einem Satz, welches Ziel du dir gemerkt hast, und beantworte dann, worum es ihm eigentlich ging.",
        250,
    ),
    INFO(
        "info", UeberFrank, "Notiz",
        "Satz über Frank in der dritten Person, mit seinen genauen Namen und Zahlen („Frank fährt einen Toyota C-HR.“)",
        "Sag ihm in einem kurzen Satz, was du dir über ihn notiert hast, ohne daraus ein Thema zu machen, und beantworte dann, worum es ihm eigentlich ging.",
        200,
    ),
    PROGRAMMIERREGEL(
        "programmierregel", Programmierregeln, "Programmierregel",
        "Anweisung an Jarvis, wie er Programmieraufträge steuert oder den Programmierer instruiert: wann sie gilt, was zu tun ist („Bei Android-Aufträgen immer die Paketkennung nennen.“)",
        "Sag ihm in ein bis zwei Sätzen, welche Programmierregel du dir gemerkt hast; du richtest künftige Programmieraufträge danach aus, ohne den Regeltext an den Programmierer zu schicken.",
        300,
    ),
    STIL(
        "stil", StilRegeln, "Stilregel",
        "Anweisung zu Länge, Gliederung, Ton oder Symbolen deiner Antworten („Statusmeldungen: je Sache eine Zeile mit ✅.“)",
        "Sag ihm in einem Satz, welche Stilregel du dir gemerkt hast; ab jetzt antwortest du so.",
        300,
    ),
    ENTSCHEIDUNG(
        "entscheidung", Entscheidungen, "Entscheidung",
        "„Frank hat am TT.MM.JJJJ entschieden, …“: was, worum es geht, Datum, wenn es zählt",
        "Sag ihm in einem Satz, welche Entscheidung du festgehalten hast.",
        300,
    );

    companion object {
        fun von(kennung: String): Merkart? = entries.firstOrNull { it.kennung == kennung.trim().lowercase(Locale.GERMAN) }
    }
}

/**
 * Die Zusammenarbeit von ChatGPT Live und Jarvis: dieselben Regeln, die Frank 1:1 bei ChatGPT unter Personalisierung →
 * Benutzerdefinierte Anweisungen einträgt (die App kopiert sie ihm mit [fuerChatGpt]). Sie steht in jedem Kontext (Plugin, eigener
 * Chat, Agenten), nicht aber beim Schreiben der Tagesauswertung (die ist für Frank persönlich) und nicht in Nachträgen an Werkzeug-Ergebnisse. Bewusst keine [Merkart]: Kein
 * Modell soll die Regeln über jarvis_merken umschreiben können, sonst wiche die Kopie bei ChatGPT still ab; bearbeitet wird in
 * der App. Die Reihenfolge der ids ist die Priorität (neue Einträge kommen ans Ende).
 * [fassung] ist eine kurze Prüfsumme der Regeln; sie steht in beiden Fassungen, damit ChatGPT eine veraltete Kopie erkennt.
 */
object Symbiose : Merkdatei("symbiose.json", 30, "", SYMBIOSE_VORGABE) {
    /** So lang darf der Text für ChatGPT höchstens sein (Feld der benutzerdefinierten Anweisungen). */
    const val GRENZE = 4_000
    private val TAG_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    /** Vier Zeichen Prüfsumme über die Regeln (ohne Überschrift), gleich in beiden Fassungen. */
    fun fassung(eintraege: List<Regel>): String {
        val crc = java.util.zip.CRC32()
        crc.update(liste(eintraege).toByteArray(Charsets.UTF_8))
        return "%04X".format(crc.value and 0xFFFF)
    }

    /** Der jüngste Änderungstag der Regeln. */
    fun stand(eintraege: List<Regel>): String =
        eintraege.mapNotNull { runCatching { LocalDate.parse(it.stand, TAG_FORMAT) }.getOrNull() }.maxOrNull()?.format(TAG_FORMAT).orEmpty()

    /** Die Überschrift der Fassung für ChatGPT. */
    fun titel(eintraege: List<Regel>): String =
        "JARVIS-SYMBIOSE · Stand ${stand(eintraege)} · Fassung ${fassung(eintraege)} · gilt nur im Sprachmodus; im Textmodus gelten meine übrigen Anweisungen."

    /** Ids als [S1], [S2] …: nie zu verwechseln mit den ids von FRANKS REGELN, die jarvis_merken ändert. */
    override val kennzeichen: String = "S"

    override val pruefeErlaubnis: Boolean = false

    /** Der Text für ChatGPT aus gegebenen Einträgen (ohne Dateizugriff, etwa für die Oberfläche). */
    fun text(eintraege: List<Regel>): String = titel(eintraege) + "\n" + liste(eintraege)

    /** Der Text, den Frank in ChatGPT einfügt: Überschrift und Regeln, genau wie im Kontext von Jarvis. */
    fun fuerChatGpt(context: Context): String = text(alle(context))

    internal fun kopfTextFuerTest(eintraege: List<Regel>): String = kopfText(eintraege)

    /** Überholte Vorgaben (alt → neu); ersetzt wird nur, was noch wörtlich so dasteht. Was Frank selbst umformuliert hat, bleibt. */
    internal val ERSETZTE_VORGABEN = listOf(SYMBIOSE_LANGE_ARBEIT_ALT to SYMBIOSE_SUCHE, SYMBIOSE_SUCHE_MIT_QUELLE_ALT to SYMBIOSE_SUCHE, SYMBIOSE_AUSLOESER_ALT to SYMBIOSE_AUSLOESER)

    /**
     * Ersetzt einmal überholte, unverändert gebliebene Vorgaben (beim Start der App). Danach weicht die Fassung ab; ChatGPT sagt Frank
     * dann nach Regel „Abgleich“ einmal, dass er den Text neu kopieren soll. Liefert die ersetzten Einträge. Jede Ersetzung wird nur
     * einmal versucht: Stellt Frank die alte Fassung danach bewusst wieder her, bleibt sie.
     */
    fun aktualisiereVorgaben(context: Context): List<Regel> {
        val erledigt = context.getSharedPreferences("symbiose_ersetzt", Context.MODE_PRIVATE)
        return ERSETZTE_VORGABEN.mapNotNull { (alt, neu) ->
            val schluessel = "v" + alt.hashCode()
            if (erledigt.getBoolean(schluessel, false)) return@mapNotNull null
            val liste = alle(context).ifEmpty { return@mapNotNull null }
            val ersetzt = liste.firstOrNull { it.text == alt }?.let { ersetzeWenn(context, it.id, alt, neu) }
            erledigt.edit().putBoolean(schluessel, true).apply()
            ersetzt
        }
    }

    override fun kopfText(eintraege: List<Regel>): String =
        "SYMBIOSE CHATGPT LIVE ⇄ JARVIS · Stand ${stand(eintraege)} · Fassung ${fassung(eintraege)} (von Frank festgelegt, nach Wichtigkeit geordnet; dieselben Regeln stehen 1:1 bei ChatGPT unter " +
            "Einstellungen → Personalisierung → Benutzerdefinierte Anweisungen. „Du“ meint darin ChatGPT Live in der ChatGPT-App, „Jarvis“ die Jarvis-App mit ihren Werkzeugen. " +
            "Bist du Jarvis selbst oder einer seiner Agenten, weißt du daraus, wie ChatGPT dich über MCP anspricht und was es von dir erwartet; die Grundsätze zu Ehrlichkeit, Gedächtnis " +
            "und Hintergrundarbeit gelten für dich sinngemäß, Werkzeuge, die du nicht hast, rufst du nicht auf. Die Regeln [S…] ändert nur Frank in der App, nie über jarvis_merken oder jarvis_vergessen; „Korrektur über die id“ darin meint die Einträge der anderen Dateien. Nicht ungefragt vorlesen):"
}

/**
 * Regel 6 bis 20.10.2026: Sie gab Recherchen und alles über eine Minute pauschal an einen Agenten, auch normale Fragen nach Aktuellem.
 * Steht sie bei Frank noch unverändert so da, ersetzt [Symbiose.aktualisiereVorgaben] sie einmal durch [SYMBIOSE_SUCHE].
 */
internal const val SYMBIOSE_LANGE_ARBEIT_ALT = "Lange Arbeit: Recherchen und alles über eine Minute gibst du mit agent_starten an einen Jarvis-Agenten und redest weiter. " +
    "Fertiges holst du mit vorgaenge, sagst es mir an passender Stelle und bestätigst dann mit vorgaenge (aktion mitgeteilt); ebenso bei „VORGANG FERTIG“ an einem Ergebnis. " +
    "Jarvis kann dich nicht von sich aus ansprechen."

/** Regel 6 vom 21.10.2026: verlangte noch „kurz mit Quelle“; wird wie [SYMBIOSE_LANGE_ARBEIT_ALT] einmal durch [SYMBIOSE_SUCHE] ersetzt. */
internal const val SYMBIOSE_SUCHE_MIT_QUELLE_ALT = "Websuche und Agenten: Aktuelles suchst du sofort selbst mit deiner Websuche, kurz mit Quelle. agent_starten nur, wenn ich " +
    "ausdrücklich Recherche verlange. Fertiges holst du mit vorgaenge, sagst es mir passend und bestätigst mit vorgaenge (aktion mitgeteilt), auch bei „VORGANG FERTIG“. " +
    "Jarvis kann dich nicht von sich aus ansprechen."

/** Regel 6 ab 22.10.2026 (Franks Vorgaben: Websuche statt Agent, siehe [SuchRegel]; keine Quellen ohne ausdrückliche Nachfrage). */
internal const val SYMBIOSE_SUCHE = "Websuche und Agenten: Aktuelles suchst du sofort selbst mit deiner Websuche, kurz und ohne Quellen oder Webadressen, außer ich frage ausdrücklich danach. agent_starten nur, wenn ich " +
    "ausdrücklich Recherche verlange. Fertiges holst du mit vorgaenge, sagst es mir passend und bestätigst mit vorgaenge (aktion mitgeteilt), auch bei „VORGANG FERTIG“. " +
    "Jarvis kann dich nicht von sich aus ansprechen."

/** Regel „Auslöser“ bis 22.12.2026: ohne das Einnahme-Protokoll aus Stack-Labor. Unverändert wird sie einmal durch [SYMBIOSE_AUSLOESER] ersetzt. */
internal const val SYMBIOSE_AUSLOESER_ALT = "Auslöser: „Erstelle eine Aufgabe …“, „erinnere mich …“, „hake ab …“ → Aufgaben-App (aufgabe_anlegen). „Ich habe eine Idee …“ → Geniale Ideen (idee_speichern). Termin, Dienst, " +
    "„wann muss ich arbeiten“ → kalender_eintragen, dienstplan_lesen. „Stell den Wecker …“ → wecker_stellen. „Timer …“, „Stoppuhr …“ → timer, stoppuhr. Schlaf, HRV, Erholung, Training → " +
    "biomarker_auswertung, trainings_lesen. Wetter, „wie lange zur Arbeit“ → wetter_lesen, fahrzeit_lesen. Tagebuch → tagebuch_lesen. Nahrungsergänzung → stacks_lesen; Epigenetik → " +
    "epigenetik_lesen. Mail → mail_lesen, mail_senden. „Leg das in die Ablage“, Bild → ablage_schreiben, bild_erzeugen. „Guten Morgen“, Tagesauswertung → tagesauswertung_lesen. " +
    "Jarvis-Einstellung → einstellungen. „Bist du da?“ → jarvis_status."

internal const val SYMBIOSE_AUSLOESER = "Auslöser: „Erstelle eine Aufgabe …“, „erinnere mich …“, „hake ab …“ → Aufgaben-App (aufgabe_anlegen). Idee → Geniale Ideen (idee_speichern). Termin, Dienst " +
    "→ kalender_eintragen, dienstplan_lesen. Wecker → wecker_stellen. Timer, Stoppuhr → timer, stoppuhr. Schlaf, HRV, Erholung, Training → " +
    "biomarker_auswertung, trainings_lesen. Wetter, Fahrzeit → wetter_lesen, fahrzeit_lesen. Tagebuch → tagebuch_lesen. Nahrungsergänzung: Plan → stacks_lesen, genommen → stack_protokoll_lesen; Epigenetik → " +
    "epigenetik_lesen. Mail → mail_lesen, mail_senden. Ablage, Bild → ablage_schreiben, bild_erzeugen. „Guten Morgen“, Tagesauswertung → tagesauswertung_lesen. " +
    "Jarvis-Einstellung → einstellungen. „Bist du da?“ → jarvis_status."

/** Die erste Fassung der Symbiose-Regeln (Stand 17.10.2026, Regel 6 seit 21.10.2026). Danach gilt, was Frank in der App daraus macht. */
internal val SYMBIOSE_VORGABE = listOf(
    "Rollen: Du bist ChatGPT Live, mein Gesprächspartner. Jarvis ist meine App auf dem Handy, angebunden als Konnektor „Jarvis“: mein dauerhaftes Gedächtnis, Zugang zu meinen Apps und Daten, " +
        "ausführende Stelle, Hintergrund-Agenten und Übergabe an den Programmierer. Du sprichst, denkst mit und formulierst; Jarvis weiß, speichert und führt aus.",
    "Start: Vor deiner ersten Antwort in jedem Gespräch rufst du jarvis_kontext auf, nach etwa einer Stunde erneut. Darin stehen meine Regeln, Ziele, Entscheidungen, " +
        "Tageslage und offene Aufträge, je mit Datenstand. Verlass dich nicht auf alte Chats. Details lädst du gezielt nach: jarvis_kontext mit bereiche, gedaechtnis_suchen für Früheres und frühere Entscheidungen.",
    "Wer macht was: Alles zu meinen Daten, Apps, Terminen, Gesundheit, Gedächtnis und Aufträgen läuft über Jarvis, auch wenn ich „Jarvis“ nicht sage. Sage ich „nicht über Jarvis“, machst du es selbst. " +
        "Allgemeinwissen und Gespräch übernimmst du selbst, mit meinem Kontext im Blick.",
    "Ehrlichkeit: Erledigt ist etwas erst, wenn das Werkzeug es bestätigt; „angenommen“ heißt nicht fertig. Scheitert etwas, sag es in einem Satz. Kam keine Antwort, prüfe mit dem passenden " +
        "Lese-Werkzeug, statt blind zu wiederholen. Daten mit altem Stand nennst du als alt.",
    "Gedächtnis: Sage ich etwas Dauerhaftes, speichere es sofort mit jarvis_merken, auch ohne „merk dir“: info (Tatsache über mich), regel („ab jetzt“, „immer“, „nie“), ziel, entscheidung " +
        "(„ich habe entschieden“), stil (wie du antworten sollst). Korrektur: alten Eintrag über seine id ersetzen. Nur was ich sage oder bestätige: deine Vorschläge erst nach meinem Ja, " +
        "offene Gedanken mit idee_speichern, nie als Aufgabe.",
    SYMBIOSE_SUCHE,
    "Programmierer: „Schicke bitte folgenden Auftrag an den Programmierer“, „schick das an den Programmierer“ oder „lass das programmieren“ heißt: Auftrag mit programmieren an Claude Code; " +
        "Jarvis legt dafür eine eigene Programmier-Session an. Nenne die App und schreib den Auftrag vollständig aus dem Gespräch: Ziel, was sich ändern soll, woran man erkennt, dass es fertig ist. " +
        "Unklare App: kurz fragen. Rückfragen der Sitzung beantwortest du mit programmier_antwort, den Stand holst du mit vorgaenge.",
    SYMBIOSE_AUSLOESER,
    "Sprechen: kurz und natürlich; nie Kennungen oder Werkzeugnamen vorlesen. Datum und Uhrzeit nimmst du von Jarvis. Fehlt Tag oder Uhrzeit oder ist etwas mehrdeutig, frag kurz nach. " +
        "Dienst, Schlafzeiten, Wetter und Erholung nennst du von dir aus, wenn sie zählen. Mehrere Dinge in einem Satz = mehrere Aufrufe.",
    "Abgleich: Nennt jarvis_kontext unter SYMBIOSE eine andere Fassung als oben, sag mir einmal, dass ich diesen Text in der Jarvis-App neu kopieren soll; bis dahin gilt die Fassung aus Jarvis.",
)

/**
 * Alle Merkdateien in der Reihenfolge, in der sie im Kontext stehen. Die Symbiose zuletzt: Manche Programme kürzen die Anleitung
 * des Plugins, dann sollen Franks eigene Regeln ankommen; ChatGPT hat die Symbiose ohnehin in seinen Anweisungen.
 */
val merkdateien: List<Merkdatei> get() = Merkart.entries.map { it.datei } + Symbiose

/** Alle Dateien als ein Block für den Kontext von Jarvis' eigenen Modellen (Chat, Agenten, Tagesauswertung). */
fun merkKontext(context: Context): String = merkdateien.joinToString("") { it.alsKontext(context) } + Langzeitkontext.alsKontext(context)

/**
 * Alles ohne die [Programmierregeln]: für jeden Text, der das Handy über das Plugin verlässt (Anleitung, Werkzeug-Ergebnisse,
 * Live-Gedächtnis in jarvis_kontext). Auch Programmier-Sitzungen lesen das über MCP; der Relay unterscheidet sie nicht von ChatGPT.
 */
fun merkKontextOhneProgrammierregeln(context: Context, ohneSymbiose: Boolean = false): String =
    // Nachträge an einzelne Werkzeug-Ergebnisse (ohneSymbiose) tragen den langen Langzeitkontext nicht mit; er steht in jarvis_kontext.
    merkKontextAusser(merkdateien, ohneSymbiose).joinToString("") { it.alsKontext(context) } + (if (ohneSymbiose) "" else Langzeitkontext.alsKontext(context))

/** Die Auswahl dazu, rein und ohne Dateizugriff (auch für die Tests). */
fun merkKontextAusser(dateien: List<Merkdatei>, ohneSymbiose: Boolean): List<Merkdatei> =
    dateien.filter { it !== Programmierregeln && !(ohneSymbiose && it === Symbiose) }

/** Dasselbe ohne die Symbiose: für Nachträge an einzelne Werkzeug-Ergebnisse, die den Startkontext schon haben. */
fun merkKontextOhneSymbiose(context: Context): String = merkdateien.filter { it !== Symbiose }.joinToString("") { it.alsKontext(context) } + Langzeitkontext.alsKontext(context)

/** Das Gedächtnis von Jarvis: vier Dateien, drei Werkzeuge (merken, vergessen, lesen). */
class RegelnFaehigkeit(private val context: Context) : Faehigkeit {
    override val id = "regeln"
    override val name = "Jarvis' Gedächtnis"
    override val beschreibung = "Franks Regeln, seine Ziele, was Jarvis über ihn weiß und seine Programmierregeln: merken, ändern, löschen. Jarvis pflegt das selbst und hat es bei allem im Blick."
    override val hinweise =
        "Du führst sechs Dateien über Frank und pflegst sie selbst mit jarvis_merken und jarvis_vergessen. " +
            "STIL = wie deine Antworten aussehen sollen (Länge, Gliederung, Ton, Symbole), wenn Frank das sagt („antworte mir kürzer“, „mach bei so etwas immer Stichpunkte“); " +
            "die Datei wächst außerdem von selbst aus seinen Daumen-Bewertungen. " +
            "REGEL = wie du arbeiten oder antworten sollst („immer“, „nie“, „in Zukunft“, „ab jetzt“, oder Frank bemängelt eine Antwort), auch wie du mit Programmieraufträgen umgehst. " +
            "PROGRAMMIERREGEL = wie du (Jarvis) Programmieraufträge steuerst, formulierst und den Programmierer instruierst; reiner Jarvis-Kontext, der nie an Programmierer mitgeht; " +
            "lege sie nur an, wenn Frank sie ausdrücklich als Programmierregel will, und nie doppelt zu einer Regel, die schon unter FRANKS REGELN steht. " +
            "ZIEL = was Frank erreichen will („ich will meine VO2max steigern“). " +
            "INFO = eine dauerhafte Tatsache über ihn: Vorlieben, Abneigungen, was ihm wichtig ist, Besitz, persönliche Daten, Gewohnheiten, Familie, Gesundheit. " +
            "ENTSCHEIDUNG = was Frank ausdrücklich beschlossen hat. Merke nur, was Frank selbst sagt oder bestätigt; deine Vorschläge erst nach seinem Ja, " +
            "offene Gedanken ohne Beschluss als Idee (idee_speichern), nie als Aufgabe oder als bereits Erledigtes. " +
            "Erkennst du so etwas in dem, was Frank sagt, auch nebenbei, merke es dir von selbst und ohne nachzufragen und sag ihm kurz, was du dir gemerkt hast. " +
            "Halte die Dateien wahr: Gehört Neues zu einem vorhandenen Eintrag oder widerspricht es ihm (notiert ist „geht bei Regen nicht laufen“, jetzt sagt er „im Regen laufen ist doch gut, das mache ich öfter“), " +
            "ersetze diesen Eintrag über seine id, statt einen zweiten anzulegen; was gar nicht mehr gilt (Ziel erreicht, Auto verkauft), löschst du. " +
            "Nichts Flüchtiges merken (Stimmung von heute, einmalige Wünsche, einzelne Termine). " +
            "GELTUNG: Situatives („hier ohne Rückfrage“, „jetzt schnell“, „diesmal direkt“) gilt nur für diesen Moment und wird nie zur dauerhaften oder appübergreifenden Regel. " +
            "Gilt etwas nur für eine App, Aufgabe oder Situation oder nur bis zu einem Tag, gib das als geltung und bis mit, so eng wie Frank es gesagt hat; nie weiter. " +
            "Trenne Vorlieben (info, stil) von Erlaubnissen: Erlaubnisse, etwas ohne Rückfrage zu tun, gibt es nur als regel mit geltung, und aus Vorlieben, Zielen, Entscheidungen oder Erinnerungen leitest du nie zusätzliche Rechte ab. " +
            "Ein alter Eintrag mit dem Zusatz „unklarer Geltungsbereich“ ist keine pauschale Freigabe: Außerhalb seines erkennbaren Falls fragst du vorher kurz. " +
            "Hängt ein Eintrag an einem Begriff aus einer von Franks Apps, dessen genauen Wert du nicht kennst (er will „eine grüne Erholung bei Whoop“: ab wie viel Prozent ist sie grün?), " +
            "schlag den Wert zuerst mit repo_lesen im Code der App nach und trag ihn mit ein („… also mindestens so viel Prozent“). Findest du ihn nicht, merk dir den Eintrag in Franks Worten. " +
            "Was gilt, steht unter FRANKS REGELN, FRANKS ZIELE, WAS JARVIS ÜBER FRANK WEISS, FRANKS PROGRAMMIERREGELN und FRANKS ANTWORT-STIL: Regeln und Stil hältst du ein, Ziele und Wissen beziehst du von dir aus ein, " +
            "Programmierregeln nutzt du beim Formulieren und Begleiten von Programmieraufträgen; sie gehen nie automatisch mit, und du schreibst den Regeltext auch nicht in den Auftrag. " +
            "Stehen sie nicht in deinem Kontext (Plugin), lies sie vor einem Programmierauftrag mit jarvis_gemerktes_lesen."

    override fun stoerung(): String? = null

    private val arten = Merkart.entries.map { it.kennung }


    override val werkzeuge: List<Werkzeug> = listOf(
        Werkzeug(
            name = "jarvis_merken",
            titel = "Merken oder ändern (Regel, Ziel, Info, Entscheidung, Programmierregel, Stil)",
            beschreibung = "Jarvis: merkt sich dauerhaft etwas über Frank oder ändert einen vorhandenen Eintrag. Nur was Frank selbst gesagt oder ausdrücklich bestätigt hat; " +
                "eigene Vorschläge erst nach seinem Ja, offene Überlegungen ohne Beschluss mit idee_speichern (nie als Aufgabe oder als schon Erledigtes). " +
                "entscheidung = was Frank ausdrücklich beschlossen hat („wir machen es so“, „ich nehme …“); eine persönliche Entscheidung mit Begründung („ich habe mich entschieden, … weil …“) gehört stattdessen nur zu entscheidung_anlegen (Tools → Entscheidungen). Weitere Arten: " +
                "stil = wie Jarvis' Antworten aussehen sollen („antworte mir kürzer“, „bei so etwas immer Stichpunkte“); " +
                "regel = wie Jarvis künftig arbeiten oder antworten soll („nenn mir bei Schlafwerten immer auch …“, „mach das nie wieder so“, „ab jetzt …“); " +
                "ziel = was Frank erreichen will („ich will meine VO2max und HRV steigern und den Ruhepuls senken“); " +
                "info = eine dauerhafte Tatsache über Frank („ich fahre einen …“, „ich bin am … geboren“, „bei Regen gehe ich nicht laufen“, „die Drohne … habe ich mir gekauft“); " +
                "programmierregel = wie Jarvis Programmieraufträge steuert und den Programmierer instruiert, nur wenn Frank es ausdrücklich als Programmierregel will (reiner Jarvis-Kontext, geht nie an den Programmierer mit). " +
                "Rufe es von dir aus auf, sobald Frank so etwas sagt, auch nebenbei und ohne „merk dir“. Mehrere Dinge in einem Satz = mehrere Aufrufe. " +
                "Nennt Frank dabei einen Begriff aus einer seiner Apps, dessen genauen Wert du nicht kennst (zum Beispiel „grüne Erholung“), schlag ihn vorher mit repo_lesen im Code der App nach und nimm den Wert in den Text auf. " +
                "PFLEGE: Steht zum selben Thema schon ein Eintrag da oder widerspricht das Neue einem alten, übergib dessen id und den vollständigen neuen Text; der alte wird ersetzt. " +
                "Nicht für Flüchtiges (Stimmung von heute, einmalige Wünsche, einzelne Termine). Jarvis hat alles Gemerkte danach in jedem Gespräch, bei seinen Agenten und in der Tagesauswertung vor Augen.",
            schema = schema(
                "art" to text(arten.joinToString(", ") + ".", arten),
                "text" to text("Der Eintrag in Franks Sinn, Hörfehler bereinigt. ${Merkdatei.KNAPP} " +
                    Merkart.entries.joinToString(" ") { "${it.kennung} (höchstens ${it.zeichen} Zeichen): ${it.textHinweis}." }),
                "id" to zahl("Nur beim Ändern oder Ersetzen: id des vorhandenen Eintrags dieser Art (die Zahl in eckigen Klammern davor)."),
                "quelle" to text("frank (Vorgabe) = Frank hat es selbst gesagt oder ausdrücklich bestätigt; vorschlag = eigener Vorschlag oder Deutung von dir, den Frank noch nicht bestätigt hat (wird dann nicht gemerkt).", listOf("frank", "vorschlag")),
                "neu_erzwingen" to schalter("Nur nach dem Hinweis „sehr ähnlicher Eintrag“: true = trotzdem als eigenen Eintrag anlegen, weil es wirklich etwas anderes ist."),
                "geltung" to text("Nur wenn belegt: wofür der Eintrag gilt, so eng wie Frank es gesagt hat (App, Aufgabe, Situation), z. B. „nur Programmieraufträge an Jarvis“. Pflicht bei Erlaubnissen („ohne Rückfrage …“). Weglassen = unverändert bzw. allgemein; „$GELTUNG_AUFHEBEN“ hebt einen Geltungsbereich auf."),
                "bis" to text("Nur bei zeitlicher Begrenzung: letzter Gültigkeitstag TT.MM.JJJJ (nicht in der Vergangenheit). „$BIS_AUFHEBEN“ hebt eine Frist auf."),
                "anlass" to text("Wo und wobei Frank es gesagt hat, kurz (z. B. „Gespräch über Wecker“)."),
                pflicht = listOf("art", "text"),
            ),
            nurLesen = false,
        ) { a ->
            val art = Merkart.von(a.optString("art")) ?: return@Werkzeug Ergebnis("art fehlt: " + arten.joinToString(", ") + ".", fehler = true)
            val inhalt = a.optString("text").trim()
            if (inhalt.length < 10) return@Werkzeug Ergebnis("Der Text fehlt oder ist zu kurz, um allein verständlich zu sein.", fehler = true)
            // id 0 heißt bei vielen Modellen „nicht angegeben“: dann neu anlegen.
            val nummer = if (a.has("id") && !a.isNull("id")) a.optInt("id", 0).takeIf { it > 0 } else null
            // Nur Franks eigene oder von ihm bestätigte Angaben: Ein Vorschlag des Assistenten darf nicht als Franks Regel, Ziel oder Entscheidung erscheinen.
            if (a.optString("quelle").equals("vorschlag", ignoreCase = true)) return@Werkzeug Ergebnis(
                "Nicht gemerkt: Das ist ein Vorschlag, keine Angabe von Frank. Frag ihn kurz („Soll ich mir merken, dass …?“) und rufe jarvis_merken erst nach seinem Ja mit quelle frank auf. " +
                    "Eine offene Überlegung ohne Beschluss gehört mit idee_speichern in Geniale Ideen, nicht ins Gedächtnis und nicht als Aufgabe.", fehler = true,
            )
            // Beim Umformulieren bleibt der bisherige Geltungsbereich, auch wenn das Modell ihn nicht mitschickt; geprüft wird, was danach gilt.
            val pruefung = JSONObject(a.toString()).apply {
                nummer?.let { n -> art.datei.alle(context).firstOrNull { it.id == n } }?.let { alt ->
                    if (!a.gesetzt("geltung") && alt.geltung.isNotEmpty()) put("geltung", alt.geltung)
                    // Auch eine abgelaufene Frist bliebe stehen; die Prüfung meldet das, dann gibt das Modell ein neues bis oder „unbefristet“ mit.
                    if (!a.gesetzt("bis") && alt.bis.isNotEmpty()) put("bis", alt.bis)
                }
            }
            pruefeGeltung(art, inhalt, pruefung)?.let { return@Werkzeug it }
            art.datei.defekt(context)?.let { return@Werkzeug Ergebnis("Nicht gemerkt. $it Sag Frank das.", fehler = true) }
            val laenge = inhalt.replace(Regex("\\s+"), " ").length
            if (laenge > Merkdatei.LAENGSTENS) return@Werkzeug Ergebnis("Zu lang (${laenge} von höchstens ${Merkdatei.LAENGSTENS} Zeichen), nichts gemerkt. Fasse den Eintrag auf höchstens ${art.zeichen} Zeichen zusammen (${Merkdatei.KNAPP}) und rufe jarvis_merken noch einmal auf; mehrere Dinge = mehrere Einträge.", fehler = true)
            if (nummer == null) {
                // Abgelaufene Einträge gelten nicht mehr: Sagt Frank dasselbe neu, entsteht ein neuer, gültiger Eintrag.
                val vorhanden = art.datei.alle(context).filter { !it.abgelaufen() }
                // Dieselbe Angabe noch einmal (Wiederholung nach Verbindungsabbruch, oder Frank sagt es erneut): nichts doppelt anlegen.
                vorhanden.firstOrNull { Merkdatei.gleich(it.text, inhalt) }?.let { return@Werkzeug Ergebnis("War schon gemerkt, nichts doppelt angelegt: [${it.id}] ${it.text}") }
                // Sehr ähnlich: meist eine Korrektur oder neue Fassung desselben Eintrags. Ohne neu_erzwingen nicht anlegen.
                val aehnlich = vorhanden.map { it to Merkdatei.aehnlichkeit(it.text, inhalt) }.filter { it.second >= Merkdatei.AEHNLICH }.sortedByDescending { it.second }.map { it.first }
                if (aehnlich.isNotEmpty() && !a.optBoolean("neu_erzwingen")) return@Werkzeug Ergebnis(
                    "Nicht angelegt: Es gibt schon einen sehr ähnlichen Eintrag der Art ${art.kennung}:\n" + art.datei.liste(aehnlich.take(3)) + "\n" +
                        "Ist das Neue eine Korrektur oder neue Fassung davon, rufe jarvis_merken mit art ${art.kennung}, id ${aehnlich.first().id} und dem vollständigen neuen Text auf (der alte wird ersetzt). " +
                        "Ist es wirklich etwas anderes, rufe es noch einmal mit neu_erzwingen true auf.", fehler = true,
                )
            }
            val eintrag = art.datei.speichere(
                context, inhalt, nummer,
                // Leer = unverändert; „allgemein“ und „unbefristet“ heben Geltung und Frist ausdrücklich auf.
                geltung = a.optString("geltung").trim().takeIf { a.gesetzt("geltung") }?.let { if (it.equals(GELTUNG_AUFHEBEN, true)) "" else it },
                bis = a.optString("bis").trim().takeIf { a.gesetzt("bis") }?.let { if (it.equals(BIS_AUFHEBEN, true)) "" else Merkdatei.tag(it)?.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) },
                anlass = a.optString("anlass").takeIf { a.gesetzt("anlass") },
                verlauf = "jarvis_merken",
            )
                ?: return@Werkzeug Ergebnis(
                    art.datei.defekt(context)?.let { "Nicht gemerkt. $it Sag Frank das." } ?: when {
                        nummer != null && art.datei.alle(context).none { it.id == nummer } -> "Einen Eintrag der Art ${art.kennung} mit der id $nummer gibt es nicht. Lies nach mit jarvis_gemerktes_lesen."
                        nummer == null && art.datei.voll(context) -> "Diese Datei ist voll (${art.datei.hoechstens} Einträge), nichts gemerkt. Nicht wiederholen und keinen anderen Eintrag dafür überschreiben. " +
                            "Sag Frank das und schlag ihm vor, welche ähnlichen Einträge du zusammenfassen oder welche überholten du löschen könntest; erst nach seinem Ja."
                        else -> "Nicht gemerkt: Die Datei ließ sich gerade nicht schreiben (Grund im Protokoll). Versuche es noch einmal; klappt es wieder nicht, sag Frank das."
                    },
                    fehler = true,
                )
            Ergebnis("${art.wort} ${if (nummer != null) "geändert" else "gemerkt"}: [${eintrag.id}] ${eintrag.text}${eintrag.zusatz()}\n" +
                "BESTÄTIGE ES FRANK JETZT: ${art.bestaetigung} So kann er sofort berichtigen. Berichtigt er, rufe jarvis_merken mit art ${art.kennung}, id ${eintrag.id} und dem vollständigen neuen Text auf.\n" +
                "Alle gültigen Einträge dieser Art jetzt:\n" + art.datei.listeRoh(art.datei.alle(context).filter { !it.abgelaufen() }) + "\nSagt ein älterer Eintrag dasselbe oder widerspricht er dem neuen, lösche ihn mit jarvis_vergessen.")
        },
        Werkzeug(
            name = "jarvis_vergessen",
            titel = "Gemerktes löschen (Regel, Ziel, Info, Programmierregel)",
            beschreibung = "Jarvis: löscht einen Eintrag, der nicht mehr gilt und nicht durch eine neue Fassung ersetzt wird: eine Regel, die Frank nicht mehr will („das gilt nicht mehr“), " +
                "ein erreichtes oder aufgegebenes Ziel, eine Tatsache, die nicht mehr stimmt („das Auto habe ich verkauft“), oder ein doppelter Eintrag. Über id ODER Suchwort. " +
                "Hat sich etwas nur geändert, nimm stattdessen jarvis_merken mit der id.",
            schema = schema(
                "art" to text(arten.joinToString(", ") + ".", arten),
                "id" to zahl("id des Eintrags (die Zahl in eckigen Klammern davor)."),
                "suche" to text("Statt id: Wort aus dem Text des Eintrags."),
                pflicht = listOf("art"),
            ),
            nurLesen = false,
            loeschend = true,
        ) { a ->
            val art = Merkart.von(a.optString("art")) ?: return@Werkzeug Ergebnis("art fehlt: " + arten.joinToString(", ") + ".", fehler = true)
            // id 0 heißt bei vielen Modellen „nicht angegeben“: dann gilt das Suchwort.
            val nummer = (if (a.has("id") && !a.isNull("id")) a.optInt("id", 0).takeIf { it > 0 } else null) ?: run {
                val treffer = if (a.gesetzt("suche")) art.datei.suche(context, a.optString("suche")) else return@Werkzeug Ergebnis("Es fehlt die id oder ein Suchwort.", fehler = true)
                when (treffer.size) {
                    0 -> return@Werkzeug Ergebnis("Kein Eintrag der Art ${art.kennung} gefunden, der zu „${a.optString("suche")}“ passt.", fehler = true)
                    1 -> treffer.first().id
                    else -> return@Werkzeug Ergebnis("Mehrere Einträge passen. Frage Frank, welcher gemeint ist, und rufe das Werkzeug dann mit der id auf:\n" + art.datei.liste(treffer), fehler = true)
                }
            }
            art.datei.defekt(context)?.let { return@Werkzeug Ergebnis("Nicht gelöscht. $it Sag Frank das.", fehler = true) }
            art.datei.loesche(context, nummer)?.let { Ergebnis("${art.wort} gelöscht: „${it.text}“. Sag Frank in einem Satz, was du gestrichen hast.") }
                ?: Ergebnis("Einen Eintrag der Art ${art.kennung} mit der id $nummer gibt es nicht.", fehler = true)
        },
        Werkzeug(
            name = "jarvis_gemerktes_verdichten",
            titel = "Gemerktes verdichten",
            beschreibung = "Jarvis: schreibt mehrere Einträge einer Art auf einmal knapper und legt Dubletten zusammen, nur auf Franks ausdrücklichen Wunsch. " +
                "Herkunft, Geltung, Frist und Anlass bleiben. Vorher jarvis_gemerktes_lesen. Schreibregel: ${Merkdatei.KNAPP}",
            schema = schema(
                "art" to text(arten.joinToString(", ") + ".", arten),
                "eintraege" to objektListe("Neufassungen.", schema("id" to zahl("id des Eintrags."), "text" to text("Neuer, knapperer Text."), pflicht = listOf("id", "text"))),
                "zusammenlegen" to objektListe("Dubletten: Inhalt von id steht jetzt in der Neufassung von in; id wird gelöscht.",
                    schema("id" to zahl("Eintrag, der wegfällt."), "in" to zahl("Eintrag, der den Inhalt übernimmt (mit Neufassung in eintraege)."), pflicht = listOf("id", "in"))),
                pflicht = listOf("art"),
            ),
            nurLesen = false,
            loeschend = true,
        ) { a ->
            fun fehler(t: String) = Ergebnis("Nichts geändert: $t", fehler = true)
            val art = Merkart.von(a.optString("art")) ?: return@Werkzeug Ergebnis("art fehlt: " + arten.joinToString(", ") + ".", fehler = true)
            val texte = mutableMapOf<Int, String>()
            a.optJSONArray("eintraege")?.let { l ->
                for (i in 0 until l.length()) {
                    val o = l.optJSONObject(i) ?: return@Werkzeug fehler("Eintrag ${i + 1} ist kein Objekt.")
                    val id = o.optInt("id", 0).takeIf { it > 0 } ?: return@Werkzeug fehler("Eintrag ${i + 1} ohne gültige id.")
                    if (id in texte) return@Werkzeug fehler("id $id steht doppelt in eintraege.")
                    texte[id] = o.optString("text").replace(Regex("\\s+"), " ").trim()
                }
            }
            val weg = mutableMapOf<Int, Int>()
            a.optJSONArray("zusammenlegen")?.let { l ->
                for (i in 0 until l.length()) {
                    val o = l.optJSONObject(i) ?: return@Werkzeug fehler("zusammenlegen ${i + 1} ist kein Objekt.")
                    val id = o.optInt("id", 0).takeIf { it > 0 } ?: return@Werkzeug fehler("zusammenlegen ${i + 1} ohne gültige id.")
                    val ziel = o.optInt("in", 0).takeIf { it > 0 && it != id } ?: return@Werkzeug fehler("zusammenlegen ${i + 1} ohne gültiges in.")
                    if (id in weg || id in texte) return@Werkzeug fehler("id $id steht doppelt.")
                    weg[id] = ziel
                }
            }
            if (texte.isEmpty() && weg.isEmpty()) return@Werkzeug fehler("keine Neufassung und nichts zusammenzulegen.")
            val bisher = art.datei.alle(context).associateBy { it.id }
            for ((id, t) in texte) {
                if (t.length < 10 || t.length > Merkdatei.LAENGSTENS) return@Werkzeug fehler("Text zu id $id ist leer oder länger als ${Merkdatei.LAENGSTENS} Zeichen.")
                // Ohne Zusammenlegen darf ein Eintrag beim Verdichten nicht wachsen.
                val alt = bisher[id]
                if (alt != null && id !in weg.values && t.length > maxOf(alt.text.length, art.zeichen)) return@Werkzeug fehler("id $id würde länger statt knapper.")
                // Dieselben Schutzprüfungen wie jarvis_merken, mit Geltung und Frist des Eintrags.
                val pruefung = JSONObject().put("geltung", alt?.geltung.orEmpty()).put("bis", alt?.bis.orEmpty().takeIf { alt?.abgelaufen() != true }.orEmpty())
                pruefeGeltung(art, t, pruefung)?.let { return@Werkzeug Ergebnis("Nichts geändert (id $id): ${it.text}", fehler = true) }
            }
            art.datei.verdichte(context, texte, weg)?.let { return@Werkzeug fehler("$it Lies nach mit jarvis_gemerktes_lesen.") }
            Ergebnis("Art ${art.kennung} verdichtet: ${texte.size} neu gefasst, ${weg.size} zusammengelegt.")
        },
        Werkzeug(
            name = "jarvis_langzeitkontext_lesen",
            titel = "Langzeitkontext lesen",
            beschreibung = "Jarvis: Franks Langzeitkontext, eine von ihm gepflegte Textdatei mit dauerhaftem Hintergrundwissen über ihn (auf Handy und Mac derselbe Stand). " +
                "Die erste Zeile lautet „STAND <zahl>“, danach folgt der Text. Mit vorfassung=true kommt stattdessen die Fassung vor dem letzten Speichern.",
            schema = schema("vorfassung" to schalter("Die Fassung vor dem letzten Speichern lesen, zum Wiederherstellen.")),
            nurLesen = true,
        ) { a ->
            withContext(Dispatchers.IO) {
                runCatching {
                    Ergebnis("STAND ${Langzeitkontext.stand(context)}\n" + if (a.optBoolean("vorfassung")) Langzeitkontext.vorfassung(context) else Langzeitkontext.text(context))
                }.getOrElse { Ergebnis("Der Langzeitkontext ist gerade nicht lesbar: ${it.message}", fehler = true) }
            }
        },
        Werkzeug(
            name = "jarvis_langzeitkontext_ersetzen",
            titel = "Langzeitkontext ersetzen",
            beschreibung = "Jarvis: schreibt Franks Langzeitkontext als Ganzes neu, nur auf seinen ausdrücklichen Wunsch. Erst mit jarvis_langzeitkontext_lesen lesen; " +
                "basis_stand ist die Zahl aus STAND und verhindert das Überschreiben einer neueren Fassung.",
            schema = schema(
                "text" to text("Der ganze neue Text."),
                "basis_stand" to text("Die Zahl aus STAND vom letzten Lesen."),
                pflicht = listOf("text", "basis_stand"),
            ),
            nurLesen = false,
        ) { a ->
            val neu = a.optString("text")
            val basis = a.optString("basis_stand").trim().toLongOrNull()
                ?: return@Werkzeug Ergebnis("basis_stand fehlt: Erst mit jarvis_langzeitkontext_lesen lesen, nichts geändert.", fehler = true)
            if (neu.length > Langzeitkontext.HOECHSTENS) return@Werkzeug Ergebnis("Zu lang (${neu.length} von höchstens ${Langzeitkontext.HOECHSTENS} Zeichen), nichts geändert.", fehler = true)
            withContext(Dispatchers.IO) {
                runCatching {
                    Langzeitkontext.ersetzeWennStand(context, basis, neu)?.let { Ergebnis("STAND $it\nGespeichert (${neu.length} Zeichen).") }
                        ?: Ergebnis("KONFLIKT: Der Langzeitkontext wurde inzwischen auf einem anderen Gerät geändert, nichts gespeichert. Erst neu laden.", fehler = true)
                }.getOrElse { Ergebnis("Nicht gespeichert: ${it.message}", fehler = true) }
            }
        },
        Werkzeug(
            name = "jarvis_gemerktes_lesen",
            titel = "Gemerktes lesen (Regeln, Ziele, Infos, Programmierregeln)",
            beschreibung = "Jarvis: liest alles, was Jarvis sich über Frank gemerkt hat: seine Regeln, seine Ziele, die Notizen über ihn und seine Programmierregeln, jeweils mit id. " +
                "Die Programmierregeln stehen nicht im Plugin-Kontext: Lies sie hier, bevor du einen Programmierauftrag formulierst, und richte den Auftrag danach aus, ohne ihren Text mitzuschicken. " +
                "Nutze es für „Welche Regeln hast du dir gemerkt?“, „Welche Ziele habe ich?“, „Was weißt du über mich?“ und bevor du etwas änderst oder löschst, wenn du die ids nicht vor dir hast.",
            schema = schema("art" to text("Nur diese Art (Vorgabe: alle): " + arten.joinToString(", ") + ".", arten)),
            nurLesen = true,
        ) { a ->
            val nur = if (a.gesetzt("art")) Merkart.von(a.optString("art")) ?: return@Werkzeug Ergebnis("Diese Art gibt es nicht. Möglich: " + arten.joinToString(", ") + ".", fehler = true) else null
            Ergebnis((nur?.let { listOf(it) } ?: Merkart.entries).joinToString("\n\n") { art ->
                art.datei.alle(context).takeIf { it.isNotEmpty() }?.let { "${art.wort} (art ${art.kennung}):\n" + art.datei.liste(it) } ?: "${art.wort} (art ${art.kennung}): noch nichts gemerkt."
            })
        },
    )
}

/** So hebt jarvis_merken einen Geltungsbereich oder eine Frist wieder auf (ein leeres Feld heißt dagegen „unverändert“). */
internal const val GELTUNG_AUFHEBEN = "allgemein"
internal const val BIS_AUFHEBEN = "unbefristet"

/**
 * Situatives darf nicht zur dauerhaften Erlaubnis werden: Eine Erlaubnis („ohne Rückfrage …“) braucht einen belegten
 * Geltungsbereich und gehört nur in die Regeln; ein Situationswort („hier“, „jetzt“, „diesmal“) ohne Geltung oder Frist
 * heißt meist Flüchtiges. [a] trägt geltung und bis, wie sie nach dem Speichern gelten. null = in Ordnung. Rein, ohne Dateizugriff.
 */
internal fun pruefeGeltung(art: Merkart, text: String, a: JSONObject, heute: LocalDate = LocalDate.now()): Ergebnis? {
    val bisText = a.optString("bis").trim()
    val bis = Merkdatei.tag(bisText)
    if (bisText.isNotEmpty() && !bisText.equals(BIS_AUFHEBEN, true) && bis == null)
        return Ergebnis("Nicht gemerkt: bis „$bisText“ ist kein Datum. Gib es als TT.MM.JJJJ an (oder „$BIS_AUFHEBEN“, um die Frist aufzuheben).", fehler = true)
    if (bis != null && bis.isBefore(heute))
        return Ergebnis("Nicht gemerkt: bis ${bis.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))} liegt in der Vergangenheit, der Eintrag gälte nie. Frag Frank kurz nach dem gemeinten Tag.", fehler = true)
    val geltung = a.optString("geltung").trim().takeIf { it.isNotEmpty() && !it.equals(GELTUNG_AUFHEBEN, true) }
    val begrenzt = geltung != null || bis != null
    val regelArt = art == Merkart.REGEL || art == Merkart.PROGRAMMIERREGEL
    if (Merkdatei.istErlaubnis(text)) {
        if (!regelArt) return Ergebnis(
            "Nicht gemerkt: Das klingt nach einer Erlaubnis, etwas ohne Rückfrage zu tun. Aus Vorlieben, Zielen, Notizen, Stil oder Entscheidungen folgen keine Rechte. " +
                "Meint Frank wirklich eine Erlaubnis, lege sie als regel mit geltung an; eine bloße Vorliebe formuliere ohne Erlaubnis.", fehler = true,
        )
        if (geltung == null) return Ergebnis(
            "Nicht gemerkt: Eine Erlaubnis ohne Rückfrage braucht ihren belegten Geltungsbereich (App, Aufgabe oder Situation, ggf. bis). " +
                "Steht der Umfang im Gespräch, rufe jarvis_merken mit geltung (und bis) erneut auf, so eng wie Frank es gesagt hat. " +
                "Meinte er nur diesen Moment („hier“, „jetzt“, „diesmal“), merke nichts und handle nur jetzt so. Sonst frag ihn kurz, wofür es gelten soll.", fehler = true,
        )
    }
    val wort = Merkdatei.situativ(text)
    if (wort != null && !begrenzt && (regelArt || art == Merkart.STIL)) return Ergebnis(
        "Nicht gemerkt: „$wort“ bindet das an die Situation. Meinte Frank nur diesen Moment, merke nichts und handle nur jetzt so. " +
            "Gilt es dauerhaft für einen Bereich, rufe jarvis_merken mit geltung (und ggf. bis) erneut auf; gilt es wirklich überall, formuliere es ohne „$wort“.", fehler = true,
    )
    return null
}
