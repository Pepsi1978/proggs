package de.frank.jarvis.auth

/** Wer das Modell rechnet: OpenAI über das ChatGPT-Konto oder Anthropic über einen eigenen API-Schlüssel. */
enum class KiAnbieter(val label: String) { OPENAI("OpenAI"), ANTHROPIC("Anthropic") }

enum class CodexModel(val label: String, val apiId: String, val anbieter: KiAnbieter = KiAnbieter.OPENAI) {
    // GPT-6.3 Astra ersetzt 6.2 Astra (Franks Wahl vom 11.12.2026). Der Enum-Name ASTRA bleibt, damit eine gespeicherte Wahl mitwandert.
    ASTRA("GPT-6.3 Astra", "gpt-6.3-astra"),
    SOL("GPT-6.2 Sol", "gpt-6.2-sol"),
    LUNA("GPT-6 Luna", "gpt-6-luna"),
    TERRA("GPT-6.1 Terra", "gpt-6.1-terra"),
    OPUS("Claude Opus 5.6", "claude-opus-5-6", KiAnbieter.ANTHROPIC),
    FABLE("Claude Fable 5.2", "claude-fable-5-2", KiAnbieter.ANTHROPIC),
    SONNET("Claude Sonnet 5.6", "claude-sonnet-5-6", KiAnbieter.ANTHROPIC),
    HAIKU("Claude Haiku 5.5", "claude-haiku-5-5", KiAnbieter.ANTHROPIC),
    ;

    val istAnthropic: Boolean get() = anbieter == KiAnbieter.ANTHROPIC

    /** Anthropic kennt die Stufen low bis max, aber kein Ultra. */
    val supportedEfforts: List<ReasoningEffort>
        get() = when (this) {
            ASTRA, SOL, TERRA -> ReasoningEffort.entries.toList()
            LUNA, OPUS, FABLE, SONNET, HAIKU -> ReasoningEffort.entries.filter { it != ReasoningEffort.ULTRA }
        }

    fun normalizeEffort(effort: ReasoningEffort): ReasoningEffort =
        effort.takeIf { it in supportedEfforts } ?: ReasoningEffort.MEDIUM

    companion object {
        /** Gespeicherte Kennung eines abgelösten Modells auf den heutigen Eintrag; alle anderen bleiben unverändert. */
        fun aktuelleId(id: String): String = when (id) {
            "gpt-5.6-terra" -> TERRA.apiId
            "gpt-6.1-sol", "gpt-6-sol" -> SOL.apiId
            "gpt-6-astra", "gpt-6.2-astra" -> ASTRA.apiId
            "claude-fable-5", "claude-fable-5-1" -> FABLE.apiId
            // Claude Opus/Sonnet 5.6 ersetzen 5.5 (21.12.2026); die Enum-Namen OPUS und SONNET bleiben, damit eine gespeicherte Wahl mitwandert.
            "claude-opus-5-5" -> OPUS.apiId
            "claude-sonnet-5-5" -> SONNET.apiId
            else -> id
        }

        fun fromLabel(value: String): CodexModel = entries.firstOrNull {
            it.label.equals(value.trim(), ignoreCase = true) || it.apiId.equals(value.trim(), ignoreCase = true)
        } ?: when {
            value.contains("fable", ignoreCase = true) -> FABLE
            value.contains("opus", ignoreCase = true) -> OPUS
            value.contains("sonnet", ignoreCase = true) -> SONNET
            value.contains("sol", ignoreCase = true) -> SOL
            value.contains("luna", ignoreCase = true) -> LUNA
            value.contains("astra", ignoreCase = true) -> ASTRA
            else -> TERRA
        }

        fun von(anbieter: KiAnbieter): List<CodexModel> = entries.filter { it.anbieter == anbieter }
    }
}

/** [label] ist der OpenAI-Name; [anthropicLabel] der Name in der Claude-App (Niedrig, Mittel, Hoch, Extra hoch, Maximal). Anzeigen über [titel]. */
enum class ReasoningEffort(val label: String, val apiValue: String, val anthropicLabel: String = label) {
    LOW("Niedrig", "low"),
    MEDIUM("Mittel", "medium"),
    HIGH("Hoch", "high"),
    XHIGH("Sehr hoch", "xhigh", "Extra hoch"),
    MAX("Maximal", "max"),
    ULTRA("Ultra", "ultra"),
    ;

    /** Anzeigename je Modell; ohne Modell der OpenAI-Name. */
    fun titel(modell: CodexModel?): String = if (modell?.istAnthropic == true) anthropicLabel else label

    companion object {
        fun fromLabel(value: String): ReasoningEffort = entries.firstOrNull {
            it.label.equals(value.trim(), ignoreCase = true) || it.anthropicLabel.equals(value.trim(), ignoreCase = true) ||
                it.apiValue.equals(value.trim(), ignoreCase = true)
        } ?: MEDIUM
    }
}

enum class QuestionPerspective(val id: String, val label: String) {
    FIRST_PERSON("first_person", "Ich-Person"),
    SECOND_PERSON("second_person", "Du-Person"),
    NEUTRAL_PERSON("neutral_person", "Man-Person"),
    ;

    companion object {
        fun fromId(value: String): QuestionPerspective = entries.firstOrNull { it.id == value } ?: SECOND_PERSON
    }
}

data class CodexQuestionRequest(
    val topic: String,
    val introContext: String = "",
    val entranceQuestion: String = "",
    val previousQuestions: List<String> = emptyList(),
    val skillText: String,
    val operatingModeText: String,
    val perspective: QuestionPerspective = QuestionPerspective.SECOND_PERSON,
    val model: CodexModel = CodexModel.TERRA,
    val reasoningEffort: ReasoningEffort = ReasoningEffort.MEDIUM,
)

data class SessionPromptDecision(
    val requiresAnswer: Boolean,
    val question: String,
)

data class CodexQuestion(
    val emoji: String,
    val text: String,
)

data class AuthResult(val email: String?)

data class DeviceAuthInfo(
    val userCode: String,
    val verificationUri: String,
)

enum class AuthErrorKind { REAUTH, QUOTA, NETWORK }

/**
 * @param retryable true bei Störungen, die sich von allein erledigen können (Serverfehler 5xx,
 *        Zeitüberschreitungen). Solche Anfragen werden automatisch wiederholt.
 */
class CodexAuthException(
    val kind: AuthErrorKind,
    message: String,
    cause: Throwable? = null,
    val retryable: Boolean = false,
) : Exception(message, cause)

class QuestionValidationException(message: String) : IllegalArgumentException(message)
