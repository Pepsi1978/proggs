using OpenLauncher.Models;

namespace OpenLauncher.Services;

public static class OpenCodeVariantCatalog
{
    private static readonly string[] WidelySupported = ["low", "medium", "high"];
    private static readonly string[] OpenAiGeneric = ["none", "minimal", "low", "medium", "high", "xhigh"];
    private static readonly string[] Gpt52Plus = ["none", "low", "medium", "high", "xhigh"];
    private static readonly string[] Gpt5Codex3Plus = ["none", "low", "medium", "high", "xhigh"];

    public static IReadOnlyList<string> GetLauncherLevels(ModelEntry model)
    {
        var provider = model.ProviderId.ToLowerInvariant();
        var slug = Normalize(model.Slug);

        return provider switch
        {
            "openai" => GetOpenAiLevels(slug),
            "opencode" => GetOpenCodeZenLevels(slug),
            "nvidia" => GetNvidiaLevels(slug),
            "anthropic" => GetAnthropicLevels(slug),
            "kimi-code-plan-global" => GetKimiLevels(slug),
            "google" => GetGeminiLevels(slug),
            "openrouter" => GetOpenRouterLevels(slug, KnownOpenRouterReasoning(slug)),
            _ => []
        };
    }

    /// <summary>Kimi-Code-Abo: OpenCode und Kimi CLI kennen low/high/max; kimi-for-coding-highspeed hat keine Stufen.</summary>
    private static IReadOnlyList<string> GetKimiLevels(string slug) =>
        slug is "k3.1-pro" or "k3.1-pro-highspeed" or "k3.2-flash" or "k3" or "k3-256k" or "kimi-for-coding" ? ["low", "high", "max"] : [];

    /// <summary>
    /// Antigravity CLI (agy --effort): Gemini 3.8 Flash kennt low/medium/high, Gemini 4 Argon bietet
    /// seit agy 1.5.15 auch Low (agy models, 23.11.2026), ebenso Carbon. Gemini 4 Neon und
    /// Hydrogen kennen low/medium/high/xhigh (agy models, 23.11.2026), ebenso Gemini Helium (19.12.2026).
    /// </summary>
    private static IReadOnlyList<string> GetGeminiLevels(string slug) =>
        slug.StartsWith("gemini-4-neon", StringComparison.Ordinal) || slug.StartsWith("gemini-helium", StringComparison.Ordinal) || slug.StartsWith("gemini-4-hydrogen", StringComparison.Ordinal) ? ["low", "medium", "high", "xhigh"]
        : ["low", "medium", "high"];

    private static IReadOnlyList<string> GetAnthropicLevels(string slug)
    {
        // "claude-opus-5[1m]" waehlt nur das 1M-Kontextfenster desselben Modells — die
        // Effort-Stufen sind identisch, deshalb das Suffix vor dem Vergleich abschneiden.
        if (slug.EndsWith("[1m]", StringComparison.Ordinal)) slug = slug[..^"[1m]".Length];

        if (slug is "claude-opus-5-6" or "claude-opus-5" or "claude-fable-5-2" or "claude-fable-5" or "claude-opus-4-8" or "claude-opus-4-7" or "claude-sonnet-5-6" or "claude-sonnet-5" or "claude-haiku-5-5" or "claude-haiku-4-5")
            return ["low", "medium", "high", "xhigh", "max"];
        if (slug is "claude-opus-4-6" or "claude-sonnet-4-6") return ["low", "medium", "high", "max"];
        if (slug is "claude-opus-4-5") return ["low", "medium", "high"];
        return [];
    }

    public static IReadOnlyList<string> GetOpenRouterLevels(string slug, bool supportsReasoning, bool supportsReasoningEffort = false)
    {
        var id = Normalize(slug);
        if (!supportsReasoning && !supportsReasoningEffort) return [];

        if (IsGlm52(id)) return ["high", "xhigh"];
        if (id.Contains("grok-3-mini", StringComparison.Ordinal)) return ["low", "high"];
        if (id.StartsWith("openai/", StringComparison.Ordinal) || id.Contains("gpt", StringComparison.Ordinal))
            return GetOpenAiCompatibleLevels(id);
        if (supportsReasoningEffort) return WidelySupported;
        if (id.Contains("minimax", StringComparison.Ordinal)) return [];
        if (IsOpenCodeEarlyReturn(id)) return [];
        if (id.Contains("grok", StringComparison.Ordinal)) return [];

        return WidelySupported;
    }

