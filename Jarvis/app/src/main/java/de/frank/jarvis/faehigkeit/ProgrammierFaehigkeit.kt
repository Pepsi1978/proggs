package de.frank.jarvis.faehigkeit

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import de.frank.jarvis.R
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.data.Gespraeche
import de.frank.jarvis.dienst.JarvisDienst
import de.frank.jarvis.observability.Logbuch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Programmieraufträge an Franks Apps: Jarvis formuliert den Auftrag und gibt ihn an ein Programmier-Ziel ab, das im
 * Repo programmiert und die App über UpdateStation ausliefert. Jarvis selbst ändert nie Code (siehe [RepoFaehigkeit]).
 *
 * Zwei Ziele, in dieser Reihenfolge: Franks PC (Claude Code mit Remote Control, schnell, Installation per WLAN-adb),
 * solange dort die PC-Brücke läuft (Jarvis/werkzeuge/pc-bruecke), sonst die Claude-Code-Routine in der Cloud.
 * Beides läuft über Franks Claude-Abo, nicht über bezahlte API-Aufrufe.
 *
 * Fortschritt: Jeder Auftrag bekommt eine Nummer. Am PC melden Hooks der Sitzung (Jarvis/werkzeuge/pc-bruecke/jarvis_hook.py)
 * Schritte und Rückfragen über den Relay ([meldungVomServer]); die Cloud-Sitzung meldet über programmier_fortschritt.
 * Jarvis hält alles im [Auftragsbuch], zeigt je Auftrag eine mitwachsende Benachrichtigung und schreibt jede Meldung in
 * das Jarvis-Gespräch, aus dem der Auftrag kam ([ProgrammierChat]). Rückfragen beantwortet Frank dort per Knopf oder
 * Sprache ([beantworte]); die Antwort geht über den Relay an den wartenden Hook zurück.
 *
 * Anmeldung: Rechner erreichbar (Brücke fragt ab), Claude Code angemeldet und Auftrag aktiv sind getrennte Zustände. Die
 * Brücke meldet den lokalen Anmeldestand (`claude auth status`, nur „Anmeldedaten liegen vor“), die Sitzungen beweisen ihn:
 * Ein „Login expired“ meldet der Hook als Stand [STAND_ANMELDUNG] (Auftrag gesperrt, Benachrichtigung), jede spätere Arbeit
 * hebt die Sperre auf. Eine abgemeldete Brücke startet keine Sitzung; der Auftrag geht dann nicht ungefragt in die Cloud.
 *
 * Am PC oder Mac direkt gestartete Sitzungen (nicht über Jarvis) melden mit dem Feld „lokal“ ([lokaleSitzung]): eigener
 * Eintrag mit fester Nummer aus der session_id, eigenes Gespräch „Gestartet auf dem PC“, lila Anzeige. Löschen des Gesprächs
 * entfernt sie nur aus Jarvis ([lokaleEntfernen]).
 */
/** Was das Auftragsbuch über die Programmieraufträge eines Gesprächs weiß: App, Stand (laeuft, frage, fertig, fehler), letztes Lebenszeichen, Inhalt. */
data class AuftragsLage(val app: String, val stand: String, val aktiv: Long, val inhalt: String)

/** Ein Rechner mit PrusaSlicer, der gerade online ist: Kennung (mac, windows, power) und sein Name für Frank. */
data class DruckRechner(val kennung: String, val titel: String)

/** Rechner, die einen Auftrag an den CAD Skill gerade annehmen, und die Kennung des Rechners der bisherigen Sitzung ([heimat], leer = unbekannt). */
data class DruckLage(val da: List<DruckRechner>, val heimat: String) {
    /** Liegt die bisherige Sitzung nicht auf [ziel]? Dann geht eine Ergänzung dort als neue Sitzung los; das Projekt kommt vom Server. */
    fun neueSitzung(ziel: String): Boolean = if (heimat.isEmpty()) da.size > 1 else heimat != ziel

    /** Liegt das Projekt von [e] nur auf dem bisherigen Rechner (noch nicht auf dem Server)? Dann fände eine Sitzung auf [ziel] es nicht. */
    fun projektFehlt(e: de.frank.jarvis.cad.Entwurf, ziel: String): Boolean =
        (e.modell != null || e.projektOrdner.isNotBlank()) && e.artefakt.isEmpty() && heimat.isNotEmpty() && heimat != ziel

    val heimatTitel: String get() = de.frank.jarvis.data.RECHNER_NAMEN[heimat] ?: heimat
}

class ProgrammierFaehigkeit(private val context: Context) : Faehigkeit {
    private val baubereich = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private val helferFragen = java.util.concurrent.ConcurrentHashMap<String, String>()
    override val id = "programmieren"
    override val name = "Programmieren"
    override val beschreibung = "Programmieraufträge an Franks Apps an Claude Code übergeben; die fertige App kommt über UpdateStation aufs Handy."
    override val hinweise =
        "Wechsel zwischen Gesprächen (Sessions) erledigt die App selbst: „Öffne eine neue Session“, „Gehe in die letzte Session zurück“, " +
            "„Gehe in die Whoop-Session zurück“, „Geh in die andere Programmier-Session“, „Ich möchte in die andere Programmier-Session“. Erreicht dich so ein Wunsch trotzdem, ist das nie ein Programmierauftrag: Starte nichts und bitte Frank, " +
            "den Wechsel genau so zu sagen. " +
            "Fragt Frank, ob sein PC, sein Mac (Rechner, Computer) an oder erreichbar ist oder wohin ein Programmierauftrag gehen würde, rufe pc_status auf. " +
            "Fragt er, wie weit ein Programmierauftrag ist, was die Cloud-Sitzung gerade macht oder ob sie fertig ist, rufe programmierauftraege auf. " +
            "Steht im Gespräch eine offene Rückfrage einer Programmier-Sitzung (❓ mit frage_id und Optionen) und Frank antwortet darauf, gib die Antwort mit " +
            "programmier_antwort weiter: ordne sie der passenden Option zu (genau deren label), sonst gib Franks Worte als Freitext weiter. " +
            "GESPRÄCH MIT DEM PROGRAMMIERER: Spricht Frank den Programmierer der geöffneten Programmier-Session an („Frag doch mal den Programmierer, wie der Stand ist“, " +
            "„frag ihn …“, „sag ihm, er soll …“, „er soll noch …“), nimm programmierer_sprechen (art=frage bzw. wunsch); Ziel ist automatisch die geöffnete Session, " +
            "ein ausdrückliches „Nachtrag“ braucht es dafür nicht. Sag vorher kurz, dass du fragst bzw. es weitergibst, und gib die Antwort danach wieder. " +
            "Läuft im geöffneten Gespräch keine Session, frag Frank, statt eine zu wählen oder neu zu starten. " +
            "NACHTRÄGE: programmier_nachtrag, wenn Frank einen Nachtrag in eine bestehende Sitzung ansagt („Schick einen Nachtrag " +
            "in die gleiche Session“, „sag dem Programmierer noch …“) oder deinem Vorschlag dazu zustimmt; gib die gemeinte Sitzung als auftrag_id mit (bei mehreren Sitzungen je einen Aufruf). " +
            "Frank muss die Nummer nicht selbst nennen. Ist unklar, ob Frank einen neuen Auftrag oder einen Nachtrag will oder welche Sitzung er meint, frag kurz. Ohne Nachtragswunsch ist ein Programmierwunsch ein neuer Auftrag (außer Frank spricht den Programmierer der geöffneten Session direkt an, siehe oben). " +
            "Bevor du für Jarvis selbst eine neue Funktion vorschlägst oder beauftragst, prüfe mit funktionen_lesen, ob es sie schon gibt. " +
            "Sagt Frank „programmiere“, „bau in App … ein“, „ändere in … dass …“ oder „mach in … einen Knopf/Filter/…“, rufst du programmieren auf, " +
            "und zwar sofort: Frag Frank vorher nie um Erlaubnis oder Bestätigung und lies ihm den Auftrag nicht zur Freigabe vor (Franks Regel vom 19.12.2026, wie bei Nachträgen). " +
            "Nennt Frank dabei ein Modell (etwa „GPT-6.3 Astra“, „Kimi K3“), einen Effort, ein Profil, einen Modus oder ein CLI (Claude Code, Codex, OpenCode, Kimi CLI, Antigravity), " +
            "gib genau das in modell, effort, profil, modus und cli mit und lass Fehlendes weg; Jarvis prüft es gegen OpenLauncher und fragt bei Unklarem zurück. " +
            "Den Auftrag schreibst du nach den Regeln am Feld auftrag. Frag nie nach der App: Nennt Frank keine (etwa bei einem Test), lass app weg; der Auftrag geht so an den Programmierer. " +
            "Frag nie selbst nach dem Modell: Nennt Frank keins, lass modell weg. In der Jarvis-App zeigt Jarvis dann die Modellkarte; über das Plugin (Claude, ChatGPT) startet Jarvis sofort mit dem neuesten Claude Opus (Franks Regel vom 19.12.2026). Nennt Frank ausdrücklich ein Modell, gilt seines. " +
            "Hast du selbst die Übergabe an den Programmierer vorgeschlagen und Frank stimmt zu, setze vorschlag=true: Dann startet Jarvis mit dem neuesten Claude Opus und den Standardvorgaben. Programmiere nie selbst im Gespräch."

    private val app = context.applicationContext
    private val e get() = Einstellungen.get(app)

    // Offene Auswahlkarten von vor einem Neustart (Update aus einer parallelen Sitzung) gelten weiter.
    init { wahlenLaden(app) }

    /** In dieser Reihenfolge versucht; das erste bereite Ziel bekommt den Auftrag. */
    private val ziele: List<ProgrammierZiel> by lazy { listOf(PcBruecke(), CloudRoutine()) }
    /** Sol 6.2 ohne Windows-PC: Codex Cloud mit Franks ChatGPT-Konto (nur für modell=sol, nie automatisch). */
    private val codex by lazy { CodexCloud() }

    override fun stoerung(): String? = if (ziele.none { it.bereit() }) ziele.last().fehlt() else null

    /**
     * Zustand beider Wege in einem Absatz: ob die PC-Brücke gerade abfragt (dann gehen Aufträge an den PC) und ob die
     * Cloud-Routine eingerichtet ist. Steht auch in jarvis_status.
     */
    suspend fun zustand(): String = withContext(Dispatchers.IO) {
        // Parallel zur Server-Abfrage: Die Brücken melden sich übers Internet beim Server, das sagt nichts über den Tunnel.
        // 07.11.2026: Windows-PC „erreichbar“, aber sein WireGuard-Tunnel war tot, die Fernwartung sah nur den Server.
        val tunnel = async { tunnelZustand() }
        val pc = if (e.serverToken.isBlank()) "PC: unbekannt, Jarvis ist nicht mit seinem Server verbunden." else runCatching {
            STATUS_HTTP.newCall(pcAnfrage()).execute().use { antwort ->
                if (!antwort.isSuccessful) return@use "PC: unbekannt, der Jarvis-Server antwortet mit HTTP ${antwort.code}."
                val daten = JSONObject(antwort.body?.string().orEmpty())
                merkeFaehigkeiten(daten)
                val rechner = daten.optString("rechner").ifEmpty { "Franks PC" }
                val alle = daten.optJSONArray("rechner_alle")
                // Fehlt naechster (alter Relay), sagt der eigene Text, wohin es ginge; leer oder null heißt beim neuen Relay: in die Cloud.
                val relayNaechster = if (!daten.has("naechster")) null else if (daten.isNull("naechster")) "" else daten.optString("naechster")
                if (alle != null) return@use rechnerZustand(alle, daten.optBoolean("pc"), rechner, relayNaechster)
                val vor = if (daten.isNull("zuletzt_vor_s")) -1 else daten.optInt("zuletzt_vor_s", -1)
                if (daten.optBoolean("pc")) "PC: $rechner ist an und erreichbar (letzte Meldung vor $vor Sekunden). Programmieraufträge gehen an den PC."
                else "PC: nicht erreichbar" + (if (vor >= 0) " (letzte Meldung von $rechner vor ${zeitspanne(vor)})" else "") +
                    ". Entweder ist der PC aus, im Standby oder die PC-Brücke läuft nicht. Programmieraufträge gehen in die Cloud."
            }
        }.getOrElse { "PC: unbekannt, der Jarvis-Server ist nicht erreichbar (${it.message ?: it.javaClass.simpleName})." }
        val cloud = if (e.routineUrl.startsWith("https://") && e.routineToken.isNotBlank()) "Cloud: eingerichtet (Claude-Code-Routine mit Token)."
            else "Cloud: nicht eingerichtet, der Token fehlt (Einstellungen → Konten → Programmieren in der Cloud)."
        val sol = if (codex.bereit()) "Sol 6.2 ohne Windows-PC: am Power-PC oder Mac, wenn einer an ist (Codex CLI oder OpenCode), sonst Codex Cloud über das ChatGPT-Konto (Umgebung „${e.repoName.substringAfterLast('/')}“ aus der Codex-App)."
            else "Sol 6.2 ohne Windows-PC: nicht möglich, Jarvis ist nicht mit dem ChatGPT-Konto verbunden."
        "$pc ${tunnel.await()} $cloud $sol"
    }

    /**
     * Lebt der WireGuard-Tunnel zu jedem Rechner? Nimmt die Prüfung des Fernwartungs-Symbols (RechnerStatus, zwischengespeichert,
     * nie doppelt) und wartet höchstens 2,5 s: jarvis_status gibt dem ganzen Programmier-Teil nur 5 s.
     */
    private suspend fun tunnelZustand(): String {
        val lage = try { de.frank.jarvis.fernsteuerung.RechnerStatus.lage(2_500) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { return "Tunnel: Prüfung gescheitert (${e.message ?: e.javaClass.simpleName})." }
            ?: return "Tunnel: Prüfung läuft noch (ein Rechner antwortet langsam oder ist aus), in ein paar Sekunden erneut fragen."
        if (lage.none { it.tunnelDa }) return "Tunnel: vom Handy aus reagiert keiner, auch nicht der Hostinger-Server. Entweder ist WireGuard am Handy aus, " +
            "das Handy hat kein Netz oder WireGuard auf dem Hostinger-Server ist gestört; Fernwartung nicht möglich."
        return "Tunnel (vom Handy aus geprüft, Grundlage der Fernwartung): " + lage.joinToString("; ") { p ->
            val wer = p.ziel.nominativ.replaceFirstChar { it.lowercase() }
            val dienst = if (p.ziel.konsole) "die Server-Konsole" else "der Fernwartungsdienst"
            when {
                p.ok -> "$wer: Tunnel lebt"
                p.tunnelDa -> "$wer: Tunnel lebt, aber $dienst antwortet nicht"
                else -> "$wer: keine Antwort im Tunnel (aus, im Standby oder sein Tunnel ist tot)"
            }
        } + ". Erreichbar über den Server heißt nicht, dass der Tunnel lebt."
    }

    /** Für alte Relays ohne Feld reihenfolge: „mac“ oder „windows“ zuerst (Power-PC kennen sie nicht). */
    private fun vorrang() = if (e.macZuerst) "mac" else "windows"

    /**
     * Die Rechner-Reihenfolge für den Relay (Feld bzw. Parameter reihenfolge, kommagetrennt): automatisch Franks volle Reihenfolge,
     * pc ohne den Server, server bzw. ein einzelner Rechner (mac, windows, power) nur dieser. Alte Relays lesen weiter vorrang und server.
     */
    private fun reihenfolgeFuer(ziel: String?): String = when (ziel) {
        "server" -> "server"
        "pc" -> e.rechnerReihenfolge.filter { it != "server" }.joinToString(",")
        in EINZELRECHNER -> ziel.orEmpty()
        else -> e.rechnerReihenfolge.joinToString(",")
    }

    /** vorrang für alte Relays: Bei ziel=mac oder windows genau dieser, sonst Franks Reihenfolge. */
    private fun vorrangFuer(ziel: String?) = when (ziel) { "mac" -> "mac"; "windows" -> "windows"; else -> vorrang() }

    /** server für alte Relays: nur (ziel=server), leer (nur die Rechner) oder Franks Platz des Servers. */
    private fun serverFuer(ziel: String?) = when (ziel) { "server" -> "nur"; "pc", in EINZELRECHNER -> ""; else -> e.serverPlatz }

    /** Darf der Rechner [kennung] (mac, windows, power, server) einen Auftrag mit [ziel] nehmen? */
    private fun zielNimmt(ziel: String, kennung: String): Boolean = when (ziel) {
        in EINZELRECHNER -> kennung == ziel
        "pc" -> kennung != "server"
        "server" -> kennung == "server"
        else -> true
    }

    /**
     * Alle Rechner einzeln, in Franks Reihenfolge: Der Relay meldet den Windows-PC (HP-Laptop) als Rang „haupt“, den Mac als „ersatz“,
     * den Power-PC als „power“ und den Hostinger-Server als „server“ (neuere Relays zusätzlich mit „kennung“). Wer Vorrang hat, stellt Frank
     * in den Einstellungen ein; Sol nehmen nur Sol-fähige Brücken. Ein Rechner, der sich seit dem letzten Serverstart nie gemeldet hat, fehlt in der Liste.
     */
    private fun rechnerZustand(alle: JSONArray, pcDa: Boolean, naechster: String, relayNaechster: String?): String {
        val eintraege = (0 until alle.length()).mapNotNull { alle.optJSONObject(it) }
        fun eintrag(kennung: String) = eintraege.firstOrNull { it.optString("kennung").ifEmpty { KENNUNG_VON_PLATZ[it.optString("rang")].orEmpty() } == kennung }
        fun zeile(r: JSONObject?, art: String): String {
            if (r == null) return "$art: hat sich seit dem letzten Serverstart nicht gemeldet (aus oder die Brücke läuft nicht). Claude-Anmeldung: unbekannt."
            val name = r.optString("rechner").ifEmpty { art }
            val vor = if (r.isNull("zuletzt_vor_s")) -1 else r.optInt("zuletzt_vor_s", -1)
            val seit = if (vor >= 0) " (letzte Meldung vor ${zeitspanne(vor)})" else ""
            val da = r.optBoolean("da")
            return (if (da) "$art $name: an und erreichbar$seit." else "$art $name: nicht erreichbar$seit; aus, im Standby oder die Brücke läuft nicht.") +
                " " + anmeldungZeile(r, da)
        }
        val reihe = e.rechnerReihenfolge
        val zeilen = reihe.joinToString(" ") { id ->
            val r = eintrag(id)
            if (id == "server") when {
                r == null -> "Hostinger-Server: hat sich seit dem letzten Serverstart nicht gemeldet."
                r.optBoolean("belegt") -> "Hostinger-Server: ausgelastet, nimmt gerade keinen Auftrag an."
                else -> zeile(r, "Server")
            } else zeile(r, de.frank.jarvis.data.RECHNER_NAMEN[id] ?: id)
        }
        // „naechster“ ist der Platz, den der Relay für den nächsten Auftrag wählt (der Vorrangrechner nur mit frischer Abfrage).
        fun den(id: String) = "den " + (de.frank.jarvis.data.RECHNER_NAMEN[id] ?: id)
        fun der(id: String) = "Der " + (de.frank.jarvis.data.RECHNER_NAMEN[id] ?: id)
        val naechsterId = relayNaechster?.let { KENNUNG_VON_PLATZ[it] }
        val erster = reihe.first()
        val wohin = when {
            relayNaechster == null && pcDa && naechster.isNotEmpty() -> "Der nächste Auftrag ginge an $naechster."
            relayNaechster.isNullOrEmpty() -> "Programmieraufträge gehen in die Cloud."
            naechsterId == null -> "Der nächste Auftrag ginge an ${naechster.ifEmpty { relayNaechster }}."
            naechsterId == erster -> "Der nächste Auftrag ginge an ${den(naechsterId)} (Vorrang laut Einstellungen)."
            else -> "Der nächste Auftrag ginge an ${den(naechsterId)}: ${der(erster)} hat Vorrang (Einstellungen), ist aber gerade nicht bereit, deshalb springt der nächste in der Reihenfolge ein."
        }
        return "$zeilen $wohin Sol 6.2 nehmen der Windows-PC, Sol-fähige Brücken (Power-PC, Mac) und der Hostinger-Server."
    }

    /**
     * Der Anmeldestand eines Rechners in einem Satz, mit Prüfzeit. Eine erreichbare Brücke ist kein Nachweis: „lokal“ heißt nur,
     * dass Anmeldedaten vorliegen; gültig ist erst, was eine Sitzung bewiesen hat. Ohne Prüfung heißt es „unbekannt“.
     */
    private fun anmeldungZeile(r: JSONObject, da: Boolean): String {
        val b = r.optJSONObject("anmeldung_bruecke")
        val s = r.optJSONObject("anmeldung_sitzung")
        val bStand = b?.optString("stand").orEmpty()
        val bVor = if (b == null || b.isNull("geprueft_vor_s")) -1 else b.optInt("geprueft_vor_s", -1)
        val sVor = s?.optInt("vor_s", -1) ?: -1
        val geprueft = if (bVor >= 0) "geprüft vor ${zeitspanne(bVor)}" else "nie geprüft"
        val veraltet = if (!da && bVor >= 0) " (Stand von vor ${zeitspanne(bVor)}, der Rechner ist gerade nicht erreichbar)" else ""
        return "Claude-Anmeldung: " + when {
            bStand == "abgemeldet" -> "NICHT angemeldet ($geprueft)$veraltet. Claude Code auf dem Rechner öffnen und /login ausführen."
            s?.optString("stand") == "abgelaufen" -> "ABGELAUFEN, gemeldet von Auftrag ${s.optString("auftrag_id")} vor ${zeitspanne(sVor)} („Login expired“) " +
                "und seitdem von keiner Sitzung wieder bestätigt" + (if (bStand == "lokal") "; Anmeldedaten liegen lokal vor ($geprueft), das allein beweist keine gültige Anmeldung" else "") +
                ". Claude Code auf dem Rechner öffnen und /login ausführen."
            s?.optString("stand") == "bestaetigt" -> "gültig, zuletzt bestätigt durch Auftrag ${s.optString("auftrag_id")} vor ${zeitspanne(sVor)}" +
                (if (bStand == "lokal") ", Anmeldedaten lokal $geprueft" else "") + "$veraltet."
            bStand == "lokal" -> "Anmeldedaten liegen vor ($geprueft)$veraltet; ob sie noch gelten, zeigt erst der nächste Auftrag, ein Ablauf wird dann sofort gemeldet."
            else -> "unbekannt, nicht prüfbar (die Brücke meldet keinen Anmeldestand oder die Prüfung schlug fehl)$veraltet."
        }
    }

    /** Lebenszeichen der PC-Sitzungen je Auftrag vom Jarvis-Server (kontakt = letzte Arbeit, warter = Sitzung lebt), oder null. */
    private suspend fun sitzungsLage(): JSONObject? = pcLage()?.optJSONObject("sitzungen")

    /**
     * Eingang beim Relay, wenn die Meldung aus seiner Warteschlange nachgereicht wurde (Marke „nachgereicht“; ältere Warteschlangen
     * ohne Marke: über zehn Minuten alt), sonst 0 = live.
     */
    private fun nachgereichtUm(daten: JSONObject): Long {
        val zeit = daten.optLong("relay_ms")
        return if (zeit > 0 && (daten.optBoolean("nachgereicht") || System.currentTimeMillis() - zeit > 10 * 60_000L)) zeit else 0L
    }

    /** Die ganze Antwort von /geraet/pc (Rechner, Sitzungen, Laufzeit des Relays), oder null = Jarvis-Server nicht erreichbar. */
    private suspend fun pcLage(): JSONObject? = withContext(Dispatchers.IO) {
        if (e.serverToken.isBlank()) return@withContext null
        runCatching { SITZUNGS_HTTP.newCall(pcAnfrage()).execute().use { a -> if (!a.isSuccessful) null else JSONObject(a.body?.string().orEmpty()).also { merkeFaehigkeiten(it) } } }.getOrNull()
    }

    /**
     * Vor dem Abschicken aus dem Drucker-Skill: Welche Rechner mit PrusaSlicer (Mac, Windows-PC, Power-PC, nie der Hostinger-Server) sind gerade
     * online, und auf welchem liegt die Sitzung des Gesprächs [gespraech]? [sol]: nur Rechner, die Codex mit Sol nehmen; bei einer [ergaenzung]
     * zählt der bisherige trotzdem, dort arbeitet die Sitzung weiter. null = Jarvis-Server nicht erreichbar.
     */
    suspend fun druckLage(gespraech: String, sol: Boolean = false, ergaenzung: Boolean = false): DruckLage? {
        val pc = pcLage() ?: return null
        val alle = pc.optJSONArray("rechner_alle") ?: JSONArray()
        val rechner = (0 until alle.length()).mapNotNull { alle.optJSONObject(it) }
            .map { it.optString("kennung").ifEmpty { KENNUNG_VON_PLATZ[it.optString("rang")].orEmpty() } to it }
        // Dieselbe Sitzung, die auch der Nachtrag nähme (siehe nachtragPerKnopf).
        val auftraege = if (gespraech.isEmpty()) emptyList() else withContext(Dispatchers.IO) { Auftragsbuch.alleImGespraech(app, gespraech) }
        val letzter = auftraege.lastOrNull { it.optString("stand") in listOf("laeuft", "frage") } ?: auftraege.lastOrNull()
        val heimat = letzter?.let { a ->
            val name = pc.optJSONObject("sitzungen")?.optJSONObject(a.optString("id").uppercase(Locale.ROOT))?.optString("rechner").orEmpty().ifEmpty { a.optString("rechner") }
            // Ein Rechner, den der Server seit seinem Neustart nicht sah, fehlt in der Liste: dann zählt die Wahl im Auftrag, sonst sein Name.
            rechner.firstOrNull { (_, r) -> name.isNotEmpty() && r.optString("rechner") == name }?.first?.takeIf { it.isNotEmpty() }
                ?: HandyUse.zielrechner(a.optString("auftrag")).ifEmpty { name }
        }.orEmpty()
        val da = e.rechnerReihenfolge.filter { id ->
            id in EINZELRECHNER && rechner.any { (k, r) -> k == id && r.optBoolean("da") && (!sol || k == "windows" || r.optBoolean("sol") || (ergaenzung && k == heimat)) }
        }.map { DruckRechner(it, de.frank.jarvis.data.RECHNER_NAMEN[it] ?: it) }
        return DruckLage(da, heimat)
    }

    /**
     * Rechnerwahl des Programmierbuttons: Kennung und Knopf jedes Rechners, der den Auftrag mit dem Einstieg in [text] gerade annimmt, in
     * Franks Reihenfolge (dieselben Regeln wie im Relay). Leer, wenn es nichts zu wählen gibt; null = Jarvis-Server nicht erreichbar.
     */
    suspend fun zielRechner(text: String): List<Pair<String, String>>? {
        // Im Drucker-Skill ist der Rechner schon gewählt.
        if (HandyUse.zielrechner(text).isNotEmpty()) return emptyList()
        val alle = pcLage()?.optJSONArray("rechner_alle") ?: return null
        // Ein alter Relay kann keinen einzelnen Rechner ansteuern.
        if (relayKenntReihenfolge != true) return emptyList()
        val sol = ProgrammiererVorlage.modell(text) == MODELL_SOL
        val claude = (ProgrammiererVorlage.cli(text) ?: ProgrammiererVorlage.freieWahl(text)?.let { OpenLauncherKatalog.cliAus(it.cli) }) == CLI_CLAUDE
        val bereit = (0 until alle.length()).mapNotNull { alle.optJSONObject(it) }.filter { r ->
            r.optBoolean("da") && !r.optBoolean("belegt") && !(claude && r.optJSONObject("anmeldung_bruecke")?.optString("stand") == "abgemeldet")
        }.associateBy { it.optString("kennung").ifEmpty { KENNUNG_VON_PLATZ[it.optString("rang")].orEmpty() } }
        return e.rechnerReihenfolge.filter { id ->
            val r = bereit[id]
            r != null && (!sol || id == "windows" || id == "server" || r.optBoolean("sol")) && !(id == "server" && HandyUse.druckerAuftrag(text))
        }.map { id ->
            // „abgelaufen“ ist nur der letzte bekannte Stand (nach einem neuen Login meldet ihn erst die nächste Sitzung ab): kennzeichnen, nicht ausblenden.
            val fraglich = claude && bereit[id]?.optJSONObject("anmeldung_sitzung")?.optString("stand") == "abgelaufen"
            id to (if (id == "server") "Konsole (Server)" else de.frank.jarvis.data.RECHNER_NAMEN.getValue(id)) + (if (fraglich) " ⚠" else "")
        }
    }

    /** Kennt der Relay das Feld reihenfolge (faehigkeiten.reihenfolge)? Aus der letzten erfolgreichen Statusabfrage; null = noch unbekannt. */
    @Volatile private var relayKenntReihenfolge: Boolean? = null

    /** Merkt faehigkeiten.reihenfolge aus einer erfolgreichen Antwort von /geraet/pc (ohne faehigkeiten: alter Relay, also nein). */
    private fun merkeFaehigkeiten(daten: JSONObject) {
        relayKenntReihenfolge = daten.optJSONObject("faehigkeiten")?.optBoolean("reihenfolge") == true
    }

    /**
     * Bei ziel=mac, windows oder power: Kann der Relay genau diesen Rechner ansteuern? Dann null, sonst der Grund für die Ablehnung.
     * Ein Relay ohne reihenfolge gäbe den Auftrag still einem anderen Rechner; ist es unbekannt (Abfrage scheitert), startet nichts.
     */
    private suspend fun einzelzielFehlt(): String? {
        val gewaehlt = kotlinx.coroutines.currentCoroutineContext()[ServerWahl]?.ziel?.takeIf { it in EINZELRECHNER } ?: return null
        val einzel = de.frank.jarvis.data.RECHNER_NAMEN[gewaehlt] ?: gewaehlt
        val kennt = relayKenntReihenfolge.takeIf { it == true } ?: withContext(Dispatchers.IO) {
            runCatching {
                SITZUNGS_HTTP.newCall(pcAnfrage()).execute().use { a ->
                    if (!a.isSuccessful) null else { merkeFaehigkeiten(JSONObject(a.body?.string().orEmpty())); relayKenntReihenfolge }
                }
            }.getOrNull()
        }
        return when (kennt) {
            true -> null
            false -> "Der Jarvis-Server kann Aufträge noch nicht gezielt an den $einzel geben (Relay zu alt). Der Auftrag ist nicht gestartet; ohne Zielangabe geht er nach Franks Reihenfolge."
            null -> "Der Jarvis-Server antwortet gerade nicht, deshalb ist unklar, ob er den Auftrag genau an den $einzel geben kann. Der Auftrag ist nicht gestartet; bitte gleich noch einmal versuchen."
        }
    }

    private fun pcAnfrage() = Request.Builder().url("https://${e.serverHost}/geraet/pc?vorrang=${vorrang()}&server=${e.serverPlatz}&reihenfolge=${reihenfolgeFuer(null)}").header("X-Jarvis-Token", e.serverToken).header(de.frank.jarvis.data.Geraet.KOPFZEILE, de.frank.jarvis.data.Geraet.kennung).build()

    private fun zeitspanne(sekunden: Int): String = when {
        sekunden < 120 -> "$sekunden Sekunden"
        sekunden < 7_200 -> "${sekunden / 60} Minuten"
        else -> "${sekunden / 3_600} Stunden"
    }

    override val werkzeuge: List<Werkzeug> by lazy {
        listOf(
            Werkzeug(
                name = "pc_status",
                titel = "Sind Franks Rechner erreichbar und bei Claude angemeldet?",
                beschreibung = "Jarvis: prüft jetzt einzeln, ob Franks Rechner (Mac, Windows-PC = HP-Laptop, Power-PC = großer Windows-Rechner zu Hause, Hostinger-Server) an und für Programmieraufträge erreichbar sind (die Brücken melden sich beim Jarvis-Server), " +
                    "wann sich jeder zuletzt gemeldet hat, ob der WireGuard-Tunnel zu Mac, Windows-PC, Power-PC und Hostinger-Server lebt (vom Handy aus geprüft, Grundlage der Fernwartung), ob Claude Code dort angemeldet ist (getrennt: nicht angemeldet, abgelaufen, gültig bestätigt durch eine Sitzung, nur Anmeldedaten " +
                    "vorhanden oder unbekannt, je mit Prüfzeit), wohin der nächste Auftrag ginge und ob der Cloud-Weg eingerichtet ist. Erreichbar heißt nicht angemeldet; sag Frank nie " +
                    "„angemeldet“, wenn hier nur „Anmeldedaten liegen vor“ oder „unbekannt“ steht. Nutze es bei „Ist mein Rechner an?“, „Ist mein PC erreichbar?“, „Ist mein Mac online?“, „Läuft der Power-PC?“, " +
                    "„Bin ich bei Claude angemeldet?“, „Läuft die PC-Brücke?“ oder „Wohin geht ein Programmierauftrag gerade?“.",
                schema = schema(),
                nurLesen = true,
            ) { Ergebnis(zustand()) },
            Werkzeug(
                name = "programmierauftraege",
                titel = "Programmieraufträge und ihr Fortschritt",
                beschreibung = "Jarvis: zeigt die letzten Programmieraufträge, je mit auftrag_id, App, Ziel (PC oder Cloud), Stand (läuft, Rückfrage, blockiert wegen Anmeldung, " +
                    "angehalten, fertig, Problem), zuletzt gemeldetem Schritt, letzter echter Fortschrittsmeldung und letztem Lebenszeichen getrennt (am PC frisch vom Jarvis-Server: lebt die Sitzung noch?), " +
                    "veraltete Stände gekennzeichnet, Kurzfassung des ursprünglichen Auftrags, einer offenen Rückfrage mit frage_id und Optionen, den Nachträgen mit ihrem Stand " +
                    "(angenommen, zugestellt, bearbeitet) und ob die Sitzung noch Nachträge annehmen kann. Grundlage, um Rückfragen selbst zu beantworten und Nachträge dem " +
                    "richtigen Auftrag zuzuordnen. Nutze es bei „Wie weit ist mein Programmierauftrag?“, „Was macht die Cloud-Sitzung?“, „Ist die App schon fertig?“ oder „Gib mir den Link zur Sitzung“.",
                schema = schema("anzahl" to zahl("Wie viele Aufträge, neueste zuerst; Vorgabe 5.")),
                nurLesen = true,
            ) { a ->
                val anzahl = a.optInt("anzahl", 5).coerceIn(1, 20)
                // Den Server nur fragen, wenn ein PC-Auftrag offen ist (kurzes Zeitlimit; Live-Gespräch hat Vorrang).
                Ergebnis(Auftragsbuch.uebersicht(app, anzahl, if (Auftragsbuch.offenAmPc(app, anzahl)) sitzungsLage() else null))
            },
            Werkzeug(
                name = "programmier_fortschritt",
                titel = "Fortschritt eines Programmierauftrags melden",
                beschreibung = "Nur für die Claude-Code-Sitzung, die einen Programmierauftrag von Jarvis bearbeitet (sie kennt die auftrag_id aus ihrem Auftrag): " +
                    "meldet Frank einen Schritt. Jarvis schreibt ihn ins Gespräch des Auftrags; eine Benachrichtigung gibt es nur bei frage, fertig und fehler. stand=laeuft für Zwischenschritte, stand=frage bevor die Sitzung " +
                    "Frank etwas fragt, stand=fertig oder stand=fehler am Ende mit einer Zusammenfassung in einem Satz. Nicht im Gespräch mit Frank benutzen.",
                schema = schema(
                    "auftrag_id" to text("Die Nummer aus dem Auftrag (AUFTRAG-ID)."),
                    "stand" to text("laeuft, frage, fertig oder fehler.", listOf("laeuft", "frage", "fertig", "fehler")),
                    "schritt" to text("Ein kurzer Satz auf Deutsch, was gerade passiert oder was gefragt wird, zum Beispiel „App gefunden: Aufgaben“ oder „Pull Request #212 gemergt, GitHub baut die APK“."),
                    "link" to text("Optional: Adresse der eigenen Sitzung oder des Pull Requests."),
                    "antwort_auf" to text("Nur als Antwort auf eine Nachricht von Jarvis (FRAGE oder WUNSCH mit Nachricht G…): deren Nummer. schritt ist dann deine Antwort, kurz und gut vorlesbar."),
                    pflicht = listOf("auftrag_id", "stand", "schritt"),
                ),
                nurLesen = false,
            ) { a ->
                val id = a.optString("auftrag_id").trim()
                // Sitzungen von vor dem Update kennen das Feld antwort_auf nicht: Sie beginnen schritt mit „Antwort auf G…:“.
                val vorspann = ANTWORT_VORSPANN.find(a.optString("schritt").trim())
                val bisher = Auftragsbuch.finde(app, id)
                // Nur eine Gesprächsnachricht genau dieses Auftrags zählt (keine N-Nachtragsnummer, keine frage_id, keine fremde G-Nummer).
                // Ohne Angabe: Wartet Jarvis gerade auf die Antwort einer zugestellten Frage, ist die nächste laeuft-Meldung die Antwort.
                val antwortAuf = a.optString("antwort_auf").trim().ifEmpty { vorspann?.groupValues?.get(1).orEmpty() }
                    .takeIf { Auftragsbuch.nachricht(bisher, it) != null }
                    ?: Auftragsbuch.letzteNachricht(bisher)?.takeIf { n -> a.optString("stand") == "laeuft" && n.optString("stand") == "zugestellt" &&
                        n.optString("antwort").isEmpty() && n.optString("text").startsWith(FRAGE_KOPF) && gespraechsAntworten.containsKey(n.optString("id")) }
                        ?.optString("id").orEmpty()
                // Früher hart nach 400 Zeichen abgeschnitten (mitten im Satz); jetzt länger und sichtbar gekürzt.
                val schritt = ProgrammierAbschluss.kuerzen(a.optString("schritt").trim().let { t -> vorspann?.let { t.removeRange(it.range).trim() } ?: t },
                    ProgrammierAbschluss.MAX_FORTSCHRITT)
                val eintrag = Auftragsbuch.melde(app, id, a.optString("stand"), if (antwortAuf.isEmpty()) schritt else "💬 $schritt", a.optString("link").trim())
                // Beginnt mit „Auftrag unbekannt:“: Daran erkennt der Server die Antwort und fragt das Gerät, das den Auftrag gestellt hat.
                if (eintrag == null) Ergebnis("Auftrag unbekannt: Jarvis auf diesem Gerät (${de.frank.jarvis.data.Geraet.kennung}) kennt den Auftrag „$id“ nicht, " +
                    "die Meldung ist nicht bei Frank angekommen. Prüfe die AUFTRAG-ID aus deinem Auftragstext, arbeite normal weiter und sag Frank am Ende in der Sitzung selbst, was fertig ist.", fehler = true)
                else {
                    if (antwortAuf.isNotEmpty()) gespraechsAntwort(eintrag, antwortAuf, schritt)
                    // Die Cloud-Sitzung erreicht Jarvis nur über ihre eigenen Meldungen: Nachträge reisen mit der Antwort zurück.
                    // Am PC stellt der Hook zu (sonst käme ein Nachtrag doppelt an).
                    // Nicht bei frage (die Rückfrage bliebe sonst unsichtbar) und nicht bei fehler: dann bleibt er für die nächste Meldung liegen.
                    val nachtraege = if (inDerCloud(eintrag.optString("ziel")) && a.optString("stand") in listOf("laeuft", "fertig"))
                        Auftragsbuch.setzeNachtraege(app, id, null, setOf("angenommen"), "zugestellt") else emptyList()
                    // Geht gerade ein Nachtrag an die Sitzung, arbeitet sie weiter: dann kein „Fertig programmiert“ als Benachrichtigung.
                    verteile(eintrag, null, benachrichtigen = nachtraege.isEmpty())
                    // Wirklich zu Ende (kein Nachtrag unterwegs): im Sprachgespräch gestellt, dann die kurze Ansage. PC (Windows, Mac)
                    // und Cloud melden das Ende gleichermaßen hier; der Aufruf wartet nicht auf das Vorlesen.
                    if (nachtraege.isEmpty()) sprachAbschluss(eintrag)
                    if (nachtraege.isEmpty()) Ergebnis("Gemeldet.")
                    else {
                        Auftragsbuch.melde(app, id, "laeuft", if (nachtraege.all { istNachricht(it.optString("id")) }) "✓ An den Programmierer übergeben."
                            else "📨 Nachtrag${vonGeraet(nachtraege)} an die Sitzung übergeben: " + nachtraege.joinToString(", ") { it.optString("id") } + ".", "")
                            ?.let { verteile(it, null, von = ProgrammierChat.VON_JARVIS) }
                        Ergebnis("Gemeldet.\n\n" + (if (nachtraege.all { istNachricht(it.optString("id")) })
                            "JARVIS SPRICHT MIT DIR zu diesem Auftrag (AUFTRAG-ID ${eintrag.optString("id")}): Reagiere genau wie in der Nachricht beschrieben und arbeite danach an deiner Aufgabe weiter.\n\n"
                        else "NACHTRAG VON FRANK zu diesem Auftrag (AUFTRAG-ID ${eintrag.optString("id")}), über Jarvis. Er gehört zu genau diesem Auftrag: " +
                            "Setze ihn in dieser Sitzung um, schließe danach wieder vollständig ab und melde erneut stand=fertig.\n\n") +
                            nachtraege.joinToString("\n\n") { "NACHTRAG ${it.optString("id")}:\n${it.optString("text")}" })
                    }
                }
            },
            Werkzeug(
                name = "programmier_antwort",
                titel = "Rückfrage einer Programmier-Sitzung beantworten",
                beschreibung = "Jarvis: gibt die Antwort auf eine Rückfrage einer laufenden Programmier-Sitzung weiter (die Rückfrage steht im Gespräch mit ❓ oder in " +
                    "programmierauftraege, mit frage_id und Optionen). Die frage_id bestimmt Auftrag und Sitzung; die Sitzung wartet darauf und arbeitet danach weiter. " +
                    "Beantworte die Rückfrage selbst aus dem Gesprächskontext, dem ursprünglichen Auftrag (Kurzfassung in programmierauftraege) und den verfügbaren Informationen, " +
                    "wenn die Antwort ableitbar ist oder eine Routineentscheidung betrifft, und beschreib die Anforderung dabei bei Bedarf genauer (nie die Frage, ob aufs Tablet installiert wird, und nie die Code-Review-Frage, auch nicht nach der dort genannten Empfehlung: beide nur mit Franks ausdrücklicher Antwort). Frag Frank nur kurz, wenn " +
                    "eine notwendige Angabe oder eine echte Entscheidung von ihm fehlt und sich nicht ableiten lässt; erfinde nie eine Antwort. Ordne die Antwort der passenden " +
                    "Option zu und gib genau deren label an; passt keine, gib sie als Freitext weiter. Für einen Wunsch ohne offene Rückfrage gibt es programmier_nachtrag.",
                schema = schema(
                    "frage_id" to text("Die frage_id der Rückfrage."),
                    "antworten" to textListe("Eine Antwort je Frage, in der Reihenfolge der Fragen: das label der gewählten Option, bei Mehrfachauswahl mehrere labels mit Komma, sonst Franks Worte."),
                    "text" to text("Optional: Franks Antwort als freier Text (bei freien Rückfragen ohne Optionen genügt das)."),
                    "ersetzt_nachtrag" to text("Optional: Nummer eines vorgemerkten Nachtrags, der in Wahrheit genau diese Antwort war; er wird dann nicht mehr zugestellt."),
                    "freigeben" to schalter("true = statt einer Antwort: Frank beantwortet die Rückfrage selbst am Rechner oder in der Claude-App (wie der Knopf „In der Claude-App beantworten“)."),
                    pflicht = listOf("frage_id"),
                ),
                nurLesen = false,
            ) { a ->
                val liste = a.optJSONArray("antworten")
                val antworten = (0 until (liste?.length() ?: 0)).map { liste!!.optString(it).trim() }
                val frageId = a.optString("frage_id").trim()
                // Vor der Antwort zurückziehen: Mit ihr endet die Rückfrage, und der Wächter stellte ihn zu. Geht sie nicht raus, gilt er wieder.
                val auftrag = Auftragsbuch.zuFrage(app, frageId)?.optString("id").orEmpty()
                val ersetzt = a.optString("ersetzt_nachtrag").trim().uppercase().takeIf { it.isNotEmpty() && auftrag.isNotEmpty() }
                    ?.let { Auftragsbuch.setzeNachtraege(app, auftrag, setOf(it), setOf(GEHALTEN), ZURUECKGEZOGEN) }.orEmpty().map { it.optString("id") }.toSet()
                runCatching { Ergebnis(beantworte(frageId, antworten, a.optString("text").trim(), freigeben = a.optBoolean("freigeben", false)) +
                    (if (ersetzt.isEmpty()) "" else " Nachtrag ${ersetzt.first()} ist zurückgezogen.")) }
                    .onFailure { if (ersetzt.isNotEmpty()) { Auftragsbuch.setzeNachtraege(app, auftrag, ersetzt, setOf(ZURUECKGEZOGEN), GEHALTEN); gehaltenZustellen(auftrag) } }
                    .getOrElse { Ergebnis(it.message ?: "Die Antwort ging nicht raus.", fehler = true) }
            },
            Werkzeug(
                name = "programmier_nachtrag",
                titel = "Nachtrag zu einem bestehenden Programmierauftrag",
                beschreibung = "Jarvis: schickt einen Nachtrag an einen BESTEHENDEN Programmierauftrag, in genau dessen Jarvis-Session und dieselbe Claude-Code-Sitzung, " +
                    "auch nachdem sie fertig gemeldet hat. Wenn Frank einen Nachtrag ansagt („Schick einen Nachtrag in die gleiche Session an den Programmierer“, " +
                    "„sag dem Programmierer noch …“, „schick einen Nachtrag an beide Sessions“) oder einem Vorschlag dazu zustimmt, auch im Sprachgespräch über Claude oder ChatGPT, " +
                    "die den Nachtrag nur weiterleiten. Gib die gemeinte Sitzung als auftrag_id an; sie gilt, auch wenn Frank die Nummer nicht selbst gesagt hat. Für mehrere " +
                    "Sitzungen („an beide“) rufe das Werkzeug je Sitzung einmal auf. Ohne Nachtragswunsch ist ein Programmierwunsch ein neuer Auftrag (programmieren); ist die Abgrenzung " +
                    "oder die gemeinte Sitzung unklar, frag Frank kurz. Startet nie einen neuen Auftrag und nie eine neue Sitzung, auch nicht als Ersatz. Die Antwort auf eine offene Rückfrage der Sitzung " +
                    "(frage_id) gehört zu programmier_antwort; ein zusätzlicher Wunsch geht auch dann hierher, Jarvis stellt ihn nach der Rückfrage von selbst zu. Das Ergebnis unterscheidet ehrlich: zugestellt, angenommen und eingereiht oder nicht zustellbar; " +
                    "nicht zustellbar sagst du Frank offen, ohne Ersatzauftrag. Derselbe Nachtrag ein zweites Mal wird nicht doppelt zugestellt. " +
                    "Vor dem Senden bereitet Jarvis jeden Nachtrag selbst mit der KI zur fertigen Programmieranweisung auf (Franks Worte, Auftrag, frühere Nachträge, " +
                    "Gespräch) und zeigt genau den gesendeten Text im Gespräch der Session; scheitert das, geht nichts raus und Frank kann erneut senden. Meldet " +
                    "das Ergebnis eine Rückfrage, frag Frank genau das und sende danach erneut. " +
                    "Spricht Frank den Programmierer der gerade geöffneten Session direkt an („frag ihn …“, „sag ihm, er soll …“), nimm programmierer_sprechen.",
                schema = schema(
                    "auftrag_id" to text("Die Nummer der gemeinten Sitzung (fünf Zeichen, zum Beispiel BD2XW); gilt auch, wenn Frank sie nicht selbst gesagt hat. Über das Plugin Pflicht; in einem Jarvis-Gespräch darf sie fehlen, wenn das Gespräch genau einen Auftrag hat."),
                    "text" to text("Der Nachtrag, vollständig und für sich verständlich: was zusätzlich oder anders werden soll, mit dem nötigen Kontext aus dem Gespräch. " +
                        "Alle Anforderungen, Details und Einschränkungen aus Franks Worten erhalten, nichts erfinden. Jarvis bereitet ihn vor dem Senden noch einmal auf."),
                    "franks_worte" to text("Optional: Franks Aufforderung oder Zustimmung zum Nachtrag, möglichst wörtlich (zum Beispiel „Ja, schick das an beide Sessions“)."),
                    pflicht = listOf("text"),
                ),
                nurLesen = false,
            ) { a -> nachtrag(a.optString("auftrag_id").trim(), DiktatTrenner.auftrag(a.optString("text")), a.optString("franks_worte").trim()) },
            Werkzeug(
                name = "programmierer_sprechen",
                titel = "Mit dem Programmierer der geöffneten Session sprechen",
                beschreibung = "Jarvis: spricht direkt mit dem Programmierer (Claude Code) der gerade geöffneten Programmier-Session, während sie läuft. " +
                    "art=frage: Jarvis stellt dort eine Frage („Frag doch mal den Programmierer, wie der Stand ist“, „frag ihn, warum …“), wartet auf seine Antwort " +
                    "und liefert sie zurück; gib sie Frank kurz und natürlich wieder. art=wunsch: Franks Wunsch an den Programmierer geht direkt in diese Session " +
                    "(„Sag ihm, er soll …“, „er soll noch …“, „sag dem Programmierer, dass …“), auch ohne dass Frank „Nachtrag“ sagt; der Programmierer bestätigt " +
                    "kurz, was er jetzt tut, und setzt es um. art=warten: holt die noch ausstehende Antwort auf die letzte Frage ab (ohne neuen Text). " +
                    "Sag Frank vor dem Aufruf in einem kurzen Satz, dass du fragst bzw. es weitergibst. Ziel ist immer die geöffnete Session (bzw. der Auftrag, der " +
                    "aus dem geöffneten Gespräch gestartet wurde); nie eine andere, nie eine neue. Stellt der Programmierer eine Gegenfrage, kommt sie im Ergebnis " +
                    "(mit frage_id: beantworten mit programmier_antwort, sonst mit einer neuen Nachricht hier): selbst beantworten, wenn sie sich aus Gespräch und " +
                    "Auftrag ergibt, sonst Frank kurz fragen. Eigene Gegenfragen stellst du einfach mit einer weiteren art=frage. Ein ganz neuer Programmierauftrag " +
                    "geht weiter nur über programmieren, eine neue Session nur auf Franks ausdrücklichen Wunsch.",
                schema = schema(
                    "art" to text("frage, wunsch oder warten.", listOf(ART_FRAGE, ART_WUNSCH, ART_WARTEN)),
                    "text" to text("Bei frage die Frage, bei wunsch Franks Wunsch: vollständig und für sich verständlich, mit dem nötigen Kontext aus dem Gespräch. Bei warten leer."),
                    "auftrag_id" to text("Nur über das Plugin und nur, wenn Frank eine bestimmte Session nennt (fünf Zeichen). In Jarvis weglassen: Dort gilt immer die geöffnete Session."),
                    pflicht = listOf("art"),
                ),
                nurLesen = false,
            ) { a -> mitProgrammierer(a.optString("art").trim().lowercase(), DiktatTrenner.auftrag(a.optString("text")).trim(), a.optString("auftrag_id").trim()) },
            Werkzeug(
                name = "programmieren",
                titel = WERKZEUG_TITEL,
                beschreibung = "Jarvis: programmiert etwas in einer von Franks Apps („Jarvis, programmiere in Geniale Aufgaben einen Filter für …“, „bau in den Wecker ein, dass …“, " +
                    "„ändere in Jarvis …“, „schicke bitte folgenden Auftrag an den Programmierer: …“, „schick das an den Programmierer“, „lass das programmieren“). " +
                    "Gibt Frank einen Programmierauftrag, rufst du dieses Werkzeug sofort auf, ohne ihn vorher um Erlaubnis oder Bestätigung zu bitten und ohne den Auftrag zur Freigabe vorzulesen " +
                    "(Franks Regel vom 19.12.2026, wie bei Nachträgen); kurz fragen nur, wenn unklar ist, ob er einen neuen Auftrag oder einen Nachtrag will. " +
                    "Aus ChatGPT bekommt jeder Auftrag in Jarvis eine eigene Programmier-Session, in der Frank Schritte und Rückfragen sieht. Der Auftrag geht an Claude Code: an Franks PC, wenn er an ist (schnell, die App kommt per WLAN aufs Handy), sonst in die Cloud " +
                    "(etwa zehn bis zwanzig Minuten, dann meldet UpdateStation die neue Version). Es findet die App in Franks Repo und programmiert die Änderung. Dieser Aufruf kehrt sofort zurück. Die Sitzung kennt nur den Auftragstext (Regeln am Feld auftrag). " +
                    "Franks Programmierregeln sind nur für dich: Richte den Auftrag nach ihnen aus " +
                    "(im Plugin vorher mit jarvis_gemerktes_lesen lesen), schreibe ihren Text aber nicht hinein; Jarvis hängt sie nicht an. Ein fertiger Auftrag vom Agenten Code-Analyse oder aus repo_lesen kann unverändert hinein. " +
                    "Frag nie nach der App: Nennt Frank keine eindeutige (etwa bei einem Test), lass app weg; der Auftrag geht trotzdem raus. Frag auch nie selbst nach dem Modell: Nennt Frank keins, lass modell weg; " +
                    "über das Plugin (Claude, ChatGPT) startet Jarvis dann sofort mit dem neuesten Claude Opus und allen Standardvorgaben (Franks Regel vom 19.12.2026), in der Jarvis-App kommt wie bisher die Modellkarte; nennt er ausdrücklich ein Modell, gilt seines. Hast du selbst die Übergabe " +
                    "an den Programmierer vorgeschlagen und Frank stimmt zu, setze vorschlag=true (ebenfalls Opus mit allen Standardvorgaben). Jeder Aufruf ist ein NEUER Auftrag mit eigener Sitzung, auch wenn zur selben App oder zum selben " +
                    "Thema schon einer läuft oder gerade fertig wurde; er hängt sich nie an einen alten. Hat das Gespräch schon einen Auftrag, bekommt der neue eine eigene, " +
                    "getrennte Jarvis-Session. In eine bestehende Sitzung geht ein Wunsch nur, wenn Frank einen Nachtrag dorthin ansagt oder einem Vorschlag dazu zustimmt (programmier_nachtrag) " +
                    "oder den Programmierer der geöffneten Session direkt anspricht („sag ihm, er soll …“: programmierer_sprechen); " +
                    "ist unklar, ob er einen neuen Auftrag oder einen Nachtrag will, frag ihn kurz, bevor du etwas startest. " +
                    "„ ; “ (Leerzeichen, Semikolon, Leerzeichen; früher auch „;“ auf eigener Zeile) in Franks Nachrichten trennt seine einzelnen Spracheingaben und löst allein nie einen Auftrag aus. " +
                    "Verlangt Frank ausdrücklich die Übergabe solcher Abschnitte, ist jeder nicht leere Abschnitt eine Aufgabe: alle zusammen in EINEM Aufruf " +
                    "(eine Sitzung), im Auftrag durch „ ; “ getrennt; ein Trenner am Ende ist keine weitere Aufgabe. " + HandyUse.HINWEIS,
                schema = schema(
                    "app" to text("Name der App, wie Frank sie nennt, zum Beispiel „Geniale Aufgaben“, „Genialer Wecker“, „Jarvis“; gern mit Ordner im Repo, wenn bekannt. Weglassen, wenn Frank keine nennt."),
                    "auftrag" to text(AUFTRAGS_REGELN),
                    "review" to schalter("Nur bei modell=sol und cli=codex oder bei einem frei gewählten Modell im Codex CLI, Kimi Code CLI oder Antigravity CLI: Franks Antwort, ob nach Commit und Push, " +
                        "vor dem einen Bau und der Installation, ein Review laufen soll (diese CLIs können nicht selbst fragen). Sonst weglassen: Opus und OpenCode fragen nach Commit und Push selbst."),
                    "review_umfang" to text("Nur im Codex CLI, Kimi Code CLI oder Antigravity CLI und nur zusammen mit review=true: Franks Antwort, wie gründlich das Review sein soll: standard, gruendlich (bis zu 35 Befunde) oder sehr_ausfuehrlich (= maximales Review, bis zu 50 Befunde). Nie raten; fehlt sie, fragt Jarvis.",
                        listOf(REVIEW_STANDARD, REVIEW_GRUENDLICH, REVIEW_SEHR_AUSFUEHRLICH)),
                    "tablet" to schalter("Nur für die App Jarvis im Codex CLI, Kimi Code CLI oder Antigravity CLI: Franks ausdrückliche Antwort, ob die fertige Version (nach dem Review) zusätzlich aufs Tablet soll. " +
                        "Nie raten; fehlt sie, fragt Jarvis. Sonst weglassen: Opus und OpenCode fragen das nach Commit und Push selbst."),
                    "ziel" to text("Nur wenn Frank es ausdrücklich sagt: mac, windows (HP-Laptop) oder power (Power-PC) für genau diesen Rechner, pc (erster erreichbarer davon nach Franks Reihenfolge), " +
                        "server (Hostinger-Server, auch „Konsole“) oder cloud; etwa „programmiere das auf dem Power-PC“, „schick das an die Konsole“. Gilt nur für diesen Auftrag. Vorgabe automatisch (Reihenfolge aus den Einstellungen, zuletzt die Cloud).", listOf("automatisch", "mac", "windows", "power", "pc", "server", "cloud")),
                    "vorschlag" to schalter("true nur, wenn du (Jarvis) diesen Programmierauftrag selbst vorgeschlagen hast (etwa „Soll ich das an den Programmierer übergeben?“) " +
                        "und Frank gerade zugestimmt hat. Dann startet er mit dem neuesten Claude Opus und den Standardvorgaben (modell, cli, effort, profil, modus weglassen). " +
                        "Bei Franks eigenem, direktem Auftrag weglassen. Nennt Frank selbst ein Modell, gilt seines."),
                    "neu" to schalter("true, wenn Frank ausdrücklich eine neue, getrennte Session will: Der Auftrag bekommt dann in jedem Fall eine eigene Jarvis-Session. Vorgabe false."),
                    "modell" to text("Nur wenn Frank es gewählt oder gesagt hat: opus (das neueste Claude Opus, Standard) oder sol (Sol 6.2: am Windows-PC im Codex CLI, " +
                        "ist er aus, in Codex Cloud). Nennt Frank ein anderes Modell aus dem OpenLauncher-Angebot (etwa „GPT-6.3 Astra“, „Kimi K3“, „Claude Fable 5.2“, " +
                        "„Gemini 4 Neon“) oder zu Opus/Sol Effort, Profil, Modus oder ein anderes CLI: dessen Namen so, wie Frank ihn sagt; Jarvis prüft ihn gegen " +
                        "OpenLauncher und startet genau dieses Modell am Vorrangrechner (Mac, Windows-PC oder Power-PC), ohne Frage nach Opus oder Sol. Weglassen: über das Plugin startet Jarvis sofort mit dem neuesten Claude Opus, in der Jarvis-App fragt die Modellkarte."),
                    "effort" to text("Nur wenn Frank ihn nennt: low, medium, high, xhigh, max oder ultra (auch „hoch“, „mittel“, „maximal“). Weglassen: high."),
                    "profil" to text("Nur wenn Frank es nennt: minimal, standard oder strikt. Weglassen: minimal."),
                    "modus" to text("Nur wenn Frank ihn nennt: frei, schnell, normal oder gruendlich. Weglassen: schnell."),
                    "cli" to text("Nur wenn Frank es gewählt oder gesagt hat: claude (Claude Code), codex (Codex CLI), opencode (OpenCode), kimi (Kimi Code CLI) oder " +
                        "antigravity (Antigravity CLI). Weglassen: Bietet OpenLauncher dem Modell mehrere CLIs an, fragt Jarvis zurück.",
                        listOf(CLI_CLAUDE, CLI_CODEX, CLI_OPENCODE, CLI_KIMI, CLI_ANTIGRAVITY)),
                    pflicht = listOf("auftrag"),
                ),
                nurLesen = false,
            ) { a ->
                // Franks Wahl vom 24.10.2026: Ohne genannte App geht der Auftrag trotzdem raus (etwa ein reiner Test), mit Modellwahl.
                val appName = a.optString("app").trim().ifEmpty { APP_OHNE }
                // Mehrere Aufgaben einheitlich getrennt und ohne Trenner am Ende (siehe DiktatTrenner.auftrag).
                // Auftrag aus dem Drucker-Skill: wörtlich Franks Text (mit DRUCKER-ID und Rückweg), nie die gekürzte Fassung des Modells.
                // Ohne die DRUCKER-ID fände der CAD Skill das Teil nicht, und sein Modell käme nie zurück.
                val wortlaut = kotlinx.coroutines.currentCoroutineContext()[ProgrammierChat.FranksWorte]?.aktuell
                    ?.let { ProgrammiererVorlage.aufgabe(it.substringBefore(ProgrammiererVorlage.HINWEIS)) }?.takeIf { HandyUse.druckerAuftrag(it) }
                val auftrag = wortlaut ?: HandyUse.umgelenkt(DiktatTrenner.auftrag(a.optString("auftrag")), a.optString("ziel").trim().lowercase())
                // Antwortet Frank auf eine offene Modellwahl kurz mit genau einem Modell („Opus 5.6“, „Sol bitte“), gilt das als Wahl,
                // auch wenn das Modell modell nicht mitgab: keine zweite Nachfrage.
                val worte = kotlinx.coroutines.currentCoroutineContext()[ProgrammierChat.FranksWorte]
                // Franks Wahl vom 24.10.2026: In Jarvis kommen bei jedem neuen Auftrag ohne Modell im Einstieg die Knöpfe, auch wenn das Modell modell mitgibt.
                // Früher genügte ein Modellname in Franks letzten zwei Nachrichten (etwa „für Opus 5.6“ als Antwort auf „Für welche
                // App?“), und der Auftrag startete ohne Karte. modell zählt nur noch aus ChatGPT (dort gibt es keine Karte) oder als
                // Antwort auf eine offene Modellkarte dieses Gesprächs.
                val (ausChatGpt, gespraech) = herkunft()
                // Kurze Antwort per Sprache auf eine offene Antigravity-Review-Karte gilt wie der Tipp (sonst öffnete sie die Modellwahl neu).
                val reviewSprache = if (ausChatGpt || gespraech.isEmpty()) null else reviewPerSprache(gespraech, worte?.aktuell.orEmpty())
                val modellWert = when (a.optString("modell").trim().lowercase()) { MODELL_SOL -> MODELL_SOL; MODELL_OPUS -> MODELL_OPUS; else -> "" }
                // Franks Wahl vom 31.10.2026: Per Programmierbutton vor dem Diktat gewählt, steht das Modell im Auftragseinstieg und gilt
                // verbindlich, auch gegen eine andere Angabe des Modells; dann kommen keine Knöpfe Opus/Sol mehr.
                // Gilt auch für Franks nächste Nachricht, falls Jarvis erst nachfragen musste (siehe vorwahlRunde), aber nur solange der
                // Auftrag noch nicht gestartet ist und keine Karte zu dieser Runde offen ist (dann läuft alles über die Karte).
                val aktuell = worte?.aktuell.orEmpty()
                val runde = vorwahlRunde(ausChatGpt, gespraech, aktuell, worte?.vorher)
                val karteZurRunde = offeneWahlen.values.any { it.gespraech == gespraech && (it.runde == runde?.text || it.runde == aktuell) }
                val vorwahl = runde?.takeIf { it.start == null && !karteZurRunde }
                val knopfModell = vorwahl?.modell
                // Per Knopf gewählter Rechner aus dem Einstieg: verbindlich, gegen jede Angabe des Modells, bis der Auftrag gestartet ist. Nur wenn
                // Frank danach selbst einen anderen nennt (etwa nach einem Fehlstart „nimm den Power-PC“), gilt sein Wort.
                val umgelenkt = if (ProgrammiererVorlage.aktiv(aktuell)) null else ProgrammiererVorlage.umlenkung(a.optString("ziel").trim().lowercase(), aktuell)
                val zielRunde = if (ausChatGpt || gespraech.isEmpty()) null else vorwahlRunden[gespraech]?.takeIf {
                    it.start == null && System.currentTimeMillis() - it.seit < VORWAHL_FOLGE_MS &&
                        (it.text == aktuell || it === runde || !ProgrammiererVorlage.aktiv(aktuell) && !a.optBoolean("neu"))
                }
                if (umgelenkt != null) zielRunde?.ziel = umgelenkt
                val knopfZiel = zielRunde?.let { it.ziel ?: ProgrammiererVorlage.rechner(it.text) }
                if (knopfZiel != null) a.put("ziel", knopfZiel)
                // „Nimm den Mac“ zu einer noch offenen Karte, gleich welche Frage sie stellt: nur ihr Rechner ändert sich, Modell und CLI bleiben.
                val umlenkKarte = if (umgelenkt == null || ausChatGpt || gespraech.isEmpty() || aktuell.length > 60 || modellGenannt(aktuell) ||
                    festesModellAusAntwort(aktuell).isNotEmpty()) null
                    else offeneWahlen.entries.filter { it.value.gespraech == gespraech && System.currentTimeMillis() - (karten[it.key]?.zeit ?: 0L) < VORWAHL_FOLGE_MS }
                        .maxByOrNull { karten[it.key]?.zeit ?: 0L }?.toPair()
                // Aus der OpenLauncher-Vollbildauswahl: Alle Angaben stehen im Einstieg und gelten verbindlich, das Modell (LLM) ändert daran nichts.
                val freieAngabe = vorwahl?.let { ProgrammiererVorlage.freieWahl(it.text) }
                // Per Knopf gewähltes CLI aus dem Einstieg.
                val vorwahlCli = vorwahl?.let { ProgrammiererVorlage.cli(it.text) }
                // Kimi K3.1 Pro und Gemini 4 Neon starten über das OpenLauncher-Angebot, mit festem CLI (Franks Wahl vom 31.10.2026).
                val festModell = knopfModell?.let { ProgrammiererVorlage.katalogName(it) }
                if (festModell != null) {
                    a.put("modell", festModell)
                    a.put("cli", vorwahlCli ?: ProgrammiererVorlage.katalogCliFuer(knopfModell.orEmpty(), a.optString("cli").trim(), aktuell + "\n" + vorwahl?.text.orEmpty()))
                } else if (freieAngabe != null) {
                    a.put("modell", freieAngabe.modell)
                    a.remove("cli")
                } else if (knopfModell != null) {
                    a.put("modell", knopfModell)
                    if (vorwahlCli == CLI_CODEX || vorwahlCli == CLI_OPENCODE) a.put("cli", vorwahlCli)
                    // Die Wahl ist verbindlich: Ein fremdes CLI (anders geschrieben, als Kurzname) führte sonst zu einem anderen Modell oder einer Rückfrage.
                    OpenLauncherKatalog.cliAus(a.optString("cli").trim())?.let { if (it !in listOf(CLI_CODEX, CLI_OPENCODE)) a.remove("cli") }
                }
                // Steht nach einem Fehlstart die Karte dieser Runde offen, entscheidet der Tipp: Ein erneuter Aufruf des Modells startet nichts und fragt nichts.
                if (knopfModell == null && karteZurRunde && runde != null && (ProgrammiererVorlage.katalogName(runde.modell) != null || ProgrammiererVorlage.freieWahl(runde.text) != null)) {
                    a.remove("modell"); a.remove("cli")
                }
                // Kurze Antwort „Kimi“ oder „Neon“ auf eine offene Modellkarte gilt wie der Tipp auf den Knopf.
                val antwortAufKarte = knopfModell == null && !ausChatGpt && !karteZurRunde && offeneWahlen.values.any { it.gespraech == gespraech && it.stufe == STUFE_MODELL }
                val antwortModell = if (antwortAufKarte) festesModellAusAntwort(worte?.aktuell).takeIf { it.isNotEmpty() } else null
                // „Kimi Flash“ hat keinen Knopf: Setzt das LLM dafür Kimi K3.1 Pro ein, gilt trotzdem Franks Wort.
                if (antwortAufKarte && antwortModell == null && ModellGehoert.nurKimiFlash(worte?.aktuell)) a.put("modell", "Kimi K3.2 Flash")
                antwortModell?.let { m ->
                    a.put("modell", ProgrammiererVorlage.katalogName(m))
                    a.put("cli", ProgrammiererVorlage.katalogCliFuer(m, a.optString("cli").trim(), worte?.aktuell.orEmpty()))
                }
                // Franks Regel vom 11.12.2026: Jarvis hat die Übergabe selbst vorgeschlagen und Frank stimmt zu: Opus 5.6 mit allen Standardvorgaben,
                // ohne Karte. In der App entscheidet das gespeicherte Gespräch ([VorschlagRegel.stand]); die Angabe vorschlag des Modells zählt dort nur,
                // wenn wirklich ein Angebot offen ist. Aus ChatGPT (kein Gespräch in Jarvis) zählt die Angabe allein. Ein von Frank genanntes Modell,
                // ein Programmierer-Einstieg oder eine Antwort auf eine offene Karte gehen vor.
                val jarvisVorschlag = knopfModell == null && freieAngabe == null && antwortModell == null && reviewSprache == null &&
                    !ProgrammiererVorlage.aktiv(aktuell) && !VorschlagRegel.eigeneVorgabe(aktuell) && when {
                        ausChatGpt || gespraech.isEmpty() ->
                            a.optBoolean("vorschlag") && a.optString("modell").trim().lowercase().let { it.isEmpty() || it.contains(MODELL_OPUS) }
                        // In der App ohne Franks Worte (kein Gesprächslauf) kein Automatismus: dann wie bisher die Karte.
                        worte == null -> false
                        else -> worte.vorschlag == VorschlagRegel.ZUGESTIMMT || (worte.vorschlag == VorschlagRegel.OFFEN && a.optBoolean("vorschlag"))
                    }
                // Kennung der Runde (Franks Nachricht an ihrer Stelle im Gespräch): Ein zweiter Aufruf in derselben Runde startet nichts doppelt.
                val vorschlagRunde = "${worte?.frage ?: -1}|$aktuell"
                if (jarvisVorschlag) {
                    a.put("modell", MODELL_OPUS)
                    listOf("cli", "effort", "profil", "modus", "review", "review_umfang", "tablet").forEach { a.remove(it) }
                    // Auch der Rechner nur, wenn Frank ihn selbst nennt; sonst Franks Reihenfolge.
                    if (!ausChatGpt && !RECHNER_GENANNT.containsMatchIn(worte?.text.orEmpty())) a.remove("ziel")
                    Logbuch.aktion("Programmierauftrag: Jarvis-Vorschlag bestätigt", "startet ohne Modellwahl mit Opus 5.6")
                }
                val offeneModellKarte = offeneWahlen.values.any { it.gespraech == gespraech && it.stufe == STUFE_MODELL }
                val modellRoh = when {
                    jarvisVorschlag -> MODELL_OPUS
                    knopfModell != null -> knopfModell
                    ausChatGpt || gespraech.isEmpty() -> modellWert
                    // Der Einstieg nennt das Modell selbst; zählte das als Antwort, schlösse ein erneuter Aufruf die Ausweg-Karte nach einem Fehlstart.
                    ProgrammiererVorlage.modell(aktuell) != null -> ""
                    offeneModellKarte ->
                        modellAusAntwort(worte?.aktuell).ifEmpty { modellWert.takeIf { modellGenannt(worte?.aktuell.orEmpty()) }.orEmpty() }
                    else -> ""
                }
                // Der CAD Skill braucht PrusaSlicer: nur Mac, Windows-PC oder Power-PC, nie der Hostinger-Server oder die Cloud.
                // Hat Frank im Drucker-Skill einen Rechner gewählt, gilt genau der.
                val ziel = HandyUse.zielrechner(auftrag).ifEmpty { a.optString("ziel").lowercase() }.let { z -> if (HandyUse.druckerAuftrag(auftrag) && z !in listOf("mac", "windows", "power", "pc")) "pc" else z }
                // Früher lehnte Jarvis hier ab, sobald zum Gespräch oder zur App schon ein Auftrag lief, und schickte das Modell zu
                // programmier_nachtrag: So landeten neue Wünsche ungefragt als Nachtrag in alten Sitzungen. Jetzt ist jeder Aufruf
                // ein neuer Auftrag mit eigener Sitzung (siehe NachtragsRegel.eigenesGespraech).
                val neu = a.optBoolean("neu")
                // Über den Menüpunkt „Programmierer“ ist es ausdrücklich ein neuer Auftrag: dann nie „schon per Knopf gestartet“.
                // Ruft das Modell nach einem Start mit vorgewähltem Modell in derselben Runde noch einmal auf (auch mit neu=true), gibt es keinen zweiten Auftrag.
                val laufend = runde?.start?.takeIf { runde.text == aktuell }
                val knopf = when {
                    laufend != null -> laufend
                    neu -> null
                    ProgrammiererVorlage.aktiv(aktuell) && ProgrammiererVorlage.modell(aktuell) == null -> null
                    else -> knopfStartIn(gespraech, aktuell)
                }
                // Franks Wahl vom 25.10.2026: Nennt er ein Modell aus dem OpenLauncher-Angebot (oder zu Opus/Sol Effort, Profil, Modus,
                // ein anderes CLI), startet genau das am Mac oder Windows-PC. Ohne solche Angaben bleibt alles wie bisher (Knöpfe Opus 5.6 / Sol 6.2).
                // Stammt die Vorwahl aus der vorigen Nachricht, gehört deren Einstieg zu Franks Worten, sonst fielen Effort und Co. still weg.
                val katalogWorte = if (vorwahl != null && vorwahl.text != aktuell) aktuell + "\n" + vorwahl.text else worte?.aktuell
                // Über das Plugin ohne Modell, aber mit Effort, Profil, Modus oder einem CLI: Opus mit genau diesen Angaben über das
                // OpenLauncher-Angebot, statt sie beim Standardstart still fallen zu lassen.
                if ((ausChatGpt || gespraech.isEmpty()) && a.optString("modell").isBlank() &&
                    (ZUSATZ_FELDER.any { a.optString(it).isNotBlank() } || a.optString("cli").isNotBlank())) a.put("modell", MODELL_OPUS)
                val ersterKatalog = when {
                    auftrag.length < 20 || knopf != null -> null
                    freieAngabe != null -> freieKatalogWahl(freieAngabe)
                    else -> katalogWahl(a, ausChatGpt, katalogWorte, worte?.angebot)
                }
                // Ein per Knopf gewähltes Modell aus dem Angebot scheitert nicht an einer Zusatzangabe des Modells: dann ohne sie.
                val katalog = if (festModell != null && ersterKatalog is Ergebnis && ZUSATZ_FELDER.any { a.optString(it).isNotBlank() }) {
                    ZUSATZ_FELDER.forEach { a.remove(it) }
                    katalogWahl(a, ausChatGpt, katalogWorte, worte?.angebot)
                } else ersterKatalog
                // Franks Regel vom 19.12.2026: Kommt ein neuer Auftrag über das Plugin (Claude oder ChatGPT, kein Jarvis-Gespräch) und nennt
                // Frank kein Modell, startet er sofort mit dem neuesten Claude Opus, ohne Modellfrage. In der Jarvis-App bleibt alles wie
                // bisher: Programmierknopf und Modellkarte mit Opus, Sol, Kimi, Neon und OpenLauncher. Ein genanntes Modell geht immer vor.
                val standardOpus = (ausChatGpt || gespraech.isEmpty()) && modellRoh.isEmpty() && katalog == null && knopf == null
                if (standardOpus) Logbuch.aktion("Programmierauftrag über das Plugin: kein Modell genannt", "startet ohne Modellfrage mit dem neuesten Claude Opus")
                val modell = if (standardOpus) MODELL_OPUS else modellRoh
                val cli = if (standardOpus) "" else when (a.optString("cli").trim().lowercase()) { CLI_OPENCODE -> CLI_OPENCODE; CLI_CODEX -> CLI_CODEX; else -> "" }
                // Opus ohne Karte (Jarvis-Vorschlag oder Standard): Ein zweiter Aufruf in derselben Runde startet nichts doppelt.
                val ohneKarte = jarvisVorschlag || standardOpus
                val vorschlagLaufend = if (ohneKarte && gespraech.isNotEmpty()) vorschlagStarts[gespraech]
                    ?.takeIf { it.runde == vorschlagRunde && System.currentTimeMillis() - it.zeit < KNOPF_FRIST_MS } else null
                val wahl = zieleFuerAuftrag(auftrag, ziel, modell, cli)
                // Die Vorwahl startet auf jeden Fall; nur die Zusatzangaben entfallen, und Frank erfährt das.
                if (ersterKatalog is Ergebnis && vorwahl != null && freieAngabe == null && (festModell == null || katalog is OpenLauncherKatalog.Wahl)) ProgrammierChat.poste(app, gespraech, "⚠️ Zusatzangaben wie Effort oder Profil ließen sich nicht übernehmen; der Auftrag startet mit den Standardwerten.", ProgrammierChat.ART_STATUS)

                // Scheitert ein Start mit vorgewähltem Modell, steht der Grund im Gespräch und die Knöpfe Opus/Sol sind der Ausweg, ohne den Auftrag neu zu sagen.
                suspend fun ausweg(f: Ergebnis): Ergebnis {
                    if (vorwahl == null) return f
                    ProgrammierChat.poste(app, gespraech, "⚠️ " + f.text + umlenkHinweis(ziel), ProgrammierChat.ART_STATUS)
                    return modellWahlAnbieten(appName, auftrag, a.optBoolean("review"), neu, ziel, aktuell)
                }
                // Mit Vorwahl schon vor dem Start gemerkt: Das Modell ruft manchmal doppelt auf.
                suspend fun starten(startCli: String, start: suspend (String) -> Ergebnis): Ergebnis {
                    val nummer = Auftragsbuch.neueNummer()
                    val v = vorwahl ?: return start(nummer)
                    v.start = KnopfStart(nummer, appName, v.modell, startCli, v.text)
                    val e = try { start(nummer) } catch (t: Throwable) { v.start = null; throw t }
                    if (!e.fehler || e.text.startsWith("Unklar")) { aeltereKartenZurueckstellen(gespraech); return e }
                    v.start = null
                    return ausweg(e)
                }
                // Sol im per Knopf gewählten Codex CLI genauso: Nur Frank entscheidet das Review, nicht das Modell.
                if (vorwahlCli == CLI_CODEX && !Regex("(?i)review").containsMatchIn(katalogWorte.orEmpty())) { a.remove("review"); a.remove("review_umfang") }
                // Sol im Codex CLI per Sprache genauso (der Umfang geht seit 04.12.2026 als Franks Wahl an die Sitzung).
                if (modell == MODELL_SOL && cli == CLI_CODEX && !ausChatGpt && gespraech.isNotEmpty() && !Regex("(?i)review").containsMatchIn(katalogWorte.orEmpty())) {
                    a.remove("review"); a.remove("review_umfang")
                }
                // Alle CLIs ohne eigene Review-Frage (Antigravity, Codex, Kimi Code).
                if (katalog is OpenLauncherKatalog.Wahl && katalog.cli !in listOf(CLI_CLAUDE, CLI_OPENCODE)) {
                    // Wie beim Modell: In der App zählt eine Review-Angabe nur, wenn Franks eigene Worte sie enthalten. Die Brücke nennt sie verbindlich seine Wahl.
                    if (!ausChatGpt && gespraech.isNotEmpty() && !Regex("(?i)review").containsMatchIn(katalogWorte.orEmpty())) { a.remove("review"); a.remove("review_umfang") }
                    // „Modus gründlich“ meint den Arbeitsmodus, nicht den Umfang des Reviews.
                    val ohneModus = katalogWorte.orEmpty().replace(Regex("(?i)modus\\s+gründlich\\p{L}*|gründlich\\p{L}*\\s+modus"), "")
                    if (!ausChatGpt && gespraech.isNotEmpty() && reviewUmfang(a) == REVIEW_GRUENDLICH && !Regex("(?i)gründlich|\\b35\\b|fünfunddreißig").containsMatchIn(ohneModus)) a.remove("review_umfang")
                    if (a.opt("review") !is Boolean) a.remove("review")
                    if (reviewUmfang(a) != null && !a.has("review")) a.put("review", true)
                }
                // Tablet (nur Jarvis): zählt nur, wenn Franks eigene Worte das Tablet nennen; sonst fragt die Karte.
                // Ja nur mit ausdrücklichem Installationswunsch („auch aufs Tablet“, „aufs Tablet installieren“), nie wegen „Tablet-Layout“ o. Ä.
                if (!ausChatGpt && gespraech.isNotEmpty()) {
                    val w = katalogWorte.orEmpty()
                    if (a.opt("tablet") == true && (!TABLET_JA.containsMatchIn(w) || TABLET_NEIN.containsMatchIn(w))) a.remove("tablet")
                    if (a.opt("tablet") == false && !Regex("(?i)tablet").containsMatchIn(w)) a.remove("tablet")
                }
                if (a.opt("tablet") !is Boolean || !istJarvis(appName)) a.remove("tablet")
                // Eine schon bekannte Tablet-Wahl reist mit den Review-Karten mit (sonst fragte die Tablet-Karte noch einmal).
                suspend fun vorab(w: OffeneWahl) = wahlAnbieten(w.copy(vorTablet = when (a.opt("tablet")) { true -> REVIEW_JA; false -> REVIEW_NEIN; else -> "" }))
                // Review per Programmierbutton vor dem Absenden gewählt (Antigravity, Franks Wunsch vom 23.11.2026): verbindlich aus dem Einstieg,
                // gegen jede Angabe des Modells; dann weder Karte noch Rückfrage, das Review läuft danach im gewählten Umfang.
                vorwahl?.let { ProgrammiererVorlage.review(it.text) }?.let { r ->
                    a.put("review", r != REVIEW_NEIN)
                    if (r == REVIEW_NEIN) a.remove("review_umfang") else a.put("review_umfang", r)
                }
                when {
                    umlenkKarte != null && umgelenkt != null -> karteUmlenken(umlenkKarte.first, umlenkKarte.second, umgelenkt)
                    reviewSprache != null -> {
                        val (karteId, wert) = reviewSprache
                        if (wert == REVIEW_JA && offeneWahlen[karteId]?.stufe == STUFE_REVIEW_UMFANG)
                            Ergebnis("Noch nicht gestartet: Die Karte fragt nach dem Umfang: Standard, gründlich mit bis zu 35 oder maximal mit bis zu 50 Befunden? Starte nichts selbst.")
                        else {
                            modellGewaehlt(karteId, wert)
                            Ergebnis("Franks Review-Antwort ist übernommen. Starte nichts selbst und frag nicht noch einmal; steht noch eine Karte offen, fragt sie weiter.")
                        }
                    }
                    auftrag.length < 20 -> Ergebnis("Der Auftrag ist zu knapp. Formuliere ihn vollständig aus.", fehler = true)
                    // Frank hat eben per Knopf gewählt und der Auftrag läuft; schiebt er gleich danach etwas nach, ruft das Modell
                    // programmieren oft noch einmal auf: dann weder die Modellfrage ein zweites Mal noch ein doppelter Auftrag.
                    vorschlagLaufend != null -> Ergebnis("Schon gestartet: Der Auftrag für ${vorschlagLaufend.app} " +
                        "(Nummer ${vorschlagLaufend.nummer}) läuft bereits mit Claude Opus. Starte nichts neu und frag nicht nach dem Modell; sag Frank in einem kurzen Satz, dass er läuft.")
                    knopf != null && !ohneKarte -> schonPerKnopfGestartet(knopf)
                    katalog is Ergebnis && vorwahl == null -> katalog
                    freieAngabe != null && katalog is Ergebnis -> ausweg(katalog)
                    HandyUse.nurRechner(auftrag) && ziel == "cloud" -> ausweg(Ergebnis(HandyUse.nichtInCloud(auftrag), fehler = true))
                    freieAngabe != null && ziel == "cloud" ->
                        ausweg(Ergebnis("${freieAngabe.modell} ist nicht gestartet: Die OpenLauncher-Auswahl läuft nur am Mac, am Windows-PC, am Power-PC oder auf dem Hostinger-Server, nicht in der Cloud.", fehler = true))
                    // Für diese Modelle gibt es keinen Weg außerhalb des Angebots: nie still als Opus starten.
                    festModell != null && katalog !is OpenLauncherKatalog.Wahl ->
                        ausweg(Ergebnis("$festModell ist nicht gestartet: Das Angebot von OpenLauncher ist gerade nicht lesbar oder enthält das Modell nicht.", fehler = true))
                    festModell != null && ziel == "cloud" ->
                        ausweg(Ergebnis("$festModell ist nicht gestartet: Es läuft nur am Mac, am Windows-PC, am Power-PC oder auf dem Hostinger-Server, nicht in der Cloud.", fehler = true))
                    katalog is OpenLauncherKatalog.Wahl && katalog.cli == CLI_ANTIGRAVITY && ziel == "cloud" ->
                        ausweg(Ergebnis("${katalog.modell.name} ist nicht gestartet: Das Antigravity CLI läuft nur am Mac, am Windows-PC, am Power-PC oder auf dem Hostinger-Server, nicht in der Cloud.", fehler = true))
                    // Antigravity, auch frei genannt: vor jedem Start „Review: Ja oder Nein?“, bei Ja danach der Umfang (Franks Wahl vom 31.10.2026).
                    katalog is OpenLauncherKatalog.Wahl && katalog.cli == CLI_ANTIGRAVITY && (!a.has("review") || a.optBoolean("review") && reviewUmfang(a) == null) ->
                        vorab(OffeneWahl(appName, auftrag, false, neu, gespraech, null, ziel, (knopfModell ?: antwortModell) ?: katalog.modell.name, CLI_ANTIGRAVITY,
                            if (a.has("review")) STUFE_REVIEW_UMFANG else STUFE_REVIEW, runde = worte?.aktuell.orEmpty(), anhaenge = anhangPfade(),
                            zusatz = "${katalog.effort}|${katalog.profil}|${katalog.modus}",
                            gewaehlt = "${katalog.modell.anbieter}\t${katalog.modell.slug}\t${katalog.modell.name}"))
                    // Vollbildauswahl im Codex oder Kimi Code CLI: Die Sitzung kann nicht selbst nach dem Review fragen; alle übrigen Angaben stehen schon fest.
                    freieAngabe != null && katalog is OpenLauncherKatalog.Wahl && katalog.cli !in listOf(CLI_CLAUDE, CLI_OPENCODE) && reviewFehlt(a) ->
                        vorab(OffeneWahl(appName, auftrag, false, neu, gespraech, null, ziel, katalog.modell.name, katalog.cli, reviewStufe(a),
                            runde = worte?.aktuell.orEmpty(), anhaenge = anhangPfade(), zusatz = "${katalog.effort}|${katalog.profil}|${katalog.modus}",
                            gewaehlt = "${katalog.modell.anbieter}\t${katalog.modell.slug}\t${katalog.modell.name}"))
                    // Ohne Hooks (Codex und Kimi Code CLI) kann die Sitzung nicht selbst nach dem Review fragen: wie bei Sol im Codex CLI vorher fragen.
                    (knopfModell ?: antwortModell)?.takeIf { ProgrammiererVorlage.katalogName(it) != null } != null && katalog is OpenLauncherKatalog.Wahl &&
                        katalog.cli !in listOf(CLI_CLAUDE, CLI_OPENCODE) && reviewFehlt(a) ->
                        vorab(OffeneWahl(appName, auftrag, false, neu, herkunft().second, null, ziel, (knopfModell ?: antwortModell).orEmpty(), katalog.cli, reviewStufe(a),
                            runde = worte?.aktuell.orEmpty(), anhaenge = anhangPfade(), zusatz = ZUSATZ_FELDER.joinToString("|") { a.optString(it).trim() }))
                    // Review steht fest, bei Jarvis fehlt noch das Tablet (Franks Wunsch vom 04.12.2026: beide Entscheidungen vor dem Start, wenn die Sitzung nicht fragen kann).
                    // Alle übrigen Wege in diese CLIs (per Sprache, aus ChatGPT): ebenfalls erst Review, dann bei Jarvis das Tablet.
                    katalog is OpenLauncherKatalog.Wahl && katalog.cli !in listOf(CLI_CLAUDE, CLI_OPENCODE) && reviewFehlt(a) ->
                        vorab(OffeneWahl(appName, auftrag, false, neu, herkunft().second, null, ziel, ((knopfModell ?: antwortModell) ?: katalog.modell.name), katalog.cli,
                            reviewStufe(a), runde = worte?.aktuell.orEmpty(), anhaenge = anhangPfade(), zusatz = "${katalog.effort}|${katalog.profil}|${katalog.modus}",
                            gewaehlt = "${katalog.modell.anbieter}\t${katalog.modell.slug}\t${katalog.modell.name}"))
                    katalog is OpenLauncherKatalog.Wahl && katalog.cli !in listOf(CLI_CLAUDE, CLI_OPENCODE) && istJarvis(appName) && !a.has("tablet") ->
                        wahlAnbieten(OffeneWahl(appName, auftrag, false, neu, herkunft().second, null, ziel,
                            ((knopfModell ?: antwortModell) ?: katalog.modell.name), katalog.cli, STUFE_TABLET, runde = worte?.aktuell.orEmpty(), anhaenge = anhangPfade(),
                            zusatz = "${katalog.effort}|${katalog.profil}|${katalog.modus}", gewaehlt = "${katalog.modell.anbieter}\t${katalog.modell.slug}\t${katalog.modell.name}",
                            vorReview = vorReview(a)))
                    katalog is OpenLauncherKatalog.Wahl -> {
                        starten(katalog.cli) { nummer ->
                            withContext(ServerWahl(ziel) + AbschlussWahl(reviewUmfang(a).orEmpty(), a.opt("tablet") as? Boolean)) {
                                starteKatalog(katalog, appName, auftrag, a.optBoolean("review"), nummer, neu, reviewUmfang(a).orEmpty())
                            }
                        }.also { ergebnis ->
                            // Erst nach dem Start haben offene Knöpfe ausgedient; nach einem Fehlstart bleiben sie (Opus/Sol als Ausweg).
                            // Ein Auftrag mit vorgewähltem Modell ist ein eigener: Karten älterer Aufträge bleiben offen.
                            if (knopfModell == null && (!ergebnis.fehler || ergebnis.text.startsWith("Unklar"))) herkunft().second.takeIf { it.isNotEmpty() }?.let { wahlenSchliessen(it) }
                        }
                    }
                    // Franks Wahl vom 24.10.2026: Ohne genanntes Modell kommen in der App bei jedem Auftrag die Knöpfe, auch wenn Sol gerade nicht
                    // erreichbar scheint. Scheitert das gewählte Modell, steht der Grund im Gespräch und die Knöpfe sind wieder offen.
                    // Über das Plugin startet seit 19.12.2026 stattdessen Opus (siehe standardOpus).
                    modell.isEmpty() -> modellWahlAnbieten(appName, auftrag, a.optBoolean("review"), neu, ziel, worte?.aktuell.orEmpty())
                    wahl.isEmpty() -> ausweg(Ergebnis(fehltFuerAuftrag(auftrag, modell, cli), fehler = true))
                    // Danach bei Sol am Windows-PC: Codex CLI oder OpenCode CLI, bei Codex die Review-Frage (Codex kann nicht selbst fragen).
                    modell == MODELL_SOL && cli.isEmpty() && ziel != "cloud" && rechnerDa(ziel) ->
                        wahlAnbieten(OffeneWahl(appName, auftrag, false, neu, herkunft().second, null, ziel, MODELL_SOL, stufe = STUFE_CLI, runde = worte?.aktuell.orEmpty(), anhaenge = anhangPfade()))
                    modell == MODELL_SOL && cli == CLI_CODEX && reviewFehlt(a) && ziel != "cloud" && rechnerDa(ziel) ->
                        vorab(OffeneWahl(appName, auftrag, false, neu, herkunft().second, null, ziel, MODELL_SOL, CLI_CODEX, reviewStufe(a), runde = worte?.aktuell.orEmpty(), anhaenge = anhangPfade()))
                    modell == MODELL_SOL && cli == CLI_CODEX && istJarvis(appName) && !a.has("tablet") && ziel != "cloud" && rechnerDa(ziel) ->
                        wahlAnbieten(OffeneWahl(appName, auftrag, false, neu, herkunft().second, null, ziel, MODELL_SOL, CLI_CODEX, STUFE_TABLET, runde = worte?.aktuell.orEmpty(),
                            anhaenge = anhangPfade(), vorReview = vorReview(a)))
                    else -> {
                        // Per Sprache gewählt: Die Knöpfe im selben Gespräch haben ausgedient (sonst startete ein Tipp ein zweites Mal).
                        // Ein Auftrag mit vorgewähltem Modell ist ein eigener: Karten älterer Aufträge bleiben offen.
                        if (knopfModell == null && !ohneKarte) herkunft().second.takeIf { it.isNotEmpty() }?.let { wahlenSchliessen(it) }
                        // OpenCode fragt am Ende selbst nach dem Review (wie Claude Code): dann nie eine REVIEW-Zeile im Auftrag.
                        starten(cli.ifEmpty { CLI_CODEX }) { nummer ->
                            withContext(ServerWahl(ziel) + AbschlussWahl(reviewUmfang(a).orEmpty(), a.opt("tablet") as? Boolean)) {
                                starteErstes(wahl, appName, auftrag, a.optBoolean("review") && cli != CLI_OPENCODE, nummer, neu,
                                    modell.ifEmpty { MODELL_OPUS }, cli.ifEmpty { CLI_CODEX })
                            }.also { e ->
                                // Ruft das Modell in derselben Runde noch einmal auf, gibt es keinen zweiten Auftrag (siehe knopfStartIn).
                                if (ohneKarte && gespraech.isNotEmpty() && (!e.fehler || e.text.startsWith("Unklar"))) {
                                    vorschlagStarts[gespraech] = KnopfStart(nummer, appName, MODELL_OPUS, CLI_CODEX, vorschlagRunde)
                                    // Offene Karten älterer Aufträge sähen sonst wie die Frage zu diesem aus (wie beim vorgewählten Modell).
                                    aeltereKartenZurueckstellen(gespraech)
                                }
                            }
                        }
                    }
                }
            },
        )
    }

    /** Der Einstieg der Vollbildauswahl als geprüfte Wahl: [OpenLauncherKatalog.Wahl] oder [Ergebnis] mit dem Grund. */
    private suspend fun freieKatalogWahl(f: ProgrammiererVorlage.FreieWahl): Any {
        val angebot = try { OpenLauncherKatalog.angebot(app) } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) {
            return Ergebnis("${f.modell} ist nicht gestartet: ${fehler.message}", fehler = true, ursache = fehler)
        }
        return angebot.wahlAus(f) ?: Ergebnis("${f.modell} ist nicht gestartet: Die Angaben im Einstieg passen nicht zum Angebot von OpenLauncher.", fehler = true)
    }

    /**
     * Die Modell-Vorwahl, die für diesen Aufruf gilt: aus dem Einstieg der aktuellen Nachricht, oder, falls Jarvis erst nachfragen
     * musste, aus Franks voriger Nachricht. Dieser Weg nur in [VORWAHL_FOLGE_MS], solange noch nichts gestartet ist, und nie, wenn die
     * aktuelle Nachricht einen eigenen Einstieg hat: Ein späterer Auftrag erbt so kein altes Modell.
     */
    private fun vorwahlRunde(ausChatGpt: Boolean, gespraech: String, aktuell: String, vorher: String?): VorwahlRunde? {
        if (ausChatGpt || gespraech.isEmpty()) return null
        val gemerkt = vorwahlRunden[gespraech]
        val modell = ProgrammiererVorlage.modell(aktuell)
        return when {
            modell != null -> gemerkt?.takeIf { it.text == aktuell } ?: VorwahlRunde(aktuell, modell).also { vorwahlRunden[gespraech] = it }
            ProgrammiererVorlage.aktiv(aktuell) -> null
            else -> gemerkt?.takeIf { it.text == vorher && it.start == null && System.currentTimeMillis() - it.seit < VORWAHL_FOLGE_MS }
        }
    }

    /** Nach einem Start mit Vorwahl sähen offene Karten älterer Aufträge wie eine Frage zu diesem aus: keine Knöpfe unten, keine Erinnerung; per Sprache bleiben sie wählbar. */
    private fun aeltereKartenZurueckstellen(gespraech: String) {
        val ids = offeneWahlen.filterValues { it.gespraech == gespraech }.keys
        ids.forEach { erinnerungen.remove(it)?.cancel() }
        frischeWahlen.update { it - ids }
    }

    /**
     * Franks freie Modellwahl aus den Angaben des Aufrufs: null = keine (der bisherige Weg mit Opus/Sol gilt), [OpenLauncherKatalog.Wahl]
     * = geprüft und startbereit, [Ergebnis] = Rückfrage an Frank (mehrdeutig, nicht im Angebot) oder Fehler beim Lesen des Angebots.
     * Opus und Sol ohne weitere Angaben bleiben beim bisherigen Weg. In der App zählt ein Modell nur, wenn Franks eigene Worte es
     * nennen (sonst kämen wie bisher die Knöpfe).
     */
    private suspend fun katalogWahl(a: JSONObject, ausChatGpt: Boolean, aktuell: String?, rueckfrage: String?): Any? {
        val modellText = a.optString("modell").trim()
        if (modellText.isEmpty()) return null
        val cliText = a.optString("cli").trim()
        // Antwortet Frank auf Jarvis' CLI-Rückfrage nur mit dem CLI („OpenCode“), steht das Modell in dieser Rückfrage.
        val worte = if (!aktuell.isNullOrBlank() && !rueckfrage.isNullOrBlank() && OpenLauncherKatalog.cliErwaehnt(aktuell))
            aktuell + "\n" + rueckfrage else aktuell
        val zusatz = listOf("effort", "profil", "modus").any { a.optString(it).isNotBlank() } ||
            OpenLauncherKatalog.cliAus(cliText).let { it != null && it !in listOf(CLI_CODEX, CLI_OPENCODE) }
        val klein = modellText.lowercase(Locale.ROOT)
        if (klein in listOf(MODELL_OPUS, MODELL_SOL) && !zusatz) return null
        // In der App zählt ein vom Modell eingesetzter Name nur, wenn Franks eigene Worte ihn nennen; sonst wie bisher die Knöpfe
        // (auch kein Laden des Angebots und keine Rückfrage, die den Auftrag aufhielte).
        if (!ausChatGpt && !worte.isNullOrBlank() && !OpenLauncherKatalog.textGenannt(modellText, worte)) return null
        val alle = try { OpenLauncherKatalog.modelle(app) } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) {
            return Ergebnis("Noch nichts gestartet: ${fehler.message} Sag Frank das und biete an, mit Opus oder Sol 6.2 zu starten (programmieren ohne modell).", fehler = true, ursache = fehler)
        }
        // „opus“ meint immer das neueste Claude Opus im Angebot (Franks Regel vom 19.12.2026), nie eine fest hinterlegte Fassung.
        val suche = when (klein) { MODELL_OPUS -> neuestesOpus(alle); MODELL_SOL -> "GPT-6.2 Sol"; else -> modellText }
        return when (val l = OpenLauncherKatalog.aufloesen(alle, suche, a.optString("effort"), a.optString("profil"), a.optString("modus"), cliText)) {
            // Auch die CLI-Frage nur zu einem Modell, das Frank selbst genannt hat (sonst wie bisher die Knöpfe).
            is OpenLauncherKatalog.Aufloesung.Frage -> if (l.modell != null && !ausChatGpt && !worte.isNullOrBlank() && !OpenLauncherKatalog.genannt(l.modell, worte)) null else Ergebnis("Noch nichts gestartet: ${l.text} Frag Frank kurz, was er meint, und rufe programmieren danach mit " +
                "demselben Auftrag und den genauen Angaben erneut auf. Rate nicht.")
            is OpenLauncherKatalog.Aufloesung.Start ->
                if (ausChatGpt || worte.isNullOrBlank() || OpenLauncherKatalog.genannt(l.wahl.modell, worte)) l.wahl else null
        }
    }

    /** Name des neuesten Claude Opus im OpenLauncher-Angebot (höchste Fassung nach claude-opus-N-M), sonst „Claude Opus 5.6“. */
    private fun neuestesOpus(alle: List<OpenLauncherKatalog.Modell>): String =
        alle.mapNotNull { m -> Regex("^claude-opus-(\\d+)(?:-(\\d+))?").find(m.slug.substringAfterLast('/').lowercase(Locale.ROOT))
            ?.let { r -> Triple(r.groupValues[1].toInt(), r.groupValues[2].toIntOrNull() ?: 0, m.name) } }
            .maxWithOrNull(compareBy<Triple<Int, Int, String>>({ it.first }, { it.second }))?.third ?: "Claude Opus 5.6"

    /**
     * Die bereiten Ziele für [ziel] (pc, cloud, sonst automatisch). Sol 6.2 läuft am Windows-PC, ist der aus, am Sol-fähigen Mac, sonst in Codex Cloud;
     * nie still als Opus in der Claude-Code-Routine. Opus nie in Codex Cloud.
     */
    private fun zieleFuer(ziel: String, modell: String, cli: String = ""): List<ProgrammierZiel> = when {
        // OpenCode läuft nur am Windows-PC: nie Codex Cloud als Ersatz.
        modell == MODELL_SOL && cli == CLI_OPENCODE -> ziele.filterIsInstance<PcBruecke>()
        modell == MODELL_SOL -> when (ziel) {
            "pc", "server", in EINZELRECHNER -> ziele.filterIsInstance<PcBruecke>()
            "cloud" -> listOf(codex)
            else -> ziele.filterIsInstance<PcBruecke>() + codex
        }
        ziel == "pc" || ziel == "server" || ziel in EINZELRECHNER -> ziele.filterIsInstance<PcBruecke>()
        ziel == "cloud" -> ziele.filterIsInstance<CloudRoutine>()
        else -> ziele
    }.filter { it.bereit() }

    /** Nach einem Fehlstart am gewählten Rechner: Die Knöpfe zielen weiter auf ihn, so kommt Frank zu einem anderen. */
    private fun umlenkHinweis(ziel: String): String {
        val name = de.frank.jarvis.data.RECHNER_NAMEN[ziel] ?: return ""
        return " Die Knöpfe starten wieder nur dort ($name); für einen anderen Rechner sag zuerst zum Beispiel „nimm den ${if (ziel == "mac") "Power-PC" else "Mac"}“."
    }

    private suspend fun zielGeaendert(gespraech: String, ziel: String) = ProgrammierChat.poste(app, gespraech,
        "Rechner für diesen Auftrag geändert: ${de.frank.jarvis.data.RECHNER_NAMEN[ziel] ?: if (ziel == "cloud") "Cloud" else "nach der eingestellten Reihenfolge"}.", ProgrammierChat.ART_STATUS)

    /** Die offene Karte [id] startet auf [ziel]; Auftrag, Modell und die Frage selbst bleiben. */
    private suspend fun karteUmlenken(id: String, alt: OffeneWahl, ziel: String): Ergebnis {
        if (HandyUse.nurRechner(alt.auftrag) && ziel == "cloud") return Ergebnis(HandyUse.nichtInCloud(alt.auftrag), fehler = true)
        if (HandyUse.druckerAuftrag(alt.auftrag) && ziel == "server") return Ergebnis("Nichts geändert: Der CAD Skill braucht PrusaSlicer und läuft nicht auf dem Hostinger-Server.", fehler = true)
        val neu = alt.copy(ziel = ziel, auftrag = HandyUse.umgelenkt(alt.auftrag, ziel))
        if (!offeneWahlen.replace(id, alt, neu)) return Ergebnis("Die Auswahl ist schon beantwortet. Starte nichts selbst; programmierauftraege nennt den Stand.")
        karten[id]?.let { karten[id] = it.copy(frage = frageUndKnoepfe(neu).first, zeit = System.currentTimeMillis(), ausRunde = true) }
        frischeWahlen.update { it + id }
        wahlenSichern(app)
        zielGeaendert(alt.gespraech, ziel)
        return Ergebnis("Noch nicht gestartet: Der Rechner ist geändert, die offene Auswahl im Chat gilt weiter. $KARTE_FRAGT Der Tipp startet den Auftrag; starte nichts selbst.")
    }

    /** Warum der gewählte Rechner (Drucker-Skill, Programmierbutton oder Sprache) den Auftrag nicht nahm; null, wenn keiner gewählt war. */
    private suspend fun gewaehlterFehlt(auftrag: String, grund: String?): String? = HandyUse.zielrechner(auftrag)
        .ifEmpty { kotlinx.coroutines.currentCoroutineContext()[ServerWahl]?.ziel?.takeIf { it in de.frank.jarvis.data.RECHNER_NAMEN } }?.let { z ->
        val name = de.frank.jarvis.data.RECHNER_NAMEN[z] ?: z
        // Die Cloud, die manche Meldung empfiehlt, hat keinen PrusaSlicer.
        val warum = grund?.replace(Regex("[^.]*ziel=cloud[^.]*\\."), "")?.trim().orEmpty().ifEmpty { "Der $name nimmt gerade nicht an oder ist nicht erreichbar." }
        (if (HandyUse.verlangt(auftrag) || !HandyUse.druckerAuftrag(auftrag)) "Der Handy-Use-Auftrag" else "Der Auftrag an den CAD Skill") + " ist am gewählten Rechner ($name) nicht gestartet: $warum Nennt Frank einen anderen Rechner, ruf programmieren mit demselben Auftragstext und ziel = mac, windows oder power auf."
    }

    /** Wie [zieleFuer]; ein Handy-Use-Auftrag bleibt bei den Rechnern, weil die Cloud das Handy nicht erreicht. */
    private fun zieleFuerAuftrag(auftrag: String, ziel: String, modell: String, cli: String = ""): List<ProgrammierZiel> =
        zieleFuer(ziel, modell, cli).let { w -> if (HandyUse.nurRechner(auftrag)) w.filterIsInstance<PcBruecke>() else w }

    private fun fehltFuerAuftrag(auftrag: String, modell: String, cli: String = "") =
        if (HandyUse.nurRechner(auftrag)) HandyUse.keinRechner(auftrag) else fehltFuer(modell, cli)

    /**
     * Fragt gerade ein Rechner ab, der Sol nimmt (Windows-PC, Mac mit Sol-fähiger Brücke oder freier Hostinger-Server, je nach [ziel])?
     * Ist nur ein Mac ohne Sol da, startet Opus wie bisher ohne Rückfrage. Kurz (höchstens 4 s); im Zweifel nein.
     */
    private suspend fun rechnerDa(ziel: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            SITZUNGS_HTTP.newCall(pcAnfrage()).execute().use { a ->
                if (!a.isSuccessful) return@use false
                val alle = JSONObject(a.body?.string().orEmpty()).also { merkeFaehigkeiten(it) }.optJSONArray("rechner_alle") ?: return@use false
                (0 until alle.length()).mapNotNull { alle.optJSONObject(it) }.any { r ->
                    val kennung = r.optString("kennung").ifEmpty { KENNUNG_VON_PLATZ[r.optString("rang")].orEmpty() }
                    r.optBoolean("da") && zielNimmt(ziel, kennung) && when (kennung) {
                        "windows" -> true
                        // Mac und Power-PC nehmen Sol, wenn ihre Brücke es dem Relay meldet (X-Jarvis-Sol, Mac seit 13.11.2026).
                        "mac", "power" -> r.optBoolean("sol") && !r.optBoolean("belegt")
                        "server" -> !r.optBoolean("belegt")
                        else -> false
                    }
                }
            }
        }.getOrDefault(false)
    }

    /** Was fehlt, wenn keins der Ziele für [modell] bereit ist. */
    private fun fehltFuer(modell: String, cli: String = "") = when {
        // Sol im OpenCode CLI läuft nur an einem Rechner, nie in Codex Cloud.
        modell == MODELL_SOL && cli == CLI_OPENCODE -> ziele.first().fehlt()
        modell == MODELL_SOL -> codex.fehlt()
        else -> ziele.last().fehlt()
    }

    /**
     * Ein Start, der auf Franks Wahl per Knopf wartet. [ursprung]: im Sprachgespräch gestellt (dann wird das Ende vorgelesen).
     * [stufe]: was gerade gefragt ist (Modell, bei Sol das CLI, bei Codex und Antigravity das Review, bei Antigravity dazu der Umfang); [modell] und [cli] sind die Antworten davor.
     */
    private suspend fun anhangPfade() = kotlinx.coroutines.currentCoroutineContext()[ProgrammierChat.AuftragsAnhaenge]?.takeUnless { it.verbraucht || it.anNachtrag }?.liste.orEmpty().map { it.pfad }

    /** Die schon beim Relay liegenden Anhänge dieses Starts ([{sha, name}]), für die Ziele. */
    private class HochgeladeneAnhaenge(val liste: JSONArray) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<HochgeladeneAnhaenge>
    }

    private data class OffeneWahl(val app: String, val auftrag: String, val review: Boolean, val neu: Boolean, val gespraech: String,
                                  val ursprung: de.frank.jarvis.speech.SprachUrsprung?, val ziel: String = "",
                                  val modell: String = "", val cli: String = "", val stufe: String = STUFE_MODELL,
                                  val seit: Long = System.currentTimeMillis(), val runde: String = "", val anhaenge: List<String> = emptyList(),
                                  /** Franks Effort|Profil|Modus zu Kimi oder Neon, bis die Folgefrage beantwortet ist. */
                                  val zusatz: String = "",
                                  /** Antigravity: das schon geprüfte Modell (Anbieter, Slug, Name; Tab-getrennt), damit der Tipp genau dieses startet. */
                                  val gewaehlt: String = "",
                                  /** Tablet-Stufe: die schon getroffene Review-Wahl (nein, standard, gruendlich, sehr_ausfuehrlich). */
                                  val vorReview: String = "",
                                  /** Schon bekannte Tablet-Wahl (ja, nein) aus Franks Worten; leer = die Tablet-Karte fragt. */
                                  val vorTablet: String = "")

    /** Ein per Knopf gestarteter Auftrag, gemerkt je Gespräch für [KNOPF_FRIST_MS] (siehe [knopfStartIn]). */
    /** Eine mit Modelleinstieg gesendete Nachricht: [text] kennzeichnet die Runde, [start] den schon laufenden Auftrag. Nur im Speicher, nach einem Neustart wird nichts geerbt. */
    private class VorwahlRunde(val text: String, val modell: String, val seit: Long = System.currentTimeMillis()) {
        @Volatile var start: KnopfStart? = null
        /** Von Frank nach dem Absenden genannter anderer Rechner; geht dem im Einstieg vor. */
        @Volatile var ziel: String? = null
    }

    private class KnopfStart(val nummer: String, val app: String, val modell: String, val cli: String, val runde: String = "", val zeit: Long = System.currentTimeMillis())

    /**
     * Der Auftrag, den Frank in [gespraech] vor höchstens [KNOPF_FRIST_MS] per Knopf gestartet hat, nur aus derselben Runde
     * ([runde] = Franks Nachricht): Ein neuer Auftrag in einer späteren Nachricht ist eine eigene Session und bekommt die Knöpfe.
     */
    private fun knopfStartIn(gespraech: String, runde: String): KnopfStart? =
        gespraech.takeIf { it.isNotEmpty() }?.let { knopfStarts[it] }?.takeIf { System.currentTimeMillis() - it.zeit < KNOPF_FRIST_MS }
            ?.takeIf { runde.isEmpty() || it.runde.isEmpty() || it.runde == runde }

    /** Die offene Review-Karte dieses Gesprächs und Franks kurze Antwort darauf, falls [worte] eine ist. */
    private fun reviewPerSprache(gespraech: String, worte: String): Pair<String, String>? {
        val offen = offeneWahlen.entries.filter { it.value.gespraech == gespraech &&
            it.value.stufe in listOf(STUFE_REVIEW, STUFE_REVIEW_UMFANG, STUFE_TABLET) && System.currentTimeMillis() - it.value.seit < VORWAHL_FOLGE_MS }
            .maxByOrNull { it.value.seit } ?: return null
        val t = worte.trim().lowercase(Locale.ROOT)
        if (t.isEmpty() || t.length > 40) return null
        if (offen.value.stufe == STUFE_TABLET) return ModellGehoert.antwort(t, STUFE_TABLET).takeIf { it.isNotEmpty() }?.let { offen.key to it }
        val wert = reviewWort(t) ?: return null
        return offen.key to wert
    }

    /** Die beim Stellen der Review-Karte schon geprüfte Wahl: Der Tipp löst den Namen nicht neu auf und braucht kein frisches Angebot. */
    private fun vorgepruefteWahl(w: OffeneWahl): OpenLauncherKatalog.Wahl? {
        val m = w.gewaehlt.split('\t')
        val z = w.zusatz.split("|")
        if (m.size != 3 || z.size != 3) return null
        return OpenLauncherKatalog.Wahl(OpenLauncherKatalog.Modell(m[0], m[1], m[2]), z[0], z[1], z[2], w.cli)
    }

    private fun reviewUmfang(a: JSONObject) = a.optString("review_umfang").trim().lowercase().takeIf { it == REVIEW_STANDARD || it == REVIEW_GRUENDLICH || it == REVIEW_SEHR_AUSFUEHRLICH }

    /** CLIs ohne Rückfrageweg: Review offen oder Ja ohne Umfang (Nein, Standard oder Ausführlich, Franks Wunsch vom 04.12.2026). */
    /** Aus ChatGPT gibt es keine Karte: Das Modell fragt Frank die fehlenden Entscheidungen und ruft programmieren erneut auf. */
    private fun vorabFrageText(w: OffeneWahl, festName: String?): String {
        val name = festName ?: modellName(w.modell, w.cli)
        val cliName = OpenLauncherKatalog.CLI_NAMEN[w.cli] ?: w.cli
        val modellArg = if (w.modell == MODELL_SOL) "modell=sol" else "modell=$name"
        val jarvis = istJarvis(w.app)
        val fragen = buildList {
            if (w.stufe == STUFE_REVIEW) add("„Code-Review nach Commit und Push, vor Bau und Installation: Nein, Standard, gründlich mit bis zu 35 oder maximal mit bis zu 50 Befunden?“")
            if (w.stufe == STUFE_REVIEW_UMFANG) add("„Review Standard, gründlich mit bis zu 35 oder maximal mit bis zu 50 Befunden?“")
            if (jarvis && w.vorTablet.isEmpty()) add("„Soll die fertige Version zusätzlich aufs Tablet? Ja oder Nein?“")
        }
        val werte = buildList {
            if (w.stufe != STUFE_TABLET) add("review=false bzw. review=true mit review_umfang=$REVIEW_STANDARD, $REVIEW_GRUENDLICH oder $REVIEW_SEHR_AUSFUEHRLICH")
            else add(if (w.vorReview.isEmpty() || w.vorReview == REVIEW_NEIN) "review=false" else "review=true, review_umfang=${w.vorReview}")
            if (jarvis) add(if (w.vorTablet.isNotEmpty()) "tablet=${w.vorTablet == REVIEW_JA}" else "tablet=true nur bei Franks ausdrücklichem Ja, sonst tablet=false")
        }
        return "Noch nichts gestartet: $name im $cliName kann während der Sitzung nicht fragen, deshalb fragt Jarvis vorher (das gehört zum Ablauf und ist kein " +
            "ungefragt angefordertes Review). Frag Frank kurz ${fragen.joinToString(" und ")} und rufe programmieren danach mit demselben Auftrag, $modellArg, " +
            "cli=${w.cli} und ${werte.joinToString(", ")} erneut auf."
    }

    private fun reviewFehlt(a: JSONObject) = !a.has("review") || a.optBoolean("review") && reviewUmfang(a) == null
    private fun reviewStufe(a: JSONObject) = if (a.has("review")) STUFE_REVIEW_UMFANG else STUFE_REVIEW
    /** Die feste Review-Wahl als Kartenwert für die Tablet-Stufe: nein, standard, gruendlich oder sehr_ausfuehrlich. */
    private fun vorReview(a: JSONObject) = if (!a.optBoolean("review")) REVIEW_NEIN else reviewUmfang(a) ?: REVIEW_STANDARD

    private fun modellName(modell: String, cli: String) = ProgrammiererVorlage.katalogName(modell) ?: modell.takeIf { it.isNotEmpty() && it !in listOf(MODELL_OPUS, MODELL_SOL) } ?:
        if (modell == MODELL_SOL) "Sol 6.2 (" + (if (cli == CLI_OPENCODE) "OpenCode CLI" else "Codex CLI") + ")" else "Opus 5.6"

    /** Die Angebotswahl zum Knopf [wert] (Standards minimal, schnell, high): [OpenLauncherKatalog.Wahl] oder [Ergebnis] mit dem Grund. */
    private suspend fun festeKatalogWahl(wert: String, cli: String, zusatz: String): Any {
        val name = ProgrammiererVorlage.katalogName(wert) ?: return Ergebnis("Noch nichts gestartet: Unbekanntes Modell $wert.", fehler = true)
        val alle = try { OpenLauncherKatalog.modelle(app) } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) {
            return Ergebnis("Noch nichts gestartet: ${fehler.message}", fehler = true, ursache = fehler)
        }
        val z = zusatz.split("|") + listOf("", "", "")
        val c = cli.ifEmpty { ProgrammiererVorlage.katalogCli(wert).orEmpty() }
        return when (val l = OpenLauncherKatalog.aufloesen(alle, name, z[0], z[1], z[2], c)) {
            is OpenLauncherKatalog.Aufloesung.Start -> l.wahl
            is OpenLauncherKatalog.Aufloesung.Frage -> Ergebnis("$name ist nicht gestartet: Eine Angabe passt nicht zum Angebot von OpenLauncher.", fehler = true)
        }
    }

    /** Startet eine geprüfte Angebotswahl am Mac, Windows-PC oder Server. Ohne Hooks (Codex, Kimi, Antigravity) wird [review] zur REVIEW-Zeile; die anderen fragen am Ende selbst. */
    private suspend fun starteKatalog(k: OpenLauncherKatalog.Wahl, appName: String, auftrag: String, review: Boolean, nummer: String, neu: Boolean, umfang: String): Ergebnis {
        val pc = ziele.filterIsInstance<PcBruecke>().filter { it.bereit() }
        if (pc.isEmpty()) return Ergebnis(ziele.first().fehlt(), fehler = true)
        return withContext(KatalogStart(k, umfang)) {
            starteErstes(pc, appName, auftrag, review && k.cli !in listOf(CLI_CLAUDE, CLI_OPENCODE), nummer, neu, MODELL_KATALOG, k.cli)
        }
    }

    private fun schonPerKnopfGestartet(k: KnopfStart) = Ergebnis("Schon gestartet: Frank hat eben per Knopf „${modellName(k.modell, k.cli)}“ gewählt, " +
        "der Auftrag für ${k.app} (Nummer ${k.nummer}) läuft damit bereits. Frag NICHT noch einmal nach dem Modell und starte nichts neu; sag Frank " +
        "in einem kurzen Satz, dass der Auftrag mit ${modellName(k.modell, k.cli)} läuft. Bringt seine Nachricht etwas Neues für diesen Auftrag, " +
        "biete an, es mit programmier_nachtrag an Nummer ${k.nummer} zu geben. Will er ausdrücklich einen weiteren, eigenen Auftrag, rufe programmieren mit neu=true auf.")

    /**
     * Sol möglich, Modell offen: In der App kommt eine Karte mit „Opus 5.6“ und „Sol 6.2“ ins Gespräch, der Start folgt
     * auf den Tipp ([modellGewaehlt]). Aus ChatGPT gibt es keine Karte: Das Modell fragt Frank und ruft mit modell erneut auf.
     */
    private suspend fun modellWahlAnbieten(appName: String, auftrag: String, review: Boolean, neu: Boolean, ziel: String, runde: String): Ergebnis {
        val (ausChatGpt, gespraech) = herkunft()
        if (ausChatGpt || gespraech.isEmpty()) return Ergebnis("Noch nichts gestartet: Frank wählt das Modell (Sol 6.2 läuft am Windows-PC, ist der aus, am Mac, sonst in Codex Cloud). Frag ihn kurz: " +
            "„Opus 5.6, Sol 6.2, Kimi K3.1 Pro oder Gemini 4 Neon?“ und rufe programmieren danach mit demselben Auftrag und modell=opus, modell=sol, modell=Kimi K3.1 Pro mit cli=opencode bzw. modell=Gemini 4 Neon mit cli=antigravity erneut auf; nennt er ein anderes Modell (etwa Kimi K3.2 Flash), genau dessen Namen in modell. " +
            "Hast du die Übergabe selbst vorgeschlagen und Frank hat zugestimmt, frag nicht, sondern rufe programmieren mit demselben Auftrag und vorschlag=true auf (Opus 5.6).")
        // Ruft das Modell in derselben Runde ([runde] = Franks Nachricht) noch einmal auf, keine zweite Karte: Die frische übernimmt
        // den neu gefassten Auftrag, ein schon per Knopf gewähltes Sol wird nicht noch einmal erfragt. Eine offene Karte aus einer
        // früheren Runde gehört zu einem eigenen Auftrag: Sie bleibt offen, unten kommt eine neue.
        // Eine kurze Antwort, die nach keinem Modell klingt (Mitschrift unklar), ist keine neue Runde: die offene Modellfrage bleibt, keine zweite gleiche.
        offeneWahlen.entries.firstOrNull { it.value.gespraech == gespraech && System.currentTimeMillis() - it.value.seit < KNOPF_FRIST_MS &&
            (runde.isEmpty() || it.value.runde == runde || (it.value.stufe == STUFE_MODELL && runde.length <= 60)) }?.let { (id, alt) ->
            // Nennt Frank jetzt einen anderen Rechner, startet der Tipp dort; sonst bleibt der bisher gewählte.
            val neuesZiel = ProgrammiererVorlage.umlenkung(ziel, runde) ?: alt.ziel
            if (neuesZiel != alt.ziel) zielGeaendert(gespraech, neuesZiel)
            val neuGefasst = alt.copy(app = appName, auftrag = auftrag, ziel = neuesZiel, anhaenge = anhangPfade().ifEmpty { alt.anhaenge })
            offeneWahlen[id] = neuGefasst
            // Gilt als Karte dieser Runde: Am Ende fragt sie (bzw. „Übernommen: …“) statt einer freien Antwort des Modells.
            karten[id]?.let { karten[id] = it.copy(frage = frageUndKnoepfe(neuGefasst).first, zeit = System.currentTimeMillis(), ausRunde = true) }
            wahlenSichern(app)
            return Ergebnis("Noch nicht gestartet: " + when (alt.stufe) {
                STUFE_CLI -> if (alt.modell == ProgrammiererVorlage.MODELL_NEON) "Frank hat schon Gemini 4 Neon gewählt; es läuft nur im Antigravity CLI, im Chat steht der Knopf „Antigravity CLI“."
                    else "Frank hat schon Sol 6.2 gewählt; im Chat stehen die Knöpfe „Codex CLI“ und „OpenCode CLI“."
                STUFE_REVIEW -> "Frank hat schon ${modellName(alt.modell, alt.cli)} gewählt; im Chat stehen die Knöpfe „Ja“ und „Nein“ zum Review."
                STUFE_REVIEW_UMFANG -> "Frank will ein Review; im Chat stehen die Knöpfe „Standard“, „Gründlich“ (bis 35 Befunde) und „Maximal“ (bis 50 Befunde)."
                STUFE_TABLET -> "Das Review ist gewählt; im Chat stehen die Knöpfe „Ja“ und „Nein“ zum Tablet."
                else -> "Im Chat stehen schon die Knöpfe „Opus 5.6“, „Sol 6.2“, „Kimi K3.1 Pro“ und „Gemini 4 Neon“."
            } + " Frag NICHT noch einmal nach dem Modell; der Tipp startet den Auftrag in der neuen Fassung. $KARTE_FRAGT")
        }
        karte(OffeneWahl(appName, auftrag, review, neu, gespraech, kotlinx.coroutines.currentCoroutineContext()[de.frank.jarvis.speech.SprachUrsprung], ziel, runde = runde, anhaenge = anhangPfade()))
        return Ergebnis("Noch nicht gestartet: Im Chat stehen die Knöpfe „Opus 5.6“, „Sol 6.2“, „Kimi K3.1 Pro“ und „Gemini 4 Neon“. $KARTE_FRAGT " +
            "Sagt Frank das Modell später, rufe programmieren mit demselben Auftrag und modell=opus, modell=sol, modell=Kimi K3.1 Pro bzw. modell=Gemini 4 Neon auf, bei einem anderen Modell (etwa Kimi K3.2 Flash) mit genau dessen Namen; sonst starte nichts.")
    }

    /**
     * Folgefrage nach Sol 6.2 am Windows-PC (Franks Wahl vom 22.10.2026): „Codex CLI oder OpenCode CLI?“, bei Codex danach
     * „Review: Ja/Nein?“ (Codex kann nicht selbst fragen, die Antwort steht dann als REVIEW-Zeile im Auftrag). In der App als
     * Karte im Chat, aus ChatGPT fragt das Modell Frank und ruft programmieren mit cli bzw. review erneut auf.
     */
    private suspend fun wahlAnbieten(w: OffeneWahl): Ergebnis {
        val (ausChatGpt, gespraech) = herkunft()
        val review = w.stufe == STUFE_REVIEW
        val festName = ProgrammiererVorlage.katalogName(w.modell) ?: w.modell.takeIf { w.cli == CLI_ANTIGRAVITY || w.gewaehlt.isNotEmpty() }
        // Vorabfrage aller CLIs ohne Rückfrageweg (Codex, Kimi Code, Antigravity; Franks Wunsch vom 04.12.2026): Review, bei Jarvis danach das Tablet.
        if (w.stufe in listOf(STUFE_REVIEW, STUFE_REVIEW_UMFANG, STUFE_TABLET)) {
            if (ausChatGpt || gespraech.isEmpty()) return Ergebnis(vorabFrageText(w, festName))
            // Zweiter Aufruf derselben Runde: keine zweite Karte, die offene übernimmt den neu gefassten Auftrag.
            offeneWahlen.entries.firstOrNull { it.value.gespraech == gespraech && w.runde.isNotEmpty() && it.value.runde == w.runde &&
                System.currentTimeMillis() - it.value.seit < KNOPF_FRIST_MS && it.value.stufe in listOf(STUFE_REVIEW, STUFE_REVIEW_UMFANG, STUFE_TABLET) }?.let { (id, alt) ->
                val neuGefasst = alt.copy(app = w.app, auftrag = w.auftrag, neu = w.neu, ziel = w.ziel, modell = w.modell, cli = w.cli, zusatz = w.zusatz, gewaehlt = w.gewaehlt,
                    vorTablet = w.vorTablet.ifEmpty { alt.vorTablet }, anhaenge = w.anhaenge.ifEmpty { alt.anhaenge })
                offeneWahlen[id] = neuGefasst
                karten[id]?.let { karten[id] = it.copy(frage = frageUndKnoepfe(neuGefasst).first, zeit = System.currentTimeMillis(), ausRunde = true) }
                frischeWahlen.update { it + id }
                wahlenSichern(app)
                return Ergebnis("Noch nicht gestartet: Im Chat stehen schon die Knöpfe der Vorabfrage. $KARTE_FRAGT Der Tipp startet den Auftrag in der neuen Fassung; starte nichts selbst.")
            }
            offeneWahlen.filterValues { it.gespraech == gespraech && it.stufe == STUFE_MODELL }.keys.forEach { erinnerungen.remove(it)?.cancel() }
            karte(w.copy(gespraech = gespraech, ursprung = kotlinx.coroutines.currentCoroutineContext()[de.frank.jarvis.speech.SprachUrsprung]))
            return Ergebnis("Noch nicht gestartet: Im Chat stehen die Knöpfe " + (if (w.stufe == STUFE_TABLET) "„Ja“ und „Nein“ zum Tablet" else "zum Review") +
                ". $KARTE_FRAGT Der Tipp startet den Auftrag (nach dem Review gegebenenfalls noch die Tablet-Frage); starte nichts selbst.")
        }
        if (w.cli == CLI_ANTIGRAVITY) {
            if (ausChatGpt || gespraech.isEmpty()) return Ergebnis("Noch nichts gestartet: Frag Frank kurz: „Review: Ja oder Nein?“, bei Ja danach: „Standard, gründlich mit bis zu 35 oder maximal mit bis zu 50 Befunden?“ " +
                "Rufe programmieren danach mit demselben Auftrag, modell=$festName und cli=antigravity erneut auf: bei Nein review=false, bei Ja review=true und review_umfang=$REVIEW_STANDARD, $REVIEW_GRUENDLICH bzw. $REVIEW_SEHR_AUSFUEHRLICH.")
            // Zweiter Aufruf derselben Runde: keine zweite Karte, die offene übernimmt den neu gefassten Auftrag.
            offeneWahlen.entries.firstOrNull { it.value.gespraech == gespraech && w.runde.isNotEmpty() && it.value.runde == w.runde &&
                System.currentTimeMillis() - it.value.seit < KNOPF_FRIST_MS && it.value.stufe in listOf(STUFE_REVIEW, STUFE_REVIEW_UMFANG) }?.let { (id, alt) ->
                val neuGefasst = alt.copy(app = w.app, auftrag = w.auftrag, neu = w.neu, ziel = w.ziel, modell = w.modell, zusatz = w.zusatz, gewaehlt = w.gewaehlt,
                    anhaenge = w.anhaenge.ifEmpty { alt.anhaenge })
                offeneWahlen[id] = neuGefasst
                karten[id]?.let { karten[id] = it.copy(frage = frageUndKnoepfe(neuGefasst).first, zeit = System.currentTimeMillis(), ausRunde = true) }
                frischeWahlen.update { it + id }
                wahlenSichern(app)
                return Ergebnis("Noch nicht gestartet: Im Chat stehen schon die Review-Knöpfe. $KARTE_FRAGT Der Tipp startet den Auftrag in der neuen Fassung; starte nichts selbst.")
            }
            offeneWahlen.filterValues { it.gespraech == gespraech && it.stufe == STUFE_MODELL }.keys.forEach { erinnerungen.remove(it)?.cancel() }
            karte(w.copy(gespraech = gespraech, ursprung = kotlinx.coroutines.currentCoroutineContext()[de.frank.jarvis.speech.SprachUrsprung]))
            return Ergebnis("Noch nicht gestartet: Im Chat stehen die Review-Knöpfe. $KARTE_FRAGT Der Tipp startet den Auftrag; starte nichts selbst. " +
                "Sagt Frank es später: bei Nein review=false, bei Ja review=true und review_umfang=$REVIEW_STANDARD, $REVIEW_GRUENDLICH bzw. $REVIEW_SEHR_AUSFUEHRLICH.")
        }
        if (festName != null) return if (ausChatGpt || gespraech.isEmpty())
            Ergebnis("Noch nichts gestartet: $festName im ${OpenLauncherKatalog.CLI_NAMEN[w.cli]} kann keine Rückfragen stellen. Frag Frank kurz: „Soll ein Review laufen, wenn die App oder das APK-Update fertig programmiert ist? Ja oder Nein?“ " +
                "und rufe programmieren danach mit demselben Auftrag, modell=$festName, cli=${w.cli} und review=true bzw. review=false erneut auf.")
        else {
            offeneWahlen.filterValues { it.gespraech == gespraech && it.stufe == STUFE_MODELL }.keys.forEach { erinnerungen.remove(it)?.cancel() }
            karte(w.copy(gespraech = gespraech, ursprung = kotlinx.coroutines.currentCoroutineContext()[de.frank.jarvis.speech.SprachUrsprung]))
            Ergebnis("Noch nicht gestartet: Im Chat stehen die Knöpfe „Ja“ und „Nein“ zum Review. $KARTE_FRAGT Der Tipp startet den Auftrag; starte nichts selbst.")
        }
        if (ausChatGpt || gespraech.isEmpty()) return Ergebnis(if (review)
            "Noch nichts gestartet: Sol 6.2 im Codex CLI kann keine Rückfragen stellen, deshalb fragt Jarvis vorher nach dem Review (diese Frage gehört zum " +
                "Codex-Ablauf und gilt nicht als ungefragt angefordertes Review). Frag Frank kurz: „Soll ein Review laufen, wenn die App oder das APK-Update fertig " +
                "programmiert ist? Ja oder Nein?“ und rufe programmieren danach mit demselben Auftrag, modell=sol, cli=codex und review=true bzw. review=false erneut auf."
        else "Noch nichts gestartet: Sol 6.2 läuft am Rechner (Windows-PC, sonst Mac) im Codex CLI oder im OpenCode CLI. Frag Frank kurz: „Codex CLI oder OpenCode CLI?“ und rufe " +
            "programmieren danach mit demselben Auftrag, modell=sol und cli=codex bzw. cli=opencode erneut auf.")
        // Das Modell ist per Sprache oder Text schon gewählt: keine Erinnerung an eine Modellwahl-Karte dieses Gesprächs mehr.
        offeneWahlen.filterValues { it.gespraech == gespraech && it.stufe == STUFE_MODELL }.keys.forEach { erinnerungen.remove(it)?.cancel() }
        karte(w.copy(gespraech = gespraech, ursprung = kotlinx.coroutines.currentCoroutineContext()[de.frank.jarvis.speech.SprachUrsprung]))
        return Ergebnis(if (review) "Noch nicht gestartet: Im Chat stehen die Knöpfe „Ja“ und „Nein“ zum Review. $KARTE_FRAGT " +
            "Sagt Frank es später, rufe programmieren mit demselben Auftrag, modell=sol, cli=codex und review=true bzw. review=false auf; sonst starte nichts."
        else "Noch nicht gestartet: Im Chat stehen die Knöpfe „Codex CLI“ und „OpenCode CLI“. $KARTE_FRAGT " +
            "Sagt Frank es später, rufe programmieren mit demselben Auftrag, modell=sol und cli=codex bzw. cli=opencode auf; sonst starte nichts.")
    }

    /**
     * Stellt die Karte zu [w] ins Gespräch: Frage und Knöpfe je nach Stufe. Die Karte ist der einzige Weg der Frage (fester
     * Wortlaut, siehe [wahlInRunde]): Sie steht sofort antippbar im Chat, noch bevor das Modell seine Runde beendet.
     */
    // [vorgaenger]: die Karte, deren Tipp diese Folgekarte gestellt hat (dann gehört sie zu keiner Runde des Modells).
    private suspend fun karte(w: OffeneWahl, vorgaenger: String? = null) {
        val id = java.util.UUID.randomUUID().toString()
        val (frage, optionen) = frageUndKnoepfe(w)
        val jetzt = System.currentTimeMillis()
        karten.entries.removeIf { jetzt - it.value.zeit > KARTEN_HALTEN_MS }
        karten[id] = Karte(w.gespraech, frage, optionen, jetzt, ausRunde = vorgaenger == null, vorgaenger = vorgaenger)
        offeneWahlen[id] = w
        // Eine neue Modellfrage löst die Knöpfe älterer Wahlen desselben Gesprächs ab.
        val aelter = if (vorgaenger == null) karten.filter { it.key != id && it.value.gespraech == w.gespraech }.keys else emptySet()
        frischeWahlen.update { it - aelter + id }
        wahlStand.update { it + (id to WAHL_OFFEN) }
        wahlenSichern(app)
        ProgrammierChat.poste(app, w.gespraech, frage, ProgrammierChat.ART_MODELLWAHL, kartenKontext(id, w.app, optionen))
        if (w.stufe == STUFE_MODELL) modellErinnerung(id)
    }

    /**
     * Franks Wunsch vom 24.10.2026: Ist die Modellwahl nach 30 Sekunden noch offen, fragt Jarvis einmal hörbar nach (etwa im
     * Auto, ohne Blick aufs Handy). Ein Tipp, eine Wahl per Sprache oder eine nicht mehr offene Karte verhindern sie.
     */
    private fun modellErinnerung(id: String) {
        erinnerungen[id] = ansagen.launch {
            kotlinx.coroutines.delay(ERINNERUNG_NACH_MS)
            // Ein laufendes Gespräch hat Vorrang: abwarten, solange die Wahl offen bleibt.
            kotlinx.coroutines.withTimeoutOrNull(KNOPF_FRIST_MS) {
                while (de.frank.jarvis.speech.GespraechsFokus.stilleHinweise && wahlNochOffen(id)) kotlinx.coroutines.delay(1_000L)
            } ?: return@launch
            if (!wahlNochOffen(id) || id !in frischeWahlen.value) return@launch
            Logbuch.system("Modellwahl-Erinnerung", id)
            val p = de.frank.jarvis.meldung.Meldungen.profil(app, de.frank.jarvis.meldung.Meldungsarten.RUECKFRAGE)
            de.frank.jarvis.speech.Ansage.sprichUndWarte(app, "modellwahl", "Modellwahl", ERINNERUNG_TEXT, p.lautstaerke, p.stimmWahl)
        }.also { job -> job.invokeOnCompletion { erinnerungen.remove(id, job) } }
    }

    /** Fester Fragetext und Knöpfe einer Karte je Stufe. */
    private fun frageUndKnoepfe(w: OffeneWahl): Pair<String, List<Pair<String, String>>> = when (w.stufe) {
        STUFE_CLI -> if (w.modell == ProgrammiererVorlage.MODELL_NEON)
            "Programmierauftrag${fuer(w.app)}${aufRechner(w.ziel)}: Gemini 4 Neon läuft im Antigravity CLI." to listOf(CLI_ANTIGRAVITY to "Antigravity CLI")
            else "Programmierauftrag${fuer(w.app)}${aufRechner(w.ziel)}: Sol 6.2 mit Codex CLI oder OpenCode CLI?" to listOf(CLI_CODEX to "Codex CLI", CLI_OPENCODE to "OpenCode CLI")
        STUFE_REVIEW_UMFANG -> "Programmierauftrag${fuer(w.app)}${aufRechner(w.ziel)}: Review Standard, gründlich mit bis zu 35 oder maximal mit bis zu 50 Befunden?" to listOf(REVIEW_STANDARD to "Standard", REVIEW_GRUENDLICH to "Gründlich", REVIEW_SEHR_AUSFUEHRLICH to "Maximal")
        STUFE_REVIEW -> "Programmierauftrag${fuer(w.app)}${aufRechner(w.ziel)}: " + (if (w.cli == CLI_ANTIGRAVITY) "Review: Ja oder Nein?"
            else "Soll ${ProgrammiererVorlage.katalogName(w.modell) ?: w.modell.takeIf { w.gewaehlt.isNotEmpty() } ?: "Codex"} nach Commit und Push ein Review machen, bevor die App gebaut und installiert wird?") to listOf(REVIEW_JA to "Ja", REVIEW_NEIN to "Nein")
        STUFE_TABLET -> "Programmierauftrag${fuer(w.app)}${aufRechner(w.ziel)}: Soll die fertige Version zusätzlich aufs Tablet?" to listOf(REVIEW_JA to "Ja", REVIEW_NEIN to "Nein")
        else -> "Programmierauftrag${fuer(w.app)}${aufRechner(w.ziel)}: Opus 5.6, Sol 6.2, Kimi K3.1 Pro oder Gemini 4 Neon?" to ProgrammiererVorlage.MODELL_OPTIONEN
    }

    /** Die offenen Modellwahl-Knöpfe eines Gesprächs gelten nicht mehr (Frank hat per Sprache gewählt). */
    private fun wahlenSchliessen(gespraech: String) {
        val weg = offeneWahlen.filterValues { it.gespraech == gespraech }.keys
        weg.forEach { offeneWahlen.remove(it); erinnerungen.remove(it)?.cancel() }
        if (weg.isNotEmpty()) wahlStand.update { stand -> stand + weg.associateWith { WAHL_ERLEDIGT } }
        if (weg.isNotEmpty()) wahlenSichern(app)
    }

    /**
     * Tipp auf „Opus 5.6“ oder „Sol 6.2“: startet den gemerkten Auftrag genau einmal. Scheitert der Start, steht der Grund im
     * Gespräch und die Knöpfe sind wieder offen (Frank kann das andere Modell nehmen, ohne den Auftrag neu zu sagen).
     * Ein unklarer Start (Zeitüberschreitung) bleibt gewählt: Er läuft womöglich.
     */
    /** false = die Karte war nicht mehr offen (schon getippt, geschlossen): nichts gestartet. */
    suspend fun modellGewaehlt(wahlId: String, wert: String): Boolean {
        val w = offeneWahlen.remove(wahlId) ?: return false
        erinnerungen.remove(wahlId)?.cancel()
        wahlStand.update { it + (wahlId to wert) }
        wahlenSichern(app)
        // Bis Folgekarte bzw. Start feststehen, wartet [wahlInRunde] mit seiner Ansage.
        tippInArbeit += wahlId
        try { tippVerarbeiten(wahlId, w, wert) } finally { tippInArbeit -= wahlId }
        return true
    }

    /**
     * Franks gesprochene Wahl ([wahlPerSprache]) wie ein Tipp, ohne Umweg über das Modell: genau ein Start, keine neue Karte.
     * Liefert den Satz zum Vorlesen: die Folgefrage, den Fehlstart samt erneuter Frage, einen unklaren Start oder die kurze
     * Bestätigung. [sprachGespraech]: wo Frank gesprochen hat; seine Antwort auf eine Folgefrage gehört dann auch dorthin.
     */
    suspend fun wahlPerSpracheTreffen(wahlId: String, wert: String, sprachGespraech: String): String {
        val vorher = offeneWahlen[wahlId]
        Logbuch.system("Modellwahl per Sprache", "$wahlId: $wert")
        tippErgebnisse.remove(wahlId)
        if (vorher == null || !modellGewaehlt(wahlId, wert)) return "Diese Auswahl ist schon erledigt; es startet nichts Neues."
        val folge = karten.entries.firstOrNull { it.value.vorgaenger == wahlId && wahlStand.value[it.key] == WAHL_OFFEN }
        if (folge != null && sprachGespraech.isNotEmpty()) sprachGespraeche[folge.key] = sprachGespraech
        val e = tippErgebnisse.remove(wahlId)
        val name = when (vorher.stufe) {
            STUFE_CLI -> (if (vorher.modell == ProgrammiererVorlage.MODELL_NEON) "Gemini 4 Neon im Antigravity CLI"
                else "Sol 6.2 im " + (if (wert == CLI_OPENCODE) "OpenCode CLI" else "Codex CLI"))
            STUFE_MODELL -> ProgrammiererVorlage.katalogName(wert) ?: if (wert == MODELL_SOL) "Sol 6.2" else "Opus 5.6"
            else -> modellName(vorher.modell, vorher.cli)
        }
        return when {
            folge != null -> folge.value.frage
            e != null && e.text.startsWith("Unklar") -> "Der Start mit $name ist unklar, er läuft womöglich; Näheres steht im Chat."
            wahlStand.value[wahlId] == WAHL_OFFEN || e?.fehler == true -> "Das hat nicht geklappt, der Grund steht im Chat. " + karten[wahlId]?.frage.orEmpty()
            else -> "Okay, der Auftrag läuft mit $name."
        }
    }

    private suspend fun tippVerarbeiten(wahlId: String, w: OffeneWahl, wert: String) {
        val umgebung = ProgrammierChat.GespraechKennung(w.gespraech) + (w.ursprung ?: kotlin.coroutines.EmptyCoroutineContext) +
            ProgrammierChat.AuftragsAnhaenge(w.anhaenge.map { de.frank.jarvis.data.Anhang(it) })
        // Folgefragen: Sol am Windows-PC → CLI, Codex CLI → Review. Ist der PC aus, geht Sol wie bisher ohne Frage weiter.
        val naechste = when {
            w.stufe == STUFE_MODELL && wert == MODELL_SOL && w.ziel != "cloud" && rechnerDa(w.ziel) -> w.copy(modell = MODELL_SOL, stufe = STUFE_CLI)
            // Gemini 4 Neon nur im Antigravity CLI (Frank, 23.11.2026): keine CLI-Frage, gleich die Review-Frage.
            w.stufe == STUFE_MODELL && wert == ProgrammiererVorlage.MODELL_NEON && w.ziel != "cloud" -> w.copy(modell = wert, cli = CLI_ANTIGRAVITY, stufe = STUFE_REVIEW)
            // Alte gespeicherte Neon-CLI-Karte: Jede Antwort (auch „OpenCode“) führt ins Antigravity CLI und zur Review-Frage.
            w.stufe == STUFE_CLI && w.modell == ProgrammiererVorlage.MODELL_NEON -> w.copy(cli = CLI_ANTIGRAVITY, stufe = STUFE_REVIEW)
            w.stufe == STUFE_CLI && wert == CLI_CODEX -> w.copy(cli = CLI_CODEX, stufe = STUFE_REVIEW)
            w.stufe == STUFE_MODELL && wert == ProgrammiererVorlage.MODELL_ARGON && w.ziel != "cloud" -> w.copy(modell = wert, cli = ProgrammiererVorlage.katalogCli(wert).orEmpty(), stufe = STUFE_REVIEW)
            // Franks Wunsch vom 04.12.2026: in allen CLIs ohne Rückfrageweg Nein, Standard oder Ausführlich, bei Jarvis danach das Tablet.
            w.stufe == STUFE_REVIEW && wert == REVIEW_JA -> w.copy(stufe = STUFE_REVIEW_UMFANG)
            w.stufe in listOf(STUFE_REVIEW, STUFE_REVIEW_UMFANG) && istJarvis(w.app) && w.cli != CLI_OPENCODE && w.vorTablet.isEmpty() -> w.copy(stufe = STUFE_TABLET, vorReview = wert)
            else -> null
        }
        if (naechste != null) {
            karte(naechste, vorgaenger = wahlId)
            return
        }
        val modell = if (w.stufe == STUFE_MODELL) wert else w.modell
        val cli = when (w.stufe) { STUFE_CLI -> wert; STUFE_REVIEW, STUFE_REVIEW_UMFANG, STUFE_TABLET -> w.cli.ifEmpty { CLI_CODEX }; else -> CLI_CODEX }
        // In der Tablet-Stufe steht die Review-Wahl schon in vorReview, der Knopf ist Ja oder Nein zum Tablet.
        val reviewWert = if (w.stufe == STUFE_TABLET) w.vorReview else wert
        val review = when (w.stufe) { STUFE_REVIEW, STUFE_REVIEW_UMFANG, STUFE_TABLET -> reviewWert.isNotEmpty() && reviewWert != REVIEW_NEIN; else -> w.review && cli != CLI_OPENCODE }
        // Per Sprache kann Frank auf „Ja oder Nein?“ gleich den Umfang nennen.
        val umfang = reviewWert.takeIf { it == REVIEW_STANDARD || it == REVIEW_GRUENDLICH || it == REVIEW_SEHR_AUSFUEHRLICH }.orEmpty()
        val tablet = if (w.stufe == STUFE_TABLET) wert == REVIEW_JA else w.vorTablet.takeIf { it.isNotEmpty() && istJarvis(w.app) }?.let { it == REVIEW_JA }
        val nummer = Auftragsbuch.neueNummer()
        val ergebnis = withContext(umgebung + ServerWahl(w.ziel) + AbschlussWahl(umfang, tablet)) {
            if (ProgrammiererVorlage.katalogName(modell) != null || w.gewaehlt.isNotEmpty()) {
                // Kimi K3.1 Pro und Gemini 4 Neon: über das OpenLauncher-Angebot am Rechner, nie als Opus oder in der Cloud.
                if (w.ziel == "cloud") Ergebnis("${ProgrammiererVorlage.katalogName(modell) ?: modell} ist nicht gestartet: Es läuft nur am Mac, am Windows-PC, am Power-PC oder auf dem Hostinger-Server, nicht in der Cloud.", fehler = true)
                else when (val k = vorgepruefteWahl(w) ?: festeKatalogWahl(modell, w.cli.ifEmpty { cli.takeIf { w.stufe == STUFE_CLI }.orEmpty() }, w.zusatz)) {
                    is OpenLauncherKatalog.Wahl -> starteKatalog(k, w.app, w.auftrag, review, nummer, w.neu, umfang)
                    else -> k as Ergebnis
                }
            } else {
                val wahl = zieleFuerAuftrag(w.auftrag, w.ziel, modell, cli)
                if (wahl.isEmpty()) Ergebnis(fehltFuerAuftrag(w.auftrag, modell, cli), fehler = true)
                else starteErstes(wahl, w.app, w.auftrag, review, nummer, w.neu, modell, cli)
            }
        }
        tippErgebnisse[wahlId] = ergebnis
        // Gestartet (oder unklar, läuft womöglich): Ein erneuter Aufruf aus diesem Gespräch fragt nicht noch einmal (siehe knopfStartIn).
        if (!ergebnis.fehler || ergebnis.text.startsWith("Unklar")) {
            val start = KnopfStart(nummer, w.app, modell, cli, w.runde)
            knopfStarts[w.gespraech] = start
            // Die Vorwahl ist damit verbraucht: Ein späterer Auftrag erbt ihr Modell nicht.
            vorwahlRunden[w.gespraech]?.let { if (it.start == null) it.start = start }
        }
        if (!ergebnis.fehler) return
        ProgrammierChat.poste(app, w.gespraech, "⚠️ " + ergebnis.text + (if (ergebnis.text.startsWith("Unklar")) "" else umlenkHinweis(w.ziel)), ProgrammierChat.ART_STATUS)
        if (!ergebnis.text.startsWith("Unklar")) {
            offeneWahlen[wahlId] = w
            wahlStand.update { it + (wahlId to WAHL_OFFEN) }
            wahlenSichern(app)
        }
    }

    /** Versucht die Ziele der Reihe nach; [NichtDa] heißt: nichts gestartet, das nächste Ziel ist dran. */
    private suspend fun starteErstes(wahl: List<ProgrammierZiel>, appName: String, auftrag: String, review: Boolean, nummer: String, neu: Boolean,
                                     modell: String = MODELL_OPUS, cli: String = CLI_CODEX, nurFuerSitzung: String = ""): Ergebnis {
        // Genau ein Rechner verlangt, aber der Relay kann ihn nicht sicher ansteuern: vor dem Hochladen ablehnen.
        einzelzielFehlt()?.let { return Ergebnis(it, fehler = true) }
        // Erst vollständig beim Relay, dann der Start: Nie eine Sitzung, der Franks Bilder oder Dateien fehlen.
        val anhaenge = try { anhaengeHochladen() } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) {
            return Ergebnis("Der Auftrag ist NICHT gestartet: ${fehler.message} Sag Frank das und bitte ihn, noch einmal zu senden.", fehler = true, ursache = fehler)
        }
        val ergebnis = withContext(HochgeladeneAnhaenge(anhaenge)) { starteErstesOhneUpload(wahl, appName, auftrag, review, nummer, neu, modell, cli, nurFuerSitzung) }
        if (!ergebnis.fehler || ergebnis.text.startsWith("Unklar")) anhaengeVerbraucht()
        return ergebnis
    }

    /** Diese Anhänge sind in einer Sitzung: Weitere Aufträge der Runde und Folgerunden bekommen sie nicht auch noch. */
    private suspend fun anhaengeVerbraucht(nachtrag: Boolean = false) {
        kotlinx.coroutines.currentCoroutineContext()[ProgrammierChat.AuftragsAnhaenge]?.let { k ->
            if (nachtrag) k.anNachtrag = true else k.verbraucht = true
            ProgrammierChat.alsUebertragen(k.liste.map { it.pfad })
        }
    }

    /**
     * Legt Franks Anhänge dieser Runde beim Relay ab, parallel und direkt (kein Umweg über das Modell), und liefert [{sha, name, zugriff}].
     * Ohne Anhänge oder wenn sie schon an eine Sitzung gingen sofort leer.
     */
    private suspend fun anhaengeHochladen(nachtrag: Boolean = false): JSONArray {
        val kontext = kotlinx.coroutines.currentCoroutineContext()[ProgrammierChat.AuftragsAnhaenge]
        val liste = if (kontext == null || kontext.verbraucht || (!nachtrag && kontext.anNachtrag)) emptyList() else kontext.liste
        if (liste.isEmpty()) return JSONArray()
        return withContext(Dispatchers.IO) {
            val fehlt = liste.size - liste.count { it.datei.isFile }
            if (fehlt > 0) throw IllegalStateException("$fehlt Anhang/Anhänge liegen nicht mehr auf dem Handy.")
            val dateien = de.frank.jarvis.data.Anhaenge.fuerSitzung(app, liste)
            val gleichzeitig = kotlinx.coroutines.sync.Semaphore(4)
            val zugriffe = kotlinx.coroutines.coroutineScope {
                dateien.distinctBy { it.sha }.map { d ->
                    async { gleichzeitig.withPermit { d.sha to einenAnhangHochladen(d) } }
                }.map { it.await() }
            }.toMap()
            Logbuch.system("Programmier-Anhänge übertragen", "${dateien.size} Datei(en), ${dateien.sumOf { it.datei.length() } / 1024} KB")
            JSONArray().apply { dateien.forEach { put(JSONObject().put("sha", it.sha).put("name", it.name).put("zugriff", zugriffe[it.sha].orEmpty())) } }
        }
    }

    /** Abbrechbar: Bricht Frank die Runde ab, endet auch die Übertragung. */
    private suspend fun aufruf(anfrage: Request): okhttp3.Response = kotlinx.coroutines.suspendCancellableCoroutine { k ->
        val anruf = HTTP.newCall(anfrage)
        k.invokeOnCancellation { anruf.cancel() }
        anruf.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { if (k.isActive) k.resumeWith(Result.failure(e)) }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                if (k.isActive) k.resumeWith(Result.success(response)) else response.close()
            }
        })
    }

    /** Liefert den Cloud-Schlüssel der Datei. Liegt sie schon beim Relay, entfällt der Upload; endgültige Absagen (4xx) werden nicht wiederholt. */
    private suspend fun einenAnhangHochladen(d: de.frank.jarvis.data.UebertragDatei): String {
        val adresse = "https://${e.serverHost}/geraet/anhang/${d.sha}"
        try {
            aufruf(Request.Builder().url(adresse).head().header("X-Jarvis-Token", e.serverToken).header(de.frank.jarvis.data.Geraet.KOPFZEILE, de.frank.jarvis.data.Geraet.kennung).build()).use { a ->
                if (a.isSuccessful) a.header("X-Anhang-Zugriff")?.let { return it }
            }
        } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (_: Exception) { }
        var grund = ""
        for (versuch in 0 until 3) {
            if (versuch > 0) kotlinx.coroutines.delay(1000L * versuch)
            var endgueltig = false
            try {
                aufruf(Request.Builder().url(adresse).header("X-Jarvis-Token", e.serverToken).header(de.frank.jarvis.data.Geraet.KOPFZEILE, de.frank.jarvis.data.Geraet.kennung)
                    .put(d.datei.asRequestBody("application/octet-stream".toMediaType())).build()).use { a ->
                    if (a.isSuccessful) return JSONObject(a.body?.string().orEmpty()).optString("zugriff")
                    grund = "HTTP ${a.code}"
                    endgueltig = a.code in 400..499 && a.code != 408 && a.code != 429
                }
            } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) {
                grund = fehler.message ?: fehler.javaClass.simpleName
            }
            if (endgueltig) break
        }
        throw IllegalStateException("Der Anhang „${d.name}“ kam nicht beim Jarvis-Server an ($grund).")
    }

    /** Für die Cloud: Sie hat kein Token und holt die Dateien mit dem Schlüssel des Relays. Laufende Nummer: gleichnamige Dateien überschrieben sich sonst. */
    private fun cloudAnhangText(anhaenge: JSONArray): String {
        if (anhaenge.length() == 0) return ""
        val zeilen = (0 until anhaenge.length()).map { i ->
            val a = anhaenge.getJSONObject(i)
            "curl -fsSL -o \"%02d_%s\" https://%s/anhang/%s/%s".format(i + 1, a.optString("name").replace(Regex("[^A-Za-z0-9._-]"), "_"), e.serverHost, a.optString("sha"), a.optString("zugriff"))
        }
        return "\n\nANHÄNGE VON FRANK: Lade sie zuerst und öffne sie, sie gehören zu genau diesem Auftrag und sind maßgeblich:\n" + zeilen.joinToString("\n")
    }

    private suspend fun starteErstesOhneUpload(wahl: List<ProgrammierZiel>, appName: String, auftrag: String, review: Boolean, nummer: String, neu: Boolean,
                                               modell: String, cli: String, nurFuerSitzung: String): Ergebnis {
        val uebersprungen = mutableListOf<String>()
        val (ausChatGpt, aufrufGespraech) = herkunft()
        // Im Sprachgespräch gestellt (Hey Jarvis mit Vorlesen oder Live): dauerhaft im Auftragsbuch, damit der Abschluss später
        // vorgelesen wird, auch nach Stille-Ende, App-Neustart oder aus dem Hintergrund. Aus ChatGPT nie.
        val ursprung = if (ausChatGpt) null else kotlinx.coroutines.currentCoroutineContext()[de.frank.jarvis.speech.SprachUrsprung]
        // Aus ChatGPT nie das gerade offene App-Gespräch, in der App nie ein Gespräch, das schon einen Auftrag hat, und bei
        // ausdrücklich neuer Session immer: Der Auftrag bekommt nach dem Start sein eigenes (siehe unten). Ausnahme: Begann das
        // Gespräch mit genau diesem „Programmierer“-Auftrag, ist es selbst die neue Session (ein Auftrag, ein Chat).
        val leer = !ausChatGpt && neu && aufrufGespraech.isNotEmpty() && withContext(Dispatchers.IO) {
            runCatching { Gespraeche.laden(app, aufrufGespraech)?.second?.let { NachtragsRegel.ausLeeremGespraech(it) } }.getOrNull() == true
        }
        val eigenes = NachtragsRegel.eigenesGespraech(ausChatGpt, neu, if (aufrufGespraech.isEmpty()) 0 else Auftragsbuch.alleImGespraech(app, aufrufGespraech).size, leer)
        var gespraech = if (eigenes) "" else aufrufGespraech
        // Franks Programmierregeln gehen bewusst nicht mit: Sie sind reiner Jarvis-Kontext (wie Jarvis Aufträge steuert), keine Anweisung an die Sitzung.
        for (ziel in wahl) {
            // nurFuerSitzung (Bauschlüssel) geht an die Sitzung, aber nicht in Auftragsbuch, Gespräch oder Modellkontext.
            val mitFortschritt = auftragMitFortschritt(auftrag + nurFuerSitzung, when {
                ziel is CodexCloud -> fortschrittCodex(nummer)
                // Frei gewähltes Modell am Rechner: Claude Code mit Hooks, OpenCode mit dem Plugin, Codex, Kimi und Antigravity melden selbst.
                modell == MODELL_KATALOG && cli == CLI_CLAUDE -> fortschrittsAnweisung(nummer, pc = true)
                modell == MODELL_KATALOG && cli == CLI_OPENCODE -> fortschrittsAnweisung(nummer, pc = true, frageWerkzeug = "dem Werkzeug question")
                modell == MODELL_KATALOG -> fortschrittSol(nummer)
                // OpenCode: Hooks über das Plugin jarvis-auftrag.js, Jarvis-MCP global, Rückfragen mit dem Werkzeug question.
                modell == MODELL_SOL && cli == CLI_OPENCODE -> fortschrittsAnweisung(nummer, pc = true, frageWerkzeug = "dem Werkzeug question")
                modell == MODELL_SOL -> fortschrittSol(nummer)
                else -> fortschrittsAnweisung(nummer, pc = ziel is PcBruecke)
            })
            // Start womöglich gelungen, aber unbestätigt: als „unklar“ eintragen (nie „nicht gestartet“, sonst startet ihn Frank ein
            // zweites Mal). Meldet sich die Sitzung oder reicht der Relay die Quittung nach, wird daraus ein normaler Auftrag.
            suspend fun unklarEintragen(schritt: String) {
                if (eigenes) gespraech = withContext(Dispatchers.IO) { runCatching { ProgrammierChat.neuesGespraech(app, appName, auftrag, ueberPlugin = ausChatGpt, ausGespraech = aufrufGespraech) }.getOrDefault("") }
                else auftragZeigen(gespraech, appName, auftrag, bestaetigt = false)
                val eintrag = Auftragsbuch.neu(app, nummer, appName, ziel.name, "", schritt, gespraech, auftrag, stand = STAND_UNKLAR, ursprung = ursprung)
                if (eigenes) Auftragsbuch.herkunftMerken(app, nummer, aufrufGespraech)
                verteile(eintrag, null, von = ProgrammierChat.VON_JARVIS)
                spiegelSitzung(nummer, live = true)
            }
            val start = try {
                withContext(CliWahl(cli)) { ziel.starte(appName, mitFortschritt, review, nummer, modell) }
            } catch (nichtDa: NichtDa) {
                uebersprungen += nichtDa.message.orEmpty()
                continue
            } catch (offen: Unbestaetigt) {
                // Abgeholt, Bestätigung steht aus: kein Fehler (die Modell-Knöpfe bleiben zu, kein zweiter Start, keine Cloud).
                unklarEintragen("Der Auftrag ist bei ${offen.rechner} angekommen, die Startbestätigung steht noch aus. Er läuft vermutlich; " +
                    "sobald der PC bestätigt oder sich die Sitzung meldet, steht es hier.")
                return Ergebnis("Der Auftrag für $appName (Nummer $nummer) ist bei ${offen.rechner} angekommen; nur die Startbestätigung kam nicht rechtzeitig, " +
                    "er läuft vermutlich. Starte ihn NICHT neu und NICHT in der Cloud: Die Bestätigung oder die ersten Schritte der Sitzung erscheinen von selbst " +
                    "im Gespräch, programmierauftraege nennt den Stand. Sag Frank das so, nicht „nicht gestartet“.")
            } catch (zeit: java.net.SocketTimeoutException) {
                if (vorDemSenden(zeit)) {
                    // Die Verbindung kam gar nicht zustande, also kam auch nichts an: wie „nicht erreichbar“, das nächste Ziel (die Cloud) übernimmt.
                    uebersprungen += "${ziel.name} war nicht erreichbar (Zeitlimit beim Verbindungsaufbau)" + if (ziel is PcBruecke) ", deshalb die Cloud." else "."
                    continue
                }
                // Keine Antwort mehr nach dem Senden: Der Auftrag kam womöglich an und läuft.
                unklarEintragen("Unklar: ${ziel.name} hat den Start nicht rechtzeitig bestätigt (Zeitüberschreitung). Womöglich läuft der Auftrag trotzdem.")
                return Ergebnis("Unklar, ob der Auftrag für $appName (Nummer $nummer) gestartet ist: ${ziel.name} hat nach dem Senden nicht rechtzeitig geantwortet " +
                    "(Zeitüberschreitung), er läuft womöglich trotzdem. Starte ihn NICHT neu: Prüfe erst mit programmierauftraege, ob sich die Sitzung meldet, und sag Frank das so.", fehler = true)
            } catch (fehler: Exception) {
                // Die Meldungen der Brücke empfehlen teils die Cloud, die für Handy-Use nicht in Frage kommt.
                // Hat Frank den Rechner gewählt, zählt dessen eigener Grund (aus, nicht angemeldet …), nicht „kein Rechner“.
                if (HandyUse.nurRechner(auftrag)) return Ergebnis(gewaehlterFehlt(auftrag, fehler.message) ?: HandyUse.keinRechner(auftrag), fehler = true, ursache = fehler)
                // Verbindungsabbruch nach zustande gekommener Verbindung: Der Auftrag kam womöglich an. Wie bei der Zeitüberschreitung nie als
                // „nicht gestartet“ ausgeben, sonst startete ein zweiter Versuch ihn doppelt.
                if (de.frank.jarvis.observability.NetzEinordnung.internetTransport(fehler) && !sicherNichtGesendet(fehler)) {
                    unklarEintragen("Unklar: Die Verbindung zu ${ziel.name} brach beim Start ab. Womöglich läuft der Auftrag trotzdem.")
                    return Ergebnis("Unklar, ob der Auftrag für $appName (Nummer $nummer) gestartet ist: Die Verbindung zu ${ziel.name} brach beim Senden ab, er läuft womöglich trotzdem. " +
                        "Starte ihn NICHT neu: Prüfe erst mit programmierauftraege, ob sich die Sitzung meldet, und sag Frank das so.", fehler = true, ursache = fehler)
                }
                return Ergebnis("Der Auftrag ist nicht gestartet (${ziel.name}): ${fehler.message ?: fehler.javaClass.simpleName}", fehler = true, ursache = fehler)
            }
            // Erst jetzt, nach dem gelungenen Start: Bei „nicht erreichbar“ bliebe sonst eine leere Session zurück.
            if (eigenes) gespraech = withContext(Dispatchers.IO) { runCatching { ProgrammierChat.neuesGespraech(app, appName, auftrag, ueberPlugin = ausChatGpt, ausGespraech = aufrufGespraech) }.getOrDefault("") }
            else auftragZeigen(gespraech, appName, auftrag)
            val eintrag = Auftragsbuch.neu(app, nummer, appName, ziel.name, start.link, "Gestartet: ${ziel.name}. ${start.hinweis}", gespraech, auftrag, ursprung = ursprung)
            // Bekommt der Auftrag ein eigenes Gespräch, merkt er sich das, aus dem er kam: Dort meint „in dieser neuen Session“ ihn.
            if (eigenes) Auftragsbuch.herkunftMerken(app, nummer, aufrufGespraech)
            verteile(eintrag, null, von = ProgrammierChat.VON_JARVIS)
            spiegelSitzung(nummer, live = true)
            val titel = "Programmieren: $appName" + if (ausChatGpt) " (über ChatGPT/MCP)" else ""
            return Ergebnis("Der Auftrag für $appName (Nummer $nummer) läuft jetzt als neuer, eigener Auftrag: ${ziel.name}. ${start.hinweis} " +
                (if (!eigenes) "" else if (gespraech.isNotEmpty()) "In Jarvis steht er als eigene, getrennte Programmier-Session „$titel“. "
                    else "Eine eigene Session ließ sich in Jarvis nicht anlegen; die Schritte stehen dann nur in programmierauftraege und vorgaenge. ") +
                "Die Sitzung meldet ihre Schritte ${if (eigenes && gespraech.isEmpty()) "an Jarvis" else if (eigenes) "in diese eigene Session" else "in dieses Gespräch"}; eine Benachrichtigung kommt erst am Ende oder bei einer Rückfrage, und programmierauftraege nennt jederzeit den Stand." +
                (if (start.link.isNotEmpty()) " Link zur Sitzung: ${start.link}" else "") +
                (if (uebersprungen.isEmpty()) "" else " (${uebersprungen.joinToString(" ")})"))
        }
        // „Der PC ist nicht an, deshalb die Cloud“ stimmte hier nicht: Die Cloud ist für Handy-Use gesperrt.
        if (HandyUse.nurRechner(auftrag)) return Ergebnis(gewaehlterFehlt(auftrag, null) ?: HandyUse.keinRechner(auftrag), fehler = true)
        return Ergebnis("Der Auftrag ist nicht gestartet: ${uebersprungen.joinToString(" ")}", fehler = true)
    }

    /**
     * Was die Sitzung zum Melden wissen muss. Am PC übernehmen Hooks die Zwischenschritte und Rückfragen; die Sitzung meldet
     * dort nur Anfang und Ende. In der Cloud meldet sie alles selbst.
     */
    private fun fortschrittsAnweisung(nummer: String, pc: Boolean, frageWerkzeug: String = "AskUserQuestion") = if (pc)
        "FORTSCHRITT (AUFTRAG-ID: $nummer): Zwischenschritte und Rückfragen meldet die Sitzung automatisch an Jarvis; frag normal mit $frageWerkzeug, " +
            "Frank antwortet in Jarvis. Selbst melden mit programmier_fortschritt (MCP-Server Jarvis, auftrag_id=$nummer): stand=laeuft, sobald die App gefunden ist, " +
            "am Ende stand=fertig oder stand=fehler mit dem Grund. $ABSCHLUSS_MELDUNG " +
            "NACHTRÄGE kommen hier als Rückmeldung „Frank hat über Jarvis einen Nachtrag …“ an, auch nach dem Abschluss: umsetzen, wieder vollständig abschließen, erneut stand=fertig."
    else
        "FORTSCHRITT (AUFTRAG-ID: $nummer): Melde jeden wichtigen Schritt mit programmier_fortschritt (MCP-Server Jarvis, auftrag_id=$nummer, ein kurzer Satz): " +
            "zu Beginn und wenn die App gefunden ist (stand=laeuft), bei Programmierung, Commit oder Pull Request und Bau, am Ende stand=fertig oder stand=fehler mit dem Grund. " +
            "$ABSCHLUSS_MELDUNG Vor jeder Frage mit AskUserQuestion stand=frage mit der Frage melden. Ohne das Werkzeug ohne Meldungen weiterarbeiten. " +
            "NACHTRÄGE: Antwortet programmier_fortschritt mit „NACHTRAG VON FRANK“, gehört er zu diesem Auftrag: umsetzen und erneut melden. " +
            "Unmittelbar vor stand=fertig noch einmal stand=laeuft melden, damit ein später Nachtrag ankommt; kommt einer, ihn abarbeiten statt fertig zu melden."

    /**
     * Sol 6.2 im Codex CLI: keine Hooks, kein Jarvis-MCP, keine Rückfragen und Nachträge. Die Sitzung meldet selbst mit dem
     * MELDEN-Befehl, den die PC-Brücke über den Auftrag schreibt (jarvis_hook.py melde).
     */
    private fun fortschrittSol(nummer: String) =
        "FORTSCHRITT (AUFTRAG-ID: $nummer): Melde mit dem MELDEN-Befehl oben: laeuft, sobald die App gefunden ist, und bei jedem wichtigen Schritt " +
            "(Programmierung, Bau, Commit, Installation), am Ende fertig oder fehler mit dem Grund. $ABSCHLUSS_MELDUNG " +
            "Rückfragen an Frank sind in dieser Sitzung nicht möglich: Kleinigkeiten selbst entscheiden; fehlt eine echte Entscheidung von ihm, " +
            "melde sie mit laeuft als Frage und arbeite mit der sinnvollsten Annahme weiter."

    /**
     * Sol 6.2 in Codex Cloud: keine Hooks, kein Jarvis-MCP, keine Rückfragen. Gemeldet wird über `.claude/hooks/jarvis.sh`
     * (braucht JARVIS_MCP_URL in der Umgebung); Nachträge reisen wie in der Claude-Code-Cloud mit der Antwort zurück.
     */
    private fun fortschrittCodex(nummer: String): String {
        val melden = "bash .claude/hooks/jarvis.sh programmier_fortschritt '{\"auftrag_id\":\"$nummer\",\"stand\":\"laeuft\",\"schritt\":\"…\"}'"
        return "FORTSCHRITT (AUFTRAG-ID: $nummer): Arbeite nach den Cloud-Regeln (OpenLauncher/Profiles/ClaudeCode/sources/cloud.md), bei einer Android-App " +
            "bis zum Ende des Skills apk-update-cloud (PR, selbst mergen, GitHub baut, UpdateStation). Kein Codex-Review, nicht danach fragen. " +
            "Melde jeden wichtigen Schritt an Jarvis mit: $melden (stand laeuft, fertig oder fehler; schritt ein kurzer Satz ohne Anführungszeichen): " +
            "sobald die App gefunden ist, bei Programmierung, Pull Request und Bau, am Ende fertig oder fehler mit dem Grund. $ABSCHLUSS_MELDUNG " +
            "Rückfragen an Frank sind nicht möglich: Kleinigkeiten selbst entscheiden; fehlt eine echte Entscheidung, melde sie mit laeuft als Frage und " +
            "arbeite mit der sinnvollsten Annahme weiter. NACHTRÄGE: Antwortet die Meldung mit „NACHTRAG VON FRANK“, gehört er zu diesem Auftrag: umsetzen " +
            "und erneut melden. Unmittelbar vor fertig noch einmal laeuft melden, damit ein später Nachtrag ankommt."
    }

    /**
     * Eine Meldung des Hooks vom PC (Signal „programmieren“ über den Relay): ins Auftragsbuch, als Benachrichtigung und in
     * das Gespräch, aus dem der Auftrag kam. Mit „frage“ ist es eine Rückfrage, auf die der Hook wartet.
     */
    fun meldungVomServer(daten: JSONObject) {
        val auftragId = daten.optString("auftrag_id")
        if (daten.optString("signal") == "programmier_spiegel" || daten.optString("stand") == "spiegel") { spiegelEmpfangen(daten); return }
        daten.optJSONObject("lokal")?.let { if (!lokaleSitzung(auftragId, it, nachgereichtUm(daten))) return }
        if (daten.optString("stand") == "puls") {
            // Lebenszeichen: nur die drehende Anzeige auffrischen, keine Nachricht, keine Benachrichtigung. Ein gesperrter Auftrag
            // (Anmeldung, Störung) arbeitet nachweislich wieder, wenn der Puls eine Minute nach der Sperre kommt (ein früherer
            // stammt womöglich noch von vor dem Fehler); normalerweise meldet der Hook das selbst mit „anmeldung_ok“.
            val gesperrt = Auftragsbuch.finde(app, auftragId)?.takeIf { it.optString("stand") in GESPERRT }
            if (gesperrt != null && nachSperre(gesperrt, daten)) {
                Auftragsbuch.melde(app, auftragId, "laeuft", "▶️ Die Sitzung arbeitet wieder.", "")?.let { verteile(it, null, von = ProgrammierChat.VON_JARVIS); benachrichtige(it, vorlesen = it.optString("gespiegeltVon").isEmpty()) }
                return
            }
            Auftragsbuch.puls(app, auftragId, daten.optLong("hook_beginn"))?.let { aktivitaetMelden(it) }
            return
        }
        if (daten.optString("stand") in listOf("anmeldung_ok", "weiter")) {
            // Die Sperre ist aufgehoben (wieder angemeldet bzw. weiter nach einer Störung): läuft, und die Benachrichtigung
            // „Anmeldung erforderlich“ wird still durch den neuen Stand ersetzt.
            // Ohne Sperre in Jarvis (deren Meldung kam nie an) gibt es nichts aufzuheben.
            if (Auftragsbuch.finde(app, auftragId)?.optString("stand") !in GESPERRT) return
            Auftragsbuch.melde(app, auftragId, "laeuft", ProgrammierAbschluss.kuerzen(daten.optString("schritt"), ProgrammierAbschluss.MAX_MELDUNG), "", relayZeit = nachgereichtUm(daten))?.let { verteile(it, null); benachrichtige(it, vorlesen = it.optString("gespiegeltVon").isEmpty()) }
            return
        }
        if (daten.optString("stand") == "nachtrag") {
            // Ohne nachtrag_ids, mit problem_ids: Der Warter kann eingereihte Nachträge nicht zustellen. Ältere Jarvis-Fassungen
            // brechen hier ohne nachtrag_ids ab und lassen den Auftragsstand unberührt; der Relay quittiert dabei nichts.
            daten.optJSONArray("problem_ids")?.let { nachtragProblem(daten, it); return }
            // Der Hook hat Nachträge in die Sitzung gegeben: zugestellt, die Sitzung arbeitet wieder. Eine Nachquittung für
            // schon Zugestelltes ändert nichts und erscheint nicht noch einmal im Gespräch.
            val ids = daten.optJSONArray("nachtrag_ids")?.let { l -> (0 until l.length()).map { l.optString(it) }.toSet() } ?: return
            alsZugestellt(daten.optString("auftrag_id"), ids, daten.optString("schritt"), nachgereichtUm(daten))
            return
        }
        if (daten.optString("stand") == "frage_status") {
            daten.optJSONObject("frage")?.let { frageAusgang(daten.optString("auftrag_id"), it) }
            return
        }
        if (daten.optString("stand") == "nachtrag_problem") {
            // Fassung 1.8.949 meldete so; ab 1.8.954 kommt es als „nachtrag“ mit problem_ids (ältere Jarvis ignorieren das).
            nachtragProblem(daten, daten.optJSONArray("nachtrag_ids"))
            return
        }
        if (daten.optBoolean("spaet")) {
            spaeteQuittung(auftragId, daten)
            return
        }
        val frage = daten.optJSONObject("frage")
        // Dieselbe Rückfrage zweimal (der Hook wiederholt, wenn die Antwort des Servers ausblieb): nur einmal zeigen und melden.
        if (frage != null && Auftragsbuch.kenntFrage(app, frage.optString("frage_id"))) return
        // Ein Hook, der vor dem Fehler begann (async, spät dran), hebt eine Sperre nicht auf: Text zeigen, Stand bleibt gesperrt.
        val bisher = Auftragsbuch.finde(app, auftragId)
        val stand = daten.optString("stand").let { neu ->
            if (bisher != null && bisher.optString("stand") in GESPERRT && neu !in GESPERRT && frage == null && !nachSperre(bisher, daten)) bisher.optString("stand") else neu
        }
        // Der Abschlussbericht am Zugende (info) kommt ganz an: Früher schnitt take(4000) ihn wie der Hook mitten im Wort ab.
        val grenze = if (daten.optString("stand") == "info") ProgrammierAbschluss.MAX_BERICHT else ProgrammierAbschluss.MAX_MELDUNG
        val eintrag = Auftragsbuch.melde(app, auftragId, stand, ProgrammierAbschluss.kuerzen(daten.optString("schritt"), grenze), "", frage,
            sperrSeit = if (daten.optString("stand") in GESPERRT) daten.optLong("seit", System.currentTimeMillis() / 1000) else 0L,
            leerlauf = daten.optBoolean("leerlauf"), hookBeginn = daten.optLong("hook_beginn"), relayZeit = nachgereichtUm(daten), rechner = daten.optString("rechner"))
        if (eintrag == null) {
            // Unbekannter Auftrag: nie still verwerfen, sondern sichtbar im Logbuch (Grund für „Frage kam nicht an“). Kommt der Auftrag
            // gleich vom anderen Gerät (Spiegel „sitzung“ ist per HTTP oft langsamer als die Meldung), wird sie dann nachgereicht.
            Logbuch.system("Meldung ohne Auftrag", "${daten.optString("stand")} für ${daten.optString("auftrag_id")}: ${daten.optString("schritt").take(120)}")
            vorgemerkt(daten)
            return
        }
        // Wiederholte Sperre (gleicher Stand) oder alte Meldung während der Sperre: keine zweite Benachrichtigung.
        verteile(eintrag, frage, benachrichtigen = bisher?.optString("stand") != eintrag.optString("stand") || stand !in GESPERRT)
    }

    /**
     * Vom anderen Gerät (Handy oder Tablet) über den Server: was nur dort entstand. Beide Geräte zeigen so dieselbe Session; die
     * Meldungen der Sitzung selbst bekommt jedes Gerät ohnehin direkt vom Server.
     */
    private fun spiegelEmpfangen(d: JSONObject) {
        val id = d.optString("auftrag_id")
        when (d.optString("art")) {
            "sitzung" -> sitzungUebernehmen(d)
            "nachtrag" -> d.optJSONObject("nachtrag")?.let { Auftragsbuch.nachtragUebernehmen(app, id, it) }
            "zeile" -> {
                val n = d.optJSONObject("nachricht") ?: return
                // Dieselbe id auf beiden Geräten; eine am PC gestartete Sitzung hat auf jedem Gerät ihr eigenes Gespräch.
                val gespraech = d.optString("gespraech").takeIf { Gespraeche.vorhanden(app, it) } ?: Auftragsbuch.finde(app, id)?.optString("gespraech") ?: return
                if (gespraech.isEmpty() || gespraech in ProgrammierSpiegel.geloescht(app)) return
                val text = n.optString("text")
                ProgrammierSpiegel.eingegangen(gespraech, text)
                val anhaenge = n.optJSONArray("anhaenge")?.let { l -> (0 until l.length()).map { l.optString(it) } }.orEmpty()
                if (!ProgrammierChat.poste(app, gespraech, text, n.optString("art", "antwort"), n.optString("kontext"), anhaenge, vonMir = n.optBoolean("mir"), zeit = nachgereichtUm(d)))
                    ProgrammierSpiegel.eingangErledigt(gespraech, text)
            }
            "verlauf" -> if (ProgrammierSpiegel.verlaufAntwortErlaubt(app)) verlaufSpiegeln(erbitten = false)
            "weg" -> {
                val gespraech = d.optString("gespraech").ifEmpty { return }
                ProgrammierSpiegel.alsGeloeschtMerken(app, gespraech)
                Auftragsbuch.alleImGespraech(app, gespraech).filter { !it.optBoolean("lokal") }.forEach { Auftragsbuch.vergiss(app, it.optString("id")) }
                if (Auftragsbuch.alleImGespraech(app, gespraech).isEmpty()) Gespraeche.loeschen(app, gespraech)
                runCatching { de.frank.jarvis.abgleich.GedaechtnisAbgleich.beiGespraechen?.invoke() }
            }
        }
    }

    /** Meldungen zu Aufträgen, die dieses Gerät noch nicht kennt (höchstens 10 Minuten, je Auftrag 50). */
    private val vorab = java.util.concurrent.ConcurrentHashMap<String, MutableList<Pair<Long, JSONObject>>>()

    private fun vorgemerkt(daten: JSONObject) {
        val id = daten.optString("auftrag_id").uppercase().ifEmpty { return }
        val jetzt = System.currentTimeMillis()
        vorab.values.forEach { l -> synchronized(l) { l.removeAll { jetzt - it.first > 600_000L } } }
        vorab.entries.removeIf { it.value.isEmpty() && it.key != id }
        val liste = vorab.getOrPut(id) { mutableListOf() }
        synchronized(liste) { liste += jetzt to daten; while (liste.size > 50) liste.removeAt(0) }
    }

    /** Ein Auftrag vom anderen Gerät: ins Auftragsbuch und, wenn es fehlt, sein Gespräch mit derselben id. Was es schon gibt, bleibt. */
    private fun sitzungUebernehmen(d: JSONObject) {
        val eintrag = d.optJSONObject("eintrag") ?: run {
            // Ältere Session ohne Eintrag im Auftragsbuch: nur das Gespräch, mit Titel und Zeiten wie auf dem anderen Gerät.
            val g = d.optString("gespraech")
            val datei = d.optJSONObject("gespraech_datei")
            if (g.isNotEmpty() && datei != null && g !in ProgrammierSpiegel.geloescht(app) && Gespraeche.uebernehmen(app, g, datei))
                runCatching { de.frank.jarvis.abgleich.GedaechtnisAbgleich.beiGespraechen?.invoke() }
            return
        }
        val id = eintrag.optString("id").ifEmpty { return }
        val gespraech = eintrag.optString("gespraech")
        if (gespraech.isNotEmpty() && gespraech in ProgrammierSpiegel.geloescht(app)) return
        if (Auftragsbuch.finde(app, id) != null) return
        var geschrieben = false
        if (gespraech.isNotEmpty()) {
            val datei = d.optJSONObject("gespraech_datei") ?: JSONObject().put("titel", "Programmieren: " + eintrag.optString("app"))
                .put("erstellt", eintrag.optLong("start")).put("geaendert", eintrag.optLong("zeit"))
                .put("nachrichten", JSONArray().put(JSONObject().put("mir", true).put("text", ProgrammierChat.AUFTRAG_VORSPANN + eintrag.optString("app") + "):\n\n" + eintrag.optString("auftrag"))))
            geschrieben = Gespraeche.uebernehmen(app, gespraech, datei)
        }
        // Vorgelesen wird der Abschluss nur auf dem Gerät, auf dem Frank gesprochen hat.
        listOf("sprache", "sprachGespraech", "sprachSeit").forEach { eintrag.remove(it) }
        eintrag.put("gespiegeltVon", d.optString("von"))
        Auftragsbuch.uebernehmen(app, eintrag, d.optString("volltext"))
        if (gespraech.isNotEmpty()) Gespraeche.markieren(app, gespraech, eintrag.optLong("start"))
        // Neuer Auftrag in einer Session, die es hier schon gab: die Startzeile wie auf dem anderen Gerät.
        if (!geschrieben && gespraech.isNotEmpty() && d.optBoolean("live")) verteile(eintrag, null, benachrichtigen = false, von = ProgrammierChat.VON_JARVIS)
        aktivitaetMelden(eintrag)
        // Was vor dem Auftrag ankam (erste Schritte, eine frühe Rückfrage), jetzt in der Reihenfolge des Eingangs.
        vorab.remove(id.uppercase())?.let { l -> synchronized(l) { l.toList() } }?.forEach { (_, m) -> runCatching { meldungVomServer(m) } }
        Logbuch.system("Session vom anderen Gerät", "$id (${eintrag.optString("app")}) von ${d.optString("von")}" + if (d.optBoolean("live")) "" else ", aus dem Verlauf")
        runCatching { de.frank.jarvis.abgleich.GedaechtnisAbgleich.beiGespraechen?.invoke() }
    }

    /**
     * Der ganze Verlauf ans andere Gerät: jeder Auftrag im Auftragsbuch samt Gespräch, dazu ältere Programmier-Sessions, deren Auftrag
     * schon aus dem Auftragsbuch gefallen ist (nur das Gespräch). Am PC gestartete ohne Eintrag bleiben weg: Ihr Gespräch hat auf
     * jedem Gerät eine eigene id und erschiene doppelt.
     */
    private fun verlaufSpiegeln(erbitten: Boolean = true) {
        // Das andere Gerät schickt seinen Verlauf dann ebenfalls (auch wenn es seine Version schon länger hat).
        if (erbitten) ProgrammierSpiegel.verlaufErbitten(app)
        val ids = Auftragsbuch.alleIds(app)
        ids.forEach { spiegelSitzung(it, live = false) }
        val mitAuftrag = ids.mapNotNull { Auftragsbuch.finde(app, it)?.optString("gespraech") }.toSet()
        val weg = ProgrammierSpiegel.geloescht(app)
        Gespraeche.alle(app).filter { it.programmierung && it.id !in mitAuftrag && it.id !in weg && !ProgrammierChat.istLokal(it.titel) }.forEach { s ->
            Gespraeche.roh(app, s.id)?.let { g ->
                val rumpf = JSONObject().put("art", "sitzung").put("auftrag_id", "").put("gespraech", s.id).put("gespraech_datei", g)
                if (ProgrammierSpiegel.bytes(rumpf) < ProgrammierSpiegel.HOECHSTENS_BYTES) ProgrammierSpiegel.senden(app, rumpf)
            }
        }
        Logbuch.system("Verlauf ans andere Gerät", "${ids.size} Aufträge und ältere Programmier-Sessions gesendet")
    }

    /** Schickt den Auftrag [id] samt Gespräch ans andere Gerät ([live]: gerade gestartet, sonst aus dem Verlauf). */
    private fun spiegelSitzung(id: String, live: Boolean) {
        val eintrag = Auftragsbuch.finde(app, id) ?: return
        if (eintrag.optBoolean("lokal") || de.frank.jarvis.helfer.HelferAblauf.istBau(id)) return
        // Hier gelöschte Session: auch drüben nicht (wieder) anlegen.
        val gespraech = eintrag.optString("gespraech")
        if (gespraech.isNotEmpty() && (!Gespraeche.vorhanden(app, gespraech) || gespraech in ProgrammierSpiegel.geloescht(app))) return
        val rumpf = JSONObject().put("art", "sitzung").put("auftrag_id", id).put("live", live).put("eintrag", eintrag)
        AuftragsVolltext.lesen(app, id)?.let { rumpf.put("volltext", it) }
        Gespraeche.roh(app, gespraech)?.let { rumpf.put("gespraech_datei", it) }
        if (ProgrammierSpiegel.einpassen(rumpf)) ProgrammierSpiegel.senden(app, rumpf)
    }

    /**
     * Vom Relay nachgereichte Startbestätigung (oder ihr Ausbleiben) für einen Auftrag mit „Start unbestätigt“. Gilt nur, solange
     * der Eintrag noch unbestätigt ist: Hat sich die Sitzung inzwischen selbst gemeldet (läuft, Rückfrage, fertig …), gilt ihr Stand.
     */
    private fun spaeteQuittung(auftragId: String, daten: JSONObject) {
        if (Auftragsbuch.finde(app, auftragId)?.optString("stand") != STAND_UNKLAR) return
        val stand = daten.optString("stand")
        // Doch nicht gestartet: Ein neuer Start aus dem Gespräch darf nicht mehr als „läuft schon“ abgewiesen werden.
        if (stand == "fehler") {
            knopfStarts.entries.removeIf { it.value.nummer.equals(auftragId, ignoreCase = true) }
            vorwahlRunden.values.filter { it.start?.nummer.equals(auftragId, ignoreCase = true) }.forEach { it.start = null }
        }
        val eintrag = Auftragsbuch.melde(app, auftragId, stand, ProgrammierAbschluss.kuerzen(daten.optString("schritt"), ProgrammierAbschluss.MAX_MELDUNG), "",
            relayZeit = nachgereichtUm(daten)) ?: return
        verteile(eintrag, null, von = ProgrammierChat.VON_JARVIS)
    }

    /**
     * Eine am PC direkt gestartete Claude-Code-Sitzung (Feld „lokal“: Name, Ordner, Rechner, Claude-App-Link, hook, auftrag).
     * Beim ersten Lebenszeichen bekommt sie einen Eintrag im Auftragsbuch und ein eigenes Gespräch unter „Programmierung“;
     * die Nummer kommt fest aus ihrer session_id, dieselbe Sitzung landet also immer im selben Eintrag. false = Frank hat sie in
     * Jarvis entfernt: Dann bleibt sie weg, und der Relay erfährt es noch einmal (falls ihn die Entfernung nicht erreicht hatte).
     * [relayZeit] > 0: nach Funkstille nachgereicht; dann gilt der Eingang beim Relay als Start, wie auf dem anderen Gerät.
     */
    private fun lokaleSitzung(id: String, info: JSONObject, relayZeit: Long = 0L): Boolean {
        if (id.isBlank()) return false
        synchronized(lokalSperre) {
            if (id.uppercase() in entfernteLokale(app)) {
                lokalEntfernenSenden(app, id)
                return false
            }
            if (Auftragsbuch.finde(app, id) == null) {
                val name = info.optString("name").ifBlank { "Sitzung" }
                val rechner = info.optString("rechner")
                val auftrag = info.optString("auftrag")
                val start = System.currentTimeMillis().let { if (relayZeit > 0) minOf(relayZeit, it) else it }
                // Dieselbe id auf Handy und Tablet (aus der Nummer der Sitzung): Franks Zeilen finden dort dasselbe Gespräch.
                val gespraech = ProgrammierChat.lokalesGespraech(app, name, rechner, "pc" + id.lowercase(), start)
                Auftragsbuch.neu(app, id, name, ZIEL_PC, info.optString("link"), "💻 Gestartet auf dem PC", gespraech, auftrag, jetzt = start)
                Logbuch.system("Sitzung vom PC erkannt", "$id: $name auf $rechner" + if (info.optBoolean("hook")) "" else " (nur mitlesen)")
            }
            Auftragsbuch.lokalMerken(app, id, info)
        }
        return true
    }

    /**
     * Begann der Hook dieser Meldung nach dem Fehler, der den Auftrag gesperrt hat? Ältere Hooks schicken kein hook_beginn:
     * dann gilt eine Minute Abstand zur Sperre (ein früherer Puls stammt womöglich noch von vor dem Fehler).
     */
    private fun nachSperre(eintrag: JSONObject, daten: JSONObject): Boolean {
        val seit = eintrag.optLong("gesperrtSeit")
        val beginn = daten.optLong("hook_beginn")
        return if (seit > 0 && beginn > 0) beginn > seit else System.currentTimeMillis() - eintrag.optLong("zeit") >= 60_000L
    }

    /** Stand einer Rückfrage aus dem Wort des Servers bzw. des Hooks. */
    private fun standVomServer(status: String): String? = when (status) {
        "angenommen" -> RueckfrageStand.ANGENOMMEN
        "beantwortet" -> RueckfrageStand.BEANTWORTET
        "beantwortet_am_pc" -> RueckfrageStand.AM_PC_BEANTWORTET
        "am_pc", "freigegeben" -> RueckfrageStand.AM_PC
        "erledigt" -> RueckfrageStand.ERLEDIGT
        "verwaist", "unbekannt" -> RueckfrageStand.VERWAIST
        else -> null
    }

    /** Ausgang einer Rückfrage vom Hook (stand „frage_status“): überall als beantwortet bzw. am Rechner zeigen. */
    private fun frageAusgang(auftragId: String, frage: JSONObject) {
        val frageId = frage.optString("frage_id")
        val stand = standVomServer(frage.optString("status")) ?: return
        val eintrag = Auftragsbuch.zuFrage(app, frageId) ?: Auftragsbuch.finde(app, auftragId) ?: return
        val gespraech = eintrag.optString("gespraech")
        frageBeenden(frageId, stand, frage.optString("grund"))
        rueckfrageAnsageAbbrechen(frageId)
        if (stand in RueckfrageStand.BEANTWORTET_ALLE) rueckfrageMeldungWeg(eintrag.optString("id"), frageId)
        if (gespraech.isNotEmpty()) ProgrammierChat.rueckfrageStand(app, gespraech, frageId, stand, frage.optString("antwort"), frage.optString("grund"))
    }

    /**
     * Gleicht die Rückfragen mit dem Jarvis-Server ab: Eine Rückfrage, deren Meldung über die WebSocket verloren ging (halb
     * tote Verbindung, Ruhezustand), erscheint nachträglich im richtigen Gespräch; ein Ausgang, den Jarvis verpasst hat
     * (am Rechner beantwortet, Sitzung geschlossen), wird nachgetragen. Beim Verbinden mit dem Server und solange die App offen ist.
     */
    suspend fun fragenAbgleichen() = withContext(Dispatchers.IO) {
        if (e.serverHost.isBlank() || e.serverToken.isBlank()) return@withContext
        // Eigenständig: Jeder Nachtrag ist ein eigener Aufruf, den der Server bis zu 8 s halten kann; die Rückfragen gehen vor.
        nachtraegeImHintergrund()
        // Einmal je Version: alle Sessions dieses Geräts ans andere, das übernimmt, was ihm fehlt (gleicher Verlauf auf beiden).
        ProgrammierSpiegel.nachholen(app)
        if (ProgrammierSpiegel.verlaufFaellig(app)) verlaufSpiegeln()
        val anfrage = Request.Builder().url("https://${e.serverHost}/geraet/fragen").header("X-Jarvis-Token", e.serverToken).header(de.frank.jarvis.data.Geraet.KOPFZEILE, de.frank.jarvis.data.Geraet.kennung).get().build()
        val liste = runCatching {
            HTTP.newCall(anfrage).execute().use { a -> if (!a.isSuccessful) null else JSONObject(a.body?.string().orEmpty()).optJSONArray("fragen") }
        }.getOrNull() ?: return@withContext
        val jetzt = System.currentTimeMillis() / 1000
        for (i in 0 until liste.length()) {
            val f = liste.optJSONObject(i) ?: continue
            val frageId = f.optString("frage_id").takeIf { it.isNotEmpty() } ?: continue
            val eintrag = Auftragsbuch.finde(app, f.optString("auftrag_id")) ?: continue
            val gespraech = eintrag.optString("gespraech")
            val status = f.optString("status")
            val wartet = f.optBoolean("wartet")
            if (status == "offen") {
                val daSchon = gespraech.isNotEmpty() && ProgrammierChat.rueckfrageAendern(app, gespraech, frageId) { false }
                when {
                    !daSchon && wartet && !Auftragsbuch.kenntFrage(app, frageId) -> {
                        Logbuch.system("Rückfrage nachgereicht", "Auftrag ${eintrag.optString("id")}: Meldung kam nicht über die Verbindung, Abgleich mit dem Server")
                        val frage = f.optJSONObject("frage") ?: continue
                        Auftragsbuch.melde(app, eintrag.optString("id"), "frage", ProgrammierAbschluss.kuerzen(f.optString("schritt"), ProgrammierAbschluss.MAX_MELDUNG), "", frage)?.let { verteile(it, frage) }
                    }
                    daSchon && !wartet && jetzt - f.optLong("zeit") > 120 -> {
                        frageBeenden(frageId, RueckfrageStand.VERWAIST, "")
                        rueckfrageAnsageAbbrechen(frageId)
                        ProgrammierChat.rueckfrageStand(app, gespraech, frageId, RueckfrageStand.VERWAIST)
                    }
                    // Ohne Gesprächskarte: Niemand wartet mehr, das dafür angehaltene Vorlesen darf trotzdem weiter.
                    !wartet && jetzt - f.optLong("zeit") > 120 -> rueckfrageAnsageAbbrechen(frageId)
                }
                continue
            }
            val stand = standVomServer(status) ?: continue
            if (gespraech.isNotEmpty()) ProgrammierChat.rueckfrageStand(app, gespraech, frageId, stand, f.optString("antwort_text"), f.optString("grund"))
            if (stand in RueckfrageStand.BEANTWORTET_ALLE) rueckfrageMeldungWeg(eintrag.optString("id"), frageId)
            if (RueckfrageStand.endgueltig(stand)) {
                frageBeenden(frageId, stand, f.optString("grund"))
                rueckfrageAnsageAbbrechen(frageId)
            }
        }
    }

    /** Woher der Aufruf kommt: aus ChatGPT/MCP (ohne Jarvis-Gespräch) und das Jarvis-Gespräch dazu (leer = keins). */
    private suspend fun herkunft(): Pair<Boolean, String> {
        val ctx = kotlinx.coroutines.currentCoroutineContext()
        val ausChatGpt = ctx[ProgrammierChat.GespraechKennung] == null && ctx[ProgrammierChat.AusChatGpt] != null
        return ausChatGpt to (ctx[ProgrammierChat.GespraechKennung]?.id ?: if (ausChatGpt) "" else ProgrammierChat.aktivesGespraech.orEmpty())
    }

    /** Anfang der Angekommen-Meldung des Hooks am Rechner. */
    private val HOOK_ANGEKOMMEN = "📨 Nachtrag in der Sitzung angekommen:"

    /** Nachträge sind in der Sitzung angekommen: Stand zugestellt, die Sitzung arbeitet wieder, ein Satz ins Gespräch (je Nachtrag nur einmal). */
    /**
     * Der Warter am Rechner kann eingereihte Nachträge nicht in die Sitzung geben (ruht und lässt sich nicht wecken, oder beendet):
     * klar sagen statt still „eingereiht“. Kommt einer später doch an, wechselt er auf empfangen (alsZugestellt). Ein neuer Grund
     * (etwa „beendet“ nach „ruht“) ersetzt den alten. Die Meldung erreicht alle Geräte: Gesprächszeile nur vom Gerät des Nachtrags,
     * das sie selbst spiegelt.
     */
    private fun nachtragProblem(daten: JSONObject, liste: org.json.JSONArray?) {
        val ids = liste?.let { l -> (0 until l.length()).map { l.optString(it) }.toSet() } ?: return
        val grund = daten.optString("schritt").take(400)
        val auftragId = daten.optString("auftrag_id")
        val neu = Auftragsbuch.setzeNachtraege(app, auftragId, ids, setOf("angenommen", "fehler", GEHALTEN, "nicht_zustellbar"), "nicht_zustellbar", grund)
        if (neu.isEmpty()) return
        val e = Auftragsbuch.finde(app, auftragId) ?: return
        Logbuch.system("Nachtrag nicht zustellbar", "Auftrag ${e.optString("id")}: ${neu.joinToString { it.optString("id") }}: $grund")
        val eigene = neu.filter { it.optString("geraet").ifEmpty { de.frank.jarvis.data.Geraet.kennung } == de.frank.jarvis.data.Geraet.kennung }
        if (eigene.isEmpty()) return
        val wort = if (eigene.all { istNachricht(it.optString("id")) }) "Nachricht" else "Nachtrag"
        statusZeile(e, "⚠️ $wort ${eigene.joinToString(", ") { it.optString("id") }} nicht zugestellt: $grund")
    }

    private fun alsZugestellt(auftragId: String, ids: Set<String>, schritt: String, relayZeit: Long = 0L) {
        val neu = Auftragsbuch.setzeNachtraege(app, auftragId, ids, setOf("angenommen", "fehler", GEHALTEN, "nicht_zustellbar"), "zugestellt")
        if (neu.isEmpty()) return
        // Ältere Hooks schicken den Nachtragstext auf 300 Zeichen gekappt mit (mitten im Wort): Jarvis nimmt dann nur die Nummern und
        // einen Anhang-Hinweis; der vollständige Wortlaut steht schon als „📨 Nachtrag … an den Programmierer:“ im Gespräch (NTHHG5).
        val gekappt = schritt.startsWith(HOOK_ANGEKOMMEN)
        val text = schritt.takeUnless { it.isBlank() || gekappt } ?: run {
            if (neu.all { istNachricht(it.optString("id")) }) "✓ Beim Programmierer angekommen."
            else "📨 Nachtrag${vonGeraet(neu)} in der Sitzung angekommen: " + neu.joinToString(", ") { it.optString("id") } + "." +
                schritt.substringAfter(" ⚠️ Nicht übertragen:", "").let { if (it.isEmpty()) "" else " ⚠️ Nicht übertragen:$it" }
        }
        // Den Satz des Hooks meldet der Programmierer; ohne ihn schreibt Jarvis selbst, dass der Nachtrag angekommen ist.
        Auftragsbuch.melde(app, auftragId, "laeuft", ProgrammierAbschluss.kuerzen(text, ProgrammierAbschluss.MAX_MELDUNG), "", relayZeit = relayZeit)
            ?.let { verteile(it, null, von = if (schritt.isBlank()) ProgrammierChat.VON_JARVIS else ProgrammierChat.VON_PROGRAMMIERER) }
    }

    /**
     * Knopf „Nachtrag“ der Eingabeblase im Programmiergespräch [gespraech]: [text] (Franks Mitschrift) wird von der KI aufbereitet
     * ([NachtragsAufbereitung]) und geht dann als Nachtrag in die Sitzung dieses Gesprächs. Der Knopf ist Franks ausdrücklicher Wunsch;
     * Ziel ist der noch laufende Auftrag, sonst der jüngste. Bei einer Rückfrage der Aufbereitung trägt das Ergebnis sie in struktur.rueckfrage.
     */
    /** [nachtragPerKnopf] im App-weiten Bereich: Schließt Frank die App während der Aufbereitung, geht der Nachtrag trotzdem raus. */
    /**
     * Reparaturauftrag aus der Einrichtungs-Checkliste (Franks Wunsch vom 14.12.2026): startet [auftrag] direkt, ohne Modellrunde und ohne
     * Modellfrage, mit Opus 5.6 in Claude Code nach Franks Reihenfolge der Rechner, als eigene Session unter „Programmierung“.
     * Liefert die Nummer und das Ergebnis; „Unklar …“ gilt wie gestartet (nie ein zweiter Start).
     */
    fun einrichtungsReparaturStarten(zeile: String, appName: String, auftrag: String): kotlinx.coroutines.Deferred<Pair<String, Ergebnis>> =
        // App-weit statt im ViewModel: Wird die Ansicht mitten in der Übergabe beendet, kommen Auftragsbuch und Vermerk trotzdem an.
        baubereich.async {
            val r = runCatching { einrichtungsReparatur(appName, auftrag) }
                .getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; "" to Ergebnis(it.message ?: it.javaClass.simpleName, fehler = true) }
            if (r.first.isNotEmpty() && (!r.second.fehler || r.second.text.startsWith("Unklar"))) EinrichtungsReparatur.vermerken(app, zeile, r.first)
            r
        }

    /**
     * Startet [auftrag] unter der vorab vergebenen [nummer] ([neueNummerFuerHelfer]) wie einen Reparaturauftrag der Einrichtung: sofort, Opus 5.6 in
     * Claude Code, eigene Session, ohne Modellfrage. [vorStart] läuft unmittelbar vor dem Start. Für den Knopf „Fehler an Programmierer senden“ unter Aktivität ([AktivitaetsAuftrag]).
     */
    suspend fun direktauftrag(appName: String, auftrag: String, nummer: String, vorStart: () -> Unit = {}): Ergebnis {
        if (zieleFuerAuftrag(auftrag, "", MODELL_OPUS).isEmpty()) return Ergebnis(fehltFuerAuftrag(auftrag, MODELL_OPUS), fehler = true)
        // Anhänge schon hier hochladen (der Start findet sie dann beim Relay vor): Ab [vorStart] kann der Auftrag wirklich hinausgehen.
        try { anhaengeHochladen() } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) {
            return Ergebnis("Der Auftrag ist nicht gestartet: ${fehler.message}", fehler = true, ursache = fehler)
        }
        vorStart()
        return einrichtungsReparatur(appName, auftrag, nummer).second
    }

    private suspend fun einrichtungsReparatur(appName: String, auftrag: String, nummer: String = Auftragsbuch.neueNummer()): Pair<String, Ergebnis> {
        // Eigenes Gespräch erzwingen: Ohne Kennung nähme herkunft() das gerade offene Gespräch.
        val ergebnis = withContext(ProgrammierChat.GespraechKennung("") + ServerWahl("") + AbschlussWahl("", null)) {
            starteErstes(zieleFuerAuftrag(auftrag, "", MODELL_OPUS), appName, auftrag, false, nummer, neu = true, MODELL_OPUS, CLI_CODEX)
        }
        return nummer to ergebnis
    }

    /** Arbeitet in diesem Gespräch gerade eine Programmier-Sitzung, wartet sie (auf Franks Antwort, Anmeldung, Limit) oder ist ihr Start noch unbestätigt? */
    fun sitzungLaeuft(gespraech: String): Boolean = Auftragsbuch.alleImGespraech(app, gespraech).any { it.optString("stand") in listOf("laeuft", "frage", STAND_UNKLAR) + GESPERRT }

    fun nachtragPerKnopfStarten(gespraech: String, text: String, anhaenge: List<de.frank.jarvis.data.Anhang>): kotlinx.coroutines.Deferred<Ergebnis> =
        baubereich.async { runCatching { nachtragPerKnopf(gespraech, text, anhaenge) }.getOrElse { Ergebnis(it.message ?: "Der Nachtrag ging nicht raus.", fehler = true) } }

    suspend fun nachtragPerKnopf(gespraech: String, text: String, anhaenge: List<de.frank.jarvis.data.Anhang> = emptyList()): Ergebnis {
        val auftraege = Auftragsbuch.alleImGespraech(app, gespraech)
        val id = (auftraege.lastOrNull { it.optString("stand") in listOf("laeuft", "frage") } ?: auftraege.lastOrNull())?.optString("id")
            ?: return Ergebnis("In diesem Gespräch läuft keine Programmier-Sitzung, der Nachtrag wurde nicht gesendet.", fehler = true)
        val worte = "Nachtrag in die gleiche Session $id"
        return withContext(ProgrammierChat.GespraechKennung(gespraech) + ProgrammierChat.FranksWorte(worte, streng = true) + ProgrammierChat.AuftragsAnhaenge(anhaenge)) {
            nachtrag(id, DiktatTrenner.auftrag(text), worte, roh = text)
        }
    }

    /**
     * Ein Nachtrag an einen bestehenden Auftrag, in die angegebene bzw. eindeutig gemeinte Sitzung ([NachtragsRegel.ziel]; seit
     * 18.12.2026 ohne zusätzliche Schutzregel); nur ohne bestimmbares Ziel wird nichts gesendet und das Modell fragt Frank. Nie ein neuer Auftrag, nie eine
     * andere Sitzung. Am PC über den Relay an den Hook genau dieser Sitzung, in der Cloud mit der nächsten Fortschrittsmeldung.
     */
    private suspend fun nachtrag(auftragId: String, text: String, worte: String, roh: String? = null): Ergebnis {
        val (ausChatGpt, gespraech) = herkunft()
        if (text.length < 3) return Ergebnis("Der Nachtrag ist leer. Formuliere ihn vollständig aus.", fehler = true)
        // Im Standard-Chat zählen Franks eigene Worte (getippt oder eingesprochen), nicht die Deutung des Modells.
        val franks = kotlinx.coroutines.currentCoroutineContext()[ProgrammierChat.FranksWorte]
        // Über den Menüpunkt „Programmierer“ hat Frank ausdrücklich einen NEUEN Auftrag gewählt: der geht über programmieren,
        // außer er sagt darin selbst einen Nachtrag an.
        franks?.aktuell?.let { ProgrammiererVorlage.aufgabe(it) }?.takeIf { !NachtragsRegel.ausdruecklich(it) }?.let {
            return Ergebnis("Nichts wurde gesendet: Frank hat das über den Menüpunkt „Programmierer“ als neuen Auftrag geschickt. Nimm programmieren.", fehler = true)
        }
        // Seine aktuelle Nachricht entscheidet; ein bloßes „Ja“ zählt mit der Rückfrage davor (NachtragsRegel.pruefWorte). Früher
        // entschieden die letzten zwei Nachrichten zusammen: Ein darin zitiertes „neuer … Auftrag“ blockierte so jedes „Nachtrag“.
        val pruefWorte = when {
            franks == null -> worte
            franks.streng -> NachtragsRegel.pruefWorte(franks.aktuell, franks.vorher, franks.angebot)
            else -> NachtragsRegel.pruefWorte(franks.aktuell, null, franks.angebot) + "\n" + worte
        }
        val imGespraech = if (gespraech.isEmpty()) emptyList() else Auftragsbuch.alleImGespraech(app, gespraech)
        val gestartet = if (gespraech.isEmpty()) emptyList() else Auftragsbuch.gestartetAus(app, gespraech)
        // Antwortet Frank auf eine Rückfrage der Nachtrags-Aufbereitung, ist seine Antwort Teil genau dieses Nachtrags (sonst sperrte
        // die Regel sie mangels „Nachtrag“ und Jarvis fragte im Kreis). Nur im selben Gespräch, binnen zehn Minuten, gleiche Sitzung.
        val offen = if (roh == null && gespraech.isNotEmpty()) offeneAufbereitungsFrage(gespraech, auftragId) else null
        val ziel = if (offen != null) NachtragsRegel.Ziel.Auftrag(offen.auftragId)
            else NachtragsRegel.ziel(auftragId, pruefWorte, Auftragsbuch.alleIds(app), imGespraech.map { it.optString("id") },
                imGespraech.filter { it.optString("stand") in listOf("laeuft", "frage") }.map { it.optString("id") }, gestartet.map { it.optString("id") })
        if (ziel is NachtragsRegel.Ziel.Nachfrage) {
            Logbuch.system("programmier_nachtrag nicht gesendet", "${ziel.grund}, auftrag_id „$auftragId“")
            val auswahl = (imGespraech + gestartet).reversed().joinToString("\n") { "- " + Auftragsbuch.kurzZeile(it) }
                .ifEmpty { Auftragsbuch.kandidatenText(app, "") }
            return Ergebnis("Nichts wurde gesendet. " + when (ziel.grund) {
                NachtragsRegel.KEIN_WUNSCH -> "Frank hat keinen Nachtrag in eine bestehende Sitzung ausdrücklich verlangt. Ordne seinen Wunsch nicht selbst zu: Frag ihn kurz, " +
                    "ob das ein neuer, eigener Auftrag werden soll (dann programmieren) oder ein Nachtrag in eine bestehende Sitzung, und in welche."
                NachtragsRegel.WIDERSPRUCH -> "Die angegebene auftrag_id passt nicht zu der Sitzung, die Frank bezeichnet hat. Wähle nicht selbst: Frag Frank, welche Sitzung er meint."
                NachtragsRegel.MEHRDEUTIG -> "Die gemeinte Sitzung ist nicht eindeutig. Wähle nicht selbst: Frag Frank kurz, welche er meint."
                else -> "Es ist keine Sitzung bezeichnet. Frag Frank kurz, welche er meint; wähle nicht selbst."
            } + "\n" + auswahl, fehler = true)
        }
        val zielId = (ziel as NachtragsRegel.Ziel.Auftrag).id
        val eintrag = Auftragsbuch.finde(app, zielId) ?: return Ergebnis("Einen Programmierauftrag $zielId kennt Jarvis nicht. Nichts wurde gesendet. " +
            "Frag Frank, welche Sitzung er meint. " + Auftragsbuch.kandidatenText(app, ""), fehler = true)
        val id = eintrag.optString("id")
        val appName = eintrag.optString("app")
        val cloud = inDerCloud(eintrag.optString("ziel"))
        if (!NachtragsRegel.zustellbar(cloud, eintrag.optString("stand"))) {
            return Ergebnis("Nicht zustellbar: Die Cloud-Sitzung von Auftrag $id ($appName) ist beendet (${Auftragsbuch.standText(eintrag.optString("stand"))}) und lässt sich " +
                "nicht fortsetzen. Der Nachtrag wurde nicht gesendet. Sag Frank das offen und starte keinen Ersatzauftrag; einen neuen Auftrag nur, wenn Frank ihn danach " +
                "ausdrücklich verlangt.", fehler = true)
        }
        // Am PC gestartet, aber ohne Jarvis-Hooks (lief schon vor dem Update): Jarvis liest nur mit, nichts kommt hinein.
        if (eintrag.optBoolean("lokal") && !eintrag.optBoolean("lokalHook")) {
            return Ergebnis("Nicht zustellbar: Die Sitzung $id ($appName) wurde am PC gestartet, bevor Jarvis sie begleiten konnte; Jarvis liest dort nur mit. " +
                "Der Nachtrag wurde nicht gesendet. Sag Frank das offen: Setzt er die Sitzung am PC mit claude --resume fort, gehen Nachträge und Rückfragen " +
                "unter derselben Nummer direkt hinein.", fehler = true)
        }
        // KI-Aufbereitung (Auftrag ZL6E4): Gesendet und im Gespräch angezeigt wird nur die aufbereitete Fassung. Scheitert sie,
        // geht nichts raus und Franks Worte bleiben erhalten. Über den Knopf zählt die Mitschrift [roh]; im Gespräch Franks aktuelle
        // Nachricht mit der Fassung des Modells als Entwurf; über ChatGPT/MCP dessen Text.
        // Im Gespräch setzt Jarvis FranksWorte immer streng; den Knopf erkennt man an [roh], nicht daran.
        val franksRoh = roh ?: franks?.aktuell?.takeIf { it.isNotBlank() }
        val rohText = (offen?.let { it.roh + "\n\nFranks Antwort auf die Rückfrage „" + it.frage + "“: " } ?: "") + (franksRoh ?: text)
        val entwurf = if (roh == null && franksRoh != null) text else null
        val anzahlAnhaenge = kotlinx.coroutines.currentCoroutineContext()[ProgrammierChat.AuftragsAnhaenge]?.takeIf { !it.verbraucht }?.liste?.size ?: 0
        return nachtragSperre(id).withLock {
            // Dieselben Worte binnen 30 Minuten (erneutes Senden nach einem Fehler): dieselbe Fassung wie zuvor, damit der Doppelschutz greift.
            val rohSchluessel = NachtragsAufbereitung.rohSchluessel(rohText, entwurf)
            val fertig = Auftragsbuch.aufbereitetZu(app, id, rohSchluessel) ?: if (!NachtragsAufbereitung.noetig(rohText)) text
                else when (val a = nachtragAufbereiten(eintrag, rohText, entwurf, gespraech, anzahlAnhaenge)) {
                    null -> return@withLock Ergebnis("Der Nachtrag wurde nicht gesendet: Die KI-Aufbereitung ist gescheitert (Modell nicht erreichbar, Zeitlimit oder " +
                        "unbrauchbare Antwort). Franks Worte sind erhalten; bitte noch einmal senden. Ungeprüft geht nichts an die Sitzung.", fehler = true)
                    is NachtragsAufbereitung.Antwort.Rueckfrage -> {
                        if (gespraech.isNotEmpty()) aufbereitungsFragen[gespraech] = AufbereitungsFrage(id, rohText, a.frage, System.currentTimeMillis())
                        return@withLock Ergebnis("Nichts wurde gesendet: Vor der Übergabe ist unklar, was Frank meint. " +
                            "Frag ihn genau das: ${a.frage} Gib seine Antwort danach mit programmier_nachtrag weiter; sie gehört zu genau diesem Nachtrag.", fehler = true,
                            struktur = JSONObject().put("rueckfrage", a.frage))
                    }
                    is NachtragsAufbereitung.Antwort.Text -> DiktatTrenner.auftrag(a.text).takeIf { it.length <= NachtragsAufbereitung.HOECHSTENS }
                        ?: return@withLock Ergebnis("Der Nachtrag wurde nicht gesendet: Aufbereitet ist er länger als ${NachtragsAufbereitung.HOECHSTENS} Zeichen und " +
                            "würde gekürzt. Bitte in zwei Nachträge teilen.", fehler = true)
                }
            if (gespraech.isNotEmpty()) aufbereitungsFragen.remove(gespraech)
            Logbuch.system("Nachtrag aufbereitet", "Auftrag $id\nROH: ${rohText.take(2_000)}\nGESENDET: ${fertig.take(2_000)}")
            nachtragAnlegen(eintrag, fertig, rohSchluessel, cloud, ausChatGpt, gespraech)
        }
    }

    /**
     * Läuft ein Auftrag im Gespräch, aus dem er kam (kein eigenes Gespräch), steht der gesendete Auftrag dort vollständig und wörtlich
     * (Franks Wunsch, Nachtrag NBEJKZ): Im eigenen Gespräch ist er ohnehin die erste Nachricht.
     */
    private fun auftragZeigen(gespraech: String, appName: String, auftrag: String, bestaetigt: Boolean = true) {
        if (gespraech.isEmpty()) return
        ProgrammierChat.poste(app, gespraech, "📤 An den Programmierer ($appName)" + (if (bestaetigt) "" else ", Start noch nicht bestätigt") + ", vollständig:\n\n$auftrag", "antwort")
    }

    /** Offene Rückfrage der Nachtrags-Aufbereitung je Gespräch: Franks nächste Antwort gehört zu genau diesem Nachtrag. */
    private class AufbereitungsFrage(val auftragId: String, val roh: String, val frage: String, val zeit: Long)
    private val aufbereitungsFragen = java.util.concurrent.ConcurrentHashMap<String, AufbereitungsFrage>()
    private fun offeneAufbereitungsFrage(gespraech: String, auftragId: String): AufbereitungsFrage? =
        aufbereitungsFragen[gespraech]?.takeIf { System.currentTimeMillis() - it.zeit < 10 * 60_000L && (auftragId.isEmpty() || it.auftragId.equals(auftragId, ignoreCase = true)) }

    /** Je Auftrag nur ein Nachtrag gleichzeitig in Aufbereitung und Anlage: sonst zwei Fassungen derselben Worte, der Doppelschutz griffe nicht. */
    private val nachtragSperren = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private fun nachtragSperre(id: String) = nachtragSperren.getOrPut(id.uppercase()) { kotlinx.coroutines.sync.Mutex() }

    /**
     * Die KI-Aufbereitung eines Nachtrags (siehe [NachtragsAufbereitung]) mit Franks Modell, ohne Werkzeuge und ohne Gesamtbild: Sie
     * berührt weder Mikrofon noch Vorlesen. null = gescheitert (nicht verbunden, Zeitlimit, Modellfehler, unbrauchbare Antwort).
     */
    private suspend fun nachtragAufbereiten(eintrag: JSONObject, roh: String, entwurf: String?, aufrufGespraech: String, anhaenge: Int): NachtragsAufbereitung.Antwort? {
        val id = eintrag.optString("id")
        val agent = de.frank.jarvis.agent.JarvisAgent(app)
        if (!agent.verbunden) { Logbuch.system("Nachtrag nicht aufbereitet", "$id: kein Modell verbunden"); return null }
        val eingabe = withContext(Dispatchers.IO) {
            fun zeilen(g: String) = if (g.isEmpty()) emptyList() else runCatching { Gespraeche.laden(app, g)?.second.orEmpty() }.getOrDefault(emptyList())
                .filter { it.art != ProgrammierChat.ART_MODELLWAHL && !ProgrammierChat.istAuftragsVorspann(it.text) }
                .map { NachtragsAufbereitung.Zeile(it.vonMir, it.text) }
            val sitzung = eintrag.optString("gespraech")
            val fruehere = eintrag.optJSONArray("nachtraege")?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it) } }.orEmpty()
                .filter { !istNachricht(it.optString("id")) }.map { it.optString("aufbereitet").ifEmpty { it.optString("text") } }
            NachtragsAufbereitung.eingabe(roh, entwurf, eintrag.optString("app"), AuftragsVolltext.lesen(app, id) ?: eintrag.optString("auftrag"), fruehere,
                zeilen(sitzung), if (aufrufGespraech != sitzung) zeilen(aufrufGespraech) else emptyList(), anhaenge)
        }
        val e = de.frank.jarvis.data.Einstellungen.get(app)
        // Höchstens mittlere Denkstufe: Eine hohe Chat-Stufe liefe regelmäßig ins Zeitlimit, und dann ginge kein Nachtrag mehr raus.
        val stufe = minOf(e.denkstufe, de.frank.jarvis.auth.ReasoningEffort.MEDIUM)
        val beginn = System.currentTimeMillis()
        val antwort = kotlinx.coroutines.withTimeoutOrNull(NachtragsAufbereitung.ZEITLIMIT_MS) {
            runCatching { agent.auth.streamChat(NachtragsAufbereitung.ANWEISUNG, listOf(de.frank.jarvis.auth.ChatTurn("user", eingabe)), e.modell, stufe) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Logbuch.fehler("Nachtrag aufbereiten", it) }.getOrNull()
        }
        val ergebnis = NachtragsAufbereitung.auswerten(antwort)
        Logbuch.dauer(if (ergebnis == null) "Nachtrag-Aufbereitung gescheitert" else "Nachtrag aufbereitet", System.currentTimeMillis() - beginn,
            "$id, ${e.modell.label}, ${stufe.label}" + if (antwort == null) ", keine Antwort (Zeitlimit oder Modellfehler)" else "")
        return ergebnis
    }

    /** Legt den fertig aufbereiteten Nachtrag [text] an und stellt ihn zu; im Gespräch der Session steht genau dieser Text. */
    private suspend fun nachtragAnlegen(eintrag: JSONObject, text: String, rohSchluessel: String, cloud: Boolean, ausChatGpt: Boolean, gespraech: String): Ergebnis {
        val id = eintrag.optString("id")
        val appName = eintrag.optString("app")
        // Erst vollständig beim Relay, dann der Nachtrag: Nie ein Nachtrag, dessen Bilder fehlen.
        val anhaenge = try { anhaengeHochladen(nachtrag = true) } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) {
            return Ergebnis("Der Nachtrag wurde nicht gesendet: ${fehler.message} Bitte noch einmal senden.", fehler = true, ursache = fehler)
        }
        // Die Prüfsummen gehören in den Vergleich: Gleicher Text mit anderem Anhang („Siehe die Anhänge.“) ist ein neuer Nachtrag, kein doppelter.
        val schluessel = (0 until anhaenge.length()).joinToString(",") { anhaenge.getJSONObject(it).optString("sha") }
        val cloudAnhaenge = if (cloud) cloudAnhangText(anhaenge) else ""
        val (n, doppelt) = Auftragsbuch.nachtragNeu(app, id, text.take(4_000) + cloudAnhaenge, if (ausChatGpt) "ChatGPT/MCP" else "Jarvis", schluessel = schluessel,
            roh = rohSchluessel, aufbereitet = text)
            ?: return Ergebnis("Den Auftrag $id gibt es nicht mehr im Auftragsbuch. Nichts wurde gesendet.", fehler = true)
        val nummer = n.optString("id")
        if (doppelt && n.optString("stand") !in listOf("angenommen", "fehler")) {
            val stand = if (n.optString("stand") == GEHALTEN) "wartet auf die Antwort zur Rückfrage" else n.optString("stand")
            return Ergebnis("Diesen Nachtrag hat Auftrag $id ($appName) schon (Nachtrag $nummer, $stand). Nichts wurde doppelt gesendet.",
                struktur = JSONObject().put("doppelt", true))
        }
        val zielGespraech = eintrag.optString("gespraech")
        // Das andere Gerät kennt den Nachtrag danach unter derselben Nummer: Die Quittung des Hooks passt dort ebenso.
        if (!doppelt) ProgrammierSpiegel.senden(app, JSONObject().put("art", "nachtrag").put("auftrag_id", id).put("nachtrag", n))
        // Im Gespräch der Session steht genau der gesendete Text, vollständig (Auftrag ZL6E4), nie Franks unbearbeitete Mitschrift.
        if (!doppelt && zielGespraech.isNotEmpty()) {
            val herkunft = if (zielGespraech == gespraech) "" else if (ausChatGpt) " (über ChatGPT/MCP)" else " (aus einem anderen Gespräch)"
            // Als Jarvis-Zeile, nicht als Franks Nachricht: Die Auswertung seiner Worte (Nachtragswunsch, „Ja“) darf sie nie für seine halten.
            val mit = anhaenge.length().takeIf { it > 0 }?.let { " (mit $it Anhang/Anhängen)" }.orEmpty()
            val zeile = "📨 Nachtrag $nummer$herkunft an den Programmierer$mit:\n\n$text"
            // Offenes Gespräch: Das Speichern spiegelt die Zeile selbst aufs andere Gerät; sonst hier.
            if (!ProgrammierChat.poste(app, zielGespraech, zeile, "antwort"))
                ProgrammierSpiegel.senden(app, JSONObject().put("art", "zeile").put("auftrag_id", id).put("gespraech", zielGespraech)
                    .put("nachricht", JSONObject().put("mir", false).put("text", zeile).put("art", "antwort")))
        }
        // Vollständig merken (Text ohne Kürzung, Anhänge): Scheitert das Senden, schickt der Abgleich beim nächsten Verbinden genau das nach.
        if (!cloud) Auftragsbuch.nutzlastMerken(app, id, nummer, text, anhaenge)
        if (cloud) {
            anhaengeVerbraucht(nachtrag = true)
            return Ergebnis("Angenommen: Nachtrag $nummer für Auftrag $id ($appName) liegt bereit. Die Cloud-Sitzung bekommt ihn mit ihrer nächsten Fortschrittsmeldung; " +
                "zugestellt ist er erst, wenn programmierauftraege das zeigt. Meldet sie sich nicht mehr, kommt er nicht an; eine neue Sitzung startet Jarvis nicht von selbst.")
        }
        // Frisch gelesen: Während der Aufbereitung kann eine Rückfrage dazugekommen oder erledigt sein. Steht noch ein früherer
        // Nachtrag an, reiht sich dieser dahinter ein, statt ihn zu überholen.
        Auftragsbuch.finde(app, id)?.takeIf { wartetAufAntwort(it) || gehaltene(id).isNotEmpty() }?.let { jetzt ->
            Auftragsbuch.setzeNachtraege(app, id, setOf(nummer), setOf("angenommen", "fehler"), GEHALTEN)
            anhaengeVerbraucht(nachtrag = true)
            Logbuch.system("Nachtrag wartet auf Rückfrage", "Auftrag $id, Nachtrag $nummer")
            statusZeile(jetzt, "⏳ Nachtrag $nummer wartet, bis die Rückfrage erledigt ist, und geht dann von selbst in die Sitzung.")
            gehaltenZustellen(id)
            val frage = jetzt.optJSONObject("offeneFrage") ?: return Ergebnis("Angenommen und vorgemerkt, noch nicht zugestellt: Nachtrag $nummer für Auftrag $id ($appName). " +
                "Die Rückfrage der Sitzung wird gerade am Rechner beantwortet oder ist eben erst erledigt; danach stellt Jarvis ihn von selbst zu. Nicht noch einmal senden.")
            return Ergebnis("Angenommen und vorgemerkt, noch nicht zugestellt: Nachtrag $nummer für Auftrag $id ($appName). Die Sitzung wartet gerade auf eine Antwort zu ihrer " +
                "Rückfrage (frage_id ${frage.optString("frage_id")}): ${Auftragsbuch.frageText(frage)} Sobald sie beantwortet oder abgelaufen ist, stellt Jarvis den Nachtrag " +
                "von selbst zu; nicht noch einmal senden. War der Text die Antwort auf diese Rückfrage, gib sie mit programmier_antwort weiter und nenne dort ersetzt_nachtrag=$nummer, sonst kommt sie doppelt an.")
        }
        val antwort = runCatching { anSitzung(id, nummer, text, anhaenge) }.getOrElse { fehler ->
            Auftragsbuch.setzeNachtraege(app, id, setOf(nummer), setOf("angenommen"), "fehler")
            nachsendenPlanen()
            return Ergebnis("Noch NICHT zugestellt: Nachtrag $nummer ist nicht beim Jarvis-Server angekommen (${fehler.message ?: fehler.javaClass.simpleName}). " +
                "Er ist im Auftrag $id gespeichert, und Jarvis schickt ihn von selbst nach, sobald die Verbindung wieder steht (genau einmal, nur in diese Sitzung). " +
                "Sag Frank das kurz; er muss ihn nicht noch einmal sprechen.", fehler = true, struktur = JSONObject().put("gespeichert", true))
        }
        anhaengeVerbraucht(nachtrag = true)
        if (antwort.optBoolean("zugestellt")) {
            alsZugestellt(id, setOf(nummer), "")
            return Ergebnis("Zugestellt: Nachtrag $nummer ist in derselben Sitzung von Auftrag $id ($appName) angekommen, sie arbeitet ihn jetzt ab. " +
                "Umgesetzt ist er, wenn programmierauftraege ihn als bearbeitet zeigt.")
        }
        val vor = kontaktVor(antwort)
        val arbeitet = arbeitet(antwort)
        return when {
            // Der Relay hat schon bis zu 8 s auf die Übernahme gewartet: Kam sie nicht, ist die Sitzung womöglich gerade geschlossen worden.
            antwort.optBoolean("wartet") -> Ergebnis("Angenommen, aber noch NICHT zugestellt: Nachtrag $nummer für Auftrag $id ($appName). Die Sitzung hat eben noch auf " +
                "Nachträge gewartet, ihn aber nicht sofort übernommen; vielleicht wurde sie gerade geschlossen. Er bleibt eingereiht und geht nur in genau diese Sitzung; " +
                "ob er ankommt, zeigt programmierauftraege. Eine neue Sitzung startet Jarvis nicht von selbst.")
            arbeitet -> Ergebnis("Angenommen und eingereiht: Nachtrag $nummer für Auftrag $id ($appName). Die Sitzung arbeitet gerade (letztes Lebenszeichen vor " +
                "${zeitspanne(vor)}) und bekommt ihn mit ihrem nächsten Arbeitsschritt, meist binnen Sekunden; sobald er angekommen ist, steht im Gespräch " +
                "„Nachtrag in der Sitzung angekommen“.")
            else -> Ergebnis("Angenommen, aber NICHT zugestellt: Die Sitzung von Auftrag $id ($appName) ist gerade nicht erreichbar (" +
                (if (vor < 0) "seit dem letzten Neustart des Jarvis-Servers kein Lebenszeichen" else "letztes Lebenszeichen vor ${zeitspanne(vor)}") + "; " +
                (if (antwort.optBoolean("pc")) "der PC ist an" else "der PC ist aus oder die PC-Brücke läuft nicht") + "). Vermutlich ist die Sitzung geschlossen oder " +
                "wartet ohne Nachtrags-Empfang. Nachtrag $nummer bleibt sieben Tage eingereiht und geht nur in genau diese Sitzung, sobald sie sich wieder meldet. " +
                "Sag Frank das offen; einen Ersatzauftrag startet Jarvis nicht.")
        }
    }

    /** Wann ein Nachtrag zuletzt beim Server nachgefragt wurde (Nummer -> Millisekunden), damit jedes Öffnen der App nicht alle neu schickt. */
    private val nachtragGeprueft = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Wie oft ein angenommener Nachtrag schon nachgefragt wurde: höchstens dreimal, der Doppelschutz des Servers ist begrenzt. */
    private val nachtragStichproben = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** Der eine laufende Abgleich bzw. Wiederholplan; ein neuer Anstoß ersetzt keinen laufenden. */
    @Volatile private var nachtragLauf: kotlinx.coroutines.Job? = null
    @Volatile private var nachtragPlan: kotlinx.coroutines.Job? = null

    /** Wartet die Sitzung dieses Auftrags gerade auf eine Antwort zu ihrer Rückfrage ([NachtragsRegel.wartetAufAntwort])? */
    private fun wartetAufAntwort(eintrag: JSONObject): Boolean {
        val frage = eintrag.optJSONObject("offeneFrage")
        // „pc“ heißt nur: Eine ruhende Sitzung wartet am Rechner auf die nächste Eingabe. Dort kommt ein Nachtrag richtig an.
        val amPc = eintrag.optString("fragtAmPc").let { it.isNotEmpty() && it != "pc" }
        return NachtragsRegel.wartetAufAntwort(inDerCloud(eintrag.optString("ziel")), eintrag.optString("stand"), frage != null, frage?.optLong("bis") ?: 0L,
            frage?.optLong("eingang") ?: 0L, if (amPc) eintrag.optLong("dialogAmPcSeit") else 0L, System.currentTimeMillis())
    }
    private fun wartetAufAntwort(id: String): Boolean = Auftragsbuch.finde(app, id)?.let { wartetAufAntwort(it) } == true

    /** Die vorgemerkten Nachträge dieses Auftrags in der Reihenfolge, in der Frank sie gesagt hat. */
    private fun gehaltene(id: String): List<Pair<JSONObject, JSONObject>> =
        Auftragsbuch.offeneNachtraege(app).filter { (e, n) -> e.optString("id").equals(id, ignoreCase = true) && n.optString("stand") == GEHALTEN }

    /** Aufträge, deren Rückfrage gerade [gehaltenZustellen] abwartet. */
    private val halteWaechter: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * Stellt die vorgemerkten Nachträge von Auftrag [id] der Reihe nach zu, sobald seine Rückfrage erledigt ist, gleich auf welchem Weg
     * (Jarvis, Rechner, Frist). Genau ein Wächter je Auftrag, sonst überholte ein späterer Nachtrag („doch lieber blau“) den früheren.
     * Kurzer Nachlauf: Am Rechner wird die Antwort dann gerade erst in den Dialog getippt; folgt sofort die nächste Rückfrage, wartet er weiter.
     */
    private fun gehaltenZustellen(id: String) {
        val schluessel = id.uppercase()
        if (!halteWaechter.add(schluessel)) return
        baubereich.launch {
            try {
                val beginn = System.currentTimeMillis()
                do {
                    while (wartetAufAntwort(id)) kotlinx.coroutines.delay(if (System.currentTimeMillis() - beginn < 10 * 60_000L) 3_000L else 30_000L)
                    kotlinx.coroutines.delay(GEHALTEN_NACHLAUF_MS)
                    gehalteneSenden(id)
                } while (wartetAufAntwort(id) || gehaltene(id).isNotEmpty())
            } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler
            } catch (fehler: Exception) { Logbuch.fehler("Vorgemerkten Nachtrag zustellen", fehler)
            } finally { halteWaechter.remove(schluessel) }
            // Genau zwischen der letzten Prüfung und der Freigabe vorgemerkt: neuer Wächter, sonst bliebe er liegen.
            if (gehaltene(id).isNotEmpty()) { gehaltenZustellen(id); return@launch }
            // Gescheiterte, die wegen der Rückfrage zurückstanden, gehen jetzt ebenfalls.
            nachtraegeImHintergrund()
            nachsendenPlanen()
        }
    }

    private suspend fun gehalteneSenden(id: String) {
        for ((eintrag, n) in gehaltene(id)) {
            if (wartetAufAntwort(id)) return
            val nummer = n.optString("id")
            val senden = n.getJSONObject("senden")
            nachtragGeprueft[nummer] = System.currentTimeMillis()
            val antwort = try { anSitzung(id, nummer, senden.optString("text"), senden.optJSONArray("anhaenge") ?: JSONArray()) }
                catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) {
                    // Ab jetzt wie jeder gescheiterte, samt den folgenden: Der Abgleich schickt sie in derselben Reihenfolge nach.
                    Auftragsbuch.setzeNachtraege(app, id, null, setOf(GEHALTEN), "fehler")
                    Logbuch.system("Vorgemerkter Nachtrag nicht gesendet", "Auftrag $id, Nachtrag $nummer: ${fehler.message}")
                    return
                }
            if (antwort.optBoolean("zugestellt")) alsZugestellt(id, setOf(nummer), "")
            else if (Auftragsbuch.setzeNachtraege(app, id, setOf(nummer), setOf(GEHALTEN), "angenommen").isNotEmpty()) {
                Logbuch.system("Nachtrag nach Rückfrage gesendet", "Auftrag $id, Nachtrag $nummer")
                statusZeile(eintrag, "📨 Die Rückfrage ist erledigt, Nachtrag $nummer ist jetzt an die Sitzung geschickt.")
            }
        }
    }

    private fun nachtraegeImHintergrund() {
        if (nachtragLauf?.isActive == true) return
        nachtragLauf = baubereich.launch {
            try { nachtraegeAbgleichen() } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) { Logbuch.fehler("Nachträge abgleichen", fehler) }
        }
    }

    /**
     * Nachträge dieses Geräts, die noch nicht als angekommen gelten (angenommen, fehler): noch einmal an den Server. Der Server
     * entdoppelt über die Nummer: Ist der Nachtrag schon zugestellt, sagt er das (die Quittung ging verloren); liegt er noch in der
     * Warteschlange, bleibt er dort; fehlt er (Senden scheiterte, Verbindung brach ab, Server neu gestartet), reiht er ihn ein.
     * Älter als sieben Tage: nicht zustellbar, sichtbar im Gespräch statt still weg. Beim Verbinden und beim Öffnen der App.
     */
    private suspend fun nachtraegeAbgleichen() {
        val jetzt = System.currentTimeMillis()
        for ((eintrag, n) in Auftragsbuch.offeneNachtraege(app)) {
            val id = eintrag.optString("id")
            val nummer = n.optString("id")
            val alter = jetzt - n.optLong("zeit")
            if (alter > 7 * 86_400_000L) {
                if (Auftragsbuch.setzeNachtraege(app, id, setOf(nummer), setOf("angenommen", "fehler", GEHALTEN), "nicht_zustellbar").isNotEmpty()) {
                    Logbuch.system("Nachtrag nicht zustellbar", "Auftrag $id, Nachtrag $nummer: sieben Tage ohne Übergabe")
                    statusZeile(eintrag, "⚠️ Nachtrag $nummer ist nicht zustellbar: Die Sitzung hat ihn in sieben Tagen nicht abgeholt.")
                }
                continue
            }
            // Solange die Sitzung auf eine Antwort wartet, geht nichts hinein (siehe NachtragsRegel.wartetAufAntwort). Vorgemerkte stellt allein
            // der Wächter zu; nach einem Neustart der App beginnt er hier neu. Auch Gescheiterte holt er nach der Rückfrage nach.
            if (n.optString("stand") == GEHALTEN || wartetAufAntwort(id)) { gehaltenZustellen(id); continue }
            // Ein angenommener ist nur eine Stichprobe (frisch nicht gleich, dann höchstens alle zwei Minuten); ein gescheiterter
            // geht bei jeder Gelegenheit wieder, höchstens alle 15 Sekunden.
            val fehlgeschlagen = n.optString("stand") == "fehler"
            val pause = if (fehlgeschlagen) 15_000L else 120_000L
            if ((!fehlgeschlagen && alter < 60_000L) || jetzt - (nachtragGeprueft[nummer] ?: 0L) < pause) continue
            if (!fehlgeschlagen && (nachtragStichproben[nummer] ?: 0) >= 3) continue
            nachtragGeprueft[nummer] = jetzt
            if (!fehlgeschlagen) nachtragStichproben.merge(nummer, 1, Int::plus)
            val senden = n.optJSONObject("senden") ?: continue
            val antwort = try { anSitzung(id, nummer, senden.optString("text"), senden.optJSONArray("anhaenge") ?: JSONArray()) }
                catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) { continue }
            when {
                antwort.optBoolean("zugestellt") -> alsZugestellt(id, setOf(nummer), "")
                n.optString("stand") == "fehler" -> {
                    Auftragsbuch.setzeNachtraege(app, id, setOf(nummer), setOf("fehler"), "angenommen")
                    Logbuch.system("Nachtrag nachgesendet", "Auftrag $id, Nachtrag $nummer")
                    statusZeile(eintrag, "📨 Nachtrag $nummer nach dem Verbindungsabbruch nachgeschickt, er wartet jetzt auf die Sitzung.")
                }
            }
        }
    }

    /** Eine Zeile von Jarvis ins Gespräch des Auftrags (beide Geräte), ohne den Stand des Auftrags zu ändern. */
    private fun statusZeile(eintrag: JSONObject, text: String) {
        val gespraech = eintrag.optString("gespraech").ifEmpty { return }
        val zeile = "📝 ${ProgrammierChat.VON_JARVIS} · $text"
        ProgrammierChat.poste(app, gespraech, zeile, ProgrammierChat.ART_STATUS)
        ProgrammierSpiegel.senden(app, JSONObject().put("art", "zeile").put("auftrag_id", eintrag.optString("id")).put("gespraech", gespraech)
            .put("nachricht", JSONObject().put("mir", false).put("text", zeile).put("art", ProgrammierChat.ART_STATUS)))
    }

    /** Nach einem gescheiterten Senden: in 20 s, 1 und 5 Minuten erneut, falls die Verbindung (etwa nach einem Server-Neustart) nicht neu aufgebaut wird. */
    private fun nachsendenPlanen() {
        if (nachtragPlan?.isActive == true) return
        nachtragPlan = baubereich.launch {
            for (warte in listOf(20_000L, 60_000L, 300_000L)) {
                kotlinx.coroutines.delay(warte)
                try { nachtraegeAbgleichen() } catch (fehler: kotlinx.coroutines.CancellationException) { throw fehler } catch (fehler: Exception) { Logbuch.fehler("Nachträge nachsenden", fehler) }
                if (Auftragsbuch.offeneNachtraege(app).none { it.second.optString("stand") == "fehler" }) break
            }
        }
    }

    /** Sekunden seit der letzten Arbeit der Sitzung laut Relay (-1 = unbekannt). */
    private fun kontaktVor(antwort: JSONObject) = if (antwort.isNull("kontakt_vor_s")) -1 else antwort.optInt("kontakt_vor_s", -1)

    /** Arbeitet: kürzlich eine Meldung, und danach hat kein Warter mehr im Leerlauf abgefragt (sonst ist die Sitzung seitdem weg). */
    private fun arbeitet(antwort: JSONObject): Boolean {
        val vor = kontaktVor(antwort)
        val warterVor = if (antwort.isNull("warter_vor_s")) -1 else antwort.optInt("warter_vor_s", -1)
        return vor in 0..600 && (warterVor < 0 || warterVor > vor)
    }

    /** Legt [text] als Nachtrag [nummer] beim Relay für die Sitzung von Auftrag [id] ab; Antwort: zugestellt, wartet, kontakt_vor_s, pc. */
    private suspend fun anSitzung(id: String, nummer: String, text: String, anhaenge: JSONArray = JSONArray()): JSONObject = withContext(Dispatchers.IO) {
        val rumpf = JSONObject().put("auftrag_id", id).put("nachtrag_id", nummer).put("text", text)
        if (anhaenge.length() > 0) rumpf.put("anhaenge", anhaenge)
        val anfrage = Request.Builder().url("https://${e.serverHost}/geraet/nachtrag").header("X-Jarvis-Token", e.serverToken).header(de.frank.jarvis.data.Geraet.KOPFZEILE, de.frank.jarvis.data.Geraet.kennung)
            .post(rumpf.toString().toRequestBody("application/json".toMediaType())).build()
        HTTP.newCall(anfrage).execute().use { a ->
            if (!a.isSuccessful) throw IllegalStateException("HTTP ${a.code} vom Jarvis-Server")
            JSONObject(a.body?.string().orEmpty())
        }
    }

    /**
     * Die Session, mit der Jarvis spricht: der Auftrag des geöffneten Gesprächs (der laufende, sonst der jüngste), sonst der eine
     * noch laufende Auftrag, der aus diesem Gespräch gestartet wurde. Über das Plugin ohne Gespräch: [auftragId], sonst das in der
     * App geöffnete Gespräch. Liefert den Auftrag oder den Grund, warum keiner eindeutig ist.
     */
    private fun gespraechsZiel(gespraech: String, auftragId: String): Pair<JSONObject?, String> {
        fun laufend(e: JSONObject) = e.optString("stand") in listOf("laeuft", "frage", STAND_UNKLAR) + GESPERRT
        fun ausGespraech(g: String): Pair<JSONObject?, String>? {
            val hier = Auftragsbuch.alleImGespraech(app, g)
            hier.lastOrNull { laufend(it) }?.let { return it to "" }
            val gestartet = Auftragsbuch.gestartetAus(app, g).filter { laufend(it) }
            return when (gestartet.size) {
                0 -> hier.lastOrNull()?.let { it to "" }
                1 -> gestartet.first() to ""
                else -> null to "Aus diesem Gespräch laufen mehrere Programmier-Sessions; welche gemeint ist, ist nicht eindeutig. Frag Frank kurz, welche er meint " +
                    "(oder er öffnet sie in Jarvis).\n" + gestartet.reversed().joinToString("\n") { "- " + Auftragsbuch.kurzZeile(it) }
            }
        }
        if (gespraech.isNotEmpty()) ausGespraech(gespraech)?.let { return it }
        if (auftragId.isNotEmpty()) return (Auftragsbuch.finde(app, auftragId) ?: return null to "Einen Programmierauftrag $auftragId kennt Jarvis nicht.") to ""
        if (gespraech.isEmpty()) offenesGespraech()?.let { ausGespraech(it) }?.let { return it }
        return null to "Im geöffneten Gespräch läuft keine Programmier-Session."
    }

    /** Das in der App zuletzt geöffnete Gespräch (für Aufrufe über das Plugin, die kein eigenes Gespräch haben). */
    private fun offenesGespraech(): String? = ProgrammierChat.aktivesGespraech
        ?: app.getSharedPreferences("jarvis_offenes_gespraech", Context.MODE_PRIVATE).getString("id", null)?.takeIf { it.isNotBlank() }

    /** Die Nachricht so, wie sie in der Sitzung ankommt: Franks bzw. Jarvis' Text vorn (erste Zeile = Anzeige), danach die Anleitung. */
    private fun gespraechsText(art: String, nummer: String, id: String, text: String): String {
        val antworten = "programmier_fortschritt (MCP-Server Jarvis; kennt es kein Feld antwort_auf, beginne schritt mit „Antwort auf $nummer: “) " +
            "mit auftrag_id=$id, stand=laeuft, antwort_auf=$nummer und schritt="
        return if (art == ART_FRAGE)
            "$FRAGE_KOPF (Nachricht $nummer): $text\n\nJarvis (Franks Sprachassistent) wartet auf deine Antwort, um sie Frank vorzulesen. Antworte sofort, " +
                "bevor du weiterarbeitest: kurz, in ganzen Sätzen, gut vorlesbar und ohne Markdown, mit ${antworten}deiner Antwort. Brauchst du selbst eine Klärung, " +
                "stell die Gegenfrage genau so als deine Antwort; Jarvis antwortet dir mit einer neuen Nachricht. Danach arbeitest du an deiner bisherigen Aufgabe weiter."
        else
            "$WUNSCH_KOPF (Nachricht $nummer): $text\n\nEr gehört zu dieser Sitzung und ihrem Auftrag. Bestätige sofort in einem kurzen, gut " +
                "vorlesbaren Satz ohne Markdown mit ${antworten}was du jetzt tust (ist er unklar, stell stattdessen dort deine Gegenfrage). Setze ihn dann hier um, " +
                "schließe danach wieder nach den Profilregeln ab (Version, Commit, Push; dann die Abschlussrunde vor Bau und Installation, war sie in dieser Sitzung schon, ohne erneute Review- oder Tablet-Frage, die Tablet-Wahl gilt weiter; erst danach einmal bauen und installieren) und melde stand=fertig."
    }

    /**
     * Gespräch mit dem Programmierer der geöffneten Session (Franks Wunsch vom 25.10.2026): Frage oder Wunsch geht ohne Nachtrags-Prüfung
     * in genau diese Sitzung (über denselben Weg wie ein Nachtrag), danach wartet Jarvis kurz auf die Antwort (programmier_fortschritt
     * mit antwort_auf). Kommt sie später, steht sie im Gespräch und wird vorgelesen. Nie eine andere oder neue Sitzung.
     */
    private suspend fun mitProgrammierer(art: String, text: String, auftragId: String): Ergebnis {
        if (art !in listOf(ART_FRAGE, ART_WUNSCH, ART_WARTEN)) return Ergebnis("art muss frage, wunsch oder warten sein.", fehler = true)
        val (ausChatGpt, gespraech) = herkunft()
        val (ziel, grund) = gespraechsZiel(gespraech, auftragId)
        val eintrag = ziel ?: return Ergebnis("Nichts wurde gesendet: $grund Wähle nicht selbst eine Session und starte keine neue: Frag Frank kurz, welche Session er " +
            "meint oder ob er einen neuen Auftrag will (dann programmieren).", fehler = true)
        val id = eintrag.optString("id")
        val appName = eintrag.optString("app")
        if (art == ART_WARTEN) {
            val letzte = Auftragsbuch.letzteNachricht(eintrag)
                ?: return Ergebnis("Jarvis hat dem Programmierer von Auftrag $id ($appName) noch nichts geschrieben. Zuletzt gemeldet: ${eintrag.optString("schritt").take(500)}")
            letzte.optString("antwort").takeIf { it.isNotEmpty() }?.let { return antwortErgebnis(id, appName, it) }
            if (letzte.optString("stand") !in listOf("angenommen", "zugestellt"))
                return Ergebnis("Auf die letzte Nachricht an Auftrag $id ($appName) kommt keine Antwort mehr (${letzte.optString("stand")}). Zuletzt gemeldet: ${eintrag.optString("schritt").take(500)}")
            // seit = 0: Eine Rückfrage, die schon vor diesem Aufruf kam, meldet sich sofort.
            return warteAufAntwort(id, appName, letzte.optString("id"), 0L)
        }
        if (text.length < 3) return Ergebnis("Der Text ist leer. Formuliere die Frage bzw. den Wunsch vollständig aus.", fehler = true)
        eintrag.optJSONObject("offeneFrage")?.takeIf { eintrag.optString("stand") == "frage" }?.let { frage ->
            return Ergebnis("Nichts wurde gesendet: Der Programmierer von Auftrag $id ($appName) wartet gerade selbst auf eine Antwort (Rückfrage, frage_id " +
                "${frage.optString("frage_id")}): ${Auftragsbuch.frageText(frage)} Beantworte sie zuerst mit programmier_antwort (selbst, wenn sie sich aus dem Gespräch " +
                "ergibt, sonst frag Frank kurz) und sprich ihn danach an.", fehler = true, struktur = JSONObject().put("rueckfrage_offen", true))
        }
        val cloud = inDerCloud(eintrag.optString("ziel"))
        if (!NachtragsRegel.zustellbar(cloud, eintrag.optString("stand")))
            return Ergebnis("Nicht zustellbar: Die Cloud-Sitzung von Auftrag $id ($appName) ist beendet und lässt sich nicht mehr ansprechen. Nichts wurde gesendet; " +
                "sag Frank das offen und starte keine neue Session.", fehler = true)
        if (eintrag.optBoolean("lokal") && !eintrag.optBoolean("lokalHook"))
            return Ergebnis("Nicht zustellbar: Die Sitzung $id ($appName) wurde am PC ohne Jarvis-Anbindung gestartet; Jarvis liest dort nur mit. Nichts wurde gesendet. " +
                "Setzt Frank sie am PC mit claude --resume fort, kann Jarvis mit ihr sprechen.", fehler = true)
        val nummer = NACHRICHT + Auftragsbuch.neueNummer()
        val inhalt = gespraechsText(art, nummer, id, text)
        Auftragsbuch.nachtragNeu(app, id, inhalt, if (ausChatGpt) "ChatGPT/MCP" else "Jarvis", nachricht = nummer)
            ?: return Ergebnis("Den Auftrag $id gibt es nicht mehr im Auftragsbuch. Nichts wurde gesendet.", fehler = true)
        // Im Verlauf der Session sichtbar: Jarvis' Frage bzw. Franks Wunsch, darunter später die Antwort des Programmierers.
        eintrag.optString("gespraech").takeIf { it.isNotEmpty() }?.let {
            ProgrammierChat.poste(app, it, ProgrammierChat.zeile(ProgrammierChat.VON_JARVIS,
                (if (art == ART_FRAGE) "Frage an den Programmierer: " else "Franks Wunsch an den Programmierer: ") + text, "💬"), ProgrammierChat.ART_STATUS)
        }
        val seit = System.currentTimeMillis()
        if (cloud) return Ergebnis("Angenommen: Die Cloud-Sitzung von Auftrag $id ($appName) bekommt die ${if (art == ART_FRAGE) "Frage" else "Nachricht"} mit ihrer nächsten " +
            "Fortschrittsmeldung. Ihre Antwort erscheint dann im Gespräch und wird vorgelesen; abholen kannst du sie mit art=warten. Sag Frank das kurz.")
        // Vor dem Senden anmelden: Eine wartende Sitzung antwortet womöglich schneller, als der Relay zurückkommt.
        val wartend = CompletableDeferred<String>().also { gespraechsAntworten[nummer] = it }
        val antwort = runCatching { anSitzung(id, nummer, inhalt) }.getOrElse { fehler ->
            gespraechsAntworten.remove(nummer)
            Auftragsbuch.setzeNachtraege(app, id, setOf(nummer), setOf("angenommen"), "fehler")
            return Ergebnis("Die Nachricht ist nicht beim Jarvis-Server angekommen (${fehler.message ?: fehler.javaClass.simpleName}); nichts wurde zugestellt. Sag Frank das kurz.", fehler = true)
        }
        if (antwort.optBoolean("zugestellt")) alsZugestellt(id, setOf(nummer), "")
        if (!antwort.optBoolean("zugestellt") && !antwort.optBoolean("wartet") && !arbeitet(antwort)) {
            gespraechsAntworten.remove(nummer)
            return Ergebnis("Angenommen, aber NICHT zugestellt: Die Sitzung von Auftrag $id ($appName) ist gerade nicht erreichbar" +
                (if (antwort.optBoolean("pc")) "" else ", der Rechner ist aus oder die PC-Brücke läuft nicht") + ". Die Nachricht bleibt eingereiht und geht nur in genau diese " +
                "Sitzung, sobald sie sich meldet; die Antwort erscheint dann im Gespräch und wird vorgelesen. Sag Frank das offen.")
        }
        return warteAufAntwort(id, appName, nummer, seit, wartend)
    }

    /**
     * Wartet bis [GESPRAECH_WARTEN_MS] auf die Antwort des Programmierers auf [nummer]. Stellt er stattdessen eine Rückfrage
     * (AskUserQuestion), kommt sie sofort zurück. Danach gilt die Antwort als „spät“: Sie wird beim Eintreffen vorgelesen.
     */
    private suspend fun warteAufAntwort(id: String, appName: String, nummer: String, seit: Long,
                                        wartend: CompletableDeferred<String> = gespraechsAntworten.getOrPut(nummer) { CompletableDeferred() }): Ergebnis {
        try {
            val ende = System.currentTimeMillis() + GESPRAECH_WARTEN_MS
            while (System.currentTimeMillis() < ende) {
                val e = Auftragsbuch.finde(app, id) ?: break
                Auftragsbuch.nachricht(e, nummer)?.optString("antwort")?.takeIf { it.isNotEmpty() }?.let { return antwortErgebnis(id, appName, it) }
                val frage = e.optJSONObject("offeneFrage")
                if (frage != null && e.optString("stand") == "frage" && frage.optLong("eingang") >= seit)
                    return Ergebnis("GEGENFRAGE des Programmierers (Auftrag $id, $appName, frage_id ${frage.optString("frage_id")}): ${Auftragsbuch.frageText(frage)}\n\n" +
                        "Beantworte sie mit programmier_antwort: selbst, wenn sie sich aus Gespräch und Auftrag ergibt, sonst frag Frank kurz. Seine Antwort auf deine " +
                        "Nachricht holst du danach mit programmierer_sprechen art=warten ab.")
                withTimeoutOrNull(3_000L) { wartend.await() }?.let { return antwortErgebnis(id, appName, it) }
            }
        } finally {
            // Hat gespraechsAntwort das Deferred schon genommen, kommt die Antwort gleich: dann sie liefern statt „steht noch aus“.
            if (!gespraechsAntworten.remove(nummer, wartend)) withTimeoutOrNull(2_000L) { wartend.await() }?.let { return antwortErgebnis(id, appName, it) }
        }
        return Ergebnis("Die Nachricht ist beim Programmierer von Auftrag $id ($appName), seine Antwort steht noch aus (er ist mitten in einem Arbeitsschritt). " +
            "Sag Frank das kurz: Sobald sie kommt, erscheint sie im Gespräch und Jarvis liest sie vor. Abholen kannst du sie mit art=warten.")
    }

    private fun antwortErgebnis(id: String, appName: String, antwort: String) =
        Ergebnis("Antwort des Programmierers (Auftrag $id, $appName): $antwort\n\nGib sie Frank kurz und natürlich wieder. Stellt sie eine Gegenfrage, beantworte " +
            "sie mit einer neuen Nachricht (programmierer_sprechen): selbst, wenn sie sich aus Gespräch und Auftrag ergibt, sonst frag Frank kurz.")

    /**
     * Der Programmierer hat auf die Gesprächsnachricht [nachricht] geantwortet (programmier_fortschritt mit antwort_auf): an die
     * wartende Frage weitergeben; wartet niemand mehr, liest Jarvis die Antwort vor (im Gespräch steht sie schon über verteile).
     */
    private fun gespraechsAntwort(eintrag: JSONObject, nachricht: String, antwort: String) {
        val id = eintrag.optString("id")
        val nummer = nachricht.uppercase()
        Auftragsbuch.nachrichtBeantwortet(app, id, nummer, antwort)
        if (gespraechsAntworten.remove(nummer)?.complete(antwort) == true) return
        val art = de.frank.jarvis.meldung.Meldungsarten.PROGRAMMIEREN
        if (de.frank.jarvis.meldung.Meldungen.vorlesenAn(app, art))
            de.frank.jarvis.meldung.Meldungen.vorlesenSpaeter(app, art, "Antwort vom Programmierer: ${eintrag.optString("app")}",
                "Der Programmierer antwortet: $antwort", "gespraech-$nummer")
    }

    private fun aktivitaetMelden(eintrag: JSONObject) {
        val warten = Auftragsbuch.warten(eintrag)
        ProgrammierChat.setze(
            eintrag.optString("gespraech"),
            ProgrammierChat.Aktivitaet(eintrag.optString("app"), eintrag.optBoolean("arbeitet"), eintrag.optLong("aktiv", eintrag.optLong("zeit")), eintrag.optString("schritt"), eintrag.optLong("start"),
                lokal = eintrag.optBoolean("lokal"), lage = eintrag.optString("lage"), wartet = warten?.first.orEmpty(), wartetBis = warten?.second ?: 0L),
        )
        if (eintrag.optBoolean("arbeitet") && eintrag.optString("ziel") == ZIEL_PC) lageAbgleichStarten()
    }

    /** Eine Rückfrage ist erledigt: Auftragsbuch und Leiste zusammen auf den neuen Stand bringen. Eine längst erledigte ändert nichts. */
    private fun frageBeenden(frageId: String, ausgang: String, grund: String) {
        val eintrag = Auftragsbuch.frageErledigt(app, frageId, ausgang, grund) ?: return
        if (Auftragsbuch.juengsterImGespraech(app, eintrag)) aktivitaetMelden(eintrag)
        val id = eintrag.optString("id")
        if (gehaltene(id).isNotEmpty()) {
            // Liegt das Handy im Tiefschlaf, hat nur diese Meldung es kurz geweckt: wach halten, bis der Nachtrag draußen ist.
            runCatching {
                app.getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jarvis:nachtrag")
                    .apply { setReferenceCounted(false) }.acquire(60_000L)
            }
            gehaltenZustellen(id)
        }
    }

    /** Beim Start der App: die drehende Anzeige für Aufträge, die noch arbeiten, aus dem Auftragsbuch herstellen, danach mit dem Server abgleichen. */
    fun aktivitaetLaden() {
        Auftragsbuch.juengste(app).forEach { aktivitaetMelden(it) }
        lageAbgleichStarten()
    }

    /**
     * Abgleich mit dem Jarvis-Server, ob die als arbeitend geführten PC-Sitzungen am Rechner wirklich noch laufen: sofort und dann
     * jede Minute, solange eine als arbeitend oder „nicht überprüfbar“ geführt wird. Ist Server oder Rechner wieder da, klärt der
     * nächste Takt den Stand (Wiederverbindung). Nur Anzeige: Keine Sitzung wird dadurch angehalten oder beendet.
     */
    private fun lageAbgleichStarten() {
        if (!ABGLEICH_LAEUFT.compareAndSet(false, true)) return
        baubereich.launch {
            var regulaer = false
            try {
                while (true) {
                    if (!Auftragsbuch.abgleichNoetig(app)) { regulaer = true; break }
                    // Die Anzeige gilt je Gespräch: Ein älterer Auftrag darf die des jüngeren, laufenden nicht überschreiben.
                    Auftragsbuch.lageAbgleichen(app, pcLage()).filter { Auftragsbuch.juengsterImGespraech(app, it) }.forEach { aktivitaetMelden(it) }
                    kotlinx.coroutines.delay(ABGLEICH_TAKT_MS)
                }
            } finally {
                ABGLEICH_LAEUFT.set(false)
            }
            // Kam zwischen dem letzten Blick und dem Freigeben eine neue arbeitende Sitzung dazu, gleich weiter abgleichen.
            if (regulaer && Auftragsbuch.abgleichNoetig(app)) lageAbgleichStarten()
        }
    }

    /**
     * Wird der Abschluss dieses Auftrags gleich vorgelesen? Liefert den Sprachweg, sonst null: nicht im Sprachgespräch gestellt,
     * noch nicht fertig, für diesen Abschluss schon angesagt, ein Nachtrag wartet noch (die Sitzung arbeitet weiter) oder die
     * Regeln der Sprachzustellung sprechen dagegen (bewusst beendet, Vorlesen aus, Ruhezeit „Programmieraufträge“).
     */
    private fun sprachAbschlussGeplant(eintrag: JSONObject): de.frank.jarvis.speech.SprachModus? {
        val modus = de.frank.jarvis.speech.SprachModus.aus(eintrag.optString("sprache")) ?: return null
        if (eintrag.optString("stand") !in listOf("fertig", "fehler")) return null
        if (eintrag.optString("sprachAngesagt") == ansageSchluessel(eintrag)) return null
        if (Auftragsbuch.nachtragOffen(eintrag)) return null
        val ausgang = de.frank.jarvis.speech.SprachZustellung.ausgang(app, modus, eintrag.optLong("sprachSeit"), de.frank.jarvis.meldung.Meldungsarten.PROGRAMMIEREN)
        if (ausgang != de.frank.jarvis.speech.SprachZustellung.Ausgang.SPRECHEN) {
            Logbuch.sprache("Sprachzustellung", "auftrag:${eintrag.optString("id")}: ${ausgang.text}")
            return null
        }
        return modus
    }

    /** Für diesen Abschluss schon angesagt (ein wiederholtes fertig): auch die Benachrichtigung bleibt dann stumm. */
    private fun schonAngesagt(eintrag: JSONObject): Boolean = eintrag.optString("sprachAngesagt") == ansageSchluessel(eintrag)

    /** Je Abschluss einmal: Ein wiederholtes fertig spricht nichts doppelt, ein Abschluss nach bearbeitetem Nachtrag bekommt seine eigene Ansage. */
    private fun ansageSchluessel(eintrag: JSONObject): String {
        val l = eintrag.optJSONArray("nachtraege")
        val bearbeitet = (0 until (l?.length() ?: 0)).count { l!!.optJSONObject(it)?.optString("stand") == "bearbeitet" }
        return "auftrag:${eintrag.optString("id")}:$bearbeitet:${eintrag.optString("stand")}"
    }

    /**
     * Ein im Sprachgespräch gestellter Auftrag ist zu Ende: kurze Zusammenfassung (was eingebaut ist, Commit, Push, Installation
     * mit Weg, APK bei UpdateStation, je nur aus Belegen) ins Gespräch, in dem Frank gesprochen hat, und über die Sprachzustellung
     * vorlesen. Die Zustellung wartet auf einen freien Moment (keine zweite Stimme), danach geht es im Sprachweg des Auftrags weiter
     * (Live nur, wenn „Live nach einem Ergebnis automatisch neu verbinden“ an ist). Der vollständige Bericht bleibt in der Sitzung.
     */
    private fun sprachAbschluss(eintrag: JSONObject) {
        val modus = sprachAbschlussGeplant(eintrag) ?: return
        val id = eintrag.optString("id")
        val schluessel = ansageSchluessel(eintrag)
        if (!Auftragsbuch.ansageVormerken(app, id, schluessel)) return
        val fertig = eintrag.optString("stand") == "fertig"
        val texte = eintrag.optJSONArray("schritte")?.let { l -> (0 until l.length()).map { l.optJSONObject(it)?.optString("text").orEmpty() } }.orEmpty() +
            eintrag.optString("schritt")
        val text = ProgrammierAbschluss.vorlesetext(eintrag.optString("schritt"), ProgrammierAbschluss.fakten(texte),
            cloud = inDerCloud(eintrag.optString("ziel")), fertig = fertig)
        val appName = eintrag.optString("app")
        val gespraech = eintrag.optString("sprachGespraech").ifEmpty { eintrag.optString("gespraech") }
        // Im Auftragsgespräch steht der Abschluss schon (✅ und Bericht); nur ein anderes Sprachgespräch bekommt die Kurzfassung dazu.
        if (gespraech.isNotEmpty() && gespraech != eintrag.optString("gespraech"))
            ProgrammierChat.poste(app, gespraech, "🔊 Programmierauftrag $id ($appName), kurz:\n\n$text", "antwort")
        Logbuch.sprache("Sprachzustellung", "auftrag:$id: Abschluss angenommen (${modus.anzeige}, ${text.length} Zeichen)")
        ansagen.launch {
            runCatching {
                de.frank.jarvis.ui.AppViewModel.zustellen(app, de.frank.jarvis.speech.Zustellung(schluessel, modus, gespraech, eintrag.optLong("sprachSeit"),
                    ProgrammierAbschluss.ansage(appName, fertig), text, ruhe = de.frank.jarvis.meldung.Meldungsarten.PROGRAMMIEREN))
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Logbuch.fehler("Sprachzustellung Programmierauftrag", it) }
        }
    }

    /** Benachrichtigung aktualisieren und die Meldung ins Gespräch des Auftrags schreiben. */
    private fun verteile(eintrag: JSONObject, frage: JSONObject?, benachrichtigen: Boolean = true, von: String = ProgrammierChat.VON_PROGRAMMIERER) {
        // Ende eines Auftrags melden (etwa für die Einrichtung, die danach frisch prüft).
        if (eintrag.optString("stand") in listOf("fertig", "fehler")) beendet.tryEmit(eintrag.optString("id"))
        AktivitaetsAuftrag.auftragGemeldet(app, eintrag.optString("id"), eintrag.optString("auftrag"))
        if (de.frank.jarvis.helfer.HelferAblauf.istBau(eintrag.optString("id"))) {
            de.frank.jarvis.helfer.HelferAblauf.sitzungsMeldung(app, eintrag)
            // Werkzeugbau: Routine beantwortet Jarvis selbst; nur was übrig bleibt, geht als Vollbild an Frank.
            if (frage != null && benachrichtigen) {
                val zusatz = de.frank.jarvis.helfer.HelferAblauf.frageAufbereiten(frage)
                verteileEinfach(eintrag, frage, false, von, zusatz)
                baubereich.launch {
                    if (!de.frank.jarvis.helfer.HelferAblauf.selbstBeantworten(app, eintrag, frage, zusatz)) {
                        val kurz = (frage.optJSONArray("fragen") ?: JSONArray()).let { f -> (0 until f.length()).joinToString(" / ") { f.optJSONObject(it)?.optString("question").orEmpty() } }.trim()
                        de.frank.jarvis.speech.Vorleser.aktuell()?.anhalten(frage.optString("frage_id"), frage.optLong("bis"))
                        benachrichtige(eintrag, vorlesen = false)
                        rueckfrageVorn(eintrag, frage, kurz, zusatz)
                    }
                }
                return
            }
        }
        verteileEinfach(eintrag, frage, benachrichtigen, von, null)
    }

    private fun verteileEinfach(eintrag: JSONObject, frage: JSONObject?, benachrichtigen: Boolean, von: String, zusatz: JSONObject?) {
        // Vom anderen Gerät gespiegelter Auftrag (Review 21.11.2026): Der Server schickt jede Meldung an beide Geräte, vorgelesen,
        // angesagt und als Vollbild nach vorn geholt wird aber nur auf dem Gerät des Auftrags; hier still Benachrichtigung und Gespräch.
        val gespiegelt = eintrag.optString("gespiegeltVon").isNotEmpty()
        // Gleich zuerst: Eine Rückfrage hält jedes laufende Vorlesen an dieser Stelle an, bis sie erledigt ist.
        if (frage != null && benachrichtigen && !gespiegelt && rueckfrageErreichtFrank(eintrag))
            frage.optString("frage_id").takeIf { it.isNotEmpty() }?.let { de.frank.jarvis.speech.Vorleser.aktuell()?.anhalten(it, frage.optLong("bis")) }
        aktivitaetMelden(eintrag)
        // Zwischenschritte stehen vollständig im Gespräch (sie kommen über den Tunnel in die App). Eine Benachrichtigung gibt es
        // nur, wenn Frank gebraucht wird oder der Auftrag zu Ende ist: Rückfrage, fertig (App installiert) oder Problem.
        val letzter = eintrag.optString("letzterStand", eintrag.optString("stand"))
        // Spricht gleich die Sprachzustellung den Abschluss, liest die Benachrichtigung nichts vor (keine zweite, konkurrierende Stimme).
        if (benachrichtigen && (frage != null || letzter == "fertig" || letzter == "fehler" || letzter in GESPERRT))
            // Eine Rückfrage liest rueckfrageVorn vor (auch bei ausgeschaltetem Handy), nicht die Benachrichtigung.
            benachrichtige(eintrag, vorlesen = !gespiegelt && frage == null && sprachAbschlussGeplant(eintrag) == null && !schonAngesagt(eintrag))
        val gespraech = eintrag.optString("gespraech")
        val fragen = frage?.optJSONArray("fragen") ?: JSONArray()
        val kurz = (0 until fragen.length()).joinToString(" / ") { fragen.optJSONObject(it)?.optString("question").orEmpty() }.trim()
        if (gespraech.isEmpty()) {
            // Ohne Gespräch kein Vollbild, aber die Rückfrage wird trotzdem angesagt.
            if (frage != null && benachrichtigen && !gespiegelt) rueckfrageVorn(eintrag, frage, kurz)
            return
        }
        val appName = eintrag.optString("app")
        val schritt = eintrag.optString("schritt")
        if (frage != null) {
            // „aufgabe“: die Aufgabe der Sitzung, kurz, damit Karte und Vollbild zeigen, welcher von mehreren Aufträgen fragt.
            val kontext = JSONObject().put("frage_id", frage.optString("frage_id")).put("auftrag", eintrag.optString("id")).put("app", appName)
                .put("aufgabe", RueckfrageAufgabe.aus(eintrag)).put("fragen", fragen).put("frei", frage.optBoolean("frei")).put("beantwortet", false)
                .put("status", RueckfrageStand.OFFEN).put("bis", frage.optLong("bis")).put("eingang", System.currentTimeMillis() / 1000)
            zusatz?.keys()?.forEach { kontext.put(it, zusatz.opt(it)) }
            ProgrammierChat.poste(app, gespraech, "❓ ${ProgrammierChat.VON_PROGRAMMIERER} · Rückfrage zu $appName: " + (if (frage.optBoolean("frei")) schritt.removePrefix("❓").trim() else kurz), "rueckfrage", kontext.toString(), zeit = eintrag.optLong("zeit"))
            if (benachrichtigen && !gespiegelt) rueckfrageVorn(eintrag, frage, kurz)
            // Rückfall (Review 21.11.2026): Ist die Frage nach einer Minute noch offen, war das Gerät des Auftrags wohl nicht erreichbar
            // (Akku leer, kein Netz); dann holt das Spiegelgerät sie nach vorn, statt sie still ablaufen zu lassen.
            if (benachrichtigen && gespiegelt) {
                val id = eintrag.optString("id")
                val frageId = frage.optString("frage_id")
                baubereich.launch {
                    kotlinx.coroutines.delay(60_000L)
                    val jetzt = Auftragsbuch.finde(app, id) ?: return@launch
                    if (jetzt.optString("stand") == "frage" && jetzt.optJSONObject("offeneFrage")?.optString("frage_id") == frageId) {
                        Logbuch.system("Rückfrage auf dem Spiegelgerät", "$id: nach einer Minute noch offen, hier nach vorn")
                        rueckfrageVorn(jetzt, frage, kurz)
                    }
                }
            }
            return
        }
        val zeichen = when (letzter) { "fertig" -> "✅"; "fehler" -> "❌"; "info" -> "📋"; in GESPERRT -> "⚠️"; STAND_UNKLAR -> "⏳"; else -> if (von == ProgrammierChat.VON_JARVIS) "🤖" else "⚙️" }
        // Stand „info“ schickt der Hook nur am Zugende mit der ganzen letzten Nachricht der Sitzung: der ausführliche
        // Abschlussbericht. Er bekommt eine eigene Art (volle Aktionsleiste) und bleibt ein Ganzes; alles andere ist Statusmeldung,
        // je Teil eine Zeile mit Symbol und Absender.
        if (letzter == "info") {
            ProgrammierChat.poste(app, gespraech, ProgrammierChat.zeile(von, schritt, zeichen), ProgrammierChat.ART_BERICHT, zeit = eintrag.optLong("zeit"))
            return
        }
        ProgrammierChat.zeilen(von, schritt, zeichen).forEach { ProgrammierChat.poste(app, gespraech, it, ProgrammierChat.ART_STATUS, zeit = eintrag.optLong("zeit")) }
    }

    /**
     * Gibt Franks Antwort auf eine Rückfrage an den wartenden Hook weiter. [antworten] in der Reihenfolge der Fragen (label der
     * Option, bei Mehrfachauswahl mit Komma, bei „Eigene Antwort“ Franks Text), [text] als freie Antwort. Mit [freigeben] statt
     * einer Antwort: Die Sitzung wartet nicht länger auf Jarvis, die Frage erscheint sofort am Rechner und in der Claude-App.
     * Der Stand steht danach an der Rückfrage im Gespräch. Liefert einen Satz für Frank; Fehler als Ausnahme (mit Grund).
     */
    suspend fun beantworte(frageId: String, antworten: List<String>, text: String, freigeben: Boolean = false): String = withContext(Dispatchers.IO) {
        if (frageId.isEmpty()) throw IllegalArgumentException("Die frage_id fehlt.")
        // Eigene Auswahlfrage von Jarvis im Werkzeugbau: Sie bleibt auf dem Handy, keine Sitzung wartet.
        if (de.frank.jarvis.helfer.HelferAblauf.istLokaleFrage(frageId)) {
            val inhalt = (antworten.filter { it.isNotEmpty() } + listOf(text).filter { it.isNotEmpty() }).joinToString("; ")
            val gespraech = helferFragen.remove(frageId).orEmpty()
            helferAnzeigeZurueck(gespraech)
            if (gespraech.isNotEmpty()) ProgrammierChat.rueckfrageStand(app, gespraech, frageId, RueckfrageStand.BEANTWORTET, inhalt)
            rueckfrageAnsageAbbrechen(frageId)
            return@withContext de.frank.jarvis.helfer.HelferAblauf.lokaleAntwort(app, frageId, inhalt)
        }
        if (!freigeben && antworten.none { it.isNotEmpty() } && text.isEmpty()) throw IllegalArgumentException("Die Antwort ist leer.")
        val eintrag = Auftragsbuch.zuFrage(app, frageId)
        val gespraech = eintrag?.optString("gespraech").orEmpty()
        val fragen = Auftragsbuch.offeneFrage(app, frageId)?.second?.optJSONArray("fragen")
            ?: (if (gespraech.isNotEmpty()) de.frank.jarvis.data.Gespraeche.rueckfrageKontext(app, gespraech, frageId)?.optJSONArray("fragen") else null)
            ?: JSONArray()
        val zuordnung = JSONObject()
        // Franks Vorgabe vom 21.11.2026: Fehlen Antworten (etwa per Sprache nur „Ja, Standard“ zum angesagten Review), bleibt die
        // Tablet-Frage offen (= Nein), statt dass die erste Antwort nach Position auf ihr landet.
        val alle = (0 until fragen.length()).map { fragen.optJSONObject(it)?.optString("question").orEmpty() }
        val ziele = if (antworten.size < alle.size) alle.filterIndexed { i, q ->
            // Das Review-Angebot („Ja, Standard“) ist nie die Tablet-Frage, gleich was im Grund der Empfehlung steht.
            val kern = ReviewEmpfehlung.ohne(q)
            val angebot = fragen.optJSONObject(i)?.optJSONArray("options")?.let { o -> (0 until o.length()).any { o.optJSONObject(it)?.optString("label").orEmpty().startsWith("Ja, Standard") } } == true
            angebot || !(Regex("(?i)tablet").containsMatchIn(kern) && Regex("(?i)install").containsMatchIn(kern))
        } else alle
        antworten.forEachIndexed { i, antwort ->
            val frage = ziele.getOrNull(i).orEmpty()
            if (frage.isNotEmpty() && antwort.isNotEmpty()) zuordnung.put(frage, antwort)
        }
        val rumpf = JSONObject().put("frage_id", frageId).put("antworten", zuordnung).put("text", text.ifEmpty { if (zuordnung.length() == 0) antworten.joinToString("; ") else "" })
        val antwortText = if (freigeben) "" else if (zuordnung.length() > 0) antworten.filter { it.isNotEmpty() }.joinToString("; ") + (if (text.isNotEmpty()) " ($text)" else "") else rumpf.optString("text")
        // Gleicher Inhalt = gleiche Kennung: Ein zweiter Versuch nach verlorener Antwort des Servers gilt als derselbe, nie doppelt.
        val antwortId = java.security.MessageDigest.getInstance("SHA-256").digest((frageId + "|" + freigeben + "|" + rumpf.toString()).toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
        rumpf.put("antwort_id", antwortId).put("freigeben", freigeben)
        fun stand(s: String, antwort: String = antwortText, grund: String = "") {
            if (gespraech.isNotEmpty()) ProgrammierChat.rueckfrageStand(app, gespraech, frageId, s, antwort, grund)
        }
        // Ohne Antworttext: Der steht erst an der Rückfrage, wenn der Server sie angenommen hat (sonst zeigte sie nach einem
        // Fehler oder einer früher angenommenen Antwort einen Text, der nie ankam).
        stand(RueckfrageStand.SENDET, antwort = "")
        val anfrage = Request.Builder().url("https://${e.serverHost}/geraet/antwort").header("X-Jarvis-Token", e.serverToken).header(de.frank.jarvis.data.Geraet.KOPFZEILE, de.frank.jarvis.data.Geraet.kennung)
            .post(rumpf.toString().toRequestBody("application/json".toMediaType())).build()
        val (code, roh) = runCatching { HTTP.newCall(anfrage).execute().use { it.code to it.body?.string().orEmpty() } }.getOrElse { fehler ->
            val grund = "Keine Verbindung zum Jarvis-Server (${fehler.message ?: fehler.javaClass.simpleName}). Die Antwort ist nicht angekommen; erneut senden."
            stand(RueckfrageStand.FEHLER, grund = grund)
            throw IllegalStateException(grund)
        }
        val json = runCatching { JSONObject(roh) }.getOrDefault(JSONObject())
        if (code !in 200..299) {
            val grund = json.optString("grund").takeIf { it.isNotEmpty() } ?: "Der Jarvis-Server hat die Antwort nicht angenommen (HTTP $code)."
            // Endgültig nur, was der Relay selbst als Ausgang nennt (status im Rumpf). Ein nacktes 404 (Schlüssel abgelehnt,
            // Proxy beim Neustart) heißt nicht, dass die Sitzung weg ist: dann Fehler mit „Erneut senden“.
            val ausgang = if (code in setOf(404, 409, 410)) standVomServer(json.optString("status")) else null
            if (ausgang != null) {
                de.frank.jarvis.helfer.HelferAblauf.fristErledigt(app, frageId)
                stand(ausgang, json.optString("antwort_text").ifEmpty { if (ausgang in RueckfrageStand.BEANTWORTET_ALLE) "eine frühere Antwort" else "" }, grund)
                frageBeenden(frageId, ausgang, json.optString("grund"))
                rueckfrageAnsageAbbrechen(frageId)
                if (ausgang in RueckfrageStand.BEANTWORTET_ALLE) rueckfrageMeldungWeg(eintrag?.optString("id").orEmpty(), frageId)
            } else stand(RueckfrageStand.FEHLER, grund = grund)
            throw IllegalStateException(grund)
        }
        frageBeenden(frageId, if (freigeben) RueckfrageStand.AM_PC else RueckfrageStand.ANGENOMMEN, "")
        rueckfrageAnsageAbbrechen(frageId)
        // Erst jetzt: Eine leere oder nicht zugestellte Antwort darf die laufende Frist nicht beenden.
        de.frank.jarvis.helfer.HelferAblauf.fristErledigt(app, frageId)
        if (freigeben) {
            stand(RueckfrageStand.AM_PC, "", "freigegeben")
            return@withContext "Die Frage liegt jetzt am Rechner und in der Claude-App; beantworte sie dort."
        }
        // Angenommen heißt: Der Server hat sie, die Sitzung holt sie in Sekunden ab. Ihre Bestätigung setzt „beantwortet“.
        stand(RueckfrageStand.ANGENOMMEN)
        rueckfrageMeldungWeg(eintrag?.optString("id").orEmpty(), frageId)
        "Die Antwort „$antwortText“ ist beim Jarvis-Server; die Sitzung übernimmt sie jetzt."
    }

    /**
     * Das Gespräch eines noch laufenden Auftrags (läuft oder wartet auf eine Antwort, letzte Meldung höchstens zwei Stunden
     * alt), oder null. Die App öffnet es beim Start: Nach einem Update von Jarvis selbst (die Sitzung installiert die neue
     * Version, Android beendet dabei die App) geht es dort weiter, wo Frank war.
     */
    fun laufendesGespraech(): String? = Auftragsbuch.laufendesGespraech(app)

    /** Je Gespräch die App und das Ziel seiner Programmieraufträge, für die Suche „die Whoop-Session“. */
    fun auftraegeJeGespraech(): Map<String, String> = Auftragsbuch.jeGespraech(app)

    /** Je Gespräch Stand, App und Inhalt seiner Programmieraufträge, frisch aus dem Auftragsbuch: für den Wechsel per Sprache. */
    fun auftragsLagen(): Map<String, AuftragsLage> = Auftragsbuch.lagen(app)

    /** Offene und zuletzt beendete Programmieraufträge als Zeilen für vorgaenge und den Startkontext. */
    fun vorgangsZeilen(alle: Boolean = false): List<String> = Auftragsbuch.vorgangsZeilen(app, alle)

    /**
     * Ein einzelner Programmierauftrag wie bei programmierauftraege, oder null, wenn die Kennung keinem gehört. Für vorgaenge lesen:
     * Die Vorgangsliste zeigt Programmieraufträge mit ihrer Kennung, also muss lesen sie auch finden. Den Server nur bei offenem PC-Auftrag fragen.
     */
    fun kenntAuftrag(id: String): Boolean = id.isNotBlank() && Auftragsbuch.finde(app, id.trim()) != null

    suspend fun auftragLesen(id: String): String? {
        val e = Auftragsbuch.finde(app, id.trim()) ?: return null
        val sitzungen = if (Auftragsbuch.offen(e) && e.optString("ziel") == ZIEL_PC) sitzungsLage() else null
        return Auftragsbuch.eintragText(e, sitzungen, System.currentTimeMillis())
    }

    /** Die letzten Programmieraufträge mit Stand, letztem Schritt und Auftragstext (für die Aktualitätsprüfung des Lernlaufs; nur lesen). */
    fun auftragsUebersicht(anzahl: Int = 20): String = Auftragsbuch.uebersicht(app, anzahl)

    /**
     * Beantwortete Rückfrage: Ihre Benachrichtigung verschwindet, aber nur, solange sie noch genau diese Frage zeigt (eine
     * neuere Frage oder ein neuer Stand desselben Auftrags bleibt stehen, Meldungen anderer Aufträge sowieso).
     */
    private fun rueckfrageMeldungWeg(auftragId: String, frageId: String) {
        if (auftragId.isEmpty() || frageId.isEmpty()) return
        val nummer = 300_000 + (auftragId.hashCode() and 0xFFFF)
        runCatching {
            val nm = app.getSystemService(android.app.NotificationManager::class.java)
            if (nm.activeNotifications.any { it.id == nummer && it.notification.extras.getString(EXTRA_RUECKFRAGE) == frageId }) {
                de.frank.jarvis.meldung.WeckerTon.stopp(nummer)
                nm.cancel(nummer)
            }
        }
    }

    /** Eine Benachrichtigung je Auftrag, nur bei Rückfrage, Fertig und Problem; ein Tipp öffnet die Sitzung oder die Claude-App. */
    private fun benachrichtige(eintrag: JSONObject, vorlesen: Boolean = true) {
        runCatching {
            JarvisDienst.kanalAnlegen(app)
            val link = eintrag.optString("link")
            val stand = eintrag.optString("stand")
            val frageId = eintrag.optJSONObject("offeneFrage")?.optString("frage_id").orEmpty()
            // Eine Rückfrage öffnet Jarvis im Gespräch des Auftrags mit der Frage im Vollbild; sonst die Sitzung bzw. die Claude-App.
            val oeffnen = if (stand == "frage" && frageId.isNotEmpty() && eintrag.optString("gespraech").isNotEmpty())
                Intent(app, de.frank.jarvis.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_GESPRAECH, eintrag.optString("gespraech")).putExtra(EXTRA_RUECKFRAGE, frageId)
            else if (link.startsWith("https://")) Intent(Intent.ACTION_VIEW, Uri.parse(link))
                else app.packageManager.getLaunchIntentForPackage(CLAUDE_APP) ?: app.packageManager.getLaunchIntentForPackage(app.packageName)
            val appName = eintrag.optString("app")
            val titel = when (stand) {
                "frage" -> "Rückfrage: $appName"
                "fertig" -> "Fertig programmiert: $appName"
                "fehler" -> "Problem beim Programmieren: $appName"
                STAND_ANMELDUNG -> "Anmeldung erforderlich: $appName"
                STAND_STOERUNG -> "Programmieren angehalten: $appName"
                else -> "Jarvis programmiert: $appName"
            }
            // In der Benachrichtigung kein Markdown: Fettungen gibt es nur im Chat.
            val text = eintrag.optString("schritt").replace("**", "")
            val nummer = 300_000 + (eintrag.optString("id").hashCode() and 0xFFFF)
            // Rückfragen sind eine eigene Meldung mit eigenem Schalter (Franks Wunsch vom 23.10.2026), getrennt von Fertig und Problem.
            val rueckfrage = stand == "frage"
            val art = if (rueckfrage) de.frank.jarvis.meldung.Meldungsarten.RUECKFRAGE else de.frank.jarvis.meldung.Meldungsarten.PROGRAMMIEREN
            // Ist die Folgemeldung abgeschaltet, bliebe sonst die alte Rückfrage-Benachrichtigung stehen.
            if (!rueckfrage && !de.frank.jarvis.meldung.Meldungen.an(app, art))
                app.getSystemService(android.app.NotificationManager::class.java).cancel(nummer)
            de.frank.jarvis.meldung.Meldungen.zeige(
                app, art,
                nummer,
                NotificationCompat.Builder(app, "jarvis_ergebnisse").setSmallIcon(R.drawable.ic_stat_jarvis)
                    .setContentTitle(titel)
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n${eintrag.optString("ziel")} · Auftrag ${eintrag.optString("id")}"))
                    // Zwischenschritte still aktualisieren; Rückfrage, Fertig und Problem melden sich hörbar.
                    .setOnlyAlertOnce(stand == "laeuft")
                    .setAutoCancel(stand == "fertig")
                    .apply {
                        oeffnen?.let {
                            val tippen = PendingIntent.getActivity(app, nummer, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                            setContentIntent(tippen)
                            // Rückfrage bei gesperrtem Bildschirm: als Vollbild, nicht nur als Zeile in der Leiste. Android löst das
                            // nur auf einem Kanal mit hoher Wichtigkeit aus (jarvis_ergebnisse ist DEFAULT), daher ein eigener Kanal.
                            if (stand == "frage" && frageId.isNotEmpty()) {
                                de.frank.jarvis.meldung.Meldungen.rueckfrageKanalAnlegen(app)
                                setChannelId(de.frank.jarvis.meldung.Meldungen.KANAL_RUECKFRAGE).setCategory(NotificationCompat.CATEGORY_CALL)
                                    .setPriority(NotificationCompat.PRIORITY_HIGH).setFullScreenIntent(tippen, true)
                                    // Woran rueckfrageMeldungWeg erkennt, dass die Meldung noch genau diese Frage zeigt.
                                    .addExtras(android.os.Bundle().apply { putString(EXTRA_RUECKFRAGE, frageId) })
                                if (android.os.Build.VERSION.SDK_INT >= 34 &&
                                    !app.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent())
                                    Logbuch.system("Rückfrage ohne Vollbild-Benachrichtigung", "Vollbild-Benachrichtigungen sind für Jarvis nicht erlaubt")
                            }
                        }
                    },
                // Zwischenschritte still; Rückfrage, Fertig und Problem nach Franks Einstellung (Ton, Wecker, Vorlesen).
                // Eine Sperre stört kein Live-Gespräch (still, aber sichtbar); Rückfrage, Fertig und Problem wie bisher auch dort mit Ton.
                titel, if (vorlesen) "$titel. $text" else null, laut = stand != "laeuft", imGespraechStill = stand in GESPERRT,
            )
        }
    }

    /** Geht das Vollbild auf? Sonst sieht Frank die Rückfrage nur als Benachrichtigung. */
    private fun rueckfrageVollbildMoeglich(eintrag: JSONObject) = eintrag.optString("gespraech").isNotEmpty() &&
        (de.frank.jarvis.Hintergrundstart.darf(app))

    /** Nur dann hält eine Rückfrage das Vorlesen an: Ohne Vollbild und ohne Ansage (ausgeschaltet, Ruhezeit) bräche es ohne erkennbaren Grund ab. */
    private fun rueckfrageErreichtFrank(eintrag: JSONObject) =
        rueckfrageVollbildMoeglich(eintrag) || de.frank.jarvis.meldung.Meldungen.vorlesenAn(app, de.frank.jarvis.meldung.Meldungsarten.RUECKFRAGE)

    /**
     * Franks Vorgabe vom 23.10.2026: Eine Rückfrage hat Vorrang vor allem. Sie geht sofort als Vollbild auf, egal ob Frank in
     * einem anderen Gespräch, in den Einstellungen oder in einer anderen App ist (aus dem Hintergrund darf Jarvis das mit
     * „Über anderen Apps einblenden“, wie beim Weckwort); nach dem Entsperren steht das Vollbild schon vorn. Ansage und
     * Benachrichtigung folgen der eigenen Meldung „Rückfragen vom Programmierer“ (an: kurzer Ton, dann vorgelesen).
     * Erst nach dem Posten ins Gespräch aufrufen: Das Vollbild sucht die Frage dort.
     */
    private fun rueckfrageVorn(eintrag: JSONObject, frage: JSONObject, kurz: String, zusatz: JSONObject? = null) {
        val appName = eintrag.optString("app")
        val gespraech = eintrag.optString("gespraech")
        val frageId = frage.optString("frage_id")
        if (gespraech.isNotEmpty() && frageId.isNotEmpty()) {
            val darf = de.frank.jarvis.Hintergrundstart.darf(app)
            if (darf) {
                val absicht = Intent(app, de.frank.jarvis.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_GESPRAECH, gespraech).putExtra(EXTRA_RUECKFRAGE, frageId)
                runCatching { app.startActivity(absicht) }.onFailure { Logbuch.fehler("Rückfrage ließ sich nicht nach vorn holen", it) }
            } else {
                Logbuch.system("Rückfrage nur als Benachrichtigung", "„Über anderen Apps einblenden“ ist für Jarvis nicht erlaubt")
            }
        }
        // Eine freie Rückfrage trägt die ganze letzte Nachricht der Sitzung: Die eigentliche Frage steht an ihrem Ende.
        val frageText = if (frage.optBoolean("frei")) kurz.lines().map { it.trim() }.filter { it.isNotEmpty() }.takeLast(2).joinToString(" ").takeLast(300)
            else ReviewEmpfehlung.ohne(kurz).take(300)
        // „bis 50 Befunde“ gehört zur Antwortmöglichkeit „Ja, maximales Review“ der Review-Frage, nicht zu einer Frage nach Befunden.
        val ohneUmfang = frageText.replace(Regex("(?i)(?:bis(?:\\s+zu)?|max\\.?|maximal|höchstens)\\s+\\d+\\s+befund\\w*"), "")
        val review = Regex("(?i)code[- ]?review").containsMatchIn(ohneUmfang) && !Regex("(?i)\\b(?:befund|beheb|fix)").containsMatchIn(ohneUmfang)
        // Ein kurzer fester Satz gleich beim Eintreffen (= Beginn des Countdowns), nach dem kurzen Ton der Benachrichtigung;
        // die Frage selbst steht im Vollbild. Franks Vorgabe vom 23.10.2026: Die Code-Review-Frage nur allgemein ansagen,
        // ohne Projekt, App, Ziel oder Inhalt der Frage.
        val thema = frage.optJSONArray("fragen")?.optJSONObject(0)?.optString("header")?.takeIf { it.isNotBlank() && it.lowercase() != "auswahl" }?.let { " zum Thema $it" } ?: " zum Helfer ${appName.removePrefix("Helfer ")}"
        val satz = if (zusatz?.optBoolean("werkzeugbau") == true) {
            if (zusatz.optBoolean("freigabe")) "Ich brauche deine Freigabe$thema. Ohne dein Ja passiert das nicht."
            else "Ich habe eine Auswahlfrage$thema; du hast zweieinhalb Minuten Zeit zu antworten."
        } else if (review) "Eine Code-Review-Frage liegt vor, der Programmierer wartet auf deine Antwort."
            else "Eine Rückfrage vom Programmierer zu $appName muss beantwortet werden."
        val art = de.frank.jarvis.meldung.Meldungsarten.RUECKFRAGE
        // Franks Vorgabe vom 21.11.2026: Die Review-Ansage nennt keine Session; kommen mehrere kurz nacheinander (etwa aus zwei
        // Sitzungen), klänge die zweite wie eine Wiederholung. Darum keine zweite, solange die vorige noch offen ist (höchstens drei
        // Minuten); ist deren Frage erledigt oder ihre Ansage verworfen, wird die nächste wieder angesagt. Das Vollbild zeigt alle.
        if (!de.frank.jarvis.meldung.Meldungen.vorlesenAn(app, art)) return
        val nummer = 300_000 + (eintrag.optString("id").hashCode() and 0xFFFF)
        val ansagen = {
            Logbuch.system("Rückfrage-Ansage eingereiht", "Auftrag ${eintrag.optString("id")}")
            de.frank.jarvis.meldung.Meldungen.vorlesenSpaeter(app, art, if (review) "Code-Review-Frage" else "Rückfrage: $appName", satz, "rueckfrage-$frageId",
                solange = { de.frank.jarvis.meldung.WeckerTon.klingelt(nummer) })
        }
        if (review && zusatz == null && !ReviewAnsage.belegen(frageId, frage.optLong("bis"), ansagen))
            Logbuch.system("Review-Ansage zurückgestellt", "Auftrag ${eintrag.optString("id")}: eine andere Review-Frage ist noch offen")
        else ansagen()
    }

    /** Eine erledigte Rückfrage (beantwortet, abgelaufen, am Rechner) wird nicht mehr nachträglich angesagt, und das Vorlesen darf weiter. */
    private fun rueckfrageAnsageAbbrechen(frageId: String) {
        ReviewAnsage.freigeben(frageId)
        de.frank.jarvis.meldung.Meldungen.vorlesenAbbrechen(de.frank.jarvis.meldung.Meldungsarten.RUECKFRAGE, "rueckfrage-$frageId")
        de.frank.jarvis.speech.Vorleser.aktuell()?.freigeben(frageId)
    }

    // ---- Für den Werkzeugbau (helfer/HelferAblauf.kt): dieselben Wege wie jeder andere Auftrag ----

    suspend fun herkunftFuerHelfer(): Pair<Boolean, String> = herkunft()
    fun neueNummerFuerHelfer(): String = Auftragsbuch.neueNummer()

    /** Startet die Bausitzung mit Opus 5.6 über die normale Reihenfolge der Rechner, ohne Modellkarte (die gehört zu Franks eigenen Aufträgen). */
    suspend fun helferAuftragStarten(nummer: String, appName: String, auftrag: String, nurFuerSitzung: String): Ergebnis {
        val wahl = zieleFuer("automatisch", MODELL_OPUS)
        if (wahl.isEmpty()) return Ergebnis(fehltFuer(MODELL_OPUS), fehler = true)
        return starteErstes(wahl, appName, auftrag, review = false, nummer = nummer, neu = true, modell = MODELL_OPUS, nurFuerSitzung = nurFuerSitzung)
    }

    /** Eine von selbst entschiedene eigene Frage: Ansage und angehaltenes Vorlesen freigeben. */
    fun helferFrageErledigt(frageId: String) { helferFragen.remove(frageId)?.let(::helferAnzeigeZurueck); rueckfrageAnsageAbbrechen(frageId) }

    /** Jarvis' eigene Frage im Gespräch ist erledigt: Die Anzeige folgt wieder dem jüngsten Auftrag dort (ohne Auftrag: nichts läuft). */
    private fun helferAnzeigeZurueck(gespraech: String) {
        if (gespraech.isEmpty()) return
        Auftragsbuch.alleImGespraech(app, gespraech).lastOrNull()?.let { aktivitaetMelden(it) }
            ?: ProgrammierChat.setze(gespraech, ProgrammierChat.Aktivitaet("", false, System.currentTimeMillis(), ""))
    }

    /** Zeigt eine eigene Auswahlfrage von Jarvis im vorhandenen Vollbild. */
    fun helferFrageAnzeigen(frageId: String, bau: JSONObject, frage: JSONObject, zusatz: JSONObject) {
        val gespraech = bau.optString("gespraech").ifEmpty { laufendesGespraech().orEmpty() }
        helferFragen[frageId] = gespraech
        val eintrag = JSONObject().put("id", bau.optString("id")).put("app", "Helfer " + bau.optString("name")).put("gespraech", gespraech).put("schritt", "").put("auftrag", bau.optString("aufgabe"))
        verteileEinfach(eintrag, frage, false, ProgrammierChat.VON_JARVIS, zusatz)
        val jetzt = System.currentTimeMillis()
        ProgrammierChat.setze(gespraech, ProgrammierChat.Aktivitaet(eintrag.optString("app"), false, jetzt, "", wartet = "❓ Wartet auf deine Antwort", wartetBis = jetzt + VERWAIST_MS))
        de.frank.jarvis.speech.Vorleser.aktuell()?.anhalten(frageId, 0L)
        val kurz = frage.optJSONArray("fragen")?.optJSONObject(0)?.optString("question").orEmpty()
        rueckfrageVorn(eintrag, frage, kurz, zusatz)
    }

    /** Bittet die Bausitzung, aufzuhören; ein Fehlschlag ist egal, die Registrierung ist ohnehin gesperrt. */
    suspend fun helferSitzungAnhalten(id: String) {
        anSitzung(id, "G" + neueNummerFuerHelfer(), "Frank hat diesen Werkzeugbau abgebrochen. Beende die Arbeit daran sofort, registriere nichts mehr und melde stand=fehler mit „abgebrochen“.")
    }

    /** Die letzten Programmieraufträge mit ihren Schritten, dauerhaft in den App-Einstellungen (höchstens 20). */
    private object Auftragsbuch {
        private const val DATEI = "programmieren"
        private const val SCHLUESSEL = "auftraege"
        private val ZEIT: DateTimeFormatter = DateTimeFormatter.ofPattern("d.M. HH:mm", Locale.GERMAN)

        fun neueNummer(): String {
            val zeichen = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            return (1..5).map { zeichen[java.security.SecureRandom().nextInt(zeichen.length)] }.joinToString("")
        }

        private fun lies(context: Context): JSONArray =
            runCatching { JSONArray(context.getSharedPreferences(DATEI, Context.MODE_PRIVATE).getString(SCHLUESSEL, "[]")) }.getOrDefault(JSONArray())

        private fun schreib(context: Context, liste: JSONArray) {
            // Die letzten 60 Aufträge, dazu ältere, die noch laufen oder auf Frank warten (höchstens drei Tage alt): Sonst fiel
            // eine lange Sitzung mit vielen neueren Aufträgen heraus, und ihre Meldungen und Rückfragen kamen nirgends mehr an.
            val grenze = System.currentTimeMillis() - 3 * 86_400_000L
            val gekuerzt = JSONArray().apply {
                for (i in 0 until liste.length()) {
                    val e = liste.optJSONObject(i) ?: continue
                    if (i >= liste.length() - 60 || (offen(e) && zuletzt(e) >= grenze)) put(e)
                }
            }
            context.getSharedPreferences(DATEI, Context.MODE_PRIVATE).edit().putString(SCHLUESSEL, gekuerzt.toString()).apply()
        }

        @Synchronized
        fun neu(context: Context, id: String, app: String, ziel: String, link: String, schritt: String, gespraech: String, auftrag: String, stand: String = "laeuft",
                ursprung: de.frank.jarvis.speech.SprachUrsprung? = null, jetzt: Long = System.currentTimeMillis()): JSONObject {
            val eintrag = JSONObject().put("id", id).put("app", app).put("ziel", ziel).put("link", link).put("start", jetzt).put("gespraech", gespraech)
                .put("auftrag", auftrag.take(1_500))
                .put("stand", stand).put("schritt", schritt).put("zeit", jetzt).put("aktiv", jetzt).put("arbeitet", stand == "laeuft")
                .put("schritte", JSONArray().put(JSONObject().put("zeit", jetzt).put("stand", stand).put("text", schritt)))
            // Sprachursprung: Weg (weckwort/live), Gespräch, in dem Frank gesprochen hat, und Beginn der Anfrage (für ein bewusstes Ende).
            if (ursprung != null) eintrag.put("sprache", ursprung.modus.kennung).put("sprachGespraech", ursprung.gespraech).put("sprachSeit", ursprung.seit)
            schreib(context, lies(context).put(eintrag))
            AuftragsVolltext.speichern(context, id, auftrag)
            // Auch ein normales Gespräch, aus dem der Auftrag kam, gehört ab jetzt in den Reiter „Programmierung“.
            Gespraeche.markieren(context, gespraech, jetzt)
            return eintrag
        }

        /** Gespräche mit Auftrag und wann ihr erster Auftrag abgeschickt wurde (0 = Eintrag ohne Start). */
        fun gespraechStarts(context: Context): Map<String, Long> = Gespraeche.fruehesteStarts(alle(context).map { it.optString("gespraech") to it.optLong("start") })

        @Synchronized
        fun melde(context: Context, id: String, stand: String, schritt: String, link: String, frage: JSONObject? = null, sperrSeit: Long = 0L,
                  leerlauf: Boolean = false, hookBeginn: Long = 0L, relayZeit: Long = 0L, rechner: String = ""): JSONObject? {
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return null
            val empfangen = System.currentTimeMillis()
            // Aus der Warteschlange des Relays nachgereicht (Gerät war offline, [relayZeit] > 0 nur dann): mit der Zeit des Eingangs
            // beim Relay verbuchen, nicht als frisch. Sonst stand nach Tagen Funkstille jede alte Sitzung wieder als „arbeitet gerade“ da
            // (Tablet, 01.12.2026). Nie später als jetzt (Uhren von Server und Gerät weichen ab).
            val nachgereicht = relayZeit > 0
            val jetzt = if (nachgereicht) minOf(relayZeit, empfangen) else empfangen
            if (rechner.isNotEmpty() && eintrag.optString("rechner").isEmpty()) eintrag.put("rechner", rechner)
            val gueltig = if (stand in listOf("laeuft", "frage", "fertig", "fehler", "info", STAND_ANMELDUNG, STAND_STOERUNG)) stand else "laeuft"
            // „info“ (Zwischenstand am Zugende) ändert den Stand nicht: Ein fertiger Auftrag bleibt fertig.
            if (gueltig != "info") eintrag.put("stand", gueltig)
            // Ungelöste Fehler eines Sammelauftrags ([AktivitaetsAuftrag]) eigens merken: Die nächste Fertig-Meldung nach einem Nachtrag nennt sie
            // womöglich nicht, und von den Schritten bleiben nur die letzten 30.
            if (gueltig == "fertig") {
                eintrag.put("warFertig", true).put("zuletztFertig", true)
                if (schritt.contains("nicht behoben", ignoreCase = true)) eintrag.put("nichtBehoben", schritt)
            }
            if (gueltig == "fehler") eintrag.put("zuletztFertig", false)
            // Seit wann gesperrt (Sekunden seit 1970, Zeit des Fehlers): nur was danach begann, hebt die Sperre auf.
            if (sperrSeit > 0) eintrag.put("gesperrtSeit", sperrSeit)
            // Gespeichert gekürzt (das Auftragsbuch wird bei jedem Lebenszeichen gelesen und geschrieben); der volle Text geht
            // mit dem zurückgegebenen Eintrag ins Gespräch (verteile) und steht dort vollständig.
            eintrag.put("letzterStand", gueltig).put("schritt", ProgrammierAbschluss.kuerzen(schritt, ProgrammierAbschluss.MAX_MELDUNG))
                .put("zeit", maxOf(jetzt, eintrag.optLong("zeit"))).put("aktiv", maxOf(jetzt, eintrag.optLong("aktiv")))
                // Arbeitet die Sitzung? Nicht nach dem Zugende (info), am Ende, solange sie auf Frank wartet und nach einer
                // Leerlauf-Meldung einer Sitzung vom PC (Anmeldung in Jarvis, wartet auf Eingabe, beendet).
                .put("arbeitet", gueltig == "laeuft" && !leerlauf)
            // Eine am Rechner gestartete Sitzung fragt nur dort; ihr Hook meldet das als Leerlauf mit genau diesem Anfang (jarvis_hook.py).
            if (leerlauf && schritt.startsWith(WARTET_AM_PC)) eintrag.put("fragtAmPc", "pc") else eintrag.remove("fragtAmPc")
            // Eine frische Meldung der Sitzung bestätigt sie selbst, ein echter Stand (fertig, Rückfrage, Zugende …) ersetzt das Urteil
            // des Abgleichs auch nachgereicht: Ein früheres „beendet“ oder „nicht prüfbar“ gilt dann nicht mehr.
            if (!nachgereicht || gueltig != "laeuft") eintrag.remove("lage")
            // Seit wann ruht die Sitzung (Sekunden, Uhr des Hooks): Ein später eintreffender Puls, dessen Hook davor begann, weckt sie nicht.
            if (!eintrag.optBoolean("arbeitet")) eintrag.put("ruheSeit", maxOf(eintrag.optLong("ruheSeit"), if (hookBeginn > 0) hookBeginn else jetzt / 1000))
            if (frage != null) {
                // Eingang: Reihenfolge der offenen Rückfragen über alle Sessions (die älteste steht vorn).
                if (!frage.has("eingang")) frage.put("eingang", jetzt)
                eintrag.put("offeneFrage", frage)
                // Alle Rückfragen des Auftrags: Antwort und Ausgang finden ihr Gespräch auch, wenn längst eine neuere offen ist.
                val ids = eintrag.optJSONArray("frageIds") ?: JSONArray().also { eintrag.put("frageIds", it) }
                ids.put(frage.optString("frage_id"))
                while (ids.length() > 30) ids.remove(0)
            }
            // Zugende oder fertig: Was die Sitzung bis dahin an Nachträgen bekommen hatte, hat sie in diesem Zug bearbeitet.
            if (gueltig == "fertig" || gueltig == "info") eintrag.optJSONArray("nachtraege")?.let { l ->
                for (i in 0 until l.length()) l.optJSONObject(i)?.takeIf { it.optString("stand") == "zugestellt" }?.put("stand", "bearbeitet")?.put("bearbeitet", jetzt)
            }
            if (link.startsWith("https://") && eintrag.optString("link").isEmpty()) eintrag.put("link", link)
            val schritte = eintrag.optJSONArray("schritte") ?: JSONArray().also { eintrag.put("schritte", it) }
            schritte.put(JSONObject().put("zeit", jetzt).put("stand", gueltig).put("text", ProgrammierAbschluss.kuerzen(schritt, ProgrammierAbschluss.MAX_MELDUNG)))
            while (schritte.length() > 30) schritte.remove(0)
            schreib(context, liste)
            return eintrag.put("schritt", schritt)
        }

        /** Angaben einer am PC gestarteten Sitzung: lokal, ob sie die Jarvis-Hooks hat, Rechner, Link und Auftrag (die beiden nur, wenn noch leer). */
        @Synchronized
        fun lokalMerken(context: Context, id: String, info: JSONObject) {
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return
            val hook = info.optBoolean("hook")
            val link = info.optString("link").takeIf { it.startsWith("https://") && eintrag.optString("link").isEmpty() }
            val auftrag = info.optString("auftrag").takeIf { it.isNotBlank() && eintrag.optString("auftrag").isBlank() }
            if (eintrag.optBoolean("lokal") && eintrag.optBoolean("lokalHook") == hook && link == null && auftrag == null) return
            eintrag.put("lokal", true).put("lokalHook", hook).put("rechner", info.optString("rechner"))
            link?.let { eintrag.put("link", it) }
            auftrag?.let { eintrag.put("auftrag", it.take(1_500)) }
            schreib(context, liste)
        }

        fun lokaleGespraeche(context: Context): Set<String> =
            alle(context).filter { it.optBoolean("lokal") }.map { it.optString("gespraech") }.filter { it.isNotEmpty() }.toSet()

        /** Nimmt einen Eintrag ganz aus dem Auftragsbuch (eine in Jarvis entfernte Sitzung vom PC). */
        @Synchronized
        fun vergiss(context: Context, id: String) {
            val liste = lies(context)
            schreib(context, JSONArray().apply {
                for (i in 0 until liste.length()) liste.optJSONObject(i)?.takeUnless { it.optString("id").equals(id, ignoreCase = true) }?.let { put(it) }
            })
        }

        /** Ein Auftrag vom anderen Gerät, eingereiht nach seinem Start (beide Geräte zeigen die Sessions in derselben Reihenfolge). */
        @Synchronized
        fun uebernehmen(context: Context, eintrag: JSONObject, volltext: String) {
            val liste = lies(context)
            val alle = (0 until liste.length()).mapNotNull { liste.optJSONObject(it) }
            if (alle.any { it.optString("id").equals(eintrag.optString("id"), ignoreCase = true) }) return
            schreib(context, JSONArray((alle + eintrag).sortedBy { it.optLong("start") }))
            AuftragsVolltext.speichern(context, eintrag.optString("id"), volltext.ifEmpty { eintrag.optString("auftrag") })
        }

        /** Ein Nachtrag, den Frank auf dem anderen Gerät geschickt hat, unter derselben Nummer. */
        @Synchronized
        fun nachtragUebernehmen(context: Context, id: String, n: JSONObject) {
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return
            val nachtraege = eintrag.optJSONArray("nachtraege") ?: JSONArray().also { eintrag.put("nachtraege", it) }
            if ((0 until nachtraege.length()).any { nachtraege.optJSONObject(it)?.optString("id") == n.optString("id") }) return
            nachtraege.put(n)
            while (nachtraege.length() > 20) nachtraege.remove(0)
            schreib(context, liste)
        }

        /** Wartet ein Nachtrag noch auf die Sitzung (angenommen oder zugestellt, nicht bearbeitet)? Dann arbeitet sie gleich weiter. */
        fun nachtragOffen(eintrag: JSONObject): Boolean {
            val l = eintrag.optJSONArray("nachtraege") ?: return false
            return (0 until l.length()).any { l.optJSONObject(it)?.optString("stand") in listOf("angenommen", "zugestellt", GEHALTEN) }
        }

        /** Merkt die Ansage dauerhaft vor (überlebt einen Neustart); false = für diesen Abschluss schon geschehen. */
        @Synchronized
        fun ansageVormerken(context: Context, id: String, schluessel: String): Boolean {
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return false
            if (eintrag.optString("sprachAngesagt") == schluessel) return false
            eintrag.put("sprachAngesagt", schluessel)
            schreib(context, liste)
            return true
        }

        fun laufendesGespraech(context: Context): String? {
            val liste = lies(context)
            val grenze = System.currentTimeMillis() - 2 * 3_600_000L
            for (i in liste.length() - 1 downTo 0) {
                val e = liste.getJSONObject(i)
                // Sitzungen vom PC nicht: Sie laufen neben Jarvis her, und ein Neustart von Jarvis soll nicht dorthin springen.
                if (e.optString("gespraech").isNotEmpty() && offen(e) && !e.optBoolean("lokal") && e.optLong("zeit") >= grenze) return e.optString("gespraech")
            }
            return null
        }

        /**
         * Lebenszeichen der Sitzung (Puls vom Hook): Sie arbeitet. Nicht, wenn sie auf Frank wartet (frage) oder der Puls von
         * einem Hook stammt, der vor dem Zugende begann ([hookBeginn] ≤ ruheSeit): Der asynchrone Puls kommt oft erst nach dem
         * Zugende an und ließ die Sitzung sonst dauerhaft als arbeitend stehen (oranger Punkt ohne laufende Sitzung).
         */
        @Synchronized
        fun puls(context: Context, id: String, hookBeginn: Long = 0L): JSONObject? {
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return null
            if (eintrag.optString("stand") == "frage" || (hookBeginn > 0 && hookBeginn <= eintrag.optLong("ruheSeit"))) return null
            eintrag.put("aktiv", System.currentTimeMillis()).put("arbeitet", eintrag.optString("stand") !in GESPERRT)
            eintrag.remove("lage")
            eintrag.remove("fragtAmPc")
            schreib(context, liste)
            return eintrag
        }

        fun jeGespraech(context: Context): Map<String, String> {
            val liste = lies(context)
            return (0 until liste.length()).map { liste.getJSONObject(it) }.filter { it.optString("gespraech").isNotEmpty() }
                .groupBy { it.optString("gespraech") }
                .mapValues { (_, l) -> l.joinToString(" ") { it.optString("app") + " " + it.optString("ziel") + " " + it.optString("schritt") } }
        }

        /**
         * Je Gespräch: Ist einer seiner Aufträge noch offen (läuft oder wartet auf Franks Antwort), zählt der offene mit seinem
         * letzten Lebenszeichen, sonst der jüngste. Der Inhalt sammelt App, Auftragstext und die letzten Schritte aller Aufträge.
         */
        fun lagen(context: Context): Map<String, AuftragsLage> {
            val liste = lies(context)
            return (0 until liste.length()).map { liste.getJSONObject(it) }.filter { it.optString("gespraech").isNotEmpty() }
                .groupBy { it.optString("gespraech") }
                .mapValues { (_, l) ->
                    val massgeblich = l.lastOrNull { offen(it) } ?: l.last()
                    val inhalt = l.joinToString(" ") { e ->
                        val schritte = e.optJSONArray("schritte")
                        val letzte = if (schritte == null) "" else (maxOf(0, schritte.length() - 5) until schritte.length()).joinToString(" ") { schritte.getJSONObject(it).optString("text").take(300) }
                        e.optString("app") + " " + e.optString("auftrag") + " " + e.optString("schritt").take(300) + " " + letzte
                    }
                    AuftragsLage(
                        app = massgeblich.optString("app").substringBefore(" (").trim(),
                        stand = if (massgeblich.optString("lage") == LAGE_BEENDET) LAGE_BEENDET else massgeblich.optString("stand"),
                        aktiv = maxOf(massgeblich.optLong("aktiv"), massgeblich.optLong("zeit")),
                        inhalt = inhalt,
                    )
                }
        }

        /** Je Gespräch der jüngste Auftrag (nur er bestimmt die Anzeige), wenn er aus den letzten zwei Stunden stammt, nicht prüfbar ist oder noch wartet ([warten]). */
        fun juengste(context: Context): List<JSONObject> {
            val liste = lies(context)
            val jetzt = System.currentTimeMillis()
            return (0 until liste.length()).map { liste.getJSONObject(it) }.filter { it.optString("gespraech").isNotEmpty() }
                .groupBy { it.optString("gespraech") }.values.map { it.last() }
                .filter { it.optLong("zeit") >= jetzt - 2 * 3_600_000L || it.optString("lage") == LAGE_UNKLAR || (warten(it)?.second ?: 0L) > jetzt }
        }

        /** Wird eine PC-Sitzung als arbeitend oder „nicht überprüfbar“ geführt (dann muss der Abgleich laufen)? */
        private fun abzugleichen(e: JSONObject, jetzt: Long = System.currentTimeMillis()) = e.optString("ziel") == ZIEL_PC && when (e.optString("lage")) {
            LAGE_UNKLAR -> true
            // Noch 20 Minuten nachprüfen: Ein Irrtum (Rechner kurz weg, langer Werkzeugaufruf) hebt sich so von selbst wieder auf.
            LAGE_BEENDET -> jetzt - e.optLong("lageSeit") < ProgrammierChat.STILL_MS
            else -> e.optBoolean("arbeitet")
        }

        fun abgleichNoetig(context: Context): Boolean = alle(context).any { abzugleichen(it) }

        /** Ist [e] der jüngste Auftrag seines Gesprächs (nur der bestimmt dessen Laufanzeige)? */
        fun juengsterImGespraech(context: Context, e: JSONObject): Boolean =
            alleImGespraech(context, e.optString("gespraech")).lastOrNull()?.optString("id").equals(e.optString("id"), ignoreCase = true)

        /**
         * Gleicht die als arbeitend geführten PC-Sitzungen mit dem Jarvis-Server ab ([pc] = Antwort von /geraet/pc, null = nicht
         * erreichbar) und liefert die geänderten Einträge. Läuft: Der Warter fragt gerade ab oder die Sitzung hat in den letzten
         * 20 Minuten gearbeitet (Meldung, Puls). Beendet: über 24 Stunden ohne Lebenszeichen (verwaist), oder Server und Rechner
         * sind erreichbar und die Sitzung meldet sich nicht mehr. Nicht überprüfbar: Server oder Rechner fehlen, oder der Server ist
         * so frisch gestartet, dass er die Sitzung noch nicht kennen kann. Der Gesprächsverlauf bleibt unberührt.
         */
        @Synchronized
        fun lageAbgleichen(context: Context, pc: JSONObject?): List<JSONObject> {
            val liste = lies(context)
            val jetzt = System.currentTimeMillis()
            val sitzungen = pc?.optJSONObject("sitzungen")
            val rechner = pc?.optJSONArray("rechner_alle")?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it) } }.orEmpty()
            val still = ProgrammierChat.STILL_MS / 1000
            // Ohne Feld (älterer Relay) unbekannt: dann nicht als frisch gestartet werten.
            val relayFrisch = pc != null && pc.has("relay_laeuft_s") && pc.optLong("relay_laeuft_s") < still
            val geaendert = mutableListOf<JSONObject>()
            for (i in 0 until liste.length()) {
                val e = liste.optJSONObject(i) ?: continue
                if (!abzugleichen(e, jetzt)) continue
                val s = sitzungen?.optJSONObject(e.optString("id").uppercase(Locale.ROOT))
                fun sekunden(feld: String) = if (s == null || s.isNull(feld)) -1L else s.optLong(feld, -1L)
                val kontakt = sekunden("kontakt_vor_s")
                val warter = sekunden("warter_vor_s")
                // Der Warter fragte nach der letzten Arbeit noch ab und schweigt jetzt: Die Sitzung ist weg.
                val warterWeg = warter >= 0 && (kontakt < 0 || warter < kontakt)
                // Eigenes frisches Lebenszeichen (Puls, Meldung über den Tunnel, eben gestartet): Der Server kennt eine neue Sitzung erst
                // nach ihrem ersten Hook-Aufruf, und während der Abfrage Eingetroffenes darf das alte Bild nicht überschreiben.
                val eigenes = jetzt - maxOf(e.optLong("aktiv"), e.optLong("start"))
                val lebt = eigenes < EIGEN_FRISCH_MS || (s == null && eigenes < ProgrammierChat.STILL_MS) ||
                    (s != null && (s.optBoolean("lebt") || (kontakt in 0 until still && !warterWeg)))
                // Der Rechner der Sitzung (aus ihren Hook-Meldungen). Unbekannt: Kennt der Server sie gar nicht (seit über 20 Minuten Laufzeit),
                // genügt eine erreichbare Brücke; kennt er sie, muss jede abfragen (sonst schläft vielleicht genau ihr Rechner). Ein Irrtum
                // hebt sich mit ihrem nächsten Puls auf.
                val name = s?.optString("rechner").orEmpty().ifEmpty { e.optString("rechner") }
                val eigener = rechner.firstOrNull { name.isNotEmpty() && it.optString("rechner") == name }
                val rechnerDa = eigener?.optBoolean("da")
                    ?: if (s == null) rechner.any { it.optBoolean("da") } else rechner.isNotEmpty() && rechner.all { it.optBoolean("da") }
                val verwaist = eigenes >= VERWAIST_MS && jetzt - e.optLong("zeit") >= VERWAIST_MS
                val neu = when {
                    lebt -> ""
                    verwaist -> LAGE_BEENDET
                    pc == null || !rechnerDa -> LAGE_UNKLAR
                    s == null && relayFrisch -> LAGE_UNKLAR
                    else -> LAGE_BEENDET
                }
                if (neu == e.optString("lage")) continue
                // Ein Irrtum („beendet“) wird zurückgenommen: Die Sitzung arbeitet wieder, sofern sie nicht inzwischen anderes meldete.
                if (neu.isEmpty() && e.optString("lage") == LAGE_BEENDET && e.optString("stand") == "laeuft") e.put("arbeitet", true)
                if (neu.isEmpty()) e.remove("lage") else e.put("lage", neu).put("lageSeit", jetzt)
                // Beendet: keine Laufanzeige mehr. ruheSeit bleibt (Uhr des Hooks): Jeder neue Puls der Sitzung hebt das Urteil auf.
                if (neu == LAGE_BEENDET) e.put("arbeitet", false)
                geaendert += e
            }
            if (geaendert.isNotEmpty()) {
                schreib(context, liste)
                Logbuch.system("Sitzungsabgleich", geaendert.joinToString { it.optString("id") + "=" + it.optString("lage").ifEmpty { "läuft" } } +
                    if (pc == null) " (Server nicht erreichbar)" else "")
            }
            return geaendert
        }

        /** Der Auftrag, zu dem diese Rückfrage gehört (auch nach ihrem Ausgang), oder null. */
        fun zuFrage(context: Context, frageId: String): JSONObject? = if (frageId.isEmpty()) null else alle(context).lastOrNull { e ->
            e.optJSONObject("offeneFrage")?.optString("frage_id") == frageId ||
                e.optJSONArray("frageIds")?.let { l -> (0 until l.length()).any { l.optString(it) == frageId } } == true
        }

        /** Gespräch und frage_id aller Rückfragen, auf die eine Sitzung gerade wartet, die älteste zuerst. */
        fun offeneRueckfragen(context: Context): List<Pair<String, String>> = alle(context)
            .filter { it.optString("stand") == "frage" && it.optString("gespraech").isNotEmpty() && it.optJSONObject("offeneFrage")?.optString("frage_id").orEmpty().isNotEmpty() }
            .sortedBy { it.optJSONObject("offeneFrage")!!.optLong("eingang", it.optLong("zeit")) }
            .map { it.optString("gespraech") to it.optJSONObject("offeneFrage")!!.optString("frage_id") }

        /** Kennt Jarvis diese Rückfrage schon (gezeigt oder erledigt)? */
        fun kenntFrage(context: Context, frageId: String): Boolean = zuFrage(context, frageId) != null

        /** Die offene Rückfrage mit dieser frage_id und ihr Auftrag, oder null. */
        @Synchronized
        fun offeneFrage(context: Context, frageId: String): Pair<JSONObject, JSONObject>? {
            val liste = lies(context)
            for (i in liste.length() - 1 downTo 0) {
                val e = liste.getJSONObject(i)
                val frage = e.optJSONObject("offeneFrage") ?: continue
                if (frage.optString("frage_id") == frageId) return e to frage
            }
            return null
        }

        @Synchronized
        fun frageErledigt(context: Context, frageId: String, ausgang: String, grund: String): JSONObject? {
            val liste = lies(context)
            var geaendert: JSONObject? = null
            for (i in 0 until liste.length()) {
                val e = liste.getJSONObject(i)
                val amRechner = e.optString("fragtAmPc") == frageId
                if (!amRechner && e.optJSONObject("offeneFrage")?.optString("frage_id") != frageId) continue
                val wartete = amRechner || e.optString("stand") == "frage"
                // Dialog am Rechner: Bis er beantwortet ist, geht kein Nachtrag hinein. Eine freie Rückfrage hat keinen Dialog, dort passt er.
                if (ausgang != RueckfrageStand.AM_PC || e.optJSONObject("offeneFrage")?.optBoolean("frei") == true) e.remove("dialogAmPcSeit")
                else if (e.has("offeneFrage")) e.put("dialogAmPcSeit", System.currentTimeMillis())
                e.remove("offeneFrage")
                e.remove("fragtAmPc")
                geaendert = e
                // Nur wenn sie wirklich noch wartete: Ein später Ausgang weckt keine inzwischen beendete Sitzung.
                if (!wartete) continue
                if (e.optString("stand") == "frage") e.put("stand", "laeuft")
                when {
                    ausgang == RueckfrageStand.AM_PC -> e.put("fragtAmPc", frageId)
                    // Beantwortet oder ohne Antwort selbst entschieden: Sie arbeitet sofort weiter, nicht erst mit dem nächsten Puls.
                    ausgang in RueckfrageStand.BEANTWORTET_ALLE || (ausgang == RueckfrageStand.ERLEDIGT && grund in listOf("abgelaufen", "leer")) ->
                        e.put("arbeitet", true).put("aktiv", System.currentTimeMillis())
                }
            }
            if (geaendert != null) schreib(context, liste)
            return geaendert
        }

        /**
         * Worauf der Auftrag wartet (Satz für die Leiste) und bis wann das gilt, null = auf nichts. Er ist dann nicht zu Ende: Rückfrage in
         * Jarvis oder am Rechner (höchstens einen Tag), Anmeldung, Störung und unbestätigter Start (so lange wie in [auftragOffen]).
         */
        fun warten(e: JSONObject): Pair<String, Long>? {
            val stand = e.optString("stand")
            return when {
                stand == "frage" -> "❓ Wartet auf deine Antwort" to zuletzt(e) + VERWAIST_MS
                e.optString("fragtAmPc").isNotEmpty() -> "❓ Wartet am Rechner auf deine Antwort" to zuletzt(e) + VERWAIST_MS
                stand == STAND_ANMELDUNG -> "⚠️ Anmeldung am Rechner nötig" to zuletzt(e) + OFFEN_HOECHSTENS_MS
                stand == STAND_STOERUNG -> "⚠️ Angehalten nach einem Fehler" to zuletzt(e) + OFFEN_HOECHSTENS_MS
                stand == STAND_UNKLAR -> "⏳ Start noch nicht bestätigt" to zuletzt(e) + OFFEN_HOECHSTENS_MS
                else -> null
            }
        }

        /** Der Stand eines Auftrags in Worten, für alle Übersichten gleich. */
        fun standText(stand: String) = when (stand) {
            "frage" -> "Rückfrage, wartet auf Franks Antwort"; "fertig" -> "fertig"; "fehler" -> "fehlgeschlagen"
            STAND_ANMELDUNG -> "BLOCKIERT, Anmeldung erforderlich: Claude Code auf dem Rechner öffnen und /login ausführen, danach arbeitet die Sitzung von selbst weiter"
            STAND_STOERUNG -> "angehalten nach einem API-Fehler (etwa Nutzungslimit), arbeitet erst weiter, wenn die Sitzung wieder antwortet"
            STAND_UNKLAR -> "Start noch unbestätigt (der PC hat nicht rechtzeitig bestätigt; läuft vermutlich, nicht neu starten, erst abwarten, ob sich die Sitzung meldet)"
            else -> "läuft"
        }

        private fun alle(context: Context): List<JSONObject> = lies(context).let { l -> (0 until l.length()).map { l.getJSONObject(it) } }

        fun offen(e: JSONObject) = e.optString("stand") in listOf("laeuft", "frage") + GESPERRT

        private fun zuletzt(e: JSONObject) = maxOf(e.optLong("zeit"), e.optLong("aktiv"))

        /** Ist unter den [anzahl] neuesten Aufträgen einer am PC noch offen? */
        fun offenAmPc(context: Context, anzahl: Int): Boolean = alle(context).takeLast(anzahl).any { offen(it) && it.optString("ziel") == ZIEL_PC }

        fun finde(context: Context, id: String): JSONObject? = alle(context).lastOrNull { it.optString("id").equals(id, ignoreCase = true) }

        /** Fertig gemeldete Aufträge an eine App seit [seit]: Auftrag und Abschlussmeldung, je eine Zeile (für die Funktionsübersicht). */
        fun fertige(context: Context, app: String, seit: Long): List<String> = alle(context)
            .filter { it.optString("stand") == "fertig" && de.frank.jarvis.gedaechtnis.Funktionsdatei.appPasst(it.optString("app"), app) && zuletzt(it) >= seit }
            .map { "- [${it.optString("id")}] Auftrag: " + it.optString("auftrag").replace('\n', ' ').take(300) + " → gemeldet: " + it.optString("schritt").replace('\n', ' ').take(300) }

        /** Alle Aufträge eines Jarvis-Gesprächs, neueste zuletzt, offene wie beendete: Frank bezeichnet mit „dieser Session“ das ganze Gespräch. */
        fun alleImGespraech(context: Context, gespraech: String): List<JSONObject> = alle(context).filter { it.optString("gespraech") == gespraech }

        /** Aufträge, die aus [gespraech] gestartet wurden und ein eigenes Gespräch haben, älteste zuerst („in dieser neuen Session“). */
        fun gestartetAus(context: Context, gespraech: String): List<JSONObject> =
            alle(context).filter { it.optString("ausGespraech") == gespraech && it.optString("gespraech") != gespraech }.sortedBy { it.optLong("start") }

        /** Merkt am Auftrag [id], aus welchem Gespräch er gestartet wurde (nur, wenn er ein eigenes bekam). */
        @Synchronized
        fun herkunftMerken(context: Context, id: String, gespraech: String) {
            if (gespraech.isEmpty()) return
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return
            if (eintrag.optString("gespraech") == gespraech) return
            eintrag.put("ausGespraech", gespraech)
            schreib(context, liste)
        }

        /** Alle Auftragsnummern im Auftragsbuch: Nennt Frank eine davon, bezeichnet er genau diese Sitzung. */
        fun alleIds(context: Context): List<String> = alle(context).map { it.optString("id") }.filter { it.isNotEmpty() }

        /** Eine Zeile je Auftrag für Auswahl und Rückfragen: Nummer, App, Ziel, Stand, Zeit, Kurzfassung. */
        fun kurzZeile(e: JSONObject): String =
            "[${e.optString("id")}] ${e.optString("app")} · ${e.optString("ziel")} · ${standText(e.optString("stand"))} · gestartet " +
                ZEIT.format(Instant.ofEpochMilli(e.optLong("start")).atZone(ZoneId.systemDefault())) + " · Auftrag: " +
                e.optString("auftrag").replace('\n', ' ').take(160)

        /** Die Aufträge der letzten 24 Stunden als Auswahl (für Fehlermeldungen ohne eindeutiges Ziel). */
        fun kandidatenText(context: Context, ohne: String): String {
            val jetzt = System.currentTimeMillis()
            val liste = alle(context).filter { it.optString("id") != ohne && (offen(it) || jetzt - zuletzt(it) < 24 * 3_600_000L) }.reversed().take(8)
            return if (liste.isEmpty()) "Es gibt keine Programmieraufträge der letzten 24 Stunden." else "Infrage kommen:\n" + liste.joinToString("\n") { "- " + kurzZeile(it) }
        }

        /** Eine offene Rückfrage in Worten: Fragen und ihre Optionen (labels). */
        fun frageText(frage: JSONObject): String {
            val fragen = frage.optJSONArray("fragen") ?: return ""
            return (0 until fragen.length()).mapNotNull { fragen.optJSONObject(it) }.joinToString(" / ") { f ->
                val optionen = f.optJSONArray("options")?.let { o -> (0 until o.length()).mapNotNull { o.optJSONObject(it)?.optString("label")?.takeIf { l -> l.isNotEmpty() } } }.orEmpty()
                f.optString("question").replace('\n', ' ').take(600) +
                    (if (ReviewEmpfehlung.aus(f.optString("question")) != null) " [Nur Frank entscheidet über das Review: nie selbst beantworten, die Empfehlung ist keine Antwort.]" else "") + (if (optionen.isEmpty()) " (freie Antwort)" else " — Optionen: " + optionen.joinToString(" | "))
            }
        }

        /**
         * Legt einen Nachtrag an (Stand angenommen). Derselbe Text an denselben Auftrag binnen 30 Minuten ist kein neuer:
         * dann der vorhandene und true. null = Auftrag unbekannt.
         */
        @Synchronized
        fun nachtragNeu(context: Context, id: String, text: String, quelle: String, nachricht: String? = null, schluessel: String = "",
                        roh: String = "", aufbereitet: String = ""): Pair<JSONObject, Boolean>? {
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return null
            val nachtraege = eintrag.optJSONArray("nachtraege") ?: JSONArray().also { eintrag.put("nachtraege", it) }
            val jetzt = System.currentTimeMillis()
            // Gesprächsnachrichten ([nachricht], eigene Nummer) dürfen sich wiederholen: „Wie ist der Stand?“ zweimal ist zweimal gefragt.
            if (nachricht == null) for (i in nachtraege.length() - 1 downTo 0) {
                val n = nachtraege.getJSONObject(i)
                if (n.optString("schluessel") == schluessel && NachtragsRegel.doppelt(n.optString("text"), n.optLong("zeit"), text, jetzt)) return n to true
            }
            val n = JSONObject().put("id", nachricht ?: ("N" + neueNummer())).put("text", if (schluessel.isEmpty()) text.take(4_000) else text).put("schluessel", schluessel).put("zeit", jetzt).put("quelle", quelle).put("stand", "angenommen")
                .put("geraet", de.frank.jarvis.data.Geraet.kennung)
            // Rohfassung (Schlüssel) und aufbereiteter Text: Dieselben Worte noch einmal bekommen dieselbe Fassung (Doppelschutz).
            if (roh.isNotEmpty()) n.put("roh", roh).put("aufbereitet", aufbereitet)
            nachtraege.put(n)
            while (nachtraege.length() > 20) nachtraege.remove(0)
            schreib(context, liste)
            return n to false
        }

        /** Die schon aufbereitete Fassung derselben Worte [roh] (Schlüssel) an Auftrag [id] binnen 30 Minuten, nur solange sie noch nicht zugestellt ist (erneutes Senden). */
        @Synchronized
        fun aufbereitetZu(context: Context, id: String, roh: String): String? {
            val eintrag = lies(context).let { l -> (0 until l.length()).map { l.getJSONObject(it) } }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return null
            val l = eintrag.optJSONArray("nachtraege") ?: return null
            val jetzt = System.currentTimeMillis()
            return (l.length() - 1 downTo 0).mapNotNull { l.optJSONObject(it) }
                .firstOrNull { it.optString("roh") == roh && jetzt - it.optLong("zeit") < 30 * 60_000L && it.optString("stand") in listOf("angenommen", "fehler", GEHALTEN) }
                ?.optString("aufbereitet")?.takeIf { it.isNotBlank() }
        }

        /** Antwort des Programmierers auf die Gesprächsnachricht [nachricht] von Jarvis: Stand beantwortet, Antwort am Nachtrag. */
        @Synchronized
        fun nachrichtBeantwortet(context: Context, id: String, nachricht: String, antwort: String): Boolean {
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return false
            val n = eintrag.optJSONArray("nachtraege")?.let { l -> (0 until l.length()).map { l.getJSONObject(it) } }
                ?.lastOrNull { it.optString("id").equals(nachricht, ignoreCase = true) } ?: return false
            // Ein Wunsch ist mit der Bestätigung nicht erledigt: Er bleibt zugestellt und zählt beim nächsten fertig als bearbeitet
            // (eigene Abschluss-Ansage); eine Frage ist mit der Antwort beantwortet.
            if (!n.optString("text").startsWith(WUNSCH_KOPF)) n.put("stand", "beantwortet")
            n.put("beantwortet", System.currentTimeMillis()).put("antwort", antwort.take(2_000))
            schreib(context, liste)
            return true
        }

        /** Die Gesprächsnachricht [nachricht] am Auftrag [e] (null = keine, etwa eine fremde Nummer). */
        fun nachricht(e: JSONObject?, nachricht: String): JSONObject? = e?.optJSONArray("nachtraege")
            ?.let { l -> (0 until l.length()).map { l.getJSONObject(it) } }?.lastOrNull { istNachricht(it.optString("id")) && it.optString("id").equals(nachricht, ignoreCase = true) }

        /** Die jüngste Gesprächsnachricht von Jarvis an Auftrag [e] (dauerhaft, auch nach einem Neustart). */
        fun letzteNachricht(e: JSONObject?): JSONObject? = e?.optJSONArray("nachtraege")
            ?.let { l -> (0 until l.length()).map { l.getJSONObject(it) } }?.lastOrNull { istNachricht(it.optString("id")) }

        /** Merkt am Nachtrag [nummer] die vollständige Nutzlast (Text, Anhänge) für das Nachsenden. */
        @Synchronized
        fun nutzlastMerken(context: Context, id: String, nummer: String, text: String, anhaenge: JSONArray) {
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return
            val n = eintrag.optJSONArray("nachtraege")?.let { l -> (0 until l.length()).map { l.getJSONObject(it) } }?.lastOrNull { it.optString("id") == nummer } ?: return
            n.put("senden", JSONObject().put("text", text.take(20_000)).put("anhaenge", anhaenge))
            schreib(context, liste)
        }

        /** Eigene, noch nicht angekommene Nachträge (angenommen, fehler) an Sitzungen am Rechner: (Auftrag, Nachtrag). */
        fun offeneNachtraege(context: Context): List<Pair<JSONObject, JSONObject>> = alle(context)
            .filter { !inDerCloud(it.optString("ziel")) }
            .flatMap { e -> e.optJSONArray("nachtraege")?.let { l -> (0 until l.length()).map { e to l.getJSONObject(it) } }.orEmpty() }
            .filter { (_, n) -> n.optString("stand") in listOf("angenommen", "fehler", GEHALTEN) && !istNachricht(n.optString("id")) && n.has("senden") &&
                n.optString("geraet").ifEmpty { de.frank.jarvis.data.Geraet.kennung } == de.frank.jarvis.data.Geraet.kennung }

        /**
         * Setzt Nachträge ([ids], null = alle) von einem der Stände [von] auf [nach]; liefert die geänderten. [grund] (nicht
         * zustellbar) wird im selben gesperrten Durchgang gesetzt, sonst entfernt.
         */
        @Synchronized
        fun setzeNachtraege(context: Context, id: String, ids: Set<String>?, von: Set<String>, nach: String, grund: String? = null): List<JSONObject> {
            val liste = lies(context)
            val eintrag = (0 until liste.length()).map { liste.getJSONObject(it) }.lastOrNull { it.optString("id").equals(id, ignoreCase = true) } ?: return emptyList()
            val nachtraege = eintrag.optJSONArray("nachtraege") ?: return emptyList()
            val geaendert = (0 until nachtraege.length()).map { nachtraege.getJSONObject(it) }
                .filter { (ids == null || it.optString("id") in ids) && it.optString("stand") in von }
            if (geaendert.isEmpty()) return emptyList()
            val jetzt = System.currentTimeMillis()
            geaendert.forEach { n -> n.put("stand", nach).put(nach, jetzt); if (grund != null) n.put("grund", grund) else n.remove("grund") }
            schreib(context, liste)
            return geaendert
        }

        /** Für vorgaenge: Aufträge mit Lebenszeichen der letzten 24 Stunden (offene und beendete), neueste zuerst, je eine Zeile. */
        fun vorgangsZeilen(context: Context, alle: Boolean): List<String> {
            val liste = lies(context)
            val jetzt = System.currentTimeMillis()
            // Auch offene nur mit Lebenszeichen der letzten Stunden: Eine Sitzung, die nie „fertig“ meldete, steht sonst ewig als laufend da.
            // Kurz (Startkontext): sechs Stunden, höchstens sechs; alle: 24 Stunden.
            val fenster = (if (alle) 24 else 6) * 3_600_000L
            return (liste.length() - 1 downTo 0).map { liste.getJSONObject(it) }
                .filter { jetzt - maxOf(it.optLong("zeit"), it.optLong("aktiv")) < fenster }
                .take(if (alle) 20 else 6)
                .map { e ->
                    val still = e.optString("stand") == "laeuft" && jetzt - maxOf(e.optLong("zeit"), e.optLong("aktiv")) >= 30 * 60_000L
                    "[" + e.optString("id") + "] Programmierauftrag " + e.optString("app") + ": " + standText(e.optString("stand")) +
                        (if (still) " (VERALTET: seit über einer halben Stunde weder Fortschritt noch Lebenszeichen; ob die Sitzung noch lebt, zeigt programmierauftraege)" else "") + " · zuletzt " +
                        ZEIT.format(Instant.ofEpochMilli(e.optLong("zeit")).atZone(ZoneId.systemDefault())) + ": " + e.optString("schritt").replace('\n', ' ').take(200) +
                        (e.optJSONObject("offeneFrage")?.optString("frage_id")?.takeIf { it.isNotEmpty() }?.let { " · frage_id $it (Antwort mit programmier_antwort)" } ?: "") +
                        (e.optJSONArray("nachtraege")?.let { l -> (0 until l.length()).count { l.optJSONObject(it)?.optString("stand") in listOf("angenommen", "zugestellt", "fehler", GEHALTEN) } }
                            ?.takeIf { it > 0 }?.let { " · $it Nachtrag/Nachträge noch nicht bearbeitet" } ?: "")
                }
        }

        /**
         * Für einen laufenden PC-Auftrag: letzter echter Fortschritt (zeit), letztes Lebenszeichen (aktiv) und, frisch vom Server
         * ([sitzungen]), ob die Sitzung noch lebt (ihr Warter fragt alle 25 s ab). Schweigen allein heißt weder Stillstand noch
         * abgelaufene Anmeldung: Eine lebende Sitzung kann lange an einem Schritt arbeiten.
         */
        private fun lebenszeichen(e: JSONObject, sitzungen: JSONObject?, jetzt: Long): String {
            if (e.optString("stand") !in listOf("laeuft", "frage") + GESPERRT) return ""
            val fortschritt = (jetzt - e.optLong("zeit")) / 60_000
            val puls = (jetzt - maxOf(e.optLong("zeit"), e.optLong("aktiv"))) / 60_000
            val teile = mutableListOf("letzter Fortschritt vor $fortschritt min", "letztes Lebenszeichen vor $puls min")
            val s = sitzungen?.optJSONObject(e.optString("id").uppercase(Locale.ROOT))
            if (e.optString("ziel") == ZIEL_PC) teile += when {
                sitzungen == null -> "ob die Sitzung lebt, ist gerade nicht prüfbar (Jarvis-Server nicht erreichbar)"
                s == null -> "der Jarvis-Server kennt seit seinem letzten Neustart kein Lebenszeichen dieser Sitzung (vermutlich beendet)"
                s.optBoolean("lebt") || (!s.isNull("kontakt_vor_s") && s.optInt("kontakt_vor_s") < 120) -> "die Sitzung lebt (frisch vom Server geprüft)"
                else -> "die Sitzung meldet sich seit " + (if (s.isNull("warter_vor_s")) "dem Serverstart" else "${s.optInt("warter_vor_s") / 60} min") +
                    " nicht mehr beim Server: beendet, Rechner im Ruhezustand oder aus"
            }
            val veraltet = e.optString("stand") == "laeuft" && fortschritt >= 30
            return (if (veraltet) "\n  VERALTET: seit $fortschritt min keine Fortschrittsmeldung; " else "\n  Lebenszeichen: ") + teile.joinToString(", ") + "."
        }

        fun uebersicht(context: Context, anzahl: Int, sitzungen: JSONObject? = null): String {
            val liste = lies(context)
            if (liste.length() == 0) return "Es gibt noch keine Programmieraufträge."
            val jetzt = System.currentTimeMillis()
            return buildString {
                append("Programmieraufträge, neueste zuerst:\n")
                (liste.length() - 1 downTo maxOf(0, liste.length() - anzahl)).forEach { i ->
                    append("- ").append(eintragText(liste.getJSONObject(i), sitzungen, jetzt)).append('\n')
                }
            }.trim()
        }

        /** Ein Auftrag mit Stand, Schritt, Lebenszeichen, Kurzfassung, Rückfrage und Nachträgen (für programmierauftraege und vorgaenge lesen). */
        fun eintragText(e: JSONObject, sitzungen: JSONObject?, jetzt: Long): String = buildString {
                    val standText = standText(e.optString("stand"))
                    val minuten = (jetzt - e.optLong("zeit")) / 60_000
                    append("[auftrag_id ").append(e.optString("id")).append("] ").append(e.optString("app")).append(" (").append(e.optString("ziel"))
                        .append(", gestartet ").append(ZEIT.format(Instant.ofEpochMilli(e.optLong("start")).atZone(ZoneId.systemDefault())))
                        .append(if (e.optString("gespraech").isNotEmpty()) ", eigene Jarvis-Session" else "").append("): ")
                        .append(standText).append(". Zuletzt vor ").append(minuten).append(" Minuten: ").append(e.optString("schritt").take(600))
                    e.optString("link").takeIf { it.isNotEmpty() }?.let { append(" Link: ").append(it) }
                    append(lebenszeichen(e, sitzungen, jetzt))
                    e.optString("auftrag").takeIf { it.isNotEmpty() }?.let { append("\n  Ursprünglicher Auftrag (Kurzfassung): ").append(it.replace('\n', ' ').take(500)) }
                    e.optJSONObject("offeneFrage")?.let { f ->
                        append("\n  OFFENE RÜCKFRAGE (frage_id ").append(f.optString("frage_id")).append(", Antwort mit programmier_antwort): ").append(frageText(f))
                    }
                    e.optJSONArray("nachtraege")?.takeIf { it.length() > 0 }?.let { l ->
                        append("\n  Nachträge: ").append((0 until l.length()).mapNotNull { l.optJSONObject(it) }.joinToString("; ") { n ->
                            // Für Frank unterscheidbar: eingereiht, vom Programmierer empfangen, bearbeitet oder nicht zustellbar (mit Grund).
                            val stand = when (n.optString("stand")) {
                                "angenommen" -> "eingereiht, vom Programmierer noch nicht empfangen"
                                "zugestellt" -> "vom Programmierer empfangen, in Bearbeitung"
                                "bearbeitet" -> "empfangen und bearbeitet"
                                "fehler" -> "noch nicht beim Server, Jarvis schickt ihn nach"
                                GEHALTEN -> "wartet auf die Antwort zur offenen Rückfrage, Jarvis stellt ihn danach von selbst zu"
                                ZURUECKGEZOGEN -> "zurückgezogen, er war die Antwort auf die Rückfrage"
                                "nicht_zustellbar" -> "nicht zustellbar" + n.optString("grund").takeIf { it.isNotEmpty() }?.let { ": $it" }.orEmpty()
                                else -> n.optString("stand")
                            }
                            n.optString("id") + " " + stand + " („" + n.optString("text").replace('\n', ' ').take(80) + "“)"
                        })
                    }
                    append("\n  Nachträge möglich: ").append(
                        if (inDerCloud(e.optString("ziel")) && e.optString("stand") in listOf("fertig", "fehler")) "nein, die Cloud-Sitzung ist beendet"
                        else "ja (programmier_nachtrag, mit dieser auftrag_id)")
        }
    }

    /** Ergebnis eines Starts: Link zur laufenden Sitzung (leer, wenn das Ziel keinen liefert) und ein Satz für Frank. */
    data class Start(val link: String, val hinweis: String)

    /** Das Ziel ist gerade nicht erreichbar; es wurde nichts gestartet. */
    class NichtDa(grund: String) : Exception(grund)

    /** Der PC hat den Auftrag abgeholt, den Start aber noch nicht bestätigt: läuft vermutlich, nicht neu starten. */
    class Unbestaetigt(val rechner: String) : Exception("Start auf $rechner noch unbestätigt")

    /** Wohin ein Programmierauftrag gehen kann. */
    interface ProgrammierZiel {
        val name: String
        fun bereit(): Boolean
        /** Ein Satz, was fehlt, solange das Ziel nicht bereit ist. */
        fun fehlt(): String
        /** [modell]: [MODELL_OPUS] oder [MODELL_SOL]; die Cloud kennt nur Opus. */
        suspend fun starte(app: String, auftrag: String, review: Boolean, nummer: String, modell: String = MODELL_OPUS): Start
    }

    /**
     * Franks PC über den Jarvis-Relay: Die PC-Brücke holt den Auftrag ab und öffnet eine Claude-Code-Sitzung mit Remote
     * Control (in der Claude-App unter Code zu sehen). 409 vom Relay = Brücke fragt gerade nicht ab, der PC ist aus.
     */
    private inner class PcBruecke : ProgrammierZiel {
        override val name = ZIEL_PC
        override fun bereit() = e.serverToken.isNotBlank()
        override fun fehlt() = "Jarvis ist nicht mit seinem Server verbunden."

        override suspend fun starte(app: String, auftrag: String, review: Boolean, nummer: String, modell: String): Start = withContext(Dispatchers.IO) {
            val sol = modell == MODELL_SOL
            // Womit Sol läuft (Codex CLI oder OpenCode CLI); steht im Kontext von starteErstes.
            val openCode = sol && kotlinx.coroutines.currentCoroutineContext()[CliWahl]?.cli == CLI_OPENCODE
            // Franks Zielangabe (automatisch, pc, server, mac, windows, power); daraus reihenfolge für neue und vorrang/server für alte Relays.
            val gewaehlt = kotlinx.coroutines.currentCoroutineContext()[ServerWahl]?.ziel
            val rumpf = JSONObject().put("app", app).put("auftrag", auftrag.take(HOECHSTENS)).put("review", review).put("nummer", nummer).put("modell", modell)
                .put("vorrang", vorrangFuer(gewaehlt)).put("server", serverFuer(gewaehlt)).put("reihenfolge", reihenfolgeFuer(gewaehlt))
                .put("cli", if (openCode) CLI_OPENCODE else CLI_CODEX)
            // Frei gewähltes Modell: genau Franks geprüfte Wahl (nur Brücken, die sie kennen, starten sie, siehe Relay).
            val frei = if (modell == MODELL_KATALOG) kotlinx.coroutines.currentCoroutineContext()[KatalogStart]?.wahl else null
            if (modell == MODELL_KATALOG && frei == null) throw IllegalStateException("Die Modellwahl fehlt.")
            frei?.let { w ->
                rumpf.put("slug", w.modell.slug).put("anbieter", w.modell.anbieter).put("name", w.modell.name)
                    // Leer machten die Rechner daraus Effort High; „none“ setzt bei OpenCode keine Stufe, Codex, Kimi und Antigravity lassen es weg.
                    .put("effort", w.effort.ifEmpty { if (w.cli == CLI_CLAUDE) "" else "none" })
                    .put("profil", w.profil).put("modus", w.modus).put("cli", w.cli)
            }
            // CLIs ohne Rückfrageweg (Codex, Kimi, Antigravity): Review-Umfang und Tablet-Wahl aus der Vorabfrage (Franks Wunsch vom 04.12.2026).
            val abschluss = kotlinx.coroutines.currentCoroutineContext()[AbschlussWahl]
            if (review) (abschluss?.umfang?.takeIf { it.isNotEmpty() } ?: kotlinx.coroutines.currentCoroutineContext()[KatalogStart]?.umfang?.takeIf { it.isNotEmpty() })
                ?.let { rumpf.put("review_umfang", it) }
            abschluss?.tablet?.let { rumpf.put("tablet", it) }
            kotlinx.coroutines.currentCoroutineContext()[HochgeladeneAnhaenge]?.liste?.takeIf { it.length() > 0 }?.let { rumpf.put("anhaenge", it) }
            // Ausdrücklich genau ein Rechner: kein Ersatz, und die Meldung nennt ihn. Geprüft schon in starteErstes (vor dem Hochladen), hier aus dem Zwischenspeicher.
            val einzel = gewaehlt?.takeIf { it in EINZELRECHNER }?.let { de.frank.jarvis.data.RECHNER_NAMEN[it] ?: it }
            if (einzel != null) einzelzielFehlt()?.let { throw IllegalStateException(it) }
            val anfrage = Request.Builder().url("https://${e.serverHost}/geraet/pc-auftrag").header("X-Jarvis-Token", e.serverToken).header(de.frank.jarvis.data.Geraet.KOPFZEILE, de.frank.jarvis.data.Geraet.kennung)
                .post(rumpf.toString().toRequestBody("application/json".toMediaType())).build()
            val (code, roh) = try {
                HTTP.newCall(anfrage).execute().use { it.code to it.body?.string().orEmpty() }
            } catch (fehler: java.net.UnknownHostException) {
                // Kein Netz zum Server: Der Auftrag kam nirgends an, also darf die Cloud übernehmen.
                throw NichtDa("Der Jarvis-Server war nicht erreichbar, deshalb die Cloud.")
            } catch (fehler: java.net.ConnectException) {
                throw NichtDa("Der Jarvis-Server war nicht erreichbar, deshalb die Cloud.")
            }
            val antwort = runCatching { JSONObject(roh) }.getOrDefault(JSONObject())
            val nurServer = gewaehlt == "server"
            // Abgeholt, aber die Startbestätigung kam nicht in der Frist des Relays (Brücke langsam, am 24.10.2026 51 s): läuft
            // vermutlich. Nie „nicht gestartet“ und nie die Cloud; die späte Quittung reicht der Relay als Meldung nach.
            if (code in 200..299 && antwort.optBoolean("unbestaetigt")) throw Unbestaetigt(antwort.optString("rechner").ifEmpty { "dem PC" })
            when {
                // Ausdrücklich „auf dem Server“: kein Ersatz, und die Meldung nennt den Server.
                nurServer && code == 409 -> throw IllegalStateException("Der Hostinger-Server nimmt gerade nicht an (aus oder ausgelastet). Der Auftrag ist nicht gestartet.")
                nurServer && code == 504 -> throw IllegalStateException("Der Hostinger-Server hat den Auftrag nicht abgeholt, er ist nicht gestartet.")
                nurServer && code in 200..299 && !antwort.optBoolean("ok") -> throw IllegalStateException(antwort.optString("text").take(300).ifEmpty { "Der Hostinger-Server konnte die Sitzung nicht starten." })
                einzel != null && code == 409 -> throw IllegalStateException("Der $einzel nimmt gerade nicht an (aus, im Standby, belegt, seine Brücke läuft nicht oder sie kann dieses Modell nicht). Der Auftrag ist nicht gestartet.")
                einzel != null && code == 504 -> throw IllegalStateException("Der $einzel hat den Auftrag nicht abgeholt, er ist nicht gestartet.")
                // Frei gewählte Modelle starten nur Mac, Windows-PC, Power-PC oder Server: kein Ersatz in der Cloud.
                frei != null && code == 409 -> throw IllegalStateException("Weder Mac noch Windows-PC noch Power-PC noch Hostinger-Server nimmt gerade an; ein frei gewähltes Modell (${frei.modell.name}) startet nur dort. " +
                    "Bitte die Jarvis-Brücke prüfen, oder ohne Modellangabe mit Opus 5.6 bzw. Sol 6.2 starten.")
                frei != null && code == 504 -> throw IllegalStateException("${antwort.optString("rechner").ifEmpty { "Der Rechner" }} hat den Auftrag nicht abgeholt, er ist nicht gestartet.")
                frei != null && code in 200..299 && !antwort.optBoolean("ok") -> throw IllegalStateException(antwort.optString("text").take(300).ifEmpty { "Der Rechner konnte die Sitzung nicht starten." })
                // OpenCode gibt es nur am Windows-PC: kein Ersatz in Codex Cloud.
                openCode && code == 409 -> throw IllegalStateException("Kein Rechner mit OpenCode CLI (Windows-PC, Power-PC, Mac) und nicht der Hostinger-Server nimmt gerade an. Mit Codex CLI ginge Sol 6.2 in Codex Cloud.")
                // Sol nie still als Opus in die Claude-Code-Routine: Ist der Windows-PC aus, übernimmt Codex Cloud (nächstes Ziel).
                sol && code == 409 -> throw NichtDa("Weder der Windows-PC noch ein Sol-fähiger Power-PC oder Mac noch der Hostinger-Server nimmt gerade an, deshalb Sol 6.2 in Codex Cloud.")
                // 504 heißt seit Relay-Stand 24.10.2026: nicht abgeholt, also sicher nicht gestartet (und startet auch nicht mehr).
                sol && code == 504 -> throw IllegalStateException("Der Rechner hat den Sol-Auftrag nicht abgeholt, er ist nicht gestartet. Bitte dort nachsehen; mit ziel=cloud ginge Sol in Codex Cloud.")
                // Der Server lehnt ab (etwa nicht angemeldet), und kein Rechner übernimmt: sicher nicht gestartet, Codex Cloud darf ran.
                sol && !openCode && code in 200..299 && !antwort.optBoolean("ok") && antwort.optBoolean("server") -> throw NichtDa("${antwort.optString("text").take(160)} Deshalb Sol 6.2 in Codex Cloud.")
                sol && code in 200..299 && !antwort.optBoolean("ok") -> throw IllegalStateException(antwort.optString("text").take(300).ifEmpty { "Der Rechner konnte die Sol-Sitzung nicht starten." })
                code == 409 -> throw NichtDa("Der PC ist nicht an, deshalb die Cloud.")
                code == 504 -> throw IllegalStateException("Der PC hat den Auftrag nicht abgeholt, er ist nicht gestartet. Bitte am PC nachsehen; mit ziel=cloud geht der Auftrag in die Cloud.")
                code !in 200..299 -> throw IllegalStateException("HTTP $code vom Jarvis-Server")
                // Nicht angemeldet: kein Start und bewusst keine Cloud (Frank soll sich anmelden, nicht unbemerkt woanders landen).
                antwort.optBoolean("anmeldung_fehlt") -> {
                    val text = antwort.optString("text").take(300).ifEmpty { "Claude Code auf dem Rechner ist nicht angemeldet. Claude Code dort öffnen und /login ausführen." }
                    benachrichtige(JSONObject().put("id", nummer).put("app", app).put("stand", STAND_ANMELDUNG).put("ziel", ZIEL_PC).put("schritt", "🔐 Nicht gestartet: $text"))
                    throw IllegalStateException("Nicht angemeldet: $text Der Auftrag ist NICHT gestartet und geht ohne Franks ausdrücklichen Wunsch auch nicht in die Cloud (mit ziel=cloud ginge er dorthin).")
                }
                // Genau dieser Rechner verlangt: kein Ersatz in der Cloud, der Grund kommt von der Brücke.
                einzel != null && !antwort.optBoolean("ok") -> throw IllegalStateException("Der $einzel konnte die Sitzung nicht starten" +
                    (antwort.optString("text").take(300).takeIf { it.isNotBlank() }?.let { ": $it" } ?: ".") + " Der Auftrag ist nicht gestartet und geht ohne Franks ausdrücklichen Wunsch auch nicht in die Cloud.")
                // Sicher nicht gestartet (die Brücke hat es gemeldet): Dann übernimmt die Cloud, ohne doppelte Sitzung.
                !antwort.optBoolean("ok") -> throw NichtDa("Der PC konnte die Sitzung nicht starten (${antwort.optString("text").take(160)}), deshalb die Cloud.")
            }
            val rechner = antwort.optString("rechner").ifEmpty { "dem PC" }
            // Auf dem Server gibt es die Sitzung in der Server-Konsole; sie meldet Schritte und Rückfragen wie am Rechner.
            if (antwort.optBoolean("server")) Start("", "Der Auftrag für $app läuft auf dem Hostinger-Server" + (frei?.let { " (${it.beschreibung()})" } ?: if (sol) " (Sol 6.2, ${if (openCode) "OpenCode" else "Codex CLI"})" else "") +
                ". Zu sehen ist die Sitzung in der Server-Konsole über das Fernwartungssymbol. Android-Apps kommen über den Tunnel aufs Handy und über den Cloud-Bau in UpdateStation; Mac- und Windows-Apps kann der Server nur bearbeiten und pushen.")
            else if (frei != null) Start("", "Die Sitzung „Jarvis: $app (${frei.modell.name}${if (frei.cli == CLI_CLAUDE) "" else ", ${frei.cli}"})“ läuft auf $rechner: " +
                "${frei.beschreibung()}. " + when (frei.cli) {
                    CLI_CLAUDE -> "Sie ist in der Claude-App unter Code zu sehen; Schritte und Rückfragen laufen über Jarvis."
                    CLI_OPENCODE -> "Schritte, Rückfragen und Nachträge laufen wie bei Claude Code über Jarvis."
                    CLI_CODEX -> "Sie meldet ihre Schritte selbst; Nachträge kommen über Jarvis hinein, Rückfragen gehen dort nicht."
                    else -> "Sie meldet ihre Schritte selbst; Rückfragen und Nachträge gehen dort nicht."
                })
            else if (openCode) Start("", "Die Sitzung „Jarvis: $app (Sol 6.2, OpenCode)“ läuft auf $rechner im OpenCode CLI mit Sol 6.2 (Minimalprofil, Schnellmodus, Effort High). " +
                "Schritte, Rückfragen und Nachträge laufen wie bei Claude Code über Jarvis; meist kommt die App danach per WLAN aufs Handy.")
            else if (sol) Start("", "Die Sitzung „Jarvis: $app (Sol 6.2)“ läuft auf $rechner im Codex CLI mit Sol 6.2 (Minimalprofil, Schnellmodus, Effort High). " +
                "Sie meldet ihre Schritte selbst; Nachträge kommen über Jarvis hinein, Rückfragen gehen dort nicht.")
            else Start("", "Die Sitzung „Jarvis: $app“ läuft auf $rechner und ist in der Claude-App unter Code zu sehen. " +
                "Meist dauert es wenige Minuten, dann wird die App per WLAN installiert.")
        }
    }

    /**
     * Claude-Code-Routine mit API-Trigger (Doku: platform.claude.com/docs/en/api/claude-code/routines-fire). Der Text
     * kommt in der Sitzung als `<routine-fire-payload>` an; der gespeicherte Prompt der Routine sagt, was damit zu tun ist.
     * Kein automatischer Neuversuch: Jeder erfolgreiche Aufruf legt eine neue Sitzung an.
     */
    private inner class CloudRoutine : ProgrammierZiel {
        override val name = ZIEL_CLOUD
        override fun bereit() = e.routineUrl.startsWith("https://") && e.routineToken.isNotBlank()
        override fun fehlt() = "Die Claude-Code-Routine ist in Jarvis nicht eingerichtet: Auslöse-Adresse und Token unter Einstellungen → Konten → Programmieren in der Cloud eintragen."

        override suspend fun starte(app: String, auftrag: String, review: Boolean, nummer: String, modell: String): Start = withContext(Dispatchers.IO) {
            val text = buildString {
                append("APP: ").append(app).append('\n')
                append("CODEX-REVIEW: ").append(if (review) "ja" else "nein").append('\n')
                // Vor dem Auftrag: take() kürzt von hinten, die Anhänge dürfen dabei nie wegfallen.
                append(cloudAnhangText(kotlinx.coroutines.currentCoroutineContext()[HochgeladeneAnhaenge]?.liste ?: JSONArray()).trimStart()).append('\n')
                append("AUFTRAG:\n").append(auftrag)
            }.take(HOECHSTENS)
            val anfrage = Request.Builder().url(e.routineUrl)
                .header("Authorization", "Bearer ${e.routineToken}")
                .header("anthropic-version", "2023-06-01")
                .header("anthropic-beta", "experimental-cc-routine-2026-04-01")
                .post(JSONObject().put("text", text).toString().toRequestBody("application/json".toMediaType()))
                .build()
            HTTP.newCall(anfrage).execute().use { antwort ->
                val roh = antwort.body?.string().orEmpty()
                if (!antwort.isSuccessful) throw IllegalStateException(when (antwort.code) {
                    401, 403 -> "Claude lehnt den Token ab (HTTP ${antwort.code}). Bitte auf claude.ai/code/routines einen neuen Token erzeugen und in Jarvis eintragen."
                    404 -> "Die Routine gibt es unter dieser Adresse nicht (HTTP 404)."
                    429 -> "Zu viele Aufträge in kurzer Zeit (HTTP 429). Bitte später noch einmal."
                    else -> "HTTP ${antwort.code}: ${roh.take(200)}"
                })
                // Die API liefert den Link mit der internen id (…/code/cse_…); Claude-App und Web öffnen die Sitzung nur als
                // …/code/session_… (gleiche Nummer, anderer Vorsatz).
                val link = runCatching { JSONObject(roh).optString("claude_code_session_url") }.getOrDefault("").replace("/code/cse_", "/code/session_")
                Start(link,
                    "Meist dauert es zehn bis zwanzig Minuten, dann meldet UpdateStation die neue Version.")
            }
        }
    }

    /**
     * Sol 6.2 in Codex Cloud über Franks ChatGPT-Konto, wie in der Codex-App: Die Umgebung kommt aus `environment/config/list`
     * (Name wie das Repo, sonst die einzige bereite), dann `thread/start` mit gpt-6.2-sol und `turn/start` mit dem Auftrag.
     * Der Zug läuft in der Cloud weiter, wenn Jarvis die Verbindung schließt. Kein automatischer Neuversuch (jeder Start ist ein Thread).
     */
    private inner class CodexCloud : ProgrammierZiel {
        private val auth by lazy { de.frank.jarvis.auth.CodexAuthManager(app) }
        override val name = ZIEL_CODEX
        override fun bereit() = auth.isConnected
        override fun fehlt() = "Sol 6.2 geht ohne Windows-PC nur in Codex Cloud, und dafür muss Jarvis mit dem ChatGPT-Konto verbunden sein (Einstellungen → Konten)."

        override suspend fun starte(app: String, auftrag: String, review: Boolean, nummer: String, modell: String): Start {
            val repo = e.repoName.substringAfterLast('/')
            val text = buildString {
                append("APP: ").append(app).append('\n')
                append("CODEX-REVIEW: nein\n")
                append(cloudAnhangText(kotlinx.coroutines.currentCoroutineContext()[HochgeladeneAnhaenge]?.liste ?: JSONArray()).trimStart()).append('\n')
                append("AUFTRAG:\n").append(auftrag)
            }.take(HOECHSTENS)
            val thread = auth.codexCloudRpc { rpc ->
                val liste = rpc("environment/config/list", JSONObject()).optJSONArray("data") ?: JSONArray()
                val umgebungen = (0 until liste.length()).mapNotNull { liste.optJSONObject(it) }
                val umgebung = (umgebungen.firstOrNull { it.optString("name").equals(repo, ignoreCase = true) }
                    ?: umgebungen.singleOrNull { it.optString("status") == "ready" })?.optString("id").orEmpty()
                if (umgebung.isEmpty()) throw IllegalStateException("In Codex Cloud gibt es keine Umgebung „$repo“. Frank legt sie in der Codex-App unter Cloud → Umgebung erstellen an.")
                val start = rpc("thread/start", JSONObject()
                    .put("model", SOL_CLOUD_MODELL)
                    .put("approvalPolicy", "never")
                    .put("serviceName", "codex_cloud")
                    .put("environments", JSONArray().put(JSONObject().put("environmentConfigId", umgebung)))
                    .put("deferredEnvironment", true)
                    .put("config", JSONObject().put("model_reasoning_effort", "high")))
                val id = start.optJSONObject("thread")?.optString("id").orEmpty()
                if (id.isEmpty()) throw IllegalStateException("Codex Cloud hat keinen Thread angelegt.")
                rpc("turn/start", JSONObject().put("threadId", id)
                    .put("input", JSONArray().put(JSONObject().put("type", "text").put("text", text))))
                runCatching { rpc("thread/name/set", JSONObject().put("threadId", id).put("name", "Jarvis: $app")) }
                id
            }
            return Start("https://chatgpt.com/local/$thread",
                "Sol 6.2 arbeitet jetzt in Codex Cloud (Thread „Jarvis: $app“ in der Codex-App unter Cloud) und meldet seine Schritte selbst; " +
                    "Rückfragen gehen dort nicht. Meist dauert es zehn bis zwanzig Minuten, dann meldet UpdateStation die neue Version.")
        }
    }

    companion object {
        // Wie review_stufe in werkzeuge/pc-bruecke/jarvis_review_max.py.
        private const val R_ZAHL = "(?:50|100|35|fünfzig|hundert|fünfunddreißig)\\b"
        private const val R_STUFE = "(?:standard\\p{L}*|gründlich\\p{L}*|(?:sehr\\s+)?ausführlich\\p{L}*|max(?:imal\\p{L}*)?\\b|$R_ZAHL)"
        private const val R_WORT = "[\\p{L}\\d]+"
        private val R_ALS = Regex("($R_STUFE(?:\\s+review)?)\\s+als\\s+$R_STUFE")
        private val R_ABGELEHNT = Regex("\\b(?:kein\\p{L}*|nicht|ohne|statt|anstatt|weniger|kaum)\\s+(?:(?!sondern|aber|lieber|dann|nur)$R_WORT\\s+){0,3}?$R_STUFE" +
            "(?:\\s+(?:und|oder)\\s+(?:so\\s+|sehr\\s+)?$R_STUFE)*|$R_STUFE\\s+(?:reicht|genügt|langt)\\s+(?:$R_WORT\\s+)?nicht\\b")
        private val R_GENANNT = Regex("(\\bstandard)|(\\bgründlich)|(\\b(?:ausführlich\\p{L}*|max(?:imal(?:e[mnrs]?)?)?\\b)(?=[\\s.-]*(?:$|[,;.!?()]|bitte\\b|und\\b|aber\\b|(?:code[\\s-]*)?review)))" +
            "|\\bmax(?:imal)?\\s+($R_ZAHL)(?=\\s*(?:$|[,;.!?()]|befund|finding))|(?<!höchstens )\\b($R_ZAHL)(?=\\s+(?:befund|finding))" +
            "|^(?:ja|sondern|lieber|mit|nur|bis|die|[^\\p{L}\\d])*($R_ZAHL)[^\\p{L}\\d]*$")
        /** Nur daraus darf eine kurze Antwort bestehen: „Räum die App gründlich auf“ ist ein neuer Auftrag, „Modus gründlich“ keine Review-Wahl. */
        private val R_ERLAUBT = Regex("(?:ja|jo|jawohl|nein|nee|ne|kein\\p{L}*|nicht|ohne|statt|anstatt|weniger|kaum|sondern|aber|lieber|dann|nur|als|und|oder|bitte|danke|okay|ok|gerne?|klar|natürlich|" +
            "ich|wir|es|das|die|den|dem|der|eine?[mnrs]?|eins|will|möchte|nimm|nehmen|mach|machen|mal|doch|jetzt|mit|bis|zu|für|höchstens|so|sehr|ganz|allzu|besonders|wirklich|unbedingt|" +
            "reicht|genügt|langt|mir|code|reviews?|befund\\p{L}*|findings?|umfang|stufe|standard\\p{L}*|normal\\p{L}*|gründlich\\p{L}*|ausführlich\\p{L}*|max(?:imal\\p{L}*)?|\\d+|" +
            "fünfzig|hundert|fünfunddreißig|fünf|zehn|zwanzig|dreißig)")

        /** Franks Review-Wahl in [t] (klein geschrieben), sonst null: Abgelehnte Stufen fallen weg, dann zählt die zuerst genannte. */
        internal fun reviewWort(t: String): String? {
            if (Regex(R_WORT).findAll(t).any { !R_ERLAUBT.matches(it.value) }) return null
            if (Regex("\\b(?:nein|nee|ne)\\b").containsMatchIn(t)) return REVIEW_NEIN
            val ohneAls = R_ALS.replace(t, "$1")
            val rest = R_ABGELEHNT.replace(ohneAls, " ")
            R_GENANNT.find(rest)?.groupValues?.let { g ->
                return when {
                    g[1].isNotEmpty() -> REVIEW_STANDARD
                    g[2].isNotEmpty() -> REVIEW_GRUENDLICH
                    g[3].isNotEmpty() -> REVIEW_SEHR_AUSFUEHRLICH
                    else -> if ((g[4] + g[5] + g[6]).let { it == "35" || it.startsWith("fünfund") }) REVIEW_GRUENDLICH else REVIEW_SEHR_AUSFUEHRLICH
                }
            }
            // „Nicht maximal“ allein ist noch keine Wahl.
            if (rest != ohneAls) return null
            return when {
                Regex("\\b(?:kein|keins|keines|ohne)\\b").containsMatchIn(t) -> REVIEW_NEIN
                Regex("\\bja\\b").containsMatchIn(t) -> REVIEW_JA
                else -> null
            }
        }

        /** Ein Auftrag hat fertig oder Problem gemeldet: seine Nummer (die Einrichtung prüft danach frisch). */
        val beendet = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 16)

        /**
         * Läuft der Auftrag [id] noch (läuft, Rückfrage, unklar, gesperrt)? false, wenn er unbekannt ist, die Sitzungsprüfung ihn als beendet
         * sieht (abgestürzt, verwaist) oder er unklar oder gesperrt seit [OFFEN_HOECHSTENS_MS] kein Lebenszeichen gab: Sonst bliebe eine
         * Einrichtungszeile für immer auf „läuft“ gesperrt.
         */
        fun auftragOffen(context: Context, id: String): Boolean {
            val e = Auftragsbuch.finde(context.applicationContext, id) ?: return false
            if (e.optString("lage") == LAGE_BEENDET) return false
            val stand = e.optString("stand")
            if (stand !in listOf("laeuft", "frage", STAND_UNKLAR) + GESPERRT) return false
            return stand in listOf("laeuft", "frage") || System.currentTimeMillis() - maxOf(e.optLong("zeit"), e.optLong("aktiv")) < OFFEN_HOECHSTENS_MS
        }
        private const val OFFEN_HOECHSTENS_MS = 12 * 3_600_000L

        /** Stand eines übergebenen Auftrags für den Knopf unter Aktivität; [wiederholbar] = gescheitert, abgebrochen oder nie bestätigt. [meldung] = letzte
         * Fertig-Meldung, die „nicht behoben“ nennt; [warFertig] = schon einmal fertig gemeldet; [sicherNicht] = der Rechner hat den Start ausdrücklich verneint;
         * [zuletztFertig] = der letzte Abschluss war „fertig“, auch wenn die Session danach noch Zwischenschritte meldet; [nachtrag] = ein Nachtrag ist gerade in Arbeit. */
        data class UebergabeLage(val unbestaetigt: Boolean, val fertig: Boolean, val wiederholbar: Boolean, val gespraech: String, val meldung: String = "",
                                 val warFertig: Boolean = false, val sicherNicht: Boolean = false, val zuletztFertig: Boolean = false, val nachtrag: Boolean = false)

        /** null = Auftrag [id] steht nicht (mehr) im Auftragsbuch. */
        fun uebergabeLage(context: Context, id: String): UebergabeLage? {
            val e = Auftragsbuch.finde(context.applicationContext, id) ?: return null
            val stand = e.optString("stand")
            val wiederholbar = stand == "fehler" || (stand in listOf("laeuft", "frage", STAND_UNKLAR) + GESPERRT && !auftragOffen(context, id))
            return UebergabeLage(stand == STAND_UNKLAR, stand == "fertig", wiederholbar, e.optString("gespraech"), e.optString("nichtBehoben"), e.optBoolean("warFertig"),
                sicherNicht = stand == "fehler" && e.optString("schritt").startsWith("Doch nicht gestartet"),
                zuletztFertig = stand != "fehler" && e.optBoolean("zuletztFertig", e.optBoolean("warFertig")),
                nachtrag = !wiederholbar && stand != "fertig" && Auftragsbuch.nachtragOffen(e))
        }

        /** Die Session (Gespräch) des Auftrags [id] in Jarvis; null = keine. */
        fun auftragsGespraech(context: Context, id: String): String? =
            Auftragsbuch.finde(context.applicationContext, id)?.optString("gespraech")?.takeIf { it.isNotEmpty() }

        /** Der ganze Text zur gekürzten Aufgabe [angezeigt] einer Rückfrage; leer, wenn er nicht mehr vorliegt. Liest Dateien: nicht im Hauptfaden. */
        fun rueckfrageVolltext(context: Context, auftragId: String, angezeigt: String): String {
            val eintrag = Auftragsbuch.finde(context, auftragId)
            val auftrag = AuftragsVolltext.lesen(context, auftragId) ?: eintrag?.optString("auftrag").orEmpty()
            return RueckfrageAufgabe.vollZu(eintrag, auftrag, angezeigt)
        }

        // Gespräch mit dem Programmierer (programmierer_sprechen): Nachrichten tragen die Nummer „G…“, damit Hook und Cloud-Antwort
        // sie von Nachträgen unterscheiden. Wartende Fragen und offene Nachrichten gelten über alle Instanzen (App und Plugin).
        const val ART_FRAGE = "frage"
        const val ART_WUNSCH = "wunsch"
        const val ART_WARTEN = "warten"
        private const val NACHRICHT = "G"
        /** So lange wartet eine Frage auf die Antwort; darunter bleibt das Plugin-Zeitlimit (120 s) und das Live-Gespräch hängt nicht ewig. */
        private const val GESPRAECH_WARTEN_MS = 45_000L
        /** Stand eines Nachtrags, der auf das Ende einer Rückfrage wartet und noch nicht beim Server ist. */
        private const val GEHALTEN = "gehalten"
        private const val GEHALTEN_NACHLAUF_MS = 8_000L
        /** Ein vorgemerkter Nachtrag, der in Wahrheit die Antwort auf die Rückfrage war: wird nicht zugestellt. */
        private const val ZURUECKGEZOGEN = "zurueckgezogen"
        private val gespraechsAntworten = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<String>>()
        internal fun istNachricht(nachtragId: String) = nachtragId.startsWith(NACHRICHT)
        private const val FRAGE_KOPF = "FRAGE VON JARVIS"
        private const val WUNSCH_KOPF = "WUNSCH VON FRANK über Jarvis"
        /** Woher die Nachträge kamen, für die Zeile im Gespräch: „ vom Tablet“ / „ vom Handy“ (gleich auf beiden Geräten), sonst leer. */
        private fun vonGeraet(liste: List<JSONObject>): String = when (liste.map { it.optString("geraet") }.toSet().singleOrNull()) {
            "tablet" -> " vom Tablet"; "handy" -> " vom Handy"; else -> ""
        }

        /** Was Frank von einem Nachtrag sieht: bei Gesprächsnachrichten nur der erste Absatz (ohne die Anleitung an die Sitzung). */
        private fun anzeige(n: JSONObject) = n.optString("text").let { if (istNachricht(n.optString("id"))) it.substringBefore("\n\n") else it }
        private val ANTWORT_VORSPANN = Regex("^(?:💬\\s*)?Antwort auf (G[A-Z0-9]{5})\\s*:", RegexOption.IGNORE_CASE)

        /** Der jüngste über Jarvis gestartete Auftrag eines Gesprächs (für den Spiegel), null = keiner. */
        fun auftragImGespraech(context: Context, gespraech: String): String? =
            Auftragsbuch.alleImGespraech(context.applicationContext, gespraech).lastOrNull()?.optString("id")?.takeIf { it.isNotEmpty() }

        /** Frank löscht eine Session: auf dem anderen Gerät ebenso (Sitzungen vom PC entfernt jedes Gerät über den Server selbst). */
        fun spiegelLoeschen(context: Context, gespraech: String) {
            val app = context.applicationContext
            // Auch eine übernommene ältere Session ohne Eintrag im Auftragsbuch; eine am PC gestartete entfernt jedes Gerät selbst.
            val roh = Gespraeche.roh(app, gespraech)
            val programmierung = roh != null && Gespraeche.istProgrammierung(roh) && !ProgrammierChat.istLokal(roh.optString("titel"))
            if (Auftragsbuch.alleImGespraech(app, gespraech).none { !it.optBoolean("lokal") } && !programmierung) return
            ProgrammierSpiegel.alsGeloeschtMerken(app, gespraech)
            ProgrammierSpiegel.senden(app, JSONObject().put("art", "weg").put("auftrag_id", auftragImGespraech(app, gespraech).orEmpty()).put("gespraech", gespraech))
        }

        /** Gespräche, denen das Auftragsbuch einen Programmierauftrag zuordnet (für den Reiter „Programmierung“). */
        fun gespraecheMitAuftrag(context: Context): Map<String, Long> = Auftragsbuch.gespraechStarts(context.applicationContext)

        /** Offene Rückfragen aller Sessions (Gespräch, frage_id), die älteste zuerst: die Reihe der Vollbilder. */
        fun offeneRueckfragen(context: Context): List<Pair<String, String>> = Auftragsbuch.offeneRueckfragen(context.applicationContext)

        private val lokalSperre = Any()
        private const val LOKAL_DATEI = "programmieren"
        private const val LOKAL_ENTFERNT = "lokal_entfernt_liste"

        /** In Jarvis entfernte Sitzungen vom PC (Nummern, älteste zuerst): Ihre Meldungen legen nie wieder einen Eintrag an. */
        private fun entfernteLokale(context: Context): List<String> = runCatching {
            val l = JSONArray(context.getSharedPreferences(LOKAL_DATEI, Context.MODE_PRIVATE).getString(LOKAL_ENTFERNT, "[]"))
            (0 until l.length()).map { l.optString(it) }
        }.getOrDefault(emptyList())

        /** Gespräche, deren Sitzung am PC gestartet wurde (für Lila und Kennzeichen in der Leiste, auch nach dem Umbenennen). */
        fun lokaleGespraeche(context: Context): Set<String> = Auftragsbuch.lokaleGespraeche(context.applicationContext)

        /**
         * Frank löscht ein Gespräch (langes Drücken, „Löschen“): Gehört eine am PC direkt gestartete Sitzung dazu, vergisst Jarvis sie
         * dauerhaft, auch während sie noch läuft, und sagt es dem Relay; ihr Hook schweigt danach. Die Sitzung am Rechner läuft
         * unberührt weiter und bleibt dort offen. Über Jarvis gestartete Aufträge bleiben, wie sie sind.
         */
        fun lokaleEntfernen(context: Context, gespraech: String) {
            val app = context.applicationContext
            val ids = Auftragsbuch.alleImGespraech(app, gespraech).filter { it.optBoolean("lokal") }.map { it.optString("id").uppercase() }
            if (ids.isEmpty()) return
            // Unter derselben Sperre wie lokaleSitzung: Eine gleichzeitige Meldung legt die Sitzung sonst gleich wieder an.
            synchronized(lokalSperre) {
                val liste = (entfernteLokale(app).filter { it !in ids } + ids).takeLast(300)
                app.getSharedPreferences(LOKAL_DATEI, Context.MODE_PRIVATE).edit().putString(LOKAL_ENTFERNT, JSONArray(liste).toString()).commit()
                ids.forEach { Auftragsbuch.vergiss(app, it) }
            }
            Logbuch.system("Lokale Sitzung entfernt", ids.joinToString(", ") + " (nur in Jarvis, am PC läuft sie weiter)")
            ids.forEach { lokalEntfernenSenden(app, it) }
        }

        /** Sagt dem Relay, dass Frank die Sitzung [id] in Jarvis entfernt hat (im Hintergrund; ein Fehlschlag wird beim nächsten Lebenszeichen wiederholt). */
        internal fun lokalEntfernenSenden(context: Context, id: String) {
            val e = Einstellungen.get(context.applicationContext)
            if (e.serverHost.isBlank() || e.serverToken.isBlank()) return
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                runCatching {
                    val anfrage = Request.Builder().url("https://${e.serverHost}/geraet/lokal-entfernen").header("X-Jarvis-Token", e.serverToken).header(de.frank.jarvis.data.Geraet.KOPFZEILE, de.frank.jarvis.data.Geraet.kennung)
                        .post(JSONObject().put("auftrag_id", id).toString().toRequestBody("application/json".toMediaType())).build()
                    HTTP.newCall(anfrage).execute().use { if (!it.isSuccessful) throw IllegalStateException("HTTP ${it.code}") }
                }.onFailure { Logbuch.system("Entfernen nicht beim Server", "$id: ${it.message ?: it.javaClass.simpleName}") }
            }
        }

        /** Fertig gemeldete Aufträge an eine App (nur Zusatzinfo: fertig gemeldet ist noch nicht installiert). */
        fun fertigeAuftraege(context: Context, app: String, seit: Long): List<String> = Auftragsbuch.fertige(context.applicationContext, app, seit)

        /**
         * Wie die Sitzung ihr Ende meldet: Jarvis liest diese Meldung nach einem im Sprachgespräch gestellten Auftrag kurz vor
         * ([ProgrammierAbschluss.vorlesetext]); die Statusangaben am Schluss liest es aus, nicht vor.
         */
        const val ABSCHLUSS_MELDUNG = "Die Fertig-Meldung: ein bis drei kurze, gut vorlesbare Sätze ohne Markdown, was jetzt neu ist, wie es funktioniert " +
            "und welche Version, danach genau „Committet: ja/nein · Gepusht: ja/nein · Installiert: ja (WLAN/Tunnel/Kabel)/nein · APK-Update: ja/nein“ " +
            "(fehlgeschlagen statt ja/nein, wenn es scheiterte; nur was wirklich gelaufen ist)."

        /**
         * Wie der Auftrag selbst aussieht (Beschreibung des Felds „auftrag“, für Jarvis' Modelle und ChatGPT über das Plugin).
         * Die „ ; “-Bündelung muss bei jeder künftigen Änderung erhalten bleiben (DiktatTrenner.auftrag).
         */
        const val AUFTRAGS_REGELN = "Der Auftrag, so kurz wie möglich, so vollständig wie nötig: Ziel und gewünschtes Ergebnis; Franks Beobachtungen, " +
            "Anforderungen und bestätigte Entscheidungen vollständig; woran man erkennt, dass es fertig ist. Will Frank erkennbar ein bestehendes Verhalten " +
            "unbedingt behalten, nenne es knapp und konkret als Schutzanforderung („Unverändert lassen: …“). Keine Lösungswege, Umsetzungsschritte oder " +
            "Dateipfade vorgeben, keine Wiederholungen, keine verworfenen Ideen. Vermutete Ursachen nur, wenn sie wirklich helfen, und als „Vermutung:“ markiert. " +
            "Mehrere Aufgaben durch „ ; “ getrennt (siehe Beschreibung)."

        /**
         * App-Feld eines Auftrags, in dem Frank keine App genannt hat. Nur Jarvis fragt dann nicht nach; der Programmierer bekommt
         * „APP: ohne App“ und klärt die App nach seinem Ablauf selbst, bei Bedarf per Rückfrage.
         */
        const val APP_OHNE = "ohne App"
        /** Zusatz der Auswahlkarten, wenn der Rechner schon feststeht. */
        private fun aufRechner(ziel: String) = de.frank.jarvis.data.RECHNER_NAMEN[ziel]?.let { " ($it)" }.orEmpty()
        private fun fuer(app: String) = if (app == APP_OHNE) "" else " für $app"

        /** So lang darf der ganze Text an ein Programmier-Ziel höchstens werden. */
        const val HOECHSTENS = 60_000

        /** Die Namen der Ziele, so stehen sie im Auftragsbuch (Feld „ziel“). */
        const val ZIEL_PC = "Claude Code auf deinem PC"
        const val ZIEL_CLOUD = "Claude Code in der Cloud"
        const val ZIEL_CODEX = "Sol 6.2 in Codex Cloud"
        /** So hieß das Ziel bis 18.11.2026; ältere Einträge im Auftragsbuch tragen es noch. */
        const val ZIEL_CODEX_ALT = "Sol 6.1 in Codex Cloud"
        /** Modell der Codex-Cloud-Threads (wie Sol am Windows-PC). */
        private const val SOL_CLOUD_MODELL = "gpt-6.2-sol"

        /** Läuft der Auftrag in einer Cloud-Sitzung (Claude Code oder Codex)? Sie meldet selbst, Nachträge reisen mit der Antwort. */
        fun inDerCloud(ziel: String) = ziel == ZIEL_CLOUD || ziel == ZIEL_CODEX || ziel == ZIEL_CODEX_ALT

        /** Modellwahl beim Start am Rechner: Claude Opus 5.6 (wie bisher) oder Sol 6.2 im Codex CLI. */
        const val MODELL_OPUS = ProgrammiererVorlage.MODELL_OPUS
        const val MODELL_SOL = ProgrammiererVorlage.MODELL_SOL

        /** Womit Sol 6.2 am Windows-PC läuft (Franks Wahl per Knopf): Codex CLI (wie bisher) oder OpenCode CLI. */
        const val CLI_CODEX = "codex"
        const val CLI_OPENCODE = "opencode"
        const val CLI_CLAUDE = "claude"
        const val CLI_KIMI = "kimi"
        const val CLI_ANTIGRAVITY = "antigravity"
        /** Ein frei gewähltes Modell aus dem OpenLauncher-Angebot (Relay und Mac-Brücke kennen es unter diesem Namen). */
        const val MODELL_KATALOG = "katalog"
        /** Antworten auf die Review-Frage vor einem Codex-Auftrag. */
        const val REVIEW_JA = "ja"
        const val REVIEW_NEIN = "nein"
        /** Umfang des Reviews im Antigravity CLI. */
        const val REVIEW_STANDARD = "standard"
        const val REVIEW_GRUENDLICH = "gruendlich"
        const val REVIEW_SEHR_AUSFUEHRLICH = "sehr_ausfuehrlich"
        /** Was eine Auswahlkarte gerade fragt. */
        private const val STUFE_MODELL = "modell"
        private const val STUFE_CLI = "cli"
        private const val STUFE_REVIEW = "review"
        private const val STUFE_REVIEW_UMFANG = "review_umfang"
        private const val STUFE_TABLET = "tablet"
        /** Franks ausdrücklicher Wunsch, die App auch aufs Tablet zu installieren (nicht bloß „Tablet“ im Auftrag). */
        private val TABLET_JA = Regex("(?i)\\b(?:aufs|auf\\s+(?:das|dem))\\s+tablett?\\b|\\btablett?\\w*\\s+(?:\\w+\\s+){0,2}installier")
        private val TABLET_NEIN = Regex("(?i)\\b(?:nicht|kein\\w*|ohne|nur)\\s+(?:\\w+\\s+){0,2}tablett?\\b")

        /** Trägt ein frei gewähltes Modell (Effort, Profil, Modus, CLI) und den Review-Umfang (Antigravity) bis PcBruecke.starte. */
        private class KatalogStart(val wahl: OpenLauncherKatalog.Wahl, val umfang: String = "") : kotlin.coroutines.AbstractCoroutineContextElement(KatalogStart) {
            companion object Key : kotlin.coroutines.CoroutineContext.Key<KatalogStart>
        }

        /** Vorabfrage für CLIs ohne Rückfrageweg: Review-Umfang und Tablet (null = nicht gefragt, etwa bei anderen Apps). */
        private class AbschlussWahl(val umfang: String, val tablet: Boolean?) : kotlin.coroutines.AbstractCoroutineContextElement(AbschlussWahl) {
            companion object Key : kotlin.coroutines.CoroutineContext.Key<AbschlussWahl>
        }

        /** Die Tablet-Frage gibt es nur für die App Jarvis (die anderen Apps kommen immer auf beide Geräte). */
        internal fun istJarvis(app: String) = app.trim().split(Regex("[\\s(/]")).firstOrNull().equals("Jarvis", ignoreCase = true)

        /** Rechner, die Frank als genaues Ziel nennen kann (ziel=mac, windows, power): nur dieser, kein Ersatz. */
        private val EINZELRECHNER = setOf("mac", "windows", "power")
        /** Nennt Frank selbst einen Rechner oder die Cloud? */
        private val RECHNER_GENANNT = Regex("(?i)\\b(mac|macbook|windows|laptop|power|server|hostinger|konsole|cloud|rechner|pc)\\b")
        /** Relay-Platz → Kennung in den Einstellungen (alte Relays melden nur den Platz als rang). */
        private val KENNUNG_VON_PLATZ = mapOf("haupt" to "windows", "ersatz" to "mac", "power" to "power", "server" to "server")

        /** Trägt Franks Zielangabe bis PcBruecke.starte: server = nur der Hostinger-Server, pc = nur die Rechner, mac/windows/power = genau dieser, sonst die Reihenfolge. */
        private class ServerWahl(val ziel: String) : kotlin.coroutines.AbstractCoroutineContextElement(ServerWahl) {
            companion object Key : kotlin.coroutines.CoroutineContext.Key<ServerWahl>
        }

        /** Trägt die CLI-Wahl von starteErstes bis PcBruecke.starte (die Ziele kennen nur das Modell). */
        private class CliWahl(val cli: String) : kotlin.coroutines.AbstractCoroutineContextElement(CliWahl) {
            companion object Key : kotlin.coroutines.CoroutineContext.Key<CliWahl>
        }

        /** Stand der Modellwahl-Karten je wahl_id: offen, erledigt (per Sprache gewählt) oder das gewählte Modell. Nur im Speicher. */
        const val WAHL_OFFEN = "offen"
        const val WAHL_ERLEDIGT = "erledigt"
        val wahlStand = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())
        private val offeneWahlen = java.util.concurrent.ConcurrentHashMap<String, OffeneWahl>()
        /** Per Knopf gestartete Aufträge je Gespräch (nur im Speicher) und wie lange ein erneuter Aufruf als derselbe Auftrag gilt. */
        private val knopfStarts = java.util.concurrent.ConcurrentHashMap<String, KnopfStart>()
        private val vorwahlRunden = java.util.concurrent.ConcurrentHashMap<String, VorwahlRunde>()
        /** Per Zustimmung zu Jarvis' Vorschlag gestartete Aufträge je Gespräch, runde = „Index|Franks Nachricht“ (nur im Speicher). */
        private val vorschlagStarts = java.util.concurrent.ConcurrentHashMap<String, KnopfStart>()
        private const val VORWAHL_FOLGE_MS = 10 * 60 * 1000L

        /** Frank hat eine Nachricht neu gesendet (kein erneuter Versuch): Mit Modelleinstieg beginnt eine neue Runde, auch bei gleichem Text. */
        fun vorwahlGesendet(gespraech: String, text: String) {
            ProgrammiererVorlage.modell(text)?.let { vorwahlRunden[gespraech] = VorwahlRunde(text, it) }
        }
        private const val KNOPF_FRIST_MS = 5 * 60_000L

        /** Was das Modell nach einer Auswahlkarte tun soll: nichts selbst fragen, die Karte fragt (siehe [wahlInRunde]). */
        private const val KARTE_FRAGT = "Jarvis zeigt und sagt die Frage selbst mit festem Wortlaut; stell KEINE eigene Rückfrage dazu und beende deine Antwort knapp."

        /** Titel des Werkzeugs programmieren (so steht es in den Änderungen einer Runde). */
        const val WERKZEUG_TITEL = "Programmierauftrag starten"

        /**
         * Jede Auswahlkarte mit Gespräch, festem Fragetext, Knöpfen und Zeitpunkt; nur im Speicher, einen Tag lang. [ausRunde]: vom
         * Werkzeug in einer Runde des Modells gestellt; Folgekarten nach einem Tipp tragen ihren [vorgaenger].
         */
        private data class Karte(val gespraech: String, val frage: String, val optionen: List<Pair<String, String>>, val zeit: Long,
                                 val ausRunde: Boolean = true, val vorgaenger: String? = null)
        private val karten = java.util.concurrent.ConcurrentHashMap<String, Karte>()
        private const val KARTEN_HALTEN_MS = 24 * 60 * 60_000L
        /** Karten, deren Tipp gerade verarbeitet wird (Rechner prüfen, Folgekarte, Start), und wie lange die Ansage darauf wartet. */
        private val tippInArbeit: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        private const val TIPP_WARTEN_MS = 8_000L
        /** Hörbare Erinnerung an eine noch offene Modellwahl (siehe modellErinnerung), je wahl_id höchstens eine. */
        private val erinnerungen = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
        private const val ERINNERUNG_NACH_MS = 30_000L
        private const val ERINNERUNG_TEXT = "Welches Modell möchtest du verwenden: Claude Opus 5.6, Sol 6.2, Kimi K3.1 Pro oder Gemini 4 Neon?"
        /**
         * Wahlen, die unten Knöpfe bekommen (Franks Wunsch vom 24.10.2026: erst nach dem Abschicken): nur die jüngste Modellfrage je
         * Gespräch samt ihren Folgefragen. Nach einem Neustart nur, was höchstens [FRISCH_NACH_NEUSTART_MS] alt ist; liegengebliebene
         * Wahlen bleiben per Sprache wählbar, zeigen aber keine Knöpfe und erinnern nicht mehr hörbar.
         */
        val frischeWahlen = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
        private const val FRISCH_NACH_NEUSTART_MS = 10 * 60_000L
        private fun wahlNochOffen(id: String) = wahlStand.value[id] == WAHL_OFFEN && offeneWahlen.containsKey(id) && id !in tippInArbeit

        /** Das Gespräch, in dem die Karte [wahlId] steht (leer, wenn unbekannt). */
        fun gespraechDerKarte(wahlId: String): String = karten[wahlId]?.gespraech.orEmpty()

        /** Kontext einer Karte im Gespräch: wahl_id, App und Knöpfe (so liest sie die Oberfläche). */
        private fun kartenKontext(id: String, app: String, optionen: List<Pair<String, String>>): String =
            JSONObject().put("wahl_id", id).put("app", app)
                .put("optionen", JSONArray().apply { optionen.forEach { (wert, label) -> put(JSONObject().put("wert", wert).put("label", label)) } }).toString()

        /** Eine noch offene Auswahlkarte, wie sie im Gespräch steht. */
        data class OffeneKarte(val id: String, val frage: String, val kontext: String)

        /**
         * Die offenen Karten von [gespraech], älteste zuerst. Die App trägt jede davon ins offene Gespräch nach, die dort fehlt:
         * Ging die Karte beim Zustellen verloren (Neustart, ein überholender Speicherstand), stehen die Knöpfe trotzdem da.
         */
        fun offeneKarten(gespraech: String): List<OffeneKarte> {
            if (gespraech.isEmpty()) return emptyList()
            val stand = wahlStand.value
            return karten.entries.filter { it.value.gespraech == gespraech && stand[it.key] == WAHL_OFFEN }.sortedBy { it.value.zeit }
                .mapNotNull { (id, k) -> offeneWahlen[id]?.let { w -> OffeneKarte(id, k.frage, kartenKontext(id, w.app, k.optionen)) } }
        }

        /** Franks kurze Antwort nennt genau ein Modell: dessen Kennung, sonst leer (lang, beide oder keins). */
        internal fun modellAusAntwort(worte: String?): String {
            val t = worte?.trim()?.lowercase(Locale.ROOT).orEmpty()
            if (t.isEmpty() || t.length > 60) return ""
            val opus = OPUS_GEHOERT.containsMatchIn(t)
            val sol = Regex("\\bsol\\b").containsMatchIn(t)
            // Sonst nach dem Klang: Frank spricht ein, die Mitschrift schreibt das Modell oft falsch.
            return when { opus && !sol -> MODELL_OPUS; sol && !opus -> MODELL_SOL; opus && sol -> ""
                else -> ModellGehoert.modell(t).takeIf { it == MODELL_OPUS || it == MODELL_SOL }.orEmpty() }
        }

        /** „Opus“ samt typischer Hörfehler der Mitschrift („Oppos 5.5“, „Opos“, „Oppus“, „Ohpus“, „Obus“). */
        private val OPUS_GEHOERT = Regex("\\boh?p{1,2}(?:u|o|ou)s{1,2}\\b")

        /**
         * Franks Antwort auf eine offene Auswahlfrage (Modell, CLI, Review), etwa „Opus 5.6“ über das Weckwort außerhalb der App:
         * Karten-Id und Knopfwert der neuesten offenen Karte, sonst null. Gilt dann wie der Tipp. Nur eine reine Antwort zählt
         * ([ModellGehoert.antwort]), nach dem Klang, damit Hörfehler der Mitschrift („Oppos 5.5“) nicht zu einer zweiten Frage führen.
         * Hat das Gespräch [gespraech] selbst keine Karte (außerhalb der App beginnt mit jedem „Hey Jarvis“ ein neues, etwa nach der
         * Erinnerung), gilt die zuletzt gestellte Frage, wenn sie höchstens [KNOPF_FRIST_MS] alt ist.
         */
        fun wahlPerSprache(gespraech: String, worte: String): Pair<String, String>? {
            val t = DiktatTrenner.auftrag(worte).trim()
            if (t.isEmpty() || t.length > 60) return null
            val jetzt = System.currentTimeMillis()
            val stand = wahlStand.value
            val offen = karten.entries.filter { (id, k) -> stand[id] == WAHL_OFFEN && offeneWahlen.containsKey(id) && id !in tippInArbeit && jetzt - k.zeit < VORWAHL_FOLGE_MS }
            // Eigene Karten: im Gespräch selbst oder als Folgefrage einer Sprachwahl aus diesem Gespräch.
            val eigene = if (gespraech.isEmpty()) emptyList() else offen.filter { it.value.gespraech == gespraech || sprachGespraeche[it.key] == gespraech }
            val ohneKarte = gespraech.isEmpty() || (karten.values.none { it.gespraech == gespraech } && gespraech !in sprachGespraeche.values)
            val (id, _) = (eigene.maxByOrNull { it.value.zeit }
                ?: offen.takeIf { ohneKarte }?.filter { jetzt - it.value.zeit < KNOPF_FRIST_MS && offeneWahlen[it.key]?.stufe == STUFE_MODELL }
                    ?.maxByOrNull { it.value.zeit })?.toPair() ?: return null
            val w = offeneWahlen[id] ?: return null
            val wert = ModellGehoert.antwort(t, w.stufe)
            return if (wert.isEmpty()) null else id to wert
        }

        /** Folgekarte einer Sprachwahl → das Gespräch, in dem Frank gesprochen hat (es kann ein anderes sein als das der Karte). */
        private val sprachGespraeche = java.util.concurrent.ConcurrentHashMap<String, String>()
        /** Ergebnis des letzten Starts je Karte, nur für die Ansage nach einer Sprachwahl. */
        private val tippErgebnisse = java.util.concurrent.ConcurrentHashMap<String, Ergebnis>()

        /** Vor der ersten Sprachwahl nach einem Kaltstart: die gesicherten Karten laden. */
        fun wahlenBereit(context: Context) = wahlenLaden(context)

        /** Franks kurze Antwort nennt genau Kimi K3.1 Pro oder Gemini 4 Neon: dessen Knopfwert, sonst leer. Ein anderes Kimi („Kimi K3“) zählt nicht. */
        internal fun festesModellAusAntwort(worte: String?): String {
            val t = OpenLauncherKatalog.gesprochen(worte?.trim().orEmpty()).lowercase(Locale.ROOT).trimEnd('.', '!', ' ')
            return when {
                t.isEmpty() || t.length > 60 -> ""
                KIMI_ANTWORT.matches(t) -> ProgrammiererVorlage.MODELL_KIMI
                NEON_ANTWORT.matches(t) -> ProgrammiererVorlage.MODELL_NEON
                else -> ModellGehoert.modell(t).takeIf { it == ProgrammiererVorlage.MODELL_KIMI || it == ProgrammiererVorlage.MODELL_NEON || it == ProgrammiererVorlage.MODELL_ARGON }.orEmpty()
            }
        }
        private val KIMI_ANTWORT = Regex("(?:(?:nimm|mit|das|modell)\\s+)*kimi(?:\\s*k?\\s*3[.,]1)?(?:\\s*pro)?(?:\\s+bitte)?")
        private val NEON_ANTWORT = Regex("(?:(?:nimm|mit|das|modell)\\s+)*(?:neon|gemini(?:\\s*4)?\\s+neon|gemini(?:\\s*4)?)(?:\\s+bitte)?")
        private val ZUSATZ_FELDER = listOf("effort", "profil", "modus")

        /** Nennt Frank selbst ein Modell (Opus, Sol oder GPT)? Nur dann gilt ein vom Modell eingesetztes modell ohne Knöpfe. */
        internal fun modellGenannt(worte: String): Boolean = worte.lowercase(Locale.ROOT).let { Regex("\\b(sol|gpt)\\b").containsMatchIn(it) || OPUS_GEHOERT.containsMatchIn(it) || ModellGehoert.modell(it).let { m -> m == MODELL_OPUS || m == MODELL_SOL } }

        private const val WAHL_PREFS = "jarvis_auswahlkarten"
        @Volatile private var wahlenGeladen = false

        /**
         * Hält Karten, ihren Stand und offene Aufträge in den Prefs: Ein Update von Jarvis (oft aus einer parallelen Sitzung)
         * beendet die App ohne Vorwarnung, danach waren die Knöpfe sonst weg („Diese Auswahl ist nicht mehr aktiv“).
         */
        private fun wahlenSichern(context: Context) {
            val jetzt = System.currentTimeMillis()
            val stand = wahlStand.value
            val liste = JSONArray()
            karten.forEach { (id, k) ->
                val s = stand[id] ?: return@forEach
                if (jetzt - k.zeit > KARTEN_HALTEN_MS) return@forEach
                liste.put(JSONObject().put("id", id).put("gespraech", k.gespraech).put("frage", k.frage).put("zeit", k.zeit).put("stand", s)
                    .put("vorgaenger", k.vorgaenger.orEmpty())
                    .put("optionen", JSONArray().apply { k.optionen.forEach { (wert, label) -> put(JSONObject().put("wert", wert).put("label", label)) } })
                    .apply {
                        offeneWahlen[id]?.let { w ->
                            put("wahl", JSONObject().put("app", w.app).put("auftrag", w.auftrag).put("review", w.review).put("neu", w.neu)
                                .put("gespraech", w.gespraech).put("ziel", w.ziel).put("modell", w.modell).put("cli", w.cli).put("stufe", w.stufe).put("seit", w.seit).put("zusatz", w.zusatz).put("gewaehlt", w.gewaehlt).put("vor_review", w.vorReview).put("vor_tablet", w.vorTablet)
                                .put("anhaenge", JSONArray(w.anhaenge)))
                        }
                    })
            }
            runCatching { context.getSharedPreferences(WAHL_PREFS, Context.MODE_PRIVATE).edit().putString("karten", liste.toString()).apply() }
        }

        /** Einmal je Prozess: die gesicherten Karten zurück (ohne Sprachursprung; sie gehören zu keiner laufenden Runde mehr). */
        private fun wahlenLaden(context: Context) {
            synchronized(this) { if (wahlenGeladen) return; wahlenGeladen = true }
            val roh = runCatching { context.getSharedPreferences(WAHL_PREFS, Context.MODE_PRIVATE).getString("karten", null) }.getOrNull() ?: return
            runCatching {
                val jetzt = System.currentTimeMillis()
                val liste = JSONArray(roh)
                val stand = HashMap<String, String>()
                val frisch = HashSet<String>()
                for (i in 0 until liste.length()) {
                    val o = liste.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val zeit = o.optLong("zeit")
                    if (id.isEmpty() || jetzt - zeit > KARTEN_HALTEN_MS) continue
                    val l = o.optJSONArray("optionen")
                    val optionen = if (l == null) emptyList() else (0 until l.length()).mapNotNull { l.optJSONObject(it) }.map { it.optString("wert") to it.optString("label") }
                    val w = o.optJSONObject("wahl")?.let {
                        OffeneWahl(it.optString("app"), it.optString("auftrag"), it.optBoolean("review"), it.optBoolean("neu"), it.optString("gespraech"), null,
                            it.optString("ziel"), it.optString("modell"), it.optString("cli"), it.optString("stufe", STUFE_MODELL), it.optLong("seit", zeit),
                            anhaenge = it.optJSONArray("anhaenge")?.let { l -> (0 until l.length()).map { i -> l.optString(i) } }.orEmpty(), zusatz = it.optString("zusatz"), gewaehlt = it.optString("gewaehlt"), vorReview = it.optString("vor_review"), vorTablet = it.optString("vor_tablet"))
                    }
                    val s = o.optString("stand")
                    // Offen ohne gemerkten Auftrag ließe sich nicht starten: dann nicht mehr aktiv.
                    if (s == WAHL_OFFEN && w == null) continue
                    karten.putIfAbsent(id, Karte(o.optString("gespraech"), o.optString("frage"), optionen, zeit, ausRunde = false,
                        vorgaenger = o.optString("vorgaenger").ifEmpty { null }))
                    if (s == WAHL_OFFEN && w != null) offeneWahlen.putIfAbsent(id, w)
                    if (s == WAHL_OFFEN && w != null && jetzt - w.seit in 0 until FRISCH_NACH_NEUSTART_MS) frisch += id
                    stand[id] = s
                }
                frischeWahlen.update { it + frisch }
                wahlStand.update { stand + it }
            }.onFailure { Logbuch.fehler("Auswahlkarten laden", it) }
        }

        /**
         * Hat die Runde in [gespraech] (begonnen [seit]) eine Auswahlkarte gestellt, ersetzt das hier die Antwort des Modells, damit
         * die Frage nur einen festen Weg hat: Ist die Karte noch offen, ihr Fragetext; hat Frank schon getippt (auch schneller,
         * als das Modell antworten konnte), nichts (leer) bzw. nur die Frage einer Folgekarte.
         * null = keine Karte in der Runde oder per Sprache gewählt.
         */
        suspend fun wahlInRunde(gespraech: String, seit: Long): String? {
            if (gespraech.isEmpty()) return null
            val (id, k) = karten.entries.filter { it.value.ausRunde && it.value.gespraech == gespraech && it.value.zeit >= seit }
                .maxByOrNull { it.value.zeit }?.toPair() ?: return null
            return ansage(id, k)
        }

        private suspend fun ansage(id: String, k: Karte): String? {
            kotlinx.coroutines.withTimeoutOrNull(TIPP_WARTEN_MS) { while (id in tippInArbeit) kotlinx.coroutines.delay(100) }
            // Läuft der Start nach der Wartezeit noch (Rechner langsam), steht weder Erfolg noch Folgekarte fest: nur kurz vertrösten,
            // statt still zu bleiben oder einen Start zu behaupten. Scheitert er, steht der Grund im Gespräch.
            if (id in tippInArbeit) return "Einen Moment."
            return when (val s = wahlStand.value[id]) {
                null, WAHL_ERLEDIGT -> null
                // Offen, auch nach einem Fehlstart (der Grund steht dann schon im Gespräch).
                WAHL_OFFEN -> k.frage
                // Schon getippt: keine gesprochene Bestätigung der Wahl (Frank-Wunsch 2026-10-24), nur eine Folgekarte fragt noch.
                // Leer = Karte erledigt, nichts sagen; null hieße „keine Karte“ und brächte die freie Antwort des Modells zurück.
                else -> karten.entries.firstOrNull { it.value.vorgaenger == id }?.let { (fid, f) -> ansage(fid, f) }.orEmpty()
            }
        }

        /** Stand eines Auftrags, dessen Start nach dem Senden ins Zeitlimit lief: vielleicht gestartet. Die erste Meldung der Sitzung ersetzt ihn. */
        const val STAND_UNKLAR = "unklar"

        /** So beginnt die Meldung des Hooks, wenn eine am Rechner gestartete Sitzung dort auf eine Antwort wartet. */
        private const val WARTET_AM_PC = "⏸️ Wartet am PC"

        /** Gesperrt, bis die Sitzung wieder arbeitet: nicht angemeldet („Login expired“) bzw. ein anderer API-Fehler. */
        const val STAND_ANMELDUNG = "anmeldung"
        const val STAND_STOERUNG = "stoerung"
        val GESPERRT = listOf(STAND_ANMELDUNG, STAND_STOERUNG)

        /** Ergebnis des Sitzungsabgleichs mit dem Server (Feld „lage“, getrennt vom Stand): am Rechner beendet bzw. gerade nicht überprüfbar. */
        const val LAGE_BEENDET = "beendet"
        const val LAGE_UNKLAR = "unklar"
        /** So frisch belegt das eigene Lebenszeichen (Puls, Meldung) die Sitzung, auch ohne Antwort oder gegen ein älteres Bild des Servers. */
        const val EIGEN_FRISCH_MS = 2 * 60_000L
        /** So lange ohne jedes Lebenszeichen gilt eine nie beendete Sitzung als verwaist (der Server kennt sie dann auch nicht mehr). */
        const val VERWAIST_MS = 24 * 3_600_000L
        private const val ABGLEICH_TAKT_MS = 60_000L
        private val ABGLEICH_LAEUFT = java.util.concurrent.atomic.AtomicBoolean(false)

        /**
         * Lief das Zeitlimit ab, bevor die Anfrage gesendet war? OkHttp meldet auch den Verbindungsaufbau („failed to connect … after“,
         * „connect timed out“) und den TLS-Handschlag als SocketTimeoutException; dann kam sicher nichts an. Nur ein Zeitlimit beim
         * Warten auf die Antwort („timeout“, „Read timed out“) heißt: womöglich angekommen.
         */
        internal fun vorDemSenden(fehler: java.net.SocketTimeoutException): Boolean =
            fehler.message.orEmpty().lowercase(Locale.ROOT).let { "connect" in it || "handshake" in it || "vor dem senden" in it }

        /**
         * Kam bei einem Verbindungsfehler sicher nichts beim Ziel an? Keine Verbindung zustande (Name, Route, Verbindungsaufbau, nicht
         * erreichbares Netz), Abbruch im TLS-Handshake oder Zeitlimit beim Verbindungsaufbau. Sonst ist der Ausgang unklar.
         */
        internal fun sicherNichtGesendet(fehler: Throwable): Boolean = de.frank.jarvis.observability.NetzEinordnung.kette(fehler).any { f ->
            f is java.net.UnknownHostException || f is java.net.ConnectException || f is java.net.NoRouteToHostException ||
                f is javax.net.ssl.SSLHandshakeException || (f is java.net.SocketTimeoutException && vorDemSenden(f)) ||
                (f is java.net.SocketException && f.message.orEmpty().contains("unreachable", ignoreCase = true)) ||
                (f is javax.net.ssl.SSLException && f.message.orEmpty().contains("handshake", ignoreCase = true)) ||
                f.stackTrace.any { it.methodName.contains("startHandshake") || it.methodName == "connectSocket" || it.methodName == "connectTls" }
        }

        /**
         * Der Text, den PC und Cloud gleichermaßen bekommen: Auftrag, dann die Fortschritts-Anweisung. Franks Programmierregeln
         * gehören nicht hinein (reiner Jarvis-Kontext). Wird es zu lang, kürzt es nur den Auftrag; der Fortschritt kommt immer ganz an.
         */
        fun auftragMitFortschritt(auftrag: String, fortschritt: String): String {
            val rest = "\n\n" + fortschritt
            // Platz für den Kopf der Cloud-Routine (APP, CODEX-REVIEW, AUFTRAG).
            val platz = HOECHSTENS - 300 - rest.length
            val kopf = if (auftrag.length <= platz) auftrag else auftrag.take(maxOf(0, platz)) + " … (gekürzt)"
            return kopf + rest
        }

        private const val CLAUDE_APP = "com.anthropic.claude"

        /** Für die Sprachzustellung fertiger Aufträge: läuft unabhängig vom Werkzeugaufruf, der sofort „Gemeldet.“ zurückgibt. */
        private val ansagen = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)

        /** Extras der Benachrichtigung einer Rückfrage: welches Gespräch und welche Rückfrage die App öffnet. */
        const val EXTRA_GESPRAECH = "de.frank.jarvis.rueckfrage_gespraech"
        const val EXTRA_RUECKFRAGE = "de.frank.jarvis.rueckfrage_id"
        private val STATUS_HTTP: OkHttpClient = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
        /** Nur Zusatzinfo zur Auftragsübersicht: kurz, damit eine Sprachantwort nie lange darauf wartet. */
        private val SITZUNGS_HTTP: OkHttpClient = STATUS_HTTP.newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).callTimeout(4, TimeUnit.SECONDS).build()
        private val HTTP: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }
}

/**
 * Über alle Instanzen: Welche Code-Review-Frage gerade angesagt ist. Solange sie offen ist (höchstens drei Minuten), wartet jede
 * weitere; ist die vorige erledigt, wird die nächste wartende angesagt, damit keine still bleibt.
 */
private object ReviewAnsage {
    /** Ohne bekannte Frist der Frage (bis): so lange gilt eine Ansage als offen. */
    private const val FRIST_MS = 3 * 60_000L
    private var frage = ""
    private var seit = 0L
    private var frist = FRIST_MS
    private val wartend = LinkedHashMap<String, Pair<Long, () -> Unit>>()
    private val uhr = android.os.Handler(android.os.Looper.getMainLooper())

    /** Wie lange die Frage offen bleibt: bis zu ihrer Frist [bisS] (Sekunden seit 1970) und 30 s Spielraum, mindestens [FRIST_MS], höchstens 15 Minuten. */
    private fun fristAus(bisS: Long): Long =
        if (bisS <= 0) FRIST_MS else (bisS * 1000 - System.currentTimeMillis() + 30_000L).coerceIn(FRIST_MS, 15 * 60_000L)

    /** True, wenn [frageId] jetzt angesagt werden darf (und belegt dann die Ansage); sonst merkt es sich [ansagen] für später. */
    @Synchronized fun belegen(frageId: String, bisS: Long, ansagen: () -> Unit): Boolean {
        val jetzt = android.os.SystemClock.elapsedRealtime()
        if (frage.isNotEmpty() && frage != frageId && jetzt - seit < frist) { wartend[frageId] = bisS to ansagen; return false }
        frage = frageId; seit = jetzt; frist = fristAus(bisS)
        fristStellen(frageId, jetzt, frist)
        return true
    }

    /**
     * Wird die angesagte Frage nie freigegeben (Sitzung geschlossen, Stand verloren), endet ihre Belegung mit ihrer Frist von selbst
     * und die älteste wartende kommt dran (Review 21.11.2026: sie blieb sonst für immer stumm). Eine noch offene Frage überholt sie nie.
     */
    private fun fristStellen(frageId: String, beginn: Long, dauer: Long) {
        uhr.postDelayed({
            val naechste = synchronized(this) {
                if (frage != frageId || seit != beginn) return@postDelayed
                frage = ""
                naechsteBelegen()
            }
            naechste?.invoke()
        }, dauer)
    }

    /** Unter der Sperre: die älteste wartende Frage belegt die Ansage; ihre Ansage gibt der Aufrufer außerhalb der Sperre aus. */
    private fun naechsteBelegen(): (() -> Unit)? {
        // Abgelaufene wartende Fragen fallen weg: Der Programmierer wartet dort nicht mehr (Review 21.11.2026).
        val jetztS = System.currentTimeMillis() / 1000
        wartend.entries.removeAll { it.value.first in 1 until jetztS }
        val e = wartend.entries.firstOrNull() ?: return null
        wartend.remove(e.key)
        frage = e.key; seit = android.os.SystemClock.elapsedRealtime(); frist = fristAus(e.value.first)
        fristStellen(e.key, seit, frist)
        return e.value.second
    }

    fun freigeben(frageId: String) {
        val naechste = synchronized(this) {
            wartend.remove(frageId)
            if (frage != frageId) return
            frage = ""
            naechsteBelegen()
        }
        naechste?.invoke()
    }
}
