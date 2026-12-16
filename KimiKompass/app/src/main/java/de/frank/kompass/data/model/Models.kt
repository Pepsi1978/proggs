package de.frank.kompass.data.model

import de.frank.kompass.AppProfil

/** Die fünf Bereiche, die unten in der Leiste stehen. Der Titel des Panel-Bereichs kommt aus [AppProfil]. */
enum class Bereich(val id: String, val titel: String) {
    SLASH("slash", "Slash-Befehle"),
    CONFIG("config", "Config"),
    PANEL("panel", AppProfil.PANEL_TITEL),
    PRAXIS("praxis", "Best Practices"),
    CHAT("chat", "Chat"),
    ;

    companion object {
        fun fromId(value: String): Bereich = entries.firstOrNull { it.id == value } ?: SLASH
    }
}

/**
 * Was in eine Sicherung kommt — jeder Punkt einzeln abwählbar.
 *
 * Die drei Wissensbereiche werden VOLLSTÄNDIG gesichert, nicht nur der selbst erarbeitete
 * Anteil. Das ist der Unterschied zu früher: Wer den Aktualisieren-Knopf benutzt hat, trägt
 * einen neueren Stand in der Datenbank als in der mitgelieferten Wissensbasis der App — auf
 * einem zweiten Gerät stand ohne das wieder nur der Auslieferungsstand.
 */
enum class SicherungsTeil(
    override val id: String,
    override val titel: String,
    override val erklaerung: String,
) : de.frank.module.sicherung.SicherungsTeil {
    SLASH("slash", "Slash-Befehle", "Der ganze Befehlskatalog mit allen Erklärungen."),
    CONFIG("config", "Config-Einstellungen", "Alle Einträge des Config-Bereichs."),
    PANEL("panel", AppProfil.PANEL_TITEL_LANG, "Alle Einträge des Bereichs „${AppProfil.PANEL_TITEL}“."),
    PRAXIS("praxis", "Best Practices", "Alle Praxisartikel."),
    FRAGEN("fragen", "Eigene Fragen", "Die selbst gestellten Fragen samt Antworten."),
    GESPRAECHE("gespraeche", "Gespräche", "Die Chats mit ihren Nachrichten."),
    ;

    /** Der Wissensbereich dahinter, oder null bei den eigenen Inhalten. */
    val bereich: Bereich? get() = when (this) {
        SLASH -> Bereich.SLASH
        CONFIG -> Bereich.CONFIG
        PANEL -> Bereich.PANEL
        PRAXIS -> Bereich.PRAXIS
        FRAGEN, GESPRAECHE -> null
    }

    companion object {
        fun fromId(value: String): SicherungsTeil? = entries.firstOrNull { it.id == value }

        /** Ohne eigene Wahl kommt alles mit — eine halbe Sicherung überrascht sonst später. */
        val ALLE: Set<SicherungsTeil> get() = entries.toSet()
    }
}

/** Anbieter, der einen Text vorliest. */
enum class TtsAnbieter(val id: String, val label: String) {
    GOOGLE("google", "Google Chirp 3 HD"),
    EDGE("edge", "Microsoft Edge"),
    QWEN("qwen", "Alibaba (eigene Stimme)"),
    GEMINI_FLASH("gemini_flash", "Gemini 3.8 Flash TTS"),
    GEMINI_LITE("gemini_lite", "Gemini 3.8 Flash-Lite TTS"),
    AZURE("azure_neural", "Azure Neural"),
    ;

    companion object {
        fun fromId(value: String): TtsAnbieter = entries.firstOrNull { it.id == value } ?: GOOGLE
    }
}

enum class Geschlecht { WEIBLICH, MAENNLICH }

data class Stimme(
    val id: String,
    val name: String,
    val geschlecht: Geschlecht,
)

/** Ein Modell, das die Fragen beantwortet. Codex kennt Astra, Sol, Terra und Luna. */
data class KiModell(
    val label: String,
    val apiId: String,
) {
    companion object {
        /**
         * Die heute bekannten Modelle. Kommen später neue dazu, trägt der Nutzer sie in den
         * Einstellungen als eigenen Eintrag nach — die Liste ist deshalb bewusst nur der
         * Startbestand und keine abgeschlossene Aufzählung.
         */
        val bekannt = listOf(
            KiModell("GPT-6.2 Sol", "gpt-6.2-sol"),
            KiModell("GPT-5.6 Terra", "gpt-5.6-terra"),
            KiModell("GPT-6 Luna", "gpt-6-luna"),
            KiModell("GPT-6.3 Astra", "gpt-6.3-astra"),
        )
        val standard = bekannt[1]

        fun aktuelleId(id: String): String = when {
            // Alte Fable-Wahl zieht auf das aktuelle Fable um.
            id.startsWith("claude-fable", ignoreCase = true) -> "claude-fable-5-2"
            id.startsWith("claude-", ignoreCase = true) -> id
            id in bekannt.map { it.apiId } -> id
            id.contains("sol", ignoreCase = true) -> "gpt-6.2-sol"
            id.contains("luna", ignoreCase = true) -> "gpt-6-luna"
            id.contains("astra", ignoreCase = true) -> "gpt-6.3-astra"
            else -> standard.apiId
        }
    }
}

enum class Denktiefe(val label: String, val apiValue: String) {
    LOW("Niedrig", "low"),
    MEDIUM("Mittel", "medium"),
    HIGH("Hoch", "high"),
    XHIGH("Sehr hoch", "xhigh"),
    MAX("Maximal", "max"),
    ULTRA("Ultra", "ultra"),
    ;

    companion object {
        // Lokaler Codex-Modellkatalog vom 07.09.2026; eigene Modelle behalten die bisherigen Stufen.
        fun fuerModell(modellId: String): List<Denktiefe> = when (modellId) {
            "gpt-6.3-astra", "gpt-6.2-sol", "gpt-5.6-terra" -> entries
            else -> entries.filter { it != ULTRA }
        }

        fun fromValue(value: String, modellId: String): Denktiefe =
            fuerModell(modellId).firstOrNull { it.apiValue.equals(value.trim(), ignoreCase = true) } ?: MEDIUM
    }
}
