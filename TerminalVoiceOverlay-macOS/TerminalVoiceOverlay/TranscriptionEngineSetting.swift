import Foundation

/// Welches Sprache-zu-Text-Modell benutzt wird. Die Auswahl lebt — wie der
/// Woerterbuch-Schalter — als winzige Datei im geteilten SK-Ordner, damit sie
/// sofort wirkt, keinen Neustart braucht und sich die Overlays auf einem
/// Rechner teilen.
///
/// Inhalt: "groq", "gemini" (Transcribe 1), "gemini-3.5" oder "parakeet" (offline, ParakeetLocalClient).
/// Fehlende/kaputte Datei = groq. Wer frueher "gemini" oder "gemini-live" gewaehlt hatte,
/// bekommt automatisch Transcribe 1.
///
/// Portierung von TerminalVoiceOverlay-Windows/Services/TranscriptionEngineSetting.cs.
enum TranscriptionEngineSetting {

    static let groq   = "groq"
    /// gemini-transcribe-1.
    static let gemini = "gemini"
    /// gemini-3.5-transcribe — der Vorgaenger, waehlbar und Rueckfall fuer Transcribe 1.
    static let gemini35 = "gemini-3.5"
    static let parakeet = "parakeet"

    /// Auswahl in beiden Einstellungsfenstern, in Anzeigereihenfolge.
    static let choices: [(engine: String, title: String)] = [
        (groq,     "Groq Whisper — schnell, mit Stille-Schutz"),
        (gemini,   "Gemini Transcribe 1 — neu, schneller (empfohlen)"),
        (gemini35, "Gemini 3.5 Transcribe — der Vorgänger"),
        (parakeet, "Parakeet primeline — offline auf diesem Mac, Deutsch"),
    ]

    /// Position des eingestellten Modells in `choices`.
    static var currentIndex: Int {
        let engine = current
        return choices.firstIndex { $0.engine == engine } ?? 0
    }

    /// Modell an einer Position von `choices`; ohne Auswahl (-1) Groq.
    static func engine(at index: Int) -> String {
        choices.indices.contains(index) ? choices[index].engine : groq
    }

    private static var path: String {
        (NSHomeDirectory() as NSString)
            .appendingPathComponent("SK/VoiceOverlays/transcription-engine.txt")
    }

    // mtime-Cache wie bei den Gemini-Prompts: die Datei wird pro Aufnahme
    // gelesen, ein Datei-Zugriff je Voice-Turn ist unnoetig.
    private static var cached = groq
    private static var cachedStamp: Date?
    private static let lock = NSLock()

    static var current: String {
        let p = path
        guard let attrs = try? FileManager.default.attributesOfItem(atPath: p),
              let stamp = attrs[.modificationDate] as? Date else {
            return groq
        }
        lock.lock()
        defer { lock.unlock() }
        if stamp != cachedStamp {
            let raw = (try? String(contentsOfFile: p, encoding: .utf8))?
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .lowercased() ?? ""
            // Auch das fruehere "gemini-live" wird Transcribe 1.
            cached = raw == gemini35 ? gemini35
                : raw.hasPrefix(gemini) ? gemini
                : raw.hasPrefix(parakeet) ? parakeet : groq
            cachedStamp = stamp
        }
        return cached
    }

    static var useParakeet: Bool { current == parakeet }

    static func save(_ engine: String) {
        let value = choices.contains { $0.engine == engine } ? engine : groq
        let p = path
        let dir = (p as NSString).deletingLastPathComponent
        try? FileManager.default.createDirectory(atPath: dir,
                                                 withIntermediateDirectories: true)
        try? (value + "\n").write(toFile: p, atomically: true, encoding: .utf8)
        lock.lock()
        cachedStamp = nil
        lock.unlock()
    }
}
