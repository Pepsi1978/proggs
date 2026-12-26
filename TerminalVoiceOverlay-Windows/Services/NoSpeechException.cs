using System;

namespace TerminalVoiceOverlay.Services
{
    /// <summary>
    /// Die Aufnahme enthielt keinen erkennbaren Sprachinhalt. Eigene
    /// Ausnahme statt einer allgemeinen: es ist kein technischer Fehler. Meldet
    /// Gemini sie, fragt der Router noch Groq; dessen lokaler Vorfilter haelt
    /// echte Stille zurueck, damit keine halluzinierte Floskel getippt wird.
    /// </summary>
    public sealed class NoSpeechException : Exception
    {
        public NoSpeechException(string message) : base(message) { }
    }
}
