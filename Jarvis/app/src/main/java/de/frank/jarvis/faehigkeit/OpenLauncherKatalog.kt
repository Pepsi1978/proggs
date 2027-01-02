package de.frank.jarvis.faehigkeit

import android.content.Context
import de.frank.jarvis.data.Einstellungen
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * Das Angebot von OpenLauncher für Programmieraufträge mit frei gewähltem Modell (Franks Wahl vom 25.10.2026: „Starte
 * KimiK3 in OpenCode mit Effort High“). Die Modelle kommen aus dem Repo (OpenLauncher/models.json, über GitHub gelesen), Profile, Modi und die CLIs je Anbieter sind wie im OpenLauncherMac fest
 * (MainViewModel: profiles, workModes, fillCliTargets). Franks Wahl vom 25.10.2026: Fehlen Profil, Modus oder Effort, gelten
 * minimal, schnell und high; bietet OpenLauncher dem Modell mehrere CLIs an und nennt Frank keins, fragt Jarvis nach. Ist eine
 * Angabe mehrdeutig oder nicht im Angebot, fragt Jarvis ebenfalls nach ([Aufloesung.Frage]) statt zu raten.
 */
object OpenLauncherKatalog {

    data class Modell(val anbieter: String, val slug: String, val name: String, val anbieterName: String = "") {
        /** Die CLIs, die OpenLauncher diesem Modell anbietet (bei mehreren fragt Jarvis, wenn Frank keins nennt). */
        val clis: List<String> get() = clisFuer(anbieter)

        /** Wie ModelEntry.ModelString: Trägt der Slug den Anbieter schon vorn, kommt er nicht doppelt (außer bei NVIDIA). */
        val modellString: String get() = if (!anbieter.equals("nvidia", true) && slug.startsWith("$anbieter/", true)) slug else "$anbieter/$slug"
    }

    /** Ein Anbieterbereich der Modellliste von OpenLauncher (eine Gruppe aus models.json), nur sichtbare Modelle. */
    data class Gruppe(val id: String, val titel: String, val anbieter: String, val modelle: List<Modell>, val position: Int = -1)

    /** Das geladene Angebot: Gruppen und die am PC abweichend gemerkten Effort-Stufen (effort-stufen.json). */
    class Angebot(val gruppen: List<Gruppe>, val gemerkt: Map<String, List<String>>) {
        val modelle: List<Modell> = gruppen.flatMap { it.modelle }

        /**
         * Die Effort-Stufen, die OpenLauncher dem Modell anbietet (LoadThinkingOptionsAsync): der Stand vom PC, sonst die feste Tabelle;
         * die aktuellen OpenAI-Modelle immer aus der Tabelle. Effort kommt hier vor dem CLI, deshalb gilt der erste gemerkte Stand seiner CLIs.
         */
        fun efforts(m: Modell): List<String> {
            if (OpenLauncherEfforts.immerFest(m.anbieter, m.slug)) return OpenLauncherEfforts.stufen(m.anbieter, m.slug)
            val schluessel = m.modellString
            val gemerkteStufen = m.clis.firstNotNullOfOrNull { gemerkt["$schluessel [${if (it == "claude") "claude-code" else it}]"] } ?: gemerkt[schluessel]
            return gemerkteStufen ?: OpenLauncherEfforts.stufen(m.anbieter, m.slug)
        }

