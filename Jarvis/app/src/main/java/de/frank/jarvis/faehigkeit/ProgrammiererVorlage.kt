package de.frank.jarvis.faehigkeit

import de.frank.jarvis.data.RECHNER_NAMEN

/**
 * Auftragseinstieg in der Eingabeblase; Frank ergänzt die Aufgabe und sendet selbst. Über den Programmierbutton wählt er vorher
 * das Modell ([VORSPANN_OPUS], [VORSPANN_SOL]), das dann für diesen Auftrag verbindlich gilt ([modell]); der Senden-Knopf eines
 * Prompts nimmt [VORSPANN] und die Modellfrage kommt nach dem Absenden.
 * Gesendet geht der Text den normalen Weg zu Jarvis, der ihn mit [hinweis] als neuen Auftrag über `programmieren` übergibt
 * (App-Erkennung, Rückfragen und Review wie bei jedem Programmierauftrag). Rein und ohne Android (ProgrammiererVorlageTest).
 */
object ProgrammiererVorlage {
    const val VORSPANN = "Übergib bitte folgende Aufgabe an den Programmierer:"
    const val VORSPANN_OPUS = "Übergib bitte folgende Aufgaben an den Programmierer mit dem Modell Opus 5.6:"
    const val VORSPANN_SOL = "Übergib bitte folgende Aufgaben an den Programmierer mit dem Modell Sol 6.2:"
    const val VORSPANN_KIMI = "Übergib bitte folgende Aufgaben an den Programmierer mit dem Modell Kimi K3.1 Pro:"
    const val VORSPANN_NEON = "Übergib bitte folgende Aufgaben an den Programmierer mit dem Modell Gemini 4 Neon:"
    /** Einstieg des früheren Argon-Knopfs: gespeicherte Prompts und ältere JarvisMac/JarvisWindows senden ihn weiter. */
    const val VORSPANN_ARGON = "Übergib bitte folgende Aufgaben an den Programmierer mit dem Modell Gemini 4 Argon:"

    const val MODELL_OPUS = "opus"
    const val MODELL_SOL = "sol"
    const val MODELL_KIMI = "kimi"
    const val MODELL_NEON = "neon"
    /** Früherer vierter Knopf (bis 23.11.2026, jetzt Gemini 4 Neon): gespeicherte Karten mit diesem Wert starten weiter Gemini 4 Argon. */
    const val MODELL_ARGON = "argon"
    /** Fünfter Knopf der Vorwahl: öffnet die Vollbildauswahl; kein Modell und deshalb nicht in [MODELL_OPTIONEN] (alte Karten fallen darauf zurück). */
    const val OPENLAUNCHER = "openlauncher"
    /** Steht im Einstieg, wenn OpenLauncher dem Modell keine Effort-Stufe anbietet (Wortlaut wie im OpenLauncher). */
    const val OHNE_EFFORT = "ohne Stufe"

    /** Ein Modellknopf. [katalogName]: startet über das OpenLauncher-Angebot (Minimalprofil, Schnellmodus, Effort High) mit [cli] (Franks Standard vom 31.10.2026) oder einem der [clis], wenn Frank es nennt. */
    private data class KnopfModell(val wert: String, val label: String, val vorspann: String, val katalogName: String? = null, val cli: String? = null, val clis: List<String>, val alt: Boolean = false)
    private val KNOPF_MODELLE = listOf(
        KnopfModell(MODELL_OPUS, "Opus 5.6", VORSPANN_OPUS, clis = listOf("claude")),
        KnopfModell(MODELL_SOL, "Sol 6.2", VORSPANN_SOL, clis = listOf("codex", "opencode")),
        KnopfModell(MODELL_KIMI, "Kimi K3.1 Pro", VORSPANN_KIMI, "Kimi K3.1 Pro", "opencode", clis = listOf("opencode", "kimi")),
        // Gemini nur im Antigravity CLI (Frank, 23.11.2026): keine CLI-Knöpfe, direkt die Review-Frage.
        KnopfModell(MODELL_NEON, "Gemini 4 Neon", VORSPANN_NEON, "Gemini 4 Neon", "antigravity", clis = listOf("antigravity")),
        // Kein Knopf mehr, aber alte Einstiege und gespeicherte Karten mit „argon“ bleiben gültig.
        KnopfModell(MODELL_ARGON, "Gemini 4 Argon", VORSPANN_ARGON, "Gemini 4 Argon", "antigravity", clis = listOf("antigravity"), alt = true),
    )

