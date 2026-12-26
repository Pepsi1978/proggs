using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;

namespace TerminalVoiceOverlay.Services
{
    /// <summary>
    /// Sprache-zu-Text ueber Gemini fuer FERTIGE Aufnahmen (Interactions API, ein
    /// HTTPS-Aufruf). Zwei Modelle, in den Einstellungen waehlbar:
    /// <c>gemini-transcribe-1</c> (Standard) und <c>gemini-3.5-transcribe</c>.
    ///
    /// GEMESSEN 26.12.2026 (deutscher Messplatz, Recherchen/stt-vergleich):
    /// Transcribe 1 ist etwa eine Sekunde schneller (2,9 s gegen 4,05 s) und
    /// trifft Eigennamen besser (0 % gegen 2,4 % Fehler), sonst gleichauf.
    /// Gratis 300 statt 25 Anfragen am Tag.
    ///
    /// RUECKFALL-KETTE je Aufnahme:
    ///   1. gewaehltes Modell, erster Schluessel (<see cref="GeminiKeyOrderSetting"/>)
    ///   2. gewaehltes Modell, zweiter Schluessel — nur bei Limit oder abgelehntem Schluessel
    ///   3. das andere Gemini-Modell, gleiche Schluesselfolge — bei Limit oder Serverfehler
    ///   4. Groq (im <see cref="SpeechToTextRouter"/>)
    /// Ist das Netz weg oder das Zeitbudget verbraucht, geht es sofort zu 4.
    ///
    /// LANGE PAUSEN: Transcribe 1 verliert sonst still ganze Abschnitte (130 s
    /// Stille: der Text davor fehlte in 2 von 2 Laeufen). Mit Wort-Zeitstempeln
    /// blieb er in 7 von 7 Laeufen erhalten. Sie gibt es nur in "verbatim" und
    /// nur bei Transcribe 1; deshalb laufen dort Aufnahmen ueber
    /// <see cref="LongRecordingSeconds"/> immer wortgetreu mit Zeitstempeln.
    ///
    /// VERBATIM ODER SMART: umschaltbar in den Einstellungen, siehe
    /// <see cref="TranscriptionModeSetting"/>. Voreinstellung ist verbatim,
    /// weil smart zwar Fuellwoerter raeumt und Absaetze setzt, dabei aber
    /// umformuliert und WOERTER WEGLAESST — in jedem Messdurchgang wurde aus
    /// "Ich frage mich" ein "Frage mich". Schneller ist smart nicht (Median
    /// 4,6 s gegen 6,1 s, im Rauschen der Serverlast). Fuellwoerter raeumt
    /// anschliessend ohnehin die Gemini-Textkorrektur weg.
    ///
    /// AUDIO GEHT INLINE, NICHT UEBER DIE FILES-API: beides funktioniert, aber
    /// inline spart den zweiten Roundtrip (gemessen 4,4 s statt 5,7 s) und vor
    /// allem landen die Diktate so NICHT als Dateien auf Google-Servern, wo sie
    /// sonst 48 h liegen blieben.
    ///
    /// BEWUSST OHNE HALLUZINATIONS-GATE: die dreischichtige Abwehr gegen
    /// Whisper-Stille-Halluzinationen in <see cref="GroqWhisperClient"/> haengt
    /// an Whispers verbose_json-Feldern, die Gemini nicht liefert. Bleibt die
    /// Antwort leer, wird wie beim Groq-Stille-Schutz geworfen, damit nichts
    /// getippt wird.
    /// </summary>
    public sealed class GeminiBatchTranscribeClient
    {
        private const string Transcribe1 = "gemini-transcribe-1";
        private const string Transcribe35 = "gemini-3.5-transcribe";

        private const double LongRecordingSeconds = 60;

        private readonly string? _freeKey;
        private readonly Func<Task<string?>> _paidKey;

        private const string Endpoint = "https://generativelanguage.googleapis.com/v1beta/interactions";

