using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;

namespace TerminalVoiceOverlay.Services
{
    /// <summary>Ein Modell aus dem Katalog des angemeldeten ChatGPT-Kontos.</summary>
    public sealed record CodexModelInfo(string Id, string Name, IReadOnlyList<string> Efforts);

    /// <summary>Fehler mit einem Text, der Frank direkt gezeigt werden darf.</summary>
    public sealed class CodexException : Exception
    {
        public int StatusCode { get; }
        public CodexException(string message, int statusCode = 0) : base(message) => StatusCode = statusCode;
    }

    /// <summary>
    /// Anmeldung mit dem ChatGPT-/Codex-Konto per Geraetecode, Modellliste und
    /// Textanfragen ueber das Abo. Gleicher Ablauf wie in Jarvis (OpenAICodexAnmeldung.cs)
    /// und OpenLauncher (CodexResearchService.cs).
    ///
    /// Das Overlay hat eine EIGENE Anmeldung: OpenAI tauscht den Refresh-Token bei jeder
    /// Erneuerung aus, zwei Programme mit demselben Token werfen sich gegenseitig raus.
    /// Deshalb liegt er per DPAPI verschluesselt nur auf diesem Rechner, nicht im SK-Ordner.
    /// </summary>
    public static class CodexAccount
    {
        private const string ClientId = "app_EMoamEEZ73f0CkXaXp7hrann";
        private const string AuthBase = "https://auth.openai.com/";
        private const string Backend = "https://chatgpt.com/backend-api/codex/";
        public const string DeviceUrl = AuthBase + "codex/device";
        /// <summary>Neue Modelle gibt das Backend erst ab einer passenden Codex-Version frei (sonst HTTP 400).</summary>
        private const string CodexVersion = "0.180.0";

        private static readonly HttpClient Http = new(ResilientHttp.CreateHandler(TimeSpan.FromMinutes(5)))
        {
            // Die echte Frist setzt jeder Aufruf selbst.
            Timeout = TimeSpan.FromMinutes(6)
        };

        // Schuetzt die Token-Datei und serialisiert die Erneuerung.
        private static readonly SemaphoreSlim TokenGate = new(1, 1);

        private static string TokenPath => Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "VoiceOverlays", "tvo-codex-auth.dpapi");

        private sealed record Tokens(string Access, string Refresh, DateTimeOffset Expires, string Account, string? Email);

        public static bool IsConnected => File.Exists(TokenPath);

        public static string? Email
        {
            get { try { return ReadTokens()?.Email; } catch { return null; } }
        }

        // ── Anmeldung ──

        public sealed record DeviceLogin(string UserCode, string DeviceId, int IntervalSeconds);

        public static async Task<DeviceLogin> StartLoginAsync(CancellationToken ct)
        {
            using var content = JsonBody(new { client_id = ClientId });
            var (status, text) = await PostAsync(AuthBase + "api/accounts/deviceauth/usercode", content, ct).ConfigureAwait(false);
            if (status == 200)
            {
                using var json = JsonDocument.Parse(text);
                var code = Text(json.RootElement, "user_code");
                var device = Text(json.RootElement, "device_auth_id");
                if (code != null && device != null)
                {
                    var interval = json.RootElement.TryGetProperty("interval", out var i) && int.TryParse(i.ToString(), out var n) ? n : 5;
                    return new DeviceLogin(code, device, Math.Clamp(interval, 3, 30));
                }
            }
            throw new CodexException($"OpenAI hat keinen Anmeldecode geliefert (HTTP {status}).", status);
        }

