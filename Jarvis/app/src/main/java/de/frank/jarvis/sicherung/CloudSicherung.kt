package de.frank.jarvis.sicherung

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import de.frank.jarvis.BuildConfig
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.data.Geraet
import de.frank.jarvis.data.Umzug
import de.frank.jarvis.data.settings.SecureSettings
import de.frank.jarvis.observability.Logbuch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Cloud-Sicherung: Jarvis sichert sein ganzes Wissen als ZIP in einen Google-Drive-Ordner, den Frank einmal wählt
 * (Meine Ablage › Dokumente › Apps Backup › Jarvis, über den Drive-Anbieter des Systems, ohne eigenen Google-Zugang).
 *
 * Im ZIP: alle Dateien unter `files/` (Merkdateien, Langzeitkontext, Gespräche, Tagebuch-Kurzfassungen, Tagesauswertungen,
 * Listen, Ablage, Atem, Lernstände, Funktionen …), eine stimmige Momentaufnahme jeder Datenbank (`VACUUM INTO`, sonst Datei
 * samt -wal/-shm) und alle Einstellungen Wert für Wert. **Nie dabei:** API-Schlüssel, Tokens, Passwörter, Sitzungen und das
 * Konten-Register (Frank trägt sie aus seinem Passwortmanager selbst nach), außerdem Logbuch und Zwischendateien.
 *
 * Automatisch einmal am Tag, nur am Handy (Erstquelle; das Tablet bekommt alles über den Abgleich) und nie im Sprachgespräch.
 * Eine Sicherung gilt erst, wenn sie lokal vollständig geprüft (Prüfliste mit SHA-256 je Eintrag) und aus Drive zurückgelesen
 * ist; erst dann werden alte bereinigt, es bleiben die letzten [BEHALTEN]. Wiederherstellen: ZIP wählen → vollständig prüfen und
 * in einen Zwischenstand auspacken → Neustart → [einspielenBeimStart] tauscht per Journal, bevor irgendetwas die Daten öffnet;
 * Abbruch oder Fehler rollen auf den bisherigen Stand zurück. Kern und Tests: [SicherungsArchiv], [Hochladen], [Einspielung].
 */
object CloudSicherung {
    data class Stand(val ordnerGewaehlt: Boolean, val letzteErfolg: Long, val letzterFehler: String?, val laeuft: Boolean,
                     val letzteName: String? = null, val wiederherstellung: String? = null)

    private const val PREFS = "cloud_sicherung"
    private const val K_ORDNER = "ordner"
    private const val K_ERFOLG = "erfolg_am"
    private const val K_FEHLER = "fehler"
    private const val K_VERSUCH = "versuch_am"
    private const val K_LETZTE = "letzte_name"
    private const val K_OFFEN = "hochladen_offen"
    private const val K_VERWORFEN = "hochladen_verworfen"
    private const val K_WIEDERHERSTELLUNG = "wiederherstellung_ergebnis"
    /** Archivfassung: 1 = ohne Prüfliste (bleibt lesbar), 2 = mit Prüfliste (SHA-256 je Eintrag). */
    private const val FASSUNG = 2
    private const val VORSILBE = "Jarvis-Sicherung-"
    private const val BEHALTEN = 14
    private const val FORMAT = "de.frank.jarvis.cloudsicherung"
    private const val BEREIT = "wiederherstellung-bereit.zip"
    private const val ABSTAND_MS = 23 * 3_600_000L
    private const val NEUVERSUCH_MS = 2 * 3_600_000L
    private const val GESCHEITERT = "wiederherstellung-gescheitert.zip"
    /** Puffer beim Bereitlegen: freier Speicher muss für den ausgepackten Stand plus diese Reserve reichen. */
    private const val RESERVE = 50L * 1_048_576
    private val NAMENSFORM = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")
    @Volatile private var schleife: kotlinx.coroutines.Job? = null