        // Geteilter HttpClient (gleicher Grund wie bei GeminiClient.SharedHttp):
        // pro Aufnahme wird eine neue Client-Instanz gebaut, ein privater
        // Socket-Pool je Instanz wuerde Ports im TIME_WAIT anhaeufen.
        private static readonly HttpClient SharedHttp = new HttpClient(
            ResilientHttp.CreateHandler(TimeSpan.FromMinutes(5)))
        {
            // Das Zeitlimit setzt TranscribeAsync je Aufnahme (siehe Budget).
            Timeout = Timeout.InfiniteTimeSpan
        };

        /// <param name="freeKey">Schluessel des Gratis-Projekts</param>
        /// <param name="paidKey">Liefert je Aufnahme den Schluessel des Bezahl-Projekts, damit eine
        /// Aenderung im Einstellungsdialog sofort gilt</param>
        public GeminiBatchTranscribeClient(string? freeKey, Func<Task<string?>> paidKey)
        {
            _freeKey = freeKey;
            _paidKey = paidKey;
        }

        /// <summary>
        /// Zeitbudget fuer die ganze Kette. 30 s Sockel: normale Diktate brauchen
        /// 3-5 s, laenger zu warten haelt nur den Groq-Rueckfall auf (Vorfall
        /// 30.08.2026: 120 s Limit, Knopf zwei Minuten orange). Lange Aufnahmen
        /// brauchen mehr (5 min: 17 s, 10 min: 30 s), daher 5 s je Audiominute dazu.
        /// </summary>
        private static TimeSpan Budget(double audioSeconds) =>
            TimeSpan.FromSeconds(30 + 5.0 * audioSeconds / 60);

        /// <summary>Laenge aus der Byterate im WAV-Kopf (Offset 28); ohne brauchbaren Kopf 16 kHz/16 Bit/mono.</summary>
        private static double AudioSeconds(byte[] wav)
        {
            int byteRate = wav.Length > 44 ? BitConverter.ToInt32(wav, 28) : 0;
            return wav.Length / (double)(byteRate > 0 ? byteRate : 32_000);
        }

        /// <summary>
        /// Google hat geantwortet, aber ohne brauchbares Ergebnis: weiter in der Kette.
        /// <see cref="KeyProblem"/> = der andere Schluessel kann helfen, sonst gleich das andere Modell.
        /// </summary>
        private sealed class GeminiServiceException : Exception
        {
            public bool KeyProblem { get; }
            public GeminiServiceException(string message) : base(message) { }
            public GeminiServiceException(int status, string body)
                : base(status == 429
                    ? "Gemini-Kontingent erschoepft (429)"
                    : $"Gemini-Transkription Fehler {status}: {body}")
            {
                KeyProblem = status is 401 or 403 or 429 ||
                             (status == 400 && body.Contains("API key", StringComparison.OrdinalIgnoreCase));
            }
        }

        public async Task<string> TranscribeAsync(string wavFilePath, bool prefer35)
        {
            var wav = await File.ReadAllBytesAsync(wavFilePath).ConfigureAwait(false);
            var audio = Convert.ToBase64String(wav);
            var vocabulary = PersonalVocabulary.Load();
            var keys = OrderedKeys(_freeKey, await _paidKey().ConfigureAwait(false));
            var seconds = AudioSeconds(wav);
            using var budget = new CancellationTokenSource(Budget(seconds));

            Exception? last = null;
            foreach (var model in prefer35 ? new[] { Transcribe35, Transcribe1 } : new[] { Transcribe1, Transcribe35 })
            {
                foreach (var (name, key) in keys)
                {
                    try
                    {
                        return await SendAsync(model, name, key, seconds, audio, vocabulary, budget.Token)
                            .ConfigureAwait(false);
                    }
                    catch (GeminiServiceException ex)
                    {
                        last = ex;
                        DiagLog.Warn("GeminiBatch", "attempt_failed",
                            ("model", model), ("key", name), ("keyProblem", ex.KeyProblem),
                            ("error", ex.Message.Length > 200 ? ex.Message.Substring(0, 200) : ex.Message));
                        if (!ex.KeyProblem) break;   // der andere Schluessel trifft denselben Serverfehler
                    }
                }
            }
            throw last ?? new Exception("Gemini-Transkription: kein Schluessel hinterlegt");
        }

