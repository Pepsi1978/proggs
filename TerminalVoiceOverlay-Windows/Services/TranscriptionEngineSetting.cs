using System;
using System.IO;

namespace TerminalVoiceOverlay.Services
{
    /// <summary>
    /// Welches Sprache-zu-Text-Modell benutzt wird. Die Auswahl lebt — wie der
    /// Woerterbuch-Schalter — als winzige Datei im geteilten SK-Ordner, damit
    /// sie sofort wirkt, keinen Neustart braucht und sich TVO/CVO auf einem
    /// Rechner teilen.
    ///
    /// Inhalt: "groq", "gemini" (Transcribe 1), "gemini-3.5" oder "parakeet" (offline, ParakeetLocalClient). Fehlende/kaputte Datei = groq.
    /// Wer frueher "gemini" oder "gemini-live" gewaehlt hatte, bekommt
    /// automatisch Transcribe 1.
    /// </summary>
    public static class TranscriptionEngineSetting
    {
        public const string Groq = "groq";
        /// <summary>gemini-transcribe-1.</summary>
        public const string Gemini = "gemini";
        /// <summary>gemini-3.5-transcribe — der Vorgaenger, waehlbar und Rueckfall fuer Transcribe 1.</summary>
        public const string Gemini35 = "gemini-3.5";
        /// <summary>parakeet-primeline — offline auf diesem Rechner (sherpa-onnx, CPU).</summary>
        public const string Parakeet = "parakeet";

        private static string Path_ => System.IO.Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
            "SK", "VoiceOverlays", "transcription-engine.txt");

        // mtime-Cache wie bei den Gemini-Prompts: die Datei wird pro Aufnahme
        // gelesen, ein Datei-Zugriff je Voice-Turn ist unnoetig.
        private static string _cached = Groq;
        private static DateTime _cachedStamp = DateTime.MinValue;
        private static readonly object _lock = new();

        public static string Current
        {
            get
            {
                try
                {
                    var path = Path_;
                    if (!File.Exists(path)) return Groq;
                    var stamp = File.GetLastWriteTimeUtc(path);
                    lock (_lock)
                    {
                        if (stamp != _cachedStamp)
                        {
                            var raw = File.ReadAllText(path).Trim().ToLowerInvariant();
                            _cached = raw switch
                            {
                                Gemini or "gemini-live" => Gemini,
                                Gemini35 => Gemini35,
                                Parakeet => Parakeet,
                                _ => Groq,
                            };
                            _cachedStamp = stamp;
                        }
                        return _cached;
                    }
                }
                catch { return Groq; }
            }
        }

        public static bool UseParakeet => Current == Parakeet;
        /// <summary>Eines der beiden Gemini-Modelle.</summary>
        public static bool UseAnyGemini => Current is Gemini or Gemini35;

        public static void Save(string engine)
        {
            try
            {
                var path = Path_;
                Directory.CreateDirectory(System.IO.Path.GetDirectoryName(path)!);
                var value = engine switch
                {
                    Gemini => Gemini,
                    Gemini35 => Gemini35,
                    Parakeet => Parakeet,
                    _ => Groq,
                };
                File.WriteAllText(path, value + "\n");
                lock (_lock) { _cachedStamp = DateTime.MinValue; }
            }
            catch { /* best-effort: der Schalter darf das Speichern nicht blockieren */ }
        }
    }
}