    /** Unter `files/` nie sichern: Protokolle, Modelle, Zugangsdateien und Zwischenstände. */
    private val NIE_DATEIEN = setOf("logbuch", "logs", "parakeet-bpe.vocab", "profileInstalled", "fernsteuerung-token.txt", "victron.json",
        "umzug.json", "umzug-export.json", "zugang.json", "vorlaeufig", "erinnerung-stimme", "stimmproben")
    /** Abgeleitete Ton-Zwischenspeicher: lassen sich jederzeit neu erzeugen. */
    private val NIE_PFADE = listOf("atem/stimme", "atem/frisch")
    private fun ausgelassen(rel: String) = rel.substringBefore('/') in NIE_DATEIEN || NIE_PFADE.any { rel == it || rel.startsWith("$it/") }
    private val NEBENDATEI = listOf(".teil", ".tmp", ".neu", ".new")

    /** Einstellungsspeicher, die nie mitgehen: Konten-Register und verschlüsselte Geheimnis-Speicher anderer Bereiche. */
    private val NIE_SPEICHER = setOf("jarvis_konten", "jarvis_suno", "bio_encrypted_secrets", "codex_oauth", "staubsauger_cloud", PREFS,
        "WebViewChromiumPrefs", "AwOriginVisitLoggerPrefs", "android.app.ActivityThread.IDS")
    private val VERSCHLUESSELT = listOf(Einstellungen.NAME, SecureSettings.STORE_NAME)

    /** Schlüsselnamen, die nach Zugangsdaten aussehen: nie in die Cloud. */
    private val GEHEIM = Regex("api_key|_key$|_key_|token|secret|geheimnis|schluessel(?!_wahl)|passwort|password|sitzung|session|cookie|auffrischung|refresh|client_id|oauth|zugang|credential|auth_")
    private fun geheim(k: String) = k in Einstellungen.GEHEIM || (k != "tokenlimit" && GEHEIM.containsMatchIn(k.lowercase()))

    private val sperre = Mutex()
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _stand = MutableStateFlow(Stand(false, 0L, null, false))
    val stand: StateFlow<Stand> = _stand

    private fun prefs(c: Context): SharedPreferences = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun aktualisiere(c: Context) {
        val p = prefs(c)
        _stand.value = Stand(p.getString(K_ORDNER, null) != null, p.getLong(K_ERFOLG, 0L), p.getString(K_FEHLER, null), sperre.isLocked,
            p.getString(K_LETZTE, null), p.getString(K_WIEDERHERSTELLUNG, null))
    }

    /** Merkt den in Drive gewählten Ordner dauerhaft (Freigabe überlebt Neustarts). */
    fun ordnerSetzen(c: Context, uri: Uri): Boolean = runCatching {
        val rechte = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        c.contentResolver.takePersistableUriPermission(uri, rechte)
        // Die Freigabe des bisherigen Ordners zurückgeben: Android begrenzt die dauerhaften Freigaben je App.
        prefs(c).getString(K_ORDNER, null)?.let(Uri::parse)?.takeIf { it != uri }?.let { alt -> runCatching { c.contentResolver.releasePersistableUriPermission(alt, rechte) } }
        prefs(c).edit().putString(K_ORDNER, uri.toString()).commit()
    }.getOrDefault(false).also { aktualisiere(c) }

    /** Hintergrund: prüft alle 30 Minuten, ob die tägliche Sicherung fällig ist. Nur am Handy. */
    fun starte(c: Context) {
        val app = c.applicationContext
        aktualisiere(app)
        if (Geraet.istTablet || schleife?.isActive == true) return
        schleife = bereich.launch {
            delay(5 * 60_000L)
            while (true) {
                runCatching { if (faellig(app)) sichere(app, "täglich") }
                delay(30 * 60_000L)
            }
        }
    }

    private fun faellig(c: Context): Boolean {
        val p = prefs(c)
        if (p.getString(K_ORDNER, null) == null || de.frank.jarvis.speech.GespraechsFokus.sprachmodus) return false
        // Ohne nutzbares Internet nicht packen und nicht versuchen (kein verbrauchter Versuch); die nächste Runde mit Netz sichert.
        if (!de.frank.jarvis.observability.Netzlage.nutzbar(c)) return false
        val jetzt = System.currentTimeMillis()
        return jetzt - p.getLong(K_ERFOLG, 0L) > ABSTAND_MS && jetzt - p.getLong(K_VERSUCH, 0L) > NEUVERSUCH_MS
    }

    /** Für den Knopf „Jetzt sichern“. */
    fun jetzt(c: Context, fertig: (String) -> Unit) {
        val app = c.applicationContext
        bereich.launch { fertig(sichere(app, "von Hand")) }
    }