        /// <summary>Vorhandene Schluessel in der eingestellten Reihenfolge, doppelte nur einmal.</summary>
        private static List<(string Name, string Key)> OrderedKeys(string? freeKey, string? paidKey)
        {
            var keys = new List<(string Name, string Key)>();
            if (!string.IsNullOrEmpty(freeKey)) keys.Add((GeminiKeyOrderSetting.Free, freeKey));
            if (!string.IsNullOrEmpty(paidKey) && paidKey != freeKey) keys.Add((GeminiKeyOrderSetting.Paid, paidKey));
            if (GeminiKeyOrderSetting.PaidFirst) keys.Reverse();
            return keys;
        }

        private static async Task<string> SendAsync(string model, string keyName, string apiKey, double audioSeconds,
            string audio, string[] vocabulary, CancellationToken token)
        {
            var sw = Stopwatch.StartNew();
            bool wordTimestamps = model == Transcribe1 && audioSeconds > LongRecordingSeconds;
            var mode = wordTimestamps ? TranscriptionModeSetting.Verbatim : TranscriptionModeSetting.Current;
            DiagLog.Write("GeminiBatch", "start", ("model", model), ("key", keyName), ("audioSec", (int)audioSeconds),
                ("vocabWords", vocabulary.Length), ("mode", mode), ("wordTimestamps", wordTimestamps));

            // Verbatim (Standard) = wortgetreu; smart = aufgeraeumt, aber laesst
            // Woerter weg. Umschaltbar in den Einstellungen.
            var modeConfig = new Dictionary<string, object> { ["type"] = mode };
            if (wordTimestamps) modeConfig["timestamp_granularities"] = new[] { "word" };
            var transcriptionConfig = new Dictionary<string, object> { ["mode"] = modeConfig };
            if (vocabulary.Length > 0)
                transcriptionConfig["custom_vocabulary"] = vocabulary;

            var payload = new
            {
                model,
                // Vorgabe waere true: Google behielte Aufnahme und Text bis zu 55 Tage.
                store = false,
                input = new object[]
                {
                    new
                    {
                        type = "audio",
                        mime_type = "audio/wav",
                        data = audio,
                    }
                },
                generation_config = new { transcription_config = transcriptionConfig },
            };

            var json = JsonSerializer.Serialize(payload);
            using var request = new HttpRequestMessage(HttpMethod.Post, Endpoint)
            {
                Content = new StringContent(json, Encoding.UTF8, "application/json")
            };
            request.Headers.Add("x-goog-api-key", apiKey);

            int status;
            string body;
            using (var response = await SharedHttp.SendAsync(request, token).ConfigureAwait(false))
            {
                status = (int)response.StatusCode;
                body = await response.Content.ReadAsStringAsync(token).ConfigureAwait(false);
            }
            DiagLog.Perf("GeminiBatch", "http_response", sw, ("status", status));

            if (status != 200)
            {
                DiagLog.Warn("GeminiBatch", "http_error", ("status", status),
                    ("body", body.Length > 500 ? body.Substring(0, 500) + "…" : body));
                throw new GeminiServiceException(status, body);
            }

            // ExtractText throws GeminiServiceException for an unexpected response shape
            // (-> other Gemini model, then Groq). NoSpeech only when the
            // structure is valid but carries no text.
            var text = ExtractText(body);
            if (string.IsNullOrWhiteSpace(text))
            {
                DiagLog.Warn("GeminiBatch", "empty_result");
                throw new NoSpeechException("Aufnahme ohne erkennbaren Sprachinhalt (Gemini gab keinen Text zurueck)");
            }

            DiagLog.Perf("GeminiBatch", "done", sw, ("chars", text.Length));
            return text;
        }