        /// <summary>Wartet, bis der Code im Browser bestaetigt wurde, und speichert die Anmeldung.</summary>
        public static async Task FinishLoginAsync(DeviceLogin login, CancellationToken ct)
        {
            var interval = login.IntervalSeconds;
            var until = DateTimeOffset.UtcNow.AddMinutes(15);
            while (DateTimeOffset.UtcNow < until)
            {
                await Task.Delay(TimeSpan.FromSeconds(interval), ct).ConfigureAwait(false);
                int status;
                string text;
                try
                {
                    using var content = JsonBody(new { device_auth_id = login.DeviceId, user_code = login.UserCode });
                    (status, text) = await PostAsync(AuthBase + "api/accounts/deviceauth/token", content, ct).ConfigureAwait(false);
                }
                catch (Exception) when (!ct.IsCancellationRequested)
                {
                    continue; // kurzer Netzaussetzer: weiter abfragen
                }
                if (status == 429) interval = Math.Min(interval + 5, 30);
                if (status is 403 or 404 or 429 || status >= 500) continue; // noch nicht bestaetigt
                if (status != 200) throw new CodexException($"OpenAI hat die Anmeldung abgelehnt (HTTP {status}).", status);

                using var json = JsonDocument.Parse(text);
                var code = Text(json.RootElement, "authorization_code");
                var verifier = Text(json.RootElement, "code_verifier");
                if (code == null || verifier == null) throw new CodexException("OpenAI hat eine unvollständige Anmeldung geliefert.");

                await TokenGate.WaitAsync(ct).ConfigureAwait(false);
                try
                {
                    // Ohne ct: der Code gilt nur einmal, ein Abbruch genau hier wuerde ihn verbrennen.
                    await RequestTokensAsync(new Dictionary<string, string>
                    {
                        ["grant_type"] = "authorization_code", ["client_id"] = ClientId, ["code"] = code,
                        ["code_verifier"] = verifier, ["redirect_uri"] = AuthBase + "deviceauth/callback",
                    }, null).ConfigureAwait(false);
                }
                finally { TokenGate.Release(); }
                return;
            }
            throw new CodexException("Der Anmeldecode ist abgelaufen. Bitte die Anmeldung neu starten.");
        }

        public static async Task LogoutAsync()
        {
            await TokenGate.WaitAsync().ConfigureAwait(false);
            try { File.Delete(TokenPath); }
            finally { TokenGate.Release(); }
        }

        // ── Modelle ──

        /// <summary>
        /// Die aktuellen Modelle des Kontos in der Reihenfolge des Codex-Katalogs. Je Reihe
        /// (Astra, Sol, Terra, Luna …) bleibt nur die neueste Fassung stehen.
        /// </summary>
        public static async Task<List<CodexModelInfo>> GetModelsAsync(CancellationToken ct)
        {
            using var response = await SendAuthorizedAsync(
                () => new HttpRequestMessage(HttpMethod.Get, Backend + "models?client_version=" + CodexVersion), ct).ConfigureAwait(false);
            await ThrowIfFailedAsync(response, ct).ConfigureAwait(false);
            using var json = JsonDocument.Parse(await response.Content.ReadAsStringAsync(ct).ConfigureAwait(false));

            var found = new List<(CodexModelInfo Model, int Priority, string Family, Version Version)>();
            foreach (var m in json.RootElement.GetProperty("models").EnumerateArray())
            {
                var id = Text(m, "slug");
                if (id == null || Text(m, "visibility") == "hide") continue;
                if (m.TryGetProperty("supported_in_api", out var api) && api.ValueKind == JsonValueKind.False) continue;

                var efforts = new List<string>();
                if (m.TryGetProperty("supported_reasoning_levels", out var levels) && levels.ValueKind == JsonValueKind.Array)
                    foreach (var level in levels.EnumerateArray())
                    {
                        var effort = level.ValueKind == JsonValueKind.String ? level.GetString() : Text(level, "effort");
                        if (!string.IsNullOrEmpty(effort)) efforts.Add(effort);
                    }
                var priority = m.TryGetProperty("priority", out var p) && p.TryGetInt32(out var pn) ? pn : int.MaxValue;
                var (family, version) = SplitId(id);
                found.Add((new CodexModelInfo(id, Text(m, "display_name") ?? id, efforts), priority, family, version));
            }
            return found.GroupBy(x => x.Family)
                .Select(g => g.OrderByDescending(x => x.Version).First())
                .OrderBy(x => x.Priority)
                .Select(x => x.Model)
                .ToList();
        }