    /**
     * Erstellt die Sicherung und legt sie in den Drive-Ordner. Rückgabe: Meldung für Frank.
     *
     * Ablauf nach M1.1: Archiv mit Prüfliste packen → lokal vollständig prüfen → hochladen → aus Drive zurücklesen und mit
     * SHA-256 vergleichen → erst dann als Erfolg stempeln und alte Sicherungen bereinigen. Scheitert ein Schritt, bleibt jede
     * vorhandene Sicherung erhalten, die neue Datei wird entfernt und der Grund steht in der Karte.
     */
    suspend fun sichere(c: Context, anlass: String): String {
        if (!sperre.tryLock()) return "Eine Sicherung läuft schon."
        // Hintergrund-Priorität: Packen, Prüfen und Zurücklesen dürfen die Sprachkette nicht ausbremsen.
        val tid = android.os.Process.myTid()
        val prioVorher = runCatching { android.os.Process.getThreadPriority(tid) }.getOrDefault(0)
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
        try {
            aktualisiere(c)
            val p = prefs(c)
            p.edit().putLong(K_VERSUCH, System.currentTimeMillis()).commit()
            val ordnerUri = p.getString(K_ORDNER, null)?.let(Uri::parse) ?: return "Wähle zuerst den Ordner in Google Drive."
            val zip = File(c.cacheDir, "cloud-sicherung.zip")
            return try {
                val ordner = SafOrdner(c, ordnerUri)
                val merker = PrefsMerker(p)
                Hochladen.liegengebliebenVerwerfen(merker)
                // Die Liste VOR dem Hochladen: Nur aus ihr wird später bereinigt, nie die neue Datei.
                val vorher = runCatching { ordner.liste() }.onFailure { Logbuch.fehler("Cloud-Sicherung: Ordner auflisten", it) }.getOrNull()
                val anzahl = packe(c, zip)
                val bericht = SicherungsArchiv.pruefe(zip)
                check(bericht.mitPruefliste) { "Die frische Sicherung hat keine Prüfliste." }
                val name = VORSILBE + ZonedDateTime.now().format(NAMENSFORM) + ".zip"
                val neueId = Hochladen.hochladenUndPruefen(ordner, zip, name, merker)
                val mb = "%.1f".format(zip.length() / 1_048_576.0)
                p.edit().putLong(K_ERFOLG, System.currentTimeMillis()).putString(K_LETZTE, name).remove(K_FEHLER).commit()
                if (vorher != null) runCatching { Hochladen.aufraeumen(ordner, vorher, BEHALTEN, merker, neueId, ::istSicherung) }
                    .onFailure { Logbuch.fehler("Cloud-Sicherung: alte Sicherungen löschen", it) }
                Logbuch.system("Cloud-Sicherung", "$anlass: $name, $anzahl Dateien, $mb MB, über den Drive-Anbieter zurückgelesen und geprüft")
                "Gesichert und geprüft: $name ($anzahl Dateien, $mb MB)."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val text = e.message ?: e.javaClass.simpleName
                p.edit().putString(K_FEHLER, text).commit()
                Logbuch.fehler("Cloud-Sicherung", e, anlass)
                "Sicherung fehlgeschlagen: ${text.trimEnd('.')}." + if (p.getLong(K_ERFOLG, 0L) > 0L) " Die vorhandenen Sicherungen bleiben erhalten." else ""
            } finally {
                zip.delete()
            }
        } finally {
            runCatching { android.os.Process.setThreadPriority(prioVorher) }
            sperre.unlock()
            aktualisiere(c)
        }
    }

    private fun istSicherung(name: String) = name.startsWith(VORSILBE) && name.endsWith(".zip")

