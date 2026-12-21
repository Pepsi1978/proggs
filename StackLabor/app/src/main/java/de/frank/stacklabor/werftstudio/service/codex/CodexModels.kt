package de.frank.stacklabor.werftstudio.service.codex

enum class CodexModel(val apiId: String, private val anzeige: String? = null) {
    ASTRA("gpt-6.3-astra"),
    SOL("gpt-6.2-sol"),
    TERRA("gpt-5.6-terra"),
    LUNA("gpt-6-luna"),
    // Claude-Modelle laufen über einen eigenen Anthropic-API-Schlüssel (wie in Jarvis).
    OPUS("claude-opus-5-6", "Claude Opus 5.6"),
    FABLE("claude-fable-5-2", "Claude Fable 5.2"),
    SONNET("claude-sonnet-5-6", "Claude Sonnet 5.6"),
    HAIKU("claude-haiku-5-5", "Claude Haiku 5.5");

    val istAnthropic: Boolean get() = anzeige != null
    val label: String get() = anzeige ?: "GPT-${apiId.removePrefix("gpt-").substringBeforeLast('-')} ${apiId.substringAfterLast('-').replaceFirstChar(Char::uppercase)}"
    val reasoningEfforts: List<ReasoningEffort>
        get() = if (this in listOf(ASTRA, SOL, TERRA)) ReasoningEffort.entries else ReasoningEffort.entries.filter { it != ReasoningEffort.ULTRA }

    fun normalizeReasoning(value: String?): ReasoningEffort =
        reasoningEfforts.firstOrNull { it.apiValue == value }
            ?: if (this == ASTRA) ReasoningEffort.MEDIUM else ReasoningEffort.HIGH

    companion object {
        fun fromApiId(value: String?): CodexModel = entries.firstOrNull { it.apiId == value } ?: when {
            value?.contains("fable", ignoreCase = true) == true -> FABLE
            value?.contains("opus", ignoreCase = true) == true -> OPUS
            value?.contains("sonnet", ignoreCase = true) == true -> SONNET
            value?.contains("sol", ignoreCase = true) == true -> SOL
            value?.contains("luna", ignoreCase = true) == true -> LUNA
            value?.contains("astra", ignoreCase = true) == true -> ASTRA
            else -> TERRA
        }
    }
}

enum class ReasoningEffort(val apiValue: String, val label: String) {
    LOW("low", "Niedrig"),
    MEDIUM("medium", "Mittel"),
    HIGH("high", "Hoch"),
    XHIGH("xhigh", "Sehr hoch"),
    MAX("max", "Maximal"),
    ULTRA("ultra", "Ultra"),
}

enum class CodexErrorKind { REAUTH, QUOTA, NETWORK }

class CodexException(
    val kind: CodexErrorKind,
    message: String,
    cause: Throwable? = null,
    val retryable: Boolean = false,
    val retryAfterSeconds: Long? = null,
) : Exception(message, cause)

data class CodexGoal(val id: String, val rank: Int, val text: String)

enum class CodexEvaluationScope { STACK, DAY }

data class CodexEvaluationRequest(
    val evaluationId: String,
    val contextJson: String,
    val goals: List<CodexGoal>,
    val supplementIds: Set<String>,
    val questionIds: Set<String>,
    val scope: CodexEvaluationScope,
    val model: CodexModel = CodexModel.TERRA,
    val reasoningEffort: ReasoningEffort = ReasoningEffort.HIGH,
)

enum class CellEffect(val wireValue: String) { SUPPORTS("stuetzt"), DISRUPTS("stoert") }

data class EvaluationCell(
    val supplementId: String,
    val goalId: String,
    val effect: CellEffect,
    val strength: Int,
    val reason: String,
)

enum class CompetitionType(val wireValue: String) { ABSORPTION("aufnahme"), EFFECT("wirkung"), TIMING("zeitpunkt") }

data class Competition(
    val supplementAId: String,
    val supplementBId: String,
    val type: CompetitionType,
    val severity: Int,
    val reason: String,
)

data class QuestionAnswer(val questionId: String, val text: String)

data class CodexEvaluation(
    val cells: List<EvaluationCell>,
    val competitions: List<Competition>,
    val answers: List<QuestionAnswer>,
    val narrative: String,
    val notices: List<String>,
)

sealed interface CodexEvaluationOutcome {
    data class Success(val evaluation: CodexEvaluation) : CodexEvaluationOutcome
    data class InvalidJson(
        val preservedNarrative: String,
        val rawOutput: String,
        val reason: String,
    ) : CodexEvaluationOutcome
}

sealed interface CodexStreamEvent {
    data class Stage(val text: String) : CodexStreamEvent
    data class RawDelta(val text: String) : CodexStreamEvent
    data class NarrativeDelta(val text: String) : CodexStreamEvent
    data object NetworkRetry : CodexStreamEvent
}
