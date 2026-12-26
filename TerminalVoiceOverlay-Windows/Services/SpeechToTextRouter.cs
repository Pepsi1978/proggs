using System;
using System.Threading.Tasks;

namespace TerminalVoiceOverlay.Services
{
    /// <summary>
    /// Eine Anlaufstelle fuer die Transkription. Entscheidet pro Aufnahme
    /// anhand von <see cref="TranscriptionEngineSetting"/>, welcher Weg gefragt
    /// wird — Groq Whisper, eines der beiden Gemini-Modelle oder Parakeet. Die
    /// Auswahl wirkt sofort, ohne Overlay-Neustart. Rueckfall innerhalb von
    /// Gemini (Schluessel, Modell): <see cref="GeminiBatchTranscribeClient"/>.
    ///
    /// Die Whisper-Halluzinations-Abwehr steckt komplett in
    /// <see cref="GroqWhisperClient"/> und laeuft deshalb bewusst NUR im
    /// Groq-Pfad; Gemini bekommt die Rohaufnahme direkt.
    /// </summary>
    public sealed class SpeechToTextRouter
    {
        private readonly GroqWhisperClient _groq;
        private readonly GeminiBatchTranscribeClient? _gemini;

        public SpeechToTextRouter(GroqWhisperClient groq,
            GeminiBatchTranscribeClient? gemini)
        {
            _groq = groq;
            _gemini = gemini;
        }

        public bool GeminiAvailable => _gemini is not null;

        /// <summary>Welcher Weg gerade greift — fuer Logs/Statusanzeige.</summary>
        public string ActiveEngine => TranscriptionEngineSetting.Current switch
        {
            TranscriptionEngineSetting.Parakeet => TranscriptionEngineSetting.Parakeet,
            TranscriptionEngineSetting.Gemini when _gemini is not null => TranscriptionEngineSetting.Gemini,
            TranscriptionEngineSetting.Gemini35 when _gemini is not null => TranscriptionEngineSetting.Gemini35,
            _ => TranscriptionEngineSetting.Groq,
        };

        public async Task<string> TranscribeAsync(string wavFilePath)
        {
            // Offline gewaehlt: nur auf diesem Rechner, nie still ueber Groq oder Gemini. Fehlt das Modell, kommt ein Fehler.
            if (TranscriptionEngineSetting.UseParakeet)
                return await ParakeetLocalClient.Shared.TranscribeAsync(wavFilePath).ConfigureAwait(false);

            var engine = TranscriptionEngineSetting.Current;
            bool wantsGemini = engine is TranscriptionEngineSetting.Gemini or TranscriptionEngineSetting.Gemini35;
            if (!wantsGemini || _gemini is null)
            {
                // Auswahl steht auf Gemini, aber kein Schluessel hinterlegt: still
                // auf Groq zurueckfallen statt die Aufnahme zu verlieren.
                if (wantsGemini)
                    DiagLog.Warn("STT", "gemini_selected_but_unconfigured", ("engine", engine));
                return await _groq.TranscribeAsync(wavFilePath).ConfigureAwait(false);
            }

            try
            {
                return await _gemini.TranscribeAsync(wavFilePath,
                    prefer35: engine == TranscriptionEngineSetting.Gemini35).ConfigureAwait(false);
            }
            catch (NoSpeechException)
            {
                // Gemini fand keinen Text. Damit leise Gesprochenes nicht verloren
                // geht, entscheidet Groq: dessen lokaler Vorfilter verwirft echte
                // Stille vor dem Senden (wieder NoSpeechException).
                DiagLog.Warn("STT", "gemini_no_speech_check_groq", ("engine", engine));
                return await _groq.TranscribeAsync(wavFilePath).ConfigureAwait(false);
            }
            catch (Exception ex)
            {
                // Beide Schluessel am Limit, Netz weg, API-Aenderung: das Diktat ist
                // schon gesprochen und darf nicht verloren gehen. Groq springt
                // ein — samt seinem Halluzinations-Schutz.
                DiagLog.Warn("STT", "gemini_failed_fallback_groq",
                    ("engine", engine), ("error", ex.Message));
                return await _groq.TranscribeAsync(wavFilePath).ConfigureAwait(false);
            }
        }
    }
}
