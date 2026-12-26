import Foundation

/// Eine Anlaufstelle fuer die Transkription. Entscheidet pro Aufnahme anhand
/// von `TranscriptionEngineSetting`, welcher Weg gefragt wird — Groq Whisper,
/// eines der beiden Gemini-Modelle oder Parakeet. Die Auswahl wirkt sofort,
/// ohne Overlay-Neustart. Rueckfall innerhalb von Gemini (Schluessel, Modell):
/// `GeminiBatchTranscribeClient`.
///
/// Die Whisper-Halluzinations-Abwehr steckt komplett im `GroqWhisperClient`
/// und laeuft deshalb bewusst NUR im Groq-Pfad; Gemini bekommt die Rohaufnahme.
///
/// Portierung von TerminalVoiceOverlay-Windows/Services/SpeechToTextRouter.cs.
final class SpeechToTextRouter {

    private let groq: GroqWhisperClient
    private let gemini: GeminiBatchTranscribeClient?

    init(groq: GroqWhisperClient, gemini: GeminiBatchTranscribeClient?) {
        self.groq = groq
        self.gemini = gemini
    }

    var geminiAvailable: Bool { gemini != nil }

    /// Welcher Weg gerade greift — fuer Logs/Statusanzeige.
    var activeEngine: String {
        let engine = TranscriptionEngineSetting.current
        let isGemini = engine == TranscriptionEngineSetting.gemini || engine == TranscriptionEngineSetting.gemini35
        return isGemini && gemini == nil ? TranscriptionEngineSetting.groq : engine
    }

    func transcribe(fileURL: URL, completion: @escaping (Result<String, Error>) -> Void) {
        let engine = TranscriptionEngineSetting.current
        // Offline gewaehlt: nur auf diesem Mac, nie still ueber Groq oder Gemini. Fehlt das Modell, kommt ein Fehler.
        if engine == TranscriptionEngineSetting.parakeet {
            ParakeetLocalClient.shared.transcribe(fileURL: fileURL, completion: completion)
            return
        }
        let wantsGemini = engine == TranscriptionEngineSetting.gemini || engine == TranscriptionEngineSetting.gemini35
        guard wantsGemini, let gemini = gemini else {
            if wantsGemini {
                // Auswahl steht auf Gemini, aber kein Schluessel hinterlegt:
                // still auf Groq zurueckfallen statt die Aufnahme zu verlieren.
                DiagLog.warn("STT", "gemini_selected_but_unconfigured", [("engine", engine)])
            }
            groq.transcribe(fileURL: fileURL, completion: completion)
            return
        }

        gemini.transcribe(fileURL: fileURL,
                          prefer35: engine == TranscriptionEngineSetting.gemini35) { [groq] result in
            switch result {
            case .success:
                completion(result)

            case .failure(GeminiBatchTranscribeClient.TranscribeError.noSpeech):
                // Gemini fand keinen Text. Damit leise Gesprochenes nicht verloren geht,
                // entscheidet Groq: dessen lokaler Vorfilter verwirft echte Stille vor
                // dem Senden und meldet leeren Erfolg, es wird also nichts getippt.
                DiagLog.warn("STT", "gemini_no_speech_check_groq", [("engine", engine)])
                groq.transcribe(fileURL: fileURL, completion: completion)

            case .failure(let error):
                // Beide Schluessel am Limit, Netz weg, API-Aenderung: das Diktat ist
                // schon gesprochen und darf nicht verloren gehen. Groq springt
                // ein — samt seinem Halluzinations-Schutz.
                DiagLog.warn("STT", "gemini_failed_fallback_groq",
                             [("engine", engine), ("error", error.localizedDescription)])
                groq.transcribe(fileURL: fileURL, completion: completion)
            }
        }
    }
}