    /** Der gewählte Drive-Ordner über den Dokumenten-Anbieter des Systems. */
    private class SafOrdner(private val c: Context, private val baum: Uri) : Ablageordner {
        private val cr get() = c.contentResolver
        private fun dok(id: String) = DocumentsContract.buildDocumentUriUsingTree(baum, id)
        override fun liste(): List<Ablageordner.Datei> {
            val kinder = DocumentsContract.buildChildDocumentsUriUsingTree(baum, DocumentsContract.getTreeDocumentId(baum))
            val l = mutableListOf<Ablageordner.Datei>()
            cr.query(kinder, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                while (it.moveToNext()) l += Ablageordner.Datei(it.getString(0), it.getString(1).orEmpty())
            } ?: error("Der Drive-Ordner ließ sich nicht lesen. Ordner neu wählen?")
            return l
        }
        override fun anlegen(name: String): String {
            val ordnerDok = DocumentsContract.buildDocumentUriUsingTree(baum, DocumentsContract.getTreeDocumentId(baum))
            val uri = DocumentsContract.createDocument(cr, ordnerDok, "application/zip", name)
                ?: throw SicherungsFehler("Im Drive-Ordner ließ sich keine Datei anlegen. Ordner neu wählen?")
            return DocumentsContract.getDocumentId(uri)
        }
        override fun schreibe(id: String, quelle: File) {
            cr.openOutputStream(dok(id), "w")?.use { aus -> FileInputStream(quelle).use { it.copyTo(aus, 256 * 1024) } }
                ?: throw SicherungsFehler("Die Datei in Drive ließ sich nicht öffnen.")
        }
        override fun oeffne(id: String) = cr.openInputStream(dok(id)) ?: throw SicherungsFehler("Die Datei in Drive ließ sich nicht zurücklesen.")
        override fun groesse(id: String): Long? = runCatching {
            cr.query(dok(id), arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
        }.getOrNull()
        override fun loesche(id: String) = runCatching { DocumentsContract.deleteDocument(cr, dok(id)) }.getOrDefault(false)
    }

    /** Hochlade-Merker dauerhaft (commit), damit ein abgebrochener Lauf beim nächsten erkannt wird. */
    private class PrefsMerker(private val p: SharedPreferences) : Hochlademerker {
        private fun ein(t: String) = t.split('\n', limit = 2).let { Ablageordner.Datei(it[0], it.getOrElse(1) { "" }) }
        private fun aus(d: Ablageordner.Datei) = d.id + "\n" + d.name
        override var offen: Ablageordner.Datei?
            get() = p.getString(K_OFFEN, null)?.let(::ein)
            set(v) { p.edit().apply { if (v == null) remove(K_OFFEN) else putString(K_OFFEN, aus(v)) }.commit() }
        override var verworfen: Set<Ablageordner.Datei>
            get() = p.getStringSet(K_VERWORFEN, emptySet()).orEmpty().map(::ein).toSet()
            set(v) { p.edit().putStringSet(K_VERWORFEN, v.map(::aus).toSet()).commit() }
    }

    // ------------------------------------------------------------------ Packen