    /** Einstieg, den der Programmierbutton sofort setzt: ohne Wahl gilt Opus 5.6 in Claude Code (Frank, 21.11.2026). */
    val STANDARD_EINSTIEG: String get() = vorspannFuer(MODELL_OPUS, "claude")

    /** Wert und Beschriftung der Modellknöpfe, für Vorwahl und Karte dieselbe Reihenfolge. */
    val MODELL_OPTIONEN = KNOPF_MODELLE.filterNot { it.alt }.map { it.wert to it.label }

    /** Die Knöpfe des Programmierbuttons: die vier Modelle und danach die Vollbildauswahl. */
    val VORWAHL_OPTIONEN = MODELL_OPTIONEN + (OPENLAUNCHER to "OpenLauncher")

    /** Beschriftung wie im OpenLauncher; nur auf den Schnellwahlknöpfen heißt OpenCode „OpenCode CLI“. */
    private val CLI_KNOPF = OpenLauncherKatalog.CLI_NAMEN + ("opencode" to "OpenCode CLI")
    private fun cliEinstieg(k: KnopfModell, cli: String) =
        k.vorspann.removeSuffix(":") + (if (cli == "claude") " in " else " im ") + CLI_KNOPF.getValue(cli) + ":"

    /** Wert und Beschriftung der CLIs, die OpenLauncher dem Knopf [modell] anbietet; der erste ist der Standard. */
    fun cliOptionen(modell: String): List<Pair<String, String>> =
        KNOPF_MODELLE.firstOrNull { it.wert == modell }?.clis.orEmpty().map { it to CLI_KNOPF.getValue(it) }

    /** Review-Werte der Vorwahl (gleich wie in ProgrammierFaehigkeit): nein, standard, gruendlich, sehr_ausfuehrlich. */
    const val REVIEW_NEIN = "nein"
    const val REVIEW_STANDARD = "standard"
    const val REVIEW_GRUENDLICH = "gruendlich"
    const val REVIEW_SEHR_AUSFUEHRLICH = "sehr_ausfuehrlich"
    /** Zusatz vor dem Doppelpunkt des Einstiegs je Review-Wahl (Antigravity, Franks Wunsch vom 23.11.2026: Wahl vor dem Absenden). */
    private val REVIEW_ZUSATZ = linkedMapOf(
        REVIEW_NEIN to ", ohne Code-Review",
        REVIEW_STANDARD to ", mit Code-Review Standard",
        REVIEW_GRUENDLICH to ", mit gründlichem Code-Review (bis 35 Befunde)",
        REVIEW_SEHR_AUSFUEHRLICH to ", mit maximalem Code-Review (bis 50 Befunde)",
    )
    /** Gespeicherte Einstiege bis 1.8.1156 gelten weiter. */
    private const val REVIEW_ZUSATZ_ALT = ", mit sehr ausführlichem Code-Review (bis 100 Findings)"
    const val REVIEW_FRAGE = "Soll nach der Programmierung ein Code-Review durchgeführt werden?"
    const val REVIEW_UMFANG_FRAGE = "Wie ausführlich? Gründlich = bis zu 35, maximal = bis zu 50 Befunde."
    val REVIEW_OPTIONEN = listOf("ja" to "Ja", REVIEW_NEIN to "Nein")
    val REVIEW_UMFANG_OPTIONEN = listOf(REVIEW_STANDARD to "Standard", REVIEW_GRUENDLICH to "Gründlich", REVIEW_SEHR_AUSFUEHRLICH to "Maximal")

    /** Fragt der Programmierbutton nach Modell und CLI noch das Review? Nur im Antigravity CLI (die Sitzung kann nicht selbst fragen). */
    fun reviewVorwahl(cli: String): Boolean = OpenLauncherKatalog.cliAus(cli) == "antigravity" || cli == "antigravity"

