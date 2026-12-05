package de.frank.jarvis.sicherung

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/*
 * Kern der Cloud-Sicherung ohne Android: Archiv mit Prüfliste, vollständige Prüfung, Hochladen mit Zurücklesen und
 * Aufräumen erst danach, Wiederherstellen über einen geprüften Zwischenstand mit Tausch-Journal. Grundsätze wie Modul M1.1:
 * Eine Sicherung gilt erst nach dem Zurücklesen als Sicherung; eingespielt wird nur, was vorher vollständig geprüft ist;
 * eine unterbrochene Wiederherstellung rollt beim nächsten Start auf den alten Stand zurück. Getestet in SicherungsKernTest.
 */

/** Fehler mit einer Meldung, die Frank so angezeigt bekommt. */
class SicherungsFehler(meldung: String, ursache: Throwable? = null) : Exception(meldung, ursache)

object SicherungsArchiv {
    const val KOPF = "sicherung.json"
    const val PRUEFLISTE = "pruefung.txt"
    const val EINSTELLUNGEN = "einstellungen.json"
    private const val LISTENKOPF = "jarvis-pruefliste 1"
    private const val PUFFER = 64 * 1024

    data class Eintrag(val sha256: String, val groesse: Long)

    /** Ergebnis einer vollständigen Prüfung: alle Einträge (ohne Prüfliste) mit Prüfsumme, der Kopf als Text. */
    data class Bericht(val eintraege: Map<String, Eintrag>, val mitPruefliste: Boolean, val kopf: String) {
        val unverpackt: Long get() = eintraege.values.sumOf { it.groesse }
    }

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /** SHA-256 und Länge eines Stroms, liest ihn bis zum Ende. */
    fun sha256(ein: InputStream): Eintrag {
        val md = MessageDigest.getInstance("SHA-256")
        val puffer = ByteArray(PUFFER)
        var n = 0L
        while (true) { val r = ein.read(puffer); if (r < 0) break; md.update(puffer, 0, r); n += r }
        return Eintrag(hex(md.digest()), n)
    }

    /**
     * Schreibt das Archiv und am Ende die Prüfliste (SHA-256 und Größe je Eintrag, gerechnet über genau die Bytes, die ins
     * Archiv gingen). Eine Quelle, die vor dem Öffnen verschwunden ist, wird übergangen; bricht das Lesen mittendrin ab, scheitert
     * die ganze Sicherung, statt einen halben Eintrag mit gültiger Prüfsumme zu hinterlassen.
     */
    class Schreiber(aus: OutputStream) : Closeable {
        private val roh = aus.buffered()
        private val packer = java.util.zip.Deflater(java.util.zip.Deflater.DEFAULT_COMPRESSION, true)
        private val zip = object : ZipOutputStream(roh) { init { def = packer } }
        private val liste = LinkedHashMap<String, Eintrag>()
        private var fertig = false

        /** False, wenn die Datei nicht (mehr) da ist. */
        fun datei(name: String, quelle: File): Boolean {
            val ein = try { quelle.inputStream() } catch (_: FileNotFoundException) { return false }
            ein.use { schreibe(name, it, quelle.lastModified()) }
            return true
        }

        fun text(name: String, inhalt: String) = schreibe(name, inhalt.toByteArray(Charsets.UTF_8).inputStream(), null)

        private fun schreibe(name: String, ein: InputStream, zeit: Long?) {
            require(name != PRUEFLISTE && name !in liste) { "Doppelter Eintrag $name" }
            zip.putNextEntry(ZipEntry(name).apply { if (zeit != null && zeit > 0) time = zeit })
            val md = MessageDigest.getInstance("SHA-256")
            val puffer = ByteArray(PUFFER)
            var n = 0L
            while (true) { val r = ein.read(puffer); if (r < 0) break; md.update(puffer, 0, r); zip.write(puffer, 0, r); n += r }
            zip.closeEntry()
            liste[name] = Eintrag(hex(md.digest()), n)
        }

        val anzahl: Int get() = liste.size

        /** Hängt die Prüfliste an und schließt das Archiv. */
        fun abschliessen() {
            val text = buildString {
                append(LISTENKOPF).append('\n')
                liste.forEach { (name, e) -> append(e.sha256).append(' ').append(e.groesse).append(' ').append(name).append('\n') }
                append("anzahl ").append(liste.size).append('\n')
            }
            zip.putNextEntry(ZipEntry(PRUEFLISTE))
            zip.write(text.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.finish()
            fertig = true
            zip.close()
        }

        /** Ohne [abschliessen] nur den Strom schließen: kein Inhaltsverzeichnis, damit ein halbes Archiv nie als gültig gilt. */
        override fun close() { if (!fertig) { runCatching { roh.close() }; packer.end() } }
    }