    private fun packe(c: Context, zip: File): Int {
        var anzahl = 0
        SicherungsArchiv.Schreiber(zip.outputStream()).use { z ->
            // Verschwindet eine Datei vor dem Öffnen, fehlt sie eben; bricht das Lesen mittendrin ab, scheitert die Sicherung.
            fun datei(name: String, f: File) {
                if (z.datei(name, f)) anzahl++
                else if (f.exists()) throw SicherungsFehler("${f.name} ist vorhanden, aber nicht lesbar.")
            }
            fun text(name: String, inhalt: String) = z.text(name, inhalt)

            // 0. Kopf zuerst: Die Prüfung vor dem Wiederherstellen muss dann nicht das ganze Archiv entpacken.
            text(SicherungsArchiv.KOPF, JSONObject().put("format", FORMAT).put("version", FASSUNG).put("app", BuildConfig.VERSION_NAME)
                .put("erstellt", ZonedDateTime.now().toString()).put("geraet", Geraet.kennung)
                .put("hinweis", "API-Schlüssel, Tokens, Passwörter und Sitzungen sind bewusst nicht enthalten. pruefung.txt: SHA-256 und Größe je Eintrag.").toString(2))

            // 1. Alle Dateien unter files/
            val basis = c.filesDir
            basis.walkTopDown().onEnter { it == basis || !ausgelassen(it.relativeTo(basis).invariantSeparatorsPath) }.forEach { f ->
                if (!f.isFile) return@forEach
                val rel = f.relativeTo(basis).invariantSeparatorsPath
                if (ausgelassen(rel) || NEBENDATEI.any { rel.endsWith(it) }) return@forEach
                datei("files/$rel", f)
            }

            // 2. Datenbanken als stimmige Momentaufnahme
            val dbOrdner = c.getDatabasePath("x").parentFile
            dbOrdner?.listFiles()?.filter { it.isFile && it.name.endsWith(".db") }?.forEach { db ->
                val kopie = File(c.cacheDir, "sicherung-${db.name}")
                kopie.delete()
                val ok = runCatching {
                    SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READONLY).use { it.execSQL("VACUUM INTO ?", arrayOf(kopie.path)) }
                    kopie.length() > 0
                }.getOrDefault(false)
                if (ok) datei("databases/${db.name}", kopie)
                else listOf("", "-wal", "-shm").map { File(db.path + it) }.filter { it.exists() }.forEach { datei("databases/${it.name}", it) }
                kopie.delete()
            }

            // 3. Einstellungen Wert für Wert, ohne Zugangsdaten
            val einstellungen = JSONObject()
            // Ein gestörter Keystore darf die Sicherung von Dateien und Datenbanken nicht verhindern.
            for (name in VERSCHLUESSELT) runCatching { einstellungen.put(name, werte(Umzug.speicher(c, name)) { k -> Umzug.zieht(k) && !geheim(k) }) }
                .onFailure { Logbuch.fehler("Cloud-Sicherung: Einstellungen $name", null, it.javaClass.simpleName) }
            File(c.applicationInfo.dataDir, "shared_prefs").listFiles()?.map { it.name.removeSuffix(".xml") }
                ?.filter { it !in NIE_SPEICHER && it !in VERSCHLUESSELT && !it.startsWith("jarvis_konten") }?.forEach { name ->
                    val sp = c.getSharedPreferences(name, Context.MODE_PRIVATE)
                    // Mit Schlüsselbund = verschlüsselter Speicher eines anderen Bereichs: nicht lesbar und nicht übertragbar.
                    if (sp.all.keys.any { it.startsWith("__androidx_security_crypto") }) return@forEach
                    einstellungen.put(name, werte(sp) { k -> !geheim(k) })
                }
            text(SicherungsArchiv.EINSTELLUNGEN, einstellungen.toString())
            z.abschliessen()
        }
        return anzahl
    }