        /** Prüft den Einstieg der Vollbildauswahl genau gegen das Angebot; null, wenn etwas nicht (mehr) passt. */
        fun wahlAus(f: ProgrammiererVorlage.FreieWahl): Wahl? {
            // Über den Slug: Anzeigenamen können sich beim Abgleich ändern oder doppelt vorkommen. Gleiche Slugs gibt es nur bei verschiedenen Anbietern.
            val slug = when (f.slug) {
                "gpt-6.2-astra" -> "gpt-6.3-astra"
                "claude-fable-5-1[1m]", "claude-fable-5[1m]" -> "claude-fable-5-2[1m]"
                "claude-opus-5-5[1m]" -> "claude-opus-5-6[1m]"
                "claude-sonnet-5-5[1m]" -> "claude-sonnet-5-6[1m]"
                else -> f.slug
            }
            // Fehlt der Nachfolger noch im Angebot, gilt die gespeicherte alte Kennung weiter.
            val m = modelle.firstOrNull { it.slug == slug && it.anbieterName == f.anbieter }
                ?: modelle.firstOrNull { it.slug == f.slug && it.anbieterName == f.anbieter } ?: return null
            val stufen = efforts(m)
            val effort = if (f.effort == ProgrammiererVorlage.OHNE_EFFORT) "".takeIf { stufen.isEmpty() } else stufen.firstOrNull { OpenLauncherEfforts.name(it) == f.effort }
            val profil = OpenLauncherEfforts.PROFILE.firstOrNull { it.name == f.profil }?.wert
            val modus = OpenLauncherEfforts.MODI.firstOrNull { it.name == f.modus }?.wert
            // Ein älterer Einstieg „CLI OpenCode“ für ein Google-Modell läuft jetzt im Antigravity CLI.
            val cli = m.clis.firstOrNull { CLI_NAMEN[it] == f.cli } ?: m.clis.singleOrNull()?.takeIf { it == "antigravity" }
            return Wahl(m, effort ?: return null, profil ?: return null, modus ?: return null, cli ?: return null)
        }
    }

    /** Modelle, die Jarvis nicht mehr anbietet, auch wenn OpenLauncher sie noch führt: GPT-6.2 Astra ist durch 6.3 ersetzt (Frank, 11.12.2026), Claude Opus/Sonnet 5.5 durch 5.6 (21.12.2026). */
    // Ausgeblendet wird ein altes Modell nur, wenn sein Nachfolger im Angebot steht (sonst fehlte Opus, solange OpenLauncher noch 5.5 führt).
    private val ERSETZT = mapOf(
        "openai/gpt-6.2-astra" to "openai/gpt-6.3-astra",
        "anthropic/claude-opus-5-5[1m]" to "anthropic/claude-opus-5-6[1m]",
        "anthropic/claude-sonnet-5-5[1m]" to "anthropic/claude-sonnet-5-6[1m]",
    )
    private fun schluessel(anbieter: String, slug: String) = "${anbieter.lowercase(Locale.ROOT)}/${slug.lowercase(Locale.ROOT)}"
    private fun ersetzt(anbieter: String, slug: String, vorhanden: Set<String>) = ERSETZT[schluessel(anbieter, slug)]?.let { it in vorhanden } == true

    /** Die Gruppen in Franks Reihenfolge: Anthropic, OpenAI, Moonshot, Google, danach die übrigen wie im OpenLauncher. */
    fun sortiert(gruppen: List<Gruppe>) =
        // Mit gemeinsamer Anordnung (OpenLauncher/model-layout.json) genau die Gruppenfolge der Seitenleiste von OpenLauncher.
        // Gruppen, die die Anordnung noch nicht kennt, hängen wie in OpenLauncher hinten an.
        if (gruppen.any { it.position >= 0 }) gruppen.sortedBy { if (it.position >= 0) it.position else Int.MAX_VALUE }
        else gruppen.sortedBy { g -> VORRANG.indexOf(g.anbieter.lowercase(Locale.ROOT)).let { if (it < 0) VORRANG.size else it } }
    fun anfangsOffen(g: Gruppe) = g.anbieter.lowercase(Locale.ROOT) in VORRANG

    data class Wahl(val modell: Modell, val effort: String, val profil: String, val modus: String, val cli: String) {
        /** Für Franks Ohren: „Kimi K3 (1M) in OpenCode, Effort High, Minimalprofil, Schnellmodus“. */
        fun beschreibung() = "${modell.name} in ${CLI_NAMEN[cli]}, " + (if (effort.isEmpty()) "ohne Effort" else "Effort ${OpenLauncherEfforts.name(effort)}") + ", ${PROFIL_NAMEN[profil]}, ${MODUS_NAMEN[modus]}"
    }