    private fun pfadOk(name: String) = name.isNotEmpty() && !name.startsWith("/") && '\\' !in name && name.split('/').none { it == ".." || it == "." }

    /**
     * Prüft ein Archiv vollständig, ohne etwas auszupacken: Inhaltsverzeichnis am Dateiende vorhanden (fehlt bei abgeschnittenen
     * Dateien), jeder Eintrag bis zum Ende lesbar mit stimmender CRC, keine doppelten oder gefährlichen Namen, Kopf vorhanden.
     * Neue Sicherungen bringen eine Prüfliste mit; dann muss jeder Eintrag mit SHA-256 und Größe genau dazu passen. Ältere
     * Sicherungen ohne Prüfliste bleiben lesbar, für sie gelten die übrigen Prüfungen.
     */
    fun pruefe(zip: File): Bericht = try {
        val verzeichnis = ZipFile(zip).use { zf -> zf.entries().toList().filter { !it.isDirectory }.map { it.name } }
        if (verzeichnis.size != verzeichnis.toSet().size) throw SicherungsFehler("Die Sicherung enthält doppelte Einträge.")
        verzeichnis.firstOrNull { !pfadOk(it) }?.let { throw SicherungsFehler("Die Sicherung enthält einen unzulässigen Pfad ($it).") }
        val gelesen = LinkedHashMap<String, Eintrag>()
        var kopf: String? = null
        var liste: String? = null
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                if (e.name in gelesen) throw SicherungsFehler("Die Sicherung enthält doppelte Einträge.")
                if (e.name == KOPF || e.name == PRUEFLISTE) {
                    val b = ByteArrayOutputStream().also { z.copyTo(it) }.toByteArray()
                    if (e.name == KOPF) kopf = String(b, Charsets.UTF_8) else liste = String(b, Charsets.UTF_8)
                    gelesen[e.name] = sha256(b.inputStream())
                } else gelesen[e.name] = sha256(z)
            }
        }
        if (gelesen.keys != verzeichnis.toSet()) throw SicherungsFehler("Inhaltsverzeichnis und Inhalt der Sicherung passen nicht zusammen.")
        val k = kopf ?: throw SicherungsFehler("Das ist keine Jarvis-Sicherung (Kopf fehlt).")
        val inhalt = gelesen.filterKeys { it != PRUEFLISTE }
        liste?.let { pruefeListe(it, inhalt) }
        Bericht(inhalt, liste != null, k)
    } catch (e: SicherungsFehler) {
        throw e
    } catch (e: Exception) {
        throw SicherungsFehler("Die Sicherung ist unvollständig oder beschädigt (${e.javaClass.simpleName}${e.message?.let { ": $it" } ?: ""}).", e)
    }

    private fun pruefeListe(text: String, inhalt: Map<String, Eintrag>) {
        val zeilen = text.split('\n').filter { it.isNotEmpty() }
        if (zeilen.firstOrNull() != LISTENKOPF) throw SicherungsFehler("Die Prüfliste der Sicherung ist unbekannt oder beschädigt.")
        val anzahl = zeilen.lastOrNull()?.takeIf { it.startsWith("anzahl ") }?.removePrefix("anzahl ")?.toIntOrNull()
            ?: throw SicherungsFehler("Die Prüfliste der Sicherung ist unvollständig.")
        val erwartet = LinkedHashMap<String, Eintrag>()
        for (z in zeilen.subList(1, zeilen.size - 1)) {
            val teile = z.split(' ', limit = 3)
            if (teile.size != 3) throw SicherungsFehler("Die Prüfliste der Sicherung ist beschädigt.")
            erwartet[teile[2]] = Eintrag(teile[0], teile[1].toLongOrNull() ?: throw SicherungsFehler("Die Prüfliste der Sicherung ist beschädigt."))
        }
        if (erwartet.size != anzahl || erwartet.keys != inhalt.keys) {
            throw SicherungsFehler("Die Sicherung ist unvollständig: Die Prüfliste nennt $anzahl Einträge, enthalten sind ${inhalt.size}.")
        }
        erwartet.forEach { (name, e) ->
            if (inhalt[name] != e) throw SicherungsFehler("Der Inhalt von $name stimmt nicht mit der Prüfsumme überein; die Sicherung ist beschädigt.")
        }
    }

    /** Was beim Einspielen ausgepackt wird. */
    fun ausgepackt(name: String) = name == EINSTELLUNGEN || (name.startsWith("files/") && name.length > 6) ||
        (name.startsWith("databases/") && name.length > 10 && '/' !in name.removePrefix("databases/"))

    /**
     * Packt die geprüften Einträge nach [ziel] aus (files/, databases/, einstellungen.json) und vergleicht dabei jeden
     * geschriebenen Eintrag erneut mit dem Prüfbericht. So liegt im Zwischenstand genau das, was geprüft wurde.
     */
    fun entpacke(zip: File, ziel: File, bericht: Bericht) {
        ziel.deleteRecursively()
        if (!ziel.mkdirs()) throw IOException("Zwischenordner ${ziel.name} nicht anlegbar")
        val basis = ziel.canonicalPath + File.separator
        val geschrieben = HashSet<String>()
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory || !ausgepackt(e.name)) continue
                val soll = bericht.eintraege[e.name] ?: throw SicherungsFehler("Unerwarteter Eintrag ${e.name} beim Auspacken.")
                val datei = File(ziel, e.name)
                if (!datei.canonicalPath.startsWith(basis)) throw SicherungsFehler("Unzulässiger Pfad ${e.name}.")
                datei.parentFile?.mkdirs()
                val md = MessageDigest.getInstance("SHA-256")
                var n = 0L
                FileOutputStream(datei).use { aus ->
                    val puffer = ByteArray(PUFFER)
                    while (true) { val r = z.read(puffer); if (r < 0) break; md.update(puffer, 0, r); aus.write(puffer, 0, r); n += r }
                    aus.fd.sync()
                }
                if (Eintrag(hex(md.digest()), n) != soll) throw SicherungsFehler("${e.name} kam beim Auspacken anders an als geprüft.")
                // Änderungszeit der Sicherung behalten: Der Geräteabgleich entscheidet nach ihr, welche Fassung jünger ist.
                if (e.time > 0) datei.setLastModified(e.time)
                geschrieben += e.name
            }
        }
        val erwartet = bericht.eintraege.keys.filter(::ausgepackt).toSet()
        if (geschrieben != erwartet) throw SicherungsFehler("Beim Auspacken fehlten ${(erwartet - geschrieben).size} Einträge.")
    }
}