    private fun werte(sp: SharedPreferences, nimm: (String) -> Boolean): JSONObject {
        val o = JSONObject()
        for ((k, v) in sp.all) {
            if (v == null || !nimm(k)) continue
            val e = when (v) {
                is String -> JSONObject().put("t", "s").put("v", v)
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toString())
                is Set<*> -> JSONObject().put("t", "m").put("v", JSONArray(v.map { it.toString() }))
                else -> null
            } ?: continue
            o.put(k, e)
        }
        return o
    }

    // ------------------------------------------------------------------ Wiederherstellen

    private fun einspielung(c: Context) = Einspielung(
        dateien = c.filesDir,
        datenbanken = c.getDatabasePath("x").parentFile!!,
        einstellungsOrdner = File(c.applicationInfo.dataDir, "shared_prefs"),
        arbeit = c.noBackupFilesDir,
        // Gerätelokales, das nie in der Sicherung steht (Zugänge, Modelle, Logbuch), bleibt beim Tausch an seinem Platz.
        // Der Umzug nicht: Er wird beim Einspielen neu geschrieben und muss beim Zurückrollen mit verschwinden.
        bleibt = NIE_DATEIEN - setOf("umzug.json", "umzug-export.json"),
    )

    /**
     * Prüft die gewählte Sicherung vollständig, packt sie in einen Zwischenstand aus und legt diesen zum Einspielen beim nächsten
     * Start bereit. Bis dahin bleibt der jetzige Stand unberührt; scheitert ein Schritt, ändert sich gar nichts. Danach Neustart.
     */
    fun wiederherstellenVorbereiten(c: Context, quelle: Uri, fertig: (String) -> Unit) {
        val app = c.applicationContext
        bereich.launch {
            // Keine Sicherung gleichzeitig: Sie würde den Stand lesen, der gleich ersetzt wird.
            sperre.lock()
            var neustart = false
            try {
                val zip = File(app.cacheDir, "wiederherstellung.zip")
                val meldung = runCatching {
                    app.contentResolver.openInputStream(quelle)?.use { ein -> zip.outputStream().use { ein.copyTo(it) } } ?: error("Datei nicht lesbar")
                    "Sicherung vom ${bereitlegen(app, zip)} ist geprüft und wird eingespielt, Jarvis startet neu …"
                }.getOrElse {
                    einspielung(app).verwerfen()
                    "Wiederherstellen nicht möglich, dein jetziger Stand bleibt unverändert: ${it.message ?: it.javaClass.simpleName}"
                }
                zip.delete()
                runCatching { fertig(meldung) }
                neustart = einspielung(app).bereit()
            } finally {
                if (!neustart) { sperre.unlock(); aktualisiere(app) }
            }
            if (!neustart) return@launch
            delay(2_500)
            Logbuch.system("Cloud-Sicherung", "Wiederherstellung geprüft und bereitgelegt, Neustart")
            neuStarten(app)
        }
    }

    private fun neuStarten(app: Context) {
        Logbuch.leeren()
        app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
            runCatching { app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
        }
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** Vollprüfung, Kopf- und Einstellungsprüfung, Platzprüfung, Auspacken mit Abgleich. Rückgabe: Datum der Sicherung. */
    private fun bereitlegen(c: Context, zip: File): String {
        val e = einspielung(c)
        e.verwerfen()
        val bericht = SicherungsArchiv.pruefe(zip)
        val kopf = runCatching { JSONObject(bericht.kopf) }.getOrNull()
        if (kopf?.optString("format") != FORMAT) throw SicherungsFehler("Das ist keine Jarvis-Sicherung.")
        val fassung = kopf.optInt("version", 1)
        if (fassung > FASSUNG) throw SicherungsFehler("Diese Sicherung stammt aus einer neueren Jarvis-Fassung. Aktualisiere zuerst Jarvis.")
        if (fassung >= 2 && !bericht.mitPruefliste) throw SicherungsFehler("In der Sicherung fehlt die Prüfliste; sie ist unvollständig.")
        val frei = c.noBackupFilesDir.usableSpace
        if (frei < bericht.unverpackt + RESERVE) {
            throw SicherungsFehler("Zu wenig freier Speicher: nötig ${bericht.unverpackt / 1_048_576 + RESERVE / 1_048_576} MB, frei ${frei / 1_048_576} MB.")
        }
        SicherungsArchiv.entpacke(zip, e.neu, bericht)
        // Die Einstellungen schon jetzt vollständig lesen: Beim Einspielen darf nur noch Schreiben scheitern können.
        File(e.neu, SicherungsArchiv.EINSTELLUNGEN).takeIf { it.isFile }?.let { f ->
            val alle = runCatching { JSONObject(f.readText()) }.getOrElse { throw SicherungsFehler("Die Einstellungen in der Sicherung sind beschädigt.") }
            for (name in alle.keys()) if (alle.optJSONObject(name) == null) throw SicherungsFehler("Die Einstellungen in der Sicherung sind beschädigt.")
        }
        val vom = runCatching { ZonedDateTime.parse(kopf.optString("erstellt")).format(DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm 'Uhr'")) }.getOrDefault("unbekannt")
        e.alsBereitMarkieren(vom)
        return vom
    }

    /**
     * Ganz am Anfang von [de.frank.jarvis.JarvisApplication.onCreate], bevor Einstellungen, Datenbanken oder Gedächtnis
     * geöffnet sind: tauscht einen geprüften Zwischenstand per Journal ein oder rollt eine unterbrochene Wiederherstellung
     * zurück (siehe [Einspielung]). Die verschlüsselten Einstellungen gehen danach über [Umzug.uebernimm] (files/umzug.json).
     */
    fun einspielenBeimStart(c: Context) {
        // Eine von einer älteren Fassung bereitgelegte ZIP: im Hintergrund vollständig prüfen und auspacken (nicht auf dem
        // Hauptfaden), eingespielt wird sie dann beim nächsten Start wie üblich.
        val altBereit = File(c.noBackupFilesDir, BEREIT)
        if (altBereit.exists()) {
            bereich.launch {
                sperre.lock()
                try {
                    val vom = bereitlegen(c, altBereit)
                    ergebnisMerken(c, "Sicherung vom $vom ist geprüft und wird beim nächsten Start von Jarvis eingespielt.")
                } catch (e: Exception) {
                    einspielung(c).verwerfen()
                    ergebnisMerken(c, "Wiederherstellung abgelehnt, dein bisheriger Stand ist unverändert: ${e.message}")
                    Logbuch.fehler("Cloud-Sicherung: Wiederherstellen", e, "Sicherung liegt unter no_backup/$GESCHEITERT")
                    File(c.noBackupFilesDir, GESCHEITERT).delete()
                    altBereit.renameTo(File(c.noBackupFilesDir, GESCHEITERT))
                } finally {
                    altBereit.delete()
                    sperre.unlock()
                    aktualisiere(c)
                }
            }
            return
        }
        val e = einspielung(c)
        val vom = runCatching { File(e.neu, "bereit").takeIf { it.isFile }?.readText() }.getOrNull()
        // Vor dem Tausch zählen: danach sind die Dateien aus dem Zwischenstand schon an ihrem Platz.
        val dateien = if (e.bereit()) File(e.neu, "files").walkTopDown().count { it.isFile } + (File(e.neu, "databases").listFiles()?.size ?: 0) else 0
        val ergebnis = e.beimStart { datei -> datei?.let { einstellungenSchreiben(c, JSONObject(it.readText())) } }
        when (ergebnis.ausgang) {
            Einspielung.Ausgang.NICHTS -> Unit
            Einspielung.Ausgang.EINGESPIELT -> {
                ergebnisMerken(c, "Sicherung vom ${vom ?: "unbekannt"} eingespielt. API-Schlüssel und Zugänge bitte neu eintragen.")
                Logbuch.system("Cloud-Sicherung", "Wiederhergestellt: $dateien Dateien. API-Schlüssel und Zugänge bitte neu eintragen.")
            }
            Einspielung.Ausgang.ZURUECKGEROLLT -> {
                ergebnisMerken(c, "Wiederherstellung abgebrochen, der bisherige Stand ist vollständig erhalten: ${ergebnis.fehler?.message ?: "unbekannter Fehler"}")
                Logbuch.fehler("Cloud-Sicherung: Wiederherstellen zurückgerollt", ergebnis.fehler)
                // Einstellungen dieses Vorgangs liegen schon im Speicher: neu starten, damit nur der zurückgeholte Stand gilt.
                if (ergebnis.neustartNoetig) neuStarten(c)
            }
            Einspielung.Ausgang.UNKLAR -> {
                // Halb getauschter Stand: Jarvis darf so nicht weiterlaufen (Dienst, Abgleich und Datenbanken würden ihn
                // benutzen). Beenden; der nächste Start versucht das Zurückrollen erneut, das Journal bleibt dafür liegen.
                ergebnisMerken(c, "Wiederherstellung unterbrochen, das Zurückholen des alten Stands wird beim nächsten Start erneut versucht: ${ergebnis.fehler?.message}")
                Logbuch.fehler("Cloud-Sicherung: Zurückrollen gescheitert", ergebnis.fehler)
                Logbuch.leeren()
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    private fun ergebnisMerken(c: Context, text: String) {
        prefs(c).edit().putString(K_WIEDERHERSTELLUNG, text).commit()
    }

    /** Verschlüsselte Speicher über den Umzug (Wert für Wert in den Keystore dieses Geräts), die übrigen direkt. */
    private fun einstellungenSchreiben(c: Context, alle: JSONObject) {
        val umzug = JSONObject()
        for (name in alle.keys()) {
            val werte = alle.optJSONObject(name) ?: continue
            if (name in VERSCHLUESSELT) { umzug.put(name, werte); continue }
            if (name in NIE_SPEICHER) continue
            val ed = c.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            for (k in werte.keys()) {
                val w = werte.optJSONObject(k) ?: continue
                when (w.optString("t")) {
                    "s" -> ed.putString(k, w.optString("v"))
                    "b" -> ed.putBoolean(k, w.optBoolean("v"))
                    "i" -> ed.putInt(k, w.optInt("v"))
                    "l" -> ed.putLong(k, w.optLong("v"))
                    "f" -> w.optString("v").toFloatOrNull()?.let { ed.putFloat(k, it) }
                    "m" -> w.optJSONArray("v")?.let { a -> ed.putStringSet(k, (0 until a.length()).map { a.optString(it) }.toSet()) }
                }
            }
            check(ed.commit()) { "Einstellungen $name ließen sich nicht schreiben" }
        }
        File(c.filesDir, "umzug.json").writeText(umzug.toString())
    }
}