    sealed class Aufloesung {
        data class Start(val wahl: Wahl) : Aufloesung()
        /** [modell]: das schon eindeutige Modell, wenn nur noch eine Angabe fehlt (etwa das CLI). */
        data class Frage(val text: String, val modell: Modell? = null) : Aufloesung()
    }

    const val ANTHROPIC = "anthropic"
    private const val MOONSHOT = "kimi-code-plan-global"
    private const val GOOGLE = "google"
    private val VORRANG = listOf(ANTHROPIC, "openai", MOONSHOT, GOOGLE)

    val CLI_NAMEN = linkedMapOf("claude" to "Claude Code", "codex" to "Codex CLI", "opencode" to "OpenCode", "kimi" to "Kimi Code CLI", "antigravity" to "Antigravity CLI")
    val PROFIL_NAMEN = linkedMapOf("minimal" to "Minimalprofil", "standard" to "Standardprofil", "strict" to "Striktprofil")
    val MODUS_NAMEN = OpenLauncherEfforts.MODI.associate { it.wert to it.name }
    /** Effort-Stufen, die OpenLauncher je CLI weitergibt; nur für Modelle, zu denen [OpenLauncherEfforts.stufen] nichts kennt. */
    private val EFFORTS = mapOf(
        "claude" to listOf("low", "medium", "high", "xhigh", "max"),
        "codex" to listOf("low", "medium", "high", "xhigh", "max", "ultra"),
        "opencode" to listOf("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra", "thinking"),
        "kimi" to listOf("low", "high", "max"),
        "antigravity" to listOf("low", "medium", "high", "xhigh", "max"),
    )

    /** Wie fillCliTargets im OpenLauncherMac (Claude-Modelle nur in Claude Code, sonst OpenCode plus das eigene CLI des Anbieters); bewusst abweichend Google nur in Antigravity. */
    fun clisFuer(anbieter: String): List<String> = when (anbieter.lowercase(Locale.ROOT)) {
        ANTHROPIC -> listOf("claude")
        "openai" -> listOf("opencode", "codex")
        MOONSHOT -> listOf("opencode", "kimi")
        // Gemini-Modelle nur im Antigravity CLI (Frank, 23.11.2026): Die CLI-Frage entfällt, Jarvis fragt direkt nach dem Review.
        GOOGLE -> listOf("antigravity")
        else -> listOf("opencode")
    }

    /** Franks Standards ohne Angabe (wie Opus und Sol über die PC-Brücke). */
    const val PROFIL_STANDARD = "minimal"
    const val MODUS_STANDARD = "schnell"
    const val EFFORT_STANDARD = "high"

    private fun effortName(e: String) = OpenLauncherEfforts.name(e)

    // ---- Laden (GitHub, zehn Minuten im Speicher) ----

    private val HTTP = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    @Volatile private var zwischen: Pair<Long, Angebot>? = null
    private const val HALTEN_MS = 10 * 60_000L

    suspend fun modelle(context: Context): List<Modell> = angebot(context).modelle