/** Der Sicherungsordner in Drive, als Schnittstelle, damit der Ablauf ohne Drive prüfbar ist. */
interface Ablageordner {
    data class Datei(val id: String, val name: String)
    fun liste(): List<Datei>
    /** Legt eine leere Datei an; Rückgabe: ihre Kennung. */
    fun anlegen(name: String): String
    fun schreibe(id: String, quelle: File)
    fun oeffne(id: String): InputStream
    /** Vom Anbieter gemeldete Größe, null wenn unbekannt. */
    fun groesse(id: String): Long?
    fun loesche(id: String): Boolean
}

/** Dauerhafte Merker des Hochladens (SharedPreferences mit commit). */
interface Hochlademerker {
    /** Datei ([Ablageordner.Datei]-Kennung und Name), deren Hochladen begonnen, aber noch nicht als geprüft abgeschlossen ist. */
    var offen: Ablageordner.Datei?
    /** Ungeprüfte Dateien, die sich nicht sofort löschen ließen; sie zählen nie zu den behaltenen Sicherungen. */
    var verworfen: Set<Ablageordner.Datei>
}

object Hochladen {
    /**
     * Lädt [zip] als [name] hoch und liest die Datei danach vollständig aus Drive zurück: Erst wenn Länge und SHA-256 genau
     * dem geprüften lokalen Archiv entsprechen, gilt sie als Sicherung. Scheitert etwas, wird die neue Datei sofort entfernt
     * (oder, falls das nicht geht, als verworfen gemerkt); vorhandene Sicherungen bleiben unberührt.
     */
    fun hochladenUndPruefen(
        ordner: Ablageordner, zip: File, name: String, merker: Hochlademerker,
        versuche: Int = 3, warte: (Long) -> Unit = { Thread.sleep(it) },
    ): String {
        val soll = zip.inputStream().buffered().use { SicherungsArchiv.sha256(it) }
        val id = ordner.anlegen(name)
        val neu = Ablageordner.Datei(id, name)
        merker.offen = neu
        try {
            ordner.schreibe(id, zip)
            var letzter: Exception? = null
            for (versuch in 1..versuche) {
                if (versuch > 1) warte(5_000L * (versuch - 1))
                try {
                    ordner.groesse(id)?.let { g ->
                        if (g > 0 && g != soll.groesse) throw SicherungsFehler("Drive meldet eine andere Größe ($g statt ${soll.groesse} Byte).")
                    }
                    val ist = ordner.oeffne(id).buffered().use { SicherungsArchiv.sha256(it) }
                    if (ist.groesse != soll.groesse) throw SicherungsFehler("Zurückgelesen aus Drive: ${ist.groesse} statt ${soll.groesse} Byte.")
                    if (ist.sha256 != soll.sha256) throw SicherungsFehler("Zurückgelesen aus Drive: Inhalt weicht vom Original ab.")
                    letzter = null
                    break
                } catch (e: Exception) { letzter = e }
            }
            letzter?.let { throw if (it is SicherungsFehler) it else SicherungsFehler("Die Datei in Drive ließ sich nicht zurücklesen (${it.javaClass.simpleName}).", it) }
        } catch (e: Exception) {
            if (!runCatching { ordner.loesche(id) }.getOrDefault(false)) merker.verworfen = merker.verworfen + neu
            merker.offen = null
            throw e
        }
        merker.offen = null
        return id
    }