    private fun mitReview(einstieg: String, review: String) = einstieg.removeSuffix(":") + REVIEW_ZUSATZ.getValue(review) + ":"

    /** Einstieg je Modell und gewähltem CLI → (Modell, CLI); bei Antigravity auch je Review-Wahl. */
    private val REVIEW_EINSTIEGE: Map<String, Triple<String, String, String>> =
        KNOPF_MODELLE.flatMap { k -> k.clis.filter { reviewVorwahl(it) }.flatMap { c -> REVIEW_ZUSATZ.keys.map { r -> mitReview(cliEinstieg(k, c), r) to Triple(k.wert, c, r) } +
            (cliEinstieg(k, c).removeSuffix(":") + REVIEW_ZUSATZ_ALT + ":" to Triple(k.wert, c, REVIEW_SEHR_AUSFUEHRLICH)) } }.toMap()
    private val CLI_EINSTIEGE: Map<String, Pair<String, String>> =
        KNOPF_MODELLE.flatMap { k -> k.clis.map { cliEinstieg(k, it) to (k.wert to it) } }.toMap() +
            REVIEW_EINSTIEGE.mapValues { (_, t) -> t.first to t.second } +
            // Gespeicherte Einstiege „Gemini 4 Neon/Argon im OpenCode CLI“ (bis 1.8.937) gelten weiter, jetzt im Antigravity CLI.
            KNOPF_MODELLE.filter { it.clis == listOf("antigravity") }.associate { cliEinstieg(it, "opencode") to (it.wert to "antigravity") }

    /** Der Einstieg zum Knopf [modell] im [cli] mit der Review-Wahl [review] (nein, standard, gruendlich, sehr_ausfuehrlich). */
    fun vorspannFuer(modell: String, cli: String, review: String): String = mitReview(vorspannFuer(modell, cli), review)

    /** Die im Einstieg per Knopf gewählte Review-Wahl (nein, standard, gruendlich, sehr_ausfuehrlich); null ohne. */
    fun review(text: String): String? = einstiegOhneRechner(text)?.let { v ->
        REVIEW_EINSTIEGE[v]?.third ?: FREI.find(v)?.groupValues?.get(8)?.let { z -> REVIEW_ZUSATZ.entries.firstOrNull { it.value == z }?.key ?: REVIEW_SEHR_AUSFUEHRLICH.takeIf { z == REVIEW_ZUSATZ_ALT } }
    }

    /** Der Einstieg zum Knopf [modell] mit gewähltem [cli]. */
    fun vorspannFuer(modell: String, cli: String): String {
        val k = KNOPF_MODELLE.firstOrNull { it.wert == modell } ?: throw IllegalArgumentException("Unbekanntes Modell: $modell")
        require(cli in k.clis) { "CLI $cli passt nicht zu $modell" }
        return cliEinstieg(k, cli)
    }

    /** Alles, was Frank in der Vollbildauswahl gewählt hat, in den Worten von OpenLauncher. */
    data class FreieWahl(val modell: String, val anbieter: String, val slug: String, val effort: String, val profil: String, val modus: String, val cli: String)

    private const val EINSTIEG_MODELL = "Übergib bitte folgende Aufgaben an den Programmierer mit dem Modell "
    private val FREI = Regex("^" + Regex.escape(EINSTIEG_MODELL) + "(.+) von ([^,\\n]+?) \\(([^\\n]*?)\\), Effort ([^,\\n]+), Profil ([^,\\n]+), Modus ([^,\\n]+), CLI ([^:,\\n]+)(, (?:ohne|mit) [^:\\n]*Code-Review[^:\\n]*)?:")

    /** Der Einstieg der Vollbildauswahl; [freieWahl] liest ihn beim Senden wieder aus. */
    fun vorspannFrei(w: FreieWahl, review: String? = null) = "$EINSTIEG_MODELL${w.modell} von ${w.anbieter} (${w.slug}), Effort ${w.effort}, Profil ${w.profil}, Modus ${w.modus}, CLI ${w.cli}" +
        (review?.let { REVIEW_ZUSATZ.getValue(it) }.orEmpty()) + ":"