    suspend fun angebot(context: Context): Angebot = withContext(Dispatchers.IO) {
        zwischen?.takeIf { System.currentTimeMillis() - it.first < HALTEN_MS }?.let { return@withContext it.second }
        val e = Einstellungen.get(context.applicationContext)
        fun lies(pfad: String): String {
            try {
                return GithubAbfrage.abfragen(HTTP, "/repos/${e.repoName}/contents/$pfad?ref=main", e.githubToken, GithubAbfrage.ROH, takt = null, // Ansicht: lieber gleich der letzte Stand als warten
                    // Abgelehnter Schlüssel: das öffentliche Angebot ohne Schlüssel lesen, den Schlüsselfehler aber melden.
                    ohneSchluessel = { f -> de.frank.jarvis.observability.Logbuch.fehler("OpenLauncher-Angebot: GitHub-Schlüssel", f, "ohne Schlüssel gelesen: $pfad") })
            } catch (f: GithubAbfrage.GithubFehler) {
                throw IllegalStateException(if (f.code == 0) "${f.message} ($pfad nicht abgefragt)" else "GitHub antwortet mit HTTP ${f.code} für $pfad: ${f.message}", f)
            }
        }
        val (neueGruppen, neueStufen) = kotlinx.coroutines.coroutineScope {
            val anordnung = async { runCatching { lies("OpenLauncher/model-layout.json") } }
            val modelle = async { runCatching { lies("OpenLauncher/models.json") } }
            // Scheitert nur die Anordnung an einer Verbindungsstörung, zählt der ganze Lauf als Teilausfall (letzter Stand bleibt).
            val g = async {
                val a = anordnung.await()
                val fehler = a.exceptionOrNull()
                if (fehler != null && de.frank.jarvis.observability.NetzEinordnung.internetTransport(fehler) && zwischen != null) Result.failure(fehler)
                else modelle.await().mapCatching { gruppenAus(it, a.getOrNull()) }
            }
            val s = async { runCatching { stufenAus(lies("OpenLauncher/effort-stufen.json")) } }
            g.await() to s.await()
        }
        val alt = zwischen?.second
        val gruppen = neueGruppen.getOrElse { fehler -> alt?.gruppen ?: throw IllegalStateException("Das Angebot von OpenLauncher ist gerade nicht lesbar (${fehler.message}).", fehler) }
        // Ohne Datei gilt der letzte Stand, sonst die feste Tabelle von OpenLauncher.
        val gemerkt = neueStufen.getOrElse { alt?.gemerkt ?: emptyMap() }
        // Ein Teilausfall hält nicht zehn Minuten: In einer Minute wird neu gelesen.
        val zeit = System.currentTimeMillis() - if (neueGruppen.isSuccess && neueStufen.isSuccess) 0L else HALTEN_MS - 60_000L
        Angebot(gruppen, gemerkt).also { zwischen = zeit to it }
    }

    /** models.json (Gruppen mit Models); Profil, Modus und Effort sind Franks Standards, nicht model-defaults.json. */
    internal fun auslesen(modelsJson: String): List<Modell> = gruppenAus(modelsJson).flatMap { it.modelle }