    /**
     * Ein Lauf, der während des Hochladens starb, hinterlässt eine ungeprüfte Datei mit dem jüngsten Namen: Sie wird verworfen,
     * damit sie nie als „neueste Sicherung“ eine geprüfte verdrängt.
     */
    fun liegengebliebenVerwerfen(merker: Hochlademerker) {
        merker.offen?.let { merker.verworfen = merker.verworfen + it; merker.offen = null }
    }

    /**
     * Nur nach einer geprüften Sicherung: entfernt verworfene Dateien und behält von den Sicherungen, die VOR dem Hochladen
     * da waren ([vorher]), die neuesten [behalten] − 1, die neue ist die [behalten]-te.
     */
    fun aufraeumen(ordner: Ablageordner, vorher: List<Ablageordner.Datei>, behalten: Int, merker: Hochlademerker, gerade: String? = null, gehoert: (String) -> Boolean) {
        val jetzt = runCatching { ordner.liste() }.getOrNull()
        val verworfen = merker.verworfen
        // Findet sich die Kennung nicht mehr, aber eine Datei gleichen Namens, die nie geprüft wurde, gilt diese als verworfen
        // (falls der Anbieter einer frisch angelegten Datei später eine andere Kennung gibt).
        val ziele = verworfen.associateWith { v -> jetzt?.let { l -> l.firstOrNull { it.id == v.id } ?: l.firstOrNull { it.name == v.name && it.id != gerade } } }
        val verworfeneIds = verworfen.map { it.id }.toSet() + ziele.values.filterNotNull().map { it.id }
        val bleibt = verworfen.filter { v ->
            val ziel = if (jetzt == null) v else ziele[v] ?: return@filter false
            !runCatching { ordner.loesche(ziel.id) }.getOrDefault(false)
        }.toSet()
        if (bleibt != verworfen) merker.verworfen = bleibt
        vorher.filter { gehoert(it.name) && it.id !in verworfeneIds && verworfen.none { v -> v.name == it.name } }
            .sortedByDescending { it.name }.drop(behalten - 1).forEach { runCatching { ordner.loesche(it.id) } }
    }
}

/**
 * Tauscht beim Start den bisherigen Stand gegen einen vollständig geprüften Zwischenstand, abgesichert durch ein Journal:
 *
 * 1. `auslagern`: Kopie der Einstellungsdateien nach alt/, dann jede Datei und Datenbank per Umbenennen nach alt/.
 * 2. `einsetzen`: alles Alte liegt in alt/; die neuen Dateien kommen per Umbenennen an ihren Platz.
 * 3. `einstellungen`: die Einstellungen werden geschrieben.
 * 4. Journal löschen = Abschluss; erst danach alt/ und den Zwischenstand entfernen.
 *
 * Scheitert ein Schritt oder stirbt der Vorgang mittendrin, liegt das Journal noch da, und [zurueckrollen] stellt den alten
 * Stand vollständig wieder her, auch wenn es selbst unterbrochen wird (Phase `zurueck`).
 */