    /** Die Angaben aus dem Einstieg der Vollbildauswahl; null bei jedem anderen Text. */
    fun freieWahl(text: String): FreieWahl? = einstiegOhneRechner(text)?.let { FREI.find(it) }?.groupValues?.let { FreieWahl(it[1], it[2], it[3], it[4], it[5], it[6], it[7]) }

    /** Das im Einstieg gewählte CLI eines Modellknopfs; null ohne CLI im Einstieg. */
    fun cli(text: String): String? = einstiegOhneRechner(text)?.let { CLI_EINSTIEGE[it]?.second }

    fun katalogName(modell: String): String? = KNOPF_MODELLE.firstOrNull { it.wert == modell }?.katalogName
    fun katalogCli(modell: String): String? = KNOPF_MODELLE.firstOrNull { it.wert == modell }?.cli

    /** Das CLI zum Knopf: Ein anderes angebotenes nur, wenn [gegeben] es nennt und Franks [worte] es ausdrücklich enthalten; der Modellname allein („Kimi“) zählt nicht. */
    fun katalogCliFuer(modell: String, gegeben: String, worte: String): String? {
        val knopf = KNOPF_MODELLE.firstOrNull { it.wert == modell } ?: return null
        val wunsch = OpenLauncherKatalog.cliAus(gegeben)
        val genannt = when (wunsch) {
            "kimi" -> Regex("(?i)kimi\\s*(code\\s*)?cli")
            "opencode" -> Regex("(?i)open\\s*code")
            "antigravity" -> Regex("(?i)antigravity|\\bagy\\b")
            else -> null
        }
        return if (wunsch != null && wunsch in knopf.clis && genannt?.containsMatchIn(worte) == true) wunsch else knopf.cli
    }

    private val ALLE = listOf(VORSPANN) + KNOPF_MODELLE.map { it.vorspann } + CLI_EINSTIEGE.keys

    /** Alter Einstieg „… Modell Sol 6.1“ bzw. „… Modell Opus 5.5“ (gespeicherte Prompts, ältere JarvisMac/JarvisWindows) zählt als Sol 6.2 bzw. Opus 5.6; gleich lang, deshalb schneiden [aufgabe] und [entfernen] per Länge. */
    private fun altSol(t: String) = when {
        t.startsWith(EINSTIEG_MODELL + "Sol 6.1") -> EINSTIEG_MODELL + "Sol 6.2" + t.drop(EINSTIEG_MODELL.length + 7)
        t.startsWith(EINSTIEG_MODELL + "Opus 5.5") -> EINSTIEG_MODELL + "Opus 5.6" + t.drop(EINSTIEG_MODELL.length + 8)
        else -> t
    }

    private fun einstiegIn(t: String): String? = ALLE.firstOrNull { t.startsWith(it) } ?: FREI.find(t)?.value

    /** Vor dem Absenden gewählter Rechner, zuletzt vor dem Doppelpunkt des Einstiegs („…, Rechner Power-PC:“); er gilt nur für diesen Auftrag. */
    private val RECHNER = Regex("^(" + Regex.escape(EINSTIEG_MODELL) + "[^\\n]*?), Rechner (" + RECHNER_NAMEN.values.joinToString("|") { Regex.escape(it) } + "):")

    /** Einstieg ohne den Rechner und die Kennung des Rechners; null, wenn [text] keinen Einstieg mit Rechner hat (auch wenn die Aufgabe selbst so klingt). */
    private fun mitRechnerIn(text: String): Pair<String, String>? = RECHNER.find(altSol(text.trimStart()))?.let { m ->
        val einstieg = m.groupValues[1] + ":"
        if (einstiegIn(einstieg) == einstieg) einstieg to RECHNER_NAMEN.entries.first { it.value == m.groupValues[2] }.key else null
    }

    private fun einstiegOhneRechner(text: String): String? = mitRechnerIn(text)?.first ?: einstiegIn(altSol(text.trimStart()))

    /** Der im Einstieg gewählte Rechner (mac, windows, power, server); null ohne Wahl. */
    fun rechner(text: String): String? = mitRechnerIn(text)?.second