        /// <summary>
        /// Der Text steht in <c>steps[].content[].text</c>. Ein
        /// <c>output_text</c>-Feld gibt es nur in den SDKs, nicht in der
        /// REST-Antwort — dort muss der Baum selbst durchlaufen werden.
        /// Tolerant also accepts an <c>outputs[]</c> array (older/alternative
        /// Interactions response shape). Throws GeminiServiceException (technical
        /// failure -> next step of the chain) when the interaction did not complete or the
        /// structure is unknown; returns an empty string only for a completed but
        /// text-less response (= no speech).
        /// </summary>
        private static string ExtractText(string responseJson)
        {
            JsonDocument doc;
            try { doc = JsonDocument.Parse(responseJson); }
            catch (JsonException ex)
            {
                throw new GeminiServiceException("Gemini-Transkription: Antwort ist kein gueltiges JSON — " + ex.Message);
            }

            using (doc)
            {
                var root = doc.RootElement;
                if (root.ValueKind != JsonValueKind.Object)
                    throw new GeminiServiceException("Gemini-Transkription: unerwartete Antwortstruktur (kein JSON-Objekt)");

                if (root.TryGetProperty("error", out var error))
                    throw new GeminiServiceException("Gemini-Transkription: " + error);

                if (root.TryGetProperty("status", out var status) &&
                    status.ValueKind == JsonValueKind.String &&
                    !string.Equals(status.GetString(), "completed", StringComparison.OrdinalIgnoreCase))
                {
                    DiagLog.Warn("GeminiBatch", "unexpected_status", ("status", status.GetString() ?? ""));
                    throw new GeminiServiceException($"Gemini-Transkription nicht abgeschlossen (status: {status.GetString()})");
                }

                bool hasSteps = root.TryGetProperty("steps", out var steps) && steps.ValueKind == JsonValueKind.Array;
                bool hasOutputs = root.TryGetProperty("outputs", out var outputs) && outputs.ValueKind == JsonValueKind.Array;
                if (!hasSteps && !hasOutputs)
                {
                    // Stille Aufnahme: "completed" ganz ohne steps (gemessen 26.12.2026) = keine Sprache.
                    if (root.TryGetProperty("status", out var done) && done.ValueKind == JsonValueKind.String)
                        return string.Empty;
                    DiagLog.Warn("GeminiBatch", "unexpected_structure",
                        ("preview", responseJson.Length > 300 ? responseJson.Substring(0, 300) + "…" : responseJson));
                    throw new GeminiServiceException("Gemini-Transkription: unerwartete Antwortstruktur (weder steps noch outputs)");
                }

                var result = new StringBuilder();
                if (hasSteps) AppendTexts(steps, result);
                if (hasOutputs) AppendTexts(outputs, result);
                return result.ToString().Trim();
            }
        }

        /// <summary>
        /// Collects text parts from <c>steps[]</c>/<c>outputs[]</c>: each element is
        /// either a text part itself (<c>{type:"text", text}</c>) or carries a
        /// <c>content[]</c> array of such parts. Non-text and thought parts are skipped.
        /// </summary>
        private static void AppendTexts(JsonElement items, StringBuilder result)
        {
            foreach (var item in items.EnumerateArray())
            {
                if (item.ValueKind != JsonValueKind.Object) continue;

                if (item.TryGetProperty("content", out var content) && content.ValueKind == JsonValueKind.Array)
                {
                    foreach (var part in content.EnumerateArray())
                        AppendPart(part, result);
                }
                else
                {
                    AppendPart(item, result);
                }
            }
        }

        private static void AppendPart(JsonElement part, StringBuilder result)
        {
            if (part.ValueKind != JsonValueKind.Object) return;
            if (part.TryGetProperty("type", out var type) &&
                type.ValueKind == JsonValueKind.String &&
                type.GetString() != "text")
                return;
            if (part.TryGetProperty("thought", out var thought) && thought.ValueKind == JsonValueKind.True)
                return;

            if (part.TryGetProperty("text", out var t) && t.ValueKind == JsonValueKind.String)
            {
                if (result.Length > 0) result.Append(' ');
                result.Append(t.GetString());
            }
        }
    }
}