class Einspielung(
    private val dateien: File,
    private val datenbanken: File,
    private val einstellungsOrdner: File,
    arbeit: File,
    private val bleibt: Set<String> = setOf("logbuch"),
    /** Nur für Tests: wirft an einem benannten Schritt, um einen Abbruch nachzustellen. */
    private val stoerung: (String) -> Unit = {},
) {
    enum class Ausgang { NICHTS, EINGESPIELT, ZURUECKGEROLLT, UNKLAR }
    data class Ergebnis(val ausgang: Ausgang, val neustartNoetig: Boolean = false, val fehler: Throwable? = null)

    val neu = File(arbeit, "wiederherstellung-neu")
    private val alt = File(arbeit, "wiederherstellung-alt")
    private val journal = File(arbeit, "wiederherstellung-tausch")
    private val marke = File(neu, "bereit")
    private val altPrefs = File(alt, "shared_prefs")
    private val altPrefsFertig = File(alt, "shared_prefs.fertig")

    fun bereit() = marke.exists()

    /** Nach vollständigem Auspacken und Prüfen in [neu]: erst jetzt gilt der Zwischenstand als einspielbar. */
    fun alsBereitMarkieren(info: String) = dauerhaftSchreiben(marke, info)

    fun verwerfen() { neu.deleteRecursively() }

    /** Ganz am Anfang des App-Starts. [einstellungen] bekommt die ausgepackte einstellungen.json (oder null) und schreibt sie. */
    fun beimStart(einstellungen: (File?) -> Unit): Ergebnis {
        if (journal.exists()) {
            return try {
                zurueckrollen()
                Ergebnis(Ausgang.ZURUECKGEROLLT, fehler = SicherungsFehler("Die letzte Wiederherstellung wurde unterbrochen."))
            } catch (e: Exception) { Ergebnis(Ausgang.UNKLAR, fehler = e) }
        }
        if (alt.exists()) alt.deleteRecursively()
        if (!marke.exists()) { if (neu.exists()) neu.deleteRecursively(); return Ergebnis(Ausgang.NICHTS) }
        var einstellungenBeruehrt = false
        return try {
            tausche { einstellungenBeruehrt = true; einstellungen(it) }
            Ergebnis(Ausgang.EINGESPIELT)
        } catch (e: Exception) {
            // Nach dem Abschluss gilt der neue Stand; Reste räumt der nächste Start weg.
            if (!journal.exists() && !marke.exists()) return Ergebnis(Ausgang.EINGESPIELT)
            // Gescheitert, bevor das Journal stand: Es wurde nichts angefasst. Zwischenstand verwerfen, damit er nie später
            // unerwartet doch noch eingespielt wird.
            if (!journal.exists()) {
                runCatching { alt.deleteRecursively(); verwerfen() }
                return Ergebnis(Ausgang.ZURUECKGEROLLT, fehler = e)
            }
            try {
                zurueckrollen()
                Ergebnis(Ausgang.ZURUECKGEROLLT, neustartNoetig = einstellungenBeruehrt, fehler = e)
            } catch (z: Exception) {
                z.addSuppressed(e)
                Ergebnis(Ausgang.UNKLAR, fehler = z)
            }
        }
    }

    private fun tausche(einstellungen: (File?) -> Unit) {
        alt.deleteRecursively()
        if (!alt.mkdirs()) throw IOException("Ordner für den alten Stand nicht anlegbar")
        stoerung("vor-journal")
        dauerhaftSchreiben(journal, "auslagern")
        stoerung("start")
        altPrefs.mkdirs()
        einstellungsOrdner.listFiles()?.filter { it.isFile }?.forEach { dauerhaftKopieren(it, File(altPrefs, it.name)) }
        dauerhaftSchreiben(altPrefsFertig, "1")
        stoerung("prefs-kopiert")
        val altDateien = File(alt, "files").apply { mkdirs() }
        val altDb = File(alt, "databases").apply { mkdirs() }
        dateien.listFiles()?.filter { it.name !in bleibt }?.forEach { verschiebe(it, File(altDateien, it.name)); stoerung("auslagern:${it.name}") }
        datenbanken.listFiles()?.forEach { verschiebe(it, File(altDb, it.name)); stoerung("auslagern-db:${it.name}") }
        dauerhaftSchreiben(journal, "einsetzen")
        stoerung("einsetzen")
        dateien.mkdirs(); datenbanken.mkdirs()
        File(neu, "files").listFiles()?.filter { it.name !in bleibt }?.forEach { verschiebe(it, File(dateien, it.name)); stoerung("einsetzen:${it.name}") }
        File(neu, "databases").listFiles()?.forEach { verschiebe(it, File(datenbanken, it.name)); stoerung("einsetzen-db:${it.name}") }
        dauerhaftSchreiben(journal, "einstellungen")
        stoerung("einstellungen")
        einstellungen(File(neu, SicherungsArchiv.EINSTELLUNGEN).takeIf { it.isFile })
        stoerung("vor-abschluss")
        // Erst die Marke weg, dann das Journal (= Abschluss): Danach darf derselbe Zwischenstand nie ein zweites Mal getauscht werden.
        if (!marke.delete() && marke.exists()) throw IOException("Bereit-Marke nicht löschbar")
        if (!journal.delete() && journal.exists()) throw IOException("Journal nicht löschbar")
        stoerung("nach-abschluss")
        alt.deleteRecursively()
        neu.deleteRecursively()
    }

    /** Stellt den Stand vor dem Tausch wieder her. Wiederholbar, auch nach einem Abbruch mitten im Zurückrollen. */
    fun zurueckrollen() {
        val phase = journal.takeIf { it.exists() }?.readText()?.trim() ?: return
        val einstellungenZurueck = phase == "einstellungen" || phase == "zurueck-einstellungen"
        if (phase == "einsetzen" || phase == "einstellungen") {
            // Alles Alte liegt vollständig in alt/: Was jetzt an seinem Platz steht, ist neu und geht weg.
            dateien.listFiles()?.filter { it.name !in bleibt }?.forEach { if (!it.deleteRecursively()) throw IOException("${it.name} nicht löschbar") }
            datenbanken.listFiles()?.forEach { if (!it.deleteRecursively()) throw IOException("${it.name} nicht löschbar") }
            stoerung("zurueck-geleert")
        }
        dauerhaftSchreiben(journal, if (einstellungenZurueck) "zurueck-einstellungen" else "zurueck")
        stoerung("zurueck-start")
        dateien.mkdirs(); datenbanken.mkdirs()
        File(alt, "files").listFiles()?.forEach { a ->
            val ziel = File(dateien, a.name)
            if (ziel.exists()) ziel.deleteRecursively()
            verschiebe(a, ziel); stoerung("zurueck:${a.name}")
        }
        File(alt, "databases").listFiles()?.forEach { a ->
            val ziel = File(datenbanken, a.name)
            if (ziel.exists()) ziel.deleteRecursively()
            verschiebe(a, ziel); stoerung("zurueck-db:${a.name}")
        }
        if (einstellungenZurueck && altPrefsFertig.exists()) {
            val gesichert = altPrefs.listFiles()?.filter { it.isFile }.orEmpty()
            val namen = gesichert.map { it.name }.toSet()
            einstellungsOrdner.listFiles()?.filter { it.isFile && it.name !in namen }?.forEach { it.delete() }
            einstellungsOrdner.mkdirs()
            gesichert.forEach { dauerhaftKopieren(it, File(einstellungsOrdner, it.name)) }
            stoerung("zurueck-einstellungen")
        }
        if (!journal.delete() && journal.exists()) throw IOException("Journal nicht löschbar")
        alt.deleteRecursively()
        neu.deleteRecursively()
    }

    private fun verschiebe(von: File, nach: File) {
        if (!von.renameTo(nach)) throw IOException("${von.name} ließ sich nicht verschieben")
    }

    /** Kopie über eine .teil-Datei mit fsync und Umbenennen: nach einem Absturz entweder ganz alt oder ganz neu. */
    private fun dauerhaftKopieren(von: File, nach: File) {
        val teil = File(nach.path + ".teil")
        FileOutputStream(teil).use { aus -> von.inputStream().use { it.copyTo(aus) }; aus.fd.sync() }
        if (!teil.renameTo(nach)) throw IOException("${nach.name} nicht schreibbar")
    }

    private fun dauerhaftSchreiben(ziel: File, text: String) {
        ziel.parentFile?.mkdirs()
        val teil = File(ziel.path + ".teil")
        FileOutputStream(teil).use { it.write(text.toByteArray(Charsets.UTF_8)); it.fd.sync() }
        if (!teil.renameTo(ziel)) throw IOException("${ziel.name} nicht schreibbar")
    }
}