    /**
     * Gruppen aus models.json. Mit [anordnungJson] (OpenLauncher/model-layout.json, die gemeinsame Anordnung aller
     * OpenLauncher-Rechner) gelten deren Gruppen- und Modellreihenfolge, Ausgeblendet, eigene Namen und eigene Modelle,
     * genau wie in der Seitenleiste von OpenLauncher. Modelle, die die Anordnung nicht kennt, hängen hinten an.
     */
    internal fun gruppenAus(modelsJson: String, anordnungJson: String? = null): List<Gruppe> {
        val gruppen = JSONArray(modelsJson)
        val anordnung = anordnungJson?.let { runCatching { JSONObject(it) }.getOrNull() }
        fun <T> nachId(obj: JSONObject?, id: String, lies: JSONObject.(String) -> T?): T? =
            obj?.keys()?.asSequence()?.firstOrNull { it.equals(id, true) }?.let { obj.lies(it) }
        val gruppenFolge = anordnung?.optJSONArray("Gruppen")?.let { a -> (0 until a.length()).map { a.optString(it).lowercase(Locale.ROOT) } }.orEmpty()
        val liste = mutableListOf<Gruppe>()
        val vorhanden = (0 until gruppen.length()).flatMap { g ->
            val m = gruppen.optJSONObject(g)?.optJSONArray("Models") ?: return@flatMap emptyList()
            (0 until m.length()).mapNotNull { i -> m.optJSONObject(i)?.let { schluessel(it.optString("ProviderId"), it.optString("Slug")) } }
        }.toSet()
        for (g in 0 until gruppen.length()) {
            val gruppe = gruppen.optJSONObject(g) ?: continue
            val modelle = gruppe.optJSONArray("Models") ?: continue
            val id = gruppe.optString("Id").ifBlank { "gruppe$g" }
            val gruppenAnbieter = gruppe.optString("ProviderId")
            val gruppenAnbieterName = gruppe.optString("ProviderName").ifBlank { gruppenAnbieter }
            val alle = LinkedHashMap<String, Pair<Modell, Boolean>>()
            for (i in 0 until modelle.length()) {
                val m = modelle.optJSONObject(i) ?: continue
                val anbieter = m.optString("ProviderId")
                val slug = m.optString("Slug")
                if (anbieter.isBlank() || slug.isBlank() || ersetzt(anbieter, slug, vorhanden)) continue
                // Doppelte Slugs oder Gruppen ließen das Raster der Auswahl abstürzen.
                alle.getOrPut(slug.lowercase(Locale.ROOT)) {
                    Modell(anbieter, slug, m.optString("DisplayName").ifBlank { slug }, m.optString("ProviderName").ifBlank { anbieter }) to m.optBoolean("IsHidden")
                }
            }
            val eintraege = nachId(anordnung?.optJSONObject("Modelle"), id) { optJSONArray(it) }
            val sichtbar = LinkedHashMap<String, Modell>()
            if (eintraege == null) {
                for ((schluessel, paar) in alle) if (!paar.second) sichtbar[schluessel] = paar.first
            } else {
                val entfernt = nachId(anordnung?.optJSONObject("Entfernt"), id) { optJSONArray(it) }
                    ?.let { a -> (0 until a.length()).map { a.optString(it).lowercase(Locale.ROOT) } }.orEmpty().toSet()
                val bekannt = mutableSetOf<String>()
                for (i in 0 until eintraege.length()) {
                    val e = eintraege.optJSONObject(i) ?: continue
                    val slug = e.optString("Slug")
                    val schluessel = slug.lowercase(Locale.ROOT)
                    if (slug.isBlank() || ersetzt(gruppenAnbieter, slug, vorhanden) || !bekannt.add(schluessel)) continue
                    val name = e.optString("Name")
                    val modell = alle[schluessel]?.first
                        ?: if (e.optBoolean("Eigen") && gruppenAnbieter.isNotBlank()) Modell(gruppenAnbieter, slug, name.ifBlank { slug }, gruppenAnbieterName) else null
                    if (modell == null || e.optBoolean("Ausgeblendet")) continue
                    sichtbar[schluessel] = if (e.optBoolean("EigenerName") && name.isNotBlank()) modell.copy(name = name) else modell
                }
                for ((schluessel, paar) in alle) if (schluessel !in bekannt && schluessel !in entfernt && !paar.second) sichtbar[schluessel] = paar.first
            }
            val erstes = sichtbar.values.firstOrNull() ?: continue
            liste += Gruppe(id, gruppe.optString("Title").ifBlank { erstes.anbieterName }, erstes.anbieter, sichtbar.values.toList(),
                gruppenFolge.indexOf(id.lowercase(Locale.ROOT)))
        }
        return liste.distinctBy { it.id }
    }

    internal fun stufenAus(json: String): Map<String, List<String>> {
        val o = JSONObject(json)
        val stufen = LinkedHashMap<String, List<String>>()
        // Eine unlesbare Zeile kostet nur diesen Eintrag.
        o.keys().forEach { k -> o.optJSONArray(k)?.let { a -> stufen[k] = (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }.distinct() } }
        return stufen
    }

    // ---- Auflösen ----

