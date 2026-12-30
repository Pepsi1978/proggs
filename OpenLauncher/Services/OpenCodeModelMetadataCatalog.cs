namespace OpenLauncher.Services;

public sealed record OpenCodeModelMetadata(string OpenRouterSlug, int ContextLength);

public static class OpenCodeModelMetadataCatalog
{
    private static readonly Dictionary<string, OpenCodeModelMetadata> ByProviderAndSlug = new(StringComparer.OrdinalIgnoreCase)
    {
        [Key("opencode", "deepseek-v4.1-flash-free")] = new("deepseek/deepseek-v4.1-flash-1214", 200_000),
        [Key("opencode", "flint-v1.1-free")] = new("recursive/flint-v1.1:free", 262_144),
        [Key("opencode", "hy4-flash-free")] = new("tencent/hy4-flash", 1_048_576),
        [Key("opencode", "mimo-v2.6-flash-free")] = new("xiaomi/mimo-v2.6-flash", 200_000),
        [Key("opencode", "muse-ember-1.1-free")] = new("meta/muse-ember-1.1", 1_048_576),
        [Key("opencode", "nemotron-3.5-lightning-free")] = new("nvidia/nemotron-3.5-lightning:free", 262_144),
    };

    public static OpenCodeModelMetadata? Find(string providerId, string slug) =>
        ByProviderAndSlug.TryGetValue(Key(providerId, slug), out var metadata) ? metadata : null;

    private static string Key(string providerId, string slug) => $"{providerId.Trim().ToLowerInvariant()}:{slug.Trim().ToLowerInvariant()}";
}
