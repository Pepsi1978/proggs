using System;
using System.IO;

namespace TerminalVoiceOverlay.Services
{
    /// <summary>
    /// Welcher Gemini-Schluessel bei der Transkription zuerst gefragt wird. Der
    /// jeweils andere springt ein, wenn der erste am Limit ist oder abgelehnt wird.
    ///   "free" — GEMINI_TRANSCRIBE_API_KEY (Gratis-Projekt), Voreinstellung
    ///   "paid" — GEMINI_API_KEY (Bezahl-Projekt)
    /// Liegt wie der Modell-Schalter als Datei im SK-Ordner und wirkt sofort.
    /// Wird nur einmal je Aufnahme gelesen, deshalb ohne Zwischenspeicher.
    /// </summary>
    public static class GeminiKeyOrderSetting
    {
        public const string Free = "free";
        public const string Paid = "paid";

        private static string Path_ => System.IO.Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
            "SK", "VoiceOverlays", "gemini-key-order.txt");

        public static bool PaidFirst
        {
            get
            {
                try { return File.Exists(Path_) && File.ReadAllText(Path_).Trim().ToLowerInvariant() == Paid; }
                catch { return false; }
            }
        }

        public static void Save(bool paidFirst)
        {
            try
            {
                Directory.CreateDirectory(System.IO.Path.GetDirectoryName(Path_)!);
                File.WriteAllText(Path_, (paidFirst ? Paid : Free) + "\n");
            }
            catch { /* best-effort: der Schalter darf das Speichern nicht blockieren */ }
        }
    }
}