    /** Kleinbuchstaben und Ziffern, ohne Klammerzusatz und ohne „Anbieter: “ davor (OpenRouter). */
    private fun kern(s: String) = s.lowercase(Locale.ROOT).replace(Regex("\\(.*?\\)"), "").substringAfter(": ").filter { it.isLetterOrDigit() }
    private fun voll(s: String) = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
    /** „GPT Astra 6.2“ → gpt, astra, 6 (Buchstaben- und Zifferngruppen getrennt). */
    private fun teile(s: String) = Regex("[a-z]+|[0-9]+").findAll(s.lowercase(Locale.ROOT)).map { it.value }.toList()

    /** Anbieter mit eigenem Zugang (nicht OpenRouter, OpenCode Zen, NVIDIA oder lokal): bei mehreren Treffern zuerst. */
    private fun direkt(m: Modell) = m.anbieter.lowercase(Locale.ROOT) in setOf(ANTHROPIC, "openai", MOONSHOT, GOOGLE)

    /**
     * Gesprochene Formen von Modellnamen in Schreibweise: Die Spracherkennung macht aus „Kimi K3.1 Pro“ gern „Chemica 3.1 Pro“
     * oder „Kimika 3.1 Pro“, aus dem Buchstaben K vor einer Zahl ein „Ka“ („Kimi Ka 3.1 Pro“).
     */
    fun gesprochen(s: String): String = s.replace(KIMI_K, "Kimi K").replace(KA, "k")
    private val KIMI_K = Regex("(?i)\\b(?:che|ki|ke|chi)m+i?[ck]a\\s*(?=[0-9])")
    private val KA = Regex("(?i)\\bka(?=\\s*[0-9])")
    /** Namensteile, die viele Modelle teilen oder in gewöhnlichen Wörtern stecken („pro“ in „Programmierer“): kein Beleg für ein Modell. */
    private val ALLGEMEIN = setOf("gpt", "claude", "free", "for", "coding", "preview", "ultra", "flash", "pro", "mini")

    /**
     * Das Modell zu Franks Worten [anfrage]: genaue Treffer (Name, Slug) vor Buchstabendrehern („GPT-Astra 6.2“) vor Teilen
     * („Astra“). Je Stufe gewinnen Anbieter mit eigenem Zugang; bleiben mehrere übrig, ist es mehrdeutig, außer ein Treffer ist
     * die Grundform der anderen („Kimi 3.1 Pro“ → Kimi K3.1 Pro statt Kimi K3.1 Pro HighSpeed). Ein gesprochenes „Ka“ vor einer
     * Zahl ist der Buchstabe K („Kimi Ka 3.1 Pro“ → Kimi K3.1 Pro).
     */
    fun findeModell(alle: List<Modell>, roh: String): List<Modell> {
        val anfrage = gesprochen(roh)
        val q = kern(anfrage)
        if (q.isEmpty()) return emptyList()
        val sortiert = q.toList().sorted()
        val qTeile = teile(anfrage)
        val stufen = listOf<(Modell) -> Boolean>(
            { m -> kern(m.name) == q || voll(m.name) == q || voll(m.slug) == q || voll(m.slug.substringAfterLast('/')) == q },
            { m -> kern(m.name).toList().sorted() == sortiert },
            { m -> qTeile.isNotEmpty() && qTeile.all { t -> voll(m.name).contains(t) || voll(m.slug).contains(t) } },
        )
        for (passt in stufen) {
            val treffer = alle.filter(passt).distinctBy { it.anbieter + "/" + it.slug }
            if (treffer.isEmpty()) continue
            val auswahl = treffer.filter(::direkt).ifEmpty { treffer }
            val grundform = auswahl.filter { g -> auswahl.all { m -> teile(m.name).containsAll(teile(g.name)) } }
            if (auswahl.size > 1 && grundform.size == 1) return grundform
            return neuesteFassung(auswahl, qTeile)?.let { listOf(it) } ?: auswahl
        }
        return emptyList()
    }

