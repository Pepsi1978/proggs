using System.Text.Json;
using OpenLauncher.Models;

namespace OpenLauncher.Services;

/// <summary>Liest den von OpenCode selbst verwendeten models.dev-Katalog und liefert die aktiven,
/// kostenlosen Modelle der Provider OpenCode Zen und NVIDIA.</summary>
public sealed class OpenCodeCatalogService
{
    private const string CatalogUrl = "https://models.dev/api.json";

    // null means unknown; an empty list means the catalog explicitly offers no effort choice.
    public async Task<List<string>?> GetThinkingLevelsAsync(ModelEntry model, CancellationToken ct, bool forceRefresh = false)
    {
        var json = await PublicCatalogHttp.GetAsync(CatalogUrl, ct, forceRefresh).ConfigureAwait(false);
        using var document = JsonDocument.Parse(json);
        var slug = model.Slug;
        if (model.ProviderId == "anthropic" && slug.EndsWith("[1m]", StringComparison.Ordinal)) slug = slug[..^4];
        if (!document.RootElement.TryGetProperty(model.ProviderId, out var provider) ||
            !provider.TryGetProperty("models", out var models) ||
            !models.TryGetProperty(slug, out var item)) return null;
        if (!item.TryGetProperty("reasoning_options", out var options))
            return item.TryGetProperty("reasoning", out var reasoning) && reasoning.ValueKind == JsonValueKind.False ? [] : null;
        if (options.ValueKind != JsonValueKind.Array) return null;

        var levels = new List<string>();
        var toggle = false;
        foreach (var option in options.EnumerateArray())
        {
            if (option.ValueKind != JsonValueKind.Object) continue;
            var type = ReadString(option, "type");
            if (type == "toggle") toggle = true;
            if (type != "effort" || !option.TryGetProperty("values", out var values) || values.ValueKind != JsonValueKind.Array) continue;
            foreach (var value in values.EnumerateArray())
            {
                if (value.ValueKind != JsonValueKind.String) continue;
                var level = value.GetString()?.Trim().ToLowerInvariant();
                if (!string.IsNullOrWhiteSpace(level) && !levels.Contains(level)) levels.Add(level);
            }
        }
        if (levels.Count > 0) return levels;
        if (toggle) return ["none", "thinking"];
        return options.GetArrayLength() == 0 ? [] : null;
    }

    public Task<List<ModelEntry>> GetFreeZenModelsAsync(bool forceRefresh = false, CancellationToken ct = default) =>
        GetFreeModelsAsync("opencode", "OpenCode Zen", forceRefresh, ct);

    public Task<List<ModelEntry>> GetFreeNvidiaModelsAsync(bool forceRefresh = false, CancellationToken ct = default) =>
        GetFreeModelsAsync(ModelEntry.NvidiaProviderId, "NVIDIA", forceRefresh, ct);

    private static async Task<List<ModelEntry>> GetFreeModelsAsync(string providerId, string providerName, bool forceRefresh, CancellationToken ct)
    {
        var json = await PublicCatalogHttp.GetAsync(CatalogUrl, ct, forceRefresh).ConfigureAwait(false);
        using var document = JsonDocument.Parse(json);

        if (!document.RootElement.TryGetProperty(providerId, out var provider) ||
            !provider.TryGetProperty("models", out var modelsElement) ||
            modelsElement.ValueKind != JsonValueKind.Object)
            return [];

        var models = new List<ModelEntry>();
        foreach (var property in modelsElement.EnumerateObject())
        {
            var item = property.Value;
            if (!IsVisible(item) || !IsFree(item) || !IsCodingModel(item)) continue;

            var id = ReadString(item, "id") ?? property.Name;
            if (id.StartsWith("opencode/", StringComparison.OrdinalIgnoreCase))
                id = id["opencode/".Length..];
            if (string.IsNullOrWhiteSpace(id)) continue;

            models.Add(new ModelEntry
            {
                Slug = id,
                DisplayName = ReadString(item, "name") ?? id,
                ProviderId = providerId,
                ProviderName = providerName
            });
        }

        models.Sort((left, right) => string.Compare(left.DisplayName, right.DisplayName, StringComparison.OrdinalIgnoreCase));
        Logger.Instance.Info("OpenCodeCatalogService", "GetFreeModelsAsync", $"{models.Count} kostenlose Modelle von {providerName} geladen");
        return models;
    }

    private static bool IsVisible(JsonElement item)
    {
        var status = ReadString(item, "status");
        return !string.Equals(status, "alpha", StringComparison.OrdinalIgnoreCase) &&
               !string.Equals(status, "deprecated", StringComparison.OrdinalIgnoreCase);
    }

    /// <summary>OpenCode braucht Werkzeugaufrufe und Textausgabe; Bild-, Sprach- und Pruefmodelle fallen weg.</summary>
    private static bool IsCodingModel(JsonElement item) =>
        item.TryGetProperty("tool_call", out var toolCall) && toolCall.ValueKind == JsonValueKind.True &&
        item.TryGetProperty("modalities", out var modalities) && modalities.ValueKind == JsonValueKind.Object &&
        modalities.TryGetProperty("output", out var output) && output.ValueKind == JsonValueKind.Array &&
        output.EnumerateArray().Any(value => value.ValueKind == JsonValueKind.String && value.GetString() == "text");

    private static bool IsFree(JsonElement item)
    {
        if (!item.TryGetProperty("cost", out var cost) || cost.ValueKind != JsonValueKind.Object) return false;
        return ReadNumber(cost, "input") == 0 && ReadNumber(cost, "output") == 0;
    }

    private static string? ReadString(JsonElement item, string propertyName) =>
        item.TryGetProperty(propertyName, out var value) && value.ValueKind == JsonValueKind.String
            ? value.GetString()
            : null;

    private static double? ReadNumber(JsonElement item, string propertyName)
    {
        if (!item.TryGetProperty(propertyName, out var value)) return null;
        if (value.ValueKind == JsonValueKind.Number && value.TryGetDouble(out var number)) return number;
        return value.ValueKind == JsonValueKind.String &&
               double.TryParse(value.GetString(), System.Globalization.NumberStyles.Float,
                   System.Globalization.CultureInfo.InvariantCulture, out number)
            ? number
            : null;
    }
}