    private static IReadOnlyList<string> GetOpenAiLevels(string slug)
    {
        if (slug is "gpt-6.3-astra" or "gpt-6.2-sol" or "gpt-6.1-terra" or "gpt-5.6-terra") return ["low", "medium", "high", "xhigh", "max", "ultra"];
        if (slug == "gpt-6-luna") return ["low", "medium", "high", "xhigh", "max"];
        if (slug.Contains("-mini", StringComparison.Ordinal) || slug.Contains("-nano", StringComparison.Ordinal)) return [];
        if (slug.Contains("-chat", StringComparison.Ordinal)) return ["medium"];
        if (slug.Contains("pro", StringComparison.Ordinal)) return slug.Contains("gpt-5.", StringComparison.Ordinal)
            ? ["medium", "high", "xhigh"]
            : ["high"];
        if (slug.Contains("codex", StringComparison.Ordinal)) return slug.Contains("gpt-5.3", StringComparison.Ordinal)
            || slug.Contains("gpt-5.4", StringComparison.Ordinal)
            || slug.Contains("gpt-5.5", StringComparison.Ordinal)
                ? Gpt5Codex3Plus
                : WidelySupported;
        // GPT-6 (Astra u.a.) kennt dieselben Effort-Stufen wie die GPT-5.2+-Generation.
        if (slug.StartsWith("gpt-6", StringComparison.Ordinal)) return Gpt52Plus;
        if (slug.StartsWith("gpt-5.1", StringComparison.Ordinal)) return ["none", "low", "medium", "high"];
        if (slug.StartsWith("gpt-5.", StringComparison.Ordinal)) return Gpt52Plus;
        if (slug.StartsWith("gpt-5", StringComparison.Ordinal)) return ["minimal", "low", "medium", "high"];
        return [];
    }

    private static IReadOnlyList<string> GetOpenAiCompatibleLevels(string id)
    {
        var local = id.StartsWith("openai/", StringComparison.Ordinal) ? id["openai/".Length..] : id;
        if (local is "gpt-6.3-astra" or "gpt-6.2-sol" or "gpt-6.1-terra" or "gpt-5.6-terra") return ["low", "medium", "high", "xhigh", "max", "ultra"];
        if (local == "gpt-6-luna") return ["low", "medium", "high", "xhigh", "max"];
        if (local.Contains("-chat", StringComparison.Ordinal)) return ["medium"];
        if (local.Contains("pro", StringComparison.Ordinal)) return local.Contains("gpt-5.", StringComparison.Ordinal)
            ? ["medium", "high", "xhigh"]
            : ["high"];
        if (local.Contains("codex", StringComparison.Ordinal)) return local.Contains("gpt-5.3", StringComparison.Ordinal)
            || local.Contains("gpt-5.4", StringComparison.Ordinal)
            || local.Contains("gpt-5.5", StringComparison.Ordinal)
                ? Gpt5Codex3Plus
                : ["low", "medium", "high", "xhigh"];
        if (local.StartsWith("gpt-6", StringComparison.Ordinal)) return Gpt52Plus;
        if (local.StartsWith("gpt-5.1", StringComparison.Ordinal)) return ["none", "low", "medium", "high"];
        if (local.StartsWith("gpt-5.", StringComparison.Ordinal)) return Gpt52Plus;
        return OpenAiGeneric;
    }

    private static IReadOnlyList<string> GetOpenCodeZenLevels(string slug)
    {
        if (slug == "deepseek-v4.1-flash-free") return ["low", "high", "max"];
        if (slug == "hy4-flash-free") return ["none", "high"];
        if (slug == "muse-ember-1.1-free") return ["minimal", "low", "medium", "high", "xhigh", "max"];
        if (slug == "nemotron-3.5-super-vl-free") return ["none", "minimal", "low", "medium", "high", "xhigh"];
        return [];
    }