    /**
     * Nennt Frank keine Versionsnummer („Starte Astra“) und unterscheiden sich die Treffer nur in ihr (GPT-6.3 Astra, GPT-6.2 Astra),
     * gilt die neueste Fassung, wie CodexModel.fromLabel ein bloßes „Astra“ auf das neueste Astra legt. Sonst null (mehrdeutig).
     */
    private fun neuesteFassung(auswahl: List<Modell>, qTeile: List<String>): Modell? {
        if (auswahl.size < 2 || qTeile.any { t -> t.first().isDigit() }) return null
        fun woerter(m: Modell) = teile(m.name).filter { !it.first().isDigit() }
        fun nummern(m: Modell) = teile(m.name).filter { it.first().isDigit() }.map { it.toIntOrNull() ?: 0 }
        if (auswahl.map(::woerter).distinct().size != 1) return null
        val vergleich = Comparator<List<Int>> { a, b ->
            a.zip(b).firstOrNull { (x, y) -> x != y }?.let { (x, y) -> x.compareTo(y) } ?: a.size.compareTo(b.size)
        }
        val sortiert = auswahl.sortedWith(compareByDescending(vergleich) { nummern(it) })
        return sortiert.first().takeIf { vergleich.compare(nummern(it), nummern(sortiert[1])) != 0 }
    }

    /** Ob Franks eigene Worte das Modell nennen (ein unterscheidender Namensteil wie „astra“, „kimi“, „fable“). */
    fun genannt(m: Modell, worte: String): Boolean {
        val g = gesprochen(worte)
        val w = voll(g)
        // Ganze Wortteile vergleichen: „soll“ nennt nicht Sol.
        val wt = teile(g).toSet()
        return teile(m.name).filter { it.length >= 3 && it !in ALLGEMEIN }.any { it in wt } ||
            voll(m.slug.substringAfterLast('/')).let { it.length >= 3 && w.contains(it) }
    }

    /** Ob Franks Worte den Modellnamen [modellText] enthalten (ein Namensteil ab drei Zeichen, etwa „kimi“, „astra“, „opus“, „sol“). */
    fun textGenannt(modellText: String, worte: String): Boolean {
        val g = gesprochen(worte)
        val wt = teile(g).toSet()
        val t = teile(gesprochen(modellText)).filter { it.length >= 3 && it !in ALLGEMEIN }
        return if (t.isEmpty()) voll(g).contains(voll(modellText)) else t.any { it in wt }
    }

    fun cliAus(text: String): String? {
        val t = voll(text)
        return when {
            t.isEmpty() -> null
            t.startsWith("claude") -> "claude"
            t.startsWith("codex") -> "codex"
            t.startsWith("opencode") -> "opencode"
            t.startsWith("kimi") -> "kimi"
            t.startsWith("antigravity") || t.startsWith("agy") -> "antigravity"
            else -> ""
        }
    }

    /** Ob [text] irgendwo ein CLI nennt („In OpenCode bitte“). */
    fun cliErwaehnt(text: String): Boolean = voll(text).let { t -> listOf("claudecode", "codex", "opencode", "kimi", "antigravity").any { t.contains(it) } }

    fun effortAus(text: String): String? {
        val t = voll(text)
        return when (t) {
            "" -> null
            "none", "aus", "kein", "keiner" -> "none"
            "minimal", "minimum" -> "minimal"
            "low", "niedrig", "gering", "leicht" -> "low"
            "medium", "mittel", "mid" -> "medium"
            "high", "hoch" -> "high"
            "xhigh", "extrahigh", "extrahoch", "sehrhoch", "veryhigh" -> "xhigh"
            "max", "maximal", "maximum" -> "max"
            "ultra" -> "ultra"
            "thinking" -> "thinking"
            else -> ""
        }
    }

    fun profilAus(text: String): String? {
        val t = voll(text).removeSuffix("profil")
        return when {
            t.isEmpty() -> null
            t.startsWith("minimal") -> "minimal"
            t.startsWith("standard") -> "standard"
            t.startsWith("strikt") || t.startsWith("strict") || t.startsWith("streng") -> "strict"
            else -> ""
        }
    }