        /// <summary>"gpt-6.2-sol" → ("sol", 6.2). Unbekannte Muster bilden eine eigene Reihe.</summary>
        internal static (string Family, Version Version) SplitId(string id)
        {
            var match = Regex.Match(id, @"^gpt-(\d+)(?:\.(\d+))?-([a-z]+)$");
            return match.Success
                ? (match.Groups[3].Value, new Version(int.Parse(match.Groups[1].Value),
                    match.Groups[2].Success ? int.Parse(match.Groups[2].Value) : 0))
                : (id, new Version(0, 0));
        }

        /// <summary>Das gewuenschte Modell, sonst sein Nachfolger aus derselben Reihe, sonst das erste der Liste.</summary>
        public static CodexModelInfo PickModel(List<CodexModelInfo> models, string wanted)
        {
            var family = SplitId(wanted).Family;
            return models.FirstOrDefault(m => m.Id == wanted)
                ?? models.FirstOrDefault(m => SplitId(m.Id).Family == family)
                ?? models.FirstOrDefault()
                ?? throw new CodexException("Für dieses Konto liefert OpenAI keine Modelle.");
        }

        // ── Textanfrage ──

        /// <summary>Eine einzelne Anfrage ohne Werkzeuge. Liefert nur vollstaendige Antworten, sonst Ausnahme.</summary>
        public static async Task<string> AskAsync(string model, string effort, string instructions,
            IReadOnlyList<(string Role, string Text)> messages, string? cacheKey, CancellationToken ct)
        {
            for (var attempt = 0; ; attempt++)
            {
                var body = new Dictionary<string, object>
                {
                    ["model"] = model, ["stream"] = true, ["store"] = false, ["instructions"] = instructions,
                    ["input"] = messages.Select(m => new
                    {
                        type = "message", role = m.Role,
                        content = new[] { new { type = m.Role == "assistant" ? "output_text" : "input_text", text = m.Text } }
                    }).ToArray(),
                    ["reasoning"] = new { effort },
                };
                if (cacheKey != null) body["prompt_cache_key"] = cacheKey;
                // Erster Versuch ueber die schnelle Spur wie in Jarvis, die Wiederholung ohne.
                if (attempt == 0) body["service_tier"] = "priority";
                try
                {
                    using var response = await SendAuthorizedAsync(() =>
                    {
                        var request = new HttpRequestMessage(HttpMethod.Post, Backend + "responses") { Content = JsonBody(body) };
                        request.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("text/event-stream"));
                        return request;
                    }, ct).ConfigureAwait(false);
                    await ThrowIfFailedAsync(response, ct).ConfigureAwait(false);
                    return await ReadAnswerAsync(response, ct).ConfigureAwait(false);
                }
                catch (Exception ex) when (attempt == 0 && !ct.IsCancellationRequested &&
                    (ex is HttpRequestException or IOException || ex is CodexException { StatusCode: 400 or 408 or >= 500 }))
                {
                    DiagLog.Warn("Codex", "retry_without_priority", ("error", ex.Message));
                }
            }
        }

        private static async Task<string> ReadAnswerAsync(HttpResponseMessage response, CancellationToken ct)
        {
            using var stream = await response.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
            using var reader = new StreamReader(stream, Encoding.UTF8);
            var answer = new StringBuilder();
            // Zwischenbemerkungen des Modells (phase "commentary") gehoeren nicht zum Ergebnis.
            var commentary = new HashSet<string>();
            while (await reader.ReadLineAsync(ct).ConfigureAwait(false) is { } line)
            {
                if (!line.StartsWith("data:", StringComparison.Ordinal)) continue;
                var data = line[5..].Trim();
                if (data.Length == 0 || data == "[DONE]") continue;
                using var json = JsonDocument.Parse(data);
                var root = json.RootElement;
                switch (Text(root, "type"))
                {
                    case "response.output_item.added":
                        if (root.TryGetProperty("item", out var item) && Text(item, "phase") == "commentary" && Text(item, "id") is { } id)
                            commentary.Add(id);
                        break;
                    case "response.output_text.delta":
                        if (Text(root, "item_id") is { } itemId && commentary.Contains(itemId)) break;
                        answer.Append(Text(root, "delta", keepBlank: true));
                        break;
                    case "response.completed":
                        return answer.ToString();
                    case "response.incomplete":
                        throw new CodexException("Das Modell hat die Antwort nicht zu Ende geschrieben.");
                    case "response.failed":
                    case "error":
                        throw new CodexException("OpenAI meldet einen Fehler: " + (ErrorMessage(root) ?? "unbekannt"), 500);
                }
            }
            // Ein abgerissener Strom ist kein Erfolg: der Text waere abgeschnitten.
            throw new IOException("Die Antwort des Modells brach vorzeitig ab.");
        }

        // ── Token ──

        private static async Task<HttpResponseMessage> SendAuthorizedAsync(Func<HttpRequestMessage> create, CancellationToken ct)
        {
            string? rejected = null;
            while (true)
            {
                // Die Erneuerung selbst laeuft ohne ct zu Ende, sonst ginge ein schon getauschter Token verloren.
                var tokens = await GetValidTokensAsync(rejected).WaitAsync(ct).ConfigureAwait(false);
                using var request = create();
                request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", tokens.Access);
                request.Headers.Add("ChatGPT-Account-ID", tokens.Account);
                request.Headers.Add("originator", "codex_cli_rs");
                request.Headers.Add("version", CodexVersion);
                request.Headers.UserAgent.ParseAdd($"codex_cli_rs/{CodexVersion} (TerminalVoiceOverlay)");
                var response = await Http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, ct).ConfigureAwait(false);
                if (response.StatusCode is not (HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden) || rejected != null) return response;
                response.Dispose();
                rejected = tokens.Access;
            }
        }

        /// <param name="rejected">Zugriffstoken, den das Backend gerade abgelehnt hat: er wird erneuert, auch wenn er noch gelten sollte.</param>
        private static async Task<Tokens> GetValidTokensAsync(string? rejected)
        {
            await TokenGate.WaitAsync().ConfigureAwait(false);
            try
            {
                var tokens = ReadTokens() ?? throw new CodexException("Nicht mit ChatGPT angemeldet.");
                if (tokens.Access != rejected && tokens.Expires > DateTimeOffset.UtcNow.AddMinutes(2)) return tokens;
                return await RequestTokensAsync(new Dictionary<string, string>
                {
                    ["grant_type"] = "refresh_token", ["client_id"] = ClientId, ["refresh_token"] = tokens.Refresh,
                }, tokens).ConfigureAwait(false);
            }
            finally { TokenGate.Release(); }
        }

        /// <summary>Holt Tokens und speichert sie. Nur unter <see cref="TokenGate"/> aufrufen.</summary>
        private static async Task<Tokens> RequestTokensAsync(Dictionary<string, string> form, Tokens? previous)
        {
            using var content = new FormUrlEncodedContent(form);
            var (status, text) = await PostAsync(AuthBase + "oauth/token", content, CancellationToken.None).ConfigureAwait(false);
            if (status != 200)
            {
                if (previous != null && (status == 401 || text.Contains("invalid_grant") || text.Contains("refresh_token_reused")))
                {
                    File.Delete(TokenPath);
                    throw new CodexException("Die ChatGPT-Anmeldung ist abgelaufen. Bitte in den Einstellungen neu anmelden.", 401);
                }
                throw new CodexException($"Die ChatGPT-Anmeldung konnte nicht erneuert werden (HTTP {status}).", status);
            }
            using var json = JsonDocument.Parse(text);
            var access = Text(json.RootElement, "access_token");
            var refresh = Text(json.RootElement, "refresh_token") ?? previous?.Refresh;
            if (access == null || refresh == null) throw new CodexException("OpenAI hat eine unvollständige Anmeldung geliefert.");
            var idToken = Text(json.RootElement, "id_token");
            var seconds = json.RootElement.TryGetProperty("expires_in", out var e) && e.TryGetInt32(out var s) ? s : 3600;
            var account = AccountId(access) ?? AccountId(idToken) ?? previous?.Account
                ?? throw new CodexException("In der Anmeldung fehlt das ChatGPT-Konto.");
            var tokens = new Tokens(access, refresh, DateTimeOffset.UtcNow.AddSeconds(seconds), account,
                JwtText(idToken, "email") ?? previous?.Email);

            Directory.CreateDirectory(Path.GetDirectoryName(TokenPath)!);
            AtomicFile.WriteAllBytes(TokenPath, ProtectedData.Protect(
                JsonSerializer.SerializeToUtf8Bytes(tokens), null, DataProtectionScope.CurrentUser));
            return tokens;
        }

        private static Tokens? ReadTokens()
        {
            if (!File.Exists(TokenPath)) return null;
            try
            {
                return JsonSerializer.Deserialize<Tokens>(
                    ProtectedData.Unprotect(File.ReadAllBytes(TokenPath), null, DataProtectionScope.CurrentUser));
            }
            catch (Exception ex) when (ex is CryptographicException or JsonException)
            {
                throw new CodexException("Die gespeicherte ChatGPT-Anmeldung ist unlesbar. Bitte neu anmelden.");
            }
        }

        private static JsonDocument? Jwt(string? token)
        {
            var parts = token?.Split('.');
            if (parts is not { Length: > 1 }) return null;
            try
            {
                var segment = parts[1].Replace('-', '+').Replace('_', '/');
                return JsonDocument.Parse(Convert.FromBase64String(segment.PadRight((segment.Length + 3) / 4 * 4, '=')));
            }
            catch (Exception ex) when (ex is FormatException or JsonException) { return null; }
        }

        private static string? JwtText(string? token, string name)
        {
            using var jwt = Jwt(token);
            return jwt == null ? null : Text(jwt.RootElement, name);
        }

        private static string? AccountId(string? token)
        {
            using var jwt = Jwt(token);
            return jwt != null && jwt.RootElement.TryGetProperty("https://api.openai.com/auth", out var auth)
                ? Text(auth, "chatgpt_account_id") : null;
        }

        // ── HTTP ──

        private static StringContent JsonBody(object body) =>
            new(JsonSerializer.Serialize(body), Encoding.UTF8, "application/json");

        private static async Task<(int Status, string Text)> PostAsync(string url, HttpContent content, CancellationToken ct)
        {
            using var limit = CancellationTokenSource.CreateLinkedTokenSource(ct);
            limit.CancelAfter(TimeSpan.FromSeconds(25));
            try
            {
                using var response = await Http.PostAsync(url, content, limit.Token).ConfigureAwait(false);
                return ((int)response.StatusCode, await response.Content.ReadAsStringAsync(limit.Token).ConfigureAwait(false));
            }
            catch (OperationCanceledException) when (!ct.IsCancellationRequested)
            {
                throw new CodexException("OpenAI antwortet gerade nicht.");
            }
        }

        private static async Task ThrowIfFailedAsync(HttpResponseMessage response, CancellationToken ct)
        {
            if (response.IsSuccessStatusCode) return;
            var status = (int)response.StatusCode;
            string? detail = null;
            try
            {
                using var json = JsonDocument.Parse(await response.Content.ReadAsStringAsync(ct).ConfigureAwait(false));
                detail = ErrorMessage(json.RootElement);
            }
            catch (JsonException) { /* keine JSON-Antwort, etwa eine Cloudflare-Seite */ }
            throw new CodexException(status switch
            {
                401 => "Die ChatGPT-Anmeldung gilt nicht mehr. Bitte in den Einstellungen neu anmelden.",
                429 => "Dein ChatGPT-/Codex-Kontingent ist gerade ausgeschöpft.",
                _ => $"OpenAI meldet HTTP {status}" + (detail == null ? "." : ": " + detail),
            }, status);
        }

        private static string? ErrorMessage(JsonElement root)
        {
            if (root.ValueKind != JsonValueKind.Object) return null;
            if (root.TryGetProperty("response", out var inner) && inner.ValueKind == JsonValueKind.Object) root = inner;
            if (root.TryGetProperty("error", out var error) && error.ValueKind == JsonValueKind.Object) root = error;
            return Text(root, "message") ?? Text(root, "detail");
        }

        private static string? Text(JsonElement element, string name, bool keepBlank = false)
        {
            if (element.ValueKind != JsonValueKind.Object || !element.TryGetProperty(name, out var value)
                || value.ValueKind != JsonValueKind.String) return null;
            var text = value.GetString();
            return keepBlank || !string.IsNullOrWhiteSpace(text) ? text : null;
        }
    }
}