    private val RECHNER_WORTE = mapOf(
        "mac" to "(?:mac(?:book)?)", "windows" to "(?:windows(?:[- ]?(?:pc|laptop|rechner))?|laptop|hp(?:[- ]?laptop)?)",
        "power" to "(?:power(?:[- ]?(?:pc|rechner))?)", "server" to "(?:(?:hostinger[- ]?)?server|hostinger|konsole)", "cloud" to "(?:cloud)",
        "pc" to "(?:pc|rechner|computer)",
    ).mapValues { (_, name) ->
        // Als Ort genannt („nimm den Mac“, „auf dem Power-PC“, nur „Mac“), nicht als Gegenstand der Aufgabe („die Windows-Version“, „in der Mac-App“).
        Regex("(?i)(?:^|(?<!\\p{L})(?:nimm|nutze|auf|am|an|beim|zum|mit|doch|lieber|dann|statt\\p{L}*)\\s+)(?:(?:dem|den|der|die|das|meine[mnr]?|eine[mn])\\s+)?" + name +
            "(?![\\p{L}\\d])(?!\\s*-?\\s*(?:version|app|fassung|variante|ausgabe|programm|seite|teil))")
    }
    private val EGAL_WO = Regex("(?i)(?<!\\p{L})(?:egal|irgendein\\p{L}*|automatisch|beliebig\\p{L}*|ander(?:e[nrsm]?)\\s+(?:rechner|pc|computer))(?!\\p{L})")

    /** Lenkt Frank mit [worte] selbst auf [ziel] um (vom Modell gelesen: Rechner, server, cloud, pc oder automatisch)? Dann [ziel], sonst null. */
    fun umlenkung(ziel: String, worte: String): String? =
        ziel.takeIf { if (it == "automatisch") EGAL_WO.containsMatchIn(worte) else RECHNER_WORTE[it]?.containsMatchIn(worte.trim()) == true }

    /** [einstieg] mit dem gewählten Rechner [kennung]. */
    fun mitRechner(einstieg: String, kennung: String): String = einstieg.removeSuffix(":") + ", Rechner " + RECHNER_NAMEN.getValue(kennung) + ":"

    /** Der Einstieg samt Rechner, mit dem [text] beginnt; null, wenn keiner. */
    fun vorspannIn(text: String): String? = mitRechnerIn(text)?.let { (einstieg, rechner) -> mitRechner(einstieg, rechner) } ?: einstiegIn(altSol(text.trimStart()))

    /** Beginnt [text] mit einem Auftragseinstieg? */
    fun aktiv(text: String): Boolean = vorspannIn(text) != null

    /** Der Einstieg zum per Knopf gewählten [modell] (siehe [MODELL_OPTIONEN]); ein unbekannter Wert darf nie still zu einem verbindlichen Modell werden. */
    fun vorspannFuer(modell: String): String =
        KNOPF_MODELLE.firstOrNull { it.wert == modell }?.vorspann ?: throw IllegalArgumentException("Unbekanntes Modell: $modell")

    /** Das verbindlich gewählte Modell aus dem Einstieg von [text]; null ohne Modell im Einstieg. */
    fun modell(text: String): String? = einstiegOhneRechner(text).let { v ->
        KNOPF_MODELLE.firstOrNull { it.vorspann == v }?.wert ?: CLI_EINSTIEGE[v]?.first ?: freieWahl(text)?.modell
    }

    /** Der Entwurf mit [vorspann] vorn und Leerzeichen dahinter; schon Getipptes bleibt als Aufgabe dahinter stehen, ein anderer Einstieg weicht. */
    fun einsetzen(entwurf: String, vorspann: String = VORSPANN): String {
        if (entwurf.trimStart().startsWith(vorspann)) return entwurf
        val rest = entfernen(entwurf)
        return if (rest.isBlank()) "$vorspann " else "$vorspann ${rest.trim()}"
    }

    /** Nimmt genau den Einstieg vorn wieder heraus; Getipptes dahinter bleibt unverändert. */
    fun entfernen(entwurf: String): String =
        vorspannIn(entwurf)?.let { entwurf.trimStart().drop(it.length).trimStart() } ?: entwurf

    /** Die Aufgabe hinter dem Einstieg (getrimmt, leer = noch keine); null, wenn [text] nicht mit einem Einstieg beginnt. */
    fun aufgabe(text: String): String? = vorspannIn(text)?.let { text.trimStart().drop(it.length).trim() }