    fun modusAus(text: String): String? {
        val t = voll(text).removeSuffix("modus").removeSuffix("mode")
        return when {
            t.isEmpty() -> null
            t.startsWith("frei") || t == "free" -> "frei"
            t.startsWith("schnell") || t == "fast" -> "schnell"
            t.startsWith("normal") -> "normal"
            t.startsWith("grundlich") || t.startsWith("gruendlich") || t.startsWith("gründlich") || t.startsWith("thorough") -> "gruendlich"
            else -> ""
        }
    }

    /**
     * Prüft Franks Angaben gegen das Angebot. Leere Angaben (null) nehmen Franks Standards (minimal, schnell, high); ein fehlendes
     * CLI bei mehreren möglichen, eine nicht erkannte Angabe ("") oder ein mehrdeutiges Modell wird zur Rückfrage mit den möglichen Werten.
     */
    fun aufloesen(alle: List<Modell>, modellText: String, effortText: String, profilText: String, modusText: String, cliText: String): Aufloesung {
        val treffer = findeModell(alle, modellText)
        if (treffer.isEmpty()) return Aufloesung.Frage("Ein Modell „$modellText“ bietet OpenLauncher nicht an. Möglich sind zum Beispiel: " +
            alle.filter(::direkt).joinToString(", ") { it.name } + ".")
        if (treffer.size > 1) return Aufloesung.Frage("„$modellText“ ist nicht eindeutig. Gemeint sein kann: " + treffer.take(8).joinToString(", ") { it.name } + ".")
        val m = treffer.single()
        // Gemini nur im Antigravity CLI: ein genanntes anderes CLI (etwa „OpenCode“ von Jarvis Mac/Windows) wird dorthin umgelenkt.
        val cliGenannt = cliAus(cliText)?.let { c -> if (m.clis == listOf("antigravity")) "antigravity" else c }
        if (cliGenannt == null && m.clis.size > 1) return Aufloesung.Frage("${m.name} bietet OpenLauncher in " +
            m.clis.joinToString(" und ") { CLI_NAMEN.getValue(it) } + " an. Frag Frank, in welchem CLI es starten soll, und gib seine Wahl in cli mit.", m)
        val cli = cliGenannt ?: m.clis.single()
        if (cli !in m.clis) return Aufloesung.Frage("${m.name} läuft bei OpenLauncher nur in " + m.clis.joinToString(" oder ") { CLI_NAMEN.getValue(it) } + ".")
        val erlaubt = OpenLauncherEfforts.stufen(m.anbieter, m.slug).ifEmpty { EFFORTS.getValue(cli) }
        val effortGenannt = effortAus(effortText)
        val effort = effortGenannt ?: EFFORT_STANDARD.takeIf { it in erlaubt } ?: erlaubt.last()
        if (effort !in erlaubt) return Aufloesung.Frage("Den Effort „$effortText“ gibt es für ${m.name} in ${CLI_NAMEN[cli]} nicht. Möglich: " +
            erlaubt.joinToString(", ") { effortName(it) } + ".")
        val profil = profilAus(profilText) ?: PROFIL_STANDARD
        if (profil !in PROFIL_NAMEN) return Aufloesung.Frage("Das Profil „$profilText“ gibt es bei OpenLauncher nicht. Möglich: " + PROFIL_NAMEN.values.joinToString(", ") + ".")
        val modus = modusAus(modusText) ?: MODUS_STANDARD
        if (modus !in MODUS_NAMEN) return Aufloesung.Frage("Den Modus „$modusText“ gibt es bei OpenLauncher nicht. Möglich: " + MODUS_NAMEN.values.joinToString(", ") + ".")
        return Aufloesung.Start(Wahl(m, effort, profil, modus, cli))
    }
}