    /// <summary>
    /// Stufen der kostenlosen NVIDIA-NIM-Modelle, 1:1 aus deren reasoning_options in models.dev:
    /// "effort" liefert die Stufenliste unveraendert, "toggle" kennt nur Denken an/aus (gleiche
    /// Abbildung fuer Modelle mit einfachem Thinking-Schalter), ohne reasoning_options gibt es keine Wahl.
    /// Modelle ohne Reasoning fallen ueber den Default auf eine leere Liste.
    /// </summary>
    private static IReadOnlyList<string> GetNvidiaLevels(string slug) => slug switch
    {
        "z-ai/glm-5.3-flash" => ["low", "high", "max"],
        "thinkingmachines/inkling-2-mini" => ["minimal", "low", "medium", "high", "xhigh", "max"],
        "thinkingmachines/inkling-2-small" => ["none", "minimal", "low", "medium", "high", "xhigh", "max"],
        "moonshotai/kimi-k3.1-pro" => ["low", "high", "max"],
        "poolside/laguna-xs-2.1" => ["none", "thinking"],
        "minimaxai/minimax-m3.1-flash" => ["low", "medium", "high", "xhigh", "max"],
        "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning" => ["none", "thinking"],
        "nvidia/nemotron-3-ultra-550b-a55b" => ["none", "medium", "high"],
        "nvidia/nemotron-3.5-bolt-e4b" => ["none", "thinking"],
        "nvidia/nemotron-3.5-lightning-30b-a3b" => ["none", "thinking"],
        "nvidia/nemotron-3.5-super-vl-120b-a12b" => ["none", "low", "high"],
        "qwen/qwen4-35b-a3b" => ["none", "thinking"],
        "stepfun-ai/step-5-preview" => ["none", "minimal", "low", "medium", "high", "xhigh", "max"],
        _ => []
    };

    private static bool KnownOpenRouterReasoning(string id)
    {
        return IsGlm52(id)
            || id.StartsWith("openai/gpt-6", StringComparison.Ordinal)
            || id.StartsWith("openai/gpt-oss", StringComparison.Ordinal)
            || id.StartsWith("openai/gpt-5", StringComparison.Ordinal)
            || id.StartsWith("deepseek/deepseek-v4", StringComparison.Ordinal)
            || id.StartsWith("xiaomi/mimo-v2.5", StringComparison.Ordinal)
            || id.Contains("nemotron-3-ultra", StringComparison.Ordinal)
            || id.Contains("nemotron-3-nano-omni", StringComparison.Ordinal)
            || id.Contains("nemotron-3-super", StringComparison.Ordinal)
            || id.Contains("laguna-m", StringComparison.Ordinal)
            || id.Contains("lfm-2.5-1.2b-thinking", StringComparison.Ordinal)
            || id.Contains("gemma-4-31b", StringComparison.Ordinal);
    }

    private static bool IsOpenCodeEarlyReturn(string id)
    {
        return id.Contains("deepseek-chat", StringComparison.Ordinal)
            || id.Contains("deepseek-reasoner", StringComparison.Ordinal)
            || id.Contains("deepseek-r1", StringComparison.Ordinal)
            || id.Contains("deepseek-v3", StringComparison.Ordinal)
            || (id.Contains("glm", StringComparison.Ordinal) && !IsGlm52(id))
            || id.Contains("kimi", StringComparison.Ordinal)
            || id.Contains("k2p", StringComparison.Ordinal)
            || id.Contains("qwen", StringComparison.Ordinal)
            || id.Contains("big-pickle", StringComparison.Ordinal);
    }

    private static bool IsGlm52(string id) => id.Contains("glm-5.2", StringComparison.Ordinal)
        || id.Contains("glm-5-2", StringComparison.Ordinal)
        || id.Contains("glm-5p2", StringComparison.Ordinal);

    private static string Normalize(string value)
    {
        var result = value.Trim().ToLowerInvariant();
        return result.StartsWith("openrouter/", StringComparison.Ordinal) ? result["openrouter/".Length..] : result;
    }
}