    /** Steht hinter dem Einstieg nichts Inhaltliches (nur Leerzeichen oder Satzzeichen), startet kein Auftrag. */
    fun ohneAufgabe(text: String): Boolean = aufgabe(text)?.none { it.isLetterOrDigit() } == true

    /** Geht zusätzlich ans Modell, damit der Wunsch zuverlässig als Programmierauftrag übergeben und nicht im Chat beantwortet wird. */
    const val HINWEIS = "\n\n(Frank hat das über den Menüpunkt „Programmierer“ gestellt: Der Text nach dem Doppelpunkt ist ausdrücklich ein NEUER " +
        "Programmierauftrag. Übergib ihn mit programmieren, vollständig ausformuliert mit allem Wissen aus dem Gespräch; beantworte oder " +
        "programmiere ihn nicht selbst und nimm nicht programmier_nachtrag, außer Frank verlangt darin ausdrücklich einen Nachtrag. " +
        "Leite die App aus Auftrag und Gespräch ab; nennt Frank keine, lass app weg und frag nicht danach: Der Auftrag geht trotzdem sofort raus. " +
        "Nennt Frank ein Modell (auch gesprochen, etwa „Chemica 3.1 Pro“ für Kimi K3.1 Pro), Effort, Profil, Modus oder CLI, gib genau das in modell, " +
        "effort, profil, modus und cli mit; dann fragt Jarvis nicht nach Opus oder Sol.)"

    /** Aufträge aus dem Drucker-Skill gehen wörtlich weiter: Die DRUCKER-ID und der Absatz zum Rückweg sind Teil des Auftrags. */
    private const val DRUCKER_HINWEIS = "\n\n(Dieser Auftrag kommt fertig aus dem Drucker-Skill und geht an den CAD Skill am Rechner: Übergib den Text nach dem Doppelpunkt " +
        "WÖRTLICH und vollständig als auftrag, samt der Zeile „DRUCKER-ID“ und dem Absatz „Rückweg“; nichts kürzen, nichts umformulieren, app weglassen. " +
        "Das ist eine Ausnahme von „keine Lösungswege“.)"

    /** [HINWEIS] für [text]; steht das Modell im Einstieg, gilt es verbindlich und jede Frage danach entfällt. */
    fun hinweis(text: String): String = HINWEIS + (if (HandyUse.druckerAuftrag(text)) DRUCKER_HINWEIS else "") + (freieWahl(text)?.let {
        "\n\n(Frank hat in der OpenLauncher-Auswahl alles schon gewählt, es gilt verbindlich für diesen Auftrag: modell=${it.modell}, effort=${it.effort}, profil=${it.profil}, modus=${it.modus}, cli=${it.cli}. " +
            "Das geht der Regel oben vor: Jarvis übernimmt diese Angaben selbst aus dem Einstieg. Frag nichts davon nach und nimm nichts anderes.)"
    } ?: modell(text)?.let { m ->
        val gewaehlt = cli(text)
        "\n\n(Frank hat das Modell schon per Knopf gewählt, es gilt verbindlich für diesen Auftrag: modell=${katalogName(m) ?: m}" + (gewaehlt?.let { ", cli=$it" }.orEmpty()) +
            ". Das geht der Regel oben zum genannten Modell vor: Frag nicht nach dem Modell" + (if (gewaehlt != null) " oder dem CLI" else "") + " und nimm kein anderes; Effort, Profil und Modus nur, wenn Frank sie nennt.)"
    }.orEmpty()) + review(text)?.let {
        "\n\n(Auch das Code-Review hat Frank schon per Knopf gewählt: " + (if (it == REVIEW_NEIN) "review=false" else "review=true, review_umfang=$it") +
            ". Jarvis übernimmt es selbst aus dem Einstieg; frag Frank nicht nach dem Review oder dessen Umfang, sondern rufe programmieren sofort auf.)"
    }.orEmpty() + rechner(text)?.let {
        "\n\n(Auch den Rechner hat Frank schon per Knopf gewählt, er gilt verbindlich für diesen Auftrag: ziel=$it. Frag nicht danach und nimm keinen anderen.)"
    }.orEmpty()
}
